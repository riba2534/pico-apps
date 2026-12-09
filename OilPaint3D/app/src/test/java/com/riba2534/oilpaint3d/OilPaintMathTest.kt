package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.oil.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OilPaintMathTest {

    @Test
    fun perlinNoiseIsDeterministicAndBounded() {
        val a = PerlinNoise.noise2D(12.34f, -56.78f)
        val b = PerlinNoise.noise2D(12.34f, -56.78f)
        assertEquals(a, b, 1e-6f)
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (i in -50..50) {
            val v = PerlinNoise.noise2D(i * 0.37f, i * -0.29f)
            assertTrue("noise must be finite", v.isFinite())
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        assertTrue("noise should vary", maxV - minV > 0.5f)
        assertTrue("noise within reasonable range", minV > -2f && maxV < 2f)
    }

    @Test
    fun brushShapeProducesValidImpastoAndAlphaForAllEightCells() {
        for (cell in 0 until 8) {
            val center = BrushShape.eval(0.5f, 0.5f, cell)
            val corner = BrushShape.eval(0.01f, 0.01f, cell)
            assertTrue("cell $cell center alpha > 0.5, got ${center.alpha}", center.alpha > 0.5f)
            assertTrue("cell $cell center height > 0.1, got ${center.height}", center.height > 0.1f)
            assertEquals("cell $cell margin corner alpha == 0", 0f, corner.alpha, 1e-5f)
        }
    }

    @Test
    fun oilColorPalettesAndVarnishStayValid() {
        val snowLit = OilColor.varnish(OilColor.snowPaint(1f, 0.5f, 0.5f, 0.2f))
        val snowShade = OilColor.varnish(OilColor.snowPaint(0f, 0.5f, 0.1f, 0.2f))
        assertTrue("lit snow brighter than shade", snowLit.b > snowShade.b)
        assertTrue("aurora snow has cool cyan-blue tint", snowLit.b >= snowLit.r)

        val curtainFoot = OilColor.curtainColour(0.05f, 0.9f)
        val curtainCrown = OilColor.curtainColour(0.75f, 0.9f)
        assertTrue("curtain foot is vivid green", curtainFoot.g > 0.8f)
        assertTrue("curtain crown shifts violet/blue", curtainCrown.b > curtainCrown.g)

        val warm = OilColor.lampOn(
            c = snowShade,
            own = Rgb(0.95f, 0.95f, 0.95f),
            world = Vec3(0f, 0f, 0f),
            nrm = Vec3.UP,
            lampPos = Vec3(0f, 1.0f, 0f),
            lampStrength = 1.0f,
            openings = emptyList(),
        )
        assertTrue("lantern shifts snow warm golden", warm.r > warm.b)

        // Exact IEC sRGB -> Linear validation (prevents Filament washed-out vertex colors)
        assertEquals(0f, OilColor.srgbToLinear(0f), 1e-6f)
        assertEquals(1f, OilColor.srgbToLinear(1f), 1e-5f)
        assertTrue("mid sRGB 0.5 maps to ~0.214 linear", OilColor.srgbToLinear(0.5f) in 0.20f..0.23f)
        assertTrue("dark sRGB 0.15 maps to ~0.019 linear", OilColor.srgbToLinear(0.15f) in 0.015f..0.025f)

        // Corridor-relative mist keeps foreground golden leaves saturated at clearing & fades deep forest
        val gold = Rgb(0.95f, 0.65f, 0.12f)
        val nearHazed = OilColor.autumnCorridorHaze(gold, Vec3(11f, 5f, -96f), corridorDist = 2f)
        val farHazed = OilColor.autumnCorridorHaze(gold, Vec3(-60f, 5f, -96f), corridorDist = 70f)
        assertEquals("near clearing has zero mist bleaching", gold.b, nearHazed.b, 0.02f)
        assertTrue("far forest lifts into warm mist", farHazed.b > nearHazed.b + 0.15f)
    }

    @Test
    fun auroraTerrainMatchesSignatureLandmarks() {
        val t = AuroraTerrain(gridSize = 129)
        assertTrue("spawn high on ridge > 180m, got ${t.spawn.y}", t.spawn.y > 180f)
        assertEquals("cabin floor height near 226.6m", 226.6f, t.heightAt(t.cabin.x, t.cabin.z), 1.5f)
        val hornPeak = t.heightAt(t.horns[0].x, t.horns[0].z)
        assertTrue("primary mountain horn towers above 340m, got $hornPeak", hornPeak > 340f)
        val fjordEdge = t.heightAt(500f, 500f)
        assertTrue("outer fjord drops below sea level, got $fjordEdge", fjordEdge < 5f)
        assertTrue("generates abundant boreal pines", t.pines.size > 300)
    }

    @Test
    fun autumnTerrainMatchesTrailClearingAndDappledShadows() {
        val t = AutumnTerrain(gridSize = 129)
        assertTrue("spawn sits near trail", t.distToPath(t.spawn.x, t.spawn.z) < 2.5f)
        val clearLand = t.landAt(AutumnTerrain.CLEARING.x, AutumnTerrain.CLEARING.z)
        assertTrue("clearing mask active at clearing center", clearLand.y > 0.8f)
        assertTrue("hero oak present in trees", t.trees.any { it.hero && it.r >= 1.2f })

        var sunlitCount = 0
        var shadedCount = 0
        for (z in -60..80 step 5) {
            for (x in -40..40 step 5) {
                val s = t.woodSunAt(x.toFloat(), t.heightAt(x.toFloat(), z.toFloat()), z.toFloat())
                if (s > 0.7f) sunlitCount++ else if (s < 0.35f) shadedCount++
            }
        }
        assertTrue("autumn forest has both golden sunbeams ($sunlitCount) and plum shadows ($shadedCount)",
            sunlitCount > 20 && shadedCount > 20)
    }

    @Test
    fun locomotionWalkJumpAndStepBackWorkSmoothly() {
        val terrain = AutumnTerrain(gridSize = 129)
        val loco = WandererLocomotion(terrain, terrain.spawn, 0f, initialStepBack = 5.2f)
        assertFalse("starts in stepped-back admiring mode", loco.isFirstPerson)
        assertTrue("wanderer visible when stepped back", loco.showWanderer)

        // Walk forward + jump
        val startZ = loco.feetPos.z
        loco.step(0.016f, MoveInput(moveY = 1f, sprint = true, jumpPressed = true))
        assertTrue("jump event emitted", LocomotionEvent.JUMP in loco.events)
        assertFalse("airborne after jump", loco.grounded)

        var landed = false
        repeat(90) {
            loco.step(0.016f, MoveInput(moveY = 1f, sprint = true))
            if (LocomotionEvent.LAND in loco.events) landed = true
        }
        assertTrue("lands back on terrain", landed && loco.grounded)
        assertTrue("moved north (-Z) along trail", loco.feetPos.z < startZ - 3f)

        // Toggle step back -> First-Person inside painting
        loco.toggleStepBack()
        repeat(60) { loco.step(0.016f, MoveInput()) }
        assertTrue("reached first-person mode", loco.isFirstPerson)
        assertFalse("wanderer hidden in first-person", loco.showWanderer)

        // Quaternion normalization safety
        val badQuat = Quat(0f, 0f, 0f, 0f).normalized()
        assertEquals(1f, badQuat.w, 1e-5f)
        val (_, rot) = loco.worldRootTransform(Vec3(0f, 1.5f, 0f), 0.3f)
        assertTrue("world root quat normalized & finite", abs(rot.x * rot.x + rot.y * rot.y + rot.z * rot.z + rot.w * rot.w - 1f) < 1e-4f)
    }
}
