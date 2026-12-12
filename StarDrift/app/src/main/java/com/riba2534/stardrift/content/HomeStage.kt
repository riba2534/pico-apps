package com.riba2534.stardrift.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.pico.spatial.core.container.SpatialContainerStateEvent
import com.pico.spatial.core.container.SpatialContainerStateObserver
import com.pico.spatial.core.container.SpatialContainerStateOwner
import com.pico.spatial.ui.platform.LocalSpatialContainerStateOwner
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import com.riba2534.stardrift.game.Mode
import com.riba2534.stardrift.game.Garage
import com.riba2534.stardrift.game.ViewMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.riba2534.stardrift.Game
import com.riba2534.stardrift.HudState
import com.riba2534.stardrift.HudProbe
import com.riba2534.stardrift.RaceSystem
import com.riba2534.stardrift.audio.Sfx
import com.riba2534.stardrift.game.Phase
import com.riba2534.stardrift.render.SceneBuilder

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val haptic = LocalHandControllerHaptic.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Left Y / right B are mapped to Android Back inside a Stage; the game uses them as buttons.
    BackHandler(enabled = true) { }

    SideEffect { Game.haptic = { type, hand -> haptic.feedback(type, hand) } }

    DisposableEffect(Unit) {
        val controllers = ControllerTrackingProvider()
        val listener = ControllerTrackingProvider.ControllerActionListener { Game.onInput(it) }
        controllers.addControllerActionListener(listener)
        controllers.start()
        val hmd = HMDTrackingProvider()
        hmd.start()
        Game.controllers = controllers
        Game.hmd = hmd
        val sfx = Sfx(context.applicationContext)
        Game.sfx = sfx
        registerSystem<RaceSystem>()
        onDispose {
            unregisterSystem<RaceSystem>()
            controllers.removeControllerActionListener(listener)
            controllers.stop()
            hmd.stop()
            Game.detach()
            Game.sfx = null
            sfx.release()
        }
    }

    val owner = LocalSpatialContainerStateOwner.current
    DisposableEffect(owner) {
        val observer = object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner, event: SpatialContainerStateEvent) {
                when (event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> Game.focus(focus = true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> Game.focus(focus = false)
                    else -> Unit
                }
            }
        }
        owner.stateObservable.addObserver(observer)
        onDispose { owner.stateObservable.removeObserver(observer) }
    }
    val manager = LocalSpatialContainerRecenterManager.current
    DisposableEffect(manager) {
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() { Game.recenter() }
        }
        manager.register(listener)
        onDispose { manager.unregister(listener) }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> Game.focus(resume = false)
                Lifecycle.Event.ON_RESUME -> Game.focus(resume = true)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            // AttachmentPanel sizes are physical texture pixels. Match the layout coordinate system.
            AttachmentPanel("hud", IntSize(1080, 310)) {
                CompositionLocalProvider(LocalDensity provides Density(1f)) { HudPanel(Game.hud) }
            }
            AttachmentPanel("menu", IntSize(1080, 720)) {
                CompositionLocalProvider(LocalDensity provides Density(1f)) { MenuPanel(Game.hud) }
            }
        },
        initial = { content, attachments ->
            val refs = SceneBuilder.build(Game.race.track)
            content.addEntity(refs.skyRoot)
            content.addEntity(refs.worldRoot)
            attachments.entity("hud")?.let { content.addEntity(it); Game.hudPanel = it }
            attachments.entity("menu")?.let { content.addEntity(it); Game.menuPanel = it }
            Game.attach(context.applicationContext, refs)
        },
    )
}

private val panel = Color(0xF4081026)
private val ice = Color(0xFF6DEEFF)
private val gold = Color(0xFFFFC960)
private val mist = Color(0xFFBCD0F3)
private val bars = listOf(ice, gold, Color(0xFFFF81EA))

