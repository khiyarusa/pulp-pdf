# Changelog

All notable changes to Pulp are documented here. Format follows Keep a Changelog; versions use Semantic Versioning.

## [0.1.0-alpha.2] — 2026-12-18

### Fixed

- **Release artifacts were not installable in alpha.1.** The alpha.1 release attached `pulp-0.1.0-alpha.1-release-unsigned.apk` and an `.aab`; Android rejects unsigned APKs with “App not installed — package appears to be invalid”, and AAB files cannot be installed directly on a phone.
- Added a stable project release signing key stored only in GitHub Actions repository secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`); the keystore is never committed. Release builds are signed with it and verified with `apksigner verify`, `zipalign -c 4` and `jarsigner -verify` before publishing.
- Release workflow now publishes only installable artifacts: `pulp-<version>.apk` (signed release, install this on Android), `pulp-<version>-debug.apk` (debug-signed, app ID `.debug`), `pulp-<version>.aab` (signed, store/`bundletool` only) and `SHA256SUMS.txt`. If signing secrets are absent, only the debug-signed APK is attached; unsigned release APK/AAB files are no longer published.
- Added checks in CI to reject unsigned release outputs, wrong package ID/version, and `INTERNET`/`ACCESS_NETWORK_STATE` permissions; release notes now include explicit install instructions and an AAB-not-directly-installable warning.
- Removed the invalid unsigned APK/AAB assets from the superseded `v0.1.0-alpha.1` release and replaced its notes with a link to alpha.2.
- Version bumped to `0.1.0-alpha.2` (`versionCode 2`). Same installable key means future alpha/beta/stable releases can upgrade in place.
- **Verified release:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.1.0-alpha.2>; Release workflow run [50386384503](https://github.com/khiyarusa/pulp-pdf/actions/runs/50386384503) succeeded. Downloaded assets were re-verified locally: all SHA-256 checksums OK; `pulp-0.1.0-alpha.2.apk` verifies with APK Signature Scheme v2, passes `zipalign -c 4`, has package `dev.pumpkinlabs.pulp` versionCode 2/versionName 0.1.0-alpha.2, four ABIs, and only harmless merged permissions; `pulp-0.1.0-alpha.2.aab` passes `jarsigner -verify`; the debug APK also verifies. The alpha.1 invalid assets were removed and the old release now points to alpha.2.

## [0.1.0-alpha.1] — 2026-12-18

First public alpha by Pumpkin Labs. This build is feature-rich but **not yet device-verified**; see README and `FEATURE_MATRIX.md`. **Superseded by alpha.2** because its attached release APK was unsigned and therefore not installable; the invalid assets were removed.

- Repository: <https://github.com/khiyarusa/pulp-pdf>
- Release: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.1.0-alpha.1>
- Verification at release: 99 JVM tests passing; Android Lint 0 errors / 12 warnings; CI run [50374390680](https://github.com/khiyarusa/pulp-pdf/actions/runs/50374390680) success; Release run [50378136269](https://github.com/khiyarusa/pulp-pdf/actions/runs/50378136269) success (unsigned release + debug-signed APK).

### Added

- **Foundation:** AGP 9.5.3 / Gradle 9.9.4 / Kotlin 2.4.21 / Compose BOM 2026.12.00 toolchain; minSdk 24, target/compile SDK 37.2; eight-module architecture (`app`, `core:common`, `core:pdf`, `core:data`, `core:ui`, `feature:library`, `feature:reader`, `feature:studio`).
- **Core domain (JVM-tested):** annotation models/geometry, compact checksummed `PLPA` payload codec, `PLDR` crash-draft codec, bounded undo/redo `AnnotationDocument`, deterministic reader layout engine with RTL and paged modes, page-coordinate rotation mapping, tile planner, PDF page transform math for `/Rotate` + crop boxes, minimal image-only PDF 1.4 writer, Persian/Arabic-aware search normalization, spaced-repetition flashcard scheduler, page-plan editor, backup manifest/verifier, PBKDF2-HMAC-SHA256 + AES-256-GCM byte/streaming crypto.
- **PDF engine layer:** `PdfEngine`/`PdfSession` abstraction; PDFiumAndroidKt 2.0.3 adapter for rendering, tile rendering, text extraction, search, outlines, links, text selection, character hit-testing; PDFBox-Android editor for page plans, crop, rotation, decorations, annotations flattening, metadata, forms, encryption, text and image extraction; rasterized compression and irreversible redaction; searchable OCR PDF builder.
- **OCR:** Tesseract4Android 4.9.0 with bundled `eng`, `fas`, `ara`, `jpn`, `kor` tessdata_fast models; lazy install; page-range jobs with progress, pause/resume/cancel; OCR search; searchable PDF export with embedded Noto Sans / Noto Sans Arabic / Droid Sans Fallback.
- **Persistence:** Room v1 database (10 tables), checksummed atomic versioned annotation payload store, bounded persistence queue with snapshot resync and Saving/Saved/Recovered/Error indicator, 1.2 s crash-draft checkpoints, DataStore preferences, managed/reference document modes, dedupe, trash/restore/purge.
- **Backup:** verified `.pulpbackup` ZIP packages, optional AES-256-GCM passphrase encryption, internal recovery snapshots with retention, manual backup to SAF, selective/full restore with preview, backup history, WorkManager scheduled local backup, cloud backup/transfer extraction disabled.
- **Library UI:** document grid, recent list, collections CRUD, tags, search, sorting, favorites toggle, batch selection, details sheet, trash, add-PDF mode sheet, password prompt, share/open intent import, cover thumbnails.
- **Reader UI:** custom hardware-accelerated `ReaderPageView` with bounded adaptive page cache + high-zoom tiles, pinch/double-tap zoom anchored to page coordinates, layouts, fit, viewer rotation, RTL spreads, search sheet with highlighting, outline, go-to-page, display settings, bookmarks/study sheet, text-selection action bar, dictionary/text-action intent, TTS with rate control, link confirmation, export sheet, keep-awake/orientation/brightness handling.
- **Annotation studio UI:** contextual docks for drawing/selection/presentation; 27 working drawing/insertion tools (handwritten text recognition intentionally omitted); color/hex/favorites/recents/opacity/thickness/smoothing/pressure style sheet persisted per tool; selection with handles, lasso, rotate, duplicate/copy/paste/lock/group/z-order/delete; style edits after creation; bitmap-free vector preview; deterministic spray.
- **Studio UI:** Tools hub, document picker, Study Dashboard (overview, notes, flashcards with review, history), Page Studio (selection, move, rotate, duplicate, delete, crop, blank pages, insert PDF pages/images, page numbers/header/footer/watermark, export all/selected), OCR screen, Forms screen, Redaction screen with drag-marking and confirmation, Metadata & security screen, Compress & extract screen, Images-to-PDF screen, Backup & Restore screen, Settings screen.
- **Design & localization:** Material 3 warm paper/ink system with restrained pumpkin orange, custom launcher/adaptive/splash icons, English and Persian string catalogs, RTL composition direction, locale wrapping in `attachBaseContext`.
- **Docs & CI:** README, LICENSE (Apache-2.0), NOTICE, THIRD_PARTY_NOTICES, PRIVACY, SECURITY, THREAT_MODEL, ARCHITECTURE, FEATURE_MATRIX, PROJECT_PLAN, TEST_PLAN, BENCHMARKS, ROADMAP, CONTRIBUTING, issue/PR templates, CI and tagged-release workflows, synthetic PDF corpus generator.
- **Tests:** JVM unit test suite for core logic, plus synthetic PDF corpus and host benchmark harness.

### Known limitations in this alpha

- No hardware or emulator verification has been performed; treat device behavior as unverified.
- Native PDF annotation export, handwritten-text recognition, cryptographic PDF signing, reader page-margin cropping, automatic orientation detection, and Macrobenchmark/Baseline Profiles are not implemented.
- Page Studio edits do not re-project Pulp annotations onto moved/rotated/cropped pages; annotated exports use the reader’s flattened export on the original layout.
- Forms are filled from a field list rather than in-place page widgets; XFA is unsupported.
- OCR quality for bundled languages has not been benchmarked on device; pause/cancel occur at page boundaries.
- Persian translation coverage is partial for strings added late in the alpha; missing entries fall back to English.
- Release builds are not minified or signed unless signing secrets are provided.
- No real screenshots are included yet (no display/device available in the build environment).

### Security

- No INTERNET permission; no analytics/ads/trackers.
- Restored document IDs and cover filenames are validated/hashed before path use.
- Password inputs are masked and never persisted; external links require confirmation and an allowlist of schemes.
