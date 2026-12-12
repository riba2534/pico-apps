package com.riba2534.stardrift.render

import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Kart
import com.riba2534.stardrift.game.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Original open-wheel kart, built from primitives. Local frame: -Z = forward, +Y = up,
 * origin on the ground under the kart's center. About 3.04 m long and 2.06 m wide.
 */
object KartModel {
    private val neonByKart = intArrayOf(Palette.ORANGE, Palette.CYAN, Palette.LIME, Palette.PINK)

    /** Painted body, lit by the scene (paint atlas). */
    fun body(kart: Int): MeshData {
        val m = MeshData()
        val xf = Xf()
        val main = PaintAtlas.lacquer(PaintAtlas.main(kart))
        val accent = PaintAtlas.lacquer(PaintAtlas.accent(kart))
        val carbon = PaintAtlas.uv(PaintAtlas.CARBON)
        val chrome = PaintAtlas.uv(PaintAtlas.CHROME)
        val glass = PaintAtlas.uv(PaintAtlas.GLASS)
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
        // Recessed instrument panel behind the rotating wheel.
        Geometry.wedge(m, xf, Vec3(0f, 0.50f, -0.66f), 0.44f, 0.14f, 0.31f, 0.075f, 0.34f, -0.02f, carbon)
        Geometry.box(m, xf, Vec3(0f, 0.845f, -0.60f), Vec3(0.26f, 0.09f, 0.026f), gun)
        Geometry.box(m, xf, Vec3(0f, 0.847f, -0.574f), Vec3(0.24f, 0.075f, 0.005f), glass)
        Geometry.box(m, xf, Vec3(0f, 0.938f, -0.605f), Vec3(0.27f, 0.01f, 0.06f), carbon)
        // A narrow graduation below the live speed bar. Reuse the panel mesh, including fasteners.
        for (i in -10..10) {
            val major = i % 5 == 0
            Geometry.box(m, xf, Vec3(i * 0.020f, 0.847f, -0.566f),
                Vec3(if (major) 0.0028f else 0.0015f, if (major) 0.007f else 0.004f, 0.001f),
                if (i >= 8) accent else chrome)
        }
        Geometry.cylinderX(m, Xf(Vec3(0f, 0.79f, -0.49f), Quat.axisAngle(Vec3.UP, PI.toFloat() / 2)),
            Vec3.ZERO, 0.042f, 0.09f, 12, gun, gun)
        for (side in listOf(-1f, 1f)) {
            Geometry.wedge(m, xf, Vec3(side * 0.42f, 0.52f, -0.03f), 0.11f, 0.75f, 0.058f, 0.56f, 0.21f, 0.08f, main)
            Geometry.box(m, xf, Vec3(side * 0.39f, 0.735f, -0.1f), Vec3(0.016f, 0.008f, 0.37f), accent)
            for (i in 0..4) {
                val fin = Xf(Vec3(side * 0.66f, 0.55f, -0.16f + 0.09f * i),
                    Quat.axisAngle(Vec3(1f, 0f, 0f), 0.32f))
                Geometry.box(m, fin, Vec3.ZERO, Vec3(0.095f, 0.01f, 0.029f), gun)
            }
            for (z in listOf(-0.86f, 0.82f))
                Geometry.cylinderX(m, xf, Vec3(side * 0.61f, 0.33f, z), 0.045f, 0.14f, 8, chrome, gun)
        }
        // Outboard telemetry pods at the edge of the first-person sightline. A dark
        // surround and two braces leave an unobstructed opening through the middle.
        for (side in listOf(-1f, 1f)) {
            val edge = Vec3(side * 0.57f, 0.79f, -0.76f)
            val brace = listOf(Vec3(side * 0.43f, 0.61f, -0.48f),
                Vec3(side * 0.5f, 0.71f, -0.69f), edge)
            Geometry.tube(m, brace, List(3) { Vec3(0f, 0f, -1f) }, 0.028f, 6, gun, false)
            val pod = Xf(edge, Quat.axisAngle(Vec3.UP, -side * 0.4f))
            Geometry.wedge(m, pod, Vec3(0f, -0.043f, 0f), 0.12f, 0.072f, 0.105f, 0.055f, 0.11f, 0.014f, main)
            Geometry.box(m, pod, Vec3(0f, 0.018f, 0.073f), Vec3(0.096f, 0.036f, 0.007f), glass)
            for (k in 0..3) Geometry.box(m, pod, Vec3((k - 1.5f) * 0.041f, 0.012f, 0.082f),
                Vec3(0.016f, (k + 1) * 0.005f, 0.002f), if (k == 3) accent else chrome)
        }
        // rear spoiler on two struts
        for (side in listOf(-1f, 1f)) Geometry.box(m, xf, Vec3(side * 0.38f, 0.86f, 1.08f), Vec3(0.03f, 0.2f, 0.05f), gun)
        Geometry.wedge(m, xf, Vec3(0f, 1.04f, 1.12f), 0.84f, 0.2f, 0.84f, 0.12f, 0.05f, 0.05f, accent)
        Geometry.box(m, xf, Vec3(-0.86f, 1.0f, 1.12f), Vec3(0.03f, 0.12f, 0.22f), main)
        Geometry.box(m, xf, Vec3(0.86f, 1.0f, 1.12f), Vec3(0.03f, 0.12f, 0.22f), main)
        // Vented engine cover and rear diffuser.
        for (j in 0..4) {
            Geometry.box(m, Xf(), Vec3(0f, 0.71f - j * 0.007f, 0.65f + 0.072f * j),
                Vec3(0.235f, 0.012f, 0.024f), gun)
        }
        Geometry.wedge(m, xf, Vec3(0f, 0.23f, 1.19f), 0.51f, 0.17f, 0.57f, 0.19f, 0.125f, 0.012f, carbon)
        for (j in -3..3) Geometry.wedge(m, xf, Vec3(0.145f * j, 0.18f, 1.315f),
            0.009f, 0.14f, 0.009f, 0.14f, 0.15f, -0.063f, gun)
        // twin thruster housings (cylinders along Z)
        val alongZ = Quat.axisAngle(Vec3.UP, (PI / 2).toFloat())
        for (side in listOf(-1f, 1f)) {
            val port = Xf(Vec3(side * 0.3f, 0.56f, 1.2f), alongZ)
            Geometry.cylinderX(m, port, Vec3.ZERO, 0.158f, 0.177f, 24, gun, gun)
            Geometry.cylinderX(m, port, Vec3(-0.18f, 0f, 0f), 0.142f, 0.022f, 24, chrome, chrome)
            Geometry.cylinderX(m, port, Vec3(-0.205f, 0f, 0f), 0.125f, 0.006f, 24, carbon, carbon)
            for (j in 0..7) {
                val xfFin = Xf(port.pos, alongZ * Quat.axisAngle(Vec3(1f, 0f, 0f), j * PI.toFloat() / 4f))
                Geometry.box(m, xfFin, Vec3(-0.081f, 0.157f, 0f), Vec3(0.083f, 0.01f, 0.015f), chrome)
            }
        }
        return m
    }

