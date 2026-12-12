package com.riba2534.pulsefoundry

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.*
import androidx.core.content.edit
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import kotlinx.coroutines.*
import kotlin.math.*

enum class Page { LOADING, HOME, SETUP, PLAY, PAUSED, FINISHED }
data class Readout(val title: String="", val line: String="", val status: String="", val progress: Float=0f,
                   val frame: Long=0, val history: List<Strike> = emptyList())

// Freeze before sampling so callbacks cannot mutate the history or score mid-read.
internal fun Session.pauseAndRead(head: Long, cycles: Int): Readout {
    pause()
    return readout(head,cycles)
}

internal fun Session.readout(head: Long, cycles: Int): Readout {
    val chart=take.chart
    val pick=chart.pick
    val count=ceil((chart.start-head)/chart.beat).toInt()
    val label=when(pick.mode) {
        Mode.SONG -> chart.tune.title
        Mode.LESSON -> lessons[pick.lesson]
        Mode.LOOP -> "第 ${pick.section*4+1} 至 ${pick.section*4+4} 小节 · 第 ${cycles+1} 轮"
        Mode.SYNC -> "听到节拍就敲军鼓，按习惯出手"
        Mode.FREE -> "自由演奏"
    }
    val hit=lastHit
    val line=when {
        chart.bars>0 && count>0 -> "准备  $count  ·  彩圈落到鼓面时敲击"
        hit==null -> "向下挥槌，轻抬复位"
        else -> {
            val timing=when(take.last) {
                Verdict.EARLY,Verdict.LATE,Verdict.EXACT -> "${take.last.label}  ${take.lastError} ms"
                else -> take.last.label
            }
            "${names[hit.pad]}  ${(hit.force*100).roundToInt()}%   $timing"
        }
    }
    val source=if(take.assisted) "辅助" else if(take.setup.single) "单手" else "双手"
    return Readout(label,line,"$source   ${take.points} 分    连击 ${take.combo}",chart.progress(head),head,recent(head))
}

object Studio {
    var page by mutableStateOf(Page.LOADING)
        private set
    var progress by mutableFloatStateOf(.01f)
        private set
    var message by mutableStateOf("整理录音棚")
        private set
    var info by mutableStateOf(Readout())
        private set
    var setup by mutableStateOf(Setup())
        private set
    var pick by mutableStateOf(Selection())
    var help by mutableStateOf(false)
    var record by mutableIntStateOf(0)
        private set
    var cycles by mutableIntStateOf(0)
        private set
    var haptic: ((HandControllerHapticType, HandController)->Unit)?=null
    private val handler=Handler(Looper.getMainLooper())
    private var scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var prefs: SharedPreferences
    private var room: Room?=null
    private var control: Entity?=null
    private var meter: Entity?=null
    private lateinit var bank: Bank
    private var layout=listOf<Pad>()
    private val input=Input()
    @Volatile private var session: Session?=null
    val result get()=session?.take
    @Volatile private var stream: Playback?=null
    @Volatile private var eyes: Anchor?=null
    @Volatile private var home: Anchor?=null
    private var focus=true
    private var foreground=true
    private var previousButtons=0
    private var lastInfo=0L
    private var startNs=0L
    private var centered=false
    private var ready=false
    private var stage=0
    private var stickyHelp=false
    private var offerHelp=false
    private var pendingResume=false

    private fun settings() = Setup(
        shift=P(prefs.getFloat("lateral",0f),prefs.getFloat("height",0f),prefs.getFloat("reach",0f)),
        scale=prefs.getFloat("size",1f),left=prefs.getBoolean("left",false),
        single=prefs.getBoolean("one",false),quiet=prefs.getBoolean("mute",false),
        lowFlash=prefs.getBoolean("calm",false),delayMs=prefs.getInt("delay",0),visualMs=prefs.getInt("video",0)
    )

    fun mount(context: Context, root: Entity, menu: Entity?, hud: Entity?) {
        stage++
        page=Page.LOADING
        progress=.01f
        message="整理录音棚"
        prefs=context.getSharedPreferences("takes",Context.MODE_PRIVATE)
        setup=settings()
        pick=prefs.selection()
        control=menu
        meter=hud
        root.show(false)
        hud?.show(false)
        center()
        scope.cancel()
        scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        scope.launch {
            try {
                val archive=withContext(Dispatchers.IO) { Archive(context.assets.open("studio.pf")) }
                layout=archive.pads
                progress=.13f
                message="铺设吸音墙与拉丝黄铜"
                val bmp=withContext(Dispatchers.Default) {
                    context.assets.open("surfaces.png").use { requireNotNull(BitmapFactory.decodeStream(it)) }
                }
                val studio=Room(root,bmp)
                bmp.recycle()
                room=studio
                center()
                for ((i,mesh) in archive.meshes.withIndex()) {
                    studio.accept(mesh)
                    progress=.2f+.51f*(i+1)/archive.meshes.size
                    delay(12)
                }
                studio.arrange(setup,setup.layout(layout))
                root.show(true)
                progress=.74f
                message="合成鼓声、低音和电琴"
                bank=withContext(Dispatchers.Default) { Bank() }
                progress=1f
                ready=true
                page=Page.HOME
                message="先调好坐姿，再跟随落圈敲击"
                showPanel()
                Variant.loaded(archive)
            } catch (e: CancellationException) { throw e }
            catch(e: Exception) {
                message="载入失败，请退出后重试"
                Log.e("PulseFoundry","Studio load failed",e)
            }
        }
    }

