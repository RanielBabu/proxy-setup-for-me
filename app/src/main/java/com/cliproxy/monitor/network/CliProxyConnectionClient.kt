package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.overview.CredentialAvailability
import com.cliproxy.monitor.overview.CredentialProvider
import com.cliproxy.monitor.overview.CodexQuota
import com.cliproxy.monitor.overview.CodexQuotaWindow
import com.cliproxy.monitor.overview.AntigravityQuota
import com.cliproxy.monitor.overview.AntigravityQuotaGroup
import com.cliproxy.monitor.overview.ServerHealthSnapshot
import com.cliproxy.monitor.network.CredentialStatusUpdateResult
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType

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
    private val quotaHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    override suspend fun setCredentialDisabled(
        config: ServerConnectionConfig,
        managementKey: String,
        credentialName: String,
        disabled: Boolean,
    ): CredentialStatusUpdateResult = withContext(ioDispatcher) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("name", kotlinx.serialization.json.JsonPrimitive(credentialName))
            put("disabled", kotlinx.serialization.json.JsonPrimitive(disabled))
        }.toString().toRequestBody(APPLICATION_JSON.toMediaType())
        val request = Request.Builder()
            .url("${config.baseUrl()}/v8/management/credentials/status")
            .patch(body)
            .header("Authorization", "Bearer $managementKey")
            .header("Accept", APPLICATION_JSON)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    CredentialStatusUpdateResult.Success
                } else {
                    val detail = response.readBodySnippet().ifBlank { "HTTP ${response.code}" }
                    CredentialStatusUpdateResult.Failure("Server rejected the status change (HTTP ${response.code}): $detail")
                }
            }
        } catch (e: IOException) {
            CredentialStatusUpdateResult.Failure(e.message ?: "Could not reach the server.")
        }
    }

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

    override suspend fun fetchCredentials(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult = withContext(ioDispatcher) {
        when (val outcome = executeHealthAndCredentialsCheck(config, managementKey)) {
            is CredentialsFetchOutcome.Success -> when (val parsed = parser.parse(outcome.rawBody)) {
                is CredentialsParseResult.Success -> {
                    val credentials = parsed.credentials
                    val otherCount = credentials.count { it.provider is CredentialProvider.OTHER }
                    OverviewFetchResult.Success(
                        snapshot = ServerHealthSnapshot(
                            reachable = true,
                            authenticated = true,
                            credentials = credentials,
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

    override suspend fun fetchQuotas(
        config: ServerConnectionConfig,
        managementKey: String,
        snapshot: ServerHealthSnapshot,
    ): OverviewFetchResult = withContext(ioDispatcher) {
        val credentials = coroutineScope {
            snapshot.credentials.map { credential ->
                async {
                    when {
                        credential.authIndex.isNullOrBlank() && credential.provider == CredentialProvider.ANTIGRAVITY -> credential.copy(antigravityQuota = AntigravityQuota(emptyList(), "Auth index unavailable"))
                        credential.authIndex.isNullOrBlank() -> credential
                        credential.provider == CredentialProvider.CODEX -> credential.copy(codexQuota = fetchCodexQuota(baseUrl = config.baseUrl(), key = managementKey, authIndex = credential.authIndex, accountId = credential.chatgptAccountId))
                        credential.provider == CredentialProvider.ANTIGRAVITY && credential.availability == CredentialAvailability.DISABLED -> credential.copy(antigravityQuota = AntigravityQuota(emptyList(), "Credential is disabled in CLIProxyAPI; enable it to query quota."))
                        credential.provider == CredentialProvider.ANTIGRAVITY -> credential.copy(antigravityQuota = fetchAntigravityQuota(baseUrl = config.baseUrl(), key = managementKey, authIndex = credential.authIndex, projectId = credential.projectId))
                        else -> credential
                    }
                }
            }.awaitAll()
        }
        OverviewFetchResult.Success(snapshot.copy(credentials = credentials))
    }

    override suspend fun fetchOverview(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult {
        return when (val credentials = fetchCredentials(config, managementKey)) {
            is OverviewFetchResult.Success -> fetchQuotas(config, managementKey, credentials.snapshot)
            else -> credentials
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

    private fun fetchCodexQuota(baseUrl: String, key: String, authIndex: String, accountId: String?): CodexQuota {
        val headers = linkedMapOf("Authorization" to "Bearer $TOKEN_PLACEHOLDER")
        accountId?.takeIf { it.isNotBlank() }?.let { headers["ChatGPT-Account-Id"] = it }
        val body = kotlinx.serialization.json.buildJsonObject {
            put("auth_index", kotlinx.serialization.json.JsonPrimitive(authIndex)); put("method", kotlinx.serialization.json.JsonPrimitive("GET"))
            put("url", kotlinx.serialization.json.JsonPrimitive(CODEX_USAGE_URL))
            put("header", kotlinx.serialization.json.buildJsonObject { headers.forEach { (name, value) -> put(name, kotlinx.serialization.json.JsonPrimitive(value)) } })
        }.toString()
        return try {
            executeQuotaApiCall(baseUrl, key, body) { response ->
                if (!response.isSuccessful) return CodexQuota(emptyList(), "Quota request failed (HTTP ${response.code})")
                val outer = kotlinx.serialization.json.Json.parseToJsonElement(response.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject
                    ?: return CodexQuota(emptyList(), "Invalid quota response")
                val status = (outer["status_code"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                if (status != 200) return CodexQuota(emptyList(), "Upstream quota request unavailable")
                val innerText = (outer["body"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return CodexQuota(emptyList(), "Quota fields unavailable")
                val root = kotlinx.serialization.json.Json.parseToJsonElement(innerText) as? kotlinx.serialization.json.JsonObject ?: return CodexQuota(emptyList(), "Quota fields unavailable")
                val limits = root["rate_limit"] as? kotlinx.serialization.json.JsonObject ?: root
                val windows = listOf("primary_window" to "5-hour", "secondary_window" to "Weekly").mapNotNull { (field, label) ->
                    val window = limits[field] as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    val used = (window["used_percent"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val reset = (window["reset_at"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
                    CodexQuotaWindow(label, (100.0 - used).toInt().coerceIn(0, 100), reset)
                }
                CodexQuota(windows, if (windows.isEmpty()) "Quota fields unavailable" else null)
            }
        } catch (_: Exception) { CodexQuota(emptyList(), "Quota unavailable") }
    }

    private fun fetchAntigravityQuota(baseUrl: String, key: String, authIndex: String, projectId: String?): AntigravityQuota {
        if (projectId.isNullOrBlank()) return AntigravityQuota(emptyList(), "Project ID unavailable")
        var lastResult = AntigravityQuota(emptyList(), "Gemini quota groups unavailable")
        for (quotaUrl in ANTIGRAVITY_QUOTA_URLS) {
            val requestBody = buildAntigravityQuotaRequest(authIndex, projectId, quotaUrl)
            val result = try {
                executeQuotaApiCall(baseUrl, key, requestBody, ::parseAntigravityQuotaResponse)
            } catch (_: Exception) {
                AntigravityQuota(emptyList(), "Quota request failed")
            }
            if (result.groups.any { it.remainingPercent != null }) return result
            lastResult = result
        }
        return lastResult
    }

    private fun buildAntigravityQuotaRequest(authIndex: String, projectId: String, quotaUrl: String): String =
        kotlinx.serialization.json.buildJsonObject {
            put("auth_index", kotlinx.serialization.json.JsonPrimitive(authIndex))
            put("method", kotlinx.serialization.json.JsonPrimitive("POST"))
            put("url", kotlinx.serialization.json.JsonPrimitive(quotaUrl))
            put("header", kotlinx.serialization.json.buildJsonObject {
                put("Authorization", kotlinx.serialization.json.JsonPrimitive("Bearer $TOKEN_PLACEHOLDER"))
                put("Content-Type", kotlinx.serialization.json.JsonPrimitive(APPLICATION_JSON))
                put("User-Agent", kotlinx.serialization.json.JsonPrimitive(ANTIGRAVITY_USER_AGENT))
            })
            put("data", kotlinx.serialization.json.JsonPrimitive(
                kotlinx.serialization.json.buildJsonObject {
                    put("project", kotlinx.serialization.json.JsonPrimitive(projectId))
                }.toString(),
            ))
        }.toString()

    private fun parseAntigravityQuotaResponse(response: Response): AntigravityQuota {
        if (!response.isSuccessful) {
            return AntigravityQuota(emptyList(), "Quota request failed (HTTP ${response.code})")
        }
        val outer = kotlinx.serialization.json.Json.parseToJsonElement(response.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject
            ?: return AntigravityQuota(emptyList(), "Invalid quota response")
        val status = (outer["status_code"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        if (status != 200) return AntigravityQuota(emptyList(), "Upstream quota request failed (HTTP ${status ?: "unknown"})")
        val bodyElement = outer["body"] ?: return AntigravityQuota(emptyList(), "Quota fields unavailable")
        val root = when (bodyElement) {
            is kotlinx.serialization.json.JsonPrimitive -> kotlinx.serialization.json.Json.parseToJsonElement(bodyElement.content) as? kotlinx.serialization.json.JsonObject
            is kotlinx.serialization.json.JsonObject -> bodyElement
            else -> null
        } ?: return AntigravityQuota(emptyList(), "Quota fields unavailable")
        val rawGroups = root["groups"] as? kotlinx.serialization.json.JsonArray
            ?: return AntigravityQuota(emptyList(), "Gemini quota groups unavailable")
        val groups = rawGroups.flatMap { groupElement ->
            val group = groupElement as? kotlinx.serialization.json.JsonObject ?: return@flatMap emptyList()
            val groupId = (group["displayName"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: (group["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: (group["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                ?: ""
            val bucketArray = group["buckets"] as? kotlinx.serialization.json.JsonArray ?: return@flatMap emptyList()
            val geminiBuckets = bucketArray.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.filter { bucket ->
                val bucketId = (bucket["bucketId"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["modelId"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: ""
                bucketId.startsWith("gemini-", ignoreCase = true) || bucketId.startsWith("gemini_", ignoreCase = true)
            }
            if (geminiBuckets.isEmpty()) return@flatMap emptyList()
            geminiBuckets.mapNotNull { bucket ->
                val modelId = (bucket["bucketId"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["modelId"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: groupId.ifBlank { return@mapNotNull null }
                val fraction = (bucket["remainingFraction"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                val remaining = fraction?.takeIf { it in 0.0..1.0 }?.let { (it * 100).toInt() }
                val reset = (bucket["resetTime"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["reset_time"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val window = (bucket["window"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (bucket["quotaPeriod"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                AntigravityQuotaGroup(listOf(groupId, modelId).filter { it.isNotBlank() }.joinToString(" · "), remaining, reset, window)
            }
        }
        if (groups.isEmpty()) return AntigravityQuota(emptyList(), "Gemini quota groups unavailable or response was partial")
        return AntigravityQuota(
            groups,
            "Quota fields unavailable".takeIf { groups.all { group -> group.remainingPercent == null } },
        )
    }

    private inline fun <T> executeQuotaApiCall(
        baseUrl: String,
        managementKey: String,
        body: String,
        parseResponse: (Response) -> T,
    ): T {
        val request = Request.Builder()
            .url("$baseUrl/v8/management/requests/api-call")
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer $managementKey")
            .header("Accept", APPLICATION_JSON)
            .build()
        return quotaHttpClient.newCall(request).execute().use(parseResponse)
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
        private const val TOKEN_PLACEHOLDER = "\$TOKEN\$"
        private const val CODEX_USAGE_URL = "https://chatgpt.com/backend-api/wham/usage"
        private const val ANTIGRAVITY_USER_AGENT = "antigravity/hub/2.23.0 darwin/arm64"
        private val ANTIGRAVITY_QUOTA_URLS = listOf(
            "https://daily-cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
            "https://daily-cloudcode-pa.sandbox.googleapis.com/v1internal:retrieveUserQuotaSummary",
            "https://cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
