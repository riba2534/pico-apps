package com.riba2534.crimsonloong.render

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.PointLightComponent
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
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.riba2534.crimsonloong.core.AmbientWonderChoreography
import com.riba2534.crimsonloong.core.AtmosphereState
import com.riba2534.crimsonloong.core.PearlTrial
import com.riba2534.crimsonloong.core.PearlEnding
import com.riba2534.crimsonloong.core.BoltSegmentSample
import com.riba2534.crimsonloong.core.CraneSample
import com.riba2534.crimsonloong.core.DragonPearlState
import com.riba2534.crimsonloong.core.DragonPose
import com.riba2534.crimsonloong.core.DuelLightRange
import com.riba2534.crimsonloong.core.EffectCard
import com.riba2534.crimsonloong.core.FilmAnchors
import com.riba2534.crimsonloong.core.FilmBeats
import com.riba2534.crimsonloong.core.FilmTimeline
import com.riba2534.crimsonloong.core.GlowMoteSample
import com.riba2534.crimsonloong.core.LightningMiracleState
import com.riba2534.crimsonloong.core.NearLeafSample
import com.riba2534.crimsonloong.core.Quat
import com.riba2534.crimsonloong.core.RainStreakSample
import com.riba2534.crimsonloong.core.RoarMiracleState
import com.riba2534.crimsonloong.core.Vec3
import com.riba2534.crimsonloong.core.clamp
import com.riba2534.crimsonloong.core.lerp
import com.riba2534.crimsonloong.core.pulse
import com.riba2534.crimsonloong.core.sm
import com.riba2534.crimsonloong.core.win
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Cinema-grade real-time spatial VFX & 360° living-world controller driving:
 * - 3-layer coaxial UV-scrolling & counter-rotating volumetric Fire & Frost Breath + muzzle flare + directional sparks
 * - 2-entity dynamic multi-branch Forked Lightning (10-seg jagged trunk + 4 branches + clash side-arcs + plasma sheath)
 * - 6-layer Supernova Beam Clash core (incandescent nucleus + radial glow + fire/frost vortex + dual 8-point starbursts + 3D rings + clash burst sparks)
 * - 22-layer Chinese ink-wash mountain cloud ribbons & continuous waterfall spray mist
 * - 18 soaring oriental White Cranes (`丹顶鹤`, 1 draw call, dusk-active & storm-retreating)
 * - 160 camera-wrapped 3D slanted storm rain streaks (1 draw call, storm-gated & lightning-lit)
 * - 32 near-field tumbling crimson maple leaves, 48 floating golden motes/embers & 48 dual-dragon ambient aura sparks
 * - Story lake splash, ascending celestial Dragon Pearl & interactive 6DoF Crimson Dragon Pearl (0 extra PointLights)
 */
