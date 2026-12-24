# Changelog

All notable changes to **VAULTX** are documented here.

## [1.0.0] — 2026-12-24

Final production release (`versionCode = 2`, `versionName = "1.0.0"`), incorporating all security hardening phases while preserving full backward compatibility with `v0.2.0` databases, encrypted vaults, passkeys, and `.vaultx` backup archives.

### Security Hardening (Phases 10–12)
- **Autofill & Public Suffix List (`VX-01`, `VX-02`):** Bundled the official Mozilla Public Suffix List (`public_suffix_list.dat`, MPL-2.0) offline; removed unsafe package-prefix and reverse-subdomain autofill matching; added certificate-pinned `AutofillBrowserVerifier` failing closed (`VERIFIED_BROWSERS` empty until vendor certs are independently verified).
- **Passkey Security (`VX-03`, `VX-14`, `VX-21`):** Enforced strict `(rpId, callerOrigin)` binding for `filterUsableForRp()` and `excludeCredentials`; added persistent atomic `signCount` reservation; tightened WebAuthn URI, Unicode IDN, path/query/fragment/port, and canonical Base64URL origin validation; preserved rotation lineage anchor compatibility.
- **Vault & Password Safety (`VX-04`, `VX-23`):** Fixed `changeMasterPassword()` to always decrypt and re-encrypt the stored envelope on disk (never empty in-memory state); added escalating monotonic unlock lockout (5 free attempts, 30s–10m cap).
- **App Lock, Screen Protection & Clipboard (`VX-05`, `VX-06`, `VX-13`, `VX-18`):** Bounded `suppressLock` grace window (120s) so abandoning external intents cannot bypass locking; evicted memory and shared caches on timeout lock; defaulted all dialogs/sheets/screens to `flagSecureEnabled = true` with `ProtectDialogWindow` applied to every sensitive window (incl. `AddTotpDialog`); synchronized `PinManager` with fail-closed `StorageUnavailable` and missing-PIN startup lock; cleared matching clipboard secrets immediately on manual and timeout lock.
- **Storage, Backups & Drive (`VX-07`, `VX-08`, `VX-09`, `VX-10`, `VX-15`, `VX-16`, `VX-17`, `VX-19`, `VX-20`, `VX-25`, `VX-26`):** Eliminated plaintext `cacheDir/preview/` staging for backups and encrypted image previews; added `BoundedStreamReader` for restore/CSV/Drive reads; enforced strict backup validation (doc/file IDs, categories, roles, MIME magic bytes, size, constant-time SHA-256); migrated to `androidx.exifinterface.media.ExifInterface`; hardened `AtomicFileWriter` (`.bak.tmp` + `fsync` + atomic move + validated fallback); added explicit `network_security_config.xml` (no cleartext, system CAs only); added Drive `folderId`/filename validation, `nextPageToken` pagination, idempotent-only retries with exponential backoff, and unmetered Wi-Fi check; encrypted `vaultx_drive_prefs` account metadata; enforced envelope version validation; surfaced migration missing/delete-failed counts; capped CSV password length and added validated raw Base32 TOTP import.
- **Encryption AAD & Keystore Assurance (`VX-11`, `VX-12`, `VX-24`):** Added dual-read `enc:v2:` contextual AAD in `MetadataCipher` and versioned AAD-bound `PinManager` blobs; added `KeystoreSecurityInspector` reporting verified `StrongBox`/`TEE`/`Software`/`Unknown` tier accurately; prevented `updateDocumentMeta()` from overwriting unreadable ciphertext with `UNREADABLE_FALLBACK`.

### Release Engineering
- Bumped `versionCode = 2` and `versionName = "1.0.0"`.
- Configured release signing for APK Signature Scheme **v2 + v3** (`enableV1Signing = false`, `minSdk = 26`).
- Updated `LicencesDialog` to attribute the Mozilla Public Suffix List (MPL-2.0) and AndroidX ExifInterface.
- Added `PRIVACY_POLICY.md`, `CHANGELOG.md`, and `RELEASE_NOTES_v1.0.md`.

## [0.2.0] — Initial Public Release (`537e142`)
- Document organizer (11 categories, Photo Picker, bundled ML Kit offline OCR, front/back pairing, duplicate SHA-256 detection, Tink optional file encryption).
- Reference-only Card Wallet with 3D flippable cards.
- Zero-plaintext Password Manager, RFC 6238 TOTP Authenticator, password generator, CSV import, AutofillService.
- Android 14+ `CredentialProviderService` device-bound ES256 passkey provider.
- Multi-user portable `VXBK` encrypted backups and opt-in Google Drive API v3 (`drive.file`) sync.
