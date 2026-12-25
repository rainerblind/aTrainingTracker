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

package com.atrainingtracker.trainingtracker.ui.settings.autopause

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests for [AutoPauseTabsScreen] verifying:
 * 1. Direct rendering of all 3 calibration sliders when Auto-Pause is enabled (no nested accordion).
 * 2. Hidden sliders when Auto-Pause is disabled.
 * 3. Preserved global "Start in Auto-Paused" card above the 3-sport tab row.
 * 4. Aligned 3-sport tab row (`edgePadding = 0.dp`, zero `52.dp` left dead space) with single-line
 *    non-wrapping labels across narrow `360.dp` stress locales (`de`, `pl`, `es`, `fr`, `ja`).
 * (`REQ-SET-080.2`, `REQ-SET-080.6`, `TST-SET-080.7`, `ATT-10539`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-xhdpi")
class AutoPauseTabsScreenUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var previousLocale: Locale

    @Before
    fun setUp() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Locale.setDefault(previousLocale)
    }

    private fun createViewModel(config: TuningConfig): AutoPauseViewModel {
        val flow = MutableStateFlow(config)
        val mockDataStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigStateFlow } returns flow
        }
        return AutoPauseViewModel(app, mockDataStore)
    }

    @Test
    fun enabledSportTab_rendersThreeSlidersDirectlyWithoutAccordion_andKeepsGlobalCardAboveTabs() {
        val viewModel = createViewModel(
            TuningConfig(
                startInAutoPauseEnabled = false,
                autoPauseBikeEnabled = true,
                autoPauseBikeSpeedThreshold = 4,
                autoPauseBikeDebounceSec = 2,
                autoPauseBikeResumeDebounceSec = 2
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AutoPauseTabsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Global card stays visible above the 3-sport tab row
        val globalCardBounds = composeTestRule
            .onNodeWithTag("auto_pause_global_start_card")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val tabRowBounds = composeTestRule
            .onNodeWithTag("auto_pause_sport_tab_row")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Global 'Start in Auto-Paused' card (${globalCardBounds.bottom}) must sit above sport tab row (${tabRowBounds.top})",
            globalCardBounds.bottom <= tabRowBounds.top + 1.dp
        )

        // All 3 calibration sliders are immediately visible without tapping an accordion
        composeTestRule.onNodeWithTag("auto_pause_speed_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_pause_debounce_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_pause_resume_debounce_slider").assertIsDisplayed()

        composeTestRule.onNodeWithText(app.getString(R.string.tuning_auto_pause_speed_threshold_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.tuning_auto_pause_debounce_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(app.getString(R.string.tuning_auto_pause_resume_debounce_title))
            .assertIsDisplayed()
    }

    @Test
    fun sportTabContent_omitsRedundantTopSubtitle_andStartsCardCleanlyBelowTabRow() {
        val viewModel = createViewModel(
            TuningConfig(
                startInAutoPauseEnabled = false,
                autoPauseBikeEnabled = true,
                autoPauseRunEnabled = true,
                autoPauseOtherEnabled = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AutoPauseTabsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val tabRowBounds = composeTestRule
            .onNodeWithTag("auto_pause_sport_tab_row")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val bikeCardBounds = composeTestRule
            .onNodeWithTag("auto_pause_sport_card_BIKE")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        val topGap = bikeCardBounds.top - tabRowBounds.bottom
        assertTrue(
            "Bike card must start cleanly 16.dp below tab row without redundant subtitle (actual gap: $topGap)",
            topGap >= 14.dp && topGap <= 18.dp
        )

        composeTestRule
            .onNodeWithText("Automatically pause recording when stationary")
            .assertDoesNotExist()
        composeTestRule
            .onNodeWithText("Aufzeichnung bei Stillstand automatisch pausieren")
            .assertDoesNotExist()

        composeTestRule.onNodeWithTag("auto_pause_sport_tab_RUN").performClick()
        composeTestRule.waitForIdle()
        val runCardBounds = composeTestRule
            .onNodeWithTag("auto_pause_sport_card_RUN")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val runTopGap = runCardBounds.top - tabRowBounds.bottom
        assertTrue(
            "Running card must start cleanly 16.dp below tab row without redundant subtitle (actual gap: $runTopGap)",
            runTopGap >= 14.dp && runTopGap <= 18.dp
        )

        composeTestRule.onNodeWithTag("auto_pause_sport_tab_UNKNOWN").performClick()
        composeTestRule.waitForIdle()
        val otherCardBounds = composeTestRule
            .onNodeWithTag("auto_pause_sport_card_UNKNOWN")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val otherTopGap = otherCardBounds.top - tabRowBounds.bottom
        assertTrue(
            "Other Sports card must start cleanly 16.dp below tab row without redundant subtitle (actual gap: $otherTopGap)",
            otherTopGap >= 14.dp && otherTopGap <= 18.dp
        )
    }

    @Test
    fun disabledSportTab_hidesAllThreeSlidersAndShowsOnlyEnableToggle() {
        val viewModel = createViewModel(
            TuningConfig(
                autoPauseBikeEnabled = false,
                autoPauseRunEnabled = false,
                autoPauseOtherEnabled = false
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AutoPauseTabsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(app.getString(R.string.tuning_auto_pause_enable_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_pause_speed_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("auto_pause_debounce_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("auto_pause_resume_debounce_slider").assertDoesNotExist()
    }

    @Test
    fun switchingSportTabs_reflectsPerSportDirectSliderVisibility() {
        val viewModel = createViewModel(
            TuningConfig(
                autoPauseBikeEnabled = true,
                autoPauseRunEnabled = false,
                autoPauseOtherEnabled = true
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AutoPauseTabsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Bike tab: enabled -> sliders directly visible
        composeTestRule.onNodeWithTag("auto_pause_speed_slider").assertIsDisplayed()

        // Switch to Running tab: disabled -> sliders hidden
        composeTestRule.onNodeWithTag("auto_pause_sport_tab_RUN").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_pause_speed_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("auto_pause_debounce_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("auto_pause_resume_debounce_slider").assertDoesNotExist()

        // Switch to Other Sports tab: enabled -> all 3 sliders directly visible
        composeTestRule.onNodeWithTag("auto_pause_sport_tab_UNKNOWN").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_pause_speed_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_pause_debounce_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_pause_resume_debounce_slider").assertIsDisplayed()
    }

    @Test
    fun sportTabRow_eliminatesLeftGapAndRendersSingleLineAcrossNarrowStressLocales() {
        val viewModel = createViewModel(TuningConfig(autoPauseBikeEnabled = true))

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = app,
            locales = listOf("de", "pl", "es", "fr", "ja"),
            widthDp = 360.dp,
            fontScale = 1.0f,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    AutoPauseTabsScreen(viewModel = viewModel)
                }
            },
            verify = { localeTag, localizedContext ->
                val tabRowBounds = composeTestRule
                    .onNodeWithTag("auto_pause_sport_tab_row")
                    .getUnclippedBoundsInRoot()
                val bikeTabNode = composeTestRule.onNodeWithTag("auto_pause_sport_tab_BIKE")
                val bikeBounds = bikeTabNode.getUnclippedBoundsInRoot()

                // edgePadding = 0.dp eliminates Material 3's default 52.dp start gap
                assertTrue(
                    "[$localeTag] Leftmost tab must align flush at left edge (no 52.dp gap), was left=${bikeBounds.left} vs rowLeft=${tabRowBounds.left}",
                    bikeBounds.left - tabRowBounds.left <= 2.dp
                )

                val tabChecks = listOf(
                    "auto_pause_sport_tab_BIKE" to localizedContext.getString(R.string.tuning_auto_pause_bike_title),
                    "auto_pause_sport_tab_RUN" to localizedContext.getString(R.string.tuning_auto_pause_run_title),
                    "auto_pause_sport_tab_UNKNOWN" to localizedContext.getString(R.string.tuning_auto_pause_other_title)
                )
                val tabNodes = tabChecks.map { (tag, expectedTitle) ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeTestRule.onNodeWithTag(tag),
                        label = "$localeTag:$tag",
                        expectedText = expectedTitle
                    )
                }
                StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
                    nodes = tabNodes,
                    label = "$localeTag:sport_tabs"
                )
            }
        )
    }

    @Test
    fun sportTabRow_rendersSingleLineAt130PercentFontScaleAcrossStressLocales() {
        val viewModel = createViewModel(TuningConfig(autoPauseBikeEnabled = true))

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = app,
            locales = listOf("de", "pl", "ja"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false) {
                    AutoPauseTabsScreen(viewModel = viewModel)
                }
            },
            verify = { localeTag, localizedContext ->
                val tabRowBounds = composeTestRule
                    .onNodeWithTag("auto_pause_sport_tab_row")
                    .getUnclippedBoundsInRoot()
                val bikeBounds = composeTestRule
                    .onNodeWithTag("auto_pause_sport_tab_BIKE")
                    .getUnclippedBoundsInRoot()
                assertTrue(
                    "[$localeTag@1.3x] Leftmost tab must align flush at left edge (no 52.dp gap)",
                    bikeBounds.left - tabRowBounds.left <= 2.dp
                )

                val tabChecks = listOf(
                    "auto_pause_sport_tab_BIKE" to localizedContext.getString(R.string.tuning_auto_pause_bike_title),
                    "auto_pause_sport_tab_RUN" to localizedContext.getString(R.string.tuning_auto_pause_run_title),
                    "auto_pause_sport_tab_UNKNOWN" to localizedContext.getString(R.string.tuning_auto_pause_other_title)
                )
                tabChecks.forEach { (tag, expectedTitle) ->
                    StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                        node = composeTestRule.onNodeWithTag(tag),
                        label = "$localeTag@1.3x:$tag",
                        expectedText = expectedTitle
                    )
                }
            }
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun captureVisualEvidenceScreenshots_lightDarkEnabledDisabledDeStress() {
        val scenarios = listOf(
            ScreenshotScenario("de", darkTheme = false, bikeEnabled = true, fileName = "ATT-10632_de_light_enabled.png"),
            ScreenshotScenario("de", darkTheme = true, bikeEnabled = true, fileName = "ATT-10632_de_dark_enabled.png"),
            ScreenshotScenario("de", darkTheme = false, bikeEnabled = false, fileName = "ATT-10632_de_light_disabled.png"),
            ScreenshotScenario("en", darkTheme = false, bikeEnabled = true, fileName = "ATT-10632_en_light_enabled.png")
        )

        var activeIndex = androidx.compose.runtime.mutableStateOf(0)
        val configFlow = MutableStateFlow(
            TuningConfig(
                startInAutoPauseEnabled = false,
                autoPauseBikeEnabled = true,
                autoPauseBikeSpeedThreshold = 4,
                autoPauseBikeDebounceSec = 2,
                autoPauseBikeResumeDebounceSec = 2
            )
        )
        val mockDataStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigStateFlow } returns configFlow
        }
        val viewModel = AutoPauseViewModel(app, mockDataStore)

        composeTestRule.setContent {
            val scenario = scenarios[activeIndex.value]
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                baseContext = app,
                languageTag = scenario.localeTag,
                fontScale = 1.0f
            )
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f)
            ) {
                ATrainingTrackerTheme(darkTheme = scenario.darkTheme) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .height(780.dp)
                            .testTag("auto_pause_capture_root")
                    ) {
                        AutoPauseTabsScreen(viewModel = viewModel)
                    }
                }
            }
        }

        scenarios.forEachIndexed { index, scenario ->
            composeTestRule.runOnIdle {
                configFlow.value = TuningConfig(
                    startInAutoPauseEnabled = false,
                    autoPauseBikeEnabled = scenario.bikeEnabled,
                    autoPauseBikeSpeedThreshold = 4,
                    autoPauseBikeDebounceSec = 2,
                    autoPauseBikeResumeDebounceSec = 2
                )
                activeIndex.value = index
            }
            composeTestRule.waitForIdle()

            val bitmap = composeTestRule
                .onNodeWithTag("auto_pause_capture_root")
                .captureToImage()
                .asAndroidBitmap()
            val outFile = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bitmap,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10632/screenshots/${scenario.fileName}"
            )
            assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
            assertTrue("Screenshot must be non-empty", outFile.length() > 0L)
        }
    }

    @Test
    @Tst("TST-SET-157.3")
    fun resetButton_showsConfirmationDialog_cancelPreservesAndConfirmResetsActiveSport_tstSet157_3() {
        val configFlow = MutableStateFlow(TuningConfig(autoPauseBikeEnabled = true, autoPauseBikeSpeedThreshold = 5))
        val mockDataStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigStateFlow } returns configFlow
        }
        val viewModel = AutoPauseViewModel(app, mockDataStore)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                AutoPauseTabsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val resetDesc = app.getString(R.string.reset_to_defaults)
        val dialogTitle = app.getString(R.string.auto_pause_reset_defaults_dialog_title)

        // Tap Reset -> confirmation dialog appears, zero resets executed
        composeTestRule.onNodeWithContentDescription(resetDesc).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertIsDisplayed()
        coVerify(exactly = 0) { mockDataStore.resetAutoPausePreferences(any()) }

        // Tap Cancel -> dialog closes with zero resets
        composeTestRule.onNodeWithTag("factory_reset_cancel_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(dialogTitle).assertDoesNotExist()
        coVerify(exactly = 0) { mockDataStore.resetAutoPausePreferences(any()) }

        // Tap Reset -> Confirm -> active sport (BIKE) resets
        composeTestRule.onNodeWithContentDescription(resetDesc).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("factory_reset_confirm_button").performClick()
        composeTestRule.waitForIdle()
        coVerify(exactly = 1) { mockDataStore.resetAutoPausePreferences(com.atrainingtracker.banalservice.BSportType.BIKE) }
    }

    private data class ScreenshotScenario(
        val localeTag: String,
        val darkTheme: Boolean,
        val bikeEnabled: Boolean,
        val fileName: String
    )
}
