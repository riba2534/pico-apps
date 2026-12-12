package com.riba2534.lanternlanes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.*
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.*
import com.pico.spatial.tracking.hmd.*
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.*
import com.riba2534.lanternlanes.game.*
import kotlin.math.roundToInt

@Composable
fun HomeStage() {
    val context=LocalContext.current.applicationContext
    val session=remember { createSession(context) }
    val haptic=LocalHandControllerHaptic.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val center=LocalSpatialContainerRecenterManager.current
    val owner=LocalSpatialContainerStateOwner.current
    BackHandler { }
    SideEffect { session.haptic={ type,hand -> haptic.feedback(type,hand) } }

    DisposableEffect(session) {
        val controller=ControllerTrackingProvider()
        val hmd=HMDTrackingProvider()
        val action=ControllerTrackingProvider.ControllerActionListener { session.onAction(it) }
        val pose=DataProvider.DataListener<ControllerTrackingData> { session.onPose(it) }
        val head=DataProvider.DataListener<HMDTrackingData> { session.onHead(it) }
        controller.addListener(pose)
        controller.addControllerActionListener(action)
        hmd.addListener(head)
        controller.start()
        hmd.start()
        LaneSystem.current=session
        registerSystem<LaneSystem>()
        onDispose {
            unregisterSystem<LaneSystem>()
            LaneSystem.current=null
            controller.removeControllerActionListener(action)
            controller.removeListener(pose)
            hmd.removeListener(head)
            controller.stop()
            hmd.stop()
            session.audio.release()
        }
    }
    DisposableEffect(lifecycle,center,owner) {
        val reset=object: SpatialContainerRecenterListener {
            override fun onRecenter()=session.recenter()
        }
        val observer=LifecycleEventObserver { _,event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> session.lifecycle(active=false)
                Lifecycle.Event.ON_RESUME -> session.lifecycle(active=true)
                else -> Unit
            }
        }
        val focus=object: SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner,event: SpatialContainerStateEvent) {
                when (event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> session.lifecycle(focus=true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> session.lifecycle(focus=false)
                    else -> Unit
                }
            }
        }
        center.register(reset)
        lifecycle.addObserver(observer)
        owner.stateObservable.addObserver(focus)
        onDispose {
            center.unregister(reset)
            lifecycle.removeObserver(observer)
            owner.stateObservable.removeObserver(focus)
        }
    }
    SpatialView(
        modifier=Modifier.fillMaxSize(),
        attachments={
            AttachmentPanel("arrival",IntSize(770,230)) {
                Column(Modifier.fillMaxSize().background(Navy,RoundedCornerShape(36.dp)).padding(35.dp)) {
                    Text("流光保龄球",style=PicoTheme.typography.headlineLarge,color=Gold)
                    Text("正在点亮球道   ${session.progress}%   ·   系好腕带，原地轻摆",color=Mint)
                }
            }
            AttachmentPanel("counter",IntSize(1050,840)) { Console(session) }
        },
        initial={ content,attachments ->
            session.loading=attachments.entity("arrival")?.also {
                content.addEntity(it)
                it.transform().setPosition(vec(.0,1.45,-1.65))
            }
            session.console=attachments.entity("counter")?.also { it.enabled=false; content.addEntity(it) }
            val scene=World()
            scene.load(context) { session.progress=it }
            scene.sync(session.game)
            content.addEntity(scene.root)
            session.place(scene)
            session.loading?.enabled=false
            session.console?.enabled=true
        }
    )
}

private val Mint=Color(0xFF87F4DF)
private val Gold=Color(0xFFFFCE89)
private val Navy=Color(0xF5121930)

@Composable
internal fun Key(label: String,action: ()->Unit) {
    Button(onClick=action,size=ButtonDefaults.Regular) { Text(label) }
}

@Composable
private fun ScoreRow(line: ScoreLine, player: Int, active: Boolean, assisted: Boolean) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF233249),RoundedCornerShape(12.dp)).padding(6.dp),
        horizontalArrangement=Arrangement.SpaceEvenly) {
        Text("${if(active) "▶" else ""}${player+1}\n${if(assisted) "辅" else "实"}",color=Mint)
        for(i in 0..9) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text(line.marks[i].ifEmpty { "·" },color=if(i==line.index) Mint else Gold)
                Text(line.totals[i]?.toString()?:"—",color=Color.White)
            }
        }
    }
}

