package com.riba2534.stardrift

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.stardrift.audio.Sfx
import com.riba2534.stardrift.game.ChaseCamera
import com.riba2534.stardrift.game.DriveInput
import com.riba2534.stardrift.game.Dashboard
import com.riba2534.stardrift.game.GameEvent
import com.riba2534.stardrift.game.Garage
import com.riba2534.stardrift.game.Kart
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.RivalVisibility
import com.riba2534.stardrift.game.Vec3
import com.riba2534.stardrift.game.ViewMode
import com.riba2534.stardrift.game.Track
import com.riba2534.stardrift.game.TrackSample
import com.riba2534.stardrift.game.HandLatch
import com.riba2534.stardrift.game.Buttons
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.LapRecord
import com.riba2534.stardrift.audio.SpatialEngines
import com.riba2534.stardrift.render.SceneBuilder
import com.riba2534.stardrift.render.DialMesh
import com.riba2534.stardrift.render.SceneRefs
import com.riba2534.stardrift.render.sdk
import com.riba2534.stardrift.render.transform
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Compose-observable HUD snapshot, refreshed ~12 times per second from the game loop. */
class HudState {
    var meshActive by mutableStateOf(false)
    var garage by mutableStateOf<Garage?>(null)
    var phase by mutableStateOf(Phase.TITLE)
    var countdown by mutableIntStateOf(0)
    var speedKmh by mutableIntStateOf(0)
    var lap by mutableIntStateOf(1)
    var totalLaps by mutableIntStateOf(3)
    var place by mutableIntStateOf(1)
    var raceTime by mutableFloatStateOf(0f)
    var bestLap by mutableFloatStateOf(0f)
    var nitroCount by mutableIntStateOf(0)
    var nitroGauge by mutableFloatStateOf(0f)
    var chargeLevel by mutableIntStateOf(0)
    var chargeProgress by mutableFloatStateOf(0f)
    var drifting by mutableStateOf(false)
    var boosting by mutableStateOf(false)
    var banner by mutableStateOf("")
    var wheelMode by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var mode by mutableStateOf(Mode.RACE)
    var view by mutableStateOf(ViewMode.CHASE)
    var record by mutableFloatStateOf(0f)
    var firstTurbo by mutableIntStateOf(0)
    var sectors by mutableStateOf("")
    var finishTime by mutableFloatStateOf(0f)
    var standings by mutableStateOf(listOf<String>())
    // live input feedback and rotating control tips
    var steerInput by mutableFloatStateOf(0f)
    var throttleInput by mutableFloatStateOf(0f)
    var driftHeld by mutableStateOf(false)
    var tip by mutableStateOf("")
}

/** Process-wide game state shared by the Compose layer and the ECS system. */
object Game {
    val race = Race()
    val camera = ChaseCamera()
    val hud = HudState()
    private val left = HandLatch()
    private val right = HandLatch()
    private var prefs: SharedPreferences? = null
    private var saved: LapRecord? = null
    private var engines: SpatialEngines? = null
    private val distances = FloatArray(4)
    private var audioTimer = 0f
    private var ghostShown = false
    private var panelsDirty = true
    private var automaticCamera = true
    private var previousNanos = 0L
    private var frameIndex = 0

    var scene: SceneRefs? = null
    var sfx: Sfx? = null
    var controllers: ControllerTrackingProvider? = null
    var hmd: HMDTrackingProvider? = null
    var haptic: ((HandControllerHapticType, HandController) -> Unit)? = null
    var hudPanel: com.pico.spatial.core.ecs.Entity? = null
    var menuPanel: com.pico.spatial.core.ecs.Entity? = null
    private var hudShown: Boolean? = null
    private var menuShown: Boolean? = null
    internal var dial: DialMesh? = null
    private var dialMeters = 0f
    private var dialShown = false
    private var bannerChanged = false
    private val inspecting get() = HudProbe.ENABLED && HudProbe.inspect && race.mode == Mode.DEMO &&
        (race.phase == Phase.RACING || race.phase == Phase.COUNTDOWN)

    internal fun dialWidth(width: Float) {
        if (!width.isFinite() || width <= 0f || width == dialMeters) return
        dialMeters = width
        panelsDirty = true
        hudTimer = 0f
    }
    @Volatile private var resumed = false
    @Volatile private var focused = true
    private val active get() = resumed && focused

