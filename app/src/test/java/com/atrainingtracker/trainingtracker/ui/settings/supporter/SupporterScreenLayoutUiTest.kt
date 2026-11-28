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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Robolectric Compose UI verification for `SupporterScreenBody` layout and copy
 * refinements (`REQ-SET-086.5`, `REQ-SET-086.7`, `TST-SET-086.9`, `ATT-9808`):
 * 1. Trophy Vault / Sporting Journey banner card is absent from `SupporterScreen`.
 * 2. 100% Free Core promise card is positioned above the "Pay what you want" heading and plan cards.
 * 3. Refined motivating copy clarifying direct development funding renders cleanly in EN & DE.
 */
// Linked test specs: TST-SET-086
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1100dp-xhdpi")
class SupporterScreenLayoutUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun saveScreenshot(bitmap: Bitmap, fileName: String) {
        val repoRoot = if (File("..", "app/build.gradle").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att9808_screenshots/$fileName")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty: ${outFile.absolutePath}", outFile.length() > 1024L)
    }

    @Test
    fun supporterScreenBody_enDark_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coreTitle = context.getString(R.string.supporter_core_invariant_title)
        val coreBody = context.getString(R.string.supporter_core_invariant_body)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        // 1. Trophy Vault card must be completely absent
        composeTestRule.onNodeWithText("Trophy Vault", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Sporting Journey", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("🏆", substring = true).assertDoesNotExist()

        // 2. Refined 100% Free Core card is displayed and sits strictly above plans header & Silver plan
        composeTestRule.onNodeWithText(coreTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(coreBody).assertIsDisplayed()

        val coreBounds = composeTestRule.onNodeWithTag("supporter_core_promise_card").getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("supporter_plans_section_header").getUnclippedBoundsInRoot()
        val firstPlanBounds = composeTestRule
            .onNodeWithTag("supporter_plan_card_${SupporterBasePlan.PLANS.first().basePlanId}")
            .getUnclippedBoundsInRoot()

        assertTrue(
            "100% Free Core card bottom (${coreBounds.bottom}) must sit above Pay What You Want header top (${headerBounds.top})",
            coreBounds.bottom <= headerBounds.top
        )
        assertTrue(
            "Pay What You Want header bottom (${headerBounds.bottom}) must sit above first plan card top (${firstPlanBounds.top})",
            headerBounds.bottom <= firstPlanBounds.top
        )

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9808_robo_supporter_en_dark.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-w360dp-h1100dp-xhdpi")
    fun supporterScreenBody_deLight_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coreTitle = context.getString(R.string.supporter_core_invariant_title)
        val coreBody = context.getString(R.string.supporter_core_invariant_body)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        // 1. German Trophy Vault card must be completely absent
        composeTestRule.onNodeWithText("Schatzkammer", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("sportliche Reise", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("🏆", substring = true).assertDoesNotExist()

        // 2. Refined German 100% Free Core card sits strictly above plans header & Silver plan
        composeTestRule.onNodeWithText(coreTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(coreBody).assertIsDisplayed()

        val coreBounds = composeTestRule.onNodeWithTag("supporter_core_promise_card").getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("supporter_plans_section_header").getUnclippedBoundsInRoot()
        val firstPlanBounds = composeTestRule
            .onNodeWithTag("supporter_plan_card_${SupporterBasePlan.PLANS.first().basePlanId}")
            .getUnclippedBoundsInRoot()

        assertTrue(
            "DE 100% Free Core card bottom (${coreBounds.bottom}) must sit above header top (${headerBounds.top})",
            coreBounds.bottom <= headerBounds.top
        )
        assertTrue(
            "DE header bottom (${headerBounds.bottom}) must sit above first plan top (${firstPlanBounds.top})",
            headerBounds.bottom <= firstPlanBounds.top
        )

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9808_robo_supporter_de_light.png")
    }
}
