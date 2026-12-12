package com.riba2534.stardrift.render

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorGradientMode
import com.pico.spatial.core.ecs.particle.ParticleColorMode
import com.pico.spatial.core.ecs.particle.ParticleColorType
import com.pico.spatial.core.ecs.particle.ParticleEmissionLocation
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.particle.ParticleSpace
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.riba2534.stardrift.game.Kart
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.riba2534.stardrift.HudProbe
import com.riba2534.stardrift.game.Quat
import com.riba2534.stardrift.game.Track
import com.riba2534.stardrift.game.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import com.pico.spatial.core.math.Quat as SQuat

fun Vec3.sdk() = Vector3(x, y, z)
fun Quat.sdk(): SQuat = normalized().let { SQuat(it.x, it.y, it.z, it.w) }

/** Pure data conversion; safe to run on a background thread. */
fun MeshData.toModel(): MeshModel = MeshModel(
    positions.map { it.sdk() },
    indices,
    normals.map { it.sdk() },
    null,
    uvs.map { Vector2(it[0], it[1]) },
)

/** Creates the native mesh resource (main thread). */
fun MeshModel.toResource(data: MeshData, name: String): MeshResource {
    val half = data.boundsHalf()
    val safeHalf = Vector3(max(half.x, 0.01f), max(half.y, 0.01f), max(half.z, 0.01f))
    return MeshResource.createWithMeshModel(this, BoundingBox(data.boundsCenter().sdk(), safeHalf), name)
}

fun Entity.transform(): TransformComponent = components[TransformComponent::class.java]!!

/** Handles to everything the per-frame update touches. */
class SceneRefs(
    val worldRoot: Entity,
    val skyRoot: Entity,
    val karts: List<KartVisual>,
    val driftSparks: List<ParticleComponent>,
    val exhaust: ParticleComponent,
    val warp: ParticleComponent,
    val padMaterial: UnlitMaterial,
    val ghost: Entity,
    val yokePose: CachedPose,
    val revPose: CachedPose,
) {
    val worldPose = CachedPose(worldRoot)
    val skyPose = CachedPose(skyRoot)
    val ghostPose = CachedPose(ghost)
}

class CachedPose(entity: Entity) {
    private val transform = entity.transform()
    private var lastPosition: Vec3? = null
    private var lastRotation: Quat? = null
    private var lastScale: Vec3? = null

    fun update(position: Vec3, rotation: Quat) {
        if (position != lastPosition) {
            transform.setPosition(position.sdk())
            lastPosition = position
        }
        if (rotation != lastRotation) {
            transform.setQuaternion(rotation.sdk())
            lastRotation = rotation
        }
    }

    fun scale(value: Vec3) {
        if (value == lastScale) return
        transform.setScaleVector(value.sdk())
        lastScale = value
    }
}

/** A graphics-only branch. The kart transform and spatial engine remain live during a pass. */
class RivalGraphics(root: Entity) {
    private val fade = OpacityControllerComponent(1f)
    val group = Entity().apply { components.set(fade) }
    private var last = 1f

    init { root.addChild(group) }

    fun update(opacity: Float) {
        if (opacity == last) return
        // Disable the whole branch at the near limit, including additive exhaust and underglow.
        if (opacity == 0f) {
            group.enabled = false
        } else {
            fade.opacity = opacity
            if (last == 0f) group.enabled = true
        }
        last = opacity
    }
}

class KartVisual(
    val root: Entity, shell: Entity, flame: Entity, wheels: List<Entity>, val driver: Entity,
    val rival: RivalGraphics?,
) {
    val pose = CachedPose(root)
    val shellPose = CachedPose(shell)
    val flamePose = CachedPose(flame)
    val wheelPoses = wheels.map(::CachedPose)
    var visible = true
    var driverVisible = true
}

object SceneBuilder {