    /** Neon accents rendered unlit (FX atlas): instruments, thruster cores, light strips, headlights. */
    fun glow(kart: Int): MeshData {
        val m = MeshData()
        val xf = Xf()
        val neon = FxAtlas.solid(neonByKart[kart])
        val white = FxAtlas.solid(Palette.WHITE)
        val warm = FxAtlas.solid(Palette.WARM)
        val red = FxAtlas.solid(Palette.RED)
        for (i in -4..4) {
            val color = if (i in -2..2) neon else white
            Geometry.box(m, xf, Vec3(i * 0.047f, 0.885f, -0.568f), Vec3(0.018f, 0.009f, 0.002f), color)
        }
        val alongZ = Quat.axisAngle(Vec3.UP, (PI / 2).toFloat())
        for (side in listOf(-1f, 1f)) {
            Geometry.cylinderX(m, Xf(Vec3(side * 0.3f, 0.56f, 1.415f), alongZ), Vec3.ZERO, 0.079f, 0.004f, 20, neon, neon)
            Geometry.box(m, xf, Vec3(side * 0.147f, 0.834f, -0.568f), Vec3(0.063f, 0.005f, 0.002f), FxAtlas.solid(Palette.CYAN))
            // side light strips along the pods
            Geometry.box(m, xf, Vec3(side * 0.8f, 0.36f, 0.12f), Vec3(0.012f, 0.018f, 0.5f), neon)
            // headlights and tail lights
            Geometry.box(m, xf, Vec3(side * 0.24f, 0.36f, -1.3f), Vec3(0.09f, 0.03f, 0.02f), warm)
            Geometry.box(m, xf, Vec3(side * 0.6f, 1.037f, 1.33f), Vec3(0.16f, 0.025f, 0.012f), red)
        }
        // spoiler edge and nose stripe
        Geometry.box(m, xf, Vec3(0f, 1.067f, 1.314f), Vec3(0.84f, 0.012f, 0.012f), neon)
        Geometry.box(m, xf, Vec3(0f, 0.47f, -1.2f), Vec3(0.02f, 0.012f, 0.25f), neon)
        return m
    }

