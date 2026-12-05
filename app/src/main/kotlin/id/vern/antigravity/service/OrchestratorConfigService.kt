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
            key.contains("hydrogen") || key.contains("neon") || key.contains("sonnet") || key.contains("flash")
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
        val matched = catalog.firstOrNull { it.cliId.equals(clean, ignoreCase = true) }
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
        return "$p → $e"
    }

    fun loadFromSettingsFiles(context: Context): OrchestratorConfig {
        val primary = getCandidateSettingsFiles(context)
            .filter { it.exists() && it.canRead() }
            .maxByOrNull { it.lastModified() }
            ?: return OrchestratorConfig()
        return readFromSettingsFile(primary)
    }

    internal fun readFromSettingsFile(settingsFile: File): OrchestratorConfig {
        return try {
            if (!settingsFile.exists() || !settingsFile.canRead()) return OrchestratorConfig()
            val text = settingsFile.readText(Charsets.UTF_8).trim()
            if (!text.startsWith("{")) return OrchestratorConfig()
            val root = JSONObject(text)
            val orch = root.optJSONObject("orchestrator") ?: return OrchestratorConfig()
            OrchestratorConfig(
                plannerCliId = AgyModelsService.cleanModelId(orch.optString("planner", "")),
                executorCliId = AgyModelsService.cleanModelId(orch.optString("executor", ""))
            )
        } catch (_: Exception) {
            OrchestratorConfig()
        }
    }

    fun saveToSettingsFiles(context: Context, config: OrchestratorConfig): Boolean {
        var anyChanged = false
        for (file in getCandidateSettingsFiles(context)) {
            if (writeToSettingsFile(file, config)) {
                anyChanged = true
            }
        }
        return anyChanged
    }

    internal fun writeToSettingsFile(settingsFile: File, config: OrchestratorConfig): Boolean {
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

            val cleanPlanner = AgyModelsService.cleanModelId(config.plannerCliId)
            val cleanExecutor = AgyModelsService.cleanModelId(config.executorCliId)

            if (cleanPlanner.isBlank() && cleanExecutor.isBlank()) {
                root.remove("orchestrator")
            } else {
                val orchObj = JSONObject().apply {
                    if (cleanPlanner.isNotBlank()) put("planner", cleanPlanner)
                    if (cleanExecutor.isNotBlank()) put("executor", cleanExecutor)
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
