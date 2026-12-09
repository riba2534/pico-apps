package com.riba2534.crimsonloong.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure-Kotlin ARGB8888 texture buffer (zero Android dependencies -> 100% JVM testable & previewable). */
class ProceduralTextureData(
    val name: String,
    val width: Int,
    val height: Int,
    val straightAlpha: Boolean,
    val pixels: IntArray,
)

/**
 * High-artistry procedural VFX & landscape texture synthesizer for CrimsonLoong (PICO Space Pro).
 *
 * Conventions verified against Spatial SDK 6.3.4 / Filament:
 * - Row y=0 is top of image (v=1); row y=height-1 is bottom (v=0).
 * - Additive textures encode RGB pre-attenuated smoothly to (0,0,0) well inside quad borders (A=255),
 *   so BlendingMode.ADD never exposes rectangular card edges.
 * - Straight-alpha textures preserve clean un-darkened RGB in low-alpha borders (paired with
 *   Bitmap.isPremultiplied = false at upload) so BlendingMode.TRANSPARENT / MASKED never shows black halos.
 */
object ProceduralWonderTextures {

    fun generateAll(): Map<String, ProceduralTextureData> = linkedMapOf(
        "supernova_core" to generateSupernovaCore(),
        "supernova_starburst" to generateSupernovaStarburst(),
        "plasma_vortex" to generatePlasmaVortex(),
        "flame_scroll" to generateFlameScroll(),
        "flame_plume" to generateFlamePlume(),
        "frost_scroll" to generateFrostScroll(),
        "frost_plume" to generateFrostPlume(),
        "throat_furnace_red" to generateThroatFurnace(isRed = true),
        "throat_furnace_white" to generateThroatFurnace(isRed = false),
        "ink_mist" to generateInkMist(),
        "lantern_halo" to generateLanternHalo(),
        "water_ripple_ring" to generateWaterRippleRing(),
        "waterfall_flow" to generateWaterfallFlow(),
        "emerald_lake_albedo" to generateEmeraldLakeAlbedo(),
        "rock_moss_blended" to generateRockMossBlended(),
        "cliff_vine" to generateCliffVine(),
        "rain_streak" to generateRainStreak(),
    )

