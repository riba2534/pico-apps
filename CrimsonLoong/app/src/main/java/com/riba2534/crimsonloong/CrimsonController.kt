package com.riba2534.crimsonloong

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.crimsonloong.audio.ScoreAudio
import com.riba2534.crimsonloong.core.CinemaHapticsEngine
import com.riba2534.crimsonloong.core.ControllerHandSnapshot
import com.riba2534.crimsonloong.core.DragonInteractionOverlay
import com.riba2534.crimsonloong.core.DragonPearlState
import com.riba2534.crimsonloong.core.DualControllerSnapshot
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.FilmTimeline
import com.riba2534.crimsonloong.core.HapticFrameOutput
import com.riba2534.crimsonloong.core.LightningMiracleState
import com.riba2534.crimsonloong.core.PanelBounds
import com.riba2534.crimsonloong.core.PanelRayGuard
import com.riba2534.crimsonloong.core.PlaybackControls
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.RoarMiracleState
import com.riba2534.crimsonloong.core.StagePose
import com.riba2534.crimsonloong.core.StoryChapter
import com.riba2534.crimsonloong.core.TurnMode
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.VrCameraRig
import com.riba2534.crimsonloong.core.VrViewpoint
import com.riba2534.crimsonloong.core.PearlTrial
import com.riba2534.crimsonloong.core.UpdateWindow
import com.riba2534.crimsonloong.core.WorldSpaceMapper
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.render.CrimsonWorldRefs
import com.riba2534.crimsonloong.render.sdk
import com.riba2534.crimsonloong.render.transform
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sqrt

/** Compose-observable UI state refreshed cleanly on main thread (~8Hz + immediate on user action). */
class CrimsonUiState {
    var ready by mutableStateOf(false)
    var loadProgress by mutableFloatStateOf(0f)
    var loadStatus by mutableStateOf("正在唤醒赤龍圣谷…")
    var playing by mutableStateOf(true)
    var muted by mutableStateOf(false)
    var panelVisible by mutableStateOf(true)
    var filmTime by mutableFloatStateOf(StoryChapter.AWAKEN.startTimeSec)
    var playbackSpeed by mutableFloatStateOf(1.0f)
    var viewpoint by mutableStateOf(VrViewpoint.VALLEY_PANORAMA)
    var chapter by mutableStateOf(StoryChapter.AWAKEN)
    var turnMode by mutableStateOf(TurnMode.SNAP_30)
    var hapticsEnabled by mutableStateOf(true)
    var leftControllerConnected by mutableStateOf(false)
    var rightControllerConnected by mutableStateOf(false)
    var pearlActive by mutableStateOf(false)
    var trialActive by mutableStateOf(false)
    var trialText by mutableStateOf("")
    var fps by mutableFloatStateOf(0f)
    var toast by mutableStateOf("")
}

/**
 * Central runtime controller coordinating:
 * - 90-second epic timeline (play/pause/speed/8-chapter jump/synchronized stereo score)
 * - Dual-controller 6DoF comfort flight (real-time HMD gaze-aligned, eye-pivot Snap/Smooth turn)
 * - Three interactive dragon miracles: Analog Roar & Flame Breath, Heavenly Thunder / Frost-Fire Resonance,
 *   and 6DoF Crimson Dragon Pearl with bounded Red Dragon gaze tracking
 * - Dual-channel Cinema Haptics synchronized to 90s story beats & interactive miracles
 * - Dual-layer UI ray guard preventing Trigger clicks on the Spatial Console from firing miracles
 * - Structured rate-limited diagnostics (`CrimsonInput` + `CrimsonMetrics`)
 */
object CrimsonApp {
    private const val TAG_METRICS = "CrimsonMetrics"
    private const val TAG_INPUT = "CrimsonInput"

    val ui = CrimsonUiState()
    val cameraRig = VrCameraRig()

    private val controls = PlaybackControls { SystemClock.elapsedRealtime() }
    private val edgeLatch = controls.edges
    private val inputProcessor = controls.processor
    private val inputFrame = controls.frame
    private val roarMiracle = RoarMiracleState()
    private val lightningMiracle = LightningMiracleState()
    private val pearlMiracle = DragonPearlState()
    private val hapticsEngine = CinemaHapticsEngine()
    private val hapticOut = HapticFrameOutput()
    private val redOverlay = DragonInteractionOverlay()
    private val whiteOverlay = DragonInteractionOverlay()
    private val pendingActions = ConcurrentLinkedQueue<() -> Unit>()

    @Volatile var world: CrimsonWorldRefs? = null
    @Volatile var audio: ScoreAudio? = null
    @Volatile var controllers: ControllerTrackingProvider? = null
    @Volatile var hmd: HMDTrackingProvider? = null
    @Volatile var haptic: ((HandControllerHapticType, HandController) -> Unit)? = null

    @Volatile var loadingPanel: Entity? = null
    @Volatile var controlPanel: Entity? = null
    @Volatile var miniPanel: Entity? = null

    @Volatile var lifecyclePaused = false
    @Volatile var stageFocused = true
    @Volatile private var controlPanelHovering = false
    @Volatile private var miniPanelHovering = false
    @Volatile private var uiClickSuppressUntilMs = 0L

    // Measured physical panel sizes (meters), updated once by LocalPhysicalLengthConverter in HomeStage
    @Volatile private var controlWidthM = 1.48f
    @Volatile private var controlHeightM = 0.64f
    @Volatile private var miniWidthM = 0.30f
    @Volatile private var miniHeightM = 0.10f

