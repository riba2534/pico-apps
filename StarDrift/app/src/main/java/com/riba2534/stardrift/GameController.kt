package com.riba2534.stardrift

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.stardrift.audio.Sfx
import com.riba2534.stardrift.game.ChaseCamera
import com.riba2534.stardrift.game.DriveInput
import com.riba2534.stardrift.game.GameEvent
import com.riba2534.stardrift.game.Kart
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Race
import com.riba2534.stardrift.game.Vec3
import com.riba2534.stardrift.game.ViewMode
import com.riba2534.stardrift.game.damp
import com.riba2534.stardrift.render.SceneBuilder
import com.riba2534.stardrift.render.SceneRefs
import com.riba2534.stardrift.render.sdk
import com.riba2534.stardrift.render.transform
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Compose-observable HUD snapshot, refreshed ~12 times per second from the game loop. */
class HudState {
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
    var overview by mutableStateOf(false)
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
    val input = AtomicReference<ControllerActionData?>(null)

    var scene: SceneRefs? = null
    var sfx: Sfx? = null
    var controllers: ControllerTrackingProvider? = null
    var hmd: HMDTrackingProvider? = null
    var haptic: ((HandControllerHapticType, HandController) -> Unit)? = null
    var hudPanel: com.pico.spatial.core.ecs.Entity? = null
    var menuPanel: com.pico.spatial.core.ecs.Entity? = null
    private var hudShown: Boolean? = null
    private var menuShown: Boolean? = null
    @Volatile var paused = false

    private var anchor = Vec3(0f, 1.4f, 0f)
    private var anchorYaw = 0f
    private var anchored = false
    private var anchorWait = 0f
    private var wheelMode = false
    private var prev: ControllerActionData? = null
    private var hudTimer = 0f
    private var bannerTimer = 0f
    private var driftBuzz = 0f
    private var titleSpin = 0f
    private var lastSparkLevel = -1
    private var lastExhaustNitro: Boolean? = null
    private var padPulse = 0f
    private var padPulseTimer = 0f
    private var logTimer = 0f
    private var inputSteer = 0f
    private var inputThrottle = 0f
    private var inputDrift = false

    private val tips = listOf(
        "右扳机 = 油门    左扳机 = 刹车",
        "推任意摇杆左右 = 转向",
        "转弯时捏住侧面握把键 = 漂移，捏得越久集气越多",
        "松开握把键 = 喷射加速（集气格越多喷得越久）",
        "氮气格亮了按 A = 氮气大加速",
        "按 B 切换沙盘视角，按下摇杆重新居中",
    )
    private var lastSteer = 0f
    private val main = Handler(Looper.getMainLooper())

    init {
        camera.mode = ViewMode.OVERVIEW
    }

    // ------------------------------------------------------------------ public actions

    fun startRace() {
        race.startCountdown()
        camera.mode = ViewMode.CHASE
        camera.snap(race)
        hud.banner = ""
    }

    fun recenter() {
        anchored = false
        anchorWait = 0f
    }

    fun toggleView() {
        camera.mode = if (camera.mode == ViewMode.CHASE) ViewMode.OVERVIEW else ViewMode.CHASE
        if (camera.mode == ViewMode.CHASE) camera.snap(race)
    }

    fun toggleWheel() {
        wheelMode = !wheelMode
        flash(if (wheelMode) "方向盘模式：双手像握方向盘一样转动手柄" else "摇杆模式：左摇杆转向")
    }

    // ------------------------------------------------------------------ frame

    fun tick(rawDt: Float) {
        val sc = scene ?: return
        val dt = rawDt.coerceIn(0f, 0.05f)
        if (!anchored) tryAnchor(dt)

        val di = readInput(dt)
        if (!paused) race.update(dt, di)
        for (e in race.events) onEvent(e)

        camera.update(race, dt)
        applyTransforms(sc, dt)
        updateEffects(sc, di, dt)
        updateAudio(di)
        updateHud(dt)
    }

    private fun tryAnchor(dt: Float) {
        anchorWait += dt
        val pose = hmd?.latestData?.hmdPose
        if (pose != null) {
            val p = pose.position
            val r = pose.rotation
            val q = Quat(r.x, r.y, r.z, r.w)
            val f = q.rotate(Vec3(0f, 0f, -1f))
            val flat = sqrt(f.x * f.x + f.z * f.z)
            if (flat > 1e-3f) {
                anchor = Vec3(p.x, p.y, p.z)
                anchorYaw = atan2(-f.x / flat, -f.z / flat)
                anchored = true
                return
            }
        }
        if (anchorWait > 2f) {
            anchor = Vec3(0f, 1.4f, 0f)
            anchorYaw = 0f
            anchored = true
        }
    }

    // ------------------------------------------------------------------ input

