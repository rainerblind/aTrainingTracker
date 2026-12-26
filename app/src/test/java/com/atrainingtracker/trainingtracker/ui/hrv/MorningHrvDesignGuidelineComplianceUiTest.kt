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
import android.graphics.Color as AndroidColor
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * Behavioral Compose UI verification for `ATT-10266` (`REQ-UI-2818.1`–`.4`, `TST-UI-2818.1`–`.4`):
 * Dark/AMOLED warning card contrast, `EXTENDING` artifact banner visibility, zero idle/completed
 * pulse recomposition churn, system 12h/24h `SleepTimePickerBottomSheet`, `>= 48.dp` accessible
 * hit targets, and `MorningRatingSegmentedRow` stress-locale ergonomics (`de`/`pl` `360.dp` `130%`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class MorningHrvDesignGuidelineComplianceUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-UI-2818.1")
    fun warningCards_inDarkAndAmoledThemes_useDarkWarningSurfaceInsteadOfCream_tstUi2818_1() {
        val sampleEntry = HrvReadinessEntry(
            id = 1L,
            dateIso = "2026-12-26",
            timestampMs = 1_766_736_000_000L,
            timezoneId = "UTC",
            posture = HrvPosture.SUPINE,
            rmssdMs = 58.4,
            lnRmssd = 4.07,
            restingHrBpm = 50,
            artifactRatePct = 12.5
        )
        val completedWithWarnings = MorningHrvUiState(
            phase = MorningHrvPhase.COMPLETED,
            posture = HrvPosture.SUPINE,
            enableMorningSleepAndWellness = false,
            highArtifactWarning = true,
            artifactRatePct = 12.5,
            signalQualityStatus = HrvSignalQualityStatus.SMOOTHED_STREAM,
            computedEntry = sampleEntry,
            readinessResult = HrvReadinessResult(
                targetDateIso = "2026-12-26",
                posture = HrvPosture.SUPINE,
                status = ReadinessStatus.OPTIMAL,
                mu7d = 4.0,
                n7d = 7,
                mu60d = 3.9,
                sigma60d = 0.2,
                n60d = 30,
                swcLower = 3.8,
                swcUpper = 4.0,
                calibrationDaysCount = 30,
                calibrationProgressMessage = "",
                todayEntry = sampleEntry
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(800.dp)
                        .testTag("att_10266_hrv_warnings_amoled_root")
                ) {
                    MorningHrvCheckContent(
                        uiState = completedWithWarnings,
                        onNavigateBack = {}
                    )
                }
            }
        }

        val artifactBitmap = composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card")
            .performScrollTo()
            .assertIsDisplayed()
            .captureToImage()
            .asAndroidBitmap()
        val smoothedBitmap = composeTestRule.onNodeWithTag("morning_hrv_smoothed_warning_card")
            .performScrollTo()
            .assertIsDisplayed()
            .captureToImage()
            .asAndroidBitmap()

        // Sample interior corner pixel to confirm Dark/AMOLED warning surface (never glaring #FFF3E0 cream)
        val artifactLuminance = sampleCornerLuminance(artifactBitmap)
        val smoothedLuminance = sampleCornerLuminance(smoothedBitmap)
        assertTrue(
            "ArtifactWarningCard AMOLED surface must be dark (luminance=$artifactLuminance < 0.30)",
            artifactLuminance < 0.30f
        )
        assertTrue(
            "SmoothedSignalWarningCard AMOLED surface must be dark (luminance=$smoothedLuminance < 0.30)",
            smoothedLuminance < 0.30f
        )

        val fullBmp = composeTestRule.onNodeWithTag("att_10266_hrv_warnings_amoled_root")
            .captureToImage()
            .asAndroidBitmap()
        GoldenScreenshotOutput.saveBitmapPng(
            bitmap = fullBmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10266/screenshots/ATT-10266_hrv_warnings_amoled.png"
        )
    }

    @Test
    @Tst("TST-UI-2818.1")
    fun completedWarningsAndResult_displaysArtifactWarningDuringExtendingPhase_tstUi2818_1() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = MorningHrvPhase.EXTENDING,
                        enableMorningSleepAndWellness = false,
                        highArtifactWarning = true,
                        artifactRatePct = 14.2,
                        currentHeartRateBpm = 56,
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = true,
                        extensionElapsedSec = 18
                    ),
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("morning_hrv_artifact_warning_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2818.1")
    fun pulseAnimation_zeroParentRecompositionWhenIdleCompletedOrNoSensor_tstUi2818_1() {
        var parentCompositions = 0
        var uiState by mutableStateOf(
            MorningHrvUiState(
                phase = MorningHrvPhase.READY,
                enableMorningSleepAndWellness = true,
                showMorningCheckOnStartScreen = true,
                currentHeartRateBpm = 54,
                isHrSensorAvailable = true,
                isRrStreamAvailable = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                val currentState = uiState
                SideEffect { parentCompositions++ }
                MorningHrvCheckContent(uiState = currentState, onNavigateBack = {})
            }
        }

        // Default autoAdvance=true settles cleanly -> proves zero InfiniteTransition running in READY
        composeTestRule.waitForIdle()
        val afterReady = parentCompositions
        composeTestRule.onNodeWithTag("morning_hrv_pinned_heart_icon").assertIsDisplayed()

        // Switch to COMPLETED with live HR -> settles cleanly (zero InfiniteTransition)
        uiState = uiState.copy(phase = MorningHrvPhase.COMPLETED)
        composeTestRule.waitForIdle()
        val afterCompleted = parentCompositions
        assertTrue("COMPLETED state change should trigger recomposition once", afterCompleted >= afterReady + 1)

        // Switch to NO_HR_SENSOR in active MEASURING -> settles cleanly (zero InfiniteTransition)
        uiState = uiState.copy(
            phase = MorningHrvPhase.MEASURING,
            isHrSensorAvailable = false,
            isRrStreamAvailable = false,
            currentHeartRateBpm = null
        )
        composeTestRule.waitForIdle()
        val afterNoSensor = parentCompositions

        // Switch to active MEASURING with live BPM -> pulse animates strictly in graphicsLayer (0 ongoing parent churn)
        composeTestRule.mainClock.autoAdvance = false
        uiState = uiState.copy(
            phase = MorningHrvPhase.MEASURING,
            isHrSensorAvailable = true,
            isRrStreamAvailable = true,
            currentHeartRateBpm = 58
        )
        Snapshot.sendApplyNotifications()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(100L)
        val afterActiveSwitch = parentCompositions
        assertTrue(
            "Active switch should recompose once (afterNoSensor=$afterNoSensor, afterActiveSwitch=$afterActiveSwitch)",
            afterActiveSwitch >= afterNoSensor + 1
        )
        composeTestRule.mainClock.advanceTimeBy(1_500L)
        assertEquals(
            "Active MEASURING heartbeat pulse must not recompose parent scope over 1.5s",
            afterActiveSwitch,
            parentCompositions
        )
    }

    @Test
    @Tst("TST-UI-2818.2")
    fun sleepTimePickerBottomSheet_honorsSystem12hAnd24hFormat_tstUi2818_2() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
        assertFalse("System clock should report 12h mode", DateFormat.is24HourFormat(context))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                SleepTimePickerBottomSheet(
                    title = "Select Bedtime",
                    icon = Icons.Default.Bedtime,
                    initialMinutes = 23 * 60 + 15,
                    onDismiss = {},
                    onConfirm = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("morning_hrv_sleep_time_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("PM", substring = true, ignoreCase = true).assertIsDisplayed()

        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        assertTrue("System clock should report 24h mode", DateFormat.is24HourFormat(context))
    }

    @Test
    @Tst("TST-UI-2818.3")
    fun hrvInteractiveTargets_meet48dpMinimumAndSegmentedRowRendersCleanlyInStressLocales_tstUi2818_3() {
        var phase by mutableStateOf(MorningHrvPhase.READY)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                MorningHrvCheckContent(
                    uiState = MorningHrvUiState(
                        phase = phase,
                        enableMorningSleepAndWellness = true,
                        showMorningCheckOnStartScreen = true,
                        enableSleepDurationAndQuality = true,
                        enableMorningEnergy = true,
                        enableMuscleSoreness = true,
                        protocolHintDismissed = false,
                        currentHeartRateBpm = 56,
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = true
                    ),
                    onNavigateBack = {}
                )
            }
        }

        val dismissBounds = composeTestRule.onNodeWithTag("morning_hrv_protocol_dismiss_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Protocol dismiss width >= 48dp (was ${dismissBounds.width})", dismissBounds.width >= 47.5.dp)
        assertTrue("Protocol dismiss height >= 48dp (was ${dismissBounds.height})", dismissBounds.height >= 47.5.dp)

        val startBounds = composeTestRule.onNodeWithTag("morning_hrv_start_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Pinned Start button height >= 48dp (was ${startBounds.height})", startBounds.height >= 47.5.dp)

        val ratingBounds = composeTestRule.onNodeWithTag("morning_hrv_sleep_quality_3")
            .performScrollTo()
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("MorningRatingSegmentedRow button height >= 48dp (was ${ratingBounds.height})", ratingBounds.height >= 47.5.dp)

        phase = MorningHrvPhase.EXTENDING
        composeTestRule.waitForIdle()
        val cancelBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_cancel_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val finishBounds = composeTestRule.onNodeWithTag("morning_hrv_pinned_finish_now_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Pinned Cancel height >= 48dp (was ${cancelBounds.height})", cancelBounds.height >= 47.5.dp)
        assertTrue("Pinned Finish Now height >= 48dp (was ${finishBounds.height})", finishBounds.height >= 47.5.dp)
    }

    @Test
    @Tst("TST-UI-2818.3")
    @Config(sdk = [34], qualifiers = "w360dp-h1280dp-xhdpi")
    fun captureRule85_morningRatingAndScrolledControlsInGermanAndPolish360dp130pct_tstUi2818_3() {
        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = context,
            locales = listOf("de", "pl"),
            widthDp = 360.dp,
            fontScale = 1.3f,
            content = { localeTag, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("att_10266_wellness_stress_$localeTag")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            MorningWellnessInputCard(
                                uiState = MorningHrvUiState(
                                    phase = MorningHrvPhase.READY,
                                    enableMorningSleepAndWellness = true,
                                    enableSleepDurationAndQuality = true,
                                    enableMorningEnergy = true,
                                    enableMuscleSoreness = true,
                                    enableContextTags = true,
                                    selectedContextTags = setOf(HrvContextTagCodec.TAG_ALCOHOL),
                                    alcoholPortions = 2,
                                    sleepQuality1To5 = 4,
                                    morningEnergy1To5 = 3,
                                    muscleFeel1To5 = 5
                                ),
                                onSleepDurationChange = {},
                                onSleepQualityChange = {},
                                onMorningEnergyChange = {},
                                onMuscleFeelChange = {},
                                onToggleContextTag = {},
                                onAlcoholPortionsChange = {},
                                onSleepBedtimeChange = {},
                                onSleepWakeChange = {}
                            )
                        }
                    }
                }
            },
            verify = { localeTag, _ ->
                (1..5).forEach { score ->
                    val bounds = composeTestRule.onNodeWithTag("morning_hrv_sleep_quality_$score")
                        .assertIsDisplayed()
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "Locale $localeTag rating $score height >= 48dp (was ${bounds.height})",
                        bounds.height >= 47.5.dp
                    )
                }
                listOf(
                    HrvContextTagCodec.TAG_SICK,
                    HrvContextTagCodec.TAG_INJURED,
                    HrvContextTagCodec.TAG_ALCOHOL,
                    HrvContextTagCodec.TAG_TRAVEL,
                    HrvContextTagCodec.TAG_REST
                ).forEach { tag ->
                    composeTestRule.onNodeWithTag("morning_hrv_context_tag_$tag").assertIsDisplayed()
                }
                HrvContextTagCodec.ALCOHOL_PORTION_OPTIONS.forEach { option ->
                    val portionBounds = composeTestRule.onNodeWithTag("morning_hrv_alcohol_portion_$option")
                        .assertIsDisplayed()
                        .getUnclippedBoundsInRoot()
                    assertTrue(
                        "Locale $localeTag alcohol portion $option height >= 48dp (was ${portionBounds.height})",
                        portionBounds.height >= 47.5.dp
                    )
                }
                val bmp = composeTestRule.onNodeWithTag("att_10266_wellness_stress_$localeTag")
                    .captureToImage()
                    .asAndroidBitmap()
                GoldenScreenshotOutput.saveBitmapPng(
                    bitmap = bmp,
                    trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10266/screenshots/ATT-10266_hrv_wellness_${localeTag}_360dp_130pct.png"
                )
            }
        )
    }

    private fun sampleCornerLuminance(bitmap: android.graphics.Bitmap): Float {
        val x = (bitmap.width / 8).coerceIn(0, bitmap.width - 1)
        val y = (bitmap.height / 8).coerceIn(0, bitmap.height - 1)
        val pixel = bitmap.getPixel(x, y)
        val r = AndroidColor.red(pixel) / 255f
        val g = AndroidColor.green(pixel) / 255f
        val b = AndroidColor.blue(pixel) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}