    /** Fixed-axis steering wheel, animated independently of the chassis. */
    fun yoke(): MeshData {
        val m = MeshData()
        val gun = PaintAtlas.uv(PaintAtlas.GUNMETAL)
        val grip = PaintAtlas.uv(PaintAtlas.TYRE)
        val silver = PaintAtlas.uv(PaintAtlas.CHROME)
        val gold = PaintAtlas.lacquer(PaintAtlas.accent(0))
        val axis = Vec3(0f, 0f, 1f)
        val path = List(36) { i ->
            val a = 2 * PI.toFloat() * i / 36
            Vec3(0.214f * cos(a), (0.161f * sin(a)).coerceIn(-0.123f, 0.161f), 0f)
        }
        Geometry.tube(m, path, List(path.size) { axis }, 0.021f, 10, grip, true)
        Geometry.box(m, Xf(), Vec3(0f, 0.161f, 0f), Vec3(0.013f, 0.022f, 0.022f), gold)
        for (side in listOf(-1f, 1f)) {
            val arc = List(9) { j ->
                val a = (j - 4) * PI.toFloat() / 20f
                Vec3(side * 0.214f * cos(a), 0.161f * sin(a), 0f)
            }
            Geometry.tube(m, arc, List(arc.size) { axis }, 0.026f, 12, PaintAtlas.uv(PaintAtlas.CARBON), false)
            for (i in 1..7) {
                val tangent = (arc[i + 1] - arc[i - 1]).normalized()
                val band = listOf(arc[i] - tangent * 0.002f, arc[i] + tangent * 0.002f)
                Geometry.tube(m, band, List(2) { axis }, 0.0269f, 12, if (i == 7) gold else gun, false)
            }
            val chevron = Xf(Vec3(0f, 0.013f, 0.029f), Quat.axisAngle(axis, side * 0.54f))
            Geometry.box(m, chevron, Vec3(-side * 0.013f, 0f, 0f),
                Vec3(0.015f, 0.004f, 0.002f), PaintAtlas.uv(PaintAtlas.CARBON))
            val arm = Xf(Vec3.ZERO, Quat.axisAngle(axis, side * 0.11f))
            Geometry.box(m, arm, Vec3(side * 0.118f, 0f, 0f), Vec3(0.09f, 0.018f, 0.01f), silver)
            Geometry.box(m, arm, Vec3(side * 0.146f, 0f, 0.011f), Vec3(0.032f, 0.039f, 0.009f), gun)
            Geometry.box(m, arm, Vec3(side * 0.146f, 0.012f, 0.022f), Vec3(0.018f, 0.009f, 0.004f), gold)
            Geometry.box(m, arm, Vec3(side * 0.146f, -0.014f, 0.022f), Vec3(0.018f, 0.006f, 0.004f), silver)
            Geometry.box(m, Xf(Vec3.ZERO, Quat.axisAngle(axis, side * 0.50f)), Vec3(0f, -0.08f, 0f),
                Vec3(0.012f, 0.055f, 0.01f), gun)
        }
        val face = Xf(Vec3.ZERO, Quat.axisAngle(Vec3.UP, (PI / 2).toFloat()))
        Geometry.cylinderX(m, face, Vec3.ZERO, 0.062f, 0.023f, 20, silver, gun)
        Geometry.cylinderX(m, face, Vec3(-0.024f, 0f, 0f), 0.04f, 0.004f, 32, grip, gold)
        for (i in 0..5) {
            val a = i * PI.toFloat() / 3f
            val bolt = Vec3(-0.025f, 0.051f * cos(a), 0.051f * sin(a))
            Geometry.cylinderX(m, face, bolt, 0.007f, 0.004f, 6, gun, silver)
            Geometry.cylinderX(m, face, bolt - Vec3(0.004f, 0f, 0f), 0.0035f, 0.001f, 6, gun, grip)
        }
        return m
    }

