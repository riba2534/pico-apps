package com.riba2534.neonharbor

import kotlin.math.*

/** Positive yaw looks left, +Y is up, metres. All positions are in the city frame. */
data class Stop(val title: String, val x: Float, val z: Float, val upper: Boolean = false, val yaw: Float = 0f)

val stops = arrayOf(
    Stop("面馆", -.21f, 3.86f, yaw = .63f),
    Stop("汤碗", -.67f, 3.37f, yaw = 1.23f),
    Stop("门内", 0f, 2.23f, yaw = .09f),
    Stop("夜市", .73f, -.52f, yaw = .23f),
    Stop("檐下", -.94f, -3.1f, yaw = 2.45f),
    Stop("巷口", .06f, -8.79f, yaw = .26f),
    Stop("航道", -.32f, -18.13f, yaw = -.68f),
    Stop("天桥", -5.62f, -16.7f, true, -.92f),
    Stop("转角", 9.41f, -1.68f, yaw = 1.94f),
    Stop("回望", 1.62f, -5.61f, yaw = 2.78f),
    Stop("生鱼", -1.69f, -2.81f, yaw = 2.158f),
    Stop("花茶", 1.89f, -3.26f, yaw = -1.018f),
    Stop("电台", -1.85f, -5.78f, yaw = 1.207f),
    Stop("修理", 1.879f, -8.05f, yaw = -2.093f),
    Stop("下穿", .049f, -4.82f, yaw = -.048f),
    Stop("东廊", 8.47f, -16.34f, true, .659f),
    Stop("灯塔", -1.01f, -17.12f, true, -.131f),
    Stop("沿岸", 5.33f, -18.61f, yaw = .698f),
    Stop("街口", .03f, -10.36f, yaw = 3.13f)
)

val bells = arrayOf(
    Stop("鱼市", 1.54f, -1.31f),
    Stop("轨道", -1.57f, -9.32f),
    Stop("船坞", 2.28f, -18.32f),
    Stop("天桥", 3f, -17.16f, true)
)

internal const val CART_X = .95f
// Hub spans 522 mm, bumper 610 mm. Include the 180 mm half-body and keep a gap.
internal const val CART_HALF_X = .716f
internal const val CART_HALF_Z = .805f
internal const val TRACKING_LIMIT_NS = 100_000_000L
private const val BRIDGE = 3.4f
private const val START = -8.4f
private const val END = -15.2f
private const val WEST = -6.5f
private const val EAST = 9.8f
private const val RADIUS = .205f
// The outer landing has 0.68 m each side. Hold that clearance throughout the
// flight: the rail starts at 0.90 m and the swept body's half-width is 0.18 m.
private const val FLIGHT_HALF = .68f

/** Ground and deck overlap in plan. Stair flights have solid sides and one entrance per end. */
class Harbor(val walls: FloatArray) {
    init { require(walls.size % 4 == 0 && walls.all { it.isFinite() }) }

    fun flight(x: Float) = x in (WEST-FLIGHT_HALF)..(WEST+FLIGHT_HALF) ||
        x in (EAST-FLIGHT_HALF)..(EAST+FLIGHT_HALF)
    fun deck(x: Float, z: Float) = x in (WEST-FLIGHT_HALF)..(EAST+FLIGHT_HALF) && z in -17.2f..-15.48f

    fun open(x: Float, z: Float, upper: Boolean): Boolean {
        if (!x.isFinite() || !z.isFinite()) return false
        if (upper) {
            if (!deck(x, z) && !(flight(x) && z in -15.48f..START)) return false
        } else {
            if (x !in -9.87f..11.84f || z !in -18.72f..6.06f) return false
            val offset = min(abs(x - WEST), abs(x - EAST))
            if (z in -15.43f..START && offset < 1.19f) return false
            if (z in START..-8.15f && !flight(x) && offset <= 1.19f) return false
            var i = 0
            while (i < walls.size) {
                if (x >= walls[i] - RADIUS && x <= walls[i + 2] + RADIUS &&
                    z >= walls[i + 1] - RADIUS && z <= walls[i + 3] + RADIUS) return false
                i += 4
            }
        }
        for (bell in bells) {
            if (upper == bell.upper && hypot(x - bell.x, z - bell.z) < .41f) return false
        }
        return true
    }

