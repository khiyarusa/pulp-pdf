//! Light syntax highlighting and a flat JSON outline for the code/text viewer.
//!
//! Highlighting is line based and total over arbitrary text: unknown languages fall back to plain
//! text, unterminated strings and comments stop at the end of the line, and the input is capped
//! by the module limits. The JSON outline parses with `serde_json` (which bounds nesting depth)
//! and flattens the tree into parent-linked nodes so the UI can fold it without recursion.

use serde_json::Value;

use crate::error::PulpError;

/// Hard cap on the source text accepted by the text tools, in bytes.
const MAX_SOURCE_BYTES: usize = 4 << 20;
/// Hard cap on the number of highlighted lines in one call.
const MAX_LINES: usize = 20_000;
/// Hard cap on the number of JSON outline nodes.
const MAX_JSON_NODES: usize = 20_000;

/// Token kinds produced by [`highlight`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TokenKind {
    /// Unstyled text.
    Plain,
    /// Language keyword or literal.
    Keyword,
    /// String or character literal.
    String,
    /// Numeric literal.
    Number,
    /// Line or block comment.
    Comment,
    /// Object key or key-value key.
    Key,
    /// Markup tag name.
    Tag,
    /// Markup attribute name.
    Attribute,
}

/// One highlighted token.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Token {
    /// Token kind.
    pub kind: TokenKind,
    /// Token text (never empty).
    pub text: String,
}

/// One highlighted line.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Line {
    /// Tokens in visual order; concatenating their text rebuilds the line.
    pub tokens: Vec<Token>,
}

/// JSON value kinds in the outline tree.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NodeKind {
    /// JSON object.
    Object,
    /// JSON array.
    Array,
    /// JSON string.
    String,
    /// JSON number.
    Number,
    /// JSON boolean.
    Bool,
    /// JSON null.
    Null,
}

/// One node of the flat JSON outline.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JsonNode {
    /// Stable node id (also its position in the outline list).
    pub id: u32,
    /// Parent node id, or `u32::MAX` for the root.
    pub parent: u32,
    /// Nesting depth (0 for the root).
    pub depth: u32,
    /// Object key, array index (`[0]`) or `$` for the root.
    pub key: String,
    /// Value kind.
    pub kind: NodeKind,
    /// Short one-line preview of the value.
    pub summary: String,
    /// True for objects and arrays that have children.
    pub expandable: bool,
}

/// Picks a highlighting language from a file name/extension and an optional MIME type.
pub fn language_for(name: &str, mime: Option<&str>) -> String {
    let lower = name.to_ascii_lowercase();
    let ext = lower.rsplit('.').next().unwrap_or("");
    let by_ext = match ext {
        "json" | "jsonl" | "ndjson" | "geojson" | "webmanifest" => "json",
        "xml" | "xsd" | "xsl" | "xslt" | "plist" | "rss" | "atom" | "svg" => "xml",
        "html" | "htm" | "xhtml" => "html",
        "yaml" | "yml" => "yaml",
        "toml" => "toml",
        "ini" | "cfg" | "conf" | "properties" | "env" | "editorconfig" => "config",
        "css" | "scss" => "css",
        "js" | "mjs" | "cjs" | "jsx" => "javascript",
        "ts" | "tsx" => "typescript",
        "kt" | "kts" => "kotlin",
        "java" => "java",
        "py" => "python",
        "rs" => "rust",
        "c" | "h" => "c",
        "cc" | "cpp" | "cxx" | "hpp" => "cpp",
        "go" => "go",
        "rb" => "ruby",
        "php" => "php",
        "swift" => "swift",
        "sh" | "bash" | "zsh" => "shell",
        "sql" => "sql",
        "gradle" | "groovy" => "groovy",
        "md" | "markdown" => "markdown",
        _ => "",
    };
    if !by_ext.is_empty() {
        return by_ext.to_string();
    }
    let mime = mime.unwrap_or("").to_ascii_lowercase();
    let by_mime = if mime.contains("json") {
        "json"
    } else if mime.contains("xml") {
        "xml"
    } else if mime.contains("html") {
        "html"
    } else if mime.contains("yaml") {
        "yaml"
    } else if mime.contains("css") {
        "css"
    } else if mime.contains("javascript") {
        "javascript"
    } else {
        "text"
    };
    by_mime.to_string()
}

