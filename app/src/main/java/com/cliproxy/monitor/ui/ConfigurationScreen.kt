package com.cliproxy.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.connection.ConnectionController
import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ConnectionStatusBanner
import com.cliproxy.monitor.connection.ConnectionStatusSeverity
import com.cliproxy.monitor.connection.ConnectionUiState
import com.cliproxy.monitor.overview.DashboardController
import com.cliproxy.monitor.overview.DashboardUiState
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme

/**
 * Stateful entry point for configuring and testing the CLIProxyAPI server connection.
 */
@Composable
fun ConfigurationScreen(
    controller: ConnectionController,
    dashboardController: DashboardController,
    onConnectionSucceeded: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()
    val dashboardState by dashboardController.state.collectAsState()

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage?.severity == ConnectionStatusSeverity.SUCCESS) {
            onConnectionSucceeded()
        }
    }

    ConfigurationScreenContent(
        state = state,
        onSchemeSelected = controller::onSchemeSelected,
        onHostChanged = controller::onHostChanged,
        onPortChanged = controller::onPortChanged,
        onManagementKeyChanged = controller::onManagementKeyChanged,
        onToggleManagementKeyVisibility = controller::toggleManagementKeyVisibility,
        onSaveSettings = controller::saveSettings,
        onSaveAndTestConnection = controller::saveAndTestConnection,
        dashboardState = dashboardState,
        onRefreshDashboard = dashboardController::refresh,
        onAutoRefreshIntervalChange = dashboardController::setAutoRefreshInterval,
        modifier = modifier,
    )
}

/**
 * Stateless Material 3 connection setup form and live test feedback view.
 */
