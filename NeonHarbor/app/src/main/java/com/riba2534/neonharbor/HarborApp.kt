package com.riba2534.neonharbor

import android.app.Application
import android.content.res.AssetManager
import android.os.Bundle
import android.util.Log
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.SpatialContainerStateEvent
import com.pico.spatial.core.container.SpatialContainerStateObserver
import com.pico.spatial.core.container.SpatialContainerStateOwner
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.*
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.*
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

class LaunchActivity : SpatialLaunchActivity() {
    private val back = OnBackInvokedCallback { /* B and Y are controller actions. */ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::harbor)
    }
}

private fun harbor(scope: SpatialAppScope) = with(scope) {
    DefaultStage {
        PicoTheme { HarborStage() }
    }
}

class HarborSystem : System() {
    override fun update(context: SceneUpdateContext) {
        current?.tick(java.lang.System.nanoTime())
    }

    internal companion object {
        @Volatile var current: Session? = null
    }
}

internal class Session(private val assets: AssetManager, private val haptic: (Int, Boolean) -> Unit) {
    val controls = ControllerTrackingProvider()
    val hmd = HMDTrackingProvider()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = ConcurrentLinkedQueue<() -> Unit>()
    private val input = Controllers()
    val head = Head()
    private val frame = HandFrame()
    private val left = frame.left
    private val right = frame.right
    private val sound = Sound()
    private val intervals = Intervals()
    val probe = FrameProbe()
    private var wasPaused = false

    private fun invalidateSample() {
        probe.reset()
        intervals.reset()
    }
    private var world: Scenery? = null
    private var game: Shift? = null
    private var map: Entity? = null
    private var tip: Entity? = null
    private val navigation = Navigation()
    private var panel: Panel
        get() = navigation.requested
        set(value) { navigation.requested = value }
    var canHide by mutableStateOf(false)
        private set
    private var shown: Panel? = null
    val visiblePanel: Panel? get() = shown
    private var resetPanel = true
    private val placement = PanelPlacement()
    val press = PanelPress()
    var pixelsPerMetre = 2000f
    private var nextText = 0L
    private var guard = 0L
    private var ready = false
    private var wasWalking = false
    private var hands = 0
    private var lastTick = 0L
    @Volatile private var pointing = false
    @Volatile private var uiUntil = 0L
    @Volatile private var foreground = true
    @Volatile private var focused = true
    private var handPose: ControllerTrackingData? = null
    private var headset: HMDTrackingData? = null
    private val headTime get() = press.headTime
    private val poseTime get() = press.handTime
    @Volatile private var closed = false
    private val playing get() = foreground && focused && !closed

    var text by mutableStateOf("雾港夜行  ·  正在点灯")
        private set
    var seated by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set

    val actionListener = ControllerTrackingProvider.ControllerActionListener { data ->
        if (playing) {
            val l = data.left
            val r = data.right
            var lk = 0
            var rk = 0
            if (l.xButtonPressed) lk = lk or Key.PANEL
            if (l.yButtonPressed || l.thumbstickPressed) lk = lk or Key.HOME
            if (r.thumbstickPressed) rk = rk or Key.HOME
            if (r.aButtonPressed) rk = rk or Key.BLINK
            if (r.bButtonPressed) rk = rk or Key.PAUSE
            if (l.triggerPressed || l.triggerValue > .58f) lk = lk or Key.LEFT
            if (r.triggerPressed || r.triggerValue > .58f) rk = rk or Key.RIGHT
            input.push(java.lang.System.nanoTime(), lk, rk, l.thumbstickValue.x, l.thumbstickValue.y,
                r.thumbstickValue.x, r.thumbstickValue.y)
        }
    }

    val poseListener = DataProvider.DataListener<ControllerTrackingData> { receiveHands(it) }
    val headListener = DataProvider.DataListener<HMDTrackingData> { receiveHead(it) }

    private fun ControllerTrackingData?.mask() =
        (if (this?.left.present()) 1 else 0) + (if (this?.right.present()) 2 else 0)

    private fun receiveHands(data: ControllerTrackingData?) = synchronized(press) {
        press.handSample(java.lang.System.nanoTime(), data.mask())
        handPose = data
    }

    private fun receiveHead(data: HMDTrackingData?) = synchronized(press) {
        press.headSample(java.lang.System.nanoTime(), data?.usable() == true)
        headset = data
    }

