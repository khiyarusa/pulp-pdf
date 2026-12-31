# 07 — Slice 1 Implementation Spec (stages 00–02)

This is the concrete scope that is built, tested and evidenced before the hard stop.

## Deliverables

1. **Rust core** `rust/pulp-core` (crate `pulp-core`, lib `pulp_core`):
   - `sniff.rs`: `sniff_format(header, name, mime) -> FormatInfo` recognising every family in
     `02-format-matrix.md` by magic bytes, with category, mode flags, `supported_in_slice`,
     human reason for unsupported/unknown, and the canonical extension. Never panics.
   - `annotation.rs`: `AnnotationRecord` + codec. Writes PLPA v2; reads PLPA v1 (0.6) and v2;
     CRC32; hard caps; typed errors (`PulpError`). Includes bounds helper.
   - `search.rs`: `normalize_search`, `search_contains` (Persian/Arabic normalisation, digits,
     case, ZWNJ, diacritics).
   - `uniffi.toml` (Kotlin package `dev.pumpkinlabs.pulp.core.rust`, cdylib `pulp_core`) and
     `uniffi-bindgen` binary for binding generation.
   - Tests: unit + proptest + legacy v1 fixture; `cargo fmt`/`clippy -D warnings` clean.
2. **Android shell rewrite**:
   - `core:rust`: committed generated bindings + JNA + `PulpCore` facade.
   - `core:ui`: new theme, motion, strings (fa/en), Persian digits, background blobs, press
     feedback, glass bars.
   - `core:data`: Room schema v1 untouched; `PulpStore` (observe library, import PDF from URI
     or bytes using Rust sniff, generate cover, save progress, favourite, delete/restore,
     bookmarks), `AnnotationStore` (Rust codec + SHA-256 + atomic payload write), `SettingsStore`
     (language, appearance, reader theme/filter), `PulpGraph`.
   - `core:pdf`: PDFium engine only (view/annotate); editor/OCR/converters removed from the
     slice build and return in stages 05–10 on Rust.
   - `feature:library`: live library (see `03-ui-ux-design.md §4.1`).
   - `feature:reader`: live reader (see `03-ui-ux-design.md §4.2`).
   - `app`: thin shell — `MainActivity`, state-based navigation with shared-element transition,
     fa/en + RTL provider, appearance toggle, VIEW/SEND intent import, debug-only sample seeding
     (`pulp.debug.seed`) and debug language override (`pulp.debug.lang`).
   - `feature:studio` and old studio/data/UI files removed from the build (rebuilt in stages
     08–11 on the Rust core).
3. **CI** (`ci.yml`) with `rust`, `android`, `evidence` jobs; `release.yml` updated for the new
   module graph and split APKs.
4. **Evidence tooling**: `tools/evidence/make_samples.py` (generates sample PDFs),
   `seed_legacy.py` (builds a 0.6 v1 DB + legacy PLPA v1 payload + files), `capture.py`
   (emulator screenshots/GIF/metrics/accessibility), `capture.sh` wrapper.
5. **Evidence + report**: `docs/evidence/slice-1/*` and updated `PROGRESS-V2.md`; hard-stop
   report to Amin.

## Rust ↔ Kotlin boundary (slice 1)

```kotlin
// core/rust — facade over generated bindings
object PulpCore {
    fun version(): String
    fun sniff(header: ByteArray, name: String, mime: String?): FormatInfo
    fun encodeAnnotation(record: AnnotationRecord): ByteArray   // throws PulpCoreException
    fun decodeAnnotation(bytes: ByteArray): AnnotationRecord    // throws PulpCoreException
    fun normalizeSearch(text: String): String
    fun searchContains(haystack: String, needle: String): Boolean
}
```

`FormatInfo` fields: `id`, `label`, `extension`, `category` (`Paged`, `Image`, `Comic`,
`Reflowable`, `Spreadsheet`, `Slides`, `Text`, `Code`, `Structured`, `Subtitle`, `Archive`,
`Audio`, `Video`, `Font`, `Database`, `Executable`, `Drm`, `Empty`, `Corrupt`, `Unknown`),
`modes` (list of `"view"`, `"annotate"`, `"edit"`, `"convert"`, `"inspect"`, `"play"`),
`availableNow` (true only for PDF in slice 1), `reason` (human message for rejected/unsupported),
`suggestion` (practical alternative, e.g. "convert to PDF first").

