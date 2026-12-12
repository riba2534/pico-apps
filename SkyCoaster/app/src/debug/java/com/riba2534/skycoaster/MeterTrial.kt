package com.riba2534.skycoaster

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.design.PicoTheme
import com.riba2534.skycoaster.model.SeatReference
import com.riba2534.skycoaster.render.place
import kotlin.math.abs

/** A cold launch without the explicit debug extra always uses native text. */
internal class MeterTrial {
    companion object { @Volatile var requested=false }

    private var mesh: MotionMesh?=null
    private var active by mutableStateOf(false)
    private var display by mutableStateOf(false)
    @Volatile private var layout: CaptionSlot?=null
    private var placed: SeatReference?=null
    private var physicalWidth=0f
    private var waiting=0
    private var reason="none"
    private var usedLayout: CaptionSlot?=null
    val moved get()=active && display && layout!=usedLayout

    @Composable
    fun MeterTrace(e: Engine) {
        val phase by remember(e) { derivedStateOf(structuralEqualityPolicy()) { e.meter.phase } }
        SideEffect { e.panelApplied(phase) }
    }

    fun attach(add: (Entity)->Unit) {
        if(!requested) return
        try {
            val glyphs=MotionMesh()
            add(glyphs.entity)
            mesh=glyphs
            active=true
        } catch(_: Exception) { fallback("create") }
    }

    private fun fallback(error: String) {
        display=false
        active=false
        reason=error
        mesh?.entity?.enabled=false
    }

    @Composable
    fun Caption(engine: Engine,native: @Composable ()->Unit) {
        if(!active) { native(); return }
        val style=PicoTheme.typography.titleMedium
        val density=LocalDensity.current
        val measure=rememberTextMeasurer()
        val reserve=remember(style,density,measure) { measure.measure("88 km/h   ·   88 m",style) }
        val em=with(density) { if(style.fontSize.isSp) style.fontSize.toPx() else 0f }
        val space=with(density) { Modifier.size(reserve.size.width.toDp(),reserve.size.height.toDp()) }
        Box(space.onGloballyPositioned { child ->
            val root=child.findRootCoordinates().size
            val corner=child.positionInRoot()
            val w=root.width.toFloat()
            // Store all four lengths in units of panel width until the ECS update.
            layout=CaptionSlot((corner.x+(child.size.width-w)*.5f)/w,
                ((root.height-child.size.height)*.5f-corner.y)/w,child.size.width/w,em/w)
        },contentAlignment=Alignment.Center) {
            if(display) {
                // The semantics owner observes the reading directly. No stale template
                // string or transparent text node is left in the accessible panel.
                Spacer(space.semantics {
                    val h=engine.meter
                    text=AnnotatedString("${h.speed} km/h   ·   ${h.height} m")
                })
            } else native()
        }
    }

    fun sync(strip: Entity?,seat: SeatReference,panel: Panel,moving: Boolean) {
        val gauge=mesh ?: return
        if(!active) return
        val stream=gauge.stream
        try {
            if(!moving) {
                if(display) {
                    gauge.entity.enabled=false
                    display=false
                    stream.clear(gauge::upload)
                }
                return
            }
            val bounds=layout
            if(physicalWidth==0f && strip!=null) {
                val box=strip.getVisualBounds(strip,false,false)
                val size=box.size
                if(size.x in .32f..1.48f && abs(size.y/size.x-122f/1114f)<.006f &&
                    abs(box.center.x)<.004f && abs(box.center.y)<.004f) physicalWidth=size.x
            }
            if(bounds==null || physicalWidth==0f) {
                // Native text stays visible throughout attachment layout.
                if(++waiting>=10) fallback(if(bounds==null) "layout" else "bounds")
                return
            }
            if(placed!=seat) {
                gauge.entity.place(seat.meter,seat.meterRotation)
                placed=seat
            }
            val slot=with(bounds) { CaptionSlot(x*physicalWidth,y*physicalWidth,width*physicalWidth,em*physicalWidth) }
            stream.draw(slot,panel.speed,panel.height,gauge::upload)
            usedLayout=bounds
            if(!display) {
                gauge.entity.enabled=true
                display=true
            }
        } catch(_: IllegalArgumentException) { fallback("range") }
          catch(_: Exception) { fallback("upload") }
    }

    fun report(): String {
        val stream=mesh?.stream
        return "dial=${if(requested) "atlas" else "native"} writes=${stream?.writes?:0} " +
            "clears=${stream?.clears?:0} visible=$display fallback=$reason"
    }
}
