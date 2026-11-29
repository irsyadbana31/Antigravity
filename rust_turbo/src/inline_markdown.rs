use std::fmt::Write as FmtWrite;

/// Native inline Markdown tokenizer with 100% parity to `MarkdownText.kt`'s `appendInlineMarkdown`.
///
/// Span kind codes:
/// - `0`: CODE (inline backtick span; plain text already padded with leading/trailing space)
/// - `1`: LINK (carries `url` payload)
/// - `2`: STRIKETHROUGH (`~~...~~`)
/// - `3`: BOLD_ITALIC (`***...***`)
/// - `4`: BOLD (`**...**` or `__...__`)
/// - `5`: ITALIC (`*...*` or `_..._`)
///
/// Wire format (UTF-16 lengths so Kotlin `String.substring` is exact even with emoji):
/// ```text
/// <plain_utf16_len>\n
/// <plain_text><span_count>\n
/// <kind> <start_u16> <end_u16> <url_u16_len>\n<url>...
/// ```

pub const SPAN_CODE: u8 = 0;
pub const SPAN_LINK: u8 = 1;
pub const SPAN_STRIKE: u8 = 2;
pub const SPAN_BOLD_ITALIC: u8 = 3;
pub const SPAN_BOLD: u8 = 4;
pub const SPAN_ITALIC: u8 = 5;

struct InlineSpan {
    kind: u8,
    start_u16: usize,
    end_u16: usize,
    url: String,
}

fn is_escape_char(c: char) -> bool {
    matches!(
        c,
        '\\' | '`' | '*' | '_' | '{' | '}' | '[' | ']' | '(' | ')' | '#' | '+' | '-' | '.' | '!' | '~' | '|'
    )
}

fn count_run(chars: &[char], idx: usize, end: usize, target: char) -> usize {
    let mut k = idx;
    while k < end && chars[k] == target {
        k += 1;
    }
    k - idx
}

fn find_matching_code_span_end(
    chars: &[char],
    search_start: usize,
    end: usize,
    tick_count: usize,
) -> Option<usize> {
    let mut j = search_start;
    while j < end {
        if chars[j] == '`' {
            let run = count_run(chars, j, end, '`');
            if run == tick_count {
                return Some(j);
            }
            j += run;
        } else {
            j += 1;
        }
    }
    None
}

fn skip_code_span_or_advance(chars: &[char], idx: usize, end: usize) -> usize {
    let ticks = count_run(chars, idx, end, '`');
    match find_matching_code_span_end(chars, idx + ticks, end, ticks) {
        Some(close_idx) => close_idx + ticks,
        None => idx + ticks,
    }
}

fn find_link_bounds(chars: &[char], open_bracket: usize, end: usize) -> Option<(usize, usize, usize)> {
    let mut j = open_bracket + 1;
    let mut bracket_depth = 1usize;
    while j < end {
        let c = chars[j];
        if c == '\\' && j + 1 < end && is_escape_char(chars[j + 1]) {
            j += 2;
            continue;
        }
        if c == '`' {
            j = skip_code_span_or_advance(chars, j, end);
            continue;
        }
        if c == '[' {
            bracket_depth += 1;
        } else if c == ']' {
            bracket_depth -= 1;
            if bracket_depth == 0 {
                break;
            }
        }
        j += 1;
    }
    if bracket_depth != 0 || j + 1 >= end || chars[j + 1] != '(' {
        return None;
    }
    let close_bracket = j;
    let open_paren = j + 1;
    let mut k = open_paren + 1;
    let mut paren_depth = 1usize;
    while k < end {
        let c = chars[k];
        if c == '\\' && k + 1 < end && is_escape_char(chars[k + 1]) {
            k += 2;
            continue;
        }
        if c == '\n' || c == '\r' {
            return None;
        }
        if c == '(' {
            paren_depth += 1;
        } else if c == ')' {
            paren_depth -= 1;
            if paren_depth == 0 {
                return Some((close_bracket, open_paren, k));
            }
        }
        k += 1;
    }
    None
}

fn find_closing_strike(chars: &[char], content_start: usize, end: usize) -> Option<usize> {
    let mut j = content_start;
    while j + 1 < end {
        let c = chars[j];
        if c == '\\' && j + 1 < end && is_escape_char(chars[j + 1]) {
            j += 2;
            continue;
        }
        if c == '`' {
            j = skip_code_span_or_advance(chars, j, end);
            continue;
        }
        if c == '~' && chars[j + 1] == '~' {
            let run = count_run(chars, j, end, '~');
            if run == 2 && j > content_start && !chars[j - 1].is_whitespace() {
                return Some(j);
            }
            j += run;
            continue;
        }
        j += 1;
    }
    None
}