    fun dispose() {
        Variant.boundary()
        pendingResume=false
        stage++
        scope.cancel()
        ready=false
        stream?.close()
        stream=null
        session=null
        meter=null
        control=null
        room=null
        home=null
        eyes=null
        centered=false
        foreground=true
        focus=true
        haptic=null
        previousButtons=0
        input.clear()
        Variant.reset()
    }

    private fun showPanel() {
        val play=page==Page.PLAY
        control?.show(!play)
        meter?.show(play)
    }

    fun center() {
        val base=eyes ?: Anchor(P(0f,1.35f,0f),0f)
        centered=eyes!=null
        home=base
        input.clear(keepRequired=page==Page.PAUSED)
        place(base)
    }

    fun place() { home?.let { place(it) } }

    private fun place(base: Anchor) {
        val offset=Variant.view()
        room?.root?.transform()?.apply {
            setPosition(base.world(offset* -1f).vector())
            setQuaternion(yaw(base.angle))
        }
        fun panel(entity: Entity?, p: P) {
            entity?.transform()?.apply {
                setPosition(base.world(p).vector())
                setQuaternion(yaw(base.angle))
            }
        }
        panel(control,P(0f,.0f,-1.66f))
        panel(meter,P(0f,.104f,-1.6f))
    }

    fun head(data: HMDTrackingData) { data.anchor()?.let { eyes=it } }

    fun controller(data: ControllerTrackingData) {
        val anchor=home ?: return
        val game=session ?: return
        if(Variant.active() || (!game.running && !input.awaiting)) return
        val audio=stream ?: return
        val now=System.nanoTime()
        if(audio.mix===game.mix) input.offer(data,anchor,now,audio.frame(),game)
    }

    @Synchronized fun actions(data: ControllerActionData) {
        val buttons=(if (data.right.aButtonPressed || data.left.xButtonPressed) 1 else 0) or
            (if (data.right.bButtonPressed || data.left.yButtonPressed) 2 else 0) or
            (if (data.left.thumbstickPressed || data.right.thumbstickPressed) 4 else 0)
        val edge=buttons and previousButtons.inv()
        previousButtons=buttons
        if(edge==0) return
        val generation=stage
        handler.post {
            if(generation!=stage || !ready || !foreground || !focus) return@post
            when {
                edge and 4 != 0 -> recenter()
                edge and 2 != 0 -> if(page==Page.PLAY) pause() else homePage()
                edge and 1 != 0 -> when(page) {
                    Page.PAUSED -> resume()
                    Page.FINISHED -> start(pick.mode)
                    Page.HOME -> start(Mode.SONG)
                    Page.PLAY -> pause()
                    else -> Unit
                }
            }
        }
    }

    fun recenter() {
        if(page==Page.PLAY) pause("已重新定位，抬槌后继续")
        center()
    }

    fun active(lifecycle: Boolean?=null, focused: Boolean?=null) {
        lifecycle?.let { foreground=it }
        focused?.let { focus=it }
        if(!foreground || !focus) {
            if(pendingResume) message="舞台已切出，请重新点继续"
            pendingResume=false
            pause("舞台已切出，抬槌后继续")
        }
    }

    fun configure() {
        homePage()
        page=Page.SETUP
    }

    fun change(value: Setup) {
        setup=value
        prefs.edit {
            putFloat("lateral",value.shift.x)
            putFloat("height",value.shift.y)
            putFloat("reach",value.shift.z)
            putFloat("size",value.scale)
            putBoolean("left",value.left)
            putBoolean("one",value.single)
            putBoolean("mute",value.quiet)
            putBoolean("calm",value.lowFlash)
            putInt("delay",value.delayMs)
            putInt("video",value.visualMs)
        }
        room?.arrange(setup,setup.layout(layout))
    }

    fun homePage() {
        if(!ready) return
        endOutput()
        session=null
        Variant.reset()
        place()
        page=Page.HOME
        room?.neutral(setup.layout(layout))
        message="挥动手柄敲鼓，双手可同时落槌"
        showPanel()
    }

    private fun endOutput() {
        pendingResume=false
        session?.pause()
        stream?.close()
        stream=null
        input.clear()
    }

