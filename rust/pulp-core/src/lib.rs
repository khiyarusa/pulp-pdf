//! Pulp's Rust core.
//!
//! This crate owns the heavy, untrusted-input logic behind a typed UniFFI boundary:
//! format sniffing ([`sniff`]), the versioned annotation codec ([`annotation`]) and search
//! normalisation ([`search`]). Every public entry point is total over arbitrary input: corrupt,
//! truncated or hostile bytes return a typed [`PulpError`] or an `unknown` format, never a panic.
//!
//! Contracts:
//! - [`sniff_format`] inspects at most 8 KiB of the header, prefers content over extension/MIME,
//!   and always returns a non-empty id with a human reason for rejected input.
//! - [`encode_annotation`] writes PLPA v2; [`decode_annotation`] reads PLPA v1 (0.6 legacy) and v2
//!   and verifies the CRC32 before parsing.
//! - [`normalize_search`] is deterministic and idempotent.

#![warn(missing_docs)]
#![forbid(unsafe_code)]

pub mod annotation;
pub mod archive;
pub mod code;
pub mod error;
pub mod geometry;
pub mod index;
pub mod office;
pub mod reflow;
pub mod search;
pub mod sniff;
pub mod subtitle;

pub use annotation::{AnnotationRecord, AnnotationStyleRecord, PageRectRecord, StrokePointRecord};
pub use code::{JsonNode, Line, NodeKind, Token, TokenKind};
pub use error::PulpError;
pub use office::{SheetData, SheetDocument, SlideData, SlideDeck};
pub use reflow::{ReflowBlock, ReflowBlockKind, ReflowChapter, ReflowDocument, ReflowImage};
pub use sniff::{FormatCategory, FormatInfo};
pub use subtitle::{Cue, Track};

uniffi::setup_scaffolding!();

/// Returns the SemVer of the Rust core.
#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

/// Sniffs a file format from its leading bytes and filename/MIME hints.
///
/// See [`sniff::sniff`] for the contract. Exposed to Kotlin as
/// `sniffFormat(header, name, mime)`.
#[uniffi::export]
pub fn sniff_format(header: Vec<u8>, name: String, mime: Option<String>) -> FormatInfo {
    let capped = if header.len() > 8192 {
        &header[..8192]
    } else {
        &header[..]
    };
    sniff::sniff(capped, &name, mime.as_deref())
}

/// Encodes an annotation as a PLPA v2 payload (CRC32-protected).
#[uniffi::export]
pub fn encode_annotation(annotation: AnnotationRecord) -> Result<Vec<u8>, PulpError> {
    annotation::encode_v2(&annotation)
}

/// Decodes a PLPA v1 (legacy 0.6) or v2 payload.
#[uniffi::export]
pub fn decode_annotation(bytes: Vec<u8>) -> Result<AnnotationRecord, PulpError> {
    annotation::decode(&bytes)
}

/// Computes the bounding box of stroke points and rectangles in page points.
#[uniffi::export]
pub fn annotation_bounds(
    points: Vec<StrokePointRecord>,
    rects: Vec<PageRectRecord>,
) -> PageRectRecord {
    annotation::bounds(&points, &rects)
}

/// Returns true when (x, y) in page points hits the annotation (see [`geometry::hit_test`]).
#[uniffi::export]
pub fn annotation_hit_test(
    annotation: AnnotationRecord,
    x: f32,
    y: f32,
    tolerance_pt: f32,
) -> bool {
    geometry::hit_test(&annotation, x, y, tolerance_pt)
}

/// Returns a copy of the annotation shifted by (dx, dy) page points.
#[uniffi::export]
pub fn translate_annotation(annotation: AnnotationRecord, dx: f32, dy: f32) -> AnnotationRecord {
    geometry::translate(&annotation, dx, dy)
}

/// Erases the annotation under (x, y) within `radius_pt`, returning the remaining pieces.
#[uniffi::export]
pub fn erase_annotation(
    annotation: AnnotationRecord,
    x: f32,
    y: f32,
    radius_pt: f32,
) -> Vec<AnnotationRecord> {
    geometry::erase(&annotation, x, y, radius_pt)
}

