# Pulp

**Pulp — A powerful, lightweight, offline-first open-source Android PDF reader, annotation studio, study workspace, and document editor by Pumpkin Labs.**

[![License](https://img.shields.io/badge/license-Apache--2.0-D96B1F.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%2024%2B-1F1B16.svg)](#android-support)
[![Offline](https://img.shields.io/badge/network-none-D96B1F.svg)](#privacy-by-design)

Pulp is a free, open-source, advertisement-free Android application for reading, annotating, studying, and editing PDF documents. It works fully offline: the app declares **no INTERNET permission**, contains no analytics or tracking SDKs, has no accounts, subscriptions, ads, or cloud dependencies.

> **Release status — v0.6.0-alpha.1 (EPUB/DOCX/HTML import, study document scope, page comfort filters & CSV export).** This release adds **EPUB, DOCX and HTML** offline text conversion into private managed PDFs; **page comfort filters** (Normal / Night soft / Invert / Grayscale / Sepia) applied to rendered pages; **per-document study filtering** across notes, flashcards, snippets and highlights (including review scope); and **flashcard CSV export** via the share sheet. Local verification: **174 JVM tests + 8 Robolectric/Compose tests, 0 failures**, compile successful; PR/main CI, Android Lint and the signed Release workflow all passed (links, sizes and SHA-256 checksums in [CHANGELOG.md](CHANGELOG.md)).
>
> **Download:** [GitHub Releases](https://github.com/khiyarusa/pulp-pdf/releases) — install the latest signed `pulp-<version>.apk`. The `.aab` is for stores/`bundletool` and is **not** directly installable on a phone. A debug-signed `-debug.apk` is also available for testing.
>
> **Previous release `v0.5.0-alpha.1`** brought the alive animated UI, faster PDF opening and deeper study workspace; see [CHANGELOG.md](CHANGELOG.md) for its full record and hashes.

## Highlights

- **Reader built for real documents** — PDFium rendering (PDFiumAndroidKt 2.0.3) on a purpose-built hardware-accelerated Canvas surface, not Compose-rendered pages. Continuous, single-page, and two-page-spread layouts; fit width/page; pinch/double-tap zoom and **animated zoom up to 24×**; center-prioritized high-resolution tile refinement with a larger tile cache, dense buckets and best-cached-page fallback; page rotation; RTL-aware spreads; search (embedded text + OCR); outline; links with confirmation; text selection; bookmarks; comfortable reading themes; brightness control; **page comfort filters** (Normal, soft Night, Invert, Grayscale, Sepia).
- **Annotation studio** — Ballpoint, fine pen, pencil, ink pen, calligraphy pen, brush, soft brush, chisel marker, marker, charcoal, highlighter, pastel highlighter, freeform highlighter, text-aware highlighter, spray tool, stroke and pixel erasers, line/ruler/arrow/rectangle/rounded rectangle/circle/ellipse/triangle/polygon/freeform shape tools, sticky notes, text boxes, images, signatures, stamps, and a transient laser pointer. Pressure and tilt input, stylus detection, stylus-only drawing, palm rejection fallback, smoothing, **incremental live-stroke rendering with unbuffered input dispatch**, cached pressure ribbons/pencil/text geometry, fast transient previews, **23 curated pen + 12 highlighter colours**, auto-pick next unused colour, favorites (up to 24) and recents (up to 16), custom hex and live RGB mixer (opaque colours with independent opacity), thickness presets, **user-pinnable quick tools** (up to 12 or none), per-tool settings persisted locally.
- **Personalization studio** — six accent families (Pumpkin, Ocean, Forest, Berry, Violet, Graphite) in light/dark, Android 12+ dynamic wallpaper colours, pure-black AMOLED dark mode, ten curated reading backdrop tones, and a redesigned Settings screen for appearance, reading, drawing and study preferences.
- **Editing existing annotations** — single/multi selection, lasso, move, resize, rotate (handle + 90° button), duplicate, copy/paste, lock/unlock, group/ungroup, z-order, style edits, delete. Command-based bounded undo/redo history.
- **Reliable local persistence** — Room/SQLite metadata plus checksummed binary payload files written atomically; bounded background persistence queue with explicit Saving/Saved/Recovered/Storage error indicator; crash-recovery drafts including the in-progress stroke; damaged rows are never silently deleted.
- **Study workspace** — document/page/chapter notes, highlights, important pages, bookmarks, text snippets saved from text selection, manual and selection-derived flashcards with spaced repetition, study session tracking with today's time, consecutive-day streak and active-day statistics, **daily study goal with progress card/editor**, **per-document study scope** across notes/flashcards/snippets/highlights and review, **one-tap Markdown study summary sharing**, **flashcard CSV export**, workspace-wide search, reading progress, text-to-speech with rate control, and dictionary/text-action integration via Android intents.
- **PDF editing studio** — page reordering, rotation, duplicate/delete, cropping, blank pages, inserting pages from another PDF or images, page numbers, headers, footers, watermarks, metadata editing, AES-256 encrypted copies, text/image extraction, rasterized compression, images-to-PDF, AcroForm inspection and filling, signature-field warnings.
- **Genuine redaction** — selected areas are burned into pages that are rebuilt as an image-only PDF, removing the underlying text, vector objects, links, and forms. The UI clearly labels this as irreversible.
- **Offline OCR** — Tesseract 5 via Tesseract4Android with bundled `tessdata_fast` models for English, Persian, Arabic, Japanese, and Korean. Searchable OCR inline in the reader and searchable PDF export with an invisible Unicode text layer.
- **Local backup & restore** — verified `.pulpbackup` packages (manifest + SHA-256 per entry), optional PBKDF2-HMAC-SHA256 (210,000 iterations) + AES-256-GCM package encryption, selective/full restore with preview, internal recovery snapshots, backup history, and WorkManager scheduled local backups. Android cloud backup and device-transfer extraction are explicitly disabled.
- **Bilingual UI** — English and Persian, including full RTL layout.
- **More input formats** — imports PDFs, **TXT/plain text, Markdown, HTML/XHTML, EPUB, DOCX, single images (JPEG/PNG/WebP/GIF/BMP) and CBZ/ZIP comic archives**. Non-PDF formats are converted offline into private managed PDF copies (Unicode/Persian RTL text layout, EPUB spine order, DOCX paragraphs/headings, deterministic comic page order, bounded page/size limits); original files are never modified and source files for converted copies are not needed afterwards.
- **Library organization** — collections, tags, favorites/Reading/Unread/Finished filter chips, search, five persisted sort orders (including inside collections), **persisted grid/list view toggle** with dense list rows and an **8 MB LRU cover cache**, **Continue reading** hero card, multi-select move/favorite/delete, recently deleted with restore, and format badges for converted documents.
- **Source protection** — original documents are never modified. Pulp stores annotations/study data separately and always exports a new copy.

## Supported input formats
| Format | How it is handled | Notes |
|---|---|---|
| PDF (`.pdf`) | Opened natively by PDFium; Reference-in-place or managed copy | Unchanged original; password-protected PDFs supported on import |
| Plain text (`.txt`, common text MIME types) | Converted offline to a managed PDF with shaped Unicode text (Persian/Arabic RTL aware) | Up to 8 MB text / 1,500 pages; UTF-8 assumed |
| Markdown (`.md`, `.markdown`, `text/markdown`) | Converted offline to a managed PDF; headings, lists, task items, quotes, code blocks, links and emphasis are simplified | Small, predictable Markdown subset; original file untouched |
| HTML/XHTML (`.html`, `.htm`, `.xhtml`, `text/html`) | Converted offline to a managed PDF; headings, paragraphs, lists, quotes, code blocks and entities parsed | Scripts/styles/head stripped; images are not embedded; text-focused layout |
| EPUB (`.epub`, `application/epub+zip`) | Follows container → OPF manifest → spine order; extracts title/author/chapter headings and text into a managed PDF | Text-focused; embedded book images are not rendered; up to 48 MB text entries / 50k blocks |
| DOCX (`.docx`, WordprocessingML) | Reads `word/document.xml` offline; headings, paragraphs, numbered lists, tabs/breaks and entities into a managed PDF | Text-focused; tables/images/shapes are not laid out as tables/graphics |
| Images (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `.bmp`; also HEIC/HEIF if the device decoder supports it) | Converted to a single-page managed PDF, downsampled to ≤ 2,200 px, aspect preserved | Image-only page; run OCR in Pulp if you need selectable/searchable text |
| Comic archives (`.cbz`, `.zip` with images) | Converted to a managed PDF with pages sorted by archive path | Max 300 pages, 96 MB uncompressed image data, 32 MB per image |
| XLSX/PPTX, ODT/ODS/ODP, APK/JAR and other binary formats | Not supported; import is rejected with a clear message | Convert to PDF externally first |

Converted documents are always stored as private managed PDF copies inside Pulp; source files are never modified or required again. Very large/over-limit files fail with an explicit error instead of being partially imported.

## Android support

| Item | Value |
|---|---|
| Minimum SDK | **24 (Android 7.0)** |
| Target / compile SDK | **37 (Android 17, minor 37.2)** |
| ABIs | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` (from PDFium and Tesseract AARs) |
| Build stack | AGP 9.5.3, Gradle 9.9.4, Kotlin 2.4.21, Compose BOM 2026.12.00 |

**Why API 24 and not 23?** The selected maintained PDFium wrapper, `io.legere:pdfiumandroid:2.0.3`, declares `minSdkVersion 24`. Choosing the actively maintained engine over an abandoned API-21 wrapper is a deliberate compatibility trade-off, recorded in [ARCHITECTURE.md](ARCHITECTURE.md).

## Install

Download the **APK** from the [v0.3.0-alpha.1 release](https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.3.0-alpha.1) (all releases are listed under [GitHub Releases](../../releases)):

- **`pulp-<version>.apk`** — **signed release APK. Install this on your Android phone.**
- `pulp-<version>-debug.apk` — debug-signed test build with application ID `dev.pumpkinlabs.pulp.debug`; it installs alongside the release app.
- `pulp-<version>.aab` — signed Android App Bundle for Google Play or `bundletool`. **An AAB is not an APK and cannot be installed directly on a phone**; Android's package installer will reject it.

1. Download `pulp-0.3.0-alpha.1.apk` on the device (or copy it to the device).
2. Tap the file. If Android asks, allow “Install unknown apps” for the browser or file manager you used.
3. If an older Pulp release signed with the same release key is installed, it upgrades in place.

```bash
# Or install with adb
adb install -r pulp-0.5.0-alpha.1.apk
```

> **Why did v0.1.0-alpha.1 fail to install?** That early release accidentally attached an **unsigned** `release-unsigned.apk` as a release asset; Android rejects unsigned APKs with “App not installed / package appears to be invalid”. AAB files are also not directly installable. Those invalid assets were removed from `v0.1.0-alpha.1` and the release pipeline was fixed in `v0.1.0-alpha.2` to sign and verify release artifacts before publishing. If you previously installed the old debug APK (`dev.pumpkinlabs.pulp.debug`), it can coexist with the new release-signed app.

Verify downloads against the `SHA256SUMS.txt` attached to each release.

**Verified release `v0.6.0-alpha.1` (latest):** PR CI `50564392204` (tests + Android Lint + builds, 8m14s), main CI `50565177639` and Release workflow `50565202946` succeeded at tag `v0.6.0-alpha.1` (merge commit `880caf0`). Downloaded signed APK: 81,924,487 bytes, versionCode 9, V2 signed/zipaligned, only harmless permissions (no `INTERNET`), SHA-256 `5bbb45a0139c3a6ce565db6483878b4b0e3c665d1bd1edf864f15bb3b7280854`; AAB 56,770,046 bytes `jar verified.` SHA-256 `4365055afe3cd8edd528ca413fa519155ce8e5ca4267e635ac9197d4a148c421`; debug APK 91,406,880 bytes SHA-256 `2026f27c921e94cd4a3a0cc6d5f6e7e9e8176df965fa549b1d88713182ce557d`; downloaded `SHA256SUMS.txt` check OK; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`. No physical-device install was run in this environment (no device/emulator/KVM).

**Previous verified release `v0.5.0-alpha.1`:** PR CI `50545193372`, main CI `50546245338`, Release `50546250492` succeeded; signed APK 81,891,539 bytes versionCode 8 SHA-256 `04f8a5d34583e80f2ad0195a8aabb2dab046bb35c1862853064aac5ccdc1ae39`; AAB SHA-256 `1770759adc6e9d384020ce766381ac8ad55f7897964eccefa80eb9144b381e6f`; debug APK SHA-256 `c00e01ac26f947e8ce815503d31f63296f96a20470babb998b1f878371f45ca5`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`.
## Build from source

Requirements: JDK 17, Android SDK Platform 37.2, Build-Tools 37.0.0, and network access for the first dependency download. Tesseract4Android 4.9.0 is resolved from JitPack.

```bash
git clone https://github.com/khiyarusa/pulp-pdf.git
cd pulp-pdf
echo "sdk.dir=/path/to/Android/sdk" > local.properties

./gradlew :core:common:test :feature:reader:testDebugUnitTest   # JVM + Robolectric Compose tests
./gradlew :app:assembleDebug         # debug APK -> app/build/outputs/apk/debug/
./gradlew lintDebug                  # Android Lint
# Release builds are signed by CI when signing secrets are configured:
./gradlew :app:assembleRelease :app:bundleRelease
```

### Release signing

No keystore or password is committed. The release workflow signs `assembleRelease`/`bundleRelease` only when all four repository secrets exist: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`. With those secrets it verifies the signed APK/AAB (`apksigner verify`, `zipalign -c 4`, `jarsigner -verify`) and publishes `pulp-<version>.apk`, `pulp-<version>.aab`, `pulp-<version>-debug.apk` and `SHA256SUMS.txt`. Without complete signing secrets it publishes **only the debug-signed installable APK** — unsigned release APK/AAB files are never attached to a release because Android rejects them as invalid packages. The release APK signer certificate (SHA-256) is `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; keep future releases signed with the same key so installed copies can upgrade in place. See [CONTRIBUTING.md](CONTRIBUTING.md#release-signing).

## Screenshots

**No screenshots are included in this alpha yet.** The automated build environment used for this release has no Android device, emulator, or display; producing images and captioning them as real screenshots would be inaccurate. Capturing screenshots on hardware/emulator is tracked in [ROADMAP.md](ROADMAP.md) and [TEST_PLAN.md](TEST_PLAN.md). Do not treat generated mockups as screenshots.

## Architecture at a glance

```
app ──► feature:library  feature:reader  feature:studio
              │                │                │
              └──────────► core:ui ◄───────────┘
                               │
                         core:data (Room, repositories, backup, SAF)
                          │              │
                    core:pdf ◄─────► core:common (pure Kotlin/JVM, tested)
```

- **`core:common`** — pure Kotlin/JVM domain models, annotation geometry, binary payload codec, draft codec, command history, deterministic reader layout and tile coordinate mapping, page-transform math, PDF image writer, search normalization, flashcard scheduler, backup manifest/verifier/crypto.
- **`core:pdf`** — engine-agnostic `PdfEngine`/`PdfSession` abstraction with a PDFium adapter; PDFBox-Android editor/exporter; Canvas annotation renderer; rasterized redaction/compression; searchable-OCR PDF builder; Tesseract OCR engine. Bundled fonts and language models live here.
- **`core:data`** — `PulpGraph` manual container, Room database/DAOs, `AnnotationStore` (atomic/versioned payload files), `DraftStore`, `DocumentRepository`, `StudyRepository`, `SettingsRepository` (DataStore), `BackupManager`, `ExportRepository`, WorkManager worker/scheduler.
- **`core:ui`** — Material 3 theme/design tokens, shared components, English/Persian string layer.
- **`feature:library`**, **`feature:reader`**, **`feature:studio`** — screens and view models. The reader’s PDF surface and annotation overlay are custom Android `View`s; Compose handles chrome, sheets, and dialogs.

Full details and decision records are in [ARCHITECTURE.md](ARCHITECTURE.md).

## Feature status

Pulp uses five honest status categories: **Implemented and verified**, **Implemented, partially verified**, **In progress**, **Not implemented**, **Unsupported by design**. The complete per-capability table with locations, tests, and limitations is [FEATURE_MATRIX.md](FEATURE_MATRIX.md).

Summary for `v0.6.0-alpha.1`:

- **Verified by passing tests (174 JVM + 8 Robolectric/Compose):** annotation geometry/codec/history/recovery, draft codec, tool/session style policy and customizable quick-tool config (defaults, sanitization, cap, toggle), colour palettes/opaque normalization/auto-colour selection, document-format detection and Markdown/text/HTML/WordprocessingML parsing/RTL heuristics, EPUB/DOCX archive text extraction with safety caps, study statistics/filters incl. per-document scope, daily goal progress/remaining, 14-day activity bucketing incl. midnight-crossing sessions, Markdown and CSV study export, page color-filter matrices, layout engine (including 1,000-page indexing and 24× super-zoom anchoring/clamping), page-coordinate/tile mapping and LOD planner/directory (including 16×/24× sharp-bucket/coverage assertions and center-first tile ordering), viewport anchor zoom and coordinate round-trips, PDF user-space display transform math, page-transform overlay/crop math, backup manifest/verification, PBKDF2/AES-256-GCM streaming crypto, PDF image writer (opened and validated with Apache PDFBox on the JVM), Persian/Arabic search normalization, flashcard scheduler, page-plan operations.
- **Verified in Robolectric/Compose:** reader touch ownership (old consuming parent cancels Button/clickable; new non-consuming hit-test blocker preserves button clicks and blocks canvas pass-through; non-consuming top AndroidView falls through to view below), the colour sheet (palette selection is opaque, custom hex normalizes alpha and applies only on tap, Auto color callback, distinct palette names) and local immediate search-sheet typing with static parent search state.
- **Compiled and built, not yet exercised on a device:** EPUB/DOCX/HTML conversion via Android `PdfDocument`/`StaticLayout`, page comfort color filters in PDFium render output, per-document study filter UI and CSV share sheet, PDFium rendering/tiling at 24× (including the rebalanced tile cache, 4 pt tile floor and center-first scheduling), live incremental stroke rendering/pressure ribbon/pencil caching and requestUnbufferedDispatch on real stylus hardware, animated zoom and double-tap cycle, new motion/skeleton/floating-nav UI on display, session prefetch/expired-session cleanup and overlapped open IO timings, deep-link page opening, review requeue/summary UI, PDFBox editing/forms/encryption, TXT/Markdown/image/CBZ conversion via Android `PdfDocument`/`StaticLayout`/`MinimalPdfWriter`, the colour sheet RGB mixer on touch hardware, accent/dynamic/AMOLED themes on display, custom quick-tool dock and Settings FlowRow on touch hardware, library grid/list switching and cover cache behavior, study goal/share UI, OCR, autosave queue, backup/restore, and end-to-end device UI flows.
- **Not implemented / limitations:** AndroidX Ink integration (custom Canvas engine is used on all API levels instead); handwritten-text recognition; native PDF annotation export (flattened PDF and Pulp project package are implemented); PAUSE of OCR is page-boundary only (cannot interrupt a single Tesseract page); automatic scheduled encrypted external backups (passphrases are never stored, so only internal snapshots are automatic when encryption is on); cryptographic PDF signing (existing signatures are detected and warned about, never claimed to be preserved); OCR quality for every language has not yet been evaluated against a corpus on hardware; AndroidX PDF is not used (only `1.0.0-beta01` fragment artifacts exist); remaining P2/P3 items are tracked in [docs/QUALITY_BACKLOG.md](docs/QUALITY_BACKLOG.md).

## Privacy by design

- No `INTERNET` permission is requested in `app/src/main/AndroidManifest.xml`.
- No analytics, ads, trackers, telemetry, crash reporters, remote configuration, or cloud sync.
- `android:allowBackup="false"`, `android:fullBackupContent="false"`, and explicit `dataExtractionRules` exclude all app data from Android cloud backup and device-to-device transfer.
- Backups are local files the user creates or schedules to a folder they choose.
- Passwords are never written to logs or disk; password dialogs use masked input.
- External links are never opened automatically.
- See [PRIVACY.md](PRIVACY.md) and [THREAT_MODEL.md](THREAT_MODEL.md).

## Documentation

- [docs/PULP_2_ENGINEERING_REPORT.md](docs/PULP_2_ENGINEERING_REPORT.md) — PULP 2.0 audit, fixes, verification and remaining limitations
- [docs/QUALITY_BACKLOG.md](docs/QUALITY_BACKLOG.md) — prioritized defects, improvements, status and decisions
- [ARCHITECTURE.md](ARCHITECTURE.md) — modules, data flow, persistence guarantees, ADRs
- [FEATURE_MATRIX.md](FEATURE_MATRIX.md) — every advertised capability with status/evidence
- [PROJECT_PLAN.md](PROJECT_PLAN.md) — phased delivery plan and acceptance criteria
- [TEST_PLAN.md](TEST_PLAN.md) — test strategy, fixtures, executed results, untested areas
- [BENCHMARKS.md](BENCHMARKS.md) — host microbenchmark results and device benchmark plan
- [THREAT_MODEL.md](THREAT_MODEL.md) — untrusted PDFs, passwords, backups, exports
- [PRIVACY.md](PRIVACY.md), [SECURITY.md](SECURITY.md), [CONTRIBUTING.md](CONTRIBUTING.md)
- [CHANGELOG.md](CHANGELOG.md), [ROADMAP.md](ROADMAP.md), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## Known limitations (alpha)

- No on-device or emulator test run has been performed yet; expect device-specific issues in rendering, gesture handling, and OEM document providers. The alpha.1 button regression itself was discovered on hardware by the user and is now reproduced/fixed with Robolectric tests, but the fix still needs a physical-device confirmation pass.
- PDFium tile rendering uses a matrix/clip path that falls back to capped full-page rendering for pages with intrinsic `/Rotate` or if the native call fails; tile appearance on hardware is unverified.
- Format conversion is offline and one-way into a managed PDF copy: converted text/Markdown layout uses a simple heading/body/list style subset (not a full Markdown renderer); HTML/EPUB/DOCX conversion is text-focused (headings, paragraphs, lists, quotes, code, breaks and entities) and does not embed book/document images or lay out tables as tables/graphics; images and CBZ become image-only PDF pages (run OCR if you need searchable text); HEIC/HEIF support depends on the device decoder; files above the documented page/size limits are rejected. Original files are never modified.
- Flattened PDF exports embed annotations/decorations as lossless image overlays; adding text boxes, stamps, headers, footers, and watermarks is flattened (not editable text). Annotations outside the page base orientation (pages with non-zero page-plan rotation/crop) are not re-projected in the Page Studio export; use the reader’s flattened export for annotated originals.
- Redaction output and compressed output are rasterized image-only PDFs (no selectable text; no links/forms). OCR can rebuild a searchable text layer for redaction output only if the user runs OCR and exports through the OCR flow on a non-redacted copy; redaction is intentionally irreversible.
- OCR pause/resume happens between pages; cancelling does not abort a single Tesseract page mid-recognition. OCR accuracy for Persian, Arabic, Japanese, and Korean is unverified on hardware.
- Searchable PDF text layer alignment is approximate; hidden text uses embedded Noto Sans, Noto Sans Arabic, and Droid Sans Fallback and skips words that cannot be encoded.
- Persian UI translation covers primary navigation and reader/studio flows; some newly added labels fall back to English. See `FEATURE_MATRIX.md`.
- External scheduled backups are skipped when automatic backup encryption is enabled.
- Release `minifyEnabled` is disabled in this alpha to reduce unverified R8 risk.

## Contributing

Contributions are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md) first. Test fixtures in `testing/corpus` are synthetic or public-domain; do not add copyrighted third-party books or proprietary PDFs.

## License

Apache License 2.0 © 2026 Pumpkin Labs. See [LICENSE](LICENSE), [NOTICE](NOTICE), and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