fn find_closing_triple_asterisk(chars: &[char], content_start: usize, end: usize) -> Option<usize> {
    let mut j = content_start;
    while j + 2 < end {
        let c = chars[j];
        if c == '\\' && j + 1 < end && is_escape_char(chars[j + 1]) {
            j += 2;
            continue;
        }
        if c == '`' {
            j = skip_code_span_or_advance(chars, j, end);
            continue;
        }
        if c == '*' {
            let run = count_run(chars, j, end, '*');
            if run >= 3 && j > content_start && !chars[j - 1].is_whitespace() {
                return Some(j + run - 3);
            }
            j += run;
            continue;
        }
        j += 1;
    }
    None
}

fn find_closing_double_delim(
    chars: &[char],
    content_start: usize,
    end: usize,
    delim: char,
) -> Option<usize> {
    let mut j = content_start;
    let mut double_depth = 0usize;
    let mut in_single = false;
    while j + 1 < end {
        let c = chars[j];
        if c == '\\' && j + 1 < end && is_escape_char(chars[j + 1]) {
            j += 2;
            continue;
        }
        if c == '`' {
            j = skip_code_span_or_advance(chars, j, end);
            continue;
        }
        if c == delim {
            let run = count_run(chars, j, end, delim);
            if run == 1 {
                let boundary_ok =
                    delim != '_' || j == content_start || !chars[j - 1].is_alphanumeric();
                let close_boundary_ok =
                    delim != '_' || j + 1 >= end || !chars[j + 1].is_alphanumeric();
                if !in_single && j + 1 < end && !chars[j + 1].is_whitespace() && boundary_ok {
                    in_single = true;
                } else if in_single
                    && j > content_start
                    && !chars[j - 1].is_whitespace()
                    && close_boundary_ok
                {
                    in_single = false;
                }
                j += 1;
                continue;
            }

            let can_close = j > content_start
                && !chars[j - 1].is_whitespace()
                && (delim != '_' || j + run >= end || !chars[j + run].is_alphanumeric());
            let can_open = j + run < end
                && !chars[j + run].is_whitespace()
                && (delim != '_' || j == content_start || !chars[j - 1].is_alphanumeric());

            if can_close {
                if double_depth == 0 {
                    return Some(if in_single && run >= 3 { j + run - 2 } else { j });
                }
                double_depth -= 1;
            } else if can_open {
                double_depth += 1;
            }
            j += run;
            continue;
        }
        j += 1;
    }
    None
}

fn find_closing_single_delim(
    chars: &[char],
    content_start: usize,
    end: usize,
    delim: char,
) -> Option<usize> {
    let mut j = content_start;
    let mut double_depth = 0usize;
    while j < end {
        let c = chars[j];
        if c == '\\' && j + 1 < end && is_escape_char(chars[j + 1]) {
            j += 2;
            continue;
        }
        if c == '`' {
            j = skip_code_span_or_advance(chars, j, end);
            continue;
        }
        if c == delim {
            let run = count_run(chars, j, end, delim);
            if run >= 2 {
                let can_close_double = j > content_start && !chars[j - 1].is_whitespace();
                let can_open_double = j + run < end
                    && !chars[j + run].is_whitespace()
                    && (delim != '_' || j == content_start || !chars[j - 1].is_alphanumeric());
                if run == 2 {
                    if double_depth > 0 && can_close_double {
                        double_depth -= 1;
                    } else if !can_close_double && can_open_double {
                        double_depth += 1;
                    }
                } else if double_depth > 0 && can_close_double {
                    double_depth -= 1;
                    let close_boundary_ok =
                        delim != '_' || j + run >= end || !chars[j + run].is_alphanumeric();
                    if double_depth == 0 && close_boundary_ok {
                        return Some(j + run - 1);
                    }
                } else if !can_close_double && can_open_double {
                    double_depth += 1;
                }
                j += run;
                continue;
            }

            let close_boundary_ok =
                delim != '_' || j + 1 >= end || !chars[j + 1].is_alphanumeric();
            if double_depth == 0
                && j > content_start
                && !chars[j - 1].is_whitespace()
                && close_boundary_ok
            {
                return Some(j);
            }
            j += 1;
            continue;
        }
        j += 1;
    }
    None
}

