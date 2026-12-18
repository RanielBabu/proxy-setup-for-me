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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cliproxy.monitor.overview.CredentialAvailability
import com.cliproxy.monitor.overview.CredentialCardUiModel
import com.cliproxy.monitor.overview.CredentialProvider
import com.cliproxy.monitor.overview.CodexQuota
import com.cliproxy.monitor.overview.CodexQuotaWindow
import com.cliproxy.monitor.overview.AntigravityQuota
import com.cliproxy.monitor.overview.AntigravityQuotaGroup
import com.cliproxy.monitor.overview.DashboardController
import com.cliproxy.monitor.overview.DashboardErrorBanner
import com.cliproxy.monitor.overview.DashboardStatus
import com.cliproxy.monitor.overview.DashboardUiState
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Stateful entry point for the Dashboard overview screen.
 */
@Composable
fun DashboardScreen(
    controller: DashboardController,
    onConfigureConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()

    LaunchedEffect(controller) {
        controller.refresh()
    }

    DashboardScreenContent(
        state = state,
        onRefresh = controller::refresh,
        onConfigureConnection = onConfigureConnection,
        modifier = modifier,
    )
}

/**
 * Stateless Material 3 dashboard showing server health, last refresh time, and credentials.
 */
@Composable
fun DashboardScreenContent(
    state: DashboardUiState,
    onRefresh: () -> Unit,
    onConfigureConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!state.isConfigured) {
            UnconfiguredCard(
                savedBaseUrl = state.serverBaseUrl,
                onConfigureConnection = onConfigureConnection,
            )
            return@Column
        }

        ServerHealthCard(
            state = state,
            onRefresh = onRefresh,
        )

        if (state.isStale) {
            Text(
                text = "Showing saved data from ${formatRefreshTimestamp(state.lastSuccessfulRefreshEpochMs)}. Refresh failed; this data may be stale.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        state.errorBanner?.let { banner ->
            DashboardErrorCard(banner = banner)
        }

        if (state.credentials.isNotEmpty()) {
            LowestLimitsSection(credentials = state.credentials)
        }

        Text(
            text = "Codex & Antigravity Credentials",
            style = MaterialTheme.typography.titleMedium,
        )

        if (state.credentials.isEmpty()) {
            EmptyCredentialsCard(status = state.status)
        } else {
            state.credentials.forEach { credential ->
                CredentialOverviewCard(credential = credential)
            }
        }
    }
}

private data class LowestLimit(
    val label: String,
    val remainingPercent: Int,
    val accountIdentity: String,
    val resetDescription: String?,
)

@Composable
private fun LowestLimitsSection(credentials: List<CredentialCardUiModel>) {
    val allCodexCredentials = credentials.filter { it.provider == CredentialProvider.CODEX }
    val allAntigravityCredentials = credentials.filter { it.provider == CredentialProvider.ANTIGRAVITY }
    val codexCredentials = allCodexCredentials.filter { it.availability != CredentialAvailability.DISABLED }
    val antigravityCredentials = allAntigravityCredentials.filter { it.availability != CredentialAvailability.DISABLED }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Lowest remaining", style = MaterialTheme.typography.titleMedium)
        LowestLimitCard(
            provider = "Codex",
            limit = codexCredentials.lowestCodexLimit(),
            unavailableMessage = when {
                allCodexCredentials.isEmpty() -> "No Codex credential was reported."
                codexCredentials.isEmpty() -> "All reported Codex credentials are disabled in CLIProxyAPI."
                else -> codexCredentials.firstNotNullOfOrNull { it.codexQuota?.unavailableReason }
                    ?: "Codex quota data is unavailable."
            },
        )
        LowestLimitCard(
            provider = "Gemini · Antigravity",
            limit = antigravityCredentials.lowestAntigravityLimit(),
            unavailableMessage = when {
                allAntigravityCredentials.isEmpty() -> "No Antigravity credential was reported."
                antigravityCredentials.isEmpty() -> "All reported Antigravity credentials are disabled in CLIProxyAPI."
                else -> antigravityCredentials.firstNotNullOfOrNull { it.antigravityQuota?.unavailableReason }
                    ?: "Gemini quota data is unavailable."
            },
        )
    }
}

