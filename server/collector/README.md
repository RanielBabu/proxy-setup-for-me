# Server-side quota collector

This service consumes CLIProxyAPI's **destructive** usage queue, records request counts by `auth_index`, and queries a provider quota endpoint after an account reaches a configurable request threshold. It stores samples in SQLite and serves a browser dashboard.

## Run on the CLIProxyAPI host

```sh
cd server/collector
export CPA_BASE_URL=http://127.0.0.1:8317
export CPA_MANAGEMENT_KEY='your-management-key'
export DASHBOARD_TOKEN='choose-a-dashboard-token'
python3 collector.py
```

Open `http://127.0.0.1:8787/?token=your-dashboard-token` when `DASHBOARD_TOKEN` is set. The page stores a browser cookie for its API requests. To access it from another device, bind `DASHBOARD_HOST` to the server's Tailscale address or put it behind an authenticated reverse proxy. API clients can use `Authorization: Bearer $DASHBOARD_TOKEN`, `X-Dashboard-Token`, or the existing CLIProxyAPI management key. The management-key option lets the Android app read collector history without storing a second secret.

`REQUEST_THRESHOLD` defaults to 10. `MIN_SAMPLE_SECONDS` defaults to 60 and prevents a burst of requests from causing repeated provider calls. `POLL_INTERVAL_SECONDS` defaults to 15. Data is stored at `data/collector.sqlite3` or the path in `COLLECTOR_DB`.

When a successful quota response includes a reset timestamp, the collector persists a follow-up check for that account and quota label. It queries the account again 60 seconds after the reported reset (`RESET_CHECK_DELAY_SECONDS` changes this delay). If the provider request fails or returns no quota fields, it retries once per minute until it succeeds. The reset timestamp and planned check time appear in the browser dashboard. Reset checks are independent of request counts, so they still run when the account receives no further proxy traffic.

## Docker

Copy `docker-compose.example.yml` to a compose file, set both secrets in an `.env` file, and attach the collector to the same Docker network as CLIProxyAPI. Keep the published dashboard port on localhost unless you have a private-network firewall or reverse proxy in front of it.

## Important limitation

CLIProxyAPI removes usage records when `/v8/management/observability/usage/queue` is read. Run this collector as the **only** usage-queue consumer. An Android app or EasyCLIProxyAPI usage collector must not poll that endpoint at the same time. Empty queue results are treated as no new events, never as zero quota.
