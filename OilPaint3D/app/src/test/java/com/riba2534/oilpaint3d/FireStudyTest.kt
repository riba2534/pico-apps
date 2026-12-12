package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.interaction.*
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.*
import com.riba2534.oilpaint3d.scene.AutumnSceneBuilder
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.abs

class FireStudyTest {
    private val frame = CanvasFrame(Vec3(-18f, 226.6f, -64f))

    private fun FireStudy.ray(p: Vec3, force: Float, valid: Boolean = true) =
        input(SceneId.AURORA, frame, frame.station, (p - frame.station).normalized(), force, valid)

    private fun FireStudy.draw(reverse: Boolean = false, force: Float = .64f) {
        val row = lines.size
        ray(frame.center, 0f)
        for (i in 0..12) {
            val p = guide(row, (if (reverse) 12 - i else i) / 12f)
            ray(frame.point(p.x, p.y), force)
        }
        ray(frame.center, 0f)
    }

    private fun sealed() = FireStudy().apply {
        enter()
        dip()
        repeat(3) { draw(it == 1) }
        assertEquals(StudyStep.SEAL, step)
    }

    @Test fun linenBackingAndHitsShareTheTiltedBasis() {
        for (x in listOf(-.40f, 0f, .40f)) for (y in listOf(-.30f, 0f, .30f)) {
            val target = frame.point(x, y)
            val p = frame.hit(frame.station, target - frame.station)!!
            assertEquals(x, p.x, .00003f)
            assertEquals(y, p.y, .00003f)
            val backFront = frame.point(x, y, CanvasFrame.BACK + CanvasFrame.THICKNESS / 2)
            assertEquals(-.005f, frame.local(backFront).z, .00003f)
            assertFalse(frame.aimedAt(frame.gold, frame.station, target - frame.station))
        }
        assertNull(frame.hit(frame.station, frame.point(.42f, 0f) - frame.station))
        assertNull(frame.hit(frame.station, frame.right))
        assertNull(frame.hit(frame.station, frame.normal))
        assertNull(frame.hit(frame.center - frame.normal, frame.normal))
        assertNull(frame.hit(frame.center + frame.normal * 3f, -frame.normal))
        assertNull(frame.hit(frame.station, Vec3(Float.NaN, 0f, 0f)))
    }

    @Test fun pickupRequiresReleaseAndValidContactUndoIsSpatial() {
        val game = FireStudy()
        assertFalse(game.ray(frame.gold, .8f))
        game.enter()
        game.ray(frame.gold, .8f)
        assertEquals(StudyStep.GOLD, game.step)
        game.ray(frame.gold, 0f)
        game.ray(frame.gold, .8f)
        game.ray(frame.center, .8f)
        assertTrue(game.wet.isEmpty())
        game.draw(force = .39f)
        assertEquals(1, game.lines.size)
        assertEquals(1f, game.direction)
        assertEquals(.39f, game.pressure, .001f)
        game.draw(true, .94f)
        assertEquals(-1f, game.direction)
        assertEquals(.94f, game.pressure, .001f)
        game.ray(frame.undo, .5f)
        assertEquals(1, game.lines.size)
        assertEquals(1, game.undos)
        game.leave()
        assertFalse(game.ray(frame.undo, .6f))
    }

    @Test fun anAirSwingTeleportMissOrLostFocusCannotCloseAGap() {
        val g = FireStudy().apply { enter(); dip() }
        g.trace(g.guide(0, 0f), .8f)
        g.trace(g.guide(0, 1f), .8f)
        assertFalse(g.lift())
        repeat(21) { g.trace(g.guide(1, it / 20f), .8f) }
        assertFalse(g.lift())
        g.ray(frame.center, 0f)
        g.ray(frame.point(.04f, -.08f), .5f)
        g.ray(frame.center, 0f, false)
        assertTrue(g.wet.isEmpty())
        g.ray(frame.center, .7f)
        assertTrue(g.wet.isEmpty())
        g.ray(frame.center, 0f)
        repeat(10) { g.ray(frame.point(.6f, -.04f), .6f) }
        g.ray(frame.center, 0f)
        assertTrue(g.lines.isEmpty())
        g.draw()
        assertEquals(1, g.lines.size)
    }

