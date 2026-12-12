package com.riba2534.skycoaster.render

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.riba2534.skycoaster.BuildConfig
import com.riba2534.skycoaster.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.*

fun V.sdk() = Vector3(x.toFloat(),y.toFloat(),z.toFloat())
fun Q.sdk() = Quat(x.toFloat(),y.toFloat(),z.toFloat(),w.toFloat())
fun Entity.place(p: V,q: Q) {
    val transform=components[TransformComponent::class.java]!!
    transform.setPosition(p.sdk())
    transform.setQuaternion(q.sdk())
}

private fun Mesh.upload(name: String): MeshResource {
    val descriptor=RawMeshDescriptorBuilder().use { builder ->
        builder.streamLayout(RawMeshStreamLayout(0,0,stride*4))
        fun attr(attr: MeshVertexAttribute, type: MeshVertexAttributeType, offset: Int) {
            builder.streamAttribute(RawMeshStreamAttribute(attr,type,false,offset,0))
        }
        attr(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,0)
        attr(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,12)
        attr(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,24)
        attr(MeshVertexAttribute.COLOR,MeshVertexAttributeType.FLOAT4,32)
        if(pbr) attr(MeshVertexAttribute.TANGENT,MeshVertexAttributeType.FLOAT4,48)
        builder.vertexCount(count).indexCount(size).indexType(MeshIndexSizeType.UNSIGNED_INT)
            .isDynamic(false).boundingBox(BoundingBox(((lo+hi)*.5).sdk(),((hi-lo)*.5+V(.01,.01,.01)).sdk()))
            .addSubMesh(0,size,0,name,PrimitiveType.TRIANGLES).build()
    }
    return descriptor.use { d ->
        RawMesh.create(d).use { m ->
            check(m.isValid())
            check(m.populateVertexBuffer(0) { it.asFloatBuffer().put(data,0,count*stride); true })
            check(m.populateIndicesBuffer { it.asIntBuffer().put(indices,0,size); true })
            MeshResource.createWithRawMesh(m,name)
        }
    }
}

private fun shadeMesh() = Mesh().apply {
    for(i in 0..4) for(j in 0..64) {
        val a=j*PI/32
        val r=.25+.14*i
        val k=vertex(V(r*cos(a),r*sin(a),-.36),Z,0x10182c,alpha=smooth(i*.25)*.78)
        if(i>0 && j>0) join(k-66,k-1,k,k-65)
    }
}

