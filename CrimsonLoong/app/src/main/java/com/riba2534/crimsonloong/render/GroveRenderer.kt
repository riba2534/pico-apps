package com.riba2534.crimsonloong.render

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Transform
import com.riba2534.crimsonloong.BuildConfig
import com.riba2534.crimsonloong.core.Tree
import com.riba2534.crimsonloong.core.Vec3

/** Two levels x three crown palettes and two trunk meshes. No entity per tree, no per-eye changes. */
class GroveRenderer(
    parent: Entity,
    trees: List<Tree>,
    meshes: Map<String, MeshResource>,
    materials: Map<String, Material>,
    factory: PbrMaterialFactory,
) {
    private class Entry(val tree: Tree, i: Int) {
        val id = "tree_$i"
        val instance = tree.record.run { MeshInstancesResource.Instance(id, Transform(pos.sdk(), quat.sdk(), scale.sdk())) }
        var near = tree.near(START, false)
        val crown = tree.species
        val trunk = if (tree.pine) "pine_trunk" else "maple_trunk"
    }
    private val entries = trees.mapIndexed { i, tree -> Entry(tree, i) }
    private val levels = Array(2) { HashMap<String, MeshInstancesResource>() }
    private var lastEye = START

    init {
        for ((key, material) in materials) {
            val meshName = when (key) {
                "crimson", "gold" -> "flora_maple_fol"
                "pine" -> "flora_pine_fol"
                else -> "flora_$key"
            }
            for (level in 0..1) {
                val name = "trees_${key}_$level"
                val list = entries.filter { it.near == (level == 1) && (it.crown == key || it.trunk == key) }
                    .map { it.instance }
                val res = factory.track(if (list.isEmpty()) MeshInstancesResource.create(name)
                    else MeshInstancesResource.create(name, list))
                levels[level][key] = res
                val mesh = meshes.getValue(if (level == 1) meshName else "${meshName}_far")
                parent.addChild(Entity().apply {
                    setName(name)
                    components.set(ModelComponent(mesh, material).apply { meshInstances = res })
                })
            }
        }
        if (BuildConfig.DEBUG) Log.i("CrimsonWorld", "grove trees=${trees.size} near=${entries.count { it.near }} batches=10")
    }

    fun update(eye: Vec3) {
        if (lastEye.distanceSqTo(eye) < 4f) return
        lastEye = eye
        for (e in entries) {
            val near = e.tree.near(eye, e.near)
            if (near == e.near) continue
            val next = levels[if (near) 1 else 0]
            val old = levels[if (near) 0 else 1]
            next.getValue(e.crown).add(e.instance)
            next.getValue(e.trunk).add(e.instance)
            old.getValue(e.crown).remove(e.id)
            old.getValue(e.trunk).remove(e.id)
            e.near = near
        }
    }

    private companion object {
        val START = Vec3(-5.8f, 12.2f, 83.5f)
    }
}
