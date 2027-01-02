//! Content-first format sniffing for every format in Pulp's format matrix.
//!
//! Detection inspects magic bytes and container markers first; the filename extension and MIME
//! type are only used as hints when the content is ambiguous (for example, OOXML containers
//! whose entry names are not present in the header window). The function never panics and
//! returns an [`Unsupported`](FormatCategory::Unknown) result with a human reason for anything
//! it cannot open.

/// Broad behaviour family of a format.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FormatCategory {
    /// Fixed-layout document rendered page by page (PDF, XPS).
    Paged,
    /// Single or multi-page image.
    Image,
    /// Comic archive of images.
    Comic,
    /// Reflowable text document (EPUB, DOCX, TXT, Markdown, HTML, ...).
    Reflowable,
    /// Tabular data (CSV, XLSX, ODS, ...).
    Spreadsheet,
    /// Presentation slides (PPTX, ODP, ...).
    Slides,
    /// Plain text and logs.
    Text,
    /// Source code.
    Code,
    /// Structured data (JSON, XML, YAML, config, email, calendar).
    Structured,
    /// Subtitle / lyric files.
    Subtitle,
    /// Archive or container that can be browsed.
    Archive,
    /// Audio file.
    Audio,
    /// Video file.
    Video,
    /// Font file.
    Font,
    /// SQLite database file.
    Database,
    /// Executable program or script (never run).
    Executable,
    /// DRM-protected file (never circumvented).
    Drm,
    /// Zero-byte file.
    Empty,
    /// Signature recognised but the file is damaged or incomplete.
    Corrupt,
    /// Unknown or unsupported content.
    Unknown,
}

/// Result of sniffing a file header.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FormatInfo {
    /// Stable machine id, e.g. `pdf`, `epub`, `png`, `json`, `unknown`.
    pub id: String,
    /// Human English label, e.g. `PDF document`.
    pub label: String,
    /// Canonical extension without the dot (may be empty).
    pub extension: String,
    /// Behaviour family.
    pub category: FormatCategory,
    /// Planned modes: any of `view`, `annotate`, `edit`, `convert`, `inspect`, `play`.
    pub modes: Vec<String>,
    /// True when this build can open the format right now (only PDF in slice 1).
    pub available_now: bool,
    /// Machine rejection code for localisation: `empty`, `executable`, `drm`, `unknown`,
    /// `disk_image`, `unsupported`, `later_update`, or `None` when the format is available.
    pub rejection: Option<String>,
    /// English human reason for rejection/limitation.
    pub reason: Option<String>,
    /// Practical alternative suggestion.
    pub suggestion: Option<String>,
}

const MODE_VIEW: &str = "view";
const MODE_ANNOTATE: &str = "annotate";
const MODE_EDIT: &str = "edit";
const MODE_CONVERT: &str = "convert";
const MODE_INSPECT: &str = "inspect";
const MODE_PLAY: &str = "play";

const REJ_LATER: &str = "later_update";
const REJ_UNKNOWN: &str = "unknown";
const REJ_EXECUTABLE: &str = "executable";
const REJ_DRM: &str = "drm";
const REJ_EMPTY: &str = "empty";
const REJ_DISK_IMAGE: &str = "disk_image";
const REJ_UNSUPPORTED: &str = "unsupported";

/// Sniffs a file from its leading bytes plus filename/MIME hints.
///
/// `requires`: `header` should be the first bytes of the file (at most 8 KiB is inspected).
/// `ensures`: never panics; unknown, empty and executable input yields a clear rejection with a
/// machine code, an English reason and a suggestion. Content always wins over a lying extension.
pub fn sniff(header: &[u8], name: &str, mime: Option<&str>) -> FormatInfo {
    let ext = extension_of(name);
    let mime = mime.unwrap_or("").trim().to_ascii_lowercase();
    if header.is_empty() {
        return reject(
            "empty",
            "Empty file",
            "",
            FormatCategory::Empty,
            REJ_EMPTY,
            "This file is empty.",
            "Choose another file.",
        );
    }
    let hint = Hints {
        ext: ext.as_str(),
        mime: mime.as_str(),
    };
    sniff_binary(header, &hint)
        .or_else(|| sniff_text(header, &hint))
        .unwrap_or_else(|| sniff_fallback(&hint))
}

struct Hints<'a> {
    ext: &'a str,
    mime: &'a str,
}

