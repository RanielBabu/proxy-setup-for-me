# 02: CLIProxyAPI connection setup

**What to build:** The user can enter the CLIProxyAPI server address, port, and management key; the app stores them securely and connects over the phone's existing Tailscale network.

**Blocked by:** 01: Android app shell and APK build

**Status:** done

- [x] The user can edit and save the server address and port.
- [x] The user can enter and save the management key using Android secure storage.
- [x] The app sends authenticated requests to the configured CLIProxyAPI management API over HTTP.
- [x] The app reports invalid credentials and unreachable-server errors clearly.
