package com.cliproxy.monitor

import android.content.Context
import com.cliproxy.monitor.connection.AndroidKeyStoreSecretStore
import com.cliproxy.monitor.connection.ConnectionController
import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.SharedPreferencesConnectionSettingsStore
import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.CliProxyOverviewClient
import com.cliproxy.monitor.network.CollectorHistoryClient
import com.cliproxy.monitor.network.OkHttpCliProxyApiClient
import com.cliproxy.monitor.network.OkHttpCollectorHistoryClient
import com.cliproxy.monitor.overview.DashboardController
import com.cliproxy.monitor.overview.SharedPreferencesDashboardCache
import com.cliproxy.monitor.overview.SharedPreferencesDashboardPreferences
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

    private val okHttpApiClient: OkHttpCliProxyApiClient by lazy {
        OkHttpCliProxyApiClient()
    }

    val apiClient: CliProxyConnectionClient
        get() = okHttpApiClient

    val overviewClient: CliProxyOverviewClient
        get() = okHttpApiClient

    private val collectorClient: CollectorHistoryClient by lazy { OkHttpCollectorHistoryClient() }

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

    val dashboardController: DashboardController by lazy {
        DashboardController(
            repository = connectionRepository,
            overviewClient = overviewClient,
            collectorClient = collectorClient,
            cache = SharedPreferencesDashboardCache(appContext),
            preferences = SharedPreferencesDashboardPreferences(appContext),
            scope = appScope,
        )
    }
}
