//! Property tests for the annotation codec and search normalisation.

use proptest::prelude::*;
use pulp_core::annotation::{
    decode, encode_v2, AnnotationRecord, AnnotationStyleRecord, PageRectRecord, StrokePointRecord,
};
use pulp_core::search::{normalize_search, search_contains};

fn finite_f32() -> impl Strategy<Value = f32> {
    (-1.0e6f32..1.0e6f32).prop_filter("finite", |v| v.is_finite())
}

fn positive_f32() -> impl Strategy<Value = f32> {
    (0.01f32..1.0e5f32).prop_filter("finite", |v| v.is_finite())
}

fn point() -> impl Strategy<Value = StrokePointRecord> {
    (
        finite_f32(),
        finite_f32(),
        0.0f32..1.0f32,
        -1.0f32..1.0f32,
        any::<i64>(),
    )
        .prop_map(|(x, y, pressure, tilt, timestamp_ms)| StrokePointRecord {
            x,
            y,
            pressure,
            tilt,
            timestamp_ms,
        })
}

fn rect() -> impl Strategy<Value = PageRectRecord> {
    (finite_f32(), finite_f32(), finite_f32(), finite_f32()).prop_map(
        |(left, top, right, bottom)| PageRectRecord {
            left,
            top,
            right,
            bottom,
        },
    )
}

fn style() -> impl Strategy<Value = AnnotationStyleRecord> {
    (
        any::<i64>(),
        0.0f32..1.0f32,
        positive_f32(),
        0i32..10,
        0i32..4,
        0.0f32..0.95f32,
        any::<bool>(),
        any::<bool>(),
        positive_f32(),
        proptest::option::of(any::<i64>()),
        any::<i64>(),
    )
        .prop_map(
            |(
                color_argb,
                alpha,
                width_pt,
                brush_ordinal,
                texture_ordinal,
                smoothing,
                pressure_enabled,
                taper,
                font_size_pt,
                fill_color_argb,
                seed,
            )| AnnotationStyleRecord {
                color_argb,
                alpha,
                width_pt,
                brush_ordinal,
                texture_ordinal,
                smoothing,
                pressure_enabled,
                taper,
                font_size_pt,
                fill_color_argb,
                seed,
            },
        )
}

fn record() -> impl Strategy<Value = AnnotationRecord> {
    let ident = (
        "[a-zA-Z0-9_-]{1,24}",
        "[a-zA-Z0-9_-]{0,24}",
        0i32..5000,
        0i32..20,
    );
    let meta = (
        finite_f32(),
        -100i32..100,
        proptest::option::of("[a-zA-Z0-9_-]{1,16}"),
        any::<bool>(),
        positive_f32(),
        positive_f32(),
        any::<i64>(),
        any::<i64>(),
    );
    let content = (
        proptest::collection::vec(point(), 0..12),
        proptest::collection::vec(rect(), 0..4),
        ".*",
        proptest::option::of(proptest::collection::vec(any::<u8>(), 0..64)),
        "[a-z/+.-]{0,24}",
    );
    (ident, style(), meta, content).prop_map(
        |(
            (id, document_id, page_index, type_ordinal),
            style,
            (
                rotation_deg,
                z_index,
                group_id,
                locked,
                page_width_pt,
                page_height_pt,
                created_at,
                updated_at,
            ),
            (points, rects, text, image_bytes, image_mime),
        )| {
            AnnotationRecord {
                id,
                document_id,
                page_index,
                type_ordinal,
                style,
                points,
                rects,
                text,
                image_bytes,
                image_mime,
                rotation_deg,
                z_index,
                group_id,
                locked,
                page_width_pt,
                page_height_pt,
                created_at,
                updated_at,
            }
        },
    )
}

proptest! {
    #![proptest_config(ProptestConfig::with_cases(256))]

    #[test]
    fn encode_decode_should_be_lossless(original in record()) {
        let bytes = encode_v2(&original).expect("valid record encodes");
        let decoded = decode(&bytes).expect("encoded payload decodes");
        prop_assert_eq!(decoded, original);
    }

    #[test]
    fn decode_should_never_panic_on_arbitrary_bytes(bytes in proptest::collection::vec(any::<u8>(), 0..2048)) {
        let _ = decode(&bytes);
    }

    #[test]
    fn decode_should_reject_every_truncated_prefix(original in record()) {
        let bytes = encode_v2(&original).expect("valid record encodes");
        for cut in 0..bytes.len() {
            prop_assert!(decode(&bytes[..cut]).is_err(), "prefix of length {} must be rejected", cut);
        }
    }

    #[test]
    fn decode_should_reject_single_bit_flips(original in record(), byte_index in any::<prop::sample::Index>(), bit in 0u8..8) {
        let mut bytes = encode_v2(&original).expect("valid record encodes");
        let idx = byte_index.index(bytes.len());
        bytes[idx] ^= 1u8 << bit;
        prop_assert!(decode(&bytes).is_err(), "flipped byte {} must be rejected", idx);
    }

    #[test]
    fn normalize_search_should_be_idempotent(text in ".*") {
        let once = normalize_search(&text);
        prop_assert_eq!(normalize_search(&once), once);
    }

    #[test]
    fn search_contains_should_be_case_insensitive(haystack in "[a-zA-Z ]{0,40}", needle in "[a-zA-Z ]{0,10}") {
        prop_assert_eq!(search_contains(&haystack, &needle), search_contains(&haystack.to_lowercase(), &needle.to_lowercase()));
    }
}
