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

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileContent
import com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileUiState
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI and localization verification suite for [HrvRampTestContent]
 * implementing `TST-TRK-072.5`, `TST-TRK-072.6`, `TST-TRK-072.9`, and `TST-UI-2826.4`
 * (`REQ-TRK-072`, `REQ-PRO-132`, `REQ-UI-2826.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class HrvRampTestScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-TRK-072.5", "TST-UI-2826.4")
    fun testConfigPhase_rendersSelectorsAndPreflightStartGating() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val selectedSports = mutableListOf<HrvTestSport>()
        val selectedProtocols = mutableListOf<HrvTestProtocolType>()
        var startClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.CONFIG,
                        config = HrvRampTestConfig(
                            sport = HrvTestSport.CYCLING,
                            protocolType = HrvTestProtocolType.GUIDED_STEP
                        ),
                        sensorQualityTier = SensorQualityTier.HIGH,
                        canStartTest = true
                    ),
                    onNavigateBack = {},
                    onSportSelected = { selectedSports.add(it) },
                    onProtocolTypeSelected = { selectedProtocols.add(it) },
                    onStepDurationSelected = {},
                    onStartTest = { startClicks++ },
                    onTransitionCooldown = {},
                    onFinishTest = {},
                    onCancelTest = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.hrv_test_title)).assertIsDisplayed()
        composeRule.onNodeWithTag("hrv_test_start_button").assertIsEnabled().performClick()
        assertEquals(1, startClicks)

        composeRule.onNodeWithText(context.getString(R.string.hrv_test_sport_running)).performClick()
        assertEquals(listOf(HrvTestSport.RUNNING), selectedSports)

        composeRule.onNodeWithText(context.getString(R.string.hrv_test_protocol_ramp)).performClick()
        assertEquals(listOf(HrvTestProtocolType.GUIDED_RAMP), selectedProtocols)
    }

    @Test
    @Tst("TST-TRK-072.5", "TST-UI-2826.4")
    fun testConfigPhase_blocksStartWhenPreflightUnsuitable() {
        composeRule.setContent {
            ATrainingTrackerTheme {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.CONFIG,
                        sensorQualityTier = SensorQualityTier.UNSUITABLE,
                        canStartTest = false
                    ),
                    onNavigateBack = {},
                    onSportSelected = {},
                    onProtocolTypeSelected = {},
                    onStepDurationSelected = {},
                    onStartTest = {},
                    onTransitionCooldown = {},
                    onFinishTest = {},
                    onCancelTest = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("hrv_test_start_button").assertIsNotEnabled()
    }

    @Test
    @Tst("TST-TRK-072.5", "TST-UI-2826.4")
    fun testFinishedPhase_rendersCompletionAndDispatchesDone() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var backCalls = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.FINISHED,
                        currentStepNumber = 4
                    ),
                    onNavigateBack = { backCalls++ },
                    onSportSelected = {},
                    onProtocolTypeSelected = {},
                    onStepDurationSelected = {},
                    onStartTest = {},
                    onTransitionCooldown = {},
                    onFinishTest = {},
                    onCancelTest = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.hrv_test_finished_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.hrv_test_btn_done)).performClick()
        assertEquals(1, backCalls)
    }

    @Test
    @Tst("TST-TRK-072.6")
    fun testStringKeysPresenceInHrvStringsXml_TST_TRK_072_6() {
        val requiredKeys = listOf(
            "hrv_test_title",
            "hrv_test_subtitle",
            "hrv_test_protocol_label",
            "hrv_test_protocol_step",
            "hrv_test_protocol_ramp",
            "hrv_test_sport_label",
            "hrv_test_sport_cycling",
            "hrv_test_sport_running",
            "hrv_test_step_duration_label",
            "hrv_test_step_duration_4min",
            "hrv_test_step_duration_3min",
            "hrv_test_start_load_label",
            "hrv_test_increment_label",
            "hrv_test_warmup_label",
            "hrv_test_warmup_desc",
            "hrv_test_preflight_title",
            "hrv_test_preflight_checking",
            "hrv_test_preflight_pass",
            "hrv_test_preflight_warning",
            "hrv_test_preflight_fail",
            "hrv_test_preflight_no_sensor",
            "hrv_test_phase_warmup",
            "hrv_test_phase_step",
            "hrv_test_phase_ramp",
            "hrv_test_phase_cooldown",
            "hrv_test_target_power",
            "hrv_test_target_pace",
            "hrv_test_time_remaining",
            "hrv_test_live_a1",
            "hrv_test_live_artifacts",
            "hrv_test_early_complete_title",
            "hrv_test_early_complete_desc",
            "hrv_test_btn_start",
            "hrv_test_btn_finish",
            "hrv_test_btn_cooldown",
            "hrv_test_btn_cancel",
            "hrv_test_pacing_target_header",
            "hrv_test_pacing_actual_header",
            "hrv_test_live_power_fmt",
            "hrv_test_live_speed_fmt",
            "hrv_test_live_hr_fmt",
            "hrv_test_info_procedure_label",
            "hrv_test_title_step_fmt",
            "hrv_test_title_ramp",
            "hrv_test_badge_step_4min",
            "hrv_test_badge_step_3min",
            "hrv_test_badge_ramp",
            "hrv_test_step1_warmup_cycling",
            "hrv_test_step1_warmup_running",
            "hrv_test_step2_step_cycling_fmt",
            "hrv_test_step2_step_running_fmt",
            "hrv_test_step2_ramp_cycling",
            "hrv_test_step2_ramp_running",
            "hrv_test_step3_completion",
            "hrv_test_pro_label",
            "hrv_test_con_label",
            "hrv_test_pro_step_4min",
            "hrv_test_con_step_4min",
            "hrv_test_pro_step_3min",
            "hrv_test_con_step_3min",
            "hrv_test_pro_ramp",
            "hrv_test_con_ramp",
            "hrv_test_con_ramp_running",
            "hrv_test_finished_title",
            "hrv_test_btn_done",
            "hrv_test_exit_confirm_title",
            "hrv_test_exit_confirm_message",
            "hrv_test_exit_confirm_abort",
            "hrv_test_exit_confirm_stay"
        )

        val strings = LocalizationTestCache.getStrings("values", "strings_hrv.xml")
        for (key in requiredKeys) {
            assertTrue("Key '$key' must exist in values/strings_hrv.xml", strings.containsKey(key))
        }
    }

    @Test
    @Tst("TST-TRK-072.9", "TST-UI-2826.4")
    fun testConsolidatedLauncherNavigationAndCleanAthleteProfile_TST_TRK_072_9() {
        assertEquals("hrv_test", NavRoutes.HRV_TEST)

        composeRule.setContent {
            ATrainingTrackerTheme {
                AthleteProfileContent(
                    uiState = AthleteProfileUiState(enablePmcModel = true),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_guided_hrv_test").assertDoesNotExist()
        composeRule.onNodeWithTag("hrv_test_cockpit_launcher").assertDoesNotExist()
    }
}
