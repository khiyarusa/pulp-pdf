# Pulp Test Plan

## 1. Verification status at a glance

| Layer | Status in this release | Evidence |
|---|---|---|
| JVM unit tests (`core:common`) | **Executed and passing — 174 tests, 0 failures, 0 errors, 0 skipped** | `./gradlew :core:common:test`; see §3 |
| Robolectric + Compose UI regression tests (`feature:reader`) | **Executed and passing — 8 tests, 0 failures, 0 errors, 0 skipped** | `./gradlew :feature:reader:testDebugUnitTest`; `ReaderTouchOwnershipTest` (4), `StyleSheetColorTest` (3), `SearchSheetInputTest` (1) |
| Android compile (`:app:compileDebugKotlin`) | **Executed locally: successful** for all modules on `0.6.0-alpha.1` | local Gradle compile |
| Compile/build (debug APK, signed release APK, signed AAB) | **Executed in CI and Release workflow and passed** for `v0.6.0-alpha.1`: PR CI `50564392204`, main CI `50565177639`, Release `50565202946`; downloaded assets re-verified (`apksigner`, `zipalign`, `jarsigner`, `sha256sum -c`) | `app/build/outputs/`, GitHub Actions runs, release assets |
| Android Lint | **Executed and passed** in PR CI `50564392204`, main CI `50565177639` and Release `50565202946` for `0.6.0-alpha.1` | `app/build/reports/lint-results-debug.txt`, CI logs |
| Instrumented/UI tests on device | **Not executed** — no Android device/emulator/KVM in the development environment | Prepared test plan below; no green claim |
| Stress/fault-injection tests (process kill, storage full, OOM) | **Not executed** | Design mitigations in `ARCHITECTURE.md`; manual/instrumented plan below |
| Device compatibility matrix | **Not executed** | Plan in §5 |
| Host microbenchmarks | **Executed** | `core/common/build/reports/pulp-host-benchmark.txt`, summarized in `BENCHMARKS.md` |
| On-device performance/benchmarks | **Not executed** | Plan in `BENCHMARKS.md` |

**No claim is made that any Android device/emulator run, PDFium native call, PDFBox export, OCR model, SAF flow, or full Compose screen flow was executed successfully on Android.** The 7 Robolectric/Compose tests execute the reader touch-ownership harness and the colour-sheet interactions on the JVM; all other Android features (including the new format converter and study screens) remain classified “Implemented, partially verified” in `FEATURE_MATRIX.md`.

## 2. Deterministic fixtures

- Generator: `testing/corpus/generate_corpus.py` (stdlib only; no copyrighted content).
- Output directory: `testing/corpus/generated/`.
- Included fixtures:
  - `text-simple.pdf` — text/search fixture.
  - `text-multipage.pdf` — 6 pages, outline, external URI link, internal link.
  - `rotated-mixed.pdf` — `/Rotate 0/90/180`, mixed A4/landscape/A5 pages.
  - `plain-image-only.pdf` — Flate RGB image-only pages (OCR/scan candidate).
  - `large-300-pages.pdf` — 300-page synthetic document.
  - `unusual-large-page.pdf` — 2000 × 3000 pt page (large-page memory/tile test).
  - `truncated.pdf`, `malformed.pdf`, `empty.pdf` — error-path fixtures.
- Additional fixtures planned for the device corpus (AcroForms, encrypted files with known passwords, existing signatures, digitally signed sample, Persian/Arabic/Japanese/Korean embedded-font PDFs, malformed-deep object graph, huge embedded images) require PDFBox/JVM generation and are listed as pending in `FEATURE_MATRIX.md`. They must be generated synthetically, never copied from copyrighted sources.

## 3. JVM unit tests (executed)

Commands:

```bash
./gradlew :core:common:test :feature:reader:testDebugUnitTest --console=plain
```