    /** CPU-side assets, generated off the main thread. */
    private class Prepared(
        val fx: android.graphics.Bitmap,
        val roadBase: android.graphics.Bitmap,
        val roadEmis: android.graphics.Bitmap,
        val paint: android.graphics.Bitmap,
        val paintDim: android.graphics.Bitmap,
        val metallic: android.graphics.Bitmap,
        val roughness: android.graphics.Bitmap,
        val star: android.graphics.Bitmap,
        val sky: android.graphics.Bitmap,
        val planet: android.graphics.Bitmap,
        val ring: android.graphics.Bitmap,
        val meshes: Map<String, Pair<MeshModel, MeshData>>,
    )

    private const val SKY_RADIUS = 92f
    private val planetPos = Vec3(-22f, 9f, -26f)

    private fun prepare(track: Track): Prepared {
        val ringTilt = Quat.axisAngle(Vec3(1f, 0f, 0.4f), 0.42f)
        val datas = linkedMapOf(
            "sky" to MeshData().also { Geometry.sphere(it, Vec3.ZERO, SKY_RADIUS, 40, 80, inward = true) },
            "planet" to MeshData().also { Geometry.sphere(it, planetPos, 5.2f, 24, 48, inward = false) },
            "ring" to MeshData().also { Geometry.annulus(it, planetPos, 6.6f, 11f, 72, ringTilt) },
            "road" to Geometry.road(track, 16f),
            "neon" to buildNeon(track),
            "halo" to buildHalos(track),
            "pads" to buildPads(track),
            "flame" to KartModel.flame(),
            "yoke" to KartModel.yoke(),
            "revs" to MeshData().also {
                Geometry.box(it, Xf(), Vec3(0.202f, 0f, 0f), Vec3(0.202f, 0.006f, 0.002f), FxAtlas.solid(Palette.TEAL))
            },
            "driver" to KartModel.driver(),
            "ghost" to KartModel.ghost(),
            "station" to station(),
            "stars" to buildStars(),
            "aurora" to buildAurora(),
        )
        for (i in 0 until 4) {
            datas["wheel$i"] = KartModel.wheel(i)
            datas["kartBody$i"] = KartModel.body(i)
            datas["kartGlow$i"] = KartModel.glow(i)
            datas["kartAura$i"] = KartModel.aura(i)
        }
        val meshes = datas.mapValues { (_, d) -> d.toModel() to d }
        val (roadBase, roadEmis) = Textures.road()
        return Prepared(
            FxAtlas.bitmap(), roadBase, roadEmis, PaintAtlas.bitmap(), PaintAtlas.bitmap(0.32f),
            PaintAtlas.surface(false), PaintAtlas.surface(true), Textures.star(), Textures.sky(), Textures.planet(), Textures.ring(), meshes,
        )
    }

