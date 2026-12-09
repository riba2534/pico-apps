package com.riba2534.iphoneduo.render

import android.graphics.Bitmap
import android.graphics.Color
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.GroundShadowComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.yield
import com.riba2534.iphoneduo.model.Point
import com.riba2534.iphoneduo.model.Pose
import com.riba2534.iphoneduo.model.Rotation
import kotlin.math.*

internal data class StudioSurfaces(val lime: Bitmap, val oak: Bitmap, val shadow: Bitmap)

internal fun makeStudioSurfaces(): StudioSurfaces {
    val side = 1024
    var seed = 458323
    fun noise(): Float {
        seed = seed * 1664525 + 1013904223
        return (seed ushr 24) / 255f - .5f
    }
    fun rgb(r: Float, g: Float, b: Float) = Color.rgb(r.roundToInt(), g.roundToInt(), b.roundToInt())
    val limestone = IntArray(side * side) { i ->
        val x = (i % side).toFloat() / side
        val y = (i / side).toFloat() / side
        val grain = 8f * noise() + 3f * sin(81f * x + 61f * y + 8f * sin(14f * y))
        val vein = exp(-abs(sin(7.1f * x + 6.2f * y + .7f * sin(11f * x))) * 16f) * 8f
        rgb(143f + grain + vein, 133f + grain + vein, 117f + grain + vein)
    }
    val oak = IntArray(side * side) { i ->
        val x = (i % side).toFloat() / side
        val y = (i / side).toFloat() / side
        val warping = .36f * sin(y * 10f) + .11f * sin(y * 33f + x * 21f)
        val long = sin(69f * x + warping * 3.5f)
        val grain = .7f * sin(479f * x + warping * 13f + 2.1f * long) + .3f * sin(730f * x + warping * 17f)
        val seams = if (i % side % 170 in 0..2) -22f else 0f
        val v = long * 3.2f + grain * 4.5f + noise() * 6f + seams
        rgb(130f + v, 104f + v, 76f + v)
    }
    val maskSide = 256
    val shadow = IntArray(maskSide * maskSide) { i ->
        val x = i % maskSide / (maskSide * .5f) - 1f
        val y = i / maskSide / (maskSide * .5f) - 1f
        val distance = x * x + y * y
        Color.argb((80f * exp(-4.8f * distance) * (1f - distance).coerceAtLeast(0f)).roundToInt(), 12, 9, 7)
    }
    return StudioSurfaces(
        Bitmap.createBitmap(limestone, side, side, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(oak, side, side, Bitmap.Config.ARGB_8888),
        Bitmap.createBitmap(shadow, maskSide, maskSide, Bitmap.Config.ARGB_8888),
    )
}

internal suspend fun buildStudio(backdrop: TextureResource, limeMap: TextureResource, oakMap: TextureResource, shadowMap: TextureResource): Entity {
    val root = Entity().apply { setName("VR architectural studio") }
    val sky = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColorTexture(backdrop)
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
    }
    root.addChild(ModelEntity(MeshResource.createSphere(16f), sky).apply { setName("Opaque studio cyclorama") })
    val limestone = pbr(gray(.88f), .02f, .58f).apply { setBaseColorTexture(limeMap) }
    val oak = pbr(gray(.83f), .02f, .51f).apply { setBaseColorTexture(oakMap) }
    val warmWall = pbr(tone(.24f, .216f, .181f), .03f, .70f)
    val metal = pbr(tone(.42f, .38f, .32f), .77f, .31f)
    val softbox = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(tone(.89f, .82f, .72f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
    }
    val rimLight = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(tone(.56f, .41f, .24f))
        setCullingMode(MaterialCullingMode.NONE)
    }
    val flat = Rotation.axis(Point.RIGHT, -PI.toFloat() / 2f)
    fun plane(name: String, width: Float, height: Float, at: Point, material: Material, rotation: Rotation = Rotation.IDENTITY) =
        ModelEntity(MeshResource.createPlane(width, height), material).apply { setName(name); pose(Pose(at, rotation)) }

    root.addChild(plane("Honed limestone floor", 14f, 14f, Point(0f, -.86f, -3.60f), limestone, flat).apply {
        components.set(GroundShadowComponent(false, true))
    })
    root.addChild(plane("Rear gallery wall", 12f, 3.84f, Point(0f, 1.05f, -5.47f), warmWall))
    val timberPositions = (-3..3).flatMap { i ->
        val x = i * 1.46f
        listOf(Vector3(x - .695f, -.81f, -5.40f), Vector3(x + .695f, -.81f, -5.40f),
            Vector3(x + .695f, 1.93f, -5.40f), Vector3(x - .695f, 1.93f, -5.40f))
    }
    val timber = MeshModel(timberPositions,
        (0..6).flatMap { i -> listOf(0, 1, 2, 0, 2, 3).map { it + i * 4 } },
        normals = List(28) { Vector3(0f, 0f, 1f) },
        uv0 = (0..6).flatMap { listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f)) },
    )
    root.addChild(ModelEntity(MeshResource.createWithMeshModel(timber, name = "Oak wall bays"), oak).apply { setName("Oak wall bays") })
    yield()
    root.addChild(plane("Recessed wall wash", 10.3f, .043f, Point(0f, 1.94f, -5.36f), softbox))
    root.addChild(plane("Gallery reveal left", 3.6f, 3.84f, Point(-5.09f, 1.05f, -4.35f), warmWall, Rotation.axis(Point.UP, .60f)))
    root.addChild(plane("Gallery reveal right", 3.6f, 3.84f, Point(5.09f, 1.05f, -4.35f), warmWall, Rotation.axis(Point.UP, -.60f)))
    root.addChild(plane("Left architectural light", .036f, 2.65f, Point(-3.62f, .55f, -4.34f), softbox))
    root.addChild(plane("Right architectural light", .036f, 2.65f, Point(3.62f, .55f, -4.34f), softbox))
    root.addChild(plane("Overhead softbox", 4.8f, .53f, Point(0f, 1.37f, -4.1f), softbox, flat))
    yield()

    fun plinth(name: String, height: Float, radius: Float, y: Float, material: Material) =
        ModelEntity(MeshResource.createCylinder(height, radius), material).apply {
            setName(name)
            pose(Pose(Point(0f, y, -1.64f)))
        }
    root.addChild(plinth("Plinth inset foot", .068f, .412f, -.826f, metal).apply {
        components.set(GroundShadowComponent(true, false))
    })
    root.addChild(plinth("Turned oak plinth body", .395f, .447f, -.614f, oak))
    root.addChild(plinth("Light in the plinth reveal", .006f, .447f, -.411f, rimLight))
    root.addChild(plinth("Limestone display surface", .028f, .451f, -.394f, limestone))
    root.addChild(buildShadow("Plinth contact shadow", 1.38f, 1.07f, shadowMap).apply {
        pose(Pose(Point(0f, -.858f, -1.75f), flat))
    })
    return root
}

internal fun buildShadow(name: String, width: Float, depth: Float, texture: TextureResource): Entity {
    val material = UnlitMaterial.create(BlendingMode.FADE).apply {
        setBaseColorTexture(texture)
        setApplyToneMapping(false)
        setDepthWrite(false)
        setCullingMode(MaterialCullingMode.NONE)
    }
    return ModelEntity(MeshResource.createPlane(width, depth), material).apply { setName(name) }
}
