package com.riba2534.tidepong

import android.content.Context
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

private fun V.sdk() = Vector3(x.toFloat(),y.toFloat(),z.toFloat())
private fun Q.sdk() = Quat(x.toFloat(),y.toFloat(),z.toFloat(),w.toFloat())
private fun Entity.transform() = components[TransformComponent::class.java]!!
fun Entity.move(a: Pose) {
    transform().apply {
        setPosition(a.p.sdk())
        setQuaternion(a.q.sdk())
    }
}
fun Entity.show(value: Boolean) {
    if (selfEnabled!=value) enabled = value
}
private fun Entity.size(scale: Float) = transform().setScaleVector(Vector3(scale,scale,scale))

/** 对应 tools/court.py；在后台只解包数据，主线程创建 SDK 资源。 */
private class Bay(private val bytes: ByteArray) {
    private val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val texture: String
    val vertices: Int
    val indices: Int
    private val low: V
    private val high: V
    private fun vector() = V(b.float.toDouble(),b.float.toDouble(),b.float.toDouble())

    init {
        require(b.int == 0x31594142)
        texture = String(bytes,4,12,Charsets.US_ASCII).trimEnd('\u0000')
        b.position(16)
        vertices = b.int
        indices = b.int
        low = vector()
        high = vector()
        require(indices%3==0 && b.remaining()==vertices*48+indices*4)
    }

    fun upload(name: String): MeshResource {
        val box = BoundingBox(((low+high)*.5).sdk(),((high-low)*.5+V(.004,.004,.004)).sdk())
        val desc = RawMeshDescriptorBuilder().use { builder ->
            builder.streamLayout(RawMeshStreamLayout(0,0,48))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,false,0,0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,false,12,0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,false,24,0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR,MeshVertexAttributeType.FLOAT4,false,32,0))
                .vertexCount(vertices).indexCount(indices).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .isDynamic(false).boundingBox(box).addSubMesh(0,indices,0,name,PrimitiveType.TRIANGLES).build()
        }
        return desc.use { d ->
            RawMesh.create(d).use { raw ->
                check(raw.isValid())
                check(raw.populateVertexBuffer(0) { it.put(bytes,48,vertices*48); true })
                check(raw.populateIndicesBuffer { it.put(bytes,48+vertices*48,indices*4); true })
                MeshResource.createWithRawMesh(raw,name)
            }
        }
    }
}

class Court(val root: Entity) {
    private val near = Entity().apply { setName("持拍手") }
    private val solid = Entity().apply { setName("本方球拍") }
    private val faded = Entity().apply { setName("本方球拍避让"); enabled=false }
    private val far = Entity().apply { setName("对手") }
    private val materials = mutableMapOf<String,UnlitMaterial>()
    private val textures = mutableMapOf<String,TextureResource>()
    private val nodes = mutableMapOf<String,Entity>()
    private val sparks = ArrayList<Entity>()
    private var clock = .0
    private var previous = -.1
    private var lastNear: Pose? = null
    private var lastFar: Pose? = null
    private var lastBall: Pose? = null
    private var lastTarget: V? = null
    private var opacity = 1f
    private var threadDetail = false
    private val reverse = Q.angle(UP,PI)

