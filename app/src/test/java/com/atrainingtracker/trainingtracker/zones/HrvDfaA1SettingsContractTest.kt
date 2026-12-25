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

package com.atrainingtracker.trainingtracker.zones

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvDfaA1SettingsContent
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneSettingsScreen
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Compose UI & threshold-invariant test suite for the 4th HRV DFA a1 tab
 * in [ZoneSettingsScreen] and [HrvDfaA1SettingsContent] (`REQ-TRK-061.4`, `REQ-TRK-087`,
 * `TST-TRK-087.2`, `ATT-7317`, `ATT-8712`, `ATT-8848`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HrvDfaA1SettingsContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-TRK-087.2", "TST-GEO-004.4")
    fun testZoneSettingsScreen_renders4thHrvTabAndHidesHeaderCalculatorAction() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneSettingsScreen(initialTab = 3)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.tab_hrv_dfa_a1)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_zones_title)).assertIsDisplayed()
        assertEquals(
            "Calculate icon must be hidden on tab 3",
            0,
            composeTestRule.onAllNodesWithContentDescription(context.getString(R.string.zone_calc_button))
                .fetchSemanticsNodes().size
        )
    }

    @Test
    @Tst("TST-TRK-087.2", "TST-UI-526.2", "TST-GEO-004.4")
    fun testHrvDfaA1SettingsContent_rendersGreekAlpha1BadgesLocalizedGuidanceAndOmitsGaugeToggle() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                HrvDfaA1SettingsContent()
            }
        }
        composeTestRule.waitForIdle()

        // Greek α1 range badges (no subscript α₁)
        composeTestRule.onNodeWithText("α1 > 0.75", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("0.50 ≤ α1 ≤ 0.75", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("α1 < 0.50", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(
            "Subscript α₁ must never render in HRV range badges",
            0,
            composeTestRule.onAllNodesWithText("α₁", substring = true).fetchSemanticsNodes().size
        )

        // Localized guidance descriptions & preview pills render
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_zone_aerobic_base_desc))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.hrv_preview_pill_aerobic))
            .onFirst()
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.hrv_preview_pill_transition))
            .onFirst()
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onAllNodesWithText(context.getString(R.string.hrv_preview_pill_anaerobic))
            .onFirst()
            .performScrollTo()
            .assertIsDisplayed()

        // Redundant gauge toggle must not render (REQ-TRK-087.1)
        assertEquals(
            "Redundant zone_display_gauge toggle must not render on HRV tab",
            0,
            composeTestRule.onAllNodesWithText(context.getString(R.string.zone_display_gauge))
                .fetchSemanticsNodes().size
        )

        // Tapping Info icon opens HrvInfoBottomSheet
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.hrv_info_title))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_title)).assertIsDisplayed()
    }

    @Test
    @Tst("TST-TRK-087.2", "TST-GEO-004.4")
    fun testHrvThresholdMath_enforcesGapInvariant() = runBlocking {
        val dataStore = TuningPreferencesDataStore.getInstance(context)
        val gap = TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP
        try {
            // Setting an inverted pair (T1 < T2 + gap) must be clamped by production clampDfaA1Pair
            dataStore.setDfaA1Thresholds(t1 = 0.70f, t2 = 0.72f)
            val clampedT1AfterPair = dataStore.dfaA1ThresholdT1Flow.first()
            val clampedT2AfterPair = dataStore.dfaA1ThresholdT2Flow.first()
            assertTrue(
                "Production setDfaA1Thresholds must enforce T1 ($clampedT1AfterPair) >= T2 ($clampedT2AfterPair) + gap ($gap)",
                clampedT1AfterPair >= clampedT2AfterPair + gap - 1e-4f
            )

            // Setting T1 individually below currentT2 + gap must clamp T1 upward
            dataStore.setDfaA1Thresholds(t1 = 0.80f, t2 = 0.60f)
            dataStore.setDfaA1ThresholdT1(0.58f)
            val coercedT1 = dataStore.dfaA1ThresholdT1Flow.first()
            assertEquals(0.60f + gap, coercedT1, 1e-4f)

            // Setting T2 individually above currentT1 - gap must clamp T2 downward
            dataStore.setDfaA1ThresholdT2(0.75f)
            val coercedT2 = dataStore.dfaA1ThresholdT2Flow.first()
            assertEquals(coercedT1 - gap, coercedT2, 1e-4f)
        } finally {
            dataStore.setDfaA1Thresholds(
                t1 = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
                t2 = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
            )
        }
    }
}
