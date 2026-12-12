package com.riba2534.crimsonloong.content

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.SpatialContainerStateEvent
import com.pico.spatial.core.container.SpatialContainerStateObserver
import com.pico.spatial.core.container.SpatialContainerStateOwner
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.LocalSpatialContainerStateOwner
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import com.riba2534.crimsonloong.BuildConfig
import com.riba2534.crimsonloong.CrimsonApp
import com.riba2534.crimsonloong.CrimsonSystem
import com.riba2534.crimsonloong.CrimsonUiState
import com.riba2534.crimsonloong.audio.ScoreAudio
import com.riba2534.crimsonloong.core.StoryChapter
import com.riba2534.crimsonloong.core.VrViewpoint
import com.riba2534.crimsonloong.render.WorldSceneBuilder

// Imperial dark-lacquer & burnished gold Eastern aesthetic palette
private val LacquerBg = Color(0xDC110B0A)
private val LacquerCard = Color(0xB81E1210)
private val LacquerStrip = Color(0xCC170E0C)
private val GoldPrimary = Color(0xFFE8B85C)
private val GoldSoft = Color(0xCCCFB180)
private val GoldBorder = Color(0x88C8943E)
private val VermilionActive = Color(0xFFD4381E)
private val VermilionGlow = Color(0xFF9C2314)
private val FrostAccent = Color(0xFF2B6EA8)
private val FrostBorder = Color(0xFF7FD6FF)
private val JadeOnline = Color(0xFF4CE0A8)
private val PearlGlow = Color(0xFFFFC14D)
private val OfflineDot = Color(0xFF6B5F58)
private val InkButton = Color(0xCC241816)
private val TextIvory = Color(0xFFF7EFE2)
private val TextMuted = Color(0xFFBAA996)

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val haptic = LocalHandControllerHaptic.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val recenterManager = LocalSpatialContainerRecenterManager.current
    val containerStateOwner = LocalSpatialContainerStateOwner.current

    // Intercept Left Y / Right B system Back mapping inside Full Stage
    BackHandler(enabled = true) { }

    SideEffect { CrimsonApp.haptic = { type, hand -> haptic.feedback(type, hand) } }

    DisposableEffect(Unit) {
        val controllers = ControllerTrackingProvider()
        val listener = ControllerTrackingProvider.ControllerActionListener { action ->
            CrimsonApp.onControllerAction(action)
        }
        controllers.addControllerActionListener(listener)
        val ctrlStart = controllers.start()

        val hmd = HMDTrackingProvider()
        val hmdStart = hmd.start()
        if (BuildConfig.DEBUG) Log.i(
            "CrimsonInput",
            "Tracking started: ctrlStart=$ctrlStart ctrlState=${controllers.state} ctrlSupport=${controllers.supportState} " +
                "hmdStart=$hmdStart hmdSupport=${hmd.supportState}",
        )

        val audio = ScoreAudio(context.applicationContext)
        CrimsonApp.controllers = controllers
        CrimsonApp.hmd = hmd
        CrimsonApp.audio = audio
        registerSystem<CrimsonSystem>()

        onDispose {
            unregisterSystem<CrimsonSystem>()
            controllers.removeControllerActionListener(listener)
            controllers.stop()
            hmd.stop()
            CrimsonApp.audio = null
            audio.release()
            CrimsonApp.cleanup()
        }
    }

    DisposableEffect(recenterManager) {
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() {
                CrimsonApp.onSystemRecenter(showFeedbackToast = false)
            }
        }
        recenterManager.register(listener)
        onDispose { recenterManager.unregister(listener) }
    }

    DisposableEffect(containerStateOwner) {
        val observer = object : SpatialContainerStateObserver {
            override fun onStateChanged(
                source: SpatialContainerStateOwner,
                event: SpatialContainerStateEvent,
            ) {
                when (event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> CrimsonApp.onStageFocusChanged(true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> CrimsonApp.onStageFocusChanged(false)
                    else -> Unit
                }
            }
        }
        containerStateOwner.stateObservable.addObserver(observer)
        onDispose { containerStateOwner.stateObservable.removeObserver(observer) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> CrimsonApp.onLifecyclePause()
                Lifecycle.Event.ON_RESUME -> CrimsonApp.onLifecycleResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("loading", IntSize(840, 360)) { LoadingOverlay(CrimsonApp.ui) }
            AttachmentPanel("controls", IntSize(1660, 720)) { SpatialControlPanel(CrimsonApp.ui) }
            AttachmentPanel("mini", IntSize(340, 100)) { MiniRestorePill() }
        },
        initial = { content, attachments ->
            attachments.entity("loading")?.let { content.addEntity(it); CrimsonApp.loadingPanel = it }

            val refs = WorldSceneBuilder.build(context.applicationContext, { sky -> content.addEntity(sky) }) { progress, status ->
                CrimsonApp.ui.loadProgress = progress
                CrimsonApp.ui.loadStatus = status
            }
            content.addEntity(refs.worldRoot)
            // Attach UI panels AFTER 3D world (matching proven SpatialView depth order)
            attachments.entity("controls")?.let { content.addEntity(it); CrimsonApp.controlPanel = it }
            attachments.entity("mini")?.let { content.addEntity(it); CrimsonApp.miniPanel = it }
            CrimsonApp.world = refs
            CrimsonApp.ui.ready = true
        },
    )
}

