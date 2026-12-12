package com.riba2534.tidepong

import android.app.Application
import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.*
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.*
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import java.lang.ref.WeakReference

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}

open class GameActivity : SpatialLaunchActivity() {
    private val back = OnBackInvokedCallback { /* B / Y 由帧系统消费，避免重复触发 */ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}

fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultStage { PicoTheme { BayStage() } }
}

class RallySystem : System() {
    override fun update(context: SceneUpdateContext) {
        current?.get()?.tick(context.deltaTime)
    }
    companion object { var current: WeakReference<Session>? = null }
}

@Composable
private fun BayStage() {
    val ctx = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val recenter = LocalSpatialContainerRecenterManager.current
    val container = LocalSpatialContainerStateOwner.current
    val haptics = LocalHandControllerHaptic.current
    val session = remember { Session(ctx) }
    BackHandler { }
    DisposableEffect(session) {
        val hands = ControllerTrackingProvider()
        val head = HMDTrackingProvider()
        val acts = ControllerTrackingProvider.ControllerActionListener(session::action)
        val poses = DataProvider.DataListener<ControllerTrackingData>(session::hands)
        val eyes = DataProvider.DataListener<HMDTrackingData>(session::head)
        hands.addControllerActionListener(acts)
        hands.addListener(poses)
        head.addListener(eyes)
        session.buzz = { level, left ->
            haptics.feedback(HandControllerHapticType(level,175,24),if (left) HandController.Left else HandController.Right)
        }
        hands.start()
        head.start()
        RallySystem.current = WeakReference(session)
        registerSystem<RallySystem>()
        onDispose {
            unregisterSystem<RallySystem>()
            if (RallySystem.current?.get()===session) RallySystem.current = null
            hands.removeControllerActionListener(acts)
            hands.removeListener(poses)
            head.removeListener(eyes)
            hands.stop()
            head.stop()
            session.close()
        }
    }
    DisposableEffect(owner,container,recenter) {
        val lifecycle = LifecycleEventObserver { _,e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> session.active(false)
                Lifecycle.Event.ON_RESUME -> session.active(true)
                else -> Unit
            }
        }
        val focus = object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner, event: SpatialContainerStateEvent) {
                when (event) {
                    SpatialContainerStateEvent.ON_FOCUSED -> session.focus(true)
                    SpatialContainerStateEvent.ON_UNFOCUSED -> session.focus(false)
                    else -> Unit
                }
            }
        }
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() = session.recenter()
        }
        owner.lifecycle.addObserver(lifecycle)
        container.stateObservable.addObserver(focus)
        recenter.register(listener)
        onDispose {
            recenter.unregister(listener)
            container.stateObservable.removeObserver(focus)
            owner.lifecycle.removeObserver(lifecycle)
        }
    }
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        attachments = {
            AttachmentPanel("board",IntSize(1060,730)) { Board(session) }
            AttachmentPanel("score",IntSize(1040,240)) { Strip(session) }
        },
        initial = { content, attachments ->
            val root = Entity().apply { setName("潮汐球馆"); enabled = false }
            content.addEntity(root)
            session.board = attachments.entity("board")?.also { content.addEntity(it) }
            session.strip = attachments.entity("score")?.also { it.enabled = false; content.addEntity(it) }
            session.load(root)
        },
    )
}