    private fun readInput(dt: Float): DriveInput {
        val c = input.get() ?: return DriveInput()
        val p = prev
        prev = c
        fun edge(now: Boolean, before: Boolean?) = now && before != true

        val l = c.left
        val r = c.right
        // global buttons
        if (edge(r.bButtonPressed, p?.right?.bButtonPressed)) toggleView()
        if (edge(l.yButtonPressed, p?.left?.yButtonPressed)) toggleWheel()
        if (edge(l.thumbstickPressed, p?.left?.thumbstickPressed) || edge(r.thumbstickPressed, p?.right?.thumbstickPressed)) {
            recenter()
            flash("已重新居中")
        }
        // right stick: mostly-vertical pushes zoom the chase camera, mostly-horizontal pushes steer
        val rx = r.thumbstickValue.x
        val zoom = r.thumbstickValue.y
        if (abs(zoom) > 0.3f && abs(zoom) > abs(rx) && camera.mode == ViewMode.CHASE) {
            camera.chaseScale = (camera.chaseScale + zoom * dt * 0.5f).coerceIn(0.2f, 1f)
        }
        val aEdge = edge(r.aButtonPressed, p?.right?.aButtonPressed)
        val xEdge = edge(l.xButtonPressed, p?.left?.xButtonPressed)
        when (race.phase) {
            Phase.TITLE -> if (aEdge) startRace()
            Phase.FINISHED -> if (aEdge) startRace()
            else -> Unit
        }

        // either stick steers; the one pushed further wins
        val ls = deadzone(l.thumbstickValue.x)
        val rs = if (abs(rx) >= abs(zoom)) deadzone(rx) else 0f
        var steer = if (abs(ls) >= abs(rs)) ls else rs
        if (wheelMode) wheelSteer()?.let { steer = it }
        lastSteer = steer
        val drift = l.gripPressed || r.gripPressed || l.gripValue > 0.6f || r.gripValue > 0.6f
        inputSteer = steer
        inputThrottle = r.triggerValue
        inputDrift = drift
        logTimer -= dt
        if (logTimer <= 0f) {
            logTimer = 1f
            android.util.Log.i("StarDriftInput", "phase=${race.phase} v=${"%.1f".format(race.player.v)} " +
                "Lstick=(${"%.2f".format(l.thumbstickValue.x)},${"%.2f".format(l.thumbstickValue.y)}) " +
                "Rstick=(${"%.2f".format(rx)},${"%.2f".format(zoom)}) steer=${"%.2f".format(steer)} " +
                "Rtrig=${"%.2f".format(r.triggerValue)} Ltrig=${"%.2f".format(l.triggerValue)} " +
                "grip=${"%.2f".format(l.gripValue)}/${"%.2f".format(r.gripValue)} drifting=${race.player.drifting} " +
                "A=${r.aButtonPressed} B=${r.bButtonPressed} X=${l.xButtonPressed} Y=${l.yButtonPressed}")
        }
        return DriveInput(
            throttle = r.triggerValue,
            brake = l.triggerValue,
            steer = steer,
            drift = drift,
            nitroPressed = race.phase == Phase.RACING && (aEdge || xEdge),
        )
    }

