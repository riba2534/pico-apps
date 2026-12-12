package com.riba2534.skycoaster

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.render.*
import java.nio.ByteBuffer
import kotlin.math.*

data class Panel(val phase: Phase=Phase.PLATFORM, val mode: Mode=Mode.CALM, val challenge: Boolean=false,
                 val shade: Boolean=true,val notice: String="",val speed: Int=0,val height: Int=0,
                 val score: Int=0,val best: Int=0,val hits: Int=0,val time: Int=0,val peak: Int=0,
                 val cue: String="",val ready: Boolean=false,val tracked: Boolean=false)

class Engine(context: Context) {
    internal val trial=if(BuildConfig.DEBUG) MeterTrial() else null
    val ride=Ride(Track())
    val sound=Sound(context)
    private val prefs=context.getSharedPreferences("summit",Context.MODE_PRIVATE)
    val hmd=HMDTrackingProvider()
    val pads=ControllerTrackingProvider()
    private val controls=RideInput(ride,::command)
    private val frames=if(BuildConfig.DEBUG) FrameLog() else null
    var ticket by mutableStateOf(Panel())
        private set
    var meter by mutableStateOf(Panel(phase=Phase.LOCKING))
        private set
    var haptic: ((HandControllerHapticType,HandController)->Unit)?=null
    var menu: Entity?=null
    var strip: Entity?=null
    @Volatile var scene: Renderer?=null
    @Volatile var focused=true
    @Volatile var active=true
    @Volatile var headTime=0L
    @Volatile private var padTime=0L
    private var padRequired=false
    private var lastTime=0L
    private var lastPanel=0L
    private var seat=SeatReference(V(.0,1.45,.0),turn(Y,.0))
    // Explicit instrumented build only. The headset remains free and unmodified.
    private val inspect=turn(X,Math.toRadians(BuildConfig.INSPECT_PITCH.toDouble()))
    private var centering=true
    private var visible: Boolean?=null
    private var lastJoint=0
    private var locked=false
    private var lastTrigger=0L
    @Volatile var overMeter=false
    @Volatile private var blockTriggerUntil=0L
    private val bestKey get()="record_${ride.mode.name}"
    private var best=prefs.getInt(bestKey,0)
    private var tracked=false
    private var prevTracked=false
    private var lastPose: V?=null
    private var stableSince=0L

    fun post(c: Command) {
        blockTriggerUntil=SystemClock.elapsedRealtimeNanos()+225_000_000L
        controls.post(c)
    }
    fun lostFocus() {
        controls.lostFocus()
        blockTriggerUntil=SystemClock.elapsedRealtimeNanos()+225_000_000L
        sound.pause()
    }

    fun input(c: ControllerActionData) {
        if(!active || !focused) return
        val l=c.left; val r=c.right
        val left=Edges.mask(l.xButtonPressed,l.yButtonPressed,l.thumbstickPressed,l.triggerPressed || l.triggerValue>.65f)
        val right=Edges.mask(r.aButtonPressed,r.bButtonPressed,r.thumbstickPressed,r.triggerPressed || r.triggerValue>.65f)
        val now=SystemClock.elapsedRealtimeNanos()
        padTime=now
        controls.offer(left,right,now)
    }

    private fun vibrate(level: Int,ms: Int) {
        if(SystemClock.elapsedRealtimeNanos()-padTime>Edges.TIMEOUT) return
        val pulse=HandControllerHapticType(level,140,ms)
        runCatching {
            haptic?.invoke(pulse,HandController.Left)
            haptic?.invoke(pulse,HandController.Right)
        }
    }
    private fun command(c: Command,pad: Boolean) {
        if(c==Command.FREEZE) { ride.pause("应用失焦"); return }
        if(c==Command.CENTER) { centering=true; return }
        if(!tracked || !active || !focused) return
        lastPanel=0L
        when(c) {
            Command.FREEZE,Command.CENTER -> return
            Command.GO -> {
                padRequired=pad
                if(ride.phase==Phase.PAUSED) ride.resume()
                else if(!ride.moving) {
                    lastJoint=0; locked=false
                    ride.start()
                    sound.resume()
                    sound.cue("chime",.35,.74)
                }
            }
            Command.PAUSE -> if(ride.moving) ride.pause("已暂停")
            Command.RESET -> if(!ride.moving) {
                ride.station(); sound.stop(); padRequired=false
            }
            Command.MODE -> { ride.toggleMode(); best=prefs.getInt(bestKey,0) }
            Command.SHADE -> ride.vignette=!ride.vignette
            Command.CHALLENGE -> ride.toggleChallenge()
            Command.SHOT -> if(ride.shoot()>0) {
                sound.cue("chime",.53,1+ride.combo*.035)
                vibrate(109,60)
            }
        }
    }

