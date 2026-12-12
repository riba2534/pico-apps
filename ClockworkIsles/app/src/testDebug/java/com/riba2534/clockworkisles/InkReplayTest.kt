package com.riba2534.clockworkisles

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import org.junit.Assert.*
import org.junit.Test

class InkReplayTest {
    @Test fun textSlotsAndNativeControlsHaveDifferentDrawDependencies() {
        val observer = SnapshotStateObserver { it() }
        val hit = mutableSetOf<String>()
        val change: (String)->Unit = { hit.add(it) }
        val hud = FolioState()
        val show = Showcase(BenchTest.designs) {}
        val mesh = InkMesh(GlyphBook(BenchTest.designs))
        val box = InkBox(0f,0f,.8f,.036f)
        val layout = InkLayout(box,box,box)
        observer.start()
        try {
            for (hz in listOf(24,60,72,90,120)) {
                show.start("play")
                hud.sync(show.game,true)
                mesh.update(hud.frame,layout)
                var transitions = 0
                var buttons = 0
                var paired = 0
                var before = false
                repeat(15*hz) {
                    observer.observeReads("body",change) { hud.stopped || hud.split || hud.inspecting }
                    observer.observeReads("label",change) { hud.title to hud.note }
                    observer.observeReads("action",change) { primaryLabel(hud.complete,hud.hint,hud.displayed) }
                    hit.clear()
                    show.advance(1f/hz)
                    hud.sync(show.game,true)
                    Snapshot.sendApplyNotifications()
                    assertFalse("static controls invalidated", "body" in hit)
                    val updated = mesh.update(hud.frame,layout)
                    assertEquals(hit.isNotEmpty(),updated)
                    if (updated) transitions++
                    if ("action" in hit) buttons++
                    if (before && "action" in hit) paired++
                    before = "action" in hit
                }
                assertTrue(transitions>buttons && buttons>=6 && paired>=3)
            }
        } finally {
            observer.stop()
        }
    }
}
