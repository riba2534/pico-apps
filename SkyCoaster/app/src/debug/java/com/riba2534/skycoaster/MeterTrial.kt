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
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.riba2534.skycoaster.model.SeatReference
import com.riba2534.skycoaster.render.place

/** A cold launch without the explicit debug extra always uses native text. */
internal class MeterTrial {
    companion object { @Volatile var requested=false }

    private var mesh: MotionMesh?=null
    private var active by mutableStateOf(false)
    private var display by mutableStateOf(false)
    @Volatile private var layout: CaptionLayout?=null
    private var placed: SeatReference?=null
    private val scale=MeterScale()
    private var attachment: Entity?=null
    private var reason="none"
    private var usedLayout: CaptionLayout?=null
    private var slot: CaptionSlot?=null
    val moved get()=active && display && layout!==usedLayout

    @Composable
    fun MeterTrace(e: Engine) {
        val phase by remember(e) { derivedStateOf(structuralEqualityPolicy()) { e.meter.phase } }
        SideEffect { e.panelApplied(phase) }
    }

    fun attach(add: (Entity)->Unit) {
        if(!requested) return
        try {
            val glyphs=MotionMesh()
            val opaque=try { glyphs.isOpaque() } catch(_: Exception) { false }
            if(!opaque) { fallback("material"); return }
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
        val converter=LocalPhysicalLengthConverter.current
        val measure=rememberTextMeasurer()
        val reserve=remember(style,density,measure) { measure.measure("88 km/h   ·   88 m",style) }
        val em=with(density) { if(style.fontSize.isSp) style.fontSize.toPx() else 0f }
        val space=with(density) { Modifier.size(reserve.size.width.toDp(),reserve.size.height.toDp()) }
        Box(space.onGloballyPositioned { child ->
            val root=child.findRootCoordinates().size
            val corner=child.positionInRoot()
            layout=CaptionLayout(root.width,root.height,corner.x+(child.size.width-root.width)*.5f,
                (root.height-child.size.height)*.5f-corner.y,child.size.width,em) { pixels ->
                with(converter) { dpToLength(pixels.toDp(),LengthUnit.Meters) }
            }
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
        attachment=strip
        val stream=gauge.stream
        try {
            val bounds=layout
            if(moving && strip==null) { fallback("attachment"); return }
            if(moving && (bounds!==usedLayout || slot==null)) {
                slot=try { scale.resolve(bounds) } catch(_: Exception) { fallback("converter"); return }
                usedLayout=bounds
            }
            val current=slot
            if(!moving || current==null) {
                if(display) {
                    gauge.entity.enabled=false
                    display=false
                    stream.clear(gauge::upload)
                }
                // A partial first layout stays native and can settle on later ticks.
                // Never hide a broken projection or a lost slot once glyphs have been shown.
                if(moving && (scale.status=="invalid" || stream.writes>0)) fallback(scale.status)
                return
            }
            if(placed!=seat) {
                gauge.entity.place(seat.meter,seat.meterRotation)
                placed=seat
            }
            stream.draw(current,panel.speed,panel.height,gauge::upload)
            if(!display) {
                gauge.entity.enabled=true
                display=true
            }
        } catch(_: IllegalArgumentException) { fallback("range") }
          catch(_: Exception) { fallback("upload") }
    }

    fun report(): String {
        val stream=mesh?.stream
        val details=if(!requested) "" else {
            val box=try {
                attachment?.let {
                    val b=it.getVisualBounds(it,false,false)
                    MeterScale.box(b.size.x,b.size.y,b.center.x,b.center.y)
                } ?: "absent"
            } catch(_: Exception) { "error" }
            " ${scale.report()} boxMm=$box opaque=${if(mesh!=null) "checked" else "unverified"}"
        }
        return "dial=${if(requested) "atlas" else "native"} writes=${stream?.writes?:0} " +
            "clears=${stream?.clears?:0} visible=$display fallback=$reason$details"
    }
}
