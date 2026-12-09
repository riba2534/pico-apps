package com.riba2534.stardrift.render

import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Original low-slung hover-kart, built from primitives. Local frame: -Z = forward, +Y = up,
 * origin on the ground under the kart's center. About 2.6 m long and 1.7 m wide.
 */
object KartModel {
    private val neonByKart = intArrayOf(Palette.ORANGE, Palette.CYAN, Palette.LIME, Palette.PINK)

    /** Painted body, lit by the scene (paint atlas). */
    fun body(kart: Int): MeshData {
        val m = MeshData()
        val xf = Xf()
        val main = PaintAtlas.uv(PaintAtlas.main(kart))
        val accent = PaintAtlas.uv(PaintAtlas.accent(kart))
        val carbon = PaintAtlas.uv(PaintAtlas.CARBON)
        val tyre = PaintAtlas.uv(PaintAtlas.TYRE)
        val chrome = PaintAtlas.uv(PaintAtlas.CHROME)
        val glass = PaintAtlas.uv(PaintAtlas.GLASS)
        val white = PaintAtlas.uv(PaintAtlas.WHITE)
        val visor = PaintAtlas.uv(PaintAtlas.VISOR)
        val gun = PaintAtlas.uv(PaintAtlas.GUNMETAL)

        // chassis floor
        Geometry.box(m, xf, Vec3(0f, 0.3f, 0.05f), Vec3(0.62f, 0.07f, 1.2f), carbon)
        // main body wedge, rising toward the rear
        Geometry.wedge(m, xf, Vec3(0f, 0.36f, 0.1f), 0.58f, 1.05f, 0.4f, 0.62f, 0.34f, 0.22f, main)
        // nose blade and front wing
        Geometry.wedge(m, xf, Vec3(0f, 0.3f, -1.15f), 0.42f, 0.28f, 0.22f, 0.18f, 0.16f, 0.06f, main)
        Geometry.box(m, xf, Vec3(0f, 0.26f, -1.38f), Vec3(0.86f, 0.035f, 0.12f), accent)
        Geometry.box(m, xf, Vec3(-0.86f, 0.32f, -1.38f), Vec3(0.03f, 0.09f, 0.14f), main)
        Geometry.box(m, xf, Vec3(0.86f, 0.32f, -1.38f), Vec3(0.03f, 0.09f, 0.14f), main)
        // side pods with accent stripe
        for (side in listOf(-1f, 1f)) {
            Geometry.wedge(m, xf, Vec3(side * 0.66f, 0.3f, 0.12f), 0.15f, 0.62f, 0.11f, 0.45f, 0.24f, 0.08f, main)
            Geometry.box(m, xf, Vec3(side * 0.66f, 0.47f, 0.12f), Vec3(0.12f, 0.025f, 0.46f), accent)
            // side intake
            Geometry.box(m, xf, Vec3(side * 0.66f, 0.38f, -0.52f), Vec3(0.13f, 0.06f, 0.04f), gun)
        }
        // cockpit tub and canopy
        Geometry.box(m, xf, Vec3(0f, 0.72f, 0.18f), Vec3(0.3f, 0.04f, 0.42f), carbon)
        Geometry.wedge(m, xf, Vec3(0f, 0.7f, -0.08f), 0.28f, 0.2f, 0.18f, 0.1f, 0.18f, 0.08f, glass)
        // driver: helmet + visor + shoulders (original, faceless design)
        Geometry.box(m, xf, Vec3(0f, 0.86f, 0.28f), Vec3(0.24f, 0.1f, 0.14f), gun)
        Geometry.box(m, xf, Vec3(0f, 1.07f, 0.24f), Vec3(0.15f, 0.14f, 0.16f), white)
        Geometry.box(m, xf, Vec3(0f, 1.08f, 0.07f), Vec3(0.13f, 0.06f, 0.02f), visor)
        Geometry.box(m, xf, Vec3(0f, 1.22f, 0.24f), Vec3(0.04f, 0.02f, 0.12f), accent)
        // rear spoiler on two struts
        for (side in listOf(-1f, 1f)) Geometry.box(m, xf, Vec3(side * 0.38f, 0.86f, 1.08f), Vec3(0.03f, 0.2f, 0.05f), gun)
        Geometry.wedge(m, xf, Vec3(0f, 1.04f, 1.12f), 0.84f, 0.2f, 0.84f, 0.12f, 0.05f, 0.05f, accent)
        Geometry.box(m, xf, Vec3(-0.86f, 1.0f, 1.12f), Vec3(0.03f, 0.12f, 0.22f), main)
        Geometry.box(m, xf, Vec3(0.86f, 1.0f, 1.12f), Vec3(0.03f, 0.12f, 0.22f), main)
        // twin thruster housings (cylinders along Z)
        val alongZ = Quat.axisAngle(Vec3.UP, (PI / 2).toFloat())
        for (side in listOf(-1f, 1f)) {
            Geometry.cylinderX(m, Xf(Vec3(side * 0.3f, 0.56f, 1.2f), alongZ), Vec3.ZERO, 0.15f, 0.2f, 12, chrome, gun)
        }
        // wheels: fat rear, slimmer front
        for ((x, z, r, w) in listOf(
            Quad(-0.82f, -0.86f, 0.3f, 0.13f), Quad(0.82f, -0.86f, 0.3f, 0.13f),
            Quad(-0.86f, 0.82f, 0.36f, 0.17f), Quad(0.86f, 0.82f, 0.36f, 0.17f),
        )) {
            Geometry.cylinderX(m, xf, Vec3(x, r, z), r, w, 16, tyre, gun)
        }
        return m
    }

