package com.riba2534.iphoneduo.content

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.riba2534.iphoneduo.model.Display
import com.riba2534.iphoneduo.model.Finish
import com.riba2534.iphoneduo.model.Viewpoint
import com.riba2534.iphoneduo.render.DuoScene
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptic = LocalHandControllerHaptic.current
    val exhibit = remember(context, haptic) {
        ExhibitController(context.applicationContext) { hand -> haptic.feedback(HandControllerHapticType.Step, hand) }
    }
    BackHandler(enabled = true) { }
    DisposableEffect(exhibit) {
        ExhibitSystem.exhibit = exhibit
        exhibit.start()
        registerSystem<ExhibitSystem>()
        onDispose {
            unregisterSystem<ExhibitSystem>()
            ExhibitSystem.exhibit = null
            exhibit.close()
        }
    }
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("controls", IntSize(1450, 725)) {
                Controls(exhibit, enableGaze = {
                    if (activity != null) {
                        if (ActivityCompat.checkSelfPermission(activity, EYE_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            ActivityCompat.requestPermissions(activity, arrayOf(EYE_PERMISSION), 73)
                        }
                        exhibit.waitForGazePermission()
                    }
                }, placeOnDesk = {
                    if (activity != null && ActivityCompat.checkSelfPermission(activity, DESK_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(activity, arrayOf(DESK_PERMISSION), 74)
                    }
                    exhibit.placeOnDesk()
                })
            }
        },
        initial = { content, attachments ->
            attachments.entity("controls")?.let { entity ->
                exhibit.setPanel(entity)
                content.addEntity(entity)
            }
            try {
                val scene = DuoScene.build(context.assets)
                content.addEntity(scene.root)
                content.addEntity(scene.studio)
                content.addEntity(scene.deskShadow)
                content.addEntity(DuoScene.lights())
                exhibit.attach(scene)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("DuoExhibit", "Could not initialize showcase", failure)
                exhibit.failed()
            }
        },
    )
}

@Composable
private fun Controls(exhibit: ExhibitController, enableGaze: () -> Unit, placeOnDesk: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if ((!exhibit.showPanel || exhibit.panelAutoCollapsed) && exhibit.ready) {
            Control("展开控制台") { exhibit.togglePanel() }
            return@Box
        }
        Column(
            Modifier.fillMaxWidth().background(Color(0xF51B2434), RoundedCornerShape(24.dp))
                .padding(horizontal = 28.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("iPhone Duo", style = PicoTheme.typography.headlineLarge, color = Color.White)
                    Text(
                        if (exhibit.ready) "${if (exhibit.mixed) "MR 透视" else "VR 影棚"} · ${exhibit.finish.label} · ${exhibit.fold.roundToInt()}° · ${"%.1f".format(exhibit.zoom)}× · ${exhibit.display.label}${exhibit.deskLabel.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()}"
                        else if (exhibit.loadError) "模型加载失败" else "正在加载实体模型",
                        style = PicoTheme.typography.titleMedium, color = Color(0xFFD0E0F7),
                    )
                }
                if (exhibit.ready) Control("收起控制台") { exhibit.togglePanel() }
            }
            if (exhibit.ready) {
                ControlRow {
                    Control("VR 影棚", !exhibit.mixed) { exhibit.chooseMixed(false) }
                    Control("MR 透视", exhibit.mixed) { exhibit.chooseMixed(true) }
                    Finish.entries.forEach { finish -> Control(finish.label, exhibit.finish == finish) { exhibit.chooseFinish(finish) } }
                    listOf(1f, 2f, 3f).forEach { value ->
                        Control("${value.toInt()}×", exhibit.zoom == value) { exhibit.zoom(value) }
                    }
                }
                ControlRow {
                    Control("合拢 0°", exhibit.fold == 0f) { exhibit.setFold(0f, autoFace = true, report = true) }
                    Control("悬停 110°", exhibit.fold == 110f) { exhibit.setFold(110f, autoFace = true, report = true) }
                    Control("展平 180°", exhibit.fold == 180f) { exhibit.setFold(180f, autoFace = true, report = true) }
                    Slider(value = exhibit.fold / 180f, onValueChange = { exhibit.setFold(it * 180f) }, modifier = Modifier.width(320.dp))
                }
                ControlRow {
                    for (view in listOf(Viewpoint.FRONT, Viewpoint.CAMERAS, Viewpoint.HINGE, Viewpoint.PORT, Viewpoint.RESET)) {
                        Control(view.label) { exhibit.setView(view) }
                    }
                }
                ControlRow {
                    for (view in listOf(Viewpoint.CAMERA_MACRO, Viewpoint.HINGE_MACRO, Viewpoint.GALLERY)) {
                        Control(view.label) { exhibit.setView(view) }
                    }
                    if (exhibit.mixed) Control("放到桌面", action = placeOnDesk)
                }
                ControlRow {
                    Display.entries.forEach { mode -> Control(mode.label, mode == exhibit.display) { exhibit.chooseDisplay(mode) } }
                    Control(if (exhibit.gazeEnabled) "注视捏合已启用" else "启用注视捏合", exhibit.gazeEnabled, enableGaze)
                    Text("捏合或按扳机抓取 · 双手拉伸缩放", color = Color(0xFFB7C7DE), style = PicoTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ControlRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Control(label: String, selected: Boolean = false, action: () -> Unit) {
    Button(onClick = action, size = ButtonDefaults.Small) {
        Text(label, color = if (selected) Color(0xFF9DE8FF) else Color.White, style = PicoTheme.typography.titleMedium)
    }
}
