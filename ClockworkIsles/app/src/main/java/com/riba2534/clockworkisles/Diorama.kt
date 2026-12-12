package com.riba2534.clockworkisles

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
import kotlin.math.*

fun V.native() = Vector3(x,y,z)
fun Q.native() = Quat(x,y,z,w)
fun Entity.transform() = components[TransformComponent::class.java]!!

internal fun upload(name: String, data: Mesh, dynamic: Boolean = false): MeshResource {
    val desc = RawMeshDescriptorBuilder().use { b ->
        fun attribute(attr: MeshVertexAttribute, type: MeshVertexAttributeType, offset: Int) {
            b.streamAttribute(RawMeshStreamAttribute(attr,type,false,offset,0))
        }
        b.streamLayout(RawMeshStreamLayout(0,0,48))
        attribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3,0)
        attribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3,12)
        attribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2,24)
        attribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.FLOAT4,32)
        b.vertexCount(data.vertices.size/48)
            .indexCount(data.indices.size/4)
            .indexType(MeshIndexSizeType.UNSIGNED_INT)
            .isDynamic(dynamic)
            .boundingBox(BoundingBox(data.bounds.mid.native(),(data.bounds.half+V(.001f,.001f,.001f)).native()))
            .addSubMesh(0,data.indices.size/4,0,name,PrimitiveType.TRIANGLES).build()
    }
    return desc.use {
        RawMesh.create(it).use { raw ->
            check(raw.isValid())
            check(raw.populateVertexBuffer(0) { buffer -> buffer.put(data.vertices); true })
            check(raw.populateIndicesBuffer { buffer -> buffer.put(data.indices); true })
            MeshResource.createWithRawMesh(raw,name)
        }
    }
}

/** Cache values locally, keeping the ECS bridge quiet while the bench is at rest. */
private class Node(val entity: Entity) {
    val transform = entity.transform()
    private var enabled = true
    private var pose: Pose? = null
    fun show(value: Boolean) {
        if (value==enabled) return
        entity.enabled = value
        enabled = value
    }
    fun place(value: Pose) {
        val old = pose
        if (old==value) return
        if (value.p!=old?.p) transform.setPosition(value.p.native())
        if (value.q!=old?.q) transform.setQuaternion(value.q.native())
        if (value.scale!=old?.scale) transform.setScaleVector(Vector3(value.scale,value.scale,value.scale))
        pose = value
    }
}

private class PieceNode(val main: Node, val drive: Node?, val leaves: List<Node>, val stand: Node, val shadow: Node) {
    fun hide() {
        main.show(false)
        stand.show(false)
        shadow.show(false)
    }
}
private val petalRot = Array(8) { yaw(it*STEP) }
private val hinges = Array(8) { petalRot[it]*V(0f,.013f,.032f) }
private val frontRing = axis(RIGHT,2*STEP)

class Diorama(private val root: Entity) {
    private val meshes = mutableMapOf<String,MeshResource>()
    private lateinit var solid: UnlitMaterial
    private lateinit var translucent: UnlitMaterial
    private lateinit var shade: UnlitMaterial
    private lateinit var texture: TextureResource
    private lateinit var levels: List<List<PieceNode>>
    private lateinit var gallery: List<Node>
    private lateinit var cursors: List<Node>
    private lateinit var lines: List<Node>
    private lateinit var platen: Node
    private lateinit var seat: Node
    private lateinit var select: Node
    private lateinit var wrong: Node
    private lateinit var beam: Node
    private lateinit var ring: Node
    private var previous = -1
    private var owner: Assembly? = null
    private var revision = -1L
    private val lineLengths = FloatArray(2)
    private var lastMark = -1L
    private var lastClock = -1f

    private fun node(key: String, parent: Entity=root, material: UnlitMaterial=solid): Node {
        val e = ModelEntity(meshes.getValue(key), material)
        e.setName(key)
        parent.addChild(e)
        return Node(e)
    }

    suspend fun bake(context: Context, progress: (Int)->Unit): List<List<Part>> {
        val (data, image, catalogue) = withContext(Dispatchers.IO) {
            val assets = context.assets
            val records = loadMeshes(assets.open("models.bin"))
            val bitmap = assets.open("craft.png").use { BitmapFactory.decodeStream(it) }
            val parts = plans(assets.open("parts.tsv").bufferedReader().use { it.readText() },records)
            Triple(records,bitmap,parts)
        }
        progress(15)
        texture = TextureResource.create(image,TextureCreateOption().apply {
            name="craft"
            colorSpace=TextureColorSpace.SRGB
            textureEncoding=TextureEncoding.SRGB
            mipmapMode=TextureMipmapMode.GENERATE_ALL
        })
        val sampler = MaterialTextureSampler().apply {
            minFilter=SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            magFilter=SamplerMagFilter.LINEAR
            sWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
            tWrapMode=SamplerWrapMode.CLAMP_TO_EDGE
        }
        fun create(alpha: Float) = UnlitMaterial.create(if (alpha==1f) BlendingMode.OPAQUE else BlendingMode.FADE).apply {
            setBaseColor(Color4(1f,1f,1f,alpha))
            setBaseColorTextureParameter(MaterialTextureParameter(texture,sampler,0))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(alpha==1f)
            setApplyToneMapping(false)
        }
        solid = create(1f)
        translucent = create(.13f)
        shade = create(.52f)
        for ((name,mesh) in data) {
            meshes[name] = upload(name,mesh)
            progress(15+meshes.size*65/data.size)
            yield()
        }
        node("workshop")
        platen = node("platen")
        levels = catalogue.mapIndexed { level,layout ->
            val group = layout.map { part ->
                val e = node(part.key)
                e.show(false)
                val d = if (part.motion=="still") null else node(part.motion,e.entity)
                val leaves = if (part.key=="0_2") List(8) { node("leaf",e.entity) } else emptyList()
                PieceNode(e,d,leaves,node(part.stand),node(part.footprint,material=shade)).apply { hide() }
            }
            progress(82+level*5)
            yield()
            group
        }
        gallery = List(3) {
            node("shelf$it").apply {
                place(Pose(V((it-1)*.418f,.05562f,-.59f),yaw((1-it)*.24f),.78f))
                show(false)
            }
        }
        cursors = List(2) { node("cursor") }
        lines = List(2) { node("rod") }
        seat = node("target")
        select = node("target")
        wrong = node("bad")
        beam = node("beam",levels[2][5].main.entity,translucent)
        ring = node("winner")
        return catalogue
    }

