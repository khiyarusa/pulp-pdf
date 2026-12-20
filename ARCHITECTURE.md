# Pulp Architecture

## 1. Goals and constraints

Pulp is one offline Android application that combines reading, vector annotation, study tools, PDF editing, OCR, and local backup. The architecture is optimized for:

1. **Data preservation** — original PDFs are immutable inputs; annotations and study data are separate, checksummed, atomically written records; exports are new files.
2. **Weak-device viability** — pages are rendered off the main thread into a bounded memory-class-aware cache; layouts and annotation geometry are density/zoom/rotation independent.
3. **Engine replaceability** — rendering/text/search sit behind `PdfEngine`/`PdfSession`; editing/form/export sit behind `PdfDocumentEditor` + `RasterExportManager`. The reader, annotation and data layers do not call PDFium or PDFBox directly.
4. **Honest capability boundaries** — editing is either structurally real (PDFBox page copies, forms, encryption, metadata) or clearly labeled rasterization (compression, irreversible redaction, searchable-OCR base). No fake native annotations.
5. **No network** — the manifest requests no `INTERNET` permission.

## 2. Technology research and decisions (December 2026)

### 2.1 PDF rendering engines

| Candidate | Findings | Decision |
|---|---|---|
| **PDFiumAndroidKt** (`io.legere:pdfiumandroid:2.0.3`, runtime `pdfiumandroid-core:2.0.3`) | Maintained in late 2026 (last publication Jul 2026), PDFium native libraries for `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, thread-safe `PdfiumCore`, bitmap/tile rendering, text pages, search, outlines, links, `PdfPasswordException`. AAR manifest `minSdkVersion 24`. Apache-2.0 wrapper. | **Selected rendering/text/search engine** behind `PdfEngine`. |
| Android `android.graphics.pdf.PdfRenderer` | Platform API 21+, reliable basic bitmap rendering, but no text extraction, search, links, outlines, or password API for arbitrary encrypted files; limited control over rendering flags. | Rejected as primary engine. |
| AndroidX PDF (`androidx.pdf:pdf-viewer-fragment` / `pdf-viewer`) | Latest public artifact is `1.0.0-beta01` (alpha line before it). Still experimental, Fragment/View-oriented, adds a second renderer stack, and its editing surface is not a replacement for annotation/editing requirements. | Not used on the critical path. Re-evaluate after 1.0 stable. |
| AndroidX Ink | Useful low-latency stylus front-end, but requires newer APIs and has its own stroke model; adding it as a second path would risk inconsistent saved annotations and higher minSdk. | Not integrated in this alpha. A single custom Canvas vector engine runs on API 24+. ADR-003. |
| PDFBox-Android (`com.tom-roush:pdfbox-android:2.0.27.0`) | Mature pure-Java/Android-adapted PDF library with bitmap factories, page import, content streams, AcroForm API, encryption, text and image extraction. Last release 2023 but feature-complete for the editing subset used. Java-adapted `LosslessFactory.createFromImage(PDDocument, android.graphics.Bitmap)` avoids desktop AWT. | **Selected structural editing/export engine.** |
| MuPDF / commercial SDKs | Strong engines but AGPL/commercial licensing conflicts with a permissive Apache-2.0 project. | Rejected. |

**Engine abstraction.** `core/pdf/engine/PdfEngine.kt` defines `PdfSource`, `PdfSession` (render page, render tile, extract text, search, outline, links, text selection, char hit-testing, page rotation) and typed `PdfOpenException`. `PdfiumEngine` is the only implementation. In preview experiments the wrapper exposes password failures as `PdfPasswordException`/IO messages and enforces a global/native document lock; Pulp additionally serializes each native document through a Kotlin `Mutex` so close and render cannot race. Limits: 2 GB file, 20,000 pages, 32M pixels per render request, 2M characters per page.

Tile rendering uses PDFium's matrix+clip API. Source inspection of PDFiumAndroidKt's native wrapper (and PDFium's own embedder tests) showed that the clipping rectangle passed to `FPDF_RenderPageBitmapWithMatrix` is in **device coordinates**, while the matrix maps PDF points to bitmap pixels. Pulp passes `clipRect = (0,0,pixelWidth,pixelHeight)` and composes `scale + translate(-clipLeft*scale, -clipTop*scale)`. Pages carrying an intrinsic `/Rotate` use the rotation-aware full-page path instead. Because this behavior cannot be device-verified in the build environment, the view falls back to a capped full-page preview whenever tiles are unavailable (see FEATURE_MATRIX).

### 2.2 SDK compatibility

- `io.legere:pdfiumandroid:2.0.3` and Tesseract4Android 4.9.0 both support API 21+, but the PDFium wrapper's AAR declares **minSdk 24**. The prompt prefers API 23 if practical; keeping the maintained PDFium wrapper is more valuable than supporting Android 6.0 (API 23) with an abandoned wrapper. Therefore **minSdk = 24 (Android 7.0)**.
- `compileSdk = 37`, `compileSdkMinor = 2`, `targetSdk = 37` with AGP 9.5.3, Gradle 9.9.4, built-in Kotlin 2.4.21 (aligned via the Compose compiler plugin), KSP 2.3.16 and Compose BOM 2026.12.00.

### 2.3 OCR

- **Tesseract4Android 4.9.0** (JitPack, Apache-2.0 wrapper around Tesseract 5.5.1 / Leptonica 1.85.0) with `tessdata_fast` models for `eng`, `fas`, `ara`, `jpn`, `kor` bundled in assets (≈9.7 MB). No Google ML Kit (closed-source, Play-services-like model delivery concerns) and no remote OCR.
- `TessBaseAPI` instances are created/used/recycled per page on `Dispatchers.IO`; `ResultIterator` supplies word boxes and confidence. Language data is lazily copied from assets to `filesDir/tesseract/tessdata/` with an atomic temp-file rename.
- **Searchable PDF** uses a rasterized image per page plus an invisible text layer (PDF text rendering mode 3 “Neither”). Fonts are subset-embedded: Noto Sans (Latin), Noto Sans Arabic (Persian/Arabic), Droid Sans Fallback (CJK/Hangul). Coordinate placement uses OCR word boxes in pixels scaled to page points. RTL is written in logical order with per-word text matrices; perfect bidi shaping in every third-party viewer is not guaranteed.

### 2.4 Persistence

- **Room 2.8.5** (SQLite, WAL journaling, schema export enabled, version 1, no destructive migrations) stores metadata across ten tables: `documents`, `collections`, `annotations`, `bookmarks`, `notes`, `flashcards`, `study_sessions`, `text_snippets`, `ocr_pages`, `backup_history`.
- **Payload files** live under `filesDir/annotations/<sha256(docId)[:32]>/a_<hash(id)>-<stamp>-<i>.plp`. A payload is a custom binary `PLPA` container: magic, version, payload length, fields, CRC32. Decoder enforces limits on every length (points, rects, string, image) because local files and restored backups are untrusted.
- **DataStore Preferences** stores `AppPreferences` (JSON) atomically.

## 3. Module map

| Module | Type | Responsibility |
|---|---|---|
| `core:common` | Kotlin/JVM | Models, annotation geometry/codec/history/draft codec, `ColorPalette`/tool style policy, reader layout/tile coordinate math, page-transform math, minimal image-only PDF writer, `DocumentFormats` format detection, `TextDocumentBlocks` Markdown/text parser, text normalization, flashcard scheduler, `StudyCalculator`/`StudyFilters` statistics and search, backup format/crypto/verifier. Unit-tested on the JVM. |
| `core:pdf` | Android library | `PdfiumEngine`; `PdfDocumentEditor` (PDFBox); `DocumentImportConverter` (offline TXT/Markdown/image/CBZ → managed PDF via `PdfDocument`/`StaticLayout`/`MinimalPdfWriter`); `RasterExportManager`; `SearchablePdfBuilder`; `TesseractOcrEngine`; `AnnotationCanvasRenderer`; bundled fonts + tessdata. |
| `core:data` | Android library | Room DB/DAOs, `PulpGraph`, repositories (`DocumentRepository` format detection/conversion/atomic managed import), `AnnotationStore`, `DraftStore`, `BackupManager`, `ExportRepository`, `BackupWorker`/`BackupScheduler`. |
| `core:ui` | Android library | Material 3 theme/tokens, shared components, bilingual string catalog (`PulpStrings`, `LocalPulpStrings`, `PersianStrings`). |
| `feature:library` | Android library | Library, Recent, Collections (search, favorites/status/tag filters, sort including collection detail), multi-format import/password flow, document details, trash. |
| `feature:reader` | Android library | `ReaderPageView`, `AnnotationOverlayView`, `PageRenderManager`, `ReaderViewModel` (autosave queue, drafts, search, links, TTS, study tracking, exports), Compose reader chrome/sheets. |
| `feature:studio` | Android library | Tools hub, document picker, Study dashboard, Page Studio, OCR, Forms, Redaction, Metadata & security, Compress & extract, Images to PDF, Backup & Restore, Settings. |
| `app` | Android application | `PulpApplication`, `MainActivity`, navigation shell, share/open intent handling, locale wrapping, launcher/splash resources, manifest. |

Dependency direction: `app → feature:* → core:ui → core:data → core:pdf → core:common`. Feature modules depend on data/pdf/common/core-ui; no feature depends on another feature.

## 3.1 Multi-format import pipeline

- `DocumentRepository.importFromUri` opens a short header sniff (plus display name and MIME) and asks pure `DocumentFormats.detect` for a format: `PDF`, `TEXT`, `MARKDOWN`, `HTML`, `EPUB`, `DOCX`, `IMAGE`, `COMIC_ARCHIVE` or `UNSUPPORTED` (XLSX/PPTX/ODT/ODS/ODP/APK/JAR containers are rejected explicitly). HTML/EPUB/DOCX are parsed offline by pure `TextDocumentBlocks`/`EpubExtractor`/`DocxExtractor` (ZIP entry/size caps, container→OPF→spine traversal) and laid out as managed PDFs; embedded book images are not extracted.
- PDFs keep the existing **Reference in place** (persisted SAF permission) or **managed atomic copy** behavior. Every non-PDF format is always converted to a private, atomically written managed PDF copy; original files are never modified and become unnecessary after import. Converted imports retain their original MIME for Library badges (`TXT`/`MD`/`IMG`/`CBZ`) and go through the same PDFium open, metadata, cover, duplicate-hash, annotation and study pipelines as PDFs.
- Conversion runs on `Dispatchers.IO` inside `DocumentImportConverter` using only platform APIs: text/Markdown blocks are shaped/wrapped with `StaticLayout` (automatic strong-direction RTL/LTR) onto A4 `PdfDocument` pages; images are bounds-decoded with downsampling/flattening and encoded as JPEG pages via `MinimalPdfWriter`; CBZ/ZIP archives are read deterministically by path with page/byte caps. Conversion/IO/argument errors are wrapped in `DocumentImportException` and partial files are cleaned up by `atomicWriteStream`.
- Limits are deliberate low-end safeguards: 8 MB/1,500 pages text, 32 MB source image with ≤2,200 px decode, 300 comic pages, 96 MB total uncompressed comic image bytes and 32 MB per archive image.

## 4. Annotation model and coordinate system

- An annotation stores geometry in **PDF points in base orientation** (origin top-left, units = 1/72 inch as presented by PDFium after the page's intrinsic rotation). Viewer zoom, scrolling, density and *viewer* rotation are applied only by `PageCoordinateMapper`.
- `PageSlot` (layout output) has a displayed rect, base page point size, effective scale and viewer rotation quarter-turns. `PageCoordinateMapper.pageToView/viewToPage` applies rotation around the page center and proportional scaling. Tile planning transforms the viewport back into base orientation, computes a 768px-class grid, and filters rotated tiles by view intersection.
- Freehand strokes store `(x, y, pressure, tilt, timestampMs)`. Shapes store two defining points; boxed objects additionally store `rotationDeg`. Text highlights store page-space rects. Images/signatures carry PNG/JPEG bytes inside the payload.
- Spray dots are generated deterministically from the stroke polyline and a saved `seed`; point storage stays compact and results are reproducible after reopening.
- **Opening & motion:** Library/Study clicks call `DocumentRepository.prefetchSession`, which opens non-encrypted PDFs on a prefetch IO scope and hands the session to `ReaderViewModel.openSession` (with expiry and cancellation-safe close). `ReaderViewModel` kicks off annotation + crash-draft reads concurrently with PDFium open, publishes document summary early for the loading skeleton, and binds TextToSpeech lazily on first Read aloud. UI uses `core:ui/components/Motion.kt` (spring press scale, shared pulse skeleton) and a floating animated nav bar; Study deep-links use `reader/{docId}?page={page}` handled via `ReaderViewModel` `initialPage`.
- **Writing/zoom hot paths:** `AnnotationOverlayView` keeps a reusable incremental live-stroke `Path` (one line segment per new sampled point, zero per-frame smoothing allocation) and requests unbuffered dispatch on touch down. Committed `AnnotationCanvasRenderer` caches smoothed paths, pressure ribbons (filled variable-width paths), pencil grain paths, textured closed-shape paths and bounded StaticLayout text layouts; transient move/resize previews use a lightweight `fastPreview` path. `ReaderPageView` zooms up to 24× (layout clamp 32×), animates programmatic zoom, stages double-tap (fit→2.5×→6×→fit), and isolates the zoom percentage in its own StateFlow/composable. `PageRenderManager` uses a 30% memory-size cache (24–96 MB, 68% tile share), dense 15-step tile ladder, 4 pt tile-grid floor, center-first tile ordering and always draws the best cached full-page/preview fallback while sharper tiles render.
- **Input responsiveness:** search text fields keep keystrokes local (`SearchSheet` local query + 260 ms ViewModel scan debounce; `PulpSearchField` with 110–140 ms commit debounce for Library/Study) so large data sets never recompose on each character.
- **Reader page filters:** `PageColorFilters` defines pure 4×5 matrices for NIGHT/INVERT/GRAYSCALE/SEPIA; `ReaderPageView` installs a `ColorMatrixColorFilter` on the page bitmap paint only (annotations keep true colors) and re-invalidates when `ReaderPreferences.pageFilter` changes.
- **Study scoping/export:** `StudyFilters` accepts an optional `documentId` across all study lists; Study dashboard scopes review queue and empty states; `FlashcardCsvExport` emits RFC-4180 CSV for share-sheet/Anki-style portability.
- **Colour model:** annotation styles store opaque ARGB base colours (`ColorPalette.opaque`) plus a separate `alpha` opacity. Palette/custom/RGB/hex inputs are normalized to opaque RGB and committed explicitly; translucency is applied only through `alpha`. This prevents an alpha channel in a custom base colour from multiplying with the opacity control. `ColorPalette` provides 23 pen and 12 highlighter swatches plus Auto color selection; UI favourites/recents are bounded lists in preferences. New brushes (`CALLIGRAPHY_PEN`, `SOFT_BRUSH`, `CHISEL_MARKER`, `CHARCOAL`, `PASTEL_HIGHLIGHTER`) are appended to the `Tool` enum and map onto existing `BrushKind`/`AnnotationType` ordinals, keeping the binary annotation payload codec unchanged.
- Pixel eraser splits a stroke into contiguous surviving fragments (new deterministic/unique IDs). Stroke eraser removes the topmost unlocked hit. Both are expressed as one combined replace/remove edit.
- `AnnotationDocument` stores annotations by ID and a bounded (`120` entries / `12 MB` estimated) undo/redo stack of `Add`/`Delete`/`Replace` edits. No bitmaps are kept in history.

## 5. Rendering pipeline

1. `ReaderViewModel.loadDocument` opens a `PdfSession` (password prompted on demand), loads annotations + draft, and exposes `sessionFlow`/`annotations`.
2. `ReaderPageView` computes a `ReaderLayout` for the current viewport, mode, fit, zoom, viewer rotation and RTL direction.
3. Per visible page, `PageRenderManager.fullPageDimensions` quantizes desired pixels to 32px buckets while keeping the base aspect ratio and per-page pixel budget (`memoryClassMb * 0.24 / 10`, clamped to 1.2M–6M px; cache 16–96 MB).
4. If desired pixels fit the budget, a full base-orientation bitmap is requested via `PdfSession.renderPage`. Otherwise a ≤720px preview is shown and visible high-resolution tiles are requested via `PdfSession.renderTile`; rotated-intrinsic pages skip tiling.
5. `commitActive(keys)` cancels render jobs not needed by the current frame. `LruCache` evicts by byte count; bitmaps are never recycled inside eviction callbacks (avoiding use-after-recycle during draw).
6. `ComponentCallbacks2` trims caches on `TRIM_MEMORY_RUNNING_LOW/MODERATE/COMPLETE` and `onLowMemory`.
7. `AnnotationOverlayView` draws vector annotations in base page space through the same mapper, so annotations stay aligned during zoom/scroll/rotation.
8. Restoring position: saved page + within-page anchor fraction are converted to scroll offsets on first layout/rotation/resize.

## 6. Autosave, commits and crash recovery

- UI mutations update `AnnotationDocument` synchronously on the main thread (cheap vector copies), publish an immutable snapshot and enqueue an `AnnotationMutation`.
- A dedicated persistence `CoroutineScope` (not `viewModelScope`) owns the consumer:
  - FIFO `ArrayDeque` bounded at **64** mutations. On overflow the queue is cleared and a **full-snapshot diff** mode is set; the consumer diffs current latest snapshot against DB metadata.
  - `pendingCount` counts enqueued mutations. `saveState` shows `SAVING` immediately; `SAVED` is set only when a successful save leaves `pendingCount == 0`, the queue empty, and no pending resync. Failures retry once, then show `ERROR`; tapping the indicator triggers a snapshot resync.
- `AnnotationStore.persist`:
  1. Encode payload → write `<name>.tmp` → `fsync` → atomic rename to a new versioned filename.
  2. In a Room transaction: delete removed rows, upsert new rows referencing new payload files/checksums.
  3. Only after commit: delete old payload files not referenced by the new rows.
  4. On transaction failure: delete newly written files.
  A crash at any point leaves either the old or new complete annotation, never a torn record.
- **Crash drafts:** every UI-visible change sets `draftDirty`; a loop every 1.2s writes `AnnotationDraftCodec` (checksummed bundle, including a snapshot of the active in-progress stroke and shapes) to `filesDir/drafts/<hash>.pldraft` via atomic temp+fsync+rename. On open, a valid draft replaces DB state, `RECOVERED` is shown, and a snapshot diff is enqueued; after saving, state becomes `SAVED`. Clean `ON_STOP` flush (`flushPending`) waits up to 4s for the queue, writes any unsaved draft if the wait fails, and deletes the draft only when durable. `onCleared` repeats this with a 4s bound before closing the PDF session.
- **Corrupt payloads** are detected by checksum/decoding mismatch and skipped; IDs are reported in state so the UI can warn the user and only delete rows on explicit action.

## 7. Local backup format

```
.pulpbackup (optionally encrypted)
├── manifest.json          formatVersion, appVersion, schemaVersion, kind, createdAt, counts,
│                          includesDocuments, entries[{path,size,sha256}]
├── data/documents.json    active DocumentSummary list
├── data/collections.json  CollectionSummary list
├── data/annotations.json  annotation metadata records
├── data/study.json        notes, flashcards, bookmarks, snippets, sessions, OCR pages
├── data/settings.json     AppPreferences
├── annotations/...         PLPA payload files
├── covers/...              PNG thumbnails
└── documents/<id>.pdf      optional managed PDF copies only
```

- The ZIP is built in a temp file; every entry hash/size is computed while streaming; `manifest.json` is written last.
- Verification re-opens the ZIP and streams every entry through SHA-256, checking sizes, path traversal (`..`, leading `/`, backslashes), duplicate entries, format version and the 4 GB expansion cap.
- **Encryption**: `BackupCrypto` uses PBKDF2WithHmacSHA256 (210,000 iterations by default, 10,000..5,000,000 accepted on read), 16-byte random salt, 12-byte random IV, AES-256-GCM with 128-bit tag, header authenticated as AAD. Package layout: magic `PLPB`, version, iterations, salt, IV, ciphertext+tag. Streaming encrypt/decrypt avoids loading large backups into memory; decrypted temp files are deleted after use/failure.
- **Restore**: decrypt if needed → verify → parse JSON → optional clearing of selected categories (`replaceExisting`) → collections → documents (extract managed PDFs atomically if selected/included; preserve existing valid local file if backup lacks it) → annotations (decode verified payloads, save through `AnnotationStore` per document) → study data in one Room transaction → settings. Preview shows counts and verification errors before anything is changed.
- **Scheduling**: `BackupWorker` (WorkManager periodic, battery/storage-not-low constraints) writes an internal snapshot to `filesDir/recovery` (retention 1–20) and, if a SAF tree folder is chosen and automatic encryption is off, writes a verified unencrypted package there. Passphrases are never stored, so scheduled external encryption is intentionally skipped.
- Internal snapshots are plain packages in app-private storage. Android cloud backup/device transfer is disabled.

## 8. Editing, flattening and rasterized operations

- **Page plans** are immutable lists of `OriginalPage`, `ExternalPdfPage`, `ImagePageSource`, `BlankPageSource` with rotation delta and normalized crop. `PagePlanEditor` provides tested move/remove/duplicate/rotate/insert/replace/crop/extract.
- `PdfDocumentEditor.rewritePages` builds a new `PDDocument` via `importPage`, applies rotation/crop, metadata, text overlays and optional AES-256 encryption.
- **Overlay embedding math** (`PageTransformMath`, unit-tested) computes the 2×3 matrix that maps an upright displayed overlay bitmap into raw PDF user space for `/Rotate` 0/90/180/270 and arbitrary crop-box lower-left offsets. The same math converts displayed-orientation normalized crop rectangles into raw crop boxes. This lets annotations and Canvas-rendered text overlays (headers, footers, page numbers, watermarks with full Persian/CJK shaping) land correctly on rotated pages.
- **Flattened PDF** keeps original page content/selectable text and appends lossless transparent overlay images containing the annotations (default 2× = 144 DPI), metadata edits and decorations. Existing digital signatures are detected and warned about; the export is a modified copy.
- **Redaction** renders every page through PDFium (plus annotations), burns black rectangles in pixel space, encodes JPEG, and builds a new image-only PDF with `MinimalPdfWriter` (pure Kotlin, tested with Apache PDFBox 3 on JVM). No source text, vectors, forms, links or metadata streams survive in the output.
- **Compression** uses the same rasterization pipeline at user-selected DPI/JPEG quality, optionally flattening annotations.
- **Forms**: PDFBox-Android `PDAcroForm` field tree inspection, value setting, appearance refresh/fallback NeedAppearances, optional flatten. Signature fields are detected and never offered as text inputs.
- **Encryption**: `StandardProtectionPolicy` with 256-bit key, AES preferred, explicit permission flags. Passwords are passed in memory only.
- **Native PDF annotations export** is not implemented; the UI does not offer it. This is recorded in FEATURE_MATRIX.

## 9. UI architecture

- Single `AppCompatActivity` (`MainActivity`) hosts Compose; `PulpApplication` warms the graph, schedules local backup work and cleans orphaned annotation payloads.
- Top-level Scaffold with Material 3 bottom navigation for Library, Recent, Collections, Tools, Settings. Inner destinations hide the bottom bar.
- Reader uses two custom Android views (`ReaderPageView` + `AnnotationOverlayView`) inside `AndroidView`; Compose draws chrome, docks, sheets, dialogs and text-selection bars. The PDF rendering/drawing loop never triggers Compose recomposition per frame. Compose chrome surfaces use a non-consuming hit-test blocker (`blockCanvasTouchThrough`) so they stop canvas pass-through without cancelling child button/slider gestures; consuming events in a parent Main pass cancels Compose taps on Final-pass checks (the v0.2.0-alpha.1 regression fixed in alpha.2).
- Design tokens: warm paper/ink palette, restrained pumpkin orange (`#D96B1F`), 4/8/12/16/24/32dp spacing scale, 48dp touch targets, rounded 10–28dp shapes, Material 3 typography.
- Personalization: `PulpTheme(darkTheme, accentTheme, dynamicColor, amoledDark)` builds remembered Material 3 schemes from six curated accent families (`PulpAccents`), optional Android 12+ `dynamicLight/DarkColorScheme`, and optional AMOLED black surfaces. Preferences (`accentTheme`, `dynamicColor`, `amoledDark`) live in `AppPreferences` with defaults. Reader quick tools are ordered tool-name strings (`ReaderPreferences.quickTools`) resolved through pure `ToolDockConfig` with sanitization/caps and a FlowRow editor in Settings; `toolName()` in core:ui is the single localized tool-name map.
- Library performance/state: `LibraryUiState` caches `allTags` and carries persisted `viewMode`/`sort` loaded from and kept in sync with the settings flow. `DocumentCover` uses a bounded 8 MB `LruCache` keyed by path, mtime and compact/full variant; list mode decodes compact covers. Library grid/list share selection and actions; an in-progress `Continue reading` hero card appears only on the unfiltered home.
- Study goal/export: `dailyGoalMinutes` preference drives pure `StudyCalculator.dailyGoalProgress/remainingGoalMinutes`; `StudyExport.buildMarkdown` formats notes, flashcards, snippets, highlights and bookmarks for Android's share sheet without any network path. Feature states (`ReaderUiState`, `StudyUiState`, `LibraryUiState`) are annotated `@Immutable` and derived filters/counts are remembered to reduce recomposition work.
- Localization: `PulpStrings` + `PersianStrings` map; `LocalLayoutDirection` mirrors the Compose tree for Persian. `MainActivity.attachBaseContext` wraps locale via `createConfigurationContext`; the stored tag is synchronized with DataStore preferences. Launcher label has English/Persian resources.
- Reading/writing direction: layout engine mirrors paged modes for RTL; logical page order is preserved; annotations remain in page coordinates. Imported text computes strong direction per block so Persian/Arabic content lays out RTL.
- Study: `StudyDashboardViewModel` combines repository flows; the dashboard derives per-tab filtered lists and `StudyCalculator` statistics via `remember` to avoid rescanning on every recomposition. Snippets are created from reader text selection (`StudyRepository.addSnippet`), and study data remains local Room data with no network path.

