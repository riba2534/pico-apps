package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.*

class HarborTest {
    private val assets = File("src/main/assets")
    private val city = Harbor.parse(assets.resolve("walls.txt").readText())
    private val walk = Walk(city)
    private val shift = Shift(walk)

    @Test fun allNamedViewsReachFreeSpace() {
        for (s in stops) {
            assertTrue(s.title, walk.place(s))
            assertTrue(s.title, abs(s.x - .88f) > .66f || s.z !in -14.14f..-2.81f)
            assertEquals(if (s.upper) 5.01f else 1.61f, walk.eye, .001f)
            walk.seated = true
            assertEquals(if (s.upper) 4.66f else 1.26f, walk.eye, .001f)
            walk.seated = false
        }
    }

    private fun walkTo(x: Float, z: Float) {
        val n = ceil(hypot(x - walk.x, z - walk.z) / .063f).toInt()
        val dx = (x - walk.x) / n
        val dz = (z - walk.z) / n
        repeat(n) {
            val y = walk.eye
            assertTrue(walk.move(dx, dz, blink = true))
            assertTrue(abs(y - walk.eye) <= .04f)
            assertTrue(city.open(walk.x, walk.z, walk.upper))
        }
        assertEquals(x, walk.x, .002f)
        assertEquals(z, walk.z, .002f)
    }

    @Test fun walkWholeCircuitIncludingBothDecksAndSideDoor() {
        walkTo(.04f, 3.86f)
        walkTo(.04f, -17.93f)
        assertFalse(walk.upper)
        walkTo(.04f, -8.042f)
        walkTo(-6.5f, -8.042f)
        walkTo(-6.5f, -16.04f)
        assertTrue(walk.upper)
        walkTo(9.8f, -16.04f)
        walkTo(9.8f, 3.12f)
        assertFalse(walk.upper)
        walkTo(-.21f, 3.12f)
        walkTo(-.21f, 3.86f)
    }

    @Test fun cannotBlinkThroughWallOrOffDeck() {
        walk.place(stops[1])
        val x = walk.x
        assertFalse(walk.move(-2.75f, 0f, true))
        assertEquals(x, walk.x, .0001f)
        walk.place(stops[7])
        assertFalse(walk.move(0f, -1.69f, true))
        assertTrue(walk.upper)
        assertFalse(city.open(-6.5f, -12f, false))
        assertTrue(city.open(-6.5f, -12f, true))
        assertFalse(walk.move(Float.NaN, 1f))
        assertFalse(walk.move(.01f, 10000f))
    }

    @Test fun noSideEntryOntoStairsOrThroughSeaWall() {
        assertTrue(walk.place(Stop("侧面", 8.47f, -10.86f)))
        assertFalse(walk.move(1.7f, 0f, true))
        assertTrue(walk.place(stops[6]))
        repeat(150) { walk.move(0f, -.04f) }
        assertTrue(walk.z in -18.72f..-18.64f)
    }

    @Test fun snapTurnNeedsNeutralAndDoesNotOrbit() {
        val yaw = walk.yaw
        val x = walk.x
        repeat(50) { walk.step(.011f, 0f, 0f, 1f) }
        assertEquals(yaw - PI.toFloat() / 6f, walk.yaw, .001f)
        assertEquals(x, walk.x, 0f)
        walk.step(.01f, 0f, 0f, 0f)
        walk.step(.01f, 0f, 0f, -1f)
        assertEquals(yaw, walk.yaw, .001f)
    }

    @Test fun diagonalSpeedBoundedAndLargeGapClamped() {
        repeat(35) { walk.step(.01f, .99f, 1f, 0f) }
        assertTrue(walk.distance <= 1.34f * .35f)
        val d = walk.distance
        walk.step(4f, 1f, 1f, 0f)
        assertTrue(walk.distance - d < .063f)
        repeat(6) { walk.step(Float.NaN, 1f, Float.POSITIVE_INFINITY, 1f) }
        assertTrue(walk.x.isFinite() && walk.z.isFinite())
    }

