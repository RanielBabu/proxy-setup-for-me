# CLIProxy Monitor behavior

CLIProxy Monitor is an Android companion for checking the health of a CLIProxyAPI server and inspecting Codex and Antigravity account limits. This document describes the experience and the guarantees the app makes. It is intended for maintainers and anyone writing tests; it does not describe the app line by line.

## Connecting to a server

The user supplies a server address, port, connection scheme, and CLIProxyAPI management key. The port starts at `8317`. The address may be a Tailscale IP or host name. The key is hidden while entered and can be revealed temporarily with the show/hide control.

Saving settings alone does not contact the server. **Save & Test Connection** requires a usable address, port, and key; it saves the values and then checks the server. See [Architecture](architecture.md#connection-setup) for storage and probe details.

A successful connection test means both that the server answered its health check and that the management key can read the credential list. On success, the app opens Dashboard and refreshes the account overview. The result distinguishes a rejected key from an unreachable server and from a server that does not expose the expected management route. Invalid input is explained beside the relevant field and must not start a network request. See [Architecture](architecture.md#connection-setup) for validation, storage, and probe details.

## Dashboard and refresh

The bottom navigation has **Dashboard**, **Burn Rate**, and **Configuration** destinations, with Dashboard selected when the app opens. Dashboard and Burn Rate entry refresh when the successful credential fetch is older than 30 seconds. The refresh button on either data screen always starts an update. While an update is running, refresh controls are unavailable. Returning from Configuration to a data screen uses the same freshness rule.

Configuration contains server connection and refresh settings. Server fields are initially collapsed under **Server settings**. Expanding them reveals the scheme selector, **Server address (Tailscale IP or host)**, **Port**, and **Management key** fields, plus **Save & Test Connection** and **Save** actions. The key starts hidden; **Show** and **Hide** control whether its value is visible. The connection summary has a refresh control labelled **Refresh connection status**.

In Configuration, automatic refresh can be disabled or set to 30 seconds, 1 minute, or 5 minutes. It runs while Dashboard or Burn Rate is open.

Active credentials with known quota values at zero across all reported windows are sorted after accounts with remaining quota. Disabled accounts remain in their separate collapsed group.

The dedicated **Burn Rate** destination offers 24-hour, 7-day, and 30-day views. It stores successful provider quota samples locally for up to 30 days and 20,000 samples. It groups the remaining percentages by provider and quota label, plots the pooled value over time, and estimates daily movement and depletion from recent samples. A trend needs at least two samples over elapsed time. On upgrade, the app seeds one sample from the last cached quota snapshot; older samples that were never stored cannot be recovered. Projections are approximate and are compared with the earliest reset time supplied in the grouped sample; they are not provider forecasts. Samples remain scoped to the current server cache.

After a successful refresh, the connection summary shows whether the server is reachable and authenticated, and when the information was last refreshed. Dashboard lists Codex accounts first, followed by Antigravity accounts. Information the server does not provide is shown as unavailable or unknown; the app does not invent an account name, status, or quota.

The Dashboard's **Quota overview** shows average usage directly in the Codex and Gemini cards. It calculates usage as 100% minus reported remaining quota, then averages accounts that report the same Codex window or Antigravity model/window. Each limit shows how many active accounts contributed out of the active provider total; unavailable and disabled accounts do not contribute.

If the server is configured but has not reported any supported accounts, the Dashboard explains that account data is unavailable. Other provider types are not presented as Codex or Antigravity accounts.

The most recent successful credential fetch is kept on the device for the configured server. If the health or credential fetch fails, the previous snapshot remains visible with its original timestamp and the failure is explained. A successful credential fetch updates the snapshot and timestamp before quota enrichment finishes. If quota enrichment then fails, the new credential data remains visible, quota values are unavailable, and the failure is explained. A cached result for a different server must not be shown. The Dashboard marks retained data as stale while a refresh runs and after a failed health or credential fetch.

## Account limits

The Dashboard displays each Codex account’s reported remaining percentage for each available time window. Provider cards show averages across matching limits. A missing, malformed, or failed quota response is shown as unavailable; a failed quota lookup does not make the whole server appear disconnected. Request details are documented in [CLIProxyAPI request research](research/cliproxyapi-api.md#codex).

Gemini quota is supported for Antigravity credentials only. Other Google credential types must not be treated as Antigravity. The app shows each Antigravity account’s Gemini groups and reported remaining amounts. A response that contains no Gemini group is partial and remains unavailable, even when the provider request itself returned successfully. An Antigravity account without project context is unavailable. Disabled Antigravity accounts are identified as disabled and are not queried. Upstream request details are documented in [CLIProxyAPI request research](research/cliproxyapi-api.md#gemini-and-antigravity).

Quota data is not inferred from CLIProxyAPI cooldown or credential status. The app does not send model inference requests to learn quota, and a quota lookup does not reset cooldown state.

## Changes the app can make

The user can change an account's enabled state by selecting its enabled/disabled badge. After a successful change, the account list is refreshed so the display reflects the server's response. During the change, the badge indicates that the request is in progress. If the server rejects the change or cannot be reached, the app reports the failure and keeps the last reported account data. The request endpoint is documented in [Architecture](architecture.md#dashboard-refresh).

No other management changes are part of this app experience. In particular, the app does not edit server configuration, credential contents, or cooldowns.

## Data the app deliberately does not collect

CLIProxyAPI's usage queue is short-lived and consuming: reading it removes records that another consumer might need. The app must not read that queue. It does not show per-request token totals, usage history, or treat an empty queue as zero usage.

## Failure behavior

Failures should keep their meaning clear to the user:

- A rejected management key means the server answered, but authentication failed.
- An unreachable server means the app could not complete its network connection; guidance should help the user check the address, network, Tailscale access, or TLS setup as appropriate.
- A missing management route means the server answered but the expected credential endpoint was unavailable.
- A malformed credential response is an unexpected server response, not an empty account list.
- An individual provider quota failure leaves that account's quota unavailable while preserving other successfully loaded server and account information.
- When older successful data exists, refresh failures preserve it and identify the failure without hiding the account data.

## Related documentation

- [CLIProxyAPI API research](research/cliproxyapi-api.md) explains the upstream API limits and provider-specific quota behavior.
- [Build and install](apk-build.md) explains local setup and APK generation.
