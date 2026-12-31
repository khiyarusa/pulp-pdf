//! Versioned binary codec for Pulp annotation payloads.
//!
//! Wire layout (all integers big-endian, matching the 0.6 Kotlin `DataOutputStream` writer):
//!
//! ```text
//! outer:   magic "PLPA" (u32) | version (u32: 1 = 0.6 legacy, 2 = Rust core) |
//!          payload length (u32) | payload bytes | crc32(payload) (u32)
//! payload: id, documentId (text), pageIndex (i32), typeOrdinal (i32),
//!          style { colorArgb i64, alpha f32, widthPt f32, brushOrdinal i32, textureOrdinal i32,
//!                  smoothing f32, pressureEnabled bool, taper bool, fontSizePt f32,
//!                  hasFillColor bool, [fillColorArgb i64], seed i64 },
//!          rotationDeg f32, zIndex i32, groupId (nullable text), locked bool,
//!          pageWidthPt f32, pageHeightPt f32, createdAt i64, updatedAt i64,
//!          pointCount i32, points { x f32, y f32, pressure f32, tilt f32, timestampMs i64 }*,
//!          rectCount i32, rects { left f32, top f32, right f32, bottom f32 }*,
//!          text (text), imageLength i32 (-1 = none), image bytes, imageMime (text)
//! text:    i32 byte length + UTF-8 bytes
//! ```
//!
//! The decoder reads v1 (0.6) and v2 payloads with the same parser and enforces hard caps on
//! every length and count before allocating, so corrupt files cannot exhaust memory.

use crate::error::PulpError;

const MAGIC: u32 = 0x504C_5041;
const VERSION_LEGACY: u32 = 1;
const VERSION_CURRENT: u32 = 2;

/// Hard cap on the encoded payload size (matches the 0.6 limit).
pub const MAX_PAYLOAD: usize = 48 * 1024 * 1024;
/// Hard cap on the number of stroke points in one annotation.
pub const MAX_POINTS: usize = 600_000;
/// Hard cap on the number of rectangles in one annotation.
pub const MAX_RECTS: usize = 20_000;
/// Hard cap on one UTF-8 string field.
pub const MAX_STRING: usize = 4 * 1024 * 1024;
/// Hard cap on an embedded image.
pub const MAX_IMAGE: usize = 24 * 1024 * 1024;

/// Style of an annotation, mirroring the 0.6 model.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AnnotationStyleRecord {
    /// Unsigned 32-bit ARGB colour stored in an i64 (as in 0.6).
    pub color_argb: i64,
    /// Stroke opacity, 0.02..=1.
    pub alpha: f32,
    /// Stroke width in PDF points.
    pub width_pt: f32,
    /// `BrushKind` ordinal (0 = BALLPOINT).
    pub brush_ordinal: i32,
    /// `BrushTexture` ordinal (0 = SMOOTH).
    pub texture_ordinal: i32,
    /// Smoothing factor, 0..=0.95.
    pub smoothing: f32,
    /// Whether stylus pressure modulates the stroke width.
    pub pressure_enabled: bool,
    /// Whether the stroke tapers at its ends.
    pub taper: bool,
    /// Text size in points for text objects.
    pub font_size_pt: f32,
    /// Optional fill colour for shapes.
    pub fill_color_argb: Option<i64>,
    /// Deterministic seed for textured brushes.
    pub seed: i64,
}

/// One stroke point in page points (origin top-left of the displayed page).
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StrokePointRecord {
    /// X in page points.
    pub x: f32,
    /// Y in page points.
    pub y: f32,
    /// Pressure 0..=1.
    pub pressure: f32,
    /// Tilt -1..=1.
    pub tilt: f32,
    /// Event timestamp in milliseconds.
    pub timestamp_ms: i64,
}

/// Axis-aligned rectangle in page points.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PageRectRecord {
    /// Left edge.
    pub left: f32,
    /// Top edge.
    pub top: f32,
    /// Right edge.
    pub right: f32,
    /// Bottom edge.
    pub bottom: f32,
}

