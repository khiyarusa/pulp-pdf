# 02 — Format & Mode Matrix

Principle: **every file the user hands Pulp is either opened cleanly, or rejected with a clear
human message (fa/en) and a practical alternative.** Blank pages, crashes, and silent partial
conversions are forbidden.

Detection is by **content (magic bytes and container structure) first**, with filename extension
and MIME type only as hints. A lying extension (`.pdf` that is really a ZIP, `.png` that is
really a PDF, an extension-less file) is classified by what it actually is. The Rust
`sniff_format` function implements this rule for every entry below.

## Mode legend

| Mode | Meaning |
|---|---|
| **V** View | Native open and read: paged reader, reflow reader, table viewer, code viewer, archive browser, or media player |
| **A** Annotate | Ink, highlight, notes, bookmarks, search, OCR-on-image; saved separately with checksums, never touching the original |
| **E** Edit | Modify content and save a **new** copy (page studio, metadata/forms, table cells, text/code editing) |
| **C** Convert | Export to another format as a new file (PDF, searchable PDF, text/Markdown, CSV, page image) |
| **I** Inspect | Properties/technical inspection: metadata, structure tree, EXIF, archive listing, media info, JSON tree |
| **P** Play | Audio/video playback with timed bookmarks; subtitle sidecar support |

A dash (—) means the mode is intentionally not offered for that format. Every offered mode has
tests for normal, corrupt, password-protected, oversized, lying-extension and Persian-filename
inputs.

## Status legend

| Tag | Meaning |
|---|---|
| **S1** | Available in slice 1 (stages 00–02) |
| **S4–S13** | Delivered in the stage named in `04-milestones.md` |
| **REJECT** | Recognised and rejected with a specific human message and suggestion |

Slice 1 ships PDF view/annotate (one pen) and a Rust sniffer that recognises every format below
so unsupported types are rejected gracefully from day one. The full mode matrix is delivered
across stages 04–11.

## 1. Paged documents

| Extension | Detection | V | A | E | C | I | P | Stage | Notes / limits |
|---|---|---|---|---|---|---|---|---|---|
| `.pdf` | `%PDF-` header (within first 1 KiB) | ✓ | ✓ | ✓ | ✓ | ✓ | — | S1 (V/A), S10 (E/C) | Native PDFium; password prompt for encrypted PDFs; max 2 GB, 10 000 pages; original never modified |
| `.xps`, `.oxps` | ZIP with `FixedDocumentSequence.fdseq` / OPC types | ✓ | ✓ | — | ✓ | ✓ | — | S6 | Rendered to managed PDF; pages/images preserved |

## 2. Images (single- and multi-page)

All images: **V** (paged viewer with zoom), **A** (annotate/OCR), **C** (to managed PDF or PNG/JPEG),
**I** (dimensions, EXIF, colour space), — for E. Stage S6 (S1: rejected with a message).

| Extension | Detection | Notes |
|---|---|---|
| `.jpg`, `.jpeg`, `.jpe`, `.jfif` | `FF D8 FF` | EXIF orientation applied; downscale to ≤ 4096 px for display, original kept |
| `.png`, `.apng` | `89 50 4E 47 0D 0A 1A 0A` | APNG frames viewable; transparency composited on paper colour |
| `.webp` | `RIFF....WEBP` | Static and animated |
| `.gif` | `GIF87a` / `GIF89a` | Animated: play/pause control in viewer; first frame as cover |
| `.bmp`, `.dib` | `BM` | — |
| `.tif`, `.tiff` | `II*\0` / `MM\0*` | Multi-page TIFF = multi-page document |
| `.heic`, `.heif` | ISO-BMFF `ftyp` brands `heic/heix/hevc/mif1` | Decoded through the platform decoder when present; otherwise clear message |
| `.avif` | ISO-BMFF `ftyp` brand `avif`/`avis` | Platform decoder or Rust decoder (S6) |
| `.svg` | XML root `<svg` | Vector rendering via AndroidSVG-compatible path or sanitised WebView-free renderer; scripts stripped |
| `.ico` | `00 00 01 00` | Largest frame shown |
| `.psd` | `8BPS` | Flattened composite preview only (I: layers list) |

