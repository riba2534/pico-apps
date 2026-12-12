package com.riba2534.abyssalgarden.content

import com.riba2534.abyssalgarden.DEBUG_DIAGNOSTICS
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalSpatialContainerRecenterManager
import com.pico.spatial.ui.platform.SpatialContainerRecenterListener
import com.riba2534.abyssalgarden.AbyssalController
import com.riba2534.abyssalgarden.AbyssalSystem
import com.riba2534.abyssalgarden.audio.AbyssalAudioEngine
import com.riba2534.abyssalgarden.garden.ControllerSide
import com.riba2534.abyssalgarden.garden.DetailTier
import com.riba2534.abyssalgarden.render.SceneBuilder

private const val DEBUG_ACTION = "com.riba2534.abyssalgarden.DEBUG_CMD"
private const val INPUT_TAG = "AbyssalInput"

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val haptic = LocalHandControllerHaptic.current
    val recenterManager = LocalSpatialContainerRecenterManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Intercept Left Y / Right B so Android Back never exits the immersive Stage,
    // and route through deduplicated Back fallback in case firmware consumes raw Y/B bits.
    BackHandler(enabled = true) {
        AbyssalController.onSystemBack()
    }

    SideEffect {
        AbyssalController.haptic = { type, hand -> haptic.feedback(type, hand) }
    }

    // Listen to PICO Spatial SDK 6.3.4 system Home long-press recenter events
    DisposableEffect(recenterManager) {
        val recenterListener = object : SpatialContainerRecenterListener {
            override fun onRecenter() {
                AbyssalController.onSystemRecenter()
            }
        }
        recenterManager.register(recenterListener)
        onDispose {
            recenterManager.unregister(recenterListener)
        }
    }

    DisposableEffect(Unit) {
        val appCtx = context.applicationContext
        val controllers = ControllerTrackingProvider()
        val actionListener = ControllerTrackingProvider.ControllerActionListener { action ->
            AbyssalController.onRawControllerAction(action)
        }
        controllers.addControllerActionListener(actionListener)
        val ctrlStart = controllers.start()
        if (DEBUG_DIAGNOSTICS) Log.i(
            INPUT_TAG,
            "ControllerTrackingProvider.start() -> $ctrlStart state=${controllers.state} support=${controllers.supportState}",
        )

        val hmd = HMDTrackingProvider()
        val hmdListener = DataProvider.DataListener<HMDTrackingData> { data ->
            AbyssalController.onHmdData(data)
        }
        hmd.addListener(hmdListener)
        val hmdStart = hmd.start()
        if (DEBUG_DIAGNOSTICS) Log.i(
            INPUT_TAG,
            "HMDTrackingProvider.start() -> $hmdStart state=${hmd.state} support=${hmd.supportState}",
        )

        val audio = AbyssalAudioEngine()
        audio.start()

        AbyssalController.controllers = controllers
        AbyssalController.hmd = hmd
        AbyssalController.audio = audio
        registerSystem<AbyssalSystem>()

        // Debug-only broadcast hook so automated device verification can also test interactive flows
        val isDebuggable = DEBUG_DIAGNOSTICS && (appCtx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val receiver: BroadcastReceiver? = if (DEBUG_DIAGNOSTICS && isDebuggable) {
            object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val cmd = intent?.getStringExtra("cmd") ?: return
                    if (DEBUG_DIAGNOSTICS) Log.i("AbyssalGarden", "DebugCmd received: $cmd")
                    when (cmd) {
                        "probe" -> AbyssalController.debugScene(intent.getStringExtra("name").orEmpty())
                        "song" -> AbyssalController.startSong(intent.getBooleanExtra("single", false))
                        "glide" -> AbyssalController.toggleGlide()
                        "free" -> AbyssalController.leaveSong()
                        "slow" -> AbyssalController.toggleSlow()
                        "directed" -> AbyssalController.toggleDirected()
                        "dual" -> {
                            AbyssalController.triggerSonar(ControllerSide.LEFT)
                            AbyssalController.triggerSonar(ControllerSide.RIGHT)
                        }
                        "dive" -> AbyssalController.diveIn()
                        "menu" -> AbyssalController.openMenu()
                        "vp" -> AbyssalController.selectViewpoint(intent.getIntExtra("vp", 1))
                        "closeup" -> AbyssalController.jumpToCreatureCloseUp()
                        "hud" -> AbyssalController.setHudHidden(!intent.getBooleanExtra("show", true))
                        "tour" -> AbyssalController.toggleTour()
                        "mute" -> AbyssalController.toggleMute()
                        "stats" -> AbyssalController.toggleStats()
                        "keys" -> AbyssalController.toggleKeyGuide()
                        "turn_mode" -> AbyssalController.cycleTurnMode()
                        "steer_mode" -> AbyssalController.cycleSteerMode()
                        "torch" -> AbyssalController.cycleTorchMode()
                        "recenter" -> AbyssalController.recenter()
                        "sonar" -> {
                            val sideStr = intent.getStringExtra("side")?.uppercase()
                            val side = if (sideStr == "LEFT") ControllerSide.LEFT else ControllerSide.RIGHT
                            AbyssalController.triggerSonar(side)
                        }
                        "tier" -> {
                            val t = intent.getStringExtra("tier")?.uppercase()
                            DetailTier.entries.firstOrNull { it.name == t }?.let {
                                AbyssalController.setDetailTier(it)
                            }
                        }
                    }
                }
            }.also { r ->
                val filter = IntentFilter(DEBUG_ACTION)
                appCtx.registerReceiver(r, filter, "android.permission.DUMP", null, Context.RECEIVER_EXPORTED)
            }
        } else {
            null
        }

        onDispose {
            receiver?.let { runCatching { appCtx.unregisterReceiver(it) } }
            unregisterSystem<AbyssalSystem>()
            controllers.removeControllerActionListener(actionListener)
            controllers.stop()
            hmd.removeListener(hmdListener)
            hmd.stop()
            AbyssalController.audio = null
            audio.release()
            AbyssalController.onDisposeScene()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    AbyssalController.onPauseLifecycle()
                    AbyssalController.audio?.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    // Ensure tracking providers recover if system stopped them while backgrounded
                    AbyssalController.controllers?.let { c ->
                        if (c.state == DataProvider.State.STOPPED || c.state == DataProvider.State.CREATED) {
                            val res = c.start()
                            if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Resumed ControllerTrackingProvider.start() -> $res")
                        }
                    }
                    AbyssalController.hmd?.let { h ->
                        if (h.state == DataProvider.State.STOPPED || h.state == DataProvider.State.CREATED) {
                            val res = h.start()
                            if (DEBUG_DIAGNOSTICS) Log.i(INPUT_TAG, "Resumed HMDTrackingProvider.start() -> $res")
                        }
                    }
                    AbyssalController.audio?.resume()
                    AbyssalController.onResumeLifecycle()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("menu", IntSize(1340, 980)) { MenuPanel(AbyssalController.ui) }
            AttachmentPanel("hud", IntSize(1380, 330)) { HudDockPanel(AbyssalController.ui) }
        },
        initial = { content, attachments ->
            val skyRoot = Entity().apply { setName("skyRoot") }
            // Keep the expensive reef off-screen until the real eye and the
            // initial near/far selection are known. Loading UI remains live.
            val worldRoot = Entity().apply {
                setName("worldRoot")
                enabled = false
            }
            val rigRoot = Entity().apply { setName("rigRoot") }
            content.addEntity(skyRoot)
            content.addEntity(worldRoot)
            content.addEntity(rigRoot)
            // Mount UI panels after 3D roots; keep hud disabled initially to prevent first-frame flash
            attachments.entity("menu")?.let {
                content.addEntity(it)
                AbyssalController.menuPanel = it
            }
            attachments.entity("hud")?.let {
                it.enabled = false
                content.addEntity(it)
                AbyssalController.hudPanel = it
            }
            val handle = SceneBuilder.build(
                context = context.applicationContext,
                skyRoot = skyRoot,
                worldRoot = worldRoot,
                rigRoot = rigRoot,
                onProgress = AbyssalController::onLoadProgress,
            )
            AbyssalController.onSceneReady(handle)
        },
    )
}