    @Test fun assistedStrokeUsesTheSameSurfaceAndCanBeInterrupted() {
        val game = FireStudy().apply { enter(); dip(); assist(false) }
        repeat(42) { game.paintAlong(frame, .02f) }
        assertNotNull(game.cursor)
        assertTrue(game.wet.size > 3)
        game.undo()
        assertTrue(game.lines.isEmpty() && game.wet.isEmpty())
        game.assist(true)
        repeat(340) { game.paintAlong(frame, .011f) }
        assertEquals(-1f, game.direction)
        assertEquals(1, game.lines.size)
        val vertices = StrokeMeshBuilder(300)
        StudyRenderer.writeRidges(vertices, frame, game, 1f)
        assertEquals(1152, vertices.vertexCount)
        assertEquals(4572, vertices.indexCount)
        for (i in game.lines.first().marks.indices) {
            val k = (3 * i + 1) * 3
            val p = frame.local(Vec3(vertices.pos[k], vertices.pos[k + 1], vertices.pos[k + 2]))
            val mark = game.lines.first().marks[i]
            assertEquals(mark.xy.x, p.x, .00005f)
            assertEquals(mark.xy.y, p.y, .00005f)
            assertEquals(.00265f + .002f * mark.pressure, p.z, .00005f)
        }
    }

    @Test fun savedReturnWrongBankRetryAndNextEdition() {
        val g = FireStudy.restore(sealed().encode())
        assertFalse(g.active)
        g.enter()
        g.startWater()
        g.direct(-1f)
        repeat(50) { g.tick(.02f) }
        g.leave()
        val elapsed = g.elapsed
        g.tick(.03f)
        assertEquals(elapsed, g.elapsed)
        g.enter()
        repeat(420) { g.tick(.02f) }
        assertEquals(StudyStep.MISSED, g.step)
        g.startWater()
        g.direct(1f)
        repeat(425) { g.tick(.02f) }
        assertEquals(StudyStep.COMPLETE, g.step)
        val restored = FireStudy.restore(g.encode())
        assertEquals(g.encode(), restored.encode())
        assertEquals(2, restored.attempts)
        restored.again()
        assertEquals(StudyStep.GOLD, restored.step)
        assertTrue(restored.lines.isEmpty())
        assertTrue(restored.bay < 0f)
    }

    @Test fun badSaveAndUndoAfterSwitchCannotInventLines() {
        val g = sealed()
        val c = InteractionCoordinator().apply { study = g }
        c.onSceneChanged()
        assertEquals(3, g.lines.size)
        g.startWater()
        g.direct(1f)
        g.tick(.05f)
        g.undo()
        assertFalse(g.running)
        assertEquals(StudyStep.TRACE, g.step)
        assertEquals(2, g.lines.size)
        assertEquals(2, FireStudy.restore(g.encode()).lines.size)
        for (s in listOf(null, "1,0,COMPLETE,0,0,3", g.encode().replaceFirst("0.64", "NaN"), "x".repeat(24001))) {
            assertEquals(StudyStep.GOLD, FireStudy.restore(s).step)
        }
    }

    @Test fun aimingAtEitherRingMatchesItsButtonFromSeatedAndStandingHandPoses() {
        val water = AutumnTerrain()
        val loco = WandererLocomotion(water, water.spawn, 0f, 0f)
        val bay = Viewpoint("bay", "回水湾", 7.62f, -14.48f, -2.16f, 0f)
        val piles = Viewpoint("piles", "桥桩分流", 9.81f, -12.72f, 1.16f, 0f)
        for (vp in listOf(bay, piles)) for (reverse in listOf(false, true)) {
            val yaw = vp.yaw
            val turn = Quat.fromYaw(yaw)
            for (edition in 0..2) for (sit in listOf(true, false)) for (shift in listOf(0f, -.45f, .45f)) {
                val g = FireStudy.restore("1,$edition,GOLD,0,0,0")
                g.enter()
                g.dip()
                repeat(3) {
                    g.assist(reverse)
                    repeat(330) { g.paintAlong(frame, 1f / 90f) }
                }
                g.startWater()
                val c = InteractionCoordinator().apply { canvas = frame; study = g }
                loco.teleport(vp.x, vp.z, yaw, 0f)
                if (sit) loco.sitByStream(if (vp == bay) .64f else .46f)
                val head = Vec3(shift, 0f, 0f)
                val eye = loco.trackedEye(Vec3.ZERO, 0f, head)
                val hand = Vec3(.26f, -.28f, -.36f)
                val origin = eye + turn.rotate(hand)
                fun aim(bay: Float, force: Float) {
                    val goal = water.flowPoint(AutumnTerrain.BAY_U, bay)
                    val rot = Quat.lookRotation(turn.conjugate().rotate(goal - origin))
                    val snapshot = DualControllerSnapshot(rightPose = HandPoseSnapshot(true, head + hand, rot),
                        rightAction = HandActionSnapshot(triggerValue = force), hasActionSignal = true, actionAgeSec = 0f)
                    c.update(.016f, SceneId.AUTUMN, eye, head, 0f, yaw, 0f, true, StagePanelPose(), snapshot, water)
                }
                val sign = kotlin.math.sign(g.bay)
                aim(g.bay, 0f)
                aim(-g.bay, .8f)
                assertEquals(-sign, g.steer)
                repeat(800) { g.tick(1f / 90f) }
                assertEquals(StudyStep.MISSED, g.step)
                g.startWater()
                aim(g.bay, 0f)
                aim(g.bay, .8f)
                assertEquals(sign, g.steer)
                val assisted = FireStudy.restore(g.encode()).apply { enter(); direct(sign) }
                repeat(800) { g.tick(1f / 90f); assisted.tick(1f / 90f) }
                assertEquals(StudyStep.COMPLETE, g.step)
                assertEquals(assisted.caught, g.caught)
                assertArrayEquals(assisted.lateral, g.lateral, 0f)
                assertEquals(0, c.brushBuffer.activeCount)
            }
        }
    }

