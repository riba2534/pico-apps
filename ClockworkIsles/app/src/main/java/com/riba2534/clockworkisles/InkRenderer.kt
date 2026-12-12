package com.riba2534.clockworkisles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import kotlinx.coroutines.*

private fun GlyphBook.paint(): Bitmap {
    val bitmap = createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
        textSize = GlyphBook.SIZE
        textAlign = Paint.Align.CENTER
    }
    val canvas = Canvas(bitmap)
    val baseline = -(brush.ascent()+brush.descent())*.5f
    // The SDK may flip the texture vertically. Both halves map to the same upright glyphs.
    repeat(2) { half ->
        if (half==1) canvas.scale(1f,-1f,0f,height*.5f)
        glyphs.forEachIndexed { i,c ->
            brush.color = if (gold(i)) 0xffefc888.toInt() else 0xffffffff.toInt()
            canvas.drawText(c.toString(),centerX(i),centerY(i)+baseline,brush)
        }
    }
    return bitmap
}

internal class InkRenderer(private val state: InkState) {
    private var node: ModelEntity? = null
    private var texture: TextureResource? = null
    private var material: UnlitMaterial? = null
    private var resource: MeshResource? = null
    private lateinit var ink: InkMesh
    private var active: InkMount? = null

    suspend fun prepare(root: Entity, layouts: List<List<Part>>) {
        try {
            val glyphs = GlyphBook(layouts)
            val image = withContext(Dispatchers.Default) { glyphs.paint() }
            val atlas = TextureResource.create(image,TextureCreateOption().apply {
                name="workshopLetters"
                colorSpace=TextureColorSpace.SRGB
                textureEncoding=TextureEncoding.SRGB
            })
            texture = atlas
            yield()
            val sampler = MaterialTextureSampler().apply {
                minFilter=SamplerMinFilter.LINEAR
                magFilter=SamplerMagFilter.LINEAR
                sWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
                tWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
            }
            val paint = UnlitMaterial.create(BlendingMode.FADE)
            material = paint
            paint.setBaseColor(Color4(1f,1f,1f,1f))
            paint.setBaseColorTextureParameter(MaterialTextureParameter(atlas,sampler,0))
            paint.setCullingMode(MaterialCullingMode.NONE)
            paint.setDepthTest(true)
            paint.setDepthWrite(false)
            paint.setApplyToneMapping(false)
            ink = InkMesh(glyphs)
            // Give the runtime real initial triangles even before Compose has measured the slots.
            val seed = InkBox(0f,0f,.2f,.02f)
            ink.update(Hud(titles.first()),InkLayout(seed,seed,null))
            val mesh = upload("workshopLetters",ink.mesh,true)
            resource = mesh
            node = ModelEntity(mesh,paint).also {
                it.enabled=false
                it.components[SortAsUIElementComponent::class.java] = SortAsUIElementComponent(0f)
                root.addChild(it)
                it.transform().apply {
                    setPosition(ink.origin(panelPose).native())
                    setQuaternion(panelPose.q.native())
                    setScaleVector((V(1f,1f,1f)*panelPose.scale).native())
                }
            }
            state.available = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.available = false
        }
    }

    fun sync(hud: FolioState): Boolean {
        val frame = hud.frame
        val mount = state.forFrame(frame)
        val layout = mount?.layout
        if (mount==null || layout==null) {
            if (active!=null) {
                node?.enabled=false
                active?.primary=null
                active?.visible=false
                active=null
            }
            return false
        }
        try {
            val written = ink.update(frame,layout)
            if (written) {
                check(resource!!.updateRawMeshVertexBuffer(0) { it.put(ink.mesh.vertices); true })
            }
            if (mount.withAction && mount.primary!==hud.primary) mount.primary=hud.primary
            if (active!==mount) {
                active?.primary=null
                active?.visible=false
                node!!.enabled=true
                active=mount
                mount.visible=true
            }
            return written
        } catch (_: Exception) {
            // An unsupported glyph, texture or mesh update must never hide instructions.
            node?.enabled=false
            active?.primary=null
            active?.visible=false
            active=null
            mount.primary=null
            mount.visible=false
            state.available=false
            return false
        }
    }

    fun release() {
        resource?.close()
        material?.close()
        texture?.close()
    }
}
