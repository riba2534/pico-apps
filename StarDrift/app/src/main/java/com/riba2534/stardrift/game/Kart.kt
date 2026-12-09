package com.riba2534.stardrift.game

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
    private var prevDrift = false

    // Visual helpers
    var turnRate = 0f
    var wheelSpin = 0f
    var hop = 0f

    val boosting get() = boostTime > 0f || nitroTime > 0f

    fun completedLaps(track: Track): Int = kotlin.math.floor(progress / track.length).toInt()

    fun reset(track: Track, startS: Float, startD: Float) {
        s = track.wrap(startS); d = startD; psi = 0f; phi = 0f; v = 0f
        progress = track.delta(0f, startS).let { if (it > 0) it - track.length else it }
        finished = false; finishTime = 0f
        drifting = false; driftTime = 0f; chargeLevel = 0
        boostTime = 0f; boostExtra = 0f; nitroTime = 0f; nitroCount = 0; nitroGauge = 0f
        lastPad = -1; prevDrift = false; hop = 0f
    }

    fun update(dt: Float, input: DriveInput, track: Track, events: MutableList<GameEvent>) {
        val smp = track.sampleAt(s)
        val k = smp.curvature

        // ---- speed ----
        val boostCap = (if (nitroTime > 0f) NITRO_EXTRA else 0f) + (if (boostTime > 0f) boostExtra else 0f)
        val vmax = MAX_SPEED + boostCap
        if (input.throttle > 0.02f && v >= -0.5f) {
            val accel = ACCEL * (1f - (v / vmax).coerceIn(0f, 1f)) + if (boostCap > 0) 22f else 0f
            v += accel * input.throttle * dt
        }
        if (input.brake > 0.02f) {
            v -= (if (v > 0.5f) BRAKE else REVERSE_ACCEL) * input.brake * dt
            v = max(v, -REVERSE_MAX)
        }
        if (input.throttle <= 0.02f && input.brake <= 0.02f) {
            v = approach(v, 0f, (0.08f * abs(v) + 2.5f) * dt)
        }
        if (v > vmax) v = approach(v, vmax, 18f * dt)
        if (drifting) v = approach(v, v * 0.985f, 4f * dt) // drifting scrubs a little speed

        // ---- steering ----
        val speedFactor = (abs(v) / 12f).coerceIn(0f, 1f)
        val rate = (STEER_RATE - 0.6f * (abs(v) / MAX_SPEED).coerceIn(0f, 1f)) * speedFactor
        val dir = if (v >= 0) 1f else -1f
        turnRate = if (drifting) {
            -(driftDir * 0.62f + input.steer * 0.62f) * rate * 1.25f
        } else {
            -input.steer * rate * dir
        }

        // ---- drift state machine ----
        val driftPressed = input.drift && !prevDrift
        prevDrift = input.drift
        if (!drifting && input.drift && abs(input.steer) > 0.25f && v > 12f && (driftPressed || hop <= 0f)) {
            drifting = true
            driftDir = sign(input.steer)
            driftTime = 0f
            chargeLevel = 0
            hop = 0.18f
            events += GameEvent.DriftStart(id)
        }
        if (drifting) {
            val engaged = 0.55f + 0.45f * (input.steer * driftDir).coerceIn(0f, 1f)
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
            nitroGauge += dt * 0.2f * engaged
            if (nitroGauge >= 1f) {
                nitroGauge = 0f
                if (nitroCount < 2) {
                    nitroCount++
                    events += GameEvent.NitroGained(id)
                }
            }
            if (!input.drift || v < 8f) endDrift(events, giveBoost = true)
        }
        hop = max(0f, hop - dt)

        // ---- nitro ----
        if (input.nitroPressed && nitroCount > 0 && nitroTime <= 0f) {
            nitroCount--
            nitroTime = 2.6f
            events += GameEvent.Nitro(id)
        }
        if (nitroTime > 0f) nitroTime -= dt
        if (boostTime > 0f) boostTime -= dt

        // ---- integrate in the track frame ----
        val grip = if (drifting) 2.0f else 11f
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
        wheelSpin += v * dt / 0.32f

        // ---- walls ----
        val limit = track.halfWidth - 1.1f
        if (abs(d) > limit) {
            val side = sign(d)
            d = side * limit
            val into = -sin(phi) * side // >0 when moving into the wall
            if (into > 0f) {
                val strength = (abs(v) * into / MAX_SPEED).coerceIn(0f, 1f)
                phi *= -0.25f
                psi = psi * 0.4f + phi * 0.6f
                v *= 1f - 0.45f * into
                if (drifting) endDrift(events, giveBoost = false)
                if (strength > 0.05f) events += GameEvent.Hit(id, strength)
            }
        }

        // ---- boost pads ----
        if (v > 3f) {
            track.boostPads.forEachIndexed { i, pad ->
                val along = track.delta(pad.s, s)
                if (along in 0f..pad.length && abs(d - pad.d) < pad.halfWidth) {
                    if (lastPad != i) {
                        lastPad = i
                        boostTime = max(boostTime, 1.1f)
                        boostExtra = max(boostExtra.takeIf { boostTime > 0 } ?: 0f, 13f)
                        events += GameEvent.PadBoost(id)
                    }
                } else if (lastPad == i && along > pad.length) {
                    lastPad = -1
                }
            }
        }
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
            boostTime = max(boostTime, time)
            boostExtra = max(if (boostTime > time) boostExtra else 0f, extra)
            events += GameEvent.MiniTurbo(id, chargeLevel)
        }
        chargeLevel = 0
        driftTime = 0f
    }

    companion object {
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
    private var driftHold = 0f

    fun drive(kart: Kart, track: Track, player: Kart?, dt: Float): DriveInput {
        val ahead = track.sampleAt(kart.s + 14f)
        val kAhead = track.upcomingCurvature(kart.s, 40f)
        val personal = sin(kart.s * 0.021f + seed * 1.7f) * 1.6f
        val targetD = (-ahead.curvature * 140f).coerceIn(-4.2f, 4.2f) + personal
        val err = targetD - kart.d
        val desiredPhi = -atan2(err, 12f)
        val desiredTurn = ahead.curvature * kart.v + 3.2f * wrapAngle(desiredPhi - kart.psi)
        val rate = Kart.STEER_RATE * (kart.v / 12f).coerceIn(0.2f, 1f)
        var steer = (-desiredTurn / rate).coerceIn(-1f, 1f)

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
        val targetSpeed = Kart.MAX_SPEED * skill * band / (1f + kAhead * 7.5f)
        val throttle = if (kart.v < targetSpeed) 1f else 0f
        val brake = if (kart.v > targetSpeed + 5f) 0.6f else 0f

        // drift through sharp corners for style and mini-turbos
        if (!kart.drifting && kAhead > 0.028f && kart.v > 22f && abs(steer) > 0.35f) driftHold = 1.4f + (seed % 3) * 0.3f
        driftHold = max(0f, driftHold - dt)
        val drift = driftHold > 0f
        if (drift && kart.drifting) steer = (steer * 0.7f + kart.driftDir * 0.3f).coerceIn(-1f, 1f)

        val nitro = kart.nitroCount > 0 && kAhead < 0.008f && kart.nitroTime <= 0f && (seed + kart.s.toInt()) % 97 == 0
        return DriveInput(throttle, brake, steer, drift, nitro)
    }
}

/** Separates overlapping karts in track space. */
fun resolveKartContacts(karts: List<Kart>, track: Track, events: MutableList<GameEvent>) {
    for (i in karts.indices) for (j in i + 1 until karts.size) {
        val a = karts[i]
        val b = karts[j]
        val ds = track.delta(a.s, b.s)
        val dd = b.d - a.d
        if (abs(ds) < 2.4f && abs(dd) < 1.7f) {
            val push = (1.7f - abs(dd)) / 2f + 0.02f
            val side = if (dd == 0f) 1f else sign(dd)
            a.d -= side * push
            b.d += side * push
            val (rear, _) = if (ds > 0) a to b else b to a
            rear.v *= 0.96f
            if (a.isPlayer) events += GameEvent.Bump(a.id)
            if (b.isPlayer) events += GameEvent.Bump(b.id)
        }
    }
    for (k in karts) k.d = k.d.coerceIn(-(track.halfWidth - 1.1f), track.halfWidth - 1.1f)
    @Suppress("UNUSED_VARIABLE") val unused = min(0, 0)
}
