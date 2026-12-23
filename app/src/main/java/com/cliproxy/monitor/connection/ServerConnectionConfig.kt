package com.cliproxy.monitor.connection

import java.net.URI

/**
 * Supported HTTP schemes for connecting to CLIProxyAPI.
 */
enum class ConnectionScheme(
    val schemeName: String,
    val label: String,
) {
    HTTP("http", "HTTP"),
    HTTPS("https", "HTTPS"),
    ;

    companion object {
        fun fromSchemeName(value: String?): ConnectionScheme? =
            entries.firstOrNull { it.schemeName.equals(value, ignoreCase = true) }
    }
}

/**
 * Normalized connection configuration for a CLIProxyAPI server.
 */
data class ServerConnectionConfig(
    val scheme: ConnectionScheme = ConnectionScheme.HTTP,
    val host: String = "",
    val port: Int = DEFAULT_PORT,
) {
    /**
     * Builds the base URL without a trailing slash (e.g. `http://100.98.138.66:8317`).
     */
    fun baseUrl(): String {
        val trimmedHost = host.trim().trimEnd('/')
        val formattedHost = if (trimmedHost.contains(':') && !trimmedHost.startsWith("[")) {
            "[$trimmedHost]"
        } else {
            trimmedHost
        }
        return "${scheme.schemeName}://$formattedHost:$port"
    }

    /** CPA Usage Keeper browser dashboard hosted alongside the proxy. */
    fun keeperBaseUrl(): String {
        val trimmedHost = host.trim().trimEnd('/')
        val formattedHost = if (trimmedHost.contains(':') && !trimmedHost.startsWith("[")) "[$trimmedHost]" else trimmedHost
        return "${scheme.schemeName}://$formattedHost:${KEEPER_PORT}"
    }

    companion object {
        const val DEFAULT_PORT: Int = 8317
        const val KEEPER_PORT: Int = 8787
        const val MIN_PORT: Int = 1
        const val MAX_PORT: Int = 65535

        fun keeperBaseUrlFor(proxyBaseUrl: String): String? = runCatching {
            val uri = URI(proxyBaseUrl)
            val connectionScheme = ConnectionScheme.fromSchemeName(uri.scheme) ?: return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            ServerConnectionConfig(connectionScheme, host, KEEPER_PORT).keeperBaseUrl()
        }.getOrNull()
    }
}

/**
 * Result of validating user-entered connection fields.
 */
sealed interface ConnectionValidationResult {
    data class Valid(val config: ServerConnectionConfig) : ConnectionValidationResult

    data class Invalid(
        val hostError: String? = null,
        val portError: String? = null,
    ) : ConnectionValidationResult
}

/**
 * Validates and normalizes user-entered CLIProxyAPI connection settings.
 */
object ConnectionValidation {

    /**
     * Validates [rawHost] and [rawPort] under [scheme], normalizing whitespace,
     * trailing slashes, and optional pasted URLs.
     */
    fun validate(
        scheme: ConnectionScheme,
        rawHost: String,
        rawPort: String,
    ): ConnectionValidationResult {
        var effectiveScheme = scheme
        var candidateHost = rawHost.trim()
        var candidatePort = rawPort.trim()
        var hostError: String? = null

        if (candidateHost.contains("://")) {
            val parsed = parseFullUrl(candidateHost)
            if (parsed.error != null) {
                hostError = parsed.error
            } else {
                effectiveScheme = parsed.scheme ?: effectiveScheme
                candidateHost = parsed.host.orEmpty()
                if (parsed.port != null) {
                    candidatePort = parsed.port.toString()
                }
            }
        } else {
            candidateHost = candidateHost.trimEnd('/')
            val singleColonIndex = candidateHost.indexOf(':')
            if (singleColonIndex > 0 && singleColonIndex == candidateHost.lastIndexOf(':')) {
                val embeddedPort = candidateHost.substring(singleColonIndex + 1)
                candidateHost = candidateHost.substring(0, singleColonIndex)
                if (embeddedPort.isNotEmpty()) {
                    candidatePort = embeddedPort
                }
            }
        }

        if (hostError == null) {
            hostError = validateNormalizedHost(candidateHost)
        }

        val parsedPort = candidatePort.toIntOrNull()
        val portError = if (
            parsedPort == null ||
            parsedPort !in ServerConnectionConfig.MIN_PORT..ServerConnectionConfig.MAX_PORT
        ) {
            "Enter a valid port (${ServerConnectionConfig.MIN_PORT}-${ServerConnectionConfig.MAX_PORT})"
        } else {
            null
        }

        if (hostError != null || portError != null) {
            return ConnectionValidationResult.Invalid(
                hostError = hostError,
                portError = portError,
            )
        }

        return ConnectionValidationResult.Valid(
            ServerConnectionConfig(
                scheme = effectiveScheme,
                host = candidateHost,
                port = checkNotNull(parsedPort),
            ),
        )
    }

    private fun validateNormalizedHost(host: String): String? = when {
        host.isBlank() -> "Server address is required"
        host.any { it.isWhitespace() } -> "Server address cannot contain spaces"
        host.any { it in INVALID_HOST_CHARS } -> "Enter a hostname or IP address without a path"
        else -> null
    }

    private fun parseFullUrl(rawUrl: String): ParsedUrl {
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return ParsedUrl(error = "Enter a valid server address or URL")
        }

        val parsedScheme = ConnectionScheme.fromSchemeName(uri.scheme)
            ?: return ParsedUrl(error = "Only HTTP and HTTPS schemes are supported")

        val host = uri.host?.takeIf { it.isNotBlank() }
            ?: return ParsedUrl(error = "Enter a valid server address or URL")

        val port = uri.port.takeIf { it != -1 }
        return ParsedUrl(
            scheme = parsedScheme,
            host = host,
            port = port,
        )
    }

    private data class ParsedUrl(
        val scheme: ConnectionScheme? = null,
        val host: String? = null,
        val port: Int? = null,
        val error: String? = null,
    )

    private val INVALID_HOST_CHARS = setOf('/', '?', '#', '@')
}
