# Pulp Feature Completion Matrix

Release under evaluation: `0.6.0-alpha.1` (December 2026, EPUB/DOCX/HTML import, page comfort color filters, per-document study scope and flashcard CSV export; supersedes `0.5.0-alpha.1`). `0.1.0-alpha.1` was superseded because its release APK was unsigned and rejected by Android's installer; `0.1.0-alpha.2` fixed signing/installability. See `CHANGELOG.md`, `docs/QUALITY_BACKLOG.md` and `docs/PULP_2_ENGINEERING_REPORT.md`.

## How to read this matrix

Allowed statuses (only these are used):

- **Implemented and verified** — feature exists, and its logic is exercised by passing automated tests included in this repository.
- **Implemented, partially verified** — feature exists and compiles into the app, but its Android/device execution has not been exercised in this environment (JVM tests cover only parts, or none). This is the normal status for Android UI, native rendering, SAF, OCR, and PDFBox operations until on-device testing is performed.
- **In progress** — meaningful code exists but an advertised workflow is incomplete or known unreliable.
- **Not implemented** — no working implementation exists; the UI does not claim it works (unless explicitly listed as a limitation).
- **Unsupported by design** — deliberately excluded.

Verification environment for this alpha: JDK 17 JVM unit tests (`:core:common:test`, 174 tests) and Robolectric/Compose tests (`:feature:reader:testDebugUnitTest`, 8 tests) plus Gradle builds run in this repository's Linux environment and GitHub Actions. **No Android device or emulator was available.** Full device UI/instrumentation tests were not executed. See [TEST_PLAN.md](TEST_PLAN.md) for exact commands/results.

## Summary counts

The table has ~150 rows; counts are updated by the release checklist in `TEST_PLAN.md`. Broad picture: pure-Kotlin data/geometry/crypto/PDF-writer logic is verified by JVM tests; Android integration, custom views, SAF, OCR, PDFBox exports, backup orchestration, and Compose UI are implemented and partially verified; a small set of advanced items (handwritten-text recognition, native annotation export, cryptographic signing, automatic orientation detection) are not implemented and are not advertised as working.

---

## A. PDF reading engine

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Open local PDFs | Implemented, partially verified | `DocumentRepository.importFromUri`, `PdfiumEngine.open` | Compile; importer/engine not device-run | Provider-specific URI behavior untested |
| Android document picker | Implemented, partially verified | `LibraryScreen` `OpenDocument` with `DocumentFormats.pickerMimeTypes` (PDF, text, Markdown, images, ZIP/CBZ) | Compile; pure format detection tests (`DocumentFormatsTest`) | Not UI-tested on device |
| Share/open intents | Implemented, partially verified | `MainActivity.handleIntent`, `ShareImportHost`, manifest VIEW/SEND filters for PDF/text/Markdown/images/ZIP/CBZ | Compile; detection tests | Shared files are imported as managed copies; password prompt path untested |
| TXT/Markdown import to managed PDF | Implemented, partially verified | `DocumentFormats.detect`, `DocumentImportConverter.writeTextPdf` (`PdfDocument` + `StaticLayout`, RTL-aware), `TextDocumentBlocks` | Detection/Markdown-block/RTL JVM tests; conversion compiles | Android page layout/RTL shaping not device-tested; simple Markdown subset; UTF-8 assumed; 8 MB/1,500-page caps |
| HTML / EPUB / DOCX import to managed PDF | Implemented and verified (extraction/parsing), partially verified (Android PDF layout) | `TextDocumentBlocks.fromHtml`/`fromWordXml`, `EpubExtractor` container→OPF→spine, `DocxExtractor`, `DocumentImportConverter.writeHtmlPdf/writeEpubPdf/writeDocxPdf` | `OfficeDocumentsTest` + `DocumentFormatsTest`; conversion compiles | Text-focused output (no embedded images/tables as graphics); archive caps; not device-tested |
| Page comfort filters | Implemented and verified (matrices), partially verified (renderer) | `ReaderPreferences.pageFilter`, `PageColorFilters` matrices, `ReaderPageView` `ColorFilter` on page bitmaps, Display sheet chips | `PageColorFiltersTest`; compile | Native PDFium bitmap filter unverified on device |
| Single-image and CBZ/ZIP import to managed PDF | Implemented, partially verified | `DocumentImportConverter.writeSingleImagePdf/writeComicArchivePdf`, `MinimalPdfWriter` | Format detection JVM tests; MinimalPdfWriter PDFBox-validated; conversion compiles | Image-only pages; HEIC/HEIF depends on device decoder; caps 300 pages, 96 MB archive images, 32 MB/image; not device-tested |
| Unsupported format handling | Implemented, partially verified | `DocumentFormats` rejects DOCX/XLSX/PPTX/EPUB/ODT ZIP containers and unknown binaries with `DocumentImportException` | `DocumentFormatsTest` covers DOCX/EPUB/binary rejection | — |
| Persisted URI permissions | Implemented, partially verified | `DocumentRepository.importFromUri` | Compile | Some providers do not offer persistable grants; error path handled with message |
| Incremental, on-demand rendering | Implemented, partially verified | `ReaderPageView`, `PageRenderManager.renderPage` | JVM tests cover layout/tile-planning only; native render unexecuted | PDFium wrapper render behavior on hardware unverified |
| Smooth vertical scrolling | Implemented, partially verified | `ReaderPageView` scroll/OverScroller | Compile | Feel/jank unmeasured |
| Horizontal page navigation | Implemented, partially verified | `ReaderLayoutMode.SINGLE_PAGE/TWO_PAGE`, paged snapping | Layout/scrolling JVM tests | UI gesture behavior unverified |
| Single-page / continuous / two-page spread | Implemented and verified (layout), partially verified (UI) | `ReaderLayoutEngine.layout` | `ReaderLayoutTest` (positions, RTL, fit, zoom, wrapping) | Spreads pair sequentially from page 0, no cover-page exception |
| Adaptive portrait/landscape layout | Implemented, partially verified | `ReaderPageView.onSizeChanged`, Compose screens | Layout recomputation covered indirectly | Activity configChanges prevents recreation; tested only at logic level |
| Pinch-to-zoom, double-tap zoom | Implemented, partially verified | `ReaderPageView` `ScaleGestureDetector`, staged double-tap (fit→2.5×→6×→fit), animated buttons (1.4× step, 190ms) up to **24×**; isolated zoom `StateFlow`/pill; unbuffered dispatch | Compile; host zoom/tile tests | Gesture feel/animation smoothness unverified on device |
| High-zoom sharpness and tile cache | Implemented and verified (policy/math), partially verified on Android | 30% memory cache (24–96 MB) with 68% tile share, dense 15-bucket ladder, 4 pt tile floor, 16 dp overscan, center-first ordering, best cached full-page fallback | `ViewportMathTest`, `LargeDocumentLayoutTest` (24× anchor/clamp, bucket ≥ displayed tile width, 16×/24× coverage, deterministic ordering); compile | Native PDFium tile matrix path and real-device memory pressure not hardware-tested |
| High-resolution tiled rendering | Implemented, partially verified | `PageRenderManager.ensureTile`, `PdfiumEngine.renderTile`, `PageCoordinateMapper.visibleTiles` | Tile planning tested on JVM | Matrix/clip tile path unverified on device; intrinsic `/Rotate` pages fall back to capped full-page render |
| Fit width / fit page / custom zoom | Implemented and verified (layout), partially verified (UI) | `ReaderLayoutEngine`, `ReaderDock` zoom controls | `ReaderLayoutTest`, `PageGeometry` tests | Zoom percentage is relative to fit baseline |
| Page rotation | Implemented, partially verified | `ReaderPageView.rotateClockwise`, `PageCoordinateMapper` | Coordinate round-trip tests for all rotations | Viewer rotation is not persisted per document |
| Automatic page orientation detection | Not implemented | — | — | Manual rotation and spread layout available |
| Page thumbnails | Implemented, partially verified | Cover thumbnails in `DocumentRepository`; Page Studio schematic cards | Compile | Reader page-thumbnail strip not built; Page Studio cards are not rendered page previews |
| Page navigation slider | Implemented, partially verified | `GoToPageSheet` | Compile | No persistent side slider; modal slider + number entry |
| Direct page-number navigation | Implemented, partially verified | `GoToPageSheet`, top-bar page label | Compile | Not UI-tested |
| Document outline / TOC | Implemented, partially verified | `PdfiumEngine.outline`, `OutlineSheet` | Compile | Deep outline capped at depth 12 / 2000 items |
| Internal and external hyperlinks | Implemented, partially verified | `PdfiumEngine.links`, `ReaderPageView.linkAt`, confirmation dialog | Compile | Only schemes `http/https/mailto/tel` allowed; loaded lazily for current ±1 page |
| Text selection and copying | Implemented, partially verified | Overlay text-select gesture, `PdfiumEngine.textSelection/charIndexAt`, `TextSelectionBar` | Search normalization tested separately | PDFium text-rect coordinates unverified on device |
| Text search + result navigation + highlighting | Implemented, partially verified | `ReaderViewModel.runSearch`, `SearchSheet`, `ReaderPageView.setSearchHighlight` | Normalization/findAll tests on JVM | Highlight rects rely on PDFium range rects; no in-document next/prev overlay after closing sheet |
| Bookmark management | Implemented, partially verified | `StudyRepository.toggleBookmark`, reader/Study UI | Compile | Bookmark labels editable only as part of study note flow? (labels default empty) — minor |
| Last-reading-position restoration | Implemented, partially verified | `ReaderPageView` attach/fraction anchor, `saveProgress` | Layout scroll tests | Fraction at 30% viewport anchor; exact pixel restoration not guaranteed |
| Reading progress | Implemented, partially verified | `DocumentRepository.saveProgress`, badges/bars | Compile | Debounced 650 ms; process kill before debounce could lose last viewport by <1 s |
| Recent documents | Implemented, partially verified | `DocumentRepository.observeRecent`, `LibraryScreen` | Compile | Max 100 |
| Document metadata / info panel | Implemented, partially verified | `PdfiumEngine.metadata`, `DocumentDetailsSheet` | Compile | Info panel shows summary fields, not full XMP/custom metadata |
| Full-screen / hide controls | Implemented, partially verified | Immersive insets effect in `ReaderScreen` | Compile | Not device-tested |
| Keep screen awake / lock orientation / transitions | Implemented, partially verified | Window flags/requestedOrientation; `PageTransition` | Compile | Lock uses current orientation; FADE style not offered (Instant/Smooth) |
| Light, dark, sepia, custom backgrounds + brightness | Implemented, partially verified | `DisplaySheet`, `readingBackgroundColor`, brightness window override | Color mapping in code | Pages stay white (authentic PDF); theme affects backdrop/readability, not page inversion |
| Page cropping/margin trim for display | Not implemented in reader | — | — | Crop exists in Page Studio export only |
| Automatic recognition of unusually large pages | Implemented, partially verified | `PageRenderManager` pixel budgets/quantization | Compile | Handled generically through budgets, no special UI notice |
| Mixed page sizes/orientations | Implemented and verified (layout) | `ReaderLayoutEngine` uses per-page sizes | `ReaderLayoutTest` | Not visually tested with a real mixed PDF |
| Accurate zoom anchoring | Implemented, partially verified | `ReaderPageView.setZoomAnchored` uses `PageCoordinateMapper` | Mapper round-trip tests | Pinch behavior unverified |
| Large-document safeguards | Implemented, partially verified | Page cap 20k, file cap 2 GB, bounded caches, search caps | Limits in code | Not stress-tested on device |

