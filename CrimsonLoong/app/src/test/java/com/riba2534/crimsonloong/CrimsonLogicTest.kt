package com.riba2534.crimsonloong

import com.riba2534.crimsonloong.core.DragonTrack
import com.riba2534.crimsonloong.core.FilmAnchors
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.FilmTimeline
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.StoryChapter
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.VrCameraRig
import com.riba2534.crimsonloong.core.VrViewpoint
import com.riba2534.crimsonloong.core.catmullRom
import com.riba2534.crimsonloong.core.pulse
import com.riba2534.crimsonloong.core.sm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class CrimsonLogicTest {

    private fun buildSyntheticTrack(nFrames: Int = 31, nKnots: Int = 12, fps: Float = 15f): ByteArray {
        val frameBytes = 208 + nKnots * 16
        val buf = ByteBuffer.allocate(32 + nFrames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('C'.code.toByte()).put('A'.code.toByte()).put('N'.code.toByte()).put('M'.code.toByte())
        buf.putInt(1)
        buf.putInt(nFrames)
        buf.putInt(nKnots)
        buf.putFloat(fps)
        buf.putFloat(172f)
        buf.putFloat(3.6f)
        buf.putFloat(1.0f)
        for (fi in 0 until nFrames) {
            val t = fi / fps
            val hx = 10f + sin(t) * 2f
            val hy = 35f + t * 0.5f
            val hz = -20f + t * 3f
            buf.putFloat(hx).putFloat(hy).putFloat(hz) // headPos
            buf.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(1f) // headQuat
            buf.putFloat(1.0f) // headScale
            buf.putFloat(hx).putFloat(hy - 0.5f).putFloat(hz + 2.5f) // mouthPos
            // 9 states: jaw, roar, charge, breath, glow, lid, reach, vis, speed
            val states = floatArrayOf(0.1f, 0.0f, 0.2f, 0.0f, 0.3f, 0.0f, 0.1f, 1.0f, 12.0f)
            for (v in states) buf.putFloat(v)
            // 4 legs
            for (li in 0 until 4) {
                buf.putFloat(hx + (if (li % 2 == 0) 2f else -2f)).putFloat(hy - 2f).putFloat(hz - 10f - li * 8f)
                buf.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(1f)
                buf.putFloat(1.0f)
            }
            // knots curving smoothly backward
            for (ki in 0 until nKnots) {
                val frac = ki.toFloat() / (nKnots - 1)
                val angle = frac * PI.toFloat() * 1.5f
                buf.putFloat(hx + sin(angle) * 6f)
                buf.putFloat(hy - frac * 15f)
                buf.putFloat(hz - frac * 140f)
                buf.put(0).put(127).put(0) // dorsal normal +Y
                buf.put(((3.4f * (1f - 0.7f * frac) / 5.5f) * 255f).toInt().coerceIn(0, 255).toByte())
            }
        }
        return buf.array()
    }

    private fun sampleAnchors(): FilmAnchors = FilmAnchors.parseJson(
        """
        {
          "film": {
            "dt": 0.5,
            "cam": [-10.0, 8.0, 80.0, -5.0, 12.0, 72.0, 0.0, 20.0, 60.0],
            "look": [4.0, 32.0, -40.0, 4.0, 35.0, -35.0, 5.0, 45.0, -20.0],
            "pearl": [6.0, 75.0, -15.0, 8.0, 95.0, -30.0, 8.5, 127.0, -66.0]
          },
          "anchors": {
            "rift": [-18.0, 148.0, -138.0],
            "clash1": [5.0, 51.5, 13.5],
            "boltHit": [-56.1, 78.6, 2.5],
            "clash2": [7.0, 70.0, -4.0],
            "splash": [-6.0, 0.05, 45.1],
            "exitR": [-1.0, 0.05, 25.5],
            "exitW": [2.2, 0.05, 50.0]
          }
        }
        """.trimIndent(),
    )

    @Test
    fun quatMathAndNormalizationStayUnitAndFinite() {
        val qYaw = Quat.fromYaw((PI / 2.0).toFloat())
        val rotated = qYaw.rotate(Vec3(10f, 0f, 0f))
        assertEquals(0f, rotated.x, 1e-4f)
        assertEquals(0f, rotated.y, 1e-4f)
        assertEquals(-10f, rotated.z, 1e-4f)

        val qZero = Quat(0f, 0f, 0f, 0f).normalized()
        assertEquals(Quat.IDENTITY, qZero)

        val qLook = Quat.lookRotation(Vec3(1f, 2f, -3f), Vec3.UP)
        assertTrue(qLook.isFinite())
        val len = sqrt(qLook.x * qLook.x + qLook.y * qLook.y + qLook.z * qLook.z + qLook.w * qLook.w)
        assertEquals(1f, len, 1e-4f)
        val fwd = qLook.rotate(Vec3.FORWARD)
        val expected = Vec3(1f, 2f, -3f).normalized()
        assertEquals(expected.x, fwd.x, 1e-3f)
        assertEquals(expected.y, fwd.y, 1e-3f)
        assertEquals(expected.z, fwd.z, 1e-3f)

        val slerped = Quat.IDENTITY.slerpTo(qLook, 0.5f)
        assertTrue(slerped.isFinite())
        assertEquals(1f, sqrt(slerped.x * slerped.x + slerped.y * slerped.y + slerped.z * slerped.z + slerped.w * slerped.w), 1e-4f)

        assertEquals(5f, catmullRom(0f, 5f, 10f, 15f, 0f), 1e-5f)
        assertEquals(10f, catmullRom(0f, 5f, 10f, 15f, 1f), 1e-5f)
        assertEquals(0f, sm(10f, 20f, 5f), 1e-5f)
        assertEquals(1f, sm(10f, 20f, 25f), 1e-5f)
        assertTrue(pulse(24.2f, 24.0f, 0.2f, 1.0f) > 0.9f)
    }

    @Test
    fun filmTimelineAtmosphereMatchesEpicDramaticArc() {
        val dusk = FilmTimeline.evaluate(4.0f)
        assertEquals(0f, dusk.stormMix, 1e-4f)
        assertTrue(dusk.sunLux > 3000f)
        assertEquals(0f, dusk.stormLux, 1e-3f)

        val omenStrike = FilmTimeline.evaluate(27.46f)
        assertTrue("Lightning strike at OMEN should fire bright flash", omenStrike.stormFlash > 0.8f)

        val stormDuel = FilmTimeline.evaluate(38.0f)
        assertEquals(1f, stormDuel.stormMix, 1e-3f)
        assertTrue(stormDuel.stormLux > 1000f)

        val blastPeak = FilmTimeline.evaluate(FilmBeats.BLAST + 0.03f)
        assertTrue("Blast detonation whiteout peaks near t=67.53", blastPeak.blastWhite > 0.7f)
        assertTrue("Haptic rumble fires on blast", blastPeak.hapticPulse > 0.6f)

        val finaleEnd = FilmTimeline.evaluate(88.0f)
        assertEquals(0f, finaleEnd.stormMix, 1e-3f)
        assertTrue(finaleEnd.duskFade > 0.5f)

        assertEquals(StoryChapter.AWAKEN, StoryChapter.activeAt(4.0f))
        assertEquals(StoryChapter.FIRE_ROAR, StoryChapter.activeAt(24.5f))
        assertEquals(StoryChapter.BEAM_DUEL, StoryChapter.activeAt(65.0f))
        assertEquals(StoryChapter.FINALE, StoryChapter.activeAt(76.0f))

        val mid = FilmTimeline.beamMidAt(64.5f, Vec3(-20f, 70f, -15f), Vec3(30f, 70f, -15f))
        assertTrue(mid.x in -10f..25f)
        assertEquals(71.4f, mid.y, 1e-3f)
    }

    @Test
    fun dragonTrackSpineIsSmoothOrthonormalAndInteractiveRoarBoosts() {
        val track = DragonTrack.parse(buildSyntheticTrack())
        val pose = track.sample(1.05f, interactiveRoar = 0.85f)
        assertTrue(pose.isVisible)
        assertTrue(pose.headPos.isFinite())
        assertTrue(pose.headQuat.isFinite())
        assertTrue("Interactive roar opens jaw", pose.jaw >= 0.75f)
        assertTrue("Interactive roar activates breath", pose.breath >= 0.75f)
        assertEquals(4, pose.legs.size)

        val nSegs = 64
        val c = FloatArray((nSegs + 1) * 3)
        val tArr = FloatArray((nSegs + 1) * 3)
        val nArr = FloatArray((nSegs + 1) * 3)
        val bArr = FloatArray((nSegs + 1) * 3)
        val rArr = FloatArray(nSegs + 1)
        pose.evaluateSpine(nSegs, c, tArr, nArr, bArr, rArr)

        for (i in 0..nSegs) {
            val k = i * 3
            val tv = Vec3(tArr[k], tArr[k + 1], tArr[k + 2])
            val nv = Vec3(nArr[k], nArr[k + 1], nArr[k + 2])
            val bv = Vec3(bArr[k], bArr[k + 1], bArr[k + 2])
            assertTrue(Vec3(c[k], c[k + 1], c[k + 2]).isFinite())
            assertEquals(1f, tv.length(), 1e-3f)
            assertEquals(1f, nv.length(), 1e-3f)
            assertEquals(1f, bv.length(), 1e-3f)
            assertEquals(0f, abs(tv.dot(nv)), 1e-3f)
            assertEquals(0f, abs(tv.dot(bv)), 1e-3f)
            assertEquals(0f, abs(nv.dot(bv)), 1e-3f)
            assertTrue(rArr[i] >= 0f && rArr[i] <= 5.5f)
        }
    }

    @Test
    fun vrCameraRigKeepsHorizonLevelAndFramesDragonHeadCloseup() {
        val track = DragonTrack.parse(buildSyntheticTrack())
        val pose = track.sample(0.5f)
        val anchors = sampleAnchors()
        val rig = VrCameraRig()
        rig.setHmdAnchor(Vec3(0f, 1.5f, 0f))

        for (vp in VrViewpoint.entries) {
            rig.selectViewpoint(vp, snap = true)
            val st = rig.update(4.0f, 0.016f, pose, pose, anchors)
            assertTrue(st.worldPos.isFinite())
            assertTrue(st.worldQuat.isFinite())
            // Horizon-level guarantee: yaw-only quaternion has x == 0 and z == 0
            assertEquals("No pitch tilt in $vp", 0f, st.worldQuat.x, 1e-5f)
            assertEquals("No roll tilt in $vp", 0f, st.worldQuat.z, 1e-5f)
            assertEquals("Sky stays anchored to HMD", Vec3(0f, 1.5f, 0f), st.skyPos)
        }

        // Closeup puts viewer ~14m at heroic 3/4 angle from dragon head and maps head directly in front (-Z) of HMD
        rig.selectViewpoint(VrViewpoint.DRAGON_CLOSEUP, snap = true)
        val close = rig.update(4.0f, 0.016f, pose, pose, anchors)
        val dist = close.viewerWorldPos.distanceTo(pose.headPos)
        assertTrue("Closeup distance should be 11..18m, was $dist", dist in 11.0f..18.0f)
        val headInVr = close.worldQuat.rotate(pose.headPos) + close.worldPos
        assertTrue("Head should be directly ahead (-Z) in VR, z=${headInVr.z}", headInVr.z < -10.0f)
        assertTrue("Head should be near horizontal center, x=${headInVr.x}", abs(headInVr.x) < 3.5f)

        // 6DoF user input moves viewer and recenter resets it cleanly
        rig.applyUserInput(strafe = 1f, forward = 1f, vertical = 0.5f, turnYaw = 0.2f, dt = 0.05f)
        val moved = rig.update(4.0f, 0.016f, pose, pose, anchors)
        assertFalse(moved.viewerWorldPos == close.viewerWorldPos)
        rig.recenter()
        val recentered = rig.update(4.0f, 0.016f, pose, pose, anchors)
        assertEquals(close.viewerWorldPos.x, recentered.viewerWorldPos.x, 0.2f)
    }

    @Test
    fun bakedRealCanmAndRailsLoadIfPresentInAssets() {
        val assetsMeshes = File("src/main/assets/meshes")
        val redFile = File(assetsMeshes, "dragon_anim_red.canm")
        val whiteFile = File(assetsMeshes, "dragon_anim_white.canm")
        val railsFile = File(assetsMeshes, "dragon_rails.json")
        if (!redFile.exists()) return // Skipped only on M2 worktree before M1 merge

        val red = DragonTrack.parse(redFile.readBytes())
        val white = DragonTrack.parse(whiteFile.readBytes())
        val anchors = FilmAnchors.parseJson(railsFile.readText())
        assertEquals(1351, red.nFrames)
        assertEquals(48, red.nKnots)
        assertEquals(172f, red.bodyLen, 0.5f)
        assertEquals(150f, white.bodyLen, 0.5f)

        // Red is visible at t=4s, White is hidden at t=4s and visible at t=38s
        assertTrue(red.sample(4.0f).isVisible)
        assertFalse(white.sample(4.0f).isVisible)
        assertTrue(white.sample(38.0f).isVisible)
        assertTrue(anchors.rift.y > 100f)

        // Verify spine validity across 10 key timestamps throughout the 90s film
        val nSegs = 120
        val c = FloatArray((nSegs + 1) * 3)
        val tArr = FloatArray((nSegs + 1) * 3)
        val nArr = FloatArray((nSegs + 1) * 3)
        val bArr = FloatArray((nSegs + 1) * 3)
        val rArr = FloatArray(nSegs + 1)
        for (sec in listOf(0f, 4f, 15f, 21.5f, 24.5f, 32f, 39.5f, 51.5f, 65f, 75f)) {
            val rp = red.sample(sec)
            rp.evaluateSpine(nSegs, c, tArr, nArr, bArr, rArr)
            for (v in c) assertTrue("Finite spine coord at t=$sec", v.isFinite())
        }
    }
}
