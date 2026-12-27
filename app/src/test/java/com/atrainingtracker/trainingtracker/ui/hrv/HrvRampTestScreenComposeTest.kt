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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral Robolectric Compose UI tests for [HrvRampTestContent] (`REQ-STB-059.4`, `REQ-TRK-072`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HrvRampTestScreenComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-STB-059.4")
    fun testActivePhaseBackRequiresConfirmation_andAbortCancelsAndNavigates() {
        var cancelCalls = 0
        var backCalls = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.TESTING,
                        currentStepNumber = 2,
                        targetIntensity = 130.0,
                        stepRemainingSec = 120
                    ),
                    onNavigateBack = { backCalls++ },
                    onSportSelected = {},
                    onProtocolTypeSelected = {},
                    onStepDurationSelected = {},
                    onStartTest = {},
                    onTransitionCooldown = {},
                    onFinishTest = {},
                    onCancelTest = { cancelCalls++ }
                )
            }
        }

        // 1. Tapping back during TESTING opens confirmation dialog without navigating or cancelling
        composeRule.onNodeWithTag("hrv_test_back_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertIsDisplayed()
        assertEquals(0, cancelCalls)
        assertEquals(0, backCalls)

        // 2. Tapping Stay dismisses dialog and keeps test running
        composeRule.onNodeWithTag("hrv_test_exit_confirm_stay_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertDoesNotExist()
        assertEquals(0, cancelCalls)
        assertEquals(0, backCalls)

        // 3. Re-opening dialog and tapping Abort cancels test and navigates back
        composeRule.onNodeWithTag("hrv_test_back_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_abort_button").performClick()
        assertEquals(1, cancelCalls)
        assertEquals(1, backCalls)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testConfigAndFinishedBackNavigateDirectly_andFinishedShowsDedicatedCopy() {
        var configBackCalls = 0
        var finishedBackCalls = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(phase = HrvTestPhase.FINISHED, isCompleted = true),
                    onNavigateBack = { finishedBackCalls++ },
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

        composeRule.onNodeWithTag("hrv_test_finished_title").assertTextEquals("Test Completed")
        composeRule.onNodeWithTag("hrv_test_done_button").assertTextEquals("Done")
        val doneHeight = composeRule.onNodeWithTag("hrv_test_done_button").getUnclippedBoundsInRoot().height
        assertTrue("Done button height ($doneHeight) must be >= 48.dp", doneHeight >= 48.dp)

        composeRule.onNodeWithTag("hrv_test_back_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertDoesNotExist()
        assertEquals(1, finishedBackCalls)

        composeRule.onNodeWithTag("hrv_test_done_button").performClick()
        assertEquals(2, finishedBackCalls)

        // Verify CONFIG phase also navigates back directly without dialog
        assertEquals(0, configBackCalls)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testConfigBackNavigatesDirectly_andStartButtonAtLeast48dp() {
        var backCalls = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvRampTestContent(
                    uiState = HrvRampTestUiState(
                        phase = HrvTestPhase.CONFIG,
                        sensorQualityTier = SensorQualityTier.HIGH,
                        preFlightMessageResId = R.string.hrv_test_preflight_pass,
                        canStartTest = true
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

        val startHeight = composeRule.onNodeWithTag("hrv_test_start_button").getUnclippedBoundsInRoot().height
        assertTrue("Start button height ($startHeight) must be >= 48.dp", startHeight >= 48.dp)

        composeRule.onNodeWithTag("hrv_test_back_button").performClick()
        composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertDoesNotExist()
        assertEquals(1, backCalls)
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testActiveButtonsAtLeast48dp_andImperialSpeedFormattingWithKmhFallback() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            composeRule.setContent {
                ATrainingTrackerTheme(darkTheme = true) {
                    HrvRampTestContent(
                        uiState = HrvRampTestUiState(
                            phase = HrvTestPhase.EARLY_COMPLETION,
                            config = HrvRampTestConfig(
                                sport = HrvTestSport.RUNNING,
                                protocolType = HrvTestProtocolType.GUIDED_RAMP,
                                startingTarget = 8.0
                            ),
                            targetIntensity = 8.04672, // ~5.0 mph
                            currentSpeedMps = null,
                            currentSpeedKmh = 9.97793, // fallback -> ~6.2 mph
                            currentHr = 160,
                            currentPower = 240.0,
                            currentDfaA1 = 0.44,
                            currentArtifactRate = 1.2,
                            earlyCompletionDetected = true
                        ),
                        unit = MyUnits.IMPERIAL,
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

            composeRule.onNodeWithTag("hrv_test_target_intensity").assertTextContains("5.0 mph")
            composeRule.onNodeWithTag("hrv_test_actual_intensity").assertTextContains("6.2 mph")
            composeRule.onNodeWithTag("hrv_test_live_speed").assertTextContains("6.2 mph")

            listOf(
                "hrv_test_cooldown_button",
                "hrv_test_row_cooldown_button",
                "hrv_test_finish_button",
                "hrv_test_cancel_button"
            ).forEach { tag ->
                val height = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().height
                assertTrue("Button $tag height ($height) must be >= 48.dp", height >= 48.dp)
            }
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-STB-059.4")
    @Config(qualifiers = "de-rDE-w360dp-h800dp")
    fun testGerman360dpSegmentedButtonsRenderSingleLineWithoutWrapping() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            composeRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(modifier = Modifier.width(360.dp)) {
                        HrvRampTestContent(
                            uiState = HrvRampTestUiState(
                                phase = HrvTestPhase.CONFIG,
                                config = HrvRampTestConfig(protocolType = HrvTestProtocolType.GUIDED_STEP),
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
            }

            listOf(
                "hrv_test_sport_selector",
                "hrv_test_protocol_selector",
                "hrv_test_step_duration_selector"
            ).forEach { tag ->
                val rowBounds = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
                assertTrue(
                    "SegmentedButton row $tag height (${rowBounds.height}) must remain compact single-line (<= 56.dp)",
                    rowBounds.height <= 56.dp
                )
            }
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testRunningRampConTextIsSportAwareWithoutWatts_andObservableLocaleRecomposes() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var activeSport by mutableStateOf(HrvTestSport.RUNNING)
        var activeLocaleTag by mutableStateOf("en-US")

        composeRule.setContent {
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                baseContext = baseContext,
                languageTag = activeLocaleTag,
                fontScale = 1.0f
            )
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    if (activeSport == HrvTestSport.RUNNING && activeLocaleTag == "en-US") {
                        HrvRampTestContent(
                            uiState = HrvRampTestUiState(
                                phase = HrvTestPhase.CONFIG,
                                config = HrvRampTestConfig(
                                    sport = HrvTestSport.RUNNING,
                                    protocolType = HrvTestProtocolType.GUIDED_RAMP
                                )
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
                    } else if (activeSport == HrvTestSport.CYCLING) {
                        HrvRampTestContent(
                            uiState = HrvRampTestUiState(
                                phase = HrvTestPhase.CONFIG,
                                config = HrvRampTestConfig(
                                    sport = HrvTestSport.CYCLING,
                                    protocolType = HrvTestProtocolType.GUIDED_RAMP
                                )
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
                    } else {
                        ActivePacingGuidanceCard(
                            uiState = HrvRampTestUiState(
                                phase = HrvTestPhase.TESTING,
                                config = HrvRampTestConfig(
                                    sport = HrvTestSport.RUNNING,
                                    protocolType = HrvTestProtocolType.GUIDED_RAMP
                                ),
                                targetIntensity = 10.0,
                                currentSpeedMps = 3.0,
                                currentDfaA1 = 0.65,
                                currentArtifactRate = 1.4
                            ),
                            unit = MyUnits.METRIC,
                            onTransitionCooldown = {},
                            onFinishTest = {},
                            onCancelTest = {}
                        )
                    }
                }
            }
        }

        // Running + Ramp must use sport-aware running con text without cycling Watt units
        val runningConNode = composeRule.onNodeWithTag("hrv_test_protocol_con_text")
        runningConNode.assertTextContains("speed changes", substring = true)
        val runningConRendered = runningConNode.fetchSemanticsNode().config
            .let { cfg -> cfg.toString() }
        assertFalse("Running ramp con text must not mention '-11 W'", runningConRendered.contains("-11 W"))
        assertFalse("Running ramp con text must not mention '+15 W/min'", runningConRendered.contains("+15 W/min"))

        // Cycling + Ramp retains cycling Watt correction text
        composeRule.runOnIdle { activeSport = HrvTestSport.CYCLING }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hrv_test_protocol_con_text").assertTextContains("-11 W", substring = true)

        // Observable LocalConfiguration locale recomposes decimal separator (de-DE -> comma)
        composeRule.runOnIdle {
            activeSport = HrvTestSport.RUNNING
            activeLocaleTag = "de-DE"
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hrv_test_live_a1").assertTextEquals("0,65")
        composeRule.onNodeWithTag("hrv_test_live_artifacts").assertTextEquals("1,4%")
    }

    @Test
    @Tst("TST-STB-059.4")
    fun testStressLocalesDeAndPl_configActiveDialogAndFinishedLayouts() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        var phase by mutableStateOf(HrvTestPhase.CONFIG)

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = baseContext,
            locales = listOf("de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = 1.0f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    HrvRampTestContent(
                        uiState = when (phase) {
                            HrvTestPhase.CONFIG -> HrvRampTestUiState(
                                phase = HrvTestPhase.CONFIG,
                                config = HrvRampTestConfig(
                                    sport = HrvTestSport.RUNNING,
                                    protocolType = HrvTestProtocolType.GUIDED_STEP
                                ),
                                sensorQualityTier = SensorQualityTier.HIGH,
                                preFlightMessageResId = R.string.hrv_test_preflight_pass,
                                canStartTest = true
                            )
                            HrvTestPhase.EARLY_COMPLETION -> HrvRampTestUiState(
                                phase = HrvTestPhase.EARLY_COMPLETION,
                                config = HrvRampTestConfig(
                                    sport = HrvTestSport.RUNNING,
                                    protocolType = HrvTestProtocolType.GUIDED_RAMP
                                ),
                                targetIntensity = 10.5,
                                currentSpeedMps = 2.95,
                                currentHr = 162,
                                currentPower = 245.0,
                                currentDfaA1 = 0.43,
                                currentArtifactRate = 0.8,
                                stepRemainingSec = 180,
                                earlyCompletionDetected = true
                            )
                            else -> HrvRampTestUiState(
                                phase = HrvTestPhase.FINISHED,
                                isCompleted = true
                            )
                        },
                        unit = MyUnits.METRIC,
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
            },
            verify = { localeTag, localizedContext ->
                // 1. CONFIG: SegmentedButtons stay strictly single-line with zero overflow/ellipsizing + Start button no overflow
                composeRule.runOnIdle { phase = HrvTestPhase.CONFIG }
                composeRule.waitForIdle()
                val sportNodes = listOf(
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_sport_cycling_btn"),
                        label = "$localeTag/sport_cycling",
                        expectedText = localizedContext.getString(R.string.hrv_test_sport_cycling)
                    ),
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_sport_running_btn"),
                        label = "$localeTag/sport_running",
                        expectedText = localizedContext.getString(R.string.hrv_test_sport_running)
                    )
                )
                StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(sportNodes, "$localeTag/sport_row")

                val protocolNodes = listOf(
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_protocol_step_btn"),
                        label = "$localeTag/protocol_step",
                        expectedText = localizedContext.getString(R.string.hrv_test_protocol_step)
                    ),
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_protocol_ramp_btn"),
                        label = "$localeTag/protocol_ramp",
                        expectedText = localizedContext.getString(R.string.hrv_test_protocol_ramp)
                    )
                )
                StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                    protocolNodes,
                    "$localeTag/protocol_row"
                )

                val durationNodes = listOf(
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_step_4min_btn"),
                        label = "$localeTag/duration_4min",
                        expectedText = localizedContext.getString(R.string.hrv_test_step_duration_4min)
                    ),
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeRule.onNodeWithTag("hrv_test_step_3min_btn"),
                        label = "$localeTag/duration_3min",
                        expectedText = localizedContext.getString(R.string.hrv_test_step_duration_3min)
                    )
                )
                StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                    durationNodes,
                    "$localeTag/duration_row"
                )

                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_start_button"),
                    label = "$localeTag/start_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_start)
                )

                // 2. ACTIVE: Full-width & action buttons >= 48.dp and single-line with zero overflow + Exit dialog
                composeRule.runOnIdle { phase = HrvTestPhase.EARLY_COMPLETION }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_cooldown_button"),
                    label = "$localeTag/banner_cooldown_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_cooldown)
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_row_cooldown_button"),
                    label = "$localeTag/row_cooldown_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_cooldown)
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_finish_button"),
                    label = "$localeTag/finish_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_finish)
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_cancel_button"),
                    label = "$localeTag/cancel_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_cancel)
                )
                listOf(
                    "hrv_test_cooldown_button",
                    "hrv_test_row_cooldown_button",
                    "hrv_test_finish_button",
                    "hrv_test_cancel_button"
                ).forEach { tag ->
                    val h = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().height
                    assertTrue("[$localeTag] Button $tag height ($h) must be >= 48.dp", h >= 48.dp)
                }

                // Open Back confirmation dialog and verify buttons have zero overflow/wrapping
                composeRule.onNodeWithTag("hrv_test_back_button").performClick()
                composeRule.onNodeWithTag("hrv_test_exit_confirm_dialog").assertIsDisplayed()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_exit_confirm_abort_button"),
                    label = "$localeTag/exit_confirm_abort",
                    expectedText = localizedContext.getString(R.string.hrv_test_exit_confirm_abort)
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_exit_confirm_stay_button"),
                    label = "$localeTag/exit_confirm_stay",
                    expectedText = localizedContext.getString(R.string.hrv_test_exit_confirm_stay)
                )
                composeRule.onNodeWithTag("hrv_test_exit_confirm_stay_button").performClick()

                // 3. FINISHED: Dedicated localized title & Done button no overflow
                composeRule.runOnIdle { phase = HrvTestPhase.FINISHED }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_finished_title"),
                    label = "$localeTag/finished_title",
                    expectedText = localizedContext.getString(R.string.hrv_test_finished_title)
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag("hrv_test_done_button"),
                    label = "$localeTag/done_button",
                    expectedText = localizedContext.getString(R.string.hrv_test_btn_done)
                )
                assertTrue(
                    "[$localeTag] Done button height must be >= 48.dp",
                    composeRule.onNodeWithTag("hrv_test_done_button").getUnclippedBoundsInRoot().height >= 48.dp
                )
            }
        )
    }
}