    @Test fun liveMovementStopsBeforeCartAndCartYields() {
        walk.place(Stop("夜市", .88f, -4.9f))
        repeat(140) { walk.move(0f, -.05f) }
        assertTrue(walk.z >= -5.57f)
        repeat(3200) {
            shift.update(.011f)
            assertTrue(abs(walk.z - shift.cart) >= .73f)
        }
    }

    @Test fun routeCanFailRecoverAndReplayWithoutControllers() {
        assertEquals(0, shift.strike())
        assertTrue(walk.place(Stop("轨道", -1.31f, -8.76f)))
        assertEquals(0, shift.strike())
        assertEquals(0, shift.restored)
        repeat(2) {
            for (i in bells.indices) {
                repeat(45) { shift.update(.011f) }
                shift.visitNext()
                val b = bells[i]
                assertEquals(i, shift.closest())
                val y = walk.floor + 1.21f
                assertEquals(-1, shift.touch(b.x, y - .31f, b.z))
                assertEquals(i, shift.touch(b.x, y, b.z))
                assertEquals(i + 1, shift.strike(i))
                assertEquals(-1, shift.strike(i))
                shift.update(.04f)
                assertTrue(shift.travel > 0f)
            }
            assertTrue(shift.done)
            assertNull(shift.target)
            shift.reset()
            assertEquals(0, shift.restored)
            assertFalse(walk.upper)
        }
    }

    @Test fun radioRangeContactRearmAndReset() {
        assertFalse(shift.tune())
        assertTrue(walk.place(stops[12]))
        assertTrue(shift.onDial(-2.44f, 1.19f, -6f))
        assertFalse(shift.onDial(-2.44f, 1.41f, -6f))
        for (channel in listOf(1, 2, 0, 1)) {
            assertTrue(shift.tune())
            assertFalse(shift.tune())
            assertEquals(channel, shift.channel)
            repeat(41) { shift.update(.011f) }
            assertEquals(channel.toFloat(), shift.dial, .00001f)
        }
        shift.pause(true)
        assertFalse(shift.tune())
        assertEquals(0, shift.restored)
        shift.reset()
        assertEquals(0, shift.channel)
        assertEquals(0f, shift.dial, .00001f)
        assertFalse(shift.atRadio)
    }

    @Test fun pauseFreezesWorldAndBlocksInteractions() {
        shift.visitNext()
        shift.pause(true)
        val z = shift.cart
        repeat(150) { shift.update(.01f) }
        assertEquals(z, shift.cart, 0f)
        assertEquals(0f, shift.time, 0f)
        assertEquals(-1, shift.strike())
        shift.pause(false)
        assertEquals(1, shift.strike())
    }

    @Test fun transientEdgesAndDisconnectRequireFreshNeutral() {
        val inbox = Input()
        inbox.push(1L, 0, 0f, 0f, 0f)
        inbox.push(2L, Key.BLINK, .34f, 1f, 0f)
        inbox.push(3L, 0, .34f, 1f, 0f)
        assertEquals(Key.BLINK, inbox.take(4L))
        assertEquals(0, inbox.take(5L))
        assertEquals(1f, inbox.forward, 0f)
        inbox.take(400_000_000L)
        assertFalse(inbox.live)
        assertEquals(0f, inbox.forward, 0f)
        inbox.push(410_000_000L, Key.RIGHT, 0f, 1f, 0f)
        assertEquals(0, inbox.take(420_000_000L))
        inbox.push(430_000_000L, 0, 0f, 0f, 0f)
        inbox.push(440_000_000L, Key.RIGHT, 0f, 0f, 0f)
        assertEquals(Key.RIGHT, inbox.take(450_000_000L))
        inbox.clear()
        assertFalse(inbox.live)
    }

    @Test fun intervalPercentilesIncludeDroppedFrames() {
        val timer = Intervals()
        var now = 9L
        timer.mark(now)
        repeat(450) {
            now += if (it < 6) 92_000_000L else 11_000_000L
            timer.mark(now)
        }
        val report = timer.summary()!!
        assertTrue(report, report.contains("p95ms=11.0 p99ms=92.0 over11.11ms=6"))
        assertNull(timer.summary())
        timer.reset()
        assertEquals(0f, timer.mark(now + 10_000_000_000L), 0f)
    }

