package com.riba2534.tidepong

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import kotlin.math.*

class Sound(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(7).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private fun load(ctx: Context, name: String) =
        ctx.assets.openFd("$name.wav").use { pool.load(it,1) }
    private val wood = load(context,"wood")
    private val mesh = load(context,"mesh")
    private val bat = load(context,"bat")

    fun play(ear: Pose, point: V, hit: Hit, power: Double) {
        val source = ear.q.inverse().rotate(point-ear.p)
        val range = source.length()
        val pan = (.97*source.x/max(range,.1)).coerceIn(-.98,.98)
        val gain = (.22+.105*power).coerceAtMost(.96)/(1+.22*range)
        val id = when (hit) {
            Hit.NEAR, Hit.FAR -> bat
            Hit.NET, Hit.POST -> mesh
            else -> wood
        }
        val rate = (.91+power*.025).coerceIn(.87,1.28).toFloat()
        pool.play(id,(gain*sqrt(.5-.5*pan)).toFloat(),(gain*sqrt(.5+.5*pan)).toFloat(),1,0,rate)
    }

    fun pause() = pool.autoPause()
    fun resume() = pool.autoResume()
    fun release() = pool.release()
}
