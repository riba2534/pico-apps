package com.riba2534.clockworkisles

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import org.junit.Assert.*
import org.junit.Test

class FolioStateTest {
    @Test fun ownerAndDemoSwitchRefreshEvenAtIdenticalMarks() {
        val hud = FolioState()
        val games = titles.indices.map { level -> Assembly(Ledger(BenchTest.designs).apply { this.level=level }) }
        for (game in games) {
            assertTrue(hud.sync(game,false))
            assertEquals(Hud.snapshot(game),hud.frame)
            assertFalse(hud.sync(game,false))
            assertTrue(hud.sync(game,true))
            assertTrue(hud.title.startsWith("演示 · "))
            assertTrue(hud.sync(game,false))
            assertEquals(Hud.snapshot(game),hud.frame)
        }
    }

    @Test fun textAndPrimaryActionDoNotInvalidateTheWholeMenu() {
        val hud = FolioState()
        val observed = mutableSetOf<String>()
        val changed: (String)->Unit = { observed.add(it) }
        val observer = SnapshotStateObserver { it() }
        fun publish(next: Hud, vararg expected: String) {
            observer.observeReads("menu",changed) { hud.stopped || hud.split || hud.inspecting }
            observer.observeReads("heading",changed) { hud.title }
            observer.observeReads("message",changed) { hud.note }
            observer.observeReads("action",changed) { hud.complete || hud.hint }
            observer.observeReads("helper",changed) { hud.helper }
            observer.observeReads("tools",changed) { hud.muted to hud.displayed }
            observed.clear()
            hud.frame = next
            Snapshot.sendApplyNotifications()
            assertEquals(expected.toSet(),observed)
            assertEquals(next,Hud(hud.title,hud.note,hud.helper,hud.complete,hud.stopped,hud.muted,
                hud.hint,hud.split,hud.inspecting,hud.displayed))
        }
        observer.start()
        try {
            publish(Hud(note=Fit.WRONG.feedback),"message")
            publish(Hud(note=Fit.READY.feedback),"message")
            publish(hud.frame.copy())
            publish(hud.frame.copy(title="水磨坊",note="已就位"),"heading","message")
            publish(hud.frame.copy(complete=true),"action")
            publish(hud.frame.copy(complete=false,muted=true,displayed=true),"action","tools")
            publish(hud.frame.copy(helper="转向",stopped=true,hint=true),"helper","menu","action")
            publish(hud.frame.copy(stopped=false,split=true),"menu")
            publish(hud.frame.copy(split=false,inspecting=true),"menu")
        } finally {
            observer.stop()
        }
    }
}
