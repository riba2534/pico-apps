// Includes adaptations of Oil paint by @blendi, Copyright (c) 2026 Patch (MIT).
// See assets/THIRD_PARTY_NOTICES.txt and assets/licenses/Patch-MIT.txt.
package com.riba2534.oilpaint3d.render

import com.riba2534.oilpaint3d.oil.*
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object GroundPaint {
    /** Multi-core 1024x1024 Aurora snow/rock underpainting with moon shadows, lantern pool & cabin wedges (~95ms). */
    fun auroraTerrainUnderpainting(terrain: AuroraTerrain, size: Int = 1024): IntArray {
        val pixels = IntArray(size * size)
        val noise = NoiseTable.shared
        val moon = Atmosphere.AURORA.sunDir
        val lampPos = Vec3(terrain.spawn.x + 0.55f, terrain.spawn.y + 1.05f, terrain.spawn.z - 0.2f)
        val eyeRef = Vec3(terrain.spawn.x, terrain.spawn.y + 2.2f, terrain.spawn.z + 5.2f)
        val focusY = terrain.spawn.y
        val ext = terrain.extent
        for (iy in 0 until size) {
            val z = -ext + (iy + 0.5f) / size * 2f * ext
            val rowOff = iy * size
            for (ix in 0 until size) {
                val x = -ext + (ix + 0.5f) / size * 2f * ext
                val y = terrain.heightAt(x, z)
                if (y < -2f) {
                    pixels[rowOff + ix] = OilColor.varnish(Rgb(0.012f, 0.055f, 0.085f)).toArgb()
                    continue
                }
                val nrm = terrain.normalAt(x, z)
                val rock = terrain.rockAt(x, z)
                val nR = noise.r(x / 3.1f, z / 3.1f)
                val nB = noise.b(x / 3.1f, z / 3.1f)
                val nA = noise.a(x / 3.1f, z / 3.1f)
                val wide = noise.b(x / 37f, z / 37f)

                val moonLit = terrain.woodSunAt(x, y, z) * clamp01(nrm.dot(moon) * 1.4f + 0.06f)
                val aurPatch = noise.r(x / 900f, z / 900f)
                val aur = clamp(1.1f * smoothstep(0.2f, 0.75f, aurPatch) * max(nrm.y, 0f), 0f, 0.85f)

                val snow = OilColor.snowPaint(moonLit, wide, aur, wide) * 0.90f
                // Keep rocky mountain faces & the towering cliff behind the cabin deep velvety midnight-indigo!
                val rockCol = OilColor.rockPaint(moonLit, nB, wide) * 0.36f
                val steepRock = smoothstep(0.86f, 0.68f, nrm.y)
                val behindCabin = smoothstep(terrain.cabin.z - 2f, terrain.cabin.z - 12f, z) * smoothstep(220f, 232f, y)
                val isRock = clamp01(max(max(if (rock + (nA - 0.5f) * 0.3f >= 0.48f) 1f else 0f, steepRock * 0.90f), behindCabin))
                var c = snow.mix(rockCol, isRock)
                val own = Rgb(0.88f, 0.88f, 0.88f).mix(Rgb(0.38f, 0.38f, 0.40f), isRock)
                val world = Vec3(x, y, z)
                c = OilColor.lampOn(c, own, world, nrm, lampPos, 1.15f, terrain.warmOpenings)
                // Pick nearer reference (spawn or cabin) so cabin plateau & cliff never bleach into distance haze
                val dSpawn = (world - eyeRef).lengthSq()
                val cabinEye = Vec3(terrain.cabin.x, terrain.cabin.y + 2f, terrain.cabin.z + 10f)
                val ref = if ((world - cabinEye).lengthSq() < dSpawn) cabinEye else eyeRef
                c = OilColor.hazed(c, world, ref, focusY, Atmosphere.AURORA)
                val wv = linenWeave(ix.toFloat(), iy.toFloat())
                c = OilColor.varnish(c * (0.94f + 0.12f * nR + wv * 0.025f))
                pixels[rowOff + ix] = c.toArgb()
            }
        }
        return pixels
    }

    /** Multi-core 1024x1024 Autumn dappled sunbeam & plum-shadow underpainting (~85ms). */
    fun autumnTerrainUnderpainting(terrain: AutumnTerrain, size: Int = 1024): IntArray {
        val pixels = IntArray(size * size)
        val noise = NoiseTable.shared
        val ext = terrain.extent
        for (iy in 0 until size) {
            val z = -ext + (iy + 0.5f) / size * 2f * ext
            val rowOff = iy * size
            for (ix in 0 until size) {
                val x = -ext + (ix + 0.5f) / size * 2f * ext
                val land = terrain.landAt(x, z)
                val nR = noise.r(x / 2.3f, z / 2.3f)
                val nG = noise.g(x / 2.3f, z / 2.3f)
                val sqX = floor(x / 0.35f + (nR - 0.5f) * 1.8f) * 0.35f
                val sqZ = floor(z / 0.35f + (nG - 0.5f) * 1.8f) * 0.35f
                val lit = terrain.woodSunAt(sqX, terrain.heightAt(sqX, sqZ) + 0.2f, sqZ)

                // Deep velvety plum-burgundy shadows contrasting dramatically with blazing sunlit amber!
                var c = Rgb(0.22f, 0.11f, 0.14f).mix(Rgb(0.88f, 0.58f, 0.14f), lit)
                val wayCol = Rgb(0.18f, 0.14f, 0.19f).mix(Rgb(0.72f, 0.54f, 0.32f), lit)
                c = c.mix(wayCol, land.x)
                val clearCol = Rgb(0.22f, 0.17f, 0.16f).mix(Rgb(0.92f, 0.72f, 0.22f), lit)
                c = c.mix(clearCol, land.y * 0.65f)
                // Golden-amber reflective streambed & lush emerald mossy banks along the meandering brook!
                val dStream = terrain.streamDistAt(x, z)
                if (dStream < AutumnTerrain.STREAM_HALF_W + 2.4f) {
                    val bankMask = smoothstep(AutumnTerrain.STREAM_HALF_W + 2.4f, AutumnTerrain.STREAM_HALF_W + 0.1f, dStream)
                    val mossCol = Rgb(0.10f, 0.24f, 0.12f).mix(Rgb(0.32f, 0.54f, 0.18f), lit)
                    c = c.mix(mossCol, bankMask * 0.62f)
                    val waterMask = smoothstep(AutumnTerrain.STREAM_HALF_W + 0.35f, AutumnTerrain.STREAM_HALF_W - 0.55f, dStream)
                    val bedCol = Rgb(0.08f, 0.18f, 0.24f).mix(Rgb(0.56f, 0.42f, 0.18f), lit * 0.85f)
                    c = c.mix(bedCol, waterMask * 0.90f)
                }
                val macro = 0.80f + 0.30f * noise.r(x / 9f, z / 9f)
                val wv = linenWeave(ix.toFloat(), iy.toFloat())
                c = OilColor.varnish(c * (macro + wv * 0.028f))
                pixels[rowOff + ix] = c.toArgb()
            }
        }
        return pixels
    }

    private fun linenWeave(x: Float, y: Float): Float {
        val qx = x / 2.6f
        val qy = y / 2.6f
        return sin(qx * PI.toFloat()) * sin(qy * PI.toFloat() + floor(qx) * PI.toFloat())
    }
}