    @Test fun allSettledLeafCountsKeepExactPositionsAndLegacyCountsWithoutResaving() {
        val water = AutumnTerrain(81)
        val outcomes = mutableSetOf<Int>()
        for (i in 0..100) {
            val g = sealed()
            g.startWater()
            g.direct(i / 100f)
            repeat(800) { g.tick(1f / 90f) }
            if (!outcomes.add(g.caught)) continue
            val saved = g.encode()
            val restored = FireStudy.restore(saved)
            restored.enter()
            assertEquals(g.step, restored.step)
            assertEquals(g.caught, restored.caught)
            assertEquals(saved, restored.encode())
            assertArrayEquals(g.lateral, restored.lateral, 0f)
            for (k in 0..2) assertEquals(g.streamPoint(water, k, 1f), restored.streamPoint(water, k, 1f))
            val header = saved.substringBefore('|').split(',').take(6).joinToString(",").replaceFirst("2,", "1,")
            val legacy = header + "|" + saved.substringAfter('|')
            val old = FireStudy.restore(legacy)
            old.enter()
            assertEquals(legacy, old.encode())
            assertEquals(0, old.savedRevision)
            assertEquals(3, old.lateral.toSet().size)
            assertEquals(g.caught, old.lateral.count { abs(it - old.bay) <= .29f })
            val corrupt = FireStudy.restore(saved.replaceFirst(",${g.lateral[0]},", ",NaN,"))
            assertEquals(g.caught, corrupt.caught)
            assertTrue(corrupt.lateral.all { it.isFinite() })
            restored.undo()
            assertEquals(StudyStep.TRACE, FireStudy.restore(restored.encode()).step)
        }
        assertEquals(setOf(0, 1, 2, 3), outcomes)
    }

    @Test fun crossingTheStreamIsContinuousAndInvalidRaysDoNotStartSteering() {
        val water = AutumnTerrain(81)
        val hand = Vec3(7.62f, 1.1f, -14.48f)
        for (step in -10..10) {
            val aim = step / 10f
            val dir = (water.flowPoint(AutumnTerrain.BAY_U, aim * AutumnTerrain.BAY_OFFSET) - hand).normalized()
            assertEquals(aim, water.baySteering(hand, dir)!!, .00001f)
            assertNull(water.baySteering(hand, -dir))
        }
        assertNull(water.baySteering(hand, Vec3.UP))
        assertNull(water.baySteering(hand, Vec3(Float.NaN, 0f, 0f)))
    }

