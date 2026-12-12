package com.riba2534.tidepong

import android.content.Context
import androidx.core.content.edit
import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.tracking.controller.*
import com.pico.spatial.tracking.hmd.HMDTrackingData
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

private const val PLAY = 1
private const val PAUSE = 2
private const val RESET = 4
private const val LEFT = 8
private const val RIGHT_TRIGGER = 16
private const val SWAP = 32

private fun ControllerPose?.read(): Pose? {
    this ?: return null
    val pos = position
    val r = rotation
    return Pose(V(pos.x.toDouble(),pos.y.toDouble(),pos.z.toDouble()),
        Q(r.x.toDouble(),r.y.toDouble(),r.z.toDouble(),r.w.toDouble())).takeIf { it.usable() }
}
private data class Eye(val pose: Pose,val at: Long)

/** 同一轮提示刷新中取值，局中和暂停页共用，界面无需解析中文标题。 */
internal data class StripScore(val player: Int, val cpu: Int, val rule: String)

/** 传感器只投递快照。所有玩法、持久化、实体修改和触觉事件在帧系统消费。 */
class Session(private val ctx: Context) {
    val prefs = ctx.getSharedPreferences("bay",Context.MODE_PRIVATE)
    var board: Entity? = null
    var strip: Entity? = null
    var buzz: ((Int,Boolean)->Unit)? = null
    private var court: Court? = null
    private val sound = Sound(ctx)
    private val grip = Grip().apply { select(prefs.getBoolean("left",false)) }
    private val samples = SamplePath(grip)
    private val inbox = ConcurrentLinkedQueue<()->Unit>()
    private val keys = Edges()
    private var stage: Pose? = null
    internal var listener = Pose(ZERO)
        private set
    private var originRequested = true
    private var resumed = false
    private var focused = true
    private var previous = 0L
    private var mutedUntil = 0L
    private var busy = false
    private var playable = false
    private var saved = true
    private var fit: Pose? = null
    private var closed = false
    private val events = SessionEvents()
    @Volatile private var eyes: Eye? = null
    var game = Match(Mode.SHORT,Level.BEGINNER,Control.TRACKED)
        private set

    var progress by mutableIntStateOf(0)
    var page by mutableIntStateOf(if (prefs.getBoolean("trained",false)) 3 else 0)
    var mode by mutableStateOf(Mode.SHORT)
    var level by mutableStateOf(Level.BEGINNER)
    var control by mutableStateOf(Control.TRACKED)
    var left by mutableStateOf(grip.left)
    var mute by mutableStateOf(prefs.getBoolean("mute",false))
    var shadows by mutableStateOf(prefs.getBoolean("shadow",true))
    var trails by mutableStateOf(prefs.getBoolean("trail",true))
    var status by mutableStateOf("请面向球台站稳")
    var summary by mutableStateOf("")
    var headline by mutableStateOf("")
    internal var stripScore by mutableStateOf<StripScore?>(null)
        private set
    var tip by mutableStateOf("")
    var paused by mutableStateOf(false)
    var complete by mutableStateOf(false)
    var active by mutableStateOf(false)
    var tracked by mutableStateOf(false)
    private var hudAt = 0L
    private var first = PLAYER
    private var notice = ""
    private var noticeUntil = 0L

    fun head(data: HMDTrackingData) {
        val p = data.hmdPose.position
        val q = data.hmdPose.rotation
        val value = Pose(V(p.x.toDouble(),p.y.toDouble(),p.z.toDouble()),Q(q.x.toDouble(),q.y.toDouble(),q.z.toDouble(),q.w.toDouble()))
        if (value.usable()) eyes = Eye(value,System.nanoTime())
    }

    fun hands(data: ControllerTrackingData) {
        val at = System.nanoTime()
        samples.offer(data.left.read(),data.right.read(),at)
    }

    fun action(data: ControllerActionData) {
        val a = data.left
        val b = data.right
        var mask = 0
        if (a.xButtonPressed || b.aButtonPressed) mask = mask or PLAY
        if (a.yButtonPressed || b.bButtonPressed) mask = mask or PAUSE
        if (a.thumbstickPressed || b.thumbstickPressed) mask = mask or RESET
        if (a.triggerValue>.55 || a.triggerPressed) mask = mask or LEFT
        if (b.triggerValue>.55 || b.triggerPressed) mask = mask or RIGHT_TRIGGER
        if (a.gripPressed || b.gripPressed) mask = mask or SWAP
        keys.offer(mask,System.nanoTime())
    }

    fun press(event: ()->Unit) {
        inbox.add {
            mutedUntil = System.nanoTime()+250_000_000L
            keys.discard()
            event()
        }
    }

    suspend fun load(root: Entity) {
        val scene = Court(root)
        court = scene
        originRequested = true
        scene.load(ctx) { progress = it }
        if (closed) return
        playable = true
        Variant.start(this)
    }

