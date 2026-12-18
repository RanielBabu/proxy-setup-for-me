# 07: Read-only safeguards and APK release

**What to build:** The app exposes no management write controls, handles authentication and network failures clearly, and produces the installable APK for the user's phone.

**Blocked by:** 06: Dashboard refresh and cached display

**Status:** ready-for-agent

- [ ] The app has no UI action that changes CLIProxyAPI configuration, credentials, cooldowns, or account state.
- [ ] Management-key and Tailscale/network failures are distinguishable in the UI.
- [ ] The final build produces an installable APK.
- [ ] Installation and connection setup instructions are included with the release.
