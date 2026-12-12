package com.riba2534.crimsonloong

import android.util.Log
import com.riba2534.crimsonloong.core.ProcessedControllerFrame
import com.riba2534.crimsonloong.core.StagePose
import com.riba2534.crimsonloong.core.WorldStageTransform
import java.util.Base64
import kotlin.math.abs

/**
 * Installed only in the isolated debug build. No timer thread or persistent flag.
 * One 16 s pass leaves 1.5 s on either side of the measured [57, 70) interval.
 * Entering each pass changes at most one factor. The final pass restores both.
 */
internal class ChargeReplay(private val emit: (String) -> Unit) {
    companion object {
        const val FIRE = 1
        const val FROST = 2
        const val RED = 4
        const val WHITE = 8
        const val START = 55.5f
        private const val STOP = 71.5f
        private val masks = intArrayOf(0, FIRE or FROST, 15, RED or WHITE, 0)

        @Volatile private var armed = false
        var current: ChargeReplay? = null
            private set

        fun arm(option: String?) {
            armed = option == "v1"
        }

        fun onChapter(faceoff: Boolean) {
            if (current != null) cancel()
            if (armed && faceoff) current = ChargeReplay { Log.i("CrimsonReplay", it) }
            armed = false
        }

        fun cancel() {
            current?.abort()
            current = null
            armed = false
        }

        fun idle(input: ProcessedControllerFrame): Boolean = with(input) {
            !togglePlay && !nextChapter && !cycleViewpoint && !togglePanel && !recenter &&
                moveForward == 0f && moveVertical == 0f && moveStrafe == 0f && boostFactor == 0f &&
                snapTurnDeltaRad == 0f && smoothTurnInput == 0f && !thunderFired && !pearlHeld &&
                roarChargeLevel == 0f && roarFiredPower == 0f
        }
    }

    private val samples = ByteArray(2048)
    private var count = 0
    private var pass = -1
    private var needed = 0
    private var checked = 0
    private var visible = 0
    private var reference: WorldStageTransform? = null
    private var headset: StagePose? = null
    val active get() = pass in masks.indices
    val finished get() = pass >= masks.size
    val suppressed get() = if (active) masks[pass] else 0

    fun abort() {
        if (!finished) emit("abort id=$pass")
        pass = masks.size
    }

    /** Called after advancing the real film clock but before sampling either dragon. */
    fun step(t: Float, ns: Long, clean: Boolean): Boolean {
        if (finished) return false
        if (!clean || !t.isFinite()) {
            abort()
            return false
        }
        if (t < (if (active) STOP else START)) return false
        if (active) {
            val payload = Base64.getEncoder().encodeToString(samples.copyOf(count))
            emit("end id=$pass ns=$ns t=$t n=$count states=$payload")
        }
        pass++
        if (finished) return false
        count = 0
        emit("begin id=$pass off=$suppressed ns=$ns")
        return true
    }

    /** High nibble records natural requests, low nibble records ECS entity readback. */
    fun record(bit: Int, requested: Boolean, actual: Boolean) {
        if (!active) return
        if (checked and bit != 0 || actual != (requested && suppressed and bit == 0)) {
            abort()
            return
        }
        checked = checked or bit
        if (requested) needed = needed or bit
        if (actual) visible = visible or bit
    }

    fun finishFrame(stage: WorldStageTransform, hmd: StagePose?) {
        if (!active) return
        if (reference == null) {
            reference = stage
            headset = hmd
        }
        val original = requireNotNull(reference)
        val first = headset?.rotation
        val next = hmd?.rotation
        // Compare poses already read for gameplay. Never emit coordinates.
        val rotationStable = if (first == null || next == null) first == next else
            abs(first.x * next.x + first.y * next.y + first.z * next.z + first.w * next.w) >= 0.999657f
        if (count >= samples.size || checked != 15 || !rotationStable ||
            original.viewerWorldPos.distanceSqTo(stage.viewerWorldPos) > 0.0064f ||
            original.viewerWorldForward.dot(stage.viewerWorldForward) < 0.99863f
        ) {
            abort()
            return
        }
        samples[count++] = ((needed shl 4) or visible).toByte()
        needed = 0
        visible = 0
        checked = 0
    }
}