    private var filmTimeSec: Float = StoryChapter.AWAKEN.startTimeSec
    private var wallTimeSec: Float = 0f
    private var playing: Boolean = true
    private var playbackSpeed: Float = 1.0f
    private var muted: Boolean = false
    private var panelVisible: Boolean = true

    private var anchor = Vec3(0f, 1.5f, 0f)
    private var anchorYaw = 0f
    private var anchorPitchSin = 0f
    private var anchored = false
    private var anchoredAfterReady = false
    private var anchorWait = 0f
    private var panelsDirty = true
    private var loadingShown: Boolean? = null
    private var controlShown: Boolean? = null
    private var miniShown: Boolean? = null
    private var controlPanelBounds = PanelBounds()
    private var miniPanelBounds = PanelBounds()

    private var leftConnected = false
    private var rightConnected = false
    private var lastSupportState: DataProvider.SupportState? = null
    private var lastProviderState: DataProvider.State? = null
    private var inputLogTimer = 0f

    private var uiTimer = 0f
    private var toastTimer = 0f
    private val updates = UpdateWindow()
    private val trial = PearlTrial()
    private var freeSpeed = 1f
    private var freeView = VrViewpoint.VALLEY_PANORAMA
    private var collapseTrialPanel = false
    private var uiRoar = false
    private var uiThunder = false
    private var skipAdvance = false
    @Volatile private var suspended = false
    @Volatile private var pulseEpoch = 0
    private var firstFrameLogged = false

    private val mainHandler = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------------ Background Controller Callback

    /** Snapshot and button transitions are published together. */
    fun onControllerAction(action: ControllerActionData) {
        if (lifecyclePaused || !stageFocused || suspended) return
        val nowMs = SystemClock.elapsedRealtime()
        val l = action.left
        val r = action.right
        val snap = DualControllerSnapshot(
            left = ControllerHandSnapshot(
                stickX = l.thumbstickValue.x,
                stickY = l.thumbstickValue.y,
                triggerValue = l.triggerValue,
                triggerPressed = l.triggerPressed,
                gripValue = l.gripValue,
                gripPressed = l.gripPressed,
                primaryPressed = l.xButtonPressed,
                secondaryPressed = l.yButtonPressed,
                stickPressed = l.thumbstickPressed,
            ),
            right = ControllerHandSnapshot(
                stickX = r.thumbstickValue.x,
                stickY = r.thumbstickValue.y,
                triggerValue = r.triggerValue,
                triggerPressed = r.triggerPressed,
                gripValue = r.gripValue,
                gripPressed = r.gripPressed,
                primaryPressed = r.aButtonPressed,
                secondaryPressed = r.bButtonPressed,
                stickPressed = r.thumbstickPressed,
            ),
            timestampMs = nowMs,
        )
        edgeLatch.onSnapshot(snap)
    }

    fun onUiPanelHover(isControlPanel: Boolean, hovering: Boolean) {
        if (isControlPanel) controlPanelHovering = hovering else miniPanelHovering = hovering
    }

    fun updatePanelPhysicalSize(isControlPanel: Boolean, widthMeters: Float, heightMeters: Float) {
        if (!widthMeters.isFinite() || !heightMeters.isFinite() || widthMeters <= 0.05f || heightMeters <= 0.03f) return
        if (isControlPanel) {
            controlWidthM = widthMeters
            controlHeightM = heightMeters
        } else {
            miniWidthM = widthMeters
            miniHeightM = heightMeters
        }
        panelsDirty = true
    }

    // ------------------------------------------------------------------ Thread-Safe Public UI Actions

    private fun enqueueUiAction(fromUiClick: Boolean = true, action: () -> Unit) {
        if (fromUiClick) {
            uiClickSuppressUntilMs = SystemClock.elapsedRealtime() + UI_CLICK_GRACE_MS
        }
        pendingActions.add(action)
    }

    private fun enqueuePlaybackAction(action: () -> Unit) = enqueueUiAction {
        edgeLatch.discardPending()
        action()
    }

    fun togglePlay() = enqueuePlaybackAction { doTogglePlay() }
    fun setSpeed(speed: Float) = enqueueUiAction { doSetSpeed(speed) }
    fun toggleMute() = enqueueUiAction { doToggleMute() }
    fun setPanelVisible(visible: Boolean) = enqueueUiAction { doSetPanelVisible(visible) }
    fun togglePanel() = enqueueUiAction { doSetPanelVisible(!panelVisible) }
    fun selectViewpoint(vp: VrViewpoint, snap: Boolean = false) = enqueueUiAction { doSelectViewpoint(vp, snap) }
    fun cycleViewpoint() = enqueueUiAction { doSelectViewpoint(cameraRig.viewpoint.next(), snap = false) }
    fun jumpChapter(ch: StoryChapter) = enqueuePlaybackAction { doJumpChapter(ch) }
    fun nextChapter() = enqueuePlaybackAction { doJumpChapter(StoryChapter.activeAt(filmTimeSec).next()) }
    fun triggerDragonRoar() = enqueueUiAction { uiRoar = !trial.active }
    fun triggerThunder() = enqueueUiAction { uiThunder = !trial.active }
    fun startTrial() = enqueuePlaybackAction {
        if (!trial.active) {
            freeSpeed = playbackSpeed
            freeView = cameraRig.viewpoint
        }
        collapseTrialPanel = true
        filmTimeSec = PearlTrial.START
        resetEffects()
        trial.start()
        playing = true
        playbackSpeed = 1f
        doSelectViewpoint(VrViewpoint.DUEL_ARENA, snap = true)
        cameraRig.recenter()
        mainHandler.post { ui.playing = true; ui.trialActive = true; ui.playbackSpeed = 1f }
        audio?.seekTo(filmTimeSec)
        audio?.playGong(stereoPan = 0f, rate = 1f, gain = 0.62f)
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Trial start t=$filmTimeSec best=${trial.best}")
    }
    fun exitTrial() = enqueuePlaybackAction {
        endTrial()
        playing = true
        mainHandler.post { ui.playing = true }
    }
    fun recenter() = enqueueUiAction { doRecenter(showFeedbackToast = true) }
    fun toggleTurnMode() = enqueueUiAction { doToggleTurnMode() }
    fun toggleHaptics() = enqueueUiAction { doToggleHaptics() }