    private var anchor = Vec3(0f, 1.4f, 0f)
    private var anchorLook = Quat.IDENTITY
    private var anchorYaw = 0f
    private var anchored = false
    private var wheelMode = false
    private var hudTimer = 0f
    private var bannerTimer = 0f
    private var driftBuzz = 0f
    private var bumpCooldown = 0f
    private var titleSpin = 0f
    private var lastSparkLevel = -1
    private var lastExhaustNitro: Boolean? = null
    private var padPulse = 0f
    private var padPulseTimer = 0f
    private var inputSteer = 0f
    private var inputThrottle = 0f
    private var inputDrift = false

    private val main = Handler(Looper.getMainLooper())

    init {
        camera.mode = ViewMode.OVERVIEW
    }

    // ------------------------------------------------------------------ public actions

    fun startRace(mode: Mode = Mode.RACE) {
        if (!active) return
        race.startCountdown(mode)
        camera.mode = ViewMode.CHASE
        camera.snap()
        resetPresentation()
        sfx?.resumeAll(withMusic = true)
    }

    fun garage(view: Garage) {
        if (!active || race.phase != Phase.TITLE) return
        hud.garage = view
        panelsDirty = true
    }

    private fun resetPresentation() {
        hud.garage = null
        panelsDirty = true
        hud.banner = ""
        bannerChanged = false
        left.reset()
        right.reset()
        inputSteer = 0f
        inputThrottle = 0f
        inputDrift = false
        lastSparkLevel = -1
        lastExhaustNitro = null
        driftBuzz = 0f
        bumpCooldown = 0f
        bannerTimer = 0f
        padPulse = 0f
        padPulseTimer = 0f
        audioTimer = 0f
        hudTimer = 0f
        previousNanos = 0L
        if (HudProbe.ENABLED) HudProbe.resetTelemetry()
        frameIndex = 0
        automaticCamera = true
        main.removeCallbacksAndMessages(null)
    }

    fun title() {
        race.backToTitle()
        camera.mode = ViewMode.OVERVIEW
        resetPresentation()
        engines?.pause()
        if (active) sfx?.resumeAll(withMusic = true)
    }

    fun attach(context: Context, refs: SceneRefs) {
        prefs = context.getSharedPreferences("lap_records", Context.MODE_PRIVATE)
        val encoded = prefs?.getString(Track.ROUTE, null)
        race.record = if (encoded == null) null else runCatching {
            LapRecord.decode(Base64.decode(encoded, Base64.NO_WRAP), race.track)
        }.getOrNull()
        saved = race.record
        scene = refs
        engines = SpatialEngines.create(refs)
        hudShown = null
        menuShown = null
        ghostShown = false
        title()
        recenter()
    }

    fun detach() {
        scene = null
        dial = null
        dialMeters = 0f
        dialShown = false
        hud.meshActive = false
        haptic = null
        controllers = null
        hmd = null
        hudPanel = null
        menuPanel = null
        engines?.release()
        engines = null
        prefs = null
        resetPresentation()
        resumed = false
        focused = true
    }

    fun focus(resume: Boolean = resumed, focus: Boolean = focused) {
        if (resume == resumed && focus == focused) return
        resumed = resume
        focused = focus
        previousNanos = 0
        left.reset()
        right.reset()
        if (!active) {
            race.pause(true)
            main.removeCallbacksAndMessages(null)
            engines?.pause()
            sfx?.pauseAll()
        } else {
            if (!race.paused) sfx?.resumeAll(withMusic = true)
            recenter()
        }
    }

    fun togglePause() {
        if (!active || race.phase == Phase.TITLE || race.phase == Phase.FINISHED) return
        race.pause(!race.paused)
        previousNanos = 0
        hudTimer = 0f
        left.reset()
        right.reset()
        if (race.paused) {
            main.removeCallbacksAndMessages(null)
            engines?.pause()
            sfx?.pauseAll()
        } else sfx?.resumeAll(withMusic = true)
    }

    fun recenter() {
        anchored = false
        panelsDirty = true
    }

    private fun changeView(view: ViewMode) {
        if (view == camera.mode) return
        camera.mode = view
        camera.snap()
        panelsDirty = true
    }