## 3. Comic archives

**V** (paged, natural sort, RTL/manga toggle), **A**, **C** (to PDF), **I** (archive listing), — E/P.
Stage S6.

| Extension | Detection | Notes |
|---|---|---|
| `.cbz` | ZIP magic + image entries | Natural page order; ≤ 300 pages, ≤ 96 MB uncompressed, ≤ 32 MB per image |
| `.cbr` | RAR4/RAR5 magic + image entries | Read-only RAR extraction in Rust |
| `.cb7` | `37 7A BC AF 27 1C` + image entries | — |
| `.cbt` | tar header + image entries | — |
| `.cba` | ZIP magic + image entries | — |

## 4. Reflowable documents

**V** (reflow reader: font size, theme, margins, RTL), **A** (anchored highlights/notes), **C** (to
PDF / text / Markdown), **I** (metadata, TOC, spine), — P. Editing source layout is not offered
(E is only metadata/title at most). Stages S4–S5.

| Extension | Detection | Stage | Notes / limits |
|---|---|---|---|
| `.epub` | ZIP with `mimetype` = `application/epub+zip` | S4 | Spine order, embedded images, safe CSS subset, TOC, footnotes; DRM-encrypted EPUB rejected clearly (no circumvention); ≤ 48 MB text, 50k blocks, 2 000 images |
| `.fb2`, `.fbz` | XML `<FictionBook` / gzip of it | S4 | Sections, images, notes |
| `.mobi`, `.azw`, `.azw3`, `.prc` | PalmDB `BOOKMOBI` / `TEXtREAd` | S4 | DRM-free only (DRM detected and rejected clearly); images and TOC |
| `.txt`, `.text` | Text heuristic (valid UTF-8/UTF-16/Windows-1256, no NULs) | S4 | Encoding detection (UTF-8/16/32 BOM, CP1256, Windows-1252); ≤ 8 MB, 1 500 pages; RTL-aware shaping |
| `.md`, `.markdown`, `.mdown`, `.mkd` | Text heuristic + Markdown syntax | S4 | Headings, lists, task items, quotes, code fences, tables, links, images; **E** (plain-text editor) and **C** |
| `.rst`, `.adoc` | Text heuristic | S4 | Lightweight structure mapping |
| `.html`, `.htm`, `.xhtml`, `.xht` | `<!DOCTYPE html` / `<html` / XHTML namespace | S4 | Scripts/styles/iframes stripped; local images inside the same folder/package embedded; links kept |
| `.rtf` | `{\rtf` | S4 | Paragraphs, runs, lists, tables, images (`\pict`); control words sanitised |
| `.docx`, `.docm` | ZIP with `word/document.xml` | S5 | Paragraphs, headings, lists, **tables**, embedded images, headers/footers, footnotes, TOC; macros never executed (`.docm` treated as `.docx`) |
| `.odt`, `.ott`, `.fodt` | ZIP with `mimetype` = `application/vnd.oasis.opendocument.text` / flat XML | S5 | Same model as DOCX: tables, images, headers/footers, footnotes |
| `.doc`, `.wps` | OLE2 `D0 CF 11 E0` with Word stream | S5 | Legacy binary Word: best-effort text + images, clearly labelled "simplified conversion"; corrupt → message |
| `.tex`, `.latex` | Text heuristic | S5 | Source viewer with light highlighting; **C** to text (no TeX engine) |
| `.epub` DRM / `.mobi` DRM | Encrypted container flags | REJECT | "This book is DRM-protected; Pulp cannot open it." |

## 5. Spreadsheets & tabular data

**V** (live table view: sticky row/column headers, search, zoom, sort), **E** (cell edit for
CSV/TSV/ODS/XLSX → save as new file), **C** (to CSV, to PDF), **I** (sheets, named ranges,
formulas). Stage S5.

