# CLIProxy Monitor

CLIProxy Monitor is an Android companion app for a [CLIProxyAPI](https://github.com/router-for-me/CLIProxyAPI) server. It checks server health, reads managed Codex and Antigravity credentials, displays their quota information, and lets the user enable or disable a credential.

Server-side usage and quota history can be collected with [CPA Usage Keeper](https://github.com/Willxup/cpa-usage-keeper), which provides its own browser dashboard and persistent history. The Android app keeps its local Burn Rate view and opens Keeper from that screen.

The app is intended for personal monitoring over a trusted network such as Tailscale. It does not proxy chat requests or invoke model inference.

## Features

- Configure an HTTP or HTTPS CLIProxyAPI host, port, and management key.
- Check liveness and management authentication with **Save & Test Connection**.
- Show Codex and Antigravity credentials, status, quota windows, and reset times.
- Refresh the dashboard and preserve the last successful snapshot when a later refresh fails.
- Toggle a credential's disabled state through the Management API.
- Keep the management key encrypted with an AES-256-GCM key held by Android Keystore.

## Server-side history

Deploy Keeper beside CLIProxyAPI using its [existing CPA deployment guide](https://github.com/Willxup/cpa-usage-keeper#keeper-only). Enable usage statistics in CLIProxyAPI and configure Keeper's CPA URL, management key, and its own login password. When Keeper is deployed with other usage collectors, use subscription mode as documented by Keeper to avoid usage gaps. The current server deployment refreshes quota for all supported accounts every minute; Keeper does not schedule a targeted refresh exactly one minute after each account's reset. The app's Burn Rate chart contains local samples and links to Keeper for server-collected history.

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

