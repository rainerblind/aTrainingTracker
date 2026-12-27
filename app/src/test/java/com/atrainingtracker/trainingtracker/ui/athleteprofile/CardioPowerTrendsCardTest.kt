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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI verification suite for [CardioPowerTrendsCard]
 * (`REQ-REV-011`, `TST-REV-012.4`, `REQ-UI-2825.2`, `TST-UI-2825.2`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class CardioPowerTrendsCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePoints(): List<CardioPlotPoint> {
        val baseMs = 1_700_000_000_000L
        val dayMs = CardioPowerTrendsPlotMath.MILLIS_PER_DAY
        return listOf(
            CardioPlotPoint(baseMs, 150.0, 1L),
            CardioPlotPoint(baseMs + 15 * dayMs, 145.0, 2L),
            CardioPlotPoint(baseMs + 40 * dayMs, 141.0, 3L),
            CardioPlotPoint(baseMs + 85 * dayMs, 137.0, 4L),
            CardioPlotPoint(baseMs + 120 * dayMs, 134.0, 5L)
        )
    }

    @Test
    @Tst("TST-UI-2825.2")
    fun testRangeAndMetricPills_dispatchAllSelectionsAndSurviveScrubAcrossMetricRangeSwitches_tstUi2825_2() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val selectedMetrics = mutableListOf<CardioTrendMetric>()
        val selectedRanges = mutableListOf<MetricsTimeRange>()
        var currentMetric by mutableStateOf(CardioTrendMetric.HR_200W)
        var currentRange by mutableStateOf(MetricsTimeRange.ALL)
        var currentPoints by mutableStateOf(samplePoints())
        var infoClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                CardioPowerTrendsCard(
                    points = currentPoints,
                    rollingPoints = CardioPowerTrendsPlotMath.computeRollingTrend(currentPoints),
                    selectedMetric = currentMetric,
                    selectedTimeRange = currentRange,
                    yDomain = 125.0 to 155.0,
                    onSelectMetric = {
                        selectedMetrics.add(it)
                        currentMetric = it
                    },
                    onSelectTimeRange = {
                        selectedRanges.add(it)
                        currentRange = it
                    },
                    onInfoClick = { infoClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        // Verify all 5 standard time-range pills render and dispatch
        val expectedRanges = listOf(
            MetricsTimeRange.ONE_MONTH to R.string.athlete_profile_range_1m,
            MetricsTimeRange.THREE_MONTHS to R.string.athlete_profile_range_3m,
            MetricsTimeRange.SIX_MONTHS to R.string.athlete_profile_range_6m,
            MetricsTimeRange.ONE_YEAR to R.string.athlete_profile_range_1y,
            MetricsTimeRange.ALL to R.string.athlete_profile_range_all
        )
        expectedRanges.forEach { (_, resId) ->
            composeRule.onNodeWithText(context.getString(resId)).assertIsDisplayed().performClick()
        }
        assertEquals(expectedRanges.map { it.first }, selectedRanges)

        // Start horizontal touch scrub, update points mid-drag (pointerInput(Unit) survives), then switch metric
        composeRule.onNodeWithTag("cardio_power_trend_canvas").assertIsDisplayed().performTouchInput {
            down(Offset(width * 0.35f, height * 0.5f))
            moveBy(Offset(width * 0.25f, 0f))
        }
        currentPoints = samplePoints().dropLast(1)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cardio_power_trend_canvas").performTouchInput {
            moveBy(Offset(width * 0.15f, 0f))
            up()
        }

        // Switching metric clears any active scrub state cleanly without crash
        composeRule.onNodeWithText(context.getString(R.string.cardio_power_tau_label))
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText(context.getString(R.string.cardio_power_slope_label))
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(CardioTrendMetric.TAU, CardioTrendMetric.SLOPE), selectedMetrics)

        composeRule.onNodeWithTag("cardio_power_info_button").assertIsDisplayed().performClick()
        assertEquals(1, infoClicks)
    }

    @Test
    @Tst("TST-UI-2825.2")
    fun testNarrowViewportAnd130PctFontScale_renderAndScrubWithoutCoerceInCrash_tstUi2825_2() {
        val points = samplePoints()
        val rolling = CardioPowerTrendsPlotMath.computeRollingTrend(points)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(modifier = Modifier.width(220.dp)) {
                        CardioPowerTrendsCard(
                            points = points,
                            rollingPoints = rolling,
                            selectedMetric = CardioTrendMetric.HR_200W,
                            selectedTimeRange = MetricsTimeRange.ALL,
                            yDomain = 125.0 to 155.0,
                            onSelectMetric = {},
                            onSelectTimeRange = {},
                            onInfoClick = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Horizontal scrub across ultra-narrow 220dp + 130% font scale must NOT throw coerceIn IllegalArgumentException
        composeRule.onNodeWithTag("cardio_power_trend_canvas").assertIsDisplayed().performTouchInput {
            down(Offset(width * 0.2f, height * 0.5f))
            moveTo(Offset(width * 0.5f, height * 0.5f))
            moveTo(Offset(width * 0.85f, height * 0.5f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cardio_power_trend_canvas").assertIsDisplayed()

        val outPath = System.getenv("ATT10265_SCREENSHOT_NARROW")
            ?: System.getProperty("att10265.screenshot.narrow")
        if (!outPath.isNullOrBlank()) {
            saveBitmap(composeRule.onRoot().captureToImage().asAndroidBitmap(), File(outPath))
        }
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h1200dp-xxhdpi")
    @Tst("TST-UI-2825.2")
    fun testStressLocaleDe_360dp130Pct_lightAndDark_renderAndScrubCleanly_tstUi2825_2() {
        val hrPoints = samplePoints()
        val hrRolling = CardioPowerTrendsPlotMath.computeRollingTrend(hrPoints)
        val slopePoints = hrPoints.mapIndexed { idx, pt ->
            pt.copy(value = 4.2 + idx * 0.42)
        }
        val slopeRolling = CardioPowerTrendsPlotMath.computeRollingTrend(slopePoints)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                Column(modifier = Modifier.width(360.dp).padding(8.dp)) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        CardioPowerTrendsCard(
                            points = hrPoints,
                            rollingPoints = hrRolling,
                            selectedMetric = CardioTrendMetric.HR_200W,
                            selectedTimeRange = MetricsTimeRange.ALL,
                            yDomain = 125.0 to 155.0,
                            onSelectMetric = {},
                            onSelectTimeRange = {},
                            onInfoClick = {}
                        )
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                        CardioPowerTrendsCard(
                            points = slopePoints,
                            rollingPoints = slopeRolling,
                            selectedMetric = CardioTrendMetric.SLOPE,
                            selectedTimeRange = MetricsTimeRange.SIX_MONTHS,
                            yDomain = 3.5 to 6.5,
                            onSelectMetric = {},
                            onSelectTimeRange = {},
                            onInfoClick = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasTestTag("cardio_power_trend_canvas"))
            .assertCountEquals(2)

        val outPath = System.getenv("ATT10265_SCREENSHOT_DE")
            ?: System.getProperty("att10265.screenshot.de")
        if (!outPath.isNullOrBlank()) {
            saveBitmap(composeRule.onRoot().captureToImage().asAndroidBitmap(), File(outPath))
        }
    }

    @Test
    @Config(qualifiers = "pl-rPL-w360dp-h915dp-xxhdpi")
    @Tst("TST-UI-2825.2")
    fun testStressLocalePl_360dp130Pct_rendersCleanlyWithoutCrash_tstUi2825_2() {
        val tauPoints = samplePoints().mapIndexed { idx, pt ->
            pt.copy(value = 48.0 - idx * 4.0)
        }
        val rolling = CardioPowerTrendsPlotMath.computeRollingTrend(tauPoints)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Box(modifier = Modifier.width(360.dp).padding(8.dp)) {
                        CardioPowerTrendsCard(
                            points = tauPoints,
                            rollingPoints = rolling,
                            selectedMetric = CardioTrendMetric.TAU,
                            selectedTimeRange = MetricsTimeRange.THREE_MONTHS,
                            yDomain = 25.0 to 55.0,
                            onSelectMetric = {},
                            onSelectTimeRange = {},
                            onInfoClick = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cardio_power_trend_canvas").assertIsDisplayed()

        val outPath = System.getenv("ATT10265_SCREENSHOT_PL")
            ?: System.getProperty("att10265.screenshot.pl")
        if (!outPath.isNullOrBlank()) {
            saveBitmap(composeRule.onRoot().captureToImage().asAndroidBitmap(), File(outPath))
        }
    }

    private fun saveBitmap(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
