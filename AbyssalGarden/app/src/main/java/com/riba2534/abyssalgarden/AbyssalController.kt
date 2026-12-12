package com.riba2534.abyssalgarden

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat as SQuat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.abyssalgarden.audio.AbyssalAudioEngine
import com.riba2534.abyssalgarden.garden.AppMode
import com.riba2534.abyssalgarden.garden.ControllerActionLatch
import com.riba2534.abyssalgarden.garden.ControllerActionMapper
import com.riba2534.abyssalgarden.garden.ControllerCommand
import com.riba2534.abyssalgarden.garden.ControllerFrameInput
import com.riba2534.abyssalgarden.garden.ControllerSide
import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.HandTracker
import com.riba2534.abyssalgarden.garden.HapticChoreographer
import com.riba2534.abyssalgarden.garden.HapticPulse
import com.riba2534.abyssalgarden.garden.LeviathanOrbit
import com.riba2534.abyssalgarden.garden.Quat
import com.riba2534.abyssalgarden.garden.RenderStats
import com.riba2534.abyssalgarden.garden.SonarEchoEvent
import com.riba2534.abyssalgarden.garden.SonarEchoKind
import com.riba2534.abyssalgarden.garden.SonarSystem
import com.riba2534.abyssalgarden.garden.SteerMode
import com.riba2534.abyssalgarden.garden.SwimInput
import com.riba2534.abyssalgarden.garden.SwimPhysics
import com.riba2534.abyssalgarden.garden.TorchMode
import com.riba2534.abyssalgarden.garden.TourSpline
import com.riba2534.abyssalgarden.garden.TurnMode
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoint
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.garden.WhaleSong
import com.riba2534.abyssalgarden.garden.WorldMeta
import com.riba2534.abyssalgarden.garden.WorldStageTransform
import com.riba2534.abyssalgarden.garden.clamp
import com.riba2534.abyssalgarden.garden.safeFinite
import com.riba2534.abyssalgarden.garden.wrapAngle
import com.riba2534.abyssalgarden.render.AbyssalSceneHandle
import com.riba2534.abyssalgarden.render.SceneLoadProgress
import com.riba2534.abyssalgarden.render.SceneUpdater
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** Compose-observable UI state refreshed gently at ~10 Hz from the VR frame loop. */
class AbyssalUiState {
    var mode by mutableStateOf(AppMode.LOADING)
    var loadingText by mutableStateOf("Preparing dive…")
    var loadingProgress by mutableFloatStateOf(0.04f)
    var viewpoints by mutableStateOf(Viewpoints.buildAll(WorldMeta.DEFAULT))
    var currentVpIndex by mutableIntStateOf(0)
    var detailTier by mutableStateOf(DetailTier.HIGH)
    var turnMode by mutableStateOf(TurnMode.SNAP_30)
    var steerMode by mutableStateOf(SteerMode.GAZE)
    var torchMode by mutableStateOf(TorchMode.SOFT)
    var tourActive by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var showStats by mutableStateOf(false)
    var showKeyGuide by mutableStateOf(false)
    var hudHidden by mutableStateOf(false)
    var hasDivedBefore by mutableStateOf(false)
    var leftConnected by mutableStateOf(false)
    var rightConnected by mutableStateOf(false)
    var sonarReady by mutableStateOf(true)
    var boostActive by mutableStateOf(false)
    var depthMeters by mutableFloatStateOf(41.9f)
    var speedMps by mutableFloatStateOf(0f)
    var inVioletZone by mutableStateOf(false)
    var closeUpActive by mutableStateOf(false)
    var stats by mutableStateOf(RenderStats())
    var toast by mutableStateOf("")
    var songHint by mutableStateOf("")
    var songStage by mutableStateOf(WhaleSong.Stage.FREE)
    var gliding by mutableStateOf(false)
    var canExitHold by mutableStateOf(false)
    var slowSwim by mutableStateOf(false)
    var directed by mutableStateOf(false)

    val currentViewpoint: Viewpoint
        get() = viewpoints.getOrElse(currentVpIndex) { viewpoints.first() }
}

/**
 * Process-wide VR controller connecting PICO Spatial SDK HMD/dual-controllers, ECS simulation,
 * 6DoF bioluminescent dive tools, sonar resonance, underwater physics, haptic choreography,
 * procedural stereo audio, and high-contrast Compose spatial panels.
 */
object AbyssalController {
    private const val TAG = "AbyssalGarden"
    private const val INPUT_TAG = "AbyssalInput"

    val ui = AbyssalUiState()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingActions = ConcurrentLinkedQueue<() -> Unit>()
    private val actionLatch = ControllerActionLatch()
    private val frameInput = ControllerFrameInput()
    private val handTracker = HandTracker()
    private val actionMapper = ControllerActionMapper()
    private val sonarSystem = SonarSystem()
    private val haptics = HapticChoreographer()
    private val tourSpline = TourSpline()

    // Reusable per-frame scratch buffers (zero GC allocation on tick)
    private val frameCommands = ArrayList<ControllerCommand>(8)
    private val frameEchoes = ArrayList<SonarEchoEvent>(4)
    private val frameHaptics = ArrayList<HapticPulse>(8)
    private val levProx = LeviathanOrbit.ProximityResult()
    private val ventProx = LeviathanOrbit.ProximityResult()
    private val jellyProx = LeviathanOrbit.ProximityResult()

    private var viewpoints: List<Viewpoint> = Viewpoints.buildAll(WorldMeta.DEFAULT)
    private var physics = SwimPhysics(viewpoints.first())

    var sceneHandle: AbyssalSceneHandle? = null
    var audio: AbyssalAudioEngine? = null
    var controllers: ControllerTrackingProvider? = null
    var hmd: HMDTrackingProvider? = null
    var haptic: ((HandControllerHapticType, HandController) -> Unit)? = null
    var menuPanel: Entity? = null
    var hudPanel: Entity? = null

    @Volatile var paused: Boolean = false
    @Volatile private var hmdRealPoseReceived: Boolean = false

    // Simulation state (owned exclusively by tick() thread)
    private var simMode: AppMode = AppMode.LOADING
    private var simHasDivedBefore: Boolean = false
    private var simHudHidden: Boolean = false
    private var simCloseUpActive: Boolean = false
    private var simCurrentVpIndex: Int = 0
    private var simMuted: Boolean = false
    private var simShowStats: Boolean = false
    private var simShowKeyGuide: Boolean = false
    private var simDetailTier: DetailTier = DetailTier.HIGH
    private var simTurnMode: TurnMode = TurnMode.SNAP_30
    private var simSteerMode: SteerMode = SteerMode.GAZE
    private var simTorchMode: TorchMode = TorchMode.SOFT

    private var elapsedSec: Float = 0f
    private var lastUpdateNs = 0L
    private var whaleTime = 0f
    private val song = WhaleSong()
    private var lastStage = WhaleSong.Stage.FREE
    private val frameIntervals = LongArray(if (DEBUG_DIAGNOSTICS) 64 else 0)
    private var intervalCount = 0
    private var logFrames = false

    // Debug transitions are timed separately from the clamped swim step.
    private class Transition(val name: String, val start: Long) {
        var readyNs = -1L
        var warmNs = -1L
        var peakNs = 0L
        var peakPending = 0
        var frames = 0
    }
    private var transition: Transition? = null

