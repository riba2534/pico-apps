package com.riba2534.skycoaster

import com.riba2534.skycoaster.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RideTest {
    private val t = Track()
    private fun checkLoop(thrill: Boolean, collect: Boolean, hz: Int) {
        val ride = Ride(t)
        if (thrill) ride.toggleMode()
        if (collect) ride.toggleChallenge()
        ride.start()
        val maxima = DoubleArray(7)
        var minSpeed = 100.0
        var prev = t.frame(0.0)
        var lastV = 0.0
        var minWater = 100.0
        var last = 0.0
        var frames = 0
        while (ride.moving && ++frames < hz*180) {
            ride.tick(1.0/hz,true,true,false)
            if (collect && abs(ride.gap)<.25) {
                assertTrue(ride.shoot() > 0)
                assertEquals(0,ride.shoot())
            }
            val f = t.frame(ride.renderDistance)
            val d = ride.renderDistance-last
            assertTrue(d >= -1e-8)
            if (d > .01) {
                val a = acos((prev.f dot f.f).coerceIn(-1.0,1.0))
                val omega = a*hz
                val values = listOf(a/d,omega,omega*ride.speed, abs(f.bank), abs(f.pitch),
                    (ride.renderedSpeed-lastV)*hz, (lastV-ride.renderedSpeed)*hz)
                values.forEachIndexed { i,v -> maxima[i] = max(v,maxima[i]) }
            }
            if (ride.s>10 && ride.s<t.length-15) minSpeed = min(minSpeed,ride.speed)
            minWater = min(minWater,f.at(0.0,-.65).y)
            prev = f; last = ride.renderDistance; lastV = ride.renderedSpeed
        }
        println("loop hz=$hz mode=${ride.mode} len=${t.length} time=${ride.elapsed} peak=${ride.peak} minV=$minSpeed minSpineY=$minWater max[k,omega,centripetal,roll,pitch,a,brake]=${maxima.toList()} score=${ride.score} hits=${ride.hits}")
        assertEquals(Phase.RESULT, ride.phase)
        assertEquals(if (collect) 12 else 0,ride.hits)
        assertTrue(maxima[0]<.03 && maxima[1]<.75 && maxima[2]<16)
        assertTrue(maxima[5]<7.1 && maxima[6]<6.2)
        assertTrue(minWater > 1.4 && minSpeed>2 && ride.peak <= ride.mode.limit+.05)
        ride.start()
        assertEquals(0,ride.score); assertEquals(0,ride.hits)
        assertEquals(0.0,ride.renderDistance,0.0)
    }
    @Test fun calmTour() = checkLoop(false,false,90)
    @Test fun fastHunt() = checkLoop(true,true,120)
    @Test fun lowFps() = checkLoop(false,true,30)
    @Test fun seamsAndWheels() {
        val zero = t.frame(0.0)
        val end = t.frame(t.length)
        assertTrue((zero.p-end.p).length() < 1e-7)
        assertTrue((zero.r dot end.r)>.99999999 && (zero.f dot end.f)>.99999999)
        var last = zero
        var gap = 0.0
        for (i in 0..(t.length*10).toInt()) {
            val s = i*.1
            val f = t.frame(s)
            assertTrue((f.u dot last.u)>.99998 && (f.r dot last.r)>.99998)
            assertTrue((f.attitude()*X-f.r).length() < 1e-6)
            assertTrue((f.attitude()*Y-f.u).length() < 1e-6)
            for (a in listOf(-Track.AXLE,Track.AXLE)) {
                val bogie = t.frame(s+a)
                gap = max(gap, (bogie.p-f.at(0.0,0.0,a)).length())
            }
            last = f
        }
        println("maximum axle swivel offset=$gap")
        assertTrue(gap<.011)
    }
    @Test fun freezeAndRearm() {
        val ride = Ride(t)
        ride.start()
        repeat(500) { ride.tick(.012,true,true,false) }
        for (i in 0..3) {
            val before = ride.renderDistance
            ride.tick(if (i==3) 3.0 else .015, i!=0, i!=1, i==2)
            assertEquals(Phase.PAUSED,ride.phase)
            ride.tick(.02,true,true,false)
            assertEquals(before,ride.renderDistance,0.0)
            ride.resume()
            ride.tick(.016,true,true,false)
            assertTrue(ride.renderDistance-before < .001)
        }
        ride.station()
        assertEquals(Phase.PLATFORM,ride.phase)
        assertEquals(0.0,ride.speed,0.0)
    }
    @Test fun resumedClockDoesNotConsumeThePausedInterval() {
        for(locking in listOf(true,false)) {
            val ride=Ride(t)
            ride.start()
            repeat(if(locking) 110 else 3000) { ride.tick(.01,true,true,false) }
            val phase=ride.phase
            val s=ride.renderDistance
            val restraint=ride.restraint
            val time=ride.elapsed
            ride.pause("test")
            ride.resume()
            ride.tick(12.0,true,true,false)
            assertEquals(phase,ride.phase)
            assertEquals(s,ride.renderDistance,0.0)
            assertEquals(restraint,ride.restraint,0.0)
            assertEquals(time,ride.elapsed,0.0)
            ride.tick(.32,true,true,false)
            assertEquals(Phase.PAUSED,ride.phase)
            for(i in 0..2) {
                ride.resume()
                ride.tick(.01,i!=0,i!=1,i==2)
                assertEquals(Phase.PAUSED,ride.phase)
            }
        }
    }
    @Test fun staleButtons() {
        val e = Edges()
        e.offer(0,1); e.offer(1,2); e.offer(0,3)
        assertEquals(1,e.consume(4)); assertEquals(0,e.consume(4))
        e.offer(8,6); assertEquals(0,e.consume(500_000_006))
        e.offer(8,600_000_000); assertEquals(0,e.consume(600_000_001))
        e.clear(); e.offer(4,30); assertEquals(0,e.consume(31))
    }

    @Test fun capSpikeAndRejectUnsafeChanges() {
        val ride=Ride(t)
        ride.start()
        repeat(4200) { ride.tick(.01,true,true,false) }
        val before=ride.renderDistance
        ride.tick(.275,true,true,false)
        assertTrue(ride.renderDistance-before in .0..(ride.mode.limit*.075+.001))
        ride.toggleMode(); ride.toggleChallenge()
        assertFalse(ride.challenge)
        assertEquals(Mode.CALM,ride.mode)
        ride.tick(Double.NaN,true,true,false)
        assertEquals(Phase.PAUSED,ride.phase)
        val frozen=ride.renderDistance
        repeat(200) { ride.tick(.01,true,true,false) }
        assertEquals(frozen,ride.renderDistance,0.0)
    }

    @Test fun comboExpiresAndCanRestart() {
        val ride=Ride(t)
        ride.toggleChallenge()
        ride.start()
        fun hit(points: Int) {
            while (ride.gap>.1 && ride.moving && ride.elapsed<100) ride.tick(.01,true,true,false)
            assertEquals(points,ride.shoot())
            assertEquals(0,ride.shoot())
        }
        hit(150)
        hit(160)
        assertEquals(2,ride.combo)
        while (ride.next<3 && ride.moving && ride.elapsed<80) ride.tick(.01,true,true,false)
        assertEquals("错过",ride.feedback)
        assertEquals(3,ride.next)
        assertEquals(0,ride.combo)
        assertEquals(310,ride.score)
        hit(150)
        assertEquals(460,ride.score)
        assertEquals(1,ride.combo)
        repeat(52) { ride.tick(.01,true,true,false) }
        assertEquals(0,ride.shoot())
        assertEquals("稍早了",ride.feedback)
        assertEquals(0,ride.combo)
        assertEquals(4,ride.next)
        println("ring rewards 150+160+miss+150, score=${ride.score} hits=${ride.hits} early combo=${ride.combo}")
    }
    @Test fun missedRingsAndRetry() {
        val ride=Ride(t)
        ride.toggleMode(); ride.toggleChallenge(); ride.start()
        repeat(1500) { ride.tick(.01,true,true,false) }
        assertEquals(1,ride.next)
        assertEquals(0,ride.shoot())
        while(ride.s<t.targets[1] && ride.elapsed<40) ride.tick(.01,true,true,false)
        assertEquals(150,ride.shoot())
        ride.pause("test")
        assertEquals(0,ride.shoot())
        ride.resume()
        repeat(14000) { ride.tick(.01,true,true,false) }
        assertEquals(Phase.RESULT,ride.phase)
        assertEquals(1,ride.hits); assertEquals(12,ride.next)
        ride.start()
        assertEquals(0,ride.next); assertEquals(0,ride.combo); assertEquals(0,ride.score)
        assertTrue(ride.challenge && ride.mode==Mode.THRILL)
    }

    @Test fun headsetAttitudeAndTrackSpacing() {
        val frames=List(1079) { t.frame(it.toDouble()) }
        var separation=Double.MAX_VALUE
        var rollRate=.0
        var pitchRate=.0
        frames.forEachIndexed { i,f ->
            for(j in 0 until i-14) if(t.length-(i-j)>14.0)
                separation=min(separation,(frames[j].p-f.p).length())
            val view=f.attitude(Mode.CALM.tilt,Mode.CALM.roll)
            assertEquals(.0,(view*X).y,1e-10)
            assertTrue(abs(f.bank*Mode.THRILL.roll)<.33)
            if(i>0) {
                rollRate=max(rollRate,abs(f.bank-frames[i-1].bank))
                pitchRate=max(pitchRate,abs(f.pitch-frames[i-1].pitch))
            }
        }
        println("minimum nonlocal spacing=$separation max bank and pitch rad/m=$rollRate $pitchRate")
        assertTrue(rollRate<.023 && pitchRate<.024 && separation>13)
    }
}