    // ---- 1) Beam Clash Supernova Core Glow (256x256, ADD) ----
    fun generateSupernovaCore(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                val r = sqrt(nx * nx + ny * ny)
                val edge = 1f - sm(0.76f, 0.97f, r)
                if (edge <= 0.0001f) {
                    px[y * size + x] = packAdditive(0f, 0f, 0f)
                    continue
                }
                val ang = atan2(ny, nx)
                val coronaNoise = 0.82f + 0.34f * periodicPolarNoise(ang, r * 3.2f, 8, 17)
                val core = exp(-r * r * 14.0f)
                val midGlow = exp(-r * 3.3f) * coronaNoise
                val outerHalo = (1f - sm(0.08f, 0.95f, r)).pow(2.4f) * (0.72f + 0.28f * coronaNoise)
                // Warm-white blinding core -> solar gold -> fiery amber outer corona
                val red = (core * 1.15f + midGlow * 0.98f + outerHalo * 0.52f) * edge
                val grn = (core * 1.12f + midGlow * 0.72f + outerHalo * 0.24f) * edge
                val blu = (core * 1.08f + midGlow * 0.36f + outerHalo * 0.14f) * edge
                px[y * size + x] = packAdditive(red, grn, blu)
            }
        }
        return ProceduralTextureData("supernova_core", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 2) Anamorphic 8-Point Cinema Starburst Flare (256x256, ADD) ----
    fun generateSupernovaStarburst(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                val r = sqrt(nx * nx + ny * ny)
                val edge = 1f - sm(0.74f, 0.96f, r)
                if (edge <= 0.0001f) {
                    px[y * size + x] = packAdditive(0f, 0f, 0f)
                    continue
                }
                val ang = atan2(ny, nx)
                // Primary crisp 4-way cross + secondary 4-way diagonal rays + fine 16-ray plasma needles
                val ray4 = abs(cos(ang * 2f)).pow(18f) * exp(-r * 1.95f)
                val rayDiag = abs(sin(ang * 2f)).pow(24f) * exp(-r * 2.65f) * 0.78f
                val needles = (0.5f + 0.5f * cos(ang * 16f + periodicPolarNoise(ang, r * 2f, 6, 31) * 1.4f)).pow(6f) *
                    exp(-r * 3.8f) * 0.48f
                val anamorphicX = exp(-abs(ny) * 18f) * exp(-abs(nx) * 1.6f) * 0.65f
                val core = exp(-r * r * 22f)
                val energy = (core * 1.15f + ray4 * 0.95f + rayDiag + needles + anamorphicX) * edge
                val red = energy * (0.94f + 0.08f * core)
                val grn = energy * (0.86f + 0.14f * core)
                val blu = energy * (0.76f + 0.24f * core)
                px[y * size + x] = packAdditive(red, grn, blu)
            }
        }
        return ProceduralTextureData("supernova_starburst", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 3) Fire-Meets-Frost Swirling Plasma Vortex Ring (256x256, ADD) ----
    fun generatePlasmaVortex(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                val r = sqrt(nx * nx + ny * ny)
                val edge = 1f - sm(0.75f, 0.96f, r)
                if (edge <= 0.0001f) {
                    px[y * size + x] = packAdditive(0f, 0f, 0f)
                    continue
                }
                val ang = atan2(ny, nx)
                val ringEnv = sm(0.10f, 0.34f, r) * (1f - sm(0.56f, 0.94f, r))
                val spiralPhaseA = ang * 3f + r * 11.5f
                val spiralPhaseB = ang * 5f - r * 8.0f + 1.1f
                val turb = periodicPolarNoise(ang + r * 2.8f, r * 4.5f, 6, 53)
                val armFire = (0.5f + 0.5f * sin(spiralPhaseA + turb * 2.2f)).pow(3.2f)
                val armFrost = (0.5f + 0.5f * sin(spiralPhaseA + PI.toFloat() + turb * 2.0f)).pow(3.2f)
                val arcFilaments = (0.5f + 0.5f * cos(spiralPhaseB + turb * 3.1f)).pow(6f) * 0.72f
                val shockRim = exp(-((r - 0.50f) * (r - 0.50f)) / 0.012f) * (0.55f + 0.45f * turb)
                val core = exp(-r * r * 12f) * 0.55f

                val red = (ringEnv * (armFire * 1.15f + armFrost * 0.22f + arcFilaments * 0.85f) + shockRim * 0.78f + core) * edge
                val grn = (ringEnv * (armFire * 0.52f + armFrost * 0.86f + arcFilaments * 0.92f) + shockRim * 0.82f + core * 0.96f) * edge
                val blu = (ringEnv * (armFire * 0.14f + armFrost * 1.25f + arcFilaments * 1.05f) + shockRim * 0.98f + core * 0.92f) * edge
                px[y * size + x] = packAdditive(red, grn, blu)
            }
        }
        return ProceduralTextureData("plasma_vortex", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 4) Seamlessly Periodic Scrolling Flame Plasma (256x512, ADD) ----
    fun generateFlameScroll(width: Int = 256, height: Int = 512): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                // Domain-warped periodic vertical flame tongues (100% seamless in U and V!)
                val wx = periodicFbm2D(u, v, 4, 3, 3, 101) - 0.5f
                val wy = periodicFbm2D(u + 0.37f, v + 0.19f, 4, 3, 3, 107) - 0.5f
                val n1 = periodicFbm2D(u + wx * 0.18f, v + wy * 0.24f, 6, 4, 4, 113)
                val n2 = periodicFbm2D(u * 2f - wx * 0.14f, v * 2f + wy * 0.16f, 6, 4, 3, 127)
                // Ridged plasma licks
                val ridge = 1f - abs(n1 * 2f - 1f)
                val flame = clamp(ridge * 0.65f + n2 * 0.55f - 0.22f, 0f, 1f).pow(1.45f)
                val hot = sm(0.42f, 0.88f, flame)
                val whiteHot = sm(0.70f, 0.98f, flame)
                val red = clamp(flame * 1.35f + hot * 0.35f, 0f, 1f)
                val grn = clamp(flame * 0.42f + hot * 0.68f + whiteHot * 0.35f, 0f, 1f)
                val blu = clamp(hot * 0.16f + whiteHot * 0.72f, 0f, 1f)
                px[y * width + x] = packAdditive(red, grn, blu)
            }
        }
        return ProceduralTextureData("flame_scroll", width, height, straightAlpha = false, pixels = px)
    }

    // ---- 5) Billowing Organic Dragon Fire Plume (256x512, Straight-Alpha TRANSPARENT) ----
    fun generateFlamePlume(width: Int = 256, height: Int = 512): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height // v=0 nozzle -> v=1 dissolving flame tips
            for (x in 0 until width) {
                val u = (x + 0.5f) / width // seamless around circumference!
                val wx = periodicFbm2D(u, v * 0.85f, 5, 4, 3, 149) - 0.5f
                val wy = periodicFbm2D(u + 0.41f, v * 0.85f + 0.23f, 5, 4, 3, 157) - 0.5f
                val billow = periodicFbm2D(u + wx * 0.22f, v * 0.90f + wy * 0.18f, 6, 5, 4, 163)
                val fine = periodicFbm2D(u * 2f - wx * 0.14f, v * 1.6f, 8, 6, 3, 173)
                val streak = 1f - abs(periodicFbm2D(u + wx * 0.16f, v * 0.65f, 8, 3, 3, 181) * 2f - 1f)
                val nozzleIn = sm(0.0f, 0.08f, v)
                // Organic ragged licking tongues that dissolve smoothly to 0 well before v=0.98
                val tipCut = v - (billow * 0.36f + fine * 0.16f + streak * 0.10f - 0.22f)
                val tipFade = 1f - sm(0.44f, 0.94f, tipCut)
                val hardTopCap = 1f - sm(0.90f, 0.985f, v)
                val density = clamp((0.28f + 0.68f * billow + 0.34f * streak + 0.22f * fine) * nozzleIn * tipFade * hardTopCap, 0f, 1f)
                val alpha = sm(0.08f, 0.68f, density) * hardTopCap

                // Fiery swirling striations right down to the nozzle (white-gold ribbons inside molten orange-red!)
                val heat = clamp((1f - v * 1.05f) * 0.52f + streak * 0.46f + billow * 0.28f - 0.12f, 0f, 1f)
                val red = lerp(0.84f, 1.00f, sm(0.08f, 0.48f, heat))
                val grn = lerp(0.14f, 0.96f, sm(0.24f, 0.86f, heat))
                val blu = lerp(0.02f, 0.78f, sm(0.68f, 0.98f, heat))
                px[y * width + x] = packStraight(red, grn, blu, alpha)
            }
        }
        return ProceduralTextureData("flame_plume", width, height, straightAlpha = true, pixels = px)
    }

    // ---- 6) Seamlessly Periodic Scrolling Frost-Lightning Stream (256x512, ADD) ----
    fun generateFrostScroll(width: Int = 256, height: Int = 512): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val wx = periodicFbm2D(u, v, 4, 3, 3, 211) - 0.5f
                val wy = periodicFbm2D(u + 0.29f, v + 0.51f, 4, 3, 3, 223) - 0.5f
                val n1 = periodicFbm2D(u + wx * 0.22f, v + wy * 0.18f, 6, 4, 4, 227)
                val bolt = (1f - abs(n1 * 2f - 1f)).pow(3.6f)
                val mist = periodicFbm2D(u - wx * 0.14f, v * 2f, 5, 4, 3, 229)
                val energy = clamp(bolt * 1.05f + mist * 0.46f - 0.14f, 0f, 1f)
                val core = sm(0.56f, 0.95f, energy)
                val red = clamp(energy * 0.34f + core * 0.72f, 0f, 1f)
                val grn = clamp(energy * 0.84f + core * 0.30f, 0f, 1f)
                val blu = clamp(energy * 1.25f + core * 0.15f, 0f, 1f)
                px[y * width + x] = packAdditive(red, grn, blu)
            }
        }
        return ProceduralTextureData("frost_scroll", width, height, straightAlpha = false, pixels = px)
    }

    // ---- 7) Billowing Glacial Frost & Arc Plume (256x512, Straight-Alpha TRANSPARENT) ----
    fun generateFrostPlume(width: Int = 256, height: Int = 512): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                val wx = periodicFbm2D(u, v * 0.85f, 5, 4, 3, 241) - 0.5f
                val billow = periodicFbm2D(u + wx * 0.22f, v * 0.92f, 6, 5, 4, 251)
                val vein = (1f - abs(periodicFbm2D(u - wx * 0.15f, v * 1.4f, 7, 5, 3, 257) * 2f - 1f)).pow(2.8f)
                val nozzleIn = sm(0.0f, 0.08f, v)
                val tipCut = v - (billow * 0.34f + vein * 0.16f - 0.16f)
                val tipFade = 1f - sm(0.48f, 0.94f, tipCut)
                val hardTopCap = 1f - sm(0.90f, 0.985f, v)
                val density = clamp((0.32f + 0.75f * billow + 0.42f * vein) * nozzleIn * tipFade * hardTopCap, 0f, 1f)
                val alpha = sm(0.05f, 0.65f, density) * hardTopCap

                val chill = clamp((1f - v * 0.85f) * 0.62f + vein * 0.55f + billow * 0.22f, 0f, 1f)
                val red = lerp(0.32f, 0.94f, sm(0.45f, 0.95f, chill))
                val grn = lerp(0.70f, 0.99f, sm(0.18f, 0.88f, chill))
                val blu = lerp(0.94f, 1.00f, sm(0.05f, 0.70f, chill))
                px[y * width + x] = packStraight(red, grn, blu, alpha)
            }
        }
        return ProceduralTextureData("frost_plume", width, height, straightAlpha = true, pixels = px)
    }

    // ---- 8) Deep Molten / Glacial Dragon Throat Furnace (256x256, OPAQUE) ----
    // Mapped onto createEyeSphere where u=0.5, v=0.5 faces +Z directly out through open jaws!
    fun generateThroatFurnace(isRed: Boolean, size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        val seed = if (isRed) 307 else 331
        for (y in 0 until size) {
            val v = 1f - (y + 0.5f) / size
            val dy = (v - 0.5f) * 2.2f
            for (x in 0 until size) {
                val u = (x + 0.5f) / size
                val dx = (u - 0.5f) * 2.8f
                val dist = sqrt(dx * dx + dy * dy)
                val turb = fbm2D(u * 8f, v * 8f, 4, seed)
                val veins = (1f - abs(fbm2D(u * 13f + turb, v * 13f - turb, 3, seed + 17) * 2f - 1f)).pow(2.4f)
                val heat = clamp((1f - sm(0.08f, 0.92f, dist)) * 0.88f + veins * 0.34f + (turb - 0.5f) * 0.20f, 0f, 1f)
                val (r, g, b) = if (isRed) {
                    // Deep charred crimson throat walls -> rich magma red -> blazing orange -> white-gold center
                    val rC = lerp(0.18f, 1.00f, sm(0.05f, 0.55f, heat))
                    val gC = lerp(0.02f, 0.96f, sm(0.32f, 0.92f, heat))
                    val bC = lerp(0.01f, 0.84f, sm(0.68f, 0.99f, heat))
                    Triple(rC, gC, bC)
                } else {
                    // Deep glacial indigo -> sapphire -> electric cyan -> blinding ice-white center
                    val rC = lerp(0.04f, 0.94f, sm(0.54f, 0.98f, heat))
                    val gC = lerp(0.10f, 0.98f, sm(0.24f, 0.88f, heat))
                    val bC = lerp(0.24f, 1.00f, sm(0.04f, 0.62f, heat))
                    Triple(rC, gC, bC)
                }
                px[y * size + x] = packOpaque(r, g, b)
            }
        }
        return ProceduralTextureData(
            if (isRed) "throat_furnace_red" else "throat_furnace_white",
            size,
            size,
            straightAlpha = false,
            pixels = px,
        )
    }

    // ---- 9) Feathery Chinese Ink-Wash Cloud Ribbon (256x256, Straight-Alpha TRANSPARENT) ----
    fun generateInkMist(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                // Wide wispy elliptical cloud silhouette with 3 overlapping ink-wash billows
                val dCenter = sqrt((nx * 0.96f) * (nx * 0.96f) + (ny * 1.18f) * (ny * 1.18f))
                val dLeft = sqrt(((nx + 0.36f) * 1.35f).pow(2) + ((ny + 0.08f) * 1.55f).pow(2))
                val dRight = sqrt(((nx - 0.34f) * 1.32f).pow(2) + ((ny - 0.06f) * 1.52f).pow(2))
                val baseEnv = max(
                    1f - sm(0.18f, 0.92f, dCenter),
                    max(0.84f * (1f - sm(0.15f, 0.88f, dLeft)), 0.84f * (1f - sm(0.15f, 0.88f, dRight))),
                )
                val borderClip = (1f - sm(0.76f, 0.97f, abs(nx))) * (1f - sm(0.72f, 0.96f, abs(ny)))
                val warp = fbm2D((nx + 1f) * 2.2f, (ny + 1f) * 3.6f, 3, 401) - 0.5f
                val wisp = fbm2D((nx + 1f) * 3.1f + warp * 0.85f, (ny + 1f) * 5.2f + warp * 0.35f, 4, 419)
                val alpha = clamp(baseEnv * (0.45f + 0.88f * wisp) * borderClip, 0f, 1f).pow(1.15f)
                // Bright sunlit upper-billow shading with soft pearl-ivory tone (never dark/muddy!)
                val lightGrad = clamp(0.84f - ny * 0.14f + wisp * 0.16f, 0.72f, 1.0f)
                px[y * size + x] = packStraight(lightGrad, lightGrad * 0.99f, lightGrad * 0.97f, alpha)
            }
        }
        return ProceduralTextureData("ink_mist", size, size, straightAlpha = true, pixels = px)
    }

    // ---- 10) Warm Temple Lantern Glow Halo (128x128, ADD) ----
    fun generateLanternHalo(size: Int = 128): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                val r = sqrt(nx * nx + ny * ny)
                val edge = 1f - sm(0.74f, 0.97f, r)
                val ang = atan2(ny, nx)
                val core = exp(-r * r * 11.5f)
                val soft = (1f - sm(0.05f, 0.95f, r)).pow(2.4f) * 0.58f
                val star = abs(cos(ang * 2f)).pow(16f) * exp(-r * 3.6f) * 0.30f
                val e = (core + soft + star) * edge
                px[y * size + x] = packAdditive(e * 1.08f, e * 0.78f, e * 0.36f)
            }
        }
        return ProceduralTextureData("lantern_halo", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 11) Waterfall Plunge Boil & Expanding Foam Ripple Ring (256x256, Straight-Alpha) ----
    fun generateWaterRippleRing(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val ny = ((y + 0.5f) / size) * 2f - 1f
            for (x in 0 until size) {
                val nx = ((x + 0.5f) / size) * 2f - 1f
                val r = sqrt(nx * nx + ny * ny)
                val edge = 1f - sm(0.80f, 0.97f, r)
                if (edge <= 0.0001f) {
                    px[y * size + x] = packStraight(0.92f, 0.98f, 1.0f, 0f)
                    continue
                }
                val ang = atan2(ny, nx)
                val polarNoise = periodicPolarNoise(ang, r * 6.5f, 10, 503)
                val cartNoise = fbm2D((nx + 1f) * 4.5f, (ny + 1f) * 4.5f, 4, 509)
                // Smoothly blend Cartesian noise at center r < 0.22 to prevent polar pinch dot!
                val foamNoise = lerp(cartNoise, polarNoise, sm(0.08f, 0.26f, r))
                val rWarp = r + (foamNoise - 0.5f) * 0.11f
                val innerBoil = exp(-rWarp * rWarp * 9.5f) * (0.55f + 0.55f * foamNoise)
                val ring1 = exp(-((rWarp - 0.48f) * (rWarp - 0.48f)) / 0.0085f) * (0.48f + 0.62f * foamNoise)
                val ring2 = exp(-((rWarp - 0.72f) * (rWarp - 0.72f)) / 0.0065f) * (0.36f + 0.64f * foamNoise) * 0.78f
                val alpha = clamp((innerBoil * 0.88f + ring1 * 0.82f + ring2 * 0.68f) * edge, 0f, 1f)
                val foamBright = sm(0.20f, 0.75f, alpha)
                val red = lerp(0.76f, 0.98f, foamBright)
                val grn = lerp(0.93f, 1.00f, foamBright)
                val blu = lerp(0.94f, 1.00f, foamBright)
                px[y * size + x] = packStraight(red, grn, blu, alpha)
            }
        }
        return ProceduralTextureData("water_ripple_ring", size, size, straightAlpha = true, pixels = px)
    }

    // ---- 12) Seamlessly Periodic Vertical Waterfall Foam Ropes (256x512, ADD) ----
    fun generateWaterfallFlow(width: Int = 256, height: Int = 512): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height
            for (x in 0 until width) {
                val u = (x + 0.5f) / width
                // Soft horizontal edges so waterfall curtain sides feather naturally
                val sideMask = sm(0.03f, 0.18f, u) * (1f - sm(0.82f, 0.97f, u))
                // High horizontal frequency, stretched vertically -> falling silky water ropes!
                val n1 = periodicFbm2D(u, v, 14, 3, 4, 601)
                val n2 = periodicFbm2D(u + 0.23f, v * 2f, 22, 4, 3, 613)
                val strands = sm(0.36f, 0.82f, n1 * 0.68f + n2 * 0.42f)
                val spray = (n2 * n1).pow(1.2f) * 0.45f
                val intensity = clamp((strands * 0.88f + spray) * sideMask, 0f, 1f)
                px[y * width + x] = packAdditive(intensity * 0.84f, intensity * 0.95f, intensity * 1.00f)
            }
        }
        return ProceduralTextureData("waterfall_flow", width, height, straightAlpha = false, pixels = px)
    }

    // ---- 13) Upgraded Rich Shimmering Emerald Mountain Lake Albedo (512x512, OPAQUE) ----
    fun generateEmeraldLakeAlbedo(size: Int = 512): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val fy = y.toFloat() / size
            val ay = fy * TAU
            for (x in 0 until size) {
                val fx = x.toFloat() / size
                val ax = fx * TAU
                val w1 = sin(ax * 2f + cos(ay * 2f) * 1.15f)
                val w2 = sin(ax * 5f - ay * 3f + w1 * 0.95f)
                val w3 = cos(ax * 9f + ay * 7f - w2 * 0.75f)
                val w4 = sin(ax * 17f - ay * 13f + w3 * 0.4f)
                // Dual-layer Voronoi-like luminous underwater caustics net
                val cA = 1f - abs(periodicFbm2D(fx, fy, 6, 6, 3, 701) * 2f - 1f)
                val cB = 1f - abs(periodicFbm2D(fx + 0.31f, fy - 0.19f, 10, 10, 2, 709) * 2f - 1f)
                val causticWeb = (cA * cB).pow(2.4f)
                val depthWave = 0.5f + 0.24f * w1 + 0.14f * w2 + 0.08f * w3 + 0.04f * w4
                val sunGlint = sm(0.72f, 0.98f, depthWave) * (0.45f + 0.55f * cA)

                // Deep alpine jade troughs -> vivid luminous emerald-turquoise -> warm sky/gold water highlights
                val r = clamp(0.035f + 0.11f * depthWave + 0.24f * causticWeb + 0.32f * sunGlint, 0f, 1f)
                val g = clamp(0.220f + 0.26f * depthWave + 0.36f * causticWeb + 0.30f * sunGlint, 0f, 1f)
                val b = clamp(0.235f + 0.24f * depthWave + 0.28f * causticWeb + 0.20f * sunGlint, 0f, 1f)
                px[y * size + x] = packOpaque(r, g, b)
            }
        }
        return ProceduralTextureData("emerald_lake_albedo", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 14) Seamless Sandstone-Harmonized Cliff Moss & Autumn Leaf Patina (512x512, OPAQUE) ----
    // Matches rock_albedo.png's weathered stratified sandstone (warm buff-tan/grey limestone + crisp mineral grain +
    // soft sage-olive moss flecks & tiny autumn maple leaf litter) — zero dark triangular blocks or outline loops!
    fun generateRockMossBlended(size: Int = 512): ProceduralTextureData {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            val v = (y + 0.5f) / size
            for (x in 0 until size) {
                val u = (x + 0.5f) / size
                // Horizontal sedimentary bedding + subtle vertical rain-weathering streaks matching rock_albedo.png
                val warp = periodicFbm2D(u, v, 4, 4, 3, 809) - 0.5f
                val strata = periodicFbm2D(u + warp * 0.06f, v, 3, 10, 4, 811)
                val rainStreaks = periodicFbm2D(u, v + warp * 0.04f, 16, 3, 3, 817)
                val grit = periodicFbm2D(u, v, 28, 28, 4, 821)
                val microGrit = periodicFbm2D(u + 0.17f, v + 0.29f, 56, 56, 2, 823)
                // Fine horizontal rock strata shelf shadow
                val ledgePhase = (v * 6f + warp * 0.22f) % 1f
                val ledgeShade = exp(-((ledgePhase - 0.5f) * (ledgePhase - 0.5f)) / 0.004f) * 0.16f

                val lichenPatch = sm(0.48f, 0.78f, periodicFbm2D(u + 0.21f, v - 0.13f, 6, 6, 4, 827)) *
                    (0.55f + 0.45f * grit)
                val leafSpeckle = sm(0.74f, 0.90f, periodicFbm2D(u - 0.37f, v + 0.41f, 22, 22, 3, 839))

                // Warm buff-sandstone base with natural vertical weathering & tactile stone grit
                var r = lerp(0.46f, 0.72f, strata) + (rainStreaks - 0.5f) * 0.14f + (grit - 0.5f) * 0.16f + (microGrit - 0.5f) * 0.09f - ledgeShade
                var g = lerp(0.41f, 0.65f, strata) + (rainStreaks - 0.5f) * 0.13f + (grit - 0.5f) * 0.14f + (microGrit - 0.5f) * 0.08f - ledgeShade * 0.95f
                var b = lerp(0.34f, 0.53f, strata) + (rainStreaks - 0.5f) * 0.11f + (grit - 0.5f) * 0.11f + (microGrit - 0.5f) * 0.07f - ledgeShade * 0.85f

                // Delicate weathered mountain sage-olive lichen dusting (blends seamlessly into sandstone!)
                r = lerp(r, 0.36f + grit * 0.14f, lichenPatch * 0.42f)
                g = lerp(g, 0.48f + grit * 0.16f, lichenPatch * 0.42f)
                b = lerp(b, 0.28f + grit * 0.10f, lichenPatch * 0.42f)

                // Crisp small scattered fallen autumn crimson/amber leaves
                r = lerp(r, 0.68f + microGrit * 0.16f, leafSpeckle * 0.62f)
                g = lerp(g, 0.26f + microGrit * 0.12f, leafSpeckle * 0.62f)
                b = lerp(b, 0.12f + microGrit * 0.05f, leafSpeckle * 0.62f)

                px[y * size + x] = packOpaque(clamp(r, 0f, 1f), clamp(g, 0f, 1f), clamp(b, 0f, 1f))
            }
        }
        return ProceduralTextureData("rock_moss_blended", size, size, straightAlpha = false, pixels = px)
    }

    // ---- 15) Botanical Hanging Cliff Vines & Autumn Trailing Ivy (256x256, Straight-Alpha MASKED) ----
    fun generateCliffVine(size: Int = 256): ProceduralTextureData {
        val px = IntArray(size * size)
        // 7 organic varied-length trailing stems with dense overlapping pointed ivy leaves attached to stems
        val stemU = floatArrayOf(0.11f, 0.23f, 0.36f, 0.50f, 0.63f, 0.77f, 0.89f)
        val stemLen = floatArrayOf(0.62f, 0.84f, 0.93f, 0.97f, 0.88f, 0.79f, 0.58f)
        val stemFreq = floatArrayOf(7.2f, 8.8f, 6.5f, 7.9f, 9.1f, 7.4f, 8.3f)
        val stemPhase = floatArrayOf(0.3f, 1.8f, 3.4f, 4.9f, 0.9f, 2.7f, 5.1f)

        for (y in 0 until size) {
            val v = 1f - (y + 0.5f) / size // v=1 top cliff root -> v=0 trailing tip
            val drop = 1f - v
            for (x in 0 until size) {
                val u = (x + 0.5f) / size
                var bestAlpha = 0f
                var outR = 0.22f
                var outG = 0.34f
                var outB = 0.14f

                for (si in stemU.indices) {
                    val maxDrop = stemLen[si]
                    if (drop > maxDrop + 0.04f) continue
                    val sway = sin(drop * stemFreq[si] + stemPhase[si]) * 0.036f * (0.3f + drop)
                    val cx = stemU[si] + sway
                    val dx = u - cx
                    val stemHalfW = lerp(0.0085f, 0.0032f, clamp(drop / maxDrop, 0f, 1f))
                    // Woody trailing vine stem
                    if (drop <= maxDrop && abs(dx) < stemHalfW * 1.4f) {
                        val sa = 1f - sm(stemHalfW * 0.5f, stemHalfW * 1.4f, abs(dx))
                        if (sa > bestAlpha) {
                            bestAlpha = sa
                            outR = 0.28f; outG = 0.21f; outB = 0.13f
                        }
                    }

                    // Dense overlapping pointed botanical ivy leaves sprouting directly off stem
                    val density = 18.0f
                    val baseNode = floor(drop * density).toInt()
                    for (dn in -1..1) {
                        val ni = baseNode + dn
                        if (ni < 0) continue
                        val nodeDrop = (ni + 0.45f + (hash2D(ni, si, 911) - 0.5f) * 0.35f) / density
                        if (nodeDrop > maxDrop) continue
                        val nodeSway = sin(nodeDrop * stemFreq[si] + stemPhase[si]) * 0.036f * (0.3f + nodeDrop)
                        val rootX = stemU[si] + nodeSway
                        val side = if ((ni + si) % 2 == 0) 1f else -1f
                        val leafTilt = side * (0.58f + 0.42f * hash2D(ni, si, 919)) // angled downward-outward from stem
                        val tipTaper = lerp(1.12f, 0.48f, clamp(nodeDrop / maxDrop, 0f, 1f))
                        val leafLen = (0.046f + 0.024f * hash2D(ni, si, 929)) * tipTaper
                        val leafWid = leafLen * (0.56f + 0.18f * hash2D(ni, si, 937))

                        // Transform pixel into leaf-local coords anchored right at stem root (rootX, nodeDrop)
                        val rx = u - rootX
                        val ry = drop - nodeDrop
                        val cT = cos(leafTilt); val sT = sin(leafTilt)
                        // Along-leaf axis `along` points outward-and-down; `across` is perpendicular width
                        val along = rx * sT + ry * cT
                        val across = rx * cT - ry * sT
                        if (along < -0.004f || along > leafLen * 1.15f || abs(across) > leafWid * 1.15f) continue

                        val tAlong = clamp(along / leafLen, 0f, 1f)
                        // Pointed botanical teardrop / ivy silhouette: wide near base (t=0.28), crisp pointed tip at t=1!
                        val profileW = sin(tAlong.pow(0.72f) * PI.toFloat()) * leafWid * (1f + 0.14f * sin(tAlong * 15f))
                        val edgeDist = abs(across) - profileW
                        if (edgeDist < 0.006f && along >= 0f) {
                            val la = (1f - sm(-0.003f, 0.005f, edgeDist)) * sm(0.0f, 0.08f, tAlong)
                            if (la > bestAlpha) {
                                bestAlpha = la
                                val tone = hash2D(ni, si, 947)
                                val vein = (1f - sm(0f, leafWid * 0.16f, abs(across))) * (1f - tAlong * 0.6f)
                                val shade = 0.78f + 0.28f * (1f - tAlong * 0.4f) + vein * 0.18f
                                if (tone > 0.76f) {
                                    // Autumn crimson-russet vine leaf
                                    outR = clamp((0.68f + 0.14f * tone) * shade, 0f, 1f)
                                    outG = clamp((0.22f + 0.14f * tone) * shade, 0f, 1f)
                                    outB = clamp(0.09f * shade, 0f, 1f)
                                } else {
                                    // Natural mountain ivy deep-to-olive green
                                    outR = clamp((0.16f + 0.14f * tone) * shade, 0f, 1f)
                                    outG = clamp((0.34f + 0.20f * tone) * shade, 0f, 1f)
                                    outB = clamp((0.12f + 0.07f * tone) * shade, 0f, 1f)
                                }
                            }
                        }
                    }
                }
                px[y * size + x] = packStraight(outR, outG, outB, clamp(bestAlpha, 0f, 1f))
            }
        }
        return ProceduralTextureData("cliff_vine", size, size, straightAlpha = true, pixels = px)
    }

    // ---- 16) Crisp 3D Slanted Storm Rain Streak (64x256, ADD) ----
    fun generateRainStreak(width: Int = 64, height: Int = 256): ProceduralTextureData {
        val px = IntArray(width * height)
        for (y in 0 until height) {
            val v = 1f - (y + 0.5f) / height
            // Bright droplet head near v=0.14 tapering smoothly to misty tail at v=0.96
            val vProfile = sm(0.02f, 0.16f, v) * (1f - sm(0.24f, 0.96f, v)).pow(1.35f)
            for (x in 0 until width) {
                val nx = ((x + 0.5f) / width) * 2f - 1f
                val uProfile = exp(-nx * nx * 6.5f) * (1f - sm(0.65f, 0.96f, abs(nx)))
                val e = clamp(vProfile * uProfile, 0f, 1f)
                px[y * width + x] = packAdditive(e * 0.76f, e * 0.88f, e * 1.00f)
            }
        }
        return ProceduralTextureData("rain_streak", width, height, straightAlpha = false, pixels = px)
    }

    // ---- Deterministic Value / Periodic Noise Math (Zero Allocations) ----

    private fun hash2D(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
    }

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

    private fun valueNoise2D(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = smoothStep(x - ix)
        val fy = smoothStep(y - iy)
        val v00 = hash2D(ix, iy, seed)
        val v10 = hash2D(ix + 1, iy, seed)
        val v01 = hash2D(ix, iy + 1, seed)
        val v11 = hash2D(ix + 1, iy + 1, seed)
        return lerp(lerp(v00, v10, fx), lerp(v01, v11, fx), fy)
    }

    private fun fbm2D(x: Float, y: Float, octaves: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var px = x
        var py = y
        for (i in 0 until octaves) {
            sum += valueNoise2D(px, py, seed + i * 31) * amp
            norm += amp
            px *= 2.02f
            py *= 2.02f
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun periodicValue2D(u: Float, v: Float, periodX: Int, periodY: Int, seed: Int): Float {
        val sx = u * periodX
        val sy = v * periodY
        val ix0 = floor(sx).toInt()
        val iy0 = floor(sy).toInt()
        val fx = smoothStep(sx - ix0)
        val fy = smoothStep(sy - iy0)
        val x0 = Math.floorMod(ix0, periodX)
        val x1 = Math.floorMod(ix0 + 1, periodX)
        val y0 = Math.floorMod(iy0, periodY)
        val y1 = Math.floorMod(iy0 + 1, periodY)
        val v00 = hash2D(x0, y0, seed)
        val v10 = hash2D(x1, y0, seed)
        val v01 = hash2D(x0, y1, seed)
        val v11 = hash2D(x1, y1, seed)
        return lerp(lerp(v00, v10, fx), lerp(v01, v11, fx), fy)
    }

    private fun periodicFbm2D(
        u: Float,
        v: Float,
        periodX: Int,
        periodY: Int,
        octaves: Int,
        seed: Int,
    ): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var px = periodX.coerceAtLeast(1)
        var py = periodY.coerceAtLeast(1)
        for (i in 0 until octaves) {
            sum += periodicValue2D(u, v, px, py, seed + i * 47) * amp
            norm += amp
            px *= 2
            py *= 2
            amp *= 0.5f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun periodicPolarNoise(angleRad: Float, radialCoord: Float, angularPeriods: Int, seed: Int): Float {
        val u = (angleRad / TAU) + 0.5f
        val v = radialCoord * 0.25f
        return periodicFbm2D(u, v, angularPeriods, 8, 3, seed)
    }

    private fun toByte(v: Float): Int = (clamp(v, 0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)

    private fun packOpaque(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (toByte(r) shl 16) or (toByte(g) shl 8) or toByte(b)

    private fun packAdditive(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (toByte(r) shl 16) or (toByte(g) shl 8) or toByte(b)

    private fun packStraight(r: Float, g: Float, b: Float, a: Float): Int =
        (toByte(a) shl 24) or (toByte(r) shl 16) or (toByte(g) shl 8) or toByte(b)
}
