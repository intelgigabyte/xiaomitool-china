# XiaomiTool China

Made by **Manh Dung** · Package: `com.manhdung.xiaomitool` · License: Apache-2.0

A practical on-device Wireless ADB tool for **Xiaomi and Redmi** phones running **China ROMs** (MIUI 14, HyperOS 1 / 2 / 3 — Android 11 to 17, no root).

[Tiếng Việt](#tiếng-việt)

---

## What this app actually does

On Chinese Xiaomi/Redmi firmware, Android Auto throws **Communication Error 22** (*"Android Auto was not pre-installed on this device"*). Most guides waste time suggesting random APKs or sketchy scripts. This app connects to `adbd` directly on the phone (`uid=2000`), runs every command ADB is actually allowed to run, and **re-reads the OS (`dumpsys`, `appops get`, `cmd role`, `pm list users`)** to show you what actually changed and what the ROM blocks.

| Feature | Via ADB (No Root) | Status |
|---|---|---|
| On-device Wireless ADB pairing (mDNS + notification reply / split-screen) | Yes | Working |
| Enable dormant `com.google.android.gms`, `gsf`, Play Store | Yes | Working |
| Grant all 15 Android Auto runtime permissions + `WRITE_SECURE_SETTINGS` | Yes* | Working |
| Unlock `ACCESS_RESTRICTED_SETTINGS`, Doze whitelist, background run, MIUI Autostart (`10008`), Notification Listener | Yes* | Working |
| Detect Xiaomi Dual Apps (`user 999`) conflicts | Yes | Working |
| Verify `GmsCnConfigOverlay` & `SYSTEM_AUTOMOTIVE_PROJECTION` role | Yes | Working |
| Write `/product/priv-app` or replace `GmsCnConfigOverlay.apk` | **No** | Blocked by Android security (`dm-verity` / `uid=2000`) |
| Grant 11 `signature\|privileged` permissions (`MANAGE_USB`, `MODIFY_AUDIO_ROUTING`, `CAPTURE_AUDIO_OUTPUT`, etc.) | **No** | Enforced inside `system_server` |
| Bypass Error 22 by patching/re-signing `gearhead.apk` | **No** | Breaks Google cert check & cannot bypass `system_server` |

*\*Requires **Install via USB** and **USB debugging (Security settings)** enabled in Developer Options (Mi Account + SIM).*

## Why Error 22 still happens without root

From AOSP patches that make user-app Android Auto work on custom ROMs (`sn-00-x/grapheneos-platform_frameworks_base` `5a6e0f90` and `packages/modules/Permission` `7eb8ea62`):
- `PermissionController/res/xml/roles.xml` sets `systemOnly="true"` for `android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION`.
- `PermissionManagerServiceImpl` grants the 11 car-projection `signature|privileged` permissions only to a signed pre-installed privileged package.
- Xiaomi CN ROMs omit the Android Auto stub from `/product/priv-app` and ship `GmsCnConfigOverlay.apk` without the automotive projection config.

So if your bootloader is locked, your realistic options are:
1. **Xiaomi CarWith** (`com.miui.carlink`) — built into HyperOS CN, no root needed.
2. **Carlinkit AI Box** — plugs into the car's USB port and runs its own full Android OS with Android Auto / Maps.
3. **Unlock bootloader** — flash **Xiaomi.eu / Global ROM**, or root (Magisk/KernelSU) with `aa4mg` + `AARoleFix`.

## Build locally (Windows PowerShell 5.1)

```powershell
.\scripts\setup-env.ps1        # Git, gh, Temurin JDK 17, Android SDK 36
.\scripts\signing-init.ps1     # Create release keystore once + sync GitHub Secrets
.\scripts\build.ps1            # Lint, test, R8 release APK, apksigner check
.\scripts\build.ps1 -Install   # Build and install via adb
```

---

## Tiếng Việt

Made by **Manh Dung** · Mã gói: `com.manhdung.xiaomitool` · Giấy phép: Apache-2.0

Công cụ ADB không dây chạy trực tiếp trên điện thoại dành cho **Xiaomi và Redmi chạy ROM nội địa Trung Quốc** (MIUI 14, HyperOS 1 / 2 / 3 — Android 11 đến 17, không cần root).

### App làm được gì thật sự?
- Ghép nối ADB không dây ngay trên máy (`mDNS` + nhập mã 6 số trực tiếp trên thông báo, hoặc chia đôi màn hình).
- 1 chạm bật GMS/GSF/Play Store ẩn có sẵn, cấp toàn bộ 15 quyền runtime + `WRITE_SECURE_SETTINGS`, mở khóa `ACCESS_RESTRICTED_SETTINGS`, bỏ tối ưu pin Doze, cho chạy nền, Tự khởi chạy MIUI (`10008`), quyền đọc thông báo và dò xung đột Dual Apps (`user 999`).
- **Tự truy vấn lại hệ điều hành sau khi chạy** (`dumpsys package`, `appops get`, `cmd role`, `pm list users`) để kiểm chứng từng mục thực sự đã có hiệu lực hay bị OS chặn.
- Mở nhanh **Xiaomi CarWith** (`com.miui.carlink`), xuất báo cáo chẩn đoán đầy đủ, hoặc hoàn tác các thay đổi ADB an toàn.

### Tại sao vẫn dính Lỗi kết nối 22 nếu không root?
Vì trên ROM nội địa Trung Quốc khóa bootloader:
- `gearhead` không nằm trong `/product/priv-app`.
- `roles.xml` khóa `SYSTEM_AUTOMOTIVE_PROJECTION` ở `systemOnly="true"`, còn `GmsCnConfigOverlay.apk` bỏ cấu hình trình chiếu xe.
- `system_server` (uid 1000) chặn 11 quyền `signature|privileged`. ADB (`uid=2000`) không thể ghi vào `/system` hay `/product`.
- Sửa / ký lại file APK Android Auto cũng không qua mặt được `system_server` mà còn làm hỏng chữ ký Google (`FDB00C43...`).

Hướng giải quyết thực tế nếu không mở khóa bootloader: dùng **Xiaomi CarWith** có sẵn trên HyperOS CN hoặc cắm **Carlinkit AI Box**. Nếu mở khóa bootloader được: cài **Xiaomi.eu / Global ROM** hoặc root (**Magisk / KernelSU** + `aa4mg` + `AARoleFix`).

### Tài liệu kỹ thuật
- [Nghiên cứu & Bằng chứng AOSP](docs/RESEARCH.md)
- [Ma trận quyền Android Auto](docs/PERMISSIONS_MATRIX.md)
- [Ký APK & Chứng chỉ](docs/SIGNING.md)
- [Giấy phép thư viện](docs/LICENSES.md)
