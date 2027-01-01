//! Reflowable document extraction for Pulp's non-PDF readers.
//!
//! Supports EPUB, FB2, MOBI (PalmDOC), HTML/XHTML, RTF, Markdown and plain text. Every parser is
//! total over arbitrary bytes: malformed input degrades to whatever text could be recovered and
//! hard caps keep memory bounded.

use crate::error::PulpError;
use std::io::{Cursor, Read};

/// Largest accepted reflowable input (bytes).
pub const MAX_INPUT_BYTES: usize = 64 * 1024 * 1024;
/// Largest number of blocks kept in one document.
pub const MAX_BLOCKS: usize = 60_000;
/// Largest number of chapters kept in one document.
pub const MAX_CHAPTERS: usize = 2_000;
/// Largest number of text characters kept in one document.
pub const MAX_TEXT_CHARS: usize = 8_000_000;
/// Largest number of embedded images returned.
pub const MAX_IMAGES: usize = 60;
/// Largest single embedded image (bytes).
pub const MAX_IMAGE_BYTES: usize = 3 * 1024 * 1024;
/// Largest total of embedded image bytes returned.
pub const MAX_TOTAL_IMAGE_BYTES: usize = 12 * 1024 * 1024;

/// Kind of a reflowable block.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ReflowBlockKind {
    /// Section heading; [`ReflowBlock::level`] is 1–6.
    Heading,
    /// Body paragraph.
    Paragraph,
    /// Quoted passage.
    Quote,
    /// Preformatted / code block.
    Code,
    /// List item; [`ReflowBlock::level`] is the nesting depth.
    ListItem,
    /// Embedded image; [`ReflowBlock::image_name`] names an entry in [`ReflowDocument::images`].
    Image,
    /// Horizontal rule / scene break.
    Rule,
    /// Table; [`ReflowBlock::text`] holds rows separated by `\n` and cells by `\t`.
    Table,
}

/// One block of reflowable content.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ReflowBlock {
    /// Block kind.
    pub kind: ReflowBlockKind,
    /// Plain text of the block (empty for images and rules).
    pub text: String,
    /// Heading level, list depth or 0.
    pub level: i32,
    /// Image name for [`ReflowBlockKind::Image`] blocks.
    pub image_name: Option<String>,
}

/// A chapter (or spine document) of a reflowable book.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ReflowChapter {
    /// Chapter title shown in the contents panel.
    pub title: String,
    /// Blocks in reading order.
    pub blocks: Vec<ReflowBlock>,
}

/// An embedded image extracted from the document.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ReflowImage {
    /// Name referenced by image blocks.
    pub name: String,
    /// MIME type guessed from the name.
    pub mime: String,
    /// Raw image bytes.
    pub data: Vec<u8>,
}

/// A fully extracted reflowable document.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ReflowDocument {
    /// Machine format id (`epub`, `fb2`, `mobi`, `html`, `rtf`, `markdown`, `txt`).
    pub format_id: String,
    /// Book title (from metadata or the file name).
    pub title: String,
    /// Book author when known.
    pub author: String,
    /// Chapters in reading order.
    pub chapters: Vec<ReflowChapter>,
    /// Embedded images referenced by image blocks.
    pub images: Vec<ReflowImage>,
}

pub(crate) struct Builder {
    format_id: String,
    pub(crate) title: String,
    pub(crate) author: String,
    chapters: Vec<ReflowChapter>,
    blocks: Vec<ReflowBlock>,
    chapter_title: String,
    chars: usize,
    images: Vec<ReflowImage>,
    image_bytes: usize,
    full: bool,
}

impl Builder {
    pub(crate) fn new(format_id: &str, file_name: &str) -> Self {
        let title = file_stem(file_name);
        Builder {
            format_id: format_id.to_string(),
            title: title.clone(),
            author: String::new(),
            chapters: Vec::new(),
            blocks: Vec::new(),
            chapter_title: title,
            chars: 0,
            images: Vec::new(),
            image_bytes: 0,
            full: false,
        }
    }

    pub(crate) fn push(
        &mut self,
        kind: ReflowBlockKind,
        text: String,
        level: i32,
        image_name: Option<String>,
    ) {
        if self.full || self.blocks.len() >= MAX_BLOCKS || self.chapters.len() >= MAX_CHAPTERS {
            self.full = true;
            return;
        }
        let trimmed = if matches!(kind, ReflowBlockKind::Code | ReflowBlockKind::Table) {
            text.trim_matches('\n').to_string()
        } else {
            text.trim().to_string()
        };
        if matches!(
            kind,
            ReflowBlockKind::Heading
                | ReflowBlockKind::Paragraph
                | ReflowBlockKind::Quote
                | ReflowBlockKind::ListItem
        ) && trimmed.is_empty()
        {
            return;
        }
        if self.chars + trimmed.len() > MAX_TEXT_CHARS {
            self.full = true;
            return;
        }
        self.chars += trimmed.len();
        self.blocks.push(ReflowBlock {
            kind,
            text: trimmed,
            level,
            image_name,
        });
    }

    pub(crate) fn start_chapter(&mut self, title: String) {
        if self.blocks.is_empty() {
            if !title.trim().is_empty() {
                self.chapter_title = title.trim().to_string();
            }
            return;
        }
        if self.chapters.len() >= MAX_CHAPTERS {
            self.full = true;
            return;
        }
        let blocks = std::mem::take(&mut self.blocks);
        self.chapters.push(ReflowChapter {
            title: self.chapter_title.clone(),
            blocks,
        });
        let next = title.trim();
        self.chapter_title = if next.is_empty() {
            self.title.clone()
        } else {
            next.to_string()
        };
    }

    pub(crate) fn add_image(&mut self, name: String, mime: String, data: Vec<u8>) {
        if self.images.len() >= MAX_IMAGES
            || data.len() > MAX_IMAGE_BYTES
            || self.image_bytes + data.len() > MAX_TOTAL_IMAGE_BYTES
        {
            return;
        }
        if self.images.iter().any(|img| img.name == name) {
            return;
        }
        self.image_bytes += data.len();
        self.images.push(ReflowImage { name, mime, data });
    }

    pub(crate) fn finish(mut self) -> ReflowDocument {
        if !self.blocks.is_empty() && self.chapters.len() < MAX_CHAPTERS {
            let blocks = std::mem::take(&mut self.blocks);
            self.chapters.push(ReflowChapter {
                title: self.chapter_title.clone(),
                blocks,
            });
        }
        if self.chapters.is_empty() {
            self.chapters.push(ReflowChapter {
                title: self.title.clone(),
                blocks: Vec::new(),
            });
        }
        if self.title.trim().is_empty() {
            self.title = "Untitled".to_string();
        }
        ReflowDocument {
            format_id: self.format_id,
            title: self.title,
            author: self.author,
            chapters: self.chapters,
            images: self.images,
        }
    }
}

pub(crate) fn file_stem(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name);
    let stem = match base.rfind('.') {
        Some(idx) if idx > 0 => &base[..idx],
        _ => base,
    };
    stem.trim().to_string()
}

pub(crate) fn basename(path: &str) -> String {
    let cleaned = path.split(['#', '?']).next().unwrap_or(path);
    cleaned
        .rsplit(['/', '\\'])
        .next()
        .unwrap_or(cleaned)
        .trim()
        .to_string()
}

/// Pairs bytes into UTF-16 code units (little- or big-endian), ignoring a trailing odd byte.
fn utf16_units(bytes: &[u8], little_endian: bool) -> Vec<u16> {
    let mut units = Vec::with_capacity(bytes.len() / 2);
    let mut i = 0;
    while i + 1 < bytes.len() {
        let pair = [bytes[i], bytes[i + 1]];
        units.push(if little_endian {
            u16::from_le_bytes(pair)
        } else {
            u16::from_be_bytes(pair)
        });
        i += 2;
    }
    units
}

