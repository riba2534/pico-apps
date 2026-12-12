package com.riba2534.pulsefoundry

import kotlin.math.*

const val RATE = 48_000
const val MS = RATE/1000
val names = listOf("踩镲","军鼓","通鼓","落地鼓","叮叮镲")
enum class Mode { FREE, LESSON, SONG, LOOP, SYNC }
data class Tune(val title: String, val style: String, val bpm: Int, val roots: IntArray, val melody: IntArray)
val album = listOf(
    Tune("蓝线滑行","慢拍灵魂",86,intArrayOf(36,33,29,31),intArrayOf(7,10,12,15,10,9,7,3)),
    Tune("跑道十七","切分放克",108,intArrayOf(38,41,36,33),intArrayOf(12,15,17,10,7,5,3,10)),
    Tune("云层之上","疾速合成",138,intArrayOf(33,29,36,31),intArrayOf(7,12,14,15,19,17,14,10))
)
val lessons = listOf("军鼓四拍 · 用腕轻敲，抬高两厘米","军鼓和落地鼓 · 看颜色交替敲",
    "从左到右 · 试试通鼓和镲片","连奏 · 两个圈同落时双手齐敲")
data class Selection(val mode: Mode=Mode.SONG, val song: Int=0, val hard: Boolean=false,
                     val section: Int=0, val lesson: Int=0)
data class Note(val frame: Long, val pad: Int, val bar: Int)
data class MusicEvent(val frame: Long, val sound: Int, val gain: Float, val pan: Float=0f)

/** Positions are rational offsets from the downbeat, never sums of rounded step durations. */
class Chart(val pick: Selection, val single: Boolean=false) {
    val tune = album[pick.song]
    val bpm = when(pick.mode) {
        Mode.LESSON -> 60+pick.lesson*12
        Mode.SYNC -> 90
        else -> tune.bpm
    }
    val bars = when(pick.mode) {
        Mode.SONG -> 24
        Mode.LESSON, Mode.LOOP -> 4
        Mode.SYNC -> 5
        Mode.FREE -> 0
    }
    private val steps = if (pick.song==0 && pick.mode!=Mode.LESSON) 12 else 16
    val beat = RATE*60.0/bpm
    fun sample(step: Int) = ((4.0+step*4.0/steps)*beat).roundToLong()
    val length = if (bars==0) Long.MAX_VALUE else sample(bars*steps)+RATE
    val start = sample(0)
    val notes = ArrayList<Note>()
    val backing = ArrayList<MusicEvent>()
    val window = MS * if (pick.hard && pick.mode!=Mode.LESSON) 93 else 135

    init {
        if (bars>0) {
            for (i in 0..3) backing += MusicEvent((beat*i).roundToLong(),if (i==0) 7 else 6,.58f)
            for (bar in 0 until bars) {
                val original = if (pick.mode==Mode.LOOP) pick.section*4+bar else bar
                val chord = tune.roots[(original/2)%4]
                val part = original/8
                for (s in 0 until steps) {
                    val at = sample(bar*steps+s)
                    val quarter = s%(steps/4)==0
                    val b = s*4/steps
                    fun drum(id: Int) {
                        val prev = notes.lastOrNull()
                        val lane=if(single && id!=1) 3 else id
                        if (single && prev!=null) {
                            val separation=if(pick.hard && lane==prev.pad) .49 else .90
                            if(at-prev.frame < separation*beat) return
                        }
                        notes.add(Note(at,lane,bar))
                    }
                    fun play(sound: Int,gain: Float,pan: Float=0f) {
                        backing.add(MusicEvent(at,sound,gain,pan))
                    }
                    when (pick.mode) {
                        Mode.FREE -> Unit
                        Mode.SYNC -> if (quarter) {
                            drum(1)
                            play(7,.75f)
                        }
                        Mode.LESSON -> if (quarter) {
                            play(if (b==0) 7 else 6,.38f)
                            val id = when(pick.lesson) {
                                0 -> 1
                                1 -> if (b%2==0) 1 else 3
                                2 -> intArrayOf(0,1,2,4)[b]
                                else -> intArrayOf(3,1,2,1)[b]
                            }
                            drum(id)
                            if (pick.lesson==3 && b==0 && !single) drum(0)
                        }
                        else -> {
                            val bass = when(pick.song) {
                                0 -> s==0 || s==6 || (part>0 && s==11)
                                1 -> s==0 || s==7 || s==10 || (part!=1 && s==14)
                                else -> quarter
                            }
                            if (bass) {
                                play(5,.62f)
                                play(10+chord+if (s==0) 0 else if (b==3) 7 else 12,.48f,-.12f)
                            }
                            if (s==0 || (b==2 && quarter && part>0)) {
                                for (offset in listOf(0,if (chord==29 || chord==36) 4 else 3,7,14))
                                    play(100+chord+offset,.155f,(offset-7)*.09f)
                            }
                            val lead = when(pick.song) {
                                0 -> s==2 || s==5 || s==9 || (part==2 && s==11)
                                1 -> s==3 || s==6 || s==10 || s==13
                                else -> s%2==1 && (s<9 || part>0)
                            }
                            if (lead && (original%4!=3 || b<2)) {
                                val idx=(s+original*3+part)%8
                                play(200+chord+tune.melody[idx],if(pick.song==2) .19f else .25f,if (s%3==0) .3f else -.23f)
                            }
                            val fill=original%4==3 && b>=2
                            val subdivision=when {
                                fill || pick.song==0 -> 2
                                pick.song==1 && b==3 -> 3
                                pick.song==2 && b==2 && part==2 -> 1
                                else -> 2
                            }
                            if (quarter) {
                                val main = when {
                                    fill -> if (b==2) 2 else 3
                                    b%2==1 -> 1
                                    original%4==0 && b==0 -> 4
                                    else -> when(pick.song) {
                                        0 -> if (part==1) 2 else 3
                                        1 -> if (b==0) 0 else 3
                                        else -> if (part==0 || b==0) 3 else 2
                                    }
                                }
                                drum(main)
                                if (pick.hard && !single && !fill && main!=0 && main!=4 && b%2==1) drum(0)
                            } else if (pick.hard && (s%(steps/4)==subdivision) && (part>0 || fill || b%2==0)) {
                                drum(if (fill) (if (b==2) 1 else 4) else if (pick.song==1 && b==1) 2 else 0)
                            }
                        }
                    }
                }
            }
        }
    }

