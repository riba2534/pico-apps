package com.riba2534.oilpaint3d.render

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/** Little-endian RawMesh payloads shared by the host baker and arm64 device.
 * Files are inside the signed APK. Missing or stale entries fall back independently. */
class PaintArchive(
    private val open: ((String) -> InputStream)? = null,
    private val save: ((String) -> OutputStream)? = null,
    private val log: ((String) -> Unit)? = null,
) {
    private fun read(key: String): DataInputStream? = open?.invoke("$key.oil")?.buffered()?.let(::DataInputStream)
    private fun write(key: String): DataOutputStream? = save?.invoke("$key.oil")?.buffered()?.let(::DataOutputStream)

    private fun DataInputStream.block(size: Int): ByteArray {
        val crc = readInt()
        val bytes = ByteArray(size)
        readFully(bytes)
        check(CRC32().apply { update(bytes) }.value.toInt() == crc)
        return bytes
    }

    private fun DataOutputStream.block(bytes: ByteArray) {
        writeInt(CRC32().apply { update(bytes) }.value.toInt())
        write(bytes)
    }

    private fun <T> cached(key: String, load: DataInputStream.() -> T, store: DataOutputStream.(T) -> Unit, make: () -> T): T {
        val start = if (log != null) System.nanoTime() else 0L
        try {
            read(key)?.use {
                check(it.readInt() == 0x4f494c32)
                val result = it.load()
                log?.invoke("$key loaded ${(System.nanoTime() - start) / 1000000} ms")
                return result
            }
        } catch (e: Exception) {
            log?.invoke("$key fallback $e")
        }
        val value = make()
        write(key)?.use {
            it.writeInt(0x4f494c32)
            it.store(value)
        }
        return value
    }

    private fun bytes(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    private fun ints(data: ByteArray) = IntArray(data.size / 4).also {
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(it)
    }

    fun pixels(key: String, size: Int, generate: () -> IntArray) = cached(key, {
        check(readInt() == size)
        ints(block(size * 4))
    }, {
        require(it.size == size)
        writeInt(size)
        block(bytes(size * 4).apply { asIntBuffer().put(it) }.array())
    }, generate)

    /** Restore all related fields together. A bad checksum forces a full recompute
     * before any member is made visible to terrain queries. */
    fun fields(key: String, vararg fields: FloatArray, generate: () -> Unit) {
        if (open == null && save == null) return generate()
        val size = fields.sumOf { it.size }
        cached(key, {
            check(readInt() == size)
            val array = ByteBuffer.wrap(block(size * 4)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            for (field in fields) array.get(field)
        }, {
            writeInt(size)
            val payload = bytes(size * 4)
            val array = payload.asFloatBuffer()
            for (field in fields) array.put(field)
            block(payload.array())
        }, generate)
    }

    // Triangle clusters give the stereo renderer tight bounds in both eyes. Keep all
    // original vertices/attributes and winding, duplicating only shared boundary vertices.
    private fun partition(m: StrokeMeshBuilder): List<StrokeMeshBuilder> {
        if (m.vertexCount < 60000) return listOf(m)
        fun spread(a: Int): Long {
            var v = a.toLong() and 0xffff
            v = (v or (v shl 8)) and 0x00ff00ff
            v = (v or (v shl 4)) and 0x0f0f0f0f
            v = (v or (v shl 2)) and 0x33333333
            return (v or (v shl 1)) and 0x55555555
        }
        val order = LongArray(m.indexCount / 3) { tri ->
            val p = m.indices[tri * 3] * 3
            val x = spread(((m.pos[p] + 512f) * 8).toInt())
            val z = spread(((m.pos[p + 2] + 512f) * 8).toInt())
            ((x or (z shl 1)) shl 32) or tri.toLong()
        }
        order.sort()
        val remap = IntArray(m.vertexCount) { -1 }
        val chunks = mutableListOf<StrokeMeshBuilder>()
        var start = 0
        while (start < order.size) {
            val out = StrokeMeshBuilder(12000)
            val end = minOf(start + 24000, order.size)
            fun vertex(i: Int): Int {
                if (remap[i] >= 0) return remap[i]
                val p = i * 3
                val c = i * 4
                val id = out.addVertex(m.pos[p], m.pos[p + 1], m.pos[p + 2],
                    m.nrm[p], m.nrm[p + 1], m.nrm[p + 2], m.uv[i * 2], 1f - m.uv[i * 2 + 1],
                    com.riba2534.oilpaint3d.oil.Rgb(m.col[c], m.col[c + 1], m.col[c + 2]), m.col[c + 3], true)
                out.uv[id * 2 + 1] = m.uv[i * 2 + 1]
                remap[i] = id
                return id
            }
            for (t in start until end) {
                val offset = order[t].toInt() * 3
                out.addTri(vertex(m.indices[offset]), vertex(m.indices[offset + 1]), vertex(m.indices[offset + 2]))
            }
            chunks.add(out)
            remap.fill(-1)
            start = end
        }
        return chunks
    }

    private fun group(key: String, count: Int, build: () -> List<StrokeMeshBuilder>) = cached(key, {
        check(readInt() == count)
        List(count) {
            val chunks = readInt()
            check(chunks in 1..128)
            val parts = List(chunks) {
                val v = readInt()
                val i = readInt()
                check(v in 1..2000000 && i in 3..6000000 && i % 3 == 0)
                val mesh = StrokeMeshBuilder(0)
                mesh.expandBounds(readFloat(), readFloat(), readFloat(), readFloat(), readFloat(), readFloat())
                mesh.loadStatic(block(v * 48), ints(block(i * 4)))
                mesh
            }
            parts.first().also { it.parts = parts.drop(1) }
        }
    }, { meshes ->
        writeInt(count)
        for (whole in meshes) {
            val chunks = partition(whole)
            writeInt(chunks.size)
            for (mesh in chunks) {
                val v = mesh.vertexCount
                val i = mesh.indexCount
                log?.invoke("$key vertices=$v indices=$i")
                require((0 until i).all { mesh.indices[it] in 0 until v })
                writeInt(v)
                writeInt(i)
                val c = mesh.boundsCenter()
                val h = mesh.boundsHalf(0f)
                writeFloat(c.x); writeFloat(c.y); writeFloat(c.z)
                writeFloat(h.x); writeFloat(h.y); writeFloat(h.z)
                block(bytes(v * 48).apply { asFloatBuffer().put(mesh.packedVertices(), 0, v * 12) }.array())
                block(bytes(i * 4).apply { asIntBuffer().put(mesh.indices, 0, i) }.array())
            }
        }
    }, build)

    fun mesh(key: String, build: () -> StrokeMeshBuilder) = group(key, 1) { listOf(build()) }.single()
    fun pair(key: String, build: () -> Pair<StrokeMeshBuilder, StrokeMeshBuilder>) =
        group(key, 2) { build().toList() }.let { it[0] to it[1] }
    fun triple(key: String, build: () -> Triple<StrokeMeshBuilder, StrokeMeshBuilder, StrokeMeshBuilder>) =
        group(key, 3) { build().toList() }.let { Triple(it[0], it[1], it[2]) }
}
