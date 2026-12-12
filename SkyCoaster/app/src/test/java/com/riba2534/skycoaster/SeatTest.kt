package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.*
import com.riba2534.skycoaster.render.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SeatTest {
    private val t=Track()
    // Exact nearest face (including triangle edges), after inverse-transforming the eye.
    private class Surface(m: Mesh) {
        val v=Array(m.count) { i ->
            val k=i*m.stride
            V(m.data[k].toDouble(),m.data[k+1].toDouble(),m.data[k+2].toDouble())
        }
        val indices=m.indices.copyOf(m.size)
        fun blocks(eye: V,target: V): Boolean {
            val ray=target-eye
            for(i in indices.indices step 3) {
                val a=v[indices[i]]
                val u=v[indices[i+1]]-a
                val w=v[indices[i+2]]-a
                val c=ray cross w
                val det=u dot c
                if(abs(det)<1e-12) continue
                val r=eye-a
                val x=(r dot c)/det
                if(x !in .0..1.0) continue
                val h=r cross u
                val y=(ray dot h)/det
                if(y>=0 && x+y<=1 && (w dot h)/det in .0..1.0) return true
            }
            return false
        }
        fun distance(p: V): Double {
            var best=Double.MAX_VALUE
            fun edge(a: V,b: V) {
                val d=b-a
                val q=a+d*(((p-a) dot d)/(d dot d).coerceAtLeast(1e-15)).coerceIn(.0,1.0)-p
                best=min(best,q dot q)
            }
            for(i in indices.indices step 3) {
                val a=v[indices[i]];val b=v[indices[i+1]];val c=v[indices[i+2]]
                val n=(b-a) cross (c-a)
                val area=n dot n
                if(area<1e-20) continue
                val d=n dot (p-a)
                if(d*d>=best*area) continue
                if((n dot ((b-a) cross (p-a)))>=0 && (n dot ((c-b) cross (p-b)))>=0 &&
                    (n dot ((a-c) cross (p-c)))>=0) best=d*d/area
                else { edge(a,b);edge(b,c);edge(c,a) }
            }
            return sqrt(best)
        }
    }

    @Test fun lapBarSweep() {
        val seat=Surface(Train.cabin())
        val bolts=Surface(Train.hardware())
        val meter=Surface(Train.speedometer())
        val bar=Surface(Train.bar())
        val eye=Y*Track.EYE
        // The whole translation ball includes both eyes, head tilt about the neck and a lean.
        var nearest=Double.MAX_VALUE
        for(i in 0..120) {
            val rot=Train.restraintRotation(i/120.0)
            val p=rot.inverse()*(eye-Train.restraintOrigin(rot))
            val d=bar.distance(p)
            nearest=min(d,nearest)
            if(i==0 || i==120) println("bar step=$i eye distance=$d")
        }
        val seatGap=seat.distance(eye)
        val hardware=min(bolts.distance(eye),meter.distance(eye))
        println("nearest bar=$nearest seat/shell=$seatGap metal/dial=$hardware clearance after 20cm=${minOf(nearest,seatGap,hardware)-.2}")
        assertTrue(nearest>.53 && seatGap>.29 && hardware>.46)
    }

    @Test fun inspectionDoesNotMoveTheEye() {
        val anchor=V(.13,1.47,.72)
        for(i in 0..1078) for(mode in Mode.entries) for(deg in listOf(0,51)) {
            val f=t.frame(i.toDouble())
            val seat=SeatMap(f,mode,turn(Y,-.28)*turn(X,deg*PI/180),anchor)
            assertTrue((seat.translation+seat.rotation*seat.eye-anchor).length()<1e-9)
            val side=seat.rotation.inverse()*(X*.183)
            assertEquals(.183,side.length(),1e-10)
            val projected=seat.translation+seat.rotation*(seat.eye+side)
            assertTrue((projected-anchor-X*.183).length()<1e-9)
        }
    }

    @Test fun seatReferenceKeepsControlsAboveTheBar() {
        val cabin=listOf(Train.cabin(),Train.hardware(),Train.speedometer()).map { Surface(it) }
        val bar=Surface(Train.bar())
        val anchor=V(.16,1.52,-.11)
        val zero=turn(Y,.0)
        val down=turn(X,Math.toRadians(-51.0))
        val head=turn(Y,2.6)
        val look=head*(down*(-Z))
        assertNull(SeatReference.capture(anchor,-Y,zero))
        val regular=SeatReference.capture(anchor,look,zero)!!
        val debug=SeatReference.capture(anchor,look,down.inverse())!!
        assertTrue((regular.heading*(-Z)-head*(-Z)).length()<1e-10)
        // Looking back up puts the ticket centre within 18 degrees of the new forward.
        val toTicket=(regular.ticket-anchor).unit()
        assertTrue((toTicket dot (head*(-Z)))>cos(Math.toRadians(18.0)))
        assertTrue((toTicket dot look)<cos(Math.toRadians(45.0)))
        var blockedBefore=0
        var checks=0
        // Test both eyes, a 64 x 40 cm grid, two speeds, a 149-degree recenter and
        // representative lift, descent, bank, tunnel, water, approach and station poses.
        for(mark in listOf(0,75,133,189,261,315,386,530,655,740,844,990))
            for(mode in Mode.entries) for(eyeX in listOf(-.034,.034)) {
                val f=t.frame(t.distance(mark))
                val toCar=f.attitude().inverse()*f.attitude(mode.tilt,mode.roll)
                val eye=Y*Track.EYE+toCar*(X*eyeX)
                val pivot=Train.restraintRotation(if(mark==0) .0 else 1.0)
                val origin=Train.restraintOrigin(pivot)
                fun hit(dst: V)=cabin.any { it.blocks(eye,dst) } ||
                    bar.blocks(pivot.inverse()*(eye-origin),pivot.inverse()*(dst-origin))
                for(x in -1..1) for(y in -1..1) {
                    val local=V(x*.32,y*.20,.0)
                    fun target(panel: SeatReference,world: SeatReference): V {
                        val d=panel.ticket+panel.ticketRotation*local-anchor
                        return Y*Track.EYE+toCar*(world.heading.inverse()*d)
                    }
                    val aligned=target(regular,regular)
                    assertTrue((aligned-target(debug,debug)).length()<1e-9)
                    assertFalse("mark=$mark eye=$eyeX point=$local",hit(aligned))
                    if(hit(target(regular,debug))) blockedBefore++
                    checks++
                }
            }
        println("ticket sight lines=$checks former debug occlusion=$blockedBefore aligned occlusion=0")
        assertTrue(blockedBefore>0)
    }

    @Test fun noVisibleSectorCanBeDisabled() {
        // Every vertex of a block lies within its half arc length + 1 m. Include
        // sleeper width, rail radius and a conservative allowance for both eyes.
        val span=t.length/Way.SECTORS
        assertTrue(span/2+1.2<36)
        var transitions=0
        for(i in 0 until Way.SECTORS) {
            val center=t.frame((i+.5)*span).p
            var old=false
            for(k in 0..1078) {
                val frame=t.frame(k.toDouble())
                val eye=frame.at(.0,Track.EYE)
                val fwd=frame.attitude(.66,.0)*(-Z)
                val visible=Way.visible(center,eye,fwd)
                if(visible!=old) transitions++
                if(!visible) assertTrue(((center-eye) dot fwd)+36.1<0)
                old=visible
            }
        }
        println("visible-sector transitions on a forward lap=$transitions")
        assertTrue(transitions>16)
    }

    @Test fun inspectBehindAndLeanDuringTurns() {
        val span=t.length/Way.SECTORS
        val centers=List(Way.SECTORS) { i -> t.frame((i+.5)*span).p }
        var checks=0
        var culled=0
        for(k in 0..1078) for(mode in Mode.entries) {
            val frame=t.frame(k.toDouble())
            val body=frame.attitude(mode.tilt,mode.roll)
            for(yaw in -180..135 step 45) for(pitch in listOf(-51,0,35)) {
                val head=body*turn(Y,Math.toRadians(yaw.toDouble()))*turn(X,Math.toRadians(pitch.toDouble()))
                val fwd=head*(-Z)
                val eye=frame.at(.0,Track.EYE)+head*X*(.16*sin(.077*k))
                for(center in centers) {
                    checks++
                    if(Way.visible(center,eye,fwd)) continue
                    culled++
                    // A 36 m enclosing sphere must be behind both eyes, with margin even
                    // for an offset in the worst possible direction relative to the view.
                    val delta=center-eye
                    assertTrue((delta dot fwd)+36.05<0)
                    assertTrue((delta dot delta)>=4900)
                }
            }
        }
        println("two modes, yaw and pitch checks=$checks culled=$culled")
        assertTrue(culled>0)
    }
}