/// Highlights `text` line by line for `language`.
///
/// The input is capped at 4 MiB and 20,000 lines; unknown languages are returned as plain text.
pub fn highlight(text: &str, language: &str) -> Vec<Line> {
    let capped = truncate(text, MAX_SOURCE_BYTES);
    let lang = language.trim().to_ascii_lowercase();
    let mut lines = Vec::new();
    let mut block_comment = false;
    for line in capped.split('\n') {
        if lines.len() >= MAX_LINES {
            break;
        }
        let tokens = match lang.as_str() {
            "json" => highlight_json_line(line),
            "xml" | "html" => highlight_markup_line(line, &mut block_comment),
            "yaml" | "toml" | "config" => highlight_keyvalue_line(line),
            "markdown" => highlight_markdown_line(line),
            "text" | "log" | "" => vec![plain(line)],
            _ => highlight_code_line(line, &lang, &mut block_comment),
        };
        lines.push(Line { tokens });
    }
    lines
}

/// Flattens a JSON document into parent-linked outline nodes.
///
/// Invalid JSON returns [`PulpError::TextCorrupt`]; oversized input or more than 20,000 nodes
/// returns [`PulpError::TextTooLarge`].
pub fn json_outline(text: &str) -> Result<Vec<JsonNode>, PulpError> {
    if text.len() > MAX_SOURCE_BYTES {
        return Err(PulpError::TextTooLarge);
    }
    let value: Value = serde_json::from_str(text).map_err(|_| PulpError::TextCorrupt)?;
    let mut nodes = Vec::new();
    push_node(&mut nodes, u32::MAX, 0, "$".to_string(), &value)?;
    Ok(nodes)
}

fn push_node(
    nodes: &mut Vec<JsonNode>,
    parent: u32,
    depth: u32,
    key: String,
    value: &Value,
) -> Result<(), PulpError> {
    if nodes.len() >= MAX_JSON_NODES {
        return Err(PulpError::TextTooLarge);
    }
    let id = nodes.len() as u32;
    nodes.push(JsonNode {
        id,
        parent,
        depth,
        key,
        kind: kind_of(value),
        summary: summary(value),
        expandable: value.is_object() || value.is_array(),
    });
    match value {
        Value::Object(map) => {
            for (child_key, child) in map {
                push_node(nodes, id, depth + 1, child_key.clone(), child)?;
            }
        }
        Value::Array(items) => {
            for (index, child) in items.iter().enumerate() {
                push_node(nodes, id, depth + 1, format!("[{index}]"), child)?;
            }
        }
        _ => {}
    }
    Ok(())
}

fn kind_of(value: &Value) -> NodeKind {
    match value {
        Value::Object(_) => NodeKind::Object,
        Value::Array(_) => NodeKind::Array,
        Value::String(_) => NodeKind::String,
        Value::Number(_) => NodeKind::Number,
        Value::Bool(_) => NodeKind::Bool,
        Value::Null => NodeKind::Null,
    }
}

fn summary(value: &Value) -> String {
    match value {
        Value::Object(map) => format!("{{{} keys}}", map.len()),
        Value::Array(items) => format!("[{} items]", items.len()),
        Value::String(text) => {
            let short = truncate_chars(text, 60);
            format!("\"{short}\"")
        }
        Value::Number(number) => number.to_string(),
        Value::Bool(flag) => flag.to_string(),
        Value::Null => "null".to_string(),
    }
}

