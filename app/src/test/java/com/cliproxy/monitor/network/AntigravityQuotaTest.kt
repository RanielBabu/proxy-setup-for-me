package com.cliproxy.monitor.network

import com.cliproxy.monitor.connection.ConnectionScheme
import com.cliproxy.monitor.connection.ServerConnectionConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityQuotaTest {
    @Test fun `queries Antigravity with selected auth and project and parses Gemini group`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"antigravity","auth_index":"ag-1","project_id":"cloud-project"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Gemini Pro\",\"buckets\":[{\"bucketId\":\"gemini-pro\",\"remainingFraction\":0.75,\"resetTime\":\"2026-12-19T00:00:00Z\",\"window\":\"5 hours\"}]}]}"}"""))

            val result = OkHttpCliProxyApiClient().fetchOverview(
                ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key",
            ) as OverviewFetchResult.Success
            val quota = result.snapshot.credentials.single().antigravityQuota!!
            assertEquals(75, quota.groups.single().remainingPercent)
            assertEquals("2026-12-19T00:00:00Z", quota.groups.single().resetTime)
            assertEquals("5 hours", quota.groups.single().window)
            server.takeRequest(); server.takeRequest()
            val probe = server.takeRequest()
            assertEquals("/v8/management/requests/api-call", probe.path)
            assertEquals("Bearer key", probe.getHeader("Authorization"))
            val body = probe.body.readUtf8()
            assertTrue(body.contains("\"auth_index\":\"ag-1\""))
            assertTrue(body.contains("\\\"project\\\":\\\"cloud-project\\\""))
            assertTrue(body.contains("\"Authorization\":\"Bearer \$TOKEN\$\""))
            assertTrue(body.contains("\"User-Agent\":\"antigravity/hub/2.23.0 darwin/arm64\""))
            assertTrue(body.contains("retrieveUserQuotaSummary"))
        }
    }

    @Test fun `falls back across provider quota hosts until Gemini data is returned`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"antigravity","auth_index":"ag-1","project_id":"p"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":403,"body":"permission denied"}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":404,"body":"not found"}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Gemini\",\"buckets\":[{\"bucketId\":\"gemini-weekly\",\"remainingFraction\":0.42,\"resetTime\":\"2026-12-19T00:00:00Z\"}]}]}"}"""))

            val result = OkHttpCliProxyApiClient().fetchOverview(
                ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key",
            ) as OverviewFetchResult.Success

            assertEquals(42, result.snapshot.credentials.single().antigravityQuota?.groups?.single()?.remainingPercent)
            server.takeRequest(); server.takeRequest()
            val expectedUrls = listOf(
                "https://daily-cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
                "https://daily-cloudcode-pa.sandbox.googleapis.com/v1internal:retrieveUserQuotaSummary",
                "https://cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
            )
            expectedUrls.forEach { url ->
                val requestBody = server.takeRequest().body.readUtf8()
                assertTrue(requestBody.contains(url))
                assertTrue(requestBody.contains("\"Authorization\":\"Bearer \$TOKEN\$\""))
                assertTrue(requestBody.contains("\"User-Agent\":\"antigravity/hub/2.23.0 darwin/arm64\""))
            }
        }
    }

    @Test fun `does not query disabled Antigravity credentials`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"antigravity","auth_index":"ag-1","project_id":"p","disabled":true}]}"""))

            val result = OkHttpCliProxyApiClient().fetchOverview(
                ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key",
            ) as OverviewFetchResult.Success

            assertEquals(2, server.requestCount)
            assertEquals(
                "Credential is disabled in CLIProxyAPI; enable it to query quota.",
                result.snapshot.credentials.single().antigravityQuota?.unavailableReason,
            )
        }
    }

    @Test fun `missing project and partial response remain unavailable`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"antigravity","auth_index":"ag-1"}]}"""))
            val result = OkHttpCliProxyApiClient().fetchOverview(
                ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key",
            ) as OverviewFetchResult.Success
            assertEquals("Project ID unavailable", result.snapshot.credentials.single().antigravityQuota?.unavailableReason)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `successful response without Gemini groups is partial and unavailable`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("""{"files":[{"provider":"antigravity","auth_index":"ag-1","project_id":"p"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Claude\",\"buckets\":[{\"bucketId\":\"claude-sonnet\",\"remainingFraction\":0.4}]}]}"}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Claude\",\"buckets\":[{\"bucketId\":\"claude-sonnet\",\"remainingFraction\":0.4}]}]}"}"""))
            server.enqueue(MockResponse().setBody("""{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Claude\",\"buckets\":[{\"bucketId\":\"claude-sonnet\",\"remainingFraction\":0.4}]}]}"}"""))
            val result = OkHttpCliProxyApiClient().fetchOverview(
                ServerConnectionConfig(ConnectionScheme.HTTP, server.hostName, server.port), "key",
            ) as OverviewFetchResult.Success
            val quota = result.snapshot.credentials.single().antigravityQuota!!
            assertTrue(quota.groups.isEmpty())
            assertTrue(quota.unavailableReason!!.contains("partial"))
        }
    }
}
