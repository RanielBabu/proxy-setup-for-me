# 06: Dashboard refresh and cached display

**What to build:** Opening the app or manually refreshing updates all panels; the app keeps the last successful result and displays its timestamp when the server cannot be reached.

**Blocked by:** 03: Server health and credential overview; 04: Codex quota view; 05: Antigravity quota view

**Status:** ready-for-agent

- [ ] Opening the app triggers a refresh of health, credentials, Codex quota, and Antigravity quota.
- [ ] The user can trigger the same refresh manually.
- [ ] The dashboard displays the timestamp for the latest successful data.
- [ ] A failed refresh leaves the last successful data visible and clearly marks it as stale.
- [ ] Empty or disabled usage data is shown as unavailable, never as zero by default.
