package com.riba2534.oilpaint3d.content

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.SpatialContainerStateEvent
import com.pico.spatial.core.container.SpatialContainerStateObserver
import com.pico.spatial.core.container.SpatialContainerStateOwner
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
import com.pico.spatial.ui.input.pointer.readInteractionKindExtra
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.LocalSpatialContainerStateOwner
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import com.pico.spatial.ui.platform.toHandController
import com.riba2534.oilpaint3d.BuildConfig
import com.riba2534.oilpaint3d.OilPaintApp
import com.riba2534.oilpaint3d.OilPaintSystem
import com.riba2534.oilpaint3d.StudioHudState
import com.riba2534.oilpaint3d.audio.AmbientAudio
import com.riba2534.oilpaint3d.interaction.DiagnosticTelemetry
import com.riba2534.oilpaint3d.interaction.TurnMode
import com.riba2534.oilpaint3d.interaction.StudyStep
import com.riba2534.oilpaint3d.interaction.StudioAction
import com.riba2534.oilpaint3d.oil.SceneId

private val CardBgAurora = Color(0xE807131B)
private val CardBgAutumn = Color(0xE81C140E)
private val GuideBgAurora = Color(0x660F2430)
private val GuideBgAutumn = Color(0x66302218)
private val BorderAurora = Color(0xAA79C7B3)
private val BorderAutumn = Color(0xAAE6C38E)
private val AccentAurora = Color(0xFF8BE8C6)
private val AccentAutumn = Color(0xFFF5D59B)
private val SubText = Color(0xFFDCE3EA)
private val MutedText = Color(0xFF9FB0BC)
private val PillOnlineBg = Color(0x3340E6A8)
private val PillOfflineBg = Color(0x28FFFFFF)

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val haptic = LocalHandControllerHaptic.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val recenterManager = LocalSpatialContainerRecenterManager.current
    val containerStateOwner = LocalSpatialContainerStateOwner.current

    // Intercept Left Y / Right B back mapping inside Full Stage
    BackHandler(enabled = true) { }

    SideEffect { OilPaintApp.haptic = { type, hand -> haptic.feedback(type, hand) } }

    DisposableEffect(Unit) {
        val controllers = ControllerTrackingProvider()
        val actionListener = ControllerTrackingProvider.ControllerActionListener { data ->
            OilPaintApp.onControllerAction(data)
        }
        val poseListener = DataProvider.DataListener<ControllerTrackingData> { data ->
            OilPaintApp.onControllerPoseData(data)
        }
        controllers.addControllerActionListener(actionListener)
        controllers.addListener(poseListener)
        val ctrlStart = controllers.start()

        val hmd = HMDTrackingProvider()
        val hmdListener = DataProvider.DataListener<HMDTrackingData> { data ->
            OilPaintApp.onHmdData(data)
        }
        hmd.addListener(hmdListener)
        val hmdStart = hmd.start()

        if (BuildConfig.DEBUG) Log.i(
            DiagnosticTelemetry.TAG,
            "Stage providers started: ctrl=$ctrlStart(${controllers.state}/${controllers.supportState}) " +
                "hmd=$hmdStart(${hmd.state}/${hmd.supportState})",
        )

        val audio = AmbientAudio(context.applicationContext)
        OilPaintApp.controllers = controllers
        OilPaintApp.hmd = hmd
        OilPaintApp.audio = audio
        registerSystem<OilPaintSystem>()

        onDispose {
            unregisterSystem<OilPaintSystem>()
            // SDK 6.3.4 stop() does NOT clear action listeners; remove all listeners explicitly!
            controllers.removeControllerActionListener(actionListener)
            controllers.removeListener(poseListener)
            controllers.stop()
            hmd.removeListener(hmdListener)
            hmd.stop()
            audio.release()
            OilPaintApp.dispose()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> OilPaintApp.onLifecyclePause()
                Lifecycle.Event.ON_RESUME -> OilPaintApp.onLifecycleResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(recenterManager) {
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() {
                OilPaintApp.onSystemRecenter()
            }
        }
        recenterManager.register(listener)
        onDispose { recenterManager.unregister(listener) }
    }

    DisposableEffect(containerStateOwner) {
        val observer = object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner, event: SpatialContainerStateEvent) {
                when (event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> OilPaintApp.setContainerFocused(true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> OilPaintApp.setContainerFocused(false)
                    else -> Unit
                }
            }
        }
        containerStateOwner.stateObservable.addObserver(observer)
        onDispose { containerStateOwner.stateObservable.removeObserver(observer) }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("loading", IntSize(860, 340)) { MixingPaintOverlay(OilPaintApp.hud) }
            AttachmentPanel("controls", IntSize(1160, 860)) { GalleryControlPanel(OilPaintApp.hud) }
            AttachmentPanel("reopen", IntSize(240, 74)) { ReopenStudioPill(OilPaintApp.hud) }
        },
        initial = { content, attachments ->
            val container = Entity().apply { setName("oilPaintScenes") }
            content.addEntity(container)
            attachments.entity("loading")?.let {
                content.addEntity(it)
                OilPaintApp.loadingPanelEntity = it
            }
            attachments.entity("controls")?.let {
                it.enabled = false
                content.addEntity(it)
                OilPaintApp.controlPanelEntity = it
            }
            attachments.entity("reopen")?.let {
                it.enabled = false
                content.addEntity(it)
                OilPaintApp.reopenPanelEntity = it
            }
            OilPaintApp.initialize(container, context.applicationContext)
        },
    )
}