    @Volatile private var transitionStart=0L
    @Volatile private var awaiting: Phase?=null
    fun panelApplied(phase: Phase) {
        if(BuildConfig.DEBUG && awaiting==phase) {
            awaiting=null
            val delay=(SystemClock.elapsedRealtimeNanos()-transitionStart)/1000
            Log.i("Sky47","composed=$phase sinceUpdateUS=$delay")
        }
    }

    private val shutter=Shutter()
    private fun panels(f: Frame,now: Long,force: Boolean) {
        val show=!ride.moving
        val visibleBefore=visible
        if(force || visible==null) {
            menu?.place(seat.ticket,seat.ticketRotation)
            strip?.place(seat.meter,seat.meterRotation)
        }
        if(visible!=show) {
            visible=show
            overMeter=false
            menu?.enabled=show
            strip?.enabled=!show
        }
        val current=if(show) ticket else meter
        val edge=!show && shutter.changed(ride)
        if(now-lastPanel<105_000_000L && !force && current.phase==ride.phase && visibleBefore==show) {
            if(edge) meter=current.copy(ready=ride.canCapture,cue=shutter.label(ride),
                hits=ride.hits,score=ride.score)
            return
        }
        lastPanel=now
        if(show) {
            ticket=Panel(ride.phase,ride.mode,ride.challenge,ride.vignette,ride.reason,
                score=ride.score,best=best,hits=ride.hits,time=ride.elapsed.roundToInt(),
                peak=(ride.peak*3.6).roundToInt(),tracked=tracked)
            return
        }
        val hint=when {
            ride.phase==Phase.LOCKING -> "压杆锁定中"
            ride.braking -> "磁力制动"
            ride.lifting -> "链条爬升"
            f.mark<245 -> "云海俯冲"
            f.mark<516 -> "风岬回旋"
            f.mark<593 -> "暮光岩洞"
            f.mark<765 -> "碧湾掠水"
            else -> "松林返航"
        }
        meter=Panel(ride.phase,challenge=ride.challenge,notice=hint,
            speed=(ride.renderedSpeed*3.6).roundToInt(),height=f.p.y.roundToInt(),
            score=ride.score,hits=ride.hits,cue=shutter.label(ride),
            ready=if(ride.challenge) ride.canCapture else ride.ready)
    }