    private fun suspendGame() {
        if (active) pause()
        events.onIdle()
        previous = 0
        inbox.clear()
        keys.discard()
        samples.clear()
        sound.pause()
    }
    fun active(value: Boolean) {
        keys.discard()
        resumed = value
        if (!value) suspendGame() else if (focused) sound.resume()
    }
    fun focus(value: Boolean) {
        keys.discard()
        focused = value
        if (!value) suspendGame() else if (resumed) sound.resume()
    }
    fun recenter() {
        originRequested = true
        samples.clear()
        busy = false
        game.sync(null)
    }
    fun close() {
        closed = true
        events.onIdle()
        sound.release()
        buzz = null
        inbox.clear()
        court?.root?.destroy()
        board?.removeFromParent()
        strip?.removeFromParent()
        court = null
    }

    fun flip() {
        left = !left
        grip.select(left)
        samples.clear()
        game.sync(null)
        prefs.edit { putBoolean("left",left) }
        if (active) pause()
    }
    fun calibrate() {
        val raw = fit
        if (raw!=null && tracked) {
            grip.calibrate(raw)
            samples.clear()
            game.sync(null)
            notice = "已把当前握姿设为直立拍面"
        } else notice = "请把持拍手柄放在胸前，保持稳定"
        noticeUntil = System.nanoTime()+1_800_000_000L
    }

    fun setControl() {
        control = control.next()
        recenter()
    }
    fun audio() {
        mute = !mute
        prefs.edit { putBoolean("mute",mute) }
    }
    fun tail() {
        trails = !trails
        prefs.edit { putBoolean("trail",trails) }
    }
    fun shade() {
        shadows = !shadows
        prefs.edit { putBoolean("shadow",shadows) }
    }
    fun menu() {
        Variant.reset()
        saved = true
        active = false
        paused = false
        complete = false
        page = 3
        first = PLAYER
        summary = ""
        game = Match(mode,level,control)
        recenter()
    }
    fun pause() {
        if (!active || complete) return
        if (saved && mode==Mode.RALLY && game.longest>best()) {
            prefs.edit { putInt(key(),game.longest) }
        }
        active = false
        paused = true
        game.hold(true)
        keys.discard()
    }
    fun resume() {
        if (!paused) return
        samples.clear()
        active = true
        paused = false
        game.hold(false)
        keys.discard()
    }

    fun next() {
        when {
            paused -> resume()
            complete -> {
                first = -first
                begin()
            }
            page<3 -> page++
            else -> begin()
        }
    }
    fun begin() {
        if (!playable || stage==null) return
        if (!saved) {
            Variant.start(this)
            return
        }
        prefs.edit { putBoolean("trained",true) }
        start(Match(mode,level,control,first=first),true)
    }

    fun start(value: Match, record: Boolean) {
        keys.discard()
        if (!record || !saved || game.guided!=value.guided) samples.clear()
        game = value
        mode = value.mode
        level = value.level
        control = value.control
        saved = record
        if (!record) {
            left = false
            grip.select(false)
        }
        page = 3
        active = true
        paused = false
        complete = false
        summary = ""
        busy = false
        hudAt = 0L
        game.onSound = { hit,p,power ->
            if (!mute) {
                sound.play(listener,p,hit,power)
                if (hit==Hit.NEAR && !game.guided) buzz?.invoke((42+power*20).roundToInt().coerceAtMost(222),left)
            }
        }
        game.onFinish = {
            active = false
            complete = true
            summary = result()
            if (saved) {
                val key = key()
                prefs.edit { putInt(key,max(best(),recordValue())) }
            }
            keys.discard()
        }
        if (stage==null) originRequested = true
    }

    private fun result(): String = when (mode) {
        Mode.TARGET -> "十球命中 ${game.marks} 次"
        else -> {
            val won = game.score.player>game.score.cpu
            "${if (won) "获胜" else "惜败"}   ${game.score.player} 比 ${game.score.cpu}    最长 ${game.longest} 拍"
        }
    }
    private fun key() = "${control.name}_${level.name}_${mode.name}"
    private fun recordValue() = if (mode==Mode.TARGET) game.marks else game.longest
    fun best() = prefs.getInt(key(),0)
    private fun hand() = if (left) "左" else "右"

    private fun anchor(head: Pose) {
        val origin = Variant.origin(head,control==Control.SEATED)
        val eye = origin.local(head).p
        stage = origin
        court?.root?.move(origin)
        board?.move(origin.transform(Pose(eye+V(.0,.02,-1.60))))
        strip?.move(origin.transform(Pose(eye+V(.0,.43,-2.05),Q.angle(RIGHT,-.19))))
        originRequested = false
    }

    private fun hotkeys(mask: Int) {
        if (mask and RESET!=0) {
            if (active) pause()
            recenter()
            return
        }
        if (mask and PAUSE!=0) {
            if (active) pause() else if (paused) resume() else if (page<3) page=3
            return
        }
        if (!active) {
            if (mask and SWAP!=0 && !complete) {
                if (paused) calibrate() else flip()
            }
            if (mask and PLAY!=0) next()
            return
        }
        if (game.guided && mask and PLAY!=0) game.choose(0)
    }

