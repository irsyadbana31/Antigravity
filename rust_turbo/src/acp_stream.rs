use memchr::memchr;
use serde_json::{Map, Value};
use std::fmt::Write as FmtWrite;

/// Stateful byte-buffered JSON-RPC line decoder for persistent `agy acp` stdout streams.
/// Handles split UTF-8 characters and split JSON lines across raw `read()` bursts,
/// coalesces adjacent thought/message deltas, extracts tool metadata natively,
/// and leaves unread pipelined bytes intact after hitting the expected response `id`.
pub struct AcpStreamState {
    buf: Vec<u8>,
}

impl AcpStreamState {
    pub fn new() -> Self {
        Self {
            buf: Vec::with_capacity(65_536),
        }
    }

    pub fn has_pending_lines(&self) -> bool {
        memchr(b'\n', &self.buf).is_some()
    }

    pub fn feed(&mut self, chunk: &[u8], expected_id: i64) -> String {
        if !chunk.is_empty() {
            self.buf.extend_from_slice(chunk);
        }

        let mut out = String::with_capacity(chunk.len().min(65_536) + 128);
        let mut pending_tag: Option<char> = None;
        let mut pending_text = String::new();
        let mut pos = 0usize;
        let mut consumed = 0usize;

        while let Some(rel_nl) = memchr(b'\n', &self.buf[pos..]) {
            let line_end = pos + rel_nl;
            let trimmed = trim_ascii_ws(&self.buf[pos..line_end]);
            pos = line_end + 1;
            consumed = pos;

            if !trimmed.starts_with(b"{") {
                continue;
            }
            let Ok(val) = serde_json::from_slice::<Value>(trimmed) else {
                continue;
            };
            let Some(obj) = val.as_object() else {
                continue;
            };

            if let Some(method) = obj.get("method").and_then(|v| v.as_str()) {
                if method == "session/update" {
                    let Some(upd) = obj
                        .get("params")
                        .and_then(|p| p.get("update"))
                        .and_then(|u| u.as_object())
                    else {
                        continue;
                    };
                    let kind = upd
                        .get("sessionUpdate")
                        .and_then(|v| v.as_str())
                        .unwrap_or("");
                    match kind {
                        "agent_thought_chunk" => {
                            let text = extract_chunk_text(upd);
                            if !text.is_empty() {
                                if pending_tag != Some('T') {
                                    flush_pending(&mut out, &mut pending_tag, &mut pending_text);
                                    pending_tag = Some('T');
                                }
                                pending_text.push_str(text);
                            }
                        }
                        "agent_message_chunk" => {
                            let text = extract_chunk_text(upd);
                            if !text.is_empty() {
                                if pending_tag != Some('M') {
                                    flush_pending(&mut out, &mut pending_tag, &mut pending_text);
                                    pending_tag = Some('M');
                                }
                                pending_text.push_str(text);
                            }
                        }
                        "tool_call" | "tool_call_update" => {
                            flush_pending(&mut out, &mut pending_tag, &mut pending_text);
                            append_tool_record(&mut out, upd);
                        }
                        _ => {}
                    }
                }
                continue;
            }

            if let Some(id) = obj.get("id").and_then(|v| v.as_i64()) {
                if expected_id <= 0 || id == expected_id {
                    flush_pending(&mut out, &mut pending_tag, &mut pending_text);
                    let raw = String::from_utf8_lossy(trimmed);
                    let raw_u16 = raw.encode_utf16().count();
                    let _ = writeln!(out, "R {} {}", id, raw_u16);
                    out.push_str(&raw);
                    break;
                }
            }
        }

        flush_pending(&mut out, &mut pending_tag, &mut pending_text);
        if consumed > 0 {
            self.buf.drain(..consumed);
        }
        if self.buf.is_empty() && self.buf.capacity() > 262_144 {
            self.buf = Vec::with_capacity(65_536);
        }

        out
    }
}

impl Default for AcpStreamState {
    fn default() -> Self {
        Self::new()
    }
}

fn trim_ascii_ws(slice: &[u8]) -> &[u8] {
    let mut start = 0usize;
    let mut end = slice.len();
    while start < end && slice[start].is_ascii_whitespace() {
        start += 1;
    }
    while end > start && slice[end - 1].is_ascii_whitespace() {
        end -= 1;
    }
    &slice[start..end]
}