@Composable
private fun MixingPaintOverlay(h: StudioHudState) {
    val isAurora = h.activeScene == SceneId.AURORA
    val bg = if (isAurora) CardBgAurora else CardBgAutumn
    val border = if (isAurora) BorderAurora else BorderAutumn
    val accent = if (isAurora) AccentAurora else AccentAutumn

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg, RoundedCornerShape(24.dp))
            .border(1.5.dp, border, RoundedCornerShape(24.dp))
            .padding(horizontal = 36.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("立体油画世界", style = PicoTheme.typography.titleLarge, color = accent)
        Spacer(Modifier.height(14.dp))
        Text(h.loadingStage.substringBefore(" · ").take(16), style = PicoTheme.typography.bodyMedium, color = Color.White)
        Spacer(Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(12.dp)
                .background(Color(0x55FFFFFF), RoundedCornerShape(6.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(h.loadingProgress.coerceIn(0.03f, 1f))
                    .height(12.dp)
                    .background(accent, RoundedCornerShape(6.dp)),
            )
        }
    }
}

@Composable
private fun ReopenStudioPill(h: StudioHudState) {
    val panel = h.panel
    val isAurora = h.activeScene == SceneId.AURORA
    val bg = if (isAurora) CardBgAurora else CardBgAutumn
    val border = if (isAurora) BorderAurora else BorderAutumn

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg, RoundedCornerShape(20.dp))
            .border(1.5.dp, border, RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Button(onClick = { OilPaintApp.setPanelExpanded(panel, true) }, size = ButtonDefaults.Small) {
            Text("展开画室 (Y)")
        }
    }
}

@Composable
private fun GalleryControlPanel(h: StudioHudState) {
    val panel = h.panel
    val isAurora = h.activeScene == SceneId.AURORA
    val bg = if (isAurora) CardBgAurora else CardBgAutumn
    val guideBg = if (isAurora) GuideBgAurora else GuideBgAutumn
    val border = if (isAurora) BorderAurora else BorderAutumn
    val accent = if (isAurora) AccentAurora else AccentAutumn

    DisposableEffect(Unit) {
        onDispose {
            OilPaintApp.onPanelPointerHover(HandController.Left, false)
            OilPaintApp.onPanelPointerHover(HandController.Right, false)
        }
    }

    val hoverGuardModifier = Modifier.pointerInput("controls_hover_guard") {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val hovering = when (event.type) {
                    PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press -> true
                    PointerEventType.Exit -> false
                    else -> null
                }
                if (hovering != null) {
                    event.changes.forEach { change ->
                        val hand = runCatching { change.readInteractionKindExtra().toHandController() }
                            .getOrDefault(HandController.Unknown)
                        OilPaintApp.onPanelPointerHover(hand, hovering)
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(hoverGuardModifier)
            .background(bg, RoundedCornerShape(24.dp))
            .border(1.5.dp, border, RoundedCornerShape(24.dp))
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (isAurora) "极光画室" else "秋林画室", style = PicoTheme.typography.titleLarge, color = accent,
                modifier = Modifier.weight(1f))
            ControllerBadge("L", h.leftConnected, accent)
            ControllerBadge("R", h.rightConnected, accent)
            StudioButton(if (panel.paused) "继续" else "暂停", Modifier.weight(.6f)) { OilPaintApp.pressPause(panel) }
            if (panel.canCollapse) {
                StudioButton("收起 Y", Modifier.weight(.7f)) { OilPaintApp.setPanelExpanded(panel, false) }
            }
        }
        if (panel.paused) {
            Text("画室已暂停。点继续恢复漫游和落笔。", color = accent, style = PicoTheme.typography.bodyMedium)
            return@Column
        }
        if (h.studying) {
            StudyPanel(h, accent)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioButton("极光雪原", Modifier.weight(1f)) { OilPaintApp.requestScene(SceneId.AURORA) }
            StudioButton("秋日森林", Modifier.weight(1f)) { OilPaintApp.requestScene(SceneId.AUTUMN) }
            StudioButton("借火入画", Modifier.weight(1f)) { OilPaintApp.studioAction(StudioAction.ENTER) }
        }
        Text("地标   /   X 轮换    ·    长按 B 换景", style = PicoTheme.typography.labelMedium, color = accent)
        h.viewpoints.chunked(3).forEachIndexed { index, viewpoints ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (vp in viewpoints) {
                    StudioButton(if (h.activeViewpointId == vp.id) "· ${vp.label}" else vp.label, Modifier.weight(1f)) {
                        OilPaintApp.selectViewpoint(vp)
                    }
                }
                if (index == 1) StudioButton("复位", Modifier.weight(1f)) { OilPaintApp.resetPosition() }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioButton(if (h.isFirstPerson) "退后赏画" else "走入画中", Modifier.weight(1f)) {
                OilPaintApp.setFirstPersonMode(!h.isFirstPerson)
            }
            StudioButton(if (h.turnMode == TurnMode.SNAP_30) "瞬转 30°" else "平滑转向", Modifier.weight(1f)) {
                OilPaintApp.toggleTurnMode()
            }
            StudioButton(if (h.airBrushEnabled) "画笔开" else "画笔关", Modifier.weight(1f)) { OilPaintApp.toggleAirBrush() }
            StudioButton("清笔", Modifier.weight(.7f)) { OilPaintApp.clearAirStrokes() }
        }
        Text(h.toast.ifBlank { "右扳机挥笔   ·   左扳机双击清笔   ·   A 跳跃" },
            style = PicoTheme.typography.bodySmall, color = SubText)
    }
}

