package id.vern.antigravity.ui.components

import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.vern.antigravity.R
import id.vern.antigravity.data.ChangedFileItem
import id.vern.antigravity.ui.theme.AntigravityGreen
import id.vern.antigravity.ui.theme.AntigravityRed
import id.vern.antigravity.viewmodel.AntigravityViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class SelectedGitFileDiff(
    val fullRelPath: String,
    val fileName: String,
    val file: File,
    val originalText: String,
    val modifiedText: String
)

/**
 * Mini Git Panel for WorkspaceScreen: shows active branch, changed files list,
 * 1-tap DiffViewer per file, plus quick `git pull` and `git diff` buttons.
 */
@Composable
fun MiniGitPanel(
    viewModel: AntigravityViewModel,
    onOpenInEditor: (File) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspacePath by viewModel.currentWorkspacePath.collectAsStateWithLifecycle()
    val changedFiles by viewModel.gitChangedFiles.collectAsStateWithLifecycle()

    var branchName by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }
    var isPulling by remember { mutableStateOf(false) }
    var isLoadingFullDiff by remember { mutableStateOf(false) }
    var pullOutput by remember { mutableStateOf<String?>(null) }
    var pullSuccess by remember { mutableStateOf(true) }
    var fullDiffText by remember { mutableStateOf<String?>(null) }
    var selectedFileDiff by remember { mutableStateOf<SelectedGitFileDiff?>(null) }
    var isOpeningFileDiff by remember { mutableStateOf(false) }

    val isGitRepo = remember(workspacePath) {
        val dir = workspacePath?.let { File(it) }
        dir != null && dir.exists() && File(dir, ".git").exists()
    }

    fun refreshAll() {
        if (!isGitRepo) return
        scope.launch {
            isRefreshing = true
            branchName = viewModel.fetchGitBranch(context, workspacePath)
            viewModel.clearGitDiffCache()
            viewModel.fetchGitChangedFiles(context, workspacePath)
            isRefreshing = false
        }
    }

    LaunchedEffect(workspacePath) {
        selectedFileDiff = null
        fullDiffText = null
        pullOutput = null
        if (isGitRepo) {
            refreshAll()
        } else {
            branchName = ""
        }
    }

    val activeFileDiff = selectedFileDiff
    if (activeFileDiff != null) {
        DiffViewer(
            fileName = activeFileDiff.fileName,
            originalText = activeFileDiff.originalText,
            modifiedText = activeFileDiff.modifiedText,
            onApplyChanges = {
                selectedFileDiff = null
                onOpenInEditor(activeFileDiff.file)
            },
            onDiscardChanges = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            if (activeFileDiff.originalText.isNotEmpty() || activeFileDiff.file.exists()) {
                                activeFileDiff.file.writeText(activeFileDiff.originalText)
                            }
                        }
                    }
                    selectedFileDiff = null
                    refreshAll()
                    Toast.makeText(
                        context,
                        context.getString(R.string.git_panel_discarded, activeFileDiff.fileName),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onBack = { selectedFileDiff = null },
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header: repo/branch + quick actions
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = workspacePath?.let { File(it).name } ?: stringResource(R.string.git_panel_no_workspace),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isGitRepo) {
                                stringResource(
                                    R.string.git_panel_branch_summary,
                                    branchName.ifBlank { "HEAD" },
                                    changedFiles.size
                                )
                            } else {
                                stringResource(R.string.git_panel_not_a_repo)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { refreshAll() },
                        enabled = isGitRepo && !isRefreshing,
                        modifier = Modifier.size(34.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.common_refresh),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (isGitRepo) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isPulling = true
                                    pullOutput = null
                                    val (ok, output) = viewModel.runGitPull(context, workspacePath)
                                    pullSuccess = ok
                                    pullOutput = output
                                    branchName = viewModel.fetchGitBranch(context, workspacePath)
                                    isPulling = false
                                }
                            },
                            enabled = !isPulling,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            if (isPulling) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "git pull",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (fullDiffText != null) {
                                    fullDiffText = null
                                } else {
                                    scope.launch {
                                        isLoadingFullDiff = true
                                        val diff = viewModel.fetchFullGitDiff(context, workspacePath)
                                        fullDiffText = diff.ifBlank { context.getString(R.string.git_panel_no_diff) }
                                        isLoadingFullDiff = false
                                    }
                                }
                            },
                            enabled = !isLoadingFullDiff,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            if (isLoadingFullDiff) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Difference,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (fullDiffText != null) stringResource(R.string.git_panel_hide_diff) else "git diff",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))

        // Optional git pull output banner
        val pullText = pullOutput
        if (!pullText.isNullOrBlank()) {
            val accent = if (pullSuccess) AntigravityGreen else AntigravityRed
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = pullText.take(400),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { pullOutput = null },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.common_close),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // Full unified diff viewer when toggled
        val unifiedDiff = fullDiffText
        if (unifiedDiff != null) {
            val hScroll = rememberScrollState()
            val vScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(vScroll)
                    .horizontalScroll(hScroll)
                    .padding(10.dp)
            ) {
                unifiedDiff.lines().forEach { line ->
                    val lineColor = when {
                        line.startsWith("+") && !line.startsWith("+++") -> AntigravityGreen
                        line.startsWith("-") && !line.startsWith("---") -> AntigravityRed
                        line.startsWith("@@") -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = lineColor
                    )
                }
            }
            return
        }

        if (!isGitRepo) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.git_panel_not_a_repo_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return
        }

        if (isOpeningFileDiff) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            return
        }

        if (changedFiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.git_panel_clean_tree),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(
                    items = changedFiles,
                    key = { "${it.relativePath}/${it.name}" }
                ) { item: ChangedFileItem ->
                    val fullRel = if (item.relativePath.isBlank()) item.name else "${item.relativePath}/${item.name}"
                    val badgeColor = when {
                        item.statusCode.contains("D") -> AntigravityRed
                        item.statusCode.contains("A") || item.statusCode.contains("?") -> AntigravityGreen
                        else -> Color(0xFFF59E0B)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val root = workspacePath?.let { File(it) } ?: return@clickable
                                val targetFile = File(root, fullRel)
                                scope.launch {
                                    isOpeningFileDiff = true
                                    val headContent = viewModel.fetchGitHeadFileContent(context, workspacePath, fullRel)
                                    val currentContent = withContext(Dispatchers.IO) {
                                        if (targetFile.exists() && targetFile.isFile) {
                                            runCatching { targetFile.readText() }.getOrDefault("")
                                        } else ""
                                    }
                                    selectedFileDiff = SelectedGitFileDiff(
                                        fullRelPath = fullRel,
                                        fileName = item.name,
                                        file = targetFile,
                                        originalText = headContent,
                                        modifiedText = currentContent
                                    )
                                    isOpeningFileDiff = false
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = item.statusCode.take(2),
                                    color = badgeColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.relativePath.isNotBlank()) {
                                    Text(
                                        text = item.relativePath,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.Difference,
                                contentDescription = stringResource(R.string.git_panel_open_diff),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
