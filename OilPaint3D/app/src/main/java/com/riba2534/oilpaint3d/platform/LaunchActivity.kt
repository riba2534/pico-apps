package com.riba2534.oilpaint3d.platform

import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * Spatial Stage launch host with Activity-level OnBackInvokedCallback defense so
 * Left Y / Right B controller buttons never accidentally exit the Full Stage even
 * when an AttachmentPanel holds input focus.
 */
class LaunchActivity : SpatialLaunchActivity() {
    private var backCallback: OnBackInvokedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cb = OnBackInvokedCallback {
            // Intentionally consumed: Left Y toggles HUD, Right B toggles Step-Back / switches scene.
        }
        backCallback = cb
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            cb,
        )
    }

    override fun onDestroy() {
        backCallback?.let { cb ->
            runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb) }
        }
        backCallback = null
        super.onDestroy()
    }
}