    private fun measureTransition(handle: AbyssalSceneHandle) {
        if (!DEBUG_DIAGNOSTICS) return
        val sample = transition ?: return
        val now = SystemClock.elapsedRealtimeNanos()
        val elapsed = now - sample.start
        val visibility = handle.visibility
        sample.frames++
        sample.peakPending = maxOf(sample.peakPending, visibility.pendingCount)
        if (visibility.visibleFallbacks == 0 && sample.readyNs < 0L) sample.readyNs = elapsed
        if (visibility.pendingCount == 0 && sample.warmNs < 0L) sample.warmNs = elapsed
        if (sample.warmNs >= 0L && elapsed - sample.warmNs >= 500_000_000L) {
            Log.i(TAG, "Transition name=${sample.name} readyNs=${sample.readyNs} warmNs=${sample.warmNs} " +
                "maxUpdateNs=${sample.peakNs} elapsedNs=$elapsed frames=${sample.frames} peakPending=${sample.peakPending}")
            transition = null
        }
    }

    private fun recordInterval(now: Long): Float {
        val delta = if (lastUpdateNs == 0L) 0L else now - lastUpdateNs
        lastUpdateNs = now
        if (DEBUG_DIAGNOSTICS && logFrames && delta > 0) {
            transition?.let { if (it.frames > 0) it.peakNs = maxOf(it.peakNs, delta) }
            frameIntervals[intervalCount++] = delta
            if (intervalCount == frameIntervals.size) {
                Log.i(TAG, "UpdateNs end=$now values=${frameIntervals.joinToString(",")}")
                intervalCount = 0
            }
        }
        return delta * 1e-9f
    }
    private var anchorPos = Vec3(0f, 1.45f, 0f)
    private var anchorYaw = 0f
    private var anchored = false
    private var anchorWaitSec = 0f

    // Independent horizontal panel anchor so opening Menu/HUD always faces the wearer cleanly
    private var panelPos = Vec3(0f, 1.45f, 0f)
    private var panelYaw = 0f
    private var lastPlacedPanelPos = Vec3(Float.NaN, Float.NaN, Float.NaN)
    private var lastPlacedPanelYaw = Float.NaN
    private var menuShown: Boolean? = null
    private var hudShown: Boolean? = null

    private var wasBoosting = false
    private var lastCtrlState: DataProvider.State? = null
    private var lastCtrlSupport: DataProvider.SupportState? = null
    private var lastLeftOnline = false
    private var lastRightOnline = false
    private var inputLogAccum = 0f

    // Frame rate & telemetry accumulators
    private var uiRefreshAccum = 0f
    private var toastTimer = 0f
    private var toastText = ""
    private var logAccum = 0f
    private var fpsFrames = 0
    private var fpsWindowSec = 0f
    private var windowWorstMs = 0f
    private var reportedWorstMs = 0f
    private var lastFps = 0f
    private var lastFrameMs = 13.9f

    // Curated close-up reef viewpoint framed directly beside glowing jellyfish, anemones, and luminous corals
    private val closeUpViewpoint = Viewpoint(
        id = 7,
        titleEn = "Bioluminescent Reef Close-Up",
        titleZh = "发光水母与珊瑚特写",
        subtitleZh = "近距离观赏律动发光水母、荧光海葵与脉络珊瑚",
        position = Vec3(-51.0f, -39.6f, -15.2f),
        lookAt = Vec3(-56.6f, -38.6f, -8.8f),
    )

    // ------------------------------------------------------------------ SDK callbacks (background / UI threads)

    fun onRawControllerAction(action: ControllerActionData) {
        val l = action.left
        val r = action.right
        actionLatch.onRawAction(
            nowNanos = SystemClock.elapsedRealtimeNanos(),
            lx = l.thumbstickValue.x,
            ly = l.thumbstickValue.y,
            lTriggerVal = l.triggerValue,
            lTriggerPressed = l.triggerPressed,
            lGripVal = l.gripValue,
            lGripPressed = l.gripPressed,
            xPressed = l.xButtonPressed,
            yPressed = l.yButtonPressed,
            lStickPressed = l.thumbstickPressed,
            rx = r.thumbstickValue.x,
            ry = r.thumbstickValue.y,
            rTriggerVal = r.triggerValue,
            rTriggerPressed = r.triggerPressed,
            rGripVal = r.gripValue,
            rGripPressed = r.gripPressed,
            aPressed = r.aButtonPressed,
            bPressed = r.bButtonPressed,
            rStickPressed = r.thumbstickPressed,
        )
    }

    fun onHmdData(data: HMDTrackingData) {
        val p = data.hmdPose.position
        val r = data.hmdPose.rotation
        val isDummyOrigin = abs(p.x) < 1e-5f && abs(p.y) < 1e-5f && abs(p.z) < 1e-5f &&
            abs(r.x) < 1e-5f && abs(r.y) < 1e-5f && abs(r.z) < 1e-5f && abs(r.w - 1f) < 1e-4f
        if (!isDummyOrigin && p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) {
            hmdRealPoseReceived = true
        }
    }

    fun onPauseLifecycle() {
        paused = true
        actionLatch.reset()
        pendingActions.add {
            actionMapper.reset()
            physics.stopVelocity()
            physics.setTourEnabled(false)
            song.suspendMovement()
            handTracker.reset()
            haptics.reset()
            if (simMode == AppMode.DIVING) openMenuInternal()
            wasBoosting = false
        }
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Lifecycle ON_PAUSE: cleared controller latches and paused motion")
    }

    fun onResumeLifecycle() {
        paused = false
        actionLatch.reset()
        pendingActions.add {
            actionMapper.reset()
            lastUpdateNs = 0L
            recenterInternal(realignPanels = true)
        }
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Lifecycle ON_RESUME: cleared controller latches and scheduled recenter")
    }

