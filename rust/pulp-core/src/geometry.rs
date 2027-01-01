//! Annotation geometry: hit-testing, translation, stroke erasing/splitting and simplification.
//!
//! All coordinates are PDF page points with the origin at the top-left of the displayed page, so
//! results are independent of zoom, density and screen rotation. Every entry point is total over
//! arbitrary input: degenerate points, empty point lists and huge tolerances never panic.

use crate::annotation::{AnnotationRecord, PageRectRecord, StrokePointRecord};

/// `AnnotationType` ordinal for freehand ink.
pub const TYPE_INK: i32 = 0;
/// `AnnotationType` ordinal for a text highlight (rectangles).
pub const TYPE_HIGHLIGHT_TEXT: i32 = 1;
/// `AnnotationType` ordinal for a freeform highlighter stroke.
pub const TYPE_HIGHLIGHT_FREEFORM: i32 = 2;
/// `AnnotationType` ordinal for a spray stroke.
pub const TYPE_SPRAY: i32 = 3;
/// `AnnotationType` ordinal for a straight line.
pub const TYPE_LINE: i32 = 4;
/// `AnnotationType` ordinal for an arrow.
pub const TYPE_ARROW: i32 = 5;
/// `AnnotationType` ordinal for a rectangle.
pub const TYPE_RECTANGLE: i32 = 6;
/// `AnnotationType` ordinal for a rounded rectangle.
pub const TYPE_ROUNDED_RECTANGLE: i32 = 7;
/// `AnnotationType` ordinal for a circle.
pub const TYPE_CIRCLE: i32 = 8;
/// `AnnotationType` ordinal for an ellipse.
pub const TYPE_ELLIPSE: i32 = 9;
/// `AnnotationType` ordinal for a triangle.
pub const TYPE_TRIANGLE: i32 = 10;
/// `AnnotationType` ordinal for a polygon.
pub const TYPE_POLYGON: i32 = 11;
/// `AnnotationType` ordinal for a sticky note.
pub const TYPE_STICKY_NOTE: i32 = 12;
/// `AnnotationType` ordinal for a text box.
pub const TYPE_TEXT_BOX: i32 = 13;
/// `AnnotationType` ordinal for an embedded image.
pub const TYPE_IMAGE: i32 = 14;
/// `AnnotationType` ordinal for a signature.
pub const TYPE_SIGNATURE: i32 = 15;
/// `AnnotationType` ordinal for a stamp.
pub const TYPE_STAMP: i32 = 16;

fn distance(ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
    let dx = ax - bx;
    let dy = ay - by;
    (dx * dx + dy * dy).sqrt()
}

/// Shortest distance from a point to a line segment.
pub fn point_to_segment(px: f32, py: f32, ax: f32, ay: f32, bx: f32, by: f32) -> f32 {
    let vx = bx - ax;
    let vy = by - ay;
    let len2 = vx * vx + vy * vy;
    if len2 <= f32::EPSILON {
        return distance(px, py, ax, ay);
    }
    let t = (((px - ax) * vx + (py - ay) * vy) / len2).clamp(0.0, 1.0);
    distance(px, py, ax + vx * t, ay + vy * t)
}

fn is_freeform(type_ordinal: i32) -> bool {
    matches!(
        type_ordinal,
        TYPE_INK | TYPE_HIGHLIGHT_FREEFORM | TYPE_SPRAY | TYPE_SIGNATURE
    )
}

fn rect_of(annotation: &AnnotationRecord) -> PageRectRecord {
    if let Some(first) = annotation.rects.first() {
        return first.clone();
    }
    crate::annotation::bounds(&annotation.points, &annotation.rects)
}

