# Changelog

All notable changes to Pulp are documented here. Format follows Keep a Changelog; versions use Semantic Versioning.

## [0.6.0-alpha.1] — 2026-12-20 (EPUB/DOCX/HTML import, study document scope, page comfort filters & CSV export)

### Added — richer format support: EPUB, DOCX and HTML

- **EPUB import** (`EpubExtractor`, pure JVM + unit-tested): follows
  `META-INF/container.xml` → OPF package → manifest → spine order, extracts
  `dc:title`/`dc:creator` as document heading, parses each XHTML chapter into headings, paragraphs,
  lists, quotes and code blocks, and converts the result into a private managed PDF copy with full
  Persian/Arabic RTL shaping. ZIP memory/entry/size caps protect low-end devices; unreadable/empty
  EPUBs fail with clear messages.
- **DOCX import** (`DocxExtractor` + `TextDocumentBlocks.fromWordXml`): reads `word/document.xml`
  offline, extracts paragraph runs, headings (`Title`/`Heading1`/`Heading2+`/`Subtitle`), numbered
  bullet paragraphs, line breaks, tabs and XML entities, then lays them out as a managed PDF.
- **HTML/XHTML import** (`TextDocumentBlocks.fromHtml`): strips head/style/script/svg content,
  parses headings, paragraphs, lists, blockquotes, preformatted blocks, `<br>`/`<td>` boundaries and
  common named/numeric HTML entities (including Persian ZWNJ code points), then converts to PDF.
- Format detection, picker MIME filters, share/open intent filters, Library badges (`EPUB`, `DOCX`,
  `HTML`), title handling and Add-document copy updated. Text-only conversion intentionally does not
  embed book images; unsupported archives remain XML/ODT/APK/XLSX/PPTX as before.

### Added — page comfort filters

- New persisted `ReaderPreferences.pageFilter`: **Normal / Night soft / Invert / Grayscale / Sepia
  pages**, exposed in the reader Display sheet. `PageColorFilters` (pure, tested) provides 4×5 color
  matrices applied only to rendered PDF page bitmaps (annotations keep true colors), giving comfortable
  night/low-light and paper-like reading without re-rendering the PDF.
- Supports both full inversion and a softer dark `NIGHT` filter that maps white paper to ~#030303 and
  black ink to ~#DCD6CC, plus grayscale and warm sepia.

### Added — deeper study controls & portability

- **Per-document study scope**: Study dashboard Notes/Flashcards/Snippets/Highlights can now be
  filtered to a single document via a chip row (appears when more than one document has study items).
  Counts, empty states, review queue and Review-complete “Practice again” all respect the scope.
  Pure `StudyFilters` functions accept an optional `documentId` (backward-compatible default).
- **Flashcard CSV export**: new Study top-bar menu action **Share flashcards CSV** exports
  RFC-4180-escaped `Front,Back,Tags,Document,Page,DueEpochMs,IntervalDays,Reviews` rows via Android's
  share sheet (`FlashcardCsvExport` pure helper, tested with quotes/commas/newlines/empty cards).

### Verification

- `:core:common:test` expanded with `OfficeDocumentsTest`, `StudyToolsTest` scope/CSV cases and
  `PageColorFiltersTest` — **174 JVM tests, 0 failures**; existing **8 Robolectric/Compose tests**
  remain green. `:app:compileDebugKotlin` successful (also a final combined build after the
  skipped-entry zip-bomb guard and placeholder-filter polish: `BUILD SUCCESSFUL`).
- PR CI `50564392204` passed (tests + Android Lint + builds, 8m14s); main CI `50565177639` passed;
  Release workflow `50565202946` passed and published signed assets at
  <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.6.0-alpha.1> (tag at merge commit `880caf0`).
