package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.MoveInput
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Vec3

enum class HandSide {
    LEFT,
    RIGHT,
}

enum class TurnMode(val labelZh: String) {
    SNAP_30("30° 舒适瞬转"),
    SMOOTH("平滑转向"),
}

enum class WandVisualMode(val badgeZh: String) {
    IDLE("画笔待命"),
    AURORA_PAINT("✦ 极光星绘"),
    AURORA_LANTERN("✧ 提灯暖光"),
    AUTUMN_PAINT("✦ 秋风厚涂"),
    AUTUMN_BREEZE("✧ 落叶微风"),
    HUD_HOVER("⏸ 面板交互"),
}

/**
 * Pure-Kotlin snapshot of one hand's button/analog state plus fast rising edges
 * latched on the SDK data-source callback thread so quick taps between frames are never dropped.
 */
data class HandActionSnapshot(
    val stickX: Float = 0f,
    val stickY: Float = 0f,
    val triggerValue: Float = 0f,
    val triggerPressed: Boolean = false,
    val gripValue: Float = 0f,
    val gripPressed: Boolean = false,
    val aPressed: Boolean = false,
    val bPressed: Boolean = false,
    val xPressed: Boolean = false,
    val yPressed: Boolean = false,
    val stickPressed: Boolean = false,
    // Pre-latched rising edges drained once per ECS frame (also handled via prev-state diff)
    val aEdge: Boolean = false,
    val bEdge: Boolean = false,
    val bReleasedEdge: Boolean = false,
    val xEdge: Boolean = false,
    val yEdge: Boolean = false,
    val stickClickEdge: Boolean = false,
    val triggerEdge: Boolean = false,
)

data class HandPoseSnapshot(
    val connected: Boolean = false,
    val position: Vec3 = Vec3.ZERO,
    val rotation: Quat = Quat.IDENTITY,
)

data class DualControllerSnapshot(
    val leftAction: HandActionSnapshot = HandActionSnapshot(),
    val rightAction: HandActionSnapshot = HandActionSnapshot(),
    val leftPose: HandPoseSnapshot = HandPoseSnapshot(),
    val rightPose: HandPoseSnapshot = HandPoseSnapshot(),
    val hasActionSignal: Boolean = false,
    val actionAgeSec: Float = Float.POSITIVE_INFINITY,
    val providerState: String = "CREATED",
    val supportState: String = "NONE",
) {
    val leftConnected: Boolean get() = leftPose.connected
    val rightConnected: Boolean get() = rightPose.connected
    val anyConnected: Boolean get() = leftConnected || rightConnected
}

/** Oriented 2D HUD panel quad in Stage space (meters) used for geometric ray-hover guarding. */
data class StagePanelPose(
    val visible: Boolean = false,
    val center: Vec3 = Vec3.ZERO,
    val rotation: Quat = Quat.IDENTITY,
    val halfWidth: Float = 0.42f,
    val halfHeight: Float = 0.29f,
)

data class HapticCommand(
    val hand: HandSide,
    val level: Int,
    val frequency: Int,
    val durationMs: Int,
    val discrete: Boolean = true,
)

data class AudioCue(
    val clip: String,
    val volume: Float = 0.7f,
    val rate: Float = 1f,
)

/** Up to 3 concurrent traveling aurora curtain energy waves injected into AuroraSceneBuilder. */
data class AuroraRippleWave(
    var active: Boolean = false,
    var uCenter: Float = 0f,
    var radius: Float = 0f,
    var speed: Float = 0.56f,
    var strength: Float = 0f,
    var age: Float = 0f,
    var maxAge: Float = 2.8f,
)

class AuroraRippleState(
    val waves: Array<AuroraRippleWave> = Array(3) { AuroraRippleWave() },
    var glowPulse: Float = 0f,
) {
    val hasActiveWave: Boolean get() = waves.any { it.active } || glowPulse > 0.01f
}

data class AuroraSnowImpulse(
    val swirlCenter: Vec3 = Vec3.ZERO,
    val swirlStrength: Float = 0f,
    val lampPos: Vec3 = Vec3.ZERO,
    val lampBoost: Float = 0f,
)

data class AutumnVortexState(
    val active: Boolean = false,
    val center: Vec3 = Vec3.ZERO,
    val sweepDir: Vec3 = Vec3.FORWARD,
    val strength: Float = 0f,
    val spinPhase: Float = 0f,
)

/** Complete per-frame decision output emitted by [InteractionCoordinator]. */
data class InteractionFrameResult(
    val moveInput: MoveInput = MoveInput(),
    val snapTurnRad: Float = 0f,
    val toggleStepBack: Boolean = false,
    val switchScene: Boolean = false,
    val cycleLandmark: Boolean = false,
    val togglePanel: Boolean = false,
    val resetPosition: Boolean = false,
    val wandMode: WandVisualMode = WandVisualMode.IDLE,
    val lanternBoost: Float = 0f,
    val activeBrushStrokes: Int = 0,
    val hudGuardedRight: Boolean = false,
    val hudGuardedLeft: Boolean = false,
    val leftConnected: Boolean = false,
    val rightConnected: Boolean = false,
    val toast: String? = null,
    val haptics: List<HapticCommand> = emptyList(),
    val audioCues: List<AudioCue> = emptyList(),
)