## B. Annotation and drawing studio

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| 1. Ballpoint pen | Implemented, partially verified | `Tool.BALLPOINT`, `AnnotationCanvasRenderer` | Presets/codec tests; visual output untested | — |
| 2. Fine pen | Implemented, partially verified | `Tool.FINE_PEN` | Same | — |
| 3. Pencil | Implemented, partially verified | Grainy deterministic double-pass | Same | — |
| 4. Ink pen | Implemented, partially verified | Pressure/taper wet stroke | Same | — |
| 5. Brush | Implemented, partially verified | Variable-width tapered stroke | Same | — |
| 6. Marker | Implemented, partially verified | Wide translucent capped stroke | Same | — |
| 6a. Chisel marker | Implemented, partially verified | `Tool.CHISEL_MARKER` → `BrushKind.MARKER`, smooth, width 4–56 pt, 8/16/26/40 presets | Default/type/range tested in `ColorPaletteTest` + `ToolStylePolicyTest` loop | Renderer reuse; visual angle unverified on device |
| 6b. Calligraphy pen | Implemented, partially verified | `Tool.CALLIGRAPHY_PEN` → `BrushKind.INK_PEN`, wet texture, 0.5–18 pt | Same | Tilt is stored but not used for chisel angle rendering |
| 6c. Soft brush | Implemented, partially verified | `Tool.SOFT_BRUSH` → `BrushKind.BRUSH`, textured/tapered, 2–80 pt | Same | — |
| 6d. Charcoal | Implemented, partially verified | `Tool.CHARCOAL` → `BrushKind.PENCIL`, grainy, 1–24 pt | Same | — |
| 7. Highlighter | Implemented, partially verified | Layered translucent stroke | Same | — |
| 8. Text-aware highlighter | Implemented, partially verified | `HIGHLIGHTER_TEXT` selects PDF text, creates rect highlight | Rect geometry tested; PDFium text index path unverified | Text rect accuracy depends on PDF text layer |
| 9. Freeform highlighter | Implemented, partially verified | `HIGHLIGHT_FREEFORM` | Same | — |
| 9a. Pastel highlighter | Implemented, partially verified | `Tool.PASTEL_HIGHLIGHTER` → `HIGHLIGHT_FREEFORM`, `BrushKind.HIGHLIGHTER`, highlighter palette | Type/default/palette/range tested; overlay mapping fixed in review | Visual output unverified on device |
| 10. Spray paint | Implemented, partially verified | Deterministic seeded dot spray, stored as polyline+seed | Codec round-trip test; reproducibility by design | Dot count tied to sampled points |
| 11. Eraser (stroke) | Implemented, partially verified | `onEraseAt(pixelEraser=false)` topmost unlocked hit | Hit-test tests | One undo entry per move-step erase hit |
| 12. Pixel-style eraser | Implemented, partially verified | `AnnotationGeometry.erasePixel` splits strokes | Unit test covers split/no-op/full removal | Operates on vector input points, not bitmap pixels; non-stroke objects removed whole |
| 13. Line | Implemented, partially verified | Shape tool + renderer | Codec/geometry tests | — |
| 14. Arrow | Implemented, partially verified | Line + filled arrowhead | Same | — |
| 15. Rectangle | Implemented, partially verified | Boxed object | Geometry tests | — |
| 16. Rounded rectangle | Implemented, partially verified | Rounded corners renderer | Same | — |
| 17. Circle | Implemented, partially verified | Square-constrained drag, circle renderer | Same | — |
| 18. Ellipse | Implemented, partially verified | Oval renderer | Same | — |
| 19. Triangle | Implemented, partially verified | Three-point renderer | Same | — |
| 20. Polygon | Implemented, partially verified | Tap-to-add vertices, double-tap/close-to-finish; closed straight-edge path | Compile; geometry generic | No vertex editing after creation; cancel by switching tool/mode |
| 21. Freeform shape | Implemented, partially verified | Closed smoothed freehand shape | Compile | — |
| 22. Ruler | Implemented, partially verified | Straight line tool mapped to `LINE` | Layout tests | No on-screen ruler markings/guide; behaves as straight edge |
| 23. Sticky note | Implemented, partially verified | Tap places/edits note, Canvas rendering | Compile | Text beyond 12 lines truncated in rendering |
| 24. Text box | Implemented, partially verified | Drag/default box + text dialog, wrapping renderer | Compile | Persian/Arabic shaping relies on Android Canvas text; rendering unverified |
| 25. Handwritten text (recognition/conversion) | Not implemented | — | — | No handwriting recognition engine; not shown in toolbar |
| 26. Image insertion | Implemented, partially verified | `GetContent` picker → sampled bytes → movable/resizable IMAGE | Compile | Oversized images sampled to ≤1600 px |
| 27. Signature tool | Implemented, partially verified | `SignaturePad` vector capture → PNG → SIGNATURE annotation; saved locally; confirm enabled only after a multi-point stroke, cancel-safe | Compile | A handwritten signature is not a cryptographic digital signature |
| 28. Stamp tool | Implemented, partially verified | Tap → text dialog → bordered double-line stamp; font-size primary control with presets honored on creation | `ToolStylePolicyTest`; compile | Flattened on export |
| 29. Temporary laser pointer | Implemented, partially verified | `PRESENTATION` mode; fades after 650 ms; never persisted | Compile | — |
| Custom colors, hex picker, RGB mixer, opacity, thickness | Implemented, partially verified | `StyleSheet` palette grid/Auto color/hex/RGB mixer, `Formats.parseHex`, `ColorPalette.opaque`; opacity remains `AnnotationStyle.alpha` | `ColorPaletteTest` (opaque normalization/auto-color), `StyleSheetColorTest` (swatch click, hex normalization, apply-only-on-tap, Auto callback) | RGB mixer and palette scrolling not exercised on touch hardware |
| Presets / favorite / recent colors | Implemented, partially verified | `AnnotationPresets` (23 pen + 12 highlighter curated swatches, 12 defaults), favorites up to 24, recents up to 16, persisted per install | `ColorPaletteTest`; `StyleSheetColorTest`; `ToolStylePolicyTest` favorites/recents | Color names localized in English/Persian |
| One-tap text highlight colors & Save snippet | Implemented, partially verified | `TextSelectionBar` highlighter swatches → `highlightTextSelection(color)`; Save snippet → `StudyRepository.addSnippet` | Compile; pure colour/study helpers tested | Text selection coordinates depend on PDFium text rects; not device-tested |
| Pressure sensitivity and stylus tilt | Implemented, partially verified | MotionEvent pressure/AXIS_TILT captured per point; renderer variable width | Codec preserves pressure/tilt | Tilt captured/stored; width uses pressure, tilt not used for chisel angle rendering |
| Brush textures and smoothing | Implemented, partially verified | `BrushTexture`, `smoothPoints`, per-brush renderers | Codec tests | Smoothing strength configurable in Style sheet for key brushes |
| Line stabilization | Implemented, partially verified | Input-space smoothing + midpoint smoothing | Compile | No separate lag/stabilizer control beyond smoothing |
| Stylus detection / finger drawing / stylus-only | Implemented, partially verified | `AnnotationOverlayView.handleActiveMode` toolType checks | Compile | Stylus hardware unavailable here |
| Palm rejection | Implemented, partially verified | Finger ignored for 2.2 s after stylus or when stylus-only enabled; extra pointers ignored | Compile | Configurable fallback only; hardware-level rejection not promised |
| Stylus eraser button | Implemented, partially verified | `TOOL_TYPE_ERASER` temporarily erases strokes in drawing mode | Compile | Unverified |
| Pointer classification, cancellation, multi-input | Implemented, partially verified | Active pointer ID, ACTION_CANCEL cleanup, historical samples | Compile | Unverified on hardware |
| Low-latency preview / writing | Implemented, partially verified | Incremental live-stroke `Path` (O(1) per point), unbuffered dispatch, cached pressure ribbons/pencil/text layouts, fast transient previews and throttled draft snapshots | Compile; pure zoom/tile tests; no device latency measurement | No front-buffered/predicted Ink pipeline; real stylus latency unverified on hardware |
| Select single/multiple/lasso | Implemented and verified (geometry), partially verified (UI) | `AnnotationGeometry.lassoSelect/rectSelect`, overlay gestures, VM selection | Geometry tests for lasso/rect | Selection is per page |
| Move / resize / rotate | Implemented and verified (geometry), partially verified (UI) | `AnnotationGeometry.translate/resize/rotate`, overlay handles + VM | Unit tests for clamping, mapping, rotation, lock | Resize handle disabled for pre-rotated boxed objects; use rotate handle |
| Duplicate / copy / paste | Implemented, partially verified | `ReaderViewModel.duplicateSelected/copy/paste` | Compile | Copies use in-memory clipboard only; 10–12 pt offset, clamped |
| Change color/thickness/opacity after creation | Implemented, partially verified | Selection `StyleSheet` → `applyStyleToSelection` | Compile | Font size editable only for text-only selections |
| Delete / lock / z-order | Implemented, partially verified | VM operations + `AnnotationDocument.applyChange` | History tests | Z-order uses integer reindexing; no layer panel |
| Group / ungroup | Implemented, partially verified | `groupId` + group expansion on selection | Compile | Grouping limited to current selection; no group-level transform UI beyond selection |
| Undo / redo / action history | Implemented and verified (core), partially verified (UI) | `AnnotationDocument` command stack, reader toolbar | `AnnotationDocumentTest` (undo/redo/limits/budget/replace) | History is in-memory per open document; not persisted across process death (drafts restore state, not undo history) |
| Crash-safe restoration of incomplete edits | Implemented and verified (codec), partially verified (end-to-end) | `AnnotationDraftCodec`, `DraftStore`, `ReaderViewModel` draft loop/flush, `AnnotationStore.diffSnapshot` | Draft codec round-trip/corruption tests | Process-kill recovery not exercised on device |
| Reading mode | Implemented, partially verified | `AnnotationMode.READING` | Compile | — |
| Drawing mode | Implemented, partially verified | Contextual `DrawingDock` | Compile | — |
| Selection/editing mode | Implemented, partially verified | `AnnotationMode.SELECTION` dock with object editing actions | Compile | Enum `EDIT` exists and is handled like selection, but no separate visible Edit mode button; editing is done inside Selection |
| Text editing mode | Implemented, partially verified | Reading → Text selection toggle + text-aware highlighter | Compile | Text selection limited to embedded PDF text; OCR text selection not overlaid |
| Presentation pointer mode | Implemented, partially verified | `AnnotationMode.PRESENTATION`, `PresentationBar` | Compile | — |
| Contextual toolbar changes by mode | Implemented, partially verified | ReaderScreen dock switching | Compile | — |