fn plain(text: &str) -> Token {
    Token {
        kind: TokenKind::Plain,
        text: text.to_string(),
    }
}

fn push(tokens: &mut Vec<Token>, kind: TokenKind, text: &str) {
    if text.is_empty() {
        return;
    }
    if kind == TokenKind::Plain {
        if let Some(last) = tokens.last_mut() {
            if last.kind == TokenKind::Plain {
                last.text.push_str(text);
                return;
            }
        }
    }
    tokens.push(Token {
        kind,
        text: text.to_string(),
    });
}

fn truncate(text: &str, limit: usize) -> String {
    if text.len() <= limit {
        return text.to_string();
    }
    let mut end = limit;
    while end > 0 && !text.is_char_boundary(end) {
        end -= 1;
    }
    text[..end].to_string()
}

fn truncate_chars(text: &str, limit: usize) -> String {
    if text.chars().count() <= limit {
        return text.to_string();
    }
    let mut out: String = text.chars().take(limit).collect();
    out.push('…');
    out
}

struct Spec {
    line_comments: &'static [&'static str],
    block_comment: Option<(&'static str, &'static str)>,
    quotes: &'static [char],
}

fn spec_for(lang: &str) -> Spec {
    match lang {
        "python" | "ruby" | "shell" => Spec {
            line_comments: &["#"],
            block_comment: None,
            quotes: &['"', '\''],
        },
        "sql" => Spec {
            line_comments: &["--"],
            block_comment: Some(("/*", "*/")),
            quotes: &['"', '\'', '`'],
        },
        "css" => Spec {
            line_comments: &[],
            block_comment: Some(("/*", "*/")),
            quotes: &['"', '\''],
        },
        _ => Spec {
            line_comments: &["//"],
            block_comment: Some(("/*", "*/")),
            quotes: &['"', '\'', '`'],
        },
    }
}

