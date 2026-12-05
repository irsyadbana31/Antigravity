package id.vern.antigravity.ui.components

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.vern.antigravity.R
import id.vern.antigravity.util.AttachmentBatchHelper
import id.vern.antigravity.util.PickerSortMode
import java.io.File

private data class QuickLocation(
    val labelRes: Int,
    val dir: File
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiFilePickerSheet(
    workspacePath: String,
    alreadyAttachedPaths: Set<String>,
    currentAttachmentCount: Int,
    maxAttachments: Int = AttachmentBatchHelper.MAX_ATTACHMENTS,
    onFilesSelected: (List<File>) -> Unit,
    onOpenSystemPicker: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val downloadDir = remember {
        runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }
            .getOrNull() ?: File("/storage/emulated/0/Download")
    }
    val storageRoot = remember {
        runCatching { Environment.getExternalStorageDirectory() }
            .getOrNull() ?: File("/storage/emulated/0")
    }
    val homeDir = remember { File(context.filesDir, "home") }
    val workspaceDir = remember(workspacePath) {
        if (workspacePath.isNotBlank()) File(workspacePath).takeIf { it.isDirectory } else null
    }

    val quickLocations = remember(workspaceDir, downloadDir, storageRoot, homeDir) {
        buildList {
            if (workspaceDir != null) add(QuickLocation(R.string.picker_tab_workspace, workspaceDir))
            if (downloadDir.exists()) add(QuickLocation(R.string.picker_tab_download, downloadDir))
            if (storageRoot.exists()) add(QuickLocation(R.string.picker_tab_storage, storageRoot))
            if (homeDir.exists()) add(QuickLocation(R.string.picker_tab_home, homeDir))
        }
    }

    val initialDir = remember(workspaceDir, downloadDir, homeDir) {
        when {
            downloadDir.exists() && downloadDir.canRead() -> downloadDir
            workspaceDir != null && workspaceDir.canRead() -> workspaceDir
            homeDir.exists() -> homeDir
            else -> storageRoot
        }
    }

    var isRecentMode by remember { mutableStateOf(true) }
    var currentDir by remember { mutableStateOf(initialDir) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(PickerSortMode.NEWEST) }
    val selectedFiles = remember { mutableStateMapOf<String, File>() }

    val recentRoots = remember(downloadDir, storageRoot, workspaceDir, homeDir) {
        listOfNotNull(
            downloadDir,
            File(storageRoot, "Documents"),
            File(storageRoot, "Pictures/Screenshots"),
            File(storageRoot, "DCIM/Screenshots"),
            File(storageRoot, "DCIM/Camera"),
            File(storageRoot, "Pictures"),
            workspaceDir,
            homeDir
        ).filter { it.exists() && it.isDirectory && it.canRead() }
    }

    var recentFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var isLoadingRecent by remember { mutableStateOf(false) }

    LaunchedEffect(isRecentMode, searchQuery, recentRoots) {
        if (isRecentMode) {
            isLoadingRecent = true
            val scanned = withContext(Dispatchers.IO) {
                AttachmentBatchHelper.listRecentFiles(recentRoots, query = searchQuery)
            }
            recentFiles = scanned
            isLoadingRecent = false
        }
    }

    val remainingSlots = (maxAttachments - currentAttachmentCount).coerceAtLeast(0)
    val folderEntries = remember(isRecentMode, currentDir, searchQuery, sortMode) {
        if (isRecentMode) emptyList()
        else AttachmentBatchHelper.listDirectoryEntries(currentDir, searchQuery, sortMode)
    }
    val entries = if (isRecentMode) recentFiles else folderEntries
    val selectableFolderFiles = remember(entries, alreadyAttachedPaths) {
        entries.filter { it.isFile && it.absolutePath !in alreadyAttachedPaths }
    }
    val allFolderFilesSelected = selectableFolderFiles.isNotEmpty() &&
        selectableFolderFiles.all { it.absolutePath in selectedFiles }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.picker_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = onOpenSystemPicker,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.picker_system_btn),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isRecentMode) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (isRecentMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            isRecentMode = true
                            searchQuery = ""
                        }
                ) {
                    Text(
                        text = stringResource(R.string.picker_tab_recent),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isRecentMode) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isRecentMode) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                quickLocations.forEach { loc ->
                    val isActive = !isRecentMode && currentDir.absolutePath == loc.dir.absolutePath
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                isRecentMode = false
                                currentDir = loc.dir
                                searchQuery = ""
                            }
                    ) {
                        Text(
                            text = stringResource(loc.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.picker_search_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.5.sp
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { searchQuery = "" }
                            )
                        }
                    }
                }

                if (!isRecentMode) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                sortMode = if (sortMode == PickerSortMode.NEWEST) PickerSortMode.NAME else PickerSortMode.NEWEST
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Sort,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(
                                    if (sortMode == PickerSortMode.NEWEST) R.string.picker_sort_newest else R.string.picker_sort_name
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                val parent = if (!isRecentMode) currentDir.parentFile else null
                if (parent != null && parent.canRead()) {
                    IconButton(
                        onClick = {
                            currentDir = parent
                            searchQuery = ""
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = if (isRecentMode) stringResource(R.string.picker_recent_subtitle) else currentDir.absolutePath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (selectableFolderFiles.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            if (allFolderFilesSelected) {
                                selectableFolderFiles.forEach { selectedFiles.remove(it.absolutePath) }
                            } else {
                                for (f in selectableFolderFiles) {
                                    if (selectedFiles.size >= remainingSlots) break
                                    selectedFiles[f.absolutePath] = f
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (allFolderFilesSelected) R.string.picker_deselect_all else R.string.picker_select_all
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

            if (isRecentMode && isLoadingRecent && entries.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.picker_loading_recent),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (entries.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.picker_empty_folder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onOpenSystemPicker,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.picker_system_btn),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 360.dp)
                ) {
                    items(entries, key = { it.absolutePath }) { entry ->
                        if (entry.isDirectory) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        currentDir = entry
                                        searchQuery = ""
                                    }
                                    .padding(horizontal = 4.dp, vertical = 9.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            val path = entry.absolutePath
                            val isAlreadyAttached = path in alreadyAttachedPaths
                            val isChecked = path in selectedFiles
                            val canSelectMore = isChecked || selectedFiles.size < remainingSlots

                            val toggleSelection = {
                                if (!isAlreadyAttached) {
                                    if (isChecked) {
                                        selectedFiles.remove(path)
                                    } else if (canSelectMore) {
                                        selectedFiles[path] = entry
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (isAlreadyAttached) 0.48f else 1f)
                                    .clickable(enabled = !isAlreadyAttached && canSelectMore) { toggleSelection() }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked || isAlreadyAttached,
                                    onCheckedChange = if (!isAlreadyAttached && canSelectMore) {
                                        { toggleSelection() }
                                    } else null,
                                    modifier = Modifier.size(34.dp)
                                )
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sizeText = AttachmentBatchHelper.formatFileSize(entry.length())
                                    val subLabel = if (isRecentMode) {
                                        val rel = AttachmentBatchHelper.formatRelativeParent(entry, storageRoot.absolutePath)
                                        if (rel.isNotBlank()) "$sizeText · $rel" else sizeText
                                    } else {
                                        sizeText
                                    }
                                    Text(
                                        text = subLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isAlreadyAttached) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = stringResource(R.string.picker_already_attached),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                val leftCount = (remainingSlots - selectedFiles.size).coerceAtLeast(0)
                Text(
                    text = stringResource(R.string.picker_selected_summary, selectedFiles.size, leftCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onFilesSelected(selectedFiles.values.toList())
                        onDismissRequest()
                    },
                    enabled = selectedFiles.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.picker_attach_n, selectedFiles.size),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
