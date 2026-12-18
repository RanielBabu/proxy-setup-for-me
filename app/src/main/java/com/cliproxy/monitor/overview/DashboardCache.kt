package com.cliproxy.monitor.overview

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class DashboardCacheSnapshot(
    val serverBaseUrl: String,
    val isReachable: Boolean?,
    val isAuthenticated: Boolean?,
    val lastSuccessfulRefreshEpochMs: Long,
    val credentials: List<CredentialCardUiModel>,
    val otherCredentialCount: Int,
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

internal fun DashboardUiState.toCacheSnapshot(serverBaseUrl: String) = DashboardCacheSnapshot(
    serverBaseUrl = serverBaseUrl,
    isReachable = isReachable,
    isAuthenticated = isAuthenticated,
    lastSuccessfulRefreshEpochMs = requireNotNull(lastSuccessfulRefreshEpochMs),
    credentials = credentials,
    otherCredentialCount = otherCredentialCount,
)