/// Simplifies a stroke in page points with Ramer–Douglas–Peucker.
#[uniffi::export]
pub fn simplify_stroke(points: Vec<StrokePointRecord>, epsilon_pt: f32) -> Vec<StrokePointRecord> {
    geometry::simplify(&points, epsilon_pt)
}

/// Normalises text for search (Persian/Arabic letters, diacritics, digits, case, whitespace).
#[uniffi::export]
pub fn normalize_search(text: String) -> String {
    search::normalize_search(&text)
}

/// Returns true when `haystack` contains `needle` after search normalisation.
#[uniffi::export]
pub fn search_contains(haystack: String, needle: String) -> bool {
    search::search_contains(&haystack, &needle)
}

/// One entry of an archive listing.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ArchiveEntryRecord {
    /// Archive-native index, passed back to [`extract_archive_entry`].
    pub index: u32,
    /// Sanitised relative path with `/` separators.
    pub name: String,
    /// Unpacked size in bytes (0 for directories).
    pub size: u64,
    /// Packed size in bytes when the format stores it per entry, otherwise 0.
    pub compressed_size: u64,
    /// True for directory entries.
    pub is_dir: bool,
    /// True when the entry's data is encrypted.
    pub encrypted: bool,
}

/// A bounded archive listing returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ArchiveListingRecord {
    /// Canonical format id: `zip`, `7z`, `rar`, `tar`, `targz` or `gzip`.
    pub format: String,
    /// Entries in archive order.
    pub entries: Vec<ArchiveEntryRecord>,
    /// Sum of every listed entry's unpacked size in bytes.
    pub total_uncompressed: u64,
}

/// Lists the entries of an archive without extracting any data.
///
/// See [`archive::list`] for the safety contract. Exposed to Kotlin as `listArchive(bytes, format)`.
#[uniffi::export]
pub fn list_archive(bytes: Vec<u8>, format: String) -> Result<ArchiveListingRecord, PulpError> {
    let listing = archive::list(&bytes, &format)?;
    Ok(ArchiveListingRecord {
        format: listing.format,
        entries: listing
            .entries
            .into_iter()
            .map(|entry| ArchiveEntryRecord {
                index: entry.index,
                name: entry.name,
                size: entry.size,
                compressed_size: entry.compressed_size,
                is_dir: entry.is_dir,
                encrypted: entry.encrypted,
            })
            .collect(),
        total_uncompressed: listing.total_uncompressed,
    })
}

/// Extracts one archive entry into memory, bounded by the archive safety limits.
///
/// `index` is the value reported by [`list_archive`]. Exposed to Kotlin as
/// `extractArchiveEntry(bytes, format, index)`.
#[uniffi::export]
pub fn extract_archive_entry(
    bytes: Vec<u8>,
    format: String,
    index: u32,
) -> Result<Vec<u8>, PulpError> {
    archive::extract(&bytes, &format, index)
}

/// Extracts a reflowable document (EPUB, FB2, MOBI, HTML, RTF, Markdown, plain text) into chapters
/// and blocks. `file_name` is only used as a fallback title.
#[uniffi::export]
pub fn extract_reflow(
    bytes: Vec<u8>,
    format_id: String,
    file_name: String,
) -> Result<ReflowDocument, PulpError> {
    match format_id.as_str() {
        "docx" | "odt" => office::extract_office(&bytes, &format_id, &file_name),
        _ => reflow::extract(&bytes, &format_id, &file_name),
    }
}

/// Extracts a word-processing document (DOCX or ODT) into the reflow document model, including
/// tables as [`ReflowBlockKind::Table`] blocks and embedded images.
#[uniffi::export]
pub fn extract_office(
    bytes: Vec<u8>,
    format_id: String,
    file_name: String,
) -> Result<ReflowDocument, PulpError> {
    office::extract_office(&bytes, &format_id, &file_name)
}

/// Extracts a spreadsheet (XLSX, ODS, CSV or TSV) into rows of cell text.
#[uniffi::export]
pub fn extract_sheet(
    bytes: Vec<u8>,
    format_id: String,
    file_name: String,
) -> Result<SheetDocument, PulpError> {
    office::extract_sheet(&bytes, &format_id, &file_name)
}

