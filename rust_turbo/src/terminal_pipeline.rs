use std::fmt::Write as FmtWrite;

use crate::strip_ansi_fast;

const MAX_CARRY_OVER_BYTES: usize = 65_536;

fn append_term_record(out: &mut String, tag: char, body: &str) {
    let utf16_len = body.encode_utf16().count();
    let _ = writeln!(out, "{} {}", tag, utf16_len);
    out.push_str(body);
}

fn flush_pending_update(out: &mut String, pending_update: &mut Option<String>) {
    if let Some(text) = pending_update.take() {
        append_term_record(out, 'U', &text);
    }
}

/// Processes a terminal output chunk in a single pass:
/// splits `\r\n`, `\n`, and standalone `\r` progress updates while stripping ANSI escapes,
/// coalescing consecutive progress updates in the same burst, and returning any incomplete
/// trailing slice as a carry-over `'C'` record unless `flush_final` is true.
pub fn process_terminal_chunk_fast(chunk: &str, flush_final: bool) -> String {
    if chunk.is_empty() {
        return String::new();
    }

    let bytes = chunk.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len.min(65_536) + 64);
    let mut pending_update: Option<String> = None;
    let mut line_start = 0usize;
    let mut i = 0usize;

    while i < len {
        match bytes[i] {
            b'\n' => {
                flush_pending_update(&mut out, &mut pending_update);
                let cleaned = strip_ansi_fast(&chunk[line_start..i]);
                append_term_record(&mut out, 'N', &cleaned);
                i += 1;
                line_start = i;
            }
            b'\r' => {
                if i + 1 < len {
                    if bytes[i + 1] == b'\n' {
                        flush_pending_update(&mut out, &mut pending_update);
                        let cleaned = strip_ansi_fast(&chunk[line_start..i]);
                        append_term_record(&mut out, 'N', &cleaned);
                        i += 2;
                        line_start = i;
                    } else {
                        let cleaned = strip_ansi_fast(&chunk[line_start..i]);
                        if !cleaned.is_empty() {
                            pending_update = Some(cleaned);
                        }
                        i += 1;
                        line_start = i;
                    }
                } else if flush_final {
                    let cleaned = strip_ansi_fast(&chunk[line_start..i]);
                    if !cleaned.is_empty() {
                        pending_update = Some(cleaned);
                    }
                    i += 1;
                    line_start = i;
                } else {
                    // Lone `\r` at exact chunk boundary may precede `\n` in the next read.
                    break;
                }
            }
            _ => {
                i += 1;
            }
        }
    }

    flush_pending_update(&mut out, &mut pending_update);

    let tail = &chunk[line_start..len];
    if !tail.is_empty() {
        if flush_final {
            let cleaned = strip_ansi_fast(tail);
            if !cleaned.is_empty() {
                append_term_record(&mut out, 'N', &cleaned);
            }
        } else if tail.len() > MAX_CARRY_OVER_BYTES {
            if let Some(without_cr) = tail.strip_suffix('\r') {
                let cleaned = strip_ansi_fast(without_cr);
                append_term_record(&mut out, 'N', &cleaned);
                append_term_record(&mut out, 'C', "\r");
            } else {
                let cleaned = strip_ansi_fast(tail);
                append_term_record(&mut out, 'N', &cleaned);
            }
        } else {
            append_term_record(&mut out, 'C', tail);
        }
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn decode(encoded: &str) -> (Vec<(char, String)>, String) {
        let utf16: Vec<u16> = encoded.encode_utf16().collect();
        let mut events = Vec::new();
        let mut carry = String::new();
        let mut cur = 0usize;
        while cur < utf16.len() {
            let nl = utf16[cur..].iter().position(|&u| u == b'\n' as u16).unwrap();
            let header = String::from_utf16(&utf16[cur..cur + nl]).unwrap();
            cur += nl + 1;
            let mut parts = header.split(' ');
            let tag = parts.next().unwrap().chars().next().unwrap();
            let len: usize = parts.next().unwrap().parse().unwrap();
            let body = String::from_utf16(&utf16[cur..cur + len]).unwrap();
            cur += len;
            if tag == 'C' {
                carry = body;
            } else {
                events.push((tag, body));
            }
        }
        (events, carry)
    }

    #[test]
    fn coalesces_progress_updates_and_strips_ansi() {
        let raw = "\x1B[33m10%\r50%\r100% 🚀\r\x1B[32mDone\x1B[0m\r\n";
        let (events, carry) = decode(&process_terminal_chunk_fast(raw, false));
        assert_eq!(carry, "");
        assert_eq!(
            events,
            vec![('U', "100% 🚀".to_string()), ('N', "Done".to_string())]
        );
    }

    #[test]
    fn preserves_split_crlf_and_split_ansi_across_chunks() {
        let (ev1, carry1) = decode(&process_terminal_chunk_fast("line1\r\nwait\r", false));
        assert_eq!(ev1, vec![('N', "line1".to_string())]);
        assert_eq!(carry1, "wait\r");

        let combined2 = format!("{}\n\x1B[3", carry1);
        let (ev2, carry2) = decode(&process_terminal_chunk_fast(&combined2, false));
        assert_eq!(ev2, vec![('N', "wait".to_string())]);
        assert_eq!(carry2, "\x1B[3");

        let combined3 = format!("{}2mPASS\x1B[0m", carry2);
        let (ev3, carry3) = decode(&process_terminal_chunk_fast(&combined3, true));
        assert_eq!(ev3, vec![('N', "PASS".to_string())]);
        assert_eq!(carry3, "");
    }

    #[test]
    fn flushes_trailing_cr_as_update_when_flush_final_is_true() {
        let (ev, carry) = decode(&process_terminal_chunk_fast("99%\r", true));
        assert_eq!(carry, "");
        assert_eq!(ev, vec![('U', "99%".to_string())]);
    }
}
