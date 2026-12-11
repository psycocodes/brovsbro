package com.brovsbro.app

import android.app.Application
import com.brovsbro.app.di.AppContainer

class BroVsBroApp : Application() {

    /** Manual DI root. Swap fakes for real implementations here once the API exists. */
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