Latest local result (2026-12-20, `0.6.0-alpha.1`): **174 JVM tests + 8 Robolectric/Compose tests, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESSFUL`; reports under `core/common/build/reports/tests/test/` and `feature/reader/build/test-results/testDebugUnitTest/`). Alpha.3 baseline was 156 JVM + 7 Robolectric/Compose tests; alpha.3.0-alpha.1 adds 5 pure JVM tests (`ToolDockConfigTest` 3, `StudyToolsTest` daily-goal/Markdown-export 2).

Coverage map:

| Test class | What it verifies |
|---|---|
| `AnnotationGeometryTest` | Bounds inclusive of stroke width, hit testing, rotation-aware hit test, translation clamping/locking, resize mapping/min-size/highlight rects, rotation, pixel eraser fragment splitting IDs, lasso/rect selection, visual bounds |
| `AnnotationPayloadCodecTest` | PLPA round-trips (style, points, pressure/tilt, Unicode text, rects, image bytes), checksum/trailing/truncation/forged-length rejection |
| `AnnotationDocumentTest` | Add/remove/replace undo/redo, redo clearing, duplicate IDs, exact restoration, entry and byte-budget history limits, ordering, reset, combined `applyChange` |
| `BackupFormatTest` | PBKDF2/AES-GCM byte and streaming round-trip, random salt/IV, wrong passphrase, tampered ciphertext/header/truncation, short passphrase/weak iteration rejection, manifest JSON round-trip, verifier failures (missing/checksum/size/traversal/version), draft codec round-trip/corruption |
| `MinimalPdfWriterTest` | Writes valid PDF 1.4 image PDFs with multiple page sizes; parsed back with Apache PDFBox 3 JVM; Unicode metadata round-trip; invalid input rejection |
| `TextSearchTest` | Persian/Arabic yeh/kaf/alef/diacritic/tatweel/ZWNJ folding, source-offset mapping, cross-line search, case folding, limits, compatibility form expansion, snippets |
| `FlashcardSchedulerTest` | Good/Easy/Hard/Again transitions, due selection, ease/interval bounds, interval labels |
| `ReaderLayoutTest` | Continuous/single/two-page layouts, fit width/page, zoom scaling, rotation swap, RTL mirroring, visible pages, current page ↔ scroll agreement across modes/RTL, coordinate round-trips for rotations 0–3, tile planning coverage/clipping/rotation, empty document, `slotsForGroup` equivalence across all modes/RTL/rotations, paged visible-page lookup vs brute force across RTL/zoom |
| `PagePlanEditorTest` | Move, remove-keeps-one, duplicate, rotate wrap, insert/replace/extract, crop normalization, redaction plan, overlay tokens/page ranges |
| `PageTransformMathTest` | Upright overlay matrices for `/Rotate` 0/90/180/270 and crop-box offsets; crop conversion for all rotations and 90° top-band mapping |
| `HostBenchmarkTest` | Host JVM encode/decode/draft/history/layout/PDF writer/crypto budgets |
| `DecoderRobustnessTest` | 600 random byte inputs and 600 mutated valid payloads are rejected with typed exceptions; PLPA structure validation |
| `CorpusValidityTest` | Committed synthetic corpus parsed with Apache PDFBox 3: page counts, outline/links in multipage fixture, malformed/empty/truncated fixtures rejected or unreadable |
| `PageRenderPolicyTest` | Quantization/aspect/budget limits, preview sizing, sticky tile-grid/bucket ladder, render-key completeness (generation/clip/size/rotation), LOD resolution fallback order, bucket/preview bounds |
| `LargeDocumentLayoutTest` | 1,000-page continuous visible-page binary search vs brute force, gap/pageAt edge, RTL paged visiblePages/pageAt, quality-tile coverage across zoom and viewer rotation, tile grid full coverage |
| `ViewportMathTest` | Anchored zoom preserves page point across modes/rotations/RTL/zoom levels (where scroll unclamped), screen↔document round-trips at 0.25×–8×, zoomed paged snap preservation, rotated canvas transform equivalence |
| `PdfPageDisplayTransformTest` | PDF user-space ↔ top-left display transform for crop-box offsets and all quarter turns, corner mapping, rect normalization, PDFium RectF field normalization/fallback |
| `ToolStylePolicyTest` | Every tool range/control (including stamp font-size control), primary size application/clamping, independent per-tool styles across switching/re-entry, last-tool restoration, polygon clearing, colour favorites/recents, selection control policy |
| `AnnotationRegressionTest` | Edge-touching translation no jump/crash, group shared clamp, closed-shape interior/closing-edge hit test, 4×90° stroke round-trip, drift-free pivot rotation, highlight rotation storage/hit test |
| `AnnotationRecoveryTest` | DB-authoritative draft merge (newer DB kept, newer draft edit wins, draft-only added, preview filtered, foreign doc ignored, idempotent), draft encode document-id limit |
| `ReaderTouchOwnershipTest` (`feature:reader`, Robolectric + Compose) | **P0 regression coverage:** old parent-Main-pass consuming modifier cancels Material `Button` and `clickable` row (0 clicks); new non-consuming blocker allows button clicks while keeping full-screen `AndroidView` untouched; blank chrome blocks pass-through; non-consuming top AndroidView falls through to underlying view |
| `StyleSheetColorTest` (new in alpha.3, `feature:reader`, Robolectric + Compose) | Palette swatch applies opaque ARGB (`Crimson` → `0xFF991B1B`); Auto color invokes callback; custom hex `#7F123456` is not applied while typing and applies normalized opaque `0xFF123456` on Apply; palette names are distinct within each palette |
| `ColorPaletteTest` (new in alpha.3) | Opaque normalization strips alpha but preserves RGB; RGB channel clamping; palette/member uniqueness and opacity; auto-colour picks first unused, ignores alpha variants, cycles on fully-used palettes; highlighter vs pen palette selection; annotation-selection palette heuristic; curated favorites coverage; new brush defaults/type mapping |
| `DocumentFormatsTest` (expanded in alpha.6.0-alpha.1) | Detection from extension/MIME/magic for PDF, TXT/Markdown, images, CBZ/ZIP; explicit rejection of ZIP-office formats (DOCX, EPUB); MIME/badge/title helpers; Markdown headings/lists/tasks/quotes/code/inline cleanup parsing; plain-text paragraphs and Persian RTL detection |
| `StudyToolsTest` (expanded in alpha.3.0-alpha.1) | Empty statistics; today/total/session counts and 3-day streak; streak grace for yesterday and break after a gap; active session elapsed time and midnight-crossing contribution; case-insensitive note/flashcard/highlight/snippet/bookmark filters; daily goal fraction/remaining with invalid-goal fallback and rounding; `StudyExport.buildMarkdown` empty state, all sections, fallback document titles and multiline snippets |
| `ToolDockConfigTest` (new in alpha.3.0-alpha.1) | Default quick tools valid/bounded/non-empty; resolve drops unknown/duplicate/non-pinnable names and caps at 12; explicit empty list preserved while corrupted non-empty falls back to defaults; order-preserving toggle add/remove, non-allowed no-op, limit respected |
| `ViewportMathTest` (expanded in alpha.4.0-alpha.1) | 24× zoom anchoring across all modes/rotations/RTL; internal layout no longer clamps 24× to 12× and clamps >32×; tile floor/bucket sizing at 12–50 px/pt |
| `StudyToolsTest` (expanded in alpha.5.0-alpha.1) | `recentActivity` day bucketing, oldest→today ordering, isToday flag, out-of-window sessions, midnight-crossing active split, invalid day-count clamping |
| `StudyToolsTest` (expanded in alpha.6.0-alpha.1) | Per-document scope filters across notes/cards/highlights/snippets/bookmarks; flashcard CSV escaping of quotes/commas/newlines and empty input |
| `OfficeDocumentsTest` (new in alpha.6.0-alpha.1) | HTML heading/paragraph/list/quote/pre/entity parsing and script/style stripping; WordprocessingML headings/runs/lists/breaks/entities; DOCX ZIP extraction + missing content error; EPUB container→OPF→manifest→spine ordering, title/author, image skip, empty-text error; archive total-size caps and path normalization |
| `PageColorFiltersTest` (new in alpha.6.0-alpha.1) | Unknown filter normalization, matrix dimensions, night white→dark/black→light mapping, invert/grayscale/sepia channel shapes |
| `LargeDocumentLayoutTest` (expanded in alpha.4.0-alpha.1) | Tile coverage at 16×/24× across rotations; every tile pixel bucket ≥ displayed tile width (sharpness guard); deterministic center-first tile ordering independent of input order; 4 pt floor at extreme zoom |
| `SearchSheetInputTest` (new in alpha.4.0-alpha.1, `feature:reader`, Robolectric + Compose) | Typing into the reader search sheet renders immediately and calls `onQueryChange` even when the supplied `SearchUiState` is static, guarding the local-query latency architecture |

