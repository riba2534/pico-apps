package com.riba2534.pulsefoundry

import android.content.SharedPreferences
import androidx.core.content.edit

/** Keep the original takes keys. Loading or watching a replay never rewrites a profile. */
internal fun SharedPreferences.selection(): Selection {
    fun index(key: String, valid: IntRange): Int {
        val value=try { getInt(key,0) } catch (_: ClassCastException) { return 0 }
        return if(value in valid) value else 0
    }
    return Selection(song=index("song",album.indices),lesson=index("class",lessons.indices))
}

internal fun SharedPreferences.remember(pick: Selection, replay: Boolean) {
    if(replay) return
    edit {
        putInt("song",pick.song)
        putInt("class",pick.lesson)
    }
}

internal fun SharedPreferences.bestFor(take: Take, replay: Boolean): Int {
    val pick=take.chart.pick
    if(replay || pick.mode!=Mode.SONG) return 0
    val key="best_${pick.song}_${pick.hard}_${take.setup.single}_${take.assisted}"
    val best=getInt(key,0)
    if(best>=take.points) return best
    edit { putInt(key,take.points) }
    return take.points
}