    /**
     * Builds the scene without blocking the main thread for long: assets are generated on a
     * background dispatcher, then SDK resources are created on the caller's (main) thread with a
     * frame yield between steps.
     */
    suspend fun build(track: Track): SceneRefs {
        val t0 = if (HudProbe.ENABLED) android.os.SystemClock.elapsedRealtime() else 0L
        val prep = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { prepare(track) }
        val t1 = if (HudProbe.ENABLED) android.os.SystemClock.elapsedRealtime() else 0L
        if (HudProbe.ENABLED) {
            android.util.Log.i(TAG, "prepare (background) ${t1 - t0} ms, meshes=${prep.meshes.size}, verts=${prep.meshes.values.sumOf { it.second.vertexCount }}, tris=${prep.meshes.values.sumOf { it.second.indices.size / 3 }}")
        }
        val resources = HashMap<String, MeshResource>()
        for ((name, pair) in prep.meshes) {
            val s = android.os.SystemClock.elapsedRealtime()
            resources[name] = pair.first.toResource(pair.second, name)
            val e = android.os.SystemClock.elapsedRealtime()
            if (HudProbe.ENABLED && e - s > 30) android.util.Log.i(TAG, "mesh $name ${e - s} ms (${pair.second.vertexCount} verts)")
            if (pair.second.vertexCount >= 1900 || e - s >= 4) kotlinx.coroutines.yield()
        }
        val t2 = if (HudProbe.ENABLED) android.os.SystemClock.elapsedRealtime() else 0L
        if (HudProbe.ENABLED) android.util.Log.i(TAG, "mesh resources ${t2 - t1} ms")
        val refs = assemble(prep, resources)
        if (HudProbe.ENABLED) android.util.Log.i(TAG, "assemble ${android.os.SystemClock.elapsedRealtime() - t2} ms, total ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        return refs
    }

    private suspend fun assemble(prep: Prepared, mesh: Map<String, MeshResource>): SceneRefs {
        fun model(name: String, material: Material, meshName: String = name): Entity =
            ModelEntity(mesh.getValue(meshName), material).apply { setName(name) }

        // ---------------- textures & materials ----------------
        val fxTex = TextureResource.create(prep.fx)
        val neonMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColorTexture(fxTex)
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val haloMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            // Single sheet, two-sided. Preserve the energy of the former coincident sheets.
            setBaseColor(Color4(2f, 2f, 2f, 1f))
            setBaseColorTexture(fxTex)
            setApplyToneMapping(false)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val padMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColorTexture(fxTex)
            setApplyToneMapping(false)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        kotlinx.coroutines.yield()
        val roadMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            val sampler = MaterialTextureSampler().apply {
                minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
                magFilter = SamplerMagFilter.LINEAR
                sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                tWrapMode = SamplerWrapMode.REPEAT
            }
            fun roadParameter(bitmap: android.graphics.Bitmap) = MaterialTextureParameter(
                TextureResource.create(bitmap, TextureCreateOption().apply {
                    mipmapMode = TextureMipmapMode.GENERATE_ALL
                }), sampler, 0,
            )
            setBaseColorTextureParameter(roadParameter(prep.roadBase))
            setEmissiveTextureParameter(roadParameter(prep.roadEmis))
            setEmissiveColor(Color4(1f, 1f, 1f, 1f))
            setMetallic(0.55f)
            setRoughness(0.32f)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val paintMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColorTexture(TextureResource.create(prep.paint))
            setEmissiveTexture(TextureResource.create(prep.paintDim))
            setEmissiveColor(Color4(1f, 1f, 1f, 1f))
            val raw = TextureCreateOption().apply {
                colorSpace = TextureColorSpace.RAW
                textureEncoding = TextureEncoding.LINEAR
            }
            setMetallic(1f)
            setRoughness(1f)
            setMetallicTexture(TextureResource.create(prep.metallic, raw))
            setRoughnessTexture(TextureResource.create(prep.roughness, raw))
            setCullingMode(MaterialCullingMode.NONE)
        }
        kotlinx.coroutines.yield()
        // Unlit keeps the sky free of lighting facets. Depth write must stay ON: with
        // setDepthWrite(false) the opaque sky sphere never showed up in Full space.
        val skyMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColorTexture(TextureResource.create(prep.sky))
            setBaseColor(Color4(0.55f, 0.55f, 0.6f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
        }
        // dimmed additive layer for aurora bands
        val skyFxMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColorTexture(fxTex)
            setBaseColor(Color4(0.68f, 0.68f, 0.68f, 1f))
            setApplyToneMapping(false)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val starMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColorTextureParameter(MaterialTextureParameter(
                TextureResource.create(prep.star, TextureCreateOption().apply {
                    mipmapMode = TextureMipmapMode.GENERATE_ALL
                }), MaterialTextureSampler().apply {
                    minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
                    magFilter = SamplerMagFilter.LINEAR
                    sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                    tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
                }, 0))
            setBaseColor(Color4(2f, 2f, 2f, 1f))
            setApplyToneMapping(false)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
        val planetMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            val tex = TextureResource.create(prep.planet)
            setBaseColorTexture(tex)
            setEmissiveTexture(tex)
            setEmissiveColor(Color4(0.55f, 0.55f, 0.55f, 1f))
            setRoughness(0.8f)
            setMetallic(0f)
        }
        val ringMat = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColorTexture(TextureResource.create(prep.ring))
            setApplyToneMapping(false)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }

