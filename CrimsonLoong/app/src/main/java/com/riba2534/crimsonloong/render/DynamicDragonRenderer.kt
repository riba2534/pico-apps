package com.riba2534.crimsonloong.render

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.riba2534.crimsonloong.BuildConfig
import com.riba2534.crimsonloong.core.DEG2RAD
import com.riba2534.crimsonloong.core.DragonPose
import com.riba2534.crimsonloong.core.DragonDetail
import com.riba2534.crimsonloong.core.Whisker
import com.riba2534.crimsonloong.core.SpineHistory
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.TAU
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.core.lerp
import com.riba2534.crimsonloong.core.sm
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Shared procedural dragon meshes reused across both Crimson Loong and White Loong. */
class DragonSharedMeshes(
    val headUp: MeshResource,
    val headJaw: MeshResource,
    val antlers: MeshResource,
    val teethUp: MeshResource,
    val gumsUp: MeshResource,
    val teethLo: MeshResource,
    val gumsLo: MeshResource,
    val frillR: MeshResource,
    val frillL: MeshResource,
    val lidU: MeshResource,
    val lidL: MeshResource,
    val legR: MeshResource,
    val legL: MeshResource,
    val eyeBall: MeshResource,
    val throatBall: MeshResource,
    val maneHeadClump: MeshResource,
    val headManeInstances: List<MeshInstancesResource.Instance>,
    val jawManeInstances: List<MeshInstancesResource.Instance>,
)

/**
 * Full ultra-HD dynamic dragon entity graph (Red Loong 172m / White Loong 150m):
 * - Dynamic RawMesh body tube with raised scale rims and baked PBR normals
 * - Single batched dynamic RawMesh dorsal crest & tail plume (1 zero-copy buffer upload instead of 140 IPC calls -> 5x faster!)
 * - Lofted skull, articulated hinged jaw, glowing molten throat, slit-pupil eyes & eyelids
 * - Flaring gill frills, antlers, fangs, 270 instanced head/beard mane locks, 4 articulated talon legs & sweeping whiskers
 */
