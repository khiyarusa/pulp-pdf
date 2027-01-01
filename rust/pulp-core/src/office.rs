//! Office document extraction: DOCX/ODT (reflow + tables), XLSX/ODS/CSV (sheets) and PPTX/ODP
//! (slides). All parsers work directly on the OOXML/ODF ZIP containers with a small tag scanner,
//! never trust sizes from the file, and return hard-capped results.

use crate::error::PulpError;
use crate::reflow::{
    basename, collapse_ws, decode_entities, decode_text, file_stem, first_tag_text,
    normalize_newlines, zip_read, Builder, ReflowBlock, ReflowBlockKind, ReflowDocument,
    MAX_IMAGE_BYTES, MAX_INPUT_BYTES,
};
use std::io::Cursor;

/// Largest number of rows kept for one sheet.
pub const MAX_SHEET_ROWS: usize = 5_000;
/// Largest number of columns kept for one sheet.
pub const MAX_SHEET_COLS: usize = 200;
/// Largest number of sheets kept for one workbook.
pub const MAX_SHEETS: usize = 64;
/// Largest number of slides kept for one deck.
pub const MAX_SLIDES: usize = 500;
/// Largest number of characters kept per cell.
pub const MAX_CELL_CHARS: usize = 2_000;
/// Largest XML part read from an office container.
const MAX_XML_BYTES: usize = 48 * 1024 * 1024;

/// One sheet of a workbook (or a single CSV/TSV table).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SheetData {
    /// Sheet name shown in the tab strip.
    pub name: String,
    /// Rows of cell text; rows may have different lengths.
    pub rows: Vec<Vec<String>>,
}

/// A spreadsheet document: XLSX, ODS, CSV or TSV.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SheetDocument {
    /// Machine format id (`xlsx`, `ods`, `csv`, `tsv`).
    pub format_id: String,
    /// Document title (metadata or file name).
    pub title: String,
    /// Sheets in tab order.
    pub sheets: Vec<SheetData>,
}

/// One slide of a presentation.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SlideData {
    /// Slide title when the deck provides one.
    pub title: String,
    /// Body blocks in reading order.
    pub blocks: Vec<ReflowBlock>,
}

/// A presentation document: PPTX or ODP.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SlideDeck {
    /// Machine format id (`pptx`, `odp`).
    pub format_id: String,
    /// Deck title (metadata or file name).
    pub title: String,
    /// Deck author when known.
    pub author: String,
    /// Slides in presentation order.
    pub slides: Vec<SlideData>,
}

struct Tag<'a> {
    name: String,
    attrs: &'a str,
    closing: bool,
}

fn parse_tag(body: &str) -> Tag<'_> {
    let trimmed = body.trim();
    let closing = trimmed.starts_with('/');
    let inner = trimmed.trim_start_matches('/').trim_end_matches('/');
    let (name, attrs) = match inner.find(char::is_whitespace) {
        Some(idx) => (&inner[..idx], inner[idx..].trim()),
        None => (inner, ""),
    };
    Tag {
        name: name.to_ascii_lowercase(),
        attrs,
        closing,
    }
}

/// Reads an attribute by its exact (namespaced) name, e.g. `r:id` or `w:val`.
fn attr_exact(attrs: &str, name: &str) -> Option<String> {
    let lower = attrs.to_ascii_lowercase();
    let mut from = 0usize;
    while let Some(pos) = lower[from..].find(name) {
        let start = from + pos;
        let prev = if start == 0 {
            b' '
        } else {
            lower.as_bytes()[start - 1]
        };
        let after = start + name.len();
        let next_ok = lower
            .as_bytes()
            .get(after)
            .is_none_or(|b| b.is_ascii_whitespace() || *b == b'=');
        let rest = attrs[after..].trim_start();
        if prev.is_ascii_whitespace() && next_ok && rest.starts_with('=') {
            let value = rest[1..].trim_start();
            let quote = value.chars().next()?;
            if quote == '"' || quote == '\'' {
                let end = value[1..].find(quote)?;
                return Some(decode_entities(&value[1..1 + end]));
            }
            let end = value.find(char::is_whitespace).unwrap_or(value.len());
            return Some(decode_entities(&value[..end]));
        }
        from = after;
        if from >= lower.len() {
            break;
        }
    }
    None
}

fn open_zip(bytes: &[u8]) -> Result<zip::ZipArchive<Cursor<&[u8]>>, PulpError> {
    if bytes.len() > MAX_INPUT_BYTES {
        return Err(PulpError::ReflowTooLarge);
    }
    zip::ZipArchive::new(Cursor::new(bytes)).map_err(|_| PulpError::ReflowCorrupt)
}

fn zip_text(archive: &mut zip::ZipArchive<Cursor<&[u8]>>, name: &str) -> Option<String> {
    zip_read(archive, name, MAX_XML_BYTES).map(|b| normalize_newlines(&decode_text(&b)))
}

fn zip_entry_names(archive: &mut zip::ZipArchive<Cursor<&[u8]>>) -> Vec<String> {
    let mut names = Vec::new();
    for index in 0..archive.len() {
        if let Ok(file) = archive.by_index(index) {
            names.push(file.name().to_string());
        }
    }
    names
}

fn parse_rels(xml: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let mut i = 0usize;
    while i < xml.len() {
        let Some(rel) = xml[i..].find('<') else {
            break;
        };
        let start = i + rel;
        let Some(gt) = xml[start..].find('>') else {
            break;
        };
        let body = &xml[start + 1..start + gt];
        i = start + gt + 1;
        if body.starts_with('/') {
            continue;
        }
        let tag = parse_tag(body);
        if tag.name == "relationship" {
            if let (Some(id), Some(target)) =
                (attr_exact(tag.attrs, "id"), attr_exact(tag.attrs, "target"))
            {
                out.push((id, target));
            }
        }
    }
    out
}

fn image_mime(name: &str) -> String {
    let lower = name.to_ascii_lowercase();
    let ext = lower.rsplit('.').next().unwrap_or("");
    match ext {
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "svg" => "image/svg+xml",
        "bmp" => "image/bmp",
        "jpg" | "jpeg" => "image/jpeg",
        _ => "image/jpeg",
    }
    .to_string()
}

fn truncate_chars(text: &str, max: usize) -> String {
    if text.chars().count() <= max {
        text.to_string()
    } else {
        text.chars().take(max).collect()
    }
}

fn normalize_row(mut row: Vec<String>) -> Vec<String> {
    while row.last().is_some_and(|c| c.is_empty()) {
        row.pop();
    }
    row.truncate(MAX_SHEET_COLS);
    for cell in row.iter_mut() {
        if cell.chars().count() > MAX_CELL_CHARS {
            *cell = truncate_chars(cell, MAX_CELL_CHARS);
        }
    }
    row
}

fn trim_sheet(mut rows: Vec<Vec<String>>) -> Vec<Vec<String>> {
    for row in rows.iter_mut() {
        while row.last().is_some_and(|c| c.is_empty()) {
            row.pop();
        }
        row.truncate(MAX_SHEET_COLS);
    }
    while rows.last().is_some_and(|r| r.is_empty()) {
        rows.pop();
    }
    rows.truncate(MAX_SHEET_ROWS);
    rows
}