- Downloaded release assets verified in `/tmp/opencode/release-0.6.0-a1/`:
  - `pulp-0.6.0-alpha.1.apk` — 81,924,487 bytes, V2 signed, zipaligned, versionCode 9 /
    versionName `0.6.0-alpha.1`, universal ABIs, only `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and the
    app-private dynamic-receiver permission (no `INTERNET`); SHA-256
    `5bbb45a0139c3a6ce565db6483878b4b0e3c665d1bd1edf864f15bb3b7280854`.
  - `pulp-0.6.0-alpha.1.aab` — 56,770,046 bytes, `jarsigner -verify` exit 0 (`jar verified.`);
    SHA-256 `4365055afe3cd8edd528ca413fa519155ce8e5ca4267e635ac9197d4a148c421`.
  - `pulp-0.6.0-alpha.1-debug.apk` — 91,406,880 bytes, V2 signed/zipaligned; SHA-256
    `2026f27c921e94cd4a3a0cc6d5f6e7e9e8176df965fa549b1d88713182ce557d`.
  - `SHA256SUMS.txt` local `sha256sum -c` all three OK; signer cert SHA-256 unchanged
    `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`.
- All existing offline/privacy guarantees preserved: no new permissions, telemetry, accounts or cloud.

## [0.5.0-alpha.1] — 2026-12-19 (Alive UI, faster document opening & deeper study workspace)

### Modern, alive interface

- **Floating bottom navigation**: replaced the full-width Material bar with a compact rounded floating
  surface, animated accent pill, color cross-fade and spring icon scale, keeping 48dp+ targets.
- **Motion system** (`core/ui/components/Motion.kt`): spring press-scale feedback for cards/chips/rows
  (`pulpClickable`/`pulpCombinedClickable`), shared pulse alpha and `PulpSkeleton` placeholders for
  loading states, subtle scale/fade navigation transitions between destinations.
- **Library redesign**: pulsing skeleton grid while Room emits, animated **overview stat pills**
  (All / Reading / Finished / Favorites) that double as filters, animated Continue-reading progress,
  animated grid/list icon crossfade, pressable cards/rows/collections.
- **Reader loading & chrome**: branded loading screen now shows the real document title published
  immediately and a pulsing page skeleton instead of a bare spinner; top chrome slides/fades in.
- **Study dashboard**: animated stat values, animated reading-progress bars, circular animated goal
  ring, 14-day animated activity bar chart, animated flashcard answer reveal and review progress bar.

### Faster document opening

- **Session prefetch on document tap**: library and study deep-links start opening the native PDF on
  an IO thread before navigation, overlapping with Compose navigation/ViewModel creation; consumed
  once by `openSession` with expiry cleanup and safe cancellation handling.
- **Overlapped startup IO**: committed-annotation load and crash-draft load now run concurrently
  with the native PDFium open (previously serial after open), cutting cold-open latency on files
  with annotations or drafts.
- **Lazy text-to-speech**: TTS service binding is deferred until Read aloud is first used instead of
  running on every PDF open.
- **Early document identity**: title metadata is published before PDFium finishes so the loader
  shows the real document name immediately.
- Fixed stale app version string in `PulpGraph` (now reads package version with updated fallback
  `0.5.0-alpha.1`).

### Deeper study workspace

- **Jump straight to the source**: notes, flashcards, snippets, highlights, important pages and
  reading-progress cards now open the document at the relevant page (`reader/{docId}?page=N`), with
  ReaderViewModel supporting initial-page deep links and prefetching the session.
- **Real spaced-review loop**: rating **Again** re-queues the card later in the same session (bounded
  to 3 entries per card), and completing or closing a session shows a **Review complete** summary
  with reviewed/again counts, Practice again and Back to cards actions.
- **Flashcard filter**: All cards / Due now chips with counts and a dedicated “All caught up” state.
- **14-day activity rhythm** computed by pure `StudyCalculator.recentActivity` (handles midnight-crossing
  active sessions by splitting elapsed time across days), rendered as an animated bar chart.

### Verification

- Tests: **164 JVM tests** (`core:common`, including new `recentActivity` tests) + **8
  Robolectric/Compose tests** (`feature:reader`), 0 failures; `:app:compileDebugKotlin` successful.
  CI/lint/signed release evidence is recorded below after workflows complete.
- No new network permission, telemetry, account or cloud dependency; existing data/preference/payload
  formats remain backward compatible.

- **Verified release `v0.5.0-alpha.1`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.5.0-alpha.1>; PR CI run [50545193372](https://github.com/khiyarusa/pulp-pdf/actions/runs/50545193372) (PR #6, commit `0777eda`, merged to main as `78b9f0f`), main CI run [50546245338](https://github.com/khiyarusa/pulp-pdf/actions/runs/50546245338) and Release workflow run [50546250492](https://github.com/khiyarusa/pulp-pdf/actions/runs/50546250492) all succeeded with signing secrets detected. Published `pulp-0.5.0-alpha.1.apk` (81,891,539 bytes; V2 signed, zipalign OK, package `dev.pumpkinlabs.pulp` versionCode 8/versionName `0.5.0-alpha.1`, four ABIs, only harmless permissions, no INTERNET/ACCESS_NETWORK_STATE; SHA-256 `04f8a5d34583e80f2ad0195a8aabb2dab046bb35c1862853064aac5ccdc1ae39`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`), `pulp-0.5.0-alpha.1.aab` (56,750,453 bytes; `jar verified.`; SHA-256 `1770759adc6e9d384020ce766381ac8ad55f7897964eccefa80eb9144b381e6f`), `pulp-0.5.0-alpha.1-debug.apk` (91,373,932 bytes; V2 signed and zipaligned; SHA-256 `c00e01ac26f947e8ce815503d31f63296f96a20470babb998b1f878371f45ca5`) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). No physical-device install/gesture run was performed.

## [0.4.0-alpha.1] — 2026-12-19 (Ultra performance: lag-free writing, 24× super-zoom, sharp tiles & instant input)

### Fixed — writing/drawing latency

- **Live strokes are now incremental**: `AnnotationOverlayView` appends one segment per new sampled
  point to a reusable `Path` and draws a single lightweight paint while writing. Previously every
  move re-ran iterative smoothing (allocating 2× the points), rebuilt the whole path and, for
  pressure/pencil/spray tools, issued thousands of per-segment/per-dot draw calls per frame. The
  committed renderer still applies full smoothing, pressure, taper, pencil grain and spray dots
  when the stroke is lifted.
- **Fast transient previews**: moving/resizing/rotating annotations and active shape/box previews
  now use a lightweight preview path (`fastPreview` in `AnnotationCanvasRenderer`) without
  smoothing copies, pressure ribbons, pencil jitter or spray dots; the real styled result commits
  on release.
- **Committed annotation rendering cache upgrades**: pressure strokes build and cache a filled
  variable-width ribbon path instead of two `drawLine` calls per segment every frame; pencil grain
  paths are cached; textured closed-shape paths are cached; StaticLayout text layouts for sticky
  notes/text boxes/stamps are cached (64-entry bounded LRU); sticky-note blur shadows are replaced
  with cheap offset shadows.
- **Lower input latency**: both reader and overlay call `requestUnbufferedDispatch` on
  `ACTION_DOWN` for immediate stylus/finger delivery, draft snapshots are throttled while a stroke
  is active, and preview-draft intervals scale down for very long strokes.

