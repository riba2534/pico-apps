package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.interaction.FireStudy
import com.riba2534.oilpaint3d.interaction.StudyStep
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.scene.AuroraCabinBuilder
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CabinAndStreamTest {
    private val snow = AuroraTerrain(81)

    private fun StrokeMeshBuilder.at(i: Int) = Vec3(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])

    @Test fun paneHasOnlyFourCornerDabsAndNoPlankSeams() {
        val glass = snow.easel.northWindow
        val cabin = AuroraCabinBuilder.build(snow)
        val frost = cabin.translucentFrost
        val corners = mutableSetOf<Pair<Boolean, Boolean>>()
        var count = 0
        for (i in 0 until frost.vertexCount) {
            val p = frost.at(i) - glass
            if (abs(p.z) > .1f) continue
            count++
            assertTrue(abs(p.x) in .36f.. .54f && abs(p.y) in .25f.. .41f)
            assertEquals(-.024f, p.z, .0001f)
            corners.add((p.x > 0f) to (p.y > 0f))
        }
        assertEquals(4, corners.size)
        assertEquals(16, count)
        var planks = 0
        val b = cabin.strokes
        for (i in 0 until b.vertexCount step 4) {
            val p = b.at(i) - glass
            if (p.z !in .153f.. .161f || b.nrm[i * 3 + 2] < .999f) continue
            val q = b.at(i + 2) - glass
            if (minOf(p.y, q.y) > .45f || maxOf(p.y, q.y) < -.45f) continue
            planks++
            assertTrue("wood at $p to $q", maxOf(p.x, q.x) <= -.57f || minOf(p.x, q.x) >= .57f)
        }
        assertTrue(planks > 0)
    }

    @Test fun reflectedColourAndHaloFitBehindUpperLightsAtAllTilts() {
        val core = StrokeMeshBuilder(32)
        val halo = StrokeMeshBuilder(32)
        val window = snow.easel.northWindow
        for (direction in listOf(-1f, 1f)) for (pressure in listOf(0f, .22f, .71f, 1f)) for (k in 0..48) {
            core.clearForRewrite()
            halo.clearForRewrite()
            AuroraCabinBuilder.reflectAurora(core, halo, window, direction, pressure, k * .29f)
            for (b in listOf(core, halo)) {
                assertEquals(if (pressure == 0f) 0 else 128, b.vertexCount)
                for (v in 0 until b.vertexCount) {
                    val p = b.at(v) - window
                    assertTrue("reflection at $p", abs(p.x) in .03f.. .54f &&
                        p.y in .03f.. .413f && p.z in -.019f.. -.008f)
                }
            }
        }
    }

    @Test fun separateRoutesClearAllFourPostsAndContinueDownstream() {
        val water = AutumnTerrain(81)
        val s = FireStudy()
        s.enter()
        repeat(3) {
            s.dip()
            repeat(3) { i ->
                s.assist(i == 1)
                repeat(222) { s.paintAlong(snow.easel, 1f / 60f) }
            }
            assertEquals(StudyStep.SEAL, s.step)
            s.startWater()
            for (sign in listOf(-s.bay, s.bay)) {
                s.direct(if (sign < 0f) -1f else 1f)
                repeat(510) { s.tick(1f / 60f) }
                for (i in 0..2) {
                    var p = s.streamPoint(water, i, 0f)
                    var last: Vec3? = null
                    for (j in 1..30) {
                        val t = j / 30f
                        val q = s.streamPoint(water, i, t)
                        val d = q - p
                        val tangent = water.sampleStream(.466f + .151f * t).second
                        assertTrue(d.x * tangent.x + d.z * tangent.y > .30f)
                        assertTrue(d.length() < .57f)
                        last?.let { assertTrue(it.dot(d.normalized()) > .97f) }
                        last = d.normalized()
                        for (k in 0..8) {
                            val at = p.lerpTo(q, k / 8f)
                            val coords = water.bridgeLocalCoords(at.x, at.z)
                            val along = abs(coords.x) - AutumnTerrain.BRIDGE_HALF_LEN * .34f
                            val across = abs(coords.y) - (AutumnTerrain.BRIDGE_HALF_W - .06f)
                            assertTrue("pile at $at", along * along + across * across > .30f * .30f)
                            assertEquals(water.streamWaterHeightAt(at.x, at.z), at.y, .00001f)
                        }
                        if (i > 0 && j <= 14) assertTrue(q.distanceTo(s.streamPoint(water, i - 1, t)) > .28f)
                        p = q
                    }
                }
                if (sign != s.bay) {
                    assertEquals(StudyStep.MISSED, s.step)
                    s.startWater()
                }
            }
            assertEquals(StudyStep.COMPLETE, s.step)
            s.again()
        }
    }

    @Test fun uploadCapacityFallbackClearsOldVerticesAndHandlesEmptyViews() {
        fun write(b: StrokeMeshBuilder, n: Int) {
            b.clearForRewrite()
            repeat(n) { b.addDab(Vec3.UP * (it + 1f), Vec3.UP, Vec3.RIGHT, Vec3.FORWARD,
                .2f, .3f, 4, Rgb(.5f, .4f, .1f), Rgb(.8f, .6f, .2f)) }
        }
        fun create(n: Int) = StrokeMeshBuilder(n).also { write(it, n); it.streamVertices() }
        val full = create(10)
        val sizes = listOf(4, 6, 8)
        val smaller = sizes.map(::create).toTypedArray()
        for (n in listOf(10, 4, 1, 5, 6, 8, 9, 7, 5, 0, 10)) {
            write(full, n)
            val b = full.finishQuads(smaller)
            assertEquals(sizes.firstOrNull { n <= it } ?: 10, b.vertexCount / 4)
            val expected = StrokeMeshBuilder(n).also { write(it, n) }.packedVertices()
            val packed = b.packedVertices()
            for (i in 0 until b.vertexCount * 12) assertEquals(if (i < n * 48) expected[i] else 0f, packed[i], .00001f)
        }
    }

    @Test fun movingCurtainsMatchTheUncachedPigmentsForAllSeeds() {
        val seeds = AuroraSceneBuilder.buildRaySeeds()
        assertEquals(1450, seeds.size)
        for (seed in seeds) {
            val r = seed.r
            val q = seed.q
            val start = when (seed.kind) {
                0 -> if (r.x < .55f) (q.y - .35f) * .04f else seed.s0 * .65f
                1 -> seed.s0 * .5f
                else -> (q.y - .5f) * .025f
            }
            assertEquals(start, seed.start, 0f)
            for (intensity in listOf(0f, .35f, .53f, 1.7f)) {
                val tip = minOf(1.05f, start + .25f + .4f * intensity)
                val base = when (seed.kind) {
                    0, 1 -> OilColor.curtainColour(start, intensity)
                    2 -> Rgb(.45f, 1f, .46f).mix(Rgb(.85f, 1f, .82f), .35f + .45f * r.x)
                    else -> Rgb(.95f, .28f, .62f).mix(Rgb(.75f, .22f, .88f), r.x)
                }
                val cap = when (seed.kind) {
                    0 -> OilColor.curtainColour(tip, intensity)
                    1 -> OilColor.curtainColour(minOf(1f, start + (.36f + .32f * r.z)), intensity)
                    2 -> Rgb(.08f, .92f, .55f)
                    else -> Rgb(.55f, .15f, .75f)
                }
                assertEquals(OilColor.jitter(base, r.y, r.z, r.x, .22f), seed.bottom(intensity))
                assertEquals(OilColor.jitter(cap, q.y, q.z, q.x, .22f), seed.top(tip, intensity))
            }
        }
    }

    @Test fun tieredRayUploadsKeepEveryVisibleVertexAndTheSameTriangleOrder() {
        val seeds = AuroraSceneBuilder.buildRaySeeds()
        fun pool(n: Int) = StrokeMeshBuilder(n).apply {
            repeat(n) { addDab(Vec3.ZERO, Vec3.UP, Vec3.RIGHT, Vec3.FORWARD, 0f, 0f, 0,
                Rgb(0f, 0f, 0f), Rgb(0f, 0f, 0f)) }
            streamVertices()
        }
        val full = pool(seeds.size)
        val smaller = arrayOf(pool(384), pool(768), pool(1056))
        val reference = pool(seeds.size)
        val sizes = mutableSetOf<Int>()
        for (offset in listOf(Vec3(1.45f, 1.62f, -.35f), Vec3(-.25f, 1.345f, -1.29f), Vec3.ZERO)) {
            val eye = snow.cabin + offset
            val sight = if (offset == Vec3.ZERO) null else CabinSight.inside(snow.cabin, eye, eye)
            for (t in listOf(0f, 11f, 60f, 130f)) for (force in listOf(0f, .71f, 1f)) {
                for (b in listOf(reference, full)) {
                    AuroraSceneBuilder.updateAuroraRays(b, seeds, t, 1.2f,
                        brushDirection = -1f, brushPressure = force, sight = sight)
                }
                val visible = full.vertexCount
                reference.finishQuads(emptyArray())
                val dst = full.finishQuads(smaller)
                sizes += dst.vertexCount / 4
                assertTrue(dst.vertexCount >= visible)
                assertArrayEquals(reference.packedVertices().copyOf(dst.vertexCount * 12), dst.packedVertices(), 0f)
                assertArrayEquals(reference.indices.copyOf(dst.indexCount), dst.indices.copyOf(dst.indexCount))
            }
        }
        assertEquals(setOf(384, 768, 1056, 1450), sizes)
    }

    // Independent ray/plane intersection oracle. Sample both eyes plus a small
    // translation during the two ticks between successive mesh rewrites.
    private fun throughOpening(head: Vec3, p: Vec3): Boolean {
        val v = p - head
        fun side(z: Float, x0: Float, x1: Float, sill: Float = 1f, lintel: Float = 1.9f): Boolean {
            val t = (z - head.z) / v.z
            return t in 0f..1f && head.x + t * v.x in x0..x1 && head.y + t * v.y in sill..lintel
        }
        val t = (3f - head.x) / v.x
        return side(-2.4f, -.82f, .32f) || side(2.4f, -1.70f, -.60f) ||
            side(2.4f, 1.25f, 2.25f, 0f, 2f) ||
            t in 0f..1f && head.z + t * v.z in .1f..1.3f && head.y + t * v.y in 1f..1.9f
    }

    @Test fun indoorCullingRetainsVisibleSnowAndSkyInEitherEye() {
        val cabin = snow.cabin
        val rays = AuroraSceneBuilder.buildRaySeeds()
        val flakes = AuroraSceneBuilder.buildSnowSeeds(650)
        val all = StrokeMeshBuilder(rays.size)
        val clipped = StrokeMeshBuilder(rays.size)
        for (eye in listOf(Vec3(1.45f, 1.62f, -.35f), Vec3(-.25f, 1.345f, -1.29f),
            Vec3(1.74f, 1.4f, 1.63f), Vec3(2.46f, 1.69f, .58f), Vec3(-1.1f, 1.52f, -2.04f))) {
            val center = eye + Vec3(.19f, -.08f, -.14f)
            val sight = CabinSight.inside(cabin, cabin + eye, cabin + center)!!
            for (time in listOf(.6f, 17f, 114f)) for (sky in listOf(true, false)) {
                fun render(b: StrokeMeshBuilder, view: CabinSight?) {
                    if (sky) AuroraSceneBuilder.updateAuroraRays(b, rays, time, 1f,
                        brushPressure = if (time == 17f) 1f else 0f, brushDirection = -1f, sight = view)
                    else AuroraSceneBuilder.updateSnowFlurries(b, flakes, snow, cabin + eye, cabin, time, sight = view)
                }
                render(all, null)
                render(clipped, sight)
                assertTrue(clipped.vertexCount in 1 until all.vertexCount)
                val kept = (0 until clipped.vertexCount step 4).map { clipped.at(it) }.toHashSet()
                val offset = if (sky) center else -cabin
                var visible = 0
                for (i in 0 until all.vertexCount step 4) {
                    if (all.at(i) == all.at(i + 2)) continue
                    val exposed = (0..3).any { j ->
                        val p = all.at(i + j) + offset
                        throughOpening(eye + Vec3(.09f, .03f, .09f), p) ||
                            throughOpening(eye - Vec3(.09f, .03f, .09f), p)
                    }
                    if (exposed) {
                        assertTrue("lost quad $i at $eye sky=$sky", all.at(i) in kept)
                        visible++
                    }
                }
                if (!sky) assertTrue(visible > 0)
            }
        }
        assertNull(CabinSight.inside(cabin, cabin + Vec3(1.7f, 1.4f, 2.18f), cabin))
        assertNull(CabinSight.inside(cabin, snow.spawn, snow.spawn))
    }
}
