# Quota burn, credential search, and refresh

## Goal
Make the dashboard useful for larger credential pools and show quota consumption trends from locally collected provider quota snapshots.

## User experience
- Search credentials by provider, account identity, credential name, auth index, or status.
- Filter by provider and availability.
- Select an automatic refresh interval; refresh runs only while Dashboard or Burn Rate is open. Manual dashboard and per-credential refresh remain available.
- Show pooled remaining-quota history by provider and quota label, an estimated daily burn rate, and whether recent linear consumption projects depletion before the earliest supplied reset.

## Data and limits
Quota samples come only from successful existing provider quota responses. Keep up to 30 days / 20,000 samples locally, scoped to the active server cache. Burn and depletion values are estimates from recent samples, not provider forecasts. Trend estimates require at least two samples with elapsed time. The app does not read CLIProxyAPI's consuming usage queue or send inference requests.

## Acceptance criteria
- Search and filters compose and show a clear empty result state.
- Auto refresh does not run when disabled and avoids overlapping controller refreshes.
- History persists with dashboard cache, is capped and pruned, and is not presented as a reliable forecast with insufficient samples.
- Existing Codex and Antigravity status/quota semantics remain intact.