/// Decodes bytes into text, honouring UTF-8/UTF-16 BOMs and replacing invalid sequences.
pub fn decode_text(bytes: &[u8]) -> String {
    if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
        return String::from_utf8_lossy(&bytes[3..]).into_owned();
    }
    if bytes.len() >= 2 && bytes[0] == 0xFF && bytes[1] == 0xFE {
        return String::from_utf16_lossy(&utf16_units(&bytes[2..], true));
    }
    if bytes.len() >= 2 && bytes[0] == 0xFE && bytes[1] == 0xFF {
        return String::from_utf16_lossy(&utf16_units(&bytes[2..], false));
    }
    match std::str::from_utf8(bytes) {
        Ok(s) => s.to_string(),
        Err(_) => String::from_utf8_lossy(bytes).into_owned(),
    }
}

pub(crate) fn normalize_newlines(text: &str) -> String {
    text.replace("\r\n", "\n").replace('\r', "\n")
}

pub(crate) fn collapse_ws(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut last_space = false;
    for ch in text.chars() {
        if ch.is_whitespace() {
            if !last_space && !out.is_empty() {
                out.push(' ');
            }
            last_space = true;
        } else {
            out.push(ch);
            last_space = false;
        }
    }
    out.trim_end().to_string()
}

/// Decodes common HTML/XML character references.
pub fn decode_entities(input: &str) -> String {
    if !input.contains('&') {
        return input.to_string();
    }
    let mut out = String::with_capacity(input.len());
    let mut rest = input;
    while let Some(pos) = rest.find('&') {
        out.push_str(&rest[..pos]);
        let after = &rest[pos..];
        let end = after.find(';').filter(|&idx| idx > 1 && idx <= 10);
        let Some(end) = end else {
            out.push('&');
            rest = &after[1..];
            continue;
        };
        let entity = &after[1..end];
        let replacement: Option<String> = match entity {
            "amp" => Some("&".into()),
            "lt" => Some("<".into()),
            "gt" => Some(">".into()),
            "quot" => Some("\"".into()),
            "apos" => Some("'".into()),
            "nbsp" => Some(" ".into()),
            "mdash" => Some("—".into()),
            "ndash" => Some("–".into()),
            "hellip" => Some("…".into()),
            "lsquo" => Some("‘".into()),
            "rsquo" => Some("’".into()),
            "ldquo" => Some("“".into()),
            "rdquo" => Some("”".into()),
            "copy" => Some("©".into()),
            "reg" => Some("®".into()),
            "trade" => Some("™".into()),
            "zwnj" => Some("\u{200C}".into()),
            "zwj" => Some("\u{200D}".into()),
            _ => {
                let code = if let Some(hex) = entity
                    .strip_prefix("#x")
                    .or_else(|| entity.strip_prefix("#X"))
                {
                    u32::from_str_radix(hex, 16).ok()
                } else if let Some(dec) = entity.strip_prefix('#') {
                    dec.parse::<u32>().ok()
                } else {
                    None
                };
                code.and_then(char::from_u32)
                    .filter(|c| *c != '\0')
                    .map(|c| c.to_string())
            }
        };
        match replacement {
            Some(text) => {
                out.push_str(&text);
                rest = &after[end + 1..];
            }
            None => {
                out.push('&');
                rest = &after[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

/// Extracts a reflowable document of `format_id` from raw file bytes.
///
/// `file_name` is only used as a fallback title when the document has no metadata.
pub fn extract(
    bytes: &[u8],
    format_id: &str,
    file_name: &str,
) -> Result<ReflowDocument, PulpError> {
    if bytes.is_empty() {
        return Err(PulpError::ReflowCorrupt);
    }
    if bytes.len() > MAX_INPUT_BYTES {
        return Err(PulpError::ReflowTooLarge);
    }
    match format_id {
        "txt" | "text" => Ok(parse_plain_text(bytes, file_name)),
        "markdown" | "md" => Ok(parse_markdown(bytes, file_name)),
        "html" | "xhtml" | "htm" => Ok(parse_html(bytes, file_name)),
        "rtf" => Ok(parse_rtf(bytes, file_name)),
        "fb2" => Ok(parse_fb2(bytes, file_name)),
        "mobi" | "azw" | "azw3" => parse_mobi(bytes, file_name),
        "epub" => parse_epub(bytes, file_name),
        _ => Err(PulpError::ReflowUnsupported),
    }
}

// ---------------------------------------------------------------------------------------------
// Plain text
// ---------------------------------------------------------------------------------------------

fn parse_plain_text(bytes: &[u8], file_name: &str) -> ReflowDocument {
    let text = normalize_newlines(&decode_text(bytes));
    let mut b = Builder::new("txt", file_name);
    let mut paragraph = String::new();
    let flush = |b: &mut Builder, paragraph: &mut String| {
        if paragraph.trim().is_empty() {
            paragraph.clear();
            return;
        }
        let joined = collapse_ws(paragraph);
        paragraph.clear();
        if is_chapter_heading(&joined) {
            b.start_chapter(joined.clone());
            b.push(ReflowBlockKind::Heading, joined, 1, None);
        } else {
            b.push(ReflowBlockKind::Paragraph, joined, 0, None);
        }
    };
    for line in text.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            flush(&mut b, &mut paragraph);
        } else {
            if !paragraph.is_empty() {
                paragraph.push(' ');
            }
            paragraph.push_str(trimmed);
            if paragraph.len() > 20_000 {
                flush(&mut b, &mut paragraph);
            }
        }
    }
    flush(&mut b, &mut paragraph);
    b.finish()
}

fn is_chapter_heading(line: &str) -> bool {
    let t = line.trim();
    if t.is_empty() || t.chars().count() > 80 {
        return false;
    }
    let lower = t.to_lowercase();
    lower.starts_with("chapter ")
        || t.starts_with("فصل ")
        || t.starts_with("باب ")
        || t.starts_with("بخش ")
}

// ---------------------------------------------------------------------------------------------
// Markdown
// ---------------------------------------------------------------------------------------------

fn strip_inline_markdown(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut chars = input.chars().peekable();
    while let Some(ch) = chars.next() {
        match ch {
            '`' | '*' | '_' | '~' => {}
            '[' => {
                let mut label = String::new();
                let mut depth = 1;
                for c in chars.by_ref() {
                    if c == '[' {
                        depth += 1;
                        label.push(c);
                    } else if c == ']' {
                        depth -= 1;
                        if depth == 0 {
                            break;
                        }
                        label.push(c);
                    } else {
                        label.push(c);
                    }
                }
                if chars.peek() == Some(&'(') {
                    let mut paren = 0;
                    for c in chars.by_ref() {
                        if c == '(' {
                            paren += 1;
                        } else if c == ')' {
                            paren -= 1;
                            if paren == 0 {
                                break;
                            }
                        }
                    }
                }
                out.push_str(&label);
            }
            '!' => {
                // Image syntax `![alt](src)` becomes just its alt text when inline.
                if chars.peek() == Some(&'[') {
                    chars.next();
                    let mut alt = String::new();
                    let mut depth = 1;
                    for c in chars.by_ref() {
                        if c == '[' {
                            depth += 1;
                        } else if c == ']' {
                            depth -= 1;
                            if depth == 0 {
                                break;
                            }
                        }
                        alt.push(c);
                    }
                    if chars.peek() == Some(&'(') {
                        let mut paren = 0;
                        for c in chars.by_ref() {
                            if c == '(' {
                                paren += 1;
                            } else if c == ')' {
                                paren -= 1;
                                if paren == 0 {
                                    break;
                                }
                            }
                        }
                    }
                    out.push_str(&alt);
                } else {
                    out.push('!');
                }
            }
            '<' => {
                let mut tag = String::new();
                for c in chars.by_ref() {
                    if c == '>' {
                        break;
                    }
                    tag.push(c);
                }
                let _ = tag;
            }
            other => out.push(other),
        }
    }
    decode_entities(&out)
}

fn parse_markdown(bytes: &[u8], file_name: &str) -> ReflowDocument {
    let text = normalize_newlines(&decode_text(bytes));
    let mut b = Builder::new("markdown", file_name);
    let mut paragraph = String::new();
    let mut code = String::new();
    let mut in_code = false;
    let mut first_h1 = true;

    fn flush_paragraph(b: &mut Builder, paragraph: &mut String) {
        let joined = collapse_ws(paragraph);
        paragraph.clear();
        if joined.is_empty() {
            return;
        }
        let cleaned = strip_inline_markdown(&joined);
        if !cleaned.trim().is_empty() {
            b.push(ReflowBlockKind::Paragraph, cleaned, 0, None);
        }
    }

    for line in text.lines() {
        let trimmed_start = line.trim_start();
        if in_code {
            if trimmed_start.starts_with("```") || trimmed_start.starts_with("~~~") {
                in_code = false;
                b.push(ReflowBlockKind::Code, std::mem::take(&mut code), 0, None);
            } else {
                code.push_str(line);
                code.push('\n');
            }
            continue;
        }
        if trimmed_start.starts_with("```") || trimmed_start.starts_with("~~~") {
            flush_paragraph(&mut b, &mut paragraph);
            in_code = true;
            continue;
        }
        let trimmed = line.trim();
        if trimmed.is_empty() {
            flush_paragraph(&mut b, &mut paragraph);
            continue;
        }
        if trimmed.starts_with('#') {
            let level = trimmed.chars().take_while(|c| *c == '#').count();
            if (1..=6).contains(&level) {
                flush_paragraph(&mut b, &mut paragraph);
                let title_text = trimmed[level..].trim().to_string();
                let cleaned = strip_inline_markdown(&title_text);
                if level == 1 {
                    if first_h1 {
                        first_h1 = false;
                        if !cleaned.is_empty() {
                            b.title = cleaned.clone();
                        }
                    }
                    b.start_chapter(cleaned.clone());
                }
                b.push(ReflowBlockKind::Heading, cleaned, level as i32, None);
                continue;
            }
        }
        if (trimmed.starts_with("---") || trimmed.starts_with("***") || trimmed.starts_with("___"))
            && trimmed
                .chars()
                .all(|c| c == trimmed.chars().next().unwrap_or('-'))
        {
            flush_paragraph(&mut b, &mut paragraph);
            b.push(ReflowBlockKind::Rule, String::new(), 0, None);
            continue;
        }
        if let Some(rest) = trimmed.strip_prefix('>') {
            flush_paragraph(&mut b, &mut paragraph);
            let cleaned = strip_inline_markdown(rest.trim());
            b.push(ReflowBlockKind::Quote, cleaned, 0, None);
            continue;
        }
        let indent = line.chars().take_while(|c| *c == ' ' || *c == '\t').count();
        let bullet = trimmed
            .strip_prefix("- ")
            .or_else(|| trimmed.strip_prefix("* "))
            .or_else(|| trimmed.strip_prefix("+ "))
            .map(|s| s.to_string())
            .or_else(|| {
                let digits: String = trimmed.chars().take_while(|c| c.is_ascii_digit()).collect();
                if !digits.is_empty() && trimmed[digits.len()..].starts_with(". ") {
                    Some(trimmed[digits.len() + 2..].to_string())
                } else {
                    None
                }
            });
        if let Some(item) = bullet {
            flush_paragraph(&mut b, &mut paragraph);
            let list_level = (indent / 2) as i32;
            let cleaned = strip_inline_markdown(&item);
            b.push(ReflowBlockKind::ListItem, cleaned, list_level, None);
            continue;
        }
        if let Some(rest) = trimmed.strip_prefix("![") {
            if let Some(end) = rest.find("](") {
                let alt = &rest[..end];
                let src = rest[end + 2..].trim_end_matches(')');
                flush_paragraph(&mut b, &mut paragraph);
                let name = basename(src);
                if !name.is_empty() {
                    b.push(
                        ReflowBlockKind::Image,
                        alt.trim().to_string(),
                        0,
                        Some(name),
                    );
                    continue;
                }
            }
        }
        if !paragraph.is_empty() {
            paragraph.push(' ');
        }
        paragraph.push_str(trimmed);
    }
    if in_code {
        b.push(ReflowBlockKind::Code, code, 0, None);
    }
    flush_paragraph(&mut b, &mut paragraph);
    b.finish()
}

// ---------------------------------------------------------------------------------------------
// HTML / XHTML (also used for EPUB spine documents and MOBI text)
// ---------------------------------------------------------------------------------------------

struct HtmlText {
    title: String,
    author: String,
    blocks: Vec<RawBlock>,
}

struct RawBlock {
    kind: ReflowBlockKind,
    text: String,
    level: i32,
    image: Option<String>,
}

fn parse_html_events(html: &str) -> HtmlText {
    let mut result = HtmlText {
        title: String::new(),
        author: String::new(),
        blocks: Vec::new(),
    };
    let bytes = html.as_bytes();
    let mut i = 0usize;
    let mut text_buf = String::new();
    let mut block_kind: Option<(ReflowBlockKind, i32)> = None;
    let mut skip_depth = 0usize;
    let mut in_title = false;
    let mut list_depth: i32 = 0;
    let mut in_author = false;

    let flush = |result: &mut HtmlText,
                 text_buf: &mut String,
                 block_kind: &mut Option<(ReflowBlockKind, i32)>| {
        let raw = std::mem::take(text_buf);
        if let Some((kind, level)) = block_kind.take() {
            let text = if kind == ReflowBlockKind::Code {
                raw.trim_matches('\n').to_string()
            } else {
                collapse_ws(&raw)
            };
            let cleaned = if kind == ReflowBlockKind::Code {
                text
            } else {
                decode_entities(&text)
            };
            if !cleaned.trim().is_empty() {
                result.blocks.push(RawBlock {
                    kind,
                    text: cleaned,
                    level,
                    image: None,
                });
            }
        } else {
            let cleaned = decode_entities(&collapse_ws(&raw));
            if !cleaned.is_empty() {
                result.blocks.push(RawBlock {
                    kind: ReflowBlockKind::Paragraph,
                    text: cleaned,
                    level: 0,
                    image: None,
                });
            }
        }
    };

    while i < bytes.len() {
        let ch = bytes[i] as char;
        if ch == '<' {
            // Comment / declaration / processing instruction
            if html[i..].starts_with("<!--") {
                if let Some(end) = html[i + 4..].find("-->") {
                    i += 4 + end + 3;
                } else {
                    break;
                }
                continue;
            }
            if html[i..].starts_with("<!") || html[i..].starts_with("<?") {
                if let Some(end) = html[i..].find('>') {
                    i += end + 1;
                } else {
                    break;
                }
                continue;
            }
            let Some(close_rel) = html[i..].find('>') else {
                break;
            };
            let tag_body = &html[i + 1..i + close_rel];
            i += close_rel + 1;
            let self_closing = tag_body.trim_end().ends_with('/');
            let body = tag_body.trim_end().trim_end_matches('/').trim();
            let closing = body.starts_with('/');
            let name_part = if closing { &body[1..] } else { body };
            let name_end = name_part
                .find(|c: char| c.is_whitespace() || c == '/')
                .unwrap_or(name_part.len());
            let tag = name_part[..name_end].to_ascii_lowercase();
            let attrs = &name_part[name_end..];

            if closing {
                match tag.as_str() {
                    "script" | "style" | "svg" | "head" | "noscript" | "template" => {
                        skip_depth = skip_depth.saturating_sub(1)
                    }
                    "title" => {
                        in_title = false;
                        let t = collapse_ws(&text_buf);
                        text_buf.clear();
                        if result.title.is_empty() {
                            result.title = decode_entities(&t);
                        }
                    }
                    "author" => {
                        in_author = false;
                        let t = collapse_ws(&text_buf);
                        text_buf.clear();
                        if result.author.is_empty() {
                            result.author = decode_entities(&t);
                        }
                    }
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "blockquote" | "pre" | "li"
                    | "div" | "section" | "article" | "header" | "footer" | "main" | "dd"
                    | "dt" | "figcaption" | "td" | "th" => {
                        flush(&mut result, &mut text_buf, &mut block_kind);
                    }
                    "ul" | "ol" => {
                        flush(&mut result, &mut text_buf, &mut block_kind);
                        list_depth = (list_depth - 1).max(0);
                    }
                    _ => {}
                }
                continue;
            }

            match tag.as_str() {
                "script" | "style" | "svg" | "noscript" | "template" => {
                    if !self_closing {
                        skip_depth += 1;
                    }
                    continue;
                }
                "head" => {
                    if !self_closing {
                        skip_depth += 1;
                    }
                    continue;
                }
                "title" => {
                    in_title = true;
                    text_buf.clear();
                    continue;
                }
                "author" => {
                    in_author = true;
                    text_buf.clear();
                    continue;
                }
                _ => {}
            }
            if skip_depth > 0 {
                continue;
            }
            match tag.as_str() {
                "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    let level = tag[1..].parse::<i32>().unwrap_or(1);
                    block_kind = Some((ReflowBlockKind::Heading, level));
                }
                "p" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    block_kind = Some((ReflowBlockKind::Paragraph, 0));
                }
                "blockquote" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    block_kind = Some((ReflowBlockKind::Quote, 0));
                }
                "pre" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    block_kind = Some((ReflowBlockKind::Code, 0));
                }
                "li" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    block_kind = Some((ReflowBlockKind::ListItem, list_depth));
                }
                "ul" | "ol" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    if !self_closing {
                        list_depth += 1;
                    }
                }
                "div" | "section" | "article" | "header" | "footer" | "main" | "aside"
                | "figure" | "figcaption" | "table" | "tr" | "dd" | "dt" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                }
                "br" => {
                    text_buf.push(' ');
                }
                "hr" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    result.blocks.push(RawBlock {
                        kind: ReflowBlockKind::Rule,
                        text: String::new(),
                        level: 0,
                        image: None,
                    });
                }
                "img" => {
                    if let Some(src) = attr_value(attrs, "src") {
                        let name = basename(&src);
                        if !name.is_empty() {
                            flush(&mut result, &mut text_buf, &mut block_kind);
                            result.blocks.push(RawBlock {
                                kind: ReflowBlockKind::Image,
                                text: attr_value(attrs, "alt").unwrap_or_default(),
                                level: 0,
                                image: Some(name),
                            });
                        }
                    }
                }
                "td" | "th" => {
                    flush(&mut result, &mut text_buf, &mut block_kind);
                    block_kind = Some((ReflowBlockKind::Paragraph, 0));
                }
                _ => {}
            }
            continue;
        }
        // Text run
        let next = html[i..].find('<').map(|p| i + p).unwrap_or(bytes.len());
        let chunk = &html[i..next];
        i = next;
        if in_title || in_author {
            text_buf.push_str(chunk);
            continue;
        }
        if skip_depth > 0 {
            continue;
        }
        text_buf.push_str(&decode_entities(chunk));
    }
    if !text_buf.is_empty() || block_kind.is_some() {
        flush(&mut result, &mut text_buf, &mut block_kind);
    }
    result
}

