package com.riba2534.skycoaster.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.riba2534.skycoaster.BuildConfig
import com.riba2534.skycoaster.MeterTrial

class LaunchActivity : SpatialLaunchActivity() {
    // Android also maps controller B/Y to Back. The Stage consumes their latched edges.
    private val back = OnBackInvokedCallback { }
    override fun onCreate(savedInstanceState: Bundle?) {
        if(BuildConfig.DEBUG) MeterTrial.requested=intent?.getBooleanExtra("sky47Atlas",false)==true
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}