    fun progress(head: Long) = if (bars==0) 0f else (head.toFloat()/length).coerceIn(0f,1f)
}

enum class Verdict(val label: String) {
    EXACT("正拍"), EARLY("偏早"), LATE("偏晚"), EXTRA("错拍"), MISS("漏拍"), FREE("自由")
}

/** Ordered timeout scan consumes every missed note even across a long rendering stall. */
class Take(val chart: Chart, val setup: Setup) {
    private val consumed = BooleanArray(chart.notes.size)
    private var first = 0
    var combo=0
        private set
    var best=0
        private set
    var points=0
        private set
    var lastError=0
        private set
    val count=IntArray(Verdict.entries.size)
    private val calibration=ArrayList<Int>()
    val correction: Int? get() {
        if(calibration.size<4) return null
        val sorted=calibration.sorted()
        val mid=sorted.size/2
        val median=(sorted[(sorted.size-1)/2]+sorted[mid])/2.0
        return median.roundToInt().coerceIn(-180,180)
    }
    val played get() = count[0]+count[1]+count[2]
    val percent get() = played*100/max(1,chart.notes.size)
    var last = Verdict.FREE
        private set
    var assisted=false
    // Opening the controls alone must not bypass controller loss or convert a real score.
    fun usingPanel(visible: Boolean)=visible && assisted
    fun visible(head: Long, end: Long, show: (Note)->Unit) {
        for (i in first until consumed.size) {
            val n=chart.notes[i]
            if(n.frame>end) break
            if(!consumed[i] && n.frame>=head-MS*70) show(n)
        }
    }

    private fun finish(v: Verdict): Verdict {
        count[v.ordinal]++
        last=v
        when(v) {
            Verdict.MISS,Verdict.EXTRA -> combo=0
            Verdict.FREE -> Unit
            else -> {
                combo++
                best=max(best,combo)
                points+=(if (v==Verdict.EXACT) 100 else 60)+min(combo,25)
            }
        }
        return v
    }

    private val offset = if(chart.pick.mode==Mode.SYNC) 0 else setup.delayMs*MS
    private val window = if(chart.pick.mode==Mode.SYNC) 260*MS else chart.window

    fun advance(head: Long) {
        while(first<consumed.size) {
            if (!consumed[first]) {
                if(chart.notes[first].frame+window>=head-offset) break
                consumed[first]=true
                finish(Verdict.MISS)
            }
            first++
        }
    }

    fun judge(hit: Strike): Verdict {
        if (chart.bars==0) return finish(Verdict.FREE)
        advance(hit.frame)
        var nearest=-1
        var err=Long.MAX_VALUE
        for(i in first until consumed.size) {
            val note=chart.notes[i]
            val diff=hit.frame-offset-note.frame
            if(diff < -window) break
            if(!consumed[i] && note.pad==hit.pad && abs(diff)<=window && abs(diff)<abs(err)) {
                nearest=i
                err=diff
            }
        }
        if(nearest<0) return finish(Verdict.EXTRA)
        consumed[nearest]=true
        lastError=(err.toDouble()/MS).roundToInt()
        if(chart.pick.mode==Mode.SYNC) calibration.add(lastError)
        return finish(when {
            abs(err)<=MS*39 -> Verdict.EXACT
            err<0 -> Verdict.EARLY
            else -> Verdict.LATE
        })
    }
}