pub(crate) fn attr_value(attrs: &str, name: &str) -> Option<String> {
    let lower = attrs.to_ascii_lowercase();
    let mut search_from = 0usize;
    while let Some(pos) = lower[search_from..].find(name) {
        let start = search_from + pos;
        let prev = if start == 0 {
            b' '
        } else {
            lower.as_bytes()[start - 1]
        };
        let before_ok = prev.is_ascii_whitespace() || prev == b':';
        let after = start + name.len();
        let rest = attrs[after..].trim_start();
        if before_ok && rest.starts_with('=') {
            let value = rest[1..].trim_start();
            let quote = value.chars().next()?;
            if quote == '"' || quote == '\'' {
                let end = value[1..].find(quote)?;
                return Some(decode_entities(&value[1..1 + end]));
            }
            let end = value
                .find(|c: char| c.is_whitespace())
                .unwrap_or(value.len());
            return Some(decode_entities(&value[..end]));
        }
        search_from = after;
        if search_from >= lower.len() {
            break;
        }
    }
    None
}

fn parse_html(bytes: &[u8], file_name: &str) -> ReflowDocument {
    let html = normalize_newlines(&decode_text(bytes));
    let parsed = parse_html_events(&html);
    let mut b = Builder::new("html", file_name);
    if !parsed.title.trim().is_empty() {
        b.title = parsed.title.trim().to_string();
        b.chapter_title = b.title.clone();
    }
    b.author = parsed.author.trim().to_string();
    let mut started = false;
    for block in parsed.blocks {
        if block.kind == ReflowBlockKind::Heading && block.level <= 1 {
            if started {
                b.start_chapter(block.text.clone());
            } else {
                if b.title.is_empty() || b.title == file_stem(file_name) {
                    b.title = block.text.clone();
                }
                b.chapter_title = block.text.clone();
                started = true;
            }
        } else if !started {
            started = true;
        }
        b.push(block.kind, block.text, block.level, block.image);
    }
    b.finish()
}

