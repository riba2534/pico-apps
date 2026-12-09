package com.riba2534.iphoneduo.content

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.riba2534.iphoneduo.model.Display
import com.riba2534.iphoneduo.model.DuoSize
import com.riba2534.iphoneduo.model.Finish
import com.riba2534.iphoneduo.model.Grab
import com.riba2534.iphoneduo.model.Point
import com.riba2534.iphoneduo.model.Pose
import com.riba2534.iphoneduo.model.Rotation
import com.riba2534.iphoneduo.model.TwoHandGrab
import com.riba2534.iphoneduo.model.Viewpoint
import com.riba2534.iphoneduo.model.rayHits
import com.riba2534.iphoneduo.render.DuoScene
import com.riba2534.iphoneduo.render.point
import com.riba2534.iphoneduo.render.pose
import com.riba2534.iphoneduo.render.rotation
import com.riba2534.iphoneduo.render.transform
import com.pico.spatial.core.math.Vector3
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import com.riba2534.iphoneduo.model.PanelPlacement
import com.riba2534.iphoneduo.model.TableSurface
import com.riba2534.iphoneduo.model.exhibitionPose
import com.riba2534.iphoneduo.model.hoverAtTable
import com.riba2534.iphoneduo.model.phoneProjection
import com.riba2534.iphoneduo.model.placeControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "DuoExhibit"
internal const val EYE_PERMISSION = "com.picovr.permission.EYE_TRACKING"

class ExhibitController(private val context: Context, private val haptic: (HandController) -> Unit) : AutoCloseable {
    var ready by mutableStateOf(false); private set
    var loadError by mutableStateOf(false); private set
    var mixed by mutableStateOf(false); private set
    var finish by mutableStateOf(Finish.WHITE); private set
    var display by mutableStateOf(Display.LOCK); private set
    var fold by mutableFloatStateOf(180f); private set
    var zoom by mutableFloatStateOf(1f); private set
    var viewpoint by mutableStateOf(Viewpoint.RESET); private set
    var gazeEnabled by mutableStateOf(false); private set
    var showPanel by mutableStateOf(true); private set
    var panelAutoCollapsed by mutableStateOf(false); private set
    var deskLabel by mutableStateOf(""); private set

    private var scene: DuoScene? = null
    private var panel: Entity? = null
    private var anchor: Pose? = null
    private var lastPanelHead: Pose? = null
    private var lastPanelModel: Pose? = null
    private var lastPanelAngle = Float.NaN
    private var lastPanelZoom = Float.NaN
    private var lastPanelExpanded = false
    private var lastPanelPose: Pose? = null
    private var lastPanelScale = Float.NaN
    private var lastPanelVisible: Boolean? = null
    private var desk: TableSurface? = null
    private var deskJob: Job? = null
    private val deskScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var modelPose = Pose(Point.ORIGIN)
    private var lastPose: Pose? = null
    private var lastZoom = Float.NaN
    private var lastStudio: Boolean? = null
    private var autoOrient = true
    private var actualFold = 180f
    private var settleSound = false
    private var sourceMask = 0
    private var singleGrab: Grab? = null
    private var twoGrab: TwoHandGrab? = null
    private var prevButtons = 0
    private val controller = ControllerTrackingProvider()
    private val hands = HandTrackingProvider()
    private val head = HMDTrackingProvider()
    private val eyes = EyeTrackingProvider()
    private var nextPermissionCheck = 0L
    private var lastPermissionCheck = 0L
    private val actions = AtomicReference<ControllerActionData?>()
    private val listener = ControllerTrackingProvider.ControllerActionListener { actions.set(it) }
    private val sound = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val clips = listOf("button", "hinge", "snap").associateWith { name ->
        context.assets.openFd("duo/$name.wav").use { sound.load(it, 1) }
    }

    fun start() {
        controller.addControllerActionListener(listener)
        Log.i(TAG, "Tracking hmd=${head.start()} controller=${controller.start()} hands=${hands.start()}")
    }

    fun setPanel(entity: Entity) {
        panel = entity
        updatePanel(currentHead())
    }

    fun attach(scene: DuoScene) {
        this.scene = scene
        ready = true
    }

    fun failed() { loadError = true }

    private fun currentHead(): Pose {
        val src = head.latestData?.hmdPose
        if (src != null && src.position.point().finite()) return Pose(src.position.point(), src.rotation.rotation())
        return Pose(Point(0f, 1.55f, 0f))
    }

