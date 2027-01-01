# Pulp v2 — Rewrite Plan

Status: **slice 1 approved (2027-01-01); stage 03 in progress**
Owner: Amin · Implementer: Capy (main thread only) · Branch: `update-v2` (`main` is untouched)
Spec source: [`docs/update-v2/`](../update-v2/README.md) (the original Persian brief and rules)

This folder is the complete, implementation-grade plan for the Pulp v2 rewrite. It expands the
brief in `docs/update-v2/` into concrete architecture, a format/mode matrix for every supported
extension, the UI/UX and motion design system, milestones, the testing strategy, and the GitHub
Actions CI that owns every heavy build.

## Non-negotiables (from the brief)

1. Android, fully offline: **no `INTERNET` permission**, no ads, no accounts, no telemetry.
   Persian first + English, full RTL.
2. `applicationId` stays `dev.pumpkinlabs.pulp`. User data from 0.6 (library, annotations,
   bookmarks, study data, backups) migrates without loss. The user's original file is never
   modified; every output is a new file.
3. The heavy core is Rust (`pulp-core`): format sniffing/parsing, annotation codec and geometry,
   search and indexing, backup and crypto, render planning, data/study logic. Kotlin is only the
   thin Android/Compose shell. PDF rendering stays on native PDFium behind the same abstraction
   boundary.
4. Light on weak phones: every budget in [01-architecture.md](01-architecture.md#lightness-and-performance-budgets)
   is proven with a measured number, not a claim.
5. No dry UI: every screen has entrance/exit motion, spring touch response, and one meaningful
   living element. The first slice stops at a screenshot/motion gate until Amin explicitly
   approves; stage 03+ is forbidden before that approval.
6. Heavy Android builds run on GitHub Actions. Local work is limited to light Rust/host tests.
   Push small commits often; CI must be green on the exact HEAD that carries the evidence.
7. No binary files read by the agent, no secrets in the repo or logs. Release signing stays with
   the owner; an unsigned build is not a blocker.
8. "Done" means: pushed commit + green CI + real evidence (screenshots/GIF/numbers) recorded in
   [`docs/update-v2/PROGRESS-V2.md`](../update-v2/PROGRESS-V2.md).

## Documents

| Document | What it settles |
|---|---|
| [01-architecture.md](01-architecture.md) | Audit summary, target architecture, Rust core modules and UniFFI contract, Kotlin module map, data migration, storage, security, lightness/performance budgets |
| [02-format-matrix.md](02-format-matrix.md) | Detection by magic bytes, every supported extension, the modes available per format (view / edit / convert / inspect / play), limits, outputs, and human error messages |
| [03-ui-ux-design.md](03-ui-ux-design.md) | Visual language, design tokens, motion system, screen-by-screen UX, Persian/RTL rules, accessibility, performance behaviour |
| [04-milestones.md](04-milestones.md) | The 14 merged stages, slice 1 (stages 00–02) in detail, gate checklist, and what is explicitly out of scope per stage |
| [05-testing-strategy.md](05-testing-strategy.md) | Rust unit/property/fuzz, corpus, Kotlin unit/Compose/Robolectric, emulator E2E, migration, accessibility, performance measurement |
| [06-ci-cd.md](06-ci-cd.md) | GitHub Actions workflows: Rust host + Android targets, Android build/test/lint, emulator evidence job, release, caching, artifacts, budgets |
| [07-slice-1.md](07-slice-1.md) | Exact slice-1 scope, files, public APIs, test list, evidence capture script, and hard-stop report format |
| [08-pdf-reader-capabilities.md](08-pdf-reader-capabilities.md) | Professional PDF reader capability map: every reading, zoom, annotation, theme, format, study, studio and performance capability with its stage and status |

## Current execution state

- **Plan**: this folder (committed first, before implementation).
- **Slice 1 (stages 00–02)**: shipped and approved by Amin on 2027-01-01; evidence in
  [`docs/evidence/slice-1/`](../evidence/slice-1/README.md), numbers and gate checklist in
  [`docs/update-v2/PROGRESS-V2.md`](../update-v2/PROGRESS-V2.md).
- **Stage 03 (in progress)**: closing the three slice-1 budget gaps (cold start ≤ 800 ms,
  100-page open ≤ 400 ms, 19/19 accessibility) first, then the full annotation suite, complete zoom,
  and navigation panels per [08-pdf-reader-capabilities.md](08-pdf-reader-capabilities.md).