fn contains_unclosed_single_asterisk(chars: &[char], start: usize, end: usize) -> bool {
    if start >= end || chars[start] != '*' || (start + 1 < end && chars[start + 1] == '*') {
        return false;
    }
    find_closing_single_delim(chars, start + 1, end, '*').is_none()
}

struct InlineBuilder {
    plain: String,
    plain_u16_len: usize,
    spans: Vec<InlineSpan>,
}

impl InlineBuilder {
    fn new(cap: usize) -> Self {
        Self {
            plain: String::with_capacity(cap),
            plain_u16_len: 0,
            spans: Vec::new(),
        }
    }

    fn push_char(&mut self, c: char) {
        self.plain.push(c);
        self.plain_u16_len += c.len_utf16();
    }

    fn push_chars(&mut self, slice: &[char]) {
        for &c in slice {
            self.push_char(c);
        }
    }
}

fn append_inline(b: &mut InlineBuilder, chars: &[char], start: usize, end: usize) {
    let mut i = start;
    while i < end {
        let ch = chars[i];

        // 1. Backslash escape
        if ch == '\\' && i + 1 < end && is_escape_char(chars[i + 1]) {
            b.push_char(chars[i + 1]);
            i += 2;
            continue;
        }

        // 2. Inline code span
        if ch == '`' {
            let tick_count = count_run(chars, i, end, '`');
            if let Some(close_idx) = find_matching_code_span_end(chars, i + tick_count, end, tick_count) {
                let mut slice = &chars[(i + tick_count)..close_idx];
                if tick_count > 1
                    && slice.len() >= 2
                    && slice[0] == ' '
                    && slice[slice.len() - 1] == ' '
                    && slice.iter().any(|&c| c != ' ')
                {
                    slice = &slice[1..slice.len() - 1];
                }
                let span_start = b.plain_u16_len;
                b.push_char(' ');
                b.push_chars(slice);
                b.push_char(' ');
                b.spans.push(InlineSpan {
                    kind: SPAN_CODE,
                    start_u16: span_start,
                    end_u16: b.plain_u16_len,
                    url: String::new(),
                });
                i = close_idx + tick_count;
                continue;
            }
            b.push_chars(&chars[i..(i + tick_count)]);
            i += tick_count;
            continue;
        }

        // 3. Links [label](url)
        if ch == '[' {
            if let Some((close_bracket, open_paren, close_paren)) = find_link_bounds(chars, i, end) {
                let raw_url: String = chars[(open_paren + 1)..close_paren].iter().collect();
                let url = raw_url.trim().to_string();
                if !url.is_empty() {
                    let span_start = b.plain_u16_len;
                    append_inline(b, chars, i + 1, close_bracket);
                    b.spans.push(InlineSpan {
                        kind: SPAN_LINK,
                        start_u16: span_start,
                        end_u16: b.plain_u16_len,
                        url,
                    });
                    i = close_paren + 1;
                    continue;
                }
            }
            b.push_char('[');
            i += 1;
            continue;
        }

        // 4. Strikethrough ~~...~~
        if ch == '~' && i + 2 < end && chars[i + 1] == '~' && !chars[i + 2].is_whitespace() {
            if let Some(close_idx) = find_closing_strike(chars, i + 2, end) {
                let span_start = b.plain_u16_len;
                append_inline(b, chars, i + 2, close_idx);
                b.spans.push(InlineSpan {
                    kind: SPAN_STRIKE,
                    start_u16: span_start,
                    end_u16: b.plain_u16_len,
                    url: String::new(),
                });
                i = close_idx + 2;
                continue;
            }
            b.push_char('~');
            i += 1;
            continue;
        }

        // 5. Bold + Italic, Bold, Italic
        if ch == '*' || ch == '_' {
            let run = count_run(chars, i, end, ch);

            if ch == '*' && run >= 3 && i + 3 < end && !chars[i + 3].is_whitespace() {
                if let Some(close_triple) = find_closing_triple_asterisk(chars, i + 3, end) {
                    let span_start = b.plain_u16_len;
                    append_inline(b, chars, i + 3, close_triple);
                    b.spans.push(InlineSpan {
                        kind: SPAN_BOLD_ITALIC,
                        start_u16: span_start,
                        end_u16: b.plain_u16_len,
                        url: String::new(),
                    });
                    i = close_triple + 3;
                    continue;
                }
            }

            if run >= 2 && i + 2 < end && !chars[i + 2].is_whitespace() {
                let boundary_ok = ch != '_' || i == start || !chars[i - 1].is_alphanumeric();
                if boundary_ok {
                    if let Some(close_double) = find_closing_double_delim(chars, i + 2, end, ch) {
                        let prefer_single_outer = ch == '*'
                            && run == 3
                            && contains_unclosed_single_asterisk(chars, i + 2, close_double);
                        if !prefer_single_outer {
                            let span_start = b.plain_u16_len;
                            append_inline(b, chars, i + 2, close_double);
                            b.spans.push(InlineSpan {
                                kind: SPAN_BOLD,
                                start_u16: span_start,
                                end_u16: b.plain_u16_len,
                                url: String::new(),
                            });
                            i = close_double + 2;
                            continue;
                        }
                    }
                }
            }

            if (run == 1 || (ch == '*' && run >= 3))
                && i + 1 < end
                && !chars[i + 1].is_whitespace()
            {
                let boundary_ok = ch != '_' || i == start || !chars[i - 1].is_alphanumeric();
                if boundary_ok {
                    if let Some(close_single) = find_closing_single_delim(chars, i + 1, end, ch) {
                        let span_start = b.plain_u16_len;
                        append_inline(b, chars, i + 1, close_single);
                        b.spans.push(InlineSpan {
                            kind: SPAN_ITALIC,
                            start_u16: span_start,
                            end_u16: b.plain_u16_len,
                            url: String::new(),
                        });
                        i = close_single + 1;
                        continue;
                    }
                }
            }

            b.push_char(ch);
            i += 1;
            continue;
        }

        // Plain fast-forward
        let plain_start = i;
        i += 1;
        while i < end {
            let c = chars[i];
            if matches!(c, '\\' | '`' | '*' | '_' | '~' | '[') {
                break;
            }
            i += 1;
        }
        b.push_chars(&chars[plain_start..i]);
    }
}

