package com.riba2534.stardrift.game

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin

/** Normalized driving intent for one kart, produced by the player's controllers or the AI. */
data class DriveInput(
    val throttle: Float = 0f,
    val brake: Float = 0f,
    /** -1 = full left, +1 = full right. */
    val steer: Float = 0f,
    val drift: Boolean = false,
    /** True only on the frame the nitro button was pressed. */
    val nitroPressed: Boolean = false,
)

sealed interface GameEvent {
    data class CountdownTick(val n: Int) : GameEvent
    data object Go : GameEvent
    data class Lap(val kartId: Int, val lap: Int) : GameEvent
    data class Finish(val kartId: Int, val place: Int) : GameEvent
    data class DriftStart(val kartId: Int) : GameEvent
    data class DriftEnd(val kartId: Int) : GameEvent
    data class ChargeLevel(val kartId: Int, val level: Int) : GameEvent
    data class MiniTurbo(val kartId: Int, val level: Int) : GameEvent
    data class Nitro(val kartId: Int) : GameEvent
    data class NitroGained(val kartId: Int) : GameEvent
    data class PadBoost(val kartId: Int) : GameEvent
    data class Hit(val kartId: Int, val strength: Float) : GameEvent
    data class Bump(val kartId: Int) : GameEvent
}

class Kart(val id: Int, val isPlayer: Boolean, val colorIndex: Int) {
    // Track-relative state
    var s = 0f
    var d = 0f
    /** Body heading relative to the track tangent, radians, + = rotated left. */
    var psi = 0f
    /** Velocity direction relative to the track tangent. */
    var phi = 0f
    var v = 0f

    // Race progress (meters along the loop, unwrapped). Negative before the first crossing.
    var progress = 0f
    var finished = false
    var finishTime = 0f
    var place = 1

    // Drift / boost
    var drifting = false
    var driftDir = 0f
    var driftTime = 0f
    var chargeLevel = 0
    var boostTime = 0f
    var boostExtra = 0f
    var nitroTime = 0f
    var nitroCount = 0
    var nitroGauge = 0f
    private var lastPad = -1
    private var driftBlocked = false
    private var padTime = 0f
    private var turboTime = 0f
    private var turboExtra = 0f
    var wallContacts = 0
        private set
    var steering = 0f
        private set

    // Visual helpers
    var turnRate = 0f
    val wheelSpin = FloatArray(4)
    var hop = 0f

    val boosting get() = boostTime > 0f || nitroTime > 0f

    fun completedLaps(track: Track): Int = kotlin.math.floor(progress / track.length).toInt()

    fun reset(track: Track, startS: Float, startD: Float) {
        s = track.wrap(startS); d = startD; psi = 0f; phi = 0f; v = 0f
        progress = track.delta(0f, startS).let { if (it > 0) it - track.length else it }
        finished = false; finishTime = 0f
        drifting = false; driftTime = 0f; chargeLevel = 0
        boostTime = 0f; boostExtra = 0f; nitroTime = 0f; nitroCount = 0; nitroGauge = 0f
        lastPad = -1; driftBlocked = false; hop = 0f
        padTime = 0f; turboTime = 0f; turboExtra = 0f
        driftDir = 0f; steering = 0f; turnRate = 0f; wheelSpin.fill(0f)
        place = 1; wallContacts = 0
    }

