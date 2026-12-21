package id.vern.antigravity.service

import android.content.Context
import org.json.JSONObject
import java.io.File

data class OrchestratorConfig(
    val plannerCliId: String = "",
    val executorCliId: String = ""
) {
    val isCustom: Boolean
        get() = plannerCliId.isNotBlank() || executorCliId.isNotBlank()
}

data class OrchestratorModelFamily(
    val displayName: String,
    val provider: String,
    val bareCliId: String?,
    val effortCliIds: Map<String, String>,
    val efforts: List<String>
) {
    fun cliIdFor(effort: String?): String? {
        if (!effort.isNullOrBlank()) {
            effortCliIds.entries.firstOrNull { it.key.equals(effort, ignoreCase = true) }?.let { return it.value }
        }
        return bareCliId
            ?: effortCliIds.entries.firstOrNull { it.key.equals("High", ignoreCase = true) }?.value
            ?: effortCliIds.entries.firstOrNull { it.key.equals("Medium", ignoreCase = true) }?.value
            ?: effortCliIds.values.firstOrNull()
    }

    fun containsCliId(cliId: String): Boolean {
        if (cliId.isBlank()) return false
        return bareCliId.equals(cliId, ignoreCase = true) ||
            effortCliIds.values.any { it.equals(cliId, ignoreCase = true) }
    }

    fun effortForCliId(cliId: String): String? {
        if (cliId.isBlank()) return null
        return effortCliIds.entries.firstOrNull { it.value.equals(cliId, ignoreCase = true) }?.key
    }
}

object OrchestratorConfigService {
    const val ORCHESTRATOR_MODEL_ID = "Orchestrator"

    private fun getCandidateSettingsFiles(context: Context): List<File> = listOf(
        File(context.filesDir, ".gemini/settings.json"),
        File(context.filesDir, "home/.gemini/settings.json"),
        File(context.filesDir, ".gemini/antigravity-cli/settings.json"),
        File(context.filesDir, "home/.gemini/antigravity-cli/settings.json")
    )

    fun isOrchestratorModel(cliId: String?, displayName: String? = null): Boolean {
        val id = cliId?.trim()?.lowercase().orEmpty()
        val name = displayName?.trim()?.lowercase().orEmpty()
        return id.contains("orchestrator") || name.contains("orchestrator")
    }

    fun hasOrchestratorSupport(catalog: List<CliModel>): Boolean =
        catalog.any { isOrchestratorModel(it.cliId, it.displayName) }

    fun plannerFamilies(catalog: List<CliModel>): List<OrchestratorModelFamily> {
        val nonOrch = catalog.filterNot { isOrchestratorModel(it.cliId, it.displayName) }
        val preferred = nonOrch.filter { m ->
            val key = "${m.cliId} ${m.displayName}".lowercase()
            key.contains("neon") || key.contains("carbon") || key.contains("opus") || key.contains("argon")
        }
        return groupToFamilies(if (preferred.isNotEmpty()) preferred else nonOrch)
    }

    fun executorFamilies(catalog: List<CliModel>): List<OrchestratorModelFamily> {
        val nonOrch = catalog.filterNot { isOrchestratorModel(it.cliId, it.displayName) }
        val preferred = nonOrch.filter { m ->
            val key = "${m.cliId} ${m.displayName}".lowercase()
            key.contains("hydrogen") || key.contains("helium") || key.contains("neon") || key.contains("sonnet") || key.contains("flash")
        }
        return groupToFamilies(if (preferred.isNotEmpty()) preferred else nonOrch)
    }

    private fun groupToFamilies(models: List<CliModel>): List<OrchestratorModelFamily> {
        val grouped = linkedMapOf<String, MutableList<CliModel>>()
        models.forEach { grouped.getOrPut(it.displayName) { mutableListOf() }.add(it) }
        return grouped.values.map { variants ->
            val first = variants.first()
            val bare = variants.firstOrNull { it.effort.isEmpty() }
            val effortCliIds = variants.filter { it.effort.isNotEmpty() }
                .associate { it.effort to it.cliId }
            val provider = first.provider.ifBlank { AgyModelsService.providerForDisplayName(first.displayName) }
            OrchestratorModelFamily(
                displayName = first.displayName,
                provider = provider,
                bareCliId = bare?.cliId,
                effortCliIds = effortCliIds,
                efforts = AgyModelsService.EFFORT_LEVELS.filter { it in effortCliIds }
            )
        }
    }

