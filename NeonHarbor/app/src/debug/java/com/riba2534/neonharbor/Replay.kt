package com.riba2534.neonharbor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Shell-only replay conveniences. No arbitrary coordinates, file or network inputs. */
class Replay : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.riba2534.neonharbor.DEBUG_REPLAY" ||
            intent.component?.className != Replay::class.java.name) {
            Log.w(TAG, "replay rejected envelope")
            return
        }
        val command = intent.getStringExtra("cmd")
        val mark = intent.getIntExtra("mark", 0)
        val key = ReviewPlan.key(command,mark)
        val framing = intent.getStringExtra("framing")
        val fixed = framing == "fixed"
        val validFrame = when (framing) {
            null -> !intent.hasExtra("framing")
            "board" -> key != null && ReviewPlan.boardPitch(key,true) != null
            "fixed" -> key == "open" || key == "close"
            else -> false
        }
        if (key == null || !validFrame) {
            Log.w(TAG, "replay rejected parameters")
            return
        }
        val session = HarborSystem.current
        Log.i(TAG, "received=$key mark=$mark stage=${session != null}")
        if (session == null) return
        session.command(key,condition = { run ->
            val allowed = when {
                fixed -> !run.paused && ReviewPlan.fixedPanel(key,run.walk,session.visiblePanel)
                framing == "board" -> !run.paused && ReviewPlan.boardPitch(key,run.walk.seated) != null
                else -> true
            }
            if (!allowed) Log.w(TAG,"replay rejected position mark=$mark")
            allowed
        }) { game ->
            if (key == "trace" && !game.paused) {
                session.probe.observe = Capture { Log.i(TAG, it) }::tick
            }
            val w = game.walk
            val path = when (key) {
                "backstep" -> if (!game.paused && session.visiblePanel == Panel.TIP &&
                    ReviewPlan.backstep(w)) "pass" else "blocked"
                "under", "climb", "cross", "descend" ->
                    if (!game.paused && circuit(w, key)) "pass" else "blocked"
                else -> "none"
            }
            val target = if (framing == "board") {
                ReviewPlan.boardPitch(key,w.seated) ?: return@command
            } else ReviewPlan.pitch(key, w.seated)
            val tilt = if (target != null && !game.paused) {
                session.head.origin.align(session.head,target) ?: run {
                    Log.w(TAG,"replay rejected no-pose mark=$mark")
                    return@command
                }
            } else 0f
            if (framing != null && !game.paused) {
                session.probe.arm(mark, if (key == "open") Panel.MAP else Panel.TIP,session,game)
            }
            Log.i(TAG, "applied=$key x=${w.x} z=${w.z} floor=${w.floor} eye=${w.eye} yaw=${w.yaw} " +
                "restored=${game.restored} channel=${game.channel} paused=${game.paused} mark=$mark path=$path previousPanel=${session.visiblePanel} tilt=$tilt result=${game.message}")
        }
    }
}
