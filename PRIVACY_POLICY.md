# VAULTX — Privacy Policy

**Effective Date:** December 26, 2026 (aligned with `v1.1.0`; initial policy December 24, 2026)
**Application:** VAULTX (`com.vaultx.app`)
**Version:** `1.1.0`

## 1. Summary

VAULTX is an **offline-first** personal document organizer, reference card wallet, password manager, TOTP authenticator, and device-bound passkey provider. **We do not operate servers, collect analytics, serve ads, track usage, or receive copies of your documents, passwords, PINs, TOTP secrets, or passkeys.**

## 2. Data Stored Locally on Your Device

All vault data stays in app-private storage (`noBackupFilesDir`) on your Android device:

- **Documents & files:** Stored in app-private `vault_docs/` (encrypted per file with Tink `AES256_GCM_HKDF_4KB` when Privacy Mode is enabled). Document titles, notes, original filenames, and recent searches are encrypted with AES-256-GCM (`enc:v2:` contextual AAD) via Android Keystore.
- **Passwords, TOTP secrets, Wi-Fi credentials, secure notes, wallet reference cards, and passkey metadata:** Stored exclusively in `noBackupFilesDir/passwords.vaultx`, encrypted with AES-256-GCM and a key wrapped by PBKDF2-HMAC-SHA256 (`310,000` iterations).
- **Passkey private keys:** Generated and kept strictly inside `AndroidKeyStore` (`ES256`, non-exportable, never backed up).
- **App Lock PIN:** Stored as a salted PBKDF2-HMAC-SHA256 hash (`210,000` iterations) inside an Android Keystore AES-256-GCM encrypted preference entry (`pin_blob_version = 2`).
- **On-device OCR:** Uses a bundled Google ML Kit Latin text-recognition model running **entirely offline** on your device. Extracted OCR text is discarded immediately after local category suggestion.
- **Android Auto Backup disabled:** `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.

## 3. Optional Google Drive Backup

- Connecting Google Drive is **100% optional** and requires your explicit sign-in via Google Identity Services (`AuthorizationClient`).
- VAULTX requests only the narrow **`https://www.googleapis.com/auth/drive.file`** scope, accessing only files and folders created by VAULTX inside your own Drive (`VAULTX Backups`).
- **Only client-side encrypted `.vaultx` backup archives** (encrypted with your backup passphrase before upload) are ever sent to Google Drive.
- OAuth access tokens live strictly in memory while the app is open and are cleared on disconnect.
- Local Google Drive account metadata (`drive_active_email`, `last_name`, backup history) is encrypted at rest with Android Keystore AES-256-GCM (`enc:v2:`).

## 4. Android Permissions Used

| Permission | Purpose |
|---|---|
| `INTERNET` | Strictly for opt-in Google Drive API v3 backup/restore when you connect an account. |
| `ACCESS_NETWORK_STATE` | Enforces the Wi-Fi-only (unmetered) backup toggle before uploading. |
| `USE_BIOMETRIC` | Enables optional fingerprint/biometric unlock and passkey user verification. |

VAULTX does **not** request broad storage/gallery permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`), camera, microphone, location, contacts, or phone state permissions. Documents are selected via the Android Photo Picker and Storage Access Framework.

## 5. Third-Party Services

- **Google Play Services Auth & Drive API v3:** Invoked **only** if you explicitly opt into Google Drive backup. Governed by Google's Privacy Policy and API Terms of Service.
- **Google ML Kit (bundled Latin model):** Runs offline on-device for document category suggestions.

## 6. Data Retention, Deletion & User Control

- You control all data directly on your device. Deleting a document, card, login, or passkey deletes it from local storage (and removes passkey keys from `AndroidKeyStore`). Uninstalling VAULTX deletes all local app data.
- To delete cloud backups, remove the `.vaultx` files from your Google Drive `VAULTX Backups` folder or disconnect your account in VAULTX.

## 7. Security Notice

VAULTX does not store CVV, ATM PIN, UPI PIN, banking OTP secrets, or internet banking passwords — **do not enter those secrets into VAULTX**. While VAULTX has undergone internal security audits and automated regression testing, it has **not** undergone an independent third-party penetration test.

## 8. Contact

For privacy or security questions, open an issue or contact the maintainer via [github.com/Kamal-628/VAULTX](https://github.com/Kamal-628/VAULTX).