Alpha.4.0-alpha.1 debugging notes / fixes:

- Writing lag root causes: per-move full-stroke smoothing allocation storm, per-frame pressure `drawLine` loops, uncached pencil/spray generation and expensive preview overrides. Replaced with an incremental live-stroke Path, fast lightweight previews, cached pressure ribbons/pencil paths/text layouts and throttled draft snapshots; unbuffered touch dispatch added.
- Zoom quality root causes: layout-engine silent 12× clamp (while UI constant was 8×), tile grid 32 pt floor leaving buckets below displayed size at high zoom, small tile cache causing LRU thrash when many visible high-zoom tiles exceeded budget, over-rendered sparse ladder buckets, preview-only fallback in tile mode and no central-tile prioritization. Raised zoom to 24×/32× clamp, lowered tile floor to 4 pt, rebalanced 30% memory cache with 68% tile share, densified ladder, prioritized center tiles with deterministic order and always used best cached full-page fallback.
- Typing/search lag root causes: reader search query lived in ReaderUiState, forcing full reader recomposition per character; library/study search likewise filtered/recomposed per keystroke. SearchSheet now owns local query + ViewModel debounces scanning; new `PulpSearchField` keeps local text and debounces Library/Study commits.
- Compose zoom pill isolated into its own StateFlow/composable so pinch/double-tap zoom never recomposes the full reader tree; layout/viewport reports throttled.

Alpha.3.0-alpha.1 review notes / edge cases fixed during implementation:

