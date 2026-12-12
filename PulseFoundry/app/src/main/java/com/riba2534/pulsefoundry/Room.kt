package com.riba2534.pulsefoundry

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

fun P.vector() = Vector3(x,y,z)
fun pitch(a: Float)=Quat(sin(a*.5f),0f,0f,cos(a*.5f))
fun yaw(a: Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
fun Entity.transform()=components[TransformComponent::class.java]!!
fun Entity.show(on: Boolean) { if(selfEnabled!=on) enabled=on }

// The raw stream matches studio.py byte for byte. Only glass and contact shadows use blending.
private fun Mesh.upload(): MeshResource {
    val desc=RawMeshDescriptorBuilder().use { b ->
        b.streamLayout(RawMeshStreamLayout(bufferSlot=0,baseOffset=0,stride=48))
        fun field(attr: MeshVertexAttribute, type: MeshVertexAttributeType, offset: Int) {
            b.streamAttribute(RawMeshStreamAttribute(attribute=attr,valueType=type,isNormalized=false,
                recordByteOffset=offset,streamLayoutIndex=0))
        }
        field(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,0)
        field(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,12)
        field(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,24)
        field(MeshVertexAttribute.COLOR,MeshVertexAttributeType.FLOAT4,32)
        b.vertexCount(vertices).indexCount(indices).indexType(MeshIndexSizeType.UNSIGNED_INT)
            .isDynamic(false).boundingBox(BoundingBox(((hi+lo)*.5f).vector(),((hi-lo)*.5f+P(.002f,.002f,.002f)).vector()))
            .addSubMesh(0,indices,0,name,PrimitiveType.TRIANGLES).build()
    }
    return desc.use { d ->
        RawMesh.create(d).use { raw ->
            check(raw.isValid())
            check(raw.populateVertexBuffer(0) { it.put(data,offset,vertices*48).rewind(); true })
            check(raw.populateIndicesBuffer { it.put(data,offset+vertices*48,indices*4).rewind(); true })
            MeshResource.createWithRawMesh(raw,name)
        }
    }
}

class Room(val root: Entity, bitmap: Bitmap) {
    private val texture=TextureResource.create(bitmap, TextureCreateOption().apply {
        name="FoundryAtlas"
        colorSpace=TextureColorSpace.SRGB
        textureEncoding=TextureEncoding.SRGB
        mipmapMode=TextureMipmapMode.GENERATE_ALL
    })
    private val material=createMaterial(false)
    private val transparent=createMaterial(true)
    private fun createMaterial(fade: Boolean)=UnlitMaterial.create(if(fade) BlendingMode.FADE else BlendingMode.OPAQUE).apply {
        val sampler=MaterialTextureSampler().apply {
            minFilter=SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter=SamplerMagFilter.LINEAR
            sWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
        }
        setBaseColor(Color4(1f,1f,1f,1f))
        setBaseColorTextureParameter(MaterialTextureParameter(texture,sampler,0))
        setCullingMode(MaterialCullingMode.NONE)
        setApplyToneMapping(false)
        setDepthTest(true)
        setDepthWrite(!fade)
    }
    private val entities=HashMap<String,Entity>()
    private val cues=Array(5){ArrayList<Entity>()}
    private val used=IntArray(5)
    private val moving=BooleanArray(5)
    private lateinit var heads: List<Entity>
    private lateinit var rings: List<Entity>
    private lateinit var sticks: List<Entity>
    private lateinit var plane: Entity
    private var lastPlane= -1L
    private var grid=false

    fun accept(mesh: Mesh) {
        val resource=mesh.upload()
        val finish=if(mesh.name=="glass" || mesh.name=="shadow") transparent else material
        fun create(): Entity = ModelEntity(resource,finish).also {
            it.setName(mesh.name)
            root.addChild(it)
        }
        if(mesh.name.startsWith("cue")) {
            repeat(6) {
                cues[mesh.name.last().digitToInt()] += create().apply { enabled=false }
            }
        } else entities[mesh.name]=create()
    }

    fun arrange(setup: Setup, pads: List<Pad>) {
        heads=List(5){entities.getValue("face$it")}
        rings=List(5){entities.getValue("beacon$it")}
        sticks=List(2){entities.getValue("stick$it")}
        plane=entities.getValue("flight")
        val s=setup.scale
        val scale=Vector3(s,s,s)
        // Floor contact stays fixed when moving or resizing the kit.
        val floor=-1.148f
        val offset=setup.place(P.ZERO)
        for (key in listOf("rack","shadow")) {
            val h=if(key=="rack") s else 1f
            entities.getValue(key).transform().apply {
                setScaleVector(Vector3(if(setup.left) -s else s,h,s))
                setPosition(Vector3(offset.x,floor*(1f-h),offset.z))
            }
        }
        for (pad in pads) {
            val i=pad.id
            val sourceY=(pad.center.y-offset.y)/s
            val mount=if(pad.cymbal) 0f else -.128f
            val h=(pad.center.y+s*mount-floor)/(sourceY+mount-floor)
            entities.getValue("stand$i").transform().apply {
                setPosition(Vector3(offset.x,floor*(1f-h),offset.z))
                setScaleVector(Vector3(if(setup.left) -s else s,h,s))
            }
            for(entity in listOf(entities.getValue("body$i"),heads[i],rings[i])) {
                entity.transform().apply {
                    setPosition(pad.center.vector())
                    setQuaternion(pitch(pad.pitch))
                    setScaleVector(scale)
                }
            }
            val cueScale=if(setup.lowFlash) .73f else 1f
            for (entity in cues[i]) entity.transform().apply {
                setQuaternion(pitch(pad.pitch))
                setScaleVector(Vector3(cueScale,cueScale,cueScale))
            }
        }
        clear()
        plane.transform().setPosition(Vector3(1.5f,2.18f,-12.8f))
    }

    fun clear() {
        grid=false
        moving.fill(false)
        rings.forEach { it.show(false) }
        sticks.forEach { it.show(false) }
        cues.forEach { list -> list.forEach { it.show(false) } }
    }

    fun neutral(pads: List<Pad>) {
        for (p in pads) heads[p.id].transform().apply {
            setPosition(p.center.vector())
            setQuaternion(pitch(p.pitch))
        }
        clear()
    }

    private fun drawStick(i: Int, pose: Pose?) {
        val stick=sticks[i]
        stick.show(pose!=null)
        if(pose==null) return
        val d=pose.tip-pose.grip
        val len=sqrt(d.norm2()).coerceAtLeast(.001f)
        val horizontal=atan2(-d.x,-d.z)*.5f
        val vertical=asin((d.y/len).coerceIn(-1f,1f))*.5f
        stick.transform().apply {
            setPosition(pose.grip.vector())
            setQuaternion(Quat(cos(horizontal)*sin(vertical),sin(horizontal)*cos(vertical),
                -sin(horizontal)*sin(vertical),cos(horizontal)*cos(vertical)))
            setScaleVector(Vector3(1f,1f,len/.277f))
        }
    }

    fun update(session: Session, frame: Long) {
        val take=session.take
        val setup=take.setup
        val pads=session.pads
        val active=take.chart.bars>0
        if(grid!=active) {
            grid=active
            rings.forEach { it.show(active) }
        }
        if(frame-lastPlane>=RATE/24 || frame<lastPlane) {
            val x=(frame.toDouble()/RATE*.57+11.5)%20-10
            plane.transform().setPosition(Vector3(x.toFloat(),(2.03+x*.10).toFloat(),-12.8f))
            lastPlane=frame
        }
        for(i in sticks.indices) drawStick(i,session.display(i,frame))
        for(pad in pads) {
            val i=pad.id
            val age=(frame-session.lastContact[i]).toFloat()/RATE
            val on=age in 0f..if (pad.cymbal) .82f else .19f
            if(on || moving[i]) {
                val a=if(on) session.power[i]*if(setup.lowFlash) .42f else 1f else 0f
                val transform=heads[i].transform()
                if(pad.cymbal) {
                    val swing=if(on) a*.104f*sin(age*42)*exp(-5*age) else 0f
                    transform.setQuaternion(pitch(pad.pitch+swing))
                } else {
                    val shift=if(on) -.006f*a*cos(age*147)*exp(-19*age) else 0f
                    transform.setPosition((pad.center+pad.normal*shift).vector())
                }
                moving[i]=on
            }
        }
        used.fill(0)
        session.cues(frame) { id,pos ->
            val lane=cues[id]
            if(used[id]<lane.size) {
                val cue=lane[used[id]++]
                cue.transform().setPosition(pos.vector())
                cue.show(true)
            }
        }
        for(i in cues.indices) for(k in used[i] until cues[i].size) {
            if(!cues[i][k].selfEnabled) break
            cues[i][k].enabled=false
        }
    }
}
