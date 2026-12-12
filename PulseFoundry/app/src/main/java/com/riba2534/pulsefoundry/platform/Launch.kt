package com.riba2534.pulsefoundry.platform

import android.app.Application
import android.os.Bundle
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.riba2534.pulsefoundry.Foundry

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch { DefaultStage { PicoTheme { Foundry() } } }
    }
}

class LaunchActivity : SpatialLaunchActivity() {
    // B / Y edges come through the controller listener on the Stage.
    private val back=OnBackInvokedCallback { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
    }
    override fun onDestroy() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        super.onDestroy()
    }
}
