# Pulp v2 — Professional PDF Reader Capability Map

Status: living document (updated as stages land) · Owner: Amin · Branch: `update-v2`
Related: [02-format-matrix.md](02-format-matrix.md), [03-ui-ux-design.md](03-ui-ux-design.md),
[04-milestones.md](04-milestones.md), [`docs/update-v2/04-STAGES-AND-GATE.md`](../update-v2/04-STAGES-AND-GATE.md)

This is the checklist of what a professional, offline, Persian-first PDF reader must do, where each
capability lives in the Pulp v2 stages, and its current status. A capability is only marked
**shipped** when it has a green CI run, real emulator evidence in `docs/evidence/`, and tests.

Status legend: **shipped** (slice 1 / stage) · **stage 03** (in progress) · **planned** (stage N).

## 1. Reading & navigation

| Capability | Behaviour | Status |
|---|---|---|
| Paged reading | Horizontal pager, smooth swipe, page snap, page counter, slider jump | shipped (02) |
| Continuous scroll | Vertical continuous scroll with page cards and spacing | shipped (02) |
| Mixed modes | Toggle paged/continuous with animated layout change, remembered per document | shipped (02) |
| Page jump | Slider + page indicator; direct "go to page" input | slider shipped (02); input stage 03 |
| Zoom: pinch | Two-finger pinch anchored under the fingers, clamped 1×–5× | shipped (02, paged); continuous mode stage 03 |
| Zoom: double tap | Animated zoom to 2.4× at the tapped point, double tap again to reset | shipped (02) |
| Zoom: controls | + / − buttons, 100 %, fit width, fit page, animated zoom steps | stage 03 |
| Pan while zoomed | One-finger pan when zoomed, two-finger pan always, bounded to page edges | shipped (02, paged); continuous stage 03 |
| Zoom persistence | Zoom/offset survive page turns; reset control; per-document memory | stage 03 |
| Rotation / spread | Page rotation override, two-page spread in landscape | stage 03 |
| Table of contents | PDF outline sheet with nested items and jump | stage 03 |
| Thumbnails | Page thumbnail strip/grid with lazy render | stage 03 |
| Links | Internal page links, external links shown with confirmation (no network) | stage 08 |
| Text selection & copy | Long-press selection with handles, copy, share as text | stage 08 |
| In-document search | Full-text search with highlights and next/previous, results list | stage 08 (Rust index) |
| Bookmarks | Per-page bookmark toggle with ribbon, list, legacy 0.6 bookmarks | toggle shipped (02); list stage 03 |
| Reading progress | Continue from exact page, animated progress in library | shipped (01–02) |
| Keep screen on | Optional keep-awake while reading | stage 03 |
| Brightness | In-reader dimming overlay independent of system brightness | stage 03 |
| Screen orientation | Per-reader orientation lock option (portrait/auto) | stage 03 |
| Accessibility | Content descriptions on all controls, 48 dp targets, reduced-motion mode | 19/19 controls stage 03; audit each stage |

## 2. Annotation & markup (stage 03 — active)

| Capability | Behaviour | Status |
|---|---|---|
| Ink pens | Ballpoint, fine pen, pencil, brush, marker with distinct feel (width, pressure, taper, texture seed) | ballpoint shipped (02); full set stage 03 |
| Highlighter | Freeform highlighter stroke and text highlight (selection-based) | freeform stage 03; text highlight stage 08 |
| Shapes | Line, arrow, rectangle, rounded rectangle, ellipse, triangle | stage 03 |
| Text objects | Sticky note and text box with in-place editing, RTL text support | stage 03 |
| Pressure & velocity | Stylus pressure and speed modulate width; palm rejection while pen is active | basic pressure shipped (02); full model stage 03 |
| Smoothing | Midpoint quadratic smoothing, input filtering, tapered ends, per-segment width | stage 03 |
| Eraser | Stroke eraser (whole object) and pixel eraser (split stroke) | stroke eraser stage 03; pixel eraser stage 03 |
| Selection & edit | Tap/lasso select, move, restyle colour/width/opacity, duplicate, delete, z-order | stage 03 |
| Undo / redo | Unified command history for add, delete, move, restyle (bounded) | add/delete stage 02; unified stack stage 03 |
| Codec | PLPA v2 encode/decode in Rust, PLPA v1 legacy read, CRC32, hard caps, property tests | shipped (00); extended tests stage 03 |
| Persistence | Atomic payload write, SHA-256, Room metadata, per-page load | shipped (00–02) |
| Export / flatten | Bake annotations into a new PDF, export annotated copy (original untouched) | stage 10 |
| Signature / stamp | Draw or pick a signature, place and reuse; image stamp | stage 10 |

## 3. Themes, comfort & layout

| Capability | Behaviour | Status |
|---|---|---|
| Reading themes | Paper, Sepia, Night, AMOLED with animated background/chrome transitions | shipped (02) |
| Page filters | Normal, Night soft, Invert, Grayscale, Sepia with interpolated colour matrices | shipped (02) |
| Custom theme | User-tunable page tint, text contrast, accent | stage 12 |
| Margins / crop | Crop whitespace, margin presets, custom margins in continuous mode | stage 03 |
| Line/typography | Reflowable formats (EPUB/FB2/TXT/MD/HTML) with Persian typography controls | stage 04 |
| RTL & Persian | Full RTL mirroring, Persian digits, Noto Sans Arabic, ZWNJ-safe search normalisation | shipped (00–02) |
| App language | Persian-first and English, instant switch without restart, legacy language carried over | shipped (01–02) |

