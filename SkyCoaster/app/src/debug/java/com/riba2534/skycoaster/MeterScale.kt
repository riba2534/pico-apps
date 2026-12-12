package com.riba2534.skycoaster

import kotlin.math.abs

/** Snapshot the root and the caption together. The SDK converts the root pixels
 * in the same density context as the text, independent of any model AABB. */
internal class CaptionLayout(
    val width: Int,val height: Int,val x: Float,val y: Float,val span: Int,val em: Float,
    val metres: (Int)->Float
)

internal class MeterScale {
    var status="layout"
        private set
    var attempts=0
        private set
    private var width=0f
    private var height=0f

    fun resolve(layout: CaptionLayout?): CaptionSlot? {
        attempts++
        width=0f
        height=0f
        status="layout"
        if(layout==null || layout.width<=0 || layout.height<=0 || layout.span<=0) return null
        status="converter"
        width=layout.metres(layout.width)
        height=layout.metres(layout.height)
        status=shape(width,height)
        if(status!="ok") return null
        val unit=width/layout.width
        val slot=CaptionSlot(layout.x*unit,layout.y*unit,layout.span*unit,layout.em*unit)
        if(!slot.valid() || abs(layout.x)+layout.span/2f>layout.width/2f+1 ||
            abs(layout.y)+layout.em/2f>layout.height/2f+1) {
            status="slot"
            return null
        }
        return slot
    }

    fun report()="scale=$status samples=$attempts panelMm=${mm(width)}x${mm(height)}"

    companion object {
        private fun mm(value: Float)=if(value.isFinite()) (value*1000).toInt() else -1
        private fun shape(w: Float,h: Float)=when {
            !w.isFinite() || !h.isFinite() || w<0 || h<0 -> "invalid"
            w==0f || h==0f -> "empty"
            w !in .32f..1.48f -> "width"
            abs(h/w-122f/1114f)>=.006f -> "ratio"
            else -> "ok"
        }

        // Reproduce the old box gates for diagnostics only, never for placement.
        fun box(w: Float,h: Float,x: Float,y: Float): String {
            val dims=shape(w,h)
            val test=if(dims=="ok" && !(abs(x)<.004f && abs(y)<.004f)) "center" else dims
            return "$test,${mm(w)}x${mm(h)},${mm(x)},${mm(y)}"
        }
    }
}
