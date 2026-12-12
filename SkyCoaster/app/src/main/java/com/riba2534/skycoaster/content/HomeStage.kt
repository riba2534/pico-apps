package com.riba2534.skycoaster.content

import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.*
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.*
import com.riba2534.skycoaster.*
import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.render.Renderer

@Composable
fun HomeStage() {
    val context=LocalContext.current.applicationContext
    val engine=remember { Engine(context) }
    val feedback=LocalHandControllerHaptic.current
    val owner=LocalLifecycleOwner.current
    val state=LocalSpatialContainerStateOwner.current
    val center=LocalSpatialContainerRecenterManager.current
    BackHandler(enabled=true) {}
    DisposableEffect(engine) {
        val pads=engine.pads
        val hmd=engine.hmd
        val buttons=ControllerTrackingProvider.ControllerActionListener { engine.input(it) }
        val listener=object : DataProvider.DataListener<HMDTrackingData> {
            override fun onProvideData(data: HMDTrackingData) {
                engine.headTime=SystemClock.elapsedRealtimeNanos()
            }
        }
        pads.addControllerActionListener(buttons)
        hmd.addListener(listener)
        val headStatus=hmd.start()
        val padStatus=pads.start()
        if(BuildConfig.DEBUG) Log.i("Sky47","tracking start=$headStatus pads=$padStatus")
        engine.haptic={ pulse,hand -> feedback.feedback(pulse,hand) }
        CoasterSystem.owner=engine
        registerSystem<CoasterSystem>()
        onDispose {
            unregisterSystem<CoasterSystem>()
            if(CoasterSystem.owner===engine) CoasterSystem.owner=null
            engine.scene=null; engine.haptic=null
            pads.removeControllerActionListener(buttons); pads.stop()
            hmd.removeListener(listener); hmd.stop()
            engine.sound.release()
        }
    }
    DisposableEffect(owner,state,center) {
        val app=LifecycleEventObserver { _,e ->
            when(e) {
                Lifecycle.Event.ON_PAUSE -> { engine.active=false; engine.lostFocus() }
                Lifecycle.Event.ON_RESUME -> engine.active=true
                else -> Unit
            }
        }
        val focus=object: SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner,event: SpatialContainerStateEvent) {
                when(event) {
                    SpatialContainerStateEvent.ON_UNFOCUSED -> { engine.focused=false; engine.lostFocus() }
                    SpatialContainerStateEvent.ON_FOCUSED -> engine.focused=true
                    else -> Unit
                }
            }
        }
        val recenter=object: SpatialContainerRecenterListener {
            override fun onRecenter() { engine.post(Command.CENTER) }
        }
        owner.lifecycle.addObserver(app)
        state.stateObservable.addObserver(focus)
        center.register(recenter)
        onDispose {
            center.unregister(recenter); state.stateObservable.removeObserver(focus)
            owner.lifecycle.removeObserver(app)
        }
    }
    SpatialView(modifier=Modifier.fillMaxSize(),attachments={
        AttachmentPanel("ticket",IntSize(1152,738)) { Ticket(engine,engine.ticket) }
        AttachmentPanel("meter",IntSize(1114,122)) { Meter(engine) }
    },initial={ content,attachments ->
        val renderer=Renderer(engine.ride.track)
        renderer.build(context)
        content.addEntity(renderer.sky)
        content.addEntity(renderer.world)
        content.addEntity(renderer.mask)
        attachments.entity("ticket")?.let { content.addEntity(it); engine.menu=it }
        attachments.entity("meter")?.let { content.addEntity(it); engine.strip=it; it.enabled=false }
        if(BuildConfig.DEBUG) engine.trial?.attach { content.addEntity(it) }
        engine.scene=renderer
    })
}

private val cream=Color(0xffffe6ac)
private val mint=Color(0xff77f2db)
private val navy=Color(0xec10283a)

@Composable
private fun Action(engine: Engine,c: Command,label: String,ready: Boolean=false) {
    val main=c==Command.GO
    val highlight=main || (c==Command.SHOT && ready)
    val ink=if(highlight) Color(0xff142735) else Color.White
    Button(onClick={ engine.post(c) },
        modifier=if(main) Modifier.width(248.dp).height(58.dp) else Modifier.height(42.dp),
        colors=ButtonDefaults.buttonColors(containerColor=if(highlight) cream else Color(0xff214b60),
            contentColor=ink),
        contentPadding=PaddingValues(horizontal=13.dp,vertical=4.dp),shape=RoundedCornerShape(16.dp)) {
        Text(label,color=ink,fontSize=if(main) 25.sp else 18.sp,maxLines=1,fontWeight=FontWeight.SemiBold)
    }
}

