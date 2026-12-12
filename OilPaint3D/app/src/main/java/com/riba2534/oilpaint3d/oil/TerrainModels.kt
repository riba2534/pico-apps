// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.oil

import com.riba2534.oilpaint3d.render.PaintArchive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

enum class SceneId(val titleEn: String, val titleZh: String) {
    AURORA("Aurora", "极光雪原"),
    AUTUMN("Autumn wood", "秋日森林"),
}

data class Viewpoint(
    val id: String,
    val label: String,
    val x: Float,
    val z: Float,
    val yaw: Float,
    val stepBack: Float,
)

data class CylinderCollider(val x: Float, val z: Float, val r: Float)
data class BoxCollider(val x: Float, val z: Float, val hx: Float, val hz: Float)

interface TerrainField {
    val extent: Float
    fun heightAt(x: Float, z: Float): Float
    fun normalAt(x: Float, z: Float): Vec3
    fun woodSunAt(x: Float, y: Float, z: Float): Float
    fun resolveCollisions(x: Float, z: Float, radius: Float): Vec2
    fun isOutOfBounds(x: Float, y: Float, z: Float): Boolean
    fun isIndoors(x: Float, z: Float): Boolean = false
    fun isOnWoodSurface(x: Float, z: Float): Boolean = isIndoors(x, z)
    fun clampCameraEye(feetPos: Vec3, desiredEye: Vec3): Vec3 = desiredEye
}

/**
 * Exact Aurora Arctic Ridge, Twin Mountain Horns, Fjord Shore, Pine Forest, and Cozy Cabin
 * terrain & placement model adapted from `main-CQhsDeVg.js`.
 */
class AuroraTerrain(val gridSize: Int = 193, archive: PaintArchive = PaintArchive()) : TerrainField {
    override val extent: Float = 512f

    data class Horn(
        val x: Float,
        val z: Float,
        val top: Float,
        val fall: Float,
        val sx: Float,
        val sz: Float,
        val sheer: Float,
        val turn: Float,
    )

    data class PineSpec(
        val x: Float,
        val y: Float,
        val z: Float,
        val h: Float,
        val r: Float,
        val full: Boolean,
    )

    val cabin = Vec3(crestX(-64f) - 0.5f, 226.6f, -64f)
    val easel = CanvasFrame(cabin)
    val warmOpenings = listOf(
        Vec4(cabin.x - 1.15f, cabin.y + 1.3f, cabin.z + 2.75f, 0.90f),
        Vec4(cabin.x + 1.75f, cabin.y + 1.1f, cabin.z + 2.75f, 1.35f),
        Vec4(cabin.x - 0.30f, cabin.y + 1.3f, cabin.z - 2.75f, -0.75f),
    )

    val horns = listOf(
        Horn(crestX(-175f) + 4f, -175f, 378f, 1.52f, 0.94f, -0.34f, 3.0f, 0.2f),
        Horn(crestX(-175f) - 96f, -226f, 318f, 1.50f, -0.90f, -0.44f, 1.8f, 1.9f),
    )

    private val heights = FloatArray(gridSize * gridSize)
    private val rockMask = FloatArray(gridSize * gridSize)
    private val hornMask = FloatArray(gridSize * gridSize)
    private val shadowSize = 144
    private val shadowMap = FloatArray(shadowSize * shadowSize) { 1f }

    val pines: List<PineSpec>
    val treeColliders: List<CylinderCollider>
    val cabinColliders: List<BoxCollider>
    val spawn: Vec3
    val viewpoints: List<Viewpoint>

    init {
        archive.fields("ridge_field_$gridSize", heights, hornMask, rockMask, shadowMap) {
            val out = FloatArray(2)
            for (iz in 0 until gridSize) {
                val z = -extent + iz.toFloat() / (gridSize - 1) * 2f * extent
                for (ix in 0 until gridSize) {
                    val x = -extent + ix.toFloat() / (gridSize - 1) * 2f * extent
                    evalRaw(x, z, out)
                    heights[ix + iz * gridSize] = out[0]
                    hornMask[ix + iz * gridSize] = out[1]
                }
            }
            val stepWorld = (2f * extent) / (gridSize - 1)
            for (iz in 0 until gridSize) {
                val z = -extent + iz * stepWorld
                for (ix in 0 until gridSize) {
                    val x = -extent + ix * stepWorld
                    val l = max(0, ix - 1)
                    val r = min(gridSize - 1, ix + 1)
                    val d = max(0, iz - 1)
                    val u = min(gridSize - 1, iz + 1)
                    val hx = (heights[r + iz * gridSize] - heights[l + iz * gridSize]) / ((r - l) * stepWorld)
                    val hz = (heights[ix + u * gridSize] - heights[ix + d * gridSize]) / ((u - d) * stepWorld)
                    val ny = 1f / sqrt(1f + hx * hx + hz * hz)
                    val idx = ix + iz * gridSize
                    val f = 0.64f + 0.05f * hornMask[idx]
                    val nVal = ny + 0.07f * PerlinNoise.noise2D(x / 9f, z / 9f) +
                        0.14f * max(0f, PerlinNoise.noise2D(x / 41f + 8f, z / 41f))
                    rockMask[idx] = smoothstep(f + 0.05f, f - 0.05f, nVal)
                }
            }

            // Bake moon shadow map over [-360..360] by raymarching heightfield toward moonDir
            bakeMoonShadows()
        }

        // Generate exact spruce pine forest matching `Je()` in aurora_main.js
        pines = generatePines()
        treeColliders = pines
            .filter { it.full && abs(it.x - crestX(it.z)) < 40f }
            .map { CylinderCollider(it.x, it.z, it.r * 0.45f) }

        // Cabin walls (leaving doorway open on south wall +Z at x in [1.2..2.3]) + cozy interior furniture
        cabinColliders = listOf(
            BoxCollider(cabin.x + 0f, cabin.z - 2.5f, 3.2f, 0.14f),
            BoxCollider(cabin.x - 3.1f, cabin.z, 0.14f, 2.6f),
            BoxCollider(cabin.x + 3.1f, cabin.z, 0.14f, 2.6f),
            BoxCollider(cabin.x - 0.975f, cabin.z + 2.5f, 2.15f, 0.14f),
            BoxCollider(cabin.x + 2.725f, cabin.z + 2.5f, 0.45f, 0.14f),
            BoxCollider(cabin.x - 3.65f, cabin.z, 0.48f, 0.52f),
            // Interior hearth stone base, candlelit dining table, NE quilt bed & NW painter's easel (keeps aisle open!)
            BoxCollider(cabin.x - 2.45f, cabin.z, 0.52f, 0.72f),
            BoxCollider(cabin.x + 0.88f, cabin.z + 0.62f, 0.58f, 0.36f),
            BoxCollider(cabin.x + 1.95f, cabin.z - 1.86f, 0.96f, 0.44f),
            BoxCollider(cabin.x - 1.35f, cabin.z - 1.48f, 0.36f, 0.34f),
        )

        val sx = crestX(300f)
        spawn = Vec3(sx, heightAt(sx, 300f), 300f)

        viewpoints = listOf(
            Viewpoint("ridge", "极光雪脊", sx, 300f, 0f, 5.3f),
            Viewpoint("cabin", "温暖木屋", cabin.x + 1.0f, cabin.z + 10.2f, 0.10f, 5.3f),
            Viewpoint("inside", "木屋壁炉", cabin.x + 1.45f, cabin.z - 0.35f, 1.66f, 0f),
            Viewpoint("easel", "屋内画布", easel.station.x, easel.station.z, CanvasFrame.YAW, 0f),
            Viewpoint("overlook", "双峰远眺", crestX(150f), 150f, 0.14f, 0f),
        )
    }

