package com.riba2534.oilpaint3d

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.oilpaint3d.audio.AmbientAudio
import com.riba2534.oilpaint3d.audio.SpatialAudioMath
import com.riba2534.oilpaint3d.interaction.FireStudy
import com.riba2534.oilpaint3d.interaction.StudyStep
import com.riba2534.oilpaint3d.interaction.StudioAction
import com.riba2534.oilpaint3d.oil.CabinSight
import com.riba2534.oilpaint3d.oil.CanvasFrame
import com.riba2534.oilpaint3d.render.StudyRenderer
import com.riba2534.oilpaint3d.interaction.AudioCue
import com.riba2534.oilpaint3d.interaction.DiagnosticTelemetry
import com.riba2534.oilpaint3d.interaction.DualControllerSnapshot
import com.riba2534.oilpaint3d.interaction.HandActionSnapshot
import com.riba2534.oilpaint3d.interaction.HandPoseSnapshot
import com.riba2534.oilpaint3d.interaction.HandSide
import com.riba2534.oilpaint3d.interaction.HapticCommand
import com.riba2534.oilpaint3d.interaction.InteractionCoordinator
import com.riba2534.oilpaint3d.interaction.StagePanelPose
import com.riba2534.oilpaint3d.interaction.StudioPanel
import com.riba2534.oilpaint3d.interaction.TurnMode
import com.riba2534.oilpaint3d.interaction.WandVisualMode
import com.riba2534.oilpaint3d.oil.*
import com.riba2534.oilpaint3d.render.InteractiveFxHost
import com.riba2534.oilpaint3d.render.RawMeshFactory
import com.riba2534.oilpaint3d.render.sdk
import com.riba2534.oilpaint3d.render.transform
import com.riba2534.oilpaint3d.scene.AuroraSceneBuilder
import com.riba2534.oilpaint3d.scene.AutumnSceneBuilder
import com.riba2534.oilpaint3d.scene.BuiltAuroraScene
import com.riba2534.oilpaint3d.scene.BuiltAutumnScene
import com.riba2534.oilpaint3d.scene.SceneHost
import com.riba2534.oilpaint3d.scene.SharedOilMaterials
import com.riba2534.oilpaint3d.scene.WandererBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt

/** Compose-observable UI state for the adaptive studio glass HUD & Mixing Paint overlay. */
class StudioHudState {
    var activeScene by mutableStateOf(SceneId.AURORA)
    var loading by mutableStateOf(true)
    var loadingProgress by mutableFloatStateOf(0.02f)
    var loadingStage by mutableStateOf("Mixing paint · 正在研磨油画颜料")
    internal var panel by mutableStateOf(StudioPanel())
    var stepBackDistance by mutableFloatStateOf(WandererLocomotion.DEFAULT_STEP_BACK)
    var isFirstPerson by mutableStateOf(false)
    var activeViewpointId by mutableStateOf("ridge")
    var viewpoints by mutableStateOf<List<Viewpoint>>(emptyList())
    var turnMode by mutableStateOf(TurnMode.SNAP_30)
    var airBrushEnabled by mutableStateOf(true)
    var leftConnected by mutableStateOf(false)
    var rightConnected by mutableStateOf(false)
    var wandMode by mutableStateOf(WandVisualMode.IDLE)
    var activeBrushStrokes by mutableIntStateOf(0)
    var studying by mutableStateOf(false)
    var task by mutableStateOf(StudyStep.GOLD)
    var goal by mutableStateOf("")
    var progress by mutableStateOf("")
    var message by mutableStateOf("")
    var toast by mutableStateOf("")
}

/**
 * Lock-protected controller action accumulator called on the SDK data-source thread (~90-120Hz)
 * and drained once per ECS frame (~52-87Hz), guaranteeing zero dropped quick button taps.
 */
private class ControllerActionInbox {
    private val lock = Any()
    private var latest: ControllerActionData? = null
    private var lastNanos: Long = 0L

    private var prevA = false
    private var prevB = false
    private var prevX = false
    private var prevY = false
    private var prevL3 = false
    private var prevR3 = false
    private var prevLTrig = false
    private var prevRTrig = false

    private var aEdge = false
    private var bEdge = false
    private var bReleasedEdge = false
    private var xEdge = false
    private var yEdge = false
    private var l3Edge = false
    private var r3Edge = false
    private var lTrigEdge = false
    private var rTrigEdge = false

    fun offer(data: ControllerActionData, nowNanos: Long) {
        synchronized(lock) {
            val l = data.left
            val r = data.right
            val lTrigHigh = l.triggerPressed || l.triggerValue >= 0.55f
            val rTrigHigh = r.triggerPressed || r.triggerValue >= 0.55f

            if (r.aButtonPressed && !prevA) aEdge = true
            if (r.bButtonPressed && !prevB) bEdge = true
            if (!r.bButtonPressed && prevB) bReleasedEdge = true
            if (l.xButtonPressed && !prevX) xEdge = true
            if (l.yButtonPressed && !prevY) yEdge = true
            if (l.thumbstickPressed && !prevL3) l3Edge = true
            if (r.thumbstickPressed && !prevR3) r3Edge = true
            if (lTrigHigh && !prevLTrig) lTrigEdge = true
            if (rTrigHigh && !prevRTrig) rTrigEdge = true

            prevA = r.aButtonPressed
            prevB = r.bButtonPressed
            prevX = l.xButtonPressed
            prevY = l.yButtonPressed
            prevL3 = l.thumbstickPressed
            prevR3 = r.thumbstickPressed
            prevLTrig = lTrigHigh
            prevRTrig = rTrigHigh

            latest = data
            lastNanos = nowNanos
        }
    }

    data class Drained(
        val left: HandActionSnapshot,
        val right: HandActionSnapshot,
        val hasSignal: Boolean,
        val ageSec: Float,
    )

    fun drain(nowNanos: Long): Drained {
        synchronized(lock) {
            val cur = latest ?: return Drained(
                left = HandActionSnapshot(),
                right = HandActionSnapshot(),
                hasSignal = false,
                ageSec = Float.POSITIVE_INFINITY,
            )
            val ageSec = ((nowNanos - lastNanos).coerceAtLeast(0L)) / 1_000_000_000f
            val l = cur.left
            val r = cur.right
            val out = Drained(
                left = toHandAction(l, xEdge = xEdge, yEdge = yEdge, stickClickEdge = l3Edge, triggerEdge = lTrigEdge),
                right = toHandAction(
                    r,
                    aEdge = aEdge,
                    bEdge = bEdge,
                    bReleasedEdge = bReleasedEdge,
                    stickClickEdge = r3Edge,
                    triggerEdge = rTrigEdge,
                ),
                hasSignal = true,
                ageSec = ageSec,
            )
            aEdge = false
            bEdge = false
            bReleasedEdge = false
            xEdge = false
            yEdge = false
            l3Edge = false
            r3Edge = false
            lTrigEdge = false
            rTrigEdge = false
            return out
        }
    }

    fun clear() {
        synchronized(lock) {
            latest = null
            lastNanos = 0L
            prevA = false
            prevB = false
            prevX = false
            prevY = false
            prevL3 = false
            prevR3 = false
            prevLTrig = false
            prevRTrig = false
            aEdge = false
            bEdge = false
            bReleasedEdge = false
            xEdge = false
            yEdge = false
            l3Edge = false
            r3Edge = false
            lTrigEdge = false
            rTrigEdge = false
        }
    }

    private fun toHandAction(
        a: ControllerAction,
        aEdge: Boolean = false,
        bEdge: Boolean = false,
        bReleasedEdge: Boolean = false,
        xEdge: Boolean = false,
        yEdge: Boolean = false,
        stickClickEdge: Boolean = false,
        triggerEdge: Boolean = false,
    ): HandActionSnapshot = HandActionSnapshot(
        stickX = sanitizeFinite(a.thumbstickValue.x),
        stickY = sanitizeFinite(a.thumbstickValue.y),
        triggerValue = sanitizeFinite(a.triggerValue),
        triggerPressed = a.triggerPressed,
        gripValue = sanitizeFinite(a.gripValue),
        gripPressed = a.gripPressed,
        aPressed = a.aButtonPressed,
        bPressed = a.bButtonPressed,
        xPressed = a.xButtonPressed,
        yPressed = a.yButtonPressed,
        stickPressed = a.thumbstickPressed,
        aEdge = aEdge,
        bEdge = bEdge,
        bReleasedEdge = bReleasedEdge,
        xEdge = xEdge,
        yEdge = yEdge,
        stickClickEdge = stickClickEdge,
        triggerEdge = triggerEdge,
    )
}

