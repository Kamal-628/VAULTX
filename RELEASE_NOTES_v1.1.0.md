# VAULTX v1.1.0 — UI Motion & Smooth Navigation

A polish and stability release (`versionCode = 4`, `versionName = "1.1.0"`) built on top of `v1.0.1`, preserving all wallet save crash fixes, security hardening, encrypted data formats, and backups.

## What's New
- **Smooth bottom-tab navigation:** Top-level tabs use a single crisp crossfade with `SizeTransform = null` and `rememberSaveableStateHolder` to preserve scroll/local state across switches. Simplified `GlassNavigationBar` to one smooth non-bouncy `tween` transition.
- **Fixed `AnimatedContent` transition jitter:** Resolved the double-vision shake caused by branching on live `tab`/`selectedCategory` instead of the slot's `key`, added `contentKey = { it }`, and gated Home's staggered `MotionEntrance` so it runs once on first entry rather than replaying on every tab switch.
- **Loading spinner & progress animations:** Added an inline `CircularProgressIndicator` + animated label crossfade on `GlassButton` (shown during real async saves) and a smooth rounded `LinearProgressIndicator` during file encryption migration in Settings.
- **Skeleton & shimmer loading:** Added `ShimmerPlaceholder` paired with `Crossfade` during genuine async thumbnail and document preview decoding (`StoredFileThumbnail`, `UriPreviewThumbnail`, `DocumentDetailScreen`).
- **Motion & microinteraction improvements:** Added shared native Compose primitives in `MotionSystem.kt` — `AnimatedFavoriteIconButton` (spring bounce + haptic feedback), `AnimatedCopyIconButton` (`ContentCopy` → green `Check` confirmation without storing clipboard values), `VaultExpandableSection` (collapsible Password History with rotating chevron), subtle `EmptyStateFloat` on non-sensitive empty-state icons, smooth `GlassDialog` / `GlassBottomSheet` entrance animations (with frame-0 `FLAG_SECURE` intact), and status icons in Snackbars.
- **Reduce Motion & Battery Saver support:** Centralized `LocalSystemMotionState` once at the root (eliminating per-widget `BroadcastReceiver` and `LifecycleEventObserver` duplicates). Animations, shimmer, and ambient floats automatically pause or disable under Android Reduce Motion (`ANIMATOR_DURATION_SCALE <= 0`) and Battery Saver.

## Downloads & Verification
| File | Size | SHA-256 |
| --- | --- | --- |
| `VAULTX-v1.1.0.apk` | `46,760,162` bytes (44.59 MiB) | `dd0690b7e0806747b0f988d89b59a6aeac64ec76d578ea5477027b5fd75994cf` |
| `VAULTX-v1.1.0.apk.sha256` | Checksum file | Verify with `sha256sum -c VAULTX-v1.1.0.apk.sha256` |

- **Package:** `com.vaultx.app`
- **Version:** `1.1.0` (`versionCode = 4`)
- **Android version:** Android 8.0+ (`minSdk = 26`, `targetSdk = 35`)
- **APK signing:** APK Signature Scheme `v2` & `v3` (`v1 = false`), RSA 4096-bit
- **Certificate SHA-256:** `44f8db395ac2927d5081e2f8d39fa750f0c1426e33ab432aa1c4b2390bfb84e1`

## Upgrade Instructions (from v1.0.0 / v1.0.1)
Install `VAULTX-v1.1.0.apk` directly over your existing release install — **do not uninstall** first. All releases share the exact same signing certificate, so Android upgrades in place while preserving your documents, passwords, cards, and settings. Always keep a fresh encrypted `.vaultx` backup before upgrading.

## Automated Checks
- Unit tests (`testDebugUnitTest --offline --rerun-tasks`): **`104` passed, `0` failed, `0` errors, `0` skipped**
- Android Lint (`lintDebug --offline`): **`0` errors, `27` warnings** (pre-existing style/deprecation notes; `0` warnings in `MotionSystem.kt`, `MotionEffects.kt`, `HomeScreen.kt`, and `VaultXApp.kt`)
- Release build (`assembleRelease --offline`): **BUILD SUCCESSFUL**, `apksigner` verified (`v2` + `v3`)
- On-device verification: The motion and tab-switch build was installed in place and tested on iQOO `I2217` (prior to the version bump) with data preserved and zero crashes.

## Known Limitations
- No independent third-party security audit has been completed.
- Because commit `91b43a8` removed the GCP project ID and debug OAuth client ID from source, verify Google Drive sign-in if you use cloud backup.
- Browser web-origin passkeys remain disabled; background WorkManager auto-backup is not implemented.