fn sniff_binary(header: &[u8], hint: &Hints<'_>) -> Option<FormatInfo> {
    if is_pdf(header) {
        return Some(pdf());
    }
    // ISO-BMFF (MP4/M4A/HEIC/AVIF/MOV/3GP) must be checked before generic text and images.
    if header.len() >= 12 && &header[4..8] == b"ftyp" {
        return Some(sniff_iso_bmff(header, hint));
    }
    // Images
    if header.starts_with(&[0xFF, 0xD8, 0xFF]) {
        return Some(image("jpg", "JPEG image", "jpg"));
    }
    if header.starts_with(b"\x89PNG\r\n\x1A\n") {
        return Some(image("png", "PNG image", "png"));
    }
    if header.starts_with(b"GIF87a") || header.starts_with(b"GIF89a") {
        return Some(image("gif", "GIF image", "gif"));
    }
    if header.len() >= 12 && &header[0..4] == b"RIFF" {
        match &header[8..12] {
            b"WEBP" => return Some(image("webp", "WebP image", "webp")),
            b"WAVE" => return Some(audio("wav", "WAV audio", "wav")),
            b"AVI " => return Some(video("avi", "AVI video", "avi")),
            _ => {}
        }
    }
    if header.starts_with(b"BM") && header.len() >= 14 && is_bmp(header) {
        return Some(image("bmp", "BMP image", "bmp"));
    }
    if header.starts_with(&[0x49, 0x49, 0x2A, 0x00])
        || header.starts_with(&[0x4D, 0x4D, 0x00, 0x2A])
    {
        return Some(image("tiff", "TIFF image", "tiff"));
    }
    if header.starts_with(&[0x00, 0x00, 0x01, 0x00]) && header.len() >= 6 {
        return Some(image("ico", "ICO icon", "ico"));
    }
    if header.starts_with(b"8BPS") {
        return Some(image("psd", "Photoshop image", "psd"));
    }
    // ZIP-based containers (office, comics, archives, APK, XPS)
    if header.starts_with(b"PK\x03\x04")
        || header.starts_with(b"PK\x05\x06")
        || header.starts_with(b"PK\x07\x08")
    {
        return Some(sniff_zip(header, hint));
    }
    // Archives
    if header.starts_with(b"Rar!\x1A\x07\x00") || header.starts_with(b"Rar!\x1A\x07\x01\x00") {
        return Some(if is_comic_hint(hint) {
            comic("cbr", "CBR comic archive", "cbr")
        } else {
            archive("rar", "RAR archive", "rar")
        });
    }
    if header.starts_with(&[0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C]) {
        return Some(if is_comic_hint(hint) {
            comic("cb7", "CB7 comic archive", "cb7")
        } else {
            archive("7z", "7-Zip archive", "7z")
        });
    }
    if header.starts_with(&[0x1F, 0x8B]) {
        if hint.ext == "fbz" || hint.mime.contains("fb2") {
            return Some(reflowable("fbz", "FB2.ZIP book", "fbz"));
        }
        if hint.ext == "tgz" || hint.ext == "tar" {
            return Some(archive("targz", "Compressed TAR archive", "tgz"));
        }
        return Some(archive("gzip", "Gzip archive", "gz"));
    }
    if header.starts_with(b"BZh") {
        return Some(archive("bzip2", "Bzip2 archive", "bz2"));
    }
    if header.starts_with(&[0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00]) {
        return Some(archive("xz", "XZ archive", "xz"));
    }
    if header.starts_with(&[0x28, 0xB5, 0x2F, 0xFD]) {
        return Some(archive("zstd", "Zstandard archive", "zst"));
    }
    if header.starts_with(&[0x04, 0x22, 0x4D, 0x18]) {
        return Some(archive("lz4", "LZ4 archive", "lz4"));
    }
    if header.len() > 262 && &header[257..262] == b"ustar" {
        return Some(if is_comic_hint(hint) {
            comic("cbt", "CBT comic archive", "cbt")
        } else {
            archive("tar", "TAR archive", "tar")
        });
    }
    // Ebooks / documents with dedicated signatures
    if header.starts_with(b"{\\rtf") {
        return Some(reflowable("rtf", "Rich Text document", "rtf"));
    }
    if header.len() >= 68 && (&header[60..68] == b"BOOKMOBI" || &header[60..68] == b"TEXtREAd") {
        return Some(reflowable("mobi", "MOBI book", "mobi"));
    }
    if header.starts_with(b"AT&TFORM") {
        return Some(reject(
            "djvu",
            "DjVu document",
            "djvu",
            FormatCategory::Unknown,
            REJ_UNSUPPORTED,
            "DjVu files are not supported.",
            "Convert it to PDF first.",
        ));
    }
    if header.starts_with(b"ITSF") {
        return Some(reject(
            "chm",
            "CHM help file",
            "chm",
            FormatCategory::Unknown,
            REJ_UNSUPPORTED,
            "CHM help files are not supported.",
            "Convert it to PDF or HTML first.",
        ));
    }
    if header.starts_with(&[0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1]) {
        return Some(sniff_ole(hint));
    }
    // Audio
    if header.starts_with(b"ID3")
        || (header.len() >= 2
            && header[0] == 0xFF
            && (header[1] & 0xE0) == 0xE0
            && (header[1] & 0x06) != 0)
    {
        return Some(audio("mp3", "MP3 audio", "mp3"));
    }
    if header.starts_with(b"OggS") {
        if contains(header, b"OpusHead") {
            return Some(audio("opus", "Opus audio", "opus"));
        }
        if contains(header, b"theora") {
            return Some(video("ogv", "Ogg video", "ogv"));
        }
        return Some(audio("ogg", "Ogg audio", "ogg"));
    }
    if header.starts_with(b"fLaC") {
        return Some(audio("flac", "FLAC audio", "flac"));
    }
    if header.starts_with(b"#!AMR") {
        return Some(audio("amr", "AMR audio", "amr"));
    }
    if header.starts_with(b"MThd") {
        return Some(reject(
            "midi",
            "MIDI sequence",
            "mid",
            FormatCategory::Audio,
            REJ_LATER,
            "MIDI playback is not available yet.",
            "Open it in a music app.",
        ));
    }
    // Video
    if header.starts_with(&[0x1A, 0x45, 0xDF, 0xA3]) {
        return Some(if contains(header, b"webm") {
            video("webm", "WebM video", "webm")
        } else {
            video("mkv", "Matroska video", "mkv")
        });
    }
    if header.starts_with(b"FLV") {
        return Some(video("flv", "Flash video", "flv"));
    }
    if header.starts_with(&[0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11]) {
        return Some(video("wmv", "Windows Media video", "wmv"));
    }
    if header.starts_with(&[0x00, 0x00, 0x01, 0xBA]) {
        return Some(video("mpeg", "MPEG video", "mpg"));
    }
    // Fonts
    if header.starts_with(&[0x00, 0x01, 0x00, 0x00]) || header.starts_with(b"true") {
        return Some(font("ttf", "TrueType font", "ttf"));
    }
    if header.starts_with(b"OTTO") {
        return Some(font("otf", "OpenType font", "otf"));
    }
    if header.starts_with(b"wOFF") {
        return Some(font("woff", "WOFF font", "woff"));
    }
    if header.starts_with(b"wOF2") {
        return Some(font("woff2", "WOFF2 font", "woff2"));
    }
    if header.starts_with(b"ttcf") {
        return Some(font("ttc", "TrueType collection", "ttc"));
    }
    // Database
    if header.starts_with(b"SQLite format 3\0") {
        return Some(FormatInfo {
            id: "sqlite".into(),
            label: "SQLite database".into(),
            extension: "sqlite".into(),
            category: FormatCategory::Database,
            modes: modes(&[MODE_INSPECT]),
            available_now: false,
            rejection: Some(REJ_LATER.into()),
            reason: Some("SQLite databases are inspected in an upcoming update.".into()),
            suggestion: Some("Export the data to CSV or JSON to view it now.".into()),
        });
    }
    // Executables
    if header.starts_with(b"MZ") {
        return Some(executable(
            "exe",
            "Windows executable",
            "exe",
            "This is a Windows program, not a document.",
        ));
    }
    if header.starts_with(b"\x7FELF") {
        return Some(executable(
            "elf",
            "Executable binary",
            "elf",
            "This is a compiled program, not a document.",
        ));
    }
    if header.len() >= 4
        && matches!(
            &header[0..4],
            b"\xFE\xED\xFA\xCE"
                | b"\xFE\xED\xFA\xCF"
                | b"\xCE\xFA\xED\xFE"
                | b"\xCF\xFA\xED\xFE"
                | b"\xCA\xFE\xBA\xBE"
                | b"\xBE\xBA\xFE\xCA"
        )
    {
        return Some(executable(
            "macho",
            "Mach-O executable",
            "",
            "This is a compiled program, not a document.",
        ));
    }
    if header.starts_with(b"dex\n") {
        return Some(executable(
            "dex",
            "Dalvik executable",
            "dex",
            "This is a compiled program, not a document.",
        ));
    }
    if header.starts_with(b"\0asm") {
        return Some(executable(
            "wasm",
            "WebAssembly module",
            "wasm",
            "This is a compiled program, not a document.",
        ));
    }
    if header.starts_with(b"#!") {
        return Some(executable(
            "script",
            "Executable script",
            "",
            "This is a script, not a document; Pulp never runs scripts.",
        ));
    }
    None
}

fn sniff_iso_bmff(header: &[u8], hint: &Hints<'_>) -> FormatInfo {
    let brand = &header[8..12.min(header.len())];
    match brand {
        b"avif" | b"avis" => image("avif", "AVIF image", "avif"),
        b"heic" | b"heix" | b"hevc" | b"hevx" | b"mif1" | b"msf1" => {
            image("heic", "HEIC/HEIF image", "heic")
        }
        b"M4A " | b"M4B " | b"F4A " => audio("m4a", "M4A audio", "m4a"),
        b"qt  " => video("mov", "QuickTime video", "mov"),
        _ => {
            if hint.ext == "m4a" || hint.ext == "m4b" || hint.mime.starts_with("audio/") {
                audio("m4a", "M4A audio", "m4a")
            } else if hint.ext == "3gp" || hint.ext == "3g2" || hint.mime.starts_with("video/3gpp")
            {
                video("3gp", "3GPP video", "3gp")
            } else if hint.ext == "mov" {
                video("mov", "QuickTime video", "mov")
            } else {
                video("mp4", "MP4 video", "mp4")
            }
        }
    }
}

