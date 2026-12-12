package com.riba2534.abyssalgarden.content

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.riba2534.abyssalgarden.AbyssalController
import com.riba2534.abyssalgarden.AbyssalUiState
import com.riba2534.abyssalgarden.garden.AppMode
import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.garden.TorchMode
import com.riba2534.abyssalgarden.garden.WhaleSong.Stage

private val OceanGlassBg = Color(0xCC041521)
private val OceanPanelEdge = Color(0x885CEEFF)
private val BioCyan = Color(0xFF66F3FF)
private val BioAqua = Color(0xFF28C6DA)
private val BioViolet = Color(0xFFC58CFF)
private val BioMint = Color(0xFF5CFFA8)
private val OfflineMuted = Color(0xFF5A7686)
private val OceanText = Color(0xFFEAF9FF)
private val OceanSubText = Color(0xFFAADEEB)
private val OceanChipBg = Color(0xC20B2B3E)
private val OceanActiveBg = Color(0xFF0E768E)
private val KeyBadgeBg = Color(0xFF0D3A50)
private val KeyBadgeBorder = Color(0x8066F3FF)
private val CompactPad = PaddingValues(horizontal = 11.dp, vertical = 5.dp)

private val VIEWPOINT_MENU_NAMES = listOf(
    "1 鲸尾圣殿",
    "2 沉船峡谷",
    "3 阳光穹顶",
    "4 珊瑚秘谷",
    "5 浮石森林",
    "6 紫光幽谷",
)

private val VIEWPOINT_DOCK_LABELS = listOf(
    "1 鲸尾",
    "2 沉船",
    "3 穹顶",
    "4 珊瑚",
    "5 浮石",
    "6 紫光",
)

@Composable
fun MenuPanel(ui: AbyssalUiState) {
    // Secondary BackHandler inside AttachmentPanel composition so focused panel clicks never leak Back
    BackHandler(enabled = true) { AbyssalController.onSystemBack() }

    if (ui.mode == AppMode.DIVING) {
        Box(Modifier.fillMaxSize())
        return
    }

    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xDC051B2A), OceanGlassBg, Color(0xE4030F1A)),
                ),
            )
            .border(1.5.dp, OceanPanelEdge, shape)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header + Live Dual-Controller Status Indicators
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "ABYSSAL GARDEN",
                    color = BioCyan,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "深海生物发光沉浸世界 · PICO Space Pro 全景 3D",
                        color = OceanSubText,
                        fontSize = 13.sp,
                    )
                    ControllerStatusPill("左手柄", ui.leftConnected)
                    ControllerStatusPill("右手柄", ui.rightConnected)
                    if (ui.showStats && ui.mode != AppMode.LOADING) {
                        Text(
                            text = "${"%.0f".format(ui.stats.fps)} FPS · ${"%.1f".format(ui.stats.frameMs)}ms · ${ui.stats.loadTimeMs}ms 载入",
                            color = BioMint,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (ui.mode == AppMode.LOADING) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = ui.loadingText,
                        color = OceanText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFF0A2433)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ui.loadingProgress.coerceIn(0.05f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(BioAqua, BioCyan, BioViolet)),
                                ),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${(ui.loadingProgress * 100).toInt()}%",
                        color = BioCyan,
                        fontSize = 13.sp,
                    )
                }
            } else {
                // Primary CTA Row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { AbyssalController.diveIn() },
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1093AD),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            text = if (ui.hasDivedBefore) "继续潜游 Resume" else "Dive in  潜入深海",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Button(
                        onClick = { AbyssalController.toggleTour() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.tourActive) BioViolet else OceanChipBg,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(if (ui.tourActive) "停止巡游" else "Auto Tour 巡游", fontSize = 13.sp)
                    }
                    Button(
                        onClick = { AbyssalController.jumpToCreatureCloseUp() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.closeUpActive) OceanActiveBg else OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) {
                        Text("生物特写", fontSize = 13.sp)
                    }
                }

                // 6 Curated Viewpoints (2 clean rows of 3)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "精选深海视角  Viewpoints 1–6",
                        color = OceanSubText,
                        fontSize = 12.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (idx in 0..2) {
                            ViewpointMenuButton(ui, idx)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (idx in 3..5) {
                            ViewpointMenuButton(ui, idx)
                        }
                    }
                }

                // Comfort, Controls, Quality & Audio Settings Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { AbyssalController.cycleTurnMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanActiveBg,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(ui.turnMode.shortLabelZh, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { AbyssalController.cycleSteerMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) {
                        Text(ui.steerMode.shortLabelZh, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { AbyssalController.cycleTorchMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.torchMode == TorchMode.OFF) Color(0xFF283A47) else OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) {
                        Text(ui.torchMode.shortLabelZh, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(4.dp))
                    DetailTier.entries.forEach { tier ->
                        val active = ui.detailTier == tier
                        Button(
                            onClick = { AbyssalController.setDetailTier(tier) },
                            contentPadding = CompactPad,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (active) OceanActiveBg else OceanChipBg,
                                contentColor = if (active) Color.White else OceanSubText,
                            ),
                        ) {
                            Text(tier.label, fontSize = 12.sp)
                        }
                    }
                    Button(
                        onClick = { AbyssalController.toggleMute() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.muted) Color(0xFF4A2535) else OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) {
                        Text(if (ui.muted) "静音" else "音效开", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { AbyssalController.toggleStats() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.showStats) OceanActiveBg else OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) {
                        Text(if (ui.showStats) "统计开" else "统计", fontSize = 12.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiveButton(if (ui.songStage == Stage.FREE) "鲸歌寻舱" else "重新寻舱", true) {
                        AbyssalController.startSong(false)
                    }
                    DiveButton("单手寻舱") { AbyssalController.startSong(true) }
                    DiveButton(if (ui.slowSwim) "慢游中" else "慢游", ui.slowSwim) { AbyssalController.toggleSlow() }
                    DiveButton(if (ui.directed) "巡游随航转向" else "巡游自由看", ui.directed) {
                        AbyssalController.toggleDirected()
                    }
                    if (ui.songStage != Stage.FREE) DiveButton("结束寻舱") { AbyssalController.leaveSong() }
                }
            }

            // High-Contrast Dual-Controller Keymap Guide Card
            ControllerGuideCard()
        }
    }
}

