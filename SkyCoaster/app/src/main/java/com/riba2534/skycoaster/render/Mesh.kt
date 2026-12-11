package com.riba2534.skycoaster.render

import com.riba2534.skycoaster.model.*
import kotlin.math.*

const val STEEL = 0xc3d1d8
const val IRON = 0x31405a
const val GOLD = 0xffb442
const val CREAM = 0xfff0ce
const val RED = 0xe94323
const val BLACK = 0x162335
const val TEAL = 0x168e94
const val WOOD = 0xc68249

private val sun = V(-.45,.8,-.38).unit()
private val linear = FloatArray(256) { (it/255.0).pow(2.2).toFloat() }

fun mixColor(a: Int,b: Int,t: Double): Int {
    fun c(shift: Int): Int {
        val x = (a shr shift) and 255
        return (x + (((b shr shift) and 255)-x)*t).toInt().coerceIn(0,255) shl shift
    }
    return c(16) or c(8) or c(0)
}

/** Interleaved position, normal, UV, linear tint and (only for close PBR surfaces) tangent. */
class Mesh(val pbr: Boolean = false) {
    val stride = if (pbr) 16 else 12
    var data = FloatArray(4096*stride)
    var indices = IntArray(8192)
    var count = 0
    var size = 0
    var lo = V(1e5,1e5,1e5)
    var hi = -lo
    var exposure = 1.0
    fun vertex(p: V,n: V,color: Int,light: Double=1.0, tile: Int=0, u: Double=.5,
               v: Double=.5, alpha: Double=1.0, tangent: V=X): Int {
        if (count*stride == data.size) data=data.copyOf(data.size*2)
        var j = count*stride
        data[j++]=p.x.toFloat(); data[j++]=p.y.toFloat(); data[j++]=p.z.toFloat()
        data[j++]=n.x.toFloat(); data[j++]=n.y.toFloat(); data[j++]=n.z.toFloat()
        data[j++]=((tile+.03+u*.94)*.25).toFloat(); data[j++]=v.toFloat()
        val brightness=(exposure*light).toFloat()
        data[j++]=linear[(color shr 16) and 255]*brightness
        data[j++]=linear[(color shr 8) and 255]*brightness
        data[j++]=linear[color and 255]*brightness
        data[j++]=alpha.toFloat()
        if (pbr) {
            val t = (tangent-n*(tangent dot n)).unit()
            data[j++]=t.x.toFloat(); data[j++]=t.y.toFloat(); data[j++]=t.z.toFloat()
            data[j]=1f
        }
        lo = V(min(p.x,lo.x),min(p.y,lo.y),min(p.z,lo.z))
        hi = V(max(p.x,hi.x),max(p.y,hi.y),max(p.z,hi.z))
        return count++
    }
    fun tri(a: Int,b: Int,c: Int) {
        if (size+3 > indices.size) indices=indices.copyOf(indices.size*2)
        indices[size++]=a; indices[size++]=b; indices[size++]=c
    }
    fun join(a: Int,b: Int,c: Int,d: Int) { tri(a,b,c); tri(a,c,d) }
    fun shade(n: V) = if (pbr) .95+.08*n.y else .55+.19*n.y+.51*max(0.0,n dot sun)
    fun face(a: V,b: V,c: V,d: V,color: Int, tile: Int=0,lit: Boolean=true,top: Int=color) {
        val t=(b-a).unit()
        val n=(t cross (d-a)).unit()
        val l=if(lit) shade(n) else 1.0
        val i=vertex(a,n,color,l,tile,.0,.03,tangent=t)
        vertex(b,n,color,l,tile,1.0,.03,tangent=t)
        vertex(c,n,top,l,tile,1.0,.97,tangent=t)
        vertex(d,n,top,l,tile,.0,.97,tangent=t)
        join(i,i+1,i+2,i+3)
    }
    fun sail(a: V,b: V,c: V,color: Int,top: Int=color,lit: Boolean=true, tile: Int=0) {
        val n=((b-a) cross (c-a)).unit()
        val l=if(lit) shade(n) else 1.0
        tri(vertex(a,n,color,l,tile,.0,.02),vertex(b,n,color,l,tile,1.0,.02),
            vertex(c,n,top,l,tile,.51,.98))
    }
    fun block(p: V,x: V,y: V,z: V,c: Int,tile: Int=0) {
        fun side(o: V,a: V,b: V) = face(o-a-b,o+a-b,o+a+b,o-a+b,c,tile)
        side(p+z,x,y); side(p-z,-x,y); side(p+x,-z,y); side(p-x,z,y)
        side(p+y,x,-z); side(p-y,x,z)
    }
    fun box(p: V,w: Double,h: Double,d: Double,c: Int,tile: Int=0) =
        block(p,X*(w/2),Y*(h/2),Z*(d/2),c,tile)

    fun tube(a: V,b: V,r: Double,color: Int,sides: Int=8,tile: Int=1,
             end: Double=r,caps: Boolean=true) {
        val axis=(b-a).unit()
        val r1=(axis cross if(abs(axis.y)>.92) X else Y).unit()
        val r2=axis cross r1
        val base=count
        for (i in 0..sides) {
            val angle=i*2*PI/sides
            val n=r1*cos(angle)+r2*sin(angle)
            val t=axis cross n
            val shine=if(tile==1 && !pbr) .33*max(0.0,n dot sun).pow(7) else 0.0
            val l=shade(n)+shine
            vertex(a+n*r,n,color,l,tile,i.toDouble()/sides,.02,tangent=t)
            vertex(b+n*end,n,color,l,tile,i.toDouble()/sides,.98,tangent=t)
            val j=base+2*i
            if(i>0) join(j-2,j,j+1,j-1)
            if(caps && !pbr && i in 2 until sides) {
                tri(base,j,j-2); tri(base+1,j-1,j+1)
            }
        }
        if(pbr && caps) for(sign in listOf(-1,1)) {
            val p=if(sign>0) b else a
            val r0=if(sign>0) end else r
            val n=axis*sign
            val start=count
            for(i in 0 until sides) {
                val a0=sign*i*2*PI/sides
                vertex(p+(r1*cos(a0)+r2*sin(a0))*r0,n,color,shade(n),tile,
                    .5+.47*cos(a0),.5+.47*sign*sin(a0),tangent=r1)
                if(i>=2) tri(start,start+i-1,start+i)
            }
        }
    }
    fun hoop(center: V,right: V,up: V,r: Double,wire: Double,c: Int,sides: Int=32) {
        fun at(i: Int) = center+(right*cos(i*2*PI/sides)+up*sin(i*2*PI/sides))*r
        for(i in 0 until sides) tube(at(i),at(i+1),wire,c,6,caps=false)
    }
}