    private fun hand(i: Int,h: Hand?,game: Assembly) {
        val visible = h!=null && !game.panelBlocks(i,h) && !game.paused
        cursors[i].show(visible)
        lines[i].show(visible)
        if (h==null || !visible) return
        val hit = if (game.held<0) game.raycast(h) else -1
        val dist = when {
            game.carrying==i -> (game.location(game.held).p-h.tip).len()
            hit>=0 -> (game.location(hit).at(game.pieces[hit].bounds.mid)-h.tip).len()
            else -> .095f
        }.coerceIn(.025f,1.5f)
        val tip = h.tip+h.dir*dist
        cursors[i].place(Pose(tip,h.pose.q,if (hit>=0) 1.15f else .65f))
        lines[i].place(Pose(h.tip,h.pose.q))
        if (abs(lineLengths[i]-dist)>.0005f) {
            lines[i].transform.setScaleVector(Vector3(1f,1f,dist*1000f))
            lineLengths[i] = dist
        }
    }

    fun sync(game: Assembly, l: Hand?, r: Hand?) {
        if (owner!==game) {
            owner = game
            lastMark = -1
        }
        if (previous!=game.level) {
            if (previous>=0) levels[previous].forEach { it.hide() }
            previous = game.level
            levels[previous].forEach { it.main.show(true) }
            lastMark = -1
        }
        val nodes = levels[previous]
        hand(0,l,game)
        hand(1,r,game)
        if (lastMark!=game.sceneMark || revision!=game.transformRevision) {
            revision = game.transformRevision
            lastMark = game.sceneMark
            lastClock = -1f
            for (i in gallery.indices) gallery[i].show(game.book.pages[i].displayed)
            platen.place(game.pivot)
            for (i in nodes.indices) {
                val part = game.pieces[i]
                val b = part.bounds
                val loose = game.onTray[i]
                val home = if (loose) game.location(i) else game.home(i)
                val support = nodes[i].stand
                support.show(true)
                support.place(Pose(home.at(UP*b.lo.y),home.q))
                val shadow = nodes[i].shadow
                shadow.show(loose)
                if (loose) {
                    val z = if (part.side) part.pivot.z + (if (i==4) .016f else 0f) else b.mid.z
                    val size = if (part.footprint=="shade") max(b.hi.x,b.hi.z)*1.08f else b.hi.x
                    shadow.place(Pose(home.at(V(b.mid.x,b.lo.y+.00035f,z)),home.q,size))
                }
            }
            val i = if (game.hint>=0) game.hint else game.pick
            seat.show(game.hint>=0)
            if (game.hint>=0) {
                val dest = game.target(game.hint)
                val part = game.pieces[game.hint]
                seat.place(Pose(dest.at(part.normal*.003f),if (part.side) dest.q*frontRing else dest.q,dest.scale))
            }
            select.show(i>=0 && game.onTray[i])
            if (i>=0) {
                val p = game.home(i)
                val b = game.pieces[i].bounds
                select.place(Pose(p.at(b.mid+UP*(b.half.y+.008f)),p.q*yaw(game.turns*STEP)))
            }
            wrong.show(game.returning>=0)
            if (game.returning>=0) {
                val dest = game.target(game.returning)
                val part = game.pieces[game.returning]
                wrong.place(Pose(dest.at(part.normal*.003f),if (part.side) dest.q*frontRing else dest.q,dest.scale))
            }
            ring.show(game.solved)
            ring.place(Pose(UP*.036f))
        }
        for (i in nodes.indices) nodes[i].main.place(game.location(i))
        if (lastClock==game.clock) return
        lastClock = game.clock
        val t = game.clock
        when (previous) {
            0 -> {
                val open = axis(RIGHT,.06f+ .56f*(1-cos(t*1.8f)))
                for (i in petalRot.indices) nodes[2].leaves[i].place(Pose(hinges[i],petalRot[i]*open))
                nodes[3].drive?.place(Pose(ZERO,yaw(t)))
            }
            1 -> {
                nodes[3].drive?.place(Pose(game.pieces[3].pivot,axis(FRONT,t*32f/18f)))
                nodes[4].drive?.place(Pose(game.pieces[4].pivot,axis(FRONT,-t)))
            }
            2 -> {
                val pose = Pose(ZERO,yaw(t))
                nodes[5].drive?.place(pose)
                beam.show(game.solved)
                beam.place(pose)
            }
        }
    }

    fun release() {
        root.enabled = false
        root.removeAllChildren()
        meshes.values.forEach { it.close() }
        meshes.clear()
        if (::solid.isInitialized) solid.close()
        if (::translucent.isInitialized) translucent.close()
        if (::shade.isInitialized) shade.close()
        if (::texture.isInitialized) texture.close()
        owner = null
    }
}
