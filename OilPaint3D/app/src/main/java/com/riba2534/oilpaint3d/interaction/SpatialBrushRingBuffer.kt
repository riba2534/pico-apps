package com.riba2534.oilpaint3d.interaction

import com.riba2534.oilpaint3d.oil.Atmosphere
import com.riba2534.oilpaint3d.oil.OilColor
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Rgb
import com.riba2534.oilpaint3d.oil.SceneId
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.oil.clamp
import com.riba2534.oilpaint3d.oil.clamp01
import com.riba2534.oilpaint3d.oil.lerp
import com.riba2534.oilpaint3d.oil.sanitizeFinite
import com.riba2534.oilpaint3d.oil.smoothstep
import com.riba2534.oilpaint3d.render.StrokeMeshBuilder
import kotlin.math.abs
import kotlin.math.sin

/**
 * Fixed-capacity (192-slot) structure-of-arrays ring buffer for mid-air 3D impasto oil-paint
 * ribbon strokes. Reuses OilPaint3D's 512px unpremultiplied `BrushAtlas` impasto cells via
 * `BlendingMode.FADE` and linear HDR pigment palettes tailored to Aurora & Autumn wood.
 *
 * Strokes bloom in softly (0..6%), shimmer & drift gently (6..58%), and dissolve cleanly with
 * a quadratic fade (58..100%).
 */
class SpatialBrushRingBuffer(val capacity: Int = DEFAULT_CAPACITY) {
    private val alive = BooleanArray(capacity)
    private val px = FloatArray(capacity)
    private val py = FloatArray(capacity)
    private val pz = FloatArray(capacity)
    private val ax = FloatArray(capacity)
    private val ay = FloatArray(capacity)
    private val az = FloatArray(capacity)
    private val rx = FloatArray(capacity)
    private val ry = FloatArray(capacity)
    private val rz = FloatArray(capacity)
    private val width = FloatArray(capacity)
    private val length = FloatArray(capacity)
    private val c1r = FloatArray(capacity)
    private val c1g = FloatArray(capacity)
    private val c1b = FloatArray(capacity)
    private val c2r = FloatArray(capacity)
    private val c2g = FloatArray(capacity)
    private val c2b = FloatArray(capacity)
    private val age = FloatArray(capacity)
    private val lifetime = FloatArray(capacity)
    private val cell = IntArray(capacity)
    private val flipFlags = IntArray(capacity)
    private val sceneTag = IntArray(capacity)

    private var writeCursor = 0
    private var paintingActive = false
    private var hasLastEmit = false
    private var lastEmitPos = Vec3.ZERO
    private var lastAlong = Vec3.FORWARD
    private var arcProgress = 0f
    private val dissolving = BooleanArray(capacity)

    var activeCount: Int = 0
        private set
    var totalEmitted: Long = 0L
        private set
    var isDirty: Boolean = false
        private set

    fun clear() {
        for (i in 0 until capacity) alive[i] = false
        writeCursor = 0
        activeCount = 0
        paintingActive = false
        hasLastEmit = false
        dissolving.fill(false)
        isDirty = true
    }

    /** Softly dissolves all live strokes over at most 0.23s (triggered by Left Trigger double-tap). */
    fun fastDissolve() {
        if (activeCount == 0) return
        // A held hand can lay down a fresh dab in this same frame. Only the
        // slots alive now fade fast. Replacement dabs reset their own flags.
        for (i in 0 until capacity) {
            if (alive[i]) {
                dissolving[i] = true
                val minFadeAge = lifetime[i] * 0.62f
                if (age[i] < minFadeAge) age[i] = minFadeAge
            }
        }
        isDirty = true
    }

    fun endStroke() {
        paintingActive = false
        hasLastEmit = false
    }