// ---------------------------------------------------------------------------------------------
// RTF
// ---------------------------------------------------------------------------------------------

fn parse_rtf(bytes: &[u8], file_name: &str) -> ReflowDocument {
    let raw = decode_text(bytes);
    let mut b = Builder::new("rtf", file_name);
    let mut paragraph = String::new();
    let mut skip_group = false;
    let mut stack: Vec<bool> = Vec::new(); // true = group was skipped
    let mut skip_uc = 1usize;
    let mut chars = raw.chars().peekable();
    let mut pending_hex: Vec<u8> = Vec::new();

    let flush_paragraph = |b: &mut Builder, paragraph: &mut String| {
        let joined = collapse_ws(paragraph);
        paragraph.clear();
        if joined.is_empty() {
            return;
        }
        if is_chapter_heading(&joined) {
            b.start_chapter(joined.clone());
            b.push(ReflowBlockKind::Heading, joined, 1, None);
        } else {
            b.push(ReflowBlockKind::Paragraph, joined, 0, None);
        }
    };
    let flush_hex = |paragraph: &mut String, pending: &mut Vec<u8>| {
        if !pending.is_empty() {
            for byte in pending.iter() {
                paragraph.push(cp1252_char(*byte));
            }
            pending.clear();
        }
    };

    while let Some(ch) = chars.next() {
        match ch {
            '{' => {
                flush_hex(&mut paragraph, &mut pending_hex);
                stack.push(skip_group);
            }
            '}' => {
                flush_hex(&mut paragraph, &mut pending_hex);
                skip_group = stack.pop().unwrap_or(false);
            }
            '\\' => {
                let Some(&next) = chars.peek() else { break };
                if next == '\\' || next == '{' || next == '}' {
                    chars.next();
                    if !skip_group {
                        paragraph.push(next);
                    }
                    continue;
                }
                if next == '\'' {
                    chars.next();
                    let h1 = chars.next().unwrap_or('0');
                    let h2 = chars.next().unwrap_or('0');
                    if !skip_group {
                        if let Ok(byte) = u8::from_str_radix(&format!("{h1}{h2}"), 16) {
                            pending_hex.push(byte);
                        }
                    }
                    continue;
                }
                if next == '*' {
                    chars.next();
                    skip_group = true;
                    continue;
                }
                if next == '~' {
                    chars.next();
                    if !skip_group {
                        paragraph.push(' ');
                    }
                    continue;
                }
                if next == '-' || next == '_' {
                    chars.next();
                    continue;
                }
                // control word
                let mut word = String::new();
                while let Some(&c) = chars.peek() {
                    if c.is_ascii_alphabetic() {
                        word.push(c);
                        chars.next();
                    } else {
                        break;
                    }
                }
                let mut param = String::new();
                if chars.peek() == Some(&'-') {
                    param.push('-');
                    chars.next();
                }
                while let Some(&c) = chars.peek() {
                    if c.is_ascii_digit() {
                        param.push(c);
                        chars.next();
                    } else {
                        break;
                    }
                }
                if chars.peek() == Some(&' ') {
                    chars.next();
                }
                let number: i32 = param.parse().unwrap_or(0);
                match word.as_str() {
                    "fonttbl" | "colortbl" | "stylesheet" | "info" | "pict" | "header"
                    | "footer" | "headerl" | "headerr" | "footerl" | "footerr" | "listtable"
                    | "listoverridetable" | "revtbl" | "rsidtbl" | "generator" | "xmlnstbl"
                    | "themedata" | "colorschememapping" | "latentstyles" | "datastore"
                    | "fldinst" | "object" | "shp" | "shpinst" | "blipuid" => {
                        skip_group = true;
                    }
                    "par" | "sect" | "page" if !skip_group => {
                        flush_hex(&mut paragraph, &mut pending_hex);
                        flush_paragraph(&mut b, &mut paragraph);
                    }
                    "line" if !skip_group => {
                        flush_hex(&mut paragraph, &mut pending_hex);
                        paragraph.push(' ');
                    }
                    "tab" if !skip_group => {
                        paragraph.push(' ');
                    }
                    "uc" => {
                        skip_uc = number.max(0) as usize;
                    }
                    "u" if !skip_group => {
                        flush_hex(&mut paragraph, &mut pending_hex);
                        let code = if number < 0 { number + 65536 } else { number } as u32;
                        if let Some(c) = char::from_u32(code) {
                            paragraph.push(c);
                        }
                        for _ in 0..skip_uc {
                            match chars.peek() {
                                Some(&'\\') => {
                                    // Skip a fallback control symbol like \'hh
                                    chars.next();
                                    if chars.peek() == Some(&'\'') {
                                        chars.next();
                                        chars.next();
                                        chars.next();
                                    }
                                }
                                Some(_) => {
                                    chars.next();
                                }
                                None => break,
                            }
                        }
                    }
                    _ => {}
                }
            }
            '\n' | '\r' => {}
            other => {
                if !skip_group {
                    flush_hex(&mut paragraph, &mut pending_hex);
                    paragraph.push(other);
                }
            }
        }
    }
    flush_paragraph(&mut b, &mut paragraph);
    b.finish()
}

