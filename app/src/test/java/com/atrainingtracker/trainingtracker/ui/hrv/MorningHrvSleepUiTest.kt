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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.MorningCheckSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & `Rule 8.5` visual inspection tests for Morning Check Bedtime & Wake-up
 * steppers, `AppModalBottomSheet` Material 3 `TimePicker`, `DURATION_SLIDER` fallback,
 * `ReadinessResultCard`/`HrvSleepSummaryRow` range display, and `MorningCheckSection`
 * `TuningSegmentedButtonRow` across `360dp` `de`/`pl` @ `1.3x` stress locales
 * (`REQ-HRV-055.1`, `.4`, `.5`, `TST-HRV-055.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1000dp-xhdpi")
class MorningHrvSleepUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun testBedtimeWakeSteppersAndAppModalBottomSheetTimePicker_TST_HRV_055_4() {
        var latestBed = 23 * 60 + 55
        var latestWake = 6 * 60 + 30
        composeTestRule.setContent {
            var bed by remember { mutableIntStateOf(23 * 60 + 55) }
            var wake by remember { mutableIntStateOf(6 * 60 + 30) }
            val duration = SleepScheduleMath.computeDurationMinutes(bed, wake)
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
                        sleepBedtimeMinutes = bed,
                        sleepWakeMinutes = wake,
                        sleepDurationMinutes = duration
                    ),
                    onNavigateBack = {},
                    onSleepBedtimeChange = {
                        bed = it
                        latestBed = it
                    },
                    onSleepWakeChange = {
                        wake = it
                        latestWake = it
                    }
                )
            }
        }

        // Default Bedtime & Wake-up controls displayed; slider hidden
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_wake_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_slider_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_header").assertTextContains("6h 35m", substring = true)

        // +5m wraps 23:55 -> 00:00 (duration 6h 30m)
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_plus").performClick()
        assertEquals(0, latestBed)
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_time").assertTextContains("00:00")
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_header").assertTextContains("6h 30m", substring = true)

        // -5m wraps 00:00 -> 23:55
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_minus").performClick()
        assertEquals(23 * 60 + 55, latestBed)

        // Wake-up +5m -> 06:35
        composeTestRule.onNodeWithTag("morning_hrv_sleep_wakeup_plus").performClick()
        assertEquals(6 * 60 + 35, latestWake)
        composeTestRule.onNodeWithTag("morning_hrv_sleep_wakeup_time").assertTextContains("06:35")

        // Tap Bedtime button -> opens AppModalBottomSheet M3 TimePicker
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_time").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_confirm").performClick()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet").assertDoesNotExist()
    }

    @Test
    fun testDurationSliderModeAndOutOfRangeCoercion_TST_HRV_055_4() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.READY,
                        showMorningCheckOnStartScreen = false,
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = true,
                        sleepInputMode = SleepInputMode.DURATION_SLIDER,
                        sleepDurationMinutes = 0 // Out-of-range coerced cleanly into 180..720
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_sleep_slider_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_header").assertTextContains("3h 00m", substring = true)
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_wake_section").assertDoesNotExist()
    }

    @Test
    fun testResultAndHistorySummaryRangeDisplay_andCaptureLightDarkPngs_TST_HRV_055_4() {
        val entryWithRange = HrvReadinessEntry(
            id = 1L,
            timestampMs = 1733032800000L,
            dateIso = "2026-12-01",
            timezoneId = "Europe/Berlin",
            restingHrBpm = 50,
            rmssdMs = 68.0,
            lnRmssd = 4.22,
            hrvScore100 = 84.4,
            posture = HrvPosture.SUPINE,
            sleepDurationMin = 450,
            sleepBedtimeMin = 23 * 60 + 5,
            sleepWakeMin = 6 * 60 + 35
        )
        val sliderOnlyEntry = entryWithRange.copy(
            id = 2L,
            sleepDurationMin = 420,
            sleepBedtimeMin = null,
            sleepWakeMin = null
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier.testTag("att9971_summary_and_picker_gallery"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(modifier = Modifier.width(380.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ReadinessResultCard(entry = entryWithRange, readinessResult = null, isSaved = true)
                            HrvSleepSummaryRow(
                                entry = entryWithRange,
                                modifier = Modifier.testTag("history_sleep_with_range")
                            )
                            HrvSleepSummaryRow(
                                entry = sliderOnlyEntry,
                                modifier = Modifier.testTag("history_sleep_duration_only")
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(modifier = Modifier.width(380.dp)) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SleepBedtimeWakeInputSection(
                                bedtimeMinutes = 23 * 60 + 5,
                                wakeMinutes = 6 * 60 + 35,
                                durationMinutes = 450,
                                onBedtimeChange = {},
                                onWakeChange = {}
                            )
                            ReadinessResultCard(entry = entryWithRange, readinessResult = null, isSaved = true)
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("history_sleep_with_range")
            .assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Sleep: 7h 30m (23:05 – 06:35)", substring = true)
            .assertCountEquals(3)
        composeTestRule.onNodeWithTag("history_sleep_duration_only")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Sleep: 7h 00m", substring = false)
            .assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att9971_summary_and_picker_gallery")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9971_sleep_summary_light_dark.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    fun testMorningCheckSection_subordinateToggleAndStressLocales360dp_TST_HRV_055_4() {
        var selectedMode = SleepInputMode.BEDTIME_AND_WAKE
        composeTestRule.setContent {
            var sleepEnabled by remember { mutableStateOf(true) }
            var mode by remember { mutableStateOf(SleepInputMode.BEDTIME_AND_WAKE) }
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(modifier = Modifier.width(360.dp)) {
                    MorningCheckSection(
                        enableMorningSleepAndWellness = true,
                        enableSleepDurationAndQuality = sleepEnabled,
                        onEnableSleepDurationAndQualityChange = { sleepEnabled = it },
                        sleepInputMode = mode,
                        onSleepInputModeChange = {
                            mode = it
                            selectedMode = it
                        }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("morning_check_sleep_input_mode_selector").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_morning_sleep_input_mode_slider))
            .performClick()
        assertEquals(SleepInputMode.DURATION_SLIDER, selectedMode)
    }

    @Test
    fun testStressLocales360dpFontScale1_3_settingsAndBedtimeSteppers_TST_HRV_055_4() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            content = { localeTag, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("att9971_stress_$localeTag")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SleepBedtimeWakeInputSection(
                                bedtimeMinutes = 23 * 60 + 15,
                                wakeMinutes = 6 * 60 + 40,
                                durationMinutes = 445,
                                onBedtimeChange = {},
                                onWakeChange = {}
                            )
                            MorningCheckSection(
                                enableMorningSleepAndWellness = true,
                                enableSleepDurationAndQuality = true,
                                sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
                                showMorningCheckOnStartScreen = true,
                                morningCheckCutoffHour = 8
                            )
                        }
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_wake_section").assertIsDisplayed()
                composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_time").assertTextContains("23:15")
                composeTestRule.onNodeWithTag("morning_hrv_sleep_wakeup_time").assertTextContains("06:40")
                composeTestRule.onNodeWithTag("morning_check_sleep_input_mode_selector").assertIsDisplayed()
                composeTestRule.onNodeWithText(
                    localizedContext.getString(R.string.tuning_morning_sleep_input_mode_bedtime)
                ).assertIsDisplayed()
                composeTestRule.onNodeWithText(
                    localizedContext.getString(R.string.tuning_morning_sleep_input_mode_slider)
                ).assertIsDisplayed()

                if (localeTag == "de" || localeTag == "pl") {
                    val bmp = composeTestRule.onNodeWithTag("att9971_stress_$localeTag")
                        .captureToImage()
                        .asAndroidBitmap()
                    val out = GoldenScreenshotOutput.saveBitmapPng(
                        bitmap = bmp,
                        trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9971_stress_${localeTag}_360dp.png"
                    )
                    assertTrue(out.exists() && out.length() > 0)
                }
            }
        )
    }

    @Test
    fun testSleepTimePickerBottomSheet_rendersLightPng_TST_HRV_055_4() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    SleepTimePickerBottomSheet(
                        title = context.getString(R.string.morning_hrv_sleep_picker_bedtime_title),
                        icon = Icons.Default.Bedtime,
                        initialMinutes = 23 * 60 + 15,
                        onDismiss = {},
                        onConfirm = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker").assertIsDisplayed()
        val bmp = composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet")
            .captureToImage()
            .asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9971_time_picker_sheet_light.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    fun testSleepTimePickerBottomSheet_rendersDarkPng_TST_HRV_055_4() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Box(modifier = Modifier.width(360.dp)) {
                    SleepTimePickerBottomSheet(
                        title = context.getString(R.string.morning_hrv_sleep_picker_wakeup_title),
                        icon = Icons.Default.Bedtime,
                        initialMinutes = 6 * 60 + 35,
                        onDismiss = {},
                        onConfirm = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker").assertIsDisplayed()
        val bmp = composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet")
            .captureToImage()
            .asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9971_time_picker_sheet_dark.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Tst("TST-HRV-041")
    @Test
    fun testHydratedMorningWellnessCard_displaysStoredValuesAndCapturesVisualPng_TST_HRV_041() {
        val hydratedState = MorningHrvUiState(
            enableMorningSleepAndWellness = true,
            enableSleepDurationAndQuality = true,
            sleepInputMode = SleepInputMode.BEDTIME_AND_WAKE,
            enableMorningEnergy = true,
            enableMuscleSoreness = true,
            enableContextTags = true,
            sleepBedtimeMinutes = 22 * 60 + 30,
            sleepWakeMinutes = 6 * 60 + 15,
            sleepDurationMinutes = 465,
            sleepQuality1To5 = 4,
            morningEnergy1To5 = 2,
            muscleFeel1To5 = 2,
            selectedContextTags = setOf(
                HrvContextTagCodec.TAG_ALCOHOL,
                HrvContextTagCodec.TAG_INJURED,
                HrvContextTagCodec.TAG_TRAVEL
            ),
            alcoholPortions = 3,
            injuredDetails = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE),
                note = "stairs"
            ),
            hasUserEditedWellness = false,
            isWellnessSaved = true
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .padding(12.dp)
                            .testTag("att10902_hydrated_morning_wellness_card")
                    ) {
                        MorningWellnessInputCard(
                            uiState = hydratedState,
                            onSleepDurationChange = {},
                            onSleepQualityChange = {},
                            onMorningEnergyChange = {},
                            onMuscleFeelChange = {},
                            onToggleContextTag = {},
                            onAlcoholPortionsChange = {},
                            onSleepBedtimeChange = {},
                            onSleepWakeChange = {},
                            onStructuredTagDetailsChange = { _, _ -> }
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_sleep_bedtime_time").assertTextContains("22:30")
        composeTestRule.onNodeWithTag("morning_hrv_sleep_wakeup_time").assertTextContains("06:15")
        composeTestRule.onNodeWithTag("morning_hrv_sleep_duration_header").assertTextContains("7h 45m", substring = true)
        composeTestRule.onNodeWithText("stairs", substring = true).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att10902_hydrated_morning_wellness_card")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File("build/outputs/att10902_hydrated_morning_wellness.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { stream ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(outFile.exists() && outFile.length() > 0L)
    }
}