@Composable
private fun Console(s: Session) {
    val g=s.game
    val m=remember(s.revision) { g.match }
    val busy=g.stage==Phase.ROLL || g.stage==Phase.SWEEP
    val done=g.stage==Phase.DONE
    val shape=RoundedCornerShape(32.dp)
    val who=if(m.cards.size==2) " · 选手 ${m.player+1}" else ""
    val aid=g.showsAssisted(m.player)
    val title=when {
        g.paused -> "已暂停"
        done -> "本局结束"
        else -> m.mode.title+"  ${m.frame} / 10"
    }
    val tip=when {
        g.paused -> "正对球道，确认周围空间后继续"
        done && m.cards.size==2 -> {
            val a=m.cards[0].score
            val b=m.cards[1].score
            "选手一 $a    选手二 $b    "+if (a==b) "平局" else if(a>b) "选手一胜" else "选手二胜"
        }
        done -> "本局成绩   ${m.points}"+if(m.training) " 次清台" else " 分"
        g.stage==Phase.HELD -> "② 肘部自然下垂，向前轻摆    ③ 只松握把键，握稳手柄"
        g.stage==Phase.ROLL -> "出手球速 ${(g.shot!!.speed*3.6).roundToInt()} km/h     "+if(g.lane.gutter) "落沟" else "在途"
        g.stage==Phase.SWEEP -> g.note+"    正在回球"
        else -> "① 系好腕带，任一手按住侧握把取球，原地即可"
    }
    Column(Modifier.fillMaxSize().background(Navy,shape).border(2.dp,Gold,shape).padding(30.dp),
        verticalArrangement=Arrangement.spacedBy(13.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text(title+who,style=PicoTheme.typography.headlineMedium,color=Gold)
            Text("${if(aid) "辅助" else "实投"}   ${m.points}${if(m.training) " 次" else " 分"}",
                style=PicoTheme.typography.headlineLarge,color=Mint)
        }
        Text(tip,style=PicoTheme.typography.titleMedium,color=Color.White)
        if(m.training) {
            Text("每轮一球   ·   ${m.clears} / ${m.attempts} 次清台   ·   起始瓶位 ${(0..9).filter { m.rack and (1 shl it)!=0 }.joinToString(" ") { (it+1).toString() }}",color=Mint)
        } else {
            for ((player,card) in m.cards.withIndex()) {
                ScoreRow(card.line,player,player==m.player,g.showsAssisted(player))
            }
        }
        Text("${s.inputLabel}   ${g.note}     最佳   实投 ${s.record(false)}  /  辅助 ${s.record(true)}",color=Mint)
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Key(if(done) "再来一局" else if(g.paused) "继续" else "暂停",s::toggle)
            Key("校准",s::recenter)
            Key(if(s.quiet) "开启声振" else "静音免振",s::silence)
            Key(if(g.seated) "短摆已开" else "坐姿短摆",s::seat)
        }
        if(g.paused || done) {
            Text("开始新局   ·   当前局会重置",color=Gold)
            Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Mode.entries.forEach { mode -> Key(mode.title) { s.restart(mode) } }
            }
        } else if (!busy && g.stage==Phase.READY && s.playerTurn) {
            Text("辅助瞄准   ${(g.target*100).roundToInt()} 厘米    侧旋 ${(g.hook*10).roundToInt()}    ·   摇杆左右，A / X 发球",color=Gold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Key("左移") { s.aim(-.06) }
                Key("右移") { s.aim(.06) }
                Key("左旋") { s.turn(-.2) }
                Key("右旋") { s.turn(.2) }
                Key("辅助发球") { g.assist() }
            }
            Key("模式与重开") { s.toggle() }
        }
        Text("B / Y 暂停   ·   按摇杆校准   ·   低速、坐姿或面板发球单列辅助成绩",color=Color(0xFFD4DBE5))
        AdditionalControls(s)
    }
}
