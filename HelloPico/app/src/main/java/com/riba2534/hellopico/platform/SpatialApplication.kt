package com.riba2534.hellopico.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.riba2534.hellopico.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
