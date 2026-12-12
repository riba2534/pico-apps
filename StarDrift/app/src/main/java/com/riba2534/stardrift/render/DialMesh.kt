package com.riba2534.stardrift.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.riba2534.stardrift.game.Dashboard
import com.riba2534.stardrift.game.DialAtlas
import com.riba2534.stardrift.game.DialStream
import com.riba2534.stardrift.game.Face
import java.nio.ByteOrder

/** Android rasterizes the resident typefaces once, never during a lap. */
internal class DialMesh {
    private val stream = DialStream()
    private val mesh = createMesh()
    private val texture = TextureResource.create(atlas(), TextureCreateOption().apply {
        mipmapMode = TextureMipmapMode.GENERATE_ALL
    })
    private val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColorTextureParameter(MaterialTextureParameter(texture, MaterialTextureSampler().apply {
            minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter = SamplerMagFilter.LINEAR
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }, 0))
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setCullingMode(MaterialCullingMode.NONE)
        setApplyToneMapping(false)
    }
    val entity = ModelEntity(mesh, material).apply { setName("race-instruments"); enabled = false }

    fun update(value: Dashboard) = stream.update(value) {
        mesh.updateRawMeshVertexBuffer(0) { stream.write(it) }
    }

    private fun createMesh(): MeshResource {
        val count = DialStream.QUADS * 6
        val desc = RawMeshDescriptorBuilder().use { b ->
            b.streamLayout(RawMeshStreamLayout(0, 0, DialStream.STRIDE))
                .streamLayout(RawMeshStreamLayout(1, 0, DialStream.COLOR_STRIDE))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 24, 0))
                // Unlit multiplies the atlas by vertex color. Raw meshes need an explicit identity tint.
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 0, 1))
                .vertexCount(DialStream.VERTICES).indexCount(count).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(BoundingBox(Vector3(0f, 0f, 0f), Vector3(0.51f, 0.15f, 0.01f)))
                .addSubMesh(0, count, 0, "instruments", PrimitiveType.TRIANGLES).isDynamic(true).build()
        }
        return desc.use { d ->
            RawMesh.create(d).use { raw ->
                check(raw.isValid() && raw.populateVertexBuffer(0) { stream.write(it) })
                check(raw.populateVertexBuffer(1) { DialStream.writeWhite(it) })
                check(raw.populateIndicesBuffer { buffer ->
                    val out = buffer.order(ByteOrder.nativeOrder()).asIntBuffer()
                    repeat(DialStream.QUADS) {
                        val k = it * 4
                        out.put(k).put(k + 1).put(k + 2).put(k).put(k + 2).put(k + 3)
                    }
                    true
                })
                MeshResource.createWithRawMesh(raw, "race-instruments")
            }
        }
    }

    private fun atlas(): Bitmap {
        val image = createBitmap(DialAtlas.WIDTH, DialAtlas.HEIGHT)
        val canvas = Canvas(image)
        canvas.drawColor(DialAtlas.NAVY.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        val label = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        // Store both vertical conventions. Glyphs have gutters even at the smallest text size.
        repeat(2) {
            for ((i, color) in DialAtlas.bars.withIndex()) {
                val x = (i + 1.5f) * DialAtlas.CELL
                val y = 0.5f * DialAtlas.CELL
                paint.color = color.toInt()
                canvas.drawRoundRect(x - 28f, y - 9f, x + 28f, y + 9f, 4f, 4f, paint)
            }
            for (face in Face.entries) {
                paint.color = face.color.toInt()
                paint.typeface = if (face == Face.LABEL) label else bold
                paint.textSize = face.size.toFloat()
                paint.textAlign = Paint.Align.CENTER
                val dy = (paint.ascent() + paint.descent()) * 0.5f
                for (ch in face.alphabet) {
                    val index = DialAtlas.index(face, ch)
                    val x = (index % DialAtlas.COLUMNS + 0.5f) * DialAtlas.CELL
                    val y = (index / DialAtlas.COLUMNS + 0.5f) * DialAtlas.CELL
                    val glyph = ch.toString()
                    paint.textScaleX = 1f
                    paint.textScaleX = minOf(1f, (face.width(ch) - 1f) / paint.measureText(glyph))
                    canvas.drawText(glyph, x, y - dy, paint)
                }
            }
            canvas.scale(1f, -1f, 0f, DialAtlas.HEIGHT * 0.5f)
        }
        return image
    }
}
