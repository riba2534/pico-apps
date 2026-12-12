package com.riba2534.tidepong

import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints

internal enum class StripKey(val label: String, private val direction: Int? = null) {
    LEFT("左路",-1), MIDDLE("中路",0), RIGHT("右路",1), PAUSE("暂停");

    inline fun activate(game: Match, pause: () -> Unit) {
        if (direction==null) pause() else game.choose(direction)
    }
}

/** 用 520 × 120 的设计尺寸分配面板实际像素，文字只在自己的格内适配。 */
internal class StripLayout private constructor(
    private val height: Int,
    private val cells: List<Cell>,
    val keys: List<StripKey>
) : MeasurePolicy {
    private class Cell(val x: Int, val y: Int, val width: Int, val height: Int)

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints) =
        with(constraints) {
            val children = measurables.mapIndexed { i, child ->
                val c = cells[i]
                child.measure(Constraints.fixed(maxWidth*c.width/520,maxHeight*c.height/height))
            }
            layout(maxWidth,maxHeight) {
                children.forEachIndexed { i, child ->
                    val c = cells[i]
                    child.place(maxWidth*c.x/520,maxHeight*c.y/height)
                }
            }
        }

    companion object {
        // 两个数字各占 80，进入平分后只更新数字与规则文字。
        private fun label(center: Int, width: Int) = Cell(center-width/2,0,width,42)
        val score = StripLayout(42,listOf(
            label(64,92),label(141,40),label(205,80),label(260,24),
            label(315,80),label(380,48),label(456,92)
        ),emptyList())

        private val rows = listOf(Cell(0,0,520,42),Cell(20,42,480,24))
        private fun key(x: Int) = Cell(x,68,102,48)
        private val solo = StripLayout(120,rows+key(209),listOf(StripKey.PAUSE))
        private val panel = StripLayout(120,rows+listOf(key(22),key(140),key(258),key(396)),
            listOf(StripKey.LEFT,StripKey.MIDDLE,StripKey.RIGHT,StripKey.PAUSE))

        fun forControl(control: Control) = if (control==Control.PANEL) panel else solo
    }
}
