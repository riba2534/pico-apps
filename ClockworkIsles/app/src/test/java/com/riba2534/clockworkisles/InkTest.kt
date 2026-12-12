package com.riba2534.clockworkisles

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class InkTest {
    private val font = GlyphBook(BenchTest.designs)
    private val ink = InkMesh(font)
    private val title = InkBox(0f,.124f,.90f,.041f)
    private val note = InkBox(0f,.058f,.90f,.032f)
    private val key = InkBox(-.25f,-.012f,.119f,.035f)
    private val layout = InkLayout(title,note,key)

    @Test fun atlasCoversAllModelsHintsAndRecords() {
        for (l in titles.indices) for (record in 0..3) for (helper in listOf(false,true)) {
            val g = Assembly(Ledger(BenchTest.designs).apply { level=l })
            g.page.record=record
            g.page.assisted=helper
            for (p in g.pieces) {
                g.suggest()
                val h = Hud.snapshot(g)
                ink.update(h,layout)
                ink.update(h.copy(note=p.name+" · 先捏住握把锁定托盘上的朝向，再按 A / X 转向"),layout)
                ink.update(h.copy(note=p.name+" 已就位"),layout)
                g.suggest()
                g.page.commit(g.next)
            }
            ink.update(Hud.snapshot(g),layout)
            g.primaryAction()
            assertTrue(g.page.displayed)
            ink.update(Hud.snapshot(g),layout)
        }
        for (v in Fit.entries) ink.update(Hud(titles[1],v.feedback),layout)
        assertTrue(font.height<=2048 && font.width<=2048)
        assertThrows(IllegalArgumentException::class.java) { ink.update(Hud(titles[1],"未收录\u2603"),layout) }
    }

    @Test fun allVerticesAreWhiteAndGlyphsHaveUprightNonoverlappingCells() {
        val h = Hud(titles[2],Fit.READY.feedback)
        assertTrue(ink.update(h,layout))
        val b = ByteBuffer.wrap(ink.mesh.vertices).order(ByteOrder.LITTLE_ENDIAN)
        val runs = listOf(h.title,h.note,"提示")
        val boxes = listOf(title,note,key)
        var n = 0
        for ((row,s) in runs.withIndex()) for (c in s) {
            if (c==' ') continue
            val cell = font.index(c,row==0)
            val box = boxes[row]
            val start = n++*4*48
            for (j in 0..3) {
                val k=start+j*48
                assertTrue(kotlin.math.abs(b.getFloat(k)-box.x)<=box.width/2+.00001f)
                assertTrue(kotlin.math.abs(b.getFloat(k+4)-box.y)<=box.height/2+.00001f)
                assertEquals(0f,b.getFloat(k+8),0f)
                assertEquals(1f,b.getFloat(k+20),0f)
                assertTrue(kotlin.math.abs(b.getFloat(k+24)*font.width-font.centerX(cell))<GlyphBook.CELL/2)
                assertTrue(kotlin.math.abs(b.getFloat(k+28)*font.height-font.centerY(cell))<GlyphBook.CELL/2)
            }
            assertTrue(b.getFloat(start+28)>b.getFloat(start+2*48+28))
            assertTrue(b.getFloat(start+24)<b.getFloat(start+48+24))
        }
        assertEquals(n,ink.quads)
        for (i in 0 until b.capacity()/48) for (offset in 32..44 step 4)
            assertEquals("COLOR[$i]",1f,b.getFloat(i*48+offset),0f)
        assertFalse(ink.update(h.copy(helper="隐藏字段"),layout))
        assertTrue(ink.update(h.copy(note="上"),layout.copy(action=null)))
        for (i in ink.quads*4 until n*4) assertEquals(0f,b.getFloat(i*48),0f)
    }

    @Test fun sortingOriginMovesInFrontWithoutChangingPanelSpaceGeometry() {
        val plane = panelPose.copy(p=ink.origin(panelPose))
        assertEquals(.00356f,(plane.p-panelPose.p).dot(panelPose.q*FRONT),.000001f)
        assertEquals(0f,ink.mesh.bounds.mid.z,0f)
        ink.update(Hud(titles[1],Fit.READY.feedback,complete=true),layout)
        val bytes = ByteBuffer.wrap(ink.mesh.vertices).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until ink.quads*4) {
            val k = i*48
            val v = V(bytes.getFloat(k),bytes.getFloat(k+4),bytes.getFloat(k+8))
            assertTrue((plane.at(v)-panelPose.at(v.copy(z=.004f))).len()<.000001f)
        }
    }

    @Test fun measurementAndClickFollowTheLivePage() {
        val m = InkMount(true)
        m.measure(0,title)
        m.measure(1,note)
        assertNull(m.layout)
        m.measure(2,key)
        assertEquals(layout,m.layout)
        m.measure(2,key.copy(width=0f))
        assertNull(m.layout)
        val g = Assembly(Ledger(BenchTest.designs))
        fun label() = primaryLabel(g.solved,g.hint>=0,g.page.displayed)
        assertEquals("提示",label())
        g.primaryAction()
        assertEquals(0,g.hint)
        assertEquals("收起提示",label())
        g.primaryAction()
        assertEquals(-1,g.hint)
        while (!g.page.done) g.page.commit(g.next)
        assertEquals("放上展架",label())
        g.primaryAction()
        assertTrue(g.page.displayed)
        assertEquals("已上架",label())
    }

    @Test fun unchangedLinesStillUpdateTheButtonAndClearOldLetters() {
        val frame = Hud(titles.first(),Fit.READY.feedback)
        assertTrue(ink.update(frame,layout))
        val original = ink.quads
        assertTrue(ink.update(frame.copy(hint=true),layout))
        assertEquals(original+2,ink.quads)
        val hint = ink.mesh.vertices.copyOf()
        assertTrue(ink.update(frame.copy(complete=true),layout))
        assertFalse(hint.contentEquals(ink.mesh.vertices))
        val shelved = frame.copy(complete=true,displayed=true)
        assertTrue(ink.update(shelved,layout))
        assertEquals(original+1,ink.quads)
        val bytes = ByteBuffer.wrap(ink.mesh.vertices).order(ByteOrder.LITTLE_ENDIAN)
        for ((i,c) in "已上架".withIndex()) {
            val offset = (ink.quads-3+i)*4*48
            val id = font.index(c,false)
            assertTrue(id>=0)
            assertEquals(font.centerX(id),(bytes.getFloat(offset+24)+bytes.getFloat(offset+72))*.5f*font.width,.001f)
            assertEquals(font.centerY(id),(bytes.getFloat(offset+28)+bytes.getFloat(offset+124))*.5f*font.height,.001f)
        }
        assertFalse(ink.update(shelved,layout))
        assertTrue(ink.update(frame,layout))
        assertEquals(original,ink.quads)
        assertTrue(ink.update(frame,layout.copy(action=null)))
        assertEquals(original-2,ink.quads)
        assertFalse(ink.update(frame.copy(hint=true),layout.copy(action=null)))
    }
}