## 10. Decisions (ADRs)

### ADR-001 — Use PDFium via maintained PDFiumAndroidKt 2.0.3 for rendering
**Status:** Accepted. **Context:** native rendering quality/performance and text APIs matter. **Decision:** wrap `io.legere:pdfiumandroid` behind `PdfEngine`; minSdk 24. **Consequences:** Android 6 excluded; engine replaceable; native library size ~9.4 MB across four ABIs.

### ADR-002 — Use PDFBox-Android for editing/forms/encryption, own minimal writer for raster pages
**Status:** Accepted. **Context:** PDFium does not edit pages/forms. **Decision:** PDFBox-Android 2.0.27.0 for structural edits and AcroForms; own tested writer for image-only PDFs. **Consequences:** old-but-stable dependency; no native annotation export; flattened/rasterized operations are clearly labeled.

### ADR-003 — One custom Canvas vector engine instead of AndroidX Ink fork
**Status:** Accepted for alpha. **Context:** Ink requires newer APIs/custom stroke model and would need a second compatible backend for older devices. **Decision:** implement all drawing/editing in a common page-point model with a single Canvas renderer. **Consequences:** consistent behavior on API 24+, identical saved annotations everywhere; no Ink low-latency prediction; revisit Ink as an optional front-end later using the same payload codec.