    fun height(z: Float, upper: Boolean): Float {
        if (!upper) return 0f
        // Follow the centres of the treads. Ease in the half-riser offset over 0.8 m.
        val run = (START - z).coerceAtLeast(0f)
        return if (z <= END) BRIDGE else (run * .5f + .085f * min(1f, run / .8f)).coerceAtMost(BRIDGE)
    }

    companion object {
        fun parse(s: String) = Harbor(s.trim().split(Regex("\\s+")).map(String::toFloat).toFloatArray())
    }
}

class Walk(val city: Harbor) {
    var x = stops.first().x
        private set
    var z = stops.first().z
        private set
    var upper = false
        private set
    var seated = false
    var yaw = stops.first().yaw
    val floor get() = city.height(z, upper)
    val eye get() = floor + if (seated) 1.26f else 1.61f
    var distance = 0f
        private set
    private var vx = 0f
    private var vz = 0f
    private var snapArmed = true
    var porterZ = -6.3f

    fun place(stop: Stop): Boolean {
        if (!city.open(stop.x, stop.z, stop.upper)) return false
        x = stop.x
        z = stop.z
        upper = stop.upper
        yaw = stop.yaw
        brake()
        return true
    }

    fun brake() {
        vx = 0f
        vz = 0f
        snapArmed = false
    }

    private fun attempt(px: Float, pz: Float): Boolean {
        val level = when {
            pz > START -> false
            z > START && city.flight(px) -> true
            else -> upper
        }
        if (!city.open(px, pz, level)) return false
        if (!level && abs(px - CART_X) < CART_HALF_X && abs(pz - porterZ) < CART_HALF_Z &&
            hypot(px - CART_X, pz - porterZ) <= hypot(x - CART_X, z - porterZ)) return false
        distance += hypot(px - x, pz - z)
        x = px
        z = pz
        upper = level
        return true
    }

    fun move(dx: Float, dz: Float, blink: Boolean = false): Boolean {
        if (!dx.isFinite() || !dz.isFinite() || hypot(dx, dz) > 3f) return false
        val ox = x
        val oz = z
        val ou = upper
        val od = distance
        val n = max(1, ceil(hypot(dx, dz) / .047f).toInt())
        repeat(n) {
            if (!attempt(x + dx / n, z + dz / n)) {
                if (blink) {
                    x = ox
                    z = oz
                    upper = ou
                    distance = od
                    return false
                }
                attempt(x + dx / n, z)
                attempt(x, z + dz / n)
            }
        }
        return true
    }

    fun step(dt: Float, side: Float, forward: Float, turn: Float) {
        if (!dt.isFinite() || !side.isFinite() || !forward.isFinite() || !turn.isFinite()) {
            brake()
            return
        }
        if (abs(turn) < .3f) snapArmed = true
        if (snapArmed && abs(turn) > .72f) {
            yaw -= sign(turn) * PI.toFloat() / 6f
            snapArmed = false
            vx = 0f
            vz = 0f
        }
        val t = dt.coerceIn(0f, .046f)
        val norm = hypot(side, forward)
        val speed = ((norm - .19f) / .81f).coerceIn(0f, 1f).pow(1.36f) * 1.34f / max(.19f, norm)
        val factor = 1f - exp(-t * 13f)
        vx += ((cos(yaw) * side - sin(yaw) * forward) * speed - vx) * factor
        vz += ((-sin(yaw) * side - cos(yaw) * forward) * speed - vz) * factor
        if (abs(vx) + abs(vz) > .0004f) move(vx * t, vz * t)
    }

    fun blink(): Boolean {
        brake()
        return move(-sin(yaw) * 1.65f, -cos(yaw) * 1.65f, true)
    }
}
