package id.vern.antigravity.nativebridge

import android.util.Log
import id.vern.antigravity.ui.components.MarkdownElement
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

data class NativeTerminalEvent(
    val text: String,
    val isUpdate: Boolean
)

data class NativeTerminalChunkResult(
    val events: List<NativeTerminalEvent>,
    val carryOver: String
)

sealed class NativeAcpEvent {
    data class Thought(val text: String) : NativeAcpEvent()
    data class Message(val text: String) : NativeAcpEvent()
    data class ToolUpdate(
        val toolCallId: String?,
        val toolName: String,
        val state: String,
        val argsJson: String?,
        val output: String?
    ) : NativeAcpEvent()
    data class Response(val id: Int, val rawJson: String) : NativeAcpEvent()
}

sealed class NativeFileResolveResult {
    data class Found(val path: String) : NativeFileResolveResult()
    object NotFound : NativeFileResolveResult()
    object Unavailable : NativeFileResolveResult()
}

data class NativeAcpBatchRecord(
    val tag: Char,
    val lineIndex: Int,
    val body: String
)

data class CpuTopologyInfo(
    val allCoresMask: Long = 0L,
    val bigCoresMask: Long = 0L,
    val minFreqKhz: Long = 0L,
    val maxFreqKhz: Long = 0L,
    val bigCoreIds: List<Int> = emptyList(),
    val totalCpus: Int = 0
) {
    val hasBigCluster: Boolean
        get() = bigCoresMask != 0L && bigCoreIds.isNotEmpty()

    fun formatClusterSummary(): String {
        if (!hasBigCluster) {
            return if (totalCpus > 0) "SMP ($totalCpus cores)" else "Unavailable"
        }
        val range = formatCoreRange(bigCoreIds)
        val minGhz = String.format(java.util.Locale.US, "%.2f", minFreqKhz / 1_000_000.0)
        val maxGhz = String.format(java.util.Locale.US, "%.2f", maxFreqKhz / 1_000_000.0)
        return "CPU $range (${bigCoreIds.size}/$totalCpus · $minGhz–$maxGhz GHz)"
    }

    companion object {
        internal fun formatCoreRange(ids: List<Int>): String {
            if (ids.isEmpty()) return "-"
            val sorted = ids.distinct().sorted()
            val ranges = mutableListOf<String>()
            var start = sorted.first()
            var prev = start
            for (i in 1 until sorted.size) {
                val cur = sorted[i]
                if (cur == prev + 1) {
                    prev = cur
                } else {
                    ranges.add(if (start == prev) "$start" else "$start-$prev")
                    start = cur
                    prev = cur
                }
            }
            ranges.add(if (start == prev) "$start" else "$start-$prev")
            return ranges.joinToString(",")
        }
    }
}

data class NativeProcessStats(
    val pid: Int,
    val name: String,
    val state: String,
    val rssKb: Long,
    val threads: Int,
    val cpusAllowedList: String,
    val affinityMask: Long
) {
    val rssMb: Double
        get() = rssKb / 1024.0
}

data class NativeEngineStatsSnapshot(
    val isLoaded: Boolean,
    val engineVersion: String,
    val nativeCalls: Long,
    val fallbackCalls: Long
) {
    val totalCalls: Long
        get() = nativeCalls + fallbackCalls

    val fallbackRatePercent: Double
        get() = if (totalCalls <= 0L) 0.0 else (fallbackCalls.toDouble() * 100.0) / totalCalls.toDouble()
}

object RustTurboBridge {
    private const val TAG = "RustTurboBridge"

    const val PATCH_BIT_FACCESSAT2 = 1 shl 0
    const val PATCH_BIT_FCHMODAT2 = 1 shl 1
    const val PATCH_BIT_PTY_SHELL = 1 shl 2
    const val PATCH_BIT_RESOLV = 1 shl 3

    private val nativeCallCount = AtomicLong(0L)
    private val fallbackCallCount = AtomicLong(0L)

    val isLoaded: Boolean = try {
        System.loadLibrary("antigravity_turbo")
        true
    } catch (t: Throwable) {
        Log.w(TAG, "Native Rust turbo engine unavailable, using Kotlin fallback: ${t.message}")
        false
    }

    @JvmStatic
    private external fun nativeParseMarkdown(content: String): String?

    @JvmStatic
    private external fun nativeQuickTailFile(path: String, maxBytes: Int): String?

    @JvmStatic
    private external fun nativePatchCoreBinary(path: String): Int

    @JvmStatic
    private external fun nativeStripAnsi(input: String): String?

    @JvmStatic
    private external fun nativeParseAcpLine(line: String): String?

    @JvmStatic
    private external fun nativeParseAcpBatch(batch: String): String?

    @JvmStatic
    private external fun nativeDetectCpuTopology(): String?

    @JvmStatic
    private external fun nativeSetProcessAffinity(pid: Int, coreMask: Long): Int

    @JvmStatic
    private external fun nativeGetProcessAffinity(pid: Int): Long

    @JvmStatic
    private external fun nativeReadProcessStats(pid: Int): String?

    @JvmStatic
    private external fun nativeEngineVersion(): String?

    @JvmStatic
    private external fun nativeSearchWorkspaceFiles(
        rootDir: String,
        query: String,
        maxDepth: Int,
        maxResults: Int
    ): String?

    @JvmStatic
    private external fun nativeResolveFileInRoot(
        rootDir: String,
        pathOrName: String,
        maxDepth: Int
    ): String?