    /** The driver is suppressed only for the local cockpit view. */
    fun driver(): MeshData {
        val m = MeshData()
        val shell = PaintAtlas.uv(PaintAtlas.main(0))
        val stripe = PaintAtlas.uv(PaintAtlas.accent(0))
        val visor = PaintAtlas.uv(PaintAtlas.VISOR)
        val gun = PaintAtlas.uv(PaintAtlas.GUNMETAL)
        val chrome = PaintAtlas.uv(PaintAtlas.CHROME)
        Geometry.wedge(m, Xf(), Vec3(0f, 0.74f, 0.26f), 0.19f, 0.14f, 0.25f, 0.14f, 0.2f, -0.05f, gun)
        val carbon = PaintAtlas.uv(PaintAtlas.CARBON)
        // Padded seat, head restraint and high collar overlap the shoulder and helmet shells.
        Geometry.wedge(m, Xf(), Vec3(0f, 0.73f, 0.415f), 0.27f, 0.065f,
            0.204f, 0.055f, 0.275f, -0.04f, carbon)
        Geometry.wedge(m, Xf(), Vec3(0f, 0.975f, 0.375f), 0.18f, 0.055f,
            0.126f, 0.045f, 0.109f, 0.008f, gun)
        val upright = Xf(Vec3(0f, 0.953f, 0.2f), Quat.axisAngle(Vec3(0f, 0f, 1f), PI.toFloat() / 2))
        Geometry.cylinderX(m, upright, Vec3.ZERO, 0.14f, 0.057f, 20, carbon, gun)
        Geometry.cylinderX(m, upright, Vec3.ZERO, 0.142f, 0.009f, 20, stripe, gun)
        for (side in listOf(-1f, 1f)) {
            val strap = listOf(Vec3(side * 0.149f, 0.79f, 0.473f), Vec3(side * 0.15f, 0.995f, 0.43f),
                Vec3(side * 0.16f, 1.005f, 0.30f), Vec3(side * 0.18f, 0.948f, 0.13f),
                Vec3(side * 0.16f, 0.8f, 0.058f))
            Geometry.tube(m, strap, List(strap.size) { Vec3(1f, 0f, 0f) }, 0.022f, 6, stripe, false)
            val arm = listOf(Vec3(side * 0.163f, 0.882f, 0.209f), Vec3(side * 0.24f, 0.883f, 0.128f),
                Vec3(side * 0.28f, 0.757f, -0.057f), Vec3(side * 0.177f, 0.804f, -0.359f))
            Geometry.tube(m, arm, List(arm.size) { Vec3.UP }, 0.061f, 8, gun, false)
            Geometry.cylinderX(m, Xf(), arm.last(), 0.05f, 0.044f, 12, carbon, stripe)
        }
        // Rounded helmet with a mirrored wraparound visor, rubber seal and a crown stripe.
        val center = Vec3(0f, 1.099f, 0.19f)
        val sides = 24
        val lat = floatArrayOf(-1.40f, -0.75f, -0.42f, -0.34f, 0.13f, 0.22f, 0.29f, 0.62f, 0.98f, 1.31f, 1.56f)
        for (j in 0 until lat.lastIndex) {
            for (i in 0 until sides) {
                val color = when {
                    j == 0 || j == 2 || j == 5 -> gun
                    j == 3 -> visor
                    j == 4 -> chrome
                    i == 5 || i == 6 || j == 1 -> stripe
                    else -> shell
                }
                fun point(k: Int, b: Float): Int {
                    val a = k * PI.toFloat() * 2f / sides
                    val n = Vec3(cos(a) * cos(b), sin(b), sin(a) * cos(b))
                    return m.vertex(center + Vec3(n.x * 0.168f, n.y * 0.187f, n.z * 0.188f), n, color.u0, color.v0)
                }
                val a = point(i, lat[j])
                val b = point(i, lat[j + 1])
                val c = point(i + 1, lat[j + 1])
                val d = point(i + 1, lat[j])
                m.indices += listOf(a, b, c, a, c, d)
            }
        }
        for (side in listOf(-1f, 1f)) Geometry.cylinderX(m, Xf(), center + Vec3(side * 0.166f, 0f, 0f),
            0.045f, 0.012f, 12, gun, chrome)
        return m
    }