## C. Study workspace

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Personal notes linked to documents | Implemented, partially verified | `notes` table, `StudyRepository`, reader/study dialogs | Compile | — |
| Page-specific notes | Implemented, partially verified | `NoteEntity.pageIndex` | Compile | — |
| Chapter notes where structure allows | Implemented, partially verified | free-text `chapter` field in notes | Compile | No automatic outline-to-chapter mapping |
| Highlight collections | Implemented, partially verified | Study dashboard filters Annotation highlighter summaries | Compile | “Collections” here means highlight lists/tags, not separately named highlight albums |
| Important-page collections | Implemented, partially verified | `BookmarkKind.IMPORTANT_PAGE` | Compile | — |
| Bookmarks | Implemented, partially verified | `bookmarks`, reader toggle, study sheet/dashboard | Compile | — |
| Extracted text snippets | Implemented, partially verified | `text_snippets`, repository, restore; reader “Save snippet” action + Study Snippets tab with copy/delete and source/page/date | `StudyToolsTest` filter coverage; compile | Snippet extraction depends on embedded PDF text selection; not device-tested |
| Notes, flashcards, snippets and highlights search | Implemented and verified (filter logic), partially verified (UI) | Study dashboard search field filters each tab via pure `StudyFilters` with live result counts and empty states | `StudyToolsTest` | Search is client-side over loaded study data; not device-UI tested |
| Per-document study scope | Implemented and verified (filter logic), partially verified (UI) | Document chip row on Study tabs; `StudyFilters.*(documentId)`; review queue/summary practice respect scope | `StudyToolsTest` document scoping; compile | Not device-UI tested |
| Flashcard CSV export | Implemented and verified (formatting), partially verified (Android share) | `FlashcardCsvExport` RFC-4180 escaping + Study top-bar share menu (`text/csv`) | `StudyToolsTest` CSV escaping; compile | Requires share target app |
| Study statistics (today time, streak, active days) | Implemented and verified (pure calculation), partially verified (UI) | `StudyCalculator` computes total/today/active days/streak including active sessions crossing midnight; Overview/History display stats | `StudyToolsTest` | Depends on session records saved while reading; device time-zone/day-rollover edge verification pending |
| Custom tags | Implemented, partially verified | tags on documents, notes, flashcards | Compile | Tag filtering in library; no tag manager |
| Study folders | Implemented, partially verified | Collections used for document grouping; study dashboard lists all | Compile | No separate study-folder hierarchy |
| Reading progress | Implemented, partially verified | Library/recent/Study overview | Compile | — |
| Study session tracking/history | Implemented, partially verified | start/checkpoint(30s)/end sessions, History tab | Compile | Crash leaves last session with null endedAt and duration at last checkpoint |
| Quick access to important sections | Implemented, partially verified | Study overview important pages, bookmarks jump-to-page | Compile | — |
| Flashcards from selected text | Implemented, partially verified | TextSelectionBar → FlashcardDialog → repository | Scheduler tested on JVM | — |
| Manual flashcards | Implemented, partially verified | Study dashboard add/edit dialog | Scheduler tested; UI compile | — |
| Flashcard review | Implemented and verified (scheduler), partially verified (UI) | SM-2-lite `FlashcardScheduler`, `ReviewCard` | `FlashcardSchedulerTest` | No deck-level filtering |
| Text-to-speech + reading speed | Implemented, partially verified | Android `TextToSpeech`, `ttsRate` slider, Read aloud/stop; early taps queued until engine init; failures surfaced | Compile | Depends on device TTS engine/language availability |
| Dictionary via Android intents | Implemented, partially verified | `ACTION_PROCESS_TEXT` chooser | Compile | Requires installed text-action/dictionary app |
| Dedicated Study Dashboard | Implemented, partially verified | `StudyDashboardScreen` | Compile | — |
| Daily study goal | Implemented and verified (calculation), partially verified (UI) | `AppPreferences.dailyGoalMinutes`, `StudyCalculator.dailyGoalProgress/remainingGoalMinutes`, overview progress card + edit dialog | `StudyToolsTest` (progress, remaining, invalid-goal fallback, rounding) | Time/day tracking depends on study session data; not device-UI tested |
| Share study summary | Implemented and verified (formatting), partially verified (Android share) | `StudyExport.buildMarkdown` + Study top-bar share action (`ACTION_SEND text/plain`) | `StudyToolsTest` (sections, empty state, fallbacks, multiline snippets) | Requires a share target app; nothing sent unless user chooses one |
| Source page deep-links from Study | Implemented, partially verified | Notes/flashcards/snippets/highlights/important pages/reading-progress open `reader/{docId}?page=N`; `ReaderViewModel` initialPage + session prefetch | Compile | Not device-UI tested |
| Again-requeue review loop + summary + due filter | Implemented, partially verified | Again appends card later in session (bounded), Review complete card with counts/actions, All/Due now chips | Compile | Not device-UI tested |
| 14-day study activity chart | Implemented and verified (calculation), partially verified (UI) | `StudyCalculator.recentActivity` + animated `ActivityCard` | `StudyToolsTest` (bucketing, midnight split, clamping) | — |
| No accounts/points/online services | Implemented and verified by inspection | No accounts, online leaderboards or cloud sync; local study streak statistic only; no INTERNET permission | Manifest/code inspection | — |