fn push_table(b: &mut Builder, rows: Vec<Vec<String>>) {
    let rows = trim_sheet(rows);
    if rows.is_empty() {
        return;
    }
    let width = rows
        .iter()
        .map(|r| r.len())
        .max()
        .unwrap_or(0)
        .min(MAX_SHEET_COLS);
    if width == 0 {
        return;
    }
    let mut lines: Vec<String> = Vec::new();
    for row in rows.iter().take(400) {
        let mut cells: Vec<String> = Vec::with_capacity(width);
        for c in 0..width {
            let raw = row.get(c).map(String::as_str).unwrap_or("");
            let clean = raw.replace(['\t', '\n'], " ");
            cells.push(truncate_chars(clean.trim(), MAX_CELL_CHARS));
        }
        lines.push(cells.join("\t"));
    }
    if lines.iter().all(|l| l.trim().is_empty()) {
        return;
    }
    b.push(ReflowBlockKind::Table, lines.join("\n"), 0, None);
}

fn flush_block(b: &mut Builder, kind: Option<(ReflowBlockKind, i32)>, text: String) {
    let cleaned = collapse_ws(&decode_entities(&text));
    if cleaned.is_empty() {
        return;
    }
    let (block_kind, level) = kind.unwrap_or((ReflowBlockKind::Paragraph, 0));
    if block_kind == ReflowBlockKind::Heading && level <= 1 {
        b.start_chapter(cleaned.clone());
    }
    b.push(block_kind, cleaned, level, None);
}

// ---------------------------------------------------------------------------------------------
// DOCX
// ---------------------------------------------------------------------------------------------

