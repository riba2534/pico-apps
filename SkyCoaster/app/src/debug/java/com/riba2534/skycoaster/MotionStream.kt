package com.riba2534.skycoaster

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The caption slot is measured in the real Compose root. All distances below are in metres. */
internal data class CaptionSlot(val x: Float,val y: Float,val width: Float,val em: Float) {
    fun valid()=x in -.39f.. .39f && y in -.035f.. .035f && width in .04f.. .47f &&
        em in .006f.. .055f && width/em in 5f..14f
}

internal class MotionStream(private val advances: FloatArray) {
    /** Atlas coordinates and advances in texture pixels, including the spaces in the two runs. */
    data class Face(val text: String,val u: Float,val v: Float,val span: Float)

    companion object {
        const val GLYPHS="0123456789km/h· "
        const val CELL=128
        const val FONT=76f
        const val W=8*CELL
        const val H=4*CELL
        const val QUADS=8 // Two end caps, four digits and two fixed runs
        const val COUNT=QUADS*4
        const val STRIDE=32
        val cap=Face("",992f,64f,0f)
        fun paintWhite(b: ByteBuffer): Boolean {
            repeat(COUNT) { b.putInt(-1) }
            return true
        }
    }

    init {
        require(advances.size==GLYPHS.length && advances.all { it in .08f..1.25f })
    }

    fun advance(c: Char)=advances[GLYPHS.indexOf(c)]*FONT

    // Digit cells are 96 px apart. The last 64 px of that row are solid plate colour.
    // Leave gutters around the sampled area for trilinear filtering.
    val faces=List(12) { i ->
        val text=when(i) { 10 -> " km/h   ·   "; 11 -> " m"; else -> i.toString() }
        var span=0f
        for(c in text) span+=advance(c)
        require(span<=when(i) { 10 -> 480f; 11 -> 224f; else -> 72f })
        when(i) {
            10 -> Face(text,256f,192f,span)
            11 -> Face(text,640f,192f,span)
            else -> Face(text,48f+96f*i,64f,span)
        }
    }
    private val sequence=IntArray(6)
    private val points=FloatArray(COUNT*8)
    private var last: CaptionSlot?=null
    private var kmh=-1
    private var metres=-1
    var writes=0
        private set
    var clears=0
        private set

    fun write(dst: ByteBuffer): Boolean {
        dst.order(ByteOrder.nativeOrder()).asFloatBuffer().put(points)
        return true
    }

    fun clear(upload: ()->Boolean) {
        if(last==null) return
        points.fill(0f)
        check(upload())
        last=null
        clears++
    }

    fun draw(slot: CaptionSlot,speed: Int,height: Int,upload: ()->Boolean) {
        require(slot.valid() && speed in 0..94 && height in 0..99)
        if(slot==last && speed==kmh && height==metres) return
        var size=0
        if(speed>=10) sequence[size++]=speed/10
        sequence[size++]=speed%10
        sequence[size++]=10
        if(height>=10) sequence[size++]=height/10
        sequence[size++]=height%10
        sequence[size++]=11
        var pixels=0f
        for(i in 0 until size) pixels+=faces[sequence[i]].span
        val span=pixels*slot.em/FONT
        // Reject a run that cannot fit as a measurement error, before any upload.
        require(span<=slot.width*1.09f)
        val unit=minOf(slot.em/FONT,slot.width/pixels)
        val edge=slot.width*.5f+slot.em*.25f
        var x=slot.x-pixels*unit*.5f
        val half=.5f*CELL/FONT*slot.em
        points.fill(0f) // 9 -> 10 -> 9 must leave no geometry in the unused tail
        tile(0,slot.x-edge,x,slot.y,half,cap)
        for(i in 0 until size) {
            val face=faces[sequence[i]]
            val end=x+face.span*unit
            tile(i+1,x,end,slot.y,half,face)
            x=end // Reuse the exact edge. Opaque neighbours must never overlap.
        }
        tile(size+1,x,slot.x+edge,slot.y,half,cap)
        check(upload())
        last=slot
        kmh=speed
        metres=height
        writes++
    }

    private fun tile(index: Int,left: Float,right: Float,y: Float,half: Float,face: Face) {
        var k=index*4*8
        for(j in 0..3) {
            val dy=if(j==0 || j==3) -1f else 1f
            points[k++]=if(j<2) left else right
            points[k++]=y-dy*half
            points[k++]=.003f
            points[k++]=0f; points[k++]=0f; points[k++]=1f
            val dx=if(j<2) -.5f else .5f
            points[k++]=(face.u+dx*face.span)/W
            points[k++]=(face.v+dy*(CELL*.5f-1))/H
        }
    }
}