        // ---------------- sky (rotates with the world, never translates) ----------------
        kotlinx.coroutines.yield()
        val skyRoot = Entity().apply { setName("skyRoot") }
        // Keep all opaque celestial surfaces beyond the longest sight line on this circuit.
        // Only the distant layer changes radius. The course, cars and speed particles stay 1:1.
        fun background(name: String, material: Material, scale: Float) {
            skyRoot.addChild(model(name, material).apply {
                transform().setScaleVector(Vector3(scale, scale, scale))
            })
        }
        background("sky", skyMat, 6f)
        background("stars", starMat, 6f)
        background("station", neonMat, 6f)
        background("aurora", skyFxMat, 10f)
        background("planet", planetMat, 12f)
        background("ring", ringMat, 12f)
        val warp = warpEmitter()
        skyRoot.addChild(Entity().apply {
            setName("warp")
            transform().setPosition(Vector3(0f, 1.3f, -9f))
            components.set(warp)
            configureWarp(warp)
        })

        // ---------------- world ----------------
        val world = Entity().apply { setName("worldRoot") }
        world.addChild(model("road", roadMat))
        world.addChild(model("neon", neonMat))
        world.addChild(model("halo", haloMat))
        world.addChild(model("pads", padMat))
        kotlinx.coroutines.yield()

        // lights: a cool key light and a warm rim light
        world.addChild(Entity().apply {
            setName("keyLight")
            components.set(DirectionalLightComponent(Color4(0.75f, 0.8f, 1f, 1f), 2200f))
            transform().setQuaternion(Quat.axisAngle(Vec3(1f, 0f, 0.3f), -1.0f).sdk())
        })

        val ghost = model("ghost", haloMat).apply { enabled = false }
        world.addChild(ghost)
        val yoke = model("yoke", paintMat).apply { transform().setScaleVector(Vector3(0.78f, 0.78f, 0.78f)) }
        val revs = model("revs", neonMat).apply { transform().setPosition(Vector3(-0.202f, 0.863f, -0.567f)) }
        val karts = (0 until 4).map { i ->
            val root = Entity().apply { setName("kart$i") }
            val rival = if (i == 0) null else RivalGraphics(root)
            val graphics = rival?.group ?: root
            val shell = Entity().apply { setName("shellPivot$i") }
            graphics.addChild(shell)
            shell.addChild(model("kartBody$i", paintMat))
            shell.addChild(model("kartGlow$i", neonMat))
            val driver = model("driver$i", paintMat, "driver")
            shell.addChild(driver)
            val wheels = Kart.WHEELS.indices.map { j ->
                model("kart${i}Wheel$j", paintMat, "wheel$j").also { graphics.addChild(it) }
            }
            graphics.addChild(model("kartAura$i", haloMat))
            val flame = model("kartFlame$i", haloMat, meshName = "flame")
            flame.transform().setPosition(Vector3(0f, 0f, KartModel.FLAME_Z))
            shell.addChild(flame)
            if (i == 0) {
                shell.addChild(yoke)
                shell.addChild(revs)
                root.addChild(Entity().apply {
                    setName("playerLight")
                    components.set(PointLightComponent(Color4(1f, 0.45f, 0.2f, 1f), 1800f, 6f))
                    transform().setPosition(Vector3(0f, 1.6f, 0.4f))
                })
            }
            world.addChild(root)
            KartVisual(root, shell, flame, wheels, driver, rival)
        }

        // particles on the player kart
        val sparks = listOf(-0.86f, 0.86f).map { x ->
            val pc = ParticleComponent()
            karts[0].root.addChild(Entity().apply {
                setName("spark$x")
                transform().setPosition(Vector3(x, 0.08f, 0.95f))
                components.set(pc)
                configureSparks(pc)
            })
            pc
        }
        val exhaust = ParticleComponent()
        karts[0].root.addChild(Entity().apply {
            setName("exhaust")
            transform().setPosition(Vector3(0f, 0.56f, 1.5f))
            components.set(exhaust)
            configureExhaust(exhaust)
        })

