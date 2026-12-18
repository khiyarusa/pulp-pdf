# Third-Party Notices

Pulp is licensed under the Apache License, Version 2.0. The following dependencies and assets are used at build or runtime. Versions are pinned in `gradle/libs.versions.toml`.

| Component | Version | License | Use |
|---|---|---|---|
| Kotlin / kotlinx.coroutines / kotlinx.serialization | 2.4.21 / 1.11.0 / 1.13.0 | Apache-2.0 | Language, concurrency, serialization |
| Android Gradle Plugin, AndroidX Core, Activity, Lifecycle, Navigation, Room, WorkManager, DataStore, DocumentFile, AppCompat, Core SplashScreen | see catalog | Apache-2.0 | Android platform libraries |
| Jetpack Compose (BOM 2026.12.00), Material 3, Material Icons Extended | see catalog | Apache-2.0 | User interface |
| PDFiumAndroidKt (`io.legere:pdfiumandroid`, `pdfiumandroid-core`) | 2.0.3 | Apache-2.0 (wrapper); BSD-3-Clause / Apache-2.0 (PDFium) | PDF rendering, text extraction and search |
| PDFBox-Android (`com.tom-roush:pdfbox-android`, FontBox) | 2.0.27.0 | Apache-2.0 | Editing, forms, flattening, extraction, encryption |
| Bouncy Castle (`bcprov-jdk15to18`, `bcpkix-jdk15to18`, `bcutil-jdk15to18`) | 1.72 (transitive) | MIT-style Bouncy Castle License | PDFBox encryption dependencies |
| Tesseract4Android (`cz.adaptech.tesseract4android:tesseract4android`) | 4.9.0 | Apache-2.0 | Offline OCR wrapper |
| Tesseract OCR / Leptonica / libjpeg / libpng (bundled by Tesseract4Android) | 5.5.1 / 1.85.0 / 9f / 1.6.48 | Apache-2.0 / BSD-2-Clause / BSD / libpng | OCR native engine |
| `tessdata_fast` language models: `eng`, `fas`, `ara`, `jpn`, `kor` | pinned from upstream `main` (2026-12) | Apache-2.0 | Bundled offline OCR language data |
| Noto Sans Regular | pinned from notofonts (2026-12) | SIL Open Font License 1.1 | Invisible OCR text layer (Latin) |
| Noto Sans Arabic Regular | pinned from notofonts (2026-12) | SIL Open Font License 1.1 | Invisible OCR text layer (Persian/Arabic) |
| Droid Sans Fallback Full | AOSP `frameworks/base` data/fonts (2026-12) | Apache-2.0 | Invisible OCR text layer (CJK/Hangul) |
| JUnit | 4.13.2 | Eclipse Public License 1.0 | Unit tests only |

## Asset attribution

- **Noto Sans** and **Noto Sans Arabic** — Copyright Google LLC / the Noto Project Authors. Licensed under the SIL Open Font License, Version 1.1. The fonts are embedded unmodified in `core/pdf/src/main/assets/fonts/` and subset when used in exported PDFs.
- **Droid Sans Fallback** — Copyright Google LLC / AOSP contributors, Apache License 2.0. Unmodified copy in `core/pdf/src/main/assets/fonts/`.
- **tessdata_fast** — Copyright the Tesseract OCR project contributors, Apache License 2.0. Unmodified copies of `eng`, `fas`, `ara`, `jpn`, `kor` traineddata are bundled in `core/pdf/src/main/assets/tessdata/`.
- **PDFium** — Copyright the PDFium Authors. BSD-3-Clause license and Apache-2.0 components as distributed by the PDFiumAndroidKt project.

## Build and CI tools (not redistributed)

Gradle 9.9.4 (Apache-2.0), Android SDK Build-Tools and Platform (Android SDK License), GitHub Actions runner software.

## Notes

- Tesseract4Android is resolved from JitPack. It is the only JitPack dependency and is scoped to that group in `settings.gradle.kts`.
- No advertising, analytics, tracking or telemetry SDK is included.
- `com.google.guava:guava:33.6.0-android` is a transitive dependency of PDFiumAndroidKt (Apache-2.0).
- The text of Apache-2.0 is in `LICENSE`. OFL and other upstream license files are bundled under `core/pdf/src/main/assets/licenses/` where provided upstream; see also the upstream repositories for full license texts.
