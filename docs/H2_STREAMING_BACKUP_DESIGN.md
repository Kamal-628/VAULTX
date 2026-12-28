# H2 Design Proposal: Streaming Encrypted Backup & Upload (`VXBK v2`)

> **Status:** Phase A reader-only implemented (`BackupArchiveV2Reader.kt`, currently **unwired** from production restore). Production backup writer remains `VXBK v1`.
> **Finding:** H2 — Multi-copy Base64/JSON amplification risks `OutOfMemoryError` during backup, restore, and Google Drive upload.
> **Affected files (current v1 path):** `BackupArchiveCodec.kt`, `DriveBackupManager.kt`, `GoogleDriveClient.kt`, `PortableCrypto.kt`.

---

## 1. Problem Statement

Current `VXBK v1` builds and restores backups entirely in heap memory:

1. `DriveBackupManager.buildEncryptedArchive` loads every decrypted document file into `List<BackupDocumentFileBlob>` (`1x` raw bytes).
2. `BackupArchiveCodec.serializeBundle` Base64-encodes every file blob into one JSON string (`+33%`, UTF-16 in JVM heap ≈ `2x–2.6x`).
3. `BackupArchiveCodec.encryptBackup` Base64-encodes that entire JSON a second time inside `wrappedManifest.payloadB64` (`+33%`), encrypts the full array with single-shot AES-GCM, and Base64-encodes the ciphertext into the outer JSON envelope (`+33%`).
4. `GoogleDriveClient.uploadEncryptedBackup` writes the encrypted bytes into a `ByteArrayOutputStream` and calls `toByteArray()` for the multipart request body.

Peak RAM reaches **~5x–7x** raw document bytes. Even well under the `128 MiB` archive cap, backing up or restoring 20–35 MiB of PDFs/scans can trigger `OutOfMemoryError` on mid-range Android devices.

---

## 2. Proposed Streaming Architecture (`VXBK v2`)

### 2.1 Binary Envelope Layout (no Base64 file bloat)
Store raw binary records in a **temp file under `noBackupFilesDir/backup_tmp/`** (never `cacheDir` and never plaintext on disk):

```text
[Magic: "VXBK" (4 bytes)]
[Version: uint16 BE = 2]
[HeaderLen: uint32 BE (capped at 64 KiB)]
[HeaderJSON (UTF-8, unencrypted metadata: format, version, kdf, iterations, saltB64, keyIvB64, wrappedKeyB64, chunkSize, createdAt, appVersion)]
[Encrypted Stream: chunked AEAD frames]
```

Each encrypted frame (using a **fresh random per-archive 256-bit `archiveKey`** wrapped with `PortableCrypto.unwrapKey`-compatible PBKDF2-HMAC-SHA256 + AES-256-GCM using distinct `vaultx:backup:key:v2` AAD, and a **unique random 12-byte GCM IV per frame** — never reuse an archive key or nonce):

- **Concrete frame layout (implemented in Phase A reader):**
  `[isLastFrame: u8 (0|1)][iv: 12 bytes][ctLen: u32 BE][AES-256-GCM ciphertext + 16B tag]`
- **AAD binding per frame:** `"VXBK"(4) || uint16BE(2) || headerSha256(32) || uint64BE(frameIndex) || uint8(isLastFrame)`.
  - Prevents chunk reordering, truncation, extension, duplication, header tampering, or splicing across archives.