@Composable
private fun StudyPanel(h: StudioHudState, accent: Color) {
    val studio = h.activeScene == SceneId.AURORA
    val step = h.task
    val guide = when (step) {
        StudyStep.GOLD -> "右扳机点画框右下金盏，松开后落笔"
        StudyStep.TRACE -> "按住右扳机，沿亮点连成一笔再松开"
        StudyStep.SEAL -> "到北窗看极光，再带金脊去溪桥"
        StudyStep.FLOW -> "瞄准${h.goal}金环中心，按住右扳机，偏了可重新瞄准"
        StudyStep.MISSED -> "叶片漂远了，向${h.goal}引流再试"
        StudyStep.COMPLETE -> "金叶归湾，画布已留印"
    }
    Text("借火入画    /    ${h.progress}", style = PicoTheme.typography.labelMedium, color = accent)
    Text(guide, style = PicoTheme.typography.bodyMedium, color = SubText)
    Text(h.message.ifBlank { when {
        step == StudyStep.FLOW -> "两片归湾即完成，也可直接点下方引流按钮"
        step < StudyStep.SEAL -> "也可用下方辅助操作，青色圆钮撤销"
        else -> "已在本机保存画作"
    } },
        style = PicoTheme.typography.bodySmall, color = MutedText)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val buttons = when {
            !studio && step < StudyStep.SEAL -> emptyList()
            studio && step >= StudyStep.SEAL && step != StudyStep.COMPLETE ->
                listOf("去溪桥" to StudioAction.BRIDGE)
            step == StudyStep.GOLD -> listOf("辅助蘸金" to StudioAction.GOLD)
            step == StudyStep.TRACE -> listOf("顺向描线" to StudioAction.TRACE, "反向描线" to StudioAction.REVERSE)
            step == StudyStep.FLOW -> listOf("引向左湾" to StudioAction.LEFT, "引向右湾" to StudioAction.RIGHT)
            step == StudyStep.MISSED -> listOf("重试引流" to StudioAction.RETRY)
            step == StudyStep.COMPLETE -> if (studio) listOf("再画一幅" to StudioAction.AGAIN)
                else listOf("回画室赏画" to StudioAction.RETURN)
            else -> listOf("开始引流" to StudioAction.BRIDGE)
        }
        val inspect = when {
            studio -> "斜看油彩" to StudioAction.ANGLE
            h.activeViewpointId == "piles" -> "回到溪湾" to StudioAction.PILES
            else -> "桥桩分流" to StudioAction.PILES
        }
        val views = when {
            studio && step == StudyStep.COMPLETE ->
                listOf("再看溪桥" to StudioAction.BRIDGE, "窗边看光" to StudioAction.WINDOW)
            studio && step >= StudyStep.SEAL -> listOf(inspect, "窗边看光" to StudioAction.WINDOW)
            else -> listOf(inspect)
        }
        (buttons + views).forEach { (label, action) ->
            StudioButton(label, Modifier.weight(1f)) { OilPaintApp.studioAction(action) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioButton("撤销一笔", Modifier.weight(1f)) { OilPaintApp.studioAction(StudioAction.UNDO) }
        StudioButton(if (studio) "回画架" else "回画室", Modifier.weight(1f)) { OilPaintApp.studioAction(StudioAction.RETURN) }
        StudioButton("自由画", Modifier.weight(1f)) { OilPaintApp.studioAction(StudioAction.FREE) }
    }
}

@Composable
private fun StudioButton(label: String, modifier: Modifier, click: () -> Unit) {
    Button(onClick = click, size = ButtonDefaults.Small, modifier = modifier) {
        Text(label, style = PicoTheme.typography.labelMedium)
    }
}

@Composable
private fun ControllerBadge(label: String, connected: Boolean, accent: Color) {
    val bg = if (connected) PillOnlineBg else PillOfflineBg
    val fg = if (connected) accent else MutedText
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(10.dp))
            .border(1.dp, fg.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            if (connected) "● $label" else "○ $label",
            style = PicoTheme.typography.labelSmall,
            color = fg,
        )
    }
}
