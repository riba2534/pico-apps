package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.interaction.AuroraRippleState
import com.riba2534.oilpaint3d.interaction.AuroraRippleWave
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import org.junit.Assert.*
import org.junit.Test

class AuroraRayTest {
    private val scene = AuroraSceneBuilder
    private val seeds = scene.buildRaySeeds()
    private fun stream() = StrokeMeshBuilder(seeds.size).apply {
        scene.updateAuroraRays(this, seeds, 0f, 1.12f, initial = true)
        streamVertices()
    }

    @Test fun rewritesDoNotAllocatePerRay() {
        val b = stream()
        // Android's test compile stubs omit the JDK allocation counters.
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val counter = Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes")
        val wave = AuroraRippleState(arrayOf(AuroraRippleWave(true, .3f, .25f, strength = .8f)))
        fun render(i: Int) = scene.updateAuroraRays(b, seeds, i / 30f, 1.15f,
            rippleState = wave, brushDirection = 1f, brushPressure = .7f)
        repeat(20) { render(it) }
        val start = (counter.invoke(bean) as Long)
        repeat(24) { render(it) }
        val bytes = (counter.invoke(bean) as Long) - start
        assertTrue("allocated ${bytes / 24} bytes per rewrite", start >= 0 && bytes in 0..(24L * 1024))
        assertEquals(1450 * 4, b.vertexCount)
    }

    @Test fun invalidLiveInputsCannotPoisonTheBuffer() {
        val b = stream()
        val ripple = AuroraRippleState(arrayOf(
            AuroraRippleWave(true, strength = 1f, maxAge = 0f),
            AuroraRippleWave(true, radius = Float.NaN, strength = Float.NaN)))
        scene.updateAuroraRays(b, seeds, Float.NaN, Float.POSITIVE_INFINITY,
            rippleState = ripple, brushDirection = Float.NaN, brushPressure = Float.NEGATIVE_INFINITY)
        assertTrue(b.packedVertices().all { it.isFinite() })
        scene.updateAuroraRays(b, seeds, .7f, 1f)
        val fresh = stream()
        scene.updateAuroraRays(fresh, seeds, .7f, 1f)
        assertArrayEquals(fresh.packedVertices(), b.packedVertices(), 0f)
    }

    @Test fun fixedRowsMatchBilinearLookupAcrossWrappedEdges() {
        val noise = NoiseTable.shared
        for (v in listOf(-.01f, 0f, .21f, .77f, 1f, 1.21f)) for (channel in 0..3) {
            val row = NoiseTable.Row(noise, v, channel)
            fun check(u: Float) {
                assertEquals(noise.sample(u, v, channel).toRawBits(), row.sample(u).toRawBits())
            }
            for (u in listOf(-Float.MIN_VALUE, -1f, -0f, .99999994f, 1f, 12.5f)) check(u)
            for (i in -1024..1024) check(i * .017f)
        }
    }

    @Test fun reusablePigmentsKeepBothEndsAndClearCollapsedRays() {
        val out = FloatArray(6) { Float.NaN }
        for (seed in seeds) for (level in listOf(.12f, .53f, 1f)) {
            val tip = level + .04f
            val gain = .84f
            val gold = .71f
            seed.colors(out, level, tip, gain, gold)
            val a = seed.bottom(level) * gain + Rgb(.38f, .17f, .026f) * (gold * gain)
            val b = seed.top(tip, level) * (gain * .92f)
            assertArrayEquals(floatArrayOf(a.r, a.g, a.b, b.r, b.g, b.b), out, 0f)
            seed.colors(out, level, tip, 0f, gold)
            assertArrayEquals(FloatArray(6), out, 0f)
        }
    }

