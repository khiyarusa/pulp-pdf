//! Full-text search index over the library.
//!
//! The index is a flat binary blob owned by Kotlin (stored in the app's private files directory)
//! and updated through [`upsert`] / [`remove`]; [`search`] scans it with Persian/Arabic-aware
//! normalisation and returns page-level hits with snippets. Everything is bounded so a corrupt or
//! hostile blob can never allocate unbounded memory.

use crate::error::PulpError;
use crate::search::normalize_search;

/// Magic prefix of a serialised search index.
const MAGIC: &[u8; 4] = b"PLPX";
/// Format version of a serialised search index.
const VERSION: u8 = 1;
/// Maximum number of documents kept in one index.
pub const MAX_DOCS: usize = 5_000;
/// Maximum number of pages stored for one document.
pub const MAX_PAGES_PER_DOC: usize = 5_000;
/// Maximum bytes of page text stored for one document.
pub const MAX_DOC_BYTES: usize = 4 << 20;
/// Maximum bytes of the serialised index.
pub const MAX_INDEX_BYTES: usize = 64 << 20;
/// Maximum whitespace-separated terms honoured in one query.
pub const MAX_QUERY_TERMS: usize = 8;
/// Maximum hits returned for one query.
pub const MAX_HITS: u32 = 500;
/// Characters of context kept before a snippet match.
const SNIPPET_BEFORE: usize = 44;
/// Characters of context kept after a snippet match.
const SNIPPET_AFTER: usize = 76;
/// Score bonus for a query term found in the document title.
const TITLE_BONUS: u32 = 8;

/// One indexed document: stable id, display title and page texts.
#[derive(Debug, Clone, PartialEq, Eq)]
struct Doc {
    id: String,
    title: String,
    pages: Vec<String>,
}

/// One search result with its page, snippet and relevance score.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Hit {
    /// Id of the matching document.
    pub doc_id: String,
    /// Display title of the matching document.
    pub title: String,
    /// Zero-based page (or chapter/sheet) index inside the document.
    pub page_index: u32,
    /// Short excerpt around the first match in the original text.
    pub snippet: String,
    /// Relevance score (occurrences plus title bonus).
    pub score: u32,
    /// Total occurrences of all query terms on this page.
    pub matches: u32,
}

struct Reader<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn take(&mut self, len: usize) -> Result<&'a [u8], PulpError> {
        let end = self.pos.checked_add(len).ok_or(PulpError::IndexCorrupt)?;
        if end > self.bytes.len() {
            return Err(PulpError::IndexCorrupt);
        }
        let slice = &self.bytes[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    fn u8(&mut self) -> Result<u8, PulpError> {
        Ok(self.take(1)?[0])
    }

    fn u32(&mut self) -> Result<u32, PulpError> {
        let raw = self.take(4)?;
        Ok(u32::from_le_bytes([raw[0], raw[1], raw[2], raw[3]]))
    }

    fn string(&mut self) -> Result<String, PulpError> {
        let len = self.u32()? as usize;
        if len > MAX_DOC_BYTES {
            return Err(PulpError::IndexCorrupt);
        }
        let raw = self.take(len)?;
        String::from_utf8(raw.to_vec()).map_err(|_| PulpError::IndexCorrupt)
    }
}

fn decode(bytes: &[u8]) -> Result<Vec<Doc>, PulpError> {
    if bytes.is_empty() {
        return Ok(Vec::new());
    }
    if bytes.len() > MAX_INDEX_BYTES {
        return Err(PulpError::IndexTooLarge);
    }
    let mut reader = Reader { bytes, pos: 0 };
    if reader.take(4)? != MAGIC {
        return Err(PulpError::IndexCorrupt);
    }
    if reader.u8()? != VERSION {
        return Err(PulpError::IndexCorrupt);
    }
    let count = reader.u32()? as usize;
    if count > MAX_DOCS {
        return Err(PulpError::IndexCorrupt);
    }
    let mut docs = Vec::with_capacity(count.min(1024));
    for _ in 0..count {
        let id = reader.string()?;
        let title = reader.string()?;
        let page_count = reader.u32()? as usize;
        if page_count > MAX_PAGES_PER_DOC {
            return Err(PulpError::IndexCorrupt);
        }
        let mut pages = Vec::with_capacity(page_count.min(256));
        for _ in 0..page_count {
            pages.push(reader.string()?);
        }
        docs.push(Doc { id, title, pages });
    }
    if reader.pos != bytes.len() {
        return Err(PulpError::IndexCorrupt);
    }
    Ok(docs)
}

