//! Property tests for annotation geometry (hit-testing, translation, erase/split, simplify).

use proptest::prelude::*;
use proptest::strategy::ValueTree;
use proptest::test_runner::TestRunner;
use pulp_core::annotation::{
    bounds, AnnotationRecord, AnnotationStyleRecord, PageRectRecord, StrokePointRecord,
};
use pulp_core::geometry::{
    erase, hit_test, point_to_segment, simplify, translate, TYPE_INK, TYPE_RECTANGLE,
};

fn finite_f32() -> impl Strategy<Value = f32> {
    (-1.0e5f32..1.0e5f32).prop_filter("finite", |v| v.is_finite())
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

fn ink() -> impl Strategy<Value = AnnotationRecord> {
    (proptest::collection::vec(point(), 0..40), 1.0f32..40.0f32).prop_map(|(points, width_pt)| {
        AnnotationRecord {
            id: "a1".into(),
            document_id: "d1".into(),
            page_index: 0,
            type_ordinal: TYPE_INK,
            style: AnnotationStyleRecord {
                color_argb: 0xFFE0_661B,
                alpha: 1.0,
                width_pt,
                brush_ordinal: 0,
                texture_ordinal: 0,
                smoothing: 0.35,
                pressure_enabled: true,
                taper: true,
                font_size_pt: 12.0,
                fill_color_argb: None,
                seed: 0,
            },
            points,
            rects: Vec::new(),
            text: String::new(),
            image_bytes: None,
            image_mime: "image/png".into(),
            rotation_deg: 0.0,
            z_index: 0,
            group_id: None,
            locked: false,
            page_width_pt: 595.0,
            page_height_pt: 842.0,
            created_at: 1,
            updated_at: 1,
        }
    })
}

proptest! {
    #[test]
    fn translate_should_shift_bounds_by_the_same_delta(annotation in ink(), dx in -500.0f32..500.0f32, dy in -500.0f32..500.0f32) {
        prop_assume!(annotation.points.len() >= 2);
        prop_assume!(dx.is_finite() && dy.is_finite());
        let before = bounds(&annotation.points, &annotation.rects);
        let moved = translate(&annotation, dx, dy);
        let after = bounds(&moved.points, &moved.rects);
        prop_assert!((after.left - before.left - dx).abs() < 1e-2, "left delta");
        prop_assert!((after.top - before.top - dy).abs() < 1e-2, "top delta");
        prop_assert!((after.right - before.right - dx).abs() < 1e-2, "right delta");
        prop_assert!((after.bottom - before.bottom - dy).abs() < 1e-2, "bottom delta");
        prop_assert_eq!(moved.id, annotation.id);
        prop_assert_eq!(moved.points.len(), annotation.points.len());
    }

    #[test]
    fn hit_test_should_hit_every_point_of_a_stroke(annotation in ink()) {
        let tolerance = 0.0;
        for p in &annotation.points {
            prop_assert!(hit_test(&annotation, p.x, p.y, tolerance), "point {:?} must hit", p);
        }
    }

    #[test]
    fn hit_test_should_reject_points_far_outside(annotation in ink(), far in 3.0e5f32..5.0e5f32) {
        prop_assert!(!hit_test(&annotation, far, far, 1.0));
    }

    #[test]
    fn erase_outside_the_eraser_should_keep_the_annotation(annotation in ink(), far in 3.0e5f32..5.0e5f32) {
        prop_assume!(!annotation.points.is_empty());
        let pieces = erase(&annotation, far, far, 5.0);
        prop_assert_eq!(pieces.len(), 1);
        prop_assert_eq!(&pieces[0], &annotation);
    }

    #[test]
    fn erase_should_never_panic_and_pieces_should_be_smaller(annotation in ink(), x in -1000.0f32..1000.0f32, y in -1000.0f32..1000.0f32, radius in 0.0f32..80.0f32) {
        let pieces = erase(&annotation, x, y, radius);
        prop_assert!(pieces.len() <= annotation.points.len());
        let untouched = pieces.len() == 1 && pieces[0].id == annotation.id;
        if untouched {
            prop_assert_eq!(&pieces[0], &annotation);
        } else {
            for (index, piece) in pieces.iter().enumerate() {
                prop_assert_eq!(&piece.id, &format!("{}~{}", annotation.id, index));
                prop_assert!(piece.points.len() >= 2);
                prop_assert!(piece.points.len() <= annotation.points.len());
                prop_assert_eq!(piece.style.color_argb, annotation.style.color_argb);
            }
        }
    }

    #[test]
    fn simplify_should_preserve_endpoints_and_stay_within_epsilon(annotation in ink(), epsilon in 0.05f32..5.0f32) {
        prop_assume!(annotation.points.len() >= 2);
        let simplified = simplify(&annotation.points, epsilon);
        prop_assert!(simplified.len() >= 2);
        prop_assert_eq!(simplified.len() <= annotation.points.len(), true);
        prop_assert_eq!(simplified.first().unwrap(), annotation.points.first().unwrap());
        prop_assert_eq!(simplified.last().unwrap(), annotation.points.last().unwrap());
        for p in &annotation.points {
            let mut best = f32::MAX;
            for pair in simplified.windows(2) {
                best = best.min(point_to_segment(p.x, p.y, pair[0].x, pair[0].y, pair[1].x, pair[1].y));
            }
            prop_assert!(best <= epsilon + 1e-2, "point {:?} is {} away (epsilon {})", p, best, epsilon);
        }
    }
}

#[test]
fn geometry_should_tolerate_non_finite_inputs() {
    let mut annotation = ink()
        .prop_map(|a| a)
        .new_tree(&mut TestRunner::default())
        .unwrap()
        .current();
    annotation.points.clear();
    annotation.type_ordinal = TYPE_RECTANGLE;
    annotation.rects.push(PageRectRecord {
        left: -10.0,
        top: -10.0,
        right: 10.0,
        bottom: 10.0,
    });
    assert!(!hit_test(&annotation, f32::NAN, 0.0, 5.0));
    assert!(!hit_test(&annotation, 0.0, f32::INFINITY, 5.0));
    assert!(hit_test(&annotation, 0.0, 0.0, f32::NAN));
    assert!(hit_test(&annotation, 0.0, 0.0, -10.0));
    let erased = erase(&annotation, f32::NAN, 0.0, 5.0);
    assert_eq!(erased.len(), 1);
    let kept = erase(&annotation, 0.0, 0.0, f32::INFINITY);
    assert!(kept.is_empty());
}