### Fixed — zoom stiffness, maximum zoom and quality loss

- **Maximum zoom raised from 8× to 24× (2400%)**, with the internal layout clamp raised from 12× to
  32× (the old 12× layout clamp could silently cap high zoom). Zoom buttons step by 1.4× and
  double-tap cycles **fit → 2.5× → 6× → fit**, anchored at the tap point.
- **Smooth animated zoom** for zoom buttons/reset/double-tap using a 190 ms decelerated
  `ValueAnimator` that respects the system animation scale; pinch remains direct for lowest latency.
- **Pinch no longer recomposes the reader**: zoom percentage moved out of the monolithic
  `ReaderUiState` into an isolated `StateFlow` collected only by a tiny `ReaderZoomPill`. Continuous
  pinch frames report viewport progress only at the throttled interval instead of forcing Compose
  state updates on every scale event.
- **Sharpness-at-zoom fixes:**
  - `PageRenderManager` cache budgets increased to 30% of memory class (24–96 MB), with **68% reserved
    for tiles** so every visible high-zoom tile can stay resident. Previously a small tile cache
    could LRU-thrash during zoom, leaving blurry/missing tiles.
  - Tile pixel ladder is denser (15 buckets from 128–1536 px) to avoid over-rendering memory waste;
    page-point grid now shrinks to a **4 pt floor** (was 32 pt), so 24× zoom still renders tiles at
    ≥ 1:1 displayed pixel resolution on dense screens.
  - Tile rendering is **prioritized from the viewport center outward** (`orderQualityTilesByFocus`)
    with deterministic tie-breaks and reduced 16 dp overscan, so text under the reader's focus
    becomes crisp first.
  - Tile mode now always resolves/draws the **best cached full-page/preview bucket** at the target
    size as fallback instead of forcing the tiny preview bitmap, eliminating an avoidable blur
    fallback while sharper tiles stream in.
  - Added regression tests for 24× zoom anchoring/clamping, sharp bucket sizing at 24×, full
    viewport tile coverage at 16×/24× including sharpness assertion, and center-first tile ordering.

### Fixed — typing/search input latency

- **Reader search sheet owns a local query state**: keystrokes render immediately; `ReaderViewModel`
  no longer updates `ReaderUiState` on each character (which previously recomposed the entire reader
  screen and its Android views per key). Document scanning is debounced 260 ms, and IME Search
  submits the local query immediately.
- **New `PulpSearchField`** (core:ui): local keystroke state + external-reset sync + idle debounce
  (Library 110 ms, Study 140 ms) used by Library/Recent and Study search, so large libraries,
  grids and study databases no longer block text input.
- New Robolectric/Compose `SearchSheetInputTest` proves typed characters appear immediately even
  when supplied search state does not change.

### Verification and compatibility

- Local tests: **163 JVM tests + 8 Robolectric/Compose tests, 0 failures**; `:app:compileDebugKotlin`
  successful. CI/lint/signed release results are recorded below after workflows complete.
- No new permissions, telemetry or cloud dependency; storage/preferences/payload formats unchanged
  (announcement of viewer zoom up to 24× is UI/rendering only; existing annotations are untouched).

