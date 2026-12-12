package com.riba2534.oilpaint3d.render

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.MeshResource
import com.riba2534.oilpaint3d.interaction.SceneMagicSimulation
import com.riba2534.oilpaint3d.interaction.SpatialBrushRingBuffer
import com.riba2534.oilpaint3d.oil.Quat
import com.riba2534.oilpaint3d.oil.Vec3
import com.riba2534.oilpaint3d.scene.SharedOilMaterials
import kotlinx.coroutines.yield

/**
 * Shared dynamic RawMesh host for dual-controller 3D impasto air-painting ribbons,
 * Autumn swirling impasto leaves, and Aurora/Autumn luminous FX (star-snow, lantern bead, sunbeam dust).
 *
 * Zero-FPS-regression guarantees:
 * - Mounted under a single shared [root] synced with the active scene's `worldRoot` (no duplicate VRAM).
 * - Fixed vertex capacity matching each pool; inactive slots collapse to zero-area quads.
 * - When a pool is idle (`activeCount == 0`), skips GPU vertex upload AND disables the entity (0 draw calls).
 */
class InteractiveFxHost private constructor(
    val root: Entity,
    private val brushEntity: Entity,
    private val brushMesh: MeshResource,
    private val brushBuilder: StrokeMeshBuilder,
    private val leavesEntity: Entity,
    private val leavesMesh: MeshResource,
    private val leavesBuilder: StrokeMeshBuilder,
    private val lampEntity: Entity,
    private val lampMesh: MeshResource,
    private val lampBuilder: StrokeMeshBuilder,
    private val glowEntity: Entity,
    private val glowMesh: MeshResource,
    private val glowBuilder: StrokeMeshBuilder,
) {
    private var brushShown = false
    private var leavesShown = false
    private var lampShown = false
    private var glowShown = false

    fun syncWorldTransform(worldPos: Vec3, worldRot: Quat) {
        root.transform().apply {
            setPosition(worldPos.sdk())
            setQuaternion(worldRot.sdk())
        }
    }

    fun hideAll() {
        setShown(lampEntity, false) { lampShown = it }
        setShown(brushEntity, false) { brushShown = it }
        setShown(leavesEntity, false) { leavesShown = it }
        setShown(glowEntity, false) { glowShown = it }
    }

    fun updateMeshes(
        brush: SpatialBrushRingBuffer,
        magic: SceneMagicSimulation,
        eyePos: Vec3,
        dynFrame: Int,
        paintingNow: Boolean,
    ) {
        // 1) Air-painted 3D impasto brushstrokes: update every frame while actively painting, or 30Hz while fading
        val wantBrush = brush.activeCount > 0
        if (wantBrush) {
            if (paintingNow || (brush.isDirty && (dynFrame and 1) == 0)) {
                brush.writeToMesh(brushBuilder, eyePos, initial = false)
                RawMeshFactory.updateDynamicVertices(brushMesh, brushBuilder)
            }
            setShown(brushEntity, true) { brushShown = it }
        } else {
            setShown(brushEntity, false) { brushShown = it }
        }

        // 2) Autumn vortex 3D impasto leaves + 3) Luminous FX: run on the FREE dynFrame % 3 == 2 slot!
        val isFreeSlot = dynFrame % 3 == 2
        val wantLeaves = magic.hasVisibleLeafFx
        if (wantLeaves) {
            if (isFreeSlot || !leavesShown) {
                magic.writeLeavesToMesh(leavesBuilder, eyePos, initial = false)
                RawMeshFactory.updateDynamicVertices(leavesMesh, leavesBuilder)
            }
            setShown(leavesEntity, true) { leavesShown = it }
        } else {
            setShown(leavesEntity, false) { leavesShown = it }
        }

        if (magic.showHandLanternBead) {
            magic.writeLantern(lampBuilder, eyePos)
            setShown(lampEntity, RawMeshFactory.updateDynamicVertices(lampMesh, lampBuilder)) { lampShown = it }
        } else if (lampShown) setShown(lampEntity, false) { lampShown = it }

        val wantGlow = magic.hasVisibleGlowFx
        if (wantGlow) {
            if (isFreeSlot || !glowShown) {
                magic.writeGlowToMesh(glowBuilder, eyePos, initial = false)
                RawMeshFactory.updateDynamicVertices(glowMesh, glowBuilder)
            }
            setShown(glowEntity, true) { glowShown = it }
        } else {
            setShown(glowEntity, false) { glowShown = it }
        }
    }

    private inline fun setShown(entity: Entity, want: Boolean, updateFlag: (Boolean) -> Unit) {
        if (entity.selfEnabled != want) {
            entity.enabled = want
        }
        updateFlag(want)
    }

    companion object {
        suspend fun create(
            shared: SharedOilMaterials,
            brush: SpatialBrushRingBuffer,
            magic: SceneMagicSimulation,
        ): InteractiveFxHost {
            val root = Entity().apply { setName("oilPaintInteractiveFxRoot") }

            val brushBuilder = StrokeMeshBuilder(brush.capacity)
            brush.writeToMesh(brushBuilder, Vec3.ZERO, initial = true)
            val brushMesh = RawMeshFactory.create(brushBuilder, "air_paint_strokes", dynamic = true)
            val brushEnt = ModelEntity(brushMesh, shared.impastoFading).apply {
                setName("air_paint_strokes")
                enabled = false
            }
            root.addChild(brushEnt)
            yield()

            val leavesBuilder = StrokeMeshBuilder(magic.leafPoolCapacity)
            magic.writeLeavesToMesh(leavesBuilder, Vec3.ZERO, initial = true)
            val leavesMesh = RawMeshFactory.create(leavesBuilder, "vortex_impasto_leaves", dynamic = true)
            val leavesEnt = ModelEntity(leavesMesh, shared.impastoFading).apply {
                setName("vortex_impasto_leaves")
                enabled = false
            }
            root.addChild(leavesEnt)
            yield()

            val lampBuilder = StrokeMeshBuilder(2)
            magic.writeLantern(lampBuilder, Vec3.ZERO, initial = true)
            val lampMesh = RawMeshFactory.create(lampBuilder, "hand_lantern", dynamic = true)
            val lamp = ModelEntity(lampMesh, shared.glowAdditive).apply { enabled = false }
            root.addChild(lamp)

            val glowBuilder = StrokeMeshBuilder(magic.glowPoolCapacity)
            magic.writeGlowToMesh(glowBuilder, Vec3.ZERO, initial = true)
            val glowMesh = RawMeshFactory.create(glowBuilder, "interactive_glow_fx", dynamic = true)
            val glowEnt = ModelEntity(glowMesh, shared.glowAdditive).apply {
                setName("interactive_glow_fx")
                enabled = false
            }
            root.addChild(glowEnt)
            yield()

            return InteractiveFxHost(
                root = root,
                brushEntity = brushEnt,
                brushMesh = brushMesh,
                brushBuilder = brushBuilder,
                leavesEntity = leavesEnt,
                leavesMesh = leavesMesh,
                leavesBuilder = leavesBuilder,
                lampEntity = lamp,
                lampBuilder = lampBuilder,
                lampMesh = lampMesh,
                glowEntity = glowEnt,
                glowMesh = glowMesh,
                glowBuilder = glowBuilder,
            )
        }
    }
}
