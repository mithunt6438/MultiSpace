# MultiSpace

Clean, ad-free dual/multi-space Android app cloner built on Android's official **Work Profile API** (`DevicePolicyManager` + `LauncherApps` + `PackageInstaller`).

## Features
- Isolated Work Profile ("Clone Space") with full data separation
- Works with genuine Play Store apps (WhatsApp, Facebook, Upstox, etc.) with zero repackaging
- One-tap cross-profile cloning (`CloneTriggerActivity` + `FLAG_PARENT_CAN_ACCESS_MANAGED`)
- Direct `DevicePolicyManager.installExistingPackage()` with genuine unmodified split-APK `PackageInstaller` and Play Store fallbacks
- Home-screen pinned shortcuts (`+ Home`)
- App Freeze / Unfreeze inside Clone Space
- Zero ads, zero trackers

## Latest Release
Download `MultiSpace.apk` (`v1.1.0`, `com.multispace.cloner`, `minSdk 26`, `targetSdk 35`) from the **Releases** tab.

## Build
Requires JDK 17 and Android SDK (`platforms/android-35`, `build-tools/36.0.0`): compiles with `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner`.
