# Contributing to Pulp

Thank you for helping build Pulp. Pulp aims to be a dependable, calm, fully offline PDF workspace. Correctness and data preservation matter more than feature count.

## Ground rules

1. **Offline only.** Do not add network permissions, ads, trackers, analytics, telemetry, remote config, accounts, or cloud services. Pull requests that do will be declined.
2. **Never modify source PDFs.** All edits/exports write new copies. Original inputs are immutable.
3. **Honest capabilities.** Do not add buttons or README claims for features that do not work. Update `FEATURE_MATRIX.md` with the true status and evidence.
4. **No fake data.** No demo documents, placeholder charts, or decorative dead controls in shipping code.
5. **Data safety first.** Any persistence change must preserve atomic payload + Room commit ordering, checksums, and crash-recovery drafts. Write a test or explain why it cannot be JVM-tested.
6. **No copyrighted or personal PDFs.** Test fixtures must be synthetic, public-domain, or permissively licensed. See `testing/corpus/`.

## Development setup

- JDK 17
- Android SDK: Platform `android-37.2`, Build-Tools `37.0.0`, Platform-Tools
- Gradle wrapper (Gradle 9.9.4) is committed; do not use a different Gradle major without discussion.
- Create `local.properties` with `sdk.dir=/path/to/Android/sdk` (ignored by git).

```bash
./gradlew :core:common:test
./gradlew :app:assembleDebug
./gradlew :app:lintDebug
```

If you have limited RAM, the committed `gradle.properties` runs Kotlin compilation in-process with a 1.6 GB heap. On machines with 8 GB+ you may prefer a Kotlin daemon; do not commit machine-specific overrides.

## Architecture expectations

- Follow the dependency direction in `ARCHITECTURE.md`: `feature:* → core:ui → core:data → core:pdf → core:common`.
- Do not call PDFium or PDFBox directly from UI/feature code; add engine/editor methods instead.
- Keep geometry/layout/format logic in `core:common` so it can be unit-tested on the JVM.
- Annotation coordinates are PDF points in base orientation; never store screen pixels or density-dependent units.
- Do not block the main thread. Use coroutines with bounded concurrency and cancellation.
- No swallowed exceptions. User-visible failures must have a message and a recovery path.

## Testing requirements

Every PR must state what was tested and how:

- **JVM unit tests** (`core/common/src/test`) — required for pure logic: geometry, codecs, layout, crypto/backup format, page plans, search, scheduling.
- **Compile/build** — `:app:assembleDebug` must pass.
- **Lint** — `:app:lintDebug` must pass (warnings may exist; do not add errors).
- **Device/emulator** — if you have hardware, describe device, Android version, ABI, the exact flows tested, and attach logcat excerpts for failures. Never claim device testing you did not perform.
- **Screenshots** — only real captures from the running app. Do not fabricate screenshots or present mockups as screenshots.

Never weaken an assertion or delete a failing test to make CI green. Fix the defect or document the limitation honestly.

## Coding style

- Kotlin official style, 4-space indentation, trailing commas in multi-line argument lists where consistent.
- Typed models over stringly-typed maps; sealed interfaces for finite states.
- Keep classes cohesive; split files before they become monolithic.
- Compose: hoist state, pass callbacks/state down, keep rendering out of recomposition (page bitmaps are drawn in custom Views).
- User-facing strings in Compose go through `str("English key")` and, for new keys, add a Persian entry in `PersianStrings`.
- Content descriptions on icon-only controls; touch targets ≥ 48dp.

## Adding or updating a dependency

1. Check maintenance status, latest stable version, license (must be compatible with Apache-2.0 distribution), transitive dependencies, and security history.
2. Pin the exact version in `gradle/libs.versions.toml`.
3. Update `THIRD_PARTY_NOTICES.md` and, if needed, `LICENSE`/asset license files.
4. Verify the app declares no new dangerous permissions or trackers.
5. Prefer Maven Central/Google Maven. JitPack is restricted in `settings.gradle.kts` to Tesseract4Android only.

## Assets

- Bundled fonts and tessdata files must be unmodified upstream copies with their licenses under `core/pdf/src/main/assets/licenses/` and `THIRD_PARTY_NOTICES.md`.
- Do not commit large binary blobs without discussion.

## Release signing

Release signing is optional and CI-driven.

- Local builds and PRs never need signing secrets. The CI workflow only validates debug + unsigned release builds as workflow artifacts; the **Release workflow** publishes signed release APK/AAB + debug APK when all four secrets exist.
- If the signing secrets are missing, the Release workflow publishes **only the debug-signed APK** (plus checksums). Unsigned release APK/AAB files are intentionally not attached because Android rejects unsigned APKs as an invalid package (`INSTALL_PARSE_FAILED_NO_CERTIFICATES`).
- To sign releases, configure these repository secrets in a protected GitHub environment:
  - `ANDROID_KEYSTORE_BASE64` — base64 of a PKCS12/JKS release keystore.
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
- The release workflow decodes the keystore only into `$RUNNER_TEMP`, passes its path via `PULP_KEYSTORE_FILE` only to the build step, and verifies the signed outputs (`apksigner verify`, `zipalign -c 4`, `jarsigner -verify`) before publishing. Keep the original keystore somewhere safe outside the repo: losing it prevents in-place updates for existing installs.
- Never commit a keystore, `keystore.properties`, passwords, or machine-specific paths.
- Never upload an unsigned APK or an `.aab` as a "phone install" asset. Label the `.aab` clearly as store/`bundletool`-only.

## Pull requests

- Keep PRs focused and explain the “why”.
- Update `README.md`, `FEATURE_MATRIX.md`, `TEST_PLAN.md`, `BENCHMARKS.md`, or `CHANGELOG.md` when behaviour/status changes.
- Confirm no secrets or private documents are included.
- Use the PR template checklist.

## Security issues

Do not open public issues for vulnerabilities. Use GitHub private vulnerability reporting as described in `SECURITY.md`.

## License

By contributing, you agree your contributions are licensed under the Apache License, Version 2.0.
