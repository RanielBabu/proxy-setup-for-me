package com.cliproxy.monitor.overview

import com.cliproxy.monitor.connection.ConnectionRepository
import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ConnectionSettingsStore
import com.cliproxy.monitor.connection.SecretStore
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.network.CliProxyOverviewClient
import com.cliproxy.monitor.network.OverviewFetchResult
import com.cliproxy.monitor.network.UnreachableReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardControllerTest {

    @Test
    fun `refresh sets Unconfigured state when server or key is missing`() = runTest {
        val repository = ConnectionRepository(
            settingsStore = FakeSettingsStore(ServerConnectionConfig(host = "")),
            secretStore = FakeSecretStore(null),
        )
        val client = FakeOverviewClient()
        val controller = DashboardController(
            repository = repository,
            overviewClient = client,
            clock = { 1_000L },
            scope = this,
        )

        controller.refresh()
        advanceUntilIdle()

        val state = controller.state.value
        assertEquals(DashboardStatus.UNCONFIGURED, state.status)
        assertFalse(state.isConfigured)
        assertEquals(0, client.callCount)
        assertNull(state.lastSuccessfulRefreshEpochMs)
    }

    @Test
    fun `refresh updates reachability, auth, timestamp, and codex plus antigravity cards on success`() = runTest {
        val repository = configuredRepository()
        val snapshot = ServerHealthSnapshot(
            reachable = true,
            authenticated = true,
            credentials = listOf(
                CredentialOverview(
                    provider = CredentialProvider.CODEX,
                    rawProvider = "openai-codex",
                    authIndex = "0",
                    accountIdentity = "codex@example.com",
                    status = "active",
                    availability = CredentialAvailability.AVAILABLE,
                    chatgptAccountId = "acct_1",
                ),
                CredentialOverview(
                    provider = CredentialProvider.ANTIGRAVITY,
                    rawProvider = "antigravity",
                    authIndex = "1",
                    accountIdentity = "ag@example.com",
                    status = "disabled",
                    availability = CredentialAvailability.DISABLED,
                    projectId = "proj-1",
                ),
                CredentialOverview(
                    provider = CredentialProvider.OTHER("gemini"),
                    rawProvider = "gemini",
                    accountIdentity = "ignored@example.com",
                ),
            ),
            otherCredentialCount = 1,
            fetchedAtEpochMs = 5_000L,
        )
        val client = FakeOverviewClient(OverviewFetchResult.Success(snapshot))
        var now = 9_999L
        val controller = DashboardController(
            repository = repository,
            overviewClient = client,
            clock = { now },
            scope = this,
        )

        controller.refresh()
        advanceUntilIdle()

        val state = controller.state.value
        assertEquals(DashboardStatus.READY, state.status)
        assertTrue(state.isConfigured)
        assertTrue(state.isReachable == true)
        assertTrue(state.isAuthenticated == true)
        assertEquals(9_999L, state.lastSuccessfulRefreshEpochMs)
        assertEquals(1, state.otherCredentialCount)
        assertNull(state.errorBanner)
        assertEquals(2, state.credentials.size)

        assertEquals("Antigravity", state.credentials[0].providerLabel)
        assertEquals("disabled", state.credentials[0].statusLabel)
        assertEquals("Disabled", state.credentials[0].availabilityLabel)
        assertEquals("ag@example.com", state.credentials[0].accountIdentityLabel)

        assertEquals("Codex", state.credentials[1].providerLabel)
        assertEquals("active", state.credentials[1].statusLabel)
        assertEquals("Available", state.credentials[1].availabilityLabel)
        assertEquals("codex@example.com", state.credentials[1].accountIdentityLabel)
    }

    @Test
    fun `refresh groups credentials by provider and keeps enabled entries first`() = runTest {
        val snapshot = ServerHealthSnapshot(
            reachable = true,
            authenticated = true,
            credentials = listOf(
                CredentialOverview(
                    provider = CredentialProvider.ANTIGRAVITY,
                    name = "ag-disabled",
                    accountIdentity = "disabled@example.com",
                    status = "disabled",
                    availability = CredentialAvailability.DISABLED,
                    isDisabled = true,
                ),
                CredentialOverview(
                    provider = CredentialProvider.CODEX,
                    name = "codex-disabled",
                    accountIdentity = "codex-disabled@example.com",
                    status = "disabled",
                    availability = CredentialAvailability.DISABLED,
                    isDisabled = true,
                ),
                CredentialOverview(
                    provider = CredentialProvider.ANTIGRAVITY,
                    name = "ag-enabled",
                    accountIdentity = "enabled@example.com",
                    status = "active",
                    availability = CredentialAvailability.AVAILABLE,
                    isDisabled = false,
                ),
                CredentialOverview(
                    provider = CredentialProvider.CODEX,
                    name = "codex-enabled",
                    accountIdentity = "codex-enabled@example.com",
                    status = "active",
                    availability = CredentialAvailability.AVAILABLE,
                    isDisabled = false,
                ),
            ),
            otherCredentialCount = 0,
            fetchedAtEpochMs = 1_000L,
        )
        val controller = DashboardController(
            repository = configuredRepository(),
            overviewClient = FakeOverviewClient(OverviewFetchResult.Success(snapshot)),
            scope = this,
        )

        controller.refresh()
        advanceUntilIdle()

        assertEquals(
            listOf("Antigravity", "Antigravity", "Codex", "Codex"),
            controller.state.value.credentials.map { it.providerLabel },
        )
        assertEquals(
            listOf(false, true, false, true),
            controller.state.value.credentials.map { it.isDisabled },
        )
    }

    @Test
    fun `missing credential fields are displayed as Unavailable rather than guessed`() = runTest {
        val repository = configuredRepository()
        val snapshot = ServerHealthSnapshot(
            reachable = true,
            authenticated = true,
            credentials = listOf(
                CredentialOverview(
                    provider = CredentialProvider.CODEX,
                    rawProvider = "codex",
                    authIndex = null,
                    accountIdentity = null,
                    status = null,
                    availability = CredentialAvailability.UNKNOWN,
                ),
            ),
            otherCredentialCount = 0,
            fetchedAtEpochMs = 1_000L,
        )
        val controller = DashboardController(
            repository = repository,
            overviewClient = FakeOverviewClient(OverviewFetchResult.Success(snapshot)),
            clock = { 2_000L },
            scope = this,
        )

        controller.refresh()
        advanceUntilIdle()

        val card = controller.state.value.credentials.single()
        assertEquals("Codex", card.providerLabel)
        assertEquals("Unavailable", card.statusLabel)
        assertEquals("Unavailable", card.availabilityLabel)
        assertEquals("Unavailable", card.accountIdentityLabel)
    }

    @Test
    fun `refresh distinguishes reachable auth failure from unreachable server`() = runTest {
        val repository = configuredRepository()
        val client = FakeOverviewClient(
            OverviewFetchResult.InvalidCredentials(
                serverReachable = true,
                statusCode = 401,
                detail = "Unauthorized",
            ),
        )
        val controller = DashboardController(
            repository = repository,
            overviewClient = client,
            clock = { 3_000L },
            scope = this,
        )

        controller.refresh()
        advanceUntilIdle()

        val authErrorState = controller.state.value
        assertEquals(DashboardStatus.ERROR, authErrorState.status)
        assertEquals(true, authErrorState.isReachable)
        assertEquals(false, authErrorState.isAuthenticated)
        assertNull(authErrorState.lastSuccessfulRefreshEpochMs)
        assertNotNull(authErrorState.errorBanner)
        assertTrue(authErrorState.errorBanner!!.title.contains("401") || authErrorState.errorBanner!!.detail.contains("key", ignoreCase = true))

        client.nextResult = OverviewFetchResult.Unreachable(
            reason = UnreachableReason.TIMEOUT,
            detail = "timed out",
        )
        controller.refresh()
        advanceUntilIdle()

        val unreachableState = controller.state.value
        assertEquals(DashboardStatus.ERROR, unreachableState.status)
        assertEquals(false, unreachableState.isReachable)
        assertEquals(false, unreachableState.isAuthenticated)
        assertNotNull(unreachableState.errorBanner)
        assertTrue(unreachableState.errorBanner!!.detail.contains("Tailscale", ignoreCase = true))
    }

    @Test
    fun `failed refresh preserves last successful dashboard data and marks it stale`() = runTest {
        val repository = configuredRepository()
        val snapshot = ServerHealthSnapshot(
            reachable = true,
            authenticated = true,
            credentials = listOf(CredentialOverview(
                provider = CredentialProvider.CODEX,
                accountIdentity = "cached@example.com",
                availability = CredentialAvailability.AVAILABLE,
            )),
            otherCredentialCount = 0,
            fetchedAtEpochMs = 10L,
        )
        val client = FakeOverviewClient(OverviewFetchResult.Success(snapshot))
        val cache = InMemoryDashboardCache
        val controller = DashboardController(repository, client, clock = { 20L }, cache = cache, scope = this)
        controller.refresh()
        advanceUntilIdle()
        client.nextResult = OverviewFetchResult.Unreachable(UnreachableReason.NETWORK, "offline")
        controller.refresh()
        advanceUntilIdle()

        assertEquals("cached@example.com", controller.state.value.credentials.single().accountIdentityLabel)
        assertEquals(20L, controller.state.value.lastSuccessfulRefreshEpochMs)
        assertTrue(controller.state.value.isStale)
    }

    @Test
    fun `cached dashboard data from another server is not shown`() = runTest {
        val cache = InMemoryDashboardCache
        cache.save(
            DashboardCacheSnapshot(
                serverBaseUrl = "http://old-server:8317",
                isReachable = true,
                isAuthenticated = true,
                lastSuccessfulRefreshEpochMs = 10L,
                credentials = listOf(
                    CredentialCardUiModel(
                        provider = CredentialProvider.CODEX,
                        providerLabel = "Codex",
                        statusLabel = "ready",
                        availability = CredentialAvailability.AVAILABLE,
                        availabilityLabel = "Available",
                        accountIdentityLabel = "old@example.com",
                    ),
                ),
                otherCredentialCount = 0,
            ),
        )
        val newServer = ConnectionRepository(
            settingsStore = FakeSettingsStore(
                ServerConnectionConfig(
                    scheme = ConnectionScheme.HTTP,
                    host = "100.98.138.77",
                    port = 8317,
                ),
            ),
            secretStore = FakeSecretStore("valid-key"),
        )

        val controller = DashboardController(newServer, FakeOverviewClient(), cache = cache, scope = this)

        assertTrue(controller.state.value.credentials.isEmpty())
        assertFalse(controller.state.value.isStale)
        assertNull(controller.state.value.lastSuccessfulRefreshEpochMs)
    }

    private fun configuredRepository(): ConnectionRepository = ConnectionRepository(
        settingsStore = FakeSettingsStore(
            ServerConnectionConfig(
                scheme = ConnectionScheme.HTTP,
                host = "100.98.138.66",
                port = 8317,
            ),
        ),
        secretStore = FakeSecretStore("valid-key"),
    )
}

private class FakeSettingsStore(
    private var config: ServerConnectionConfig = ServerConnectionConfig(),
) : ConnectionSettingsStore {
    override fun load(): ServerConnectionConfig = config
    override fun save(config: ServerConnectionConfig) {
        this.config = config
    }
}

private class FakeSecretStore(
    private var key: String? = null,
) : SecretStore {
    override fun getManagementKey(): String? = key
    override fun saveManagementKey(key: String) {
        this.key = key
    }
    override fun clearManagementKey() {
        this.key = null
    }
}

private class FakeOverviewClient(
    var nextResult: OverviewFetchResult = OverviewFetchResult.Unreachable(
        reason = UnreachableReason.NETWORK,
        detail = "not stubbed",
    ),
) : CliProxyOverviewClient {
    var callCount: Int = 0

    override suspend fun fetchOverview(
        config: ServerConnectionConfig,
        managementKey: String,
    ): OverviewFetchResult {
        callCount++
        return nextResult
    }
}
