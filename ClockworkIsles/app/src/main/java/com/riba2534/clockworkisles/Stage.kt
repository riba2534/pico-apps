package com.riba2534.clockworkisles

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.core.content.edit
import java.lang.ref.WeakReference
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.SpatialContainerStateEvent
import com.pico.spatial.core.container.SpatialContainerStateObserver
import com.pico.spatial.core.container.SpatialContainerStateOwner
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.*
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.launch as startJob

class Workshop : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::clockwork)
    }
}
class LaunchActivity : SpatialLaunchActivity() {
    private val back = OnBackInvokedCallback { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}

fun clockwork(scope: SpatialAppScope) = with(scope) {
    DefaultStage { PicoTheme { Bench() } }
}

private val defaultView = V(0f,-.338f,-.585f)

class Session(private val context: Context) {
    val input = Input()
    val hooks = StageHooks()
    val commands = ConcurrentLinkedQueue<(Assembly)->Unit>()
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("workbench",Context.MODE_PRIVATE)
    private val sounds = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val notes = IntArray(6)
    private var game: Assembly? = null
    private var root: Entity? = null
    private var panel: Entity? = null
    private var scene: Diorama? = null
    private var world: Pose? = null
    private var anchored = false
    private var shown = false
    var haptic: ((HandControllerHapticType,HandController)->Unit)? = null
    internal val hud = FolioState()
    internal val ink = InkState()
    private val letters = if (PREPARE_INK) InkRenderer(ink) else null
    var progress by mutableIntStateOf(0)
    @Volatile var focused = true
    @Volatile var resumed = true
    @Volatile var recenter = true
    @Volatile private var stopped = false
    @Volatile private var disposed = false
    var view = defaultView
        set(value) {
            field = value
            recenter = true
        }

