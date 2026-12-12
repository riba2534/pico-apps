package com.riba2534.lanternlanes.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.riba2534.lanternlanes.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
