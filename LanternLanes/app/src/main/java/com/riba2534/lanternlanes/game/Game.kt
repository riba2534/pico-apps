package com.riba2534.lanternlanes.game

import kotlin.math.*

enum class Phase { READY, HELD, ROLL, SWEEP, DONE }

class Game {
    val lane=Lane()
    private val swing=Swing()
    var match=Match(Mode.SOLO)
        private set
    var stage=Phase.READY
        private set
    var paused=false
        private set
    var seated=false
    var target=.0
    var hook=.0
    var gripHand=-1
        private set
    var hand: Hand?=null
        private set
    var shot: Shot?=null
        private set
    var note=""
        private set
    var timer=0.0
        private set
    var score=0
        private set
    var previous=0
        private set
    var serial=0
        private set
    private var debt=0.0

    init { lane.rack(match.rack) }

    /** 顶栏与选手行共用在途标记，实际记分仍等球瓶落定。 */
    internal fun showsAssisted(player: Int): Boolean {
        val recorded=if (match.training) match.trainingAssisted else match.cards[player].line.assisted
        return recorded || player==match.player && stage==Phase.ROLL && shot?.assist==true
    }

    fun restart(mode: Mode=match.mode) {
        match=Match(mode)
        lane.rack(match.rack)
        lane.impact=0.0
        paused=false
        stage=Phase.READY
        previous=0; score=0; timer=0.0; debt=0.0
        gripHand=-1; hand=null; shot=null; note=""
        swing.clear()
        serial++
    }

    fun pause(value: Boolean) {
        if (stage==Phase.HELD) cancel()
        paused=value
        debt=0.0
        serial++
    }

    fun cancel() {
        if (stage!=Phase.HELD) return
        swing.clear()
        hand=null; gripHand=-1
        stage=Phase.READY
        note="已放回球架，重新握住取球"
        serial++
    }

    /** 实际手柄和合成轨迹共用握把边沿、失踪、采样、释放以及辅助成绩判定。 */
    fun grip(side: Int, local: Hand?, time: Double, pressed: Boolean,
             edge: Boolean, assisted: Boolean=false) {
        if (paused) return
        if (stage==Phase.HELD && gripHand==side) {
            move(side,local,time)
            if (!pressed) release(side,assisted)
        } else if (edge && pressed && local!=null) grab(side,local,time)
    }

    fun grab(side: Int,h: Hand,time: Double): Boolean {
        if (paused || stage!=Phase.READY || !h.valid()) return false
        gripHand=side
        stage=Phase.HELD
        hand=h
        note=""
        swing.clear()
        swing.add(time,h)
        serial++
        return true
    }

    fun move(side: Int,h: Hand?,time: Double) {
        if (stage!=Phase.HELD || side!=gripHand) return
        if (h==null || !h.valid()) { cancel(); return }
        hand=h
        swing.add(time,h)
    }

    fun release(side: Int,assisted: Boolean=false) {
        if (stage!=Phase.HELD || side!=gripHand) return
        val s=swing.release(seated)
        if (s==null) cancel() else launch(if(assisted) s.copy(assist=true) else s)
    }

    fun assist(side: Int=-1) {
        if (!paused && stage==Phase.READY) {
            gripHand=side
            launch(Shot.aim(target,hook))
        }
    }

    private fun launch(s: Shot) {
        note=""
        shot=s
        lane.launch(s)
        timer=0.0
        stage=Phase.ROLL
        debt=0.0
        serial++
    }

    /** 间隔由调用者原样统计。模拟保留积欠，暂停和重置显式清空积欠。 */
    fun tick(dt: Double) {
        if (paused || stage!=Phase.ROLL && stage!=Phase.SWEEP || !dt.isFinite() || dt<=0) return
        debt+=dt
        var steps=0
        while (debt+1e-12>=STEP && steps++<60) {
            debt-=STEP
            timer+=STEP
            if (stage==Phase.ROLL) {
                lane.step()
                if (lane.finished) {
                    stage=Phase.SWEEP
                    timer=0.0
                    val player=match.player
                    match.settle(lane.remaining,shot!!.assist,lane.gutter)
                    previous=score
                    score=match.points
                    note=(if(match.cards.size==2) "选手 ${player+1}  " else "")+match.verdict+
                        if(shot!!.assist) " · 辅助" else " · 实投"
                    serial++
                }
            } else {
                if (timer>=.90 && timer-STEP<.90) {
                    if (match.renew) lane.rack(match.rack)
                    else for (p in lane.pins) p.active=p.standing
                }
                if (timer>=1.65) {
                    stage=if (match.over) Phase.DONE else Phase.READY
                    gripHand=-1; hand=null
                    debt=0.0
                    serial++
                    break
                }
            }
        }
    }
}

/** 网格实例矩阵同时供头显和回放读取。更新时只写变化的实体。 */
class Body(var mesh: String) {
    var enabled=true
    var x=0.0; var y=0.0; var z=0.0
    var sx=1.0; var sz=1.0
    var q=IDENTITY
    var dirty=true
    var moved=true
        private set
    var rotated=true
        private set
    var resized=true
        private set

    fun synced() {
        dirty=false
        moved=false
        rotated=false
        resized=false
    }

