package com.riba2534.crimsonloong.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * Full-Stage launch activity.
 * Per PICO Spatial SDK 6.3.4 controller tracking guidance, registers an Activity-level
 * OnBackInvokedCallback so Left Y / Right B system Back mapping never accidentally exits the Stage.
 */
class LaunchActivity : SpatialLaunchActivity() {
    private val backInvokedCallback = OnBackInvokedCallback {
        // Intentionally consumed: Y toggles the spatial console and B cycles viewpoints inside the Stage.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            backInvokedCallback,
        )
    }

    override fun onDestroy() {
        runCatching {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backInvokedCallback)
        }
        super.onDestroy()
    }
}
