# 04 — Milestones & Gates

The work is split into 14 merged stages (from `docs/update-v2/04-STAGES-AND-GATE.md`). Each
stage ends with: small pushed commits, green CI on the exact HEAD, and real evidence in
`docs/update-v2/PROGRESS-V2.md`. A red CI blocks new features; a broken budget blocks stage
completion. Getting stuck on one bug for more than three attempts means recording the cause and
moving to the next part of the same stage, not looping.

## Slice 1 — stages 00–02 (this delivery), then HARD STOP

| Stage | Scope | Exit evidence |
|---|---|---|
| **00 Rust core skeleton** | `rust/pulp-core` crate; UniFFI bindings; CI builds for `arm64-v8a`, `armeabi-v7a`, `x86_64`; `sniff_format` with unit/property tests for every format in `02-format-matrix.md`; Rust annotation codec (PLPA v2 write, v1+v2 read, CRC32, caps) with round-trip, legacy-fixture and corrupt-input tests; legacy 0.6 data readable (Room schema unchanged + legacy payload decode) | `cargo test`, clippy/fmt green in CI; Android libs built for 3 ABIs; generated bindings committed and verified in sync |
| **01 Live library** | Rewritten library UI: real covers with depth, Continue-reading hero with animated progress, live search, filter chips + sort + grid/list, spring press, staggered entrance, drifting background blobs, long-press action sheet, list swipe actions with undo, empty state, add/import with graceful rejection, fa/en + RTL, appearance toggle, shared-element transition into the reader | fa/en emulator screenshots + motion GIF; library metrics |
| **02 Live reader** | Rewritten PDF reader: full-screen paged reader with 3D page turn + continuous mode, pinch/double-tap anchored zoom, reading themes + comfort filters with smooth transitions, floating spring chrome, palette pencil-box, bookmark, resume/progress persistence, one smooth pen (pressure + smoothing + Rust codec + atomic store), legacy ink annotations rendered, error states | fa/en emulator screenshots + motion GIF (page turn, palette, pen); reader RAM + open-to-first-page metrics |

**Hard stop after stage 02**: screenshots (fa + en), motion GIF, APK size, cold start, RAM,
open-to-first-page numbers, gate checklist in `PROGRESS-V2.md`. Stage 03+ is forbidden until
Amin explicitly approves.

### Slice-1 gate checklist (every item pass/fail; one fail = slice not accepted)

1. Library is not dry: entrance motion, touch response and animated layout are visible in the GIF.
2. Real covers and Continue-reading with correct, animated progress.
3. Reader is full-screen, zoom is smooth and finger-anchored, page turn/scroll is smooth in the GIF.
4. Theme and page filter change with smooth transitions; Persian RTL is complete with no vertical
   or machine-like text.
5. 0.6 data (book + annotation) is in place after installing over the old version.
6. Real APK size, cold start and RAM numbers are in PROGRESS and within the `01` budgets.
7. CI is green on the same HEAD as the evidence; the HEAD hash is recorded next to the
   screenshots.

## After approval — stages 03–13

| Stage | Scope | Key exit evidence |
|---|---|---|
| **03 Full annotation** | All pens/shapes, selection/edit, undo/redo, Rust codec property tests, legacy PLPA read, pressure ribbons, palm rejection, crash-recovery drafts | Pen/shape gallery screenshots, codec property tests, latency measurement |
| **04 Reflowable formats** | EPUB/FB2/MOBI/TXT/MD/HTML/RTF with images, safe CSS, TOC, footnotes, reflow, text-anchored annotations | Per-format corpus tests, reflow screenshots fa/en, conversion timing |
| **05 Office documents** | DOCX/ODT with tables + images; XLSX/ODS/CSV live table; PPTX/ODP slides | Table/slide screenshots, corpus tests, limits tests |
| **06 Images, comics, archives** | All image formats, CBZ/CBR/CB7, safe ZIP/RAR/7z browser, open nested documents | Image/comic screenshots, bomb/slip/zip-bomb tests |
| **07 Audio, video, subtitles, text/code/JSON** | Media player with timed bookmarks, subtitle sidecar, code viewer with highlighting, JSON tree | Player screenshots, code viewer screenshots |
| **08 Search & OCR** | Rust full-text index over the library, OCR with Rust pre-processing, searchable PDF, optional language packs (fa/en in APK; others installable offline from user file/release bundle) | 500-doc search ≤ 300 ms, OCR accuracy table, searchable PDF verified |
| **09 Study** | Flashcards with spaced repetition (Rust scheduler), notes, highlights, daily goal, stats, CSV/Markdown export | Flashcard flip GIF, scheduler tests, export tests |
| **10 Editing studio** | Pages (reorder/rotate/crop/blank/insert), forms, metadata, password, compression, true redaction, outputs | Before/after screenshots, PDF round-trip tests, redaction verification |
| **11 Backup & restore** | New `.pulpbackup` v2 format + v1 read, encryption, local scheduling, real restore test | Restore round-trip test, backup/restore screenshots |
| **12 Lightness & performance** | R8, ABI splits, Baseline Profile, budgets measured on the weak-phone profile | Numbers for every budget on the reference profile |
| **13 Hardening & release** | Fuzz every parser, format corpus (corrupt/password/lying extension), device/emulator matrix, accessibility audit, v1.0.0 unsigned release (owner signs) with checksums and fa/en notes | Fuzz reports, device matrix, release notes |

## Out of scope (never, unless principles change)

Cloud sync, online accounts, ads, subscriptions, telemetry/analytics, remote OCR, DRM
circumvention, uploading user files anywhere.

## Stage evidence table

`PROGRESS-V2.md` carries one row per stage with: HEAD hash, CI run link, screenshot/GIF links,
size/startup/RAM numbers, status. Evidence artifacts live in `docs/evidence/slice-1/` (slice 1)
and `docs/evidence/stage-NN/` (later).