class Renderer(val track: Track) {
    val world=Entity()
    val sky=Entity()
    val mask=Entity()
    private val near=ArrayList<Entity>()
    private val far=ArrayList<Entity>()
    private val fine=BooleanArray(Way.SECTORS)
    private val drawn=BooleanArray(Way.SECTORS)
    private val centres=Array(Way.SECTORS) { track.frame(track.length*(it+.5)/Way.SECTORS).p }
    private val car=Entity()
    private lateinit var bar: Entity
    private val trucks=Array(2) { Entity() }
    private val wheels=Array(2) { Entity() }
    private lateinit var spray: Entity
    private lateinit var clouds: Entity
    private lateinit var needle: Entity
    private lateinit var trim: UnlitMaterial
    private lateinit var ring: Entity
    private val light=DirectionalLightComponent(Color4(1f,.89f,.74f,1f),6400f)
    private val vignette=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setDepthTest(false); setDepthWrite(false); setCullingMode(MaterialCullingMode.NONE)
        setApplyToneMapping(false)
    }
    private var oldDark=-1
    private var opacity=-1
    private var target=-1
    private var lastS=Double.NaN
    private var animation=0.0
    var activeRails=0
    var triangles=0
    var vertices=0

    suspend fun build(context: Context) {
        val start=if(BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
        val way=Way(track)
        val atlas=withContext(Dispatchers.Default) {
            listOf("surface","metal","rough","normal","landscape").map { name ->
                context.assets.open("$name.png").use { BitmapFactory.decodeStream(it) }
            }
        }
        val textures=atlas.map { TextureResource.create(it) }
        val paint=PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setCullingMode(MaterialCullingMode.NONE)
            setBaseColorTexture(textures[0]); setMetallicTexture(textures[1])
            setRoughnessTexture(textures[2]); setNormalTexture(textures[3])
            setNormalScale(.75f)
        }
        fun unlit(textured: Boolean)=UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false); setCullingMode(MaterialCullingMode.NONE)
            if(textured) setBaseColorTexture(textures[0])
        }
        val solid=unlit(false)
        val surface=unlit(true)
        trim=unlit(true)
        val terrain=unlit(false).apply { setBaseColorTexture(textures[4]) }
        fun model(parent: Entity,name: String,res: MeshResource,material: Material) =
            ModelEntity(res,material).also { it.setName(name); parent.addChild(it) }
        suspend fun resource(name: String,make: ()->Mesh): MeshResource {
            val m=withContext(Dispatchers.Default) { make() }
            if(BuildConfig.DEBUG) { triangles+=m.size/3; vertices+=m.count }
            return m.upload(name)
        }
        suspend fun add(name: String,parent: Entity=world,material: Material=solid,make: ()->Mesh) =
            model(parent,name,resource(name,make),material)
        add("daylight",sky,solid,Fjord::sky)
        add("ranges",world,solid,Fjord::mountains)
        add("water",world,terrain,Fjord::sea)
        add("forest",world,terrain,Fjord::valley)
        spray=add("cascade",make=Fjord::spray)
        clouds=add("balloons",make=Fjord::air)
        add("platform",world,surface,way::station)
        add("gallery",world,terrain,way::cliff)
        add("walkway",world,surface,way::catwalk)
        add("towers",make=way::pylons)
        ring=add("star",make=way::gate)
        ring.enabled=false
        world.addChild(car)
        val reference=BuildConfig.REFERENCE_TRIM
        val shellMaterial=if(reference) paint else trim
        add("car",car,shellMaterial) { Train.cabin(reference) }
        add("hardware",car,paint,Train::hardware)
        add("dial",car,trim,Train::speedometer)
        needle=add("needle",car,solid,Train::needle)
        bar=add("lapBar",car,shellMaterial) { Train.bar(reference) }
        val bogie=resource("bogie",Train::truck)
        val tires=resource("tires",Train::wheels)
        for(i in 0..1) {
            world.addChild(trucks[i])
            model(trucks[i],"axle$i",bogie,surface)
            trucks[i].addChild(wheels[i])
            model(wheels[i],"wheels$i",tires,surface)
        }
        world.addChild(Entity().apply {
            components.set(light)
            place(O,turn(X,-1.05)*turn(Y,.64))
        })
        add("comfort",mask,vignette,::shadeMesh)
        mask.enabled=false
        for(i in centres.indices) {
            near+=add("ties$i",world,surface) { way.rails(i,true) }.apply { enabled=false }
            far+=add("span$i",world,solid) { way.rails(i,false) }.apply { enabled=false }
            if(i%3==2) yield()
        }
        if(BuildConfig.DEBUG) {
            Log.i("Sky47","built ms=${SystemClock.elapsedRealtime()-start} vertices=$vertices triangles=$triangles " +
                "inspect=${BuildConfig.INSPECT_PITCH} fullPBR=${BuildConfig.REFERENCE_TRIM} allSectors=${BuildConfig.ALL_SECTORS}")
        }
    }

    // Distinguish occasional visibility/material writes from continuous pose updates.
    var changedProperties=false
        private set
    private fun sectors(eye: V,look: V) {
        if(BuildConfig.DEBUG) activeRails=0
        for(i in centres.indices) {
            val v=centres[i]-eye
            val d=v.length()
            // A whole sector fits in a 36 m sphere. Retain the entire forward hemisphere
            // with a 2 m margin independent of eye projection, plus the adjacent sector.
            val visible=BuildConfig.ALL_SECTORS || Way.visible(centres[i],eye,look)
            val detail=d<if(fine[i]) 85.0 else 78.0
            if(drawn[i]!=visible || fine[i]!=detail) {
                if(BuildConfig.DEBUG) changedProperties=true
                near[i].enabled=visible && detail
                far[i].enabled=visible && !detail
                drawn[i]=visible; fine[i]=detail
            }
            if(BuildConfig.DEBUG && visible) activeRails++
        }
    }

    fun render(r: Ride, anchor: V, yaw: Q, head: V, gaze: Q, dt: Double): Frame {
        val s=r.renderDistance
        val f=track.frame(s)
        val seat=SeatMap(f,r.mode,yaw,anchor)
        val rotation=seat.rotation
        val eye=seat.eye
        val realEye=eye+rotation.inverse()*(head-anchor)
        val direction=rotation.inverse()*(gaze*(-Z))
        if(BuildConfig.DEBUG) changedProperties=false
        sectors(realEye,direction)
        if(s!=lastS || anchorDirty) {
            lastS=s; anchorDirty=false
            world.place(seat.translation,rotation)
            sky.place(anchor,rotation)
            car.place(f.p,f.attitude())
            needle.place(Train.dial+Y*.025,turn(Y,2.25-.045*r.renderedSpeed*3.6))
            for(i in 0..1) {
                val b=track.frame(s+if(i==0) Track.AXLE else -Track.AXLE)
                trucks[i].place(b.p,b.attitude())
                wheels[i].place(Y*Train.axleHeight,turn(X,-s/Train.TYRE))
            }
            val shade=smooth((f.mark-512)/8)*smooth((597-f.mark)/8)
            val dark=((1-.87*shade+.38*shade*cos(f.mark*PI/8).pow(4))*40).roundToInt()
            if(oldDark!=dark) {
                if(BuildConfig.DEBUG) changedProperties=true
                light.intensity=dark*160f
                val k=.08f+.92f*dark/40
                trim.setBaseColor(Color4(k,k,.15f+.85f*k,1f))
                oldDark=dark
            }
        }
        if(r.phase==Phase.LOCKING || r.phase==Phase.PLATFORM || r.phase==Phase.RESULT) {
            val pivot=Train.restraintRotation(r.restraint)
            bar.place(Train.restraintOrigin(pivot),pivot)
        }
        if(r.phase!=Phase.PAUSED) {
            animation+=dt
            clouds.place(Y*(1.75*sin(animation*.26))+X*(4.0*sin(animation*.077)),turn(Y,.0))
            val scroll=(animation*6.0)%2.8
            spray.place((X*(9.0/34)-Y)*scroll,turn(Y,.0))
        }
        val newTarget=if(r.challenge && r.next<track.targets.size && r.gap<95) r.next else -1
        if(target!=newTarget) {
            if(BuildConfig.DEBUG) changedProperties=true
            target=newTarget; ring.enabled=target>=0
            if(target>=0) track.frame(track.targets[target]).let { ring.place(it.p,it.attitude()) }
        }
        val amount=if(r.vignette) (smooth((r.renderedSpeed-7)/12)*32).roundToInt() else 0
        if(amount!=opacity) {
            if(BuildConfig.DEBUG) changedProperties=true
            opacity=amount; mask.enabled=amount>0
            if(amount>0) vignette.setOpacity(amount/32f)
        }
        if(amount>0) mask.place(head,gaze)
        return f
    }
    var anchorDirty=true
}