- `ToolDockConfig.resolve` distinguishes explicitly empty preferences (user chose no pinned tools) from corrupted non-empty tool lists (falls back to curated defaults), while filtering legacy/unknown/non-pinnable names and enforcing the 12-tool cap.
- Library sort/view preferences are restored from DataStore and kept in sync without recomputing the grid when unrelated preferences change; collection header and `Continue reading` header avoid nullable smart-cast/always-true conditions.
- Theme accent selection turns off dynamic wallpaper colours when the user explicitly picks an accent, so the chosen accent is visible immediately; dynamic colour is gated to Android 12+ with a disabled switch/explanation on older devices.
- Library list-mode selection icon distinguishes selected vs unselected rows; empty study export shows a localized message instead of sharing an empty document; invalid/zero study goals fall back to 20 minutes rather than dividing by zero.
- Cover cache keys include path, mtime and compact/full variant so list thumbnails cannot collide with full grid covers in the 8 MB LRU.

Alpha.3 review defects caught and fixed:

- Hidden `collectionFilter` leaked from Collections into Library/Recent bottom-nav tabs (filtered grid with escaped collection chrome); fixed by closing collection state on tab changes and clearing filters when opening a collection.
- New pastel highlighter was mapped to `AnnotationType.INK` in the overlay gesture/preview branch instead of `HIGHLIGHT_FREEFORM`; both branches now use `AnnotationPresets.typeFor`.
- Custom alpha colours could still be persisted into annotation style/reducer paths; all colour entry points now normalize through `ColorPalette.opaque`, with the opacity slider as the single transparency control.
- Extension-less content URIs were misclassified as PDF because of a `"document.pdf"` fallback name; now detected from a sniffed header plus MIME, and ZIP-based office formats are rejected explicitly.
- Conversion `IllegalArgumentException` (bad archive/image) escaped as a generic exception instead of a user-facing `DocumentImportException`.
- RGB mixer did not update the live preview until Apply; it now previews the mixed colour live while still committing only on explicit Apply (tested so typing does not commit).

Defects caught and fixed during earlier development (examples):

- `AnnotationPayloadCodec` originally wrote eight zero bytes for a null fill color while the decoder skipped them, corrupting subsequent fields for default styles. Fixed to write the optional field only when present; regression test added.
- `MinimalPdfWriter` metadata strings needed PDF text-string BOM encoding; PDFBox verification caught raw-hex parsing and drove the fix to UTF-16BE literal strings with octal escapes.
- `ReaderLayoutEngine.nextPageIndex` briefly mirrored logical progression for RTL; corrected because RTL affects physical placement/scroll, not logical page order.
- `PageTransformMath` rotation-270 and 90° crop test expectations were corrected against the physical rotation mapping (test-first math review); the math implementation matched the verified corner transforms.

### 3.1 Release artifact verification — `v0.2.0-alpha.3` (executed after download)

- Release URL: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.3>; tag `v0.2.0-alpha.3` → merge commit `a6bcd75381646db2e9171f27c9035cd3cf9b65c4`.
- Release workflow `50468085574` succeeded with signing secrets detected; PR CI `50466593003` and main CI `50468043601` succeeded.
- `pulp-0.2.0-alpha.3.apk`: 81,793,239 bytes; `apksigner verify --print-certs` → Verifies (v2); signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; `aapt2 dump badging` → package `dev.pumpkinlabs.pulp`, versionCode 5, versionName `0.2.0-alpha.3`, target 37, ABIs arm64-v8a/armeabi-v7a/x86/x86_64, permissions only WAKE_LOCK/RECEIVE_BOOT_COMPLETED/app-private dynamic receiver (no INTERNET/ACCESS_NETWORK_STATE); SHA-256 `0524f3a9f0a1e90326c8b82fb86adf8e58d57f45e9e8fdf564c507ae9b13fff3`.
- `pulp-0.2.0-alpha.3.aab`: 56,646,223 bytes; `jarsigner -verify` exit 0 (`jar verified.`; standard certificate-chain warning only); SHA-256 `5aae90a3ff94f03bfd83eb3bf460b8bc28303a6af562acdefaf300736f868c3f`.
- `pulp-0.2.0-alpha.3-debug.apk`: 91,210,092 bytes; V2 verifies; zipaligned; SHA-256 `f60fb7796d0f5226fe12fc4985434bc0d162830e9320e473fab8b97446d688da`.
- `sha256sum -c SHA256SUMS.txt` on downloaded assets: all three OK. No physical-device install was performed.

### 3.2 Release artifact verification — `v0.3.0-alpha.1` (executed after download)

