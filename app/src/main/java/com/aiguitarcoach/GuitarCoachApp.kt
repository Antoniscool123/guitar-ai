package com.aiguitarcoach

import android.app.Application
import com.aiguitarcoach.di.AppContainer

/** Application + AppContainer-init (manuel DI). */
class GuitarCoachApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
