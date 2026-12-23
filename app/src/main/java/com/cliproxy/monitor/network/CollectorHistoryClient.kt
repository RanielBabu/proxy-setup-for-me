package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.overview.QuotaHistoryPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Read-only client for the optional server-side quota collector. */
interface CollectorHistoryClient {
    suspend fun fetchHistory(config: ServerConnectionConfig, managementKey: String): List<QuotaHistoryPoint>?
}

class OkHttpCollectorHistoryClient(
    private val httpClient: okhttp3.OkHttpClient = OkHttpCollectorHistoryClient.defaultHttpClient(),
) : CollectorHistoryClient {
    override suspend fun fetchHistory(config: ServerConnectionConfig, managementKey: String): List<QuotaHistoryPoint>? {
        val request = okhttp3.Request.Builder()
            .url(config.collectorBaseUrl() + "/api/summary")
            .get()
            .header("Authorization", "Bearer $managementKey")
            .header("Accept", "application/json")
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val root = Json.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject ?: return null
                val samples = root["samples"] as? kotlinx.serialization.json.JsonArray ?: return null
                samples.mapNotNull { element ->
                    val sample = element as? JsonObject ?: return@mapNotNull null
                    val remaining = sample.number("remaining_percent")?.toInt()?.takeIf { it in 0..100 } ?: return@mapNotNull null
                    val sampledAt = sample.string("sampled_at")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@mapNotNull null
                    val provider = sample.string("provider") ?: return@mapNotNull null
                    val label = sample.string("label") ?: "quota"
                    QuotaHistoryPoint(
                        seriesKey = "collector:${sample.string("auth_index") ?: "unknown"}:$provider:$label",
                        providerLabel = provider.replaceFirstChar { it.uppercase() },
                        accountLabel = sample.string("auth_index") ?: "Unknown account",
                        quotaLabel = label,
                        remainingPercent = remaining,
                        resetAtEpochMs = parseReset(sample["reset_at"]),
                        sampledAtEpochMs = sampledAt,
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.number(key: String): Double? = string(key)?.toDoubleOrNull()

    private fun parseReset(value: kotlinx.serialization.json.JsonElement?): Long? {
        val raw = (value as? JsonPrimitive)?.content ?: return null
        return raw.toLongOrNull()?.let { if (it < 10_000_000_000L) it * 1000 else it }
            ?: runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
    }

    companion object {
        private fun defaultHttpClient() = okhttp3.OkHttpClient.Builder()
            .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(7, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
}