- Release URL: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.3.0-alpha.1>; tag `v0.3.0-alpha.1` → merge commit `34266ac629f0a4d27e8504882e8e11d20bb9f659`.
- Release workflow `50486321943` succeeded with signing secrets detected; PR CI `50485404275` and main CI `50486317227` succeeded.
- `pulp-0.3.0-alpha.1.apk`: 81,842,387 bytes; `apksigner verify --print-certs` → Verifies (v2); signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; `aapt2 dump badging` → package `dev.pumpkinlabs.pulp`, versionCode 6, versionName `0.3.0-alpha.1`, target 37, ABIs arm64-v8a/armeabi-v7a/x86/x86_64, permissions only WAKE_LOCK/RECEIVE_BOOT_COMPLETED/app-private dynamic receiver (no INTERNET/ACCESS_NETWORK_STATE); SHA-256 `fa1a74de1b600deef7a6c4f77ed67a7d6720cba93bfd665b653fcac7df510da8`.
- `pulp-0.3.0-alpha.1.aab`: 56,693,804 bytes; `jarsigner -verify` exit 0 (`jar verified.`; standard certificate-chain warning only); SHA-256 `141b58e47366b75f6e55c1cb0f349dab85ca70846c24e5c69f454430037b1d19`.
- `pulp-0.3.0-alpha.1-debug.apk`: 91,275,628 bytes; V2 verifies; zipaligned; SHA-256 `3842172af84ed096aec3b6813f5ae7321e86aa595db6fc3b8b86d8caf798d316`.
- `sha256sum -c SHA256SUMS.txt` on downloaded assets: all three OK. No physical-device install was performed.

### 3.3 Release artifact verification — `v0.4.0-alpha.1`

- Release URL: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.4.0-alpha.1>; tag `v0.4.0-alpha.1` → merge commit `c4c6c5328870317d7a23459a61d53eef8d1c460c`.
- Release workflow `50528432128` succeeded with signing secrets detected; PR CI `50527527880` and main CI `50528427015` succeeded.
- `pulp-0.4.0-alpha.1.apk`: 81,842,387 bytes; `apksigner verify` → Verifies (v2); signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; package `dev.pumpkinlabs.pulp`, versionCode 7, versionName `0.4.0-alpha.1`, four ABIs, only harmless permissions; SHA-256 `9a0407b4d99f0f05e002cb84d93656ce12ea4af12bd63897a6e83f3b5b8a1534`.
- `pulp-0.4.0-alpha.1.aab`: 56,702,399 bytes; `jarsigner -verify` exit 0 (`jar verified.`); SHA-256 `88a0e7a281f2317ab38201a29a5b92a4f3b3929370c126b2d026073638a0179b`.
- `pulp-0.4.0-alpha.1-debug.apk`: 91,292,016 bytes; V2 signed, zipaligned; SHA-256 `d11d344f82ce9387ef6b935b91694c97a9c0ce57b7c4ee2214f3dd06c1364fdf`.
- `sha256sum -c SHA256SUMS.txt` on downloaded assets: all three OK. No physical-device install was performed.

### 3.4 Release artifact verification — `v0.5.0-alpha.1`

- Release URL: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.5.0-alpha.1>; tag `v0.5.0-alpha.1` → merge commit `78b9f0fff53be3ef48f227e0d381c7711e167e8e`.
- Release workflow `50546250492` succeeded with signing secrets detected; PR CI `50545193372` and main CI `50546245338` succeeded.
- `pulp-0.5.0-alpha.1.apk`: 81,891,539 bytes; `apksigner verify` → Verifies (v2); signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; versionCode 8 / versionName `0.5.0-alpha.1`, four ABIs, only harmless permissions; SHA-256 `04f8a5d34583e80f2ad0195a8aabb2dab046bb35c1862853064aac5ccdc1ae39`.
- `pulp-0.5.0-alpha.1.aab`: 56,750,453 bytes; `jarsigner -verify` exit 0 (`jar verified.`); SHA-256 `1770759adc6e9d384020ce766381ac8ad55f7897964eccefa80eb9144b381e6f`.
- `pulp-0.5.0-alpha.1-debug.apk`: 91,373,932 bytes; V2 signed/zipaligned; SHA-256 `c00e01ac26f947e8ce815503d31f63296f96a20470babb998b1f878371f45ca5`.
- `sha256sum -c SHA256SUMS.txt` on downloaded assets: all three OK. No physical-device install was performed.

### 3.5 Release artifact verification — `v0.6.0-alpha.1`

