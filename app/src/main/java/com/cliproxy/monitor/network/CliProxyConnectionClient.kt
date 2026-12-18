package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ServerConnectionConfig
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
    NETWORK,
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
 * OkHttp-backed [CliProxyConnectionClient] verifying `/healthz` liveness and
 * authenticated `/v8/management/credentials` access.
 */
class OkHttpCliProxyApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CliProxyConnectionClient {

    override suspend fun testConnection(
        config: ServerConnectionConfig,
        managementKey: String,
    ): ConnectionTestResult = withContext(ioDispatcher) {
        val baseUrl = config.baseUrl()

        val healthResult = checkHealthz(baseUrl)
        if (healthResult != null) {
            return@withContext healthResult
        }

        checkManagementCredentials(baseUrl, managementKey)
    }

    private fun checkHealthz(baseUrl: String): ConnectionTestResult? {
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
                    ConnectionTestResult.UnexpectedError(
                        detail = formatHttpDetail("Health check failed (HTTP ${response.code})", snippet),
                    )
                }
            }
        } catch (e: IOException) {
            e.toUnreachableResult()
        }
    }

    private fun checkManagementCredentials(
        baseUrl: String,
        managementKey: String,
    ): ConnectionTestResult {
        val request = Request.Builder()
            .url("$baseUrl/v8/management/credentials")
            .get()
            .header("Authorization", "Bearer $managementKey")
            .header("Accept", APPLICATION_JSON)
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val snippet = response.readBodySnippet()
                when {
                    response.isSuccessful -> ConnectionTestResult.Connected
                    response.code == 401 || response.code == 403 -> {
                        ConnectionTestResult.InvalidCredentials(
                            statusCode = response.code,
                            detail = snippet.ifEmpty { "HTTP ${response.code}" },
                        )
                    }
                    response.code == 404 -> {
                        ConnectionTestResult.ManagementUnavailable(
                            statusCode = response.code,
                            detail = snippet.ifEmpty { "HTTP 404 Not Found" },
                        )
                    }
                    else -> {
                        ConnectionTestResult.UnexpectedError(
                            detail = formatHttpDetail("Management API returned HTTP ${response.code}", snippet),
                        )
                    }
                }
            }
        } catch (e: IOException) {
            e.toUnreachableResult()
        }
    }

    private fun Response.readBodySnippet(): String =
        body?.string()?.trim()?.take(MAX_DETAIL_CHARS).orEmpty()

    private fun formatHttpDetail(prefix: String, snippet: String): String =
        if (snippet.isNotEmpty()) "$prefix: $snippet" else prefix

    private fun IOException.toUnreachableResult(): ConnectionTestResult.Unreachable {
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
        return ConnectionTestResult.Unreachable(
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