    fun onSystemRecenter() {
        pendingActions.add {
            recenterInternal(realignPanels = true)
            flashInternal("系统空间已重新居中")
            if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "System recenter event applied")
        }
    }

    fun onSystemBack() {
        pendingActions.add {
            val cmds = ArrayList<ControllerCommand>(2)
            if (actionMapper.handleSystemBack(simMode, simHasDivedBefore, cmds)) {
                for (c in cmds) {
                    executeCommand(c)
                }
                if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "System Back handled -> ${cmds.joinToString()}")
            }
        }
    }

    // ------------------------------------------------------------------ scene lifecycle

    fun onLoadProgress(progress: SceneLoadProgress) {
        mainHandler.post {
            ui.loadingText = progress.stageText
            ui.loadingProgress = progress.fraction
        }
    }

    fun onSceneReady(handle: AbyssalSceneHandle) {
        val builtVps = Viewpoints.buildAll(handle.worldMeta)
        pendingActions.add {
            sceneHandle = handle
            viewpoints = builtVps
            SceneUpdater.reset()
            physics = SwimPhysics(builtVps.first(), handle.collisionField)
            sonarSystem.configureWorldMeta(handle.worldMeta)
            sonarSystem.reset()
            handTracker.reset()
            actionMapper.reset()
            haptics.reset()
            handle.applyDetailTier(simDetailTier)
            simMode = AppMode.MENU
            simCurrentVpIndex = 0
            simCloseUpActive = false
            recenterInternal(realignPanels = true)
            syncUiToMain(handle)
        }
        mainHandler.post {
            ui.viewpoints = builtVps
            ui.currentVpIndex = 0
            ui.mode = AppMode.MENU
            ui.loadingProgress = 1f
            ui.loadingText = "Abyssal Garden ready"
            ui.stats = ui.stats.copy(
                entityCount = handle.totalEntities,
                vertexCount = handle.totalVertices,
                loadTimeMs = handle.loadTimeMs,
            )
        }
        if (DEBUG_DIAGNOSTICS) Log.i(
            TAG,
            "Ready: loadMs=${handle.loadTimeMs} entities=${handle.totalEntities} " +
                "verts=${handle.totalVertices} tris=${handle.totalTriangles}",
        )
    }

    fun onDisposeScene() {
        pendingActions.clear()
        actionLatch.reset()
        sceneHandle?.close()
        sceneHandle = null
        controllers = null
        hmd = null
        haptic = null
        menuPanel = null
        hudPanel = null
        menuShown = null
        hudShown = null
        hmdRealPoseReceived = false
        paused = false
        anchored = false
        anchorWaitSec = 0f
        elapsedSec = 0f
        lastUpdateNs = 0L
        whaleTime = 0f
        song.leave()
        lastLeftOnline = false
        lastRightOnline = false
        if (DEBUG_DIAGNOSTICS) {
            intervalCount = 0
            logFrames = false
            transition = null
            lastStage = WhaleSong.Stage.FREE
            lastCtrlState = null
            lastCtrlSupport = null
            inputLogAccum = 0f
            logAccum = 0f
        }
        wasBoosting = false
        simMode = AppMode.LOADING
        simHasDivedBefore = false
        simHudHidden = false
        simCloseUpActive = false
        simCurrentVpIndex = 0
        simShowKeyGuide = false
        lastPlacedPanelPos = Vec3(Float.NaN, Float.NaN, Float.NaN)
        lastPlacedPanelYaw = Float.NaN
        handTracker.reset()
        actionMapper.reset()
        sonarSystem.reset()
        haptics.reset()
        audio?.updateProximityAudio(0f, 0f, 0f, 0f, 0f, 0f)
        mainHandler.post {
            ui.mode = AppMode.LOADING
            ui.songHint = ""
            ui.songStage = WhaleSong.Stage.FREE
            ui.loadingProgress = 0.04f
            ui.loadingText = "Preparing dive…"
            ui.toast = ""
            ui.leftConnected = false
            ui.rightConnected = false
            ui.showKeyGuide = false
        }
    }

    // ------------------------------------------------------------------ public thread-safe actions (UI / DebugCmd)

    fun diveIn() {
        pendingActions.add { diveInInternal() }
    }

    fun openMenu() {
        pendingActions.add { openMenuInternal() }
    }

    fun selectViewpoint(id: Int) {
        pendingActions.add { selectViewpointInternal(id) }
    }

    fun nextViewpoint() {
        pendingActions.add { cycleViewpointOrCloseUpInternal() }
    }

    fun jumpToCreatureCloseUp() {
        pendingActions.add { jumpToCreatureCloseUpInternal() }
    }

    fun toggleTour() {
        pendingActions.add { toggleTourInternal() }
    }

    fun toggleMute() {
        pendingActions.add { toggleMuteInternal() }
    }

    fun toggleStats() {
        pendingActions.add { toggleStatsInternal() }
    }

    fun toggleKeyGuide() {
        pendingActions.add {
            simShowKeyGuide = !simShowKeyGuide
            haptics.triggerUiConfirm(ControllerSide.RIGHT)
            flashInternal(if (simShowKeyGuide) "已展开手柄键位速查" else "已切回视角快捷栏")
            syncUiToMain(sceneHandle)
        }
    }

    fun toggleHudHidden() {
        pendingActions.add { setHudHiddenInternal(!simHudHidden) }
    }

    fun setHudHidden(hidden: Boolean) {
        pendingActions.add { setHudHiddenInternal(hidden) }
    }

    fun setDetailTier(tier: DetailTier) {
        pendingActions.add {
            simDetailTier = tier
            sceneHandle?.applyDetailTier(tier)
            haptics.triggerUiConfirm(ControllerSide.RIGHT)
            flashInternal("画质档位：${tier.label}")
            if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: setDetailTier tier=$tier")
            syncUiToMain(sceneHandle)
        }
    }

    fun cycleTurnMode() {
        pendingActions.add { toggleTurnModeInternal() }
    }

    fun cycleSteerMode() {
        pendingActions.add { toggleSteerModeInternal() }
    }

    fun cycleTorchMode() {
        pendingActions.add { toggleTorchModeInternal() }
    }

    fun startSong(singleHand: Boolean) {
        pendingActions.add {
            if (simMode == AppMode.LOADING) return@add
            selectViewpointInternal(1)
            sonarSystem.reset()
            song.start(singleHand)
            whaleTime = song.whaleTime
            simHudHidden = false
            simShowKeyGuide = false
            syncUiToMain(sceneHandle)
        }
    }

    fun leaveSong() {
        pendingActions.add {
            song.leave()
            physics.stopVelocity()
            diveInInternal()
        }
    }

    fun toggleGlide() {
        pendingActions.add {
            if (simMode == AppMode.DIVING) {
                song.toggleFollow(currentEye())
                if (!song.following) physics.stopVelocity()
                if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Glide ${song.following} stage=${song.stage}")
            }
        }
    }

    fun toggleSlow() {
        pendingActions.add {
            physics.slowSwim = !physics.slowSwim
            syncUiToMain(sceneHandle)
        }
    }

    fun toggleDirected() {
        pendingActions.add {
            physics.guidedYaw = !physics.guidedYaw
            syncUiToMain(sceneHandle)
        }
    }

    fun triggerSonar(side: ControllerSide = ControllerSide.RIGHT) {
        pendingActions.add { fireSonarInternal(side) }
    }

    fun debugScene(name: String) {
        if (!DEBUG_DIAGNOSTICS) return
        pendingActions.add {
            // Kotlin can emit the synthetic lambda even if its enqueue site is folded away.
            if (!DEBUG_DIAGNOSTICS) return@add
            if (name == "cost" || name == "range") {
                if (canStudy() && logFrames) {
                    sceneHandle?.study?.begin(name == "range", computeHeadBasisInGarden(currentTransform()).first)
                }
                return@add
            }
            sceneHandle?.study?.cancel()
            logFrames = true
            transition = Transition(name, SystemClock.elapsedRealtimeNanos())
            val yaw = viewpoints.first().yaw
            val head = Vec3(kotlin.math.sin(yaw), 0f, -kotlin.math.cos(yaw))
            val bell = sceneHandle?.worldMeta?.bells?.firstOrNull() ?: WhaleSong.second
            val p = bell - head * 1.92f - Vec3(0f,0.39f,0f)
            val target = Viewpoints.SHIPWRECK_POSITION
            if (name == "turn" && simMode == AppMode.DIVING) {
                val pose = tourSpline.sampleAtTime(28f)
                physics.jumpToViewpoint(Viewpoint(11, name, "巡游", "", pose.position,
                    pose.position + Vec3(kotlin.math.sin(pose.yaw), 0f, -kotlin.math.cos(pose.yaw))))
                physics.guidedYaw = true
                physics.setTourEnabled(true, 28f)
                recenterInternal(true)
            }
            val probe = when (name) {
                "near" -> Viewpoint(7, name, "近伞", "", p, p + head)
                "roots" -> {
                    val eye = bell - head * 2.55f - Vec3(0f,1.58f,0f)
                    Viewpoint(13, name, "伞缘须根", "", eye, eye + head)
                }
                "whale" -> {
                    whaleTime = 10f
                    val whale = LeviathanOrbit.evaluate(13f).position
                    Viewpoint(8, name, "鲸腹", "", whale + Vec3(19f, -5f, -2f), whale)
                }
                "ship" -> Viewpoint(9, name, "舱门", "",
                    target + Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3(0f,-0.42f,12f)), WhaleSong.ship(5.5f))
                "hold" -> Viewpoint(10, name, "共鸣舱", "",
                    target + Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3(0f,-1.28f,2.4f)), WhaleSong.ship(-1.38f))
                "base" -> Viewpoint(14, name, "铜灯底座", "",
                    target + Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3(0f,-2.65f,2.65f)), WhaleSong.ship(-1.38f))
                "muzzle" -> {
                    whaleTime = 10f
                    val pose = LeviathanOrbit.evaluate(12.7f)
                    val face = pose.position + pose.rotation.rotate(Vec3(0f,0f,9f))
                    Viewpoint(12, name, "鲸吻", "", face + pose.rotation.rotate(Vec3(9.6f,-2.9f,1f)), face)
                }
                else -> null
            }
            if (probe != null && simMode == AppMode.DIVING) {
                physics.jumpToViewpoint(probe)
                recenterInternal(true)
            }
            Log.i(TAG, "Probe $name mode=$simMode tier=$simDetailTier")
        }
    }

    fun recenter() {
        pendingActions.add {
            recenterInternal(realignPanels = true)
            haptics.triggerUiConfirm(ControllerSide.RIGHT)
            flashInternal("已重新居中视角与面板")
        }
    }

    // ------------------------------------------------------------------ internal actions (tick thread only)

    private fun diveInInternal() {
        if (simMode == AppMode.LOADING) return
        simMode = AppMode.DIVING
        simHasDivedBefore = true
        simHudHidden = false
        recenterInternal(realignPanels = true)
        audio?.setMuted(simMuted)
        haptics.triggerTransition()
        flashInternal("潜入深海 · 扳机/A 声呐 · 握把冲刺 · B 隐显面板")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: diveIn vp=${viewpoints.getOrElse(simCurrentVpIndex) { viewpoints.first() }.id}")
        syncUiToMain(sceneHandle)
    }

    private fun openMenuInternal() {
        if (simMode == AppMode.LOADING) return
        simMode = AppMode.MENU
        simHudHidden = false
        physics.stopVelocity()
        song.suspendMovement()
        alignPanelsToCurrentHmd()
        haptics.triggerUiConfirm(ControllerSide.LEFT)
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: openMenu")
        syncUiToMain(sceneHandle)
    }

    private fun toggleMenuInternal() {
        if (simMode == AppMode.DIVING) {
            openMenuInternal()
        } else if (simMode == AppMode.MENU && simHasDivedBefore) {
            diveInInternal()
        }
    }

    private fun selectViewpointInternal(id: Int) {
        if (simMode == AppMode.LOADING) return
        if (song.active) song.leave() else song.suspendMovement()
        val idx = (id - 1).coerceIn(0, viewpoints.lastIndex)
        val vp = viewpoints[idx]
        physics.jumpToViewpoint(vp)
        simCurrentVpIndex = idx
        simCloseUpActive = false
        if (simMode == AppMode.MENU) {
            simMode = AppMode.DIVING
            simHasDivedBefore = true
            audio?.setMuted(simMuted)
        }
        recenterInternal(realignPanels = true)
        haptics.triggerTransition()
        flashInternal("视角 ${vp.id} · ${vp.titleZh}")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: selectViewpoint id=${vp.id} (${vp.titleEn})")
        syncUiToMain(sceneHandle)
    }

    private fun cycleViewpointOrCloseUpInternal() {
        if (simMode == AppMode.LOADING) return
        val targetId = Viewpoints.nextCycleId(simCurrentVpIndex, simCloseUpActive, viewpoints.size)
        if (targetId == Viewpoints.CLOSE_UP_ID) {
            jumpToCreatureCloseUpInternal()
        } else {
            selectViewpointInternal(targetId)
        }
    }

    private fun jumpToCreatureCloseUpInternal() {
        if (simMode == AppMode.LOADING) return
        if (song.active) song.leave() else song.suspendMovement()
        physics.jumpToViewpoint(closeUpViewpoint)
        simCloseUpActive = true
        if (simMode == AppMode.MENU) {
            simMode = AppMode.DIVING
            simHasDivedBefore = true
            audio?.setMuted(simMuted)
        }
        recenterInternal(realignPanels = true)
        haptics.triggerTransition()
        flashInternal("生物特写 · 发光水母 / 荧光珊瑚 / 海葵")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: jumpToCreatureCloseUp")
        syncUiToMain(sceneHandle)
    }

    private fun toggleTourInternal() {
        if (simMode == AppMode.LOADING) return
        if (song.active) song.leave() else song.suspendMovement()
        val active = physics.toggleTour()
        simCloseUpActive = false
        if (active && simMode == AppMode.MENU) {
            simMode = AppMode.DIVING
            simHasDivedBefore = true
            simHudHidden = false
            audio?.setMuted(simMuted)
            recenterInternal(realignPanels = true)
        }
        haptics.triggerUiConfirm(ControllerSide.LEFT)
        flashInternal(if (active) "开启 60 秒深海全景巡游" else "已切换回自由潜游")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: toggleTour active=$active")
        syncUiToMain(sceneHandle)
    }

    private fun toggleMuteInternal() {
        simMuted = !simMuted
        audio?.setMuted(simMuted)
        haptics.triggerUiConfirm(ControllerSide.LEFT)
        flashInternal(if (simMuted) "水下声景已静音" else "水下声景已开启")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: toggleMute muted=$simMuted")
        syncUiToMain(sceneHandle)
    }

    private fun toggleStatsInternal() {
        simShowStats = !simShowStats
        haptics.triggerUiConfirm(ControllerSide.RIGHT)
        flashInternal(if (simShowStats) "已开启性能统计" else "已关闭性能统计")
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: toggleStats showStats=$simShowStats")
        syncUiToMain(sceneHandle)
    }

    private fun setHudHiddenInternal(hidden: Boolean) {
        if (simMode == AppMode.LOADING) return
        simHudHidden = hidden
        if (!hidden) {
            alignPanelsToCurrentHmd()
            flashInternal("已显示深海控制栏")
        }
        haptics.triggerUiConfirm(ControllerSide.RIGHT)
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Action: setHudHidden hidden=$hidden")
        syncUiToMain(sceneHandle)
    }

    private fun toggleTurnModeInternal() {
        simTurnMode = simTurnMode.next()
        haptics.triggerUiConfirm(ControllerSide.RIGHT)
        flashInternal("转向模式：${simTurnMode.labelZh}")
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Action: turnMode=$simTurnMode")
        syncUiToMain(sceneHandle)
    }

    private fun toggleSteerModeInternal() {
        simSteerMode = simSteerMode.next()
        haptics.triggerUiConfirm(ControllerSide.LEFT)
        flashInternal("游动导向：${simSteerMode.labelZh}")
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Action: steerMode=$simSteerMode")
        syncUiToMain(sceneHandle)
    }

    private fun toggleTorchModeInternal() {
        simTorchMode = simTorchMode.next()
        haptics.triggerUiConfirm(ControllerSide.RIGHT)
        flashInternal("深海探灯：${simTorchMode.labelZh}")
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Action: torchMode=$simTorchMode")
        syncUiToMain(sceneHandle)
    }

    private fun currentEye(): Vec3 =
        currentTransform().stageToGardenPos(readRealHmdPosition() ?: anchorPos)

    private fun fireSonarInternal(side: ControllerSide) {
        if (simMode != AppMode.DIVING || paused) return
        if (song.stage == WhaleSong.Stage.LISTEN) return
        if (song.stage == WhaleSong.Stage.REPLY) {
            val eye = currentEye()
            song.tap(side, eye)?.let { playCue(it, eye, computeHeadBasisInGarden(currentTransform()).second) }
            return
        }
        val handState = if (side == ControllerSide.LEFT) handTracker.left else handTracker.right
        val originGarden = if (handState.trackingActive && handState.visibilityAlpha > 0.05f) {
            handState.gardenTipPos
        } else {
            val headFwd = computeHeadBasisInGarden(currentTransform()).first
            currentEye() + headFwd * 0.65f
        }
        val launched = sonarSystem.trigger(
            side = side,
            originGarden = originGarden,
            inVioletZone = physics.violetZone > 0.35f,
        )
        if (!launched) return
        song.probe(currentEye())

        val pan = if (side == ControllerSide.LEFT) -0.35f else 0.35f
        audio?.triggerSonar(pan = pan, highPitch = side == ControllerSide.RIGHT)
        haptics.triggerSonarLaunch(side)
        flashInternal(if (side == ControllerSide.LEFT) "左手发射青蓝生物声呐" else "右手发射深海生物声呐")
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Sonar launched: side=$side")
    }

    private fun playCue(cue: WhaleSong.Cue, eye: Vec3, right: Vec3) {
        val source = when (cue) {
            WhaleSong.Cue.WHALE -> SceneUpdater.liveLeviathanPosition
            WhaleSong.Cue.BEARING -> WhaleSong.hold
            WhaleSong.Cue.LOW, WhaleSong.Cue.HIGH -> WhaleSong.lamps +
                Viewpoints.SHIPWRECK_ROTATION.rotate(Vec3((song.beat-2)*1.12f, .05f, 0f))
            else -> WhaleSong.lamps
        }
        val pan = SonarSystem.panOf(source, eye, right)
        when (cue) {
            WhaleSong.Cue.WHALE -> audio?.triggerLeviathanCall(pan, true)
            WhaleSong.Cue.BEARING -> audio?.triggerEcho(pan, true)
            WhaleSong.Cue.LOW, WhaleSong.Cue.HIGH -> {
                val high = cue == WhaleSong.Cue.HIGH
                audio?.playNote(high, pan)
                haptics.triggerSonarEcho(if (high) ControllerSide.RIGHT else ControllerSide.LEFT)
            }
            WhaleSong.Cue.AGAIN -> audio?.triggerReefBump(0.65f)
            WhaleSong.Cue.COMPLETE -> {
                audio?.triggerLeviathanCall(pan, true)
                haptics.triggerTransition()
            }
        }
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Song cue=$cue stage=${song.stage} beat=${song.beat}")
    }

    private fun recenterInternal(realignPanels: Boolean) {
        anchored = false
        anchorWaitSec = 0f
        if (realignPanels) {
            alignPanelsToCurrentHmd()
        }
    }

    private fun executeCommand(cmd: ControllerCommand) {
        if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Command: $cmd mode=$simMode")
        when (cmd) {
            ControllerCommand.DiveIn -> diveInInternal()
            ControllerCommand.ToggleMenu -> toggleMenuInternal()
            ControllerCommand.ToggleHud -> setHudHiddenInternal(!simHudHidden)
            ControllerCommand.CycleViewpointOrCloseUp -> cycleViewpointOrCloseUpInternal()
            ControllerCommand.ToggleTour -> toggleTourInternal()
            ControllerCommand.ToggleMute -> toggleMuteInternal()
            ControllerCommand.Recenter -> {
                recenterInternal(realignPanels = true)
                haptics.triggerUiConfirm(ControllerSide.RIGHT)
                flashInternal("已重新居中视角与面板")
            }
            ControllerCommand.ToggleSteerMode -> toggleSteerModeInternal()
            ControllerCommand.ToggleTurnMode -> toggleTurnModeInternal()
            is ControllerCommand.FireSonar -> fireSonarInternal(cmd.side)
            is ControllerCommand.SnapTurnTick -> haptics.triggerSnapTurn()
        }
    }

    // ------------------------------------------------------------------ per-frame ECS tick

    private fun canStudy() = !paused && simMode == AppMode.DIVING && simHudHidden &&
        simCurrentVpIndex == 0 && !simCloseUpActive && simDetailTier == DetailTier.HIGH &&
        !physics.tourActive && !song.active && physics.speed < .01f &&
        (physics.position - viewpoints.first().position).lengthSq() < .01f

    fun tick(rawDt: Float) {
        val studyStart = if (DEBUG_DIAGNOSTICS && sceneHandle?.study?.running == true) SystemClock.elapsedRealtimeNanos() else 0L
        val safeRawDt = if (rawDt.isFinite() && rawDt > 0f) rawDt else 0.0139f
        val dt = clamp(safeRawDt, 0.001f, 0.05f)

        drainPendingActions()
        if (!anchored) tryAnchor(dt)
        placePanels()

        val handle = sceneHandle ?: return
        val interval = recordInterval(SystemClock.elapsedRealtimeNanos())
        if (!paused) {
            elapsedSec += dt
            if (!song.active) whaleTime += dt
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            val curXf = currentTransform()

            // 1. Collect controller poses & latched button/stick snapshots
            populateFrameInput(nowNanos)
            handTracker.update(dt, frameInput, curXf)
            if (simMode == AppMode.DIVING && (lastLeftOnline || lastRightOnline) &&
                !handTracker.left.trackingActive && !handTracker.right.trackingActive
            ) {
                physics.setTourEnabled(false)
                openMenuInternal()
            }

            // 2. Map controller inputs into SwimInput & discrete commands
            val preferredHand = if (handTracker.right.trackingActive || !handTracker.left.trackingActive) {
                ControllerSide.RIGHT
            } else {
                ControllerSide.LEFT
            }
            val swimInput = actionMapper.process(
                dtSec = dt,
                frame = frameInput,
                mode = simMode,
                hasDivedBefore = simHasDivedBefore,
                turnMode = simTurnMode,
                preferredSonarHand = preferredHand,
                outCommands = frameCommands,
            )
            for (i in frameCommands.indices) {
                executeCommand(frameCommands[i])
            }

            // 3. Determine steering basis (Left-Hand pointing or HMD Gaze, zero 1-frame lag)
            val updatedXf = currentTransform()
            val (headFwd, headRight) = computeHeadBasisInGarden(updatedXf)
            val useLeftSteer = simSteerMode == SteerMode.LEFT_HAND &&
                handTracker.left.trackingActive &&
                handTracker.left.visibilityAlpha > 0.1f
            val steerFwd = if (useLeftSteer) handTracker.left.gardenSteerForward else headFwd
            val steerRight = if (useLeftSteer) handTracker.left.gardenSteerRight else headRight

            // 4. Advance underwater swimming physics & collision
            if (simMode == AppMode.DIVING) {
                // Physics tracks the room centre. Guidance and collision need the actual eye.
                val roomDelta = (readRealHmdPosition() ?: anchorPos) - anchorPos
                val beforeOffset = updatedXf.stageToGardenDir(roomDelta)
                val yawBefore = if (DEBUG_DIAGNOSTICS) physics.gardenYaw else 0f
                val wasBlocked = physics.tourBlocked
                physics.step(
                    dtSec = dt,
                    input = swimInput,
                    steerForwardGarden = steerFwd,
                    spline = tourSpline,
                    steerRightGarden = steerRight,
                    assistedVelocity = song.assistedVelocity(physics.position + beforeOffset, swimInput),
                    trackedOffset = beforeOffset,
                )
                if (DEBUG_DIAGNOSTICS && logFrames && physics.tourActive && physics.tourTimeSec in 30f..34f) {
                    val deltaYaw = wrapAngle(physics.gardenYaw-yawBefore)
                    Log.i(TAG, "TurnSample t=${physics.tourTimeSec} dt=$dt dyaw=$deltaYaw")
                }
                if (physics.tourBlocked && !wasBlocked) {
                    flashInternal("巡游受阻 · 回到原位继续，或用摇杆接管")
                }
                if (physics.tourCancelledByInputThisStep) {
                    haptics.triggerUiConfirm(ControllerSide.LEFT)
                    flashInternal("已接管自由潜游")
                }
            }

            // 5. Advance sonar waves & creature acoustic echo responses (including Abyssal Leviathan!)
            val eye = currentEye()
            val (listenerForward, listenerRight) = computeHeadBasisInGarden(currentTransform())
            if (simMode == AppMode.DIVING) {
                val leaving = DEBUG_DIAGNOSTICS && song.stage == WhaleSong.Stage.BLOOM && song.following
                val cue = song.step(if (interval > 0) interval else dt, eye)
                if (DEBUG_DIAGNOSTICS && leaving && !song.following && logFrames) Log.i(TAG, "Song hatch cleared")
                if (song.active) whaleTime = song.whaleTime
                SceneUpdater.sample(elapsedSec, whaleTime, dt, sonarSystem)
                cue?.let { playCue(it, eye, listenerRight) }
                if (DEBUG_DIAGNOSTICS && song.stage != lastStage) {
                    lastStage = song.stage
                    Log.i(TAG, "Song stage=$lastStage assisted=${song.assisted} mistakes=${song.mistakes}")
                }
            } else {
                SceneUpdater.sample(elapsedSec, whaleTime, dt, sonarSystem)
            }
            sonarSystem.step(
                dtSec = dt,
                mantaPositions = SceneUpdater.liveMantaPositions,
                outEchoes = frameEchoes,
                leviathanPosition = SceneUpdater.liveLeviathanPosition,
                listener = eye,
                right = listenerRight,
                field = handle.collisionField,
            )
            for (i in frameEchoes.indices) {
                val echo = frameEchoes[i]
                if (DEBUG_DIAGNOSTICS && logFrames) Log.i(INPUT_TAG, "Echo $echo")
                haptics.triggerSonarEcho(echo.sourceSide)
                when (echo.kind) {
                    SonarEchoKind.LEVIATHAN -> {
                        audio?.triggerLeviathanCall(pan = echo.pan, isSonarResponse = true)
                        flashInternal("声呐共振 · 深海幽灵巨鲸流光回应")
                    }
                    SonarEchoKind.MANTA -> {
                        audio?.triggerEcho(pan = echo.pan, isManta = true)
                        flashInternal("声呐共振 · 巨型蝠鲼优雅回应")
                    }
                    SonarEchoKind.JELLYFISH -> {
                        audio?.triggerEcho(pan = echo.pan, isManta = false)
                        flashInternal("声呐共振 · 唤醒发光水母群")
                    }
                }
            }

            // 6. Trigger propulsion surge, reef contact bump & continuous haptic choreography
            val boostingNow = simMode == AppMode.DIVING && swimInput.boost && swimInput.boostAmount > 0.12f
            if (boostingNow && !wasBoosting) {
                audio?.triggerBoostSurge()
            }
            wasBoosting = boostingNow

            if (simMode == AppMode.DIVING && physics.lastCollisionStrength > 0.18f) {
                audio?.triggerReefBump(physics.lastCollisionStrength)
                haptics.triggerReefBump(physics.lastCollisionStrength)
            }

            val lGrip = frameInput.leftButtons.gripPressed || frameInput.leftButtons.gripValue > 0.40f
            val rGrip = frameInput.rightButtons.gripPressed || frameInput.rightButtons.gripValue > 0.40f
            haptics.step(
                dtSec = dt,
                speedMps = physics.speed,
                verticalVelMps = physics.verticalVelocity,
                boostAmount = if (simMode == AppMode.DIVING) swimInput.boostAmount else 0f,
                leftGripping = lGrip,
                rightGripping = rGrip,
                outPulses = frameHaptics,
            )
            dispatchHaptics(frameHaptics)

            // 7. Synchronize ECS world, 6 mantas, dual-hand wisps/torch, sonar shells & all 8 GLSL shaders
            SceneUpdater.updateFrame(
                handle = handle,
                timeSec = elapsedSec,
                camGarden = physics.position,
                eye = eye,
                forward = listenerForward,
                songSignal = song.signal,
                gardenYaw = physics.gardenYaw,
                anchorPos = anchorPos,
                anchorYaw = anchorYaw,
                detailTier = simDetailTier,
                mode = simMode,
                steerMode = simSteerMode,
                torchMode = simTorchMode,
                handTracker = handTracker,
                sonarSystem = sonarSystem,
                swimVelocityGarden = physics.velocity,
                boostAmount = if (simMode == AppMode.DIVING) swimInput.boostAmount else 0f,
                torchFocusLeft = actionMapper.torchFocusLeft,
                torchFocusRight = actionMapper.torchFocusRight,
            )

            if (DEBUG_DIAGNOSTICS && logFrames) measureTransition(handle)

            // 8. Drive procedural stereo audio engine + spatial creature/vent proximity soundscapes
            LeviathanOrbit.evaluateSingleProximity(
                source = SceneUpdater.liveLeviathanPosition,
                listenerPos = eye,
                listenerRight = listenerRight,
                nearDist = 12f,
                farDist = 58f,
                out = levProx,
            )
            LeviathanOrbit.evaluateNearestProximity(
                sources = handle.worldMeta.vents,
                listenerPos = eye,
                listenerRight = listenerRight,
                nearDist = 3f,
                farDist = 20f,
                out = ventProx,
            )
            LeviathanOrbit.evaluateNearestProximity(
                sources = sonarSystem.jellyfishPositions,
                listenerPos = eye,
                listenerRight = listenerRight,
                nearDist = 1.8f,
                farDist = 10.5f,
                out = jellyProx,
            )
            audio?.updateMotion(
                swimSpeed = physics.speed,
                depthY = physics.position.y,
                verticalVel = physics.verticalVelocity,
                boost01 = if (simMode == AppMode.DIVING) swimInput.boostAmount else 0f,
            )
            audio?.updateProximityAudio(
                leviathanProx01 = levProx.proximity01,
                leviathanPan = levProx.pan,
                ventProx01 = ventProx.proximity01,
                ventPan = ventProx.pan,
                jellyProx01 = jellyProx.proximity01,
                jellyPan = jellyProx.pan,
            )

            // Keep the previous tracking flags for the next tick's disconnect check in both variants.
            if (DEBUG_DIAGNOSTICS) logInputDiagnostics(dt, swimInput)
            lastLeftOnline = handTracker.left.trackingActive
            lastRightOnline = handTracker.right.trackingActive
        }

        if (!paused && interval > 0f) updateStatsAndUi(interval, dt, handle)
        if (DEBUG_DIAGNOSTICS && studyStart != 0L) handle.study?.let {
            if (canStudy()) {
                it.finishTick(studyStart, currentEye(), computeHeadBasisInGarden(currentTransform()).first)
            } else {
                it.cancel()
            }
        }
    }

    private fun drainPendingActions() {
        while (true) {
            val action = pendingActions.poll() ?: break
            runCatching { action() }.onFailure { Log.w(TAG, "Queued action failed") }
        }
    }

    private fun populateFrameInput(nowNanos: Long) {
        actionLatch.drainInto(nowNanos, frameInput)

        val hmdPos = readRealHmdPosition()
        if (hmdPos != null) {
            frameInput.hmdPosStage = hmdPos
        } else {
            frameInput.hmdPosStage = anchorPos
        }

        val tracking = controllers?.latestData
        val lPose = tracking?.left
        if (lPose != null) {
            frameInput.leftPose.set(
                valid = true,
                px = lPose.position.x, py = lPose.position.y, pz = lPose.position.z,
                qx = lPose.rotation.x, qy = lPose.rotation.y, qz = lPose.rotation.z, qw = lPose.rotation.w,
            )
        } else {
            frameInput.leftPose.clear()
        }

        val rPose = tracking?.right
        if (rPose != null) {
            frameInput.rightPose.set(
                valid = true,
                px = rPose.position.x, py = rPose.position.y, pz = rPose.position.z,
                qx = rPose.rotation.x, qy = rPose.rotation.y, qz = rPose.rotation.z, qw = rPose.rotation.w,
            )
        } else {
            frameInput.rightPose.clear()
        }
    }

    private fun currentTransform(): WorldStageTransform = WorldStageTransform.fromCamera(
        physics.position,
        physics.gardenYaw,
        anchorPos,
        anchorYaw,
    )

    private fun readRealHmdPosition(): Vec3? {
        if (!hmdRealPoseReceived) return null
        val p = hmd?.latestData?.hmdPose?.position ?: return null
        val v = Vec3(p.x, p.y, p.z)
        return if (v.isFinite() && v.lengthSq() > 1e-6f) v else null
    }

    private fun readRealHmdHorizontalYaw(): Pair<Vec3, Float>? {
        if (!hmdRealPoseReceived) return null
        val pose = hmd?.latestData?.hmdPose ?: return null
        val p = pose.position
        val r = pose.rotation
        val pos = Vec3(p.x, p.y, p.z)
        val q = Quat(r.x, r.y, r.z, r.w)
        if (!pos.isFinite() || pos.lengthSq() <= 1e-6f || !q.isValidFinite()) return null
        val f = q.normalized().rotate(Vec3.FORWARD)
        val flat = sqrt(f.x * f.x + f.z * f.z)
        if (flat <= 1e-3f) return null
        val yaw = atan2(-f.x / flat, -f.z / flat)
        return pos to safeFinite(yaw)
    }

    private fun tryAnchor(dt: Float) {
        anchorWaitSec += dt
        val realHmd = readRealHmdHorizontalYaw()
        if (realHmd != null) {
            anchorPos = realHmd.first
            anchorYaw = realHmd.second
            panelPos = anchorPos
            panelYaw = anchorYaw
            anchored = true
            if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Anchored real HMD")
            return
        }
        // Only fall back after scene is loaded; never lock dummy fallback while HMD is warming up during load
        if (simMode != AppMode.LOADING && anchorWaitSec > 1.8f) {
            anchorPos = Vec3(0f, 1.45f, 0f)
            anchorYaw = 0f
            panelPos = anchorPos
            panelYaw = anchorYaw
            anchored = true
            if (DEBUG_DIAGNOSTICS) Log.i(TAG, "Anchored fallback (no live HMD pose yet)")
        }
    }

    private fun alignPanelsToCurrentHmd() {
        val realHmd = readRealHmdHorizontalYaw()
        if (realHmd != null) {
            panelPos = realHmd.first
            panelYaw = realHmd.second
        } else {
            panelPos = anchorPos
            panelYaw = anchorYaw
        }
    }

    private fun computeHeadBasisInGarden(xf: WorldStageTransform): Pair<Vec3, Vec3> {
        if (hmdRealPoseReceived) {
            val pose = hmd?.latestData?.hmdPose
            if (pose != null) {
                val r = pose.rotation
                val q = Quat(r.x, r.y, r.z, r.w)
                if (q.isValidFinite()) {
                    val normQ = q.normalized()
                    val gardenFwd = xf.stageToGardenDir(normQ.rotate(Vec3.FORWARD))
                    val gardenRight = xf.stageToGardenDir(normQ.rotate(Vec3.RIGHT))
                    if (gardenFwd.isFinite() && gardenFwd.lengthSq() > 1e-4f) {
                        val safeRight = if (gardenRight.isFinite() && gardenRight.lengthSq() > 1e-4f) {
                            gardenRight.normalized()
                        } else {
                            Vec3(kotlin.math.cos(physics.gardenYaw), 0f, kotlin.math.sin(physics.gardenYaw))
                        }
                        return gardenFwd.normalized() to safeRight
                    }
                }
            }
        }
        val fallbackFwd = Vec3(kotlin.math.sin(physics.gardenYaw), 0f, -kotlin.math.cos(physics.gardenYaw))
        val fallbackRight = Vec3(kotlin.math.cos(physics.gardenYaw), 0f, kotlin.math.sin(physics.gardenYaw))
        return fallbackFwd to fallbackRight
    }

    private fun placePanels() {
        val showMenu = simMode == AppMode.LOADING || simMode == AppMode.MENU
        val showHud = simMode == AppMode.DIVING && !simHudHidden

        val poseChanged = lastPlacedPanelYaw != panelYaw ||
            (panelPos - lastPlacedPanelPos).lengthSq() > 1e-6f ||
            menuShown != showMenu ||
            hudShown != showHud

        val yawRot = Quat.axisAngle(Vec3.UP, panelYaw)
        val horizFwd = yawRot.rotate(Vec3.FORWARD)

        menuPanel?.let { panel ->
            if (!panel.valid) return@let
            if (menuShown != showMenu) {
                panel.enabled = showMenu
                menuShown = showMenu
            }
            if (showMenu && poseChanged) {
                val p = panelPos + horizFwd * 1.52f
                val q = yawRot.normalized()
                panel.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(p.x, p.y, p.z))
                    setQuaternion(SQuat(q.x, q.y, q.z, q.w))
                }
            }
        }

        hudPanel?.let { panel ->
            if (!panel.valid) return@let
            if (hudShown != showHud) {
                panel.enabled = showHud
                hudShown = showHud
            }
            if (showHud) {
                val p = panelPos + horizFwd * 1.48f - Vec3.UP * 0.31f
                val tiltUp = Quat.axisAngle(Vec3.RIGHT, 0.17f)
                val q = (yawRot * tiltUp).normalized()
                if (poseChanged) {
                    panel.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(p.x, p.y, p.z))
                        setQuaternion(SQuat(q.x, q.y, q.z, q.w))
                    }
                }
                // Keep pure-math HUD ray-guard bounds synced so pointing at HUD suppresses sonar/torch
                frameInput.hudBounds.setFromTransform(
                    center = p,
                    rotation = q,
                    halfWidth = 0.68f,
                    halfHeight = 0.20f,
                    active = true,
                )
            } else {
                frameInput.hudBounds.clear()
            }
        } ?: frameInput.hudBounds.clear()

        if (poseChanged) {
            lastPlacedPanelPos = panelPos
            lastPlacedPanelYaw = panelYaw
        }
    }

    private fun logInputDiagnostics(dt: Float, swim: SwimInput) {
        if (!DEBUG_DIAGNOSTICS) return
        val ctrl = controllers
        val st = ctrl?.state
        val sup = ctrl?.supportState
        val lOn = handTracker.left.trackingActive
        val rOn = handTracker.right.trackingActive

        if (st != lastCtrlState || sup != lastCtrlSupport || lOn != lastLeftOnline || rOn != lastRightOnline) {
            Log.i(
                INPUT_TAG,
                "Tracking state change: state=$st support=$sup leftOnline=$lOn rightOnline=$rOn " +
                    "callbacks=${frameInput.callbackCount} fresh=${frameInput.actionsFresh}",
            )
            lastCtrlState = st
            lastCtrlSupport = sup
        }

        inputLogAccum += dt
        val anyActivity = abs(swim.forward) > 0.05f || abs(swim.strafe) > 0.05f ||
            abs(swim.vertical) > 0.05f || abs(swim.turnYaw) > 0.05f ||
            abs(swim.snapTurnDeltaRad) > 1e-4f || swim.boost ||
            actionMapper.torchFocusMax > 0.1f
        if (anyActivity && inputLogAccum >= 1.0f) {
            inputLogAccum = 0f
            Log.i(
                INPUT_TAG,
                "Active: mode=$simMode turn=$simTurnMode steer=$simSteerMode L=$lOn R=$rOn " +
                    "fwd=${"%.2f".format(swim.forward)} str=${"%.2f".format(swim.strafe)} " +
                    "vert=${"%.2f".format(swim.vertical)} yaw=${"%.2f".format(swim.turnYaw)} " +
                    "boost=${"%.2f".format(swim.boostAmount)} hudRay=(${frameInput.leftPointingAtHud},${frameInput.rightPointingAtHud}) " +
                    "ageMs=${if (frameInput.actionAgeSec.isFinite()) (frameInput.actionAgeSec * 1000f).toInt() else -1}",
            )
        }
    }

    private fun updateStatsAndUi(rawDt: Float, dt: Float, handle: AbyssalSceneHandle) {
        val ms = rawDt * 1000f
        fpsFrames++
        fpsWindowSec += rawDt
        if (ms > windowWorstMs) windowWorstMs = ms
        lastFrameMs = ms

        if (fpsWindowSec >= 0.5f) {
            lastFps = fpsFrames / fpsWindowSec
            reportedWorstMs = windowWorstMs
            fpsFrames = 0
            fpsWindowSec = 0f
            windowWorstMs = 0f
        }

        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) {
                toastText = ""
            }
        }

        uiRefreshAccum += dt
        if (uiRefreshAccum >= 0.12f) {
            uiRefreshAccum = 0f
            syncUiToMain(handle)
        }

        if (!DEBUG_DIAGNOSTICS) return
        logAccum += dt
        if (logAccum >= 4.0f) {
            logAccum = 0f
            val vpTag = if (simCloseUpActive) "CloseUp" else viewpoints.getOrElse(simCurrentVpIndex) { viewpoints.first() }.id
            Log.i(
                TAG,
                "Heartbeat: mode=$simMode vp=$vpTag fps=${"%.1f".format(lastFps)} frameMs=${"%.1f".format(lastFrameMs)} " +
                    "depth=${"%.1f".format(-physics.position.y)}m speed=${"%.1f".format(physics.speed)} " +
                    "tour=${physics.tourActive} tier=$simDetailTier turn=$simTurnMode steer=$simSteerMode " +
                    "torch=$simTorchMode ctrl=(L:${handTracker.left.trackingActive},R:${handTracker.right.trackingActive}) " +
                    "hudHidden=$simHudHidden cells=${handle.visibility.enabledCells}/${handle.visibility.cells.size} " +
                    "cellTris=${handle.visibility.enabledCellTriangles} tourSec=${physics.tourTimeSec}",
            )
        }
    }

    private fun syncUiToMain(handle: AbyssalSceneHandle?) {
        val m = simMode
        val vpIdx = simCurrentVpIndex
        val tier = simDetailTier
        val turn = simTurnMode
        val steer = simSteerMode
        val torch = simTorchMode
        val tour = physics.tourActive
        val mute = simMuted
        val statsOn = simShowStats
        val keyGuideOn = simShowKeyGuide
        val hidden = simHudHidden
        val dived = simHasDivedBefore
        val lConn = handTracker.left.trackingActive
        val rConn = handTracker.right.trackingActive
        val sReady = when {
            lConn && !rConn -> sonarSystem.isReady(ControllerSide.LEFT)
            rConn && !lConn -> sonarSystem.isReady(ControllerSide.RIGHT)
            else -> sonarSystem.anyReady
        }
        val boostOn = wasBoosting
        val depth = (-physics.position.y).coerceAtLeast(0f)
        val spd = physics.speed
        val violet = physics.violetZone > 0.35f
        val closeUp = simCloseUpActive
        val toastSnap = toastText
        val songStage = song.stage
        val gliding = song.following
        val canExit = songStage == WhaleSong.Stage.BLOOM && song.canExit(currentEye())
        val slow = physics.slowSwim
        val directed = physics.guidedYaw
        val hint = if (songStage == WhaleSong.Stage.FREE) "" else {
            val (forward, right) = computeHeadBasisInGarden(currentTransform())
            song.description(currentEye(), forward, right, sReady)
        }
        val fpsSnap = lastFps
        val msSnap = lastFrameMs
        val worstSnap = maxOf(reportedWorstMs, msSnap)
        val ents = handle?.totalEntities ?: ui.stats.entityCount
        val verts = handle?.totalVertices ?: ui.stats.vertexCount
        val loadMs = handle?.loadTimeMs ?: ui.stats.loadTimeMs

        mainHandler.post {
            ui.mode = m
            ui.currentVpIndex = vpIdx
            ui.detailTier = tier
            ui.turnMode = turn
            ui.steerMode = steer
            ui.torchMode = torch
            ui.tourActive = tour
            ui.muted = mute
            ui.showStats = statsOn
            ui.showKeyGuide = keyGuideOn
            ui.hudHidden = hidden
            ui.hasDivedBefore = dived
            ui.leftConnected = lConn
            ui.rightConnected = rConn
            ui.sonarReady = sReady
            ui.boostActive = boostOn
            ui.depthMeters = depth
            ui.speedMps = spd
            ui.inVioletZone = violet
            ui.closeUpActive = closeUp
            ui.toast = toastSnap
            ui.songStage = songStage
            ui.songHint = hint
            ui.gliding = gliding
            ui.canExitHold = canExit
            ui.slowSwim = slow
            ui.directed = directed
            ui.stats = ui.stats.copy(
                fps = fpsSnap,
                frameMs = msSnap,
                worstFrameMs = worstSnap,
                entityCount = ents,
                vertexCount = verts,
                loadTimeMs = loadMs,
            )
        }
    }

    private fun flashInternal(msg: String) {
        toastText = msg
        toastTimer = 3.2f
    }

    private fun dispatchHaptics(pulses: List<HapticPulse>) {
        if (pulses.isEmpty()) return
        val h = haptic ?: return
        for (i in pulses.indices) {
            val p = pulses[i].clamped()
            val hand = if (p.side == ControllerSide.LEFT) HandController.Left else HandController.Right
            val type = HandControllerHapticType(p.level, p.frequencyHz, p.durationMs)
            mainHandler.post {
                runCatching { h(type, hand) }
            }
        }
    }
}

/** ECS system advancing Abyssal Garden simulation & custom GLSL shader uniforms each frame. */
class AbyssalSystem : System() {
    override fun update(context: SceneUpdateContext) {
        AbyssalController.tick(context.deltaTime)
    }
}
