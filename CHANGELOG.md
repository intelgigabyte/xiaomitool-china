# Changelog

All notable changes to **XiaomiTool China** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Fixed
- **USB AOA ("No installed apps work with this USB accessory"), Non-Root GMS Phenotype CDM Role Bypass & Overlay Cleanup:**
  - Enabled Android Auto's manifest-disabled `com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl` (`USB_ACCESSORY_ATTACHED` + `START_DUPLEX`), `CarUsbReceiver`, `CarUsbReceiverTPlus`, and wireless startup components via `pm enable --user 0` (plus automatic 15s self-healing in `MilletGuardRunner`), fixing Android's `"No installed apps work with this USB accessory"` dialog and `:5277 -> START_DUPLEX` drops on China ROMs.
  - Added non-root GMS Phenotype flag override injection (`com.google.android.gms.phenotype.FLAG_OVERRIDE --ez commit true` via `FlagOverrideReceiver`) setting `CompanionDeviceManager__integration_enabled=false` when Mainline `PermissionController` blocks `SYSTEM_AUTOMOTIVE_PROJECTION` (`systemOnly="true"`), plus `AudioPolicy__use_single_channel_capture=true`, `UsbBabysitterFeature__handle_accessory_model_android=true`, and `aa4mg` app-validation bypass flags.
  - Unlocked Xiaomi HyperOS custom AppOps `10020` (Show on Lockscreen) and `10021` (`OP_BACKGROUND_START_ACTIVITY` / Background Pop-up) alongside `PROJECT_MEDIA` and `ACTIVATE_VPN` for Android Auto, GMS, and installed HeadUnit receiver apps (`Open Headunit`, `Headunit Reloaded`), and removed unmountable `/data/app` `android` RRO `cmd overlay enable` calls that triggered `OverlayManagerService` `SecurityException: commit failed`.
  - Added 1-tap `.txt` log file export on the live Shizuku/ADB console and live `USB AOA (FirstActivity)`, `BG10021`, and `5277` Head Unit Server telemetry in Step 4.

### Added
- **Bundled Offline Xiaomi microG, Clean-Room AA Role Overlay & Dependency Stubs:**
  - Reverse-engineered `AARoleFix`, `aa4mg`, and `MicroG-Xiaomi` into a 100% non-root `uid=2000` architecture: added `prepareBundledPayloads` Gradle build pipeline that compiles clean-room signed APKs (`xiaomitool-aa-role-overlay.apk`, `xiaomitool-tts-stub.apk`, `xiaomitool-velvet-stub.apk`) from XML sources in `payloads/` via `aapt2` + `apksigner` and bundles SHA-256-verified Apache-2.0 Xiaomi-compatible microG (`app.revanced.android.gms` `v0.3.13.2.250932-hw`) into `assets/payloads/` for 100% offline installation with zero `INSTALL_FAILED_UID_CHANGED` conflict.
  - Added `XiaomiToolStandaloneDaemon` (`:core:server` `app_process` entry point) so Wireless ADB sessions also launch a persistent `uid=2000` Millet/FCM background watchdog even when Shizuku is not installed.
  - Added 1-tap Play Store installer origin re-binding (`pm install -r -d --bypass-low-target-sdk-block -i com.android.vending <on_device_splits>`) for Android Auto, Google Maps, and sideloaded 3rd-party car apps (VietMap, Navitel, Fermata, Waze, Spotify, YouTube Music, Zing MP3).

### Fixed
- **Real-Device HyperOS China Bug Fixes (Verified from Live Hardware Telemetry):**
  - Eliminated `INSTALL_FAILED_UID_CHANGED: Package com.google.android.gms attempting to rejoin <nothing>` by switching microG deployment to Xiaomi-compatible `app.revanced.android.gms` (isolated from stock HyperOS `sharedUserId="com.google.uid.shared"`).
  - Eliminated `cmd package unhide` `PermissionEnforcer` `SecurityException`, guarded `dumpsys greezer IM GMS disable` behind live `mGmsLimitEnabled == true` detection to prevent `Transaction failed on small parcel`, and replaced `pm set-installer` (`Caller does not have same cert as new installer package com.android.vending`) with in-place split re-installation via `pm install -r -d -i com.android.vending`.
  - Fixed `DiagnosticsParser.parseGmsDumpsys` to detect `UPDATED_SYSTEM_APP` + `/priv-app/` in `Hidden system packages:` so Step 2 turns green (`UNBLOCKED` / `ĐÃ MỞ KHÓA`) once `Millet` exemptions and `FCM 5228: CONNECTED` are verified, and widened Step 1 action buttons so Vietnamese labels never truncate.

