//! Cross-checks the committed legacy PLPA v1 fixture (written independently by
//! `tools/evidence/seed_legacy.py`, mirroring the 0.6 Kotlin encoder) against the Rust decoder.

use pulp_core::annotation::decode;

#[test]
fn legacy_plpa_v1_fixture_should_decode_with_exact_values() {
    let bytes = include_bytes!("../../../testing/samples/legacy-annotation.plp");
    assert_eq!(&bytes[0..4], b"PLPA");
    assert_eq!(
        u32::from_be_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
        1
    );
    let a = decode(bytes).expect("legacy v1 fixture must decode");
    assert_eq!(a.id, "legacy-ink-1");
    assert_eq!(a.document_id, "legacy-book-1");
    assert_eq!(a.page_index, 1);
    assert_eq!(a.type_ordinal, 0);
    assert_eq!(a.style.color_argb, 0xFFE0661B);
    assert_eq!(a.style.alpha, 1.0);
    assert_eq!(a.style.width_pt, 4.5);
    assert_eq!(a.style.brush_ordinal, 0);
    assert_eq!(a.style.texture_ordinal, 0);
    assert!(a.style.pressure_enabled);
    assert!(a.style.taper);
    assert_eq!(a.style.font_size_pt, 12.0);
    assert_eq!(a.style.fill_color_argb, None);
    assert_eq!(a.style.seed, 0);
    assert_eq!(a.rotation_deg, 0.0);
    assert_eq!(a.z_index, 0);
    assert_eq!(a.group_id, None);
    assert!(!a.locked);
    assert_eq!(a.page_width_pt, 595.0);
    assert_eq!(a.page_height_pt, 842.0);
    assert_eq!(a.created_at, 1_767_225_600_000);
    assert_eq!(a.updated_at, 1_767_225_600_000);
    assert_eq!(a.points.len(), 28);
    assert!((a.points[0].x - 90.0).abs() < 0.001);
    assert!((a.points[27].x - 500.0).abs() < 0.001);
    assert!(a.rects.is_empty());
    assert_eq!(a.text, "");
    assert_eq!(a.image_bytes, None);
    assert_eq!(a.image_mime, "image/png");
}

#[test]
fn legacy_fixture_should_reencode_as_v2_and_roundtrip() {
    let bytes = include_bytes!("../../../testing/samples/legacy-annotation.plp");
    let a = decode(bytes).expect("decode v1");
    let v2 = pulp_core::annotation::encode_v2(&a).expect("encode v2");
    assert_eq!(u32::from_be_bytes([v2[4], v2[5], v2[6], v2[7]]), 2);
    let again = decode(&v2).expect("decode v2");
    assert_eq!(again, a);
}
