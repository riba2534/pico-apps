package com.riba2534.abyssalgarden.render

import com.riba2534.abyssalgarden.DEBUG_DIAGNOSTICS
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.math.Quat as SQuat
import com.pico.spatial.core.math.Vector3
import com.riba2534.abyssalgarden.garden.CollisionField
import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.LeviathanOrbit
import com.riba2534.abyssalgarden.garden.MantaOrbit
import com.riba2534.abyssalgarden.garden.Quat
import com.riba2534.abyssalgarden.garden.SonarSystem
import com.riba2534.abyssalgarden.garden.Vec3
import com.riba2534.abyssalgarden.garden.Viewpoints
import com.riba2534.abyssalgarden.garden.WorldMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.Closeable

data class SceneLoadProgress(
    val stageText: String,
    val fraction: Float,
)

class AbyssalSceneHandle(
    val skyRoot: Entity,
    val worldRoot: Entity,
    val rigRoot: Entity,
    val materials: AbyssalMaterials,
    val worldMeta: WorldMeta,
    val collisionField: CollisionField,
    val mantaEntities: List<Entity>,
    val leviathanEntity: Entity,
    val handWispLeft: Entity,
    val handWispRight: Entity,
    val torchCone: Entity,
    val sonarShells: List<Entity>,
    val highDetailOnlyEntities: List<Entity>,
    val mediumAndHighEntities: List<Entity>,
    val visibility: ReefVisibility,
    val study: FrameStudy?,
    val totalEntities: Int,
    val totalVertices: Int,
    val totalTriangles: Int,
    val loadTimeMs: Long,
) : Closeable {

    fun applyDetailTier(tier: DetailTier) {
        study?.cancel()
        visibility.applyDetailTier(tier)
        val showMedium = tier != DetailTier.LOW
        val showHigh = tier == DetailTier.HIGH
        for (e in mediumAndHighEntities) {
            if (e.valid) e.enabled = showMedium
        }
        for (e in highDetailOnlyEntities) {
            if (e.valid) e.enabled = showHigh
        }
    }

    override fun close() {
        study?.cancel()
        materials.close()
    }
}

/**
 * Asynchronously decodes all Abyssal Garden binary assets on [Dispatchers.Default] and uploads
 * them smoothly to PICO Spatial SDK entities on Main thread with [yield] pauses between meshes.
 */
object SceneBuilder {
    private const val TAG = "AbyssalScene"

    private data class MeshEntry(
        val assetName: String,
        val entityName: String,
        val material: Material,
        val parent: Entity,
        val pos: Vec3 = Vec3.ZERO,
        val rot: Quat = Quat.IDENTITY,
        val tierTag: Int = 0, // 0=always, 1=medium+high, 2=high-only
    )