/**
 * Process-wide controller connecting the PICO Spatial SDK 6.3.4 ECS loop, dual 6DoF controllers + HMD,
 * async scene builder/cache, interactive impasto air-painting & Aurora/Autumn magic FX,
 * thread-safe audio, haptics, and bottom-left adaptive studio glass HUD.
 */
object OilPaintApp {
    private const val TAG = "OilPaint3D"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope = newScope()

    val hud = StudioHudState()
    private val actionInbox = ControllerActionInbox()
    private val coordinator = InteractionCoordinator(
        telemetry = if (BuildConfig.DEBUG) DiagnosticTelemetry { tag, msg ->
            if (BuildConfig.DEBUG) Log.i(tag, msg)
        } else null,
    )

    var controllers: ControllerTrackingProvider? = null
    var hmd: HMDTrackingProvider? = null
    var audio: AmbientAudio? = null
    var haptic: ((HandControllerHapticType, HandController) -> Unit)? = null

    var sceneContainer: Entity? = null
    var controlPanelEntity: Entity? = null
    var reopenPanelEntity: Entity? = null
    var loadingPanelEntity: Entity? = null

    private var sharedMaterials: SharedOilMaterials? = null
    private var auroraScene: BuiltAuroraScene? = null
    private var autumnScene: BuiltAutumnScene? = null
    private var fxHost: InteractiveFxHost? = null
    private var locomotion: WandererLocomotion? = null

    @Volatile private var activeSceneId: SceneId = SceneId.AURORA
    @Volatile private var isLoadingMirror: Boolean = true
    @Volatile private var panel = hud.panel
    private val paused get() = panel.paused
    @Volatile private var lifecyclePaused: Boolean = false
    @Volatile private var containerFocused: Boolean = true
    @Volatile private var anyControllerConnectedMirror: Boolean = false

    // Thread-safe HMD & controller pose caches written by SDK data-source listeners
    @Volatile private var hasRealHmdPose: Boolean = false
    @Volatile private var latestHmdPos: Vec3 = Vec3(0f, 1.45f, 0f)
    @Volatile private var latestHmdRot: Quat = Quat.IDENTITY
    @Volatile private var lastControllerPoseAt = 0L
    @Volatile private var latestCtrlPoses: Pair<HandPoseSnapshot, HandPoseSnapshot> =
        HandPoseSnapshot() to HandPoseSnapshot()

    private val pendingActions = ConcurrentLinkedQueue<() -> Unit>()

    private var anchor = Vec3(0f, 1.45f, 0f)
    private var anchorYaw = 0f
    private var hudYaw = 0f
    private var anchored = false
    private var anchorWait = 0f
    private var warmResumeSettleSec = 0f
    private var lastValidHmdYaw = 0f

    private var simTime = 0f
    private var dynFrame = 0
    private var rayEye: Vec3? = null
    private var snowEye: Vec3? = null
    private var appliedWorldPos: Vec3? = null
    private var appliedWorldRot: Quat? = null
    private var appliedAnchor: Vec3? = null
    private var hudSyncTimer = 0f
    private var toastTimer = 0f
    private var studio: StudyRenderer? = null
    private val study get() = coordinator.study
    private var save: android.content.SharedPreferences? = null
    private var saved = 0
    private var previousTick = 0L
    private var windowStart = 0L
    private val intervals = if (BuildConfig.DEBUG) LongArray(450) else null
    private val batchMicros = intervals?.let { LongArray(it.size) }
    private val batchBytes = intervals?.let { LongArray(it.size) }
    // One entry per actual ray rewrite. dynFrame ties each split to the next dtUs.
    private val rayCosts = if (BuildConfig.DEBUG) LongArray(451 * 4) else null
    private var rayCostCount = 0
    private var previousBatchUs = 0L
    private var previousBatchBytes = 0L
    private var firstBatchFrame = 0
    private var fpsFrames = 0
    private var loadingShown: Boolean? = null
    private var controlShown: Boolean? = null
    private var reopenShown: Boolean? = null
    @Volatile private var switching = false
    private var activePanelPose = StagePanelPose()
    private var lastWandererLanternScale = 1f
    private var birdChirpTimer = 7.5f

    private val isSimulationPaused: Boolean get() = lifecyclePaused || !containerFocused

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // --------------------------------------------------------- SDK Tracking Callbacks

    fun onControllerAction(action: ControllerActionData) {
        if (isSimulationPaused || isLoadingMirror || paused) return
        actionInbox.offer(action, java.lang.System.nanoTime())
    }

    fun onControllerPoseData(data: ControllerTrackingData) {
        latestCtrlPoses = toHandPose(data.left) to toHandPose(data.right)
        lastControllerPoseAt = java.lang.System.nanoTime()
    }

    fun onHmdData(data: HMDTrackingData) {
        val p = data.hmdPose.position
        val r = data.hmdPose.rotation
        val pos = Vec3(p.x, p.y, p.z)
        val rot = Quat(r.x, r.y, r.z, r.w)
        if (!pos.isFinite() || !rot.isFinite()) return
        // Ignore SDK's pre-tracking dummy (0,0,0) + identity sentinel until real HMD tracking arrives
        val isDummyOrigin = pos.lengthSq() < 1e-6f &&
            abs(rot.x) < 1e-5f && abs(rot.y) < 1e-5f && abs(rot.z) < 1e-5f && abs(rot.w - 1f) < 1e-5f
        if (isDummyOrigin && !hasRealHmdPose) return
        latestHmdPos = pos
        latestHmdRot = rot.normalized()
        hasRealHmdPose = true
    }

    fun onPanelPointerHover(hand: HandController, hovered: Boolean) {
        val side = when (hand) {
            HandController.Left -> HandSide.LEFT
            HandController.Right -> HandSide.RIGHT
            else -> null
        }
        pendingActions.add { coordinator.panelGuard.onComposePointerHover(side, hovered) }
    }

    // --------------------------------------------------------- Lifecycle & Scene Loading

    suspend fun initialize(container: Entity, context: android.content.Context) {
        val started = if (BuildConfig.DEBUG) android.os.SystemClock.elapsedRealtime() else 0L
        scope.cancel()
        scope = newScope()
        sceneContainer = container
        save = context.getSharedPreferences("studio", android.content.Context.MODE_PRIVATE)
        coordinator.study = FireStudy.restore(save?.getString("gold", null))
        saved = study.savedRevision
        hud.studying = false
        hud.panel = panel
        if (BuildConfig.DEBUG) Log.i("OilQuest", "restore step=${study.step} lines=${study.lines.size} caught=${study.caught}")
        setLoading(true, 0.02f, "Mixing paint · 研磨超清厚涂笔触")
        val shared = sharedMaterials ?: SceneHost.createSharedMaterials(context.assets) { p, msg ->
            setLoading(true, p, msg)
        }.also { sharedMaterials = it }

        val fx = InteractiveFxHost.create(shared, coordinator.brushBuffer, coordinator.magicSim)
        fxHost = fx
        container.addChild(fx.root)

        if (BuildConfig.DEBUG) Log.i(TAG, "Shared materials and FX ${android.os.SystemClock.elapsedRealtime() - started} ms")
        val aurora = SceneHost.buildAurora(shared) { p, msg ->
            setLoading(true, 0.08f + p * 0.92f, msg)
        }
        coordinator.canvas = aurora.terrain.easel
        studio = StudyRenderer(fx.root, shared)
        auroraScene = aurora
        container.addChild(aurora.skyRoot)
        container.addChild(aurora.worldRoot)

        activateScene(SceneId.AURORA)
        setLoading(false, 1f, "")
        if (BuildConfig.DEBUG) Log.i(TAG, "Initial scene Aurora live! buildMs=${aurora.buildMs} initMs=${android.os.SystemClock.elapsedRealtime() - started}")
    }

    fun onLifecyclePause() {
        lifecyclePaused = true
        invalidatePanelButtons()
        actionInbox.clear()
        audio?.pauseAll()
        pendingActions.add { coordinator.onPauseOrUnfocus() }
    }