    private suspend fun texture(context: Context, name: String): TextureResource {
        val bitmap = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inPremultiplied = false }
            context.assets.open("$name.png").use { requireNotNull(BitmapFactory.decodeStream(it,null,options)) }
        }
        val tex = TextureResource.create(bitmap, TextureCreateOption().apply {
            this.name = name
            mipmapMode = TextureMipmapMode.GENERATE_ALL
            colorSpace = TextureColorSpace.SRGB
            textureEncoding = TextureEncoding.SRGB
        })
        bitmap.recycle()
        return tex
    }

    private suspend fun material(context: Context, name: String, transparent: Boolean): UnlitMaterial {
        val tex = textures[name] ?: texture(context,name).also { textures[name] = it }
        val sampler = MaterialTextureSampler().apply {
            minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter = SamplerMagFilter.LINEAR
            sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        }
        return UnlitMaterial.create(if (transparent) BlendingMode.FADE else BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f,1f,1f,1f))
            setBaseColorTextureParameter(MaterialTextureParameter(tex,sampler,0))
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(!transparent)
        }
    }

    suspend fun load(context: Context, progress: (Int)->Unit) {
        val parts = listOf("air","tide","ferry","floor","hall","truss","table","surface","weave","gauze",
            "blade","grip","ball","shadow","target","splash","spark")
        root.addChild(near)
        near.addChild(solid)
        near.addChild(faded)
        root.addChild(far)
        for ((i,name) in parts.withIndex()) {
            val bay = withContext(Dispatchers.IO) { Bay(context.assets.open("$name.bay").use { it.readBytes() }) }
            val key = if (name=="shadow") name else bay.texture
            val mat = materials[key] ?: material(context,bay.texture,name=="shadow" || name=="gauze").also { materials[key] = it }
            yield()
            val mesh = bay.upload(name)
            fun attach(to: Entity, label: String, style: UnlitMaterial = mat): Entity = ModelEntity(mesh,style).also {
                it.setName(label)
                to.addChild(it)
            }
            when (name) {
                "blade","grip" -> {
                    val clear = material(context,bay.texture,true)
                    materials["clear$name"] = clear
                    attach(solid,"近端$name")
                    attach(faded,"淡化$name",clear)
                    attach(far,"远端$name")
                }
                "spark" -> repeat(6) {
                    val point = attach(root,"球迹$it")
                    point.size(1f-.135f*it)
                    sparks.add(point)
                }
                else -> nodes[name] = attach(root,name)
            }
            progress((i+1)*100/parts.size)
            yield()
        }
    }

    fun render(game: Match, dt: Double, trail: Boolean, shadow: Boolean, eye: V) {
        clock += dt
        val dx = max(.0,abs(eye.x)-.89)
        val dy = eye.y-.84
        val distance2 = dx*dx+dy*dy+eye.z*eye.z
        threadDetail = distance2 < if (threadDetail) 1.55 else 1.12
        nodes.getValue("weave").show(threadDetail)
        nodes.getValue("gauze").show(!threadDetail)
        if (clock-previous>=.033) {
            previous = clock
            val tide = .046*sin(clock*.91)
            nodes.getValue("tide").transform().setPosition(V(.18*sin(clock*.48),tide,.14*cos(clock*.57)).sdk())
            nodes.getValue("ferry").transform().setPosition(V((clock*.54+35)%60-30,-1+tide,-17.0).sdk())
        }
        if (game.player!=lastNear) {
            near.move(game.player)
            lastNear = game.player
        }
        far.show(game.mode!=Mode.TARGET)
        if (game.opponent.pose!=lastFar) {
            val pose = game.opponent.pose
            far.move(Pose(pose.p,pose.q*reverse))
            lastFar = game.opponent.pose
        }
        val target = nodes.getValue("target")
        target.show(game.mode==Mode.TARGET)
        if (lastTarget!=game.target) {
            target.transform().setPosition(game.target.sdk())
            lastTarget = game.target
        }
        val p = game.ball.p
        val next = bladeOpacity(opacity,paddleOccludes(eye,game.player,p),dt)
        if (next!=opacity) {
            if (next<1f) {
                materials.getValue("clearblade").setOpacity(next)
                materials.getValue("cleargrip").setOpacity(next)
            }
            solid.show(next==1f)
            faded.show(next<1f)
            opacity = next
        }
        val ball = Pose(p,game.ball.rotation)
        val shade = nodes.getValue("shadow")
        val changed = ball!=lastBall
        shade.show(shadow)
        if (changed) {
            nodes.getValue("ball").move(ball)
            lastBall = ball
            val top = if (abs(p.x)<WIDTH && abs(p.z)<END && p.y>HEIGHT) HEIGHT else 0.0
            shade.transform().setPosition(V(p.x,top+.0007,p.z).sdk())
            shade.size((.59+min(.87,1.9*(p.y-top))).toFloat())
        }
        val age = game.time-game.landedAt
        val splash = nodes.getValue("splash")
        splash.show(shadow && age<.27)
        if (shadow && age<.27) {
            splash.transform().setPosition(game.landing.sdk())
            splash.size((.39+3.6*age).toFloat())
        }
        for (i in sparks.indices) {
            val pos = game.trail[i]
            val point = sparks[i]
            val visible = trail && pos!=null && (game.phase==Phase.LIVE || game.phase==Phase.TOSS)
            if (visible && (changed || !point.selfEnabled)) point.transform().setPosition(pos!!.sdk())
            point.show(visible)
        }
    }
}
