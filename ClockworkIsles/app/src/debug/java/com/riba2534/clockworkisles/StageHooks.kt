package com.riba2534.clockworkisles

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import java.util.concurrent.atomic.AtomicInteger
import com.pico.spatial.tracking.DataProvider
import kotlin.math.*

internal const val PREPARE_INK = true
internal const val DEFAULT_LABELS = "native"

/** Generated controller poses, never direct board writes. No reference to the player's save callback. */
class Rehearsal(private val game: Assembly, private val limit: Int = game.pieces.size,
                private val remote: Boolean = false, private val wrong: Boolean = false) {
    var pointer: Hand? = null
        private set
    private var turns = 0
    private val palm = V(0f,.32f,.51f)
    private val edges = ButtonEdges()
    private fun aim(point: V): Q {
        val dir = (point-palm).unit()
        val a = (FRONT*-1f).cross(dir)
        return Q(a.x,a.y,a.z,1-dir.z).unit()
    }
    private var elapsed = 0f
    private var step = -1

    fun update(seconds: Float) {
        pointer = null
        if (game.paused) return
        if (game.busy || game.page.past.size>=limit) {
            step = -1
            game.tick(seconds,null,null)
            return
        }
        val i = game.next
        if (i<0) return
        val start = step!=i
        if (start) {
            step = i
            elapsed = 0f
        } else elapsed += seconds.coerceIn(0f,.1f)
        val part = game.pieces[i]
        val a = game.home(i)
        val b = game.target(i)
        val f = ((elapsed-.15f)/.88f).coerceIn(0f,1f)
        val t = f*f*(3-2*f)
        if (remote) {
            if (start) turns = 0
            val target = if (wrong) 1 else (0..7).first { part.fits(yaw(STEP*it)*a.q) }
            val rotate = turns<target && elapsed>=.12f*(turns+1)
            if (rotate) turns++
            edges.accept(elapsed<1.35f,rotate,false,false)
            val direction = aim(a.at(part.bounds.mid)).mix(aim(b.at(part.bounds.mid)),t)
            pointer = Hand(Pose(palm,direction),edges.trigger,grip=true,press=edges.drain())
            game.tick(seconds,null,pointer)
            return
        }
        val wrist = ID.mix(b.q*a.q.inverse(),t)
        val end = b.at(part.bounds.mid+part.normal*.021f)
        val tip = a.at(part.bounds.mid).mix(end,t)+UP*(sin(t*PI_F)*.16f)
        val h = Hand(Pose(tip+wrist*FRONT*.047f,wrist),elapsed<1.35f,press=if (start) Hand.TAKE else 0)
        pointer = h
        game.tick(seconds,null,h)
    }
}

class StageHooks {
    private val draws = AtomicInteger()
    private val samples = PanelSamples { Log.i("ClockInk",it) }
    private var pendingReady: String? = null
    private var settle = 0
    fun Modifier.observePanel() = drawWithContent {
        draws.incrementAndGet()
        drawContent()
    }
    fun afterFrame(session: Session, game: Assembly, now: Long, updated: Boolean) {
        val run = show ?: return
        pendingReady?.let {
            val labels = session.ink.current()
            if (labels!="unmounted" || game.paused || ++settle>=120) {
                Log.i("ClockDemo",it+framing.stamp+" labels=$labels hintIndex="+game.hint)
                pendingReady=null
            }
        }
        if (run.phase.isNotEmpty() && !game.paused)
            samples.observe(run.phase,now,game,session.hud.frame,draws.get(),updated,session.ink.current())
    }
    private val clock = FrameClock()
    private val stats = UpdateStats()
    fun elapsed(now: Long, sdk: Float): Float {
        val raw = clock.begin(now)
        stats.sample(clock.elapsedNs,sdk)?.let { Log.i("Clockwork",it) }
        return raw
    }
    fun trackingStarted(controllers: DataProvider.StartResult?, headset: DataProvider.StartResult?) {
        Log.i("Clockwork","controllers=$controllers headset=$headset")
    }
    fun ready(layouts: List<List<Part>>) {
        Log.i("Clockwork","ready pieces="+layouts.sumOf { it.size })
    }
    fun loadFailed(error: Exception) {
        Log.e("Clockwork","资源加载失败",error)
    }

    private val framing = CaptureFraming()
    fun initialAnchor(head: Pose, view: V) = framing.place(head,view)
    private var demo: Assembly? = null
    private var replay: Rehearsal? = null
    private var show: Showcase? = null
    private val trace = Trace { Log.i("ClockRaw",it) }
    fun active(game: Assembly) = show?.game ?: demo ?: game
    fun pointer() = show?.pointer ?: replay?.pointer
    fun step(game: Assembly, dt: Float, now: Long, sdk: Float): Boolean {
        val run = show
        if (run!=null) {
            // The request is queued after this tick's anchor step. Wait for an actual head sample.
            if (framing.waiting) return true
            run.advance(dt)
            trace.sample(if (game.paused) "" else run.phase,now,sdk)
            return true
        }
        val current = replay ?: return false
        if (game!==demo) return false
        current.update(dt)
        return true
    }

    fun request(session: Session, game: Assembly, mode: String, capture: Boolean, labels: String) {
        if (mode=="exit") {
            reset(session)
            Log.i("ClockDemo","mode=exit restored")
            return
        }
        if (mode !in Showcase.modes) return
        if (!session.ink.choose(labels)) return
        samples.reset()
        pendingReady=null
        settle=0
        framing.request(mode,capture)
        val run = show ?: Showcase(game.book.layouts) { pendingReady=it }
        if (show==null) game.cancel()
        demo=null
        replay=null
        show=run
        run.start(mode)
        session.view=run.view
    }

    fun reset(session: Session) {
        pendingReady=null
        session.ink.choose(DEFAULT_LABELS)
        samples.reset()
        framing.request("exit",false)
        show = null
        trace.end()
        session.view = V(0f,-.338f,-.585f)
        demo = null
        replay = null
    }

    private fun play(session: Session,half: Boolean) {
        session.commands.offer { original ->
            original.cancel()
            reset(session)
            val level = if (half) 1 else original.level
            val puzzle = Assembly(Ledger(original.book.layouts).apply { this.level=level })
            demo = puzzle
            replay = Rehearsal(puzzle,if (half) 4 else puzzle.pieces.size)
            session.view = if (half) V(-.115f,-.285f,-.397f) else V(0f,-.34f,-.585f)
        }
    }

    @Composable
    fun Tools(session: Session) {
        Bar {
            Key("桌面机位") { session.view=V(0f,-.54f,-.74f) }
            Key("半装近景") { play(session,true) }
            Key("回放本关") { play(session,false) }
            Key("退出演示") { session.commands.offer { reset(session) } }
        }
    }
}
