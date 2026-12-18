# CLIProxyAPI API Research

**Checked:** 2026-12-18  
**Purpose:** Reference for the Android CLIProxyAPI companion app. Recheck the deployed server's version and configuration before implementation; this workspace cannot inspect the private server at `100.98.138.66`.

## Summary

CLIProxyAPI has two distinct credentials and API surfaces:

- A **client API key** calls models through the proxy. It can check liveness and list models, but it does not expose per-account upstream quota or historical usage.
- A **management key** calls the Management API. It exposes credential records and usage-related data, but the documented API does not provide a generic endpoint for remaining upstream quota or reset times. The key also authorizes write operations; no read-only role is documented.

The selected product goal is provider/account quota inspection plus current usage. Quota inspection needs provider-specific research. The built-in usage queue is short-lived, in-memory, and consuming when read, so it is not treated as durable history.

## API surfaces and credentials

### Client API

Client keys are configured as `access.api-keys` in the v8 configuration. Requests use `Authorization: Bearer <client-key>`. This key is distinct from both the Management API key and upstream provider credentials.

Useful client-facing endpoints include:

| Endpoint | What it provides | Limits |
| --- | --- | --- |
| `GET /healthz` | Process/API liveness | Does not report upstream provider or account health. |
| `GET /v1/models` | Models currently available to the client | Does not list credential records or their quota/reset state. |
| `POST /v1/chat/completions`, `POST /v1/responses`, and other inference routes | Makes an upstream model request; response may include token usage for that request | This performs inference and consumes upstream quota. It is not passive monitoring. |

No documented client-key endpoint returns per-account quota, reset times, or historical proxy usage. A client-key-only app can show liveness and accessible models, but not the proposed quota dashboard.

