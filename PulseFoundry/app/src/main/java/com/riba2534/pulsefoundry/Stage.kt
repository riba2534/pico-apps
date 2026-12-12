package com.riba2534.pulsefoundry

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.LocalSpatialContainerStateOwner
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import kotlin.math.roundToInt

@Composable
fun Foundry() {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val state=LocalSpatialContainerStateOwner.current
    val recenter=LocalSpatialContainerRecenterManager.current
    val haptic=LocalHandControllerHaptic.current
    SideEffect { Studio.haptic={ type,hand -> haptic.feedback(type,hand) } }
    BackHandler { }
    DisposableEffect(Unit) {
        val controllers=ControllerTrackingProvider()
        val hmd=HMDTrackingProvider()
        val hands=DataProvider.DataListener<ControllerTrackingData> { Studio.controller(it) }
        val buttons=ControllerTrackingProvider.ControllerActionListener { Studio.actions(it) }
        val head=DataProvider.DataListener<HMDTrackingData> { Studio.head(it) }
        controllers.addListener(hands)
        controllers.addControllerActionListener(buttons)
        hmd.addListener(head)
        controllers.start()
        hmd.start()
        registerSystem<StudioSystem>()
        onDispose {
            unregisterSystem<StudioSystem>()
            controllers.removeListener(hands)
            controllers.removeControllerActionListener(buttons)
            controllers.stop()
            hmd.removeListener(head)
            hmd.stop()
            Studio.dispose()
        }
    }
    DisposableEffect(lifecycle,state,recenter) {
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> Studio.active(lifecycle=true)
                Lifecycle.Event.ON_PAUSE,Lifecycle.Event.ON_STOP -> Studio.active(lifecycle=false)
                else -> Unit
            }
        }
        val focus=object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner, event: SpatialContainerStateEvent) {
                when(event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> Studio.active(focused=true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> Studio.active(focused=false)
                    else -> Unit
                }
            }
        }
        val reset=object : SpatialContainerRecenterListener {
            override fun onRecenter() = Studio.recenter()
        }
        lifecycle.addObserver(observer)
        state.stateObservable.addObserver(focus)
        recenter.register(reset)
        onDispose {
            lifecycle.removeObserver(observer)
            state.stateObservable.removeObserver(focus)
            recenter.unregister(reset)
        }
    }
    SpatialView(modifier=Modifier.fillMaxSize(),attachments={
        AttachmentPanel("desk",IntSize(1060,754)) { Desk() }
        AttachmentPanel("clock",IntSize(976,272)) { Meter() }
    },initial={ content,attachments ->
        val root=Entity().apply { setName("NightStudio") }
        content.addEntity(root)
        val desk=attachments.entity("desk")
        val clock=attachments.entity("clock")
        desk?.let { content.addEntity(it) }
        clock?.let { content.addEntity(it) }
        Studio.mount(context.applicationContext,root,desk,clock)
    })
}

private val gold=Color(0xFFFFCE85)
private val mint=Color(0xFF77F3D6)
private val haze=Color(0xFFD0DFEB)
private val dark=Color(0xF010182B)
private val rounded=RoundedCornerShape(32.dp)

@Composable
internal fun Key(label: String, click: ()->Unit) {
    Button(onClick=click,size=ButtonDefaults.Small) { Text(label) }
}

@Composable
private fun Keys(content: @Composable RowScope.()->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun Caption(label: String, color: Color=haze) {
    Text(label,style=PicoTheme.typography.titleMedium,color=color)
}

@Composable
private fun Bar(value: Float) {
    Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0x553F616C),rounded)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(.005f,1f)).height(6.dp).background(mint,rounded))
    }
}

