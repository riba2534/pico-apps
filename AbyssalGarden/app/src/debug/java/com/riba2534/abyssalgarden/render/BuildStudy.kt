package com.riba2534.abyssalgarden.render

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.riba2534.abyssalgarden.garden.Vec3
import kotlin.math.abs

internal fun createFrameStudy(entryEye: Vec3): FrameStudy = DebugStudy(entryEye)

// Classify both representations using the full animated bounds at the fixed VP1 centre.
// Mixed cells and viewer-relative particles stay visible throughout the range experiment.
internal fun distantCell(eye: Vec3, part: AbymPayload): Boolean {
    val x = (abs(part.centerX - eye.x) - part.halfX).coerceAtLeast(0f)
    val y = (abs(part.centerY - eye.y) - part.halfY).coerceAtLeast(0f)
    val z = (abs(part.centerZ - eye.z) - part.halfZ).coerceAtLeast(0f)
    return x*x + y*y + z*z > 18f * 18f
}

internal fun viewStable(eye: Vec3, entry: Vec3, forward: Vec3, initial: Vec3) =
    (eye - entry).lengthSq() <= .01f && (forward dot initial) >= .99863f // 10 cm, 3 degrees

/** Every exclusion is relative to the full, unmodified HIGH view. */
internal enum class TrialPass {
    CONTROL, NO_RAYS, NO_KELP, NO_BED, NO_WATER, NO_FX, OPEN_WATER, RESTORED,
    FAR_KELP, FULL_A, FAR_FX, FULL_B, FAR_BOTH;

    fun excludes(name: String, far: Boolean = false): Boolean = when (this) {
        CONTROL, RESTORED, FULL_A, FULL_B -> false
        FAR_KELP -> far && NO_KELP.excludes(name)
        FAR_FX -> far && name in CELL_FX
        FAR_BOTH -> FAR_KELP.excludes(name, far) || FAR_FX.excludes(name, far)
        NO_RAYS -> name == "god_rays.bin"
        NO_KELP -> name == "kelp_core.bin" || name == "kelp_extra.bin"
        NO_BED -> name.startsWith("terrain_")
        NO_WATER -> name == "water_surface.bin"
        NO_FX -> name in FX
        OPEN_WATER -> name != "abyssal_sky.bin" && name != "water_surface.bin"
    }

    companion object {
        val costPasses = listOf(CONTROL, NO_RAYS, NO_KELP, NO_BED, NO_WATER, NO_FX, OPEN_WATER, RESTORED)
        val rangePasses = listOf(CONTROL, FAR_KELP, FULL_A, FAR_FX, FULL_B, FAR_BOTH, RESTORED)
        private val CELL_FX = setOf("god_rays.bin", "glints.bin", "jellyfish.bin", "jellyfish_bg.bin")
        private val FX = setOf("god_rays.bin", "vent_plumes.bin", "bubbles.bin", "glints.bin",
            "tyndall_dust.bin", "near_plankton.bin", "marine_snow.bin", "jellyfish.bin", "jellyfish_bg.bin")
    }
}

/** Always remember the live visibility request, including delayed uploads. */
internal class DisplayGate(private val set: (Boolean) -> Unit) : CellDisplay {
    var desired = true
    var blocked = false
        private set

    override fun show(visible: Boolean) {
        desired = visible
        set(visible && !blocked)
    }

    fun mask(hide: Boolean) {
        if (blocked == hide) return
        blocked = hide
        set(desired && !blocked)
    }
}

private class DebugStudy(private val entryEye: Vec3) : FrameStudy {
    private var passes = TrialPass.costPasses
    private var initial = Vec3.FORWARD
    private data class Layer(val asset: String, val entity: Entity, val gate: DisplayGate, val cell: Boolean, val far: Boolean)
    private val layers = mutableListOf<Layer>()
    private var phase: TrialPass? = null
    private var since = 0L
    private var first = 0L
    private var ticks = 0
    private var cost = 0L
    private var peak = 0L
    override val running get() = phase != null

    override fun distant(part: AbymPayload) = distantCell(entryEye, part)

    override fun track(asset: String, entity: Entity, cell: Boolean, far: Boolean): CellDisplay {
        val gate = DisplayGate { if (entity.valid && entity.selfEnabled != it) entity.enabled = it }
        gate.desired = entity.selfEnabled
        layers += Layer(asset, entity, gate, cell, far)
        gate.mask(phase?.excludes(asset, far) == true)
        return gate
    }

    private fun select(next: TrialPass?) {
        for ((name, entity, gate, cell, far) in layers) {
            if (!cell && !gate.blocked && entity.valid) gate.desired = entity.selfEnabled
            gate.mask(next?.excludes(name, far) == true)
        }
        phase = next
        since = SystemClock.elapsedRealtimeNanos()
        first = 0L
        ticks = 0
        cost = 0L
        peak = 0L
        Log.i("AbyssalGarden", "Study phase=${next?.name ?: "DONE"} masked=${layers.count { it.gate.blocked && it.gate.desired }}")
    }

    override fun begin(rangeOnly: Boolean, forward: Vec3) {
        if (running) return
        passes = if (rangeOnly) TrialPass.rangePasses else TrialPass.costPasses
        initial = forward
        select(passes.first())
    }

    override fun cancel() {
        if (!running) return
        Log.i("AbyssalGarden", "Study cancelled")
        select(null)
    }

    override fun finishTick(startNs: Long, eye: Vec3, forward: Vec3) {
        val current = phase ?: return
        if (passes === TrialPass.rangePasses && !viewStable(eye, entryEye, forward, initial)) {
            cancel()
            return
        }
        // Allow the renderer to settle for 1 s. Use 3 s of consecutive
        // callback intervals, not clamped simulation delta or frame counts.
        if (startNs - since < 1_000_000_000L) return
        if (first == 0L) {
            first = startNs
            return
        }
        val elapsed = startNs - first
        val work = SystemClock.elapsedRealtimeNanos() - startNs
        ticks++
        cost += work
        peak = maxOf(peak, work)
        if (elapsed >= 3_000_000_000L) {
            Log.i("AbyssalGarden", "Study result=${current.name} intervals=$ticks startNs=$first endNs=$startNs workNs=$cost peakNs=$peak")
            select(passes.getOrNull(passes.indexOf(current) + 1))
        }
    }
}