| Extension | Detection | V | E | C | I | Notes |
|---|---|---|---|---|---|---|
| `.csv` | Text heuristic with delimiters | ✓ | ✓ | ✓ | ✓ | Delimiter/encoding/quote detection; large files virtualised |
| `.tsv`, `.tab` | Tab-delimited text | ✓ | ✓ | ✓ | ✓ | — |
| `.xlsx`, `.xlsm` | ZIP with `xl/workbook.xml` | ✓ | ✓ | ✓ | ✓ | Shared strings, formulas (cached values), dates, merged cells, multiple sheets; macros never run |
| `.xls` | OLE2 with `Workbook` stream | ✓ | — | ✓ | ✓ | Legacy BIFF8 read-only |
| `.ods`, `.fods` | ZIP with `mimetype` = `...spreadsheet` / flat XML | ✓ | ✓ | ✓ | ✓ | — |
| `.xlsb` | ZIP with `xl/workbook.bin` | ✓ | — | ✓ | ✓ | Read-only binary workbook |
| `.numbers` | ZIP with `Index/Document.iwa` | — | — | — | ✓ | Inspect only; clear message that editing is not supported |

Limits: ≤ 200 000 cells per sheet, ≤ 50 MB uncompressed; over limit → explicit message with the
row/column where it stopped.

## 6. Presentations

**V** (paged slide view with images and simple shapes), **C** (to PDF), **I** (slide count, notes,
metadata), **A** (ink on slides). Stage S5.

| Extension | Detection | Notes |
|---|---|---|
| `.pptx`, `.pptm`, `.ppsx` | ZIP with `ppt/presentation.xml` | Slides in order, text boxes, images, simple shapes, speaker notes; macros never run |
| `.odp`, `.fodp` | ZIP with `mimetype` = `...presentation` / flat XML | Same model |
| `.ppt`, `.pps` | OLE2 with `PowerPoint Document` stream | Legacy read-only, best-effort text + images |
| `.key` | ZIP with `index.apxl` / `Index.zip` | REJECT with "Keynote files are not supported; export to PDF first" |

## 7. Text, code, structured data, subtitles

**V** (code viewer: line numbers, light syntax highlighting, wrap toggle, search), **E** (plain
text editor with save-as-new; JSON/YAML/XML validated), **C** (to TXT/Markdown/PDF), **I** (JSON
tree, YAML outline, XML tree). Stage S7.

| Extensions | Detection | Notes |
|---|---|---|
| `.json`, `.jsonl`, `.ndjson`, `.geojson`, `.webmanifest` | Text heuristic + first non-space `{`/`[` | Pretty/compact, collapsible tree, large files virtualised (≤ 64 MB) |
| `.xml`, `.xsd`, `.xsl`, `.xslt`, `.plist`, `.rss`, `.atom` | Text heuristic + `<` | Tree view, tag matching, namespace display |
| `.yaml`, `.yml`, `.toml` | Text heuristic + `key:` / `[section]` | Outline + editor |
| `.ini`, `.cfg`, `.conf`, `.properties`, `.env`, `.editorconfig` | Text heuristic | Key/value viewer; values shown, never executed |
| `.sql`, `.graphql`, `.gql`, `.proto`, `.avsc`, `.hcl`, `.tf` | Text heuristic | Code view |
| `.log` | Text heuristic (timestamped lines common) | Virtualised tail view, level highlight, search |
| `.rst`, `.adoc`, `.tex` | see reflowable | — |
| `.srt`, `.vtt`, `.ass`, `.ssa`, `.sub`, `.lrc` | Text heuristic + cue syntax | Subtitle viewer; attach to video; searchable; **C** to TXT |
| `.ics`, `.vcf`, `.eml`, `.mbox` | Text heuristic (`BEGIN:VCALENDAR`, `BEGIN:VCARD`, headers) | Structured inspect + text view |
| Code: `.kt`, `.kts`, `.java`, `.py`, `.pyw`, `.js`, `.mjs`, `.cjs`, `.jsx`, `.ts`, `.tsx`, `.rs`, `.go`, `.c`, `.h`, `.cpp`, `.cc`, `.cxx`, `.hpp`, `.hh`, `.cs`, `.rb`, `.php`, `.swift`, `.m`, `.mm`, `.scala`, `.groovy`, `.gradle`, `.sh`, `.bash`, `.zsh`, `.fish`, `.bat`, `.cmd`, `.ps1`, `.lua`, `.pl`, `.pm`, `.r`, `.dart`, `.ex`, `.exs`, `.erl`, `.hs`, `.ml`, `.mli`, `.clj`, `.cljs`, `.elm`, `.vue`, `.svelte`, `.css`, `.scss`, `.sass`, `.less`, `.asm`, `.s`, `.v`, `.sv`, `.vhdl`, `.zig`, `.nim`, `.jl`, `.sql` | Text heuristic | Syntax highlight by language; `.bat`/`.cmd`/`.ps1`/`.sh` show a "this is an executable script — view only" notice; never run |
| Extension-less names: `Dockerfile`, `Makefile`, `CMakeLists.txt`, `.gitignore`, `.gitattributes`, `.dockerignore`, `LICENSE`, `README` | Filename + text heuristic | Code/text viewer |

