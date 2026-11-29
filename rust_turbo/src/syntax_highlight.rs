/// High-speed single-pass syntax tokenizer for Android Compose `AnnotatedString`.
///
/// Emits packed UTF-16 code unit triples `[start_utf16, end_utf16, token_kind]`
/// so the Kotlin side can call `AnnotatedString.Builder.addStyle(...)` directly
/// with zero regex compilations and zero intermediate token string allocations.
///
/// Token kind codes:
/// - `0`: COMMENT (`//`, `--`, `#`, `/* ... */`)
/// - `1`: STRING (`"..."`, `'...'`, `` `...` `` with `\` escapes)
/// - `2`: ANNOTATION (`@Identifier`)
/// - `3`: NUMBER (digits with `.`, `_`, or hex/suffix alphanumerics)
/// - `4`: KEYWORD (language-aware when `ext` is provided, or universal set)

pub const KIND_COMMENT: i32 = 0;
pub const KIND_STRING: i32 = 1;
pub const KIND_ANNOTATION: i32 = 2;
pub const KIND_NUMBER: i32 = 3;
pub const KIND_KEYWORD: i32 = 4;

fn is_universal_keyword(word: &str) -> bool {
    matches!(
        word,
        "fun"
            | "val"
            | "var"
            | "class"
            | "object"
            | "interface"
            | "enum"
            | "sealed"
            | "data"
            | "return"
            | "if"
            | "else"
            | "when"
            | "for"
            | "while"
            | "do"
            | "try"
            | "catch"
            | "finally"
            | "suspend"
            | "override"
            | "private"
            | "internal"
            | "public"
            | "protected"
            | "companion"
            | "fn"
            | "let"
            | "mut"
            | "pub"
            | "impl"
            | "struct"
            | "match"
            | "use"
            | "mod"
            | "crate"
            | "def"
            | "import"
            | "from"
            | "as"
            | "async"
            | "await"
            | "with"
            | "yield"
            | "lambda"
            | "pass"
            | "const"
            | "function"
            | "export"
            | "default"
            | "switch"
            | "case"
            | "break"
            | "continue"
            | "true"
            | "false"
            | "null"
            | "None"
            | "True"
            | "False"
            | "self"
            | "this"
            | "super"
            | "new"
    )
}

fn is_keyword_for_ext(word: &str, ext: &str) -> bool {
    if ext.is_empty() {
        return is_universal_keyword(word);
    }
    match ext {
        "kt" | "kts" => matches!(
            word,
            "fun"
                | "val"
                | "var"
                | "class"
                | "object"
                | "interface"
                | "package"
                | "import"
                | "return"
                | "if"
                | "else"
                | "when"
                | "for"
                | "while"
                | "do"
                | "try"
                | "catch"
                | "finally"
                | "override"
                | "private"
                | "public"
                | "internal"
                | "protected"
                | "suspend"
                | "data"
                | "sealed"
                | "enum"
                | "companion"
                | "true"
                | "false"
                | "null"
                | "this"
                | "super"
        ),
        "py" => matches!(
            word,
            "def"
                | "class"
                | "import"
                | "from"
                | "return"
                | "if"
                | "elif"
                | "else"
                | "for"
                | "while"
                | "try"
                | "except"
                | "finally"
                | "with"
                | "as"
                | "lambda"
                | "yield"
                | "async"
                | "await"
                | "pass"
                | "break"
                | "continue"
                | "True"
                | "False"
                | "None"
                | "self"
        ),
        "js" | "ts" | "jsx" | "tsx" | "mjs" | "cjs" => matches!(
            word,
            "function"
                | "const"
                | "let"
                | "var"
                | "class"
                | "import"
                | "export"
                | "from"
                | "return"
                | "if"
                | "else"
                | "switch"
                | "case"
                | "for"
                | "while"
                | "do"
                | "try"
                | "catch"
                | "finally"
                | "async"
                | "await"
                | "default"
                | "break"
                | "continue"
                | "true"
                | "false"
                | "null"
                | "this"
                | "super"
                | "new"
                | "interface"
                | "type"
        ),
        "rs" => matches!(
            word,
            "fn" | "let"
                | "mut"
                | "pub"
                | "impl"
                | "struct"
                | "enum"
                | "trait"
                | "match"
                | "if"
                | "else"
                | "for"
                | "while"
                | "loop"
                | "return"
                | "use"
                | "mod"
                | "crate"
                | "const"
                | "static"
                | "async"
                | "await"
                | "break"
                | "continue"
                | "true"
                | "false"
                | "self"
                | "Self"
                | "super"
                | "where"
                | "unsafe"
        ),
        _ => is_universal_keyword(word),
    }
}