    private fun evalHorn(x: Float, z: Float, h: Horn): Float {
        var dx = x - h.x
        var dz = z - h.z
        val a = dx * h.sx + dz * h.sz
        if (a > 0f) {
            dx += h.sx * a * (h.sheer - 1f)
            dz += h.sz * a * (h.sheer - 1f)
        }
        val dist = hypot(dx, dz)
        val ang = atan2(dz, dx)
        val s = dist * (1f +
            0.5f * (1f - abs(cos(1.5f * (ang - h.turn)))) * smoothstep(0f, 30f, dist) +
            0.26f * PerlinNoise.noise2D(x / 52f + h.x, z / 52f) +
            0.09f * PerlinNoise.noise2D(x / 19f, z / 19f + h.z))
        return h.top - h.fall * 100f * (max(s, 0f) / 100f).pow(0.76f)
    }

    private fun evalRaw(x: Float, z: Float, out: FloatArray) {
        val r = x - crestX(z)
        val i = abs(r)
        val a = if (r < 0f) 0.95f else 0.72f
        val o = 15f + 16f * exp(-((z - 150f) / 60f).let { it * it })
        var s = ridgeElev(z) - a * (sqrt(r * r + o * o) - o)
        s += 16f * PerlinNoise.noise2D(x / 190f + 2.3f, z / 190f - 1.1f) * smoothstep(15f, 120f, i)
        s += 5f * PerlinNoise.noise2D(x / 55f, z / 55f + 7f) * smoothstep(8f, 60f, i)
        val c = 1f - abs(PerlinNoise.noise2D(z / 44f + 0.5f * PerlinNoise.noise2D(x / 90f, z / 90f), x / 420f + 3f))
        s -= 15f * c * c * c * smoothstep(30f, 150f, i)
        s += 0.9f * PerlinNoise.noise2D(x / 17f + 3f, z / 17f) * smoothstep(3f, 25f, i) +
            0.3f * PerlinNoise.noise2D(x / 9f, z / 9f + 2f)
        val l = -smin(-evalHorn(x, z, horns[0]), -evalHorn(x, z, horns[1]), 10f)
        val u = smoothstep(-6f, 30f, l - s)
        val d = max(0f, PerlinNoise.noise2D(x / 27f + 11f, z / 27f - 4f) - 0.4f)
        s += 24f * d.pow(1.15f) * smoothstep(8f, 26f, i) * (1f - u)
        s = -smin(-s, -l, 14f)
        val f = max(u, max(0.4f * smoothstep(60f, 150f, i), smoothstep(0.05f, 0.3f, d) * (1f - u)))
        val p = s + 0.42f * x + 0.2f * z + 9f * PerlinNoise.noise2D(x / 90f, z / 90f)
        val m = smoothstep(-0.25f, 0.3f, PerlinNoise.noise2D(x / 33f + 5f, z / 33f - 2f))
        s += f * (1.6f * m * sin(p * 0.571f) + 2.6f * u * sin(p * 0.17f + 1.3f))
        val hEdge = 512f - (x * x * x * x + z * z * z * z).pow(0.25f)
        s = smin(s, 1.25f * (hEdge - 18f), 22f)
        val g = hypot(x - cabin.x, z - cabin.z)
        if (g < 27f) s += (cabin.y - s) * smoothstep(27f, 9f, g)
        out[0] = s
        out[1] = u
    }

    private fun bakeMoonShadows() {
        val moon = Atmosphere.AURORA.sunDir
        val span = 420f
        for (iz in 0 until shadowSize) {
            val z = -span + iz.toFloat() / (shadowSize - 1) * 2f * span
            for (ix in 0 until shadowSize) {
                val x = -span + ix.toFloat() / (shadowSize - 1) * 2f * span
                val y0 = heightAt(x, z) + 0.7f
                var lit = 1f
                if (y0 > 0.5f) {
                    var step = 6f
                    var t = 6f
                    while (t < 320f) {
                        val px = x + moon.x * t
                        val py = y0 + moon.y * t
                        val pz = z + moon.z * t
                        if (abs(px) > extent || abs(pz) > extent) break
                        val th = heightAt(px, pz)
                        if (th > py) {
                            lit = 0.08f
                            break
                        }
                        if (th > py - 4f) lit = min(lit, clamp01((py - th) / 4f))
                        t += step
                        step = min(22f, step * 1.18f)
                    }
                }
                shadowMap[ix + iz * shadowSize] = lit
            }
        }
    }