    private fun deadzone(v: Float): Float {
        val a = abs(v)
        if (a < 0.12f) return 0f
        return Math.signum(v) * ((a - 0.12f) / 0.88f)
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
        val pose = if (race.phase == Phase.TITLE) {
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
        sc.worldRoot.transform().apply {
            setPosition(pose.position.sdk())
            setQuaternion(pose.rotation.sdk())
            setScaleVector(Vector3(pose.scale, pose.scale, pose.scale))
        }
        sc.skyRoot.transform().apply {
            setPosition(anchor.sdk())
            setQuaternion(pose.rotation.sdk())
        }
        race.karts.forEachIndexed { i, k -> placeKart(sc, i, k) }
        placePanels()
    }

    /** Panels live in stage space relative to the anchor (not in the moving world). */
    private fun placePanels() {
        val yawRot = Quat.axisAngle(Vec3.UP, anchorYaw)
        val fwd = yawRot.rotate(Vec3(0f, 0f, -1f))
        val tilt = Quat.axisAngle(Vec3(1f, 0f, 0f), -0.12f)
        hudPanel?.let { p ->
            val show = race.phase == Phase.COUNTDOWN || race.phase == Phase.RACING
            if (hudShown != show) { p.enabled = show; hudShown = show }
            p.transform().apply {
                setPosition((anchor + fwd * 2.1f + Vec3(0f, 0.5f, 0f)).sdk())
                setQuaternion((yawRot * tilt).sdk())
            }
        }
        menuPanel?.let { p ->
            val show = race.phase == Phase.TITLE || race.phase == Phase.FINISHED
            if (menuShown != show) { p.enabled = show; menuShown = show }
            p.transform().apply {
                setPosition((anchor + fwd * 1.5f + Vec3(0f, 0.12f, 0f)).sdk())
                setQuaternion(yawRot.sdk())
            }
        }
    }

    private fun placeKart(sc: SceneRefs, i: Int, k: Kart) {
        val t = race.track
        val smp = t.sampleAt(k.s)
        val hop = if (k.hop > 0f) sin(k.hop / 0.18f * Math.PI.toFloat()) * 0.35f else 0f
        val pos = smp.pos + smp.right * k.d + smp.up * (0.02f + hop)
        val visualYaw = k.psi - if (k.drifting) k.driftDir * 0.32f else 0f
        val dir = smp.forward * cos(visualYaw) - smp.right * sin(visualYaw)
        val lean = (k.turnRate * k.v * 0.006f).coerceIn(-0.14f, 0.14f)
        val rot = Quat.lookRotation(dir, smp.up) * Quat.axisAngle(Vec3(0f, 0f, -1f), -lean)
        val vis = sc.karts[i]
        vis.root.transform().apply {
            setPosition(pos.sdk())
            setQuaternion(rot.sdk())
        }
        val flicker = 0.9f + 0.2f * sin(race.raceTime * 47f + i)
        val len = when {
            k.nitroTime > 0f -> 1.7f
            k.boostTime > 0f -> 1.1f
            k.v > 1f -> 0.25f + 0.25f * (k.v / Kart.MAX_SPEED).coerceIn(0f, 1f)
            else -> 0.05f
        } * flicker
        val width = if (k.nitroTime > 0f) 1.35f else 1f
        vis.flame.transform().setScaleVector(Vector3(width, width, len))
    }

    private fun updateEffects(sc: SceneRefs, di: DriveInput, dt: Float) {
        val pk = race.player
        val sparking = pk.drifting && pk.v > 8f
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

        val boosting = pk.boosting
        if (sc.exhaust.isEmitting != boosting) sc.exhaust.isEmitting = boosting
        val nitro = pk.nitroTime > 0f
        if (boosting && lastExhaustNitro != nitro) {
            lastExhaustNitro = nitro
            val g = if (nitro) SceneBuilder.gradient(Color4(0.4f, 0.95f, 1f, 1f), Color4(1f, 0.1f, 0.85f, 0f))
            else SceneBuilder.gradient(Color4(1f, 0.95f, 0.5f, 1f), Color4(1f, 0.3f, 0f, 0f))
            sc.exhaust.mainSimulation.colorGradient = g
        }
        val warp = race.phase == Phase.RACING && camera.mode == ViewMode.CHASE && (boosting || pk.v > 33f)
        if (sc.warp.isEmitting != warp) sc.warp.isEmitting = warp

        // pulse the boost pads at ~15 Hz instead of every frame (material updates are not free)
        padPulse += dt
        padPulseTimer -= dt
        if (padPulseTimer <= 0f) {
            padPulseTimer = 1f / 15f
            val k = 0.55f + 0.45f * (0.5f + 0.5f * sin(padPulse * 7f))
            sc.padMaterial.setBaseColor(Color4(k, k, k, 1f))
        }

        // haptics: a light buzz on the drift side while drifting
        if (pk.drifting) {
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
        val engineOn = race.phase != Phase.TITLE
        s.engine(engineOn, (pk.v / Kart.MAX_SPEED).coerceIn(0f, 1.4f), di.throttle, pk.boosting)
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
            is GameEvent.Bump -> buzzBoth(130, 140, 70)
            is GameEvent.DriftStart, is GameEvent.DriftEnd -> Unit
        }
    }

    private fun buzzBoth(level: Int, freq: Int, ms: Int) {
        buzz(HandController.Left, level, freq, ms)
        buzz(HandController.Right, level, freq, ms)
    }

    private fun buzz(hand: HandController, level: Int, freq: Int, ms: Int) {
        val h = haptic ?: return
        val type = HandControllerHapticType(level.coerceIn(0, 255), freq.coerceIn(40, 500), ms.coerceIn(0, 1000))
        main.post { runCatching { h(type, hand) } }
    }

    private fun flash(text: String) {
        hud.banner = text
        bannerTimer = 1.6f
    }

    private fun updateHud(dt: Float) {
        bannerTimer -= dt
        if (bannerTimer <= 0f && hud.banner.isNotEmpty()) hud.banner = ""
        hudTimer -= dt
        if (hudTimer > 0f) return
        hudTimer = 1f / 12f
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
        hud.overview = camera.mode == ViewMode.OVERVIEW
        hud.steerInput = inputSteer
        hud.throttleInput = inputThrottle
        hud.driftHeld = inputDrift
        hud.tip = when {
            race.phase == Phase.COUNTDOWN -> tips[0] + "    " + tips[1]
            race.phase == Phase.RACING && race.raceTime < 72f -> tips[(race.raceTime / 4f).toInt() % tips.size]
            else -> ""
        }
        if (race.phase == Phase.FINISHED) {
            hud.finishTime = pk.finishTime
            val names = listOf("你", "蔚蓝", "翠影", "紫电")
            hud.standings = race.karts.sortedBy { it.place }.map { k ->
                val time = if (k.finished) formatTime(k.finishTime) else "行驶中"
                "${k.place}. ${names[k.id]}  $time"
            }
        }
    }

    fun formatTime(t: Float): String {
        val m = (t / 60).toInt()
        val s = t - m * 60
        return "%d:%05.2f".format(m, s)
    }
}

/** Runs the game loop once per rendered frame. */
class RaceSystem : System() {
    override fun update(context: SceneUpdateContext) {
        Game.tick(context.deltaTime)
    }
}

@Suppress("unused")
private fun smoothing(a: Float, b: Float, dt: Float) = a + (b - a) * damp(8f, dt)
