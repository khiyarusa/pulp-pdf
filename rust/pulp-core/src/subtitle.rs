//! SRT and WebVTT subtitle parsing.
//!
//! Parsing is total over arbitrary bytes: unknown blocks (WebVTT `NOTE`, `STYLE`, `REGION`) are
//! skipped, malformed timestamps drop the cue, markup tags are stripped from the cue text and
//! every size is bounded by the module caps.

use crate::error::PulpError;

/// Hard cap on the subtitle payload size, in bytes.
const MAX_SUBTITLE_BYTES: usize = 16 << 20;
/// Hard cap on the number of cues in one track.
const MAX_CUES: usize = 50_000;
/// Hard cap on one cue's text length, in bytes.
const MAX_CUE_TEXT_BYTES: usize = 4 << 10;

/// One subtitle cue.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Cue {
    /// Start time in milliseconds.
    pub start_ms: u64,
    /// End time in milliseconds.
    pub end_ms: u64,
    /// Cue text with markup stripped; multiple lines are joined by `\n`.
    pub text: String,
}

/// A parsed subtitle track.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Track {
    /// Canonical format id: `srt` or `vtt`.
    pub format: String,
    /// Cues in file order.
    pub cues: Vec<Cue>,
}

/// Parses an SRT or WebVTT subtitle payload.
///
/// `format` is the id reported by [`crate::sniff`] (`srt` or `vtt`). Other subtitle formats return
/// [`PulpError::SubtitleUnsupported`]; payloads above the size cap return
/// [`PulpError::SubtitleTooLarge`]; payloads without any valid cue return
/// [`PulpError::SubtitleCorrupt`].
pub fn parse(bytes: &[u8], format: &str) -> Result<Track, PulpError> {
    if bytes.len() > MAX_SUBTITLE_BYTES {
        return Err(PulpError::SubtitleTooLarge);
    }
    let format_id = format.trim().to_ascii_lowercase();
    if format_id != "srt" && format_id != "vtt" {
        return Err(PulpError::SubtitleUnsupported);
    }
    let text = decode_text(bytes);
    let normalized = text.replace("\r\n", "\n").replace('\r', "\n");
    let cues = parse_blocks(&normalized, format_id == "vtt");
    if cues.is_empty() {
        return Err(PulpError::SubtitleCorrupt);
    }
    Ok(Track {
        format: format_id,
        cues,
    })
}

fn decode_text(bytes: &[u8]) -> String {
    if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
        return String::from_utf8_lossy(&bytes[3..]).into_owned();
    }
    if bytes.starts_with(&[0xFF, 0xFE]) && bytes.len() >= 2 {
        let (pairs, _) = bytes[2..].as_chunks::<2>();
        let units: Vec<u16> = pairs.iter().map(|pair| u16::from_le_bytes(*pair)).collect();
        return String::from_utf16_lossy(&units);
    }
    if bytes.starts_with(&[0xFE, 0xFF]) && bytes.len() >= 2 {
        let (pairs, _) = bytes[2..].as_chunks::<2>();
        let units: Vec<u16> = pairs.iter().map(|pair| u16::from_be_bytes(*pair)).collect();
        return String::from_utf16_lossy(&units);
    }
    String::from_utf8_lossy(bytes).into_owned()
}

fn parse_blocks(text: &str, vtt: bool) -> Vec<Cue> {
    let mut cues = Vec::new();
    let mut block: Vec<&str> = Vec::new();
    for line in text.split('\n') {
        if line.trim().is_empty() {
            flush_block(&block, vtt, &mut cues);
            block.clear();
        } else {
            block.push(line);
        }
        if cues.len() >= MAX_CUES {
            break;
        }
    }
    flush_block(&block, vtt, &mut cues);
    cues
}

fn flush_block(block: &[&str], vtt: bool, cues: &mut Vec<Cue>) {
    if block.is_empty() || cues.len() >= MAX_CUES {
        return;
    }
    let Some(timing_index) = block.iter().position(|line| line.contains("-->")) else {
        return;
    };
    let timing = block[timing_index];
    let Some((start_raw, rest)) = timing.split_once("-->") else {
        return;
    };
    let Some(start_ms) = parse_timestamp(start_raw) else {
        return;
    };
    let end_token = rest.split_whitespace().next().unwrap_or("");
    let Some(end_ms) = parse_timestamp(end_token) else {
        return;
    };
    let text = clean_text(&block[timing_index + 1..], vtt);
    if text.is_empty() {
        return;
    }
    cues.push(Cue {
        start_ms,
        end_ms: end_ms.max(start_ms),
        text,
    });
}

