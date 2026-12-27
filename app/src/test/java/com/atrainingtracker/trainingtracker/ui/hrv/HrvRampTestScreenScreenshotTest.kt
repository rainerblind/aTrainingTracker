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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Rule 8.5 Visual Compose Screenshot verification for ATT-10263 (`REQ-STB-059.4`, `TST-STB-059.4`):
 * captures active running ramp pacing card (EN Imperial & DE Metric), exit-confirmation dialog,
 * localized `ProtocolFinishedCard` (EN Light & DE AMOLED), and stress-locale German (`de`, `360.dp`)
 * Running Ramp CONFIG screen with sport-aware Con text.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1100dp-xhdpi")
class HrvRampTestScreenScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-STB-059.4")
    fun testCaptureActiveRunningPacingCard_enImperialAndDeMetric() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val activeState = HrvRampTestUiState(
            phase = HrvTestPhase.EARLY_COMPLETION,
            config = HrvRampTestConfig(
                sport = HrvTestSport.RUNNING,
                protocolType = HrvTestProtocolType.GUIDED_RAMP,
                startingTarget = 8.0
            ),
            targetIntensity = 10.5,
            currentSpeedMps = 3.19,
            currentHr = 164,
            currentPower = 265.0,
            currentDfaA1 = 0.43,
            currentArtifactRate = 0.8,
            stepRemainingSec = 195,
            earlyCompletionDetected = true
        )

        composeRule.setContent {
            Row(
                modifier = Modifier
                    .width(744.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("capture_active_en_de"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalizedThemePane(
                    baseContext = baseContext,
                    localeTag = "en-US",
                    darkTheme = false,
                    amoled = false,
                    modifier = Modifier.width(360.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "EN (Imperial mph) — Active Running Ramp",
                            style = MaterialTheme.typography.labelLarge
                        )
                        ActivePacingGuidanceCard(
                            uiState = activeState,
                            unit = MyUnits.IMPERIAL,
                            onTransitionCooldown = {},
                            onFinishTest = {},
                            onCancelTest = {}
                        )
                    }
                }
                LocalizedThemePane(
                    baseContext = baseContext,
                    localeTag = "de-DE",
                    darkTheme = true,
                    amoled = false,
                    modifier = Modifier.width(360.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "DE (Metric km/h) — Active Running Ramp",
                            style = MaterialTheme.typography.labelLarge
                        )
                        ActivePacingGuidanceCard(
                            uiState = activeState,
                            unit = MyUnits.METRIC,
                            onTransitionCooldown = {},
                            onFinishTest = {},
                            onCancelTest = {}
                        )
                    }
                }
            }
        }

        val bitmap = composeRule.onNodeWithTag("capture_active_en_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10263_active_running_en_de.png"
        )
        assertTrue("Active running PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testCaptureExitConfirmDialog_deStressLocale() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        composeRule.setContent {
            LocalizedThemePane(
                baseContext = baseContext,
                localeTag = "de-DE",
                darkTheme = false,
                amoled = false,
                modifier = Modifier.width(360.dp)
            ) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.TESTING,
                        config = HrvRampTestConfig(
                            sport = HrvTestSport.RUNNING,
                            protocolType = HrvTestProtocolType.GUIDED_RAMP
                        ),
                        targetIntensity = 9.5,
                        currentSpeedMps = 2.65,
                        currentHr = 152,
                        currentDfaA1 = 0.71,
                        currentArtifactRate = 0.5,
                        stepRemainingSec = 140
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

        composeRule.onNodeWithTag("hrv_test_back_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertIsDisplayed()

        val bitmap = composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10263_exit_dialog_de.png"
        )
        assertTrue("Exit dialog PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testCaptureFinishedCard_enLightAndDeAmoled() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val finishedState = HrvRampTestUiState(phase = HrvTestPhase.FINISHED, isCompleted = true)

        composeRule.setContent {
            Row(
                modifier = Modifier
                    .width(744.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("capture_finished_en_de"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalizedThemePane(
                    baseContext = baseContext,
                    localeTag = "en-US",
                    darkTheme = false,
                    amoled = false,
                    modifier = Modifier.width(360.dp)
                ) {
                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                        HrvRampTestContent(
                            uiState = finishedState,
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
                LocalizedThemePane(
                    baseContext = baseContext,
                    localeTag = "de-DE",
                    darkTheme = true,
                    amoled = true,
                    modifier = Modifier.width(360.dp)
                ) {
                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                        HrvRampTestContent(
                            uiState = finishedState,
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
            }
        }

        val bitmap = composeRule.onNodeWithTag("capture_finished_en_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10263_finished_en_de.png"
        )
        assertTrue("Finished card PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testCaptureRunningRampConfig_deStressLocale() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        composeRule.setContent {
            LocalizedThemePane(
                baseContext = baseContext,
                localeTag = "de-DE",
                darkTheme = false,
                amoled = false,
                modifier = Modifier
                    .width(360.dp)
                    .testTag("capture_config_running_de")
            ) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.CONFIG,
                        config = HrvRampTestConfig(
                            sport = HrvTestSport.RUNNING,
                            protocolType = HrvTestProtocolType.GUIDED_RAMP
                        ),
                        sensorQualityTier = SensorQualityTier.HIGH,
                        preFlightMessageResId = R.string.hrv_test_preflight_pass,
                        canStartTest = true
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

        val bitmap = composeRule.onNodeWithTag("capture_config_running_de")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10263_config_running_de.png"
        )
        assertTrue("DE Running CONFIG PNG must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    @Composable
    private fun LocalizedThemePane(
        baseContext: Context,
        localeTag: String,
        darkTheme: Boolean,
        amoled: Boolean,
        modifier: Modifier = Modifier,
        content: @Composable () -> Unit
    ) {
        val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
            baseContext = baseContext,
            languageTag = localeTag,
            fontScale = 1.0f
        )
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides localizedContext.resources.configuration
        ) {
            ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = modifier
                ) {
                    content()
                }
            }
        }
    }
}