### ADR-004 — Versioned immutable payload files + Room metadata + bounded queue + drafts
**Status:** Accepted. **Context:** payloads can be large; SQLite rows and UI-thread writes must not threaten data. **Decision:** as described in §6. **Consequences:** orphan cleanup needed; durable ordering; Room schema upgrades require explicit migrations.

### ADR-005 — Rasterized image-only PDF for irreversible redaction and compression
**Status:** Accepted. **Context:** content-stream-level redaction is error-prone (object streams, nested forms, hidden layers, fonts). **Decision:** rebuild pages as images with burned boxes for redaction. **Consequences:** genuinely removes underlying content across the whole file, at the cost of text/links/forms; UI and export warnings state this explicitly.

### ADR-006 — Manual dependency container (`PulpGraph`)
**Status:** Accepted. **Context:** small module count, limited build memory, WorkManager construction. **Decision:** thread-safe singleton graph constructed from `Context`. **Consequences:** explicit wiring; workers and UI share repositories.

### ADR-007 — No INTERNET permission, cloud backup explicitly disabled
**Status:** Accepted. **Decision:** manifest omits network permission; `allowBackup=false`, `fullBackupContent=false`, `dataExtractionRules` exclude all domains. **Consequences:** no crash reporting/telemetry; all sync/backups are user-driven local files.

## 11. Known architectural gaps / next steps

1. Run instrumented/device tests for every custom-view interaction and PDFium tile path; add screenshot/instrumentation CI with an emulator where available.
2. Add Room migration tests and an explicit migration policy before schema v2.
3. OCR correction/raster redaction plus OCR searchable export is currently a two-step workflow; consider integrating “redact + OCR text layer” in a single export.
4. Project packages are whole-library packages rather than single-document bundles.
5. Annotation preservation through Page Studio reorder/rotation/crop is not yet projected into output pages.
6. Replace `PdfDocumentEditor`’s PDFBox 2.x dependency with a maintained line if/when an Android-compatible release appears, keeping the editor facade stable.