fn sniff_zip(header: &[u8], hint: &Hints<'_>) -> FormatInfo {
    if contains(header, b"mimetypeapplication/epub+zip") {
        return reflowable("epub", "EPUB book", "epub");
    }
    if contains(header, b"mimetypeapplication/vnd.oasis.opendocument.text") {
        return reflowable("odt", "OpenDocument text", "odt");
    }
    if contains(
        header,
        b"mimetypeapplication/vnd.oasis.opendocument.spreadsheet",
    ) {
        return spreadsheet("ods", "OpenDocument spreadsheet", "ods", true);
    }
    if contains(
        header,
        b"mimetypeapplication/vnd.oasis.opendocument.presentation",
    ) {
        return slides("odp", "OpenDocument presentation", "odp");
    }
    if contains(header, b"word/document.xml") {
        return reflowable("docx", "Word document", "docx");
    }
    if contains(header, b"xl/workbook.xml") || contains(header, b"xl/workbook.bin") {
        return spreadsheet("xlsx", "Excel workbook", "xlsx", true);
    }
    if contains(header, b"ppt/presentation.xml") {
        return slides("pptx", "PowerPoint presentation", "pptx");
    }
    if contains(header, b"FixedDocumentSequence.fdseq") {
        return FormatInfo {
            id: "xps".into(),
            label: "XPS document".into(),
            extension: "xps".into(),
            category: FormatCategory::Paged,
            modes: modes(&[MODE_VIEW, MODE_ANNOTATE, MODE_CONVERT, MODE_INSPECT]),
            available_now: false,
            rejection: Some(REJ_LATER.into()),
            reason: Some("XPS documents open in an upcoming update.".into()),
            suggestion: Some("Convert it to PDF to read it now.".into()),
        };
    }
    if contains(header, b"AndroidManifest.xml") {
        return archive("apk", "Android app package", "apk");
    }
    if contains(header, b"index.apxl")
        || contains(header, b"Index/Document.iwa")
        || contains(header, b"Index.zip")
    {
        return reject(
            "iwork",
            "Apple iWork document",
            "",
            FormatCategory::Unknown,
            REJ_UNSUPPORTED,
            "Apple iWork files are not supported.",
            "Export to PDF, DOCX or XLSX first.",
        );
    }
    if hint.ext == "apk" || hint.ext == "aab" {
        return archive("apk", "Android app package", hint.ext);
    }
    if hint.ext == "jar" || hint.ext == "war" || hint.ext == "ear" {
        return archive("jar", "Java archive", hint.ext);
    }
    if hint.ext == "xpi" || hint.ext == "crx" {
        return archive("zip", "ZIP archive", "zip");
    }
    if is_comic_hint(hint) {
        let (id, label, ext) = match hint.ext {
            "cbz" => ("cbz", "CBZ comic archive", "cbz"),
            "cb7" => ("cb7", "CB7 comic archive", "cb7"),
            "cba" => ("cba", "CBA comic archive", "cba"),
            _ => ("cbz", "Comic archive", "cbz"),
        };
        return comic(id, label, ext);
    }
    match hint.ext {
        "docx" | "docm" => reflowable("docx", "Word document", "docx"),
        "xlsx" | "xlsm" => spreadsheet("xlsx", "Excel workbook", "xlsx", true),
        "pptx" | "pptm" | "ppsx" => slides("pptx", "PowerPoint presentation", "pptx"),
        "odt" | "ott" => reflowable("odt", "OpenDocument text", "odt"),
        "ods" => spreadsheet("ods", "OpenDocument spreadsheet", "ods", true),
        "odp" => slides("odp", "OpenDocument presentation", "odp"),
        _ => archive("zip", "ZIP archive", "zip"),
    }
}

fn sniff_ole(hint: &Hints<'_>) -> FormatInfo {
    match hint.ext {
        "doc" | "wps" => reflowable("doc", "Legacy Word document", "doc"),
        "xls" => spreadsheet("xls", "Legacy Excel workbook", "xls", false),
        "ppt" | "pps" => slides("ppt", "Legacy PowerPoint presentation", "ppt"),
        _ => reject(
            "ole",
            "Legacy Office document",
            "",
            FormatCategory::Unknown,
            REJ_UNSUPPORTED,
            "This legacy Office format is not supported.",
            "Save it as PDF, DOCX or XLSX first.",
        ),
    }
}

fn sniff_text(header: &[u8], hint: &Hints<'_>) -> Option<FormatInfo> {
    if !looks_like_text(header) {
        return None;
    }
    let text = decode_prefix(header);
    let trimmed = text.trim_start_matches('\u{FEFF}').trim_start();
    let lower = trimmed.to_ascii_lowercase();
    if lower.contains("<svg") && (lower.starts_with("<svg") || lower.starts_with("<?xml")) {
        return Some(image("svg", "SVG vector image", "svg"));
    }
    if lower.contains("<fictionbook") {
        return Some(reflowable("fb2", "FB2 book", "fb2"));
    }
    if lower.starts_with("<!doctype html")
        || lower.starts_with("<html")
        || hint.ext == "html"
        || hint.ext == "htm"
        || hint.ext == "xhtml"
        || hint.ext == "xht"
    {
        return Some(reflowable("html", "HTML document", "html"));
    }
    if lower.starts_with("<?xml")
        || hint.ext == "xml"
        || hint.ext == "xsd"
        || hint.ext == "xsl"
        || hint.ext == "xslt"
        || hint.ext == "plist"
        || hint.ext == "rss"
        || hint.ext == "atom"
        || hint.ext == "svg"
    {
        if hint.ext == "svg" {
            return Some(image("svg", "SVG vector image", "svg"));
        }
        return Some(structured("xml", "XML document", "xml"));
    }
    let looks_json = (lower.starts_with('{') && lower.contains('"') && lower.contains(':'))
        || (lower.starts_with('[') && (lower.contains('{') || lower.contains('"')));
    if hint.ext == "json"
        || hint.ext == "jsonl"
        || hint.ext == "ndjson"
        || hint.ext == "geojson"
        || hint.ext == "webmanifest"
        || looks_json
    {
        return Some(structured(
            "json",
            "JSON document",
            if hint.ext.is_empty() {
                "json"
            } else {
                hint.ext
            },
        ));
    }
    match hint.ext {
        "md" | "markdown" | "mdown" | "mkd" => {
            return Some(reflowable("markdown", "Markdown document", "md"))
        }
        "rst" => return Some(reflowable("rst", "reStructuredText document", "rst")),
        "adoc" => return Some(reflowable("adoc", "AsciiDoc document", "adoc")),
        "tex" | "latex" => return Some(reflowable("tex", "TeX document", "tex")),
        "csv" => return Some(spreadsheet("csv", "CSV spreadsheet", "csv", true)),
        "tsv" | "tab" => return Some(spreadsheet("tsv", "TSV spreadsheet", "tsv", true)),
        "yaml" | "yml" => return Some(structured("yaml", "YAML document", "yaml")),
        "toml" => return Some(structured("toml", "TOML document", "toml")),
        "ini" | "cfg" | "conf" | "properties" | "env" | "editorconfig" => {
            return Some(structured("config", "Configuration file", hint.ext))
        }
        "ics" => return Some(structured("ics", "Calendar file", "ics")),
        "vcf" => return Some(structured("vcf", "Contact card", "vcf")),
        "eml" => return Some(structured("eml", "Email message", "eml")),
        "mbox" => return Some(structured("mbox", "Mailbox file", "mbox")),
        "srt" | "vtt" | "ass" | "ssa" | "sub" | "lrc" => return Some(subtitle(hint.ext)),
        "log" => {
            return Some(available(
                "log",
                "Log file",
                "log",
                FormatCategory::Text,
                &[MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT],
            ))
        }
        "txt" | "text" => return Some(text_plain()),
        _ => {}
    }
    if is_code_ext(hint.ext) {
        return Some(available(
            "code",
            &format!("Source code (.{})", hint.ext),
            hint.ext,
            FormatCategory::Code,
            &[MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT],
        ));
    }
    if is_code_filename(hint.ext) {
        return Some(available(
            "code",
            "Source code",
            hint.ext,
            FormatCategory::Code,
            &[MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT],
        ));
    }
    if hint.mime == "text/markdown" {
        return Some(reflowable("markdown", "Markdown document", "md"));
    }
    if hint.mime == "text/html" {
        return Some(reflowable("html", "HTML document", "html"));
    }
    if hint.mime.contains("xml") {
        return Some(structured("xml", "XML document", "xml"));
    }
    Some(text_plain())
}

