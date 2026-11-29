use serde_json::{json, Map, Value};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};

/// Fast ISO-8601 UTC timestamp parser (`YYYY-MM-DDTHH:MM:SS[.frac]Z`) -> epoch milliseconds.
/// Returns `0` on invalid or empty strings, matching `TranscriptTurnParser.parseIsoTimestamp`.
pub fn parse_iso_timestamp_ms(iso: &str) -> i64 {
    let s = iso.trim();
    if s.len() < 20 {
        return 0;
    }
    let bytes = s.as_bytes();
    if bytes[4] != b'-' || bytes[7] != b'-' || (bytes[10] != b'T' && bytes[10] != b' ') {
        return 0;
    }
    if bytes[13] != b':' || bytes[16] != b':' {
        return 0;
    }

    let year: i64 = match s[0..4].parse() {
        Ok(v) => v,
        Err(_) => return 0,
    };
    let month: i64 = match s[5..7].parse() {
        Ok(v) if (1..=12).contains(&v) => v,
        _ => return 0,
    };
    let day: i64 = match s[8..10].parse() {
        Ok(v) if (1..=31).contains(&v) => v,
        _ => return 0,
    };
    let hour: i64 = match s[11..13].parse() {
        Ok(v) if v < 24 => v,
        _ => return 0,
    };
    let min: i64 = match s[14..16].parse() {
        Ok(v) if v < 60 => v,
        _ => return 0,
    };
    let sec: i64 = match s[17..19].parse() {
        Ok(v) if v <= 60 => v,
        _ => return 0,
    };

    // Parse optional fractional seconds and timezone ('Z' or '+HH:MM'/'-HH:MM')
    let rest = &s[19..];
    let mut millis: i64 = 0;
    let tz_part = if let Some(after_dot) = rest.strip_prefix('.') {
        let frac_end = after_dot
            .find(|c: char| !c.is_ascii_digit())
            .unwrap_or(after_dot.len());
        let frac = &after_dot[..frac_end];
        if !frac.is_empty() {
            let mut m = 0i64;
            let mut scale = 100i64;
            for b in frac.bytes().take(3) {
                m += ((b - b'0') as i64) * scale;
                scale /= 10;
            }
            millis = m;
        }
        &after_dot[frac_end..]
    } else {
        rest
    };

    let tz_offset_sec: i64 = if tz_part == "Z" || tz_part == "z" {
        0
    } else if tz_part.len() == 6
        && (tz_part.starts_with('+') || tz_part.starts_with('-'))
        && tz_part.as_bytes()[3] == b':'
    {
        let sign = if tz_part.starts_with('+') { 1i64 } else { -1i64 };
        let tzh: i64 = match tz_part[1..3].parse() {
            Ok(v) => v,
            Err(_) => return 0,
        };
        let tzm: i64 = match tz_part[4..6].parse() {
            Ok(v) => v,
            Err(_) => return 0,
        };
        sign * (tzh * 3600 + tzm * 60)
    } else {
        return 0;
    };

    // Howard Hinnant's civil_from_days inverse: days since 1970-01-01
    let y = if month <= 2 { year - 1 } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if month > 2 { month - 3 } else { month + 9 };
    let doy = (153 * mp + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    let days = era * 146097 + doe - 719468;

    let total_sec = days * 86400 + hour * 3600 + min * 60 + sec - tz_offset_sec;
    total_sec * 1000 + millis
}

fn trim_quotes(s: &str) -> &str {
    let s = s.trim();
    let s = s
        .strip_prefix('"')
        .and_then(|v| v.strip_suffix('"'))
        .unwrap_or(s);
    s.strip_prefix('\'')
        .and_then(|v| v.strip_suffix('\''))
        .unwrap_or(s)
}

fn opt_str<'a>(map: &'a Map<String, Value>, key: &str) -> &'a str {
    map.get(key).and_then(|v| v.as_str()).unwrap_or("")
}

