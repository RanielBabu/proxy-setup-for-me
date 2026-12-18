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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.shell.AppDestination
import com.cliproxy.monitor.shell.ShellController
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme

/**
 * Root Compose shell hosting the two-destination navigation bar and active view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CLIProxyMonitorApp(
    controller: ShellController = remember { ShellController() },
) {
    val state by controller.state.collectAsState()

    BackHandler(enabled = state.currentDestination != AppDestination.Dashboard) {
        controller.navigateBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "CLIProxy Monitor") },
            )
        },
        bottomBar = {
            NavigationBar {
                state.destinations.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == state.currentDestination,
                        onClick = { controller.selectDestination(destination) },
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
        ShellDestinationContent(
            destination = state.currentDestination,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
        )
    }
}

@Composable
private fun ShellDestinationContent(
    destination: AppDestination,
    modifier: Modifier = Modifier,
) {
    val (headline, summary) = when (destination) {
        AppDestination.Dashboard -> {
            "Dashboard" to "Read-only proxy status, provider quota, and usage views will appear here once connected."
        }
        AppDestination.Connection -> {
            "Connection" to "Configure your CLIProxyAPI base URL and management key in upcoming setup."
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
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
