package com.cliproxy.monitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.connection.ConnectionController
import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ConnectionSettingsStore
import com.cliproxy.monitor.connection.SecretStore
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.ConnectionTestResult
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
) {
    val shellState by shellController.state.collectAsState()
    val connectionState by connectionController.state.collectAsState()

    BackHandler(enabled = shellState.currentDestination != AppDestination.Dashboard) {
        shellController.navigateBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "CLIProxy Monitor") },
            )
        },
        bottomBar = {
            NavigationBar {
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
                DashboardPlaceholderContent(
                    savedBaseUrl = connectionState.savedBaseUrl,
                    hasSavedConfig = connectionState.hasSavedConfig,
                    onConfigureConnection = {
                        shellController.selectDestination(AppDestination.Connection)
                    },
                    modifier = contentModifier,
                )
            }
            AppDestination.Connection -> {
                ConnectionScreen(
                    controller = connectionController,
                    modifier = contentModifier,
                )
            }
        }
    }
}

@Composable
private fun DashboardPlaceholderContent(
    savedBaseUrl: String?,
    hasSavedConfig: Boolean,
    onConfigureConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = if (hasSavedConfig && savedBaseUrl != null) {
        "Connected target: $savedBaseUrl. Read-only proxy status, provider quota, and usage views will appear here."
    } else {
        "Read-only proxy status, provider quota, and usage views will appear here once connected."
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Dashboard",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasSavedConfig) {
                    Button(onClick = onConfigureConnection) {
                        Text("Configure Connection")
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberPreviewConnectionController(): ConnectionController {
    val scope = rememberCoroutineScope()
    return remember(scope) {
        ConnectionController(
            repository = ConnectionRepository(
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
            ),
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

private fun AppDestination.icon(): ImageVector = when (this) {
    AppDestination.Dashboard -> Icons.Filled.Home
    AppDestination.Connection -> Icons.Filled.Settings
}

@Preview(showBackground = true)
@Composable
private fun CLIProxyMonitorAppPreview() {
    CLIProxyMonitorTheme {
        CLIProxyMonitorApp()
    }
}