/// A complete annotation, independent of zoom, density and screen rotation.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AnnotationRecord {
    /// Stable annotation id.
    pub id: String,
    /// Owning document id.
    pub document_id: String,
    /// Zero-based page index.
    pub page_index: i32,
    /// `AnnotationType` ordinal (0 = INK, 1 = HIGHLIGHT_TEXT, 2 = HIGHLIGHT_FREEFORM, ...).
    pub type_ordinal: i32,
    /// Stroke/object style.
    pub style: AnnotationStyleRecord,
    /// Stroke points or defining points.
    pub points: Vec<StrokePointRecord>,
    /// Optional highlight rectangles.
    pub rects: Vec<PageRectRecord>,
    /// Text content (notes, text boxes, highlighted text).
    pub text: String,
    /// Optional embedded image (signature/stamp/image).
    pub image_bytes: Option<Vec<u8>>,
    /// MIME type of `image_bytes`.
    pub image_mime: String,
    /// Rotation in degrees.
    pub rotation_deg: f32,
    /// Z-order inside the page.
    pub z_index: i32,
    /// Optional group id.
    pub group_id: Option<String>,
    /// Whether the annotation is locked.
    pub locked: bool,
    /// Page width in PDF points.
    pub page_width_pt: f32,
    /// Page height in PDF points.
    pub page_height_pt: f32,
    /// Creation timestamp (epoch ms).
    pub created_at: i64,
    /// Last update timestamp (epoch ms).
    pub updated_at: i64,
}

/// Encodes an annotation as a PLPA v2 payload.
///
/// `requires`: counts, strings and image respect the module caps.
/// `ensures`: on success the output starts with `PLPA`, has version 2 and a valid CRC32.
pub fn encode_v2(annotation: &AnnotationRecord) -> Result<Vec<u8>, PulpError> {
    encode_versioned(annotation, VERSION_CURRENT)
}

/// Decodes a PLPA v1 (legacy 0.6) or v2 payload.
///
/// `requires`: none.
/// `ensures`: never panics; every malformed, truncated, oversized or checksum-mismatched input
/// returns a [`PulpError`] and allocates only bounded memory.
pub fn decode(bytes: &[u8]) -> Result<AnnotationRecord, PulpError> {
    if bytes.len() < 16 {
        return Err(if bytes.len() >= 4 && read_u32_at(bytes, 0) != MAGIC {
            PulpError::NotAnnotation
        } else {
            PulpError::Truncated
        });
    }
    if read_u32_at(bytes, 0) != MAGIC {
        return Err(PulpError::NotAnnotation);
    }
    let version = read_u32_at(bytes, 4);
    if version != VERSION_LEGACY && version != VERSION_CURRENT {
        return Err(PulpError::UnsupportedVersion);
    }
    let declared = read_u32_at(bytes, 8) as usize;
    if declared > MAX_PAYLOAD {
        return Err(PulpError::TooLarge);
    }
    let total = declared.checked_add(16).ok_or(PulpError::TooLarge)?;
    if bytes.len() < total {
        return Err(PulpError::Truncated);
    }
    if bytes.len() > total {
        return Err(PulpError::Malformed);
    }
    let payload = &bytes[12..12 + declared];
    let expected_crc = read_u32_at(bytes, 12 + declared);
    if crc32(payload) != expected_crc {
        return Err(PulpError::ChecksumMismatch);
    }
    parse_payload(payload)
}

/// Computes the bounding box of stroke points and rectangles; zeros when both are empty.
pub fn bounds(points: &[StrokePointRecord], rects: &[PageRectRecord]) -> PageRectRecord {
    let mut min_x = f32::INFINITY;
    let mut min_y = f32::INFINITY;
    let mut max_x = f32::NEG_INFINITY;
    let mut max_y = f32::NEG_INFINITY;
    for p in points {
        min_x = min_x.min(p.x);
        min_y = min_y.min(p.y);
        max_x = max_x.max(p.x);
        max_y = max_y.max(p.y);
    }
    for r in rects {
        min_x = min_x.min(r.left);
        min_y = min_y.min(r.top);
        max_x = max_x.max(r.right);
        max_y = max_y.max(r.bottom);
    }
    if min_x.is_finite() && min_y.is_finite() && max_x.is_finite() && max_y.is_finite() {
        PageRectRecord {
            left: min_x,
            top: min_y,
            right: max_x,
            bottom: max_y,
        }
    } else {
        PageRectRecord {
            left: 0.0,
            top: 0.0,
            right: 0.0,
            bottom: 0.0,
        }
    }
}

