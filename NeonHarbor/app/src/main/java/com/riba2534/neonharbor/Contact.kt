package com.riba2534.neonharbor

import kotlin.math.*

/** Piecewise linear radii of finger.nh and key0..3.nh in metres.
 * Inscribed radii keep the test inside the actual 12/24/20-sided facets.
 * The sum is linear between profile knots, so testing interval ends suffices. */
internal object Cap {
    private val fingerH = floatArrayOf(-.027f,-.014f,.008f,.021f,.027f)
    private val fingerR = floatArrayOf(.001f,.023f,.026f,.015f,.001f)
    private val buttonH = floatArrayOf(1.128f,1.153f,1.191f,1.214f,1.215f,1.21f,1.222f)
    private val buttonR = floatArrayOf(.089f,.144f,.139f,.094f,.001f,.078f,.078f)
    private const val FINGER = .9659258f
    private const val SHELL = .9914448f
    private const val LAMP = .9876883f

    private fun radius(i: Int, height: Float, h: FloatArray, r: FloatArray) =
        r[i] + (height - h[i]) * (r[i+1] - r[i]) / (h[i+1] - h[i])

    private fun fingertip(offset: Float): Float {
        for (i in 0..3) {
            if (offset >= fingerH[i] && offset <= fingerH[i+1])
                return FINGER * radius(i, offset, fingerH, fingerR)
        }
        return -1f
    }

    fun rim(x: Float, y: Float, z: Float): Boolean {
        if (abs(x + 1.27f) > .165f) return false
        // At 118 mm above the tray, the bowl is solid between radii 126 and 136 mm.
        val reach = fingertip(1.154f - y)
        if (reach < 0f) return false
        val dz = min(abs(z - 3.16f), min(abs(z - 4.67f), abs(z - 1.72f)))
        val r = hypot(x + 1.27f, dz)
        return r + reach >= .127f && r - reach <= .135f
    }

    fun dial(x: Float, y: Float, z: Float): Boolean {
        // The moving knob is a 29 mm long 18-sided cylinder along +X. At each
        // finger ring, test the closest point of its horizontal cylinder slice.
        val dx = max(0f, abs(x + 2.4345f) - .0145f)
        if (dx > .026f || abs(y - 1.193f) > .083f || abs(z + 5.994f) > .083f) return false
        for (i in fingerH.indices) {
            val dy = y + fingerH[i] - 1.193f
            val width2 = .0551f * .0551f - dy * dy
            if (width2 < 0f) continue
            val dz = max(0f, abs(z + 5.994f) - sqrt(width2))
            if (hypot(dx,dz) <= fingerR[i] * FINGER) return true
        }
        return false
    }

    fun contact(distance: Float, height: Float): Boolean {
        if (distance > .17f || height !in 1.101f..1.249f) return false
        for (j in 0..5) {
            if (j == 4) continue // the lit insert overlaps the red shell
            for (k in 0..3) {
                val low = max(height + fingerH[k], buttonH[j])
                val high = min(height + fingerH[k+1], buttonH[j+1])
                if (low > high) continue
                for (end in 0..1) {
                    val y = if (end == 0) low else high
                    val f = radius(k, y-height, fingerH, fingerR) * FINGER
                    val r = radius(j, y, buttonH, buttonR) * if (j == 5) LAMP else SHELL
                    if (distance <= f + r) return true
                }
            }
        }
        return false
    }
}

/** One per hand. Sample short fast movements, never bridge a teleport or tracking loss.
 * Hold the latch through the return spring, re-arming outside the full travel envelope. */
internal class TouchProbe {
    private var active = -1
    private var lastX = Float.NaN
    private var lastY = 0f
    private var lastZ = 0f
    fun interrupt() { lastX = Float.NaN }

    private fun held(game: Shift, x: Float, y: Float, z: Float): Boolean {
        if (active < 0) return false
        val b = bells[active]
        val h = y - if (b.upper) 3.4f else 0f
        return b.upper == game.walk.upper && h in 1.019f..1.257f && hypot(x-b.x,z-b.z) <= .178f
    }

    fun settle(game: Shift, x: Float, y: Float, z: Float) {
        lastX = x
        lastY = y
        lastZ = z
        if (!held(game,x,y,z)) active = game.touch(x,y,z)
    }

    fun enter(game: Shift, x: Float, y: Float, z: Float): Int {
        val dx = x-lastX
        val dy = y-lastY
        val dz = z-lastZ
        lastX = x
        lastY = y
        lastZ = z
        if (active >= 0) {
            if (!held(game,x,y,z)) active = -1
            return -1
        }
        val i = game.closest()
        if (i < 0 || game.paused) return -1
        val b = bells[i]
        if (abs(x-b.x) > .38f || abs(z-b.z) > .38f) return -1
        val segment = sqrt(dx*dx+dy*dy+dz*dz)
        val count = if (segment in .006f.. .192f) ceil(segment/.006f).toInt() else 1
        for (k in 0 until count) {
            val hit = if (k == 0) game.touch(x,y,z) else {
                val t = k.toFloat()/count
                game.touch(x-dx*t, y-dy*t, z-dz*t)
            }
            if (hit == i) {
                active = i
                return i
            }
        }
        return -1
    }
}