fn keywords(lang: &str) -> &'static [&'static str] {
    match lang {
        "rust" => &[
            "as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum",
            "extern", "false", "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod",
            "move", "mut", "pub", "ref", "return", "self", "Self", "static", "struct", "super",
            "trait", "true", "type", "unsafe", "use", "where", "while",
        ],
        "kotlin" => &[
            "as",
            "break",
            "class",
            "companion",
            "const",
            "continue",
            "data",
            "do",
            "else",
            "enum",
            "false",
            "for",
            "fun",
            "if",
            "import",
            "in",
            "interface",
            "internal",
            "is",
            "null",
            "object",
            "override",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "sealed",
            "super",
            "suspend",
            "this",
            "throw",
            "true",
            "try",
            "typealias",
            "val",
            "var",
            "when",
            "while",
        ],
        "java" => &[
            "abstract",
            "boolean",
            "break",
            "byte",
            "case",
            "catch",
            "char",
            "class",
            "continue",
            "default",
            "do",
            "double",
            "else",
            "enum",
            "extends",
            "false",
            "final",
            "finally",
            "float",
            "for",
            "if",
            "implements",
            "import",
            "instanceof",
            "int",
            "interface",
            "long",
            "new",
            "null",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "short",
            "static",
            "super",
            "switch",
            "this",
            "throw",
            "throws",
            "true",
            "try",
            "void",
            "volatile",
            "while",
        ],
        "javascript" | "typescript" => &[
            "async",
            "await",
            "break",
            "case",
            "catch",
            "class",
            "const",
            "continue",
            "default",
            "delete",
            "do",
            "else",
            "export",
            "extends",
            "false",
            "finally",
            "for",
            "from",
            "function",
            "if",
            "import",
            "in",
            "instanceof",
            "let",
            "new",
            "null",
            "of",
            "return",
            "static",
            "super",
            "switch",
            "this",
            "throw",
            "true",
            "try",
            "typeof",
            "undefined",
            "var",
            "void",
            "while",
            "yield",
        ],
        "python" => &[
            "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class",
            "continue", "def", "del", "elif", "else", "except", "finally", "for", "from", "global",
            "if", "import", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise",
            "return", "try", "while", "with", "yield",
        ],
        "c" | "cpp" => &[
            "auto",
            "bool",
            "break",
            "case",
            "catch",
            "char",
            "class",
            "const",
            "continue",
            "default",
            "delete",
            "do",
            "double",
            "else",
            "enum",
            "extern",
            "false",
            "float",
            "for",
            "if",
            "include",
            "inline",
            "int",
            "long",
            "namespace",
            "new",
            "nullptr",
            "private",
            "protected",
            "public",
            "return",
            "short",
            "sizeof",
            "static",
            "struct",
            "switch",
            "template",
            "this",
            "throw",
            "true",
            "try",
            "typedef",
            "typename",
            "unsigned",
            "using",
            "virtual",
            "void",
            "while",
        ],
        "go" => &[
            "break",
            "case",
            "chan",
            "const",
            "continue",
            "default",
            "defer",
            "else",
            "fallthrough",
            "false",
            "for",
            "func",
            "go",
            "goto",
            "if",
            "import",
            "interface",
            "map",
            "nil",
            "package",
            "range",
            "return",
            "select",
            "struct",
            "switch",
            "true",
            "type",
            "var",
        ],
        "shell" => &[
            "case", "do", "done", "elif", "else", "esac", "export", "fi", "for", "function", "if",
            "in", "local", "return", "then", "until", "while",
        ],
        "sql" => &[
            "AND", "AS", "BY", "CREATE", "DELETE", "DROP", "FROM", "GROUP", "HAVING", "INSERT",
            "INTO", "JOIN", "LIMIT", "NOT", "NULL", "ON", "OR", "ORDER", "SELECT", "SET", "TABLE",
            "UPDATE", "VALUES", "WHERE",
        ],
        "ruby" => &[
            "and", "begin", "class", "def", "do", "else", "elsif", "end", "false", "if", "in",
            "module", "nil", "not", "or", "require", "return", "self", "then", "true", "unless",
            "while", "yield",
        ],
        "swift" => &[
            "as", "break", "case", "class", "continue", "default", "defer", "else", "enum",
            "false", "for", "func", "guard", "if", "import", "in", "let", "nil", "private",
            "protocol", "public", "return", "self", "static", "struct", "switch", "throw", "true",
            "try", "var", "where", "while",
        ],
        "php" => &[
            "array",
            "as",
            "break",
            "case",
            "class",
            "continue",
            "default",
            "echo",
            "else",
            "elseif",
            "false",
            "for",
            "foreach",
            "function",
            "if",
            "null",
            "private",
            "protected",
            "public",
            "return",
            "static",
            "switch",
            "true",
            "while",
        ],
        _ => &[],
    }
}

