package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.BuildConfig
import com.riba2534.oilpaint3d.oil.SceneId
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.sanitizeFinite
import java.util.Locale

/**
 * Rate-limited structured diagnostic logger (`OilPaintInput`) for instant post-connect hardware verification.
 * Emits immediately on connection/mode/provider state transitions, and periodically every [intervalSec] seconds.
 */
class DiagnosticTelemetry(
    private val intervalSec: Float = DEFAULT_INTERVAL_SEC,
    private val sink: (tag: String, message: String) -> Unit,
) {
    private var timer = 0f
    private var lastConnKey = ""

    fun reset() {
        timer = 0f
        lastConnKey = ""
    }

    fun record(
        dtRaw: Float,
        scene: SceneId,
        turnMode: TurnMode,
        snapshot: DualControllerSnapshot,
        stepBackMeters: Float,
        wandMode: WandVisualMode,
        activeStrokes: Int,
        hudGuarded: Boolean,
    ) {
        // Compile the formatter out of Release even if a caller supplies a sink.
        if (!BuildConfig.DEBUG) return
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        timer += dt
        val connKey = "${snapshot.leftConnected}:${snapshot.rightConnected}:${snapshot.providerState}:${snapshot.supportState}:$turnMode"
        val stateChanged = lastConnKey.isNotEmpty() && connKey != lastConnKey
        val firstSample = lastConnKey.isEmpty()

        if (!firstSample && !stateChanged && timer < intervalSec) return
        lastConnKey = connKey
        timer = 0f

        val l = snapshot.leftAction
        val r = snapshot.rightAction
        val ageStr = if (snapshot.actionAgeSec.isFinite()) String.format(Locale.US, "%.2fs", snapshot.actionAgeSec) else "none"
        val msg = String.format(
            Locale.US,
            "scene=%s L=%s R=%s prov=%s/%s age=%s LStick=(%.2f,%.2f) RStick=(%.2f,%.2f) " +
                "trig=(%.2f,%.2f) grip=(%.2f,%.2f) turn=%s stepBack=%.1fm wand=%s strokes=%d hudGuard=%s",
            scene.name,
            if (snapshot.leftConnected) "conn" else "disc",
            if (snapshot.rightConnected) "conn" else "disc",
            snapshot.providerState,
            snapshot.supportState,
            ageStr,
            sanitizeFinite(l.stickX),
            sanitizeFinite(l.stickY),
            sanitizeFinite(r.stickX),
            sanitizeFinite(r.stickY),
            sanitizeFinite(l.triggerValue),
            sanitizeFinite(r.triggerValue),
            sanitizeFinite(l.gripValue),
            sanitizeFinite(r.gripValue),
            turnMode.name,
            sanitizeFinite(stepBackMeters),
            wandMode.name,
            activeStrokes,
            hudGuarded,
        )
        sink(TAG, msg)
    }

    companion object {
        val TAG get() = if (BuildConfig.DEBUG) "OilPaintInput" else ""
        const val DEFAULT_INTERVAL_SEC = 2.5f
    }
}
