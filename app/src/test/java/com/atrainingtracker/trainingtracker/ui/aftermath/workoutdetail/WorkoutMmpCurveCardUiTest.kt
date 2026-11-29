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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.physiology.MmpDensityCalculator
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.MmpPrReferenceWindowSelector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI and visual screenshot test suite for [WorkoutMmpCurveCard]
 * (`TST-REV-023.3`, `TST-REV-024.3`, `REQ-REV-023.2`, `REQ-REV-024`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w800dp-h600dp-xhdpi")
class WorkoutMmpCurveCardUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        SettingsDataStore.setInstanceForTesting(null)
    }

    private val breakthroughSnapshot = WorkoutMmpBenchmarkQueries.Snapshot(
        workoutId = 42L,
        sessionPeaks = mapOf(
            5 to 892.0,
            60 to 465.0,
            300 to 352.0,
            1200 to 308.0
        ),
        allTimePrExcludingCurrent = mapOf(
            5 to 860.0,
            60 to 485.0,
            300 to 340.0,
            1200 to 308.0
        ),
        rolling42DayPrExcludingCurrent = mapOf(
            5 to 810.0,
            60 to 450.0,
            300 to 325.0,
            1200 to 295.0
        )
    )

    private fun buildIntervalDensitySnapshot(): WorkoutMmpBenchmarkQueries.Snapshot {
        val samples = MutableList<Double?>(2700) { idx ->
            when {
                idx in 120..124 -> 892.0
                idx in 180..239 -> 465.0
                idx in 300..599 -> 352.0
                idx in 600..899 -> 155.0
                idx in 900..1199 -> 345.0
                idx in 1200..1499 -> 150.0
                idx in 1500..1799 -> 340.0
                idx in 1800..2099 -> 152.0
                idx in 2100..2399 -> 338.0
                idx % 45 < 5 -> 0.0
                else -> 195.0
            }
        }
        return breakthroughSnapshot.copy(
            densityGrid = MmpDensityCalculator.computeSingleWorkoutDensity(samples)
        )
    }

    @Test
    fun powerWorkoutCard_rendersPrBadgesTableAndTogglesReferenceMode() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = breakthroughSnapshot,
                        athleteWeightKg = 74.0,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CHART_CANVAS).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW).assertIsDisplayed()
        // Without a densityGrid, Density toggle stays hidden gracefully
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE).assertDoesNotExist()

        // Authentic PR breakthrough badges: +delta for beats, no +0 W for tied PR
        composeTestRule.onNodeWithText("5s PR +32 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("5m PR +12 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("20m PR").assertIsDisplayed()
        composeTestRule.onNodeWithText("20m PR +0 W").assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.prBadge("1m")).assertDoesNotExist()

        // 4-column summary table values & All-Time PR caption
        composeTestRule.onNodeWithText("892 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("465 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("352 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("308 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("96%").assertIsDisplayed()
        composeTestRule.onNodeWithText("% of All-Time PR").assertIsDisplayed()

        // Binary segmented toggle to 42-Day PR updates reference curve caption and percentage
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_ALL_TIME).assertIsSelected()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_42_DAYS)
            .assertIsNotSelected()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_42_DAYS).assertIsSelected()
        composeTestRule.onNodeWithText("% of 42-Day PR").assertIsDisplayed()
        composeTestRule.onNodeWithText("103%").assertIsDisplayed()
    }

    @Test
    fun densityHeatmapToggleAndInteractiveScrubReadout_workAndHideCleanly() {
        val densitySnapshot = buildIntervalDensitySnapshot()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = densitySnapshot,
                        athleteWeightKg = 74.0,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        // Density defaults ON when densityGrid is available
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE)
            .assertIsDisplayed()
            .assertIsSelected()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.LEGEND_MEDIAN).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.LEGEND_DENSITY).assertIsDisplayed()

        // Tapping the Canvas opens the interactive scrub readout with Max + Median + W/kg
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CHART_CANVAS).performTouchInput {
            click(Offset(width * 0.55f, height * 0.50f))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.SCRUB_READOUT).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag(WorkoutMmpCurveTestTags.SCRUB_READOUT)) and hasText("Max ", substring = true)
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag(WorkoutMmpCurveTestTags.SCRUB_READOUT)) and hasText("Median ", substring = true)
        ).assertIsDisplayed()

        // Toggling Density OFF hides Median/Density legend items and omits Median from readout
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE).assertIsNotSelected()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.LEGEND_MEDIAN).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.LEGEND_DENSITY).assertDoesNotExist()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag(WorkoutMmpCurveTestTags.SCRUB_READOUT)) and hasText("Max ", substring = true)
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag(WorkoutMmpCurveTestTags.SCRUB_READOUT)) and hasText("Median ", substring = true)
        ).assertDoesNotExist()

        // Dismiss button clears the scrub readout cleanly
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.SCRUB_DISMISS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.SCRUB_READOUT).assertDoesNotExist()
    }

    @Test
    fun controlledDensityToggle_dispatchesCallbackWithUpdatedState() {
        val densitySnapshot = buildIntervalDensitySnapshot()
        val controlledEvents = mutableListOf<Boolean>()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = densitySnapshot,
                        athleteWeightKg = 74.0,
                        showDensityHeatmap = true,
                        onShowDensityHeatmapChange = { controlledEvents.add(it) }
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE).performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(false), controlledEvents)
    }

    @Test
    fun settingsDataStore_persistsMmpDensityToggleWithDefaultTrue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dataStore = SettingsDataStore.getInstance(context)

        // Default must be ON (true)
        assertTrue(dataStore.mmpDensityHeatmapEnabledFlow.first())

        dataStore.setMmpDensityHeatmapEnabled(false)
        assertFalse(dataStore.mmpDensityHeatmapEnabledFlow.first())

        dataStore.setMmpDensityHeatmapEnabled(true)
        assertTrue(dataStore.mmpDensityHeatmapEnabledFlow.first())
    }

    @Test
    fun firstPowerWorkout_hidesBreakthroughBadgesAndOmitsWPerKgWithoutWeight() {
        val firstSnapshot = WorkoutMmpBenchmarkQueries.Snapshot(
            workoutId = 1L,
            sessionPeaks = mapOf(5 to 680.0, 60 to 380.0, 300 to 290.0)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = firstSnapshot,
                        athleteWeightKg = null,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW).assertDoesNotExist()
        composeTestRule.onNodeWithText("680 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("380 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("290 W").assertIsDisplayed()
        composeTestRule.onNodeWithText("First recorded power baseline").assertIsDisplayed()
        composeTestRule.onNodeWithText("W/kg", substring = true).assertDoesNotExist()
    }

    @Test
    fun nonPowerWorkout_hidesCardCompletely() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    Column {
                        WorkoutMmpCurveCard(snapshot = null, athleteWeightKg = 74.0)
                        WorkoutMmpCurveCard(
                            snapshot = WorkoutMmpBenchmarkQueries.Snapshot(workoutId = 99L),
                            athleteWeightKg = 74.0
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun renderLightDarkAndAmoledDensityPreview_capturesVisualVerificationArtifact() {
        val densitySnapshot = buildIntervalDensitySnapshot()
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(784.dp)
                    .padding(8.dp)
                    .testTag("mmp_density_preview_gallery"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(modifier = Modifier.weight(1f)) {
                        WorkoutMmpCurveCard(
                            snapshot = densitySnapshot,
                            athleteWeightKg = 74.0,
                            referenceMode = MmpReferenceMode.ALL_TIME,
                            showDensityHeatmap = true,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(modifier = Modifier.weight(1f)) {
                        WorkoutMmpCurveCard(
                            snapshot = densitySnapshot,
                            athleteWeightKg = 74.0,
                            referenceMode = MmpReferenceMode.ROLLING_42_DAYS,
                            showDensityHeatmap = true,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("mmp_density_preview_gallery")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(bitmap.width > 0 && bitmap.height > 0)

        val repoRoot = File(".").canonicalFile.let { cwd ->
            if (cwd.name == "app") cwd.parentFile else cwd
        }
        val outFile = File(repoRoot, "app/build/outputs/test_previews/ATT-9819_density_light_amoled_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h700dp-xhdpi")
    fun germanStressLocale_rendersDensityToggleLegendAndScrubReadoutCleanly() {
        val densitySnapshot = buildIntervalDensitySnapshot()
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface(modifier = Modifier.testTag("mmp_density_de_dark")) {
                    WorkoutMmpCurveCard(
                        snapshot = densitySnapshot,
                        athleteWeightKg = 74.0,
                        referenceMode = MmpReferenceMode.ALL_TIME,
                        showDensityHeatmap = true,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // "Dichte" appears in both the compact Density toggle pill and the Density legend item
        composeTestRule.onAllNodesWithText("Dichte").assertCountEquals(2)
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.DENSITY_TOGGLE).assertIsDisplayed().assertIsSelected()
        composeTestRule.onNodeWithText("Median (P50)").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.CHART_CANVAS).performTouchInput {
            click(Offset(width * 0.55f, height * 0.50f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.SCRUB_READOUT).assertIsDisplayed()

        val bitmap = composeTestRule.onNodeWithTag("mmp_density_de_dark")
            .captureToImage()
            .asAndroidBitmap()
        val repoRoot = File(".").canonicalFile.let { cwd ->
            if (cwd.name == "app") cwd.parentFile else cwd
        }
        val outFile = File(repoRoot, "app/build/outputs/test_previews/ATT-9819_density_de_dark_scrub_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("German Dark scrub preview PNG must exist", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    fun fourOptionRollingWindowSwitcher_andRule82AsyncHydration_TST_DAT_053_4() {
        val rollingSnapshot = breakthroughSnapshot.copy(
            rolling90DayPrExcludingCurrent = mapOf(5 to 825.0, 60 to 455.0, 300 to 332.0, 1200 to 298.0),
            rolling12MonthPrExcludingCurrent = mapOf(5 to 845.0, 60 to 470.0, 300 to 338.0, 1200 to 302.0)
        )
        var persistedDefault by mutableStateOf<MmpReferenceMode?>(null)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = rollingSnapshot,
                        athleteWeightKg = 74.0,
                        defaultReferenceMode = persistedDefault ?: MmpReferenceMode.ALL_TIME,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        // Frame 0 starts on All-Time before async DataStore hydration arrives
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_ALL_TIME).assertIsSelected()

        // Rule 82: async DataStore default arrives -> active mode follows without latching Frame 0
        composeTestRule.runOnIdle { persistedDefault = MmpReferenceMode.ROLLING_90_DAYS }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_90_DAYS).assertIsSelected()
        composeTestRule.onNodeWithText("% of 90-Day PR").assertIsDisplayed()

        // User explicitly selects 12-Month window -> local override takes precedence
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_12_MONTHS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.REF_SEGMENT_12_MONTHS).assertIsSelected()
        composeTestRule.onNodeWithText("% of 12-Month PR").assertIsDisplayed()
    }

    @Test
    fun excludeFromPrsToggleAndBanner_suppressesPrBadgesAndDispatchesCallback_TST_DAT_053_2() {
        val toggleEvents = mutableListOf<Boolean>()
        var excludedState by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    WorkoutMmpCurveCard(
                        snapshot = breakthroughSnapshot.copy(isExcludedFromPrs = excludedState),
                        athleteWeightKg = 74.0,
                        onExcludedFromPrsChange = { newVal ->
                            toggleEvents.add(newVal)
                            excludedState = newVal
                        },
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.EXCLUDED_BANNER).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.EXCLUDE_FROM_PRS_TOGGLE)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(true), toggleEvents)
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.EXCLUDED_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutMmpCurveTestTags.BREAKTHROUGH_ROW).assertDoesNotExist()
    }

    private fun assertSegmentGroupSingleLine(
        tags: List<String>,
        groupLabel: String,
        containerBounds: androidx.compose.ui.unit.DpRect
    ) {
        val nodes = tags.map { tag ->
            StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                node = composeTestRule.onNodeWithTag(tag),
                label = "$groupLabel/$tag",
                containerBounds = containerBounds
            )
        }
        StressLocaleComposeTestHelper.assertNodesUniformSingleLineHeight(
            nodes = nodes,
            label = groupLabel
        )
    }

    @Test
    fun stressLocales_workoutMmpCurveCardAndLiveWindowSelector_zeroOverflowAt360dpAnd130Pct_TST_DAT_053() {
        val baseContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val rollingSnapshot = breakthroughSnapshot.copy(
            rolling90DayPrExcludingCurrent = mapOf(5 to 825.0, 60 to 455.0, 300 to 332.0, 1200 to 298.0),
            rolling12MonthPrExcludingCurrent = mapOf(5 to 845.0, 60 to 470.0, 300 to 338.0, 1200 to 302.0)
        )

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = baseContext,
            locales = listOf("de", "pl", "es", "fr"),
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(modifier = Modifier.testTag("att9817_stress_container")) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            WorkoutMmpCurveCard(
                                snapshot = rollingSnapshot,
                                athleteWeightKg = 74.0,
                                onExcludedFromPrsChange = {}
                            )
                            MmpPrReferenceWindowSelector(
                                selectedWindow = MmpPrReferenceWindow.LAST_90_DAYS,
                                onSelectWindow = {}
                            )
                        }
                    }
                }
            },
            verify = { localeTag, _ ->
                val containerBounds = composeTestRule
                    .onNodeWithTag("att9817_stress_container")
                    .getUnclippedBoundsInRoot()

                assertSegmentGroupSingleLine(
                    tags = listOf(
                        WorkoutMmpCurveTestTags.REF_SEGMENT_42_DAYS,
                        WorkoutMmpCurveTestTags.REF_SEGMENT_90_DAYS,
                        WorkoutMmpCurveTestTags.REF_SEGMENT_12_MONTHS,
                        WorkoutMmpCurveTestTags.REF_SEGMENT_ALL_TIME
                    ),
                    groupLabel = "WorkoutMmpCurveCard[$localeTag]",
                    containerBounds = containerBounds
                )
                assertSegmentGroupSingleLine(
                    tags = MmpPrReferenceWindow.entries.map { "config_mmp_pr_window_${it.name}" },
                    groupLabel = "MmpPrReferenceWindowSelector[$localeTag]",
                    containerBounds = containerBounds
                )
            }
        )
    }
}
