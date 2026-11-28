package id.vern.antigravity.util

import android.content.Context
import android.os.Environment
import id.vern.antigravity.nativebridge.NativeFileResolveResult
import id.vern.antigravity.nativebridge.RustTurboBridge
import java.io.File

object FileResolver {
    private val EXCLUDED_DIRS = setOf(
        ".git",
        "build",
        "node_modules",
        "target",
        ".gradle",
        ".idea",
        ".venv",
        "__pycache__",
        ".cxx",
        "dist"
    )

    internal fun searchRoot(dir: File, trimmed: String, targetName: String): File? {
        if (!dir.isDirectory) return null
        val candidate = File(dir, trimmed)
        if (candidate.isFile && candidate.exists()) return candidate
        return when (val res = RustTurboBridge.resolveFileInRoot(dir.absolutePath, trimmed, maxDepth = 8)) {
            is NativeFileResolveResult.Found -> File(res.path)
            NativeFileResolveResult.NotFound -> null
            NativeFileResolveResult.Unavailable -> {
                var normTarget = trimmed.replace('\\', '/').trim('/')
                while (normTarget.startsWith("./")) {
                    normTarget = normTarget.removePrefix("./")
                }
                if (normTarget.isEmpty()) return null
                val suffixNorm = "/$normTarget"
                val allowExcludedSegments = normTarget.split('/').filter { it.isNotEmpty() }.toSet()
                val allowDotDirs = allowExcludedSegments.any { it.startsWith(".") && it != "." && it != ".." }
                val maxDepth = 8
                val maxVisited = 25_000
                var visited = 0
                var basenameMatch: File? = null
                val queue = ArrayDeque<Pair<File, Int>>()
                queue.addLast(dir to 0)
                while (queue.isNotEmpty()) {
                    val (currentDir, depth) = queue.removeFirst()
                    if (depth >= maxDepth || visited >= maxVisited) continue
                    val children = currentDir.listFiles() ?: continue
                    for (entry in children) {
                        if (visited >= maxVisited) break
                        visited++
                        if (entry.isDirectory) {
                            val name = entry.name
                            if (!allowDotDirs && name.startsWith(".")) continue
                            if (name in EXCLUDED_DIRS && name !in allowExcludedSegments) continue
                            if (depth + 1 < maxDepth) {
                                queue.addLast(entry to (depth + 1))
                            }
                        } else if (entry.isFile) {
                            val normPath = entry.absolutePath.replace('\\', '/')
                            if (normPath.endsWith(suffixNorm)) {
                                return entry
                            }
                            if (basenameMatch == null && entry.name.equals(targetName, ignoreCase = true)) {
                                basenameMatch = entry
                            }
                        }
                    }
                }
                basenameMatch
            }
        }
    }

    fun resolveTargetFile(
        pathOrName: String,
        workspacePath: String?,
        projectList: List<File>,
        context: Context
    ): File? {
        val trimmed = pathOrName.trim().removeSurrounding("\"").removeSurrounding("'")
        if (trimmed.isBlank()) return null
        val direct = File(trimmed)
        if (direct.isAbsolute && direct.isFile && direct.exists()) {
            return direct
        }

        if (!workspacePath.isNullOrBlank()) {
            val found = searchRoot(File(workspacePath), trimmed, direct.name)
            if (found != null) return found
        }

        for (pDir in projectList) {
            val found = searchRoot(pDir, trimmed, direct.name)
            if (found != null) return found
        }

        val commonRoots = listOfNotNull(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            File(context.filesDir, "projects"),
            File(context.filesDir, "home")
        )
        for (root in commonRoots) {
            val found = searchRoot(root, trimmed, direct.name)
            if (found != null) return found
        }

        return direct
    }
}
