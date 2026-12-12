package com.riba2534.pulsefoundry

import android.media.AudioTrack
import androidx.compose.runtime.Composable
import com.pico.spatial.core.ecs.SceneUpdateContext

/** Production builds accept only sensor poses and explicit panel strokes. */
@Suppress("UNUSED_PARAMETER","NOTHING_TO_INLINE")
internal object Variant {
    // Inline empty hooks leave no diagnostics or sampling on the production paths.
    inline fun loaded(archive: Archive)=Unit
    inline fun sample(now: Long, context: SceneUpdateContext, chart: Chart?, head: Long)=Unit
    inline fun boundary()=Unit
    inline fun transport(stream: Playback?, paused: Boolean)=Unit
    inline fun closed(track: AudioTrack, head: Head, mix: Mix)=Unit
    inline fun ended(head: Long, chart: Chart)=Unit
    inline fun finished(take: Take)=Unit
    fun view()=P.ZERO
    fun active()=false
    fun reset()=Unit
    fun begin(game: Session)=Unit
    fun update(game: Session, head: Long)=Unit
    @Composable fun Controls()=Unit
}
