package com.riba2534.lanternlanes

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.riba2534.lanternlanes.game.*
import kotlin.math.*

class Audio(private val context: Context) {
    private val pool=SoundPool.Builder().setMaxStreams(8).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private fun load(file: String)=context.assets.openFd("$file.wav").use { pool.load(it,1) }
    private val roll=load("roll")
    private val wood=load("wood")
    private val floor=load("floor")
    private val gate=load("gate")
    private val chord=load("chime")
    private val grip=load("grip")
    private var stream=0
    private var previous=Phase.READY
    private var next=0.0
    private var impactTime=0.0
    private var gutter=false

    private fun stopRoll() {
        if (stream!=0) pool.stop(stream)
        stream=0
    }
    fun quiet() {
        stopRoll()
        pool.autoPause()
    }
    fun release()=pool.release()

    fun update(g: Game, now: Double, buzz: (Int,Int)->Unit) {
        val lane=g.lane
        if (g.stage!=previous) {
            when (g.stage) {
                Phase.HELD -> { pool.play(grip,.50f,.50f,1,0,1f); buzz(45,21) }
                Phase.ROLL -> gutter=false
                Phase.SWEEP -> {
                    pool.play(gate,.21f,.23f,1,0,.88f)
                    if (lane.remaining==0) pool.play(chord,.46f,.46f,1,0,1f)
                }
                Phase.DONE -> pool.play(chord,.5f,.5f,1,0,1.2f)
                else -> Unit
            }
            previous=g.stage
        }
        if (g.stage!=Phase.ROLL || lane.z< -19.95 || lane.y>.12) stopRoll()
        else if (now>=next) {
            val gain=(.71/(1+.154*max(.0,1-lane.z))).toFloat()
            val pan=(lane.x*.52).toFloat().coerceIn(-.5f,.5f)
            val speed=(-lane.vz/7).toFloat().coerceIn(.55f,1.6f)
            if(stream==0) stream=pool.play(roll,gain,gain,2,-1,speed)
            pool.setVolume(stream,gain*(1-pan),gain*(1+pan))
            pool.setRate(stream,speed)
            next=now+.04
        }
        if (g.stage==Phase.ROLL && lane.gutter && !gutter) {
            pool.play(gate,.4f,.4f,1,0,.70f)
            buzz(68,62)
            gutter=true
        }
        if (lane.impact>.08 && now>=impactTime) {
            val a=sqrt(lane.impact/36).coerceIn(.13,1.0)
            val level=(a*.87).toFloat()
            pool.play(if (lane.z> -17) floor else wood,level,level,2,0,(1.21-.4*a).toFloat())
            buzz((210*a).toInt(),(18+45*a).toInt())
            impactTime=now+.033
            lane.impact=0.0
        }
    }
}
