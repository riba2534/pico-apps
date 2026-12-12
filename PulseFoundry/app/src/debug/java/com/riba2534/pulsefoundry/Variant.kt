package com.riba2534.pulsefoundry

import android.media.AudioTrack
import android.util.Log
import com.pico.spatial.core.ecs.SceneUpdateContext
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp

internal object Variant {
    private var timing by mutableStateOf(false)
    private var stopAtChord=false
    private val stats=Intervals({ timing }) { phase,base,values,delta,count ->
        var start=0
        while(start<count) {
            val end=minOf(count,start+72)
            val row=buildString {
                append("phase=$phase startNs=$base offset=$start ecsNs/runtimeSeconds=")
                for(i in start until end) {
                    if(i!=start) append(',')
                    append(values[i]).append('/').append(delta[i])
                }
            }
            Log.i("PulseIntervals",row)
            start=end
        }
    }
    fun loaded(archive: Archive) {
        Log.i("PulseStudio","ready meshes=${archive.meshes.size} pads=${archive.pads.size}")
    }
    fun sample(now: Long, context: SceneUpdateContext, chart: Chart?, head: Long) {
        val phase=when {
            chart==null -> when(val page=Studio.page) {
                Page.PLAY -> return
                Page.LOADING,Page.PAUSED -> ""
                else -> page.name
            }
            head<chart.start && chart.bars>0 -> "COUNTIN"
            active() -> "REPLAY"
            else -> chart.pick.mode.name
        }
        stats.add(now,context.deltaTime,phase)?.let { Log.i("PulseTiming",it) }
    }
    fun boundary() {
        stats.boundary()?.let { Log.i("PulseTiming",it) }
    }
    fun transport(stream: Playback?, paused: Boolean) {
        val event=if(paused) "pause" else "resume"
        Log.i("PulseAudio","$event frame=${stream?.frame()}")
    }
    fun closed(track: AudioTrack, head: Head, mix: Mix) {
        Log.i("PulseAudio","underruns=${track.underrunCount} playback=${head.value} rendered=${mix.written}")
    }
    fun ended(head: Long, chart: Chart) {
        Log.i("PulseAudio","endFrame=$head chartEnd=${chart.length} updateOvershootFrames=${head-chart.length}")
    }
    fun finished(take: Take) {
        // Only synthetic replay results are used by the controlled review.
        if(!active()) return
        val pick=take.chart.pick
        Log.i("PulseTake","mode=${pick.mode} song=${pick.song} hard=${pick.hard} single=${take.setup.single} " +
            "notes=${take.chart.notes.size} played=${take.played} maxCombo=${take.best} points=${take.points} " +
            "counts=${take.count.joinToString()} assist=${take.assisted}")
    }

    @Volatile private var replay: Showcase?=null
    private var beforeReview: Selection?=null
    private var view by mutableIntStateOf(0)
    private var capture: CaptureRig?=null
    private fun leaveCapture() {
        val rig=capture ?: return
        capture=null
        rig.stop()
        if(rig.ready) Studio.place()
    }
    fun view()=camera(view)
    fun active()=replay!=null
    fun reset() {
        replay=null
        view=0
        stopAtChord=false
        leaveCapture()
        beforeReview?.let { Studio.pick=it }
        beforeReview=null
    }
    fun begin(game: Session) {
        if(active()) game.take.assisted=true else leaveCapture()
    }
    fun update(game: Session, head: Long) {
        replay?.tick(game,head)
        if(!stopAtChord || game.take.played<4) return
        stopAtChord=false
        val pair=game.recent(head).takeLast(2)
        if(pair.size==2 && pair[0].pad==1 && pair[1].pad==0 && pair[0].frame==pair[1].frame) {
            android.util.Log.i("PulseReview","chord=1,0 frame=${pair[0].frame} head=$head")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if(Studio.result===game.take && game.running) Studio.pause("双手同拍 · 已暂停")
            }
        }
    }

    fun review(cmd: String): Boolean {
        when(cmd) {
            "frame" -> {
                if(Studio.page!=Page.HOME || timing || active() || view!=0 ||
                    Studio.setup!=Setup() || capture!=null) return false
                try {
                    capture=CaptureRig()
                    capture?.request()
                } catch (_: Exception) {
                    leaveCapture()
                    return false
                }
            }
            "timing" -> {
                if(Studio.page!=Page.HOME || view!=0 || capture!=null) return false
                timing=true
            }
            "play" -> {
                if(Studio.page!=Page.HOME || Studio.setup!=Setup() || capture?.ready==false) return false
                view=0
                if(capture==null) Studio.place()
                beforeReview=Studio.pick
                Studio.pick=Selection(song=2,hard=true)
                replay=Showcase(crossed=true)
                stopAtChord=!timing
                Studio.start(Mode.SONG)
                if(Studio.page!=Page.PLAY) reset()
                return Studio.page==Page.PLAY
            }
            "seat","whole","skin","brass" -> {
                if(!active() || Studio.page!=Page.PLAY) return false
                capture?.let { return it.place(cmd) }
                view=listOf("seat","whole","skin","brass").indexOf(cmd)
                Studio.place()
            }
            "resume" -> {
                if(!active() || Studio.page!=Page.PAUSED) return false
                Studio.resume()
                return Studio.page==Page.PLAY
            }
            "retry" -> {
                if(!active() || Studio.page!=Page.FINISHED) return false
                Studio.start(Mode.SONG)
                return Studio.page==Page.PLAY && Studio.result?.points==0
            }
            else -> return false
        }
        return true
    }

    @Composable fun Controls() {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Key("机位 · "+listOf("座位","整套","鼓皮","镲片","背面")[view]) {
                leaveCapture()
                view=(view+1)%5
                Studio.place()
            }
            Key("演示回放") {
                leaveCapture()
                replay=Showcase()
                Studio.start(Mode.SONG)
            }
            Key("交叉回放") {
                leaveCapture()
                replay=Showcase(crossed=true)
                Studio.start(Mode.SONG)
            }
            Key(if(timing) "计时中" else "取图模式") { leaveCapture(); timing=!timing }
        }
    }
}
