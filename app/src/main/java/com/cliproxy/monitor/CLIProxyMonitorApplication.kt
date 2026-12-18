package com.cliproxy.monitor

import android.app.Application

/**
 * Custom [Application] class providing a process-wide [AppContainer].
 */
class CLIProxyMonitorApplication : Application() {
    val appContainer: AppContainer by lazy { AppContainer(this) }
}
