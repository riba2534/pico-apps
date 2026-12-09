package com.riba2534.iphoneduo.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.riba2534.iphoneduo.model.Display
import kotlin.math.*

private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

/** Smooth analytic dune fields, with a zero-mean ordered dither before 8-bit quantization. */
internal fun wallpaper(inner: Boolean): Bitmap {
    val width = if (inner) 2048 else 1440
    val height = if (inner) 1440 else 2048
    val horizon = FloatArray(width) { x ->
        val u = x.toFloat() / width
        .62f + .11f * sin(u * 4.7f + .36f) + .071f * cos(u * 9.0f)
    }
    val second = FloatArray(width) { x ->
        val u = x.toFloat() / width
        .78f + .13f * sin(u * 5.7f - .43f) - .053f * cos(u * 9f + 2.8f)
    }
    val skyline = FloatArray(width) { x ->
        val du = (x.toFloat() / width - .71f) * 2.9f
        exp(-du * du)
    }
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val v = y.toFloat() / height
        for (x in 0 until width) {
            val u = x.toFloat() / width
            val depth = (v - horizon[x]).coerceAtLeast(0f)
            val foreground = (v - second[x]).coerceAtLeast(0f)
            val edge = smooth((v - horizon[x]) * 160f + .5f)
            val nearEdge = smooth((v - second[x]) * 160f + .5f)
            val ambient = .27f + v * .55f + skyline[x] * .22f
            val ridge = 1f / (1f + depth * depth * 39f)
            val core = 1f / (1f + foreground * foreground * 113f)
            val dither = (bayer[(x and 3) + 4 * (y and 3)] - 7.5f) * .115f
            val cool = edge * ridge * (1f - u)
            val warm = edge * ridge * u
            val near = nearEdge * core
            pixels[y * width + x] = Color.rgb(
                byte(ambient * 27 + warm * 112 + cool * 47 + near * (19 - 56 * u) + dither),
                byte(ambient * 43 + warm * 49 + cool * 56 + near * 11 + dither),
                byte(ambient * 78 + warm * 40 + cool * 86 - near * 16 + dither),
            )
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private fun byte(value: Float) = (value + .5f).toInt().coerceIn(0, 255)
private fun smooth(value: Float) = value.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

internal fun screenArt(background: Bitmap, display: Display, inner: Boolean): Bitmap {
    if (display == Display.PHOTO) return background
    val image = background.copy(Bitmap.Config.ARGB_8888, true)
    val c = Canvas(image)
    val h = 1000f * image.height / image.width
    c.scale(image.width / 1000f, image.height / h)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun text(value: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, face: String = "sans-serif-medium") {
        p.typeface = Typeface.create(face, Typeface.NORMAL)
        p.textSize = size
        p.color = color
        c.drawText(value, x, y, p)
    }
    fun pill(left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        p.color = color
        c.drawRoundRect(left, top, right, bottom, radius, radius, p)
    }
    val secondary = Color.rgb(208, 222, 240)
    val glass = Color.argb(166, 9, 20, 36)
    val heading = if (inner) 60f else 66f
    text("09:41", heading, 43f, 26f, secondary)
    text("5G", 811f, 43f, 23f, secondary)
    for (index in 0..3) {
        val x = 859f + index * 8
        pill(x, 44f - (index + 1) * 4f, x + 4f, 44f, 2f, secondary)
    }
    pill(903f, 25f, 951f, 44f, 6f, secondary)
    pill(906f, 28f, 948f, 41f, 3f, Color.rgb(22, 34, 58))
    pill(909f, 31f, 938f, 38f, 2f, secondary)
    pill(953f, 31f, 956f, 38f, 2f, secondary)
    when (display) {
        Display.LOCK -> {
            text("SATURDAY   /   09 MAY", heading + 1f, h * .213f, 29f, secondary)
            text("09:41", heading - 9f, h * .405f, if (inner) 152f else 193f, Color.WHITE, "sans-serif-light")
            val bottom = h * .89f
            pill(heading, bottom - 50f, heading + 274f, bottom + 20f, 15f, glass)
            p.color = Color.rgb(133, 204, 221)
            c.drawCircle(heading + 27f, bottom - 15f, 5f, p)
            text("DESERT AFTER DARK", heading + 45f, bottom - 6f, 19f, secondary)
        }
        Display.HOME -> {
            val top = h * .124f
            pill(heading, top, 1000f - heading, top + h * .236f, 31f, glass)
            text("MADRID    /    SAT 09", heading + 34f, top + h * .072f, 26f, secondary)
            text("24°", heading + 29f, top + h * .18f, if (inner) 67f else 93f, Color.WHITE, "sans-serif-light")
            text("晴间多云", heading + 206f, top + h * .173f, 28f)
            val shape = Path().apply {
                moveTo(684f, top + h * .169f)
                lineTo(734f, top + h * .139f)
                lineTo(784f, top + h * .155f)
                lineTo(834f, top + h * .095f)
                lineTo(885f, top + h * .125f)
            }
            p.color = Color.rgb(153, 221, 229)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 4f
            c.drawPath(shape, p)
            p.style = Paint.Style.FILL
            val tiles = listOf("相册", "笔记", "地图", "音乐", "日历", "设置", "相机", "天气")
            val colors = intArrayOf(0xffb97795.toInt(), 0xffc59859.toInt(), 0xff518c83.toInt(), 0xff7888c2.toInt(),
                0xff4f809e.toInt(), 0xff727e9d.toInt(), 0xff74687a.toInt(), 0xff4d9cbb.toInt())
            val count = 4
            val cell = (1000f - 2f * heading) / count
            val iconSize = if (inner) 71f else 103f
            tiles.forEachIndexed { index, label ->
                val x = heading + cell * (index % count + .5f)
                val y = h * (.474f + .194f * (index / count))
                val half = iconSize / 2
                pill(x - half, y, x + half, y + iconSize, iconSize * .25f, colors[index])
                glyph(c, p, x, y + half, iconSize, index)
                p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                p.textSize = 29f
                val w = p.measureText(label)
                text(label, x - w / 2, y + iconSize + 32f, 29f)
            }
            pill(heading + 16f, h * .866f, 984f - heading, h * .942f, 19f, glass)
            for (index in 0..3) {
                glyph(c, p, 288f + index * 142f, h * .905f, 43f, index)
            }
        }
        Display.PHOTO, Display.OFF -> Unit
    }
    pill(398f, h * .973f, 602f, h * .98f, 5f, Color.argb(222, 236, 242, 250))
    return image
}

private fun glyph(c: Canvas, p: Paint, x: Float, y: Float, size: Float, id: Int) {
    val span = size * .23f
    p.color = Color.argb(239, 255, 255, 255)
    p.style = Paint.Style.STROKE
    p.strokeWidth = size * .057f
    p.strokeCap = Paint.Cap.ROUND
    when (id) {
        0, 6 -> {
            c.drawRoundRect(x - span, y - span, x + span, y + span, 8f, 8f, p)
            c.drawCircle(x + span * .22f, y - span * .14f, span * .37f, p)
        }
        1, 4 -> {
            c.drawRoundRect(x - span, y - span, x + span, y + span, 8f, 8f, p)
            for (line in -1..1) c.drawLine(x - span * .57f, y + line * span * .5f, x + span * .48f, y + line * span * .5f, p)
        }
        2, 3 -> {
            val path = Path().apply {
                moveTo(x - span, y + span)
                lineTo(x + span, y - span)
                lineTo(x + span * .35f, y + span)
                lineTo(x - span * .04f, y + span * .19f)
                close()
            }
            c.drawPath(path, p)
        }
        else -> {
            c.drawCircle(x, y, span * .84f, p)
            c.drawCircle(x, y, span * .40f, p)
        }
    }
    p.style = Paint.Style.FILL
}
