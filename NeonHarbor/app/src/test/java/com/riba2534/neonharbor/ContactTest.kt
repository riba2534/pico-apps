package com.riba2534.neonharbor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ContactTest {
    private val assets = File("src/main/assets")
    private val w = Walk(Harbor.parse(assets.resolve("walls.txt").readText()))
    private val game = Shift(w)

    private fun heights(name: String): Pair<Float,Float> {
        val b = ByteBuffer.wrap(assets.resolve("$name.nh").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        return b.getFloat(16) to b.getFloat(28)
    }

    @Test fun noAirPressUsingActualMeshBoundsAcrossBothFloors() {
        val probe = TouchProbe()
        for ((i,b) in bells.withIndex()) {
            game.visitNext()
            val y = w.eye-.3f
            val bottom = y + heights("finger").first
            assertTrue(bottom-heights("key$i").second > .0609f)
            repeat(51) {
                val x = b.x+.11231f
                assertEquals(-1,game.touch(x,y,b.z))
                assertEquals(-1,probe.enter(game,x,y,b.z))
                game.update(.011f)
                assertEquals(i,game.restored)
            }
            // Assisted trigger or map still works at the original distance.
            assertEquals(i+1,game.strike())
            repeat(42) { game.update(.011f) }
        }
    }

    @Test fun slopedRimAndInsertSeparateNearMissFromContact() {
        game.visitNext()
        val b = bells.first()
        assertEquals(-1,game.touch(b.x,1.250f,b.z))
        assertEquals(0,game.touch(b.x,1.246f,b.z))
        assertEquals(-1,game.touch(b.x+.11231f,1.24f,b.z))
        assertEquals(-1,game.touch(b.x+.162f,1.215f,b.z))
        assertEquals(0,game.touch(b.x+.162f,1.159f,b.z))
        assertEquals(-1,game.touch(b.x+.171f,1.159f,b.z))
        assertEquals(-1,game.touch(b.x,1.087f,b.z))
        assertEquals(-1,game.touch(bells[3].x,4.61f,bells[3].z))
    }

    @Test fun oneHandCanCompleteFourRealContactsButMustLeaveToRearm() {
        val single = TouchProbe()
        for ((i,b) in bells.withIndex()) {
            game.visitNext()
            val y = w.floor+1.224f
            assertEquals(-1,single.enter(game,b.x,y+.09f,b.z))
            assertEquals(i,single.enter(game,b.x,y,b.z))
            assertEquals(i+1,game.strike(i))
            repeat(70) {
                game.update(.011f)
                assertEquals(-1,single.enter(game,b.x,y,b.z))
            }
            single.interrupt()
            assertEquals(-1,single.enter(game,b.x,y,b.z))
            assertEquals(-1,single.enter(game,b.x,y+.091f,b.z))
            assertEquals(i,single.enter(game,b.x,y,b.z))
        }
        assertTrue(game.done)
    }

    @Test fun independentHandsSweepFastCrossingsButNeverAcrossTrackingLossOrTeleport() {
        game.visitNext()
        val b = bells.first()
        val left = TouchProbe()
        val right = TouchProbe()
        assertEquals(-1,left.enter(game,b.x,1.269f,b.z))
        assertEquals(-1,right.enter(game,b.x,1.269f,b.z))
        right.interrupt()
        assertEquals(-1,right.enter(game,b.x,1.09f,b.z))
        assertEquals(0,left.enter(game,b.x,1.09f,b.z))
        assertEquals(-1,right.enter(game,b.x,1.56f,b.z))
        assertEquals(0,right.enter(game,b.x,1.21f,b.z))
    }
}
