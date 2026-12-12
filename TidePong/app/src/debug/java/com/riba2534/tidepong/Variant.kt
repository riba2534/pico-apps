package com.riba2534.tidepong

import android.os.Bundle
import android.util.Log
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt

/** 每个球局会话独立统计，失焦和销毁前送出最后一批间隔。 */
internal class SessionEvents {
    private val intervals = Intervals()
    private var frames = 0
    fun onIdle() = intervals.flush()
    private var start = 0L
    private var n = 0
    private var raw = .0
    private var peak = .0
    private var runtime = .0
    private var work = 0L
    fun onRender(session: Session, busy: Boolean, now: Long, seconds: Double, delta: Float) {
        // 只在显式取景时比较对准后与当前眼位。只记偏差量，不记原始头手轨迹。
        val lens = Variant.shot
        if (lens!=null) {
            frames++
            if (frames==1 || frames==90 || frames==270 || frames==720) {
                val eye = session.listener
                val distance = (eye.p-lens.eye).length()
                val cosine = eye.q.normal().dot((lens.eye-lens.target).unit()).coerceIn(-1.0,1.0)
                val angle = Math.toDegrees(acos(cosine))
                Log.i("TideLens","shot=${lens.name.lowercase()} frame=$frames shiftMm=${(distance*1000).roundToInt()} angleTenths=${(angle*10).roundToInt()}")
            }
        }
        val state = when {
            session.paused -> "pause"
            session.complete -> "result"
            !session.active -> "idle"
            busy -> "tracking"
            else -> session.game.phase.name
        }
        if (start==0L) start = now
        n++
        raw += seconds
        peak = max(peak,seconds)
        runtime += delta
        val cost = System.nanoTime()-now
        work += cost
        intervals.record(now,seconds,delta,cost,state)
        if (now-start>=3_000_000_000L) {
            Log.i("TideFrame","updates=$n rawMs=${raw*1000} maxGapMs=${peak*1000} runtimeMs=${runtime*1000} updateMs=${work*1e-6} submitted=unknown")
            n=0
            peak=.0
            raw=.0
            runtime=.0
            work=0L
            start=now
        }
    }
}

/** 空间运行时给出的间隔与应用观测到的原始间隔分别保留，每 48 条批量写一次。 */
private class Intervals {
    private val line = StringBuilder(2048)
    private var state = ""
    private var count = 0
    private var first = 0L
    fun record(now: Long, raw: Double, sdk: Float, cost: Long, phase: String) {
        if (phase!=state || count==48) flush()
        if (count==0) {
            state = phase
            first = now
        }
        line.append((raw*1e9).toLong()).append(',').append(sdk).append(',').append(cost).append(' ')
        count++
    }
    fun flush() {
        if (count==0) return
        Log.i("TideRaw","state=$state firstNs=$first n=$count rawNs,sdkSec,workNs $line")
        line.setLength(0)
        count = 0
    }
}

/** 仅调试包。选定机位后仍保留真实头动。回放输入持拍位姿或正式面板操作。 */
class LaunchActivity : GameActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Variant.configure(intent?.getStringExtra("tide_view").orEmpty(),intent?.getStringExtra("tide_shot"))
        super.onCreate(savedInstanceState)
    }
}

internal object Variant {
    private var view = ""
    var shot: Framing? = null
        private set
    private var anchored: Pose? = null
    fun configure(scene: String, requested: String?) {
        view = scene
        shot = Framing.select(scene,requested)
        anchored = null
    }
    fun reset() = configure("",null)
    private var last = -1
    private val modes = setOf("serve","cloth","return","roof","match")
    private val enabled get() = view in modes
    private var begin = .0

    fun input(session: Session, real: Pose?, dt: Double): Pose? {
        if (!enabled || session.game.guided) return real
        if (view=="cloth") return controller(Pose(V(.98,.921,.203),
            Q.angle(UP,.17)*Q.angle(RIGHT,-.24)*Q.angle(BACK,-.62)))
        return serveGrip(session.game,begin,dt)
    }

    private fun controller(bat: Pose) = Pose(bat.p-bat.q.rotate(UP*.122),bat.q*Q.angle(BACK,-.48))

    fun serveGrip(game: Match, start: Double, dt: Double): Pose {
        val n = V(.0,.97,-5.45).unit()
        val returning = game.phase==Phase.BETWEEN
        val t = if (returning || game.phase==Phase.READY) .0 else game.time-start+dt
        // 抛球时让出视线，触球前已回到原击球直线。触球后逐渐收住，握柄留在端线外。
        val phase = t-.43056
        val side = ((-phase-.065)/.21).coerceIn(.0,1.0)
        val follow = (phase-.028).coerceIn(.0,.030)
        val stroke = phase.coerceIn(-.10,.028)+follow*(1-follow/.060)
        val target = V(.12+.19*side*side*(3-2*side),.985,1.52)-n*.027+V(.0,-1.58,-2.96)*stroke
        // 两球间以每秒一米收拍，避免下一球开始时的瞬移触发真实失追保护。
        val p = if (returning) game.player.p+(target-game.player.p).limit(dt) else target
        return controller(Pose(p,Q.facing(n)*Q.angle(BACK,.65)))
    }

    fun origin(head: Pose, seated: Boolean): Pose {
        shot?.let { lens ->
            return anchored ?: lens.align(head).also {
                anchored = it
                Log.i("TideCamera","shot=${lens.name.lowercase()} view=${view.ifEmpty { "normal" }} aligned=1")
            }
        }
        if (!enabled) return stageOrigin(head,seated)
        val (at,look) = when (view) {
            "cloth" -> V(1.21,1.079,.481) to V(.756,.838,.022)
            "return" -> V(.64,1.064,-1.61) to V(.28,.894,-.63)
            "roof" -> V(-2.29,1.38,2.14) to V(.49,1.86,-.1)
            else -> V(.0,1.51,1.93) to V(.0,.99,.33)
        }
        val offset = at-look
        val yaw = stageOrigin(head,false).q*Q.angle(UP,-atan2(offset.x,offset.z))
        return Pose(head.p-yaw.rotate(at),yaw)
    }

    fun start(session: Session) {
        if (!enabled) return
        last = -1
        val tracked = view=="serve" || view=="cloth"
        val mode = if (view=="return" || tracked) Mode.TARGET else Mode.SHORT
        session.start(Match(mode,Level.BEGINNER,if (tracked) Control.TRACKED else Control.PANEL,67),false)
    }

    fun frame(session: Session) {
        if (!enabled) return
        val g = session.game
        if (view=="cloth") return
        if (g.trials!=last) {
            last = g.trials
            Log.i("TideReplay","view=$view point=$last score=${g.score.player}/${g.score.cpu} longest=${g.longest}")
        }
        if (g.phase==Phase.READY && g.serveSide==PLAYER) {
            if (view=="serve") {
                begin = g.time
                g.toss()
            } else g.choose(if (view=="return") 1 else 0)
        }
        if (g.phase==Phase.LIVE && g.lastHit==PLAYER && !g.armed) g.choose(0)
        if (g.phase==Phase.READY && g.serveSide==CPU && !g.armed) g.choose(0)
    }
}
