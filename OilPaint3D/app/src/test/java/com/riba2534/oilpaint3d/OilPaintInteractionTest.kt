package com.riba2534.oilpaint3d

import com.riba2534.oilpaint3d.interaction.*
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import com.riba2534.oilpaint3d.scene.AutumnSceneBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

class OilPaintInteractionTest {

    // --------------------------------------------------------- 1. Stick Deadzone, Curve & Turn Modes

    @Test
    fun radialDeadzoneAndCalligraphicCurveAreSmoothAndUnitClamped() {
        // Inside radial deadzone (0.09, 0.09) -> hypot = 0.127 < 0.14 => exact zero
        val inside = StickAndTurnProcessor.shapeRadialStick(0.09f, 0.09f)
        assertEquals(0f, inside.x, 1e-6f)
        assertEquals(0f, inside.y, 1e-6f)

        // Smooth monotonic ramp from gentle micro-step up to full speed
        val gentle = StickAndTurnProcessor.shapeRadialStick(0f, 0.35f)
        val medium = StickAndTurnProcessor.shapeRadialStick(0f, 0.68f)
        val full = StickAndTurnProcessor.shapeRadialStick(0f, 1.0f)
        assertTrue("gentle step smaller than linear for cabin finesse", gentle.y in 0.05f..0.22f)
        assertTrue("strictly monotonic curve", gentle.y < medium.y && medium.y < full.y)
        assertEquals(1.0f, full.y, 1e-5f)

        // Diagonal (1, 1) and over-range (2.5, -3.0) strictly clamped to unit circle (<= 1.0)
        val diag = StickAndTurnProcessor.shapeRadialStick(1f, 1f)
        assertEquals(1.0f, hypot(diag.x, diag.y), 1e-5f)
        val over = StickAndTurnProcessor.shapeRadialStick(2.5f, -3.0f)
        assertEquals(1.0f, hypot(over.x, over.y), 1e-5f)
    }

    @Test
    fun snapTurn30SchmittTriggerAndSmoothTurnAndAxisHysteresisWork() {
        val proc = StickAndTurnProcessor()

        // Push right stick right (+0.85) -> fires single -30 deg (-PI/6) snap turn
        val first = proc.process(0.016f, 0f, 0f, rightX = 0.85f, rightY = 0f, TurnMode.SNAP_30)
        assertTrue("snap turn fired", first.snapFired)
        assertEquals(-(PI / 6.0).toFloat(), first.snapTurnRad, 1e-5f)
        assertEquals(0f, first.smoothTurnX, 1e-6f)

        // Holding mid-zone (0.48) stays latched (hysteresis) and does NOT refire
        val mid = proc.process(0.016f, 0f, 0f, rightX = 0.48f, rightY = 0f, TurnMode.SNAP_30)
        assertFalse("Schmitt hysteresis prevents bounce", mid.snapFired)
        assertEquals(0f, mid.snapTurnRad, 1e-6f)

        // Releasing below 0.30 re-arms snap turn immediately
        proc.process(0.016f, 0f, 0f, rightX = 0.10f, rightY = 0f, TurnMode.SNAP_30)
        val leftSnap = proc.process(0.016f, 0f, 0f, rightX = -0.80f, rightY = 0f, TurnMode.SNAP_30)
        assertTrue("re-armed snap left fired", leftSnap.snapFired)
        assertEquals((PI / 6.0).toFloat(), leftSnap.snapTurnRad, 1e-5f)

        // Holding >= 0.60 continuously repeats after ~0.42s initial delay
        var repeatCount = 0
        repeat(35) {
            val r = proc.process(0.016f, 0f, 0f, rightX = -0.85f, rightY = 0f, TurnMode.SNAP_30)
            if (r.snapFired) repeatCount++
        }
        assertTrue("continuous hold repeats smoothly ($repeatCount)", repeatCount in 1..2)

        // Smooth Turn mode emits continuous smoothTurnX and zero discrete snap
        proc.reset()
        val smooth = proc.process(0.016f, 0f, 0f, rightX = 0.75f, rightY = 0f, TurnMode.SMOOTH)
        assertFalse("no snap in smooth mode", smooth.snapFired)
        assertTrue("continuous smooth turn output > 0.3", smooth.smoothTurnX > 0.3f)

        // Right-stick dominant-axis hysteresis prevents 45-degree zoom->turn flicker
        proc.reset()
        val lockZoom = proc.process(0.016f, 0f, 0f, rightX = 0.15f, rightY = 0.85f, TurnMode.SMOOTH)
        assertTrue("locked into stepBack zoom", lockZoom.stepBackDelta > 0.4f && lockZoom.smoothTurnX == 0f)
        val near45 = proc.process(0.016f, 0f, 0f, rightX = 0.52f, rightY = 0.50f, TurnMode.SMOOTH)
        assertTrue("hysteresis holds zoom near 45 deg", near45.stepBackDelta > 0f && near45.smoothTurnX == 0f)
    }