fn highlight_code_line(line: &str, lang: &str, block_comment: &mut bool) -> Vec<Token> {
    let spec = spec_for(lang);
    let words = keywords(lang);
    let chars: Vec<char> = line.chars().collect();
    let mut tokens: Vec<Token> = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        if *block_comment {
            let start = i;
            let mut closed = false;
            while i < chars.len() {
                if let Some((_, end)) = spec.block_comment {
                    if starts_with_at(&chars, i, end) {
                        i += end.chars().count();
                        closed = true;
                        break;
                    }
                }
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Comment, &chars[start..i]);
            if closed {
                *block_comment = false;
            }
            continue;
        }
        if let Some(marker) = spec
            .line_comments
            .iter()
            .find(|m| starts_with_at(&chars, i, m))
        {
            let _ = marker;
            push_chars(&mut tokens, TokenKind::Comment, &chars[i..]);
            break;
        }
        if let Some((start_marker, _)) = spec.block_comment {
            if starts_with_at(&chars, i, start_marker) {
                let start = i;
                i += start_marker.chars().count();
                let mut closed = false;
                while i < chars.len() {
                    if let Some((_, end)) = spec.block_comment {
                        if starts_with_at(&chars, i, end) {
                            i += end.chars().count();
                            closed = true;
                            break;
                        }
                    }
                    i += 1;
                }
                push_chars(&mut tokens, TokenKind::Comment, &chars[start..i]);
                if !closed {
                    *block_comment = true;
                }
                continue;
            }
        }
        let ch = chars[i];
        if spec.quotes.contains(&ch) {
            let start = i;
            i += 1;
            while i < chars.len() {
                if chars[i] == '\\' {
                    i += 2;
                    continue;
                }
                if chars[i] == ch {
                    i += 1;
                    break;
                }
                i += 1;
            }
            let end = i.min(chars.len());
            push_chars(&mut tokens, TokenKind::String, &chars[start..end]);
            i = end;
            continue;
        }
        if ch.is_ascii_digit() {
            let start = i;
            while i < chars.len()
                && (chars[i].is_ascii_alphanumeric() || chars[i] == '_' || chars[i] == '.')
            {
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Number, &chars[start..i]);
            continue;
        }
        if ch.is_alphabetic() || ch == '_' || ch == '$' {
            let start = i;
            while i < chars.len()
                && (chars[i].is_alphanumeric() || chars[i] == '_' || chars[i] == '$')
            {
                i += 1;
            }
            let word: String = chars[start..i].iter().collect();
            let kind = if words.contains(&word.as_str()) {
                TokenKind::Keyword
            } else {
                TokenKind::Plain
            };
            push(&mut tokens, kind, &word);
            continue;
        }
        push_chars(&mut tokens, TokenKind::Plain, &chars[i..i + 1]);
        i += 1;
    }
    if tokens.is_empty() {
        tokens.push(plain(""));
    }
    tokens
}

fn starts_with_at(chars: &[char], index: usize, marker: &str) -> bool {
    let marker_chars: Vec<char> = marker.chars().collect();
    if index + marker_chars.len() > chars.len() {
        return false;
    }
    chars[index..index + marker_chars.len()] == marker_chars[..]
}

fn push_chars(tokens: &mut Vec<Token>, kind: TokenKind, chars: &[char]) {
    if chars.is_empty() {
        return;
    }
    let text: String = chars.iter().collect();
    push(tokens, kind, &text);
}

fn highlight_json_line(line: &str) -> Vec<Token> {
    let chars: Vec<char> = line.chars().collect();
    let mut tokens = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '"' {
            let start = i;
            i += 1;
            while i < chars.len() {
                if chars[i] == '\\' {
                    i += 2;
                    continue;
                }
                if chars[i] == '"' {
                    i += 1;
                    break;
                }
                i += 1;
            }
            let end = i.min(chars.len());
            let mut lookahead = end;
            while lookahead < chars.len() && chars[lookahead].is_whitespace() {
                lookahead += 1;
            }
            let kind = if lookahead < chars.len() && chars[lookahead] == ':' {
                TokenKind::Key
            } else {
                TokenKind::String
            };
            push_chars(&mut tokens, kind, &chars[start..end]);
            i = end;
            continue;
        }
        if ch.is_ascii_digit()
            || (ch == '-' && i + 1 < chars.len() && chars[i + 1].is_ascii_digit())
        {
            let start = i;
            i += 1;
            while i < chars.len()
                && (chars[i].is_ascii_digit()
                    || chars[i] == '.'
                    || chars[i] == 'e'
                    || chars[i] == 'E'
                    || chars[i] == '+'
                    || chars[i] == '-')
            {
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Number, &chars[start..i]);
            continue;
        }
        if ch.is_alphabetic() {
            let start = i;
            while i < chars.len() && chars[i].is_alphanumeric() {
                i += 1;
            }
            let word: String = chars[start..i].iter().collect();
            let kind = if matches!(word.as_str(), "true" | "false" | "null") {
                TokenKind::Keyword
            } else {
                TokenKind::Plain
            };
            push(&mut tokens, kind, &word);
            continue;
        }
        push_chars(&mut tokens, TokenKind::Plain, &chars[i..i + 1]);
        i += 1;
    }
    if tokens.is_empty() {
        tokens.push(plain(""));
    }
    tokens
}