/// Returns true when the point (x, y) in page points hits the annotation.
///
/// Freeform strokes hit within half their stroke width plus `tolerance_pt`; shapes and boxes hit
/// inside their bounding rectangle expanded by `tolerance_pt`; ellipses and circles hit inside
/// the ellipse inscribed in that rectangle.
///
/// `requires`: `tolerance_pt` is finite and non-negative (clamped to 0..=500).
/// `ensures`: never panics; an annotation without points or rects never hits.
pub fn hit_test(annotation: &AnnotationRecord, x: f32, y: f32, tolerance_pt: f32) -> bool {
    if !x.is_finite() || !y.is_finite() {
        return false;
    }
    let tolerance = if tolerance_pt.is_finite() {
        tolerance_pt.clamp(0.0, 500.0)
    } else {
        0.0
    };
    let half_width = (annotation.style.width_pt.max(1.0) * 0.5).min(64.0);
    let slop = half_width + tolerance;

    if is_freeform(annotation.type_ordinal) {
        let points = &annotation.points;
        if points.is_empty() {
            return false;
        }
        if points.len() == 1 {
            return distance(x, y, points[0].x, points[0].y) <= slop;
        }
        for pair in points.windows(2) {
            if point_to_segment(x, y, pair[0].x, pair[0].y, pair[1].x, pair[1].y) <= slop {
                return true;
            }
        }
        return false;
    }

    if annotation.type_ordinal == TYPE_LINE || annotation.type_ordinal == TYPE_ARROW {
        let points = &annotation.points;
        if points.is_empty() {
            return false;
        }
        let first = &points[0];
        let last = points.last().unwrap_or(first);
        return point_to_segment(x, y, first.x, first.y, last.x, last.y) <= slop;
    }

    let rect = rect_of(annotation);
    if rect.right <= rect.left && rect.bottom <= rect.top {
        return false;
    }
    let left = rect.left - tolerance;
    let top = rect.top - tolerance;
    let right = rect.right + tolerance;
    let bottom = rect.bottom + tolerance;
    if x < left || x > right || y < top || y > bottom {
        return false;
    }
    if matches!(annotation.type_ordinal, TYPE_ELLIPSE | TYPE_CIRCLE) {
        let cx = (rect.left + rect.right) * 0.5;
        let cy = (rect.top + rect.bottom) * 0.5;
        let rx = ((rect.right - rect.left) * 0.5 + tolerance).max(0.5);
        let ry = ((rect.bottom - rect.top) * 0.5 + tolerance).max(0.5);
        let nx = (x - cx) / rx;
        let ny = (y - cy) / ry;
        return nx * nx + ny * ny <= 1.0;
    }
    true
}

/// Returns a translated copy of the annotation (points and rectangles shifted by dx, dy).
///
/// `ensures`: the result has the same id, style and metadata; every point/rect coordinate is
/// shifted by exactly `(dx, dy)` (when finite); bounds shift by `(dx, dy)`.
pub fn translate(annotation: &AnnotationRecord, dx: f32, dy: f32) -> AnnotationRecord {
    let mut out = annotation.clone();
    let dx = if dx.is_finite() { dx } else { 0.0 };
    let dy = if dy.is_finite() { dy } else { 0.0 };
    for point in &mut out.points {
        point.x += dx;
        point.y += dy;
    }
    for rect in &mut out.rects {
        rect.left += dx;
        rect.right += dx;
        rect.top += dy;
        rect.bottom += dy;
    }
    out.updated_at = now_ms();
    out
}

/// Erases the part of an annotation under (x, y) within `radius_pt`.
///
/// Freeform strokes are split into the remaining pieces (consecutive runs of points that stay
/// outside the eraser); each piece keeps the original style and gets an id of the form
/// `<original-id>~<n>`. Shapes and boxes are erased as a whole (empty result) when hit.
/// Returns the original annotation unchanged when the eraser does not touch it.
///
/// `ensures`: the returned pieces never contain a point inside the erase radius (except for the
/// boundary points adjacent to the gap, which are kept so strokes do not collapse); never panics.
pub fn erase(
    annotation: &AnnotationRecord,
    x: f32,
    y: f32,
    radius_pt: f32,
) -> Vec<AnnotationRecord> {
    if !x.is_finite() || !y.is_finite() {
        return vec![annotation.clone()];
    }
    let radius = if radius_pt.is_finite() {
        radius_pt.clamp(0.0, 500.0)
    } else {
        0.0
    };
    if !is_freeform(annotation.type_ordinal) {
        return if hit_test(annotation, x, y, radius) {
            Vec::new()
        } else {
            vec![annotation.clone()]
        };
    }
    let points = &annotation.points;
    if points.is_empty() {
        return Vec::new();
    }
    let mut keep = vec![true; points.len()];
    if points.len() == 1 {
        keep[0] = distance(x, y, points[0].x, points[0].y) > radius;
    } else {
        for (index, pair) in points.windows(2).enumerate() {
            let cut = point_to_segment(x, y, pair[0].x, pair[0].y, pair[1].x, pair[1].y) <= radius;
            if cut {
                keep[index] = false;
                keep[index + 1] = false;
            }
        }
    }
    if keep.iter().all(|kept| *kept) {
        return vec![annotation.clone()];
    }
    let mut pieces: Vec<Vec<StrokePointRecord>> = Vec::new();
    let mut current: Vec<StrokePointRecord> = Vec::new();
    for (index, point) in points.iter().enumerate() {
        if keep[index] {
            current.push(point.clone());
        } else if !current.is_empty() {
            if current.len() >= 2 {
                pieces.push(std::mem::take(&mut current));
            } else {
                current.clear();
            }
        }
    }
    if current.len() >= 2 {
        pieces.push(current);
    }
    let stamp = now_ms();
    pieces
        .into_iter()
        .enumerate()
        .map(|(index, piece)| {
            let mut out = annotation.clone();
            out.id = format!("{}~{}", annotation.id, index);
            out.points = piece;
            out.updated_at = stamp;
            out
        })
        .collect()
}