    // --------------------------------------------------------- 2. Locomotion Comfort, Collisions & Pivot

    @Test
    fun diagonalSpeedMatchesCardinalAndReleaseDeceleratesSmoothlyWithInertia() {
        val openFlatTerrain = object : TerrainField {
            override val extent: Float = 200f
            override fun heightAt(x: Float, z: Float): Float = 0f
            override fun normalAt(x: Float, z: Float): Vec3 = Vec3.UP
            override fun woodSunAt(x: Float, y: Float, z: Float): Float = 1f
            override fun resolveCollisions(x: Float, z: Float, radius: Float): Vec2 = Vec2(x, z)
            override fun isOutOfBounds(x: Float, y: Float, z: Float): Boolean = false
        }
        val cardinalLoco = WandererLocomotion(openFlatTerrain, Vec3.ZERO, 0f, initialStepBack = 0f)
        val diagLoco = WandererLocomotion(openFlatTerrain, Vec3.ZERO, 0f, initialStepBack = 0f)

        repeat(45) {
            cardinalLoco.step(0.016f, MoveInput(moveX = 0f, moveY = 1f, sprint = true))
            diagLoco.step(0.016f, MoveInput(moveX = 1f, moveY = 1f, sprint = true))
        }
        assertEquals(
            "diagonal sprint speed must equal cardinal sprint speed (no +41% bug)",
            cardinalLoco.speed,
            diagLoco.speed,
            1e-4f,
        )
        assertTrue("speed bounded by SPRINT_SPEED", diagLoco.speed <= WandererLocomotion.SPRINT_SPEED + 0.01f)

        // Release stick -> smooth inertia coast (NOT instant hard-stop!)
        val speedBeforeRelease = cardinalLoco.speed
        cardinalLoco.step(0.016f, MoveInput())
        assertTrue(
            "inertia carries momentum smoothly on first release frame (${cardinalLoco.speed} vs $speedBeforeRelease)",
            cardinalLoco.speed > speedBeforeRelease * 0.5f && cardinalLoco.speed < speedBeforeRelease,
        )
        repeat(60) { cardinalLoco.step(0.016f, MoveInput()) }
        assertEquals("settles cleanly to rest", 0f, cardinalLoco.speed, 1e-4f)
    }

    @Test
    fun steplessStepBackZoomAndAlternatingFootstepHapticsWork() {
        val terrain = AutumnTerrain(gridSize = 97)
        val loco = WandererLocomotion(terrain, terrain.spawn, 0f, initialStepBack = WandererLocomotion.DEFAULT_STEP_BACK)
        val coord = InteractionCoordinator()

        // Push Right Stick Y up (+0.85) -> smoothly zooms into 1st-person (0m)
        repeat(80) {
            loco.step(0.02f, MoveInput(stepBackDelta = 0.85f))
        }
        assertTrue("zoomed smoothly into first-person", loco.isFirstPerson && loco.stepBackDistance < 0.2f)

        // Pull Right Stick Y down (-0.95) -> smoothly zooms back out toward max step-back (11.5m)
        repeat(150) {
            loco.step(0.02f, MoveInput(stepBackDelta = -0.95f))
        }
        assertTrue("zoomed smoothly out near MAX_STEP_BACK (${loco.stepBackDistance})", loco.stepBackDistance > 10.0f)
        assertTrue("clamped at MAX_STEP_BACK", loco.stepBackDistance <= WandererLocomotion.MAX_STEP_BACK + 1e-3f)

        // Alternating L/R footstep haptics stay within PICO SDK valid ranges (0..255, 40..500, 0..1000)
        val h1 = coord.nextFootstepHaptic(indoors = false, aurora = true)
        val h2 = coord.nextFootstepHaptic(indoors = true, aurora = true)
        assertTrue("alternates hands on footsteps", h1.hand != h2.hand)
        assertTrue("haptic params valid", h1.level in 1..255 && h1.frequency in 40..500 && h1.durationMs in 1..1000)
    }