fn opt_i64(map: &Map<String, Value>, key: &str, default: i64) -> i64 {
    map.get(key).and_then(|v| v.as_i64()).unwrap_or(default)
}

fn extract_path_from_params(params: Option<&Map<String, Value>>) -> String {
    let Some(map) = params else {
        return String::new();
    };
    const KNOWN_KEYS: &[&str] = &[
        "AbsolutePath",
        "absolute_path",
        "Path",
        "path",
        "TargetFile",
        "target_file",
        "File",
        "file",
        "FilePath",
        "filePath",
        "filepath",
        "target",
        "uri",
        "location",
    ];
    for k in KNOWN_KEYS {
        let v = trim_quotes(opt_str(map, k));
        if !v.is_empty() {
            return v.to_string();
        }
    }
    for (_, val) in map {
        if let Some(raw) = val.as_str() {
            let v = trim_quotes(raw);
            if !v.is_empty()
                && (v.contains('/') || v.contains('.'))
                && !v.contains('\n')
                && v.len() < 250
            {
                return v.to_string();
            }
        }
    }
    String::new()
}

fn extract_file_name(path: &str, fallback: &str) -> String {
    let clean = trim_quotes(path);
    if clean.is_empty() {
        return fallback.to_string();
    }
    let name = clean.rsplit('/').next().unwrap_or("");
    if name.trim().is_empty() {
        fallback.to_string()
    } else {
        name.to_string()
    }
}

fn read_tail_lines(path: &str, max_tail_bytes: usize) -> std::io::Result<Vec<String>> {
    let mut file = File::open(path)?;
    let len = file.metadata()?.len();
    let mut dropped_first = false;
    let mut buf = Vec::new();
    if max_tail_bytes > 0 && len > max_tail_bytes as u64 {
        file.seek(SeekFrom::Start(len - max_tail_bytes as u64))?;
        buf.reserve(max_tail_bytes);
        file.read_to_end(&mut buf)?;
        dropped_first = true;
    } else {
        buf.reserve(len as usize);
        file.read_to_end(&mut buf)?;
    }
    let text = String::from_utf8_lossy(&buf);
    let mut lines: Vec<String> = text.lines().map(|l| l.to_string()).collect();
    if dropped_first && lines.len() > 1 {
        lines.remove(0);
    }
    Ok(lines)
}

struct ParsedLine {
    obj: Map<String, Value>,
    ts_ms: i64,
}

fn pre_parse_lines(lines: &[String]) -> Vec<Option<ParsedLine>> {
    lines
        .iter()
        .map(|l| {
            if l.trim().is_empty() {
                return None;
            }
            let val: Value = serde_json::from_str(l).ok()?;
            let obj = val.as_object()?.clone();
            let ts_ms = parse_iso_timestamp_ms(opt_str(&obj, "created_at"));
            Some(ParsedLine { obj, ts_ms })
        })
        .collect()
}

fn compute_next_step_duration_sec(
    parsed: &[Option<ParsedLine>],
    current_index: usize,
    curr_ts_ms: i64,
) -> Option<i64> {
    if curr_ts_ms <= 0 {
        return None;
    }
    for entry in &parsed[(current_index + 1)..] {
        let Some(next) = entry else { continue };
        if next.ts_ms > curr_ts_ms {
            let diff = (next.ts_ms - curr_ts_ms) / 1000;
            return if (1..=600).contains(&diff) {
                Some(diff)
            } else {
                None
            };
        }
    }
    None
}

fn next_generic_content(parsed: &[Option<ParsedLine>], i: usize) -> Option<String> {
    let next = parsed.get(i + 1)?.as_ref()?;
    if opt_str(&next.obj, "type") == "GENERIC" {
        let c = opt_str(&next.obj, "content");
        if c.trim().is_empty() {
            None
        } else {
            Some(c.to_string())
        }
    } else {
        None
    }
}

