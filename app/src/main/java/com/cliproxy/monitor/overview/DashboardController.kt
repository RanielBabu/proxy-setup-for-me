package com.cliproxy.monitor.overview

import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyOverviewClient
import com.cliproxy.monitor.network.CollectorHistoryClient
import com.cliproxy.monitor.network.CredentialStatusUpdateResult
import com.cliproxy.monitor.network.OverviewFetchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.cliproxy.monitor.overview.CodexQuota
import kotlinx.serialization.Serializable

/**
 * High-level lifecycle status of the Dashboard overview.
 */
enum class DashboardStatus {
    UNCONFIGURED,
    IDLE,
    REFRESHING,
    READY,
    ERROR,
}

/**
 * Error banner displayed on the Dashboard when the latest refresh fails.
 */
data class DashboardErrorBanner(
    val title: String,
    val detail: String,
)

/**
 * Display-ready model for a credential card.
 */
@Serializable
data class CredentialCardUiModel(
    val provider: CredentialProvider,
    val providerLabel: String,
    val statusLabel: String,
    val availability: CredentialAvailability,
    val availabilityLabel: String,
    val accountIdentityLabel: String,
    val credentialName: String? = null,
    val isDisabled: Boolean? = null,
    val authIndex: String? = null,
    val projectId: String? = null,
    val chatgptAccountId: String? = null,
    val planType: String? = null,
    val codexQuota: CodexQuota? = null,
    val antigravityQuota: AntigravityQuota? = null,
)

/**
 * Immutable UI state for the Dashboard overview screen.
 */
data class DashboardUiState(
    val status: DashboardStatus = DashboardStatus.UNCONFIGURED,
    val isConfigured: Boolean = false,
    val serverBaseUrl: String? = null,
    val isRefreshing: Boolean = false,
    val isLoadingQuotas: Boolean = false,
    val isReachable: Boolean? = null,
    val isAuthenticated: Boolean? = null,
    val lastSuccessfulRefreshEpochMs: Long? = null,
    val isStale: Boolean = false,
    val credentials: List<CredentialCardUiModel> = emptyList(),
    val otherCredentialCount: Int = 0,
    val errorBanner: DashboardErrorBanner? = null,
    val updatingCredentialNames: Set<String> = emptySet(),
    val autoRefreshIntervalMs: Long = DashboardPreferences.REFRESH_OFF,
    val quotaHistory: List<QuotaHistoryPoint> = emptyList(),
)

interface DashboardPreferences {
    var autoRefreshIntervalMs: Long

    companion object {
        const val REFRESH_OFF = 0L
    }
}

class SharedPreferencesDashboardPreferences(context: android.content.Context) : DashboardPreferences {
    private val prefs = context.applicationContext.getSharedPreferences("dashboard_preferences", android.content.Context.MODE_PRIVATE)
    override var autoRefreshIntervalMs: Long
        get() = prefs.getLong("auto_refresh_interval_ms", DashboardPreferences.REFRESH_OFF)
        set(value) { prefs.edit().putLong("auto_refresh_interval_ms", value).apply() }
}

/**
 * Pure-Kotlin state controller loading connection health and credential overview.
 */
