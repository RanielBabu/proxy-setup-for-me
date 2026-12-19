package com.cliproxy.monitor.overview

import kotlinx.serialization.Serializable

/**
 * Supported provider classifications for CLIProxyAPI credential records.
 */
@Serializable
sealed interface CredentialProvider {
    @Serializable
    data object CODEX : CredentialProvider
    @Serializable
    data object ANTIGRAVITY : CredentialProvider
    @Serializable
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
@Serializable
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
@Serializable
data class CredentialOverview(
    val provider: CredentialProvider,
    val rawProvider: String? = null,
    val name: String? = null,
    val authIndex: String? = null,
    val accountIdentity: String? = null,
    val status: String? = null,
    val availability: CredentialAvailability = CredentialAvailability.UNKNOWN,
    val isDisabled: Boolean? = null,
    val projectId: String? = null,
    val chatgptAccountId: String? = null,
    val planType: String? = null,
    val codexQuota: CodexQuota? = null,
    val antigravityQuota: AntigravityQuota? = null,
)

@Serializable
data class CodexQuota(val windows: List<CodexQuotaWindow>, val unavailableReason: String? = null)
@Serializable
data class CodexQuotaWindow(val label: String, val remainingPercent: Int, val resetsAtEpochSeconds: Long?)

@Serializable
data class AntigravityQuota(val groups: List<AntigravityQuotaGroup>, val unavailableReason: String? = null)
@Serializable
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