    fun onInput(data: ControllerActionData) {
        if (!active || scene == null) return
        val now = SystemClock.elapsedRealtime()
        val l = data.left
        val r = data.right
        left.push(Buttons(HandLatch.mask(l.xButtonPressed, l.yButtonPressed, l.thumbstickPressed,
            l.gripPressed || l.gripValue > 0.6f), l.thumbstickValue.x, l.thumbstickValue.y, l.triggerValue), now)
        right.push(Buttons(HandLatch.mask(r.aButtonPressed, r.bButtonPressed, r.thumbstickPressed,
            r.gripPressed || r.gripValue > 0.6f), r.thumbstickValue.x, r.thumbstickValue.y, r.triggerValue), now)
    }

    fun tick() {
        val sc = scene ?: return
        if (!active) return
        val now = SystemClock.elapsedRealtimeNanos()
        val elapsed = if (previousNanos == 0L) 0L else now - previousNanos
        previousNanos = now
        val dt = elapsed / 1e9f
        if (HudProbe.ENABLED) HudProbe.begin()
        if (!anchored) tryAnchor()
        val di = readInput(dt)
        val wasPaused = race.paused
        race.update(if (previousNanos == 0L) 0f else dt, di)
        if (!wasPaused && race.paused) {
            engines?.pause()
            sfx?.pauseAll()
        }
        if (!race.paused) bumpCooldown -= dt
        for (i in race.events.indices) onEvent(race.events[i])
        if (race.record !== saved) {
            saved = race.record
            saved?.let { lap ->
                prefs?.edit { putString(Track.ROUTE, Base64.encodeToString(lap.encode(), Base64.NO_WRAP)) }
            }
        }
        val frameTime = if (race.paused) 0f else dt
        if (race.mode == Mode.DEMO && automaticCamera && race.phase == Phase.RACING) {
            changeView(if (race.player.progress in 225f..485f) ViewMode.COCKPIT else ViewMode.CHASE)
        }
        applyTransforms(sc, frameTime)
        updateEffects(sc, frameTime)
        audioTimer -= dt
        if (!race.paused && audioTimer <= 0f) {
            if (HudProbe.ENABLED) HudProbe.hit(2)
            updateAudio(race.driving)
            audioTimer = 1f / 30f
        }
        updateHud(dt, di)
        placePanels()
        if (elapsed > 0 && previousNanos != 0L) {
            // Distant karts rotate through three update groups in both builds.
            frameIndex++
            if (HudProbe.ENABLED) {
                HudProbe.sample(frameIndex, elapsed, dt, race, camera.mode)?.let {
                    android.util.Log.i("StarDriftInput", it)
                }
            }
        }
    }

    private fun tryAnchor() {
        val pose = hmd?.latestData?.hmdPose ?: return
        val p = pose.position
        val r = pose.rotation
        if (!validPose(p, r.x, r.y, r.z, r.w)) return
        anchorLook = Quat(r.x, r.y, r.z, r.w).normalized()
        val f = anchorLook.rotate(Vec3(0f, 0f, -1f))
        if (f.x * f.x + f.z * f.z < 0.01f) return
        anchor = Vec3(p.x, p.y, p.z)
        anchorYaw = atan2(-f.x, -f.z)
        anchored = true
        panelsDirty = true
    }

    private fun validPose(p: Vector3, x: Float, y: Float, z: Float, w: Float) =
        p.x.isFinite() && p.y.isFinite() && p.z.isFinite() &&
            x * x + y * y + z * z + w * w in 0.5f..1.5f &&
            abs(p.x) + abs(p.y) + abs(p.z) + abs(x) + abs(y) + abs(z) > 0.0001f

    private fun tracked(pose: ControllerPose?) = pose != null && pose.rotation.let {
        validPose(pose.position, it.x, it.y, it.z, it.w)
    }

