package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.*
import java.io.File
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class ChargeReplayTest {
    private val messages = mutableListOf<String>()
    private val probe = ChargeReplay { messages += it }
    private val stage = WorldStageTransform(Vec3.ZERO, Quat.IDENTITY, Vec3.ZERO, Quat.IDENTITY, Vec3.ZERO, 0f)
    private fun mark(bits: Int, position: WorldStageTransform = stage, hmd: StagePose? = null) {
        for (flag in listOf(1, 2, 4, 8)) {
            probe.record(flag, bits and flag != 0, bits and flag and probe.suppressed.inv() != 0)
        }
        probe.finishFrame(position, hmd)
    }

    @Test fun fiveCompletePassesUseOneSwitchAtATime() {
        assertFalse(probe.step(39.4f, 0, true))
        val off = listOf(0, 3, 15, 12, 0)
        var ns = 0L
        val tracks = listOf("red", "white").map {
            DragonTrack.parse(File("src/main/assets/meshes/dragon_anim_$it.canm").readBytes())
        }
        for (i in off.indices) {
            assertTrue(probe.step(if (i == 0) 55.5f else 71.5f, ns, true))
            assertEquals(off[i], probe.suppressed)
            for (j in 0 until 640) {
                val t = 55.5f + j / 40f
                if (j > 0) assertFalse(probe.step(t, ns, true))
                var bits = 0
                for ((index, track) in tracks.withIndex()) {
                    val pose = track.sample(t)
                    assertTrue(pose.isVisible)
                    if (pose.charge * 1800f > 25f || pose.breath > 0.03f) bits = bits or (1 shl index)
                    if (pose.charge * 1.15f + pose.breath * 0.85f > 0.04f) bits = bits or (4 shl index)
                }
                mark(bits)
                ns += 25_000_000L
            }
        }
        assertFalse(probe.step(71.5f, ns, true))
        assertEquals(10, messages.size)
        for (i in off.indices) {
            assertTrue(messages[i * 2].startsWith("begin id=$i off=${off[i]} "))
            val states = Base64.getDecoder().decode(messages[i * 2 + 1].substringAfter("states="))
            assertEquals(640, states.size)
            for (t in listOf(58, 61, 65, 69)) {
                val expected = if (t == 61 || t == 65) 255 xor off[i] else 0
                assertEquals(expected, states[(t * 40) - 2220].toInt() and 255)
            }
        }
        assertTrue(probe.finished)
        assertEquals(0, probe.suppressed)
        assertFalse(probe.step(55.5f, ns + 1, true))
    }

    @Test fun noExtraOrWrongChapterLeavesNormalPlayAlone() {
        for (value in listOf(null, "on", "V1", "v1 ")) {
            ChargeReplay.arm(value)
            ChargeReplay.onChapter(true)
            assertNull(ChargeReplay.current)
        }
        ChargeReplay.arm("v1")
        ChargeReplay.onChapter(false)
        ChargeReplay.onChapter(true)
        assertNull(ChargeReplay.current)
    }

    @Test fun rejectsInputAndClearsVisibilityMask() {
        assertTrue(ChargeReplay.idle(ProcessedControllerFrame()))
        assertFalse(ChargeReplay.idle(ProcessedControllerFrame().apply { moveVertical = .1f }))
        assertFalse(ChargeReplay.idle(ProcessedControllerFrame().apply { thunderFired = true }))
        probe.step(55.5f, 0, true)
        mark(0)
        probe.step(71.5f, 1, true)
        assertEquals(3, probe.suppressed)
        assertFalse(probe.step(57f, 2, false))
        assertTrue(probe.finished)
        assertEquals(0, probe.suppressed)
    }

    @Test fun missingOrUnexpectedRendererInvalidatesPass() {
        probe.step(55.5f, 0, true)
        probe.record(1, false, false)
        probe.finishFrame(stage, null)
        assertTrue(probe.finished)
        val bad = ChargeReplay { messages += it }
        bad.step(55.5f, 0, true)
        bad.record(2, true, false)
        assertTrue(bad.finished)
    }

    @Test fun cameraMotionOrTrackingChangeInvalidatesPass() {
        probe.step(55.5f, 0, true)
        mark(0)
        mark(0, stage.copy(viewerWorldPos = Vec3(.2f, 0f, 0f)))
        assertTrue(probe.finished)
        val lost = ChargeReplay { messages += it }
        lost.step(55.5f, 0, true)
        for (pose in listOf(StagePose(Vec3.UP, Quat.IDENTITY), null)) {
            for (bit in listOf(1, 2, 4, 8)) lost.record(bit, false, false)
            lost.finishFrame(stage, pose)
        }
        assertTrue(lost.finished)
        assertTrue(messages.none { "Vec3" in it })
    }
}