    fun wheel(index: Int): MeshData {
        val w = Kart.WHEELS[index]
        val sign = kotlin.math.sign(w.x)
        val m = MeshData()
        val tyre = PaintAtlas.uv(PaintAtlas.TYRE)
        val metal = PaintAtlas.uv(PaintAtlas.CHROME)
        val hub = PaintAtlas.uv(PaintAtlas.GUNMETAL)
        val stripe = PaintAtlas.uv(PaintAtlas.WHITE)
        val r = w.radius
        // Sweep the tread with rounded shoulders, inset longitudinal grooves and closed sidewalls.
        val profile = listOf(-1f to 0f, -1f to 0.86f, -0.94f to 0.946f, -0.8f to 0.992f,
            -0.66f to 1f, -0.37f to 1f, -0.32f to 0.979f, -0.27f to 1f, 0.27f to 1f,
            0.32f to 0.979f, 0.37f to 1f, 0.66f to 1f, 0.8f to 0.992f, 0.94f to 0.946f,
            1f to 0.86f, 1f to 0f)
        val count = 36
        for (j in profile.indices) {
            val (dx, radius) = profile[j]
            val prev = profile[maxOf(j - 1, 0)]
            val next = profile[minOf(j + 1, profile.lastIndex)]
            for (i in 0 until count) {
                val a = i * PI.toFloat() * 2f / count
                val n = Vec3((prev.second - next.second) * r,
                    cos(a) * (next.first - prev.first) * w.halfWidth,
                    sin(a) * (next.first - prev.first) * w.halfWidth).normalized()
                m.vertex(Vec3(dx * w.halfWidth, cos(a) * r * radius, sin(a) * r * radius), n, tyre.u0, tyre.v0)
                if (j == 0) continue
                val k = (j - 1) * count
                val a0 = k + i
                val a1 = k + (i + 1) % count
                if (j != 1) m.indices += listOf(a0, a1, a1 + count)
                if (j != profile.lastIndex) m.indices += listOf(a0, a1 + count, a0 + count)
            }
        }
        val face = Vec3(sign * (w.halfWidth + 0.005f), 0f, 0f)
        Geometry.cylinderX(m, Xf(), face, 0.65f * r, 0.004f, 20, hub, hub)
        ring(m, face, r * 0.69f, r * 0.77f, metal)
        Geometry.cylinderX(m, Xf(), face, 0.16f * r, 0.028f, 8, hub, metal)
        for (i in 0..5) {
            val spoke = Xf(face, Quat.axisAngle(Vec3(1f, 0f, 0f), i * (PI / 3).toFloat()))
            Geometry.box(m, spoke, Vec3(sign * 0.011f, r * 0.396f, 0f),
                Vec3(0.007f, r * 0.275f, 0.018f), if (i == 0) stripe else metal)
            // Recessed tread marks on the shoulders, with one white indexing stripe.
            Geometry.box(m, spoke, Vec3(sign * 0.001f, r * 0.819f, 0f),
                Vec3(0.002f, r * 0.035f, 0.021f), if (i == 0) stripe else hub)
        }
        return m
    }

