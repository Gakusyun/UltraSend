package com.chikika.ultrasend

import android.app.Application
import android.content.Context

class UltraSendApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.prepareIdentity()
        if (container.settings.serviceEnabled.value) container.start()
    }

    companion object {
        fun container(context: Context): AppContainer =
            (context.applicationContext as UltraSendApp).container
    }
}