## 8. Archives & containers

**V** (archive browser: tree/list, sizes, dates, nested preview), **I** (compression ratio, entry
count, hashes), **C** (open a document inside without manual extraction; export a single entry
as a new file). Stage S6.

| Extension | Detection | Notes / limits |
|---|---|---|
| `.zip` | `50 4B 03 04` / `05 06` / `07 08` | Zip-bomb guard: ≤ 2 000 entries, ≤ 512 MB uncompressed, ratio ≤ 200:1, ≤ 128 levels; zip-slip paths rejected |
| `.jar`, `.war`, `.ear`, `.apk`, `.aab`, `.xpi`, `.crx` | ZIP magic (+ specific entries) | Browsed as archives; `.apk`/`.jar`/`.exe`-class entries flagged executable and never run; `.apk` shows manifest info only |
| `.rar` | `52 61 72 21 1A 07 00/01` | RAR4/RAR5 read-only |
| `.7z` | `37 7A BC AF 27 1C` | Read-only |
| `.tar` | `ustar` at offset 257 | — |
| `.gz`, `.tgz`, `.bz2`, `.tbz2`, `.xz`, `.txz`, `.zst`, `.lz4` | Magic (`1F 8B`, `BZh`, `FD 37 7A 58 5A 00`, `28 B5 2F FD`, `04 22 4D 18`) | Single-entry archive browser; if the decompressed content is a document it opens directly |
| `.iso`, `.img`, `.dmg`, `.vhd`, `.vmdk`, `.wim` | Disk-image magic | REJECT: "Disk images are not supported" |

## 9. Audio & video