    @Test
    fun auroraCabinInsideViewpointIsClearSprintNeverTunnelsAndIndoorEyeClampsSafely() {
        val aurora = AuroraTerrain(gridSize = 129)
        val insideVp = aurora.viewpoints.first { it.id == "inside" }
        assertTrue("inside viewpoint is indoors", aurora.isIndoors(insideVp.x, insideVp.z))

        // Inside viewpoint must NOT overlap table, bed, hearth, or walls
        val resolved = aurora.resolveCollisions(insideVp.x, insideVp.z, WandererLocomotion.PLAYER_RADIUS)
        assertEquals("inside viewpoint X free of table/wall collision", insideVp.x, resolved.x, 0.02f)
        assertEquals("inside viewpoint Z free of table/wall collision", insideVp.z, resolved.y, 0.02f)

        // Sprinting full speed directly into North cabin wall at max dt=0.05s must NEVER tunnel through!
        val loco = WandererLocomotion(aurora, Vec3(aurora.cabin.x + 0.3f, aurora.cabin.y, aurora.cabin.z - 1.4f), 0f, 0f)
        repeat(40) {
            loco.step(0.05f, MoveInput(moveY = 1f, sprint = true))
        }
        assertTrue(
            "player stays inside north cabin wall (z=${loco.feetPos.z}, wall=${aurora.cabin.z - 2.5f})",
            loco.feetPos.z > aurora.cabin.z - 2.45f,
        )

        // Pulling Step-Back to 5.3m indoors clamps camera eye inside walls & below ceiling
        loco.teleport(insideVp.x, insideVp.z, insideVp.yaw, stepBack = 5.3f)
        val eye = loco.worldEyePosition()
        assertTrue("indoor eye X clamped inside cabin", eye.x in (aurora.cabin.x - 2.66f)..(aurora.cabin.x + 2.66f))
        assertTrue("indoor eye Z clamped inside cabin", eye.z in (aurora.cabin.z - 2.06f)..(aurora.cabin.z + 2.06f))
        assertTrue("indoor eye Y clamped below cabin ceiling", eye.y <= aurora.cabin.y + 2.20f)
    }

    @Test
    fun turnPivotsAroundLiveHeadPositionWithoutOrbitalSwing() {
        val terrain = AutumnTerrain(gridSize = 97)
        val loco = WandererLocomotion(terrain, terrain.spawn, spawnYaw = 0.25f, initialStepBack = 0f)
        val anchor0 = Vec3(0f, 1.55f, 0f)
        val anchorYaw = 0.1f
        // User physically stepped 0.9m sideways & 0.45m forward from launch anchor
        val liveHead = Vec3(0.90f, 1.55f, -0.45f)

        val (posBefore, rotBefore) = loco.worldRootTransform(anchor0, anchorYaw)
        // World point currently right at the user's physical head
        val worldAtHead = rotBefore.conjugate().rotate(liveHead - posBefore)

        val oldYaw = loco.cameraYaw
        loco.applySnapTurn(-(PI / 6.0).toFloat())
        val anchor1 = WandererLocomotion.pivotAnchorForTurn(anchor0, liveHead, oldYaw, loco.cameraYaw)
        val (posAfter, rotAfter) = loco.worldRootTransform(anchor1, anchorYaw)

        // After snap turn, that exact world point MUST remain at liveHead in Stage space!
        val stageAfter = posAfter + rotAfter.rotate(worldAtHead)
        assertEquals(liveHead.x, stageAfter.x, 1e-4f)
        assertEquals(liveHead.y, stageAfter.y, 1e-4f)
        assertEquals(liveHead.z, stageAfter.z, 1e-4f)
    }

    // --------------------------------------------------------- 3. Button Gestures & Landmarks

