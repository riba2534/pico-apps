package com.riba2534.abyssalgarden.render

import com.riba2534.abyssalgarden.garden.Vec3
import org.junit.Assert.*
import org.junit.Test

class StudyTest {
    @Test fun delayedSelectionSurvivesProbeRestoration() {
        var shown = true
        val gate = DisplayGate { shown = it }
        gate.mask(true)
        assertFalse(shown)
        gate.show(false)
        gate.mask(false)
        assertFalse(shown)
        gate.mask(true)
        gate.show(true)
        assertFalse(shown)
        gate.mask(false)
        assertTrue(shown)
    }

    @Test fun fixedViewKeepsMixedCellsAndNearbyParticles() {
        val eye = Vec3(1f, 2f, 3f)
        fun part(x: Float) = AbymPayload("test", 0, 48, 0, 0, x, 2f, 3f, 2f, 2f, 2f,
            ByteArray(0), 0, 0, 0, 0)
        assertFalse(distantCell(eye, part(21f)))
        assertTrue(distantCell(eye, part(21.01f)))
        assertTrue(viewStable(eye, eye, Vec3.FORWARD, Vec3.FORWARD))
        assertFalse(viewStable(eye + Vec3(.11f,0f,0f), eye, Vec3.FORWARD, Vec3.FORWARD))
        assertFalse(viewStable(eye, eye, Vec3.RIGHT, Vec3.FORWARD))
        val names = listOf("kelp_core.bin","kelp_extra.bin","glints.bin","jellyfish.bin","god_rays.bin",
            "near_plankton.bin","marine_snow.bin","bubbles.bin","water_surface.bin","seagrass_anemones.bin")
        for (pass in TrialPass.rangePasses) assertTrue(names.none { pass.excludes(it, false) })
        assertEquals(listOf(0,2,0,3,0,5,0), TrialPass.rangePasses.map { pass ->
            names.count { pass.excludes(it, true) }
        })
    }

    @Test fun controlsAndReviewPassesAreIndependent() {
        val names = listOf("god_rays.bin", "terrain_4.bin", "kelp_core.bin", "water_surface.bin", "bubbles.bin")
        assertEquals(listOf(0,1,1,1,1,2,4,0), TrialPass.costPasses.map { p -> names.count { p.excludes(it) } })
        assertTrue(TrialPass.entries.none { it.excludes("abyssal_sky.bin") })
    }
}
