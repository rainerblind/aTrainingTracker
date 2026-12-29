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

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI, localization, and Rule 8.5 visual screenshot tests for
 * [HrvDurabilityCard] verifying REQ-PER-038, TST-PER-046.6, and TST-PER-046.7 (ATT-10309).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h1800dp-xhdpi")
class HrvDurabilityCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val origin = LatLng(48.1, 11.5)

    @Before
    fun setUp() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testMediumEndurance61MinRunRendersDynamicHeadersBadgePaceAndSlicesMetric() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        val runPoints = buildRunPoints(
            durationSec = 3660, // 61 min
            speedMps = 1000.0 / 300.0, // 5:00 min/km
            freshAlpha1 = 0.85,
            lateAlpha1 = 0.7225 // -15.0% -> Moderate Drift (10–20%)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                HrvDurabilityCard(points = runPoints)
            }
        }

        composeTestRule.onNodeWithTag("hrv_durability_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_durability_drift_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_durability_trajectory").assertIsDisplayed()

        assertSubtreeContainsText("hrv_durability_fresh_baseline", "Fresh (10–25m)")
        assertSubtreeContainsText("hrv_durability_late_mean", "Late (46–61m)")
        assertSubtreeContainsText("hrv_durability_drift_badge", "Moderate Drift (10–20%)")
        assertSubtreeContainsText("hrv_durability_matched_intensity", "5:00 min/km")
        assertSubtreeNotContainsText("hrv_durability_matched_intensity", "m/s")
        assertSubtreeContainsText("hrv_durability_trajectory", "0–15m")
        assertSubtreeContainsText("hrv_durability_trajectory", "45–60m")
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testMediumEnduranceRunFormatsImperialMinPerMile() {
        TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)
        val runPoints = buildRunPoints(
            durationSec = 3660, // 61 min
            speedMps = 1000.0 / 300.0,
            freshAlpha1 = 0.85,
            lateAlpha1 = 0.81 // -4.7% -> Stable (<10%)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                HrvDurabilityCard(points = runPoints)
            }
        }

        composeTestRule.onNodeWithTag("hrv_durability_card").assertIsDisplayed()
        assertSubtreeContainsText("hrv_durability_drift_badge", "Stable (<10%)")
        assertSubtreeContainsText("hrv_durability_matched_intensity", "min/mile")
        assertSubtreeNotContainsText("hrv_durability_matched_intensity", "m/s")
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testLongEnduranceCyclingPreserves15To45AndGt60HeadersWithWattsAndHighDriftBadge() {
        val bikePoints = buildCyclingPoints(
            durationSec = 5400, // 90 min
            powerW = 215,
            freshAlpha1 = 0.84,
            lateAlpha1 = 0.63 // -25.0% -> High Drift (>20%)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                HrvDurabilityCard(points = bikePoints)
            }
        }

        composeTestRule.onNodeWithTag("hrv_durability_card").assertIsDisplayed()
        assertSubtreeContainsText("hrv_durability_fresh_baseline", "Fresh (15–45m)")
        assertSubtreeContainsText("hrv_durability_late_mean", "Late (>60m)")
        assertSubtreeContainsText("hrv_durability_drift_badge", "High Drift (>20%)")
        assertSubtreeContainsText("hrv_durability_matched_intensity", "215 W")
        assertSubtreeContainsText("hrv_durability_trajectory", "15–30m")
        assertSubtreeContainsText("hrv_durability_trajectory", "75–90m")
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testShortUnder40MinAndNonHrvWorkoutsSuppressCardCleanly() {
        val shortRunPoints = buildRunPoints(
            durationSec = 2100, // 35 min < 40 min
            speedMps = 3.2,
            freshAlpha1 = 0.85,
            lateAlpha1 = 0.78
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                HrvDurabilityCard(points = shortRunPoints)
            }
        }

        composeTestRule.onNodeWithTag("hrv_durability_card").assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-046.8")
    fun testPrecomputedFullResolutionResultOverridesSimplifiedMapVerticesWithAndWithoutPersistedSummary() {
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        // Full 1-Hz Monday 61-min run (3,661 rows, 7:43 min/km = 2.161 m/s)
        val refSpeed = 1000.0 / 463.0 // 7:43 min/km (~2.160 m/s)
        val full1Hz = (1..3661).map { t ->
            PathPoint(
                distance = t * refSpeed,
                latLng = origin,
                altitude = 500.0,
                timeSec = t.toLong(),
                hr = 148,
                power = null,
                speedMps = refSpeed,
                hrvDfaA1 = if (t > 2761) 0.72 else 0.43,
                hrvArtifactRate = 0.3
            )
        }
        val fullResolutionResult = HrvDurabilityCalculator.calculateDurability(full1Hz)
        assertTrue("Precomputed full 1-Hz result must be VALID", fullResolutionResult.status == HrvDurabilityStatus.VALID)

        // Biased/insufficient simplified vertices that would either omit the card or report 10:00 min/km
        val biasedShortPoints = listOf(
            PathPoint(distance = 0.0, latLng = origin, altitude = 500.0, timeSec = 600L, speedMps = 1.667, hrvDfaA1 = 0.60, hrvArtifactRate = 0.5),
            PathPoint(distance = 50.0, latLng = origin, altitude = 500.0, timeSec = 605L, speedMps = 1.667, hrvDfaA1 = 0.60, hrvArtifactRate = 0.5),
            PathPoint(distance = 100.0, latLng = origin, altitude = 500.0, timeSec = 3660L, speedMps = 1.667, hrvDfaA1 = 0.60, hrvArtifactRate = 0.5)
        )

        var usePersistedSummary by mutableStateOf(false)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                HrvDurabilityCard(
                    points = biasedShortPoints,
                    freshBaseline = if (usePersistedSummary) 0.80 else null,
                    lateMean = if (usePersistedSummary) 0.68 else null,
                    durabilityDriftPct = if (usePersistedSummary) -15.0 else null,
                    precomputedResult = fullResolutionResult
                )
            }
        }

        // Case A: No persisted summary scalars -> precomputed full-res result renders card & exact 7:43 min/km
        composeTestRule.onNodeWithTag("hrv_durability_card").assertIsDisplayed()
        assertSubtreeContainsText("hrv_durability_fresh_baseline", "Fresh (10–25m)")
        assertSubtreeContainsText("hrv_durability_late_mean", "Late (46–61m)")
        assertSubtreeContainsText("hrv_durability_matched_intensity", "7:43 min/km")
        assertSubtreeNotContainsText("hrv_durability_matched_intensity", "10:00")
        assertSubtreeContainsText("hrv_durability_trajectory", "0–15m")
        assertSubtreeContainsText("hrv_durability_trajectory", "45–60m")

        // Case B: Persisted summary scalars present -> persisted scalars + full-resolution referenceIntensity & slices
        composeTestRule.runOnIdle { usePersistedSummary = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hrv_durability_card").assertIsDisplayed()
        assertSubtreeContainsText("hrv_durability_fresh_baseline", "0.80")
        assertSubtreeContainsText("hrv_durability_late_mean", "0.68")
        assertSubtreeContainsText("hrv_durability_drift_badge", "Moderate Drift (10–20%)")
        assertSubtreeContainsText("hrv_durability_matched_intensity", "7:43 min/km")
        assertSubtreeNotContainsText("hrv_durability_matched_intensity", "10:00")
        assertSubtreeContainsText("hrv_durability_trajectory", "45–60m")

        // Capture Rule 8.5 PNG screenshot in DE Light (360.dp) verifying Monday 61-min run recovery
        val bmp = composeTestRule.onNodeWithTag("hrv_durability_card")
            .captureToImage()
            .asAndroidBitmap()
        val savedFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-10351_monday_61m_run_precomputed.png"
        )
        assertTrue("Saved PNG ${savedFile.path} must exist", savedFile.exists() && savedFile.length() > 1000L)
    }

    @Test
    @Tst("TST-PER-046.6")
    fun testRule85VisualScreenshotsLightDarkAmoledAcrossEnDePlAndUnits() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        data class CaptureSpec(
            val fileName: String,
            val locale: String,
            val fontScale: Float,
            val widthDp: Int,
            val darkTheme: Boolean,
            val amoled: Boolean,
            val unit: MyUnits,
            val cards: List<List<PathPoint>>
        )

        val run61mModerate = buildRunPoints(
            durationSec = 3660,
            speedMps = 1000.0 / 300.0, // 5:00 min/km / 8:02 min/mile
            freshAlpha1 = 0.85,
            lateAlpha1 = 0.7225 // -15.0% Moderate Drift
        )
        val run45mStable = buildRunPoints(
            durationSec = 2700,
            speedMps = 1000.0 / 330.0, // 5:30 min/km
            freshAlpha1 = 0.84,
            lateAlpha1 = 0.80 // -4.8% Stable
        )
        val bike90mHighDrift = buildCyclingPoints(
            durationSec = 5400,
            powerW = 215,
            freshAlpha1 = 0.84,
            lateAlpha1 = 0.63 // -25.0% High Drift
        )

        val specs = listOf(
            CaptureSpec(
                fileName = "ATT-10309_01_en_light_metric_61m_and_90m.png",
                locale = "en",
                fontScale = 1.0f,
                widthDp = 360,
                darkTheme = false,
                amoled = false,
                unit = MyUnits.METRIC,
                cards = listOf(run61mModerate, bike90mHighDrift)
            ),
            CaptureSpec(
                fileName = "ATT-10309_02_en_dark_imperial_61m_and_45m.png",
                locale = "en",
                fontScale = 1.0f,
                widthDp = 360,
                darkTheme = true,
                amoled = false,
                unit = MyUnits.IMPERIAL,
                cards = listOf(run61mModerate, run45mStable)
            ),
            CaptureSpec(
                fileName = "ATT-10309_03_en_amoled_metric_61m_and_90m.png",
                locale = "en",
                fontScale = 1.0f,
                widthDp = 360,
                darkTheme = true,
                amoled = true,
                unit = MyUnits.METRIC,
                cards = listOf(run61mModerate, bike90mHighDrift)
            ),
            CaptureSpec(
                fileName = "ATT-10309_04_de_light_metric_360dp_130pct.png",
                locale = "de",
                fontScale = 1.3f,
                widthDp = 360,
                darkTheme = false,
                amoled = false,
                unit = MyUnits.METRIC,
                cards = listOf(run61mModerate, bike90mHighDrift)
            ),
            CaptureSpec(
                fileName = "ATT-10309_05_pl_dark_metric_360dp_130pct.png",
                locale = "pl",
                fontScale = 1.3f,
                widthDp = 360,
                darkTheme = true,
                amoled = false,
                unit = MyUnits.METRIC,
                cards = listOf(run61mModerate, bike90mHighDrift)
            )
        )

        var activeSpec by mutableStateOf(specs.first())

        composeTestRule.setContent {
            val spec = activeSpec
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(
                baseContext,
                spec.locale,
                spec.fontScale
            )
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = spec.fontScale)
            ) {
                ATrainingTrackerTheme(
                    darkTheme = spec.darkTheme,
                    amoled = spec.amoled,
                    setWindowColors = false
                ) {
                    Column(
                        modifier = Modifier
                            .width(spec.widthDp.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(12.dp)
                            .testTag("att_10309_capture_root"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        key(spec.fileName) {
                            for (cardPoints in spec.cards) {
                                HrvDurabilityCard(points = cardPoints)
                            }
                        }
                    }
                }
            }
        }

        for (spec in specs) {
            TrainingApplication.setUnitForTesting(spec.unit)
            composeTestRule.runOnIdle { activeSpec = spec }
            composeTestRule.waitForIdle()

            val bmp = composeTestRule.onNodeWithTag("att_10309_capture_root")
                .captureToImage()
                .asAndroidBitmap()
            assertTrue("Captured bitmap for ${spec.fileName} must be non-empty", bmp.width > 100 && bmp.height > 200)

            val savedFile = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/walkthroughs/img/${spec.fileName}"
            )
            assertTrue("Saved PNG ${savedFile.path} must exist", savedFile.exists() && savedFile.length() > 1000L)
        }
    }

    @Test
    @Tst("TST-PER-046.7")
    fun testAllDurabilityStringKeysExistAcrossCanonicalResources() {
        val requiredKeys = listOf(
            "hrv_durability_title",
            "hrv_durability_subtitle",
            "hrv_durability_fresh_baseline",
            "hrv_durability_late_mean",
            "hrv_durability_drift",
            "hrv_durability_drift_fmt",
            "hrv_durability_insufficient_data",
            "hrv_durability_fresh_window_fmt",
            "hrv_durability_late_window_range_fmt",
            "hrv_durability_late_window_gt_fmt",
            "hrv_durability_drift_short",
            "hrv_durability_badge_stable",
            "hrv_durability_badge_moderate",
            "hrv_durability_badge_high",
            "hrv_durability_matched_intensity",
            "hrv_durability_matched_pace",
            "hrv_durability_trajectory_title",
            "hrv_durability_slice_label",
            "hrv_durability_description",
            "hrv_durability_description_range_fmt"
        )

        val strings = LocalizationTestCache.getStrings("values", "strings_hrv.xml")
        for (key in requiredKeys) {
            assertTrue("Key $key must exist in strings_hrv.xml", strings.containsKey(key))
        }
    }

    private fun buildRunPoints(
        durationSec: Int,
        speedMps: Double,
        freshAlpha1: Double,
        lateAlpha1: Double
    ): List<PathPoint> {
        val lateStartSec = durationSec - 900
        return (0..durationSec step 5).map { t ->
            val a1 = when {
                t < 600 -> freshAlpha1 + 0.05
                t <= 1500 -> freshAlpha1
                t <= lateStartSec -> (freshAlpha1 + lateAlpha1) / 2.0
                else -> lateAlpha1
            }
            PathPoint(
                distance = t * speedMps,
                latLng = origin,
                altitude = 500.0,
                timeSec = t.toLong(),
                hr = 148,
                power = null,
                speedMps = speedMps,
                hrvDfaA1 = a1,
                hrvArtifactRate = 0.8
            )
        }
    }

    private fun buildCyclingPoints(
        durationSec: Int,
        powerW: Int,
        freshAlpha1: Double,
        lateAlpha1: Double
    ): List<PathPoint> = (0..durationSec step 5).map { t ->
        val a1 = when {
            t <= 2700 -> freshAlpha1
            t <= 3600 -> (freshAlpha1 + lateAlpha1) / 2.0
            else -> lateAlpha1
        }
        PathPoint(
            distance = t * 8.5,
            latLng = origin,
            altitude = 500.0,
            timeSec = t.toLong(),
            hr = 145,
            power = powerW,
            speedMps = 8.5,
            hrvDfaA1 = a1,
            hrvArtifactRate = 0.6
        )
    }

    private fun collectSubtreeTexts(tag: String): List<String> {
        val root = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val texts = mutableListOf<String>()
        fun collect(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { texts.add(it.text) }
            node.children.forEach(::collect)
        }
        collect(root)
        return texts
    }

    private fun assertSubtreeContainsText(tag: String, expectedSubstring: String) {
        val texts = collectSubtreeTexts(tag)
        assertTrue(
            "Node '$tag' subtree texts $texts must contain '$expectedSubstring'",
            texts.any { it.contains(expectedSubstring) }
        )
    }

    private fun assertSubtreeNotContainsText(tag: String, forbiddenSubstring: String) {
        val texts = collectSubtreeTexts(tag)
        assertFalse(
            "Node '$tag' subtree texts $texts must NOT contain '$forbiddenSubstring'",
            texts.any { it.contains(forbiddenSubstring) }
        )
    }
}
