# VAULTX — Security Changelog

## Phase 12: Final Security Hardening (2026-12-24)

Base commit: `530e338` (Phase 10 `5fb8d6a` and Phase 11 `530e338` intact). Final security implementation milestone. No destructive migrations, no database schema changes, no broken backup formats, and `AutofillBrowserVerifier.VERIFIED_BROWSERS` remains empty.

### Security Fixes Implemented
- **VX-15 (`PortableCrypto.kt`, `PasswordVaultRepository.kt`, `BackupArchiveCodec.kt`):** Added `expectedVersion: Int? = null` check to `unwrapKey()` and enforced `VERSION = 1` across password vault and backup archive decryption. *(Raising PBKDF2 to 600k / Argon2id / v2 header-authenticated envelope deferred pending low-end device benchmarks.)*
- **VX-17 (`VaultRepository.kt`, `VaultViewModel.kt`):** `migrateEncryption()` now returns `MigrationResult(migratedCount, missingCount, deleteFailedCount)` and checks `srcFile.delete()`. `VaultViewModel` reports accurate partial-migration warnings.
- **VX-18 (`SecureClipboard.kt`, `VaultXApp.kt`):** Added synchronized `clearNowIfOurs(context)` cancelling pending jobs and clearing matching primary clip; invoked on both manual `lockEverything()` and background timeout expiry.
- **VX-19 (`res/xml/network_security_config.xml` [new], `AndroidManifest.xml`):** Disabled cleartext traffic explicitly and restricted `<base-config>` trust anchors to `<certificates src="system" />` (no user CA certs).
- **VX-20 (`GoogleDriveClient.kt`, `DriveBackupManager.kt`):** Validated `folderId` in `uploadEncryptedBackup()` and `ensureBackupFolder()` responses, blocked path separators/control chars in upload filenames, added `nextPageToken` pagination (capped at 20 pages), restricted retries with capped exponential backoff strictly to idempotent `GET`/`DELETE`, and required `NET_CAPABILITY_NOT_METERED` in `isOnWifi()`. *(Chunked streaming multipart upload deferred.)*
- **VX-21:** Confirmed items 1–3 already fixed in Phase 10 (`5fb8d6a`); item 4 (`firstOrNull()` lineage anchor) intentionally preserved for rotated-key passkey compatibility.
- **VX-22 (`app/build.gradle.kts`):** Enabled `enableV2Signing = true` and `enableV3Signing = true` on release signing config. *(ProGuard tightening and online dependency/`targetSdk` bumps deferred safely.)*
- **VX-23 (`PasswordVaultRepository.kt`):** Added escalating in-memory monotonic lockout on repeated wrong master passwords in `unlock()` and `changeMasterPassword()`. *(Automatic `vaultKey` rotation deferred to preserve biometric wrappers.)*
- **VX-24 (`MetadataCipher.kt`, `VaultRepository.kt`):** Added `preserveIfUnreadable()` so `updateDocumentMeta()` never overwrites unreadable ciphertext with `UNREADABLE_FALLBACK` unless explicitly replaced. *(Encrypting `category`/`sha256` columns deferred due to Room schema/index coupling.)*
- **VX-25 (`DriveBackupManager.kt`):** Encrypted `drive_active_email`, per-account `last_name`, and `history` JSON in `vaultx_drive_prefs` with contextual `enc:v2:` AAD, dual-reading and upgrading legacy plaintext values cleanly.
- **VX-26 (`CsvImporter.kt`):** Capped imported `password` length at `1024` and added validated raw Base32 TOTP import (≤ 256 chars, ≥ 10 decoded bytes).
- **VX-27 (`PinManager.kt`):** Confirmed `migratedHash.fill(0)` fixed in Phase 11; conservative `MAX_LOCKOUT_MS` backward clock-jump clamp intentionally preserved against reboot + clock-rewind bypasses.
- **Lint cleanup (`RecentsScreen.kt`):** Reordered `modifier` before `flagSecureEnabled`, eliminating the Phase 11 `[ModifierParameter]` warning.

### Verification
- `./gradlew testDebugUnitTest --offline --rerun-tasks`: **98 tests (+9 new in `Phase12FinalHardeningTests`), 0 failures, 0 errors, 0 skipped**.
- `./gradlew lintDebug --offline`: **0 errors, 27 warnings** (down from 28; zero warnings in Phase 12 files).
- `./gradlew assembleDebug --offline`: **BUILD SUCCESSFUL**.