/// Ramer–Douglas–Peucker simplification of a stroke in page points.
///
/// `requires`: `epsilon_pt` is finite (clamped to 0..=1000).
/// `ensures`: the first and last points are preserved in order; every removed point is within
/// `epsilon_pt` of the resulting polyline; a stroke with fewer than 3 points is returned as is.
pub fn simplify(points: &[StrokePointRecord], epsilon_pt: f32) -> Vec<StrokePointRecord> {
    if points.len() < 3 {
        return points.to_vec();
    }
    let epsilon = if epsilon_pt.is_finite() {
        epsilon_pt.clamp(0.0, 1000.0)
    } else {
        0.0
    };
    if epsilon <= 0.0 {
        return points.to_vec();
    }
    let mut keep = vec![false; points.len()];
    keep[0] = true;
    keep[points.len() - 1] = true;
    let mut stack: Vec<(usize, usize)> = vec![(0, points.len() - 1)];
    while let Some((start, end)) = stack.pop() {
        if end <= start + 1 {
            continue;
        }
        let a = &points[start];
        let b = &points[end];
        let mut worst_index = None;
        let mut worst = 0.0f32;
        for (offset, point) in points[start + 1..end].iter().enumerate() {
            let d = point_to_segment(point.x, point.y, a.x, a.y, b.x, b.y);
            if d > worst {
                worst = d;
                worst_index = Some(start + 1 + offset);
            }
        }
        if worst > epsilon {
            if let Some(index) = worst_index {
                keep[index] = true;
                stack.push((start, index));
                stack.push((index, end));
            }
        }
    }
    points
        .iter()
        .enumerate()
        .filter(|(index, _)| keep[*index])
        .map(|(_, point)| point.clone())
        .collect()
}