class DynamicDragonRenderer(
    val isRed: Boolean,
    val bodyLen: Float,
    val nSegs: Int,
    val nRad: Int,
    shared: DragonSharedMeshes,
    matFactory: PbrMaterialFactory,
) {
    private val tag = if (isRed) "red" else "white"
    private val scaleK = if (isRed) 1.0f else (150f / 172f)
    private val whiskers = arrayOf(Whisker(1f), Whisker(-1f))

    val root: Entity = Entity().apply { setName("dragon_$tag") }

    // Dynamic body tube mesh (Slot 0: dynamic POS+NOR+TAN 40B/v; Slot 1: static UV0 8B/v)
    private val bodyMesh: MeshResource
    private val bodyMat: PhysicallyBasedMaterial
    private val bodyEntity: Entity

    // Head assembly
    private val headRoot: Entity
    private val jawRoot: Entity
    private val throatEntity: Entity
    private val throatMat: UnlitMaterial
    private val lidLUpper: Entity
    private val lidLLower: Entity
    private val lidRUpper: Entity
    private val lidRLower: Entity
    private val frillRRoot: Entity
    private val frillLRoot: Entity
    private val headMat: PhysicallyBasedMaterial
    private val jawMat: PhysicallyBasedMaterial
    private val maneMat: PhysicallyBasedMaterial
    private val frillMat: PhysicallyBasedMaterial

    // Traveling dorsal-neck charging energy ribbon (ADD, disabled whenever charge + breath < 0.04)
    private val chargeSpineMesh: MeshResource
    private val chargeSpineMat: UnlitMaterial
    private val chargeSpineEntity: Entity
    private val chargeSegCount = 34

    // 4 sculpted legs
    private val legEntities: Array<Entity>

    // Single dynamic RawMesh for dorsal crest & tail plume
    private class CrestSpec(
        val frac: Float,
        val phi: Float,
        val len: Float,
        val width: Float,
        val lean: Float,
    )
    private val crestSpecs: List<CrestSpec>
    private val crestMesh: MeshResource
    private val crestEntity: Entity

    // Round whiskers move with the snout in local space.
    private val whiskerMeshes: Array<MeshResource>

    // Pre-allocated scratch arrays for zero-GC per-frame skinning
    private val skin = FloatArray((nSegs + 1) * (nRad + 1) * 10)
    private val ringNX = FloatArray(nRad + 1)
    private val ringNY = FloatArray(nRad + 1)
    var skinUploads = 0
        private set
    private val ringCos = FloatArray(nRad + 1)
    private val ringSin = FloatArray(nRad + 1)
    private val ringWy = FloatArray(nRad + 1)
    private val spC = FloatArray((nSegs + 1) * 3)
    private val spT = FloatArray((nSegs + 1) * 3)
    private val spN = FloatArray((nSegs + 1) * 3)
    private val spB = FloatArray((nSegs + 1) * 3)
    private val spR = FloatArray(nSegs + 1)

    private var visible = true
    private var lastFireVal = -1f
    private var lastChargeVal = -1f
    private var lastGlowVal = -1f
    private var lastChargeRibbonVal = -1f
    private val history = SpineHistory()
    private var lastHeadTime = Float.NaN
    private var lastSkinnedTime = Float.NaN
    private var lastInteractiveActive = false
    private var lastHeadScale = Float.NaN
    private val lastLegScale = FloatArray(4) { Float.NaN }
    private var lastUpperPitch = Float.NaN
    private var lastLowerPitch = Float.NaN

    init {
        for (j in 0..nRad) {
            val phi = (j.toFloat() / nRad) * TAU
            val c = cos(phi)
            val s = sin(phi)
            ringCos[j] = c
            ringSin[j] = s
            ringWy[j] = if (s > 0f) 1.07f + 0.08f * s * s * s * s else 0.90f
        }

        // ---- PBR Materials (Detailed colour/normal and filtered material channels) ----
        bodyMat = matFactory.createPbr(
            albedoPath = "textures/dragon_${tag}_body_albedo.png",
            normalPath = "textures/dragon_body_normal.png",
            metallicPath = "textures/dragon_body_metallic.png",
            roughnessPath = "textures/dragon_body_roughness.png",
            emissivePath = "textures/dragon_${tag}_body_emissive.png",
            normalScale = 1.45f,
            emissiveColor = if (isRed) Color4(0.26f, 0.09f, 0.02f, 1f) else Color4(0.24f, 0.44f, 0.78f, 1f),
            repeat = true,
        )
        headMat = matFactory.createPbr(
            albedoPath = "textures/dragon_${tag}_head_albedo.png",
            normalPath = "textures/dragon_head_normal.png",
            metallicPath = "textures/dragon_head_metallic.png",
            roughnessPath = "textures/dragon_head_roughness.png",
            emissivePath = "textures/dragon_${tag}_head_emissive.png",
            normalScale = 1.38f,
            emissiveColor = if (isRed) Color4(0.22f, 0.08f, 0.02f, 1f) else Color4(0.24f, 0.44f, 0.76f, 1f),
            repeat = false,
            culling = MaterialCullingMode.BACK,
        )
        jawMat = matFactory.createPbr(
            albedoPath = "textures/dragon_${tag}_jaw_albedo.png",
            normalPath = "textures/dragon_jaw_normal.png",
            metallicPath = "textures/dragon_jaw_metallic.png",
            roughnessPath = "textures/dragon_jaw_roughness.png",
            emissivePath = "textures/dragon_${tag}_jaw_emissive.png",
            normalScale = 1.30f,
            emissiveColor = if (isRed) Color4(0.20f, 0.07f, 0.02f, 1f) else Color4(0.20f, 0.38f, 0.68f, 1f),
            repeat = false,
            culling = MaterialCullingMode.BACK,
        )
        val legMat = matFactory.createPbr(
            albedoPath = "textures/dragon_${tag}_leg_albedo.png",
            normalPath = "textures/dragon_leg_normal.png",
            metallicPath = "textures/dragon_leg_metallic.png",
            roughnessPath = "textures/dragon_leg_roughness.png",
            emissivePath = "textures/dragon_${tag}_leg_emissive.png",
            normalScale = 1.20f,
            emissiveColor = if (isRed) Color4(0.40f, 0.18f, 0.06f, 1f) else Color4(0.22f, 0.40f, 0.68f, 1f),
            repeat = false,
        )
        val antlerMat = matFactory.createPbr(
            albedoPath = "textures/dragon_antler_${tag}_albedo.png",
            normalPath = "textures/dragon_antler_normal.png",
            metallic = if (isRed) 0.24f else 0.30f,
            roughness = if (isRed) 0.36f else 0.26f,
            normalScale = 1.2f,
            repeat = true,
        )
        val ivoryMat = matFactory.createPbr(
            baseColor = if (isRed) Color4(0.96f, 0.90f, 0.76f, 1f) else Color4(0.94f, 0.97f, 1.0f, 1f),
            metallic = 0.06f,
            roughness = 0.20f,
        )
        val gumMat = matFactory.createPbr(
            baseColor = if (isRed) Color4(0.17f, 0.015f, 0.008f, 1f) else Color4(0.38f, 0.18f, 0.36f, 1f),
            metallic = 0.02f,
            roughness = 0.52f,
            emissiveColor = if (isRed) Color4(0.04f, 0.005f, 0.004f, 1f) else Color4(0.10f, 0.14f, 0.24f, 1f),
        )
        val eyeMat = matFactory.createPbr(
            albedoPath = "textures/dragon_eye_${tag}.png",
            emissivePath = "textures/dragon_eye_${tag}.png",
            emissiveColor = if (isRed) Color4(0.85f, 0.48f, 0.13f, 1f) else Color4(0.30f, 0.68f, 0.98f, 1f),
            metallic = 0.0f,
            roughness = 0.05f,
            repeat = false,
        )
        val cornea = matFactory.createPbr(
            baseColor = Color4(0.80f, 0.93f, 1f, 1f),
            roughness = 0.045f,
            blending = BlendingMode.TRANSPARENT,
            depthWrite = false,
        ).apply { setOpacity(0.075f) }
        val lidMat = matFactory.createPbr(
            albedoPath = "textures/dragon_${tag}_head_albedo.png",
            baseColor = Color4(0.75f, 0.67f, 0.61f, 1f),
            metallic = 0.04f,
            roughness = 0.48f,
        )
        frillMat = matFactory.createPbr(
            albedoPath = "textures/dragon_frill_${tag}.png",
            emissivePath = "textures/dragon_frill_${tag}.png",
            emissiveColor = if (isRed) Color4(0.40f, 0.16f, 0.04f, 1f) else Color4(0.20f, 0.36f, 0.52f, 1f),
            metallic = 0.14f,
            roughness = 0.40f,
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            repeat = false,
            opacityThreshold = 0.30f,
        )
        maneMat = matFactory.createPbr(
            albedoPath = "textures/dragon_mane_${tag}.png",
            emissivePath = "textures/dragon_mane_${tag}.png",
            emissiveColor = if (isRed) Color4(0.52f, 0.24f, 0.06f, 1f) else Color4(0.24f, 0.40f, 0.58f, 1f),
            metallic = 0.18f,
            roughness = 0.44f,
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            repeat = false,
            opacityThreshold = 0.26f,
        )
        val whiskerMat = matFactory.createPbr(
            baseColor = if (isRed) Color4(0.98f, 0.76f, 0.26f, 1f) else Color4(0.88f, 0.96f, 1.0f, 1f),
            emissiveColor = if (isRed) Color4(0.40f, 0.24f, 0.05f, 1f) else Color4(0.24f, 0.40f, 0.62f, 1f),
            metallic = 0.55f,
            roughness = 0.24f,
            culling = MaterialCullingMode.NONE,
        )
        val throatTex = matFactory.procedural("throat_furnace_$tag")
        throatMat = matFactory.createUnlitWithTexture(
            texture = throatTex,
            baseColor = Color4(0.22f, 0.14f, 0.10f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = false,
            repeat = false,
        )

        // ---- 1) Dynamic Skinned Body Tube ----
        bodyMesh = matFactory.track(createDynamicBodyMesh(nSegs, nRad, bodyLen, "dragon_${tag}_body"))
        bodyEntity = ModelEntity(bodyMesh, bodyMat).apply { setName("dragon_${tag}_body") }
        root.addChild(bodyEntity)

        // ---- 2) Articulated sculpted head ----
        headRoot = Entity().apply { setName("dragon_${tag}_headRoot") }
        val headInner = Entity().apply {
            setName("dragon_${tag}_headInner")
            transform().scaleVector = Vector3(scaleK, scaleK, scaleK)
        }
        headRoot.addChild(headInner)
        headInner.addChild(ModelEntity(shared.headUp, headMat).apply { setName("skull") })
        headInner.addChild(ModelEntity(shared.antlers, antlerMat).apply { setName("antlers") })
        headInner.addChild(ModelEntity(shared.teethUp, ivoryMat).apply { setName("teethUp") })
        headInner.addChild(ModelEntity(shared.gumsUp, gumMat).apply { setName("gumsUp") })

        jawRoot = Entity().apply {
            setName("jawRoot")
            transform().setPosition(Vector3(0f, -0.30f * 2.75f, -0.55f * 2.75f))
        }
        jawRoot.addChild(ModelEntity(shared.headJaw, jawMat).apply { setName("jawMesh") })
        jawRoot.addChild(ModelEntity(shared.teethLo, ivoryMat).apply { setName("teethLo") })
        jawRoot.addChild(ModelEntity(shared.gumsLo, gumMat).apply { setName("gumsLo") })
        val jawManeInst = matFactory.track(MeshInstancesResource.create("jaw_mane_$tag", shared.jawManeInstances))
        jawRoot.addChild(Entity().apply {
            setName("jawMane")
            components.set(ModelComponent(shared.maneHeadClump, maneMat).apply { meshInstances = jawManeInst })
        })
        headInner.addChild(jawRoot)

        fun makeEye(side: Float): Pair<Entity, Entity> {
            val eg = Entity().apply {
                setName(if (side > 0) "eyeR" else "eyeL")
                // Local socket frame shared with forge.socket. Roll raises the outer corner.
                transform().setPosition(Vector3(side * 1.74f, 0.90f, 1.68f))
                transform().setQuaternion((Quat.fromYaw(side * 0.68f) *
                    Quat.fromAxisAngle(Vec3.FORWARD, side * 0.21f)).sdk())
            }
            eg.addChild(ModelEntity(shared.eyeBall, eyeMat).apply { setName("ball") })
            eg.addChild(ModelEntity(shared.eyeBall, cornea).apply {
                setName("cornea")
                transform().scaleVector = Vector3(0.92f, 0.92f, 1.008f)
                transform().setPosition(Vector3(0f, 0f, 0.012f))
            })
            val lu = ModelEntity(shared.lidU, lidMat).apply { setName("lidU") }
            val ll = ModelEntity(shared.lidL, lidMat).apply { setName("lidL") }
            eg.addChild(lu)
            eg.addChild(ll)
            headInner.addChild(eg)
            return lu to ll
        }
        val (luL, llL) = makeEye(-1f)
        val (luR, llR) = makeEye(1f)
        lidLUpper = luL; lidLLower = llL; lidRUpper = luR; lidRLower = llR

        // Recessed molten/glacial throat furnace seated cleanly inside the gullet cavity (ZERO under-jaw protrusion!)
        throatEntity = ModelEntity(shared.throatBall, throatMat).apply {
            setName("throat")
            transform().setPosition(Vector3(0f, -0.233f * 2.75f, -0.298f * 2.75f))
            transform().scaleVector = Vector3(0.95f, 0.72f, 1.08f)
        }
        headInner.addChild(throatEntity)

        frillRRoot = Entity().apply {
            setName("frillR")
            transform().setPosition(Vector3(1.04f * 2.75f, -0.16f * 2.75f, -0.12f * 2.75f))
            addChild(ModelEntity(shared.frillR, frillMat))
        }
        frillLRoot = Entity().apply {
            setName("frillL")
            transform().setPosition(Vector3(-1.04f * 2.75f, -0.16f * 2.75f, -0.12f * 2.75f))
            addChild(ModelEntity(shared.frillL, frillMat))
        }
        headInner.addChild(frillRRoot)
        headInner.addChild(frillLRoot)

        val headManeInst = matFactory.track(MeshInstancesResource.create("head_mane_$tag", shared.headManeInstances))
        headInner.addChild(Entity().apply {
            setName("headMane")
            components.set(ModelComponent(shared.maneHeadClump, maneMat).apply { meshInstances = headManeInst })
        })
        root.addChild(headRoot)

        // ---- 3) 4 Articulated Muscular Talon Legs ----
        legEntities = Array(4) { i ->
            val mesh = if (i % 2 == 0) shared.legR else shared.legL
            ModelEntity(mesh, legMat).apply { setName("dragon_${tag}_leg_$i") }.also { root.addChild(it) }
        }

        // ---- 4) Single Dynamic Batched Dorsal Crest & Tail Plume (ZERO per-instance IPC!) ----
        val rnd = kotlin.random.Random(if (isRed) 808 else 4242)
        val specs = ArrayList<CrestSpec>(120)
        var a = 4.2f
        while (a < bodyLen - 2.0f) {
            val tail = sm(bodyLen - 26f, bodyLen - 3f, a)
            val frac = clamp(a / bodyLen, 0.02f, 0.99f)
            val len = (lerp(4.6f, 2.5f, sm(3f, 40f, a)) + tail * 4.5f) * (0.78f + rnd.nextFloat() * 0.45f) * scaleK
            val w = (1.15f + rnd.nextFloat() * 0.65f) * scaleK
            val phi = (PI * 0.5).toFloat() + (rnd.nextFloat() - 0.5f) * (0.34f + tail * 2.1f)
            val lean = 0.62f + rnd.nextFloat() * 0.42f + tail * 0.55f
            specs.add(CrestSpec(frac, phi, len, w, lean))
            if (a < 18f) {
                val spread = 0.82f * (1f - sm(4f, 20f, a))
                for (side in intArrayOf(-1, 1)) {
                    specs.add(CrestSpec(frac, phi + side * spread, len * (0.32f + spread * 0.63f), w * 0.72f, lean + 0.54f))
                }
            }
            a += if (tail > 0.3f) 1.05f else 1.55f
        }
        crestSpecs = specs
        crestMesh = matFactory.track(createDynamicCrestMesh(specs.size, "dragon_${tag}_crest"))
        crestEntity = ModelEntity(crestMesh, maneMat).apply { setName("dragon_${tag}_crest") }
        root.addChild(crestEntity)

        // ---- 5) Two Dynamic Flowing Golden/Silver Whiskers ----
        whiskerMeshes = Array(2) { wi ->
            matFactory.track(createDynamicWhiskerMesh(Whisker.SEGMENTS, "dragon_${tag}_whisker_$wi"))
        }
        repeat(2) { wi ->
            ModelEntity(whiskerMeshes[wi], whiskerMat).apply { setName("dragon_${tag}_whisker_$wi") }
                .also { headInner.addChild(it) }
        }

        // ---- 6) Traveling Dorsal-Neck Charging Energy Ribbon (ADD, idle-disabled for 0 cost) ----
        val chargeTex = matFactory.procedural(if (isRed) "flame_scroll" else "frost_scroll")
        chargeSpineMat = matFactory.createUnlitWithTexture(
            texture = chargeTex,
            baseColor = Color4(0f, 0f, 0f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        chargeSpineMesh = matFactory.track(createDynamicChargeRibbonMesh(chargeSegCount, "dragon_${tag}_charge_spine"))
        chargeSpineEntity = ModelEntity(chargeSpineMesh, chargeSpineMat).apply {
            setName("dragon_${tag}_charge_spine")
            enabled = false
        }
        root.addChild(chargeSpineEntity)
    }

    fun update(
        pose: DragonPose,
        time: Float,
        interactiveBoost: Float = 0f,
        wallTime: Float = time,
        gazeActive: Boolean = false,
        eye: Vec3,
    ) {
        val show = pose.isVisible
        if (show != visible) {
            visible = show
            root.enabled = show
        }
        if (!show) return

        // A held distant update must catch up if the viewer pauses on that exact time.
        val changed = time != lastHeadTime
        val skip = changed && history.canHold(pose, eye, abs(time - lastSkinnedTime))
        val needBodySkin = time != lastSkinnedTime && !skip
        val interactiveNow = interactiveBoost > 0.004f || gazeActive
        if (!changed && !needBodySkin && !interactiveNow && !lastInteractiveActive) return
        lastHeadTime = time
        lastInteractiveActive = interactiveNow

        if (needBodySkin) {
            lastSkinnedTime = time
            history.record(pose)
            // 1) Evaluate smooth Catmull-Rom spine from 48 exact baked knots
            pose.evaluateSpine(nSegs, spC, spT, spN, spB, spR)

            // Bulk write only the dynamic stream. UV and colours stay resident.
            if (BuildConfig.DEBUG) skinUploads++
            run {
                var off = 0
                for (i in 0..nSegs) {
                    val k = i * 3
                    val cx = spC[k]; val cy = spC[k + 1]; val cz = spC[k + 2]
                    val tx = spT[k]; val ty = spT[k + 1]; val tz = spT[k + 2]
                    val ux = spN[k]; val uy = spN[k + 1]; val uz = spN[k + 2]
                    val bx = spB[k]; val by = spB[k + 1]; val bz = spB[k + 2]
                    spR[i] *= DragonDetail.mantle(bodyLen * i / nSegs)
                    val r = spR[i]
                    for (j in 0..nRad) {
                        val c = ringCos[j]; val s = ringSin[j]; val wy = ringWy[j]
                        val dx = c * bx + s * ux * wy
                        val dy = c * by + s * uy * wy
                        val dz = c * bz + s * uz * wy
                        skin[off++] = cx + dx * r
                        skin[off++] = cy + dy * r
                        skin[off++] = cz + dz * r
                        skin[off++] = ringNX[j] * bx + ringNY[j] * ux
                        skin[off++] = ringNX[j] * by + ringNY[j] * uy
                        skin[off++] = ringNX[j] * bz + ringNY[j] * uz
                        skin[off++] = tx
                        skin[off++] = ty
                        skin[off++] = tz
                        skin[off++] = -1f
                    }
                }
                bodyMesh.updateRawMeshVertexBuffer(0) { dst ->
                    dst.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(skin)
                    true
                }
            }
        }

        // 3) Head root pose + hinged jaw + roaring throat glow + eyelids + flaring frills
        val hVisible = pose.headScale > 0.025f
        if (headRoot.selfEnabled != hVisible) headRoot.enabled = hVisible
        if (hVisible) {
            headRoot.transform().apply {
                setPosition(pose.headPos.sdk())
                setQuaternion(pose.headQuat.sdk())
                val sc = pose.headScale
                if (sc != lastHeadScale) {
                    scaleVector = Vector3(sc, sc, sc)
                    lastHeadScale = sc
                }
            }
            jawRoot.transform().setQuaternion(Quat.fromAxisAngle(Vec3.RIGHT, pose.jaw * 0.66f).sdk())

            val snarl = clamp(max(pose.charge, 0.55f * pose.roar), 0f, 1f)
            val shut = clamp(pose.lid, 0f, 1f)
            val upPitch = lerp(-0.39f + 0.12f * snarl, 0.16f, shut)
            val loPitch = lerp(0.30f - 0.055f * snarl, -0.09f, shut)
            if (upPitch != lastUpperPitch) {
                val upQ = Quat.fromAxisAngle(Vec3.RIGHT, upPitch).sdk()
                lidLUpper.transform().setQuaternion(upQ)
                lidRUpper.transform().setQuaternion(upQ)
                lastUpperPitch = upPitch
            }
            if (loPitch != lastLowerPitch) {
                val loQ = Quat.fromAxisAngle(Vec3.RIGHT, loPitch).sdk()
                lidLLower.transform().setQuaternion(loQ)
                lidRLower.transform().setQuaternion(loQ)
                lastLowerPitch = loPitch
            }

            val flow = sm(3f, 26f, pose.speed)
            val flare = 0.62f + 0.45f * snarl + 0.05f * sin(wallTime * 2.3f) - 0.16f * flow
            frillRRoot.transform().setQuaternion(Quat.fromYaw(-flare).sdk())
            frillLRoot.transform().setQuaternion(Quat.fromYaw(flare).sdk())

            // Dirty-checked molten/glacial throat furnace + jaw-closed culling + breathing scale emissive
            val fire = max(pose.roar, pose.breath)
            val showThroat = pose.jaw > 0.04f || fire > 0.05f || pose.charge > 0.10f
            if (throatEntity.selfEnabled != showThroat) throatEntity.enabled = showThroat
            val flicker = 0.92f + 0.12f * sin(wallTime * 19f + if (isRed) 0f else 1.3f)
            val furnacePower = clamp(0.18f + 1.55f * fire + 1.05f * pose.charge, 0.18f, 2.25f) * flicker
            if (showThroat && (abs(furnacePower - lastFireVal) > 0.03f || abs(pose.charge - lastChargeVal) > 0.025f)) {
                lastFireVal = furnacePower
                lastChargeVal = pose.charge
                if (isRed) {
                    throatMat.setBaseColor(
                        Color4(
                            clamp(1.15f * furnacePower, 0f, 2.6f),
                            clamp(0.95f * furnacePower, 0f, 2.2f),
                            clamp(0.72f * furnacePower, 0f, 1.8f),
                            1f,
                        ),
                    )
                } else {
                    throatMat.setBaseColor(
                        Color4(
                            clamp(0.86f * furnacePower, 0f, 2.2f),
                            clamp(1.02f * furnacePower, 0f, 2.4f),
                            clamp(1.18f * furnacePower, 0f, 2.6f),
                            1f,
                        ),
                    )
                }
            }

            // Living scale breathing shimmer + roar/charge/breath emissive surge across body, head, jaw, mane & frills!
            val breathShimmer = 0.08f * sin(wallTime * 2.4f + if (isRed) 0f else 1.7f)
            val glowTotal = pose.glow + 0.62f * pose.charge + 0.45f * pose.breath + breathShimmer
            if (abs(glowTotal - lastGlowVal) > 0.025f) {
                lastGlowVal = glowTotal
                val em = (1.0f + 2.4f * glowTotal).coerceAtLeast(0.85f)
                val maneEm = (1.0f + 1.6f * glowTotal).coerceAtLeast(0.85f)
                if (isRed) {
                    bodyMat.setEmissiveColor(Color4(0.26f * em, 0.09f * em, 0.02f * em, 1f))
                    headMat.setEmissiveColor(Color4(0.22f * em, 0.08f * em, 0.02f * em, 1f))
                    jawMat.setEmissiveColor(Color4(0.20f * em, 0.07f * em, 0.02f * em, 1f))
                    maneMat.setEmissiveColor(Color4(0.52f * maneEm, 0.24f * maneEm, 0.06f * maneEm, 1f))
                    frillMat.setEmissiveColor(Color4(0.40f * maneEm, 0.16f * maneEm, 0.04f * maneEm, 1f))
                } else {
                    bodyMat.setEmissiveColor(Color4(0.24f * em, 0.44f * em, 0.78f * em, 1f))
                    headMat.setEmissiveColor(Color4(0.24f * em, 0.44f * em, 0.76f * em, 1f))
                    jawMat.setEmissiveColor(Color4(0.20f * em, 0.38f * em, 0.68f * em, 1f))
                    maneMat.setEmissiveColor(Color4(0.24f * maneEm, 0.40f * maneEm, 0.58f * maneEm, 1f))
                    frillMat.setEmissiveColor(Color4(0.20f * maneEm, 0.36f * maneEm, 0.52f * maneEm, 1f))
                }
            }
        }

        if (needBodySkin) {
            // 4) Articulated 4 talon legs
            for (li in 0 until 4) {
                val lp = pose.legs[li]
                val le = legEntities[li]
                val lShow = lp.scale > 0.02f
                if (le.selfEnabled != lShow) le.enabled = lShow
                if (lShow) {
                    le.transform().apply {
                        setPosition(lp.pos.sdk())
                        setQuaternion(lp.quat.sdk())
                        if (lp.scale != lastLegScale[li]) {
                            scaleVector = Vector3(lp.scale, lp.scale, lp.scale)
                            lastLegScale[li] = lp.scale
                        }
                    }
                }
            }

            // 5) Single buffer update for ALL dorsal crest & tail plume locks!
            updateCrestMesh()
        }

        // 6) Flowing golden/silver whiskers anchored to snout
        if (hVisible && (needBodySkin || interactiveNow)) updateWhiskers(wallTime)

        // 7) Traveling dorsal-neck charging energy flow (runs even while paused when charging!)
        updateChargeSpine(pose, wallTime)
    }

    private fun updateChargeSpine(pose: DragonPose, wallTime: Float) {
        val power = clamp(pose.charge * 1.15f + pose.breath * 0.85f, 0f, 1.35f)
        val show = power > 0.04f && !lastSkinnedTime.isNaN()
        if (chargeSpineEntity.selfEnabled != show) chargeSpineEntity.enabled = show
        if (!show) {
            lastChargeRibbonVal = 0f
            return
        }
        val pulse = (0.78f + 0.22f * sin(wallTime * 16f)) * power
        if (abs(pulse - lastChargeRibbonVal) > 0.03f) {
            lastChargeRibbonVal = pulse
            if (isRed) {
                chargeSpineMat.setBaseColor(Color4(1.35f * pulse, 0.68f * pulse, 0.16f * pulse, 1f))
            } else {
                chargeSpineMat.setBaseColor(Color4(0.55f * pulse, 0.96f * pulse, 1.40f * pulse, 1f))
            }
        }
        val segs = min(chargeSegCount, nSegs)
        val scroll = wallTime * 4.2f
        chargeSpineMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (i in 0..segs) {
                val k = i * 3
                val f = i.toFloat() / segs
                val cx = spC[k]; val cy = spC[k + 1]; val cz = spC[k + 2]
                val nx = spN[k]; val ny = spN[k + 1]; val nz = spN[k + 2]
                val bx = spB[k]; val by = spB[k + 1]; val bz = spB[k + 2]
                val r = spR[i]
                // Taper smoothly at throat entry & mid-back end
                val env = sm(0.0f, 0.14f, f) * (1f - sm(0.68f, 1.0f, f))
                val hw = (0.85f + r * 0.42f) * (0.55f + 0.45f * env) * scaleK
                val px = cx + nx * (r * 1.12f)
                val py = cy + ny * (r * 1.12f)
                val pz = cz + nz * (r * 1.12f)
                // Traveling wave surging from mid-back (f=1) forward to dragon throat (f=0)
                val wave = 0.52f + 0.48f * sin(f * 10.5f + scroll)
                val lum = clamp(env * wave * 1.15f, 0f, 1f)
                val col = packVertexColorRgba(lum, lum, lum, 1f)
                dst.putFloat(off, px - bx * hw); dst.putFloat(off + 4, py - by * hw); dst.putFloat(off + 8, pz - bz * hw)
                dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz)
                dst.putInt(off + 24, col)
                off += 28
                dst.putFloat(off, px + bx * hw); dst.putFloat(off + 4, py + by * hw); dst.putFloat(off + 8, pz + bz * hw)
                dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz)
                dst.putInt(off + 24, col)
                off += 28
            }
            true
        }
    }

    private fun updateCrestMesh() {
        crestMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (spec in crestSpecs) {
                val fi = spec.frac * nSegs
                val i0 = min(nSegs - 1, fi.toInt().coerceAtLeast(0))
                val i1 = i0 + 1
                val u = fi - i0
                val k0 = i0 * 3; val k1 = i1 * 3
                val cx = lerp(spC[k0], spC[k1], u); val cy = lerp(spC[k0 + 1], spC[k1 + 1], u); val cz = lerp(spC[k0 + 2], spC[k1 + 2], u)
                val tx = lerp(spT[k0], spT[k1], u); val ty = lerp(spT[k0 + 1], spT[k1 + 1], u); val tz = lerp(spT[k0 + 2], spT[k1 + 2], u)
                val ux = lerp(spN[k0], spN[k1], u); val uy = lerp(spN[k0 + 1], spN[k1 + 1], u); val uz = lerp(spN[k0 + 2], spN[k1 + 2], u)
                val bx = lerp(spB[k0], spB[k1], u); val by = lerp(spB[k0 + 1], spB[k1 + 1], u); val bz = lerp(spB[k0 + 2], spB[k1 + 2], u)
                val r = lerp(spR[i0], spR[i1], u)

                val cp = cos(spec.phi); val sp = sin(spec.phi)
                var ox = bx * cp + ux * sp; var oy = by * cp + uy * sp; var oz = bz * cp + uz * sp
                val ol = sqrt(ox * ox + oy * oy + oz * oz).coerceAtLeast(1e-5f)
                ox /= ol; oy /= ol; oz /= ol

                val px = cx + ox * (r * 0.90f); val py = cy + oy * (r * 0.90f); val pz = cz + oz * (r * 0.90f)
                // Sweep direction: outward + combed back along tail-ward tangent
                var gx = ox + tx * spec.lean; var gy = oy + ty * spec.lean; var gz = oz + tz * spec.lean
                val gl = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-5f)
                gx /= gl; gy /= gl; gz /= gl

                val scaleFade = if (r < 0.05f) 0f else 1f
                val hw = spec.width * (0.45f + r * 0.16f) * scaleFade
                val hl = spec.len * (0.35f + 0.65f * min(1f, r / 1.2f)) * scaleFade
                val tipX = px + gx * hl; val tipY = py + gy * hl; val tipZ = pz + gz * hl

                // Two crossed quads per clump: Plane A spans along B (sideways), Plane B spans along T (fore-aft)
                // Slot 0 holds only dynamic POS(12B) + NOR(12B) = 24B/v; UV0 + white COLOR stay static in Slot 1!
                fun writeQuad(sx: Float, sy: Float, sz: Float, nx: Float, ny: Float, nz: Float) {
                    dst.putFloat(off, px - sx * hw); dst.putFloat(off + 4, py - sy * hw); dst.putFloat(off + 8, pz - sz * hw)
                    dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz); off += 24
                    dst.putFloat(off, px + sx * hw); dst.putFloat(off + 4, py + sy * hw); dst.putFloat(off + 8, pz + sz * hw)
                    dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz); off += 24
                    dst.putFloat(off, tipX - sx * hw * 0.16f); dst.putFloat(off + 4, tipY - sy * hw * 0.55f); dst.putFloat(off + 8, tipZ - sz * hw * 0.55f)
                    dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz); off += 24
                    dst.putFloat(off, tipX + sx * hw * 0.55f); dst.putFloat(off + 4, tipY + sy * hw * 0.55f); dst.putFloat(off + 8, tipZ + sz * hw * 0.55f)
                    dst.putFloat(off + 12, nx); dst.putFloat(off + 16, ny); dst.putFloat(off + 20, nz); off += 24
                }
                writeQuad(bx, by, bz, ox, oy, oz)
                writeQuad(tx, ty, tz, bx, by, bz)
            }
            true
        }
    }

    private fun updateWhiskers(time: Float) {
        for (i in whiskers.indices) {
            whiskers[i].bend(time)
            whiskerMeshes[i].updateRawMeshVertexBuffer(0) { dst ->
                dst.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(whiskers[i].vertices)
                true
            }
        }
    }

    companion object {
        private fun createDynamicBodyMesh(nSegs: Int, nRad: Int, bodyLen: Float, name: String): MeshResource {
            val nv = (nSegs + 1) * (nRad + 1)
            val ni = nSegs * nRad * 6
            // Slot 1: static UV0 (8B) + explicit pure-white COLOR UBYTE4 (4B) = 12B/v
            val staticBytes = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN)
            val idxBytes = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
            val tileMeters = 8.96f
            for (i in 0..nSegs) {
                val u = (i.toFloat() / nSegs) * (bodyLen / tileMeters)
                for (j in 0..nRad) {
                    val v = j.toFloat() / nRad
                    staticBytes.putFloat(u).putFloat(v).putInt(-1)
                }
            }
            val row = nRad + 1
            for (i in 0 until nSegs) {
                for (j in 0 until nRad) {
                    val p0 = i * row + j
                    val p1 = p0 + row
                    idxBytes.putShort(p0.toShort()).putShort(p1.toShort()).putShort((p0 + 1).toShort())
                    idxBytes.putShort((p0 + 1).toShort()).putShort(p1.toShort()).putShort((p1 + 1).toShort())
                }
            }
            return RawMeshDescriptorBuilder().use { b ->
                b.isDynamic(true)
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 40))
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 12))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.TANGENT, MeshVertexAttributeType.FLOAT4, false, 24, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 8, 1))
                    .vertexCount(nv)
                    .indexCount(ni)
                    .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                    .boundingBox(BoundingBox(Vector3(0f, 55f, -30f), Vector3(260f, 260f, 260f)))
                    .addSubMesh(0, ni, 0, name)
                    .build()
                    .use { desc ->
                        RawMesh.create(desc).use { raw ->
                            raw.populateVertexBuffer(0) { dst ->
                                var off = 0
                                for (k in 0 until nv) {
                                    dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                                    dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 1f); dst.putFloat(off + 20, 0f)
                                    dst.putFloat(off + 24, 0f); dst.putFloat(off + 28, 0f); dst.putFloat(off + 32, -1f); dst.putFloat(off + 36, -1f)
                                    off += 40
                                }
                                true
                            }
                            raw.populateVertexBuffer(1) { dst ->
                                dst.position(0)
                                dst.put(staticBytes.array())
                                true
                            }
                            raw.populateIndicesBuffer { dst ->
                                dst.position(0)
                                dst.put(idxBytes.array())
                                true
                            }
                            MeshResource.createWithRawMesh(raw, name)
                        }
                    }
            }
        }

        private fun createDynamicCrestMesh(numClumps: Int, name: String): MeshResource {
            val nv = numClumps * 8 // 2 crossed quads * 4 verts
            val ni = numClumps * 12 // 2 quads * 6 indices
            val staticBytes = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN)
            val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (q in 0 until numClumps * 2) {
                staticBytes.putFloat(0f).putFloat(0f).putInt(-1)
                staticBytes.putFloat(1f).putFloat(0f).putInt(-1)
                staticBytes.putFloat(0f).putFloat(1f).putInt(-1)
                staticBytes.putFloat(1f).putFloat(1f).putInt(-1)
                val a = q * 4
                idx.putShort(a.toShort()).putShort((a + 1).toShort()).putShort((a + 2).toShort())
                idx.putShort((a + 1).toShort()).putShort((a + 3).toShort()).putShort((a + 2).toShort())
            }
            return RawMeshDescriptorBuilder().use { b ->
                b.isDynamic(true)
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 24))
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 12))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 8, 1))
                    .vertexCount(nv)
                    .indexCount(ni)
                    .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                    .boundingBox(BoundingBox(Vector3(0f, 55f, -30f), Vector3(260f, 260f, 260f)))
                    .addSubMesh(0, ni, 0, name)
                    .build()
                    .use { desc ->
                        RawMesh.create(desc).use { raw ->
                            raw.populateVertexBuffer(0) { dst ->
                                var off = 0
                                for (k in 0 until nv) {
                                    dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                                    dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 1f); dst.putFloat(off + 20, 0f)
                                    off += 24
                                }
                                true
                            }
                            raw.populateVertexBuffer(1) { dst ->
                                dst.position(0)
                                dst.put(staticBytes.array())
                                true
                            }
                            raw.populateIndicesBuffer { dst ->
                                dst.position(0)
                                dst.put(idx.array())
                                true
                            }
                            MeshResource.createWithRawMesh(raw, name)
                        }
                    }
            }
        }

        private fun createDynamicChargeRibbonMesh(nSeg: Int, name: String): MeshResource {
            val nv = (nSeg + 1) * 2
            val ni = nSeg * 6
            val uvBytes = ByteBuffer.allocate(nv * 8).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0..nSeg) {
                val f = (i.toFloat() / nSeg) * 2.2f
                uvBytes.putFloat(0f).putFloat(f)
                uvBytes.putFloat(1f).putFloat(f)
            }
            val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until nSeg) {
                val a = i * 2; val b = a + 1; val c = a + 2; val d = a + 3
                idx.putShort(a.toShort()).putShort(b.toShort()).putShort(c.toShort())
                idx.putShort(b.toShort()).putShort(d.toShort()).putShort(c.toShort())
            }
            return RawMeshDescriptorBuilder().use { b ->
                b.isDynamic(true)
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 28))
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 8))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 24, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
                    .vertexCount(nv)
                    .indexCount(ni)
                    .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                    .boundingBox(BoundingBox(Vector3(0f, 55f, -20f), Vector3(260f, 260f, 260f)))
                    .addSubMesh(0, ni, 0, name)
                    .build()
                    .use { desc ->
                        RawMesh.create(desc).use { raw ->
                            raw.populateVertexBuffer(0) { dst ->
                                var off = 0
                                for (k in 0 until nv) {
                                    dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                                    dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 1f); dst.putFloat(off + 20, 0f)
                                    dst.putInt(off + 24, 0)
                                    off += 28
                                }
                                true
                            }
                            raw.populateVertexBuffer(1) { dst ->
                                dst.position(0)
                                dst.put(uvBytes.array())
                                true
                            }
                            raw.populateIndicesBuffer { dst ->
                                dst.position(0)
                                dst.put(idx.array())
                                true
                            }
                            MeshResource.createWithRawMesh(raw, name)
                        }
                    }
            }
        }

        private fun createDynamicWhiskerMesh(nSeg: Int, name: String): MeshResource {
            val sides = Whisker.SIDES
            val nv = (nSeg + 1) * sides
            val ni = nSeg * sides * 6
            val staticBytes = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN)
            val idx = ByteBuffer.allocate(ni * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0..nSeg) {
                for (j in 0 until sides) {
                    staticBytes.putFloat(j.toFloat() / sides).putFloat(i.toFloat() / nSeg).putInt(-1)
                    if (i == nSeg) continue
                    val a = i * sides + j
                    val b = i * sides + (j + 1) % sides
                    idx.putShort(a.toShort()).putShort(b.toShort()).putShort((a + sides).toShort())
                    idx.putShort(b.toShort()).putShort((b + sides).toShort()).putShort((a + sides).toShort())
                }
            }
            return RawMeshDescriptorBuilder().use { b ->
                b.isDynamic(true)
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 0, baseOffset = 0, stride = 24))
                    .streamLayout(RawMeshStreamLayout(bufferSlot = 1, baseOffset = 0, stride = 12))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 0, 1))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 8, 1))
                    .vertexCount(nv)
                    .indexCount(ni)
                    .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                    .boundingBox(BoundingBox(Vector3(0f, 55f, -20f), Vector3(260f, 260f, 260f)))
                    .addSubMesh(0, ni, 0, name)
                    .build()
                    .use { desc ->
                        RawMesh.create(desc).use { raw ->
                            raw.populateVertexBuffer(0) { dst ->
                                var off = 0
                                for (k in 0 until nv) {
                                    dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                                    dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 1f); dst.putFloat(off + 20, 0f)
                                    off += 24
                                }
                                true
                            }
                            raw.populateVertexBuffer(1) { dst ->
                                dst.position(0)
                                dst.put(staticBytes.array())
                                true
                            }
                            raw.populateIndicesBuffer { dst ->
                                dst.position(0)
                                dst.put(idx.array())
                                true
                            }
                            MeshResource.createWithRawMesh(raw, name)
                        }
                    }
            }
        }
    }
}