/// Extracts a presentation (PPTX or ODP) into slides of titled blocks.
#[uniffi::export]
pub fn extract_slides(
    bytes: Vec<u8>,
    format_id: String,
    file_name: String,
) -> Result<SlideDeck, PulpError> {
    office::extract_slides(&bytes, &format_id, &file_name)
}

/// One full-text search result returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SearchHitRecord {
    /// Id of the matching document.
    pub doc_id: String,
    /// Display title of the matching document.
    pub title: String,
    /// Zero-based page (or chapter/sheet) index inside the document.
    pub page_index: u32,
    /// Short excerpt around the first match.
    pub snippet: String,
    /// Relevance score.
    pub score: u32,
    /// Total occurrences of all query terms on the page.
    pub matches: u32,
}

/// Inserts or replaces one document in the serialised search index (see [`index::upsert`]).
#[uniffi::export]
pub fn index_upsert(
    index_bytes: Vec<u8>,
    doc_id: String,
    title: String,
    pages: Vec<String>,
) -> Result<Vec<u8>, PulpError> {
    index::upsert(&index_bytes, &doc_id, &title, &pages)
}

/// Removes one document from the serialised search index (see [`index::remove`]).
#[uniffi::export]
pub fn index_remove(index_bytes: Vec<u8>, doc_id: String) -> Result<Vec<u8>, PulpError> {
    index::remove(&index_bytes, &doc_id)
}

/// Searches the serialised index for `query` (see [`index::search`]).
#[uniffi::export]
pub fn index_search(index_bytes: Vec<u8>, query: String, limit: u32) -> Vec<SearchHitRecord> {
    index::search(&index_bytes, &query, limit)
        .into_iter()
        .map(|hit| SearchHitRecord {
            doc_id: hit.doc_id,
            title: hit.title,
            page_index: hit.page_index,
            snippet: hit.snippet,
            score: hit.score,
            matches: hit.matches,
        })
        .collect()
}

/// Number of documents stored in the serialised index (see [`index::doc_count`]).
#[uniffi::export]
pub fn index_doc_count(index_bytes: Vec<u8>) -> u32 {
    index::doc_count(&index_bytes)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn core_version_should_be_semver() {
        let version = core_version();
        assert_eq!(version.split('.').count(), 3);
    }

    #[test]
    fn sniff_format_should_cap_header_at_8k() {
        // A PDF header placed after the 8 KiB cap must not be treated as a PDF.
        let mut bytes = vec![b'A'; 9000];
        bytes.extend_from_slice(b"%PDF-1.7\n");
        let info = sniff_format(bytes, "x.bin".into(), None);
        assert_ne!(info.id, "pdf");
    }

    #[test]
    fn exported_functions_should_delegate() {
        let info = sniff_format(
            b"%PDF-1.7\n".to_vec(),
            "doc.pdf".into(),
            Some("application/pdf".into()),
        );
        assert_eq!(info.id, "pdf");
        assert!(info.available_now);
        assert_eq!(normalize_search("كتاب ۱۲".into()), "کتاب 12");
        assert!(search_contains("کتاب‌های من".into(), "کتابها".into()));
        let rect = annotation_bounds(
            vec![StrokePointRecord {
                x: 1.0,
                y: 2.0,
                pressure: 0.5,
                tilt: 0.0,
                timestamp_ms: 0,
            }],
            vec![],
        );
        assert_eq!(rect.right, 1.0);
    }
}

/// One subtitle cue returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SubtitleCueRecord {
    /// Start time in milliseconds.
    pub start_ms: u64,
    /// End time in milliseconds.
    pub end_ms: u64,
    /// Cue text with markup stripped.
    pub text: String,
}

/// A parsed subtitle track returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SubtitleTrackRecord {
    /// Canonical format id: `srt` or `vtt`.
    pub format: String,
    /// Cues in file order.
    pub cues: Vec<SubtitleCueRecord>,
}