    fun resolveOrchestratorCliId(plannerCliId: String, catalog: List<CliModel>): String? {
        val orchModels = catalog.filter { isOrchestratorModel(it.cliId, it.displayName) }
        if (orchModels.isEmpty()) return null
        val lower = plannerCliId.trim().lowercase()
        return when {
            lower.contains("carbon") ->
                orchModels.firstOrNull { it.cliId.equals("gemini-pro-orchestrator", ignoreCase = true) }
                    ?: orchModels.firstOrNull { it.displayName.contains("carbon", ignoreCase = true) }
            lower.contains("argon") ->
                orchModels.firstOrNull { it.cliId.equals("gemini-pro-orchestrator-argon", ignoreCase = true) }
                    ?: orchModels.firstOrNull { it.displayName.contains("argon", ignoreCase = true) }
            else ->
                orchModels.firstOrNull { it.cliId.equals("gemini-pro-orchestrator-neon", ignoreCase = true) }
                    ?: orchModels.firstOrNull { it.displayName.contains("neon", ignoreCase = true) }
        }?.cliId ?: orchModels.first().cliId
    }

    fun shortModelLabel(cliId: String, catalog: List<CliModel>, fallbackLabel: String = "Auto"): String {
        val clean = cliId.trim()
        if (clean.isEmpty()) return fallbackLabel
        val matched = catalog.firstOrNull { it.cliId.equals(clean, ignoreCase = true) || it.label.equals(clean, ignoreCase = true) }
        if (matched != null) {
            val shortName = matched.displayName
                .removePrefix("Gemini 4 ")
                .removePrefix("Gemini ")
                .removePrefix("Claude ")
                .trim()
            return if (matched.effort.isNotBlank()) "$shortName (${matched.effort})" else shortName
        }
        return clean
    }

    fun formatPairSummary(config: OrchestratorConfig, catalog: List<CliModel>): String {
        if (!config.isCustom) return "Auto (Default)"
        val p = shortModelLabel(config.plannerCliId, catalog, "Auto")
        val e = shortModelLabel(config.executorCliId, catalog, "Auto")
        return "$p & $e"
    }

    private val TRAILING_LABEL_EFFORT_REGEX = Regex("\\s*\\((Low|Medium|High|XHigh|Max)\\)\\s*$", RegexOption.IGNORE_CASE)
    private val TRAILING_SLUG_EFFORT_REGEX = Regex("-(low|medium|high|xhigh|max)$", RegexOption.IGNORE_CASE)
    private val CLAUDE_VERSION_SERIES = setOf("opus", "sonnet", "haiku")