    @Test
    fun buttonStateMachineCapturesFastEdgesBShortVsLongPressAndLeftTriggerDoubleTap() {
        val sm = ButtonGestureStateMachine()

        // 1) Fast tap latched between frames (aPressed=false now, aEdge=true) -> never dropped!
        val fastTap = sm.update(
            0.016f,
            left = HandActionSnapshot(xEdge = true, yEdge = true),
            right = HandActionSnapshot(aEdge = true, bEdge = true, bReleasedEdge = true),
            leftTriggerGuardedOnHud = false,
        )
        assertTrue("fast A edge captured", fastTap.jumpPressed)
        assertTrue("fast X edge captured", fastTap.cycleLandmark)
        assertTrue("fast Y edge captured", fastTap.togglePanel)
        assertTrue("fast B tap triggers short-press step-back toggle", fastTap.toggleStepBack)
        assertFalse("fast B tap does NOT switch scene", fastTap.switchScene)

        // 2) B held 0.20s then released -> short press toggles Step Back
        repeat(10) {
            val ev = sm.update(0.02f, HandActionSnapshot(), HandActionSnapshot(bPressed = true), false)
            assertFalse("no premature switch", ev.switchScene)
            assertFalse("no toggle while held", ev.toggleStepBack)
        }
        val shortRel = sm.update(0.02f, HandActionSnapshot(), HandActionSnapshot(bPressed = false), false)
        assertTrue("release < 0.55s toggles Step Back", shortRel.toggleStepBack)
        assertFalse("release < 0.55s does not switch scene", shortRel.switchScene)

        // 3) B held >= 0.55s -> emits pre-cue at ~0.24s, switches scene at 0.55s, release does NOT toggle Step Back!
        var preCueCount = 0
        var switchCount = 0
        repeat(35) {
            val ev = sm.update(0.02f, HandActionSnapshot(), HandActionSnapshot(bPressed = true), false)
            if (ev.bLongPreCue) preCueCount++
            if (ev.switchScene) switchCount++
            assertFalse("holding B never triggers short toggle", ev.toggleStepBack)
        }
        assertEquals("pre-cue fired once", 1, preCueCount)
        assertEquals("scene switch fired once", 1, switchCount)
        val afterLongRel = sm.update(0.02f, HandActionSnapshot(), HandActionSnapshot(bPressed = false), false)
        assertFalse("release after long-press suppresses short toggle", afterLongRel.toggleStepBack)

        // 4) Left trigger double-tap within 0.38s -> dissolves strokes; guarded on HUD -> blocked!
        val t1 = sm.update(0.02f, HandActionSnapshot(triggerValue = 0.9f, triggerPressed = true), HandActionSnapshot(), false)
        assertFalse("first tap alone does not dissolve", t1.dissolveStrokes)
        sm.update(0.05f, HandActionSnapshot(triggerValue = 0f), HandActionSnapshot(), false)
        val t2 = sm.update(0.05f, HandActionSnapshot(triggerValue = 0.9f, triggerPressed = true), HandActionSnapshot(), false)
        assertTrue("second tap within 0.38s dissolves strokes", t2.dissolveStrokes)

        // Double-tap while hovering HUD must be suppressed
        sm.update(0.05f, HandActionSnapshot(), HandActionSnapshot(), true)
        sm.update(0.05f, HandActionSnapshot(triggerValue = 0.9f, triggerPressed = true), HandActionSnapshot(), true)
        sm.update(0.05f, HandActionSnapshot(), HandActionSnapshot(), true)
        val blocked = sm.update(0.05f, HandActionSnapshot(triggerValue = 0.9f, triggerPressed = true), HandActionSnapshot(), true)
        assertFalse("HUD-guarded double-tap is suppressed", blocked.dissolveStrokes)
    }

    @Test
    fun landmarkNavigatorCyclesAllViewpointsAndPerformsSmartReset() {
        val aurora = AuroraTerrain(gridSize = 97)
        val nav = LandmarkNavigator()
        nav.syncTo(aurora.viewpoints)
        assertEquals("ridge", nav.activeViewpointId)

        val visited = mutableListOf(nav.activeViewpointId)
        repeat(aurora.viewpoints.size) {
            val next = nav.cycleNext(aurora.viewpoints)
            assertNotNull(next)
            visited.add(next!!.second.id)
        }
        assertEquals(listOf("ridge", "cabin", "inside", "easel", "overlook", "ridge"), visited)

        // Move to cabin, wander 5m away -> reset returns to cabin; reset again at cabin -> returns to ridge origin
        val cabinVp = aurora.viewpoints[1]
        nav.syncTo(aurora.viewpoints, cabinVp.id)
        val firstReset = nav.targetForReset(aurora.viewpoints, Vec3(cabinVp.x + 5f, cabinVp.z, cabinVp.z))
        assertEquals("cabin", firstReset?.id)
        val secondReset = nav.targetForReset(aurora.viewpoints, Vec3(cabinVp.x + 0.1f, 0f, cabinVp.z + 0.1f))
        assertEquals("ridge", secondReset?.id)
    }

    // --------------------------------------------------------- 4. Panel Ray-Hover Guard & Sticky Latch

