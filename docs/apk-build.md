# Reproducible Signed APK Build

This document describes how to build debug and signed release APKs for **CLIProxy Monitor**.

## Prerequisites

- **JDK 17** (`JAVA_HOME` pointing to JDK 17, e.g. `C:\Program Files\Java\jdk-17`)
- **Android SDK** (`ANDROID_HOME` pointing to the Android SDK root, e.g. `%LOCALAPPDATA%\Android\Sdk`) with Android Platform 35 and Build Tools `35.0.0`
- Gradle Wrapper (`./gradlew` / `.\gradlew.bat`, Gradle `8.11.1`)

Set the environment variables in PowerShell before running Gradle commands:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
```

## Signing Configuration

`app/build.gradle.kts` configures `signingConfigs.release` with the following precedence (no secrets are committed to Git):

1. **`keystore.properties` in the repository root** (gitignored):
   ```properties
   storeFile=path/to/release.jks
   storePassword=your-store-password
   keyAlias=your-key-alias
   keyPassword=your-key-password
   ```
   Relative `storeFile` paths are resolved from the repository root.

2. **Environment variables** (used when `keystore.properties` is absent or incomplete and all four variables are set):
   - `CLIPROXY_KEYSTORE_PATH`
   - `CLIPROXY_KEYSTORE_PASSWORD`
   - `CLIPROXY_KEY_ALIAS`
   - `CLIPROXY_KEY_PASSWORD`

3. **Automatic local signing keystore** (fallback when neither `keystore.properties` nor environment variables are provided):
   - The `ensureLocalReleaseKeystore` task generates a 2048-bit RSA JKS keystore at `app/build/signing/local-release.jks` using `$JAVA_HOME/bin/keytool` before `validateSigningRelease` and `packageRelease` run.
   - Because it lives under `app/build/`, it is excluded from Git and recreated automatically after a clean build.

## Build Commands

Run unit tests:

```powershell
.\gradlew.bat testDebugUnitTest
```

Build the debug APK (`app/build/outputs/apk/debug/app-debug.apk`):

```powershell
.\gradlew.bat assembleDebug
```

Build the signed release APK (`app/build/outputs/apk/release/app-release.apk`):

```powershell
.\gradlew.bat assembleRelease
```

## Verify the Release APK Signature

Verify the signed release APK with Android SDK `apksigner`:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\35.0.0\apksigner.bat" verify --verbose app/build/outputs/apk/release/app-release.apk
```
