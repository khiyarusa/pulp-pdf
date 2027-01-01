use std::path::PathBuf;

use pulp_core::office::{extract_office, extract_sheet, extract_slides};
use pulp_core::ReflowBlockKind;

fn samples_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../app/src/debug/assets/samples")
}

fn sample(name: &str) -> Vec<u8> {
    std::fs::read(samples_dir().join(name)).expect(name)
}

#[test]
fn bundled_docx_and_odt_extract_with_tables_and_images() {
    let docx =
        extract_office(&sample("Office Report.docx"), "docx", "Office Report.docx").expect("docx");
    assert_eq!(docx.title, "Office Report");
    assert_eq!(docx.author, "Pulp Samples");
    assert_eq!(docx.chapters.len(), 2);
    let blocks = &docx.chapters[0].blocks;
    assert_eq!(blocks[0].kind, ReflowBlockKind::Heading);
    let table = blocks
        .iter()
        .find(|b| b.kind == ReflowBlockKind::Table)
        .expect("docx table");
    assert_eq!(table.text.split('\n').count(), 4);
    assert_eq!(
        table.text.split('\n').next().unwrap(),
        "Metric\tValue\tNote"
    );
    assert!(blocks.iter().any(|b| b.kind == ReflowBlockKind::ListItem));
    assert!(blocks
        .iter()
        .any(|b| b.kind == ReflowBlockKind::Image && b.image_name.as_deref() == Some("chart.png")));
    assert_eq!(docx.images.len(), 1);

    let odt = extract_office(&sample("Office Notes.odt"), "odt", "Office Notes.odt").expect("odt");
    assert_eq!(odt.title, "Office Notes");
    let odt_blocks = &odt.chapters[0].blocks;
    let odt_table = odt_blocks
        .iter()
        .find(|b| b.kind == ReflowBlockKind::Table)
        .expect("odt table");
    assert!(odt_table.text.contains("Stage 05\tOffice documents"));
    assert!(odt_blocks
        .iter()
        .any(|b| b.kind == ReflowBlockKind::Paragraph && b.text.contains("فارسی")));
    assert!(odt_blocks
        .iter()
        .any(|b| b.kind == ReflowBlockKind::Image && b.image_name.as_deref() == Some("pic.png")));
}

#[test]
fn bundled_workbooks_and_delimited_files_extract_rows() {
    let xlsx =
        extract_sheet(&sample("Office Budget.xlsx"), "xlsx", "Office Budget.xlsx").expect("xlsx");
    assert_eq!(xlsx.title, "Office Budget");
    assert_eq!(xlsx.sheets.len(), 2);
    assert_eq!(xlsx.sheets[0].name, "Budget");
    let rows = &xlsx.sheets[0].rows;
    assert_eq!(rows[0], vec!["Item", "Cost (USD)", "Design review"]);
    assert_eq!(rows[1], vec!["Typography audit", "120.5", "Done"]);
    assert_eq!(rows.len(), 45);
    assert_eq!(xlsx.sheets[1].rows[1][0], "Second sheet of the workbook");

    let ods = extract_sheet(&sample("Office Stats.ods"), "ods", "Office Stats.ods").expect("ods");
    assert_eq!(ods.title, "Office Stats");
    assert_eq!(ods.sheets[0].name, "Stats");
    assert_eq!(ods.sheets[0].rows.len(), 13);
    assert_eq!(ods.sheets[0].rows[12], vec!["Esfand", "285", "Steady"]);

    let csv = extract_sheet(&sample("Office Data.csv"), "csv", "Office Data.csv").expect("csv");
    assert_eq!(csv.sheets[0].rows.len(), 6);
    assert_eq!(
        csv.sheets[0].rows[3],
        vec![
            "Reflow Notes",
            "Markdown",
            "1",
            "Lists, code and \"quotes\""
        ]
    );
    let tsv = extract_sheet(&sample("Office Tsv.tsv"), "tsv", "Office Tsv.tsv").expect("tsv");
    assert_eq!(tsv.sheets[0].rows[1], vec!["04", "Reflow formats", "Done"]);
}

#[test]
fn extract_reflow_dispatches_word_processing_formats() {
    let docx = pulp_core::extract_reflow(
        sample("Office Report.docx"),
        "docx".to_string(),
        "Office Report.docx".to_string(),
    )
    .expect("docx via extract_reflow");
    assert_eq!(docx.title, "Office Report");
    assert_eq!(docx.chapters.len(), 2);
    let odt = pulp_core::extract_reflow(
        sample("Office Notes.odt"),
        "odt".to_string(),
        "Office Notes.odt".to_string(),
    )
    .expect("odt via extract_reflow");
    assert_eq!(odt.title, "Office Notes");
}

#[test]
fn bundled_decks_extract_slides() {
    let pptx =
        extract_slides(&sample("Office Deck.pptx"), "pptx", "Office Deck.pptx").expect("pptx");
    assert_eq!(pptx.title, "Office Deck");
    assert_eq!(pptx.slides.len(), 3);
    assert_eq!(pptx.slides[0].title, "Pulp in three slides");
    assert_eq!(pptx.slides[0].blocks.len(), 3);
    assert_eq!(
        pptx.slides[1].blocks[2].text,
        "DOCX, ODT, XLSX, ODS, CSV, PPTX, ODP"
    );
    assert_eq!(pptx.slides[2].title, "Thank you");

    let odp =
        extract_slides(&sample("Office Slides.odp"), "odp", "Office Slides.odp").expect("odp");
    assert_eq!(odp.title, "Office Slides");
    assert_eq!(odp.slides.len(), 2);
    assert_eq!(odp.slides[0].title, "Slide Deck");
    assert_eq!(odp.slides[1].title, "Offline by design");
    assert_eq!(odp.slides[1].blocks.len(), 2);
}