    /** Called by PICO SpatialContainerRecenterListener or resume recovery without claiming a UI click. */
    fun onSystemRecenter(showFeedbackToast: Boolean = false) = enqueueUiAction(fromUiClick = false) {
        doRecenter(showFeedbackToast = showFeedbackToast)
    }

    fun onStageFocusChanged(focused: Boolean) {
        stageFocused = focused
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Stage focus changed: focused=$focused")
        if (!focused) {
            controlPanelHovering = false
            miniPanelHovering = false
            suspendInput()
        } else if (!lifecyclePaused) audio?.resumeAll()
    }

    private fun suspendInput() {
        suspended = true
        pendingActions.clear()
        edgeLatch.reset()
        audio?.pauseAll()
    }

    fun onLifecyclePause() {
        lifecyclePaused = true
        controlPanelHovering = false
        miniPanelHovering = false
        suspendInput()
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Lifecycle ON_PAUSE: audio paused & input latch cleared")
    }

    fun onLifecycleResume() {
        lifecyclePaused = false
        if (stageFocused) audio?.resumeAll()
        // Re-anchor smoothly if we hadn't locked yet, without wiping exploration or spamming toast during boot
        if (!anchored && world != null) {
            anchorWait = 0f
        }
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Lifecycle ON_RESUME: ready=${world != null} anchored=$anchored")
    }

    fun showToast(msg: String) {
        toastTimer = 2.8f
        mainHandler.post { ui.toast = msg }
    }

    // ------------------------------------------------------------------ ECS-Thread Action Implementations

    private fun resetEffects() {
        pulseEpoch++
        skipAdvance = true
        uiRoar = false
        uiThunder = false
        trial.clearHands()
        controls.resetEffects()
        pearlMiracle.reset()
        roarMiracle.reset()
        lightningMiracle.reset()
        cameraRig.haltFlight()
        hapticsEngine.onSeekOrChapterJump(filmTimeSec)
    }

    private fun endTrial() {
        if (BuildConfig.DEBUG && trial.active) Log.i(TAG_INPUT, "Trial exit score=${trial.points} ending=${trial.ending}")
        if (trial.active) {
            playbackSpeed = freeSpeed
            cameraRig.selectViewpoint(freeView, snap = false)
            mainHandler.post { ui.playbackSpeed = freeSpeed; ui.viewpoint = freeView }
        }
        collapseTrialPanel = false
        trial.reset()
        resetEffects()
        mainHandler.post { ui.trialActive = false; ui.trialText = "" }
    }

    private fun doTogglePlay() {
        if (trial.exitOnPlayToggle(filmTimeSec, playing)) endTrial()
        if (trial.active) {
            resetEffects()
            collapseTrialPanel = !playing
        }
        playing = !playing
        mainHandler.post { ui.playing = playing }
        audio?.sync(filmTimeSec, world != null && playing && !lifecyclePaused && stageFocused, playbackSpeed)
        hapticsEngine.queueButtonTick(isLeft = false)
        showToast(if (playing) "继续播放" else "已暂停 · 仍可御风飞掠与托珠逗龙")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action togglePlay playing=$playing t=${"%.2f".format(filmTimeSec)}")
    }

    private fun doSetSpeed(speed: Float) {
        if (trial.active) return
        playbackSpeed = speed.coerceIn(0.25f, 1.5f)
        mainHandler.post { ui.playbackSpeed = playbackSpeed }
        audio?.sync(filmTimeSec, world != null && playing && !lifecyclePaused && stageFocused, playbackSpeed)
        hapticsEngine.queueButtonTick(isLeft = false)
        showToast("播放倍速 ${"%.2f".format(playbackSpeed)}x")
    }

    private fun doToggleMute() {
        muted = !muted
        mainHandler.post { ui.muted = muted }
        audio?.setMuted(muted)
        audio?.sync(filmTimeSec, world != null && playing && !lifecyclePaused && stageFocused, playbackSpeed)
        hapticsEngine.queueButtonTick(isLeft = true)
        showToast(if (muted) "已静音" else "声景已开启")
    }

    private fun doSetPanelVisible(visible: Boolean) {
        panelVisible = visible
        panelsDirty = true
        if (visible) miniPanelHovering = false else controlPanelHovering = false
        mainHandler.post { ui.panelVisible = visible }
        hapticsEngine.queueButtonTick(isLeft = true)
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action panelVisible=$visible")
    }

    private fun doSelectViewpoint(vp: VrViewpoint, snap: Boolean) {
        cameraRig.selectViewpoint(vp, snap = snap)
        mainHandler.post { ui.viewpoint = vp }
        hapticsEngine.queueButtonTick(isLeft = false)
        showToast("${vp.label} · ${vp.description}")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action selectViewpoint=${vp.id} t=${"%.2f".format(filmTimeSec)}")
    }

