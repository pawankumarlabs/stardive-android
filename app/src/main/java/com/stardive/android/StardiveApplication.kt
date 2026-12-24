package com.stardive.android

import android.app.Application
import com.stardive.android.accessibility.DiagLog
import com.stardive.android.data.SessionController

class StardiveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagLog.init(this)
        DiagLog.log("SYS", "Stardive started v${BuildConfig.VERSION_NAME} (SDK ${android.os.Build.VERSION.SDK_INT})")
        // Initialize controller singleton early so foreground/accessibility services share it.
        SessionController.get(this)
    }
}
