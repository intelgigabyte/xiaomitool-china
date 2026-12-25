# XiaomiTool China

Made by **Manh Dung** · Package: `com.manhdung.xiaomitool` · License: Apache-2.0

A **non-root** deep system intervention tool (powered by **Shizuku** + **On-Device Wireless ADB** + **microG**) for **Xiaomi and Redmi** phones running **China ROMs** (MIUI 14, HyperOS 1 / 2 / 3 — Android 11 to 17).

[Tiếng Việt](#tiếng-việt)

---

## Core Non-Root Capabilities

1. **Dual `uid=2000` Privilege Engine (`Shizuku` + `Built-in Wireless ADB`)**:
   - **Shizuku 1-Tap (`RikkaApps/Shizuku`)**: Binds a persistent `XiaomiToolUserService` daemon (`uid=2000`) over Binder with zero pairing overhead, running an active **HyperOS Millet / Greezer FCM Watchdog** that automatically repairs `MILLET_NO_RESTRICT_APP` whenever Xiaomi's `PowerKeeper` overwrites it.
   - **Built-in Wireless ADB**: Custom `XiaomiAdbMdns` (`MulticastLock` + Wi-Fi interface socket check) + notification `RemoteInput` pairing + Split-Screen manual mode.
2. **HyperOS China FCM & Core Play Unblocker**:
   - Unfreezes `com.google.android.gms`, `gsf`, `vending`, `org.microg.gms`, `com.google.android.projection.gearhead`, and `com.google.android.apps.maps` inside Xiaomi's hidden `Settings.System` `MILLET_NO_RESTRICT_APP` allowlist.
   - Disables HyperOS `Greezer` China GMS freeze limiter (`dumpsys greezer IM GMS disable`), exempts UIDs via `cmd netpolicy add restrict-background-whitelist`, and wakes FCM TCP port `5228`.
3. **Bundled Offline Xiaomi microG Engine (`app.revanced.android.gms`)**:
   - Embeds SHA-256-verified Apache-2.0 Xiaomi-compatible microG Services (`app.revanced.android.gms` `v0.3.13.2.250932-hw`) right inside the APK (`assets/payloads/`) so installation works **100% offline** via Shizuku/ADB with **zero `INSTALL_FAILED_UID_CHANGED` conflict** alongside stock HyperOS China GMS.
4. **Deep Android Auto System Injection & Clean-Room Payloads (`uid=2000`)**:
   - Compiles and bundles clean-room Automotive RRO Overlay (`com.manhdung.xiaomitool.overlay.automotive`) and `GoogleTTS` / `Velvet` dependency stubs when missing.
   - Re-binds `installerPackageName=com.android.vending` on Android Auto, Google Maps, and sideloaded 3rd-party car apps (VietMap, Navitel, Fermata, Waze, Zing MP3…) via in-place `pm install -r -d -i com.android.vending` (no `pm set-installer` certificate `SecurityException`).
   - Executes `cmd role set-bypassing-role-qualification true` + `SYSTEM_AUTOMOTIVE_PROJECTION` role grant, disables mutable China GMS overlays, associates paired car Bluetooth MACs with `CompanionDeviceManager`, cleans `User 999` Dual-Apps USB conflicts, spawns a standalone `app_process` Millet Watchdog daemon even without Shizuku, and grants all 15 runtime + 3 development permissions.

## Build locally (Windows PowerShell 5.1)

```powershell
.\scripts\setup-env.ps1        # Git, gh, Temurin JDK 17, Android SDK 36
.\scripts\signing-init.ps1     # Create release keystore once + sync GitHub Secrets
.\scripts\build.ps1            # Lint, unit tests, R8 release APK, apksigner check
```

---

## Tiếng Việt

Made by **Manh Dung** · Mã gói: `com.manhdung.xiaomitool` · Giấy phép: Apache-2.0

Bộ công cụ can thiệp hệ thống sâu **không cần root** (kết hợp **Shizuku** + **Wireless ADB trực tiếp trên máy** + **microG**) dành cho **Xiaomi và Redmi chạy ROM nội địa Trung Quốc** (MIUI 14, HyperOS 1 / 2 / 3 — Android 11 đến 17).

### Các tính năng can thiệp sâu (Không Root)
- **Kết nối kép Shizuku (1 chạm) hoặc Wireless ADB tích hợp**: Tự động chạy tiến trình `XiaomiToolUserService` ở quyền `uid=2000` kèm **Daemon Watchdog Millet/FCM** tự khôi phục danh sách miễn đóng băng mỗi khi `PowerKeeper` của HyperOS ghi đè.
- **Phá băng Core Play Nội Địa & Mở khóa FCM Cổng 5228**: Ghim GMS, Play Store, microG, Google Maps và Android Auto vào `MILLET_NO_RESTRICT_APP`, tắt bộ khóa `Greezer IM GMS`, mở whitelist mạng nền `netpolicy` và kích hoạt lại kết nối đẩy FCM `5228`.
- **Tích hợp sẵn Offline Xiaomi microG (`app.revanced.android.gms`)**: Nhúng trực tiếp gói Xiaomi microG tương thích HyperOS ngay trong APK, cài đặt 100% offline qua Shizuku/ADB và triệt tiêu hoàn toàn lỗi xung đột `INSTALL_FAILED_UID_CHANGED` với GMS gốc của máy nội địa.
- **Tiêm cấu hình sâu Android Auto & Mở khóa App Xe bên thứ 3**: Triển khai gói RRO Overlay Automotive + phụ thuộc `GoogleTTS`/`Velvet` nhúng sẵn, gắn lại nguồn cài `com.android.vending` bằng `pm install -r -d -i com.android.vending` (cho cả Android Auto, Google Maps lẫn VietMap, Navitel, Fermata, Zing MP3…), mở `Role Bypass` + liên kết Bluetooth xe `CompanionDeviceManager`, tự chạy daemon `app_process` bảo vệ Millet ngầm kể cả khi không cài Shizuku, xóa xung đột *Ứng dụng kép (`User 999`)* và cấp đủ 15+3 quyền hệ thống.

### Tài liệu kỹ thuật
- [Nghiên cứu hệ thống HyperOS CN, Shizuku & microG](docs/RESEARCH.md)
- [Ma trận quyền Android Auto](docs/PERMISSIONS_MATRIX.md)
- [Ký APK & Chứng chỉ](docs/SIGNING.md)
- [Giấy phép thư viện](docs/LICENSES.md)