    suspend fun build(
        context: Context,
        skyRoot: Entity,
        worldRoot: Entity,
        rigRoot: Entity,
        onProgress: (SceneLoadProgress) -> Unit,
    ): AbyssalSceneHandle {
        val t0 = SystemClock.elapsedRealtime()
        onProgress(SceneLoadProgress("Compiling underwater shaders…", 0.08f))

        // 1. Load metadata & SDF collision field in background
        val (worldMeta, collisionField) = withContext(Dispatchers.Default) {
            val metaBytes = BinaryMeshLoader.readAssetBytes(context, "abyssal/world_meta.bin")
            val sdfBytes = BinaryMeshLoader.readAssetBytes(context, "abyssal/sdf_collision.bin")
            WorldMeta.fromBytes(metaBytes) to CollisionField.fromBytes(
                sdfBytes, BinaryMeshLoader.readAssetBytes(context, "abyssal/obstacles.bin"),
            )
        }
        yield()

        val metaLoaded = if (DEBUG_DIAGNOSTICS) SystemClock.elapsedRealtime() else 0L
        // 2. Load compiled ShaderGraph bundle & four linear textures on Main thread
        val materials = AbyssalMaterials.load()
        val materialsLoaded = if (DEBUG_DIAGNOSTICS) SystemClock.elapsedRealtime() else 0L
        yield()

        onProgress(SceneLoadProgress("Sculpting abyssal canyons…", 0.22f))

        // 3. Plan all static & GPU-animated mesh layers
        val entries = mutableListOf<MeshEntry>()
        entries += MeshEntry("abyssal_sky.bin", "AbyssalSky", materials.skyMat, skyRoot)
        entries += MeshEntry("water_surface.bin", "OceanSurface", materials.waterMat, worldRoot)
        for (tile in 0 until 9) {
            entries += MeshEntry("terrain_$tile.bin", "TerrainTile_$tile", materials.solidTerrainMat, worldRoot)
        }
        entries += MeshEntry(
            assetName = "whale_tail.bin",
            entityName = "WhaleTail",
            material = materials.solidPropMat,
            parent = worldRoot,
            pos = Viewpoints.whaleTailPosition(worldMeta),
            rot = Viewpoints.WHALE_TAIL_ROTATION,
        )
        entries += MeshEntry(
            assetName = "shipwreck.bin",
            entityName = "Shipwreck",
            material = materials.solidPropMat,
            parent = worldRoot,
            pos = Viewpoints.SHIPWRECK_POSITION,
            rot = Viewpoints.SHIPWRECK_ROTATION,
        )
        entries += MeshEntry("rocks_floating.bin", "FloatingStones", materials.solidPropMat, worldRoot)
        entries += MeshEntry("rocks_static.bin", "ReefRocks", materials.solidPropMat, worldRoot, tierTag = 1)
        entries += MeshEntry("sponges.bin", "BarrelSponges", materials.solidPropMat, worldRoot)
        entries += MeshEntry("corals.bin", "LuminousCorals", materials.solidPropMat, worldRoot)
        entries += MeshEntry("corals_extra.bin", "LuminousCoralsExtra", materials.solidPropMat, worldRoot, tierTag = 1)
        entries += MeshEntry("reef_micro_core.bin", "ReefMicroCore", materials.solidPropMat, worldRoot)
        entries += MeshEntry("reef_micro_extra.bin", "ReefMicroExtra", materials.solidPropMat, worldRoot, tierTag = 1)
        entries += MeshEntry("vents.bin", "HydrothermalVents", materials.solidPropMat, worldRoot)
        entries += MeshEntry("kelp_core.bin", "KelpForestCore", materials.floraMat, worldRoot)
        entries += MeshEntry("kelp_extra.bin", "KelpForestExtra", materials.floraMat, worldRoot, tierTag = 2)
        entries += MeshEntry("seagrass_anemones.bin", "SeagrassAndAnemones", materials.floraMat, worldRoot)
        entries += MeshEntry("jellyfish.bin", "BioluminescentJellyfish", materials.jellyMat, worldRoot)
        entries += MeshEntry("jellyfish_bg.bin", "BioluminescentJellyfishBg", materials.jellyMat, worldRoot, tierTag = 1)
        entries += MeshEntry("fish_schools.bin", "FishSchools", materials.fishMat, worldRoot)
        entries += MeshEntry("god_rays.bin", "VolumetricGodRays", materials.godRaysMat, worldRoot)
        entries += MeshEntry("vent_plumes.bin", "HydrothermalPlumes", materials.godRaysMat, worldRoot, tierTag = 1)
        entries += MeshEntry("bubbles.bin", "BubbleVents", materials.bubblesMat, worldRoot)
        entries += MeshEntry("glints.bin", "BioluminescentGlints", materials.particlesMat, worldRoot, tierTag = 1)
        entries += MeshEntry("near_plankton.bin", "NearPlankton", materials.particlesMat, worldRoot, tierTag = 1)
        entries += MeshEntry("tyndall_dust.bin", "TyndallDust", materials.particlesMat, worldRoot, tierTag = 2)
        entries += MeshEntry("marine_snow.bin", "MarineSnow", materials.particlesMat, worldRoot, tierTag = 1)

        var totalVerts = 0
        var totalTris = 0
        var entityCount = 0
        val mediumAndHigh = mutableListOf<Entity>()
        val highOnly = mutableListOf<Entity>()

        val cells = mutableListOf<ReefCell>()
        val entryEye = Viewpoints.buildAll(worldMeta).first().position
        val study = createFrameStudy(entryEye)
        var deferred = 0
        var deferredTriangles = 0
        // A bounded pipeline keeps disk reads on a single worker while the
        // main thread uploads the previous batch. Backpressure caps RAM.
        coroutineScope {
            val decoded = Channel<List<AbymPayload>>(capacity = 3)
            launch(Dispatchers.Default) {
                for (entry in entries) {
                    val raw = BinaryMeshLoader.readAssetBytes(context, "abyssal/${entry.assetName}")
                    decoded.send(BinaryMeshLoader.records(entry.entityName, raw))
                }
                decoded.close()
            }
            for ((idx, entry) in entries.withIndex()) {
                val parts = decoded.receive()
                val range = when (entry.assetName) {
                    "jellyfish.bin", "jellyfish_bg.bin" -> 125f
                    "god_rays.bin" -> 128f
                    // Particle billboards collapse at 110 m. Bounds also cover the
                    // maximum plant sway and the shared stereo centre.
                    "glints.bin" -> 110f
                    "fish_schools.bin" -> 124f
                    "reef_micro_core.bin", "reef_micro_extra.bin" -> 86f
                    else -> if (entry.assetName.startsWith("terrain_")) 230f else 132f
                }
                onProgress(SceneLoadProgress("正在构建深海生态", 0.22f + 0.64f * idx / entries.size))
                for ((i, part) in parts.withIndex()) {
                    if (part.distant) continue
                    if (parts.size > 1) {
                        val far = parts.getOrNull(i+1)?.takeIf { it.distant }
                        val closeLimit = if (entry.assetName == "kelp_core.bin") 45f else 33f
                        // The upload closure must not retain the original mesh byte array.
                        val studyFar = DEBUG_DIAGNOSTICS && study?.distant(part) == true
                        val cell = ReefCell(part, far, entry.tierTag, range, entryEye, closeLimit) { payload, visible ->
                            val mesh = BinaryMeshLoader.uploadToGpu(payload).mesh
                            val entity = ModelEntity(mesh, entry.material).apply {
                                setName(payload.name)
                                if (!visible) enabled = false
                            }
                            entry.parent.addChild(entity)
                            study?.track(entry.assetName, entity, cell = true, far = studyFar) ?: CellDisplay { entity.enabled = it }
                        }
                        cells.add(cell)
                        totalVerts += part.vertexCount + (far?.vertexCount ?: 0)
                        totalTris += (part.indexCount + (far?.indexCount ?: 0))/3
                        if (far != null && cell.deferredTriangles == 0) entityCount++
                        if (cell.deferredTriangles != 0) {
                            deferred++
                            if (DEBUG_DIAGNOSTICS) deferredTriangles += cell.deferredTriangles
                        }
                        entityCount++
                        if (entityCount % 24 == 0) yield()
                        continue
                    }
                    val uploaded = BinaryMeshLoader.uploadToGpu(part)
                    totalVerts += uploaded.vertexCount
                    totalTris += uploaded.triangleCount
                    val entity = ModelEntity(uploaded.mesh, entry.material).apply { setName(part.name) }
                    if (entry.pos != Vec3.ZERO || entry.rot != Quat.IDENTITY) {
                        val q = entry.rot.normalized()
                        entity.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(entry.pos.x, entry.pos.y, entry.pos.z))
                            setQuaternion(SQuat(q.x, q.y, q.z, q.w))
                        }
                    }
                    entry.parent.addChild(entity)
                    study?.track(entry.assetName, entity)
                    entityCount++
                    when {
                        entry.tierTag == 1 -> mediumAndHigh += entity
                        entry.tierTag == 2 -> highOnly += entity
                    }
                    if (entityCount % 24 == 0) yield()
                }
            }
        }

        onProgress(SceneLoadProgress("Awakening manta rays…", 0.89f))
        val mantaPayload = withContext(Dispatchers.Default) {
            val raw = BinaryMeshLoader.readAssetBytes(context, "abyssal/manta.bin")
            BinaryMeshLoader.decode("MantaRayMesh", raw)
        }
        val mantaUpload = BinaryMeshLoader.uploadToGpu(mantaPayload)
        totalVerts += mantaUpload.vertexCount
        totalTris += mantaUpload.triangleCount * MantaOrbit.SPECS.size

        val mantaEntities: List<Entity> = MantaOrbit.SPECS.mapIndexed { i, spec ->
            val pose = MantaOrbit.evaluate(spec, 0f)
            val entity = ModelEntity(mantaUpload.mesh, materials.mantaMats[i]).apply {
                setName("MantaRay_$i")
            }
            val q = pose.rotation.normalized()
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pose.position.x, pose.position.y, pose.position.z))
                setQuaternion(SQuat(q.x, q.y, q.z, q.w))
                setScaleVector(Vector3(pose.scale, pose.scale, pose.scale))
            }
            worldRoot.addChild(entity)
            entityCount++
            entity
        }
        yield()

        // 4b. Upload the 28m Abyssal Leviathan & its child bioluminescent spirit aura
        onProgress(SceneLoadProgress("Awakening the Abyssal Leviathan…", 0.93f))
        val (leviathanPayload, leviathanAuraPayload) = withContext(Dispatchers.Default) {
            val bodyRaw = BinaryMeshLoader.readAssetBytes(context, "abyssal/leviathan.bin")
            val auraRaw = BinaryMeshLoader.readAssetBytes(context, "abyssal/leviathan_aura.bin")
            BinaryMeshLoader.decode("AbyssalLeviathan", bodyRaw) to
                BinaryMeshLoader.decode("AbyssalLeviathanAura", auraRaw)
        }
        val leviathanUpload = BinaryMeshLoader.uploadToGpu(leviathanPayload)
        val leviathanAuraUpload = BinaryMeshLoader.uploadToGpu(leviathanAuraPayload)
        totalVerts += leviathanUpload.vertexCount + leviathanAuraUpload.vertexCount
        totalTris += leviathanUpload.triangleCount + leviathanAuraUpload.triangleCount

        val initialLeviathanPose = LeviathanOrbit.evaluate(0f)
        val leviathanEntity = ModelEntity(leviathanUpload.mesh, materials.leviathanMat).apply {
            setName("AbyssalLeviathan")
        }
        val lq = initialLeviathanPose.rotation.normalized()
        leviathanEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(initialLeviathanPose.position.x, initialLeviathanPose.position.y, initialLeviathanPose.position.z))
            setQuaternion(SQuat(lq.x, lq.y, lq.z, lq.w))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        worldRoot.addChild(leviathanEntity)
        entityCount++

        val leviathanAuraEntity = ModelEntity(leviathanAuraUpload.mesh, materials.leviathanAuraMat).apply {
            setName("AbyssalLeviathanAura")
        }
        leviathanAuraEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 0f, 0f))
            setQuaternion(SQuat(0f, 0f, 0f, 1f))
            setScaleVector(Vector3(1f, 1f, 1f))
        }
        leviathanEntity.addChild(leviathanAuraEntity)
        mediumAndHigh += leviathanAuraEntity
        entityCount++
        yield()

        // 5. Generate & upload ultra-lightweight dual-hand wisps, volumetric dive torch & pooled sonar shells
        onProgress(SceneLoadProgress("Tuning bioluminescent dive tools…", 0.97f))
        val (leftWispPayload, rightWispPayload, torchPayload, sonarPayload) = withContext(Dispatchers.Default) {
            Quadruple(
                InteractMeshFactory.buildHandWispPayload("HandWispLeft", includeSteerFilament = true),
                InteractMeshFactory.buildHandWispPayload("HandWispRight", includeSteerFilament = false),
                InteractMeshFactory.buildTorchConePayload("DiveTorchCone"),
                InteractMeshFactory.buildSonarShellPayload("SonarRippleShell"),
            )
        }
        val leftWispUpload = BinaryMeshLoader.uploadToGpu(leftWispPayload)
        val rightWispUpload = BinaryMeshLoader.uploadToGpu(rightWispPayload)
        val torchUpload = BinaryMeshLoader.uploadToGpu(torchPayload)
        val sonarUpload = BinaryMeshLoader.uploadToGpu(sonarPayload)
        totalVerts += leftWispUpload.vertexCount + rightWispUpload.vertexCount +
            torchUpload.vertexCount + sonarUpload.vertexCount
        totalTris += leftWispUpload.triangleCount + rightWispUpload.triangleCount +
            torchUpload.triangleCount + sonarUpload.triangleCount * SonarSystem.MAX_WAVES

        val handWispLeft = ModelEntity(leftWispUpload.mesh, materials.handWispLeftMat).apply {
            setName("HandWispLeft")
            enabled = false
        }
        rigRoot.addChild(handWispLeft)
        entityCount++

        val handWispRight = ModelEntity(rightWispUpload.mesh, materials.handWispRightMat).apply {
            setName("HandWispRight")
            enabled = false
        }
        rigRoot.addChild(handWispRight)
        entityCount++

        val torchCone = ModelEntity(torchUpload.mesh, materials.torchConeMat).apply {
            setName("DiveTorchCone")
            enabled = false
        }
        rigRoot.addChild(torchCone)
        entityCount++

        val sonarShells = List(SonarSystem.MAX_WAVES) { idx ->
            ModelEntity(sonarUpload.mesh, materials.sonarShellMats[idx]).apply {
                setName("SonarRipple_$idx")
                enabled = false
            }.also {
                worldRoot.addChild(it)
                entityCount++
            }
        }
        yield()

        val elapsed = SystemClock.elapsedRealtime() - t0
        if (DEBUG_DIAGNOSTICS) Log.i(TAG, "StartupMs metadata=${metaLoaded-t0} materials=${materialsLoaded-metaLoaded} " +
            "meshes=${elapsed-(materialsLoaded-t0)} deferred=$deferred deferredTris=$deferredTriangles")
        onProgress(SceneLoadProgress("Abyssal Garden ready", 1f))
        if (DEBUG_DIAGNOSTICS) Log.i(
            TAG,
            "Scene built in ${elapsed}ms: initialEntities=$entityCount allVerts=$totalVerts allTris=$totalTris whaleGroundY=${worldMeta.whaleGroundY}",
        )

        return AbyssalSceneHandle(
            skyRoot = skyRoot,
            worldRoot = worldRoot,
            rigRoot = rigRoot,
            materials = materials,
            worldMeta = worldMeta,
            collisionField = collisionField,
            mantaEntities = mantaEntities,
            leviathanEntity = leviathanEntity,
            handWispLeft = handWispLeft,
            handWispRight = handWispRight,
            torchCone = torchCone,
            sonarShells = sonarShells,
            highDetailOnlyEntities = highOnly,
            mediumAndHighEntities = mediumAndHigh,
            visibility = ReefVisibility(cells, entryEye),
            study = study,
            totalEntities = entityCount + deferred,
            totalVertices = totalVerts,
            totalTriangles = totalTris,
            loadTimeMs = elapsed,
        )
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
