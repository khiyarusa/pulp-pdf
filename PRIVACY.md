# Pulp Privacy Policy

**Effective date:** 18 December 2026
**Applies to:** Pulp for Android (`dev.pumpkinlabs.pulp`), version 0.2.0-alpha.1 and later

Pulp is developed by Pumpkin Labs as a free, open-source, fully offline application. This policy describes exactly what the app does with data — and what it deliberately does not do.

## Summary

- Pulp **does not collect, transmit, sell, or share** personal data.
- Pulp requests **no INTERNET permission** and contains no advertising, analytics, tracking, telemetry, crash-reporting, remote-configuration, or cloud-sync components.
- Pulp has **no accounts**, subscriptions, or paid features.
- All documents, annotations, study data, settings, and backups are stored locally on your device or in locations you explicitly choose.
- Android Auto Backup / cloud backup and device-to-device transfer extraction are disabled for Pulp.

## Data Pulp stores on your device

| Data | Location | Purpose |
|---|---|---|
| Document metadata (title, author, URI/location, page count, size, reading progress, tags, collection, flags) | Private app database `pulp.db` | Library, reading restoration, progress |
| Reference document access | Android persisted URI permission + stored URI string | Reopen files you selected through Android's document picker |
| Managed PDF copies (only when you choose “Import a managed copy” or receive a shared PDF) | App-private `files/library/` | Offline access owned by Pulp |
| Cover thumbnails | App-private `files/covers/` | Library display |
| Annotations (strokes, text, images, signatures, styles) | App-private `files/annotations/` checksummed payloads + database metadata | Reading and editing your annotations |
| Crash-recovery drafts | App-private `files/drafts/` | Recover unsaved work after a crash or process death |
| Study data (notes, highlights, bookmarks, important pages, flashcards, study sessions, OCR text, snippets) | Private app database | Study workspace |
| Reader and app settings, recent/favorite colors, per-tool styles, backup preferences | Private DataStore file (`pulp_settings`) | Remember your preferences |
| OCR language data | Copied lazily from bundled app assets into `files/tesseract/` | Offline OCR |
| Internal recovery snapshots | App-private `files/recovery/` | Local recovery |
| Backup history | Private app database | Show past local backups |

Pulp does not store PDF passwords. Passwords are held in memory for the active operation only and are not logged.

## Data Pulp writes outside its private storage

Only when you explicitly choose a destination through Android's system pickers or share sheet:

- Exported PDFs, text files, image archives, and backup packages are written to the exact document URI or folder you select.
- Backups scheduled to a folder you choose are written to that folder. If you enable automatic backup encryption, scheduled copies to external folders are skipped because Pulp never stores the passphrase.
- External links open only after a confirmation dialog, using your browser or another app you have installed.

## Network activity

**None.** Pulp ships without the `android.permission.INTERNET` permission, so the app process cannot create network connections. OCR, PDF rendering/editing, backups, fonts, and language models are all bundled or generated locally. Android's system spell-checker, text-to-speech engine, dictionary apps, or browser are separate apps you invoke explicitly through Android intents; their own privacy policies apply.

## Device backup and transfer

- `android:allowBackup="false"` and `android:fullBackupContent="false"`.
- `data_extraction_rules.xml` excludes all app domains from cloud backup and device-to-device transfer.
- Pulp does not implement any cloud sync.

## Permissions

Pulp itself declares **no permissions at all** in `app/src/main/AndroidManifest.xml` — no network, storage, location, contacts, camera, microphone, accounts, phone state, or advertising ID access. It uses:

- Android's Storage Access Framework / photo picker / document picker through system UI to let you choose files and save exports. You grant access per file/folder.
- Android text-to-speech binding (declared under `<queries>`), used only when you tap “Read aloud”.

The bundled AndroidX WorkManager library (used solely for optional local periodic backup snapshots) merges three normal-signature permissions into the final APK: `WAKE_LOCK` (finish scheduled work), `RECEIVE_BOOT_COMPLETED` (reschedule periodic work after reboot), and `dev.pumpkinlabs.pulp.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (an app-private AndroidX internal permission). Pulp explicitly **removes** WorkManager's `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE` permissions via manifest merger rules. There is no `INTERNET` permission in the merged APK; verify with `aapt2 dump badging` or Android Studio's merged-manifest inspector.

## Children's privacy

Pulp does not knowingly collect any information from anyone, including children.

## Open source verification

The complete source code, manifest, and dependency catalog are public at <https://github.com/khiyarusa/pulp-pdf>. You can verify the absence of network permission and tracking SDKs in `app/src/main/AndroidManifest.xml` and `gradle/libs.versions.toml`.

## Changes

Material changes to this policy will be documented in `CHANGELOG.md` and the git history. Because Pulp collects no data, future versions are expected to remain data-minimizing; any proposal to add networking, telemetry, or cloud features would conflict with the project's stated principles and must not be merged silently.

## Contact

Open a non-sensitive question in GitHub Issues or use GitHub private vulnerability reporting for security matters. Do not include personal documents in reports.
