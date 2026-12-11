package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class GroveTest {
    private val meshes = File("src/main/assets/meshes")
    @Test fun pairedOncePerTransformAndStableAcrossBothEyes() {
        val trees = Grove.pair { TerrainMeshRefiner.filterCInstRecords(File(meshes, "flora_$it.cinst").readBytes()) }
        assertEquals(104, trees.count { !it.pine })
        assertEquals(284, trees.count { it.pine })
        assertEquals(trees.size, trees.distinctBy { it.record }.size)
        for (tree in trees) {
            assertTrue(tree.near(tree.center, false))
            assertFalse(tree.near(tree.center + Vec3(130f, 0f, 0f), true))
            val atBoundary = tree.center + Vec3((if (tree.pine) 31f else 45f) * tree.record.scale.y.coerceIn(0.65f, 1.55f), 0f, 0f)
            assertTrue(tree.near(atBoundary, false))
            assertTrue(tree.near(atBoundary + Vec3(3f, 0f, 0f), true))
            assertFalse(tree.near(atBoundary + Vec3(3f, 0f, 0f), false))
        }
    }

    @Test fun rolledRockSeamsAndExposedRootContactsFitTheExistingBudget() {
        val trees = Grove.pair { TerrainMeshRefiner.filterCInstRecords(File(meshes, "flora_$it.cinst").readBytes()) }
        val contacts = FloatArray(trees.size) { Float.NEGATIVE_INFINITY }
        val wall = HashMap<Vec3, Vec3>()
        var joints = 0
        var vertices = 0
        var triangles = 0
        for (part in listOf("cliff", "moss")) {
            val mesh = TerrainMeshRefiner.parseRawCMesh(File(meshes, "rock_$part.cmesh").readBytes())
            assertFalse(mesh.useUint32)
            vertices += mesh.vertexCount
            triangles += mesh.indexCount / 3
            val vb = ByteBuffer.wrap(mesh.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)
            val ib = ByteBuffer.wrap(mesh.indexBytes).order(ByteOrder.LITTLE_ENDIAN)
            fun vector() = Vec3(vb.float, vb.float, vb.float)
            val points = Array(mesh.vertexCount) {
                vb.position(it * 48)
                val point = vector()
                val normal = vector()
                if (part == "cliff") wall[point] = normal
                else wall[point]?.let { other ->
                    assertEquals(other, normal)
                    joints++
                }
                point
            }
            // A root on a valid ledge may still be buried under a neighbouring
            // peak. Intersect upward-facing triangles from both material slots.
            repeat(mesh.indexCount / 3) {
                val a = points[ib.short.toInt() and 65535]
                val b = points[ib.short.toInt() and 65535]
                val c = points[ib.short.toInt() and 65535]
                val normal = (b - a).cross(c - a)
                if (normal.y <= 1e-7f) return@repeat
                val lo = minOf(a.x, b.x, c.x) - 0.0001f
                val hi = maxOf(a.x, b.x, c.x) + 0.0001f
                for (i in trees.indices) {
                    val root = trees[i].record.pos
                    if (root.x !in lo..hi) continue
                    val d = root - a
                    val u = d.cross(c - a).y / normal.y
                    val v = (b - a).cross(d).y / normal.y
                    if (u >= -0.0002f && v >= -0.0002f && u + v <= 1.0002f) {
                        contacts[i] = maxOf(contacts[i], a.y + u * (b.y - a.y) + v * (c.y - a.y))
                    }
                }
            }
        }
        assertTrue(vertices <= 71104 && triangles <= 127836)
        assertTrue(joints >= 2812)
        for (i in trees.indices) {
            val root = trees[i].record.pos
            assertEquals("Root $root", root.y + 0.12f, contacts[i], 0.001f)
            for (j in 0 until i) assertTrue(root.distanceTo(trees[j].record.pos) >= 1.2f)
        }
    }

    @Test fun staticBuffersCanUploadDirectlyAndFarMeshesAreBounded() {
        for (file in meshes.listFiles()!!.filter { it.extension == "cmesh" }) {
            val raw = TerrainMeshRefiner.parseRawCMesh(file.readBytes())
            checkMesh(raw)
            if (file.name.startsWith("flora_")) {
                val far = Grove.distant(raw, file.name.contains("_fol"), file.name.contains("pine"))
                assertTrue(file.name, far.indexCount < raw.indexCount / 2)
                checkMesh(far)
            }
        }
    }

    private fun checkMesh(raw: RawCMeshData) {
        val ib = ByteBuffer.wrap(raw.indexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val vb = ByteBuffer.wrap(raw.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(raw.indexCount > 0 && raw.indexCount % 3 == 0)
        repeat(raw.indexCount) {
            val index = if (raw.useUint32) ib.int else ib.short.toInt() and 65535
            assertTrue(index in 0 until raw.vertexCount)
        }
        while (vb.hasRemaining()) assertTrue(vb.float.isFinite())
    }
}
