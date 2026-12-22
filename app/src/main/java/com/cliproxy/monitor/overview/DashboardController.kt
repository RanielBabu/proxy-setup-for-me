package com.cliproxy.monitor.overview

import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyOverviewClient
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
 * Display-ready model for a Codex or Antigravity credential card.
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
)

/**
 * Pure-Kotlin state controller loading connection health and Codex/Antigravity credential overview.
 */
class DashboardController(
    private val repository: ConnectionRepository,
    private val overviewClient: CliProxyOverviewClient,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cache: DashboardCache = EmptyDashboardCache,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(loadInitialState())

    /** Observable UI state for Compose and unit tests. */
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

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

        if (_state.value.isRefreshing) return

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
            } else {
                applyFetchResult(config = config, result = result)
            }
        }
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

    private fun loadInitialState(): DashboardUiState {
        val stored = repository.load()
        val serverBaseUrl = stored.config.baseUrl()
        val cached = cache.load()?.takeIf { it.serverBaseUrl == serverBaseUrl }
        return if (!stored.isConfigured) {
            DashboardUiState(
                status = DashboardStatus.UNCONFIGURED,
                isConfigured = false,
                serverBaseUrl = stored.config.takeIf { it.host.isNotBlank() }?.baseUrl(),
            )
        } else {
            DashboardUiState(
                status = DashboardStatus.IDLE,
                isConfigured = true,
                serverBaseUrl = serverBaseUrl,
            ).let { initial -> cached?.let { snapshot -> initial.copy(
                isReachable = snapshot.isReachable,
                isAuthenticated = snapshot.isAuthenticated,
                lastSuccessfulRefreshEpochMs = snapshot.lastSuccessfulRefreshEpochMs,
                credentials = snapshot.credentials,
                otherCredentialCount = snapshot.otherCredentialCount,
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
            .filter { it.provider == CredentialProvider.CODEX || it.provider == CredentialProvider.ANTIGRAVITY }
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

private const val UNAVAILABLE_LABEL = "Unavailable"
private const val DASHBOARD_FRESHNESS_WINDOW_MS = 30_000L