---

## Phase 11: Tier 2 Security Remediation (`VX-05`–`VX-14` + `VX-16`, commit `530e338`, 2026-12-24)

Base commit: `5fb8d6a` (Phase 10 HIGH fixes preserved intact). No database schema changes, breaking backup changes, browser fingerprint additions (`VERIFIED_BROWSERS` remains empty), or unrelated Tier 3 changes.

### Batch A — Locking, Screen Protection & Authentication (`VX-05`, `VX-06`, `VX-13`)
- **VX-05 (`AuthSessionManager.kt`, `LockScreen.kt`, `VaultXApp.kt`):** Recorded monotonic `backgroundedAtMonoMs` and `suppressedAtMonoMs` on suppressed `ON_STOP` with a bounded `DEFAULT_SUPPRESS_GRACE_MS` (120s, or configured timeout when longer). Timeout expiry on resume now invokes `pwRepo.lock()`, `repo.evictMemoryCaches()`, `repo.clearSharedCache()`, and `vm.lockNow()`. Picker callbacks clear `suppressLock`.
- **VX-06 (`GlassComponents.kt`, `VaultXApp.kt`, `WalletScreen.kt`, `PasswordsScreen.kt`, `AuthenticatorScreen.kt`, `BackupScreen.kt`, `SettingsScreen.kt`, `DocumentDetailScreen.kt`, `SearchScreen.kt`, `ImportReviewScreen.kt`, `RecentsScreen.kt`, `Components.kt`):** Changed every `flagSecureEnabled` default from `false` to `true` and applied `ProtectDialogWindow(flagSecureEnabled)` across all sensitive dialogs, `AlertDialog`s, and bottom sheets (including newly discovered `AddTotpDialog`).
- **VX-13 (`PinManager.kt`, `VaultViewModel.kt`, `VaultXApp.kt`):** Serialized all `PinManager` operations under a private `stateLock`, added `PinVerifyResult.StorageUnavailable` (fail closed on missing/corrupted storage), zeroed `hash`/`migratedHash` in `finally`, and kept `appLockEnabled && !hasPin` locked at startup with an explicit error message instead of silently bypassing App Lock.

### Batch B — Import Bounds, Backup Integrity & Image Metadata (`VX-08`, `VX-09`, `VX-10`)
- **VX-08 (`BoundedStreamReader.kt` [new], `BackupScreen.kt`, `PasswordsScreen.kt`, `GoogleDriveClient.kt`):** Added memory-bounded `readBytesBounded()` / `readTextBounded()` (zeroing scratch buffers) and replaced unbounded `readBytes()` / `readText()` in restore and CSV import launchers.
- **VX-09 (`BackupArchiveCodec.kt`):** Strictly validated `doc.id`, `doc.category`, `file.documentId` (regex + existence in `docs`), `file.role`, `data.size <= MAX_DOCUMENT_BYTES`, MIME magic bytes (`detectMime`), `sizeBytes`, and constant-time SHA-256 verification (`MessageDigest.isEqual`). Updated placeholder hashes in 3 unit test fixtures to real SHA-256 digests.
- **VX-10 (`VaultRepository.kt`, `THIRD_PARTY_NOTICES.md`):** Replaced deprecated `android.media.ExifInterface` with `androidx.exifinterface.media.ExifInterface` (uses already-cached transitive `1.3.2` via `com.google.mlkit:vision-common:17.3.0` offline; `0` Lint `[ExifInterface]` warnings; explicit direct coordinate pinning deferred to next online pass). Added `exifinterface` attribution under Apache 2.0 in `THIRD_PARTY_NOTICES.md`.

