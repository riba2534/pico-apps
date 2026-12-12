package com.riba2534.lanternlanes

import android.content.Context
import androidx.compose.runtime.*
import androidx.core.content.edit
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.tracking.controller.*
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.lanternlanes.game.*
import kotlin.math.*

class LaneSystem : com.pico.spatial.core.ecs.System() {
    override fun update(context: SceneUpdateContext) {
        current?.update(context.deltaTime.toDouble())
    }
    companion object { @Volatile var current: Session?=null }
}

/** 回调侧存下按键边沿，采样时校验动作和姿态各自的时效。 */
internal class Pad(private val side: Int,private val stream: GripStream) {
    private var actionStamp=0.0
    private var poseStamp=0.0
    private var buttons=0
    private var edges=0
    private var edgeStamp=Double.NEGATIVE_INFINITY
    private var pose: Hand?=null
    private var stick=0.0
    var hand: Hand?=null
    var aim=false
    var pause=false
    var center=false
    var axis=0.0

    @Synchronized fun action(a: ControllerAction,now: Double) {
        val grip=if(buttons and 1==1) a.gripPressed || a.gripValue>.27f else a.gripPressed || a.gripValue>.62f
        val bits=(if(grip) 1 else 0) or (if(a.aButtonPressed || a.xButtonPressed) 2 else 0) or
            (if(a.bButtonPressed || a.yButtonPressed) 4 else 0) or (if(a.thumbstickPressed) 8 else 0)
        button(bits,a.thumbstickValue.x.toDouble(),now)
    }

    @Synchronized fun button(bits: Int,value: Double,now: Double) {
        if (now-edgeStamp>.17 || now-poseStamp>.12) edges=0
        val fresh=bits and buttons.inv()
        if (edges==0 && fresh!=0) edgeStamp=now
        edges=edges or fresh
        // 持球过程中按下辅助键，或按键与松握同帧，不得在失手后补发。
        if ((bits or buttons) and 1!=0) edges=edges and 2.inv()
        buttons=bits
        stream.button(side,bits and 1!=0,now)
        actionStamp=now
        stick=if (value.isFinite()) value else .0
    }

    @Synchronized fun track(p: ControllerPose?,now: Double) {
        if (p==null) { sample(null,now); return }
        val h=p.position
        val q=p.rotation
        sample(Hand(h.x.toDouble(),h.y.toDouble(),h.z.toDouble(),Rotation(
            q.x.toDouble(),q.y.toDouble(),q.z.toDouble(),q.w.toDouble()
        )),now)
    }

    @Synchronized fun sample(h: Hand?,now: Double) {
        poseStamp=now
        pose=h?.takeIf { it.valid() && it.y>.015 }
        if(pose==null) edges=0
        stream.pose(side,pose,now)
    }

    @Synchronized fun clear() {
        edges=0
        hand=null; pose=null
        aim=false; pause=false; center=false
        axis=.0; stick=.0
        actionStamp=Double.NEGATIVE_INFINITY
        poseStamp=Double.NEGATIVE_INFINITY
    }

    @Synchronized fun drain(now: Double) {
        hand=if(now-actionStamp<.17 && now-poseStamp<.12) pose else null
        val edge=if(hand!=null && now-edgeStamp<=.17) edges else 0
        pause=edge and 4!=0
        center=edge and 8!=0
        aim=edge and 2!=0 && !pause && !center
        axis=if(hand!=null && abs(stick)>.18) stick else .0
        edges=0
    }
}

internal fun seconds()=System.nanoTime()*1e-9

/** 物理步进不驱动整块操作台重绘。除比赛事件外，球在途时只需提示首次落沟。 */
internal class PanelEvents {
    private var serial=-1
    private var gutter=false

    fun changed(game: Game): Boolean {
        val inGutter=game.stage==Phase.ROLL && game.lane.gutter
        if (serial==game.serial && gutter==inGutter) return false
        serial=game.serial
        gutter=inGutter
        return true
    }
}

open class Session(context: Context) {
    internal open val playerTurn get()=true
    protected open val acceptsInput get()=true
    val game=Game()
    var world: World?=null
    var loading: Entity?=null
    var console: Entity?=null
    var progress by mutableIntStateOf(0)
    var revision by mutableIntStateOf(0)
    private val prefs=context.getSharedPreferences("lanes",Context.MODE_PRIVATE)
    var quiet by mutableStateOf(prefs.getBoolean("quiet",false))
        private set
    val audio=Audio(context)
    var haptic: ((HandControllerHapticType,HandController)->Unit)?=null
    private var resumed=true
    private var focused=true
    private var anchor: Anchor?=null
    @Volatile var head: Hand?=null
        private set
    private val grips=GripStream()
    private val pads=Array(2){ Pad(it,grips) }
    private var last=0.0
    private val panelEvents=PanelEvents()
    private var nextAim=.0
    private var tracking=0
    var inputLabel="面板可发球"
        private set

    init { game.seated=prefs.getBoolean("seated",false) }

    fun onHead(data: HMDTrackingData) {
        val p=data.hmdPose.position
        val q=data.hmdPose.rotation
        val h=Hand(p.x.toDouble(),p.y.toDouble(),p.z.toDouble(),Rotation(
            q.x.toDouble(),q.y.toDouble(),q.z.toDouble(),q.w.toDouble()))
        if (h.valid() && h.y in .3..2.6) head=h
    }

    @Synchronized fun onAction(data: ControllerActionData) {
        val now=seconds()
        pads[0].action(data.left,now)
        pads[1].action(data.right,now)
    }

