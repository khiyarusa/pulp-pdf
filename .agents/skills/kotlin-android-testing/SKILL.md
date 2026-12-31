---
name: kotlin-android-testing
description: Kotlin/Android testing for Pulp: JVM unit tests, Robolectric/Compose tests, instrumented tests, CI.
---
# Kotlin Android Testing (Pulp)
- Every bug fix gets a regression test first where feasible. Pure logic: JVM tests in core/common/src/test. Android-bound logic: Robolectric. Compose UI: compose ui test. Room DAO/store and custom-view input: instrumented tests on emulator in CI.
- Test data-loss, crash, alignment and input-routing paths first (roadmap v0.1.x stabilization). Cover corrupt payloads, process-kill recovery, storage-full, queue overflow.
- Run targeted tests locally only if light; heavy/full builds and emulator runs go to GitHub Actions. CI red = fix first, no new features on red.
- Report exact test counts and CI run links as evidence; never claim done from code reading alone.
