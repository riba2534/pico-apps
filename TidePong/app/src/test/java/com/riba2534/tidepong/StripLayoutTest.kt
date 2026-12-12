package com.riba2534.tidepong

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.*
import org.junit.Assert.*
import org.junit.Test

class StripLayoutTest {
    // 执行和面板相同的 MeasurePolicy，记录传给每个子项的约束与最终放置位置。
    private class Probe(private val intrinsic: Int) : Placeable(), Measurable {
        var x = -1
        var y = -1
        var measured = 0
        override val parentData: Any? = null
        override fun minIntrinsicWidth(height: Int) = intrinsic
        override fun minIntrinsicHeight(width: Int) = intrinsic
        override fun maxIntrinsicWidth(height: Int) = intrinsic
        override fun maxIntrinsicHeight(width: Int) = intrinsic
        override fun get(alignmentLine: AlignmentLine) = AlignmentLine.Unspecified
        override fun measure(constraints: Constraints): Placeable {
            measured++
            require(constraints.hasFixedWidth && constraints.hasFixedHeight)
            measuredSize = constraints.constrain(IntSize(intrinsic,intrinsic))
            return this
        }
        override fun placeAt(position: IntOffset, zIndex: Float, layerBlock: (GraphicsLayerScope.()->Unit)?) {
            x = position.x
            y = position.y
        }
        fun contains(px: Int, py: Int) = px in x until x+width && py in y until y+height
    }

    private val view = object : ViewConfiguration {
        override val doubleTapMinTimeMillis = 40L
        override val doubleTapTimeoutMillis = 300L
        override val longPressTimeoutMillis = 500L
        override val touchSlop = 8f
    }

    private fun measure(policy: StripLayout, intrinsic: Int = 0, font: Float = 1f): List<Probe> {
        val scope = object : MeasureScope {
            override val density = 2f
            override val fontScale = font
            override val layoutDirection = LayoutDirection.Ltr
        }
        val title = policy==StripLayout.score
        val probes = List(if (title) 7 else 2+policy.keys.size) { Probe(intrinsic) }
        val height = if (title) 84 else 240
        val result = with(policy) { scope.measure(probes,Constraints.fixed(1040,height)) }
        result.placeChildren()
        assertEquals(1040,result.width)
        assertEquals(height,result.height)
        for (p in probes) {
            assertEquals(1,p.measured)
            assertTrue(p.x>=0 && p.x+p.width<=1040 && p.y>=0 && p.y+p.height<=height)
            for (q in probes) if (p!==q) {
                assertTrue(p.x+p.width<=q.x || q.x+q.width<=p.x || p.y+p.height<=q.y || q.y+q.height<=p.y)
            }
        }
        return probes
    }

    @Test fun fourFullButtonsReplaceTheClippedThirdRow() {
        val minimum = with(Density(2f)) { view.minimumTouchTargetSize.height.roundToPx() }
        assertEquals(96,minimum)
        // 上下边距、标题、两次行距、暂停行按原顺序消耗高度。
        val previous = 240-2*(14+26+8+48+8+14)
        assertEquals(4,previous)
        assertTrue(previous<minimum)
        val panel = StripLayout.forControl(Control.PANEL)
        val keys = measure(panel).drop(2)
        assertEquals(listOf(44,280,516,792),keys.map { it.x })
        assertEquals(listOf("左路","中路","右路","暂停"),panel.keys.map { it.label })
        assertEquals(StripKey.PAUSE,panel.keys.last())
        val minWidth = with(Density(2f)) { view.minimumTouchTargetSize.width.roundToPx() }
        for (key in keys) {
            assertEquals(136,key.y)
            assertEquals(204,key.width)
            assertEquals(96,key.height)
            assertTrue(key.width>=minWidth && key.height>=minimum)
        }
        assertEquals(listOf(32,32,72),keys.zipWithNext { a,b -> b.x-a.x-a.width })
    }

    @Test fun centralHitsSelectOnlyTheirDirectionAndPauseNeverTosses() {
        val panel = StripLayout.forControl(Control.PANEL)
        val buttons = measure(panel).drop(2)
        for ((x,aim) in listOf(146 to -1,382 to 0,618 to 1,894 to null)) {
            val game = Match(Mode.SHORT,Level.BEGINNER,Control.PANEL)
            var paused = 0
            val index = buttons.indices.single { buttons[it].contains(x,184) }
            panel.keys[index].activate(game) { paused++ }
            if (aim==null) {
                assertEquals(1,paused)
                assertEquals(Phase.READY,game.phase)
                assertFalse(game.armed)
            } else {
                assertEquals(0,paused)
                assertEquals(Phase.TOSS,game.phase)
                assertEquals(aim,game.aim)
            }
        }
    }

    @Test fun minimumTargetExpansionCannotBridgeGaps() {
        val buttons = measure(StripLayout.forControl(Control.PANEL)).drop(2)
        for (density in listOf(1.5f,2f,2.5f,3f)) {
            val min = with(Density(density)) { view.minimumTouchTargetSize.toSize() }
            val dx = ((min.width-buttons.first().width)/2).coerceAtLeast(0f)
            val dy = ((min.height-buttons.first().height)/2).coerceAtLeast(0f)
            assertTrue(buttons.zipWithNext().all { (a,b) -> a.x+a.width+dx<b.x-dx })
            if (density==2f) {
                assertEquals(0f,dx,0f)
                assertEquals(0f,dy,0f)
                // 原方向键中心在 210，最小触控区域上沿 162，进入暂停行的高度范围。
                assertTrue(210-min.height/2<192)
                assertTrue(buttons.first().y-dy>=132)
            }
        }
    }

    @Test fun everyPixelInsideButtonsAndBetweenButtonsHasAtMostOneOwner() {
        val keys = measure(StripLayout.forControl(Control.PANEL)).drop(2)
        for (y in 0 until 240) for (x in 0 until 1040) {
            val expected = when {
                y !in 136..231 -> -1
                x in 44..247 -> 0
                x in 280..483 -> 1
                x in 516..719 -> 2
                x in 792..995 -> 3
                else -> -1
            }
            for (i in keys.indices) assertEquals(i==expected,keys[i].contains(x,y))
        }
    }

    @Test fun handAndSeatHaveOnlyPauseEvenAfterPanel() {
        for (control in listOf(Control.PANEL,Control.TRACKED,Control.SEATED,Control.PANEL)) {
            val layout = StripLayout.forControl(control)
            val buttons = measure(layout).drop(2)
            if (control==Control.PANEL) assertEquals(4,buttons.size)
            else {
                assertEquals(listOf(StripKey.PAUSE),layout.keys)
                assertTrue(buttons.single().contains(520,184))
                assertFalse(buttons.single().contains(146,184))
            }
        }
    }

    @Test fun emptyAndOversizedLabelsCannotDisplaceControlsOrScores() {
        for (n in listOf(0,1,40,160,960,8192)) for (font in listOf(.85f,1f,1.3f,2f)) {
            for (control in Control.entries) {
                val bounds = measure(StripLayout.forControl(control),n,font)
                assertEquals(84,bounds[0].height)
                assertEquals(960,bounds[1].width)
                assertEquals(48,bounds[1].height)
                assertEquals(84,bounds[1].y)
                assertTrue(bounds.drop(2).all { it.y==136 && it.height==96 })
            }
            val cells = measure(StripLayout.score,n,font)
            assertEquals(listOf(410,630),listOf(2,4).map { cells[it].x+cells[it].width/2 })
            assertEquals(listOf(160,160),listOf(cells[2].width,cells[4].width))
        }
    }
}
