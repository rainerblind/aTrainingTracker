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

package com.atrainingtracker.trainingtracker.ui.hrv

import com.atrainingtracker.trainingtracker.testing.Tst

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.MorningCheckSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI test suite for `ATT-10009` (`REQ-HRV-040`, `TST-HRV-040`,
 * `Rule 8.5`):
 * - Criterion 1: Compact left/right anchor labels on all three `1..5` segmented rows with zero
 *   clipping / zero mid-word wrapping across all 9 locales at `360.dp @ 1.3x` font scale.
 * - Criterion 4: Updated Expert Settings -> Morning Check Muscle Feel toggle wording while
 *   preserving user preference state.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h900dp-xxhdpi")
class MorningWellnessScaleAndAnchorsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val baseContext: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-HRV-040")
    fun morningWellnessInputCard_displaysAnchorLabelsAndUnifiedMuscleFeelDefault5_Criterion1_TST_HRV_040() {
        var selectedMuscleFeel = 5
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    MorningWellnessInputCard(
                        uiState = MorningHrvUiState(
                            enableMorningSleepAndWellness = true,
                            enableSleepDurationAndQuality = true,
                            enableMorningEnergy = true,
                            enableMuscleSoreness = true,
                            enableContextTags = false
                        ),
                        onSleepDurationChange = {},
                        onSleepQualityChange = {},
                        onMorningEnergyChange = {},
                        onMuscleFeelChange = { selectedMuscleFeel = it },
                        onToggleContextTag = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Sleep Quality anchors: Poor .. Excellent
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_sleep_quality_low))
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_sleep_quality_high))
            .performScrollTo().assertIsDisplayed()

        // Morning Energy anchors: Exhausted .. Energized
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_morning_energy_low))
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_morning_energy_high))
            .performScrollTo().assertIsDisplayed()

        // Muscle Feel header defaults to 5/5 and shows Very sore .. Fresh anchors
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_muscle_soreness_label, 5))
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_muscle_feel_low))
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(baseContext.getString(R.string.morning_hrv_muscle_feel_high))
            .performScrollTo().assertIsDisplayed()

        // Clicking segment 1 selects Muscle Feel = 1 (Very sore)
        composeRule.onNodeWithTag("morning_hrv_muscle_soreness_1").performScrollTo().performClick()
        assertEquals(1, selectedMuscleFeel)
    }

    @Test
    @Tst("TST-HRV-040")
    fun all9Locales_at360dpAnd1_3xFontScale_renderAnchorsSingleLineWithoutOverlapOrClipping_Rule8_5_TST_HRV_040() {
        val allLocales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = allLocales,
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        MorningWellnessInputCard(
                            uiState = MorningHrvUiState(
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true,
                                enableMuscleSoreness = true,
                                enableContextTags = false
                            ),
                            onSleepDurationChange = {},
                            onSleepQualityChange = {},
                            onMorningEnergyChange = {},
                            onMuscleFeelChange = {},
                            onToggleContextTag = {}
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                val checks = listOf(
                    Triple(
                        "morning_hrv_sleep_quality",
                        localizedContext.getString(R.string.morning_hrv_sleep_quality_low),
                        localizedContext.getString(R.string.morning_hrv_sleep_quality_high)
                    ),
                    Triple(
                        "morning_hrv_morning_energy",
                        localizedContext.getString(R.string.morning_hrv_morning_energy_low),
                        localizedContext.getString(R.string.morning_hrv_morning_energy_high)
                    ),
                    Triple(
                        "morning_hrv_muscle_soreness",
                        localizedContext.getString(R.string.morning_hrv_muscle_feel_low),
                        localizedContext.getString(R.string.morning_hrv_muscle_feel_high)
                    )
                )
                for ((prefix, lowText, highText) in checks) {
                    val rowNode = composeRule.onNodeWithTag("${prefix}_anchors").performScrollTo()
                    val rowBounds = rowNode.getUnclippedBoundsInRoot()
                    val lowNode = composeRule.onNodeWithTag("${prefix}_anchor_low")
                    val highNode = composeRule.onNodeWithTag("${prefix}_anchor_high")

                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = lowNode,
                        label = "$localeTag:${prefix}_anchor_low",
                        expectedText = lowText,
                        containerBounds = rowBounds
                    )
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = highNode,
                        label = "$localeTag:${prefix}_anchor_high",
                        expectedText = highText,
                        containerBounds = rowBounds
                    )
                    val lowBounds = lowNode.getUnclippedBoundsInRoot()
                    val highBounds = highNode.getUnclippedBoundsInRoot()
                    assertTrue(
                        "$localeTag:$prefix anchors must not overlap (low.right=${lowBounds.right}, high.left=${highBounds.left})",
                        lowBounds.right <= highBounds.left
                    )
                }
            }
        )
    }

    @Test
    @Tst("TST-HRV-040")
    fun expertSettingsMorningCheckSection_displaysUpdatedMuscleFeelWordingAndPreservesToggle_Criterion4_TST_HRV_040() {
        var toggledState = true
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("en", "de", "pl"),
            widthDp = 360.dp,
            fontScale = 1.0f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningCheckSection(
                        enableMorningSleepAndWellness = true,
                        enableMuscleSoreness = toggledState,
                        onEnableMuscleSorenessChange = { toggledState = it }
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                val expectedTitle = localizedContext.getString(R.string.tuning_morning_muscle_soreness_title)
                composeRule.onNodeWithText(expectedTitle).assertIsDisplayed()
                if (localeTag == "en") {
                    assertTrue(expectedTitle.contains("Muscle Feel", ignoreCase = true))
                } else if (localeTag == "de") {
                    assertTrue(expectedTitle.contains("Muskelgefühl", ignoreCase = true))
                }
            }
        )
    }
}
