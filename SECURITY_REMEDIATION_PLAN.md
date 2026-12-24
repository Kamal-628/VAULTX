# VAULTX — Security Remediation Plan

**Status:** Proposed — **Awaiting User Approval** before modifying any source files.  
**Guiding constraints:** Preserve existing database compatibility, `.vaultx` backup compatibility, release signing keys, and all user-facing functionality; apply the smallest safe fix for each verified issue.

---

## Priority Tier 1 — Immediate Fixes (HIGH Severity)

| Order | Finding | Proposed Minimal Safe Fix | Risk / Compatibility Impact | Approval Needed? |
|---:|---|---|---|---|
| 1 | **VX-04** (`changeMasterPassword` while locked) | Decrypt existing stored envelope payload with `vk` inside `changeMasterPassword()` instead of reading `_payload.value` (or require `_unlocked.value && activeKey != null`). Add regression test. | Zero breaking change; prevents future catastrophic data loss. | Low risk |
| 2 | **VX-01** (Autofill package/suffix spoofing) | Remove unverified `com.<brand>.*` heuristic and remove unsafe `urlHost.endsWith(".$target")` branch in `PasswordVaultRepository.matchesAutofillTarget()`. Keep exact host, valid subdomain (`target.endsWith(".$urlHost")` when `urlHost` contains a dot & isn't a common public suffix), and exact package matching. Update unit tests. | **Behavioral change:** Some native apps without explicit package URL saved won't auto-match via `com.<brand>.*` (safer, phishing-resistant; users can store package name in URL field). | Yes — confirm desired UX |
| 3 | **VX-02** (`VaultXAutofillService` trusts `webDomain`) | Only trust `ViewNode.webDomain` for a verified browser allowlist (package + signing cert SHA-256), falling back to `structure.activityComponent?.packageName` otherwise. | **Behavioral change:** Custom in-app WebViews in non-listed apps won't trigger web-domain autofill (prevents credential theft). | Yes — confirm browser allowlist |
| 4 | **VX-03** (Passkey cross-app origin binding) | Filter native passkeys by `record.origin == callerOrigin` in `VaultXCredentialProviderService` and `PasskeyCredentialActivity` (and scope `isExcluded` similarly). Display caller package/origin hash in confirmation dialog. | **Behavioral change:** Legitimate multi-app/same-RP deployments without `assetlinks.json` won't share passkeys across apps (strictly safer; single-app passkeys unchanged). | Yes — confirm UX |

---

## Priority Tier 2 — Core Hardening (MEDIUM Severity)

| Order | Finding | Proposed Minimal Safe Fix | Risk / Compatibility Impact |
|---:|---|---|---|
| 5 | **VX-06** (Missing `FLAG_SECURE` on dialogs/sheets) | Thread `flagSecureEnabled` into `WalletScreen`, `WalletCardEditorDialog`, `GlassBottomSheet`, `EntryEditorDialog`, `PassphraseDialog`, PIN dialogs, passkey detail dialog, and `EditDocumentDialog`; invoke `ProtectDialogWindow(flagSecureEnabled)`. Default `GlassDialog.flagSecureEnabled` to `true`. | Zero breaking change. |
| 6 | **VX-05** (`suppressLock` bypass + cache clear) | Bound `suppressLock` with a monotonic grace window (e.g., 120s) so abandoning an external intent still locks on return; invoke `repo.evictMemoryCaches()` and `repo.clearSharedCache()` (plus `SecureClipboard.clearNowIfOurs`) on timeout lock in `onResumed`. | Zero breaking change. |
| 7 | **VX-07** (Plaintext cache staging during backup/preview) | Stream decrypted document bytes in memory inside `DriveBackupManager.buildEncryptedArchive()` instead of writing to `cacheDir/preview/`; decode encrypted images from streams where possible. | Slight RAM spike on huge single files (already bounded by 100 MB cap). |
| 8 | **VX-08** (Unbounded restore/CSV reads) | Add shared `readBytesBounded(input, maxBytes)` helper and use in `BackupScreen.kt` (`MAX_ARCHIVE_BYTES`) and `PasswordsScreen.kt` (`MAX_CSV_BYTES`). | Zero breaking change. |
| 9 | **VX-09** (Backup restore blob validation) | Verify `detectMime`, `sha256` (when 64-char hex), `sizeBytes`, `MAX_DOCUMENT_BYTES`, and `SAFE_ID_REGEX` on `doc.id` & `documentId` in `BackupArchiveCodec.deserializeBundle()`. | Verify compatibility with existing synthetic tests/backups first. |
| 10 | **VX-10** (Deprecated `ExifInterface`) | Add `androidx.exifinterface:exifinterface` and replace `android.media.ExifInterface` import in `VaultRepository.kt`. | Requires dependency cached/available offline or network approval. |
| 11 | **VX-11** (Static AAD in `MetadataCipher` & `PinManager`) | Add backward-compatible `enc:v2:` format binding `table|rowId|column` AAD in `MetadataCipher` (still reading `enc:v1:` and plaintext); add optional AAD overload in `VaultCrypto` for `PinManager`. | Zero breaking change; dual-read compatible. |
| 12 | **VX-12** (`KeyInfo` hardware-backing inspection) | Add `KeystoreSecurityInspector` reading `KeyInfo.securityLevel` / `isInsideSecureHardware` and update UI copy to report actual level accurately (`StrongBox`, `TEE`, `Software`, or `Unknown`). | Zero breaking change. |
| 13 | **VX-13** (`PinManager` race & pref loss) | Synchronize `PinManager` methods; add `PinVerifyResult.StorageUnavailable`; treat `appLockEnabled && !hasPin` as locked/error state instead of silently opening unlocked. | Zero breaking change. |
| 14 | **VX-14** (WebAuthn web-origin parser) | Parse web origins using `java.net.URI`, enforce `https`, `rawUserInfo == null`, `isValidDomainLabel(host)`, and multi-label `rpId`. | Zero breaking change (browsers currently blocked by `EMPTY_ALLOWLIST`). |

---

## Priority Tier 3 — Defense-in-Depth & Hygiene (LOW / INFO)

- **VX-15:** Validate `header.version` in `PortableCrypto.unwrapKey()`; evaluate Argon2id + header-authenticated AAD for a future **v2 envelope format** (preserving v1 decryption).
- **VX-16:** Harden `AtomicFileWriter` (write `.bak.tmp` + `fsync` + atomic swap; optional corrupt-primary fallback to `.bak`).
- **VX-17:** Surface missing/delete-failed counts in `VaultRepository.migrateEncryption()`.
- **VX-18:** Add `SecureClipboard.clearNowIfOurs()` and call on lock/timeout.
- **VX-19:** Add `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`, system trust anchors only).
- **VX-20:** Validate `folderId` in `uploadEncryptedBackup()`, add capped exponential backoff for idempotent Drive calls, handle `nextPageToken`, check `NET_CAPABILITY_NOT_METERED`.
- **VX-21:** Fix `PasskeyCredentialActivity.onCreate` error return, delete orphaned Keystore key on `savePasskey` failure, compute `signCount` atomically inside `mutate`, use current signer (`lastOrNull()`) in `originFromSigningInfo()`.
- **VX-22:** Tighten `proguard-rules.pro` incrementally (verify release build + smoke tests); enable APK Signature Scheme v3; plan routine AndroidX dependency updates (`activity-compose`, `lifecycle`, `room`, `coroutines`) and `targetSdk` upgrade testing.
- **VX-23:** Add escalating lockout on `PasswordVaultRepository.unlock()`; optional `vaultKey` rotation on master-password change; password entropy meter on vault creation.
- **VX-24:** Prevent `updateDocumentMeta()` from overwriting ciphertext with `UNREADABLE_FALLBACK`.
- **VX-25:** Encrypt `connectedEmail` and Drive `history` in `vaultx_drive_prefs` with `MetadataCipher`.
- **VX-26:** Cap CSV `password` length (`.take(1024)`).
- **VX-27:** Zero `migratedHash` in `PinManager` legacy migration.

---

## Verification Steps After Approved Fixes

1. Add focused unit regression tests for every implemented fix (matching existing JUnit style).
2. Run `./gradlew testDebugUnitTest --offline` (fresh execution with `--rerun-tasks`).
3. Run `./gradlew lintDebug --offline`.
4. Run `./gradlew assembleRelease --offline` and verify:
   - Merged release manifest (`exported`, permissions, `networkSecurityConfig`, `allowBackup="false"`).
   - APK signature schemes via `apksigner verify --print-certs --verbose`.
   - Zero new Kotlin compiler warnings.
5. Update `SECURITY_TEST_RESULTS.md` and `SECURITY_CHANGELOG.md` with actual measured results.