### Batch C — Plaintext Exposure, Contextual AAD & Keystore Assurance (`VX-07`, `VX-11`, `VX-12`)
- **VX-07 (`VaultRepository.kt`, `DriveBackupManager.kt`):** Added bounded in-memory `readFileBytes()` for backup archive creation (zero plaintext staged in `cacheDir/preview/`, decrypted blobs zeroed in `finally`) and stream-based image/OCR decoding using `androidx.exifinterface.media.ExifInterface(InputStream)` (PDFs keep `try/finally` temp cleanup for `PdfRenderer`).
- **VX-11 (`MetadataCipher.kt`, `VaultCrypto.kt`, `PinManager.kt`, `VaultRepository.kt`, `AppPreferences.kt`):** Introduced backward-compatible dual-read `enc:v2:` contextual AAD binding (`documents|<id>|title`, `documents|<id>|note`, `document_files|<id>|originalName`, `prefs|recent_searches_json`) while preserving `enc:v1:` and plaintext reads with non-destructive upgrade. Added optional `aad` overloads to `VaultCrypto` and versioned `pin_blob_version = 2` (`PIN_BLOB_AAD`) in `PinManager` with legacy v1 upgrade on unlock.
- **VX-12 (`KeystoreSecurityInspector.kt` [new], `VaultCrypto.kt`, `PasskeyKeystore.kt`, `PasswordVaultRepository.kt`, `StorageCodec.kt`, `VaultXApp.kt`, `PasswordsScreen.kt`, `PasskeyCredentialActivity.kt`):** Added runtime `KeyInfo` inspection (`STRONGBOX`, `TEE`, `SOFTWARE`, `UNKNOWN`) and updated hardcoded `"hardware-backed"` claims to report actual verified Keystore protection tier.

### Batch D — WebAuthn Hardening & Atomic Storage Recovery (`VX-14`, `VX-16`)
- **VX-14 (`PasskeyWebAuthn.kt`):** Added Unicode IDN normalization via `IDN.toASCII`, strict rejection of web-origin paths (incl. `/`), queries, fragments, trailing dots, and invalid ports, plus canonical Base64URL re-encoding validation for `android:apk-key-hash:` digests.
- **VX-16 (`AtomicFileWriter.kt`, `PasswordVaultRepository.kt`):** Replaced destructive `.bak` deletion with `.bak.tmp` → `fsync` → atomic move, atomic `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` with parent-directory `fsync`, empty-primary guard (never overwrites valid `.bak`), and integrity-predicate fallback (`readBytesWithFallback(storeFile, ::isValidEnvelopeBytes)`).

### Verification
- `./gradlew testDebugUnitTest --offline --rerun-tasks`: **89 tests (+8 new in `Phase11Tier2SecurityTests`), 0 failures, 0 errors, 0 skipped**.
- `./gradlew lintDebug --offline`: **0 errors, 28 warnings** (`[ExifInterface]` eliminated; 1 minor `[ModifierParameter]` style warning on `RecentsScreen.kt:45`).
- `./gradlew assembleDebug --offline`: **BUILD SUCCESSFUL**.

---

## Phase 10: HIGH-Severity Security Fixes + Official PSL (commit `5fb8d6a`, 2026-12-24)

No database schemas, backup formats, encrypted file formats, signing keys, release credentials, or Tier 2/3 items were modified.

### Official Mozilla Public Suffix List (VX-01 Completion)
- Bundled official `app/src/main/assets/public_suffix_list.dat` (`355,944` bytes):
  - Source: `https://publicsuffix.org/list/public_suffix_list.dat` (MPL-2.0)
  - Version: `2026-12-23_14-22-00_UTC`
  - Commit: `fb7b2f6c14cfb03225337305b59adbc9a0fadc1e`
  - SHA-256: `1e517643606d13f3eff2f0b10e76e2617a257784f0737cd1e75e11134b6b52c7`
  - Rule counts: `6,953` ICANN, `3,684` PRIVATE (`10,637` total; `326` wildcard, `8` exception, `459` IDN).
- Replaced the temporary static subset in `PublicSuffixRules` (`AutofillBrowserVerifier.kt`) with a full pure-Kotlin parser implementing the formal PSL algorithm (ICANN & PRIVATE sections, wildcard `*.`, exception `!`, default `*`, `IDN.toASCII` Punycode normalization, fail-closed when unloaded).
- Updated `AutofillBrowserVerifier.normalizeWebDomain()` to normalize IDN hosts and preserve `www.` on exception domains (e.g., `www.ck`).
- Initialized `PublicSuffixRules.ensureLoaded(this)` in `VaultXApplication.onCreate()`.
- Updated `SecurityAuditRegressionTests.kt` and `PasskeySupportTests.kt` to load the bundled official PSL asset and assert wildcard, exception, PRIVATE, ICANN, IDN, unknown-TLD, SHA-256/metadata, and fail-closed unloaded behavior.

