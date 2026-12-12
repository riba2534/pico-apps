package com.riba2534.crimsonloong.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Lossless cache of the procedural shaders' straight ARGB output, including RGB at zero alpha. */
object WonderPack {
    const val FILE = "textures/wonder.ctex"
    private const val MAGIC = 0x43545831

    fun write(output: OutputStream, textures: Map<String, ProceduralTextureData>) {
        DataOutputStream(GZIPOutputStream(output)).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(textures.size)
            textures.forEach { (key, t) ->
                out.writeUTF(key)
                out.writeInt(t.width)
                out.writeInt(t.height)
                out.writeBoolean(t.straightAlpha)
                val bytes = ByteBuffer.allocate(t.pixels.size * 4)
                bytes.asIntBuffer().put(t.pixels)
                out.write(bytes.array())
            }
        }
    }

    fun read(input: InputStream): Map<String, ProceduralTextureData> =
        DataInputStream(GZIPInputStream(input, 65536)).use { src ->
            require(src.readInt() == MAGIC)
            buildMap {
                repeat(src.readInt().also { require(it in 1..64) }) {
                    val name = src.readUTF()
                    val w = src.readInt()
                    val h = src.readInt()
                    require(w in 1..1024 && h in 1..1024 && !containsKey(name))
                    val straight = src.readBoolean()
                    val bytes = ByteArray(w * h * 4)
                    src.readFully(bytes)
                    val pixels = IntArray(w * h)
                    ByteBuffer.wrap(bytes).asIntBuffer().get(pixels)
                    put(name, ProceduralTextureData(name, w, h, straight, pixels))
                }
                require(src.read() == -1)
            }
        }
}
