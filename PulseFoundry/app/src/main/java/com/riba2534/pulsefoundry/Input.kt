package com.riba2534.pulsefoundry

import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingData
import kotlin.math.atan2

data class Anchor(val eye: P,val angle: Float) {
    fun local(p: P)=(p-eye).yaw(-angle)
    fun world(p: P)=eye+p.yaw(angle)
}

private fun direction(x: Float,y: Float,z: Float,w: Float)=
    P(-2*(x*z+y*w),2*(x*w-y*z),2*(x*x+y*y)-1)

fun HMDTrackingData.anchor(): Anchor? {
    val p=hmdPose.position
    val q=hmdPose.rotation
    val eye=P(p.x,p.y,p.z)
    val f=direction(q.x,q.y,q.z,q.w)
    if(!eye.finite() || !f.finite() || f.x*f.x+f.z*f.z<.04f) return null
    if(eye.norm2()<1e-7f && q.w==1f) return null
    return Anchor(eye,atan2(-f.x,-f.z))
}

private fun ControllerPose.convert(anchor: Anchor): Pose? {
    val p=P(position.x,position.y,position.z)
    val q=rotation
    val f=direction(q.x,q.y,q.z,q.w)
    if(!p.finite() || !f.finite() || f.norm2() !in .85f..1.15f || p.norm2()<1e-7f) return null
    val grip=anchor.local(p)
    return Pose(grip,grip+f.yaw(-anchor.angle)*.277f)
}

/** Resolve the physical stroke on the sensor callback, independently of ECS update rate.
 * Only the compact state snapshot is shared with the rendering thread. */
class Input {
    private val seen=LongArray(2)
    private var expected=0
    @Volatile private var required=0
    private var present=0
    private var packetNs=0L
    val awaiting get()=required!=0
    @Volatile var lastSeen=0L
        private set

    @Synchronized fun clear(keepRequired: Boolean=false) {
        seen.fill(0)
        expected=0
        lastSeen=0L
        if(!keepRequired) required=0
        present=0
        packetNs=0L
    }

    @Synchronized fun pause(now: Long) {
        // expected only includes controllers used in this take, after the single-hand filter.
        required=expected
        clear(keepRequired=true)
        packetNs=now
    }

    @Synchronized fun ready(now: Long): Boolean =
        required==0 || (present and required==required && now-packetNs in 0L..SWEEP_NS)

    @Synchronized fun resume(now: Long): Boolean {
        if(!ready(now)) return false
        expected=required
        for(i in 0..1) if(expected and (1 shl i)!=0) seen[i]=packetNs
        if(expected!=0) lastSeen=packetNs
        required=0
        return true
    }

    fun offer(data: ControllerTrackingData, anchor: Anchor, now: Long, head: Long, game: Session) {
        samples(data.left?.convert(anchor),data.right?.convert(anchor),now,head,game)
    }

    @Synchronized fun samples(left: Pose?, right: Pose?, now: Long, head: Long, game: Session) {
        val config=game.take.setup
        synchronized(game) {
            if(!game.running) {
                // Paused poses establish presence only. They never arm a stroke.
                if(required!=0 && now>packetNs) {
                    present=(if(left!=null) 1 else 0) or (if(right!=null) 2 else 0)
                    packetNs=now
                }
                return
            }
            var leftHit: Strike?=null
            var rightHit: Strike?=null
            for(i in 0..1) {
                val pose=if(i==0) left else right
                if(pose==null) {
                    game.lose(i)
                    continue
                }
                if(config.single && i!=(if(config.left) 0 else 1)) continue
                seen[i]=now
                lastSeen=now
                expected=expected or (1 shl i)
                val hit=game.sweep(i,pose,now,head)
                if(i==0) leftHit=hit else rightHit=hit
            }
            // Resolving a stroke advances the miss cursor. Interpolate both crossings first
            // so a late left tip cannot expire a right-hand note that was still in time.
            if(leftHit!=null && rightHit!=null && rightHit.frame<leftHit.frame) {
                game.commit(rightHit)
                game.commit(leftHit)
            } else {
                if(leftHit!=null) game.commit(leftHit)
                if(rightHit!=null) game.commit(rightHit)
            }
        }
    }

    @Synchronized fun connected(game: Session, now: Long): Boolean {
        var both=true
        for(i in 0..1) {
            if(expected and (1 shl i)!=0 && now-seen[i]>460_000_000L) {
                synchronized(game) { game.lose(i) }
                both=false
            }
        }
        return both
    }
}
