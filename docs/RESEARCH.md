# Technical Research & Feasibility Analysis (Phase 0)

**Target devices:** Xiaomi / Redmi running **MIUI 14 / HyperOS 1–3 China ROM (CN)**, Android 11–17 (API 30–36+), **bootloader locked, no root**, using only legitimate **ADB shell privileges (`uid=2000`)**.

> **Engineering honesty rule:** Every barrier below is separated into what **is possible via ADB shell**, what **is strictly impossible without root/system partition modification**, and the **minimum viable workaround or fallback** to test on real hardware.

---

## 1. Why Android Auto Fails on Xiaomi China ROMs

1. **Dormant or Stripped Google Mobile Services (GMS):**
   - Most Xiaomi CN ROMs ship `com.google.android.gms`, `com.google.android.gsf`, and related framework pieces in `/product/priv-app` or `/system_ext/priv-app` as disabled/hidden system packages controlled by the **"Basic Google Services" (基础谷歌服务)** toggle.
   - However, CN ROMs intentionally omit the Android Auto stub (`AndroidAutoStubPrebuilt`), the `privapp-permissions` XML allowlist for `com.google.android.projection.gearhead`, and the Global role overlay definitions.

2. **Missing `signature|privileged` Permissions:**
   - On certified GMS devices, Android Auto (`com.google.android.projection.gearhead`) lives in `/product/priv-app/` (or `/system/priv-app/`) and receives `signature|privileged` permissions via `/product/etc/permissions/privapp-permissions-*.xml` (e.g., `CONTROL_INCALL_EXPERIENCE`, `MANAGE_USB`, `BLUETOOTH_PRIVILEGED`, `READ_PRIVILEGED_PHONE_STATE`, `MODIFY_AUDIO_ROUTING`, `ADD_TRUSTED_DISPLAY`, `ADD_ALWAYS_UNLOCKED_DISPLAY`, `CREATE_VIRTUAL_DEVICE`, `ENTER_CAR_MODE_PRIORITIZED`, `TOGGLE_AUTOMOTIVE_PROJECTION`, `REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`).
   - **Hard Android security boundary:** `adb shell` (`uid=2000`, `shell`) **cannot** write to `/system`, `/product`, `/system_ext`, or `/vendor`, and **`pm grant` cannot grant `signature` or `privileged` permissions** (unless a permission also carries the `development` flag, like `WRITE_SECURE_SETTINGS` or `DUMP`).

