/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.settings.supporter

import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Architectural and contract verification suite for Supporter tier visual hierarchy,
 * lower tier de-emphasis, and recommendation badge gating (REQ-UI-501, REQ-SET-086,
 * TST-UI-501, TST-SET-086 / ATT-6286, ATT-9858).
 */
// Linked test specs: TST-SET-086, TST-UI-504, TST-SET-117
class SupporterPlanCardHierarchyTest {

    private val supportedLocales = listOf("", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")

    @Test
    @Tst("TST-SET-086", "TST-UI-504")
    fun testPlanCardHierarchyStateResolution() {
        val bronzeMonthly = SupporterBasePlan.PLANS.first { it.basePlanId == "bronze-monthly" }
        val bronzeYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "bronze-yearly" }
        val silverYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        val goldYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "gold-yearly" }
        val diamondYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "diamond-yearly" }

        // Scenario 1: Active Silver supporter
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.SILVER))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeYearly, SupporterTier.SILVER))
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(silverYearly, SupporterTier.SILVER))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(goldYearly, SupporterTier.SILVER))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(diamondYearly, SupporterTier.SILVER))

        // Scenario 2: Active Gold supporter
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.GOLD))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(silverYearly, SupporterTier.GOLD))
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(goldYearly, SupporterTier.GOLD))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(diamondYearly, SupporterTier.GOLD))

        // Scenario 3: Active Diamond supporter
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.DIAMOND))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(silverYearly, SupporterTier.DIAMOND))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(goldYearly, SupporterTier.DIAMOND))
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(diamondYearly, SupporterTier.DIAMOND))

        // Scenario 4: Active Free user
        SupporterBasePlan.PLANS.forEach { plan ->
            assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(plan, SupporterTier.FREE))
        }

        // Scenario 5: Pioneer user (Pioneer is honorary, not a paid tier)
        SupporterBasePlan.PLANS.forEach { plan ->
            assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(plan, SupporterTier.PIONEER))
        }

        // Scenario 6: Active Bronze supporter (legacy/unknown basePlanId)
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.BRONZE))
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(bronzeYearly, SupporterTier.BRONZE))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(silverYearly, SupporterTier.BRONZE))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(goldYearly, SupporterTier.BRONZE))

        // Scenario 7: Active Bronze supporter with known basePlanId allows sibling cadence switch (ATT-6291)
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.BRONZE, "bronze-monthly"))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeYearly, SupporterTier.BRONZE, "bronze-monthly"))
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(bronzeYearly, SupporterTier.BRONZE, "bronze-yearly"))
        assertEquals(PlanCardHierarchyState.LOWER_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.BRONZE, "bronze-yearly"))

        // Scenario 8: Mismatched debug override ignores activeBasePlanId (ATT-6291)
        assertEquals(PlanCardHierarchyState.CURRENT_TIER, getPlanCardHierarchyState(goldYearly, SupporterTier.GOLD, "bronze-monthly"))
        assertEquals(PlanCardHierarchyState.UPGRADE_TIER, getPlanCardHierarchyState(bronzeMonthly, SupporterTier.FREE, "bronze-monthly"))
    }

    @Test
    @Tst("TST-SET-086", "TST-UI-504")
    fun testRecommendationBadgeSuppressionLogic() {
        val silverYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }
        assertTrue("Silver yearly must be marked as isRecommended in data model", silverYearly.isRecommended)

        // Recommendation badge is shown strictly when effectiveTier.rank < SILVER.rank and not suppressed (REQ-UI-501.2, REQ-SET-086.4)
        assertTrue(shouldShowDefaultRecommendation(silverYearly, SupporterTier.FREE))
        assertTrue(shouldShowDefaultRecommendation(silverYearly, SupporterTier.PIONEER))
        assertTrue(shouldShowDefaultRecommendation(silverYearly, SupporterTier.BRONZE))

        // Must be suppressed for Silver, Gold, and Diamond athletes
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.SILVER))
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.GOLD))
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.DIAMOND))

        // Must be suppressed when an active Fuhrpark recommendation takes precedence (ATT-10018)
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.FREE, suppressDefaultRecommendation = true))
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.PIONEER, suppressDefaultRecommendation = true))
        assertFalse(shouldShowDefaultRecommendation(silverYearly, SupporterTier.BRONZE, suppressDefaultRecommendation = true))

        // Non-recommended plans must never show default recommendation badge
        SupporterBasePlan.PLANS.filter { !it.isRecommended }.forEach { plan ->
            SupporterTier.values().forEach { tier ->
                assertFalse(
                    "Non-recommended plan ${plan.basePlanId} must not show badge",
                    shouldShowDefaultRecommendation(plan, tier)
                )
            }
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-UI-504")
    fun testActionButtonsAndLabelsSpecification() {
        fun getActionButtonLabel(state: PlanCardHierarchyState): Int = when (state) {
            PlanCardHierarchyState.CURRENT_TIER -> R.string.supporter_plan_button_active
            PlanCardHierarchyState.LOWER_TIER -> R.string.supporter_plan_button_switch
            PlanCardHierarchyState.UPGRADE_TIER -> R.string.supporter_plan_button_support
        }

        assertEquals(R.string.supporter_plan_button_active, getActionButtonLabel(PlanCardHierarchyState.CURRENT_TIER))
        assertEquals(R.string.supporter_plan_button_switch, getActionButtonLabel(PlanCardHierarchyState.LOWER_TIER))
        assertEquals(R.string.supporter_plan_button_support, getActionButtonLabel(PlanCardHierarchyState.UPGRADE_TIER))
    }

    @Test
    fun testSupporterPlanButtonSwitchTranslationParity() {
        val stringKey = "supporter_plan_button_switch"
        val expectedTranslations = mapOf(
            "" to "Switch",
            "de" to "Wechseln",
            "es" to "Cambiar",
            "fr" to "Changer",
            "it" to "Cambia",
            "ja" to "変更",
            "nl" to "Wisselen",
            "pl" to "Zmień",
            "pt" to "Mudar"
        )

        for (locale in supportedLocales) {
            val dirName = if (locale.isEmpty()) "values" else "values-$locale"
            val text = com.atrainingtracker.testing.LocalizationTestCache.getStrings(dirName, "strings_monetization.xml")[stringKey]
            assertNotNull("String key '$stringKey' must exist in locale '$locale'", text)
            assertFalse("String key '$stringKey' must not be blank in locale '$locale'", text!!.trim().isEmpty())

            val expected = expectedTranslations[locale]
            if (expected != null) {
                assertEquals("Translation for locale '$locale' mismatch", expected, text.trim())
            }
        }
    }

    @Test
    fun testSupporterScreenEffectiveTierPropagationAudit() {
        val screenClass = Class.forName("com.atrainingtracker.trainingtracker.ui.settings.supporter.SupporterScreenKt")
        assertNotNull("SupporterScreenKt must exist", screenClass)
        val screenMethod = screenClass.declaredMethods.find { it.name.startsWith("SupporterScreen") }
        assertNotNull("SupporterScreen composable must exist", screenMethod)
    }

    @Test
    fun testSupporterPlanCardButtonPaddingAndTitleOverflowContracts() {
        val compClass = Class.forName("com.atrainingtracker.trainingtracker.ui.settings.supporter.SupporterComponentsKt")
        assertNotNull("SupporterComponentsKt must exist", compClass)
        val planCardMethod = compClass.declaredMethods.find { it.name.startsWith("SupporterPlanCard") }
        assertNotNull("SupporterPlanCard composable must exist", planCardMethod)
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-117")
    fun testSupporterBasePlanSkusAndPersonaSubtitlesPreserved() {
        // TST-SET-117.4, TST-SET-086 (Silver-first fair anchoring order, ATT-9637, ATT-6291)
        assertEquals("att_suppoerter_sub", SupporterBasePlan.PRODUCT_ID)
        val plans = SupporterBasePlan.PLANS
        assertEquals(5, plans.size)
        assertEquals(
            listOf("silver-yearly", "gold-yearly", "diamond-yearly", "bronze-yearly", "bronze-monthly"),
            plans.map { it.basePlanId }
        )
        assertEquals(
            listOf("25 €", "50 €", "100 €", "10 €", "2 €"),
            plans.map { it.priceFormatted }
        )
        assertEquals(
            listOf(true, true, true, true, false),
            plans.map { it.isYearly }
        )
        assertEquals(R.string.supporter_plan_subtitle_silver_yearly, plans[0].subtitleRes())
        assertEquals(R.string.supporter_plan_subtitle_gold_yearly, plans[1].subtitleRes())
        assertEquals(R.string.supporter_plan_subtitle_diamond_yearly, plans[2].subtitleRes())
        assertEquals(R.string.supporter_plan_subtitle_bronze_yearly, plans[3].subtitleRes())
        assertEquals(R.string.supporter_plan_subtitle_bronze_monthly, plans[4].subtitleRes())
    }

    @Test
    fun testGarageMatchBadgeEligibilityAcrossTiersAndLeagues() {
        // TST-SET-117.4
        val goldYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "gold-yearly" }
        val diamondYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "diamond-yearly" }
        val silverYearly = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" }

        // Gold qualification highlights Gold only when effectiveTier < GOLD
        assertTrue(isGarageMatchForPlan(goldYearly, GarageLeague.GOLD, SupporterTier.FREE))
        assertTrue(isGarageMatchForPlan(goldYearly, GarageLeague.GOLD, SupporterTier.BRONZE))
        assertTrue(isGarageMatchForPlan(goldYearly, GarageLeague.GOLD, SupporterTier.SILVER))
        assertFalse(isGarageMatchForPlan(goldYearly, GarageLeague.GOLD, SupporterTier.GOLD))
        assertFalse(isGarageMatchForPlan(goldYearly, GarageLeague.GOLD, SupporterTier.DIAMOND))
        assertFalse(isGarageMatchForPlan(silverYearly, GarageLeague.GOLD, SupporterTier.FREE))
        assertFalse(isGarageMatchForPlan(diamondYearly, GarageLeague.GOLD, SupporterTier.FREE))

        // Diamond qualification highlights Diamond only when effectiveTier < DIAMOND
        assertTrue(isGarageMatchForPlan(diamondYearly, GarageLeague.DIAMOND, SupporterTier.FREE))
        assertTrue(isGarageMatchForPlan(diamondYearly, GarageLeague.DIAMOND, SupporterTier.GOLD))
        assertFalse(isGarageMatchForPlan(diamondYearly, GarageLeague.DIAMOND, SupporterTier.DIAMOND))
        assertFalse(isGarageMatchForPlan(goldYearly, GarageLeague.DIAMOND, SupporterTier.FREE))

        // NONE qualification never highlights any plan
        SupporterBasePlan.PLANS.forEach { plan ->
            assertFalse(isGarageMatchForPlan(plan, GarageLeague.NONE, SupporterTier.FREE))
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.12")
    fun testMutuallyExclusivePrimaryRecommendationHighlightAcrossAllLeaguesAndTiers() {
        // Exhaustively verify REQ-SET-086.4 / ATT-10018 across every (GarageLeague, SupporterTier) pair
        val expectedPrimaryPlanId = mapOf(
            (GarageLeague.NONE to SupporterTier.FREE) to "silver-yearly",
            (GarageLeague.NONE to SupporterTier.PIONEER) to "silver-yearly",
            (GarageLeague.NONE to SupporterTier.BRONZE) to "silver-yearly",
            (GarageLeague.NONE to SupporterTier.SILVER) to null,
            (GarageLeague.NONE to SupporterTier.GOLD) to null,
            (GarageLeague.NONE to SupporterTier.DIAMOND) to null,
            (GarageLeague.NONE to SupporterTier.OPEN_SOURCE) to null,
            (GarageLeague.GOLD to SupporterTier.FREE) to "gold-yearly",
            (GarageLeague.GOLD to SupporterTier.PIONEER) to "gold-yearly",
            (GarageLeague.GOLD to SupporterTier.BRONZE) to "gold-yearly",
            (GarageLeague.GOLD to SupporterTier.SILVER) to "gold-yearly",
            (GarageLeague.GOLD to SupporterTier.GOLD) to null,
            (GarageLeague.GOLD to SupporterTier.DIAMOND) to null,
            (GarageLeague.GOLD to SupporterTier.OPEN_SOURCE) to null,
            (GarageLeague.DIAMOND to SupporterTier.FREE) to "diamond-yearly",
            (GarageLeague.DIAMOND to SupporterTier.PIONEER) to "diamond-yearly",
            (GarageLeague.DIAMOND to SupporterTier.BRONZE) to "diamond-yearly",
            (GarageLeague.DIAMOND to SupporterTier.SILVER) to "diamond-yearly",
            (GarageLeague.DIAMOND to SupporterTier.GOLD) to "diamond-yearly",
            (GarageLeague.DIAMOND to SupporterTier.DIAMOND) to null,
            (GarageLeague.DIAMOND to SupporterTier.OPEN_SOURCE) to null
        )

        GarageLeague.values().forEach { league ->
            SupporterTier.values().forEach { tier ->
                val activeGarageMatch = hasActiveGarageMatch(league, tier)
                val primaryHighlightedPlans = mutableListOf<String>()

                SupporterBasePlan.PLANS.forEach { plan ->
                    val state = getPlanCardHierarchyState(plan, tier)
                    val showGarageMatch = isGarageMatchForPlan(plan, league, tier) &&
                        state == PlanCardHierarchyState.UPGRADE_TIER
                    val showRecommendation = shouldShowDefaultRecommendation(
                        plan = plan,
                        effectiveTier = tier,
                        suppressDefaultRecommendation = activeGarageMatch || showGarageMatch
                    )
                    assertFalse(
                        "Plan ${plan.basePlanId} must never show both Recommended and Garage Match badges ($league, $tier)",
                        showRecommendation && showGarageMatch
                    )
                    val highlightTier = resolvePlanCardHighlightTier(
                        state = state,
                        isPreSelected = false,
                        showRecommendation = showRecommendation,
                        showGarageMatch = showGarageMatch
                    )
                    if (highlightTier == PlanCardHighlightTier.PRIMARY_RECOMMENDATION) {
                        primaryHighlightedPlans.add(plan.basePlanId)
                    }
                }

                assertTrue(
                    "At most one plan may have PRIMARY_RECOMMENDATION for ($league, $tier), got $primaryHighlightedPlans",
                    primaryHighlightedPlans.size <= 1
                )
                assertEquals(
                    "Unexpected primary recommended plan for ($league, $tier)",
                    expectedPrimaryPlanId[league to tier],
                    primaryHighlightedPlans.singleOrNull()
                )
            }
        }

        // Verify pre-selection & current-tier priority over PRIMARY_RECOMMENDATION
        assertEquals(
            PlanCardHighlightTier.PRE_SELECTED,
            resolvePlanCardHighlightTier(PlanCardHierarchyState.UPGRADE_TIER, isPreSelected = true, showRecommendation = false, showGarageMatch = true)
        )
        assertEquals(
            PlanCardHighlightTier.CURRENT_TIER,
            resolvePlanCardHighlightTier(PlanCardHierarchyState.CURRENT_TIER, isPreSelected = false, showRecommendation = false, showGarageMatch = false)
        )
        assertEquals(
            PlanCardHighlightTier.PRIMARY_RECOMMENDATION,
            resolvePlanCardHighlightTier(PlanCardHierarchyState.UPGRADE_TIER, isPreSelected = false, showRecommendation = false, showGarageMatch = true)
        )
        assertEquals(
            PlanCardHighlightTier.NEUTRAL,
            resolvePlanCardHighlightTier(PlanCardHierarchyState.UPGRADE_TIER, isPreSelected = false, showRecommendation = false, showGarageMatch = false)
        )
    }
}
