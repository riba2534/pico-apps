package com.riba2534.clockworkisles

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SocketTest {
    companion object {
        private val layouts by lazy {
            val assets = File("src/main/assets")
            plans(File(assets,"parts.tsv").readText(),loadMeshes(File(assets,"models.bin").inputStream()))
        }
    }

    private fun supported(): Assembly {
        val book = Ledger(layouts).apply { level=1 }
        repeat(3) { book.page.commit(it) }
        return Assembly(book)
    }

    private fun scale(g: Assembly, y: Float) {
        g.tick(.1f,null,Hand(Pose(FRONT*.4f),y=y))
    }

    @Test fun rightPostMustRejectPinionAtMinimumZoom() {
        val g = supported()
        repeat(8) { scale(g,-1f) }
        assertEquals(.72f,g.zoom,.00001f)
        assertEquals(Fit.WRONG,g.checkFit(3,g.target(4)))
    }

    @Test fun occupiedLeftHoleMustRejectWheelAtMinimumZoom() {
        val g = supported()
        repeat(8) { scale(g,-1f) }
        g.page.commit(3)
        assertEquals(Fit.FULL,g.checkFit(4,g.target(3)))
    }

    @Test fun smallerSnapRadiusAloneDoesNotResolveSharedCaptureArea() {
        val g = supported()
        repeat(8) { scale(g,-1f) }
        val disputed = g.target(3).mix(g.target(4),.58f)
        assertEquals(Fit.WRONG,g.checkFit(3,disputed))
        g.page.commit(3)
        assertEquals(Fit.FULL,g.checkFit(4,g.target(4).mix(g.target(3),.58f)))
    }

    @Test fun rejectOppositeSocketWhileChangingZoomAndRetrySymmetricAfterUndo() {
        val g = supported()
        for (step in 0..23) {
            if (step>0) scale(g,if (step<=8) -1f else 1f)
            if (step==0) assertEquals(1f,g.zoom,0f)
            if (step==8) assertEquals(.72f,g.zoom,0f)
            if (step==23) assertEquals(1.2f,g.zoom,0f)
            for (q in g.pieces[3].rotations) {
                val good = g.target(3).copy(q=q)
                val bad = g.target(4).copy(q=q)
                assertEquals(Fit.WRONG,g.checkFit(3,bad))
                assertEquals(Fit.READY,g.checkFit(3,good))
                g.page.commit(3)
                assertEquals(Fit.FULL,g.checkFit(4,good))
                assertEquals(Fit.READY,g.checkFit(4,bad))
                g.undo()
                assertEquals(Fit.READY,g.checkFit(3,good))
                assertEquals(7,g.page.mask)
            }
        }
    }
}
