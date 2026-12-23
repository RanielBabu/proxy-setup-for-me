package com.cliproxy.monitor.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import kotlin.math.roundToInt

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
        controller.refreshIfNeeded()
    }
    LaunchedEffect(controller, state.autoRefreshIntervalMs) {
        val interval = state.autoRefreshIntervalMs
        if (interval > 0L) while (true) {
            delay(interval)
            controller.refresh()
        }
    }

    DashboardScreenContent(
        state = state,
        onRefresh = controller::refresh,
        onToggleCredential = controller::toggleCredential,
        onRefreshCredential = controller::refreshCredential,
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
    onToggleCredential: (CredentialCardUiModel) -> Unit = {},
    onRefreshCredential: (CredentialCardUiModel) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showDisabledCredentials by remember { mutableStateOf(false) }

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

        state.errorBanner?.let { banner ->
            DashboardErrorCard(banner = banner)
        }

        Text(
            text = when { state.isRefreshing || state.status == DashboardStatus.REFRESHING -> "● Refreshing data…"; state.isStale -> "● Stale data · ${formatUpdatedAgo(state.lastSuccessfulRefreshEpochMs)}"; state.status == DashboardStatus.READY && state.isReachable == true && state.isAuthenticated == true -> "● Live data · ${formatUpdatedAgo(state.lastSuccessfulRefreshEpochMs)}"; else -> "● Connection unavailable" },
            style = MaterialTheme.typography.labelMedium,
            color = if (state.isStale || state.status == DashboardStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )

        QuotaOverviewSection(
            credentials = state.credentials,
        )


        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Credentials",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onRefresh,
                enabled = !state.isRefreshing && !state.isLoadingQuotas,
            ) {
                if (state.isRefreshing || state.isLoadingQuotas) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh dashboard")
                }
            }
        }

        if (state.credentials.isEmpty()) {
            EmptyCredentialsCard(status = state.status)
        } else {
            val matchingCredentials = state.credentials
            val activeCredentials = matchingCredentials
                .filter { it.availability != CredentialAvailability.DISABLED }
                .sortedBy { if (it.hasZeroQuotaRemaining()) 1 else 0 }
            val disabledCredentials = matchingCredentials.filter { it.availability == CredentialAvailability.DISABLED }
            activeCredentials.forEachIndexed { index, credential ->
                key(credential.stableUiKey(index)) {
                    CredentialOverviewCard(
                        credential = credential,
                        isUpdating = credential.credentialName in state.updatingCredentialNames,
                        canToggle = !state.isRefreshing && !state.isLoadingQuotas,
                        isLoadingQuotas = state.isLoadingQuotas,
                        onToggle = { onToggleCredential(credential) },
                        onRefresh = { onRefreshCredential(credential) },
                    )
                }
            }
            if (disabledCredentials.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { showDisabledCredentials = !showDisabledCredentials }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Disabled accounts (${disabledCredentials.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (showDisabledCredentials) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showDisabledCredentials) "Collapse disabled accounts" else "Expand disabled accounts",
                    )
                }
                if (showDisabledCredentials) {
                    disabledCredentials.forEachIndexed { index, credential ->
                        key(credential.stableUiKey(index)) {
                            CredentialOverviewCard(
                                credential = credential,
                                isUpdating = credential.credentialName in state.updatingCredentialNames,
                                canToggle = !state.isRefreshing && !state.isLoadingQuotas,
                                isLoadingQuotas = state.isLoadingQuotas,
                                onToggle = { onToggleCredential(credential) },
                                onRefresh = { onRefreshCredential(credential) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DashboardControls(
    refreshIntervalMs: Long,
    onRefreshIntervalChange: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Refresh settings", style = MaterialTheme.typography.titleMedium)
        Text("Automatic refresh while Dashboard or Burn Rate is open", style = MaterialTheme.typography.bodySmall)
        FilterChoices(
            "Interval",
            listOf("Off", "30 sec", "1 min", "5 min"),
            when (refreshIntervalMs) { 30_000L -> "30 sec"; 60_000L -> "1 min"; 300_000L -> "5 min"; else -> "Off" },
        ) { choice -> onRefreshIntervalChange(when (choice) { "30 sec" -> 30_000L; "1 min" -> 60_000L; "5 min" -> 300_000L; else -> 0L }) }
    }
}

@Composable
private fun FilterChoices(label: String, choices: List<String>, selected: String, onSelected: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { choice ->
                FilterChip(selected = selected == choice, onClick = { onSelected(choice) }, label = { Text(choice) })
            }
        }
    }
}

private fun CredentialCardUiModel.hasZeroQuotaRemaining(): Boolean {
    val knownPercentages = when (provider) {
        CredentialProvider.CODEX -> codexQuota?.windows.orEmpty().map { it.remainingPercent }.filter { it in 0..100 }
        CredentialProvider.ANTIGRAVITY -> antigravityQuota?.groups.orEmpty().mapNotNull { it.remainingPercent }.filter { it in 0..100 }
        is CredentialProvider.OTHER -> emptyList()
    }
    return knownPercentages.isNotEmpty() && knownPercentages.all { it == 0 }
}

private data class AverageUsage(
    val label: String,
    val usagePercent: Int,
    val reportingAccounts: Int,
    val totalAccounts: Int,
)

@Composable
private fun QuotaOverviewSection(credentials: List<CredentialCardUiModel>) {
    val allCodex = remember(credentials) { credentials.filter { it.provider == CredentialProvider.CODEX } }
    val allGemini = remember(credentials) { credentials.filter { it.provider == CredentialProvider.ANTIGRAVITY } }
    val codex = remember(allCodex) { allCodex.filter { it.availability != CredentialAvailability.DISABLED } }
    val gemini = remember(allGemini) { allGemini.filter { it.availability != CredentialAvailability.DISABLED } }
    val codexAverages = remember(codex) { codex.codexUsageAverages() }
    val geminiAverages = remember(gemini) { gemini.geminiUsageAverages() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Quota overview", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AverageUsageCard(
                modifier = Modifier.weight(1f),
                provider = "Codex",
                averages = codexAverages,
                unavailableMessage = when {
                    allCodex.isEmpty() -> "No Codex accounts found"
                    codex.isEmpty() -> "All accounts are disabled"
                    else -> codex.firstNotNullOfOrNull { it.codexQuota?.unavailableReason } ?: "Quota unavailable"
                },
            )
            AverageUsageCard(
                modifier = Modifier.weight(1f),
                provider = "Gemini",
                averages = geminiAverages,
                unavailableMessage = when {
                    allGemini.isEmpty() -> "No Gemini accounts found"
                    gemini.isEmpty() -> "All accounts are disabled"
                    else -> gemini.firstNotNullOfOrNull { it.antigravityQuota?.unavailableReason } ?: "Quota unavailable"
                },
            )
        }
    }
}

private fun List<CredentialCardUiModel>.codexUsageAverages(): List<AverageUsage> =
    flatMap { credential -> credential.codexQuota?.windows.orEmpty().mapNotNull { window ->
        window.remainingPercent.takeIf { it in 0..100 }?.let { window.label to it }
    } }
        .groupBy({ it.first }, { it.second })
        .map { (label, remaining) ->
            AverageUsage(label, (100.0 - remaining.average()).roundToInt(), remaining.size, size)
        }
        .sortedBy { it.label }

private fun List<CredentialCardUiModel>.geminiUsageAverages(): List<AverageUsage> =
    flatMap { credential -> credential.antigravityQuota?.groups.orEmpty().mapNotNull { group ->
        group.remainingPercent?.takeIf { it in 0..100 }?.let {
            "${group.label}${group.window?.let { window -> " · $window" }.orEmpty()}" to it
        }
    } }
        .groupBy({ it.first }, { it.second })
        .map { (label, remaining) ->
            AverageUsage(label, (100.0 - remaining.average()).roundToInt(), remaining.size, size)
        }
        .sortedBy { it.label }

@Composable
private fun AverageUsageCard(
    modifier: Modifier,
    provider: String,
    averages: List<AverageUsage>,
    unavailableMessage: String,
) {
    val isCritical = averages.any { it.usagePercent >= 80 }
    val containerColor = if (isCritical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val contentColor = if (isCritical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        modifier = modifier.heightIn(min = 136.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(provider, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            if (averages.isEmpty()) {
                Text("Unavailable", style = MaterialTheme.typography.titleMedium)
                Text(unavailableMessage, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            } else {
                averages.forEach { average ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("${average.usagePercent}% used", style = MaterialTheme.typography.headlineSmall)
                        Text(average.label, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${average.reportingAccounts} of ${average.totalAccounts} accounts", style = MaterialTheme.typography.labelSmall)
                        QuotaProgressBar(average.usagePercent)
                    }
                }
            }
        }
    }
}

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
                text = "Configuration required",
                style = MaterialTheme.typography.headlineSmall,
            )
            val detail = if (savedBaseUrl != null) {
                "Management key required."
            } else {
                "Configure your CLIProxyAPI server to view credentials and quota."
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onConfigureConnection) {
                Text("Open Configuration")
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
private fun CredentialOverviewCard(
    credential: CredentialCardUiModel,
    isUpdating: Boolean,
    canToggle: Boolean,
    isLoadingQuotas: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
) {
    val cardColor by animateColorAsState(
        targetValue = if (isUpdating) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        animationSpec = tween(durationMillis = 280),
        label = "credential-card-color",
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = MaterialTheme.shapes.medium,
            ),
        colors = CardDefaults.cardColors(containerColor = cardColor),
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                key("credential-header") {
                    CredentialCardHeader(
                        credential = credential,
                        isUpdating = isUpdating,
                        canToggle = canToggle,
                        onToggle = onToggle,
                        onRefresh = onRefresh,
                    )
                }

                key("credential-details") {
                    CredentialQuotaDetails(
                        credential = credential,
                        isLoadingQuotas = isLoadingQuotas,
                    )
                }
            }
            if (isUpdating) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
private fun CredentialCardHeader(
    credential: CredentialCardUiModel,
    isUpdating: Boolean,
    canToggle: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    credential.providerLabel.firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = credential.providerLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = credential.accountIdentityLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (credential.isDisabled != null) {
            IconButton(
                onClick = onRefresh,
                enabled = credential.credentialName != null && !isUpdating && canToggle,
                modifier = Modifier.semantics { contentDescription = "Refresh ${credential.accountIdentityLabel} quota" },
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Switch(
                checked = !credential.isDisabled,
                onCheckedChange = { onToggle() },
                enabled = credential.credentialName != null && !isUpdating && canToggle,
                modifier = Modifier.semantics {
                    contentDescription = if (credential.isDisabled) "Enable credential" else "Disable credential"
                },
            )
        } else {
            AvailabilityBadge(
                availability = credential.availability,
                label = credential.availability.statusBadgeLabel(),
                enabled = false,
                isUpdating = isUpdating,
                onClick = onToggle,
            )
        }
    }
}

@Composable
private fun CredentialQuotaDetails(
    credential: CredentialCardUiModel,
    isLoadingQuotas: Boolean,
) {
    when (credential.provider) {
        CredentialProvider.CODEX -> {
            if (credential.isDisabled == true) return

            credential.planType?.let { planType ->
                Text(
                    "${planType.replaceFirstChar(Char::uppercase)} plan",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val quota = credential.codexQuota
            if (quota == null || quota.windows.isEmpty()) {
                Text(if (isLoadingQuotas) "Quota loading…" else quota?.unavailableReason ?: "Quota unavailable", style = MaterialTheme.typography.bodySmall)
            } else {
                quota.windows.forEach { window ->
                    key("${window.label}:${window.resetsAtEpochSeconds}") {
                        QuotaRemainingRow(window.label, window.remainingPercent, window.resetsAtEpochSeconds?.let(::formatResetTimestamp))
                    }
                }
            }
        }

        CredentialProvider.ANTIGRAVITY -> {
            if (credential.isDisabled == true) return

            val quota = credential.antigravityQuota
            if (quota == null || quota.groups.isEmpty()) {
                Text(
                    text = if (isLoadingQuotas) "Quota loading…" else quota?.unavailableReason ?: "Quota unavailable",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                quota.groups.forEach { group ->
                    key("${group.label}:${group.window}:${group.resetTime}") {
                        QuotaRemainingRow(group.label, group.remainingPercent, group.resetTime?.let(::formatProviderResetTime))
                    }
                }
            }
        }

        is CredentialProvider.OTHER -> Unit
    }
}

private fun CredentialCardUiModel.stableUiKey(index: Int): String =
    authIndex?.takeIf { it.isNotBlank() }
        ?: credentialName?.takeIf { it.isNotBlank() }
        ?: "${providerLabel}:${accountIdentityLabel}:$index"

@Composable
private fun QuotaRemainingRow(label: String, remainingPercent: Int?, resetTime: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (resetTime != null) "$label · resets $resetTime" else label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                remainingPercent?.let { "$it% left" } ?: "Unavailable",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        remainingPercent?.let { percent ->
            QuotaProgressBar(percent)
        }
    }
}

@Composable
private fun QuotaProgressBar(percent: Int) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(percent.coerceIn(0, 100) / 100f, 0f..1f) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(percent.coerceIn(0, 100) / 100f)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

private fun CredentialAvailability.statusBadgeLabel(): String = when (this) {
    CredentialAvailability.AVAILABLE -> "Enabled"
    CredentialAvailability.DISABLED -> "Disabled"
    CredentialAvailability.UNAVAILABLE -> "Unavailable"
    CredentialAvailability.UNKNOWN -> "Unknown"
}

@Composable
private fun AvailabilityBadge(
    availability: CredentialAvailability,
    label: String,
    enabled: Boolean,
    isUpdating: Boolean,
    onClick: () -> Unit,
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
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = if (label == "Disabled") "Enable credential" else "Disable credential",
                onClick = onClick,
            ),
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = if (isUpdating) "Updating…" else label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .heightIn(min = 20.dp),
        )
    }
}

@Composable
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

private fun formatUpdatedAgo(epochMs: Long?): String {
    if (epochMs == null) return "no successful refresh yet"
    val minutes = ((System.currentTimeMillis() - epochMs).coerceAtLeast(0L) / 60000L)
    return when { minutes < 1 -> "updated just now"; minutes == 1L -> "updated 1 min ago"; minutes < 60 -> "updated ${minutes} min ago"; else -> "updated ${minutes / 60}h ago" }
}
