# 06: Dashboard refresh and cached display

**What to build:** Opening the app or manually refreshing updates all panels; the app keeps the last successful result and displays its timestamp when the server cannot be reached.

**V1 scope:** Do not display per-request token totals. The documented usage queue is consuming when read, so the app must not poll it.

**Blocked by:** 03: Server health and credential overview; 04: Codex quota view; 05: Antigravity quota view

**Status:** done

- [x] Opening the app triggers a refresh of health, credentials, Codex quota, and Antigravity quota.
- [x] The user can trigger the same refresh manually.
- [x] The dashboard displays the timestamp for the latest successful data.
- [x] A failed refresh leaves the last successful data visible and clearly marks it as stale.
- [x] The app does not poll CLIProxyAPI's consuming usage queue.

## Comments

- Dashboard visual alternatives are captured on the throwaway branch `prototype/cliproxy-dashboard-layouts` at commit `1fe1d9d` (`.scratch/cliproxy-android-monitor/prototypes/dashboard-layouts.html`).
- The selected limits-first concept is implemented as a lowest-remaining summary for each active Codex and Antigravity provider; each summary identifies the tightest window, account, and reset time.