@Composable
private fun DiveButton(label: String, active: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = CompactPad,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) OceanActiveBg else OceanChipBg,
            contentColor = if (active) Color.White else BioCyan,
        ),
    ) { Text(label, fontSize = 12.sp) }
}

@Composable
private fun ViewpointMenuButton(ui: AbyssalUiState, idx: Int) {
    val vp = ui.viewpoints.getOrNull(idx) ?: return
    val selected = !ui.closeUpActive && ui.currentVpIndex == idx
    Button(
        onClick = { AbyssalController.selectViewpoint(vp.id) },
        contentPadding = CompactPad,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) OceanActiveBg else OceanChipBg,
            contentColor = if (selected) Color.White else OceanText,
        ),
    ) {
        Text(
            text = VIEWPOINT_MENU_NAMES.getOrElse(idx) { "${vp.id} ${vp.titleZh}" },
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ControllerGuideCard() {
    val cardShape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color(0x94061E2E))
            .border(1.dp, Color(0x555CEEFF), cardShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "左手柄 · 潜游与探索",
                    color = BioCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                KeyMapRow("左摇杆", "3D 自由游动（视线 / 左手指向）")
                KeyMapRow("左扳机", "轻扣青蓝声呐 · 长按增强微光")
                KeyMapRow("左握把", "水流推进加速冲刺（22 m/s）")
                KeyMapRow("X / Y 键", "X 切视角（长按巡游）· Y 主菜单（长按静音）")
                KeyMapRow("按左摇杆", "重置居中 · 长按切视线/左手导向")
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "右手柄 · 转向与生物共振",
                    color = BioMint,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                KeyMapRow("右摇杆", "左右舒适转向（30°/平滑）· 上下轻柔潜浮")
                KeyMapRow("右扳机", "轻扣深海声呐 · 长按聚焦 22m 探灯")
                KeyMapRow("右握把", "水流推进加速冲刺（伴随气泡震动）")
                KeyMapRow("A / B 键", "A 进入深海 / 发声呐 · B 显隐控制栏")
                KeyMapRow("按右摇杆", "重置居中 · 长按打开/关闭主菜单")
            }
        }
    }
}