    @Test fun clearAndRedrawInTheSameTickAtCapacityBoundaries() {
        for (n in listOf(0, 1, 191, 192, 193, 385)) {
            val b = SpatialBrushRingBuffer()
            fun stroke(i: Int) = b.tryEmit(SceneId.AURORA, Vec3(.08f * i, 1f, 0f), Quat.IDENTITY,
                Vec3(1f, 0f, 0f), Vec3(0f, 1f, 1f), .8f)
            assertFalse(stroke(0))
            for (i in 1..n) assertTrue(stroke(i))
            assertEquals(minOf(192, 2 * n), b.activeCount)
            b.fastDissolve()
            val count = b.totalEmitted
            assertTrue(stroke(n + 1))
            val fresh = (b.totalEmitted - count).toInt()
            repeat(24) { b.step(.01f) }
            assertEquals(fresh, b.activeCount)
            b.clear()
            assertFalse(stroke(n + 2))
            assertEquals(0, b.activeCount)
        }
    }

    @Test fun fastSamplesSubdivideAndTeleportReanchors() {
        val b = SpatialBrushRingBuffer()
        fun emit(x: Float) = b.tryEmit(SceneId.AUTUMN, Vec3(x, 0f, 0f), Quat.IDENTITY,
            Vec3.RIGHT * 3f, Vec3.UP, 1f)
        assertFalse(emit(0f))
        assertTrue(emit(.73f))
        assertEquals(8, b.activeCount)
        val mesh = StrokeMeshBuilder(192)
        b.writeToMesh(mesh, Vec3.UP)
        for (i in 0..7) {
            val center = (0..3).sumOf { mesh.pos[(4 * i + it) * 3].toDouble() } / 4
            assertEquals(.73 * (i + .5) / 8, center, .0001)
            assertTrue(mesh.col[16 * i + 3] >= .79f)
        }
        assertFalse(emit(2f))
        assertTrue(emit(2.12f))
        assertEquals(10, b.activeCount)
    }

    @Test fun listenerAndPassiveControllerRetainTrackedSpaceUnderLocomotion() {
        val terrain = AuroraTerrain(33)
        val loco = WandererLocomotion(terrain, terrain.spawn, .92f, 0f)
        val anchor = Vec3(0f, 1.6f, 0f)
        val head = Vec3(.3f, 1.2f, -.17f)
        val eye = loco.trackedEye(anchor, .18f, head)
        val (origin, rot) = loco.worldRootTransform(anchor, .18f)
        assertTrue((origin + rot.rotate(eye)).distanceTo(head) < .0001f)
        val magic = SceneMagicSimulation()
        val hand = HandPoseSnapshot(true, Vec3(.2f, 1.2f, -.3f))
        repeat(60) { i ->
            val result = magic.step(.015f, SceneId.AUTUMN, eye + Vec3.RIGHT * (i * .09f),
                head, 0f, i * .15f, true, HandPoseSnapshot(), hand, 0f, 0f, false, false)
            assertFalse(result.autumnBurstFired)
            assertEquals(Vec3.ZERO, magic.rightVelWorld)
        }
    }

    @Test fun archiveValidatesChecksumsBeforeUsingFieldsAndPackedGeometry() {
        val files = mutableMapOf<String, ByteArrayOutputStream>()
        val out = PaintArchive(save = { key -> ByteArrayOutputStream().also { files[key] = it } })
        val input = PaintArchive(open = { files.getValue(it).toByteArray().inputStream() })
        val a = floatArrayOf(1f, 2f, -3f)
        out.fields("height", a) {}
        val target = FloatArray(3)
        input.fields("height", target) { fail() }
        assertArrayEquals(a, target, 0f)
        files.getValue("height.oil").apply { reset(); write(1) }
        input.fields("height", target) { target.fill(-1f) }
        assertTrue(target.all { it == -1f })
        val mesh = StrokeMeshBuilder(1).apply { addBox(Vec3.ZERO, 1f, 1f, 1f) { _, _ -> Rgb(1f, .5f, 0f) } }
        out.mesh("cube") { mesh }
        val baked = input.mesh("cube") { error("unexpected fallback") }
        assertEquals(mesh.vertexCount, baked.vertexCount)
        assertEquals(mesh.indexCount, baked.indexCount)
        assertArrayEquals(mesh.indices.copyOf(mesh.indexCount), baked.indices)
        val data = files.getValue("cube.oil")
        val broken = data.toByteArray()
        broken[broken.lastIndex] = (broken.last().toInt() xor 1).toByte()
        data.reset()
        data.write(broken)
        assertSame(mesh, input.mesh("cube") { mesh })
    }

