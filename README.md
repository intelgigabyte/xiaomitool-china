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
3. **microG Alternative Engine (`microg/GmsCore`)**:
   - Dynamically fetches and installs official `microg/GmsCore` releases via Shizuku/ADB (`org.microg.gms` user flavor side-by-side with China GMS, or full `com.google.android.gms` + `PlayGearheadService` Companion `hw` flavor when no Google-locked stub is preloaded).
4. **Deep Android Auto System Injection (`uid=2000`)**:
   - Executes `cmd role set-bypassing-role-qualification true` + `SYSTEM_AUTOMOTIVE_PROJECTION` role grant, disables mutable China GMS overlays (`cmd overlay disable`), associates paired car Bluetooth MACs with `CompanionDeviceManager` (`cmd companiondevice associate`), binds `com.android.vending` installer origin, cleans `User 999` Dual-Apps USB conflicts, and grants all 15 runtime + 3 development permissions.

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
- **Tích hợp microG (`microg/GmsCore`)**: Tự động tải, cài đặt qua Shizuku/ADB và cấp quyền cho microG chính chủ (`org.microg.gms` chạy song song không xung đột chữ ký, hoặc bản `hw` kèm `PlayGearheadService` trên máy chưa khóa stub GMS).
- **Tiêm cấu hình sâu cho Android Auto**: Bật cờ `set-bypassing-role-qualification true` + gán role `SYSTEM_AUTOMOTIVE_PROJECTION`, vô hiệu hóa các `CN Overlay` không tĩnh, liên kết thẳng địa chỉ MAC Bluetooth màn hình xe vào `CompanionDeviceManager`, gán nguồn cài `com.android.vending`, dọn sạch xung đột *Ứng dụng kép (`User 999`)* và cấp trọn bộ 15+3 quyền hệ thống.

### Tài liệu kỹ thuật
- [Nghiên cứu hệ thống HyperOS CN, Shizuku & microG](docs/RESEARCH.md)
- [Ma trận quyền Android Auto](docs/PERMISSIONS_MATRIX.md)
- [Ký APK & Chứng chỉ](docs/SIGNING.md)
- [Giấy phép thư viện](docs/LICENSES.md)
