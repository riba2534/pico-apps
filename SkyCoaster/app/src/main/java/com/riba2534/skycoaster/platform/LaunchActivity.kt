package com.riba2534.skycoaster.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    // Android also maps controller B/Y to Back. The Stage consumes their latched edges.
    private val back = OnBackInvokedCallback { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}
