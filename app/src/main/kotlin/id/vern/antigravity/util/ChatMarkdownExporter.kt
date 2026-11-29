package id.vern.antigravity.util

import android.content.Context
import android.os.Environment
import id.vern.antigravity.data.ChatMessage
import id.vern.antigravity.data.MessageRole
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports a conversation into a clean, readable Markdown (.md) file.
 * Saves directly to /storage/emulated/0/Download/ when writable, with a safe fallback
 * to app-specific external Downloads directory.
 */
object ChatMarkdownExporter {

    fun buildMarkdown(
        title: String,
        workspacePath: String?,
        messages: List<ChatMessage>
    ): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val sb = StringBuilder()

        sb.appendLine("# ${title.ifBlank { "Antigravity Chat" }}")
        sb.appendLine()
        sb.appendLine("- **Exported**: ${dateFmt.format(Date())}")
        if (!workspacePath.isNullOrBlank()) {
            sb.appendLine("- **Workspace**: `$workspacePath`")
        }
        sb.appendLine("- **Messages**: ${messages.size}")
        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine()

        messages.forEach { msg ->
            val roleLabel = when (msg.role) {
                MessageRole.USER -> "User"
                MessageRole.ASSISTANT -> "Assistant"
                MessageRole.SYSTEM -> "System"
            }
            val timeStr = timeFmt.format(Date(msg.timestamp))
            sb.appendLine("## $roleLabel ($timeStr)")
            sb.appendLine()

            if (msg.attachments.isNotEmpty()) {
                sb.appendLine("**Attachments:**")
                msg.attachments.forEach { att ->
                    sb.appendLine("- `${att.name}` (${att.formattedSize})")
                }
                sb.appendLine()
            }

            val thinking = msg.thinking?.trim()
            if (!thinking.isNullOrEmpty()) {
                sb.appendLine("<details>")
                sb.appendLine("<summary>Thinking</summary>")
                sb.appendLine()
                sb.appendLine(thinking)
                sb.appendLine()
                sb.appendLine("</details>")
                sb.appendLine()
            }

            if (msg.content.isNotBlank()) {
                sb.appendLine(msg.content.trimEnd())
                sb.appendLine()
            }

            if (msg.steps.isNotEmpty()) {
                sb.appendLine("<details>")
                sb.appendLine("<summary>Steps (${msg.steps.size})</summary>")
                sb.appendLine()
                msg.steps.forEach { step ->
                    val detailSuffix = step.detail?.takeIf { it.isNotBlank() }?.let { " — ${it.lines().firstOrNull()?.take(120) ?: ""}" } ?: ""
                    sb.appendLine("- **[${step.kind.name}]** ${step.title}$detailSuffix")
                }
                sb.appendLine()
                sb.appendLine("</details>")
                sb.appendLine()
            }

            sb.appendLine("---")
            sb.appendLine()
        }

        return sb.toString()
    }

    fun exportToDownloads(
        context: Context,
        title: String,
        workspacePath: String?,
        messages: List<ChatMessage>
    ): Result<File> = runCatching {
        val safeTitle = title
            .ifBlank { "chat" }
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "chat" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "Antigravity_${safeTitle}_${stamp}.md"
        val markdown = buildMarkdown(title, workspacePath, messages)

        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val primaryTarget = if (publicDownloads != null) {
            runCatching {
                if (!publicDownloads.exists()) publicDownloads.mkdirs()
                val out = File(publicDownloads, fileName)
                out.writeText(markdown, Charsets.UTF_8)
                out
            }.getOrNull()
        } else null

        if (primaryTarget != null) {
            return@runCatching primaryTarget
        }

        val fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!fallbackDir.exists()) fallbackDir.mkdirs()
        val fallbackOut = File(fallbackDir, fileName)
        fallbackOut.writeText(markdown, Charsets.UTF_8)
        fallbackOut
    }
}
