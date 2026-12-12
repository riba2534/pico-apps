package com.riba2534.tidepong

import java.util.Random
import kotlin.math.*

const val PLAYER = 1
const val CPU = -1

enum class Mode(val label: String, val goal: Int) {
    SHORT("五分",5), STANDARD("十一分",11), TARGET("落点",0), RALLY("连续",0);
    fun next() = entries[(ordinal+1)%entries.size]
}
enum class Level(val label: String, val latency: Double, val reach: Double, val speed: Double, val fault: Double) {
    BEGINNER("入门",.205,.50,2.65,.24),
    CLUB("进阶",.14,.68,3.85,.11),
    EXPERT("高手",.085,.81,5.0,.035);
    fun next() = entries[(ordinal+1)%entries.size]
}
enum class Control(val label: String) {
    TRACKED("手柄"), SEATED("坐姿辅助"), PANEL("面板辅助");
    fun next() = entries[(ordinal+1)%entries.size]
}
enum class Phase { READY, TOSS, LIVE, BETWEEN, FINISHED }

class Score(private val goal: Int, private val first: Int = PLAYER) {
    var player = 0
        private set
    var cpu = 0
        private set
    val deuce get() = goal>0 && min(player,cpu)>=goal-1
    val server: Int get() {
        val turns = if (deuce) goal-1+player+cpu-2*(goal-1) else (player+cpu)/2
        return if (turns%2==0) first else -first
    }
    val over get() = goal>0 && max(player,cpu)>=goal && abs(player-cpu)>=2
    fun award(side: Int) {
        if (!over) {
            if (side==PLAYER) player++ else cpu++
        }
    }
}

/** 从当前状态预测反弹并规划一次有速度上限的挥拍，球的速度只能由实际碰撞改变。 */
class Striker(private val side: Int) {
    // 自动挥拍横握，让拍柄随拍面一起越过台沿。只影响电脑和面板搭档。
    private val roll = Q.angle(BACK,1.24*side)
    private val rest = Pose(V(.18*side,1.04,1.57*side),Q.angle(BACK,1.27*side))
    var pose = rest
        private set
    private var goal = rest
    private var velocity = ZERO
    private var due = -1.0
    private var start = .0
    private var pace = .0
    private val forecast = Ball()

    fun reset() {
        pose = rest
        due = -1.0
    }

    fun serve(ball: Ball, time: Double, aim: Double, speed: Double) {
        forecast.reset(ball.p,ball.v)
        repeat(155) { forecast.step(STEP) }
        val out = V((aim-forecast.p.x)*1.03,-1.12,-side*speed)
        prepare(forecast.p,forecast.v,forecast.spin,out,time,time+155*STEP,4.2)
    }

    fun receive(ball: Ball, time: Double, level: Level, random: Random, aim: Double, easy: Boolean) {
        due = -1.0
        forecast.reset(ball.p,ball.v)
        forecast.spin = ball.spin
        var bounced = false
        var valid = true
        forecast.onImpact = { kind, _ ->
            if (kind == Hit.TABLE && forecast.p.z*side>0 && !bounced) bounced = true else valid = false
        }
        val wanted = if (easy) 1.23 else 1.12+random.nextDouble()*.26
        for (i in 1..460) {
            forecast.step(STEP)
            if (!valid) return
            if (!bounced) continue
            if (forecast.p.z*side < wanted && !(forecast.p.y<.875 && forecast.v.y<-.35)) continue
            val p = forecast.p
            if (abs(p.x) > (if (easy) .86 else level.reach) || p.y>1.64 || p.z*side<.48) return
            val error = !easy && random.nextDouble() < level.fault
            val z = -(if (easy) .93 else .73+random.nextDouble()*.36)*side
            val speed = if (easy) 4.45 else 4.15+level.ordinal*.47+random.nextDouble()*.53
            val flight = abs(p.z-z)/speed*1.115
            val targetX = if (error) (if (p.x < 0) .99 else -.99) else aim
            val out = V((targetX-p.x)*1.11/flight, (.78-p.y)*1.11/flight+5.13*flight,-side*speed)
            prepare(p,forecast.v,forecast.spin,out,time+(if (easy) .043 else level.latency),
                time+i*STEP,if (easy) 5.1 else level.speed)
            return
        }
    }

    private fun prepare(p: V, incoming: V, spin: V, outgoing: V, begin: Double, at: Double, speed: Double) {
        val n = (outgoing-incoming).unit()
        val normalSpeed = incoming.dot(n)+(outgoing-incoming).length()/(1+RUBBER)
        val slip = incoming-spin.cross(n)*RADIUS
        velocity = (n*normalSpeed+(slip-n*slip.dot(n))).limit(4.9)
        goal = Pose(p-n*(RADIUS+HALF),Q.facing(n)*roll)
        start = begin
        due = at
        pace = speed
    }