fn build_tool_step(
    i: usize,
    t: usize,
    tc: &Map<String, Value>,
    next_generic: Option<&str>,
    include_detail_on_file_ops: bool,
    subagent_default_title: &str,
) -> Value {
    let raw_name = opt_str(tc, "name");
    let tool_name = raw_name.rsplit(':').next().unwrap_or(raw_name);
    let args = tc
        .get("args")
        .or_else(|| tc.get("parameters"))
        .or_else(|| tc.get("arguments"))
        .and_then(|v| v.as_object());

    let id = format!("step_{}_tool_{}", i, t);

    match tool_name {
        "read_file" | "view_file" => {
            let path = extract_path_from_params(args);
            let file_name = extract_file_name(&path, "file");
            let start = args.map(|a| opt_i64(a, "StartLine", -1)).unwrap_or(-1);
            let end = args.map(|a| opt_i64(a, "EndLine", -1)).unwrap_or(-1);
            let lines_str = if start > 0 && end >= start {
                Some(format!("#L{}-{}", start, end))
            } else if start > 0 {
                Some(format!("#L{}", start))
            } else {
                None
            };
            json!({
                "id": id,
                "kind": "ANALYZED",
                "title": file_name,
                "filePath": if path.is_empty() { Value::Null } else { Value::String(path) },
                "lines": lines_str,
                "detail": if include_detail_on_file_ops { next_generic } else { None },
            })
        }
        "write_to_file" | "replace_file_content" => {
            let path = extract_path_from_params(args);
            let file_name = extract_file_name(&path, "file");
            let target = args.map(|a| opt_str(a, "TargetContent")).unwrap_or("");
            let replacement = args
                .map(|a| {
                    let r = opt_str(a, "ReplacementContent");
                    if !r.is_empty() {
                        r
                    } else {
                        opt_str(a, "CodeContent")
                    }
                })
                .unwrap_or("");
            let del_count = if !target.trim().is_empty() {
                target.bytes().filter(|&b| b == b'\n').count() + 1
            } else {
                0
            };
            let add_count = if !replacement.trim().is_empty() {
                replacement.bytes().filter(|&b| b == b'\n').count() + 1
            } else {
                1
            };
            json!({
                "id": id,
                "kind": "EDITED",
                "title": file_name,
                "filePath": if path.is_empty() { Value::Null } else { Value::String(path) },
                "diff": format!("+{} -{}", add_count, del_count),
                "detail": if include_detail_on_file_ops { next_generic } else { None },
            })
        }
        "run_command" => {
            let action = args
                .map(|a| trim_quotes(opt_str(a, "toolAction")))
                .unwrap_or("");
            let summary = args
                .map(|a| trim_quotes(opt_str(a, "toolSummary")))
                .unwrap_or("");
            let cmd = args
                .map(|a| trim_quotes(opt_str(a, "CommandLine")))
                .unwrap_or("");
            let title = if !action.is_empty() {
                action
            } else if !summary.is_empty() {
                summary
            } else if !cmd.is_empty() {
                cmd
            } else {
                "Command"
            };
            json!({
                "id": id,
                "kind": "COMMAND",
                "title": title,
                "detail": next_generic,
            })
        }
        "schedule" if !include_detail_on_file_ops => {
            let dur = args.map(|a| opt_i64(a, "DurationSeconds", 0)).unwrap_or(0);
            let title = if dur > 0 {
                format!("schedule ({}s)", dur)
            } else {
                "schedule task".to_string()
            };
            json!({
                "id": id,
                "kind": "COMMAND",
                "title": title,
            })
        }
        "search_web" if !include_detail_on_file_ops => {
            let q = args
                .map(|a| {
                    let raw = opt_str(a, "query").trim();
                    raw.strip_prefix('"')
                        .and_then(|v| v.strip_suffix('"'))
                        .unwrap_or(raw)
                })
                .unwrap_or("");
            json!({
                "id": id,
                "kind": "SEARCH",
                "title": if q.is_empty() { "web" } else { q },
            })
        }
        "invoke_subagent" if include_detail_on_file_ops => {
            let role = args
                .and_then(|a| a.get("Subagents"))
                .and_then(|v| v.as_array())
                .and_then(|arr| arr.first())
                .and_then(|v| v.as_object())
                .map(|o| opt_str(o, "Role"))
                .filter(|s| !s.is_empty())
                .or_else(|| args.map(|a| opt_str(a, "Role")).filter(|s| !s.is_empty()))
                .unwrap_or(subagent_default_title);
            json!({
                "id": id,
                "kind": "WORKING",
                "title": role,
                "detail": next_generic,
            })
        }
        _ => json!({
            "id": id,
            "kind": "COMMAND",
            "title": tool_name.replace('_', " "),
            "detail": next_generic,
        }),
    }
}