fn sniff_fallback(hint: &Hints<'_>) -> FormatInfo {
    // Known extension families whose content could not be inspected (header-only sniffing).
    match hint.ext {
        "iso" | "img" | "dmg" | "vhd" | "vmdk" | "wim" | "vdi" => {
            return reject(
                "disk_image",
                "Disk image",
                hint.ext,
                FormatCategory::Unknown,
                REJ_DISK_IMAGE,
                "Disk images are not supported.",
                "Extract the files you need and add the document itself.",
            )
        }
        "djvu" | "djv" => {
            return reject(
                "djvu",
                "DjVu document",
                hint.ext,
                FormatCategory::Unknown,
                REJ_UNSUPPORTED,
                "DjVu files are not supported.",
                "Convert it to PDF first.",
            )
        }
        "chm" => {
            return reject(
                "chm",
                "CHM help file",
                hint.ext,
                FormatCategory::Unknown,
                REJ_UNSUPPORTED,
                "CHM help files are not supported.",
                "Convert it to PDF or HTML first.",
            )
        }
        "key" => {
            return reject(
                "keynote",
                "Keynote presentation",
                "key",
                FormatCategory::Unknown,
                REJ_UNSUPPORTED,
                "Keynote files are not supported.",
                "Export to PDF or PPTX first.",
            )
        }
        "pages" => {
            return reject(
                "pages",
                "Pages document",
                "pages",
                FormatCategory::Unknown,
                REJ_UNSUPPORTED,
                "Pages files are not supported.",
                "Export to PDF or DOCX first.",
            )
        }
        "m4p" | "wma" => {
            return reject(
                "drm_audio",
                "Protected audio",
                hint.ext,
                FormatCategory::Drm,
                REJ_DRM,
                "This audio file is DRM-protected or unsupported; Pulp does not remove DRM.",
                "Convert it to MP3 or M4A without DRM first.",
            )
        }
        "exe" | "dll" | "sys" | "msi" | "com" | "scr" | "cpl" | "so" | "dylib" | "o" | "a"
        | "class" | "dex" | "pyc" | "wasm" | "elf" | "appimage" | "deb" | "rpm" | "dmg_" => {
            return executable(
                hint.ext,
                "Executable file",
                hint.ext,
                "This is an executable, not a document.",
            )
        }
        "bin" | "dat" => {
            return reject(
                "unknown",
                "Binary file",
                hint.ext,
                FormatCategory::Unknown,
                REJ_UNKNOWN,
                "Pulp doesn't recognise this binary file.",
                "Convert it to PDF first.",
            )
        }
        _ => {}
    }
    if hint.mime == "application/pdf" {
        return reject(
            "corrupt",
            "Damaged PDF",
            "pdf",
            FormatCategory::Corrupt,
            REJ_UNSUPPORTED,
            "This file looks like a PDF but is damaged or incomplete.",
            "Try downloading or exporting it again.",
        );
    }
    let label = if hint.ext.is_empty() {
        "Unknown file".to_string()
    } else {
        format!("Unrecognised .{} file", hint.ext)
    };
    reject(
        "unknown",
        &label,
        hint.ext,
        FormatCategory::Unknown,
        REJ_UNKNOWN,
        "Pulp doesn't recognise this file type.",
        "Convert it to PDF first.",
    )
}

fn is_pdf(header: &[u8]) -> bool {
    if header.starts_with(b"%PDF-") {
        return true;
    }
    let limit = header.len().min(1024);
    header[..limit].windows(5).any(|w| w == b"%PDF-")
}

fn is_bmp(header: &[u8]) -> bool {
    // "BM" alone is too weak; require a plausible reserved field (zero) and non-zero size.
    header[6..10] == [0, 0, 0, 0]
}

fn extension_of(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name).trim();
    let lower = base.to_ascii_lowercase();
    if is_code_filename(&lower) {
        return lower;
    }
    match lower.rfind('.') {
        Some(idx) if idx > 0 && idx + 1 < lower.len() => {
            lower[idx + 1..].chars().take(12).collect()
        }
        _ => String::new(),
    }
}

fn is_code_filename(name: &str) -> bool {
    matches!(
        name,
        "dockerfile"
            | "makefile"
            | "cmakelists.txt"
            | ".gitignore"
            | ".gitattributes"
            | ".dockerignore"
            | "license"
            | "readme"
    )
}

fn is_code_ext(ext: &str) -> bool {
    matches!(
        ext,
        "kt" | "kts"
            | "java"
            | "py"
            | "pyw"
            | "js"
            | "mjs"
            | "cjs"
            | "jsx"
            | "ts"
            | "tsx"
            | "rs"
            | "go"
            | "c"
            | "h"
            | "cpp"
            | "cc"
            | "cxx"
            | "hpp"
            | "hh"
            | "cs"
            | "rb"
            | "php"
            | "swift"
            | "m"
            | "mm"
            | "scala"
            | "groovy"
            | "gradle"
            | "sh"
            | "bash"
            | "zsh"
            | "fish"
            | "bat"
            | "cmd"
            | "ps1"
            | "lua"
            | "pl"
            | "pm"
            | "r"
            | "dart"
            | "ex"
            | "exs"
            | "erl"
            | "hs"
            | "ml"
            | "mli"
            | "clj"
            | "cljs"
            | "elm"
            | "vue"
            | "svelte"
            | "css"
            | "scss"
            | "sass"
            | "less"
            | "asm"
            | "s"
            | "v"
            | "sv"
            | "vhdl"
            | "zig"
            | "nim"
            | "jl"
            | "sql"
            | "graphql"
            | "gql"
            | "proto"
            | "avsc"
            | "hcl"
            | "tf"
    )
}

fn is_comic_hint(hint: &Hints<'_>) -> bool {
    matches!(hint.ext, "cbz" | "cbr" | "cb7" | "cbt" | "cba")
        || hint.mime.contains("comicbook")
        || hint.mime == "application/x-cbz"
}

fn contains(haystack: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || haystack.len() < needle.len() {
        return false;
    }
    haystack.windows(needle.len()).any(|w| w == needle)
}

