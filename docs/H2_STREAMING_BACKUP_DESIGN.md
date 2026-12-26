# H2 Design Proposal: Streaming Encrypted Backup & Upload (`VXBK v2`)

> **Status:** Design proposal only (not implemented in Batch 4).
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
[HeaderLen: uint32 BE]
[HeaderJSON (UTF-8, unencrypted metadata: kdf, saltB64, iterations, wrappedKeyB64, chunkSize, createdAt, appVersion)]
[Encrypted Stream: chunked AEAD frames]
```

Each encrypted frame (using a random per-archive 256-bit `archiveKey` wrapped with `PortableCrypto.unwrapKey`-compatible PBKDF2-HMAC-SHA256 + AES-256-GCM using distinct `vaultx:backup:key:v2` AAD, or Tink `StreamingAead` `AES256_GCM_HKDF_4KB` keyed directly via HKDF from `archiveKey`):

- **AAD binding per frame:** `(format="VXBK", version=2, headerHash, frameIndex: uint64 BE, isLastFrame: uint8)`.
  - Prevents chunk reordering, truncation, extension, or splicing across archives.
- **Chunk size:** `64 KiB` plaintext frames (small constant heap buffer, fast throughput).
- **Decrypted stream payload format:** length-prefixed TLV records (sequential, single pass):
  1. `TYPE_MANIFEST (0x01)`: UTF-8 JSON containing `createdAt`, `appVersion`, `preferences`, `passwordVault` (metadata/entries/cards/TOTP/passkey metadata — small JSON), `documents` array, and `documentFiles` metadata array (id, documentId, role, sortOrder, mime, sha256, sizeBytes, originalName, addedAt) **without** file bytes.
  2. `TYPE_FILE_BLOB (0x02)`: repeated per file — `fileIdLen (u16)`, `fileId (UTF-8)`, `byteLen (u64)`, followed by raw file bytes (no Base64).
  3. `TYPE_END (0x03)`: total record count + overall plaintext SHA-256 (verified before committing DB rows).

### 2.2 Streaming Export Flow
1. Derive `archiveKey` via PBKDF2-HMAC-SHA256 (same default/minimum iteration bounds as v1).
2. Write header + open encrypted chunk writer targeting `noBackupFilesDir/backup_tmp/<uuid>.vaultx.tmp`.
3. Serialize `TYPE_MANIFEST` (metadata only) into the encrypted stream.
4. For each document file, open its repository stream (`openFileStream(file)` — decrypting from Tink/plain one chunk at a time), write `TYPE_FILE_BLOB` header + copy bytes directly into the encrypted chunk writer with a `64 KiB` buffer, updating SHA-256 on the fly. **Never hold more than one chunk of one file in RAM.**
5. Write `TYPE_END`, flush, `fsync`, close, and atomically rename to the final backup file. Zero `archiveKey` and buffers in `finally`.

### 2.3 Streaming Restore Flow
1. Peek first 6 bytes (`"VXBK"` + version `uint16`):
   - **If JSON starting with `{`:** route to existing `v1` decoder (read-only compatibility).
   - **If `"VXBK"` + `v2`:** run streaming restore.
2. Unwrap `archiveKey` from `HeaderJSON` and verify passphrase (fails fast before writing anything to disk).
3. Stream-decrypt `TYPE_MANIFEST`; validate duplicate IDs (H3), categories, metadata length caps (L10), and build `DocumentRestorePlan` under `importLock`.
4. Stream each `TYPE_FILE_BLOB` directly to a staged temp file under `noBackupFilesDir/vault_docs/.restore-<uuid>.tmp`, verifying MIME magic header (from first 16 bytes), exact byte count (`<= MAX_DOCUMENT_BYTES`), and SHA-256 while writing (re-encrypting into Tink if Privacy Mode is enabled).
5. **Two-phase commit:** only after `TYPE_END` authenticates (final AEAD tag + full stream integrity pass):
   - Move non-colliding staged files into final storage names (never overwriting existing files).
   - Commit Room rows in a single `database.withTransaction`.
   - On **any** failure/cancellation/truncation, delete all staged temp files and leave Room untouched.

### 2.4 Streaming Google Drive Upload & Download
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
| `VXBK v1` (JSON + nested Base64) | Supported (read-only) | Deprecated after v2 ships | Auto-detected by leading `{`; retains full H3/M2/L10 validation. |
| `VXBK v2` (binary framed + chunked AEAD) | Supported | Default | Header starts with `"VXBK"` magic + `uint16(2)`. |

- Optional safeguard: offer an explicit "Legacy v1 compatibility" export option only if needed for downgrading to older app versions; default to `v2`.
- Keep `MIN_ALLOWED_ITERATIONS`, passphrase minimum length (`>= 8`), and strict `keyAad`/`dataAad` separation so `v1` and `v2` ciphertexts are domain-separated and cannot be substituted across versions.

---

## 4. Migration & Rollback Strategy

1. **Phase A (Reader first):** Ship `VXBK v2` reader + unit tests alongside existing `v1` writer (zero risk to existing exports).
2. **Phase B (Writer behind flag / default):** Switch `buildEncryptedArchive` to output `v2` to a `File` handle, keeping `v1` read path intact indefinitely. Update `BackupScreen` share/Drive upload callers to accept `File` instead of `ByteArray`.
3. **Phase C (Resumable Drive upload):** Add resumable upload path (or streaming multipart) and file-backed download with bounded byte limits.
4. **Rollback:** Because `v1` remains readable and `v2` writes to temp files before atomic commit, rolling back Phase B simply reverts the writer flag; no Room schema migration or key rotation is required. Stale files in `noBackupFilesDir/backup_tmp/` older than e.g. 24h are pruned on startup under `importLock`.

---

## 5. Test Plan (JVM + Instrumented)

1. **Round-trip streaming tests (JVM):** empty bundle, metadata-only, multi-file bundle with PDF/JPEG/PNG/WEBP, verifying exact byte/SHA-256 fidelity and `v1` backward-compatibility detection.
2. **Tamper & truncation tests (JVM):** flip a bit in any chunk, swap chunk 0 and chunk 1, drop the final chunk, append trailing bytes, tamper `HeaderJSON`, wrong passphrase — all must throw before committing any file or DB row.
3. **Memory-bound verification (JVM):** create a synthetic multi-file archive larger than the test heap budget (e.g. `-Xmx64m` with 96 MiB compressible payload or verifying peak allocated bytes via chunk-counter mock streams) and verify peak RAM stays `O(chunkSize)` rather than `O(totalArchiveSize)`.
4. **Atomicity / rollback tests (JVM + Android):** simulate `IOException` mid-stream or DB failure during restore and assert zero staged temp files remain and existing local rows/files are untouched.
5. **Drive transport tests (JVM):** verify streaming multipart computes exact `Content-Length`, streams in chunks without full buffering, enforces `ALLOWED_DRIVE_HOSTS`, and handles HTTP 401/404.
6. **Device/runtime check (when owner unparks runtime testing):** backup & restore a ~50–80 MiB vault on a low-RAM device/emulator and monitor `ActivityManager` / Android Profiler peak Java heap.

---

## 6. Risks & Trade-Offs

- **Temp disk usage:** Requires free disk space roughly equal to `1x` archive size in `noBackupFilesDir/backup_tmp/` during export/download (check `StatFs` / `usableSpace` before starting and fail gracefully with a clear message).
- **Orphaned temp files on process kill:** Mitigate by writing only under `noBackupFilesDir/backup_tmp/` (excluded from Android Auto Backup) and pruning stale temp files at app startup / lock-screen transition.
- **No partial restore before final auth tag:** Streaming restore **must not** move staged files into `vault_docs/` or commit Room rows until `TYPE_END` and the final AEAD frame tag verify — otherwise an attacker could feed a truncated archive that leaves partial data.
- **Complexity vs benefit:** Custom TLV framing must be rigorously bounds-checked (cap `fileIdLen`, `manifestLen`, `recordCount`, `byteLen <= MAX_DOCUMENT_BYTES`, total archive cap) so malformed headers cannot trigger integer overflow or oversized allocations.
- **No silent downgrade:** Do not allow `v2` header claims to fall back to unauthenticated/plaintext or weaker KDF parameters.