    private fun readInput(dt: Float): DriveInput {
        val now = SystemClock.elapsedRealtime()
        val poses = controllers?.latestData
        val l = left.take(now, tracked(poses?.left))
        val r = right.take(now, tracked(poses?.right))
        val a = r.pressed and HandLatch.PRIMARY != 0
        val x = l.pressed and HandLatch.PRIMARY != 0
        val stick = l.pressed and HandLatch.STICK != 0
        if (r.pressed and HandLatch.STICK != 0) recenter()
        if (hud.garage != null) {
            if (a) title()
            else if (r.pressed and HandLatch.SECONDARY != 0) garage(if (hud.garage == Garage.DASH) Garage.BODY else Garage.DASH)
            return DriveInput()
        }
        if (race.phase == Phase.TITLE || race.phase == Phase.FINISHED) {
            if (a) startRace(race.mode) else if (x) startRace(Mode.PRACTICE)
            return DriveInput()
        }
        if (race.mode != Mode.DEMO && (l.lost || r.lost) && !race.paused) {
            togglePause()
            return DriveInput()
        }
        if (stick || race.paused && a) {
            togglePause()
            return DriveInput()
        }
        if (race.paused) {
            if (x) startRace(race.mode)
            if (r.pressed and HandLatch.SECONDARY != 0) title()
            return DriveInput()
        }
        if (r.pressed and HandLatch.SECONDARY != 0) {
            automaticCamera = false
            changeView(ViewMode.entries[(camera.mode.ordinal + 1) % ViewMode.entries.size])
        }
        if (l.pressed and HandLatch.SECONDARY != 0) {
            wheelMode = !wheelMode
            flash(if (wheelMode) "双手倾斜转向" else "任意摇杆左右转向")
        }
        val rx = r.buttons.x
        val zoom = r.buttons.y
        if (abs(zoom) > 0.3f && abs(zoom) > abs(rx) && camera.mode == ViewMode.CHASE) {
            camera.distance -= zoom * dt * 3.5f
        }
        val ls = HandLatch.deadzone(l.buttons.x)
        val rs = if (abs(rx) >= abs(zoom)) HandLatch.deadzone(rx) else 0f
        var steer = if (abs(ls) >= abs(rs)) ls else rs
        if (wheelMode && tracked(poses?.left) && tracked(poses?.right)) wheelSteer()?.let { steer = it }
        val grip = (l.buttons.down or r.buttons.down or l.pressed or r.pressed) and HandLatch.GRIP != 0
        inputSteer = steer
        inputThrottle = r.buttons.trigger
        inputDrift = grip
        return DriveInput(inputThrottle, l.buttons.trigger, steer, grip, race.phase == Phase.RACING && (a || x))
    }

    /** Steering from the tilt of the line between both controllers (held like a wheel). */
    private fun wheelSteer(): Float? {
        val data = controllers?.latestData ?: return null
        val lp = data.left?.position ?: return null
        val rp = data.right?.position ?: return null
        val dx = rp.x - lp.x
        val dy = rp.y - lp.y
        val dz = rp.z - lp.z
        val horiz = sqrt(dx * dx + dz * dz)
        if (horiz < 0.08f) return null
        val tilt = atan2(dy, horiz) // right hand lower -> negative -> steer right
        val s = (-tilt / 0.7f).coerceIn(-1f, 1f)
        return if (abs(s) < 0.06f) 0f else s
    }

    // ------------------------------------------------------------------ rendering

    private fun applyTransforms(sc: SceneRefs, dt: Float) {
        val playerSample = race.track.sampleAt(race.player.s)
        camera.update(race.player, playerSample, dt)
        val origin = playerSample.pos + playerSample.right * race.player.d
        val garage = hud.garage
        val basePose = if (garage != null) {
            garage.pose(playerSample, origin, anchor, anchorLook)
        } else if (race.phase == Phase.TITLE) {
            titleSpin += dt * 0.12f
            val base = camera.rootPose(race, anchor, anchorYaw)
            // slowly turn the diorama around its own center
            val t = race.track
            val center = (t.minBound + t.maxBound) * 0.5f
            val spin = Quat.axisAngle(Vec3.UP, titleSpin)
            val rot = base.rotation * spin
            val pivot = base.position + base.rotation.rotate(center * base.scale)
            base.copy(position = pivot - rot.rotate(center * base.scale), rotation = rot)
        } else {
            camera.rootPose(race, anchor, anchorYaw)
        }
        val pose = if (HudProbe.ENABLED && inspecting)
            HudProbe.inspection(basePose, anchor, anchorYaw, anchorLook) else basePose
        sc.worldPose.update(pose.position, pose.rotation)
        sc.worldPose.scale(Vec3(pose.scale, pose.scale, pose.scale))
        sc.skyPose.update(anchor, pose.rotation)
        for (i in race.karts.indices) {
            val k = race.karts[i]
            val vis = sc.karts[i]
            val sample = if (i == 0) playerSample else race.track.sampleAt(k.s)
            val pos = sample.pos + sample.right * k.d
            distances[i] = (pos - origin).length()
            val visible = i == 0 || (garage == null && race.mode != Mode.PRACTICE && !k.finished)
            if (visible != vis.visible) {
                vis.visible = visible
                vis.root.enabled = visible
            }
            if (visible) {
                vis.rival?.update(RivalVisibility.opacity(camera, pos))
                placeKart(sc, i, k, sample, pos)
            }
        }
        val ghost = race.ghost()
        val show = ghost != null && abs(race.track.delta(race.player.s, ghost.s)) > 2.4f
        if (show != ghostShown) {
            sc.ghost.enabled = show
            ghostShown = show
        }
        if (show) {
            val f = race.track.wrap(ghost.s) / race.track.samples[1].s
            val path = race.track.samples
            val a = path[f.toInt() % path.size]
            val b = path[(f.toInt() + 1) % path.size]
            val alpha = f - f.toInt()
            val forward = Vec3.lerp(a.forward, b.forward, alpha)
            val right = Vec3.lerp(a.right, b.right, alpha)
            sc.ghostPose.update(Vec3.lerp(a.pos, b.pos, alpha) + right * ghost.d,
                Quat.lookRotation(forward * cos(ghost.yaw) - right * sin(ghost.yaw), Vec3.lerp(a.up, b.up, alpha)))
        }
    }