    @Test fun allFortyEightDriftingLeavesStayParallelToWater() {
        val terrain = AutumnTerrain(81)
        val birds = AutumnSceneBuilder.buildBirdSeeds()
        val seeds = AutumnSceneBuilder.buildStreamDriftSeeds()
        val mesh = StrokeMeshBuilder(240)
        for (time in listOf(0f, .25f, 5f, 13f, 600f)) {
            AutumnSceneBuilder.updateLivingStreamAndBirds(mesh, birds, seeds, terrain, time)
            for (k in 42 * 4 until (42 + 48) * 4) {
                val x = mesh.pos[k * 3]
                val y = mesh.pos[k * 3 + 1]
                val z = mesh.pos[k * 3 + 2]
                assertEquals(.016f, y - terrain.streamWaterHeightAt(x, z), .00005f)
            }
        }
        for (j in -8..8) {
            var previous = terrain.flowPoint(.4f, .1f * j)
            for (i in 401..600) {
                val p = terrain.flowPoint(.001f * i, .1f * j)
                assertTrue("continuous flow at $i / $j", previous.distanceTo(p) < .27f)
                previous = p
                assertTrue(abs(p.y - terrain.streamWaterHeightAt(p.x, p.z)) < .000001f)
            }
        }
    }

    @Test fun streamingKeepsPackedAttributesTopologyAndSmallHandLight() {
        val dynamic = StrokeMeshBuilder(2)
        val reference = StrokeMeshBuilder(2)
        val magic = SceneMagicSimulation()
        magic.writeLantern(dynamic, Vec3.ZERO, true)
        val indices = dynamic.indices.copyOf()
        dynamic.streamVertices()
        repeat(12) { i ->
            val right = HandPoseSnapshot(true, Vec3(.4f + i * .02f, 1.24f, -.3f))
            magic.step(.02f, SceneId.AURORA, Vec3.UP, Vec3.ZERO, 0f, 0f,
                true, HandPoseSnapshot(), right, 0f, .63f, false, false)
            magic.writeLantern(dynamic, Vec3.UP)
            magic.writeLantern(reference, Vec3.UP)
            assertArrayEquals(reference.packedVertices(), dynamic.packedVertices(), .000001f)
            assertArrayEquals(indices, dynamic.indices)
            assertEquals(384, dynamic.packedVertices().size * 4)
            assertEquals(12, dynamic.indexCount)
        }
        for (m in listOf(reference, dynamic)) {
            m.clearForRewrite()
            repeat(2) {
                m.addDab(Vec3.UP, Vec3.RIGHT, Vec3.UP, Vec3.FORWARD, 1f, .2f, 3,
                    Rgb(.011f, .33f, .811f), Rgb(.75f, .999f, 1.36f), flipV = true)
            }
        }
        assertArrayEquals(reference.packedVertices(), dynamic.packedVertices(), .000002f)
    }

    @Test fun staleInputCannotPaintUntilTriggerReleasedAndSceneSwitchClears() {
        val c = InteractionCoordinator()
        fun input(x: Float, trigger: Float, age: Float = 0f) {
            val hand = HandPoseSnapshot(true, Vec3(x, -.2f, -.4f))
            val snapshot = DualControllerSnapshot(rightPose = hand, rightAction = HandActionSnapshot(
                triggerValue = trigger), hasActionSignal = true, actionAgeSec = age)
            c.update(.02f, SceneId.AURORA, Vec3.UP, Vec3.ZERO, 0f, 0f, 0f,
                true, StagePanelPose(), snapshot)
        }
        input(.01f, 0f)
        input(.10f, .7f, .5f)
        input(.20f, .7f)
        input(.30f, .7f)
        assertEquals(0, c.brushBuffer.activeCount)
        input(.31f, 0f)
        input(.31f, .8f)
        input(.46f, .8f)
        assertTrue(c.brushBuffer.activeCount > 0)
        c.onSceneChanged()
        input(.55f, .9f)
        input(.67f, .9f)
        assertEquals(0, c.brushBuffer.activeCount)
    }

    @Test fun repeatedCrossingsPreserveSavedInkButDropWetSamples() {
        val coordinator = InteractionCoordinator()
        val g = coordinator.study
        coordinator.canvas = frame
        g.enter()
        g.dip()
        g.draw()
        g.ray(frame.point(.04f, -.145f), .7f)
        assertTrue(g.wet.isNotEmpty())
        val save = g.encode()
        repeat(6) {
            coordinator.onSceneChanged()
            assertTrue(g.wet.isEmpty())
            assertEquals(save, g.encode())
            assertEquals(save, FireStudy.restore(save).encode())
        }
        g.leave()
        assertFalse(g.ray(frame.gold, .7f))
        assertEquals(save, g.encode())
    }

