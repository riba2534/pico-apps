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
import com.riba2534.oilpaint3d.OilPaintApp
import com.riba2534.oilpaint3d.OilPaintSystem
import com.riba2534.oilpaint3d.StudioHudState
import com.riba2534.oilpaint3d.audio.AmbientAudio
import com.riba2534.oilpaint3d.interaction.DiagnosticTelemetry
import com.riba2534.oilpaint3d.interaction.WandVisualMode
import com.riba2534.oilpaint3d.oil.SceneId
import java.util.Locale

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

        Log.i(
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
            AttachmentPanel("loading", IntSize(780, 260)) { MixingPaintOverlay(OilPaintApp.hud) }
            AttachmentPanel("controls", IntSize(960, 700)) { GalleryControlPanel(OilPaintApp.hud) }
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
            OilPaintApp.initialize(container)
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
        Text("Oil Paint 3D · Mixing paint", style = PicoTheme.typography.headlineMedium, color = accent)
        Spacer(Modifier.height(14.dp))
        Text(h.loadingStage, style = PicoTheme.typography.titleMedium, color = Color.White)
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
        Button(onClick = { OilPaintApp.togglePanel(fromUi = true) }, size = ButtonDefaults.Small) {
            Text("展开画室 (Y)")
        }
    }
}

@Composable
private fun GalleryControlPanel(h: StudioHudState) {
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
        // Header row: title + live L/R controller connection badges + wand mode badge + hide button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Oil Paint 3D · 立体油画画室", style = PicoTheme.typography.titleLarge, color = accent)
                Text(
                    if (isAurora) "Aurora 极光雪原 · 提灯与极光星绘" else "Autumn wood 秋日森林 · 金风卷叶厚涂",
                    style = PicoTheme.typography.bodySmall,
                    color = SubText,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControllerBadge("L", h.leftConnected, accent)
                ControllerBadge("R", h.rightConnected, accent)
                val wandText = if (h.activeBrushStrokes > 0 && h.wandMode == WandVisualMode.IDLE) {
                    "笔触 ${h.activeBrushStrokes}"
                } else {
                    h.wandMode.badgeZh
                }
                Box(
                    modifier = Modifier
                        .background(guideBg, RoundedCornerShape(10.dp))
                        .border(1.dp, border.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(wandText, style = PicoTheme.typography.labelSmall, color = accent)
                }
                Button(onClick = { OilPaintApp.togglePanel(fromUi = true) }, size = ButtonDefaults.Small) {
                    Text("纯净视野 (Y)")
                }
            }
        }

        // Scene switcher row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { OilPaintApp.requestScene(SceneId.AURORA, fromUi = true) },
                size = ButtonDefaults.Regular,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (isAurora) "● Aurora 极光雪原" else "Aurora 极光雪原（长按 B）")
            }
            Button(
                onClick = { OilPaintApp.requestScene(SceneId.AUTUMN, fromUi = true) },
                size = ButtonDefaults.Regular,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (!isAurora) "● Autumn wood 秋日森林" else "Autumn wood 秋日森林（长按 B）")
            }
        }

        // Perspective & Comfort row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { OilPaintApp.setFirstPersonMode(true) },
                size = ButtonDefaults.Small,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (h.isFirstPerson) "● 走入画中" else "走入画中")
            }
            Button(
                onClick = { OilPaintApp.setFirstPersonMode(false) },
                size = ButtonDefaults.Small,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (!h.isFirstPerson) {
                        String.format(Locale.US, "● 退后赏画 (%.1fm)", h.stepBackDistance)
                    } else {
                        "退后赏画 (5.3m)"
                    },
                )
            }
            Button(
                onClick = { OilPaintApp.toggleTurnMode() },
                size = ButtonDefaults.Small,
                modifier = Modifier.weight(1f),
            ) {
                Text(h.turnMode.labelZh)
            }
            Button(
                onClick = { OilPaintApp.toggleAirBrush() },
                size = ButtonDefaults.Small,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (h.airBrushEnabled) "画笔: 开" else "画笔: 关")
            }
            Button(onClick = { OilPaintApp.resetPosition(fromUi = true) }, size = ButtonDefaults.Small) {
                Text("复位")
            }
        }

        // Curated scenic landmarks bar (also cycled blindly via X button)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("精选地标机位（左手 X 键轮切 / 射线直达）", style = PicoTheme.typography.labelMedium, color = accent)
            if (h.activeBrushStrokes > 0) {
                Button(onClick = { OilPaintApp.clearAirStrokes() }, size = ButtonDefaults.Small) {
                    Text("清笔 (${h.activeBrushStrokes})")
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            h.viewpoints.forEach { vp ->
                val active = h.activeViewpointId == vp.id
                Button(
                    onClick = { OilPaintApp.selectViewpoint(vp, fromUi = true) },
                    size = ButtonDefaults.Small,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (active) "● ${vp.label}" else vp.label)
                }
            }
        }

        // Studio Dual-Controller Guide Card (clean 2-column Chinese keymap)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(guideBg, RoundedCornerShape(16.dp))
                .border(1.dp, border.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("左手柄 (L)", style = PicoTheme.typography.labelLarge, color = accent)
                Text("摇杆：头显朝向平滑漫游  ·  握把：冲刺", style = PicoTheme.typography.bodySmall, color = SubText)
                Text("扳机：提灯/微风静赏（双击轻拂清笔）", style = PicoTheme.typography.bodySmall, color = SubText)
                Text("X 键：轮切地标  ·  Y 键：显隐面板  ·  按杆：复位", style = PicoTheme.typography.bodySmall, color = SubText)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("右手柄 (R)", style = PicoTheme.typography.labelLarge, color = accent)
                Text("摇杆左右：${h.turnMode.labelZh}  ·  上下：退后赏画缩放", style = PicoTheme.typography.bodySmall, color = SubText)
                Text(
                    if (isAurora) "扳机/上挥：空中厚涂绘笔 + 激荡极光涟漪与星雪"
                    else "扳机/轻挥：空中厚涂绘笔 + 卷起金秋落叶微风",
                    style = PicoTheme.typography.bodySmall,
                    color = SubText,
                )
                Text("A 键：跳跃  ·  B 短按：切视角 / 长按：换画卷", style = PicoTheme.typography.bodySmall, color = SubText)
            }
        }

        // Dedicated toast / status strip (fixed reserved height prevents layout shift!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (h.toast.isNotEmpty()) {
                Text(h.toast, style = PicoTheme.typography.bodyMedium, color = accent)
            } else {
                Text(
                    if (h.leftConnected || h.rightConnected) {
                        "双手柄就绪 · 按 Y 收起面板即可 100% 纯净赏画，随时挥笔互动"
                    } else {
                        "等待手柄唤醒 · 支持眼手捏合或手柄射线直接操作面板"
                    },
                    style = PicoTheme.typography.bodySmall,
                    color = MutedText,
                )
            }
        }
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
