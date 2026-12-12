package com.riba2534.stardrift.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.riba2534.stardrift.HudProbe

class LaunchActivity : SpatialLaunchActivity() {
    private val consumeBack = OnBackInvokedCallback { /* B and Y are controller actions. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (HudProbe.ENABLED) HudProbe.launch(intent)
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, consumeBack)
    }

    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(consumeBack)
        super.onDestroy()
    }
}