    fun onLifecycleResume() {
        lifecyclePaused = false
        ensureProvidersActive()
        if (containerFocused && !paused) audio?.resumeAll(shouldPlayAmbient = !isLoadingMirror)
        // Warm-resume HMD height can be stale for ~800ms after OS recenter; settle gracefully for 1.1s
        pendingActions.add {
            recenterInternal(settleWarmResume = true)
        }
    }

    fun setContainerFocused(focused: Boolean) {
        containerFocused = focused
        if (!focused) {
            invalidatePanelButtons()
            actionInbox.clear()
            audio?.pauseAll()
            pendingActions.add { coordinator.onPauseOrUnfocus() }
        } else if (!lifecyclePaused) {
            ensureProvidersActive()
            if (!paused) audio?.resumeAll(shouldPlayAmbient = !isLoadingMirror)
            pendingActions.add { if (paused) hudYaw = currentLiveHmdYaw() }
        }
    }

    fun onSystemRecenter() {
        pendingActions.add {
            recenterInternal(settleWarmResume = true)
            flash("已同步头显居中视角")
        }
    }

    /** Full cleanup on Stage disposal so reopening the Stage in the same process starts spotless. */
    fun dispose() {
        scope.cancel()
        scope = newScope()
        pendingActions.clear()
        actionInbox.clear()
        coordinator.resetSession()

        controllers = null
        hmd = null
        audio = null
        haptic = null

        sceneContainer = null
        controlPanelEntity = null
        reopenPanelEntity = null
        loadingPanelEntity = null
        sharedMaterials = null
        auroraScene = null
        autumnScene = null
        fxHost = null
        save = null
        panel = StudioPanel()
        hud.panel = panel
        studio = null
        coordinator.canvas = null
        if (BuildConfig.DEBUG) previousTick = 0L
        locomotion = null

        activeSceneId = SceneId.AURORA
        isLoadingMirror = true
        lifecyclePaused = false
        containerFocused = true
        anyControllerConnectedMirror = false
        hasRealHmdPose = false
        latestHmdPos = Vec3(0f, 1.45f, 0f)
        latestHmdRot = Quat.IDENTITY
        latestCtrlPoses = HandPoseSnapshot() to HandPoseSnapshot()
        lastControllerPoseAt = 0L
        anchored = false
        anchorWait = 0f
        warmResumeSettleSec = 0f
        lastValidHmdYaw = 0f
        loadingShown = null
        controlShown = null
        reopenShown = null
        switching = false
        lastWandererLanternScale = 1f
        birdChirpTimer = 7.5f
        activePanelPose = StagePanelPose()
    }

    private fun ensureProvidersActive() {
        controllers?.let { c ->
            if (c.state == DataProvider.State.STOPPED || c.state == DataProvider.State.CREATED) {
                val res = c.start()
                if (BuildConfig.DEBUG) Log.i(DiagnosticTelemetry.TAG, "controllers.start()=$res state=${c.state} support=${c.supportState}")
            }
        }
        hmd?.let { h ->
            if (h.state == DataProvider.State.STOPPED || h.state == DataProvider.State.CREATED) {
                val res = h.start()
                if (BuildConfig.DEBUG) Log.i(DiagnosticTelemetry.TAG, "hmd.start()=$res state=${h.state} support=${h.supportState}")
            }
        }
    }

    private fun setSeatedView(id: String) {
        when (id) {
            "window" -> locomotion?.sitByWindow()
            "bay" -> locomotion?.sitByStream(.64f)
            "piles" -> locomotion?.sitByStream(.46f)
        }
    }

    private fun studyViews(scene: SceneId): List<Viewpoint> {
        if (scene == SceneId.AUTUMN) return listOf(
            Viewpoint("bay", "回水湾", 7.62f, -14.48f, -2.16f, 0f),
            Viewpoint("piles", "桥桩分流", 9.81f, -12.72f, 1.16f, 0f),
        )
        val frame = coordinator.canvas ?: return emptyList()
        val p = frame.center + frame.yaw.rotate(Vec3(.84f, 0f, .81f))
        val window = frame.northWindow
        return listOf(
            Viewpoint("angle", "斜看油彩", p.x, p.z, CanvasFrame.YAW + .69f, 0f),
            Viewpoint("window", "窗边看光", window.x, window.z + 1.25f, 0f, 0f),
        )
    }

    private fun studyView(scene: SceneId, vps: List<Viewpoint>): Viewpoint {
        if (scene == SceneId.AURORA) return vps.first { it.id == "easel" }
        return studyViews(scene).first()
    }

    private fun enterStudyScene(target: SceneId) {
        if (target == activeSceneId) selectViewpoint(studyView(target, currentViewpoints()), fromUi = false)
        else requestScene(target, fromUi = false)
    }

    fun studioAction(action: StudioAction) {
        pendingActions.add {
            if (isLoadingMirror || switching) return@add
            coordinator.panelGuard.onUiButtonClicked()
            if (paused) return@add
            when (action) {
                StudioAction.ENTER -> {
                    study.enter()
                    enterStudyScene(if (study.step == StudyStep.FLOW || study.step == StudyStep.MISSED) SceneId.AUTUMN else SceneId.AURORA)
                }
                StudioAction.GOLD -> study.dip()
                StudioAction.TRACE, StudioAction.REVERSE -> study.assist(action == StudioAction.REVERSE)
                StudioAction.UNDO -> {
                    study.undo()
                    if (activeSceneId != SceneId.AURORA) enterStudyScene(SceneId.AURORA)
                }
                StudioAction.BRIDGE -> {
                    if (study.step == StudyStep.SEAL) study.startWater()
                    enterStudyScene(SceneId.AUTUMN)
                }
                StudioAction.LEFT -> study.direct(-1f)
                StudioAction.RIGHT -> study.direct(1f)
                StudioAction.RETRY -> study.startWater()
                StudioAction.RETURN -> enterStudyScene(SceneId.AURORA)
                StudioAction.AGAIN -> {
                    study.again()
                    enterStudyScene(SceneId.AURORA)
                }
                StudioAction.FREE -> {
                    study.leave()
                    coordinator.onRecenter()
                    val vps = currentViewpoints()
                    val id = coordinator.landmarks.activeViewpointId
                    val nearest = if (activeSceneId == SceneId.AURORA) "easel" else "bridge"
                    val matched = if (vps.any { it.id == id }) id else nearest
                    coordinator.landmarks.syncTo(vps, matched)
                    mainHandler.post { hud.activeViewpointId = matched }
                }
                StudioAction.WINDOW -> if (activeSceneId == SceneId.AURORA)
                    selectViewpoint(studyViews(activeSceneId).last(), false)
                StudioAction.ANGLE -> if (activeSceneId == SceneId.AURORA)
                    selectViewpoint(studyViews(activeSceneId).first(), false)
                StudioAction.PILES -> if (activeSceneId == SceneId.AUTUMN) {
                    val views = studyViews(activeSceneId)
                    selectViewpoint(if (coordinator.landmarks.activeViewpointId == "piles") views.first() else views.last(), false)
                }
            }
            recordStudy()
            if (BuildConfig.DEBUG) Log.i("OilQuest", "action=$action step=${study.step} lines=${study.lines.size} active=${study.active} aim=${study.steer}")
            hudSyncTimer = 0f
        }
    }

    private fun recordStudy() {
        if (study.savedRevision == saved) return
        saved = study.savedRevision
        save?.edit()?.putString("gold", study.encode())?.apply()
        if (BuildConfig.DEBUG) Log.i("OilQuest", "save step=${study.step} lines=${study.lines.size} caught=${study.caught} " +
            "direction=${study.direction} pressure=${study.pressure} undo=${study.undos} attempts=${study.attempts}")
        val won = study.step == StudyStep.COMPLETE
        audio?.play(if (won) "scene_chime" else "aurora_shimmer", .56f, .92f + study.pressure * .26f)
        if (won) dispatchHaptic(HapticCommand(HandSide.RIGHT, 94, 205, 80))
    }