    fun update(time: Double): Pose {
        val old = pose
        val goalPose: Pose
        val maxSpeed: Double
        if (time > due+.085) {
            goalPose = rest
            maxSpeed = 1.8
        } else if (time < start) {
            return old
        } else {
            goalPose = Pose(goal.p+velocity*max(-.052,time-due),goal.q)
            maxSpeed = if (time<due-.052) pace else max(pace,velocity.length())
        }
        if (old==goalPose) return old
        val move = goalPose.p-old.p
        val q = old.q.slerp(goalPose.q,
            min(1.0,13*STEP/max(.0001,2*acos(abs(old.q.dot(goalPose.q)).coerceAtMost(1.0)))))
        val p = old.p+move.limit(maxSpeed*STEP)
        // 每个物理子步限制真实击球姿态。包络包括 182 mm 柄、外扩握肩和双面胶皮。
        val downward = .182*q.rotate(UP).y+.022
        val floor = HEIGHT+max(.080,downward)+.002
        pose = Pose(V(p.x,max(p.y,floor),side*max(.21,p.z*side)),q)
        return pose
    }
}

class Match(
    val mode: Mode, val level: Level, val control: Control,
    seed: Long = System.nanoTime(), first: Int = PLAYER,
) {
    val ball = Ball()
    val score = Score(mode.goal,first)
    val opponent = Striker(CPU)
    val partner = Striker(PLAYER)
    val guided get() = control==Control.PANEL
    val serveSide get() = when (mode) {
        Mode.TARGET -> PLAYER
        Mode.RALLY -> CPU
        else -> score.server
    }
    var phase = Phase.READY
        private set
    var time = .0
        private set
    var streak = 0
        private set
    var longest = 0
        private set
    var marks = 0
        private set
    var trials = 0
        private set
    var target = V(.32,.761,-.95)
        private set
    var aim = 0
        private set
    var armed = false
        private set
    var landing = ZERO
        private set
    var landedAt = -1.0
        private set
    var message = ""
        private set
    var player = Pose(V(.25,1.09,1.54))
        private set
    var readyBall = V(.12,1.0,1.52)
    var onSound: (Hit,V,Double) -> Unit = { _,_,_ -> }
    var onFinish: () -> Unit = {}
    var lastHit = 0
        private set
    var received = false
        private set
    var needHome = false
        private set
    private var service = true
    private var clipped = false
    private var stateTime = .0
    private var serveTime = .0
    private var remainder = .0
    private var prev: Pose? = null
    private var plan = false
    private var held = false
    private val rng = Random(seed)
    val trail = arrayOfNulls<V>(6)
    private var trailTick = 0

    init {
        ball.onImpact = ::impact
        prepare()
    }

    fun sync(pose: Pose?) {
        prev = pose
        if (pose != null && !guided) player = pose
        remainder = .0
    }

    fun hold(value: Boolean) {
        held = value
        sync(null)
    }

    private fun prepare() {
        phase = Phase.READY
        stateTime = time
        streak = 0
        lastHit = 0
        service = true
        clipped = false
        received = false
        needHome = true
        plan = false
        armed = false
        opponent.reset()
        partner.reset()
        trail.fill(null)
        ball.reset(location(),ZERO)
    }

    private fun location() = if (serveSide==PLAYER) readyBall else V(-.14,1.0,-1.52)

    /** 面板一次操作只安排下一拍。等本方落台以后再按仍有可能来不及。 */
    fun choose(direction: Int) {
        if (!guided || phase==Phase.FINISHED || phase==Phase.BETWEEN) return
        aim = direction.coerceIn(-1,1)
        if (phase==Phase.READY && serveSide==PLAYER) {
            toss()
        } else {
            armed = true
            if (lastHit==CPU && !needHome && !received) plan = true
        }
    }

    fun toss(at: V = location()) {
        if (phase!=Phase.READY || held) return
        val origin = if (serveSide==CPU) location() else V(at.x.coerceIn(-.48,.48),at.y.coerceIn(.95,1.24),at.z.coerceIn(1.42,1.73))
        ball.reset(origin,UP*2.11)
        phase = Phase.TOSS
        serveTime = time
        message = ""
        if (serveSide==CPU || guided) {
            val x = if (serveSide==CPU) aimAtPlayer() else aim*.68
            val speed = if (mode==Mode.TARGET) 5.9 else 5.32+rng.nextDouble()*.22
            (if (serveSide==CPU) opponent else partner).serve(ball,time,x,speed)
        }
    }

    private fun aimAtPlayer(): Double {
        val spread = if (control==Control.SEATED || mode==Mode.RALLY) .12 else .24+level.ordinal*.13
        return (rng.nextDouble()*2-1)*spread
    }

    private fun impact(hit: Hit, force: Double) {
        if (phase!=Phase.TOSS && phase!=Phase.LIVE) return
        onSound(hit,ball.p,force)
        when (hit) {
            Hit.NEAR, Hit.FAR -> {
                val hand = if (hit==Hit.NEAR) PLAYER else CPU
                if (phase==Phase.TOSS) {
                    if (hand!=serveSide || ball.v.length()<.1 || time-serveTime<.215 || ball.p.z*hand<END || ball.p.y<HEIGHT) {
                        finish(-hand,"发球须等球下落，在端线外击球")
                        return
                    }
                    phase = Phase.LIVE
                } else {
                    if (lastHit==hand || !received) {
                        finish(-hand,if (lastHit==hand) "连击" else "未落台就接球")
                        return
                    }
                    service = false
                }
                lastHit = hand
                received = false
                stateTime = time
                plan = !needHome
            }
            Hit.NET -> {
                if (service) clipped = true
                if (lastHit==0) finish(-serveSide,"抛球失误")
            }
            Hit.POST -> finish(if (received) lastHit else -lastHit,"碰网柱")
            Hit.TABLE -> {
                landing = V(ball.p.x,.762,ball.p.z)
                landedAt = time
                val side = if (ball.p.z >= 0) PLAYER else CPU
                when {
                    lastHit==0 -> finish(-serveSide,"抛球后漏击")
                    needHome -> {
                        if (side!=lastHit) finish(-lastHit,"发球须先落己方台")
                        else {
                            needHome = false
                            plan = true
                        }
                    }
                    received -> finish(lastHit,"二跳")
                    side==lastHit -> finish(-lastHit,"未过网")
                    service && clipped -> finish(0,"擦网重发")
                    else -> {
                        received = true
                        streak++
                        longest = max(longest,streak)
                        if (mode==Mode.TARGET && lastHit==PLAYER) {
                            val dx = target.x-ball.p.x
                            val dz = target.z-ball.p.z
                            val ok = dx*dx+dz*dz <= .184*.184
                            if (ok) marks++
                            finish(if (ok) PLAYER else CPU,if (ok) "命中圆区" else "落在圈外")
                        }
                    }
                }
            }
            Hit.SIDE, Hit.FLOOR -> out(if (hit==Hit.SIDE) "击中侧面" else "落地")
        }
    }

    private fun out(reason: String) {
        finish(when {
            lastHit==0 -> -serveSide
            received -> lastHit
            else -> -lastHit
        },reason)
    }

    private fun finish(winner: Int, reason: String) {
        if (phase==Phase.FINISHED || phase==Phase.BETWEEN) return
        val points = mode.goal>0
        message = when {
            winner==0 || !points -> reason
            winner==PLAYER -> "你得分 · $reason"
            else -> "对手得分 · $reason"
        }
        if (winner!=0) {
            trials++
            if (points) score.award(winner)
            if (mode==Mode.TARGET) {
                val side = if (trials%2==0) 1 else -1
                target = V(side*(.18+rng.nextDouble()*.21),.761,-.56-rng.nextDouble()*.42)
            }
        }
        stateTime = time
        phase = if (score.over || (mode==Mode.TARGET && trials==10)) Phase.FINISHED else Phase.BETWEEN
        if (phase==Phase.FINISHED) onFinish()
    }

    /** 整段输入被分配到固定模拟时间点；暂停、重定位和失追走 sync，不跨越断档扫拍。 */
    fun frame(seconds: Double, input: Pose) {
        if (held || seconds<=0 || !seconds.isFinite() || phase==Phase.FINISHED) return
        require(seconds<=.5) { "暂停后应先重置跟踪" }
        if (prev==null && !guided) player = input
        val begin = prev ?: input
        var sample = STEP-remainder
        while (sample <= seconds+1e-10 && phase!=Phase.FINISHED) {
            tick(begin.blend(input,sample/seconds))
            sample += STEP
        }
        remainder = if (phase==Phase.FINISHED) .0 else (seconds+STEP-sample).coerceIn(.0,STEP)
        prev = input
    }

    private fun tick(input: Pose) {
        time += STEP
        val old = player
        val other = opponent.pose
        player = if (guided) partner.update(time) else input
        val cpu = opponent.update(time)
        when (phase) {
            Phase.READY -> {
                ball.p = location()
                if (serveSide==CPU && time-stateTime>1.1) toss()
            }
            Phase.TOSS, Phase.LIVE -> {
                val near = if (ball.p.z > .12) Swing(old,player,STEP) else null
                val far = if (ball.p.z < -.12 && mode!=Mode.TARGET) Swing(other,cpu,STEP) else null
                ball.step(STEP,near,far)
                if (phase==Phase.BETWEEN || phase==Phase.FINISHED) return
                if (plan) {
                    plan = false
                    if (lastHit==PLAYER && mode!=Mode.TARGET) {
                        opponent.receive(ball,time,level,rng,aimAtPlayer(),mode==Mode.RALLY)
                    } else if (lastHit==CPU && guided && armed) {
                        partner.receive(ball,time,level,rng,aim*.43,true)
                        armed = false
                    }
                }
                if (++trailTick%5==0) {
                    for (i in trail.lastIndex downTo 1) trail[i] = trail[i-1]
                    trail[0] = ball.p
                }
                if (abs(ball.p.z)>2.38 || abs(ball.p.x)>1.78 || time-max(serveTime,stateTime)>3.5) out("出台")
            }
            Phase.BETWEEN -> if (time-stateTime > 1.28) prepare()
            Phase.FINISHED -> Unit
        }
    }
}
