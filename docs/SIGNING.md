# APK Signing & Certificate Verification

Local builds and GitHub Actions CI builds **must** use the exact same release signing certificate so users can upgrade APKs seamlessly without uninstalling.

## Release Certificate Fingerprint

- **Keystore type:** PKCS12 (RSA 4096-bit, 30-year validity)
- **Key alias:** `xiaomitool`
- **SHA-256 (colon):** `89:5B:A4:66:77:3F:A0:F0:F1:17:C6:59:94:B7:68:B7:67:4E:A6:2B:46:B2:6C:F3:76:94:7D:3E:F5:E4:31:BC`
- **SHA-256 (hex):** `895ba466773fa0f0f117c65994b768b7674ea62b46b26cf376947d3ef5e431bc`
- **Signing schemes:** APK Signature Scheme v2 + v3

> **Never commit** `release.jks`, `keystore.properties`, or any passwords to Git.

## Local Setup

The signing files live **outside** the repository at:
- `%USERPROFILE%\.xiaomitool-china\signing\release.jks`
- `%USERPROFILE%\.xiaomitool-china\signing\keystore.properties`

### First-time setup (already done for this repo)
```powershell
.\scripts\signing-init.ps1
```

### Restoring on a new machine
GitHub Secrets are write-only and cannot be exported back. Copy your backed-up `release.jks` and `keystore.properties` into `%USERPROFILE%\.xiaomitool-china\signing\`. Running `signing-init.ps1` on a new machine without restoring the backup will safely stop if GitHub Secrets already exist.

## GitHub Actions Secrets

Synced automatically via `.\scripts\signing-sync.ps1`:
- `ANDROID_KEYSTORE_BASE64` — Base64-encoded `release.jks`
- `ANDROID_KEYSTORE_PASSWORD` — Keystore password
- `ANDROID_KEY_ALIAS` — Key alias (`xiaomitool`)
- `ANDROID_KEY_PASSWORD` — Key password
- `ANDROID_CERT_SHA256` — Expected SHA-256 hex digest (`895ba466773fa0f0f117c65994b768b7674ea62b46b26cf376947d3ef5e431bc`) verified by `apksigner` after every release build

## Verification Command

```powershell
apksigner verify --verbose --print-certs dist\xiaomitool-china-release.apk
```