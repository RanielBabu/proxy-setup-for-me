# 02: CLIProxyAPI connection setup

**What to build:** The user can enter the CLIProxyAPI server address, port, and management key; the app stores them securely and connects over the phone's existing Tailscale network.

**Blocked by:** 01: Android app shell and APK build

**Status:** ready-for-agent

- [ ] The user can edit and save the server address and port.
- [ ] The user can enter and save the management key using Android secure storage.
- [ ] The app sends authenticated requests to the configured CLIProxyAPI management API over HTTP.
- [ ] The app reports invalid credentials and unreachable-server errors clearly.