Sources: [official configuration options](https://help.router-for.me/configuration/options), [CLIProxyAPI route source](https://github.com/router-for-me/CLIProxyAPI/blob/main/internal/api/server_routes.go).

### Management API

For new integrations, the current documentation recommends the v8 API at:

```text
http://<server>:8317/v8/management
```

`/v0/management` remains available for existing clients but is near deprecation. Both versions use the Management API key, sent as either:

```http
Authorization: Bearer <management-key>
```

or:

```http
X-Management-Key: <management-key>
```

The key is required for localhost requests too. A missing management secret disables the management routes. Remote access requires `management.allow-remote: true` (the legacy configuration name `remote-management.allow-remote` is still recognized). The documented API includes configuration writes, credential changes, cooldown resets, and other administrative routes. The docs do not define a read-only key or endpoint role.

Useful read endpoints include:

| Endpoint | What it provides | Limits |
| --- | --- | --- |
| `GET /v8/management/credentials` | Credential records and runtime fields such as provider, `auth_index`, status, disabled, and unavailable | No generic remaining-quota or reset-time field is documented. |
| `GET /v8/management/observability/usage/api-keys` | In-memory success/failure buckets for API-key credentials, grouped by provider and `base_url|api_key` | Not a seven-day token/request history. |
| `GET /v8/management/observability/usage/queue?count=N` | Pops up to N usage records from an in-memory queue | Reading removes those records; it is not a durable history API. |

`POST /v8/management/routing/cooldown/reset` clears local cooldown/quota-block state; it does not query an upstream provider's quota.

Sources: [Management API v8](https://help.router-for.me/management/apiv8), [configuration options](https://help.router-for.me/configuration/options).

## Quota and limit data

The official maintainer response says CLIProxyAPI has no first-party, general account-pool quota/limit endpoint. The API can list credential/runtime status and make a provider-specific upstream request using a selected credential, but that is not a standard quota query. Quota-related configuration endpoints control behavior after quota errors; they do not inspect remaining limits.

The management endpoint `POST /v8/management/requests/api-call` can make an authenticated request to an arbitrary URL using stored credentials, including `$TOKEN$` substitution. This could support provider-specific quota probes when an upstream provider has a suitable documented endpoint. Each probe must be researched for its provider, response format, account selection, and whether it is safe/read-only. Do not treat it as a generic quota API.

Implication: quota remaining and reset time must be supported provider by provider. Until a provider-specific probe is implemented and verified, the app should show the value as unavailable rather than infer it from proxy cooldown state.

Source: [maintainer response on account-pool quota inspection](https://github.com/router-for-me/CLIProxyAPI/issues/3472), [Management API v8 request API](https://help.router-for.me/management/apiv8).

### Codex

The official CLIProxyAPI Management Center implements Codex quota inspection through the Management API's credential-aware request route. The flow is:

1. Call `GET /v8/management/credentials` and select the Codex credential by `auth_index`.
2. Call `POST /v8/management/requests/api-call` for that credential, sending a request to `https://chatgpt.com/backend-api/wham/usage` with `Authorization: Bearer $TOKEN$` and the `ChatGPT-Account-Id` header when available.
3. Parse the returned rate-limit windows. Codex-related response fields include used percentage, window duration, and reset time.

This is an internal ChatGPT backend endpoint, not a documented public OpenAI quota API. Its path or response can change. Poll conservatively per account; show failures or unknown fields as unavailable. Do not clear CLIProxyAPI cooldown state as part of a read.

Sources: [CLIProxyAPI maintainer instructions for per-account Codex usage](https://github.com/router-for-me/CLIProxyAPI/discussions/6759), [OpenAI Codex rate-limit response types and fixtures](https://github.com/openai/codex/blob/main/codex-rs/app-server/tests/suite/v2/rate_limits.rs).

### Gemini and Antigravity

"Gemini" must be matched to the credential type in the user's CLIProxyAPI setup. Current Management Center quota support covers **Antigravity**, which can expose Gemini model quota; the manager's documented quota adapters do not provide a general Gemini quota integration. Gemini API keys, Vertex credentials, Gemini CLI integrations, and Antigravity OAuth credentials must not be treated as interchangeable.

For Antigravity, the Management Center queries Google Cloud Code's internal endpoint `https://daily-cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary` through `POST /v8/management/requests/api-call`, selecting the credential by `auth_index` and sending a JSON body with its `project_id`. The returned groups can contain `remainingFraction`, `resetTime`, and window information. This is a Google internal endpoint, not a documented public quota API. Responses can be partial: a successful response may omit the Gemini quota group, so a 200 response alone does not prove the quota data is complete.

The current Management Center sends `Authorization: Bearer $TOKEN$`, `Content-Type: application/json`, and an Antigravity Hub `User-Agent`; it tries the daily, sandbox, and standard Cloud Code hosts and continues past partial results. Its Antigravity provider also excludes disabled credential files. The Android client follows these behaviors and reports disabled credentials as unavailable without probing them. Sources: [Management Center Antigravity quota flow](https://raw.githubusercontent.com/router-for-me/Cli-Proxy-API-Management-Center/main/src/features/quota/providers/antigravity/data.ts), [Management Center quota request headers and host list](https://raw.githubusercontent.com/router-for-me/Cli-Proxy-API-Management-Center/main/src/utils/quota/constants.ts).

If the configured credential is an AI Studio API key, Vertex credential, Gemini CLI integration, or another Google provider type, do not assume the Antigravity probe applies. Research that credential's supported quota source separately.

Sources: [CLIProxyAPI Management Center quota providers](https://github.com/router-for-me/Cli-Proxy-API-Management-Center), [Antigravity quota implementation](https://raw.githubusercontent.com/router-for-me/Cli-Proxy-API-Management-Center/main/src/features/quota/providers/antigravity/data.ts), [documented partial-response behavior](https://github.com/router-for-me/Cli-Proxy-API-Management-Center/issues/499), [CLIProxyAPI configuration for provider credential types](https://help.router-for.me/configuration/options).

## Usage data and retention

The current usage queue is in-memory and defaults to **60 seconds** of retention, configurable up to **3600 seconds**. Usage aggregation is disabled by default and requires `observability.usage.usage-statistics-enabled: true`.

`GET /v8/management/observability/usage/queue?count=N` removes the returned records from the queue. If the phone polls it, another consumer will not receive those events. The Android app should treat queue results as current or recent usage only; it should not promise durable history or seven-day totals. If the queue is empty or usage aggregation is disabled, show usage as unavailable rather than zero.

V1 deliberately omits per-request token totals and does not call this endpoint, preserving its events for any other usage consumer.

Sources: [Management API v8 usage section](https://help.router-for.me/management/apiv8), [usage configuration options](https://help.router-for.me/configuration/options).

## Network and Android client notes

- The default server port is `8317`; the default bind host is empty (all interfaces). TLS is disabled by default and can be configured with `server.tls.enable`, certificate, and key fields.
- `management.allow-remote` permits non-local management access. It is not a Tailscale-only setting. Restrict the management port separately with host firewall rules and/or Tailscale ACLs.
- Tailscale documents device traffic as end-to-end encrypted with WireGuard. HTTP can be used inside the tailnet if that is the chosen setup; the service should still be unreachable outside the tailnet.
- A native Android HTTP client does not need browser CORS permission. CORS would matter only if an embedded web page initiated these requests.

Sources: [configuration options](https://help.router-for.me/configuration/options), [Tailscale encryption policy](https://tailscale.com/security-policies/encryption-cryptography).

## Decisions needed before implementation

The user confirmed that their Gemini account is an Antigravity credential. Remaining checks before implementation:

1. Confirm the deployed CLIProxyAPI version and API contract.
2. Check whether usage aggregation is enabled and whether another consumer already drains the queue. Avoid presenting an empty queue as zero usage.

## Source research

The API was researched in five parallel workstreams: client API, Management API/usage, network/configuration, Codex quota, and Gemini/Antigravity quota. Findings were merged here against official CLIProxyAPI docs, official repository source/configuration, the maintainer response on quota inspection, provider adapter source, and Tailscale's encryption documentation. Verify moving API contracts again against the deployed version during implementation.
