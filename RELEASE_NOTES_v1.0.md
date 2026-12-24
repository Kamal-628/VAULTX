# VAULTX v1.0.0 — Release Notes & Store Checklist

**Package ID:** `com.vaultx.app`  
**Version:** `1.0.0` (`versionCode = 2`)  
**Compatibility:** Android 8.0+ (`minSdk = 26`, `targetSdk = 35`); Android 14+ (API 34+) required for system passkeys  
**License:** MIT License (with third-party notices in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md))

---

## Play Store Short Description (≤ 80 chars)
Offline-first encrypted vault for documents, cards, passwords, 2FA & passkeys.

## Play Store Full Description
VAULTX keeps your personal documents, reference cards, passwords, TOTP verification codes, and device-bound passkeys organized and encrypted right on your Android phone — with no accounts required, no ads, no analytics, and no servers operated by us.

- **Document Organizer:** Store IDs, PDFs, and photos across 11 categories using Android's Photo Picker (no broad gallery permission). On-device offline ML Kit OCR suggests categories and front/back pairs.
- **Encrypted File & Metadata Protection:** Tink `AES256_GCM_HKDF_4KB` file encryption and contextual `enc:v2:` AES-256-GCM metadata encryption backed by Android Keystore.
- **Card Wallet:** Reference-only card organizer with 3D flip animation (never store CVV, ATM PIN, UPI PIN, or banking OTPs).
- **Password Manager & 2FA:** Zero-plaintext AES-256-GCM vault (`PBKDF2-HMAC-SHA256`), password generator, strength & reuse audit, RFC 4180 CSV import, offline RFC 6238 TOTP codes, and phishing-resistant Autofill.
- **Android 14+ Passkeys:** Non-exportable EC P-256 (`ES256`) keys inside `AndroidKeyStore` for supported native apps (browser web-origin passkeys remain disabled until vendor signing certificates are independently verified).
- **Encrypted Backups & Optional Google Drive Sync:** Export portable passphrase-encrypted `.vaultx` archives offline, or opt into per-user Google Drive (`drive.file` scope only) backup with client-side encryption before upload.
- **Privacy Controls:** App Lock (PIN + biometric), bounded auto-lock timeouts, screenshot/recents protection (`FLAG_SECURE`) on screens and dialogs, automatic clipboard clearing, and explicit TLS system-CA-only network security configuration.

---

## Google Play Data Safety Summary

- **Data collected:** **None** sent to the developer. (No analytics, crash SDKs, advertising IDs, or developer backend.)
- **Data shared with third parties:** **None.** (Optional Google Drive backup uploads client-side encrypted `.vaultx` files strictly to the user's own Drive account under `drive.file`.)
- **Data encrypted in transit:** Yes (HTTPS only, `cleartextTrafficPermitted="false"`, system trust anchors only).
- **Data encrypted at rest:** Yes (AES-256-GCM vault, Tink `AES256_GCM_HKDF_4KB` files, `enc:v2:` metadata & Drive preference encryption, Keystore-backed keys).
- **User data deletion:** In-app delete removes local items and passkey keys; uninstalling removes all local app data.

---

## Screenshots Checklist (Before Store Upload)

- [ ] Home dashboard (OLED dark theme, synthetic demo data only)
- [ ] Documents categories grid & search with filters
- [ ] Document detail viewer (zoomed synthetic sample PDF/card)
- [ ] Card Wallet carousel & masked card view (synthetic demo card only)
- [ ] Password Manager list, strength audit, & TOTP Authenticator codes
- [ ] Passkeys screen & Android 14+ Credential Manager prompt (using `passkey-tester`)
- [ ] Backup & Google Drive summary screen
- [ ] Settings & Security screen (Privacy Mode, App Lock, Screenshot Protection)

*(Do not include real Aadhaar/PAN/Passport numbers, real bank cards, or real credentials.)*

---

## Published GitHub Release (`v1.0.0`)

- **Release URL:** https://github.com/Kamal-628/VAULTX/releases/tag/v1.0.0
- **Signed APK:** `VAULTX-v1.0.0.apk` (`44.58 MiB` / `46,743,782` bytes)
- **APK SHA-256:** `e3d47de9b6395e9770fd210a4c9920278e2ff2e0b8dbfd8e09db05b503d6e735`
- **Checksum File:** `VAULTX-v1.0.0.apk.sha256`
- **Signing Schemes:** APK Signature Scheme **v2** & **v3** (`v1 = false`, RSA 4096-bit)
- **Signing Cert SHA-256:** `44:F8:DB:39:5A:C2:92:7D:50:81:E2:F8:D3:9F:A7:50:F0:C1:42:6E:33:AB:43:2A:A1:C4:B2:39:0B:FB:84:E1`
- **Distribution:** GitHub Releases only (Google Play Store publication is not planned for `v1.0.0`).
- **Remaining external items:** Multi-device instrumented test coverage (Keystore TEE/StrongBox, `BiometricPrompt`, `FLAG_SECURE`, live two-account Drive sync), explicit online pin of `androidx.exifinterface:exifinterface`, Google Cloud OAuth consent screen transition from Testing to Production, verified browser passkey allowlist (`VERIFIED_BROWSERS` currently empty), and an independent third-party security audit.
