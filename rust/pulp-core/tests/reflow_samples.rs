use std::path::PathBuf;

use pulp_core::reflow::extract;
use pulp_core::ReflowBlockKind;

fn samples_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../app/src/debug/assets/samples")
}

#[test]
fn bundled_reflow_samples_extract_cleanly() {
    let cases: [(&str, &str, usize); 6] = [
        ("Reflow Book.epub", "epub", 2),
        ("Reflow Fiction.fb2", "fb2", 2),
        ("Reflow Guide.html", "html", 1),
        ("Reflow Notes.md", "markdown", 1),
        ("Reflow Letter.rtf", "rtf", 1),
        ("Reflow Plain.txt", "text", 1),
    ];
    for (name, format, chapters) in cases {
        let bytes = std::fs::read(samples_dir().join(name)).expect(name);
        let doc = extract(&bytes, format, name).expect(name);
        assert_eq!(doc.chapters.len(), chapters, "{name} chapter count");
        assert!(
            doc.chapters.iter().any(|c| !c.blocks.is_empty()),
            "{name} has blocks"
        );
        assert!(doc.title.len() > 1, "{name} title: {:?}", doc.title);
    }
}

#[test]
fn bundled_epub_keeps_image_and_persian_chapter() {
    let bytes = std::fs::read(samples_dir().join("Reflow Book.epub")).expect("epub");
    let doc = extract(&bytes, "epub", "Reflow Book.epub").expect("epub extract");
    assert_eq!(doc.title, "Reflow Book");
    assert_eq!(doc.author, "Pulp Samples");
    assert_eq!(doc.images.len(), 1);
    assert_eq!(doc.images[0].name, "figure.png");
    assert!(
        doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Image
                && b.image_name.as_deref() == Some("figure.png"))
    );
    assert!(doc.chapters[1]
        .blocks
        .iter()
        .any(|b| b.text.contains("فارسی")));
}

#[test]
fn bundled_markdown_and_html_keep_structure() {
    let md = std::fs::read(samples_dir().join("Reflow Notes.md")).expect("md");
    let md_doc = extract(&md, "markdown", "Reflow Notes.md").expect("md extract");
    let blocks = &md_doc.chapters[0].blocks;
    assert!(blocks.iter().any(|b| b.kind == ReflowBlockKind::Heading));
    assert!(blocks.iter().any(|b| b.kind == ReflowBlockKind::ListItem));
    assert!(blocks.iter().any(|b| b.kind == ReflowBlockKind::Quote));
    assert!(blocks.iter().any(|b| b.kind == ReflowBlockKind::Code));
    assert_eq!(md_doc.title, "Reflow Markdown Notes");

    let html = std::fs::read(samples_dir().join("Reflow Guide.html")).expect("html");
    let html_doc = extract(&html, "html", "Reflow Guide.html").expect("html extract");
    assert_eq!(html_doc.title, "Reflow Guide");
    assert!(
        html_doc.chapters[0]
            .blocks
            .iter()
            .any(|b| b.kind == ReflowBlockKind::Image
                && b.image_name.as_deref() == Some("figure.png"))
    );
}
