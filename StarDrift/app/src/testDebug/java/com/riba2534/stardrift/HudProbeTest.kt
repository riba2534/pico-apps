package com.riba2534.stardrift

import androidx.compose.runtime.snapshots.Snapshot
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.ViewMode
import com.riba2534.stardrift.game.RootPose
import com.riba2534.stardrift.game.Vec3
import com.riba2534.stardrift.game.Quat
import org.junit.Assert.*
import org.junit.Test

class HudProbeTest {
    @Test fun rawIntervalsAndMarkersFlushAtTheSameBoundariesAndResetWithTheRace() {
        val race = Race()
        fun sample(frame: Int, ns: Long): String? {
            HudProbe.begin()
            HudProbe.hit(frame and 1)
            HudProbe.wrote(1)
            return HudProbe.sample(frame, ns, ns / 1e9f, race, ViewMode.CHASE)
        }
        HudProbe.resetTelemetry()
        val first = checkNotNull(sample(1, 12_345_678))
        assertTrue(first.startsWith("n=1 phase=TITLE mode=RACE paused=false view=CHASE time="))
        assertTrue(first.endsWith(" frame=natural writes=1 layout=atlas marks=1 ns=12345678,"))
        for (i in 2..128) assertNull(sample(i, 1_000_000))
        val full = checkNotNull(sample(129, 1_000_000))
        assertTrue(full.endsWith(" writes=" + "1".repeat(128) + " layout=atlas marks=" +
            "01".repeat(64) + " ns=" + "1000000,".repeat(128)))
        assertNull(sample(130, 250_000_000))
        assertTrue(checkNotNull(sample(131, 750_000_000)).endsWith(" marks=01 ns=250000000,750000000,"))
        assertNull(sample(132, 1_000_000))
        HudProbe.resetTelemetry()
        assertEquals(first, sample(1, 12_345_678))
    }

    @Test fun markersStayAlignedAndDoNotCarryBetweenUpdates() {
        repeat(128) { index ->
            HudProbe.begin()
            for (bit in listOf(1, 2, 4, 8, 16)) {
                if (index and bit != 0) repeat(2) { HudProbe.hit(bit) }
            }
            HudProbe.record(index)
        }
        val line = StringBuilder()
        HudProbe.appendTo(line, 128)
        assertEquals(" frame=natural writes=" + "0".repeat(128) +
            " layout=atlas marks=" + "0123456789ABCDEFGHIJKLMNOPQRSTUV".repeat(4), line.toString())
    }

    @Test fun publicationDoesNotCountAsDrawingAndMeshFailureIsDistinct() {
        HudProbe.begin()
        HudProbe.hit(1)
        HudProbe.record(0)
        HudProbe.begin()
        HudProbe.wrote(1)
        HudProbe.record(1)
        HudProbe.begin()
        HudProbe.wrote(8)
        HudProbe.record(2)
        HudProbe.drawn()
        HudProbe.begin()
        HudProbe.record(3)
        HudProbe.begin()
        HudProbe.wrote(4)
        HudProbe.record(4)
        val line = StringBuilder()
        HudProbe.appendTo(line, 5)
        assertEquals(" frame=natural writes=01824 layout=atlas marks=10000", line.toString())
    }

    @Test fun inspectionIsARigidTransformAboutTheInitialEye() {
        assertFalse(HudProbe.inspect)
        val eye = Vec3(-2f, 1.6f, 4f)
        val yaw = -0.21f
        val pose = RootPose(Vec3(5f, 2f, 3f), Quat.axisAngle(Vec3.UP, yaw), 1f)
        val initial = pose.rotation * Quat.axisAngle(Vec3(1f, 0f, 0f), 0.3f)
        val inspect = HudProbe.inspection(pose, eye, yaw, initial)
        assertEquals(pose.scale, inspect.scale, 0f)
        assertEquals((pose.position - eye).length(), (inspect.position - eye).length(), 0.0001f)
        val up = initial.conjugate().rotate(inspect.rotation.rotate(Vec3(0f, 0f, -1f)))
        assertEquals(kotlin.math.sin(0.205f), up.y, 0.0001f)
        val anchorLocal = pose.rotation.conjugate().rotate(eye - pose.position)
        assertTrue((inspect.position + inspect.rotation.rotate(anchorLocal) - eye).length() < 0.0001f)
    }

    @Test fun centeredFramingKeepsDashboardAndWorldAtTheSameRelativeAngle() {
        assertEquals("natural", HudProbe.frameName(null))
        assertEquals("natural", HudProbe.frameName("unknown"))
        assertEquals("inspect", HudProbe.frameName("inspect"))
        assertEquals("centered", HudProbe.frameName("centered"))
        val eye = Vec3(1f, 1.7f, -2f)
        val yaw = 0.3f
        val initial = Quat.axisAngle(Vec3.UP, yaw) * Quat.axisAngle(Vec3(1f, 0f, 0f), .37f)
        val pose = RootPose(Vec3(0f, -1f, -7f), Quat.axisAngle(Vec3.UP, yaw), 1f)
        val old = HudProbe.inspection(pose, eye, yaw, initial, false)
        val centered = HudProbe.inspection(pose, eye, yaw, initial, true)
        val panel = HudProbe.panelRotation(initial, true)
        val delta = panel * initial.conjugate()
        assertTrue(((centered.position - eye) - delta.rotate(old.position - eye)).length() < .0001f)
        val forward = Vec3(0f, 0f, -1f)
        assertTrue((centered.rotation.rotate(forward) - delta.rotate(old.rotation.rotate(forward))).length() < .0001f)
        assertEquals(kotlin.math.sin(-.105f), initial.conjugate().rotate(panel.rotate(forward)).y, .0001f)
        assertEquals(kotlin.math.sin(.100f), initial.conjugate().rotate(centered.rotation.rotate(forward)).y, .0001f)
        assertEquals(initial, HudProbe.panelRotation(initial, false))
    }

    @Test fun previousSnapshotStaysConsistentAndFrozenTextLeavesTheRaceLive() {
        val h = HudState()
        h.mode = Mode.DEMO
        h.phase = Phase.RACING
        h.speedKmh = 80
        h.raceTime = 3.21f
        h.chargeLevel = 1
        val frozen = HudProbe.freeze(h)
        val previous = Snapshot.takeSnapshot()
        try {
            Snapshot.withMutableSnapshot {
                h.speedKmh = 104
                h.raceTime = 3.31f
                h.chargeLevel = 2
            }
            previous.enter {
                assertEquals(80, h.speedKmh)
                assertEquals(1, h.chargeLevel)
                assertEquals(3.21f, h.raceTime, 0f)
            }
        } finally {
            previous.dispose()
        }
        assertEquals(104, h.speedKmh)
        assertEquals(2, h.chargeLevel)
        assertEquals(3.31f, h.raceTime, 0f)
        assertEquals(80, frozen.speedKmh)
        assertEquals(1, frozen.chargeLevel)
        assertEquals(3.21f, frozen.raceTime, 0f)
    }
}
