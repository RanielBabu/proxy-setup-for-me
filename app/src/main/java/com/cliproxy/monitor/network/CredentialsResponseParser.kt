package com.cliproxy.monitor.network

import com.cliproxy.monitor.overview.CredentialAvailability
import com.cliproxy.monitor.overview.CredentialOverview
import com.cliproxy.monitor.overview.CredentialProvider
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Outcome of parsing `GET /v8/management/credentials` response JSON.
 */
sealed interface CredentialsParseResult {
    data class Success(val credentials: List<CredentialOverview>) : CredentialsParseResult
    data class Failure(val detail: String) : CredentialsParseResult
}

/**
 * Tolerant JSON parser for `GET /v8/management/credentials` supporting `{"files": [...]}`,
 * `{"credentials": [...]}`, and top-level `[...]` array payloads.
 */
class CredentialsResponseParser(
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun parse(rawBody: String): CredentialsParseResult {
        if (rawBody.isBlank()) {
            return CredentialsParseResult.Failure("Empty credentials response")
        }

        val root = try {
            json.parseToJsonElement(rawBody)
        } catch (e: SerializationException) {
            return CredentialsParseResult.Failure("Malformed credentials JSON: ${e.message ?: "parse error"}")
        } catch (e: IllegalArgumentException) {
            return CredentialsParseResult.Failure("Invalid credentials JSON: ${e.message ?: "parse error"}")
        }

        val itemsArray = when (root) {
            is JsonArray -> root
            is JsonObject -> extractCredentialArray(root)
                ?: return CredentialsParseResult.Failure(
                    "Credentials JSON missing 'files' or 'credentials' array",
                )
            else -> return CredentialsParseResult.Failure(
                "Expected JSON object or array for credentials",
            )
        }

        val parsed = itemsArray.mapNotNull { element ->
            (element as? JsonObject)?.let(::parseCredentialObject)
        }
        return CredentialsParseResult.Success(parsed)
    }

    private fun extractCredentialArray(root: JsonObject): JsonArray? {
        val candidate = when {
            root.containsKey("files") -> root["files"]
            root.containsKey("credentials") -> root["credentials"]
            else -> return null
        }
        return when (candidate) {
            is JsonArray -> candidate
            is JsonNull -> JsonArray(emptyList())
            else -> null
        }
    }

    private fun parseCredentialObject(obj: JsonObject): CredentialOverview {
        val rawProvider = obj.firstNonBlankScalar("provider", "type")
        val provider = CredentialProvider.fromRawProvider(rawProvider)
        val name = obj.firstNonBlankScalar("name", "id")
        val authIndex = obj.firstNonBlankScalar("auth_index", "authIndex")
        val accountIdentity = obj.firstNonBlankScalar("email", "account", "label", "name", "id")
        val status = obj.firstNonBlankScalar("status")
        val disabled = obj.booleanOrNull("disabled")
        val unavailable = obj.booleanOrNull("unavailable")
        val availability = CredentialAvailability.resolve(
            disabled = disabled,
            unavailable = unavailable,
            status = status,
        )

        val attributes = obj["attributes"] as? JsonObject
        val metadata = obj["metadata"] as? JsonObject
        val idToken = obj["id_token"] as? JsonObject

        val projectId = obj.firstNonBlankScalar("project_id")
            ?: attributes?.firstNonBlankScalar("project_id")
            ?: metadata?.firstNonBlankScalar("project_id")

        val chatgptAccountId = idToken?.firstNonBlankScalar("chatgpt_account_id")
            ?: obj.firstNonBlankScalar("chatgpt_account_id")
            ?: attributes?.firstNonBlankScalar("chatgpt_account_id")

        val planType = obj.firstNonBlankScalar("plan_type")
            ?: idToken?.firstNonBlankScalar("plan_type")
            ?: attributes?.firstNonBlankScalar("plan_type")
            ?: metadata?.firstNonBlankScalar("plan_type")

        return CredentialOverview(
            provider = provider,
            rawProvider = rawProvider,
            name = name,
            authIndex = authIndex,
            accountIdentity = accountIdentity,
            status = status,
            availability = availability,
            isDisabled = disabled,
            projectId = projectId,
            chatgptAccountId = chatgptAccountId,
            planType = planType,
        )
    }

    private fun JsonObject.firstNonBlankScalar(vararg keys: String): String? {
        for (key in keys) {
            val primitive = this[key] as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            val value = primitive.content.trim()
            if (value.isNotEmpty()) {
                return value
            }
        }
        return null
    }

    private fun JsonObject.booleanOrNull(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.booleanOrNull
    }
}