    @JvmStatic
    private external fun nativeProcessTerminalChunk(
        chunk: String,
        flushFinal: Boolean
    ): String?

    @JvmStatic
    private external fun nativeAcpStreamCreate(): Long

    @JvmStatic
    private external fun nativeAcpStreamFeed(
        handle: Long,
        bytes: ByteArray,
        length: Int,
        expectedId: Int
    ): String?

    @JvmStatic
    private external fun nativeAcpStreamHasPending(handle: Long): Boolean

    @JvmStatic
    private external fun nativeAcpStreamDestroy(handle: Long)

    @JvmStatic
    private external fun nativeHighlightCode(code: String, ext: String): IntArray?

    @JvmStatic
    private external fun nativeParseTranscriptTurn(filePath: String, maxTailBytes: Int): String?

    @JvmStatic
    private external fun nativeParseTranscriptMessages(
        filePath: String,
        thoughtTitle: String,
        subagentDefaultTitle: String
    ): String?

    @JvmStatic
    private external fun nativeParseInlineMarkdown(text: String): String?

    const val INLINE_SPAN_CODE = 0
    const val INLINE_SPAN_LINK = 1
    const val INLINE_SPAN_STRIKE = 2
    const val INLINE_SPAN_BOLD_ITALIC = 3
    const val INLINE_SPAN_BOLD = 4
    const val INLINE_SPAN_ITALIC = 5

    data class NativeInlineSpan(
        val kind: Int,
        val start: Int,
        val end: Int,
        val url: String = ""
    )

    data class NativeInlineMarkdownResult(
        val plainText: String,
        val spans: List<NativeInlineSpan>
    )

    fun parseInlineMarkdownNative(text: String): NativeInlineMarkdownResult? {
        if (!isLoaded) {
            recordFallbackCall()
            return null
        }
        return try {
            val raw = nativeParseInlineMarkdown(text)
            val decoded = raw?.let { decodeInlineMarkdownPayload(it) }
            if (decoded != null) {
                recordNativeCall()
                decoded
            } else {
                recordFallbackCall()
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeParseInlineMarkdown failed: ${t.message}")
            recordFallbackCall()
            null
        }
    }

    internal fun decodeInlineMarkdownPayload(encoded: String): NativeInlineMarkdownResult? {
        if (encoded.isEmpty()) return null
        val firstNl = encoded.indexOf('\n')
        if (firstNl <= 0) return null
        val plainLen = encoded.substring(0, firstNl).toIntOrNull() ?: return null
        val plainStart = firstNl + 1
        val plainEnd = plainStart + plainLen
        if (plainEnd > encoded.length) return null
        val plainText = encoded.substring(plainStart, plainEnd)

        val countNl = encoded.indexOf('\n', plainEnd)
        if (countNl < 0) return null
        val spanCount = encoded.substring(plainEnd, countNl).toIntOrNull() ?: return null
        if (spanCount == 0) return NativeInlineMarkdownResult(plainText, emptyList())

        val spans = ArrayList<NativeInlineSpan>(spanCount)
        var cur = countNl + 1
        for (i in 0 until spanCount) {
            val nl = encoded.indexOf('\n', cur)
            if (nl < 0) return null
            val header = encoded.substring(cur, nl)
            val parts = header.split(' ')
            if (parts.size != 4) return null
            val kind = parts[0].toIntOrNull() ?: return null
            val start = parts[1].toIntOrNull() ?: return null
            val end = parts[2].toIntOrNull() ?: return null
            val urlLen = parts[3].toIntOrNull() ?: return null
            cur = nl + 1
            if (cur + urlLen > encoded.length) return null
            val url = if (urlLen > 0) encoded.substring(cur, cur + urlLen) else ""
            cur += urlLen
            spans.add(NativeInlineSpan(kind = kind, start = start, end = end, url = url))
        }
        return NativeInlineMarkdownResult(plainText, spans)
    }

    const val SYNTAX_KIND_COMMENT = 0
    const val SYNTAX_KIND_STRING = 1
    const val SYNTAX_KIND_ANNOTATION = 2
    const val SYNTAX_KIND_NUMBER = 3
    const val SYNTAX_KIND_KEYWORD = 4

    /**
     * Tokenizes source code into packed UTF-16 triples `[start, end, kind]`.
     * Returns null when native lib is unavailable so callers fall back to Kotlin cleanly.
     */
    fun highlightCodeNative(code: String, ext: String = ""): IntArray? {
        if (!isLoaded) {
            recordFallbackCall()
            return null
        }
        return try {
            val res = nativeHighlightCode(code, ext)
            if (res != null) {
                recordNativeCall()
                res
            } else {
                recordFallbackCall()
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeHighlightCode failed: ${t.message}")
            recordFallbackCall()
            null
        }
    }

    /**
     * Parses the latest turn of a `transcript.jsonl` directly in Rust.
     * Returns JSON string `{thinking, assistantResponse, steps}` or null on fallback.
     */
    fun parseTranscriptTurnNative(filePath: String, maxTailBytes: Int = 512 * 1024): String? {
        if (!isLoaded || filePath.isBlank()) {
            recordFallbackCall()
            return null
        }
        return try {
            val res = nativeParseTranscriptTurn(filePath, maxTailBytes)
            if (res != null) {
                recordNativeCall()
                res
            } else {
                recordFallbackCall()
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeParseTranscriptTurn failed: ${t.message}")
            recordFallbackCall()
            null
        }
    }

    /**
     * Parses an entire `transcript.jsonl` into a JSON array of messages directly in Rust.
     * Returns JSON array string or null on fallback.
     */
    fun parseTranscriptMessagesNative(
        filePath: String,
        thoughtTitle: String,
        subagentDefaultTitle: String
    ): String? {
        if (!isLoaded || filePath.isBlank()) {
            recordFallbackCall()
            return null
        }
        return try {
            val res = nativeParseTranscriptMessages(filePath, thoughtTitle, subagentDefaultTitle)
            if (res != null) {
                recordNativeCall()
                res
            } else {
                recordFallbackCall()
                null
            }
        } catch (t: Throwable) {
            Log.w(TAG, "nativeParseTranscriptMessages failed: ${t.message}")
            recordFallbackCall()
            null
        }
    }

    fun statusSummary(): String {
        if (!isLoaded) return "Kotlin fallback (native lib not loaded)"
        return try {
            nativeEngineVersion() ?: "antigravity-turbo-rust (active)"
        } catch (_: Throwable) {
            "Kotlin fallback (JNI error)"
        }
    }

    fun statsSnapshot(): NativeEngineStatsSnapshot {
        return NativeEngineStatsSnapshot(
            isLoaded = isLoaded,
            engineVersion = statusSummary(),
            nativeCalls = nativeCallCount.get(),
            fallbackCalls = fallbackCallCount.get()
        )
    }

    internal fun resetStatsForTesting() {
        nativeCallCount.set(0L)
        fallbackCallCount.set(0L)
    }

    fun quickTailFile(path: String, maxBytes: Int = 262_144): String? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        return try {
            val out = nativeQuickTailFile(path, maxBytes)
            if (out != null) nativeCallCount.incrementAndGet() else fallbackCallCount.incrementAndGet()
            out
        } catch (_: Throwable) {
            fallbackCallCount.incrementAndGet()
            null
        }
    }

    /**
     * Patches the 4 Android/glibc binary fixes in a single SIMD-accelerated pass.
     * Returns bitmask (>= 0) on success, or null if native lib unavailable / I/O error.
     */
    fun patchCoreBinary(path: String): Int? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        return try {
            val res = nativePatchCoreBinary(path)
            if (res >= 0) {
                nativeCallCount.incrementAndGet()
                res
            } else {
                fallbackCallCount.incrementAndGet()
                null
            }
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativePatchCoreBinary failed, falling back to Kotlin: ${t.message}")
            null
        }
    }

    fun stripAnsi(input: String): String? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        return try {
            val out = nativeStripAnsi(input)
            if (out != null) nativeCallCount.incrementAndGet() else fallbackCallCount.incrementAndGet()
            out
        } catch (_: Throwable) {
            fallbackCallCount.incrementAndGet()
            null
        }
    }

