package com.cliproxy.monitor.connection

import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.ConnectionTestResult
import com.cliproxy.monitor.network.UnreachableReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Visual severity for connection status feedback banners.
 */
enum class ConnectionStatusSeverity {
    SUCCESS,
    INFO,
    ERROR,
}

/**
 * User-facing feedback message shown after saving or testing the CLIProxyAPI connection.
 */
data class ConnectionStatusBanner(
    val severity: ConnectionStatusSeverity,
    val title: String,
    val detail: String,
)

/**
 * Immutable UI state for the Connection setup screen.
 */
data class ConnectionUiState(
    val scheme: ConnectionScheme = ConnectionScheme.HTTP,
    val hostInput: String = "",
    val portInput: String = ServerConnectionConfig.DEFAULT_PORT.toString(),
    val managementKeyInput: String = "",
    val isManagementKeyVisible: Boolean = false,
    val hostError: String? = null,
    val portError: String? = null,
    val managementKeyError: String? = null,
    val isTesting: Boolean = false,
    val hasSavedConfig: Boolean = false,
    val savedBaseUrl: String? = null,
    val statusMessage: ConnectionStatusBanner? = null,
)

/**
 * Pure-Kotlin state controller managing connection editing, validation, persistence, and probing.
 */
class ConnectionController(
    private val repository: ConnectionRepository,
    private val apiClient: CliProxyConnectionClient,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(loadInitialState())

    /** Observable UI state for Compose and unit tests. */
    val state: StateFlow<ConnectionUiState> = _state.asStateFlow()

    fun onSchemeSelected(scheme: ConnectionScheme) {
        _state.update { it.copy(scheme = scheme, hostError = null) }
    }

    fun onHostChanged(host: String) {
        _state.update { it.copy(hostInput = host, hostError = null) }
    }

    fun onPortChanged(port: String) {
        _state.update { it.copy(portInput = port, portError = null) }
    }

    fun onManagementKeyChanged(key: String) {
        _state.update { it.copy(managementKeyInput = key, managementKeyError = null) }
    }

    fun toggleManagementKeyVisibility() {
        _state.update { it.copy(isManagementKeyVisible = !it.isManagementKeyVisible) }
    }

    /**
     * Validates and saves connection settings without performing a network test.
     */
    fun saveSettings() {
        val current = _state.value
        val validation = ConnectionValidation.validate(
            scheme = current.scheme,
            rawHost = current.hostInput,
            rawPort = current.portInput,
        )

        if (validation is ConnectionValidationResult.Invalid) {
            _state.update {
                it.copy(
                    hostError = validation.hostError,
                    portError = validation.portError,
                )
            }
            return
        }

        val config = (validation as ConnectionValidationResult.Valid).config
        val trimmedKey = current.managementKeyInput.trim()
        repository.save(config = config, managementKey = trimmedKey)

        _state.update {
            it.copy(
                scheme = config.scheme,
                hostInput = config.host,
                portInput = config.port.toString(),
                managementKeyInput = trimmedKey,
                hostError = null,
                portError = null,
                managementKeyError = null,
                hasSavedConfig = trimmedKey.isNotEmpty(),
                savedBaseUrl = config.baseUrl(),
                statusMessage = ConnectionStatusBanner(
                    severity = ConnectionStatusSeverity.INFO,
                    title = "Settings saved",
                    detail = if (trimmedKey.isNotEmpty()) {
                        "Saved ${config.baseUrl()} and encrypted management key."
                    } else {
                        "Saved ${config.baseUrl()}. Enter a management key to test the connection."
                    },
                ),
            )
        }
    }

    /**
     * Validates connection settings and management key, persists them, and tests the live server.
     */
    fun saveAndTestConnection() {
        val current = _state.value
        if (current.isTesting) return

        val validation = ConnectionValidation.validate(
            scheme = current.scheme,
            rawHost = current.hostInput,
            rawPort = current.portInput,
        )
        val trimmedKey = current.managementKeyInput.trim()
        val keyError = if (trimmedKey.isEmpty()) "Management key is required" else null

        if (validation is ConnectionValidationResult.Invalid || keyError != null) {
            val invalid = validation as? ConnectionValidationResult.Invalid
            _state.update {
                it.copy(
                    hostError = invalid?.hostError,
                    portError = invalid?.portError,
                    managementKeyError = keyError,
                )
            }
            return
        }

        val config = (validation as ConnectionValidationResult.Valid).config
        repository.save(config = config, managementKey = trimmedKey)

        _state.update {
            it.copy(
                scheme = config.scheme,
                hostInput = config.host,
                portInput = config.port.toString(),
                managementKeyInput = trimmedKey,
                hostError = null,
                portError = null,
                managementKeyError = null,
                hasSavedConfig = true,
                savedBaseUrl = config.baseUrl(),
                isTesting = true,
                statusMessage = null,
            )
        }

        scope.launch {
            val result = apiClient.testConnection(config = config, managementKey = trimmedKey)
            val banner = mapTestResultToBanner(config, result)
            _state.update {
                it.copy(
                    isTesting = false,
                    statusMessage = banner,
                )
            }
        }
    }

    private fun loadInitialState(): ConnectionUiState {
        val stored = repository.load()
        return ConnectionUiState(
            scheme = stored.config.scheme,
            hostInput = stored.config.host,
            portInput = stored.config.port.toString(),
            managementKeyInput = stored.managementKey.orEmpty(),
            hasSavedConfig = stored.isConfigured,
            savedBaseUrl = stored.config.takeIf { it.host.isNotBlank() }?.baseUrl(),
        )
    }

    private fun mapTestResultToBanner(
        config: ServerConnectionConfig,
        result: ConnectionTestResult,
    ): ConnectionStatusBanner = when (result) {
        is ConnectionTestResult.Connected -> ConnectionStatusBanner(
            severity = ConnectionStatusSeverity.SUCCESS,
            title = "Connected to ${config.baseUrl()}",
            detail = "Server liveness (/healthz) and management key authentication succeeded.",
        )

        is ConnectionTestResult.InvalidCredentials -> ConnectionStatusBanner(
            severity = ConnectionStatusSeverity.ERROR,
            title = "Invalid management key (HTTP ${result.statusCode})",
            detail = "Server is reachable, but the management key was rejected. Verify the key configured on CLIProxyAPI.",
        )

        is ConnectionTestResult.ManagementUnavailable -> ConnectionStatusBanner(
            severity = ConnectionStatusSeverity.ERROR,
            title = "Management API unavailable (HTTP ${result.statusCode})",
            detail = "Ensure a management key is configured and management.allow-remote is enabled on the server.",
        )

        is ConnectionTestResult.Unreachable -> {
            val guidance = when (result.reason) {
                UnreachableReason.TIMEOUT -> "Timed out reaching ${config.baseUrl()}. Confirm Tailscale is connected on this phone and CLIProxyAPI is running."
                UnreachableReason.DNS -> "Could not resolve host '${config.host}'. Check the Tailscale IP or MagicDNS name."
                UnreachableReason.CONNECTION_REFUSED -> "Connection refused at ${config.baseUrl()}. Confirm CLIProxyAPI is listening on port ${config.port}."
                UnreachableReason.TLS -> "TLS handshake failed with ${config.baseUrl()}. Check whether the server expects HTTP or HTTPS."
                UnreachableReason.NETWORK -> "Network error reaching ${config.baseUrl()} over Tailscale (${result.detail})."
            }
            ConnectionStatusBanner(
                severity = ConnectionStatusSeverity.ERROR,
                title = "Server unreachable",
                detail = guidance,
            )
        }

        is ConnectionTestResult.UnexpectedError -> ConnectionStatusBanner(
            severity = ConnectionStatusSeverity.ERROR,
            title = "Connection test failed",
            detail = result.detail,
        )
    }
}
