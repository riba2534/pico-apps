package com.riba2534.lanternlanes

import androidx.compose.foundation.layout.Row
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.*
import com.riba2534.lanternlanes.game.*
import kotlin.math.*

private fun DebugSession.camera(x: Double,y: Double,z: Double,yaw: Double) {
    val h=head?:Hand(.0,1.45,.0)
    val angle=h.q.yaw()-yaw
    val a=Anchor(h.x-cos(angle)*x+sin(angle)*(1.1-z),
        h.z+sin(angle)*x+cos(angle)*(1.1-z),angle,h.y)
    world?.anchor(a,h.y-y)
    alternateView=true
}

private class Bench(val session: DebugSession) : FrameObserver {
    private val g=session.game
    private var run: Match?=null
    private var capture: Capture?=null
    private var delay=.0
    private var discardFirst=false
    private var ready=false
    @Volatile private var requested: PhotoView?=null
    private var framed=false
    var recording by mutableStateOf(false)
    override var playing by mutableStateOf(false)
    var next by mutableStateOf(Rehearsal.Stop.RELEASE)
    var view by mutableIntStateOf(0)
    private val names=listOf("取球架","右侧架","近瓶","看球瓶","回球","球沟","落瓶槽","出手位")
    val label get()=names[view]

    private fun useCamera(index: Int) {
        when(index) {
            0 -> session.camera(.17,1.09,.418,-.80)
            1 -> session.camera(1.40,1.08,.39,.76)
            2 -> session.camera(-.51,.4,-16.26,-.24)
            3 -> session.camera(-.32,.43,-17.56,-.19)
            4 -> session.camera(.27,.46,.14,-1.48)
            5 -> session.camera(.14,.24,-15.43,-.43)
            6 -> session.camera(.04,.54,-19.31,.05)
            else -> session.recenter()
        }
        view=(index+1)%names.size
    }

    fun changeView() {
        stop()
        g.cancel()
        useCamera(view)
    }

    private fun board() {
        val h=session.head?:Hand(.0,1.45,.0)
        val q=h.q.yaw()
        session.console?.transform()?.setPosition(vec(h.x-sin(q)*1.62,h.y,h.z-cos(q)*1.62))
            ?.setQuaternion(Rotation.y(q).sdk())
        session.alternateView=true
    }

    fun command(op: String) {
        if (!ready || playing) return
        if (op.startsWith("photo-") && op!="photo-off") {
            val view=PhotoView.entries.firstOrNull { op=="photo-"+it.name }?:return
            session.recenter()
            session.audio.quiet()
            session.alternateView=true
            requested=view
            return
        }
        if (framed || requested!=null) stop()
        when(op) {
            "left" -> useCamera(0)
            "right" -> useCamera(1)
            "measure" -> start(single=false,measure=true)
            "restart", "photo-off" -> { session.restart(Mode.SOLO); session.recenter() }
            "retry" -> { session.recenter(); start(single=true,measure=false) }
            "resume" -> if (g.paused) session.toggle() else return
            "result" -> {
                session.audio.quiet()
                Rehearsal.finish(g)
                run=g.match
                playing=true
                board()
            }
            else -> {
                next=Rehearsal.Stop.entries.firstOrNull { it.name==op } ?: return
                freeze()
            }
        }
        Log.i("LanternReplay","op=$op phase=${g.stage} paused=${g.paused} points=${g.score} frame=${g.match.frame}")
    }

    fun freeze() {
        stop()
        session.audio.quiet()
        useCamera(when(next) {
            Rehearsal.Stop.RELEASE -> 7
            Rehearsal.Stop.PIT -> 6
            Rehearsal.Stop.ROLL -> 2
            Rehearsal.Stop.RETURN -> 4
            Rehearsal.Stop.GUTTER -> 5
            else -> 3
        })
        Rehearsal.freeze(g,next)
        Log.i("LanternReplay","stop=$next t=${g.lane.elapsed} contacts=${g.lane.ballContacts}/${g.lane.pinContacts} pins=${g.lane.remaining}")
        next=Rehearsal.Stop.entries[(next.ordinal+1)%Rehearsal.Stop.entries.size]
    }