## D. PDF document editing studio

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Merge / insert pages from other PDFs | Implemented, partially verified | `PagePlanEditor.insert`, `ExternalPdfPage`, `rewritePages`, `inspectExternalPdf` | `PagePlanEditorTest` | Password-protected external PDFs rejected; external grants may be transient |
| Split / extract selected pages | Implemented, partially verified | `PagePlanEditor.extract`, “Export selected pages” | `PagePlanEditorTest` | Uses selection, no arbitrary page-range syntax |
| Delete pages | Implemented and verified (plan), partially verified (export) | `PagePlanEditor.remove` | Unit test keeps ≥1 page | — |
| Reorder pages | Implemented and verified (plan), partially verified (UI/export) | `moveSelected`, `PagePlanEditor.move` | Unit test | Move-left/right controls only (no drag reorder) |
| Duplicate pages | Implemented and verified (plan) | `PagePlanEditor.duplicate` | Unit test | — |
| Rotate pages | Implemented and verified (plan)/math | `PagePlanEditor.rotate`, `PageTransformMath` | Unit tests for wrap + overlay/crop transforms | — |
| Replace pages | Implemented and verified (plan) | `PagePlanEditor.replace` | Unit test | UI expresses replace via delete + insert |
| Insert blank pages + custom dimensions | Implemented, partially verified | `BlankPageSource`, `BlankPageDialog` | Plan test | A4/Letter/A5/Square presets + custom |
| Insert pages from another PDF | Implemented, partially verified | SAF picker + `inspectExternalPdf` + `ExternalPdfDialog` | Compile | — |
| Insert images as pages | Implemented, partially verified | `OpenMultipleDocuments` → `ImagePageSource` → PDFBox image page | Compile | Images fitted to A4 with 18 pt margin |
| Crop pages / set page dimensions | Implemented and verified (math), partially verified (export) | `CropDialog`, `PageTransformMath.croppedRawRect` | Unit tests for all rotations | Margin sliders 0–40%; no arbitrary coordinate crop preview |
| Rearrange/export selected pages | Implemented, partially verified | Selection + move + export-selected | Plan tests | — |
| Add page numbers | Implemented, partially verified | `OverlayBitmapRenderer` footer “Page {page} of {pages}” | Formatter tests | Flattened image overlay |
| Add headers / footers | Implemented, partially verified | Overlay specs with tokens `{page} {pages} {title} {date}` | Formatter tests | Left/center/right anchors via presets (header left, footer center) |
| Add watermarks | Implemented, partially verified | Diagonal flattened text overlay | Formatter tests | Text only |
| Add images / text overlays / signatures | Implemented via annotations and flattened export | Reader annotations → flattened PDF | Codec/geometry tests | Not native PDF annotation objects |
| Edit document metadata | Implemented, partially verified | `updateMetadata`, Metadata & security screen | Compile | XMP not edited, only Info dictionary |
| Extract images | Implemented, partially verified | `extractImages` recursive top-level page XObjects → ZIP | Compile | Only page-level image XObjects (not nested Form XObject images); capped 500 images |
| Extract text | Implemented, partially verified | `extractText` per page + OCR fallback | Compile | Layout approximations from PDFBox |
| Compress PDFs | Implemented, partially verified | `RasterExportManager.compress`, `ConvertScreen` | Minimal PDF writer tested on JVM | Rasterized image-only output; may increase size for text PDFs (size shown after export) |
| Convert images to PDF | Implemented, partially verified | `imagesToPdf`, `ImagesToPdfScreen` | Image PDF structure via writer tests | JPEG recompression quality 90, A4 fit |
| Optimize PDF output | Not implemented (beyond rasterized compression) | — | — | No object-stream/font subset optimizer |
| AcroForms display | In progress | `inspectForms` lists fields linked to page numbers; PDF page rendering does not render an interactive form overlay | Compile | Fields are filled via a native Compose form list, not in-place on the page |
| Edit AcroForm text, checkboxes, radio, dropdowns, lists | Implemented, partially verified | `PdfDocumentEditor.inspectForms/fillForm`, `FormsScreen` | Compile | Complex XFA forms unsupported; field appearance generation delegated to PDFBox |
| Save filled forms / export completed forms | Implemented, partially verified | `fillForm` save or flatten | Compile | Flatten may fail on unsupported appearances → explicit error |
| Open password-protected PDFs | Implemented, partially verified | Engine and editor password flows; `PasswordPromptDialog` | Compile | PDFBox user-password-only permission restrictions may block saving; errors surfaced |
| Save password-protected copies / encrypt exports | Implemented, partially verified | `PdfEncryptionSpec`, `StandardProtectionPolicy` AES-256 | Compile | Requires non-empty user+owner passwords; unverified with third-party readers |
| Request correct credentials / invalid password safety | Implemented, partially verified | Typed password error mapping; masked fields; no logging | Compile | — |
| Genuine irreversible redaction | Implemented, partially verified | `RedactionScreen`, `RasterExportManager.redact`, `MinimalPdfWriter` | Transform math + writer verified on JVM | Whole document rasterized image-only; vector/text/forms/links intentionally absent |
| Distinguish masking vs redaction | Implemented, partially verified | Confirmation and warning dialogs; redaction banner | Compile | — |
| Handwritten signature as drawing object | Implemented, partially verified | `SignaturePad` → SIGNATURE annotation → flattened/raster export | Compile | Explicitly not cryptographic |
| Cryptographic digital signatures (signing) | Not implemented | — | — | Never claimed; signature fields detected and warned |
| Preserve existing digital signature information | Implemented, partially verified (detection/warning) | PDFBox signature-field detection; warnings in forms and flatten flows | Compile | Any modified export invalidates signatures; original file stays untouched |
| Original source never modified | Implemented by design | All exports write via `ExportRepository.writeViaTemp`; SAF `CreateDocument`; managed copy discard deletes only private copy | Code inspection; FileUtils atomic writer | No in-place saving anywhere |

