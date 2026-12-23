package com.cliproxy.monitor.overview

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class QuotaHistoryPoint(
    val seriesKey: String,
    val providerLabel: String,
    val accountLabel: String,
    val quotaLabel: String,
    val remainingPercent: Int,
    val resetAtEpochMs: Long?,
    val sampledAtEpochMs: Long,
)

@Serializable
data class DashboardCacheSnapshot(
    val serverBaseUrl: String,
    val isReachable: Boolean?,
    val isAuthenticated: Boolean?,
    val lastSuccessfulRefreshEpochMs: Long,
    val credentials: List<CredentialCardUiModel>,
    val otherCredentialCount: Int,
    val quotaHistory: List<QuotaHistoryPoint> = emptyList(),
)

interface DashboardCache {
    fun load(): DashboardCacheSnapshot?
    fun save(snapshot: DashboardCacheSnapshot)
}

class SharedPreferencesDashboardCache(context: Context) : DashboardCache {
    private val prefs = context.applicationContext.getSharedPreferences("dashboard_cache", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    override fun load(): DashboardCacheSnapshot? = prefs.getString(KEY_SNAPSHOT, null)?.let { encoded ->
        runCatching { json.decodeFromString<DashboardCacheSnapshot>(encoded) }.getOrNull()
    }
    override fun save(snapshot: DashboardCacheSnapshot) {
        prefs.edit().putString(KEY_SNAPSHOT, json.encodeToString(snapshot)).apply()
    }
    companion object { private const val KEY_SNAPSHOT = "latest_successful_snapshot" }
}

object InMemoryDashboardCache : DashboardCache {
    private var snapshot: DashboardCacheSnapshot? = null
    override fun load() = snapshot
    override fun save(snapshot: DashboardCacheSnapshot) { this.snapshot = snapshot }
}

object EmptyDashboardCache : DashboardCache {
    override fun load(): DashboardCacheSnapshot? = null
    override fun save(snapshot: DashboardCacheSnapshot) = Unit
}

/** Seeds one trend point from the last cached quota snapshot saved by older app versions. */
internal fun DashboardCacheSnapshot.withSeededQuotaHistory(): DashboardCacheSnapshot {
    if (quotaHistory.isNotEmpty()) return this
    val seeded = credentials.flatMap { credential ->
        val account = credential.accountIdentityLabel
        val identity = credential.credentialName ?: credential.authIndex ?: account
        val codex = credential.codexQuota?.windows.orEmpty().map { window ->
            QuotaHistoryPoint(
                seriesKey = "${credential.providerLabel}:$identity:${window.label}",
                providerLabel = credential.providerLabel,
                accountLabel = account,
                quotaLabel = window.label,
                remainingPercent = window.remainingPercent,
                resetAtEpochMs = window.resetsAtEpochSeconds?.times(1000),
                sampledAtEpochMs = lastSuccessfulRefreshEpochMs,
            )
        }
        val antigravity = credential.antigravityQuota?.groups.orEmpty().mapNotNull { group ->
            group.remainingPercent?.let { remaining ->
                QuotaHistoryPoint(
                    seriesKey = "${credential.providerLabel}:$identity:${group.label}:${group.window}",
                    providerLabel = credential.providerLabel,
                    accountLabel = account,
                    quotaLabel = group.label,
                    remainingPercent = remaining,
                    resetAtEpochMs = group.resetTime?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() },
                    sampledAtEpochMs = lastSuccessfulRefreshEpochMs,
                )
            }
        }
        codex + antigravity
    }
    return copy(quotaHistory = seeded)
}

internal fun DashboardUiState.toCacheSnapshot(serverBaseUrl: String) = DashboardCacheSnapshot(
    serverBaseUrl = serverBaseUrl,
    isReachable = isReachable,
    isAuthenticated = isAuthenticated,
    lastSuccessfulRefreshEpochMs = requireNotNull(lastSuccessfulRefreshEpochMs),
    credentials = credentials,
    otherCredentialCount = otherCredentialCount,
    quotaHistory = quotaHistory,
)
