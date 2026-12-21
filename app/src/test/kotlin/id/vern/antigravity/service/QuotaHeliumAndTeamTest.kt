package id.vern.antigravity.service

import id.vern.antigravity.data.AvailableModelInfo
import id.vern.antigravity.data.ModelAvailability
import id.vern.antigravity.data.QuotaGroup
import id.vern.antigravity.data.UserQuotaSummary
import id.vern.antigravity.ui.components.getModelQuotaPercentage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaHeliumAndTeamTest {

    @Test
    fun availableModelInfo_matchesHeliumWithEffortSuffix() {
        val heliumHigh = AvailableModelInfo(
            modelId = "gemini-helium-high",
            displayName = "Gemini Helium (High)",
            provider = "Google",
            remainingFraction = 1.0,
            availability = ModelAvailability.AVAILABLE
        )

        assertTrue(heliumHigh.matches("Gemini Helium"))
        assertTrue(heliumHigh.matches("Helium"))
        assertTrue(heliumHigh.matches("gemini-helium-high"))
    }

    @Test
    fun agyModelsService_recognizesHeliumAndCarbonAsGoogleAiModels() {
        assertTrue(AgyModelsService.isRealAiModel("gemini-helium-high", "Gemini Helium (High)"))
        assertTrue(AgyModelsService.isRealAiModel("helium-high", "Helium (High)"))
        assertTrue(AgyModelsService.isRealAiModel("carbon-high", "Carbon (High)"))
        assertEquals("Google", AgyModelsService.providerForDisplayName("Gemini Helium (High)"))
        assertEquals("Google", AgyModelsService.providerForDisplayName("Helium"))
    }

    @Test
    fun getModelQuotaPercentage_returnsHeliumFractionWhenBucketsEmpty() {
        val summary = UserQuotaSummary(
            groups = listOf(
                QuotaGroup(
                    displayName = "Gemini Models",
                    description = "Your Gemini usage draws from your quota, with optional pay-as-you-go overages managed by your administrator.",
                    buckets = emptyList()
                )
            ),
            availableModels = listOf(
                AvailableModelInfo(
                    modelId = "gemini-helium-high",
                    displayName = "Gemini Helium (High)",
                    provider = "Google",
                    remainingFraction = 1.0,
                    availability = ModelAvailability.AVAILABLE
                )
            )
        )

        assertEquals(100, getModelQuotaPercentage("Gemini Helium", summary).first)
        assertEquals(100, getModelQuotaPercentage("helium", summary).first)
    }

    @Test
    fun convertAgyUsageJsonToQuotaSummary_preservesTeamEmptyBucketDescriptions() {
        val raw = """
            {
              "command": {
                "name": "usage",
                "data": {
                  "groups": [
                    {
                      "name": "Gemini Models",
                      "description": "Your Gemini usage draws from your quota, with optional pay-as-you-go overages managed by your administrator. Contact your administrator for usage details.",
                      "buckets": []
                    },
                    {
                      "name": "Third-Party Models",
                      "description": "Not included in base quota. Usage is billed pay-as-you-go. Contact your administrator for access.",
                      "buckets": []
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val converted = CloudCodeQuotaService.convertAgyUsageJsonToQuotaSummary(raw)
        assertNotNull(converted)

        val groups = JSONObject(converted!!).getJSONArray("groups")
        assertEquals(2, groups.length())

        val gemini = groups.getJSONObject(0)
        assertEquals("Gemini Models", gemini.getString("displayName"))
        assertEquals(0, gemini.getJSONArray("buckets").length())
        assertTrue(gemini.getString("description").contains("administrator"))

        val thirdParty = groups.getJSONObject(1)
        assertEquals("Third-Party Models", thirdParty.getString("displayName"))
        assertEquals(0, thirdParty.getJSONArray("buckets").length())
        assertTrue(thirdParty.getString("description").contains("pay-as-you-go"))
    }
}
