package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TrialTest {
    private val input = DragonInputProcessor()
    private val latch = ControllerEdgeLatch()
    private val frame = ProcessedControllerFrame()
    private var now = 100L

    @Test fun endingSurvivesPauseAndFocusLossUntilFinalStop() {
        for (time in listOf(66.7f, 67f, 70f, PearlTrial.STOP)) {
            for (focusLoss in listOf(false, true)) {
                val trial = PearlTrial().apply { start() }
                val camera = VrCameraRig().apply { selectViewpoint(VrViewpoint.DUEL_ARENA, snap = true) }
                repeat(3) {
                    val beat = trial.beat
                    trial.update(beat - .9f, true, 1f, 0f, false, 0f)
                    assertTrue(trial.update(minOf(time, beat), true, 0f, 1f, true, .2f))
                }
                val score = trial.points
                assertEquals(PearlEnding.HARMONY, trial.ending)
                if (focusLoss) latch.reset() else assertFalse(trial.exitOnPlayToggle(time, playing = true))
                trial.clearHands()
                if (trial.exitOnPlayToggle(time, playing = false)) {
                    trial.reset()
                    camera.selectViewpoint(VrViewpoint.LAKESIDE_PAVILION, snap = false)
                }
                if (time < PearlTrial.STOP) {
                    assertTrue("resume at $time, focusLoss=$focusLoss", trial.active)
                    assertEquals(VrViewpoint.DUEL_ARENA, camera.viewpoint)
                    assertEquals(PearlEnding.HARMONY, trial.ending)
                    assertFalse(trial.update(74f, true, 1f, 1f, true, 0f))
                    assertEquals(score, trial.points)
                    assertEquals(18f, trial.ascent(PearlTrial.STOP, Vec3.ZERO).y, .001f)
                    assertTrue(trial.exitOnPlayToggle(PearlTrial.STOP, playing = false))
                } else {
                    assertFalse(trial.active)
                    assertEquals(VrViewpoint.LAKESIDE_PAVILION, camera.viewpoint)
                    assertEquals(0, trial.points)
                }
                trial.start()
                assertEquals(score, trial.best)
                assertEquals(0, trial.points)
                assertEquals(0, trial.round)
                assertNull(trial.ending)
                trial.reset()
                assertFalse(trial.active)
                assertFalse(trial.exitOnPlayToggle(PearlTrial.STOP, playing = false))
            }
        }
    }

    @Test fun harmonyRangeAndJustOutsideSyncWindow() {
        fun score(first: Float, second: Float): Int {
            val trial = PearlTrial().apply { start() }
            val beat = trial.beat
            trial.update(beat - .9f, true, 1f, 0f, false, 0f)
            trial.update(beat + first, true, 0f, 1f, false, 0f)
            assertTrue(trial.update(beat + second, true, 0f, 0f, true, 0f))
            return trial.points
        }
        assertEquals(71, score(-.649f, -.350f))
        assertEquals(71, score(.350f, .649f))
        assertEquals(100, score(0f, 0f))
        assertEquals(45, score(0f, .301f))
    }

    private fun tick(trigger: Float, grip: Float = 0f, blocked: Boolean = false, age: Long = 0L) {
        now += 25
        latch.onSnapshot(DualControllerSnapshot(
            right = ControllerHandSnapshot(triggerValue = trigger, gripValue = grip, triggerPressed = trigger >= .25f),
            timestampMs = now - age,
        ))
        val snap = latch.consumeInto(frame)
        input.process(snap, frame.buttons, now, .025f, false, blocked, frame)
    }

    @Test fun shallowPullNeverFiresAndHeldPullCannotRepeat() {
        repeat(150) {
            tick(minOf(it / 100f, .25f))
            assertEquals(0f, frame.roarChargeLevel, 0f)
            assertEquals(0f, frame.roarFiredPower, 0f)
        }
        tick(0f)
        assertEquals(0f, frame.roarFiredPower, 0f)
        tick(1f)
        assertTrue(frame.roarFiredPower > 0f)
        repeat(300) {
            tick(1f)
            assertEquals(0f, frame.roarFiredPower, 0f)
        }
        tick(0f)
        tick(1f)
        assertTrue(frame.roarFiredPower > 0f)
    }

    @Test fun gripAndTriggerArriveTogetherChargeUntilReleaseAndScore() {
        val trial = PearlTrial().apply { start() }
        repeat(100) {
            tick(1f, 1f)
            assertTrue(frame.pearlHeld)
            assertEquals(0f, frame.roarFiredPower, 0f)
            trial.update(56.75f + it*.025f, true, frame.roarChargeLevel, 0f, false, 0f)
        }
        tick(0f, 1f)
        assertTrue(frame.roarFiredPower > 1f)
        assertTrue(trial.update(trial.beat, frame.pearlHeld, 0f, frame.roarFiredPower, true, .35f))
        assertEquals(100, trial.points)
        assertEquals(.35f, trial.aim, 0f)
    }

    @Test fun staleEdgeHoverAndSeekRequireRelease() {
        tick(1f, age = 501)
        assertTrue(frame.timedOut)
        repeat(30) { tick(1f); assertEquals(0f, frame.roarFiredPower, 0f) }
        tick(0f)
        tick(1f, blocked = true)
        repeat(30) { tick(1f); assertEquals(0f, frame.roarFiredPower, 0f) }
        tick(0f)
        tick(.56f, 1f)
        latch.reset()
        input.resetTransientState(requireRelease = true)
        tick(1f)
        assertEquals(0f, frame.roarFiredPower, 0f)
        tick(0f)
        tick(1f)
        assertTrue(frame.roarFiredPower > 0f)
    }

    @Test fun allOutcomesDistinctRetryAndChapterResetCannotCarryCharge() {
        val trial = PearlTrial()
        val finalPositions = mutableSetOf<Vec3>()
        for ((fire, ice, result) in listOf(
            Triple(true, true, PearlEnding.HARMONY), Triple(true, false, PearlEnding.FLAME),
            Triple(false, true, PearlEnding.FROST), Triple(false, false, PearlEnding.LOST),
        )) {
            trial.start()
            assertEquals(0, trial.points)
            assertNull(trial.ending)
            repeat(3) {
                val beat = trial.beat
                trial.update(beat - 1f, true, .6f, 0f, false, 0f)
                if (!trial.update(beat, true, 0f, if (fire) 1f else 0f, ice, .4f)) {
                    assertTrue(trial.update(beat + .7f, true, 0f, 0f, false, .4f))
                }
            }
            assertEquals(result, trial.ending)
            assertFalse(trial.update(74f, true, 1f, 1f, true, .2f))
            finalPositions += trial.ascent(75f, Vec3(0f, 60f, 0f))
        }
        assertEquals(4, finalPositions.size)
        assertEquals(300, trial.best)
        trial.start()
        trial.update(59f, true, 1f, 0f, true, 0f)
        trial.clearHands()
        trial.update(59.25f, true, 0f, 1f, false, 0f)
        trial.update(60f, false, 0f, 0f, false, 0f)
        assertEquals(0, trial.points)
        trial.reset()
        assertFalse(trial.active)
        assertEquals("", trial.status(60f, true, .9f))
        assertEquals(Vec3.UP, trial.contact(64f, Vec3.UP, Vec3.ZERO, Vec3.RIGHT))
        assertEquals(300, trial.best)
    }

    @Test fun lateLeftHandAndAimChangeContactWithoutDuplicateScoring() {
        val trial = PearlTrial().apply { start() }
        trial.update(58.5f, true, .6f, 0f, false, 0f)
        assertFalse(trial.update(59f, true, 0f, 1f, false, .75f))
        assertFalse(trial.update(59.13f, true, 0f, 1f, false, -.5f))
        assertTrue(trial.update(59.5f, true, 0f, 0f, true, 0f))
        assertEquals(45, trial.points)
        assertEquals(.75f, trial.aim, 0f)
        val contact = trial.contact(64f, Vec3.ZERO, Vec3(-20f,0f,0f), Vec3(20f,0f,0f))
        assertTrue(contact.x in 4f..14f && contact.y > 2f)
    }

    private val dir = File("src/main/assets/meshes")
    private fun track(name: String) = DragonTrack.parse(File(dir, "dragon_anim_$name.canm").readBytes())

    @Test fun overlayReusesOneBodyPerTimeAndSpineStaysFiniteOverBothFlights() {
        for (tag in listOf("red", "white")) {
            val track = track(tag)
            val overlay = DragonInteractionOverlay().apply { roarBurst = .9f }
            val c = FloatArray(129*3)
            val t = FloatArray(c.size)
            val n = FloatArray(c.size)
            val b = FloatArray(c.size)
            val r = FloatArray(129)
            for (i in 0 until 1350) {
                val sec = i / 15f
                val pose = track.sample(sec)
                val animated = track.sample(sec, overlay = overlay)
                assertSame(pose, track.sample(sec))
                assertEquals(if (BuildConfig.DEBUG) i + 1 else 0, track.fullSamples)
                assertSame(pose.knotC, animated.knotC)
                pose.evaluateSpine(128, c,t,n,b,r)
                assertTrue(c.all { it.isFinite() } && r.all { it in 0f..4f })
                assertTrue(animated.mouthPos.isFinite())
                for (j in c.indices step 3) {
                    val tangent = Vec3(t[j],t[j+1],t[j+2])
                    val normal = Vec3(n[j],n[j+1],n[j+2])
                    assertEquals(1f, normal.length(), .001f)
                    assertEquals(0f, normal.dot(tangent), .001f)
                }
            }
        }
    }

    @Test fun roomMovementIsNotCancelledAndPearlKeepsClearEvenAfterSmoothing() {
        val rig = VrCameraRig()
        val hmd = StagePose(Vec3(.4f,1.1f,-.35f),Quat.fromYaw(.31f))
        val anchors = FilmAnchors.parseJson(File(dir, "dragon_rails.json").readText())
        val pose = track("red").sample(4f)
        rig.setRoomAnchor(Vec3(0f,1.5f,0f),.38f)
        val tf = rig.update(4f,.02f,pose,track("white").sample(4f),anchors,hmd)
        val actual = tf.worldQuat.rotate(tf.viewerWorldPos) + tf.worldPos
        assertEquals(0f, actual.distanceTo(hmd.position), .0001f)
        assertEquals(11.8f, tf.viewerWorldPos.y, .001f)
        val pearl = DragonPearlState()
        repeat(30) {
            val eye = if (it==0) tf.viewerWorldPos else pearl.worldPos
            pearl.update(.01f,true,hmd,hmd,tf.worldPos,tf.worldQuat,eye,tf.viewerWorldForward,rig.viewpoint,pose)
            assertTrue(pearl.worldPos.distanceTo(eye) >= DragonPearlState.EYE_CLEARANCE - .0001f)
        }
    }

    @Test fun distantSkinCanOnlyHoldWhenTailAndHeadAreStill() {
        val history = SpineHistory()
        val pose = track("red").sample(64.5f)
        val farEye = Vec3(0f, 0f, 180f)
        assertFalse(history.canHold(pose, farEye, .01f))
        history.record(pose)
        assertTrue(history.canHold(pose, farEye, .025f))
        assertFalse(history.canHold(pose, farEye, .08f))
        assertFalse(history.canHold(pose, pose.headPos, .01f))
        pose.knotC[pose.knotC.lastIndex] += 2f
        assertFalse(history.canHold(pose, farEye, .01f))
    }

    @Test fun whiskersAreRoundTaperedWithStationaryRoots() {
        for (side in listOf(-1f,1f)) {
            val whisker = Whisker(side)
            for (t in 0..90) {
                whisker.bend(t.toFloat())
                val v = whisker.vertices
                assertTrue(v.all { it.isFinite() })
                var prev = 1f
                for (i in 0..Whisker.SEGMENTS) {
                    val points = List(Whisker.SIDES) { j ->
                        val k = (i*Whisker.SIDES+j)*6
                        assertEquals(1f, Vec3(v[k+3],v[k+4],v[k+5]).length(), .001f)
                        Vec3(v[k],v[k+1],v[k+2])
                    }
                    val center = points.reduce { a,b -> a+b } * (1f/Whisker.SIDES)
                    if (i==0) assertEquals(0f, center.distanceTo(Vec3(side * 1.75f, .19f, 6.56f)), .0001f)
                    val radius = points.first().distanceTo(center)
                    assertTrue(radius < prev)
                    points.forEach { assertEquals(radius, it.distanceTo(center), .0001f) }
                    prev = radius
                }
            }
        }
    }

    @Test fun untruncatedCallbackClockIncludesHitchesAndIgnoresSuspendGap() {
        val timer = UpdateWindow()
        var log = ""
        timer.tick(1L) {}
        assertEquals(.02f, timer.tick(20_000_001L) {}, .00001f)
        assertEquals(1.12f, timer.tick(1_140_000_001L) { log = it }, .00001f)
        assertEquals(2f / 1.14f, timer.fps, .00001f)
        if (BuildConfig.DEBUG) assertTrue(log.endsWith("n=2 ns=20000000,1120000000"))
        else assertEquals("", log)
        timer.reset()
        assertEquals(0f, timer.fps, 0f)
        assertEquals(0f, timer.tick(90_000_000_001L) {}, 0f)
    }

    @Test fun panelRateSurvivesFullWindowAndClockReset() {
        val timer = UpdateWindow()
        var callbacks = 0
        repeat(161) { i ->
            timer.tick(1L + i * 5_000_000L) { callbacks++ }
        }
        assertEquals(200f, timer.fps, 0f)
        assertEquals(if (BuildConfig.DEBUG) 1 else 0, callbacks)
        timer.reset()
        repeat(41) { i -> timer.tick(2_000_000_000L + i * 25_000_000L) { callbacks++ } }
        assertEquals(40f, timer.fps, 0f)
        assertEquals(if (BuildConfig.DEBUG) 2 else 0, callbacks)
    }
}