fn encode_versioned(annotation: &AnnotationRecord, version: u32) -> Result<Vec<u8>, PulpError> {
    if annotation.points.len() > MAX_POINTS || annotation.rects.len() > MAX_RECTS {
        return Err(PulpError::TooLarge);
    }
    if annotation
        .image_bytes
        .as_ref()
        .is_some_and(|image| image.len() > MAX_IMAGE)
    {
        return Err(PulpError::TooLarge);
    }
    let mut payload =
        Vec::with_capacity(256 + annotation.points.len() * 24 + annotation.rects.len() * 16);
    write_text(&mut payload, &annotation.id)?;
    write_text(&mut payload, &annotation.document_id)?;
    payload.extend_from_slice(&annotation.page_index.to_be_bytes());
    payload.extend_from_slice(&annotation.type_ordinal.to_be_bytes());
    let s = &annotation.style;
    payload.extend_from_slice(&s.color_argb.to_be_bytes());
    payload.extend_from_slice(&s.alpha.to_be_bytes());
    payload.extend_from_slice(&s.width_pt.to_be_bytes());
    payload.extend_from_slice(&s.brush_ordinal.to_be_bytes());
    payload.extend_from_slice(&s.texture_ordinal.to_be_bytes());
    payload.extend_from_slice(&s.smoothing.to_be_bytes());
    payload.push(u8::from(s.pressure_enabled));
    payload.push(u8::from(s.taper));
    payload.extend_from_slice(&s.font_size_pt.to_be_bytes());
    match s.fill_color_argb {
        Some(color) => {
            payload.push(1);
            payload.extend_from_slice(&color.to_be_bytes());
        }
        None => payload.push(0),
    }
    payload.extend_from_slice(&s.seed.to_be_bytes());
    payload.extend_from_slice(&annotation.rotation_deg.to_be_bytes());
    payload.extend_from_slice(&annotation.z_index.to_be_bytes());
    write_nullable_text(&mut payload, annotation.group_id.as_deref())?;
    payload.push(u8::from(annotation.locked));
    payload.extend_from_slice(&annotation.page_width_pt.to_be_bytes());
    payload.extend_from_slice(&annotation.page_height_pt.to_be_bytes());
    payload.extend_from_slice(&annotation.created_at.to_be_bytes());
    payload.extend_from_slice(&annotation.updated_at.to_be_bytes());
    payload.extend_from_slice(&(annotation.points.len() as u32).to_be_bytes());
    for p in &annotation.points {
        payload.extend_from_slice(&p.x.to_be_bytes());
        payload.extend_from_slice(&p.y.to_be_bytes());
        payload.extend_from_slice(&p.pressure.to_be_bytes());
        payload.extend_from_slice(&p.tilt.to_be_bytes());
        payload.extend_from_slice(&p.timestamp_ms.to_be_bytes());
    }
    payload.extend_from_slice(&(annotation.rects.len() as u32).to_be_bytes());
    for r in &annotation.rects {
        payload.extend_from_slice(&r.left.to_be_bytes());
        payload.extend_from_slice(&r.top.to_be_bytes());
        payload.extend_from_slice(&r.right.to_be_bytes());
        payload.extend_from_slice(&r.bottom.to_be_bytes());
    }
    write_text(&mut payload, &annotation.text)?;
    match &annotation.image_bytes {
        Some(image) => {
            payload.extend_from_slice(&(image.len() as u32).to_be_bytes());
            payload.extend_from_slice(image);
        }
        None => payload.extend_from_slice(&(-1i32).to_be_bytes()),
    }
    write_text(&mut payload, &annotation.image_mime)?;
    if payload.len() > MAX_PAYLOAD {
        return Err(PulpError::TooLarge);
    }
    let mut out = Vec::with_capacity(payload.len() + 16);
    out.extend_from_slice(&MAGIC.to_be_bytes());
    out.extend_from_slice(&version.to_be_bytes());
    out.extend_from_slice(&(payload.len() as u32).to_be_bytes());
    out.extend_from_slice(&payload);
    out.extend_from_slice(&crc32(&payload).to_be_bytes());
    Ok(out)
}

