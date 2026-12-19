package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ServerConnectionConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexQuotaTest {
    @Test fun `fetchOverview probes each codex auth and parses windows`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"codex","auth_index":"a1","email":"me@example.com","id_token":{"chatgpt_account_id":"acct"}}]}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"rate_limit\":{\"primary_window\":{\"used_percent\":25,\"reset_at\":1700000100},\"secondary_window\":{\"used_percent\":50,\"reset_at\":1700100000}}}"}"""))
            val result = OkHttpCliProxyApiClient().fetchOverview(ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key") as OverviewFetchResult.Success
            val quota = result.snapshot.credentials.single().codexQuota!!
            assertEquals(2, quota.windows.size)
            assertEquals(75, quota.windows[0].remainingPercent)
            assertEquals(1700000100L, quota.windows[0].resetsAtEpochSeconds)
            val request = server.takeRequest(); server.takeRequest(); val probe = server.takeRequest()
            assertEquals("/v8/management/requests/api-call", probe.path)
            val body = probe.body.readUtf8()
            assertTrue(body.contains("\"auth_index\":\"a1\""))
            assertTrue(body.contains("https://chatgpt.com/backend-api/wham/usage"))
            assertEquals("Bearer key", probe.getHeader("Authorization"))
        }
    }

    @Test fun `non-200 upstream status becomes unavailable quota`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"codex","auth_index":"a1"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":401,"body":"unauthorized"}"""))
            val result = OkHttpCliProxyApiClient().fetchOverview(ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key") as OverviewFetchResult.Success
            assertTrue(result.snapshot.credentials.single().codexQuota!!.windows.isEmpty())
            assertTrue(result.snapshot.credentials.single().codexQuota!!.unavailableReason!!.contains("unavailable"))
        }
    }
}
