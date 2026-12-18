package com.example.mahjongtable.p4f2c9a17.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.example.mahjongtable.p4f2c9a17.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
