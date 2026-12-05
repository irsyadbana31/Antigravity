package id.vern.antigravity.viewmodel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.isActive
import id.vern.antigravity.AntigravityApp
import id.vern.antigravity.R
import id.vern.antigravity.data.AccentColor
import id.vern.antigravity.data.AppearanceConfig
import id.vern.antigravity.data.AttachedFile
import id.vern.antigravity.data.ChatMessage
import id.vern.antigravity.data.QueuedMessage
import id.vern.antigravity.data.RunningTask
import id.vern.antigravity.data.RunningSubagent
import id.vern.antigravity.data.DaemonTask
import id.vern.antigravity.data.AgentExecutionStep
import id.vern.antigravity.data.AgentStepKind
import id.vern.antigravity.data.ChangedFileDetail
import id.vern.antigravity.data.ChangedFileItem
import id.vern.antigravity.data.OpenTab
import id.vern.antigravity.data.ArtifactFileItem
import id.vern.antigravity.data.TurnFileChanges
import id.vern.antigravity.data.EngineStatus
import id.vern.antigravity.data.ExecutionLogEntry
import id.vern.antigravity.data.MessageRole
import id.vern.antigravity.data.MessageStatus
import id.vern.antigravity.data.ProjectSortOrder
import id.vern.antigravity.data.ThemeMode
import id.vern.antigravity.data.ThemePreset
import id.vern.antigravity.data.UserQuotaSummary
import id.vern.antigravity.data.CodeAssistTier
import id.vern.antigravity.data.CliSlashCommand
import id.vern.antigravity.data.ModelAvailability
import id.vern.antigravity.data.SlashAction
import id.vern.antigravity.data.SlashCommandParser
import id.vern.antigravity.data.SYSTEM_SLASH_COMMANDS
import id.vern.antigravity.data.mergeDynamicSlashActions
import id.vern.antigravity.service.AgentCompletionNotification
import id.vern.antigravity.service.AgyModelsService
import id.vern.antigravity.service.CliModel
import id.vern.antigravity.service.CloudCodeQuotaService
import id.vern.antigravity.service.ConversationTitleGenerator
import id.vern.antigravity.service.PermissionConfigService
import id.vern.antigravity.service.PermissionGrantsState
import id.vern.antigravity.service.PermissionRule
import id.vern.antigravity.service.RuleConfigService
import id.vern.antigravity.service.RuleItem
import id.vern.antigravity.service.McpConfigService
import id.vern.antigravity.service.McpServerItem
import id.vern.antigravity.service.PerformanceModeController
import id.vern.antigravity.service.PerformanceStatusSnapshot
import id.vern.antigravity.service.WakeLockHolder
import id.vern.antigravity.service.TerminalLine
import id.vern.antigravity.service.TerminalSessionManager
import id.vern.antigravity.executor.AcpSessionPool
import id.vern.antigravity.executor.AcpStreamEvent
import id.vern.antigravity.executor.EngineExecutor
import id.vern.antigravity.gateway.RishHelper
import id.vern.antigravity.gateway.ShizukuBackend
import id.vern.antigravity.gateway.ShizukuManager
import id.vern.antigravity.gateway.ShizukuStatusSnapshot
import id.vern.antigravity.install.BootstrapInstaller
import id.vern.antigravity.install.CoreUpdateManager
import id.vern.antigravity.install.CoreUpdateInfo
import id.vern.antigravity.nativebridge.RustTurboBridge
import id.vern.antigravity.oauth.OAuthManager
import id.vern.antigravity.oauth.AccountManager
import id.vern.antigravity.oauth.StoredAccount
import id.vern.antigravity.service.CoreServerService
import id.vern.antigravity.util.AppLogger
import id.vern.antigravity.util.AppUpdateState
import id.vern.antigravity.util.OemBackgroundProfile
import id.vern.antigravity.util.PermissionHelper
import id.vern.antigravity.util.UpdateChecker
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.provider.DocumentsContract
import android.util.Log
import android.system.Os
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class CoreEngineUpdateState(
    val isChecking: Boolean = false,
    val currentVersion: String = "",
    val latestVersion: String? = null,
    val isUpdateAvailable: Boolean = false,
    val downloadUrl: String? = null,
    val lastCheckedTime: Long = 0L,
    val error: String? = null
)

data class CustomizationInstallProgress(
    val title: String,
    val command: String,
    val lines: List<TerminalLine> = emptyList(),
    val isRunning: Boolean = true,
    val isSuccess: Boolean? = null
)

data class ConversationSummary(
    val id: String,
    val title: String,
    val timestamp: Long,
    val messageCount: Int,
    val isPinned: Boolean = false,
    val projectPath: String? = null,
    val cliSessionId: String? = null,
    val isCustomTitle: Boolean = false
)

data class CustomizationItem(
    val id: String,
    val name: String,
    val description: String,
    val type: String,
    val isBuiltIn: Boolean = false,
    val path: String? = null
)

data class SkillCatalogueItem(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val isPlugin: Boolean = false,
    val defaultPrompt: String = "",
    val repoUrl: String = "",
    val subPath: String? = null
)

data class DiscoveredRepoSkill(
    val id: String,
    val name: String,
    val description: String,
    val subPath: String,
    val isSelected: Boolean = true
)

data class CustomizationRepoTrack(
    val id: String,
    val name: String,
    val repoUrl: String,
    val isPlugin: Boolean = false,
    val subPath: String? = null,
    val installedSha: String = "",
    val remoteSha: String? = null,
    val lastChecked: Long = 0L,
    val hasUpdate: Boolean = false
)

data class TokenUsageStats(
    val rulesTokens: Int,
    val rulesBreakdowns: List<Pair<String, Int>>,
    val skillsTokens: Int,
    val skillsBreakdowns: List<Pair<String, Int>>,
    val totalLimit: Int = 20000
)

data class BackgroundHealthSnapshot(
    val batteryUnrestricted: Boolean = true,
    val backgroundRestricted: Boolean = false,
    val serviceRunning: Boolean = false,
    val wakeLockHeld: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val agentTurnActive: Boolean = false,
    val keepBackgroundAlive: Boolean = false,
    val oemProfile: OemBackgroundProfile = PermissionHelper.detectOemBackgroundProfile()
)

class AntigravityViewModel : ViewModel() {