fn looks_like_text(header: &[u8]) -> bool {
    if header.starts_with(&[0xEF, 0xBB, 0xBF])
        || header.starts_with(&[0xFF, 0xFE])
        || header.starts_with(&[0xFE, 0xFF])
    {
        return true;
    }
    if header.contains(&0) {
        return false;
    }
    let sample = &header[..header.len().min(4096)];
    let decoded = String::from_utf8_lossy(sample);
    if decoded.is_empty() {
        return false;
    }
    let mut control = 0usize;
    let mut total = 0usize;
    for ch in decoded.chars() {
        total += 1;
        let code = ch as u32;
        if (code < 0x20 && !matches!(ch, '\t' | '\n' | '\r' | '\x0C' | '\x1B')) || code == 0x7F {
            control += 1;
        }
    }
    total > 0 && (control * 50) <= total
}

fn decode_prefix(header: &[u8]) -> String {
    let sample = &header[..header.len().min(4096)];
    if sample.starts_with(&[0xFF, 0xFE]) {
        let units: Vec<u16> = sample[2..]
            .as_chunks::<2>()
            .0
            .iter()
            .map(|c| u16::from_le_bytes(*c))
            .collect();
        return String::from_utf16_lossy(&units);
    }
    if sample.starts_with(&[0xFE, 0xFF]) {
        let units: Vec<u16> = sample[2..]
            .as_chunks::<2>()
            .0
            .iter()
            .map(|c| u16::from_be_bytes(*c))
            .collect();
        return String::from_utf16_lossy(&units);
    }
    String::from_utf8_lossy(sample)
        .trim_start_matches('\u{FEFF}')
        .to_string()
}

fn modes(list: &[&str]) -> Vec<String> {
    list.iter().map(|m| (*m).to_string()).collect()
}

fn pdf() -> FormatInfo {
    FormatInfo {
        id: "pdf".into(),
        label: "PDF document".into(),
        extension: "pdf".into(),
        category: FormatCategory::Paged,
        modes: modes(&[
            MODE_VIEW,
            MODE_ANNOTATE,
            MODE_EDIT,
            MODE_CONVERT,
            MODE_INSPECT,
        ]),
        available_now: true,
        rejection: None,
        reason: None,
        suggestion: None,
    }
}

fn later(
    id: &str,
    label: &str,
    ext: &str,
    category: FormatCategory,
    modes_list: &[&str],
    reason: String,
    suggestion: &str,
) -> FormatInfo {
    FormatInfo {
        id: id.into(),
        label: label.into(),
        extension: ext.into(),
        category,
        modes: modes(modes_list),
        available_now: false,
        rejection: Some(REJ_LATER.into()),
        reason: Some(reason),
        suggestion: Some(suggestion.into()),
    }
}

fn image(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_VIEW, MODE_ANNOTATE, MODE_CONVERT, MODE_INSPECT];
    if is_openable_image(id) {
        return available(id, label, ext, FormatCategory::Image, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Image,
        &modes_list,
        format!("{label} files open in an upcoming update."),
        "Convert it to PDF to read it now.",
    )
}

fn comic(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_VIEW, MODE_ANNOTATE, MODE_CONVERT, MODE_INSPECT];
    if is_openable_archive(id) {
        return available(id, label, ext, FormatCategory::Comic, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Comic,
        &modes_list,
        format!("{label} files open in an upcoming update."),
        "Convert it to PDF to read it now.",
    )
}

/// Image formats the image viewer can decode right now (platform codecs).
fn is_openable_image(id: &str) -> bool {
    matches!(id, "jpg" | "png" | "webp" | "gif" | "bmp" | "heic" | "avif")
}

/// Archive and comic formats `archive.rs` can list and extract right now.
fn is_openable_archive(id: &str) -> bool {
    matches!(
        id,
        "zip" | "cbz" | "cb7" | "cbr" | "rar" | "7z" | "tar" | "cbt" | "tgz" | "targz" | "gzip"
    )
}

/// Audio formats the platform media player decodes right now.
fn is_openable_audio(id: &str) -> bool {
    matches!(id, "mp3" | "m4a" | "ogg" | "opus" | "wav" | "flac" | "amr")
}

/// Video formats the platform media player decodes right now.
fn is_openable_video(id: &str) -> bool {
    matches!(id, "mp4" | "mkv" | "webm" | "3gp" | "mov")
}

/// Subtitle formats `subtitle.rs` parses right now.
fn is_openable_subtitle(id: &str) -> bool {
    matches!(id, "srt" | "vtt")
}

/// Structured text formats the code/text viewer highlights right now.
fn is_openable_structured(id: &str) -> bool {
    matches!(id, "json" | "xml" | "yaml" | "toml" | "config")
}

/// Formats the reflow engine in `reflow.rs` / `office.rs` can open right now.
fn is_openable_reflow(id: &str) -> bool {
    matches!(
        id,
        "epub" | "fb2" | "mobi" | "html" | "markdown" | "rtf" | "docx" | "odt"
    )
}

/// Spreadsheet formats the sheet extractor in `office.rs` can open right now.
fn is_openable_sheet(id: &str) -> bool {
    matches!(id, "xlsx" | "ods" | "csv" | "tsv")
}

/// Presentation formats the slide extractor in `office.rs` can open right now.
fn is_openable_slides(id: &str) -> bool {
    matches!(id, "pptx" | "odp")
}

fn available(
    id: &str,
    label: &str,
    ext: &str,
    category: FormatCategory,
    modes_list: &[&str],
) -> FormatInfo {
    FormatInfo {
        id: id.into(),
        label: label.into(),
        extension: ext.into(),
        category,
        modes: modes(modes_list),
        available_now: true,
        rejection: None,
        reason: None,
        suggestion: None,
    }
}

fn reflowable(id: &str, label: &str, ext: &str) -> FormatInfo {
    let edit = matches!(id, "markdown" | "tex" | "rst" | "adoc");
    let mut m = vec![MODE_VIEW, MODE_ANNOTATE, MODE_CONVERT, MODE_INSPECT];
    if edit {
        m.push(MODE_EDIT);
    }
    if is_openable_reflow(id) {
        return available(id, label, ext, FormatCategory::Reflowable, &m);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Reflowable,
        &m,
        format!("{label} files open in an upcoming update."),
        "Convert it to PDF to read it now.",
    )
}

fn spreadsheet(id: &str, label: &str, ext: &str, editable: bool) -> FormatInfo {
    let mut m = vec![MODE_VIEW, MODE_CONVERT, MODE_INSPECT];
    if editable {
        m.push(MODE_EDIT);
    }
    if is_openable_sheet(id) {
        return available(id, label, ext, FormatCategory::Spreadsheet, &m);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Spreadsheet,
        &m,
        format!("{label} files open in an upcoming update."),
        "Export it to PDF or CSV to read it now.",
    )
}

fn slides(id: &str, label: &str, ext: &str) -> FormatInfo {
    let m = [MODE_VIEW, MODE_ANNOTATE, MODE_CONVERT, MODE_INSPECT];
    if is_openable_slides(id) {
        return available(id, label, ext, FormatCategory::Slides, &m);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Slides,
        &m,
        format!("{label} files open in an upcoming update."),
        "Export it to PDF to read it now.",
    )
}

fn text_plain() -> FormatInfo {
    FormatInfo {
        id: "text".into(),
        label: "Plain text".into(),
        extension: "txt".into(),
        category: FormatCategory::Text,
        modes: modes(&[MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT]),
        available_now: true,
        rejection: None,
        reason: None,
        suggestion: None,
    }
}

