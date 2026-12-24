# VAULTX — Security Changelog

## Unreleased — Phase 10: HIGH-Severity Security Fixes + Official PSL (2026-12-24)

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