    fun update(dt: Float, input: DriveInput, track: Track, events: MutableList<GameEvent>) {
        val k = track.curvatureAt(s)
        nitroTime = max(0f, nitroTime - dt)
        padTime = max(0f, padTime - dt)
        turboTime = max(0f, turboTime - dt)
        if (input.nitroPressed && nitroCount > 0 && nitroTime <= 0f && v >= 0f) {
            nitroCount--
            nitroTime = 2.6f
            events += GameEvent.Nitro(id)
        }
        refreshBoost()

        val throttle = input.throttle.coerceIn(0f, 1f)
        val brake = input.brake.coerceIn(0f, 1f)
        val speedLimit = speedLimit()
        if (brake > 0.02f) {
            v -= (if (v > 0.5f) BRAKE else REVERSE_ACCEL) * brake * dt
        } else if (throttle > 0.02f) {
            val accel = if (v < 0f) BRAKE else ACCEL * (1f - v / speedLimit) + if (boosting) 22f else 0f
            v += accel * throttle * dt
        } else {
            v = approach(v, 0f, (0.08f * abs(v) + 2.5f) * dt)
        }
        v = v.coerceIn(-REVERSE_MAX, speedLimit)
        if (drifting) v = approach(v, 0f, 2.1f * dt)

        steering = input.steer.coerceIn(-1f, 1f)
        if (!input.drift) driftBlocked = false
        if (!drifting && !driftBlocked && input.drift && abs(steering) > DRIFT_STEER && v > DRIFT_SPEED) {
            drifting = true
            driftDir = sign(input.steer)
            driftTime = 0f
            chargeLevel = 0
            hop = 0.18f
            events += GameEvent.DriftStart(id)
        }
        if (drifting && (!input.drift || v < 8f)) endDrift(events, giveBoost = v >= 8f)
        if (drifting) {
            val engaged = 0.85f + 0.15f * (input.steer * driftDir).coerceIn(0f, 1f)
            driftTime += dt * engaged
            val lv = when {
                driftTime > 2.6f -> 3
                driftTime > 1.6f -> 2
                driftTime > 0.7f -> 1
                else -> 0
            }
            if (lv > chargeLevel) {
                chargeLevel = lv
                events += GameEvent.ChargeLevel(id, lv)
            }
            if (nitroCount < 2) {
                nitroGauge += dt * 0.2f * engaged
                if (nitroGauge >= 1f) {
                    nitroGauge -= 1f
                    nitroCount++
                    events += GameEvent.NitroGained(id)
                }
            }
        }
        hop = max(0f, hop - dt)

        refreshBoost()
        val rate = steeringRate(v)
        turnRate = if (drifting) -(driftDir * 0.20f + steering) * rate else -steering * rate * sign(v)

        // ---- integrate in the track frame ----
        val grip = if (drifting) 4.2f else 13f
        val denom = max(0.35f, 1f + k * d)
        val ds = v * cos(phi) / denom * dt
        psi += turnRate * dt - k * ds
        phi += -k * ds
        phi += wrapAngle(psi - phi) * damp(grip, dt)
        psi = wrapAngle(psi)
        phi = wrapAngle(phi)
        s = track.wrap(s + ds)
        progress += ds
        d += -v * sin(phi) * dt
        for (i in wheelSpin.indices) {
            val wheel = WHEELS[i]
            // Positive yaw turns left. The right wheel travels a longer arc. Local -Z is forward.
            val longitudinal = v * cos(phi - psi) + turnRate * wheel.x
            val lateral = v * sin(psi - phi) + turnRate * wheel.z
            val angle = steerAngle(i)
            val distance = (longitudinal * cos(angle) - lateral * sin(angle)) * dt
            wheelSpin[i] = wrapAngle(wheelSpin[i] - distance / wheel.radius)
        }

        if (constrainWall(track, events)) return
        // ---- boost pads ----
        if (v > 3f) {
            track.boostPads.forEachIndexed { i, pad ->
                val along = track.delta(pad.s, s)
                if (along in 0f..pad.length && abs(d - pad.d) < pad.halfWidth) {
                    if (lastPad != i) {
                        lastPad = i
                        padTime = 1.1f
                        refreshBoost()
                        events += GameEvent.PadBoost(id)
                    }
                } else if (lastPad == i && along > pad.length) {
                    lastPad = -1
                }
            }
        }
    }

    val visualYaw get() = psi - if (drifting) driftDir * 0.19f else 0f
    fun steerAngle(i: Int) = if (i >= 2) 0f else -steering * 0.45f / (1f - steering * WHEELS[i].x * 0.18f)

    /** Support of the rotating chassis rectangle plus a curvature and rail clearance margin. */
    fun wallLimit(track: Track): Float {
        val support = 1.09f * abs(cos(visualYaw)) + 1.54f * abs(sin(visualYaw))
        return track.halfWidth - support - 0.10f
    }

    fun constrainWall(track: Track, events: MutableList<GameEvent>): Boolean {
        val limit = wallLimit(track)
        if (abs(d) <= limit) return false
        val side = sign(d)
        val into = -sin(phi) * side * sign(v)
        d = limit * side
        wallContacts++
        if (drifting) endDrift(events, giveBoost = false)
        driftBlocked = true
        padTime = 0f
        turboTime = 0f
        nitroTime = 0f
        refreshBoost()
        if (into > 0f) {
            val strength = (abs(v) * into / MAX_SPEED).coerceIn(0f, 1f)
            phi = sign(v) * side * into * 0.25f
            psi = phi
            v *= 1f - 0.45f * into
            if (strength > 0.05f) events += GameEvent.Hit(id, strength)
        }
        v = v.coerceAtMost(MAX_SPEED)
        d = side * minOf(limit, wallLimit(track))
        return true
    }

    private fun refreshBoost() {
        boostTime = max(padTime, turboTime)
        boostExtra = max(if (padTime > 0f) 13f else 0f, if (turboTime > 0f) turboExtra else 0f)
    }

    fun speedLimit() = MAX_SPEED + boostExtra + if (nitroTime > 0f) NITRO_EXTRA else 0f

    /** Losing control cannot count as a grip release. Keep already earned boosts and nitro. */
    internal fun cancelDrift() {
        if (!drifting) return
        drifting = false
        driftBlocked = true
        driftDir = 0f
        driftTime = 0f
        chargeLevel = 0
        hop = 0f
    }

    private fun endDrift(events: MutableList<GameEvent>, giveBoost: Boolean) {
        drifting = false
        events += GameEvent.DriftEnd(id)
        if (giveBoost && chargeLevel > 0) {
            val (time, extra) = when (chargeLevel) {
                1 -> 0.6f to 9f
                2 -> 1.0f to 12f
                else -> 1.5f to 15f
            }
            if (time >= turboTime) {
                turboTime = time
                turboExtra = extra
            }
            events += GameEvent.MiniTurbo(id, chargeLevel)
        }
        chargeLevel = 0
        driftTime = 0f
    }