fn flush_pending(out: &mut String, pending_tag: &mut Option<char>, pending_text: &mut String) {
    if let Some(tag) = pending_tag.take() {
        if !pending_text.is_empty() {
            let len_u16 = pending_text.encode_utf16().count();
            let _ = writeln!(out, "{} {}", tag, len_u16);
            out.push_str(pending_text);
        }
        pending_text.clear();
    }
}

fn extract_chunk_text(upd: &Map<String, Value>) -> &str {
    upd.get("content")
        .and_then(|c| c.get("text"))
        .and_then(|t| t.as_str())
        .unwrap_or("")
}

fn non_blank_str(obj: &Map<String, Value>, key: &str) -> Option<String> {
    match obj.get(key) {
        Some(Value::String(s)) if !s.trim().is_empty() => Some(s.clone()),
        Some(Value::Number(n)) => Some(n.to_string()),
        _ => None,
    }
}

fn extract_tool_output(upd: &Map<String, Value>) -> String {
    for key in ["output", "rawOutput"] {
        if let Some(val) = upd.get(key) {
            match val {
                Value::Null => {}
                Value::String(s) => {
                    if !s.trim().is_empty() {
                        return s.clone();
                    }
                }
                other => {
                    if let Ok(serialized) = serde_json::to_string(other) {
                        if !serialized.trim().is_empty() {
                            return serialized;
                        }
                    }
                }
            }
        }
    }

    let Some(Value::Array(items)) = upd.get("content") else {
        return String::new();
    };
    let mut parts = Vec::new();
    for item in items {
        let Some(obj) = item.as_object() else {
            continue;
        };
        let text = obj
            .get("text")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .or_else(|| {
                obj.get("content")
                    .and_then(|c| c.get("text"))
                    .and_then(|v| v.as_str())
                    .filter(|s| !s.trim().is_empty())
            });
        if let Some(t) = text {
            parts.push(t);
        }
    }
    parts.join("\n")
}