// ---------------------------------------------------------------------------------------------
// FB2
// ---------------------------------------------------------------------------------------------

fn parse_fb2(bytes: &[u8], file_name: &str) -> ReflowDocument {
    let xml = normalize_newlines(&decode_text(bytes));
    let mut b = Builder::new("fb2", file_name);
    let mut text_buf = String::new();
    let mut current: Option<(ReflowBlockKind, i32)> = None;
    let mut in_title = false;
    let mut chapter_started = false;
    let mut author_parts: Vec<String> = Vec::new();
    let mut capture: Option<&str> = None;
    let mut capture_buf = String::new();
    let mut chapter_title = String::new();
    let mut skip_depth = 0usize;

    let flush = |b: &mut Builder,
                 text_buf: &mut String,
                 current: &mut Option<(ReflowBlockKind, i32)>,
                 in_title: bool| {
        let raw = std::mem::take(text_buf);
        let cleaned = decode_entities(&collapse_ws(&raw));
        if let Some((kind, level)) = current.take() {
            if !cleaned.is_empty() {
                b.push(kind, cleaned, level, None);
            }
        } else if !cleaned.is_empty() && !in_title {
            b.push(ReflowBlockKind::Paragraph, cleaned, 0, None);
        }
    };

    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(close_rel) = xml[i..].find('>') else {
                break;
            };
            let body = xml[i + 1..i + close_rel].trim().to_string();
            i += close_rel + 1;
            let closing = body.starts_with('/');
            let self_closing = body.ends_with('/');
            let name = body
                .trim_start_matches('/')
                .trim_end_matches('/')
                .split_whitespace()
                .next()
                .unwrap_or("")
                .to_ascii_lowercase();
            let local = name.rsplit(':').next().unwrap_or(&name).to_string();
            if closing {
                if in_title && (local == "p" || local == "subtitle") {
                    text_buf.push(' ');
                    continue;
                }
                match local.as_str() {
                    "p" | "subtitle" | "v" | "text-author" => {
                        flush(&mut b, &mut text_buf, &mut current, in_title);
                    }
                    "title" => {
                        in_title = false;
                        let t = decode_entities(&collapse_ws(&text_buf));
                        text_buf.clear();
                        if !t.is_empty() {
                            if !chapter_started {
                                chapter_title = t.clone();
                                chapter_started = true;
                                b.start_chapter(t.clone());
                            }
                            b.push(ReflowBlockKind::Heading, t, 1, None);
                        }
                    }
                    "book-title" | "first-name" | "middle-name" | "last-name" => {
                        if let Some(field) = capture.take() {
                            let value = decode_entities(&collapse_ws(&capture_buf));
                            capture_buf.clear();
                            match field {
                                "book-title" => {
                                    if !value.is_empty() {
                                        b.title = value.clone();
                                        if !chapter_started {
                                            b.chapter_title = value;
                                        }
                                    }
                                }
                                _ => {
                                    if !value.is_empty() {
                                        author_parts.push(value);
                                    }
                                }
                            }
                        }
                    }
                    "script" | "style" => skip_depth = skip_depth.saturating_sub(1),
                    _ => {}
                }
                continue;
            }
            if in_title && (local == "p" || local == "subtitle") {
                continue;
            }
            match local.as_str() {
                "p" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    current = Some((ReflowBlockKind::Paragraph, 0));
                }
                "subtitle" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    current = Some((ReflowBlockKind::Heading, 2));
                }
                "v" | "text-author" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    current = Some((ReflowBlockKind::Quote, 0));
                }
                "title" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    in_title = true;
                    text_buf.clear();
                }
                "section" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    chapter_started = false;
                    chapter_title.clear();
                }
                "empty-line" => {
                    flush(&mut b, &mut text_buf, &mut current, in_title);
                    b.push(ReflowBlockKind::Rule, String::new(), 0, None);
                }
                "book-title" | "first-name" | "middle-name" | "last-name" => {
                    capture = Some(match local.as_str() {
                        "book-title" => "book-title",
                        "first-name" => "first-name",
                        "middle-name" => "middle-name",
                        _ => "last-name",
                    });
                    capture_buf.clear();
                }
                "image" => {
                    if let Some(href) = attr_value(&body, "href") {
                        let name = basename(href.trim_start_matches('#'));
                        if !name.is_empty() {
                            flush(&mut b, &mut text_buf, &mut current, in_title);
                            b.push(ReflowBlockKind::Image, String::new(), 0, Some(name));
                        }
                    }
                }
                "script" | "style" if !self_closing => {
                    skip_depth += 1;
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if skip_depth > 0 {
            continue;
        }
        if let Some(field) = capture {
            if field == "book-title" || field.ends_with("name") {
                capture_buf.push_str(chunk);
            }
            continue;
        }
        if in_title || current.is_some() {
            text_buf.push_str(chunk);
        }
    }
    flush(&mut b, &mut text_buf, &mut current, in_title);
    if !author_parts.is_empty() {
        b.author = author_parts.join(" ");
    }
    let _ = chapter_title;
    b.finish()
}

