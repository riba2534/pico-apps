package com.riba2534.lanternlanes

import com.riba2534.lanternlanes.game.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class ReplayTest {
    private val rates=listOf(30,45,60,72,90,120)

    // 按相同的米制轨迹逐帧输入位姿。最后 133 毫秒与调试入口的合成摆臂重合。
    private fun swing(g: Game,hz: Int,x: Double=.072,speed: Double=7.1,side: Int=1) {
        for(i in 0..hz/5) {
            val t=i.toDouble()/hz
            val d=(hz/5-i).toDouble()/hz*(speed-3.1)/2.05
            val hand=Hand(x-d*x*.032/.095,.73,.6+d)
            g.grip(side,hand,t,i<hz/5,i==0)
        }
        assertEquals(Phase.ROLL,g.stage)
        assertEquals(speed,g.shot!!.speed,1e-8)
    }

    private fun settle(g: Game,hz: Int) {
        for(i in 1..hz*10) {
            g.tick(1.0/hz)
            if(g.stage==Phase.READY || g.stage==Phase.DONE) return
        }
        fail("未完成回球")
    }

    @Test fun guideStaysOnFloorAndDisappearsWhilePlaying() {
        val g=Game()
        val rig=Rig()
        g.target=.36
        rig.update(g)
        assertTrue(rig.aim.enabled && rig.aim.y<.01 && rig.aim.x>0)
        g.assist()
        repeat(500) {
            g.tick(1.0/90)
            rig.update(g)
            if(g.stage!=Phase.READY) assertFalse(rig.aim.enabled)
        }
        assertEquals(.741,rig.lift.y,1e-8)
    }

    @Test fun completeDuoMatchWithoutHandoffOnFirstMiss() {
        for(hz in rates) {
            val g=Game()
            g.restart(Mode.DUO)
            g.target=-.72
            repeat(10) {
                assertEquals(0,g.match.player)
                g.assist()
                settle(g,hz)
                assertEquals(0,g.match.player)
                g.assist()
                settle(g,hz)
                repeat(if(it==9) 3 else 1) {
                    assertEquals(1,g.match.player)
                    swing(g,hz)
                    settle(g,hz)
                }
            }
            assertTrue(g.match.over)
            assertEquals(listOf(0,300),g.match.cards.map { it.score })
            assertEquals(listOf(true,false),g.match.cards.map { it.assisted })
            println("双人整局 $hz Hz，0 比 300，选手二保留第十格两次额外投球")
        }
    }

    @Test fun perfectWithPhysicalChainAtSixRates() {
        for(hz in rates) {
            val g=Game()
            repeat(12) {
                swing(g,hz,side=it%2)
                repeat(8*hz) { if(g.stage==Phase.ROLL) g.tick(1.0/hz) }
                assertEquals(Phase.SWEEP,g.stage)
                assertTrue("$hz ${g.lane.remaining}",g.lane.pinContacts>=3)
                assertEquals("$hz",0,g.lane.remaining)
                settle(g,hz)
                assertEquals(FULL,g.lane.remaining)
            }
            assertFalse(g.match.card.assisted)
            assertEquals(300,g.score)
            assertEquals(Phase.DONE,g.stage)
            println("完美局 $hz Hz，${g.score} 分，末球直接接触 ${g.lane.ballContacts}，瓶间接触 ${g.lane.pinContacts}")
        }
    }

    @Test fun gutterBothSidesAndRotation() {
        for(hz in rates) {
            val g=Game()
            g.restart(Mode.DUO)
            for (sign in listOf(-1,1)) {
                g.target=.72*sign
                g.assist()
                settle(g,hz)
                assertTrue(g.lane.gutter)
                assertEquals(0,g.lane.ballContacts)
                assertEquals(FULL,g.lane.remaining)
                assertEquals(if(sign<0) 0 else 1,g.match.player)
            }
            swing(g,hz)
            settle(g,hz)
            assertEquals(0,g.match.player)
            assertEquals("X",g.match.cards[1].symbols(0))
            println("双人 $hz Hz，左右落沟后换人，次位全中再换回")
        }
    }

    @Test fun hookAndDeflection() {
        val outcomes=mutableSetOf<Int>()
        for(hz in rates) {
            val g=Game()
            g.target=.05
            g.hook=.2
            g.assist()
            settle(g,hz)
            assertTrue(g.lane.ballContacts>0)
            assertTrue(abs(g.lane.vx-g.shot!!.lateral)>.025)
            outcomes+=g.lane.remaining
            assertEquals(88,g.lane.remaining)
            println("侧旋 $hz Hz，末横速 ${g.lane.vx}，余瓶掩码 ${g.lane.remaining}")
        }
        assertEquals(1,outcomes.size)
    }

    @Test fun drillsArePhysicalAndFinishAfterTen() {
        for(mode in listOf(Mode.SPARE,Mode.SPLIT)) {
            val result=mutableSetOf<Int>()
            for(hz in rates) {
                val g=Game()
                g.restart(mode)
                repeat(10) {
                    assertEquals(g.match.rack,g.lane.remaining)
                    val active=g.lane.pins.filter { p -> p.active }
                    if(mode==Mode.SPLIT) assertTrue(active.size>=2)
                    g.target=active.first().x*.96
                    g.assist()
                    settle(g,hz)
                    assertTrue(g.lane.ballContacts>0)
                }
                assertTrue(g.match.over && g.match.trainingAssisted)
                result+=g.match.clears
                println("${mode.title} $hz Hz，10 次中清台 ${g.match.clears} 次")
            }
            assertEquals(1,result.size)
        }
    }

    @Test fun firstBallStandingPinsPersistThroughSweep() {
        val g=Game()
        g.assist()
        val rig=Rig()
        var observed=false
        while(g.stage!=Phase.READY) {
            g.tick(1.0/90)
            rig.update(g)
            if (g.stage==Phase.SWEEP && g.timer in .40..0.55) {
                observed=true
                assertTrue(rig.sweep.y<.09)
                assertTrue(rig.pins.any { it.enabled && it.y>.16 })
            }
        }
        assertTrue(observed && g.match.rack in 1 until FULL)
        assertEquals(g.match.rack,g.lane.remaining)
        assertTrue(rig.sweep.y>.45)
    }

    @Test fun rigReplay() {
        val g=Game()
        val rig=Rig()
        fun dump(name: String) {
            rig.update(g)
            val out=File("build/reports/lanes")
            out.mkdirs()
            File(out,"$name.txt").printWriter().use { file ->
                for (b in rig.bodies) if (b.enabled) {
                    val matrix=b.q.matrix()
                    for(i in 0..2) { matrix[i*3]*=b.sx; matrix[i*3+2]*=b.sz }
                    file.println("${b.mesh} ${b.x} ${b.y} ${b.z} ${matrix.joinToString(" ")}")
                }
            }
        }
        dump("rack")
        swing(g,90)
        repeat(9) { g.tick(1.0/90) }
        dump("release")
        while(g.lane.z> -17.96 && g.stage==Phase.ROLL) g.tick(1.0/90)
        dump("roll")
        while(g.lane.ballContacts==0 && g.stage==Phase.ROLL) g.tick(1.0/90)
        dump("firstHit")
        while(g.lane.pinContacts<3 && g.stage==Phase.ROLL) g.tick(1.0/90)
        repeat(4) { g.tick(1.0/90) }
        assertTrue(g.lane.pinContacts>=3 && g.lane.pins.any { it.angle>.36 })
        dump("deck")
        println("连倒采样 ${g.lane.elapsed} 秒，直接接触 ${g.lane.ballContacts}，瓶间接触 ${g.lane.pinContacts}")
        assertTrue(rig.ball.enabled)
        while(g.stage==Phase.ROLL && g.lane.y> -.17) g.tick(1.0/90)
        assertTrue(rig.ball.enabled && g.lane.z< -20.23)
        dump("pit")
        while(g.stage==Phase.ROLL) g.tick(1.0/90)
        while(g.stage==Phase.SWEEP && g.timer<.45) g.tick(1.0/90)
        dump("reset")
        while(g.stage==Phase.SWEEP && g.timer<1.05) g.tick(1.0/90)
        dump("return")
        settle(g,90)
        for(i in 0..12) {
            val d=(12-i)/90.0*(7.1-3.1)/2.05
            g.grip(1,Hand(.35-d*.65,.73,.60+d),i/90.0,i<12,i==0,assisted=true)
        }
        while(g.stage==Phase.ROLL && g.lane.z> -16.5) g.tick(1.0/90)
        assertTrue(g.lane.gutter)
        dump("gutter")
    }

    @Test fun realBuffersAndDimensions() {
        val names=(Rig().bodies.map { it.mesh }+List(10) { "tile$it" }+
            listOf("hall","spares","club","maple")).distinct()
        for(name in names) {
            val data=File("src/main/assets/$name.llm").readBytes()
            val mesh=BufferMesh(data)
            val input=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            input.position(32)
            repeat(mesh.count) {
                repeat(12) { i ->
                    val v=input.float
                    if (!v.isFinite() || i<3 && abs(v-mesh.center[i])>mesh.half[i]) fail(name)
                }
            }
            repeat(mesh.indices) { if(input.int !in 0 until mesh.count) fail(name) }
            if(name=="pin") assertEquals(.381f,mesh.center[1]*2,.0002f)
            if(name=="pearl") assertEquals(.108f,mesh.half[0]-.004f,.0002f)
            println("$name 顶点 ${mesh.count} 三角形 ${mesh.indices/3}")
        }
    }

    @Test fun fingerRaysEnterThePublishedBall() {
        val bytes=File("src/main/assets/pearl.llm").readBytes()
        val mesh=BufferMesh(bytes)
        val data=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        // 沿 (x,y,1) 射线找从球外看见的第一层三角形，防止生成时用面片封住孔口。
        fun radius(x: Double,y: Double): Double {
            data.position(32+mesh.count*48)
            var outer=.0
            val u=DoubleArray(3)
            val v=DoubleArray(3)
            val z=DoubleArray(3)
            repeat(mesh.indices/3) {
                for(k in 0..2) {
                    val p=32+48*data.int
                    z[k]=data.getFloat(p+8).toDouble()
                    u[k]=data.getFloat(p)-x*z[k]
                    v[k]=data.getFloat(p+4)-y*z[k]
                }
                val a=u[1]*v[2]-v[1]*u[2]
                val b=u[2]*v[0]-v[2]*u[0]
                val c=u[0]*v[1]-v[0]*u[1]
                if (abs(a+b+c)>1e-14 && (minOf(a,b,c)>=-1e-12 || maxOf(a,b,c)<=1e-12)) {
                    outer=max(outer,(a*z[0]+b*z[1]+c*z[2])/(a+b+c))
                }
            }
            return outer*sqrt(x*x+y*y+1)
        }
        assertEquals(.108,radius(.001,.003),.0003)
        for ((x,y) in listOf(-.18 to .28,.18 to .28,.0 to -.31)) {
            val depth=.108-radius(x+.005,y-.003)
            assertEquals(.046,depth,.001)
            println("孔心方向 $x $y，外壳至孔底 ${depth*1000} 毫米")
        }
    }
}
