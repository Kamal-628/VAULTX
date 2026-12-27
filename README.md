# VAULTX

![VAULTX — Personal Digital Wallet | Actual App Screenshots](screenshots/vaultx-overview.png)

**VAULTX — Personal Digital Wallet | Actual App Screenshots**

> This showcase combines genuine screenshots captured from the running VAULTX Android application. The screens have been arranged into a single presentation image.

VAULTX is an offline-first Android personal document organizer, reference card wallet, password manager, TOTP authenticator, and device-bound passkey provider built natively with **Kotlin** and **Jetpack Compose**.

---

## Latest Release — VAULTX v1.1.0

Get the latest signed production Android APK from **[GitHub Releases (`v1.1.0`)](https://github.com/Kamal-628/VAULTX/releases/tag/v1.1.0)**:

- **Direct APK Download:** **[VAULTX-v1.1.0.apk](https://github.com/Kamal-628/VAULTX/releases/download/v1.1.0/VAULTX-v1.1.0.apk)**
- **SHA-256 Checksum File:** [VAULTX-v1.1.0.apk.sha256](https://github.com/Kamal-628/VAULTX/releases/download/v1.1.0/VAULTX-v1.1.0.apk.sha256)
- **Version:** `v1.1.0` (`versionCode = 4`)
- **APK Size:** `44.59 MiB` (`46,760,162` bytes)
- **Supported Android Version:** Android 8.0+ (`minSdk = 26`, `targetSdk = 35`); **Android 14+ (API 34+)** required for system passkeys
- **APK SHA-256 Checksum:** `dd0690b7e0806747b0f988d89b59a6aeac64ec76d578ea5477027b5fd75994cf`
- **Signature Schemes:** APK Signature Scheme **v2** & **v3** (`v1 = false`, RSA 4096-bit)
- **Signing Cert SHA-256:** `44:F8:DB:39:5A:C2:92:7D:50:81:E2:F8:D3:9F:A7:50:F0:C1:42:6E:33:AB:43:2A:A1:C4:B2:39:0B:FB:84:E1`
- **Documentation:** [CHANGELOG.md](CHANGELOG.md) · [RELEASE_NOTES_v1.1.0.md](RELEASE_NOTES_v1.1.0.md) · [RELEASE_NOTES_v1.0.md](RELEASE_NOTES_v1.0.md) · [PRIVACY_POLICY.md](PRIVACY_POLICY.md) · [MIT License](LICENSE) · [Third-Party Notices](THIRD_PARTY_NOTICES.md)

### Installation & Upgrade Instructions
1. Download `VAULTX-v1.1.0.apk` and `VAULTX-v1.1.0.apk.sha256` from the **[v1.1.0 release page](https://github.com/Kamal-628/VAULTX/releases/tag/v1.1.0)**.
2. *(Recommended)* Verify the download checksum:
   ```bash
   # Linux / macOS
   sha256sum -c VAULTX-v1.1.0.apk.sha256

   # Windows (PowerShell)
   Get-FileHash .\VAULTX-v1.1.0.apk -Algorithm SHA256
   ```
   Expected hash: `dd0690b7e0806747b0f988d89b59a6aeac64ec76d578ea5477027b5fd75994cf`
3. Open `VAULTX-v1.1.0.apk` on your Android phone (allow **Install unknown apps** for your browser/file manager if prompted), or install via ADB:
   ```bash
   adb install -r VAULTX-v1.1.0.apk
   ```

> **Important Warnings Before Installing or Upgrading:**
> - **Upgrading from signed `v1.0.0` / `v1.0.1` → `v1.1.0`:** All APKs share the exact same release certificate (`44:F8:DB:39:5A:C2:92:7D:50:81:E2:F8:D3:9F:A7:50:F0:C1:42:6E:33:AB:43:2A:A1:C4:B2:39:0B:FB:84:E1`), so `v1.1.0` upgrades in place (`versionCode 2/3 → 4`) while preserving encrypted data. **Always create a fresh encrypted `.vaultx` backup first.**
> - **Debug → Release upgrade:** If you previously installed a debug-signed build, Android will refuse to install over it because signing certificates differ. **Create an encrypted local `.vaultx` backup first** before removing a debug build.
> - **Security notice:** VAULTX has passed automated unit tests and internal security audits, **not** an independent third-party security audit. Do **not** store CVV, ATM PIN, UPI PIN, banking OTP secrets, or internet banking passwords.
> - **Google Drive OAuth status:** While Google Cloud's OAuth consent screen remains in **Testing**, only listed test users can authorize Google Drive sync. **Local encrypted `.vaultx` backup and restore works offline for everyone immediately.**
> - **Passkeys:** Device-bound (`AndroidKeyStore`) and native-app only (API 34+) — private keys are **not** backed up to Google Drive, and browser web-origin passkeys are currently disabled.

---

## Features

### Personal Document Organizer
- Import existing photos from Android Gallery via the **Android Photo Picker** (no broad gallery permissions required) and import PDFs/images via the Storage Access Framework.
- **11 document categories:** Aadhaar, PAN Card, Driving Licence, Passport, Voter ID, Vehicle RC, Insurance, Bank Cards, Education Certificates, Personal Documents, and Other.
- **On-device offline OCR** (bundled Google ML Kit Latin model) to suggest categories, front/back pairs, and flag duplicate SHA-256 imports — always requiring user confirmation.
- Instant global search with aliases (`Aadhar`/`Aadhaar`, `DL`, `PAN`, `RC`), category & date filters, recent searches, Grid/List toggle, Favorites, and Recently Opened.
- Front/back pairing, pinch-to-zoom & double-tap image viewer, native `PdfRenderer` PDF preview, and scoped `FileProvider` sharing (`content://` URIs backed by `cacheDir/shared/`).
- Default-ON **Privacy Mode** per-file streaming encryption (`AES256_GCM_HKDF_4KB` via Tink + Android Keystore; toggleable in Settings).

### Encrypted Card Wallet
- Vertical animated card carousel and spring-assisted 3D front/back card flip with subtle reflective sheen.
- Stores reference-only bank card metadata (nickname, bank, holder, optional masked card number, expiry, network, notes, theme) inside the encrypted vault envelope.
- **Never stores CVV, ATM PIN, UPI PIN, OTP, or internet banking passwords.**

### Password Manager & Offline Authenticator
- Zero-plaintext encrypted storage (`noBackupFilesDir/passwords.vaultx`) using AES-256-GCM + PBKDF2-HMAC-SHA256 (`310,000` iterations, random 32-byte salt, unique 12-byte nonces).
- Logins, categories, password history, password/passphrase/PIN generator, strength & reuse audit, secure notes, Wi-Fi records, and 30-day Recently Deleted recovery.
- Offline **RFC 6238 TOTP authenticator** with animated countdown ring.
- **Sensitive clipboard auto-clear** (`EXTRA_IS_SENSITIVE`, 30s passwords / 20s TOTP codes).
- Android **AutofillService** with strict official Mozilla Public Suffix List (`public_suffix_list.dat`) validation, exact native package matching, and fail-closed browser verification (`VERIFIED_BROWSERS` currently empty).
- RFC 4180 CSV import (stream-bounded size, password length, and row caps, plus validated raw Base32 TOTP import) with user review before saving.

### Android 14+ Passkey Provider (`CredentialProviderService`)
- Genuine system credential provider registered via `androidx.credentials:credentials:1.5.0` for Android 14 (API 34+) devices (gracefully reports `Requires Android 14+` on API 26–33).
- Generates **non-exportable EC P-256 (`ES256`)** keys inside `AndroidKeyStore` requiring `AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL`.
- Returns only an unlock action (`AuthenticationAction`) while locked so RP IDs and usernames are never leaked.
- Backups carry **passkey metadata and public keys only** — private keys never leave `AndroidKeyStore`.

### Multi-User Encrypted Backup & Google Drive Sync
- Portable `VXBK` v1 encrypted `.vaultx` backup archives (PBKDF2-HMAC-SHA256 `310,000` iterations + AES-256-GCM + inner SHA-256 manifest digest) covering documents, files, front/back links, wallet cards, passwords, history, TOTP secrets, Wi-Fi records, secure notes, trash, passkey metadata, and safe non-secret preferences.
- **Pre-backup contents summary** and **post-restore per-category report** with explicit unlock gating so locked Wallet Cards or Passwords are never silently omitted.
- **Per-user Google Drive API v3** sync using Android's native account chooser and narrow `drive.file` scope only (visible `VAULTX Backups` folder per user's own Drive — no client secret, no shared refresh token, no developer account credentials).

### Design & Animations
- True OLED black (`#000000`) obsidian-violet glassmorphism with vibrant category accents, dark/light/system theme support, and Vaultly-inspired grouped lists.
- Optional subtle snowfall effect, short-duration celebration bursts on completed meaningful actions (first document import, complete backup, complete restore), smooth spring-animated segmented control, and automatic pausing under **Battery Saver** or system **Reduce Motion**.

---

## Feature Status

| Area | Status | Notes |
| --- | :---: | --- |
| Document organizer (11 categories, Photo Picker, PDF/image zoom, front/back pairing, SHA-256 duplicates) | **Implemented & unit-tested** | Full UI & Room persistence; manual device testing ongoing |
| Offline OCR suggestions (bundled ML Kit Latin) | **Implemented & unit-tested** | Heuristic classifier tested; requires user confirmation |
| Default document file encryption (Tink `AES256_GCM_HKDF_4KB`) | **Implemented & unit-tested** | Default ON for new imports; read-back SHA-256 verified before deleting originals during migration |
| Field-level Room metadata & Drive pref encryption (`enc:v2:` contextual AAD) | **Implemented & unit-tested** | Encrypts `title`, `note`, `originalName`, recent searches, and Drive account metadata; dual-reads legacy `enc:v1:`/plaintext |
| Encrypted Card Wallet (vertical carousel, 3D flip, masked numbers) | **Implemented & unit-tested** | Reference only — never stores CVV, ATM PIN, UPI PIN, or OTP |
| Password manager, generator, audit, CSV import, TOTP (RFC 6238), Autofill | **Implemented & unit-tested** | Zero-plaintext `passwords.vaultx`; official PSL matcher; fail-closed browser verification (`VERIFIED_BROWSERS` empty) |
| `FLAG_SECURE` screenshot & recents protection | **Implemented (default ON)** | Applied to screens, sensitive dialogs, `AlertDialog`s, and bottom sheets; fail-safe `true` defaults |
| Multi-user Google Drive backup (`drive.file` scope) | **Implemented (OAuth Testing)** | Per-account cloud namespaces; OAuth consent screen remains in **Testing** (listed test users only) |
| Android 14+ Passkeys (`CredentialProviderService`) | **Implemented (native apps only)** | Device-bound ES256 (`AndroidKeyStore`, API 34+); **browser web-origin passkeys disabled** (`EMPTY_ALLOWLIST`) |
| Background auto-backup (WorkManager) | **Not implemented** | Preference toggle persists; scheduled background execution is not yet implemented |
| Verified browser passkey allowlist | **Disabled** | Official vendor signing certificates are not yet pinned (`VERIFIED_BROWSERS` empty) |
| Release signing (GitHub APK) | **Completed** | `v2 + v3` signing enabled (`v1 = false`, RSA 4096-bit); signed `v1.1.0` APK published on GitHub Releases & tested on device |
| Independent third-party security audit | **Not completed** | Internal audits & automated unit tests only — no external certification |

---

## Testing & Verification

```bash
# Run all unit tests, Android Lint, and build debug APK
./gradlew clean testDebugUnitTest lintDebug assembleDebug --no-daemon

# Standalone Passkey Tester app
./gradlew -p passkey-tester clean testDebugUnitTest assembleDebug --no-daemon
```

**Historical verification results (last full recorded run, `v1.0.0`):**
- **Unit tests (historical `v1.0.0`):** `98 / 98` passed (`0` failures, `0` errors, `0` skipped) across 16 suites.
- **Current JVM unit tests (local improvement branch `improve/batch6-prepr-fixes`, not released `v1.1.0`):** `146 / 146` passed (`0` failures, `0` errors, `0` skipped) across `24` suites (`./gradlew testDebugUnitTest --offline --no-daemon --console=plain`).
- **Android Lint (historical `v1.0.0`):** `0` errors, `27` warnings (`[ExifInterface]` eliminated; `lintVitalRelease` passed).
- **Debug APK (historical `v1.0.0`):** Built cleanly (`app/build/outputs/apk/debug/app-debug.apk`, `62M`, `com.vaultx.app`).
- **Signed Release APK (historical `v1.0.0`):** Built with R8 shrinking and resource shrinking, signed with APK Signature Scheme **v2 + v3** (`v1 = false`, RSA 4096-bit), published as `VAULTX-v1.0.0.apk` (`44.58 MiB`), and installed/tested on physical device.
- **Note:** Automated JVM unit tests do **not** replace instrumented on-device testing across multiple Android versions or an independent third-party security audit.

---

## Architecture

```text
app/src/main/java/com/vaultx/app/
├── authenticator/   # RFC 6238 offline TOTP engine & Codes screen
├── backup/          # VXBK encrypted archive codec, Google Drive REST client & Identity Services auth
├── data/            # Room DB, DAO, FileProvider helpers, Tink optional Privacy Mode codec, search & prefs
├── ocr/             # Bundled offline ML Kit text recognition & heuristic document classifier
├── passwords/       # Encrypted vault repository, generator, audit, CSV importer, AutofillBrowserVerifier (PSL), AutofillService
│   └── passkeys/    # Android 14+ CredentialProviderService, WebAuthn/CBOR/COSE & Keystore EC P-256 manager
├── security/        # PortableCrypto, VaultCrypto, MetadataCipher (enc:v2:), KeystoreSecurityInspector, PinManager, AuthSessionManager, SecureClipboard
├── storage/         # Crash-safe AtomicFileWriter & BoundedStreamReader
├── ui/              # Theme tokens, glassmorphism system, MotionEffects, Home, Documents, Search, Settings
└── wallet/          # Reference card models, 3D flippable card faces, vertical carousel Wallet screen

passkey-tester/      # Standalone companion app (com.vaultx.passkeytester) for local passkey verification
```

---

## Security Information

**Read carefully before storing real credentials or identity documents.**

- **Not independently audited:** VAULTX has undergone automated unit tests and internal source-level security checks, **not** an independent third-party penetration test or formal cryptographic audit.
- **Verified protections:**
  - `passwords.vaultx` encrypts all passwords, TOTP secrets, Wi-Fi credentials, secure notes, wallet cards, and passkey metadata with AES-256-GCM and a PBKDF2-HMAC-SHA256-wrapped 256-bit random key.
  - Android Keystore protects PIN metadata (`vaultx_pin_meta_aes_v1`, AAD-bound `pin_blob_version = 2`), biometric vault wrapping (`vaultx_pw_bio_vk_v2`, invalidated safely on enrollment change), `enc:v2:` contextual-AAD metadata & Drive preferences, default-ON document streaming encryption (`vaultx_documents_master`), and device-bound passkey EC P-256 private keys (`vaultx_pk_*`). Runtime Keystore tier (`StrongBox` / `TEE` / `Software`) is inspected via `KeystoreSecurityInspector`.
  - `android:allowBackup="false"` with all domains excluded in `backup_rules.xml` and `data_extraction_rules.xml`, plus explicit `network_security_config.xml` (`cleartextTrafficPermitted="false"`, system trust anchors only).
  - No `Log.*`, `println`, `WebView`, or `file://` URI exposure in `app/src/main/java/`.
  - `GoogleDriveClient` validates Drive IDs and filenames, escapes queries, paginates via `nextPageToken`, retries idempotent requests only with capped backoff, enforces HTTPS, disables redirects, and caps download size (`128 MiB`).
- **Known limitations:**
  - **One local vault per app installation:** Switching Google accounts isolates cloud backup folders, history, tokens, and sync reports (`acct_<sha256>_*`), **not** local device profiles (`vaultx_organizer.db`, `vault_docs/`, and `passwords.vaultx` remain single-profile per Android OS user).
  - **Remaining unencrypted structural database metadata:** `category`, `isFavorite`, `createdAt`, `updatedAt`, `lastAccessedAt`, `sha256`, `mime`, and `sizeBytes` remain unencrypted in app-private SQLite for indexing and duplicate detection.
  - **Passkeys are device-bound & native-app only:** Private keys live strictly inside `AndroidKeyStore` (`BE=0, BS=0`) and are **not portable through Google Drive backups** (backups store metadata and public keys only). Browser web-origin passkeys are **disabled** (`EMPTY_ALLOWLIST`) until verified privileged browser signing certificates are configured.
  - Release signing is wired via environment variables (`VAULTX_KEYSTORE_PATH`, `VAULTX_KEYSTORE_PASSWORD`, `VAULTX_KEY_ALIAS`, `VAULTX_KEY_PASSWORD`) or ignored `local.properties` (`vaultx.keystore.*`). Public Google Drive OAuth requires adding a release SHA-1 OAuth client ID in Google Cloud Console and moving the consent screen from Testing to Production.
  - **Never store CVV, ATM PIN, UPI PIN, banking OTP secrets, or internet banking passwords in VAULTX.**

---

## Installation & Build Instructions

### Prerequisites
- JDK 17 (or Android Studio JBR)
- Android SDK Platform 35 & Build Tools
- Android 8.0+ device or emulator (API 26 minimum; API 34+ required for system passkeys)

### Build & Run Tests
```bash
# Clone the repository
git clone https://github.com/Kamal-628/VAULTX.git
cd VAULTX

# Run all unit tests and build the debug APK
./gradlew clean testDebugUnitTest assembleDebug --no-daemon

# Install on a connected Android device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Standalone Passkey Tester (Optional)
```bash
./gradlew -p passkey-tester clean testDebugUnitTest assembleDebug --no-daemon
adb install -r passkey-tester/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.vaultx.passkeytester/.MainActivity
```

### Google Drive OAuth Configuration Note
`app/build.gradle.kts` embeds **no GCP project ID, no OAuth client ID, no client secret, no refresh token, and no developer account credentials**. Google Play Services `AuthorizationClient` automatically selects the matching Android OAuth client using package `com.vaultx.app` and the installed APK's signing certificate SHA-1. To use your own Google Cloud project, register Android OAuth clients for package `com.vaultx.app` with your debug and/or release signing certificate SHA-1s and enable the Google Drive API with scope `https://www.googleapis.com/auth/drive.file`.

---

## Roadmap

- [ ] Configure verified privileged browser allowlist for web-origin passkeys (Chrome, Firefox, etc.)
- [ ] Optional full-database SQLCipher encryption (for remaining structural columns: `category`, `sha256`, timestamps, flags)
- [x] Release signing for GitHub APK releases (`v2 + v3`, `v1 = false`)
- [ ] Google OAuth consent screen Production verification (and optional Play Store release)
- [ ] Background WorkManager scheduling for opt-in automatic encrypted backups
- [ ] Instrumented on-device Android Keystore, BiometricPrompt, and Room rollback test suite
- [ ] Independent third-party security audit before recommending real sensitive production use

---

## License

The original source code of VAULTX is released under the **[MIT License](LICENSE)** — free to use, copy, modify, merge, publish, distribute, sublicense, and/or sell, provided the copyright and license notice are preserved.

Third-party attributions and important distinctions (including Apache 2.0 libraries, the My Purse MIT reference notice, confirmation that no Vaultly CC BY-NC 4.0 code/wordlists/assets were copied, and Google's proprietary binary SDK terms for compiled APKs containing ML Kit and Play Services Auth) are documented in **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)**.

---

## Package
- **Main app:** `com.vaultx.app` (`versionName = 1.1.0`, `versionCode = 4`, `minSdk = 26`, `targetSdk = 35`)
- **Passkey Tester:** `com.vaultx.passkeytester` (`versionName = 1.0.0`, standalone)