    @Synchronized fun onPose(data: ControllerTrackingData) {
        val now=seconds()
        pads[0].track(data.left,now)
        pads[1].track(data.right,now)
    }

    @Synchronized private fun clearInputs() {
        grips.discard()
        for (pad in pads) pad.clear()
    }

    open fun recenter() {
        clearInputs()
        game.cancel()
        anchor=null
        last=.0
    }

    fun place(scene: World) {
        world=scene
        val pose=head
        // 等待首个真实姿态时仍能看见球道与操作台，不能把哨兵零姿态锁作校准值。
        calibrate(pose?:Hand(.0,1.45,.0))
        if (pose==null) anchor=null
    }

    private fun calibrate(position: Hand) {
        val eye=position.y
        val a=Anchor(position.x,position.z,position.q.yaw(),eye)
        anchor=a
        world?.anchor(a)
        console?.transform()?.apply {
            val dx=-1.14
            val dz=-1.51
            setPosition(vec(a.x+cos(a.yaw)*dx+sin(a.yaw)*dz,eye-.12,a.z-sin(a.yaw)*dx+cos(a.yaw)*dz))
            setQuaternion((a.q*Rotation.y(.62)*Rotation.x(-.055)).sdk())
        }
    }

    fun silence() {
        quiet=!quiet
        if(quiet) audio.quiet()
        prefs.edit { putBoolean("quiet",quiet) }
    }

    fun seat() {
        game.seated=!game.seated
        prefs.edit { putBoolean("seated",game.seated) }
        revision++
    }

    open fun lifecycle(active: Boolean=resumed,focus: Boolean=focused) {
        clearInputs()
        resumed=active
        focused=focus
        last=0.0
        if (!active || !focus) {
            if (world!=null) game.pause(true)
            audio.quiet()
        }
    }

    open fun toggle() {
        clearInputs()
        if (game.stage==Phase.DONE) restart(game.match.mode)
        else {
            game.pause(!game.paused)
            if (game.paused) audio.quiet()
        }
    }

    open fun restart(mode: Mode) {
        clearInputs()
        audio.quiet()
        game.restart(mode)
    }

    fun aim(delta: Double) {
        game.target=(game.target+delta).coerceIn(-.72,.72)
        revision++
    }

    fun turn(delta: Double) {
        game.hook=(game.hook+delta).coerceIn(-1.0,1.0)
        revision++
    }

    private fun key(aid: Boolean,mode: Mode)=mode.name+if(aid) "_aid" else "_live"
    fun record(aid: Boolean)=prefs.getInt(key(aid,game.match.mode),0)
    protected open fun save() {
        val m=game.match
        for(card in m.cards) {
            val assisted=if (m.training) m.trainingAssisted else card.assisted
            val pts=if (m.training) m.clears else card.score
            if (pts>record(assisted)) prefs.edit { putInt(key(assisted,m.mode),pts) }
        }
    }

    private val buzz: (Int,Int)->Unit={ level,duration ->
        if (game.gripHand>=0) haptic?.invoke(HandControllerHapticType(level,145,duration),
            if(game.gripHand==0) HandController.Left else HandController.Right)
    }

    @Synchronized private fun controls(now: Double): Double? {
        for(p in pads) p.drain(now)
        val flags=(if (pads[0].hand!=null) 1 else 0)+(if (pads[1].hand!=null) 2 else 0)
        if (flags!=tracking) {
            tracking=flags
            inputLabel=when (flags) { 1 -> "左手在线"; 2 -> "右手在线"; 3 -> "双手柄在线"; else -> "面板可发球" }
            revision++
        }
        if (pads.any { it.center }) { recenter(); return null }
        if (pads.any { it.pause }) { toggle(); return null }
        val a=anchor
        if (game.paused || !acceptsInput || a==null) {
            grips.discard()
            return null
        }
        val wasReady=game.stage==Phase.READY
        val released=grips.drain(game,a,now)
        for (i in pads.indices) {
            val pad=pads[i]
            if(wasReady && game.stage==Phase.READY) {
                if (pad.axis!=.0 && now>nextAim) {
                    aim(sign(pad.axis)*.03)
                    nextAim=now+.105
                }
                if(pad.aim) game.assist(i)
            }
        }
        return released
    }

    fun update(runtimeDt: Double) {
        val now=seconds()
        val dt=if (last>0) now-last else 0.0
        last=now
        val scene=world
        val h=head
        if (scene==null) {
            if (h!=null) {
                val yaw=h.q.yaw()
                loading?.transform()?.setPosition(vec(h.x-1.65*sin(yaw),h.y,h.z-1.65*cos(yaw)))
                    ?.setQuaternion(Rotation.y(yaw).sdk())
            }
            return
        }
        if (!focused || !resumed) return
        if (anchor==null && h!=null) calibrate(h)
        if (dt>.42) { clearInputs(); game.cancel() }
        val released=controls(now)
        advance(scene,now,dt,released,runtimeDt)
    }

    protected open fun advance(scene: World,now: Double,dt: Double,released: Double?,runtimeDt: Double) {
        game.tick(if (released==null) dt else (now-released).coerceIn(.0,dt))
        if (!game.paused && !quiet) audio.update(game,now,buzz)
        else game.lane.impact=0.0
        scene.sync(game)
        if (panelEvents.changed(game)) {
            if (game.stage==Phase.DONE) save()
            revision++
        }
    }
}