    companion object {
        data class Wheel(val x: Float, val z: Float, val radius: Float, val halfWidth: Float)
        val WHEELS = listOf(
            Wheel(-0.82f, -0.86f, 0.30f, 0.13f), Wheel(0.82f, -0.86f, 0.30f, 0.13f),
            Wheel(-0.86f, 0.82f, 0.36f, 0.17f), Wheel(0.86f, 0.82f, 0.36f, 0.17f),
        )
        const val DRIFT_STEER = 0.25f
        const val DRIFT_SPEED = 12f
        fun steeringRate(v: Float) = (STEER_RATE - 0.6f * (abs(v) / MAX_SPEED).coerceIn(0f, 1f)) *
            (abs(v) / 12f).coerceIn(0f, 1f)

        const val MAX_SPEED = 38f
        const val NITRO_EXTRA = 18f
        const val ACCEL = 17f
        const val BRAKE = 34f
        const val REVERSE_ACCEL = 12f
        const val REVERSE_MAX = 9f
        const val STEER_RATE = 1.85f
    }
}

/** Simple racing AI: follows an inside-biased line, brakes for curvature, drifts sharp turns. */
class KartAi(private val seed: Int, val skill: Float) {
    private var passingSide = 0f

    fun reset() { passingSide = 0f }

    fun drive(kart: Kart, track: Track, player: Kart?, dt: Float): DriveInput {
        val ahead = track.curvatureAt(kart.s + kart.v * (0.14f + dt))
        val kAhead = track.upcomingCurvature(kart.s, 40f)
        val personal = sin(kart.s * 0.021f + seed * 1.7f) * 1.45f
        var targetD = (-ahead * 44f).coerceIn(-1.25f, 1.25f) + personal
        // Keep the player's lane free when catching up, being overtaken, or lapping.
        val gapToPlayer = if (player == null) Float.MAX_VALUE else track.delta(kart.s, player.s)
        if (player != null && gapToPlayer in -12f..24f && !player.finished) {
            if (passingSide == 0f) passingSide = if (abs(player.d) > 1.6f) -sign(player.d)
                else if (kart.d > player.d) 1f else -1f
            targetD = (player.d + passingSide * 3.3f).coerceIn(-4.1f, 4.1f)
        } else passingSide = 0f
        val desiredPhi = -atan2(targetD - kart.d, 10f)
        val desiredTurn = ahead * kart.v + 3.8f * wrapAngle(desiredPhi - kart.psi)
        val rate = Kart.steeringRate(kart.v).coerceAtLeast(0.25f)
        val steer = (-desiredTurn / rate - if (kart.drifting) kart.driftDir * 0.2f else 0f).coerceIn(-1f, 1f)

        // rubber band relative to the player
        var band = 1f
        if (player != null) {
            val gap = player.progress - kart.progress
            band = when {
                gap > 60f -> 1.08f
                gap > 20f -> 1.04f
                gap < -80f -> 0.9f
                gap < -30f -> 0.95f
                else -> 1f
            }
        }
        var targetSpeed = minOf(Kart.MAX_SPEED * skill * band / (1f + kAhead * 7.5f), 1.25f / max(0.001f, kAhead))
        if (player != null && gapToPlayer in 1f..10f && abs(player.d - kart.d) < 2.3f)
            targetSpeed = minOf(targetSpeed, max(5f, player.v - 2f))
        val throttle = if (kart.v < targetSpeed) 1f else 0f
        val brake = if (kart.v > targetSpeed + 2f) 0.75f else 0f
        val drift = if (kart.drifting) kart.driftTime < 1.75f && steer * kart.driftDir > -0.5f
            else abs(ahead) > 0.014f && kart.v > 21f && abs(steer) > 0.3f && abs(kart.d) < 3.8f
        val nitro = kart.nitroCount > 0 && kAhead < 0.008f && kart.nitroTime <= 0f && (seed + kart.s.toInt()) % 97 == 0
        return DriveInput(throttle, brake, steer, drift, nitro)
    }
}

/** Separates overlapping karts in track space. */
fun resolveKartContacts(karts: List<Kart>, track: Track, events: MutableList<GameEvent>) {
    for (i in karts.indices) for (j in i + 1 until karts.size) {
        val a = karts[i]
        val b = karts[j]
        if (a.finished || b.finished) continue
        val ds = track.delta(a.s, b.s)
        val dd = b.d - a.d
        if (abs(ds) < 2.95f && abs(dd) < 2.06f) {
            val push = (2.06f - abs(dd)) / 2f + 0.02f
            val side = if (dd == 0f) 1f else sign(dd)
            a.d -= side * push
            b.d += side * push
            val rear = if (ds > 0) a else b
            rear.v *= 0.96f
            if (a.isPlayer) events += GameEvent.Bump(a.id)
            if (b.isPlayer) events += GameEvent.Bump(b.id)
        }
    }
    for (k in karts) k.constrainWall(track, events)
}