fn append_tool_record(out: &mut String, upd: &Map<String, Value>) {
    let tool_call_id = non_blank_str(upd, "toolCallId")
        .or_else(|| non_blank_str(upd, "id"))
        .unwrap_or_default();
    let tool_name = non_blank_str(upd, "name")
        .or_else(|| non_blank_str(upd, "title"))
        .unwrap_or_else(|| "tool".to_string());
    let status = upd
        .get("status")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    let state = match status.as_str() {
        "completed" | "failed" | "cancelled" | "done" => "DONE",
        _ => "ACTIVE",
    };

    let args_json = ["args", "rawInput", "parameters"]
        .into_iter()
        .find_map(|key| upd.get(key).filter(|v| v.is_object()))
        .and_then(|obj| serde_json::to_string(obj).ok())
        .unwrap_or_default();

    let output_text = extract_tool_output(upd);

    let id_u16 = tool_call_id.encode_utf16().count();
    let name_u16 = tool_name.encode_utf16().count();
    let state_u16 = state.encode_utf16().count();
    let args_u16 = args_json.encode_utf16().count();
    let out_u16 = output_text.encode_utf16().count();

    let _ = writeln!(
        out,
        "C {} {} {} {} {}",
        id_u16, name_u16, state_u16, args_u16, out_u16
    );
    out.push_str(&tool_call_id);
    out.push_str(&tool_name);
    out.push_str(state);
    out.push_str(&args_json);
    out.push_str(&output_text);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[derive(Debug, PartialEq)]
    enum DecodedEvent {
        Thought(String),
        Message(String),
        Tool {
            id: String,
            name: String,
            state: String,
            args: String,
            output: String,
        },
        Response(i64, String),
    }

    fn decode(encoded: &str) -> Vec<DecodedEvent> {
        let utf16: Vec<u16> = encoded.encode_utf16().collect();
        let mut out = Vec::new();
        let mut cur = 0usize;
        while cur < utf16.len() {
            let nl = utf16[cur..].iter().position(|&u| u == b'\n' as u16).unwrap();
            let header = String::from_utf16(&utf16[cur..cur + nl]).unwrap();
            cur += nl + 1;
            let mut parts = header.split(' ');
            let tag = parts.next().unwrap();
            match tag {
                "T" => {
                    let len: usize = parts.next().unwrap().parse().unwrap();
                    let body = String::from_utf16(&utf16[cur..cur + len]).unwrap();
                    cur += len;
                    out.push(DecodedEvent::Thought(body));
                }
                "M" => {
                    let len: usize = parts.next().unwrap().parse().unwrap();
                    let body = String::from_utf16(&utf16[cur..cur + len]).unwrap();
                    cur += len;
                    out.push(DecodedEvent::Message(body));
                }
                "C" => {
                    let id_len: usize = parts.next().unwrap().parse().unwrap();
                    let name_len: usize = parts.next().unwrap().parse().unwrap();
                    let state_len: usize = parts.next().unwrap().parse().unwrap();
                    let args_len: usize = parts.next().unwrap().parse().unwrap();
                    let out_len: usize = parts.next().unwrap().parse().unwrap();
                    let id = String::from_utf16(&utf16[cur..cur + id_len]).unwrap();
                    cur += id_len;
                    let name = String::from_utf16(&utf16[cur..cur + name_len]).unwrap();
                    cur += name_len;
                    let state = String::from_utf16(&utf16[cur..cur + state_len]).unwrap();
                    cur += state_len;
                    let args = String::from_utf16(&utf16[cur..cur + args_len]).unwrap();
                    cur += args_len;
                    let output = String::from_utf16(&utf16[cur..cur + out_len]).unwrap();
                    cur += out_len;
                    out.push(DecodedEvent::Tool {
                        id,
                        name,
                        state,
                        args,
                        output,
                    });
                }
                "R" => {
                    let id: i64 = parts.next().unwrap().parse().unwrap();
                    let len: usize = parts.next().unwrap().parse().unwrap();
                    let raw = String::from_utf16(&utf16[cur..cur + len]).unwrap();
                    cur += len;
                    out.push(DecodedEvent::Response(id, raw));
                }
                other => panic!("unexpected tag {}", other),
            }
        }
        out
    }

    #[test]
    fn coalesces_split_utf8_chunks_extracts_tools_and_keeps_pipelined_response() {
        let mut st = AcpStreamState::new();
        let stream = concat!(
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_thought_chunk","content":{"text":"pikir 🚀"}}}}"#, "\n",
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_thought_chunk","content":{"text":" lagi"}}}}"#, "\n",
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"tool_call","toolCallId":"tc-1","title":"run_command","status":"in_progress","rawInput":{"CommandLine":"ls"},"content":[{"content":{"text":"running"}}]}}}"#, "\n",
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"tool_call_update","id":"tc-1","name":"run_command","status":"completed","rawOutput":"ok"}}}"#, "\n",
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"siap "}}}}"#, "\n",
            r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"pak!"}}}}"#, "\n",
            r#"{"jsonrpc":"2.0","id":1,"result":{"wrong":true}}"#, "\n",
            r#"{"jsonrpc":"2.0","id":7,"result":{"stopReason":"end_turn"}}"#, "\n",
            r#"{"jsonrpc":"2.0","id":8,"result":{"next":true}}"#, "\n",
        );

        let bytes = stream.as_bytes();
        // Split right inside the 4-byte UTF-8 emoji '🚀'
        let split_at = bytes
            .windows(4)
            .position(|w| w == "🚀".as_bytes())
            .unwrap()
            + 2;

        let part1 = decode(&st.feed(&bytes[..split_at], 7));
        assert!(part1.is_empty());

        let part2 = decode(&st.feed(&bytes[split_at..], 7));
        assert_eq!(
            part2,
            vec![
                DecodedEvent::Thought("pikir 🚀 lagi".to_string()),
                DecodedEvent::Tool {
                    id: "tc-1".to_string(),
                    name: "run_command".to_string(),
                    state: "ACTIVE".to_string(),
                    args: r#"{"CommandLine":"ls"}"#.to_string(),
                    output: "running".to_string(),
                },
                DecodedEvent::Tool {
                    id: "tc-1".to_string(),
                    name: "run_command".to_string(),
                    state: "DONE".to_string(),
                    args: "".to_string(),
                    output: "ok".to_string(),
                },
                DecodedEvent::Message("siap pak!".to_string()),
                DecodedEvent::Response(
                    7,
                    r#"{"jsonrpc":"2.0","id":7,"result":{"stopReason":"end_turn"}}"#.to_string()
                ),
            ]
        );
        assert!(st.has_pending_lines());

        let part3 = decode(&st.feed(&[], 8));
        assert_eq!(
            part3,
            vec![DecodedEvent::Response(
                8,
                r#"{"jsonrpc":"2.0","id":8,"result":{"next":true}}"#.to_string()
            )]
        );
        assert!(!st.has_pending_lines());
    }
}
