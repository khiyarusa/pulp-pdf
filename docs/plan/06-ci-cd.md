# 06 — CI/CD (GitHub Actions owns every heavy build)

Local machine (`moz1`/device) is weak (2 cores, 2 GB RAM): only light Rust host tests and file
edits run there. Every Android build, unit test, lint, release build, emulator run and evidence
capture happens in GitHub Actions.

## Workflows

### 1. `ci.yml` — pull requests, pushes to `main`/`update-v2`, manual dispatch

Concurrency: one run per ref, cancel in progress. Permissions: `contents: read`.

**Job `rust`** (`ubuntu-latest`, timeout 30 min)

1. Checkout.
2. `dtolnay/rust-toolchain@stable` with targets `aarch64-linux-android`,
   `armv7-linux-androideabi`, `x86_64-linux-android`, `x86_64-unknown-linux-gnu`; components
   `rustfmt`, `clippy`.
3. `Swatinem/rust-cache@v2` with `workspaces: rust`.
4. `cargo fmt --all --check` (in `rust/`).
5. `cargo clippy --workspace --all-targets --locked -- -D warnings`.
6. `cargo test --workspace --locked`.
7. Android NDK (the runner's preinstalled NDK or install `ndk;27.2.12479018` via sdkmanager) and
   `cargo-ndk`; build release libs:
   `cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release -p pulp-core --locked`.
8. Build host cdylib and generate Kotlin bindings with the crate's `uniffi-bindgen` binary
   (`--library target/release/libpulp_core.so --language kotlin --out-dir ../core/rust/src/main/kotlin`).
   Verify the committed bindings are byte-identical (`git diff --exit-code -- core/rust/src/main/kotlin`);
   this keeps generated bindings in the repo so the Android build is self-contained.
9. Upload artifacts: `jniLibs/` (3 ABIs) and generated `pulp_core.kt`.

**Job `android`** (`ubuntu-latest`, needs `rust`, timeout 60 min)

1. Checkout, JDK 17 (Temurin), Android SDK packages `platform-tools`, `platforms;android-37.2`,
   `build-tools;37.0.0` (same as the 0.6 pipeline), Gradle setup action with caching.
2. Download the `rust` artifacts into `app/src/main/jniLibs` and `core/rust/src/main/kotlin`.
3. Unit tests: `./gradlew :core:common:test :core:data:testDebugUnitTest :feature:library:testDebugUnitTest :feature:reader:testDebugUnitTest --console=plain`.
4. `./gradlew :app:lintDebug --console=plain`.
5. Builds: `./gradlew :app:assembleDebug :app:assembleRelease :app:bundleRelease --console=plain`
   with ABI splits + R8 for release.
6. Checksums and sizes (`app/build/outputs/apk/**`), upload artifacts: debug/release APKs, AAB,
   `SHA256SUMS.txt`, test reports, lint reports.

**Job `evidence`** (`ubuntu-latest`, needs `android`, only on pushes to `update-v2` or manual
dispatch, timeout 60 min)

1. Download the debug APK artifact (x86_64 split).
2. Enable KVM (`/dev/kvm` permissions) for hardware-accelerated emulation.
3. `reactivecircus/android-emulator-runner@v2`: API 34, `google_apis`, `x86_64`,
   `profile: pixel_6`, emulator options `-no-window -gpu swiftshader_indirect -no-snapshot
   -noaudio -no-boot-anim -camera-back none -camera-front none`.
4. Script `tools/evidence/capture.sh` runs `python3 tools/evidence/capture.py` with the APK path:
   migration seed + launch, fresh-install seeded tour, screenshots fa/en, screenrecord → GIF
   (ffmpeg), metrics JSON, accessibility dump.
5. Upload `docs/evidence/slice-1/` as artifact `slice-1-evidence` (retention 30 days) and print
   a summary table (sizes, timings, RAM) in the job log.

The emulator job is part of CI from slice 1 on, so every push to `update-v2` produces fresh
screenshots/GIF/metrics for that exact HEAD.

### 2. `release.yml` — tags `v*` / manual dispatch

Kept from 0.6 with updated tasks/artifact names for the new module graph: unit tests, lint,
debug build, signed release build + AAB when the four signing secrets exist (owner's keystore),
signature verification (`apksigner`, `zipalign -c 4`, `jarsigner`), checksums and release
publication. Without secrets only the debug-signed installable APK is published; unsigned
release APKs are never attached. AAB (not affected by ABI splits) is built with
`bundleRelease`.

## Caching & cost

- Rust: `Swatinem/rust-cache` keyed on `rust/Cargo.lock`.
- Gradle: `gradle/actions/setup-gradle` with read/write cache.
- Android SDK/emulator images are cached by the runner image; system image download is the
  slowest step of the evidence job (~2–3 min).
- Total slice-1 pipeline target: rust ≤ 6 min, android ≤ 10 min, evidence ≤ 12 min.

## Artifacts & budgets checked in CI

- `app-arm64-v8a-release-unsigned.apk` size printed and asserted ≤ 30 MB (R8 + split).
- Debug x86_64 APK size printed for reference.
- Emulator metrics written to `docs/evidence/slice-1/metrics.json` and summarized in the log.
- CI fails if: Rust fmt/clippy/tests fail; bindings are out of sync; Gradle tests/lint/builds
  fail; emulator capture fails; release arm64 APK exceeds the 30 MB budget.
