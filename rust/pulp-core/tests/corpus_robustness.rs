//! Corpus robustness: every shipped sample, every generated corpus file, and truncated or
//! mutated variants must parse to a typed result or error, never panic and never hang.

use std::fs;
use std::path::PathBuf;

use pulp_core::{archive, code, index, office, reflow, sniff, subtitle};

fn repo_root() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../..")
}

fn corpus_files() -> Vec<(String, Vec<u8>)> {
    let mut files = Vec::new();
    let dirs = [
        repo_root().join("testing/corpus/generated"),
        repo_root().join("app/src/debug/assets/samples"),
        repo_root().join("testing/samples"),
    ];
    for dir in dirs {
        let Ok(entries) = fs::read_dir(&dir) else {
            continue;
        };
        let mut paths: Vec<PathBuf> = entries
            .flatten()
            .map(|entry| entry.path())
            .filter(|path| path.is_file())
            .collect();
        paths.sort();
        for path in paths {
            let Ok(bytes) = fs::read(&path) else { continue };
            let name = path
                .file_name()
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or_default();
            files.push((name, bytes));
        }
    }
    files
}

fn exercise(name: &str, bytes: &[u8]) {
    let info = sniff::sniff(bytes, name, None);
    let id = info.id.as_str();
    match id {
        "epub" | "fb2" | "mobi" | "html" | "rtf" | "markdown" | "text" | "txt" => {
            let _ = reflow::extract(bytes, id, name);
        }
        "docx" | "odt" => {
            let _ = office::extract_office(bytes, id, name);
        }
        "xlsx" | "ods" | "csv" | "tsv" => {
            let _ = office::extract_sheet(bytes, id, name);
        }
        "pptx" | "odp" => {
            let _ = office::extract_slides(bytes, id, name);
        }
        "srt" | "vtt" | "ass" => {
            let _ = subtitle::parse(bytes, id);
        }
        "zip" | "cbz" | "rar" | "cbr" | "7z" | "cb7" | "tar" | "cbt" | "tgz" | "targz" | "gzip" => {
            let _ = archive::list(bytes, id);
            let _ = archive::extract(bytes, id, 0);
        }
        "json" | "xml" | "yaml" | "toml" | "config" | "log" | "code" => {
            let text = String::from_utf8_lossy(bytes);
            let language = code::language_for(name, None);
            let _ = code::highlight(&text, &language);
            let _ = code::json_outline(&text);
        }
        _ => {}
    }
    let pages = vec!["Pulp robustness sample page".to_string()];
    let blob = index::upsert(&[], "doc-1", name, &pages).unwrap_or_default();
    let _ = index::search(&blob, "pulp", 10);
}

#[test]
fn corpus_files_parse_without_panics() {
    let files = corpus_files();
    assert!(!files.is_empty(), "corpus files were not found");
    for (name, bytes) in &files {
        exercise(name, bytes);
    }
}

#[test]
fn truncated_inputs_never_panic() {
    for (name, bytes) in corpus_files() {
        if bytes.len() > 4 * 1024 * 1024 {
            continue;
        }
        for divisor in [16usize, 8, 4, 2] {
            let cut = bytes.len() / divisor;
            exercise(&name, &bytes[..cut]);
        }
        if bytes.len() > 2 {
            exercise(&name, &bytes[..bytes.len() - 1]);
        }
    }
}

#[test]
fn mutated_inputs_never_panic() {
    let mut state: u64 = 0x9E37_79B9_7F4A_7C15;
    let mut next = || {
        state = state
            .wrapping_mul(6_364_136_223_846_793_005)
            .wrapping_add(1_442_695_040_888_963_407);
        (state >> 33) as usize
    };
    for (name, bytes) in corpus_files() {
        if bytes.len() > 2 * 1024 * 1024 {
            continue;
        }
        for _ in 0..6 {
            let mut copy = bytes.clone();
            if copy.is_empty() {
                copy.extend_from_slice(&[0xFF, 0x00, 0x7F, 0x80]);
            } else {
                let flips = 1 + next() % 4;
                for _ in 0..flips {
                    let position = next() % copy.len();
                    let value = (next() & 0xFF) as u8;
                    copy[position] = value;
                }
            }
            exercise(&name, &copy);
        }
    }
}