    fun enable(value: Boolean) {
        if (enabled==value) return
        enabled=value
        dirty=true
        // 隐藏期间不上传变换，重新显示时完整写回。
        if (value) { moved=true; rotated=true; resized=true }
    }
    fun set(x:Double,y:Double,z:Double,q:Rotation=IDENTITY,sx:Double=1.0,sz:Double=1.0) {
        enable(true)
        if (this.x!=x || this.y!=y || this.z!=z) {
            this.x=x; this.y=y; this.z=z
            moved=true
        }
        if (this.q!=q) { this.q=q; rotated=true }
        if (this.sx!=sx || this.sz!=sz) { this.sx=sx; this.sz=sz; resized=true }
        if (moved || rotated || resized) dirty=true
    }
    companion object { val IDENTITY=Rotation() }
}

class Rig {
    val ball=Body("pearl")
    val shadow=Body("shade")
    val pins=List(10){ Body("pin") }
    val footprints=List(10){ Body("shade") }
    val tiles=List(3){ Body("tile0") }
    val sweep=Body("sweep")
    val lift=Body("lift")
    val aim=Body("aim")
    val bodies=listOf(ball,sweep,lift,aim)+pins+tiles+footprints+shadow
    private var seen=-1
    private val resting=Rotation.y(-1.01)*Rotation.x(-.31)
    private val digits=Array(10) { "tile$it" }

    fun update(game: Game) {
        val stage=game.stage
        if (stage==Phase.READY && !game.paused) {
            aim.set(game.target*4.1/19.5,.005,-3.50)
        } else aim.enable(false)
        if (game.serial==seen && (game.paused || stage==Phase.READY || stage==Phase.DONE)) return
        seen=game.serial
        val time=game.timer
        val lane=game.lane
        val sweeping=stage==Phase.SWEEP
        val advance=if(sweeping) ((time-.24)/.61).coerceIn(0.0,1.0) else 0.0
        val drop=if(sweeping) min(time/.24,(1.56-time)/.35).coerceIn(0.0,1.0) else 0.0
        val height=.54-.465*drop
        val travel=if (time<1.21) advance else ((1.65-time)/.39).coerceIn(0.0,1.0)
        sweep.set(0.0,height,-18.36-1.76*travel)
        for(i in lane.pins.indices) {
            val p=lane.pins[i]
            val body=pins[i]
            val shade=footprints[i]
            if (!p.active) {
                if (p.dropping) body.set(p.baseX,p.lift+p.drop,p.baseZ,p.rotation())
                else body.enable(false)
                shade.enable(false)
                continue
            }
            val clearing=sweeping && time<.9 && !p.standing
            val raise=when {
                !sweeping -> 0.0
                time<.90 && p.standing -> min(1.0,time/.23)*.188
                time>=.90 -> .188*((1.54-time)/.34).coerceIn(0.0,1.0)
                else -> 0.0
            }
            val z=if (clearing) min(p.baseZ,sweep.z-.07) else p.baseZ
            val pitDrop=if (clearing && z< -19.99) 4.905*(time-.76).coerceAtLeast(.0).pow(2) else 0.0
            body.set(p.baseX,p.lift+raise-pitDrop,z,p.rotation())
            if (raise>.04 || z < -19.96) shade.enable(false)
            else {
                val fallen=p.angle>.08
                val direction=if (fallen) Rotation.y(atan2(p.ax,p.az)) else Body.IDENTITY
                shade.set(p.x,.002,p.z,direction,.094,.134+sin(p.angle)*.186)
            }
        }
        when (stage) {
            Phase.HELD -> game.hand!!.let { ball.set(it.x,it.y,it.z,it.q) }
            Phase.ROLL -> {
                if (lane.y< -.52) ball.enable(false)
                else ball.set(lane.x,lane.y,lane.z,Rotation.y(-lane.spin*time)*Rotation.x(lane.roll)*game.shot!!.start)
            }
            Phase.SWEEP -> {
                if (time<.91) ball.enable(false)
                else {
                    val t=((time-.91)/.69).coerceIn(0.0,1.0)
                    ball.set(.83,.833-.39*(1-t)*(1-t),.09,Rotation.x(-2.2*(1-t)*(1-t))*resting)
                }
            }
            else -> ball.set(.83,.833,.09,resting)
        }
        val tray=when(stage) {
            Phase.READY, Phase.DONE -> .741
            Phase.SWEEP -> if (ball.enabled) ball.y-.092 else .351
            else -> .351
        }
        lift.set(.83,tray,.09)
        if (stage==Phase.ROLL && ball.enabled && !lane.gutter && abs(ball.x)<.53 && ball.z> -19.94) {
            val spread=max(.0,lane.y-.108)
            shadow.set(ball.x,.003,ball.z-.046*spread,Body.IDENTITY,.165+.04*spread,.204+.06*spread)
        } else shadow.enable(false)
        var divisor=100
        for(i in tiles.indices) {
            val tile=tiles[i]
            val turn=if(sweeping) ((time-i*.074)/.41).coerceIn(0.0,1.0) else 1.0
            val digit=(if (turn<.5) game.previous else game.score)/divisor%10
            if (tile.mesh!=digits[digit]) { tile.mesh=digits[digit]; tile.dirty=true }
            val rotation=if(turn==1.0) Body.IDENTITY else Rotation.x((if(turn<.5) turn else turn-1)*PI)
            tile.set((i-1)*.225,.93,-18.26,rotation)
            divisor/=10
        }
    }
}
