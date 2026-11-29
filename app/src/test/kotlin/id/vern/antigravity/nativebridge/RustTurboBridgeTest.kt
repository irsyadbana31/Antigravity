package id.vern.antigravity.nativebridge

import id.vern.antigravity.ui.components.MarkdownElement
import id.vern.antigravity.ui.components.parseMarkdown
import id.vern.antigravity.util.FileResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class RustTurboBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun computeTopologyFromFreqs_selectsAllNonLittleCoresOnTriClusterDimensity() {
        // Real Infinix GT 30 Pro (Dimensity 8350 Ultimate): 4x A510 (2.2G) + 3x A715 (3.2G) + 1x Prime (3.35G)
        val freqs = listOf(
            0 to 2_200_000L,
            1 to 2_200_000L,
            2 to 2_200_000L,
            3 to 2_200_000L,
            4 to 3_200_000L,
            5 to 3_200_000L,
            6 to 3_200_000L,
            7 to 3_350_000L
        )
        val topo = RustTurboBridge.computeTopologyFromFreqs(freqs)
        assertTrue(topo.hasBigCluster)
        assertEquals(0xFFL, topo.allCoresMask)
        assertEquals(0xF0L, topo.bigCoresMask) // Must select ALL 4 A715 cores (4-7), NOT just cpu7!
        assertEquals(listOf(4, 5, 6, 7), topo.bigCoreIds)
        assertEquals("CPU 4-7 (4/8 · 2.20–3.35 GHz)", topo.formatClusterSummary())
    }

    @Test
    fun computeTopologyFromFreqs_handlesHomogeneousSmpGracefully() {
        val smp = listOf(0 to 2_000_000L, 1 to 2_000_000L, 2 to 2_000_000L, 3 to 2_000_000L)
        val topo = RustTurboBridge.computeTopologyFromFreqs(smp)
        assertFalse(topo.hasBigCluster)
        assertEquals(0x0FL, topo.allCoresMask)
        assertEquals(0L, topo.bigCoresMask)
        assertEquals("SMP (4 cores)", topo.formatClusterSummary())
    }

    @Test
    fun parseCpuTopologyString_roundTripsNativeFormat() {
        val raw = "all_mask=ff;big_mask=f0;min_khz=2200000;max_khz=3350000;big_cores=4,5,6,7;total_cpus=8"
        val topo = RustTurboBridge.parseCpuTopologyString(raw)
        assertEquals(0xFFL, topo.allCoresMask)
        assertEquals(0xF0L, topo.bigCoresMask)
        assertEquals(listOf(4, 5, 6, 7), topo.bigCoreIds)
        assertEquals(8, topo.totalCpus)
    }

    @Test
    fun decodeAcpBatchRecords_decodesUnicodeMultilineToolAndResponseRecords() {
        val thought = "analisa 🚀\nbaris 2"
        val msg = "selesai"
        val encoded = buildString {
            append("T 0 ${thought.length}\n").append(thought)
            append("M 1 ${msg.length}\n").append(msg)
            append("C 2 0\n")
            append("R 4 2\n42")
        }
        val decoded = RustTurboBridge.decodeAcpBatchRecords(encoded)
        assertNotNull(decoded)
        assertEquals(
            listOf(
                NativeAcpBatchRecord('T', 0, thought),
                NativeAcpBatchRecord('M', 1, msg),
                NativeAcpBatchRecord('C', 2, ""),
                NativeAcpBatchRecord('R', 4, "42")
            ),
            decoded
        )
    }

    @Test
    fun decodeAcpBatchRecords_rejectsCorruptFraming() {
        assertNull(RustTurboBridge.decodeAcpBatchRecords("T 0 99\nshort"))
        assertNull(RustTurboBridge.decodeAcpBatchRecords("BADHEADER"))
    }

    @Test
    fun parseProcessStatsString_parsesNativeProcSummary() {
        val raw = """
            pid=12345
            name=agy
            state=S (sleeping)
            rss_kb=94208
            threads=18
            cpus_allowed=4-7
            affinity_mask=f0
        """.trimIndent()
        val stats = RustTurboBridge.parseProcessStatsString(raw)
        assertNotNull(stats)
        assertEquals(12345, stats!!.pid)
        assertEquals("agy", stats.name)
        assertEquals(94208L, stats.rssKb)
        assertEquals(18, stats.threads)
        assertEquals("4-7", stats.cpusAllowedList)
        assertEquals(0xF0L, stats.affinityMask)
    }

    @Test
    fun markdownRecordDecoder_matchesKotlinParserGoldenCorpus() {
        // Golden corpus covering headings, streaming partial headings, tables with escapes & emoji,
        // task lists, bullets, numbered lists, quotes, dividers, code blocks, and paragraphs.
        val corpus = """
            ### Ringkasan Utama

            Paragraf pertama #tag dan ###bukan heading

            | Kolom | Rata | Nilai |
            | :--- | :---: | ---: |
            | a \| b | ok 🚀 | 100 |

            - [ ] Belum selesai
            * [x] Sudah selesai 🚀
            - Bullet biasa
            1. Langkah satu

            > Baris kutipan satu
            > Baris kutipan dua

            ---

            ```kotlin
            val x = 42
            ```
        """.trimIndent()

        // Expected native wire encoding matching rust_turbo/src/lib.rs append_record format
        fun rec(tag: Char, meta: String, body: String): String =
            "$tag ${meta.length} ${body.length}\n$meta$body"

        val tableBody = "Kolom\u001FRata\u001FNilai\u001Ea | b\u001Fok 🚀\u001F100"
        val nativeWire = buildString {
            append(rec('H', "3", "Ringkasan Utama"))
            append(rec('P', "", "Paragraf pertama #tag dan ###bukan heading"))
            append(rec('T', "L,C,R", tableBody))
            append(rec('X', "0", "Belum selesai"))
            append(rec('X', "1", "Sudah selesai 🚀"))
            append(rec('L', "•", "Bullet biasa"))
            append(rec('L', "1.", "Langkah satu"))
            append(rec('Q', "", "Baris kutipan satu Baris kutipan dua"))
            append(rec('D', "", ""))
            append(rec('C', "kotlin", "val x = 42"))
        }

        val fromKotlin = parseMarkdown(corpus)
        val fromNativeDecoder = RustTurboBridge.decodeMarkdownRecords(nativeWire)
        assertEquals(fromKotlin, fromNativeDecoder)
        assertTrue(fromKotlin.any { it is MarkdownElement.Table })
        assertTrue(fromKotlin.any { it is MarkdownElement.TaskItem && it.checked })
    }

    @Test
    fun decodeTerminalChunkRecords_parsesNormalUpdatesCarryAndRejectsCorrupt() {
        val upd = "50% 🚀"
        val line = "PASS"
        val carry = "\u001B[3"
        val encoded = buildString {
            append("U ${upd.length}\n").append(upd)
            append("N ${line.length}\n").append(line)
            append("C ${carry.length}\n").append(carry)
        }
        val decoded = RustTurboBridge.decodeTerminalChunkRecords(encoded)
        assertNotNull(decoded)
        assertEquals(
            listOf(
                NativeTerminalEvent(upd, isUpdate = true),
                NativeTerminalEvent(line, isUpdate = false)
            ),
            decoded!!.events
        )
        assertEquals(carry, decoded.carryOver)
        assertNull(RustTurboBridge.decodeTerminalChunkRecords("N 999\nshort"))
        assertNull(RustTurboBridge.decodeTerminalChunkRecords("X 1\na"))
    }

    @Test
    fun processTerminalChunkKotlinFallback_coalescesProgressStripsAnsiAndPreservesSplitChunks() {
        val first = RustTurboBridge.processTerminalChunkKotlinFallback(
            "\u001B[33m10%\r50%\r100% 🚀\r\u001B[32mDone\u001B[0m\r\nwait\r",
            flushFinal = false
        )
        assertEquals(
            listOf(
                NativeTerminalEvent("100% 🚀", isUpdate = true),
                NativeTerminalEvent("Done", isUpdate = false)
            ),
            first.events
        )
        assertEquals("wait\r", first.carryOver)

        val second = RustTurboBridge.processTerminalChunkKotlinFallback(
            first.carryOver + "\n\u001B[3",
            flushFinal = false
        )
        assertEquals(listOf(NativeTerminalEvent("wait", isUpdate = false)), second.events)
        assertEquals("\u001B[3", second.carryOver)

        val third = RustTurboBridge.processTerminalChunkKotlinFallback(
            second.carryOver + "2mOK\u001B[0m",
            flushFinal = true
        )
        assertEquals(listOf(NativeTerminalEvent("OK", isUpdate = false)), third.events)
        assertEquals("", third.carryOver)
    }

    @Test
    fun decodeAcpStreamRecords_parsesThoughtMessageToolAndResponseWithUnicode() {
        val thought = "analisa 🚀"
        val id = "tc-1"
        val name = "run_command"
        val state = "DONE"
        val args = """{"CommandLine":"ls"}"""
        val out = "ok\nline2"
        val msg = "siap"
        val respJson = """{"jsonrpc":"2.0","id":7,"result":{"stopReason":"end_turn"}}"""

        val encoded = buildString {
            append("T ${thought.length}\n").append(thought)
            append("C ${id.length} ${name.length} ${state.length} ${args.length} ${out.length}\n")
            append(id).append(name).append(state).append(args).append(out)
            append("M ${msg.length}\n").append(msg)
            append("R 7 ${respJson.length}\n").append(respJson)
        }

        val decoded = RustTurboBridge.decodeAcpStreamRecords(encoded)
        assertNotNull(decoded)
        assertEquals(
            listOf(
                NativeAcpEvent.Thought(thought),
                NativeAcpEvent.ToolUpdate(id, name, state, args, out),
                NativeAcpEvent.Message(msg),
                NativeAcpEvent.Response(7, respJson)
            ),
            decoded
        )
        assertNull(RustTurboBridge.decodeAcpStreamRecords("C 1 2\nx"))
    }

    @Test
    fun acpStreamDecoderFallback_handlesSplitUtf8PipelinedResponseAndIdempotentClose() {
        val decoder = AcpStreamDecoder(0L)
        val payload = (
            """{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_thought_chunk","content":{"text":"pikir 🚀"}}}}""" + "\n" +
                """{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_thought_chunk","content":{"text":" lagi"}}}}""" + "\n" +
                """{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"tool_call","toolCallId":"tc-9","title":"read_file","status":"completed","rawInput":{"Path":"a.kt"},"content":[{"content":{"text":"isi file"}}]}}}""" + "\n" +
                """{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"halo "}}}}""" + "\n" +
                """{"jsonrpc":"2.0","method":"session/update","params":{"update":{"sessionUpdate":"agent_message_chunk","content":{"text":"dunia"}}}}""" + "\n" +
                """{"jsonrpc":"2.0","id":7,"result":{"ok":true}}""" + "\n" +
                """{"jsonrpc":"2.0","id":8,"result":{"queued":true}}""" + "\n"
            ).toByteArray(StandardCharsets.UTF_8)

        val emojiBytes = "🚀".toByteArray(StandardCharsets.UTF_8)
        var splitAt = -1
        for (i in 0..(payload.size - emojiBytes.size)) {
            if (payload[i] == emojiBytes[0] &&
                payload[i + 1] == emojiBytes[1] &&
                payload[i + 2] == emojiBytes[2] &&
                payload[i + 3] == emojiBytes[3]
            ) {
                splitAt = i + 2
                break
            }
        }
        assertTrue(splitAt > 0)

        val firstChunk = payload.copyOfRange(0, splitAt)
        val secondChunk = payload.copyOfRange(splitAt, payload.size)

        assertTrue(decoder.feed(firstChunk, firstChunk.size, 7).isEmpty())
        assertFalse(decoder.hasPendingLines())

        val events = decoder.feed(secondChunk, secondChunk.size, 7)
        assertEquals(4, events.size)
        assertEquals(NativeAcpEvent.Thought("pikir 🚀 lagi"), events[0])
        assertEquals(
            NativeAcpEvent.ToolUpdate("tc-9", "read_file", "DONE", """{"Path":"a.kt"}""", "isi file"),
            events[1]
        )
        assertEquals(NativeAcpEvent.Message("halo dunia"), events[2])
        assertTrue(events[3] is NativeAcpEvent.Response && (events[3] as NativeAcpEvent.Response).id == 7)
        assertTrue(decoder.hasPendingLines())

        val nextEvents = decoder.feed(ByteArray(0), 0, 8)
        assertEquals(1, nextEvents.size)
        assertEquals(8, (nextEvents[0] as NativeAcpEvent.Response).id)
        assertFalse(decoder.hasPendingLines())

        decoder.close()
        decoder.close()
        assertFalse(decoder.hasPendingLines())
        assertTrue(decoder.feed("{}".toByteArray(), 2, 1).isEmpty())
    }

    @Test
    fun fileResolverSearchRoot_prefersExactSuffixOverBasenameAndPrunesIgnoredDirs() {
        val root = tempFolder.newFolder("ws")
        File(root, ".git/objects").mkdirs()
        File(root, "node_modules/pkg").mkdirs()
        File(root, "target/debug").mkdirs()
        File(root, "other").mkdirs()
        File(root, "app/src/feature").mkdirs()

        File(root, ".git/objects/Needle.kt").writeText("ignored")
        File(root, "node_modules/pkg/Needle.kt").writeText("ignored")
        File(root, "target/debug/Needle.kt").writeText("ignored")
        val shallowerOther = File(root, "other/Main.kt").apply { writeText("other") }
        val targetSuffix = File(root, "app/src/feature/Main.kt").apply { writeText("target") }

        assertNull(FileResolver.searchRoot(root, "Needle.kt", "Needle.kt"))
        assertEquals(
            targetSuffix.canonicalPath,
            FileResolver.searchRoot(root, "feature/Main.kt", "Main.kt")?.canonicalPath
        )
        assertEquals(
            shallowerOther.canonicalPath,
            FileResolver.searchRoot(root, "main.kt", "main.kt")?.canonicalPath
        )
    }

    @Test
    fun rustTurboBridge_statsTrackFallbackWhenNativeLibUnavailable() {
        if (!RustTurboBridge.isLoaded) {
            RustTurboBridge.resetStatsForTesting()
            assertEquals(NativeFileResolveResult.Unavailable, RustTurboBridge.resolveFileInRoot("/tmp", "a.txt"))
            RustTurboBridge.processTerminalChunk("hi\n", flushFinal = false)
            assertNull(RustTurboBridge.highlightCodeNative("fun main() {}", "kt"))
            val snap = RustTurboBridge.statsSnapshot()
            assertEquals(0L, snap.nativeCalls)
            assertEquals(3L, snap.fallbackCalls)
        }
    }

    @Test
    fun transcriptTurnParser_parsesTurnAndMessagesConsistently() {
        val f = tempFolder.newFile("sample_transcript.jsonl")
        f.writeText(
            listOf(
                """{"type":"USER_INPUT","created_at":"2026-11-29T06:00:00Z","content":"hi"}""",
                """{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:01Z","thinking":"checking file","tool_calls":[{"name":"default_api:read_file","args":{"Path":"/tmp/a.kt","StartLine":10,"EndLine":20}}]}""",
                """{"type":"GENERIC","created_at":"2026-11-29T06:00:06Z","content":"file body"}""",
                """{"type":"PLANNER_RESPONSE","created_at":"2026-11-29T06:00:07Z","content":"Done!"}"""
            ).joinToString("\n")
        )

        val turn = id.vern.antigravity.viewmodel.TranscriptTurnParser.parseTranscriptTurnFromFile(f)
        assertEquals("checking file", turn.thinking)
        assertEquals("Done!", turn.assistantResponse)
        assertEquals(2, turn.steps?.size)
        assertEquals(5, turn.steps?.get(0)?.durationSeconds)
        assertEquals("a.kt", turn.steps?.get(1)?.title)
        assertEquals("#L10-20", turn.steps?.get(1)?.lines)

        val msgs = id.vern.antigravity.viewmodel.TranscriptTurnParser.parseTranscriptToMessagesFromFile(
            f,
            thoughtTitle = "Thought process",
            subagentDefaultTitle = "Subagent"
        )
        assertEquals(2, msgs.size)
        assertEquals("hi", msgs[0].content)
        assertEquals("Done!", msgs[1].content)
        assertEquals("Thought process", msgs[1].steps[0].title)
        assertEquals("file body", msgs[1].steps[1].detail)
    }

    @Test
    fun decodeInlineMarkdownPayload_decodesSpansAndUrlsWithEmoji() {
        val plain = "🚀 bold doc"
        val url = "https://example.com"
        val encoded = buildString {
            append("${plain.length}\n")
            append(plain)
            append("2\n")
            append("${RustTurboBridge.INLINE_SPAN_BOLD} 3 7 0\n")
            append("${RustTurboBridge.INLINE_SPAN_LINK} 8 11 ${url.length}\n")
            append(url)
        }
        val decoded = RustTurboBridge.decodeInlineMarkdownPayload(encoded)
        assertNotNull(decoded)
        assertEquals(plain, decoded!!.plainText)
        assertEquals(2, decoded.spans.size)
        assertEquals(RustTurboBridge.NativeInlineSpan(RustTurboBridge.INLINE_SPAN_BOLD, 3, 7, ""), decoded.spans[0])
        assertEquals(RustTurboBridge.NativeInlineSpan(RustTurboBridge.INLINE_SPAN_LINK, 8, 11, url), decoded.spans[1])
        assertNull(RustTurboBridge.decodeInlineMarkdownPayload("bad"))
    }
}
