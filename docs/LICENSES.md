# License Compatibility & Third-Party References

**XiaomiTool China License:** [Apache License 2.0](../LICENSE).

Before reusing code or protocol designs from reference repositories, their licenses were verified directly via GitHub metadata and repository files:

| Project | Repository | License | Notes & Compatibility with Apache-2.0 |
|---|---|---|---|
| **microG GmsCore** | https://github.com/microg/GmsCore | `Apache-2.0` | Fully compatible. Referenced for GMS/location/car service architecture; optional runtime APK download only (never bundled). |
| **Shizuku** | https://github.com/RikkaApps/Shizuku | Source files: `Apache-2.0` (with distribution restrictions on unmodified/modified Shizuku APKs in README) | **Do not redistribute Shizuku APKs.** Reference architectural patterns (`app_process` + Binder + `RemoteInput` pairing) cleanly in our own original implementation. `Shizuku-API` is MIT. |
| **libadb-android** | https://github.com/MuntashirAkon/libadb-android | Dual-licensed: `GPL-3.0-or-later` OR `Apache-2.0` (`spake2-android` sub-dependency is LGPL-3.0) | Integrated (`3.1.1`) in `:core:adb` under Apache-2.0 election alongside `org.conscrypt:conscrypt-android:2.5.3` (Apache-2.0) and `org.bouncycastle:bcpkix-jdk15to18:1.81` (MIT-style). |
| **aa4mg** | https://github.com/sn-00-x/aa4mg | **No explicit license (`null`)** | **Research reference ONLY — do NOT copy code, APKs, or binary blobs (`phenotype.db`, stubs, overlays).** |
| **AARoleFix** | https://github.com/Choultion-Rudas/AARoleFix | **No explicit license (`null`)** | **Research reference ONLY — do NOT copy overlay APKs.** |
| **sn-00-x/android-auto** | https://github.com/sn-00-x/android-auto | **No explicit license (`null`)** | **Research reference ONLY.** |

## Proprietary Packages Policy
- Proprietary Google APKs (Google Play Services, Google Services Framework, Google Play Store, Android Auto, Google Maps) are **NEVER** committed to this repository and **NEVER** bundled inside the app's APK.
- Where required at runtime (Phases 5–6), packages are fetched from configurable external sources and verified strictly by SHA-256 checksum and Google's official signing certificate digest.
