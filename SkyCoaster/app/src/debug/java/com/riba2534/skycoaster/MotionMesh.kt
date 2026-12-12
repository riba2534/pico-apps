package com.riba2534.skycoaster

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import java.nio.ByteOrder

/** One texture and mesh per explicit debug trial. The native buttons remain on the attachment. */
internal class MotionMesh {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        color=android.graphics.Color.WHITE
        textSize=MotionStream.FONT
        textAlign=Paint.Align.CENTER
    }
    val stream=MotionStream(FloatArray(MotionStream.GLYPHS.length) { i ->
        val ch=MotionStream.GLYPHS[i].toString()
        check(ch==" " || paint.hasGlyph(ch))
        paint.measureText(ch)/MotionStream.FONT
    })

    private val texture=with(MotionStream) {
        val page=createBitmap(W,H)
        // Composite antialiased coverage into the panel colour before generating mip levels.
        val indigo=0xff10283a.toInt()
        page.eraseColor(indigo)
        page.setHasAlpha(false)
        val canvas=Canvas(page)
        val baseline=(paint.ascent()+paint.descent())*.5f
        // Reinforce the two thinnest marks before mip generation, without changing advances.
        val fineStroke=Paint(paint).apply { style=Paint.Style.STROKE; strokeWidth=2f }
        // Reserve a mirrored lower half so either vertical UV convention yields upright digits.
        repeat(2) {
            for(face in stream.faces) {
                var left=face.u-face.span*.5f
                for(c in face.text) {
                    val width=stream.advance(c)
                    val x=left+width*.5f
                    val y=face.v-baseline
                    if(c!=' ') canvas.drawText(c.toString(),x,y,paint)
                    if(c=='·' || c=='/') canvas.drawText(c.toString(),x,y,fineStroke)
                    left+=width
                }
            }
            canvas.scale(1f,-1f,0f,H*.5f)
        }
        val x=cap.u.toInt()
        val y=cap.v.toInt()
        check(!page.hasAlpha() && page[x,y]==indigo && page[x,H-1-y]==indigo)
        TextureResource.create(page,TextureCreateOption().apply { mipmapMode=TextureMipmapMode.GENERATE_ALL })
    }

    private val material=UnlitMaterial.create(BlendingMode.OPAQUE).apply {
        setDepthTest(true)
        setDepthWrite(true)
        setBaseColor(Color4(1f,1f,1f,1f))
        setBaseColorTextureParameter(MaterialTextureParameter(texture,MaterialTextureSampler().apply {
            minFilter=SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter=SamplerMagFilter.LINEAR
            sWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
        },0))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
    }

    private val mesh=with(MotionStream) {
        val layout=RawMeshDescriptorBuilder().use { b ->
            fun attribute(a: MeshVertexAttribute,t: MeshVertexAttributeType,at: Int) {
                b.streamAttribute(RawMeshStreamAttribute(a,t,false,at,0))
            }
            b.streamLayout(RawMeshStreamLayout(0,0,STRIDE))
            b.streamLayout(RawMeshStreamLayout(1,0,4))
            attribute(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,0)
            attribute(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,12)
            attribute(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,24)
            b.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR,
                MeshVertexAttributeType.UBYTE4,true,0,1))
            b.boundingBox(BoundingBox(Vector3(0f,0f,0f),Vector3(.74f,.095f,.01f)))
                .vertexCount(COUNT).indexCount(6*QUADS).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .addSubMesh(0,6*QUADS,0,"readout",PrimitiveType.TRIANGLES).isDynamic(true).build()
        }
        layout.use { d ->
            RawMesh.create(d).use { raw ->
                check(raw.isValid())
                check(raw.populateVertexBuffer(0) { stream.write(it) })
                check(raw.populateVertexBuffer(1) { paintWhite(it) })
                check(raw.populateIndicesBuffer {
                    val indices=it.order(ByteOrder.nativeOrder()).asIntBuffer()
                    repeat(QUADS) { index ->
                        val n=index*4
                        indices.put(n).put(n+1).put(n+2).put(n).put(n+2).put(n+3)
                    }
                    true
                })
                MeshResource.createWithRawMesh(raw,"coaster-motion")
            }
        }
    }
    val entity=ModelEntity(mesh,material).apply { enabled=false }
    fun isOpaque()=material.getBlendingMode()==BlendingMode.OPAQUE &&
        material.getDepthTest() && material.getDepthWrite()
    fun upload()=mesh.updateRawMeshVertexBuffer(0) { stream.write(it) }
}