    private fun updatePanel(head: Pose) {
        val entity = panel ?: return
        if (lastPanelHead == head && lastPanelModel == modelPose && lastPanelAngle == actualFold &&
            lastPanelZoom == zoom && lastPanelExpanded == showPanel) return
        val bounds = phoneProjection(head, modelPose, actualFold, zoom)
        val full = if (showPanel) placeControls(bounds, collapsed = false) else null
        val placement: PanelPlacement? = full ?: placeControls(bounds, collapsed = true)
        panelAutoCollapsed = showPanel && full == null
        val visible = placement != null
        if (visible != lastPanelVisible) {
            entity.enabled = visible
            lastPanelVisible = visible
        }
        if (placement != null) {
            val position = head * Pose(placement.center)
            val prior = lastPanelPose
            if (prior == null || (prior.point - position.point).length() > .002f ||
                (prior.rotation.apply(Point.FORWARD) dot position.rotation.apply(Point.FORWARD)) < .999995f) {
                entity.pose(position)
                lastPanelPose = position
            }
            val scale = placement.scale
            if (scale != lastPanelScale) {
                entity.transform().setScaleVector(Vector3(scale, scale, scale))
                lastPanelScale = scale
            }
        }
        lastPanelHead = head
        lastPanelModel = modelPose
        lastPanelAngle = actualFold
        lastPanelZoom = zoom
        lastPanelExpanded = showPanel
    }

