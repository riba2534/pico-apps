package com.riba2534.crimsonloong.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.riba2534.crimsonloong.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
