# Testing CLIProxy Monitor

Tests should protect the behavior described in [CLIProxy Monitor behavior](app-behavior.md). Prefer testing what a user sees or what the app sends to the server. Avoid tests that duplicate internal implementation details.

## User-visible controls

These visible labels and descriptions are part of the app's accessibility contract. UI tests should find controls by their accessible text or description, never by screen coordinates.

| Screen | Control or text | Purpose |
| --- | --- | --- |
| Navigation | **Dashboard** | Open the overview; selected when the app launches. |
| Navigation | **Connection** | Open server settings and connection health. |
| Dashboard, no server configured | **Connection Not Configured** | Explains why account information is not shown. |
| Dashboard, no server configured | **Configure Connection** | Opens Connection settings. |
| Connection | **Server settings** | Expands or collapses the connection form. |
| Connection | **Server address (Tailscale IP or host)** | Server host or IP address. |
| Connection | **Port** | CLIProxyAPI server port; starts at `8317`. |
| Connection | **Scheme**, **HTTP**, **HTTPS** | Choose the server connection scheme; HTTP is selected by default. |
| Connection | **Management key** | Secret used to authenticate with the Management API. |
| Connection | **Show** / **Hide** | Temporarily reveal or conceal the management key. |
| Connection | **Save** | Save the connection details without contacting the server. |
| Connection | **Save & Test Connection** | Save details and check server health and management authentication. |
| Connection | **Refresh connection status** | Refresh the overview. |
| Dashboard | **Codex & Antigravity Credentials** | Start of the supported account list. |
| Dashboard | **Codex & Antigravity Credentials** | Start of the supported account list and the row containing the dashboard refresh button. |
| Account card | **Enabled** / **Disabled** | Current credential status; selecting it requests the opposite status. |

The labels above identify accessible UI controls as well as visible text. Editable fields must be discoverable as editable controls associated with their labels. A successful connection test opens Dashboard; a failed test leaves the user on Connection settings so the failure can be read and corrected. The enabled/disabled status control must be discoverable by its visible status label and behave as a button.

Failure checks should assert the meaning of the message, not incidental punctuation or styling. For example, a rejected key must be identified as authentication failure, and an unreachable host must be identified as a connection failure. When old data is shown after a failed refresh, the account data and original successful-refresh time must remain available while the latest failure is explained.

## Scenarios to cover

| Situation | Required outcome |
| --- | --- |
| Valid connection details and accepted key | Connection is reported successful; server reachability and management authentication both succeeded. |
| Rejected key | The app identifies an authentication problem separately from network failure. |
| Server unavailable | The app reports a connection problem and does not claim the server is healthy. |
| Invalid address, port, or missing key | The relevant input is explained and no connection request is made. |
| Missing account fields | The app shows unknown or unavailable information instead of guessing. |
| Successful server refresh | Health, supported accounts, quota results, and the successful-refresh time are updated. |
| Failed refresh after a previous success | Prior data and its timestamp remain visible, and the failure is explained without replacing the successful result. |
| Server address changed | Cached information belonging to the previous server is not displayed as current. |
| Codex account quota lookup | The result is associated with the selected account and displays supported windows and reset information. |
| Antigravity response lacks Gemini quota | The quota remains unavailable; a generic successful response is not presented as complete Gemini data. |
| Disabled Antigravity account | It is shown as disabled and receives no quota probe. |
| Dashboard opens or the Connection summary is refreshed | The app updates the overview without reading the consuming usage queue or invoking inference. Dashboard entry may reuse a successful result younger than 30 seconds. |
| User changes an account's enabled state | Only the credential status operation is sent; a successful change is followed by a refresh. |

## Controlled server for end-to-end tests

An Android UI test can start a local HTTP test server on the same emulator or device and enter `127.0.0.1` plus the server's port in Connection settings. A controlled server lets tests exercise the installed app without depending on a live CLIProxyAPI server or upstream provider. Keep server responses deterministic and reset its recorded requests and response state between cases.

For a case that needs a fresh app, clear local app data before launch. This resets saved server settings, the encrypted management-key value, and cached dashboard data. The app's application ID is defined in the Android Gradle configuration.

These examples show response data the app accepts. They are wire-format fixtures for a test server, not descriptions of the app's implementation.

The app checks liveness with `GET /healthz`. It then reads accounts with `GET /v8/management/credentials`, authenticated by `Authorization: Bearer <management-key>`. The health check accepts any successful HTTP response. A small fixture body is:

```json
{"status":"ok"}
```

For the credential-list response, use the `files` form. The Management API can also return `credentials` or a top-level array, but tests should use one consistent fixture shape:

```json
{
  "files": [
    {
      "provider": "codex",
      "name": "codex@example.test",
      "email": "codex@example.test",
      "auth_index": "codex-1",
      "status": "active",
      "disabled": false,
      "unavailable": false,
      "id_token": {
        "chatgpt_account_id": "codex-account-1",
        "plan_type": "plus"
      }
    },
    {
      "provider": "antigravity",
      "name": "antigravity@example.test",
      "email": "antigravity@example.test",
      "auth_index": "antigravity-1",
      "project_id": "test-project",
      "status": "active",
      "disabled": false,
      "unavailable": false
    }
  ]
}
```

For Codex, a quota lookup is made for the selected account through `POST /v8/management/requests/api-call`. The request selects the account by `auth_index`, asks the upstream Codex usage endpoint with `GET`, and includes the account identifier header when the credential supplies one. The wrapped response can contain the following rate-limit windows:

```json
{
  "status_code": 200,
  "body": "{\"rate_limit\":{\"primary_window\":{\"used_percent\":25,\"reset_at\":1800000000},\"secondary_window\":{\"used_percent\":50,\"reset_at\":1800600000}}}"
}
```

For Antigravity, `POST /v8/management/requests/api-call` selects the account by `auth_index` and sends its project context to the provider quota endpoint. The wrapped body's content may be a JSON string or JSON object. This fixture contains a Gemini quota group:

```json
{
  "status_code": 200,
  "body": "{\"groups\":[{\"displayName\":\"Gemini\",\"buckets\":[{\"bucketId\":\"gemini-pro\",\"remainingFraction\":0.75,\"resetTime\":\"2030-01-01T00:00:00Z\",\"window\":\"5 hours\"}]}]}"
}
```

For a partial Antigravity response, return the same successful wrapper with no Gemini bucket for each host attempt. Quota must remain unavailable after all supported hosts have been tried. To test host fallback, return failures or responses without Gemini data for earlier host attempts, then return a Gemini bucket for a later attempt.

To model an authentication failure, return HTTP `401` or `403` for the credential-list request. To model a missing Management API route, return HTTP `404`. To model an unreachable server, stop the test server or configure a closed port.

For the user-requested account status change, accept `PATCH /v8/management/credentials/status` with a JSON body containing the credential `name` and requested `disabled` boolean. For example:

```json
{"name":"codex@example.test","disabled":true}
```

Return success and provide the updated credential on the next credential-list request. A status change must not cause any other management write.

During refresh, expected read paths are the health check, credential list, and provider quota request route as needed. The app must never request the usage queue or model inference endpoints. Provider-specific request details and external endpoint caveats are documented in [CLIProxyAPI API research](research/cliproxyapi-api.md).

## Running tests

The documented JVM unit-test command is:

```powershell
.\gradlew.bat testDebugUnitTest
```

Run the Android UI suite on a running emulator or connected device with the Android SDK configured:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

The instrumentation sources compile as part of this task. Running the tests requires a connected device; without one, Gradle stops with `No connected devices!`.