    private fun generatePines(): List<PineSpec> {
        val rng = LcgRng(31337L)
        val list = ArrayList<PineSpec>(1200)
        fun farEnough(x: Float, z: Float, minDist: Float): Boolean {
            val d2 = minDist * minDist
            for (p in list) {
                val dx = p.x - x
                val dz = p.z - z
                if (dx * dx + dz * dz <= d2) return false
            }
            return true
        }
        fun addPine(x: Float, z: Float, h: Float, full: Boolean) {
            val y = heightAt(x, z)
            list.add(PineSpec(x, y - 0.25f, z, h, h * (0.13f + 0.07f * rng.nextFloat()) + 0.25f, full))
        }

        // Dense foreground & ridge spruce grove around spawn (z = 172..348)
        var gz = 172f
        while (gz < 350f) {
            var gx = -84f
            while (gx <= 84f) {
                val ax = crestX(gz) + gx + (rng.nextFloat() - 0.5f) * 3f
                val az = gz + (rng.nextFloat() - 0.5f) * 3f
                val c = abs(ax - crestX(az))
                val clump = 0.5f + 0.5f * PerlinNoise.noise2D(ax / 23f + 4f, az / 23f - 9f)
                val prob = smoothstep(176f, 250f, az) * (0.2f + 0.8f * clump) * (1f - 0.5f * smoothstep(40f, 96f, c))
                if (rng.nextFloat() <= prob && c >= 2.7f && heightAt(ax, az) >= 12f &&
                    rockAt(ax, az) <= 0.4f && normalAt(ax, az).y >= 0.66f
                ) {
                    val h = (3f + 8.5f * rng.nextFloat().pow(1.4f)) *
                        (0.55f + 0.45f * smoothstep(180f, 240f, az)) *
                        (0.7f + 0.3f * smoothstep(2.7f, 7f, c))
                    if (farEnough(ax, az, 1.6f + h * 0.16f)) {
                        addPine(ax, az, h, true)
                    }
                }
                gx += 3.8f
            }
            gz += 3.8f
        }

        // Signature landmark sentinel pines along the upper ridge (exact from aurora_main.js)
        val landmarks = arrayOf(
            floatArrayOf(-7.5f, 143f, 5.6f),
            floatArrayOf(12.5f, 137f, 4.1f),
            floatArrayOf(-11f, 122f, 3.3f),
            floatArrayOf(8.5f, 104f, 2.7f),
            floatArrayOf(-6f, 166f, 4.6f),
            floatArrayOf(15f, 171f, 6.2f),
            // Hero close framing pines left & right of spawn (just like aurora_default.png!)
            floatArrayOf(-5.6f, 294f, 9.2f),
            floatArrayOf(5.8f, 293f, 10.5f),
            floatArrayOf(-9.2f, 286f, 8.0f),
            floatArrayOf(9.4f, 284f, 7.6f),
        )
        for (lm in landmarks) {
            val px = crestX(lm[1]) + lm[0]
            addPine(px, lm[1], lm[2], true)
        }

        // Distant valley pines
        repeat(3200) {
            val x = (rng.nextFloat() * 2f - 1f) * 380f
            val z = -280f + rng.nextFloat() * 700f
            val y = heightAt(x, z)
            if (y >= 10f && y <= 150f + 70f * smoothstep(100f, 250f, z) &&
                !(abs(x - crestX(z)) < 100f && z > 165f) &&
                PerlinNoise.noise2D(x / 37f + 1f, z / 37f + 6f) >= 0.12f &&
                rockAt(x, z) <= 0.4f && normalAt(x, z).y >= 0.7f &&
                farEnough(x, z, 4.2f)
            ) {
                addPine(x, z, 3.2f + 5.8f * rng.nextFloat(), false)
            }
        }
        return list
    }

    override fun heightAt(x: Float, z: Float): Float {
        val fx = clamp((x + extent) / (2f * extent) * (gridSize - 1), 0f, gridSize - 1.001f)
        val fz = clamp((z + extent) / (2f * extent) * (gridSize - 1), 0f, gridSize - 1.001f)
        val ix = floor(fx).toInt()
        val iz = floor(fz).toInt()
        val tx = fx - ix
        val tz = fz - iz
        val c00 = heights[ix + iz * gridSize]
        val c10 = heights[ix + 1 + iz * gridSize]
        val c01 = heights[ix + (iz + 1) * gridSize]
        val c11 = heights[ix + 1 + (iz + 1) * gridSize]
        // Same diagonal as the snow grid's (a,c,d) / (a,d,b) triangles.
        return if (tz >= tx) c00 + tz * (c01 - c00) + tx * (c11 - c01)
        else c00 + tx * (c10 - c00) + tz * (c11 - c10)
    }

    fun rockAt(x: Float, z: Float): Float {
        val ix = clamp(((x + extent) / (2f * extent) * (gridSize - 1)), 0f, (gridSize - 1).toFloat()).toInt()
        val iz = clamp(((z + extent) / (2f * extent) * (gridSize - 1)), 0f, (gridSize - 1).toFloat()).toInt()
        return rockMask[ix + iz * gridSize]
    }

    fun hornAt(x: Float, z: Float): Float {
        val ix = clamp(((x + extent) / (2f * extent) * (gridSize - 1)), 0f, (gridSize - 1).toFloat()).toInt()
        val iz = clamp(((z + extent) / (2f * extent) * (gridSize - 1)), 0f, (gridSize - 1).toFloat()).toInt()
        return hornMask[ix + iz * gridSize]
    }

    override fun normalAt(x: Float, z: Float): Vec3 {
        val e = 1.1f
        return Vec3(heightAt(x - e, z) - heightAt(x + e, z), 2f * e, heightAt(x, z - e) - heightAt(x, z + e)).normalized()
    }

    override fun woodSunAt(x: Float, y: Float, z: Float): Float {
        val span = 420f
        val fx = clamp((x + span) / (2f * span) * (shadowSize - 1), 0f, shadowSize - 1.001f)
        val fz = clamp((z + span) / (2f * span) * (shadowSize - 1), 0f, shadowSize - 1.001f)
        val ix = floor(fx).toInt()
        val iz = floor(fz).toInt()
        val tx = fx - ix
        val tz = fz - iz
        val s00 = shadowMap[ix + iz * shadowSize]
        val s10 = shadowMap[ix + 1 + iz * shadowSize]
        val s01 = shadowMap[ix + (iz + 1) * shadowSize]
        val s11 = shadowMap[ix + 1 + (iz + 1) * shadowSize]
        return lerp(lerp(s00, s10, tx), lerp(s01, s11, tx), tz)
    }

    fun inCabinFloor(x: Float, z: Float): Boolean =
        abs(x - cabin.x) < 3.15f && abs(z - cabin.z) < 2.55f

    fun inCabinThreshold(x: Float, z: Float): Boolean =
        inCabinFloor(x, z) || (abs(x - (cabin.x + 1.75f)) < 0.9f && z - cabin.z in 2.45f..4.3f)

    override fun isIndoors(x: Float, z: Float): Boolean = inCabinFloor(x, z)