    fun start(mode: Mode, repeatLoop: Boolean=false) {
        if(!ready || !foreground || !focus) return
        Variant.boundary()
        if(!Variant.active() && Variant.view()!=P.ZERO) {
            Variant.reset()
            place()
        }
        endOutput()
        if(!repeatLoop) cycles=0
        pick=pick.copy(mode=mode)
        if(!repeatLoop) prefs.remember(pick,Variant.active())
        val chart=Chart(pick,setup.single)
        val mix=Mix(chart,bank)
        val take=Take(chart,if(Variant.active()) setup.copy(delayMs=0,visualMs=0) else setup)
        val pads=setup.layout(layout)
        val game=Session(take,pads,mix,::punch)
        session=game
        stream=Playback(mix,setup.quiet)
        room?.neutral(pads)
        if(!repeatLoop) stickyHelp=false
        help=stickyHelp
        offerHelp=!help
        startNs=System.nanoTime()
        lastInfo=0
        Variant.begin(game)
        info=game.readout(0L,cycles)
        page=Page.PLAY
        showPanel()
        stream?.start()
    }

    private fun punch(hit: Strike) {
        val game=session ?: return
        if(game.take.setup.quiet || Variant.active()) return
        val type=HandControllerHapticType((34+hit.force*162).roundToInt(),
            if(hit.edge) 225 else 126,(11+hit.force*22).roundToInt())
        val hand=if(hit.hand==0) HandController.Left else HandController.Right
        handler.post {
            if(game===session && game.running) runCatching { haptic?.invoke(type,hand) }
        }
    }

    fun assist(pad: Int) {
        if(page==Page.PLAY && !Variant.active()) {
            stickyHelp=true
            session?.assist(pad,stream?.frame() ?: return)
        }
    }

    fun pause(reason: String="已暂停") {
        if(page!=Page.PLAY) return
        val audio=stream ?: return
        val game=session ?: return
        audio.pause()
        info=game.pauseAndRead(audio.frame(),cycles)
        pendingResume=false
        if(Variant.active() || result?.usingPanel(help)==true) input.clear() else input.pause(System.nanoTime())
        Variant.boundary()
        Variant.transport(stream,true)
        page=Page.PAUSED
        message=reason
        showPanel()
    }

    fun resume(usePanel: Boolean=false) {
        if(page!=Page.PAUSED || !foreground || !focus) return
        if(stream?.error==true) { start(pick.mode); return }
        if(usePanel && !Variant.active()) {
            help=true
            stickyHelp=true
            offerHelp=false
            session?.let { game ->
                game.take.assisted=true
                info=game.readout(info.frame,cycles)
            }
        }
        if(Variant.active() || result?.usingPanel(help)==true) input.clear()
        else if(!input.resume(System.nanoTime())) {
            pendingResume=true
            message="正在等手柄，重新拿稳后自动继续"
            return
        }
        pendingResume=false
        session?.resume()
        startNs=System.nanoTime()
        page=Page.PLAY
        showPanel()
        Variant.transport(stream,false)
        stream?.resume()
    }

    private fun finish(game: Session, head: Long) {
        if(pick.mode==Mode.LOOP) {
            cycles++
            stickyHelp=help
            start(Mode.LOOP,true)
            return
        }
        endOutput()
        info=game.readout(head,cycles)
        val take=game.take
        record=prefs.bestFor(take,Variant.active())
        Variant.finished(take)
        page=Page.FINISHED
        room?.neutral(game.pads)
        showPanel()
    }

    fun tick(context: SceneUpdateContext) {
        val now=System.nanoTime()
        Variant.sample(now,context,null,0L)
        if(!centered && eyes!=null) {
            if(page==Page.PLAY) pause("已定位，请抬槌继续")
            center()
        }
        if(page==Page.PAUSED && pendingResume && input.ready(now)) resume()
        if(page!=Page.PLAY) return
        val audio=stream ?: return
        val game=session ?: return
        if(audio.error) { pause("音频中断，继续会重开本段"); return }
        if(!Variant.active() && !game.take.usingPanel(help) && !input.connected(game,now)) {
            pause("手柄跟踪中断，重新拿稳后继续")
            return
        }
        val head=audio.frame()
        val chart=game.take.chart
        Variant.sample(now,context,chart,head)
        if(offerHelp && !Variant.active() && now-startNs>550_000_000L) {
            if(input.lastSeen==0L) help=true
            offerHelp=false
        }
        synchronized(game) {
            if(!game.running) return
            Variant.update(game,head)
            game.advance(head,if(Variant.active()) 0L else now)
            if(head<chart.length) {
                room?.update(game,head)
                if(now-lastInfo>=75_000_000L) { info=game.readout(head,cycles); lastInfo=now }
            }
        }
        if(head>=game.take.chart.length) {
            Variant.ended(head,chart)
            Variant.boundary()
            finish(game,head)
            return
        }
    }
}

class StudioSystem : com.pico.spatial.core.ecs.System() {
    override fun update(context: SceneUpdateContext) = Studio.tick(context)
}
