package com.cliproxy.monitor.overview

import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyOverviewClient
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
    val isReachable: Boolean? = null,
    val isAuthenticated: Boolean? = null,
    val lastSuccessfulRefreshEpochMs: Long? = null,
    val isStale: Boolean = false,
    val credentials: List<CredentialCardUiModel> = emptyList(),
    val otherCredentialCount: Int = 0,
    val errorBanner: DashboardErrorBanner? = null,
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
                isStale = false,
            )
        }

        scope.launch {
            val result = overviewClient.fetchOverview(config = config, managementKey = managementKey)
            applyFetchResult(config = config, result = result)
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
                val snapshot = result.snapshot
                val cards = snapshot.credentials
                    .filter {
                        it.provider == CredentialProvider.CODEX ||
                            it.provider == CredentialProvider.ANTIGRAVITY
                    }
                    .map { it.toCardUiModel() }

                _state.update {
                    it.copy(
                        status = DashboardStatus.READY,
                        isConfigured = true,
                        serverBaseUrl = config.baseUrl(),
                        isRefreshing = false,
                        isReachable = snapshot.reachable,
                        isAuthenticated = snapshot.authenticated,
                        lastSuccessfulRefreshEpochMs = clock(),
                        credentials = cards,
                        otherCredentialCount = snapshot.otherCredentialCount,
                        errorBanner = null,
                        isStale = false,
                    )
                }
                cache.save(_state.value.toCacheSnapshot(config.baseUrl()))
            }

            is OverviewFetchResult.InvalidCredentials -> {
                _state.update {
                    it.copy(
                        status = DashboardStatus.ERROR,
                        isRefreshing = false,
                        isReachable = if (it.lastSuccessfulRefreshEpochMs == null) result.serverReachable else it.isReachable,
                        isAuthenticated = if (it.lastSuccessfulRefreshEpochMs == null) false else it.isAuthenticated,
                        isStale = it.lastSuccessfulRefreshEpochMs != null,
                        errorBanner = DashboardErrorBanner(
                            title = "Authentication failed (HTTP ${result.statusCode})",
                            detail = "Server is reachable, but the management key was rejected. Update the key in Connection settings.",
                        ),
                    )
                }
            }

            is OverviewFetchResult.ManagementUnavailable -> {
                _state.update {
                    it.copy(
                        status = DashboardStatus.ERROR,
                        isRefreshing = false,
                        isReachable = if (it.lastSuccessfulRefreshEpochMs == null) result.serverReachable else it.isReachable,
                        isAuthenticated = if (it.lastSuccessfulRefreshEpochMs == null) false else it.isAuthenticated,
                        isStale = it.lastSuccessfulRefreshEpochMs != null,
                        errorBanner = DashboardErrorBanner(
                            title = "Management API unavailable (HTTP ${result.statusCode})",
                            detail = "Server is reachable, but /v8/management/credentials returned ${result.statusCode}. Check that this CLIProxyAPI version exposes the route and allows remote management access.",
                        ),
                    )
                }
            }

            is OverviewFetchResult.Unreachable -> {
                _state.update {
                    it.copy(
                        status = DashboardStatus.ERROR,
                        isRefreshing = false,
                        isReachable = if (it.lastSuccessfulRefreshEpochMs == null) false else it.isReachable,
                        isAuthenticated = if (it.lastSuccessfulRefreshEpochMs == null) false else it.isAuthenticated,
                        isStale = it.lastSuccessfulRefreshEpochMs != null,
                        errorBanner = DashboardErrorBanner(
                            title = "Server unreachable",
                            detail = result.reason.userGuidance(config = config, detail = result.detail),
                        ),
                    )
                }
            }

            is OverviewFetchResult.InvalidResponse -> {
                _state.update {
                    it.copy(
                        status = DashboardStatus.ERROR,
                        isRefreshing = false,
                        isReachable = if (it.lastSuccessfulRefreshEpochMs == null) result.serverReachable else it.isReachable,
                        isAuthenticated = if (it.lastSuccessfulRefreshEpochMs == null) false else it.isAuthenticated,
                        isStale = it.lastSuccessfulRefreshEpochMs != null,
                        errorBanner = DashboardErrorBanner(
                            title = "Unexpected server response",
                            detail = result.detail,
                        ),
                    )
                }
            }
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
        authIndex = authIndex,
        projectId = projectId,
        chatgptAccountId = chatgptAccountId,
        planType = planType,
        codexQuota = codexQuota,
        antigravityQuota = antigravityQuota,
    )
}

private const val UNAVAILABLE_LABEL = "Unavailable"