pub fn parse_inline_markdown_encoded(text: &str) -> String {
    if text.is_empty() {
        return "0\n0\n".to_string();
    }
    let chars: Vec<char> = text.chars().collect();
    let mut b = InlineBuilder::new(text.len());
    append_inline(&mut b, &chars, 0, chars.len());

    let mut out = String::with_capacity(b.plain.len() + b.spans.len() * 24 + 16);
    let _ = writeln!(out, "{}", b.plain_u16_len);
    out.push_str(&b.plain);
    let _ = writeln!(out, "{}", b.spans.len());
    for sp in &b.spans {
        let url_u16 = sp.url.encode_utf16().count();
        let _ = writeln!(out, "{} {} {} {}", sp.kind, sp.start_u16, sp.end_u16, url_u16);
        if !sp.url.is_empty() {
            out.push_str(&sp.url);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_bold_italic_code_link_strike_and_emoji_utf16() {
        let input = "🚀 **bold** and *italic* with `code` + ~~old~~ and [doc](https://example.com)";
        let enc = parse_inline_markdown_encoded(input);
        let nl = enc.find('\n').unwrap();
        let plain_u16: usize = enc[..nl].parse().unwrap();
        let rest_u16: Vec<u16> = enc[nl + 1..].encode_utf16().collect();
        let plain = String::from_utf16(&rest_u16[..plain_u16]).unwrap();
        assert_eq!(plain, "🚀 bold and italic with  code  + old and doc");
        let after = String::from_utf16(&rest_u16[plain_u16..]).unwrap();
        let mut lines = after.lines();
        let span_count: usize = lines.next().unwrap().parse().unwrap();
        assert_eq!(span_count, 5);
        // First span is BOLD ("bold") at UTF-16 [3..7] because '🚀' is 2 UTF-16 units + ' ' is 1
        assert_eq!(lines.next().unwrap(), "4 3 7 0");
    }

    #[test]
    fn preserves_snake_case_underscores_and_escapes() {
        let input = "foo_bar_baz and \\*literal\\*";
        let enc = parse_inline_markdown_encoded(input);
        let nl = enc.find('\n').unwrap();
        let plain_u16: usize = enc[..nl].parse().unwrap();
        let rest_u16: Vec<u16> = enc[nl + 1..].encode_utf16().collect();
        let plain = String::from_utf16(&rest_u16[..plain_u16]).unwrap();
        assert_eq!(plain, "foo_bar_baz and *literal*");
        let after = String::from_utf16(&rest_u16[plain_u16..]).unwrap();
        assert!(after.starts_with("0\n"));
    }
}
