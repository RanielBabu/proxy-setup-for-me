package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ServerConnectionConfig
import com.cliproxy.monitor.overview.CredentialAvailability
import com.cliproxy.monitor.overview.CredentialProvider
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpCliProxyApiClientOverviewTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchOverview returns snapshot with parsed credentials on 200 healthz and 200 credentials`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "files": [
                    {
                      "provider": "codex",
                      "auth_index": "idx-1",
                      "email": "dev@example.com",
                      "status": "active",
                      "disabled": false,
                      "unavailable": false
                    },
                    {
                      "provider": "antigravity",
                      "auth_index": "idx-2",
                      "email": "ag@example.com",
                      "unavailable": true
                    },
                    {
                      "provider": "gemini",
                      "email": "other@example.com"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val client = OkHttpCliProxyApiClient(clock = { 1_700_000_000_000L })
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.fetchOverview(config, "mgmt-secret")

        assertTrue(result is OverviewFetchResult.Success)
        val snapshot = (result as OverviewFetchResult.Success).snapshot
        assertTrue(snapshot.reachable)
        assertTrue(snapshot.authenticated)
        assertEquals(1_700_000_000_000L, snapshot.fetchedAtEpochMs)
        assertEquals(3, snapshot.credentials.size)
        assertEquals(1, snapshot.otherCredentialCount)
        assertEquals(CredentialProvider.CODEX, snapshot.credentials[0].provider)
        assertEquals(CredentialAvailability.AVAILABLE, snapshot.credentials[0].availability)
        assertEquals(CredentialProvider.ANTIGRAVITY, snapshot.credentials[1].provider)
        assertEquals(CredentialAvailability.UNAVAILABLE, snapshot.credentials[1].availability)

        val healthReq = server.takeRequest()
        assertEquals("/healthz", healthReq.path)
        val credReq = server.takeRequest()
        assertEquals("/v8/management/credentials", credReq.path)
        assertEquals("Bearer mgmt-secret", credReq.getHeader("Authorization"))
    }

    @Test
    fun `overview without quota credentials does not consume usage queue or invoke inference`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[{"provider":"gemini","auth_index":"other"}]}"""))

        val result = OkHttpCliProxyApiClient().fetchOverview(
            ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port),
            "mgmt-secret",
        )

        assertTrue(result is OverviewFetchResult.Success)
        assertEquals(2, server.requestCount)
        assertEquals("GET", server.takeRequest().method)
        val credentialsRequest = server.takeRequest()
        assertEquals("GET", credentialsRequest.method)
        assertEquals("/v8/management/credentials", credentialsRequest.path)
        assertEquals("Bearer mgmt-secret", credentialsRequest.getHeader("Authorization"))
    }

    @Test
    fun `credential status change uses only the credential status patch route`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))

        val result = OkHttpCliProxyApiClient().setCredentialDisabled(
            config = ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port),
            managementKey = "mgmt-secret",
            credentialName = "codex-account.json",
            disabled = true,
        )

        assertEquals(CredentialStatusUpdateResult.Success, result)
        assertEquals(1, server.requestCount)
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/v8/management/credentials/status", request.path)
        assertEquals("Bearer mgmt-secret", request.getHeader("Authorization"))
        assertEquals(
            """{"name":"codex-account.json","disabled":true}""",
            request.body.readUtf8(),
        )
    }

    @Test
    fun `fetchOverview returns InvalidCredentials with serverReachable true on 401`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.fetchOverview(config, "bad-key")

        assertTrue(result is OverviewFetchResult.InvalidCredentials)
        val invalid = result as OverviewFetchResult.InvalidCredentials
        assertTrue(invalid.serverReachable)
        assertEquals(401, invalid.statusCode)
    }

    @Test
    fun `fetchOverview returns ManagementUnavailable with serverReachable true on 404`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.fetchOverview(config, "mgmt-secret")

        assertTrue(result is OverviewFetchResult.ManagementUnavailable)
        val unavailable = result as OverviewFetchResult.ManagementUnavailable
        assertTrue(unavailable.serverReachable)
        assertEquals(404, unavailable.statusCode)
    }

    @Test
    fun `fetchOverview returns InvalidResponse when credentials payload is malformed`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("not-json"))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.fetchOverview(config, "mgmt-secret")

        assertTrue(result is OverviewFetchResult.InvalidResponse)
        assertTrue((result as OverviewFetchResult.InvalidResponse).serverReachable)
    }

    @Test
    fun `fetchOverview returns Unreachable on closed port`() = runTest {
        val closedPort = ServerSocket(0).use { it.localPort }
        val fastClient = OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(1, TimeUnit.SECONDS)
            .build()
        val client = OkHttpCliProxyApiClient(httpClient = fastClient)
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = "127.0.0.1",
            port = closedPort,
        )

        val result = client.fetchOverview(config, "mgmt-secret")

        assertTrue(result is OverviewFetchResult.Unreachable)
        assertEquals(
            UnreachableReason.CONNECTION_REFUSED,
            (result as OverviewFetchResult.Unreachable).reason,
        )
    }
}