fn highlight_markup_line(line: &str, in_comment: &mut bool) -> Vec<Token> {
    let chars: Vec<char> = line.chars().collect();
    let mut tokens = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        if *in_comment {
            let start = i;
            let mut closed = false;
            while i < chars.len() {
                if starts_with_at(&chars, i, "-->") {
                    i += 3;
                    closed = true;
                    break;
                }
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Comment, &chars[start..i]);
            if closed {
                *in_comment = false;
            }
            continue;
        }
        if starts_with_at(&chars, i, "<!--") {
            let start = i;
            i += 4;
            let mut closed = false;
            while i < chars.len() {
                if starts_with_at(&chars, i, "-->") {
                    i += 3;
                    closed = true;
                    break;
                }
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Comment, &chars[start..i]);
            if !closed {
                *in_comment = true;
            }
            continue;
        }
        if chars[i] == '<' {
            let mut end = i + 1;
            while end < chars.len() && chars[end] != '>' {
                end += 1;
            }
            let tag_end = if end < chars.len() {
                end + 1
            } else {
                chars.len()
            };
            highlight_tag(&chars[i..tag_end], &mut tokens);
            i = tag_end;
            continue;
        }
        let start = i;
        while i < chars.len() && chars[i] != '<' {
            i += 1;
        }
        push_chars(&mut tokens, TokenKind::Plain, &chars[start..i]);
    }
    if tokens.is_empty() {
        tokens.push(plain(""));
    }
    tokens
}

fn highlight_tag(chars: &[char], tokens: &mut Vec<Token>) {
    let mut i = 0;
    push_chars(tokens, TokenKind::Plain, &chars[0..1]);
    i += 1;
    if i < chars.len() && (chars[i] == '/' || chars[i] == '!' || chars[i] == '?') {
        push_chars(tokens, TokenKind::Plain, &chars[i..i + 1]);
        i += 1;
    }
    let name_start = i;
    while i < chars.len() && !chars[i].is_whitespace() && chars[i] != '>' && chars[i] != '/' {
        i += 1;
    }
    push_chars(tokens, TokenKind::Tag, &chars[name_start..i]);
    while i < chars.len() {
        let ch = chars[i];
        if ch == '>' || ch == '/' {
            push_chars(tokens, TokenKind::Plain, &chars[i..i + 1]);
            i += 1;
            continue;
        }
        if ch.is_whitespace() || ch == '=' {
            push_chars(tokens, TokenKind::Plain, &chars[i..i + 1]);
            i += 1;
            continue;
        }
        if ch == '"' || ch == '\'' {
            let start = i;
            i += 1;
            while i < chars.len() && chars[i] != ch {
                i += 1;
            }
            if i < chars.len() {
                i += 1;
            }
            push_chars(tokens, TokenKind::String, &chars[start..i]);
            continue;
        }
        let start = i;
        while i < chars.len()
            && !chars[i].is_whitespace()
            && chars[i] != '='
            && chars[i] != '>'
            && chars[i] != '/'
            && chars[i] != '"'
            && chars[i] != '\''
        {
            i += 1;
        }
        push_chars(tokens, TokenKind::Attribute, &chars[start..i]);
    }
}