## E. OCR and scanned documents

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Detect image-only PDFs / scanned pages | In progress | OCR screen is user-driven; pages with empty embedded text can be identified by extraction, but no automatic scan detection/notification | — | User chooses page range |
| Recognize pages offline | Implemented, partially verified | `TesseractOcrEngine`, `OcrViewModel` | Bundled tessdata verified present; compile | No hardware OCR run; quality unverified |
| Extract/search/copy OCR text | Implemented, partially verified | `ocr_pages` table, `StudyRepository.searchOcr`, reader search includes OCR, OCR panel text | Compile | OCR text selection over page not implemented; results panel text is not directly copyable? (System text selection not enabled) — use search result/text export |
| Searchable PDF copies | Implemented, partially verified | `SearchablePdfBuilder`, `ExportRepository.exportSearchable` | Compile | Approximate alignment; skipped unencodable words reported in warnings |
| Selected pages vs whole document | Implemented, partially verified | Page start/end fields (defaults 1..pageCount) | Compile | No page-chip selector |
| Progress, pause/resume, cancel | Implemented, partially verified | `LinearProgressIndicator`, pause between pages, cancel flag | Compile | Pause/cancel take effect at page boundaries; Tesseract single-page call is not pre-empted |
| Language packages / lazy loading | Implemented, partially verified | Five bundled `tessdata_fast` models copied lazily to `filesDir/tesseract/tessdata` | Assets present at build | No language download UI (all bundled) |
| Persian / English / Arabic / Japanese / Korean | Implemented, partially verified | `OcrLanguages.ALL`, tessdata assets, Noto/Droid fonts | No corpus accuracy results | **Advertised as bundled, not as accuracy-verified**; must pass corpus on device before claiming quality |
| Fully offline OCR, no mandatory remote API | Implemented and verified by inspection | No network permission; bundled engine/models | Manifest/assets | — |
| Modular engine interface | Implemented and verified (compile) | `OcrEngine` interface; `TesseractOcrEngine` implementation | — | — |
| RTL/mixed-language handling | Implemented, partially verified | Logical-order strings, Persian normalization in search, Noto Sans Arabic embedded text | Search normalization tests | Visual RTL OCR text layer in third-party viewers unverified |

