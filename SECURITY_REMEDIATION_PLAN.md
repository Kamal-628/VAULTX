# VAULTX — Security Remediation Plan

**Status:** **ALL PHASES COMPLETE (2026-12-24)** — Phase 10 HIGH (`VX-01`–`VX-04`, commit `5fb8d6a`), Phase 11 Tier 2 (`VX-05`–`VX-14` + `VX-16`, commit `530e338`), and Phase 12 Final Tier 3 Hardening (`VX-15`, `VX-17`–`VX-27`) implemented and verified. Remaining deferred items are documented explicitly with rationale.  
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

## Priority Tier 2 — Core Hardening (MEDIUM Severity) — **COMPLETED (Phase 11, 2026-12-24)**

| Order | Finding | Proposed Minimal Safe Fix | Status |
|---:|---|---|---|
| 5 | **VX-06** (Missing `FLAG_SECURE` on dialogs/sheets) | Thread `flagSecureEnabled` into all dialogs/sheets (incl. `AddTotpDialog`); default `true`. | **DONE** |
| 6 | **VX-05** (`suppressLock` bypass + cache clear) | Bound `suppressLock` with 120s monotonic grace window; evict memory + shared caches on timeout lock. | **DONE** |
| 7 | **VX-07** (Plaintext cache staging during backup/preview) | In-memory bounded `readFileBytes()` in backup (zeroed in `finally`); stream decoding for images. | **DONE** |
| 8 | **VX-08** (Unbounded restore/CSV reads) | Shared `BoundedStreamReader` (`MAX_ARCHIVE_BYTES`, `MAX_CSV_BYTES`, Drive responses). | **DONE** |
| 9 | **VX-09** (Backup restore blob validation) | Strict `doc.id`, `category`, `documentId`, `role`, `detectMime`, `sha256`, `sizeBytes`, `MAX_DOCUMENT_BYTES`. | **DONE** |
| 10 | **VX-10** (Deprecated `ExifInterface`) | Migrate to `androidx.exifinterface.media.ExifInterface` (`0` Lint warnings; transitive `1.3.2` offline). | **DONE** (pin `1.3.7` online later) |
| 11 | **VX-11** (Static AAD in `MetadataCipher` & `PinManager`) | Dual-read `enc:v2:` contextual AAD in `MetadataCipher`; optional AAD in `VaultCrypto` + v2 `PinManager` blob. | **DONE** |
| 12 | **VX-12** (`KeyInfo` hardware-backing inspection) | `KeystoreSecurityInspector` + accurate UI labels (no unverified hardware-backing claims). | **DONE** |
| 13 | **VX-13** (`PinManager` race & pref loss) | Private `stateLock`, `StorageUnavailable`, fail-closed `appLockEnabled && !hasPin`. | **DONE** |
| 14 | **VX-14** (WebAuthn web-origin parser) | Unicode IDN normalization, strict path/query/fragment/port/trailing-dot & canonical Base64URL hash checks. | **DONE** |

---

## Priority Tier 3 — Defense-in-Depth & Hygiene (LOW / INFO) — **COMPLETED (Phase 12, 2026-12-24)**

- **VX-15:** **PARTIAL** — `expectedVersion` validated in `PortableCrypto.unwrapKey()`; Argon2id / 600k iterations / v2 header-authenticated envelope deferred pending device benchmarks.
- **VX-16:** **DONE (Phase 11, `530e338`)** — Hardened `AtomicFileWriter` + validated corrupt-primary fallback.
- **VX-17:** **DONE** — `MigrationResult` tracks `missingCount` & `deleteFailedCount`; accurate warnings surfaced in `VaultViewModel`.
- **VX-18:** **DONE** — `SecureClipboard.clearNowIfOurs()` wired into manual lock and timeout lock.
- **VX-19:** **DONE** — `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`, system CAs only) wired in `AndroidManifest.xml`.
- **VX-20:** **DONE (streaming deferred)** — `folderId` & filename validation, `nextPageToken` pagination, idempotent-only retries with capped backoff, `NET_CAPABILITY_NOT_METERED`. Chunked streaming multipart upload deferred.
- **VX-21:** **RESOLVED (Phase 10 `5fb8d6a`)** — `isCreate` fix, key cleanup, atomic `signCount`; `firstOrNull()` lineage anchor intentionally preserved.
- **VX-22:** **PARTIAL** — `enableV2Signing = true` and `enableV3Signing = true` enabled; ProGuard tightening & online dependency/`targetSdk` bumps deferred safely.
- **VX-23:** **PARTIAL** — Escalating in-memory monotonic lockout added to `PasswordVaultRepository`; `vaultKey` rotation deferred to preserve biometric wrappers.
- **VX-24:** **DONE (schema redesign deferred)** — `MetadataCipher.preserveIfUnreadable()` blocks fallback overwrite; `category`/`sha256` column encryption deferred.
- **VX-25:** **DONE** — `vaultx_drive_prefs` email, `last_name`, and `history` encrypted with contextual `enc:v2:` AAD.
- **VX-26:** **DONE** — CSV `password` capped at `1024`; validated raw Base32 TOTP import supported.
- **VX-27:** **PARTIAL (Phase 11 + Phase 12)** — `migratedHash.fill(0)` fixed; `MAX_LOCKOUT_MS` backward clock-jump clamp intentionally preserved against reboot + clock-rewind bypasses.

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
