package com.riba2534.pulsefoundry

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

class SurfaceTest {
    @Test fun bothTextureOriginsKeepEachHitSurfaceInsideItsOwnDisc() {
        for (pad in Fixture.pads) {
            val face = Fixture.archive.meshes.single { it.name == "face${pad.id}" }
            val data = ByteBuffer.wrap(face.data).order(ByteOrder.LITTLE_ENDIAN)
            val center = if (pad.cymbal) .75f else .25f
            var outer = 0f
            for (i in 0 until face.vertices) {
                val offset = face.offset + 48 * i
                val u = data.getFloat(offset + 24)
                val v = data.getFloat(offset + 28)
                if (u == .96875f && v == .03125f) continue // untextured inlay
                val r = hypot(data.getFloat(offset), data.getFloat(offset + 8)) / pad.radius
                for (row in floatArrayOf(v, 1f - v)) {
                    assertEquals(face.name, .242f * r, hypot(u - center, row - .5f), 1e-6f)
                }
                outer = maxOf(outer, r)
            }
            assertEquals(1f, outer, 1e-6f)
        }
    }

    @Test fun outerStripsLeavePaddingAroundHardwareAndRadialMaterials() {
        for (mesh in Fixture.archive.meshes) {
            val data = ByteBuffer.wrap(mesh.data).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until mesh.vertices) {
                val uv = mesh.offset + 48 * i + 24
                val u = data.getFloat(uv)
                val v = data.getFloat(uv + 4)
                if (v in .257f.. .743f) continue
                if (u == .96875f && v == .03125f) continue
                assertTrue(mesh.name, v in .007f.. .243f)
                assertTrue(mesh.name, u in .01f.. .49f || u in .51f.. .932f)
            }
        }
    }
}