@Composable
private fun Desk() {
    val page=Studio.page
    Column(Modifier.fillMaxSize().background(dark,rounded).border(2.dp,Color(0x665DE2C3),rounded)
        .padding(32.dp),verticalArrangement=Arrangement.spacedBy(15.dp,Alignment.CenterVertically),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Text(when(page) {
            Page.SETUP -> "调鼓与校准"
            Page.PAUSED -> "休息一下"
            Page.FINISHED -> "本次录音"
            else -> "星港鼓房"
        },style=PicoTheme.typography.headlineLarge,color=gold)
        when(page) {
            Page.LOADING -> {
                Caption(Studio.message)
                Bar(Studio.progress)
            }
            Page.HOME -> Home()
            Page.SETUP -> Adjust()
            Page.PAUSED -> {
                Caption(Studio.message,mint)
                Caption(Studio.info.title+"    "+Studio.info.status)
                Keys {
                    Key("继续 · A / X") { Studio.resume() }
                    Key("重开") { Studio.start(Studio.pick.mode) }
                    Key("重新定位") { Studio.center() }
                    Key("返回鼓房") { Studio.homePage() }
                }
                if(!Variant.active() && Studio.result?.usingPanel(Studio.help)!=true) {
                    Key("改用辅助继续") { Studio.resume(usePanel=true) }
                }
                Caption("暂停时停奏。继续后先抬手，避免误击。")
            }
            Page.FINISHED -> Results()
            Page.PLAY -> Unit
        }
    }
}

@Composable
private fun Home() {
    val p=Studio.pick
    val tune=album[p.song]
    Caption("坐稳面朝鼓组，按下摇杆居中。手腕带槌下落，敲完抬起。")
    Caption("彩圈落到鼓面时敲击。两圈同落时双手齐奏。",mint)
    Keys {
        Key("上一首") { Studio.pick=p.copy(song=(p.song+2)%3) }
        Caption("${tune.title}  ·  ${tune.style}  ·  ${tune.bpm} 拍/分",gold)
        Key("下一首") { Studio.pick=p.copy(song=(p.song+1)%3) }
    }
    Keys {
        Key(if(p.hard) "难度 · 进阶" else "难度 · 入门") { Studio.pick=p.copy(hard=!p.hard) }
        Key("整曲 · A / X") { Studio.start(Mode.SONG) }
        Key("自由演奏") { Studio.start(Mode.FREE) }
        Key("调鼓与校准") { Studio.configure() }
    }
    Keys {
        Key("第 ${p.lesson+1} 课") { Studio.pick=p.copy(lesson=(p.lesson+1)%4) }
        Caption(lessons[p.lesson])
        Key("跟练") { Studio.start(Mode.LESSON) }
    }
    Keys {
        Key("小节 ${p.section*4+1} – ${p.section*4+4}") { Studio.pick=p.copy(section=(p.section+1)%6) }
        Key("循环练习") { Studio.start(Mode.LOOP) }
        Caption("演奏中按 B / Y 暂停")
    }
    Caption("无手柄可用辅助键，成绩分开保存。请留出双手挥动空间。")
    Variant.Controls()
}