    @Test
    fun panelRayGuardBlocksHudClicksWithStickyTriggerLatch() {
        val guard = PanelRayGuard()
        val panel = StagePanelPose(
            visible = true,
            center = Vec3(-0.5f, 1.3f, -1.8f),
            rotation = Quat.IDENTITY,
            halfWidth = 0.44f,
            halfHeight = 0.31f,
        )
        val aimAtPanel = HandPoseSnapshot(
            connected = true,
            position = Vec3(-0.45f, 1.32f, 0f),
            rotation = Quat.IDENTITY, // forward -Z straight into panel
        )
        val aimAway = HandPoseSnapshot(
            connected = true,
            position = Vec3(0.4f, 1.32f, 0f),
            rotation = Quat.fromYaw(-1.1f), // pointing far right away from panel
        )

        // Aiming at HUD & squeezing trigger -> guarded!
        val g1 = guard.evaluate(0.016f, panel, HandPoseSnapshot(), aimAtPanel, 0f, 0.85f)
        assertTrue("ray hitting panel guards right trigger", g1.rightGuarded && g1.rightHoveringHud)

        // Sweeping ray away while STILL holding trigger -> sticky latch keeps it guarded!
        val g2 = guard.evaluate(0.016f, panel, HandPoseSnapshot(), aimAway, 0f, 0.85f)
        assertTrue("sticky trigger latch blocks accidental drag-off stroke", g2.rightGuarded)
        assertFalse("no longer hovering panel", g2.rightHoveringHud)

        // Releasing trigger clears sticky latch -> subsequent squeeze away from panel is free to paint!
        guard.evaluate(0.016f, panel, HandPoseSnapshot(), aimAway, 0f, 0f)
        val g3 = guard.evaluate(0.016f, panel, HandPoseSnapshot(), aimAway, 0f, 0.85f)
        assertFalse("after release away from HUD, trigger is free for painting", g3.rightGuarded)

        // Hidden panel never blocks rays
        val gHidden = guard.evaluate(0.016f, panel.copy(visible = false), HandPoseSnapshot(), aimAtPanel, 0f, 0.85f)
        assertFalse("hidden panel does not guard trigger", gHidden.rightGuarded)
    }

    // --------------------------------------------------------- 5. Spatial Impasto Brush & Magic Pools

    @Test
    fun spatialBrushRingBufferEnforcesFixedCapacityFadeCurveAndExactVertexCount() {
        val brush = SpatialBrushRingBuffer(capacity = 192)
        val builder = StrokeMeshBuilder(192)
        val eye = Vec3(0f, 224f, 305f)

        // Holding trigger while stationary does NOT emit overlapping blobs
        assertFalse(brush.tryEmit(SceneId.AURORA, Vec3(0f, 224f, 300f), Quat.IDENTITY, Vec3.ZERO, eye, 0.85f))
        assertFalse(brush.tryEmit(SceneId.AURORA, Vec3(0.01f, 224f, 300f), Quat.IDENTITY, Vec3.ZERO, eye, 0.85f))
        assertEquals(0, brush.activeCount)

        // Sweep 350 strokes -> wraps ring buffer cleanly at exact capacity 192
        var x = 0f
        repeat(350) {
            x += 0.11f
            brush.tryEmit(SceneId.AURORA, Vec3(x, 224f, 300f), Quat.IDENTITY, Vec3(1.1f, 0.2f, 0f), eye, 0.9f)
        }
        assertEquals("strictly bounded by ring buffer capacity", 192, brush.activeCount)
        assertEquals("two overlapping dabs per 11 cm sample at this speed", 700L, brush.totalEmitted)

        // Fixed vertex count invariant for RawMeshFactory.updateDynamicVertices
        brush.writeToMesh(builder, eye, initial = true)
        assertEquals(192 * 4, builder.vertexCount)
        assertEquals(192 * 6, builder.indexCount)

        // Fade curve blooms in, holds at 1.0, dissolves to 0.0
        assertEquals(0f, SpatialBrushRingBuffer.evalFadeAlpha(0f), 1e-5f)
        assertEquals(1f, SpatialBrushRingBuffer.evalFadeAlpha(0.30f), 1e-5f)
        assertTrue("softly fading at 0.80", SpatialBrushRingBuffer.evalFadeAlpha(0.80f) in 0.10f..0.40f)
        assertEquals(0f, SpatialBrushRingBuffer.evalFadeAlpha(1.0f), 1e-5f)

        // Fast dissolve clears all 192 strokes cleanly within ~0.55s
        brush.fastDissolve()
        repeat(35) { brush.step(0.02f) }
        assertEquals("fast dissolve expires all strokes cleanly", 0, brush.activeCount)
        brush.writeToMesh(builder, eye, initial = false)
        assertEquals("empty mesh still keeps exact dynamic vertexCount", 192 * 4, builder.vertexCount)
    }

