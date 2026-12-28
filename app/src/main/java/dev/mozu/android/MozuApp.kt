package dev.mozu.android

import android.app.Application
import android.content.ComponentCallbacks2

class MozuApp : Application() {
    val container by lazy { AppContainer(this) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            container.engines.releaseIdleOnMemoryPressure()
        }
    }
}