    @Test fun pinnedVerticesMatchOrdinaryDabsIncludingVerticalAndCollapsedCases() {
        val packed = stream()
        val reference = stream()
        packed.clearForRewrite()
        reference.clearForRewrite()
        val dab = packed.rayDab()
        val a = Rgb(.4f, .01f, 2.2f)
        val b = Rgb(.95f, .24f, .37f)
        floatArrayOf(a.r, a.g, a.b, b.r, b.g, b.b).copyInto(dab.colors)
        for (point in listOf(Vec3.ZERO, Vec3.UP, Vec3(-123.3f, 112f, -265f))) {
            dab.x = point.x
            dab.y = point.y
            dab.z = point.z
            for (along in listOf(Vec3.UP, Vec3(.19f, -1f, 0f).normalized())) {
                val normal = (-point).normalized()
                val right = (along cross normal).let { if (it.lengthSq() < 1e-4f) Vec3.RIGHT else it.normalized() }
                for (cell in 0..3) for (scale in listOf(0f, 1f)) {
                    packed.addRay(dab, along.x, along.y, 8f * scale, 72f * scale, cell)
                    reference.addDab(point, along, right, normal, 8f * scale, 72f * scale, cell, a, b, basePinned = true)
                }
            }
        }
        assertArrayEquals(reference.finishQuads(emptyArray()).packedVertices(),
            packed.finishQuads(emptyArray()).packedVertices(), 0f)
    }

    @Test fun rapidSwitchesAndInputChangesDoNotReuseTheLastView() {
        val cabin = Vec3(0f, 226.6f, -64f)
        val station = CanvasFrame(cabin).station
        val eyes = listOf(cabin + Vec3(1.45f, 1.62f, -.35f), Vec3(station.x, cabin.y + 1.35f, station.z),
            cabin + Vec3(.2f, 1.76f, -2.04f), cabin + Vec3(0f, 1.4f, 2.18f))
        val pool = stream()
        val scratch = pool.packedVertices()
        val dab = pool.rayDab()
        val wave = AuroraRippleState(arrayOf(AuroraRippleWave(true, -.4f, .32f, strength = .81f)))
        fun draw(b: StrokeMeshBuilder, view: CabinSight?, direction: Float, pressure: Float) {
            scene.updateAuroraRays(b, seeds, 1.5f, 1.23f, rippleState = wave,
                brushDirection = direction, brushPressure = pressure, sight = view)
            assertEquals(view == null, b.vertexCount == 5800)
            b.finishQuads(emptyArray())
        }
        val views = eyes.map { CabinSight.inside(cabin, it, it + Vec3(-.17f, .09f, .12f)) }
        assertTrue(views.take(3).all { it != null } && views.last() == null)
        draw(pool, null, 1f, 1f)
        val original = scratch.copyOf()
        for (i in listOf(0, 1, 3, 1, 0, 2, 3)) {
            wave.waves[0].active = i % 2 == 0
            val fresh = stream()
            draw(pool, views[i], -1f, .4f)
            draw(fresh, views[i], -1f, .4f)
            assertSame(dab, pool.rayDab())
            assertSame(scratch, pool.packedVertices())
            assertNotSame(dab.colors, fresh.rayDab().colors)
            assertTrue(scratch.contentEquals(fresh.packedVertices()))
            assertFalse(scratch.contentEquals(original))
        }
        wave.waves[0].active = true
        draw(pool, null, 1f, 1f)
        assertTrue(original.contentEquals(scratch))
    }

    @Test fun preparationAndLiveBuilderCanReadTheSameSeedsIndependently() {
        val live = stream()
        val expected = stream()
        val preparing = stream()
        fun run(b: StrokeMeshBuilder, direction: Float) {
            repeat(32) { scene.updateAuroraRays(b, seeds, it / 30f, 1f, brushDirection = direction, brushPressure = .75f) }
        }
        run(expected, 1f)
        val preparation = java.util.concurrent.FutureTask { run(preparing, -1f) }
        Thread(preparation).start()
        run(live, 1f)
        preparation.get()
        assertTrue(expected.packedVertices().contentEquals(live.packedVertices()))
        run(expected, -1f)
        assertTrue(expected.packedVertices().contentEquals(preparing.packedVertices()))
    }
}