    fun cliIdToLabel(cliIdOrLabel: String, catalog: List<CliModel> = emptyList()): String {
        val raw = cliIdOrLabel.trim()
        if (raw.isEmpty()) return ""
        val matched = catalog.firstOrNull {
            it.label.equals(raw, ignoreCase = true) || it.cliId.equals(raw, ignoreCase = true)
        }
        if (matched != null) {
            return matched.label
        }
        if (raw.contains(' ') || raw.contains('(')) {
            return raw
        }

        val clean = AgyModelsService.cleanModelId(raw)
        if (clean.isEmpty()) return ""
        val effortMatch = TRAILING_SLUG_EFFORT_REGEX.find(clean)
        val normalizedEffort = effortMatch?.groupValues?.get(1)?.let { AgyModelsService.normalizeEffort(it) }
        val baseSlug = if (effortMatch != null) {
            clean.substring(0, effortMatch.range.first)
        } else {
            clean
        }
        val tokens = baseSlug.split('-').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return clean

        val formatted = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val lower = tok.lowercase()
            if (lower == "gpt") {
                formatted.add("GPT")
                i++
                continue
            }
            if (lower in CLAUDE_VERSION_SERIES) {
                formatted.add(tok.replaceFirstChar { it.uppercaseChar() })
                if (i + 2 < tokens.size && tokens[i + 1].all { it.isDigit() } && tokens[i + 2].all { it.isDigit() }) {
                    formatted.add("${tokens[i + 1]}.${tokens[i + 2]}")
                    i += 3
                    continue
                }
                i++
                continue
            }
            formatted.add(tok.replaceFirstChar { it.uppercaseChar() })
            i++
        }
        val baseLabel = formatted.joinToString(" ")
        return if (!normalizedEffort.isNullOrBlank()) "$baseLabel ($normalizedEffort)" else baseLabel
    }

    fun labelOrIdToCliId(raw: String, catalog: List<CliModel> = emptyList()): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val matched = catalog.firstOrNull {
            it.cliId.equals(trimmed, ignoreCase = true) || it.label.equals(trimmed, ignoreCase = true)
        }
        if (matched != null) {
            return matched.cliId
        }
        if (!trimmed.contains(' ') && !trimmed.contains('(')) {
            return AgyModelsService.cleanModelId(trimmed)
        }

        val effortMatch = TRAILING_LABEL_EFFORT_REGEX.find(trimmed)
        val effortSlug = effortMatch?.groupValues?.get(1)?.lowercase()
        val basePart = if (effortMatch != null) {
            trimmed.substring(0, effortMatch.range.first).trim()
        } else {
            trimmed
        }
        val normalizedBase = basePart
            .lowercase()
            .replace('.', '-')
            .replace(Regex("\\s+"), "-")
            .trim('-')
        val slug = if (!effortSlug.isNullOrBlank() && normalizedBase.isNotBlank()) {
            "$normalizedBase-$effortSlug"
        } else {
            normalizedBase
        }
        return AgyModelsService.cleanModelId(slug)
    }

    fun buildCliSettingsJson(config: OrchestratorConfig, catalog: List<CliModel> = emptyList()): String? {
        if (!config.isCustom) return null
        val plannerLabel = cliIdToLabel(config.plannerCliId, catalog)
        val executorLabel = cliIdToLabel(config.executorCliId, catalog)
        if (plannerLabel.isBlank() && executorLabel.isBlank()) return null

        val orchObj = JSONObject().apply {
            if (plannerLabel.isNotBlank()) put("planner", plannerLabel)
            if (executorLabel.isNotBlank()) put("executor", executorLabel)
        }
        return JSONObject().apply {
            put("orchestrator", orchObj)
        }.toString()
    }

    fun loadFromSettingsFiles(context: Context, catalog: List<CliModel> = emptyList()): OrchestratorConfig {
        val primary = getCandidateSettingsFiles(context)
            .filter { it.exists() && it.canRead() }
            .maxByOrNull { it.lastModified() }
            ?: return OrchestratorConfig()
        return readFromSettingsFile(primary, catalog)
    }

    internal fun readFromSettingsFile(settingsFile: File, catalog: List<CliModel> = emptyList()): OrchestratorConfig {
        return try {
            if (!settingsFile.exists() || !settingsFile.canRead()) return OrchestratorConfig()
            val text = settingsFile.readText(Charsets.UTF_8).trim()
            if (!text.startsWith("{")) return OrchestratorConfig()
            val root = JSONObject(text)
            val orch = root.optJSONObject("orchestrator") ?: return OrchestratorConfig()
            OrchestratorConfig(
                plannerCliId = labelOrIdToCliId(orch.optString("planner", ""), catalog),
                executorCliId = labelOrIdToCliId(orch.optString("executor", ""), catalog)
            )
        } catch (_: Exception) {
            OrchestratorConfig()
        }
    }

    fun saveToSettingsFiles(
        context: Context,
        config: OrchestratorConfig,
        catalog: List<CliModel> = emptyList()
    ): Boolean {
        var anyChanged = false
        for (file in getCandidateSettingsFiles(context)) {
            if (writeToSettingsFile(file, config, catalog)) {
                anyChanged = true
            }
        }
        return anyChanged
    }

    internal fun writeToSettingsFile(
        settingsFile: File,
        config: OrchestratorConfig,
        catalog: List<CliModel> = emptyList()
    ): Boolean {
        return try {
            settingsFile.parentFile?.mkdirs()
            val existingRaw = if (settingsFile.exists() && settingsFile.canRead()) {
                settingsFile.readText(Charsets.UTF_8)
            } else {
                null
            }
            val root = if (existingRaw != null) {
                val text = existingRaw.trim()
                if (text.startsWith("{")) JSONObject(text) else JSONObject()
            } else {
                JSONObject()
            }

            val plannerLabel = cliIdToLabel(config.plannerCliId, catalog)
            val executorLabel = cliIdToLabel(config.executorCliId, catalog)

            if (plannerLabel.isBlank() && executorLabel.isBlank()) {
                root.remove("orchestrator")
            } else {
                val orchObj = JSONObject().apply {
                    if (plannerLabel.isNotBlank()) put("planner", plannerLabel)
                    if (executorLabel.isNotBlank()) put("executor", executorLabel)
                }
                root.put("orchestrator", orchObj)
            }

            val newContent = root.toString(2)
            if (existingRaw != newContent) {
                settingsFile.writeText(newContent, Charsets.UTF_8)
                settingsFile.setReadable(true, false)
                settingsFile.setWritable(true, false)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