- **Chunk size:** `64 KiB` plaintext frames default (`1 KiB..1 MiB` allowed range on decode).
- **Decrypted stream payload format:** length-prefixed TLV records (sequential, single pass):
  1. `TYPE_MANIFEST (0x01)`: UTF-8 JSON containing `createdAt`, `appVersion`, `preferences`, `passwordVault` (metadata/entries/cards/TOTP/passkey metadata — small JSON), `documents` array, and `documentFiles` metadata array (id, documentId, role, sortOrder, mime, sha256, sizeBytes, originalName, addedAt) **without** file bytes. Enforces entry-count caps (`10,000` docs, `20,000` files) and a declared `sizeBytes` sum pre-check against `maxTotalPlaintextBytes`.
  2. `TYPE_FILE_BLOB (0x02)`: repeated per file — `fileIdLen (u16)`, `fileId (UTF-8)`, `byteLen (u64)`, followed by raw file bytes (no Base64).
  3. `TYPE_END (0x03)`: `recordCount (u64 BE)` + `payloadSha256 (32 bytes)` computed strictly over all preceding TLV bytes (`TYPE_MANIFEST` through last byte of last `TYPE_FILE_BLOB`, excluding `TYPE_END`'s own tag byte).

> **Mandatory future writer contract:** Every `VXBK v2` export MUST generate a fresh random 32-byte `salt`, a fresh random 32-byte `archiveKey`, a fresh 12-byte `keyIv`, and a **unique random 12-byte `iv` for every AEAD frame**. Never reuse `archiveKey` or frame IVs across frames or archives.

### 2.2 Streaming Export Flow *(Not yet implemented — Phase B)*
1. Generate fresh random `archiveKey`, `salt`, `keyIv`, and derive KEK via PBKDF2-HMAC-SHA256 (same default/minimum iteration bounds as v1).
2. Write header + open encrypted chunk writer targeting `noBackupFilesDir/backup_tmp/<uuid>.vaultx.tmp`.
3. Serialize `TYPE_MANIFEST` (metadata only) into the encrypted stream.
4. For each document file, open its repository stream (`openFileStream(file)` — decrypting from Tink/plain one chunk at a time), write `TYPE_FILE_BLOB` header + copy bytes directly into the encrypted chunk writer with a `64 KiB` buffer, generating a unique random 12-byte IV per frame and updating SHA-256 on the fly. **Never hold more than one chunk of one file in RAM.**
5. Write `TYPE_END`, flush, `fsync`, close, and atomically rename to the final backup file. Zero `archiveKey` and buffers in `finally`.

### 2.3 Streaming Restore Flow *(Reader implemented in Phase A; unwired from production UI/manager)*
1. Peek first 6 bytes (`"VXBK"` + version `uint16`):
   - **If JSON starting with `{`:** route to existing `v1` decoder (read-only compatibility).
   - **If `"VXBK"` + `v2`:** run streaming restore.
2. Unwrap `archiveKey` from `HeaderJSON` and verify passphrase (fails fast before writing anything to disk; zero `archiveKey` even on size mismatch).
3. Stream-decrypt `TYPE_MANIFEST`; validate entry-count caps, declared `sizeBytes` sum pre-check, duplicate IDs (H3), categories, safely truncate over-long non-security metadata (`title`/`note`/`originalName`) with report count, and build `DocumentRestorePlan` under `importLock`.
4. Stream each `TYPE_FILE_BLOB` directly to a staged temp file under private **`noBackupFilesDir`** (never `cacheDir` — staged blobs contain plaintext document bytes during verification!), verifying MIME magic header (from first 16 bytes), exact byte count (`<= MAX_DOCUMENT_BYTES`), and SHA-256 while writing.
5. **Two-phase commit:** only after `TYPE_END` authenticates (final AEAD tag + full stream integrity pass + zero trailing bytes):
   - Re-encrypt into Tink if Privacy Mode is enabled, move non-colliding staged files into final storage names (never overwriting existing files).
   - Commit Room rows in a single `database.withTransaction`.
   - On **any** failure/cancellation/truncation, delete all staged temp files and leave Room untouched.
6. **Required before wiring Phase B into production:** Add startup/tidy orphan pruning for any leftover `.v2-restore-*.tmp` files in `noBackupFilesDir` under `importLock` (e.g. after a sudden process kill), and verify `stagingDir.usableSpace` before staging.

### 2.4 Streaming Google Drive Upload & Download *(Not yet implemented — Phase C)*
- Replace `ByteArray`-only `uploadEncryptedBackup` body with a `StreamingRequestBody` / `File`-backed upload using **Google Drive Resumable Upload** (`uploadType=resumable`) or fixed-length streaming multipart over `HttpURLConnection.setFixedLengthStreamingMode(totalLengthL)` writing:
  1. multipart JSON metadata header
  2. raw encrypted file bytes via `64 KiB` buffer
  3. closing boundary
- For downloads, stream response directly to `noBackupFilesDir/backup_tmp/<uuid>.download.tmp` via `BoundedStreamReader.copyStreamBounded(..., maxBytes)`. (Keep `DriveBackupManager` / `GoogleDriveClient` host allowlist, `instanceFollowRedirects = false`, and HTTP 401/404 handling unchanged.)
- Resumable upload also makes large backups resilient to flaky mobile networks without re-uploading from byte 0.

---

## 3. Format Compatibility

| Archive Version | Read | Write | Notes |
| --- | --- | --- | --- |
| `VXBK v1` (JSON + nested Base64) | Supported (active) | Supported (active) | Auto-detected by leading `{`; retains full H3/M2/L10 validation. |
| `VXBK v2` (binary framed + chunked AEAD) | Phase A reader implemented (unwired) | Not yet implemented | Header starts with `"VXBK"` magic + `uint16(2)`. |

- Optional safeguard: offer an explicit "Legacy v1 compatibility" export option only if needed for downgrading to older app versions; default to `v2` only after Phase B ships.
- Keep `MIN_ALLOWED_ITERATIONS`, passphrase minimum length (`>= 8`), and strict `keyAad`/`dataAad` separation so `v1` and `v2` ciphertexts are domain-separated and cannot be substituted across versions.

---

## 4. Migration & Rollback Strategy

1. **Phase A (Reader first — implemented, unwired):** Standalone `BackupArchiveV2Reader` + unit tests alongside unchanged `v1` writer and restore path.
2. **Phase B (Wire reader + v2 writer behind flag/default):** Add orphan `.v2-restore-*.tmp` pruning under `importLock` and `usableSpace` checks, wire `detectFormat` routing in `DriveBackupManager`, and switch `buildEncryptedArchive` to output `v2` to a `File` handle in `noBackupFilesDir/backup_tmp/`. Update `BackupScreen` share/Drive upload callers to accept `File` instead of `ByteArray`.
3. **Phase C (Resumable Drive upload):** Add resumable upload path (or streaming multipart) and file-backed download with bounded byte limits.
4. **Rollback:** Because `v1` remains readable and `v2` writes to temp files before atomic commit, rolling back Phase B simply reverts the writer flag; no Room schema migration or key rotation is required. Stale files in `noBackupFilesDir/backup_tmp/` older than e.g. 24h are pruned on startup under `importLock`.

---

## 5. Test Plan (JVM + Instrumented)

1. **Round-trip streaming tests (JVM):** empty bundle, metadata-only, multi-file bundle with PDF/JPEG/PNG/WEBP, verifying exact byte/SHA-256 fidelity and `v1` backward-compatibility detection *(Phase A reader tests implemented in `Batch5H2ReaderTests.kt`)*.
2. **Tamper & truncation tests (JVM):** flip a bit in any chunk, swap chunk 0 and chunk 1, drop the final chunk, append trailing bytes, tamper `HeaderJSON`, wrong passphrase — all must throw before committing any file or DB row *(Phase A reader tests implemented)*.
3. **Memory-bound verification (JVM):** create a synthetic multi-file archive larger than the test heap budget (e.g. `-Xmx64m` with 96 MiB compressible payload or verifying peak allocated bytes via chunk-counter mock streams) and verify peak RAM stays `O(chunkSize)` rather than `O(totalArchiveSize)` *(Phase B)*.
4. **Atomicity / rollback tests (JVM + Android):** simulate `IOException` mid-stream or DB failure during restore and assert zero staged temp files remain and existing local rows/files are untouched *(Phase B)*.
5. **Drive transport tests (JVM):** verify streaming multipart computes exact `Content-Length`, streams in chunks without full buffering, enforces `ALLOWED_DRIVE_HOSTS`, and handles HTTP 401/404 *(Phase C)*.
6. **Device/runtime check (when owner unparks runtime testing):** backup & restore a ~50–80 MiB vault on a low-RAM device/emulator and monitor `ActivityManager` / Android Profiler peak Java heap.

---

## 6. Risks & Trade-Offs

- **Staging plaintext on disk:** Because `TYPE_FILE_BLOB` records are decrypted into temporary files during restore verification, Phase B MUST stage only inside app-private `noBackupFilesDir` (excluded from Android Auto Backup and external apps) and prune orphaned `.v2-restore-*.tmp` files on startup under `importLock`.
- **Temp disk usage:** Requires free disk space roughly equal to `1x` archive size in `noBackupFilesDir/backup_tmp/` during export/download (check `StatFs` / `usableSpace` before starting and fail gracefully with a clear message).
- **No partial restore before final auth tag:** Streaming restore **must not** move staged files into `vault_docs/` or commit Room rows until `TYPE_END` and the final AEAD frame tag verify — otherwise an attacker could feed a truncated archive that leaves partial data.
- **Complexity vs benefit:** Custom TLV framing must be rigorously bounds-checked (cap `fileIdLen`, `manifestLen`, `recordCount`, manifest doc/file counts, declared `sizeBytes` sum pre-check, `byteLen <= MAX_DOCUMENT_BYTES`, total archive cap) so malformed headers cannot trigger integer overflow or oversized allocations.
- **No silent downgrade:** Do not allow `v2` header claims to fall back to unauthenticated/plaintext or weaker KDF parameters.