/// Parses the latest turn (from the last `USER_INPUT` onward) in `transcript.jsonl`.
/// Returns a JSON string `{ "thinking": ..., "assistantResponse": ..., "steps": [...] }`.
pub fn parse_transcript_turn_file(path: &str, max_tail_bytes: usize) -> String {
    let raw_lines = match read_tail_lines(path, max_tail_bytes) {
        Ok(l) => l,
        Err(_) => return "{}".to_string(),
    };
    let mut last_user_idx: Option<usize> = None;
    for (idx, l) in raw_lines.iter().enumerate() {
        if l.contains("\"USER_INPUT\"") {
            if let Ok(val) = serde_json::from_str::<Value>(l) {
                if val.get("type").and_then(|v| v.as_str()) == Some("USER_INPUT") {
                    last_user_idx = Some(idx);
                }
            }
        }
    }
    let slice = match last_user_idx {
        Some(idx) => &raw_lines[idx..],
        None => &raw_lines[..],
    };
    let turn_lines: Vec<String> = slice
        .iter()
        .filter(|l| !l.trim().is_empty())
        .cloned()
        .collect();
    if turn_lines.is_empty() {
        return "{}".to_string();
    }

    let parsed = pre_parse_lines(&turn_lines);
    let mut steps: Vec<Value> = Vec::new();
    let mut thoughts: Vec<String> = Vec::new();
    let mut assistant_response: Option<String> = None;
    let mut prev_ts_ms = 0i64;

    for (i, entry) in parsed.iter().enumerate() {
        let Some(line) = entry else { continue };
        let ltype = opt_str(&line.obj, "type");
        let curr_ts_ms = line.ts_ms;

        if ltype == "PLANNER_RESPONSE" {
            let content = opt_str(&line.obj, "content").trim();
            if !content.is_empty() {
                assistant_response = Some(content.to_string());
            }

            let thinking = opt_str(&line.obj, "thinking").trim();
            if !thinking.is_empty() {
                if !thoughts.iter().any(|t| t == thinking) {
                    thoughts.push(thinking.to_string());
                }
                let duration_sec = compute_next_step_duration_sec(&parsed, i, curr_ts_ms).or_else(
                    || {
                        if prev_ts_ms > 0 && curr_ts_ms > prev_ts_ms {
                            Some(((curr_ts_ms - prev_ts_ms) / 1000).clamp(1, 600))
                        } else {
                            None
                        }
                    },
                );
                steps.push(json!({
                    "id": format!("step_{}_thought", i),
                    "kind": "THOUGHT",
                    "title": "Thought",
                    "detail": thinking,
                    "durationSeconds": duration_sec,
                }));
            }

            if let Some(tool_calls) = line.obj.get("tool_calls").and_then(|v| v.as_array()) {
                let next_gen = next_generic_content(&parsed, i);
                for (t, tc_val) in tool_calls.iter().enumerate() {
                    let Some(tc) = tc_val.as_object() else {
                        continue;
                    };
                    steps.push(build_tool_step(
                        i,
                        t,
                        tc,
                        next_gen.as_deref(),
                        false,
                        "Subagent",
                    ));
                }
            }
        }
        if curr_ts_ms > 0 {
            prev_ts_ms = curr_ts_ms;
        }
    }

    let thinking_joined = if thoughts.is_empty() {
        Value::Null
    } else {
        Value::String(thoughts.join("\n\n"))
    };
    json!({
        "thinking": thinking_joined,
        "assistantResponse": assistant_response,
        "steps": steps,
    })
    .to_string()
}

