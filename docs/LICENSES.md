# License Compatibility & Third-Party References

**XiaomiTool China License:** [Apache License 2.0](../LICENSE) (`Copyright 2026 Manh Dung`).

Before integrating dependencies or referencing protocol/system designs, licenses were verified directly from each upstream repository:

| Project | Repository | License | Notes & Compatibility with Apache-2.0 |
|---|---|---|---|
| **Shizuku-API** | https://github.com/RikkaApps/Shizuku-API | `MIT` | Integrated (`dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`) for 1-tap `UserService` Binder execution and Millet/FCM daemon watchdog. Fully compatible with Apache-2.0. |
| **Shizuku** | https://github.com/RikkaApps/Shizuku | Source: `Apache-2.0` (with distribution restrictions on Shizuku APKs) | **Do not redistribute Shizuku APKs.** Users install Shizuku directly from official GitHub Releases if desired. |
| **microG GmsCore** | https://github.com/microg/GmsCore | `Apache-2.0` | Fully compatible. Official release APKs (`org.microg.gms-*-user.apk`, `com.google.android.gms-*-hw.apk`, `com.android.vending-*-hw.apk`) are fetched dynamically at runtime from official GitHub Releases and never bundled inside this repo. |
| **libadb-android** | https://github.com/MuntashirAkon/libadb-android | Dual-licensed: `GPL-3.0-or-later` OR `Apache-2.0` (`spake2-android` sub-dependency is LGPL-3.0) | Integrated (`3.1.1`) in `:core:adb` under Apache-2.0 election alongside `org.conscrypt:conscrypt-android:2.5.3` (Apache-2.0) and `org.bouncycastle:bcpkix-jdk15to18:1.81` (MIT-style). |
| **hyperos-fcm-fix** | https://github.com/dingwen07/hyperos-fcm-fix | `GPL-3.0` | **Research reference ONLY — zero code copied** to maintain Apache-2.0 license purity. Public Xiaomi system setting names (`MILLET_NO_RESTRICT_APP`, `dumpsys greezer`) are handled by our clean-room implementation. |
| **aa4mg** | https://github.com/sn-00-x/aa4mg | **No explicit license (`null`)** | **Research reference ONLY — zero code, APKs, or binary blobs copied.** |
| **AARoleFix** | https://github.com/Choultion-Rudas/AARoleFix | **No explicit license (`null`)** | **Research reference ONLY — zero overlay APKs copied.** |

## Proprietary Packages Policy
- Proprietary Google APKs (Google Play Services, Google Services Framework, Google Play Store, Android Auto, Google Maps) are **NEVER** committed to this repository and **NEVER** bundled inside the app's APK.