@Composable
private fun LowestLimitCard(
    provider: String,
    limit: LowestLimit?,
    unavailableMessage: String,
) {
    val isCritical = limit?.remainingPercent?.let { it <= 20 } == true
    val containerColor = if (isCritical) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isCritical) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(provider, style = MaterialTheme.typography.titleSmall)
            if (limit == null) {
                Text("Quota unavailable", style = MaterialTheme.typography.titleMedium)
                Text(unavailableMessage, style = MaterialTheme.typography.bodySmall)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${limit.remainingPercent}%", style = MaterialTheme.typography.headlineMedium)
                    Text("remaining", style = MaterialTheme.typography.bodyMedium)
                }
                Text(limit.label, style = MaterialTheme.typography.bodyMedium)
                Text(limit.accountIdentity, style = MaterialTheme.typography.bodySmall)
                Text(
                    limit.resetDescription?.let { "Resets $it" } ?: "Reset time unavailable",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun List<CredentialCardUiModel>.lowestCodexLimit(): LowestLimit? =
    flatMap { credential ->
        credential.codexQuota?.windows.orEmpty().map { window ->
            LowestLimit(
                label = window.label,
                remainingPercent = window.remainingPercent,
                accountIdentity = credential.accountIdentityLabel,
                resetDescription = window.resetsAtEpochSeconds?.let(::formatResetTimestamp),
            )
        }
    }.minByOrNull { it.remainingPercent }

private fun List<CredentialCardUiModel>.lowestAntigravityLimit(): LowestLimit? =
    flatMap { credential ->
        credential.antigravityQuota?.groups.orEmpty().mapNotNull { group ->
            group.remainingPercent?.let { remainingPercent ->
                LowestLimit(
                    label = group.label,
                    remainingPercent = remainingPercent,
                    accountIdentity = credential.accountIdentityLabel,
                    resetDescription = group.resetTime?.let(::formatProviderResetTime),
                )
            }
        }
    }.minByOrNull { it.remainingPercent }

@Composable
private fun UnconfiguredCard(
    savedBaseUrl: String?,
    onConfigureConnection: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Connection Not Configured",
                style = MaterialTheme.typography.headlineSmall,
            )
            val detail = if (savedBaseUrl != null) {
                "Server endpoint $savedBaseUrl is saved, but a management key is required before reading credentials."
            } else {
                "Configure your CLIProxyAPI server address and management key to inspect server health and Codex or Antigravity credentials."
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onConfigureConnection) {
                Text("Configure Connection")
            }
        }
    }
}

@Composable
private fun ServerHealthCard(
    state: DashboardUiState,
    onRefresh: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Server Health",
                style = MaterialTheme.typography.headlineSmall,
            )

            state.serverBaseUrl?.let { url ->
                Text(
                    text = url,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            MetricRow(
                label = "Reachable",
                value = formatBooleanStatus(state.isReachable),
            )
            MetricRow(
                label = "Authenticated",
                value = formatBooleanStatus(state.isAuthenticated),
            )
            MetricRow(
                label = "Last successful refresh",
                value = formatRefreshTimestamp(state.lastSuccessfulRefreshEpochMs),
            )

            if (state.otherCredentialCount > 0) {
                MetricRow(
                    label = "Other provider credentials",
                    value = state.otherCredentialCount.toString(),
                )
            }

            Button(
                onClick = onRefresh,
                enabled = !state.isRefreshing,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                if (state.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Refreshing...")
                } else {
                    Text("Refresh")
                }
            }
        }
    }
}

@Composable
private fun DashboardErrorCard(banner: DashboardErrorBanner) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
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

