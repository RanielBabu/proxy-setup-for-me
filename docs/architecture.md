# Architecture

CLIProxy Monitor is a single Android application module built with Kotlin and Jetpack Compose. `MainActivity` obtains the process-wide `AppContainer` from `CLIProxyMonitorApplication` and passes its controllers to the Compose shell.

## Runtime flow

```text
MainActivity
  -> CLIProxyMonitorApp (navigation shell)
      -> ConnectionController -> ConnectionRepository -> SharedPreferences + AndroidKeyStore
      -> DashboardController  -> OkHttpCliProxyApiClient -> CLIProxyAPI
```

`AppContainer` owns the application coroutine scope and creates the controllers lazily. Controllers expose `StateFlow` values; Compose screens render those values and send user actions back to the controllers.

## Connection setup

`ConnectionController` validates the scheme, host, and port before saving. **Save** persists settings without a network call. **Save & Test Connection** also requires a non-empty management key, saves it, and then runs the connection probe.

`ConnectionRepository` separates non-secret settings from the secret:

- Scheme, host, and port are stored in private `SharedPreferences` named `cliproxy_connection_settings`.
- The management key is encrypted with AES/GCM using a 256-bit key in Android Keystore. The IV and ciphertext are stored in private `SharedPreferences` named `cliproxy_secure_secrets`.

The connection probe first requests `GET /healthz`, then requests `GET /v8/management/credentials` with `Authorization: Bearer <management-key>`. The controller maps unreachable servers, rejected keys, missing management routes, and unexpected failures to separate user-facing messages.

## Dashboard refresh

`DashboardController` loads the saved connection and cached dashboard snapshot at startup. Dashboard entry uses the cached successful result when it is less than 30 seconds old. The refresh button always starts a new refresh.

The refresh has two stages:

1. The health check runs first, followed by the management credential list. The dashboard renders the credential cards as soon as both requests succeed.
2. Codex and Antigravity quota data are fetched as a background enrichment stage. Eligible credential lookups run concurrently, and quota calls use a shorter five-second timeout. Cards show quota loading while this stage is active.

Provider quota requests are wrapped through CLIProxyAPI's `POST /v8/management/requests/api-call` route. Disabled credentials are displayed but do not receive quota probes. Credential status changes use `PATCH /v8/management/credentials/status`, followed by a refresh after success.

After the credentials stage succeeds, the controller stores a `DashboardCacheSnapshot` in private `SharedPreferences` named `dashboard_cache` and updates the successful credential-fetch timestamp. Quota enrichment completes separately. If the credentials stage fails, the previous snapshot and timestamp remain visible. If quota enrichment fails, the new credential snapshot remains visible and quota values are unavailable. A snapshot is associated with its server base URL so data from a different server is not shown as current. See [Application behavior](app-behavior.md#dashboard-and-refresh) for the user-visible behavior.

## Module boundaries

- `connection`: configuration, validation, encrypted secret storage, and connection-test state.
- `network`: HTTP transport, CLIProxyAPI request construction, status classification, and provider response parsing.
- `overview`: provider-neutral credential and quota models, refresh orchestration, and cache serialization.
- `ui`: Compose rendering and navigation. Screens do not construct HTTP clients or access preferences directly.
- `shell`: top-level Dashboard/Configuration navigation and dependency handoff to screens.

The detailed user-visible guarantees are maintained in [Application behavior](app-behavior.md).