    @Test
    fun auroraRippleAndAutumnBreezePoolsRespectCapsAndIntegrateWithSceneBuilders() {
        val magic = SceneMagicSimulation()
        val eye = Vec3(35f, 224f, 300f)
        val anchor = Vec3(0f, 1.5f, 0f)
        val rightPose = HandPoseSnapshot(true, Vec3(0.25f, 1.35f, -0.35f), Quat.axisAngle(Vec3.RIGHT, 0.45f))

        // Aurora trigger pull fires ripple wave, lantern boost, and star-snow sparkles
        val fbAurora = magic.step(
            dtRaw = 0.016f,
            scene = SceneId.AURORA,
            eyePos = eye,
            anchor = anchor,
            anchorYaw = 0f,
            cameraYaw = 0f,
            isFirstPerson = true,
            leftPose = HandPoseSnapshot(),
            rightPose = rightPose,
            leftTrigger = 0f,
            rightTrigger = 0.90f,
            leftGuarded = false,
            rightGuarded = false,
        )
        assertTrue("aurora ripple wave fired", fbAurora.auroraRippleFired)
        assertTrue("aurora ripple state active", magic.auroraRippleState.hasActiveWave)
        assertTrue("lantern boost rises", magic.lanternBoost > 0f)
        assertTrue("star-snow glow particles spawned", magic.activeGlowCount in 1..magic.glowPoolCapacity)

        // Verify AuroraSceneBuilder hooks preserve exact vertex count with ripple & snow impulse
        val auroraTerrain = AuroraTerrain(gridSize = 97)
        val raySeeds = List(32) { i -> AuroraSceneBuilder.CurtainRaySeed(i / 32f, 0.1f, i * 1.3f, i % 3, i % 4) }
        val rayBuilder = StrokeMeshBuilder(32)
        AuroraSceneBuilder.updateAuroraRays(rayBuilder, raySeeds, 1.0f, 1.2f, initial = true, rippleState = magic.auroraRippleState)
        assertEquals(32 * 4, rayBuilder.vertexCount)

        val snowSeeds = List(24) { i -> AuroraSceneBuilder.SnowParticleSeed(0.1f, 0.2f, 0.3f, 0.4f, 0.8f, 0.5f, 0.5f, 0.5f, true) }
        val snowBuilder = StrokeMeshBuilder(24)
        AuroraSceneBuilder.updateSnowFlurries(
            snowBuilder,
            snowSeeds,
            auroraTerrain,
            eye,
            eye,
            1.0f,
            initial = true,
            snowImpulse = magic.auroraSnowImpulse(eye, true, true),
        )
        assertEquals(24 * 4, snowBuilder.vertexCount)

        // Switch to Autumn: trigger bursts cap leaf pool at 72 & glow pool at 128
        magic.resetForSceneSwitch()
        assertEquals(0, magic.activeGlowCount)
        assertEquals(0, magic.activeLeafCount)

        repeat(20) { idx ->
            val p = rightPose.copy(position = Vec3(0.25f + idx * 0.04f, 1.35f, -0.35f))
            magic.step(0.05f, SceneId.AUTUMN, Vec3(0f, 5f, 78f), anchor, 0f, 0f, false, HandPoseSnapshot(), p, 0f, 0.9f, false, false)
        }
        assertTrue("autumn vortex active", magic.autumnVortexState.active)
        assertTrue("leaf pool strictly bounded <= 72", magic.activeLeafCount in 1..72)
        assertTrue("glow pool strictly bounded <= 128", magic.activeGlowCount in 1..128)

        val leafBuilder = StrokeMeshBuilder(72)
        val glowBuilder = StrokeMeshBuilder(128)
        magic.writeLeavesToMesh(leafBuilder, Vec3(0f, 5f, 78f), initial = true)
        magic.writeGlowToMesh(glowBuilder, Vec3(0f, 5f, 78f), initial = true)
        assertEquals(72 * 4, leafBuilder.vertexCount)
        assertEquals(128 * 4, glowBuilder.vertexCount)

        // Verify AutumnSceneBuilder falling leaves hook keeps exact vertex count
        val autumnTerrain = AutumnTerrain(gridSize = 97)
        val fallSeeds = List(20) { i -> AutumnSceneBuilder.FallingLeafSeed(0.2f, 0.5f, 0.3f, 0.4f, 0.3f, 0.5f, 0.5f, 0.5f) }
        val fallBuilder = StrokeMeshBuilder(20)
        AutumnSceneBuilder.updateFallingLeaves(fallBuilder, fallSeeds, autumnTerrain, Vec3(0f, 5f, 78f), 2.0f, initial = true, vortexState = magic.autumnVortexState)
        assertEquals(20 * 4, fallBuilder.vertexCount)

        // Idle expiry drains pools cleanly back to 0
        repeat(80) {
            magic.step(0.05f, SceneId.AUTUMN, Vec3(0f, 5f, 78f), anchor, 0f, 0f, false, HandPoseSnapshot(), rightPose, 0f, 0f, false, false)
        }
        assertEquals("autumn vortex leaves expire cleanly", 0, magic.activeLeafCount)
        assertEquals("autumn glow dust expires cleanly", 0, magic.activeGlowCount)
        assertFalse(magic.hasVisibleLeafFx)
    }