@Composable
private fun EmptyCredentialsCard(status: DashboardStatus) {
    val message = when (status) {
        DashboardStatus.REFRESHING -> "Loading credentials from management API..."
        DashboardStatus.ERROR -> "Credential list unavailable until the connection error above is resolved."
        else -> "Codex and Gemini quota data is unavailable because no credentials were reported."
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun CredentialOverviewCard(credential: CredentialCardUiModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = credential.providerLabel,
                    style = MaterialTheme.typography.titleMedium,
                )
                AvailabilityBadge(
                    availability = credential.availability,
                    label = credential.availabilityLabel,
                )
            }

            MetricRow(
                label = "Account",
                value = credential.accountIdentityLabel,
            )
            MetricRow(
                label = "Status",
                value = credential.statusLabel,
            )
            MetricRow(
                label = "Availability",
                value = credential.availabilityLabel,
            )
            credential.authIndex?.let { authIndex ->
                MetricRow(label = "Auth index", value = authIndex)
            }
            credential.projectId?.let { projectId ->
                MetricRow(label = "Project ID", value = projectId)
            }
            credential.chatgptAccountId?.let { accountId ->
                MetricRow(label = "ChatGPT account ID", value = accountId)
            }
            credential.planType?.let { planType ->
                MetricRow(label = "Plan", value = planType)
            }
            if (credential.provider == CredentialProvider.CODEX) {
                Text("Codex quota", style = MaterialTheme.typography.titleSmall)
                val quota = credential.codexQuota
                if (quota == null || quota.windows.isEmpty()) {
                    Text(quota?.unavailableReason ?: "Unavailable", style = MaterialTheme.typography.bodySmall)
                } else {
                    quota.windows.forEach { window ->
                        val reset = window.resetsAtEpochSeconds?.let { formatResetTimestamp(it) } ?: "Unavailable"
                        MetricRow("${window.label} remaining", "${window.remainingPercent}%")
                        MetricRow("Resets", reset)
                    }
                }
            }
            if (credential.provider == CredentialProvider.ANTIGRAVITY) {
                Text("Gemini quota", style = MaterialTheme.typography.titleSmall)
                val quota = credential.antigravityQuota
                if (quota == null || quota.groups.isEmpty()) {
                    Text(quota?.unavailableReason ?: "Unavailable", style = MaterialTheme.typography.bodySmall)
                } else {
                    quota.unavailableReason?.let { Text("Partial data: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    quota.groups.forEach { group ->
                        Text(group.label, style = MaterialTheme.typography.labelLarge)
                        MetricRow("Remaining", group.remainingPercent?.let { "$it%" } ?: "Unavailable")
                        MetricRow("Window", group.window ?: "Unavailable")
                        MetricRow("Resets", group.resetTime ?: "Unavailable")
                    }
                }
            }
        }
    }
}

@Composable
private fun AvailabilityBadge(
    availability: CredentialAvailability,
    label: String,
) {
    val (containerColor, contentColor) = when (availability) {
        CredentialAvailability.AVAILABLE -> {
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        }
        CredentialAvailability.DISABLED,
        CredentialAvailability.UNAVAILABLE,
        -> {
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        }
        CredentialAvailability.UNKNOWN -> {
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun formatBooleanStatus(value: Boolean?): String = when (value) {
    true -> "Yes"
    false -> "No"
    null -> "Unknown"
}

private fun formatRefreshTimestamp(epochMs: Long?): String {
    if (epochMs == null) return "Never"
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())
    return formatter.format(Instant.ofEpochMilli(epochMs))
}

private fun formatResetTimestamp(epochSeconds: Long): String = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(epochSeconds))

private fun formatProviderResetTime(value: String): String = runCatching {
    DateTimeFormatter.ofPattern("EEE, h:mm a")
        .withZone(ZoneId.systemDefault())
        .format(Instant.parse(value))
}.getOrDefault(value)

@Preview(showBackground = true)
@Composable
private fun DashboardScreenContentPreview() {
    CLIProxyMonitorTheme {
        DashboardScreenContent(
            state = DashboardUiState(
                status = DashboardStatus.READY,
                isConfigured = true,
                serverBaseUrl = "http://100.98.138.66:8317",
                isReachable = true,
                isAuthenticated = true,
                lastSuccessfulRefreshEpochMs = 1_700_000_000_000L,
                credentials = listOf(
                    CredentialCardUiModel(
                        provider = CredentialProvider.CODEX,
                        providerLabel = "Codex",
                        statusLabel = "active",
                        availability = CredentialAvailability.AVAILABLE,
                        availabilityLabel = "Available",
                        accountIdentityLabel = "codex-user@example.com",
                        authIndex = "0",
                        planType = "plus",
                        codexQuota = CodexQuota(
                            windows = listOf(
                                CodexQuotaWindow("5-hour limit", 68, 1_700_000_120L),
                                CodexQuotaWindow("Weekly limit", 41, 1_700_604_800L),
                            ),
                        ),
                    ),
                    CredentialCardUiModel(
                        provider = CredentialProvider.ANTIGRAVITY,
                        providerLabel = "Antigravity",
                        statusLabel = "Unavailable",
                        availability = CredentialAvailability.UNKNOWN,
                        availabilityLabel = "Unavailable",
                        accountIdentityLabel = "ag-user@example.com",
                        projectId = "cloud-project-1",
                        antigravityQuota = AntigravityQuota(
                            groups = listOf(
                                AntigravityQuotaGroup("Gemini 2.5 Pro", 32, "2026-12-19T00:00:00Z", "5 hours"),
                                AntigravityQuotaGroup("Gemini 2.5 Flash", 88, "2026-12-19T03:00:00Z", "5 hours"),
                            ),
                        ),
                    ),
                ),
                otherCredentialCount = 1,
            ),
            onRefresh = {},
            onConfigureConnection = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
