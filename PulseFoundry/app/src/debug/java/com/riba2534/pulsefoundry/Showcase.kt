package com.riba2534.pulsefoundry

import kotlin.math.*

/** Debug only. Reconstruct both 120 Hz pose streams even after a missed update. */
class Showcase(private val crossed: Boolean=false) {
    private var at=0L
    private val input=Input()
    private val poses=arrayOfNulls<Pose>(2)
    private var lastSource: Session?=null
    private val lanes=Array(2) { ArrayList<Note>() }
    private val next=IntArray(2)

    private fun prepare(session: Session) {
        lastSource=session
        input.clear()
        poses.fill(null)
        at=0L
        next.fill(0)
        lanes.forEach { it.clear() }
        val notes=session.take.chart.notes
        var i=0
        while(i<notes.size) {
            val first=notes[i++]
            val second=notes.getOrNull(i)
            if(second!=null && second.frame==first.frame) {
                val left=if((session.pads[first.pad].center.x<session.pads[second.pad].center.x) != crossed) 0 else 1
                lanes[left].add(first)
                lanes[1-left].add(second)
                i++
            } else {
                val single=session.take.setup.single
                val left=if(single) session.take.setup.left else session.pads[first.pad].center.x<0f
                val side=if(left) 0 else 1
                val gap=first.frame-(lanes[side].lastOrNull()?.frame ?: 0L)
                lanes[if(!single && gap<156*MS) 1-side else side].add(first)
            }
        }
        session.take.assisted=true
    }

    private fun position(pad: Pad, dt: Float): P {
        val target=pad.target()
        val d=(abs(dt-9f)-9f)*.0023f
        return target+pad.normal*(pad.surface(target)+d)
    }

    fun tick(session: Session, head: Long) {
        if(!session.running) return
        if(lastSource!==session) prepare(session)
        while(at<=head) {
            for(i in 0..1) {
                val lane=lanes[i]
                if(lane.isEmpty()) continue
                while(next[i]<lane.size && at>lane[next[i]].frame+60*MS) next[i]++
                val prev=lane.getOrNull(next[i]-1)
                val nextNote=lane.getOrNull(next[i])
                val tip=when {
                    nextNote==null -> position(session.pads[checkNotNull(prev).pad],60f)
                    at>=nextNote.frame-60*MS || prev==null ->
                        position(session.pads[nextNote.pad],max(-60f,(at-nextNote.frame).toFloat()/MS))
                    else -> {
                        val u=(at-prev.frame-60*MS).toFloat()/(nextNote.frame-prev.frame-120*MS)
                        val blend=u*u*(3-2*u)
                        val a=position(session.pads[prev.pad],60f)
                        val b=position(session.pads[nextNote.pad],-60f)
                        a+(b-a)*blend+P(0f,sin(u*PI.toFloat())*.079f,0f)
                    }
                }
                val x=(if(i==0) -1 else 1)*if(crossed) .168f else .028f
                val y=if(crossed && i==1) .112f else .087f
                val z=sqrt(.277f*.277f-x*x-y*y)
                poses[i]=Pose(tip+P(x,y,z),tip)
            }
            input.samples(poses[0],poses[1],1_000_000_000L+at*1_000_000_000L/RATE,at,session)
            at+=RATE/120
        }
    }
}

internal fun camera(index: Int): P = when(index) {
    1 -> P(.46f,.11f,.73f)
    2 -> P(-.118f,-.31f,-.048f)
    3 -> P(.343f,-.142f,-.245f)
    4 -> P(-.8f,.21f,-1.48f)
    else -> P.ZERO
}