/** Tracks controller ray hover over an AttachmentPanel to prevent Trigger click / miracle conflicts. */
private fun Modifier.trackUiPanelHover(isControlPanel: Boolean): Modifier = pointerInput(isControlPanel) {
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press -> {
                        CrimsonApp.onUiPanelHover(isControlPanel, hovering = true)
                    }
                    PointerEventType.Exit -> {
                        CrimsonApp.onUiPanelHover(isControlPanel, hovering = false)
                    }
                    else -> Unit
                }
            }
        }
    } finally {
        CrimsonApp.onUiPanelHover(isControlPanel, hovering = false)
    }
}

@Composable
private fun LoadingOverlay(state: CrimsonUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0xEB150C0A), Color(0xEB0B0708))))
            .border(1.5.dp, GoldBorder, RoundedCornerShape(24.dp))
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "赤 龍 · Crimson Loong",
            color = GoldPrimary,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = state.loadStatus,
            color = TextIvory,
            fontSize = 18.sp,
        )
        Spacer(Modifier.height(22.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF2B1C19)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(state.loadProgress.coerceIn(0.04f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Brush.horizontalGradient(listOf(VermilionActive, GoldPrimary))),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "${(state.loadProgress * 100).toInt()}%  ·  选择开场机位与声音",
            color = GoldSoft,
            fontSize = 14.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (vp in listOf(VrViewpoint.VALLEY_PANORAMA, VrViewpoint.DRAGON_CLOSEUP)) {
                ActionBtn(vp.label, active = state.viewpoint == vp) { CrimsonApp.selectViewpoint(vp, snap = true) }
            }
            ActionBtn(if (state.muted) "开声" else "静音", active = state.muted) { CrimsonApp.toggleMute() }
        }
    }
}

