package com.riba2534.skycoaster

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.riba2534.skycoaster.content.MeterFields
import com.riba2534.skycoaster.model.Phase
import org.junit.Assert.assertEquals
import org.junit.Test

class MeterTest {
    @Test fun invalidateOnlyChangedReadings() {
        val panel=mutableStateOf(Panel(phase=Phase.MOVING,challenge=true))
        val h=MeterFields { panel.value }
        val dirty=mutableSetOf<String>()
        val observer=SnapshotStateObserver { it() }
        val changed: (String)->Unit = { dirty.add(it) }
        fun publish(next: Panel,vararg expected: String) {
            observer.observeReads("row",changed) { h.challenge }
            observer.observeReads("notice",changed) { h.notice }
            observer.observeReads("motion",changed) { h.speed to h.height }
            observer.observeReads("score",changed) { h.hits to h.score }
            observer.observeReads("shutter",changed) { h.cue to h.ready }
            dirty.clear()
            panel.value=next
            Snapshot.sendApplyNotifications()
            assertEquals(expected.toSet(),dirty)
            assertEquals(next.challenge,h.challenge)
            assertEquals(next.notice,h.notice)
            assertEquals(next.speed to next.height,h.speed to h.height)
            assertEquals(next.hits to next.score,h.hits to h.score)
            assertEquals(next.cue to next.ready,h.cue to h.ready)
        }
        observer.start()
        try {
            publish(panel.value.copy(notice="链条爬升",speed=24,height=33),"notice","motion")
            publish(panel.value.copy(height=34),"motion")
            publish(panel.value.copy(speed=37),"motion")
            publish(panel.value.copy(cue="距环 28 m"),"shutter")
            publish(panel.value.copy(cue="现在拍摄",ready=true),"shutter")
            publish(panel.value.copy(cue="正中  +150",hits=1,score=150),"shutter","score")
            publish(panel.value.copy(ready=false),"shutter")
            publish(panel.value.copy())
            publish(Panel(phase=Phase.LOCKING,notice="压杆锁定中"),"row","notice","motion","shutter","score")
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}