    fun parseAcpLine(line: String): String? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        return try {
            val out = nativeParseAcpLine(line)
            if (out != null) nativeCallCount.incrementAndGet() else fallbackCallCount.incrementAndGet()
            out
        } catch (_: Throwable) {
            fallbackCallCount.incrementAndGet()
            null
        }
    }

    fun parseAcpBatch(lines: List<String>): List<NativeAcpBatchRecord>? {
        if (lines.isEmpty()) return emptyList()
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        val payload = lines.joinToString("\n")
        val encoded = try {
            nativeParseAcpBatch(payload)
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativeParseAcpBatch failed, falling back to Kotlin: ${t.message}")
            return null
        } ?: run {
            fallbackCallCount.incrementAndGet()
            return null
        }
        val decoded = decodeAcpBatchRecords(encoded)
        if (decoded != null) {
            nativeCallCount.incrementAndGet()
        } else {
            fallbackCallCount.incrementAndGet()
        }
        return decoded
    }

    fun detectCpuTopology(): CpuTopologyInfo {
        if (isLoaded) {
            try {
                val raw = nativeDetectCpuTopology()
                if (!raw.isNullOrBlank()) {
                    nativeCallCount.incrementAndGet()
                    return parseCpuTopologyString(raw)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "nativeDetectCpuTopology failed, falling back to Kotlin: ${t.message}")
            }
        }
        fallbackCallCount.incrementAndGet()
        return detectCpuTopologyKotlinFallback()
    }

    /**
     * Pins ALL OS threads of [pid] to [coreMask] via `sched_setaffinity`.
     * Returns number of threads pinned (>= 1 on success, 0 if rejected by cpuset/permissions, -1 on error/unavailable).
     */
    fun setProcessAffinity(pid: Int, coreMask: Long): Int {
        if (pid <= 0 || coreMask <= 0L) return -1
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return -1
        }
        return try {
            val count = nativeSetProcessAffinity(pid, coreMask)
            if (count >= 0) nativeCallCount.incrementAndGet() else fallbackCallCount.incrementAndGet()
            count
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativeSetProcessAffinity(pid=$pid) failed: ${t.message}")
            -1
        }
    }

    fun getProcessAffinity(pid: Int): Long {
        if (pid <= 0 || !isLoaded) return -1L
        return try {
            nativeGetProcessAffinity(pid)
        } catch (_: Throwable) {
            -1L
        }
    }

    fun readProcessStats(pid: Int): NativeProcessStats? {
        if (pid <= 0) return null
        if (isLoaded) {
            try {
                val raw = nativeReadProcessStats(pid)
                if (!raw.isNullOrBlank()) {
                    nativeCallCount.incrementAndGet()
                    return parseProcessStatsString(raw)
                }
            } catch (_: Throwable) {}
        }
        fallbackCallCount.incrementAndGet()
        return readProcessStatsKotlinFallback(pid)
    }

    fun parseMarkdownNative(content: String): List<MarkdownElement>? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        val encoded = try {
            nativeParseMarkdown(content)
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativeParseMarkdown failed, falling back to Kotlin: ${t.message}")
            return null
        } ?: run {
            fallbackCallCount.incrementAndGet()
            return null
        }
        val decoded = decodeMarkdownRecords(encoded)
        if (decoded != null) {
            nativeCallCount.incrementAndGet()
        } else {
            fallbackCallCount.incrementAndGet()
        }
        return decoded
    }

    internal fun decodeAcpBatchRecords(encoded: String): List<NativeAcpBatchRecord>? {
        if (encoded.isEmpty()) return emptyList()
        val result = ArrayList<NativeAcpBatchRecord>(8)
        var cursor = 0
        val total = encoded.length

        while (cursor < total) {
            val headerEnd = encoded.indexOf('\n', cursor)
            if (headerEnd == -1) return null
            val header = encoded.substring(cursor, headerEnd)
            cursor = headerEnd + 1

            val firstSpace = header.indexOf(' ')
            val secondSpace = if (firstSpace != -1) header.indexOf(' ', firstSpace + 1) else -1
            if (firstSpace != 1 || secondSpace == -1) return null

            val tag = header[0]
            val lineIndex = header.substring(2, secondSpace).toIntOrNull() ?: return null
            val bodyLen = header.substring(secondSpace + 1).toIntOrNull() ?: return null

            if (lineIndex < 0 || bodyLen < 0 || cursor + bodyLen > total) return null
            val body = if (bodyLen > 0) encoded.substring(cursor, cursor + bodyLen) else ""
            cursor += bodyLen
            result.add(NativeAcpBatchRecord(tag = tag, lineIndex = lineIndex, body = body))
        }
        return result
    }

    internal fun parseCpuTopologyString(raw: String): CpuTopologyInfo {
        val kv = HashMap<String, String>()
        for (part in raw.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0) {
                kv[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
            }
        }
        val allMask = kv["all_mask"]?.toLongOrNull(16) ?: 0L
        val bigMask = kv["big_mask"]?.toLongOrNull(16) ?: 0L
        val minKhz = kv["min_khz"]?.toLongOrNull() ?: 0L
        val maxKhz = kv["max_khz"]?.toLongOrNull() ?: 0L
        val totalCpus = kv["total_cpus"]?.toIntOrNull() ?: 0
        val bigCoreIds = kv["big_cores"]
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?: emptyList()
        return CpuTopologyInfo(
            allCoresMask = allMask,
            bigCoresMask = bigMask,
            minFreqKhz = minKhz,
            maxFreqKhz = maxKhz,
            bigCoreIds = bigCoreIds,
            totalCpus = totalCpus
        )
    }

    internal fun computeTopologyFromFreqs(freqs: List<Pair<Int, Long>>): CpuTopologyInfo {
        val valid = freqs.filter { it.first in 0..63 && it.second > 0L }.sortedBy { it.first }
        if (valid.isEmpty()) return CpuTopologyInfo()
        var allMask = 0L
        var minKhz = Long.MAX_VALUE
        var maxKhz = 0L
        for ((cpu, khz) in valid) {
            allMask = allMask or (1L shl cpu)
            if (khz < minKhz) minKhz = khz
            if (khz > maxKhz) maxKhz = khz
        }
        if (maxKhz <= minKhz) {
            return CpuTopologyInfo(
                allCoresMask = allMask,
                bigCoresMask = 0L,
                minFreqKhz = minKhz,
                maxFreqKhz = maxKhz,
                bigCoreIds = emptyList(),
                totalCpus = valid.size
            )
        }
        var bigMask = 0L
        val bigIds = mutableListOf<Int>()
        for ((cpu, khz) in valid) {
            if (khz > minKhz) {
                bigMask = bigMask or (1L shl cpu)
                bigIds.add(cpu)
            }
        }
        return CpuTopologyInfo(
            allCoresMask = allMask,
            bigCoresMask = bigMask,
            minFreqKhz = minKhz,
            maxFreqKhz = maxKhz,
            bigCoreIds = bigIds,
            totalCpus = valid.size
        )
    }

    private fun detectCpuTopologyKotlinFallback(): CpuTopologyInfo {
        return try {
            val cpuRoot = File("/sys/devices/system/cpu")
            val dirs = cpuRoot.listFiles() ?: return CpuTopologyInfo()
            val freqs = mutableListOf<Pair<Int, Long>>()
            for (d in dirs) {
                val name = d.name
                if (!name.startsWith("cpu")) continue
                val id = name.removePrefix("cpu").toIntOrNull() ?: continue
                if (id !in 0..63) continue
                val f = File(d, "cpufreq/cpuinfo_max_freq")
                val khz = runCatching { f.readText().trim().toLongOrNull() }.getOrNull() ?: continue
                if (khz > 0L) freqs.add(id to khz)
            }
            computeTopologyFromFreqs(freqs)
        } catch (_: Exception) {
            CpuTopologyInfo()
        }
    }

    internal fun parseProcessStatsString(raw: String): NativeProcessStats? {
        val kv = HashMap<String, String>()
        for (line in raw.lines()) {
            val eq = line.indexOf('=')
            if (eq > 0) {
                kv[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
            }
        }
        val pid = kv["pid"]?.toIntOrNull() ?: return null
        return NativeProcessStats(
            pid = pid,
            name = kv["name"].orEmpty(),
            state = kv["state"].orEmpty(),
            rssKb = kv["rss_kb"]?.toLongOrNull() ?: 0L,
            threads = kv["threads"]?.toIntOrNull() ?: 0,
            cpusAllowedList = kv["cpus_allowed"].orEmpty(),
            affinityMask = kv["affinity_mask"]?.toLongOrNull(16) ?: -1L
        )
    }

    private fun readProcessStatsKotlinFallback(pid: Int): NativeProcessStats? {
        return try {
            val file = File("/proc/$pid/status")
            if (!file.isFile || !file.canRead()) return null
            var name = ""
            var state = ""
            var rssKb = 0L
            var threads = 0
            var cpusAllowed = ""
            file.useLines { lines ->
                for (line in lines) {
                    when {
                        line.startsWith("Name:") -> name = line.removePrefix("Name:").trim()
                        line.startsWith("State:") -> state = line.removePrefix("State:").trim()
                        line.startsWith("VmRSS:") -> rssKb = line.removePrefix("VmRSS:").trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: 0L
                        line.startsWith("Threads:") -> threads = line.removePrefix("Threads:").trim().toIntOrNull() ?: 0
                        line.startsWith("Cpus_allowed_list:") -> cpusAllowed = line.removePrefix("Cpus_allowed_list:").trim()
                    }
                }
            }
            NativeProcessStats(
                pid = pid,
                name = name,
                state = state,
                rssKb = rssKb,
                threads = threads,
                cpusAllowedList = cpusAllowed,
                affinityMask = -1L
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun decodeMarkdownRecords(encoded: String): List<MarkdownElement>? {
        val result = ArrayList<MarkdownElement>(16)
        var cursor = 0
        val total = encoded.length

        while (cursor < total) {
            val headerEnd = encoded.indexOf('\n', cursor)
            if (headerEnd == -1) return null
            val header = encoded.substring(cursor, headerEnd)
            cursor = headerEnd + 1

            val firstSpace = header.indexOf(' ')
            val secondSpace = if (firstSpace != -1) header.indexOf(' ', firstSpace + 1) else -1
            if (firstSpace != 1 || secondSpace == -1) return null

            val tag = header[0]
            val metaLen = header.substring(2, secondSpace).toIntOrNull() ?: return null
            val bodyLen = header.substring(secondSpace + 1).toIntOrNull() ?: return null

            if (cursor + metaLen + bodyLen > total) return null
            val meta = if (metaLen > 0) encoded.substring(cursor, cursor + metaLen) else ""
            cursor += metaLen
            val body = if (bodyLen > 0) encoded.substring(cursor, cursor + bodyLen) else ""
            cursor += bodyLen

            when (tag) {
                'H' -> result.add(MarkdownElement.Heading(meta.toIntOrNull() ?: 1, body))
                'C' -> result.add(MarkdownElement.CodeBlock(meta, body))
                'L' -> result.add(MarkdownElement.ListItem(meta, body))
                'X' -> result.add(MarkdownElement.TaskItem(meta == "1", body))
                'T' -> {
                    val rawRows = body.split('\u001E')
                    if (rawRows.isEmpty()) return null
                    val headers = rawRows[0].split('\u001F')
                    val aligns = if (meta.isBlank()) {
                        List(headers.size) { 'L' }
                    } else {
                        meta.split(',').map { it.firstOrNull() ?: 'L' }
                    }
                    val dataRows = if (rawRows.size > 1) {
                        rawRows.drop(1).map { it.split('\u001F') }
                    } else {
                        emptyList()
                    }
                    result.add(MarkdownElement.Table(headers, aligns, dataRows))
                }
                'Q' -> result.add(MarkdownElement.BlockQuote(body))
                'D' -> result.add(MarkdownElement.Divider)
                'P' -> result.add(MarkdownElement.Paragraph(body))
                else -> return null
            }
        }
        return result
    }

    internal fun recordNativeCall() {
        nativeCallCount.incrementAndGet()
    }

    internal fun recordFallbackCall() {
        fallbackCallCount.incrementAndGet()
    }

    internal fun feedNativeAcpStream(
        handle: Long,
        bytes: ByteArray,
        length: Int,
        expectedId: Int
    ): String? = nativeAcpStreamFeed(handle, bytes, length, expectedId)

    internal fun hasNativeAcpStreamPending(handle: Long): Boolean =
        nativeAcpStreamHasPending(handle)

    internal fun destroyNativeAcpStream(handle: Long) {
        nativeAcpStreamDestroy(handle)
    }

    fun searchWorkspaceFiles(
        rootDir: String,
        query: String,
        maxDepth: Int = 6,
        maxResults: Int = 15
    ): List<String>? {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return null
        }
        return try {
            val raw = nativeSearchWorkspaceFiles(rootDir, query, maxDepth, maxResults)
            if (raw == null) {
                fallbackCallCount.incrementAndGet()
                null
            } else {
                nativeCallCount.incrementAndGet()
                if (raw.isEmpty()) emptyList() else raw.split('\n').filter { it.isNotEmpty() }
            }
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativeSearchWorkspaceFiles failed, falling back to Kotlin: ${t.message}")
            null
        }
    }

    fun resolveFileInRoot(
        rootDir: String,
        pathOrName: String,
        maxDepth: Int = 8
    ): NativeFileResolveResult {
        if (!isLoaded) {
            fallbackCallCount.incrementAndGet()
            return NativeFileResolveResult.Unavailable
        }
        return try {
            val raw = nativeResolveFileInRoot(rootDir, pathOrName, maxDepth)
            if (raw == null) {
                fallbackCallCount.incrementAndGet()
                NativeFileResolveResult.Unavailable
            } else {
                nativeCallCount.incrementAndGet()
                if (raw.isEmpty()) NativeFileResolveResult.NotFound else NativeFileResolveResult.Found(raw)
            }
        } catch (t: Throwable) {
            fallbackCallCount.incrementAndGet()
            Log.w(TAG, "nativeResolveFileInRoot failed, falling back to Kotlin: ${t.message}")
            NativeFileResolveResult.Unavailable
        }
    }

    fun processTerminalChunk(chunk: String, flushFinal: Boolean): NativeTerminalChunkResult {
        if (chunk.isEmpty()) {
            return NativeTerminalChunkResult(emptyList(), "")
        }
        if (isLoaded) {
            val encoded = try {
                nativeProcessTerminalChunk(chunk, flushFinal)
            } catch (t: Throwable) {
                Log.w(TAG, "nativeProcessTerminalChunk failed, falling back to Kotlin: ${t.message}")
                null
            }
            if (encoded != null) {
                val decoded = decodeTerminalChunkRecords(encoded)
                if (decoded != null) {
                    nativeCallCount.incrementAndGet()
                    return decoded
                }
            }
        }
        fallbackCallCount.incrementAndGet()
        return processTerminalChunkKotlinFallback(chunk, flushFinal)
    }

    internal fun decodeTerminalChunkRecords(encoded: String): NativeTerminalChunkResult? {
        if (encoded.isEmpty()) return NativeTerminalChunkResult(emptyList(), "")
        val events = ArrayList<NativeTerminalEvent>(16)
        var carryOver = ""
        var cursor = 0
        val total = encoded.length

        while (cursor < total) {
            val headerEnd = encoded.indexOf('\n', cursor)
            if (headerEnd == -1) return null
            val header = encoded.substring(cursor, headerEnd)
            cursor = headerEnd + 1

            val spaceIdx = header.indexOf(' ')
            if (spaceIdx != 1) return null
            val tag = header[0]
            val bodyLen = header.substring(2).toIntOrNull() ?: return null
            if (bodyLen < 0 || cursor + bodyLen > total) return null

            val body = if (bodyLen > 0) encoded.substring(cursor, cursor + bodyLen) else ""
            cursor += bodyLen

            when (tag) {
                'N' -> events.add(NativeTerminalEvent(text = body, isUpdate = false))
                'U' -> events.add(NativeTerminalEvent(text = body, isUpdate = true))
                'C' -> carryOver = body
                else -> return null
            }
        }
        return NativeTerminalChunkResult(events = events, carryOver = carryOver)
    }

    private val TERMINAL_ANSI_FALLBACK_REGEX =
        Regex("(?:\u001B\\[[0-?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)|\u001B[@-Z\\\\-_])")

    private fun stripAnsiKotlinFallback(text: String): String =
        if (text.indexOf('\u001B') == -1) text else text.replace(TERMINAL_ANSI_FALLBACK_REGEX, "")

    internal fun processTerminalChunkKotlinFallback(
        chunk: String,
        flushFinal: Boolean
    ): NativeTerminalChunkResult {
        if (chunk.isEmpty()) return NativeTerminalChunkResult(emptyList(), "")
        val events = ArrayList<NativeTerminalEvent>(16)
        var pendingUpdate: String? = null
        var lineStart = 0
        var i = 0
        val len = chunk.length

        fun flushPending() {
            val upd = pendingUpdate ?: return
            pendingUpdate = null
            events.add(NativeTerminalEvent(text = upd, isUpdate = true))
        }

        while (i < len) {
            when (chunk[i]) {
                '\n' -> {
                    flushPending()
                    events.add(NativeTerminalEvent(stripAnsiKotlinFallback(chunk.substring(lineStart, i)), isUpdate = false))
                    i++
                    lineStart = i
                }
                '\r' -> {
                    if (i + 1 < len) {
                        if (chunk[i + 1] == '\n') {
                            flushPending()
                            events.add(NativeTerminalEvent(stripAnsiKotlinFallback(chunk.substring(lineStart, i)), isUpdate = false))
                            i += 2
                            lineStart = i
                        } else {
                            val cleaned = stripAnsiKotlinFallback(chunk.substring(lineStart, i))
                            if (cleaned.isNotEmpty()) pendingUpdate = cleaned
                            i++
                            lineStart = i
                        }
                    } else if (flushFinal) {
                        val cleaned = stripAnsiKotlinFallback(chunk.substring(lineStart, i))
                        if (cleaned.isNotEmpty()) pendingUpdate = cleaned
                        i++
                        lineStart = i
                    } else {
                        break
                    }
                }
                else -> i++
            }
        }

        flushPending()
        var carryOver = ""
        if (lineStart < len) {
            val tail = chunk.substring(lineStart)
            if (flushFinal) {
                val cleaned = stripAnsiKotlinFallback(tail)
                if (cleaned.isNotEmpty()) {
                    events.add(NativeTerminalEvent(cleaned, isUpdate = false))
                }
            } else if (tail.length > 65_536) {
                if (tail.endsWith('\r')) {
                    events.add(NativeTerminalEvent(stripAnsiKotlinFallback(tail.dropLast(1)), isUpdate = false))
                    carryOver = "\r"
                } else {
                    events.add(NativeTerminalEvent(stripAnsiKotlinFallback(tail), isUpdate = false))
                }
            } else {
                carryOver = tail
            }
        }
        return NativeTerminalChunkResult(events = events, carryOver = carryOver)
    }

    fun createAcpStreamDecoder(): AcpStreamDecoder {
        if (isLoaded) {
            val handle = try {
                nativeAcpStreamCreate()
            } catch (t: Throwable) {
                Log.w(TAG, "nativeAcpStreamCreate failed, using Kotlin fallback: ${t.message}")
                0L
            }
            if (handle != 0L) {
                return AcpStreamDecoder(handle)
            }
        }
        return AcpStreamDecoder(0L)
    }

    internal fun decodeAcpStreamRecords(encoded: String): List<NativeAcpEvent>? {
        if (encoded.isEmpty()) return emptyList()
        val result = ArrayList<NativeAcpEvent>(16)
        var cursor = 0
        val total = encoded.length

        while (cursor < total) {
            val headerEnd = encoded.indexOf('\n', cursor)
            if (headerEnd == -1) return null
            val header = encoded.substring(cursor, headerEnd)
            cursor = headerEnd + 1
            if (header.length < 3 || header[1] != ' ') return null

            val tag = header[0]
            when (tag) {
                'T', 'M' -> {
                    val bodyLen = header.substring(2).toIntOrNull() ?: return null
                    if (bodyLen < 0 || cursor + bodyLen > total) return null
                    val body = if (bodyLen > 0) encoded.substring(cursor, cursor + bodyLen) else ""
                    cursor += bodyLen
                    result.add(
                        if (tag == 'T') NativeAcpEvent.Thought(body) else NativeAcpEvent.Message(body)
                    )
                }
                'C' -> {
                    val parts = header.substring(2).split(' ')
                    if (parts.size != 5) return null
                    val idLen = parts[0].toIntOrNull() ?: return null
                    val nameLen = parts[1].toIntOrNull() ?: return null
                    val stateLen = parts[2].toIntOrNull() ?: return null
                    val argsLen = parts[3].toIntOrNull() ?: return null
                    val outLen = parts[4].toIntOrNull() ?: return null
                    if (idLen < 0 || nameLen < 0 || stateLen < 0 || argsLen < 0 || outLen < 0) return null
                    val needed = idLen + nameLen + stateLen + argsLen + outLen
                    if (cursor + needed > total) return null

                    val callId = if (idLen > 0) encoded.substring(cursor, cursor + idLen) else ""
                    cursor += idLen
                    val toolName = if (nameLen > 0) encoded.substring(cursor, cursor + nameLen) else "tool"
                    cursor += nameLen
                    val state = if (stateLen > 0) encoded.substring(cursor, cursor + stateLen) else "ACTIVE"
                    cursor += stateLen
                    val argsJson = if (argsLen > 0) encoded.substring(cursor, cursor + argsLen) else ""
                    cursor += argsLen
                    val outputText = if (outLen > 0) encoded.substring(cursor, cursor + outLen) else ""
                    cursor += outLen

                    result.add(
                        NativeAcpEvent.ToolUpdate(
                            toolCallId = callId.ifEmpty { null },
                            toolName = toolName.ifEmpty { "tool" },
                            state = state.ifEmpty { "ACTIVE" },
                            argsJson = argsJson.ifEmpty { null },
                            output = outputText.ifEmpty { null }
                        )
                    )
                }
                'R' -> {
                    val secondSpace = header.indexOf(' ', 2)
                    if (secondSpace == -1) return null
                    val id = header.substring(2, secondSpace).toIntOrNull() ?: return null
                    val rawLen = header.substring(secondSpace + 1).toIntOrNull() ?: return null
                    if (rawLen < 0 || cursor + rawLen > total) return null
                    val rawJson = if (rawLen > 0) encoded.substring(cursor, cursor + rawLen) else ""
                    cursor += rawLen
                    result.add(NativeAcpEvent.Response(id = id, rawJson = rawJson))
                }
                else -> return null
            }
        }
        return result
    }
}

/**
 * Thread-safe byte-buffered decoder for `agy acp` stdout streams.
 * Backed by native Rust state when available, with an identical Kotlin fallback.
 */
class AcpStreamDecoder internal constructor(
    initialHandle: Long
) : Closeable {
    private val lock = Any()
    private var nativeHandle: Long = initialHandle
    private var closed: Boolean = false
    private val fallbackBuf = ByteArrayOutputStream()

    fun feed(bytes: ByteArray, length: Int, expectedId: Int): List<NativeAcpEvent> {
        val safeLen = length.coerceIn(0, bytes.size)
        synchronized(lock) {
            if (closed) return emptyList()
            val handle = nativeHandle
            if (handle != 0L) {
                val encoded = try {
                    RustTurboBridge.feedNativeAcpStream(handle, bytes, safeLen, expectedId)
                } catch (_: Throwable) {
                    null
                }
                if (encoded != null) {
                    val decoded = RustTurboBridge.decodeAcpStreamRecords(encoded)
                    if (decoded != null) {
                        RustTurboBridge.recordNativeCall()
                        return decoded
                    }
                }
            }
            RustTurboBridge.recordFallbackCall()
            return feedKotlinFallbackLocked(bytes, safeLen, expectedId)
        }
    }

    fun hasPendingLines(): Boolean {
        synchronized(lock) {
            if (closed) return false
            val handle = nativeHandle
            if (handle != 0L) {
                try {
                    return RustTurboBridge.hasNativeAcpStreamPending(handle)
                } catch (_: Throwable) {}
            }
            val arr = fallbackBuf.toByteArray()
            for (b in arr) {
                if (b == '\n'.code.toByte()) return true
            }
            return false
        }
    }

    override fun close() {
        val handleToDestroy: Long
        synchronized(lock) {
            if (closed) return
            closed = true
            handleToDestroy = nativeHandle
            nativeHandle = 0L
            fallbackBuf.reset()
        }
        if (handleToDestroy != 0L) {
            try {
                RustTurboBridge.destroyNativeAcpStream(handleToDestroy)
            } catch (_: Throwable) {}
        }
    }

    private fun feedKotlinFallbackLocked(
        bytes: ByteArray,
        safeLen: Int,
        expectedId: Int
    ): List<NativeAcpEvent> {
        if (safeLen > 0) {
            fallbackBuf.write(bytes, 0, safeLen)
        }
        val buf = fallbackBuf.toByteArray()
        val events = ArrayList<NativeAcpEvent>(16)
        var pendingTag: Char? = null
        val pendingText = StringBuilder()

        fun flushPending() {
            val tag = pendingTag ?: return
            pendingTag = null
            if (pendingText.isNotEmpty()) {
                val txt = pendingText.toString()
                events.add(if (tag == 'T') NativeAcpEvent.Thought(txt) else NativeAcpEvent.Message(txt))
                pendingText.clear()
            }
        }

        var pos = 0
        var consumed = 0
        while (pos < buf.size) {
            var nlIdx = -1
            for (k in pos until buf.size) {
                if (buf[k] == '\n'.code.toByte()) {
                    nlIdx = k
                    break
                }
            }
            if (nlIdx == -1) break

            val lineStr = String(buf, pos, nlIdx - pos, StandardCharsets.UTF_8).trim()
            pos = nlIdx + 1
            consumed = pos
            if (!lineStr.startsWith("{")) continue

            val obj = try {
                JSONObject(lineStr)
            } catch (_: Exception) {
                continue
            }

            if (obj.has("method")) {
                if (obj.optString("method") == "session/update") {
                    val upd = obj.optJSONObject("params")?.optJSONObject("update") ?: continue
                    when (upd.optString("sessionUpdate")) {
                        "agent_thought_chunk" -> {
                            val chunk = upd.optJSONObject("content")?.optString("text", "") ?: ""
                            if (chunk.isNotEmpty()) {
                                if (pendingTag != 'T') {
                                    flushPending()
                                    pendingTag = 'T'
                                }
                                pendingText.append(chunk)
                            }
                        }
                        "agent_message_chunk" -> {
                            val chunk = upd.optJSONObject("content")?.optString("text", "") ?: ""
                            if (chunk.isNotEmpty()) {
                                if (pendingTag != 'M') {
                                    flushPending()
                                    pendingTag = 'M'
                                }
                                pendingText.append(chunk)
                            }
                        }
                        "tool_call", "tool_call_update" -> {
                            flushPending()
                            events.add(extractToolEventFallback(upd))
                        }
                    }
                }
                continue
            }

            if (obj.has("id")) {
                val idVal = obj.optInt("id", Int.MIN_VALUE)
                if (idVal != Int.MIN_VALUE && (expectedId <= 0 || idVal == expectedId)) {
                    flushPending()
                    events.add(NativeAcpEvent.Response(id = idVal, rawJson = lineStr))
                    break
                }
            }
        }

        flushPending()
        if (consumed > 0) {
            fallbackBuf.reset()
            if (consumed < buf.size) {
                fallbackBuf.write(buf, consumed, buf.size - consumed)
            }
        }
        return events
    }

    private fun extractToolEventFallback(upd: JSONObject): NativeAcpEvent.ToolUpdate {
        val toolCallId = upd.optString("toolCallId").ifBlank { upd.optString("id") }.ifBlank { null }
        val toolName = upd.optString("name").ifBlank { upd.optString("title") }.ifBlank { "tool" }
        val status = upd.optString("status").lowercase()
        val state = if (status == "completed" || status == "failed" || status == "cancelled" || status == "done") {
            "DONE"
        } else {
            "ACTIVE"
        }
        val argsObj = upd.optJSONObject("args") ?: upd.optJSONObject("rawInput") ?: upd.optJSONObject("parameters")
        val argsJson = argsObj?.toString()?.ifBlank { null }
        val outputText = extractToolOutputFallback(upd)
        return NativeAcpEvent.ToolUpdate(
            toolCallId = toolCallId,
            toolName = toolName,
            state = state,
            argsJson = argsJson,
            output = outputText
        )
    }

    private fun extractToolOutputFallback(upd: JSONObject): String? {
        val rawOut = upd.optString("output").ifBlank { upd.optString("rawOutput") }
        if (rawOut.isNotBlank()) return rawOut
        val contentArr = upd.optJSONArray("content") ?: return null
        val sb = StringBuilder()
        for (i in 0 until contentArr.length()) {
            val item = contentArr.optJSONObject(i) ?: continue
            val text = item.optString("text").ifBlank {
                item.optJSONObject("content")?.optString("text") ?: ""
            }
            if (text.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(text)
            }
        }
        return sb.toString().ifBlank { null }
    }
}