/// Parses an SRT or WebVTT subtitle payload (see [`subtitle::parse`]).
#[uniffi::export]
pub fn parse_subtitle(bytes: Vec<u8>, format: String) -> Result<SubtitleTrackRecord, PulpError> {
    let track = subtitle::parse(&bytes, &format)?;
    Ok(SubtitleTrackRecord {
        format: track.format,
        cues: track
            .cues
            .into_iter()
            .map(|cue| SubtitleCueRecord {
                start_ms: cue.start_ms,
                end_ms: cue.end_ms,
                text: cue.text,
            })
            .collect(),
    })
}

/// Token kinds for syntax highlighting in the code/text viewer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum CodeTokenKind {
    /// Unstyled text.
    Plain,
    /// Keyword or literal.
    Keyword,
    /// String literal.
    String,
    /// Numeric literal.
    Number,
    /// Comment.
    Comment,
    /// Object key or key-value key.
    Key,
    /// Markup tag name.
    Tag,
    /// Markup attribute name.
    Attribute,
}

/// One highlighted token returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CodeTokenRecord {
    /// Token kind.
    pub kind: CodeTokenKind,
    /// Token text (never empty).
    pub text: String,
}

/// One highlighted line returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CodeLineRecord {
    /// Tokens in visual order.
    pub tokens: Vec<CodeTokenRecord>,
}

/// Picks a highlighting language from a file name/extension and optional MIME type.
#[uniffi::export]
pub fn detect_code_language(name: String, mime: Option<String>) -> String {
    code::language_for(&name, mime.as_deref())
}

/// Highlights text line by line for the given language id.
#[uniffi::export]
pub fn highlight_code(text: String, language: String) -> Vec<CodeLineRecord> {
    code::highlight(&text, &language)
        .into_iter()
        .map(|line| CodeLineRecord {
            tokens: line
                .tokens
                .into_iter()
                .map(|token| CodeTokenRecord {
                    kind: match token.kind {
                        TokenKind::Plain => CodeTokenKind::Plain,
                        TokenKind::Keyword => CodeTokenKind::Keyword,
                        TokenKind::String => CodeTokenKind::String,
                        TokenKind::Number => CodeTokenKind::Number,
                        TokenKind::Comment => CodeTokenKind::Comment,
                        TokenKind::Key => CodeTokenKind::Key,
                        TokenKind::Tag => CodeTokenKind::Tag,
                        TokenKind::Attribute => CodeTokenKind::Attribute,
                    },
                    text: token.text,
                })
                .collect(),
        })
        .collect()
}

/// JSON value kinds in the outline tree.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum JsonOutlineKind {
    /// JSON object.
    Object,
    /// JSON array.
    Array,
    /// JSON string.
    String,
    /// JSON number.
    Number,
    /// JSON boolean.
    Bool,
    /// JSON null.
    Null,
}

/// One node of the flat JSON outline returned to Kotlin.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct JsonOutlineNodeRecord {
    /// Stable node id (also its position in the list).
    pub id: u32,
    /// Parent node id; `u32::MAX` for the root.
    pub parent: u32,
    /// Nesting depth (0 for the root).
    pub depth: u32,
    /// Object key, array index (`[0]`) or `$` for the root.
    pub key: String,
    /// Value kind.
    pub kind: JsonOutlineKind,
    /// Short one-line preview of the value.
    pub summary: String,
    /// True for objects and arrays that have children.
    pub expandable: bool,
}

/// Flattens a JSON document into parent-linked outline nodes (see [`code::json_outline`]).
#[uniffi::export]
pub fn json_outline(text: String) -> Result<Vec<JsonOutlineNodeRecord>, PulpError> {
    let nodes = code::json_outline(&text)?;
    Ok(nodes
        .into_iter()
        .map(|node| JsonOutlineNodeRecord {
            id: node.id,
            parent: node.parent,
            depth: node.depth,
            key: node.key,
            kind: match node.kind {
                NodeKind::Object => JsonOutlineKind::Object,
                NodeKind::Array => JsonOutlineKind::Array,
                NodeKind::String => JsonOutlineKind::String,
                NodeKind::Number => JsonOutlineKind::Number,
                NodeKind::Bool => JsonOutlineKind::Bool,
                NodeKind::Null => JsonOutlineKind::Null,
            },
            summary: node.summary,
            expandable: node.expandable,
        })
        .collect())
}