    @Test fun bakedTerrainRestoresElevationCollisionsAndShadowAtBothScales() {
        val files = mutableMapOf<String, ByteArrayOutputStream>()
        val out = PaintArchive(save = { key -> ByteArrayOutputStream().also { files[key] = it } })
        val input = PaintArchive(open = { files.getValue(it).toByteArray().inputStream() },
            log = { assertFalse(it, it.contains("fallback")) })
        val snow = AuroraTerrain(81, out)
        val restoredSnow = AuroraTerrain(81, input)
        val wood = AutumnTerrain(81, out)
        val restoredWood = AutumnTerrain(81, input)
        assertEquals(snow.treeColliders, restoredSnow.treeColliders)
        assertEquals(wood.treeColliders, restoredWood.treeColliders)
        for (i in -40..40) {
            val x = i * .45f
            val z = i * 1.33f
            assertEquals(snow.heightAt(x, z), restoredSnow.heightAt(x, z), 0f)
            assertEquals(wood.heightAt(x, z), restoredWood.heightAt(x, z), 0f)
            assertEquals(snow.woodSunAt(x, 225f, z), restoredSnow.woodSunAt(x, 225f, z), 0f)
            assertEquals(wood.woodSunAt(x, 1f, z), restoredWood.woodSunAt(x, 1f, z), 0f)
        }
    }

    @Test fun pressureAndDirectionReachRealAuroraGeometry() {
        val seeds = AuroraSceneBuilder.buildRaySeeds()
        val b = StrokeMeshBuilder(seeds.size)
        fun render(direction: Float, pressure: Float): FloatArray {
            AuroraSceneBuilder.updateAuroraRays(b, seeds, 1.52f, 1f,
                brushDirection = direction, brushPressure = pressure)
            assertEquals(seeds.size * 4, b.vertexCount)
            return b.packedVertices().copyOf()
        }
        val blank = render(0f, 0f)
        assertArrayEquals(blank, render(-1f, 0f), 0f)
        val thin = render(1f, .35f)
        val thick = render(1f, .95f)
        val reverse = render(-1f, .95f)
        assertTrue(blank.indices.count { abs(thin[it] - thick[it]) > .01f } > 500)
        assertTrue(blank.indices.count { abs(reverse[it] - thick[it]) > .01f } > 500)
        val veil = AuroraSceneBuilder.buildAuroraVeilStrokes()
        assertEquals(2314 * 4, veil.vertexCount)
    }

    @Test fun windowViewKeepsTheGlassAheadAndTheHeadFree() {
        val terrain = AuroraTerrain(81)
        val w = terrain.easel.northWindow
        val loco = WandererLocomotion(terrain, terrain.spawn, 0f, 0f)
        loco.teleport(w.x, w.z + 1.25f, 0f, 0f)
        val standing = loco.worldEyePosition()
        loco.sitByWindow()
        val seated = loco.worldEyePosition()
        assertEquals(w.y - .105f, seated.y, .001f)
        assertEquals(1.25f, seated.z - w.z, .001f)
        val head = Vec3(.1f, -.12f, .16f)
        assertEquals(seated + head, loco.trackedEye(Vec3.ZERO, 0f, head))
        loco.teleport(w.x, w.z + 1.25f, 0f, 0f)
        assertEquals(standing, loco.worldEyePosition())
    }

    @Test fun seatedWaterViewRetainsHeadParallaxAndStandingReset() {
        val t = AutumnTerrain()
        val loco = WandererLocomotion(t, t.spawn, 0f, 0f)
        for (p in listOf(Vec2(9.81f, -12.72f), Vec2(7.62f, -14.48f))) {
            loco.teleport(p.x, p.y, 1.16f, 0f)
            val standing = loco.worldEyePosition()
            loco.sitByStream(.46f)
            val seated = loco.worldEyePosition()
            assertTrue(standing.y > seated.y)
            assertTrue(seated.y > t.streamWaterHeightAt(p.x, p.y) + .44f)
            val offset = Vec3(.3f, -.2f, .1f)
            assertEquals(offset.length(), (loco.trackedEye(Vec3.ZERO, 0f, offset) - seated).length(), .00001f)
            loco.teleport(p.x, p.y, 1.16f, 0f)
            assertEquals(standing, loco.worldEyePosition())
        }
    }
}
