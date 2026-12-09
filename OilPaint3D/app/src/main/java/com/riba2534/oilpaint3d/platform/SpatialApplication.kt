package com.riba2534.oilpaint3d.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.riba2534.oilpaint3d.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
