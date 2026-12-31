# 01 — Architecture (Rust core, thin Kotlin shell)

## 1. Audit of 0.6.0-alpha.1 (commit `3b87a14`)

| Area | State at 0.6 | Verdict for v2 |
|---|---|---|
| Code size | 112 Kotlin files, ~33.9k lines; modules `app`, `core:{common,pdf,data,ui}`, `feature:{library,reader,studio}` | Too much logic in Kotlin; module graph replaced |
| Strengths to keep | Truly offline (no `INTERNET`), originals untouched, checksummed annotation payloads with atomic writes, PDFium tile rendering, offline Tesseract OCR (5 languages), encrypted `.pulpbackup`, Persian/RTL, 174 JVM + 8 Robolectric tests | Kept as product invariants, re-implemented behind the new boundary |
| UI | Functional but described by Amin as dry/rigid: little motion, few living elements, heavy screens | Full UI rewrite with a motion-first design system |
| Formats | PDF + text conversions (TXT/MD/HTML/EPUB/DOCX/image/CBZ); EPUB/DOCX lose images/tables; ODT/RTF/FB2/MOBI/CSV/XLSX/PPTX/ODT/ODS/ODP/archives/audio/video unsupported | Full format matrix in `02-format-matrix.md`, staged delivery |
| Heavy logic | Parsers, annotation codec, geometry, search normalisation, render planning all in Kotlin | Moved to Rust crate `pulp-core`; Kotlin becomes thin |
| Size | Release APK 81.9 MB (tessdata for 5 languages + PDFBox + Tesseract + PDFium for 4 ABIs, no R8, no ABI split) | ≤ 30 MB arm64 release with R8 + ABI splits; optional OCR language packs |
| Device evidence | No real-device or emulator screenshots/benchmarks yet | Emulator evidence job in GitHub Actions from slice 1 onward |

## 2. Target architecture

```
┌─────────────────────────────────────────────────────────────────────┐
│ Kotlin + Jetpack Compose (thin Android shell)                       │
│  app shell · navigation/shared transitions · SAF/intents · TTS      │
│  Compose UI (library, reader, study, studio, settings)              │
├─────────────────────────────────────────────────────────────────────┤
│ UniFFI (typed boundary, no hand-written JNI)                        │
├─────────────────────────────────────────────────────────────────────┤
│ Rust workspace: rust/pulp-core (crate pulp-core)                    │
│  sniff/parse formats · document model · search + index              │
│  annotation codec/geometry · backup + crypto · render planning      │
│  study/flashcard logic · untrusted-input validation                 │
├─────────────────────────────────────────────────────────────────────┤
│ Native: PDFium (PDF rendering) · Tesseract (OCR, optional packs)    │
│ Storage: SQLite via Room in the shell; schema versioned and tested  │
│          against 0.6 schema; payload files checksummed + atomic     │
└─────────────────────────────────────────────────────────────────────┘
```

### Why Rust + UniFFI

- Parsers for untrusted files (PDF helpers, ZIP/CBZ, EPUB, DOCX/ODT/XLSX/PPTX, RTF, FB2, MOBI,
  images, archives, audio/video containers) must never crash the app. Rust gives memory safety,
  `Result`-based error handling, hard limits before allocation, and fast fuzzing.
- One core, many targets: the same crate builds for `aarch64-linux-android`,
  `armv7-linux-androideabi`, `x86_64-linux-android` (CI) and the host (tests/fuzzing).
- UniFFI generates the Kotlin bindings from the Rust API, so the boundary stays typed and
  testable without hand-written JNI.
- Rust is dramatically faster for text shaping prep, index building, checksum/zip parsing and
  batch conversions, which matters on weak phones.

### Rust core modules (`rust/pulp-core`)

| Module | Responsibility | Slice |
|---|---|---|
| `sniff` | Magic-byte + container detection, extension/MIME hints, category, mode flags, human reason | 00 |
| `annotation` | Versioned binary codec (writes PLPA v2, reads legacy PLPA v1 and v2), CRC32, bounds, geometry helpers | 00–03 |
| `search` | Persian/Arabic-aware normalisation (ي/ی, ك/ک, diacritics, ZWNJ, digits, case folding), match/snippet | 00, 08 |
| `document` | Unified document model: paged documents vs reflowable documents + text anchors | 04–05 |
| `convert` | TXT/MD/HTML/EPUB/FB2/MOBI/RTF/DOCX/ODT/XLSX/ODS/CSV/PPTX/ODP/images/CBZ → managed PDF or native model | 04–07 |
| `archive` | Safe ZIP/CBZ/RAR/7z/TAR/GZ browsing; zip-bomb and zip-slip rejection | 06 |
| `image` | Image sniffing, EXIF orientation, downscale planning, OCR pre-processing (binarise, deskew, crop) | 06, 08 |
| `ocr` | OCR text-layer model, confidence filtering, searchable-PDF text placement | 08 |
| `study` | Flashcard scheduler, streak/goal/session math, export formatting | 09 |
| `backup` | `.pulpbackup` v2 manifest, SHA-256 verification, PBKDF2 + AES-256-GCM envelope; legacy v1 reader | 11 |
| `render` | Page render planning (tile ladder, resolution budget, memory caps) | 00–02, 12 |
| `store` | Schema descriptor + migration validation (schema version, required tables/columns) | 00 |