fn parse_payload(payload: &[u8]) -> Result<AnnotationRecord, PulpError> {
    let mut r = Reader::new(payload);
    let id = r.text()?;
    if id.is_empty() {
        return Err(PulpError::Malformed);
    }
    let document_id = r.text()?;
    let page_index = r.i32()?;
    if page_index < 0 {
        return Err(PulpError::Malformed);
    }
    let type_ordinal = r.i32()?;
    let style = AnnotationStyleRecord {
        color_argb: r.i64()?,
        alpha: r.f32()?,
        width_pt: r.f32()?,
        brush_ordinal: r.i32()?,
        texture_ordinal: r.i32()?,
        smoothing: r.f32()?,
        pressure_enabled: r.bool()?,
        taper: r.bool()?,
        font_size_pt: r.f32()?,
        fill_color_argb: if r.bool()? { Some(r.i64()?) } else { None },
        seed: r.i64()?,
    };
    let rotation_deg = r.f32()?;
    let z_index = r.i32()?;
    let group_id = r.nullable_text()?;
    let locked = r.bool()?;
    let page_width_pt = r.f32()?;
    let page_height_pt = r.f32()?;
    if !page_width_pt.is_finite()
        || !page_height_pt.is_finite()
        || page_width_pt <= 0.0
        || page_height_pt <= 0.0
    {
        return Err(PulpError::Malformed);
    }
    let created_at = r.i64()?;
    let updated_at = r.i64()?;

    let point_count = r.count(MAX_POINTS, 24)?;
    let mut points = Vec::with_capacity(point_count);
    for _ in 0..point_count {
        points.push(StrokePointRecord {
            x: r.f32()?,
            y: r.f32()?,
            pressure: r.f32()?,
            tilt: r.f32()?,
            timestamp_ms: r.i64()?,
        });
    }

    let rect_count = r.count(MAX_RECTS, 16)?;
    let mut rects = Vec::with_capacity(rect_count);
    for _ in 0..rect_count {
        rects.push(PageRectRecord {
            left: r.f32()?,
            top: r.f32()?,
            right: r.f32()?,
            bottom: r.f32()?,
        });
    }

    let text = r.text()?;
    let image_length = r.i32()?;
    let image_bytes = if image_length == -1 {
        None
    } else {
        if image_length < 0 {
            return Err(PulpError::Malformed);
        }
        let len = image_length as usize;
        if len > MAX_IMAGE {
            return Err(PulpError::TooLarge);
        }
        Some(r.bytes(len)?.to_vec())
    };
    let image_mime = r.text()?;
    if r.remaining() != 0 {
        return Err(PulpError::Malformed);
    }
    Ok(AnnotationRecord {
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
    })
}

fn write_text(out: &mut Vec<u8>, value: &str) -> Result<(), PulpError> {
    if value.len() > MAX_STRING {
        return Err(PulpError::TooLarge);
    }
    out.extend_from_slice(&(value.len() as u32).to_be_bytes());
    out.extend_from_slice(value.as_bytes());
    Ok(())
}