    /**
     * Emits overlapping impasto dabs along the moving controller brush tip when trigger pressure &
     * spatial spacing thresholds are satisfied. Returns true if a new stroke was emitted.
     */
    fun tryEmit(
        scene: SceneId,
        tipPos: Vec3,
        handRotWorld: Quat,
        handVelWorld: Vec3,
        eyePos: Vec3,
        triggerValue: Float,
    ): Boolean {
        val trig = clamp(sanitizeFinite(triggerValue), 0f, 1f)
        if (trig < EMIT_TRIGGER_MIN || !tipPos.isFinite() || !eyePos.isFinite()) {
            endStroke()
            return false
        }

        val speed = if (handVelWorld.isFinite()) handVelWorld.length() else 0f
        val minSpacing = lerp(MIN_SPACING_SLOW, MIN_SPACING_FAST, clamp01(speed / 2.2f))

        if (!paintingActive || !hasLastEmit) {
            // Seed anchor without dropping a stationary blob until hand glides slightly
            paintingActive = true
            hasLastEmit = true
            lastEmitPos = tipPos
            lastAlong = handRotWorld.normalized().rotate(Vec3.RIGHT).normalized()
            return false
        }

        val delta = tipPos - lastEmitPos
        val dist = delta.length()
        if (dist < minSpacing) return false
        if (dist > MAX_STEP_JUMP) {
            // Tracking jump / teleport — re-anchor cleanly instead of stretching a giant ribbon
            lastEmitPos = tipPos
            return false
        }

        // A fast sample may span several bristle footprints. The gap guard above
        // still breaks the ribbon on teleports. Bound both work and spacing.
        val steps = kotlin.math.ceil(dist / minSpacing).toInt().coerceIn(1, 16)
        val from = lastEmitPos
        for (step in 1..steps) {
            val to = from.lerpTo(tipPos, step.toFloat() / steps)
            emit(scene, to, handRotWorld, eyePos, speed, trig)
        }
        return true
    }

    private fun emit(scene: SceneId, tipPos: Vec3, handRotWorld: Quat, eyePos: Vec3, speed: Float, trig: Float) {
        val delta = tipPos - lastEmitPos
        val dist = delta.length()
        val rawDir = delta / dist
        val along = (lastAlong * 0.35f + rawDir * 0.65f).normalized()
        val toEye = (eyePos - tipPos).normalized()
        val viewAcross = (along cross toEye).let { if (it.lengthSq() < 1e-4f) Vec3.UP else it.normalized() }
        val rollHint = handRotWorld.normalized().rotate(Vec3.UP)
        val rollProj = (rollHint - along * rollHint.dot(along)).let {
            if (it.lengthSq() < 1e-4f) viewAcross else it.normalized()
        }
        // Sculptural 3D parallax: 68% billboard-readable + 32% real brush wrist roll
        val across = (viewAcross * 0.68f + rollProj * 0.32f).normalized()

        val pressT = clamp01((trig - EMIT_TRIGGER_MIN) / (1f - EMIT_TRIGGER_MIN))
        val w = lerp(0.045f, 0.135f, pressT)
        val l = lerp(0.11f, 0.30f, clamp01(speed / 2.4f)).coerceAtLeast(dist * 1.35f).coerceAtMost(0.34f)

        arcProgress += dist
        val slot = writeCursor
        writeCursor = (writeCursor + 1) % capacity
        val (lin1, lin2) = samplePaletteLinear(scene, arcProgress, slot)

        val wasAlive = alive[slot]
        alive[slot] = true
        px[slot] = (lastEmitPos.x + tipPos.x) * 0.5f
        py[slot] = (lastEmitPos.y + tipPos.y) * 0.5f
        pz[slot] = (lastEmitPos.z + tipPos.z) * 0.5f
        ax[slot] = along.x; ay[slot] = along.y; az[slot] = along.z
        rx[slot] = across.x; ry[slot] = across.y; rz[slot] = across.z
        width[slot] = w
        length[slot] = l
        c1r[slot] = lin1.r; c1g[slot] = lin1.g; c1b[slot] = lin1.b
        c2r[slot] = lin2.r; c2g[slot] = lin2.g; c2b[slot] = lin2.b
        age[slot] = 0f
        lifetime[slot] = lerp(LIFETIME_MIN, LIFETIME_MAX, ((slot * 37) % 100) / 99f)
        cell[slot] = BRUSH_CELLS[slot % BRUSH_CELLS.size]
        flipFlags[slot] = (slot and 1) or (((slot shr 1) and 1) shl 1)
        sceneTag[slot] = if (scene == SceneId.AURORA) 0 else 1

        if (!wasAlive) activeCount++
        totalEmitted++
        dissolving[slot] = false
        lastEmitPos = tipPos
        lastAlong = along
        isDirty = true
    }

