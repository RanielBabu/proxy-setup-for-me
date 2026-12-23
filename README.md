# CLIProxy Monitor

CLIProxy Monitor is an Android companion app for a [CLIProxyAPI](https://github.com/router-for-me/CLIProxyAPI) server. It checks server health, reads managed Codex and Antigravity credentials, displays their quota information, and lets the user enable or disable a credential.

The repository also includes an optional server-side collector in [`server/collector`](/home/raniel/proxy-setup-for-me/server/collector/README.md). It records CLIProxyAPI usage events by `auth_index`, samples provider quota after an account reaches a request threshold, and serves a browser dashboard. This avoids requiring the Android app for history collection.

The app is intended for personal monitoring over a trusted network such as Tailscale. It does not proxy chat requests or invoke model inference.

## Features

- Configure an HTTP or HTTPS CLIProxyAPI host, port, and management key.
- Check liveness and management authentication with **Save & Test Connection**.
- Show Codex and Antigravity credentials, status, quota windows, and reset times.
- Refresh the dashboard and preserve the last successful snapshot when a later refresh fails.
- Toggle a credential's disabled state through the Management API.
- Keep the management key encrypted with an AES-256-GCM key held by Android Keystore.

## Server-side collector

The collector is separate from the Android application and uses Python 3.11+ with no third-party packages. It must be the only consumer of CLIProxyAPI's consuming usage queue. See [`server/collector/README.md`](/home/raniel/proxy-setup-for-me/server/collector/README.md) for environment variables, Docker deployment, and the dashboard URL.

## Requirements

- Android SDK Platform 35 and Build Tools 35.0.0.
- JDK 17.
- A CLIProxyAPI server exposing its v8 management endpoints.
- An Android device or emulator with network access to that server.

## Build and install

The repository includes the Gradle wrapper. With JDK 17 and Android SDK Platform 35 installed, build the debug APK from PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

Install `app\build\outputs\apk\debug\app-debug.apk` with Android platform tools or copy it to a device and open it. For device setup, release signing, and APK verification, see [Build and install](docs/apk-build.md).

## Project map

| Path | Responsibility |
| --- | --- |
| `app/src/main/java/com/cliproxy/monitor/MainActivity.kt` | Compose activity and application dependency wiring entry point |
| `app/src/main/java/com/cliproxy/monitor/connection` | Connection validation, persistence, and connection-test state |
| `app/src/main/java/com/cliproxy/monitor/network` | OkHttp calls and response parsing for CLIProxyAPI |
| `app/src/main/java/com/cliproxy/monitor/overview` | Dashboard state, quota models, and cached successful snapshots |
| `app/src/main/java/com/cliproxy/monitor/ui` | Material 3 shell, Configuration screen, and Dashboard and Burn Rate screens |

Read [Architecture](docs/architecture.md) for the runtime flow and storage boundaries.

## Documentation

- [Application behavior](docs/app-behavior.md)
- [CLIProxyAPI request research](docs/research/cliproxyapi-api.md)
- [Build and release signing](docs/apk-build.md)

