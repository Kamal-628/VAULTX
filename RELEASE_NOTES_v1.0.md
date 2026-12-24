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

## Pre-Publication Signing & Physical Device Checklist

The repository's build environment does **not** contain the production keystore or a connected Android device. Before publishing v1.0.0:

1. Provide the existing authorized release signing keystore via environment variables (`VAULTX_KEYSTORE_PATH`, `VAULTX_KEYSTORE_PASSWORD`, `VAULTX_KEY_ALIAS`, `VAULTX_KEY_PASSWORD`) or ignored `local.properties` (`vaultx.keystore.*`). **Never commit signing credentials.**
2. Build signed artifacts:
   ```bash
   ./gradlew assembleRelease bundleRelease --offline
   ```
   *(If pinning `androidx.exifinterface:exifinterface:1.3.7` explicitly in `app/build.gradle.kts`, run once online before switching back to `--offline`.)*
3. Verify APK signatures (`v2` and `v3` true, `v1` false) and package metadata:
   ```bash
   apksigner verify --print-certs --verbose app/build/outputs/apk/release/app-release.apk
   jarsigner -verify app/build/outputs/bundle/release/app-release.aab
   ```
4. Generate SHA-256 checksums (`sha256sum`) for both APK and AAB.
5. Install on a physical Android device (API 26–35; test passkeys on API 34+) and run full smoke tests:
   - Master password & PIN creation/unlock/lockout/change
   - Biometric unlock & enrollment-change recovery
   - Password vault, Autofill, and passkeys (via `passkey-tester`)
   - TOTP codes & clipboard clearing on lock
   - Document import (Photo Picker/SAF), EXIF orientation, PDF preview, and sharing
   - Card Wallet create/flip/reveal/delete
   - Local `.vaultx` backup/restore & two-account Google Drive backup/restore
   - Privacy Mode encryption migration & recovery
   - Auto-lock timeout (incl. abandoned picker/share), `FLAG_SECURE` on dialogs/sheets
6. Move Google Cloud OAuth consent screen from **Testing** to **Production** (with release SHA-1 registered for `com.vaultx.app`) if offering Google Drive sync publicly.
