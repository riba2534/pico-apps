package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class SculptureTest {
    private fun bytes(key: String) = File("src/main/assets/meshes/$key.cmesh").readBytes()
    private fun mesh(key: String) = TerrainMeshRefiner.parseRawCMesh(bytes(key))

    private fun vertices(key: String): List<Vec3> {
        val m = mesh(key)
        val b = ByteBuffer.wrap(m.vertexBytes).order(ByteOrder.LITTLE_ENDIAN)
        return List(m.vertexCount) {
            b.position(it * if (m.hasTangent) 48 else 32)
            Vec3(b.float, b.float, b.float)
        }
    }

    @Test fun toothRootsMeetTheGumAndEveryTipIsTapered() {
        for (row in listOf("up", "lo")) {
            val gums = vertices("dragon_gums_$row")
            val teeth = vertices("dragon_teeth_$row").chunked(70)
            assertEquals(24, teeth.size)
            val lengths = teeth.map { tooth ->
                fun center(first: Int) = tooth.subList(first, first + 9).reduce(Vec3::plus) * (1f / 9f)
                val root = center(0)
                val tip = center(60)
                assertTrue("Detached tooth $root", gums.minOf { it.distanceTo(root) } < 0.33f)
                assertTrue(tooth.first().distanceTo(root) > 0.075f)
                assertTrue(tooth.last().distanceTo(tip) < 0.006f)
                assertTrue(tip.z < root.z)
                tip.distanceTo(root)
            }
            assertTrue(lengths.max() > 1.8f * lengths.min())
        }
    }

    @Test fun movingLidsClearTheCorneaAndCloseAcrossThePupil() {
        val upper = vertices("dragon_lid_u")
        val lower = vertices("dragon_lid_l")
        val eyeRadius = 0.752f
        val cornealFront = eyeRadius * 1.008f + 0.012f
        assertTrue((upper + lower).all { it.length() > cornealFront })
        val u = upper.take(25)[12]
        val l = lower.takeLast(25)[12]
        fun height(p: Vec3, angle: Float) = Quat.fromAxisAngle(Vec3.RIGHT, angle).rotate(p).y
        assertTrue(height(u, -0.39f) - height(l, 0.30f) > 0.56f)
        assertTrue(height(u, 0.16f) < height(l, -0.09f))
    }

    @Test fun bakedShadeIsOpaqueAndRequiredWhenFlagged() {
        for (key in listOf("rock_cliff", "rock_moss", "dragon_teeth_up", "dragon_gums_up")) {
            val m = mesh(key)
            val colors = requireNotNull(m.colors)
            assertEquals(4 * m.vertexCount, colors.size)
            assertTrue((3 until colors.size step 4).all { colors[it] == (-1).toByte() })
            val red = (colors.indices step 4).map { colors[it].toInt() and 255 }
            assertTrue(red.max() - red.min() >= 70)
            val full = bytes(key)
            assertThrows(IllegalArgumentException::class.java) {
                TerrainMeshRefiner.parseRawCMesh(full.copyOf(full.size - 1))
            }
        }
        assertNull(mesh("dragon_lid_u").colors)
        val levels = IntArray(256) { it }
        SurfaceDetail.roughness(levels, true)
        assertTrue(levels.all { (it and 255) >= 169 })
        assertTrue((levels.first() and 255) < (levels.last() and 255))
    }

    @Test fun terracesSupportTheFourHallsAndTheCentralSaddleIsClear() {
        val bases = vertices("arch_stone")
        val moss = vertices("rock_moss")
        val sites = listOf(Vec3(0f, 19.1f, -15f), Vec3(-25f, 23.6f, -2f),
            Vec3(29f, 17.6f, 9f), Vec3(-16f, 5.2f, 28f))
        for (site in sites) {
            val cap = moss.minBy { it.distanceSqTo(site) }
            assertTrue(cap.distanceTo(site) < 0.7f)
            val pier = bases.filter { it.distanceSqTo(site) < 12f * 12f }
            assertTrue(pier.minOf { it.y } < cap.y && pier.maxOf { it.y } > cap.y)
        }
        val stone = vertices("rock_cliff")
        assertFalse(stone.any { abs(it.x) < 16f && it.z in -73f..-32f && it.y > 49f })
    }
}
