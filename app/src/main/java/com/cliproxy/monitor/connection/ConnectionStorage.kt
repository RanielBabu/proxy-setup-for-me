package com.cliproxy.monitor.connection

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persistence contract for non-secret CLIProxyAPI server connection settings.
 */
interface ConnectionSettingsStore {
    fun load(): ServerConnectionConfig
    fun save(config: ServerConnectionConfig)
}

/**
 * Persistence contract for the CLIProxyAPI management key secret.
 */
interface SecretStore {
    fun getManagementKey(): String?
    fun saveManagementKey(key: String)
    fun clearManagementKey()
}

/**
 * Combined server connection settings and optional management key loaded from storage.
 */
data class StoredConnection(
    val config: ServerConnectionConfig,
    val managementKey: String?,
) {
    val isConfigured: Boolean
        get() = config.host.isNotBlank() && !managementKey.isNullOrBlank()
}

/**
 * Coordinates persistence of server connection settings and the encrypted management key.
 */
class ConnectionRepository(
    private val settingsStore: ConnectionSettingsStore,
    private val secretStore: SecretStore,
) {
    fun load(): StoredConnection = StoredConnection(
        config = settingsStore.load(),
        managementKey = secretStore.getManagementKey(),
    )

    fun save(config: ServerConnectionConfig, managementKey: String?) {
        settingsStore.save(config)
        if (managementKey != null) {
            val trimmed = managementKey.trim()
            if (trimmed.isNotEmpty()) {
                secretStore.saveManagementKey(trimmed)
            } else {
                secretStore.clearManagementKey()
            }
        }
    }

    fun clearManagementKey() {
        secretStore.clearManagementKey()
    }
}

/**
 * [ConnectionSettingsStore] backed by private Android [SharedPreferences].
 */
class SharedPreferencesConnectionSettingsStore(
    private val prefs: SharedPreferences,
) : ConnectionSettingsStore {

    constructor(
        context: Context,
        prefsName: String = DEFAULT_PREFS_NAME,
    ) : this(context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE))

    override fun load(): ServerConnectionConfig {
        val scheme = ConnectionScheme.fromSchemeName(prefs.getString(KEY_SCHEME, null))
            ?: ConnectionScheme.HTTP
        val host = prefs.getString(KEY_HOST, null).orEmpty()
        val rawPort = prefs.getInt(KEY_PORT, ServerConnectionConfig.DEFAULT_PORT)
        val port = if (rawPort in ServerConnectionConfig.MIN_PORT..ServerConnectionConfig.MAX_PORT) {
            rawPort
        } else {
            ServerConnectionConfig.DEFAULT_PORT
        }
        return ServerConnectionConfig(
            scheme = scheme,
            host = host,
            port = port,
        )
    }

    override fun save(config: ServerConnectionConfig) {
        prefs.edit()
            .putString(KEY_SCHEME, config.scheme.schemeName)
            .putString(KEY_HOST, config.host)
            .putInt(KEY_PORT, config.port)
            .apply()
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "cliproxy_connection_settings"
        private const val KEY_SCHEME = "scheme"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
    }
}

/**
 * [SecretStore] that encrypts the management key with an AES-256-GCM key stored in
 * `AndroidKeyStore` (without biometric authentication lock) and persists the IV + ciphertext
 * in `MODE_PRIVATE` [SharedPreferences].
 */
class AndroidKeyStoreSecretStore(
    private val prefs: SharedPreferences,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretStore {

    constructor(
        context: Context,
        prefsName: String = DEFAULT_PREFS_NAME,
        keyAlias: String = DEFAULT_KEY_ALIAS,
    ) : this(
        prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
        keyAlias = keyAlias,
    )

    override fun getManagementKey(): String? {
        val encodedPayload = prefs.getString(KEY_ENCRYPTED_MANAGEMENT_KEY, null) ?: return null
        val parts = encodedPayload.split(PAYLOAD_DELIMITER, limit = 2)
        if (parts.size != 2) {
            clearManagementKey()
            return null
        }

        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val secretKey = findExistingKey() ?: run {
                clearManagementKey()
                return null
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            clearManagementKey()
            null
        } catch (_: IllegalArgumentException) {
            clearManagementKey()
            null
        }
    }

    override fun saveManagementKey(key: String) {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(key.toByteArray(Charsets.UTF_8))

        val payload = buildString {
            append(Base64.encodeToString(iv, Base64.NO_WRAP))
            append(PAYLOAD_DELIMITER)
            append(Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }

        prefs.edit()
            .putString(KEY_ENCRYPTED_MANAGEMENT_KEY, payload)
            .apply()
    }

    override fun clearManagementKey() {
        prefs.edit()
            .remove(KEY_ENCRYPTED_MANAGEMENT_KEY)
            .apply()
    }

    private fun findExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        findExistingKey()?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setUserAuthenticationRequired(false)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "cliproxy_secure_secrets"
        const val DEFAULT_KEY_ALIAS = "cliproxy_management_key_aes_gcm"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_SIZE_BITS = 256
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val PAYLOAD_DELIMITER = ":"
        private const val KEY_ENCRYPTED_MANAGEMENT_KEY = "encrypted_management_key"
    }
}
