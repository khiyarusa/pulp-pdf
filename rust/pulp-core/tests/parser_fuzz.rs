//! Short property/fuzz tests: every parser must return a typed result or error for arbitrary
//! bytes and text, never panic, and never allocate without bound.

use proptest::prelude::*;
use pulp_core::archive;
use pulp_core::code;
use pulp_core::index;
use pulp_core::office;
use pulp_core::reflow;
use pulp_core::sniff;
use pulp_core::subtitle;

const REFLOW_FORMATS: [&str; 8] = [
    "epub", "fb2", "mobi", "html", "rtf", "markdown", "text", "rst",
];
const ARCHIVE_FORMATS: [&str; 6] = ["zip", "7z", "rar", "tar", "tgz", "gzip"];
const SUBTITLE_FORMATS: [&str; 3] = ["srt", "vtt", "ass"];

fn bytes_strategy() -> impl Strategy<Value = Vec<u8>> {
    prop::collection::vec(any::<u8>(), 0..2048)
}

fn format_strategy(formats: &'static [&'static str]) -> impl Strategy<Value = &'static str> {
    prop::sample::select(formats)
}

proptest! {
    #![proptest_config(ProptestConfig::with_cases(48))]

    #[test]
    fn sniff_handles_arbitrary_input((bytes, name, mime) in (
        bytes_strategy(),
        "[a-zA-Z0-9_.-]{0,40}",
        prop::option::of("[a-zA-Z0-9/+.-]{0,40}"),
    )) {
        let info = sniff::sniff(&bytes, &name, mime.as_deref());
        prop_assert!(!info.id.is_empty());
    }

    #[test]
    fn reflow_parsers_never_panic((bytes, format, name) in (
        bytes_strategy(),
        format_strategy(&REFLOW_FORMATS),
        "[a-zA-Z0-9 _.\\-]{0,40}",
    )) {
        let result = reflow::extract(&bytes, format, &name);
        if let Ok(document) = result {
            prop_assert!(document.chapters.len() <= 10_000);
        }
    }

    #[test]
    fn office_parsers_never_panic((bytes, format, name) in (
        bytes_strategy(),
        format_strategy(&["docx", "odt", "xlsx", "ods", "csv", "tsv", "pptx", "odp"]),
        "[a-zA-Z0-9 _.\\-]{0,40}",
    )) {
        match format {
            "docx" | "odt" => {
                let _ = office::extract_office(&bytes, format, &name);
            }
            "xlsx" | "ods" | "csv" | "tsv" => {
                let _ = office::extract_sheet(&bytes, format, &name);
            }
            _ => {
                let _ = office::extract_slides(&bytes, format, &name);
            }
        }
    }

    #[test]
    fn archive_parsers_never_panic((bytes, format) in (
        bytes_strategy(),
        format_strategy(&ARCHIVE_FORMATS),
    )) {
        let _ = archive::list(&bytes, format);
        let _ = archive::extract(&bytes, format, 0);
    }

    #[test]
    fn subtitle_parsers_never_panic((bytes, format) in (
        bytes_strategy(),
        format_strategy(&SUBTITLE_FORMATS),
    )) {
        if let Ok(track) = subtitle::parse(&bytes, format) {
            prop_assert!(track.cues.len() <= 50_000);
        }
    }

    #[test]
    fn code_highlight_and_json_outline_never_panic(text in ".{0,400}") {
        let language = code::language_for("sample.txt", None);
        let lines = code::highlight(&text, &language);
        prop_assert!(lines.len() <= 20_000);
        let _ = code::json_outline(&text);
    }

    #[test]
    fn index_upsert_search_never_panic((doc_id, title, pages, query) in (
        "[a-zA-Z0-9_-]{1,20}",
        ".{0,40}",
        prop::collection::vec(".{0,80}", 0..8),
        ".{0,30}",
    )) {
        let blob = index::upsert(&[], &doc_id, &title, &pages).unwrap();
        let hits = index::search(&blob, &query, 20);
        prop_assert!(hits.len() <= 20);
        let removed = index::remove(&blob, &doc_id).unwrap();
        prop_assert_eq!(index::doc_count(&removed), 0);
    }

    #[test]
    fn corrupt_index_blobs_never_panic(blob in bytes_strategy()) {
        let _ = index::search(&blob, "reading", 10);
        let _ = index::doc_count(&blob);
        let _ = index::upsert(&blob, "doc", "Title", &["page".to_string()]);
        let _ = index::remove(&blob, "doc");
    }
}
