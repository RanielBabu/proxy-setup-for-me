package com.cliproxy.monitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme

/**
 * Stateful entry point for configuring and testing the CLIProxyAPI server connection.
 */
@Composable
fun ConnectionScreen(
    controller: ConnectionController,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()

    ConnectionScreenContent(
        state = state,
        onSchemeSelected = controller::onSchemeSelected,
        onHostChanged = controller::onHostChanged,
        onPortChanged = controller::onPortChanged,
        onManagementKeyChanged = controller::onManagementKeyChanged,
        onToggleManagementKeyVisibility = controller::toggleManagementKeyVisibility,
        onSaveSettings = controller::saveSettings,
        onSaveAndTestConnection = controller::saveAndTestConnection,
        modifier = modifier,
    )
}

/**
 * Stateless Material 3 connection setup form and live test feedback view.
 */
@Composable
fun ConnectionScreenContent(
    state: ConnectionUiState,
    onSchemeSelected: (ConnectionScheme) -> Unit,
    onHostChanged: (String) -> Unit,
    onPortChanged: (String) -> Unit,
    onManagementKeyChanged: (String) -> Unit,
    onToggleManagementKeyVisibility: () -> Unit,
    onSaveSettings: () -> Unit,
    onSaveAndTestConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ConnectionSummaryCard(state = state)

        state.statusMessage?.let { banner ->
            ConnectionStatusCard(banner = banner)
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    supportingText = {
                        Text(
                            text = state.hostError
                                ?: "Enter an IP or hostname, or paste a full URL.",
                        )
                    },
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
                    supportingText = {
                        Text(
                            text = state.managementKeyError
                                ?: "Stored encrypted on device using Android KeyStore.",
                        )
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

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Tailscale & Management API",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Traffic over Tailscale is WireGuard-encrypted, so HTTP is supported inside your tailnet. Connection tests check GET /healthz and GET /v8/management/credentials.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ConnectionSummaryCard(state: ConnectionUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "CLIProxyAPI Connection",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Configure your server address, port, and management key to inspect proxy status over Tailscale.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val savedSummary = when {
                state.savedBaseUrl != null && state.hasSavedConfig -> {
                    "Configured: ${state.savedBaseUrl} (management key saved)"
                }
                state.savedBaseUrl != null -> {
                    "Saved endpoint: ${state.savedBaseUrl} (management key not set)"
                }
                else -> "Not configured yet"
            }
            Text(
                text = savedSummary,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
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

@Composable
private fun ConnectionStatusCard(banner: ConnectionStatusBanner) {
    val (containerColor, contentColor) = when (banner.severity) {
        ConnectionStatusSeverity.SUCCESS -> {
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        }
        ConnectionStatusSeverity.INFO -> {
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        }
        ConnectionStatusSeverity.ERROR -> {
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = banner.title,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = banner.detail,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConnectionScreenContentPreview() {
    CLIProxyMonitorTheme {
        ConnectionScreenContent(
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