### Security Fixes Implemented (Phase 10 HIGH)
- **VX-01 (`PasswordVaultRepository.kt`, `AutofillBrowserVerifier.kt`, `VaultXApplication.kt`, `assets/public_suffix_list.dat`):** Removed unsafe `com.<brand>.*` package-prefix matching, reverse-subdomain matching (`urlHost.endsWith(".$target")`), and `entryTitle` fallback; added explicit `isWebDomain: Boolean = false` parameter, exact native Android package matching (including `androidapp://`), and official Mozilla PSL validation.
- **VX-02 (`AutofillBrowserVerifier.kt` [new], `VaultXAutofillService.kt`):** Added certificate-pinned browser identity verification with `VERIFIED_BROWSERS` intentionally empty (fail-closed — zero guessed fingerprints); unknown browsers/apps and embedded WebViews fall back to exact package matching. Scoped `webDomain` extraction to password/username ancestor chain, added `cancellationSignal.isCanceled` guards, and surfaced matched target in `RemoteViews` subtitle. Uses current active signing cert (`lastOrNull()` on API 28+ rotation history).
- **VX-03 (`PasskeyWebAuthn.kt`, `PasskeyKeystore.kt`, `VaultXCredentialProviderService.kt`, `PasskeyCredentialActivity.kt`, `PasswordVaultRepository.kt`):** Enforced strict `(rpId, callerOrigin)` binding in `filterUsableForRp()`, `isExcluded()`, `onBeginGetCredentialRequest()`, and `PasskeyCredentialActivity`. Implemented persistent atomic `reserveNextPasskeySignCount()` inside the repository mutex before signing `authData` (with uint32 overflow check). Tightened `validateRpIdAndOrigin()` (32-byte Base64URL SHA-256 check for Android origins; `java.net.URI` + `rawUserInfo == null` + DNS label + `PublicSuffixRules` checks for `https://`). Fixed `onCreate` error return and added Keystore key cleanup on `savePasskey()` failure. Added `selectPrimarySignerCert()` preserving `firstOrNull()` rotation-lineage anchor compatibility.
- **VX-04 (`PasswordVaultRepository.kt`):** Fixed `changeMasterPassword()` via pure helper `reencryptEnvelope()` to always decrypt and re-encrypt the actual stored envelope ciphertext from disk, validate JSON before overwriting, preserve locked/unlocked state, and preserve the 256-bit `vaultKey` (keeping enrolled biometric wrappers compatible).

### Tests Added / Updated
- `SecurityAuditRegressionTests.kt` (8 tests, +2 new)
- `PasskeySupportTests.kt` (7 tests, +2 new)

### Verification
- `./gradlew testDebugUnitTest --offline --rerun-tasks`: **81 tests, 0 failures, 0 errors, 0 skipped** (26/26 tasks executed, `2026-12-24T07:06:07Z`–`07:06:10Z`).
- `./gradlew lintDebug --offline`: **0 errors, 28 warnings** (0 warnings in Phase 10 modified/added files).

### Pending
- Awaiting review and further approval before implementing Tier 2/3 findings or pinning independently verified official browser signing certificates in `AutofillBrowserVerifier.VERIFIED_BROWSERS`.

---

## Report-Only Audit Phase (2026-12-24)

**No application source files, build scripts, signing keys, or user data were modified in this phase.**

### Added (Documentation Only)
- `SECURITY_AUDIT_REPORT.md` — Comprehensive phase-by-phase security audit report for VAULTX `v0.2.0` (commit `537e142`).
- `SECURITY_FINDINGS.md` — 32 detailed findings (`4 HIGH`, `10 MEDIUM`, `13 LOW`, `5 INFORMATIONAL`).
- `SECURITY_REMEDIATION_PLAN.md` — Prioritized minimal-risk remediation plan.
- `SECURITY_TEST_RESULTS.md` — Baseline unit test inventory (`77` tests), Android Lint findings (`0` errors, `28` warnings), release APK signature check (v2 only), and merged manifest review.
- `SECURITY_CHANGELOG.md` — This changelog.
