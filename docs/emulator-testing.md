# Android emulator testing

This project is an Android app. The connected physical device is a OnePlus CPH2717 running Android 16. Windows cannot run an iOS Simulator, and Android does not provide an exact OnePlus hardware simulator here. The emulator below is the closest local test target currently configured.

## Prerequisites

- Android SDK at `%LOCALAPPDATA%\Android\Sdk`
- Android SDK Platform 35 and Build Tools 35.0.0
- The installed Google Play system image `system-images;android-37.0;google_apis_playstore;x86_64`
- JDK 17 at `C:\Program Files\Java\jdk-17`

Set the environment variables in each PowerShell session before running Gradle:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;" + $env:Path
```

## Create the emulator once

The AVD is named `OnePlus_CPH2717_Sim`. Run this once if it does not exist:

```powershell
$avdmanager = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\avdmanager.bat'
'no' | & $avdmanager create avd `
  -n OnePlus_CPH2717_Sim `
  -k 'system-images;android-37.0;google_apis_playstore;x86_64' `
  --force
```

Check that it exists:

```powershell
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
& $emulator -list-avds
```

## Boot it in T3 Code

Use the Device panel's Android device list and open `OnePlus_CPH2717_Sim`. T3 Code boots the AVD and provides a bound `agent-device` command for UI actions. The device list should show the emulator as booted and non-physical.

For a standalone Android SDK boot, use:

```powershell
& $emulator -avd OnePlus_CPH2717_Sim
```

## Build, install, and launch the app

From the repository root:

```powershell
.\gradlew.bat assembleDebug
```

Install the APK through the bound T3 `agent-device` command, then launch it:

```powershell
$agent = 'C:\Users\Raniel\.t3\userdata\device\targets\<session>\agent-device.cmd'
& $agent install com.cliproxy.monitor '.\app\build\outputs\apk\debug\app-debug.apk'
& $agent open com.cliproxy.monitor --relaunch
```

Replace `<session>` with the path returned by `device_open`. Use the same bound command for screenshots, taps, text entry, and other UI actions.

## Run tests

Run JVM unit tests:

```powershell
.\gradlew.bat testDebugUnitTest
```

With the emulator booted, run Android instrumentation tests:

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

The instrumentation sources compile as part of this command and the test APK is installed on the connected emulator. The current environment has a Gradle 8.11 state-tracking problem in the `connectedDebugAndroidTest` task while hashing its results directory. If that error appears after compilation, the app and test APK have still built successfully; use the emulator for manual UI testing while the Gradle/Android Gradle Plugin compatibility issue is resolved.

The UI test contract and controlled-server scenarios are documented in [testing.md](testing.md).
