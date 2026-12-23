package com.cliproxy.monitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.R
import com.cliproxy.monitor.connection.ConnectionController
import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ConnectionSettingsStore
import com.cliproxy.monitor.connection.SecretStore
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.CliProxyOverviewClient
import com.cliproxy.monitor.network.ConnectionTestResult
import com.cliproxy.monitor.network.OverviewFetchResult
import com.cliproxy.monitor.overview.DashboardController
import com.cliproxy.monitor.overview.ServerHealthSnapshot
import com.cliproxy.monitor.shell.AppDestination
import com.cliproxy.monitor.shell.ShellController
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme

/**
 * Root Compose shell hosting the two-destination navigation bar and active view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CLIProxyMonitorApp(
    shellController: ShellController = remember { ShellController() },
    connectionController: ConnectionController = rememberPreviewConnectionController(),
    dashboardController: DashboardController = rememberPreviewDashboardController(),
) {
    val shellState by shellController.state.collectAsState()
    val dashboardState by dashboardController.state.collectAsState()

    BackHandler(enabled = shellState.currentDestination != AppDestination.Dashboard) {
        shellController.navigateBack()
    }

    Scaffold(
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text(
                            text = "CLIProxy Monitor",
                            style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    Icon(
                        painter = painterResource(R.drawable.cliproxy_logo),
                        contentDescription = "CLIProxy Monitor logo",
                        tint = Color.Unspecified,
                        modifier = Modifier
                            .padding(start = 12.dp, end = 4.dp)
                            .size(32.dp),
                    )
                },
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                shellState.destinations.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == shellState.currentDestination,
                        onClick = { shellController.selectDestination(destination) },
                        icon = {
                            Icon(
                                imageVector = destination.icon(),
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(text = destination.label) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(16.dp)

        when (shellState.currentDestination) {
            AppDestination.Dashboard -> {
                DashboardScreen(
                    controller = dashboardController,
                    onConfigureConnection = {
                        shellController.selectDestination(AppDestination.Configuration)
                    },
                    modifier = contentModifier,
                )
            }
            AppDestination.Configuration -> {
                ConfigurationScreen(
                    controller = connectionController,
                    dashboardController = dashboardController,
                    onConnectionSucceeded = {
                        shellController.selectDestination(AppDestination.Dashboard)
                    },
                    modifier = contentModifier,
                )
            }
            AppDestination.BurnRate -> {
                BurnRateScreen(
                    controller = dashboardController,
                    keeperUrl = dashboardState.serverBaseUrl?.let { source ->
                        com.cliproxy.monitor.connection.ServerConnectionConfig.keeperBaseUrlFor(source)
                    },
                    modifier = contentModifier,
                )
            }
        }
    }
}

@Composable
private fun rememberPreviewRepository(): ConnectionRepository = remember {
    ConnectionRepository(
        settingsStore = object : ConnectionSettingsStore {
            private var config = ServerConnectionConfig()
            override fun load(): ServerConnectionConfig = config
            override fun save(config: ServerConnectionConfig) {
                this.config = config
            }
        },
        secretStore = object : SecretStore {
            private var key: String? = null
            override fun getManagementKey(): String? = key
            override fun saveManagementKey(key: String) {
                this.key = key
            }
            override fun clearManagementKey() {
                key = null
            }
        },
    )
}

@Composable
private fun rememberPreviewConnectionController(): ConnectionController {
    val scope = rememberCoroutineScope()
    val repository = rememberPreviewRepository()
    return remember(scope, repository) {
        ConnectionController(
            repository = repository,
            apiClient = object : CliProxyConnectionClient {
                override suspend fun testConnection(
                    config: ServerConnectionConfig,
                    managementKey: String,
                ): ConnectionTestResult = ConnectionTestResult.Connected
            },
            scope = scope,
        )
    }
}

@Composable
private fun rememberPreviewDashboardController(): DashboardController {
    val scope = rememberCoroutineScope()
    val repository = rememberPreviewRepository()
    return remember(scope, repository) {
        DashboardController(
            repository = repository,
            overviewClient = object : CliProxyOverviewClient {
                override suspend fun fetchOverview(
                    config: ServerConnectionConfig,
                    managementKey: String,
                ): OverviewFetchResult = OverviewFetchResult.Success(
                    ServerHealthSnapshot(
                        reachable = true,
                        authenticated = true,
                        credentials = emptyList(),
                        otherCredentialCount = 0,
                        fetchedAtEpochMs = 0L,
                    ),
                )
            },
            scope = scope,
        )
    }
}

private fun AppDestination.icon(): ImageVector = when (this) {
    AppDestination.Dashboard -> Icons.Filled.Home
    AppDestination.BurnRate -> Icons.AutoMirrored.Filled.ShowChart
    AppDestination.Configuration -> Icons.Filled.Settings
}

@Preview(showBackground = true)
@Composable
private fun CLIProxyMonitorAppPreview() {
    CLIProxyMonitorTheme {
        CLIProxyMonitorApp()
    }
}