// ---------------------------------------------------------------------------------------------
// MOBI (PalmDOC)
// ---------------------------------------------------------------------------------------------

fn palmdoc_decompress(input: &[u8], max_out: usize) -> Vec<u8> {
    let mut out: Vec<u8> = Vec::with_capacity(input.len() * 2);
    let mut i = 0usize;
    while i < input.len() && out.len() < max_out {
        let c = input[i];
        i += 1;
        match c {
            0x00 | 0x09..=0x7F => out.push(c),
            0x01..=0x08 => {
                let count = (c as usize).min(input.len() - i);
                out.extend_from_slice(&input[i..i + count]);
                i += count;
            }
            0x80..=0xBF => {
                if i >= input.len() {
                    break;
                }
                let pair = ((c as usize) << 8) | input[i] as usize;
                i += 1;
                let distance = (pair >> 3) & 0x07FF;
                let length = (pair & 0x07) + 3;
                if distance == 0 || distance > out.len() {
                    continue;
                }
                let start = out.len() - distance;
                for k in 0..length {
                    let b = out[start + (k % distance)];
                    out.push(b);
                    if out.len() >= max_out {
                        break;
                    }
                }
            }
            _ => {
                out.push(b' ');
                out.push(c ^ 0x80);
            }
        }
    }
    out.truncate(max_out);
    out
}

fn parse_mobi(bytes: &[u8], file_name: &str) -> Result<ReflowDocument, PulpError> {
    if bytes.len() < 86 {
        return Err(PulpError::ReflowCorrupt);
    }
    let record_count = u16::from_be_bytes([bytes[76], bytes[77]]) as usize;
    if record_count == 0 || record_count > 20_000 {
        return Err(PulpError::ReflowCorrupt);
    }
    let mut offsets: Vec<usize> = Vec::with_capacity(record_count);
    for idx in 0..record_count {
        let pos = 78 + idx * 8;
        if pos + 4 > bytes.len() {
            return Err(PulpError::ReflowCorrupt);
        }
        offsets.push(u32::from_be_bytes([
            bytes[pos],
            bytes[pos + 1],
            bytes[pos + 2],
            bytes[pos + 3],
        ]) as usize);
    }
    let record = |idx: usize| -> &[u8] {
        let start = offsets[idx];
        let end = if idx + 1 < record_count {
            offsets[idx + 1]
        } else {
            bytes.len()
        };
        if start >= bytes.len() || end <= start {
            &[]
        } else {
            &bytes[start..end.min(bytes.len())]
        }
    };
    let first = record(0);
    if first.len() < 16 {
        return Err(PulpError::ReflowCorrupt);
    }
    let compression = u16::from_be_bytes([first[0], first[1]]);
    let text_length = u32::from_be_bytes([first[4], first[5], first[6], first[7]]) as usize;
    let text_records = u16::from_be_bytes([first[8], first[9]]) as usize;
    let encryption = u16::from_be_bytes([first[12], first[13]]);
    if encryption != 0 {
        return Err(PulpError::ReflowUnsupported);
    }
    let mut encoding = 1252u32;
    if first.len() >= 32 && &first[16..20] == b"MOBI" {
        encoding = u32::from_be_bytes([first[28], first[29], first[30], first[31]]);
    }
    if !matches!(compression, 1 | 2) {
        return Err(PulpError::ReflowUnsupported);
    }
    let limit = text_length.min(MAX_INPUT_BYTES);
    let mut text_bytes: Vec<u8> = Vec::with_capacity(limit.min(4 * 1024 * 1024));
    let records_to_read = text_records.min(record_count.saturating_sub(1));
    for idx in 0..records_to_read {
        let data = record(idx + 1);
        if data.is_empty() {
            continue;
        }
        if compression == 1 {
            let take = (limit - text_bytes.len()).min(data.len());
            text_bytes.extend_from_slice(&data[..take]);
        } else {
            let decoded = palmdoc_decompress(data, limit.saturating_sub(text_bytes.len()));
            text_bytes.extend_from_slice(&decoded);
        }
        if text_bytes.len() >= limit {
            break;
        }
    }
    text_bytes.truncate(limit);
    let text = if encoding == 65001 {
        decode_text(&text_bytes)
    } else {
        text_bytes.iter().map(|b| cp1252_char(*b)).collect()
    };
    let html = normalize_newlines(&text);
    let parsed = parse_html_events(&html);
    let mut b = Builder::new("mobi", file_name);
    if !parsed.title.trim().is_empty() {
        b.title = parsed.title.trim().to_string();
        b.chapter_title = b.title.clone();
    }
    b.author = parsed.author.trim().to_string();
    let mut started = false;
    for block in parsed.blocks {
        if block.kind == ReflowBlockKind::Heading && block.level <= 1 {
            if started {
                b.start_chapter(block.text.clone());
            } else {
                b.chapter_title = block.text.clone();
                started = true;
            }
        }
        b.push(block.kind, block.text, block.level, block.image);
    }
    Ok(b.finish())
}

fn cp1252_char(byte: u8) -> char {
    match byte {
        0x80 => '€',
        0x82 => '‚',
        0x83 => 'ƒ',
        0x84 => '„',
        0x85 => '…',
        0x86 => '†',
        0x87 => '‡',
        0x88 => 'ˆ',
        0x89 => '‰',
        0x8A => 'Š',
        0x8B => '‹',
        0x8C => 'Œ',
        0x8E => 'Ž',
        0x91 => '‘',
        0x92 => '’',
        0x93 => '“',
        0x94 => '”',
        0x95 => '•',
        0x96 => '–',
        0x97 => '—',
        0x98 => '˜',
        0x99 => '™',
        0x9A => 'š',
        0x9B => '›',
        0x9C => 'œ',
        0x9E => 'ž',
        0x9F => 'Ÿ',
        other => other as char,
    }
}

// ---------------------------------------------------------------------------------------------
// EPUB
// ---------------------------------------------------------------------------------------------

pub(crate) fn zip_read(
    archive: &mut zip::ZipArchive<Cursor<&[u8]>>,
    name: &str,
    limit: usize,
) -> Option<Vec<u8>> {
    let cleaned = name.trim_start_matches("./").trim_start_matches('/');
    let index = archive
        .index_for_name(cleaned)
        .or_else(|| archive.index_for_name(name))?;
    let mut file = archive.by_index(index).ok()?;
    if file.size() as usize > limit {
        return None;
    }
    let mut buf = Vec::with_capacity(file.size().min(limit as u64) as usize);
    file.by_ref()
        .take(limit as u64)
        .read_to_end(&mut buf)
        .ok()?;
    Some(buf)
}