`AnnotationRecord` mirrors 0.6 `Annotation`: `id`, `documentId`, `pageIndex`, `typeOrdinal`,
`style { colorArgb, alpha, widthPt, brushOrdinal, textureOrdinal, smoothing, pressureEnabled,
taper, fontSizePt, fillColorArgb?, seed }`, `points [{x, y, pressure, tilt, timestampMs}]`,
`rects [{left, top, right, bottom}]`, `text`, `imageBytes?`, `imageMime`, `rotationDeg`,
`zIndex`, `groupId?`, `locked`, `pageWidthPt`, `pageHeightPt`, `createdAt`, `updatedAt`.
PLPA v2 payload adds a codec version inside the payload and keeps the same field order so the
v1 and v2 readers share a single parser; v2 magic `PLPA`, version `2`.

## Library behaviour (slice 1)

- Data: `documents` table (existing) + covers from `filesDir/covers`.
- Filters: All / Reading (progress > 0 and not finished) / Favourites / Finished; search over
  title/author with Rust-normalised matching and highlighted spans; sorts: recently read,
  recently added, title, progress.
- Continue-reading hero: last-opened active document (fallback: most recently added).
- Import: multi-select picker for `application/pdf` (+ VIEW/SEND intents); each file goes
  through `sniff_format`; PDF is copied to managed storage atomically (with duplicate hash
  check), cover generated from page 1, inserted; non-PDF is rejected with the Rust reason sheet.
  Debug builds can import bundled samples from assets.
- Delete: soft-delete with 4 s Undo; restore on undo.

## Reader behaviour (slice 1)

- Opens the managed file or persisted SAF URI via `PdfiumEngine`.
- Paged mode (default): `HorizontalPager`, 3D turn transform, page shadow, neighbour prefetch.
- Continuous mode: `LazyColumn` of pages.
- Zoom: pinch anchored at centroid, pan when zoomed, double-tap 2.4× at tap, 1×–5×, spring
  bounds, animated reset; re-render at higher resolution when zoomed in.
- Themes: Paper / Sepia / Night / AMOLED (persisted). Filters: Normal / Night soft / Invert /
  Grayscale / Sepia (persisted), interpolated colour matrices.
- Chrome: top/bottom glass bars, tap centre toggles, auto-hide after 3 s, page slider.
- Pen: 6 colours, 3 widths, pressure-sensitive smooth stroke, live canvas, Rust PLPA v2 save,
  undo/redo of the current session, legacy PLPA v1 ink/highlight decode + render.
- Bookmarks: toggle via existing `bookmarks` table (kind `BOOKMARK`), ribbon on bookmarked page.
- Progress: `lastPage`, `lastPageFraction`, `readingProgress`, `readingStatus` saved on page
  change (debounced) and on leave; resume at `lastPage` (clamped to page count).
- Errors: typed `OpenErrorKind` mapped to human fa/en messages with retry/back.

## Evidence capture (`tools/evidence/capture.py`)

1. Wait for emulator boot, install debug x86_64 APK, set animation scales to 1.0, keep screen on.
2. Migration: push legacy DB + files via `run-as`, launch, wait, screenshot
   `migration_library_fa.png`, open the legacy book (tap by test tag), screenshot
   `migration_reader_fa.png` showing the legacy ink stroke, back, verify logcat has no crash.
3. Fresh tour: `pm clear`, launch with `--ez pulp.debug.seed true --es pulp.debug.lang fa`,
   capture `library_fa.png`; start `screenrecord`, perform the tour script (wait for entrance,
   tap language pill, tap back to fa, tap search + type, clear, open continue-reading, swipe
   page, tap centre, open palette, pick Night theme, pick Sepia filter, open pen, draw stroke,
   undo?/done, back), stop recording → `slice1_tour.gif`.
4. Language: switch to EN via the language pill → `library_en.png`, open book → `reader_en.png`,
   open palette → `reader_palette_en.png`, pen → `reader_pen_en.png`.
5. Metrics: `am force-stop`, `am start -W` cold TotalTime; open a book, read logcat
   `PulpOpen` timing; `dumpsys meminfo` TOTAL PSS; APK sizes. Write `metrics.json`.
6. Accessibility: `uiautomator dump` on library + reader; check icon buttons expose
   content-desc; write `a11y.json`.
7. Assert required screenshots exist and are non-trivial (size > 10 KB); fail the job otherwise.

## Gate report

At the hard stop, report: plan committed; slice-1 scope; screenshots (fa/en + GIF); metrics vs
budgets; how to run/verify; the gate checklist; what comes next (stage 03+) pending Amin's
explicit approval.
