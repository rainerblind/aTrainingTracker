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
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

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
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").assertIsDisplayed()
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

        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_btn_cancel))
            .assertIsDisplayed()
    }

    @Test
    fun testCapturePureWellnessModeLightAndDarkScreenshot_TST_HRV_043() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("pure_wellness_light_dark"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(740.dp)
                    ) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.READY,
                                showMorningCheckOnStartScreen = false,
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true,
                                enableMuscleSoreness = true,
                                enableContextTags = false
                            ),
                            onNavigateBack = {}
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(740.dp)
                    ) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.READY,
                                showMorningCheckOnStartScreen = false,
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true,
                                enableMuscleSoreness = false,
                                enableContextTags = false,
                                isWellnessSaved = true
                            ),
                            onNavigateBack = {}
                        )
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("pure_wellness_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-8598_morning_wellness_mode.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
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

        // Full HRV cards + Wellness card + primary Start Measurement + secondary Save Morning Wellness
        composeTestRule.onNodeWithTag("morning_hrv_protocol_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_wellness_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_pacing_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_start_button").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").performScrollTo().assertIsDisplayed().performClick()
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
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("force_full_hrv_light_dark"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(940.dp)
                    ) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.READY,
                                showMorningCheckOnStartScreen = false,
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true,
                                enableMuscleSoreness = false,
                                enableContextTags = false,
                                currentHeartRateBpm = 54
                            ),
                            onNavigateBack = {},
                            forceFullHrv = true
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(940.dp)
                    ) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.READY,
                                showMorningCheckOnStartScreen = false,
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                enableMorningEnergy = true,
                                enableMuscleSoreness = false,
                                enableContextTags = false,
                                currentHeartRateBpm = 54
                            ),
                            onNavigateBack = {},
                            forceFullHrv = true
                        )
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("force_full_hrv_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-8846_morning_hrv_force_full.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(outFile.exists() && outFile.length() > 0)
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

        // Disconnected status badge and connection hint are displayed; misleading Ready badge is hidden
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_no_sensor))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_no_sensor_guidance")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_no_sensor_hint))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_ready))
            .assertDoesNotExist()

        // Start Measurement button is disabled and does not fire onStart
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .performScrollTo()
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
        // REQ-HRV-052.3 / TST-HRV-052.2
        var startClicked = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = true,
                        enableMorningSleepAndWellness = true,
                        currentHeartRateBpm = 56,
                        isHrSensorAvailable = true
                    ),
                    onNavigateBack = {},
                    onStart = { startClicked++ }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_ready))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_no_sensor))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_no_sensor_guidance")
            .assertDoesNotExist()

        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, startClicked)
    }

    @Test
    fun testHrSensorConnectedWithoutRrIntervals_disablesStartShowsAmberGuidanceAndKeepsWellnessEnabled_TST_HRV_052() {
        // REQ-HRV-052.1 / REQ-HRV-052.3 / TST-HRV-052.2 (ATT-9738): HR BPM present without RR/PPI blocks start and shows amber guidance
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
                        currentHeartRateBpm = 58,
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = false
                    ),
                    onNavigateBack = {},
                    onStart = { startClicked++ },
                    onSaveStandaloneWellness = { saveWellnessClicked++ }
                )
            }
        }

        // Amber "No RR/PPI Signal" badge, live BPM, waiting subtitle, and actionable guidance shown
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_no_rr))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("58 bpm")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_rr_waiting_subtitle")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_no_rr_guidance")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_no_rr_hint))
            .performScrollTo()
            .assertIsDisplayed()

        // Ready and disconnected guidance must not be shown
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_state_ready))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_no_sensor_guidance")
            .assertDoesNotExist()

        // Start Measurement CTA is disabled and does not invoke onStart
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(0, startClicked)

        // Standalone Morning Sleep & Wellness remains 100% enabled
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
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
        // Rule 8.5 / Design Guidelines §5.21: Compact 360dp German stress-locale layout & wrapping check
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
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
                    onNavigateBack = {}
                )
            }
        }

        val expectedBadge = context.getString(R.string.morning_hrv_state_no_rr)
        assertEquals("Kein RR/PPI-Signal", expectedBadge)

        val badgeNode = composeTestRule.onNodeWithText(expectedBadge)
            .performScrollTo()
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val badgeTextLayoutAction = badgeNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertNotNull("Status badge must expose GetTextLayoutResult", badgeTextLayoutAction)
        val badgeLayouts = mutableListOf<TextLayoutResult>()
        assertTrue(badgeTextLayoutAction?.invoke(badgeLayouts) == true && badgeLayouts.isNotEmpty())
        val badgeLayout = badgeLayouts.first()
        assertEquals(
            "[de/360dp] Status badge '$expectedBadge' must stay on strictly 1 line",
            1,
            badgeLayout.lineCount
        )
        assertFalse("[de/360dp] Status badge must not ellipsize", badgeLayout.isLineEllipsized(0))
        assertEquals(expectedBadge.length, badgeLayout.getLineEnd(0, visibleEnd = true))

        // Guidance box fits within pacing card bounds without horizontal overflow
        val pacingBounds = composeTestRule.onNodeWithTag("morning_hrv_pacing_card")
            .performScrollTo()
            .getUnclippedBoundsInRoot()
        val guidanceBounds = composeTestRule.onNodeWithTag("morning_hrv_no_rr_guidance")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(guidanceBounds.left >= pacingBounds.left - 1.dp)
        assertTrue(guidanceBounds.right <= pacingBounds.right + 1.dp)

        // Start button disabled, standalone wellness save enabled and visible after scroll
        composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    @Test
    fun testCaptureHrNoRrAndDropoutLightDarkScreenshot_ATT_9738() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(840.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("hr_no_rr_and_dropout_light_dark"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(modifier = Modifier.weight(1f).height(900.dp)) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.READY,
                                showMorningCheckOnStartScreen = true,
                                enableMorningSleepAndWellness = true,
                                currentHeartRateBpm = 58,
                                isHrSensorAvailable = true,
                                isRrStreamAvailable = false
                            ),
                            onNavigateBack = {}
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Box(modifier = Modifier.weight(1f).height(900.dp)) {
                        MorningHrvCheckContent(
                            uiState = MorningHrvUiState(
                                phase = MorningHrvPhase.MEASURING,
                                remainingSec = 38,
                                currentHeartRateBpm = 56,
                                beatCount = 14,
                                showMorningCheckOnStartScreen = true,
                                enableMorningSleepAndWellness = false,
                                isHrSensorAvailable = true,
                                isRrStreamAvailable = false
                            ),
                            onNavigateBack = {}
                        )
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("hr_no_rr_and_dropout_light_dark")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/test_evidence").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/test_evidence/tickets/ATT-9738/screenshots/ATT-9738_rr_readiness_states_light_dark.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    fun testFullHrvLayoutOrder_keepsHrvBlockCohesiveAboveMorningWellnessSection_ATT_9318() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        currentHeartRateBpm = 54,
                        isHrSensorAvailable = true
                    ),
                    onNavigateBack = {},
                    forceFullHrv = true
                )
            }
        }

        val protocolBounds = composeTestRule.onNodeWithTag("morning_hrv_protocol_card").getUnclippedBoundsInRoot()
        val postureBounds = composeTestRule.onNodeWithTag("morning_hrv_posture_duration_card").getUnclippedBoundsInRoot()
        val pacingBounds = composeTestRule.onNodeWithTag("morning_hrv_pacing_card").getUnclippedBoundsInRoot()
        val startBtnBounds = composeTestRule.onNodeWithTag("morning_hrv_start_button").getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()
        val saveWellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_save_wellness_secondary_button").getUnclippedBoundsInRoot()

        assertTrue(
            "Protocol (${protocolBounds.top}) must sit above Posture/Duration (${postureBounds.top})",
            protocolBounds.bottom <= postureBounds.top
        )
        assertTrue(
            "Posture/Duration (${postureBounds.bottom}) must sit directly above Pacing/Ready (${pacingBounds.top})",
            postureBounds.bottom <= pacingBounds.top
        )
        assertTrue(
            "Pacing/Ready (${pacingBounds.bottom}) must sit directly above Start Measurement CTA (${startBtnBounds.top})",
            pacingBounds.bottom <= startBtnBounds.top
        )
        assertTrue(
            "Start Measurement CTA (${startBtnBounds.bottom}) must sit above Morning Sleep & Wellness (${wellnessBounds.top})",
            startBtnBounds.bottom <= wellnessBounds.top
        )
        assertTrue(
            "Morning Sleep & Wellness (${wellnessBounds.bottom}) must sit above Save Morning Wellness CTA (${saveWellnessBounds.top})",
            wellnessBounds.bottom <= saveWellnessBounds.top
        )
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

        val pacingBounds = composeTestRule.onNodeWithTag("morning_hrv_pacing_card").getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_btn_cancel))
            .getUnclippedBoundsInRoot()
        val wellnessBounds = composeTestRule.onNodeWithTag("morning_hrv_wellness_card").getUnclippedBoundsInRoot()

        assertTrue(
            "Pacing card (${pacingBounds.bottom}) must sit above Cancel button (${cancelBounds.top})",
            pacingBounds.bottom <= cancelBounds.top
        )
        assertTrue(
            "Cancel button (${cancelBounds.bottom}) must sit above Wellness card (${wellnessBounds.top})",
            cancelBounds.bottom <= wellnessBounds.top
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_de_360dp_ATT_9741() {
        assertContextTagChipsSingleLineAtCompactWidth(
            localeTag = "de",
            expectedRestLabel = "Ruhetag"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "pl-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_pl_360dp_ATT_9741() {
        assertContextTagChipsSingleLineAtCompactWidth(
            localeTag = "pl",
            expectedRestLabel = "Odpoczynek"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "es-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_es_360dp_ATT_9741() {
        assertContextTagChipsSingleLineAtCompactWidth(
            localeTag = "es",
            expectedRestLabel = "Descanso"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "pt-w360dp-h800dp-xhdpi")
    fun testContextTagChips_singleLineNoMidWordWrap_pt_360dp_ATT_9741() {
        assertContextTagChipsSingleLineAtCompactWidth(
            localeTag = "pt",
            expectedRestLabel = "Descanso"
        )
    }

    private fun assertContextTagChipsSingleLineAtCompactWidth(
        localeTag: String,
        expectedRestLabel: String
    ) {
        val contextTags = listOf(
            "Sick" to R.string.morning_hrv_tag_sick,
            "Alcohol" to R.string.morning_hrv_tag_alcohol,
            "Travel" to R.string.morning_hrv_tag_travel,
            "Rest" to R.string.morning_hrv_tag_rest
        )
        assertEquals(
            "Expected localized Rest tag for locale '$localeTag'",
            expectedRestLabel,
            context.getString(R.string.morning_hrv_tag_rest)
        )

        var selectedTags by mutableStateOf(emptySet<String>())
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        enableMuscleSoreness = true,
                        enableContextTags = true,
                        selectedContextTags = selectedTags
                    ),
                    onNavigateBack = {},
                    onToggleContextTag = { key ->
                        selectedTags = if (selectedTags.contains(key)) {
                            selectedTags - key
                        } else {
                            selectedTags + key
                        }
                    }
                )
            }
        }

        val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        fun assertAllTagsSingleLine(stateLabel: String) {
            val chipHeights = mutableListOf<Float>()
            for ((tagKey, strRes) in contextTags) {
                val expectedText = context.getString(strRes)
                val chipNodeInteraction = composeTestRule
                    .onNodeWithTag("morning_hrv_context_tag_$tagKey")
                    .performScrollTo()
                    .assertIsDisplayed()

                val chipBounds = chipNodeInteraction.getUnclippedBoundsInRoot()
                assertTrue(
                    "[$localeTag/$stateLabel] Chip '$expectedText' left (${chipBounds.left}) must sit within FlowRow left (${flowRowBounds.left})",
                    chipBounds.left >= flowRowBounds.left - 1.dp
                )
                assertTrue(
                    "[$localeTag/$stateLabel] Chip '$expectedText' right (${chipBounds.right}) must not overflow FlowRow right (${flowRowBounds.right})",
                    chipBounds.right <= flowRowBounds.right + 1.dp
                )
                val chipNode = chipNodeInteraction.fetchSemanticsNode()
                chipHeights.add(chipNode.boundsInRoot.height)

                val textLayoutAction = chipNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
                assertNotNull(
                    "[$localeTag/$stateLabel] Chip '$expectedText' must expose GetTextLayoutResult",
                    textLayoutAction
                )
                val layoutResults = mutableListOf<TextLayoutResult>()
                assertTrue(
                    "[$localeTag/$stateLabel] GetTextLayoutResult failed for '$expectedText'",
                    textLayoutAction?.invoke(layoutResults) == true && layoutResults.isNotEmpty()
                )
                val layout = layoutResults.first()
                assertEquals(
                    "[$localeTag/$stateLabel] Rendered text mismatch for tag '$tagKey'",
                    expectedText,
                    layout.layoutInput.text.text
                )
                assertEquals(
                    "[$localeTag/$stateLabel] Chip '$expectedText' at 360dp must render on strictly 1 line (zero mid-word wrap)",
                    1,
                    layout.lineCount
                )
                val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                assertTrue(
                    "[$localeTag/$stateLabel] Chip '$expectedText' rendered width ($lineWidth px) must fit within maxWidth (${layout.layoutInput.constraints.maxWidth} px)",
                    lineWidth <= layout.layoutInput.constraints.maxWidth + 1f
                )
                assertTrue(
                    "[$localeTag/$stateLabel] Chip '$expectedText' rendered width ($lineWidth px) must fit within layout width (${layout.size.width} px)",
                    lineWidth <= layout.size.width + 1f
                )
                assertFalse(
                    "[$localeTag/$stateLabel] Chip '$expectedText' must not overflow height",
                    layout.didOverflowHeight
                )
                assertFalse(
                    "[$localeTag/$stateLabel] Chip '$expectedText' must not ellipsize",
                    layout.isLineEllipsized(0)
                )
                assertEquals(
                    "[$localeTag/$stateLabel] All characters of '$expectedText' must be visible",
                    expectedText.length,
                    layout.getLineEnd(0, visibleEnd = true)
                )
            }

            val baselineHeight = chipHeights.first()
            chipHeights.forEachIndexed { idx, h ->
                assertTrue(
                    "[$localeTag/$stateLabel] All 4 context-tag chips must keep uniform single-line height: $chipHeights (idx=$idx)",
                    abs(h - baselineHeight) <= 2f
                )
            }
        }

        // Verify unselected state
        assertAllTagsSingleLine("unselected")

        // Toggle the Rest chip and verify selection callback + single-line stability when selected
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Rest")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue("[$localeTag] Clicking Rest chip must toggle selection", selectedTags.contains("Rest"))
        assertAllTagsSingleLine("rest-selected")
    }

    @Test
    fun testContextTagAndPostureChips_stressLocales_360dp_fontScale1_3_ATT_9742() {
        val contextTags = listOf(
            "Sick" to R.string.morning_hrv_tag_sick,
            "Alcohol" to R.string.morning_hrv_tag_alcohol,
            "Travel" to R.string.morning_hrv_tag_travel,
            "Rest" to R.string.morning_hrv_tag_rest
        )
        val postureLabelIds = listOf(
            R.string.morning_hrv_posture_supine,
            R.string.morning_hrv_posture_seated,
            R.string.morning_hrv_posture_standing
        )

        com.atrainingtracker.testing.StressLocaleComposeTestHelper.runAcrossStressLocales(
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
                val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
                    .performScrollTo()
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()

                val chipNodes = contextTags.map { (tagKey, strRes) ->
                    val node = composeTestRule.onNodeWithTag("morning_hrv_context_tag_$tagKey")
                        .performScrollTo()
                        .assertIsDisplayed()
                    com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = node,
                        label = "$localeTag/contextTag/$tagKey",
                        expectedText = localizedContext.getString(strRes),
                        containerBounds = flowRowBounds
                    )
                }
                com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                    nodes = chipNodes,
                    label = "$localeTag/contextTags"
                )

                postureLabelIds.forEach { postureRes ->
                    val expectedLabel = localizedContext.getString(postureRes)
                    val postureNode = composeTestRule.onNodeWithText(expectedLabel)
                        .performScrollTo()
                        .assertIsDisplayed()
                    com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = postureNode,
                        label = "$localeTag/posture/$expectedLabel",
                        expectedText = expectedLabel
                    )
                }
            }
        )
    }

    @Test
    fun testAlcoholPortionSelector_progressiveDisclosureSelectionAndDeselectClear_TST_HRV_054_3() {
        var selectedTags by mutableStateOf(emptySet<String>())
        var portions by mutableStateOf<Int?>(null)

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
                        enableContextTags = true,
                        selectedContextTags = selectedTags,
                        alcoholPortions = portions
                    ),
                    onNavigateBack = {},
                    onToggleContextTag = { key ->
                        if (selectedTags.contains(key)) {
                            selectedTags = selectedTags - key
                            if (key == "Alcohol") portions = null
                        } else {
                            selectedTags = selectedTags + key
                            if (key == "Alcohol") portions = 1
                        }
                    },
                    onAlcoholPortionsChange = { newPortions ->
                        if ("Alcohol" in selectedTags) {
                            portions = newPortions
                        }
                    }
                )
            }
        }

        // Initially hidden when Alcohol is deselected
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()

        // Toggling Alcohol ON reveals inline selector defaulting to 1 and updates chip readout
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, portions)
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "1")
        ).assertIsDisplayed()

        // Selecting 2 portions updates chip readout to Alcohol (2)
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, portions)
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        ).assertIsDisplayed()

        // Selecting 4+ updates chip readout to Alcohol (4+)
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_4").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(4, portions)
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "4+")
        ).assertIsDisplayed()

        // Deselecting Alcohol hides selector and clears portion count
        composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertNull(portions)
        composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
    }

    @Test
    fun testAlcoholPortionSelector_stressLocales_360dp_fontScale1_3_TST_HRV_054_3() {
        com.atrainingtracker.testing.StressLocaleComposeTestHelper.runAcrossStressLocales(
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
                val flowRowBounds = composeTestRule.onNodeWithTag("morning_hrv_context_tags_flow_row")
                    .performScrollTo()
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()

                val expectedAlcoholChip = localizedContext.getString(
                    R.string.morning_hrv_tag_alcohol_with_portions,
                    "4+"
                )
                val alcoholChipNode = composeTestRule.onNodeWithTag("morning_hrv_context_tag_Alcohol")
                    .performScrollTo()
                    .assertIsDisplayed()
                com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = alcoholChipNode,
                    label = "$localeTag/alcoholChip4Plus",
                    expectedText = expectedAlcoholChip,
                    containerBounds = flowRowBounds
                )

                val selectorBounds = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_selector")
                    .performScrollTo()
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()

                val labelNode = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portions_label")
                    .performScrollTo()
                    .assertIsDisplayed()
                com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = labelNode,
                    label = "$localeTag/alcoholPortionsLabel",
                    expectedText = localizedContext.getString(R.string.morning_hrv_alcohol_portions_label)
                )

                listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4+").forEach { (option, expectedText) ->
                    val segNode = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_$option")
                        .performScrollTo()
                        .assertIsDisplayed()
                    com.atrainingtracker.testing.StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = segNode,
                        label = "$localeTag/portionSegment/$expectedText",
                        expectedText = expectedText,
                        containerBounds = selectorBounds
                    )
                }
            }
        )
    }

    @Test
    fun testContextTagHistoryBadgesAndTrendTooltip_quantifiedAndLegacyAlcohol_TST_HRV_054_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                androidx.compose.foundation.layout.Column {
                    HrvContextTagBadgesRow(
                        contextTags = "Alcohol:2,Travel",
                        modifier = androidx.compose.ui.Modifier.testTag("quantified_badges")
                    )
                    HrvContextTagBadgesRow(
                        contextTags = "Alcohol,Rest",
                        modifier = androidx.compose.ui.Modifier.testTag("legacy_badges")
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_travel)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_rest)).assertIsDisplayed()

        // Verify HrvReadinessTrendCard tooltip formatting for quantified vs legacy vs absent tags
        val quantifiedPoint = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendPoint(
            dateIso = "2026-11-27",
            timestampMs = 1L,
            rawValue = 4.12,
            mu7d = 4.10,
            swcLower = 3.90,
            swcUpper = 4.30,
            status = com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus.OPTIMAL,
            contextTags = "Alcohol:2,Travel"
        )
        val quantifiedLines = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.formatHrvTrendTooltipLines(
            point = quantifiedPoint,
            metricMode = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.ENGLISH,
            context = context
        )
        assertEquals(2, quantifiedLines.size)
        assertEquals(
            "${context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")}, ${context.getString(R.string.morning_hrv_tag_travel)}",
            quantifiedLines[1]
        )

        val legacyLines = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.formatHrvTrendTooltipLines(
            point = quantifiedPoint.copy(contextTags = "Alcohol"),
            metricMode = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.ENGLISH,
            context = context
        )
        assertEquals(2, legacyLines.size)
        assertEquals(context.getString(R.string.morning_hrv_tag_alcohol), legacyLines[1])

        val noTagLines = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.formatHrvTrendTooltipLines(
            point = quantifiedPoint.copy(contextTags = null),
            metricMode = com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.HrvTrendMetricMode.LN_RMSSD,
            locale = java.util.Locale.ENGLISH,
            context = context
        )
        assertEquals(1, noTagLines.size)
    }

    @Test
    fun testAthleteProfileHrvHistoryRow_displaysQuantifiedAndLegacyAlcoholTags_TST_HRV_054_3() {
        val quantifiedEntry = HrvReadinessEntry(
            id = 101L,
            timestampMs = 1732694400000L,
            dateIso = "2026-11-27",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 54,
            rmssdMs = 56.2,
            lnRmssd = 4.03,
            posture = HrvPosture.SUPINE,
            contextTags = "Alcohol:2,Travel"
        )
        val legacyEntry = HrvReadinessEntry(
            id = 102L,
            timestampMs = 1732608000000L,
            dateIso = "2026-11-26",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 64.0,
            lnRmssd = 4.16,
            posture = HrvPosture.SUPINE,
            contextTags = "Alcohol"
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileContent(
                    uiState = com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteProfileUiState(
                        enablePmcModel = false,
                        enableCardioPowerDynamics = false,
                        hasHrvReadings = true,
                        hrvReadinessEntries = listOf(quantifiedEntry, legacyEntry)
                    ),
                    onSelectPlotMetric = {},
                    onSelectTimeRange = {},
                    onSelectHistoryFilter = {},
                    onAddEntry = { _, _, _ -> },
                    onUpdateEntry = { _, _, _, _ -> },
                    onDeleteEntry = { _, _ -> },
                    initialTab = 1
                )
            }
        }

        composeTestRule.onNodeWithTag("hrv_history_entry_tags_101").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.getString(R.string.morning_hrv_tag_alcohol_with_portions, "2")
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_travel)).assertIsDisplayed()

        composeTestRule.onNodeWithTag("hrv_history_entry_tags_102").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.morning_hrv_tag_alcohol)).assertIsDisplayed()
    }
}