        return SceneRefs(world, skyRoot, karts, sparks, exhaust, warp, padMat, ghost, CachedPose(yoke), CachedPose(revs))
    }

    private const val TAG = "StarDriftScene"

    /** Orbital habitat with a truss, docking hub, photovoltaic wings and two luminous tracks. */
    private fun station(): MeshData {
        val m = MeshData()
        val center = Vec3(29f, 16f, -56f)
        val tilt = Quat.axisAngle(Vec3(0.8f, 0f, 0.5f), 0.72f)
        val normal = tilt.rotate(Vec3.UP)
        val dark = FxAtlas.solid(Palette.DIM_CYAN)
        val brass = FxAtlas.solid(Palette.ORANGE)
        val white = FxAtlas.solid(Palette.WARM)
        for ((radius, color) in listOf(8.5f to dark, 9.3f to brass, 7.5f to white)) {
            val path = List(72) { index ->
                val angle = index * PI.toFloat() / 36f
                center + tilt.rotate(Vec3(cos(angle) * radius, 0f, sin(angle) * radius))
            }
            Geometry.tube(m, path, List(72) { normal }, if (radius == 8.5f) 0.54f else 0.10f, 5, color, true)
        }
        for (i in 0..11) {
            val xf = Xf(center, tilt * Quat.axisAngle(Vec3.UP, i * PI.toFloat() / 6f))
            Geometry.box(m, xf, Vec3(8.4f, 0f, 0f), Vec3(1f, 0.77f, 0.46f), white)
            if (i % 3 == 0) {
                Geometry.box(m, xf, Vec3(4f, 0f, 0f), Vec3(4f, 0.24f, 0.24f), dark)
                for (j in 0..3) Geometry.box(m, xf, Vec3(10.2f + j * 1.25f, 0f, 0f),
                    Vec3(0.56f, 0.15f, 1.72f), FxAtlas.solid(Palette.BLUE))
            }
        }
        Geometry.box(m, Xf(center, tilt), Vec3.ZERO, Vec3(1.3f, 3.4f, 1.3f), white)
        return m
    }

    /** Radially tapered stars, each on one camera-facing quad. */
    private fun buildStars(): MeshData {
        val m = MeshData()
        val rnd = kotlin.random.Random(314)
        repeat(520) {
            // uniform direction on the sphere
            val z = rnd.nextFloat() * 2f - 1f
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            val r = kotlin.math.sqrt(1f - z * z)
            val dir = Vec3(r * cos(a), z, r * sin(a))
            val dist = 76f + rnd.nextFloat() * 11f
            val c = dir * dist
            val size = if (rnd.nextFloat() > 0.93f) 0.5f + rnd.nextFloat() * 0.4f else 0.09f + rnd.nextFloat() * 0.16f
            // tangent basis facing the center
            val t1 = (dir cross if (kotlin.math.abs(dir.y) < 0.95f) Vec3.UP else Vec3(1f, 0f, 0f)).normalized()
            val t2 = (dir cross t1).normalized()
            val uv = Uv(0f, 0f, 1f, 1f)
            val u = t1 * (size * 2.5f)
            val v = t2 * (size * 2.5f)
            m.quad(c - u - v, c + u - v, c + u + v, c - u + v, -dir, uv)
        }
        return m
    }

    /** Three slow, wavy aurora-like light bands around the horizon. */
    private fun buildAurora(): MeshData {
        val m = MeshData()
        val bands = listOf(
            Triple(Palette.PURPLE, 34f, 0f),
            Triple(Palette.CYAN, 36f, 2.1f),
            Triple(Palette.MAGENTA, 32f, 4.2f),
        )
        for ((color, radius, phase) in bands) {
            val pts = ArrayList<Vec3>()
            val ups = ArrayList<Vec3>()
            val n = 96
            for (k in 0 until n) {
                val a = 2 * PI.toFloat() * k / n
                val h = 4f + 5f * sin(a * 3f + phase) + 2.5f * sin(a * 7f + phase * 2f)
                pts += Vec3(cos(a) * radius, h, sin(a) * radius)
                ups += Vec3.UP
            }
            Geometry.haloRibbon(m, pts, ups, 3.2f, FxAtlas.halo(color), closed = true, horizontal = false)
        }
        return m
    }

    // ---------------- track decoration ----------------

    private val archColors = intArrayOf(Palette.CYAN, Palette.MAGENTA, Palette.PURPLE, Palette.ORANGE, Palette.BLUE, Palette.LIME)

    private fun buildNeon(track: Track): MeshData {
        val m = MeshData()
        val hw = track.halfWidth
        // main rails
        val (lp, lu) = Geometry.edgePath(track, -track.railOffset, 0.55f)
        val (rp, ru) = Geometry.edgePath(track, track.railOffset, 0.55f)
        Geometry.tube(m, lp, lu, Track.RAIL_RADIUS, 6, FxAtlas.solid(Palette.CYAN), closed = true)
        Geometry.tube(m, rp, ru, Track.RAIL_RADIUS, 6, FxAtlas.solid(Palette.MAGENTA), closed = true)
        // under-edge lines
        val (lb, lbu) = Geometry.edgePath(track, -hw, -0.8f, 3)
        val (rb, rbu) = Geometry.edgePath(track, hw, -0.8f, 3)
        Geometry.tube(m, lb, lbu, 0.06f, 4, FxAtlas.solid(Palette.DIM_CYAN), closed = true)
        Geometry.tube(m, rb, rbu, 0.06f, 4, FxAtlas.solid(Palette.DIM_MAGENTA), closed = true)
        // rail posts
        var s = 0f
        while (s < track.length) {
            for (side in listOf(-1f, 1f)) {
                val smp = track.sampleAt(s)
                val rot = Quat.lookRotation(smp.forward, smp.up)
                Geometry.box(m, Xf(smp.pos + smp.right * (side * track.railOffset), rot), Vec3(0f, 0.27f, 0f), Vec3(0.05f, 0.27f, 0.05f), FxAtlas.solid(if (side < 0) Palette.DIM_CYAN else Palette.DIM_MAGENTA))
            }
            s += 6f
        }
        // Reflective split arrows stand outside the outer rail and point into each bend.
        for (i in track.samples.indices step 12) {
            val smp = track.samples[i]
            val bend = track.curvatureAt(smp.s + 7f)
            if (kotlin.math.abs(bend) < 0.013f) continue
            val outside = kotlin.math.sign(bend)
            val offset = smp.right * (outside * (track.railOffset + 0.85f))
            val xf = Xf(smp.pos + offset + smp.up * 1.42f,
                Quat.lookRotation(smp.forward, smp.up) * Quat.axisAngle(Vec3.UP, -outside * 0.65f))
            Geometry.box(m, xf, Vec3.ZERO, Vec3(0.83f, 0.46f, 0.055f), FxAtlas.solid(Palette.BLACK))
            for (j in -1..1) for (side in listOf(-1f, 1f)) {
                val arrow = Xf(xf.p(Vec3(j * 0.49f, side * 0.16f, 0.08f)),
                    xf.rot * Quat.axisAngle(Vec3(0f, 0f, 1f), outside * side * 0.8f))
                Geometry.box(m, arrow, Vec3.ZERO, Vec3(0.238f, 0.069f, 0.03f), FxAtlas.solid(Palette.GOLD))
            }
        }
        // gates
        track.gateDistances.forEachIndexed { i, gs ->
            Geometry.arch(m, track, gs, 6.5f, 0.16f, FxAtlas.solid(archColors[i % archColors.size]))
        }
        // start/finish gate: tall white frame with a checkered banner
        Geometry.arch(m, track, 0f, 8f, 0.28f, FxAtlas.solid(Palette.WHITE))
        val smp0 = track.sampleAt(0f)
        val rot0 = Quat.lookRotation(smp0.forward, smp0.up)
        val xf0 = Xf(smp0.pos, rot0)
        val cells = 16
        for (c in 0 until cells) for (r in 0 until 2) {
            val x = -hw + (c + 0.5f) * (2 * hw / cells)
            val color = if ((c + r) % 2 == 0) Palette.WHITE else Palette.BLACK
            Geometry.box(m, xf0, Vec3(x, 7.25f - r * 0.5f, 0f), Vec3(hw / cells, 0.25f, 0.06f), FxAtlas.solid(color))
        }
        // floating crystals and rings around the course
        val rnd = kotlin.random.Random(99)
        var cs = 10f
        while (cs < track.length) {
            val smp = track.sampleAt(cs)
            val side = if (rnd.nextBoolean()) 1f else -1f
            val dist = hw + 8f + rnd.nextFloat() * 22f
            val center = smp.pos + smp.right * (side * dist) + Vec3(0f, -6f + rnd.nextFloat() * 16f, 0f)
            if (track.samples.none { (it.pos - center).length() < hw + 5f }) {
                crystal(m, center, 0.8f + rnd.nextFloat() * 1.8f, rnd.nextFloat() * 6.28f,
                    FxAtlas.solid(if (rnd.nextBoolean()) Palette.CYAN else Palette.MAGENTA))
            }
            cs += 18f + rnd.nextFloat() * 14f
        }
        for ((frac, color) in listOf(0.2f to Palette.PURPLE, 0.47f to Palette.ORANGE, 0.7f to Palette.CYAN, 0.9f to Palette.PINK)) {
            val smp = track.sampleAt(track.length * frac)
            val center = smp.pos + smp.up * 3.5f
            val rot = Quat.lookRotation(smp.forward, smp.up)
            val pts = (0 until 48).map { k ->
                val a = 2 * PI.toFloat() * k / 48
                center + rot.rotate(Vec3(cos(a) * (hw + 4f), sin(a) * (hw + 4f), 0f))
            }
            Geometry.tube(m, pts, pts.map { (it - center).normalized() }, 0.22f, 6, FxAtlas.solid(color), closed = true)
        }
        return m
    }

    private fun crystal(m: MeshData, c: Vec3, size: Float, yaw: Float, uv: Uv) {
        val rot = Quat.axisAngle(Vec3.UP, yaw)
        val top = c + Vec3(0f, size * 1.6f, 0f)
        val bottom = c - Vec3(0f, size * 1.6f, 0f)
        val ring = (0 until 4).map { k ->
            val a = PI.toFloat() / 2 * k
            c + rot.rotate(Vec3(cos(a) * size, 0f, sin(a) * size))
        }
        for (k in 0 until 4) {
            val a = ring[k]
            val b = ring[(k + 1) % 4]
            val nTop = ((b - a) cross (top - a)).normalized()
            val iA = m.vertex(a, nTop, uv.u0, uv.v0); val iB = m.vertex(b, nTop, uv.u0, uv.v0); val iT = m.vertex(top, nTop, uv.u0, uv.v0)
            m.indices += listOf(iA, iT, iB)
            val nBot = ((bottom - a) cross (b - a)).normalized()
            val jA = m.vertex(a, nBot, uv.u0, uv.v0); val jB = m.vertex(b, nBot, uv.u0, uv.v0); val jT = m.vertex(bottom, nBot, uv.u0, uv.v0)
            m.indices += listOf(jA, jB, jT)
        }
    }

    private fun buildHalos(track: Track): MeshData {
        val m = MeshData()
        val hw = track.halfWidth
        val (lp, lu) = Geometry.edgePath(track, -track.railOffset, 0.55f)
        val (rp, ru) = Geometry.edgePath(track, track.railOffset, 0.55f)
        Geometry.haloRibbon(m, lp, lu, 0.9f, FxAtlas.halo(Palette.CYAN), closed = true, horizontal = false)
        Geometry.haloRibbon(m, rp, ru, 0.9f, FxAtlas.halo(Palette.MAGENTA), closed = true, horizontal = false)
        Geometry.haloRibbon(m, lp, lu, 1.4f, FxAtlas.halo(Palette.CYAN), closed = true, horizontal = true)
        Geometry.haloRibbon(m, rp, ru, 1.4f, FxAtlas.halo(Palette.MAGENTA), closed = true, horizontal = true)
        // purple glow underneath the whole track
        val (cp, cu) = Geometry.edgePath(track, 0f, -1.4f, 3)
        Geometry.haloRibbon(m, cp, cu, hw * 1.08f, FxAtlas.halo(Palette.PURPLE), closed = true, horizontal = true)
        // gate halos
        track.gateDistances.forEachIndexed { i, gs ->
            val smp = track.sampleAt(gs)
            val rot = Quat.lookRotation(smp.forward, smp.up)
            val w = hw + 0.6f
            val frame = listOf(Vec3(-w, 0f, 0f), Vec3(-w, 6.5f, 0f), Vec3(w, 6.5f, 0f), Vec3(w, 0f, 0f)).map { smp.pos + rot.rotate(it) }
            Geometry.haloRibbon(m, frame, frame.map { smp.forward }, 0.8f, FxAtlas.halo(archColors[i % archColors.size]), closed = false, horizontal = true)
        }
        return m
    }

    private fun buildPads(track: Track): MeshData {
        val m = MeshData()
        for (pad in track.boostPads) {
            Geometry.chevrons(m, track, pad.s, pad.d, pad.length, pad.halfWidth, FxAtlas.halo(Palette.GOLD))
            val pts = listOf(track.pointAt(pad.s, pad.d, 0.05f), track.pointAt(pad.s + pad.length, pad.d, 0.05f))
            val ups = listOf(track.sampleAt(pad.s).up, track.sampleAt(pad.s + pad.length).up)
            Geometry.haloRibbon(m, pts, ups, pad.halfWidth + 0.6f, FxAtlas.halo(Palette.ORANGE), closed = false, horizontal = true)
        }
        return m
    }

    // ---------------- particles ----------------

    private fun constant(v: Float) = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, v, v)
    private fun random(a: Float, b: Float) = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, a, b)

    fun gradient(start: Color4, end: Color4) =
        ParticleColorGradient(start, end, ParticleColorType.LINEAR, start, ParticleColorGradientMode.LINEAR)

    private fun configureSparks(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(0.12f, 0.05f, 0.12f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constant(140f)
        pc.mainSimulation.apply {
            maxParticleCount = 220
            simulationSpace = ParticleSpace.WORLD
            startSize = random(0.025f, 0.07f)
            startSpeed = random(1.5f, 4.5f)
            lifetime = random(0.18f, 0.45f)
            emitSpreadingAngle = 70f
            isMotionEnabled = true
            acceleration = Vector3(0f, -9f, 0f)
            isColorGradientEnabled = true
            colorGradient = gradient(Color4(1f, 1f, 1f, 1f), Color4(0.3f, 0.6f, 1f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureExhaust(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(0.25f, 0.12f, 0.1f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constant(160f)
        pc.mainSimulation.apply {
            maxParticleCount = 260
            simulationSpace = ParticleSpace.WORLD
            startSize = random(0.08f, 0.22f)
            startSpeed = random(0.5f, 1.5f)
            lifetime = random(0.25f, 0.6f)
            emitSpreadingAngle = 25f
            isColorGradientEnabled = true
            colorGradient = gradient(Color4(0.4f, 0.95f, 1f, 1f), Color4(1f, 0.1f, 0.85f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun warpEmitter() = ParticleComponent()

    private fun configureWarp(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.BOX, Vector3(7f, 3.5f, 1f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constant(90f)
        pc.mainSimulation.apply {
            maxParticleCount = 160
            simulationSpace = ParticleSpace.LOCAL
            startSize = random(0.02f, 0.05f)
            startSpeed = constant(0f)
            lifetime = random(0.35f, 0.6f)
            isMotionEnabled = true
            acceleration = Vector3(0f, 0f, 70f)
            isColorGradientEnabled = true
            colorGradient = gradient(Color4(0.7f, 0.95f, 1f, 1f), Color4(1f, 0.3f, 1f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }
}