@Composable
private fun KeyMapRow(keyLabel: String, desc: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(KeyBadgeBg)
                .border(0.8.dp, KeyBadgeBorder, RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = keyLabel,
                color = BioCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = desc,
            color = OceanText,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun ControllerStatusPill(label: String, connected: Boolean) {
    val dotColor = if (connected) BioMint else OfflineMuted
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x88082334))
            .border(0.8.dp, if (connected) Color(0x665CFFA8) else Color(0x445A7686), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            color = if (connected) OceanText else OfflineMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ToastBanner(text: String) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Color(0xCC0A384D))
            .border(1.dp, Color(0xAA66F3FF), shape)
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = OceanText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun HudDockPanel(ui: AbyssalUiState) {
    BackHandler(enabled = true) { AbyssalController.onSystemBack() }

    if (ui.mode != AppMode.DIVING || ui.hudHidden) {
        Box(Modifier.fillMaxSize())
        return
    }

    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Color(0xC8041521))
            .border(1.dp, OceanPanelEdge, shape)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Optional live Toast status banner (renders interactive feedback without blocking center view)
            val message = ui.songHint.ifEmpty { ui.toast }
            if (message.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    ToastBanner(message)
                }
            }

            // Middle telemetry + quick interaction switches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val title = if (ui.songStage != Stage.FREE) {
                        "鲸歌寻舱"
                    } else if (ui.closeUpActive) {
                        "生物特写"
                    } else {
                        "VP${ui.currentViewpoint.id} ${ui.currentViewpoint.titleZh}"
                    }
                    Text(
                        text = title,
                        color = if (ui.inVioletZone) BioViolet else BioCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${"%.1f".format(ui.depthMeters)}m",
                        color = OceanSubText,
                        fontSize = 12.sp,
                    )
                    if (ui.boostActive || ui.speedMps > 2.5f) {
                        Text(
                            text = "${"%.1f".format(ui.speedMps)}m/s",
                            color = if (ui.boostActive) BioMint else OceanSubText,
                            fontSize = 12.sp,
                            fontWeight = if (ui.boostActive) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                    ControllerStatusPill("L", ui.leftConnected)
                    ControllerStatusPill("R", ui.rightConnected)
                    Text(
                        text = if (ui.sonarReady) "◎声呐" else "○充能",
                        color = if (ui.sonarReady) BioCyan else OfflineMuted,
                        fontSize = 11.sp,
                    )
                    if (ui.showStats) {
                        Text(
                            text = "${"%.0f".format(ui.stats.fps)}FPS",
                            color = BioMint,
                            fontSize = 11.sp,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Button(
                        onClick = { AbyssalController.cycleTurnMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) { Text(ui.turnMode.shortLabelZh, fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.cycleSteerMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) { Text(ui.steerMode.shortLabelZh, fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.cycleTorchMode() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.torchMode == TorchMode.OFF) Color(0xFF283A47) else OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) { Text(ui.torchMode.shortLabelZh, fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.toggleTour() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.tourActive) BioViolet else OceanChipBg,
                            contentColor = Color.White,
                        ),
                    ) { Text(if (ui.tourActive) "巡游中" else "巡游", fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.toggleMute() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.muted) Color(0xFF4A2535) else OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) { Text(if (ui.muted) "静音" else "音效", fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.toggleKeyGuide() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.showKeyGuide) OceanActiveBg else OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) { Text(if (ui.showKeyGuide) "收起键位" else "键位", fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.setHudHidden(true) },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) { Text("Hide HUD", fontSize = 11.sp) }

                    Button(
                        onClick = { AbyssalController.openMenu() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OceanChipBg,
                            contentColor = OceanText,
                        ),
                    ) { Text("菜单", fontSize = 11.sp) }
                }
            }

            // Bottom row: toggles cleanly between Viewpoints 1-6+CloseUp and compact Keymap Cheat Sheet
            if (!ui.showKeyGuide && ui.songStage != Stage.FREE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (ui.songStage) {
                        Stage.SECOND, Stage.GUIDE -> {
                            DiveButton(if (ui.gliding) "手动接管" else "自动跟游", true) { AbyssalController.toggleGlide() }
                            Text("摇杆游动可随时接管", color = OceanText, fontSize = 12.sp)
                        }
                        Stage.BLOOM -> {
                            if (ui.gliding || ui.canExitHold) {
                                DiveButton(if (ui.gliding) "手动接管" else "跟游出舱", true) { AbyssalController.toggleGlide() }
                            } else {
                                DiveButton("回鲸尾看鱼群", true) { AbyssalController.selectViewpoint(1) }
                            }
                            DiveButton("再玩一轮") { AbyssalController.startSong(false) }
                        }
                        Stage.LISTEN, Stage.REPLY -> Text("听三声后按节奏回奏", color = OceanText, fontSize = 12.sp)
                        else -> Text("在两处探测沉船回声", color = OceanText, fontSize = 12.sp)
                    }
                    DiveButton("单手重玩") { AbyssalController.startSong(true) }
                    DiveButton("自由探索") { AbyssalController.leaveSong() }
                }
            } else if (ui.showKeyGuide) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x88061E2E))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "左摇杆:3D游动 · 右摇杆:左右转向/上下潜浮 · 双扳机/A:深海声呐(长按扳机聚焦探灯) · 双握把:22m/s冲刺\n" +
                            "X:切视角(长按巡游) · B:显隐面板 · Y:主菜单(长按静音) · 按摇杆:居中(长按左摇杆切导向 / 右摇杆开菜单)",
                        color = OceanText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ui.viewpoints.forEachIndexed { idx, vp ->
                        val active = !ui.closeUpActive && ui.currentVpIndex == idx
                        Button(
                            onClick = { AbyssalController.selectViewpoint(vp.id) },
                            contentPadding = CompactPad,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (active) OceanActiveBg else OceanChipBg,
                                contentColor = if (active) Color.White else OceanText,
                            ),
                        ) {
                            Text(
                                text = VIEWPOINT_DOCK_LABELS.getOrElse(idx) { "${vp.id}" },
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                    Button(
                        onClick = { AbyssalController.jumpToCreatureCloseUp() },
                        contentPadding = CompactPad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (ui.closeUpActive) OceanActiveBg else OceanChipBg,
                            contentColor = BioCyan,
                        ),
                    ) {
                        Text("特写", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