fn parse_timestamp(raw: &str) -> Option<u64> {
    let cleaned = raw.trim().replace(',', ".");
    let parts: Vec<&str> = cleaned.split(':').collect();
    let (hours, minutes, seconds) = match parts.as_slice() {
        [hours, minutes, seconds] => (
            hours.parse::<u64>().ok()?,
            minutes.parse::<u64>().ok()?,
            *seconds,
        ),
        [minutes, seconds] => (0, minutes.parse::<u64>().ok()?, *seconds),
        _ => return None,
    };
    let (whole, millis) = match seconds.split_once('.') {
        Some((whole, fraction)) => {
            let whole = whole.parse::<u64>().ok()?;
            let mut digits: String = fraction.chars().take(3).collect();
            while digits.len() < 3 {
                digits.push('0');
            }
            (whole, digits.parse::<u64>().ok()?)
        }
        None => (seconds.parse::<u64>().ok()?, 0),
    };
    let total_seconds = hours
        .checked_mul(3600)?
        .checked_add(minutes.checked_mul(60)?)?
        .checked_add(whole)?;
    total_seconds.checked_mul(1000)?.checked_add(millis)
}

fn clean_text(lines: &[&str], vtt: bool) -> String {
    let mut out = String::new();
    for line in lines {
        let stripped = strip_markup(line);
        let trimmed = stripped.trim();
        if trimmed.is_empty() {
            continue;
        }
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(trimmed);
        if out.len() >= MAX_CUE_TEXT_BYTES {
            break;
        }
    }
    let text = if vtt { unescape_entities(&out) } else { out };
    truncate_bytes(text, MAX_CUE_TEXT_BYTES)
}

fn truncate_bytes(mut text: String, limit: usize) -> String {
    if text.len() <= limit {
        return text;
    }
    let mut end = limit;
    while end > 0 && !text.is_char_boundary(end) {
        end -= 1;
    }
    text.truncate(end);
    text
}

/// Removes `<...>` and `{\...}` markup while keeping the visible text.
fn strip_markup(line: &str) -> String {
    let mut out = String::with_capacity(line.len());
    let mut chars = line.chars().peekable();
    while let Some(ch) = chars.next() {
        match ch {
            '<' => {
                for inner in chars.by_ref() {
                    if inner == '>' {
                        break;
                    }
                }
            }
            '{' => {
                let mut closing = false;
                for inner in chars.by_ref() {
                    if inner == '}' {
                        closing = true;
                        break;
                    }
                }
                if !closing {
                    out.push('{');
                }
            }
            other => out.push(other),
        }
    }
    out
}

fn unescape_entities(text: &str) -> String {
    text.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&lrm;", "")
        .replace("&rlm;", "")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn srt_parses_cues_with_markup_and_crlf() {
        let srt = "1\r\n00:00:01,000 --> 00:00:03,500\r\nHello <i>world</i>\r\nsecond line\r\n\r\n2\r\n00:00:04,000 --> 00:00:05,000\r\n{\\an8}Next cue\r\n";
        let track = parse(srt.as_bytes(), "srt").expect("srt");
        assert_eq!(track.format, "srt");
        assert_eq!(track.cues.len(), 2);
        assert_eq!(track.cues[0].start_ms, 1000);
        assert_eq!(track.cues[0].end_ms, 3500);
        assert_eq!(track.cues[0].text, "Hello world\nsecond line");
        assert_eq!(track.cues[1].text, "Next cue");
    }

    #[test]
    fn vtt_skips_headers_notes_and_settings() {
        let vtt = "WEBVTT\n\nNOTE this is a comment\n\nSTYLE\n::cue { color: red }\n\ncue-1\n00:01.000 --> 00:02.500 align:start position:0%\nFirst &amp; <v Ali>best</v>\n\n00:00:03.000 --> 00:00:04.000\nSecond\n";
        let track = parse(vtt.as_bytes(), "vtt").expect("vtt");
        assert_eq!(track.format, "vtt");
        assert_eq!(track.cues.len(), 2);
        assert_eq!(track.cues[0].start_ms, 1000);
        assert_eq!(track.cues[0].end_ms, 2500);
        assert_eq!(track.cues[0].text, "First & best");
        assert_eq!(track.cues[1].start_ms, 3000);
        assert_eq!(track.cues[1].text, "Second");
    }

    #[test]
    fn malformed_and_unsupported_inputs_return_typed_errors() {
        assert_eq!(parse(b"", "srt"), Err(PulpError::SubtitleCorrupt));
        assert_eq!(
            parse(b"1\nnot a timing line\ntext\n", "srt"),
            Err(PulpError::SubtitleCorrupt)
        );
        assert_eq!(
            parse(b"anything", "ass"),
            Err(PulpError::SubtitleUnsupported)
        );
        let bad_timing = "1\n00:xx:01,000 --> 00:00:02,000\ntext\n";
        assert_eq!(
            parse(bad_timing.as_bytes(), "srt"),
            Err(PulpError::SubtitleCorrupt)
        );
    }

    #[test]
    fn utf16_and_persian_text_survive() {
        let mut bytes = vec![0xFF, 0xFE];
        for unit in "1\n00:00:01,000 --> 00:00:02,000\nسلام دنیا\n".encode_utf16() {
            bytes.extend_from_slice(&unit.to_le_bytes());
        }
        let track = parse(&bytes, "srt").expect("utf16 srt");
        assert_eq!(track.cues[0].text, "سلام دنیا");
    }
}