### Added
- **Non-Root Shizuku Daemon, HyperOS FCM/Greezer Unblocker & microG Suite:**
  - Integrated `dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5` with `XiaomiToolUserService` (`:core:server`, `uid=2000` Binder `UserService` + 128 KB chunked binary installer + background Millet/Greezer FCM Watchdog daemon) unified in `AdbSessionRepository`.
  - Implemented HyperOS China Core Play & FCM unblocking (`Settings.System` `MILLET_NO_RESTRICT_APP` merge, `dumpsys greezer IM GMS disable`, `cmd netpolicy add restrict-background-whitelist`, live `GcmService`/`McsService` port 5228 socket telemetry, and `cn.google.services` detection).
  - Implemented `MicrogReleaseInstaller` (`:core:installer`) to download, verify, install, and configure official `microg/GmsCore` releases (`org.microg.gms` user flavor and `hw` `PlayGearheadService` flavor) via Shizuku or Wireless ADB.
  - Added deep non-root Android Auto interventions in `XiaomiSetupEngine`: `cmd role set-bypassing-role-qualification true` + `SYSTEM_AUTOMOTIVE_PROJECTION` role grant, mutable CN overlay disabling (`cmd overlay disable`), paired car Bluetooth `CompanionDeviceManager` association (`cmd companiondevice associate`), `com.android.vending` installer binding, `User 999` Dual-Apps cleanup, and USB handshake reset.

### Fixed
- **Wireless ADB Pairing & Auto-Connect on HyperOS:**
  - Replaced `libadb-android`'s broken `AdbMdns` (which tested port availability against `127.0.0.1` instead of the active Wi-Fi interface IP and dropped valid Wireless Debugging ports) with a custom `XiaomiAdbMdns` holding `WifiManager.MulticastLock`, serializing `NsdManager.resolveService` calls, normalizing IPv6 `%wlan0` scope suffixes, and verifying `TCP_LISTEN` directly on active local network interfaces.
  - Added fast-path cached endpoint reconnection, post-pairing `adbd` connect retry/backoff, silent background auto-reconnect on app resume, automatic Wi-Fi IPv4 pre-fill in Split-Screen manual mode, and retry actions in `AdbPairingService` notifications.
- **Diagnostics Parsers, State Synchronization & Logical 4-Step Flow:**
  - Scoped `DiagnosticsParser.parseGmsDumpsys` and `parseGrantedPermissions` to `User 0:` so Xiaomi Dual Apps (`User 999: installed=false`) no longer causes false disabled/ungranted readings.
  - Fixed `LocalDeviceInspector` to check `ApplicationInfo.FLAG_INSTALLED` when probing dormant CN ROM system stubs, and updated `SystemPropReader` to read via `/system/bin/getprop` first on `targetSdk = 36`.
  - Synchronized `DeepDiagnosticsReport` live across Control and Diagnostics tabs, restructured Control Center into a logical 4-step pipeline (1. Connect ADB -> 2. Enable Native GMS -> 3. Install & Grant Android Auto -> 4. Car Error 22 Check & CarWith/Bootloader options), improved dynamic Android Auto activity launching, and removed developer-only account-gate text from Settings.

### Added
- **Phase 1 — Foundation, Signing & CI:**
  - Multi-module Android project (`:app`, `:core:adb`, `:core:server`, `:core:installer`, `:core:diagnostics`, `:core:auth`, `:feature:setup`) targeting API 35 (`minSdk 30`), Kotlin 2.0, Jetpack Compose + Material 3, Hilt, DataStore, OkHttp, AIDL.
  - Bilingual English/Vietnamese localization (`values/strings.xml`, `values-vi/strings.xml`, `locales_config.xml`, in-app language picker) with automated unit test enforcing 100% key parity.
  - Light / Dark / Follow system theme and Android 12+ Dynamic Color persisted via DataStore.
  - Account gate architecture stub (`AuthGate`, `AuthRepository`, `NoOpAuthGate`, `BuildConfig.AUTH_REQUIRED=false`).
  - Reproducible release APK signing (PKCS12 RSA-4096, v2+v3) synced between local machine and GitHub Actions Secrets, verified via `apksigner` SHA-256 check.
  - Automated scripts: `scripts/setup-env.ps1`, `scripts/signing-init.ps1`, `scripts/signing-sync.ps1`, `scripts/build.ps1`, `scripts/build.sh`, `scripts/sync.ps1`.
  - GitHub Actions workflows: `.github/workflows/build.yml` and `.github/workflows/release.yml`.