@Composable
private fun Adjust() {
    val a=Studio.setup
    val d=a.shift
    fun cm(x: Float)=(x*100).roundToInt()
    val left=if(a.left) "左" else "右"
    Keys {
        Key("降低") { Studio.change(a.copy(shift=d.copy(y=maxOf(-.13f,d.y-.025f)))) }
        Caption("高度 ${cm(d.y)} cm")
        Key("升高") { Studio.change(a.copy(shift=d.copy(y=minOf(.13f,d.y+.025f)))) }
        Key("左移") { Studio.change(a.copy(shift=d.copy(x=maxOf(-.22f,d.x-.03f)))) }
        Key("右移") { Studio.change(a.copy(shift=d.copy(x=minOf(.22f,d.x+.03f)))) }
    }
    Keys {
        Key("靠近") { Studio.change(a.copy(shift=d.copy(z=minOf(.105f,d.z+.025f)))) }
        Caption("前后 ${cm(d.z)} cm")
        Key("推远") { Studio.change(a.copy(shift=d.copy(z=maxOf(-.15f,d.z-.025f)))) }
        Key("臂展 ${cm(a.scale)}%") { Studio.change(a.copy(scale=when {
            a.scale>.95f -> .9f
            a.scale>.85f -> .8f
            else -> 1f
        })) }
    }
    Keys {
        Key("惯用${left}手") { Studio.change(a.copy(left=!a.left)) }
        Key(if(a.single) "单手简谱" else "双手") { Studio.change(a.copy(single=!a.single)) }
        Key(if(a.lowFlash) "低闪" else "标准动态") { Studio.change(a.copy(lowFlash=!a.lowFlash)) }
        Key(if(a.quiet) "已静音静震" else "声音与振动") { Studio.change(a.copy(quiet=!a.quiet)) }
    }
    Caption("听拍敲军鼓测出手偏差。落圈看着太晚就增加画面提前量。",mint)
    Keys {
        Key("−10") { Studio.change(a.copy(delayMs=maxOf(-180,a.delayMs-10))) }
        Caption("出手偏差 ${a.delayMs} ms")
        Key("+10") { Studio.change(a.copy(delayMs=minOf(180,a.delayMs+10))) }
        Key("听拍测量") { Studio.start(Mode.SYNC) }
    }
    Keys {
        Key("−10") { Studio.change(a.copy(visualMs=maxOf(-180,a.visualMs-10))) }
        Caption("画面提前 ${a.visualMs} ms")
        Key("+10") { Studio.change(a.copy(visualMs=minOf(180,a.visualMs+10))) }
    }
    Keys {
        Key("面向此处") { Studio.center() }
        Key("恢复默认") { Studio.change(Setup()) }
        Key("试敲") { Studio.start(Mode.FREE) }
        Key("返回") { Studio.homePage() }
    }
}

@Composable
private fun Results() {
    val t=Studio.result ?: return
    val p=t.chart.pick
    Caption(Studio.info.title+"    "+if(t.assisted) "辅助演奏" else "手柄演奏",mint)
    if(p.mode==Mode.SYNC) {
        val ms=t.correction
        Caption(if(ms==null) "至少跟拍四次才能测量" else "出手偏差中位数  $ms ms")
        if(ms!=null) Key("采用并返回校准") {
            Studio.change(Studio.setup.copy(delayMs=ms))
            Studio.configure()
        }
    } else {
        Caption("${t.points} 分    命中 ${t.played} / ${t.chart.notes.size}    最长连击 ${t.best}",gold)
        Caption("正拍 ${t.count[0]}    偏早 ${t.count[1]}    偏晚 ${t.count[2]}    错拍 ${t.count[3]}    漏拍 ${t.count[4]}")
        if(p.mode==Mode.SONG && !Variant.active()) Caption("同曲同档最高 ${Studio.record} 分")
        if(p.mode==Mode.LESSON && p.lesson<3) Key("下一课 · ${72+p.lesson*12} 拍/分") {
            Studio.pick=p.copy(lesson=p.lesson+1)
            Studio.start(Mode.LESSON)
        }
    }
    Keys {
        Key("再来一次") { Studio.start(p.mode) }
        Key("返回鼓房") { Studio.homePage() }
    }
}

@Composable
private fun Meter() {
    val info=Studio.info
    Column(Modifier.fillMaxSize().background(Color(0xD10D1525),rounded).padding(18.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterVertically)) {
        Caption(info.title,gold)
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val middle=size.height*.5f
            drawLine(Color(0x665A8096),Offset(0f,middle),Offset(size.width,middle),2f)
            drawLine(mint,Offset(0f,middle),Offset(size.width*info.progress,middle),2f)
            for (hit in info.history) {
                val x=size.width*(1f-(info.frame-hit.frame)/(2f*RATE))
                val side=if(hit.hand==0) -1f else 1f
                val height=middle*side*(.22f+.78f*hit.force)
                drawLine(if(hit.hand==0) mint else gold,Offset(x,middle),Offset(x,middle+height),5f)
            }
        }
        Keys {
            Caption(info.line,mint)
            Caption(info.status)
            Key("暂停") { Studio.pause() }
            if(!Variant.active()) Key(if(Studio.help) "收起" else "辅助") { Studio.help=!Studio.help }
        }
        if(Studio.help && !Variant.active()) Keys {
            for(i in 0..4) {
                val id=if(Studio.setup.left) 4-i else i
                Key(names[id]) { Studio.assist(id) }
            }
        }
    }
}
