package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.BuildConfig
import com.riba2534.oilpaint3d.oil.AutumnTerrain
import com.riba2534.oilpaint3d.oil.MoveInput
import com.riba2534.oilpaint3d.oil.SceneId
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.clamp01
import com.riba2534.oilpaint3d.oil.sanitizeFinite

/**
 * Pure-Kotlin per-frame orchestrator combining thumbstick/turn conditioning, button gestures,
 * dual-layer HUD ray-hover protection, spatial impasto air-painting, Aurora/Autumn world magic,
 * tactile haptic throttling, audio cue dispatch, and structured input diagnostics.
 */
class InteractionCoordinator(
    val brushBuffer: SpatialBrushRingBuffer = SpatialBrushRingBuffer(),
    val magicSim: SceneMagicSimulation = SceneMagicSimulation(),
    val panelGuard: PanelRayGuard = PanelRayGuard(),
    val landmarks: LandmarkNavigator = LandmarkNavigator(),
    private val telemetry: DiagnosticTelemetry? = null,
) {
    private val stickProcessor = StickAndTurnProcessor()
    private val buttonMachine = ButtonGestureStateMachine()
    private val feedback = HapticAndAudioQueue()

    data class FrameSpace(val eye: Vec3, val head: Vec3, val yaw: Float)
    var study = FireStudy()
    var canvas: com.riba2534.oilpaint3d.oil.CanvasFrame? = null
    private var needRelease = false
    var turnMode: TurnMode = TurnMode.SNAP_30
    var airBrushEnabled: Boolean = true

    private var prevAnyConnected = false

    fun resetSession() {
        stickProcessor.reset()
        buttonMachine.reset()
        panelGuard.reset()
        feedback.reset()
        brushBuffer.clear()
        magicSim.resetForSceneSwitch()
        telemetry?.reset()
        prevAnyConnected = false
    }

    fun onPauseOrUnfocus() {
        stickProcessor.reset()
        buttonMachine.reset()
        panelGuard.reset()
        onRecenter()
        magicSim.resetTrackingVelocity()
    }

    fun onSceneChanged() {
        onRecenter()
        stickProcessor.reset()
        buttonMachine.reset()
        brushBuffer.clear()
        magicSim.resetForSceneSwitch()
    }

    fun onRecenter() {
        needRelease = true
        study.interrupt()
        brushBuffer.endStroke()
        magicSim.resetTrackingVelocity()
    }

    fun nextFootstepHaptic(indoors: Boolean, aurora: Boolean): HapticCommand =
        feedback.nextFootstepHaptic(indoors, aurora)

    fun update(
        dtRaw: Float,
        scene: SceneId,
        eyePos: Vec3,
        anchor: Vec3,
        anchorYaw: Float,
        cameraYaw: Float,
        stepBackDistance: Float,
        isFirstPerson: Boolean,
        panelPose: StagePanelPose,
        snapshot: DualControllerSnapshot,
        water: AutumnTerrain? = null,
        move: ((MoveInput, Float) -> FrameSpace)? = null,
    ): InteractionFrameResult {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        feedback.beginFrame(dt)

        // Detect wake / reconnect after disconnect and reset velocity/gesture state cleanly
        val anyConn = snapshot.anyConnected
        if (anyConn && !prevAnyConnected) {
            magicSim.resetTrackingVelocity()
            stickProcessor.reset()
        } else if (!anyConn && prevAnyConnected) {
            stickProcessor.reset()
            buttonMachine.reset()
            brushBuffer.endStroke()
        }
        prevAnyConnected = anyConn

        // Guard against stale action snapshots when controllers went to sleep / disconnected
        val actionsFresh = snapshot.hasActionSignal && snapshot.actionAgeSec <= .40f
        val leftAct = if (actionsFresh && snapshot.leftConnected) snapshot.leftAction else HandActionSnapshot()
        val rightAct = if (actionsFresh && snapshot.rightConnected) snapshot.rightAction else HandActionSnapshot()
        if (!actionsFresh || !snapshot.rightConnected) needRelease = true
        else if (rightAct.triggerValue < .12f) needRelease = false

        val guard = panelGuard.evaluate(
            dtRaw = dt,
            panelPose = panelPose,
            leftPose = snapshot.leftPose,
            rightPose = snapshot.rightPose,
            leftTrigger = leftAct.triggerValue,
            rightTrigger = rightAct.triggerValue,
        )

        val stickOut = stickProcessor.process(
            dtRaw = dt,
            leftX = leftAct.stickX,
            leftY = leftAct.stickY,
            rightX = rightAct.stickX,
            rightY = rightAct.stickY,
            turnMode = turnMode,
        )
        if (stickOut.snapFired) {
            feedback.emitDiscreteHaptic(HandSide.RIGHT, level = 54, frequency = 220, durationMs = 20)
            feedback.emitAudio("ui_click", volume = 0.28f, rate = 1.12f, minCooldownSec = 0.08f)
        }

        val btnEvents = buttonMachine.update(
            dtRaw = dt,
            left = leftAct,
            right = rightAct,
            leftTriggerGuardedOnHud = guard.leftGuarded,
        )

        var toast: String? = null
        if (btnEvents.bLongPreCue) {
            feedback.emitDiscreteHaptic(HandSide.RIGHT, level = 36, frequency = 145, durationMs = 18)
            toast = "长按 B 切换画卷…"
        }
        if (btnEvents.switchScene) {
            feedback.emitBothHandsHaptic(level = 128, frequency = 185, durationMs = 62)
        }
        if (btnEvents.toggleStepBack) {
            feedback.emitDiscreteHaptic(HandSide.RIGHT, level = 62, frequency = 195, durationMs = 28)
            feedback.emitAudio("step_back_whoosh", volume = 0.55f, rate = 1.0f, minCooldownSec = 0.15f)
        }
        if (btnEvents.cycleLandmark) {
            feedback.emitDiscreteHaptic(HandSide.LEFT, level = 66, frequency = 190, durationMs = 30)
            feedback.emitAudio("scene_chime", volume = 0.42f, rate = 1.18f, minCooldownSec = 0.15f)
        }
        if (btnEvents.togglePanel) {
            feedback.emitDiscreteHaptic(HandSide.LEFT, level = 48, frequency = 210, durationMs = 22)
        }
        if (btnEvents.resetPosition) {
            feedback.emitBothHandsHaptic(level = 70, frequency = 160, durationMs = 35)
        }
        if (btnEvents.dissolveStrokes) {
            if (brushBuffer.activeCount > 0) {
                brushBuffer.fastDissolve()
                feedback.emitDiscreteHaptic(HandSide.LEFT, level = 58, frequency = 240, durationMs = 32)
                feedback.emitAudio("brush_stroke", volume = 0.45f, rate = 1.25f, minCooldownSec = 0.15f)
                toast = "已轻拂消融空中油画笔触"
            }
        }

        // Sprint strictly via Left/Right Grip (decoupled from triggers so triggers own painting/magic/UI clicks!)
        val leftGrip = clamp(sanitizeFinite(leftAct.gripValue), 0f, 1f)
        val rightGrip = clamp(sanitizeFinite(rightAct.gripValue), 0f, 1f)
        val sprint = leftAct.gripPressed || rightAct.gripPressed ||
            leftGrip >= GRIP_SPRINT_THRESHOLD || rightGrip >= GRIP_SPRINT_THRESHOLD

        val moveInput = MoveInput(
            moveX = stickOut.moveX,
            moveY = stickOut.moveY,
            turnX = stickOut.smoothTurnX,
            stepBackDelta = stickOut.stepBackDelta,
            sprint = sprint,
            jumpPressed = btnEvents.jumpPressed,
        )

        val space = move?.invoke(moveInput, stickOut.snapTurnRad) ?: FrameSpace(eyePos, anchor, cameraYaw)
        val valid = actionsFresh && snapshot.rightConnected && !guard.rightGuarded && !needRelease
        val frame = canvas
        val studioHand = if (frame != null && study.active) {
            val rot = com.riba2534.oilpaint3d.oil.Quat.fromYaw(space.yaw - anchorYaw)
            val origin = space.eye + rot.rotate(snapshot.rightPose.position - space.head)
            val dir = rot.rotate(snapshot.rightPose.rotation.rotate(Vec3.FORWARD)).normalized()
            val rev = study.savedRevision
            val owns = study.input(scene, frame, origin, dir, rightAct.triggerValue, valid, water)
            if (study.savedRevision != rev) {
                feedback.emitDiscreteHaptic(HandSide.RIGHT, 88, 190, 42)
            } else if (study.wet.isNotEmpty()) {
                feedback.emitContinuousHaptic(HandSide.RIGHT, 42, 165, 18, .06f)
            }
            owns
        } else false
        val blockRight = guard.rightGuarded || studioHand || needRelease
        // Advance world-magic simulation (Aurora curtain ripples / lantern / snow swirl, Autumn breeze vortex)
        val magicFb = magicSim.step(
            dtRaw = dt,
            scene = scene,
            eyePos = space.eye,
            anchor = space.head,
            anchorYaw = anchorYaw,
            cameraYaw = space.yaw,
            isFirstPerson = isFirstPerson,
            leftPose = snapshot.leftPose,
            rightPose = snapshot.rightPose,
            leftTrigger = leftAct.triggerValue,
            rightTrigger = rightAct.triggerValue,
            leftGuarded = guard.leftGuarded,
            rightGuarded = blockRight,
        )

        if (magicFb.auroraRippleFired) {
            val pitch = clamp(0.92f + magicFb.auroraAimY * 0.22f, 0.86f, 1.18f)
            feedback.emitDiscreteHaptic(HandSide.RIGHT, level = 76, frequency = 260, durationMs = 52)
            feedback.emitAudio("aurora_shimmer", volume = 0.56f, rate = pitch, minCooldownSec = 0.45f)
        } else if (magicFb.continuousAuroraLantern) {
            feedback.emitContinuousHaptic(HandSide.RIGHT, level = 32, frequency = 98, durationMs = 24, minIntervalSec = 0.18f)
        }

        if (magicFb.autumnBurstFired) {
            val pitch = clamp(0.92f + magicFb.autumnSweepSpeed * 0.08f, 0.88f, 1.16f)
            feedback.emitDiscreteHaptic(HandSide.RIGHT, level = 68, frequency = 185, durationMs = 48)
            feedback.emitAudio("autumn_breeze", volume = 0.58f, rate = pitch, minCooldownSec = 0.42f)
        } else if (magicFb.continuousAutumnBreeze) {
            val amp = (30 + (clamp01(magicFb.autumnSweepSpeed / 2.2f) * 28f).toInt()).coerceIn(28, 60)
            feedback.emitContinuousHaptic(HandSide.RIGHT, level = amp, frequency = 165, durationMs = 28, minIntervalSec = 0.068f)
        }

        // Spatial impasto air-painting ribbon on Right Trigger (when not hovering/clicking HUD)
        val rightTrigEff = if (blockRight) 0f else clamp(sanitizeFinite(rightAct.triggerValue), 0f, 1f)
        val leftTrigEff = if (guard.leftGuarded) 0f else clamp(sanitizeFinite(leftAct.triggerValue), 0f, 1f)
        val paintingNow = airBrushEnabled &&
            snapshot.rightConnected &&
            rightTrigEff >= SpatialBrushRingBuffer.EMIT_TRIGGER_MIN

        if (paintingNow) {
            val emitted = brushBuffer.tryEmit(
                scene = scene,
                tipPos = magicSim.rightTipWorld,
                handRotWorld = magicSim.rightRotWorld,
                handVelWorld = magicSim.rightVelWorld,
                eyePos = space.eye,
                triggerValue = rightTrigEff,
            )
            if (emitted) {
                val spd = magicSim.rightVelWorld.length()
                val hapticLevel = (36 + clamp01(spd / 2.0f) * 30f).toInt()
                feedback.emitContinuousHaptic(HandSide.RIGHT, level = hapticLevel, frequency = 155, durationMs = 22, minIntervalSec = 0.065f)
                feedback.emitAudio("brush_stroke", volume = 0.30f, rate = clamp(0.90f + spd * 0.12f, 0.85f, 1.25f), minCooldownSec = 0.14f)
            }
        } else {
            brushBuffer.endStroke()
        }
        brushBuffer.step(dt)

        val wandMode = when {
            guard.rightHoveringHud || guard.leftHoveringHud -> WandVisualMode.HUD_HOVER
            paintingNow -> if (scene == SceneId.AURORA) WandVisualMode.AURORA_PAINT else WandVisualMode.AUTUMN_PAINT
            leftTrigEff >= SceneMagicSimulation.MAGIC_TRIGGER_THRESHOLD ||
                rightTrigEff >= SceneMagicSimulation.MAGIC_TRIGGER_THRESHOLD -> {
                if (scene == SceneId.AURORA) WandVisualMode.AURORA_LANTERN else WandVisualMode.AUTUMN_BREEZE
            }
            else -> WandVisualMode.IDLE
        }

        if (BuildConfig.DEBUG) telemetry?.record(
            dtRaw = dt,
            scene = scene,
            turnMode = turnMode,
            snapshot = snapshot,
            stepBackMeters = stepBackDistance,
            wandMode = wandMode,
            activeStrokes = brushBuffer.activeCount,
            hudGuarded = guard.rightGuarded || guard.leftGuarded,
        )

        return InteractionFrameResult(
            moveInput = moveInput,
            snapTurnRad = stickOut.snapTurnRad,
            toggleStepBack = btnEvents.toggleStepBack,
            switchScene = btnEvents.switchScene,
            cycleLandmark = btnEvents.cycleLandmark,
            togglePanel = btnEvents.togglePanel,
            resetPosition = btnEvents.resetPosition,
            wandMode = wandMode,
            lanternBoost = magicSim.lanternBoost,
            activeBrushStrokes = brushBuffer.activeCount,
            hudGuardedRight = guard.rightGuarded,
            hudGuardedLeft = guard.leftGuarded,
            leftConnected = snapshot.leftConnected,
            rightConnected = snapshot.rightConnected,
            toast = toast,
            haptics = feedback.snapshotHaptics(),
            audioCues = feedback.snapshotAudio(),
        )
    }

    companion object {
        const val GRIP_SPRINT_THRESHOLD = 0.55f
        const val STALE_DISCONNECTED_ACTION_SEC = 1.5f
    }
}