    private fun doJumpChapter(ch: StoryChapter) {
        filmTimeSec = ch.startTimeSec
        endTrial()
        mainHandler.post {
            ui.filmTime = filmTimeSec
            ui.chapter = ch
        }
        audio?.seekTo(filmTimeSec)
        audio?.sync(filmTimeSec, world != null && playing && !lifecyclePaused && stageFocused, playbackSpeed)
        audio?.playGong(stereoPan = 0f, rate = 1.05f, gain = 0.55f)
        hapticsEngine.queueButtonTick(isLeft = true)
        showToast("${ch.label} · ${ch.subtitle}")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action jumpChapter=${ch.id} t=${"%.2f".format(filmTimeSec)}")
    }

    private fun doTriggerDragonRoar(power: Float, fromController: Boolean) {
        val w = world ?: return
        val redBase = w.redTrack.sample(filmTimeSec)
        val whiteBase = w.whiteTrack.sample(filmTimeSec)
        val pearlResonance = pearlMiracle.held && pearlMiracle.visible
        roarMiracle.trigger(
            power = power,
            whiteVisible = whiteBase.isVisible,
            redMouthPos = redBase.mouthPos,
            pearlResonance = pearlResonance,
        )
        val redPan = WorldSpaceMapper.computeStereoPan(redBase.headPos, lastViewerWorldPos, cameraRig.lastViewerRight)
        audio?.playRoar(isWhite = false, power = power, stereoPan = redPan)
        hapticsEngine.queueRoarBurst(power = power, stereoPan = redPan)
        if (pearlResonance) {
            pearlMiracle.triggerResonanceBurst()
            audio?.playGong(stereoPan = redPan, rate = 1.18f, gain = 0.65f)
            hapticsEngine.queuePearlResonance(strong = true)
            showToast("珠焰共鸣 · 赤龍烈焰冲霄")
        } else if (power >= 1.12f) {
            showToast("蓄力龙啸 · 炽焰焚云")
        } else {
            showToast("赤龍震啸 · 炽焰腾空")
        }
        if (BuildConfig.DEBUG) Log.i(
            TAG_INPUT,
            "Miracle roar power=${"%.2f".format(power)} pearlRes=$pearlResonance src=${if (fromController) "R_TRIG" else "UI"} t=${"%.2f".format(filmTimeSec)}",
        )
    }

    private fun doTriggerThunder(leftAimWorldDir: Vec3?, fromController: Boolean) {
        val w = world ?: return
        val redBase = w.redTrack.sample(filmTimeSec)
        val whiteBase = w.whiteTrack.sample(filmTimeSec)
        lightningMiracle.trigger(
            redPose = redBase,
            whitePose = whiteBase,
            anchors = w.anchors,
            viewerWorldPos = lastViewerWorldPos,
            leftAimWorldDir = leftAimWorldDir,
        )
        val pan = WorldSpaceMapper.computeStereoPan(lightningMiracle.flashOrigin, lastViewerWorldPos, cameraRig.lastViewerRight)
        audio?.playThunder(isDualResonance = lightningMiracle.isDualResonance, stereoPan = pan)
        hapticsEngine.queueThunderStrike(isDualResonance = lightningMiracle.isDualResonance)
        showToast(if (lightningMiracle.isDualResonance) "霜雷共鸣 · 冰火威压" else "云巅引雷 · 破空霹雳")
        if (BuildConfig.DEBUG) Log.i(
            TAG_INPUT,
            "Miracle thunder dual=${lightningMiracle.isDualResonance} src=${if (fromController) "L_TRIG" else "UI"} t=${"%.2f".format(filmTimeSec)}",
        )
    }

    private fun doRecenter(showFeedbackToast: Boolean) {
        anchored = false
        anchorWait = 0f
        panelsDirty = true
        cameraRig.recenter()
        hapticsEngine.queueButtonTick(isLeft = false)
        if (showFeedbackToast) showToast("已重新居中视角")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action recenter toast=$showFeedbackToast")
    }

    private fun doToggleTurnMode() {
        inputProcessor.turnMode = inputProcessor.turnMode.toggle()
        val mode = inputProcessor.turnMode
        mainHandler.post { ui.turnMode = mode }
        hapticsEngine.queueButtonTick(isLeft = false)
        showToast("转向模式：${mode.label}")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action turnMode=${mode.id}")
    }

    private fun doToggleHaptics() {
        hapticsEngine.enabled = !hapticsEngine.enabled
        val on = hapticsEngine.enabled
        mainHandler.post { ui.hapticsEnabled = on }
        if (on) hapticsEngine.queueButtonTick(isLeft = false)
        showToast(if (on) "触觉震动已开启" else "触觉震动已关闭")
        if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Action hapticsEnabled=$on")
    }

    // ------------------------------------------------------------------ Frame Update Loop

    private var lastViewerWorldPos = Vec3(-5.8f, 12.2f, 83.5f)

