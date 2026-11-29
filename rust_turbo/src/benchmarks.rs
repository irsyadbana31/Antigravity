#[cfg(test)]
mod tests {
    use crate::{acp_stream, inline_markdown, syntax_highlight, transcript_parser};
    use std::io::Write;
    use std::time::Instant;

    #[test]
    fn benchmark_rust_turbo_hot_paths() {
        // 1. 10,000 ACP NDJSON lines
        let mut acp_payload = String::with_capacity(1_200_000);
        for i in 0..9_999 {
            acp_payload.push_str(
                r#"{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"chunk "}}}}"#,
            );
            acp_payload.push('\n');
            let _ = i;
        }
        acp_payload.push_str(r#"{"jsonrpc":"2.0","id":1,"result":{"stopReason":"end_turn"}}"#);
        acp_payload.push('\n');

        let t0 = Instant::now();
        let mut decoder = acp_stream::AcpStreamState::new();
        let encoded = decoder.feed(acp_payload.as_bytes(), 1);
        let acp_ms = t0.elapsed().as_secs_f64() * 1000.0;
        assert!(!encoded.is_empty());

        // 2. 64 KB Kotlin source code syntax highlight
        let mut big_kt = String::with_capacity(65_536);
        while big_kt.len() < 64_000 {
            big_kt.push_str(
                "@Composable\nfun renderItem(idx: Int) {\n    val msg = \"hello 🚀\" // comment\n    if (idx > 42) return\n}\n",
            );
        }
        let t1 = Instant::now();
        let spans = syntax_highlight::highlight_code(&big_kt, "kt");
        let hl_ms = t1.elapsed().as_secs_f64() * 1000.0;
        assert!(spans.len() > 1000);

        // 3. Large Inline Markdown (~32 KB)
        let mut big_inline = String::with_capacity(33_000);
        while big_inline.len() < 32_000 {
            big_inline.push_str(
                "Paragraph with **bold**, *italic*, `inline_code`, ~~strike~~, and [link](https://example.com/a). ",
            );
        }
        let t2 = Instant::now();
        let inline_enc = inline_markdown::parse_inline_markdown_encoded(&big_inline);
        let inline_ms = t2.elapsed().as_secs_f64() * 1000.0;
        assert!(inline_enc.len() > 10_000);

        // 4. 2,000-line transcript.jsonl full parse
        let dir = std::env::temp_dir().join("agy_bench_transcript");
        let _ = std::fs::create_dir_all(&dir);
        let file_path = dir.join("bench.jsonl");
        {
            let mut f = std::fs::File::create(&file_path).unwrap();
            for i in 0..500 {
                writeln!(
                    f,
                    r#"{{"type":"USER_INPUT","created_at":"2026-11-29T06:00:00Z","content":"prompt {}"}}"#,
                    i
                )
                .unwrap();
                writeln!(
                    f,
                    r#"{{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:01Z","thinking":"step {}","tool_calls":[{{"name":"read_file","args":{{"Path":"/tmp/f{}.kt","StartLine":1,"EndLine":50}}}}]}}"#,
                    i, i
                )
                .unwrap();
                writeln!(
                    f,
                    r#"{{"type":"GENERIC","created_at":"2026-11-29T06:00:03Z","content":"ok"}}"#
                )
                .unwrap();
                writeln!(
                    f,
                    r#"{{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:04Z","content":"answer {}"}}"#,
                    i
                )
                .unwrap();
            }
        }
        let t3 = Instant::now();
        let msgs_json = transcript_parser::parse_transcript_messages_file(
            file_path.to_str().unwrap(),
            "Thought process",
            "Subagent",
        );
        let transcript_ms = t3.elapsed().as_secs_f64() * 1000.0;
        let _ = std::fs::remove_dir_all(&dir);
        assert!(msgs_json.len() > 50_000);

        println!(
            "[RUST_TURBO_BENCH] acp_10k={:.2}ms | syntax_64kb={:.2}ms | inline_md_32kb={:.2}ms | transcript_2k={:.2}ms",
            acp_ms, hl_ms, inline_ms, transcript_ms
        );
    }
}