fn structured(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT];
    if is_openable_structured(id) {
        return available(id, label, ext, FormatCategory::Structured, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Structured,
        &modes_list,
        format!("{label} files open in an upcoming update."),
        "Open it in a text editor for now.",
    )
}

fn subtitle(ext: &str) -> FormatInfo {
    let label = match ext {
        "srt" => "SubRip subtitles",
        "vtt" => "WebVTT subtitles",
        "ass" | "ssa" => "Advanced SubStation subtitles",
        "lrc" => "Lyrics file",
        _ => "Subtitle file",
    };
    let modes_list = [MODE_VIEW, MODE_EDIT, MODE_CONVERT, MODE_INSPECT];
    if is_openable_subtitle(ext) {
        return available(ext, label, ext, FormatCategory::Subtitle, &modes_list);
    }
    later(
        ext,
        label,
        ext,
        FormatCategory::Subtitle,
        &modes_list,
        format!("{label} open in an upcoming update."),
        "Open it in a text editor for now.",
    )
}

fn archive(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_VIEW, MODE_INSPECT, MODE_CONVERT];
    if is_openable_archive(id) {
        return available(id, label, ext, FormatCategory::Archive, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Archive,
        &modes_list,
        format!("{label} browsing opens in an upcoming update."),
        "Extract the document and add it to Pulp.",
    )
}

fn audio(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_PLAY, MODE_INSPECT];
    if is_openable_audio(id) {
        return available(id, label, ext, FormatCategory::Audio, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Audio,
        &modes_list,
        format!("{label} playback opens in an upcoming update."),
        "Play it in your music app for now.",
    )
}

fn video(id: &str, label: &str, ext: &str) -> FormatInfo {
    let modes_list = [MODE_PLAY, MODE_INSPECT, MODE_ANNOTATE];
    if is_openable_video(id) {
        return available(id, label, ext, FormatCategory::Video, &modes_list);
    }
    later(
        id,
        label,
        ext,
        FormatCategory::Video,
        &modes_list,
        format!("{label} playback opens in an upcoming update."),
        "Play it in your video app for now.",
    )
}

fn font(id: &str, label: &str, ext: &str) -> FormatInfo {
    later(
        id,
        label,
        ext,
        FormatCategory::Font,
        &[MODE_INSPECT],
        format!("{label} inspection opens in an upcoming update."),
        "Install it with your system font manager to preview it.",
    )
}

fn executable(id: &str, label: &str, ext: &str, reason: &str) -> FormatInfo {
    reject(
        id,
        label,
        ext,
        FormatCategory::Executable,
        REJ_EXECUTABLE,
        reason,
        "Pulp only opens documents; nothing was run.",
    )
}

