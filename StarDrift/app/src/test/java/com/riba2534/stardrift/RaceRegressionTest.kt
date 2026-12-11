package com.riba2534.stardrift

import com.riba2534.stardrift.game.*
import com.riba2534.stardrift.render.Geometry
import com.riba2534.stardrift.render.KartModel
import com.riba2534.stardrift.render.MeshData
import com.riba2534.stardrift.render.Uv
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RaceRegressionTest {
    private val track = Track()
    private val idle = DriveInput()
    private val gas = DriveInput(throttle = 1f)
    private val events = mutableListOf<GameEvent>()

    private fun start(mode: Mode = Mode.RACE) = Race(track).apply {
        startCountdown(mode)
        repeat(270) { update(Race.STEP, idle) }
        assertEquals(Phase.RACING, phase)
    }

    @Test fun fullCircuitAndMeshesDoNotFoldOrCross() {
        assertEquals(813.812f, track.length, 0.002f)
        val n = track.samples.size
        var minAdvance = Float.MAX_VALUE
        var maxHeading = 0f
        val lines = listOf(-track.railOffset, -track.halfWidth, 0f, track.halfWidth, track.railOffset)
        val paths = lines.map { d ->
            val stride = if (abs(d) > track.halfWidth) 2 else 1
            val (path, up) = Geometry.edgePath(track, d, if (stride == 2) 0.55f else 0f, stride)
            for (i in path.indices) {
                val next = (i + 1) % path.size
                val advance = (path[next] - path[i]) dot track.samples[i * stride].forward
                minAdvance = min(minAdvance, advance)
                assertTrue("folded line d=$d sample=$i", advance > 0.05f)
                assertTrue(up[i].y > 0.9f)
            }
            path
        }
        for (i in 0 until n) {
            val a = track.samples[i]
            val b = track.samples[(i + 1) % n]
            maxHeading = max(maxHeading, acos((a.forward dot b.forward).coerceIn(-1f, 1f)))
            assertTrue(a.curvature.isFinite() && abs(a.curvature) * track.railOffset < 0.9f)
            for (ds in listOf(-track.length, 0.37f, track.length + 0.75f)) {
                assertEquals(track.sampleAt(a.s + ds).curvature, track.curvatureAt(a.s + ds), 0f)
            }
        }
        val road = Geometry.road(track, 16f)
        for (i in 0 until n) for (j in 0..1) {
            val start = i * 24 + j * 3
            val a = road.positions[road.indices[start]]
            val b = road.positions[road.indices[start + 1]]
            val c = road.positions[road.indices[start + 2]]
            assertTrue("triangle $i/$j", (((b - a) cross (c - a)) dot track.samples[i].up) > 0f)
        }
        for (a in paths.indices) for (b in a until paths.size) {
            val left = paths[a]
            val right = paths[b]
            for (i in left.indices) for (j in right.indices) {
                if (a == b && (i == j || abs(i - j) == 1 || abs(i - j) == left.lastIndex)) continue
                val p = left[i]
                val q = left[(i + 1) % left.size]
                val r = right[j]
                val s = right[(j + 1) % right.size]
                if (max(p.x, q.x) < min(r.x, s.x) || min(p.x, q.x) > max(r.x, s.x)) continue
                fun side(u: Vec3, v: Vec3, w: Vec3) = (v.x - u.x) * (w.z - u.z) - (w.x - u.x) * (v.z - u.z)
                assertFalse("intersection $a/$b at $i/$j", side(p, q, r) * side(p, q, s) < 0f &&
                    side(r, s, p) * side(r, s, q) < 0f)
            }
        }
        println("TRACK L=${track.length} samples=$n lines=${paths.map { it.size }} minAdvance=$minAdvance " +
            "maxHeading=$maxHeading maxCurvature=${track.samples.maxOf { abs(it.curvature) }}")
        val grid = Race(track).karts
        grid.forEach {
            val f = track.sampleAt(it.s)
            assertTrue(f.forward.z < -0.98f && it.progress in -15.01f..-7.99f)
        }
        assertEquals(Vec3(0f, 0f, -27f), track.samples.first().pos)
    }

    @Test fun fourCornersClearActualRailPolylinesAtContact() {
        val kart = Kart(0, true, 0)
        var nearest = Float.MAX_VALUE
        var worst = ""
        for (side in listOf(-1f, 1f)) {
            val path = Geometry.edgePath(track, side * track.railOffset, 0.55f).first
            for ((index, sample) in track.samples.withIndex()) {
                for (j in -6..6) {
                    kart.psi = j * PI.toFloat() / 12f
                    val rot = Quat.lookRotation(sample.forward, sample.up) * Quat.axisAngle(Vec3.UP, kart.psi)
                    val center = sample.pos + sample.right * (kart.wallLimit(track) * side)
                    for (x in listOf(-1.06f, 1.06f)) for (z in listOf(-1.52f, 1.52f)) {
                        val p = center + rot.rotate(Vec3(x, 0.55f, z))
                        for (q in -4..4) {
                            val i = (index / 2 + q + path.size) % path.size
                            val a = path[i]
                            val ab = path[(i + 1) % path.size] - a
                            val t = (((p - a) dot ab) / (ab dot ab)).coerceIn(0f, 1f)
                            val gap = (p - a - ab * t).length() - Track.RAIL_RADIUS
                            if (gap < nearest) {
                                nearest = gap
                                worst = "s=${sample.s} yaw=${kart.psi} side=$side"
                            }
                        }
                    }
                }
            }
        }
        println("RAIL minGap=$nearest $worst")
        assertTrue("clearance $nearest at $worst", nearest >= 0f)
    }

    @Test fun repeatableReplayFourCarsThreeLapsAndNoRecordWrites() {
        val race = start(Mode.DEMO)
        val log = ArrayList<String>()
        var firstDrift = Float.NaN
        var firstSpray = Float.NaN
        var maxD = 0f
        var bumps = 0
        repeat(140 * Race.HZ) { i ->
            race.update(Race.STEP, idle)
            for (k in race.karts) {
                maxD = max(abs(k.d), maxD)
                assertTrue(abs(k.d) <= k.wallLimit(track) + 0.0001f)
                assertTrue(k.v <= k.speedLimit())
            }
            if (race.player.drifting && firstDrift.isNaN()) firstDrift = race.player.progress
            if (race.firstTurbo > 0 && firstSpray.isNaN()) firstSpray = race.player.progress
            bumps += race.events.count { it is GameEvent.Bump }
            if (i % 90 == 0 && i <= 34 * 90) log += "%d %.1f %.1f %.2f %d".format(i / 90,
                race.player.s, race.player.v, race.player.d, race.player.chargeLevel)
        }
        println("DEMO t s v d charge\n" + log.joinToString("\n"))
        println("DEMO order=${race.finishOrder} times=${race.karts.map { it.finishTime }} " +
            "walls=${race.karts.map { it.wallContacts }} maxD=$maxD firstDrift=$firstDrift spray=$firstSpray bumps=$bumps")
        assertNull(race.record)
        assertEquals(4, race.finishOrder.distinct().size)
        race.karts.forEach { assertEquals(3, it.completedLaps(track)) }
        assertTrue(firstDrift in 45f..135f && firstSpray in 60f..165f)
        val replay = start(Mode.DEMO)
        repeat(140 * 60) { replay.update(1f / 60, idle) }
        assertEquals(race.finishOrder, replay.finishOrder)
        assertEquals(race.player.finishTime, replay.player.finishTime, 0f)
    }

    @Test fun rollingLapPersistsThreeSplitsAndPlaysWithoutContact() {
        val race = start()
        val coach = KartAi(3, 0.96f)
        while (race.phase == Phase.RACING && race.raceTime < 140f) {
            race.update(Race.STEP, coach.drive(race.player, track, null, Race.STEP))
            if (race.playerLapDisplay() == 2 && race.raceTime - race.lapStart < 1f) assertNotNull(race.ghost())
        }
        val lap = checkNotNull(race.record)
        val encoded = lap.encode()
        val decoded = checkNotNull(LapRecord.decode(encoded, track))
        assertEquals(race.bestLap, decoded.seconds, 0f)
        assertEquals(track.length, decoded.at(lap.seconds)!!.s, 0f)
        assertEquals(0f, decoded.at(0f)!!.s, 0f)
        assertEquals(decoded.seconds, decoded.sectors.sum(), 0.001f)
        assertNull(decoded.at(decoded.seconds + 1f))
        assertNull(LapRecord.decode(encoded.copyOf(100), track))
        encoded[2] = 0
        assertNull(LapRecord.decode(encoded, track))
        println("GHOST lap=${lap.seconds} sectors=${lap.sectors} points=${lap.path.size}")
    }

    @Test fun simultaneousCrossingUsesFractionalTime() {
        val race = start()
        race.karts.forEachIndexed { i, k ->
            k.progress = 3 * track.length - (4 - i) * 0.045f
            k.s = track.wrap(k.progress)
            k.v = 27f
            k.d = -4.5f + 3f * i
        }
        race.update(Race.STEP, idle)
        assertEquals(listOf(3, 2, 1, 0), race.finishOrder)
        assertEquals(4, race.player.place)
    }

    @Test fun practiceFirstDriftWithoutPositionOverrides() {
        val race = start(Mode.PRACTICE)
        var sawSpeed = false
        var sawSteer = false
        var sawGrip = false
        var sawRelease = false
        repeat(15 * Race.HZ) {
            val steer = if (race.player.progress > 63f) 0.55f else 0f
            val grip = race.player.progress in 68f..96f
            val input = gas.copy(steer = steer, drift = grip)
            val hint = race.hint(input)
            sawSpeed = sawSpeed || hint.contains("加速")
            sawSteer = sawSteer || hint.contains("向右")
            sawGrip = sawGrip || hint.contains("侧面")
            sawRelease = sawRelease || hint.contains("喷射")
            race.update(Race.STEP, input)
        }
        println("PRACTICE t=${race.raceTime} s=${race.player.progress} wall=${race.player.wallContacts} turbo=${race.firstTurbo}")
        assertEquals(Phase.FINISHED, race.phase)
        assertTrue(sawSpeed && sawSteer && sawGrip && sawRelease)
        assertEquals(0, race.player.wallContacts)
        assertTrue(race.firstTurbo > 0)
        assertNull(race.record)
        race.startCountdown(Mode.PRACTICE)
        assertEquals(0, race.firstTurbo)
        assertTrue(race.events.isEmpty())
        assertEquals(0f, race.player.turnRate, 0f)
        assertTrue(race.player.wheelSpin.all { it == 0f })
        assertTrue(race.finishOrder.isEmpty())
    }

    @Test fun practiceSupportsAllThreeReleasesOnTheRoad() {
        for (tier in 1..3) {
            val race = start(Mode.PRACTICE)
            val k = race.player
            var released = false
            while (race.phase == Phase.RACING) {
                if (k.chargeLevel == tier) released = true
                race.update(Race.STEP, gas.copy(steer = if (k.progress > 58f) 0.6f else 0f,
                    drift = !released && k.progress > 61f))
            }
            assertEquals(tier, race.firstTurbo)
            assertEquals(0, k.wallContacts)
        }
    }

    @Test fun stationaryPlayerIsNotShovedByLappingRivals() {
        val race = start()
        repeat(130 * Race.HZ) { race.update(Race.STEP, idle) }
        assertEquals(3, race.finishOrder.size)
        assertEquals(-15f, race.player.progress, 0f)
        assertEquals(-2.6f, race.player.d, 0.01f)
    }

    @Test fun suspensionFollowsBankedAndTwistedRoad() {
        var peak = 0f
        for (s in track.samples) for (w in Kart.WHEELS) {
            val p = s.pos + s.right * (w.x + 2f) - s.forward * w.z
            val h = track.suspensionHeight(s.s, p, s.up)
            peak = max(peak, abs(h))
            val displaced = track.suspensionHeight(s.s, p + s.up * 0.008f, s.up)
            assertEquals("s=${s.s}", h - 0.008f, displaced, 0.00004f)
        }
        println("SUSPENSION peak=$peak")
        assertTrue(peak in 0.02f..0.35f)
    }

    @Test fun reverseBrakeSpeedCapsAndExpiredBoost() {
        val k = Kart(0, true, 0)
        k.reset(track, -15f, 0f)
        repeat(90) { k.update(Race.STEP, DriveInput(brake = 1f), track, events) }
        assertEquals(-Kart.REVERSE_MAX, k.v, 0f)
        repeat(90) { k.update(Race.STEP, gas, track, events) }
        assertTrue(k.v > 4f)
        k.nitroCount = 1
        k.update(Race.STEP, gas.copy(nitroPressed = true), track, events)
        repeat(240) {
            k.update(Race.STEP, gas, track, events)
            assertTrue(k.v <= k.speedLimit())
        }
        assertEquals(0f, k.nitroTime, 0f)
        assertEquals(0f, k.boostExtra, 0f)
        assertTrue(k.v <= Kart.MAX_SPEED)
    }

    @Test fun contactCancelsNitroPadAndDriftInEitherDirection() {
        for (dir in listOf(1f, -1f)) {
            val k = Kart(0, true, 0)
            val pad = track.boostPads.first()
            k.reset(track, pad.s, pad.d)
            k.v = 30f
            k.nitroCount = 1
            k.update(Race.STEP, DriveInput(1f, steer = 0.4f, drift = true, nitroPressed = true), track, events)
            assertTrue(k.boostTime > 0f && k.nitroTime > 0f && k.drifting)
            k.v = if (dir > 0f) 40f else -8f
            k.phi = -dir * 0.8f
            k.psi = k.phi
            k.d = track.halfWidth
            k.update(Race.STEP, idle.copy(drift = true), track, events)
            assertFalse(k.boosting || k.drifting)
            assertEquals(0f, k.boostExtra, 0f)
            assertTrue(abs(k.d) <= k.wallLimit(track))
        }
    }

    @Test fun missedFramesPauseAndFreshInput() {
        val race = start()
        race.update(0.2f, gas)
        assertEquals(0.2f, race.raceTime, 0.0001f)
        race.update(0.501f, gas)
        assertTrue(race.paused)
        race.update(0.2f, gas)
        assertTrue(race.events.isEmpty())
        assertEquals(0.2f, race.raceTime, 0.0001f)
        race.pause(false)
        race.player.nitroCount = 1
        race.update(0.001f, gas.copy(nitroPressed = true))
        race.update(0.04f, idle)
        assertEquals(1, race.events.count { it is GameEvent.Nitro })
        race.startCountdown()
        assertEquals(0f, race.player.nitroTime, 0f)
        assertEquals(0f, race.raceTime, 0f)
    }

    @Test fun handEdgesSurviveReleaseButNotFocusOrTrackingLoss() {
        val hand = HandLatch()
        hand.push(Buttons(), 1)
        hand.push(Buttons(HandLatch.PRIMARY), 4)
        hand.push(Buttons(), 6)
        assertEquals(HandLatch.PRIMARY, hand.take(9, true).pressed)
        assertEquals(0, hand.take(11, true).pressed)
        hand.push(Buttons(HandLatch.GRIP, trigger = 1f), 15)
        assertTrue(hand.take(370, true).lost)
        hand.push(Buttons(HandLatch.PRIMARY), 375)
        assertEquals(0, hand.take(376, true).pressed)
        hand.push(Buttons(), 390)
        hand.take(395, true)
        hand.push(Buttons(trigger = 1f), 400)
        val frame = hand.take(405, false)
        assertEquals(0f, frame.buttons.trigger, 0f)
        assertTrue(frame.lost)
        hand.reset()
        assertFalse(hand.take(450, false).lost)
        hand.push(Buttons(), 500)
        assertFalse(hand.take(505, false).lost)
        hand.push(Buttons(), 530)
        hand.take(531, true)
        hand.push(Buttons(trigger = Float.NaN), 532)
        val fault = hand.take(533, true)
        assertTrue(fault.lost)
        assertEquals(Buttons(), fault.buttons)
    }

    @Test fun wheelsAndCameraStayOnTheirOwnAxes() {
        val race = start()
        val k = race.player
        k.v = 22f
        k.update(Race.STEP, gas.copy(steer = 0.5f), track, events)
        assertTrue(k.wheelSpin.all { it < 0f })
        assertTrue(k.steerAngle(1) < k.steerAngle(0))
        assertEquals(0f, k.steerAngle(2), 0f)
        val cam = ChaseCamera()
        val s = track.sampleAt(k.s)
        for (m in listOf(ViewMode.CHASE, ViewMode.COCKPIT)) {
            cam.mode = m
            cam.snap()
            cam.update(k, s, Race.STEP)
            val p = cam.rootPose(race, Vec3.ZERO, 0f)
            assertEquals(1f, p.scale, 0f)
            assertEquals(1f, p.rotation.rotate(Vec3.UP).y, 0.0001f)
            assertTrue((p.position + p.rotation.rotate(cam.position)).length() < 0.0001f)
        }
        for (i in Kart.WHEELS.indices) {
            val m = KartModel.wheel(i)
            val r = Kart.WHEELS[i].radius
            assertEquals(-r, m.positions.minOf { it.y }, 0.0001f)
        }
        val ribbon = MeshData()
        Geometry.haloRibbon(ribbon, listOf(Vec3.ZERO, Vec3(0f, 0f, 1f)), List(2) { Vec3.UP },
            0.5f, Uv.point(0f, 0f), false, true)
        assertEquals(6, ribbon.indices.size)
        assertEquals(0.5f, ribbon.boundsHalf().z, 0f)
        assertEquals(0f, KartModel.flame().positions.minOf { it.z }, 0.0001f)
    }

    @Test fun garageViewsUseFixedAnchorsAndSameScaleAsLiveDriving() {
        val race = Race(track)
        val sample = track.sampleAt(race.player.s)
        val origin = sample.pos + sample.right * race.player.d
        val car = Quat.lookRotation(sample.forward, sample.up)
        val anchor = Vec3(1f, 1.43f, -1.5f)
        val head = Quat.axisAngle(Vec3(2f, -0.25f, 0.6f), 0.38f)
        for (view in Garage.entries) {
            val pose = view.pose(sample, origin, anchor, head)
            assertEquals(1f, pose.scale, 0f)
            val eye = pose.position + pose.rotation.rotate(origin + car.rotate(view.eye))
            val focus = pose.position + pose.rotation.rotate(origin + car.rotate(view.target))
            assertTrue((anchor - eye).length() < 0.0001f)
            assertTrue(((focus - eye).normalized() dot head.rotate(Vec3(0f, 0f, -1f))) > 0.9999f)
        }
        val yoke = KartModel.yoke()
        assertTrue(yoke.positions.maxOf { it.y } * 0.78f + 0.79f < Garage.DASH.eye.y - 0.10f)
        val diameter = track.samples.maxOf { a -> track.samples.maxOf { b -> (a.pos - b.pos).length() } }
        println("COURSE furthestCenters=$diameter eyeAboveWheel=${Garage.DASH.eye.y - 0.79f - yoke.positions.maxOf { it.y } * 0.78f}")
        assertTrue(diameter + 30f < 350f)
    }

    @Test fun wheelMeshesHaveSoundBoundsNormalsAndNoFlippedTyreFaces() {
        for (index in Kart.WHEELS.indices) {
            val wheel = Kart.WHEELS[index]
            val m = KartModel.wheel(index)
            val center = m.boundsCenter()
            val half = m.boundsHalf()
            assertEquals(wheel.radius, half.z, 0.00001f)
            assertTrue(m.normals.all { abs(it.length() - 1f) < 0.0001f })
            assertTrue(m.positions.all {
                abs(it.x - center.x) <= half.x + 0.000001f && abs(it.y - center.y) <= half.y + 0.000001f &&
                    abs(it.z - center.z) <= half.z + 0.000001f
            })
            var triangles = 0
            for (i in m.indices.indices step 3) {
                val ia = m.indices[i]
                val ib = m.indices[i + 1]
                val ic = m.indices[i + 2]
                val a = m.positions[ia]
                val b = m.positions[ib]
                val c = m.positions[ic]
                if (abs(a.x) > wheel.halfWidth || abs(b.x) > wheel.halfWidth || abs(c.x) > wheel.halfWidth) continue
                val n = (b - a) cross (c - a)
                assertTrue((n dot (m.normals[ia] + m.normals[ib] + m.normals[ic])) > 0f)
                triangles++
            }
            assertTrue(triangles > 800)
        }
    }

    // Four cars, three computer drivers and one camera at one integration step per render.
    // The timer is a local diagnostic, with deliberately no host-speed assertion.
    @Test fun equivalentPoseQueriesWithScalarLookahead() {
        val frames = 1600
        var poses = 0
        var scalars = 0
        fun batch(scalar: Boolean): Float {
            poses = 0
            scalars = 0
            fun pose(s: Float): TrackSample {
                poses++
                return track.sampleAt(s)
            }
            fun curvature(s: Float): Float {
                if (!scalar) return pose(s).curvature
                scalars++
                return track.curvatureAt(s)
            }
            var sum = 0f
            for (frame in 0 until frames) {
                val s = frame * track.length / frames
                for (i in 0..3) {
                    val d = s + 6.7f * i
                    sum += curvature(d)
                    if (i > 0) {
                        sum += curvature(d + 14f)
                        for (j in 0..10) sum += abs(curvature(d + j * 4f))
                    }
                    val sample = pose(d)
                    sum += sample.pos.x
                    if (i == 0) {
                        sum += (if (scalar) sample else pose(d)).forward.z
                        sum += (if (scalar) sample else pose(d)).pos.y
                    }
                }
            }
            return sum
        }
        val expected = batch(false)
        assertEquals(frames * 46, poses)
        assertEquals(expected, batch(true), 0f)
        assertEquals(frames * 4, poses)
        assertEquals(frames * 40, scalars)
        val before = mutableListOf<Long>()
        val after = mutableListOf<Long>()
        repeat(7) { i ->
            for (scalar in listOf(i % 2 == 0, i % 2 != 0)) {
                val start = System.nanoTime()
                val sum = batch(scalar)
                val ns = System.nanoTime() - start
                if (i > 1) (if (scalar) after else before).add(ns)
                assertEquals(expected, sum, 0f)
            }
        }
        println("QUERIES frames=$frames posesEach=46->4 scalarEach=0->40 beforeNs=$before afterNs=$after")
    }

    @Test fun cockpitEyeClearanceAndSightlineAcrossTheFullReplay() {
        val race = start(Mode.DEMO)
        val cam = ChaseCamera().apply { mode = ViewMode.COCKPIT }
        // AABB per triangle gives a conservative lower bound. Include the steering wheel's
        // full rotation envelope, not the driver's mesh (hidden in first person).
        val boxes = mutableListOf<Pair<Vec3, Vec3>>()
        for (mesh in listOf(KartModel.body(0), KartModel.glow(0))) {
            for (tri in mesh.indices.chunked(3)) {
                val vertices = tri.map { mesh.positions[it] }
                boxes += Vec3(vertices.minOf { it.x }, vertices.minOf { it.y }, vertices.minOf { it.z }) to
                    Vec3(vertices.maxOf { it.x }, vertices.maxOf { it.y }, vertices.maxOf { it.z })
            }
        }
        val yoke = KartModel.yoke().positions
        val radius = yoke.maxOf { hypot(it.x, it.y) } * 0.78f
        val half = Vec3(radius, radius, yoke.maxOf { abs(it.z) } * 0.78f)
        val hub = Vec3(0f, 0.79f, -0.40f)
        boxes += (hub - half) to (hub + half)
        fun separation(point: Vec3): Float {
            var nearest = Float.MAX_VALUE
            for (i in boxes.indices) {
                val (a, b) = boxes[i]
                val x = point.x - point.x.coerceIn(a.x, b.x)
                val y = point.y - point.y.coerceIn(a.y, b.y)
                val z = point.z - point.z.coerceIn(a.z, b.z)
                nearest = min(nearest, x * x + y * y + z * z)
            }
            return sqrt(nearest)
        }
        var worst = ""
        var nearestEye = Float.MAX_VALUE
        var nearestForward = Float.MAX_VALUE
        var ticks = 0
        while (race.phase == Phase.RACING && race.raceTime < 120f) {
            race.update(Race.STEP, idle)
            val k = race.player
            val smp = track.sampleAt(k.s)
            cam.update(k, smp, Race.STEP)
            val inverse = Quat.lookRotation(smp.forward * cos(k.visualYaw) - smp.right * sin(k.visualYaw),
                smp.up).conjugate()
            val eye = inverse.rotate(cam.position - smp.pos - smp.right * k.d)
            val forward = inverse.rotate(Vec3(-sin(cam.yaw), 0f, -cos(cam.yaw)))
            nearestEye = min(nearestEye, separation(eye))
            if (ticks++ % 9 == 0) {
                // At a 10 cm interval a surface hit would produce a sample within 5 cm.
                for (j in 1..20) {
                    val point = eye + forward * (j * 0.1f)
                    val gap = separation(point)
                    if (gap < nearestForward) {
                        nearestForward = gap
                        worst = "s=${k.s} eye=$eye ray=$point"
                    }
                }
            }
        }
        println("COCKPIT ticks=$ticks nearestEye=$nearestEye nearestForward=$nearestForward $worst")
        assertTrue(race.player.finished)
        assertTrue(nearestEye > 0.15f)
        assertTrue(nearestForward > 0.05f)
    }
}
