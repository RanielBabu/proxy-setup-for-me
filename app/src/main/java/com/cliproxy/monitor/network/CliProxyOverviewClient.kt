package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.overview.ServerHealthSnapshot

/**
 * Outcome of fetching server liveness and credential overview from CLIProxyAPI.
 */
sealed interface OverviewFetchResult {
    data class Success(
        val snapshot: ServerHealthSnapshot,
    ) : OverviewFetchResult

    data class InvalidCredentials(
        val serverReachable: Boolean,
        val statusCode: Int,
        val detail: String,
    ) : OverviewFetchResult

    data class ManagementUnavailable(
        val serverReachable: Boolean,
        val statusCode: Int,
        val detail: String,
    ) : OverviewFetchResult

    data class Unreachable(
        val reason: UnreachableReason,
        val detail: String,
    ) : OverviewFetchResult

    data class InvalidResponse(
        val serverReachable: Boolean,
        val detail: String,
    ) : OverviewFetchResult
}

/**
 * Network client seam for fetching server health and credential overview.
 */
interface CliProxyOverviewClient {
    /** Fetches health and credentials without waiting for provider quota APIs. */
    suspend fun fetchCredentials(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult = fetchOverview(config, managementKey)

    /** Enriches an already fetched credential snapshot with provider quotas. */
    suspend fun fetchQuotas(
        config: ServerConnectionConfig,
        managementKey: String,
        snapshot: ServerHealthSnapshot,
    ): OverviewFetchResult = OverviewFetchResult.Success(snapshot)

    suspend fun fetchOverview(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult

    suspend fun setCredentialDisabled(
        config: ServerConnectionConfig,
        managementKey: String,
        credentialName: String,
        disabled: Boolean,
    ): CredentialStatusUpdateResult = CredentialStatusUpdateResult.Failure("Credential updates are unavailable.")
}

sealed interface CredentialStatusUpdateResult {
    data object Success : CredentialStatusUpdateResult
    data class Failure(val detail: String) : CredentialStatusUpdateResult
}