@Composable
private fun HudPanel(h: HudState) {
    if (LocalContext.current.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
        CheckPanelMetrics()
    if (h.garage != null) {
        Row(Modifier.fillMaxWidth().height(130.dp).background(panel, RoundedCornerShape(30.dp)).padding(22.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            val dash = h.garage == Garage.DASH
            Label(if (dash) "静态车库  /  仪表" else "静态车库  /  车身")
            Action(if (dash) "整车特写（B）" else "座舱特写（B）") { Game.garage(if (dash) Garage.BODY else Garage.DASH) }
            Action("返回标题（A）") { Game.title() }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().background(panel, RoundedCornerShape(30.dp)).padding(horizontal = 40.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // The Debug comparison inlines these same four rows into the original restart scope.
        if (HudProbe.original) {
            TimingContent(h, h)
            GaugeContent(h, h)
            ControlContent(h, h)
            MessageContent(h)
        } else {
            val labels = HudProbe.text(h)
            TimingRow(h, labels)
            GaugeRow(h, labels)
            ControlRow(h, labels)
            MessageRow(labels)
        }
    }
}

@Composable
private fun TimingRow(h: HudState, labels: HudState) = TimingContent(h, labels)

@Composable
private fun GaugeRow(h: HudState, labels: HudState) = GaugeContent(h, labels)

@Composable
private fun ControlRow(h: HudState, labels: HudState) = ControlContent(h, labels)

@Composable
private fun MessageRow(h: HudState) = MessageContent(h)

// Inline keeps the original comparison in the parent scope without another restart group.
@Composable
@Suppress("NOTHING_TO_INLINE")
private inline fun TimingContent(h: HudState, labels: HudState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (labels.phase == Phase.COUNTDOWN) "起跑  ${labels.countdown}" else "${labels.speedKmh} km/h",
            style = PicoTheme.typography.headlineLarge.copy(fontSize = 48.sp, lineHeight = 52.sp), color = if (h.boosting) gold else Color.White)
        if (labels.mode == Mode.PRACTICE) Stat("单人", "首弯练习")
        else {
            Stat("圈数", "${labels.lap}/${labels.totalLaps}")
            Stat("名次", "${labels.place}/4")
        }
        Stat("用时", Game.formatTime(labels.raceTime))
        Stat("最快圈", if (labels.bestLap > 0f) Game.formatTime(labels.bestLap) else "--")
    }
}

@Composable
@Suppress("NOTHING_TO_INLINE")
private inline fun GaugeContent(h: HudState, labels: HudState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("氮气")
        repeat(2) { Pill(it < h.nitroCount, ice, 40) }
        Meter(h.nitroGauge, ice, 94)
        Label("集气")
        repeat(3) { i ->
            val start = listOf(0f, 0.7f, 1.6f)[i]
            val end = listOf(0.7f, 1.6f, 2.6f)[i]
            Meter((h.chargeProgress * 2.6f - start) / (end - start), bars[i], 84)
        }
        Label(if (labels.mode == Mode.DEMO) "模拟驾驶" else if (labels.wheelMode) "方向盘" else "摇杆")
        Label(when (labels.view) {
            ViewMode.CHASE -> "追尾"
            ViewMode.COCKPIT -> "座舱"
            ViewMode.OVERVIEW -> "沙盘"
        })
    }
}

@Composable
@Suppress("NOTHING_TO_INLINE")
private inline fun ControlContent(h: HudState, labels: HudState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("转向")
        Box(Modifier.width(108.dp), contentAlignment = Alignment.CenterEnd) {
            Meter(-h.steerInput, ice, 108, reversed = true)
        }
        Meter(h.steerInput, ice, 108)
        Label("油门")
        Meter(h.throttleInput, Color(0xFF95FCA9), 118)
        Label("握把")
        Pill(h.driftHeld, gold, 62)
        if (labels.drifting) Label("${labels.chargeLevel} 档")
    }
}

@Composable
@Suppress("NOTHING_TO_INLINE")
private inline fun MessageContent(h: HudState) {
    val text = if (h.phase != Phase.COUNTDOWN && h.banner.isNotEmpty()) h.banner else h.tip
    Text(text.ifEmpty { "左摇杆按下暂停  ·  B 切视角" }, style = PicoTheme.typography.titleLarge.copy(fontSize = 34.sp, lineHeight = 44.sp), color = gold)
}