fn encode(docs: &[Doc]) -> Result<Vec<u8>, PulpError> {
    let mut size = 4usize + 1 + 4;
    for doc in docs {
        size = size
            .checked_add(4 + doc.id.len() + 4 + doc.title.len() + 4)
            .ok_or(PulpError::IndexTooLarge)?;
        for page in &doc.pages {
            size = size
                .checked_add(4 + page.len())
                .ok_or(PulpError::IndexTooLarge)?;
        }
    }
    if size > MAX_INDEX_BYTES {
        return Err(PulpError::IndexTooLarge);
    }
    let mut out = Vec::with_capacity(size);
    out.extend_from_slice(MAGIC);
    out.push(VERSION);
    out.extend_from_slice(&(docs.len() as u32).to_le_bytes());
    for doc in docs {
        put_string(&mut out, &doc.id);
        put_string(&mut out, &doc.title);
        out.extend_from_slice(&(doc.pages.len() as u32).to_le_bytes());
        for page in &doc.pages {
            put_string(&mut out, page);
        }
    }
    Ok(out)
}

fn put_string(out: &mut Vec<u8>, text: &str) {
    out.extend_from_slice(&(text.len() as u32).to_le_bytes());
    out.extend_from_slice(text.as_bytes());
}

/// Truncates `pages` so the stored text stays within [`MAX_DOC_BYTES`] and [`MAX_PAGES_PER_DOC`].
fn bounded_pages(pages: &[String]) -> Vec<String> {
    let mut out = Vec::new();
    let mut budget = MAX_DOC_BYTES;
    for page in pages.iter().take(MAX_PAGES_PER_DOC) {
        if budget == 0 {
            break;
        }
        if page.len() <= budget {
            budget -= page.len();
            out.push(page.clone());
            continue;
        }
        let mut cut = budget;
        while cut > 0 && !page.is_char_boundary(cut) {
            cut -= 1;
        }
        out.push(page[..cut].to_string());
        budget = 0;
    }
    out
}

/// Inserts or replaces one document in the serialised index and returns the new blob.
pub fn upsert(
    index: &[u8],
    doc_id: &str,
    title: &str,
    pages: &[String],
) -> Result<Vec<u8>, PulpError> {
    if doc_id.trim().is_empty() {
        return Err(PulpError::Malformed);
    }
    let mut docs = decode(index)?;
    let bounded = bounded_pages(pages);
    let doc = Doc {
        id: doc_id.to_string(),
        title: title.to_string(),
        pages: bounded,
    };
    if let Some(slot) = docs.iter_mut().find(|existing| existing.id == doc_id) {
        *slot = doc;
    } else {
        if docs.len() >= MAX_DOCS {
            return Err(PulpError::IndexTooLarge);
        }
        docs.push(doc);
    }
    encode(&docs)
}

/// Removes one document from the serialised index and returns the new blob.
pub fn remove(index: &[u8], doc_id: &str) -> Result<Vec<u8>, PulpError> {
    let mut docs = decode(index)?;
    docs.retain(|doc| doc.id != doc_id);
    encode(&docs)
}

/// Number of documents stored in the index (0 for an empty or unreadable blob).
pub fn doc_count(index: &[u8]) -> u32 {
    decode(index).map(|docs| docs.len() as u32).unwrap_or(0)
}

fn count_matches(haystack: &str, needle: &str) -> u32 {
    if needle.is_empty() {
        return 0;
    }
    let mut count = 0u32;
    let mut rest = haystack;
    while let Some(pos) = rest.find(needle) {
        count = count.saturating_add(1);
        rest = &rest[pos + needle.len()..];
    }
    count
}

fn collapse_whitespace(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut space = false;
    for ch in text.chars() {
        if ch.is_whitespace() {
            if !out.is_empty() {
                space = true;
            }
            continue;
        }
        if space {
            out.push(' ');
            space = false;
        }
        out.push(ch);
    }
    out
}

