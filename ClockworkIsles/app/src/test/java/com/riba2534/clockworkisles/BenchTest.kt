package com.riba2534.clockworkisles

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class BenchTest {
    companion object {
        val assets = File("src/main/assets")
        val meshes by lazy { loadMeshes(File(assets,"models.bin").inputStream()) }
        val designs by lazy { plans(File(assets,"parts.tsv").readText(),meshes) }
    }

    private val dt = 1f/90
    private fun board(level: Int=0) = Assembly(Ledger(designs).apply { this.level=level })
    private fun wait(game: Assembly, hz: Int=90) {
        repeat(hz*2) {
            if (!game.busy) return
            game.tick(1f/hz,null,null)
        }
        fail("animation stalled")
    }
    private fun direct(g: Assembly, i: Int, wrist: Q?=null, hz: Int=90, side: Int=1) {
        val part = g.pieces[i]
        fun input(h: Hand) = g.tick(1f/hz,if (side==0) h else null, if (side==1) h else null)
        val home = g.home(i)
        val initial = home.at(part.bounds.mid)
        val final = g.target(i).at(part.bounds.mid+part.normal*.018f)
        val q = wrist ?: (g.target(i).q*home.q.inverse())
        input(Hand(Pose(initial+FRONT*.047f),trigger=true,press=Hand.TAKE))
        assertEquals(i,g.held)
        for (n in 1..hz) {
            val t = n.toFloat()/hz
            val orientation = ID.mix(q,t)
            val tip = initial.mix(final,t)+UP*(sin(t*PI_F)*.16f)
            input(Hand(Pose(tip+orientation*FRONT*.047f,orientation),trigger=n<hz))
        }
        wait(g,hz)
    }

    @Test fun allRecordsAndBuffersMatch() {
        assertEquals(listOf(4,6,7),designs.map { it.size })
        for ((name,m) in meshes) {
            val vertices = ByteBuffer.wrap(m.vertices).order(ByteOrder.LITTLE_ENDIAN)
            val count = m.vertices.size/48
            repeat(count) {
                val p = V(vertices.float,vertices.float,vertices.float)
                val n = V(vertices.float,vertices.float,vertices.float)
                check(n.valid() && n.len()>.95f) { "bad normal $name $n" }
                check(vertices.float in 0f..1f && vertices.float in 0f..1f)
                repeat(4) { check(vertices.float.isFinite()) }
                val delta = p-m.bounds.mid
                require(abs(delta.x)<m.bounds.half.x+1e-5f && abs(delta.y)<m.bounds.half.y+1e-5f &&
                    abs(delta.z)<m.bounds.half.z+1e-5f)
            }
            val indices = ByteBuffer.wrap(m.indices).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            while (indices.hasRemaining()) require(indices.get() in 0 until count)
        }
        assertEquals(6,assets.listFiles()!!.count { it.extension=="wav" })
        assertTrue(meshes.getValue("workshop").indices.size/12<90000)
        for (level in designs.indices) {
            val shelf = meshes.getValue("shelf$level")
            assertTrue(shelf.indices.size>10000)
        }
    }

    @Test fun truncatedMeshCannotBecomeInvisiblePart() {
        val model = File(assets,"models.bin")
        assertThrows(IllegalArgumentException::class.java) {
            loadMeshes(model.inputStream().use { it.readNBytes(100) }.inputStream())
        }
    }

    @Test fun allTopologicalSolutionsAndDistinctBranches() {
        fun solve(parts: List<Part>, mask: Int): Int {
            if (mask==(1 shl parts.size)-1) return 1
            return parts.filter { it.open(mask) }.sumOf { solve(parts,mask or it.bit) }
        }
        val paths = designs.map { solve(it,0) }
        println("solution counts=$paths")
        assertEquals(listOf(1,11,1),paths)
    }

    @Test fun wrongAndSymmetricOrientationForEverySeat() {
        var symmetries = 0
        for (level in designs.indices) {
            val g = board(level)
            for ((i,p) in g.pieces.withIndex()) {
                val t = g.target(i)
                assertEquals(Fit.TURN,g.checkFit(i,t.copy(q=axis(RIGHT,.52f))))
                for (q in p.rotations) {
                    assertEquals(Fit.READY,g.checkFit(i,t.copy(q=q)))
                    symmetries++
                }
                g.page.commit(i)
                assertEquals(Fit.FULL,g.checkFit(i,t))
            }
        }
        assertTrue(symmetries>17)
    }

    @Test fun alignmentToleranceAndBackFaceRejection() {
        val g = board()
        val p = g.target(0)
        assertEquals(Fit.READY,g.checkFit(0,p.copy(p=p.p+V(.039f,.042f,0f),q=yaw(.32f))))
        assertEquals(Fit.BACK,g.checkFit(0,p.copy(p=p.p-UP*.025f)))
        assertEquals(Fit.TURN,g.checkFit(0,p.copy(q=yaw(.38f))))
        assertEquals(Fit.FAR,g.checkFit(0,p.copy(p=p.p+RIGHT*.07f)))
        assertEquals(Fit.FAR,g.checkFit(0,p.copy(q=Q(w=Float.NaN))))
    }

    @Test fun blockedAndWrongShapeRejected() {
        val g = board(1)
        assertEquals(Fit.BLOCK,g.checkFit(4,g.target(4)))
        assertEquals(Fit.WRONG,g.checkFit(5,g.target(0)))
        assertEquals(0,g.page.mask)
    }

    @Test fun directPlayBothHandsIndependentOfRate() {
        for (hz in listOf(25,60,72,90,120)) for (level in designs.indices) {
            val g = board(level)
            for (i in g.pieces.indices) direct(g,i,hz=hz,side=i%2)
            assertTrue("$level at $hz",g.solved)
            assertEquals(1,g.page.record)
            repeat(hz*5) { g.tick(1f/hz,null,null) }
            assertEquals(5f,g.clock,.001f)
        }
    }

    @Test fun rejectionBounceThenUndoRedoAndBranch() {
        val g = board(1)
        direct(g,0)
        direct(g,1,ID)
        assertEquals(1,g.page.mask)
        assertEquals(g.home(1),g.location(1))
        g.undo()
        assertEquals(0,g.page.mask)
        g.redo()
        direct(g,1)
        g.undo()
        direct(g,2)
        assertTrue(g.page.future.isEmpty())
        listOf(1,5,3,4).forEach { direct(g,it) }
        assertTrue(g.solved)
    }

    @Test fun paddlesMustNotTrapAnUninstalledPinion() {
        val g = board(1)
        direct(g,0)
        direct(g,2)
        assertEquals(Fit.PADDLE,g.checkFit(4,g.target(4)))
        direct(g,4)
        assertEquals(listOf(0,2),g.page.past)
        direct(g,1)
        direct(g,3)
        assertEquals(Fit.READY,g.checkFit(4,g.target(4)))
        direct(g,4)
        direct(g,5)
        assertTrue(g.solved)
    }

    @Test fun firstGrabCanBeRemoteAndDropFromDistance() {
        val g = board()
        val start = g.home(0).at(g.pieces[0].bounds.mid)
        val hand = Hand(Pose(start+FRONT*.39f),true,press=Hand.TAKE)
        g.tick(dt,null,hand)
        assertEquals(0,g.held)
        val end = g.target(0).at(g.pieces[0].bounds.mid)
        val remote = Hand(Pose(end+FRONT*.48f),true)
        repeat(30) { g.tick(dt,null,remote) }
        assertEquals(Fit.READY,g.verdict)
        g.tick(dt,null,remote.copy(trigger=false))
        wait(g)
        assertEquals(1,g.page.mask)
    }

    @Test fun guidedControllerFreePlaySeparatedFromRecords() {
        for (level in designs.indices) {
            val g = board(level)
            for (i in g.pieces.indices) {
                g.select()
                assertEquals(i,g.pick)
                var count = 0
                do {
                    g.trySelected()
                    wait(g)
                    if (!g.onTray[i]) break
                    g.turnPiece()
                } while (++count<8)
                assertTrue(!g.onTray[i])
            }
            assertTrue(g.solved)
            assertEquals(2,g.page.record)
            g.display()
            g.restart()
            assertEquals(0,g.page.mask)
            assertTrue(g.page.displayed)
            g.pieces.indices.forEach { direct(g,it) }
            assertEquals(3,g.page.record)
        }
    }

    @Test fun persistedFutureAndBrokenNewestSlot() {
        val g = board()
        direct(g,0)
        direct(g,1)
        g.undo()
        val a = g.book.encode()
        g.redo()
        val b = g.book.encode()
        assertEquals(3,Ledger.restore(designs,a,b).page.mask)
        val older = Ledger.restore(designs,b.dropLast(3),a)
        assertEquals(1,older.page.mask)
        assertEquals(listOf(1),older.page.future)
        assertEquals(0,Ledger.restore(designs,"",null).page.mask)
    }

    @Test fun crcCannotOverrideInvalidDependenciesOrBounds() {
        val valid = board().book.encode()
        val body = valid.substringBeforeLast('|')
        for (raw in listOf(body.replaceFirst(",,false","3,,false"),body.replaceFirst(",,false","00,,false"),
            body.replaceFirst("|0|false","|9|false"),body.replaceFirst(",,false","x,,false"))) {
            val decoded = Ledger.restore(designs,raw+"|"+Ledger.crc(raw))
            assertEquals(valid,decoded.encode())
        }
    }

    @Test fun cancellationPauseAndLostHandDoNotSaveMistakes() {
        val g = board()
        val h = Hand(Pose(g.home(0).at(g.pieces[0].bounds.mid)+FRONT*.047f),true,press=Hand.TAKE)
        g.tick(dt,h.copy(ui=true),null)
        assertEquals(-1,g.held)
        g.tick(dt,h,null)
        g.tick(dt,null,null)
        assertEquals(-1,g.held)
        g.tick(dt,h,null)
        g.pause(true)
        g.tick(dt,h,null)
        assertEquals(-1,g.held)
        g.pause(false)
        assertEquals(0L,g.book.generation)
        assertTrue(g.pieces.indices.all { g.onTray[it] })
    }

    @Test fun twoHandAndStickZoomStayBounded() {
        val g = board()
        fun hand(x: Float,z: Float) = Hand(Pose(V(x,.24f,z)),grip=true)
        g.tick(dt,hand(-.1f,.1f),hand(.1f,.1f))
        g.tick(dt,hand(-.32f,.15f),hand(.32f,.05f))
        assertEquals(1.2f,g.zoom,.001f)
        assertTrue(g.baseYaw>0f)
        repeat(200) { g.tick(dt,null,Hand(Pose(ZERO),y=-1f,x=-1f)) }
        assertEquals(.72f,g.zoom,.001f)
        assertTrue(g.baseYaw<0f)
        g.center()
        assertEquals(0f,g.baseYaw,0f)
        assertEquals(1f,g.zoom,0f)
    }

    @Test fun quickPressLatchedOnceAndStaleButtonsSuppressed() {
        val e = ButtonEdges()
        e.accept(true,true,false,false)
        e.accept(false,false,false,false)
        assertEquals(3,e.drain())
        assertEquals(0,e.drain())
        e.reset()
        e.accept(true,false,false,false)
        assertEquals(0,e.drain())
        e.accept(false,false,false,false)
        e.accept(true,false,false,false)
        assertEquals(1,e.drain())
    }

    @Test fun wallMeasurementKeepsStalls() {
        val hooks = StageHooks()
        assertEquals(0f,hooks.elapsed(1L,.01f),0f)
        assertEquals(.8f,hooks.elapsed(800000001L,.01f),.000001f)
        assertEquals(0f,hooks.elapsed(800000001L,.01f),0f)
        assertEquals(0f,hooks.elapsed(800000000L,.01f),0f)
        assertEquals(.011f,hooks.elapsed(811000000L,.5f),.000001f)
    }

    @Test fun workbenchRecoversEitherSlotAndRejectsUnknownFormats() {
        val g = board()
        direct(g,0)
        val b = g.book.encode()
        direct(g,1)
        val a = g.book.encode()
        g.undo()
        val nextB = g.book.encode()
        assertEquals(a,Ledger.restore(designs,a,b).encode())
        assertEquals(nextB,Ledger.restore(designs,a,nextB).encode())
        assertEquals(listOf(1),Ledger.restore(designs,a,nextB).page.future)
        assertEquals(a,Ledger.restore(designs,a,nextB.dropLast(1)).encode())
        assertEquals(b,Ledger.restore(designs,a.dropLast(1),b).encode())
        val unknown = a.substringBeforeLast('|').replaceFirst("3|","4|")
        val unsupported = "$unknown|${Ledger.crc(unknown)}"
        assertEquals(b,Ledger.restore(designs,unsupported,b).encode())
        assertEquals(Ledger(designs).encode(),Ledger.restore(designs,unsupported,b.dropLast(1)).encode())
    }

    @Test fun anchorIgnoresHeadPitchAndPreTrackingSentinel() {
        val local = V(.2f,.3f,.4f)
        assertFalse(Pose(ZERO).valid())
        val head = Pose(UP*1.12f,yaw(.6f)*axis(RIGHT,-.63f))
        val offset = V(0f,-.3f,-.58f)
        val a = anchor(head,offset)
        assertEquals(a,StageHooks().initialAnchor(head,offset))
        assertEquals(.82f,a.p.y,.0001f)
        assertEquals(.0f,(a.local(a.at(local))-local).len(),.0001f)
    }

    @Test fun allReplayPartsAboveFeltAndPairwiseSeparated() {
        for (level in designs.indices) {
            val g = board(level)
            repeat(8) {
                val boxes = g.pieces.mapIndexed { i,p ->
                    val home = g.home(i)
                    val c = home.at(p.bounds.mid)
                    assertEquals(.01415f,c.y-p.bounds.half.y,.000001f)
                    val radius = hypot(p.bounds.half.x,p.bounds.half.z)
                    c to radius
                }
                for (i in boxes.indices) for (j in 0 until i) {
                    val d = boxes[i].first-boxes[j].first
                    assertTrue(hypot(d.x,d.z)>boxes[i].second+boxes[j].second)
                }
                g.restart()
            }
        }
    }

    @Test fun splitViewAndTrophyReplayPreserveUnfinishedTimeline() {
        val g = board(1)
        g.pieces.indices.forEach { direct(g,it) }
        g.display()
        g.restart()
        direct(g,0)
        val saved = g.book.encode()
        g.review()
        assertTrue(g.inspecting && g.solved)
        g.explode()
        repeat(72) { g.tick(dt,null,null) }
        assertTrue(g.split && !g.solved)
        assertTrue(g.location(5).p.y>g.target(5).p.y+.05f)
        assertTrue(g.location(3).p.z>g.target(3).p.z+.05f)
        g.review()
        assertTrue(g.onTray[3])
        assertFalse(g.inspecting || g.solved)
        assertEquals(saved,g.book.encode())
    }

    @Test fun loadedFullProgressAndEachLevelAreIndependent() {
        val g = board(0)
        direct(g,0)
        g.change(2)
        for (i in g.pieces.indices) direct(g,i)
        g.change(1)
        g.mute()
        val loaded = Assembly(Ledger.restore(designs,g.book.encode()))
        assertTrue(loaded.book.muted)
        assertEquals(1,loaded.level)
        assertEquals(0,loaded.page.mask)
        loaded.change(0)
        assertEquals(1,loaded.page.mask)
        loaded.change(2)
        assertTrue(loaded.solved)
    }

    @Test fun mirroredReplayAndSingleHandRotationRemainSolvable() {
        val g = board(0)
        repeat(8) {
            for (i in g.pieces.indices) direct(g,i,side=0)
            assertTrue(g.solved)
            g.restart()
        }
    }

    @Test fun occludedBackShaftCannotSnapWithRemoteRay() {
        val g = board(1)
        direct(g,0)
        direct(g,1)
        val pinion = g.pieces[3]
        val center = g.home(3).at(pinion.bounds.mid)
        g.tick(dt,null,Hand(Pose(center+FRONT*.33f),true,press=Hand.TAKE))
        assertEquals(3,g.held)
        val end = g.target(3).at(pinion.bounds.mid)
        val hand = Hand(Pose(end-FRONT*.35f,yaw(PI_F)),true)
        g.tick(dt,null,hand)
        assertEquals(Fit.BACK,g.verdict)
        g.tick(dt,null,hand.copy(trigger=false))
        wait(g)
        assertEquals(3,g.page.mask)
    }

    @Test fun silentModeAndHintsLeaveLedgerUntouched() {
        val sounds = mutableListOf<Int>()
        val g = Assembly(Ledger(designs),cue={ code,_ -> sounds.add(code) })
        g.mute()
        g.suggest()
        assertEquals(0,g.hint)
        direct(g,0)
        assertTrue(sounds.isEmpty())
        assertEquals(-1,g.hint)
        assertEquals(1,g.page.mask)
    }
}