fn parse_epub(bytes: &[u8], file_name: &str) -> Result<ReflowDocument, PulpError> {
    let mut archive =
        zip::ZipArchive::new(Cursor::new(bytes)).map_err(|_| PulpError::ReflowCorrupt)?;
    let container = zip_read(&mut archive, "META-INF/container.xml", 512 * 1024)
        .ok_or(PulpError::ReflowCorrupt)?;
    let container_text = decode_text(&container);
    let rootfile = attr_value(&container_text, "full-path").ok_or(PulpError::ReflowCorrupt)?;
    let opf = zip_read(&mut archive, &rootfile, 4 * 1024 * 1024).ok_or(PulpError::ReflowCorrupt)?;
    let opf_text = decode_text(&opf);
    let opf_dir = match rootfile.rfind('/') {
        Some(idx) => &rootfile[..idx + 1],
        None => "",
    };

    let mut b = Builder::new("epub", file_name);
    if let Some(title) = first_tag_text(&opf_text, "dc:title") {
        if !title.is_empty() {
            b.title = title.clone();
            b.chapter_title = title;
        }
    }
    if let Some(creator) = first_tag_text(&opf_text, "dc:creator") {
        b.author = creator;
    }

    // Manifest: id -> (href, media-type)
    let mut manifest: Vec<(String, String, String)> = Vec::new();
    for item in opf_text.split('<') {
        let tag = item.split('>').next().unwrap_or("");
        if !tag.trim_start().starts_with("item ") && !tag.trim_start().starts_with("item\t") {
            continue;
        }
        let id = attr_value(tag, "id").unwrap_or_default();
        let href = attr_value(tag, "href").unwrap_or_default();
        let media = attr_value(tag, "media-type").unwrap_or_default();
        if !id.is_empty() && !href.is_empty() {
            manifest.push((id, href, media));
        }
    }
    // Spine order
    let mut spine: Vec<String> = Vec::new();
    for item in opf_text.split('<') {
        let tag = item.split('>').next().unwrap_or("");
        if tag.trim_start().starts_with("itemref") {
            if let Some(idref) = attr_value(tag, "idref") {
                spine.push(idref);
            }
        }
    }

    // Images from the manifest
    for (_, href, media) in &manifest {
        if !media.starts_with("image/") {
            continue;
        }
        let path = resolve_href(opf_dir, href);
        let Some(data) = zip_read(&mut archive, &path, MAX_IMAGE_BYTES) else {
            continue;
        };
        let name = basename(href);
        b.add_image(name, media.clone(), data);
    }

    let mut chapter_index = 0usize;
    for idref in spine {
        let Some((_, href, media)) = manifest.iter().find(|(id, _, _)| *id == idref).cloned()
        else {
            continue;
        };
        if !(media.contains("html")
            || href.to_ascii_lowercase().ends_with(".xhtml")
            || href.to_ascii_lowercase().ends_with(".html"))
        {
            continue;
        }
        let path = resolve_href(opf_dir, &href);
        let Some(data) = zip_read(&mut archive, &path, 8 * 1024 * 1024) else {
            continue;
        };
        let html = normalize_newlines(&decode_text(&data));
        let parsed = parse_html_events(&html);
        if parsed.blocks.is_empty() {
            continue;
        }
        chapter_index += 1;
        let mut heading_title: Option<String> = None;
        for block in &parsed.blocks {
            if block.kind == ReflowBlockKind::Heading {
                heading_title = Some(block.text.clone());
                break;
            }
        }
        let title = heading_title
            .or_else(|| {
                if parsed.title.trim().is_empty() {
                    None
                } else {
                    Some(parsed.title.trim().to_string())
                }
            })
            .unwrap_or_else(|| format!("Section {chapter_index}"));
        b.start_chapter(title);
        for block in parsed.blocks {
            b.push(block.kind, block.text, block.level, block.image);
        }
    }
    Ok(b.finish())
}

fn resolve_href(base_dir: &str, href: &str) -> String {
    let href = href.split(['#', '?']).next().unwrap_or(href);
    let decoded = percent_decode(href);
    if let Some(rest) = decoded.strip_prefix('/') {
        return rest.to_string();
    }
    let mut parts: Vec<&str> = base_dir.split('/').filter(|p| !p.is_empty()).collect();
    for segment in decoded.split('/') {
        match segment {
            "" | "." => {}
            ".." => {
                parts.pop();
            }
            other => parts.push(other),
        }
    }
    parts.join("/")
}

fn percent_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(bytes.len());
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(value) = u8::from_str_radix(&input[i + 1..i + 3], 16) {
                out.push(value);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

pub(crate) fn first_tag_text(xml: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}");
    let close = format!("</{tag}>");
    let start = xml.find(&open)?;
    let after_open = xml[start..].find('>')? + start + 1;
    let end = xml[after_open..].find(&close)? + after_open;
    let raw = &xml[after_open..end];
    let stripped = strip_tags(raw);
    let text = collapse_ws(&decode_entities(&stripped));
    if text.is_empty() {
        None
    } else {
        Some(text)
    }
}

