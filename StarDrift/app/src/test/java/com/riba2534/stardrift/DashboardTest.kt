package com.riba2534.stardrift

import com.riba2534.stardrift.game.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

class DashboardTest {
    private val none = DriveInput()
    private val bytes = ByteBuffer.allocate(DialStream.BYTES).order(ByteOrder.nativeOrder())
    private val stream = DialStream()
    private val race = Race()
    private fun frame() = Dashboard.read(race, none, none, false, ViewMode.CHASE, "")

    @Test fun opaqueWhiteCoversEveryVertexInBothByteOrders() {
        assertEquals(4, DialStream.COLOR_STRIDE)
        assertEquals(512, DialStream.VERTICES)
        val size = DialStream.VERTICES * DialStream.COLOR_STRIDE
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val tint = ByteBuffer.allocateDirect(size + 2).order(order)
            tint.put(0, 7).put(size + 1, 9)
            tint.position(1).limit(size + 1)
            assertTrue(DialStream.writeWhite(tint))
            assertEquals(size + 1, tint.position())
            tint.clear()
            assertEquals(7, tint[0].toInt())
            assertEquals(9, tint[size + 1].toInt())
            for (i in 1..size) assertEquals(255, tint[i].toInt() and 255)
            tint.limit(size - 1)
            assertFalse(DialStream.writeWhite(tint))
            assertEquals(0, tint.position())
        }
    }

    @Test fun everyTriangleKeepsBakedColorsWhenTheNumberOfGlyphsChanges() {
        assertEquals(16384, DialStream.BYTES)
        val tint = ByteBuffer.allocate(DialStream.VERTICES * DialStream.COLOR_STRIDE)
        assertTrue(DialStream.writeWhite(tint))
        for (speed in listOf("45 km/h", "109 km/h", "76 km/h")) {
            assertTrue(stream.update(frame().copy(speed = speed, time = "0:00.90")) { stream.write(bytes) })
            for (q in 0 until DialStream.QUADS) {
                for (channel in 0..3) {
                    fun value(i: Int) = (tint[(q * 4 + i) * 4 + channel].toInt() and 255) / 255f
                    val first = value(0) * .2f + value(1) * .3f + value(2) * .5f
                    val second = value(0) * .5f + value(2) * .3f + value(3) * .2f
                    assertEquals(1f, first, 0.00001f)
                    assertEquals(1f, second, 0.00001f)
                }
            }
        }
    }

    @Test fun timerKeepsOriginalHundredthsAtBoundaries() {
        for (i in listOf(0f, 0.005f, 0.015f, 0.1f, 12.4f, 59.995f, 60f, 90.999f, 59999.99f, 60000f)) {
            val n = round(i * 100f).toLong()
            val old = if (n / 6000 > 999) "%dh%02dm".format(Locale.ROOT, n / 360000, n / 6000 % 60)
                else "%d:%02d.%02d".format(Locale.ROOT, n / 6000, n / 100 % 60, n % 100)
            assertEquals(old, Dashboard.clock(i))
        }
    }

    @Test fun updatesAreIdempotentAndNeverCacheARejectedUpload() {
        val v = frame()
        var writes = 0
        assertTrue(stream.update(v) { writes++; stream.write(bytes) })
        assertFalse(stream.update(v.copy()) { error("identical frame") })
        val changed = v.copy(time = "0:00.01")
        assertTrue(runCatching { stream.update(changed) { false } }.isFailure)
        assertTrue(stream.update(changed) { writes++; stream.write(bytes) })
        assertEquals(2, writes)
        assertTrue(runCatching { stream.update(v.copy(message = "Ω")) { true } }.isFailure)
    }

    @Test fun glyphsAndMeterEndpointsStayInTheSameBuffer() {
        val a = frame().copy(speed = "255 km/h", lap = "3/3", place = "4/4", time = "999:59.99",
            best = "888:88.88", controls = "模拟驾驶", gear = "3 档", view = "座舱", nitro = 2,
            gauge = 0.5f, charge = 2.1f, throttle = 0.75f, steer = -0.5f, grip = true,
            message = "第 3 段 88888.88 秒  +88888.88")
        stream.update(a) { stream.write(bytes) }
        val v = bytes.asFloatBuffer()
        val lit = mutableListOf<List<Int>>()
        for (q in 0 until DialStream.QUADS) {
            val p = q * 32
            if (v[p + 5] == 0f) continue
            for (i in 0..3) {
                val j = p + i * 8
                assertTrue(abs(v[j]) <= .501f && abs(v[j+1]) <= .145f)
                assertTrue(v[j+6] in 0f..1f && v[j+7] in 0f..0.5f)
            }
            if (v[p + 2] == 0.002f && abs(v[p + 1] - v[p + 9] - 18f / 1080) < 0.00001f) {
                lit.add(listOf(round(v[p]*1080+540).toInt(),round(v[p+16]*1080+540).toInt()))
            }
        }
        assertEquals(listOf(listOf(114,154),listOf(168,208),listOf(222,269),listOf(404,488),
            listOf(502,586),listOf(600,642),listOf(172,226),listOf(448,536),listOf(662,724)), lit)
        assertTrue((0 until DialStream.QUADS).any { q ->
            val p = q * 32
            v[p+2] == .002f && abs(v[p]*1080+540-448) < .01f && abs(v[p+16]*1080+540-536.5f) < .01f
        })
        stream.update(a.copy(steer = 0.5f, message = "出发")) { stream.write(bytes) }
        assertTrue((0 until DialStream.QUADS).any { q ->
            val p = q * 32
            v[p+2] == .002f && abs(v[p]*1080+540-244) < .01f && abs(v[p+16]*1080+540-298) < .01f
        })
        assertEquals(0f, v[v.limit()-1], 0f)
    }

    @Test fun completeGlyphGridCoversAllMessagesAndViews() {
        assertTrue(DialAtlas.cells <= DialAtlas.COLUMNS * DialAtlas.HEIGHT / DialAtlas.CELL / 2)
        val cells = mutableSetOf<Int>()
        for (face in Face.entries) for (ch in face.alphabet) {
            assertTrue(cells.add(DialAtlas.index(face, ch)))
            assertTrue(face.width(ch) in 1..54)
        }
        for (tip in listOf("模拟驾驶回放  ·  左摇杆按下暂停","右扳机加速  ·  左右推摇杆转向","小喷成功  ·  继续驶过练习终点",
            "已集气 3 档  ·  松握把喷射","保持握把  ·  等第一格亮起","扣右扳机  ·  加速到 44 km/h",
            "前方右弯  ·  保持油门，等转向提示","向右推摇杆至少四成","按 A 或 X 使用氮气",
            "入弯时横推任意摇杆至少四成","保持转向  ·  捏住侧面握把","松开握把后再捏住",
            "氮气加速","获得氮气","双手倾斜转向","任意摇杆左右转向","最后一圈","第 2 圈","第 1 名完赛",Dashboard.DEFAULT)) {
            for (view in ViewMode.entries) {
                val dash = Dashboard.read(race, none, none, true, view, tip)
                assertEquals(tip, dash.message)
                assertTrue(stream.update(dash) { stream.write(bytes) })
            }
        }
    }

    @Test fun practiceControlsPausedAndReentryStayIndependentOfTheReplay() {
        race.startCountdown(Mode.PRACTICE)
        assertEquals("起跑  3", frame().speed)
        repeat(270) { race.update(Race.STEP, none) }
        val stick = DriveInput(0.875f, steer = -0.27f, drift = true)
        val d = Dashboard.read(race, stick, stick, false, ViewMode.COCKPIT, "")
        assertEquals(Mode.PRACTICE,d.mode)
        assertEquals(stick.throttle,d.throttle,0f)
        assertEquals(stick.steer,d.steer,0f)
        assertTrue(d.grip)
        assertEquals("座舱",d.view)
        assertTrue(stream.update(d) { stream.write(bytes) })
        race.pause(true)
        race.update(0.25f, stick)
        assertEquals(d.time, frame().time)
        race.startCountdown(Mode.RACE)
        assertEquals("0:00.00",frame().time)
        assertEquals("",frame().gear)
        assertEquals(0f,frame().charge,0f)
    }

    @Test fun sameSnapshotAllThreeLapsDoesNotChangeDriving() {
        race.startCountdown(Mode.DEMO)
        var writes = 0
        var gears = 0
        repeat(11000) { tick ->
            race.update(Race.STEP,none)
            if (tick%8==0 && race.phase!=Phase.FINISHED) {
                val d = frame()
                assertEquals(race.driving.steer,d.steer,0f)
                assertEquals(race.driving.throttle,d.throttle,0f)
                assertEquals(race.driving.drift,d.grip)
                assertEquals(race.player.drifting,d.gear.isNotEmpty())
                assertEquals(Dashboard.clock(race.raceTime),d.time)
                if (d.gear.isNotEmpty()) gears = gears or (1 shl race.player.chargeLevel)
                stream.update(d) { writes++; stream.write(bytes) }
            }
        }
        assertEquals(listOf(0,2,3,1),race.finishOrder)
        assertTrue(writes > 1000 && gears > 1)
        println("DIAL cells=${DialAtlas.cells} bytes=${DialStream.BYTES} simulatedWrites=${writes} gears=${gears}")
    }
}