    /** Thin, open outline so a better lap never occludes the driving line. */
    fun ghost(): MeshData {
        val m = MeshData()
        val light = FxAtlas.solid(Palette.DIM_CYAN)
        for (side in listOf(-1f, 1f)) {
            val path = listOf(Vec3(side * 0.1f, 0.34f, -1.36f), Vec3(side * 0.72f, 0.38f, -0.83f),
                Vec3(side * 0.72f, 0.42f, 0.89f), Vec3(side * 0.72f, 1.05f, 1.2f), Vec3(0f, 1.05f, 1.2f))
            Geometry.tube(m, path, List(path.size) { Vec3(0.15f, 1f, 0f) }, 0.024f, 4, light, false)
        }
        for (w in Kart.WHEELS) ring(m, Vec3(w.x, w.radius, w.z), w.radius - 0.039f, w.radius, light)
        return m
    }

    /** Additive underglow pad + engine flames (halo atlas). Flames point toward +Z (behind the kart). */
    fun aura(kart: Int): MeshData {
        val m = MeshData()
        m.quad(Vec3(-1.65f, 0.055f, 2.2f), Vec3(1.65f, 0.055f, 2.2f),
            Vec3(1.65f, 0.055f, -2.2f), Vec3(-1.65f, 0.055f, -2.2f), Vec3.UP, FxAtlas.pool(neonByKart[kart]))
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
            Geometry.haloRibbon(m, listOf(start, end), listOf(Vec3.UP, Vec3.UP), 0.105f, core, closed = false, horizontal = true, endWidth = 0.003f)
            Geometry.haloRibbon(m, listOf(start, end), listOf(Vec3.UP, Vec3.UP), 0.105f, core, closed = false, horizontal = false, endWidth = 0.003f)
            Geometry.haloRibbon(m, listOf(start, end + Vec3(0f, 0f, 0.5f)), listOf(Vec3.UP, Vec3.UP), 0.165f, outer, closed = false, horizontal = true, endWidth = 0.003f)
        }
        return m
    }

    private fun ring(m: MeshData, c: Vec3, r0: Float, r1: Float, uv: Uv) {
        val seg = 32
        val nx = if (c.x < 0) -1f else 1f
        for (i in 0 until seg) {
            val a0 = 2 * PI.toFloat() * i / seg
            val a1 = 2 * PI.toFloat() * (i + 1) / seg
            val p00 = c + Vec3(0f, cos(a0) * r0, sin(a0) * r0)
            val p01 = c + Vec3(0f, cos(a0) * r1, sin(a0) * r1)
            val p11 = c + Vec3(0f, cos(a1) * r1, sin(a1) * r1)
            val p10 = c + Vec3(0f, cos(a1) * r0, sin(a1) * r0)
            m.quad(p00, p01, p11, p10, Vec3(nx, 0f, 0f), uv)
        }
    }

}