@Composable
private fun SpatialControlPanel(state: CrimsonUiState) {
    val lengthConverter = LocalPhysicalLengthConverter.current

    // Consume Back inside the attachment ComposeView too so Y/B never leak when hovering UI
    BackHandler(enabled = true) { }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                val wM = with(lengthConverter) { dpToLength(size.width.toDp(), LengthUnit.Meters) }
                val hM = with(lengthConverter) { dpToLength(size.height.toDp(), LengthUnit.Meters) }
                CrimsonApp.updatePanelPhysicalSize(isControlPanel = true, widthMeters = wM, heightMeters = hM)
            }
            .trackUiPanelHover(isControlPanel = true)
            .clip(RoundedCornerShape(20.dp))
            .background(LacquerBg)
            .border(1.5.dp, GoldBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // ---- Row 1: Title, Live Clock & Primary Controls ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("赤龍", color = GoldPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            ClockReadout(state, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                ActionBtn(if (state.playing) "暂停" else "播放", active = !state.playing) { CrimsonApp.togglePlay() }
                if (state.trialActive) {
                    ActionBtn("再试", active = true) { CrimsonApp.startTrial() }
                    ActionBtn("自由观影", active = false, accentFrost = true) { CrimsonApp.exitTrial() }
                } else {
                    ActionBtn("龙吟", active = true) { CrimsonApp.triggerDragonRoar() }
                    ActionBtn("引雷", active = false, accentFrost = true) { CrimsonApp.triggerThunder() }
                }
                ActionBtn(if (state.muted) "开声" else "静音", active = state.muted) { CrimsonApp.toggleMute() }
                ActionBtn("居中", active = false) { CrimsonApp.recenter() }
                ActionBtn("隐藏", active = false) { CrimsonApp.setPanelVisible(false) }
            }
        }

        // ---- Row 2: 5 Curated VR Comfort Viewpoints ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LacquerCard)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("机位", color = GoldPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
            for (vp in VrViewpoint.entries) {
                ChipBtn(
                    text = vp.label,
                    selected = state.viewpoint == vp,
                    modifier = Modifier.weight(1f),
                ) { CrimsonApp.selectViewpoint(vp) }
            }
        }

        // ---- Row 3: 8 Iconic 90-Second Film Chapters ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LacquerCard)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text("章节", color = GoldPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
            for (ch in StoryChapter.entries) {
                ChipBtn(
                    text = ch.label,
                    selected = state.chapter == ch,
                    fontSizeSp = 12,
                    modifier = Modifier.weight(1f),
                ) { CrimsonApp.jumpChapter(ch) }
            }
        }

        // ---- Row 4: Speed, Controller Status LEDs, Comfort Turn Mode, Haptics Toggle & Live FPS ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.trialActive) Text("双龍御珠 · 1.0x", color = GoldSoft, fontSize = 13.sp)
                else Text("倍速", color = GoldSoft, fontSize = 12.sp)
                if (!state.trialActive) for ((spd, lbl) in listOf(0.25f to "0.25x", 0.5f to "0.5x", 1.0f to "1.0x")) {
                    ChipBtn(
                        text = lbl,
                        selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.05f,
                        fontSizeSp = 12,
                        heightDp = 34,
                        horizontalPaddingDp = 8,
                    ) { CrimsonApp.setSpeed(spd) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ControllerStatusPill(
                    leftConnected = state.leftControllerConnected,
                    rightConnected = state.rightControllerConnected,
                    pearlActive = state.pearlActive,
                )
                ChipBtn(
                    text = "转向:${state.turnMode.label}",
                    selected = true,
                    fontSizeSp = 12,
                    heightDp = 34,
                    horizontalPaddingDp = 8,
                ) { CrimsonApp.toggleTurnMode() }
                ChipBtn(
                    text = if (state.hapticsEnabled) "震动:开" else "震动:关",
                    selected = state.hapticsEnabled,
                    fontSizeSp = 12,
                    heightDp = 34,
                    horizontalPaddingDp = 8,
                ) { CrimsonApp.toggleHaptics() }
                FpsBadge(state)
            }
        }

        // ---- Row 5: Concise Dual-Controller Key Guide Strip ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(LacquerStrip)
                .border(1.dp, Color(0x38C8943E), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (state.trialActive) {
                Text("握右握把托珠 · 右扳机蓄至四成 · 金环亮时松右扣左 · 每次合璧 71–100 分 · 三拍合璧两次", color = GoldSoft, fontSize = 12.sp)
            } else {
                ActionBtn("双龍御珠", active = true) { CrimsonApp.startTrial() }
                Text(
                    text = "左摇杆御风 · 握把疾行 · 扳机引雷 · X 章 · Y 板",
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                Text(
                    text = "右转向升降 · 握把托珠 · 扳机龙吟 · A 停 · B 位 · 按杆居中",
                    color = GoldSoft,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Isolated high-frequency readout preventing 8Hz filmTime ticks from recomposing the whole panel tree. */
@Composable
private fun ClockReadout(state: CrimsonUiState, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = "${CrimsonApp.formatClock(state.filmTime)} / 01:30 · ${state.chapter.label}",
            color = TextIvory,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (state.trialActive) state.trialText else if (state.toast.isNotEmpty()) state.toast else state.chapter.subtitle,
            color = GoldSoft,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FpsBadge(state: CrimsonUiState) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(LacquerCard)
            .border(1.dp, Color(0x44C8943E), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Text(
            text = "${state.fps.toInt()} 更新/秒",
            color = GoldSoft,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun ControllerStatusPill(
    leftConnected: Boolean,
    rightConnected: Boolean,
    pearlActive: Boolean,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(LacquerCard)
            .border(1.dp, Color(0x44C8943E), RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        StatusDot("L", if (leftConnected) JadeOnline else OfflineDot)
        StatusDot(
            if (pearlActive) "R·珠" else "R",
            when {
                pearlActive -> PearlGlow
                rightConnected -> JadeOnline
                else -> OfflineDot
            },
        )
    }
}

@Composable
private fun StatusDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(text = label, color = TextIvory, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun MiniRestorePill() {
    val lengthConverter = LocalPhysicalLengthConverter.current
    BackHandler(enabled = true) { }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                val wM = with(lengthConverter) { dpToLength(size.width.toDp(), LengthUnit.Meters) }
                val hM = with(lengthConverter) { dpToLength(size.height.toDp(), LengthUnit.Meters) }
                CrimsonApp.updatePanelPhysicalSize(isControlPanel = false, widthMeters = wM, heightMeters = hM)
            }
            .trackUiPanelHover(isControlPanel = false),
        contentAlignment = Alignment.Center,
    ) {
        Button(
            onClick = { CrimsonApp.setPanelVisible(true) },
            colors = ButtonDefaults.buttonColors(containerColor = LacquerBg, contentColor = GoldPrimary),
            shape = RoundedCornerShape(32.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            modifier = Modifier.border(1.dp, GoldBorder, RoundedCornerShape(32.dp)),
        ) {
            Text(if (CrimsonApp.ui.trialActive) CrimsonApp.ui.trialText.substringBefore(" · 最佳") else "展开控制 · Y", color = GoldPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun ActionBtn(
    text: String,
    active: Boolean,
    accentFrost: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        active -> VermilionActive
        accentFrost -> FrostAccent
        else -> InkButton
    }
    val borderColor = when {
        active -> GoldPrimary
        accentFrost -> FrostBorder.copy(alpha = 0.72f)
        else -> GoldBorder.copy(alpha = 0.45f)
    }
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = TextIvory,
        ),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
        modifier = Modifier
            .height(38.dp)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp)),
    ) {
        Text(text, color = TextIvory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ChipBtn(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    fontSizeSp: Int = 13,
    heightDp: Int = 36,
    horizontalPaddingDp: Int = 4,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) VermilionGlow else InkButton,
            contentColor = if (selected) GoldPrimary else TextIvory,
        ),
        shape = RoundedCornerShape(9.dp),
        contentPadding = PaddingValues(horizontal = horizontalPaddingDp.dp, vertical = 4.dp),
        modifier = modifier
            .height(heightDp.dp)
            .border(
                1.dp,
                if (selected) GoldPrimary else Color(0x44C8943E),
                RoundedCornerShape(9.dp),
            ),
    ) {
        Text(
            text = text,
            color = if (selected) GoldPrimary else TextIvory,
            fontSize = fontSizeSp.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