## 4. Library & organisation

| Capability | Behaviour | Status |
|---|---|---|
| Managed import | Content-first magic sniff, copy into private storage, original untouched | shipped (00–01) |
| Covers | Real rendered first-page cover, LRU cache, fallback card | shipped (01) |
| Continue reading | Hero card with animated progress and exact resume | shipped (01–02) |
| Live search | Normalised (Persian/Arabic) live filter over title/author | shipped (01–02) |
| Sort / filter / view | Recent read/added, title, progress; all/reading/favourites/finished; grid/list | shipped (01–02) |
| Favourites & delete | Heart toggle with bounce, swipe actions, soft delete + undo toast | shipped (01–02) |
| Collections & tags | User collections, tags, smart shelves | stage 09 |
| Rejection UX | Human explanation per unsupported format from Rust sniff | shipped (00–01) |
| Share / open-with | VIEW/SEND intents into Pulp; share a managed copy out | open-with shipped (01); share-out stage 03 |
| Metadata editing | Edit title/author/cover, rename | stage 10 |

## 5. Formats (beyond PDF)

| Capability | Behaviour | Status |
|---|---|---|
| PDF | Render, zoom, annotate, bookmarks, outline | stages 00–03 |
| Images | PNG/JPEG/WebP/GIF/BMP/HEIC viewer with zoom and gallery | stage 06 |
| EPUB / FB2 / MOBI / TXT / MD / HTML / RTF | Reflowable reader with images, anchors, annotation mapping | stage 04 |
| DOCX / ODT | Reflowed document view with tables and images | stage 05 |
| XLSX / ODS / CSV | Table view, frozen headers, cell inspection | stage 05 |
| PPTX / ODP | Slide deck view | stage 05 |
| CBZ / CBR / ZIP / RAR / 7z | Safe archive browser, comic reader | stage 06 |
| Audio / video / subtitles | Media player with subtitles | stage 07 |
| Code / JSON | Syntax-highlighted monospace viewer | stage 07 |
| Conversion | EPUB/DOCX → PDF with live progress and cancel (≤2 s typical) | stages 04–05 |

## 6. Study & knowledge (stage 09)

| Capability | Behaviour | Status |
|---|---|---|
| Notes | Page-anchored notes, RTL text, search across notes | stage 09 |
| Highlights list | All highlights per book with jump-to-page | stage 09 |
| Flashcards | Card creation from highlights, spaced repetition scheduling | stage 09 |
| Study sessions | Timers, goals, streaks, per-book statistics | stage 09 |
| Export | CSV / Markdown export of notes and highlights | stage 09 |

## 7. Studio & data safety (stages 10–11)

| Capability | Behaviour | Status |
|---|---|---|
| Page operations | Reorder, rotate, delete, extract, merge PDFs | stage 10 |
| Forms & metadata | Fill forms, edit metadata, password protect/remove | stage 10 |
| Redaction | True content removal, verified by re-extraction | stage 10 |
| Compression | Image downsampling and stream optimisation to a new file | stage 10 |
| Backup & restore | `.pulpbackup` v2 write, 0.6 backup read, encrypted option, scheduled local backup | stage 11 |

## 8. Performance, quality & platform

| Capability | Budget | Status |
|---|---|---|
| Release arm64 APK | ≤ 30 MB | 7.97 MB shipped (02) |
| Cold start to touchable library | ≤ 800 ms (weak-phone reference profile) | stage 03: startup work + baseline profile (slice-1 emulator numbers recorded in PROGRESS) |
| 100-page PDF open → first page | ≤ 400 ms | stage 03: lazy page sizes, width-matched first render, warm PDFium |
| Reader RAM | ≤ 180 MB | 66.4 MB release shipped (02) |
| Scroll / zoom frame rate | stable 60 fps, no frame > 32 ms on reference scenario | stage 03 measurement + stage 12 Baseline Profile |
| Full-text search 500 docs | ≤ 300 ms | stage 08 |
| Accessibility | 100 % of controls described, contrast, targets, reduced motion | stage 03: 19/19 library controls |
| Offline & privacy | No INTERNET permission, no telemetry, no accounts | shipped (00–02), enforced by CI manifest check |
| Migration | 0.6 library, annotations, bookmarks, study data, settings | library + annotations + bookmarks shipped (02); study/settings/backup stages 09–11 |
| Tests | Rust unit/property/fuzz, Kotlin unit, Compose UI, emulator E2E, migration | Rust + Kotlin unit shipped; Compose/E2E expand each stage |

## 9. How the next stages map to this map

- **Stage 03 (now):** annotation suite (pens, highlighter, shapes, text notes, eraser, selection/edit,
  unified undo/redo, Rust property tests), complete zoom (controls, fit modes, continuous-mode zoom,
  persistence), outline/thumbnail/bookmark panels, page-jump input, keep-awake/dim/orientation,
  share-out, and closing the three slice-1 budget gaps (cold start, 100-page open, 19/19 a11y).
- **Stages 04–13:** as listed in [`docs/update-v2/04-STAGES-AND-GATE.md`](../update-v2/04-STAGES-AND-GATE.md)
  and [04-milestones.md](04-milestones.md); each stage updates the Status column here.
