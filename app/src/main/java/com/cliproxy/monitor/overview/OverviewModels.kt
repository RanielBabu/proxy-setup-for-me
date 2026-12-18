package com.cliproxy.monitor.overview

/**
 * Supported provider classifications for CLIProxyAPI credential records.
 */
sealed interface CredentialProvider {
    data object CODEX : CredentialProvider
    data object ANTIGRAVITY : CredentialProvider
    data class OTHER(val rawName: String?) : CredentialProvider

    companion object {
        fun fromRawProvider(rawName: String?): CredentialProvider {
            val normalized = rawName?.trim()?.takeIf { it.isNotEmpty() }
            return when (normalized?.lowercase()) {
                "codex", "openai-codex" -> CODEX
                "antigravity" -> ANTIGRAVITY
                else -> OTHER(normalized)
            }
        }
    }
}

/**
 * Explicit runtime availability parsed from a credential record without guessing.
 */
enum class CredentialAvailability {
    AVAILABLE,
    UNAVAILABLE,
    DISABLED,
    UNKNOWN;

    companion object {
        fun resolve(
            disabled: Boolean?,
            unavailable: Boolean?,
            status: String?,
        ): CredentialAvailability {
            if (disabled == true) return DISABLED
            if (unavailable == true) return UNAVAILABLE

            val normalizedStatus = status?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            return when (normalizedStatus) {
                "disabled" -> DISABLED
                "unavailable" -> UNAVAILABLE
                "available", "active", "ok", "ready", "enabled", "healthy", "valid" -> AVAILABLE
                null -> if (disabled == false && unavailable == false) AVAILABLE else UNKNOWN
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Read-only overview of a single upstream credential managed by CLIProxyAPI.
 */
data class CredentialOverview(
    val provider: CredentialProvider,
    val rawProvider: String? = null,
    val authIndex: String? = null,
    val accountIdentity: String? = null,
    val status: String? = null,
    val availability: CredentialAvailability = CredentialAvailability.UNKNOWN,
    val projectId: String? = null,
    val chatgptAccountId: String? = null,
    val planType: String? = null,
    val codexQuota: CodexQuota? = null,
    val antigravityQuota: AntigravityQuota? = null,
)

data class CodexQuota(val windows: List<CodexQuotaWindow>, val unavailableReason: String? = null)
data class CodexQuotaWindow(val label: String, val remainingPercent: Int, val resetsAtEpochSeconds: Long?)

data class AntigravityQuota(val groups: List<AntigravityQuotaGroup>, val unavailableReason: String? = null)
data class AntigravityQuotaGroup(
    val label: String,
    val remainingPercent: Int?,
    val resetTime: String?,
    val window: String?,
)

/**
 * Point-in-time server liveness, authentication, and credential overview snapshot.
 */
data class ServerHealthSnapshot(
    val reachable: Boolean,
    val authenticated: Boolean,
    val credentials: List<CredentialOverview>,
    val otherCredentialCount: Int,
    val fetchedAtEpochMs: Long,
)
