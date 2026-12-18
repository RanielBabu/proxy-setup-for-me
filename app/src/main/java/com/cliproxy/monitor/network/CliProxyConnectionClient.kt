package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.overview.CredentialProvider
import com.cliproxy.monitor.overview.ServerHealthSnapshot
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Categorized network failure causes when CLIProxyAPI cannot be reached.
 */
enum class UnreachableReason {
    TIMEOUT,
    DNS,
    CONNECTION_REFUSED,
    TLS,
    NETWORK;

    fun userGuidance(config: ServerConnectionConfig, detail: String): String = when (this) {
        TIMEOUT -> "Timed out reaching ${config.baseUrl()}. Confirm Tailscale is connected on this phone and CLIProxyAPI is running."
        DNS -> "Could not resolve host '${config.host}'. Check the Tailscale IP or MagicDNS name."
        CONNECTION_REFUSED -> "Connection refused at ${config.baseUrl()}. Confirm CLIProxyAPI is listening on port ${config.port}."
        TLS -> "TLS handshake failed with ${config.baseUrl()}. Check whether the server expects HTTP or HTTPS."
        NETWORK -> "Network error reaching ${config.baseUrl()} over Tailscale ($detail)."
    }
}

/**
 * Outcome of testing connectivity and management authentication against CLIProxyAPI.
 */
sealed interface ConnectionTestResult {
    data object Connected : ConnectionTestResult

    data class InvalidCredentials(
        val statusCode: Int,
        val detail: String,
    ) : ConnectionTestResult

    data class ManagementUnavailable(
        val statusCode: Int,
        val detail: String,
    ) : ConnectionTestResult

    data class Unreachable(
        val reason: UnreachableReason,
        val detail: String,
    ) : ConnectionTestResult

    data class UnexpectedError(
        val detail: String,
    ) : ConnectionTestResult
}

/**
 * Network client seam for verifying CLIProxyAPI reachability and management credentials.
 */
interface CliProxyConnectionClient {
    suspend fun testConnection(
        config: ServerConnectionConfig,
        managementKey: String,
    ): ConnectionTestResult
}

/**
 * OkHttp-backed client verifying `/healthz` liveness and querying authenticated
 * `/v8/management/credentials` access.
 */
class OkHttpCliProxyApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val parser: CredentialsResponseParser = CredentialsResponseParser(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : CliProxyConnectionClient, CliProxyOverviewClient {

    private sealed interface CredentialsFetchOutcome {
        data class Success(val rawBody: String) : CredentialsFetchOutcome
        data class InvalidCredentials(val statusCode: Int, val detail: String) : CredentialsFetchOutcome
        data class ManagementUnavailable(val statusCode: Int, val detail: String) : CredentialsFetchOutcome
        data class HttpError(val detail: String) : CredentialsFetchOutcome
        data class Unreachable(val reason: UnreachableReason, val detail: String) : CredentialsFetchOutcome
    }

    override suspend fun testConnection(
        config: ServerConnectionConfig,
        managementKey: String,
    ): ConnectionTestResult = withContext(ioDispatcher) {
        when (val outcome = executeHealthAndCredentialsCheck(config, managementKey)) {
            is CredentialsFetchOutcome.Success -> ConnectionTestResult.Connected
            is CredentialsFetchOutcome.InvalidCredentials -> ConnectionTestResult.InvalidCredentials(
                statusCode = outcome.statusCode,
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.ManagementUnavailable -> ConnectionTestResult.ManagementUnavailable(
                statusCode = outcome.statusCode,
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.HttpError -> ConnectionTestResult.UnexpectedError(
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.Unreachable -> ConnectionTestResult.Unreachable(
                reason = outcome.reason,
                detail = outcome.detail,
            )
        }
    }

    override suspend fun fetchOverview(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult = withContext(ioDispatcher) {
        when (val outcome = executeHealthAndCredentialsCheck(config, managementKey)) {
            is CredentialsFetchOutcome.Success -> when (val parsed = parser.parse(outcome.rawBody)) {
                is CredentialsParseResult.Success -> {
                    val otherCount = parsed.credentials.count { it.provider is CredentialProvider.OTHER }
                    OverviewFetchResult.Success(
                        snapshot = ServerHealthSnapshot(
                            reachable = true,
                            authenticated = true,
                            credentials = parsed.credentials,
                            otherCredentialCount = otherCount,
                            fetchedAtEpochMs = clock(),
                        ),
                    )
                }
                is CredentialsParseResult.Failure -> OverviewFetchResult.InvalidResponse(
                    serverReachable = true,
                    detail = parsed.detail,
                )
            }
            is CredentialsFetchOutcome.InvalidCredentials -> OverviewFetchResult.InvalidCredentials(
                serverReachable = true,
                statusCode = outcome.statusCode,
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.ManagementUnavailable -> OverviewFetchResult.ManagementUnavailable(
                serverReachable = true,
                statusCode = outcome.statusCode,
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.HttpError -> OverviewFetchResult.InvalidResponse(
                serverReachable = true,
                detail = outcome.detail,
            )
            is CredentialsFetchOutcome.Unreachable -> OverviewFetchResult.Unreachable(
                reason = outcome.reason,
                detail = outcome.detail,
            )
        }
    }

    private fun executeHealthAndCredentialsCheck(
        config: ServerConnectionConfig,
        managementKey: String,
    ): CredentialsFetchOutcome {
        val baseUrl = config.baseUrl()
        val healthFailure = checkHealthz(baseUrl)
        if (healthFailure != null) {
            return healthFailure
        }
        return fetchManagementCredentials(baseUrl, managementKey)
    }

    private fun checkHealthz(baseUrl: String): CredentialsFetchOutcome? {
        val request = Request.Builder()
            .url("$baseUrl/healthz")
            .get()
            .header("Accept", APPLICATION_JSON)
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    null
                } else {
                    val snippet = response.readBodySnippet()
                    CredentialsFetchOutcome.HttpError(
                        detail = formatHttpDetail("Health check failed (HTTP ${response.code})", snippet),
                    )
                }
            }
        } catch (e: IOException) {
            e.toUnreachableOutcome()
        }
    }

    private fun fetchManagementCredentials(
        baseUrl: String,
        managementKey: String,
    ): CredentialsFetchOutcome {
        val request = Request.Builder()
            .url("$baseUrl/v8/management/credentials")
            .get()
            .header("Authorization", "Bearer $managementKey")
            .header("Accept", APPLICATION_JSON)
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val snippet = rawBody.trim().take(MAX_DETAIL_CHARS)
                when {
                    response.isSuccessful -> CredentialsFetchOutcome.Success(rawBody)
                    response.code == 401 || response.code == 403 -> {
                        CredentialsFetchOutcome.InvalidCredentials(
                            statusCode = response.code,
                            detail = snippet.ifEmpty { "HTTP ${response.code}" },
                        )
                    }
                    response.code == 404 -> {
                        CredentialsFetchOutcome.ManagementUnavailable(
                            statusCode = response.code,
                            detail = snippet.ifEmpty { "HTTP 404 Not Found" },
                        )
                    }
                    else -> {
                        CredentialsFetchOutcome.HttpError(
                            detail = formatHttpDetail("Management API returned HTTP ${response.code}", snippet),
                        )
                    }
                }
            }
        } catch (e: IOException) {
            e.toUnreachableOutcome()
        }
    }

    private fun Response.readBodySnippet(): String =
        body?.string()?.trim()?.take(MAX_DETAIL_CHARS).orEmpty()

    private fun formatHttpDetail(prefix: String, snippet: String): String =
        if (snippet.isNotEmpty()) "$prefix: $snippet" else prefix

    private fun IOException.toUnreachableOutcome(): CredentialsFetchOutcome.Unreachable {
        val reason = when {
            this is SocketTimeoutException -> UnreachableReason.TIMEOUT
            this is UnknownHostException -> UnreachableReason.DNS
            this is ConnectException -> UnreachableReason.CONNECTION_REFUSED
            this is SSLException -> UnreachableReason.TLS
            cause is SocketTimeoutException -> UnreachableReason.TIMEOUT
            cause is UnknownHostException -> UnreachableReason.DNS
            cause is ConnectException -> UnreachableReason.CONNECTION_REFUSED
            cause is SSLException -> UnreachableReason.TLS
            else -> UnreachableReason.NETWORK
        }
        return CredentialsFetchOutcome.Unreachable(
            reason = reason,
            detail = message ?: javaClass.simpleName,
        )
    }

    companion object {
        private const val APPLICATION_JSON = "application/json"
        private const val MAX_DETAIL_CHARS = 240

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