/// Parses an entire `transcript.jsonl` into a JSON array of messages matching
/// `TranscriptTurnParser.parseTranscriptToMessages`.
pub fn parse_transcript_messages_file(
    path: &str,
    thought_title: &str,
    subagent_default_title: &str,
) -> String {
    let raw_lines = match read_tail_lines(path, 0) {
        Ok(l) => l,
        Err(_) => return "[]".to_string(),
    };
    let lines: Vec<String> = raw_lines
        .into_iter()
        .filter(|l| !l.trim().is_empty())
        .collect();
    if lines.is_empty() {
        return "[]".to_string();
    }

    let parsed = pre_parse_lines(&lines);
    let mut messages: Vec<Value> = Vec::new();
    let mut cur_steps: Vec<Value> = Vec::new();
    let mut cur_thinking = String::new();
    let mut cur_response: Option<String> = None;
    let mut cur_ts: i64 = 0;

    let flush_assistant = |messages: &mut Vec<Value>,
                           cur_steps: &mut Vec<Value>,
                           cur_thinking: &mut String,
                           cur_response: &mut Option<String>,
                           cur_ts: &mut i64| {
        if !cur_steps.is_empty()
            || !cur_thinking.is_empty()
            || cur_response
                .as_deref()
                .map(|s| !s.trim().is_empty())
                .unwrap_or(false)
        {
            let final_thinking = if !cur_thinking.is_empty() {
                Some(cur_thinking.trim().to_string())
            } else {
                None
            };
            let resp = cur_response.take().unwrap_or_default();
            messages.push(json!({
                "role": "ASSISTANT",
                "content": resp,
                "timestamp": *cur_ts,
                "thinking": final_thinking,
                "steps": std::mem::take(cur_steps),
            }));
            cur_thinking.clear();
            *cur_ts = 0;
        }
    };

    for (i, entry) in parsed.iter().enumerate() {
        let Some(line) = entry else { continue };
        let ltype = opt_str(&line.obj, "type");
        let ts = line.ts_ms;

        if ltype == "USER_INPUT" {
            flush_assistant(
                &mut messages,
                &mut cur_steps,
                &mut cur_thinking,
                &mut cur_response,
                &mut cur_ts,
            );
            let text = opt_str(&line.obj, "content").trim();
            if !text.is_empty() {
                messages.push(json!({
                    "role": "USER",
                    "content": text,
                    "timestamp": ts,
                }));
            }
        } else if ltype == "SYSTEM_MESSAGE" {
            flush_assistant(
                &mut messages,
                &mut cur_steps,
                &mut cur_thinking,
                &mut cur_response,
                &mut cur_ts,
            );
            let mut content = opt_str(&line.obj, "content").trim();
            if let Some(after) = content.split_once("<SYSTEM_MESSAGE>").map(|(_, r)| r) {
                content = after
                    .split_once("</SYSTEM_MESSAGE>")
                    .map(|(l, _)| l)
                    .unwrap_or(after)
                    .trim();
            }
            if let Some((_, after)) = content.split_once("content=") {
                content = after.trim();
            }
            if !content.is_empty() {
                messages.push(json!({
                    "role": "USER",
                    "content": content,
                    "timestamp": ts,
                }));
            }
        } else if ltype == "PLANNER_RESPONSE" {
            if cur_ts == 0 && ts > 0 {
                cur_ts = ts;
            }
            let text = opt_str(&line.obj, "content").trim();
            if !text.is_empty() {
                cur_response = Some(text.to_string());
            }
            let thinking = opt_str(&line.obj, "thinking").trim();
            if !thinking.is_empty() {
                if !cur_thinking.is_empty() {
                    cur_thinking.push_str("\n\n");
                }
                cur_thinking.push_str(thinking);
                let duration_sec = compute_next_step_duration_sec(&parsed, i, ts);
                cur_steps.push(json!({
                    "id": format!("step_{}_thought", i),
                    "kind": "THOUGHT",
                    "title": thought_title,
                    "detail": thinking,
                    "durationSeconds": duration_sec,
                }));
            }
            if let Some(tool_calls) = line.obj.get("tool_calls").and_then(|v| v.as_array()) {
                let next_gen = next_generic_content(&parsed, i);
                for (t, tc_val) in tool_calls.iter().enumerate() {
                    let Some(tc) = tc_val.as_object() else {
                        continue;
                    };
                    cur_steps.push(build_tool_step(
                        i,
                        t,
                        tc,
                        next_gen.as_deref(),
                        true,
                        subagent_default_title,
                    ));
                }
            }
        }
    }

    flush_assistant(
        &mut messages,
        &mut cur_steps,
        &mut cur_thinking,
        &mut cur_response,
        &mut cur_ts,
    );

    Value::Array(messages).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn parses_iso_timestamps_accurately() {
        assert_eq!(
            parse_iso_timestamp_ms("1970-01-01T00:00:00Z"),
            0
        );
        assert_eq!(
            parse_iso_timestamp_ms("2026-11-29T06:00:00.500Z"),
            1795932000500
        );
        assert_eq!(parse_iso_timestamp_ms("invalid"), 0);
    }

    #[test]
    fn parses_transcript_turn_and_messages_with_durations() {
        let dir = std::env::temp_dir().join("agy_transcript_test");
        let _ = std::fs::create_dir_all(&dir);
        let file_path = dir.join("sample_transcript.jsonl");
        let mut f = File::create(&file_path).unwrap();
        writeln!(
            f,
            r#"{{"type":"USER_INPUT","created_at":"2026-11-29T06:00:00Z","content":"hi"}}"#
        )
        .unwrap();
        writeln!(
            f,
            r#"{{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:01Z","thinking":"checking file","tool_calls":[{{"name":"default_api:read_file","args":{{"Path":"/tmp/a.kt","StartLine":10,"EndLine":20}}}}]}}"#
        )
        .unwrap();
        writeln!(
            f,
            r#"{{"type":"GENERIC","created_at":"2026-11-29T06:00:06Z","content":"file body"}}"#
        )
        .unwrap();
        writeln!(
            f,
            r#"{{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:07Z","content":"Done!"}}"#
        )
        .unwrap();
        drop(f);

        let turn_json: Value = serde_json::from_str(&parse_transcript_turn_file(
            file_path.to_str().unwrap(),
            512 * 1024,
        ))
        .unwrap();
        assert_eq!(turn_json["thinking"], "checking file");
        assert_eq!(turn_json["assistantResponse"], "Done!");
        let steps = turn_json["steps"].as_array().unwrap();
        assert_eq!(steps.len(), 2);
        assert_eq!(steps[0]["kind"], "THOUGHT");
        assert_eq!(steps[0]["durationSeconds"], 5);
        assert_eq!(steps[1]["kind"], "ANALYZED");
        assert_eq!(steps[1]["title"], "a.kt");
        assert_eq!(steps[1]["lines"], "#L10-20");

        let msgs: Value = serde_json::from_str(&parse_transcript_messages_file(
            file_path.to_str().unwrap(),
            "Thought process",
            "Subagent",
        ))
        .unwrap();
        let arr = msgs.as_array().unwrap();
        assert_eq!(arr.len(), 2);
        assert_eq!(arr[0]["role"], "USER");
        assert_eq!(arr[0]["content"], "hi");
        assert_eq!(arr[1]["role"], "ASSISTANT");
        assert_eq!(arr[1]["content"], "Done!");
        assert_eq!(arr[1]["steps"][0]["title"], "Thought process");
        assert_eq!(arr[1]["steps"][1]["detail"], "file body");

        let _ = std::fs::remove_dir_all(&dir);
    }
}