## F. File library and organization

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| All documents | Implemented, partially verified | Library grid, Room flow | Compile | — |
| Recent documents | Implemented, partially verified | Recent tab/list | Compile | — |
| Favorites | Implemented, partially verified | toggle + badge + details; Library/Recent Favorites filter chip and Clear filters | Compile | No favorite-first sort order; one direction per sort |
| Collections / folders | Implemented, partially verified | Collections tab, create/edit/delete color CRUD, move docs | Compile | Single collection per document + tags; no nested folders |
| Tags | Implemented, partially verified | Add/remove tags, filter chips | Compile | — |
| Search | Implemented, partially verified | Title/author/tag search with Favorites/Reading/Unread/Finished status filters; collection filter isolation fixed | Compile | No full-text content search in library |
| Sorting | Implemented, partially verified | Recent, added, title, size, page count; available in Library and collection detail; opening a collection resets hidden filters | Compile | One direction per key |
| Converted-format badges | Implemented, partially verified | `DocumentFormats.badgeLabel` shown on Library cards and Recent rows for TXT/MD/IMG/CBZ | `DocumentFormatsTest` badge labels | — |
| Grid/list view toggle & persisted sort | Implemented, partially verified | `AppPreferences.libraryViewMode/librarySort`, `LibraryViewModel` preferences flow, `ViewModeButton`, `DocumentListRow` | Compile; sort/view logic in ViewModel | Not device-UI tested |
| Continue reading hero & cover cache | Implemented, partially verified | `ContinueReadingCard` (in-progress doc), `CoverCache` 8 MB LRU keyed by path/mtime/variant | Compile; cache logic in code | Device memory/scroll behavior not measured |
| Custom quick tools | Implemented and verified (pure config), partially verified (dock/Settings UI) | `ToolDockConfig`, `ReaderPreferences.quickTools`, Settings FlowRow editor, DrawingDock | `ToolDockConfigTest` (defaults, sanitize, cap, toggle, fallback); compile | Touch FlowRow/dock not device-tested |
| Accent themes, dynamic colour, AMOLED, reading backdrops | Implemented, partially verified | `PulpAccents`, `PulpTheme` remembered schemes, `PulpRoot` prefs, Settings appearance card, `ReadingBackdropPresets` | Compile; preference backward-compat defaults | No visual/display or contrast audit on device; dynamic colour requires Android 12+ |
| Shared tool labels / text selection Share | Implemented, partially verified | `core:ui/i18n/ToolLabels.kt`, `shareText` in reader | Compile; existing copy/selection behavior preserved | Share chooser requires an installed target app |
| File size/page count/last opened/modified/status | Implemented, partially verified | Cards, recent rows, details | Compile | — |
| Cover/thumbnail generation | Implemented, partially verified | Page-1 PDFium render → PNG | Compile | Orphaned cover cleanup only on purge |
| Document properties | Implemented, partially verified | Details sheet | Compile | — |
| Batch selection and operations | Implemented, partially verified | Long-press selection (Library + Recent), toggles in selection mode, cleared on tab switch; favorite, move, delete | Compile | No batch tag/export |
| Rename | Implemented, partially verified | Renames Pulp's title metadata only | Compile | Original filename unchanged |
| Safe deletion / recently deleted recovery | Implemented, partially verified | Soft delete → trash sheet → restore or purge | Compile | Purge deletes Pulp-owned payloads; external reference never touched |
| Recovery of recently deleted Pulp data | Implemented, partially verified | Trash restore; internal snapshots cover accidental purge after snapshot | Compile | No automatic snapshot before every purge; manual/trash restore is main path |
| Correct SAF usage, no unrestricted storage permission | Implemented and verified by inspection | Only SAF pickers + app-private dirs; no storage permissions in manifest | Manifest/code inspection | Provider quirks untested |
| Reference mode with persisted permission | Implemented, partially verified | `DocumentMode.REFERENCE` | Compile | Provider-dependent; error message if permission lost |
| Managed local copy mode | Implemented, partially verified | `DocumentMode.MANAGED`, atomic copy, storage pre-check | Atomic file helper in code | Huge PDFs copied only on explicit user choice |
| No silent copying of enormous PDFs | Implemented by design | Reference is default; managed copy requires explicit sheet option; disk-space check | UI/code inspection | — |
| Storage consumption visibility | Implemented, partially verified | Backup screen storage categories; details sheet mode | Compile | Per-document share not shown as chart |

## G. Persistence, autosave, recovery, backup

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Room/SQLite metadata | Implemented, partially verified | 10 tables, DAOs, schema export | Compiles with KSP; repository logic not instrumented | No migration tests yet (v1) |
| Separate large payload storage | Implemented, partially verified | `AnnotationStore` PLPA files | Codec + atomic write logic tested partly on JVM (`FileUtils` not JVM-tested) | — |
| Transactional updates / versioned payloads | Implemented, partially verified | `AnnotationStore.persist` | Code review; store tests need instrumentation | Crash-window testing on device pending |
| Checksummed data | Implemented and verified | PLPA CRC32 + SHA-256 filenames + draft CRC + backup manifest SHA-256 | Codec/backup tests | — |
| Atomic file operations | Implemented, partially verified | `FileUtils.atomicWrite/Stream`, fsync + rename | Code inspection | Filesystem-level crash injection not run |
| Database schema versioning/migrations | In progress | Room v1, schema export configured | Build; no migration yet | No migration exists until v2; policy documented |
| Bounded background autosave queue | Implemented, partially verified | `ReaderViewModel` queue + snapshot resync | Code inspection | Not stress-tested with storage-full device |
| Completed stroke/text/note/bookmark/tool settings autosave | Implemented, partially verified | Mutation queue; DataStore debounced tool styles; bookmark/note DB writes | Compile | Bookmarks/notes IO coroutines |
| In-progress stroke draft | Implemented, partially verified | 1.2s dirty-checkpoint loop with preview snapshot | Draft codec tests | Up to 1.2 s of stroke may be lost on sudden kill |
| Page position/study progress autosave | Implemented, partially verified | 650ms debounce + flush on dispose/ON_STOP | Compile | Last sub-second move may be lost on kill |
| Save indicator (Saving/Saved/Recovered/Error) | Implemented, partially verified | `SaveIndicatorBadge`, VM state | Code inspection | — |
| Never show Saved while volatile | Implemented by design | `pendingCount` gate in persistence consumer | Code inspection | Race conditions need instrumentation/device soak |
| Crash recovery from process death/kill/restart | Implemented, partially verified | Draft load on open + diff resync | Draft codec verified | Not exercised by actual process-kill tests |
| Recovery from interrupted export/backup | Implemented by design | Temp file built/verified then copied; valid backup never overwritten; restore uses temp/zip verification | Verifier/crypto tests | SAF destination partial write on interruption cannot be made atomic by Android; source/original unaffected |
| Storage exhaustion handling | Implemented, partially verified | Free-space precheck for managed copy; IO errors surface as Save ERROR / import/export failures; error dialogs | Code inspection | Device storage-full fault injection not run |
| Interrupted DB writes | Implemented by design | WAL + Room transactions; payload commit ordering | Code inspection | Fault injection not run |
| Manual backup to user folder | Implemented, partially verified | `BackupScreen`, `writeManualBackupToUri` | Backup verifier/crypto tests on JVM | SAF copy path untested on device |
| Backup verification | Implemented and verified (algorithm) | `BackupVerifier` + streaming `BackupManager.verifyZip` | `BackupFormatTest` for byte verifier; streaming path compile | Streaming path shares logic but lacks JVM test |
| Restore preview, selective and full restoration | Implemented, partially verified | `RestorePreviewSheet`, `restorePackage` | Compile | Not device-tested |
| Duplicate detection | Implemented, partially verified | Document hash/URI dedupe on import; restore upserts by ID | Code inspection | Hash skipped for files >256 MB |
| Versioned backup format + integrity | Implemented and verified | `BackupManifest.formatVersion=1`, entries SHA-256/size | `BackupFormatTest` | No forward migration yet |
| Safe incomplete backup handling | Implemented, partially verified | Temp ZIP + verify before publish; verifier rejects truncation/missing/checksum | Crypto tests cover truncation; verifier tests cover missing/corrupt | — |
| Retention policy | Implemented, partially verified | 1–20 snapshots pruned after each snapshot | Compile | External folder files are not auto-pruned (user-owned folder) |
| Storage usage visibility | Implemented, partially verified | Categories + total in Backup screen | Compile | Excludes external backups and cache |
| Internal vs local package vs exported PDF distinction | Implemented, partially verified | Separate UI sections/explanations; package extension `.pulpbackup` | Compile | — |
| Optional backup encryption | Implemented and verified (crypto), partially verified (flow) | `BackupCrypto` PBKDF2-HMAC-SHA256 + AES-256-GCM | `BackupFormatTest`: round-trip, wrong passphrase, tamper, header tamper, streaming | No independent third-party crypto audit; standard JCA primitives only |
| Automatic scheduled local backups | Implemented, partially verified | WorkManager `BackupWorker`, constraints, SAF folder copy | Compile | External scheduled backups skipped when auto encryption enabled |
| Disable Android cloud backup/device transfer | Implemented and verified by inspection | Manifest + `data_extraction_rules.xml` excludes all domains | File inspection | OEM-specific transfer tools may still allow manual copy; Pulp itself uploads nothing |