    fun initialize(root: Entity, page: Entity?, dock: Entity?) {
        map = page
        tip = dock
        root.enabled = false
        val scene = Scenery(root)
        world = scene
        scope.launch {
            try {
                placement.space = withContext(Dispatchers.IO) { PanelSpace(assets.open("panels.z")) }
                game = scene.load(assets) { text = it }
                head.origin.bind(scene.shaders)
                root.enabled = true
                input.clear()
                sound.start()
                ready = true
                head.anchor = true
                intervals.reset()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                text = "港区加载失败，请退出后重试"
                Log.e(TAG, "Stage load failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun onFocus(on: Boolean) { focused = on; resetInput() }
    fun onForeground(on: Boolean) { foreground = on; resetInput() }
    fun center() = queue.add {
        head.origin.clear()
        head.recenter()
        resetPanel = true
        navigation.interrupt()
        input.clear()
    }

    private fun resetInput() {
        game?.interruptClock()
        input.clear()
        pointing = false
        press.interrupt(3)
        sound.mute(true)
        receiveHands(null)
        queue.add {
            invalidateSample()
            navigation.interrupt()
            head.anchor = true
            resetPanel = true
            game?.walk?.brake()
        }
    }

    fun close() {
        closed = true
        scope.cancel()
        sound.close()
        invalidateSample()
        world?.close()
        queue.clear()
    }

    /** All UI input is serialized on the scene update. Suppress trigger echoes after UI clicks. */
    fun pointer(inside: Boolean) {
        pointing = inside
        uiUntil = java.lang.System.nanoTime() + 180_000_000L
    }

    fun tap(source: Panel, cmd: String) {
        val ticket = press.ticket(source,java.lang.System.nanoTime())
        if (ticket >= 0L) command(cmd, ticket)
    }

    fun command(cmd: String, ticket: Long? = null, condition: ((Shift) -> Boolean)? = null,
                result: ((Shift) -> Unit)? = null) {
        if (!playing) return
        queue.add {
            if (!playing || (ticket != null && !press.current(ticket,java.lang.System.nanoTime()))) return@add
            if (ticket != null) press.invalidate()
            val run = game ?: return@add
            if (condition != null && !condition(run)) return@add
            invalidateSample()
            guard = java.lang.System.nanoTime() + 380_000_000L
            input.clear()
            run.walk.brake()
            when (cmd) {
                "open" -> panel = Panel.MAP
                "hide" -> panel = Panel.HIDDEN
                "close" -> panel = Panel.TIP
                "pause" -> run.pause(!run.paused)
                "home" -> { head.origin.clear(); head.recenter(); resetPanel = true; run.walk.yaw = 0f }
                "reset" -> { run.reset(); head.anchor = true; resetPanel = true }
                "seat" -> { run.walk.seated = !run.walk.seated; head.recenter(); resetPanel = true }
                "visit" -> if (!run.paused) run.visitNext()
                "ring" -> strike(run, run.closest(), false)
                "tune" -> tune(run, false)
                "blink" -> if (!run.paused) head.blink(run)
                "left" -> if (!run.paused) run.walk.yaw += PI.toFloat() / 6f
                "right" -> if (!run.paused) run.walk.yaw -= PI.toFloat() / 6f
                else -> stops.firstOrNull { it.title == cmd }?.let {
                    if (!run.paused) {
                        run.walk.place(it)
                        resetPanel = true
                        panel = Panel.TIP
                        head.anchor = true
                    }
                }
            }
            nextText = 0
            result?.invoke(run)
        }
    }

    private fun strike(run: Shift, i: Int, isLeft: Boolean) {
        val code = run.strike(i)
        if (code < 0) return
        sound.play(code)
        haptic(if (code == 0) 51 else 105 + code * 22, isLeft)
        nextText = 0
    }

    private fun tune(run: Shift, isLeft: Boolean) {
        if (!run.tune()) return
        sound.play(6 + run.channel)
        haptic(62, isLeft)
        nextText = 0
    }

    private fun trigger(run: Shift, isLeft: Boolean) {
        if (run.atRadio) tune(run, isLeft)
        else strike(run, run.closest(), isLeft)
    }

    private fun contact(run: Shift, finger: Finger, isLeft: Boolean) {
        if (!finger.valid) return
        if (run.onDial(finger.x, finger.y, finger.z)) {
            if (finger.contact != -3) tune(run, isLeft)
            finger.contact = -3
            return
        }
        val i = finger.probe.enter(run, finger.x, finger.y, finger.z)
        if (i >= 0) strike(run, i, isLeft)
        val bowl = finger.atBowl()
        if (bowl && finger.contact != -2) {
            sound.play(5)
            haptic(47, isLeft)
            run.tell("碗沿发烫，雨声从帘后传来")
        }
        finger.contact = if (bowl) -2 else i
    }

    fun tick(now: Long) {
        if (closed) return
        game?.stamp(now, playing)
        // Snapshot input once. Applying a command can move the player or reset the
        // timing window, so decide whether its press is valid before either happens.
        val pose: HMDTrackingData?
        val samples: ControllerTrackingData?
        val interrupted: Int
        synchronized(press) {
            val read = java.lang.System.nanoTime()
            pose = if (headset == null && headTime == 0L) hmd.latestData?.takeIf { it.usable() }
                else headset?.takeIf { headTime != 0L && read-headTime <= TRACKING_LIMIT_NS }
            samples = if (pose != null && read-poseTime <= TRACKING_LIMIT_NS) handPose else null
            interrupted = press.beforeQueue(read,pose != null,hands,samples.mask())
        }
        if (interrupted != 0) {
            input.clear(interrupted)
            if (interrupted and 1 != 0) left.sample(0f,0f,0f)
            if (interrupted and 2 != 0) right.sample(0f,0f,0f)
        }
        while (true) (queue.poll() ?: break).invoke()
        val run = game
        if (!ready || run == null || !playing) {
            if (playing) positionPanels()
            return
        }
        val w = run.walk
        if (run.paused != wasPaused) invalidateSample()
        wasPaused = run.paused
        val gap = if (run.paused) 0f else intervals.mark(now)
        intervals.summary()?.let { Log.i(TAG, "$it parts=${world?.count()}") }
        val dt = gap.coerceIn(0f, .046f)
        if (gap > .25f) {
            press.invalidate()
            navigation.interrupt()
            input.clear()
            w.brake()
            head.anchor = true
        }
        val tracking = head.read(pose, w)
        val tracked = if (tracking) samples else null
        left.read(tracked?.left, head.origin)
        right.read(tracked?.right, head.origin)
        val connected = (if (left.valid) 1 else 0) + (if (right.valid) 2 else 0)
        if (!tracking || (connected and hands) != hands) {
            press.invalidate()
            pointing = false
        }
        hands = connected
        val keys = input.take(now, connected)
        val live = input.live && hands != 0
        if (wasWalking && !input.walking) w.brake()
        wasWalking = input.walking
        if (live) {
            if (keys and Key.PANEL != 0 && left.valid) {
                panel = if (panel == Panel.MAP) Panel.HIDDEN else Panel.MAP
                guard = now + 300_000_000L
                w.brake()
            }
            if (keys and Key.PAUSE != 0 && right.valid) {
                run.pause(!run.paused)
                panel = Panel.TIP
                nextText = 0
            }
            if (keys and Key.HOME != 0) {
                head.origin.clear()
                head.recenter()
                resetPanel = true
                navigation.interrupt()
                w.brake()
                w.yaw = 0f
            }
        }
        if (navigation.resolve(run.paused, hands, input.fresh(now))) {
            input.clear()
            w.brake()
            guard = max(guard, now + 300_000_000L)
            resetPanel = true
            nextText = 0L
        }
        if (canHide != navigation.canHide) canHide = navigation.canHide
        if (run.paused) invalidateSample()
        else probe.tick(now)
        val enabled = !run.paused && panel != Panel.MAP && now >= guard
        frame.advance(run, head, enabled, live, dt, input.side, input.forward, input.turn,
            keys and Key.BLINK != 0)
        if (enabled && live && (panel == Panel.HIDDEN || (!pointing && now >= uiUntil))) {
            if (keys and Key.LEFT != 0 && left.valid) trigger(run, true)
            if (keys and Key.RIGHT != 0 && right.valid) trigger(run, false)
        }
        if (frame.continuous) {
            contact(run, left, true)
            contact(run, right, false)
        }
        run.update(dt)
        sound.mute(run.paused || !playing)
        if (now - lastTick > 35_000_000L) {
            sound.locate(run)
            lastTick = now
        }
        world?.draw(run, head, left, right, frame.eye)
        positionPanels()
        probe.positioned(shown, tip, map, head, placement)
        if (now >= nextText) {
            text = run.tip()
            paused = run.paused
            seated = w.seated
            nextText = now + 220_000_000L
        }
    }

    private fun positionPanels() {
        val active = if (ready) panel else Panel.TIP
        val switched = shown != active
        if (switched) {
            press.invalidate()
            pointing = false
            map?.enabled = active == Panel.MAP
            tip?.enabled = active == Panel.TIP
            if (active == Panel.HIDDEN) world?.hidePanel()
            shown = active
        }
        if (active == Panel.HIDDEN) return
        val dock = active == Panel.TIP
        val panelEntity = (if (dock) tip else map) ?: return
        val w = game
        val pose = panelEntity.pose
        if (w == null || !ready) {
            if (!switched) return
            pose.setQuaternion(yaw(head.yaw))
            pose.setPosition(Vector3(head.x - sin(head.yaw), head.y + .19f, head.z - cos(head.yaw)))
            resetPanel = true
            return
        }
        val pressed = press.held
        val moved = placement.follow(w.walk,head,dock,switched || resetPanel,pointing || pressed,pressed)
        // The review parent may rotate while the local attachment stays pinned.
        if (moved || head.origin.boardDirty) world?.panel(head.origin, placement, dock)
        if (!moved) return
        resetPanel = false
        press.invalidate()
        val scale = pixelsPerMetre * PanelPlacement.width(dock) * placement.depth / 960f
        pose.setScaleVector(Vector3(scale,scale,scale))
        pose.setQuaternion(yaw(placement.angle))
        pose.setPosition(Vector3(placement.x,placement.y,placement.z))
    }
}

@Composable
private fun HarborStage() {
    val owner = LocalLifecycleOwner.current
    val state = LocalSpatialContainerStateOwner.current
    val recenter = LocalSpatialContainerRecenterManager.current
    val feedback = LocalHandControllerHaptic.current
    val assets = LocalContext.current.assets
    val session = remember {
        Session(assets) { level, isLeft ->
            runCatching {
                feedback.feedback(HandControllerHapticType(level, 145, 68),
                    if (isLeft) HandController.Left else HandController.Right)
            }
        }
    }
    BackHandler { }
    DisposableEffect(session) {
        HarborSystem.current = session
        session.controls.addControllerActionListener(session.actionListener)
        session.controls.addListener(session.poseListener)
        session.hmd.addListener(session.headListener)
        session.controls.start()
        session.hmd.start()
        registerSystem<HarborSystem>()
        onDispose {
            unregisterSystem<HarborSystem>()
            if (HarborSystem.current === session) HarborSystem.current = null
            session.controls.removeControllerActionListener(session.actionListener)
            session.controls.removeListener(session.poseListener)
            session.hmd.removeListener(session.headListener)
            session.controls.stop()
            session.hmd.stop()
            session.close()
        }
    }
    DisposableEffect(owner, recenter, state) {
        val lifecycle = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) session.onForeground(false)
            if (event == Lifecycle.Event.ON_RESUME) session.onForeground(true)
        }
        val listener = object : SpatialContainerRecenterListener {
            override fun onRecenter() { session.center() }
        }
        val focus = object : SpatialContainerStateObserver {
            override fun onStateChanged(source: SpatialContainerStateOwner, event: SpatialContainerStateEvent) {
                if (event == SpatialContainerStateEvent.ON_UNFOCUSED) session.onFocus(false)
                if (event == SpatialContainerStateEvent.ON_FOCUSED) session.onFocus(true)
            }
        }
        owner.lifecycle.addObserver(lifecycle)
        state.stateObservable.addObserver(focus)
        recenter.register(listener)
        onDispose {
            owner.lifecycle.removeObserver(lifecycle)
            state.stateObservable.removeObserver(focus)
            recenter.unregister(listener)
        }
    }
    session.pixelsPerMetre = panelSize(1f,1f).width.toFloat()
    SpatialView(modifier = Modifier.fillMaxSize(), attachments = {
        AttachmentPanel("chart", IntSize(960, 760)) { Guide(session) }
        AttachmentPanel("tip", IntSize(960, 168)) {
            // The render target is fixed in pixels. Reserve the end button before
            // measuring the text so long descriptions cannot collapse its hit area.
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Row(Modifier.fillMaxSize().watchPanel(session, Panel.TIP).background(Color(0xF6091722), RoundedCornerShape(42.dp)).padding(22.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val label = PicoTheme.typography.titleMedium.copy(fontSize = 44.sp, lineHeight = 54.sp)
                    Text(session.text, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        color = Color.White, style = label)
                    Box(Modifier.width(196.dp).fillMaxHeight()
                        .background(Color(0xFFA5FFF0), RoundedCornerShape(30.dp))
                        .clickable(role = Role.Button) { session.tap(Panel.TIP, if (session.paused) "pause" else "open") },
                        contentAlignment = Alignment.Center) {
                        Text(if (session.paused) "继续" else "导航 X", color = Color(0xFF06232C), style = label)
                    }
                }
            }
        }
    }, initial = { content, attachments ->
        val root = Entity()
        val mount = session.head.origin.mount()
        if (mount != null) content.addEntity(mount)
        fun attach(entity: Entity) {
            if (mount == null) content.addEntity(entity) else mount.addChild(entity)
        }
        attach(root)
        val chart = attachments.entity("chart")
        val tip = attachments.entity("tip")
        chart?.let { it.enabled = false; attach(it) }
        tip?.let { attach(it) }
        session.initialize(root, chart, tip)
    })
}

private fun Modifier.watchPanel(session: Session, panel: Panel) =
    with(session.probe) { this@watchPanel.observePanel(panel) }.pointerInput(session, panel) {
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Enter, PointerEventType.Move -> session.pointer(true)
                    PointerEventType.Press -> {
                        session.pointer(true)
                        val age = android.os.SystemClock.uptimeMillis() - event.changes.first().uptimeMillis
                        session.press.begin(panel,java.lang.System.nanoTime(),age)
                    }
                    PointerEventType.Release -> {
                        val age = android.os.SystemClock.uptimeMillis() - event.changes.first().uptimeMillis
                        if (!session.press.end(panel,java.lang.System.nanoTime(),age)) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                    PointerEventType.Exit -> {
                        session.press.cancel(panel)
                        session.pointer(false)
                    }
                }
            }
        }
    } finally {
        session.press.cancel(panel)
    }
}

