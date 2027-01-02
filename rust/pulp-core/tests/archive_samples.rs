use std::path::PathBuf;

use pulp_core::archive;
use pulp_core::PulpError;

fn samples_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../app/src/debug/assets/samples")
}

#[test]
fn bundled_zip_archive_lists_and_opens_inner_documents() {
    let bytes = std::fs::read(samples_dir().join("Archive Pack.zip")).expect("zip sample");
    let listing = archive::list(&bytes, "zip").expect("list zip");
    assert_eq!(listing.format, "zip");
    let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
    assert_eq!(
        names,
        vec!["notes.md", "folder/inner.txt", "docs/Inside Doc.pdf"]
    );
    let pdf_entry = listing
        .entries
        .iter()
        .find(|e| e.name == "docs/Inside Doc.pdf")
        .expect("inner pdf");
    let pdf = archive::extract(&bytes, "zip", pdf_entry.index).expect("extract inner pdf");
    assert!(pdf.starts_with(b"%PDF-"));
}

#[test]
fn bundled_targz_lists_and_extracts_text() {
    let bytes = std::fs::read(samples_dir().join("Archive Notes.tar.gz")).expect("tgz sample");
    let listing = archive::list(&bytes, "tgz").expect("list tgz");
    assert_eq!(listing.format, "targz");
    let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
    assert_eq!(names, vec!["readme.txt", "notes/inside.md"]);
    let markdown = listing
        .entries
        .iter()
        .find(|e| e.name == "notes/inside.md")
        .expect("markdown entry");
    let data = archive::extract(&bytes, "tgz", markdown.index).expect("extract md");
    assert!(String::from_utf8_lossy(&data).contains("tar.gz"));
}

#[test]
fn bundled_comics_list_image_pages() {
    let cbz = std::fs::read(samples_dir().join("Comic Mini.cbz")).expect("cbz sample");
    let listing = archive::list(&cbz, "cbz").expect("list cbz");
    let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
    assert_eq!(names, vec!["1.png", "2.png", "10.png"]);
    let page = archive::extract(&cbz, "cbz", listing.entries[0].index).expect("extract page");
    assert!(page.starts_with(b"\x89PNG\r\n\x1a\n"));

    let cbr = std::fs::read(samples_dir().join("Comic Rar.cbr")).expect("cbr sample");
    let listing = archive::list(&cbr, "cbr").expect("list cbr");
    assert_eq!(listing.format, "rar");
    let names: Vec<&str> = listing.entries.iter().map(|e| e.name.as_str()).collect();
    assert_eq!(names, vec!["1.png", "2.png"]);
    let page = archive::extract(&cbr, "cbr", listing.entries[1].index).expect("extract rar page");
    assert!(page.starts_with(b"\x89PNG\r\n\x1a\n"));
}

#[test]
fn wrong_format_is_rejected_without_panicking() {
    let cbz = std::fs::read(samples_dir().join("Comic Mini.cbz")).expect("cbz sample");
    assert_eq!(archive::list(&cbz, "rar"), Err(PulpError::ArchiveCorrupt));
    assert_eq!(
        archive::extract(&cbz, "cbz", 99),
        Err(PulpError::ArchiveCorrupt)
    );
}
