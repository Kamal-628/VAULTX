# VAULTX — Detailed Security Findings Catalog

Every finding below is verified directly against the v0.2.0 source code (commit `537e142`). Confirmed vulnerabilities are clearly distinguished from potential risks and informational observations.

---

## HIGH Severity Findings

### VX-01 — Autofill & Credential Matcher Allows Brand-Prefix Package Spoofing and Public-Suffix Matching
- **Severity:** HIGH (Confirmed Vulnerability)
- **Affected file:** [PasswordVaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordVaultRepository.kt#L452-L478)
- **Exact location:** `PasswordVaultRepository.matchesAutofillTarget()` lines 464–473
- **Description:**
  1. The Android package heuristic checks `if (urlParts.size == 2 && targetParts.size >= 3) { if (sld.length >= 4 && targetParts[0] == tld && targetParts[1] == sld) return true }`. Because Android package names are unverified unless checked via Digital Asset Links (`assetlinks.json`), **any** app whose package starts with `com.<brand>.` matches `https://<brand>.com`.
  2. The reverse-subdomain check `urlHost.endsWith(".$target")` has no Public Suffix List guard, so a target like `co.uk`, `gov.in`, or `co.in` (length >= 3) matches every saved login under that shared public suffix.
- **Attack scenario:** An attacker distributes a sideloaded or malicious app with package name `com.github.helper.login` or `com.paypal.rewards`. When the user taps a login field while VAULTX is unlocked, `VaultXAutofillService` or `VaultXCredentialProviderService` offers and fills the user's real `github.com` or `paypal.com` credentials directly into the attacker's app.
- **Impact:** Credential theft (phishing / malicious app credential harvesting).
- **Reproduction method:** Unit test calling `PasswordVaultRepository.matchesAutofillTarget("com.github.evil.stealer", "https://github.com", "GitHub")` returns `true`; `matchesAutofillTarget("co.uk", "https://bank.co.uk", "Bank")` returns `true`.
- **Recommended fix:**
  - Remove the unverified `com.<brand>.*` package-prefix heuristic; only match exact Android package names stored explicitly on the entry (or verified via Digital Asset Links).
  - Remove the reverse-subdomain branch `urlHost.endsWith(".$target")` (or restrict strictly to valid registrable domains verified against a bundled Public Suffix List; exact host match + `target.endsWith(".$urlHost")` only when `urlHost` is a multi-label non-public-suffix domain).
- **Verification status:** **FIXED & VERIFIED (Phase 10 + Official PSL, 2026-12-24).** Removed `com.<brand>.*` package-prefix heuristic, reverse-subdomain `urlHost.endsWith(".$target")`, and `entryTitle` fallback; added explicit `isWebDomain: Boolean = false` parameter and exact native package matching (including `androidapp://`). Replaced the temporary static subset with the **official Mozilla Public Suffix List** bundled offline at `app/src/main/assets/public_suffix_list.dat` (Source: `https://publicsuffix.org/list/public_suffix_list.dat`, MPL-2.0, Version: `2026-12-23_14-22-00_UTC`, Commit: `fb7b2f6c14cfb03225337305b59adbc9a0fadc1e`, SHA-256: `1e517643606d13f3eff2f0b10e76e2617a257784f0737cd1e75e11134b6b52c7`, `6,953` ICANN + `3,684` PRIVATE rules, `326` wildcard, `8` exception, `459` IDN). Implements formal PSL algorithm (ICANN & PRIVATE sections, wildcard `*.`, exception `!`, default `*`, and `IDN.toASCII` normalization) with fail-closed behavior when unloaded, initialized in `VaultXApplication.onCreate()`. Covered by `SecurityAuditRegressionTests` (SHA-256, version/commit, ICANN, PRIVATE, wildcard, exception, IDN, `co.uk`, `gov.in`, unknown TLD, and unloaded fail-closed tests) and `PasskeySupportTests`.

---

### VX-02 — Autofill Service Trusts Unverified `ViewNode.webDomain` From Any Calling App
- **Severity:** HIGH (Confirmed Vulnerability)
- **Affected file:** [VaultXAutofillService.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/VaultXAutofillService.kt#L50-L55)
- **Exact location:** `VaultXAutofillService.onFillRequest()` line 50 & `walk()` lines 107–109
- **Description:** `VaultXAutofillService` extracts `node.webDomain` from the `AssistStructure` and prefers it over `structure.activityComponent?.packageName` without checking whether the calling package is a verified browser supporting Autofill web-domain delegation.
- **Attack scenario:** A malicious native Android app embeds a custom view or `WebView` and reports `webDomain = "github.com"` via `ViewStructure.setWebDomain("github.com")`. When VAULTX is unlocked, it serves the user's `github.com` credentials into the malicious app.
- **Impact:** Credential theft by any installed app while the vault is unlocked.
- **Reproduction method:** Inspect `VaultXAutofillService.kt:50`: `val target = fields.webDomain ?: structure.activityComponent?.packageName.orEmpty()` has no browser package/signing-certificate verification.
- **Recommended fix:**
  - Only trust `fields.webDomain` when `structure.activityComponent?.packageName` is on a curated allowlist of browsers verified by signing-certificate SHA-256 digest (or display an explicit warning / require `Dataset` user confirmation showing the actual calling app package name).
  - For non-browser native apps, match strictly against `structure.activityComponent?.packageName`.
  - Optionally support `Dataset.Builder` with `setAuthentication(...)` or Android Autofill compatibility flags.
- **Verification status:** **FIXED & VERIFIED (Phase 10, 2026-12-24) — Fail-Closed.** Added `AutofillBrowserVerifier` checking calling package + current active signing cert SHA-256 (`lastOrNull()` in rotation history on API 28+, `GET_SIGNATURES` fallback on API 26–27). `VERIFIED_BROWSERS` is intentionally **EMPTY** (zero guessed/unverified fingerprints), so all callers currently fail closed to exact Android package matching (`isWebDomain = false`). Scoped `webDomain` extraction to password/username ancestor chain, added `cancellationSignal.isCanceled` guards, and surfaced matched target in `RemoteViews` subtitle. Covered by `SecurityAuditRegressionTests.browserVerifierFailsClosedAndBlocksUnverifiedCertsAndMalformedWebDomains`. **Remaining item:** Independently verify official browser signing cert SHA-256 fingerprints before populating `VERIFIED_BROWSERS` to re-enable browser `webDomain` autofill.

---

### VX-03 — Passkey Lookup & Assertion Signing Do Not Bind `record.origin == callerOrigin` or Asset Links
- **Severity:** HIGH (Confirmed Vulnerability)
- **Affected files:**
  - [PasskeyCredentialActivity.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyCredentialActivity.kt#L212-L220) (lines 212–220, 387–394, 658–680)
  - [VaultXCredentialProviderService.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/VaultXCredentialProviderService.kt#L145-L155)
  - [PasskeyWebAuthn.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyWebAuthn.kt#L64-L78)
- **Exact location:** `VaultXCredentialProviderService.onBeginGetCredentialRequest()`, `PasskeyCredentialActivity.resolveCreateOrigin()` / `resolveGetOrigin()`, `PasskeyWebAuthn.validateRpIdAndOrigin()`
- **Description:**
  1. `PasskeyWebAuthn.validateRpIdAndOrigin()` accepts **any** `android:apk-key-hash:<32..64 chars>` string for **any** `rpId`.
  2. When filtering stored passkeys for sign-in or `excludeCredentials`, neither `VaultXCredentialProviderService` nor `PasskeyCredentialActivity` checks `record.origin == callerOrigin` (or verifies `assetlinks.json` binding the calling APK certificate to `rpId`).
  3. On registration (`resolveCreateOrigin`), any native app can register a passkey claiming an arbitrary `rpId`.
- **Attack scenario:**
  - A malicious Android app calls Credential Manager requesting `rpId = "example.com"`.
  - While VAULTX is unlocked, VAULTX surfaces the user's real `example.com` passkey (`rpName`, `userName`, `lastUsedAt`) in the system picker.
  - On registration, calling `excludeCredentials` acts as a credential/account existence oracle (`InvalidStateError`).
  - If the user approves the prompt (social engineering/confusion), VAULTX increments `signCount` (potentially causing clone-detection lockout on the real RP) and returns a signed assertion containing the attacker app's `android:apk-key-hash:<attackerCert>` origin. While compliant RPs reject the mismatched origin, non-strict RPs can suffer full auth bypass.
- **Impact:** Cross-app metadata disclosure, credential existence oracle, `signCount` desynchronization/DoS, and auth bypass against misconfigured RPs.
- **Reproduction method:** Review `PasskeyWebAuthn.filterUsableForRp()` (only checks `rpId` and `allowIds`, ignores `origin`) and `PasskeyCredentialActivity.kt:387–394` (never compares `record.origin == originInfo.first`).
- **Recommended fix:**
  - Enforce `record.origin == callerOrigin` when filtering usable native-app passkeys in `VaultXCredentialProviderService` and `PasskeyCredentialActivity` (only relax when Digital Asset Links `assetlinks.json` is verified with strict caching, since offline-first VAULTX does not perform unprompted network calls).
  - Scope `isExcluded()` to matching `(rpId, origin)` when origin is unverified against Asset Links.
  - Clearly display the calling app's package name and origin hash in the passkey confirmation UI so users can verify the caller.
- **Verification status:** **FIXED & VERIFIED (Phase 10, 2026-12-24).** Enforced strict `(rpId, callerOrigin)` binding in `PasskeyWebAuthn.filterUsableForRp()` and `isExcluded()`, `VaultXCredentialProviderService.onBeginGetCredentialRequest()`, and `PasskeyCredentialActivity`. Implemented persistent atomic `reserveNextPasskeySignCount()` under the repository mutex BEFORE constructing/signing `authData` (with `MAX_SIGN_COUNT` guard). Tightened `validateRpIdAndOrigin()` (exact 32-byte Base64URL SHA-256 for Android origins; `java.net.URI` + `rawUserInfo == null` + DNS label + `PublicSuffixRules` checks for `https://` web origins). Fixed `onCreate` error return and orphan Keystore key deletion on `savePasskey()` failure. Added `PasskeyKeystore.selectPrimarySignerCert()` preserving `firstOrNull()` rotation-lineage anchor compatibility for existing passkeys. Covered by updated & new tests in `PasskeySupportTests` (including concurrent 20-coroutine `signCount` reservation test).

---

### VX-04 — `PasswordVaultRepository.changeMasterPassword()` Overwrites Vault With Empty Payload If Called While Locked
- **Severity:** HIGH (Confirmed Latent Data-Loss Vulnerability)
- **Affected file:** [PasswordVaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordVaultRepository.kt#L219-L253)
- **Exact location:** `PasswordVaultRepository.changeMasterPassword()` lines 231–243
- **Description:** `changeMasterPassword()` unwraps `vk` from disk using `currentPassword`, but then serializes `_payload.value` (in-memory state) instead of decrypting the stored envelope or asserting `_unlocked.value == true`. When the vault is locked, `_payload.value` is an empty `PasswordVaultPayload()`. Currently no UI calls `changeMasterPassword()`, making this a latent bug that would cause catastrophic data loss as soon as a "Change Master Password" screen is wired up.
- **Attack scenario:** A future UI or caller invokes `changeMasterPassword(currentPw, newPw)` while the vault is locked (e.g., immediately after process start or timeout). All passwords, wallet cards, TOTP secrets, Wi-Fi creds, notes, and passkey metadata are silently replaced with an empty vault.
- **Impact:** Permanent loss of all password/wallet/TOTP/passkey metadata (recoverable only from `.bak` until the next mutation).
- **Reproduction method:** Review lines 228–241 of `PasswordVaultRepository.kt`: no check on `_unlocked.value` or `activeKey`, and `envelope.ciphertextB64` is never decrypted.
- **Recommended fix:** Inside `changeMasterPassword()`, decrypt the stored envelope payload directly with `PortableCrypto.decryptPayload(envelope, vk, DATA_AAD)` (or `check(_unlocked.value && activeKey != null)`), and re-encrypt that verified payload bytes with the new master password (and consider rotating `vk` — see **VX-23**).
- **Verification status:** **FIXED & VERIFIED (Phase 10, 2026-12-24).** Extracted `PasswordVaultRepository.reencryptEnvelope()` which ALWAYS decrypts the actual stored ciphertext from disk, verifies non-empty valid JSON, re-encrypts those exact bytes under the new password with fresh salt/`keyIv`/`dataIv`, preserves the same 256-bit `vaultKey` (keeping enrolled biometric wrappers compatible), and updates `activeHeader` ONLY when `_unlocked.value && activeKey != null` (leaving locked vaults locked). Covered by `SecurityAuditRegressionTests.reencryptEnvelopePreservesAllDataAndVaultKeyWithoutInMemoryPayload`.

---

## MEDIUM Severity Findings

### VX-05 — `suppressLock` Bypasses Auto-Lock Timeout & Timeout Lock Skips Cache Eviction
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [VaultXApp.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/VaultXApp.kt#L113-L193)
  - [LockScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/LockScreen.kt#L67-L85)
- **Exact location:** `VaultXApp.kt:113, 175–186, 297, 304, 311, 513, 557, 636`; `LockScreen.kt:71–78`
- **Description:**
  1. Before launching external pickers/shares/biometric prompts/settings, `suppressLock` is set to `true`. On `ON_STOP`, `LockOnBackground` clears `suppressLock` and **does not** call `authSession.onAppBackgrounded()`. If the user backgrounds the app from that external activity or stays away indefinitely, `backgroundedAtMonoMs` stays `0L`, so `onAppResumed()` returns `false` (never locks, even when `lockTimeoutSeconds == 0`).
  2. When timeout lock *does* fire in `onResumed` (`VaultXApp.kt:181–186`), it calls `pwRepo.lock()` and `vm.lockNow()`, but does **not** call `repo.clearSharedCache()` (unlike `lockEverything()` at lines 116–123).
- **Attack scenario:** User taps Share/Import/Settings, switches to another app or puts the phone down, and later returns or hands the unlocked phone to someone else: VAULTX remains unlocked beyond the configured timeout, and previously shared decrypted documents remain in `cacheDir/shared/`.
- **Impact:** Auto-lock timeout bypass and residual plaintext cache exposure.
- **Reproduction method:** Trace `LockScreen.kt:71–76` and `AuthSessionManager.kt:64–66` (`if (leftAt <= 0L) return false`).
- **Recommended fix:**
  - Replace unconditional skip with a short grace deadline (e.g., record `suppressedAtMonoMs` and still expire if backgrounded longer than a bounded grace period like 2 minutes, or clear `suppressLock` and start tracking normally on the next `ON_STOP` / resume).
  - Extract a shared `clearSensitiveCaches()` call invoked in both `lockEverything()` and `onResumed()` timeout expiry (also clearing `SecureClipboard` — see **VX-18**).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** `AuthSessionManager` now records `backgroundedAtMonoMs` and `suppressedAtMonoMs` on suppressed `ON_STOP`, bounding external-intent grace to `DEFAULT_SUPPRESS_GRACE_MS` (120s, or user timeout when longer). `VaultXApp.onResumed()` now calls `pwRepo.lock()`, `repo.evictMemoryCaches()`, `repo.clearSharedCache()`, and `vm.lockNow()` on timeout expiry; `galleryPicker`/`filePicker` callbacks also clear `suppressLock`. Covered by `Phase11Tier2SecurityTests.authSessionBoundsSuppressedBackgroundDurationAndLocksOnExpiry`. (Clipboard clearing on lock remains in Tier 3 **VX-18**.)

---

### VX-06 — Missing `FLAG_SECURE` on Sensitive Dialogs and Bottom Sheets
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [WalletScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/wallet/WalletScreen.kt#L246) (`GlassBottomSheet` line 246, `WalletCardEditorDialog` line 372)
  - [PasswordsScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordsScreen.kt#L546) (passkey detail line 546, delete line 590, `EntryEditorDialog` line 1703)
  - [BackupScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/BackupScreen.kt#L1203) (`PassphraseDialog` line 1203, restore gate dialog line 1105)
  - [SettingsScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/SettingsScreen.kt#L527) (`SetupPinDialog` line 527, `VerifyPinDialog` line 555, `ChangePinDialog` line 581)
  - [DocumentDetailScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/DocumentDetailScreen.kt#L768) (`EditDocumentDialog` line 768)
- **Description:** On Android, Jetpack Compose `Dialog`, `AlertDialog`, and `ModalBottomSheet` create separate `Window` instances that do **not** inherit `FLAG_SECURE` from `MainActivity`'s window. `WalletCardEditorDialog` uses `GlassDialog(onDismissRequest = onDismiss, fullScreen = false)` without passing `flagSecureEnabled` (defaults to `false`). None of the `AlertDialog`s or `GlassBottomSheet` invoke `ProtectDialogWindow(flagSecureEnabled)`.
- **Attack scenario:** While "Block Screenshots" (`flagSecureEnabled = true`, default) is enabled, a screenshot or screen-recording app (or Android recents thumbnail / screen-share) can capture full unmasked bank card numbers in `WalletCardEditorDialog` or the Wallet detail sheet, revealed passwords/TOTP secrets in `EntryEditorDialog`, or document titles/notes in `EditDocumentDialog`.
- **Impact:** Visual leakage of sensitive credentials, bank card numbers, and document metadata despite user enabling "Block Screenshots".
- **Reproduction method:** Inspect `GlassComponents.kt:804` (`flagSecureEnabled: Boolean = false`) and call sites listed above.
- **Recommended fix:**
  - Thread `flagSecureEnabled` to `WalletScreen`, `GlassBottomSheet`, `WalletCardEditorDialog`, `EntryEditorDialog`, `PassphraseDialog`, PIN dialogs, passkey detail dialog, and `EditDocumentDialog`, applying `ProtectDialogWindow(flagSecureEnabled)` inside each window.
  - Default `GlassDialog.flagSecureEnabled` to `true` (or make it a required parameter) so future dialogs fail safe.
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Eliminated every `flagSecureEnabled: Boolean = false` default across the codebase (`GlassDialog`, `GlassBottomSheet`, `PasswordsScreen`, `PasswordDetailDialog`, `SecurityRecommendationsDialog`, `PasswordGeneratorDialog`, `AuthenticatorDialog`, `BackupDialog`, `SettingsDialog`, `DocumentDetailDialog`, `SearchDialog`, `ImportReviewDialog`, `WalletScreen`, `RecentsScreen`, `DeleteConfirmDialog`). Applied `ProtectDialogWindow(flagSecureEnabled)` to all sensitive dialogs/sheets including newly identified `AddTotpDialog` (`AuthenticatorScreen.kt`), `showInfo`/`showShareChooser` (`DocumentDetailScreen.kt`), restore gate/empty-confirm/OAuth info (`BackupScreen.kt`), `pendingCsvPreview` (`PasswordsScreen.kt`), theme/timeout/licences (`SettingsScreen.kt`), and import `ModalBottomSheet` (`VaultXApp.kt`). Covered by `Phase11Tier2SecurityTests.noDialogOrScreenDefaultsFlagSecureEnabledToFalse`. (Runtime window flag verification requires Android device/Robolectric test.)

---

### VX-07 — Plaintext Document Staging in Cache During Backup, Preview, and Sharing
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [DriveBackupManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt#L187-L194)
  - [VaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/VaultRepository.kt#L472-L522)
- **Exact location:** `DriveBackupManager.buildEncryptedArchive()` lines 185–197; `VaultRepository.readableTempFile()` lines 472–500; `VaultRepository.withPlainFile()` lines 503–522
- **Description:**
  1. When creating an encrypted backup, `DriveBackupManager` calls `docRepo.readableTempFile(file, share = false)`, which decrypts every Privacy Mode document onto disk in `cacheDir/preview/` before calling `temp.readBytes()`. If the process crashes or is killed mid-backup, decrypted plaintext documents remain in `cacheDir/preview/` until the next launch's `tidy()`.
  2. When sharing a document, `readableTempFile(file, share = true)` writes a plaintext copy to `cacheDir/shared/`. Old files are only pruned after 10 minutes *when `share` is invoked again*, on explicit "Lock Now", on "Clear Temporary Cache", or on next launch.
  3. For encrypted images in `withPlainFile`, decrypting to disk is unnecessary (`BitmapFactory.decodeStream` and API 24+ `androidx.exifinterface.media.ExifInterface(InputStream)` work directly on streams).
- **Attack scenario:** On a device with filesystem access (or forensic extraction / crash during backup), Privacy Mode documents exist unencrypted in `cacheDir/preview/` or `cacheDir/shared/`.
- **Impact:** Undermines Privacy Mode guarantees by leaving plaintext copies in app cache.
- **Reproduction method:** Inspect `DriveBackupManager.kt:187–190` and `VaultRepository.kt:489–495`.
- **Recommended fix:**
  - In `DriveBackupManager.buildEncryptedArchive()`, read decrypted bytes straight from `docRepo.readFileBytes(file)` (streaming `codecFor(file.isEncrypted).wrapInput(...)` in memory without writing to `cacheDir/preview/`).
  - For `withPlainFile` image previews/OCR, decode directly from the decrypting stream (avoiding disk temp files except for `PdfRenderer`, which requires a seekable `fd`).
  - Clear `cacheDir/shared/` and `cacheDir/preview/` on auto-lock timeout (**VX-05**) and schedule a WorkManager / foreground cleanup or shorten TTL for shared files (while keeping enough time for the receiving app to read the URI).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Added bounded `VaultRepository.readFileBytes()` used by `DriveBackupManager.buildEncryptedArchive()` (zero plaintext staged in `cacheDir/preview/`, decrypted `blob.contentBytes` zeroed in `finally`). Migrated image thumbnails/pages and picked-image OCR decoding to stream-based decoding via `androidx.exifinterface.media.ExifInterface(InputStream)` (no disk temp file for images; PDFs keep `withPlainFile` / `pick-*.pdf` cleaned in `finally` for `PdfRenderer`). Timeout lock now clears both preview and shared caches (**VX-05**). (`cacheDir/shared/` remains inherent to `FileProvider` external sharing.)

---

### VX-08 — Unbounded File Reads Before Size Limits (Backup Restore & CSV Import)
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [BackupScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/BackupScreen.kt#L381)
  - [PasswordsScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordsScreen.kt#L237)
- **Exact location:** `BackupScreen.kt:381` (`it.readBytes()`); `PasswordsScreen.kt:237` (`it.readText()`)
- **Description:** Both file-import launchers read the entire user-selected URI completely into heap memory **before** `BackupArchiveCodec.MAX_ARCHIVE_BYTES` (128 MiB) or `CsvImporter.MAX_CSV_BYTES` (5 MB) is checked.
- **Attack scenario:** Selecting a very large or maliciously crafted file crashes the app with `OutOfMemoryError` (DoS).
- **Impact:** Application crash / DoS during restore or CSV import.
- **Reproduction method:** Inspect `BackupScreen.kt:381` and `PasswordsScreen.kt:237`; neither uses a bounded stream reader.
- **Recommended fix:** Implement a shared `readBytesBounded(input: InputStream, maxBytes: Int)` helper (matching `HttpsDriveTransport.readBounded`) and apply it to both backup restore (`MAX_ARCHIVE_BYTES`) and CSV import (`MAX_CSV_BYTES`).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Added `BoundedStreamReader` (`readBytesBounded` / `readTextBounded`) in `storage/BoundedStreamReader.kt`, stopping immediately when exceeding `maxBytes` and zeroing scratch buffers. Applied to `BackupScreen.kt` (`MAX_ARCHIVE_BYTES`), `PasswordsScreen.kt` (`MAX_CSV_BYTES`), and `GoogleDriveClient.kt` (reusing shared helper). Covered by `Phase11Tier2SecurityTests.boundedStreamReaderEnforcesExactByteLimitWithoutReadingExcess`.

---

### VX-09 — Incomplete Integrity & Schema Validation During Backup Restore
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [BackupArchiveCodec.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/BackupArchiveCodec.kt#L228-L265)
  - [DriveBackupManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt#L260-L300)
- **Exact location:** `BackupArchiveCodec.deserializeBundle()` lines 234–260
- **Description:** On restore, `BackupArchiveCodec` checks `SAFE_ID_REGEX` on `id` and `ALLOWED_MIMES` on `mime`, and `DriveBackupManager` checks canonical path containment (good). However, `deserializeBundle()` does **not** verify:
  1. Actual file content magic bytes match the declared `mime` (`VaultRepository.detectMime(data, data.size) == mime`).
  2. `VaultRepository.sha256Hex(data)` matches `meta.sha256` (when non-blank).
  3. `meta.sizeBytes == data.size.toLong()` and `data.size <= VaultRepository.MAX_DOCUMENT_BYTES`.
  4. `documentId` matches `SAFE_ID_REGEX` and references a valid document in `bundle.documents` (plus `d.id` validated against `SAFE_ID_REGEX`).
- **Attack scenario:** A malformed or crafted `.vaultx` backup archive (e.g., encrypted by a malicious sender or corrupted before encryption) embeds arbitrary binary content claiming `image/png`, mismatched `sha256`, or oversized `sizeBytes` metadata.
- **Impact:** Corrupted/spoofed files stored in the vault, misleading storage sizes, or broken duplicate detection.
- **Reproduction method:** Review `BackupArchiveCodec.kt:238–258`.
- **Recommended fix:** Enforce magic-byte validation (allowing legacy test synthetic bytes only if explicitly opted out or updating test fixtures to valid headers), SHA-256 verification when `sha256` is a 64-char hex digest, `sizeBytes = data.size.toLong()`, `MAX_DOCUMENT_BYTES`, and `SAFE_ID_REGEX` on `documentId` and `doc.id`.
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** `BackupArchiveCodec.deserializeBundle()` now strictly validates `doc.id` (`SAFE_ID_REGEX`), `doc.category` (`DocumentCategories.ALL`), `file.documentId` (`SAFE_ID_REGEX` + must reference an existing document in `docs`), `file.role` (`FileRole` allowlist), `data.size` (`1..MAX_DOCUMENT_BYTES`), MIME magic bytes (`VaultRepository.detectMime(data, data.size) == mime`), `sizeBytes == data.size.toLong()`, and constant-time SHA-256 check (`MessageDigest.isEqual`; malformed non-64-hex digests rejected; blank digest computed from content). Manifest SHA-256 check also uses `MessageDigest.isEqual`. Updated placeholder test hashes in `VaultXUltimateTests`, `AuditRegressionTests`, and `FullBackupAuditTests` to real SHA-256 digests. Covered by `Phase11Tier2SecurityTests.backupCodecRejectsInvalidDocIdCategoryRoleMimeHashAndSize`.

---

### VX-10 — Deprecated Platform `android.media.ExifInterface` Usage
- **Severity:** MEDIUM (Confirmed Vulnerability — Lint Warning)
- **Affected file:** [VaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/VaultRepository.kt#L8)
- **Exact location:** Import line 8; `applyExifOrientation()` line 608
- **Description:** Android Lint explicitly flags `[ExifInterface]`: the platform `android.media.ExifInterface` has known security bugs in older Android versions. The app parses user-imported image files (potentially untrusted).
- **Attack scenario:** Importing a crafted JPEG/WebP containing malformed EXIF tags could trigger parser bugs on unpatched OS versions.
- **Impact:** Potential parser crash or memory-safety issue on older Android versions.
- **Reproduction method:** Confirmed directly in `app/build/reports/lint-results-debug.txt:1–8`.
- **Recommended fix:** Add `androidx.exifinterface:exifinterface` and migrate `VaultRepository.kt` to `androidx.exifinterface.media.ExifInterface` (which also supports `InputStream`, helping fix **VX-07**).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Migrated `VaultRepository.kt` to `androidx.exifinterface.media.ExifInterface` (including stream-based EXIF reading for **VX-07**). Fresh `lintDebug` confirms **`0` `[ExifInterface]` warnings**. **Offline dependency note:** Adding a direct coordinate line to `app/build.gradle.kts` triggered an offline metadata miss, so the build currently uses the already-cached transitive `androidx.exifinterface:exifinterface:1.3.2` (via `com.google.mlkit:vision-common:17.3.0`); pinning an explicit direct version (`1.3.7` or newer) can be done during the next online dependency pass.

---

### VX-11 — Static AAD in `MetadataCipher` & Missing AAD in `PinManager` / `VaultCrypto`
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [MetadataCipher.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/MetadataCipher.kt#L52-L78)
  - [VaultCrypto.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/VaultCrypto.kt#L70-L95)
  - [PinManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/PinManager.kt#L129-L155)
- **Description:**
  1. `MetadataCipher` uses a single constant AAD `"vaultx:docmeta:v1"` for all documents, columns (`title`, `note`, `originalName`), and `recent_searches_json`. An attacker with write access to SQLite/SharedPreferences can transplant encrypted values across rows or columns and decryption succeeds silently.
  2. `VaultCrypto.encrypt()` / `decrypt()` do not accept AAD, so `PinManager`'s `pin_blob` is encrypted without context-binding AAD.
- **Attack scenario:** On a rooted device or via local backup tampering, ciphertext from `recent_searches_json` or document A's `note` is copied into document B's `title`, or `pin_blob` is substituted.
- **Impact:** Reduced ciphertext integrity binding (cross-row/cross-column substitution possible).
- **Reproduction method:** Inspect `MetadataCipher.kt:52` and `VaultCrypto.kt:85–93`.
- **Recommended fix:**
  - Introduce `enc:v2:` format in `MetadataCipher` binding `table|rowId|column` into AAD while keeping `enc:v1:` decryption for full backward compatibility.
  - Add optional `aad: ByteArray?` overloads to `VaultCrypto` and bind `"vaultx:pin:v1"` in `PinManager` (with fallback for existing v1 blobs).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Added dual-read `enc:v2:` format to `MetadataCipher` binding `vaultx:docmeta:v2|<contextAad>` (`documents|<id>|title`, `documents|<id>|note`, `document_files|<id>|originalName`, `prefs|recent_searches_json`) while preserving `enc:v1:` and plaintext read compatibility; `VaultRepository.migratePlaintextMetadataIfNeeded()` and `AppPreferences` upgrade readable legacy records non-destructively. Added optional `aad: ByteArray?` overloads to `VaultCrypto` and versioned `pin_blob_version = 2` with `PIN_BLOB_AAD = "vaultx:pin:v2"` in `PinManager` (reading legacy v1 un-AAD'd blobs and upgrading transparently on next successful unlock). Wrapped `plain.fill(0)` in `finally`. Covered by `Phase11Tier2SecurityTests.metadataCipherV2BlocksCrossRowAndColumnSubstitutionAndMigratesLegacy`.

---

### VX-12 — Unverified Keystore Hardware-Backing Claims (No `KeyInfo` Security Level Check)
- **Severity:** MEDIUM (Confirmed Gap / Assurance Risk)
- **Affected files:**
  - [VaultCrypto.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/VaultCrypto.kt#L14-L59)
  - [PasskeyKeystore.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyKeystore.kt#L17-L60)
  - [StorageCodec.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/StorageCodec.kt#L38)
  - [PasswordsScreen.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordsScreen.kt#L492)
- **Description:** Comments and UI strings describe keys as `"hardware-backed"` / `"Hardware-bound"`, yet no code queries `KeyFactory`/`SecretKeyFactory.getKeySpec(..., KeyInfo::class.java)` to inspect `securityLevel` (API 31+: `SECURITY_LEVEL_STRONGBOX`, `SECURITY_LEVEL_TRUSTED_ENVIRONMENT`, `SECURITY_LEVEL_SOFTWARE`) or `isInsideSecureHardware` (API 26–30). `StorageCodec.kt:38` only checks `keyset.isUsingKeystore`, which is `true` even for software-backed Android Keystore implementations.
- **Attack scenario:** On budget devices, emulators, or broken-TEE ROMs, users believe keys are TEE/StrongBox-protected when they are actually software-backed.
- **Impact:** Misleading security assurance; no runtime visibility into actual protection level.
- **Reproduction method:** Grep confirms zero references to `KeyInfo`, `securityLevel`, or `isInsideSecureHardware` across the codebase.
- **Recommended fix:** Add a read-only `KeystoreSecurityInspector` returning `STRONGBOX`, `TEE`, `SOFTWARE`, or `UNKNOWN` (plus optional StrongBox generation with fallback to TEE), and display the *actual* verified level accurately in Settings / Passkey details.
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** Added `KeystoreSecurityInspector` (`STRONGBOX`, `TEE`, `SOFTWARE`, `UNKNOWN`) inspecting `KeyInfo.securityLevel` (API 31+) and `isInsideSecureHardware` (API 26–30), wired into `VaultCrypto.securityLevel()`, `PasswordVaultRepository.biometricKeySecurityLevel()`, and `PasskeyKeystore.securityLevel()`. Updated misleading hardcoded `"hardware-backed"` messages in `StorageCodec.kt`, `VaultXApp.kt`, `PasswordsScreen.kt`, and `PasskeyCredentialActivity.kt` to report actual verified Keystore protection tier. Covered by `Phase11Tier2SecurityTests.keystoreSecurityInspectorClassifiesApi31AndLegacyLevelsAccurately`. (On-device `KeyInfo` readout still requires physical device/emulator testing.)

---

### VX-13 — `PinManager` Concurrency Race, Silent App-Lock Disablement on Pref Loss, and Corrupted-Blob Handling
- **Severity:** MEDIUM (Confirmed Vulnerability)
- **Affected files:**
  - [PinManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/PinManager.kt#L31-L118)
  - [VaultViewModel.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/VaultViewModel.kt#L120-L125)
- **Description:**
  1. `PinManager.verify()` is not synchronized (`@Synchronized` / `Mutex`), so concurrent calls can race `failedAttempts` and lockout timestamps.
  2. When `readStoredSaltAndHash()` returns `null` due to a corrupted/invalidated `pin_blob`, `verify()` returns `PinVerifyResult.Invalid(0, 0L)` without incrementing lockout or distinguishing corruption from wrong PIN.
  3. `VaultViewModel` sets `isLocked = initialSettings.appLockEnabled && initialHasPin`. If `vaultx_auth.xml` is deleted/truncated on a rooted device while `vaultx_organizer_prefs.xml` still has `app_lock_enabled = true`, App Lock silently opens unlocked.
- **Attack scenario:** Rapid concurrent `verify()` invocations bypass attempt counting; clearing `vaultx_auth.xml` bypasses App Lock without wiping data.
- **Impact:** Lockout race condition; silent lock bypass under local file tampering.
- **Reproduction method:** Inspect `PinManager.kt:61–116` and `VaultViewModel.kt:121`.
- **Recommended fix:**
  - Add `@Synchronized` (or a private `Any()` lock) around `setPin`, `verify`, and `changePin`.
  - Introduce a distinct `PinVerifyResult.StorageUnavailable` result when `hasPin()` is true but decryption fails.
  - Detect `appLockEnabled && !hasPin` at startup and warn/lock rather than silently entering unlocked.
- **Verification status:** **FIXED (Phase 11, 2026-12-24; partial JVM test limit).** Serialized all `PinManager` state operations (`hasPin`, `failedAttempts`, `remainingLockoutMs`, `setPin`, `verify`, `changePin`) under a private `stateLock`, added `PinVerifyResult.StorageUnavailable` on missing/corrupted storage (fail closed), handled it across all 4 `VaultViewModel` branches, zeroed `hash`/`migratedHash` in `finally`, and updated `VaultViewModel` + `VaultXApp` so `appLockEnabled && !hasPin` stays locked with an explicit warning instead of silently opening unlocked. *Note:* Direct `PinManager` `SharedPreferences`/Keystore concurrency tests require an Android instrumented/Robolectric test harness (not present in offline dependencies).

---

### VX-14 — WebAuthn Web-Origin Parser Hardening (`validateRpIdAndOrigin`)
- **Severity:** MEDIUM (Confirmed Risk / Defense-in-Depth Gap)
- **Affected file:** [PasskeyWebAuthn.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyWebAuthn.kt#L64-L88)
- **Exact location:** `validateRpIdAndOrigin()` lines 64–78; `isValidDomainLabel()` lines 84–88
- **Description:**
  1. For `https://` web origins, `host` is extracted with naive string slicing instead of `java.net.URI` and is **not** passed through `isValidDomainLabel(host)`. Inputs containing `userInfo` (`@`), backslashes (`\`), or invalid characters can produce parser-differential mismatches.
  2. `rpId` accepts single-label/TLD-like strings (e.g., `"com"`, `"org"`, `"a"`) with no dot/public-suffix check, so `validateRpIdAndOrigin("com", "https://anything.com")` returns `true`.
- **Attack scenario:** If a privileged browser allowlist is enabled in a future release, a malformed `rpId = "com"` or crafted origin containing `\`/`@` could match unintended domains.
- **Impact:** Weakened RP ID / origin validation (currently mitigated for browsers by `EMPTY_ALLOWLIST`, so risk materializes when browser support is enabled).
- **Reproduction method:** Pass `("com", "https://evil.com")` or `("example.com", "https://a\\b.example.com")` to `PasskeyWebAuthn.validateRpIdAndOrigin()`.
- **Recommended fix:** Parse web origins with `java.net.URI`, require `scheme.equals("https", true)`, `rawUserInfo == null`, non-blank `host`, `isValidDomainLabel(host)`, reject IP/trailing-dot/empty labels, and require `rpId` to contain at least one dot (or explicitly allow `localhost` only if desired for local testing).
- **Verification status:** **FIXED & VERIFIED (Phase 10 + Phase 11, 2026-12-24).** Core parser hardening & PSL RP ID validation landed in `5fb8d6a`. Phase 11 closed the remaining residual issues in `PasskeyWebAuthn`: raw Unicode IDN normalization via `IDN.toASCII` (in both `normalizeRpId()` and `validateRpIdAndOrigin()`), strict rejection of paths (including `/`), queries, fragments, trailing dots on origin hosts, and invalid ports, plus canonical Base64URL re-encoding verification on 43-char `android:apk-key-hash:` digests (rejects non-zero unused trailing bits). Covered by `Phase11Tier2SecurityTests.webAuthnValidatesCanonicalOriginsIdnAndCanonicalAndroidKeyHash`.

---

## LOW Severity Findings

### VX-15 — PBKDF2 Iteration Count Below OWASP 2023+ Guideline & Missing Envelope Version Check
- **Affected files:** [PortableCrypto.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/PortableCrypto.kt#L19-L22), lines 141–162; [PinManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/PinManager.kt#L172)
- **Description:** `PortableCrypto.DEFAULT_ITERATIONS = 310_000` and `PinManager.ITERATIONS = 210_000` are below OWASP's current recommendation of `600_000` iterations for PBKDF2-HMAC-SHA256. Also `unwrapKey()` does not validate `header.version` or bind envelope header fields (`format|version|kdf|iterations|salt`) into AAD.
- **Attack scenario:** Offline brute-force cracking of an exfiltrated `passwords.vaultx` or `.vaultx` backup archive runs ~2x faster than at 600,000 iterations.
- **Impact:** Slightly lower offline brute-force resistance for weak user passphrases.
- **Recommended fix:** Plan a backward-compatible v2 envelope format authenticating canonical header metadata in AAD and optionally raising default iterations (benchmark on target low-end devices) or adding Argon2id support. Validate `header.version == expectedVersion` in `unwrapKey()` immediately.
- **Verification status:** **PARTIALLY FIXED (Phase 12, 2026-12-24).** Added `expectedVersion: Int? = null` check to `PortableCrypto.unwrapKey()` and enforced `VERSION = 1` in `PasswordVaultRepository` (`unlock`, `reencryptEnvelope`) and `BackupArchiveCodec.decryptBackup()`. Covered by `Phase12FinalHardeningTests.portableCryptoUnwrapKeyEnforcesExpectedVersion`. *Deferred safely:* Raising `DEFAULT_ITERATIONS` to 600k / adding Argon2id + v2 header-authenticated envelope AAD requires low-end device benchmarking and a dedicated v2 format rollout (kept v1 intact for full backup/vault compatibility).

### VX-16 — `AtomicFileWriter` Non-Atomic `.bak` Handling & Corrupted-Primary Blindness
- **Affected file:** [AtomicFileWriter.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/storage/AtomicFileWriter.kt#L21-L44)
- **Description:** `writeBytes()` deletes `.bak` *before* copying `target` to `.bak` (and lacks `fsync` on `.bak` and `renameTo` fallback). `readBytesWithFallback()` returns the primary file whenever `length() > 0L`, ignoring `.bak` if primary contains corrupted/truncated non-empty JSON.
- **Impact:** Reduced crash-recovery resilience for `passwords.vaultx`.
- **Recommended fix:** Rename/copy safely via a `.bak.tmp` file with `fsync`, avoid deleting `.bak` before new `.bak` is complete, and let callers fall back to `.bak` on parse/decrypt failure (with explicit user warning).
- **Verification status:** **FIXED & VERIFIED (Phase 11, 2026-12-24).** `AtomicFileWriter.writeBytes()` now writes `.tmp` → `flush`/`fd.sync()`, copies non-empty primary to `.bak.tmp` → `flush`/`fd.sync()` → atomic move to `.bak` (never deleting the sole recoverable `.bak` first or overwriting a valid `.bak` with an empty primary), atomically moves `.tmp` → primary via `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`, and best-effort `fsync`s the parent directory via `FileChannel`. `readBytesWithFallback(target, isValid)` now falls back to `.bak` when primary fails the integrity predicate; wired into `PasswordVaultRepository` (`isValidEnvelopeBytes`). Covered by `Phase11Tier2SecurityTests.atomicFileWriterPreservesBackupAndRecoversFromCorruptedPrimary`.

### VX-17 — Encryption Migration Edge Cases (Silent Missing-File Skip & Mixed State)
- **Affected files:** [VaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/VaultRepository.kt#L145-L196), [VaultViewModel.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/VaultViewModel.kt#L238-L244)
- **Description:** Missing source files are skipped silently while `VaultViewModel` still reports `"Privacy Mode enabled — files encrypted"`; mid-migration exceptions leave some rows encrypted and others plaintext; `srcFile.delete()` return value is ignored (leaving plaintext on disk if delete fails until next `tidy()`).
- **Impact:** False user assurance on Privacy Mode completion or residual plaintext files.
- **Recommended fix:** Track `missingCount` and `deleteFailedCount`, surface accurate partial-migration warnings, and check `srcFile.delete()` (scheduling retry cleanup in `tidy()`).
- **Verification status:** **FIXED & VERIFIED (Phase 12, 2026-12-24).** `VaultRepository.migrateEncryption()` now returns `MigrationResult(migratedCount, missingCount, deleteFailedCount)` and checks `srcFile.delete()`. `VaultViewModel.setEncryptionMode()` surfaces accurate partial-migration warnings when any file is missing or old-copy cleanup is pending. Covered by `Phase12FinalHardeningTests.migrationResultReportsMissingAndDeleteFailedCountsAccurately`.

### VX-18 — Clipboard Auto-Clear Lost on Process Death & Not Triggered on Lock
- **Affected files:** [SecureClipboard.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/SecureClipboard.kt#L21-L67), [VaultXApp.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/VaultXApp.kt#L116-L123)
- **Description:** `SecureClipboard` relies solely on an in-process coroutine `delay(30_000L)`. If the app process is killed or the user taps "Lock Now", the copied password/TOTP/card number stays on the clipboard.
- **Impact:** Extended clipboard exposure after lock or process kill.
- **Recommended fix:** Add `clearNowIfOurs(context)` and invoke it in `lockEverything()` and background timeout lock.
- **Verification status:** **FIXED & VERIFIED (Phase 12, 2026-12-24).** Added synchronized `SecureClipboard.clearNowIfOurs(context)` cancelling pending jobs and clearing matching primary clip; invoked in both manual `lockEverything()` and background timeout expiry in `VaultXApp.kt`. Covered by `Phase12FinalHardeningTests.secureClipboardClearsOnlyMatchingTokenAndIsWiredToLockPaths`. (Process-death clearing remains an Android OS limitation.)

### VX-19 — Missing Explicit `network_security_config.xml`
- **Affected file:** [AndroidManifest.xml](file:///home/doom/Projects/VAULTX/app/src/main/AndroidManifest.xml#L18-L26)
- **Description:** While `targetSdk = 35` disables cleartext traffic by default, there is no explicit `res/xml/network_security_config.xml` pinning system-only trust anchors (excluding user-installed CA certs in release builds).
- **Impact:** Minor defense-in-depth gap against device-level TLS interception proxies.
- **Recommended fix:** Add `res/xml/network_security_config.xml` with `cleartextTrafficPermitted="false"` and `<certificates src="system" />` for `<base-config>`.
- **Verification status:** **FIXED & VERIFIED (Phase 12, 2026-12-24).** Added `app/src/main/res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`, system trust anchors only — no user CAs) and wired `android:networkSecurityConfig="@xml/network_security_config"` in `AndroidManifest.xml`. Covered by `Phase12FinalHardeningTests.networkSecurityConfigDisablesCleartextAndPinsSystemTrustOnly`.

### VX-20 — Google Drive Client Buffering, Retry, Validation & Metered-Network Gaps
- **Affected files:** [GoogleDriveClient.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/GoogleDriveClient.kt#L132-L218), [DriveBackupManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt#L158-L164)
- **Description:**
  1. `uploadEncryptedBackup` does not call `validateDriveId(folderId)`.
  2. Builds entire multipart upload in RAM (`bodyStream.toByteArray()`), risking OOM on large backups.
  3. `executeWithRetry` retries immediately with zero exponential backoff and retries non-idempotent `POST` uploads on generic exceptions (could create duplicate backups).
  4. `listBackups` ignores `nextPageToken` (truncates >100 backups).
  5. `isOnWifi()` checks `TRANSPORT_WIFI` without `NET_CAPABILITY_NOT_METERED`.
- **Impact:** OOM on large cloud backups, duplicate backup files, rate-limit hammering, minor metered-hotspot usage.
- **Recommended fix:** Validate `folderId`, add capped exponential backoff only for idempotent `GET`/`DELETE` (or `429`/`503`), support `nextPageToken`, and stream multipart upload bodies directly to `conn.outputStream` when feasible.
- **Verification status:** **FIXED (Phase 12, 2026-12-24; 1 deferred).** Validated `folderId` in `uploadEncryptedBackup()` and `ensureBackupFolder()` responses, blocked path separators/control chars in upload filenames, added `nextPageToken` pagination (capped at 20 pages), restricted retries with capped exponential backoff strictly to idempotent `GET`/`DELETE` (never retrying non-idempotent `POST` uploads), and required `NET_CAPABILITY_NOT_METERED` in `DriveBackupManager.isOnWifi()`. Covered by `Phase12FinalHardeningTests.googleDriveClientValidatesFolderIdPaginatesAndSkipsPostRetries`. *Deferred:* True chunked streaming multipart upload (current payload bounded at 128 MiB; avoids breaking `DriveHttpTransport` interface).

### VX-21 — Passkey Minor Lifecycle & Signer-Selection Issues
- **Affected files:** [PasskeyCredentialActivity.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyCredentialActivity.kt#L116-L117) (lines 116–117, 591–640), [PasskeyKeystore.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyKeystore.kt#L107-L116)
- **Description:**
  1. `PasskeyCredentialActivity.kt:117` calls `finishWithError(isCreate = true, GetCredentialUnknownException(...), null)`, dropping the exception.
  2. `createAndStorePasskey()` does not delete the generated Keystore key if `savePasskey()` fails (orphaned key).
  3. `signCount` is computed as `record.signCount + 1L` outside the repository mutex (race condition on concurrent sign-ins).
  4. `originFromSigningInfo()` uses `signingCertificateHistory?.firstOrNull()` (the *oldest* certificate in rotation history) rather than `lastOrNull()` (current signer) when a key has rotated.
- **Impact:** Lost error reporting, orphaned keys, potential `signCount` regression on concurrent requests, stale rotated signing cert usage.
- **Recommended fix:** Fix exception arg, delete key in `catch`, increment `signCount` atomically inside `PasswordVaultRepository.mutate`, and review/use current signer (`apkContentsSigners` / `lastOrNull()`).
- **Verification status:** **RESOLVED (Items 1–3 fixed in Phase 10 `5fb8d6a`; Item 4 intentionally preserved).** Fixed `isCreate = false` error return, Keystore key cleanup on `savePasskey()` failure, and atomic `reserveNextPasskeySignCount()`. `selectPrimarySignerCert()` intentionally keeps `firstOrNull()` lineage anchor for rotated-key passkey compatibility (covered by `PasskeySupportTests.signingCertificateSelectionPreservesRotationLineageAnchor`).

### VX-22 — Over-Broad ProGuard Rules, v2-Only APK Signing, and Outdated Dependencies
- **Affected files:** [proguard-rules.pro](file:///home/doom/Projects/VAULTX/app/proguard-rules.pro#L1-L15), [build.gradle.kts](file:///home/doom/Projects/VAULTX/app/build.gradle.kts#L36-L116)
- **Description:**
  - Blanket `-keep class ...** { *; }` and `-dontwarn` for Tink, ML Kit, Biometric, Credentials, and GMS Auth reduce R8 shrinking/obfuscation.
  - `app-release.apk` is signed with **v2 only** (v3 is `false`).
  - Dependencies behind latest stable per Android Lint: `activity-compose` (1.10.1), `lifecycle` (2.8.7), `room` (2.6.1), `kotlinx-coroutines-android` (1.9.0); `targetSdk = 35`.
  - Release build silently produces unsigned APK when signing properties are missing (acceptable for CI, worth noting).
- **Impact:** Larger APK, weaker obfuscation, no APK key-rotation support (v3), missed bug/security fixes in dependency patches.
- **Recommended fix:** Tighten ProGuard rules incrementally and verify release build + runtime; enable v3 signing scheme (`enableV3Signing = true`) in `signingConfigs`; schedule routine dependency bumps with full regression testing.
- **Verification status:** **PARTIALLY FIXED (Phase 12, 2026-12-24).** Enabled `enableV2Signing = true` and `enableV3Signing = true` in `app/build.gradle.kts` (`Phase12FinalHardeningTests.releaseSigningEnablesV2AndV3Schemes`). *Deferred safely:* Tightening ProGuard rules and bumping AndroidX/`targetSdk`/direct `exifinterface:1.3.7` require online dependency resolution, release build verification, and device smoke testing across Tink/ML Kit/Biometric/Credentials/GMS Auth.

### VX-23 — No Lockout on Password Vault Unlock & No Key Rotation on Master-Password Change
- **Affected file:** [PasswordVaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordVaultRepository.kt#L129-L134) (and lines 219–253)
- **Description:** Repeated wrong master passwords in `PasswordVaultRepository.unlock()` are slowed only by PBKDF2 (no escalating lockout like `PinManager`). `changeMasterPassword()` re-wraps the same `vaultKey` instead of rotating it (keeps biometric wrapper working, but doesn't revoke a previously exposed `vaultKey`). Also minimum master password length is 8 chars without entropy enforcement.
- **Impact:** Easier online guessing if an unlocked device is briefly left unattended at the Password Vault gate; no `vaultKey` rotation after password change.
- **Recommended fix:** Add escalating in-memory/persisted lockout (optional UX tradeoff), offer optional key rotation on master-password change, and display a strength meter during vault creation recommending 12+ chars / passphrases.
- **Verification status:** **PARTIALLY FIXED (Phase 12, 2026-12-24).** Added escalating in-memory monotonic lockout in `PasswordVaultRepository.unlock()` and `changeMasterPassword()` (5 free attempts, then 30s→60s→120s→300s→600s cap, matching `PinManager`). Covered by `Phase12FinalHardeningTests.passwordVaultUnlockLockoutClampsAndExpiresProperly`. *Deferred:* Automatic `vaultKey` rotation on master-password change (would invalidate enrolled biometric wrappers until re-enrolled).

### VX-24 — `UNREADABLE_FALLBACK` Overwrite Hazard & Unencrypted `category` / `sha256` Columns
- **Affected files:** [MetadataCipher.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/MetadataCipher.kt#L40-L47), [VaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/VaultRepository.kt#L654-L669)
- **Description:** If a field fails decryption, `MetadataCipher` returns `"[Encrypted — key unavailable]"`. Saving edits in `updateDocumentMeta()` writes that literal string back over the ciphertext. Meanwhile, `category` (e.g., `"Aadhaar"`, `"Passport"`) and `sha256` remain plaintext in SQLite.
- **Impact:** Permanent metadata loss if edited during transient Keystore failure; minor metadata exposure on rooted device.
- **Recommended fix:** Refuse overwriting a field whose raw stored value failed decryption unless explicitly replaced; evaluate encrypting `category` in a future schema/migration.
- **Verification status:** **FIXED (Phase 12, 2026-12-24; column redesign deferred).** Added `MetadataCipher.preserveIfUnreadable()` and wired it into `VaultRepository.updateDocumentMeta()` so unreadable encrypted `title`/`note` fields are never overwritten with `UNREADABLE_FALLBACK` unless explicitly replaced. Covered by `Phase12FinalHardeningTests.metadataCipherPreserveIfUnreadableProtectsCiphertextFromFallbackOverwrite`. *Deferred:* Encrypting SQLite `category`/`sha256` columns requires Room schema/index redesign.

### VX-25 — Plaintext Google Account Email & Backup File History in `vaultx_drive_prefs`
- **Affected file:** [DriveBackupManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/DriveBackupManager.kt#L95-L145)
- **Description:** While OAuth access tokens are strictly in-memory, `connectedEmail` and backup filenames/timestamps/sizes are stored unencrypted in `vaultx_drive_prefs`.
- **Impact:** Low privacy exposure under local forensic inspection.
- **Recommended fix:** Optionally encrypt `connectedEmail` and `history` using `MetadataCipher` (with AAD) for consistency with `recent_searches_json`.
- **Verification status:** **FIXED (Phase 12, 2026-12-24).** `DriveBackupManager` now encrypts `drive_active_email`, per-account `last_name`, and `history` JSON in `vaultx_drive_prefs` using `MetadataCipher` with contextual `enc:v2:` AAD (`drive|active_email`, `drive|<ns>|last_name`, `drive|<ns>|history`), dual-reading and transparently upgrading legacy plaintext values.

### VX-26 — CSV Importer Missing Password Length Cap & Raw Base32 TOTP Support
- **Affected file:** [CsvImporter.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/CsvImporter.kt#L108-L124)
- **Description:** `password` is not capped (unlike `title`, `url`, `notes`). Also only `otpauth://` URIs are imported; raw Base32 TOTP secrets are silently ignored.
- **Impact:** Minor memory bloat from malformed CSV cells; incomplete TOTP migration.
- **Recommended fix:** Cap `password` to a safe limit (e.g., `.take(1024)`) and keep `parseRows` bounded (paired with **VX-08**).
- **Verification status:** **FIXED & VERIFIED (Phase 12, 2026-12-24).** `CsvImporter` now caps `password` at `MAX_PASSWORD_LENGTH = 1024` and supports validated raw Base32 TOTP secrets (length ≤ 256, decoded size ≥ 10 bytes). Covered by `Phase12FinalHardeningTests.csvImporterCapsPasswordLengthAndParsesValidRawBase32Totp`.

### VX-27 — Backward Clock-Jump Lockout Clamp & Unzeroed Legacy PIN Hash
- **Affected file:** [PinManager.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/security/PinManager.kt#L92-L95) (and lines 212–228)
- **Description:** If wall clock jumps backward after monotonic lockout expires, `computeRemainingLockoutMs()` clamps to `MAX_LOCKOUT_MS` (10 min), briefly locking out the user on legitimate NTP backward adjustments. Also `migratedHash` in legacy migration is not zeroed with `.fill(0)`.
- **Impact:** Minor temporary lockout UX annoyance; negligible memory hygiene gap.
- **Recommended fix:** Zero `migratedHash.fill(0)` in `finally`; when `lockoutUntilMonoMs > 0 && nowMonoMs > lockoutUntilMonoMs` on the same boot, consider trusting monotonic expiry (resetting `wall` only after confirming boot continuity).
- **Verification status:** **PARTIALLY FIXED (Phase 11 + Phase 12, 2026-12-24).** `migratedHash.fill(0)` in `finally` completed in Phase 11 (`530e338`). Conservative `MAX_LOCKOUT_MS` clamp on backward wall-clock jump is **intentionally preserved** (verified by `SecurityAuditRegressionTests.pinLockoutResistsForwardWallClockTamperingWhileBooted`) so reboot + clock-rewind attacks cannot bypass active lockouts without a persisted boot counter.

---

## INFORMATIONAL Observations

### VX-28 — Dead `requireAuthForSensitive` Branch in Unified Session Flow
- **Affected file:** [VaultXApp.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/ui/VaultXApp.kt#L445) (and line 506)
- **Description:** `requireAuthForSensitive` evaluates `walletLockEnabled && bioOk && !sessionOk` inside branches where `sessionOk` is already guaranteed `true`, so it always evaluates to `false`. Intentional for unified single-prompt UX, but worth clarifying so reviewers do not mistake it for active per-field re-auth.

### VX-29 — Documented Biometric Enrollment Tradeoff for Passkeys
- **Affected file:** [PasskeyKeystore.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyKeystore.kt#L34)
- **Description:** `setInvalidatedByBiometricEnrollment(false)` intentionally keeps existing passkeys usable when a user enrolls an additional fingerprint; every assertion still requires fresh UV. Documented clearly in comments; keep as-is unless high-assurance mode is requested.

### VX-30 — Immutable JVM `String` Secrets in Compose UI State
- **Affected files:** `VaultViewModel.kt`, `BackupScreen.kt`, `PasswordsScreen.kt`, `PasskeyCredentialActivity.kt`
- **Description:** Master passwords, PINs, and backup passphrases are held as immutable `String`s in Compose `TextField` state before `.toCharArray()`. Zeroing the derived `CharArray` cannot erase the original `String` until GC. Standard Jetpack Compose limitation; document clearly.

### VX-31 — Unused / Legacy Code Surface
- **Affected files:** [VaultDao.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/data/VaultDao.kt#L51) (`searchDocuments`), [PasswordVaultRepository.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/passwords/PasswordVaultRepository.kt#L82) (`hasLegacyBiometricKey`), [GoogleDriveAuthContract.kt](file:///home/doom/Projects/VAULTX/app/src/main/java/com/vaultx/app/backup/GoogleDriveAuthContract.kt#L32) (`UnconfiguredGoogleDriveAuthProvider`).
- **Description:** Unused/legacy symbols kept from earlier iterations (note `UnconfiguredGoogleDriveAuthProvider` is exercised by `AuthAndDriveAuditTests`). Clean up only if tests are updated simultaneously.

### VX-32 — Verified Security Strengths
- Zero `Log.*`, `println`, or `printStackTrace` calls in app code.
- Zero `WebView`, JavaScript interfaces, custom deep links, or insecure broadcast receivers.
- Zero committed credentials, keystores, or OAuth client secrets; debug OAuth client ID stripped from release builds.
- `android:allowBackup="false"` plus complete exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- `FileProvider` restricted to `cache-path name="shared" path="shared/"` and `exported="false"`.
- `SecureClipboard` applies `ClipDescription.EXTRA_IS_SENSITIVE`.
- `GoogleDriveClient` enforces HTTPS, `instanceFollowRedirects = false`, `drive.file` scope, Drive ID regex, query escaping, and `.vaultx`-only uploads.
- `PasskeyCredentialActivity` uses `EMPTY_ALLOWLIST` failing closed for unverified browsers and `VaultXCredentialProviderService` leaks zero metadata while locked.
- `SecureRandom` is used in all cryptographic/password-generation paths (`kotlin.random.Random` only used for decorative particles in `MotionEffects.kt`).
