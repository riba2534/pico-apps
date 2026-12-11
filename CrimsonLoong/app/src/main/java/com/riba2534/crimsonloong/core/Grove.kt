package com.riba2534.crimsonloong.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Each record is consumed exactly twice, once for the trunk and once for the crown. */
data class Tree(val record: RawCInstRecord, val species: String) {
    val pine = species == "pine"
    val center = record.pos + Vec3(0f, 5f * record.scale.y, 0f)

    // Stable binocular LOD from head centre, padded for eye separation and motion between visits.
    fun near(eye: Vec3, wasNear: Boolean): Boolean {
        val r = (if (pine) 31f else 45f) * record.scale.y.coerceIn(0.65f, 1.55f) +
            (if (wasNear) 6f else 0f) + 0.05f
        return center.distanceSqTo(eye) < r * r
    }
}

object Grove {
    fun pair(load: (String) -> List<RawCInstRecord>): List<Tree> {
        val trees = buildList {
            for (species in listOf("crimson", "gold", "pine")) {
                val key = if (species == "pine") species else "maple_$species"
                for (tree in load(key)) add(Tree(tree, species))
            }
        }
        require(trees.distinctBy { it.record.pos }.size == trees.size) { "Duplicate tree root" }
        return trees
    }

    /** Far crowns keep distributed original leaf cards and their atlas cells.
     * Branches are exported as contiguous rings, so decimate along and around each branch
     * without stretching a triangle between neighbouring branches. */
    fun distant(src: RawCMeshData, crown: Boolean, pine: Boolean): RawCMeshData {
        require(!src.hasTangent && !src.useUint32)
        val input = ByteBuffer.wrap(src.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val indices = ByteBuffer.wrap(src.indexBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val vertices = ByteBuffer.allocate(src.vertexBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        val output = ByteBuffer.allocate(src.indexBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        fun quad(a: Int, b: Int, c: Int, d: Int) {
            output.putShort(a.toShort()).putShort(b.toShort()).putShort(c.toShort())
            output.putShort(b.toShort()).putShort(d.toShort()).putShort(c.toShort())
        }
        if (crown) {
            val step = if (pine) 7 else 8
            for (i in 0 until src.indexCount step 6 * step) {
                val start = indices[i].toInt()
                val base = vertices.position() / 32
                for (j in 0..3) {
                    val v = (start + j) * 32
                    for (axis in 0..2) {
                        val a = input.getFloat(v + axis * 4)
                        val b = input.getFloat((start + 3 - j) * 32 + axis * 4)
                        vertices.putFloat(a + (a - b) * (if (pine) 0.24f else 0.47f))
                    }
                    vertices.put(src.vertexBytes, v + 12, 20)
                }
                quad(base, base + 1, base + 2, base + 3)
            }
        } else {
            var i = 0
            while (i < src.indexCount) {
                val first = indices[i].toInt()
                val row = indices[i + 2] - first
                require(row >= 4)
                val sides = row - 1
                var rings = 1
                while (i < src.indexCount && indices[i].toInt() == first + (rings - 1) * row) {
                    i += 6 * sides
                    rings++
                }
                if (rings == 2) continue // fine pine tips
                val spans = if (sides > 6) 5 else 3
                val steps = if (rings >= 10) 4 else 1
                val base = vertices.position() / 32
                for (j in 0..steps) {
                    for (k in 0..spans) {
                        val offset = first + (j * (rings - 1) / steps) * row + (k * sides + spans / 2) / spans
                        vertices.put(src.vertexBytes, offset * 32, 32)
                        if (j < steps && k < spans) {
                            val a = base + j * (spans + 1) + k
                            quad(a, a + 1, a + spans + 1, a + spans + 2)
                        }
                    }
                }
            }
        }
        return src.copy(
            vertexCount = vertices.position() / 32, indexCount = output.position() / 2,
            vertexBytes = vertices.array().copyOf(vertices.position()),
            indexBytes = output.array().copyOf(output.position()),
            halfExtent = src.halfExtent * (if (crown) 1.45f else 1f),
        )
    }
}