    private fun placePanels() {
        val menu = hud.garage == null && (race.paused || race.phase == Phase.TITLE || race.phase == Phase.FINISHED)
        val showDial = !menu && hud.garage == null && hud.meshActive
        val panel = !menu && !showDial
        if (!panelsDirty && menuShown == menu && hudShown == panel && dialShown == showDial) return
        val rot = Quat.axisAngle(Vec3.UP, anchorYaw)
        val forward = rot.rotate(Vec3(0f, 0f, -1f))
        val raceRot = if (HudProbe.ENABLED && inspecting) HudProbe.panelRotation(anchorLook) else rot
        dial?.entity?.let {
            if (dialShown != showDial) { it.enabled = showDial; dialShown = showDial }
            if (showDial) it.transform().apply {
                val size = dialMeters * 1.86f
                setScaleVector(Vector3(size, size, size))
                setPosition((anchor + raceRot.rotate(Vec3(0f, 0.58f, -1.62f))).sdk())
                setQuaternion((raceRot * Quat.axisAngle(Vec3(1f, 0f, 0f), 0.30f)).sdk())
            }
        }
        hudPanel?.let {
            if (hudShown != panel) { it.enabled = panel; hudShown = panel }
            if (panelsDirty) it.transform().apply {
                val preview = hud.garage != null
                // Keep panels outside the near fade zone, with the action row above the bonnet.
                val size = if (preview) 1.52f else 1.86f
                val hudRot = if (preview) anchorLook else raceRot
                val offset = if (preview) Vec3(0f, 0.44f, -1.62f) else Vec3(0f, 0.58f, -1.62f)
                setScaleVector(Vector3(size, size, size))
                setPosition((anchor + hudRot.rotate(offset)).sdk())
                setQuaternion((hudRot * Quat.axisAngle(Vec3(1f, 0f, 0f), 0.30f)).sdk())
            }
        }
        menuPanel?.let {
            if (menuShown != menu) { it.enabled = menu; menuShown = menu }
            if (panelsDirty) it.transform().apply {
                setScaleVector(Vector3(1.64f, 1.64f, 1.64f))
                setPosition((anchor + forward * 1.45f + Vec3.UP * 0.19f).sdk())
                setQuaternion((rot * Quat.axisAngle(Vec3(1f, 0f, 0f), 0.13f)).sdk())
            }
        }
        panelsDirty = false
    }

