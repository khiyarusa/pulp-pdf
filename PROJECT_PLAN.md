# Pulp Project Plan

This plan follows the six development phases requested for Pulp. It is a living document; actual status at `v0.2.0-alpha.1` is stated per phase and in `FEATURE_MATRIX.md`. Nothing is marked complete merely because it compiles.

## Phase 0 — Research, planning and technical proof of concept

### Deliverables
- Dependency and engine research against current (December 2026) releases.
- Engine comparison and licensing audit.
- SDK compatibility analysis and minSdk decision.
- Architecture decisions (ADR-001..ADR-007 in `ARCHITECTURE.md`).
- UI/UX design tokens and identity.
- Synthetic PDF corpus generator/fixtures.
- PDF rendering proof of concept (PDFium wrapper selected and integrated; native render cannot be executed without Android in this environment — **partial**).
- Initial memory/cache design and host benchmarks.
- Build pipeline proof of concept (local Gradle build + GitHub Actions workflows defined).

### Acceptance criteria
- Engine choice documented with maintenance/licensing/compatibility evidence — **met** (`ARCHITECTURE.md §2`).
- Architecture supports engine replacement — **met** (`PdfEngine`/`PdfSession`).
- Tesseract model licensing and font licensing recorded — **met** (`THIRD_PARTY_NOTICES.md`).
- Native proof of concept executed on Android — **not met in this environment** (no Android SDK device/emulator at development time); deferred to Phase 4/5 hardware verification.

## Phase 1 — Core application and reader

### Deliverables
- App architecture and navigation shell.
- Document library with SAF reference mode, managed copy mode, dedupe, covers, collections, tags, search, sort, trash.
- PDF engine integration: open/validate, password mapping, render, text, search, outline, links, selection.
- Reader layouts (continuous/single/spread), zoom, rotation, fit, paged snapping, RTL.
- Search panel, outline, bookmarks, themes/display settings, export sheet, TTS/dictionary hooks.
- Large-document safeguards: page caps, bounded caches, tile refinement plan.

### Acceptance criteria (alpha status)
- Builds and opens synthetic fixtures through the repository API — **not device-executed**.
- Pure layout/coordinate/search/page-transform logic verified by JVM tests — **met**.
- Library and reader UI flows implemented — **met at compile/code level, hardware verification pending**.
- No full-document bitmap loading; render jobs cancel when pages leave viewport — **implemented by design**.

## Phase 2 — Annotation engine and study system

### Deliverables
- Vector annotation engine with 27 working tools; contextual toolbar/modes; stylus/touch handling; pressure/tilt; palm rejection fallback; deterministic spray; smoothing; styles/favorites/recents.
- Selection/lasso/move/resize/rotate/duplicate/copy/paste/style/lock/group/z-order/delete.
- Command-based bounded undo/redo; pixel/stroke eraser.
- Durable autosave queue, crash drafts, indicator, recovery.
- Study notes, highlights list, important pages, bookmarks, flashcards + spaced repetition, study sessions, dashboard, TTS rate, text snippets model.

### Acceptance criteria (alpha status)
- Core geometry, codec, draft and history unit tests pass — **met**.
- All advertised tools wired to UI and renderer — **met**; 27 of requested tools; handwritten-text recognition not implemented and not shown.
- Persistence ordering/checksum design implemented; device fault-injection tests pending — **partial**.
- Study dashboard and selection-to-note/flashcard flows implemented — **compile-verified, unverified on hardware**.

## Phase 3 — Document editing and OCR

### Deliverables
- Page plans and Page Studio (move, rotate, duplicate, delete, crop, blank, insert PDF/images, decorations, export selected/all).
- Metadata edit, AES-256 encrypted exports, text/image extraction, rasterized compression, images-to-PDF.
- Forms inspection/fill/save/flatten; signature detection/warnings.
- Irreversible rasterized redaction with explicit UI warnings.
- Offline Tesseract OCR (5 bundled languages), progress/pause/cancel, OCR text storage/search, searchable PDF export.

### Acceptance criteria (alpha status)
- Page plan, transform math, image PDF writer verified by JVM tests — **met**.
- PDFBox operations compile against the Android AAR; real document round-trips not yet run on device — **partial**.
- OCR engine/models bundled and integrated; no corpus accuracy result on hardware — **partial**.
- Redaction rebuilds image-only PDF; clearly labeled irreversible — **met by design, device verification pending**.

## Phase 4 — Persistence, polish and performance

### Deliverables
- Deep validation of autosave/recovery/backup/restore/large docs/low memory/drawing latency/battery.
- Backup packages, verification, encryption, scheduled snapshots, restore preview/selection/full.
- RTL, Persian dictionary, accessibility, visual consistency.
- Performance profiling and benchmarks.

### Acceptance criteria (alpha status)
- Backup format/crypto/verifier unit-tested — **met**.
- Backup/restore orchestration compile-verified; not device-executed — **partial**.
- RTL layout and core Persian strings implemented; translation coverage partial — **partial**.
- Device profiling, Macrobenchmark, Baseline Profiles, battery and frame timing — **not yet performed**; host microbenchmarks only.

## Phase 5 — Final QA and public release

### Deliverables
- Full test suite, regression testing, compatibility testing, performance benchmarking, security/license/dependency/UI review.
- CI verification, APK/AAB verification, final docs, release publication.

### Acceptance criteria for `v0.2.0-alpha.1` (current release)
- Public repository created, main buildable locally, JVM tests pass, GitHub Actions CI and Release workflows added — **met** (CI run status recorded in release report).
- Debug APK and unsigned release artifacts generated and checksummed — **verified locally where artifacts exist; see final report**.
- Public GitHub Release with honest prerelease label and limitations — **prepared via workflow**.
- Production-ready claim — **explicitly not made**. Hardware verification remains the gate for beta/1.0.
