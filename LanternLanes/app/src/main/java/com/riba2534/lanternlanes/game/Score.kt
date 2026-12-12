package com.riba2534.lanternlanes.game

enum class Mode(val title: String) {
    SOLO("十格赛"), DUO("双人轮流"), SPARE("补中练习"), SPLIT("分瓶残局")
}

const val FULL = 1023

/** 每次记球替换一次。后续读数和界面复用同一张快照，包括尚未结算的格。 */
internal class ScoreLine(val index: Int, val assisted: Boolean, val totals: List<Int?>, val marks: List<String>) {
    val score=totals.lastOrNull { it!=null } ?: 0
}

/** 第十格的奖励球属于同一格。保留每次击倒数，只有奖励球齐全才公布累计。 */
class Sheet {
    private val rollsByFrame = List(10) { ArrayList<Int>(3) }
    val frames: List<List<Int>> get() = rollsByFrame
    internal var line = ScoreLine(0,false,List(10) { null },List(10) { "" })
        private set
    var index = 0
        private set
    var assisted = false
        private set
    val done get() = index == 10
    val current get() = frames[index.coerceAtMost(9)]
    val fresh get() = current.isEmpty() || done || (index == 9 &&
        (current.last() == 10 || (current.size == 2 && current.sum() == 10 && current[0] != 10)))
    val available get() = if (fresh) 10 else 10 - current.last()

    fun record(n: Int, aid: Boolean) {
        require(!done && n in 0..available)
        assisted = assisted || aid
        val played = index
        val f = rollsByFrame[played]
        f.add(n)
        if (index < 9) {
            if (f.size == 2 || n == 10) index++
        } else if (f.size == 3 || f.size == 2 && f.sum() < 10) index++
        val marks=line.marks.toMutableList()
        marks[played]=formatSymbols(played)
        line=ScoreLine(index,assisted,calculateTotals(),marks)
    }

    fun cumulative(): List<Int?> = line.totals
    fun symbols(i: Int): String = line.marks[i]
    val score get() = line.score

    private fun calculateTotals(): List<Int?> {
        val rolls = frames.flatten()
        var cursor = 0
        var total = 0
        return frames.mapIndexed { i, f ->
            val count = when {
                i == 9 -> if (done) f.size else 99
                f.sum() == 10 -> 3
                else -> 2
            }
            val result = if (cursor + count <= rolls.size) {
                repeat(count) { total += rolls[cursor + it] }
                total
            } else null
            cursor += f.size
            result
        }
    }

    private fun formatSymbols(i: Int): String {
        val f = frames[i]
        return f.indices.joinToString("") { j ->
            when {
                j > 0 && f[j-1] != 10 && f[j-1]+f[j] == 10 && (j == 1 || f[0] == 10) -> "/"
                f[j] == 10 -> "X"
                f[j] == 0 -> "–"
                else -> f[j].toString()
            }
        }
    }
}

class Match(val mode: Mode) {
    val cards = List(if (mode == Mode.DUO) 2 else 1) { Sheet() }
    var player = 0
        private set
    val card get() = cards[player]
    val training get() = mode == Mode.SPARE || mode == Mode.SPLIT
    var attempts = 0
        private set
    var clears = 0
        private set
    var trainingAssisted = false
        private set
    val over get() = if (training) attempts == 10 else cards.all { it.done }
    val points get() = if (training) clears else card.score
    val frame get() = (if (training) attempts+1 else card.index+1).coerceAtMost(10)

    // 从左至右逐行编号，最低位对应一号瓶。
    private val drills = when (mode) {
        Mode.SPARE -> intArrayOf(16, 64, 512, 18, 292, 152, 32, 8, 2, 48)
        Mode.SPLIT -> intArrayOf(40, 320, 640, 136, 544, 258, 132, 584, 672, 576)
        else -> intArrayOf(FULL)
    }
    var rack = drills.first()
        private set
    var renew = true
        private set
    var verdict = ""
        private set

    fun settle(standing: Int, aid: Boolean, gutter: Boolean) {
        require(!over && standing and rack == standing)
        val n = (rack xor standing).countOneBits()
        verdict = when {
            gutter -> "落沟"
            standing != 0 -> "击倒 $n 瓶"
            training -> "清台"
            card.fresh -> "全中"
            else -> "补中"
        }
        if (training) {
            trainingAssisted = trainingAssisted || aid
            attempts++
            if (standing == 0) clears++
            rack = drills[attempts % drills.size]
        } else {
            val before = card.index
            card.record(n, aid)
            if (card.index != before && !over) player = (player+1) % cards.size
            renew = card.fresh
            rack = if (renew) FULL else standing
        }
    }
}
