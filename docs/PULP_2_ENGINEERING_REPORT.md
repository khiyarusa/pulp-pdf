# Pulp 2.0 — Engineering, Bug-Fix & Quality Report

- **Repository:** <https://github.com/khiyarusa/pulp-pdf>
- **Branch:** `feature/pulp-6.0-global` (based on `main` after `v0.5.0-alpha.1`; previous release merged as `78b9f0f`)
- **Version:** `0.6.0-alpha.1` (`versionCode 9`), tag `v0.6.0-alpha.1` (supersedes `0.5.0-alpha.1`; earlier releases `0.4.0-alpha.1`, `0.3.0-alpha.1`, `0.2.0-alpha.3`, `0.2.0-alpha.2`, `0.2.0-alpha.1`, `0.1.0-alpha.*`)
- **Product constraints preserved:** free, open source (Apache-2.0), ad-free, account-free, fully
  offline, no network permissions, no telemetry/cloud; original PDFs are never modified; no
  secrets/keystores/user documents in git.
- **Verification environment:** Linux container, OpenJDK 17, 2 vCPUs, ~2 GB RAM, **no Android
  device, emulator, KVM or display**. Static Android SDK tools + host JVM tests + GitHub Actions
  (lint/build/signing) were used. No physical-device interaction or on-device benchmark was run.

## 0. v0.6.0-alpha.1 update — EPUB/DOCX/HTML import, page comfort filters and study scoping

### 0.1 Additional study formats: EPUB, DOCX, HTML (BUG-41, BUG-44)

- Added `ImportFormat.HTML/EPUB/DOCX`, picker/manifest/share MIME filters and Library badges. `DocumentImportConverter` now delegates block layout to `writeBlocksPdf` and exposes `writeHtmlPdf`, `writeEpubPdf`, `writeDocxPdf`.
- `TextDocumentBlocks.fromHtml` strips head/script/style/svg/comments, tokenizes block elements (h1–h6, p/div/section/list/quote/pre/table cells/br) and decodes named/numeric HTML entities incl. Persian ZWNJ. `fromWordXml` extracts `w:p` paragraphs with style-based heading mapping, `w:numPr` lists, `w:t` runs, tabs/breaks and entities.
- `EpubExtractor` follows `META-INF/container.xml` → OPF package → manifest (`id`/`href`/`media-type`) → spine (`itemref idref`) order with relative path normalization and URL decoding; `DocxExtractor` reads `word/document.xml`. Both use `OfficeArchiveReaders` with caps (4,000 entries, 16 MB/entry, 48 MB total, blocks ≤50,000), skip binary assets, and fail with explicit messages on missing/empty content.
- Tests: `OfficeDocumentsTest` builds synthetic HTML/Word XML/ZIP EPUB/DOCX archives and verifies parsing/order/errors/size caps; `DocumentFormatsTest` updated for new detections/badges. Conversion emits text-focused PDFs (book images/tables-as-graphics not embedded), documented honestly.

### 0.2 Page comfort filters (BUG-42)