    override fun clampCameraEye(feetPos: Vec3, desiredEye: Vec3): Vec3 {
        if (!inCabinFloor(feetPos.x, feetPos.z)) return desiredEye
        return Vec3(
            x = clamp(desiredEye.x, cabin.x - 2.65f, cabin.x + 2.65f),
            y = clamp(desiredEye.y, cabin.y + 0.85f, cabin.y + 2.18f),
            z = clamp(desiredEye.z, cabin.z - 2.05f, cabin.z + 2.05f),
        )
    }

    override fun resolveCollisions(x: Float, z: Float, radius: Float): Vec2 {
        var px = sanitizeFinite(x, spawn.x)
        var pz = sanitizeFinite(z, spawn.z)
        repeat(2) {
            for (c in treeColliders) {
                val dx = px - c.x
                val dz = pz - c.z
                val minD = c.r + radius
                val d2 = dx * dx + dz * dz
                if (d2 < minD * minD && d2 > 1e-6f) {
                    val d = sqrt(d2)
                    val push = (minD - d) / d
                    px += dx * push
                    pz += dz * push
                }
            }
            for (b in cabinColliders) {
                val dx = px - b.x
                val dz = pz - b.z
                val ox = b.hx + radius - abs(dx)
                val oz = b.hz + radius - abs(dz)
                if (ox > 0f && oz > 0f) {
                    if (ox < oz) px += if (dx >= 0f) ox else -ox
                    else pz += if (dz >= 0f) oz else -oz
                }
            }
        }
        return Vec2(px, pz)
    }

    override fun isOutOfBounds(x: Float, y: Float, z: Float): Boolean =
        !x.isFinite() || !y.isFinite() || !z.isFinite() || y < 1.5f || abs(x) > 470f || abs(z) > 470f

    companion object {
        fun crestX(z: Float): Float = 30f * sin(z / 140f) + 12f * sin(z / 47f + 1f)
        fun ridgeElev(z: Float): Float = 222f + 28f * exp(-((z - 150f) / 80f).let { it * it })
    }
}

/**
 * Exact Autumn Wood Winding Trail, Golden Clearing, 4 Tree Species (Oak, Birch, Ancient Oak, Crimson Maple),
 * and Baked Sunbeam/Shadow Map adapted from `main-DMghWsEL.js`.
 */
class AutumnTerrain(val gridSize: Int = 193, archive: PaintArchive = PaintArchive()) : TerrainField {
    override val extent: Float = 256f

    companion object {
        const val TYPE_BEECH = 0
        const val TYPE_BIRCH = 1
        const val TYPE_ANCIENT = 2
        const val TYPE_MAPLE = 3

        val CLEARING = Vec3(11f, 0f, -96f)
        const val CLEARING_R = 21f

        // Winding Autumn Brook & Rustic Wooden Footbridge crossing the trail cleanly ahead of `midwood`!
        val BRIDGE_CENTER = Vec2(4.70f, -14.95f)
        val BRIDGE_ALONG = Vec2(-0.32f, -0.95f).normalized()
        val BRIDGE_RIGHT = Vec2(0.95f, -0.32f).normalized()
        const val BRIDGE_HALF_LEN = 3.85f
        const val BRIDGE_HALF_W = 1.65f
        const val STREAM_HALF_W = 2.35f
        const val BAY_U = .617f
        const val BAY_OFFSET = .63f

        private fun catmullRomSpline(ctrl: Array<Vec2>, sub: Int): List<Vec2> {
            fun cp(i: Int) = ctrl[i.coerceIn(0, ctrl.lastIndex)]
            val pts = ArrayList<Vec2>(ctrl.size * sub + 1)
            for (seg in 0 until ctrl.size - 1) {
                val p0 = cp(seg - 1); val p1 = cp(seg); val p2 = cp(seg + 1); val p3 = cp(seg + 2)
                for (s in 0 until sub) {
                    val t = s.toFloat() / sub; val t2 = t * t; val t3 = t2 * t
                    fun cr(a: Float, b: Float, c: Float, d: Float) =
                        0.5f * (2f * b + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t2 + (-a + 3f * b - 3f * c + d) * t3)
                    pts.add(Vec2(cr(p0.x, p1.x, p2.x, p3.x), cr(p0.y, p1.y, p2.y, p3.y)))
                }
            }
            pts.add(ctrl.last())
            return pts
        }
    }

    data class TreeSpec(
        val x: Float,
        val y: Float,
        val z: Float,
        val type: Int,
        val tier: Int,
        val r: Float,
        val h: Float,
        val family: Int,
        val seed: Float,
        val leanX: Float,
        val leanZ: Float,
        val hero: Boolean = false,
    )

    data class CanopyBlocker(val x: Float, val y: Float, val z: Float, val r: Float)

    val pathPoints: List<Vec2>
    val streamPoints: List<Vec2>
    val bridgeBaseY: Float
    private val heights = FloatArray(gridSize * gridSize)
    private val wayMask = FloatArray(gridSize * gridSize)
    private val clearMask = FloatArray(gridSize * gridSize)
    private val mossMask = FloatArray(gridSize * gridSize)
    private val corridorDistGrid = FloatArray(gridSize * gridSize)
    private data class Pile(val p: Vec2, val fraction: Float)
    private val piles: List<Pile>
    private val tangents: List<Vec2>
    private val streamDistGrid = FloatArray(gridSize * gridSize)

    private val shadowSize = 192
    private val shadowHalf = 140f
    private val shadowMap = FloatArray(shadowSize * shadowSize) { 1f }

    val trees: List<TreeSpec>
    val canopyBlockers: List<CanopyBlocker>
    val treeColliders: List<CylinderCollider>
    val spawn: Vec3
    val viewpoints: List<Viewpoint>

