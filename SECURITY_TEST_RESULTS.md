# VAULTX — Security Test Results

**Updated:** 2026-12-24 (Phase 10 — HIGH Findings `VX-01`..`VX-04` Remediated & Freshly Verified)  
**Base Commit:** `537e142` (`v0.2.0`) + uncommitted Phase 10 HIGH fixes (`VX-01`–`VX-04`)

---

## 1. Unit Tests — Fresh Phase 10 + Official PSL Run (`./gradlew testDebugUnitTest --offline --rerun-tasks`)

- **Command executed:** `./gradlew testDebugUnitTest --offline --rerun-tasks`
- **Result:** `BUILD SUCCESSFUL in 24s` — exit code `0`, **26 actionable tasks: 26 executed** (forced fresh run).
- **Compiler warnings during `compileDebugKotlin`:** 2 pre-existing deprecation warnings in `VaultXAutofillService.kt:90, 96` (`Dataset.Builder.setValue(AutofillId, AutofillValue?)` deprecated in Java — left unchanged to avoid unrelated refactoring).
- **Fresh XML report results** (`app/build/test-results/testDebugUnitTest/`, timestamps `2026-12-24T07:06:07Z`–`07:06:10Z`):

| Test Suite | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `AnimationPolicyTests` | 3 | 0 | 0 | 0 |
| `AuditRegressionTests` | 4 | 0 | 0 | 0 |
| `AuthAndDriveAuditTests` | 4 | 0 | 0 | 0 |
| `DocumentClassifierTest` | 10 | 0 | 0 | 0 |
| `DocumentModelsTest` | 6 | 0 | 0 | 0 |
| `FinalHardeningTests` | 5 | 0 | 0 | 0 |
| `FinalMasterTests` | 5 | 0 | 0 | 0 |
| `FullBackupAuditTests` | 9 | 0 | 0 | 0 |
| `GlassSecurityTests` | 4 | 0 | 0 | 0 |
| `MultiUserDriveTests` | 2 | 0 | 0 | 0 |
| `PasskeySupportTests` | **7** (+2) | 0 | 0 | 0 |
| `SearchEngineTest` | 5 | 0 | 0 | 0 |
| `SecurityAuditRegressionTests` | **8** (+2) | 0 | 0 | 0 |
| `VaultXUltimateTests` | 9 | 0 | 0 | 0 |
| **Total** | **81** (+4) | **0** | **0** | **0** |

### New & Expanded Phase 10 Regression Tests
- `SecurityAuditRegressionTests.autofillMatcherEnforcesStrictDomainPublicSuffixAndExactPackageMatching` (**VX-01** — includes official PSL SHA-256, version/commit, ICANN `co.uk`/`gov.in`/`pvt.k12.ma.us`, PRIVATE `github.io`/`netlify.app`, wildcard `*.ck`/`*.kawasaki.jp`, exception `!www.ck`/`!city.kawasaki.jp`, IDN `公司.cn`/`aéroport.ci`, unknown TLD default `*`, and unloaded fail-closed tests)
- `SecurityAuditRegressionTests.browserVerifierFailsClosedAndBlocksUnverifiedCertsAndMalformedWebDomains` (**VX-02**)
- `SecurityAuditRegressionTests.reencryptEnvelopePreservesAllDataAndVaultKeyWithoutInMemoryPayload` (**VX-04**)
- `PasskeySupportTests.rpIdAndOriginValidationBlocksMismatchesPublicSuffixesAndMalformedOrigins` (**VX-03**)
- `PasskeySupportTests.createAndGetOptionsAlgorithmExcludeAndAllowFiltering` (**VX-03** — cross-app `excludeCredentials` & `callerOrigin` binding)
- `PasskeySupportTests.backupPreservesPasskeyMetadataOnlyAndMarksMissingKeysUnusable` (**VX-03** — origin-scoped restore usability)
- `PasskeySupportTests.signCountReservationIsStrictlyMonotonicAndSafeUnderConcurrency` (**VX-03** — 20 parallel coroutines + overflow/negative bounds)
- `PasskeySupportTests.signingCertificateSelectionPreservesRotationLineageAnchor` (**VX-03** — rotated & multi-signer selection)

---

## 2. Android Lint — Fresh Phase 10 + Official PSL Run (`./gradlew lintDebug --offline`)

- **Command executed:** `./gradlew lintDebug --offline`
- **Result:** `BUILD SUCCESSFUL in 1m 10s` — exit code `0`, **29 actionable tasks: 7 executed, 22 up-to-date** (`lintAnalyzeDebug` re-ran; `lintReportDebug UP-TO-DATE` — identical output).
- **Report summary** (`app/build/reports/lint-results-debug.txt`): **0 errors, 28 warnings** (zero new warnings introduced; zero lint issues in any Phase 10 modified or added file).
- **Pre-existing security-relevant warnings (Tier 2/3 — not touched in this phase):**
  - `[ExifInterface]` (`VaultRepository.kt:8`): **VX-10**
  - `[OldTargetApi]` (`app/build.gradle.kts:36`): **VX-22**
  - `[GradleDependency]`: **VX-22**

---

## 3. Baseline Release APK & Manifest Verification (Unchanged in Phase 10)

- Release APK was **not** rebuilt in Phase 10 (no signing keys or release credentials touched). Prior baseline inspection of `app-release.apk` (`v0.2.0`, SHA-256 `bd07c039d1cf0fd1dbc80bae99efd84aecd1213da0db4afdaab3b2641ce03da7`): v2 signature only (v3 false), RSA 4096-bit, `allowBackup="false"`, no debuggable flag.

---

## 4. Remaining Security Test Gaps (Tier 2 / Tier 3 — Pending Approval)

| Security Test Area | Current Status |
|---|---|
| `VX-01`–`VX-04` HIGH findings | **Covered by fresh Phase 10 regression tests** |
| `VX-05` `suppressLock` timeout bypass & cache clear | Pending Tier 2 |
| `VX-06` `FLAG_SECURE` on dialogs & bottom sheets | Pending Tier 2 |
| `VX-07`–`VX-10` Cache plaintext staging, bounded reads, backup blob validation, `androidx.exifinterface` | Pending Tier 2 |
| `VX-11`–`VX-14` `MetadataCipher`/PIN AAD, `KeyInfo` check, `PinManager` race/corruption | Pending Tier 2 |
| Biometric invalidation, Android `SigningInfo` runtime & Credential Manager UI | Requires Android device/emulator instrumentation tests |
