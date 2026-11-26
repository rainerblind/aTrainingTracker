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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.database.WorkoutMmpBenchmarkQueries
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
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
 * (`TST-REV-023.3`, `REQ-REV-023.2`, `REQ-REV-023.3`, `Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w800dp-h600dp-xhdpi")
class WorkoutMmpCurveCardUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
    fun renderLightAndDarkPreview_capturesVisualVerificationArtifact() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(784.dp)
                    .padding(8.dp)
                    .testTag("mmp_preview_gallery"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(modifier = Modifier.weight(1f)) {
                        WorkoutMmpCurveCard(
                            snapshot = breakthroughSnapshot,
                            athleteWeightKg = 74.0,
                            referenceMode = MmpReferenceMode.ALL_TIME,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                    Surface(modifier = Modifier.weight(1f)) {
                        WorkoutMmpCurveCard(
                            snapshot = breakthroughSnapshot,
                            athleteWeightKg = 74.0,
                            referenceMode = MmpReferenceMode.ROLLING_42_DAYS,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("mmp_preview_gallery")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(bitmap.width > 0 && bitmap.height > 0)

        val repoRoot = File(".").canonicalFile.let { cwd ->
            if (cwd.name == "app") cwd.parentFile else cwd
        }
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9722_workout_mmp_card_preview.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Preview PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }
}
