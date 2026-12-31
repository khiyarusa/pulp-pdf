# 05 — Testing Strategy

No stage is done on code reading alone. Evidence = test output + CI run + real screenshots/GIF
and measured numbers where applicable.

## 1. Rust core (`cargo test` on the host, in CI)

- **Unit tests** per module. Naming: `sniff_should_…`, `decode_should_…`.
- **Sniff matrix tests**: one test per format family in `02-format-matrix.md`, covering
  magic bytes, lying extension, extension-less input, MIME-only hint, truncated header, empty
  input, and unknown binary. A table-driven test enumerates every extension from the matrix and
  asserts it maps to a category and mode set.
- **Property tests** (`proptest`):
  - annotation codec: encode → decode is lossless for arbitrary valid records (ids, colors,
    point lists up to a bound, optional image, unicode text);
  - decode never panics on arbitrary bytes (random byte vectors up to 4 KiB, truncated valid
    payloads at every prefix length);
  - `normalize_search` is idempotent and case/diacritic-insensitive; `search_contains` agrees
    with normalised substring;
  - sniff never panics on arbitrary headers/names/MIME strings.
- **Legacy fixtures**: a committed PLPA v1 payload fixture produced by the 0.6 encoder (and
  cross-checked against the 0.6 Kotlin test vectors) must decode with the exact expected values.
- **Fuzzing**: `cargo-fuzz` targets for `sniff_format`, `decode_annotation`, and every parser
  added in stages 04–07; CI runs a short bounded fuzz smoke (`-runs=2000`) per parser and the
  nightly/full corpus fuzz runs longer (stage 13).
- **Contracts**: doc comments state requires/ensures; violation tests are red tests.
- **Benchmarks**: `criterion` for codec, sniff, search index, converters; numbers recorded.

## 2. Kotlin shell (JVM unit tests, in CI)

- Pure helpers in `core/ui` / `feature:*`: zoom/pan anchored-zoom math, colour-matrix
  interpolation, search-highlight spans, Persian digits/pluralisation, progress formatting,
  page geometry, list sorting/filtering. JUnit 4.
- `core:data`: Room DAO tests with Robolectric (in-memory DB), `PulpStore` import/dedupe/progress
  tests, annotation store atomic-write and corrupt-payload tests.
- `feature:*`: Compose UI tests (Robolectric) for library filtering/empty state and reader
  chrome toggle where feasible without native PDFium (a fake `PdfSession` renders a solid
  bitmap).
- Legacy compatibility: a JVM/Robolectric test opens a v1 `pulp.db` fixture (same schema as
  0.6) and verifies documents/annotations/bookmarks are read unchanged; a legacy PLPA v1 payload
  is decoded through the Rust codec on the emulator (native lib) and in Rust unit tests.

## 3. Emulator E2E & evidence (GitHub Actions, `ubuntu-latest` with KVM)

The evidence job is the source of truth for UI behaviour in slice 1:

1. Boot API 34 x86_64 emulator (swiftshader GPU, no snapshot), wait for `sys.boot_completed`.
2. Install the debug x86_64 APK.
3. **Migration check**: build a genuine 0.6 v1 database + managed PDF + cover + legacy PLPA v1
   payload with `tools/evidence/seed_legacy.py`, push them into the app's private storage via
   `run-as`, launch the app, and assert (screenshot + logcat) that the old document, its
   progress and its legacy ink annotation are visible.
4. **Fresh-install tour**: clear data, launch with the debug-only sample seeding extra, capture:
   - `library_fa.png`, `library_en.png`
   - `reader_fa.png`, `reader_en.png`
   - `reader_palette_fa.png` (theme + filter pencil box), `reader_pen_fa.png` (pen dock + stroke)
   - `library_search_fa.png`, `library_list_fa.png` (or equivalent state screenshots)
   - `migration_fa.png`
   - `slice1_tour.gif` (motion: entrance, language switch, search, open with shared element,
     page turn, palette/theme/filter change, pen stroke, back with updated progress)
5. **Metrics**: release arm64 APK size; `am start -W` cold TotalTime; `dumpsys meminfo` TOTAL
   PSS while a PDF is open; open-to-first-page time from logcat; all written to `metrics.json`.
6. **Accessibility smoke**: `uiautomator dump` on library and reader asserts every clickable icon
   has a non-empty content description (test tags are exposed as resource ids for automation).
7. Upload screenshots, GIF, metrics and logs as workflow artifacts; the final HEAD commit
   copies the evidence into `docs/evidence/slice-1/`.

Interaction automation uses `uiautomator dump` + resource ids (Compose `testTagsAsResourceId`)
so taps are robust against layout changes, not hardcoded pixels. Only pinch-zoom and drawing use
scripted coordinate gestures (validated by the resulting screenshot).

## 4. Test data & corpus

- `testing/samples/`: generated, redistributable PDFs used for evidence and tests (multi-page
  designed documents, a Persian-titled document, an encrypted PDF, a corrupt/truncated PDF, an
  empty file, a lying-extension file).
- `testing/corpus/`: per-format fixtures added from stage 04 onward, including corrupt,
  password-protected, DRM-flagged, zip-bomb and zip-slip samples, plus a generator script.
- No real user documents in the repo.

## 5. Performance measurement

- Emulator metrics in every evidence run (size, cold start, RAM, open-to-first-page).
- Hardware/Macrobenchmark certification on the weak-phone reference profile in stage 12:
  cold start, frame timing (jank < 1%), memory, 100-page open, zoom tile sharpness, conversion
  times, search latency.
- Numbers go into `BENCHMARKS.md` and `PROGRESS-V2.md` with device, API level and method.

## 6. Accessibility & RTL checks

- Emulator: `uiautomator dump` content-desc audit; font-scale 1.3× screenshot; RTL screenshots
  fa (mirroring verified: back arrow, progress, swipe directions).
- TalkBack manual pass in stage 13; contrast checked against the token table.
- Reduce-motion run: animator scale 0 → screens still functional (smoke launch).

## 7. What "green" means

- `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test` — pass.
- Rust Android libs build for arm64-v8a, armeabi-v7a, x86_64; committed Kotlin bindings match
  the generated ones.
- Gradle unit tests, Android Lint, `assembleDebug`, `assembleRelease`, `bundleRelease` — pass.
- Emulator evidence job — pass, artifacts uploaded.
