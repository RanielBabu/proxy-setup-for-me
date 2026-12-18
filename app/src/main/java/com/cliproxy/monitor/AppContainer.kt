package com.cliproxy.monitor

import android.content.Context
import com.cliproxy.monitor.connection.AndroidKeyStoreSecretStore
import com.cliproxy.monitor.connection.ConnectionController
import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.SharedPreferencesConnectionSettingsStore
import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.OkHttpCliProxyApiClient
import com.cliproxy.monitor.shell.ShellController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Application-scoped dependency container for CLIProxy Monitor.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val connectionRepository: ConnectionRepository by lazy {
        ConnectionRepository(
            settingsStore = SharedPreferencesConnectionSettingsStore(appContext),
            secretStore = AndroidKeyStoreSecretStore(appContext),
        )
    }

    val apiClient: CliProxyConnectionClient by lazy {
        OkHttpCliProxyApiClient()
    }

    val shellController: ShellController by lazy {
        ShellController()
    }

    val connectionController: ConnectionController by lazy {
        ConnectionController(
            repository = connectionRepository,
            apiClient = apiClient,
            scope = appScope,
        )
    }
}
