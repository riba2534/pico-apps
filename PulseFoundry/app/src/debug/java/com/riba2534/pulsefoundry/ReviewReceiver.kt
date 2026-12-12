package com.riba2534.pulsefoundry

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Explicit shell-only commands target an already loaded debug stage. */
class ReviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id=intent.getIntExtra("step",0)
        if(id !in 1..40 || intent.component?.packageName!=context.packageName) return
        val cmd=intent.getStringExtra("cmd") ?: return
        val ok=Variant.review(cmd)
        Log.i("PulseReview","step=$id ok=$ok page=${Studio.page}")
    }
}