    fun start(single: Boolean, measure: Boolean) {
        stop()
        session.audio.quiet()
        if (!single) session.recenter()
        g.restart(Mode.SOLO)
        if (single) Rehearsal.bowl(g) else {
            run=g.match
            playing=true
            delay=if(measure) 5.0 else .3
            if (measure) {
                recording=true
                discardFirst=true
                capture=Capture()
            }
        }
    }

    override fun before() {
        if (!ready) {
            ready=true
            Log.i("LanternReplay","Ready")
        }
        requested?.let { shot ->
            val head=session.head?:return
            val world=session.world?:return
            val panel=session.console?:return
            val (hall,desk)=shot.place(head)
            shot.prepare(g)
            world.root.transform().setPosition(vec(hall.x,hall.y,hall.z)).setQuaternion(hall.q.sdk())
            panel.transform().setPosition(vec(desk.x,desk.y,desk.z)).setQuaternion(desk.q.sdk())
            framed=true
            requested=null
            // 结算取景使用完整的模拟局，禁止写入个人纪录。
            playing=shot==PhotoView.RESULT
            Log.i("LanternReplay","op=photo-$shot phase=${g.stage} paused=${g.paused} "+
                "points=${g.score} frame=${g.match.frame} pitch=${shot.pitch} yaw=${shot.yaw} "+
                "contacts=${g.lane.ballContacts}/${g.lane.pinContacts} fixed=true")
            return
        }
        if (framed) return
        if (!playing) return
        if (run!==g.match || g.paused) return stop()
        if (g.stage==Phase.READY && delay<=0) {
            Rehearsal.bowl(g,side=g.match.frame%2)
            delay=.35
        }
    }

    override fun after(start: Double,dt: Double,runtime: Double,cost: Double,phase: Phase) {
        if (framed) { playing=false; return }
        if (!playing) return
        if (g.stage==Phase.DONE) return stop()
        if (phase==Phase.READY) delay-=dt
        if (discardFirst) { discardFirst=false; return }
        val recording=capture?:return
        if (recording.frame(start,dt,runtime,cost,phase)) {
            recording.export { Log.i("LanternSamples",it) }
            capture=null
            stop()
            g.pause(true)
            session.audio.quiet()
        }
    }

    override fun stop() {
        if (framed || requested!=null) {
            requested=null
            framed=false
            session.alternateView=false
            session.world?.let(session::place)
        }
        if (capture!=null) Log.i("LanternSamples","aborted samples=${capture?.count}")
        capture=null
        playing=false
        recording=false
        run=null
    }
}

/** 仅接受受限的显式调试命令，不解析任意姿态、分数或路径。 */
class LanternCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        if (intent.component?.packageName!=context.packageName) return
        val bench=(LaneSystem.current as? DebugSession)?.observer as? Bench ?: return
        bench.command(intent.getStringExtra("op")?:return)
    }
}

@Composable
internal fun AdditionalControls(session: Session) {
    if (session !is DebugSession) return
    val bench=remember(session) { Bench(session) }
    DisposableEffect(bench) {
        session.observer=bench
        onDispose { bench.stop(); session.observer=null }
    }
    Row {
        if (bench.playing) {
            Key(if (bench.recording) "中止计时" else "停止演示") { session.toggle() }
        } else {
            Key(bench.label,bench::changeView)
            Key("定格"+bench.next.title,bench::freeze)
            Key("合成摆臂") { bench.start(single=true,measure=false) }
            Key("演示十格") { bench.start(single=false,measure=false) }
            Key("计时30秒") { bench.start(single=false,measure=true) }
        }
    }
}