    fun tick() {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val nowMs = nowNs / 1_000_000L
        if (suspended || !stageFocused || lifecyclePaused) {
            suspended = false
            updates.reset()
            resetEffects()
            if (trial.active) {
                playing = false
                if (!panelVisible) doSetPanelVisible(true)
                mainHandler.post { ui.playing = false }
            }
            if (!stageFocused || lifecyclePaused) return
        }
        val elapsed = when {
            world == null -> 0f
            // The outer guard omits the callback. Kotlin can still emit a synthetic
            // lambda method, so guard the log body in that method as well.
            BuildConfig.DEBUG -> updates.tick(nowNs) {
                if (BuildConfig.DEBUG) {
                    val t = filmTimeSec
                    Log.i("CrimsonFrames", "prevT=$t vp=${cameraRig.viewpoint.id} playing=$playing panel=$panelVisible " +
                        "speed=$playbackSpeed updatesHz=${updates.fps} samples=${world?.redTrack?.fullSamples}/${world?.whiteTrack?.fullSamples} " +
                        "skins=${world?.redDragon?.skinUploads}/${world?.whiteDragon?.skinUploads} $it")
                }
            }
            else -> updates.tick(nowNs)
        }
        val dt = elapsed.coerceAtMost(0.05f)
        wallTimeSec += elapsed

        // 0) Drain all Compose UI & system actions safely on ECS thread
        while (true) {
            val act = pendingActions.poll() ?: break
            act()
        }

        val w = world
        if (w != null && !anchoredAfterReady) {
            anchoredAfterReady = true
            anchored = false
            anchorWait = 0f
            panelsDirty = true
        }

        val liveHmdPose = readLiveHmdPose()
        if (!anchored) tryAnchor(dt, liveHmdPose)
        placePanelsIfNeeded()
        if (w == null) return

        // 1) Read live controller 6DoF poses & monitor connection/reconnect status
        val ctrlData = controllers?.latestData
        val leftPoseStage = ctrlData?.left?.toStagePoseOrNull()
        val rightPoseStage = ctrlData?.right?.toStagePoseOrNull()
        val headTracked = liveHmdPose?.isTrackedPose() == true
        val leftTracked = headTracked && leftPoseStage != null
        val rightTracked = headTracked && rightPoseStage != null
        val posesTracked = leftTracked && rightTracked
        updateControllerTelemetry(nowMs, leftPoseStage, rightPoseStage)

        // 2) Process dual-controller inputs when Stage is focused & active
        val activeForInput = stageFocused && !lifecyclePaused
        if (activeForInput) {
            val composeHover = (panelVisible && controlPanelHovering) || (!panelVisible && miniPanelHovering)
            val uiGraceActive = nowMs < uiClickSuppressUntilMs || composeHover
            val leftUiBlocked = uiGraceActive ||
                PanelRayGuard.isRayTargetingAnyUi(leftPoseStage, controlPanelBounds, miniPanelBounds)
            val rightUiBlocked = uiGraceActive ||
                PanelRayGuard.isRayTargetingAnyUi(rightPoseStage, controlPanelBounds, miniPanelBounds)

            controls.read(
                dt = dt,
                leftUiBlocked = leftUiBlocked,
                rightUiBlocked = rightUiBlocked,
                trackingLost = trial.active && !trial.finished && !posesTracked,
                rightTurnTracked = rightTracked,
                leftTracked = leftTracked,
            )

            // Dispatch discrete button edges
            if (inputFrame.togglePlay) doTogglePlay()
            if (inputFrame.cycleViewpoint) doSelectViewpoint(cameraRig.viewpoint.next(), snap = false)
            if (inputFrame.nextChapter) doJumpChapter(StoryChapter.activeAt(filmTimeSec).next())
            if (inputFrame.togglePanel) doSetPanelVisible(!panelVisible)
            if (inputFrame.recenter) doRecenter(showFeedbackToast = true)

            // Comfort snap turn feedback
            if (inputFrame.snapTurnDir != 0) {
                hapticsEngine.queueSnapTurn(inputFrame.snapTurnDir)
            }

            // 6DoF gaze-aligned wind flight + eye-pivot turning
            cameraRig.applyFlightInput(
                strafe = inputFrame.moveStrafe,
                forward = inputFrame.moveForward,
                vertical = inputFrame.moveVertical,
                boostFactor = inputFrame.boostFactor,
                smoothTurn = inputFrame.smoothTurnInput,
                snapTurnDeltaRad = inputFrame.snapTurnDeltaRad,
                liveHmdPose = liveHmdPose,
                dt = dt,
            )

        } else inputFrame.reset()
        val tracked = posesTracked && !inputFrame.timedOut
        if (collapseTrialPanel && playing && tracked && !skipAdvance) {
            collapseTrialPanel = false
            doSetPanelVisible(false)
        }
        if (trial.active && !trial.finished && playing && !tracked && !skipAdvance) {
            if (!panelVisible) doSetPanelVisible(true)
            playing = false
            resetEffects()
            mainHandler.post { ui.playing = false }
            if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Trial paused for tracking t=$filmTimeSec")
        }

        // Use true callback time for playback. Restrict only flight and input integration steps.
        if (playing && activeForInput && !skipAdvance) {
            val prevT = filmTimeSec
            val next = filmTimeSec + elapsed * playbackSpeed
            filmTimeSec = if (trial.active) minOf(next, PearlTrial.STOP) else next % FilmBeats.DUR
            if (trial.active && filmTimeSec >= PearlTrial.STOP) {
                if (!panelVisible) doSetPanelVisible(true)
                playing = false
                resetEffects()
                mainHandler.post { ui.playing = false }
            }
            if (prevT < FilmBeats.GONG && filmTimeSec >= FilmBeats.GONG) {
                audio?.playGong(stereoPan = 0f, rate = 0.96f, gain = 0.78f)
            }
        }
        skipAdvance = false
        val canCast = activeForInput && (!trial.active || playing && tracked && !trial.finished)
        roarMiracle.update(dt, if (canCast) inputFrame.roarChargeLevel else 0f)
        lightningMiracle.update(dt)

        // 4) Evaluate baseline poses, update VR camera rig (single source of truth), and solve 6DoF Dragon Pearl
        val redBasePose = w.redTrack.sample(filmTimeSec)
        val whiteBasePose = w.whiteTrack.sample(filmTimeSec)

        cameraRig.setRoomAnchor(anchor, anchorYaw)
        val stageTf = cameraRig.update(filmTimeSec, dt, redBasePose, whiteBasePose, w.anchors, liveHmdPose)
        w.grove.update(stageTf.viewerWorldPos)
        lastViewerWorldPos = stageTf.viewerWorldPos

        w.place(stageTf)

        pearlMiracle.update(
            dt = dt,
            isHeld = canCast && inputFrame.pearlHeld,
            rightPoseStage = rightPoseStage,
            hmdPoseStage = liveHmdPose,
            worldPosRoot = stageTf.worldPos,
            worldQuatRoot = stageTf.worldQuat,
            viewerWorldPos = stageTf.viewerWorldPos,
            viewerWorldForward = stageTf.viewerWorldForward,
            viewpoint = cameraRig.viewpoint,
            redPose = redBasePose,
        )

        // Resolve both spells against this frame's eye, aim, grip and cached base transforms.
        val fire = if (canCast) inputFrame.roarFiredPower else 0f
        val thunder = canCast && inputFrame.thunderFired
        if (canCast && (fire > 0f || uiRoar)) {
            doTriggerDragonRoar(if (uiRoar) 1.05f else fire, fromController = !uiRoar)
        }
        if (canCast && (thunder || uiThunder)) {
            val leftAim = if (uiThunder) null else leftPoseStage?.let {
                WorldSpaceMapper.stageDirToWorld(WorldSpaceMapper.aimDirectionStage(it.rotation), stageTf.worldQuat)
            }
            doTriggerThunder(leftAim, fromController = !uiThunder)
        }
        uiRoar = false
        uiThunder = false
        if (trial.active && playing && tracked && !trial.finished) {
            val aim = (pearlMiracle.worldPos - stageTf.viewerWorldPos).normalized().dot(stageTf.viewerWorldRight)
            if (trial.update(filmTimeSec, pearlMiracle.held, inputFrame.roarChargeLevel, fire, thunder, aim)) {
                hapticsEngine.queuePearlResonance(strong = trial.verdict == PearlTrial.Verdict.IN_SYNC)
                audio?.playGong(stereoPan = trial.balance, rate = if (trial.verdict == PearlTrial.Verdict.MISS) .72f else 1.18f, gain = .65f)
                if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Trial beat=${trial.round} t=$filmTimeSec ${trial.feedback} points=${trial.points} ending=${trial.ending}")
            }
        }
        val atm = trial.atmosphere(FilmTimeline.evaluate(filmTimeSec))
        val redPan = WorldSpaceMapper.computeStereoPan(redBasePose.headPos, stageTf.viewerWorldPos, stageTf.viewerWorldRight)
        if (pearlMiracle.rippleJustPulsed && fire <= 0f && !trial.active) {
            hapticsEngine.queuePearlResonance(strong = false)
            audio?.playGong(stereoPan = redPan, rate = 1.38f, gain = 0.42f)
        }

        // 5) Sample final dragon poses with zero-GC additive roar & bounded pearl gaze overlays
        redOverlay.roarCharge = roarMiracle.charge
        redOverlay.roarBurst = roarMiracle.redBurst
        redOverlay.gazeYawRad = pearlMiracle.gazeYawRad
        redOverlay.gazePitchRad = pearlMiracle.gazePitchRad
        redOverlay.gazeLockWeight = pearlMiracle.gazeLockWeight
        redOverlay.wallTimeSec = wallTimeSec

        whiteOverlay.clear()
        whiteOverlay.roarBurst = roarMiracle.whiteBurst
        whiteOverlay.wallTimeSec = wallTimeSec

        val redPose = w.redTrack.sample(filmTimeSec, overlay = redOverlay)
        val whitePose = w.whiteTrack.sample(filmTimeSec, overlay = whiteOverlay)

        // 6) Update dual skies, dynamic dragons (decoupled body vs head dirty checks) & volumetric VFX
        val extraFlash = if (lightningMiracle.isActive) lightningMiracle.envelope * 1.15f else 0f
        w.updateAtmosphere(atm, extraLightningFlash = extraFlash, wallTime = wallTimeSec)
        w.redDragon.update(
            pose = redPose,
            time = filmTimeSec,
            interactiveBoost = maxOf(roarMiracle.redBurst, roarMiracle.charge),
            wallTime = wallTimeSec,
            gazeActive = pearlMiracle.gazeActive,
            eye = stageTf.viewerWorldPos,
        )
        w.whiteDragon.update(
            pose = whitePose,
            time = filmTimeSec,
            interactiveBoost = roarMiracle.whiteBurst,
            wallTime = wallTimeSec,
            gazeActive = false,
            eye = stageTf.viewerWorldPos,
        )
        w.vfx.update(
            time = filmTimeSec,
            valley = cameraRig.viewpoint == VrViewpoint.VALLEY_PANORAMA,
            atm = atm,
            redPose = redPose,
            whitePose = whitePose,
            anchors = w.anchors,
            wallTime = wallTimeSec,
            viewerWorldPos = stageTf.viewerWorldPos,
            roarMiracle = roarMiracle,
            lightningMiracle = lightningMiracle,
            pearlMiracle = pearlMiracle,
            trial = trial,
        )

        // 7) Sync 90s stereo score & dual-channel Cinema Haptics
        audio?.sync(filmTimeSec, world != null && playing && !lifecyclePaused && stageFocused, playbackSpeed)
        hapticsEngine.update(
            dt = dt,
            filmTimeSec = filmTimeSec,
            playing = playing && activeForInput,
            roarCharge = if (activeForInput) roarMiracle.charge else 0f,
            flightBoost = if (activeForInput) inputFrame.boostFactor else 0f,
            flightSpeedMps = cameraRig.lastFlightSpeedMps,
            pearlHeld = activeForInput && pearlMiracle.held,
            pearlGazeWeight = pearlMiracle.gazeLockWeight,
            redDragonPan = redPan,
            out = hapticOut,
        )
        if (activeForInput) dispatchHaptics(hapticOut)

        // Publish controller, trial and callback diagnostics at the panel cadence.
        uiTimer += dt
        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) mainHandler.post { ui.toast = "" }
        }
        if (uiTimer >= 0.12f) {
            uiTimer = 0f
            val curT = filmTimeSec
            val curCh = StoryChapter.activeAt(curT)
            val curFps = updates.fps
            val trialText = when {
                trial.active && !trial.finished && !playing -> if (!tracked) "连接双手柄后按 A 继续" else "挑战暂停 · A 继续"
                else -> trial.status(curT, pearlMiracle.held, inputFrame.roarChargeLevel)
            }
            val curL = leftConnected
            val curR = rightConnected
            val curPearl = pearlMiracle.held
            mainHandler.post {
                ui.filmTime = curT
                if (ui.chapter != curCh) ui.chapter = curCh
                ui.fps = curFps
                ui.trialText = trialText
                if (ui.leftControllerConnected != curL) ui.leftControllerConnected = curL
                if (ui.rightControllerConnected != curR) ui.rightControllerConnected = curR
                if (ui.pearlActive != curPearl) ui.pearlActive = curPearl
            }
        }

        // Structured rate-limited CrimsonInput log (every 2s while controllers active)
        if (BuildConfig.DEBUG) inputLogTimer += dt
        if (BuildConfig.DEBUG && inputLogTimer >= 2.0f) {
            inputLogTimer = 0f
            val snap = edgeLatch.latest()
            if (snap != null && (nowMs - snap.timestampMs) <= 2500L) {
                Log.i(
                    TAG_INPUT,
                    "state=${controllers?.state} support=${controllers?.supportState} L=$leftConnected R=$rightConnected " +
                        "lStick=(${"%.2f".format(snap.left.stickX)},${"%.2f".format(snap.left.stickY)}) " +
                        "rStick=(${"%.2f".format(snap.right.stickX)},${"%.2f".format(snap.right.stickY)}) " +
                        "trig=(${"%.2f".format(snap.left.triggerValue)},${"%.2f".format(snap.right.triggerValue)}) " +
                        "grip=(${"%.2f".format(snap.left.gripValue)},${"%.2f".format(snap.right.gripValue)}) " +
                        "turn=${inputProcessor.turnMode.id} haptic=${hapticsEngine.enabled} pearl=${pearlMiracle.held} " +
                        "vp=${cameraRig.viewpoint.id} ch=${StoryChapter.activeAt(filmTimeSec).id}",
                )
            }
        }

        if (BuildConfig.DEBUG && !firstFrameLogged) {
            firstFrameLogged = true
            Log.i(
                TAG_METRICS,
                "First 3D update buildTimeMs=${w.buildTimeMs} viewpoint=${cameraRig.viewpoint.id} t=${"%.2f".format(filmTimeSec)}",
            )
        }
    }

    private fun readLiveHmdPose(): StagePose? {
        val pose = hmd?.latestData?.hmdPose ?: return null
        val sp = StagePose(
            position = Vec3(pose.position.x, pose.position.y, pose.position.z),
            rotation = Quat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w),
        )
        return if (sp.isTrackedPose()) sp.sanitized() else null
    }

    private fun ControllerPose.toStagePoseOrNull(): StagePose? {
        val sp = StagePose(
            position = Vec3(position.x, position.y, position.z),
            rotation = Quat(rotation.x, rotation.y, rotation.z, rotation.w),
        )
        return if (sp.isTrackedPose()) sp.sanitized() else null
    }

    private fun updateControllerTelemetry(nowMs: Long, leftPose: StagePose?, rightPose: StagePose?) {
        val prov = controllers
        val sup = prov?.supportState
        val st = if (BuildConfig.DEBUG) prov?.state else null
        val snap = edgeLatch.latest()
        val actionFresh = snap != null && (nowMs - snap.timestampMs) <= 1500L

        val newL = leftPose != null || (actionFresh && sup == DataProvider.SupportState.SUPPORTED)
        val newR = rightPose != null || (actionFresh && sup == DataProvider.SupportState.SUPPORTED)

        if (newL != leftConnected || newR != rightConnected ||
            (BuildConfig.DEBUG && (sup != lastSupportState || st != lastProviderState))) {
            if (BuildConfig.DEBUG) {
                lastSupportState = sup
                lastProviderState = st
            }
            leftConnected = newL
            rightConnected = newR
            if (BuildConfig.DEBUG) Log.i(TAG_INPUT, "Controller link state: state=$st support=$sup L=$newL R=$newR (poseL=${leftPose != null} poseR=${rightPose != null})")
        }
    }

    private fun tryAnchor(dt: Float, liveHmdPose: StagePose?) {
        anchorWait += dt
        if (liveHmdPose != null) {
            val f = WorldSpaceMapper.aimDirectionStage(liveHmdPose.rotation)
            val flat = sqrt(f.x * f.x + f.z * f.z)
            if (flat > 1e-3f) {
                anchor = liveHmdPose.position
                anchorYaw = WorldSpaceMapper.horizontalYawStage(liveHmdPose.rotation) ?: 0f
                anchorPitchSin = clamp(f.y, -0.25f, 0.35f)
                anchored = true
                panelsDirty = true
                if (BuildConfig.DEBUG) {
                    Log.i(
                        TAG_METRICS,
                        "Anchored HMD pos=(${"%.2f".format(anchor.x)},${"%.2f".format(anchor.y)},${"%.2f".format(anchor.z)}) " +
                            "yaw=${"%.2f".format(anchorYaw)} pitchSin=${"%.2f".format(anchorPitchSin)}",
                    )
                }
                return
            }
        }
        if (anchorWait > 2.0f) {
            anchor = Vec3(0f, 1.5f, 0f)
            anchorYaw = 0f
            anchorPitchSin = 0f
            anchored = true
            panelsDirty = true
        }
    }

    private fun placePanelsIfNeeded() {
        val isReady = world != null
        val loadShow = !isReady
        val ctrlShow = isReady && panelVisible
        val miniShow = isReady && !panelVisible

        val visChanged = (loadingShown != loadShow) || (controlShown != ctrlShow) || (miniShown != miniShow)
        if (!panelsDirty && !visChanged) return
        panelsDirty = false

        val yawQ = Quat.fromYaw(anchorYaw)
        val fwd = yawQ.rotate(Vec3(0f, 0f, -1f))

        loadingPanel?.takeIf { it.valid }?.let { p ->
            if (loadingShown != loadShow) { p.enabled = loadShow; loadingShown = loadShow }
            if (loadShow) {
                p.transform().apply {
                    setPosition((anchor + fwd * 2.1f + Vec3(0f, anchorPitchSin * 2.1f, 0f)).sdk())
                    setQuaternion(yawQ.sdk())
                }
            }
        }

        val ctrlPos = anchor + fwd * 2.12f + Vec3(0f, anchorPitchSin * 2.12f - 0.36f, 0f)
        val ctrlRot = yawQ * Quat.fromAxisAngle(Vec3.RIGHT, -0.12f)
        controlPanel?.takeIf { it.valid }?.let { p ->
            if (controlShown != ctrlShow) { p.enabled = ctrlShow; controlShown = ctrlShow }
            if (ctrlShow) {
                p.transform().apply {
                    setPosition(ctrlPos.sdk())
                    setQuaternion(ctrlRot.sdk())
                }
            }
        }
        controlPanelBounds = PanelBounds(
            center = ctrlPos,
            rotation = ctrlRot,
            widthMeters = controlWidthM,
            heightMeters = controlHeightM,
            enabled = ctrlShow,
        )

        val miniPos = anchor + fwd * 1.95f + Vec3(0f, anchorPitchSin * 1.95f - 0.88f, 0f)
        val miniRot = yawQ * Quat.fromAxisAngle(Vec3.RIGHT, -0.34f)
        miniPanel?.takeIf { it.valid }?.let { p ->
            if (miniShown != miniShow) { p.enabled = miniShow; miniShown = miniShow }
            if (miniShow) {
                p.transform().apply {
                    setPosition(miniPos.sdk())
                    setQuaternion(miniRot.sdk())
                }
            }
        }
        miniPanelBounds = PanelBounds(
            center = miniPos,
            rotation = miniRot,
            widthMeters = miniWidthM,
            heightMeters = miniHeightM,
            enabled = miniShow,
        )
    }

    private fun dispatchHaptics(out: HapticFrameOutput) {
        val h = haptic ?: return
        val lPulse = out.left
        val rPulse = out.right
        if (lPulse == null && rPulse == null) return
        val epoch = pulseEpoch
        mainHandler.post {
            if (epoch != pulseEpoch || lifecyclePaused || !stageFocused || haptic == null) return@post
            if (lPulse != null) {
                val type = HandControllerHapticType(lPulse.level, lPulse.frequencyHz, lPulse.durationMs).coerceToValidRange()
                runCatching { h(type, HandController.Left) }
            }
            if (rPulse != null) {
                val type = HandControllerHapticType(rPulse.level, rPulse.frequencyHz, rPulse.durationMs).coerceToValidRange()
                runCatching { h(type, HandController.Right) }
            }
        }
    }

    fun formatClock(t: Float): String {
        val sec = clamp(t, 0f, FilmBeats.DUR).toInt()
        val m = sec / 60
        val s = sec % 60
        return "%02d:%02d".format(m, s)
    }

    fun cleanup() {
        world?.close()
        world = null
        controllers = null
        hmd = null
        haptic = null
        loadingPanel = null
        controlPanel = null
        miniPanel = null
        loadingShown = null
        controlShown = null
        miniShown = null
        panelsDirty = true
        controlPanelBounds = PanelBounds()
        miniPanelBounds = PanelBounds()
        anchored = false
        anchoredAfterReady = false
        if (BuildConfig.DEBUG) firstFrameLogged = false
        updates.reset()
        endTrial()
        playing = true
        playbackSpeed = 1f
        leftConnected = false
        rightConnected = false
        lastSupportState = null
        lastProviderState = null
        controlPanelHovering = false
        miniPanelHovering = false
        uiClickSuppressUntilMs = 0L
        pendingActions.clear()
        edgeLatch.reset()
        inputProcessor.resetTransientState()
        roarMiracle.reset()
        lightningMiracle.reset()
        pearlMiracle.reset()
        hapticsEngine.reset()
        cameraRig.recenter()
        filmTimeSec = StoryChapter.AWAKEN.startTimeSec
        wallTimeSec = 0f
        mainHandler.post {
            ui.ready = false
            ui.playing = true
            ui.playbackSpeed = 1f
            ui.leftControllerConnected = false
            ui.rightControllerConnected = false
            ui.pearlActive = false
        }
    }

    private const val UI_CLICK_GRACE_MS = 260L
}

/** ECS System driving Crimson Loong every rendered VR frame. */
class CrimsonSystem : System() {
    override fun update(context: SceneUpdateContext) {
        CrimsonApp.tick()
    }
}