class DashboardController(
    private val repository: ConnectionRepository,
    private val overviewClient: CliProxyOverviewClient,
    private val collectorClient: CollectorHistoryClient? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cache: DashboardCache = EmptyDashboardCache,
    private val preferences: DashboardPreferences? = null,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(loadInitialState())

    /** Observable UI state for Compose and unit tests. */
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    fun setAutoRefreshInterval(intervalMs: Long) {
        val safeValue = intervalMs.coerceAtLeast(0L)
        preferences?.autoRefreshIntervalMs = safeValue
        _state.update { it.copy(autoRefreshIntervalMs = safeValue) }
    }

    /** Refreshes on dashboard entry only when the current result is older than the freshness window. */
    fun refreshIfNeeded(maxAgeMs: Long = DASHBOARD_FRESHNESS_WINDOW_MS) {
        val stored = repository.load()
        val current = _state.value
        val isFresh = stored.isConfigured &&
            current.serverBaseUrl == stored.config.baseUrl() &&
            current.status == DashboardStatus.READY &&
            current.lastSuccessfulRefreshEpochMs?.let { clock() - it < maxAgeMs } == true
        if (!isFresh) refresh()
    }

    fun refresh() {
        val stored = repository.load()
        if (!stored.isConfigured) {
            _state.value = DashboardUiState(
                status = DashboardStatus.UNCONFIGURED,
                isConfigured = false,
                serverBaseUrl = stored.config.takeIf { it.host.isNotBlank() }?.baseUrl(),
            )
            return
        }

        if (_state.value.isRefreshing || _state.value.isLoadingQuotas) return

        val config = stored.config
        val managementKey = stored.managementKey.orEmpty()

        _state.update {
            it.copy(
                status = DashboardStatus.REFRESHING,
                isConfigured = true,
                serverBaseUrl = config.baseUrl(),
                isRefreshing = true,
                errorBanner = null,
                // Keep the cached snapshot marked stale while a new request is in flight.
                // It only becomes live after the request succeeds.
                isStale = it.lastSuccessfulRefreshEpochMs != null,
            )
        }

        scope.launch {
            val result = overviewClient.fetchCredentials(config = config, managementKey = managementKey)
            if (result is OverviewFetchResult.Success) {
                applyCredentials(config = config, snapshot = result.snapshot)
                val quotaResult = overviewClient.fetchQuotas(
                    config = config,
                    managementKey = managementKey,
                    snapshot = result.snapshot,
                )
                applyQuotaResult(config = config, result = quotaResult)
                mergeCollectorHistory(config, managementKey)
            } else {
                applyFetchResult(config = config, result = result)
            }
        }
    }

    private suspend fun mergeCollectorHistory(config: ServerConnectionConfig, managementKey: String) {
        val remote = collectorClient?.fetchHistory(config, managementKey)?.takeIf { it.isNotEmpty() } ?: return
        _state.update { current ->
            current.copy(
                quotaHistory = (current.quotaHistory + remote)
                    .distinctBy { "${it.seriesKey}:${it.sampledAtEpochMs}" }
                    .filter { it.sampledAtEpochMs >= clock() - QUOTA_HISTORY_RETENTION_MS }
                    .sortedBy { it.sampledAtEpochMs }
                    .takeLast(MAX_QUOTA_HISTORY_POINTS),
            )
        }
        cache.save(_state.value.toCacheSnapshot(config.baseUrl()))
    }

    fun toggleCredential(credential: CredentialCardUiModel) {
        val name = credential.credentialName ?: return
        val disabled = credential.isDisabled ?: return
        val stored = repository.load()
        if (!stored.isConfigured || _state.value.isRefreshing || name in _state.value.updatingCredentialNames) return

        _state.update { it.copy(updatingCredentialNames = it.updatingCredentialNames + name) }
        scope.launch {
            when (val result = overviewClient.setCredentialDisabled(
                config = stored.config,
                managementKey = stored.managementKey.orEmpty(),
                credentialName = name,
                disabled = !disabled,
            )) {
                CredentialStatusUpdateResult.Success -> {
                    refresh()
                }
                is CredentialStatusUpdateResult.Failure -> {
                    _state.update {
                        it.copy(
                            updatingCredentialNames = it.updatingCredentialNames - name,
                            errorBanner = DashboardErrorBanner("Could not update credential", result.detail),
                        )
                    }
                }
            }
        }
    }

    /** Refreshes quota data for one credential while keeping the other cards untouched. */
    fun refreshCredential(credential: CredentialCardUiModel) {
        val name = credential.credentialName ?: return
        val stored = repository.load()
        if (!stored.isConfigured || _state.value.isRefreshing || _state.value.isLoadingQuotas || name in _state.value.updatingCredentialNames) return

        _state.update { it.copy(updatingCredentialNames = it.updatingCredentialNames + name, errorBanner = null) }
        scope.launch {
            val snapshot = ServerHealthSnapshot(
                reachable = _state.value.isReachable ?: true,
                authenticated = _state.value.isAuthenticated ?: true,
                credentials = listOf(credential.toCredentialOverview()),
                otherCredentialCount = 0,
                fetchedAtEpochMs = clock(),
            )
            when (val result = overviewClient.fetchQuotas(stored.config, stored.managementKey.orEmpty(), snapshot)) {
                is OverviewFetchResult.Success -> {
                    val updated = result.snapshot.credentials.firstOrNull()?.toCardUiModel()
                    _state.update { current ->
                        current.copy(
                            credentials = if (updated == null) current.credentials else current.credentials.map { card ->
                                if (card.credentialName == name) updated else card
                            },
                            updatingCredentialNames = current.updatingCredentialNames - name,
                        )
                    }
                    cache.save(_state.value.toCacheSnapshot(stored.config.baseUrl()))
                }
                else -> _state.update { current -> current.copy(
                    updatingCredentialNames = current.updatingCredentialNames - name,
                    errorBanner = DashboardErrorBanner("Could not refresh credential", "Quota data could not be loaded. Try again.")
                ) }
            }
        }
    }

    private fun loadInitialState(): DashboardUiState {
        val stored = repository.load()
        val serverBaseUrl = stored.config.baseUrl()
        val rawCached = cache.load()?.takeIf { it.serverBaseUrl == serverBaseUrl }
        val cached = rawCached?.withSeededQuotaHistory()
        if (rawCached != null && cached != null && cached.quotaHistory != rawCached.quotaHistory) {
            cache.save(cached)
        }
        return if (!stored.isConfigured) {
            DashboardUiState(
                status = DashboardStatus.UNCONFIGURED,
                isConfigured = false,
                serverBaseUrl = stored.config.takeIf { it.host.isNotBlank() }?.baseUrl(),
                autoRefreshIntervalMs = preferences?.autoRefreshIntervalMs ?: DashboardPreferences.REFRESH_OFF,
            )
        } else {
            DashboardUiState(
                status = DashboardStatus.IDLE,
                isConfigured = true,
                serverBaseUrl = serverBaseUrl,
                autoRefreshIntervalMs = preferences?.autoRefreshIntervalMs ?: DashboardPreferences.REFRESH_OFF,
            ).let { initial -> cached?.let { snapshot -> initial.copy(
                isReachable = snapshot.isReachable,
                isAuthenticated = snapshot.isAuthenticated,
                lastSuccessfulRefreshEpochMs = snapshot.lastSuccessfulRefreshEpochMs,
                credentials = snapshot.credentials,
                otherCredentialCount = snapshot.otherCredentialCount,
                quotaHistory = snapshot.quotaHistory,
                isStale = true,
            ) } ?: initial }
        }
    }

    private fun applyFetchResult(
        config: ServerConnectionConfig,
        result: OverviewFetchResult,
    ) {
        when (result) {
            is OverviewFetchResult.Success -> {
                applyCredentials(config, result.snapshot)
                applyQuotaResult(config, result)
            }

            is OverviewFetchResult.InvalidCredentials -> {
                applyFailedRefresh(
                    serverReachable = result.serverReachable,
                    errorBanner = DashboardErrorBanner(
                        title = "Authentication failed (HTTP ${result.statusCode})",
                        detail = "Server is reachable, but the management key was rejected. Update the key in Connection settings.",
                    ),
                )
            }

            is OverviewFetchResult.ManagementUnavailable -> {
                applyFailedRefresh(
                    serverReachable = result.serverReachable,
                    errorBanner = DashboardErrorBanner(
                        title = "Management API unavailable (HTTP ${result.statusCode})",
                        detail = "Server is reachable, but /v8/management/credentials returned ${result.statusCode}. Check that this CLIProxyAPI version exposes the route and allows remote management access.",
                    ),
                )
            }

            is OverviewFetchResult.Unreachable -> {
                applyFailedRefresh(
                    serverReachable = false,
                    errorBanner = DashboardErrorBanner(
                        title = "Server unreachable",
                        detail = result.reason.userGuidance(config = config, detail = result.detail),
                    ),
                )
            }

            is OverviewFetchResult.InvalidResponse -> {
                applyFailedRefresh(
                    serverReachable = result.serverReachable,
                    errorBanner = DashboardErrorBanner(
                        title = "Unexpected server response",
                        detail = result.detail,
                    ),
                )
            }
        }
    }

    private fun applyCredentials(config: ServerConnectionConfig, snapshot: ServerHealthSnapshot) {
        val cards = snapshot.credentials
            .map { it.toCardUiModel() }
            .sortedWith(compareBy<CredentialCardUiModel> { it.providerLabel }.thenBy { it.isDisabled == true })

        _state.update {
            it.copy(
                status = DashboardStatus.READY,
                isConfigured = true,
                serverBaseUrl = config.baseUrl(),
                isRefreshing = false,
                isLoadingQuotas = true,
                isReachable = snapshot.reachable,
                isAuthenticated = snapshot.authenticated,
                lastSuccessfulRefreshEpochMs = clock(),
                credentials = cards,
                otherCredentialCount = snapshot.otherCredentialCount,
                errorBanner = null,
                isStale = false,
                updatingCredentialNames = emptySet(),
            )
        }
        cache.save(_state.value.toCacheSnapshot(config.baseUrl()))
    }

    private fun applyQuotaResult(config: ServerConnectionConfig, result: OverviewFetchResult) {
        when (result) {
            is OverviewFetchResult.Success -> {
                val sampleTime = clock()
                val newPoints = result.snapshot.credentials.flatMap { credential ->
                    val account = credential.accountIdentity ?: credential.name ?: credential.authIndex ?: "Unknown account"
                    val identity = credential.name ?: credential.authIndex ?: account
                    val codex = credential.codexQuota?.windows.orEmpty().mapNotNull { window ->
                        window.remainingPercent.takeIf { it in 0..100 }?.let { remaining ->
                            QuotaHistoryPoint(
                                seriesKey = "${credential.rawProvider}:${identity}:${window.label}",
                                providerLabel = when (credential.provider) {
                                    CredentialProvider.CODEX -> "Codex"
                                    CredentialProvider.ANTIGRAVITY -> "Antigravity"
                                    is CredentialProvider.OTHER -> credential.rawProvider ?: "Other"
                                },
                                accountLabel = account,
                                quotaLabel = window.label,
                                remainingPercent = remaining,
                                resetAtEpochMs = window.resetsAtEpochSeconds?.times(1000),
                                sampledAtEpochMs = sampleTime,
                            )
                        }
                    }
                    val antigravity = credential.antigravityQuota?.groups.orEmpty().mapNotNull { group ->
                        group.remainingPercent?.takeIf { it in 0..100 }?.let { remaining ->
                            QuotaHistoryPoint(
                                seriesKey = "${credential.rawProvider}:${identity}:${group.label}:${group.window}",
                                providerLabel = "Antigravity",
                                accountLabel = account,
                                quotaLabel = group.label,
                                remainingPercent = remaining,
                                resetAtEpochMs = group.resetTime?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() },
                                sampledAtEpochMs = sampleTime,
                            )
                        }
                    }
                    codex + antigravity
                }
                val quotaByName = result.snapshot.credentials.associateBy { it.name }
                _state.update { current ->
                    current.copy(
                        isLoadingQuotas = false,
                        credentials = current.credentials.map { card ->
                            val enriched = card.credentialName?.let(quotaByName::get)
                            if (enriched == null) card else card.copy(
                                codexQuota = enriched.codexQuota,
                                antigravityQuota = enriched.antigravityQuota,
                            )
                        },
                        errorBanner = null,
                        quotaHistory = (current.quotaHistory + newPoints)
                            .filter { it.sampledAtEpochMs >= sampleTime - QUOTA_HISTORY_RETENTION_MS }
                            .takeLast(MAX_QUOTA_HISTORY_POINTS),
                    )
                }
                cache.save(_state.value.toCacheSnapshot(config.baseUrl()))
            }
            else -> {
                _state.update {
                    it.copy(
                        isLoadingQuotas = false,
                        errorBanner = DashboardErrorBanner(
                            title = "Quota data unavailable",
                            detail = "Credentials loaded successfully. Quota providers did not respond, so try refreshing quotas later.",
                        ),
                    )
                }
            }
        }
    }

    private fun applyFailedRefresh(serverReachable: Boolean, errorBanner: DashboardErrorBanner) {
        _state.update {
            val hasSuccessfulRefresh = it.lastSuccessfulRefreshEpochMs != null
            it.copy(
                status = DashboardStatus.ERROR,
                isRefreshing = false,
                isReachable = if (hasSuccessfulRefresh) it.isReachable else serverReachable,
                isAuthenticated = if (hasSuccessfulRefresh) it.isAuthenticated else false,
                isStale = hasSuccessfulRefresh,
                errorBanner = errorBanner,
                updatingCredentialNames = emptySet(),
            )
        }
    }
}

