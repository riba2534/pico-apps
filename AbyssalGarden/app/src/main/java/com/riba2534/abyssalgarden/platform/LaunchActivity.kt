package com.riba2534.abyssalgarden.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.riba2534.abyssalgarden.AbyssalController

/**
 * Spatial host Activity. Per PICO Spatial SDK 6.3.4 ControllerTracking documentation,
 * registers an [OnBackInvokedCallback] so pressing Left Y / Right B (mapped by PICO OS to
 * Android Back) never exits the immersive Stage, delegating cleanly to [AbyssalController].
 */
class LaunchActivity : SpatialLaunchActivity() {

    private val backCallback = OnBackInvokedCallback {
        AbyssalController.onSystemBack()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            backCallback,
        )
    }

    override fun onDestroy() {
        runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback) }
        super.onDestroy()
    }
}
