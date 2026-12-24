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
- **Phase 0 — Research & Feasibility Documentation:**
  - `docs/RESEARCH.md` analyzing `sn-00-x/aa4mg`, `Choultion-Rudas/AARoleFix`, `microG`, `Shizuku`, `libadb-android`, and Strategies A/B/C.
  - `docs/PERMISSIONS_MATRIX.md` categorizing all Android Auto permissions by protection level and ADB grantability.
  - `docs/LICENSES.md`, `docs/ROADMAP.md`, and `docs/SIGNING.md`.
