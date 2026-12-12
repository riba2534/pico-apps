package com.riba2534.skycoaster

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The caption slot is measured in the real Compose root. All distances below are in metres. */
internal data class CaptionSlot(val x: Float,val y: Float,val width: Float,val em: Float) {
    fun valid()=x in -.39f.. .39f && y in -.035f.. .035f && width in .04f.. .47f &&
        em in .006f.. .055f && width/em in 5f..14f
}

internal class MotionStream(private val advances: FloatArray) {
    companion object {
        const val GLYPHS="0123456789km/h· "
        const val CELL=128
        const val FONT=76f
        const val W=8*CELL
        const val H=4*CELL
        const val QUADS=10 // Four digits and six unit/separator glyphs
        const val COUNT=QUADS*4
        const val STRIDE=32
        fun paintWhite(b: ByteBuffer): Boolean {
            repeat(COUNT) { b.putInt(-1) }
            return true
        }
    }

    init {
        require(advances.size==GLYPHS.length && advances.all { it in .08f..1.25f })
    }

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
        val line="$speed km/h   ·   $height m"
        var span=0f
        for(c in line) span+=advances[GLYPHS.indexOf(c)]*slot.em
        // Reject a run that cannot fit as a measurement error, before any upload.
        require(span<=slot.width*1.09f)
        val scale=minOf(1f,slot.width/span)
        var x=slot.x-span*scale*.5f
        val half=.5f*CELL/FONT*slot.em
        points.fill(0f) // 9 -> 10 -> 9 must leave no geometry in the unused tail
        var k=0
        for(c in line) {
            val i=GLYPHS.indexOf(c)
            val width=advances[i]*slot.em*scale
            if(c!=' ') {
                val middle=x+width*.5f
                val u=(i%8+.5f)*CELL
                val v=(i/8+.5f)*CELL
                for(j in 0..3) {
                    val dx=if(j<2) -1f else 1f
                    val dy=if(j==0 || j==3) -1f else 1f
                    points[k++]=middle+dx*half*scale
                    points[k++]=slot.y-dy*half
                    points[k++]=.003f
                    points[k++]=0f; points[k++]=0f; points[k++]=1f
                    points[k++]=(u+dx*(CELL*.5f-1))/W
                    points[k++]=(v+dy*(CELL*.5f-1))/H
                }
            }
            x+=width
        }
        check(upload())
        last=slot
        kmh=speed
        metres=height
        writes++
    }
}