    fun placeOnDesk() {
        if (!mixed || deskJob?.isActive == true) return
        deskJob = deskScope.launch {
            deskLabel = "正在查找桌面"
            try {
                if (!hasSpatialPermission(context)) {
                    deskLabel = "需授权空间数据"
                    return@launch
                }
                val view = currentHead()
                val table = detectDesk(view)
                if (!mixed) return@launch
                if (table == null) {
                    deskLabel = "未识别到桌面，可直接抓取摆放"
                    Log.i(TAG, "No usable table anchor; retained current exhibit pose")
                    return@launch
                }
                cancelGrab()
                autoOrient = false
                desk = table
                zoom = 1f
                fold = 110f
                modelPose = hoverAtTable(view, table)
                deskLabel = "已悬停于桌面"
                Log.i(TAG, "Table anchor placed exhibit at 1:1 scale")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (unavailable: Exception) {
                deskLabel = "桌面不可用，可直接抓取摆放"
                Log.w(TAG, "Table detection unavailable; retained current exhibit pose", unavailable)
            }
        }
    }

    private fun clearDeskPose() {
        deskJob?.cancel()
        desk = null
        deskLabel = ""
    }

    fun chooseMixed(value: Boolean) {
        if (value == mixed) return
        mixed = value
        if (!value) {
            if (desk != null) setView(Viewpoint.RESET)
            clearDeskPose()
        }
        click()
        Log.i(TAG, "Mode=${if (mixed) "MR (Mixed Stage, studio hidden)" else "VR (opaque studio)"}")
    }

    fun chooseFinish(value: Finish) {
        finish = value
        click()
        Log.i(TAG, "Finish=${value.assetKey}")
    }

    fun chooseDisplay(value: Display) {
        display = value
        click()
        Log.i(TAG, "Display=$value")
    }

    fun setFold(value: Float, autoFace: Boolean = false, report: Boolean = false) {
        if (!value.isFinite()) return
        val target = value.coerceIn(0f, 180f)
        if (abs(target - fold) > 10f) play("hinge", .30f)
        if (target != fold) settleSound = target == 0f || target == 110f || target == 180f
        if (autoFace) {
            clearDeskPose()
            cancelGrab()
            autoOrient = true
            viewpoint = Viewpoint.RESET
        }
        fold = target
        if (report) Log.i(TAG, "Fold target=${fold.roundToInt()}")
    }

    fun zoom(value: Float) {
        zoom = DuoSize.scale(value)
        Log.i(TAG, "Scale=$zoom")
    }

    fun togglePanel() {
        if (panelAutoCollapsed) {
            setView(Viewpoint.RESET)
            showPanel = true
        } else {
            showPanel = !showPanel
        }
        click()
    }

    fun setView(view: Viewpoint) {
        clearDeskPose()
        cancelGrab()
        val head = currentHead()
        anchor = head
        viewpoint = view
        zoom = view.zoom
        setFold(view.fold, report = true)
        autoOrient = true
        click()
        Log.i(TAG, "View=${view.name}, zoom=$zoom")
    }

    private fun click() = play("button", .26f)
    private fun play(name: String, volume: Float) {
        sound.play(clips.getValue(name), volume, volume, 1, 0, 1f)
    }

    fun waitForGazePermission() {
        val now = SystemClock.elapsedRealtime()
        nextPermissionCheck = now
        lastPermissionCheck = now + 30000L
    }

    private fun checkGazePermission() {
        val now = SystemClock.elapsedRealtime()
        if (gazeEnabled || now < nextPermissionCheck || now > lastPermissionCheck) return
        if (context.checkSelfPermission(EYE_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            val result = eyes.start()
            gazeEnabled = result.name == "SUCCESS" || result.name == "PENDING"
            Log.i(TAG, "Eye tracking: $result")
            lastPermissionCheck = 0L
        } else {
            nextPermissionCheck = now + 500L
        }
    }

    fun tick(dt: Float) {
        val stage = scene ?: return
        val head = currentHead()
        val reference = anchor ?: head.also { anchor = it }
        if (lastStudio != mixed) {
            stage.studio.pose(reference)
            stage.studio.enabled = !mixed
            lastStudio = mixed
        }
        if (abs(fold - actualFold) > .15f) {
            actualFold += (fold - actualFold) * (1f - exp(-13f * dt.coerceIn(0f, .067f)))
        } else if (actualFold != fold) {
            actualFold = fold
            if (settleSound) {
                settleSound = false
                play(if (fold == 0f) "snap" else "hinge", .39f)
                val input = actions.get()
                if (input?.left?.triggerPressed == true || input?.left?.gripPressed == true) haptic(HandController.Left)
                if (input?.right?.triggerPressed == true || input?.right?.gripPressed == true) haptic(HandController.Right)
            }
        }
        checkGazePermission()
        if (autoOrient) modelPose = exhibitionPose(viewpoint, reference, actualFold, zoom)
        updateInput(dt)
        updatePanel(head)
        stage.setDeskShadow(desk?.center)
        stage.setFold(actualFold)
        stage.setFinish(finish)
        stage.setDisplay(actualFold, display)
        if (lastPose != modelPose) {
            stage.root.pose(modelPose)
            lastPose = modelPose
        }
        if (lastZoom != zoom) {
            stage.root.transform().setScaleVector(Vector3(zoom, zoom, zoom))
            lastZoom = zoom
        }
    }

    private data class Input(val source: Pose, val ray: Pose)

    private fun handInput(pinch: HandPinch?, aim: HandAim?, active: Boolean): Input? {
        if (pinch == null || !pinch.isReady || pinch.pinchValue < (if (active) .62f else .83f)) return null
        val pose = Pose(pinch.pinchPose.position.point(), pinch.pinchPose.rotation.rotation())
        if (!pose.point.finite()) return null
        val gaze = if (gazeEnabled) eyes.latestData?.eyePose else null
        val gazeRay = gaze?.let { Pose(it.position.point(), it.rotation.rotation()) }
        val ray = when {
            gazeRay != null && rayHits(gazeRay, modelPose.point, .083f * zoom) -> gazeRay
            aim?.isReady == true -> Pose(aim.aimPose.position.point(), aim.aimPose.rotation.rotation())
            else -> pose
        }
        return Input(pose, ray)
    }

    private fun updateInput(dt: Float) {
        val press = actions.get()
        val pc = controller.latestData
        val ph = hands.latestData
        val l = pc?.left?.let { pose ->
            if (press?.left?.triggerPressed == true || press?.left?.gripPressed == true) {
                Pose(pose.position.point(), pose.rotation.rotation()).takeIf { it.point.finite() }?.let { Input(it, it) }
            } else null
        } ?: handInput(ph?.leftPinch, ph?.leftAim, sourceMask and 1 != 0)
        val r = pc?.right?.let { pose ->
            if (press?.right?.triggerPressed == true || press?.right?.gripPressed == true) {
                Pose(pose.position.point(), pose.rotation.rotation()).takeIf { it.point.finite() }?.let { Input(it, it) }
            } else null
        } ?: handInput(ph?.rightPinch, ph?.rightAim, sourceMask and 2 != 0)
        val radius = .083f * zoom
        fun active(input: Input?): Boolean = input != null && (
            sourceMask != 0 || rayHits(input.ray, modelPose.point, radius) ||
                rayHits(input.source, modelPose.point, radius * .75f)
        )
        val mask = (if (active(l)) 1 else 0) or (if (active(r)) 2 else 0)
        if (mask != sourceMask) {
            val source = if (mask == 1) l!!.source else r?.source
            singleGrab = if (mask in 1..2 && source != null) Grab(source, modelPose) else null
            twoGrab = if (mask == 3) TwoHandGrab(l!!.source.point, r!!.source.point, modelPose, zoom) else null
            sourceMask = mask
            if (mask != 0) {
                autoOrient = false
                clearDeskPose()
            }
        }
        when (mask) {
            1 -> singleGrab?.let { modelPose = it.follow(l!!.source) }
            2 -> singleGrab?.let { modelPose = it.follow(r!!.source) }
            3 -> twoGrab?.let {
                val (pose, newZoom) = it.follow(l!!.source.point, r!!.source.point)
                modelPose = pose
                zoom = newZoom
            }
        }
        if (press != null) {
            val buttons = (if (press.right.aButtonPressed) 1 else 0) or (if (press.left.xButtonPressed) 2 else 0)
            val first = buttons and prevButtons.inv()
            if (first and 1 != 0) togglePanel()
            if (first and 2 != 0) setView(Viewpoint.RESET)
            prevButtons = buttons
            if (mask == 1 || mask == 2) {
                val thumb = (if (mask == 1) press.left else press.right).thumbstickValue
                if (abs(thumb.y) > .20f) setFold(fold + 82f * thumb.y * dt)
            }
        }
    }

    private fun cancelGrab() {
        sourceMask = 0
        singleGrab = null
        twoGrab = null
    }

    override fun close() {
        deskScope.cancel()
        scene?.close()
        scene = null
        controller.removeControllerActionListener(listener)
        controller.stop()
        hands.stop()
        if (gazeEnabled) eyes.stop()
        head.stop()
        sound.release()
    }

}

class ExhibitSystem : System() {
    override fun update(context: SceneUpdateContext) { exhibit?.tick(context.deltaTime) }
    companion object { var exhibit: ExhibitController? = null }
}