    /** Advances stroke ages, subtle painterly atmospheric drift, and automatic clean expiration. */
    fun step(dtRaw: Float) {
        val dt = clamp(sanitizeFinite(dtRaw), 0f, 0.05f)
        if (dt <= 0f || activeCount == 0) return

        var live = 0
        val autWindX = Atmosphere.AUTUMN.wind.x * 0.055f
        val autWindZ = Atmosphere.AUTUMN.wind.y * 0.055f

        for (i in 0 until capacity) {
            if (!alive[i]) continue
            val nextAge = age[i] + dt * (if (dissolving[i]) FAST_DISSOLVE_RATE else 1f)
            if (nextAge >= lifetime[i]) {
                alive[i] = false
                continue
            }
            age[i] = nextAge
            if (sceneTag[i] == 0) {
                // Aurora: gentle weightless upward starlight drift
                py[i] += 0.026f * dt
                px[i] += sin(nextAge * 1.4f + i * 0.7f) * 0.012f * dt
            } else {
                // Autumn: poetic warm golden breeze drift
                px[i] += autWindX * dt
                pz[i] += autWindZ * dt
                py[i] += sin(nextAge * 1.8f + i * 0.9f) * 0.015f * dt
            }
            live++
        }
        activeCount = live
        isDirty = true
    }

    /**
     * Rewrites all [capacity] quad slots into [builder] with fixed vertex count (`capacity * 4`),
     * collapsing inactive slots to zero-area alpha-0 quads for lock-free dynamic RawMesh uploads.
     */
    fun writeToMesh(builder: StrokeMeshBuilder, eyePos: Vec3, initial: Boolean = false) {
        builder.clearForRewrite()
        if (initial) {
            // Generous world bounds covering both Aurora (y~225) and Autumn (y~0..40) without culling
            builder.expandBounds(0f, 180f, 0f, 520f, 260f, 520f)
        }
        val safeEye = eyePos.sanitized()
        for (i in 0 until capacity) {
            if (!alive[i]) {
                builder.addDab(
                    center = Vec3.ZERO,
                    along = Vec3.UP,
                    across = Vec3.RIGHT,
                    normal = Vec3.FORWARD,
                    width = 0f,
                    length = 0f,
                    cell = 0,
                    c1 = ZERO_RGB,
                    c2 = ZERO_RGB,
                    alpha = 0f,
                    alreadyLinear = true,
                )
                continue
            }
            val u = clamp01(age[i] / lifetime[i])
            val alpha = if (u < .06f) .80f + .20f * evalFadeAlpha(u) else evalFadeAlpha(u)
            val scaleMul = if (u > 0.58f) lerp(1.0f, 0.72f, smoothstep(0.58f, 1.0f, u)) else 1f
            val shimmer = 1f + 0.06f * sin(age[i] * 3.2f + i * 0.85f)

            val center = Vec3(px[i], py[i], pz[i])
            val along = Vec3(ax[i], ay[i], az[i])
            val across = Vec3(rx[i], ry[i], rz[i])
            val normal = (safeEye - center).normalized()
            val c1 = Rgb(c1r[i] * shimmer, c1g[i] * shimmer, c1b[i] * shimmer)
            val c2 = Rgb(c2r[i] * shimmer, c2g[i] * shimmer, c2b[i] * shimmer)
            val flags = flipFlags[i]
            builder.addDab(
                center = center,
                along = along,
                across = across,
                normal = normal,
                width = width[i] * scaleMul,
                length = length[i] * scaleMul,
                cell = cell[i],
                c1 = c1,
                c2 = c2,
                flipU = (flags and 1) != 0,
                flipV = (flags and 2) != 0,
                alpha = alpha,
                alreadyLinear = true,
            )
        }
        isDirty = false
    }