    init {
        // Exact Catmull-Rom path from autumn_main.js (5 subdivisions/span = 41 points, max deviation < 0.03m, 5x faster!)
        pathPoints = catmullRomSpline(
            arrayOf(
                Vec2(2f, 96f), Vec2(0f, 80f), Vec2(-7f, 56f), Vec2(3f, 32f),
                Vec2(10f, 6f), Vec2(3f, -20f), Vec2(-5f, -44f), Vec2(4f, -68f), Vec2(10f, -90f),
            ),
            sub = 5,
        )

        // Meandering golden autumn brook flowing naturally downhill from WNW spring through bridge (4.7, -15) to SE basin!
        streamPoints = catmullRomSpline(
            arrayOf(
                Vec2(-44f, -28f), Vec2(-24f, -22f), Vec2(-8f, -18f), Vec2(4.7f, -15.0f),
                Vec2(17f, -8f), Vec2(27f, 8f), Vec2(38f, 32f),
            ),
            sub = 6,
        )

        tangents = streamPoints.indices.map { i ->
            (streamPoints[min(i + 1, streamPoints.lastIndex)] - streamPoints[max(0, i - 1)]).normalized()
        }

        // Pick the side of a pile once per streamline, in the local frame
        // nearest its centre. A moving tangent can otherwise reverse that side.
        piles = List(4) {
            val a = if (it < 2) -1 else 1
            val b = if (it % 2 == 0) -1 else 1
            val post = BRIDGE_CENTER + BRIDGE_ALONG * (a * BRIDGE_HALF_LEN * .34f) +
                BRIDGE_RIGHT * (b * (BRIDGE_HALF_W - .06f))
            val u = (410..590).minBy { i -> (sampleStream(i * .001f).first - post).length() } * .001f
            val (p, dir) = sampleStream(u)
            val delta = post - p
            Pile(post, (delta.y * dir.x - delta.x * dir.y) / streamWidth(u))
        }

        // Compute bridge base elevation from both bank abutments (before stream carving)
        val southBank = BRIDGE_CENTER - BRIDGE_ALONG * BRIDGE_HALF_LEN
        val northBank = BRIDGE_CENTER + BRIDGE_ALONG * BRIDGE_HALF_LEN
        bridgeBaseY = 0.5f * (
            evalRawGroundHeight(southBank.x, southBank.y, distToPath(southBank.x, southBank.y)) +
                evalRawGroundHeight(northBank.x, northBank.y, distToPath(northBank.x, northBank.y))
            )

        archive.fields("wood_field_$gridSize", heights, wayMask, clearMask, mossMask,
            corridorDistGrid, streamDistGrid) {
            for (iz in 0 until gridSize) {
                val z = -extent + iz.toFloat() / (gridSize - 1) * 2f * extent
                for (ix in 0 until gridSize) {
                    val x = -extent + ix.toFloat() / (gridSize - 1) * 2f * extent
                    val dPath = distToPath(x, z)
                    val dStream = distToStream(x, z)
                    val dClear = max(0f, hypot(x - CLEARING.x, z - CLEARING.z) - 18f)
                    val idx = ix + iz * gridSize
                    corridorDistGrid[idx] = min(dPath, dClear)
                    streamDistGrid[idx] = dStream
                    heights[idx] = evalHeight(x, z, dPath, dStream)
                    val jitter = PerlinNoise.noise2D(x * 0.9f, z * 0.9f) * 0.35f + PerlinNoise.noise2D(x * 0.23f, z * 0.23f) * 0.5f
                    wayMask[idx] = 1f - smoothstep(0.75f, 1.9f, dPath + jitter)
                    clearMask[idx] = evalClearing(x, z)
                    val bankMoss = smoothstep(5.5f, 2.0f, dStream) * 0.45f
                    mossMask[idx] = clamp01(0.5f + 0.6f * PerlinNoise.noise2D(x / 17f + 9f, z / 17f) +
                        0.3f * PerlinNoise.noise2D(x / 5f, z / 5f + 4f) + bankMoss)
                }
            }
        }

        trees = generateTrees()
        treeColliders = trees
            .filter { it.tier <= 1 && corridorDistAt(it.x, it.z) < 75f }
            .map { CylinderCollider(it.x, it.z, it.r * 1.15f) }

        val blockers = ArrayList<CanopyBlocker>(trees.size * 5)
        val rng = LcgRng(99173L)
        for (tr in trees) {
            val crownY = tr.y + tr.h * (if (tr.hero) 0.66f else 0.80f)
            val crownR = when {
                tr.hero -> 11.5f
                tr.type == TYPE_ANCIENT -> 7.5f
                tr.type == TYPE_BIRCH -> 2.8f + rng.nextFloat()
                else -> 4.2f + rng.nextFloat() * 1.8f + tr.r * 2f
            }
            val trunkH = tr.h * (if (tr.type == TYPE_BIRCH) 0.95f else 0.80f)
            val cx = tr.x + tr.leanX * trunkH
            val cz = tr.z + tr.leanZ * trunkH
            blockers.add(CanopyBlocker(cx, crownY, cz, crownR * 0.65f))
            if (tr.tier == 0) {
                repeat(if (tr.hero) 5 else 3) {
                    val a = rng.nextFloat() * TAU
                    val d = crownR * (0.35f + 0.45f * rng.nextFloat())
                    blockers.add(CanopyBlocker(cx + cos(a) * d, crownY + (rng.nextFloat() - 0.3f) * 3.5f, cz + sin(a) * d, crownR * 0.48f))
                }
            }
        }
        canopyBlockers = blockers

        // Bake dappled diagonal golden sunbeams & plum trunk/crown shadows!
        archive.fields("wood_shade_$gridSize", shadowMap) { bakeWoodShadows() }

        spawn = Vec3(0f, heightAt(0f, 78f), 78f)
        viewpoints = listOf(
            Viewpoint("trail", "金秋林径", 0f, 78f, 0f, 5.3f),
            Viewpoint("bridge", "清溪木桥", 6.4f, -8.6f, 0.28f, 0f),
            Viewpoint("clearing", "阳光空地", 11.5f, -76f, -0.11f, 5.3f),
            Viewpoint("sunbeams", "密林光柱", -4f, 44f, 0.22f, 0f),
            Viewpoint("midwood", "红枫幽径", 8f, 10f, 0.14f, 0f),
        )
    }