    private fun placeKart(sc: SceneRefs, i: Int, k: Kart, smp: TrackSample, pos: Vec3) {
        val vis = sc.karts[i]
        val cockpit = i == 0 && (camera.mode == ViewMode.COCKPIT || hud.garage == Garage.DASH)
        if (i == 0) {
            sc.yokePose.update(Vec3(0f, 0.79f, -0.40f), Quat.axisAngle(Vec3(0f, 0f, -1f), k.steering * 0.72f))
            val rpm = 0.12f + 0.88f * (abs(k.v) / Kart.MAX_SPEED).coerceAtMost(1f)
            sc.revPose.scale(Vec3((rpm * 50).toInt() / 50f, 1f, 1f))
        }
        if (vis.driverVisible == cockpit) {
            vis.driverVisible = !cockpit
            vis.driver.enabled = !cockpit
        }
        val yaw = k.visualYaw
        val dir = smp.forward * cos(yaw) - smp.right * sin(yaw)
        val rot = Quat.lookRotation(dir, smp.up)
        vis.pose.update(pos, rot)
        // Keep the complete silhouette in both eyes. At 60 m, 3 cm of suspension travel
        // subtends 0.029 degrees. Stagger only articulation updates for distant opponents.
        if (i != 0 && distances[i] > 60f && (frameIndex + i) % 3 != 0 && !k.finished) return
        val lean = if (cockpit) 0f else (k.turnRate * k.v * 0.0035f).coerceIn(-0.09f, 0.09f)
        val hop = if (!cockpit && k.hop > 0f) sin(k.hop / 0.18f * Math.PI.toFloat()) * 0.065f else 0f
        val shell = Quat.axisAngle(Vec3(0f, 0f, -1f), -lean)
        val pivot = Vec3(0f, 0.38f, 0f)
        vis.shellPose.update(pivot - shell.rotate(pivot) + Vec3.UP * hop, shell)
        for (j in Kart.WHEELS.indices) {
            val wheel = Kart.WHEELS[j]
            val center = Vec3(wheel.x, 0f, wheel.z)
            val h = race.track.suspensionHeight(smp.s, pos + rot.rotate(center), smp.up)
            val steer = Quat.axisAngle(Vec3.UP, k.steerAngle(j))
            val roll = Quat.axisAngle(Vec3(1f, 0f, 0f), k.wheelSpin[j])
            vis.wheelPoses[j].update(center + Vec3.UP * (h + wheel.radius), steer * roll)
        }
        val flicker = 0.92f + 0.16f * sin(race.raceTime * 34f + i)
        val len = when {
            k.nitroTime > 0f -> 1.7f
            k.boostTime > 0f -> 1.1f
            k.v > 1f -> 0.25f + 0.25f * (k.v / Kart.MAX_SPEED).coerceIn(0f, 1f)
            else -> 0.05f
        }
        // Scaling Z only keeps both plume mouths on their respective nozzles.
        vis.flamePose.scale(Vec3(1f, 1f, if (k.v > 1f) len * flicker else len))
    }

    private fun updateEffects(sc: SceneRefs, dt: Float) {
        val pk = race.player
        val sparking = !race.paused && race.phase == Phase.RACING && pk.drifting && pk.v > 8f
        for (s in sc.driftSparks) if (s.isEmitting != sparking) s.isEmitting = sparking
        if (sparking && pk.chargeLevel != lastSparkLevel) {
            lastSparkLevel = pk.chargeLevel
            val (a, b) = when (pk.chargeLevel) {
                0 -> Color4(1f, 1f, 1f, 1f) to Color4(0.6f, 0.6f, 0.7f, 0f)
                1 -> Color4(0.6f, 0.9f, 1f, 1f) to Color4(0.1f, 0.4f, 1f, 0f)
                2 -> Color4(1f, 0.85f, 0.3f, 1f) to Color4(1f, 0.35f, 0f, 0f)
                else -> Color4(1f, 0.5f, 1f, 1f) to Color4(0.55f, 0.1f, 1f, 0f)
            }
            for (s in sc.driftSparks) s.mainSimulation.colorGradient = SceneBuilder.gradient(a, b)
        }
        if (!sparking) lastSparkLevel = -1

        val boosting = !race.paused && race.phase == Phase.RACING && pk.boosting
        if (sc.exhaust.isEmitting != boosting) sc.exhaust.isEmitting = boosting
        val nitro = pk.nitroTime > 0f
        if (boosting && lastExhaustNitro != nitro) {
            lastExhaustNitro = nitro
            val g = if (nitro) SceneBuilder.gradient(Color4(0.4f, 0.95f, 1f, 1f), Color4(1f, 0.1f, 0.85f, 0f))
            else SceneBuilder.gradient(Color4(1f, 0.95f, 0.5f, 1f), Color4(1f, 0.3f, 0f, 0f))
            sc.exhaust.mainSimulation.colorGradient = g
        }
        val warp = !race.paused && race.phase == Phase.RACING && camera.mode == ViewMode.CHASE && (boosting || pk.v > 33f)
        if (sc.warp.isEmitting != warp) sc.warp.isEmitting = warp

        // pulse the boost pads at ~15 Hz instead of every frame (material updates are not free)
        padPulse += dt
        padPulseTimer -= dt
        if (padPulseTimer <= 0f) {
            if (HudProbe.ENABLED) HudProbe.hit(4)
            padPulseTimer = 1f / 15f
            val k = 0.55f + 0.45f * (0.5f + 0.5f * sin(padPulse * 7f))
            sc.padMaterial.setBaseColor(Color4(2f * k, 2f * k, 2f * k, 1f))
        }

        // haptics: a light buzz on the drift side while drifting
        if (sparking) {
            driftBuzz -= dt
            if (driftBuzz <= 0f) {
                driftBuzz = 0.12f
                val hand = if (pk.driftDir < 0) HandController.Left else HandController.Right
                buzz(hand, 50 + pk.chargeLevel * 45, 260, 110)
            }
        }
    }