    companion object {
        const val PREFS_NAME = "antigravity_prefs"
        const val KEY_THEME_MODE = "ag_theme_mode"
        const val KEY_ACCENT_COLOR = "ag_accent_color"
        const val KEY_WORKSPACE_PATH = "ag_workspace_path"
        const val KEY_SELECTED_MODEL = "ag_selected_model"
        const val KEY_SELECTED_MODEL_CLI_ID = "ag_selected_model_cli_id"
        const val KEY_ORCHESTRATOR_PLANNER_CLI_ID = "ag_orchestrator_planner_cli_id"
        const val KEY_ORCHESTRATOR_EXECUTOR_CLI_ID = "ag_orchestrator_executor_cli_id"
        const val KEY_CLI_MODELS_JSON = "ag_cli_models_json"
        const val KEY_CLI_MODELS_FETCHED_AT = "ag_cli_models_fetched_at"
        const val KEY_CLI_SLASH_COMMANDS = "ag_cli_slash_commands"
        const val KEY_CLI_SLASH_VERSION = "ag_cli_slash_version"
        const val KEY_CLI_SLASH_FETCHED_AT = "ag_cli_slash_fetched_at"
        const val SLASH_REFRESH_MIN_INTERVAL_MS = 30_000L
        const val CLI_MODELS_THROTTLE_MS = 10L * 60L * 1000L
        const val KEY_THINKING_BUDGET = "ag_thinking_budget"
        const val KEY_VERBOSE_THINKING = "ag_verbose_thinking"
        const val KEY_NOTIFY_ON_COMPLETION = "ag_notify_on_completion"
        const val KEY_KEEP_BACKGROUND_ALIVE = "ag_keep_background_alive"
        const val KEY_CONVERSATION_WIDTH = "ag_conversation_width"
        const val KEY_THEME_PRESET = "ag_theme_preset"
        const val KEY_CUSTOM_THEME_BG = "ag_custom_theme_bg"
        const val KEY_CUSTOM_THEME_FG = "ag_custom_theme_fg"
        const val KEY_CUSTOM_THEME_ACCENT = "ag_custom_theme_accent"
        const val KEY_EDITOR_WORD_WRAP = "ag_editor_word_wrap"
        const val KEY_EDITOR_LINE_NUMBERS = "ag_editor_line_numbers"
        const val KEY_EDITOR_FONT_SIZE = "ag_editor_font_size"
        const val KEY_SKIP_PERMISSIONS = "ag_skip_permissions"
        const val KEY_PROJECT_SORT = "ag_project_sort"
        const val KEY_QUEUED_MESSAGES_MODE = "ag_queued_messages_mode"
        const val KEY_SECURITY_PRESET = "ag_security_preset"
        const val KEY_PLAN_REVIEW_POLICY = "ag_plan_review_policy"
        const val KEY_BROWSER_JS_POLICY = "ag_browser_js_policy"
        const val KEY_ENABLE_CREDIT_OVERAGES = "ag_enable_credit_overages"
        const val KEY_USER_PROJECTS = "ag_user_projects"
        const val KEY_CONVERSATION_HISTORY = "ag_conversation_history"
        const val KEY_LAST_ACTIVE_CONV_ID = "ag_last_active_conv_id"
        const val KEY_CUSTOMIZATION_TRACKING = "ag_customization_tracking"
        const val KEY_CUSTOMIZATION_LAST_CHECK = "ag_customization_last_check"
        const val QUOTA_AUTO_REFRESH_TTL_MS = 3L * 60L * 1000L
        const val MAX_ATTACHMENTS = id.vern.antigravity.util.AttachmentBatchHelper.MAX_ATTACHMENTS

        internal fun parseDaemonTasksJson(text: String): List<DaemonTask> {
            val tasks = mutableListOf<DaemonTask>()
            val array = JSONArray(text)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val triggerObj = obj.optJSONObject("trigger")
                val triggerType = triggerObj?.optString("type")?.ifBlank { null }
                    ?: obj.optString("trigger_type", "interval")
                val intervalSec = triggerObj?.optInt("interval_sec", -1)?.takeIf { it >= 0 }
                    ?: triggerObj?.optInt("delay_sec", -1)?.takeIf { it >= 0 }
                    ?: obj.optInt("interval", 0)
                val cron = triggerObj?.optString("cron")?.ifBlank { null }
                    ?: obj.optString("cron", "")
                val lastStatus = obj.optString("last_run_status")
                    .ifBlank { obj.optString("last_status", "idle") }
                val rawCmd = obj.optString("command")
                val rawPrompt = obj.optString("prompt")
                val cmdDisplay = when {
                    rawCmd.isNotBlank() -> rawCmd
                    rawPrompt.isNotBlank() -> "[AI] $rawPrompt"
                    else -> ""
                }
                tasks.add(
                    DaemonTask(
                        id = obj.optString("id", "task_$i"),
                        name = obj.optString("name", obj.optString("id", "Task")),
                        command = cmdDisplay,
                        triggerType = triggerType,
                        intervalSec = intervalSec,
                        cron = cron,
                        enabled = obj.optBoolean("enabled", true),
                        lastStatus = lastStatus
                    )
                )
            }
            return tasks
        }
    }

    private val projectWorkspaceDelegate = ProjectWorkspaceDelegate()
    private val conversationManagerDelegate = ConversationManagerDelegate()
    private val authDelegate = AuthDelegate()
    private val settingsPreferencesDelegate = SettingsPreferencesDelegate()
    private val customizationInstallerDelegate = CustomizationInstallerDelegate()
    private val customizationCatalogueDelegate = CustomizationCatalogueDelegate()

    private val mutableChatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = mutableChatMessages.asStateFlow()

    val conversationTitle: StateFlow<String> = conversationManagerDelegate.conversationTitle
    val activeConversationId: StateFlow<String?> = conversationManagerDelegate.activeConversationId
    val isConversationPinned: StateFlow<Boolean> = conversationManagerDelegate.isConversationPinned
    val conversationHistory: StateFlow<List<ConversationSummary>> = conversationManagerDelegate.conversationHistory

    val appearanceConfig: StateFlow<AppearanceConfig> = settingsPreferencesDelegate.appearanceConfig
    val workspacePath: StateFlow<String> = projectWorkspaceDelegate.workspacePath
    val selectedModel: StateFlow<String> = settingsPreferencesDelegate.selectedModel
    val selectedModelCliId: StateFlow<String?> = settingsPreferencesDelegate.selectedModelCliId
    val thinkingBudget: StateFlow<String> = settingsPreferencesDelegate.thinkingBudget
    val orchestratorConfig: StateFlow<id.vern.antigravity.service.OrchestratorConfig> = settingsPreferencesDelegate.orchestratorConfig
    val verboseThinking: StateFlow<Boolean> = settingsPreferencesDelegate.verboseThinking
    val notifyOnCompletion: StateFlow<Boolean> = settingsPreferencesDelegate.notifyOnCompletion
    val keepBackgroundAlive: StateFlow<Boolean> = settingsPreferencesDelegate.keepBackgroundAlive
    val performanceMode: StateFlow<Boolean> = settingsPreferencesDelegate.performanceMode
    val performanceStatus: StateFlow<PerformanceStatusSnapshot> = PerformanceModeController.status

    private val mutableIsRefreshingPerformance = MutableStateFlow(false)
    val isRefreshingPerformance: StateFlow<Boolean> = mutableIsRefreshingPerformance.asStateFlow()

    private val mutableBackgroundHealth = MutableStateFlow(BackgroundHealthSnapshot())
    val backgroundHealth: StateFlow<BackgroundHealthSnapshot> = mutableBackgroundHealth.asStateFlow()

    @Volatile
    private var lastActivityPausedAtMs: Long = 0L
    val conversationWidth: StateFlow<String> = settingsPreferencesDelegate.conversationWidth
    val themePreset: StateFlow<String> = settingsPreferencesDelegate.themePreset
    val customThemeBg: StateFlow<String> = settingsPreferencesDelegate.customThemeBg
    val customThemeFg: StateFlow<String> = settingsPreferencesDelegate.customThemeFg
    val customThemeAccent: StateFlow<String> = settingsPreferencesDelegate.customThemeAccent
    val editorWordWrap: StateFlow<Boolean> = settingsPreferencesDelegate.editorWordWrap
    val editorLineNumbers: StateFlow<Boolean> = settingsPreferencesDelegate.editorLineNumbers
    val editorFontSize: StateFlow<Int> = settingsPreferencesDelegate.editorFontSize
    val skipPermissions: StateFlow<Boolean> = settingsPreferencesDelegate.skipPermissions
    val queuedMessagesMode: StateFlow<String> = settingsPreferencesDelegate.queuedMessagesMode
    val securityPreset: StateFlow<String> = settingsPreferencesDelegate.securityPreset
    val planReviewPolicy: StateFlow<String> = settingsPreferencesDelegate.planReviewPolicy
    val browserJsPolicy: StateFlow<String> = settingsPreferencesDelegate.browserJsPolicy
    val enableCreditOverages: StateFlow<Boolean> = settingsPreferencesDelegate.enableCreditOverages
    val shizukuEnabled: StateFlow<Boolean> = settingsPreferencesDelegate.shizukuEnabled
    val shizukuBackend: StateFlow<ShizukuBackend> = settingsPreferencesDelegate.shizukuBackend
    val shizukuFallbackToShell: StateFlow<Boolean> = settingsPreferencesDelegate.shizukuFallbackToShell

    private val mutableShizukuStatus = MutableStateFlow(ShizukuStatusSnapshot())
    val shizukuStatus: StateFlow<ShizukuStatusSnapshot> = mutableShizukuStatus.asStateFlow()

    private val mutableIsTestingShizuku = MutableStateFlow(false)
    val isTestingShizuku: StateFlow<Boolean> = mutableIsTestingShizuku.asStateFlow()

    private val mutableShizukuLastTestOutput = MutableStateFlow<String?>(null)
    val shizukuLastTestOutput: StateFlow<String?> = mutableShizukuLastTestOutput.asStateFlow()

    private val mutableShizukuLastTestSuccess = MutableStateFlow<Boolean?>(null)
    val shizukuLastTestSuccess: StateFlow<Boolean?> = mutableShizukuLastTestSuccess.asStateFlow()
    val permissionState: StateFlow<PermissionGrantsState> = settingsPreferencesDelegate.permissionState
    val installedRulesList: StateFlow<List<RuleItem>> = settingsPreferencesDelegate.installedRulesList
    val mcpServers: StateFlow<List<McpServerItem>> = settingsPreferencesDelegate.mcpServers

    val isAuthenticating: StateFlow<Boolean> = authDelegate.isAuthenticating
    val authError: StateFlow<String?> = authDelegate.authError
    val showGoogleSignInDialog: StateFlow<Boolean> = authDelegate.showGoogleSignInDialog
    val pendingAuthUrl: StateFlow<String?> = authDelegate.pendingAuthUrl
    val userEmail: StateFlow<String?> = authDelegate.userEmail
    val userName: StateFlow<String> = authDelegate.userName
    val userPicture: StateFlow<String?> = authDelegate.userPicture
    val accounts: StateFlow<List<StoredAccount>> = authDelegate.accounts

    val projectList: StateFlow<List<File>> = projectWorkspaceDelegate.projectList
    val projectSortOrder: StateFlow<ProjectSortOrder> = projectWorkspaceDelegate.projectSortOrder

    val installedSkills: StateFlow<List<CustomizationItem>> = customizationCatalogueDelegate.installedSkills
    val installedPlugins: StateFlow<List<CustomizationItem>> = customizationCatalogueDelegate.installedPlugins
    val customizationTracks: StateFlow<Map<String, CustomizationRepoTrack>> = customizationCatalogueDelegate.customizationTracks
    val isCheckingCustomizationUpdates: StateFlow<Boolean> = customizationCatalogueDelegate.isCheckingCustomizationUpdates
    val skillsCatalogue: StateFlow<List<SkillCatalogueItem>> = customizationCatalogueDelegate.skillsCatalogue
    val pluginsCatalogue: StateFlow<List<SkillCatalogueItem>> = customizationCatalogueDelegate.pluginsCatalogue
    val isFetchingCatalogue: StateFlow<Boolean> = customizationCatalogueDelegate.isFetchingCatalogue
    val installingItemId: StateFlow<String?> = customizationCatalogueDelegate.installingItemId
    val tokenUsageStats: StateFlow<TokenUsageStats> = customizationCatalogueDelegate.tokenUsageStats

    val activeInstallProgress: StateFlow<CustomizationInstallProgress?> = customizationInstallerDelegate.activeInstallProgress
    val isInspectingRepo: StateFlow<Boolean> = customizationInstallerDelegate.isInspectingRepo
    val discoveredRepoSkills: StateFlow<List<DiscoveredRepoSkill>> = customizationInstallerDelegate.discoveredRepoSkills
    val repoInspectionError: StateFlow<String?> = customizationInstallerDelegate.repoInspectionError
    private val mutableAttachedFiles = MutableStateFlow<List<AttachedFile>>(emptyList())
    val attachedFiles: StateFlow<List<AttachedFile>> = mutableAttachedFiles.asStateFlow()

    private val mutableIsExecuting = MutableStateFlow(false)
    val isExecuting: StateFlow<Boolean> = mutableIsExecuting.asStateFlow()

    private val mutableIsGeneratingTitle = MutableStateFlow(false)
    val isGeneratingTitle: StateFlow<Boolean> = mutableIsGeneratingTitle.asStateFlow()

    private val mutableQueuedMessages = MutableStateFlow<List<QueuedMessage>>(emptyList())
    val queuedMessages: StateFlow<List<QueuedMessage>> = mutableQueuedMessages.asStateFlow()

    private val mutableActiveWorkingStatus = MutableStateFlow<String?>(null)
    val activeWorkingStatus: StateFlow<String?> = mutableActiveWorkingStatus.asStateFlow()

    private val mutableRunningTasks = MutableStateFlow<List<RunningTask>>(emptyList())
    val runningTasks: StateFlow<List<RunningTask>> = mutableRunningTasks.asStateFlow()

    private val mutableRunningSubagents = MutableStateFlow<List<RunningSubagent>>(emptyList())
    val runningSubagents: StateFlow<List<RunningSubagent>> = mutableRunningSubagents.asStateFlow()

    private val mutableDaemonTasks = MutableStateFlow<List<DaemonTask>>(emptyList())
    val daemonTasks: StateFlow<List<DaemonTask>> = mutableDaemonTasks.asStateFlow()

    private val mutableExecutionLogs = MutableStateFlow<List<ExecutionLogEntry>>(emptyList())
    val executionLogs: StateFlow<List<ExecutionLogEntry>> = mutableExecutionLogs.asStateFlow()

    private val editorSessionDelegate = EditorSessionDelegate()
    val openEditorTabs: StateFlow<List<OpenTab>> = editorSessionDelegate.openTabs
    val activeEditorTabId: StateFlow<String?> = editorSessionDelegate.activeTabId

    fun openFileInEditor(file: File) = editorSessionDelegate.openFile(file)
    fun closeEditorTab(tabId: String) = editorSessionDelegate.closeTab(tabId)
    fun selectEditorTab(tabId: String) = editorSessionDelegate.selectTab(tabId)
    fun updateEditorContent(tabId: String, newContent: String) = editorSessionDelegate.updateContent(tabId, newContent)
    fun setEditorTabDiffView(tabId: String, isDiff: Boolean) = editorSessionDelegate.setDiffView(tabId, isDiff)
    fun saveEditorTab(context: Context, tabId: String): Boolean = editorSessionDelegate.saveTab(context, tabId)

    private val artifactManagerDelegate = ArtifactManagerDelegate()
    val conversationArtifacts: StateFlow<List<ArtifactFileItem>> = artifactManagerDelegate.conversationArtifacts

    fun refreshConversationArtifacts(context: Context) {
        viewModelScope.launch {
            artifactManagerDelegate.refreshArtifacts(context, activeConversationId.value)
        }
    }

    private val gitStatusDelegate = GitStatusDelegate()
    val gitChangedFiles: StateFlow<List<ChangedFileItem>> = gitStatusDelegate.changedFiles
    val gitDiffCache: StateFlow<Map<String, String>> = gitStatusDelegate.diffCache
    val gitLoadingDiffs: StateFlow<Set<String>> = gitStatusDelegate.loadingDiffs

    suspend fun fetchGitChangedFiles(context: Context, workspacePath: String?): List<ChangedFileItem> =
        gitStatusDelegate.fetchGitChangedFiles(context, workspacePath)

    suspend fun fetchGitDiff(context: Context, workspacePath: String?, relativePath: String): String =
        gitStatusDelegate.fetchGitDiff(context, workspacePath, relativePath)

    suspend fun fetchGitBranch(context: Context, workspacePath: String?): String =
        gitStatusDelegate.fetchGitBranch(context, workspacePath)

    suspend fun fetchGitHeadFileContent(context: Context, workspacePath: String?, relativePath: String): String =
        gitStatusDelegate.fetchGitHeadFileContent(context, workspacePath, relativePath)

    suspend fun fetchFullGitDiff(context: Context, workspacePath: String?): String =
        gitStatusDelegate.fetchFullGitDiff(context, workspacePath)

    suspend fun runGitPull(context: Context, workspacePath: String?): Pair<Boolean, String> =
        gitStatusDelegate.runGitPull(context, workspacePath)

    fun clearGitDiffCache() = gitStatusDelegate.clearDiffCache()

    private val convIdToCliSessionId = java.util.concurrent.ConcurrentHashMap<String, String>()

    init {
        AppLogger.setHandler { tag, message, isError ->
            val entry = ExecutionLogEntry(
                tag = tag,
                message = message,
                isError = isError
            )
            mutableExecutionLogs.update { current ->
                val capacity = 1000
                if (current.size >= capacity) {
                    val dropCount = current.size - capacity + 1
                    ArrayList<ExecutionLogEntry>(capacity).apply {
                        addAll(current.subList(dropCount, current.size))
                        add(entry)
                    }
                } else {
                    ArrayList<ExecutionLogEntry>(current.size + 1).apply {
                        addAll(current)
                        add(entry)
                    }
                }
            }
        }
    }

    private val mutableEngineStatus = MutableStateFlow(EngineStatus())
    val engineStatus: StateFlow<EngineStatus> = mutableEngineStatus.asStateFlow()

    private val mutablePendingInputText = MutableStateFlow<String?>(null)
    val pendingInputText: StateFlow<String?> = mutablePendingInputText.asStateFlow()

    fun clearPendingInputText() {
        mutablePendingInputText.value = null
    }

    private val mutableIsBooting = MutableStateFlow(true)
    val isBooting: StateFlow<Boolean> = mutableIsBooting.asStateFlow()

    private val mutableSetupProgress = MutableStateFlow(0f)
    val setupProgress: StateFlow<Float> = mutableSetupProgress.asStateFlow()

    private val mutableBootStatusText = MutableStateFlow("Initializing Antigravity...")
    val bootStatusText: StateFlow<String> = mutableBootStatusText.asStateFlow()

    private val mutableBootError = MutableStateFlow<String?>(null)
    val bootError: StateFlow<String?> = mutableBootError.asStateFlow()

    private val mutableBootErrorDetail = MutableStateFlow<String?>(null)
    val bootErrorDetail: StateFlow<String?> = mutableBootErrorDetail.asStateFlow()

    private val mutableUserQuotaSummary = MutableStateFlow<UserQuotaSummary?>(null)
    val userQuotaSummary: StateFlow<UserQuotaSummary?> = mutableUserQuotaSummary.asStateFlow()

    @Volatile
    private var lastQuotaFetchedAtMs: Long = 0L

    private val mutableCodeAssistTier = MutableStateFlow<CodeAssistTier?>(null)
    val codeAssistTier: StateFlow<CodeAssistTier?> = mutableCodeAssistTier.asStateFlow()

    private val mutableIsQuotaLoading = MutableStateFlow(false)
    val isQuotaLoading: StateFlow<Boolean> = mutableIsQuotaLoading.asStateFlow()

    private val mutableQuotaErrorMessage = MutableStateFlow<String?>(null)
    val quotaErrorMessage: StateFlow<String?> = mutableQuotaErrorMessage.asStateFlow()

    private val mutableCliModels = MutableStateFlow<List<CliModel>>(emptyList())
    val cliModels: StateFlow<List<CliModel>> = mutableCliModels.asStateFlow()

    fun refreshCliModels(context: Context, force: Boolean = false) {
        viewModelScope.launch {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastFetch = prefs.getLong(KEY_CLI_MODELS_FETCHED_AT, 0L)
            if (!force && System.currentTimeMillis() - lastFetch < CLI_MODELS_THROTTLE_MS && mutableCliModels.value.isNotEmpty()) return@launch
            val result = AgyModelsService.fetchCliModels(context, force = force)
            if (result.models.isNotEmpty()) {
                adoptCliCatalog(context, result.models)
                val hasArgonInCli = result.models.any { CloudCodeQuotaService.isArgonModel(it.cliId, it.displayName) }
                val currentGroups = mutableUserQuotaSummary.value?.groups.orEmpty()
                val hasArgonGroup = currentGroups.any { it.displayName.contains("argon", ignoreCase = true) }
                if (hasArgonInCli && !hasArgonGroup) {
                    val refreshedQuota = CloudCodeQuotaService.fetchQuotaSummary(context, mutableCodeAssistTier.value)
                    if (refreshedQuota != null) {
                        mutableUserQuotaSummary.value = refreshedQuota
                    }
                }
            } else {
                val quotaFallback = mutableUserQuotaSummary.value?.pickerModels.orEmpty()
                if (mutableCliModels.value.isEmpty() && quotaFallback.isNotEmpty()) {
                    adoptCliCatalog(context, quotaFallback)
                    addLog("Models", "Adopted backend model catalog as fallback (${quotaFallback.size} models)")
                } else if (mutableCliModels.value.isNotEmpty()) {
                    addLog("Models", "CLI model query skipped or timed out, keeping active catalog (${mutableCliModels.value.size} models)")
                } else if (result.error != null) {
                    addLog("Models", "agy models failed: ${result.error}" + (result.detail?.let { " — $it" } ?: ""))
                }
            }
        }
    }

    private fun adoptCliCatalog(context: Context, models: List<CliModel>) {
        if (models.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        mutableCliModels.value = models
        prefs.edit()
            .putString(KEY_CLI_MODELS_JSON, AgyModelsService.encodeCliModels(models))
            .putLong(KEY_CLI_MODELS_FETCHED_AT, System.currentTimeMillis())
            .apply()
        reconcileSelectionWithCatalog(prefs, models)
        if (orchestratorConfig.value.isCustom) {
            id.vern.antigravity.service.OrchestratorConfigService.saveToSettingsFiles(
                context.applicationContext,
                orchestratorConfig.value,
                models
            )
        }
    }

    private fun reconcileSelectionWithCatalog(prefs: android.content.SharedPreferences, catalog: List<CliModel>) {
        if (catalog.isEmpty()) return
        val currentId = selectedModelCliId.value
        val currentName = selectedModel.value
        if (id.vern.antigravity.service.OrchestratorConfigService.isOrchestratorModel(currentId, currentName)) {
            val resolved = id.vern.antigravity.service.OrchestratorConfigService.resolveOrchestratorCliId(
                orchestratorConfig.value.plannerCliId,
                catalog
            )
            if (resolved != null) {
                settingsPreferencesDelegate.setSelectedModelDirect(id.vern.antigravity.service.OrchestratorConfigService.ORCHESTRATOR_MODEL_ID)
                settingsPreferencesDelegate.setSelectedModelCliIdDirect(resolved)
                settingsPreferencesDelegate.setThinkingBudgetDirect("")
                prefs.edit()
                    .putString(KEY_SELECTED_MODEL, id.vern.antigravity.service.OrchestratorConfigService.ORCHESTRATOR_MODEL_ID)
                    .putString(KEY_SELECTED_MODEL_CLI_ID, resolved)
                    .putString(KEY_THINKING_BUDGET, "")
                    .apply()
                return
            }
        }
        if (currentId != null && catalog.any { it.cliId == currentId }) return
        val family = catalog.filter { it.displayName == currentName }
        val adopted = when {
            family.isNotEmpty() -> family.firstOrNull { it.effort.equals(thinkingBudget.value, ignoreCase = true) }
                ?: family.firstOrNull { it.effort.isEmpty() }
                ?: family.firstOrNull()
            currentName.isBlank() -> defaultCatalogEntry(catalog)
            else -> null
        }
        settingsPreferencesDelegate.setSelectedModelCliIdDirect(adopted?.cliId)
        val editor = prefs.edit()
        if (adopted != null) {
            editor.putString(KEY_SELECTED_MODEL_CLI_ID, adopted.cliId)
            if (currentName.isBlank()) {
                settingsPreferencesDelegate.setSelectedModelDirect(adopted.displayName)
                settingsPreferencesDelegate.setThinkingBudgetDirect(adopted.effort)
                editor.putString(KEY_SELECTED_MODEL, adopted.displayName)
                editor.putString(KEY_THINKING_BUDGET, adopted.effort)
            }
        } else {
            editor.remove(KEY_SELECTED_MODEL_CLI_ID)
        }
        editor.apply()
        addLog("Model", "CLI catalog changed; stored model id reconciled to ${adopted?.cliId ?: "(CLI default)"}")
    }

    private fun defaultCatalogEntry(catalog: List<CliModel> = mutableCliModels.value): CliModel? {
        if (catalog.isEmpty()) return null
        return catalog.firstOrNull { it.isDefault }
            ?: catalog.firstOrNull { it.effort.equals("High", ignoreCase = true) }
            ?: catalog.firstOrNull { it.effort.isEmpty() }
            ?: catalog.firstOrNull()
    }

    fun refreshUserQuota(context: Context) = refreshUserQuota(context, minIntervalMs = 0L)

    fun refreshUserQuota(context: Context, minIntervalMs: Long) {
        if (minIntervalMs > 0L &&
            mutableUserQuotaSummary.value != null &&
            (System.currentTimeMillis() - lastQuotaFetchedAtMs) in 0L until minIntervalMs
        ) {
            return
        }
        viewModelScope.launch {
            mutableIsQuotaLoading.value = true
            mutableQuotaErrorMessage.value = null
            try {
                val tier = CloudCodeQuotaService.fetchCodeAssistTier(context)
                val quota = CloudCodeQuotaService.fetchQuotaSummary(context, tier)
                mutableCodeAssistTier.value = tier
                mutableUserQuotaSummary.value = quota
                if (quota != null) {
                    lastQuotaFetchedAtMs = System.currentTimeMillis()
                }
                if (mutableCliModels.value.isEmpty() && !quota?.pickerModels.isNullOrEmpty()) {
                    adoptCliCatalog(context, quota!!.pickerModels)
                }

                refreshCliModels(context)
                val currentSelected = selectedModel.value

                val currentAvailability = quota?.availableModels?.firstOrNull { it.matches(currentSelected) }?.availability ?: ModelAvailability.UNKNOWN
                if (currentAvailability == ModelAvailability.UNAVAILABLE) {

                    val fallback = defaultCatalogEntry()
                    settingsPreferencesDelegate.setSelectedModelDirect(fallback?.displayName ?: "")
                    settingsPreferencesDelegate.setSelectedModelCliIdDirect(fallback?.cliId)
                    settingsPreferencesDelegate.setThinkingBudgetDirect(fallback?.effort ?: "")
                    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val editor = prefs.edit()
                    if (fallback != null) {
                        editor.putString(KEY_SELECTED_MODEL, fallback.displayName)
                        editor.putString(KEY_SELECTED_MODEL_CLI_ID, fallback.cliId)
                        editor.putString(KEY_THINKING_BUDGET, fallback.effort)
                    } else {
                        editor.remove(KEY_SELECTED_MODEL).remove(KEY_SELECTED_MODEL_CLI_ID).remove(KEY_THINKING_BUDGET)
                    }
                    editor.apply()
                    val fallbackMsg = if (fallback != null) {
                        context.getString(
                            R.string.model_switched_fallback,
                            currentSelected,
                            fallback.displayName
                        )
                    } else {
                        context.getString(R.string.model_switched_none, currentSelected)
                    }
                    addLog("Model", fallbackMsg)
                    Toast.makeText(context, fallbackMsg, Toast.LENGTH_SHORT).show()
                }
                if (quota?.modelsFetchFailed == true || (quota == null && tier == null)) {
                    mutableQuotaErrorMessage.value = context.getString(R.string.quota_models_load_failed)
                }
            } catch (e: Exception) {
                mutableQuotaErrorMessage.value = e.localizedMessage ?: "Network error fetching quota."
            } finally {
                mutableIsQuotaLoading.value = false
            }
        }
    }

    private val mutableShowModelSelector = MutableStateFlow(false)
    val showModelSelector: StateFlow<Boolean> = mutableShowModelSelector.asStateFlow()

    fun loadPreferences(context: Context) {
        settingsPreferencesDelegate.loadPreferences(
            context = context,
            onCliModelsDecoded = { mutableCliModels.value = it },
            onWorkspaceLoaded = { projectWorkspaceDelegate.setWorkspacePathDirect(it) }
        )
        refreshAuthState(context)
        refreshPermissions(context)
        refreshRules(context)
        refreshSkills(context)
        refreshPlugins(context)
        refreshMcpServers(context)
        loadProjects(context)
        loadConversationHistory(context)
        refreshBackgroundHealth(context)
        if (shizukuEnabled.value) {
            refreshShizukuStatus(context)
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (performanceMode.value) {
                PerformanceModeController.syncOnStartupOrResume(context.applicationContext, reapplyShizuku = true)
            } else {
                PerformanceModeController.refreshStatus(context.applicationContext, includeShizukuReadback = false)
            }
        }
    }

    fun setModel(context: Context, model: String, budget: String = thinkingBudget.value, cliId: String? = null) =
        settingsPreferencesDelegate.setModel(context, model, budget, cliId, mutableUserQuotaSummary.value, ::addLog)

    fun setOrchestratorConfig(context: Context, plannerCliId: String, executorCliId: String) {
        val appCtx = context.applicationContext
        settingsPreferencesDelegate.setOrchestratorConfig(
            context = appCtx,
            plannerCliId = plannerCliId,
            executorCliId = executorCliId,
            cliModels = mutableCliModels.value,
            onLog = ::addLog
        )
    }

    fun setThinkingBudget(context: Context, budget: String) =
        settingsPreferencesDelegate.setThinkingBudget(context, budget)

    fun setVerboseThinking(context: Context, verbose: Boolean) =
        settingsPreferencesDelegate.setVerboseThinking(context, verbose)

    fun setNotifyOnCompletion(context: Context, enabled: Boolean) =
        settingsPreferencesDelegate.setNotifyOnCompletion(context, enabled)

    fun setKeepBackgroundAlive(context: Context, enabled: Boolean) {
        settingsPreferencesDelegate.setKeepBackgroundAlive(context, enabled, ::addLog)
        refreshBackgroundHealth(context)
    }

    fun setPerformanceMode(context: Context, enabled: Boolean) {
        settingsPreferencesDelegate.setPerformanceMode(context, enabled, ::addLog)
        val appCtx = context.applicationContext
        mutableIsRefreshingPerformance.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PerformanceModeController.setEnabled(appCtx, enabled)
            } finally {
                mutableIsRefreshingPerformance.value = false
                refreshBackgroundHealth(appCtx)
            }
        }
    }

    fun refreshPerformanceStatus(context: Context, includeShizukuReadback: Boolean = true) {
        val appCtx = context.applicationContext
        mutableIsRefreshingPerformance.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PerformanceModeController.refreshStatus(appCtx, includeShizukuReadback = includeShizukuReadback)
            } finally {
                mutableIsRefreshingPerformance.value = false
                refreshBackgroundHealth(appCtx)
            }
        }
    }

    fun reapplyPerformanceShizukuTuning(context: Context) {
        val appCtx = context.applicationContext
        mutableIsRefreshingPerformance.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PerformanceModeController.applyShizukuTuningAndReadback(appCtx)
                PerformanceModeController.refreshStatus(appCtx, includeShizukuReadback = false)
                addLog("Performance", "Re-applied Shizuku system tuning for ${appCtx.packageName}")
            } finally {
                mutableIsRefreshingPerformance.value = false
                refreshBackgroundHealth(appCtx)
            }
        }
    }

    fun refreshBackgroundHealth(context: Context) {
        val appCtx = context.applicationContext
        mutableBackgroundHealth.value = BackgroundHealthSnapshot(
            batteryUnrestricted = PermissionHelper.hasBatteryOptimizationExclusion(appCtx),
            backgroundRestricted = PermissionHelper.isBackgroundRestricted(appCtx),
            serviceRunning = CoreServerService.isServiceRunning,
            wakeLockHeld = CoreServerService.isWakeLockHeld || executionWakeLock.isHeld,
            wifiLockHeld = CoreServerService.isWifiLockHeld || executionWakeLock.isWifiLockHeld,
            agentTurnActive = CoreServerService.isAgentTurnActive || mutableIsExecuting.value,
            keepBackgroundAlive = keepBackgroundAlive.value,
            oemProfile = PermissionHelper.detectOemBackgroundProfile()
        )
    }

    fun requestBatteryOptimizationExclusion(context: Context) {
        PermissionHelper.openBatteryOptimizationRequest(context)
    }

    fun openOemBackgroundSettings(context: Context) {
        if (!PermissionHelper.openOemBackgroundSettings(context)) {
            Toast.makeText(context, context.getString(R.string.bg_settings_unavailable_toast), Toast.LENGTH_SHORT).show()
        }
    }

    fun onActivityPause() {
        lastActivityPausedAtMs = System.currentTimeMillis()
    }

    fun setConversationWidth(context: Context, width: String) =
        settingsPreferencesDelegate.setConversationWidth(context, width)

    fun setThemeMode(context: Context, mode: ThemeMode) =
        settingsPreferencesDelegate.setThemeMode(context, mode, ::addLog)

    fun setAccentColor(context: Context, accent: AccentColor) =
        settingsPreferencesDelegate.setAccentColor(context, accent, ::addLog)

    fun setThemePreset(context: Context, preset: String) =
        settingsPreferencesDelegate.setThemePreset(context, preset, ::addLog)

    fun updateCustomThemeColor(context: Context, target: String, newHex: String, currentPreset: ThemePreset) =
        settingsPreferencesDelegate.updateCustomThemeColor(context, target, newHex, currentPreset, ::addLog)

    fun setEditorWordWrap(context: Context, wrap: Boolean) =
        settingsPreferencesDelegate.setEditorWordWrap(context, wrap)

    fun setEditorLineNumbers(context: Context, show: Boolean) =
        settingsPreferencesDelegate.setEditorLineNumbers(context, show)

    fun setEditorFontSize(context: Context, size: Int) =
        settingsPreferencesDelegate.setEditorFontSize(context, size)

    fun setSkipPermissions(context: Context, skip: Boolean) =
        settingsPreferencesDelegate.setSkipPermissions(context, skip)

    fun setQueuedMessagesMode(context: Context, mode: String) =
        settingsPreferencesDelegate.setQueuedMessagesMode(context, mode, ::addLog)

    fun setSecurityPreset(context: Context, preset: String) =
        settingsPreferencesDelegate.setSecurityPreset(context, preset, viewModelScope, ::addLog)

    fun setPlanReviewPolicy(context: Context, policy: String) =
        settingsPreferencesDelegate.setPlanReviewPolicy(context, policy, viewModelScope, ::addLog)

    fun setBrowserJsPolicy(context: Context, policy: String) =
        settingsPreferencesDelegate.setBrowserJsPolicy(context, policy, ::addLog)

    fun setEnableCreditOverages(context: Context, enabled: Boolean) =
        settingsPreferencesDelegate.setEnableCreditOverages(context, enabled, ::addLog)

    fun setShizukuEnabled(context: Context, enabled: Boolean) {
        settingsPreferencesDelegate.setShizukuEnabled(context, enabled, ::addLog)
        if (!enabled) {
            mutableShizukuLastTestOutput.value = null
            mutableShizukuLastTestSuccess.value = null
            mutableIsTestingShizuku.value = false
            mutableShizukuStatus.value = ShizukuStatusSnapshot(
                enabled = false,
                backend = shizukuBackend.value,
                fallbackToShell = shizukuFallbackToShell.value
            )
        } else {
            refreshShizukuStatus(context)
        }
    }

    fun setShizukuBackend(context: Context, backend: ShizukuBackend) {
        settingsPreferencesDelegate.setShizukuBackend(context, backend, ::addLog)
        mutableShizukuLastTestOutput.value = null
        mutableShizukuLastTestSuccess.value = null
        refreshShizukuStatus(context)
    }

    fun setShizukuFallbackToShell(context: Context, fallback: Boolean) {
        settingsPreferencesDelegate.setShizukuFallbackToShell(context, fallback, ::addLog)
        refreshShizukuStatus(context)
    }

    fun refreshShizukuStatus(context: Context) {
        val appContext = context.applicationContext
        if (!shizukuEnabled.value) {
            mutableShizukuStatus.value = ShizukuStatusSnapshot(
                enabled = false,
                backend = shizukuBackend.value,
                fallbackToShell = shizukuFallbackToShell.value
            )
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val snapshot = ShizukuManager.inspectStatus(appContext) {
                refreshShizukuStatus(appContext)
            }
            mutableShizukuStatus.value = snapshot
        }
    }

    fun requestShizukuPermission(context: Context) {
        if (!shizukuEnabled.value) return
        val requested = ShizukuManager.requestPermission(context)
        if (!requested) {
            Toast.makeText(
                context,
                context.getString(R.string.shizuku_permission_request_unavailable),
                Toast.LENGTH_SHORT
            ).show()
        }
        refreshShizukuStatus(context)
    }

    fun openShizukuApp(context: Context) {
        if (!ShizukuManager.openShizukuApp(context)) {
            Toast.makeText(
                context,
                context.getString(R.string.shizuku_app_not_installed_toast),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun testShizukuConnection(context: Context) {
        if (!shizukuEnabled.value || mutableIsTestingShizuku.value) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            mutableIsTestingShizuku.value = true
            val result = withContext(Dispatchers.IO) {
                ShizukuManager.testConnection(appContext)
            }
            mutableIsTestingShizuku.value = false
            mutableShizukuLastTestSuccess.value = result.ok
            val outputText = when {
                result.ok && result.stdout.isNotBlank() ->
                    "${result.stdout} (${result.transport}, ${result.durationMs}ms)"
                result.ok ->
                    "OK (${result.transport}, ${result.durationMs}ms)"
                else ->
                    (result.error ?: result.stderr).ifBlank { "Exit ${result.exitCode}" } +
                        " (${result.transport}, ${result.durationMs}ms)"
            }
            mutableShizukuLastTestOutput.value = outputText
            addLog("Shizuku", "Test connection [${result.status}]: $outputText", isError = !result.ok)
            refreshShizukuStatus(appContext)
        }
    }

    fun importRishDexFromUri(context: Context, uri: Uri) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                RishHelper.importRishDexFromUri(appContext, uri)
            }
            if (res.isSuccess) {
                Toast.makeText(
                    context,
                    context.getString(R.string.shizuku_dex_imported_toast),
                    Toast.LENGTH_SHORT
                ).show()
                addLog("Shizuku", "Imported rish_shizuku.dex via file picker")
            } else {
                val msg = res.exceptionOrNull()?.message ?: "Invalid file"
                Toast.makeText(
                    context,
                    context.getString(R.string.shizuku_dex_import_failed_toast, msg),
                    Toast.LENGTH_SHORT
                ).show()
                addLog("Shizuku", "Failed importing rish_shizuku.dex: $msg", isError = true)
            }
            refreshShizukuStatus(appContext)
        }
    }

    fun scanRishDexFromDownloads(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                RishHelper.importRishDexFromDownloads(appContext)
            }
            if (imported != null) {
                Toast.makeText(
                    context,
                    context.getString(R.string.shizuku_dex_imported_toast),
                    Toast.LENGTH_SHORT
                ).show()
                addLog("Shizuku", "Imported rish_shizuku.dex from Download")
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.shizuku_dex_not_found_download_toast),
                    Toast.LENGTH_SHORT
                ).show()
            }
            refreshShizukuStatus(appContext)
        }
    }

    fun clearRishDex(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                RishHelper.clearRishDex(appContext)
            }
            Toast.makeText(
                context,
                context.getString(R.string.shizuku_dex_removed_toast),
                Toast.LENGTH_SHORT
            ).show()
            addLog("Shizuku", "Removed imported rish_shizuku.dex")
            refreshShizukuStatus(appContext)
        }
    }

    fun refreshPermissions(context: Context) =
        settingsPreferencesDelegate.refreshPermissions(context, viewModelScope)

    fun addPermissionRule(context: Context, action: String, pattern: String, mode: String) =
        settingsPreferencesDelegate.addPermissionRule(context, action, pattern, mode, viewModelScope, ::addLog)

    fun updatePermissionRule(context: Context, action: String, oldPattern: String, newPattern: String, newMode: String) =
        settingsPreferencesDelegate.updatePermissionRule(context, action, oldPattern, newPattern, newMode, viewModelScope, ::addLog)

    fun removePermissionRule(context: Context, action: String, pattern: String) =
        settingsPreferencesDelegate.removePermissionRule(context, action, pattern, viewModelScope, ::addLog)

    fun refreshRules(context: Context) =
        settingsPreferencesDelegate.refreshRules(context, workspacePath.value, viewModelScope)

    fun saveRuleContent(context: Context, filePath: String, content: String, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.saveRuleContent(context, filePath, content, workspacePath.value, viewModelScope, ::addLog, onComplete)

    fun createRule(context: Context, ruleName: String, content: String, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.createRule(context, ruleName, content, workspacePath.value, viewModelScope, ::addLog, onComplete)

    fun deleteRule(context: Context, filePath: String, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.deleteRule(context, filePath, workspacePath.value, viewModelScope, ::addLog, onComplete)

    fun refreshMcpServers(context: Context) =
        settingsPreferencesDelegate.refreshMcpServers(context, viewModelScope)

    fun saveMcpServer(context: Context, server: McpServerItem, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.saveMcpServer(context, server, viewModelScope, ::addLog, onComplete)

    fun deleteMcpServer(context: Context, serverName: String, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.deleteMcpServer(context, serverName, viewModelScope, ::addLog, onComplete)

    suspend fun loadRawMcpConfig(context: Context): String =
        settingsPreferencesDelegate.loadRawMcpConfig(context)

    fun saveRawMcpConfig(context: Context, rawJson: String, onComplete: ((Boolean) -> Unit)? = null) =
        settingsPreferencesDelegate.saveRawMcpConfig(context, rawJson, viewModelScope, ::addLog, onComplete)

    fun refreshAuthState(context: Context) =
        authDelegate.refreshAuthState(context, viewModelScope, ::refreshUserQuota)

    fun switchAccount(context: Context, accountId: String) =
        authDelegate.switchAccount(context, accountId, viewModelScope) {
            mutableUserQuotaSummary.value = null
            mutableCodeAssistTier.value = null
            mutableCliModels.value = emptyList()
            refreshAuthState(context)
            CloudCodeQuotaService.restartLocalLanguageServer(context)
            restartCoreServiceSafely(context, "account_switched")
            refreshUserQuota(context)
            refreshCliModels(context, force = true)
        }

    fun removeAccount(context: Context, accountId: String) =
        authDelegate.removeAccount(context, accountId, viewModelScope) {
            refreshAuthState(context)
            val currentActive = AccountManager.getActiveAccount(context)
            if (currentActive != null) {
                mutableUserQuotaSummary.value = null
                mutableCodeAssistTier.value = null
                mutableCliModels.value = emptyList()
                CloudCodeQuotaService.restartLocalLanguageServer(context)
                restartCoreServiceSafely(context, "account_removed")
                refreshUserQuota(context)
                refreshCliModels(context, force = true)
            }
        }

    fun startGoogleSignIn(context: Context) =
        authDelegate.startGoogleSignIn(
            context = context,
            scope = viewModelScope,
            onSuccess = { email ->
                mutableUserQuotaSummary.value = null
                mutableCodeAssistTier.value = null
                mutableCliModels.value = emptyList()
                AgyModelsService.invalidateCache()
                refreshAuthState(context)
                CloudCodeQuotaService.restartLocalLanguageServer(context)
                restartCoreServiceSafely(context, "oauth_signed_in")
                refreshCliModels(context, force = true)
                addLog("Auth", "Google sign-in successful: $email")
                Toast.makeText(context, context.getString(R.string.auth_signed_in_success, email ?: ""), Toast.LENGTH_SHORT).show()
                viewModelScope.launch {
                    delay(2500)
                    refreshUserQuota(context)
                }
            },
            onLog = ::addLog
        )

    fun onActivityResume(context: Context) {
        authDelegate.onActivityResume(
            context = context,
            scope = viewModelScope,
            onCheckUpdates = {
                checkForCoreEngineUpdate(it)
                checkForOtaUpdates(it)
            },
            onAccountChangeDetected = { email ->
                mutableUserQuotaSummary.value = null
                mutableCodeAssistTier.value = null
                mutableCliModels.value = emptyList()
                AgyModelsService.invalidateCache()
                CloudCodeQuotaService.restartLocalLanguageServer(context)
                restartCoreServiceSafely(context, "account_change_resume")
                addLog("Auth", "Account switch detected on app resume: $email")
                refreshAuthState(context)
                refreshCliModels(context, force = true)
            }
        )
        if (shizukuEnabled.value) {
            refreshShizukuStatus(context)
        }

        val appCtx = context.applicationContext
        val pausedAt = lastActivityPausedAtMs
        lastActivityPausedAtMs = 0L
        val bgDurationMs = if (pausedAt > 0L) (System.currentTimeMillis() - pausedAt).coerceAtLeast(0L) else 0L

        if (!mutableIsBooting.value) {
            if (!CoreServerService.isServiceRunning) {
                addLog("Engine", "CoreServerService was stopped while in background; auto-recovering...")
            }
            CoreServerService.ensureServiceRunning(appCtx)
            mutableEngineStatus.update { it.copy(isRunning = true) }
        }

        if (bgDurationMs >= 60_000L) {
            addLog(
                "Lifecycle",
                "Resumed after ${bgDurationMs / 1000}s in background (executing=${mutableIsExecuting.value}, fgs=${CoreServerService.isServiceRunning})"
            )
            if (mutableIsExecuting.value) {
                CoreServerService.notifyAgentTurnState(appCtx, active = true)
                executionWakeLock.acquire(appCtx, 30 * 60 * 1000L, withWifiLock = true)
            } else {
                AcpSessionPool.onResumedAfterLongBackground(bgDurationMs)
            }
        }
        refreshBackgroundHealth(appCtx)
        if (performanceMode.value) {
            viewModelScope.launch(Dispatchers.IO) {
                PerformanceModeController.syncOnStartupOrResume(appCtx, reapplyShizuku = false)
            }
        }
    }

    fun exchangeManualAuthCode(context: Context, rawCodeOrToken: String) =
        authDelegate.exchangeManualAuthCode(
            context = context,
            rawCodeOrToken = rawCodeOrToken,
            scope = viewModelScope,
            onStdinSent = {
                viewModelScope.launch {
                    delay(1500)
                    OAuthManager.checkAndImportExistingToken(context)
                    refreshAuthState(context)
                    restartCoreServiceSafely(context, "oauth_stdin_code")
                }
            },
            onSuccess = { email ->
                mutableUserQuotaSummary.value = null
                mutableCodeAssistTier.value = null
                mutableCliModels.value = emptyList()
                AgyModelsService.invalidateCache()
                refreshAuthState(context)
                restartCoreServiceSafely(context, "oauth_manual_code")
                refreshCliModels(context, force = true)
                addLog("Auth", "Google sign-in successful: $email")
                Toast.makeText(context, context.getString(R.string.auth_signed_in_success, email ?: ""), Toast.LENGTH_SHORT).show()
                viewModelScope.launch {
                    delay(2500)
                    refreshUserQuota(context)
                }
            },
            onLog = ::addLog
        )

    fun signOutGoogle(context: Context) =
        authDelegate.signOutGoogle(
            context = context,
            onSignedOut = {
                mutableUserQuotaSummary.value = null
                mutableCodeAssistTier.value = null
                mutableCliModels.value = emptyList()
                settingsPreferencesDelegate.setSelectedModelCliIdDirect(null)
                settingsPreferencesDelegate.setSelectedModelDirect("")
                settingsPreferencesDelegate.setThinkingBudgetDirect("")
                CloudCodeQuotaService.restartLocalLanguageServer(context)
                restartCoreServiceSafely(context, "oauth_signed_out")
            },
            onLog = ::addLog
        )

    fun showGoogleSignInDialog() = authDelegate.showGoogleSignInDialog()
    fun dismissGoogleSignInDialog() = authDelegate.dismissGoogleSignInDialog()

    fun loadProjects(context: Context) = projectWorkspaceDelegate.loadProjects(context)
    fun saveProjects(context: Context, list: List<File>) = projectWorkspaceDelegate.saveProjects(context, list)
    fun addProject(context: Context, path: String): File = projectWorkspaceDelegate.addProject(context, path, ::addLog)
    fun removeProject(context: Context, path: String) = projectWorkspaceDelegate.removeProject(context, path, ::addLog)
    fun resolveTreeUriToFolder(context: Context, treeUri: Uri): File? = projectWorkspaceDelegate.resolveTreeUriToFolder(context, treeUri)
    fun addProjectFromTreeUri(context: Context, treeUri: Uri): File? = projectWorkspaceDelegate.addProjectFromTreeUri(context, treeUri, ::addLog)
    fun setProjectSortOrder(context: Context, order: ProjectSortOrder) = projectWorkspaceDelegate.setProjectSortOrder(context, order)
    fun createProjectInFolder(context: Context, name: String, parentDir: File): File? = projectWorkspaceDelegate.createProjectInFolder(context, name, parentDir, ::addLog)
    fun createProjectFolder(context: Context, name: String, targetBase: File? = null): File? = projectWorkspaceDelegate.createProjectFolder(context, name, targetBase, ::addLog)
    fun setWorkspacePath(context: Context, path: String) = projectWorkspaceDelegate.setWorkspacePath(context, path, ::addLog)

    fun saveConversationHistory(context: Context) = conversationManagerDelegate.saveConversationHistory(context)
    fun saveLastActiveConversationId(context: Context, id: String?) = conversationManagerDelegate.saveLastActiveConversationId(context, id)
    fun saveMessagesForConversation(context: Context, conversationId: String, messages: List<ChatMessage>) =
        conversationManagerDelegate.saveMessagesForConversation(context, conversationId, messages, viewModelScope)
    fun loadMessagesForConversation(context: Context, conversationId: String): List<ChatMessage> =
        conversationManagerDelegate.loadMessagesForConversation(context, conversationId)
    fun loadConversationHistory(context: Context) {
        conversationManagerDelegate.loadConversationHistory(
            context = context,
            scope = viewModelScope,
            onWorkspaceChange = { setWorkspacePath(context, it) },
            onMessagesLoaded = { mutableChatMessages.value = it }
        )
        for (summary in conversationHistory.value) {
            if (!summary.cliSessionId.isNullOrBlank()) {
                convIdToCliSessionId[summary.id] = summary.cliSessionId
            }
        }
    }
    fun startNewConversation(context: Context? = null, projectPath: String? = workspacePath.value) =
        conversationManagerDelegate.startNewConversation(
            context = context,
            projectPath = projectPath,
            currentMessages = mutableChatMessages.value,
            scope = viewModelScope,
            onWorkspaceChange = { if (context != null) setWorkspacePath(context, it) else projectWorkspaceDelegate.setWorkspacePathDirect(it) },
            onClearState = {
                mutableChatMessages.value = emptyList()
                mutableAttachedFiles.value = emptyList()
            }
        )
    fun loadConversation(context: Context, summary: ConversationSummary) =
        conversationManagerDelegate.loadConversation(
            context = context,
            summary = summary,
            currentMessages = mutableChatMessages.value,
            scope = viewModelScope,
            onWorkspaceChange = { setWorkspacePath(context, it) },
            onMessagesLoaded = { mutableChatMessages.value = it },
            onLog = ::addLog
        )
    fun loadConversation(summary: ConversationSummary) =
        conversationManagerDelegate.loadConversation(
            summary = summary,
            onWorkspaceChange = { projectWorkspaceDelegate.setWorkspacePathDirect(it) },
            onLog = ::addLog
        )
    fun renameConversation(newTitle: String, summaryId: String? = null, context: Context? = null) =
        conversationManagerDelegate.renameConversation(
            newTitle = newTitle,
            summaryId = summaryId,
            isCustomTitle = true,
            context = context,
            currentMessageCount = mutableChatMessages.value.size,
            currentWorkspacePath = workspacePath.value,
            onLog = ::addLog
        )

    fun regenerateTitleWithAi(context: Context, summaryId: String? = null) {
        val targetId = summaryId ?: activeConversationId.value ?: return
        if (mutableIsGeneratingTitle.value) return
        val appContext = context.applicationContext
        mutableIsGeneratingTitle.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val msgs = if (targetId == activeConversationId.value) {
                    mutableChatMessages.value
                } else {
                    ConversationPersistence.loadMessagesForConversation(appContext, targetId)
                }
                val firstUser = msgs.firstOrNull { it.role == MessageRole.USER }?.content.orEmpty()
                val firstAssistant = msgs.firstOrNull { it.role == MessageRole.ASSISTANT }?.content.orEmpty()
                if (firstUser.isBlank() && firstAssistant.isBlank()) return@launch

                val generated = ConversationTitleGenerator.generateContextualTitle(
                    context = appContext,
                    userPrompt = firstUser,
                    assistantResponse = firstAssistant,
                    availableModels = mutableCliModels.value,
                    fallbackModelId = selectedModelCliId.value
                )
                if (generated != null) {
                    conversationManagerDelegate.renameConversation(
                        newTitle = generated,
                        summaryId = targetId,
                        isCustomTitle = false,
                        context = appContext,
                        onLog = ::addLog
                    )
                    addLog("Conversation", "AI title updated: $generated")
                } else {
                    addLog("Conversation", "AI title regeneration returned no candidate")
                }
            } catch (e: Exception) {
                addLog("Conversation", "AI title regeneration failed: ${e.message}")
            } finally {
                mutableIsGeneratingTitle.value = false
            }
        }
    }
    fun togglePinConversation(summaryId: String? = null, context: Context? = null): Boolean =
        conversationManagerDelegate.togglePinConversation(summaryId, context, ::addLog)
    fun deleteConversation(id: String) =
        conversationManagerDelegate.deleteConversation(
            context = null,
            id = id,
            onNextSummaryLoaded = { loadConversation(it) },
            onCleared = {
                mutableChatMessages.value = emptyList()
                mutableAttachedFiles.value = emptyList()
            },
            onLog = ::addLog
        )
    fun deleteConversation(context: Context, id: String) =
        conversationManagerDelegate.deleteConversation(
            context = context,
            id = id,
            onNextSummaryLoaded = { loadConversation(context, it) },
            onCleared = {
                mutableChatMessages.value = emptyList()
                mutableAttachedFiles.value = emptyList()
            },
            onLog = ::addLog
        )
    fun deleteCurrentConversation(context: Context) =
        conversationManagerDelegate.deleteCurrentConversation(
            context = context,
            onNextSummaryLoaded = { loadConversation(context, it) },
            onCleared = {
                mutableChatMessages.value = emptyList()
                mutableAttachedFiles.value = emptyList()
            },
            onLog = ::addLog
        )
    fun archiveConversation(context: Context? = null) =
        conversationManagerDelegate.archiveConversation(context, mutableChatMessages.value, workspacePath.value)

    fun clearRepoInspection() = customizationInstallerDelegate.clearRepoInspection()
    fun toggleRepoSkillSelection(skillId: String) = customizationInstallerDelegate.toggleRepoSkillSelection(skillId)
    fun setAllRepoSkillsSelection(selectAll: Boolean) = customizationInstallerDelegate.setAllRepoSkillsSelection(selectAll)
    fun normalizeGitRepoUrl(rawUrl: String): Pair<String, String?> = customizationInstallerDelegate.normalizeGitRepoUrl(rawUrl)
    fun inspectRepoForSkills(context: Context, rawRepoUrl: String) = customizationInstallerDelegate.inspectRepoForSkills(context, rawRepoUrl, viewModelScope)
    fun installSkillViaTerminal(context: Context, skillItem: SkillCatalogueItem) =
        customizationInstallerDelegate.installSkillViaTerminal(context, skillItem, getBuiltinSkillsDir(context), viewModelScope, ::fetchLatestRepoCommitSha, ::registerTrackedCustomization, ::refreshSkills)
    fun installPluginViaTerminal(context: Context, pluginItem: SkillCatalogueItem) =
        customizationInstallerDelegate.installPluginViaTerminal(context, pluginItem, viewModelScope, ::fetchLatestRepoCommitSha, ::registerTrackedCustomization, ::refreshPlugins)
    fun updateCustomizationViaTerminal(context: Context, track: CustomizationRepoTrack) =
        customizationInstallerDelegate.updateCustomizationViaTerminal(context, track, viewModelScope, ::getTrackedCustomizations, ::saveTrackedCustomizations, ::refreshSkills, ::refreshPlugins)
    fun installCustomFromRepoViaTerminal(context: Context, rawRepoUrl: String, customName: String, subPath: String?, isPlugin: Boolean) =
        customizationInstallerDelegate.installCustomFromRepoViaTerminal(context, rawRepoUrl, customName, subPath, isPlugin, viewModelScope, ::fetchLatestRepoCommitSha, ::registerTrackedCustomization, ::refreshSkills, ::refreshPlugins)
    fun installSelectedRepoSkillsViaTerminal(context: Context, rawRepoUrl: String, selectedSkills: List<DiscoveredRepoSkill>) =
        customizationInstallerDelegate.installSelectedRepoSkillsViaTerminal(context, rawRepoUrl, selectedSkills, viewModelScope, ::fetchLatestRepoCommitSha, ::registerTrackedCustomization, ::refreshSkills)
    fun dismissInstallProgress() = customizationInstallerDelegate.dismissInstallProgress()

    fun getTrackedCustomizations(context: Context): Map<String, CustomizationRepoTrack> = customizationCatalogueDelegate.getTrackedCustomizations(context)
    fun saveTrackedCustomizations(context: Context, tracks: Map<String, CustomizationRepoTrack>) = customizationCatalogueDelegate.saveTrackedCustomizations(context, tracks)
    fun registerTrackedCustomization(context: Context, track: CustomizationRepoTrack) = customizationCatalogueDelegate.registerTrackedCustomization(context, track)
    fun unregisterTrackedCustomization(context: Context, id: String) = customizationCatalogueDelegate.unregisterTrackedCustomization(context, id)
    fun loadTrackedCustomizations(context: Context) = customizationCatalogueDelegate.loadTrackedCustomizations(context)
    fun fetchLatestRepoCommitSha(repoUrl: String, subPath: String? = null): String? = customizationCatalogueDelegate.fetchLatestRepoCommitSha(repoUrl, subPath)
    fun seedCatalogueTrackingIfInstalled(context: Context) = customizationCatalogueDelegate.seedCatalogueTrackingIfInstalled(context)
    fun checkForCustomizationUpdates(context: Context, force: Boolean = false) = customizationCatalogueDelegate.checkForCustomizationUpdates(context, viewModelScope, force)
    fun getGeminiConfigDir(context: Context): File = customizationCatalogueDelegate.getGeminiConfigDir(context)
    fun syncConfigBidirectional(context: Context) = customizationCatalogueDelegate.syncConfigBidirectional(context)
    fun syncConfigToRoot(context: Context) = customizationCatalogueDelegate.syncConfigToRoot(context)
    fun getBuiltinSkillsDir(context: Context): File = customizationCatalogueDelegate.getBuiltinSkillsDir(context)
    fun getInstalledSkills(context: Context): List<CustomizationItem> = customizationCatalogueDelegate.getInstalledSkills(context, workspacePath.value)
    fun refreshSkills(context: Context) = customizationCatalogueDelegate.refreshSkills(context, viewModelScope, workspacePath.value)
    fun installSkill(context: Context, name: String, description: String, content: String): Boolean = customizationCatalogueDelegate.installSkill(context, name, description, content, viewModelScope, ::addLog)
    fun uninstallSkill(context: Context, name: String): Boolean = customizationCatalogueDelegate.uninstallSkill(context, name, viewModelScope, ::addLog)
    fun getInstalledPlugins(context: Context): List<CustomizationItem> = customizationCatalogueDelegate.getInstalledPlugins(context)
    fun refreshPlugins(context: Context) = customizationCatalogueDelegate.refreshPlugins(context, viewModelScope)
    fun installPlugin(context: Context, name: String, description: String): Boolean = customizationCatalogueDelegate.installPlugin(context, name, description, viewModelScope, ::addLog)
    fun uninstallPlugin(context: Context, name: String): Boolean = customizationCatalogueDelegate.uninstallPlugin(context, name, viewModelScope, ::addLog)
    fun getAvailableSkillsCatalogue(): List<SkillCatalogueItem> = customizationCatalogueDelegate.getAvailableSkillsCatalogue()
    fun getDefaultSkillsCatalogue(): List<SkillCatalogueItem> = customizationCatalogueDelegate.getDefaultSkillsCatalogue()
    fun getAvailablePluginsCatalogue(): List<SkillCatalogueItem> = customizationCatalogueDelegate.getAvailablePluginsCatalogue()
    fun getDefaultPluginsCatalogue(): List<SkillCatalogueItem> = customizationCatalogueDelegate.getDefaultPluginsCatalogue()
    fun loadCachedCatalogue(context: Context) = customizationCatalogueDelegate.loadCachedCatalogue(context, viewModelScope)
    fun fetchRemoteCatalogue(context: Context, force: Boolean = false) = customizationCatalogueDelegate.fetchRemoteCatalogue(context, viewModelScope, force, ::addLog)
    fun getInstalledRules(context: Context): List<Pair<String, String>> = customizationCatalogueDelegate.getInstalledRules(context)
    fun installPluginFromCatalogueAsync(context: Context, pluginId: String, onComplete: (Boolean) -> Unit) = customizationCatalogueDelegate.installPluginFromCatalogueAsync(context, pluginId, viewModelScope, ::addLog, onComplete)
    fun installSkillFromCatalogueAsync(context: Context, skillId: String, onComplete: (Boolean) -> Unit) = customizationCatalogueDelegate.installSkillFromCatalogueAsync(context, skillId, viewModelScope, ::addLog, onComplete)
    fun installSkillFromCatalogue(context: Context, skillId: String): Boolean {
        installSkillFromCatalogueAsync(context, skillId) {}
        return true
    }
    fun installPluginFromCatalogue(context: Context, pluginId: String): Boolean {
        installPluginFromCatalogueAsync(context, pluginId) {}
        return true
    }
    fun calculateTokenUsage(context: Context): TokenUsageStats = customizationCatalogueDelegate.calculateTokenUsage(context)
    private val mutableOpenTerminalRequest = MutableStateFlow<String?>(null)
    val openTerminalRequest: StateFlow<String?> = mutableOpenTerminalRequest.asStateFlow()

    fun requestOpenTerminal(cmd: String? = null) {
        mutableOpenTerminalRequest.value = cmd ?: ""
    }

    fun consumeOpenTerminalRequest() {
        mutableOpenTerminalRequest.value = null
    }

    val coreUpdateState = MutableStateFlow(CoreEngineUpdateState())

    val otaState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)

    fun checkForOtaUpdates(context: Context, isManualCheck: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val newState = CoreUpdateDelegate.checkForOtaUpdates(context, isManualCheck)
            if (newState != null) {
                otaState.value = newState
            }
        }
    }

    fun startOtaDownload(context: Context, info: UpdateChecker.UpdateInfo) {
        otaState.value = AppUpdateState.Downloading(0)
        viewModelScope.launch(Dispatchers.IO) {
            CoreUpdateDelegate.startOtaDownload(context, info) { state ->
                otaState.value = state
            }
        }
    }

    fun dismissOtaUpdate() {
        otaState.value = AppUpdateState.Idle
    }

    fun checkForCoreEngineUpdate(context: Context, force: Boolean = false) {
        val prev = coreUpdateState.value
        val now = System.currentTimeMillis()
        if (!force && prev.lastCheckedTime > 0 && now - prev.lastCheckedTime < 15 * 60 * 1000L) {
            return
        }
        coreUpdateState.value = prev.copy(isChecking = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val current = CoreUpdateManager.getCurrentVersion(context)
            coreUpdateState.value = coreUpdateState.value.copy(currentVersion = current)
            val updated = CoreUpdateDelegate.checkForCoreEngineUpdate(context, force, coreUpdateState.value)
            if (updated != null) {
                coreUpdateState.value = updated
            } else {
                coreUpdateState.value = coreUpdateState.value.copy(isChecking = false)
            }
        }
    }

    fun applyCoreEngineUpdate(context: Context) {
        val state = coreUpdateState.value
        val latestVer = state.latestVersion ?: return
        val url = state.downloadUrl ?: return

        val initialLines = listOf(
            TerminalLine(text = "$ " + context.getString(R.string.core_update_cmd_title), isCommand = true),
            TerminalLine(text = context.getString(R.string.core_update_checking))
        )
        customizationInstallerDelegate.setActiveInstallProgressDirect(CustomizationInstallProgress(
            title = context.getString(R.string.core_update_dialog_title),
            command = "agy-upgrade core ($latestVer)",
            lines = initialLines,
            isRunning = true
        ))

        viewModelScope.launch(Dispatchers.IO) {
            val outputLines = mutableListOf<TerminalLine>().apply { addAll(initialLines) }
            CoreUpdateDelegate.applyCoreEngineUpdate(
                context = context,
                state = state,
                onOutputLine = { line ->
                    synchronized(outputLines) { outputLines.add(line) }
                    customizationInstallerDelegate.setActiveInstallProgressDirect(activeInstallProgress.value?.copy(
                        lines = outputLines.toList()
                    ))
                },
                onSuccess = { newVer ->
                    coreUpdateState.value = coreUpdateState.value.copy(
                        currentVersion = newVer,
                        isUpdateAvailable = false,
                        latestVersion = newVer
                    )
                    customizationInstallerDelegate.setActiveInstallProgressDirect(activeInstallProgress.value?.copy(
                        lines = outputLines.toList(),
                        isRunning = false,
                        isSuccess = true
                    ))
                    if (engineStatus.value.isRunning) {
                        restartCoreService(context)
                    }
                },
                onError = { err ->
                    customizationInstallerDelegate.setActiveInstallProgressDirect(activeInstallProgress.value?.copy(
                        lines = outputLines.toList(),
                        isRunning = false,
                        isSuccess = false
                    ))
                }
            )
        }
    }

    fun bootEngine(context: Context, onReady: () -> Unit) {
        viewModelScope.launch {
            mutableIsBooting.value = true
            mutableBootError.value = null
            mutableSetupProgress.value = 0.05f
            loadPreferences(context)

            mutableBootStatusText.value = "Checking Linux userspace bootstrap..."
            addLog("Boot", "Checking Linux userspace installation...")

            val installOk = BootstrapInstaller.installIfNeeded(context) { step, progress ->
                mutableBootStatusText.value = step
                mutableSetupProgress.value = progress
                addLog("Setup", step)
            }

            if (!installOk) {
                val detail = BootstrapInstaller.lastStackTrace
                    ?: BootstrapInstaller.lastError
                    ?: "Failed to extract bootstrap. Please ensure device internal storage is sufficient."
                mutableBootError.value = BootstrapInstaller.lastError ?: "Failed to extract Linux bootstrap & engine."
                mutableBootErrorDetail.value = detail
                addLog("Boot", "Bootstrap installation failed: $detail", isError = true)
                mutableIsBooting.value = false
                return@launch
            }

            mutableSetupProgress.value = 0.90f
            mutableBootStatusText.value = "Starting Antigravity Core Service..."
            addLog("Boot", "Launching CoreServerService (Gateway 127.0.0.1:45161)...")
            startCoreService(context)

            delay(1000)
            mutableSetupProgress.value = 1.0f
            mutableBootStatusText.value = "Antigravity ready"
            addLog("Boot", "Antigravity ready")
            mutableIsBooting.value = false
            val currentWs = workspacePath.value
            val validWsDir = if (!currentWs.isNullOrBlank()) File(currentWs).takeIf { it.isDirectory } else null
            id.vern.antigravity.executor.AcpSessionPool.prewarmAsync(context.applicationContext, validWsDir)
            onReady()
        }
    }

    fun startCoreService(context: Context) {
        CoreServerService.startService(context)
        mutableEngineStatus.update { it.copy(isRunning = true) }
        addLog("Engine", "Core Server started")
    }

    fun stopCoreService(context: Context) {
        CoreServerService.stopService(context)
        mutableEngineStatus.update { it.copy(isRunning = false) }
        addLog("Engine", "Core Server stopped")
    }

    fun restartCoreService(context: Context) {
        viewModelScope.launch {
            addLog("Engine", "Restarting Core Server...")
            stopCoreService(context)
            delay(500)
            startCoreService(context)
        }
    }

    private fun restartCoreServiceSafely(context: Context, reason: String) {
        if (mutableIsExecuting.value || AcpSessionPool.isTurnRunning()) {
            AcpSessionPool.invalidate(reason)
            addLog("Engine", "Deferred Core Server restart ($reason) while agent turn is active; warm ACP session scheduled for post-turn recycle")
            return
        }
        restartCoreService(context)
    }

    fun addLog(tag: String, message: String, isError: Boolean = false) {
        AppLogger.log(tag, message, isError)
    }

    fun clearLogs() {
        mutableExecutionLogs.value = emptyList()
    }

    fun copyLogsToClipboard(context: Context) {
        val logs = mutableExecutionLogs.value
        val logText = if (logs.isEmpty()) {
            context.getString(R.string.settings_logs_empty)
        } else {
            logs.joinToString("\n") { "[${it.formattedTime}] [${it.tag}] ${it.message}" }
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Terminal Logs", logText)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, context.getString(R.string.splash_logs_copied), Toast.LENGTH_SHORT).show()
    }

    fun exportLogsToFile(context: Context) {
        viewModelScope.launch {
            try {
                val logs = mutableExecutionLogs.value
                val logDir = File(context.filesDir, "logs").apply { mkdirs() }
                val logFile = File(logDir, "execution_${System.currentTimeMillis()}.log")
                val logText = logs.joinToString("\n") { "[${it.formattedTime}] [${it.tag}] ${it.message}" }
                logFile.writeText(logText, Charsets.UTF_8)
                Toast.makeText(context, "Logs exported: ${logFile.name}", Toast.LENGTH_SHORT).show()
                addLog("Log", "Exported logs to ${logFile.absolutePath}")
            } catch (e: Exception) {
                addLog("Log", "Failed to export logs: ${e.message}", isError = true)
            }
        }
    }

    fun addAttachment(context: Context, uri: Uri): Boolean {
        if (mutableAttachedFiles.value.size >= MAX_ATTACHMENTS) {
            return false
        }
        try {
            var name = "file_${System.currentTimeMillis()}"
            var size = 0L
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex != -1) name = it.getString(nameIndex)
                    if (sizeIndex != -1) size = it.getLong(sizeIndex)
                }
            }
            val mimeType = context.contentResolver.getType(uri)
                ?: id.vern.antigravity.util.AttachmentBatchHelper.guessMimeType(name)

            val uploadsDir = File(context.filesDir, "uploads").apply { mkdirs() }
            uploadsDir.setReadable(true, false)
            uploadsDir.setExecutable(true, false)
            try { android.system.Os.chmod(uploadsDir.absolutePath, 493) } catch (e: Exception) {}

            val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val uniquePrefix = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
            val targetFile = File(uploadsDir, "${uniquePrefix}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output -> input.copyTo(output) }
            }
            targetFile.setReadable(true, false)
            try { android.system.Os.chmod(targetFile.absolutePath, 420) } catch (e: Exception) {}

            val file = AttachedFile(
                id = UUID.randomUUID().toString(),
                uri = uri,
                name = name,
                sizeBytes = if (size > 0L) size else targetFile.length(),
                mimeType = mimeType,
                localPath = targetFile.absolutePath
            )
            mutableAttachedFiles.update { if (it.size < MAX_ATTACHMENTS) it + file else it }
            addLog("Chat", "Attached file: $name (${file.formattedSize})")
            return true
        } catch (e: Exception) {
            addLog("Chat", "Error attaching file: ${e.message}", isError = true)
            return false
        }
    }

    fun addAttachments(context: Context, uris: List<Uri>, onLimitReached: (() -> Unit)? = null) {
        if (uris.isEmpty()) return
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val currentCount = mutableAttachedFiles.value.size
            val remaining = (MAX_ATTACHMENTS - currentCount).coerceAtLeast(0)
            if (remaining <= 0) {
                if (onLimitReached != null) {
                    withContext(Dispatchers.Main) { onLimitReached() }
                }
                return@launch
            }
            val hitLimit = uris.size > remaining
            uris.take(remaining).forEach { uri ->
                addAttachment(appCtx, uri)
            }
            if (hitLimit && onLimitReached != null) {
                withContext(Dispatchers.Main) { onLimitReached() }
            }
        }
    }

    fun addLocalFiles(context: Context, files: List<File>, onLimitReached: (() -> Unit)? = null) {
        if (files.isEmpty()) return
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val currentList = mutableAttachedFiles.value
            val alreadyPaths = currentList.mapNotNull { it.localPath }.toSet()
            val (accepted, hitLimit) = id.vern.antigravity.util.AttachmentBatchHelper.selectFilesWithinLimit(
                candidates = files,
                alreadyAttachedPaths = alreadyPaths,
                currentCount = currentList.size,
                maxAttachments = MAX_ATTACHMENTS
            )
            val wsPath = workspacePath.value.trim()
            val wsDir = if (wsPath.isNotBlank()) File(wsPath) else null
            val uploadsDir = File(appCtx.filesDir, "uploads").apply {
                mkdirs()
                setReadable(true, false)
                setExecutable(true, false)
                try { android.system.Os.chmod(absolutePath, 493) } catch (_: Exception) {}
            }

            val newAttachments = mutableListOf<AttachedFile>()
            for (src in accepted) {
                try {
                    val inWorkspace = wsDir != null && runCatching {
                        src.canonicalPath.startsWith(wsDir.canonicalPath)
                    }.getOrDefault(false)
                    val useDirect = (inWorkspace || src.length() > id.vern.antigravity.util.AttachmentBatchHelper.DIRECT_REFERENCE_SIZE_THRESHOLD_BYTES) && src.canRead()
                    val resolvedPath = if (useDirect) {
                        src.absolutePath
                    } else {
                        val safeName = src.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                        val uniquePrefix = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
                        val targetFile = File(uploadsDir, "${uniquePrefix}_$safeName")
                        src.inputStream().use { input ->
                            targetFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        targetFile.setReadable(true, false)
                        try { android.system.Os.chmod(targetFile.absolutePath, 420) } catch (_: Exception) {}
                        targetFile.absolutePath
                    }

                    val attached = AttachedFile(
                        id = UUID.randomUUID().toString(),
                        uri = Uri.fromFile(src),
                        name = src.name,
                        sizeBytes = src.length(),
                        mimeType = id.vern.antigravity.util.AttachmentBatchHelper.guessMimeType(src.name),
                        localPath = resolvedPath
                    )
                    newAttachments.add(attached)
                    addLog("Chat", "Attached file: ${src.name} (${attached.formattedSize})")
                } catch (e: Exception) {
                    addLog("Chat", "Error attaching local file ${src.name}: ${e.message}", isError = true)
                }
            }

            if (newAttachments.isNotEmpty()) {
                mutableAttachedFiles.update { current ->
                    val available = (MAX_ATTACHMENTS - current.size).coerceAtLeast(0)
                    current + newAttachments.take(available)
                }
            }
            if (hitLimit && onLimitReached != null) {
                withContext(Dispatchers.Main) { onLimitReached() }
            }
        }
    }

    fun removeAttachment(file: AttachedFile) {
        file.localPath?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists() && f.parentFile?.name == "uploads") {
                    f.delete()
                }
            }
        }
        mutableAttachedFiles.update { it.filter { item -> item.id != file.id } }
    }

    fun clearAllAttachments() {
        val current = mutableAttachedFiles.value
        mutableAttachedFiles.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            current.forEach { file ->
                file.localPath?.let { path ->
                    runCatching {
                        val f = File(path)
                        if (f.exists() && f.parentFile?.name == "uploads") {
                            f.delete()
                        }
                    }
                }
            }
        }
    }

    fun showModelSelector() {
        mutableShowModelSelector.value = true
    }

    fun dismissModelSelector() {
        mutableShowModelSelector.value = false
    }

    fun queueMessage(content: String, attachments: List<AttachedFile> = emptyList()) {
        if (content.isBlank() && attachments.isEmpty()) return
        val item = QueuedMessage(
            content = content.trim(),
            attachments = attachments
        )
        mutableQueuedMessages.update { it + item }
    }

    fun addRunningTask(name: String, command: String): RunningTask {
        val task = RunningTask(name = name, command = command)
        mutableRunningTasks.update { it + task }
        return task
    }

    fun removeRunningTask(id: String) {
        mutableRunningTasks.update { list -> list.filter { it.id != id } }
    }

    fun stopRunningTask(id: String) {
        removeRunningTask(id)
        if (mutableRunningTasks.value.isEmpty()) {
            stopAiExecution()
        }
    }

    fun addRunningSubagent(subagent: RunningSubagent) {
        mutableRunningSubagents.update { list ->
            val idx = list.indexOfFirst { it.id == subagent.id || (it.conversationId != null && it.conversationId == subagent.conversationId) }
            if (idx >= 0) {
                list.toMutableList().apply { set(idx, subagent) }
            } else {
                list + subagent
            }
        }
    }

    fun completeSubagent(convIdOrId: String) {
        mutableRunningSubagents.update { list ->
            list.map { if (it.conversationId == convIdOrId || it.id == convIdOrId) it.copy(isRunning = false) else it }
        }
    }

    fun removeRunningSubagent(id: String) {
        mutableRunningSubagents.update { list -> list.filter { it.id != id && it.conversationId != id } }
    }

    fun stopSubagent(id: String) {
        removeRunningSubagent(id)
    }

    fun loadSubagentMessages(context: Context, convId: String?): List<ChatMessage> {
        if (convId.isNullOrBlank()) return emptyList()
        val persisted = ConversationPersistence.loadMessagesForConversation(context, convId)
        if (persisted.isNotEmpty()) return persisted
        return TranscriptTurnParser.parseTranscriptToMessages(context, convId)
    }

    fun openSubagentAsActiveConversation(context: Context, subagent: RunningSubagent) {
        val convId = subagent.conversationId ?: subagent.id
        convIdToCliSessionId[convId] = convId
        val title = subagent.role.ifEmpty { subagent.typeName.ifEmpty { context.getString(R.string.subagent_default_title) } }
        val summary = ConversationSummary(
            id = convId,
            title = title,
            timestamp = System.currentTimeMillis(),
            messageCount = 1,
            isPinned = false,
            projectPath = workspacePath.value,
            cliSessionId = convId
        )
        val history = ConversationPersistence.loadConversationHistory(context)
        if (history.none { it.id == convId }) {
            ConversationPersistence.saveConversationHistory(context, listOf(summary) + history)
        }
        loadConversation(context, summary)
    }

    fun loadDaemonTasks(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val tasks = mutableListOf<DaemonTask>()
            val candidates = listOf(
                File(context.filesDir, ".gemini/antigravity-app/daemon/tasks.json"),
                File(context.filesDir, "home/.gemini/antigravity-app/daemon/tasks.json")
            )
            for (file in candidates) {
                if (file.exists() && file.isFile) {
                    try {
                        val text = file.readText()
                        tasks.addAll(parseDaemonTasksJson(text))
                        break
                    } catch (e: Exception) {

                    }
                }
            }
            mutableDaemonTasks.value = tasks
        }
    }

    fun removeQueuedMessage(id: String) {
        mutableQueuedMessages.update { list -> list.filter { it.id != id } }
    }

    fun editQueuedMessage(id: String): QueuedMessage? {
        val item = mutableQueuedMessages.value.find { it.id == id } ?: return null
        removeQueuedMessage(id)
        return item
    }

    fun processQueuedMessageNow(context: Context, id: String) {
        val item = mutableQueuedMessages.value.find { it.id == id } ?: return
        removeQueuedMessage(id)
        if (mutableIsExecuting.value) {
            stopAiExecution()
        }
        sendMessage(context, item.content, item.attachments)
    }

    fun processNextQueuedMessage(context: Context) {
        if (mutableIsExecuting.value) return
        val next = mutableQueuedMessages.value.firstOrNull() ?: return
        removeQueuedMessage(next.id)
        sendMessage(context, next.content, next.attachments)
    }

    fun getWorkspaceFiles(query: String = ""): List<String> {
        val rootPath = workspacePath.value
        val rootDir = if (!rootPath.isNullOrEmpty()) File(rootPath) else null
        var result: List<String> = emptyList()

        if (rootDir != null && rootDir.exists() && rootDir.isDirectory) {
            val nativeHits = RustTurboBridge.searchWorkspaceFiles(
                rootDir = rootDir.absolutePath,
                query = query,
                maxDepth = 6,
                maxResults = 15
            )
            if (nativeHits != null) {
                result = nativeHits
            } else {
                val fallback = mutableListOf<String>()
                try {
                    val skipped = setOf("build", "node_modules", ".git", "target", ".gradle", "__pycache__", ".venv")
                    fun scan(dir: File, depth: Int) {
                        if (depth > 4 || fallback.size > 50) return
                        dir.listFiles()?.forEach { file ->
                            if (file.name.startsWith(".") || file.name in skipped) return@forEach
                            val relPath = file.relativeTo(rootDir).path
                            if (query.isBlank() || relPath.contains(query, ignoreCase = true) || file.name.contains(query, ignoreCase = true)) {
                                fallback.add(relPath)
                            }
                            if (file.isDirectory) scan(file, depth + 1)
                        }
                    }
                    scan(rootDir, 0)
                } catch (_: Exception) {}
                result = fallback
            }
        }
        if (result.isEmpty()) {
            val defaults = mutableListOf<String>()
            listOf("README.md", "build.gradle.kts", "AndroidManifest.xml", "settings.gradle.kts", "package.json").forEach {
                if (query.isBlank() || it.contains(query, ignoreCase = true)) defaults.add(it)
            }
            return defaults.take(15)
        }
        return result.take(15)
    }

    private val mutableSlashActions = MutableStateFlow<List<SlashAction>>(SYSTEM_SLASH_COMMANDS)
    val slashActions: StateFlow<List<SlashAction>> = mutableSlashActions.asStateFlow()
    private var slashRefreshJob: Job? = null
    @Volatile
    private var lastSlashRefreshAtMs: Long = 0L
    @Volatile
    private var lastSlashSummaryKey: String = ""

    fun refreshCliSlashCommands(context: Context, force: Boolean = false) {
        if (slashRefreshJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (!force &&
            mutableSlashActions.value.size > SYSTEM_SLASH_COMMANDS.size &&
            (now - lastSlashRefreshAtMs) < SLASH_REFRESH_MIN_INTERVAL_MS
        ) {
            return
        }
        slashRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {

                val skills = getInstalledSkills(context).map {
                    SlashAction(
                        cmd = it.name.lowercase().trimStart('/'),
                        descText = it.description.ifBlank { null },
                        category = if (it.isBuiltIn) "Built-in Skill" else "Skill"
                    )
                }

                val workflows = getDiscoveredWorkflows(context)

                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val cached = loadCachedSlashCommands(prefs)
                val cachedVersion = prefs.getString(KEY_CLI_SLASH_VERSION, null)

                var cliCommands = cached
                if (!EngineExecutor.isAgyRunning() && !mutableIsExecuting.value) {
                    val version = CoreUpdateManager.getCurrentVersion(context).trim().takeIf { it.isNotEmpty() }

                    if (version != null && (version != cachedVersion || cached.isEmpty())) {
                        val help = runAgyCapture(context, listOf("--help"), 15_000L)
                        val parsed = help?.second?.let { SlashCommandParser.parse(it) } ?: emptyList()
                        if (parsed.isNotEmpty()) {
                            saveCachedSlashCommands(prefs, parsed, version)
                            cliCommands = parsed
                        } else if (help != null) {
                            prefs.edit()
                                .putString(KEY_CLI_SLASH_VERSION, version)
                                .putLong(KEY_CLI_SLASH_FETCHED_AT, System.currentTimeMillis())
                                .apply()
                        }
                    }
                }

                val allActions = mergeDynamicSlashActions(
                    systemCommands = SYSTEM_SLASH_COMMANDS,
                    cliCommands = cliCommands,
                    skills = skills,
                    workflows = workflows
                )

                mutableSlashActions.value = allActions
                lastSlashRefreshAtMs = System.currentTimeMillis()
                val summaryKey = "${allActions.size}:${skills.size}:${workflows.size}:${cliCommands.size}"
                if (summaryKey != lastSlashSummaryKey) {
                    lastSlashSummaryKey = summaryKey
                    addLog("Slash", "Loaded dynamic slash menu (${allActions.size} actions: ${skills.size} skills, ${workflows.size} workflows, ${cliCommands.size} CLI)")
                }
            } catch (e: Exception) {
                try {
                    val fallbackSkills = getInstalledSkills(context).map {
                        SlashAction(it.name.lowercase().trimStart('/'), it.description.ifBlank { null }, "Skill")
                    }
                    mutableSlashActions.value = mergeDynamicSlashActions(
                        systemCommands = SYSTEM_SLASH_COMMANDS,
                        cliCommands = emptyList(),
                        skills = fallbackSkills,
                        workflows = emptyList()
                    )
                } catch (e: Exception) {}
                addLog("Slash", "Failed to load slash menu: ${e.message}", isError = true)
            }
        }
    }

    private fun getDiscoveredWorkflows(context: Context): List<SlashAction> {
        val list = mutableListOf<SlashAction>()
        val seen = mutableSetOf<String>()
        val configDir = getGeminiConfigDir(context)
        val dirs = mutableListOf(
            File(configDir, "workflows"),
            File(context.filesDir, ".gemini/config/workflows"),
            File(context.filesDir, "home/.gemini/config/workflows")
        )
        val wsPath = workspacePath.value
        if (!wsPath.isNullOrBlank()) {
            val wsDir = File(wsPath)
            dirs.add(File(wsDir, ".gemini/workflows"))
            dirs.add(File(wsDir, ".agents/workflows"))
            dirs.add(File(wsDir, ".agent/workflows"))
            dirs.add(File(wsDir, "workflows"))
        }
        for (dir in dirs) {
            if (dir.isDirectory) {
                dir.listFiles()?.filter { it.isFile && (it.extension == "md" || it.extension == "prompt" || it.extension == "yaml") }?.forEach { f ->
                    val name = f.nameWithoutExtension.lowercase()
                    if (!seen.contains(name)) {
                        seen.add(name)
                        var desc = "Workflow from ${f.name}"
                        try {
                            val firstLine = f.readLines().firstOrNull { it.isNotBlank() && !it.startsWith("---") && !it.startsWith("#") }
                            if (!firstLine.isNullOrBlank()) desc = firstLine.trim()
                        } catch (e: Exception) {}
                        list.add(SlashAction(name, desc, "Workflow"))
                    }
                }
            }
        }
        return list
    }

    private suspend fun runAgyCapture(
        context: Context,
        args: List<String>,
        timeoutMs: Long,
    ): Pair<Int, String>? {
        val sb = StringBuilder()
        val wsDir = run {
            val currentWorkspace = workspacePath.value
            val dir = if (!currentWorkspace.isNullOrBlank()) File(currentWorkspace) else null
            if (dir != null && dir.exists() && dir.isDirectory) dir else null
        }
        val exit = EngineExecutor.executeAgy(
            context = context,
            args = args,
            workingDir = wsDir,
            timeoutMs = timeoutMs,
            trackAsActive = false
        ) { line, isErr ->
            sb.appendLine(line)
        }
        if (exit != 0) return null
        return exit to sb.toString()
    }

    private fun loadCachedSlashCommands(
        prefs: SharedPreferences,
    ): List<CliSlashCommand> {
        val raw = prefs.getString(KEY_CLI_SLASH_COMMANDS, null) ?: return emptyList()
        val out = ArrayList<CliSlashCommand>()
        for (line in raw.lines()) {
            if (line.isBlank()) continue
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            out.add(CliSlashCommand(line.substring(0, tab), line.substring(tab + 1)))
        }
        return out
    }

    private fun saveCachedSlashCommands(
        prefs: SharedPreferences,
        commands: List<CliSlashCommand>,
        version: String?,
    ) {
        val text = commands.joinToString("\n") { cmd ->
            val desc = cmd.description.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
            "${cmd.cmd}\t$desc"
        }
        prefs.edit()
            .putString(KEY_CLI_SLASH_COMMANDS, text)
            .putString(KEY_CLI_SLASH_VERSION, version)
            .putLong(KEY_CLI_SLASH_FETCHED_AT, System.currentTimeMillis())
            .apply()
    }

    fun sendMessage(context: Context, content: String, attachments: List<AttachedFile> = emptyList()) {
        val currentAttachments = if (attachments.isNotEmpty()) attachments else mutableAttachedFiles.value
        if (content.isBlank() && currentAttachments.isEmpty()) return

        if (content.trim().equals("/clear", ignoreCase = true)) {
            val convId = activeConversationId.value
            mutableChatMessages.value = emptyList()
            if (convId != null) {
                convIdToCliSessionId.remove(convId)
                saveMessagesForConversation(context, convId, emptyList())
                conversationManagerDelegate.updateConversationHistoryDirect { list ->
                    list.map { if (it.id == convId) it.copy(messageCount = 0, cliSessionId = null) else it }
                }
                saveConversationHistory(context)
            }
            return
        }

        if (mutableIsExecuting.value) {
            if (queuedMessagesMode.value.equals("Send Immediately", ignoreCase = true)) {
                stopAiExecution()
            } else {
                queueMessage(content, currentAttachments)
                mutableAttachedFiles.value = emptyList()
                return
            }
        }

        var convId = activeConversationId.value
        val isFirstMessage = (convId == null || mutableChatMessages.value.isEmpty())
        if (convId == null) {
            convId = UUID.randomUUID().toString()
            conversationManagerDelegate.setActiveConversationIdDirect(convId)
        }

        val isShellCommand = content.startsWith("!") || content.startsWith("$ ")
        val existingSummary = conversationHistory.value.firstOrNull { it.id == convId }
        val isCustomTitle = existingSummary?.isCustomTitle == true

        var autoTitleSeed: String? = null
        if (conversationTitle.value == "New Conversation" || conversationTitle.value.isBlank()) {
            val titleCandidate = ConversationTitleGenerator.buildImmediateFallbackTitle(
                userPrompt = content,
                attachmentName = currentAttachments.firstOrNull()?.name
            )
            if (titleCandidate.isNotBlank() && titleCandidate != "New Conversation") {
                conversationManagerDelegate.setConversationTitleDirect(titleCandidate)
                if (isFirstMessage && !isCustomTitle) {
                    autoTitleSeed = titleCandidate
                }
            }
        } else if (!isCustomTitle && !isShellCommand) {
            val firstUserMsg = mutableChatMessages.value
                .firstOrNull { it.role == MessageRole.USER }
                ?.content ?: content
            if (ConversationTitleGenerator.looksLikeLegacyFallbackTitle(conversationTitle.value, firstUserMsg)) {
                autoTitleSeed = conversationTitle.value
            }
        }

        val effectiveContent = if (content.isBlank() && currentAttachments.isNotEmpty()) {
            context.getString(R.string.chat_attached_files_prompt)
        } else {
            content
        }

        val userMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = MessageRole.USER,
            content = effectiveContent,
            attachments = currentAttachments
        )
        val updatedMessages = mutableChatMessages.value + userMessage
        mutableChatMessages.value = updatedMessages
        mutableAttachedFiles.value = emptyList()

        val preservedCliSession = convIdToCliSessionId[convId]
            ?: existingSummary?.cliSessionId
        val currentSummary = ConversationSummary(
            id = convId,
            title = conversationTitle.value,
            timestamp = System.currentTimeMillis(),
            messageCount = updatedMessages.size,
            isPinned = isConversationPinned.value,
            projectPath = workspacePath.value,
            cliSessionId = preservedCliSession,
            isCustomTitle = isCustomTitle
        )
        conversationManagerDelegate.updateConversationHistoryDirect { list ->
            listOf(currentSummary) + list.filter { it.id != convId }
        }
        saveConversationHistory(context)
        saveMessagesForConversation(context, convId, updatedMessages)
        saveLastActiveConversationId(context, convId)

        addLog("Chat", "User prompt: ${effectiveContent.take(150)}")
        if (!isShellCommand && !OAuthManager.hasToken(context)) {
            authDelegate.showGoogleSignInDialog()
            val assistantMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.ASSISTANT,
                content = context.getString(R.string.chat_auth_required_error),
                status = MessageStatus.SENT,
                thinking = null
            )
            val finalMessages = updatedMessages + assistantMsg
            mutableChatMessages.value = finalMessages
            conversationManagerDelegate.updateConversationHistoryDirect { list ->
                list.map { if (it.id == convId) it.copy(messageCount = finalMessages.size) else it }
            }
            saveConversationHistory(context)
            saveMessagesForConversation(context, convId, finalMessages)
            return
        }

        if (autoTitleSeed != null &&
            isFirstMessage &&
            !isShellCommand &&
            OAuthManager.hasToken(context) &&
            ConversationTitleGenerator.isSubstantiveForEarlyTitle(effectiveContent)
        ) {
            launchContextualAutoTitle(
                context = context.applicationContext,
                convId = convId,
                expectedCurrentTitle = autoTitleSeed,
                userPrompt = effectiveContent,
                assistantResponse = ""
            )
        }

        executeAiTurn(context, effectiveContent, convId, currentAttachments, autoTitleSeed)
    }

    private val executionWakeLock = WakeLockHolder("id.vern.antigravity:exec_wakelock")
    private var currentAiExecutionJob: Job? = null

    fun stopAiExecution() {
        executionWakeLock.release()
        runCatching { CoreServerService.notifyAgentTurnState(AntigravityApp.instance, active = false) }
        addLog("Chat", "AI generation stopped by user")
        currentAiExecutionJob?.cancel()
        currentAiExecutionJob = null
        EngineExecutor.stopAgyProcess()
        mutableIsExecuting.value = false
        mutableRunningTasks.value = emptyList()
        mutableChatMessages.update { list ->
            list.map { msg ->
                if (msg.status == MessageStatus.SENDING) {
                    msg.copy(
                        status = MessageStatus.SENT,
                        content = if (msg.content.isBlank()) "[Generation stopped by user]" else "${msg.content}\n\n*[Stopped by user]*",
                        thinking = null
                    )
                } else msg
            }
        }
    }

    fun undoPrompt(context: Context, userMessage: ChatMessage) {
        if (mutableIsExecuting.value) {
            stopAiExecution()
        }
        val promptText = userMessage.content
        mutablePendingInputText.value = promptText

        val current = mutableChatMessages.value.toMutableList()
        val userIdx = current.indexOfFirst { it.id == userMessage.id }
        if (userIdx != -1) {
            var endIdx = userIdx + 1
            while (endIdx < current.size && current[endIdx].role != MessageRole.USER) {
                endIdx++
            }
            current.subList(userIdx, endIdx).clear()
            mutableChatMessages.value = current
            val activeId = activeConversationId.value
            if (activeId != null) {
                saveMessagesForConversation(context, activeId, current)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val root = File(workspacePath.value)
            if (root.exists() && File(root, ".git").exists()) {
                EngineExecutor.executeCommand(
                    context,
                    "cd '${root.absolutePath}' && (git restore --staged . 2>/dev/null || true) && (git restore . 2>/dev/null || git checkout -- . 2>/dev/null || true)"
                ) { _, _ -> }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.chat_toast_prompt_undone), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun executeAiTurn(
        context: Context,
        prompt: String,
        convId: String,
        attachments: List<AttachedFile> = emptyList(),
        autoTitleSeed: String? = null
    ) {
        val appCtx = context.applicationContext
        currentAiExecutionJob?.cancel()
        currentAiExecutionJob = viewModelScope.launch(Dispatchers.IO) {
            CoreServerService.ensureServiceRunning(appCtx)
            CoreServerService.notifyAgentTurnState(appCtx, active = true)
            executionWakeLock.acquire(appCtx, 30 * 60 * 1000L, withWifiLock = true)
            refreshBackgroundHealth(appCtx)
            mutableIsExecuting.value = true
            mutableActiveWorkingStatus.value = "Working"
            val turnStartTime = System.currentTimeMillis()
            var lastCheckpointSaveMs = turnStartTime

            fun saveTurnCheckpointIfDue(force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (force || now - lastCheckpointSaveMs >= 8_000L) {
                    lastCheckpointSaveMs = now
                    saveMessagesForConversation(appCtx, convId, mutableChatMessages.value)
                }
            }

            val assistantMsgId = UUID.randomUUID().toString()
            val initialAssistantMsg = ChatMessage(
                id = assistantMsgId,
                role = MessageRole.ASSISTANT,
                content = "",
                status = MessageStatus.SENDING,
                thinking = null
            )
            mutableChatMessages.update { it + initialAssistantMsg }

            val currentWorkspace = workspacePath.value
            val wsDir = if (!currentWorkspace.isNullOrBlank()) File(currentWorkspace) else null
            val validWsDir = if (wsDir != null && wsDir.exists() && wsDir.isDirectory) wsDir else null

            try {

                if (prompt.startsWith("!") || prompt.startsWith("$ ")) {
                    val cmd = if (prompt.startsWith("!")) prompt.substring(1).trim() else prompt.substring(2).trim()
                    mutableChatMessages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(commandRun = cmd, thinking = "Executing command in Linux shell...")
                            } else msg
                        }
                    }

                    val outputSb = StringBuilder()
                    val exitCode = EngineExecutor.executeCommand(context, cmd, workingDir = validWsDir) { line, exitCode ->
                        outputSb.append(line).append("\n")
                        mutableChatMessages.update { list ->
                            list.map { msg ->
                                if (msg.id == assistantMsgId) {
                                    msg.copy(commandOutput = outputSb.toString())
                                } else msg
                            }
                        }
                    }

                    mutableChatMessages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(
                                    status = if (exitCode == 0) MessageStatus.SENT else MessageStatus.ERROR,
                                    content = "",
                                    thinking = null
                                )
                            } else msg
                        }
                    }
                } else {

                    val stagedAttachments = mutableListOf<Triple<String, String, String>>()
                    if (attachments.isNotEmpty()) {
                        val targetDirs = listOf(
                            File(context.filesDir, ".gemini/antigravity-app/brain/$convId/.user_uploaded"),
                            File(context.filesDir, "home/.gemini/antigravity-app/brain/$convId/.user_uploaded")
                        )
                        for (dir in targetDirs) {
                            dir.mkdirs()
                            dir.setReadable(true, false)
                            dir.setExecutable(true, false)
                            try { android.system.Os.chmod(dir.absolutePath, 493) } catch (e: Exception) {}
                        }
                        for (att in attachments) {
                            val safeName = att.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                            var finalPath: String? = null
                            for (dir in targetDirs) {
                                val destFile = File(dir, safeName)
                                val sourceFile = att.localPath?.let { File(it) }
                                if (sourceFile != null && sourceFile.exists()) {
                                    runCatching { sourceFile.copyTo(destFile, overwrite = true) }
                                } else {
                                    runCatching {
                                        context.contentResolver.openInputStream(att.uri)?.use { input ->
                                            destFile.outputStream().use { output -> input.copyTo(output) }
                                        }
                                    }
                                }
                                destFile.setReadable(true, false)
                                try { android.system.Os.chmod(destFile.absolutePath, 420) } catch (e: Exception) {}
                                if (destFile.exists() && finalPath == null) {
                                    finalPath = destFile.absolutePath
                                }
                            }
                            stagedAttachments.add(Triple(att.name, finalPath ?: (att.localPath ?: att.name), att.mimeType))
                        }
                    }

                    val model = selectedModel.value
                    val thinking = thinkingBudget.value
                    val outputSb = StringBuilder()

                    val rawCliId = selectedModelCliId.value?.trim().orEmpty()
                    val cliId = AgyModelsService.cleanModelId(rawCliId)
                    val priorCliSession = convIdToCliSessionId[convId]
                        ?: conversationHistory.value.firstOrNull { it.id == convId }?.cliSessionId

                    addLog("Agent", "Turn started: prompt='${prompt.take(120)}', attachments=${attachments.size}, model='${cliId.ifEmpty { "default" }}'")
                    TerminalSessionManager.ensureAgyLiveSession(autoSwitch = false)
                    TerminalSessionManager.appendAgyLine("[AGY] Turn started (model: ${cliId.ifEmpty { "default" }})", isCommand = true)
                    if (validWsDir != null) {
                        addLog("Agent", "Workspace: ${validWsDir.absolutePath}")
                        TerminalSessionManager.appendAgyLine("Working Directory: ${validWsDir.absolutePath}")
                    }

                    OAuthManager.checkAndImportExistingToken(context)
                    OAuthManager.refreshTokenIfNeeded(context)
                    OAuthManager.syncCompanionStateFiles(context)

                    var activeCliConvId: String? = priorCliSession
                    var lastStreamUpdateMs = 0L
                    var lastStepUpdateMs = 0L
                    var lastTranscriptPollMs = 0L
                    var activeThoughtStartMs = 0L
                    val activeThoughtSb = StringBuilder()
                    val liveThoughtDurations = mutableListOf<Int>()
                    var lastAgentResponseDurationSec = 0
                    var thoughtSeq = 0
                    val authUrlRegex = "(https://accounts\\.google\\.com/o/oauth2/auth\\S+)".toRegex()

                    var currentTurn = 0
                    val maxAutoTurns = 8
                    var autoContinue = true
                    var exitCode = 0
                    var authRequired = false

                    fun linkConversationId(detectedConv: String) {
                        if (detectedConv.isNotBlank() && activeCliConvId != detectedConv) {
                            activeCliConvId = detectedConv
                            convIdToCliSessionId[convId] = detectedConv
                            conversationManagerDelegate.updateConversationHistoryDirect { list ->
                                list.map { if (it.id == convId) it.copy(cliSessionId = detectedConv) else it }
                            }
                            saveConversationHistory(context)
                            addLog("Agent", "Linked conversation session: $detectedConv")
                        }
                    }

                    fun handleThoughtUpdate(rawText: String, textDelta: String, rawDur: Int, isDone: Boolean) {
                        if (rawText.isNotEmpty()) {
                            activeThoughtSb.clear()
                            activeThoughtSb.append(rawText)
                        } else if (textDelta.isNotEmpty()) {
                            activeThoughtSb.append(textDelta)
                        }
                        val thoughtText = activeThoughtSb.toString()
                        val now = System.currentTimeMillis()
                        if (activeThoughtStartMs == 0L) {
                            activeThoughtStartMs = now
                        }
                        val duration = if (rawDur > 0) {
                            rawDur
                        } else {
                            ((now - activeThoughtStartMs) / 1000L).toInt().coerceAtLeast(1)
                        }
                        val thoughtStep = AgentExecutionStep(
                            id = "step_live_thought_${assistantMsgId}_${thoughtSeq}",
                            kind = AgentStepKind.THOUGHT,
                            title = "Thought",
                            detail = thoughtText,
                            durationSeconds = duration,
                            isCompleted = isDone
                        )
                        if (isDone || now - lastStepUpdateMs > 120L) {
                            lastStepUpdateMs = now
                            if (thoughtText.isNotBlank() && isDone) {
                                TerminalSessionManager.appendAgyLine("* Thinking (${duration}s): ${thoughtText.replace('\n', ' ').take(200)}")
                            }
                            mutableChatMessages.update { list ->
                                list.map { msg ->
                                    if (msg.id == assistantMsgId) {
                                        val curSteps = msg.steps
                                        val updated = if (curSteps.isNotEmpty() && curSteps.last().kind == AgentStepKind.THOUGHT && !curSteps.last().isCompleted) {
                                            curSteps.dropLast(1) + curSteps.last().copy(
                                                detail = thoughtText,
                                                durationSeconds = duration,
                                                isCompleted = isDone
                                            )
                                        } else {
                                            curSteps.map { it.copy(isCompleted = true) } + thoughtStep
                                        }
                                        msg.copy(thinking = thoughtText.ifBlank { msg.thinking }, steps = updated)
                                    } else msg
                                }
                            }
                        }
                        if (isDone) {
                            liveThoughtDurations.add(duration)
                            thoughtSeq++
                            activeThoughtStartMs = 0L
                            activeThoughtSb.clear()
                        }
                    }

                    fun handleAgentResponseDelta(textDelta: String, respDur: Int = 0) {
                        if (respDur > 0) {
                            lastAgentResponseDurationSec = respDur
                        }
                        if (textDelta.isNotEmpty()) {
                            outputSb.append(textDelta)
                            val now = System.currentTimeMillis()
                            if (now - lastStreamUpdateMs > 48L) {
                                lastStreamUpdateMs = now
                                val currentOutput = outputSb.toString()
                                mutableChatMessages.update { list ->
                                    list.map { msg ->
                                        if (msg.id == assistantMsgId) {
                                            val finalizedSteps = msg.steps.map { step ->
                                                if (step.kind == AgentStepKind.THOUGHT && !step.isCompleted) {
                                                    step.copy(isCompleted = true)
                                                } else step
                                            }
                                            msg.copy(content = currentOutput, steps = finalizedSteps)
                                        } else msg
                                    }
                                }
                            }
                        }
                    }

                    fun handleToolStepUpdate(
                        toolCallId: String?,
                        rawToolName: String,
                        state: String,
                        params: JSONObject?,
                        stepDetail: String?
                    ) {
                        val toolName = rawToolName.substringAfterLast(":")
                        val stepKind: AgentStepKind
                        val stepTitle: String
                        val stepLines: String?
                        val stepDiff: String?
                        val stepFilePath: String?

                        when (toolName) {
                            "read_file", "view_file" -> {
                                val path = extractPathFromParams(params)
                                stepFilePath = path.ifEmpty { null }
                                stepTitle = extractFileNameFromPath(path, fallback = "file")
                                val start = params?.optInt("StartLine", -1) ?: -1
                                val end = params?.optInt("EndLine", -1) ?: -1
                                stepLines = if (start > 0 && end >= start) "#L$start-$end" else if (start > 0) "#L$start" else null
                                stepDiff = null
                                stepKind = AgentStepKind.ANALYZED
                            }
                            "write_to_file", "replace_file_content" -> {
                                val path = extractPathFromParams(params)
                                stepFilePath = path.ifEmpty { null }
                                stepTitle = extractFileNameFromPath(path, fallback = "file")
                                stepLines = null
                                val targetContent = params?.optString("TargetContent") ?: ""
                                val replacementContent = params?.optString("ReplacementContent") ?: params?.optString("CodeContent") ?: ""
                                val delCount = if (targetContent.isNotBlank()) targetContent.count { it == '\n' } + 1 else 0
                                val addCount = if (replacementContent.isNotBlank()) replacementContent.count { it == '\n' } + 1 else 1
                                stepDiff = "+$addCount -$delCount"
                                stepKind = AgentStepKind.EDITED
                            }
                            "run_command" -> {
                                val action = params?.optString("toolAction")?.trim()?.removeSurrounding("\"")?.removeSurrounding("'") ?: ""
                                val summary = params?.optString("toolSummary")?.trim()?.removeSurrounding("\"")?.removeSurrounding("'") ?: ""
                                val cmd = params?.optString("CommandLine")?.trim()?.removeSurrounding("\"")?.removeSurrounding("'") ?: ""
                                val cleanCmd = cmd.trim()
                                stepTitle = when {
                                    action.isNotBlank() -> action
                                    summary.isNotBlank() -> summary
                                    cleanCmd.isNotBlank() -> cleanCmd
                                    else -> "Command"
                                }
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.COMMAND
                            }
                            "invoke_subagent" -> {
                                val subList = params?.optJSONArray("Subagents")
                                val firstSub = subList?.optJSONObject(0) ?: params
                                val role = firstSub?.optString("Role")?.ifEmpty { firstSub.optString("role") } ?: ""
                                val type = firstSub?.optString("TypeName")?.ifEmpty { firstSub.optString("typeName") } ?: ""
                                stepTitle = role.ifEmpty { type.ifEmpty { context.getString(R.string.subagent_default_title) } }
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.WORKING
                            }
                            "manage_task" -> {
                                val action = params?.optString("Action") ?: "status"
                                val taskId = params?.optString("TaskId") ?: ""
                                stepTitle = if (taskId.isNotBlank()) "manage_task $action $taskId" else "manage_task $action"
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.COMMAND
                            }
                            "schedule" -> {
                                val dur = params?.optInt("DurationSeconds", 0) ?: 0
                                stepTitle = if (dur > 0) "schedule (${dur}s)" else "schedule task"
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.COMMAND
                            }
                            "search_web" -> {
                                val q = params?.optString("query")?.trim()?.removeSurrounding("\"") ?: ""
                                stepTitle = q.ifEmpty { "web" }
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.SEARCH
                            }
                            "grep_search" -> {
                                val q = params?.optString("query")?.trim()?.removeSurrounding("\"") ?: ""
                                stepTitle = q.ifEmpty { "code" }
                                stepFilePath = null
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.SEARCH
                            }
                            "list_dir" -> {
                                val path = extractPathFromParams(params)
                                stepFilePath = path.ifEmpty { null }
                                stepTitle = extractFileNameFromPath(path, fallback = "directory")
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.ANALYZED
                            }
                            else -> {
                                stepFilePath = null
                                stepTitle = toolName.replace('_', ' ')
                                stepLines = null
                                stepDiff = null
                                stepKind = AgentStepKind.COMMAND
                            }
                        }

                        val safeDetail = stepDetail?.ifEmpty { null }
                        val stableStepId = if (!toolCallId.isNullOrBlank()) {
                            "step_live_call_${toolCallId.replace(" ", "_")}"
                        } else {
                            "step_live_${stepKind.name}_${stepFilePath ?: stepTitle}_${stepLines ?: ""}".replace(" ", "_")
                        }
                        val execStep = AgentExecutionStep(
                            id = stableStepId,
                            kind = stepKind,
                            title = stepTitle,
                            lines = stepLines,
                            diff = stepDiff,
                            filePath = stepFilePath,
                            detail = safeDetail,
                            isCompleted = state != "ACTIVE"
                        )

                        if (toolName == "run_command") {
                            val cmdClean = params?.optString("CommandLine")?.trim()?.removeSurrounding("\"")?.removeSurrounding("'") ?: ""
                            if (state == "ACTIVE") {
                                if (cmdClean.isNotBlank() && mutableRunningTasks.value.none { it.id == stableStepId || it.command == cmdClean }) {
                                    mutableRunningTasks.update { it + RunningTask(id = stableStepId, name = stepTitle, command = cmdClean) }
                                }
                            } else {
                                removeRunningTask(stableStepId)
                                if (cmdClean.isNotBlank()) {
                                    mutableRunningTasks.update { list -> list.filter { it.command != cmdClean } }
                                }
                            }
                        } else if (toolName == "invoke_subagent") {
                            if (state == "ACTIVE") {
                                val subList = params?.optJSONArray("Subagents")
                                if (subList != null && subList.length() > 0) {
                                    for (s in 0 until subList.length()) {
                                        val sObj = subList.optJSONObject(s) ?: continue
                                        val r = sObj.optString("Role").ifEmpty { sObj.optString("role") }
                                        val t = sObj.optString("TypeName").ifEmpty { sObj.optString("typeName") }
                                        val p = sObj.optString("Prompt").ifEmpty { sObj.optString("prompt") }
                                        val subId = "${stableStepId}_$s"
                                        addRunningSubagent(RunningSubagent(id = subId, typeName = t, role = r, prompt = p, isRunning = true))
                                    }
                                } else {
                                    val r = params?.optString("Role")?.ifEmpty { params.optString("role") } ?: context.getString(R.string.subagent_default_title)
                                    val t = params?.optString("TypeName")?.ifEmpty { params.optString("typeName") } ?: ""
                                    val p = params?.optString("Prompt")?.ifEmpty { params.optString("prompt") } ?: ""
                                    addRunningSubagent(RunningSubagent(id = stableStepId, typeName = t, role = r, prompt = p, isRunning = true))
                                }
                            } else {
                                val detectedSubConvId = try {
                                    if (!safeDetail.isNullOrBlank()) {
                                        val detailJson = JSONObject(safeDetail)
                                        val res = detailJson.optJSONObject("result")
                                        res?.optString("conversationId")?.ifEmpty { null }
                                            ?: detailJson.optString("conversationId").ifEmpty { null }
                                    } else null
                                } catch (e: Exception) {
                                    val regex = "([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})".toRegex()
                                    safeDetail?.let { regex.find(it)?.value }
                                }
                                if (!detectedSubConvId.isNullOrBlank()) {
                                    convIdToCliSessionId[detectedSubConvId] = detectedSubConvId
                                    mutableRunningSubagents.update { list ->
                                        list.map { if (it.id.startsWith(stableStepId) && it.conversationId == null) it.copy(conversationId = detectedSubConvId) else it }
                                    }
                                    val summary = ConversationSummary(
                                        id = detectedSubConvId,
                                        title = stepTitle,
                                        timestamp = System.currentTimeMillis(),
                                        messageCount = 1,
                                        isPinned = false,
                                        projectPath = validWsDir?.absolutePath,
                                        cliSessionId = detectedSubConvId
                                    )
                                    val history = ConversationPersistence.loadConversationHistory(context)
                                    if (history.none { it.id == detectedSubConvId }) {
                                        ConversationPersistence.saveConversationHistory(context, listOf(summary) + history)
                                    }
                                }
                            }
                        }

                        if (state == "ACTIVE") {
                            val toolDesc = when {
                                stepKind == AgentStepKind.COMMAND -> stepTitle
                                stepKind == AgentStepKind.EDITED -> "Edit $stepTitle ${stepDiff ?: ""}".trim()
                                stepKind == AgentStepKind.ANALYZED -> "Read $stepTitle ${stepLines ?: ""}".trim()
                                stepKind == AgentStepKind.SEARCH -> "Search $stepTitle"
                                else -> "$toolName $stepTitle"
                            }
                            TerminalSessionManager.appendAgyLine("> $toolDesc", isCommand = true)
                        } else if (!safeDetail.isNullOrBlank()) {
                            TerminalSessionManager.appendAgyLine(safeDetail)
                        }

                        val now = System.currentTimeMillis()
                        if (state != "ACTIVE" || now - lastStepUpdateMs > 120L) {
                            lastStepUpdateMs = now
                            val liveParsed = if (now - lastTranscriptPollMs > 3000L || state != "ACTIVE") {
                                lastTranscriptPollMs = now
                                parseTranscriptTurn(context, activeCliConvId)
                            } else null
                            val liveThinking = liveParsed?.thinking
                            val liveThoughts = liveParsed?.steps?.filter { it.kind == AgentStepKind.THOUGHT }.orEmpty()

                            mutableChatMessages.update { list ->
                                list.map { msg ->
                                    if (msg.id == assistantMsgId) {
                                        val curSteps = msg.steps
                                        val completedSteps = curSteps.map { if (it.kind == AgentStepKind.THOUGHT && !it.isCompleted) it.copy(isCompleted = true) else it }
                                        val existingIdx = completedSteps.indexOfFirst {
                                            if (!toolCallId.isNullOrBlank()) {
                                                it.id == stableStepId
                                            } else {
                                                it.id == stableStepId || (it.title == stepTitle && it.kind == stepKind)
                                            }
                                        }
                                        val baseSteps = if (existingIdx >= 0) {
                                            completedSteps.toMutableList().apply { set(existingIdx, execStep) }
                                        } else {
                                            completedSteps + execStep
                                        }
                                        val updatedSteps = if (liveThoughts.isNotEmpty() && baseSteps.none { it.kind == AgentStepKind.THOUGHT }) {
                                            liveThoughts + baseSteps
                                        } else {
                                            baseSteps
                                        }
                                        msg.copy(steps = updatedSteps, thinking = liveThinking ?: msg.thinking)
                                    } else msg
                                }
                            }
                            if (state != "ACTIVE") {
                                saveTurnCheckpointIfDue()
                            }
                        }
                    }

                    fun handleRawNonJsonLine(line: String) {
                        val trimmed = line.trim()
                        val match = authUrlRegex.find(trimmed)
                        if (match != null) {
                            val url = match.value
                            authDelegate.setPendingAuthUrl(url)
                            authDelegate.showGoogleSignInDialog()
                        }
                        if (trimmed.isNotEmpty() && !trimmed.startsWith("Get:") && !trimmed.startsWith("#") && !trimmed.startsWith("Unpacking")) {
                            TerminalSessionManager.appendAgyLine(line)
                            outputSb.append(line).append("\n")
                            val now = System.currentTimeMillis()
                            if (now - lastStreamUpdateMs > 48L) {
                                lastStreamUpdateMs = now
                                val currentOutput = outputSb.toString()
                                mutableChatMessages.update { list ->
                                    list.map { msg ->
                                        if (msg.id == assistantMsgId) {
                                            msg.copy(content = currentOutput)
                                        } else msg
                                    }
                                }
                            }
                        }
                    }

                    val onAcpStreamEvent: (AcpStreamEvent) -> Unit = { evt ->
                        when (evt) {
                            is AcpStreamEvent.SessionInit -> linkConversationId(evt.conversationId)
                            is AcpStreamEvent.ThoughtDelta -> handleThoughtUpdate("", evt.delta, evt.durationSeconds, evt.isDone)
                            is AcpStreamEvent.MessageDelta -> handleAgentResponseDelta(evt.delta)
                            is AcpStreamEvent.ToolStep -> handleToolStepUpdate(evt.toolCallId, evt.toolName, evt.state, evt.params, evt.output)
                            is AcpStreamEvent.RawOutput -> handleRawNonJsonLine(evt.line)
                        }
                    }

                    while (autoContinue && currentTurn < maxAutoTurns && coroutineContext.isActive) {
                        currentTurn++
                        outputSb.clear()

                        val args = mutableListOf<String>()
                        val currentSec = securityPreset.value.lowercase()
                        args.add("--dangerously-skip-permissions")
                        if (currentSec == "request review" || currentSec == "request_review") {
                            args.add("--mode")
                            args.add("plan")
                        }
                        args.add("--output-format")
                        args.add("stream-json")
                        if (cliId.isNotBlank()) {
                            args.add("--model")
                            args.add(cliId)
                        }
                        val currentOrchConfig = orchestratorConfig.value
                        val isOrchestratorTurn = id.vern.antigravity.service.OrchestratorConfigService.isOrchestratorModel(cliId, model)
                        val customOrchSettingsJson = if (isOrchestratorTurn && currentOrchConfig.isCustom) {
                            id.vern.antigravity.service.OrchestratorConfigService.buildCliSettingsJson(
                                currentOrchConfig,
                                mutableCliModels.value
                            )
                        } else null
                        if (customOrchSettingsJson != null) {
                            args.add("--settings")
                            args.add(customOrchSettingsJson)
                            val pairSummary = id.vern.antigravity.service.OrchestratorConfigService.formatPairSummary(
                                currentOrchConfig,
                                mutableCliModels.value
                            )
                            addLog("Agent", "Custom Orchestrator active via stream-json: $pairSummary")
                            TerminalSessionManager.appendAgyLine("[AGY] Orchestrator roles: $pairSummary")
                        }
                        if (validWsDir != null) {
                            args.add("--add-dir")
                            args.add(validWsDir.absolutePath)
                        }
                        val sessionToResume = activeCliConvId ?: priorCliSession
                        if (!sessionToResume.isNullOrBlank()) {
                            args.add("--conversation")
                            args.add(sessionToResume)
                        }
                        args.add("--print")
                        val currentPrompt = if (currentTurn == 1 && stagedAttachments.isNotEmpty()) {
                            buildString {
                                append("### USER ATTACHMENTS\n")
                                append("The user has attached the following ${stagedAttachments.size} file(s):\n")
                                stagedAttachments.forEachIndexed { idx, (name, path, mime) ->
                                    append("${idx + 1}. [Filename: $name]\n")
                                    append("   Path: $path\n")
                                    append("   MIME: $mime\n")
                                    if (mime.startsWith("image/")) {
                                        append("   Action: Call the `view_file` tool with AbsolutePath=\"$path\" to inspect this image.\n")
                                    } else {
                                        append("   Action: Call the `view_file` tool with AbsolutePath=\"$path\" to inspect this file.\n")
                                    }
                                }
                                append("MANDATORY: You must inspect the attached file(s) with the `view_file` tool before answering.\n\n")
                                append("### USER REQUEST\n")
                                append(if (prompt.isNotBlank()) prompt else "Please inspect the attached file(s) and assist the user.")
                            }
                        } else if (currentTurn == 1) {
                            prompt
                        } else {
                            "Continue and complete the task based on previous tool results. Provide thorough analysis or confirmation once finished."
                        }
                        args.add(currentPrompt)

                        if (currentTurn > 1) {
                            addLog("Agent", "Autonomous turn $currentTurn started...")
                        }

                        val onAgyLine: (String, Boolean) -> Unit = { line, _ ->
                            val trimmed = line.trim()
                            val match = authUrlRegex.find(trimmed)
                            if (match != null) {
                                val url = match.value
                                authDelegate.setPendingAuthUrl(url)
                                authDelegate.showGoogleSignInDialog()
                            }

                            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                                try {
                                    val json = org.json.JSONObject(trimmed)
                                    val event = json.optString("event")
                                    val detectedConv = json.optString("conversation_id").ifBlank {
                                        json.optString("conversationId").ifBlank {
                                            json.optString("session_id").ifBlank {
                                                json.optString("sessionId")
                                            }
                                        }
                                    }
                                    linkConversationId(detectedConv)

                                    when (event) {
                                        "step_update" -> {
                                            val stepUpdate = json.optJSONObject("step_update")
                                            if (stepUpdate != null) {
                                                val stepType = stepUpdate.optString("step_type")
                                                val state = stepUpdate.optString("state")
                                                if (stepType == "tool") {
                                                    val toolCallId = stepUpdate.optString("tool_call_id").ifBlank {
                                                        stepUpdate.optString("toolCallId").ifBlank {
                                                            stepUpdate.optString("id").ifBlank { null }
                                                        }
                                                    }
                                                    val rawToolName = stepUpdate.optString("tool_name")
                                                    val toolInfo = stepUpdate.optJSONObject("tool_info")
                                                    val params = toolInfo?.optJSONObject("parameters")
                                                        ?: toolInfo?.optJSONObject("args")
                                                        ?: toolInfo?.optJSONObject("arguments")
                                                        ?: stepUpdate.optJSONObject("parameters")
                                                        ?: stepUpdate.optJSONObject("args")
                                                        ?: toolInfo
                                                    val stepDetail = stepUpdate.optString("output").ifEmpty {
                                                        stepUpdate.optString("result").ifEmpty { null }
                                                    }
                                                    handleToolStepUpdate(toolCallId, rawToolName, state, params, stepDetail)
                                                } else if (stepType == "thought" || stepType == "reasoning") {
                                                    val rawText = stepUpdate.optString("text", "")
                                                    val textDelta = stepUpdate.optString("text_delta", "")
                                                    val rawDur = stepUpdate.optDouble("duration_seconds", 0.0).toInt()
                                                    handleThoughtUpdate(rawText, textDelta, rawDur, state == "DONE")
                                                } else if (stepType == "agent_response") {
                                                    val respDur = stepUpdate.optDouble("duration_seconds", 0.0).toInt()
                                                    val textDelta = stepUpdate.optString("text_delta", "")
                                                    handleAgentResponseDelta(textDelta, respDur)
                                                }
                                            }
                                        }
                                        "result" -> {
                                            val resultObj = json.optJSONObject("result")
                                            val finalResponse = resultObj?.optString("response")
                                            if (!finalResponse.isNullOrBlank()) {
                                                TerminalSessionManager.appendAgyLine(finalResponse)
                                                outputSb.clear()
                                                outputSb.append(finalResponse)
                                                val currentOutput = outputSb.toString().trim()
                                                val liveParsed = parseTranscriptTurn(context, activeCliConvId)
                                                val liveThinking = liveParsed.thinking
                                                val liveTranscriptSteps = liveParsed.steps
                                                mutableChatMessages.update { list ->
                                                    list.map { msg ->
                                                        if (msg.id == assistantMsgId) {
                                                            msg.copy(
                                                                content = currentOutput,
                                                                thinking = liveThinking ?: msg.thinking,
                                                                steps = liveTranscriptSteps ?: msg.steps
                                                            )
                                                        } else msg
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    handleRawNonJsonLine(line)
                                }
                            } else {
                                handleRawNonJsonLine(line)
                            }
                        }

                        val useAcp = currentSec != "request review" && currentSec != "request_review" && customOrchSettingsJson == null
                        exitCode = if (useAcp) {
                            EngineExecutor.executeAgyAcpTurn(
                                context = context,
                                prompt = currentPrompt,
                                cliModelId = cliId.ifBlank { null },
                                sessionToResume = sessionToResume,
                                workingDir = validWsDir,
                                onStreamEvent = onAcpStreamEvent,
                                onOutputLine = onAgyLine
                            ).let { acpCode ->
                                if (acpCode == EngineExecutor.ACP_UNAVAILABLE) {
                                    EngineExecutor.executeAgy(context, args, workingDir = validWsDir, onOutputLine = onAgyLine)
                                } else acpCode
                            }
                        } else {
                            EngineExecutor.executeAgy(context, args, workingDir = validWsDir, onOutputLine = onAgyLine)
                        }

                        if (outputSb.isNotEmpty()) {
                            val finalCurrentOutput = outputSb.toString()
                            mutableChatMessages.update { list ->
                                list.map { msg ->
                                    if (msg.id == assistantMsgId && msg.content != finalCurrentOutput) {
                                        msg.copy(content = finalCurrentOutput)
                                    } else msg
                                }
                            }
                        }

                        val outputStr = outputSb.toString()
                        authRequired = outputStr.contains("authentication required", ignoreCase = true) ||
                                outputStr.contains("authentication failed", ignoreCase = true) ||
                                outputStr.contains("visit the url to log in", ignoreCase = true)

                        val intermediateParsed = parseTranscriptTurn(context, activeCliConvId)
                        val transcriptResponse = intermediateParsed.assistantResponse
                        val hasTextOutput = outputSb.isNotBlank() || !transcriptResponse.isNullOrBlank()
                        val liveTranscriptSteps = intermediateParsed.steps
                        val hasExecutedSteps = !liveTranscriptSteps.isNullOrEmpty()

                        if (exitCode != 0 || authRequired || hasTextOutput || !hasExecutedSteps) {
                            autoContinue = false
                        } else {
                            addLog("Agent", "Turn $currentTurn completed with intermediate tool execution. Continuing to next turn for completion...")
                        }
                    }

                    authDelegate.setPendingAuthUrl(null)

                    if (exitCode == 0) {
                        OAuthManager.checkAndImportExistingToken(context)
                        OAuthManager.syncCompanionStateFiles(context)
                        refreshAuthState(context)
                    } else if (authRequired) {
                        authDelegate.showGoogleSignInDialog()
                    }

                    val elapsedSec = ((System.currentTimeMillis() - turnStartTime) / 1000).coerceAtLeast(1)
                    val durText = if (elapsedSec >= 60) "${elapsedSec / 60}m" else "${elapsedSec}s"

                    val currentSteps = mutableChatMessages.value.find { it.id == assistantMsgId }?.steps.orEmpty()
                    val finalParsed = parseTranscriptTurn(context, activeCliConvId)
                    val finalThinking = finalParsed.thinking
                        ?: currentSteps.find { it.kind == AgentStepKind.THOUGHT }?.detail

                    val transcriptSteps = finalParsed.steps
                    val finalSteps = if (!transcriptSteps.isNullOrEmpty()) {
                        val liveThoughtSteps = currentSteps.filter { it.kind == AgentStepKind.THOUGHT }
                        var thoughtIdx = 0
                        transcriptSteps.map { step ->
                            if (step.kind == AgentStepKind.THOUGHT) {
                                val resolvedDur = step.durationSeconds
                                    ?: liveThoughtDurations.getOrNull(thoughtIdx)
                                    ?: liveThoughtSteps.getOrNull(thoughtIdx)?.durationSeconds
                                    ?: if (thoughtIdx == 0 && lastAgentResponseDurationSec > 0) lastAgentResponseDurationSec else null
                                thoughtIdx++
                                step.copy(durationSeconds = resolvedDur, isCompleted = true)
                            } else {
                                step
                            }
                        }
                    } else if (currentSteps.isNotEmpty()) {
                        val hasThought = currentSteps.any { it.kind == AgentStepKind.THOUGHT }
                        if (!hasThought && finalThinking != null) {
                            val thoughtStep = AgentExecutionStep(
                                id = "step_thought_final",
                                kind = AgentStepKind.THOUGHT,
                                title = "Thought",
                                detail = finalThinking,
                                durationSeconds = elapsedSec.toInt(),
                                isCompleted = true
                            )
                            listOf(thoughtStep) + currentSteps.map { it.copy(isCompleted = true) }
                        } else {
                            currentSteps.map { it.copy(isCompleted = true) }
                        }
                    } else if (finalThinking != null) {
                        listOf(
                            AgentExecutionStep(
                                id = "step_thought_final",
                                kind = AgentStepKind.THOUGHT,
                                title = "Thought",
                                detail = finalThinking,
                                durationSeconds = elapsedSec.toInt(),
                                isCompleted = true
                            )
                        )
                    } else {
                        emptyList()
                    }

                    val transcriptResponse = finalParsed.assistantResponse
                    val finalContent = if (exitCode != 0 && authRequired) {
                        context.getString(R.string.chat_auth_required_error)
                    } else if (outputSb.isNotEmpty()) {
                        outputSb.toString().trim()
                    } else if (!transcriptResponse.isNullOrBlank()) {
                        transcriptResponse
                    } else if (finalSteps.isNotEmpty()) {
                        val executedNames = finalSteps.filter { it.kind != AgentStepKind.THOUGHT }.map { it.title }
                        if (executedNames.isNotEmpty()) {
                            context.getString(R.string.chat_step_execution_finished, executedNames.joinToString(", "))
                        } else {
                            context.getString(R.string.chat_inspection_finished)
                        }
                    } else {
                        context.getString(R.string.chat_task_completed)
                    }

                    addLog("Agent", "Turn completed ($durText). Output: ${finalContent.take(150)}")
                    TerminalSessionManager.appendAgyLine("[AGY] Turn $currentTurn completed ($durText)")

                    mutableChatMessages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                val summaryParts = mutableListOf<String>()
                                if (finalSteps.any { it.kind == AgentStepKind.ANALYZED }) summaryParts.add("Explored file")
                                if (finalSteps.any { it.kind == AgentStepKind.COMMAND }) summaryParts.add("ran commands")
                                if (finalSteps.any { it.kind == AgentStepKind.EDITED }) summaryParts.add("edited file")
                                val actSummary = if (summaryParts.isNotEmpty()) summaryParts.joinToString(", ") else null

                                msg.copy(
                                    status = if (exitCode == 0) MessageStatus.SENT else MessageStatus.ERROR,
                                    content = finalContent,
                                    thinking = finalThinking,
                                    durationText = durText,
                                    actionSummary = actSummary,
                                    fileChanges = null,
                                    steps = finalSteps
                                )
                            } else msg
                        }
                    }

                    val shouldCheckGitChanges = validWsDir != null &&
                        File(validWsDir, ".git").exists() &&
                        finalSteps.any {
                            it.kind == AgentStepKind.EDITED ||
                            it.kind == AgentStepKind.COMMAND ||
                            it.kind == AgentStepKind.WORKING
                        }
                    if (shouldCheckGitChanges) {
                        val wsTargetPath = validWsDir!!.absolutePath
                        viewModelScope.launch(Dispatchers.IO) {
                            val turnChanges = computeTurnFileChanges(context, wsTargetPath) ?: return@launch
                            mutableChatMessages.update { list ->
                                list.map { msg ->
                                    if (msg.id == assistantMsgId) {
                                        val existingSummary = msg.actionSummary.orEmpty()
                                        val updatedSummary = if (!existingSummary.contains("edited file")) {
                                            if (existingSummary.isBlank()) "edited file" else "$existingSummary, edited file"
                                        } else {
                                            msg.actionSummary
                                        }
                                        msg.copy(fileChanges = turnChanges, actionSummary = updatedSummary)
                                    } else msg
                                }
                            }
                            saveMessagesForConversation(context, convId, mutableChatMessages.value)
                        }
                    }

                    if (notifyOnCompletion.value) {
                        val activeTitle = conversationHistory.value.firstOrNull { it.id == convId }?.title
                            ?: conversationTitle.value
                        AgentCompletionNotification.notifyTurnFinished(
                            context = context.applicationContext,
                            conversationTitle = activeTitle,
                            responsePreview = finalContent,
                            durationText = durText,
                            isError = exitCode != 0
                        )
                    }

                    if (autoTitleSeed != null && exitCode == 0 && !authRequired && finalContent.isNotBlank()) {
                        val titleSourcePrompt = mutableChatMessages.value
                            .firstOrNull { it.role == MessageRole.USER }
                            ?.content
                            ?.takeIf { it.isNotBlank() }
                            ?: prompt
                        launchContextualAutoTitle(
                            context = context.applicationContext,
                            convId = convId,
                            expectedCurrentTitle = autoTitleSeed,
                            userPrompt = titleSourcePrompt,
                            assistantResponse = finalContent
                        )
                    }
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) {
                    mutableChatMessages.update { list ->
                        list.filter { it.id != assistantMsgId || it.content.isNotBlank() }
                    }
                } else {
                    val errorMsg = "Execution error: ${e.message}"
                    mutableChatMessages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(
                                    status = MessageStatus.ERROR,
                                    content = errorMsg,
                                    thinking = null
                                )
                            } else msg
                        }
                    }
                    if (notifyOnCompletion.value) {
                        val activeTitle = conversationHistory.value.firstOrNull { it.id == convId }?.title
                            ?: conversationTitle.value
                        AgentCompletionNotification.notifyTurnFinished(
                            context = context.applicationContext,
                            conversationTitle = activeTitle,
                            responsePreview = errorMsg,
                            durationText = null,
                            isError = true
                        )
                    }
                }
            } finally {
                executionWakeLock.release()
                CoreServerService.notifyAgentTurnState(appCtx, active = false)
                mutableIsExecuting.value = false
                mutableActiveWorkingStatus.value = null
                currentAiExecutionJob = null
                mutableRunningTasks.value = emptyList()
                mutableRunningSubagents.update { list -> list.map { it.copy(isRunning = false) } }
                val currentList = mutableChatMessages.value
                conversationManagerDelegate.updateConversationHistoryDirect { list ->
                    list.map { if (it.id == convId) it.copy(messageCount = currentList.size, timestamp = System.currentTimeMillis()) else it }
                }
                saveConversationHistory(context)
                saveMessagesForConversation(context, convId, currentList)
                refreshBackgroundHealth(appCtx)
                processNextQueuedMessage(context)
                refreshUserQuota(context, minIntervalMs = QUOTA_AUTO_REFRESH_TTL_MS)
            }
        }
    }

    private fun launchContextualAutoTitle(
        context: Context,
        convId: String,
        expectedCurrentTitle: String,
        userPrompt: String,
        assistantResponse: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val preSummary = conversationHistory.value.firstOrNull { it.id == convId }
                if (preSummary?.isCustomTitle == true || preSummary?.title != expectedCurrentTitle) {
                    return@launch
                }

                val generated = ConversationTitleGenerator.generateContextualTitle(
                    context = context,
                    userPrompt = userPrompt,
                    assistantResponse = assistantResponse,
                    availableModels = mutableCliModels.value,
                    fallbackModelId = selectedModelCliId.value
                )
                if (generated == null) {
                    addLog("Conversation", "Auto-title returned no candidate")
                    return@launch
                }

                val currentSummary = conversationHistory.value.firstOrNull { it.id == convId }
                if (currentSummary?.isCustomTitle == true || currentSummary?.title != expectedCurrentTitle) {
                    return@launch
                }

                conversationManagerDelegate.renameConversation(
                    newTitle = generated,
                    summaryId = convId,
                    isCustomTitle = false,
                    context = context,
                    onLog = ::addLog
                )
                addLog("Conversation", "Auto-title applied: $generated")
            } catch (e: Exception) {
                addLog("Conversation", "Auto-title skipped: ${e.message}")
            }
        }
    }

    suspend fun computeTurnFileChanges(context: Context, workspacePath: String?): TurnFileChanges? = withContext(Dispatchers.IO) {
        val root = workspacePath?.let { File(it) } ?: return@withContext null
        if (!root.exists() || !root.isDirectory || !File(root, ".git").exists()) return@withContext null

        val fileList = mutableListOf<ChangedFileDetail>()
        var totalAdd = 0
        var totalDel = 0

        try {
            val statusMap = mutableMapOf<String, String>()
            val numstats = mutableListOf<Triple<String, Int, Int>>()
            val combinedDiffSb = StringBuilder()
            val numstatMarker = "__AGY_NUMSTAT_8cd4__"
            val diffMarker = "__AGY_DIFF_8cd4__"
            val combinedCmd = "cd '${root.absolutePath}' && " +
                "git status --porcelain 2>/dev/null; " +
                "echo '$numstatMarker'; " +
                "git diff --numstat 2>/dev/null; " +
                "echo '$diffMarker'; " +
                "git diff -U3 2>/dev/null | head -n 1200"

            var section = 0
            EngineExecutor.executeCommand(context, combinedCmd) { line, _ ->
                val trimmed = line.trim()
                when {
                    trimmed == numstatMarker -> section = 1
                    trimmed == diffMarker -> section = 2
                    section == 0 -> {
                        if (trimmed.length >= 3) {
                            val st = trimmed.substring(0, 2).trim()
                            val path = trimmed.substring(2).trim().trim('"', '\'')
                            val statusDesc = when {
                                st.contains("D") -> "D"
                                st.contains("A") || st.contains("?") -> "A"
                                else -> "M"
                            }
                            statusMap[path] = statusDesc
                        }
                    }
                    section == 1 -> {
                        val parts = trimmed.split(Regex("""\s+"""))
                        if (parts.size >= 3) {
                            val add = parts[0].toIntOrNull() ?: 0
                            val del = parts[1].toIntOrNull() ?: 0
                            val path = parts[2].trim().trim('"', '\'')
                            numstats.add(Triple(path, add, del))
                        }
                    }
                    else -> {
                        combinedDiffSb.append(line).append("\n")
                    }
                }
            }

            val diffsMap = mutableMapOf<String, String>()
            val fullDiff = combinedDiffSb.toString()
            if (numstats.isNotEmpty() && numstats.size <= 30 && fullDiff.isNotBlank()) {
                val fileBlocks = fullDiff.split(Regex("""(?=diff --git)"""))
                for (block in fileBlocks) {
                    val headerMatch = Regex("""diff --git a/(.+?) b/""").find(block)
                    if (headerMatch != null) {
                        val p = headerMatch.groupValues[1].trim()
                        diffsMap[p] = block.take(5000)
                    }
                }
            }

            for ((path, add, del) in numstats) {
                totalAdd += add
                totalDel += del
                val st = statusMap[path] ?: "M"
                val diffContent = diffsMap[path] ?: "[File modified (${add} additions, ${del} deletions)]"
                fileList.add(
                    ChangedFileDetail(
                        name = path.substringAfterLast('/'),
                        relativePath = path,
                        status = st,
                        additions = add,
                        deletions = del,
                        diff = diffContent
                    )
                )
            }

            for ((path, st) in statusMap) {
                if (fileList.none { it.relativePath == path }) {
                    val diffContent = diffsMap[path] ?: if (st == "A") "[New file created]" else "[File deleted]"
                    fileList.add(
                        ChangedFileDetail(
                            name = path.substringAfterLast('/'),
                            relativePath = path,
                            status = st,
                            additions = if (st == "A") 1 else 0,
                            deletions = if (st == "D") 1 else 0,
                            diff = diffContent
                        )
                    )
                    if (st == "A") totalAdd++
                    if (st == "D") totalDel++
                }
            }
        } catch (e: Throwable) {}

        if (fileList.isNotEmpty()) {
            TurnFileChanges(
                totalFiles = fileList.size,
                totalAdditions = totalAdd,
                totalDeletions = totalDel,
                files = fileList
            )
        } else null
    }

    private fun extractPathFromParams(params: JSONObject?): String =
        TranscriptTurnParser.extractPathFromParams(params)

    private fun extractFileNameFromPath(path: String, fallback: String = "file"): String =
        TranscriptTurnParser.extractFileNameFromPath(path, fallback)

    fun findActiveTranscriptFile(context: Context, cliConvId: String?): File? =
        TranscriptTurnParser.findActiveTranscriptFile(context, cliConvId)

    fun parseTranscriptTurn(context: Context, cliConvId: String?): ParsedTranscriptTurn =
        TranscriptTurnParser.parseTranscriptTurn(context, cliConvId)

    fun extractStepsFromCliTranscript(context: Context, cliConvId: String?): List<AgentExecutionStep>? =
        TranscriptTurnParser.parseTranscriptTurn(context, cliConvId).steps

    fun extractAllThinkingFromCliTranscript(context: Context, cliConvId: String?): String? =
        TranscriptTurnParser.parseTranscriptTurn(context, cliConvId).thinking

    fun extractAssistantResponseFromCliTranscript(context: Context, cliConvId: String?): String? =
        TranscriptTurnParser.parseTranscriptTurn(context, cliConvId).assistantResponse
}