    @Test fun stereoMarginAndLodHysteresis() {
        walk.place(Stop("路口", 0f, 0f))
        for (a in -105..105) {
            val theta = Math.toRadians(a.toDouble())
            val s = Sector(42f * sin(theta).toFloat(), -42f * cos(theta).toFloat(), .3f, 0)
            assertTrue(s.visible(walk, 0f))
        }
        val behind = Sector(0f, 18f, 1f, 0)
        assertFalse(behind.visible(walk, 0f))
        assertTrue(behind.visible(walk, .91f))
        val lod = Sector(0f, -9f, .5f, 7)
        assertTrue(lod.visible(walk, 0f))
        walk.place(Stop("门内", 0f, 2f))
        assertFalse(lod.visible(walk, 0f))
        walk.place(Stop("门外", 0f, 0f))
        assertFalse(lod.visible(walk, 0f))
        walk.place(Stop("街中", 0f, -2f))
        assertTrue(lod.visible(walk, 0f))
    }

    @Test fun onlyOccludeWhenEntireFootprintIsBehindTheSolidBuilding() {
        assertTrue(walk.place(Stop("东侧", 9.8f, -5.4f)))
        assertTrue(occludedByWarehouse(walk, -4f, -8f, 3f, -2f, 4f))
        assertFalse(occludedByWarehouse(walk, -4f, -8f, 3f, 8f, 4f))
        assertFalse(occludedByWarehouse(walk, -4f, -8f, 3f, -2f, 18f))
        assertTrue(walk.place(Stop("转角", 8.44f, -1.27f)))
        assertFalse(occludedByWarehouse(walk, -4f, -8f, 3f, -2f, 4f))
    }

    @Test fun allMeshesHaveValidIndicesFiniteDataAndConservativeBounds() {
        val records = assets.resolve("city.txt").readLines()
        val names = records.map { it.substringBefore(' ') }
        assertEquals(names.size, names.distinct().size)
        assertEquals(names.toSet(), assets.listFiles()!!.filter { it.extension == "nh" }.map { it.nameWithoutExtension }.toSet())
        for (name in names) {
            val b = ByteBuffer.wrap(assets.resolve("$name.nh").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x3230484e, b.int)
            val count = b.int
            val indices = b.int
            assertTrue(count >= 3 && indices > 0 && indices % 3 == 0)
            val lo = FloatArray(3) { b.float }
            val hi = FloatArray(3) { b.float }
            repeat(count) {
                repeat(3) { j -> assertTrue(name, b.float in lo[j]..hi[j]) }
                val n = b.float.pow(2) + b.float.pow(2) + b.float.pow(2)
                assertTrue("$name normal $n", n in .975f..1.025f)
                repeat(6) { assertTrue(b.float.isFinite()) }
            }
            repeat(indices) { assertTrue(b.int in 0 until count) }
            assertFalse(b.hasRemaining())
        }
    }

    @Test fun generatedAssetsMatchRecordedDigests() {
        val entries = File("../tools/assets.sha256").readLines()
        assertEquals(assets.listFiles()!!.size, entries.size)
        val sha = MessageDigest.getInstance("SHA-256")
        for (entry in entries) {
            val file = assets.resolve(entry.substringAfter("  "))
            assertEquals(file.name, entry.substringBefore("  "),
                sha.digest(file.readBytes()).joinToString("") { "%02x".format(it) })
        }
    }

    @Test fun textureAndIconDimensionsMatchIntegration() {
        fun png(file: File, width: Int, height: Int, channels: Int) {
            val header = ByteBuffer.wrap(file.readBytes())
            assertEquals(0x89504e47.toInt(), header.int)
            assertEquals(0x49484452, header.getInt(12))
            assertEquals(width, header.getInt(16))
            assertEquals(height, header.getInt(20))
            assertEquals(8, header[24].toInt())
            assertEquals(channels, header[25].toInt())
        }
        for ((name, width, height) in listOf(Triple("grain",512,512),Triple("occlusion",512,512),Triple("shine",1024,2048))) {
            png(assets.resolve("$name.png"), width, height, 2)
        }
        for (name in listOf("layer_0","layer_1","sdf_0","sdf_1")) {
            png(File("src/main/res/drawable/icon_3d_$name.png"), 1024, 1024, 6)
        }
    }
}