- **UI Modernization (HyperOS / Material 3):**
  - Redesigned Setup Wizard with gradient hero card, animated progress, Settings deep-link quick actions, and interactive 8-step roadmap timeline.
  - Upgraded Device Diagnostics with 2x2 Bento hardware/Wi-Fi/GPS telemetry tiles and live `PackageManager` probe for GMS, GSF, Play Store, and Android Auto.
  - Upgraded Settings with segmented theme selector, language badges, Dynamic Color live swatches, and refined adaptive launcher icon.
- **Core Functional Engine (Real On-Device Wireless ADB, Diagnostics, GMS, Installer & Permissions):**
  - Integrated `libadb-android:3.1.1`, `conscrypt-android:2.5.3`, and `bcpkix-jdk15to18:1.81` with AndroidKeyStore AES-256-GCM encrypted RSA-2048 ADB key persistence.
  - Implemented `AdbPairingService` (Android 11–15 `shortService` + mDNS `_adb-tls-pairing._tcp` + `RemoteInput` pairing notification) plus Split-Screen manual pairing/connect fallback and live ADB shell console.
  - Fixed `LocalDeviceInspector` to include `MATCH_UNINSTALLED_PACKAGES | MATCH_DISABLED_COMPONENTS`, HyperOS/MIUI CN ROM detection (`ro.mi.os.version.name`, `ro.miui.region`, `ro.product.mod_device`), live Developer/USB/Wireless Debugging toggle detection, and Location providers check.
  - Implemented `DeepAdbDiagnosticsEngine` (`pm list packages -s -u`, `dumpsys package`, `GmsCnConfigOverlay` check, `SYSTEM_AUTOMOTIVE_PROJECTION` role probe, honest CN ROM Error 22 feasibility verdict, and Android Share Sheet / clipboard export).
  - Implemented `ApkSessionInstaller` (local APK / `.apkm` / `.apks` / `.xapk` picker + OkHttp URL download, SHA-256 & Google signing cert verification, binary-clean ADB `exec:` upload, and `pm install-create -i com.android.vending` / `install-write` / `install-commit`).
  - Implemented `XiaomiSetupEngine` for Strategy A native GMS enabling, full Android Auto permissions matrix + HyperOS autostart/Doze/Restricted Settings unlock, AA launcher, and reversible rollback.
- **Pro Control Center Overhaul (Android 16/17, Verification Matrix & Branding):**
  - Updated `applicationId` to `com.manhdung.xiaomitool`, upgraded all modules to `compileSdk = 36` / `targetSdk = 36` (AGP `8.10.1`, full Android 11–17 compatibility), and added `Made by Manh Dung` attribution + `LICENSE` copyright.
  - Added real post-execution OS verification parsers (`parseGrantedPermissions`, `parseAppOpAllowed`, `parseDualAppsConflict`) and expanded `DeepAdbDiagnosticsEngine` to verify runtime grants, `ACCESS_RESTRICTED_SETTINGS`, `RUN_ANY_IN_BACKGROUND`, Doze whitelist, Notification Listener, MIUI Autostart (`10008`), Dual Apps conflicts, and Xiaomi CarWith (`com.miui.carlink`).
  - Replaced the step-by-step wizard and "Start Over" button with a 1-tap Control Center dashboard featuring live OS verification status rows, Play Store AA link, Xiaomi CarWith fallback, collapsible advanced local APK installer, and live ADB console.
  - Removed POCO references (China ROM targets Xiaomi & Redmi only), added official `CN=gearhead` cert (`FDB00C43...`) to `ApkSessionInstaller`, updated `docs/RESEARCH.md` with exact AOSP Error 22 evidence, and rewrote `README.md` concisely.
- **Phase 0 — Research & Feasibility Documentation:**
  - `docs/RESEARCH.md` analyzing `sn-00-x/aa4mg`, `Choultion-Rudas/AARoleFix`, `microG`, `Shizuku`, `libadb-android`, and Strategies A/B/C.
  - `docs/PERMISSIONS_MATRIX.md` categorizing all Android Auto permissions by protection level and ADB grantability.
  - `docs/LICENSES.md`, `docs/ROADMAP.md`, and `docs/SIGNING.md`.
