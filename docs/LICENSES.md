# License Compatibility & Third-Party References

**XiaomiTool China License:** [Apache License 2.0](../LICENSE) (`Copyright 2026 Manh Dung`).

Before integrating dependencies or referencing protocol/system designs, licenses were verified directly from each upstream repository:

| Project | Repository | License | Notes & Compatibility with Apache-2.0 |
|---|---|---|---|
| **Shizuku-API** | https://github.com/RikkaApps/Shizuku-API | `MIT` | Integrated (`dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`) for 1-tap `UserService` Binder execution and Millet/FCM daemon watchdog. Fully compatible with Apache-2.0. |
| **Shizuku** | https://github.com/RikkaApps/Shizuku | Source: `Apache-2.0` (with distribution restrictions on Shizuku APKs) | **Do not redistribute Shizuku APKs.** Users install Shizuku directly from official GitHub Releases if desired. |
| **microG GmsCore** | https://github.com/microg/GmsCore | `Apache-2.0` | Fully compatible. Official releases may be fetched at runtime from GitHub Releases and are never committed as binary files in Git. |
| **ReVanced GmsCore (Xiaomi-compatible microG)** | https://github.com/ReVanced/GmsCore | `Apache-2.0` | Fully compatible (`Apache-2.0`). Official release `app.revanced.android.gms-250932004-hw-signed.apk` (`v0.3.13.2.250932`, SHA-256 `5445f21438c50c947ecf1d33f4357b2a640bfd77278631c6b9e859c0c14001e1`) is cached outside the repository at build time and bundled into the built APK's `assets/payloads/microg-xiaomi-gmscore.apk` so XiaomiTool China installs Xiaomi-compatible microG 100% offline with zero `INSTALL_FAILED_UID_CHANGED` conflict. |
| **libadb-android** | https://github.com/MuntashirAkon/libadb-android | Dual-licensed: `GPL-3.0-or-later` OR `Apache-2.0` (`spake2-android` sub-dependency is LGPL-3.0) | Integrated (`3.1.1`) in `:core:adb` under Apache-2.0 election alongside `org.conscrypt:conscrypt-android:2.5.3` (Apache-2.0) and `org.bouncycastle:bcpkix-jdk15to18:1.81` (MIT-style). |
| **hyperos-fcm-fix** | https://github.com/dingwen07/hyperos-fcm-fix | `GPL-3.0` | **Research reference ONLY — zero code copied** to maintain Apache-2.0 license purity. Public Xiaomi system setting names (`MILLET_NO_RESTRICT_APP`, `dumpsys greezer`) are handled by our clean-room implementation. |
| **MicroG-Xiaomi** | https://github.com/Chokage/MicroG-Xiaomi | **No explicit license (`null`)** | **Research reference ONLY — zero files copied.** Binary inspection via `aapt2` confirmed its Xiaomi coexistence technique relies on the `Apache-2.0` `app.revanced.android.gms` package namespace (`ReVanced/GmsCore`). |
| **aa4mg** | https://github.com/sn-00-x/aa4mg | **No explicit license (`null`)** | **Research reference ONLY — zero code, APKs, or binary blobs copied.** Our `payloads/aa-role-overlay`, `payloads/tts-stub`, and `payloads/velvet-stub` XML sources are authored from scratch in clean-room XML and compiled during Gradle build via Android SDK `aapt2`. |
| **AARoleFix** | https://github.com/Choultion-Rudas/AARoleFix | **No explicit license (`null`)** | **Research reference ONLY — zero overlay APKs copied.** Clean-room RRO XML is authored under `payloads/aa-role-overlay/`. |

## Proprietary Packages Policy
- Proprietary Google APKs (Google Play Services, Google Services Framework, Google Play Store, Android Auto, Google Maps) are **NEVER** committed to this repository and **NEVER** bundled inside the app's APK.
