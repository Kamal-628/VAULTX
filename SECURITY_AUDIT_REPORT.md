# VAULTX — Complete Security Audit Report (v0.2.0)

**Date:** 2026-12-24  
**Repository:** `https://github.com/Kamal-628/VAULTX` (commit `537e142`, tag `v0.2.0`)  
**Package:** `com.vaultx.app` (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`)  
**Mode:** Report-Only Inspection (no source files modified)  
**Scope:** Full repository static review, architecture & cryptography review, Android component/manifest audit, existing release APK/lint/test inspection.

---

## 1. Executive Summary

VAULTX v0.2.0 demonstrates a strong security foundation relative to typical personal utility apps: zero third-party analytics/trackers, zero `Log.*`/`println`/`printStackTrace` calls in app code, zero WebViews or deep links, `allowBackup="false"` with full cloud/device-transfer exclusions, strict `drive.file` OAuth scope, in-memory-only OAuth access tokens with redirects disabled, client-side AES-256-GCM envelope encryption for passwords and backups, Tink `AES256_GCM_HKDF_4KB` streaming AEAD for Privacy Mode documents, and fail-closed rejection of unprivileged browsers for passkeys.

However, this audit identified **4 HIGH**, **10 MEDIUM**, **13 LOW**, and **5 INFORMATIONAL** findings (32 total) that should be addressed to bring VAULTX to production-grade security assurance.

### Summary by Severity

| Severity | Count | Key Themes |
|---|---:|---|
| **CRITICAL** | 0 | None confirmed |
| **HIGH** | 4 | Cross-app autofill matching (`com.<brand>.*` + public-suffix reverse match), untrusted `ViewNode.webDomain`, cross-app passkey origin binding gap, latent `changeMasterPassword()` data-loss bug when called locked |
| **MEDIUM** | 10 | `suppressLock` auto-lock bypass & cache eviction gap, missing `FLAG_SECURE` on sensitive dialogs/sheets, plaintext cache temp files during backup/share, unbounded file/CSV reads (OOM), incomplete backup file validation, deprecated `ExifInterface`, static AAD in `MetadataCipher` & missing AAD in `PinManager`, unverified Keystore hardware-backing claims, `PinManager` concurrency/deletion edge cases, web-origin parser hardening |
| **LOW** | 13 | PBKDF2 iterations vs OWASP 600k, missing envelope version check/header AAD, `AtomicFileWriter` `.bak` ordering, silent missing-file skip in migration, clipboard persistence across process death/lock, missing `network_security_config.xml`, Drive upload buffering/retry/validation, passkey `signCount` race & rotated cert selection, ProGuard/R8 over-broad `-keep` & v2-only APK signing & outdated deps, missing password-unlock lockout, `UNREADABLE_FALLBACK` overwrite hazard, plaintext Drive email/history prefs, CSV caps, clock-skew DoS |
| **INFORMATIONAL** | 5 | Dead `requireAuthForSensitive` branch, documented `setInvalidatedByBiometricEnrollment(false)` tradeoff, immutable JVM `String` secrets in Compose state, unused legacy APIs, verified security strengths |

---

## 2. Phase-by-Phase Audit Assessment

### Phase 1 — Repository, Dependencies & Build Hygiene
- **Build stack:** AGP `8.9.2`, Kotlin `2.0.21`, KSP `2.0.21-1.0.28`, Gradle `8.11.1`, Compose BOM `2025.02.00`.
- **Secrets check:** `git ls-files` confirmed no committed keystores, `.env`, `local.properties`, `google-services.json`, or client secrets. Commit `537e142` properly blanks `DRIVE_OAUTH_CLIENT_ID` in release builds.
- **Release APK verification:** `app-release.apk` (`46,626,771` bytes, SHA-256 `bd07c039d1cf0fd1dbc80bae99efd84aecd1213da0db4afdaab3b2641ce03da7`) verifies under **APK Signature Scheme v2 only** (v1: false, v3: false, v4: false), signed by 4096-bit RSA certificate (`CN=VAULTX Release`).
- **Outdated dependencies (via Android Lint):** `activity-compose` (`1.10.1` -> `1.12.4`), `lifecycle-*` (`2.8.7` -> `2.10.0`/`2.9.1`), `room-*` (`2.6.1` -> `2.7.2`), `kotlinx-coroutines-android` (`1.9.0` -> `1.10.2`), `targetSdk = 35` (`OldTargetApi`).
- **ProGuard/R8 (`app/proguard-rules.pro`):** `isMinifyEnabled = true` and `isShrinkResources = true` are enabled, but blanket `-keep` and `-dontwarn` rules for Tink, ML Kit, Biometric, Credentials, and GMS Auth reduce shrinking/obfuscation effectiveness and can hide missing-class issues (**VX-22**).

### Phase 2 — Document Encryption Audit
- **Files reviewed:** `StorageCodec.kt`, `VaultRepository.kt`, `VaultViewModel.kt`, `MetadataCipher.kt`.
- **Verified strengths:**
  - `TinkStorageCodec` uses `AES256_GCM_HKDF_4KB` with `AndroidKeysetManager` (`android-keystore://vaultx_documents_master`) and enforces `check(keyset.isUsingKeystore)`.
  - Document file IDs are bound as AAD (`file.id.toByteArray(Charsets.UTF_8)`) preventing cross-file ciphertext swaps.
  - `storeSingleFile` verifies MIME via magic bytes and enforces `MAX_DOCUMENT_BYTES` (100 MB) during streaming import.
  - `migrateEncryption` streams to `.mig`, verifies decrypted read-back SHA-256 + byte count before `renameTo`, updates Room, and then deletes the source file.
  - `OrganizerSettings.encryptionEnabled` defaults to `true`.
- **Confirmed gaps:**
  - Plaintext copies are written to `cacheDir/preview/` during backup archive building (`DriveBackupManager.kt:187–194`) and `withPlainFile`, and to `cacheDir/shared/` during sharing with no wipe on background auto-lock timeout (**VX-05**, **VX-07**).
  - Missing source files during `migrateEncryption` are silently skipped while reporting success; failed mid-migration leaves mixed encryption state; `srcFile.delete()` return value is ignored (**VX-17**).
  - `MetadataCipher` uses static AAD `"vaultx:docmeta:v1"` across all rows/columns and `recent_searches_json` (**VX-11**).
  - `updateDocumentMeta` can overwrite ciphertext with `UNREADABLE_FALLBACK` if a read failed (**VX-24**).
  - `category` and `sha256` remain unencrypted in SQLite (**VX-24**).
  - Deprecated `android.media.ExifInterface` used for image rotation (**VX-10**).

### Phase 3 — Password Vault Cryptography
- **Files reviewed:** `PortableCrypto.kt`, `PasswordVaultRepository.kt`, `VaultCrypto.kt`, `AtomicFileWriter.kt`.
- **Verified strengths:**
  - Two-tier envelope encryption: random 32-byte salt, random 256-bit vault key, AES-256-GCM (12-byte `SecureRandom` IV, 128-bit tag, separate `KEY_AAD` and `DATA_AAD`).
  - `updatePayloadOnly` generates a fresh random 12-byte IV on every vault mutation.
  - `KDF_NAME` is restricted to `PBKDF2WithHmacSHA256` and iterations are range-checked (`100_000..1_000_000`).
  - Wrong passwords throw `AEADBadTagException` and return `false` cleanly.
  - `CharArray` passwords and temporary plaintext byte arrays are zeroed in `finally` blocks where controllable.
  - Passkey `keystoreAlias` is validated against `^vaultx_pk_[a-f0-9]{16,48}$` on deserialization.
- **Confirmed gaps:**
  - **HIGH:** `changeMasterPassword()` writes `_payload.value` without asserting unlocked state (**VX-04**).
  - **LOW:** `DEFAULT_ITERATIONS = 310_000` (and `PinManager` `210_000`) is below OWASP's 600,000 PBKDF2-HMAC-SHA256 guideline; `unwrapKey` does not check `header.version` or bind envelope header fields in AAD (**VX-15**).
  - **LOW:** `AtomicFileWriter` deletes `.bak` before copying and does not fall back on non-empty corrupted primary files (**VX-16**).
  - **LOW:** No lockout/rate-limiting on repeated wrong master password unlocks; `changeMasterPassword()` does not rotate `vaultKey` (**VX-23**).
  - **Future KDF Evaluation — Argon2id:** Argon2id (`t=2..3, m=64 MiB, p=1..4` tuned per device RAM) is recommended as a **future v2 envelope format** (`kdf: "Argon2id"`) because it resists GPU/ASIC cracking far better than PBKDF2. **Do not replace PBKDF2 in v1**: maintain dual-read compatibility (`v1` PBKDF2 decrypts cleanly, optional user-initiated upgrade to `v2` Argon2id), benchmark on low-end 3–4 GB Android devices (verify unlock < 800 ms and no OOM), and verify ProGuard/native ABI packaging if using a native/JNI library (e.g., BouncyCastle pure-Kotlin/Java vs libsodium/argon2-kt).

### Phase 4 — Biometric Security
- **Files reviewed:** `VaultCrypto.kt`, `PasswordVaultRepository.kt`, `MainActivity.kt`, `PinManager.kt`, `AuthSessionManager.kt`.
- **Verified strengths:**
  - `PasswordVaultRepository` uses `VaultCrypto(alias = "vaultx_pw_bio_vk_v2", requireUserAuth = true)` with `setUserAuthenticationRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`, `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` (per-use auth on API 30+), and `setUserAuthenticationValidityDurationSeconds(-1)` on API 26–29.
  - `MainActivity` strictly uses `BiometricManager.Authenticators.BIOMETRIC_STRONG`.
  - Biometric enrollment invalidation (`KeyPermanentlyInvalidatedException`) safely clears only the biometric wrapper while preserving `passwords.vaultx` for master-password recovery.
  - `AuthSessionManager` uses monotonic `SystemClock.elapsedRealtime()` and keeps session state strictly in memory.
- **Confirmed gaps:**
  - **MEDIUM:** Hardware-backing (`KeyInfo.securityLevel` / `isInsideSecureHardware`) is **never inspected** at runtime despite docs/UI claiming `"hardware-backed"` / `"Hardware-bound"`. StrongBox is not requested/reported (**VX-12**).
  - **MEDIUM:** `PinManager.verify()` lacks synchronization, has corrupted-blob/missing-file edge cases (deleting `vaultx_auth.xml` silently disables App Lock), and lacks AAD (**VX-11**, **VX-13**).
  - **MEDIUM:** `suppressLock` bypasses background auto-lock timeout (**VX-05**).

### Phase 5 — Passkey & Autofill Security
- **Files reviewed:** `PasskeyKeystore.kt`, `PasskeyWebAuthn.kt`, `VaultXCredentialProviderService.kt`, `PasskeyCredentialActivity.kt`, `VaultXAutofillService.kt`, `PasswordVaultRepository.kt`.
- **Verified strengths:**
  - Generates EC P-256 (`secp256r1`) non-exportable Android Keystore keys with `PURPOSE_SIGN`, `DIGEST_SHA256`, `setUserAuthenticationRequired(true)`, and per-use `AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL`.
  - Honest WebAuthn flags: `UP=1, UV=1, BE=0, BS=0`; `fmt: "none"`; canonical RFC 8949 CBOR encoding.
  - Private keys never leave Keystore and are never serialized into `passwords.vaultx` or backups; backup-restored passkeys without local Keystore keys are flagged `metadataOnly` and rejected from signing.
  - Locked vault in `VaultXCredentialProviderService` returns only `AuthenticationAction("Unlock VAULTX")` with zero RP/username leakage.
  - Browser delegation uses `EMPTY_ALLOWLIST` (`{"apps":[]}`), failing closed for unverified browsers.
  - Challenges are validated to be >= 16 bytes (Base64URL).
- **Confirmed gaps:**
  - **HIGH:** Native passkey lookup and assertion signing do not bind `record.origin == callerOrigin` or verify Digital Asset Links (`assetlinks.json`), enabling cross-app passkey listing, `excludeCredentials` existence probing, `signCount` manipulation, and confused-deputy assertion signing (**VX-03**).
  - **HIGH:** Autofill & Credential Manager password matching allows `com.<brand>.*` to match `https://<brand>.com` and reverse-subdomain suffix matching against shared public suffixes like `.co.uk` / `.gov.in` (**VX-01**).
  - **HIGH:** `VaultXAutofillService` trusts `ViewNode.webDomain` from any app without browser allowlist verification (**VX-02**).
  - **MEDIUM:** `validateRpIdAndOrigin` web-origin parser lacks strict `URI` parsing, `host` label validation, `userInfo` rejection, and public-suffix/multi-label `rpId` checks (**VX-14**).
  - **LOW:** Minor exception bug in `onCreate`, orphan Keystore key if `savePasskey` fails, non-atomic `signCount` increment, `signingCertificateHistory.firstOrNull()` uses oldest rotated cert (**VX-21**).

### Phase 6 — Google Drive Backup Security
- **Files reviewed:** `BackupArchiveCodec.kt`, `DriveBackupManager.kt`, `GoogleDriveClient.kt`, `GoogleDriveAuthContract.kt`, `GoogleIdentityDriveAuth.kt`, `BackupScreen.kt`.
- **Verified strengths:**
  - Client-side encryption before upload (`VXBK` envelope: PBKDF2 310k, 32-byte salt, AES-256-GCM + inner SHA-256 manifest digest); `GoogleDriveClient` refuses non-`.vaultx` uploads.
  - Strict `drive.file` OAuth scope, no embedded client secrets, in-memory-only access token, `instanceFollowRedirects = false`, HTTPS enforced, Drive ID regex validation, query literal escaping, SHA-256 per-account namespace isolation.
  - Locked Password/Card Vault refuses full backup (`VaultLockedForBackupException`) rather than silently omitting secrets.
- **Confirmed gaps:**
  - **MEDIUM:** Unbounded `readBytes()` on local restore (`BackupScreen.kt:381`) (**VX-08**).
  - **MEDIUM:** Plaintext document staging in `cacheDir/preview/` during backup (**VX-07**).
  - **MEDIUM:** Restored archive blobs not checked against MIME magic bytes, SHA-256, `sizeBytes`, `MAX_DOCUMENT_BYTES`, or `documentId` format (**VX-09**).
  - **LOW:** Upload omits `validateDriveId(folderId)`, buffers whole multipart body in heap, retries immediately with no backoff (including POST), ignores `nextPageToken`, omits `NET_CAPABILITY_NOT_METERED`, stores email/history in plaintext prefs (**VX-20**, **VX-25**).

### Phase 7 — Android Application Security
- **Manifest & exported components:** Only `MainActivity` (launcher), `VaultXAutofillService` (`BIND_AUTOFILL_SERVICE`), and `VaultXCredentialProviderService` (`BIND_CREDENTIAL_PROVIDER_SERVICE`) are exported in app code. Merged manifest adds standard Play Services `RevocationBoundService` (`REVOCATION_NOTIFICATION`) and AndroidX `ProfileInstallReceiver` (`DUMP`). `PasskeyCredentialActivity` and `FileProvider` are `exported="false"`.
- **Backup rules:** `android:allowBackup="false"`, all 5 domains excluded in both `backup_rules.xml` and `data_extraction_rules.xml` (`cloud-backup` and `device-transfer`).
- **Logging / WebView / Deep links / RNG:** Zero `Log.*`, `println`, `printStackTrace`, WebViews, or deep links. `kotlin.random.Random` is used exclusively in `MotionEffects.kt` for decorative UI particles; all cryptographic paths use `SecureRandom`.
- **Confirmed gaps:**
  - Missing `FLAG_SECURE` (`ProtectDialogWindow`) on `WalletCardEditorDialog`, Wallet detail `GlassBottomSheet`, `EntryEditorDialog`, `PassphraseDialog`, PIN dialogs, passkey detail dialog, and `EditDocumentDialog` (**VX-06**).
  - Clipboard auto-clear lost on process death and not triggered on lock (**VX-18**).
  - Missing explicit `network_security_config.xml` (**VX-19**).
  - Deprecated `android.media.ExifInterface` (**VX-10**).

### Phases 8 & 9 — Testing Summary
See [SECURITY_TEST_RESULTS.md](file:///home/doom/Projects/VAULTX/SECURITY_TEST_RESULTS.md). Existing test suite reports **77 tests, 0 failures, 0 errors, 0 skipped** (cached `UP-TO-DATE` from `2026-12-24T04:30:51Z`). Android Lint completed with **0 errors, 28 warnings**.

---

## 3. Deliverables Index

- [SECURITY_AUDIT_REPORT.md](file:///home/doom/Projects/VAULTX/SECURITY_AUDIT_REPORT.md) — Executive summary and phase-by-phase assessment (this file).
- [SECURITY_FINDINGS.md](file:///home/doom/Projects/VAULTX/SECURITY_FINDINGS.md) — Detailed technical catalog of all 32 findings (`VX-01` through `VX-32`).
- [SECURITY_REMEDIATION_PLAN.md](file:///home/doom/Projects/VAULTX/SECURITY_REMEDIATION_PLAN.md) — Prioritized minimal-risk remediation roadmap awaiting approval.
- [SECURITY_TEST_RESULTS.md](file:///home/doom/Projects/VAULTX/SECURITY_TEST_RESULTS.md) — Executed verification, lint output, APK signing check, and regression test gaps.
- [SECURITY_CHANGELOG.md](file:///home/doom/Projects/VAULTX/SECURITY_CHANGELOG.md) — Change log (currently awaiting approval; no source files modified).
