package com.riba2534.abyssalgarden

import com.riba2534.abyssalgarden.garden.*
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class RoomMotionTest {
    private val anchor = Vec3(0f, 1.18f, 0f)
    private val route = TourSpline()
    private val idle = SwimInput()
    private val field by lazy {
        fun asset(name: String) = File("src/main/assets/abyssal/$name.bin").readBytes()
        CollisionField.fromBytes(asset("sdf_collision"), asset("obstacles"))
    }

    private fun SwimPhysics.transform(yaw: Float = 0f) =
        WorldStageTransform.fromCamera(position, gardenYaw, anchor, yaw)

    private fun SwimPhysics.frame(hz: Int, room: Vec3, input: SwimInput = idle, yaw: Float = 0f) {
        step(1f / hz, input, spline = route, trackedOffset = transform(yaw).stageToGardenDir(room))
    }

    @Test fun twentyCentimetreLeanInOpenWater() {
        for (tour in listOf(false, true)) {
            val rest = SwimPhysics(collisionField = field)
            val lean = SwimPhysics(collisionField = field)
            for (s in listOf(rest, lean)) s.setTourEnabled(tour)
            val room = Vec3.RIGHT * 0.2f
            repeat(90) {
                rest.frame(90, Vec3.ZERO)
                lean.frame(90, room * ((it - 29) / 40f).coerceIn(0f, 1f))
            }
            val a = rest.transform()
            val b = lean.transform()
            val eye = (b.stageToGardenPos(anchor + room) - a.stageToGardenPos(anchor)).length()
            val root = (b.rootPos - a.rootPos).length()
            println("tour=$tour eyeDistance=$eye rootDisplacement=$root")
            assertEquals(0.2f, eye, 0.0001f)
            assertEquals(0f, root, 0.0001f)
        }
    }

    @Test fun walkCrouchAndReturnAcrossTurnAndBothEnds() {
        fun margin(eye: Vec3) = minOf(field.obstacleClearance(eye), -field.sample(eye) - SwimPhysics.PLAYER_RADIUS)
        for (hz in listOf(30, 72, 90)) for (slow in listOf(false, true)) for (guided in listOf(false, true)) {
            val rest = SwimPhysics(collisionField = field)
            val lean = SwimPhysics(collisionField = field)
            val contact = SwimPhysics(collisionField = field)
            for (s in listOf(rest, lean, contact)) {
                s.slowSwim = slow
                s.guidedYaw = guided
                s.setTourEnabled(true)
            }
            val yaw = 0.63f
            val duration = (if (slow) 805 else 122) * hz
            var compared = 0
            var worst = 0f
            var obstacle = 0
            var firstEnd = 0
            var secondEnd = 0
            repeat(duration) {
                val t = rest.tourTimeSec
                val requested = when {
                    t < 0.8f -> Vec3(0.2f, 0f, 0f)
                    t < 1.5f -> Vec3(0f, -0.2f, 0f)
                    t < 2f -> Vec3(0f, 0f, -0.2f)
                    abs(t - 31.8f) < 0.6f || abs(t - 60f) < 0.6f || abs(t - 120f) < 0.55f ->
                        Vec3(0.2f, -0.2f, -0.2f)
                    else -> Vec3.ZERO
                }
                val prev = contact.position
                rest.frame(hz, Vec3.ZERO, yaw = yaw)
                val a = rest.transform(yaw)
                // Always run the requested motion, including real floor contacts.
                // The head can enter the margin, virtual motion must not push it deeper.
                contact.frame(hz, requested, yaw = yaw)
                if (it > 0) {
                    val distance = (contact.position - prev).length()
                    assertTrue("t=$t step=$distance", distance < (if (slow) 1.61f else 10.51f) / hz)
                    val real = a.stageToGardenDir(requested)
                    val oldMargin = margin(prev + real)
                    val newMargin = margin(contact.position + real)
                    assertTrue("t=$t margin=$oldMargin -> $newMargin", newMargin >= minOf(0f, oldMargin) - 0.03f)
                    if (newMargin < 0f || contact.lastCollisionStrength > 0f) obstacle++
                }

                // Separate paired run for parallax. Select the offset using the
                // stationary reference alone, before advancing the second swimmer.
                val offset = if (requested == Vec3.ZERO) Vec3.ZERO else {
                    val start = lean.position
                    val mid = (start + rest.position) * 0.5f
                    listOf(requested, Vec3.RIGHT * 0.2f, Vec3.UP * 0.2f, -Vec3.RIGHT * 0.2f).first { room ->
                        val d = a.stageToGardenDir(room)
                        margin(rest.position + d) > 0.01f &&
                            (it == 0 || (margin(start + d) > 0.01f && margin(mid + d) > 0.01f))
                    }
                }
                lean.frame(hz, offset, yaw = yaw)
                val b = lean.transform(yaw)
                val eye = b.stageToGardenPos(anchor + offset)
                val delta = eye - a.stageToGardenPos(anchor)
                if (offset != Vec3.ZERO) {
                    assertTrue(margin(eye) >= 0f)
                    val err = (delta - a.stageToGardenDir(offset)).length()
                    worst = maxOf(worst, err)
                    assertEquals("t=$t slow=$slow guided=$guided", 0f, err, 0.0002f)
                    assertEquals(0f, (b.rootPos - a.rootPos).length(), 0.0002f)
                    compared++
                }
                if (t > 60f && t < 60.5f) firstEnd++
                if (t > 120f && t < 120.5f) secondEnd++
            }
            println("hz=$hz slow=$slow guided=$guided checked=$compared maxError=$worst contacts=$obstacle")
            assertTrue(firstEnd > 0 && secondEnd > 0 && compared > hz)
            assertEquals(0f, (rest.position - lean.position).length(), 0.0002f)
        }
    }

    @Test fun manualTurnAtLeanKeepsPivotAndStopsTour() {
        val s = SwimPhysics(collisionField = field)
        val room = Vec3(0.2f, -0.25f, -0.2f)
        s.setTourEnabled(true)
        repeat(90) { s.frame(90, room) }
        val before = s.transform().stageToGardenPos(anchor + room)
        s.frame(90, room, SwimInput(snapTurnDeltaRad = 0.523599f))
        assertTrue(!s.tourActive && s.tourCancelledByInputThisStep)
        repeat(40) { s.frame(90, room, SwimInput(turnYaw = -0.5f)) }
        assertEquals(0f, (s.transform().stageToGardenPos(anchor + room) - before).length(), 0.0001f)
        s.setTourEnabled(true)
        s.frame(90, room)
        s.frame(90, room, SwimInput(strafe = 0.5f))
        assertTrue(!s.tourActive && s.tourCancelledByInputThisStep && s.speed > 0f)
        s.stopVelocity()
        val atPause = s.position
        repeat(10) { s.frame(90, Vec3.ZERO) }
        assertEquals(0f, (s.position - atPause).length(), 0.0001f)
    }

    @Test fun physicalOverlapCannotPushTheCameraOnStickInput() {
        val start = Viewpoints.buildAll().first().copy(position = Vec3(0f, -47.35f, 0f))
        val s = SwimPhysics(start, CollisionField.openFloor(-48f))
        val crouch = Vec3(0f, -0.7f, 0f)
        s.frame(90, crouch)
        val before = s.position
        repeat(5) { s.frame(90, crouch, SwimInput(strafe = 0.6f)) }
        assertEquals(before.y, s.position.y, 0.0001f)
        s.frame(90, crouch, SwimInput(vertical = -1f))
        assertTrue(s.position.y >= before.y - 0.0001f)
        assertTrue((s.position - before).length() < 0.1f)
    }

    private fun hint(s: WhaleSong, eye: Vec3) = s.description(eye, Vec3.FORWARD, Vec3.RIGHT)
    private fun measured(first: Vec3): WhaleSong = WhaleSong().apply {
        start(false)
        probe(first)
        assertTrue(hint(this, first).contains("等待"))
        step(5f, first)
        assertEquals(WhaleSong.Stage.SECOND, stage)
    }

    @Test fun secondProbeNeedsBearingSeparationEvenBeyondThreeMetres() {
        val world = WorldMeta.fromBytes(File("src/main/assets/abyssal/world_meta.bin").readBytes())
        val swimmer = SwimPhysics(Viewpoints.buildAll(world).first(), field)
        fun swimTo(goal: Vec3): Vec3 {
            repeat(270) {
                val delta = goal - swimmer.position
                swimmer.step(1f / 60f, idle, assistedVelocity = delta * 3f)
            }
            assertTrue((goal - swimmer.position).length() < 0.001f)
            return swimmer.position
        }
        val first = swimTo(Vec3(10f, -40.981464f, 5.3000503f))
        val s = measured(first)
        assertFalse(hint(s, first).contains("再次探测"))
        s.probe(first)
        s.step(5f, first)
        assertEquals(WhaleSong.Stage.SECOND, s.stage)
        val p = swimTo(Vec3(8.100035f, -40.33001f, 2.910045f))
        val sine = ((WhaleSong.hold - first).normalized() cross (WhaleSong.hold - p).normalized()).length()
        assertEquals(0.050965f, sine, 0.0001f)
        assertEquals(3.12192f, (first - p).length(), 0.001f)
        val text = hint(s, p)
        s.probe(p)
        s.step(5f, p)
        println("baseline=${(first-p).length()} sin=$sine range=${(p-WhaleSong.second).length()} hint=$text next=${s.stage}")
        assertEquals(WhaleSong.Stage.SECOND, s.stage)
        assertFalse(text.contains("再次探测"))
        assertTrue(text.contains("夹角"))
        val centre = swimTo(WhaleSong.second)
        assertTrue(hint(s, centre).contains("再次探测"))
        s.probe(centre)
        assertTrue(hint(s, centre).contains("等待"))
        s.step(5f, centre)
        assertEquals(WhaleSong.Stage.GUIDE, s.stage)
    }

    @Test fun probeHintAndAcceptanceAgreeOnBothBoundaries() {
        val direction = (WhaleSong.second - WhaleSong.sanctuary).normalized()
        val first = WhaleSong.sanctuary + direction * 1.95f
        for (baseline in listOf(2.99f, 3.01f)) {
            val point = first + direction * baseline
            val s = measured(first)
            val text = hint(s, point)
            s.probe(point)
            s.step(5f, point)
            assertEquals(baseline >= 3f, s.stage == WhaleSong.Stage.GUIDE)
            assertEquals(baseline >= 3f, text.contains("再次探测"))
        }
        for (radius in listOf(1.849f, 1.851f)) {
            val p = WhaleSong.second + Vec3.UP * radius
            val s = measured(WhaleSong.sanctuary)
            val text = s.description(p, -Vec3.FORWARD, -Vec3.RIGHT)
            s.probe(p)
            s.step(5f, p)
            assertEquals(radius <= 1.85f, s.stage == WhaleSong.Stage.GUIDE)
            assertEquals(radius <= 1.85f, text.contains("再次探测"))
        }
        for (r in listOf(1.999f, 2f, 2.001f)) {
            val p = WhaleSong.sanctuary + Vec3.RIGHT * r
            val s = WhaleSong()
            s.start(true)
            val text = hint(s, p)
            s.probe(p)
            s.step(5f, p)
            assertEquals(r <= 2f, text.contains("按扳机"))
            assertEquals(r <= 2f, s.stage == WhaleSong.Stage.SECOND)
        }
    }

    @Test fun cooldownAndPendingEchoOverrideProbeHint() {
        val s = measured(WhaleSong.sanctuary)
        val p = WhaleSong.second
        fun description() = s.description(p, Vec3.FORWARD, Vec3.RIGHT, sonarReady = false)
        assertTrue(description().contains("充能"))
        s.probe(p)
        assertTrue(description().contains("等待"))
        s.probe(p)
        assertEquals(WhaleSong.Cue.WHALE, s.step(5f, p))
        assertEquals(WhaleSong.Stage.GUIDE, s.stage)
    }

    @Test fun logsExcludeTrackedLocations() {
        val source = File("src/main/java/com/riba2534/abyssalgarden/AbyssalController.kt").readText()
        val logged = source.lineSequence().filter {
            it.contains("Log.") || it.contains("Anchored") || it.contains("cellTris=")
        }.joinToString("\n")
        for (tag in listOf("Song cue=", "Song stage=", "Anchored real HMD", "Sonar launched:", "cellTris=")) {
            assertTrue(tag in logged)
        }
        for (field in listOf(" eye=", " origin=", " pos=", " pose=", " fix=", " target=", " whale=", " pan=")) {
            assertFalse("coordinate in log: $field", field in logged)
        }
    }
}
