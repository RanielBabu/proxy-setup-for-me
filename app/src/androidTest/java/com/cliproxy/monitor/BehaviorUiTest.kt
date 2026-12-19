package com.cliproxy.monitor

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BehaviorUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var device: UiDevice
    private lateinit var server: MockWebServer
    private val requests = mutableListOf<RecordedRequest>()
    private var authStatus = 200
    private var credentialsStatus = 200
    private var healthStatus = 200
    private var credentials = credentialFixture
    private var allAntigravityHostsPartial = false
    private val antigravityResponses = ArrayDeque<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                return when {
                    request.path == "/healthz" -> MockResponse().setResponseCode(healthStatus).setBody("{\"status\":\"ok\"}")
                    request.path == "/v8/management/credentials" -> MockResponse()
                        .setResponseCode(if (authStatus != 200) authStatus else credentialsStatus)
                        .setBody(if (authStatus == 200 && credentialsStatus == 200) credentials else "{}")
                    request.path == "/v8/management/requests/api-call" -> {
                        val requestBody = request.body.clone().readUtf8()
                        val response = if (requestBody.contains("antigravity-1")) {
                            if (allAntigravityHostsPartial) partialAntigravityQuota
                            else synchronized(antigravityResponses) {
                                if (antigravityResponses.isEmpty()) antigravityQuota else antigravityResponses.removeFirst()
                            }
                        } else codexQuota
                        MockResponse().setResponseCode(200).setBody(response)
                    }
                    request.path == "/v8/management/credentials/status" -> {
                        val body = request.body.clone().readUtf8()
                        if (body.contains("\"name\":\"codex@example.test\"") && body.contains("\"disabled\":true")) {
                            credentials = credentials.replaceFirst("\"disabled\":false", "\"disabled\":true")
                        }
                        MockResponse().setResponseCode(200).setBody("{}")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        device = UiDevice.getInstance(instrumentation)
        instrumentation.uiAutomation.executeShellCommand("pm clear ${context.packageName}").close()
        val launchIntent: Intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launchIntent)
        assertTrue(device.wait(Until.hasObject(By.text("Connection Not Configured")), 10_000))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun validConnectionLoadsAccountsAndUsesOnlyDocumentedReadRoutes() {
        configureAndTest()

        assertTrue(waitForText("Codex & Antigravity Credentials"))
        assertTrue(waitForText("codex@example.test"))
        assertTrue(waitForText("antigravity@example.test"))
        assertTrue(requests.any { it.path == "/healthz" })
        assertTrue(requests.any { it.path == "/v8/management/credentials" && it.getHeader("Authorization") == "Bearer test-management-key" })
        assertFalse(requests.any { it.path.orEmpty().contains("usage/queue") || it.path.orEmpty().startsWith("/v1/") })
        assertFalse(requests.any { it.method in setOf("PATCH", "POST", "PUT", "DELETE") && it.path != "/v8/management/requests/api-call" })
    }

    @Test
    fun rejectedKeyIsReportedAsAuthenticationFailure() {
        authStatus = 401
        openConnectionForm()
        fillConnectionFields("127.0.0.1", server.port.toString(), "test-management-key")
        click("Save & Test Connection")

        assertTrue(waitForAnyText("authentication", "Authentication", "unauthorized", "Unauthorized"))
    }

    @Test
    fun missingKeyIsExplainedWithoutContactingServer() {
        openConnectionForm()
        fillConnectionFields("127.0.0.1", server.port.toString(), "")
        click("Save & Test Connection")

        assertTrue(waitForAnyText("Management key", "required", "Required"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun invalidHostAndPortAreRejectedWithoutNetworkRequests() {
        openConnectionForm()
        fillConnectionFields(host = "not a valid host", port = server.port.toString(), key = "test-management-key")
        click("Save & Test Connection")
        assertTrue(waitForAnyText("address", "host", "valid"))
        assertTrue(requests.isEmpty())

        fillConnectionFields(host = "127.0.0.1", port = "70000", key = "test-management-key")
        click("Save & Test Connection")
        assertTrue(waitForAnyText("port", "Port", "valid"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun missingManagementRouteIsDifferentFromUnreachableServer() {
        credentialsStatus = 404
        openConnectionForm()
        fillConnectionFields("127.0.0.1", server.port.toString(), "test-management-key")
        click("Save & Test Connection")
        assertTrue(waitForAnyText("route", "endpoint", "management API"))

        resetApp()
        server.shutdown()
        openConnectionForm()
        fillConnectionFields(host = "127.0.0.1", port = server.port.toString(), key = "test-management-key")
        click("Save & Test Connection")
        assertTrue(waitForAnyText("connection", "Connection", "unreachable", "network"))
    }

    @Test
    fun codexAndAntigravityQuotaFixturesAreDisplayedAndFallbackCanComplete() {
        synchronized(antigravityResponses) {
            antigravityResponses += partialAntigravityQuota
            antigravityResponses += antigravityQuota
        }
        configureAndTest()

        assertTrue(waitForText("Codex & Antigravity Credentials"))
        assertTrue(waitForText("codex@example.test"))
        assertTrue(waitForText("antigravity@example.test"))
        assertTrue(waitForText("75%"))
        assertTrue(requests.any { it.path == "/v8/management/requests/api-call" && it.body.clone().readUtf8().contains("codex-1") })
        assertTrue(requests.any { it.path == "/v8/management/requests/api-call" && it.body.clone().readUtf8().contains("antigravity-1") })
    }

    @Test
    fun partialAntigravityResponseRemainsUnavailable() {
        allAntigravityHostsPartial = true
        configureAndTest()

        assertTrue(waitForText("antigravity@example.test"))
        assertTrue(waitForAnyText("unavailable", "Unavailable", "unknown", "Unknown"))
    }

    @Test
    fun disabledAntigravityCredentialIsNotProbed() {
        credentials = credentialFixture.replace("\"disabled\":false,\"unavailable\":false}]}", "\"disabled\":true,\"unavailable\":false}]}")
        configureAndTest()

        assertTrue(waitForText("antigravity@example.test"))
        assertFalse(requests.any {
            it.path == "/v8/management/requests/api-call" && it.body.clone().readUtf8().contains("antigravity-1")
        })
    }

    @Test
    fun failedRefreshKeepsPreviouslyLoadedDataAndShowsStaleNotice() {
        configureAndTest()
        assertTrue(waitForText("codex@example.test"))
        healthStatus = 503
        click("Connection")
        click("Refresh connection status")
        click("Dashboard")

        assertTrue(waitForAnyText("stale", "saved data", "previous successful refresh"))
        assertTrue(waitForText("codex@example.test"))
    }

    @Test
    fun changingCredentialStatusPatchesRequestedAccountAndRefreshesList() {
        credentials = singleCodexFixture
        configureAndTest()
        assertTrue(waitForText("codex@example.test"))
        click("Enabled")

        assertTrue(waitForText("Disabled"))
        val statusRequests = requests.filter { it.path == "/v8/management/credentials/status" }
        assertTrue("Expected exactly one status PATCH", statusRequests.size == 1)
        assertTrue(statusRequests.single().method == "PATCH")
        val patchBody = statusRequests.single().body.clone().readUtf8()
        assertTrue(patchBody.contains("\"name\":\"codex@example.test\""))
        assertTrue(patchBody.contains("\"disabled\":true"))
        assertFalse(requests.any { it.method in setOf("POST", "PUT", "DELETE") && it.path != "/v8/management/requests/api-call" })

        val paths = synchronized(requests) { requests.map { it.path } }
        val patchIndex = paths.indexOf("/v8/management/credentials/status")
        assertTrue(patchIndex >= 0)
        assertTrue(paths.drop(patchIndex + 1).any { it == "/v8/management/credentials" })
    }

    @Test
    fun changingServerDoesNotShowAccountsCachedForThePreviousServer() {
        configureAndTest()
        assertTrue(waitForText("codex@example.test"))
        val secondServer = MockWebServer().apply {
            enqueue(MockResponse().setBody("{\"status\":\"ok\"}"))
            enqueue(MockResponse().setBody("{\"files\":[{\"provider\":\"codex\",\"name\":\"new-server@example.test\",\"auth_index\":\"new-1\",\"disabled\":false}]}"))
            start()
        }
        try {
            click("Connection")
            click("Server settings")
            fillConnectionFields(host = "127.0.0.1", port = secondServer.port.toString(), key = "test-management-key")
            click("Save")
            click("Dashboard")

            assertTrue(waitForText("new-server@example.test"))
            assertFalse(device.findObject(By.text("codex@example.test")) != null)
        } finally {
            secondServer.shutdown()
        }
    }

    private fun configureAndTest() {
        openConnectionForm()
        fillConnectionFields(host = "127.0.0.1", port = server.port.toString(), key = "test-management-key")
        click("Save & Test Connection")
        assertTrue(waitForText("Dashboard"))
    }

    private fun resetApp() {
        instrumentation.uiAutomation.executeShellCommand("pm clear ${context.packageName}").close()
        val launchIntent: Intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launchIntent)
        assertTrue(device.wait(Until.hasObject(By.text("Connection Not Configured")), 10_000))
    }

    private fun openConnectionForm() {
        click("Configure Connection")
        click("Server settings")
        assertTrue(device.wait(Until.hasObject(By.text("Server address (Tailscale IP or host)")), 5_000))
    }

    private fun fillConnectionFields(host: String, port: String, key: String) {
        setField("Server address (Tailscale IP or host)", host)
        setField("Port", port)
        setField("Management key", key)
    }

    private fun setField(label: String, value: String) {
        val field = device.wait(Until.findObject(By.desc(label)), 3_000)
            ?: device.wait(Until.findObject(By.text(label)), 3_000)
        assertNotNull("Missing accessible field: $label", field)
        field!!.click()
        val editable = if (field.className == "android.widget.EditText") field else device.findObject(By.focused(true))
        assertNotNull("Accessible field did not expose an editable input: $label", editable)
        editable!!.setText(value)
    }

    private fun click(label: String) {
        val target = device.wait(Until.findObject(By.text(label)), 5_000)
        assertNotNull("Missing accessible control: $label", target)
        target!!.click()
    }

    private fun waitForText(text: String): Boolean = device.wait(Until.hasObject(By.text(text)), 10_000)

    private fun waitForAnyText(vararg fragments: String): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            if (fragments.any { fragment -> device.findObject(By.textContains(fragment)) != null }) return true
            Thread.sleep(100)
        }
        return false
    }

    companion object {
        private val credentialFixture = """{"files":[{"provider":"codex","name":"codex@example.test","email":"codex@example.test","auth_index":"codex-1","status":"active","disabled":false,"unavailable":false,"id_token":{"chatgpt_account_id":"codex-account-1","plan_type":"plus"}},{"provider":"antigravity","name":"antigravity@example.test","email":"antigravity@example.test","auth_index":"antigravity-1","project_id":"test-project","status":"active","disabled":false,"unavailable":false}]}"""
        private val singleCodexFixture = """{"files":[{"provider":"codex","name":"codex@example.test","email":"codex@example.test","auth_index":"codex-1","status":"active","disabled":false,"unavailable":false,"id_token":{"chatgpt_account_id":"codex-account-1","plan_type":"plus"}}]}"""
        private val codexQuota = """{"status_code":200,"body":"{\"rate_limit\":{\"primary_window\":{\"used_percent\":25,\"reset_at\":1800000000},\"secondary_window\":{\"used_percent\":50,\"reset_at\":1800600000}}}"}"""
        private val antigravityQuota = """{"status_code":200,"body":"{\"groups\":[{\"displayName\":\"Gemini\",\"buckets\":[{\"bucketId\":\"gemini-pro\",\"remainingFraction\":0.75,\"resetTime\":\"2030-01-01T00:00:00Z\",\"window\":\"5 hours\"}]}]}"}"""
        private val partialAntigravityQuota = """{"status_code":200,"body":"{\"groups\":[]}"}"""
    }
}