Rules for every Rust module:

- Public functions are documented with `requires`/`ensures` contracts in doc comments (limits,
  atomicity, non-panicking guarantees).
- No `unwrap()`/`expect()` on untrusted input paths; library errors use `thiserror`; the UniFFI
  error type is `PulpError` with a machine code and a human message.
- Every length/count/depth read from a file is checked against a hard cap **before** allocation.
- No `unsafe` unless justified and reviewed; the crate denies `unsafe_code` by default.
- Crate lints: `clippy::all`, `clippy::perf`, `missing_docs` for the library.

### UniFFI boundary (slice 1 contract)

Namespace `pulp_core`, Kotlin package `dev.pumpkinlabs.pulp.core.rust`, library `pulp_core`:

| Export | Contract |
|---|---|
| `core_version() -> String` | SemVer of the Rust core; shown in diagnostics |
| `sniff_format(header: Vec<u8>, name: String, mime: Option<String>) -> FormatInfo` | `requires` header ≤ 8 KiB; inspects magic bytes first, extension/MIME only as hints; **never panics**; unknown input returns category `Unsupported` with a human reason. `FormatInfo { id, label, category, modes, supported, reason, extension }` |
| `encode_annotation(annotation: AnnotationRecord) -> Result<Vec<u8>, PulpError>` | Writes PLPA v2 (`magic`, `version=2`, payload length, payload, CRC32); enforces caps (points, rects, strings, image, payload size) |
| `decode_annotation(bytes: Vec<u8>) -> Result<AnnotationRecord, PulpError>` | Accepts PLPA v1 (legacy 0.6) and v2; rejects truncated/corrupt/trailing bytes with `PulpError`; caps before allocation |
| `normalize_search(text: String) -> String` | Deterministic normalisation used for live search and future index |
| `search_contains(haystack: String, needle: String) -> bool` | Normalised substring test (empty needle → false) |
| `annotation_bounds(points: Vec<StrokePoint>, rects: Vec<PageRect>) -> PageRect` | Bounding box for indexing/selection |

Later stages extend the same boundary (`convert_*`, `archive_*`, `backup_*`, `study_*`).

### Kotlin module map

```
app/                 thin shell: Application, MainActivity, navigation + shared-element host,
                     intents (VIEW/SEND), language/theme providers, debug-only sample seeding
core/rust/           UniFFI-generated bindings (committed, CI-verified in sync) + JNA + facade
core/ui/             design system: theme tokens, reading themes, motion, strings (fa/en),
                     Persian digits, glass surfaces, animated background, press feedback
core/data/           Room DB (unchanged v1 schema = lossless migration), PulpStore
                     (library/import/covers/progress/bookmarks), AnnotationStore (Rust codec +
                     atomic payload files), SettingsStore (DataStore)
core/pdf/            PDFium engine wrapper only (PdfEngine, PdfiumEngine, PdfSource)
core/common/         pure-Kotlin domain models and legacy helpers still used by data/PDF;
                     progressively replaced by Rust across stages 03–11
feature/library/     live library screen + view model
feature/reader/      live reader screen + view model + page renderer + pen overlay
feature/study|studio|settings  re-introduced in stages 08–11 after their Rust cores land
```

Dependency direction: `app → feature:* → core:{ui,data,pdf,rust,common}`; features never depend
on each other; `core:data` and `core:pdf` do not depend on UI.

## 3. Document model (target, stages 04+)

Every format resolves to one of two models so that annotations, bookmarks, search and resume work
uniformly:

- **Paged document** — pages with a fixed aspect and PDF-point coordinate space: PDF, images,
  CBZ/CBR/CB7, PPTX/ODP slides, converted reflowable documents. Annotations are `(pageIndex, x,
  y)` in page points. PDFium renders PDF; native Compose rendering renders images/slides.
- **Reflowable document** — a flow of typed blocks (heading, paragraph, image, table, code,
  quote, footnote) with stable block IDs: EPUB, FB2, MOBI, TXT, MD, HTML, RTF, DOCX, ODT. Text
  anchors are `(blockId, charOffset)`; annotations attach to anchors and survive font-size/theme
  changes.
- **Tabular / code / archive / media** are first-class viewers (table view, code viewer, archive
  browser, audio/video player) rather than forced conversions.

Originals are never modified. Conversions always write a new managed copy atomically
(temp file → fsync → rename); a failure removes the partial file.

## 4. Data migration from 0.6

- **Database**: keep `pulp.db` at Room schema version 1 with the identical entity set
  (`documents`, `collections`, `annotations`, `bookmarks`, `notes`, `flashcards`,
  `study_sessions`, `text_snippets`, `ocr_pages`, `backup_history`) and the same identity hash
  `2f9016ca79af7881e25f8778f140d727`. Installing over 0.6 keeps every row in place. Any future
  schema change ships an explicit, tested Room migration from v1 (and from every intermediate
  version).