- Tag `v0.6.0-alpha.1` created at merge commit `880caf0` (PR #7). PR CI `50564392204` passed in 8m14s; main CI `50565177639` and Release workflow `50565202946` succeeded with signing secrets detected.
- `pulp-0.6.0-alpha.1.apk`: 81,924,487 bytes; `apksigner verify` → Verifies (v2); signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; versionCode 9 / versionName `0.6.0-alpha.1`, four ABIs, only `WAKE_LOCK`/`RECEIVE_BOOT_COMPLETED`/app-private dynamic-receiver permission (no `INTERNET`); SHA-256 `5bbb45a0139c3a6ce565db6483878b4b0e3c665d1bd1edf864f15bb3b7280854`.
- `pulp-0.6.0-alpha.1.aab`: 56,770,046 bytes; `jarsigner -verify` exit 0 (`jar verified.`); SHA-256 `4365055afe3cd8edd528ca413fa519155ce8e5ca4267e635ac9197d4a148c421`.
- `pulp-0.6.0-alpha.1-debug.apk`: 91,406,880 bytes; V2 signed/zipaligned; SHA-256 `2026f27c921e94cd4a3a0cc6d5f6e7e9e8176df965fa549b1d88713182ce557d`.
- `sha256sum -c SHA256SUMS.txt` on downloaded assets: all three OK. No physical-device install was performed.

## 4. Instrumented & UI test plan (not executed yet)

### 4.1 Room / persistence instrumentation (`core/data/src/androidTest` — to add)
- DAO CRUD/flows, transaction rollback behavior, cascade delete on document purge.
- `AnnotationStore` round-trip, checksum corruption detection, old-payload cleanup only after commit, versioned filename behavior, concurrent writers serialized, snapshot diff.
- `DraftStore` save/load/delete with simulated process-death leftovers.
- `DocumentRepository` import via `MockContentResolver`/temp files, dedupe by hash, managed copy atomicity, storage precheck error.
- **Migration tests** from every schema version before any DB version bump.

### 4.2 Backup/restore instrumentation
- Create manual backup (plain + encrypted), inspect manifest/entries with independent ZIP/hash checks, restore merge and replace, selective categories, missing document file warning, corrupt entry rejection, wrong passphrase, truncated package, path traversal attempts, internal snapshot retention pruning, scheduled worker run with a fake SAF folder via `DocumentFile` provider.
- **Fault injection:** kill process between payload write and DB commit, during draft write, during backup copy; verify old or new valid state and no silent overwrite.

### 4.3 PDF engine/editor instrumentation
- Synthetic corpus rendering: page count, first-page render, all page sizes, rotations, tile vs full path visual equality (perceptual hash threshold), memory under cache budgets.
- Text extraction/search: ASCII, multi-page, outlines, links; Persian normalization on synthetic embedded-font PDFs.
- PDFBox exports: open outputs with PDFBox/Pdfium and assert page count/size/rotation/crop, flatten visual smoke via bitmap compare, metadata, AES open with correct/wrong password, form values, extraction counts, redaction text absence (extractText returns no original secret string), searchable PDF extracted OCR layer.
- PDFs with existing signatures: warning shown; no claim of preserved signatures.

### 4.4 Compose UI tests (emulator)

> Partial automated coverage now exists on the JVM via Robolectric in `feature:reader` (`ReaderTouchOwnershipTest`, 4 tests) and runs in CI. The full device/emulator matrix below still requires hardware/emulator execution.
- Library: add reference/managed copy, password prompt, search/sort/collection CRUD, document details, batch actions, trash/restore/purge.
- Reader: open, page navigation (continuous/single/spread), RTL spread order, zoom controls/anchors, rotation, outline/search jump, bookmark toggle, display sheet apply/theme, export sheet launch intents via fake contract.
- Annotation: select every tool, draw stroke, undo/redo, eraser, selection move/resize/rotate, lasso, copy/paste, lock/delete/group/z-order, style edits, sticky/text/stamp/image/signature dialogs, laser not persisted, text selection actions.
- Study: add/edit/delete note/flashcard, review rating updates due, dashboard tabs, TTS mocked.
- Studio: Page Studio operations + export, OCR job with fake engine + progress/pause/cancel, Forms fill + flatten, Redaction mark/confirm/export, Metadata/encryption validation, Convert, Images-to-PDF, Backup/Restore preview/restore, Settings theme/language.
- Accessibility: TalkBack traversal labels on icon buttons; font scale 200%; RTL screenshots.

### 4.5 Stress/resilience tests (device/emulator)
- 1,000+ page synthetic PDF scrolling and jump-to-end; large 2000×3000 pt page at 800% zoom; rapid tool switching during active stroke; 10k-point strokes; 100 rapid undo/redo; 500 annotations; repeated process kills during drawing; low-memory `am send-trim-memory` / `am kill`; `adb shell am force-stop`; storage near full via `dd`; interrupted export/backup (cancel/process kill); reopen after crashes and verify draft recovery and DB checksums.

## 5. Device compatibility matrix (to execute)

| Target | API | ABI | Focus |
|---|---|---|---|
| Android 7.0 phone/emulator | 24 | armeabi-v7a / x86 | Min SDK, legacy launcher vector icon, PDFium + Tesseract libs, SAF |
| Android 10 | 29 | arm64-v8a / x86_64 | Scoped storage, dark theme, WorkManager |
| Android 13 | 33 | arm64-v8a | Notification-less periodic work, TTS, SAF providers |
| Android 16/17 | 36/37 | arm64-v8a | Edge-to-edge, predictive back/insets, large screens/foldables |
| Low-RAM (2 GB) | any | arm64 | Memory trimming, tile fallback, 300-page PDF |
| Stylus device | any | arm64 | Pressure, tilt, eraser button, palm rejection, stylus-only |
| Tablet / landscape | any | arm64 | Two-page spreads, RTL, adaptive grids |

## 6. CI verification

- `.github/workflows/ci.yml` runs `:core:common:test` **and** `:feature:reader:testDebugUnitTest` (Robolectric/Compose touch-ownership tests), Android Lint, debug/release builds, checksums and uploads artifacts/reports.
- `.github/workflows/release.yml` runs the same test suites on `v*` tags/manual dispatch and publishes a prerelease with artifacts and checksums; optional signing via repository secrets.
- **Observed CI result for main commit `01a32e5`:** run [`50374390680`](https://github.com/khiyarusa/pulp-pdf/actions/runs/50374390680) completed with **success** — JVM unit tests, Android Lint, `assembleDebug`, `assembleRelease`, `bundleRelease`, checksum generation and artifact uploads all passed.
- CI artifact `pulp-debug-and-unsigned-artifacts` was downloaded and inspected locally: `app-debug.apk` 87 MB (V2 debug-signed, 3 harmless normal permissions, four ABIs), `app-release-unsigned.apk` 78 MB (correctly unsigned, same merged permissions and ABIs), `app-release.aab` 54 MB. No `INTERNET`, `ACCESS_NETWORK_STATE`, or `FOREGROUND_SERVICE` permission appears in the merged APK badging.
- The first CI run failed in the third-party `android-actions/setup-android@v3` step (incompatible with the runner's newer `sdkmanager`); it was replaced with a shell step that uses the runner's preinstalled Android command-line tools. A subsequent run was intentionally cancelled by the workflow's concurrency group when newer docs were pushed; the third run succeeded as above.
- **Alpha.1 installer defect (found after release, fixed in alpha.2):** Release workflow run [`50378136269`](https://github.com/khiyarusa/pulp-pdf/actions/runs/50378136269) published `pulp-0.1.0-alpha.1-release-unsigned.apk` and an `.aab` because no signing secrets were configured. `apksigner verify` confirms that file **does not verify** (`Missing META-INF/MANIFEST.MF`); Android rejects it with *“App not installed — package appears to be invalid”*. AAB files are also not directly installable. Those assets were removed from `v0.1.0-alpha.1`; its notes now mark it superseded. The debug APK was installable but debug-signed.
- **Release workflow fix:** the workflow now signs release APK + AAB when all four signing secrets exist, verifies them (`apksigner verify`, `zipalign -c 4`, `jarsigner -verify`), validates package id/version and forbidden permissions, and **never publishes unsigned release APK/AAB files**. Without complete secrets it publishes only the debug-signed APK. A first signing run failed at the publish step because GitHub forbids `--latest=true` on prereleases; the flag was removed and the workflow rerun via `workflow_dispatch` for tag `v0.1.0-alpha.2` on commit `d1279cd`.
- **Observed Release workflow result for v0.1.0-alpha.2:** run [`50386384503`](https://github.com/khiyarusa/pulp-pdf/actions/runs/50386384503) completed with **success**. Signing secrets were detected; unit tests, Lint, signed release/debug builds, signature/alignment verification and publishing all passed.
- **Published prerelease:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.1.0-alpha.2>
  - `pulp-0.1.0-alpha.2.apk` — 81,645,511 bytes; **signed release APK**; `apksigner`: Verifies, V2 scheme; `zipalign -c 4`: successful; package `dev.pumpkinlabs.pulp` versionCode 2 versionName `0.1.0-alpha.2`; ABIs arm64-v8a/armeabi-v7a/x86/x86_64; merged permissions only `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, app-private dynamic-receiver; signer certificate SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`. SHA-256: `4a8629db85aa6115a0f531ff555a8286bb9e8a66b56c98b1f1d1ade59f319185`.
  - `pulp-0.1.0-alpha.2.aab` — 56,493,082 bytes; `jarsigner -verify`: `jar verified.`; SHA-256: `90a2969630d0c43527ce2fdf7c845dce1b83c05d10775574b513a9877ed6e760`. Not directly installable on a phone.
  - `pulp-0.1.0-alpha.2-debug.apk` — 90,964,064 bytes; debug-signed (app ID `dev.pumpkinlabs.pulp.debug`); `apksigner`: Verifies, V2 scheme; SHA-256: `ae92f0ec1275d4f6e30fc0bb595c841c5416163417f6274900a77f982e6f2118`.
  - `SHA256SUMS.txt` — locally downloaded assets re-checked with `sha256sum -c`: all OK.
- **Superseded alpha.1:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.1.0-alpha.1> now has no assets and points to alpha.2.
- **PULP 2.0 quality release `v0.2.0-alpha.1` (2026-12-18):** CI runs [50411090141](https://github.com/khiyarusa/pulp-pdf/actions/runs/50411090141) (code commit `fde180e`), [50412190426](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412190426) (docs commit `b585fe1`) and [50412196342](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412196342) (main release commit `3edd410`) all succeeded including tests, Android Lint and build artifacts. Release workflow [50412227816](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412227816) succeeded with signing secrets detected and published prerelease <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.1> with detailed notes.
  - `pulp-0.2.0-alpha.1.apk` — 81,743,819 bytes; `apksigner verify`: **Verifies**, V2 scheme, RSA-4096 signer DN `CN=Pumpkin Labs, OU=Pulp, O=Pumpkin Labs, L=, ST=, C=IR`, cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; `aapt2 dump badging`: package `dev.pumpkinlabs.pulp`, versionCode 3, versionName `0.2.0-alpha.1`, targetSdk 37, native-code arm64-v8a/armeabi-v7a/x86/x86_64, only `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, app-private dynamic-receiver (no INTERNET/ACCESS_NETWORK_STATE). SHA-256 `18cea6189f46db3f6b5beea42ecca7e980ce250a5a07fa5858997beb4e800786`.
  - `pulp-0.2.0-alpha.1.aab` — 56,599,832 bytes; `jarsigner -verify`: `jar verified.` (exit 0); SHA-256 `6badb48edb831f721a20f7aa06dab5f5f0bcae4dd9dcaf0473442de78b1704be`. Not directly installable.
  - `pulp-0.2.0-alpha.1-debug.apk` — 91,111,520 bytes; `apksigner verify`: Verifies, V2 scheme; app ID `dev.pumpkinlabs.pulp.debug`; SHA-256 `1f713c5fb996d09ea253ae27a48b2b0821c66b88c335b529e6a914623142a682`.
  - `SHA256SUMS.txt` — 273 bytes; local `sha256sum -c`: all OK.
  - **Still not executed on device:** install/touch/stylus/PDFium visual rendering/OCR/SAF/export/backup flows; no emulator or KVM in environment. Static verification is not a substitute for hardware testing.
- **v0.2.0-alpha.2 reader-controls regression fix (2026-12-19):** PR #2 CI run [`50450130647`](https://github.com/khiyarusa/pulp-pdf/actions/runs/50450130647) (commit `9c16226`, merged as `74166af`) completed with **success** — 136 JVM tests, 4 Robolectric/Compose tests, Android Lint, debug/release builds and artifacts. Release workflow [`50451146893`](https://github.com/khiyarusa/pulp-pdf/actions/runs/50451146893) succeeded with signing secrets detected and published prerelease <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.2>:
  - `pulp-0.2.0-alpha.2.apk` — 81,760,199 bytes; `apksigner verify`: Verifies, V2 scheme, RSA-4096, cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4` OK; package `dev.pumpkinlabs.pulp` versionCode 4/versionName `0.2.0-alpha.2`; four ABIs; only `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, app-private dynamic receiver (no INTERNET/ACCESS_NETWORK_STATE). SHA-256 `3886a819097ca6c5dea71df179f17cdb0b7da46d285eb424a8554553ff58ca32`.
  - `pulp-0.2.0-alpha.2.aab` — 56,611,489 bytes; `jarsigner -verify` exit 0 (`jar verified.`); SHA-256 `68d7830b55456db2a3c42e5101b5ed7e1dd4dbd57f14c0352f180aae2b8bf932`. Not directly installable.
  - `pulp-0.2.0-alpha.2-debug.apk` — 91,127,904 bytes; V2 signed; app ID `dev.pumpkinlabs.pulp.debug`; SHA-256 `b95922744d830bea7853c39848503337b7d4592e8633aad2de3c2692dee39943`.
  - `SHA256SUMS.txt` — 273 bytes; local `sha256sum -c`: all OK.
  - **Still not executed on physical device:** the fix is covered by 4 Robolectric/Compose tests, but the user-reported hardware UI needs a confirmation pass; no device/emulator/KVM available.

## 7. Exit criteria for leaving alpha

- Device/emulator tests covering §4 executed and green on at least API 24 and API 35+.
- Process-kill/draft/queue fault-injection tests pass.
- OCR corpus results recorded per language.
- On-device benchmarks and Baseline Profile decision recorded.
- No open critical/high data-loss, security, or crash defects.
- Screenshots captured from real hardware.