@Composable
private fun Ticket(e: Engine,h: Panel) {
    if(BuildConfig.DEBUG) SideEffect { e.panelApplied(h.phase) }
    val pause=h.phase==Phase.PAUSED
    val result=h.phase==Phase.RESULT
    val station=!pause && !result
    Column(Modifier.fillMaxSize().background(navy,RoundedCornerShape(32.dp)).padding(10.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Text(when { pause -> h.notice; result -> "环湾之旅完成"; else -> "云巅过山车" },
            fontSize=34.sp,fontWeight=FontWeight.Bold,color=cream)
        Spacer(Modifier.height(12.dp))
        // Reuse the same three text nodes and button slots as the ticket changes state.
        Text(if(station) "请坐稳，面向前方居中   ·   1.08 km   ·   约 2 分钟"
            else "${h.mode.label}   ·   已乘 ${h.time} 秒   ·   最高 ${h.peak} km/h",
            fontSize=19.sp,color=Color.White)
        Text(if(h.mode==Mode.CALM) "舒适   上限 58 km/h   稳定地平线   缓和俯仰"
            else "疾驰   上限 94 km/h   侧倾约 19°   大幅俯冲",fontSize=19.sp,color=cream)
        Text(when {
            !station && h.challenge -> "星环 ${h.hits} / 12     得分 ${h.score}     最佳 ${h.best}"
            !station -> if(pause) "坐稳后再继续，转身后可按摇杆居中" else "观景结束，可回站切换星环挑战"
            h.challenge -> "入环按扳机或 A / X，连中加分   ·   最佳 ${h.best}"
            else -> "自在观景，无需操作   ·   可选星环挑战"
        },fontSize=18.sp,color=mint)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action(e,if(station) Command.MODE else Command.RESET,when {
                !station -> "返回站台"
                h.mode==Mode.CALM -> "切换疾驰"
                else -> "切换舒适"
            })
            if(station) Action(e,Command.CHALLENGE,if(h.challenge) "切换观景" else "星环挑战")
            Action(e,Command.SHADE,if(h.shade) "关闭暗角" else "开启暗角")
            Action(e,Command.CENTER,"重新居中")
        }
        Spacer(Modifier.height(12.dp))
        if(h.tracked) Action(e,Command.GO,when { pause -> "继续乘坐"; result -> "再乘一次"; else -> "确认出发" })
        else Text("等待头部追踪",style=PicoTheme.typography.titleMedium,color=cream)
        Spacer(Modifier.height(10.dp))
        Text("A / X 确认    ·    B / Y 暂停    ·    按下摇杆居中",fontSize=17.sp,color=Color.White)
    }
}

// Keep one atomic Panel publication. Observe its fields at the leaf that renders them,
// so a speed change doesn't invalidate the pointer handler, row or either button.
@Stable
internal class MeterFields(read: ()->Panel) {
    private fun <T> field(source: ()->T) = derivedStateOf(structuralEqualityPolicy(),source)
    val challenge by field { read().challenge }
    val notice by field { read().notice }
    val speed by field { read().speed }
    val height by field { read().height }
    val hits by field { read().hits }
    val score by field { read().score }
    val cue by field { read().cue }
    val ready by field { read().ready }
}

@Composable
private fun MeterNotice(h: MeterFields) {
    Text(h.notice,style=PicoTheme.typography.titleMedium,color=cream)
}

@Composable
private fun MeterMotion(h: MeterFields) {
    Text("${h.speed} km/h   ·   ${h.height} m",style=PicoTheme.typography.titleMedium,color=Color.White)
}

@Composable
private fun MeterScore(h: MeterFields) {
    Text("${h.hits}/12   ${h.score} 分",style=PicoTheme.typography.bodyLarge,color=mint)
}

@Composable
private fun MeterShutter(e: Engine,h: MeterFields) {
    Action(e,Command.SHOT,h.cue,h.ready)
}

@Composable
private fun Meter(e: Engine) {
    if(BuildConfig.DEBUG) e.trial?.MeterTrace(e)
    val h=remember(e) { MeterFields { e.meter } }
    val ray=Modifier.pointerInput(e) {
        try {
            awaitPointerEventScope {
                while(true) when(awaitPointerEvent(PointerEventPass.Initial).type) {
                    PointerEventType.Enter,PointerEventType.Move,PointerEventType.Press -> e.overMeter=true
                    PointerEventType.Exit -> e.overMeter=false
                    else -> Unit
                }
            }
        } finally { e.overMeter=false }
    }
    Row(ray.fillMaxSize().background(navy,RoundedCornerShape(35.dp)),
        horizontalArrangement=Arrangement.spacedBy(21.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically) {
        MeterNotice(h)
        if(BuildConfig.DEBUG && e.trial!=null) e.trial.Caption(e) { MeterMotion(h) }
        else MeterMotion(h)
        if(h.challenge) {
            MeterScore(h)
            MeterShutter(e,h)
        }
        Action(e,Command.PAUSE,"暂停")
    }
}
