# VAULTX — Security Test Results

**Updated:** 2026-12-24 (Phase 11 — Tier 2 Findings `VX-05`–`VX-14` + `VX-16` Remediated & Freshly Verified)  
**Base Commit:** `5fb8d6a` (Phase 10 HIGH fixes `VX-01`–`VX-04`)

---

## 1. Unit Tests — Fresh Phase 11 Run (`./gradlew testDebugUnitTest --offline --rerun-tasks`)

- **Command executed:** `./gradlew testDebugUnitTest --offline --rerun-tasks`
- **Result:** `BUILD SUCCESSFUL in 24s` — exit code `0`, **26 actionable tasks: 26 executed** (forced fresh run).
- **Compiler warnings during `compileDebugKotlin`:** 2 pre-existing deprecation warnings in `VaultXAutofillService.kt:90, 96` (`Dataset.Builder.setValue` deprecated in Java). **Zero new Kotlin compiler warnings.**
- **Fresh XML report results** (`app/build/test-results/testDebugUnitTest/`):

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
| `PasskeySupportTests` | 7 | 0 | 0 | 0 |
| `Phase11Tier2SecurityTests` | **8** (new) | 0 | 0 | 0 |
| `SearchEngineTest` | 5 | 0 | 0 | 0 |
| `SecurityAuditRegressionTests` | 8 | 0 | 0 | 0 |
| `VaultXUltimateTests` | 9 | 0 | 0 | 0 |
| **Total** | **89** (+8) | **0** | **0** | **0** |

### New Phase 11 Regression Tests (`Phase11Tier2SecurityTests.kt`)
- `authSessionBoundsSuppressedBackgroundDurationAndLocksOnExpiry` (**VX-05**)
- `noDialogOrScreenDefaultsFlagSecureEnabledToFalse` (**VX-06** — caught 3 remaining `PasswordsScreen.kt` defaults during verification, immediately fixed!)
- `boundedStreamReaderEnforcesExactByteLimitWithoutReadingExcess` (**VX-08**)
- `backupCodecRejectsInvalidDocIdCategoryRoleMimeHashAndSize` (**VX-09** — also updated placeholder SHA-256 fixtures in `VaultXUltimateTests`, `AuditRegressionTests`, and `FullBackupAuditTests`)
- `metadataCipherV2BlocksCrossRowAndColumnSubstitutionAndMigratesLegacy` (**VX-11** — real `AES/GCM/NoPadding`)
- `keystoreSecurityInspectorClassifiesApi31AndLegacyLevelsAccurately` (**VX-12**)
- `webAuthnValidatesCanonicalOriginsIdnAndCanonicalAndroidKeyHash` (**VX-14** — with bundled official Mozilla PSL)
- `atomicFileWriterPreservesBackupAndRecoversFromCorruptedPrimary` (**VX-16**)

---

## 2. Android Lint — Fresh Phase 11 Run (`./gradlew lintDebug --offline`)

- **Command executed:** `./gradlew lintDebug --offline`
- **Result:** `BUILD SUCCESSFUL in 2m 18s` — exit code `0`, **29 actionable tasks: 8 executed, 21 up-to-date**.
- **Report summary** (`app/build/reports/lint-results-debug.txt`): **0 errors, 28 warnings**.
- **Notable change:** **`[ExifInterface]` warning (`VaultRepository.kt:8`) is completely eliminated (`0` occurrences).** One minor Compose style warning (`[ModifierParameter]` on `RecentsScreen.kt:45`) appeared from adding `flagSecureEnabled` before `modifier`.
- **Pre-existing security-relevant warnings (Tier 3 — out of scope):** `[OldTargetApi]` (`targetSdk = 35`), `[CredentialDependency]`, `[GradleDependency]`.

---

## 3. Debug Build — Fresh Phase 11 Run (`./gradlew assembleDebug --offline`)

- **Command executed:** `./gradlew assembleDebug --offline`
- **Result:** `BUILD SUCCESSFUL in 1m 44s` — exit code `0`, **38 actionable tasks: 19 executed, 19 up-to-date**.
- Note: Release APK was not rebuilt (no signing keys/release credentials modified).

---

## 4. Remaining Security Test Gaps (Require Device / Emulator / Robolectric)

| Security Test Area | Reason / Status |
|---|---|
| `PinManager` `SharedPreferences` + Keystore concurrency & `StorageUnavailable` runtime path (**VX-13**) | Pure JVM tests cannot instantiate Android `SharedPreferences` / `AndroidKeyStore` without Robolectric or instrumentation tests. |
| Compose `AlertDialog` / `ModalBottomSheet` runtime `WindowManager.LayoutParams.FLAG_SECURE` flag check (**VX-06**) | Source defaults verified by unit test; runtime window flag assertion requires Android device/emulator test. |
| `KeyInfo.securityLevel` live Keystore readout (**VX-12**) | Pure classification logic verified on JVM; real TEE/StrongBox/Software reporting requires device/emulator test. |
| `androidx.exifinterface.media.ExifInterface(InputStream)` image orientation rendering (**VX-07** / **VX-10**) | Compiles cleanly and passes Lint; pixel orientation verification requires Android instrumentation test. |
| Biometric invalidation, `SigningInfo` runtime & Credential Manager UI | Requires Android device/emulator instrumentation tests. |
