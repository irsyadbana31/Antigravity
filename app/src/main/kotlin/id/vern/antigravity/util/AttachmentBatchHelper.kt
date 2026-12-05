package id.vern.antigravity.util

import java.io.File

enum class PickerSortMode {
    NEWEST,
    NAME
}

object AttachmentBatchHelper {
    const val MAX_ATTACHMENTS = 25
    const val DIRECT_REFERENCE_SIZE_THRESHOLD_BYTES = 15L * 1024L * 1024L
    private val IGNORED_RECENT_DIRS = setOf(
        ".git", "node_modules", "build", "target", ".gradle", "Android",
        ".thumbnails", "__pycache__", ".cache", "cache", "tmp", "usr", "engine"
    )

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

    fun listRecentFiles(
        roots: List<File>,
        query: String = "",
        limit: Int = 80,
        maxDepth: Int = 3,
        maxVisitedEntries: Int = 2500
    ): List<File> {
        val trimmedQuery = query.trim().lowercase()
        val queue = ArrayDeque<Pair<File, Int>>()
        val seenDirs = HashSet<String>()
        val seenFiles = HashSet<String>()
        val collected = mutableListOf<File>()

        for (root in roots) {
            if (!root.exists() || !root.isDirectory || !root.canRead()) continue
            val key = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
            if (seenDirs.add(key)) {
                queue.addLast(root to 0)
            }
        }

        var visited = 0
        while (queue.isNotEmpty() && visited < maxVisitedEntries) {
            val (dir, depth) = queue.removeFirst()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (entry in children) {
                visited++
                val name = entry.name
                if (name == "." || name == "..") continue
                if (entry.isDirectory) {
                    if (depth >= maxDepth) continue
                    if (name.startsWith(".") || name in IGNORED_RECENT_DIRS) continue
                    val dirKey = runCatching { entry.canonicalPath }.getOrElse { entry.absolutePath }
                    if (seenDirs.add(dirKey) && entry.canRead()) {
                        queue.addLast(entry to (depth + 1))
                    }
                } else if (entry.isFile && entry.canRead()) {
                    if (name.startsWith(".") && trimmedQuery.isEmpty()) continue
                    if (trimmedQuery.isNotEmpty() && !name.lowercase().contains(trimmedQuery)) continue
                    val fileKey = runCatching { entry.canonicalPath }.getOrElse { entry.absolutePath }
                    if (seenFiles.add(fileKey)) {
                        collected.add(entry)
                    }
                }
                if (visited >= maxVisitedEntries) break
            }
        }

        return collected
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name.lowercase() })
            .take(limit)
    }

    fun formatRelativeParent(
        file: File,
        storageRootPath: String = "/storage/emulated/0"
    ): String {
        val parentPath = file.parentFile?.absolutePath ?: return ""
        val cleanRoot = storageRootPath.trimEnd('/')
        if (cleanRoot.isNotEmpty()) {
            if (parentPath == cleanRoot) return "Storage"
            val prefix = "$cleanRoot/"
            if (parentPath.startsWith(prefix)) {
                return parentPath.removePrefix(prefix)
            }
        }
        return file.parentFile?.name.orEmpty()
    }
}
