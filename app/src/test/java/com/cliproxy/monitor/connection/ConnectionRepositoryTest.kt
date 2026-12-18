package com.cliproxy.monitor.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionRepositoryTest {

    @Test
    fun `load returns default config and null key when nothing stored`() {
        val repository = ConnectionRepository(
            settingsStore = FakeConnectionSettingsStore(),
            secretStore = FakeSecretStore(),
        )

        val stored = repository.load()

        assertEquals(ConnectionScheme.HTTP, stored.config.scheme)
        assertEquals("", stored.config.host)
        assertEquals(ServerConnectionConfig.DEFAULT_PORT, stored.config.port)
        assertNull(stored.managementKey)
        assertFalse(stored.isConfigured)
    }

    @Test
    fun `save persists config and trims non-blank management key`() {
        val settingsStore = FakeConnectionSettingsStore()
        val secretStore = FakeSecretStore()
        val repository = ConnectionRepository(settingsStore, secretStore)

        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTPS,
            host = "100.98.138.66",
            port = 8443,
        )
        repository.save(config, "  secret-mgmt-key  ")

        val stored = repository.load()
        assertEquals(config, stored.config)
        assertEquals("secret-mgmt-key", stored.managementKey)
        assertTrue(stored.isConfigured)
    }

    @Test
    fun `save with blank management key clears stored secret`() {
        val settingsStore = FakeConnectionSettingsStore()
        val secretStore = FakeSecretStore(initialKey = "existing-key")
        val repository = ConnectionRepository(settingsStore, secretStore)

        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = "100.98.138.66",
            port = 8317,
        )
        repository.save(config, "   ")

        val stored = repository.load()
        assertEquals(config, stored.config)
        assertNull(stored.managementKey)
        assertFalse(stored.isConfigured)
    }

    @Test
    fun `save with null management key preserves existing secret`() {
        val settingsStore = FakeConnectionSettingsStore()
        val secretStore = FakeSecretStore(initialKey = "existing-key")
        val repository = ConnectionRepository(settingsStore, secretStore)

        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = "100.98.138.66",
            port = 8318,
        )
        repository.save(config, managementKey = null)

        val stored = repository.load()
        assertEquals(config, stored.config)
        assertEquals("existing-key", stored.managementKey)
        assertTrue(stored.isConfigured)
    }
}

private class FakeConnectionSettingsStore(
    private var config: ServerConnectionConfig = ServerConnectionConfig(),
) : ConnectionSettingsStore {
    override fun load(): ServerConnectionConfig = config
    override fun save(config: ServerConnectionConfig) {
        this.config = config
    }
}

private class FakeSecretStore(
    initialKey: String? = null,
) : SecretStore {
    private var key: String? = initialKey

    override fun getManagementKey(): String? = key

    override fun saveManagementKey(key: String) {
        this.key = key
    }

    override fun clearManagementKey() {
        this.key = null
    }
}