/// Builds a one-line snippet around the match starting at `match_char` in `original`.
fn snippet(original: &str, match_char: usize, match_len: usize) -> String {
    let chars: Vec<char> = original.chars().collect();
    if chars.is_empty() {
        return String::new();
    }
    let start = match_char.saturating_sub(SNIPPET_BEFORE);
    let end = (match_char + match_len + SNIPPET_AFTER).min(chars.len());
    let mut text = String::new();
    if start > 0 {
        text.push('…');
    }
    text.extend(&chars[start..end]);
    if end < chars.len() {
        text.push('…');
    }
    collapse_whitespace(&text)
}

/// Searches the index for `query` (all whitespace-separated terms must occur on the page).
///
/// A corrupt blob simply yields no hits so the library search never crashes.
pub fn search(index: &[u8], query: &str, limit: u32) -> Vec<Hit> {
    let docs = match decode(index) {
        Ok(docs) => docs,
        Err(_) => return Vec::new(),
    };
    let normalised_query = normalize_search(query);
    let terms: Vec<&str> = normalised_query
        .split_whitespace()
        .take(MAX_QUERY_TERMS)
        .collect();
    if terms.is_empty() {
        return Vec::new();
    }
    let cap = limit.min(MAX_HITS) as usize;
    if cap == 0 {
        return Vec::new();
    }
    let mut hits: Vec<Hit> = Vec::new();
    for doc in &docs {
        let norm_title = normalize_search(&doc.title);
        let mut title_bonus = 0u32;
        for term in &terms {
            if norm_title.contains(term) {
                title_bonus = title_bonus.saturating_add(TITLE_BONUS);
            }
        }
        for (page_index, page) in doc.pages.iter().enumerate() {
            if page.is_empty() {
                continue;
            }
            let (norm_page, map) = crate::search::normalize_with_map(page);
            if norm_page.is_empty() {
                continue;
            }
            let mut total = 0u32;
            let mut first: Option<(usize, usize)> = None;
            let mut all_present = true;
            for term in &terms {
                let count = count_matches(&norm_page, term);
                if count == 0 {
                    all_present = false;
                    break;
                }
                total = total.saturating_add(count);
                if first.is_none() {
                    if let Some(byte_pos) = norm_page.find(term) {
                        let norm_char = norm_page[..byte_pos].chars().count();
                        let len_chars = term.chars().count();
                        if let (Some(start_orig), Some(end_orig)) = (
                            map.get(norm_char),
                            map.get(norm_char + len_chars.saturating_sub(1)),
                        ) {
                            first = Some((*start_orig, end_orig.saturating_sub(*start_orig) + 1));
                        }
                    }
                }
            }
            if !all_present {
                continue;
            }
            let (match_char, match_len) = first.unwrap_or((0, 1));
            hits.push(Hit {
                doc_id: doc.id.clone(),
                title: doc.title.clone(),
                page_index: page_index as u32,
                snippet: snippet(page, match_char, match_len),
                score: total.saturating_add(title_bonus),
                matches: total,
            });
        }
    }
    hits.sort_by(|a, b| {
        b.score
            .cmp(&a.score)
            .then_with(|| a.title.cmp(&b.title))
            .then_with(|| a.page_index.cmp(&b.page_index))
    });
    hits.truncate(cap);
    hits
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pages(items: &[&str]) -> Vec<String> {
        items.iter().map(|item| item.to_string()).collect()
    }

    fn sample_index() -> Vec<u8> {
        let index = upsert(
            &[],
            "doc-1",
            "The Art of Reading",
            &pages(&[
                "Reading is a quiet craft.",
                "Annotation keeps the page alive.",
            ]),
        )
        .unwrap();
        upsert(
            &index,
            "doc-2",
            "Persian Typography",
            &pages(&["کتاب من دربارهٔ خط فارسی است.", "صفحهٔ ۱۲ تمرین دارد."]),
        )
        .unwrap()
    }

    #[test]
    fn search_finds_pages_with_snippets_and_scores() {
        let index = sample_index();
        let hits = search(&index, "annotation", 10);
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].doc_id, "doc-1");
        assert_eq!(hits[0].page_index, 1);
        assert!(hits[0].snippet.contains("Annotation"));
        assert_eq!(hits[0].matches, 1);
        let title_hits = search(&index, "reading", 10);
        assert_eq!(title_hits.len(), 1);
        assert_eq!(title_hits[0].page_index, 0);
        assert_eq!(title_hits[0].doc_id, "doc-1");
        assert_eq!(title_hits[0].score, 1 + TITLE_BONUS);
        let body_only = search(&index, "quiet", 10);
        assert_eq!(body_only.len(), 1);
        assert_eq!(body_only[0].score, 1);
    }

    #[test]
    fn search_normalises_persian_letters_digits_and_zwnj() {
        let index = sample_index();
        let arabic_yeh = search(&index, "كتاب", 10);
        assert_eq!(arabic_yeh.len(), 1);
        assert_eq!(arabic_yeh[0].doc_id, "doc-2");
        let digits = search(&index, "12", 10);
        assert_eq!(digits.len(), 1);
        assert_eq!(digits[0].page_index, 1);
        let zwnj = search(&index, "درباره", 10);
        assert_eq!(zwnj.len(), 1);
    }

    #[test]
    fn multi_term_queries_require_every_term_on_the_same_page() {
        let index = sample_index();
        assert!(search(&index, "reading annotation", 10).is_empty());
        let hits = search(&index, "annotation page", 10);
        assert_eq!(hits.len(), 1);
        assert_eq!(hits[0].matches, 2);
    }

    #[test]
    fn upsert_replaces_and_remove_drops_documents() {
        let index = sample_index();
        assert_eq!(doc_count(&index), 2);
        let updated = upsert(
            &index,
            "doc-1",
            "The Art of Reading",
            &pages(&["A brand new sentence."]),
        )
        .unwrap();
        assert_eq!(doc_count(&updated), 2);
        assert!(search(&updated, "annotation", 10).is_empty());
        assert_eq!(search(&updated, "brand new", 10).len(), 1);
        let removed = remove(&updated, "doc-1").unwrap();
        assert_eq!(doc_count(&removed), 1);
        assert!(search(&removed, "brand", 10).is_empty());
    }

    #[test]
    fn corrupt_index_is_rejected_on_write_and_ignored_on_search() {
        let garbage = b"not an index at all".to_vec();
        assert_eq!(
            upsert(&garbage, "a", "b", &[]),
            Err(PulpError::IndexCorrupt)
        );
        assert_eq!(remove(&garbage, "a"), Err(PulpError::IndexCorrupt));
        assert_eq!(doc_count(&garbage), 0);
        assert!(search(&garbage, "anything", 10).is_empty());
        let truncated = &sample_index()[..12];
        assert!(search(truncated, "reading", 10).is_empty());
        assert_eq!(upsert(&[], "  ", "b", &[]), Err(PulpError::Malformed));
    }

    #[test]
    fn long_pages_are_truncated_and_snippets_are_bounded() {
        let long = format!("{}needle{}", "پ".repeat(2000), "خ".repeat(2000));
        let index = upsert(&[], "doc", "Long", &pages(&[long.as_str()])).unwrap();
        let hits = search(&index, "needle", 5);
        assert_eq!(hits.len(), 1);
        assert!(hits[0].snippet.contains("needle"));
        assert!(hits[0].snippet.starts_with('…'));
        assert!(hits[0].snippet.ends_with('…'));
        assert!(hits[0].snippet.chars().count() <= SNIPPET_BEFORE + SNIPPET_AFTER + 10);
        let mut many = Vec::new();
        for i in 0..6000 {
            many.push(format!("page {i}"));
        }
        let capped = upsert(&[], "big", "Big", &many).unwrap();
        let docs = decode(&capped).unwrap();
        assert_eq!(docs[0].pages.len(), MAX_PAGES_PER_DOC);
    }

    #[test]
    fn limit_and_empty_query_are_respected() {
        let index = sample_index();
        assert!(search(&index, "   ", 10).is_empty());
        assert!(search(&index, "reading", 0).is_empty());
        let hits = search(&index, "the", 1);
        assert!(hits.len() <= 1);
    }
}
