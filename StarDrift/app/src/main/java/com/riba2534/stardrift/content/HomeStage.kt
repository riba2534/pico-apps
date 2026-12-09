package com.riba2534.stardrift.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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
        val listener = ControllerTrackingProvider.ControllerActionListener { Game.input.set(it) }
        controllers.addControllerActionListener(listener)
        controllers.start()
        val hmd = HMDTrackingProvider()
        hmd.start()
        Game.controllers = controllers
        Game.hmd = hmd
        val sfx = Sfx(context.applicationContext)
        Game.sfx = sfx
        sfx.music(true)
        registerSystem<RaceSystem>()
        onDispose {
            unregisterSystem<RaceSystem>()
            controllers.removeControllerActionListener(listener)
            controllers.stop()
            hmd.stop()
            Game.sfx = null
            sfx.release()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> { Game.paused = true; Game.sfx?.pauseAll() }
                Lifecycle.Event.ON_RESUME -> { Game.paused = false; Game.sfx?.resumeAll(withMusic = true); Game.recenter() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("hud", IntSize(1100, 400)) { HudPanel(Game.hud) }
            AttachmentPanel("menu", IntSize(960, 720)) { MenuPanel(Game.hud) }
        },
        initial = { content, attachments ->
            val refs = SceneBuilder.build(Game.race.track)
            content.addEntity(refs.skyRoot)
            content.addEntity(refs.worldRoot)
            attachments.entity("hud")?.let { content.addEntity(it); Game.hudPanel = it }
            attachments.entity("menu")?.let { content.addEntity(it); Game.menuPanel = it }
            Game.scene = refs
        },
    )
}

@Composable
private fun HudPanel(h: HudState) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (h.phase == Phase.COUNTDOWN) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(if (h.countdown > 0) "${h.countdown}" else "出发", style = PicoTheme.typography.headlineLarge)
                Spacer(Modifier.height(16.dp))
                Text(h.tip, style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelSecondary)
                Spacer(Modifier.height(12.dp))
                InputRow(h)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Column {
                Text("${h.speedKmh}", style = PicoTheme.typography.headlineLarge,
                    color = if (h.boosting) PicoTheme.colorScheme.alert else PicoTheme.colorScheme.labelPrimary)
                Text("km/h", style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelSecondary)
            }
            Stat("圈数", "${h.lap}/${h.totalLaps}")
            Stat("名次", "${h.place}/4")
            Stat("用时", Game.formatTime(h.raceTime))
            Stat("最快圈", if (h.bestLap > 0f) Game.formatTime(h.bestLap) else "--")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("氮气", style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
            repeat(2) { i ->
                Pill(on = i < h.nitroCount, color = PicoTheme.colorScheme.interaction, width = 44)
            }
            Meter(h.nitroGauge, PicoTheme.colorScheme.interaction, 160)
            Text("集气", style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
            val levelColors = listOf(PicoTheme.colorScheme.interaction, PicoTheme.colorScheme.alert, PicoTheme.colorScheme.error)
            repeat(3) { i ->
                Pill(on = h.drifting && h.chargeLevel > i, color = levelColors[i], width = 70)
            }
            Spacer(Modifier.width(8.dp))
            Text(if (h.wheelMode) "方向盘" else "摇杆", style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelTertiary)
        }
        InputRow(h)
        Text(
            if (h.banner.isNotEmpty()) h.banner else h.tip,
            style = PicoTheme.typography.titleLarge,
            color = if (h.banner.isNotEmpty()) PicoTheme.colorScheme.labelPrimary else PicoTheme.colorScheme.labelSecondary,
        )
    }
}

/** Live feedback of what the controllers are sending: steering, throttle and the drift button. */
@Composable
private fun InputRow(h: HudState) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("转向", style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
        // centered steering bar: fills left or right from the middle
        val half = 110
        Row {
            Box(Modifier.width(half.dp).height(14.dp).background(PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(7.dp)), contentAlignment = Alignment.CenterEnd) {
                val w = (half * (-h.steerInput).coerceIn(0f, 1f)).toInt()
                if (w > 0) Box(Modifier.width(w.dp).height(14.dp).background(PicoTheme.colorScheme.interaction, RoundedCornerShape(7.dp)))
            }
            Spacer(Modifier.width(4.dp))
            Box(Modifier.width(half.dp).height(14.dp).background(PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(7.dp))) {
                val w = (half * h.steerInput.coerceIn(0f, 1f)).toInt()
                if (w > 0) Box(Modifier.width(w.dp).height(14.dp).background(PicoTheme.colorScheme.interaction, RoundedCornerShape(7.dp)))
            }
        }
        Text("油门", style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
        Meter(h.throttleInput, PicoTheme.colorScheme.passable, 140)
        Text("漂移键", style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary)
        Pill(on = h.driftHeld, color = PicoTheme.colorScheme.alert, width = 56)
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = PicoTheme.typography.titleLarge)
        Text(label, style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelSecondary)
    }
}

@Composable
private fun Pill(on: Boolean, color: Color, width: Int) {
    Box(
        Modifier.width(width.dp).height(16.dp)
            .background(if (on) color else PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(8.dp)),
    )
}

@Composable
private fun Meter(value: Float, color: Color, width: Int) {
    Box(Modifier.width(width.dp).height(12.dp).background(PicoTheme.colorScheme.fillTertiary, RoundedCornerShape(6.dp))) {
        Box(Modifier.width((width * value.coerceIn(0f, 1f)).dp).height(12.dp).background(color, RoundedCornerShape(6.dp)))
    }
}

@Composable
private fun MenuPanel(h: HudState) {
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (h.phase == Phase.FINISHED) {
            Text("比赛结束", style = PicoTheme.typography.headlineLarge)
            Text("第 ${h.place} 名 · 用时 ${Game.formatTime(h.finishTime)} · 最快圈 ${if (h.bestLap > 0f) Game.formatTime(h.bestLap) else "--"}",
                style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelSecondary)
            Spacer(Modifier.height(6.dp))
            h.standings.forEach { Text(it, style = PicoTheme.typography.bodyLarge) }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { Game.startRace() }, size = ButtonDefaults.Regular) { Text("再来一局（A）") }
        } else {
            Text("星轨漂移", style = PicoTheme.typography.headlineLarge)
            Text("STARDRIFT · 星空霓虹卡丁车", style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelSecondary)
            Spacer(Modifier.height(6.dp))
            val rows = listOf(
                "右扳机" to "油门",
                "左扳机" to "刹车 / 倒车",
                "任意摇杆左右" to "转向",
                "侧面握把键（转弯时捏住）" to "漂移集气，松开喷射",
                "A / X" to "使用氮气（漂移攒满获得）",
                "B" to "切换追尾 / 沙盘视角",
                "Y" to "切换方向盘模式（双手转动手柄）",
                "右摇杆上下" to "镜头远近（左右也能转向）",
                "按下摇杆" to "重新居中",
            )
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth(0.82f), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(k, style = PicoTheme.typography.bodyLarge, color = PicoTheme.colorScheme.labelSecondary)
                    Text(v, style = PicoTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { Game.startRace() }, size = ButtonDefaults.Regular) { Text("开始比赛（A）") }
        }
        if (h.banner.isNotEmpty()) Text(h.banner, style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelTertiary)
    }
}
