# Roadmap & Architecture Notes

## Phased Delivery Plan

| Phase | Scope | Acceptance Criteria | Status |
|---|---|---|---|
| **Phase 0** | Toolchain setup, repo init, primary-source analysis of `aa4mg`/`AARoleFix`/`Shizuku`/`microG`/`libadb-android`, `RESEARCH.md`, `PERMISSIONS_MATRIX.md`, `LICENSES.md` | Docs pushed; explicit list of possible vs. impossible without root | Complete (initial baseline; updated as real-device tests run) |
| **Phase 1** | Multi-module Compose skeleton, EN/VI bilingual + parity test, Light/Dark/Dynamic theme, keystore + GitHub Secrets sync, `build.yml`, `release.yml`, local scripts | `build.ps1` produces verified signed APK; CI green; local cert SHA-256 == CI cert SHA-256 | Complete |
| **Phase 2** | In-app Wireless Debugging pairing (mDNS `_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp`, SPAKE2 TLS, RemoteInput notification) + ADB shell execution | On real Xiaomi CN device: enter 6-digit code -> `id` returns `uid=2000(shell)` | Next |
| **Phase 3** | Device diagnostics & report screen (CN/Global ROM, hidden GMS status, Xiaomi Security Settings / Install via USB toggles, GPS status) | Accurately detects ROM, GMS state, Xiaomi toggles; exports shareable report | Pending |
| **Phase 4** | Shizuku-style shell-uid (`app_process`) helper server + AIDL IPC (`IXiaomiToolService`) | App invokes Binder API; detects server death automatically | Pending |
| **Phase 5** | Enable/update native GMS (Strategy A) or experimental microG flow (Strategy B) | Packages installed/enabled with SHA-256 + Google cert digest verification | Pending |
| **Phase 6** | Install Android Auto (split APKs) + apply `PERMISSIONS_MATRIX.md` via ADB shell | AA launches without crashing; matrix updated with real-device logs | Pending |
| **Phase 7** | GPS / Fused Location verification & optional transparent mock-location GNSS relay | AA receives reliable location fixes; GPS diagnostics UI verified | Pending |
| **Phase 8** | Real car head unit or Android Auto Desktop Head Unit (DHU) USB/AOA testing | Successful projection session or documented hard OS blockers with logcat proof | Pending |
| **Phase 9** | UX polish, full uninstall/rollback engine, release `v1.0.0` | GitHub Release with signed APK + `.sha256` + changelog | Pending |

## Future Account Feature (Deferred)

Account sign-in is **not enabled now** (`BuildConfig.AUTH_REQUIRED = false`, `NoOpAuthGate` always allows entry into the main app).

### Architectural Constraint for Future Auth
- **Do NOT depend on Firebase Auth or Google Sign-In** as a hard requirement:
  1. Target devices are Chinese-ROM Xiaomi phones that initially lack active GMS.
  2. Google authentication endpoints are blocked in mainland China and unreliable without a VPN.
- **Recommended direction when enabled later:** A lightweight self-hosted backend (e.g., OIDC / email+OTP / token API hosted on an endpoint reachable cleanly from both Vietnam and China) wired into `:core:auth` by replacing `NoOpAuthRepository` and `NoOpAuthGate` and flipping `BuildConfig.AUTH_REQUIRED = true`.
