# Evidence tooling (slice 1)

Scripts used by the GitHub Actions `evidence` job to produce real screenshots, a motion GIF and
measured numbers from the built app on an Android emulator.

| Script | Purpose |
|---|---|
| `make_samples.py` | Generates the redistributable sample PDFs in `app/src/debug/assets/samples/` and `testing/samples/` (pure Python, deterministic) |
| `seed_legacy.py` | Builds a genuine Pulp 0.6 fixture: Room schema v1 database (same identity hash), managed PDF, cover, bookmark, and a PLPA v1 ink payload written independently of the Rust encoder (`testing/samples/legacy-annotation.plp`) |
| `capture.py` | Runs on the booted emulator: pushes the legacy fixture via `run-as`, captures migration screenshots, clears data, launches with the debug seed extra, captures fa/en screenshots, records the motion GIF, collects metrics (`metrics.json`), accessibility dump (`a11y.json`), and fails if required outputs are missing |

## Reproduce locally (with an emulator + adb)

```bash
python3 tools/evidence/make_samples.py
python3 tools/evidence/seed_legacy.py build/legacy-fixture
# install a debug x86_64 APK built by CI (artifact pulp-android-artifacts)
python3 tools/evidence/capture.py app-x86_64-debug.apk app-arm64-v8a-release-unsigned.apk
```

## In CI

The `evidence` job in `.github/workflows/ci.yml` runs on pushes to `update-v2` and manual
dispatches. It downloads the debug x86_64 and release arm64 APKs built by the `android` job, boots
an API 34 x86_64 emulator with KVM, runs `capture.py`, and uploads `docs/evidence/slice-1/` as the
`slice-1-evidence` artifact.

The debug-only extras used by the capture script (`pulp.debug.seed`, `pulp.debug.lang`) live in
`app/src/debug/kotlin/.../DebugEvidence.kt` and have no effect in release builds
(`app/src/release/kotlin/.../DebugEvidence.kt` is a no-op).