/// Tokenizes `code` into a flat `Vec<i32>` of `[start_utf16, end_utf16, kind]` triples.
pub fn highlight_code(code: &str, ext: &str) -> Vec<i32> {
    if code.is_empty() {
        return Vec::new();
    }
    let ext_lower = ext.trim().to_ascii_lowercase();
    let chars: Vec<(usize, char, usize)> = {
        let mut v = Vec::with_capacity(code.len());
        let mut utf16_pos = 0usize;
        for (byte_idx, ch) in code.char_indices() {
            v.push((byte_idx, ch, utf16_pos));
            utf16_pos += ch.len_utf16();
        }
        v
    };
    let total_utf16 = chars
        .last()
        .map(|(_, ch, u16_pos)| u16_pos + ch.len_utf16())
        .unwrap_or(0);
    let n = chars.len();
    let mut out = Vec::with_capacity((n / 8).max(16) * 3);
    let mut i = 0usize;

    while i < n {
        let (_, ch, start_u16) = chars[i];

        // Line comments: //, --, or #
        if (ch == '/' && i + 1 < n && chars[i + 1].1 == '/')
            || (ch == '-' && i + 1 < n && chars[i + 1].1 == '-')
            || ch == '#'
        {
            while i < n && chars[i].1 != '\n' {
                i += 1;
            }
            let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
            out.push(start_u16 as i32);
            out.push(end_u16 as i32);
            out.push(KIND_COMMENT);
            continue;
        }

        // Block comments: /* ... */
        if ch == '/' && i + 1 < n && chars[i + 1].1 == '*' {
            i += 2;
            while i + 1 < n && !(chars[i].1 == '*' && chars[i + 1].1 == '/') {
                i += 1;
            }
            i = if i + 1 < n { i + 2 } else { n };
            let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
            out.push(start_u16 as i32);
            out.push(end_u16 as i32);
            out.push(KIND_COMMENT);
            continue;
        }

        // Strings: "...", '...', `...`
        if ch == '"' || ch == '\'' || ch == '`' {
            let quote = ch;
            i += 1;
            while i < n && chars[i].1 != quote && chars[i].1 != '\n' {
                if chars[i].1 == '\\' && i + 1 < n {
                    i += 2;
                } else {
                    i += 1;
                }
            }
            if i < n && chars[i].1 == quote {
                i += 1;
            }
            let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
            out.push(start_u16 as i32);
            out.push(end_u16 as i32);
            out.push(KIND_STRING);
            continue;
        }

        // Annotations: @Foo
        if ch == '@' && i + 1 < n && (chars[i + 1].1.is_alphabetic() || chars[i + 1].1 == '_') {
            i += 1;
            while i < n && (chars[i].1.is_alphanumeric() || chars[i].1 == '_') {
                i += 1;
            }
            let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
            out.push(start_u16 as i32);
            out.push(end_u16 as i32);
            out.push(KIND_ANNOTATION);
            continue;
        }

        // Numbers
        if ch.is_ascii_digit()
            && (i == 0 || (!chars[i - 1].1.is_alphanumeric() && chars[i - 1].1 != '_'))
        {
            while i < n
                && (chars[i].1.is_alphanumeric() || chars[i].1 == '.' || chars[i].1 == '_')
            {
                i += 1;
            }
            let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
            out.push(start_u16 as i32);
            out.push(end_u16 as i32);
            out.push(KIND_NUMBER);
            continue;
        }

        // Identifiers / keywords
        if ch.is_alphabetic() || ch == '_' {
            let start_byte = chars[i].0;
            while i < n && (chars[i].1.is_alphanumeric() || chars[i].1 == '_') {
                i += 1;
            }
            let end_byte = if i < n { chars[i].0 } else { code.len() };
            let word = &code[start_byte..end_byte];
            if is_keyword_for_ext(word, &ext_lower) {
                let end_u16 = if i < n { chars[i].2 } else { total_utf16 };
                out.push(start_u16 as i32);
                out.push(end_u16 as i32);
                out.push(KIND_KEYWORD);
            }
            continue;
        }

        i += 1;
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn to_triples(flat: &[i32]) -> Vec<(i32, i32, i32)> {
        flat.chunks_exact(3).map(|c| (c[0], c[1], c[2])).collect()
    }

    #[test]
    fn highlights_kotlin_tokens_and_comments() {
        let code = "@Composable\nfun greet() {\n    val x = 42 // ok\n    return \"hi\"\n}";
        let spans = to_triples(&highlight_code(code, "kt"));
        assert!(spans.contains(&(0, 11, KIND_ANNOTATION)));
        assert!(spans.contains(&(12, 15, KIND_KEYWORD))); // fun
        assert!(spans.contains(&(30, 33, KIND_KEYWORD))); // val
        assert!(spans.contains(&(38, 40, KIND_NUMBER))); // 42
        assert!(spans.contains(&(41, 46, KIND_COMMENT))); // // ok
        assert!(spans.contains(&(51, 57, KIND_KEYWORD))); // return
        assert!(spans.contains(&(58, 62, KIND_STRING))); // "hi"
    }

    #[test]
    fn tracks_utf16_offsets_across_emoji() {
        // Rocket emoji '🚀' is 4 UTF-8 bytes but 2 UTF-16 code units.
        let code = "// 🚀\nval n = 7";
        let spans = to_triples(&highlight_code(code, "kt"));
        // "// 🚀" -> 2 + 1 + 2 = 5 UTF-16 units, '\n' at index 5, "val" at 6..9, "7" at 14..15
        assert_eq!(spans[0], (0, 5, KIND_COMMENT));
        assert_eq!(spans[1], (6, 9, KIND_KEYWORD));
        assert_eq!(spans[2], (14, 15, KIND_NUMBER));
    }

    #[test]
    fn handles_escaped_quotes_and_block_comments() {
        let code = "/* a * b */ let s = \"a\\\"b\";";
        let spans = to_triples(&highlight_code(code, "rs"));
        assert_eq!(spans[0], (0, 11, KIND_COMMENT));
        assert_eq!(spans[1], (12, 15, KIND_KEYWORD));
        assert_eq!(spans[2], (20, 26, KIND_STRING));
    }
}
