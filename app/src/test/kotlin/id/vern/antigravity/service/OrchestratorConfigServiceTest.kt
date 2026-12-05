package id.vern.antigravity.service

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OrchestratorConfigServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sampleCatalog = listOf(
        CliModel("gemini-4-neon-high", "Gemini 4 Neon", "Gemini 4 Neon (High)", "Google", "High"),
        CliModel("gemini-4-neon-medium", "Gemini 4 Neon", "Gemini 4 Neon (Medium)", "Google", "Medium"),
        CliModel("gemini-4-neon-low", "Gemini 4 Neon", "Gemini 4 Neon (Low)", "Google", "Low"),
        CliModel("gemini-4-carbon-high", "Gemini 4 Carbon", "Gemini 4 Carbon (High)", "Google", "High"),
        CliModel("gemini-4-hydrogen-medium", "Gemini 4 Hydrogen", "Gemini 4 Hydrogen (Medium)", "Google", "Medium"),
        CliModel("gemini-4-hydrogen-low", "Gemini 4 Hydrogen", "Gemini 4 Hydrogen (Low)", "Google", "Low"),
        CliModel("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "Orchestrator (Neon)", "Google", ""),
        CliModel("gemini-pro-orchestrator", "Orchestrator (Carbon)", "Orchestrator (Carbon)", "Google", ""),
        CliModel("gemini-pro-orchestrator-argon", "Orchestrator (Argon)", "Orchestrator (Argon)", "Google", ""),
        CliModel("claude-opus-5-5-high", "Claude Opus 5.5", "Claude Opus 5.5 (High)", "Anthropic", "High"),
        CliModel("claude-sonnet-5-5-medium", "Claude Sonnet 5.5", "Claude Sonnet 5.5 (Medium)", "Anthropic", "Medium")
    )

    @Test
    fun plannerAndExecutorFamilies_filterRolesProperly() {
        val planners = OrchestratorConfigService.plannerFamilies(sampleCatalog)
        val executors = OrchestratorConfigService.executorFamilies(sampleCatalog)

        assertEquals(listOf("Gemini 4 Neon", "Gemini 4 Carbon", "Claude Opus 5.5"), planners.map { it.displayName })
        assertEquals(listOf("Gemini 4 Neon", "Gemini 4 Hydrogen", "Claude Sonnet 5.5"), executors.map { it.displayName })
        assertTrue(planners.none { it.displayName.contains("Orchestrator", ignoreCase = true) })
        assertTrue(executors.none { it.displayName.contains("Orchestrator", ignoreCase = true) })
    }

    @Test
    fun resolveOrchestratorCliId_matchesPlannerFamily() {
        assertEquals(
            "gemini-pro-orchestrator-neon",
            OrchestratorConfigService.resolveOrchestratorCliId("", sampleCatalog)
        )
        assertEquals(
            "gemini-pro-orchestrator-neon",
            OrchestratorConfigService.resolveOrchestratorCliId("gemini-4-neon-high", sampleCatalog)
        )
        assertEquals(
            "gemini-pro-orchestrator",
            OrchestratorConfigService.resolveOrchestratorCliId("gemini-4-carbon-high", sampleCatalog)
        )
        assertEquals(
            "gemini-pro-orchestrator-argon",
            OrchestratorConfigService.resolveOrchestratorCliId("gemini-4-argon-high", sampleCatalog)
        )
        assertEquals(
            "gemini-pro-orchestrator-neon",
            OrchestratorConfigService.resolveOrchestratorCliId("claude-opus-5-5-high", sampleCatalog)
        )
        assertNull(OrchestratorConfigService.resolveOrchestratorCliId("gemini-4-neon-high", emptyList()))
    }

    @Test
    fun formatPairSummary_formatsDefaultAndCustomPairs() {
        assertEquals(
            "Auto (Default)",
            OrchestratorConfigService.formatPairSummary(OrchestratorConfig(), sampleCatalog)
        )
        assertEquals(
            "Carbon (High) → Hydrogen (Medium)",
            OrchestratorConfigService.formatPairSummary(
                OrchestratorConfig("gemini-4-carbon-high", "gemini-4-hydrogen-medium"),
                sampleCatalog
            )
        )
        assertEquals(
            "Opus 5.5 (High) → Auto",
            OrchestratorConfigService.formatPairSummary(
                OrchestratorConfig("claude-opus-5-5-high", ""),
                sampleCatalog
            )
        )
    }

    @Test
    fun writeAndReadSettingsFile_preservesOtherKeysAndSkipsUnchangedWrites() {
        val settingsFile = File(tempFolder.root, "settings.json")
        settingsFile.writeText(
            """
            {
              "permissions": { "allow": ["command(*)"] },
              "userSettings": { "securityPreset": "Turbo Mode" }
            }
            """.trimIndent()
        )

        val custom = OrchestratorConfig("gemini-4-carbon-high", "gemini-4-hydrogen-medium")
        assertTrue(OrchestratorConfigService.writeToSettingsFile(settingsFile, custom))
        // Writing identical config must be a no-op to preserve warm ACP pool fingerprint
        assertFalse(OrchestratorConfigService.writeToSettingsFile(settingsFile, custom))

        val readBack = OrchestratorConfigService.readFromSettingsFile(settingsFile)
        assertEquals(custom, readBack)

        val root = JSONObject(settingsFile.readText())
        assertTrue(root.has("permissions"))
        assertTrue(root.has("userSettings"))
        assertEquals("gemini-4-carbon-high", root.getJSONObject("orchestrator").getString("planner"))
        assertEquals("gemini-4-hydrogen-medium", root.getJSONObject("orchestrator").getString("executor"))

        // Resetting to Auto removes the orchestrator key cleanly
        assertTrue(OrchestratorConfigService.writeToSettingsFile(settingsFile, OrchestratorConfig()))
        val resetRoot = JSONObject(settingsFile.readText())
        assertFalse(resetRoot.has("orchestrator"))
        assertTrue(resetRoot.has("permissions"))
        assertEquals(OrchestratorConfig(), OrchestratorConfigService.readFromSettingsFile(settingsFile))
    }

    @Test
    fun permissionConfigSync_preservesOrchestratorKey() {
        val settingsFile = File(tempFolder.root, "settings.json")
        val custom = OrchestratorConfig("claude-opus-5-5-high", "claude-sonnet-5-5-medium")
        OrchestratorConfigService.writeToSettingsFile(settingsFile, custom)

        PermissionConfigService.syncSettingsFile(settingsFile, PermissionGrantsState())

        val readBack = OrchestratorConfigService.readFromSettingsFile(settingsFile)
        assertEquals(custom, readBack)
    }
}
