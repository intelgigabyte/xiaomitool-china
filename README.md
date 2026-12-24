# XiaomiTool China

[English](#english) | [Tiếng Việt](#tiếng-việt)

---

## English

**XiaomiTool China** (`io.github.intelgigabyte.xiaomitool`) is an open-source research and engineering project exploring how far **Android Auto** can be enabled on **Xiaomi / Redmi / POCO devices running MIUI 14 / HyperOS 1–2 China ROMs** (Android 13–15, locked bootloader, **no root**) using legitimate **ADB shell privileges (`uid=2000`)**.

> **Honest engineering commitment:** Where an Android security boundary (such as `signature|privileged` permissions, `/system/priv-app` allowlists, or `GmsCnConfigOverlay` role definitions) cannot be crossed without root, this project documents the exact evidence and evaluates minimum viable alternatives rather than faking functionality.

### Current Status
- **Phase 0 (In Progress / Initialized):** Reference analysis of `aa4mg`, `AARoleFix`, `microG GmsCore`, `Shizuku`, and `libadb-android`; feasibility matrix (`docs/RESEARCH.md`, `docs/PERMISSIONS_MATRIX.md`, `docs/LICENSES.md`).
- **Phase 1 (Complete):** Multi-module Jetpack Compose + Material 3 skeleton, EN/VI bilingual support with automated resource parity tests, Light/Dark/System + Dynamic Color theme, `core:auth` NoOp gate, reproducible local & CI release APK signing, GitHub Actions CI/Release pipelines.

### Modules
| Module | Responsibility |
|---|---|
| `:app` | Compose UI, Material 3 theme, Navigation + AuthGate, Diagnostics & Settings screens |
| `:core:adb` | On-device Wireless ADB pairing (mDNS + SPAKE2), TLS shell execution |
| `:core:server` | Shizuku-style shell-uid (`app_process`) helper server + AIDL IPC |
| `:core:installer` | Runtime download, SHA-256 & signing-cert verification, split APK installation |
| `:core:diagnostics` | CN/Global ROM detection, GMS state parsing, Xiaomi toggles & GPS diagnostics |
| `:core:auth` | Future account gate interface (`NoOpAuthGate`, `BuildConfig.AUTH_REQUIRED=false`) |
| `:feature:setup` | Resumable setup wizard state machine |

### Local Build (Windows PowerShell 5.1)
```powershell
.\scripts\setup-env.ps1        # Install Git, gh, Temurin JDK 17, Android SDK
.\scripts\signing-init.ps1     # One-time keystore creation & GitHub Secrets sync
.\scripts\build.ps1            # Build signed release APK + verify signature
.\scripts\build.ps1 -Debug     # Build debug APK
.\scripts\build.ps1 -Install   # Build + install via adb
```

### Documentation
- [Research & Feasibility Analysis](docs/RESEARCH.md)
- [Permissions Matrix](docs/PERMISSIONS_MATRIX.md)
- [APK Signing & Certificate Fingerprints](docs/SIGNING.md)
- [Roadmap & Future Architecture](docs/ROADMAP.md)
- [Third-Party Licenses](docs/LICENSES.md)

---

## Tiếng Việt

**XiaomiTool China** (`io.github.intelgigabyte.xiaomitool`) là dự án nghiên cứu và phát triển mã nguồn mở nhằm tìm hiểu mức độ khả thi khi kích hoạt **Android Auto** trên các thiết bị **Xiaomi / Redmi / POCO chạy ROM nội địa Trung Quốc MIUI 14 / HyperOS 1–2** (Android 13–15, khóa bootloader, **không root**) chỉ sử dụng **quyền ADB shell hợp lệ (`uid=2000`)**.

> **Cam kết trung thực kỹ thuật:** Với các ranh giới bảo mật của Android (như quyền `signature|privileged`, danh sách `/system/priv-app`, hoặc cấu hình role trong `GmsCnConfigOverlay`) không thể vượt qua nếu không có root, dự án ghi nhận bằng chứng cụ thể và đề xuất phương án thay thế khả thi thay vì giả lập.

### Trạng thái hiện tại
- **Giai đoạn 0:** Phân tích chuyên sâu `aa4mg`, `AARoleFix`, `microG GmsCore`, `Shizuku`, `libadb-android`; ma trận quyền và đánh giá khả thi Chiến lược A/B/C.
- **Giai đoạn 1:** Khung ứng dụng đa module Jetpack Compose + Material 3, song ngữ Việt/Anh kèm unit test kiểm tra đầy đủ khóa chuỗi, giao diện Sáng/Tối/Theo hệ thống + Dynamic Color, cổng tài khoản `NoOpAuthGate`, ký APK release đồng bộ giữa máy cục bộ và GitHub Actions.

### Build cục bộ (Windows PowerShell 5.1)
```powershell
.\scripts\setup-env.ps1        # Tự động cài Git, gh, Temurin JDK 17, Android SDK
.\scripts\signing-init.ps1     # Tạo keystore một lần & đồng bộ GitHub Secrets
.\scripts\build.ps1            # Build APK release có chữ ký + xác minh chứng chỉ
.\scripts\build.ps1 -Debug     # Build bản debug
.\scripts\build.ps1 -Install   # Build + cài lên điện thoại qua adb
```