3. **Xiaomi CN ROM `GmsCnConfigOverlay.apk` Missing Automotive Role (Critical Discovery):**
   - Analysis of [`Choultion-Rudas/AARoleFix`](https://github.com/Choultion-Rudas/AARoleFix) reveals a Xiaomi CN-ROM-specific failure mode beyond standard AOSP:
     - Android Auto crashes or silently ignores USB projection because it cannot acquire `android.permission.REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`.
     - On Android 12–15, this permission is granted via the `android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION` role managed by `RoleManager`.
     - Xiaomi's CN overlay (`/system/product/overlay/GmsCnConfigOverlay.apk`) strips out the role/default-package resource (`config_defaultAutomotiveProjection`) that Global ROMs ship in `GmsConfigOverlayCommon.apk`.
   - **What must be tested on a real device (Phase 3/6):** Whether `cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION com.google.android.projection.gearhead` succeeds under `uid=2000`, or is rejected by `RoleManagerService` because `com.google.android.projection.gearhead` is not a system app / does not satisfy the `SYSTEM_AUTOMOTIVE_PROJECTION` role qualification (which requires `signature|privileged` or matching overlay resource).

4. **microG Signature Spoofing Limitation:**
   - `microG GmsCore` needs OS-level signature spoofing (`FAKE_PACKAGE_SIGNATURE`) to impersonate Google's signing certificate (`38918a453d07199354f8b19af05ec65a2ced5788` / SHA-256 `f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83`).
   - Stock HyperOS CN ROMs do **not** implement signature spoofing, and without root/unlocked bootloader we cannot install LSPosed/Xposed framework.

5. **Xiaomi MIUI/HyperOS Shell & Background Restrictions:**
   - **`USB debugging (Security settings)`:** Without this toggle (which requires Mi Account sign-in and usually an active SIM card), Xiaomi's `PackageManagerService` / `InputManagerService` throws `SecurityException` on `pm grant`, `appops`, and input injection even from `uid=2000`.
   - **`Install via USB`:** Blocks `pm install` over ADB unless explicitly enabled.
   - **Aggressive background killing:** Autostart (`AUTO_START` MIUI app-op), MIUI Battery Saver, and "MIUI Optimization" kill background helper processes and Android Auto projection services.
   - **Wireless Debugging volatility:** Turning off Wi-Fi, switching SSIDs, or rebooting disables Wireless Debugging and terminates any `app_process` shell server.

6. **GPS / Location Services:**
   - Hardware GNSS (GPS/BeiDou/GLONASS/Galileo) works natively on CN hardware.
   - Android Auto relies on GMS **Fused Location Provider (FLP)**; CN ROMs lack Google's Network Location Provider (NLP) unless GMS is active (and Google NLP endpoints are blocked inside mainland China without VPN).

---

## 2. Primary-Source Analysis of `sn-00-x/aa4mg` (Root vs. No-Root Mapping)

We inspected the full repository tree, `customize.sh`, `uninstall.sh`, `README.md`, and `system/product/etc/permissions/com.google.android.projection.gearhead.xml` of [`sn-00-x/aa4mg`](https://github.com/sn-00-x/aa4mg), alongside [`Choultion-Rudas/AARoleFix`](https://github.com/Choultion-Rudas/AARoleFix) and [`sn-00-x/android-auto`](https://github.com/sn-00-x/android-auto).

| # | What `aa4mg` / `AARoleFix` Does (Root / Magisk) | Target Path / Action | Possible via ADB Shell (`uid=2000`)? | Honest Assessment & Alternative |
|---|---|---|---|---|
| 1 | Mount `AndroidAutoStubPrebuilt.apk` as a privileged system app | `/system/product/priv-app/AndroidAutoStubPrebuilt/` | **NO (Impossible without root)** | `/system`/`/product` is dm-verity protected read-only. User-level `pm install` installs to `/data/app` without `FLAG_SYSTEM` or `FLAG_PRIVILEGED`. |
| 2 | Mount `com.google.android.projection.gearhead.xml` (65 permissions) | `/system/product/etc/permissions/` | **NO (Impossible without root)** | ADB shell can grant `runtime` (`dangerous`), `development`, and `appop` permissions via `pm grant` / `appops set`, **NOT** `signature\|privileged` permissions. See `docs/PERMISSIONS_MATRIX.md`. |
| 3 | Mount `AndroidAutoOverlay.apk` & replace `GmsCnConfigOverlay.apk` (`AARoleFix`) | `/system/product/overlay/` | **NO (Impossible without root)** | RRO overlays require system/vendor signing or `cmd overlay` on already-installed overlays. Must test `cmd role add-role-holder` directly on real CN ROM; if rejected, this is a hard OS blocker for native AA USB projection on Android 13–15. |
| 4 | Install dependency stubs (`Maps`, `GoogleTTS`, `Velvet`) | `/system/product/app/` & `priv-app/` | **YES (as user apps)** | Real Google Maps, Google Speech Services, and Google App (or SolidHal stubs) can be installed to `/data/app` via `pm install`. Signature checks by AA require official Google-signed Maps (`f0fd6c5b...`). |
| 5 | Install Android Auto as if installed by Google Play Store | Aurora Root installer / `pm install -i com.android.vending` | **YES (Possible via ADB!)** | `pm install-create -i com.android.vending` (or `pm install -i com.android.vending`) works from `uid=2000` on Android 11–15! Same for 3rd-party AA media/nav apps. |
| 6 | Inject pre-patched `phenotype.db` & `com.google.android.projection.gearhead.pb` | `/data/data/com.google.android.gms/databases/` & `/data/data/com.google.android.projection.gearhead/files/` | **NO (Impossible without root)** | App private `/data/data/<pkg>` directories are SELinux-isolated from `uid=2000` for non-debuggable apps. Not required when real native GMS (Strategy A) syncs Phenotype flags online. |
| 7 | Enable `XLauncherUnlocked` LSPosed module | Zygisk + LSPosed | **NO (Impossible without root)** | LSPatch can inject Xposed modules into a repackaged APK, **but changing AA's signature breaks head-unit/GMS signature checks** (see `sn-00-x/android-auto` cert requirements). Marked experimental only; `pm install -i com.android.vending` is the clean rootless path for 3rd-party apps. |
| 8 | Grant runtime permissions, notification listener, restricted settings, battery whitelist | Settings UI / Magisk | **YES (Possible via ADB!)** | `pm grant`, `cmd notification allow_listener`, `appops set ... ACCESS_RESTRICTED_SETTINGS allow`, `dumpsys deviceidle whitelist +pkg`, `cmd appops set ... RUN_ANY_IN_BACKGROUND allow`. |

### Additional Key Findings from `sn-00-x/android-auto` (Exact AOSP Proof for Error 22)
Inspection of the actual AOSP patches in `sn-00-x/grapheneos-platform_frameworks_base` (commit `5a6e0f90`) and `sn-00-x/grapheneos-platform_packages_modules_Permission` (commit `7eb8ea62`) proves **precisely why** Error 22 happens on locked Xiaomi/Redmi China ROMs:
1. `PermissionController/res/xml/roles.xml` defines `android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION` with **`systemOnly="true"`**.
2. `frameworks/base/core/res/res/values/config.xml` must declare:
   - `config_systemAutomotiveProjection` = `com.google.android.projection.gearhead:fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf`
   - `config_companionDevicePackages` + `config_companionDeviceCerts` matching Google's official `CN=gearhead` cert (`FDB00C43DBDE8B51CB312AA81D3B5FA17713ADB94B28F598D77F8EB89DACEEDF`).
3. `PermissionManagerServiceImpl.java` inside `system_server` (uid 1000) enforces these 11 `signature|privileged` permissions:
   `INTERNAL_SYSTEM_WINDOW`, `MANAGE_COMPANION_DEVICES`, `MANAGE_USB`, `MODIFY_AUDIO_ROUTING`, `READ_PRIVILEGED_PHONE_STATE`, `REQUEST_COMPANION_SELF_MANAGED`, `BLUETOOTH_PRIVILEGED`, `LOCAL_MAC_ADDRESS`, `CONTROL_INCALL_EXPERIENCE`, `COMPANION_APPROVE_WIFI_CONNECTIONS`, `START_ACTIVITIES_FROM_BACKGROUND`.
4. **Why patching/re-signing `gearhead.apk` (smali / LSPatch) cannot fix Error 22 without root:**
   - Re-signing replaces Google's certificate (`FDB00C43...`), breaking signature checks with native GMS and car head units.
   - Even if internal APK UI flags (`FLAG_SYSTEM`) are spoofed inside the app process, **`system_server` still enforces `systemOnly="true"` and all 11 `signature|privileged` permissions outside the APK**.
   - On Android 11–17, ADB (`uid=2000`) has zero write access to read-only `dm-verity` partitions (`/system`, `/product`, `/product/overlay/GmsCnConfigOverlay.apk`).

---

## 3. Evaluation of Technical Strategies (A, B, C)

### Strategy A — Enable & Update Native Pre-Installed GMS (PRIMARY / RECOMMENDED)
- **How it works:** Detect dormant `com.google.android.gms` / `com.google.android.gsf` already present in `/product/priv-app` or `/system_ext/priv-app` (`pm list packages -s -u`, `dumpsys package com.google.android.gms` showing `SYSTEM` + `PRIVILEGED`).
- Enable via HyperOS "Basic Google Services" toggle (deep link) + `pm enable` / `cmd package install-existing --user 0`, then update GMS/Play Store with official Google-signed APKs via `pm install` (preserving `SYSTEM|PRIVILEGED` flags and real Google signature!).
- **Pros:** Real Google signature, real privileged GMS (`FusedLocationProvider`, Google account auth, Phenotype sync, Play Services car APIs). Zero signature spoofing needed.
- **Known Risk / Blocker to Verify on Real Hardware:** Even with privileged GMS active, `com.google.android.projection.gearhead` itself is still a **user app** on CN ROMs (unless Xiaomi already ships a hidden AA stub — Diagnostics in Phase 3 will check `pm list packages -s -u | grep gearhead`!). If `gearhead` is NOT a pre-installed stub, Android 13–15 may still reject `REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`, `MANAGE_USB`, `ADD_TRUSTED_DISPLAY`, or `CAPTURE_AUDIO_OUTPUT`.
- **Verdict:** **Best and most viable rootless path; always check first.**

### Strategy B — User-Level microG (EXPERIMENTAL / FALLBACK)
- **How it works:** Install `microG GmsCore`, `GsfProxy`, and `Companion` as user apps via `pm install` on devices where Strategy A is completely absent.
- **Why it is severely limited without root on HyperOS CN:**
  1. HyperOS CN has **no signature spoofing**, so Android Auto's caller-signature verification against `com.google.android.gms` rejects microG.
  2. microG itself runs without `SYSTEM|PRIVILEGED` permissions.
  3. LSPatch repackaging breaks Google's own certificate checks between AA, Maps, and head units.
- **Verdict:** **Low probability of full head-unit projection without root.** Documented honestly and kept strictly as an experimental fallback only if native GMS is physically absent from `/system` & `/product`.

### Strategy C — Shizuku-Style Persistent Shell-UID Helper Server (`app_process` + AIDL)
- **How it works (referencing `RikkaApps/Shizuku`):**
  1. Pair Wireless Debugging on-device using mDNS (`_adb-tls-pairing._tcp`, `_adb-tls-connect._tcp`) + SPAKE2 TLS handshake (`libadb-android` pattern) + `RemoteInput` notification so the user never leaves the Android pairing dialog.
  2. Start a lightweight Java process via `app_process` under `uid=2000(shell)`.
  3. Hand a Binder (`IXiaomiToolService`) back to the main app, authenticating the caller by UID + APK signing certificate digest.
- **Role in XiaomiTool China:** Complements Strategy A (not a replacement for `/system` root). Automates permission re-grants after AA updates, `appops` maintenance, MIUI autostart/battery whitelisting, diagnostics polling, and optional GNSS-to-Mock-Location relay.
- **Persistence note:** `pm grant`, `appops`, `deviceidle whitelist`, and `pm enable` **persist across reboots**; the helper server only needs re-starting after a reboot when runtime monitoring or re-applying settings is needed.

---

## 4. Summary: Possible vs. Impossible Without Root

### Confirmed Possible with ADB Shell (`uid=2000`)
- On-device Wireless Debugging pairing (mDNS + SPAKE2 + `RemoteInput` notification) and running shell commands as `uid=2000`.
- Detecting CN vs. Global ROM, HyperOS version, hidden GMS/GSF/Gearhead packages, and Xiaomi security toggle state.
- Enabling/unhiding pre-installed privileged `com.google.android.gms` and `com.google.android.gsf` and updating them with official Google-signed APKs.
- Installing split APKs via `pm install-create -i com.android.vending` / `install-write` / `install-commit` (including `--bypass-low-target-sdk-block` if needed).
- Granting all `dangerous` runtime permissions, `development`-flagged permissions (`WRITE_SECURE_SETTINGS`, `DUMP`, `READ_LOGS`), `appops` (`ACCESS_RESTRICTED_SETTINGS`, `SYSTEM_ALERT_WINDOW`, `WRITE_SETTINGS`, `RUN_ANY_IN_BACKGROUND`, `MOCK_LOCATION`), Notification Listener access, and Doze battery whitelist.
- Capturing `logcat` / `dumpsys` diagnostics and cleanly rolling back every user-level change.

### Confirmed Impossible Without Root / Unlocked Bootloader
- Installing an APK into `/system/priv-app` or `/product/priv-app` (granting `FLAG_SYSTEM` / `FLAG_PRIVILEGED`).
- Writing `/system/product/etc/permissions/com.google.android.projection.gearhead.xml`.
- Replacing `/system/product/overlay/GmsCnConfigOverlay.apk` (`AARoleFix`).
- Granting pure `signature|privileged` permissions (e.g., `CONTROL_INCALL_EXPERIENCE`, `MANAGE_USB`, `BLUETOOTH_PRIVILEGED`, `CAPTURE_AUDIO_OUTPUT`, `ADD_TRUSTED_DISPLAY`, `CREATE_VIRTUAL_DEVICE`, `MODIFY_AUDIO_ROUTING`) to a user-installed app.
- Writing directly into another non-debuggable app's `/data/data/<pkg>/` (`phenotype.db`).
- Enabling OS-level signature spoofing for microG or installing system-wide Zygisk/LSPosed modules.

### Open Empirical Questions (To Verify on Real Xiaomi CN Hardware in Phases 3, 6 & 8)
1. Does the user's specific HyperOS CN ROM already include a hidden `com.google.android.projection.gearhead` stub in `/product/priv-app`, or only `com.google.android.gms` / `com.google.android.gsf`?
2. Does `cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION com.google.android.projection.gearhead` succeed via ADB shell on HyperOS 1/2 CN, or fail with `SecurityException` / role-ineligible error?
3. When Strategy A is enabled and all ADB-grantable permissions are applied, how far does Android Auto get with **Desktop Head Unit (DHU)** and a **real car head unit** (launch settings only, UI projection with missing call/audio controls, or hard block on USB AOA / `REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`)?
4. If full native USB Android Auto projection proves strictly blocked by **Communication Error 22 ("Android Auto must be pre-installed")** due to missing `/system/priv-app` + `GmsCnConfigOverlay` on locked-bootloader CN ROMs, the honest minimum viable alternatives to present to the user are:
   - Unlocking bootloader → flashing **Xiaomi.eu / Global / EEA ROM** (includes native system-level AA + `GmsConfigOverlayCommon.apk`), OR Magisk/KernelSU + `aa4mg` + `AARoleFix`, OR
   - Using Xiaomi's native **CarWith** (Baidu CarLife / ICCOA Carlink) + Carlinkit/bridge adapter if the bootloader must remain permanently locked.

---

## 5. Deep Non-Root Interventions Added (HyperOS FCM/Greezer, Shizuku Daemon, microG & Shell Permissions)

1. **HyperOS China Greezer / Millet / PowerKeeper Freeze on Core Play & FCM:**
   - On Xiaomi China ROMs (`/system/etc/permissions/services.cn.google.xml` declaring `cn.google.services`), standard AOSP `dumpsys deviceidle whitelist` does **not** prevent Xiaomi's cgroup freezer (`Greezer` + `Millet`) from freezing `com.google.android.gms` and dropping FCM TCP port `5228` (`ERR_IO_FIN`).
   - The decisive package-level exemption read by `Greezer` is `Settings.System` **`MILLET_NO_RESTRICT_APP`** (comma-separated package list), paired with runtime `dumpsys greezer IM GMS disable` (`mGmsLimitEnabled = false`) and `cmd netpolicy add restrict-background-whitelist <uid>`.
   - Because `PowerKeeper` periodically rewrites `MILLET_NO_RESTRICT_APP`, our Shizuku `UserService` daemon (`XiaomiToolUserService`, `uid=2000`) runs a background watchdog every 15 seconds to preserve and restore GMS, Play Store, microG, Google Maps, and Android Auto without clobbering user entries.

2. **AOSP `com.android.shell` (`uid=2000`) Privileged Capabilities Used Without Root:**
   - From `frameworks/base/packages/Shell/AndroidManifest.xml`, `uid=2000` (Shizuku & Wireless ADB) holds:
     - `android.permission.BYPASS_ROLE_QUALIFICATION` + `android.permission.MANAGE_ROLE_HOLDERS`: allows running `cmd role set-bypassing-role-qualification true` prior to `cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION com.google.android.projection.gearhead`. (Note: in newer Mainline `PermissionController` builds, `Role.java` checks `mAllowBypassingQualification`; we execute the sequence empirically and verify `get-role-holders` live).
     - `android.permission.CHANGE_OVERLAY_PACKAGES`: allows disabling mutable China restriction RROs via `cmd overlay disable --user 0 <overlayPkg>`.
     - `android.permission.MANAGE_COMPANION_DEVICES` + `android.permission.REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`: allows binding Android Auto directly to the user's paired car Bluetooth MAC via `cmd companiondevice associate 0 com.google.android.projection.gearhead <MAC> android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION false`.

3. **Bundled Offline Xiaomi microG (`app.revanced.android.gms`) & Real-Hardware Non-Root Fixes (`AARoleFix` + `aa4mg` + `MicroG-Xiaomi`):**
   - **Why `com.google.android.gms` microG throws `INSTALL_FAILED_UID_CHANGED` on Xiaomi CN ROMs:** Stock HyperOS registers `com.google.android.gms` in `/data/system/packages.xml` with `sharedUserId="com.google.uid.shared"`. Installing upstream `com.google.android.gms-*-hw.apk` (which omits `sharedUserId`) fails with `INSTALL_FAILED_UID_CHANGED: Package com.google.android.gms attempting to rejoin <nothing>`. Reverse-engineering `Chokage/MicroG-Xiaomi` confirmed that Xiaomi coexistence uses the Apache-2.0 `app.revanced.android.gms` package namespace (`ReVanced/GmsCore`), which has its own isolated UID and zero `sharedUserId` or Google RSA signature collision. We bundle `app.revanced.android.gms-250932004-hw-signed.apk` offline inside `assets/payloads/microg-xiaomi-gmscore.apk`.
   - **Why `pm set-installer` fails & how `uid=2000` legitimately rebinds `com.android.vending`:** AOSP `PackageManagerService.setInstallerPackageName()` requires the caller's signing certificate to match `com.android.vending`. Instead, reading all on-device split paths via `pm path <pkg>` and running `pm install -r -d --bypass-low-target-sdk-block -i com.android.vending /data/app/.../base.apk ...` re-installs the existing APKs in-place while preserving app data and setting `installerPackageName=com.android.vending` (unlocking both Android Auto and sideloaded 3rd-party car apps like VietMap, Navitel, Fermata, Waze, and Zing MP3).
   - **Clean-room RRO Overlay & Dependency Stubs (`payloads/`):** Reverse-engineering `AARoleFix` (`GmsCnConfigOverlay.apk`) and `aa4mg` (`AndroidAutoOverlay.apk`, `GoogleTTS`, `Velvet`) showed three resource/package requirements: (1) `config_systemAutomotiveProjection` + `config_defaultListenerAccessPackages` + Fused Location provider arrays, and (2) presence of `com.google.android.tts` and `com.google.android.googlequicksearchbox` packages. Because `OverlayManagerService` blocks `cmd overlay fabricate` for `SHELL_UID`, we compile clean-room signed APKs (`xiaomitool-aa-role-overlay.apk`, `xiaomitool-tts-stub.apk`, `xiaomitool-velvet-stub.apk`) at build time with `aapt2` and deploy them via `pm install-create` + `cmd overlay enable --user 0` under `uid=2000`.
   - **Standalone `app_process` Watchdog Daemon (Wireless ADB parity with Shizuku):** When connected via Wireless ADB without Shizuku, `XiaomiSetupEngine` spawns `XiaomiToolStandaloneDaemon` via `CLASSPATH=$(pm path com.manhdung.xiaomitool) app_process /system/bin ...` under `uid=2000` so `MILLET_NO_RESTRICT_APP` stays protected in the background even without Shizuku installed.
   - **Manifest-Disabled `FirstActivityImpl` USB AOA Fix & GMS Phenotype CDM Role Bypass (Android 13–17):**
     - Full `com.google.android.projection.gearhead` ships `com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl` (its sole `USB_ACCESSORY_ATTACHED` and `START_DUPLEX` handler) with `android:enabled="false"` in `AndroidManifest.xml`. On Xiaomi China ROMs (`cn.google.services`), GMS `ComponentInitReceiver` leaves it disabled, causing AOSP `UsbProfileGroupSettingsManager` to show `"No installed apps work with this USB accessory"` and causing TCP `5277` (`DeveloperHeadUnitNetworkService` -> `START_DUPLEX`) sessions to fail immediately. Enabling `FirstActivityImpl` + `CarUsbReceiver*` via `pm enable --user 0` and unlocking Xiaomi HyperOS AppOps `10020` (Lockscreen) + `10021` (`OP_BACKGROUND_START_ACTIVITY`) restores USB AOA and Duplex activation.
     - When Mainline `PermissionController` rejects `cmd role add-role-holder` for `SYSTEM_AUTOMOTIVE_PROJECTION` (`systemOnly="true"`), overriding `CompanionDeviceManager__integration_enabled=false` + `AudioPolicy__use_single_channel_capture=true` via GMS's `FlagOverrideReceiver` (`com.google.android.gms.phenotype.FLAG_OVERRIDE --ez commit true`) prevents `:car` from crashing on `CompanionDeviceManager` `REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION` registration.
