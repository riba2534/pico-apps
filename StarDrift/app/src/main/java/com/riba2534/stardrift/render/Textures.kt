package com.riba2534.stardrift.render

import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.random.Random

/** Neon palette (sRGB). Index order is shared by the solid swatches and the halo rows. */
object Palette {
    const val WHITE = 0
    const val CYAN = 1
    const val MAGENTA = 2
    const val ORANGE = 3
    const val BLUE = 4
    const val PURPLE = 5
    const val LIME = 6
    const val GOLD = 7
    const val RED = 8
    const val TEAL = 9
    const val PINK = 10
    const val WARM = 11
    const val DIM_CYAN = 12
    const val DIM_MAGENTA = 13
    const val BLACK = 14
    const val GREY = 15

    val colors = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFF00F0FF.toInt(), 0xFFFF2BD6.toInt(), 0xFFFF8A00.toInt(),
        0xFF2F6BFF.toInt(), 0xFF9B3BFF.toInt(), 0xFF7CFF3B.toInt(), 0xFFFFD23B.toInt(),
        0xFFFF2E4D.toInt(), 0xFF00FFB0.toInt(), 0xFFFF7AC8.toInt(), 0xFFFFE7C2.toInt(),
        0xFF007A88.toInt(), 0xFF801670.toInt(), 0xFF000000.toInt(), 0xFF808080.toInt(),
    )
}

/**
 * 512x512 effects atlas, laid out so that a vertically flipped V convention samples the same
 * colors (every used row is mirrored):
 * - left half: 16 solid swatches in rows 0-1 (8 columns, 32 px cells), mirrored into rows 15-14;
 * - right half: 8 halo slots in rows 0-7 (soft vertical profile), mirrored into rows 15-8.
 */
object FxAtlas {
    private const val SIZE = 512

    /** Palette indices that have a halo slot, in slot order. */
    private val haloSlots = intArrayOf(
        Palette.CYAN, Palette.MAGENTA, Palette.ORANGE, Palette.PURPLE,
        Palette.LIME, Palette.GOLD, Palette.PINK, Palette.WHITE,
    )

    fun solid(index: Int): Uv {
        val col = index % 8
        val row = index / 8
        return Uv.point((col * 32 + 16f) / SIZE, (row * 32 + 16f) / SIZE)
    }

    /** Halo ribbon UV: u fixed in the right half, v spans one slot row (profile across the ribbon). */
    fun halo(paletteIndex: Int): Uv {
        val slot = haloSlots.indexOf(paletteIndex).let { if (it < 0) 0 else it }
        val v0 = (slot * 32 + 1f) / SIZE
        val v1 = (slot * 32 + 31f) / SIZE
        return Uv(0.75f, v0, 0.75f, v1)
    }

    fun pool(index: Int): Uv {
        val x = index % 4 * 64f
        val y = 64f + index / 4 * 64f
        return Uv((x + 1f) / SIZE, (y + 1f) / SIZE, (x + 63f) / SIZE, (y + 63f) / SIZE)
    }