    fun initialize(base: Entity,overlay: Entity) {
        root = base
        panel = overlay
        base.enabled = false
        recenter = true
        val display = Diorama(base)
        scene = display
        scope.startJob {
            try {
                for (i in notes.indices) context.assets.openFd("note$i.wav").use { notes[i] = sounds.load(it,1) }
                val layouts = display.bake(context) { progress=it }
                letters?.prepare(base,layouts)
                val book = Ledger.restore(layouts,prefs.getString("a",null),prefs.getString("b",null))
                game = Assembly(book,{ state ->
                    prefs.edit { putString(if (book.generation%2L==0L) "a" else "b",state) }
                },::cue)
                progress = 100
                hooks.ready(layouts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progress = -1
                hooks.loadFailed(e)
            }
        }
    }

    private fun cue(id: Int, side: Int) {
        sounds.play(notes[id],.58f,.58f,1,0,1f)
        if (side in 0..1) handler.post {
            if (disposed || !resumed || !focused) return@post
            val type = when (id) {
                4 -> HandControllerHapticType(32,100,19)
                2 -> HandControllerHapticType(52,66,83)
                3 -> HandControllerHapticType(84,168,120)
                else -> HandControllerHapticType(61,130,35)
            }
            runCatching { haptic?.invoke(type, if (side==0) HandController.Left else HandController.Right) }
        }
    }

    fun focusChange() {
        if (!resumed || !focused) {
            stopped = true
            sounds.autoPause()
            input.reset()
        }
    }

    fun tick(sdkDelta: Float) {
        if (disposed) return
        val now = java.lang.System.nanoTime()
        val raw = hooks.elapsed(now,sdkDelta)
        val head = input.head
        if (world==null || recenter || !anchored && head!=null) {
            val pose = if (head==null) anchor(Pose(UP*1.42f),view) else hooks.initialAnchor(head,view)
            world = pose
            root?.transform()?.apply {
                setPosition(pose.p.native())
                setQuaternion(pose.q.native())
            }
            panel?.transform()?.apply {
                setPosition(pose.at(panelPose.p).native())
                setQuaternion((pose.q*panelPose.q).native())
                setScaleVector(V(.89f,.89f,.89f).native())
            }
            recenter = false
            anchored = head!=null
        }
        val regular = game ?: return
        if (!resumed || !focused) return
        if (stopped) {
            commands.clear()
            regular.pause(true)
            hooks.reset(this)
            input.reset()
            stopped = false
        }
        var active = hooks.active(regular)
        while (true) {
            val cmd = commands.poll() ?: break
            cmd(active)
            active = hooks.active(regular)
        }
        if (active.recalibrate) {
            view = defaultView
            active.recalibrate = false
        }
        val l = input.hand(0,now,world!!,panelPose)
        val r = input.hand(1,now,world!!,panelPose)
        val generated = hooks.step(active,raw,now,sdkDelta)
        if (!generated) active.tick(raw,l,r)
        scene?.sync(active,if (generated) null else l,if (generated) hooks.pointer() else r)
        if (!shown) {
            root?.enabled = true
            shown = true
        }
        if (hud.sync(active,active!==regular) && (active.book.muted || active.paused)) sounds.autoPause()
        val updated = letters?.sync(hud) ?: false
        hooks.afterFrame(this,active,now,updated)
    }

    fun dispose() {
        disposed = true
        scope.cancel()
        sounds.release()
        haptic = null
        scene?.release()
        letters?.release()
        game = null
        commands.clear()
    }
}

class BenchSystem : System() {
    override fun update(context: SceneUpdateContext) { session?.get()?.tick(context.deltaTime) }
    companion object { @Volatile var session: WeakReference<Session>? = null }
}

@Composable
private fun Bench() {
    val context = LocalContext.current.applicationContext
    val session = remember { Session(context) }
    val owner = LocalLifecycleOwner.current
    val focus = LocalSpatialContainerStateOwner.current
    val recenter = LocalSpatialContainerRecenterManager.current
    val feedback = LocalHandControllerHaptic.current
    SideEffect { session.haptic = { cue,hand -> feedback.feedback(cue,hand) } }
    BackHandler { }
    DisposableEffect(session) {
        val controllers = ControllerTrackingProvider()
        val headset = HMDTrackingProvider()
        val buttonListener = ControllerTrackingProvider.ControllerActionListener { session.input.update(it) }
        val poseListener = DataProvider.DataListener<ControllerTrackingData> { session.input.update(it) }
        val headListener = DataProvider.DataListener<HMDTrackingData> { session.input.track(it) }
        controllers.addControllerActionListener(buttonListener)
        controllers.addListener(poseListener)
        headset.addListener(headListener)
        val controllerResult = controllers.start()
        val headsetResult = headset.start()
        session.hooks.trackingStarted(controllerResult,headsetResult)
        BenchSystem.session = WeakReference(session)
        registerSystem<BenchSystem>()
        onDispose {
            if (BenchSystem.session?.get()===session) BenchSystem.session = null
            unregisterSystem<BenchSystem>()
            controllers.removeControllerActionListener(buttonListener)
            controllers.removeListener(poseListener)
            headset.removeListener(headListener)
            controllers.stop()
            headset.stop()
            session.dispose()
        }
    }
    DisposableEffect(owner,focus,recenter) {
        val observer = LifecycleEventObserver { _,event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> session.resumed=false
                Lifecycle.Event.ON_RESUME -> session.resumed=true
                else -> Unit
            }
            session.focusChange()
        }
        val listener = object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner,event: SpatialContainerStateEvent) {
                when (event) {
                    SpatialContainerStateEvent.ON_UNFOCUSED -> session.focused=false
                    SpatialContainerStateEvent.ON_FOCUSED -> session.focused=true
                    else -> Unit
                }
                session.focusChange()
            }
        }
        val center = object : SpatialContainerRecenterListener {
            override fun onRecenter() {
                session.commands.offer { it.center() }
                session.recenter = true
            }
        }
        owner.lifecycle.addObserver(observer)
        focus.stateObservable.addObserver(listener)
        recenter.register(center)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            focus.stateObservable.removeObserver(listener)
            recenter.unregister(center)
        }
    }
    SpatialView(modifier=Modifier.fillMaxSize(), attachments={
        AttachmentPanel("folio",IntSize(990,360)) { Folio(session) }
    }, initial={ content, attachments ->
        val base = Entity().apply { setName("ClockworkWorkshop") }
        val panel = checkNotNull(attachments.entity("folio"))
        content.addEntity(base)
        content.addEntity(panel)
        session.initialize(base,panel)
    })
}
