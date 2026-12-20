package com.cliproxy.monitor

import android.content.Intent
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiSelector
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
        clearAppData()
        device = UiDevice.getInstance(instrumentation)
        val launchIntent: Intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launchIntent)
        assertTrue(
            "App shell did not finish launching; visible=${visibleText()}",
            device.wait(Until.hasObject(By.text("CLIProxy Monitor")), 15_000),
        )
        device.waitForIdle(2_000)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun validConnectionLoadsAccountsAndUsesOnlyDocumentedReadRoutes() {
        configureAndTest()

        assertTrue("Dashboard account section was not shown; requests=${requests.map { it.method to it.path }}", waitForText("Codex & Antigravity Credentials"))
        assertTrue("Codex account was not shown; requests=${requests.map { it.method to it.path }}", waitForText("codex@example.test"))
        assertTrue("Antigravity account was not shown; requests=${requests.map { it.method to it.path }}", waitForText("antigravity@example.test"))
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
        val dashboardShown = waitForAnyText("Codex & Antigravity Credentials")
        val visibleText = device.findObjects(By.clazz("android.widget.TextView")).mapNotNull {
            runCatching { it.text }.getOrNull()
        }
        assertTrue(
            "Connection did not open the Dashboard; requests=${requests.map { it.method to it.path }}; visible=$visibleText",
            dashboardShown,
        )
    }

    private fun resetApp() {
        clearAppData()
        val launchIntent: Intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launchIntent)
        assertTrue(device.wait(Until.hasObject(By.text("Configure Connection")), 10_000))
    }

    private fun clearAppData() {
        context.deleteSharedPreferences("cliproxy_connection_settings")
        context.deleteSharedPreferences("dashboard_cache")
    }

    private fun openConnectionForm() {
        if (device.wait(Until.findObject(By.text("Configure Connection")), 1_000) != null) {
            click("Configure Connection")
        } else {
            click("Connection")
        }
        click("Server settings")
        assertTrue(device.wait(Until.hasObject(By.text("Server address (Tailscale IP or host)")), 5_000))
    }

    private fun visibleText(): List<String> = device.findObjects(By.clazz("android.widget.TextView"))
        .mapNotNull { runCatching { it.text }.getOrNull() }

    private fun fillConnectionFields(host: String, port: String, key: String) {
        setField("Server address (Tailscale IP or host)", host)
        setField("Port", port)
        setField("Management key", key)
    }

    private fun setField(label: String, value: String) {
        // Compose screens do not always expose a UiScrollable node. Use physical swipes
        // instead, then resolve the editable controls from a fresh accessibility tree.
        if (label != "Server address (Tailscale IP or host)") scrollFormToBottom()
        if (label == "Management key") {
            // The status summary repeats this label; select the password input itself so focus
            // cannot remain on the port field after tapping the summary text.
            val passwordField = findEditable(2)
            assertTrue("Missing password input for: $label", passwordField.exists())
            passwordField.click()
            assertTrue("Password input did not receive focus", passwordField.isFocused)
            setEditableText(passwordField, value)
        } else {
            val fieldIndex = if (label == "Server address (Tailscale IP or host)") 0 else 1
            val textField = findEditable(fieldIndex)
            assertTrue("Missing editable field $fieldIndex for: $label", textField.exists())
            textField.click()
            setEditableText(textField, value)
        }
        Thread.sleep(1_500)
        if (label != "Management key") {
            val fieldIndex = if (label == "Server address (Tailscale IP or host)") 0 else 1
            val actual = device.findObjects(By.clazz("android.widget.EditText"))
                .getOrNull(fieldIndex)
                ?.text
                .orEmpty()
            assertTrue("$label did not retain $value; actual=$actual", actual == value)
        }
        if (label == "Port") {
            val portField = device.findObjects(By.clazz("android.widget.EditText")).getOrNull(1)
            assertNotNull("Port field disappeared after entering $value", portField)
            assertTrue("Port field did not retain $value; value=${portField!!.text}", portField.text == value)
        }
        if (label == "Management key") {
            val portField = device.findObjects(By.clazz("android.widget.EditText")).getOrNull(1)
            assertNotNull("Port field disappeared after entering the management key", portField)
            assertTrue(
                "Entering the management key overwrote the port; expected=${server.port}, actual=${portField!!.text}",
                portField.text == server.port.toString(),
            )
        }
        device.pressBack()
    }

    private fun findEditable(index: Int): androidx.test.uiautomator.UiObject {
        var candidate = device.findObject(UiSelector().className("android.widget.EditText").instance(index))
        repeat(8) {
            candidate = device.findObject(UiSelector().className("android.widget.EditText").instance(index))
            if (candidate.exists()) return candidate
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 4 / 5,
                device.displayWidth / 2,
                device.displayHeight / 4,
                20,
            )
        }
        return candidate
    }

    private fun scrollFormToBottom() {
        repeat(5) {
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 4 / 5,
                device.displayWidth / 2,
                device.displayHeight / 4,
                20,
            )
            device.waitForIdle(300)
        }
    }

    private fun setEditableText(field: androidx.test.uiautomator.UiObject, value: String) {
        field.clearTextField()
        field.click()
        value.forEach { character ->
            val keyCode = when {
                character in 'a'..'z' -> KeyEvent.KEYCODE_A + (character - 'a')
                character in 'A'..'Z' -> KeyEvent.KEYCODE_A + (character.lowercaseChar() - 'a')
                character in '0'..'9' -> KeyEvent.KEYCODE_0 + (character - '0')
                character == '.' -> KeyEvent.KEYCODE_PERIOD
                character == '-' -> KeyEvent.KEYCODE_MINUS
                character == '_' -> KeyEvent.KEYCODE_MINUS
                character == ' ' -> KeyEvent.KEYCODE_SPACE
                else -> error("Unsupported test input character: $character")
            }
            device.pressKeyCode(keyCode)
        }
        device.waitForIdle()
    }

    private fun click(label: String) {
        var target = device.wait(Until.findObject(By.text(label)), 1_000)
        repeat(8) {
            if (target != null) return@repeat
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 4 / 5,
                device.displayWidth / 2,
                device.displayHeight / 4,
                20,
            )
            target = device.wait(Until.findObject(By.text(label)), 500)
        }
        assertNotNull("Missing accessible control: $label", target)
        target!!.click()
    }

    private fun waitForText(text: String): Boolean {
        val selector = By.textContains(text)
        repeat(6) {
            if (device.wait(Until.hasObject(selector), 750)) return true
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 4 / 5,
                device.displayWidth / 2,
                device.displayHeight / 3,
                15,
            )
        }
        return device.wait(Until.hasObject(selector), 1_000)
    }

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