    // --------------------------------------------------------- 6. Disconnect, Reconnect, NaN Safety & Telemetry

    @Test
    fun releaseNeverFormatsControllerDetailsEvenWithAnInjectedSink() {
        val logs = mutableListOf<String>()
        val telemetry = DiagnosticTelemetry { _, msg -> logs += msg }
        val snapshot = DualControllerSnapshot(
            leftAction = HandActionSnapshot(.31f, -.25f, .36f, gripValue = .47f),
            rightAction = HandActionSnapshot(-.45f, .72f, .81f, gripValue = .91f),
            leftPose = HandPoseSnapshot(true, Vec3(.321f, 1.234f, -.432f), Quat.IDENTITY),
            rightPose = HandPoseSnapshot(true),
        )
        repeat(60) {
            telemetry.record(.05f, SceneId.AURORA, TurnMode.SNAP_30, snapshot, 0f, WandVisualMode.IDLE, 0, false)
        }
        if (BuildConfig.DEBUG) {
            assertEquals(2, logs.size)
            assertTrue(logs.all { "LStick=(0.31,-0.25) RStick=(-0.45,0.72)" in it })
            assertTrue(logs.all { "trig=(0.36,0.81) grip=(0.47,0.91)" in it })
            assertTrue(logs.none { "1.234" in it })
        } else {
            assertTrue("Release must never reach the supplied sink", logs.isEmpty())
        }
    }