fn write_nullable_text(out: &mut Vec<u8>, value: Option<&str>) -> Result<(), PulpError> {
    match value {
        Some(text) => write_text(out, text),
        None => {
            out.extend_from_slice(&(-1i32).to_be_bytes());
            Ok(())
        }
    }
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, pos: 0 }
    }

    fn remaining(&self) -> usize {
        self.data.len().saturating_sub(self.pos)
    }

    fn take(&mut self, len: usize) -> Result<&'a [u8], PulpError> {
        if len > self.remaining() {
            return Err(PulpError::Truncated);
        }
        let slice = &self.data[self.pos..self.pos + len];
        self.pos += len;
        Ok(slice)
    }

    fn bytes(&mut self, len: usize) -> Result<&'a [u8], PulpError> {
        self.take(len)
    }

    fn u32(&mut self) -> Result<u32, PulpError> {
        let b = self.take(4)?;
        Ok(u32::from_be_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn i32(&mut self) -> Result<i32, PulpError> {
        Ok(self.u32()? as i32)
    }

    fn i64(&mut self) -> Result<i64, PulpError> {
        let b = self.take(8)?;
        Ok(i64::from_be_bytes([
            b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
        ]))
    }

    fn f32(&mut self) -> Result<f32, PulpError> {
        Ok(f32::from_bits(self.u32()?))
    }

    fn bool(&mut self) -> Result<bool, PulpError> {
        match self.take(1)?[0] {
            0 => Ok(false),
            1 => Ok(true),
            _ => Err(PulpError::Malformed),
        }
    }

    fn text(&mut self) -> Result<String, PulpError> {
        let len = self.i32()?;
        if len < 0 {
            return Err(PulpError::Malformed);
        }
        let len = len as usize;
        if len > MAX_STRING {
            return Err(PulpError::TooLarge);
        }
        let bytes = self.take(len)?;
        String::from_utf8(bytes.to_vec()).map_err(|_| PulpError::Malformed)
    }

    fn nullable_text(&mut self) -> Result<Option<String>, PulpError> {
        let len = self.i32()?;
        if len == -1 {
            return Ok(None);
        }
        if len < 0 {
            return Err(PulpError::Malformed);
        }
        let len = len as usize;
        if len > MAX_STRING {
            return Err(PulpError::TooLarge);
        }
        let bytes = self.take(len)?;
        String::from_utf8(bytes.to_vec())
            .map(Some)
            .map_err(|_| PulpError::Malformed)
    }

    /// Reads a count and checks it is within `max` and that the remaining payload could
    /// actually hold `count * item_size` bytes (so a lying count cannot force a huge allocation).
    fn count(&mut self, max: usize, item_size: usize) -> Result<usize, PulpError> {
        let raw = self.i32()?;
        if raw < 0 {
            return Err(PulpError::Malformed);
        }
        let count = raw as usize;
        if count > max {
            return Err(PulpError::TooLarge);
        }
        let needed = count.checked_mul(item_size).ok_or(PulpError::TooLarge)?;
        if needed > self.remaining() {
            return Err(PulpError::Truncated);
        }
        Ok(count)
    }
}

fn read_u32_at(bytes: &[u8], offset: usize) -> u32 {
    u32::from_be_bytes([
        bytes[offset],
        bytes[offset + 1],
        bytes[offset + 2],
        bytes[offset + 3],
    ])
}

/// IEEE 802.3 CRC32 (same polynomial as `java.util.zip.CRC32`).
pub fn crc32(data: &[u8]) -> u32 {
    let mut crc = 0xFFFF_FFFFu32;
    for &byte in data {
        crc ^= u32::from(byte);
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_ink() -> AnnotationRecord {
        AnnotationRecord {
            id: "a1".to_string(),
            document_id: "doc-1".to_string(),
            page_index: 2,
            type_ordinal: 0,
            style: AnnotationStyleRecord {
                color_argb: 0xFF_E0_66_1B_u32 as i64,
                alpha: 0.9,
                width_pt: 3.5,
                brush_ordinal: 0,
                texture_ordinal: 0,
                smoothing: 0.35,
                pressure_enabled: true,
                taper: true,
                font_size_pt: 12.0,
                fill_color_argb: None,
                seed: 7,
            },
            points: vec![
                StrokePointRecord {
                    x: 10.0,
                    y: 20.0,
                    pressure: 0.5,
                    tilt: 0.0,
                    timestamp_ms: 1,
                },
                StrokePointRecord {
                    x: 11.5,
                    y: 21.25,
                    pressure: 0.75,
                    tilt: -0.25,
                    timestamp_ms: 2,
                },
            ],
            rects: vec![PageRectRecord {
                left: 1.0,
                top: 2.0,
                right: 3.0,
                bottom: 4.0,
            }],
            text: "سلام Pulp".to_string(),
            image_bytes: Some(vec![1, 2, 3, 4]),
            image_mime: "image/png".to_string(),
            rotation_deg: 0.0,
            z_index: 3,
            group_id: Some("g1".to_string()),
            locked: false,
            page_width_pt: 595.0,
            page_height_pt: 842.0,
            created_at: 100,
            updated_at: 200,
        }
    }

    #[test]
    fn encode_decode_should_roundtrip() {
        let original = sample_ink();
        let bytes = encode_v2(&original).expect("encode");
        let decoded = decode(&bytes).expect("decode");
        assert_eq!(decoded, original);
    }

    #[test]
    fn encoded_payload_should_have_magic_version_and_crc() {
        let bytes = encode_v2(&sample_ink()).expect("encode");
        assert_eq!(&bytes[0..4], b"PLPA");
        assert_eq!(
            u32::from_be_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
            2
        );
        let len = u32::from_be_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]) as usize;
        assert_eq!(bytes.len(), len + 16);
        let crc = u32::from_be_bytes([
            bytes[12 + len],
            bytes[13 + len],
            bytes[14 + len],
            bytes[15 + len],
        ]);
        assert_eq!(crc32(&bytes[12..12 + len]), crc);
    }

    #[test]
    fn legacy_v1_payload_should_decode() {
        let original = sample_ink();
        let legacy = encode_versioned(&original, VERSION_LEGACY).expect("encode v1");
        assert_eq!(
            u32::from_be_bytes([legacy[4], legacy[5], legacy[6], legacy[7]]),
            1
        );
        let decoded = decode(&legacy).expect("decode v1");
        assert_eq!(decoded, original);
    }

    #[test]
    fn decode_should_accept_independently_built_v1_bytes() {
        // Hand-built v1 payload for a minimal annotation: verifies the wire layout is the exact
        // one written by the 0.6 Kotlin `AnnotationPayloadCodec` (big-endian DataOutputStream).
        let mut p: Vec<u8> = Vec::new();
        let text = |p: &mut Vec<u8>, s: &str| {
            p.extend_from_slice(&(s.len() as i32).to_be_bytes());
            p.extend_from_slice(s.as_bytes());
        };
        text(&mut p, "legacy-1");
        text(&mut p, "doc");
        p.extend_from_slice(&0i32.to_be_bytes()); // pageIndex
        p.extend_from_slice(&0i32.to_be_bytes()); // INK
        p.extend_from_slice(&0x0000_0000_FF00_00FFu64.to_be_bytes()); // colorArgb as i64
        p.extend_from_slice(&1.0f32.to_be_bytes()); // alpha
        p.extend_from_slice(&2.5f32.to_be_bytes()); // widthPt
        p.extend_from_slice(&0i32.to_be_bytes()); // brush
        p.extend_from_slice(&0i32.to_be_bytes()); // texture
        p.extend_from_slice(&0.35f32.to_be_bytes()); // smoothing
        p.push(1); // pressureEnabled
        p.push(1); // taper
        p.extend_from_slice(&12.0f32.to_be_bytes()); // fontSizePt
        p.push(0); // no fill colour
        p.extend_from_slice(&0i64.to_be_bytes()); // seed
        p.extend_from_slice(&0.0f32.to_be_bytes()); // rotationDeg
        p.extend_from_slice(&0i32.to_be_bytes()); // zIndex
        p.extend_from_slice(&(-1i32).to_be_bytes()); // groupId null
        p.push(0); // locked
        p.extend_from_slice(&595.0f32.to_be_bytes());
        p.extend_from_slice(&842.0f32.to_be_bytes());
        p.extend_from_slice(&10i64.to_be_bytes());
        p.extend_from_slice(&20i64.to_be_bytes());
        p.extend_from_slice(&1i32.to_be_bytes()); // 1 point
        p.extend_from_slice(&5.0f32.to_be_bytes());
        p.extend_from_slice(&6.0f32.to_be_bytes());
        p.extend_from_slice(&0.5f32.to_be_bytes());
        p.extend_from_slice(&0.0f32.to_be_bytes());
        p.extend_from_slice(&99i64.to_be_bytes());
        p.extend_from_slice(&0i32.to_be_bytes()); // 0 rects
        text(&mut p, ""); // text
        p.extend_from_slice(&(-1i32).to_be_bytes()); // no image
        text(&mut p, "image/png");
        let mut outer: Vec<u8> = Vec::new();
        outer.extend_from_slice(&MAGIC.to_be_bytes());
        outer.extend_from_slice(&1u32.to_be_bytes());
        outer.extend_from_slice(&(p.len() as u32).to_be_bytes());
        outer.extend_from_slice(&p);
        outer.extend_from_slice(&crc32(&p).to_be_bytes());

        let a = decode(&outer).expect("decode hand-built v1");
        assert_eq!(a.id, "legacy-1");
        assert_eq!(a.document_id, "doc");
        assert_eq!(a.type_ordinal, 0);
        assert_eq!(a.points.len(), 1);
        assert_eq!(a.points[0].x, 5.0);
        assert_eq!(a.group_id, None);
        assert_eq!(a.image_bytes, None);
        assert_eq!(a.page_width_pt, 595.0);
    }

    #[test]
    fn decode_should_reject_bad_magic_version_crc_and_truncation() {
        let good = encode_v2(&sample_ink()).expect("encode");
        assert!(matches!(
            decode(b"not a payload at all"),
            Err(PulpError::NotAnnotation)
        ));
        assert!(matches!(decode(&[]), Err(PulpError::Truncated)));
        let mut bad_version = good.clone();
        bad_version[4..8].copy_from_slice(&9u32.to_be_bytes());
        assert!(matches!(
            decode(&bad_version),
            Err(PulpError::UnsupportedVersion)
        ));
        let mut bad_crc = good.clone();
        let last = bad_crc.len() - 1;
        bad_crc[last] ^= 0xFF;
        assert!(matches!(decode(&bad_crc), Err(PulpError::ChecksumMismatch)));
        for cut in 0..good.len() {
            assert!(
                decode(&good[..cut]).is_err(),
                "truncated at {cut} must fail"
            );
        }
        let mut trailing = good.clone();
        trailing.push(0);
        assert!(matches!(decode(&trailing), Err(PulpError::Malformed)));
    }

    #[test]
    fn decode_should_reject_lying_counts_without_allocating() {
        // Build a valid payload, then corrupt the point count to a huge value and fix the CRC.
        let mut bytes = encode_v2(&sample_ink()).expect("encode");
        let len = u32::from_be_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]) as usize;
        let payload_start = 12;
        // Point count sits right before the first point: find it by recomputing offset.
        // Layout up to pointCount: 2 strings + 2 i32 + style + rotation + zIndex + groupId + locked
        // + 4 floats/i64 + timestamps. Instead of hardcoding, scan for the pointCount value 2
        // preceded by created_at/updated_at; simpler: encode a record with no text to keep layout
        // deterministic and assert decode rejects a count larger than the remaining bytes.
        let mut small = sample_ink();
        small.points.clear();
        small.rects.clear();
        small.text.clear();
        small.image_bytes = None;
        small.group_id = None;
        let mut bytes_small = encode_v2(&small).expect("encode");
        let len_small = u32::from_be_bytes([
            bytes_small[8],
            bytes_small[9],
            bytes_small[10],
            bytes_small[11],
        ]) as usize;
        // The point count is the 4 bytes before the rect count (also 0) before the text length (0):
        // payload ends with: pointCount(0) rectCount(0) textLen(0) imageLen(-1) mimeLen(9) "image/png".
        let tail = 4 + 4 + 4 + 4 + 4 + 9;
        let point_count_offset = payload_start + len_small - tail;
        bytes_small[point_count_offset..point_count_offset + 4]
            .copy_from_slice(&600_000i32.to_be_bytes());
        let payload = bytes_small[payload_start..payload_start + len_small].to_vec();
        bytes_small[payload_start + len_small..].copy_from_slice(&crc32(&payload).to_be_bytes());
        assert!(matches!(
            decode(&bytes_small),
            Err(PulpError::Truncated) | Err(PulpError::TooLarge)
        ));
        let _ = (len, &mut bytes);
    }

    #[test]
    fn decode_should_reject_invalid_page_size_and_negative_counts() {
        let mut a = sample_ink();
        a.page_width_pt = 0.0;
        let bytes = encode_v2(&a).expect("encode");
        assert!(matches!(decode(&bytes), Err(PulpError::Malformed)));
        let mut b = sample_ink();
        b.page_index = -1;
        let bytes = encode_v2(&b).expect("encode");
        assert!(matches!(decode(&bytes), Err(PulpError::Malformed)));
    }

    #[test]
    fn encode_should_enforce_caps() {
        let mut a = sample_ink();
        a.rects = vec![
            PageRectRecord {
                left: 0.0,
                top: 0.0,
                right: 1.0,
                bottom: 1.0
            };
            MAX_RECTS + 1
        ];
        assert!(matches!(encode_v2(&a), Err(PulpError::TooLarge)));
    }

    #[test]
    fn bounds_should_cover_points_and_rects() {
        let a = sample_ink();
        let b = bounds(&a.points, &a.rects);
        assert_eq!(
            b,
            PageRectRecord {
                left: 1.0,
                top: 2.0,
                right: 11.5,
                bottom: 21.25
            }
        );
        assert_eq!(
            bounds(&[], &[]),
            PageRectRecord {
                left: 0.0,
                top: 0.0,
                right: 0.0,
                bottom: 0.0
            }
        );
    }

    #[test]
    fn crc32_should_match_known_vector() {
        assert_eq!(crc32(b"123456789"), 0xCBF4_3926);
        assert_eq!(crc32(b""), 0);
    }
}
