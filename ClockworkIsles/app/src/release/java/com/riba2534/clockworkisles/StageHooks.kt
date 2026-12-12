package com.riba2534.clockworkisles

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.pico.spatial.tracking.DataProvider

internal const val PREPARE_INK = false

@Suppress("UNUSED_PARAMETER")
class StageHooks {
    fun Modifier.observePanel() = this
    fun afterFrame(session: Session, game: Assembly, now: Long, updated: Boolean) = Unit
    private val clock = FrameClock()
    fun elapsed(now: Long, sdk: Float) = clock.begin(now)
    fun trackingStarted(controllers: DataProvider.StartResult?, headset: DataProvider.StartResult?) = Unit
    fun ready(layouts: List<List<Part>>) = Unit
    fun loadFailed(error: Exception) = Unit

    fun initialAnchor(head: Pose, view: V) = anchor(head,view)
    fun active(game: Assembly) = game
    fun step(game: Assembly, dt: Float, now: Long, sdk: Float) = false
    fun pointer(): Hand? = null
    fun reset(session: Session) = Unit
    @Composable fun Tools(session: Session) = Unit
}