fn highlight_keyvalue_line(line: &str) -> Vec<Token> {
    let chars: Vec<char> = line.chars().collect();
    let trimmed_start = chars.iter().take_while(|c| c.is_whitespace()).count();
    let mut tokens = Vec::new();
    push_chars(&mut tokens, TokenKind::Plain, &chars[..trimmed_start]);
    if trimmed_start >= chars.len() {
        return tokens;
    }
    if chars[trimmed_start] == '#' || chars[trimmed_start] == ';' {
        push_chars(&mut tokens, TokenKind::Comment, &chars[trimmed_start..]);
        return tokens;
    }
    let mut separator = None;
    for (index, ch) in chars.iter().enumerate().skip(trimmed_start) {
        if *ch == '#' {
            break;
        }
        if *ch == ':' || *ch == '=' {
            separator = Some(index);
            break;
        }
    }
    let Some(sep) = separator else {
        push_chars(&mut tokens, TokenKind::Plain, &chars[trimmed_start..]);
        return tokens;
    };
    let key_text: String = chars[trimmed_start..sep].iter().collect();
    if key_text.trim().is_empty() {
        push_chars(&mut tokens, TokenKind::Plain, &chars[trimmed_start..]);
        return tokens;
    }
    push(&mut tokens, TokenKind::Key, &key_text);
    push_chars(&mut tokens, TokenKind::Plain, &chars[sep..sep + 1]);
    let rest: String = chars[sep + 1..].iter().collect();
    let rest_tokens = highlight_value(&rest);
    tokens.extend(rest_tokens);
    tokens
}

fn highlight_value(rest: &str) -> Vec<Token> {
    let chars: Vec<char> = rest.chars().collect();
    let mut tokens = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '#' {
            push_chars(&mut tokens, TokenKind::Comment, &chars[i..]);
            break;
        }
        if ch == '"' || ch == '\'' {
            let start = i;
            i += 1;
            while i < chars.len() && chars[i] != ch {
                i += 1;
            }
            if i < chars.len() {
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::String, &chars[start..i]);
            continue;
        }
        if ch.is_ascii_digit() {
            let start = i;
            while i < chars.len()
                && (chars[i].is_ascii_alphanumeric()
                    || chars[i] == '.'
                    || chars[i] == '-'
                    || chars[i] == '_')
            {
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::Number, &chars[start..i]);
            continue;
        }
        if ch.is_alphabetic() {
            let start = i;
            while i < chars.len() && (chars[i].is_alphanumeric() || chars[i] == '_') {
                i += 1;
            }
            let word: String = chars[start..i].iter().collect();
            let kind = if matches!(word.as_str(), "true" | "false" | "null" | "yes" | "no") {
                TokenKind::Keyword
            } else {
                TokenKind::Plain
            };
            push(&mut tokens, kind, &word);
            continue;
        }
        push_chars(&mut tokens, TokenKind::Plain, &chars[i..i + 1]);
        i += 1;
    }
    tokens
}

fn highlight_markdown_line(line: &str) -> Vec<Token> {
    let trimmed = line.trim_start();
    if trimmed.starts_with('#') {
        return vec![Token {
            kind: TokenKind::Keyword,
            text: line.to_string(),
        }];
    }
    let chars: Vec<char> = line.chars().collect();
    let mut tokens = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '`' {
            let start = i;
            i += 1;
            while i < chars.len() && chars[i] != '`' {
                i += 1;
            }
            if i < chars.len() {
                i += 1;
            }
            push_chars(&mut tokens, TokenKind::String, &chars[start..i]);
            continue;
        }
        let start = i;
        while i < chars.len() && chars[i] != '`' {
            i += 1;
        }
        push_chars(&mut tokens, TokenKind::Plain, &chars[start..i]);
    }
    if tokens.is_empty() {
        tokens.push(plain(""));
    }
    tokens
}

#[cfg(test)]
mod tests {
    use super::*;

    fn text_of(tokens: &[Token]) -> String {
        tokens.iter().map(|token| token.text.as_str()).collect()
    }

