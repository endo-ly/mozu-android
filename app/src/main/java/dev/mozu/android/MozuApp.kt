package dev.mozu.android

import android.app.Application
import android.content.ComponentCallbacks2
import dev.mozu.android.engine.EngineManager

class MozuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EngineManager.init(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            EngineManager.releaseIdleOnMemoryPressure()
        }
    }
}