class VfxSystem(
    parent: Entity,
    matFactory: PbrMaterialFactory,
) {
    val root: Entity = Entity().apply { setName("vfx_root") }

    // ---- 1) 3-Layer Coaxial Swirling Crimson Fire Breath ----
    private val fireRoot: Entity
    private val fireCoreEntity: Entity
    private val fireMidEntity: Entity
    private val fireOuterEntity: Entity
    private val fireMuzzleEntity: Entity
    private val fireCoreSleeve: ScrollingJetSleeve
    private val fireOuterSleeve: ScrollingJetSleeve
    private val fireCoreMat: UnlitMaterial
    private val fireMidMat: UnlitMaterial
    private val fireOuterMat: UnlitMaterial
    private val fireMuzzleMat: UnlitMaterial
    private val fireLight: PointLightComponent
    private val fireLightEntity: Entity
    private val emberParticles: ParticleComponent
    private val emberEntity: Entity

    // ---- 2) 3-Layer Coaxial Swirling White Frost-Lightning Breath ----
    private val frostRoot: Entity
    private val frostCoreEntity: Entity
    private val frostMidEntity: Entity
    private val frostOuterEntity: Entity
    private val frostMuzzleEntity: Entity
    private val frostCoreSleeve: ScrollingJetSleeve
    private val frostOuterSleeve: ScrollingJetSleeve
    private val frostCoreMat: UnlitMaterial
    private val frostMidMat: UnlitMaterial
    private val frostOuterMat: UnlitMaterial
    private val frostMuzzleMat: UnlitMaterial
    private val frostLight: PointLightComponent
    private val frostLightEntity: Entity
    private val frostParticles: ParticleComponent
    private val frostParticleEntity: Entity

    // ---- 3) 2-Entity Dynamic Multi-Branch Forked Lightning (Main + 4 Forks + 2 Clash Side-Arcs) ----
    private val boltCoreMesh: MeshResource
    private val boltGlowMesh: MeshResource
    private val boltCoreEntity: Entity
    private val boltGlowEntity: Entity
    private val boltGlowMat: UnlitMaterial
    private val boltSegScratch = Array(AmbientWonderChoreography.BOLT_MAX_SEGMENTS) { BoltSegmentSample() }

    // ---- 4) 6-Layer Cinema Supernova Beam Clash Core + Clash Burst Sparks + Shockwave Ring ----
    private val clashOrb: Entity
    private val clashGlowQuad: Entity
    private val clashVortexQuad: Entity
    private val clashStarWarm: Entity
    private val clashStarFrost: Entity
    private val clashRingA: Entity
    private val clashRingB: Entity
    private val clashGlowMat: UnlitMaterial
    private val clashVortexMat: UnlitMaterial
    private val clashStarWarmMat: UnlitMaterial
    private val clashStarFrostMat: UnlitMaterial
    private val clashRingMat: UnlitMaterial
    private val clashSparks: ParticleComponent
    private val clashSparksEntity: Entity
    private val shockRing: Entity
    private val shockRingMat: UnlitMaterial

    // ---- 5) Lake Splash Crown & Continuous Waterfall Plunge Spray ----
    private val splashCrown: Entity
    private val splashMat: UnlitMaterial
    private val splashParticles: ParticleComponent
    private val splashParticleEntity: Entity

    // ---- 6) Ascending Story Dragon Pearl & Interactive 6DoF Crimson Dragon Pearl ----
    private val pearlRoot: Entity
    private val pearlCoreMat: UnlitMaterial
    private val pearlAuraMat: UnlitMaterial
    private val pearlLight: PointLightComponent
    private val pearlLightEntity: Entity
    private val pearlParticles: ParticleComponent

    private val userPearlRoot: Entity
    private val userPearlRingA: Entity
    private val userPearlRingB: Entity
    private val userPearlRipple: Entity
    private val userPearlHaloMat: UnlitMaterial
    private val userPearlRingMat: UnlitMaterial
    private val userPearlRippleMat: UnlitMaterial
    private val userPearlTrail: ParticleComponent

    // ---- 7) 22-Layer Chinese Ink-Wash Mountain Cloud Ribbons ----
    private data class MistCloud(
        val entity: Entity,
        val basePos: Vec3,
        val baseScale: Vec3,
        val yawRad: Float,
        val driftSpeed: Float,
        val phase: Float,
        val ampX: Float,
    )
    private val mistClouds = ArrayList<MistCloud>()
    private val mistMat: UnlitMaterial

    // ---- 8) 360° Living World Batched Wonders (Zero-GC Fixed Pools, 1 Draw Call Each!) ----
    private val craneMesh: MeshResource
    private val craneEntity: Entity
    private val craneSamples = Array(AmbientWonderChoreography.CRANE_COUNT) { CraneSample() }

    private val rainMesh: MeshResource
    private val rainEntity: Entity
    private val rainMat: UnlitMaterial
    private val rainSamples = Array(AmbientWonderChoreography.RAIN_STREAK_COUNT) { RainStreakSample() }

    private val nearLeafMesh: MeshResource
    private val nearLeafEntity: Entity
    private val nearLeafMat: UnlitMaterial
    private val nearLeafSamples = Array(AmbientWonderChoreography.NEAR_LEAF_COUNT) { NearLeafSample() }

    private val nearMoteMesh: MeshResource
    private val nearMoteEntity: Entity
    private val nearMoteSamples = Array(AmbientWonderChoreography.NEAR_MOTE_COUNT) { GlowMoteSample() }

    private val dragonAuraMesh: MeshResource
    private val dragonAuraEntity: Entity
    private val dragonAuraSamples = Array(AmbientWonderChoreography.DRAGON_AURA_TOTAL) { GlowMoteSample() }

    // Valley-wide maple leaf stream
    private val leafParticles: ParticleComponent

    // Dirty-checking & frame-pacing caches to keep SpatialPack IPC lean
    private var lastFireTint = -1f
    private var lastFrostTint = -1f
    private var lastFireScrollTime = Float.NaN
    private var lastFrostScrollTime = Float.NaN
    private var lastBoltGlow = -1f
    private var lastOrbTint = -1f
    private var lastRingAlpha = -1f
    private var lastSplashAlpha = -1f
    private var lastMistStorm = -1f
    private var lastMistWallTime = Float.NaN
    private var lastCraneWallTime = Float.NaN
    private var lastNearWallTime = Float.NaN
    private var lastRainFlash = -1f
    private var lastFireLightInt = -1f
    private var lastFrostLightInt = -1f
    private var lightRange = DuelLightRange.FULL
    private var lastPearlLightInt = -1f
    private var lastEmberEmit = false
    private var lastFrostEmit = false
    private var lastClashSparkEmit = false
    private var lastSplashEmit = false
    private var lastPearlEmit = false
    private var lastUserPearlEmit = false
    private var lastEnding: PearlEnding? = null
    private var lastCue = false
    private var lastUserPearlAlpha = -1f
    private var lastUserRippleAlpha = -1f

    init {
        parent.addChild(root)

        // Procedural high-artistry VFX textures (all verified offline via WonderVisualsTest!)
        val supernovaCoreTex = matFactory.procedural("supernova_core")
        val starburstTex = matFactory.procedural("supernova_starburst")
        val plasmaVortexTex = matFactory.procedural("plasma_vortex")
        val flameScrollTex = matFactory.procedural("flame_scroll")
        val flamePlumeTex = matFactory.procedural("flame_plume")
        val frostScrollTex = matFactory.procedural("frost_scroll")
        val frostPlumeTex = matFactory.procedural("frost_plume")
        val inkMistTex = matFactory.procedural("ink_mist")
        val lanternHaloTex = matFactory.procedural("lantern_halo")
        val rainStreakTex = matFactory.procedural("rain_streak")
        val leafTex = matFactory.loadTexture("textures/flora_leaf_single.png", linearData = false)

        val splashCone = matFactory.track(BinaryMeshLoader.createJetConeZ(1.05f, 5.2f, 1.0f, 18, 6, "vfx_splash_cone"))
        val sphereMesh = matFactory.track(BinaryMeshLoader.createEyeSphere(1.0f, 14, 20, "vfx_sphere"))
        val glowMesh = matFactory.track(BinaryMeshLoader.createEffectCard(EffectCard.GLOW, "vfx_glow"))
        val mistMesh = matFactory.track(BinaryMeshLoader.createEffectCard(EffectCard.MIST, "vfx_mist"))
        val ringMesh = matFactory.track(BinaryMeshLoader.createRingXY(0.68f, 1.0f, 40, "vfx_ring"))

        // ---- 1) 3-Layer Coaxial Counter-Rotating Crimson Fire Breath ----
        fireCoreSleeve = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 0.42f, r1 = 2.05f, length = 1.0f, radialSegs = 14, axialSegs = 8,
            name = "vfx_fire_core", fadeEndsRgb = true, billowAmp = 0.06f, uRepeat = 1f,
        ).also { matFactory.track(it.mesh) }
        val fireMidMesh = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 0.85f, r1 = 3.85f, length = 1.0f, radialSegs = 18, axialSegs = 10,
            name = "vfx_fire_mid", fadeEndsRgb = false, billowAmp = 0.11f, uRepeat = 2f,
        ).mesh.also { matFactory.track(it) }
        fireOuterSleeve = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 1.15f, r1 = 5.35f, length = 1.0f, radialSegs = 18, axialSegs = 10,
            name = "vfx_fire_outer", fadeEndsRgb = true, billowAmp = 0.14f, uRepeat = 2f,
        ).also { matFactory.track(it.mesh) }

        fireCoreMat = matFactory.createUnlitWithTexture(
            texture = flameScrollTex,
            baseColor = Color4(1.45f, 1.18f, 0.62f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        fireMidMat = matFactory.createUnlitWithTexture(
            texture = flamePlumeTex,
            baseColor = Color4(1.15f, 0.72f, 0.34f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
            opacity = 0.82f,
        )
        fireOuterMat = matFactory.createUnlitWithTexture(
            texture = flameScrollTex,
            baseColor = Color4(1.15f, 0.38f, 0.08f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        fireMuzzleMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(1.25f, 0.76f, 0.28f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        fireCoreEntity = ModelEntity(fireCoreSleeve.mesh, fireCoreMat).apply { setName("fireCore") }
        fireMidEntity = ModelEntity(fireMidMesh, fireMidMat).apply { setName("fireMid") }
        fireOuterEntity = ModelEntity(fireOuterSleeve.mesh, fireOuterMat).apply { setName("fireOuter") }
        fireRoot = Entity().apply {
            setName("vfx_fire_breath")
            enabled = false
            addChild(fireOuterEntity)
            addChild(fireMidEntity)
            addChild(fireCoreEntity)
        }
        root.addChild(fireRoot)
        fireMuzzleEntity = ModelEntity(glowMesh, fireMuzzleMat).apply {
            setName("vfx_fire_muzzle")
            enabled = false
        }
        root.addChild(fireMuzzleEntity)

        fireLight = PointLightComponent(Color4(1.0f, 0.48f, 0.12f, 1f), 0f, lightRange.fire)
        fireLightEntity = Entity().apply { setName("vfx_fire_light"); components.set(fireLight); enabled = false }
        root.addChild(fireLightEntity)

        emberParticles = ParticleComponent()
        emberEntity = Entity().apply {
            setName("vfx_embers")
            components.set(emberParticles)
            configureEmbers(emberParticles)
        }
        root.addChild(emberEntity)

        // ---- 2) 3-Layer Coaxial Counter-Rotating White Frost-Lightning Breath ----
        frostCoreSleeve = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 0.40f, r1 = 1.95f, length = 1.0f, radialSegs = 14, axialSegs = 8,
            name = "vfx_frost_core", fadeEndsRgb = true, billowAmp = 0.06f, uRepeat = 1f,
        ).also { matFactory.track(it.mesh) }
        val frostMidMesh = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 0.80f, r1 = 3.60f, length = 1.0f, radialSegs = 18, axialSegs = 10,
            name = "vfx_frost_mid", fadeEndsRgb = false, billowAmp = 0.10f, uRepeat = 2f,
        ).mesh.also { matFactory.track(it) }
        frostOuterSleeve = BinaryMeshLoader.createDynamicScrollingJetConeZ(
            r0 = 1.08f, r1 = 4.95f, length = 1.0f, radialSegs = 18, axialSegs = 10,
            name = "vfx_frost_outer", fadeEndsRgb = true, billowAmp = 0.13f, uRepeat = 2f,
        ).also { matFactory.track(it.mesh) }

        frostCoreMat = matFactory.createUnlitWithTexture(
            texture = frostScrollTex,
            baseColor = Color4(1.15f, 1.42f, 1.65f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        frostMidMat = matFactory.createUnlitWithTexture(
            texture = frostPlumeTex,
            baseColor = Color4(0.70f, 1.04f, 1.25f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
            opacity = 0.82f,
        )
        frostOuterMat = matFactory.createUnlitWithTexture(
            texture = frostScrollTex,
            baseColor = Color4(0.32f, 0.78f, 1.35f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.BACK,
            depthWrite = false,
            applyToneMapping = false,
            repeat = true,
        )
        frostMuzzleMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(0.60f, 1.05f, 1.45f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        frostCoreEntity = ModelEntity(frostCoreSleeve.mesh, frostCoreMat).apply { setName("frostCore") }
        frostMidEntity = ModelEntity(frostMidMesh, frostMidMat).apply { setName("frostMid") }
        frostOuterEntity = ModelEntity(frostOuterSleeve.mesh, frostOuterMat).apply { setName("frostOuter") }
        frostRoot = Entity().apply {
            setName("vfx_frost_breath")
            enabled = false
            addChild(frostOuterEntity)
            addChild(frostMidEntity)
            addChild(frostCoreEntity)
        }
        root.addChild(frostRoot)
        frostMuzzleEntity = ModelEntity(glowMesh, frostMuzzleMat).apply {
            setName("vfx_frost_muzzle")
            enabled = false
        }
        root.addChild(frostMuzzleEntity)

        frostLight = PointLightComponent(Color4(0.45f, 0.80f, 1.0f, 1f), 0f, lightRange.frost)
        frostLightEntity = Entity().apply { setName("vfx_frost_light"); components.set(frostLight); enabled = false }
        root.addChild(frostLightEntity)

        frostParticles = ParticleComponent()
        frostParticleEntity = Entity().apply {
            setName("vfx_frost_sparks")
            components.set(frostParticles)
            configureFrostSparks(frostParticles)
        }
        root.addChild(frostParticleEntity)

        // ---- 3) 2-Entity Dynamic Multi-Branch Forked Lightning (Main + 4 Forks + Clash Arcs + Plasma Glow!) ----
        val boltMaxQuads = AmbientWonderChoreography.BOLT_MAX_SEGMENTS * 2 // 2 crossed quads per segment
        boltCoreMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(boltMaxQuads, "vfx_bolt_core_pool"))
        boltGlowMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(boltMaxQuads, "vfx_bolt_glow_pool"))
        val boltCoreMat = matFactory.createUnlit(
            baseColor = Color4(0.96f, 0.99f, 1.0f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = false,
        )
        boltGlowMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(0.42f, 0.78f, 1.35f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        boltCoreEntity = ModelEntity(boltCoreMesh, boltCoreMat).apply { setName("vfx_bolt_core"); enabled = false }
        boltGlowEntity = ModelEntity(boltGlowMesh, boltGlowMat).apply { setName("vfx_bolt_glow"); enabled = false }
        root.addChild(boltCoreEntity)
        root.addChild(boltGlowEntity)

        // ---- 4) 6-Layer Cinema Supernova Beam Clash Core + 360° Clash Sparks + Shockwave Ring ----
        val clashCoreMat = matFactory.createUnlit(
            baseColor = Color4(1.35f, 1.32f, 1.24f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = false,
        )
        clashGlowMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(1.25f, 0.96f, 0.56f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        clashVortexMat = matFactory.createUnlitWithTexture(
            texture = plasmaVortexTex,
            baseColor = Color4(1.15f, 1.10f, 1.18f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        clashStarWarmMat = matFactory.createUnlitWithTexture(
            texture = starburstTex,
            baseColor = Color4(1.30f, 0.72f, 0.24f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        clashStarFrostMat = matFactory.createUnlitWithTexture(
            texture = starburstTex,
            baseColor = Color4(0.45f, 0.94f, 1.40f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        clashRingMat = matFactory.createUnlitWithTexture(
            texture = plasmaVortexTex,
            baseColor = Color4(1.05f, 0.95f, 1.15f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        clashGlowQuad = ModelEntity(glowMesh, clashGlowMat).apply {
            setName("clashInnerGlow")
            transform().scaleVector = Vector3(2.25f, 2.25f, 1f)
        }
        clashVortexQuad = ModelEntity(glowMesh, clashVortexMat).apply {
            setName("clashPlasmaVortex")
            transform().scaleVector = Vector3(3.2f, 3.2f, 1f)
        }
        clashStarWarm = ModelEntity(glowMesh, clashStarWarmMat).apply {
            setName("clashStarWarm")
            transform().scaleVector = Vector3(4.2f, 4.2f, 1f)
        }
        clashStarFrost = ModelEntity(glowMesh, clashStarFrostMat).apply {
            setName("clashStarFrost")
            transform().scaleVector = Vector3(3.9f, 3.9f, 1f)
        }
        clashRingA = ModelEntity(ringMesh, clashRingMat).apply {
            setName("clashRingA")
            transform().scaleVector = Vector3(1.55f, 1.55f, 1.55f)
        }
        clashRingB = ModelEntity(ringMesh, clashRingMat).apply {
            setName("clashRingB")
            transform().scaleVector = Vector3(1.95f, 1.95f, 1.95f)
        }
        clashOrb = Entity().apply {
            setName("vfx_clash_orb")
            enabled = false
            // Tight blazing pinpoint core (0.22r instead of oversized 0.55r flat sphere!)
            addChild(ModelEntity(sphereMesh, clashCoreMat).apply {
                setName("clashCore")
                transform().scaleVector = Vector3(0.22f, 0.22f, 0.22f)
            })
            addChild(clashGlowQuad)
            addChild(clashVortexQuad)
            addChild(clashStarWarm)
            addChild(clashStarFrost)
            addChild(clashRingA)
            addChild(clashRingB)
        }
        root.addChild(clashOrb)

        clashSparks = ParticleComponent()
        clashSparksEntity = Entity().apply {
            setName("vfx_clash_sparks")
            components.set(clashSparks)
            configureClashSparks(clashSparks)
        }
        root.addChild(clashSparksEntity)

        shockRingMat = matFactory.createUnlitWithTexture(
            texture = frostScrollTex,
            baseColor = Color4(1.0f, 0.86f, 0.58f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            repeat = true,
        )
        shockRing = ModelEntity(ringMesh, shockRingMat).apply {
            setName("vfx_shock_ring")
            enabled = false
        }
        root.addChild(shockRing)

        // ---- 5) Lake Splash Crown & Continuous Waterfall Plunge Mist Spray ----
        splashMat = matFactory.createUnlit(
            texturePath = "textures/waterfall_foam.png",
            baseColor = Color4(0.86f, 0.95f, 1.0f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            opacity = 0.0f,
        )
        splashCrown = ModelEntity(splashCone, splashMat).apply {
            setName("vfx_splash_crown")
            enabled = false
        }
        root.addChild(splashCrown)

        splashParticles = ParticleComponent()
        splashParticleEntity = Entity().apply {
            setName("vfx_splash_spray")
            components.set(splashParticles)
            configureSplashSpray(splashParticles)
        }
        root.addChild(splashParticleEntity)

        // Continuous delicate waterfall plunge water-mist puffing off the sluice base
        val waterfallSpray = ParticleComponent()
        root.addChild(Entity().apply {
            setName("vfx_waterfall_spray")
            transform().setPosition(Vector3(0f, 1.4f, -4.6f))
            components.set(waterfallSpray)
            configureWaterfallSpray(waterfallSpray)
        })

        // ---- 6) Ascending Celestial Dragon Pearl & Interactive 6DoF Pearl ----
        pearlCoreMat = matFactory.createUnlit(
            baseColor = Color4(1.0f, 0.97f, 0.86f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.BACK,
        )
        pearlAuraMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(1.0f, 0.82f, 0.42f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
        )
        pearlLight = PointLightComponent(Color4(1.0f, 0.88f, 0.55f, 1f), 0f, 54f)
        pearlLightEntity = Entity().apply { setName("pearlLight"); components.set(pearlLight); enabled = false }
        root.addChild(pearlLightEntity)
        pearlParticles = ParticleComponent()
        pearlRoot = Entity().apply {
            setName("vfx_dragon_pearl")
            enabled = false
            addChild(ModelEntity(sphereMesh, pearlCoreMat).apply {
                setName("pearlCore")
                transform().scaleVector = Vector3(1.55f, 1.55f, 1.55f)
            })
            addChild(ModelEntity(glowMesh, pearlAuraMat).apply {
                setName("pearlHaloA")
                transform().scaleVector = Vector3(12f, 12f, 12f)
            })
            addChild(ModelEntity(glowMesh, pearlAuraMat).apply {
                setName("pearlHaloB")
                transform().setQuaternion(Quat.fromYaw(1.5708f).sdk())
                transform().scaleVector = Vector3(12f, 12f, 12f)
            })
            addChild(Entity().apply {
                setName("pearlDust")
                components.set(pearlParticles)
                configurePearlDust(pearlParticles)
            })
        }
        root.addChild(pearlRoot)

        userPearlHaloMat = matFactory.createUnlitWithTexture(
            texture = supernovaCoreTex,
            baseColor = Color4(1.0f, 0.56f, 0.16f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        userPearlRingMat = matFactory.createUnlit(
            baseColor = Color4(1.0f, 0.82f, 0.36f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        userPearlRippleMat = matFactory.createUnlit(
            baseColor = Color4(1.0f, 0.72f, 0.28f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        userPearlRingA = ModelEntity(ringMesh, userPearlRingMat).apply {
            setName("userPearlRingA")
            transform().scaleVector = Vector3(1.75f, 1.75f, 1.75f)
        }
        userPearlRingB = ModelEntity(ringMesh, userPearlRingMat).apply {
            setName("userPearlRingB")
            transform().scaleVector = Vector3(2.15f, 2.15f, 2.15f)
        }
        userPearlTrail = ParticleComponent()
        userPearlRoot = Entity().apply {
            setName("vfx_user_pearl")
            enabled = false
            addChild(ModelEntity(sphereMesh, pearlCoreMat).apply {
                setName("userPearlCore")
                transform().scaleVector = Vector3(0.62f, 0.62f, 0.62f)
            })
            addChild(ModelEntity(glowMesh, userPearlHaloMat).apply {
                setName("userPearlHaloA")
                transform().scaleVector = Vector3(4.2f, 4.2f, 4.2f)
            })
            addChild(ModelEntity(glowMesh, userPearlHaloMat).apply {
                setName("userPearlHaloB")
                transform().setQuaternion(Quat.fromYaw(1.5708f).sdk())
                transform().scaleVector = Vector3(4.2f, 4.2f, 4.2f)
            })
            addChild(userPearlRingA)
            addChild(userPearlRingB)
            addChild(Entity().apply {
                setName("userPearlTrail")
                components.set(userPearlTrail)
                configureUserPearlTrail(userPearlTrail)
            })
        }
        root.addChild(userPearlRoot)

        userPearlRipple = ModelEntity(ringMesh, userPearlRippleMat).apply {
            setName("vfx_user_pearl_ripple")
            enabled = false
        }
        root.addChild(userPearlRipple)

        // ---- 7) 22-Layer Chinese Ink-Wash Cloud Ribbons & Karst Spire Mist ----
        mistMat = matFactory.createUnlitWithTexture(
            texture = inkMistTex,
            baseColor = Color4(0.96f, 0.90f, 0.84f, 1f),
            blending = BlendingMode.TRANSPARENT,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            opacity = 0.34f,
        )
        val mistSpecs = listOf(
            // Waterfall plunge pool billowing spray & sluice bank mist (4 layers)
            Triple(Vec3(0f, 3.2f, -4.4f), Vec3(24f, 9.5f, 1f), 0.0f),
            Triple(Vec3(-4.6f, 5.2f, -6.2f), Vec3(20f, 8.8f, 1f), 0.25f),
            Triple(Vec3(4.8f, 4.8f, -5.8f), Vec3(20f, 8.8f, 1f), -0.25f),
            Triple(Vec3(0f, 18.5f, -9.8f), Vec3(32f, 9.5f, 1f), 0.04f),
            // Karst spire waist ink-wash cloud ribbons (weaving directly around the 5 hero Zhangjiajie pillars!)
            Triple(Vec3(12f, 42f, -56f), Vec3(58f, 18f, 1f), 0.08f),
            Triple(Vec3(8f, 68f, -60f), Vec3(66f, 20f, 1f), -0.10f),
            Triple(Vec3(-16f, 36f, -46f), Vec3(52f, 16f, 1f), 0.24f),
            Triple(Vec3(-20f, 56f, -52f), Vec3(58f, 19f, 1f), 0.16f),
            Triple(Vec3(-3f, 28f, -35f), Vec3(40f, 13f, 1f), -0.14f),
            Triple(Vec3(36f, 44f, -72f), Vec3(64f, 21f, 1f), -0.22f),
            Triple(Vec3(40f, 66f, -78f), Vec3(70f, 22f, 1f), -0.18f),
            Triple(Vec3(-42f, 62f, -86f), Vec3(78f, 25f, 1f), 0.26f),
            // Mid-valley canyon clouds & distant ink-wash cloud sea
            Triple(Vec3(-32f, 24f, -28f), Vec3(56f, 17f, 1f), 0.34f),
            Triple(Vec3(38f, 27f, -36f), Vec3(62f, 18f, 1f), -0.32f),
            Triple(Vec3(6f, 22f, -94f), Vec3(92f, 28f, 1f), 0.05f),
            Triple(Vec3(10f, 84f, -112f), Vec3(114f, 34f, 1f), 0.0f),
            Triple(Vec3(-48f, 38f, -124f), Vec3(98f, 30f, 1f), 0.18f),
            Triple(Vec3(56f, 40f, -128f), Vec3(98f, 30f, 1f), -0.18f),
            // Subtle lakeside & cliff-base wisps
            Triple(Vec3(-18f, 7.2f, 15f), Vec3(34f, 10f, 1f), 0.22f),
            Triple(Vec3(22f, 8.0f, 21f), Vec3(36f, 11f, 1f), -0.22f),
            Triple(Vec3(-24f, 19f, 8f), Vec3(30f, 9f, 1f), 0.42f),
            Triple(Vec3(28f, 16f, 18f), Vec3(32f, 9.5f, 1f), -0.38f),
        )
        mistSpecs.forEachIndexed { idx, (pos, sc, yaw) ->
            val e = ModelEntity(mistMesh, mistMat).apply {
                setName("vfx_mist_$idx")
                transform().setPosition(pos.sdk())
                transform().setQuaternion(Quat.fromYaw(yaw).sdk())
                transform().scaleVector = Vector3(sc.x * 0.91f, sc.y * 0.82f, sc.z)
            }
            root.addChild(e)
            mistClouds.add(
                MistCloud(
                    entity = e,
                    basePos = pos,
                    baseScale = sc,
                    yawRad = yaw,
                    driftSpeed = 0.28f + (idx % 5) * 0.13f,
                    phase = idx * 1.17f,
                    ampX = if (idx < 4) 2.2f else 5.8f,
                ),
            )
        }

        // ---- 8) 360° Living World Wonders (All 1-Draw-Call Pre-Allocated Dynamic Meshes!) ----
        // A. Flock of 18 Soaring Oriental White Cranes (丹顶鹤)
        craneMesh = matFactory.track(BinaryMeshLoader.createDynamicCraneFlockMesh(AmbientWonderChoreography.CRANE_COUNT, "vfx_white_cranes"))
        val craneMat = matFactory.createUnlit(
            baseColor = Color4(1.0f, 0.98f, 0.95f, 1f),
            blending = BlendingMode.OPAQUE,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
        )
        craneEntity = ModelEntity(craneMesh, craneMat).apply { setName("vfx_white_cranes") }
        root.addChild(craneEntity)

        // B. 160 Camera-Wrapped 3D Slanted Storm Rain Streaks (Storm/Duel Chapters Only!)
        rainMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(AmbientWonderChoreography.RAIN_STREAK_COUNT, "vfx_storm_rain"))
        rainMat = matFactory.createUnlitWithTexture(
            texture = rainStreakTex,
            baseColor = Color4(0.76f, 0.88f, 1.0f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        rainEntity = ModelEntity(rainMesh, rainMat).apply { setName("vfx_storm_rain"); enabled = false }
        root.addChild(rainEntity)

        // C. 32 Near-Field 360° Stereo Tumbling Crimson Maple Leaves (1.4m–9.5m Parallax!)
        nearLeafMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(AmbientWonderChoreography.NEAR_LEAF_COUNT, "vfx_near_leaves"))
        nearLeafMat = matFactory.createUnlitWithTexture(
            texture = leafTex,
            baseColor = Color4(1.05f, 0.78f, 0.65f, 1f),
            blending = BlendingMode.MASKED,
            culling = MaterialCullingMode.NONE,
            applyToneMapping = true,
            opacityThreshold = 0.28f,
        )
        nearLeafEntity = ModelEntity(nearLeafMesh, nearLeafMat).apply { setName("vfx_near_leaves") }
        root.addChild(nearLeafEntity)

        // D. 48 Near-Field Floating Golden Dusk Motes / Storm Embers
        nearMoteMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(AmbientWonderChoreography.NEAR_MOTE_COUNT, "vfx_near_motes"))
        val glowMoteMat = matFactory.createUnlitWithTexture(
            texture = lanternHaloTex,
            baseColor = Color4(1.0f, 0.96f, 0.90f, 1f),
            blending = BlendingMode.ADD,
            culling = MaterialCullingMode.NONE,
            depthWrite = false,
            applyToneMapping = false,
        )
        nearMoteEntity = ModelEntity(nearMoteMesh, glowMoteMat).apply { setName("vfx_near_motes") }
        root.addChild(nearMoteEntity)

        // E. 48 Dual-Dragon Ambient Aura Sparks (28 Red Embers + 20 White Frost Crystals)
        dragonAuraMesh = matFactory.track(BinaryMeshLoader.createDynamicQuadPoolMesh(AmbientWonderChoreography.DRAGON_AURA_TOTAL, "vfx_dragon_aura"))
        dragonAuraEntity = ModelEntity(dragonAuraMesh, glowMoteMat).apply { setName("vfx_dragon_aura") }
        root.addChild(dragonAuraEntity)

        // F. Valley-wide Swirling Autumn Maple Leaves
        leafParticles = ParticleComponent()
        root.addChild(Entity().apply {
            setName("vfx_autumn_leaves")
            transform().setPosition(Vector3(0f, 24f, 34f))
            components.set(leafParticles)
            configureAutumnLeaves(leafParticles, leafTex)
        })
    }

    fun update(
        time: Float,
        valley: Boolean,
        atm: AtmosphereState,
        redPose: DragonPose,
        whitePose: DragonPose,
        anchors: FilmAnchors,
        wallTime: Float = time,
        viewerWorldPos: Vec3 = Vec3(0f, 12f, 80f),
        roarMiracle: RoarMiracleState? = null,
        lightningMiracle: LightningMiracleState? = null,
        pearlMiracle: DragonPearlState? = null,
        trial: PearlTrial,
    ) {
        val beamActive = win(time, FilmBeats.BEAM, FilmBeats.BLAST, 0.2f, 0.08f)
        val blast = pulse(time, FilmBeats.BLAST, 0.04f, 0.85f)
        val blastRing = time in FilmBeats.BLAST..(FilmBeats.BLAST + 2.2f)
        val contactPower = FilmTimeline.contactPower(beamActive, blast)
        val beamMid = if (contactPower > 0f || blastRing) {
            val storyMid = FilmTimeline.beamMidAt(time, redPose.headPos, whitePose.headPos)
            trial.contact(time, storyMid, redPose.mouthPos, whitePose.mouthPos)
        } else null
        val aim = if (beamActive > 0.05f) beamMid else null

        // ---- 1) 3-Layer Coaxial Swirling Crimson Fire Breath ----
        val fireStrength = clamp(max(redPose.breath, beamActive * 1.15f), 0f, 1.35f)
        if (redPose.isVisible && fireStrength > 0.03f) {
            if (!fireRoot.selfEnabled) fireRoot.enabled = true
            if (!fireMuzzleEntity.selfEnabled) fireMuzzleEntity.enabled = true
            val origin = redPose.mouthPos
            val dir = if (aim != null) {
                (aim - origin).normalized(redPose.headForward())
            } else {
                (redPose.headForward() - redPose.headUp() * 0.14f).normalized()
            }
            val length = if (aim != null) {
                origin.distanceTo(aim).coerceIn(10f, 95f)
            } else {
                val maxLen = if (fireStrength > 1.0f) 66f else 56f
                lerp(18f, maxLen, clamp(fireStrength)) * (0.94f + 0.08f * sin(wallTime * 27f))
            }
            val radiusMul = if (aim != null) {
                0.56f + 0.12f * sin(wallTime * 29f)
            } else {
                (0.86f + 0.58f * fireStrength) * (0.94f + 0.10f * sin(wallTime * 33f))
            }
            val beamQuat = Quat.lookRotation(dir, Vec3.UP)
            fireRoot.transform().apply {
                setPosition(origin.sdk())
                setQuaternion(beamQuat.sdk())
                scaleVector = Vector3(radiusMul, radiusMul, length)
            }
            // Counter-rotating coaxial flame sleeves + fast forward plasma UV scroll (~45Hz paced)
            fireCoreEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, wallTime * 4.2f).sdk())
            fireMidEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, -wallTime * 2.8f).sdk())
            fireOuterEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, wallTime * 1.9f).sdk())
            if (lastFireScrollTime.isNaN() || abs(wallTime - lastFireScrollTime) > 0.020f) {
                lastFireScrollTime = wallTime
                fireCoreSleeve.updateUvScroll(uOffset = wallTime * 0.65f, vOffset = -wallTime * 6.8f, vScale = 2.0f)
                fireOuterSleeve.updateUvScroll(uOffset = wallTime * 0.35f, vOffset = -wallTime * 3.1f, vScale = 1.5f)
            }

            // Viewer-billboarded blinding muzzle flare right at dragon jaws
            val muzzlePos = origin + dir * 1.5f
            val toViewer = (viewerWorldPos - muzzlePos).normalized(Vec3.FORWARD)
            val muzzleSc = (5.2f + 2.8f * fireStrength) * (0.90f + 0.16f * sin(wallTime * 37f))
            fireMuzzleEntity.transform().apply {
                setPosition(muzzlePos.sdk())
                setQuaternion(Quat.lookRotation(toViewer, Vec3.UP).sdk())
                scaleVector = Vector3(muzzleSc, muzzleSc, 1f)
            }

            if (abs(fireStrength - lastFireTint) > 0.025f) {
                lastFireTint = fireStrength
                val s = clamp(fireStrength, 0f, 1.35f)
                fireCoreMat.setBaseColor(Color4(1.45f * s, 1.18f * s, 0.64f * s, 1f))
                fireMidMat.setBaseColor(Color4(1.18f, 0.78f, 0.38f, 1f))
                fireMidMat.setOpacity(clamp(s * 0.86f, 0f, 0.90f))
                fireOuterMat.setBaseColor(Color4(1.15f * s, 0.36f * s, 0.07f * s, 1f))
                fireMuzzleMat.setBaseColor(Color4(1.30f * s, 0.78f * s, 0.28f * s, 1f))
            }

            fireLightEntity.transform().setPosition((origin + dir * (length * 0.35f)).sdk())
            setFireLight(7200f * fireStrength)
            emberEntity.transform().apply {
                setPosition((origin + dir * 3.8f).sdk())
                setQuaternion(beamQuat.sdk())
            }
            setEmberEmit(true)
        } else {
            if (fireRoot.selfEnabled) fireRoot.enabled = false
            if (fireMuzzleEntity.selfEnabled) fireMuzzleEntity.enabled = false
            val chargeLux = if (redPose.isVisible) 1800f * redPose.charge else 0f
            setFireLight(chargeLux)
            if (chargeLux > 20f) fireLightEntity.transform().setPosition(redPose.mouthPos.sdk())
            val emitChargeEmbers = redPose.isVisible && redPose.charge > 0.28f
            setEmberEmit(emitChargeEmbers)
            if (emitChargeEmbers) {
                emberEntity.transform().apply {
                    setPosition(redPose.mouthPos.sdk())
                    setQuaternion(redPose.headQuat.sdk())
                }
            }
        }

        // ---- 2) 3-Layer Coaxial Swirling White Frost-Lightning Breath ----
        val frostStrength = clamp(max(whitePose.breath, beamActive * 1.15f), 0f, 1.3f)
        var frostLightOwnedByBolt = false
        val breathingFrost = whitePose.isVisible && frostStrength > 0.03f
        var frostLux: Float
        var frostLightPos: Vec3?
        var emitFrost = breathingFrost
        if (breathingFrost) {
            if (!frostRoot.selfEnabled) frostRoot.enabled = true
            if (!frostMuzzleEntity.selfEnabled) frostMuzzleEntity.enabled = true
            val origin = whitePose.mouthPos
            val dir = if (aim != null) {
                (aim - origin).normalized(whitePose.headForward())
            } else {
                (whitePose.headForward() - whitePose.headUp() * 0.12f).normalized()
            }
            val length = if (aim != null) {
                origin.distanceTo(aim).coerceIn(10f, 95f)
            } else {
                lerp(18f, 56f, clamp(frostStrength)) * (0.94f + 0.08f * cos(wallTime * 31f))
            }
            val rMul = if (aim != null) {
                0.54f + 0.11f * cos(wallTime * 31f)
            } else {
                (0.82f + 0.52f * frostStrength)
            }
            val beamQuat = Quat.lookRotation(dir, Vec3.UP)
            frostRoot.transform().apply {
                setPosition(origin.sdk())
                setQuaternion(beamQuat.sdk())
                scaleVector = Vector3(rMul, rMul, length)
            }
            frostCoreEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, -wallTime * 4.6f).sdk())
            frostMidEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, wallTime * 3.0f).sdk())
            frostOuterEntity.transform().setQuaternion(Quat.fromAxisAngle(Vec3.FORWARD, -wallTime * 2.0f).sdk())
            if (lastFrostScrollTime.isNaN() || abs(wallTime - lastFrostScrollTime) > 0.020f) {
                lastFrostScrollTime = wallTime
                frostCoreSleeve.updateUvScroll(uOffset = -wallTime * 0.72f, vOffset = -wallTime * 7.2f, vScale = 2.2f)
                frostOuterSleeve.updateUvScroll(uOffset = -wallTime * 0.38f, vOffset = -wallTime * 3.4f, vScale = 1.6f)
            }

            val muzzlePos = origin + dir * 1.4f
            val toViewer = (viewerWorldPos - muzzlePos).normalized(Vec3.FORWARD)
            val muzzleSc = (4.8f + 2.4f * frostStrength) * (0.90f + 0.16f * cos(wallTime * 41f))
            frostMuzzleEntity.transform().apply {
                setPosition(muzzlePos.sdk())
                setQuaternion(Quat.lookRotation(toViewer, Vec3.UP).sdk())
                scaleVector = Vector3(muzzleSc, muzzleSc, 1f)
            }

            if (abs(frostStrength - lastFrostTint) > 0.025f) {
                lastFrostTint = frostStrength
                val s = clamp(frostStrength, 0f, 1.3f)
                frostCoreMat.setBaseColor(Color4(1.10f * s, 1.40f * s, 1.65f * s, 1f))
                frostMidMat.setBaseColor(Color4(0.74f, 1.06f, 1.28f, 1f))
                frostMidMat.setOpacity(clamp(s * 0.84f, 0f, 0.88f))
                frostOuterMat.setBaseColor(Color4(0.32f * s, 0.82f * s, 1.38f * s, 1f))
                frostMuzzleMat.setBaseColor(Color4(0.62f * s, 1.06f * s, 1.48f * s, 1f))
            }

            frostLightPos = origin + dir * (length * 0.35f)
            frostLux = 7200f * frostStrength
            frostParticleEntity.transform().apply {
                setPosition((origin + dir * 4.5f).sdk())
                setQuaternion(beamQuat.sdk())
            }
        } else {
            if (frostRoot.selfEnabled) frostRoot.enabled = false
            if (frostMuzzleEntity.selfEnabled) frostMuzzleEntity.enabled = false
            frostLux = if (whitePose.isVisible) 1800f * whitePose.charge else 0f
            frostLightPos = if (frostLux > 20f) whitePose.mouthPos else null
        }

        // ---- 3) Multi-Branch Forked Lightning (Story BOLT/BEAM > Left-Trigger Thunder > OMEN Strikes) ----
        val storyBoltEnv = max(pulse(time, FilmBeats.BOLT, 0.025f, 0.34f), beamActive * 0.88f)
        val omenEnv = FilmTimeline.strikesAt(time)
        val userBoltEnv = if (lightningMiracle?.isActive == true) lightningMiracle.envelope else 0f

        var boltA: Vec3? = null
        var boltB: Vec3? = null
        var activeBoltEnv = 0f
        var thickBoost = 1.0f
        var extraClashArcs = 0
        if (storyBoltEnv > 0.04f && whitePose.isVisible) {
            boltA = aim ?: whitePose.mouthPos
            boltB = if (aim != null) {
                Vec3(aim.x - 4f, (aim.y - 42f).coerceAtLeast(6f), aim.z - 6f)
            } else {
                anchors.boltHit
            }
            activeBoltEnv = storyBoltEnv
            if (aim != null) extraClashArcs = 2
            if (userBoltEnv > 0.04f) thickBoost = 1.24f
        } else if (userBoltEnv > 0.04f && lightningMiracle != null) {
            boltA = lightningMiracle.startPos
            boltB = lightningMiracle.endPos
            activeBoltEnv = userBoltEnv
            frostLightOwnedByBolt = true
        } else if (omenEnv > 0.14f) {
            boltA = anchors.rift
            boltB = Vec3(anchors.boltHit.x * 0.6f, 34f, anchors.boltHit.z - 35f)
            activeBoltEnv = clamp(omenEnv, 0f, 1f)
            frostLightOwnedByBolt = true
        }

        val bA = boltA
        val bB = boltB
        var boltLight = false
        if (bA != null && bB != null && activeBoltEnv > 0.04f) {
            val activeCount = AmbientWonderChoreography.generateForkedBolt(
                start = bA,
                end = bB,
                wallTime = wallTime,
                activeEnv = activeBoltEnv,
                thickBoost = thickBoost,
                extraArcCount = extraClashArcs,
                out = boltSegScratch,
            )
            if (activeCount > 0) {
                if (!boltCoreEntity.selfEnabled) boltCoreEntity.enabled = true
                if (!boltGlowEntity.selfEnabled) boltGlowEntity.enabled = true
                uploadForkedBoltMeshes(boltSegScratch, activeBoltEnv)
                if (abs(activeBoltEnv - lastBoltGlow) > 0.03f) {
                    lastBoltGlow = activeBoltEnv
                    boltGlowMat.setBaseColor(Color4(0.45f * activeBoltEnv, 0.80f * activeBoltEnv, 1.40f * activeBoltEnv, 1f))
                }
            }
            if (aim == null || frostLightOwnedByBolt) {
                boltLight = true
                frostLightPos = bB
                frostLux = 12500f * activeBoltEnv
            }
            if (userBoltEnv > 0.15f && lightningMiracle != null && !breathingFrost) {
                frostParticleEntity.transform().setPosition(bB.sdk())
                emitFrost = true
            }
        } else {
            if (boltCoreEntity.selfEnabled) boltCoreEntity.enabled = false
            if (boltGlowEntity.selfEnabled) boltGlowEntity.enabled = false
        }
        // Breath, charge and lightning share this light and emitter. Commit
        // once, after resolving the current frame's controller and story cues.
        val range = lightRange.select(
            time, valley, viewerWorldPos, redPose.mouthPos, whitePose.mouthPos,
            trial.active, boltLight, roarMiracle, lightningMiracle, pearlMiracle,
        )
        if (lightRange != range) {
            fireLight.attenuationRadius = range.fire
            frostLight.attenuationRadius = range.frost
            lightRange = range
        }
        frostLightPos?.let { frostLightEntity.transform().setPosition(it.sdk()) }
        setFrostLight(frostLux)
        setFrostEmit(emitFrost)

        // ---- 4) 6-Layer Cinema Supernova Beam Clash Core + 360° Clash Sparks + Shockwave Ring ----
        val c1 = pulse(time, FilmBeats.CLASH1, 0.03f, 0.45f)
        val c2 = pulse(time, FilmBeats.CLASH2, 0.03f, 0.55f)
        val storyOrbPower = max(max(c1, c2), contactPower)
        val resonanceOrbPower = if (lightningMiracle?.isActive == true && lightningMiracle.isDualResonance) {
            lightningMiracle.envelope * 0.98f
        } else {
            0f
        }
        val orbPower = max(storyOrbPower, resonanceOrbPower)
        if (orbPower > 0.03f) {
            val pos = when {
                contactPower > 0f && beamMid != null -> beamMid
                c2 > c1 && c2 > 0.03f -> anchors.clash2
                c1 > 0.03f -> anchors.clash1
                lightningMiracle != null && resonanceOrbPower > 0.03f -> lightningMiracle.flashOrigin
                else -> anchors.clash1
            }
            val r = when {
                blast > 0.05f -> lerp(4.8f, 29f, sm(FilmBeats.BLAST, FilmBeats.BLAST + 0.45f, time)) * (0.42f + 0.58f * blast)
                aim != null -> 5.6f + 0.6f * sin(wallTime * 12f)
                else -> 3.2f + 5.6f * orbPower
            }
            if (!clashOrb.selfEnabled) clashOrb.enabled = true
            clashOrb.transform().apply {
                setPosition(pos.sdk())
                scaleVector = Vector3(r, r, r)
            }
            // Billboard all 4 supernova glow/vortex/starburst layers smoothly toward viewer + counter-spin!
            val toViewer = (viewerWorldPos - pos).normalized(Vec3.FORWARD)
            val baseBillboard = Quat.lookRotation(toViewer, Vec3.UP)
            clashGlowQuad.transform().setQuaternion(baseBillboard.sdk())
            clashVortexQuad.transform().setQuaternion((baseBillboard * Quat.fromAxisAngle(Vec3.FORWARD, wallTime * 5.2f)).sdk())
            clashStarWarm.transform().setQuaternion((baseBillboard * Quat.fromAxisAngle(Vec3.FORWARD, wallTime * 1.35f)).sdk())
            clashStarFrost.transform().setQuaternion((baseBillboard * Quat.fromAxisAngle(Vec3.FORWARD, -wallTime * 2.05f + 0.4f)).sdk())
            // Counter-gyrating 3D plasma shock rings for true 6DoF stereoscopic depth!
            clashRingA.transform().setQuaternion(
                (Quat.fromYaw(wallTime * 3.1f) * Quat.fromAxisAngle(Vec3.RIGHT, 0.65f + 0.25f * sin(wallTime * 2.4f))).sdk(),
            )
            clashRingB.transform().setQuaternion(
                (Quat.fromYaw(-wallTime * 4.2f) * Quat.fromAxisAngle(Vec3.RIGHT, -0.82f + 0.22f * cos(wallTime * 3.0f))).sdk(),
            )

            if (abs(orbPower - lastOrbTint) > 0.025f) {
                lastOrbTint = orbPower
                val p = clamp(orbPower, 0f, 1.6f)
                clashGlowMat.setBaseColor(Color4(0.54f * p, 0.28f * p, 0.08f * p, 1f))
                clashVortexMat.setBaseColor(Color4(0.82f * p, 0.60f * p, 0.97f * p, 1f))
                clashStarWarmMat.setBaseColor(Color4(0.74f * p, 0.26f * p, 0.045f * p, 1f))
                clashStarFrostMat.setBaseColor(Color4(0.075f * p, 0.42f * p, 0.97f * p, 1f))
                clashRingMat.setBaseColor(Color4(0.24f * p, 0.16f * p, 0.39f * p, 1f))
            }
            if (orbPower > 0.22f) clashSparksEntity.transform().setPosition(pos.sdk())
            setClashSparkEmit(orbPower > 0.22f)
        } else {
            if (clashOrb.selfEnabled) clashOrb.enabled = false
            setClashSparkEmit(false)
        }

        // Shockwave ring: canonical impacts first, else user super-roar / dual thunder resonance
        var ringAge = when {
            blastRing -> (time - FilmBeats.BLAST) / 2.2f
            time in FilmBeats.CLASH1..(FilmBeats.CLASH1 + 1.0f) -> (time - FilmBeats.CLASH1) / 1.0f
            time in FilmBeats.CLASH2..(FilmBeats.CLASH2 + 1.1f) -> (time - FilmBeats.CLASH2) / 1.1f
            else -> -1f
        }
        var ringPos = when {
            blastRing && beamMid != null -> beamMid
            time in FilmBeats.CLASH2..(FilmBeats.CLASH2 + 1.1f) -> anchors.clash2
            else -> anchors.clash1
        }
        var ringMaxRadius = if (time >= FilmBeats.BLAST) 68f else 28f
        if (ringAge !in 0f..1f) {
            val roarAge = roarMiracle?.shockRingAge ?: -1f
            if (roarAge in 0f..1f && roarMiracle != null) {
                ringAge = roarAge
                ringPos = roarMiracle.shockRingOrigin
                ringMaxRadius = 22f
            } else if (lightningMiracle?.isActive == true && lightningMiracle.isDualResonance) {
                ringAge = clamp(lightningMiracle.activeAge / LightningMiracleState.TOTAL_DUR_SEC, 0f, 1f)
                ringPos = lightningMiracle.flashOrigin
                ringMaxRadius = 26f
            }
        }
        if (ringAge in 0f..1f) {
            val rr = lerp(3.2f, ringMaxRadius, ringAge)
            val alpha = (1f - ringAge) * (1f - ringAge)
            val toViewer = (viewerWorldPos - ringPos).normalized(Vec3.FORWARD)
            if (!shockRing.selfEnabled) shockRing.enabled = true
            shockRing.transform().apply {
                setPosition(ringPos.sdk())
                setQuaternion(Quat.lookRotation(toViewer, Vec3.UP).sdk())
                scaleVector = Vector3(rr, rr, rr)
            }
            if (abs(alpha - lastRingAlpha) > 0.02f) {
                lastRingAlpha = alpha
                shockRingMat.setBaseColor(Color4(1.05f * alpha, 0.88f * alpha, 0.58f * alpha, 1f))
            }
        } else {
            if (shockRing.selfEnabled) shockRing.enabled = false
        }

        // ---- 5) Lake Splash Crown (SPLASH at t=57s) ----
        val splashEnv = pulse(time, FilmBeats.SPLASH, 0.14f, 1.25f)
        if (splashEnv > 0.03f) {
            val rise = sm(FilmBeats.SPLASH, FilmBeats.SPLASH + 0.45f, time)
            if (!splashCrown.selfEnabled) splashCrown.enabled = true
            splashCrown.transform().apply {
                setPosition(Vec3(anchors.splash.x, 0.05f, anchors.splash.z).sdk())
                setQuaternion(Quat.fromAxisAngle(Vec3.RIGHT, -1.5708f).sdk())
                val rad = lerp(2.2f, 6.2f, rise)
                val h = lerp(3.5f, 24.0f, rise) * splashEnv
                scaleVector = Vector3(rad, rad, h)
            }
            val sa = clamp(splashEnv * 0.88f, 0f, 0.88f)
            if (abs(sa - lastSplashAlpha) > 0.02f) {
                lastSplashAlpha = sa
                splashMat.setOpacity(sa)
            }
            splashParticleEntity.transform().setPosition(Vec3(anchors.splash.x, 1.5f, anchors.splash.z).sdk())
            setSplashEmit(splashEnv > 0.25f)
        } else {
            if (splashCrown.selfEnabled) splashCrown.enabled = false
            setSplashEmit(false)
        }

        // ---- 6) Ascending Story Dragon Pearl & Interactive 6DoF User Dragon Pearl ----
        val pearlVis = sm(FilmBeats.BLAST + 0.2f, FilmBeats.BLAST + 0.9f, time) *
            (1f - sm(FilmBeats.OUT + 1.5f, FilmBeats.DUR - 0.5f, time))
        val storyPearlActive = pearlVis > 0.02f
        if (storyPearlActive) {
            if (lastEnding != trial.ending) {
                lastEnding = trial.ending
                pearlAuraMat.setBaseColor(when (lastEnding) {
                    PearlEnding.HARMONY -> Color4(1.1f, 0.86f, 0.52f, 1f)
                    PearlEnding.FLAME -> Color4(1.0f, 0.27f, 0.07f, 1f)
                    PearlEnding.FROST -> Color4(0.15f, 0.64f, 1.0f, 1f)
                    PearlEnding.LOST -> Color4(0.13f, 0.27f, 0.33f, 1f)
                    null -> Color4(1.0f, 0.82f, 0.42f, 1f)
                })
            }
            val pPos = trial.ascent(time, anchors.pearlAt(time))
            val pulseSc = (0.92f + 0.14f * sin(wallTime * 5.2f)) * pearlVis
            if (!pearlRoot.selfEnabled) pearlRoot.enabled = true
            pearlRoot.transform().apply {
                setPosition(pPos.sdk())
                setQuaternion(Quat.fromYaw(wallTime * 0.9f).sdk())
                scaleVector = Vector3(pulseSc, pulseSc, pulseSc)
            }
            pearlLightEntity.transform().setPosition(pPos.sdk())
            setPearlLight(7500f * pearlVis)
            setPearlEmit(pearlVis > 0.25f)
        } else {
            if (pearlRoot.selfEnabled) pearlRoot.enabled = false
            setPearlEmit(false)
        }

        val userPearl = pearlMiracle
        if (userPearl != null && userPearl.visible && userPearl.alpha > 0.01f) {
            if (!userPearlRoot.selfEnabled) userPearlRoot.enabled = true
            val sc = userPearl.scale * (0.95f + 0.07f * sin(wallTime * 6.5f))
            userPearlRoot.transform().apply {
                setPosition(userPearl.worldPos.sdk())
                setQuaternion(Quat.fromYaw(userPearl.spinAngle * 0.4f).sdk())
                scaleVector = Vector3(sc, sc, sc)
            }
            userPearlRingA.transform().setQuaternion(
                (Quat.fromYaw(userPearl.spinAngle) * Quat.fromAxisAngle(Vec3.RIGHT, 0.58f)).sdk(),
            )
            userPearlRingB.transform().setQuaternion(
                (Quat.fromYaw(-userPearl.spinAngle * 1.35f) * Quat.fromAxisAngle(Vec3.RIGHT, -0.78f)).sdk(),
            )
            val cue = trial.active && !trial.finished && abs(trial.beat - time) <= PearlTrial.WINDOW
            if (cue != lastCue || abs(userPearl.alpha - lastUserPearlAlpha) > 0.03f) {
                lastCue = cue
                lastUserPearlAlpha = userPearl.alpha
                val a = userPearl.alpha
                userPearlHaloMat.setBaseColor(Color4(1.0f * a, 0.56f * a, 0.16f * a, 1f))
                userPearlRingMat.setBaseColor(
                    if (cue) Color4(1.45f * a, 1.12f * a, 0.18f * a, 1f)
                    else Color4(0.40f * a, 0.62f * a, 0.91f * a, 1f),
                )
            }
            setUserPearlEmit(userPearl.held && userPearl.alpha > 0.25f)
            if (!storyPearlActive) {
                pearlLightEntity.transform().setPosition(userPearl.worldPos.sdk())
                setPearlLight(lerp(1800f, 4400f, userPearl.gazeLockWeight) * userPearl.alpha)
            }

            if (userPearl.rippleAge in 0f..1f) {
                val rAge = userPearl.rippleAge
                val rScale = userPearl.scale * lerp(1.6f, 8.5f, rAge)
                val rAlpha = (1f - rAge) * (1f - rAge) * userPearl.alpha
                val toEye = (viewerWorldPos - userPearl.worldPos).normalized(Vec3.FORWARD)
                if (!userPearlRipple.selfEnabled) userPearlRipple.enabled = true
                userPearlRipple.transform().apply {
                    setPosition(userPearl.worldPos.sdk())
                    setQuaternion(Quat.lookRotation(toEye, Vec3.UP).sdk())
                    scaleVector = Vector3(rScale, rScale, rScale)
                }
                if (abs(rAlpha - lastUserRippleAlpha) > 0.025f) {
                    lastUserRippleAlpha = rAlpha
                    userPearlRippleMat.setBaseColor(Color4(1.0f * rAlpha, 0.72f * rAlpha, 0.28f * rAlpha, 1f))
                }
            } else if (userPearlRipple.selfEnabled) {
                userPearlRipple.enabled = false
            }
        } else {
            if (userPearlRoot.selfEnabled) userPearlRoot.enabled = false
            if (userPearlRipple.selfEnabled) userPearlRipple.enabled = false
            setUserPearlEmit(false)
            if (!storyPearlActive) setPearlLight(0f)
        }

        // ---- 7) 22-Layer Chinese Ink-Wash Cloud Ribbons & Atmosphere Tint ----
        if (abs(atm.stormMix - lastMistStorm) > 0.015f) {
            lastMistStorm = atm.stormMix
            val mistTintR = lerp(1.00f, 0.62f, atm.stormMix)
            val mistTintG = lerp(0.91f, 0.72f, atm.stormMix)
            val mistTintB = lerp(0.84f, 0.89f, atm.stormMix)
            mistMat.setBaseColor(Color4(mistTintR, mistTintG, mistTintB, 1f))
            mistMat.setOpacity(lerp(0.32f, 0.44f, atm.stormMix))
            nearLeafMat.setBaseColor(
                Color4(lerp(1.06f, 0.68f, atm.stormMix), lerp(0.78f, 0.56f, atm.stormMix), lerp(0.65f, 0.74f, atm.stormMix), 1f),
            )
        }
        if (lastMistWallTime.isNaN() || abs(wallTime - lastMistWallTime) > 0.071f) {
            lastMistWallTime = wallTime
            val gustBoost = 1.0f + clamp(atm.gust, 0f, 1.5f) * 0.45f
            for (mc in mistClouds) {
                val delta = viewerWorldPos - mc.basePos
                // Avoid crossing a near-transparent plane and filling both eyes at arm's length.
                val plane = abs(delta.z * cos(mc.yawRad) + delta.x * sin(mc.yawRad))
                val show = plane > 1.8f || abs(delta.y) > mc.baseScale.y
                if (mc.entity.selfEnabled != show) mc.entity.enabled = show
                if (!show) continue
                val driftX = sin(wallTime * 0.13f * mc.driftSpeed * gustBoost + mc.phase) * mc.ampX
                val bobY = cos(wallTime * 0.17f * mc.driftSpeed + mc.phase) * 0.85f
                mc.entity.transform().setPosition(
                    Vector3(mc.basePos.x + driftX, mc.basePos.y + bobY, mc.basePos.z),
                )
            }
        }

        // ---- 8) Soaring White Cranes (Dusk & Finale), 3D Storm Rain & 360° Near-Field Stereo Wonders ----
        updateCranes(wallTime, atm.stormMix)
        updateStormRain(time, wallTime, atm, viewerWorldPos, activeBoltEnv)
        updateNearFieldAndDragonAura(wallTime, atm, viewerWorldPos, redPose, whitePose, fireStrength)
    }

    // ---- Batched Dynamic Mesh Upload Helpers (Zero-GC!) ----

    private fun uploadForkedBoltMeshes(segs: Array<BoltSegmentSample>, activeEnv: Float) {
        val coreColor = packVertexColorRgba(1f, 1f, 1f, 1f)
        val glowAlpha = clamp(activeEnv, 0f, 1f)
        val glowColor = packVertexColorRgba(glowAlpha, glowAlpha, glowAlpha, 1f)

        fun writePool(mesh: MeshResource, isGlow: Boolean) {
            mesh.updateRawMeshVertexBuffer(0) { dst ->
                var off = 0
                val col = if (isGlow) glowColor else coreColor
                for (i in segs.indices) {
                    val s = segs[i]
                    if (!s.active) {
                        // Collapse unused crossed quads to degenerate zero triangles
                        repeat(8) {
                            dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                            dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 1f); dst.putFloat(off + 20, 0f)
                            dst.putInt(off + 24, 0)
                            off += 28
                        }
                        continue
                    }
                    val dir = (s.end - s.start).normalized(Vec3.UP)
                    val sideA = (if (abs(dir.y) < 0.92f) dir.cross(Vec3.UP) else dir.cross(Vec3.RIGHT)).normalized(Vec3.RIGHT)
                    val sideB = dir.cross(sideA).normalized(Vec3.FORWARD)
                    val r = if (isGlow) s.glowRadius else s.coreRadius
                    // Slight longitudinal extension on glow quads so supernova_core softens smoothly across joints
                    val pad = if (isGlow) r * 0.45f else 0f
                    val p0 = s.start - dir * pad
                    val p1 = s.end + dir * pad
                    off = writeQuad28(dst, off, p0 - sideA * r, p0 + sideA * r, p1 + sideA * r, p1 - sideA * r, sideB, col)
                    off = writeQuad28(dst, off, p0 - sideB * r, p0 + sideB * r, p1 + sideB * r, p1 - sideB * r, sideA, col)
                }
                true
            }
        }
        writePool(boltCoreMesh, isGlow = false)
        writePool(boltGlowMesh, isGlow = true)
    }

    private fun updateCranes(wallTime: Float, stormMix: Float) {
        val vis = AmbientWonderChoreography.craneVisibilityAt(stormMix)
        val show = vis > 0.01f
        if (craneEntity.selfEnabled != show) craneEntity.enabled = show
        if (!show) return
        if (!lastCraneWallTime.isNaN() && abs(wallTime - lastCraneWallTime) < 0.025f) return
        lastCraneWallTime = wallTime

        AmbientWonderChoreography.sampleCranes(wallTime, stormMix, craneSamples)
        craneMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (c in craneSamples) {
                val p = c.pos
                val f = c.forward
                val r = c.right
                val u = c.up
                val sc = if (c.visible) c.scale else 0f
                val wAng = c.wingAngleRad
                val innerLift = sin(wAng) * 0.72f * sc
                val innerSpan = cos(wAng) * 0.92f * sc
                val outerAng = wAng * 1.45f - 0.14f
                val outerLift = innerLift + sin(outerAng) * 0.95f * sc
                val outerSpan = innerSpan + cos(outerAng) * 1.05f * sc

                fun putV(v: Vec3, n: Vec3) {
                    dst.putFloat(off, v.x); dst.putFloat(off + 4, v.y); dst.putFloat(off + 8, v.z)
                    dst.putFloat(off + 12, n.x); dst.putFloat(off + 16, n.y); dst.putFloat(off + 20, n.z)
                    off += 24
                }
                // 0: beak, 1: crown, 2: chest, 3: pelvis, 4: tailL, 5: tailR
                putV(p + f * (1.38f * sc) + u * (0.08f * sc), u)
                putV(p + f * (0.98f * sc) + u * (0.19f * sc), u)
                putV(p + f * (0.28f * sc) - u * (0.06f * sc), u)
                putV(p - f * (0.58f * sc), u)
                putV(p - f * (1.18f * sc) - r * (0.22f * sc) - u * (0.04f * sc), u)
                putV(p - f * (1.18f * sc) + r * (0.22f * sc) - u * (0.04f * sc), u)
                // Left wing (6..9): shoulder, elbowFront, elbowBack, sweeping primary tip
                putV(p + f * (0.12f * sc) - r * (0.16f * sc), u)
                putV(p + f * (0.22f * sc) - r * innerSpan + u * innerLift, u)
                putV(p - f * (0.38f * sc) - r * (innerSpan * 0.96f) + u * (innerLift * 0.85f), u)
                putV(p - f * (0.26f * sc) - r * outerSpan + u * outerLift, u)
                // Right wing (10..13)
                putV(p + f * (0.12f * sc) + r * (0.16f * sc), u)
                putV(p + f * (0.22f * sc) + r * innerSpan + u * innerLift, u)
                putV(p - f * (0.38f * sc) + r * (innerSpan * 0.96f) + u * (innerLift * 0.85f), u)
                putV(p - f * (0.26f * sc) + r * outerSpan + u * outerLift, u)
            }
            true
        }
    }

    private fun updateStormRain(
        time: Float,
        wallTime: Float,
        atm: AtmosphereState,
        viewerWorldPos: Vec3,
        activeBoltEnv: Float,
    ) {
        val rainIntensity = AmbientWonderChoreography.rainIntensityAt(time, atm.stormMix)
        val show = rainIntensity > 0.015f
        if (rainEntity.selfEnabled != show) rainEntity.enabled = show
        if (!show) return

        // Brighten storm rain streaks dramatically during lightning bolts & storm flashes!
        val flashBoost = clamp(0.68f + atm.stormFlash * 0.65f + activeBoltEnv * 0.55f, 0.65f, 1.65f)
        if (abs(flashBoost - lastRainFlash) > 0.04f) {
            lastRainFlash = flashBoost
            rainMat.setBaseColor(Color4(0.66f * flashBoost, 0.82f * flashBoost, 1.00f * flashBoost, 1f))
        }

        AmbientWonderChoreography.sampleRainStreaks(wallTime, viewerWorldPos, atm.gust, rainIntensity, rainSamples)
        rainMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (s in rainSamples) {
                val mid = (s.top + s.bottom) * 0.5f
                val axis = (s.top - s.bottom).normalized(Vec3.UP)
                val toEye = (viewerWorldPos - mid).normalized(Vec3.FORWARD)
                val side = axis.cross(toEye).normalized(Vec3.RIGHT) * s.width
                val a = clamp(s.alpha, 0f, 1f)
                val col = packVertexColorRgba(a, a, a, 1f)
                off = writeQuad28(dst, off, s.bottom - side, s.bottom + side, s.top + side, s.top - side, toEye, col)
            }
            true
        }
    }

    private fun updateNearFieldAndDragonAura(
        wallTime: Float,
        atm: AtmosphereState,
        viewerWorldPos: Vec3,
        redPose: DragonPose,
        whitePose: DragonPose,
        fireStrength: Float,
    ) {
        if (!lastNearWallTime.isNaN() && abs(wallTime - lastNearWallTime) < 0.022f) return
        lastNearWallTime = wallTime

        // 1) 32 Near-Field Tumbling Crimson Maple Leaves
        AmbientWonderChoreography.sampleNearLeaves(wallTime, viewerWorldPos, atm.gust, nearLeafSamples)
        nearLeafMesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (lf in nearLeafSamples) {
                val r = lf.right * lf.halfSize
                val u = lf.up * lf.halfSize
                val n = lf.right.cross(lf.up).normalized(Vec3.FORWARD)
                off = writeQuad28(dst, off, lf.pos - r - u, lf.pos + r - u, lf.pos + r + u, lf.pos - r + u, n, -1)
            }
            true
        }

        // 2) 48 Near-Field Floating Golden Dusk Motes / Storm Embers
        val heat = clamp(fireStrength * 0.75f + redPose.charge * 0.55f, 0f, 1f)
        AmbientWonderChoreography.sampleNearMotes(wallTime, viewerWorldPos, atm.stormMix, heat, nearMoteSamples)
        uploadBillboardGlowPool(nearMoteMesh, nearMoteSamples, viewerWorldPos)

        // 3) 48 Dual-Dragon Ambient Aura Sparks (28 Red Embers + 20 White Frost Crystals)
        val anyDragon = redPose.isVisible || whitePose.isVisible
        if (dragonAuraEntity.selfEnabled != anyDragon) dragonAuraEntity.enabled = anyDragon
        if (anyDragon) {
            AmbientWonderChoreography.sampleDragonAura(wallTime, redPose, whitePose, dragonAuraSamples)
            uploadBillboardGlowPool(dragonAuraMesh, dragonAuraSamples, viewerWorldPos)
        }
    }

    private fun uploadBillboardGlowPool(mesh: MeshResource, samples: Array<GlowMoteSample>, viewerWorldPos: Vec3) {
        mesh.updateRawMeshVertexBuffer(0) { dst ->
            var off = 0
            for (m in samples) {
                if (m.alpha <= 0.01f) {
                    repeat(4) {
                        dst.putFloat(off, 0f); dst.putFloat(off + 4, 0f); dst.putFloat(off + 8, 0f)
                        dst.putFloat(off + 12, 0f); dst.putFloat(off + 16, 0f); dst.putFloat(off + 20, 1f)
                        dst.putInt(off + 24, 0)
                        off += 28
                    }
                    continue
                }
                val toEye = (viewerWorldPos - m.pos).normalized(Vec3.FORWARD)
                val rDir = Vec3.UP.cross(toEye).normalized(Vec3.RIGHT)
                val uDir = toEye.cross(rDir).normalized(Vec3.UP)
                val right = rDir * m.halfSize
                val up = uDir * m.halfSize
                val col = packVertexColorRgba(m.r * m.alpha, m.g * m.alpha, m.b * m.alpha, 1f)
                off = writeQuad28(dst, off, m.pos - right - up, m.pos + right - up, m.pos + right + up, m.pos - right + up, toEye, col)
            }
            true
        }
    }

    private fun writeQuad28(
        dst: ByteBuffer,
        startOff: Int,
        p0: Vec3,
        p1: Vec3,
        p2: Vec3,
        p3: Vec3,
        n: Vec3,
        col: Int,
    ): Int {
        var o = startOff
        dst.putFloat(o, p0.x); dst.putFloat(o + 4, p0.y); dst.putFloat(o + 8, p0.z)
        dst.putFloat(o + 12, n.x); dst.putFloat(o + 16, n.y); dst.putFloat(o + 20, n.z); dst.putInt(o + 24, col); o += 28
        dst.putFloat(o, p1.x); dst.putFloat(o + 4, p1.y); dst.putFloat(o + 8, p1.z)
        dst.putFloat(o + 12, n.x); dst.putFloat(o + 16, n.y); dst.putFloat(o + 20, n.z); dst.putInt(o + 24, col); o += 28
        dst.putFloat(o, p2.x); dst.putFloat(o + 4, p2.y); dst.putFloat(o + 8, p2.z)
        dst.putFloat(o + 12, n.x); dst.putFloat(o + 16, n.y); dst.putFloat(o + 20, n.z); dst.putInt(o + 24, col); o += 28
        dst.putFloat(o, p3.x); dst.putFloat(o + 4, p3.y); dst.putFloat(o + 8, p3.z)
        dst.putFloat(o + 12, n.x); dst.putFloat(o + 16, n.y); dst.putFloat(o + 20, n.z); dst.putInt(o + 24, col); o += 28
        return o
    }

    private fun setFireLight(intensity: Float) {
        if (abs(intensity - lastFireLightInt) > 25f || (intensity <= 0f && lastFireLightInt > 0f)) {
            fireLight.intensity = intensity
            if ((lastFireLightInt > 0f) != (intensity > 0f)) fireLightEntity.enabled = intensity > 0f
            lastFireLightInt = intensity
        }
    }

    private fun setFrostLight(intensity: Float) {
        if (abs(intensity - lastFrostLightInt) > 25f || (intensity <= 0f && lastFrostLightInt > 0f)) {
            frostLight.intensity = intensity
            if ((lastFrostLightInt > 0f) != (intensity > 0f)) frostLightEntity.enabled = intensity > 0f
            lastFrostLightInt = intensity
        }
    }

    private fun setPearlLight(intensity: Float) {
        if (abs(intensity - lastPearlLightInt) > 25f || (intensity <= 0f && lastPearlLightInt > 0f)) {
            pearlLight.intensity = intensity
            if ((lastPearlLightInt > 0f) != (intensity > 0f)) pearlLightEntity.enabled = intensity > 0f
            lastPearlLightInt = intensity
        }
    }

    private fun setEmberEmit(emit: Boolean) {
        if (emit != lastEmberEmit) { lastEmberEmit = emit; emberParticles.isEmitting = emit }
    }

    private fun setFrostEmit(emit: Boolean) {
        if (emit != lastFrostEmit) { lastFrostEmit = emit; frostParticles.isEmitting = emit }
    }

    private fun setClashSparkEmit(emit: Boolean) {
        if (emit != lastClashSparkEmit) { lastClashSparkEmit = emit; clashSparks.isEmitting = emit }
    }

    private fun setSplashEmit(emit: Boolean) {
        if (emit != lastSplashEmit) { lastSplashEmit = emit; splashParticles.isEmitting = emit }
    }

    private fun setPearlEmit(emit: Boolean) {
        if (emit != lastPearlEmit) { lastPearlEmit = emit; pearlParticles.isEmitting = emit }
    }

    private fun setUserPearlEmit(emit: Boolean) {
        if (emit != lastUserPearlEmit) { lastUserPearlEmit = emit; userPearlTrail.isEmitting = emit }
    }

    private fun constProp(v: Float) = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT, v, v)
    private fun randProp(a: Float, b: Float) = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, a, b)
    private fun grad(a: Color4, b: Color4) = ParticleColorGradient(a, b, ParticleColorType.LINEAR, a, ParticleColorGradientMode.LINEAR)

    private fun configureEmbers(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(2.4f, 2.4f, 2.4f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(125f)
        pc.mainSimulation.apply {
            maxParticleCount = 260
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.26f, 0.92f)
            startSpeed = randProp(10f, 30f)
            lifetime = randProp(0.65f, 1.85f)
            emitSpreadingAngle = 46f
            isMotionEnabled = true
            acceleration = Vector3(0f, 5.2f, 0f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(1.0f, 0.90f, 0.42f, 1f), Color4(0.98f, 0.16f, 0.02f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureFrostSparks(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(2.5f, 2.5f, 2.5f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(110f)
        pc.mainSimulation.apply {
            maxParticleCount = 240
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.24f, 0.80f)
            startSpeed = randProp(10f, 28f)
            lifetime = randProp(0.45f, 1.25f)
            emitSpreadingAngle = 50f
            isMotionEnabled = true
            acceleration = Vector3(0f, -2.2f, 0f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(0.95f, 0.99f, 1.0f, 1f), Color4(0.24f, 0.68f, 1.0f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureClashSparks(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(3.2f, 3.2f, 3.2f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(140f)
        pc.mainSimulation.apply {
            maxParticleCount = 190
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.28f, 0.95f)
            startSpeed = randProp(14f, 38f)
            lifetime = randProp(0.42f, 1.15f)
            emitSpreadingAngle = 180f
            isMotionEnabled = true
            acceleration = Vector3(0f, -6.5f, 0f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(1.0f, 0.96f, 0.78f, 1f), Color4(0.55f, 0.76f, 1.0f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureSplashSpray(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(5.0f, 1.5f, 5.0f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(120f)
        pc.mainSimulation.apply {
            maxParticleCount = 240
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.45f, 1.6f)
            startSpeed = randProp(10f, 26f)
            lifetime = randProp(0.8f, 1.8f)
            emitSpreadingAngle = 55f
            isMotionEnabled = true
            acceleration = Vector3(0f, -15f, 0f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(0.92f, 0.97f, 1.0f, 0.9f), Color4(0.75f, 0.88f, 0.95f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ALPHA
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureWaterfallSpray(pc: ParticleComponent) {
        pc.isEmitting = true
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.BOX, Vector3(6.8f, 1.2f, 3.2f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(28f)
        pc.mainSimulation.apply {
            maxParticleCount = 64
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.55f, 1.55f)
            startSpeed = randProp(2.2f, 5.8f)
            lifetime = randProp(1.2f, 2.4f)
            emitSpreadingAngle = 60f
            isMotionEnabled = true
            acceleration = Vector3(0f, -1.8f, 1.4f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(0.94f, 0.99f, 1.0f, 0.42f), Color4(0.84f, 0.94f, 0.98f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ALPHA
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configurePearlDust(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(2.8f, 2.8f, 2.8f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(55f)
        pc.mainSimulation.apply {
            maxParticleCount = 160
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.22f, 0.65f)
            startSpeed = randProp(1.2f, 4.5f)
            lifetime = randProp(1.0f, 2.2f)
            emitSpreadingAngle = 180f
            isColorGradientEnabled = true
            colorGradient = grad(Color4(1.0f, 0.96f, 0.72f, 1f), Color4(1.0f, 0.62f, 0.18f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureUserPearlTrail(pc: ParticleComponent) {
        pc.isEmitting = false
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.SPHERE, Vector3(0.22f, 0.22f, 0.22f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(42f)
        pc.mainSimulation.apply {
            maxParticleCount = 72
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.06f, 0.24f)
            startSpeed = randProp(0.35f, 1.4f)
            lifetime = randProp(0.45f, 1.05f)
            emitSpreadingAngle = 180f
            isMotionEnabled = true
            acceleration = Vector3(0f, 0.65f, 0f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(1.0f, 0.92f, 0.56f, 1f), Color4(0.95f, 0.24f, 0.05f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ADDITIVE
            material.colorMode = ParticleColorMode.MULTIPLY
        }
    }

    private fun configureAutumnLeaves(
        pc: ParticleComponent,
        leafTex: com.pico.spatial.core.ecs.resource.TextureResource,
    ) {
        pc.isEmitting = true
        pc.isLoop = true
        pc.emitterShape = ParticleEmitterShape(ParticleEmitterShapeType.BOX, Vector3(48f, 18f, 42f), ParticleEmissionLocation.VOLUME, 0f, 0f)
        pc.birthRateFull = constProp(18f)
        pc.mainSimulation.apply {
            maxParticleCount = 120
            simulationSpace = ParticleSpace.WORLD
            startSize = randProp(0.28f, 0.58f)
            startSpeed = randProp(1.2f, 3.2f)
            lifetime = randProp(4.5f, 7.5f)
            emitSpreadingAngle = 90f
            isMotionEnabled = true
            acceleration = Vector3(1.1f, -1.6f, 0.6f)
            isColorGradientEnabled = true
            colorGradient = grad(Color4(0.95f, 0.24f, 0.08f, 0.95f), Color4(0.92f, 0.48f, 0.08f, 0f))
            material.materialType = ParticleMaterialType.DEFAULT_UNLIT
            material.blendingMode = ParticleBlendingMode.ALPHA
            material.colorMode = ParticleColorMode.MULTIPLY
            material.baseColorMap = leafTex
        }
    }
}