fn parse_docx(bytes: &[u8], file_name: &str) -> Result<ReflowDocument, PulpError> {
    let mut archive = open_zip(bytes)?;
    let xml = zip_text(&mut archive, "word/document.xml").ok_or(PulpError::ReflowCorrupt)?;
    let mut b = Builder::new("docx", file_name);
    if let Some(core) = zip_text(&mut archive, "docProps/core.xml") {
        if let Some(title) = first_tag_text(&core, "dc:title") {
            b.title = title;
        }
        if let Some(author) = first_tag_text(&core, "dc:creator") {
            b.author = author;
        }
    }
    let rels = zip_text(&mut archive, "word/_rels/document.xml.rels")
        .map(|x| parse_rels(&x))
        .unwrap_or_default();
    for name in zip_entry_names(&mut archive) {
        if let Some(rest) = name.strip_prefix("word/media/") {
            let image_name = basename(rest);
            if !image_name.is_empty() {
                if let Some(data) = zip_read(&mut archive, &name, MAX_IMAGE_BYTES) {
                    b.add_image(image_name.clone(), image_mime(&image_name), data);
                }
            }
        }
    }

    let mut para = String::new();
    let mut kind: Option<(ReflowBlockKind, i32)> = None;
    let mut in_text = false;
    let mut in_table = false;
    let mut table_rows: Vec<Vec<String>> = Vec::new();
    let mut cur_row: Vec<String> = Vec::new();
    let mut cur_cell = String::new();
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            let name = tag.name.as_str();
            if tag.closing {
                match name {
                    "w:t" => in_text = false,
                    "w:p" => {
                        let text = std::mem::take(&mut para);
                        if in_table {
                            let cleaned = collapse_ws(&decode_entities(&text));
                            if !cleaned.is_empty() {
                                if !cur_cell.is_empty() {
                                    cur_cell.push(' ');
                                }
                                cur_cell.push_str(&cleaned);
                            }
                        } else {
                            flush_block(&mut b, kind.take(), text);
                        }
                        kind = None;
                    }
                    "w:tc" => {
                        cur_row.push(cur_cell.trim().to_string());
                        cur_cell.clear();
                    }
                    "w:tr" => {
                        let row = std::mem::take(&mut cur_row);
                        if !row.is_empty() {
                            table_rows.push(row);
                        }
                    }
                    "w:tbl" => {
                        in_table = false;
                        push_table(&mut b, std::mem::take(&mut table_rows));
                    }
                    _ => {}
                }
                continue;
            }
            match name {
                "w:p" => {
                    para.clear();
                    kind = Some((ReflowBlockKind::Paragraph, 0));
                }
                "w:pstyle" => {
                    let val = attr_exact(tag.attrs, "w:val").unwrap_or_default();
                    let lower = val.to_ascii_lowercase();
                    if lower.contains("heading") || lower == "title" || lower == "subtitle" {
                        let level = lower
                            .chars()
                            .filter(|c| c.is_ascii_digit())
                            .collect::<String>()
                            .parse::<i32>()
                            .unwrap_or(if lower == "title" { 1 } else { 2 })
                            .clamp(1, 6);
                        kind = Some((ReflowBlockKind::Heading, level));
                    } else if lower.contains("list") {
                        kind = Some((ReflowBlockKind::ListItem, 0));
                    }
                }
                "w:numpr" => {
                    if !matches!(kind, Some((ReflowBlockKind::Heading, _))) {
                        kind = Some((ReflowBlockKind::ListItem, 0));
                    }
                }
                "w:t" => in_text = true,
                "w:tab" | "w:br" | "w:cr" => para.push(' '),
                "w:tbl" => {
                    if !para.trim().is_empty() {
                        let text = std::mem::take(&mut para);
                        flush_block(&mut b, kind.take(), text);
                    }
                    in_table = true;
                    table_rows.clear();
                    cur_row.clear();
                    cur_cell.clear();
                }
                "w:tc" => {
                    cur_cell.clear();
                    para.clear();
                    kind = Some((ReflowBlockKind::Paragraph, 0));
                }
                "a:blip" => {
                    if let Some(embed) = attr_exact(tag.attrs, "r:embed") {
                        if let Some((_, target)) = rels.iter().find(|(id, _)| *id == embed) {
                            let image_name = basename(target);
                            if !image_name.is_empty() {
                                if !para.trim().is_empty() {
                                    let text = std::mem::take(&mut para);
                                    flush_block(&mut b, kind.take(), text);
                                }
                                b.push(ReflowBlockKind::Image, String::new(), 0, Some(image_name));
                            }
                        }
                    }
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if in_text {
            para.push_str(chunk);
        }
    }
    if in_table {
        push_table(&mut b, std::mem::take(&mut table_rows));
    }
    if !para.trim().is_empty() {
        flush_block(&mut b, kind, std::mem::take(&mut para));
    }
    Ok(b.finish())
}

// ---------------------------------------------------------------------------------------------
// ODT
// ---------------------------------------------------------------------------------------------

fn parse_odt(bytes: &[u8], file_name: &str) -> Result<ReflowDocument, PulpError> {
    let mut archive = open_zip(bytes)?;
    let xml = zip_text(&mut archive, "content.xml").ok_or(PulpError::ReflowCorrupt)?;
    let mut b = Builder::new("odt", file_name);
    if let Some(meta) = zip_text(&mut archive, "meta.xml") {
        if let Some(title) = first_tag_text(&meta, "dc:title") {
            b.title = title;
        }
        if let Some(author) = first_tag_text(&meta, "dc:creator") {
            b.author = author;
        }
    }
    for name in zip_entry_names(&mut archive) {
        if let Some(rest) = name.strip_prefix("Pictures/") {
            let image_name = basename(rest);
            if !image_name.is_empty() {
                if let Some(data) = zip_read(&mut archive, &name, MAX_IMAGE_BYTES) {
                    b.add_image(image_name.clone(), image_mime(&image_name), data);
                }
            }
        }
    }

    let mut para = String::new();
    let mut kind: Option<(ReflowBlockKind, i32)> = None;
    let mut list_depth = 0usize;
    let mut in_table = false;
    let mut table_rows: Vec<Vec<String>> = Vec::new();
    let mut cur_row: Vec<String> = Vec::new();
    let mut cur_cell = String::new();
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            let name = tag.name.as_str();
            if tag.closing {
                match name {
                    "text:p" | "text:h" => {
                        let text = std::mem::take(&mut para);
                        let cleaned = collapse_ws(&decode_entities(&text));
                        if in_table {
                            if !cleaned.is_empty() {
                                if !cur_cell.is_empty() {
                                    cur_cell.push(' ');
                                }
                                cur_cell.push_str(&cleaned);
                            }
                        } else {
                            flush_block(&mut b, kind.take(), text);
                        }
                        kind = None;
                    }
                    "text:list" => list_depth = list_depth.saturating_sub(1),
                    "table:table-cell" | "table:covered-table-cell" => {
                        cur_row.push(cur_cell.trim().to_string());
                        cur_cell.clear();
                    }
                    "table:table-row" => {
                        let row = std::mem::take(&mut cur_row);
                        if !row.is_empty() {
                            table_rows.push(row);
                        }
                    }
                    "table:table" => {
                        in_table = false;
                        push_table(&mut b, std::mem::take(&mut table_rows));
                    }
                    _ => {}
                }
                continue;
            }
            match name {
                "text:p" => {
                    para.clear();
                    kind = Some(if list_depth > 0 {
                        (
                            ReflowBlockKind::ListItem,
                            list_depth.saturating_sub(1) as i32,
                        )
                    } else {
                        (ReflowBlockKind::Paragraph, 0)
                    });
                }
                "text:h" => {
                    para.clear();
                    let level = attr_exact(tag.attrs, "text:outline-level")
                        .and_then(|v| v.parse::<i32>().ok())
                        .unwrap_or(1)
                        .clamp(1, 6);
                    kind = Some((ReflowBlockKind::Heading, level));
                }
                "text:list" => list_depth += 1,
                "text:line-break" | "text:tab" | "text:s" => para.push(' '),
                "table:table" => {
                    in_table = true;
                    table_rows.clear();
                    cur_row.clear();
                    cur_cell.clear();
                }
                "table:table-row" => {
                    cur_row.clear();
                }
                "table:table-cell" | "table:covered-table-cell" => {
                    cur_cell.clear();
                }
                "draw:image" => {
                    if let Some(href) = attr_exact(tag.attrs, "xlink:href") {
                        let image_name = basename(&href);
                        if !image_name.is_empty() {
                            if !para.trim().is_empty() {
                                let text = std::mem::take(&mut para);
                                flush_block(&mut b, kind.take(), text);
                            }
                            b.push(ReflowBlockKind::Image, String::new(), 0, Some(image_name));
                        }
                    }
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if kind.is_some() || in_table {
            para.push_str(chunk);
        }
    }
    if in_table {
        push_table(&mut b, std::mem::take(&mut table_rows));
    }
    if !para.trim().is_empty() {
        flush_block(&mut b, kind, std::mem::take(&mut para));
    }
    Ok(b.finish())
}

// ---------------------------------------------------------------------------------------------
// XLSX
// ---------------------------------------------------------------------------------------------

fn parse_shared_strings(xml: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut i = 0usize;
    while let Some(pos) = xml[i..].find("<si") {
        let start = i + pos;
        let next_char = xml.as_bytes().get(start + 3).copied().unwrap_or(b' ');
        if !(next_char == b'>' || next_char.is_ascii_whitespace() || next_char == b'/') {
            i = start + 3;
            continue;
        }
        let Some(gt) = xml[start..].find('>') else {
            break;
        };
        let self_closing = xml[start + 1..start + gt].trim_end().ends_with('/');
        if self_closing {
            out.push(String::new());
            i = start + gt + 1;
            continue;
        }
        let Some(end) = xml[start..].find("</si>") else {
            break;
        };
        let body = &xml[start + gt + 1..start + end];
        let mut text = String::new();
        let mut j = 0usize;
        while let Some(tpos) = body[j..].find("<t") {
            let ts = j + tpos;
            let after_t = body.as_bytes().get(ts + 2).copied().unwrap_or(b' ');
            if !(after_t == b'>' || after_t.is_ascii_whitespace() || after_t == b'/') {
                j = ts + 2;
                continue;
            }
            let Some(tgt) = body[ts..].find('>') else {
                break;
            };
            if body[ts + 1..ts + tgt].trim_end().ends_with('/') {
                j = ts + tgt + 1;
                continue;
            }
            let Some(tend) = body[ts + tgt..].find("</t>") else {
                break;
            };
            let raw = &body[ts + tgt + 1..ts + tgt + tend];
            text.push_str(&decode_entities(raw));
            j = ts + tgt + tend + 4;
        }
        out.push(collapse_ws(&text));
        i = start + end + 5;
    }
    out
}

fn col_index(reference: &str) -> usize {
    let mut col = 0usize;
    for ch in reference.chars() {
        if ch.is_ascii_alphabetic() {
            let digit = ch.to_ascii_uppercase() as usize - 'A' as usize + 1;
            col = col.saturating_mul(26).saturating_add(digit);
            if col > MAX_SHEET_COLS * 26 {
                return MAX_SHEET_COLS;
            }
        } else {
            break;
        }
    }
    col.saturating_sub(1)
}

fn parse_xlsx_sheet(xml: &str, shared: &[String]) -> Vec<Vec<String>> {
    let mut rows: Vec<Vec<String>> = Vec::new();
    let mut row: Vec<String> = Vec::new();
    let mut in_row = false;
    let mut cell_type = String::new();
    let mut cell_col = 0usize;
    let mut capture = false;
    let mut buf = String::new();
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            if tag.closing {
                match tag.name.as_str() {
                    "row" => {
                        if in_row {
                            rows.push(normalize_row(std::mem::take(&mut row)));
                        }
                        in_row = false;
                        if rows.len() >= MAX_SHEET_ROWS {
                            break;
                        }
                    }
                    "c" => {
                        let raw = buf.trim();
                        let value = match cell_type.as_str() {
                            "s" => raw
                                .parse::<usize>()
                                .ok()
                                .and_then(|index| shared.get(index).cloned())
                                .unwrap_or_default(),
                            "b" => {
                                if raw == "1" {
                                    "TRUE".to_string()
                                } else {
                                    "FALSE".to_string()
                                }
                            }
                            _ => collapse_ws(&decode_entities(&buf)),
                        };
                        if in_row && cell_col < MAX_SHEET_COLS {
                            if row.len() <= cell_col {
                                row.resize(cell_col + 1, String::new());
                            }
                            row[cell_col] = truncate_chars(&value, MAX_CELL_CHARS);
                        }
                        buf.clear();
                        cell_type.clear();
                    }
                    "v" | "t" | "is" => capture = false,
                    _ => {}
                }
                continue;
            }
            match tag.name.as_str() {
                "row" => {
                    in_row = true;
                    row.clear();
                }
                "c" => {
                    cell_type = attr_exact(tag.attrs, "t").unwrap_or_default();
                    cell_col = attr_exact(tag.attrs, "r")
                        .map(|r| col_index(&r))
                        .unwrap_or(row.len());
                    buf.clear();
                }
                "v" | "t" => {
                    capture = true;
                    buf.clear();
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if capture {
            buf.push_str(chunk);
        }
    }
    trim_sheet(rows)
}

fn resolve_part(base_dir: &str, target: &str) -> String {
    let cleaned = target.trim_start_matches('/');
    if target.starts_with('/') {
        return cleaned.to_string();
    }
    if cleaned.starts_with(base_dir) {
        return cleaned.to_string();
    }
    format!("{base_dir}{cleaned}")
}

fn parse_xlsx(bytes: &[u8], file_name: &str) -> Result<SheetDocument, PulpError> {
    let mut archive = open_zip(bytes)?;
    let mut title = file_stem(file_name);
    if let Some(core) = zip_text(&mut archive, "docProps/core.xml") {
        if let Some(value) = first_tag_text(&core, "dc:title") {
            title = value;
        }
    }
    let shared = zip_text(&mut archive, "xl/sharedStrings.xml")
        .map(|x| parse_shared_strings(&x))
        .unwrap_or_default();
    let workbook = zip_text(&mut archive, "xl/workbook.xml").ok_or(PulpError::ReflowCorrupt)?;
    let rels = zip_text(&mut archive, "xl/_rels/workbook.xml.rels")
        .map(|x| parse_rels(&x))
        .unwrap_or_default();
    let mut sheet_refs: Vec<(String, String)> = Vec::new();
    let mut i = 0usize;
    while i < workbook.len() {
        let Some(rel) = workbook[i..].find('<') else {
            break;
        };
        let start = i + rel;
        let Some(gt) = workbook[start..].find('>') else {
            break;
        };
        let body = &workbook[start + 1..start + gt];
        i = start + gt + 1;
        if body.starts_with('/') {
            continue;
        }
        let tag = parse_tag(body);
        if tag.name == "sheet" {
            let name = attr_exact(tag.attrs, "name").unwrap_or_default();
            if let Some(rid) = attr_exact(tag.attrs, "r:id") {
                sheet_refs.push((name, rid));
            }
        }
    }
    let mut sheets: Vec<SheetData> = Vec::new();
    for (name, rid) in sheet_refs {
        if sheets.len() >= MAX_SHEETS {
            break;
        }
        let Some((_, target)) = rels.iter().find(|(id, _)| *id == rid) else {
            continue;
        };
        let path = resolve_part("xl/", target);
        let Some(xml) = zip_text(&mut archive, &path) else {
            continue;
        };
        let rows = parse_xlsx_sheet(&xml, &shared);
        let sheet_name = if name.trim().is_empty() {
            format!("Sheet{}", sheets.len() + 1)
        } else {
            name.trim().to_string()
        };
        sheets.push(SheetData {
            name: sheet_name,
            rows,
        });
    }
    if sheets.is_empty() {
        return Err(PulpError::ReflowCorrupt);
    }
    Ok(SheetDocument {
        format_id: "xlsx".to_string(),
        title,
        sheets,
    })
}

// ---------------------------------------------------------------------------------------------
// ODS
// ---------------------------------------------------------------------------------------------

fn parse_ods(bytes: &[u8], file_name: &str) -> Result<SheetDocument, PulpError> {
    let mut archive = open_zip(bytes)?;
    let mut title = file_stem(file_name);
    if let Some(meta) = zip_text(&mut archive, "meta.xml") {
        if let Some(value) = first_tag_text(&meta, "dc:title") {
            title = value;
        }
    }
    let xml = zip_text(&mut archive, "content.xml").ok_or(PulpError::ReflowCorrupt)?;
    let mut sheets: Vec<SheetData> = Vec::new();
    let mut in_sheet = false;
    let mut sheet_name = String::new();
    let mut rows: Vec<Vec<String>> = Vec::new();
    let mut row: Vec<String> = Vec::new();
    let mut cell_text = String::new();
    let mut cell_value: Option<String> = None;
    let mut cell_repeat = 1usize;
    let mut row_repeat = 1usize;
    let mut in_cell = false;
    let mut capture = false;
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            let name = tag.name.as_str();
            if tag.closing {
                match name {
                    "text:p" => {
                        capture = false;
                        if in_cell && !cell_text.is_empty() && !cell_text.ends_with(' ') {
                            cell_text.push(' ');
                        }
                    }
                    "table:table-cell" | "table:covered-table-cell" => {
                        if in_cell {
                            let text = collapse_ws(&decode_entities(&cell_text));
                            let value = if text.is_empty() {
                                cell_value.take().unwrap_or_default()
                            } else {
                                text
                            };
                            let value = truncate_chars(&value, MAX_CELL_CHARS);
                            for _ in 0..cell_repeat {
                                if row.len() < MAX_SHEET_COLS {
                                    row.push(value.clone());
                                }
                            }
                        }
                        in_cell = false;
                        cell_text.clear();
                        cell_value = None;
                    }
                    "table:table-row" => {
                        let normalized = normalize_row(std::mem::take(&mut row));
                        let empty = normalized.is_empty();
                        let times = if empty { 1 } else { row_repeat };
                        for _ in 0..times {
                            if rows.len() < MAX_SHEET_ROWS {
                                rows.push(normalized.clone());
                            }
                        }
                    }
                    "table:table" => {
                        if in_sheet {
                            let name = if sheet_name.trim().is_empty() {
                                format!("Sheet{}", sheets.len() + 1)
                            } else {
                                sheet_name.trim().to_string()
                            };
                            sheets.push(SheetData {
                                name,
                                rows: trim_sheet(std::mem::take(&mut rows)),
                            });
                            in_sheet = false;
                            if sheets.len() >= MAX_SHEETS {
                                break;
                            }
                        }
                    }
                    _ => {}
                }
                continue;
            }
            match name {
                "table:table" => {
                    in_sheet = true;
                    sheet_name = attr_exact(tag.attrs, "table:name").unwrap_or_default();
                    rows.clear();
                    row.clear();
                }
                "table:table-row" => {
                    row.clear();
                    row_repeat = attr_exact(tag.attrs, "table:number-rows-repeated")
                        .and_then(|v| v.parse::<usize>().ok())
                        .unwrap_or(1)
                        .clamp(1, MAX_SHEET_ROWS);
                }
                "table:table-cell" | "table:covered-table-cell" => {
                    in_cell = true;
                    cell_text.clear();
                    cell_value = attr_exact(tag.attrs, "office:value")
                        .or_else(|| attr_exact(tag.attrs, "office:boolean-value"))
                        .or_else(|| attr_exact(tag.attrs, "office:date-value"))
                        .or_else(|| attr_exact(tag.attrs, "office:string-value"));
                    cell_repeat = attr_exact(tag.attrs, "table:number-columns-repeated")
                        .and_then(|v| v.parse::<usize>().ok())
                        .unwrap_or(1)
                        .clamp(1, MAX_SHEET_COLS);
                }
                "text:p" => {
                    capture = true;
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if capture && in_cell {
            cell_text.push_str(chunk);
        }
    }
    if sheets.is_empty() {
        return Err(PulpError::ReflowCorrupt);
    }
    Ok(SheetDocument {
        format_id: "ods".to_string(),
        title,
        sheets,
    })
}

// ---------------------------------------------------------------------------------------------
// CSV / TSV
// ---------------------------------------------------------------------------------------------

fn parse_delimited(
    bytes: &[u8],
    format_id: &str,
    file_name: &str,
) -> Result<SheetDocument, PulpError> {
    if bytes.len() > MAX_INPUT_BYTES {
        return Err(PulpError::ReflowTooLarge);
    }
    let text = normalize_newlines(&decode_text(bytes));
    let delimiter = if format_id == "tsv" { '\t' } else { ',' };
    let mut rows: Vec<Vec<String>> = Vec::new();
    let mut row: Vec<String> = Vec::new();
    let mut cell = String::new();
    let mut in_quotes = false;
    let mut chars = text.chars().peekable();
    while let Some(ch) = chars.next() {
        if in_quotes {
            if ch == '"' {
                if chars.peek() == Some(&'"') {
                    chars.next();
                    cell.push('"');
                } else {
                    in_quotes = false;
                }
            } else {
                cell.push(ch);
            }
            continue;
        }
        if ch == '"' && cell.is_empty() {
            in_quotes = true;
        } else if ch == delimiter {
            row.push(truncate_chars(cell.trim(), MAX_CELL_CHARS));
            cell.clear();
        } else if ch == '\n' {
            row.push(truncate_chars(cell.trim(), MAX_CELL_CHARS));
            cell.clear();
            rows.push(normalize_row(std::mem::take(&mut row)));
            if rows.len() >= MAX_SHEET_ROWS {
                break;
            }
        } else {
            cell.push(ch);
        }
    }
    if !cell.trim().is_empty() || !row.is_empty() {
        row.push(truncate_chars(cell.trim(), MAX_CELL_CHARS));
        rows.push(normalize_row(row));
    }
    let rows = trim_sheet(rows);
    Ok(SheetDocument {
        format_id: format_id.to_string(),
        title: file_stem(file_name),
        sheets: vec![SheetData {
            name: "Sheet1".to_string(),
            rows,
        }],
    })
}

// ---------------------------------------------------------------------------------------------
// PPTX
// ---------------------------------------------------------------------------------------------

fn parse_slide_pptx(xml: &str) -> SlideData {
    let mut title = String::new();
    let mut blocks: Vec<ReflowBlock> = Vec::new();
    let mut placeholder: Option<String> = None;
    let mut paras: Vec<String> = Vec::new();
    let mut current = String::new();
    let mut in_text = false;
    let mut in_body = false;
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            let name = tag.name.as_str();
            if tag.closing {
                match name {
                    "a:t" => in_text = false,
                    "a:p" => {
                        let cleaned = collapse_ws(&decode_entities(&std::mem::take(&mut current)));
                        if !cleaned.is_empty() {
                            paras.push(cleaned);
                        }
                    }
                    "p:txbody" => {
                        in_body = false;
                        let is_title =
                            matches!(placeholder.as_deref(), Some("title") | Some("ctrtitle"));
                        if is_title && title.is_empty() && !paras.is_empty() {
                            title = paras.join(" ");
                        } else {
                            for text in paras.drain(..) {
                                if blocks.len() < 200 {
                                    blocks.push(ReflowBlock {
                                        kind: ReflowBlockKind::Paragraph,
                                        text,
                                        level: 0,
                                        image_name: None,
                                    });
                                }
                            }
                        }
                        paras.clear();
                        placeholder = None;
                    }
                    _ => {}
                }
                continue;
            }
            match name {
                "p:sp" => {
                    placeholder = None;
                    paras.clear();
                }
                "p:ph" => {
                    placeholder = Some(
                        attr_exact(tag.attrs, "type")
                            .unwrap_or_else(|| "body".to_string())
                            .to_ascii_lowercase(),
                    );
                }
                "p:txbody" => {
                    in_body = true;
                    paras.clear();
                }
                "a:p" => current.clear(),
                "a:t" => in_text = true,
                "a:br" => {
                    if in_body {
                        current.push(' ');
                    }
                }
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if in_text {
            current.push_str(chunk);
        }
    }
    if title.is_empty() {
        title = blocks.first().map(|b| b.text.clone()).unwrap_or_default();
    }
    SlideData { title, blocks }
}

fn parse_pptx(bytes: &[u8], file_name: &str) -> Result<SlideDeck, PulpError> {
    let mut archive = open_zip(bytes)?;
    let mut title = file_stem(file_name);
    let mut author = String::new();
    if let Some(core) = zip_text(&mut archive, "docProps/core.xml") {
        if let Some(value) = first_tag_text(&core, "dc:title") {
            title = value;
        }
        if let Some(value) = first_tag_text(&core, "dc:creator") {
            author = value;
        }
    }
    let presentation =
        zip_text(&mut archive, "ppt/presentation.xml").ok_or(PulpError::ReflowCorrupt)?;
    let rels = zip_text(&mut archive, "ppt/_rels/presentation.xml.rels")
        .map(|x| parse_rels(&x))
        .unwrap_or_default();
    let mut slide_rids: Vec<String> = Vec::new();
    let mut i = 0usize;
    while i < presentation.len() {
        let Some(rel) = presentation[i..].find('<') else {
            break;
        };
        let start = i + rel;
        let Some(gt) = presentation[start..].find('>') else {
            break;
        };
        let body = &presentation[start + 1..start + gt];
        i = start + gt + 1;
        if body.starts_with('/') {
            continue;
        }
        let tag = parse_tag(body);
        if tag.name == "p:sldid" {
            if let Some(rid) = attr_exact(tag.attrs, "r:id") {
                slide_rids.push(rid);
            }
        }
    }
    let mut slides: Vec<SlideData> = Vec::new();
    for rid in slide_rids {
        if slides.len() >= MAX_SLIDES {
            break;
        }
        let Some((_, target)) = rels.iter().find(|(id, _)| *id == rid) else {
            continue;
        };
        let path = resolve_part("ppt/", target);
        let Some(xml) = zip_text(&mut archive, &path) else {
            continue;
        };
        slides.push(parse_slide_pptx(&xml));
    }
    if slides.is_empty() {
        return Err(PulpError::ReflowCorrupt);
    }
    Ok(SlideDeck {
        format_id: "pptx".to_string(),
        title,
        author,
        slides,
    })
}

// ---------------------------------------------------------------------------------------------
// ODP
// ---------------------------------------------------------------------------------------------

fn parse_odp(bytes: &[u8], file_name: &str) -> Result<SlideDeck, PulpError> {
    let mut archive = open_zip(bytes)?;
    let mut title = file_stem(file_name);
    let mut author = String::new();
    if let Some(meta) = zip_text(&mut archive, "meta.xml") {
        if let Some(value) = first_tag_text(&meta, "dc:title") {
            title = value;
        }
        if let Some(value) = first_tag_text(&meta, "dc:creator") {
            author = value;
        }
    }
    let xml = zip_text(&mut archive, "content.xml").ok_or(PulpError::ReflowCorrupt)?;
    let mut slides: Vec<SlideData> = Vec::new();
    let mut in_page = false;
    let mut page_name = String::new();
    let mut slide_title = String::new();
    let mut blocks: Vec<ReflowBlock> = Vec::new();
    let mut para = String::new();
    let mut heading_level: i32 = 0;
    let mut i = 0usize;
    while i < xml.len() {
        if xml.as_bytes()[i] == b'<' {
            let Some(gt_rel) = xml[i..].find('>') else {
                break;
            };
            let body = &xml[i + 1..i + gt_rel];
            i += gt_rel + 1;
            let tag = parse_tag(body);
            let name = tag.name.as_str();
            if tag.closing {
                match name {
                    "text:h" | "text:p" => {
                        let cleaned = collapse_ws(&decode_entities(&std::mem::take(&mut para)));
                        let level = heading_level;
                        heading_level = 0;
                        if in_page && !cleaned.is_empty() && blocks.len() < 200 {
                            if level > 0 && slide_title.is_empty() {
                                slide_title = cleaned;
                            } else if level > 0 {
                                blocks.push(ReflowBlock {
                                    kind: ReflowBlockKind::Heading,
                                    text: cleaned,
                                    level: level.clamp(1, 6),
                                    image_name: None,
                                });
                            } else {
                                blocks.push(ReflowBlock {
                                    kind: ReflowBlockKind::Paragraph,
                                    text: cleaned,
                                    level: 0,
                                    image_name: None,
                                });
                            }
                        }
                    }
                    "draw:page" => {
                        if in_page {
                            let final_title = if slide_title.trim().is_empty() {
                                page_name.trim().to_string()
                            } else {
                                slide_title.trim().to_string()
                            };
                            slides.push(SlideData {
                                title: final_title,
                                blocks: std::mem::take(&mut blocks),
                            });
                            in_page = false;
                            if slides.len() >= MAX_SLIDES {
                                break;
                            }
                        }
                    }
                    _ => {}
                }
                continue;
            }
            match name {
                "draw:page" => {
                    in_page = true;
                    page_name = attr_exact(tag.attrs, "draw:name").unwrap_or_default();
                    slide_title.clear();
                    blocks.clear();
                    para.clear();
                }
                "text:h" => {
                    para.clear();
                    heading_level = attr_exact(tag.attrs, "text:outline-level")
                        .and_then(|v| v.parse::<i32>().ok())
                        .unwrap_or(1)
                        .clamp(1, 6);
                }
                "text:p" => {
                    para.clear();
                    heading_level = 0;
                }
                "text:line-break" | "text:tab" | "text:s" => para.push(' '),
                _ => {}
            }
            continue;
        }
        let next = xml[i..].find('<').map(|p| i + p).unwrap_or(xml.len());
        let chunk = &xml[i..next];
        i = next;
        if in_page && !chunk.trim().is_empty() {
            para.push_str(chunk);
        }
    }
    if in_page && !blocks.is_empty() {
        let final_title = if slide_title.trim().is_empty() {
            page_name.trim().to_string()
        } else {
            slide_title.trim().to_string()
        };
        slides.push(SlideData {
            title: final_title,
            blocks,
        });
    }
    if slides.is_empty() {
        return Err(PulpError::ReflowCorrupt);
    }
    Ok(SlideDeck {
        format_id: "odp".to_string(),
        title,
        author,
        slides,
    })
}

// ---------------------------------------------------------------------------------------------
// Entry points
// ---------------------------------------------------------------------------------------------

/// Extracts a word-processing document (DOCX or ODT) into the reflow document model, including
/// paragraphs, headings, lists, embedded images and tables (as [`ReflowBlockKind::Table`] blocks).
pub fn extract_office(
    bytes: &[u8],
    format_id: &str,
    file_name: &str,
) -> Result<ReflowDocument, PulpError> {
    match format_id {
        "docx" => parse_docx(bytes, file_name),
        "odt" => parse_odt(bytes, file_name),
        _ => Err(PulpError::ReflowUnsupported),
    }
}

/// Extracts a spreadsheet (XLSX, ODS, CSV or TSV) into rows of cell text.
pub fn extract_sheet(
    bytes: &[u8],
    format_id: &str,
    file_name: &str,
) -> Result<SheetDocument, PulpError> {
    match format_id {
        "xlsx" => parse_xlsx(bytes, file_name),
        "ods" => parse_ods(bytes, file_name),
        "csv" | "tsv" => parse_delimited(bytes, format_id, file_name),
        _ => Err(PulpError::ReflowUnsupported),
    }
}

/// Extracts a presentation (PPTX or ODP) into slides of titled blocks.
pub fn extract_slides(
    bytes: &[u8],
    format_id: &str,
    file_name: &str,
) -> Result<SlideDeck, PulpError> {
    match format_id {
        "pptx" => parse_pptx(bytes, file_name),
        "odp" => parse_odp(bytes, file_name),
        _ => Err(PulpError::ReflowUnsupported),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn build_zip(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut buf = Cursor::new(Vec::new());
        {
            let mut zip = zip::ZipWriter::new(&mut buf);
            for (name, data) in entries {
                let options = zip::write::SimpleFileOptions::default()
                    .compression_method(zip::CompressionMethod::Deflated);
                zip.start_file(*name, options).expect("start file");
                zip.write_all(data).expect("write entry");
            }
            zip.finish().expect("finish zip");
        }
        buf.into_inner()
    }

    fn docx_fixture() -> Vec<u8> {
        let document = r#"<?xml version="1.0" encoding="UTF-8"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<w:body>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Quarterly Report</w:t></w:r></w:p>
<w:p><w:r><w:t>Intro paragraph with </w:t></w:r><w:r><w:t>two runs.</w:t></w:r></w:p>
<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>First item</w:t></w:r></w:p>
<w:tbl>
<w:tr><w:tc><w:p><w:r><w:t>Name</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Value</w:t></w:r></w:p></w:tc></w:tr>
<w:tr><w:tc><w:p><w:r><w:t>Alpha</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>42</w:t></w:r></w:p></w:tc></w:tr>
</w:tbl>
<w:p><w:r><w:drawing><a:blip r:embed="rId5"/></w:drawing></w:r></w:p>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Second Chapter</w:t></w:r></w:p>
<w:p><w:r><w:t>Closing words.</w:t></w:r></w:p>
</w:body></w:document>"#;
        let rels = r#"<?xml version="1.0"?><Relationships><Relationship Id="rId5" Type="image" Target="media/chart.png"/></Relationships>"#;
        let core = r#"<cp:coreProperties><dc:title>Quarterly Report</dc:title><dc:creator>Pulp QA</dc:creator></cp:coreProperties>"#;
        build_zip(&[
            ("word/document.xml", document.as_bytes()),
            ("word/_rels/document.xml.rels", rels.as_bytes()),
            ("docProps/core.xml", core.as_bytes()),
            ("word/media/chart.png", b"fakepng"),
        ])
    }

    fn odt_fixture() -> Vec<u8> {
        let content = r#"<?xml version="1.0"?>
<office:document-content xmlns:office="urn:oasis" xmlns:text="urn:oasis:text" xmlns:table="urn:oasis:table" xmlns:draw="urn:oasis:draw" xmlns:xlink="http://www.w3.org/1999/xlink">
<office:body><office:text>
<text:h text:outline-level="1">Open Report</text:h>
<text:p>First paragraph of the ODT.</text:p>
<text:list><text:list-item><text:p>Listed item</text:p></text:list-item></text:list>
<table:table table:name="Data">
<table:table-row><table:table-cell><text:p>Key</text:p></table:table-cell><table:table-cell><text:p>Amount</text:p></table:table-cell></table:table-row>
<table:table-row><table:table-cell><text:p>Beta</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="17"><text:p>17</text:p></table:table-cell></table:table-row>
</table:table>
<text:p>Before image</text:p>
<draw:image xlink:href="Pictures/pic.png"/>
</office:text></office:body></office:document-content>"#;
        let meta = r#"<office:document-meta><dc:title>Open Report</dc:title><dc:creator>Writer</dc:creator></office:document-meta>"#;
        build_zip(&[
            ("content.xml", content.as_bytes()),
            ("meta.xml", meta.as_bytes()),
            ("Pictures/pic.png", b"fakeimg"),
        ])
    }

    #[test]
    fn docx_extracts_chapters_table_image_and_author() {
        let doc = extract_office(&docx_fixture(), "docx", "report.docx").expect("docx");
        assert_eq!(doc.title, "Quarterly Report");
        assert_eq!(doc.author, "Pulp QA");
        assert_eq!(doc.chapters.len(), 2);
        assert_eq!(doc.chapters[0].title, "Quarterly Report");
        let blocks = &doc.chapters[0].blocks;
        assert_eq!(blocks[0].kind, ReflowBlockKind::Heading);
        assert_eq!(blocks[0].text, "Quarterly Report");
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Paragraph
                && b.text == "Intro paragraph with two runs."));
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::ListItem && b.text == "First item"));
        let table = blocks
            .iter()
            .find(|b| b.kind == ReflowBlockKind::Table)
            .expect("table block");
        let lines: Vec<&str> = table.text.split('\n').collect();
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0], "Name\tValue");
        assert_eq!(lines[1], "Alpha\t42");
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Image
                && b.image_name.as_deref() == Some("chart.png")));
        assert_eq!(doc.images.len(), 1);
        assert_eq!(doc.images[0].mime, "image/png");
        assert_eq!(doc.chapters[1].title, "Second Chapter");
        assert_eq!(doc.chapters[1].blocks[1].text, "Closing words.");
    }

    #[test]
    fn odt_extracts_heading_list_table_and_image() {
        let doc = extract_office(&odt_fixture(), "odt", "open.odt").expect("odt");
        assert_eq!(doc.title, "Open Report");
        assert_eq!(doc.author, "Writer");
        let blocks = &doc.chapters[0].blocks;
        assert_eq!(blocks[0].kind, ReflowBlockKind::Heading);
        assert_eq!(blocks[0].text, "Open Report");
        assert!(blocks.iter().any(
            |b| b.kind == ReflowBlockKind::Paragraph && b.text == "First paragraph of the ODT."
        ));
        assert!(blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::ListItem && b.text == "Listed item"));
        let table = blocks
            .iter()
            .find(|b| b.kind == ReflowBlockKind::Table)
            .expect("table block");
        assert_eq!(table.text, "Key\tAmount\nBeta\t17");
        assert!(blocks.iter().any(
            |b| b.kind == ReflowBlockKind::Image && b.image_name.as_deref() == Some("pic.png")
        ));
    }

    #[test]
    fn csv_and_tsv_parse_quotes_and_rows() {
        let csv = b"Name,Note\n\"Pulp, reader\",\"Line \"\"one\"\"\"\nSimple,ok\n";
        let sheet = extract_sheet(csv, "csv", "table.csv").expect("csv");
        assert_eq!(sheet.title, "table");
        assert_eq!(sheet.sheets.len(), 1);
        let rows = &sheet.sheets[0].rows;
        assert_eq!(rows.len(), 3);
        assert_eq!(rows[0], vec!["Name", "Note"]);
        assert_eq!(rows[1], vec!["Pulp, reader", "Line \"one\""]);
        assert_eq!(rows[2], vec!["Simple", "ok"]);

        let tsv = b"a\tb\tc\n1\t2\t3\n";
        let sheet = extract_sheet(tsv, "tsv", "data.tsv").expect("tsv");
        assert_eq!(sheet.sheets[0].rows[1], vec!["1", "2", "3"]);
    }

    #[test]
    fn xlsx_extracts_shared_strings_and_numbers() {
        let workbook = r#"<workbook xmlns:r="rel"><sheets><sheet name="Budget" sheetId="1" r:id="rId1"/><sheet name="Empty" sheetId="2" r:id="rId2"/></sheets></workbook>"#;
        let rels = r#"<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Target="worksheets/sheet2.xml"/></Relationships>"#;
        let shared =
            r#"<sst><si><t>Item</t></si><si><r><t>Cost</t></r><r><t> (USD)</t></r></si></sst>"#;
        let sheet1 = r#"<worksheet><sheetData>
<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
<row r="2"><c r="A2" t="inlineStr"><is><t>Book</t></is></c><c r="B2"><v>12.5</v></c></row>
<row r="3"><c r="A3" t="b"><v>1</v></c></row>
</sheetData></worksheet>"#;
        let sheet2 = r#"<worksheet><sheetData/></worksheet>"#;
        let core = r#"<cp><dc:title>Budget 2027</dc:title></cp>"#;
        let bytes = build_zip(&[
            ("xl/workbook.xml", workbook.as_bytes()),
            ("xl/_rels/workbook.xml.rels", rels.as_bytes()),
            ("xl/sharedStrings.xml", shared.as_bytes()),
            ("xl/worksheets/sheet1.xml", sheet1.as_bytes()),
            ("xl/worksheets/sheet2.xml", sheet2.as_bytes()),
            ("docProps/core.xml", core.as_bytes()),
        ]);
        let doc = extract_sheet(&bytes, "xlsx", "budget.xlsx").expect("xlsx");
        assert_eq!(doc.title, "Budget 2027");
        assert_eq!(doc.sheets.len(), 2);
        assert_eq!(doc.sheets[0].name, "Budget");
        let rows = &doc.sheets[0].rows;
        assert_eq!(rows[0], vec!["Item", "Cost (USD)"]);
        assert_eq!(rows[1], vec!["Book", "12.5"]);
        assert_eq!(rows[2], vec!["TRUE"]);
        assert!(doc.sheets[1].rows.is_empty());
    }

    #[test]
    fn ods_expands_repeats_and_reads_values() {
        let content = r#"<office:document-content xmlns:office="urn:oasis" xmlns:table="urn:oasis:table" xmlns:text="urn:oasis:text">
<office:body><office:spreadsheet>
<table:table table:name="Stats">
<table:table-row><table:table-cell office:value-type="string"><text:p>Month</text:p></table:table-cell><table:table-cell office:value-type="string"><text:p>Sales</text:p></table:table-cell></table:table-row>
<table:table-row><table:table-cell office:value-type="string"><text:p>Jan</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="120"><text:p>120</text:p></table:table-cell></table:table-row>
<table:table-row table:number-rows-repeated="2"><table:table-cell office:value-type="string"><text:p>Feb</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="90"><text:p>90</text:p></table:table-cell></table:table-row>
<table:table-row table:number-rows-repeated="1000"><table:table-cell table:number-columns-repeated="1024"/></table:table-row>
</table:table>
</office:spreadsheet></office:body></office:document-content>"#;
        let bytes = build_zip(&[("content.xml", content.as_bytes())]);
        let doc = extract_sheet(&bytes, "ods", "stats.ods").expect("ods");
        assert_eq!(doc.sheets[0].name, "Stats");
        let rows = &doc.sheets[0].rows;
        assert_eq!(rows.len(), 4);
        assert_eq!(rows[0], vec!["Month", "Sales"]);
        assert_eq!(rows[1], vec!["Jan", "120"]);
        assert_eq!(rows[2], vec!["Feb", "90"]);
        assert_eq!(rows[3], vec!["Feb", "90"]);
    }

    #[test]
    fn pptx_extracts_titles_and_body_text() {
        let presentation = r#"<p:presentation xmlns:p="urn:p" xmlns:r="rel"><p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId3"/></p:sldIdLst></p:presentation>"#;
        let rels = r#"<Relationships><Relationship Id="rId2" Target="slides/slide1.xml"/><Relationship Id="rId3" Target="slides/slide2.xml"/></Relationships>"#;
        let slide1 = r#"<p:sld xmlns:p="urn:p" xmlns:a="urn:a"><p:cSld><p:spTree>
<p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>Welcome to Pulp</a:t></a:r></a:p></p:txBody></p:sp>
<p:sp><p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>First point</a:t></a:r></a:p><a:p><a:r><a:t>Second point</a:t></a:r></a:p></p:txBody></p:sp>
</p:spTree></p:cSld></p:sld>"#;
        let slide2 = r#"<p:sld xmlns:p="urn:p" xmlns:a="urn:a"><p:cSld><p:spTree>
<p:sp><p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>Thanks</a:t></a:r></a:p></p:txBody></p:sp>
</p:spTree></p:cSld></p:sld>"#;
        let core = r#"<cp><dc:title>Pulp Deck</dc:title><dc:creator>Team</dc:creator></cp>"#;
        let bytes = build_zip(&[
            ("ppt/presentation.xml", presentation.as_bytes()),
            ("ppt/_rels/presentation.xml.rels", rels.as_bytes()),
            ("ppt/slides/slide1.xml", slide1.as_bytes()),
            ("ppt/slides/slide2.xml", slide2.as_bytes()),
            ("docProps/core.xml", core.as_bytes()),
        ]);
        let deck = extract_slides(&bytes, "pptx", "deck.pptx").expect("pptx");
        assert_eq!(deck.title, "Pulp Deck");
        assert_eq!(deck.author, "Team");
        assert_eq!(deck.slides.len(), 2);
        assert_eq!(deck.slides[0].title, "Welcome to Pulp");
        assert_eq!(deck.slides[0].blocks.len(), 2);
        assert_eq!(deck.slides[0].blocks[1].text, "Second point");
        assert_eq!(deck.slides[1].title, "Thanks");
        assert!(deck.slides[1].blocks.is_empty());
    }

    #[test]
    fn odp_extracts_pages_with_titles_and_body() {
        let content = r#"<office:document-content xmlns:office="urn:oasis" xmlns:draw="urn:oasis:draw" xmlns:text="urn:oasis:text" xmlns:presentation="urn:oasis:presentation">
<office:body><office:presentation>
<draw:page draw:name="Page1">
<text:h text:outline-level="1">Roadmap</text:h>
<text:p>Ship stage five</text:p>
<text:p>Keep it fast</text:p>
</draw:page>
<draw:page draw:name="Page2">
<text:p>Only body text</text:p>
</draw:page>
</office:presentation></office:body></office:document-content>"#;
        let meta =
            r#"<office:document-meta><dc:title>Pulp Roadmap</dc:title></office:document-meta>"#;
        let bytes = build_zip(&[
            ("content.xml", content.as_bytes()),
            ("meta.xml", meta.as_bytes()),
        ]);
        let deck = extract_slides(&bytes, "odp", "roadmap.odp").expect("odp");
        assert_eq!(deck.title, "Pulp Roadmap");
        assert_eq!(deck.slides.len(), 2);
        assert_eq!(deck.slides[0].title, "Roadmap");
        assert_eq!(deck.slides[0].blocks.len(), 2);
        assert_eq!(deck.slides[0].blocks[0].text, "Ship stage five");
        assert_eq!(deck.slides[1].title, "Page2");
    }

    #[test]
    fn hostile_inputs_fail_cleanly() {
        assert!(matches!(
            extract_office(b"not a zip", "docx", "x.docx"),
            Err(PulpError::ReflowCorrupt)
        ));
        assert!(matches!(
            extract_sheet(b"PK\x03\x04broken", "xlsx", "x.xlsx"),
            Err(PulpError::ReflowCorrupt)
        ));
        assert!(matches!(
            extract_slides(b"", "pptx", "x.pptx"),
            Err(PulpError::ReflowCorrupt)
        ));
        assert!(matches!(
            extract_office(b"", "pdf", "x.pdf"),
            Err(PulpError::ReflowUnsupported)
        ));
        let big = vec![b'a'; MAX_INPUT_BYTES + 1];
        assert!(matches!(
            extract_sheet(&big, "csv", "big.csv"),
            Err(PulpError::ReflowTooLarge)
        ));
    }
}
