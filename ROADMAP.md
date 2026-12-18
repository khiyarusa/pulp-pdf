# Roadmap

This roadmap is deliberately short-term and evidence-driven. Items move only when verified by tests/device runs. See `FEATURE_MATRIX.md` for the current release snapshot.

## v0.1.x — Stabilization on hardware (next)

1. **Device & emulator verification matrix**
   - API 24 (armeabi-v7a), API 29/31 (arm64), API 35/37 (arm64), tablet/landscape, low-RAM device.
   - Reader scrolling, paged snapping, pinch/double-tap anchoring, RTL spreads, tiled zoom, rotated pages.
   - Stylus drawing, pressure/tilt, palm rejection, stylus eraser, finger drawing, selection handles, lasso, pixel eraser, polygon, text boxes, sticky notes, signature pad, laser.
   - Process-kill/restart recovery, queue overflow resync, storage-full behavior, corrupt payload handling.
2. **Fix defects found on hardware.** Prioritize data loss, crashes, alignment, and input routing.
3. **Instrumented test suite** (Room DAO/store tests, Compose UI tests, custom view input tests) on an emulator runner; add emulator workflow to CI.
4. **Screenshots & demo captures** from real hardware, added to README and release notes.
5. **Real device benchmarks** via Macrobenchmark + Baseline Profiles; record startup, frame timing, annotation latency, memory, OCR/export timing; update `BENCHMARKS.md`.

## v0.2 — Fidelity & missing advanced features

- **RTL & localization completion:** full Persian dictionary coverage, RTL screenshot review, bidi tests for forms/notes/search.
- **OCR corpus evaluation:** Persian/English/Arabic/Japanese/Korean accuracy measurements on synthetic/public-domain pages; only claim language support levels backed by results. Improve preprocessing, layout/reading order, RTL OCR text layer.
- **Searchable redaction flow:** optional integrated “redact + OCR text layer” export after explicit warning, keeping irreversible pixel burn.
- **Annotation fidelity:** examine AndroidX Ink as an optional low-latency front-end producing the same payload format on supported devices; pressure/tilt-driven brush shape; ink bounds performance.
- **Native PDF annotations export** for supported subtypes (ink, highlight, square, circle, free text, stamp) with appearance streams, verified in multiple viewers; clearly labeled if still partial.
- **Reader page margin cropping** for display and auto large-page detection notice.

## v0.3 — Studio maturity

- Project annotations through Page Studio page plans (reorder/rotate/crop) during export.
- In-place form overlay on pages (or clearly improved field navigation/preview); XFA detection and limitation messaging.
- Single-document project packages + import/merge options; backup encryption for scheduled copies via Keystore-wrapped passphrase (opt-in, threat-model reviewed).
- R8 minification and resource shrinking with complete keep rules; size/perf measurements.
- Dependency refresh: re-evaluate PDFBox-Android maintenance/new Android-compatible releases, AndroidX PDF maturity, KSP/Room upgrades, backup migration tests.

## v1.0 — Production readiness gate

- All required device, stress, and security tests passing; no open critical/high defects.
- Signed release artifacts via protected environment and documented key custody.
- Reproducible dependency verification metadata and SBOM.
- Stable backup format migration and database migration tests from every prior schema.
- Screenshots, demo corpus results, and honest feature matrix fully verified.

## Explicitly not planned unless principles change

Cloud sync, online accounts, ads, subscriptions, telemetry/analytics, remote OCR, DRM circumvention.
