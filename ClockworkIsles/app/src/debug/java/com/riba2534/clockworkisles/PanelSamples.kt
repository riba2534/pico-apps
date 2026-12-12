package com.riba2534.clockworkisles

internal fun InkState.choose(name: String): Boolean {
    if (name!="native" && name!="lines" && name!="atlas") return false
    enabled = name!="native"
    withAction = name=="atlas"
    return true
}

internal fun InkState.current() = when {
    !enabled -> "native"
    !available -> "fallback"
    mount?.visible!=true -> "unmounted"
    mount?.withAction==true -> "atlas"
    else -> "lines"
}

/** Compare each step to the next ClockRaw interval by the shared monotonic tick start.
 * Counts app-side Compose draws, not texture uploads or submitted frames. */
internal class PanelSamples(private val emit: (String)->Unit) {
    private val data = StringBuilder(960)
    private var previous: Hud? = null
    private var lastScene = -1L
    private var lastPose = -1L
    private var previousDraws = 0
    private var count = 0
    fun reset() {
        previous=null
        data.setLength(0)
        count=0
    }

    fun observe(phase: String, now: Long, game: Assembly, frame: Hud, draws: Int, written: Boolean, layout: String) {
        val last = previous
        if (count==0) data.append("segment=").append(phase)
        var flags = 0
        if (last?.title!=frame.title) flags = flags or 1
        if (last?.note!=frame.note) flags = flags or 2
        if (last?.complete!=frame.complete || last.hint!=frame.hint) flags = flags or 4
        if (lastScene!=game.sceneMark || lastPose!=game.transformRevision) flags = flags or 8
        if (written) flags = flags or 16
        val micros = (System.nanoTime()-now)/1000
        data.append(' ').append(now).append('/').append(flags).append('/')
            .append(if (last==null) 0 else draws-previousDraws).append('/').append(micros)
            .append('/').append(layout)
        previous=frame
        lastScene=game.sceneMark
        lastPose=game.transformRevision
        previousDraws=draws
        if (++count==16) {
            emit(data.toString())
            data.setLength(0)
            count=0
        }
    }
}
