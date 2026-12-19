# 07: Read-only safeguards and APK release

**What to build:** The app limits management writes to explicitly requested credential status changes, handles authentication and network failures clearly, and produces the installable APK for the user's phone.

**Blocked by:** 06: Dashboard refresh and cached display

**Status:** done

- [x] The app changes credential enabled/disabled status only through the documented credential status endpoint; it does not change configuration, cooldowns, or account data.
- [x] Management-key and Tailscale/network failures are distinguishable in the UI.
- [x] The final build produces an installable APK.
- [x] Installation and connection setup instructions are included with the release.

## Comments

- Added an enabled/disabled badge action at the user's request. It sends `PATCH /v8/management/credentials/status` and refreshes the credential list after success.
- Confirmed the only management `POST` paths are fixed provider quota probes through `/v8/management/requests/api-call`; the Codex upstream request uses `GET`, and the Antigravity POST is its read-only quota endpoint. No app controls invoke management writes.
- Generated and verified the signed debug APK at `release-apks/cliproxy-monitor-debug.apk` for personal sideloading. Release builds no longer generate local signing credentials; without user-supplied signing, Gradle produces an unsigned release APK.
- Added Tailscale connection setup, install, and build instructions to `docs/apk-build.md`.