pub(crate) fn strip_tags(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut in_tag = false;
    for ch in input.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            c if !in_tag => out.push(c),
            _ => {}
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn plain_text_splits_paragraphs_and_chapters() {
        let text = "First paragraph line one\nline two.\n\nSecond paragraph.\n\nChapter 2\n\nBody of chapter two.\r\n";
        let doc = extract(text.as_bytes(), "txt", "book.txt").expect("extract");
        assert_eq!(doc.title, "book");
        assert_eq!(doc.chapters.len(), 2);
        assert_eq!(doc.chapters[0].blocks[0].kind, ReflowBlockKind::Paragraph);
        assert_eq!(
            doc.chapters[0].blocks[0].text,
            "First paragraph line one line two."
        );
        assert_eq!(doc.chapters[1].title, "Chapter 2");
        assert_eq!(doc.chapters[1].blocks[1].text, "Body of chapter two.");
    }

    #[test]
    fn markdown_handles_headings_lists_code_quotes_and_inline() {
        let md = "# Title One\n\nIntro with **bold** and [link](https://x.y) &amp; text.\n\n## Sub\n\n- one\n  - nested\n1. first\n\n> quoted line\n\n```\ncode line\n```\n\n---\n\n# Title Two\n\nSecond body.\n";
        let doc = extract(md.as_bytes(), "markdown", "notes.md").expect("extract");
        assert_eq!(doc.title, "Title One");
        assert_eq!(doc.chapters.len(), 2);
        let first = &doc.chapters[0].blocks;
        assert_eq!(first[0].kind, ReflowBlockKind::Heading);
        assert_eq!(first[1].text, "Intro with bold and link & text.");
        let kinds: Vec<ReflowBlockKind> = first.iter().map(|b| b.kind).collect();
        assert!(kinds.contains(&ReflowBlockKind::ListItem));
        assert!(kinds.contains(&ReflowBlockKind::Quote));
        assert!(kinds.contains(&ReflowBlockKind::Code));
        assert!(kinds.contains(&ReflowBlockKind::Rule));
        let nested = first
            .iter()
            .find(|b| b.kind == ReflowBlockKind::ListItem && b.level == 1)
            .expect("nested item");
        assert_eq!(nested.text, "nested");
        assert_eq!(doc.chapters[1].title, "Title Two");
    }

    #[test]
    fn html_skips_scripts_and_decodes_entities() {
        let html = "<html><head><title>Doc &amp; Title</title><style>p{color:red}</style></head><body><h1>Chapter 1</h1><p>Hello&nbsp;world &mdash; &#x645;.</p><script>alert(1)</script><ul><li>Item A</li><li>Item B</li></ul><blockquote>Quote</blockquote><pre>line1\nline2</pre><img src=\"images/pic.png\" alt=\"Pic\"/></body></html>";
        let doc = extract(html.as_bytes(), "html", "page.html").expect("extract");
        assert_eq!(doc.title, "Doc & Title");
        let blocks = &doc.chapters[0].blocks;
        assert_eq!(blocks[0].kind, ReflowBlockKind::Heading);
        assert_eq!(blocks[0].text, "Chapter 1");
        let para = blocks
            .iter()
            .find(|b| b.kind == ReflowBlockKind::Paragraph)
            .expect("para");
        assert_eq!(para.text, "Hello world — م.");
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::ListItem && b.text == "Item A"));
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Quote && b.text == "Quote"));
        let code = blocks
            .iter()
            .find(|b| b.kind == ReflowBlockKind::Code)
            .expect("code");
        assert_eq!(code.text, "line1\nline2");
        assert!(blocks.iter().any(
            |b| b.kind == ReflowBlockKind::Image && b.image_name.as_deref() == Some("pic.png")
        ));
        assert!(!blocks.iter().any(|b| b.text.contains("alert")));
    }

    #[test]
    fn rtf_extracts_unicode_and_skips_font_tables() {
        let rtf = "{\\rtf1\\ansi\\deff0{\\fonttbl{\\f0 Times New Roman;}}\\pard Hello \\'e9 world\\par Second \\u1601? paragraph\\par}";
        let doc = extract(rtf.as_bytes(), "rtf", "doc.rtf").expect("extract");
        let blocks = &doc.chapters[0].blocks;
        assert_eq!(blocks.len(), 2);
        assert_eq!(blocks[0].text, "Hello é world");
        assert_eq!(blocks[1].text, "Second ف paragraph");
    }

    #[test]
    fn fb2_extracts_title_author_sections_and_images() {
        let fb2 = "<?xml version=\"1.0\"?><FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\" xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><book-title>My Book</book-title><author><first-name>Ali</first-name><last-name>Reza</last-name></author></title-info></description><body><section><title><p>First Section</p></title><p>Para one.</p><empty-line/><image l:href=\"#cover.jpg\"/><p>Para two.</p></section><section><title><p>Second Section</p></title><p>Other.</p></section></body></FictionBook>";
        let doc = extract(fb2.as_bytes(), "fb2", "book.fb2").expect("extract");
        assert_eq!(doc.title, "My Book");
        assert_eq!(doc.author, "Ali Reza");
        assert_eq!(doc.chapters.len(), 2);
        assert_eq!(doc.chapters[0].title, "First Section");
        assert_eq!(doc.chapters[0].blocks[0].kind, ReflowBlockKind::Heading);
        assert!(doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Rule));
        assert!(doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Image
                && b.image_name.as_deref() == Some("cover.jpg")));
        assert_eq!(doc.chapters[1].title, "Second Section");
    }

    #[test]
    fn palmdoc_decompresses_literals_and_backreferences() {
        // "abc" + backreference (distance 3, length 4) -> "abcabca"
        let input = vec![b'a', b'b', b'c', 0x80 | ((3usize >> 8) as u8), 0x80];
        // Build the pair properly: distance 3 << 3 | (4 - 3) = 0x19 -> bytes 0x00, 0x19? Distance 3, length 4 -> pair = (3 << 3) | 1 = 25 = 0x0019
        let _ = input;
        let data = vec![b'a', b'b', b'c', 0x80, 0x19];
        let out = palmdoc_decompress(&data, 100);
        assert_eq!(out, b"abcabca");
        // Literal space + char: 0xC1 -> ' ' + ('A') ; and 0x01..0x08 copies literal bytes
        let data2 = vec![0xC1, 0x02, b'x', b'y'];
        assert_eq!(palmdoc_decompress(&data2, 100), b" Axy");
    }

    fn build_mobi(text: &str) -> Vec<u8> {
        let text_bytes = text.as_bytes();
        let mut record0 = Vec::new();
        record0.extend_from_slice(&1u16.to_be_bytes()); // no compression
        record0.extend_from_slice(&0u16.to_be_bytes());
        record0.extend_from_slice(&(text_bytes.len() as u32).to_be_bytes());
        record0.extend_from_slice(&1u16.to_be_bytes()); // one text record
        record0.extend_from_slice(&4096u16.to_be_bytes());
        record0.extend_from_slice(&0u16.to_be_bytes()); // no encryption
        record0.extend_from_slice(b"MOBI");
        record0.extend_from_slice(&[0u8; 8]);
        record0.extend_from_slice(&65001u32.to_be_bytes());
        let header_len = 78 + 2 * 8;
        let mut out = vec![0u8; 78];
        out[76..78].copy_from_slice(&2u16.to_be_bytes());
        let off1 = header_len as u32;
        let off2 = (header_len + record0.len()) as u32;
        out.extend_from_slice(&off1.to_be_bytes());
        out.extend_from_slice(&[0u8; 4]);
        out.extend_from_slice(&off2.to_be_bytes());
        out.extend_from_slice(&[0u8; 4]);
        out.extend_from_slice(&record0);
        out.extend_from_slice(text_bytes);
        out
    }

    #[test]
    fn mobi_reads_uncompressed_palmdoc_text() {
        let mobi = build_mobi("<html><body><h1>Mobi Title</h1><p>Hello mobi.</p></body></html>");
        let doc = extract(&mobi, "mobi", "book.mobi").expect("extract");
        assert_eq!(doc.chapters[0].title, "Mobi Title");
        assert!(doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.text == "Hello mobi."));
    }

    fn build_epub() -> Vec<u8> {
        use std::io::Write;
        let mut buf = Vec::new();
        {
            let mut zip = zip::ZipWriter::new(Cursor::new(&mut buf));
            let stored = zip::write::SimpleFileOptions::default()
                .compression_method(zip::CompressionMethod::Stored);
            let deflated = zip::write::SimpleFileOptions::default()
                .compression_method(zip::CompressionMethod::Deflated);
            zip.start_file("mimetype", stored).unwrap();
            zip.write_all(b"application/epub+zip").unwrap();
            zip.start_file("META-INF/container.xml", deflated).unwrap();
            zip.write_all(br#"<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"#).unwrap();
            zip.start_file("OEBPS/content.opf", deflated).unwrap();
            zip.write_all(br#"<?xml version="1.0"?><package><metadata><dc:title>Epub Book</dc:title><dc:creator>Writer</dc:creator></metadata><manifest><item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/><item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/><item id="img" href="images/fig.png" media-type="image/png"/></manifest><spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>"#).unwrap();
            zip.start_file("OEBPS/text/ch1.xhtml", deflated).unwrap();
            zip.write_all(br#"<html><body><h1>One</h1><p>First chapter text.</p><img src="../images/fig.png" alt="Figure"/></body></html>"#).unwrap();
            zip.start_file("OEBPS/text/ch2.xhtml", deflated).unwrap();
            zip.write_all(br#"<html><body><h1>Two</h1><p>Second chapter text.</p></body></html>"#)
                .unwrap();
            zip.start_file("OEBPS/images/fig.png", stored).unwrap();
            zip.write_all(b"\x89PNG\r\n\x1a\nfake").unwrap();
            zip.finish().unwrap();
        }
        buf
    }

    #[test]
    fn epub_reads_spine_chapters_and_images() {
        let epub = build_epub();
        let doc = extract(&epub, "epub", "book.epub").expect("extract");
        assert_eq!(doc.title, "Epub Book");
        assert_eq!(doc.author, "Writer");
        assert_eq!(doc.chapters.len(), 2);
        assert_eq!(doc.chapters[0].title, "One");
        assert_eq!(doc.chapters[1].title, "Two");
        assert!(doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.text == "First chapter text."));
        assert!(doc.chapters[0].blocks.iter().any(
            |b| b.kind == ReflowBlockKind::Image && b.image_name.as_deref() == Some("fig.png")
        ));
        assert_eq!(doc.images.len(), 1);
        assert_eq!(doc.images[0].mime, "image/png");
    }

    #[test]
    fn hostile_inputs_return_errors_or_empty_documents() {
        assert_eq!(
            extract(&[], "txt", "a.txt").unwrap_err(),
            PulpError::ReflowCorrupt
        );
        assert_eq!(
            extract(b"data", "pdf", "a.pdf").unwrap_err(),
            PulpError::ReflowUnsupported
        );
        assert_eq!(
            extract(b"not a zip", "epub", "a.epub").unwrap_err(),
            PulpError::ReflowCorrupt
        );
        assert_eq!(
            extract(b"tiny", "mobi", "a.mobi").unwrap_err(),
            PulpError::ReflowCorrupt
        );
        // Garbage text formats must not panic.
        let _ = extract(
            &[0xFF, 0xFE, 0x00, 0xD8, 0x3C, 0x62, 0x3E, 0x26],
            "html",
            "x.html",
        );
        let _ = extract(b"{\\rtf1 \\u99999999? \\'zz", "rtf", "x.rtf");
        let _ = extract(b"<FictionBook><body><section><p>unclosed", "fb2", "x.fb2");
        let _ = extract(b"# heading\n```\nunclosed code", "markdown", "x.md");
    }
}