fn now_ms() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::annotation::AnnotationStyleRecord;

    fn style(width_pt: f32) -> AnnotationStyleRecord {
        AnnotationStyleRecord {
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
        }
    }

    fn point(x: f32, y: f32) -> StrokePointRecord {
        StrokePointRecord {
            x,
            y,
            pressure: 0.7,
            tilt: 0.0,
            timestamp_ms: 0,
        }
    }

    fn stroke(
        type_ordinal: i32,
        points: Vec<StrokePointRecord>,
        width_pt: f32,
    ) -> AnnotationRecord {
        AnnotationRecord {
            id: "a1".into(),
            document_id: "d1".into(),
            page_index: 0,
            type_ordinal,
            style: style(width_pt),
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
    }

    fn rect_shape(type_ordinal: i32, rect: PageRectRecord) -> AnnotationRecord {
        let mut annotation = stroke(type_ordinal, Vec::new(), 2.0);
        annotation.rects.push(rect);
        annotation
    }

    #[test]
    fn point_to_segment_handles_degenerate_segments() {
        assert!((point_to_segment(3.0, 4.0, 0.0, 0.0, 0.0, 0.0) - 5.0).abs() < 1e-4);
        assert!((point_to_segment(5.0, 1.0, 0.0, 0.0, 10.0, 0.0) - 1.0).abs() < 1e-4);
        assert!((point_to_segment(-2.0, 0.0, 0.0, 0.0, 10.0, 0.0) - 2.0).abs() < 1e-4);
    }

    #[test]
    fn ink_hits_near_the_stroke_only() {
        let ink = stroke(TYPE_INK, vec![point(10.0, 10.0), point(110.0, 10.0)], 4.0);
        assert!(hit_test(&ink, 60.0, 12.0, 0.0));
        assert!(hit_test(&ink, 60.0, 10.0, 0.0));
        assert!(!hit_test(&ink, 60.0, 30.0, 0.0));
        assert!(hit_test(&ink, 60.0, 21.0, 10.0));
        assert!(!hit_test(&ink, 60.0, 25.0, 10.0));
        assert!(!hit_test(&ink, f32::NAN, 10.0, 5.0));
    }

    #[test]
    fn single_point_stroke_hits_within_width() {
        let dot = stroke(TYPE_INK, vec![point(50.0, 50.0)], 6.0);
        assert!(hit_test(&dot, 53.0, 50.0, 0.0));
        assert!(!hit_test(&dot, 70.0, 50.0, 0.0));
    }

    #[test]
    fn shapes_hit_inside_rect_and_ellipse_uses_inscribed_region() {
        let rect = PageRectRecord {
            left: 100.0,
            top: 100.0,
            right: 200.0,
            bottom: 160.0,
        };
        let box_shape = rect_shape(TYPE_RECTANGLE, rect.clone());
        assert!(hit_test(&box_shape, 150.0, 130.0, 0.0));
        assert!(!hit_test(&box_shape, 210.0, 130.0, 0.0));
        assert!(hit_test(&box_shape, 210.0, 130.0, 12.0));
        let ellipse = rect_shape(TYPE_ELLIPSE, rect);
        assert!(hit_test(&ellipse, 150.0, 130.0, 0.0));
        assert!(!hit_test(&ellipse, 104.0, 104.0, 0.0));
    }

    #[test]
    fn line_and_arrow_use_the_endpoint_segment() {
        let arrow = stroke(TYPE_ARROW, vec![point(0.0, 0.0), point(100.0, 100.0)], 2.0);
        assert!(hit_test(&arrow, 50.0, 51.0, 0.0));
        assert!(!hit_test(&arrow, 10.0, 80.0, 2.0));
    }

    #[test]
    fn translate_shifts_points_rects_and_bounds() {
        let mut annotation = stroke(TYPE_INK, vec![point(10.0, 20.0), point(30.0, 40.0)], 3.0);
        annotation.rects.push(PageRectRecord {
            left: 5.0,
            top: 5.0,
            right: 15.0,
            bottom: 15.0,
        });
        let moved = translate(&annotation, 5.0, -3.0);
        assert_eq!(moved.points[0].x, 15.0);
        assert_eq!(moved.points[1].y, 37.0);
        assert_eq!(moved.rects[0].left, 10.0);
        assert_eq!(moved.rects[0].bottom, 12.0);
        let before = crate::annotation::bounds(&annotation.points, &annotation.rects);
        let after = crate::annotation::bounds(&moved.points, &moved.rects);
        assert!((after.left - before.left - 5.0).abs() < 1e-4);
        assert!((after.top - before.top + 3.0).abs() < 1e-4);
        let nan = translate(&annotation, f32::NAN, 2.0);
        assert_eq!(nan.points[0].x, 10.0);
        assert_eq!(nan.points[0].y, 22.0);
    }

    #[test]
    fn erase_splits_strokes_and_leaves_untouched_strokes_alone() {
        let points: Vec<_> = (0..11).map(|i| point(i as f32 * 10.0, 0.0)).collect();
        let ink = stroke(TYPE_INK, points, 4.0);
        let untouched = erase(&ink, 50.0, 200.0, 20.0);
        assert_eq!(untouched.len(), 1);
        assert_eq!(untouched[0].id, "a1");
        assert_eq!(untouched[0].points.len(), 11);

        let erased = erase(&ink, 50.0, 0.0, 8.0);
        assert_eq!(erased.len(), 2);
        assert_eq!(erased[0].id, "a1~0");
        assert_eq!(erased[1].id, "a1~1");
        for piece in &erased {
            for p in &piece.points {
                assert!((p.x - 50.0).abs() > 8.0 || (p.y).abs() > 8.0);
            }
        }
        let head = erase(&ink, 0.0, 0.0, 8.0);
        assert_eq!(head.len(), 1);
        assert!(head[0].points.iter().all(|p| p.x >= 20.0));
    }

    #[test]
    fn erase_removes_shapes_only_when_hit() {
        let rect = rect_shape(
            TYPE_RECTANGLE,
            PageRectRecord {
                left: 0.0,
                top: 0.0,
                right: 50.0,
                bottom: 50.0,
            },
        );
        assert!(erase(&rect, 25.0, 25.0, 4.0).is_empty());
        assert_eq!(erase(&rect, 200.0, 200.0, 4.0).len(), 1);
    }

    #[test]
    fn simplify_keeps_endpoints_and_bounds_error() {
        let points: Vec<_> = (0..60)
            .map(|i| {
                let t = i as f32;
                point(t, 20.0 * (t / 6.0).sin())
            })
            .collect();
        let simplified = simplify(&points, 0.75);
        assert!(simplified.len() < points.len());
        assert_eq!(simplified.first().unwrap().x, points.first().unwrap().x);
        assert_eq!(simplified.last().unwrap().x, points.last().unwrap().x);
        for p in &points {
            let mut best = f32::MAX;
            for pair in simplified.windows(2) {
                best = best.min(point_to_segment(
                    p.x, p.y, pair[0].x, pair[0].y, pair[1].x, pair[1].y,
                ));
            }
            assert!(best <= 0.75 + 1e-3, "point {p:?} is {best} away");
        }
        assert_eq!(simplify(&points[..2], 1.0).len(), 2);
        assert_eq!(simplify(&points, 0.0).len(), points.len());
    }
}
