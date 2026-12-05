package id.vern.antigravity.util

import java.io.File

enum class PickerSortMode {
    NEWEST,
    NAME
}

object AttachmentBatchHelper {
    const val MAX_ATTACHMENTS = 25
    const val DIRECT_REFERENCE_SIZE_THRESHOLD_BYTES = 15L * 1024L * 1024L

    fun listDirectoryEntries(
        dir: File,
        query: String = "",
        sortMode: PickerSortMode = PickerSortMode.NEWEST
    ): List<File> {
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return emptyList()
        val raw = runCatching { dir.listFiles() }.getOrNull() ?: return emptyList()
        val trimmedQuery = query.trim().lowercase()

        val filtered = raw.filter { entry ->
            val name = entry.name
            if (name == "." || name == "..") return@filter false
            if (name.startsWith(".") && trimmedQuery.isEmpty()) return@filter false
            trimmedQuery.isEmpty() || name.lowercase().contains(trimmedQuery)
        }

        val dirs = filtered.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = filtered.filter { it.isFile }.let { list ->
            when (sortMode) {
                PickerSortMode.NEWEST -> list.sortedWith(
                    compareByDescending<File> { it.lastModified() }.thenBy { it.name.lowercase() }
                )
                PickerSortMode.NAME -> list.sortedBy { it.name.lowercase() }
            }
        }
        return dirs + files
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "csv" -> "text/csv"
            "txt", "log", "ini", "conf", "cfg" -> "text/plain"
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "yaml", "yml" -> "application/yaml"
            "kt", "kts" -> "text/x-kotlin"
            "java" -> "text/x-java-source"
            "py" -> "text/x-python"
            "js", "mjs", "cjs" -> "application/javascript"
            "ts", "tsx" -> "application/typescript"
            "jsx" -> "text/jsx"
            "c", "h" -> "text/x-c"
            "cpp", "cc", "cxx", "hpp" -> "text/x-c++"
            "rs" -> "text/x-rust"
            "go" -> "text/x-go"
            "sh", "bash", "zsh" -> "application/x-sh"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "zip" -> "application/zip"
            "tar" -> "application/x-tar"
            "gz" -> "application/gzip"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    fun selectFilesWithinLimit(
        candidates: List<File>,
        alreadyAttachedPaths: Set<String>,
        currentCount: Int,
        maxAttachments: Int = MAX_ATTACHMENTS
    ): Pair<List<File>, Boolean> {
        val remaining = (maxAttachments - currentCount).coerceAtLeast(0)
        val seenPaths = alreadyAttachedPaths.toMutableSet()
        val accepted = mutableListOf<File>()
        var hitLimit = false

        for (file in candidates) {
            if (!file.exists() || !file.isFile) continue
            val path = file.absolutePath
            if (!seenPaths.add(path)) continue
            if (accepted.size >= remaining) {
                hitLimit = true
                break
            }
            accepted.add(file)
        }
        return accepted to hitLimit
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(java.util.Locale.US, "%.2f GB", gb)
    }
}