- **Verified release `v0.4.0-alpha.1`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.4.0-alpha.1>; PR CI run [50527527880](https://github.com/khiyarusa/pulp-pdf/actions/runs/50527527880) (PR #5, commit `3b88d35`, merged to main as `c4c6c53`), main CI run [50528427015](https://github.com/khiyarusa/pulp-pdf/actions/runs/50528427015) and Release workflow run [50528432128](https://github.com/khiyarusa/pulp-pdf/actions/runs/50528432128) all succeeded with signing secrets detected. Published `pulp-0.4.0-alpha.1.apk` (81,842,387 bytes; V2 signed, zipalign OK, package `dev.pumpkinlabs.pulp` versionCode 7/versionName `0.4.0-alpha.1`, four ABIs, only harmless permissions, no INTERNET/ACCESS_NETWORK_STATE; SHA-256 `9a0407b4d99f0f05e002cb84d93656ce12ea4af12bd63897a6e83f3b5b8a1534`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`), `pulp-0.4.0-alpha.1.aab` (56,702,399 bytes; `jar verified.`; SHA-256 `88a0e7a281f2317ab38201a29a5b92a4f3b3929370c126b2d026073638a0179b`), `pulp-0.4.0-alpha.1-debug.apk` (91,292,016 bytes; V2 signed and zipaligned; SHA-256 `d11d344f82ce9387ef6b935b91694c97a9c0ce57b7c4ee2214f3dd06c1364fdf`) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). No physical-device install/gesture run was performed.

## [0.3.0-alpha.1] — 2026-12-19 (Personal workspace: accent themes, custom quick tools, library views & study goals)

### Added — personalization studio

- **Six curated accent themes** (`PulpAccents` — Pumpkin, Ocean, Forest, Berry, Violet, Graphite), each
  with complete light/dark Material 3 primary/secondary/tertiary families. Accent choice is
  persisted in `AppPreferences.accentTheme` and applied through a remembered `PulpTheme` scheme.
- **Dynamic color** support wired to Android 12+ `dynamicLightColorScheme`/`dynamicDarkColorScheme`
  (honouring the previously unused `dynamicColor` preference; cleanly disabled with an explanation
  on older Android versions). Choosing an accent automatically turns off wallpaper colors so the
  choice is visible immediately.
- **Pure-black AMOLED dark theme** option (`amoledDark`) for OLED phones: black background/surface
  and near-black container levels while keeping accent and content contrast.
- **Ten curated reading backdrop tones** shared between Settings and the reader's display sheet
  (warm paper, sepia, sage, sky, blush, lavender, linen, charcoal, night, near-black) with
  accessible labels.
- **Redesigned Settings** with a Pulp-branded header and card sections for Appearance, Reading
  defaults, Drawing & tools, Study, Language, Backup and Privacy.

### Added — custom quick tools and flexible reader controls

- **User-pinnable quick tools** in the reader drawing dock (`ToolDockConfig`): choose any of the
  drawing/shape/note tools (up to 12, ordered by selection) or pin none to leave only **All tools**.
  Invalid/legacy preference names are ignored, duplicate entries removed, unknown non-empty lists
  fall back safely to defaults, and Reset restores the curated set. `ReaderPreferences.quickTools`
  persists the ordered names without changing payload formats.
- **Share selected text** from the reader's text-selection bar through Android's share sheet
  (`ACTION_SEND text/plain`), alongside Copy, Highlight, Save snippet, Note, Flashcard, Define and
  Read aloud.
- Shared localized `toolName()` mapping now drives the reader dock, tool picker, style sheet and
  Settings quick-tool editor, removing duplicated tool-label code.

### Added — library views, resume card and storage-friendly covers

- **Grid / list view toggle** in Library and collection detail, persisted in
  `AppPreferences.libraryViewMode`. List rows show compact covers, format badges, progress, tags,
  author, pages and favorite state with full multi-select support.
- **Persisted sort order** (`librarySort`): Library and collections remember the chosen sort across
  app restarts; External preference updates stay in sync via the settings flow.
- **Continue reading hero card** on the Library home when no filters/search/selection are active:
  shows the most recent in-progress document with cover, page/progress bar and one-tap resume.
- **Bounds memory-bounded cover bitmap cache** (8 MB `LruCache` keyed by path + mtime + compact
  variant) with immediate cache hits before IO decode, reducing repeated cover decodes while
  scrolling/switching views on low-end phones.
- Cached `allTags` in `LibraryUiState` (computed once during recompute) instead of recomputing on
  every Compose read.

### Added — study motivation and portability

- **Daily study goal** (`dailyGoalMinutes`, default 20 min, presets 10/20/30/45/60/90 in Settings):
  `StudyCalculator.dailyGoalProgress` and `remainingGoalMinutes` drive a progress card on the Study
  overview with remaining/complete copy and an in-place **Edit goal** dialog. Invalid/zero goals
  fall back safely to 20 minutes.
- **Share study summary**: export the whole study workspace (notes, flashcards, snippets,
  highlights, bookmarks, with document titles and pages) as clean Markdown via Android's share
  sheet. Pure `StudyExport.buildMarkdown` handles empty state and bracketed formatting and is
  covered by tests; nothing leaves the device unless the user chooses a share target.
- Remembered due-card list and filtered study lists avoid repeated filtering/sorting per
  recomposition; study state and reader state are annotated `@Immutable` for Compose skipping.

### Performance and cleanup

- Compose stability: `@Immutable` on `ReaderUiState`, `SearchUiState` and `StudyUiState`; reader
  selected annotations are remembered per annotation list/selection instead of filtered on every
  recomposition; quick tools resolution is remembered; theme schemes are remembered by
  dark/accent/dynamic/AMOLED inputs instead of rebuilding on every root recomposition.
- Library cover LRU cache + compact list decoding, cached tag list, persisted-view/sort flows only
  recompute when sort/view actually change, and `Continue reading` selection is remembered.
- Study due-card and goal calculations are remembered from the underlying flashcard/session data.
- Settings and reader quick-tool previews reuse the pure `ToolDockConfig.resolve` result.
- Existing alpha.3 layout/LOD/stroke-cache/format-conversion performance work is preserved; no new
  network permission, telemetry, account or cloud dependency was added.

### Tests and verification

- New/expanded pure JVM tests: `ToolDockConfigTest` (defaults, sanitation, cap, empty/corrupt
  behavior, order-preserving toggle, non-pinnable tools) and `StudyToolsTest` additions (daily goal
  progress/remaining incl. invalid goals and rounding; Markdown study export sections, empty state,
  fallback titles, snippets/highlights/bookmarks). Total **161 JVM tests, 0 failures**.
- Existing **7 Robolectric/Compose tests** continue to pass (reader touch ownership + colour sheet).
- `:app:compileDebugKotlin` successful locally. Full CI/lint/signed release verification is
  recorded below and in `TEST_PLAN.md` after the workflows complete.
- Permanent backward compatibility: all new preference fields have defaults, so existing
  `app_preferences_json_v1` data and backup packages load without migration; unknown accent/view
  values normalize safely.

- **Verified release `v0.3.0-alpha.1`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.3.0-alpha.1>; PR CI run [50485404275](https://github.com/khiyarusa/pulp-pdf/actions/runs/50485404275) (PR #4, commit `9f9cbbc`, merged to main as `34266ac`), main CI run [50486317227](https://github.com/khiyarusa/pulp-pdf/actions/runs/50486317227) and Release workflow run [50486321943](https://github.com/khiyarusa/pulp-pdf/actions/runs/50486321943) all succeeded with signing secrets detected. Published `pulp-0.3.0-alpha.1.apk` (81,842,387 bytes; V2 signed, zipalign OK, package `dev.pumpkinlabs.pulp` versionCode 6/versionName `0.3.0-alpha.1`, four ABIs, only harmless permissions, no INTERNET/ACCESS_NETWORK_STATE; SHA-256 `fa1a74de1b600deef7a6c4f77ed67a7d6720cba93bfd665b653fcac7df510da8`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`), `pulp-0.3.0-alpha.1.aab` (56,693,804 bytes; `jar verified.`; SHA-256 `141b58e47366b75f6e55c1cb0f349dab85ca70846c24e5c69f454430037b1d19`), `pulp-0.3.0-alpha.1-debug.apk` (91,275,628 bytes; V2 signed and zipaligned; SHA-256 `3842172af84ed096aec3b6813f5ae7321e86aa595db6fc3b8b86d8caf798d316`) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). No physical-device install/gesture run was performed.

## [0.2.0-alpha.3] — 2026-12-19 (Colourful annotation studio, multi-format import, library filters & study workspace)

### Added — richer colour studio and brushes

- **Curated, opaque pen and highlighter palettes** (`ColorPalette` in `core:common`): 23 pen/ink
  colours and 12 vivid highlighter bases, a 12-colour curated favorites set, and a pure
  `nextAutoColor` helper that picks the first palette colour not yet used on the page or selection
  and cycles safely when all are used. Swatches expose localized content descriptions.
- **No more colour-alpha bugs:** palette colours and custom colours are always normalized to opaque
  RGB (`ColorPalette.opaque`) while transparency remains controlled solely by the separate Opacity
  slider (`AnnotationStyle.alpha`). This removes the old interaction where an alpha channel in the
  base colour multiplied with the style opacity slider and made swatches and strokes disagree.
- **Colour sheet upgrades:** labelled palette grid for the active tool/selection, Favorites
  (up to 24, star toggle), Recent colours (up to 16), Auto color, custom hex input (alpha digits
  normalized to opaque on Apply), and a live-preview **RGB mixer** with explicit Apply. The sheet
  retains its local-draft/commit-on-release behaviour and adds no per-frame persistence.
- **One-tap highlight colours:** selecting text in the reader now shows the 12 highlighter swatches
  directly in `TextSelectionBar`; tapping one highlights immediately with that colour and records
  it in recent colours. The existing default-colour Highlight action remains.
- **Five new brushes without breaking payload compatibility** (`Tool` enum only; existing
  `BrushKind`/`AnnotationType` ordinals untouched): **Calligraphy pen**, **Soft brush**,
  **Chisel marker**, **Charcoal**, and **Pastel highlighter** (freeform highlight). Each has its
  own default style, bounds, presets, localized label and grouped "Art brushes" picker entry.
  Fixed overlay type mapping so the new pastel highlighter creates `HIGHLIGHT_FREEFORM` strokes.

### Added — more formats: TXT, Markdown, images and CBZ comics

- New import detection (`DocumentFormats`: extension, MIME and magic-byte sniffing) and managed
  PDF conversion (`DocumentImportConverter`) using only platform APIs:
  - **TXT/plain text and Markdown** are laid out with `PdfDocument` + `StaticLayout`, supporting
    Unicode and automatic Persian/Arabic RTL direction; Markdown headings, lists, task checkboxes,
    quotes, fenced code, links, emphasis, inline code and images are rendered cleanly.
  - **Single images** (JPEG/PNG/WebP/GIF/BMP) are downsampled to a safe maximum dimension and
    written with `MinimalPdfWriter`.
  - **CBZ/ZIP comic archives** are read in deterministic filename order, converted page-by-page,
    with caps of 300 pages, 96 MB total uncompressed image bytes and 32 MB per image to protect
    low-RAM devices.
- Converted files are always written atomically into Pulp's private managed library (never
  modifying the source), get a format badge (`TXT`, `MD`, `IMG`, `CBZ`) in Library/Recent, and
  support duplicate detection, covers, search, annotation and study features like any other PDF.
- Expanded document-picker MIME filters and `ACTION_VIEW`/`ACTION_SEND` intent filters for text,
  Markdown, images and CBZ/ZIP; unsupported formats (including ZIP-based DOCX/EPUB containers) are
  rejected with a clear message instead of a confusing archive error.
- Conversion and read errors are wrapped as user-facing import errors; header sniffing also
  classifies mislabeled or extension-less provider URIs correctly.

### Added — library organization

- New **Favorites**, **Reading**, **Unread** and **Finished** filter chips in Library and Recent,
  combined with existing search, tag, collection and five-way sort; a **Clear filters** action
  appears whenever a filter is active. Tag/status/favorite counts stay accurate via the same
  filter pipeline.
- Collection detail now has the **sort menu** and search/filter bar; opening a collection starts
  with clean filters. Fixed a bug where an open collection's filter leaked into the Library/Recent
  tabs after switching bottom-navigation destinations, and hidden tag filters could empty a
  collection view.
- Library grid/Recent rows show converted-format badges; the Add-document sheet explains all
  supported formats and that conversion happens privately.

### Added — richer, more useful study workspace

- **Snippets** are now end-to-end: select text in the reader and tap **Save snippet**; snippets
  appear in a dedicated Study tab with document/page/date, copy-to-clipboard and delete actions.
- **Highlights tab** in Study lists all text/freeform highlights with colour, document, page and
  delete; opening the tab/search no longer requires opening each document.
- **Workspace-wide search** filters Notes, Flashcards, Snippets and Highlights with live result
  counts, plus clear no-results states.
- **Study statistics** (`StudyCalculator`): total time, today's study time (including an active
  session that crosses midnight), active days and a consecutive-day streak (counting yesterday
  until today is studied). Overview shows Today, Streak and Snippets alongside Notes, Highlights,
  Flashcards, Due and Bookmarks, with coloured stat cards and a horizontally scrollable action
  row that no longer clips on narrow phones.