    @Test
    fun coordinatorSurvivesNaNDisconnectReconnectAndRateLimitsDiagnostics() {
        val logs = mutableListOf<Pair<String, String>>()
        val coord = InteractionCoordinator(
            telemetry = DiagnosticTelemetry(intervalSec = 2.5f) { tag, msg -> logs.add(tag to msg) },
        )

        // 1) Poison every single input field with NaN & Infinity -> must NEVER throw or emit NaN!
        val poisoned = DualControllerSnapshot(
            leftAction = HandActionSnapshot(
                stickX = Float.NaN,
                stickY = Float.POSITIVE_INFINITY,
                triggerValue = Float.NaN,
                gripValue = Float.NEGATIVE_INFINITY,
            ),
            rightAction = HandActionSnapshot(
                stickX = Float.NEGATIVE_INFINITY,
                stickY = Float.NaN,
                triggerValue = Float.POSITIVE_INFINITY,
                gripValue = Float.NaN,
            ),
            leftPose = HandPoseSnapshot(true, Vec3(Float.NaN, 1f, 0f), Quat(Float.NaN, 0f, 0f, 1f)),
            rightPose = HandPoseSnapshot(true, Vec3(0f, Float.POSITIVE_INFINITY, 0f), Quat(0f, 0f, 0f, 0f)),
            hasActionSignal = true,
            actionAgeSec = 0.01f,
            providerState = "STARTED",
            supportState = "SUPPORTED",
        )
        val outNan = coord.update(
            dtRaw = Float.NaN,
            scene = SceneId.AURORA,
            eyePos = Vec3(0f, 224f, 300f),
            anchor = Vec3(0f, 1.5f, 0f),
            anchorYaw = Float.NaN,
            cameraYaw = Float.NaN,
            stepBackDistance = Float.NaN,
            isFirstPerson = false,
            panelPose = StagePanelPose(),
            snapshot = poisoned,
        )
        assertTrue(outNan.moveInput.moveX.isFinite() && outNan.moveInput.moveY.isFinite())
        assertTrue(outNan.moveInput.turnX.isFinite() && outNan.moveInput.stepBackDelta.isFinite())
        assertTrue(outNan.snapTurnRad.isFinite() && outNan.lanternBoost.isFinite())
        fun expected(debugCount: Int) = if (BuildConfig.DEBUG) debugCount else 0
        assertEquals("first sample logged immediately in debug", expected(1), logs.size)
        if (BuildConfig.DEBUG) assertEquals("OilPaintInput", logs[0].first)

        // 2) Stale disconnected controller with stuck stick/trigger must produce zero movement & zero sprint
        val staleDisc = DualControllerSnapshot(
            leftAction = HandActionSnapshot(stickX = 1f, stickY = 1f, gripPressed = true),
            rightAction = HandActionSnapshot(stickX = 1f, triggerValue = 1f),
            leftPose = HandPoseSnapshot(connected = false),
            rightPose = HandPoseSnapshot(connected = false),
            hasActionSignal = true,
            actionAgeSec = 3.0f, // > 1.5s stale while disconnected
            providerState = "PENDING",
            supportState = "DEVICE_NOT_SUPPORTED",
        )
        val outDisc = coord.update(0.016f, SceneId.AURORA, Vec3(0f, 224f, 300f), Vec3(0f, 1.5f, 0f), 0f, 0f, 5.3f, false, StagePanelPose(), staleDisc)
        assertEquals(0f, outDisc.moveInput.moveX, 1e-6f)
        assertEquals(0f, outDisc.moveInput.moveY, 1e-6f)
        assertFalse("stale disconnected grip does not sprint", outDisc.moveInput.sprint)
        assertEquals("state transition logs immediately in debug", expected(2), logs.size)

        // 3) Reconnect wakes cleanly with grip sprint & fresh telemetry transition log
        val reconn = DualControllerSnapshot(
            leftAction = HandActionSnapshot(stickY = 0.9f, gripValue = 0.8f),
            rightAction = HandActionSnapshot(),
            leftPose = HandPoseSnapshot(true, Vec3(-0.2f, 1.2f, -0.3f), Quat.IDENTITY),
            rightPose = HandPoseSnapshot(true, Vec3(0.2f, 1.2f, -0.3f), Quat.IDENTITY),
            hasActionSignal = true,
            actionAgeSec = 0.01f,
            providerState = "STARTED",
            supportState = "SUPPORTED",
        )
        val outReconn = coord.update(0.016f, SceneId.AURORA, Vec3(0f, 224f, 300f), Vec3(0f, 1.5f, 0f), 0f, 0f, 5.3f, false, StagePanelPose(), reconn)
        assertTrue("reconnected left stick resumes movement", outReconn.moveInput.moveY > 0.5f)
        assertTrue("grip analog > 0.55 activates sprint", outReconn.moveInput.sprint)
        assertTrue(outReconn.leftConnected && outReconn.rightConnected)
        assertEquals("reconnect transition logged immediately in debug", expected(3), logs.size)

        // 4) Steady-state telemetry stays rate-limited for < 2.5s and logs once after >= 2.5s
        repeat(20) {
            coord.update(0.05f, SceneId.AURORA, Vec3(0f, 224f, 300f), Vec3(0f, 1.5f, 0f), 0f, 0f, 5.3f, false, StagePanelPose(), reconn)
        }
        assertEquals("still rate-limited at 1.0s", expected(3), logs.size)
        repeat(40) {
            coord.update(0.05f, SceneId.AURORA, Vec3(0f, 224f, 300f), Vec3(0f, 1.5f, 0f), 0f, 0f, 5.3f, false, StagePanelPose(), reconn)
        }
        assertEquals("emits periodic diagnostic after 2.5s in debug", expected(4), logs.size)
        if (BuildConfig.DEBUG) {
            assertTrue("diagnostic includes turn & wand status", logs.last().second.contains("turn=SNAP_30") && logs.last().second.contains("L=conn R=conn"))
        }

        // 5) Continuous haptic queue enforces rate limit while discrete events pass immediately
        val q = HapticAndAudioQueue()
        q.beginFrame(0.016f)
        q.emitContinuousHaptic(HandSide.RIGHT, 40, 150, 25, minIntervalSec = 0.10f)
        q.emitContinuousHaptic(HandSide.RIGHT, 40, 150, 25, minIntervalSec = 0.10f)
        q.emitDiscreteHaptic(HandSide.RIGHT, 80, 200, 40)
        assertEquals("1 continuous + 1 discrete = 2 commands (second continuous throttled)", 2, q.snapshotHaptics().size)
    }
}
