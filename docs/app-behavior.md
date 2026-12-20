# CLIProxy Monitor behavior

CLIProxy Monitor is an Android companion for checking the health of a CLIProxyAPI server and inspecting Codex and Antigravity account limits. This document describes the experience and the guarantees the app makes. It is intended for maintainers and anyone writing tests; it does not describe the app line by line.

## Connecting to a server

The user supplies a server address, port, connection scheme, and CLIProxyAPI management key. The port starts at `8317`. The address may be a Tailscale IP or host name. The key is hidden while entered and can be revealed temporarily with the show/hide control.

Saving settings stores the server address and port on the device. The management key is encrypted using a key held by Android Keystore. Saving settings alone does not contact the server. **Save & Test Connection** requires a usable address, port, and key; it saves the values and then checks the server.

A successful connection test means both that the server answered its health check and that the management key can read the credential list. On success, the app opens Dashboard and refreshes the account overview. The result distinguishes a rejected key from an unreachable server and from a server that does not expose the expected management route. Invalid input is explained beside the relevant field and must not start a network request.

## Dashboard and refresh

The bottom navigation has **Dashboard** and **Connection** destinations, with Dashboard selected when the app opens. Dashboard entry refreshes when its successful result is older than 30 seconds. The refresh button beside **Codex & Antigravity Credentials** always starts an update. While an update is running, that button is unavailable. Returning from Connection to Dashboard uses the same freshness rule.

Connection settings are initially collapsed under **Server settings**. Expanding them reveals the scheme selector, **Server address (Tailscale IP or host)**, **Port**, and **Management key** fields, plus **Save & Test Connection** and **Save** actions. The key starts hidden; **Show** and **Hide** control whether its value is visible. The connection summary has a refresh control labelled **Refresh connection status**.

After a successful refresh, the connection summary shows whether the server is reachable and authenticated, and when the information was last refreshed. Dashboard lists Codex accounts first, followed by Antigravity accounts. Information the server does not provide is shown as unavailable or unknown; the app does not invent an account name, status, or quota.

If the server is configured but has not reported any supported accounts, the Dashboard explains that account data is unavailable. Other provider types are not presented as Codex or Antigravity accounts.

The most recent successful result is kept on the device for the configured server. When a refresh fails, that result remains visible with its original timestamp and the latest failure is explained. The dashboard does not add a separate stale-data banner. A cached result for a different server must not be shown. A failed attempt does not become the new successful-refresh time.

## Account limits

Codex limits are requested separately for each Codex account. The Dashboard displays the reported remaining percentage for each available time window. For each provider, it also summarizes the lowest remaining limit with the account and reset time when supplied. A missing, malformed, or failed quota response is shown as unavailable; a failed quota lookup does not make the whole server appear disconnected.

Gemini quota is supported for Antigravity credentials only. Other Google credential types must not be treated as Antigravity. The app uses the credential's account selection and project context to request the provider-specific quota summary. It shows Gemini groups and their remaining amounts. A lowest-limit summary includes the account and reset time when supplied. A response that contains no Gemini group is partial and must remain unavailable, even when the provider request itself returned successfully. An Antigravity account without project context is unavailable. Disabled Antigravity accounts are identified as disabled and are not queried.

Quota data is not inferred from CLIProxyAPI cooldown or credential status. The app does not send model inference requests to learn quota, and a quota lookup does not reset cooldown state.

## Changes the app can make

The user can change an account's enabled state by selecting its enabled/disabled badge. The app sends the requested status change through CLIProxyAPI's `PATCH /v8/management/credentials/status` operation. After a successful change, the account list is refreshed so the display reflects the server's response. During the change, the badge indicates that the request is in progress. If the server rejects the change or cannot be reached, the app reports the failure and keeps the last reported account data.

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
- [Testing contract](testing.md) provides black-box scenarios, controlled-server examples, and the UI labels tests should use.
- [Build and install](apk-build.md) explains local setup, APK generation, and the unit-test command.