    #[test]
    fn language_detection_covers_code_and_data() {
        assert_eq!(language_for("Main.kt", None), "kotlin");
        assert_eq!(language_for("data.json", None), "json");
        assert_eq!(language_for("README.md", None), "markdown");
        assert_eq!(language_for("Makefile", Some("text/x-makefile")), "text");
        assert_eq!(
            language_for("notes.unknown", Some("application/json")),
            "json"
        );
    }

    #[test]
    fn rust_highlighting_keeps_text_and_kinds() {
        let lines = highlight(
            "fn main() {\n    // hi\n    let x = \"a\"; /* open\n    still comment */\n}",
            "rust",
        );
        assert_eq!(lines.len(), 5);
        assert_eq!(text_of(&lines[0].tokens), "fn main() {");
        assert_eq!(lines[0].tokens[0].kind, TokenKind::Keyword);
        assert_eq!(text_of(&lines[1].tokens), "    // hi");
        assert!(lines[1].tokens.iter().any(|t| t.kind == TokenKind::Comment));
        assert!(lines[2].tokens.iter().any(|t| t.kind == TokenKind::String));
        assert_eq!(lines[3].tokens[0].kind, TokenKind::Comment);
        assert_eq!(lines[4].tokens[0].kind, TokenKind::Plain);
    }

    #[test]
    fn json_highlighting_marks_keys_and_literals() {
        let lines = highlight("{\"name\": \"pulp\", \"count\": 3, \"ok\": true}", "json");
        let tokens = &lines[0].tokens;
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::Key && t.text == "\"name\""));
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::String && t.text == "\"pulp\""));
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::Number && t.text == "3"));
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::Keyword && t.text == "true"));
        assert_eq!(
            text_of(tokens),
            "{\"name\": \"pulp\", \"count\": 3, \"ok\": true}"
        );
    }

    #[test]
    fn markup_and_keyvalue_lines_are_tokenised() {
        let lines = highlight("<a href=\"x\">link</a>", "html");
        let tokens = &lines[0].tokens;
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::Tag && t.text == "a"));
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::Attribute && t.text == "href"));
        assert!(tokens
            .iter()
            .any(|t| t.kind == TokenKind::String && t.text == "\"x\""));
        assert_eq!(text_of(tokens), "<a href=\"x\">link</a>");

        let kv = highlight("# comment\nname: \"pulp\"\ncount = 4", "yaml");
        assert_eq!(kv[0].tokens[0].kind, TokenKind::Comment);
        assert_eq!(kv[1].tokens[0].kind, TokenKind::Key);
        assert!(kv[1].tokens.iter().any(|t| t.kind == TokenKind::String));
        assert!(kv[2]
            .tokens
            .iter()
            .any(|t| t.kind == TokenKind::Number && t.text == "4"));
    }

    #[test]
    fn unknown_language_and_long_input_degrade_safely() {
        let lines = highlight("plain text", "unknown-lang");
        assert_eq!(text_of(&lines[0].tokens), "plain text");
        let big = "x\n".repeat(MAX_LINES + 50);
        assert_eq!(highlight(&big, "text").len(), MAX_LINES);
    }

    #[test]
    fn json_outline_flattens_nested_values() {
        let nodes = json_outline("{\"a\": [1, {\"b\": true}], \"c\": null}").expect("outline");
        assert_eq!(nodes[0].key, "$");
        assert_eq!(nodes[0].kind, NodeKind::Object);
        assert!(nodes[0].expandable);
        let keys: Vec<&str> = nodes.iter().map(|n| n.key.as_str()).collect();
        assert_eq!(keys, vec!["$", "a", "[0]", "[1]", "b", "c"]);
        let b = nodes.iter().find(|n| n.key == "b").expect("b node");
        assert_eq!(b.kind, NodeKind::Bool);
        assert_eq!(b.summary, "true");
        let parent = nodes[b.parent as usize].key.as_str();
        assert_eq!(parent, "[1]");
        assert_eq!(json_outline("{oops"), Err(PulpError::TextCorrupt));
    }
}
