# CLIProxy Monitor

CLIProxy Monitor is an Android companion app for a [CLIProxyAPI](https://github.com/router-for-me/CLIProxyAPI) server. It checks server health, reads managed Codex and Antigravity credentials, displays their quota information, and lets the user enable or disable a credential.

The app is intended for personal monitoring over a trusted network such as Tailscale. It does not proxy chat requests or invoke model inference.

## Features

- Configure an HTTP or HTTPS CLIProxyAPI host, port, and management key.
- Check liveness and management authentication with **Save & Test Connection**.
- Show Codex and Antigravity credentials, status, quota windows, and reset times.
- Refresh the dashboard and preserve the last successful snapshot when a later refresh fails.
- Toggle a credential's disabled state through the Management API.
- Keep the management key encrypted with an AES-256-GCM key held by Android Keystore.

## Requirements

- Android SDK Platform 35 and Build Tools 35.0.0.
- JDK 17.
- A CLIProxyAPI server exposing its v8 management endpoints.
- An Android device or emulator with network access to that server.

## Build and install

The repository includes the Gradle wrapper. From PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

Install the resulting `app\build\outputs\apk\debug\app-debug.apk` with Android platform tools, or copy it to a device and open it. Open the app, enter the server address, port (default `8317`), scheme, and management key, then select **Save & Test Connection**.

See [Build and install](docs/apk-build.md) for release signing and APK verification.

## Development checks

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
```

The instrumentation command requires a running emulator or connected device. See [Testing](docs/testing.md) for the controlled-server contract and [Emulator testing](docs/emulator-testing.md) for the device workflow.

## Project map

| Path | Responsibility |
| --- | --- |
| `app/src/main/java/com/cliproxy/monitor/MainActivity.kt` | Compose activity and application dependency wiring entry point |
| `app/src/main/java/com/cliproxy/monitor/connection` | Connection validation, persistence, and connection-test state |
| `app/src/main/java/com/cliproxy/monitor/network` | OkHttp calls and response parsing for CLIProxyAPI |
| `app/src/main/java/com/cliproxy/monitor/overview` | Dashboard state, quota models, and cached successful snapshots |
| `app/src/main/java/com/cliproxy/monitor/ui` | Material 3 shell, Connection screen, and Dashboard screen |
| `app/src/test` | JVM unit tests for controllers, parsers, and API clients |
| `app/src/androidTest` | On-device behavior tests using a controlled HTTP server |

Read [Architecture](docs/architecture.md) for the runtime flow and storage boundaries.

## Documentation

- [Application behavior](docs/app-behavior.md)
- [CLIProxyAPI request research](docs/research/cliproxyapi-api.md)
- [Testing contract](docs/testing.md)
- [Build and release signing](docs/apk-build.md)

