package com.example.zippydriver

import android.app.Application
import com.example.zippydriver.di.ServiceLocator

class ZippyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.initialize(this)
    }
}