- **Annotation payloads**: existing `.plp` files are PLPA v1. The Rust decoder reads v1 and v2;
  new writes use v2. Payload rows keep their checksum (`payloadSha256`) and atomic write flow.
- **Library files**: managed copies stay in `filesDir/library`, covers in `filesDir/covers`,
  payloads in `filesDir/annotations`; no path moves.
- **Settings**: the 0.6 DataStore file `pulp_settings` is read on first launch to carry over the
  chosen language and appearance, then new preferences are stored alongside.
- **Backups**: `.pulpbackup` v1 packages remain readable by the Rust backup module (stage 11).

Verification: an emulator test seeds a genuine v1 database + legacy PLPA v1 payload + managed
PDF + cover into the app's private data before first launch, then asserts (screenshot + log)
that the old book, its progress/favorite state, and its legacy ink annotation are visible.

## 5. Storage & durability

- Originals: referenced in place (SAF) or copied to `filesDir/library/<id>.pdf` (atomic write,
  fsync, rename).
- Metadata: Room/SQLite (`pulp.db`, WAL).
- Annotation payloads: `filesDir/annotations/<sha256(docId)[0..32]>/a_<sha256(id)[0..32]>-<stamp>-<i>.plp`,
  written atomically, SHA-256 recorded in the row, CRC32 inside the payload. Corrupt payloads are
  skipped and reported, never silently deleted.
- Covers: `filesDir/covers/cover_<id>.png`, generated on import (360 px wide) and cached.
- Settings: DataStore Preferences (`pulp_settings`).
- No files are ever written to the original document or its folder.

## 6. Security & privacy

- Manifest has **no `INTERNET`** permission; no analytics, no accounts, no cloud calls. Any
  dependency that injects `ACCESS_NETWORK_STATE`/`FOREGROUND_SERVICE` has them removed with
  `tools:node="remove"` (same as 0.6).
- All file input is untrusted: size caps before read/allocation, depth caps on nested containers,
  path-traversal rejection (`safeResolve`), zip-bomb ratio limits, no executable extraction.
- Payload checksum (CRC32) + SHA-256 verify integrity; corrupt input yields a typed error.
- Secrets never enter the repo or logs. Release signing keys live only in GitHub secrets and the
  owner's custody.
- Threat model is maintained in [`THREAT_MODEL.md`](../../THREAT_MODEL.md) and updated per stage
  that adds a parser.

## 7. Lightness and performance budgets

| Item | Budget | How it is measured |
|---|---|---|
| Release APK, arm64 (R8, ABI split) | ≤ 30 MB | `stat` of `app-arm64-v8a-release-unsigned.apk` in CI |
| Cold start → tappable library (weak-phone profile) | ≤ 800 ms | `adb shell am start -W` TotalTime on emulator; Macrobenchmark on hardware later |
| RAM while reading a normal document | ≤ 180 MB | `dumpsys meminfo <pkg>` TOTAL PSS while a PDF is open |
| Reader scroll/zoom | 60 fps steady, no frame > 32 ms in the reference scenario | frame stats / Macrobenchmark (stage 12); emulator sanity check earlier |
| Open 100-page PDF → first page | ≤ 400 ms | timed log from open request to first bitmap on the reference profile |
| Full-text search over 500 documents → first result | ≤ 300 ms | Rust index benchmark (stage 08) |
| Convert a typical EPUB/DOCX | ≤ 2 s, live progress, cancelable | Rust benchmark + emulator run (stage 04–05) |

Every stage records its measured numbers and the measurement method in `PROGRESS-V2.md`; a stage
that breaks a budget is not complete. Slice-1 evidence records APK size, cold start, RAM and
open-to-first-page on the emulator, noting that final weak-phone certification happens on
hardware in stage 12/13.

## 8. Key decisions (ADRs)

| ID | Decision | Rationale |
|---|---|---|
| ADR-1 | Rust core with UniFFI (not JNI by hand) | Typed boundary, generated bindings, fast iteration, testable core |
| ADR-2 | Keep Room schema v1 untouched for slice 1 | Zero-loss in-place upgrade from 0.6; migration is verified by test |
| ADR-3 | Keep PDFium for PDF rasterisation | Native, fast, already proven; stays behind `PdfEngine` |
| ADR-4 | Compose UI with shared-element navigation and custom motion | Delightful UI without adding a heavy navigation/DI framework |
| ADR-5 | ABI splits + R8 in release; OCR language packs outside the base APK | Meets the ≤ 30 MB budget; base install stays light |
| ADR-6 | Debug-only sample seeding intent extra | Lets CI capture real screenshots on a clean emulator without shipping test assets in release |
| ADR-7 | Evidence captured on an Android emulator in GitHub Actions | Real app output (screenshots/GIF/metrics) without heavy local builds |