    fun bitmap(): Bitmap {
        val bmp = createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        Palette.colors.forEachIndexed { i, color ->
            val col = i % 8
            val row = i / 8
            p.shader = null
            p.color = color
            for (r in intArrayOf(row, 15 - row)) {
                c.drawRect(col * 32f, r * 32f, col * 32f + 32f, r * 32f + 32f, p)
            }
        }
        // Underbody glow. All borders are black (zero energy in additive blending).
        for (i in 0..11) {
            val x = i % 4 * 64f + 32f
            val cy = 96f + i / 4 * 64f
            val tint = Palette.colors[i]
            for (y in listOf(cy, SIZE - cy)) {
                p.shader = RadialGradient(x, y, 31f,
                    intArrayOf(tint, dim(tint, 0.74f), dim(tint, 0.26f), Color.BLACK),
                    floatArrayOf(0f, 0.15f, 0.42f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, 31f, p)
                // Ambient occlusion baked into the additive light pool. The 62 px UV rectangle
                // spans 3.30 x 4.40 m, so all four contact patches can share the existing draw.
                for (wheel in com.riba2534.stardrift.game.Kart.WHEELS) {
                    val cx = x + wheel.x * 31f / 1.65f
                    val cyWheel = y - wheel.z * 31f / 2.2f
                    p.shader = RadialGradient(cx, cyWheel, 10f,
                        intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                        floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
                    c.drawCircle(cx, cyWheel, 10f, p)
                }
            }
        }
        haloSlots.forEachIndexed { slot, paletteIndex ->
            val color = Palette.colors[paletteIndex]
            for (r in intArrayOf(slot, 15 - slot)) {
                val top = r * 32f
                p.shader = LinearGradient(
                    0f, top, 0f, top + 32f,
                    intArrayOf(Color.BLACK, dim(color, 0.25f), color, Color.WHITE, color, dim(color, 0.25f), Color.BLACK),
                    floatArrayOf(0f, 0.25f, 0.45f, 0.5f, 0.55f, 0.75f, 1f),
                    Shader.TileMode.CLAMP,
                )
                c.drawRect(SIZE / 2f, top, SIZE.toFloat(), top + 32f, p)
            }
        }
        p.shader = null
        return bmp
    }

    private fun dim(color: Int, f: Float) =
        Color.rgb((Color.red(color) * f).toInt(), (Color.green(color) * f).toInt(), (Color.blue(color) * f).toInt())
}

/** Kart paint atlas: 4 columns x 8 rows of 32 px cells (128x256); rows 4-7 mirror rows 3-0. */
object PaintAtlas {
    private const val W = 128
    private const val H = 256
    val colors = intArrayOf(
        0xFFE8203A.toInt(), 0xFFFFB000.toInt(), // player: crimson + amber
        0xFF1F8BFF.toInt(), 0xFF00E0FF.toInt(), // rival 1: azure + cyan
        0xFF22C960.toInt(), 0xFFE7FF3B.toInt(), // rival 2: emerald + citrus
        0xFF8E36F5.toInt(), 0xFFFF4FD8.toInt(), // rival 3: violet + pink
        0xFF15161C.toInt(), 0xFF252735.toInt(), 0xFFC9CED6.toInt(), 0xFF0A1A2E.toInt(),
        0xFFF2F2F2.toInt(), 0xFF101020.toInt(), 0xFF3A3D48.toInt(), 0xFFFFFFFF.toInt(),
    )
    const val CARBON = 8
    const val TYRE = 9
    const val CHROME = 10
    const val GLASS = 11
    const val WHITE = 12
    const val VISOR = 13
    const val GUNMETAL = 14

    fun main(kart: Int) = kart * 2
    fun accent(kart: Int) = kart * 2 + 1

    fun uv(index: Int): Uv = Uv.point(((index % 4) * 32 + 16f) / W, ((index / 4) * 32 + 16f) / H)

    fun lacquer(index: Int): Uv {
        val color = uv(index)
        return Uv(color.u0 - 11f / W, color.v0 - 11f / H, color.u1 + 11f / W, color.v1 + 11f / H)
    }

    /** Single-channel PBR properties in the same swatches as the albedo. */
    fun surface(roughness: Boolean): Bitmap {
        val bmp = createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint()
        for (i in colors.indices) {
            val value = when (i) {
                TYRE -> if (roughness) 238 else 0
                CHROME -> if (roughness) 42 else 249
                GUNMETAL -> if (roughness) 105 else 214
                GLASS, VISOR -> if (roughness) 30 else 10
                CARBON -> if (roughness) 166 else 30
                else -> if (roughness) 74 else 110
            }
            p.color = Color.rgb(value, value, value)
            val x = i % 4 * 32f
            for (y in intArrayOf(i / 4, 7 - i / 4)) canvas.drawRect(x, y * 32f, x + 32f, y * 32f + 32f, p)
        }
        return bmp
    }

    /** [brightness] < 1 produces a dimmed copy used as an emissive floor so karts never go black. */
    fun bitmap(brightness: Float = 1f): Bitmap {
        val bmp = createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        colors.forEachIndexed { i, color ->
            p.color = Color.rgb(
                (Color.red(color) * brightness).toInt(),
                (Color.green(color) * brightness).toInt(),
                (Color.blue(color) * brightness).toInt(),
            )
            val col = i % 4
            for (row in intArrayOf(i / 4, 7 - i / 4)) {
                // Leave a five-pixel gutter. A narrow cool reflection rolls across each panel.
                val y = if (row >= 4) row * 32f + 32f else row * 32f
                val span = if (row >= 4) -32f else 32f
                val base = p.color
                val glint = androidx.core.graphics.ColorUtils.blendARGB(base, Color.WHITE, 0.48f)
                val edge = androidx.core.graphics.ColorUtils.blendARGB(base, Color.BLACK, 0.44f)
                p.shader = if (brightness == 1f && i < 8) LinearGradient(col * 32f, y, col * 32f + 6f, y + span,
                    intArrayOf(edge, base, base, glint, base, edge),
                    floatArrayOf(0f, 0.22f, 0.58f, 0.68f, 0.75f, 1f), Shader.TileMode.CLAMP) else null
                c.drawRect(col * 32f, row * 32f, col * 32f + 32f, row * 32f + 32f, p)
            }
        }
        return bmp
    }
}

object Textures {
    /** Independent black border at every mip level, so small stars never sample adjacent swatches. */
    fun star(): Bitmap {
        val bmp = createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        c.drawCircle(32f, 32f, 27f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(32f, 32f, 27f, intArrayOf(Color.WHITE, 0xffdeeaff.toInt(),
                0xff647caf.toInt(), Color.BLACK), floatArrayOf(0f, 0.17f, 0.42f, 1f), Shader.TileMode.CLAMP)
        })
        return bmp
    }

    /** Road tile: u across the road, v along it. Returns (base color, emissive). */
    fun road(): Pair<Bitmap, Bitmap> {
        val w = 1024
        val h = 1024
        val base = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val emis = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cb = Canvas(base)
        val ce = Canvas(emis)
        // A low-contrast, seamless weave with fine aggregate and two worn longitudinal lines.
        val rnd = Random(4)
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val grain = rnd.nextInt(10) + if (((x + y) / 5 + (x - y + 1024) / 5) % 2 == 0) 3 else 0
            val worn = if (x in 221..267 || x in 757..803) 5 else 0
            val baseTone = 21 + grain - worn
            pixels[y * w + x] = Color.rgb(baseTone, baseTone + 4, baseTone + 21)
        }
        base.setPixels(pixels, 0, w, 0, 0, w, h)
        ce.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (y in 0 until h step 128) {
            p.color = 0xFF101426.toInt()
            cb.drawRect(0f, y.toFloat(), w.toFloat(), y + 3f, p)
            for (x in 128 until w step 128) {
                p.color = 0xFF3F4462.toInt()
                cb.drawCircle(x.toFloat(), y + 11f, 3f, p)
            }
        }
        // side band (used by sides/underside)
        p.color = 0xFF07070C.toInt()
        cb.drawRect(0f, 0f, 3f, h.toFloat(), p)
        // edge lines and center dashes, drawn into both maps
        fun line(canvas: Canvas, x0: Float, x1: Float, color: Int, y0: Float = 0f, y1: Float = h.toFloat()) {
            p.color = color
            canvas.drawRect(x0, y0, x1, y1, p)
        }
        for (canvas in listOf(cb, ce)) {
            line(canvas, 36f, 51f, Palette.colors[Palette.CYAN])
            line(canvas, w - 51f, w - 36f, Palette.colors[Palette.MAGENTA])
            line(canvas, w / 2f - 6f, w / 2f + 6f, 0xFFDDE6FF.toInt(), 0f, h * 0.45f)
            // grid accent stripes across the road
            line(canvas, 58f, 63f, 0xFF3A2BFF.toInt())
            line(canvas, w - 63f, w - 58f, 0xFF3A2BFF.toInt())
        }
        p.color = 0x4000F0FF
        ce.drawRect(51f, 0f, 93f, h.toFloat(), p)
        p.color = 0x40FF2BD6
        ce.drawRect(w - 93f, 0f, w - 51f, h.toFloat(), p)
        return base to emis
    }

