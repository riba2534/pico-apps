package com.riba2534.crimsonloong.core

import kotlin.math.*

/** Remap authored linear greys, retaining the scale rims and the cliff's erosion channels. */
object SurfaceDetail {
    fun roughness(pixels: IntArray, cliff: Boolean) {
        val lut = IntArray(256) { v ->
            val r = when {
                cliff -> 169f + 69f * sm(155f, 229f, v.toFloat())
                v == 0 -> 0f
                else -> 44f + 108f * sm(48f, 117f, v.toFloat())
            }.roundToInt()
            0xff000000.toInt() or (r * 0x010101)
        }
        for (i in pixels.indices) pixels[i] = lut[pixels[i] and 255]
    }

    /** Equirectangular +Z iris. Fine rays, limbal ring and a dark, slightly scalloped collarette. */
    fun iris(pixels: IntArray, w: Int, h: Int) {
        for (y in h / 4 until 3 * h / 4) {
            val theta = ((y + 0.5f) / h - 0.5f) * PI.toFloat()
            val dy = sin(theta)
            for (x in w * 3 / 8 until w * 5 / 8) {
                val dx = cos(theta) * sin(((x + 0.5f) / w - 0.5f) * TAU)
                val r = hypot(dx, dy) / 0.66f
                if (r > 1.06f) continue
                val a = atan2(dy, dx)
                val rays = sin(109 * a + 3 * sin(9 * a + r * 4)) * sin(47 * a - 2 * r)
                val ring = abs(r - 0.46f - 0.03f * sin(13 * a))
                val k = (0.86f + rays * 0.26f - 0.23f * (1f - sm(0f, 0.055f, ring))) *
                    (1f - 0.46f * sm(0.77f, 0.98f, r) * (1f - sm(0.98f, 1.06f, r)))
                val c = pixels[y * w + x]
                fun channel(shift: Int) = (((c ushr shift) and 255) * k).toInt().coerceIn(0, 255) shl shift
                pixels[y * w + x] = (c and 0xff000000.toInt()) or channel(16) or channel(8) or channel(0)
            }
        }
    }
}