- History shows total time, today's time, streak and active days; all new UI strings, colour names,
  tool labels and format explanations are translated in Persian.

### Tests, performance and hardening

- New pure JVM tests: `ColorPaletteTest` (opaque normalization, clamping, auto-colour selection,
  palette/annotation matching, tool mapping), `DocumentFormatsTest` (magic/MIME/extension detection,
   ZIP-office rejection, Markdown/task parsing, RTL detection) and `StudyToolsTest` (today/streak/
  midnight-crossing stats and all study filters) — **156 JVM tests** total.
- New Robolectric/Compose `StyleSheetColorTest` proves palette swatch selection is opaque, custom
  hex is normalized and only applied on tap, and Auto color invokes its callback — **7 reader
  tests** total in CI.
- Low-end choices: palette/filter/statistic computations are remembered, converted images are
  downsampled and archive memory is bounded, existing alpha.2 layout/rendering/compose
  optimizations remain intact.
- Fixed in review: hidden collection filter leak across tabs, pastel highlighter mapping to `INK`,
  opaque custom-colour handling in selection edits/styles reducer, extension-less content URI
  misclassification, conversion `IllegalArgumentException` wrapping, and RGB live preview only
  updating on explicit Apply.
- Verified locally in this environment: `:core:common:test` **156 tests, 0 failures**;
  `:feature:reader:testDebugUnitTest` **7 tests, 0 failures**; `:app:compileDebugKotlin` successful.
  No Android device/emulator/KVM was available; hardware verification remains pending.