    /**
     * Equirectangular deep-space sky, vertically symmetric (so the V convention cannot flip it):
     * dark poles, a glowing nebula band around the horizon, stars everywhere.
     */
    fun sky(): Bitmap {
        val w = 2048
        val h = 1024
        val bmp = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF060A22.toInt(), 0xFF0E1646.toInt(), 0xFF3A1468.toInt(), 0xFF5A1C80.toInt(), 0xFF3A1468.toInt(), 0xFF0E1646.toInt(), 0xFF060A22.toInt()),
            floatArrayOf(0f, 0.28f, 0.44f, 0.5f, 0.56f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        val rnd = Random(2024)
        // nebula clouds, mirrored above and below the horizon
        val nebula = intArrayOf(0x30FF2BD6, 0x2800F0FF, 0x309B3BFF, 0x202F6BFF, 0x26FF8A00)
        repeat(70) {
            val x = rnd.nextFloat() * w
            val off = h * (rnd.nextFloat() * 0.16f)
            val y = if (it % 2 == 0) h / 2f - off else h / 2f + off
            val r = 60f + rnd.nextFloat() * 220f
            val col = nebula[rnd.nextInt(nebula.size)]
            p.shader = RadialGradient(x, y, r, col, 0x00000000, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, p)
            if (x < r) c.drawCircle(x + w, y, r, p)
            if (x > w - r) c.drawCircle(x - w, y, r, p)
        }
        p.shader = null
        // galactic band hugging the horizon
        p.maskFilter = BlurMaskFilter(40f, BlurMaskFilter.Blur.NORMAL)
        p.color = 0x22C8B8FF
        for (i in 0 until 40) {
            val x = i * w / 40f
            val wave = kotlin.math.sin(i / 40f * 6.283f) * h * 0.05f
            c.drawCircle(x, h / 2f - wave, 70f, p)
            c.drawCircle(x, h / 2f + wave, 70f, p)
        }
        p.maskFilter = null
        // stars over the whole sphere (denser near the band)
        repeat(6000) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val bright = rnd.nextFloat()
            val a = (90 + bright * 165).toInt()
            val tint = when (rnd.nextInt(6)) {
                0 -> Color.argb(a, 170, 210, 255)
                1 -> Color.argb(a, 255, 220, 190)
                else -> Color.argb(a, 255, 255, 255)
            }
            p.color = tint
            val r = if (bright > 0.985f) 2.6f else if (bright > 0.9f) 1.5f else 0.9f
            c.drawCircle(x, y, r, p)
            if (bright > 0.985f) {
                p.shader = RadialGradient(x, y, 14f, Color.argb(120, 200, 220, 255), 0, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, 14f, p)
                p.shader = null
            }
        }
        return bmp
    }

    /** Banded gas giant. */
    fun planet(): Bitmap {
        val w = 512
        val h = 256
        val bmp = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        val rnd = Random(77)
        val bands = intArrayOf(0xFF3B1466.toInt(), 0xFF6A2A8C.toInt(), 0xFFC2477A.toInt(), 0xFFF08A5D.toInt(), 0xFF8F3A86.toInt(), 0xFF2C1050.toInt())
        var y = 0f
        while (y < h) {
            val bh = 6f + rnd.nextFloat() * 22f
            p.color = bands[rnd.nextInt(bands.size)]
            c.drawRect(0f, y, w.toFloat(), y + bh, p)
            y += bh
        }
        p.maskFilter = BlurMaskFilter(6f, BlurMaskFilter.Blur.NORMAL)
        repeat(60) {
            p.color = (bands[rnd.nextInt(bands.size)] and 0x00FFFFFF) or 0x80000000.toInt()
            val yy = rnd.nextFloat() * h
            c.drawOval(rnd.nextFloat() * w, yy, rnd.nextFloat() * w + 80f, yy + 8f, p)
        }
        // storm spot
        p.color = 0xCCFFC09A.toInt()
        c.drawOval(300f, 150f, 360f, 175f, p)
        p.maskFilter = null
        return bmp
    }

    /** Planet ring profile (u = radial). */
    fun ring(): Bitmap {
        val w = 256
        val bmp = createBitmap(w, 4, Bitmap.Config.ARGB_8888)
        val rnd = Random(9)
        for (x in 0 until w) {
            val t = x / (w - 1f)
            val edge = (minOf(t, 1 - t) * 8f).coerceAtMost(1f)
            val band = 0.4f + 0.6f * rnd.nextFloat()
            val gap = if (t in 0.55f..0.6f) 0.1f else 1f
            val a = edge * band * gap
            val col = Color.rgb((230 * a).toInt(), (170 * a).toInt(), (255 * a).toInt())
            for (y in 0 until 4) bmp[x, y] = col
        }
        return bmp
    }
}