## H. UI/UX, accessibility, localization

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Professional visual design system | Implemented, partially verified | `PulpTheme`, tokens, components, icon family, launcher/splash | Compile | Not visually reviewed on a display |
| Compose navigation + custom PDF surface | Implemented, partially verified | `PulpNavigation`, two custom Views | Compile | Not UI-tested |
| Calm reader chrome / contextual docks | Implemented, partially verified | `ReaderTopBar`, `ReaderDock`, `DrawingDock`, `SelectionDock`, bars; non-consuming `blockCanvasTouchThrough()` hit-test blocker restores all chrome controls | Robolectric/Compose `ReaderTouchOwnershipTest` (4 tests) covers button clicks, blank-chrome hit blocking and view fall-through; compile | Full reader UI still needs a physical-device pass (alpha.1 regression was user-reported on hardware) |
| RTL layout, Persian UI | Implemented, partially verified | `LocalLayoutDirection`, `LocaleSupport`, `PersianStrings` | 75+ missing literal keys, tool picker/category copy and common messages translated; LTR isolation for hex; auto-mirrored directional icons; locale-aware dates | Some ViewModel/error/dynamic strings still English; no RTL device screenshot pass |
| English interface | Implemented, partially verified | Source strings | Compile | — |
| Persian text shaping | Implemented, partially verified | Android Canvas/Compose text stacks; Noto Sans Arabic PDF text layer | Compile | Not visually verified |
| Accessibility / TalkBack / content descriptions | Implemented, partially verified | Content descriptions on icon buttons, 48dp targets, semantic labels | Compile | No TalkBack/accessibility scanner run; some custom views lack per-element virtual nodes |
| Font scaling | Implemented, partially verified | `sp` typography, Compose defaults | Compile | Custom Canvas annotation text scales with page, not system font scale (expected for PDFs) |
| High-contrast usability | Implemented, partially verified | Material 3 light/dark schemes | Compile | Not contrast-audited with tools |
| No placeholder charts/inactive fake buttons/demo data | Implemented by design | UI only exposes wired actions; OCR export option disabled with explanation until OCR exists | Code inspection | — |
| Motion & lively UI | Implemented, partially verified | Floating animated nav bar, spring press cards, pulse skeletons, navigation fade/scale, animated stats/progress/goal ring/activity chart | Compile | Device frame smoothness/latency unverified |
| Fast document opening | Implemented, partially verified | Prefetch session on tap with expiry/cancel cleanup, annotation+draft IO overlapped with PDFium open, lazy TTS binding, early title loading skeleton | Compile + unit tests for plan-independent logic | Real-device open timings not measured |

## I. Performance, testing, CI, release