    fun requestScene(target: SceneId, fromUi: Boolean = true) {
        if (fromUi) {
            pendingActions.add { coordinator.panelGuard.onUiButtonClicked() }
            audio?.play("ui_click", 0.55f)
        }
        if (paused || switching || (activeSceneId == target && !isLoadingMirror)) return
        val container = sceneContainer ?: return
        val shared = sharedMaterials ?: return

        val requested = if (BuildConfig.DEBUG) android.os.SystemClock.elapsedRealtime() else 0L
        val alreadyBuilt = (target == SceneId.AURORA && auroraScene != null) ||
            (target == SceneId.AUTUMN && autumnScene != null)
        if (alreadyBuilt) {
            switching = true
            pendingActions.add {
                activateScene(target)
                switching = false
                if (BuildConfig.DEBUG) Log.i(TAG, "scene=$target cached=true switchMs=${android.os.SystemClock.elapsedRealtime() - requested}")
                audio?.play("scene_chime", 0.7f)
                flash("已切换至 ${target.titleEn} · ${target.titleZh}")
            }
            return
        }

        switching = true
        scope.launch {
            try {
                setLoading(true, 0.05f, "Mixing paint · 正在绘制 ${target.titleEn}")
                if (target == SceneId.AUTUMN) {
                    val built = SceneHost.buildAutumn(shared) { p, msg ->
                        setLoading(true, p, msg)
                    }
                    built.skyRoot.enabled = false
                    built.worldRoot.enabled = false
                    autumnScene = built
                    container.addChild(built.skyRoot)
                    container.addChild(built.worldRoot)
                    if (BuildConfig.DEBUG) Log.i(TAG, "Autumn wood built and cached in ${built.buildMs} ms")
                } else {
                    val built = SceneHost.buildAurora(shared) { p, msg ->
                        setLoading(true, p, msg)
                    }
                    auroraScene = built
                    container.addChild(built.skyRoot)
                    container.addChild(built.worldRoot)
                }
                pendingActions.add {
                    activateScene(target)
                    switching = false
                    if (BuildConfig.DEBUG) Log.i(TAG, "scene=$target cached=false switchMs=${android.os.SystemClock.elapsedRealtime() - requested}")
                    setLoading(false, 1f, "")
                    audio?.play("scene_chime", 0.7f)
                    flash("已进入 ${target.titleEn} · ${target.titleZh}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) Log.e(TAG, "Failed switching to $target", e)
                else Log.e(TAG, "Scene switch failed")
                setLoading(false, 1f, "")
                flash("场景切换失败: ${e.message}")
                switching = false
            }
        }
    }

    private fun activateScene(scene: SceneId) {
        activeSceneId = scene
        rayEye = null
        snowEye = null
        appliedWorldPos = null
        actionInbox.clear()
        coordinator.onSceneChanged()
        fxHost?.hideAll()
        lastWandererLanternScale = 1f

        auroraScene?.let {
            val on = scene == SceneId.AURORA
            it.skyRoot.enabled = on
            it.worldRoot.enabled = on
            it.wandererLanternEntity?.transform()?.setScaleVector(Vector3(1f, 1f, 1f))
        }
        autumnScene?.let {
            val on = scene == SceneId.AUTUMN
            it.skyRoot.enabled = on
            it.worldRoot.enabled = on
        }

        val terrain: TerrainField
        val vps: List<Viewpoint>
        if (scene == SceneId.AURORA) {
            val a = auroraScene ?: return
            terrain = a.terrain
            vps = a.terrain.viewpoints
        } else {
            val u = autumnScene ?: return
            terrain = u.terrain
            vps = u.terrain.viewpoints
        }

        if (BuildConfig.DEBUG) previousTick = 0L
        val vp0 = if (study.active) studyView(scene, vps) else vps.first()
        coordinator.landmarks.syncTo(currentViewpoints(), vp0.id)
        if (BuildConfig.DEBUG) Log.i("OilQuest", "activate=$scene landmark=${vp0.id} lines=${study.lines.size}")
        val loco = locomotion
        if (loco == null) {
            locomotion = WandererLocomotion(terrain, Vec3(vp0.x, terrain.heightAt(vp0.x, vp0.z), vp0.z), vp0.yaw, vp0.stepBack)
        } else {
            loco.setTerrain(terrain, Vec3(vp0.x, terrain.heightAt(vp0.x, vp0.z), vp0.z), vp0.yaw, vp0.stepBack)
        }

        setSeatedView(vp0.id)
        mainHandler.post {
            hud.activeScene = scene
            hud.viewpoints = vps
            hud.activeViewpointId = vp0.id
            hud.stepBackDistance = vp0.stepBack
            hud.isFirstPerson = vp0.stepBack < 0.75f
            hud.activeBrushStrokes = 0
        }
        audio?.setScene(scene)
        audio?.setAmbientScale(if (terrain.isIndoors(vp0.x, vp0.z)) 0.50f else 1.0f)
        audio?.setProximitySpatial(0f, 0f)
        birdChirpTimer = 6.5f
        audio?.setPlaying(!isSimulationPaused)
    }

    // --------------------------------------------------------- User Actions (UI & Controller)

    fun selectViewpoint(vp: Viewpoint, fromUi: Boolean = true) {
        if (fromUi) {
            audio?.play("ui_click", 0.6f)
        }
        pendingActions.add {
            if (fromUi) coordinator.panelGuard.onUiButtonClicked()
            val vps = currentViewpoints()
            coordinator.landmarks.syncTo(vps, vp.id)
            if (BuildConfig.DEBUG) previousTick = 0L
            locomotion?.teleport(vp.x, vp.z, vp.yaw, vp.stepBack)
            setSeatedView(vp.id)
            coordinator.onRecenter()
            if (BuildConfig.DEBUG) Log.i("OilQuest", "landmark=${vp.id}")
            mainHandler.post {
                hud.activeViewpointId = vp.id
                hud.stepBackDistance = vp.stepBack
                hud.isFirstPerson = vp.stepBack < 0.75f
            }
            flash("已传送至「${vp.label}」")
        }
    }

    fun setFirstPersonMode(firstPerson: Boolean) {
        audio?.play("step_back_whoosh", 0.50f)
        pendingActions.add {
            coordinator.panelGuard.onUiButtonClicked()
            val loco = locomotion ?: return@add
            loco.wantStepBack = if (firstPerson) 0f else WandererLocomotion.DEFAULT_STEP_BACK
            flash(if (firstPerson) "走入画中 · 第一人称沉浸漫游" else "退后赏画 · Step Back 全景构图")
        }
    }

    fun toggleTurnMode() {
        audio?.play("ui_click", 0.55f)
        pendingActions.add {
            coordinator.panelGuard.onUiButtonClicked()
            val next = if (coordinator.turnMode == TurnMode.SNAP_30) TurnMode.SMOOTH else TurnMode.SNAP_30
            coordinator.turnMode = next
            mainHandler.post { hud.turnMode = next }
            flash("转向模式：${next.labelZh}")
        }
    }

    fun toggleAirBrush() {
        audio?.play("ui_click", 0.55f)
        pendingActions.add {
            coordinator.panelGuard.onUiButtonClicked()
            val next = !coordinator.airBrushEnabled
            coordinator.airBrushEnabled = next
            if (!next) coordinator.brushBuffer.fastDissolve()
            mainHandler.post { hud.airBrushEnabled = next }
            flash(if (next) "空间油画笔触：已开启（右扳机挥笔）" else "空间油画笔触：已关闭（纯极光/秋风互动）")
        }
    }

    fun clearAirStrokes() {
        audio?.play("brush_stroke", 0.45f, 1.25f)
        pendingActions.add {
            coordinator.panelGuard.onUiButtonClicked()
            coordinator.brushBuffer.fastDissolve()
            flash("已轻拂消融空中笔触")
        }
    }

    fun resetPosition(fromUi: Boolean = true) {
        if (fromUi) audio?.play("ui_click", 0.55f)
        pendingActions.add {
            if (fromUi) coordinator.panelGuard.onUiButtonClicked()
            executeResetPosition()
        }
    }

    // Focus callbacks can race the ECS queue. Invalidate the captured buttons
    // immediately, even if the next tick comes only after focus has returned.
    @Synchronized private fun invalidatePanelButtons() {
        panel = panel.interrupted()
        mainHandler.post { hud.panel = panel }
    }

    internal fun pressPause(shown: StudioPanel) {
        if (!isSimulationPaused) pendingActions.add { updatePanel { it.pressPause(shown) } }
    }

    internal fun setPanelExpanded(shown: StudioPanel, expand: Boolean) {
        if (!isSimulationPaused) pendingActions.add { updatePanel { it.setExpanded(shown, expand) } }
    }

    @Synchronized private fun updatePanel(change: (StudioPanel) -> StudioPanel) {
        if (isSimulationPaused || isLoadingMirror || switching) return
        val old = panel
        val next = change(old)
        if (next === old) return
        panel = next
        if (next.paused != old.paused) {
            actionInbox.clear()
            coordinator.onPauseOrUnfocus()
            if (next.paused) audio?.pauseAll() else audio?.resumeAll(true)
            if (BuildConfig.DEBUG) previousTick = 0L
            if (BuildConfig.DEBUG) Log.i("OilQuest", "paused=${next.paused}")
        } else {
            audio?.play("ui_click", 0.5f)
        }
        coordinator.panelGuard.onUiButtonClicked()
        if (BuildConfig.DEBUG && next.expanded != old.expanded) Log.i("OilQuest", "panel=${next.expanded}")
        if (next.expanded) {
            hudYaw = currentLiveHmdYaw()
        } else {
            coordinator.panelGuard.onComposePointerHover(HandSide.LEFT, false)
            coordinator.panelGuard.onComposePointerHover(HandSide.RIGHT, false)
        }
        mainHandler.post { hud.panel = panel }
    }

    private fun executeCycleLandmark() {
        val vps = currentViewpoints()
        val picked = coordinator.landmarks.cycleNext(vps) ?: return
        val (idx, vp) = picked
        locomotion?.teleport(vp.x, vp.z, vp.yaw, vp.stepBack)
        setSeatedView(vp.id)
        coordinator.onRecenter()
        mainHandler.post {
            hud.activeViewpointId = vp.id
            hud.stepBackDistance = vp.stepBack
            hud.isFirstPerson = vp.stepBack < 0.75f
        }
        flash("机位 ${idx + 1}/${vps.size} · ${vp.label}")
    }

    private fun executeResetPosition() {
        val loco = locomotion ?: return
        val vps = currentViewpoints()
        val vp = coordinator.landmarks.targetForReset(vps, loco.feetPos) ?: return
        loco.teleport(vp.x, vp.z, vp.yaw, vp.stepBack)
        setSeatedView(vp.id)
        recenterInternal(settleWarmResume = false)
        mainHandler.post {
            hud.activeViewpointId = vp.id
            hud.stepBackDistance = vp.stepBack
            hud.isFirstPerson = vp.stepBack < 0.75f
        }
        flash("已复位至「${vp.label}」并居中视角")
    }

    private fun recenterInternal(settleWarmResume: Boolean) {
        anchored = false
        anchorWait = 0f
        warmResumeSettleSec = if (settleWarmResume) 1.0f else 0f
        coordinator.onRecenter()
    }

    private fun currentViewpoints(): List<Viewpoint> {
        val ordinary = if (activeSceneId == SceneId.AURORA) auroraScene?.terrain?.viewpoints.orEmpty()
            else autumnScene?.terrain?.viewpoints.orEmpty()
        if (!study.active) return ordinary
        val details = studyViews(activeSceneId)
        return if (activeSceneId == SceneId.AURORA) ordinary.filter { it.id == "easel" } + details
            else details + ordinary.filter { it.id == "bridge" }
    }

    private fun setLoading(on: Boolean, progress: Float, stage: String) {
        isLoadingMirror = on
        mainHandler.post {
            hud.loading = on
            hud.loadingProgress = progress.coerceIn(0f, 1f)
            hud.loadingStage = stage
        }
    }

    private fun flash(msg: String) {
        mainHandler.post { hud.toast = msg }
        toastTimer = 2.4f
    }

    // --------------------------------------------------------- Per-Frame ECS Loop

    fun tick(rawDt: Float) {
        // Drain UI-originated actions atomically on the ECS thread (zero race conditions!)
        while (true) {
            val action = pendingActions.poll() ?: break
            action()
        }
        val dt = clamp(sanitizeFinite(rawDt), 0f, 0.05f)
        if (!anchored || warmResumeSettleSec > 0f) tryAnchor(dt)
        placePanels()

        val loco = locomotion ?: return
        if (isSimulationPaused || isLoadingMirror || paused) {
            if (BuildConfig.DEBUG) previousTick = 0L
            return
        }
        val tickNanos = if (BuildConfig.DEBUG) java.lang.System.nanoTime() else 0L
        if (BuildConfig.DEBUG) {
            if (previousTick == 0L) {
                rayCostCount = 0
                fpsFrames = 0
                windowStart = tickNanos
            } else {
                // dt[i] starts at the previous tick, including across log windows.
                if (fpsFrames == 0) firstBatchFrame = dynFrame
                batchMicros!![fpsFrames] = previousBatchUs
                batchBytes!![fpsFrames] = previousBatchBytes
                intervals!![fpsFrames++] = (tickNanos - previousTick) / 1000
            }
            previousTick = tickNanos
        }

        simTime += dt
        val hmdYawOffset = readHmdYawOffset()
        val snapshot = buildControllerSnapshot()
        anyControllerConnectedMirror = snapshot.anyConnected

        val liveHead = if (hasRealHmdPose) latestHmdPos else anchor
        val eyeBefore = loco.trackedEye(anchor, anchorYaw, liveHead)
        val res = coordinator.update(
            dtRaw = dt,
            scene = activeSceneId,
            eyePos = eyeBefore,
            anchor = anchor,
            anchorYaw = anchorYaw,
            cameraYaw = loco.cameraYaw,
            stepBackDistance = loco.stepBackDistance,
            isFirstPerson = loco.isFirstPerson,
            panelPose = activePanelPose,
            snapshot = snapshot,
            water = autumnScene?.terrain,
        ) { input, snap ->
            val oldYaw = loco.cameraYaw
            if (abs(snap) > 1e-5f) {
                loco.applySnapTurn(snap)
                coordinator.onRecenter()
            }
            loco.step(dt, input, hmdYawOffset)
            if (hasRealHmdPose && abs(wrapAngle(loco.cameraYaw - oldYaw)) > 1e-5f) {
                anchor = WandererLocomotion.pivotAnchorForTurn(anchor, liveHead, oldYaw, loco.cameraYaw)
            }
            InteractionCoordinator.FrameSpace(loco.trackedEye(anchor, anchorYaw, liveHead), liveHead, loco.cameraYaw)
        }
        if (activeSceneId == SceneId.AUTUMN) study.tick(dt)
        else if (study.assisting) coordinator.canvas?.let { study.paintAlong(it, dt) }
        recordStudy()

        // Dispatch coordinator haptics, audio cues, and toasts
        for (h in res.haptics) dispatchHaptic(h)
        for (cue in res.audioCues) dispatchAudio(cue)
        res.toast?.let { flash(it) }

        // Dispatch discrete controller actions
        if (res.togglePanel) updatePanel { it.setExpanded(it, !it.expanded) }
        if (res.cycleLandmark) executeCycleLandmark()
        if (res.resetPosition) executeResetPosition()
        if (res.toggleStepBack) {
            loco.toggleStepBack()
            flash(if (loco.wantStepBack < 1f) "走入画中 · 第一人称漫游" else "退后赏画 · 5.3m 全景构图")
        }
        if (res.switchScene) {
            val nextScene = if (activeSceneId == SceneId.AURORA) SceneId.AUTUMN else SceneId.AURORA
            requestScene(nextScene, fromUi = false)
            return
        }

        // Auto-respawn safely with gentle notice if player walks off extreme mountain boundary
        val activeScene = activeSceneId
        val activeTerrain: TerrainField? = if (activeScene == SceneId.AURORA) auroraScene?.terrain else autumnScene?.terrain
        if (activeTerrain != null && activeTerrain.isOutOfBounds(loco.feetPos.x, loco.feetPos.y, loco.feetPos.z)) {
            val vp = currentViewpoints().firstOrNull()
            if (vp != null) {
                loco.teleport(vp.x, vp.z, vp.yaw, loco.wantStepBack)
                flash("已返回画卷边界内")
            }
        }

        // Softly attenuate outdoor wind inside the cozy Aurora cabin
        audio?.setAmbientScale(if (loco.isIndoors) 0.50f else 1.0f)

        // Dispatch footstep & jump audio + tactile haptics (hollow timber planks indoors AND on Autumn wooden footbridge!)
        val onWoodSurface = activeTerrain?.isOnWoodSurface(loco.feetPos.x, loco.feetPos.z) == true
        for (ev in loco.events) {
            when (ev) {
                LocomotionEvent.STEP -> {
                    val clip = when {
                        onWoodSurface -> "step_wood"
                        activeScene == SceneId.AURORA -> "step_snow"
                        else -> "step_leaves"
                    }
                    val pitch = 0.92f + (abs(sin(loco.walkCycle * 1.37f)) * 0.14f)
                    audio?.play(clip, if (onWoodSurface) 0.44f else 0.46f, pitch)
                    if (snapshot.anyConnected) {
                        dispatchHaptic(coordinator.nextFootstepHaptic(onWoodSurface, activeScene == SceneId.AURORA))
                    }
                }
                LocomotionEvent.JUMP -> {
                    audio?.play("jump_whoosh", 0.55f)
                    dispatchHaptic(HapticCommand(HandSide.RIGHT, level = 68, frequency = 180, durationMs = 40))
                }
                LocomotionEvent.LAND -> {
                    val clip = when {
                        onWoodSurface -> "step_wood"
                        activeScene == SceneId.AURORA -> "step_snow"
                        else -> "step_leaves"
                    }
                    audio?.play(clip, 0.65f, 0.82f)
                    dispatchHaptic(HapticCommand(HandSide.LEFT, level = 78, frequency = 115, durationMs = 48))
                    dispatchHaptic(HapticCommand(HandSide.RIGHT, level = 78, frequency = 115, durationMs = 48))
                }
            }
        }

        // Apply world & sky transforms so user stands at loco.worldEyePosition() in 6DoF VR!
        val (worldPos, worldRot) = loco.worldRootTransform(anchor, anchorYaw)
        // Native tracking continues independently. Avoid dirtying all child
        // transforms on a static world during real positional head motion.
        val firstWorldFrame = appliedWorldPos == null
        val changed = appliedWorldPos != worldPos || appliedWorldRot != worldRot
        val skyChanged = appliedWorldPos == null || appliedWorldRot != worldRot || appliedAnchor != anchor
        appliedWorldPos = worldPos
        appliedWorldRot = worldRot
        appliedAnchor = anchor
        val eyePos = loco.trackedEye(anchor, anchorYaw, liveHead)
        val listenerYaw = wrapAngle(loco.cameraYaw + hmdYawOffset)
        val listenerRight = Quat.fromYaw(listenerYaw).rotate(Vec3.RIGHT)
        dynFrame++
        val batchStart = if (BuildConfig.DEBUG) java.lang.System.nanoTime() else 0L
        val bytesBefore = if (BuildConfig.DEBUG) RawMeshFactory.dynamicBytes else 0L

        if (activeScene == SceneId.AURORA) {
            val a = auroraScene ?: return
            if (changed) a.worldRoot.transform().apply {
                setPosition(worldPos.sdk())
                setQuaternion(worldRot.sdk())
            }
            if (skyChanged) a.skyRoot.transform().apply {
                setPosition(anchor.sdk())
                setQuaternion(worldRot.sdk())
            }
            updateWandererPose(a.wandererRoot, a.wandererCloakEntity, loco)

            // Spatial hearth fireplace crackle audio with live head-tracked L/R stereo panning!
            val distToFire = eyePos.distanceTo(a.fireCenter)
            val hearthGain = SpatialAudioMath.hearthProximityGain(distToFire, loco.isIndoors)
            val hearthPan = SpatialAudioMath.stereoPan(eyePos, listenerRight, a.fireCenter)
            audio?.setProximitySpatial(hearthGain, hearthPan)

            // Gentle sleeping breathing motion on the curled cabin ginger tabby cat (only near cabin!)
            if (distToFire < 12f) {
                val catBreathY = 1.0f + 0.048f * sin(simTime * 1.45f)
                a.cabinCatEntity.transform().setScaleVector(Vector3(1f, catBreathY, 1f))
            }

            // Warm brass lantern candle flickers organically & expands cleanly around LANTERN_LOCAL_POS pivot!
            if (loco.showWanderer) {
                a.wandererLanternEntity?.let { lanternEnt ->
                    val flicker = 0.96f + 0.055f * sin(simTime * 11.3f) + 0.03f * sin(simTime * 19.7f + 0.8f)
                    val targetScale = (1.0f + 0.24f * res.lanternBoost) * flicker
                    if (abs(targetScale - lastWandererLanternScale) > 0.008f) {
                        lastWandererLanternScale = targetScale
                        lanternEnt.transform().setScaleVector(Vector3(targetScale, targetScale, targetScale))
                    }
                }
            }

            // Stagger the two pools, but refresh immediately if the viewpoint
            // leaves a conservative stereo margin or crosses the doorway.
            val sight = CabinSight.inside(a.terrain.cabin, eyePos, loco.worldEyePosition())
            fun needsRefresh(previous: Vec3?) = if (sight == null) previous != null
                else previous == null || previous.distanceTo(eyePos) > .095f
            if (dynFrame % 3 == 0 || firstWorldFrame || needsRefresh(rayEye)) {
                val rippleState = coordinator.magicSim.auroraRippleState
                val baseGlow = 1.05f + 0.20f * sin(simTime * 0.14f) + 0.10f * sin(simTime * 0.41f + 1f) + 0.06f * sin(simTime * 1.1f + 2f)
                val glowStr = baseGlow * (1f + 0.34f * rippleState.glowPulse)
                val rayStart = if (BuildConfig.DEBUG) java.lang.System.nanoTime() else 0L
                AuroraSceneBuilder.updateAuroraRays(
                    b = a.rays.builder,
                    seeds = a.raySeeds,
                    time = simTime,
                    glowStrength = glowStr,
                    rippleState = rippleState,
                    brushDirection = study.direction,
                    brushPressure = study.pressure,
                    sight = sight,
                )
                val generated = if (BuildConfig.DEBUG) java.lang.System.nanoTime() else 0L
                a.rays.submit()
                if (BuildConfig.DEBUG) {
                    val data = rayCosts!!
                    data[rayCostCount++] = dynFrame.toLong()
                    data[rayCostCount++] = (generated - rayStart) / 1000
                    data[rayCostCount++] = a.rays.compactUs
                    data[rayCostCount++] = a.rays.submitUs
                }
                rayEye = sight?.eye
            }
            if (dynFrame % 3 == 1 || firstWorldFrame || needsRefresh(snowEye)) {
                val rotatedLantern = loco.feetPos + Quat.fromYaw(loco.wandererYaw).rotate(WandererBuilder.LANTERN_LOCAL_POS)
                val snowImp = coordinator.magicSim.auroraSnowImpulse(
                    fallbackLampPos = rotatedLantern,
                    isFirstPerson = loco.isFirstPerson,
                    rightConnected = res.rightConnected,
                )
                AuroraSceneBuilder.updateSnowFlurries(
                    b = a.snow.builder,
                    seeds = a.snowSeeds,
                    terrain = a.terrain,
                    eyePos = eyePos,
                    lampPos = rotatedLantern,
                    time = simTime,
                    snowImpulse = snowImp,
                    sight = sight,
                )
                a.snow.submit()
                snowEye = sight?.eye
            }
            if (dynFrame % 6 == 1) {
                AuroraSceneBuilder.updateSmokeAndSteam(
                    b = a.smokeSteamBuilder,
                    chimneyTop = a.chimneyTop,
                    mugSteamOrigin = a.mugSteamOrigin,
                    eyePos = eyePos,
                    time = simTime,
                )
                RawMeshFactory.updateDynamicVertices(a.smokeSteamMesh, a.smokeSteamBuilder)
            }
            if (dynFrame % 3 == 2) {
                // Shooting oil-paint meteors + Starry-Night swirls + animated hearth fire/sparks/near-field ice dust!
                AuroraSceneBuilder.updateSkyWonder(
                    b = a.skyWonderBuilder,
                    seeds = a.skyWonderSeeds,
                    time = simTime,
                )
                RawMeshFactory.updateDynamicVertices(a.skyWonderMesh, a.skyWonderBuilder)

                val rotatedLantern = loco.feetPos + Quat.fromYaw(loco.wandererYaw).rotate(WandererBuilder.LANTERN_LOCAL_POS)
                val snowImp = coordinator.magicSim.auroraSnowImpulse(
                    fallbackLampPos = rotatedLantern,
                    isFirstPerson = loco.isFirstPerson,
                    rightConnected = res.rightConnected,
                )
                AuroraSceneBuilder.updateHearthAndIceDust(
                    b = a.hearthDustBuilder,
                    seeds = a.hearthSeeds,
                    terrain = a.terrain,
                    fireCenter = a.fireCenter,
                    candlePositions = a.candlePositions,
                    eyePos = eyePos,
                    lampPos = rotatedLantern,
                    time = simTime,
                    snowImpulse = snowImp,
                )
                RawMeshFactory.updateDynamicVertices(a.hearthDustMesh, a.hearthDustBuilder)
            }
        } else {
            val u = autumnScene ?: return
            if (changed) u.worldRoot.transform().apply {
                setPosition(worldPos.sdk())
                setQuaternion(worldRot.sdk())
            }
            if (skyChanged) u.skyRoot.transform().apply {
                setPosition(anchor.sdk())
                setQuaternion(worldRot.sdk())
            }
            updateWandererPose(u.wandererRoot, u.wandererCloakEntity, loco)

            // Spatial woodland brook babble audio with live head-tracked L/R stereo panning!
            val nearStream = u.terrain.nearestStreamPoint(eyePos.x, eyePos.z)
            val distToStream = eyePos.distanceTo(nearStream)
            val streamGain = SpatialAudioMath.streamProximityGain(distToStream)
            val streamPan = SpatialAudioMath.stereoPan(eyePos, listenerRight, nearStream)
            audio?.setProximitySpatial(streamGain, streamPan)

            // Occasional crisp spatialized woodland birdsong panned toward the nearest flying songbird!
            birdChirpTimer -= dt
            if (birdChirpTimer <= 0f) {
                val birdPos = AutumnSceneBuilder.nearestBirdPosition(u.birdSeeds, simTime, eyePos)
                val birdPan = SpatialAudioMath.stereoPan(eyePos, listenerRight, birdPos)
                val birdPitch = 0.88f + 0.28f * fract(sin(simTime * 12.7f) * 43758.5f)
                audio?.playSpatial("bird_call", volume = 0.36f, pan = birdPan, rate = birdPitch)
                birdChirpTimer = 9.5f + 6.0f * fract(sin(simTime * 7.3f + 1.9f) * 19381.7f)
            }

            // Stagger Autumn dynamic meshes cleanly across all 3 slots (Slot 1 was previously empty!)
            when (dynFrame % 3) {
                0 -> {
                    AutumnSceneBuilder.updateFallingLeaves(
                        b = u.fallingLeavesBuilder,
                        seeds = u.leafSeeds,
                        terrain = u.terrain,
                        eyePos = eyePos,
                        time = simTime,
                        vortexState = coordinator.magicSim.autumnVortexState,
                    )
                    RawMeshFactory.updateDynamicVertices(u.fallingLeavesMesh, u.fallingLeavesBuilder)
                }
                1 -> {
                    AutumnSceneBuilder.updateLivingStreamAndBirds(
                        b = u.livingStreamBirdsBuilder,
                        birdSeeds = u.birdSeeds,
                        streamSeeds = u.streamDriftSeeds,
                        terrain = u.terrain,
                        time = simTime,
                    )
                    RawMeshFactory.updateDynamicVertices(u.livingStreamBirdsMesh, u.livingStreamBirdsBuilder)
                }
                2 -> {
                    AutumnSceneBuilder.updateSunbeamDustAndCaustics(
                        b = u.sunbeamDustBuilder,
                        seeds = u.dustSeeds,
                        terrain = u.terrain,
                        eyePos = eyePos,
                        time = simTime,
                        vortexState = coordinator.magicSim.autumnVortexState,
                    )
                    RawMeshFactory.updateDynamicVertices(u.sunbeamDustMesh, u.sunbeamDustBuilder)
                }
            }
        }

        // Update shared interactive impasto strokes / autumn vortex leaves / luminous glow FX (0 cost when idle!)
        val paintingNow = res.wandMode == WandVisualMode.AURORA_PAINT || res.wandMode == WandVisualMode.AUTUMN_PAINT
        coordinator.canvas?.let { frame ->
            studio?.update(study, activeScene, frame, autumnScene?.terrain, eyePos, simTime, dynFrame)
        }
        fxHost?.let { host ->
            host.updateMeshes(
                brush = coordinator.brushBuffer,
                magic = coordinator.magicSim,
                eyePos = eyePos,
                dynFrame = dynFrame,
                paintingNow = paintingNow,
            )
            if (changed) host.syncWorldTransform(worldPos, worldRot)
        }

        if (BuildConfig.DEBUG) {
            previousBatchUs = (java.lang.System.nanoTime() - batchStart) / 1000
            previousBatchBytes = RawMeshFactory.dynamicBytes - bytesBefore
        }

        // Refresh HUD readouts at ~10Hz
        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) mainHandler.post { hud.toast = "" }
        }
        hudSyncTimer -= dt
        if (hudSyncTimer <= 0f) {
            hudSyncTimer = 0.10f
            val dist = loco.stepBackDistance
            val fp = loco.isFirstPerson
            val lc = res.leftConnected
            val rc = res.rightConnected
            val wm = res.wandMode
            val strokes = res.activeBrushStrokes
            val active = study.active
            val task = study.step
            val goal = study.bayName
            val hint = study.hint
            val progress = "金脊 ${study.lines.size}/3    归湾 ${study.caught}/3    撤销 ${study.undos}"
            mainHandler.post {
                hud.studying = active
                hud.task = task
                hud.goal = goal
                hud.message = hint
                hud.progress = progress
                hud.stepBackDistance = dist
                hud.isFirstPerson = fp
                hud.leftConnected = lc
                hud.rightConnected = rc
                hud.wandMode = wm
                hud.activeBrushStrokes = strokes
            }
        }

        if (BuildConfig.DEBUG) {
            val window = tickNanos - windowStart
            if (window < 3_000_000_000L && fpsFrames < intervals!!.size) return
            val lastFps = fpsFrames * 1_000_000_000f / window
            val values = intervals!!.copyOf(fpsFrames)
            // Send short chunks to stay below the logcat per-entry byte limit.
            for (start in 0 until rayCostCount step (4 * 40)) {
                val end = minOf(start + 4 * 40, rayCostCount)
                Log.i("OilRays", "frameGenCompactSubmitUs=" + rayCosts!!.copyOfRange(start, end).joinToString(","))
            }
            rayCostCount = 0
            Log.i("OilBatch", "first=$firstBatchFrame renderUs=${batchMicros!!.copyOf(fpsFrames).joinToString(",")}")
            Log.i("OilBatch", "first=$firstBatchFrame bytes=${batchBytes!!.copyOf(fpsFrames).joinToString(",")}")
            if (activeScene == SceneId.AURORA) auroraScene?.let {
                Log.i("OilPaintPerf", "visible/uploaded rays=${it.rays.visible}/${it.rays.submitted} " +
                    "snow=${it.snow.visible}/${it.snow.submitted}")
            }
            Log.i("OilFrames", "scene=$activeScene pos=${coordinator.landmarks.activeViewpointId} " +
                "bytes=${RawMeshFactory.dynamicBytes} failed=${RawMeshFactory.failures} dtUs=${values.joinToString(",")}")
            Log.i(
                "OilPaintPerf",
                String.format(
                    Locale.US,
                    "scene=%s fps=%.1f pos=(%.1f,%.1f,%.1f) stepBack=%.1fm panel=%s strokes=%d",
                    activeScene,
                    lastFps,
                    loco.feetPos.x,
                    loco.feetPos.y,
                    loco.feetPos.z,
                    loco.stepBackDistance,
                    panel.expanded,
                    res.activeBrushStrokes,
                ),
            )
            fpsFrames = 0
            windowStart = tickNanos
        }
    }

