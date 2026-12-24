# Changelog

All notable changes to **XiaomiTool China** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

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
- **Phase 0 — Research & Feasibility Documentation:**
  - `docs/RESEARCH.md` analyzing `sn-00-x/aa4mg`, `Choultion-Rudas/AARoleFix`, `microG`, `Shizuku`, `libadb-android`, and Strategies A/B/C.
  - `docs/PERMISSIONS_MATRIX.md` categorizing all Android Auto permissions by protection level and ADB grantability.
  - `docs/LICENSES.md`, `docs/ROADMAP.md`, and `docs/SIGNING.md`.