    /** Neon accents rendered unlit (FX atlas): wheel rims, thruster cores, light strips, headlights. */
    fun glow(kart: Int): MeshData {
        val m = MeshData()
        val xf = Xf()
        val neon = FxAtlas.solid(neonByKart[kart])
        val white = FxAtlas.solid(Palette.WHITE)
        val warm = FxAtlas.solid(Palette.WARM)
        val red = FxAtlas.solid(Palette.RED)
        for ((x, z, r, w) in listOf(
            Quad(-0.82f, -0.86f, 0.3f, 0.13f), Quad(0.82f, -0.86f, 0.3f, 0.13f),
            Quad(-0.86f, 0.82f, 0.36f, 0.17f), Quad(0.86f, 0.82f, 0.36f, 0.17f),
        )) {
            val outer = if (x < 0) x - w - 0.005f else x + w + 0.005f
            ring(m, Vec3(outer, r, z), r * 0.72f, r * 0.86f, neon)
        }
        val alongZ = Quat.axisAngle(Vec3.UP, (PI / 2).toFloat())
        for (side in listOf(-1f, 1f)) {
            Geometry.cylinderX(m, Xf(Vec3(side * 0.3f, 0.56f, 1.41f), alongZ), Vec3.ZERO, 0.11f, 0.012f, 12, neon, white)
            // side light strips along the pods
            Geometry.box(m, xf, Vec3(side * 0.8f, 0.36f, 0.12f), Vec3(0.012f, 0.018f, 0.5f), neon)
            // headlights and tail lights
            Geometry.box(m, xf, Vec3(side * 0.24f, 0.36f, -1.3f), Vec3(0.09f, 0.03f, 0.02f), warm)
            Geometry.box(m, xf, Vec3(side * 0.6f, 0.98f, 1.235f), Vec3(0.16f, 0.025f, 0.012f), red)
        }
        // spoiler edge and nose stripe
        Geometry.box(m, xf, Vec3(0f, 1.07f, 1.23f), Vec3(0.84f, 0.012f, 0.012f), neon)
        Geometry.box(m, xf, Vec3(0f, 0.47f, -1.2f), Vec3(0.02f, 0.012f, 0.25f), neon)
        return m
    }

    /** Additive underglow pad + engine flames (halo atlas). Flames point toward +Z (behind the kart). */
    fun aura(kart: Int): MeshData {
        val m = MeshData()
        val row = FxAtlas.halo(neonByKart[kart])
        // underglow: a soft horizontal plate just above the ground
        val pts = listOf(Vec3(0f, 0.06f, -1.4f), Vec3(0f, 0.06f, 1.4f))
        Geometry.haloRibbon(m, pts, listOf(Vec3.UP, Vec3.UP), 1.25f, row, closed = false, horizontal = true)
        return m
    }

    /** Engine plumes starting at the entity origin and extending along +Z; place the entity at [FLAME_Z]. */
    const val FLAME_Z = 1.42f

    fun flame(): MeshData {
        val m = MeshData()
        val core = FxAtlas.halo(Palette.CYAN)
        val outer = FxAtlas.halo(Palette.MAGENTA)
        for (side in listOf(-1f, 1f)) {
            val start = Vec3(side * 0.3f, 0.56f, 0f)
            val end = Vec3(side * 0.3f, 0.56f, 1.2f)
            // two crossed ribbons per exhaust form a volumetric-looking plume
            Geometry.haloRibbon(m, listOf(start, end), listOf(Vec3.UP, Vec3.UP), 0.16f, core, closed = false, horizontal = true)
            Geometry.haloRibbon(m, listOf(start, end), listOf(Vec3.UP, Vec3.UP), 0.16f, core, closed = false, horizontal = false)
            Geometry.haloRibbon(m, listOf(start, end + Vec3(0f, 0f, 0.5f)), listOf(Vec3.UP, Vec3.UP), 0.3f, outer, closed = false, horizontal = true)
        }
        return m
    }

    private fun ring(m: MeshData, c: Vec3, r0: Float, r1: Float, uv: Uv) {
        val seg = 18
        val nx = if (c.x < 0) -1f else 1f
        for (i in 0 until seg) {
            val a0 = 2 * PI.toFloat() * i / seg
            val a1 = 2 * PI.toFloat() * (i + 1) / seg
            val p00 = c + Vec3(0f, cos(a0) * r0, sin(a0) * r0)
            val p01 = c + Vec3(0f, cos(a0) * r1, sin(a0) * r1)
            val p11 = c + Vec3(0f, cos(a1) * r1, sin(a1) * r1)
            val p10 = c + Vec3(0f, cos(a1) * r0, sin(a1) * r0)
            m.quad(p00, p01, p11, p10, Vec3(nx, 0f, 0f), uv)
            m.quad(p10, p11, p01, p00, Vec3(nx, 0f, 0f), uv)
        }
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}
