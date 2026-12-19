package com.cliproxy.monitor.connection

import com.cliproxy.monitor.network.CliProxyConnectionClient
import com.cliproxy.monitor.network.ConnectionTestResult
import com.cliproxy.monitor.network.UnreachableReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionControllerTest {

    @Test
    fun `initial state loads saved connection settings and secret`() = runTest {
        val settingsStore = InMemorySettingsStore(
            ServerConnectionConfig(
                scheme = ConnectionScheme.HTTPS,
                host = "100.98.138.66",
                port = 8443,
            ),
        )
        val secretStore = InMemorySecretStore("saved-key")
        val repository = ConnectionRepository(settingsStore, secretStore)
        val controller = ConnectionController(
            repository = repository,
            apiClient = FakeCliProxyConnectionClient(),
            scope = this,
        )

        val state = controller.state.value
        assertEquals(ConnectionScheme.HTTPS, state.scheme)
        assertEquals("100.98.138.66", state.hostInput)
        assertEquals("8443", state.portInput)
        assertEquals("saved-key", state.managementKeyInput)
        assertFalse(state.isManagementKeyVisible)
        assertTrue(state.hasSavedConfig)
        assertEquals("https://100.98.138.66:8443", state.savedBaseUrl)
    }

    @Test
    fun `saveAndTestConnection reports validation errors without saving or calling client`() = runTest {
        val settingsStore = InMemorySettingsStore()
        val secretStore = InMemorySecretStore()
        val apiClient = FakeCliProxyConnectionClient()
        val controller = ConnectionController(
            repository = ConnectionRepository(settingsStore, secretStore),
            apiClient = apiClient,
            scope = this,
        )

        controller.onHostChanged("")
        controller.onPortChanged("99999")
        controller.onManagementKeyChanged("")
        controller.saveAndTestConnection()
        advanceUntilIdle()

        val state = controller.state.value
        assertTrue(state.hostError != null)
        assertTrue(state.portError != null)
        assertTrue(state.managementKeyError != null)
        assertEquals(0, apiClient.callCount)
        assertFalse(state.hasSavedConfig)
        assertNull(secretStore.getManagementKey())
    }

    @Test
    fun `saveAndTestConnection normalizes pasted url saves config and shows connected status`() = runTest {
        val settingsStore = InMemorySettingsStore()
        val secretStore = InMemorySecretStore()
        val apiClient = FakeCliProxyConnectionClient(
            nextResult = ConnectionTestResult.Connected,
        )
        val controller = ConnectionController(
            repository = ConnectionRepository(settingsStore, secretStore),
            apiClient = apiClient,
            scope = this,
        )

        controller.onHostChanged("http://100.98.138.66:8317/")
        controller.onManagementKeyChanged("  mgmt-token-123  ")
        controller.saveAndTestConnection()
        advanceUntilIdle()

        val state = controller.state.value
        assertFalse(state.isTesting)
        assertNull(state.hostError)
        assertNull(state.portError)
        assertNull(state.managementKeyError)
        assertEquals("100.98.138.66", state.hostInput)
        assertEquals("8317", state.portInput)
        assertEquals("mgmt-token-123", state.managementKeyInput)
        assertTrue(state.hasSavedConfig)
        assertEquals("http://100.98.138.66:8317", state.savedBaseUrl)
        assertEquals(1, apiClient.callCount)
        assertEquals("http://100.98.138.66:8317", apiClient.lastConfig?.baseUrl())
        assertEquals("mgmt-token-123", apiClient.lastKey)
        assertEquals(ConnectionStatusSeverity.SUCCESS, state.statusMessage?.severity)
    }

    @Test
    fun `saveAndTestConnection reports invalid credentials clearly`() = runTest {
        val apiClient = FakeCliProxyConnectionClient(
            nextResult = ConnectionTestResult.InvalidCredentials(
                statusCode = 401,
                detail = "Unauthorized",
            ),
        )
        val controller = ConnectionController(
            repository = ConnectionRepository(InMemorySettingsStore(), InMemorySecretStore()),
            apiClient = apiClient,
            scope = this,
        )

        controller.onHostChanged("100.98.138.66")
        controller.onPortChanged("8317")
        controller.onManagementKeyChanged("bad-key")
        controller.saveAndTestConnection()
        advanceUntilIdle()

        val banner = controller.state.value.statusMessage
        assertEquals(ConnectionStatusSeverity.ERROR, banner?.severity)
        assertTrue(banner?.title?.contains("401") == true || banner?.detail?.contains("key", ignoreCase = true) == true)
    }

    @Test
    fun `saveAndTestConnection reports unreachable server with tailscale guidance`() = runTest {
        val apiClient = FakeCliProxyConnectionClient(
            nextResult = ConnectionTestResult.Unreachable(
                reason = UnreachableReason.TIMEOUT,
                detail = "connect timed out",
            ),
        )
        val controller = ConnectionController(
            repository = ConnectionRepository(InMemorySettingsStore(), InMemorySecretStore()),
            apiClient = apiClient,
            scope = this,
        )

        controller.onHostChanged("100.98.138.66")
        controller.onPortChanged("8317")
        controller.onManagementKeyChanged("valid-key")
        controller.saveAndTestConnection()
        advanceUntilIdle()

        val banner = controller.state.value.statusMessage
        assertEquals(ConnectionStatusSeverity.ERROR, banner?.severity)
        assertTrue(banner?.detail?.contains("Tailscale", ignoreCase = true) == true)
    }

    @Test
    fun `saveAndTestConnection reports management api unavailable on 404`() = runTest {
        val apiClient = FakeCliProxyConnectionClient(
            nextResult = ConnectionTestResult.ManagementUnavailable(
                statusCode = 404,
                detail = "Not Found",
            ),
        )
        val controller = ConnectionController(
            repository = ConnectionRepository(InMemorySettingsStore(), InMemorySecretStore()),
            apiClient = apiClient,
            scope = this,
        )

        controller.onHostChanged("100.98.138.66")
        controller.onPortChanged("8317")
        controller.onManagementKeyChanged("valid-key")
        controller.saveAndTestConnection()
        advanceUntilIdle()

        val banner = controller.state.value.statusMessage
        assertEquals(ConnectionStatusSeverity.ERROR, banner?.severity)
        assertTrue(banner?.detail?.contains("route is unavailable", ignoreCase = true) == true)
        assertTrue(banner?.detail?.contains("remote management", ignoreCase = true) == true)
    }

    @Test
    fun `saveSettings persists without testing and toggleVisibility flips key visibility`() = runTest {
        val apiClient = FakeCliProxyConnectionClient()
        val settingsStore = InMemorySettingsStore()
        val secretStore = InMemorySecretStore()
        val controller = ConnectionController(
            repository = ConnectionRepository(settingsStore, secretStore),
            apiClient = apiClient,
            scope = this,
        )

        controller.toggleManagementKeyVisibility()
        assertTrue(controller.state.value.isManagementKeyVisible)

        controller.onSchemeSelected(ConnectionScheme.HTTPS)
        controller.onHostChanged("proxy.ts.net")
        controller.onPortChanged("8443")
        controller.onManagementKeyChanged("saved-secret")
        controller.saveSettings()

        assertEquals(0, apiClient.callCount)
        assertEquals("https://proxy.ts.net:8443", settingsStore.load().baseUrl())
        assertEquals("saved-secret", secretStore.getManagementKey())
        assertEquals(ConnectionStatusSeverity.INFO, controller.state.value.statusMessage?.severity)
    }
}

private class InMemorySettingsStore(
    private var config: ServerConnectionConfig = ServerConnectionConfig(),
) : ConnectionSettingsStore {
    override fun load(): ServerConnectionConfig = config
    override fun save(config: ServerConnectionConfig) {
        this.config = config
    }
}

private class InMemorySecretStore(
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

private class FakeCliProxyConnectionClient(
    var nextResult: ConnectionTestResult = ConnectionTestResult.Connected,
) : CliProxyConnectionClient {
    var callCount: Int = 0
    var lastConfig: ServerConnectionConfig? = null
    var lastKey: String? = null

    override suspend fun testConnection(
        config: ServerConnectionConfig,
        managementKey: String,
    ): ConnectionTestResult {
        callCount++
        lastConfig = config
        lastKey = managementKey
        return nextResult
    }
}