| Capability | Status | Implementation | Test coverage / evidence | Known limitations |
|---|---|---|---|---|
| Tile rendering / LOD / cache eviction | Implemented and verified (pure policy), partially verified on Android | `PageRenderPolicy`, `PageRenderManager`, `ReaderPageView` | `PageRenderPolicyTest`, `LargeDocumentLayoutTest`: fallback resolution, full clip/rotation/generation keys, tile coverage across zoom/rotation, bounded buckets; app compile | PDFium native tile visual verification on device not run |
| Memory-aware caches and trim callbacks | Implemented, partially verified | `PageRenderManager` split page/tile byte budgets, adaptive tile ladder, descending `onTrimMemory` handling | Compile + policy tests | Low-memory Android runs not executed |
| Cancellation of unused render jobs | Implemented and verified (policy) | `commitActive` cancels stale keys; identity-checked job cleanup; generation/released/session guards; native cancellation checks | Compile + policy/directory tests | Native cooperative cancellation timing not measured on device |
| Brush/tool configuration and per-tool styles | Implemented and verified (pure policy), partially verified UI | `ToolStylePolicy`, `ToolSessionState`, `StyleSheet` live preview/presets/Done, drawing dock size pill & tool picker, persisted last tool | `ToolStylePolicyTest`; compile | Touch/sheet interactions not device-tested |
| Draw-after-zoom coordinate mapping + zoomed navigation | Implemented and verified (math), partially verified UI | `ViewportMath`, `PageCoordinateMapper`, `PdfPageDisplayTransform`, overlay invalidation + two-finger nav arbitration | `ViewportMathTest`, `ReaderLayoutTest`, `PdfPageDisplayTransformTest`, `AnnotationRegressionTest`; compile | Multi-touch/stylus hardware test still required |
| Rendering blank-page protection | Implemented and verified (policy) | LOD fallback resolution, preview/full/tile caching, failure backoff | `PageRenderPolicyTest`, `LargeDocumentLayoutTest`; compile | Device rapid-pinch visual test still required |
| Crash-recovery draft merge + backup restore safety | Implemented and verified (pure merge policy), partially verified Android paths | `AnnotationRecovery`, `DraftStore` mutex/unique temp/cap/quarantine, queue rewrite, `BackupManager` staging+safety snapshot+manifest-only restore | `AnnotationRecoveryTest`, codec/crypto/backup format tests; app compile | Room/SAF restore fault-injection on device not run yet |
| Event-driven architecture, no polling loops | Implemented by design | Flow/state + delayed loops only for draft/study checkpoints | Code inspection | 1.2s draft check exits immediately unless dirty |
| JVM unit tests | Implemented and verified | `core/common/src/test` | **174 tests, 0 failures** (see TEST_PLAN; includes office parsers, page color filters, study scope/CSV) | Does not cover Android classes directly |
| Robolectric/Compose UI tests | Implemented and verified (partial) | `ReaderTouchOwnershipTest.kt`, `StyleSheetColorTest.kt`, `SearchSheetInputTest.kt` | **8 tests, 0 failures**; touch ownership 4 + colour sheet 3 + immediate local search typing 1 | Runs on JVM; no device frame/gesture latency coverage |
| Instrumented/UI tests on device | In progress | Android test dependencies declared; no device-executed suite yet | — | CI has no emulator in this alpha |
| Stress/resilience tests | In progress | Designs exist (queue bounds, caps, atomic writes); no automated fault-injection suite | — | Process-kill, storage-full, OOM on device not run |
| Test corpus | Implemented, partially verified | `testing/corpus` synthetic generator & fixtures | See TEST_PLAN | Not run through Android engines yet |
| Host benchmarks | Implemented and verified | `BENCHMARKS.md` host harness | Actual results recorded | Not device benchmarks |
| Macrobenchmark / Baseline Profiles | Not implemented | — | — | Planned after device CI exists |
| GitHub Actions CI (test/lint/build/artifacts) | Implemented and verified | `.github/workflows/ci.yml` runs core JVM tests **and** feature reader Robolectric/Compose tests, Lint and builds | Alpha.3 branch PR CI results recorded in CHANGELOG/README after completion; alpha.2 PR CI run `50450130647` and Release run `50451146893` passed (136 JVM + 4 Robolectric tests then) | No emulator instrumentation in CI |
| Tagged GitHub Releases (APK/AAB/checksums) | Implemented and verified | `.github/workflows/release.yml`, release `v0.2.0-alpha.1` | Run `50412227816` success; published `pulp-0.2.0-alpha.1.apk` (81,743,819 B; V2 signed, zipalign OK), `.aab` 56,599,832 B (`jar verified.`), `-debug.apk` 91,111,520 B, `SHA256SUMS.txt`; downloaded assets re-verified locally (`sha256sum -c` OK) | Release not hardware-tested |
| PULP 2.0 release assets (`v0.2.0-alpha.1`) | Implemented and verified | Tag `v0.2.0-alpha.1` at `3edd410`; Release workflow + CI | CI `50412196342` success; Release `50412227816` success; APK package `dev.pumpkinlabs.pulp` versionCode 3 versionName `0.2.0-alpha.1`; cert SHA-256 `b9302554…a0ade`; SHA-256 `18cea6189f46db3f6b5beea42ecca7e980ce250a5a07fa5858997beb4e800786`; no INTERNET | Superseded by alpha.2 (dead-controls regression); no physical-device install/run performed |
| PULP 2.1 hardening release assets (`v0.2.0-alpha.2`) | Implemented and verified | Tag `v0.2.0-alpha.2` at merge commit `74166af`; Release workflow + CI | CI `50450130647` success; Release `50451146893` success; APK 81,760,199 B V2-signed/zipaligned versionCode 4/versionName `0.2.0-alpha.2`, SHA-256 `3886a819097ca6c5dea71df179f17cdb0b7da46d285eb424a8554553ff58ca32`; AAB 56,611,489 B `jar verified.` SHA-256 `68d7830b55456db2a3c42e5101b5ed7e1dd4dbd57f14c0352f180aae2b8bf932`; debug APK 91,127,904 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; hardware confirmation of control fix pending |
| PULP 2.2 colourful-study release assets (`v0.2.0-alpha.3`) | Implemented and verified | Tag `v0.2.0-alpha.3` at merge commit `a6bcd75`; PR CI `50466593003`, main CI `50468043601`, Release `50468085574` success | 156 JVM + 7 Robolectric tests pass; lint passes; APK 81,793,239 B V2-signed/zipaligned versionCode 5 SHA-256 `0524f3a9f0a1e90326c8b82fb86adf8e58d57f45e9e8fdf564c507ae9b13fff3`; AAB 56,646,223 B `jar verified.` SHA-256 `5aae90a3ff94f03bfd83eb3bf460b8bc28303a6af562acdefaf300736f868c3f`; debug APK 91,210,092 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; format conversion and new brush visuals hardware-unverified |
| PULP 3.0 personal-workspace release assets (`v0.3.0-alpha.1`) | Implemented and verified | Tag `v0.3.0-alpha.1` at merge commit `34266ac`; PR CI `50485404275`, main CI `50486317227`, Release `50486321943` success | 161 JVM + 7 Robolectric tests pass; lint passes; APK 81,842,387 B V2-signed/zipaligned versionCode 6 SHA-256 `fa1a74de1b600deef7a6c4f77ed67a7d6720cba93bfd665b653fcac7df510da8`; AAB 56,693,804 B `jar verified.` SHA-256 `141b58e47366b75f6e55c1cb0f349dab85ca70846c24e5c69f454430037b1d19`; debug APK 91,275,628 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; themes/quick-tool dock/library views/study goal UI hardware-unverified |
| PULP 4.0 ultra-performance release assets (`v0.4.0-alpha.1`) | Implemented and verified | Tag `v0.4.0-alpha.1` at merge commit `c4c6c53`; PR CI `50527527880`, main CI `50528427015`, Release `50528432128` success | 163 JVM + 8 Robolectric tests pass; lint passes; APK 81,842,387 B V2-signed/zipaligned versionCode 7 SHA-256 `9a0407b4d99f0f05e002cb84d93656ce12ea4af12bd63897a6e83f3b5b8a1534`; AAB 56,702,399 B `jar verified.` SHA-256 `88a0e7a281f2317ab38201a29a5b92a4f3b3929370c126b2d026073638a0179b`; debug APK 91,292,016 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; writing latency/zoom animation/tile sharpness need hardware confirmation |
| PULP 5.0 alive-UI release assets (`v0.5.0-alpha.1`) | Implemented and verified | Tag `v0.5.0-alpha.1` at merge commit `78b9f0f`; PR CI `50545193372`, main CI `50546245338`, Release `50546250492` success | 164 JVM + 8 Robolectric tests pass; lint passes; APK 81,891,539 B V2-signed/zipaligned versionCode 8 SHA-256 `04f8a5d34583e80f2ad0195a8aabb2dab046bb35c1862853064aac5ccdc1ae39`; AAB 56,750,453 B `jar verified.` SHA-256 `1770759adc6e9d384020ce766381ac8ad55f7897964eccefa80eb9144b381e6f`; debug APK 91,373,932 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; motion/prefetch timings/deep-link UI need hardware confirmation |
| PULP 6.0 global release assets (`v0.6.0-alpha.1`) | Implemented and verified | Tag `v0.6.0-alpha.1` at merge commit `880caf0`; PR CI `50564392204`, main CI `50565177639`, Release `50565202946` success | 174 JVM + 8 Robolectric tests pass; lint passes; APK 81,924,487 B V2-signed/zipaligned versionCode 9 SHA-256 `5bbb45a0139c3a6ce565db6483878b4b0e3c665d1bd1edf864f15bb3b7280854`; AAB 56,770,046 B `jar verified.` SHA-256 `4365055afe3cd8edd528ca413fa519155ce8e5ca4267e635ac9197d4a148c421`; debug APK 91,406,880 B; downloaded `SHA256SUMS.txt` check OK; cert `b9302554…a0ade`; no INTERNET | No physical-device install/run performed; format conversion/page filter/study scope UI hardware-unverified |
| Installable signed release artifacts | Implemented and verified | Release workflow signing + verification steps; stable signing key in repository secrets | `apksigner verify` on released APK: Verifies (V2); signer cert SHA-256 `b9302554…a0ade`; `zipalign -c 4` OK; `jarsigner -verify` on AAB OK; unsigned release APK/AAB are never published | Release keystore/passwords are intentionally not in git; they exist only in GitHub Actions secrets, so a repository owner must preserve access to them for future updates |
| Security/release documentation | Implemented and verified | README, ARCHITECTURE, PRIVACY, SECURITY, THREAT_MODEL, TEST_PLAN, etc. | Documents in repo | — |
| Real application screenshots | Not implemented | — | — | No display/device available in this environment; no fabricated screenshots |