- **Verified release `v0.2.0-alpha.3`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.3>; PR CI run [50466593003](https://github.com/khiyarusa/pulp-pdf/actions/runs/50466593003) (PR #3, commit `91402ff`, merged to main as `a6bcd75`), main CI run [50468043601](https://github.com/khiyarusa/pulp-pdf/actions/runs/50468043601) and Release workflow run [50468085574](https://github.com/khiyarusa/pulp-pdf/actions/runs/50468085574) all succeeded with signing secrets detected. Published `pulp-0.2.0-alpha.3.apk` (81,793,239 bytes; V2 signed, zipalign OK, package `dev.pumpkinlabs.pulp` versionCode 5/versionName `0.2.0-alpha.3`, four ABIs, only harmless permissions, no INTERNET/ACCESS_NETWORK_STATE; SHA-256 `0524f3a9f0a1e90326c8b82fb86adf8e58d57f45e9e8fdf564c507ae9b13fff3`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`), `pulp-0.2.0-alpha.3.aab` (56,646,223 bytes; `jar verified.`; SHA-256 `5aae90a3ff94f03bfd83eb3bf460b8bc28303a6af562acdefaf300736f868c3f`), `pulp-0.2.0-alpha.3-debug.apk` (91,210,092 bytes; V2 signed and zipaligned; SHA-256 `f60fb7796d0f5226fe12fc4985434bc0d162830e9320e473fab8b97446d688da`) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). Local `:app:lintDebug` also succeeded. No physical-device install/gesture run was performed.

## [0.2.0-alpha.2] — 2026-12-19 (Reader controls regression fix & low-end hardening)

### Fixed — critical: almost all reader controls were dead

- **Root cause:** v0.2.0-alpha.1 added `Modifier.consumeCanvasTouches()` to the Compose surfaces
  over the reader canvas (top bar, corrupt/recovery banners, reader dock, drawing dock, selection
  dock, presentation bar, text-selection bar, zoom pill). That parent `pointerInput` consumed every
  unconsumed pointer change on the Main pass after child gestures had begun; Compose `clickable` /
  tap detection checks cancellation when a change is consumed during the Final pass and silently
  cancels the gesture. Pinch/double-tap zoom on `ReaderPageView` still worked because it did not go
  through Compose `clickable`, but every button, chips row, slider/toggle under those surfaces
  cancelled its own tap.
- **Fix:** replaced it with `blockCanvasTouchThrough()`, a non-consuming hit-testable `pointerInput`
  node. Claiming the hit in Compose still prevents touches on chrome from falling through to the
  full-screen Android views beneath, while child buttons/sliders receive and consume their own
  events normally.
- **Regression tests:** `feature/reader/src/test/.../ReaderTouchOwnershipTest.kt` (Robolectric +
  Compose, now executed in CI and Release workflows) proves that the old consuming parent cancels
  both a Material `Button` and a `clickable` row (0 clicks), that the new modifier lets the button
  click while keeping the underlying canvas view untouched, that blank chrome blocks pass-through,
  and that touches on a non-consuming top `AndroidView` fall through to the view below.

### Fixed — controls and state found in the full app audit

- Switching language back to **System** now resets the process `Locale` default (previously the old
  Persian/English locale could stick until the process was killed).
- **Signature dialog:** “Use signature” is enabled only after a real stroke; cancelled drags update
  stroke state, so the button can no longer appear enabled while capture does nothing.
- **Stamp tool:** font size is now its primary size control (with 10/14/18/24 pt presets) and the
  chosen size is honored when creating a stamp instead of being forced to 14 pt.
- **Reader top bar:** the entire title + page-number block is a 48 dp Go-to-page target (the old
  page label was a small text-only hit target); `GoToPageSheet` no longer creates a degenerate slider
  range for single-page documents.
- **Project package export:** added the missing “Include managed PDF copies” toggle; the reader
  export now passes the choice to `BackupManager` instead of always excluding PDFs.
- **TTS:** an early “Read aloud” tap while the engine is still initializing is queued and spoken when
  ready instead of falsely reporting TTS unavailable; engine failures are surfaced.
- **Library:** selection mode is cleared on tab changes, works in Recent rows, and long-press during
  selection toggles instead of resetting the selection to one document; detail/rename/tag dialogs
  close safely via effects rather than mutating state during composition; compact covers decode at
  half resolution; the collection colour row scrolls instead of clipping on narrow phones.
- **OCR:** language/page-range inputs and both export buttons are disabled while recognition is
  running to prevent mid-job confusion.
- **Backup:** retention slider now commits the full advertised 1–20 range (previously it clamped at
  10 while the model/settings allowed 20).
- **Metadata:** existing PDF keywords are loaded and preserved when exporting updated metadata.
- **Forms:** read-only choice chips are disabled and dimmed instead of silently ignoring taps.
- **Images to PDF:** duplicate image limit checks deduplicated input; Remove is disabled while busy.
- **Reader overlay state:** image/signature insertion clears polygon/text-selection transient state;
  changing text-selection mode cancels any stale gesture; annotation lists are pre-sorted once.

### Performance and low-end device improvements

- **Large-document layout:** eliminated per-layout `groupBy` maps and intermediate rotated/`Pair`
  lists; paged group lookup is now arithmetic (`slotsForGroup`) with `groupCount` stored on the
  layout, removing repeated O(pages) scans on every scroll/zoom/snap. Host two-page RTL layout and
  anchored-zoom benchmarks dropped from 27.5→12.2 ms and 44.9→18.5 ms in this run (host JVM only).
- **Reader recomposition churn:** sub-page scroll fractions no longer update the whole reader UI
  state (saved progress uses throttled private latest values and flushes on stop/clear); pinch zoom
  percentage updates are coalesced at 80 ms; link loading refreshes only on page transitions.
- **Annotation rendering:** committed strokes cache smoothed points and `Path` objects keyed by
  immutable annotation identity (bounded LRU), already-sorted lists skip re-sorting, and live
  stroke sampling is sub-pixel scaled by zoom with throttled preview snapshots.
- **Startup/memory:** heavy PDFium/PDFBox/Tesseract graph components are lazy and `PdfiumCore`
  loads its native library on the first IO-thread `open()` rather than during library/startup;
  Room flow mappings run on `Dispatchers.Default`; overlay image cache is cleared, exports create
  per-export annotation renderers (concurrency-safe), and compact library covers use half-size
  bitmaps.
- **Tests:** `:core:common:test` is now **136 tests, 0 failures** (new `slotsForGroup` / paged
  visible-page equivalence tests) and `:feature:reader:testDebugUnitTest` adds **4 passing**
  Robolectric/Compose touch-ownership tests. Host microbenchmarks: 13 scenarios, all within budget.
- **Verified release `v0.2.0-alpha.2`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.2>; PR CI run [50450130647](https://github.com/khiyarusa/pulp-pdf/actions/runs/50450130647) (PR #2, commit `9c16226`, merged to main as `74166af`) and Release workflow run [50451146893](https://github.com/khiyarusa/pulp-pdf/actions/runs/50451146893) succeeded with signing secrets detected. Published `pulp-0.2.0-alpha.2.apk` (81,760,199 bytes; V2 signed, zipalign OK, package `dev.pumpkinlabs.pulp` versionCode 4/versionName `0.2.0-alpha.2`, four ABIs, only harmless permissions; SHA-256 `3886a819097ca6c5dea71df179f17cdb0b7da46d285eb424a8554553ff58ca32`; signer cert SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade`), `pulp-0.2.0-alpha.2.aab` (56,611,489 bytes; `jar verified.`; SHA-256 `68d7830b55456db2a3c42e5101b5ed7e1dd4dbd57f14c0352f180aae2b8bf932`), `pulp-0.2.0-alpha.2-debug.apk` (91,127,904 bytes; V2 signed; SHA-256 `b95922744d830bea7853c39848503337b7d4592e8633aad2de3c2692dee39943`) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). No physical-device install/gesture run was performed.

## [0.2.0-alpha.1] — 2026-12-18 (Pulp 2.0 quality reconstruction)

Release-blocking defects (reported brush configuration, drawing after zoom, white pages after zoom)
and audit findings were fixed across input, rendering, engine lifecycle, persistence, backup/restore
and UI. Full engineering report: `docs/PULP_2_ENGINEERING_REPORT.md`; backlog:
`docs/QUALITY_BACKLOG.md`.

### Fixed — tool/brush configuration

- Added a clearly visible brush-size pill with live stroke preview in the drawing dock, active-tool
  chip, colour swatch, quick tools and a grouped tool picker sheet; unified settings sheet now has
  a live preview, presets, opacity/smoothing/pressure/font controls and an explicit **Done** button.
- Brush/thickness, opacity and smoothing sliders keep a local draft and commit once on release
  instead of writing a document mutation/undo entry/preference per frame.
- Locked selections no longer make the style controls snap back or appear stuck; unsupported
  controls (e.g. thickness on text highlights/images/signatures) are hidden.
- Per-tool styles are bounded and independent; the last drawing tool is remembered and persisted
  (`ReaderPreferences.lastDrawingTool`), restored after mode changes and reopening the document.
- Laser-pointer gesture now terminates reliably; it no longer permanently captures the canvas.

### Fixed — zoom, gestures and coordinates

- Reader scroll/zoom/rotation now invalidates the annotation overlay synchronously; flings stop when
  an annotation gesture begins; zoomed paged positions no longer snap back on finger lift.
- Added two-finger pan/pinch navigation during drawing and selection while one finger
  draws/selects; added proper pointer lifecycle, palm/stylus rejection, final-coordinate delivery
  and polygon tool state/double-tap fixes.
- Fixed shape/text-box preview coordinate typo that created bogus shapes on taps.
- Fixed pixel eraser candidate radius/endpoint fragment comparison, interpolation and bounds;
  eraser size is now driven by the tool style.
- Selection rotation uses a fixed original pivot/total delta; highlights store rotation and
  hit-test correctly; group moves keep spacing at page edges; edge translation no longer jumps or
  crashes; closed shapes hit-test their interior/closing edge; locked notes cannot be edited;
  tiny-page stamp creation no longer crashes.
- Added `PageCoordinateMapper` round-trip tests across zoom/rotation/modes and
  `PdfPageDisplayTransform` to convert PDFium user-space text/link rectangles and char hits into
  top-left display coordinates (fixes mirrored/offset highlights and links).
- Text boxes, sticky notes and stamps render with Android `StaticLayout` for correct
  Persian/Arabic shaping and wrapping.

### Fixed — rendering (white/blank pages after zoom)

- Replaced exact-key-only rendering with a pure LOD planner/directory (`PageRenderPolicy.kt`): the
  view always draws the best cached preview/full bitmap while sharper buckets render; failure/OOM
  retries back off instead of looping every frame.
- Render keys include session generation, page, dimensions, all four clip points and rotation;
  page-point tile grid with coarse pixel-width ladder avoids per-frame cache key churn during pinch.
- Rewrote `PageRenderManager`: generation-scoped jobs with identity-safe cleanup, active-key
  result acceptance, split bounded page/tile caches, adaptive tile ladder by memory class, correct
  descending `onTrimMemory` handling, lazy per-visible-page rotation metadata and reattachable
  lifecycle.
- Hardened `PdfiumEngine`: native monitor serializes all native calls including `close()`, PFD is
  closed with the session, document handles are closed on all open failures, tile clips are
  validated/clamped, cancellation is checked before/after native calls and discarded bitmaps are
  recycled; file-size byte count overflow fixed.
- Optimized layout lookups (`visiblePages`, `slotForPage`, `pageAt`) with binary search/group
  indexing for large documents.

### Fixed — persistence, autosave and backup

- Crash recovery merges drafts with database rows (`AnnotationRecovery.merge`): DB-authoritative,
  newer `updatedAt` wins, draft-only annotations recovered, **no DB rows deleted by recovery**;
  idempotent and preview annotations filtered.
- `DraftStore` serializes all operations, writes via unique temp files with fsync, caps read size,
  quarantines corrupt drafts and distinguishes IO errors from format corruption.
- `AnnotationDraftCodec.encode` enforces all decoder limits.
- Persistence queue rewritten with in-flight accounting, ordered retry, safe snapshot resync,
  accurate idle detection for flush/draft deletion, and mutation sequencing.
- `onCleared()` no longer blocks the main thread: cleanup runs on a process-wide IO scope; style
  preferences flush on stop/clear; draft safety net retained on timeout.
- Drafts are cleaned on document purge and backup restore.
- Backup integrity verification now rejects ZIP entries absent from the manifest; restore stages
  and validates documents/covers/annotations before clearing, creates a pre-restore safety snapshot
  (including managed PDFs), clears only selected categories that contain backup data, uses only
  manifest-listed entries, serializes backup operations, cleans orphan files/history and re-applies
  WorkManager schedule after restoring settings; backup payload snapshots are copied under the
  annotation-store write lock.

### Changed — UI/UX, localization and accessibility

- Reader top bar/menu streamlined (duplicate Display/Goto entries removed), responsive dock layout,
  bottom safe-area insets, 48 dp touch targets, grouped selection actions with overflow menu,
  touch-consuming Compose chrome to prevent canvas pass-through, loading spinners instead of
  empty-state flashes, shared Library ViewModel across tabs and buffered event channels.
- Localized 75+ missing Persian string keys, tool categories/tool descriptions, messages and dates
  via app-locale default; fixed Page Studio From/To labels and OCR default whole-document range;
  numeric OCR fields keep editable buffers; Backup screen shows a readable folder name, retention
  commits on release and busy overlay consumes touches; common dialogs scroll on small screens and
  bottom sheets respect IME insets.
- Replaced directional icons with auto-mirrored variants in key screens; added selected semantics
  to chips/colour dots.
- Added `docs/PULP_2_ENGINEERING_REPORT.md` and `docs/QUALITY_BACKLOG.md`.
- JVM tests expanded from 99 to **134 passing** (new rendering policy/LOD, viewport math,
  coordinate transform, tool/session policy, annotation regressions, large-document layout,
  recovery/codec tests) and host microbenchmarks expanded to 13 scenarios.
- **Verified release `v0.2.0-alpha.1`:** <https://github.com/khiyarusa/pulp-pdf/releases/tag/v0.2.0-alpha.1>; Release workflow [50412227816](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412227816) and CI [50412196342](https://github.com/khiyarusa/pulp-pdf/actions/runs/50412196342) succeeded. Published `pulp-0.2.0-alpha.1.apk` (81,743,819 bytes; V2 signed, zipalign OK, SHA-256 `18cea6189f46db3f6b5beea42ecca7e980ce250a5a07fa5858997beb4e800786`), `pulp-0.2.0-alpha.1.aab` (56,599,832 bytes; `jar verified.`), `pulp-0.2.0-alpha.1-debug.apk` (91,111,520 bytes; V2 signed) and `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK). Same release certificate SHA-256 `b93025549e8c580b7bc8fbac99edc65b451b02ffb0b24d442c688714189a0ade` as alpha.2. No physical-device install was performed.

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
