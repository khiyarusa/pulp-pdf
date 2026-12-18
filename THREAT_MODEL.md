# Pulp Threat Model

Scope: Pulp Android app `0.2.0-alpha.1`, its local data stores, imported PDFs, exported files, and backup packages. Out of scope: OS compromise/root, malicious keyboard or TTS apps, hardware attacks, supply-chain compromise of Gradle/Maven/JitPack beyond normal verification.

## Assets

1. **Original PDF files** — user-owned source documents.
2. **Pulp annotations, notes, flashcards, study history, settings** — user-authored data.
3. **PDF passwords** — credentials for opening or encrypting documents.
4. **Backup packages** — contain the above data, optionally managed PDFs; may be encrypted.
5. **Application integrity and availability** — no data loss, no unintended network exfiltration.

## Trust boundaries

- The PDF file and its object streams/fonts/forms are **untrusted**.
- Content URIs, SAF trees, and intents from other apps are **untrusted** (validated for scheme/type/permissions).
- Local app-private storage is trusted to the extent Android app sandboxing is intact.
- User-selected backup packages and annotation payload files (e.g., restored from a package) are **untrusted input**.
- JVM/Android cryptography providers, Room/SQLite, and Android Canvas are trusted platform components.

## Threats and mitigations

| # | Threat | Vector | Mitigation in Pulp | Residual risk |
|---|---|---|---|---|
| T1 | Malicious PDF exploits parser/native library | Malformed PDF, huge object counts, decompression bombs, crafted fonts/forms | Bound file size (2 GB), pages (20k), render pixels (32M per call, 24M per cache item), text/search limits; close pages deterministically; never execute PDF JavaScript or launch embedded content; PDFs parsed in app process only | PDFium/PDFBox memory-safety bugs could still crash or compromise the app process; no separate isolated process in alpha |
| T2 | Parser resource exhaustion / DoS | Huge pages, many pages, large images, expensive search | Bounded caches by `memoryClass`, tile fallback, per-frame pixel budgets, cancellation of unused jobs, search result caps (300), OCR page size caps, MAX_FORM_FIELDS, extraction caps | A hostile document may still cause slow rendering/OCR or OOM in native code |
| T3 | Original document corruption | In-place save bugs, interrupted export | Source files are never opened writable; managed copies only read; exports written to new temp file then copied to user-selected destination; all editor methods build a new `PDDocument`; no incremental save to source | None known for source files; destination may be partial if storage fails during SAF copy |
| T4 | Annotation loss/corruption | Process death, low memory, storage full, torn payload writes | Versioned payload files with fsync+atomic rename before DB commit; Room transactions; old payload deleted only after commit; bounded queue tracks unsaved count; 1.2 s checksummed crash drafts including active stroke; corrupt rows skipped and reported, never silently deleted | ≤1.2 s of latest edits can be lost on abrupt kill (bounded by draft cadence); queue logic needs device fault-injection tests |
| T5 | Backup exfiltration via Android cloud | OS auto-backup/transfer | `allowBackup=false`, `fullBackupContent=false`, explicit data-extraction excludes for all domains | User may manually copy backups to cloud storage; that is their explicit choice. OEM migration tools vary |
| T6 | Backup tampering/corruption | Modified `.pulpbackup`, truncated ZIP, wrong passphrase, path traversal | Manifest lists size+SHA-256 for every entry; streaming verifier checks all entries, version, duplicates, traversal paths and 4 GB expansion cap; encrypted packages authenticate header via AES-GCM AAD; decrypt to temp and delete on failure; verify before restore preview | Manifest itself is not signed for unencrypted backups; an attacker who can rewrite the whole package can recompute hashes. Encrypted backups gain integrity from GCM |
| T7 | Backup passphrase cracking | Stolen encrypted backup | PBKDF2-HMAC-SHA256 210,000 iterations, 16-byte random salt, AES-256-GCM; minimum 8 characters enforced | 8-character passphrases may be brute-forced offline; UI recommends longer; no password strength meter |
| T8 | Password disclosure | Screenshots, recents preview, logs, crash reports | Masked password fields, no password logging, passwords held in memory only, zeroing of char arrays for backup crypto; encrypted backup passphrases never persisted; password inputs not stored in saved state | Dialog window flags are not `FLAG_SECURE` in this alpha; OS keyboard/third-party apps may observe input; screenshots of password dialogs are possible |
| T9 | Malicious links in PDFs | External URIs, unusual schemes, auto-launch | Links only activate on explicit tap; allowlist http/https/mailto/tel; user confirmation dialog before leaving app; internal links stay in app | User may still open a phishing URL after confirmation; browser isolation is outside Pulp |
| T10 | Redaction failure (false sense of security) | Rendered black box overlaying recoverable text; hidden layers/attachments | Redaction always rebuilds the complete PDF as JPEG page images with boxes burned in pixel space; original text, vectors, forms, links, annotations objects are not copied; UI confirmation + post-export warnings clearly state irreversibility and text-layer loss | Screenshots/OCR of unredacted source elsewhere, or user forgetting to mark an area, remain risks; final redacted copy should be inspected |
| T11 | Untrusted payload/draft decode | Restored payloads, local tampering | PLPA/PLDR magic/version/CRC, hard limits on strings/points/rects/image bytes, enum validation, document-id match, trailing-byte rejection, safe path resolution under payload directory | Decoder is JVM code; fuzz testing planned |
| T12 | Path traversal / arbitrary file deletion | Backup entry paths, payloadFile DB values, managed localPath, crafted document/cover IDs in backup | Backup entry path validation (`..`, leading `/`, `\`), canonical safe path resolution, document IDs validated against `[A-Za-z0-9_-]{1,80}`, restored managed PDF and cover filenames derived from SHA-256 of the ID rather than raw ID, annotation payload filenames similarly hashed, purge deletes managed file only when under private `library` canonical path | Annotation/cover payloadFile values stored in DB are resolved with canonical containment checks; legacy/restored metadata should still be fuzzed (T11/T12 tests planned) |
| T13 | Malicious share/open intent | Other app sends URI/intent | Share imports are copied as managed files via ContentResolver; errors shown; no arbitrary path writes; URI string used read-only | ContentResolver providers are trusted to return bytes; huge shared files are copied but file size limit 2 GB applies on open |
| T14 | Exported content leaks beyond intent | Export includes hidden OCR text or annotations in flattened PDF | Redaction rebuild drops text; flattened export visibly contains annotations by design; project package is a backup and labeled as such | Users sharing flattened/annotated PDFs should understand metadata/annotations are visible |
| T15 | Supply chain / build compromise | Malicious dependency update, JitPack artifact | Pinned versions; single JitPack group scoped in settings; GitHub-hosted CI builds from source; checksums for artifacts; no secrets committed | Gradle/Maven/JitPack compromise is not independently verified by signatures in this alpha; Gradle dependency verification metadata should be added |
| T16 | Release signing key compromise | CI secret leakage | Keystore decoded only on release job into `RUNNER_TEMP`; not committed; secrets masked by GitHub Actions | Repository secret access control is the primary boundary; use environment protection rules |
| T17 | SQL injection | Untrusted strings in queries | Room parameterized queries; no raw SQL string concatenation | Low |
| T18 | UI redress / overlay attacks | Malicious overlay capturing taps on confirmation dialogs | Standard Android touch filtering; sensitive confirmations are explicit in-app dialogs | Platform-level overlay restrictions vary |

## Explicitly out of scope / non-goals

- Pulp does not provide DRM circumvention. Password-protected PDFs require the correct password from the user.
- Handwritten signatures are not cryptographic signatures and are not claimed to authenticate identity.
- Pulp does not defend against a rooted/compromised device, debugger attached to the app process, or a malicious custom keyboard.
- Pulp does not guarantee that third-party PDF viewers render every exported file identically.

## Pre-release security action items

1. ~~Validate document IDs used in backup-extracted filenames against `[A-Za-z0-9_-]+`~~ — fixed in `BackupManager.restorePackage`: IDs validated and extracted filenames derived from SHA-256 of the ID.
2. Add fuzz/property tests for PLPA/PLDR/backup manifest decoders (T5/T11).
3. Consider `FLAG_SECURE` on password dialogs or a setting (T8).
4. Run dependency vulnerability and license scans in CI; add Gradle dependency verification (T15).
5. Run native parser test corpus and fault-injection suites on hardware (T1/T2/T4).