    private fun updateAudio(di: DriveInput) {
        val s = sfx ?: return
        val pk = race.player
        val engineOn = race.phase == Phase.RACING || race.phase == Phase.COUNTDOWN
        val spatial = engines
        if (spatial != null) for (i in race.karts.indices) {
            val audible = engineOn && (i == 0 || race.mode != Mode.PRACTICE) && camera.mode != ViewMode.OVERVIEW
            spatial.update(i, race.karts[i], distances[i], audible)
        }
        s.engine(engineOn && (spatial == null || camera.mode == ViewMode.OVERVIEW), (abs(pk.v) / Kart.MAX_SPEED).coerceIn(0f, 1.4f), di.throttle, pk.boosting)
        s.drift(engineOn && pk.drifting && pk.v > 8f, pk.chargeLevel / 3f)
    }

    private fun onEvent(e: GameEvent) {
        val s = sfx
        when (e) {
            is GameEvent.CountdownTick -> { s?.play("count_beep"); buzzBoth(90, 300, 40); flash("${e.n}") }
            GameEvent.Go -> { s?.play("go_beep"); buzzBoth(220, 200, 160); flash("出发") }
            is GameEvent.Lap -> if (e.kartId == 0) {
                s?.play("lap")
                flash(if (e.lap == race.totalLaps) "最后一圈" else "第 ${e.lap} 圈")
            }
            is GameEvent.Finish -> if (e.kartId == 0) {
                s?.play("finish"); buzzBoth(200, 250, 300)
                flash("第 ${e.place} 名完赛")
            }
            is GameEvent.ChargeLevel -> if (e.kartId == 0) {
                s?.play("charge_${e.level}", 0.8f)
                buzzBoth(70 + e.level * 60, 220, 60)
            }
            is GameEvent.MiniTurbo -> if (e.kartId == 0) {
                s?.play("boost", 0.6f + 0.13f * e.level)
                buzzBoth(150 + e.level * 30, 160, 180 + e.level * 40)
            }
            is GameEvent.Nitro -> if (e.kartId == 0) { s?.play("boost", 1f, 0.85f); buzzBoth(255, 120, 380); flash("氮气加速") }
            is GameEvent.NitroGained -> if (e.kartId == 0) { s?.play("pad_boost", 0.7f, 1.3f); flash("获得氮气") }
            is GameEvent.PadBoost -> if (e.kartId == 0) { s?.play("pad_boost"); buzzBoth(180, 180, 150) }
            is GameEvent.Hit -> if (e.kartId == 0) {
                s?.play("hit", 0.4f + 0.6f * e.strength)
                buzzBoth((120 + 135 * e.strength).toInt(), 90, 120)
            }
            is GameEvent.Bump -> if (bumpCooldown <= 0f) {
                buzzBoth(130, 140, 70)
                bumpCooldown = 0.18f
            }
            is GameEvent.DriftStart, is GameEvent.DriftEnd -> Unit
        }
    }

    private fun buzzBoth(level: Int, freq: Int, ms: Int) {
        buzz(HandController.Left, level, freq, ms)
        buzz(HandController.Right, level, freq, ms)
    }