    /** O(1) distance from the meandering Autumn brook centerline. */
    fun streamDistAt(x: Float, z: Float): Float {
        val ix = clamp((x + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        val iz = clamp((z + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        return streamDistGrid[ix + iz * gridSize]
    }

    fun distToStream(x: Float, z: Float): Float {
        var best = Float.POSITIVE_INFINITY
        for (i in 0 until streamPoints.size - 1) {
            val a = streamPoints[i]
            val b = streamPoints[i + 1]
            val dx = b.x - a.x
            val dz = b.y - a.y
            val len2 = max(1e-6f, dx * dx + dz * dz)
            val t = clamp01(((x - a.x) * dx + (z - a.y) * dz) / len2)
            val d = hypot(x - a.x - dx * t, z - a.y - dz * t)
            if (d < best) best = d
        }
        return best
    }

    /** Nearest world point on the stream surface (for stereo spatial babbling-brook audio panning). */
    fun nearestStreamPoint(x: Float, z: Float): Vec3 {
        var bestD = Float.POSITIVE_INFINITY
        var bx = BRIDGE_CENTER.x
        var bz = BRIDGE_CENTER.y
        for (i in 0 until streamPoints.size - 1) {
            val a = streamPoints[i]
            val b = streamPoints[i + 1]
            val dx = b.x - a.x
            val dz = b.y - a.y
            val len2 = max(1e-6f, dx * dx + dz * dz)
            val t = clamp01(((x - a.x) * dx + (z - a.y) * dz) / len2)
            val px = a.x + dx * t
            val pz = a.y + dz * t
            val d = hypot(x - px, z - pz)
            if (d < bestD) {
                bestD = d
                bx = px
                bz = pz
            }
        }
        return Vec3(bx, streamWaterHeightAt(bx, bz), bz)
    }

    /** Evaluates position and unit downstream flow tangent along normalized stream parameter `u in [0, 1]`. */
    fun sampleStream(u01: Float): Pair<Vec2, Vec2> {
        val f = clamp01(u01) * (streamPoints.size - 1)
        val i = min(streamPoints.size - 2, floor(f).toInt())
        val t = f - i
        val a = streamPoints[i]
        val b = streamPoints[i + 1]
        val pos = Vec2(lerp(a.x, b.x, t), lerp(a.y, b.y, t))
        val dir = (tangents[i] * (1f - t) + tangents[i + 1] * t).normalized()
        return pos to dir
    }

    // A single sloping plane exactly interpolates across every drawn water triangle.
    // Both x and z increase downstream. No nearest-trail scan in the particle loop.
    fun streamWaterHeightAt(x: Float, z: Float): Float =
        bridgeBaseY - .34f - .015f * (x - BRIDGE_CENTER.x) - .013f * (z - BRIDGE_CENTER.y)

    val streamNormal = Vec3(.015f, 1f, .013f).normalized()

    fun streamWidth(u: Float) = STREAM_HALF_W * (1f + .105f * sin(u * 11f + .5f))

    private val baySection by lazy { sampleStream(BAY_U) }

    /** Intersect the hand ray with the vertical cross-section through both
     * ring centres. A seated hand may be almost level with the water. */
    fun baySteering(origin: Vec3, direction: Vec3): Float? {
        if (!origin.isFinite() || !direction.isFinite()) return null
        val (center, tangent) = baySection
        val forward = direction.x * tangent.x + direction.z * tangent.y
        if (abs(forward) < .0001f) return null
        val dx = center.x - origin.x
        val dz = center.y - origin.z
        val t = (dx * tangent.x + dz * tangent.y) / forward
        if (t <= 0f) return null
        val x = t * direction.x - dx
        val z = t * direction.z - dz
        val side = z * tangent.x - x * tangent.y
        val reach = streamWidth(BAY_U) * BAY_OFFSET
        // Absorb only floating point round-off at the two endpoints.
        return if (abs(side) >= reach - .0001f) sign(side) else side / reach
    }

    /** Push a streamline sideways before the two submerged pairs of timber piles. */
    fun flowPoint(u: Float, fraction: Float, lane: Float = fraction): Vec3 {
        val (center, tangent) = sampleStream(u)
        val width = streamWidth(u)
        var lateral = width * fraction.coerceIn(-.91f, .91f)
        if (u in .41f.. .59f) {
            for ((post, split) in piles) {
                val dx = post.x - center.x
                val dz = post.y - center.y
                val along = dx * tangent.x + dz * tangent.y
                val side = -dx * tangent.y + dz * tangent.x
                val route = when {
                    split > .70f -> -1f
                    split < -.70f -> 1f
                    lane < split -> -1f
                    else -> 1f
                }
                val deflection = (.32f - (lateral - side) * route).coerceAtLeast(0f)
                lateral += route * deflection * smoothstep(1.43f, .23f, abs(along))
            }
        }
        val x = center.x - tangent.y * lateral
        val z = center.y + tangent.x * lateral
        return Vec3(x, streamWaterHeightAt(x, z), z)
    }

    fun bridgeLocalCoords(x: Float, z: Float): Vec2 {
        val dx = x - BRIDGE_CENTER.x
        val dz = z - BRIDGE_CENTER.y
        val along = dx * BRIDGE_ALONG.x + dz * BRIDGE_ALONG.y
        val across = dx * BRIDGE_RIGHT.x + dz * BRIDGE_RIGHT.y
        return Vec2(along, across)
    }

    fun isOnBridge(x: Float, z: Float): Boolean {
        val uv = bridgeLocalCoords(x, z)
        return abs(uv.x) <= BRIDGE_HALF_LEN + 0.15f && abs(uv.y) <= BRIDGE_HALF_W + 0.08f
    }

    override fun isOnWoodSurface(x: Float, z: Float): Boolean = isOnBridge(x, z)

    fun bridgeDeckHeightAt(x: Float, z: Float): Float {
        val uv = bridgeLocalCoords(x, z)
        val uNorm = clamp(uv.x / BRIDGE_HALF_LEN, -1f, 1f)
        val arch = cos(uNorm * (PI.toFloat() * 0.5f)).coerceAtLeast(0f)
        return bridgeBaseY + 0.04f + 0.44f * arch
    }

    /** O(1) distance from the nearest walkable trail or sunlit clearing edge (used for corridor mist & tree placement). */
    fun corridorDistAt(x: Float, z: Float): Float {
        val ix = clamp((x + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        val iz = clamp((z + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        return corridorDistGrid[ix + iz * gridSize]
    }

    fun distToPath(x: Float, z: Float): Float {
        var best = Float.POSITIVE_INFINITY
        for (i in 0 until pathPoints.size - 1) {
            val a = pathPoints[i]
            val b = pathPoints[i + 1]
            val dx = b.x - a.x
            val dz = b.y - a.y
            val t = clamp01(((x - a.x) * dx + (z - a.y) * dz) / (dx * dx + dz * dz))
            val d = hypot(x - a.x - dx * t, z - a.y - dz * t)
            if (d < best) best = d
        }
        return best
    }

    private fun evalClearing(x: Float, z: Float): Float {
        val d = hypot(x - CLEARING.x, z - CLEARING.z) + PerlinNoise.noise2D(x * 0.11f, z * 0.11f) * 3.5f
        return 1f - clamp01((d - CLEARING_R * 0.72f) / (CLEARING_R * 0.5f))
    }

    private fun evalRawGroundHeight(x: Float, z: Float, dPath: Float): Float {
        var h = 2.8f * PerlinNoise.noise2D(x / 74f + 3.1f, z / 74f - 1.7f) +
            1.2f * PerlinNoise.noise2D(x / 26f, z / 26f) +
            0.3f * PerlinNoise.noise2D(x / 8.3f, z / 8.3f)
        h += 5.5f * smoothstep(70f, -110f, z)
        h -= 0.28f * exp(-(dPath * dPath) / 3.2f)
        return h
    }

    private fun evalHeight(x: Float, z: Float, dPath: Float, dStream: Float): Float {
        val raw = evalRawGroundHeight(x, z, dPath)
        if (dStream > 7f) return raw
        val bed = streamWaterHeightAt(x, z) + lerp(-.68f, .42f, smoothstep(1.65f, 4f, dStream))
        return lerp(bed, raw, smoothstep(4f, 7f, dStream))
    }

    private fun generateTrees(): List<TreeSpec> {
        val rng = LcgRng(4471L)
        val list = ArrayList<TreeSpec>(900)
        val famTable = intArrayOf(0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 3, 3)

        fun addTree(x: Float, z: Float, type: Int, tier: Int, scale: Float = 1f) {
            val r = when (type) {
                TYPE_BIRCH -> 0.13f + rng.nextFloat() * 0.08f
                TYPE_ANCIENT -> 0.75f + rng.nextFloat() * 0.30f
                else -> 0.26f + rng.nextFloat() * rng.nextFloat() * 0.42f
            } * scale
            val h = when (type) {
                TYPE_BIRCH -> 15f + rng.nextFloat() * 6f
                TYPE_ANCIENT -> 19f + rng.nextFloat() * 4f
                else -> 21f + rng.nextFloat() * 8f + r * 5f
            }
            val fam = when (type) {
                TYPE_BIRCH -> 4
                TYPE_MAPLE -> if (rng.nextFloat() < 0.75f) 2 else 1
                TYPE_ANCIENT -> if (rng.nextFloat() < 0.5f) 3 else 0
                else -> famTable[rng.nextInt(famTable.size)]
            }
            list.add(
                TreeSpec(
                    x = x, y = heightAt(x, z), z = z, type = type, tier = tier, r = r, h = h,
                    family = fam, seed = rng.nextFloat() * 1000f,
                    leanX = (rng.nextFloat() - 0.5f) * 0.09f, leanZ = (rng.nextFloat() - 0.5f) * 0.09f,
                )
            )
        }

        val step = 7.2f
        for (gz in -24..24) {
            for (gx in -24..24) {
                val x = (gx + 0.15f + rng.nextFloat() * 0.7f) * step
                val z = (gz + 0.15f + rng.nextFloat() * 0.7f) * step - 8f
                val dist = hypot(max(0f, abs(x) - 10f), max(0f, abs(z + 8f) - 100f))
                if (dist > 140f || rng.nextFloat() > 0.84f) continue
                val dp = if (dist < 60f) distToPath(x, z) else 99f
                if (dp < 2.7f || evalClearing(x, z) > 0.25f) continue
                if (streamDistAt(x, z) < STREAM_HALF_W + 1.25f) continue
                if (hypot(x - BRIDGE_CENTER.x, z - BRIDGE_CENTER.y) < 5.4f) continue
                val n1 = PerlinNoise.noise2D(x / 46f + 5f, z / 46f - 3f)
                val n2 = PerlinNoise.noise2D(x / 31f - 7f, z / 31f + 2f)
                val type = when {
                    n1 > 0.42f -> TYPE_BIRCH
                    n2 > 0.50f -> TYPE_MAPLE
                    rng.nextFloat() < 0.04f -> TYPE_ANCIENT
                    else -> TYPE_BEECH
                }
                val tier = when {
                    dist < 40f -> 0
                    dist < 85f -> 1
                    else -> 2
                }
                addTree(x, z, type, tier)
            }
        }

        // Giant Hero Oak in the sunlit clearing!
        val hx = CLEARING.x + 3f
        val hz = CLEARING.z - 2f
        list.add(
            TreeSpec(
                x = hx, y = heightAt(hx, hz), z = hz, type = TYPE_ANCIENT, tier = 0,
                r = 1.25f, h = 23f, family = 0, seed = 77f, leanX = 0.03f, leanZ = -0.02f, hero = true,
            )
        )

        // Two iconic dramatic foreground framing trunks near spawn (exact from autumn_main.js!)
        addTree(-5.5f, 78f - 13f, TYPE_BEECH, 0, 1.9f)
        addTree(6.2f, 78f - 19f, TYPE_BEECH, 0, 1.6f)
        return list
    }

    private fun bakeWoodShadows() {
        val sun = Atmosphere.AUTUMN.sunDir
        val invSunY = 1f / max(sun.y, 0.25f)
        val noise = NoiseTable.shared

        // Spatial buckets for fast tree trunk & crown shadow intersection
        val relevantTrees = trees.filter { abs(it.x) < shadowHalf + 40f && abs(it.z) < shadowHalf + 50f }
        val relevantCrowns = canopyBlockers.filter { abs(it.x) < shadowHalf + 40f && abs(it.z) < shadowHalf + 50f }

        // Start fully lit, then stamp trunk shadow strips + dappled crown shadows
        shadowMap.fill(1f)
        val cellSize = (2f * shadowHalf) / (shadowSize - 1)
        val invCell = 1f / cellSize

        fun stampShadow(wx: Float, wz: Float, radX: Float, radZ: Float, darkness: Float, soft: Boolean) {
            val ix0 = clamp(((wx - radX + shadowHalf) * invCell), 0f, (shadowSize - 1).toFloat()).toInt()
            val ix1 = clamp(((wx + radX + shadowHalf) * invCell), 0f, (shadowSize - 1).toFloat()).toInt()
            val iz0 = clamp(((wz - radZ + shadowHalf) * invCell), 0f, (shadowSize - 1).toFloat()).toInt()
            val iz1 = clamp(((wz + radZ + shadowHalf) * invCell), 0f, (shadowSize - 1).toFloat()).toInt()
            for (iz in iz0..iz1) {
                val gz = -shadowHalf + iz * cellSize
                val dz = (gz - wz) / radZ
                for (ix in ix0..ix1) {
                    val gx = -shadowHalf + ix * cellSize
                    val dx = (gx - wx) / radX
                    val d2 = dx * dx + dz * dz
                    if (d2 < 1f) {
                        val factor = if (soft) smoothstep(1f, 0.25f, sqrt(d2)) else 1f
                        val idx = ix + iz * shadowSize
                        shadowMap[idx] = min(shadowMap[idx], 1f - darkness * factor)
                    }
                }
            }
        }

        // Project crisp diagonal trunk shadow bands along -sunDir (opposite sun direction)
        val projX = -sun.x * invSunY
        val projZ = -sun.z * invSunY
        for (tr in relevantTrees) {
            val steps = 14
            for (k in 0..steps) {
                val h = k.toFloat() / steps * tr.h * 0.72f
                val sx = tr.x + projX * h
                val sz = tr.z + projZ * h
                val r = max(0.32f, tr.r * (1.25f - 0.55f * (k.toFloat() / steps)))
                stampShadow(sx, sz, r * 1.1f, r * 1.1f, 0.92f, soft = false)
            }
        }

        // Project mottled canopy leaf shadows leaving golden sunbeam bands cutting through!
        for (cb in relevantCrowns) {
            val dh = max(2f, cb.y - heightAt(cb.x, cb.z))
            val sx = cb.x + projX * dh
            val sz = cb.z + projZ * dh
            val rx = cb.r * 0.92f
            val rz = cb.r * 1.15f
            stampShadow(sx, sz, rx, rz, 0.85f, soft = true)
        }

        // Add subtle organic sun-dapple breaks through leaves using NoiseTable
        for (iz in 0 until shadowSize) {
            val z = -shadowHalf + iz * cellSize
            for (ix in 0 until shadowSize) {
                val x = -shadowHalf + ix * cellSize
                val idx = ix + iz * shadowSize
                val dapple = noise.r(x / 11f, z / 11f)
                if (shadowMap[idx] < 0.5f && dapple > 0.72f) {
                    shadowMap[idx] = lerp(shadowMap[idx], 0.95f, smoothstep(0.72f, 0.84f, dapple))
                }
            }
        }
    }

    fun groundHeightAt(x: Float, z: Float): Float {
        val fx = clamp((x + extent) / (2f * extent) * (gridSize - 1), 0f, gridSize - 1.001f)
        val fz = clamp((z + extent) / (2f * extent) * (gridSize - 1), 0f, gridSize - 1.001f)
        val ix = floor(fx).toInt()
        val iz = floor(fz).toInt()
        val tx = fx - ix
        val tz = fz - iz
        val c00 = heights[ix + iz * gridSize]
        val c10 = heights[ix + 1 + iz * gridSize]
        val c01 = heights[ix + (iz + 1) * gridSize]
        val c11 = heights[ix + 1 + (iz + 1) * gridSize]
        return lerp(lerp(c00, c10, tx), lerp(c01, c11, tx), tz)
    }

    override fun heightAt(x: Float, z: Float): Float {
        val base = groundHeightAt(x, z)
        if (!isOnBridge(x, z)) return base
        return max(base, bridgeDeckHeightAt(x, z))
    }

    fun landAt(x: Float, z: Float): Vec3 {
        val ix = clamp((x + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        val iz = clamp((z + extent) / (2f * extent) * (gridSize - 1), 0f, (gridSize - 1).toFloat()).toInt()
        val idx = ix + iz * gridSize
        return Vec3(wayMask[idx], clearMask[idx], mossMask[idx])
    }

    override fun normalAt(x: Float, z: Float): Vec3 {
        val e = 0.75f
        return Vec3(heightAt(x - e, z) - heightAt(x + e, z), 2f * e, heightAt(x, z - e) - heightAt(x, z + e)).normalized()
    }

    override fun woodSunAt(x: Float, y: Float, z: Float): Float {
        if (abs(x) >= shadowHalf - 1f || abs(z) >= shadowHalf - 1f) {
            return smoothstep(0.56f, 0.62f, NoiseTable.shared.r(x / 29f, z / 29f))
        }
        val fx = clamp((x + shadowHalf) / (2f * shadowHalf) * (shadowSize - 1), 0f, shadowSize - 1.001f)
        val fz = clamp((z + shadowHalf) / (2f * shadowHalf) * (shadowSize - 1), 0f, shadowSize - 1.001f)
        val ix = floor(fx).toInt()
        val iz = floor(fz).toInt()
        val tx = fx - ix
        val tz = fz - iz
        val s00 = shadowMap[ix + iz * shadowSize]
        val s10 = shadowMap[ix + 1 + iz * shadowSize]
        val s01 = shadowMap[ix + (iz + 1) * shadowSize]
        val s11 = shadowMap[ix + 1 + (iz + 1) * shadowSize]
        return lerp(lerp(s00, s10, tx), lerp(s01, s11, tx), tz)
    }

    override fun resolveCollisions(x: Float, z: Float, radius: Float): Vec2 {
        var px = sanitizeFinite(x, spawn.x)
        var pz = sanitizeFinite(z, spawn.z)
        repeat(2) {
            for (c in treeColliders) {
                val dx = px - c.x
                val dz = pz - c.z
                val minD = c.r + radius
                val d2 = dx * dx + dz * dz
                if (d2 < minD * minD && d2 > 1e-6f) {
                    val d = sqrt(d2)
                    val push = (minD - d) / d
                    px += dx * push
                    pz += dz * push
                }
            }
            // Keep players safely inside the wooden bridge handrails while crossing the brook!
            val buv = bridgeLocalCoords(px, pz)
            if (abs(buv.x) < BRIDGE_HALF_LEN - 0.12f && abs(buv.y) < BRIDGE_HALF_W + 0.55f) {
                val maxV = BRIDGE_HALF_W - 0.16f - radius
                if (abs(buv.y) > maxV && abs(buv.y) < BRIDGE_HALF_W + 0.35f) {
                    val clampedV = if (buv.y >= 0f) maxV else -maxV
                    val deltaV = clampedV - buv.y
                    px += BRIDGE_RIGHT.x * deltaV
                    pz += BRIDGE_RIGHT.y * deltaV
                }
            }
        }
        return Vec2(px, pz)
    }

    override fun isOutOfBounds(x: Float, y: Float, z: Float): Boolean =
        !x.isFinite() || !y.isFinite() || !z.isFinite() || y < heightAt(x, z) - 6f || distToPath(x, z) > 85f
}