    fun tick(runtimeSeconds: Float) {
        if (closed || !resumed || !focused) return
        val now = System.nanoTime()
        val raw = if (previous==0L) .0 else (now-previous)*1e-9
        previous = now
        while (true) (inbox.poll() ?: break).invoke()
        val eye = eyes
        if (eye==null || now-eye.at>240_000_000L) {
            if (active) pause()
            keys.discard()
            status = "等待头显定位"
            return
        }
        val scene = court ?: return
        if (originRequested || stage==null) anchor(eye.pose)
        if (!playable) {
            board?.show(true)
            keys.discard()
            return
        }
        val world = stage ?: return
        listener = world.local(eye.pose)
        if (raw>.5) {
            if (active) pause()
            samples.clear()
            game.sync(null)
            keys.discard()
        }
        val edges = keys.drain(now)
        val physical = saved && (!active || !game.guided)
        var face: Pose? = null
        if (physical) {
            val stopping = now>mutedUntil && edges and (PAUSE or RESET)!=0
            val serve = if (active && now>mutedUntil && game.phase==Phase.READY)
                keys.serve(if (left) RIGHT_TRIGGER else LEFT,PLAY) else null
            if (game.phase==Phase.READY) game.readyBall = V(grip.sign*.12,1.0,1.52)
            samples.drain(now,world,game,active && !stopping && !originRequested,serve)
            fit = samples.fit
            tracked = samples.tracked
        } else {
            // 面板和演示使用画面时钟，不把背景手柄读数混入合成输入。
            samples.discard()
            fit = Variant.input(this,null,raw)
            face = grip.sample(fit,.0,raw,false,null)
            tracked = face!=null && grip.settled
        }
        // 消费姿态时可能刚结束一局，不能把局内按键再交给结算页。
        if (now>mutedUntil) hotkeys(keys.current)
        val canPlay = game.guided || tracked
        if (active && !canPlay) {
            if (!busy) game.sync(null)
            busy = true
        } else if (active && raw<=.5 && !originRequested) {
            if (!physical) {
                val sample = face ?: game.player
                if (busy) game.sync(sample)
                if (!game.guided && game.phase==Phase.READY) game.readyBall = V(grip.sign*.12,1.0,1.52)
                Variant.frame(this)
                game.frame(raw,sample)
            }
            busy = false
            if (saved && mode==Mode.RALLY && game.phase==Phase.BETWEEN && game.longest>best()) {
                prefs.edit { putInt(key(),game.longest) }
            }
        }
        if (now>=hudAt || edges!=0) {
            hudAt = now+65_000_000
            updateHud(now)
        }
        board?.show(!active)
        strip?.show(active)
        scene.render(game,if (raw<=.5) raw else .0,trails,shadows,listener.p)
        scene.root.show(true)
        events.onRender(this,busy,now,raw,runtimeSeconds)
    }

    private fun updateHud(now: Long) {
        status = when {
            now<noticeUntil -> notice
            control==Control.PANEL -> "每次点按只挥一拍，成绩单独保存"
            tracked -> "${hand()}手已就绪 · 按摇杆重新居中"
            else -> "等待${hand()}手回稳 · 也可选择面板辅助"
        }
        val score = game.score
        val rule = if (score.deuce) "净胜两分" else level.label
        val old = stripScore
        if (mode.goal==0) stripScore = null
        else if (old==null || old.player!=score.player || old.cpu!=score.cpu || old.rule!=rule) {
            stripScore = StripScore(score.player,score.cpu,rule)
        }
        headline = when (mode) {
            Mode.TARGET -> "${control.label}    命中 ${game.marks}    已发 ${game.trials} / 10"
            Mode.RALLY -> "${control.label}    连续 ${game.streak}    最长 ${game.longest}"
            else -> "${control.label}    你  ${score.player}    /    ${score.cpu}  对手    $rule"
        }
        tip = when {
            busy -> "已冻结 · 请将${hand()}手柄拿回身前并保持稳定"
            game.phase==Phase.BETWEEN -> game.message
            game.phase==Phase.READY && game.serveSide==PLAYER -> if (game.guided) "选择发球方向" else "你发球 · A / X 抛球，等下落再挥拍"
            game.guided -> if (game.armed) "下一拍已准备" else "选下一拍方向，漏接会丢分"
            game.phase==Phase.READY -> "对手发球 · 落台后再接"
            game.phase==Phase.TOSS && game.serveSide==PLAYER -> "向前轻压 · 先落己方台"
            mode==Mode.TARGET -> "瞄准对面圆区"
            game.lastHit==CPU && game.received -> "向前轻推，拍面微仰"
            else -> "留在原位 · 等球落台"
        }
    }
}