@Composable
fun ConfigurationScreenContent(
    state: ConnectionUiState,
    onSchemeSelected: (ConnectionScheme) -> Unit,
    onHostChanged: (String) -> Unit,
    onPortChanged: (String) -> Unit,
    onManagementKeyChanged: (String) -> Unit,
    onToggleManagementKeyVisibility: () -> Unit,
    onSaveSettings: () -> Unit,
    onSaveAndTestConnection: () -> Unit,
    dashboardState: DashboardUiState? = null,
    onRefreshDashboard: () -> Unit = {},
    onAutoRefreshIntervalChange: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ConnectionServerHealthCard(
            connectionState = state,
            dashboardState = dashboardState,
            statusMessage = state.statusMessage,
            onRefresh = onRefreshDashboard,
        )

        dashboardState?.let { settings ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    DashboardControls(
                        refreshIntervalMs = settings.autoRefreshIntervalMs,
                        onRefreshIntervalChange = onAutoRefreshIntervalChange,
                    )
                }
            }
        }

        var settingsExpanded by remember { mutableStateOf(false) }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { settingsExpanded = !settingsExpanded }
                        .semantics { stateDescription = if (settingsExpanded) "Expanded" else "Collapsed" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Server settings", style = MaterialTheme.typography.titleMedium)
                    }
                    Icon(
                        imageVector = if (settingsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (settingsExpanded) "Collapse server settings" else "Expand server settings",
                    )
                }

                if (settingsExpanded) {
                    SchemeSelectorRow(
                        selectedScheme = state.scheme,
                        enabled = !state.isTesting,
                        onSchemeSelected = onSchemeSelected,
                    )

                    OutlinedTextField(
                        value = state.hostInput,
                        onValueChange = onHostChanged,
                        enabled = !state.isTesting,
                        label = { Text("Server address (Tailscale IP or host)") },
                        placeholder = { Text("100.98.138.66") },
                        singleLine = true,
                        isError = state.hostError != null,
                        supportingText = state.hostError?.let { error -> { Text(text = error) } },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = state.portInput,
                        onValueChange = onPortChanged,
                        enabled = !state.isTesting,
                        label = { Text("Port") },
                        placeholder = { Text("8317") },
                        singleLine = true,
                        isError = state.portError != null,
                        supportingText = state.portError?.let { error ->
                            { Text(text = error) }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = state.managementKeyInput,
                        onValueChange = onManagementKeyChanged,
                        enabled = !state.isTesting,
                        label = { Text("Management key") },
                        placeholder = { Text("Enter CLIProxyAPI management key") },
                        singleLine = true,
                        visualTransformation = if (state.isManagementKeyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            TextButton(
                                onClick = onToggleManagementKeyVisibility,
                                enabled = !state.isTesting,
                            ) {
                                Text(if (state.isManagementKeyVisible) "Hide" else "Show")
                            }
                        },
                        isError = state.managementKeyError != null,
                        supportingText = state.managementKeyError?.let { error ->
                            { Text(text = error) }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onSaveAndTestConnection,
                            enabled = !state.isTesting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Testing Connection...")
                            } else {
                                Text("Save & Test Connection")
                            }
                        }

                        OutlinedButton(
                            onClick = onSaveSettings,
                            enabled = !state.isTesting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun ConnectionServerHealthCard(
    connectionState: ConnectionUiState,
    dashboardState: DashboardUiState?,
    statusMessage: ConnectionStatusBanner?,
    onRefresh: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "CLIProxyAPI server",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefresh,
                    enabled = dashboardState?.isRefreshing != true,
                ) {
                    if (dashboardState?.isRefreshing == true) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh connection status")
                    }
                }
            }
            val endpoint = dashboardState?.serverBaseUrl ?: connectionState.savedBaseUrl
            endpoint?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            dashboardState?.let { state ->
                ConnectionMetricRow("Reachable", state.isReachable?.let { if (it) "Yes" else "No" } ?: "Unknown")
                ConnectionMetricRow("Authenticated", state.isAuthenticated?.let { if (it) "Yes" else "No" } ?: "Unknown")
                ConnectionMetricRow("Last refresh", state.lastSuccessfulRefreshEpochMs?.let {
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
                } ?: "Never")
                if (state.otherCredentialCount > 0) {
                    ConnectionMetricRow("Other credentials", state.otherCredentialCount.toString())
                }
                state.errorBanner?.let { banner ->
                    Text(banner.title, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                    Text(banner.detail, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            ConnectionMetricRow(
                "Management key",
                if (connectionState.hasSavedConfig) "Saved" else "Not set",
            )
            statusMessage?.let { banner ->
                val color = when (banner.severity) {
                    ConnectionStatusSeverity.SUCCESS -> MaterialTheme.colorScheme.primary
                    ConnectionStatusSeverity.INFO -> MaterialTheme.colorScheme.secondary
                    ConnectionStatusSeverity.ERROR -> MaterialTheme.colorScheme.error
                }
                Text(banner.title, color = color, style = MaterialTheme.typography.titleSmall)
                Text(banner.detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ConnectionMetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SchemeSelectorRow(
    selectedScheme: ConnectionScheme,
    enabled: Boolean,
    onSchemeSelected: (ConnectionScheme) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Scheme",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(end = 4.dp),
        )
        ConnectionScheme.entries.forEach { scheme ->
            val selected = scheme == selectedScheme
            FilterChip(
                selected = selected,
                enabled = enabled,
                onClick = { onSchemeSelected(scheme) },
                label = { Text(scheme.label) },
                leadingIcon = if (selected) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConfigurationScreenContentPreview() {
    CLIProxyMonitorTheme {
        ConfigurationScreenContent(
            state = ConnectionUiState(
                scheme = ConnectionScheme.HTTP,
                hostInput = "100.98.138.66",
                portInput = "8317",
                managementKeyInput = "secret-key",
                hasSavedConfig = true,
                savedBaseUrl = "http://100.98.138.66:8317",
                statusMessage = ConnectionStatusBanner(
                    severity = ConnectionStatusSeverity.SUCCESS,
                    title = "Connected to http://100.98.138.66:8317",
                    detail = "Server liveness (/healthz) and management key authentication succeeded.",
                ),
            ),
            onSchemeSelected = {},
            onHostChanged = {},
            onPortChanged = {},
            onManagementKeyChanged = {},
            onToggleManagementKeyVisibility = {},
            onSaveSettings = {},
            onSaveAndTestConnection = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
