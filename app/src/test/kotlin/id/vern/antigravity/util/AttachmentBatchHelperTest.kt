package id.vern.antigravity.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AttachmentBatchHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun selectFilesWithinLimit_deduplicatesSkipsDirsAndCapsAtMax() {
        val dir = tempFolder.newFolder("sub")
        val f1 = tempFolder.newFile("a.txt")
        val f2 = tempFolder.newFile("b.txt")
        val f3 = tempFolder.newFile("c.txt")
        val f4 = tempFolder.newFile("d.txt")

        // Already attached f1, duplicate f2 in candidates, plus a directory
        val (accepted, hitLimit) = AttachmentBatchHelper.selectFilesWithinLimit(
            candidates = listOf(dir, f1, f2, f2, f3, f4),
            alreadyAttachedPaths = setOf(f1.absolutePath),
            currentCount = 23,
            maxAttachments = 25
        )

        assertEquals(listOf(f2, f3), accepted)
        assertTrue(hitLimit)

        val (underLimit, noLimit) = AttachmentBatchHelper.selectFilesWithinLimit(
            candidates = listOf(f2, f3),
            alreadyAttachedPaths = emptySet(),
            currentCount = 0,
            maxAttachments = 25
        )
        assertEquals(listOf(f2, f3), underLimit)
        assertFalse(noLimit)
    }

    @Test
    fun listDirectoryEntries_sortsFoldersFirstAndFiltersByQuery() {
        val root = tempFolder.newFolder("browse")
        val zFolder = File(root, "z_dir").apply { mkdirs() }
        val aFolder = File(root, "a_dir").apply { mkdirs() }
        val oldFile = File(root, "beta.log").apply {
            writeText("old")
            setLastModified(1_000L)
        }
        val newFile = File(root, "alpha.kt").apply {
            writeText("new")
            setLastModified(5_000L)
        }
        File(root, ".hidden").writeText("secret")

        val newestOrder = AttachmentBatchHelper.listDirectoryEntries(root, "", PickerSortMode.NEWEST)
        assertEquals(listOf(aFolder, zFolder, newFile, oldFile), newestOrder)

        val nameOrder = AttachmentBatchHelper.listDirectoryEntries(root, "", PickerSortMode.NAME)
        assertEquals(listOf(aFolder, zFolder, newFile, oldFile), nameOrder)

        val filtered = AttachmentBatchHelper.listDirectoryEntries(root, "beta", PickerSortMode.NEWEST)
        assertEquals(listOf(oldFile), filtered)
    }

    @Test
    fun guessMimeType_handlesCommonCodeAndDocExtensions() {
        assertEquals("image/png", AttachmentBatchHelper.guessMimeType("screenshot.PNG"))
        assertEquals("application/pdf", AttachmentBatchHelper.guessMimeType("report.pdf"))
        assertEquals("text/x-kotlin", AttachmentBatchHelper.guessMimeType("MainActivity.kt"))
        assertEquals("application/json", AttachmentBatchHelper.guessMimeType("settings.json"))
        assertEquals("application/octet-stream", AttachmentBatchHelper.guessMimeType("archive.unknownbin"))
    }

    @Test
    fun listRecentFiles_aggregatesNewestAcrossRootsAndSkipsIgnoredDirs() {
        val storage = tempFolder.newFolder("storage_emulated_0")
        val download = File(storage, "Download").apply { mkdirs() }
        val screenshots = File(storage, "Pictures/Screenshots").apply { mkdirs() }
        val ignoredGit = File(download, ".git").apply { mkdirs() }
        val ignoredNode = File(download, "node_modules").apply { mkdirs() }

        val oldest = File(download, "old_report.pdf").apply {
            writeText("old")
            setLastModified(1_000L)
        }
        val mid = File(screenshots, "shot_1.png").apply {
            writeText("mid")
            setLastModified(5_000L)
        }
        val newest = File(download, "latest_log.txt").apply {
            writeText("new")
            setLastModified(9_000L)
        }
        File(ignoredGit, "config").apply {
            writeText("git")
            setLastModified(99_000L)
        }
        File(ignoredNode, "pkg.json").apply {
            writeText("nm")
            setLastModified(99_000L)
        }

        val recent = AttachmentBatchHelper.listRecentFiles(
            roots = listOf(download, screenshots, download),
            limit = 2
        )
        assertEquals(listOf(newest, mid), recent)

        val filtered = AttachmentBatchHelper.listRecentFiles(
            roots = listOf(download, screenshots),
            query = "report"
        )
        assertEquals(listOf(oldest), filtered)

        assertEquals("Download", AttachmentBatchHelper.formatRelativeParent(newest, storage.absolutePath))
        assertEquals("Pictures/Screenshots", AttachmentBatchHelper.formatRelativeParent(mid, storage.absolutePath))
    }
}