**V**/**P** (built-in player: play/pause, seek, speed, **timed bookmarks**, background-safe
playback session), **A** (timed notes), **I** (codec, duration, bitrate, tags, album art), **C**
(subtitle → text; audio → nothing by default). Stage S7.

| Extensions | Detection | Notes |
|---|---|---|
| Audio: `.mp3`, `.m4a`, `.aac`, `.ogg`, `.oga`, `.opus`, `.wav`, `.flac`, `.amr`, `.awb`, `.mid`, `.midi` | `ID3`, `FF FB/F3/F2`, `ftypM4A`, `OggS`, `RIFF....WAVE`, `fLaC`, `#!AMR` | Native platform codecs; unsupported codec inside a container → clear message; `.mid/.midi` shows note/track inspection only (no synth) |
| Video: `.mp4`, `.m4v`, `.mkv`, `.webm`, `.mov`, `.3gp`, `.3g2`, `.ts`, `.m2ts`, `.avi`, `.flv`, `.wmv`, `.mpg`, `.mpeg` | `ftyp` brands, `1A 45 DF A3` (MKV/WebM), `RIFF....AVI`, `FLV`, `30 26 B2 75` (ASF), `00 00 01 BA` (MPEG-PS) | Hardware/native decoding; MKV/WebM via platform extractor + MediaCodec; unsupported codecs → clear message; subtitles `.srt/.vtt` in the same folder or picked by user |

Limits: ≤ 8 GB, ≤ 8 hours; larger → explicit message. Audio/video are never modified.

## 10. Fonts & misc

| Extension | Detection | Modes | Stage |
|---|---|---|---|
| `.ttf`, `.otf`, `.woff`, `.woff2` | `00 01 00 00`, `OTTO`, `wOFF`, `wOF2` | I (family, style, glyph count, preview sample) | S7 |
| `.sqlite`, `.db`, `.sqlite3` | `SQLite format 3\0` | I (table list, row counts, schema; read-only) | S7 |
| `.ttc`, `.otc` | `ttcf` | I (faces list) | S7 |

## 11. Recognised but rejected (clear message + suggestion)

| Extensions | Detection | Message / suggestion |
|---|---|---|
| `.exe`, `.dll`, `.sys`, `.msi`, `.com`, `.scr`, `.cpl` | `MZ` | "This is a Windows program; Pulp only opens documents." |
| `.so`, `.dylib`, `.o`, `.a`, `.class`, `.dex`, `.pyc`, `.wasm` | ELF `7F ELF`, Mach-O, DEX `dex\n`, WASM `\0asm` | "This is a compiled program, not a document." |
| `.elf`, `.bin`, `.out`, `.appimage` | ELF magic / shebang | "This is an executable, not a document." |
| `.deb`, `.rpm`, `.apk` (install package) | `!<arch>`, `ED AB EE DB`, ZIP + `AndroidManifest.xml` | `.apk` browsable as archive; installing is never offered |
| `.djvu`, `.djv` | `AT&TFORM` | "DjVu is not supported yet; convert it to PDF first." |
| `.chm` | `ITSF` | "CHM help files are not supported; convert to PDF/HTML first." |
| `.key`, `.pages` | ZIP with Apple iWork entries | "Export to PDF/DOCX first." |
| `.psd` (edit), `.ai`, `.indd`, `.sketch`, `.fig`, `.xd` | `8BPS`, `%PDF` (AI), ZIP/OLE | Preview where feasible; otherwise "design source files are not supported; export to PDF." |
| DRM-protected `.epub`, `.mobi`, `.azw*`, `.pdf` (non-password DRM), `.wma`, `.m4p` | Container encryption flags | "This file is DRM-protected; Pulp does not remove DRM." |
| Unknown binary, random bytes | No signature match | "Pulp doesn't recognise this file type." + hex preview of first bytes and size; if extension known-but-unsupported, name it |
| Empty file (0 bytes) | — | "This file is empty." |
| Truncated / corrupt | Signature matches, structure parse fails | "This file looks damaged or incomplete." + what failed (e.g. "PDF trailer missing") |
| Over size limit | Size > per-format cap | "This file is larger than Pulp's limit for this format (limit: …)." |

## 12. Modes across every format — cross-cutting behaviours

1. **Open paths**: file manager/VIEW/SEND intent and in-app library both go through the same
   `PulpStore.import` → `sniff_format` → route. Both are tested per format.
2. **Failure states**: password-protected (prompt, wrong-password message), corrupt, empty,
   oversized, lying extension, Persian/RTL filenames, missing permission, file on a removed SD
   card. Each has a typed error and a human message in fa/en.
3. **Reading state**: annotations, bookmarks, search, text selection where real text exists, OCR
   where only pixels exist, annotated PDF export, share. Progress/position survives app close,
   process death, and device restart (persisted on every page change, debounced ≤ 500 ms).
4. **Conversion**: live progress, cancel, understandable error; original never modified; output
   always a new file; failed conversions leave no partial file.
5. **Limits** are generous but real, stated in the error message; nothing is silently truncated.
6. **Outputs**: annotated PDF, searchable PDF (OCR), extracted text/Markdown, page image, flashcard
   CSV, table CSV, `.pulpbackup`. Every output is a new file with a preview before sharing.