    companion object {
        const val DEFAULT_CAPACITY = 192
        const val EMIT_TRIGGER_MIN = 0.28f
        const val LIFETIME_MIN = 5.5f
        const val LIFETIME_MAX = 7.2f
        const val FAST_DISSOLVE_RATE = 12.0f
        private const val MIN_SPACING_SLOW = 0.055f
        private const val MIN_SPACING_FAST = 0.095f
        private const val MAX_STEP_JUMP = 0.85f
        private val BRUSH_CELLS = intArrayOf(0, 1, 2, 3, 6, 7)
        private val ZERO_RGB = Rgb(0f, 0f, 0f)

        private val AURORA_PALETTE = arrayOf(
            Rgb(0.18f, 0.96f, 0.54f), // Vivid Aurora Emerald
            Rgb(0.10f, 0.76f, 0.86f), // Glacier Cyan
            Rgb(0.58f, 0.36f, 0.96f), // Celestial Violet
            Rgb(0.94f, 0.40f, 0.68f), // Aurora Rose
            Rgb(1.00f, 0.80f, 0.38f), // Warm Brass Lantern Gold
        )
        private val AUTUMN_PALETTE = arrayOf(
            Rgb(1.00f, 0.82f, 0.22f), // Sunlit Cadmium Gold
            Rgb(0.98f, 0.52f, 0.12f), // Fiery Tangerine
            Rgb(0.92f, 0.24f, 0.10f), // Vermilion Maple
            Rgb(0.96f, 0.88f, 0.50f), // Backlit Birch Honey
        )

        fun evalFadeAlpha(uRaw: Float): Float {
            val u = clamp01(uRaw)
            return when {
                u < 0.06f -> smoothstep(0f, 0.06f, u)
                u <= 0.58f -> 1f
                else -> {
                    val t = smoothstep(0.58f, 1.0f, u)
                    (1f - t) * (1f - t)
                }
            }
        }

        private fun samplePaletteLinear(scene: SceneId, arc: Float, slot: Int): Pair<Rgb, Rgb> {
            val pal = if (scene == SceneId.AURORA) AURORA_PALETTE else AUTUMN_PALETTE
            val hdr = if (scene == SceneId.AURORA) 1.26f else 1.16f
            val cycle = abs(arc * 0.85f) % pal.size
            val idx0 = cycle.toInt() % pal.size
            val idx1 = (idx0 + 1) % pal.size
            val idx2 = (idx0 + 2) % pal.size
            val frac = cycle - cycle.toInt()
            val s1 = pal[idx0].mix(pal[idx1], frac)
            val s2 = pal[idx1].mix(pal[idx2], frac * 0.7f + ((slot % 5) * 0.06f))
            val l1 = Rgb(
                OilColor.srgbToLinear(s1.r) * hdr,
                OilColor.srgbToLinear(s1.g) * hdr,
                OilColor.srgbToLinear(s1.b) * hdr,
            )
            val l2 = Rgb(
                OilColor.srgbToLinear(s2.r) * hdr,
                OilColor.srgbToLinear(s2.g) * hdr,
                OilColor.srgbToLinear(s2.b) * hdr,
            )
            return l1 to l2
        }
    }
}