    private fun buzz(hand: HandController, level: Int, freq: Int, ms: Int) {
        if (race.mode == Mode.DEMO || !active || race.paused) return
        val h = haptic ?: return
        val type = HandControllerHapticType(level.coerceIn(0, 255), freq.coerceIn(40, 500), ms.coerceIn(0, 1000))
        main.post { if (active && !race.paused && haptic === h) runCatching { h(type, hand) } }
    }

    private fun flash(text: String) {
        hud.banner = text
        bannerChanged = true
        bannerTimer = 1.6f
    }

    private fun updateHud(dt: Float, input: DriveInput) {
        bannerTimer -= dt
        if (bannerTimer <= 0f && hud.banner.isNotEmpty()) {
            hud.banner = ""
            bannerChanged = true
        }
        hudTimer -= dt
        val transition = hud.paused != race.paused || hud.phase != race.phase
        val refresh = hudTimer <= 0f || transition
        if (!refresh && !(bannerChanged && hud.meshActive)) return
        bannerChanged = false
        if (refresh) {
            hudTimer = 1f / 12f
            if (HudProbe.ENABLED) HudProbe.hit(1)
        }
        val racing = !race.paused && (race.phase == Phase.COUNTDOWN || race.phase == Phase.RACING)
        val mesh = dial
        if (racing && mesh != null && dialMeters > 0f) {
            try {
                val live = DriveInput(inputThrottle, steer = inputSteer, drift = inputDrift)
                val written = mesh.update(Dashboard.read(race, input, live, wheelMode, camera.mode, hud.banner))
                if (HudProbe.ENABLED && written) HudProbe.wrote(1)
                // Only transitions are observable by the menu. All moving data stays out of Compose.
                if (transition || !hud.meshActive) Snapshot.withMutableSnapshot {
                    hud.meshActive = true
                    hud.phase = race.phase
                    hud.mode = race.mode
                    hud.paused = false
                }
                return
            } catch (_: Exception) {
                mesh.entity.enabled = false
                dialShown = false
                dial = null
                panelsDirty = true
                android.util.Log.w("StarDriftScene", "Instrument update failed, using panel")
            }
        }
        if (racing) {
            if (HudProbe.ENABLED) HudProbe.wrote(if (HudProbe.atlas) 4 else 8)
            hud.meshActive = false
        }
        Snapshot.withMutableSnapshot { publishHud(input) }
    }

    private fun publishHud(input: DriveInput) {
        val pk = race.player
        hud.phase = race.phase
        hud.countdown = kotlin.math.ceil(race.countdown).toInt()
        hud.speedKmh = (abs(pk.v) * 3.6f).toInt()
        hud.lap = race.playerLapDisplay()
        hud.totalLaps = race.totalLaps
        hud.place = pk.place
        hud.raceTime = race.raceTime
        hud.bestLap = if (race.bestLap == Float.MAX_VALUE) 0f else race.bestLap
        hud.nitroCount = pk.nitroCount
        hud.nitroGauge = pk.nitroGauge
        hud.chargeLevel = pk.chargeLevel
        hud.chargeProgress = (pk.driftTime / 2.6f).coerceIn(0f, 1f)
        hud.drifting = pk.drifting
        hud.boosting = pk.boosting
        hud.wheelMode = wheelMode
        hud.paused = race.paused
        hud.mode = race.mode
        hud.view = camera.mode
        hud.record = race.record?.seconds ?: 0f
        hud.firstTurbo = race.firstTurbo
        val demo = race.mode == Mode.DEMO
        hud.steerInput = if (demo) race.driving.steer else inputSteer
        hud.throttleInput = if (demo) race.driving.throttle else inputThrottle
        hud.driftHeld = if (demo) race.driving.drift else inputDrift
        hud.tip = race.sectorNotice.ifEmpty { race.hint(input) }
        if (race.phase == Phase.FINISHED) {
            hud.sectors = race.lastSectorTimes()
            hud.finishTime = pk.finishTime
            val names = listOf("你", "蔚蓝", "翠影", "紫电")
            hud.standings = race.karts.sortedBy { it.place }.map { k ->
                val time = if (k.finished) formatTime(k.finishTime) else "行驶中"
                "${k.place}. ${names[k.id]}  $time"
            }
        }
    }

    fun formatTime(t: Float): String = Dashboard.clock(t)
}

/** Runs the game loop once per rendered frame. */
class RaceSystem : System() {
    override fun update(context: SceneUpdateContext) {
        Game.tick()
    }
}
