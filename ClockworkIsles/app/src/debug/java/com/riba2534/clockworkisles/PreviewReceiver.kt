package com.riba2534.clockworkisles

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** This receiver can select a fixed debug-only scene, never write a player's ledger. */
class PreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = BenchSystem.session?.get() ?: return
        val mode = intent.getStringExtra("mode") ?: return
        if (mode !in Showcase.modes) return
        val capture = intent.getBooleanExtra("capture",false)
        val labels = intent.getStringExtra("labels") ?: DEFAULT_LABELS
        session.commands.offer { session.hooks.request(session,it,mode,capture,labels) }
    }
}