@Composable
private fun Action(title: String, action: () -> Unit) {
    Button(onClick = action, size = ButtonDefaults.Small) { Text(title) }
}

@Composable
private fun Guide(s: Session) {
    val amber = Color(0xFFFFCC89)
    Column(Modifier.fillMaxSize().watchPanel(s, Panel.MAP).background(Color(0xF5081925), RoundedCornerShape(36.dp)).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        Text("雾港夜行     /     九里街", style = PicoTheme.typography.headlineMedium, color = amber)
        Text(s.text, color = Color(0xFFA5FFF0), style = PicoTheme.typography.titleLarge)
        Text("左杆走动    右杆分段转    A 瞬移    B 暂停    Y 居中    X 地图", color = Color.White)
        Text("靠近声标用手触碰或扣扳机。按顺序唤醒四站，灯塔将引船归港。", color = Color.White)
        for (row in 0..2) {
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                for (index in 0..4) {
                    val name = stops[row * 5 + index].title
                    Action(name) { s.tap(Panel.MAP, name) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Action("前往声标") { s.tap(Panel.MAP, "visit") }
            Action("敲响") { s.tap(Panel.MAP, "ring") }
            Action("换台") { s.tap(Panel.MAP, "tune") }
            Action("左转") { s.tap(Panel.MAP, "left") }
            Action("瞬移") { s.tap(Panel.MAP, "blink") }
            Action("右转") { s.tap(Panel.MAP, "right") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Action(if (s.seated) "切至站姿" else "切至坐姿") { s.tap(Panel.MAP, "seat") }
            Action("居中") { s.tap(Panel.MAP, "home") }
            Action(if (s.paused) "继续" else "暂停") { s.tap(Panel.MAP, "pause") }
            Action("重来") { s.tap(Panel.MAP, "reset") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Action("收起地图") { s.tap(Panel.MAP, "close") }
            if (s.canHide) Action("全部隐藏  ·  X 唤回") { s.tap(Panel.MAP, "hide") }
        }
    }
}