/** Verify the widest combinations on the headset using its actual fonts and attachment density. */
@Composable
private fun CheckPanelMetrics() {
    val measure = rememberTextMeasurer()
    val text = PicoTheme.typography.bodyLarge.copy(fontSize = 29.sp, lineHeight = 37.sp)
    val stat = PicoTheme.typography.titleLarge.copy(fontSize = 36.sp, lineHeight = 42.sp)
    val speed = PicoTheme.typography.headlineLarge.copy(fontSize = 48.sp, lineHeight = 52.sp)
    val tip = PicoTheme.typography.titleLarge.copy(fontSize = 34.sp, lineHeight = 44.sp)
    val button = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp)
    LaunchedEffect(measure) {
        fun width(value: String, style: androidx.compose.ui.text.TextStyle = text) =
            measure.measure(value, style, softWrap = false).size.width
        val top = width("255 km/h", speed) + 2 * width("888:88.88", stat) +
            maxOf(2 * maxOf(width("3/3", stat), width("名次")), width("首弯练习", stat))
        val gauges = width("氮气集气模拟驾驶座舱") + 80 + 94 + 252 + 9 * 14
        val input = width("转向油门握把3 档") + 216 + 118 + 62 + 7 * 18
        val message = maxOf(width("前方右弯  ·  保持油门，等转向提示", tip),
            width("第 3 段 88888.88 秒  +88888.88", tip))
        val menu = maxOf(width("右扳机加速  ·  左扳机制动或倒车  ·  横推任意摇杆转向"),
            width("末圈分段（秒）  88888.88  /  88888.88  /  88888.88"))
        val buttons = listOf("三圈正赛（A）", "首弯练习（X）", "模拟驾驶回放", "静态车库").map { width(it, button) }
        android.util.Log.i("StarDriftScene", "HUD widths=[$top,$gauges,$input,$message]/1000 " +
            "menu=$menu/992 buttonText=$buttons buttonWidths=[252,252,240,186]")
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = PicoTheme.typography.bodyLarge.copy(fontSize = 29.sp, lineHeight = 37.sp), color = mist)
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = PicoTheme.typography.titleLarge.copy(fontSize = 36.sp, lineHeight = 42.sp), color = ice)
        Label(label)
    }
}

@Composable
private fun Pill(on: Boolean, color: Color, width: Int) = Meter(if (on) 1f else 0f, color, width)

@Composable
private fun Meter(value: Float, color: Color, width: Int, reversed: Boolean = false) {
    Box(Modifier.width(width.dp).height(18.dp).background(Color(0xFF374468), RoundedCornerShape(6.dp)),
        contentAlignment = if (reversed) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.width((width * value.coerceIn(0f, 1f)).dp).height(18.dp).background(color, RoundedCornerShape(6.dp)))
    }
}

@Composable
private fun Action(label: String, width: Int = 285, tap: () -> Unit) {
    Button(modifier = Modifier.height(78.dp).width(width.dp).semantics { contentDescription = label }, onClick = tap, size = ButtonDefaults.Regular) {
        Text(label, style = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp))
    }
}

@Composable
private fun MenuPanel(h: HudState) {
    Column(
        Modifier.fillMaxSize().background(panel, RoundedCornerShape(38.dp)).padding(44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        val practice = h.mode == Mode.PRACTICE
        val heading = when {
            h.paused -> "已暂停"
            h.phase == Phase.TITLE -> "星轨漂移"
            practice -> if (h.firstTurbo > 0) "首弯小喷成功  ·  ${h.firstTurbo} 档" else "再试一次首弯"
            h.mode == Mode.DEMO -> "模拟驾驶回放结束"
            else -> "第 ${h.place} 名完赛"
        }
        Text(heading, style = PicoTheme.typography.headlineLarge.copy(fontSize = 52.sp, lineHeight = 60.sp), color = Color.White)
        if (h.phase == Phase.FINISHED && !practice) {
            Label("总用时 ${Game.formatTime(h.finishTime)}  ·  最快圈 ${Game.formatTime(h.bestLap)}")
            Label("末圈分段（秒）  ${h.sectors}")
            h.standings.forEach { Label(it) }
        } else {
            Text("STARDRIFT   /   环站赛道    814 米", style = PicoTheme.typography.titleLarge, color = ice)
            Label("右扳机加速  ·  左扳机制动或倒车  ·  横推任意摇杆转向")
            Label("超过 43 km/h 入弯捏握把，集气亮格后松开小喷")
            Label("A / X 氮气  ·  B 切追尾、座舱、沙盘  ·  Y 方向盘")
            Label("右摇杆上下调镜距，按下居中  ·  左摇杆按下暂停")
            Label("首弯练习提供转向辅助，模拟驾驶自动切入座舱")
        }
        Text("路线纪录   " + if (h.record > 0f) Game.formatTime(h.record) else "尚无正赛圈速",
            style = PicoTheme.typography.titleLarge, color = gold)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (h.paused) {
                Action("继续（A）") { Game.togglePause() }
                Action("重开（X）") { Game.startRace(h.mode) }
                Action("返回标题（B）") { Game.title() }
            } else if (h.phase == Phase.FINISHED) {
                Action("再来一局（A）") { Game.startRace(h.mode) }
                Action("返回标题") { Game.title() }
            } else {
                Action("三圈正赛（A）", 252) { Game.startRace() }
                Action("首弯练习（X）", 252) { Game.startRace(Mode.PRACTICE) }
                Action("模拟驾驶回放", 240) { Game.startRace(Mode.DEMO) }
                Action("静态车库", 186) { Game.garage(Garage.BODY) }
            }
        }
    }
}