    fun update() {
        val renderer=scene ?: return
        val now=SystemClock.elapsedRealtimeNanos()
        val dt=if(lastTime==0L) .0 else (now-lastTime)*1e-9
        lastTime=now
        val pose=hmd.latestData?.hmdPose
        val p=pose?.position?.let { V(it.x.toDouble(),it.y.toDouble(),it.z.toDouble()) } ?: O
        val q=pose?.rotation?.let { Q(it.x.toDouble(),it.y.toDouble(),it.z.toDouble(),it.w.toDouble()) } ?: turn(Y,.0)
        val look=q*(-Z)
        val poseValid=now-headTime<350_000_000L && p.length().isFinite() &&
            (p.length()>.00031 || abs(q.w)<.9999) && look.length() in .99..1.01 &&
            q.w*q.w+q.x*q.x+q.y*q.y+q.z*q.z in .99..1.01
        val jump=lastPose?.let { (p-it).length()>.35 && dt<.05 } == true
        if(!poseValid || jump) stableSince=0L
        if(poseValid && stableSince==0L) stableSince=now
        if(jump && ride.phase==Phase.PLATFORM) centering=true
        lastPose=if(poseValid) p else null
        tracked=poseValid && now-stableSince>=180_000_000L
        if(tracked!=prevTracked) {
            if(BuildConfig.DEBUG) Log.i("Sky47","tracking=$tracked active=$active focused=$focused")
            prevTracked=tracked
            if(!tracked) controls.clearButtons()
        }
        val old=ride.phase
        val triggerAllowed=!overMeter && now>=blockTriggerUntil && now-lastTrigger>220_000_000L
        controls.dispatch(now,triggerAllowed,dt,padRequired && now-padTime>Edges.TIMEOUT)
        if(old!=ride.phase || !ride.moving) lastTrigger=now
        val recenter=if(centering && tracked) SeatReference.capture(p,look,inspect) else null
        if(recenter!=null) {
            seat=recenter
            centering=false; renderer.anchorDirty=true
        }
        val missing=padRequired && now-padTime>Edges.TIMEOUT
        ride.tick(dt,active && focused,tracked,missing)
        val trace=BuildConfig.DEBUG && old!=ride.phase
        val simulated=if(trace) SystemClock.elapsedRealtimeNanos() else 0L
        if(!active || !focused || !tracked || ride.phase==Phase.PAUSED) sound.pause() else sound.resume()
        val audio=if(trace) SystemClock.elapsedRealtimeNanos() else 0L
        if(ride.phase!=old) {
            if(BuildConfig.DEBUG) {
                Log.i("Sky47","phase=${ride.phase} reason=${ride.reason} s=${ride.s} time=${ride.elapsed} score=${ride.score} mode=${ride.mode}")
            }
            if(ride.phase==Phase.RESULT) {
                sound.cue("welcome")
                if(ride.challenge && ride.score>best) {
                    best=ride.score
                    prefs.edit().putInt(bestKey,best).apply()
                }
            }
        }
        if(ride.moving && !locked && ride.restraint>=1) {
            locked=true; sound.cue("latch"); vibrate(120,72)
        }
        val saved=if(BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
        val elapsed=if(old==Phase.PAUSED || !active || !focused || !tracked) .0 else min(dt,.08)
        val f=renderer.render(ride,seat.origin,seat.heading,if(tracked) p else seat.origin,
            if(tracked) q else seat.heading,elapsed)
        val rendered=if(BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
        val right=f.attitude(ride.mode.tilt,ride.mode.roll)*(seat.heading.inverse()*(q*X))
        if(ride.phase==Phase.MOVING) {
            val joint=(ride.renderDistance*Way.SECTORS*8/ride.track.length).toInt()
            if(joint!=lastJoint) {
                sound.cue("joint",.33,.75+ride.speed*.023,(right dot f.r)*if(joint%2==0) .32 else -.32)
                vibrate(22+(ride.speed*1.6).toInt(),18); lastJoint=joint
            }
        }
        val queued=sound.update(ride,f,right,elapsed)
        val mixed=if(BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
        val previousPanel=if(!BuildConfig.DEBUG) null else if(ride.moving) meter else ticket
        if(trace) { transitionStart=now; awaiting=ride.phase }
        panels(f,now,recenter!=null)
        if(BuildConfig.DEBUG) {
            if(lastPanel==now || trace || trial?.moved==true) trial?.sync(strip,seat,meter,ride.moving)
            val end=SystemClock.elapsedRealtimeNanos()
            val reused=previousPanel===(if(ride.moving) meter else ticket)
            if(trace) {
                if(reused) awaiting=null
                Log.i("Sky47","switch=$old->${ride.phase} us inputSim=${(simulated-now)/1000} " +
                    "audioGate=${(audio-simulated)/1000} eventsSave=${(saved-audio)/1000} " +
                    "scene=${(rendered-saved)/1000} mixQueue=${(mixed-rendered)/1000} " +
                    "panels=${(end-mixed)/1000} total=${(end-now)/1000} reused=$reused ${trial?.report()}")
            }
            if(dt>0) {
                val flags=(if(ride.phase==Phase.MOVING) 1 else 0) or (if(trace) 2 else 0) or
                    (if(lastPanel==now) 4 else 0) or (if(!reused) 8 else 0) or
                    (if(queued) 16 else 0) or (if(renderer.changedProperties) 32 else 0)
                frames?.push(dt,f,ride,renderer.activeRails,flags,
                    end-now,rendered-saved,mixed-rendered,end-mixed)
            }
        }
    }
}

class CoasterSystem : com.pico.spatial.core.ecs.System() {
    override fun update(context: SceneUpdateContext) { owner?.update() }
    companion object { @Volatile var owner: Engine?=null }
}

/** Unclamped monotonic update gaps, independent of physics time or compositor counters. */
private class FrameLog {
    private val times=IntArray(150)
    // One byte of flags and four big-endian microsecond counts. 3400 encoded characters.
    private val work=ByteBuffer.allocate(times.size*17)
    private var batch=0
    private var n=0
    fun push(delta: Double,f: Frame,r: Ride,rails: Int,flags: Int,
             total: Long,scene: Long,mix: Long,panel: Long) {
        // Unminified builds also retain uncalled methods in the DEX.
        if(!BuildConfig.DEBUG) return
        work.put(flags.toByte()).putInt((total/1000).toInt()).putInt((scene/1000).toInt())
            .putInt((mix/1000).toInt()).putInt((panel/1000).toInt())
        times[n++]=(delta*1e6).roundToInt()
        if(n==times.size) {
            Log.i("Sky47","batch=$batch framesUS mark=${f.mark.toInt()} phase=${r.phase} rails=$rails raw=${times.joinToString(",")}")
            Log.i("Sky47","batch=$batch workUS=${Base64.encodeToString(work.array(),Base64.NO_WRAP)}")
            batch++
            work.clear()
            n=0
        }
    }
}
