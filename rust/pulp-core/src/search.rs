//! Search normalisation shared by the live library search and the future full-text index.
//!
//! Persian and Arabic text is normalised so that searches match regardless of Arabic/Persian
//! letter variants (ي/ی, ك/ک), diacritics, tatweel, zero-width joiners, digit script and case.

/// Normalises text for search: lowercases, unifies Arabic/Persian letter variants, removes
/// diacritics, tatweel and zero-width controls, converts Persian/Arabic digits to ASCII digits
/// and collapses whitespace.
///
/// The function is pure, deterministic and idempotent: `normalize(normalize(x)) == normalize(x)`.
pub fn normalize_search(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut last_was_space = true;
    for ch in text.chars() {
        if is_invisible_control(ch) {
            continue;
        }
        if ch.is_whitespace() {
            if !last_was_space {
                out.push(' ');
                last_was_space = true;
            }
            continue;
        }
        if is_diacritic(ch) {
            continue;
        }
        let mapped = match ch {
            'ي' | 'ئ' | 'ى' => 'ی',
            'ك' => 'ک',
            'ة' => 'ه',
            'أ' | 'إ' | 'آ' | 'ٱ' => 'ا',
            'ؤ' => 'و',
            'ۀ' => 'ه',
            '۰'..='۹' => char::from_u32('0' as u32 + (ch as u32 - '۰' as u32)).unwrap_or(ch),
            '٠'..='٩' => char::from_u32('0' as u32 + (ch as u32 - '٠' as u32)).unwrap_or(ch),
            _ => ch,
        };
        for lower in mapped.to_lowercase() {
            out.push(lower);
        }
        last_was_space = false;
    }
    if out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Returns true when `haystack` contains `needle` after [`normalize_search`].
///
/// An empty or whitespace-only needle never matches.
pub fn search_contains(haystack: &str, needle: &str) -> bool {
    let needle = normalize_search(needle);
    if needle.is_empty() {
        return false;
    }
    normalize_search(haystack).contains(&needle)
}

/// Normalises `text` like [`normalize_search`] and records, for every output character, the
/// index (in `chars()`) of the source character that produced it.
///
/// The mapping lets callers turn a match in the normalised text back into a window of the
/// original text for snippets without re-scanning.
pub(crate) fn normalize_with_map(text: &str) -> (String, Vec<usize>) {
    let mut out = String::with_capacity(text.len());
    let mut map: Vec<usize> = Vec::with_capacity(text.len());
    let mut last_was_space = true;
    for (index, ch) in text.chars().enumerate() {
        if is_invisible_control(ch) {
            continue;
        }
        if ch.is_whitespace() {
            if !last_was_space {
                out.push(' ');
                map.push(index);
                last_was_space = true;
            }
            continue;
        }
        if is_diacritic(ch) {
            continue;
        }
        let mapped = match ch {
            'ي' | 'ئ' | 'ى' => 'ی',
            'ك' => 'ک',
            'ة' => 'ه',
            'أ' | 'إ' | 'آ' | 'ٱ' => 'ا',
            'ؤ' => 'و',
            'ۀ' => 'ه',
            '۰'..='۹' => char::from_u32('0' as u32 + (ch as u32 - '۰' as u32)).unwrap_or(ch),
            '٠'..='٩' => char::from_u32('0' as u32 + (ch as u32 - '٠' as u32)).unwrap_or(ch),
            _ => ch,
        };
        for lower in mapped.to_lowercase() {
            out.push(lower);
            map.push(index);
        }
        last_was_space = false;
    }
    if out.ends_with(' ') {
        out.pop();
        map.pop();
    }
    (out, map)
}

fn is_diacritic(ch: char) -> bool {
    matches!(ch, '\u{064B}'..='\u{065F}' | '\u{0670}' | '\u{0640}' | '\u{06D6}'..='\u{06ED}' | '\u{08F0}'..='\u{08FF}')
}

fn is_invisible_control(ch: char) -> bool {
    matches!(ch, '\u{200B}'..='\u{200F}' | '\u{202A}'..='\u{202E}' | '\u{2060}'..='\u{2069}' | '\u{FEFF}' | '\u{00AD}')
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalize_with_map_matches_normalize_search_and_maps_back() {
        for sample in [
            "  کتاب   من\nاست  ",
            "يادگيري مُطالِعِه ۱۲۳",
            "PuLp PDF — صفحه ١٢",
        ] {
            let (norm, map) = normalize_with_map(sample);
            assert_eq!(norm, normalize_search(sample));
            assert_eq!(map.len(), norm.chars().count());
            let chars: Vec<char> = sample.chars().collect();
            for (pos, _) in norm.char_indices() {
                let char_pos = norm[..pos].chars().count();
                assert!(map[char_pos] < chars.len());
            }
        }
        let (_, map) = normalize_with_map("كتاب");
        assert_eq!(map, vec![0, 1, 2, 3]);
    }

    #[test]
    fn normalize_should_unify_arabic_and_persian_letters() {
        assert_eq!(normalize_search("كتاب"), normalize_search("کتاب"));
        assert_eq!(normalize_search("يادگيري"), normalize_search("یادگیری"));
    }

    #[test]
    fn normalize_should_drop_diacritics_and_tatweel() {
        assert_eq!(normalize_search("مُطالِعِه"), normalize_search("مطالعه"));
        assert_eq!(normalize_search("کتـــاب"), normalize_search("کتاب"));
    }

    #[test]
    fn normalize_should_map_digits_and_case() {
        assert_eq!(normalize_search("صفحه ۱۲"), normalize_search("صفحه 12"));
        assert_eq!(normalize_search("صفحه ١٢"), "صفحه 12");
        assert_eq!(normalize_search("PuLp PDF"), "pulp pdf");
    }

    #[test]
    fn normalize_should_collapse_whitespace_and_be_idempotent() {
        let once = normalize_search("  کتاب   من\n\tاست  ");
        assert_eq!(once, "کتاب من است");
        assert_eq!(normalize_search(&once), once);
    }

    #[test]
    fn search_contains_should_match_variants_and_reject_empty_needle() {
        assert!(search_contains("کتاب‌های من", "کتابها"));
        assert!(search_contains("The Art of Reading", "reading"));
        assert!(!search_contains("The Art of Reading", ""));
        assert!(!search_contains("The Art of Reading", "   "));
        assert!(!search_contains("The Art of Reading", "writing"));
    }
}