fn reject(
    id: &str,
    label: &str,
    ext: &str,
    category: FormatCategory,
    code: &str,
    reason: &str,
    suggestion: &str,
) -> FormatInfo {
    FormatInfo {
        id: id.into(),
        label: label.into(),
        extension: ext.into(),
        category,
        modes: Vec::new(),
        available_now: false,
        rejection: Some(code.into()),
        reason: Some(reason.into()),
        suggestion: Some(suggestion.into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sniff_bytes(bytes: &[u8], name: &str) -> FormatInfo {
        sniff(bytes, name, None)
    }

    #[test]
    fn sniff_should_detect_pdf_by_content_even_with_wrong_extension() {
        let info = sniff_bytes(b"%PDF-1.7\n%\xE2\xE3\xCF\xD3\n", "notes.txt");
        assert_eq!(info.id, "pdf");
        assert_eq!(info.category, FormatCategory::Paged);
        assert!(info.available_now);
        assert!(info.modes.contains(&"annotate".to_string()));
        assert_eq!(info.rejection, None);
    }

    #[test]
    fn sniff_should_detect_pdf_with_leading_junk_within_1k() {
        let mut bytes = vec![b'\n'; 100];
        bytes.extend_from_slice(b"%PDF-1.4\n");
        assert_eq!(sniff_bytes(&bytes, "scan.bin").id, "pdf");
    }

    #[test]
    fn sniff_should_detect_common_images() {
        let cases: [(&[u8], &str); 8] = [
            (&[0xFF, 0xD8, 0xFF, 0xE0, 0, 0], "jpg"),
            (b"\x89PNG\r\n\x1A\n\x00\x00\x00\rIHDR", "png"),
            (b"GIF89a\x01\x00\x01\x00", "gif"),
            (b"RIFF\x24\x00\x00\x00WEBPVP8 ", "webp"),
            (b"BM\x36\x00\x00\x00\x00\x00\x00\x00\x36\x00\x00\x00", "bmp"),
            (&[0x49, 0x49, 0x2A, 0x00, 8, 0, 0, 0], "tiff"),
            (&[0x00, 0x00, 0x01, 0x00, 1, 0, 1, 0], "ico"),
            (b"8BPS\x00\x01", "psd"),
        ];
        for (bytes, id) in cases {
            let info = sniff_bytes(bytes, "file.dat");
            assert_eq!(info.id, id, "expected {id}");
            assert_eq!(
                info.category,
                FormatCategory::Image,
                "expected image for {id}"
            );
        }
    }

    #[test]
    fn sniff_should_detect_iso_bmff_family() {
        let ftyp = |brand: &[u8; 4]| {
            let mut v = vec![0, 0, 0, 0x18];
            v.extend_from_slice(b"ftyp");
            v.extend_from_slice(brand);
            v.extend_from_slice(&[0, 0, 0, 0]);
            v
        };
        assert_eq!(sniff_bytes(&ftyp(b"avif"), "x").id, "avif");
        assert_eq!(sniff_bytes(&ftyp(b"heic"), "x").id, "heic");
        assert_eq!(sniff_bytes(&ftyp(b"M4A "), "x").id, "m4a");
        assert_eq!(
            sniff_bytes(&ftyp(b"isom"), "x").category,
            FormatCategory::Video
        );
        assert_eq!(sniff_bytes(&ftyp(b"qt  "), "x").id, "mov");
    }

    #[test]
    fn sniff_should_detect_zip_containers() {
        let mut epub = b"PK\x03\x04".to_vec();
        epub.extend_from_slice(b"....mimetypeapplication/epub+zip....");
        let info = sniff_bytes(&epub, "book.bin");
        assert_eq!(info.id, "epub");
        assert_eq!(info.category, FormatCategory::Reflowable);
        assert!(info.available_now);
        assert_eq!(info.rejection, None);

        let mut docx = b"PK\x03\x04".to_vec();
        docx.extend_from_slice(b"....word/document.xml....");
        assert_eq!(sniff_bytes(&docx, "x").id, "docx");

        let mut xlsx = b"PK\x03\x04".to_vec();
        xlsx.extend_from_slice(b"....xl/workbook.xml....");
        assert_eq!(
            sniff_bytes(&xlsx, "x").category,
            FormatCategory::Spreadsheet
        );

        let mut pptx = b"PK\x03\x04".to_vec();
        pptx.extend_from_slice(b"....ppt/presentation.xml....");
        assert_eq!(sniff_bytes(&pptx, "x").category, FormatCategory::Slides);

        let mut odt = b"PK\x03\x04".to_vec();
        odt.extend_from_slice(b"mimetypeapplication/vnd.oasis.opendocument.text");
        assert_eq!(sniff_bytes(&odt, "x").id, "odt");
    }

    #[test]
    fn sniff_should_use_extension_hints_only_for_ambiguous_zip_and_ole() {
        let zip = b"PK\x03\x04rest";
        assert_eq!(sniff_bytes(zip, "report.docx").id, "docx");
        assert_eq!(sniff_bytes(zip, "sheet.xlsx").id, "xlsx");
        assert_eq!(sniff_bytes(zip, "deck.pptx").id, "pptx");
        assert_eq!(sniff_bytes(zip, "book.cbz").category, FormatCategory::Comic);
        assert_eq!(sniff_bytes(zip, "plain.zip").id, "zip");
        let ole = &[0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1, 0, 0];
        assert_eq!(sniff_bytes(ole, "old.doc").id, "doc");
        assert_eq!(
            sniff_bytes(ole, "old.xls").category,
            FormatCategory::Spreadsheet
        );
        assert_eq!(sniff_bytes(ole, "old.ppt").category, FormatCategory::Slides);
    }

    #[test]
    fn sniff_should_detect_archives_and_comics() {
        assert_eq!(sniff_bytes(b"Rar!\x1A\x07\x00rest", "a.rar").id, "rar");
        assert_eq!(
            sniff_bytes(b"Rar!\x1A\x07\x00rest", "a.cbr").category,
            FormatCategory::Comic
        );
        assert_eq!(
            sniff_bytes(&[0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C], "a.7z").id,
            "7z"
        );
        assert_eq!(sniff_bytes(&[0x1F, 0x8B, 0x08, 0], "a.gz").id, "gzip");
        assert_eq!(sniff_bytes(b"BZh91AY", "a.bz2").id, "bzip2");
        assert_eq!(
            sniff_bytes(&[0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00], "a.xz").id,
            "xz"
        );
        assert_eq!(sniff_bytes(&[0x28, 0xB5, 0x2F, 0xFD], "a.zst").id, "zstd");
        let mut tar = vec![0u8; 300];
        tar[257..262].copy_from_slice(b"ustar");
        assert_eq!(sniff_bytes(&tar, "a.tar").id, "tar");
        assert_eq!(sniff_bytes(&tar, "a.cbt").category, FormatCategory::Comic);
    }

    #[test]
    fn sniff_should_detect_ebooks_and_documents() {
        assert_eq!(sniff_bytes(b"{\\rtf1\\ansi", "a.rtf").id, "rtf");
        let mut mobi = vec![0u8; 80];
        mobi[60..68].copy_from_slice(b"BOOKMOBI");
        assert_eq!(sniff_bytes(&mobi, "a.mobi").id, "mobi");
        assert_eq!(
            sniff_bytes(b"<?xml version=\"1.0\"?><FictionBook>", "a.fb2").id,
            "fb2"
        );
        assert_eq!(
            sniff_bytes(b"<!DOCTYPE html><html><body>Hi", "a.dat").id,
            "html"
        );
        assert_eq!(
            sniff_bytes(b"<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>", "a.dat").id,
            "svg"
        );
    }

    #[test]
    fn sniff_should_detect_media_and_fonts_and_database() {
        assert_eq!(sniff_bytes(b"ID3\x03\x00\x00", "a.bin").id, "mp3");
        assert_eq!(sniff_bytes(b"OggS....OpusHead", "a.bin").id, "opus");
        assert_eq!(
            sniff_bytes(b"RIFF\x00\x00\x00\x00WAVEfmt ", "a.bin").id,
            "wav"
        );
        assert_eq!(sniff_bytes(b"fLaC\x00\x00\x00", "a.bin").id, "flac");
        assert_eq!(
            sniff_bytes(
                &[0x1A, 0x45, 0xDF, 0xA3, 0, 0, 0, 0, 0, b'w', b'e', b'b', b'm'],
                "a.bin"
            )
            .id,
            "webm"
        );
        assert_eq!(
            sniff_bytes(
                &[0x1A, 0x45, 0xDF, 0xA3, 0, 0, 0, 0, 0, 0, 0, 0, 0],
                "a.bin"
            )
            .id,
            "mkv"
        );
        assert_eq!(
            sniff_bytes(&[0x00, 0x01, 0x00, 0x00, 0x00, 0x10], "a.bin").id,
            "ttf"
        );
        assert_eq!(sniff_bytes(b"OTTO\x00\x00", "a.bin").id, "otf");
        assert_eq!(sniff_bytes(b"SQLite format 3\0rest", "a.bin").id, "sqlite");
    }

    #[test]
    fn sniff_should_classify_text_formats_by_content_and_extension() {
        assert_eq!(sniff_bytes(b"{\"a\":1}", "x.dat").id, "json");
        assert_eq!(
            sniff_bytes(b"{\"a\":1}", "x.json").category,
            FormatCategory::Structured
        );
        assert_eq!(
            sniff_bytes(b"<?xml version=\"1.0\"?><root/>", "x.dat").id,
            "xml"
        );
        assert_eq!(
            sniff_bytes(b"a,b\n1,2\n", "data.csv").category,
            FormatCategory::Spreadsheet
        );
        assert_eq!(sniff_bytes(b"# Title\n\nHello", "readme.md").id, "markdown");
        assert_eq!(
            sniff_bytes(b"fn main() {}", "main.rs").category,
            FormatCategory::Code
        );
        assert_eq!(
            sniff_bytes(b"1\n00:00:01,000 --> 00:00:02,000\nHi", "sub.srt").category,
            FormatCategory::Subtitle
        );
        assert_eq!(sniff_bytes(b"just some plain words", "note.txt").id, "text");
        assert_eq!(sniff_bytes(b"just some plain words", "noext").id, "text");
        assert_eq!(sniff_bytes(b"key: value\n", "config.yaml").id, "yaml");
        assert_eq!(sniff_bytes(b"plain text", "weird.pdf").id, "text");
    }

    #[test]
    fn sniff_should_reject_empty_executables_and_unknown() {
        let empty = sniff_bytes(b"", "x.pdf");
        assert_eq!(empty.category, FormatCategory::Empty);
        assert_eq!(empty.rejection.as_deref(), Some("empty"));
        let exe = sniff_bytes(b"MZ\x90\x00\x03\x00", "setup.exe");
        assert_eq!(exe.category, FormatCategory::Executable);
        assert_eq!(exe.rejection.as_deref(), Some("executable"));
        assert!(exe.modes.is_empty());
        let elf = sniff_bytes(b"\x7FELF\x02\x01\x01", "prog");
        assert_eq!(elf.category, FormatCategory::Executable);
        let script = sniff_bytes(b"#!/bin/sh\necho hi", "run.sh");
        assert_eq!(script.category, FormatCategory::Executable);
        let unknown = sniff_bytes(
            &[0x00, 0x01, 0x02, 0x03, 0xFE, 0xFF, 0x00, 0x11],
            "mystery.xyz",
        );
        assert_eq!(unknown.category, FormatCategory::Unknown);
        assert_eq!(unknown.rejection.as_deref(), Some("unknown"));
        assert!(!unknown.available_now);
        assert!(unknown.reason.is_some());
        assert!(unknown.suggestion.is_some());
    }

    #[test]
    fn sniff_should_reject_disk_images_djvu_chm_and_drm() {
        assert_eq!(
            sniff_bytes(&[0, 1, 2, 3, 4, 5, 6, 7], "disk.iso")
                .rejection
                .as_deref(),
            Some("disk_image")
        );
        assert_eq!(sniff_bytes(b"AT&TFORMrest", "book.djvu").id, "djvu");
        assert_eq!(sniff_bytes(b"ITSFrest", "help.chm").id, "chm");
        assert_eq!(
            sniff_bytes(&[0, 1, 2, 3], "song.m4p").category,
            FormatCategory::Drm
        );
        assert_eq!(
            sniff_bytes(&[0, 1, 2, 3], "deck.key").rejection.as_deref(),
            Some("unsupported")
        );
    }

    #[test]
    fn sniff_should_recognise_the_full_extension_matrix() {
        // Every extension in docs/plan/02-format-matrix.md maps to a known category and never
        // falls through to an empty id.
        let text_cases = [
            "a.txt",
            "a.md",
            "a.markdown",
            "a.html",
            "a.xhtml",
            "a.rtf",
            "a.rst",
            "a.adoc",
            "a.tex",
            "a.csv",
            "a.tsv",
            "a.json",
            "a.jsonl",
            "a.xml",
            "a.xsd",
            "a.xsl",
            "a.yaml",
            "a.yml",
            "a.toml",
            "a.ini",
            "a.cfg",
            "a.conf",
            "a.properties",
            "a.env",
            "a.sql",
            "a.graphql",
            "a.proto",
            "a.log",
            "a.srt",
            "a.vtt",
            "a.ass",
            "a.lrc",
            "a.kt",
            "a.kts",
            "a.java",
            "a.py",
            "a.js",
            "a.mjs",
            "a.ts",
            "a.tsx",
            "a.rs",
            "a.go",
            "a.c",
            "a.h",
            "a.cpp",
            "a.cs",
            "a.rb",
            "a.php",
            "a.swift",
            "a.sh",
            "a.bash",
            "a.ps1",
            "a.lua",
            "a.dart",
            "a.css",
            "a.scss",
            "a.vue",
            "a.svelte",
            "a.sql",
            "a.ics",
            "a.vcf",
            "a.eml",
            "a.mbox",
            "Dockerfile",
            "Makefile",
        ];
        let openable_text = [
            "a.txt",
            "a.md",
            "a.markdown",
            "a.html",
            "a.xhtml",
            "a.rtf",
            "a.csv",
            "a.tsv",
            "a.json",
            "a.jsonl",
            "a.xml",
            "a.xsd",
            "a.xsl",
            "a.yaml",
            "a.yml",
            "a.toml",
            "a.ini",
            "a.cfg",
            "a.conf",
            "a.properties",
            "a.env",
            "a.sql",
            "a.graphql",
            "a.proto",
            "a.log",
            "a.srt",
            "a.vtt",
            "a.kt",
            "a.kts",
            "a.java",
            "a.py",
            "a.js",
            "a.mjs",
            "a.ts",
            "a.tsx",
            "a.rs",
            "a.go",
            "a.c",
            "a.h",
            "a.cpp",
            "a.cs",
            "a.rb",
            "a.php",
            "a.swift",
            "a.sh",
            "a.bash",
            "a.ps1",
            "a.lua",
            "a.dart",
            "a.css",
            "a.scss",
            "a.vue",
            "a.svelte",
            "Dockerfile",
            "Makefile",
        ];
        for name in text_cases {
            let info = sniff(b"plain text content\nsecond line\n", name, None);
            assert!(!info.id.is_empty(), "empty id for {name}");
            if openable_text.contains(&name) {
                assert!(info.available_now, "{name} should open in this build");
                assert_eq!(info.rejection, None, "unexpected rejection for {name}");
            } else {
                assert!(!info.available_now, "{name} is not available yet");
                assert_eq!(
                    info.rejection.as_deref(),
                    Some("later_update"),
                    "unexpected rejection for {name}: {:?}",
                    info.rejection
                );
            }
        }
        let binary_cases: [(&[u8], &str, &str); 20] = [
            (b"\x89PNG\r\n\x1A\n", "a.png", "png"),
            (&[0xFF, 0xD8, 0xFF, 0xE0], "a.jpg", "jpg"),
            (b"GIF89a", "a.gif", "gif"),
            (b"RIFF\x00\x00\x00\x00WEBP", "a.webp", "webp"),
            (&[0x49, 0x49, 0x2A, 0x00], "a.tif", "tiff"),
            (&[0x00, 0x01, 0x00, 0x00], "a.ttf", "ttf"),
            (b"ID3\x03", "a.mp3", "mp3"),
            (b"fLaC", "a.flac", "flac"),
            (b"OggS", "a.ogg", "ogg"),
            (b"RIFF\x00\x00\x00\x00WAVE", "a.wav", "wav"),
            (b"#!AMR\n", "a.amr", "amr"),
            (&[0x1A, 0x45, 0xDF, 0xA3], "a.mkv", "mkv"),
            (b"FLV\x01", "a.flv", "flv"),
            (b"MThd\x00", "a.mid", "midi"),
            (b"SQLite format 3\0", "a.db", "sqlite"),
            (b"{\\rtf1", "a.rtf", "rtf"),
            (b"%PDF-1.7", "a.pdf", "pdf"),
            (b"wOFF\x00", "a.woff", "woff"),
            (b"wOF2\x00", "a.woff2", "woff2"),
            (b"Rar!\x1A\x07\x00", "a.cbr", "cbr"),
        ];
        for (bytes, name, id) in binary_cases {
            let info = sniff(bytes, name, None);
            assert_eq!(info.id, id, "for {name}");
        }
    }

    proptest::proptest! {
        #[test]
        fn sniff_never_panics_on_arbitrary_input(header in proptest::collection::vec(proptest::prelude::any::<u8>(), 0..4096), name in ".*", mime in proptest::option::of(".*")) {
            let info = sniff(&header, &name, mime.as_deref());
            proptest::prop_assert!(!info.id.is_empty());
            if info.available_now {
                proptest::prop_assert!(matches!(
                    info.id.as_str(),
                    "pdf"
                        | "epub"
                        | "fb2"
                        | "mobi"
                        | "html"
                        | "markdown"
                        | "rtf"
                        | "text"
                        | "docx"
                        | "odt"
                        | "xlsx"
                        | "ods"
                        | "csv"
                        | "tsv"
                        | "pptx"
                        | "odp"
                        | "jpg"
                        | "png"
                        | "webp"
                        | "gif"
                        | "bmp"
                        | "heic"
                        | "avif"
                        | "zip"
                        | "cbz"
                        | "cb7"
                        | "cbr"
                        | "rar"
                        | "7z"
                        | "tar"
                        | "cbt"
                        | "tgz"
                        | "targz"
                        | "gzip"
                        | "srt"
                        | "vtt"
                        | "mp3"
                        | "m4a"
                        | "ogg"
                        | "opus"
                        | "wav"
                        | "flac"
                        | "amr"
                        | "mp4"
                        | "mkv"
                        | "webm"
                        | "3gp"
                        | "mov"
                        | "json"
                        | "xml"
                        | "yaml"
                        | "toml"
                        | "config"
                        | "code"
                        | "log"
                ));
                proptest::prop_assert!(matches!(
                    info.category,
                    FormatCategory::Paged
                        | FormatCategory::Reflowable
                        | FormatCategory::Text
                        | FormatCategory::Spreadsheet
                        | FormatCategory::Slides
                        | FormatCategory::Image
                        | FormatCategory::Comic
                        | FormatCategory::Archive
                        | FormatCategory::Subtitle
                        | FormatCategory::Audio
                        | FormatCategory::Video
                        | FormatCategory::Structured
                        | FormatCategory::Code
                ));
            }
        }
    }
}