private fun CredentialOverview.toCardUiModel(): CredentialCardUiModel {
    val providerLabel = when (provider) {
        CredentialProvider.CODEX -> "Codex"
        CredentialProvider.ANTIGRAVITY -> "Antigravity"
        is CredentialProvider.OTHER -> provider.rawName ?: UNAVAILABLE_LABEL
    }

    val availabilityLabel = when (availability) {
        CredentialAvailability.AVAILABLE -> "Available"
        CredentialAvailability.UNAVAILABLE -> UNAVAILABLE_LABEL
        CredentialAvailability.DISABLED -> "Disabled"
        CredentialAvailability.UNKNOWN -> UNAVAILABLE_LABEL
    }

    return CredentialCardUiModel(
        provider = provider,
        providerLabel = providerLabel,
        statusLabel = status?.takeIf { it.isNotBlank() } ?: UNAVAILABLE_LABEL,
        availability = availability,
        availabilityLabel = availabilityLabel,
        accountIdentityLabel = accountIdentity?.takeIf { it.isNotBlank() } ?: UNAVAILABLE_LABEL,
        credentialName = name,
        isDisabled = isDisabled,
        authIndex = authIndex,
        projectId = projectId,
        chatgptAccountId = chatgptAccountId,
        planType = planType,
        codexQuota = codexQuota,
        antigravityQuota = antigravityQuota,
    )
}

private fun CredentialCardUiModel.toCredentialOverview() = CredentialOverview(
    provider = provider,
    name = credentialName,
    authIndex = authIndex,
    accountIdentity = accountIdentityLabel,
    status = statusLabel,
    availability = availability,
    isDisabled = isDisabled,
    projectId = projectId,
    chatgptAccountId = chatgptAccountId,
    planType = planType,
    codexQuota = codexQuota,
    antigravityQuota = antigravityQuota,
)

private const val UNAVAILABLE_LABEL = "Unavailable"
private const val DASHBOARD_FRESHNESS_WINDOW_MS = 30_000L
private const val QUOTA_HISTORY_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
private const val MAX_QUOTA_HISTORY_POINTS = 20_000
