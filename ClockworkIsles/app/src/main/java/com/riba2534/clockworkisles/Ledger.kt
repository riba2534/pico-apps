package com.riba2534.clockworkisles

import java.util.zip.CRC32

/** One independent reversible timeline per object. Completed shelves survive replay. */
class Page(private val parts: List<Part>) {
    val past = mutableListOf<Int>()
    val future = mutableListOf<Int>()
    var assisted = false
    var replay = 0
    var record = 0 // bit 0 controller, bit 1 assisted
    var displayed = false
    var mask = 0
        private set
    val done get() = past.size == parts.size

    fun commit(i: Int, helper: Boolean = false) {
        require(parts[i].open(mask))
        past.add(i)
        mask = mask or parts[i].bit
        assisted = assisted || helper
        future.clear()
        if (done) record = record or if (assisted) 2 else 1
    }

    fun undo(): Boolean {
        val i = past.removeLastOrNull() ?: return false
        mask = mask xor parts[i].bit
        future.add(i)
        return true
    }

    fun redo(): Boolean {
        val i = future.removeLastOrNull() ?: return false
        check(parts[i].open(mask))
        past.add(i)
        mask = mask or parts[i].bit
        return true
    }

    fun reset() {
        past.clear()
        future.clear()
        mask = 0
        assisted = false
        replay = (replay+1)%8
    }

    fun encode() = listOf(past.joinToString(""), future.joinToString(""), assisted, replay, record, displayed)
        .joinToString(",")

    fun decode(s: String) {
        val f = s.split(',')
        require(f.size==6 && f[0].length+f[1].length<=parts.size)
        assisted = f[2].toBooleanStrict()
        for (k in f[0]+f[1].reversed()) commit(k.digitToInt())
        repeat(f[1].length) { undo() }
        replay = f[3].toInt().also { require(it in 0..7) }
        val stored = f[4].toInt()
        require(stored in 0..3 && record and stored==record)
        record = stored
        displayed = f[5].toBooleanStrict()
        require(!displayed || record!=0)
    }
}

class Ledger(val layouts: List<List<Part>>) {
    val pages = layouts.map { Page(it) }
    var level = 0
    var muted = false
    var generation = 0L
    val page get() = pages[level]
    val parts get() = layouts[level]
    fun encode(): String {
        val s = "3|$generation|$level|$muted|" + pages.joinToString("|") { it.encode() }
        return "$s|" + crc(s)
    }
    companion object {
        fun crc(s: String) = CRC32().run { update(s.encodeToByteArray()); value }
        fun restore(layouts: List<List<Part>>, vararg slots: String?): Ledger {
            return slots.mapNotNull { raw ->
                runCatching {
                    require(raw!=null && raw.length<=512)
                    val f = raw.split('|')
                    require(f.size==8 && f[0]=="3" && crc(raw.substringBeforeLast('|'))==f.last().toLong())
                    Ledger(layouts).apply {
                        generation = f[1].toLong().also { require(it in 0 until Long.MAX_VALUE) }
                        level = f[2].toInt().also { require(it in pages.indices) }
                        muted = f[3].toBooleanStrict()
                        pages.forEachIndexed { i,p -> p.decode(f[4+i]) }
                    }
                }.getOrNull()
            }.maxByOrNull { it.generation } ?: Ledger(layouts)
        }
    }
}
