package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.sanitizeFinite
import kotlin.math.abs

/**
 * Dual-layer HUD ray-click vs scene-trigger conflict guard:
 * 1. Layer 1 (Compose PointerEventPass.Initial): tracks live per-hand UI hover/press plus a 0.25s post-click grace timer.
 * 2. Layer 2 (Geometric Ray-vs-Oriented-Panel OBB): tests each controller's 6DoF Stage ray against the active HUD quad
 *    with a +0.08m safety border so ray-clicks NEVER accidentally paint strokes or fire aurora/breeze bursts!
 * 3. Sticky Trigger Latch: if a trigger starts while guarded on HUD, it remains suppressed for scene interactions
 *    until released below 0.12 — preventing stray strokes when dragging off a button.
 */
class PanelRayGuard {
    private var leftComposeHovered = false
    private var rightComposeHovered = false
    private var leftGraceTimer = 0f
    private var rightGraceTimer = 0f
    private var leftTriggerStartedOnHud = false
    private var rightTriggerStartedOnHud = false
    private var prevLeftActive = false
    private var prevRightActive = false

    fun onComposePointerHover(hand: HandSide?, hovered: Boolean) {
        when (hand) {
            HandSide.LEFT -> {
                leftComposeHovered = hovered
                if (!hovered) leftGraceTimer = maxOf(leftGraceTimer, POST_HOVER_GRACE_SEC)
            }
            HandSide.RIGHT -> {
                rightComposeHovered = hovered
                if (!hovered) rightGraceTimer = maxOf(rightGraceTimer, POST_HOVER_GRACE_SEC)
            }
            null -> {
                // Unknown interactor (e.g. gaze/hand pinch or generic panel click): guard both hands briefly
                if (hovered) {
                    leftGraceTimer = maxOf(leftGraceTimer, POST_CLICK_GRACE_SEC)
                    rightGraceTimer = maxOf(rightGraceTimer, POST_CLICK_GRACE_SEC)
                }
            }
        }
    }

    fun onUiButtonClicked() {
        leftGraceTimer = maxOf(leftGraceTimer, POST_CLICK_GRACE_SEC)
        rightGraceTimer = maxOf(rightGraceTimer, POST_CLICK_GRACE_SEC)
    }

    fun reset() {
        leftComposeHovered = false
        rightComposeHovered = false
        leftGraceTimer = 0f
        rightGraceTimer = 0f
        leftTriggerStartedOnHud = false
        rightTriggerStartedOnHud = false
        prevLeftActive = false
        prevRightActive = false
    }

    data class GuardResult(
        val leftGuarded: Boolean,
        val rightGuarded: Boolean,
        val leftHoveringHud: Boolean,
        val rightHoveringHud: Boolean,
    )

    fun evaluate(
        dtRaw: Float,
        panelPose: StagePanelPose,
        leftPose: HandPoseSnapshot,
        rightPose: HandPoseSnapshot,
        leftTrigger: Float,
        rightTrigger: Float,
    ): GuardResult {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        if (leftGraceTimer > 0f) leftGraceTimer = (leftGraceTimer - dt).coerceAtLeast(0f)
        if (rightGraceTimer > 0f) rightGraceTimer = (rightGraceTimer - dt).coerceAtLeast(0f)

        val lTrig = clamp(sanitizeFinite(leftTrigger), 0f, 1f)
        val rTrig = clamp(sanitizeFinite(rightTrigger), 0f, 1f)

        val leftRayHit = panelPose.visible && leftPose.connected && rayHitsPanel(leftPose, panelPose)
        val rightRayHit = panelPose.visible && rightPose.connected && rayHitsPanel(rightPose, panelPose)

        val leftHover = panelPose.visible && (leftComposeHovered || leftRayHit)
        val rightHover = panelPose.visible && (rightComposeHovered || rightRayHit)

        val leftActive = lTrig >= TRIGGER_ENGAGE
        val rightActive = rTrig >= TRIGGER_ENGAGE

        if (leftActive && !prevLeftActive) {
            leftTriggerStartedOnHud = leftHover || leftGraceTimer > 0f
        } else if (lTrig < TRIGGER_RELEASE) {
            leftTriggerStartedOnHud = false
        }

        if (rightActive && !prevRightActive) {
            rightTriggerStartedOnHud = rightHover || rightGraceTimer > 0f
        } else if (rTrig < TRIGGER_RELEASE) {
            rightTriggerStartedOnHud = false
        }

        prevLeftActive = leftActive
        prevRightActive = rightActive

        val leftGuarded = leftHover || leftGraceTimer > 0f || leftTriggerStartedOnHud
        val rightGuarded = rightHover || rightGraceTimer > 0f || rightTriggerStartedOnHud

        return GuardResult(
            leftGuarded = leftGuarded,
            rightGuarded = rightGuarded,
            leftHoveringHud = leftHover,
            rightHoveringHud = rightHover,
        )
    }

    companion object {
        const val PANEL_MARGIN_M = 0.08f
        const val POST_CLICK_GRACE_SEC = 0.25f
        const val POST_HOVER_GRACE_SEC = 0.14f
        private const val TRIGGER_ENGAGE = 0.20f
        private const val TRIGGER_RELEASE = 0.12f
        private const val MAX_RAY_DIST_M = 6.0f

        /** Exact ray-vs-oriented-quad intersection in Stage space. */
        fun rayHitsPanel(pose: HandPoseSnapshot, panel: StagePanelPose, margin: Float = PANEL_MARGIN_M): Boolean {
            if (!panel.visible || !pose.position.isFinite() || !pose.rotation.isFinite() || !panel.center.isFinite()) {
                return false
            }
            val origin = pose.position
            val dir = pose.rotation.normalized().rotate(Vec3.FORWARD).normalized()
            val panelRot = panel.rotation.normalized()
            val normal = panelRot.rotate(Vec3(0f, 0f, 1f)) // Front face normal (+Z local faces viewer)
            val denom = dir.dot(normal)
            if (abs(denom) < 1e-4f) return false

            val t = (panel.center - origin).dot(normal) / denom
            if (t < 0.05f || t > MAX_RAY_DIST_M) return false

            val hit = origin + dir * t
            val local = panelRot.conjugate().rotate(hit - panel.center)
            return abs(local.x) <= panel.halfWidth + margin && abs(local.y) <= panel.halfHeight + margin
        }
    }
}
