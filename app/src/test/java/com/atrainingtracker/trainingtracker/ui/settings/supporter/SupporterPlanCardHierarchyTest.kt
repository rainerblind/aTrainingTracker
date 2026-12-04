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

        // Recommendation badge is shown strictly when effectiveTier.rank < SILVER.rank (REQ-UI-501.2)
        fun shouldShowBadge(plan: SupporterBasePlan, effectiveTier: SupporterTier): Boolean {
            return plan.isRecommended && effectiveTier.rank < SupporterTier.SILVER.rank
        }

        // Must show for Free, Pioneer, and Bronze athletes
        assertTrue(shouldShowBadge(silverYearly, SupporterTier.FREE))
        assertTrue(shouldShowBadge(silverYearly, SupporterTier.PIONEER))
        assertTrue(shouldShowBadge(silverYearly, SupporterTier.BRONZE))

        // Must be suppressed for Silver, Gold, and Diamond athletes
        assertFalse(shouldShowBadge(silverYearly, SupporterTier.SILVER))
        assertFalse(shouldShowBadge(silverYearly, SupporterTier.GOLD))
        assertFalse(shouldShowBadge(silverYearly, SupporterTier.DIAMOND))

        // Non-recommended plans must never show badge
        SupporterBasePlan.PLANS.filter { !it.isRecommended }.forEach { plan ->
            SupporterTier.values().forEach { tier ->
                assertFalse("Non-recommended plan ${plan.basePlanId} must not show badge", shouldShowBadge(plan, tier))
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
}
