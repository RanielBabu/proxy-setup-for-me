package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ServerConnectionConfig
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpCliProxyApiClientTest {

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
    fun `testConnection verifies healthz and authenticated management credentials on 200`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"credentials":[]}"""))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.testConnection(config, "my-mgmt-key")

        assertEquals(ConnectionTestResult.Connected, result)
        assertEquals(2, server.requestCount)

        val healthRequest = server.takeRequest()
        assertEquals("GET", healthRequest.method)
        assertEquals("/healthz", healthRequest.path)

        val credentialsRequest = server.takeRequest()
        assertEquals("GET", credentialsRequest.method)
        assertEquals("/v8/management/credentials", credentialsRequest.path)
        assertEquals("Bearer my-mgmt-key", credentialsRequest.getHeader("Authorization"))
        assertEquals("application/json", credentialsRequest.getHeader("Accept"))
    }

    @Test
    fun `testConnection returns InvalidCredentials on 401 and 403`() = runTest {
        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        val unauthorizedResult = client.testConnection(config, "wrong-key")
        assertTrue(unauthorizedResult is ConnectionTestResult.InvalidCredentials)
        assertEquals(401, (unauthorizedResult as ConnectionTestResult.InvalidCredentials).statusCode)

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
        val forbiddenResult = client.testConnection(config, "wrong-key")
        assertTrue(forbiddenResult is ConnectionTestResult.InvalidCredentials)
        assertEquals(403, (forbiddenResult as ConnectionTestResult.InvalidCredentials).statusCode)
    }

    @Test
    fun `testConnection returns ManagementUnavailable on 404`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.testConnection(config, "my-mgmt-key")

        assertTrue(result is ConnectionTestResult.ManagementUnavailable)
        assertEquals(404, (result as ConnectionTestResult.ManagementUnavailable).statusCode)
    }

    @Test
    fun `testConnection returns UnexpectedError when healthz or credentials returns 500`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))

        val client = OkHttpCliProxyApiClient()
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.testConnection(config, "my-mgmt-key")

        assertTrue(result is ConnectionTestResult.UnexpectedError)
    }

    @Test
    fun `testConnection returns Unreachable on closed port`() = runTest {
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

        val result = client.testConnection(config, "my-mgmt-key")

        assertTrue(result is ConnectionTestResult.Unreachable)
        assertEquals(
            UnreachableReason.CONNECTION_REFUSED,
            (result as ConnectionTestResult.Unreachable).reason,
        )
    }

    @Test
    fun `testConnection returns Unreachable timeout when server does not respond`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val fastClient = OkHttpClient.Builder()
            .connectTimeout(300, TimeUnit.MILLISECONDS)
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .callTimeout(500, TimeUnit.MILLISECONDS)
            .build()
        val client = OkHttpCliProxyApiClient(httpClient = fastClient)
        val config = ServerConnectionConfig(
            scheme = ConnectionScheme.HTTP,
            host = server.hostName,
            port = server.port,
        )

        val result = client.testConnection(config, "my-mgmt-key")

        assertTrue(result is ConnectionTestResult.Unreachable)
        assertEquals(
            UnreachableReason.TIMEOUT,
            (result as ConnectionTestResult.Unreachable).reason,
        )
    }
}
