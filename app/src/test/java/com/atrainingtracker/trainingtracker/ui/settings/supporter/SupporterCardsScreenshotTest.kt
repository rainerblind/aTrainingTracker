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

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Rule 8.5 Visual Compose Screenshot verification for ATT-8108 & ATT-9637 (TST-SET-117.5/.6).
 *
 * Renders Silver-first Light and Dark comparisons of all 5 [SupporterPlanCard] tiers in both
 * `en` and stress locale `de` at compact `360.dp` column width:
 * - Eligible Free non-Pioneer user with 30-day free trial offers on yearly plans + Gold Garage Match
 * - Active Silver supporter with trial suppressed + Diamond Garage Match
 */
// Linked test specs: TST-SET-117
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w820dp-h2100dp-xhdpi")
class SupporterCardsScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleEligibleOffers(): Map<String, ResolvedPlanOffer> =
        SupporterBasePlan.PLANS.associate { plan ->
            plan.basePlanId to if (plan.isYearly) {
                ResolvedPlanOffer(
                    basePlanId = plan.basePlanId,
                    offerToken = "trial-${plan.basePlanId}",
                    hasEligibleFreeTrial = true,
                    trialPeriodIso = "P30D",
                    formattedRenewalPrice = plan.priceFormatted,
                    offerId = "free-trial-30d"
                )
            } else {
                ResolvedPlanOffer(
                    basePlanId = plan.basePlanId,
                    offerToken = "base-${plan.basePlanId}",
                    hasEligibleFreeTrial = false,
                    formattedRenewalPrice = plan.priceFormatted
                )
            }
        }

    @Test
    @Tst("TST-SET-117.5")
    fun testCaptureSupporterCardsComparisonScreenshot_en() {
        captureComparison("docs/engineering/test_evidence/tickets/ATT-9637/screenshots/ATT-9637_cards_en_360dp.png")
    }

    @Test
    @Tst("TST-SET-117.5")
    @Config(sdk = [34], qualifiers = "de-w820dp-h2100dp-xhdpi")
    fun testCaptureSupporterCardsComparisonScreenshot_de() {
        captureComparison("docs/engineering/test_evidence/tickets/ATT-9637/screenshots/ATT-9637_cards_de_360dp.png")
    }

    private fun captureComparison(relativeOutputPath: String) {
        val eligibleOffers = sampleEligibleOffers()
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(760.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("supporter_cards_comparison"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SupporterCardsPreviewRow(
                            themeTitle = "Light Theme — Silver-First (360dp cols)",
                            eligibleOffers = eligibleOffers
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SupporterCardsPreviewRow(
                            themeTitle = "Dark Theme — Silver-First (360dp cols)",
                            eligibleOffers = eligibleOffers
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("supporter_cards_comparison").assertIsDisplayed()
        composeTestRule.onNodeWithText("Light Theme — Silver-First (360dp cols)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Dark Theme — Silver-First (360dp cols)").assertIsDisplayed()
        assertEquals(
            "Both Light and Dark columns must render Free + Trial Eligible column",
            2,
            composeTestRule.onAllNodesWithText("Free + Trial Eligible + Gold Garage").fetchSemanticsNodes().size
        )

        val bmp = composeTestRule.onNodeWithTag("supporter_cards_comparison")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Screenshot bitmap width must be > 100px", bmp.width > 100)
        assertTrue("Screenshot bitmap height must be > 100px", bmp.height > 100)

        val repoRoot = if (File("..", "docs/engineering").exists()) File("..") else File(".")
        val outFile = File(repoRoot, relativeOutputPath)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 1024L)
    }

    @Composable
    private fun SupporterCardsPreviewRow(
        themeTitle: String,
        eligibleOffers: Map<String, ResolvedPlanOffer>
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = themeTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SupporterCardsColumn(
                    label = "Free + Trial Eligible + Gold Garage",
                    effectiveTier = SupporterTier.FREE,
                    isPioneer = false,
                    qualifiedLeague = GarageLeague.GOLD,
                    resolvedOffers = eligibleOffers,
                    modifier = Modifier.width(360.dp)
                )
                SupporterCardsColumn(
                    label = "Silver Active (Trial Suppressed) + Diamond",
                    effectiveTier = SupporterTier.SILVER,
                    isPioneer = false,
                    qualifiedLeague = GarageLeague.DIAMOND,
                    resolvedOffers = emptyMap(),
                    modifier = Modifier.width(360.dp)
                )
            }
        }
    }

    @Composable
    private fun SupporterCardsColumn(
        label: String,
        effectiveTier: SupporterTier,
        isPioneer: Boolean,
        qualifiedLeague: GarageLeague,
        resolvedOffers: Map<String, ResolvedPlanOffer>,
        modifier: Modifier = Modifier
    ) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            val hasGarageRecommendation = hasActiveGarageMatch(qualifiedLeague, effectiveTier)
            SupporterBasePlan.PLANS.forEach { plan ->
                SupporterPlanCard(
                    plan = plan,
                    isCurrentTier = effectiveTier == plan.tier,
                    effectiveTier = effectiveTier,
                    isPioneer = isPioneer,
                    isPreSelected = false,
                    isGarageMatch = isGarageMatchForPlan(plan, qualifiedLeague, effectiveTier),
                    suppressDefaultRecommendation = hasGarageRecommendation,
                    resolvedOffer = resolvedOffers[plan.basePlanId],
                    onSelectPlan = {}
                )
            }
        }
    }
}
