package com.riba2534.pulsefoundry

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

/** Exercise the app's SharedPreferences calls. Like Android, getInt rejects non-integers. */
internal class MemoryTakes(vararg data: Pair<String,Any>) {
    val values=mutableMapOf(*data)
    var writes=0
    private val pending=mutableMapOf<String,Int>()
    private val editor=Proxy.newProxyInstance(javaClass.classLoader,
        arrayOf(SharedPreferences.Editor::class.java)) { self,method,args ->
        when(method.name) {
            "putInt" -> { pending[args[0] as String]=args[1] as Int; self }
            "apply" -> { values.putAll(pending); pending.clear(); writes++; null }
            else -> error(method.name)
        }
    } as SharedPreferences.Editor

    fun open()=Proxy.newProxyInstance(javaClass.classLoader,
        arrayOf(SharedPreferences::class.java)) { _,method,args ->
        when(method.name) {
            "getInt" -> (values[args[0] as String] ?: args[1]) as Int
            "edit" -> editor
            else -> error(method.name)
        }
    } as SharedPreferences
}

class TakesTest {
    @Test fun badSongKeepsLessonAndOtherDataOnEveryRead() {
        for(bad in listOf(-1,album.size,Int.MIN_VALUE,Int.MAX_VALUE,1L,"1",true)) {
            val data=MemoryTakes("song" to bad,"class" to 3,"mute" to true,"best_2_true_false_false" to 425)
            val initial=data.values.toMap()
            repeat(2) {
                val pick=data.open().selection()
                assertEquals(Selection(lesson=3),pick)
                assertSame(album.first(),Chart(pick).tune)
                assertEquals(lessons.last(),lessons[pick.lesson])
            }
            assertEquals(initial,data.values)
            assertEquals(0,data.writes)
            data.open().remember(data.open().selection(),false)
            assertEquals(initial+("song" to 0),data.values)
            assertEquals(Selection(lesson=3),data.open().selection())
        }
    }

    @Test fun badLessonKeepsSongAndStartsLessonOne() {
        for(bad in listOf(-1,lessons.size,Int.MIN_VALUE,Int.MAX_VALUE,0.0f,"3",false)) {
            val data=MemoryTakes("class" to bad,"song" to 2,"one" to true,"delay" to -36)
            val initial=data.values.toMap()
            val pick=data.open().selection()
            assertEquals(Selection(song=2),pick)
            assertEquals(lessons.first(),lessons[pick.lesson])
            assertEquals(60,Chart(pick.copy(mode=Mode.LESSON)).bpm)
            assertEquals(initial,data.values)
            data.open().remember(pick,false)
            assertEquals(initial+("class" to 0),data.values)
            assertEquals(pick,data.open().selection())
        }
    }

    @Test fun missingOrBothInvalidAndAllValidPairsRoundTrip() {
        assertEquals(Selection(),MemoryTakes().open().selection())
        val data=MemoryTakes("class" to 4,"song" to -1,"height" to -.02f)
        assertEquals(Selection(),data.open().selection())
        for(song in album.indices) for(lesson in lessons.indices) {
            val pick=Selection(song=song,lesson=lesson)
            data.open().remember(pick,false)
            assertEquals(pick,data.open().selection())
            assertEquals(-.02f,data.values["height"])
        }
        println("takes validPairs=${album.size*lessons.size} missing=default invalid=per-key")
    }

    private fun scored(pick: Selection,single: Boolean,assisted: Boolean,n: Int): Take {
        val t=Take(Chart(pick,single),Setup(single=single))
        t.assisted=assisted
        t.chart.notes.take(n).forEach { t.judge(Strike(0,it.pad,it.frame,1f,false)) }
        t.advance(t.chart.length)
        return t
    }

    @Test fun oldRecordKeysRemainSeparateAndLowerScoreNeverOverwrites() {
        val data=MemoryTakes("best_1_true_false_true" to 50000,"calm" to true)
        val all=listOf(false,true)
        val expected=data.values.toMutableMap()
        var n=1
        for(song in album.indices) for(hard in all) for(single in all) for(assisted in all) {
            val pick=Selection(song=song,hard=hard)
            val t=scored(pick,single,assisted,++n)
            val key="best_${song}_${hard}_${single}_${assisted}"
            val best=maxOf(t.points,expected[key] as? Int ?: 0)
            expected[key]=best
            assertEquals(best,data.open().bestFor(t,false))
            assertEquals(best,data.open().bestFor(scored(pick,single,assisted,1),false))
            assertEquals(expected,data.values)
        }
        assertEquals(23,data.writes)
        println("takes ranks=24 retainedHigher=1 improved=23 lowerWrites=0")
    }

    @Test fun practiceAndReplayNeverChangePreferencesOrRanks() {
        val data=MemoryTakes("song" to 1,"class" to 2,"best_2_true_false_true" to 10,"size" to .9f)
        val initial=data.values.toMap()
        val pick=Selection(song=2,hard=true)
        for(mode in Mode.entries.filter { it!=Mode.SONG }) {
            assertEquals(0,data.open().bestFor(scored(pick.copy(mode=mode),false,false,3),false))
        }
        data.open().remember(pick,true)
        assertEquals(0,data.open().bestFor(scored(pick,false,true,5),true))
        assertEquals(Selection(song=1,lesson=2),data.open().selection())
        assertEquals(0,data.writes)
        assertEquals(initial,data.values)
    }
}
