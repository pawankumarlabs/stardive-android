package com.stardive.android

import android.app.Application
import com.stardive.android.data.SessionController

class StardiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize controller singleton early so foreground/accessibility services share it.
        SessionController.get(this)
    }
}
