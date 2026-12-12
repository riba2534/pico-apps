package com.riba2534.clockworkisles

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

const val PI_F = 3.14159265f
const val STEP = PI_F / 4f
val UP = V(0f, 1f, 0f)
val FRONT = V(0f, 0f, 1f)
val RIGHT = V(1f, 0f, 0f)
val ZERO = V()
val ID = Q()

data class V(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(b: V) = V(x+b.x, y+b.y, z+b.z)
    operator fun minus(b: V) = V(x-b.x, y-b.y, z-b.z)
    operator fun times(s: Float) = V(x*s, y*s, z*s)
    fun dot(b: V) = x*b.x+y*b.y+z*b.z
    fun cross(b: V) = V(y*b.z-z*b.y, z*b.x-x*b.z, x*b.y-y*b.x)
    fun len() = sqrt(dot(this))
    fun unit() = this * (1f/len().coerceAtLeast(1e-6f))
    fun mix(b: V, t: Float) = this + (b-this)*t
    fun valid() = x.isFinite() && y.isFinite() && z.isFinite()
}

data class Q(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {
    fun inverse() = Q(-x,-y,-z,w)
    operator fun times(b: Q) = Q(
        w*b.x+x*b.w+y*b.z-z*b.y, w*b.y-x*b.z+y*b.w+z*b.x,
        w*b.z+x*b.y-y*b.x+z*b.w, w*b.w-x*b.x-y*b.y-z*b.z
    )
    operator fun times(v: V): V {
        val a = V(x,y,z)
        val t = a.cross(v)*2f
        return v + t*w + a.cross(t)
    }
    fun dot(b: Q) = x*b.x+y*b.y+z*b.z+w*b.w
    fun unit(): Q {
        val l = sqrt(dot(this))
        return if (l < .0001f || !l.isFinite()) ID else Q(x/l,y/l,z/l,w/l)
    }
    fun mix(b: Q, t: Float): Q {
        val k = if (dot(b) < 0) -t else t
        return Q(x*(1-t)+k*b.x,y*(1-t)+k*b.y,z*(1-t)+k*b.z,w*(1-t)+k*b.w).unit()
    }
}

fun axis(v: V, a: Float): Q {
    val s = sin(a*.5f)
    return Q(v.x*s, v.y*s, v.z*s, cos(a*.5f))
}
fun yaw(a: Float) = axis(UP,a)
data class Pose(val p: V, val q: Q = ID, val scale: Float = 1f) {
    fun at(v: V) = p + q*(v*scale)
    fun local(v: V) = q.inverse()*(v-p)*(1f/scale)
    fun mix(b: Pose, t: Float) = Pose(p.mix(b.p,t), q.mix(b.q,t), scale+(b.scale-scale)*t)
}

data class Bounds(val lo: V, val hi: V) {
    val mid = (lo+hi)*.5f
    val half = (hi-lo)*.5f
    fun union(b: Bounds, shift: V): Bounds {
        val l = b.lo+shift
        val h = b.hi+shift
        return Bounds(V(min(lo.x,l.x),min(lo.y,l.y),min(lo.z,l.z)), V(max(hi.x,h.x),max(hi.y,h.y),max(hi.z,h.z)))
    }

    fun ray(o: V, d: V, slack: Float): Float {
        var start = 0f
        var end = 2f
        fun slab(p: Float, v: Float, a: Float, b: Float): Boolean {
            if (abs(v)<1e-6f) return p in a-slack..b+slack
            val u = (a-slack-p)/v
            val t = (b+slack-p)/v
            start = max(start,min(u,t))
            end = min(end,max(u,t))
            return end>=start
        }
        return if (slab(o.x,d.x,lo.x,hi.x) && slab(o.y,d.y,lo.y,hi.y) &&
            slab(o.z,d.z,lo.z,hi.z)) start else Float.POSITIVE_INFINITY
    }
}

data class Mesh(val bounds: Bounds, val vertices: ByteArray, val indices: ByteArray)
fun loadMeshes(stream: InputStream): Map<String,Mesh> = stream.buffered().use { source ->
    fun block(n: Int) = ByteArray(n).also {
        var offset = 0
        while (offset<n) {
            val count = source.read(it,offset,n-offset)
            require(count>0)
            offset += count
        }
    }
    fun header(n: Int) = ByteBuffer.wrap(block(n)).order(ByteOrder.LITTLE_ENDIAN)
    val h = header(8)
    require(h.int==0x4b434c43)
    buildMap {
        repeat(h.int.also { require(it in 1..128) }) {
            val key = block(16).decodeToString().trimEnd('\u0000')
            val desc = header(32)
            val v = desc.int
            val i = desc.int
            fun xyz() = V(desc.float,desc.float,desc.float)
            require(v in 3..300000 && i in 3..600000 && i%3==0)
            val bounds = Bounds(xyz(), xyz())
            require(put(key, Mesh(bounds,block(v*48),block(i*4)))==null)
        }
        require(source.read()==-1)
    }
}

data class Part(
    val key: String, val name: String, val seat: V, val pin: Pair<Int,Int>,
    val requires: Int, val symmetry: Int, val side: Boolean, val motion: String,
    val bounds: Bounds, val home: Pose, val pivot: V
) {
    val stand = when (key) {
        "1_3" -> "pinRest"
        "1_4" -> "wheelRest"
        "0_3" -> "tinyRest"
        "1_5" -> "roofRest"
        "0_0","1_0","2_0" -> "rail"
        else -> "foot"
    }
    val footprint = when (key) {
        "1_3","1_4" -> "shaftShade"
        "0_0","1_0","1_1","1_5" -> "plateShade"
        else -> "shade"
    }
    val normal = if (side) FRONT else UP
    val rotations = Array(symmetry) { axis(normal, it*2f*PI_F/symmetry) }
    val bit = 1 shl key.last().digitToInt()
    fun open(mask: Int) = mask and bit == 0 && mask and requires == requires
    fun fits(rotation: Q) = rotations.any { abs(rotation.dot(it)) >= .98480775f } // ±20°
}

val titles = listOf("春信 · 莲花匣","溪声 · 水磨坊","雾港 · 回光塔")
fun plans(text: String, meshes: Map<String, Mesh>): List<List<Part>> =
    titles.indices.map { level ->
        text.lineSequence().filter { it.startsWith("$level\t") }.map { line ->
            val f = line.split('\t')
            fun mm(i: Int) = f[i].toFloat()*.001f
            val motion = f[12]
            val pivot = when (motion) {
                "pinion" -> FRONT*.042f
                "wheel" -> FRONT*.058f
                else -> ZERO
            }
            var bounds = meshes.getValue(f[1]).bounds
            if (motion!="still") bounds = bounds.union(meshes.getValue(motion).bounds,pivot)
            if (f[1]=="0_2") bounds = bounds.union(Bounds(V(-.05f,.009f,-.05f),V(.05f,.079f,.05f)),ZERO)
            val slot = f[13].toInt()
            val r = yaw(f[10].toFloat()*PI_F/180)
            val center = V((if (slot%2==0) -1f else 1f)*(if (slot%4<2) .28f else .514f),
                .01415f, if (slot<4) .114f else -.114f)
            val home = Pose(center - r*V(bounds.mid.x,bounds.lo.y,bounds.mid.z),r)
            Part(f[1],f[2],V(mm(3),mm(4),mm(5)),f[6].toInt() to f[7].toInt(),f[8].toInt(),
                f[9].toInt(), f[11]=="1",motion,bounds,home,pivot)
        }.toList()
    }