    private fun buildControllerSnapshot(): DualControllerSnapshot {
        val now = java.lang.System.nanoTime()
        val drained = actionInbox.drain(now)
        val prov = controllers
        // Read listener-cached poses, falling back to provider.latestData if listener has not fired yet
        var (lp, rp) = latestCtrlPoses
        val poseAt = lastControllerPoseAt
        if (poseAt != 0L && now - poseAt > 400_000_000L) {
            lp = HandPoseSnapshot()
            rp = HandPoseSnapshot()
        } else if (poseAt == 0L && prov != null) {
            val ld = prov.latestData
            lp = toHandPose(ld.left)
            rp = toHandPose(ld.right)
        }
        return DualControllerSnapshot(
            leftAction = drained.left,
            rightAction = drained.right,
            leftPose = lp,
            rightPose = rp,
            hasActionSignal = drained.hasSignal,
            actionAgeSec = drained.ageSec,
            providerState = prov?.state?.name ?: "NULL",
            supportState = prov?.supportState?.name ?: "NULL",
        )
    }

    private fun toHandPose(pose: ControllerPose?): HandPoseSnapshot {
        if (pose == null) return HandPoseSnapshot()
        val p = Vec3(pose.position.x, pose.position.y, pose.position.z)
        val r = Quat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w)
        if (!p.isFinite() || !r.isFinite()) return HandPoseSnapshot()
        // Treat exact zero + identity sentinel as not yet actively tracked
        val zeroSentinel = p.lengthSq() < 1e-6f &&
            abs(r.x) < 1e-5f && abs(r.y) < 1e-5f && abs(r.z) < 1e-5f && abs(r.w - 1f) < 1e-5f
        if (zeroSentinel) return HandPoseSnapshot()
        return HandPoseSnapshot(connected = true, position = p, rotation = r.normalized())
    }

    private fun updateWandererPose(wanderer: Entity, cloak: Entity, loco: WandererLocomotion) {
        val visible = loco.showWanderer
        if (wanderer.selfEnabled != visible) wanderer.enabled = visible
        if (!visible) return
        val walking = loco.grounded && loco.speed > 0.2f
        val bob = if (walking) abs(sin(loco.walkCycle * 2f)) * 0.045f else sin(simTime * 1.6f) * 0.008f
        val sway = if (walking) sin(loco.walkCycle) * 0.04f else 0f
        wanderer.transform().apply {
            setPosition(Vec3(loco.feetPos.x, loco.feetPos.y + bob, loco.feetPos.z).sdk())
            setQuaternion((Quat.fromYaw(loco.wandererYaw) * Quat.axisAngle(Vec3(0f, 0f, 1f), sway)).sdk())
        }
        // Subtle organic cloak billowing & hem sway rhythm trailing behind the traveler's stride!
        val speedNorm = clamp01(loco.speed / WandererLocomotion.SPRINT_SPEED)
        val cloakPitch = 0.015f * sin(simTime * 1.8f) + speedNorm * 0.085f + (if (walking) sin(loco.walkCycle * 2f - 0.6f) * 0.025f else 0f)
        val cloakRoll = if (walking) sin(loco.walkCycle - 0.5f) * 0.045f else sin(simTime * 1.1f) * 0.010f
        cloak.transform().setQuaternion(
            (Quat.axisAngle(Vec3.RIGHT, cloakPitch) * Quat.axisAngle(Vec3(0f, 0f, 1f), cloakRoll)).sdk()
        )
    }

    private fun tryAnchor(dt: Float) {
        anchorWait += dt
        if (warmResumeSettleSec > 0f) {
            warmResumeSettleSec = (warmResumeSettleSec - dt).coerceAtLeast(0f)
        }
        // Poll latestData in case HMD already moved away from initial (0,0,0) sentinel before listener attached
        if (!hasRealHmdPose) {
            hmd?.latestData?.let { onHmdData(it) }
        }
        if (hasRealHmdPose && latestHmdPos.isFinite() && latestHmdRot.isFinite()) {
            if (anchored) {
                // During warm-resume settle tail (~1s), gently follow only HMD Y height so horizontal parallax stays live!
                anchor = Vec3(anchor.x, damp(anchor.y, latestHmdPos.y, 6f, dt), anchor.z)
                return
            }
            val f = latestHmdRot.rotate(Vec3.FORWARD)
            val flat = sqrt(f.x * f.x + f.z * f.z)
            if (flat > 0.08f) {
                anchor = latestHmdPos
                anchorYaw = atan2(-f.x / flat, -f.z / flat)
                hudYaw = anchorYaw
                lastValidHmdYaw = anchorYaw
                anchored = true
                return
            }
        }
        if (!anchored && anchorWait > 1.2f) {
            anchor = Vec3(0f, 1.45f, 0f)
            anchorYaw = 0f
            hudYaw = 0f
            lastValidHmdYaw = 0f
            anchored = true
        }
    }

    private fun currentLiveHmdYaw(): Float {
        if (!hasRealHmdPose || !latestHmdRot.isFinite()) return anchorYaw
        val f = latestHmdRot.rotate(Vec3.FORWARD)
        val flat = sqrt(f.x * f.x + f.z * f.z)
        if (flat < 0.08f) return lastValidHmdYaw
        val yaw = atan2(-f.x / flat, -f.z / flat)
        lastValidHmdYaw = yaw
        return yaw
    }

    private fun readHmdYawOffset(): Float {
        val curYaw = currentLiveHmdYaw()
        return wrapAngle(curYaw - anchorYaw)
    }

    /** Places the adaptive studio glass HUD down-left of the user's current heading, keeping the canvas wide open. */
    private fun placePanels() {
        val loadingYawRot = Quat.fromYaw(anchorYaw)
        val loadingFwd = loadingYawRot.rotate(Vec3.FORWARD)

        loadingPanelEntity?.let { p ->
            val show = isLoadingMirror
            if (loadingShown != show) {
                p.enabled = show
                loadingShown = show
            }
            if (show) {
                p.transform().apply {
                    setPosition((anchor + loadingFwd * 1.75f + Vec3(0f, 0.24f, 0f)).sdk())
                    setQuaternion(loadingYawRot.sdk())
                }
            }
        }

        val hudRotBase = Quat.fromYaw(hudYaw)
        val hudFwd = hudRotBase.rotate(Vec3.FORWARD)
        val hudRight = hudRotBase.rotate(Vec3.RIGHT)
        val headOrigin = if (hasRealHmdPose) latestHmdPos else anchor

        val layout = panel
        val showMain = layout.showMain(isLoadingMirror)
        controlPanelEntity?.let { p ->
            if (controlShown != showMain) {
                p.enabled = showMain
                controlShown = showMain
            }
            if (showMain) {
                val side = study.active || coordinator.landmarks.activeViewpointId == "easel"
                val panelPos = Vec3(headOrigin.x, anchor.y, headOrigin.z) +
                    hudFwd * (if (side) 1.14f else 1.68f) + hudRight * (if (side) -.63f else -.56f) + Vec3(0f, .018f, 0f)
                val panelRot = hudRotBase * Quat.axisAngle(Vec3.UP, 0.25f) * Quat.axisAngle(Vec3.RIGHT, -0.07f)
                if (!activePanelPose.visible || panelRot != activePanelPose.rotation ||
                    panelPos.distanceTo(activePanelPose.center) > .0005f) {
                    p.transform().apply {
                        setPosition(panelPos.sdk())
                        setQuaternion(panelRot.sdk())
                    }
                    activePanelPose = StagePanelPose(
                        visible = true,
                        center = panelPos,
                        rotation = panelRot,
                        halfWidth = .29f,
                        halfHeight = .22f,
                    )
                }
            } else if (activePanelPose.visible) {
                activePanelPose = StagePanelPose(visible = false)
            }
        }

        // Tiny reopen pill ONLY when HUD is hidden AND no controller is connected (so hand-only / semantic tests can reopen).
        // With controllers connected, pressing Y gives a 100% pure unobstructed painting view!
        val showReopen = layout.showReopen(isLoadingMirror, anyControllerConnectedMirror)
        reopenPanelEntity?.let { p ->
            if (reopenShown != showReopen) {
                p.enabled = showReopen
                reopenShown = showReopen
            }
            if (showReopen) {
                val pillPos = Vec3(headOrigin.x, anchor.y, headOrigin.z) +
                    hudFwd * 1.82f + hudRight * (-0.72f) + Vec3(0f, -0.42f, 0f)
                val pillRot = hudRotBase * Quat.axisAngle(Vec3.UP, 0.28f) * Quat.axisAngle(Vec3.RIGHT, -0.12f)
                p.transform().apply {
                    setPosition(pillPos.sdk())
                    setQuaternion(pillRot.sdk())
                }
            }
        }
    }

    private fun dispatchAudio(cue: AudioCue) {
        audio?.play(cue.clip, cue.volume, cue.rate)
    }

    private fun dispatchHaptic(cmd: HapticCommand) {
        val h = haptic ?: return
        val hand = if (cmd.hand == HandSide.LEFT) HandController.Left else HandController.Right
        val type = HandControllerHapticType(
            cmd.level.coerceIn(0, 255),
            cmd.frequency.coerceIn(40, 500),
            cmd.durationMs.coerceIn(0, 1000),
        )
        mainHandler.post { runCatching { h(type, hand) } }
    }
}

class OilPaintSystem : System() {
    override fun update(context: SceneUpdateContext) {
        OilPaintApp.tick(context.deltaTime)
    }
}