- `ReaderPreferences.pageFilter` (NONE/NIGHT/INVERT/GRAYSCALE/SEPIA) + pure `PageColorFilters` defining 4×5 matrices. `ReaderPageView` applies a precomputed `ColorMatrixColorFilter` to the page bitmap paint only; annotation colors stay authentic. `DisplaySheet` exposes chips; `PageColorFiltersTest` verifies matrix dimensions, night soft inversion (~white→#030303, black→~#DCD6CC), invert/grayscale/sepia shapes and unknown filter fallback.

### 0.3 Study document scope and CSV export (BUG-43)

- `StudyFilters` notes/flashcards/highlights/snippets/bookmarks accept optional `documentId`; Study dashboard shows document filter chips when >1 document has study content, scopes tab lists/counts/empty states, review queue, `Practice again` and hides/revalidates deleted filter. `StudyToolsTest` covers per-type scoping.
- `FlashcardCsvExport.build` emits `Front,Back,Tags,Document,Page,DueEpochMs,IntervalDays,Reviews` with RFC-4180 quote/comma/newline escaping; Study top bar menu adds Share flashcards CSV (`text/csv`). Tests cover escaping and empty input.

### 0.4 Verification and limits

- Local: **174 JVM tests + 8 Robolectric/Compose tests, 0 failures**; `:app:compileDebugKotlin` successful. PR CI `50564392204`, main CI `50565177639` and Release `50565202946` all passed; signed assets re-downloaded and verified (APK 81,924,487 B SHA-256 `5bbb45a0139c3a6ce565db6483878b4b0e3c665d1bd1edf864f15bb3b7280854`; AAB 56,770,046 B SHA-256 `4365055afe3cd8edd528ca413fa519155ce8e5ca4267e635ac9197d4a148c421`; debug APK SHA-256 `2026f27c921e94cd4a3a0cc6d5f6e7e9e8176df965fa549b1d88713182ce557d`; `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`).
- **Not hardware-verified:** Android layout/render output of converted EPUB/DOCX/HTML, page color filter visual quality on PDFium bitmaps, Study scope chip UI and CSV share sheet have not been exercised on a device/emulator (none available). Conversion is text-focused; unsupported binary containers still reject clearly.

## 0. v0.5.0-alpha.1 update — alive animated UI, faster opening and deeper study workspace

### 0.1 Aliveness and UI rewrite (BUG-37)

- New `core:ui/components/Motion.kt`: spring press-scale click/combined-click modifiers, one-transition pulse alpha and `PulpSkeleton` placeholders. Floating rounded bottom navigation replaced the full-width Material bar with animated accent pill/color cross-fade/spring icon scale; NavHost uses subtle fade+scale transitions; key cards, tools, recent/list/collection rows and overview pills use pressable cards.
- Library gets a pulsing skeleton grid, animated view-mode icon crossfade, animated Continue-reading progress and an overview strip of All/Reading/Finished/Favorites count pills that double as filters. Reader loading screen shows the real document title (published before PDFium completes) with a pulsing page skeleton; top chrome slides/fades. Study dashboard gets animated stat values, progress bars, circular goal ring, 14-day animated activity chart, animated answer reveal, review progress and a polished Review complete summary.

### 0.2 Faster PDF opening (BUG-36, BUG-40)

- `DocumentRepository.prefetchSession` opens non-encrypted documents on a prefetch IO scope as soon as the user taps a document in Library or a Study deep-link; `openSession` consumes the session once. Map is bounded, expiry checks deferred identity, no in-flight open is cancelled, cancellation awaiting closes the eventual session, and encrypted/deleted documents are skipped.
- `ReaderViewModel.loadDocument` now starts committed-annotation and crash-draft IO concurrently with the native PDFium open, publishes `state.document` early for the loader, and no longer initializes TextToSpeech at open time (lazy first use). Fixed stale `PulpGraph.APP_VERSION` by reading package version dynamically (fallback `0.5.0-alpha.1`).

### 0.3 Deeper study workspace (BUG-38)

- Source deep-links: notes, flashcards, snippets, highlights, important pages and reading-progress cards open `reader/{docId}?page=N`; `ReaderViewModel` accepts `initialPage`, saves progress from it and prefetches on navigation; optional query route defaults to `-1` so existing calls keep working.
- Review loop: Again re-queues the card later in the session (bounded 3 entries/card); finishing or closing shows Review complete with reviewed/again counts, Practice again and Back to cards. Flashcards tab adds All/Due now filter chips and a caught-up state.
- Activity rhythm: pure `StudyCalculator.recentActivity` (days clamped 1–60, oldest→today, active sessions crossing midnight split between start day and today) tested in `StudyToolsTest`, rendered by the animated `ActivityCard`. Goal ring animates `dailyGoalProgress`.

### 0.4 Verification and limits

- Local: **164 JVM tests + 8 Robolectric/Compose tests, 0 failures**; `:app:compileDebugKotlin` successful.
- **CI/release:** PR CI run `50545193372` (PR #6, commit `0777eda`), main CI run `50546245338` (merge commit `78b9f0f`) and Release workflow run `50546250492` all succeeded with signing secrets detected. Release: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.5.0-alpha.1> (tag `v0.5.0-alpha.1` → `78b9f0f`). Downloaded artifacts re-verified: signed APK 81,891,539 bytes, V2 valid, zipalign OK, versionCode 8 / versionName `0.5.0-alpha.1`, four ABIs, only harmless permissions, SHA-256 `04f8a5d34583e80f2ad0195a8aabb2dab046bb35c1862853064aac5ccdc1ae39`, cert `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; AAB 56,750,453 bytes `jar verified.` SHA-256 `1770759adc6e9d384020ce766381ac8ad55f7897964eccefa80eb9144b381e6f`; debug APK 91,373,932 bytes SHA-256 `c00e01ac26f947e8ce815503d31f63296f96a20470babb998b1f878371f45ca5`; `SHA256SUMS.txt` check all OK.
- **Not hardware-verified:** actual open-time gains from prefetch/overlap/lazy TTS, animation smoothness on low-end devices, deep-link navigation UI, review requeue UX and large-library scrolling require physical-device/emulator testing in this environment (none available). No device performance numbers are claimed.

## 0. v0.4.0-alpha.1 update — lag-free writing, 24× super-zoom, sharp tiles and instant input

Reported on hardware: writing lagged noticeably ("I write and it appears seconds later"), large/small zoom felt stiff, max zoom was too low and quality degraded when zooming. Investigation found distinct, concrete root causes in all three areas; this release removes them at the architecture level and adds stress/regression tests around the pure math.

### 0.1 Writing latency (BUG-32)

- **Root cause:** `AnnotationOverlayView` redrew the live stroke through `AnnotationCanvasRenderer` on every touch move. For every frame the renderer ran full iterative `smoothPoints` (allocating copies of all points, two passes below 600 points), rebuilt the entire Path, and for pressure brushes (stylus) issued two `drawLine` calls per segment; pencil allocated two jittered point lists + paths and spray drew 9 circles per point — all O(n) per frame as the stroke grew. Move/resize preview overrides took the same slow path. Touch events were also delivered buffered by the system.
- **Fix:** `drawLiveStroke` maintains an incremental Path (one `lineTo` per new sampled point) drawn with one reused Paint in O(1) per move; full styling is applied on lift. Both reader and overlay call `requestUnbufferedDispatch(event)` on ACTION_DOWN. `AnnotationCanvasRenderer` gained `fastPreview` lightweight paths for transient previews, cached pressure-ribbon paths (one filled path vs. 2·n drawLine calls), cached pencil paths, cached textured closed-shape paths, and a bounded StaticLayout cache for sticky/text/stamp text; sticky-note blur shadows were replaced by cheap offset shadows. Draft snapshots are throttled to ~3 s while a stroke is active and scaled for long strokes.

### 0.2 Maximum zoom, stiffness and quality (BUG-33)

- **Root causes:** (a) `ReaderPageView.MAX_ZOOM` was 8f, and `ReaderLayoutEngine.layout` independently clamped zoom to 12f — raising only one would leave a hidden ceiling. (b) `PageRenderPlanner.tileGrid` stopped shrinking tiles at 32 pt; on dense screens at high zoom the demanded tile pixel width exceeded the ladder maximum, so tiles were upscaled and blurry. (c) Tile cache was ~42% of a 22% memory cache; at high zoom many visible tiles of 512–1024 px easily exceeded it, causing LRU thrash (tiles evicted before all visible tiles could render), especially with overscan. (d) Sparse ladder buckets over-rendered memory (e.g., 619 px displayed → 768 px bucket). (e) Tile mode resolved fallback at preview size only, ignoring sharper cached full-page buckets. (f) Zoom percentage updates lived in the monolithic ReaderUiState, recomposing the whole reader tree and AndroidView update closures during pinch; `invalidateViews(forceReport=true)` on each scale frame also flooded viewport reporting.
- **Fixes:** max zoom 24× (layout clamp 32×), 1.4× buttons, staged double-tap (fit→2.5×→6×→fit), 190 ms decelerated zoom animations respecting system animation scale. Tile-grid floor 4 pt; cache 30% memory class (24–96 MB) with 68% tile share; dense 15-bucket ladder; 16 dp overscan; deterministic center-first tile scheduling; best cached full-page/preview fallback at target size; zoom percentage moved to isolated `StateFlow` collected only by `ReaderZoomPill`; gesture zoom reports throttled and non-forcing. Tests assert 24× anchor/clamp and sharp bucket/coverage/ordering math.

### 0.3 Input latency for search/typing (BUG-34)

- **Root causes:** Reader SearchSheet bound its text field directly to `ReaderUiState.search.query`; each character recomposed the full reader screen/Android views and queued page scanning. Library and Study search fields likewise updated whole-screen state on each keystroke, filtering/sorting/recomposing large lists/grids.
- **Fixes:** SearchSheet owns local query state; ViewModel debounces scanning 260 ms without updating ReaderUiState on every character; IME Search submits the local query; stale results are hidden while the local query differs. New `PulpSearchField` keeps local text, syncs external resets and debounces commits (Library 110 ms, Study 140 ms). New Robolectric/Compose `SearchSheetInputTest` passes static `SearchUiState` and verifies typed text appears/emits immediately.

### 0.4 Verification and limits

- Local: **163 JVM tests + 8 Robolectric/Compose tests, 0 failures**; `:app:compileDebugKotlin` successful.
- **CI/release:** PR CI run `50527527880` (PR #5, commit `3b88d35`), main CI run `50528427015` (merge commit `c4c6c53`) and Release workflow run `50528432128` all succeeded with signing secrets detected (tests, Android Lint, signed builds, signature/alignment verification and publishing). Release: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.4.0-alpha.1> (tag `v0.4.0-alpha.1` → `c4c6c53`). Downloaded artifacts re-verified: signed APK 81,842,387 bytes, V2 valid, zipalign OK, versionCode 7 / versionName `0.4.0-alpha.1`, four ABIs, only harmless permissions, SHA-256 `9a0407b4d99f0f05e002cb84d93656ce12ea4af12bd63897a6e83f3b5b8a1534`, cert `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; AAB 56,702,399 bytes `jar verified.` SHA-256 `88a0e7a281f2317ab38201a29a5b92a4f3b3929370c126b2d026073638a0179b`; debug APK 91,292,016 bytes SHA-256 `d11d344f82ce9387ef6b935b91694c97a9c0ce57b7c4ee2214f3dd06c1364fdf`; `SHA256SUMS.txt` check all OK.
- **Not hardware-verified:** actual stylus latency, 24× native PDFium tile rendering, memory pressure with the larger bitmap budgets, and animation smoothness cannot be measured in this environment (no device/emulator/display). Pure math/coverage/ordering/sharpness-bucket tests and compile are green; hardware confirmation remains required.

## 0. v0.3.0-alpha.1 update — personal workspace, flexibility and heavier UI optimization

The user asked for a modernized feel with maximum user freedom, flexible features, heavy optimization, clean professional implementation and a version-worthy update. This cycle gives users ownership of appearance, tools, library layout and study pacing while keeping the app fully offline, account-free and lightweight.

### 0.1 Personalization studio (BUG-27)

- **Theme engine** (`core:ui/theme/Theme.kt`): six curated accent families (Pumpkin, Ocean, Forest, Berry, Violet, Graphite) define full light/dark primary/secondary/tertiary roles over shared neutral surfaces. `PulpTheme(darkTheme, accentTheme, dynamicColor, amoledDark)` remembers the resulting `ColorScheme`; Android 12+ dynamic wallpaper schemes are wired to the previously unused `dynamicColor` preference (with a disabled switch/explanation on older devices), and `amoledDark` produces pure-black OLED surfaces while keeping accent content colours. Choosing an accent turns off dynamic colour so the selection is immediately visible.
- **Reading backdrops:** ten curated backdrop tones (`ReadingBackdropPresets`: warm paper, sepia, sage, sky, blush, lavender, linen, charcoal, night, near-black) shared by Settings and the reader display sheet, replacing the shorter reader-only list.
- **Settings remake** (`SettingsScreen.kt`): branded Pulp header + card sections for Appearance, Reading defaults, Drawing & tools, Study, Language, Backup and Privacy, with accent swatches, dynamic/AMOLED switches, quick-tool editor, and study-goal chips. All new preferences (`accentTheme`, `amoledDark`, `quickTools`, `libraryViewMode`, `librarySort`, `dailyGoalMinutes`) have defaults so existing stored JSON/backups decode unchanged.

### 0.2 Reader freedom: custom quick tools + share selection (BUG-28)

- **`ToolDockConfig`** (core:common pure): allowed pinnable tools = all tools except Image/Signature/Laser; default set = curated 11 quick tools; max 12. `resolve` filters unknown/non-pinnable names, dedupes, caps, respects an explicitly empty preference list (only All tools shown), and falls back to defaults for corrupted non-empty lists. `toggle` adds/removes while preserving order and limit; `reset` restores defaults.
- `ReaderPreferences.quickTools` persists ordered names (no payload/codec change). `ReaderScreen` resolves via `remember`, passes tools to `DrawingDock`, and `SettingsScreen` renders a FlowRow editor with localized `toolName()` labels, selected count, max-limit disable, empty-state explanation and Reset. Localized `toolName()` in core:ui now drives Readers docks/picker/style sheet/Settings, removing duplicate label maps.
- **Text selection Share:** `TextSelectionBar` gained a Share action launching `ACTION_SEND text/plain` chooser, alongside Copy, Highlight, one-tap highlighter colours, Save snippet, Note, Flashcard, Define and Read aloud; errors are surfaced via snackbar.

### 0.3 Library views, resume hero and cover caching (BUG-29)

- Persisted **grid/list** Library view (`libraryViewMode`) and **sort** (`librarySort`) loaded from/kept in sync with `SettingsRepository`. `LibraryViewModel` only recomputes when sort/view actually changes; `allTags` is cached during recompute instead of recomputed on every Compose read.
- **Continue reading** hero card on the unfiltered Library home picks the most recently opened document with progress in (1%..99.5%) and offers cover, title, page/progress bar and one-tap resume. A grid/list toggle is available in Library and collection top bars; dense `DocumentListRow` shows compact covers, format badges, author/pages, favorite, tags/progress and selection.
- **Cover LRU cache** (`CoverCache`, 8 MB): keys include path, lastModified and compact/full variant; `DocumentCover` returns cached bitmaps immediately and decodes off-main otherwise; compact rows downsample 2×. Grid header uses full-span item.

### 0.4 Study goal and portable summaries (BUG-30)

- `dailyGoalMinutes` (default 20, presets 10–90) + pure `StudyCalculator.dailyGoalProgress`/`remainingGoalMinutes` (invalid goals fall back to 20; remaining rounds up so it never shows 0 before completion). Study overview shows a coloured goal card with `X of Y min today`, progress bar, remaining/reached copy and **Edit goal** dialog; Settings has goal chips.
- `StudyExport.buildMarkdown` (pure, tested) formats notes, flashcards, snippets, highlights and bookmarks with document titles/pages; Study top bar **Share** launches Android's text share sheet. Empty workspaces show a localized toast instead of sharing an empty document.
- Study due-cards are remembered per flashcard list; existing remembered tab filters/stats kept.

### 0.5 Compose/stability optimization and cleanup

- `@Immutable` on `ReaderUiState`, `SearchUiState`, `StudyUiState` (plus existing `LibraryUiState`), remembered selected annotation filtering in ReaderScreen (passed to StyleSheet and SelectionDock), remembered quick-tool resolution, remembered theme schemes, remembered `ContinueReading` selection and due cards/goal progress.
- `LibraryViewModel` caches tags; list/grid view uses compact decode + shared cache; preferences collector avoids unnecessary recomputes. Warnings/unused conditions in new library header code were cleaned up in review.
- Tests: `ToolDockConfigTest` (3) and StudyTools additions (2) bring JVM tests to **161, 0 failures**; Robolectric/Compose stays **7, 0 failures**; `:app:compileDebugKotlin` successful.
- **CI/release verification:** PR CI run `50485404275` (PR #4, commit `9f9cbbc`), main CI run `50486317227` (merge commit `34266ac`) and Release workflow run `50486321943` all succeeded with signing secrets detected, including tests, Android Lint, signed builds and artifact verification. Published release: <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.3.0-alpha.1> (tag `v0.3.0-alpha.1` → `34266ac`). Downloaded artifacts re-verified: signed APK 81,842,387 bytes, V2 valid, `zipalign -c 4` OK, package `dev.pumpkinlabs.pulp` versionCode 6 / versionName `0.3.0-alpha.1`, four ABIs, only `WAKE_LOCK`/`RECEIVE_BOOT_COMPLETED`/app-private dynamic receiver permissions, SHA-256 `fa1a74de1b600deef7a6c4f77ed67a7d6720cba93bfd665b653fcac7df510da8`, signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; AAB 56,693,804 bytes, `jarsigner -verify` exit 0 (`jar verified.`), SHA-256 `141b58e47366b75f6e55c1cb0f349dab85ca70846c24e5c69f454430037b1d19`; debug APK 91,275,628 bytes, V2 signed and zipaligned, SHA-256 `3842172af84ed096aec3b6813f5ae7321e86aa595db6fc3b8b86d8caf798d316`; downloaded `SHA256SUMS.txt` check all OK.
- Honest limits: no device/emulator/display; theme contrast, dynamic colour, AMOLED, Quick tools FlowRow/dock, library cache/views, resume card, goal dialog and share sheet are compiled + pure-logic tested but not hardware-verified. No new network permission or cloud dependency.

## 0. v0.2.0-alpha.3 update — colour studio, multi-format import, library filters and study expansion

The user asked for a broader, more colourful and more useful offline study app that still feels
light and fast on older phones: many pen/highlighter colours with reliable custom colours, more
pens/brushes, better PDF organization/sorting, additional file formats, genuinely useful study
tools, aggressive bug hunting, and professional clean implementation. This cycle implemented the
following without adding any network permission, telemetry, account, or modification of original
files.

### 0.1 Colour system and brushes (BUG-21, BUG-22)

- **Pure colour model** (`core/common/.../annotation/ColorPalette.kt`): 23 curated pen/ink swatches
  and 12 vivid highlighter bases, a 12-swatch default favorites set, and `nextAutoColor` which
  returns the first palette colour not yet used on the current page or selection (matching colours
  by opaque RGB so alpha variants cannot defeat it) and safely cycles when the palette is used up.
  `opaque`, `composeRgb` and channel accessors are pure and unit-tested.
- **Colour bug root cause removed:** UI swatches, custom hex, RGB mixer, selection edits and the
  tool-session reducer all normalize base colours to opaque ARGB. Translucency remains solely
  `AnnotationStyle.alpha`, so swatch previews, live previews and rendered strokes agree. Favorites
  (bounded to 24) and recents (bounded to 16) are deduplicated and persisted.
- **Style sheet rework** (`ReaderSheets.kt`): labelled FlowRow palette for the active tool/selection
  (pen vs highlighter detected from tool/brush), Auto color action, keyboard-accessible favourite
  and recent rows, custom hex input that normalizes alpha and applies only on tap, and a collapsible
  **RGB mixer** with three channel sliders, hex/RGB readout, live stroke preview and explicit Apply.
  All sliders retain the alpha.1 local-draft + commit-on-release model; no per-frame persistence.
- **One-tap text highlight colours:** `TextSelectionBar` shows the 12 highlighter swatches;
  `ReaderViewModel.highlightTextSelection(color?)` normalizes the colour, records it as recent,
  creates the rect highlight and clears the selection. "Save snippet" calls
  `StudyRepository.addSnippet` and reports saved/nothing-to-save.
- **Five added tools:** `CALLIGRAPHY_PEN` (wet ink pen, 0.5–18 pt), `SOFT_BRUSH` (textured tapered
  brush, 2–80 pt), `CHISEL_MARKER` (smooth marker, 4–56 pt), `CHARCOAL` (grainy pencil texture,
  1–24 pt) and `PASTEL_HIGHLIGHTER` (translucent highlighter/freeform highlight, 8–56 pt). They
  append to `Tool` only — `BrushKind`/`AnnotationType` ordinal codecs are unchanged — and map to
  existing renderers/types with defaults, bounds, presets, localized labels, quick-tool entries and
  a new "Art brushes" picker group. Review caught and fixed the overlay gesture/preview branch
  mapping pastel highlighter to `INK`; both branches now call `AnnotationPresets.typeFor`.

### 0.2 Additional file formats (BUG-23)

- **Detection:** `DocumentFormats` (core common, pure) inspects display name, MIME and a short magic
  header for `%PDF`, JPEG/PNG/GIF/BMP/WebP, ZIP; maps to `PDF`, `TEXT`, `MARKDOWN`, `IMAGE`,
  `COMIC_ARCHIVE` or `UNSUPPORTED`. ZIP-based office/e-book containers (DOCX/XLSX/PPTX/EPUB/ODT/
  ODS/ODP/APK/JAR) are explicitly rejected rather than misread as comics. Header sniffing now runs
  for every import so extension-less or mislabeled provider URIs classify by actual bytes; the
  anonymous fallback name no longer pretends to be `document.pdf`.
- **Conversion:** `DocumentImportConverter` (core pdf/Android) creates a private managed PDF copy
  atomically on `Dispatchers.IO`:
  - TXT/Markdown → `TextDocumentBlocks` parses headings, bullets/numbered lists, task checkboxes,
    quotes, fenced code, images, links, emphasis and inline code; `PdfDocument` + `StaticLayout`
    wrap/shape Unicode text with automatic strong RTL/LTR direction (Persian/Arabic included) on
    A4 pages, paginating line-by-line with clipping at page boundaries.
  - Single images → bounds decode with power-of-two downsampling (≤2,200 px), alpha flattening onto
    white, JPEG encoding and `MinimalPdfWriter` page fitting aspect ratio.
  - CBZ/ZIP → deterministic path-sorted image entries, skipping hidden/macOS metadata and
    non-images, with caps of 300 pages, 32 MB per image and 96 MB total uncompressed bytes.
- Converted imports are always managed copies (`actualMode = MANAGED`), keep the original MIME for
  Library/Recent badges (`TXT`/`MD`/`IMG`/`CBZ`), get a deterministic title from filename, covers
  and duplicate checks like PDFs, and are opened with the same PDFium session. Original files are
  never modified and are not needed after import. Conversion IO/argument errors are wrapped as
  `DocumentImportException` and partial temp files are removed by `atomicWriteStream`.
- Picker MIME filters and manifest `ACTION_VIEW`/`ACTION_SEND` filters now cover text, Markdown,
  images and ZIP/CBZ. README/FEATURE_MATRIX document exact limits and unsupported formats.

### 0.3 Library organization, study expansion and bug fixes (BUG-24, BUG-25, BUG-26)

- **Library:** Library and Recent share Favorites/Reading/Unread/Finished chips with Clear filters;
  collection detail gained the sort menu and search/filter bar; opening a collection resets hidden
  filters. Review found a real state-leak bug: opening a collection set `collectionFilter`, which
  remained active after navigating to Library/Recent (where collection chrome/back is absent), so
  the grid could silently show only that collection. `LaunchedEffect(tab)` now closes a leaked
  collection filter; collection open clears query/tag/favorite/status. Converted formats show
  badges; the Add sheet lists all supported formats; the empty state and clear-filter copy explain
  filters.
- **Study:** new Snippets tab (reader Save snippet action, copy/delete, source/page/date), new
  Highlights tab (colour dot, text, source/page, delete), workspace-wide search across
  notes/flashcards/snippets/highlights with result counts, `StudyCalculator` today/total/active-day/
  streak calculation (active session crossing midnight contributes today's elapsed share; streak
  counts yesterday until today is studied), coloured overview stat cards, Today/Streak/Snippets
  cards, scrollable overview action row (prevents narrow-phone clipping) and enriched History
  stats. All new UI keys and colour names are in the Persian dictionary (a script verified every
  literal `str()` key in touched reader/library/study files exists in the map).
- **Other fixes:** `StyleSheet` live RGB preview now previews the mixed colour while still only
  committing on Apply; `DocumentImportConverter` image/archive limits reduced for low-end memory;
  `applyStyleToSelection` and the pure session reducer normalize opaque colours; new tests prove
  typing/hex input does not commit until Apply.

### 0.4 Verification and honest limitations (alpha.3)

- **JVM tests:** `:core:common:test` — **156 tests, 0 failures** (+20 new: `ColorPaletteTest`,
  `DocumentFormatsTest`, `StudyToolsTest`), including detection of PDF/TXT/Markdown/image/CBZ,
  rejection of DOCX/EPUB binary containers, Markdown/task/RTL parsing, palette opacity and
  auto-colour selection, streak/today/midnight stats and all study filters.
- **Robolectric/Compose tests:** `:feature:reader:testDebugUnitTest` — **7 tests, 0 failures**
  (`ReaderTouchOwnershipTest` 4 + new `StyleSheetColorTest` 3: palette swatch applies opaque
  `Crimson`, Auto color callback, custom hex `#7F123456` applies normalized `#123456` only on Apply,
  palette-only distinct names).
- **Compile/lint:** `:app:compileDebugKotlin` and `:app:lintDebug` both successful locally.
- **CI/release verification:** PR CI run `50466593003` (PR #3, commit `91402ff`), main CI run
  `50468043601` (merge commit `a6bcd75`) and Release workflow run `50468085574` all succeeded with
  signing secrets detected. Published release:
  <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.3> (tag `v0.2.0-alpha.3` →
  `a6bcd75`). Downloaded artifacts re-verified: signed APK 81,793,239 bytes, APK Signature Scheme
  v2 valid, `zipalign -c 4` OK, package `dev.pumpkinlabs.pulp` versionCode 5 / versionName
  `0.2.0-alpha.3`, four ABIs, only `WAKE_LOCK`/`RECEIVE_BOOT_COMPLETED`/app-private dynamic receiver
  permissions, SHA-256 `0524f3a9f0a1e90326c8b82fb86adf8e58d57f45e9e8fdf564c507ae9b13fff3`, signer
  cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; AAB 56,646,223
  bytes, `jarsigner -verify` exit 0 (`jar verified.`), SHA-256
  `5aae90a3ff94f03bfd83eb3bf460b8bc28303a6af562acdefaf300736f868c3f`; debug APK 91,210,092 bytes,
  V2 signed and zipaligned, SHA-256
  `f60fb7796d0f5226fe12fc4985434bc0d162830e9320e473fab8b97446d688da`; downloaded
  `SHA256SUMS.txt` check all OK.
- **Not verified on hardware:** no Android device/emulator/KVM/display was available. Therefore
  Android `PdfDocument`/`StaticLayout` text/Markdown conversion and RTL shaping, `BitmapFactory`
  image/CBZ conversion, new brush rendering (including chisel/charcoal/pastel appearance), RGB
  slider touch interaction, study dashboard layout/search typing, library chip interactions and
  all physical-device flows remain **implemented, partially verified** (compiled + pure logic
  tested) and are not claimed as hardware-verified. Format conversion is intentionally limited to
  the documented simple text/Markdown layout and image-only PDF pages (run OCR for searchable
  images); EPUB/DOCX are unsupported by design in this release.

## 0. v0.2.0-alpha.2 update — critical reader-control regression fix and low-end hardening

### 0.1 Root cause of the user-reported dead buttons (BUG-18, P0)

On a physical device the user reported that pinch/double-tap zoom worked while almost all other
buttons and controls were unresponsive. Investigation of the Compose/Android interop touch path
found the cause in v0.2.0-alpha.1's `Modifier.consumeCanvasTouches()` used on every Compose surface
layered over the full-screen `ReaderPageView`/`AnnotationOverlayView` (top bar, banners, reader
dock, drawing dock, selection dock, presentation bar, text-selection bar, zoom pill). The modifier
ran a parent `pointerInput` loop that consumed every unconsumed change. Because Compose dispatches
Main-pass events from child to parent, the parent consumed changes after a child gesture began;
Compose's tap/clickable detectors then observe a consumed change in the Final pass and cancel the
gesture. Result: every Material `Button`, `IconButton`, `clickable` row/chip, switch, slider and
tool chip under those surfaces cancelled its own tap, while `ReaderPageView`'s direct
`ScaleGestureDetector`/`GestureDetector` zoom/pan continued to work.

Fix: `Modifier.blockCanvasTouchThrough()` is a hit-testable `pointerInput` node that waits for
pointer events **without consuming them**. Claiming the Compose hit-test hit prevents touches on
chrome from passing through to the Android canvas views underneath, while children receive and
consume their own gestures normally.

Regression coverage added in `feature/reader/src/test/kotlin/.../ReaderTouchOwnershipTest.kt`
(Robolectric + Compose, executed in CI and Release workflows):

1. `oldConsumingParentBreaksButtonAndClickableChildren` — reproduces the alpha.1 bug: Button clicks
   and clickable-row clicks are both 0 with the old consuming parent.
2. `buttonInsideBlockingSurfaceReceivesClick` — new blocker: Button fires (1 click) and the
   underlying AndroidView receives 0 touch events.
3. `blankChromeAreaBlocksTouchesFromUnderlyingCanvasView` — tapping a blank part of chrome does not
   reach the canvas view below.
4. `topNonConsumingAndroidViewFallsThroughToReaderViewBelow` — a top non-consuming AndroidView
   dispatches touch down to the AndroidView beneath (reader reading-mode architecture).

### 0.2 Additional controls/state fixes found in the app-wide audit (BUG-19)

- Language → System now resets `Locale.setDefault` to the base configuration locale, so returning
  from Persian/English no longer leaves the old locale active until process kill (`PulpApp.kt`).
- SignaturePad requires a real ≥2-point stroke before enabling “Use signature”; `onDragCancel`
  updates stroke state so the confirm button cannot look enabled and then do nothing.
- Stamp tool now uses font size as its primary size control (with stamp font presets) and
  `confirmStampDialog` honors the configured font size instead of forcing 14 pt; selection style
  policy allows font edits on stamps while preserving their border width.
- Reader top bar title + page label is one 48 dp Go-to-page target; `GoToPageSheet` hides the
  Slider when a document has one page (no degenerate 1..1 range).
- Project package export has an “Include managed PDF copies” toggle wired through
  `ExportSheet → ReaderViewModel.exportProjectPackage → BackupManager`.
- TTS queues an early Read-aloud tap until asynchronous engine initialization completes and
  surfaces engine init/speak failures.
- Library: selection resets on tab switches, works in Recent rows, long-press in selection mode
  toggles; document dialogs close via effects instead of state mutation during composition;
  compact covers decode at half resolution; collection color row scrolls on narrow screens.
- OCR disables language/page range and both export actions while recognition is running.
- Backup retention slider commits the full 1–20 range allowed by the model.
- Metadata screen loads/preserves PDF keywords when exporting metadata.
- Forms disables read-only choice chips; Images-to-PDF deduplicates before the 2000 limit and
  disables Remove while busy; image/signature insertion clears transient polygon/text-selection
  state; overlay sorts annotations once and cancels stale gestures on text-select toggle.

### 0.3 Low-end performance (BUG-20)

- `ReaderLayoutEngine.layout`: no intermediate rotated/`Pair` lists; one-pass max dimensions;
  `ReaderLayout.groupCount` stored once; arithmetic `slotsForGroup()` replaces layout-wide
  `slots.groupBy` maps; visible-page/page-at/current-page/snap/paged scroll lookups no longer scan
  all pages per call. Host benchmarks: two-page RTL 1,000 pages × 20 layout 27.5→12.2 ms; anchor
  zoom 60× on 1,000 pages 44.9→18.5 ms (same shared container; host noise caveat).
- Reader UI recomposition: sub-page scroll fractions update throttled private latest values and no
  longer touch `ReaderUiState`; pinch zoom percent is coalesced at 80 ms; links load on page
  transitions; progress flushes on stop/clear.
- Annotation redraw: committed strokes cache smoothed points and `Path` in a bounded LRU keyed by
  immutable points-list identity; draw-order check skips per-frame sorting (overlay pre-sorts);
  live input sampling is scaled to sub-pixel screen spacing by zoom and long-stroke preview
  snapshots are throttled.
- Startup/memory: `PdfiumCore` lazy-loads native library on the first IO-thread `open()`; heavy
  `PulpGraph` components lazy; Room flow mappings use `Dispatchers.Default`; compact covers sample
  2×; per-export annotation renderers remove a cross-export bitmap-cache race.

### 0.4 Tests / verification for alpha.2

- `:core:common:test`: **136 tests, 0 failures, 0 errors, 0 skipped** (added two `ReaderLayoutTest`
  cases for `slotsForGroup` equivalence and paged visible-page brute-force equivalence; updated
  `ToolStylePolicyTest` for stamp font control).
- `:feature:reader:testDebugUnitTest`: **4 tests, 0 failures** (Robolectric + Compose).
- `:app:compileDebugKotlin`: successful for all modules after changes; CI runs Lint and builds.
- Host benchmarks: 13 scenarios, all within regression budgets; values in `BENCHMARKS.md`.
- No Android device/emulator/KVM available: the alpha.1 bug was user-reported on hardware and is
  reproduced in Robolectric, but physical-device confirmation of the fix is still required.
- **Verified release `v0.2.0-alpha.2`:** PR #2 CI run [50450130647](https://github.com/khiyarusa/pulp-pdf/actions/runs/50450130647) (commit `9c16226`, merged as `74166af`) and Release workflow run [50451146893](https://github.com/khiyarusa/pulp-pdf/actions/runs/50451146893) succeeded with signing secrets detected. Published assets re-verified locally: `pulp-0.2.0-alpha.2.apk` 81,760,199 bytes, V2 signed/zipaligned, package `dev.pumpkinlabs.pulp` versionCode 4/versionName `0.2.0-alpha.2`, four ABIs, only harmless permissions, SHA-256 `3886a819097ca6c5dea71df179f17cdb0b7da46d285eb424a8554553ff58ca32`; `pulp-0.2.0-alpha.2.aab` 56,611,489 bytes, `jar verified.`, SHA-256 `68d7830b55456db2a3c42e5101b5ed7e1dd4dbd57f14c0352f180aae2b8bf932`; `pulp-0.2.0-alpha.2-debug.apk` 91,127,904 bytes, V2 signed, SHA-256 `b95922744d830bea7853c39848503337b7d4592e8633aad2de3c2692dee39943`; `SHA256SUMS.txt` local check all OK.

## 1. Audit method

Four parallel read-only engineering audits inspected every significant source file:

1. Rendering pipeline (`PdfiumEngine`, `PageRenderManager`, `ReaderPageView`, layout/geometry).
2. Annotation/input subsystem (`AnnotationOverlayView`, tool/style sheets, ViewModel state).
3. Persistence/backup (`ReaderViewModel` queue/draft/lifecycle, `AnnotationStore`, `DraftStore`,
   `BackupManager`, `DocumentRepository`).
4. App-wide UI/UX, localization/RTL, accessibility and responsive layout.

Findings were reproduced from code paths and mapped to `docs/QUALITY_BACKLOG.md`. Pure Kotlin
logic was moved into testable components where practical and covered by new JVM tests.

## 2. Critical bugs fixed (P0/P1)

### 2.1 Brush/tool configuration (`BUG-01` in backlog)

Root causes found: the only brush-size control lived in a modal sheet; locked selections made the
slider snap back; every drag frame mutated the annotation document, filled the 120-entry undo
history, and enqueued a payload write; dragging caused state churn; the selected tool was forgotten
after leaving drawing mode (`setReadingMode` cleared `activeTool`, `enterDrawingMode` reset to
ballpoint); and the laser-pointer tool permanently stuck the canvas because its gesture never ended
and `cancelGesture()` ignored laser gestures.

Fixes:

- New contextual **drawing dock**: visible active-tool chip, colour swatch, clearly visible
  **size pill with live stroke preview**, Undo/Redo, Done, and a quick-tool row.
- New grouped **tool picker sheet** with labelled categories (Pens, Highlighters, Erasers, Shapes,
  Insert, Present) and minimum touch targets.
- Unified **tool settings sheet**: live rendered stroke preview, per-tool bounded size range,
  quick size presets, favourites/recent colours, hex input (LTR isolated), opacity, smoothing,
  pressure toggle, font size for text tools, locked-selection handling, explicit **Done** button,
  and swipe/back/scrim dismiss.
- Slider edits keep a local draft and commit once on release (`onValueChangeFinished`) instead of
  every frame; colour/preset taps commit immediately.
- Added `ToolStylePolicy` + pure `ToolSessionState` reducer: independent style per tool, bounded
  ranges, remembered/persisted `lastDrawingTool`, restoration after mode switches/reopen,
  polygon cancellation on tool/mode change, selection-aware supported controls.
- Laser gesture now terminates on UP/CANCEL and mode/tool/window changes; preview state clears on
  detach.
- `ToolStylePolicyTest` covers ranges, independent styles, switching, re-entry, selection rules.

### 2.2 Drawing after zoom + coordinate mapping (`BUG-02`)

Root causes found: the annotation overlay was never invalidated by reader scroll/zoom/fling;
fling animations continued under an active stroke; two-finger navigation was swallowed in annotate
modes so zoomed content hidden by docks was unreachable; paged modes snapped horizontally back to
the group edge on finger lift after anchored zoom/pan; pointer lifecycle/final coords/palm handling
were incomplete; PDFium text/link APIs return y-up PDF user space while Pulp stores top-left display
points.

Fixes:

- `ReaderPageView` now exposes synchronous geometry callbacks; every scroll/zoom/rotate/layout
  change invalidates the overlay immediately.
- `ViewportMath` centralizes anchored zoom (`zoomAnchored`), slot lookup and paged snap targets.
  Zoomed paged positions are preserved; snap is skipped after scale/double-tap and while zoomed.
- Overlay owns annotate-mode touch stream and implements explicit one-finger draw/select vs
  two-finger pan/pinch navigation delegation; rejected palms/fingers are consumed until lift;
  stylus timestamps refresh on moves; pointer-up/final-coordinate paths complete every gesture.
- Stored coordinates remain PDF points independent of zoom/scroll/density/rotation;
  `PageCoordinateMapper` round-trips verified at 0.25×–8× zoom, all rotations/modes/RTL.
- `PdfPageDisplayTransform` converts PDF user-space text/link rectangles and char-hit points to
  base display points (crop box + intrinsic rotation), fixing mirrored/offset highlights,
  selection and links.
- Tests: `ViewportMathTest`, `PageCoordinateMapper` cases in `ReaderLayoutTest`, `PdfPageDisplayTransformTest`.

### 2.3 Blank/white pages after zoom and rendering architecture (`BUG-03`)

Root causes found: the view drew only an exact quantized cache key and otherwise showed white;
there was no fallback to previous full/preview bitmaps; failures retried every frame; tile keys
omitted clip right/bottom/generation/rotation and collided across zoom levels; cache budgets were
oversubscribed (up to 1.6×); `onTrimMemory` ordering evicted everything at any level ≥ UI_HIDDEN;
rotation loading opened every page eagerly, swallowed cancellation and could overwrite newer
session state; `PdfiumSession.close()` raced native render calls; cancelled bitmaps leaked; `release()`
was irreversible for reattached views.

Fixes:

- New pure `PageRenderPolicy.kt`: `PageRenderPlanner` (preview/full/tile-grid/bucket planning),
  `RenderKeys` (generation + page + dimensions + all four clip points + rotation), `LodDirectory`
  (best-available resolution selection with bounded buckets and preview replacement).
- New `PageRenderManager`: generation-scoped jobs, identity-checked job removal, active-key
  tracking, stale/ inactive result recycling, exponential failure backoff (no retry storm),
  lazy per-visible-page rotation metadata, lazy tile requests, bounded total cache split 58/42,
  adaptive tile pixel ladder based on memory class/tile cache, fixed `onTrimMemory` thresholds,
  repeatable `load()`/`release()` lifecycle.
- `ReaderPageView` always draws the best cached preview/full bitmap while a sharper target renders;
  tiles are drawn over the stable fallback and only requested for rotation-known-zero pages;
  page-point tiles with pixel-bucket ladder avoid key churn during zoom.
- `PdfiumEngine` serializes all native access (including `close()`) with a native monitor, closes
  PFD with session, fixes 2 GB bytes-size overflow, validates/clamps tile clips, checks cancellation
  before/after native calls and recycles discarded bitmaps, closes documents on all open failures.
- Tests: `PageRenderPolicyTest` (planner limits, bucket stickiness, cache-key completeness, LOD
  fallback, bucket/preview bounds), `LargeDocumentLayoutTest` (visible page lookup on 1,000 pages,
  RTL paged indexing, tile coverage across zoom/rotation). Static/compile verified; device PDFium
  visual test remains required for rotated intrinsic pages.

### 2.4 Input/gesture correctness, shapes, polygons, eraser, selection

- Fixed shape/text-box preview `pp.first`/`pp.second` typo (taps no longer create bogus vertical
  shapes); final coordinates fed to every continuous gesture.
- Fixed polygon tool state: cancelled on tool/mode change; live layout slot lookup; tap must be
  inside the original page; double-tap finishes with the vertex already placed instead of deleting
  it; closing on first point supported.
- Pixel eraser compares full geometry (fixes endpoint/single-fragment erasures), matches full cursor
  radius, interpolates fast erases, clamps to page bounds; eraser size now comes from tool style;
  cursor radius matches actual radius.
- Selection: only interactive handles are drawn; rotation uses original pivot + total delta (no
  drift, highlights store rotation and hit-test with it); group moves share one page clamp; edge
  translation no longer jumps or crashes; closed shapes hit-test interior/closing edge; locked
  sticky notes can't be edited; stamp creation no longer crashes on tiny pages.
- Text selection: pointer id tracking, final endpoint, palm rejection, and correct coordinate
  conversion; text boxes/sticky notes/stamps render with `StaticLayout` for proper Persian/Arabic
  bidi shaping and wrapping.
- Tests: `AnnotationRegressionTest`, `AnnotationGeometryTest`.

### 2.5 Persistence, autosave and recovery

- `DraftStore`: serialized mutex, unique temp file per write (`createTempFile`), fsync + atomic
  replace without delete-first window, file-size cap before allocation, corrupt draft quarantine,
  distinguishable IO vs format errors.
- `AnnotationDraftCodec.encode` enforces every decode limit (id length, annotation count, per-
  annotation/total size) so encoder output can't be rejected by decoder.
- `AnnotationRecovery.merge` replaces destructive draft overwrite: DB rows are authoritative unless
  draft has a strictly newer edit; draft-only annotations are added; DB rows are never deleted by
  recovery. Recovery persistence uses `AnnotationStore.mergeRecovery` (upserts only, no removals).
  Idempotent across repeated crash recovery; corrupt rows preserved until explicit drop.
- Persistence queue rewritten: in-flight accounting, ordered in-place retry, snapshot resync that
  clears stale queued mutations and captures the latest snapshot under lock, unique idle predicate
  for completion/flush, timeout never reports saved while work remains.
- Draft writes/deletes serialized via `draftMutex`; mutation sequence prevents a concurrent edit
  during draft deletion from being marked clean; clean flush deletes draft only when genuinely idle
  and no live preview.
- `onCleared()` no longer blocks the main thread: preferences, draft, queue drain, progress, study
  checkpoint and native session close run on a process-wide IO scope with timeout/draft safety net.
- `flushPending` flushes pending styles too; debounced style persistence survives leaving reader;
  style slider commits once per drag; DataStore no longer written per slider frame.
- Draft cleanup added to document purge and backup restore; `onCleared`/load resets preview,
  polygon and active-tool bookkeeping.
- Tests: `AnnotationRecoveryTest` (newer DB wins, draft-only recovered, preview filtered, foreign
  doc ignored, idempotence, draft id limit), `AnnotationDocumentTest`, `BackupFormatTest`,
  `DecoderRobustnessTest`.

### 2.6 Backup/restore safety

- `verifyZip` rejects ZIP entries not listed in the manifest and enforces entry-count/size caps;
  restore parses only manifest-listed JSON/payload entries.
- Restore fully parses/validates and stages document PDFs/covers in a temp directory **before** any
  destructive change; creates a pre-restore internal safety snapshot including managed PDFs;
  clears only selected categories that actually have backup data; restores staged files/rows;
  removes unreferenced managed files/covers after successful document replace.
- Backup/restore/manual/internal snapshot operations serialized per manager with a mutex;
  scheduled external copy failure recorded in history; pruning removes matching history rows;
  retention range unified to 1–20; settings restore re-applies WorkManager schedule.
- Annotation payloads for backups are copied under the `AnnotationStore` write lock so concurrent
  edits can't invalidate the manifest/file set.

## 3. UI/UX, localization, RTL and accessibility improvements

- Reader chrome: compact top bar with page pill, contextual controls only where relevant, removed
  duplicate Display/Goto menu entries, bottom docks respect navigation-bar insets, touch targets
  raised to 48 dp where practical, reduced-motion awareness for scroll/fade behavior.
- Drawing/selection docks and sheets redesigned (see §2.1); selection dock keeps primary actions
  visible and groups z-order/group/rotate into an overflow menu; live preview in settings; explicit
  Done buttons.
- Compose chrome surfaces claim the hit-test path with a non-consuming `blockCanvasTouchThrough`
  blocker so the canvas never receives accidental gestures from docks/bars while child controls
  still receive taps (see §0; the earlier consuming version caused the alpha.1 dead-controls
  regression); reader navigation input is disabled outside reading mode; tool sheets cancel active
  overlay gestures on open.
- Library: shared `LibraryViewModel` across tabs (imports/navigation survive tab switches), event
  Channel so events aren't dropped, loading state shown instead of empty-state flash, Empty Trash
  requires confirmation, notification messages routed through `str()`.
- Localization: 75+ missing Persian dictionary keys added, including tool categories/names/tool
  descriptions/messages; dates use app locale via `Locale.setDefault` on locale wrap; page-studio
  From/To page labels fixed; OCR default range now whole document; OCR numeric fields keep
  editable text buffer; Backup folder displayed readably, retention slider commits on release,
  busy overlay consumes touches; settings version reads `APP_VERSION`; common dialogs scroll on
  small screens/keyboards; RTL chevrons/undo/redo replaced with auto-mirrored icons in key places;
  `ColorDot`/`PulpChip` expose selected semantics and larger touch targets; bottom sheets respect
  IME insets.
- `StaticLayout` text rendering makes Persian/Arabic note/text-box/stamp annotations shaped and
  readable in reader and exports.

## 4. Test & verification results

- **Historical alpha.1 results below; alpha.2 results are in §0.4.**
- **JVM unit tests (`:core:common:test`):** 134 tests at alpha.1 (136 at alpha.2), 0 failures, 0 errors, 0 skipped (up from 99).
  New test classes: `PageRenderPolicyTest`, `ViewportMathTest`, `ToolStylePolicyTest`,
  `AnnotationRegressionTest`, `AnnotationRecoveryTest`, `PdfPageDisplayTransformTest`,
  `LargeDocumentLayoutTest`; expanded host benchmarks.
- **Full Android compile (`:app:compileDebugKotlin`):** successful for all modules after changes.
- **Host microbenchmarks:** see `BENCHMARKS.md` (13 scenarios, all within budgets; e.g. LOD plan/
  resolve 10,000 frames ≈ 19.8 ms; visible-page lookup 2,000× on 1,000 pages ≈ 4.1 ms; anchor zoom
  60× on 1,000 pages ≈ 44.9 ms on host JVM). Not Android device benchmarks.
- **GitHub Actions CI:** PR run [50411090141](https://github.com/khiyarusa/pulp-pdf/actions/runs/50411090141) (commit `fde180e`) and main run [50412196342](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412196342) (release commit `3edd410`) both completed with **success** — JVM tests, Android Lint, `assembleDebug`, `assembleRelease`, `bundleRelease`, checksums and artifact uploads passed. Docs-only PR run [50412190426](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412190426) also passed.
- **Release workflow / published assets:** run [50412227816](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412227816) (tag `v0.2.0-alpha.1`) completed with **success**; signing secrets detected; signed release APK + debug APK + AAB built, verified and published. Downloaded assets were re-verified locally:
  - `pulp-0.2.0-alpha.1.apk` — 81,743,819 bytes; `apksigner verify`: **Verifies**, V2 scheme, RSA-4096 signer DN `CN=Pumpkin Labs, OU=Pulp, O=Pumpkin Labs, L=, ST=, C=IR`, cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`; `zipalign -c 4`: successful; package `dev.pumpkinlabs.pulp` versionCode 3 versionName `0.2.0-alpha.1`; ABIs `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`; permissions only `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, app-private dynamic-receiver; SHA-256 `18cea6189f46db3f6b5beea42ecca7e980ce250a5a07fa5858997beb4e800786`.
  - `pulp-0.2.0-alpha.1.aab` — 56,599,832 bytes; `jarsigner -verify`: `jar verified.` (exit 0); SHA-256 `6badb48edb831f721a20f7aa06dab5f5f0bcae4dd9dcaf0473442de78b1704be`. Not directly installable on a phone.
  - `pulp-0.2.0-alpha.1-debug.apk` — 91,111,520 bytes; `apksigner verify`: **Verifies**, V2 scheme; app ID `dev.pumpkinlabs.pulp.debug`; SHA-256 `1f713c5fb996d09ea253ae27a48b2b0821c66b88c335b529e6a914623142a682`.
  - `SHA256SUMS.txt` — 273 bytes; local `sha256sum -c SHA256SUMS.txt`: all **OK**.

## 5. Known limitations and remaining uncertainty

1. **No physical Android device or emulator was available.** PDFium native rendering, touch/stylus
   hardware, Compose interop touch behavior, SAF, TTS, OCR model loading, and exported PDFs were
   not executed on Android. Static APK/AAB verification does not replace device testing.
2. **No real UI screenshots** could be captured without a display/device/emulator; per project
   policy no mockups are presented as screenshots.
3. **Intrinsic `/Rotate` pages** use the budgeted full-page fallback rather than high-resolution
   tiles; correctness is designed via PDFium display-size APIs and coordinate transforms, but a
   device visual check is required.
4. **Pinch zoom on very large documents** still recomputes full layout per scale event
   (`ViewportMath.zoomAnchored`); intermediate allocations and O(pages) group scans were removed
   (anchor zoom 60× on 1,000 pages ≈18.5 ms host), but 10k+ pages may still jank on low-end phones.
5. **Crash-draft deletion corner case:** union recovery favors never losing committed data; a
   deletion after the last draft checkpoint and before the next one could be resurrected on crash
   recovery (documented in backlog).
6. **Localization:** literal UI strings are translated, but some ViewModel/error/dynamic strings
   remain English; full typed-resource migration is future work.
7. **Page Studio/Redaction previews** remain diagrammatic placeholders; OCR result list is still
   non-lazy for very large page sets; Forms required-field validation UI is incomplete.
8. **Robolectric/Compose UI coverage** now includes 4 reader touch-ownership tests in CI; full
   screen/gesture instrumentation and screenshot regression still require a device/emulator.

## 6. Deliverables & links

- **Repository:** <https://github.com/khiyarusa/pulp-pdf>
- **Backlog:** [docs/QUALITY_BACKLOG.md](QUALITY_BACKLOG.md)
- **Latest release page:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.2> (prerelease, detailed notes applied)
- **Install link (signed release APK):** <https://github.com/khiyarusa/pulp-pdf/releases/download/v0.2.0-alpha.2/pulp-0.2.0-alpha.2.apk>
- **AAB link:** <https://github.com/khiyarusa/pulp-pdf/releases/download/v0.2.0-alpha.2/pulp-0.2.0-alpha.2.aab> (stores/bundletool only; not directly installable)
- **Debug APK link:** <https://github.com/khiyarusa/pulp-pdf/releases/download/v0.2.0-alpha.2/pulp-0.2.0-alpha.2-debug.apk>
- **APK SHA-256 / certificate fingerprint:** APK `3886a819097ca6c5dea71df179f17cdb0b7da46d285eb424a8554553ff58ca32`; cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade` (same stable key as previous releases)
- **Tag / merge commit:** `v0.2.0-alpha.2` → `74166af9244186932d163a877bf1429e27c26a9c` (PR #2; code commit `9c16226`)
- **CI run:** <https://github.com/khiyarusa/pulp-pdf/actions/runs/50450130647>
- **Release workflow run:** <https://github.com/khiyarusa/pulp-pdf/actions/runs/50451146893>
- **Previous release:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.1> (superseded: dead reader-controls regression)
