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

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Compose UI & Rule 8.5 Visual Screenshot tests for [MorningHrvCheckContent]
 * verifying pure wellness mode gating, HRV fallbacks, and empty-state rendering
 * (`REQ-HRV-043`, `TST-HRV-043.2`..`TST-HRV-043.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1000dp-xhdpi")
class MorningHrvCheckScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun testPureWellnessMode_hidesHrvCardsAndPromotesSaveWellness_TST_HRV_043() {
        var saveClicked = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true
                    ),
                    onNavigateBack = {},
                    onSaveStandaloneWellness = { saveClicked++ }
                )
            }
        }

        // Wellness TopAppBar title & subtitle + card title shown
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_morning_check_start_button))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_wellness_subtitle))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_wellness_title))
            .assertIsDisplayed()

        // Wellness card & primary Save Morning Wellness CTA shown
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, saveClicked)

        // All HRV measurement UI & info button hidden
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").assertDoesNotExist()
    }

    @Test
    fun testPureWellnessMode_savedStateAndEmptyHint_TST_HRV_043() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = false,
                        enableMorningEnergy = false,
                        enableMuscleSoreness = false,
                        enableContextTags = false,
                        isWellnessSaved = true
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_wellness_empty_hint").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_wellness_empty_hint))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_btn_saved))
            .assertIsDisplayed()
    }

    @Test
    fun testEnabledHrvMode_keepsFullHrvAndWellnessLayout_TST_HRV_043() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertDoesNotExist()
    }

    @Test
    fun testDirectProfileFallback_keepsHrvLayoutWhenBothTogglesFalse_TST_HRV_043() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = false
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertDoesNotExist()
    }

    @Test
    fun testActiveMeasurement_keepsHrvLayoutEvenIfStartToggleFalse_TST_HRV_043() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.MEASURING,
                        remainingSec = 42,
                        currentHeartRateBpm = 54,
                        beatCount = 18,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_btn_cancel))
            .assertIsDisplayed()
    }

    @Test
    fun testCapturePureWellnessModeLightAndDarkScreenshot_TST_HRV_043() {
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "pure_wellness_light_dark",
                panelHeight = 740.dp,
                lightState = MorningHrvUiState(
                    phase = MorningHrvPhase.READY,
                    showMorningCheckOnStartScreen = false,
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = true,
                    enableContextTags = false
                ),
                darkState = MorningHrvUiState(
                    phase = MorningHrvPhase.READY,
                    showMorningCheckOnStartScreen = false,
                    enableMorningSleepAndWellness = true,
                    enableSleepDurationAndQuality = true,
                    enableMorningEnergy = true,
                    enableMuscleSoreness = false,
                    enableContextTags = false,
                    isWellnessSaved = true
                )
            )
        }

        val bmp = composeTestRule.onNodeWithTag("pure_wellness_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-8598_morning_wellness_mode.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    fun testForceFullHrvWithWellnessEnabled_preservesFullHrvUiAndOpensInfoSheet_TST_HRV_045() {
        var startClicked = 0
        var saveWellnessClicked = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        currentHeartRateBpm = 54
                    ),
                    onNavigateBack = {},
                    forceFullHrv = true,
                    onStart = { startClicked++ },
                    onSaveStandaloneWellness = { saveWellnessClicked++ }
                )
            }
        }

        // Full HRV TopAppBar metadata & info action preserved despite showMorningCheckOnStartScreen = false
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertIsDisplayed()

        // Unified pinned HRV bar + upper controls + Wellness card + Start + Save Morning Wellness
        composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertDoesNotExist()
        assertEquals(1, startClicked)
        assertEquals(1, saveWellnessClicked)

        // Clicking info button opens HrvInfoBottomSheet with HRV info content
        composeTestRule.onNodeWithTag("morning_hrv_info_button").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_info_trailing_lag_title)).assertIsDisplayed()
    }

    @Test
    fun testForceFullHrvWithWellnessDisabled_showsFullHrvWithoutWellnessCard_TST_HRV_045() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = false,
                        currentHeartRateBpm = 56
                    ),
                    onNavigateBack = {},
                    forceFullHrv = true
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertDoesNotExist()
    }

    @Test
    fun testStartScreenEntry_forceFullHrvFalseRetainsPureWellnessMode_TST_HRV_045() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true
                    ),
                    onNavigateBack = {},
                    forceFullHrv = false
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.hrv_morning_check_start_button)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_wellness_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_primary_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_info_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertDoesNotExist()
    }

    @Test
    fun testCaptureForceFullHrvLightAndDarkScreenshot_TST_HRV_045() {
        val state = MorningHrvUiState(
            phase = MorningHrvPhase.READY,
            showMorningCheckOnStartScreen = false,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = false,
            enableContextTags = false,
            currentHeartRateBpm = 54
        )
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "force_full_hrv_light_dark",
                panelHeight = 940.dp,
                lightState = state,
                darkState = state,
                forceFullHrv = true
            )
        }

        val bmp = composeTestRule.onNodeWithTag("force_full_hrv_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-8846_morning_hrv_force_full.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
        if (!GoldenScreenshotOutput.isGoldenUpdateEnabled()) {
            assertFalse(outFile.path.contains("docs/engineering/walkthroughs/img"))
        }
    }

    @Test
    fun testNoHrSensorConnected_disablesStartShowsGuidanceAndKeepsStandaloneWellnessEnabled_TST_HRV_052() {
        // REQ-HRV-052.3 / TST-HRV-052.2
        var startClicked = 0
        var saveWellnessClicked = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        currentHeartRateBpm = null,
                        isHrSensorAvailable = false
                    ),
                    onNavigateBack = {},
                    onStart = { startClicked++ },
                    onSaveStandaloneWellness = { saveWellnessClicked++ }
                )
            }
        }

        // Disconnected status pill and connection hint are displayed; misleading Ready pill is hidden
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_no_sensor))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_active_info_slot")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_active_slot_no_sensor_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_active_slot_no_sensor_body))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_ready))
            .assertDoesNotExist()

        // Pinned Start button is disabled and does not fire onStart
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(0, startClicked)

        // Standalone Morning Wellness save remains enabled and clickable without HR sensor
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, saveWellnessClicked)
    }

    @Test
    fun testHrSensorAvailable_enablesStartAndHidesDisconnectedGuidance_TST_HRV_052() {
        var startClicked = 0
        MorningHrvUiTestHelpers.setContentScreen(
            composeTestRule = composeTestRule,
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                currentHeartRateBpm = 56,
                isHrSensorAvailable = true
            ),
            onStart = { startClicked++ }
        )
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_ready))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_ready))
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_pinned_phase_no_sensor)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(1, startClicked)
    }

    @Test
    fun testHrSensorConnectedWithoutRrIntervals_disablesStartShowsAmberGuidanceAndKeepsWellnessEnabled_TST_HRV_052() {
        var startClicked = 0
        var saveWellnessClicked = 0
        MorningHrvUiTestHelpers.setContentScreen(
            composeTestRule = composeTestRule,
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                currentHeartRateBpm = 58,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            ),
            onStart = { startClicked++ },
            onSaveStandaloneWellness = { saveWellnessClicked++ }
        )
        MorningHrvUiTestHelpers.verifyNoRrGuidanceAndStandaloneWellness(composeTestRule, context)
        assertEquals(0, startClicked)
        assertEquals(1, saveWellnessClicked)
    }

    @Test
    fun testMidMeasurementRrDropout_showsLiveGuidanceInStabilizingAndMeasuring_TST_HRV_052() {
        // REQ-HRV-052.4 / TST-HRV-052.2 (ATT-9738): Live RR dropout guidance during active phases
        var state by mutableStateOf(
            MorningHrvUiState(
                phase = MorningHrvPhase.STABILIZING,
                remainingSec = 9,
                currentHeartRateBpm = 57,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            )
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = state,
                    onNavigateBack = {}
                )
            }
        }

        // STABILIZING with RR lost -> live dropout guidance visible
        composeTestRule.onNodeWithTag("morning_hrv_rr_dropout_guidance")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_rr_dropout_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_rr_dropout_hint))
            .assertIsDisplayed()

        // MEASURING with RR lost -> live dropout guidance remains visible
        state = state.copy(phase = MorningHrvPhase.MEASURING, remainingSec = 38, beatCount = 14)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_rr_dropout_guidance")
            .performScrollTo()
            .assertIsDisplayed()

        // RR stream resumes -> dropout guidance disappears immediately
        state = state.copy(isRrStreamAvailable = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_rr_dropout_guidance")
            .assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-w360dp-h800dp-xhdpi")
    fun testHrConnectedNoRrAndDropout_compactGerman360dp_noMidWordWrapOrOverflow_ATT_9738() {
        MorningHrvUiTestHelpers.setContentScreen(
            composeTestRule = composeTestRule,
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                currentHeartRateBpm = 58,
                isHrSensorAvailable = true,
                isRrStreamAvailable = false
            )
        )
        MorningHrvUiTestHelpers.verifyGermanCompactNoRrLayout(composeTestRule, context)
    }

    @Test
    fun testCaptureHrNoRrAndDropoutLightDarkScreenshot_ATT_9738() {
        composeTestRule.setContent {
            MorningHrvUiTestHelpers.SideBySideLightDarkPreview(
                tag = "hr_no_rr_and_dropout_light_dark",
                panelHeight = 900.dp,
                lightState = MorningHrvUiState(
                    phase = MorningHrvPhase.READY,
                    showMorningCheckOnStartScreen = true,
                    enableMorningSleepAndWellness = true,
                    currentHeartRateBpm = 58,
                    isHrSensorAvailable = true,
                    isRrStreamAvailable = false
                ),
                darkState = MorningHrvUiState(
                    phase = MorningHrvPhase.MEASURING,
                    remainingSec = 38,
                    currentHeartRateBpm = 56,
                    beatCount = 14,
                    showMorningCheckOnStartScreen = true,
                    enableMorningSleepAndWellness = false,
                    isHrSensorAvailable = true,
                    isRrStreamAvailable = false
                )
            )
        }

        val bmp = composeTestRule.onNodeWithTag("hr_no_rr_and_dropout_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val trackedRel =
            "docs/engineering/test_evidence/tickets/ATT-9738/screenshots/" +
                "ATT-9738_rr_readiness_states_light_dark.png"
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = trackedRel
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    fun testFullHrvLayoutOrder_keepsHrvBlockCohesiveAboveMorningWellnessSection_ATT_9318() {
        MorningHrvUiTestHelpers.setContentScreen(
            composeTestRule = composeTestRule,
            uiState = MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = false,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true,
                currentHeartRateBpm = 54,
                isHrSensorAvailable = true
            ),
            forceFullHrv = true
        )
        MorningHrvUiTestHelpers.verifyFullHrvLayoutOrder(composeTestRule)
    }

    @Test
    fun testMeasuringPhaseLayoutOrder_keepsCancelButtonAboveWellnessCard_ATT_9318() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.MEASURING,
                        remainingSec = 42,
                        currentHeartRateBpm = 54,
                        beatCount = 18,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true
                    ),
                    onNavigateBack = {}
                )
            }
        }

        val pinnedBarBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_live_bar").getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_cancel_button")
            .getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()

        assertTrue(
            "Pinned live bar (${pinnedBarBounds.bottom}) must sit above Wellness card (${wellnessBounds.top})",
            pinnedBarBounds.bottom <= wellnessBounds.top
        )
        assertTrue(
            "Cancel button (${cancelBounds.bottom}) must sit above Wellness card (${wellnessBounds.top})",
            cancelBounds.bottom <= wellnessBounds.top
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_de_360dp_ATT_9741() {
        MorningHrvUiTestHelpers.assertContextTagChipsSingleLineAtCompactWidth(
            composeTestRule = composeTestRule,
            context = context,
            localeTag = "de",
            expectedRestLabel = "Ruhetag"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "pl-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_pl_360dp_ATT_9741() {
        MorningHrvUiTestHelpers.assertContextTagChipsSingleLineAtCompactWidth(
            composeTestRule = composeTestRule,
            context = context,
            localeTag = "pl",
            expectedRestLabel = "Odpoczynek"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "es-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_es_360dp_ATT_9741() {
        MorningHrvUiTestHelpers.assertContextTagChipsSingleLineAtCompactWidth(
            composeTestRule = composeTestRule,
            context = context,
            localeTag = "es",
            expectedRestLabel = "Descanso"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "pt-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_pt_360dp_ATT_9741() {
        MorningHrvUiTestHelpers.assertContextTagChipsSingleLineAtCompactWidth(
            composeTestRule = composeTestRule,
            context = context,
            localeTag = "pt",
            expectedRestLabel = "Descanso"
        )
    }

    @Test
    fun testContextTagAndPostureChips_stressLocales_360dp_fontScale1_3_ATT_9742() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = MorningHrvUiState(
                            phase = MorningHrvPhase.READY,
                            showMorningCheckOnStartScreen = true,
                            enableMorningSleepAndWellness = true,
                            enableSleepDurationAndQuality = true,
                            enableMorningEnergy = true,
                            enableMuscleSoreness = true,
                            enableContextTags = true
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                MorningHrvUiTestHelpers.verifyStressLocaleContextAndPostureChips(
                    composeTestRule = composeTestRule,
                    localeTag = localeTag,
                    localizedContext = localizedContext
                )
            }
        )
    }

    @Test
    fun testAlcoholPortionSelector_progressiveDisclosureSelectionAndDeselectClear_TST_HRV_054_3() {
        MorningHrvUiTestHelpers.verifyAlcoholPortionDisclosure(composeTestRule, context)
    }

    @Test
    fun testAlcoholPortionSelector_stressLocales_360dp_fontScale1_3_TST_HRV_054_3() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(
                        uiState = MorningHrvUiState(
                            phase = MorningHrvPhase.READY,
                            showMorningCheckOnStartScreen = false,
                            enableMorningSleepAndWellness = true,
                            enableSleepDurationAndQuality = false,
                            enableMorningEnergy = false,
                            enableMuscleSoreness = false,
                            enableContextTags = true,
                            selectedContextTags = setOf("Alcohol", "Rest"),
                            alcoholPortions = 4
                        ),
                        onNavigateBack = {}
                    )
                }
            },
            verify = { localeTag, localizedContext ->
                MorningHrvUiTestHelpers.verifyStressLocaleAlcoholPortionSelector(
                    composeTestRule = composeTestRule,
                    localeTag = localeTag,
                    localizedContext = localizedContext
                )
            }
        )
    }

    @Test
    fun testContextTagHistoryBadgesAndTrendTooltip_quantifiedAndLegacyAlcohol_TST_HRV_054_3() {
        MorningHrvUiTestHelpers.verifyContextTagHistoryBadgesAndTooltip(composeTestRule, context)
    }

    @Test
    fun testAthleteProfileHrvHistoryRow_displaysQuantifiedAndLegacyAlcoholTags_TST_HRV_054_3() {
        MorningHrvUiTestHelpers.verifyAthleteProfileHrvHistoryRow(composeTestRule, context)
    }

    @Test
    @Tst("TST-HRV-059.1")
    fun testUnifiedCompletedSaved_rendersProminentDoneNearResultAndBottomOfWellness_TST_HRV_059_1() {
        var backClicks = 0
        var doneClicks = 0
        var uiState by mutableStateOf(sampleUnifiedCompletedSavedState(isAutoSaved = true))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = uiState,
                    onNavigateBack = { backClicks++ },
                    onDone = { doneClicks++ }
                )
            }
        }

        // Verify both auto-saved and manually saved states expose prominent >= 52.dp Done CTAs
        for (expectedStep in listOf(true, false)) {
            uiState = sampleUnifiedCompletedSavedState(isAutoSaved = expectedStep)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("morning_hrv_result_done_button")
                .performScrollTo()
                .assertIsDisplayed()
                .assertIsEnabled()
            val resultBounds = composeTestRule.onNodeWithTag("morning_hrv_result_card")
                .getUnclippedBoundsInRoot()
            val resultDoneBounds = composeTestRule.onNodeWithTag("morning_hrv_result_done_button")
                .getUnclippedBoundsInRoot()
            val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card")
                .getUnclippedBoundsInRoot()

            assertTrue("Result Done CTA must sit below ReadinessResultCard", resultBounds.bottom <= resultDoneBounds.top)
            assertTrue("Result Done CTA must sit above Wellness card", resultDoneBounds.bottom <= wellnessBounds.top)
            assertTrue("Result Done CTA height must be >= 52.dp", resultDoneBounds.height >= 51.5.dp)

            composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button")
                .performScrollTo()
                .assertIsDisplayed()
                .assertIsEnabled()
            val saveWellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
            val wellnessDoneBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button")
                .getUnclippedBoundsInRoot()

            assertTrue(
                "Bottom Done CTA must sit below Save Morning Wellness",
                saveWellnessBounds.bottom <= wellnessDoneBounds.top
            )
            assertTrue("Bottom Done CTA height must be >= 52.dp", wellnessDoneBounds.height >= 51.5.dp)
        }

        composeTestRule.onNodeWithTag("morning_hrv_result_done_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(2, doneClicks)
        assertEquals(0, backClicks)
    }

    @Test
    @Tst("TST-HRV-059.2")
    fun testUnifiedProminentDoneCtas_dispatchViewModelOnDoneClickedToHrvEvaluation_TST_HRV_059_2() {
        val stateFlow = MutableStateFlow(sampleUnifiedCompletedSavedState(isAutoSaved = true))
        val toastFlow = MutableSharedFlow<Int>()
        val mockVm = mockk<MorningHrvCheckViewModel>(relaxed = true) {
            every { uiState } returns stateFlow
            every { toastMessageResEvents } returns toastFlow
            every { onDoneClicked(any()) } answers { firstArg<() -> Unit>().invoke() }
        }
        var backCalls = 0
        var doneNavCalls = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckScreen(
                    viewModel = mockVm,
                    onNavigateBack = { backCalls++ },
                    onDoneNavigateToHrvEvaluation = { doneNavCalls++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("morning_hrv_result_done_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 2) { mockVm.onDoneClicked(any()) }
        assertEquals("Both prominent Done CTAs must invoke onDoneNavigateToHrvEvaluation", 2, doneNavCalls)
        assertEquals("Prominent Done CTAs must never invoke onNavigateBack", 0, backCalls)
    }

    @Test
    @Tst("TST-HRV-059.1")
    fun testUnifiedProminentDoneCtas_stressLocales360dpFontScale1_3_singleLineNoOverflow_TST_HRV_059_1() {
        val uiState = sampleUnifiedCompletedSavedState(isAutoSaved = true)
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
                }
            },
            verify = { localeTag, localizedContext ->
                val doneText = localizedContext.getString(R.string.morning_hrv_pinned_btn_done)
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithTag("morning_hrv_result_done_button")
                        .performScrollTo()
                        .assertIsDisplayed(),
                    label = "$localeTag/resultDoneCta",
                    expectedText = doneText
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button")
                        .performScrollTo()
                        .assertIsDisplayed(),
                    label = "$localeTag/wellnessDoneCta",
                    expectedText = doneText
                )
            }
        )
    }

    @Test
    @Tst("TST-HRV-059.3")
    fun testUnifiedProminentDoneCtas_hiddenInActiveUnsavedWarningPureWellnessAndHrvOnly_TST_HRV_059_3() {
        var uiState by mutableStateOf(
            MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                showMorningCheckOnStartScreen = true,
                enableMorningSleepAndWellness = true,
                enableSleepDurationAndQuality = true,
                enableMorningEnergy = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(uiState = uiState, onNavigateBack = {})
            }
        }

        // Active phases (READY, STABILIZING, MEASURING, EXTENDING) -> both prominent Done CTAs absent
        for (phase in listOf(
            MorningHrvPhase.READY,
            MorningHrvPhase.STABILIZING,
            MorningHrvPhase.MEASURING,
            MorningHrvPhase.EXTENDING
        )) {
            uiState = uiState.copy(phase = phase, isSaved = false)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("morning_hrv_result_done_button").assertDoesNotExist()
            composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button").assertDoesNotExist()
        }

        // COMPLETED + unsaved high-artifact warning (recommendDiscard) -> both prominent Done CTAs absent
        uiState = sampleUnifiedCompletedSavedState(isAutoSaved = false).copy(
            savedEntryId = null,
            isSaved = false,
            highArtifactWarning = true,
            artifactRatePct = 8.4,
            signalQualityStatus = HrvSignalQualityStatus.HIGH_ARTIFACTS
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_result_done_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button").assertDoesNotExist()

        // Pure Wellness Mode -> both prominent Done CTAs absent
        uiState = MorningHrvUiState(
            phase = MorningHrvPhase.READY,
            showMorningCheckOnStartScreen = false,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_result_done_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button").assertDoesNotExist()

        // HRV-only Mode -> uses CompletedActionButtons (morning_hrv_done_button), not unified CTAs
        uiState = sampleUnifiedCompletedSavedState(isAutoSaved = true).copy(
            enableMorningSleepAndWellness = false
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("morning_hrv_done_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_result_done_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_done_button").assertDoesNotExist()
    }

    @Test
    @Tst("TST-HRV-059.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h1000dp-xhdpi")
    fun testCaptureUnifiedCompletedProminentDoneTopLightDarkDe_ATT_10448() {
        val completedState = sampleUnifiedCompletedSavedState(isAutoSaved = true)

        composeTestRule.setContent {
            Row(modifier = Modifier.testTag("att10448_top_de_light_dark")) {
                Box(modifier = Modifier.width(412.dp).height(860.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        MorningHrvCheckContent(uiState = completedState, onNavigateBack = {})
                    }
                }
                Box(modifier = Modifier.width(412.dp).height(860.dp)) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        MorningHrvCheckContent(uiState = completedState, onNavigateBack = {})
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val topBmp = composeTestRule.onNodeWithTag("att10448_top_de_light_dark")
            .captureToImage()
            .asAndroidBitmap()
        val topOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = topBmp,
            trackedRelativePath =
                "docs/engineering/test_evidence/tickets/ATT-10448/screenshots/" +
                    "01_robolectric_de_top_messergebnis_done_light_dark.png"
        )
        assertTrue(topOut.exists() && topOut.length() > 0)
    }

    @Test
    @Tst("TST-HRV-059.1")
    @Config(sdk = [34], qualifiers = "de-rDE-w900dp-h1000dp-xhdpi")
    fun testCaptureUnifiedCompletedProminentDoneBottomLightDarkDe_ATT_10448() {
        val completedState = sampleUnifiedCompletedSavedState(isAutoSaved = true)

        composeTestRule.setContent {
            Row(modifier = Modifier.testTag("att10448_bottom_de_light_dark")) {
                Box(modifier = Modifier.width(412.dp).height(860.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        MorningHrvCheckContent(
                            uiState = completedState.copy(isWellnessSaved = false),
                            onNavigateBack = {},
                            modifier = Modifier.testTag("att10448_light_panel")
                        )
                    }
                }
                Box(modifier = Modifier.width(412.dp).height(860.dp)) {
                    ATrainingTrackerTheme(darkTheme = true) {
                        MorningHrvCheckContent(
                            uiState = completedState.copy(isWellnessSaved = true),
                            onNavigateBack = {},
                            modifier = Modifier.testTag("att10448_dark_panel")
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(
            androidx.compose.ui.test.hasTestTag("morning_hrv_wellness_done_button") and
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("att10448_light_panel"))
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(
            androidx.compose.ui.test.hasTestTag("morning_hrv_wellness_done_button") and
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("att10448_dark_panel"))
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.waitForIdle()

        val bottomBmp = composeTestRule.onNodeWithTag("att10448_bottom_de_light_dark")
            .captureToImage()
            .asAndroidBitmap()
        val bottomOut = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bottomBmp,
            trackedRelativePath =
                "docs/engineering/test_evidence/tickets/ATT-10448/screenshots/" +
                    "02_robolectric_de_bottom_wellness_done_light_dark.png"
        )
        assertTrue(bottomOut.exists() && bottomOut.length() > 0)
    }

    private fun sampleUnifiedCompletedSavedState(isAutoSaved: Boolean): MorningHrvUiState {
        val entry = HrvReadinessEntry(
            id = 42L,
            timestampMs = 1_732_080_000_000L,
            dateIso = "2026-12-11",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 48,
            rmssdMs = 64.2,
            lnRmssd = 4.16,
            hrvScore100 = 83.2,
            sdnnMs = 76.0,
            artifactRatePct = 1.1,
            durationSec = 60,
            posture = HrvPosture.SUPINE
        )
        val readiness = HrvReadinessResult(
            targetDateIso = entry.dateIso,
            posture = entry.posture,
            status = ReadinessStatus.OPTIMAL,
            mu7d = 4.12,
            n7d = 7,
            mu60d = 4.08,
            sigma60d = 0.15,
            n60d = 42,
            swcLower = 4.005,
            swcUpper = 4.155,
            calibrationDaysCount = 42,
            calibrationProgressMessage = "Calibration complete",
            todayEntry = entry
        )
        return MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            currentHeartRateBpm = 48,
            artifactRatePct = 1.1,
            signalQualityStatus = HrvSignalQualityStatus.VALID,
            computedEntry = entry,
            readinessResult = readiness,
            savedEntryId = 42L,
            isSaved = true,
            isAutoSaved = isAutoSaved,
            showMorningCheckOnStartScreen = true,
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true
        )
    }
}
