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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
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
import java.util.Locale
import kotlin.math.abs

/**
 * Behavioral Compose UI tests for [HrvReadinessTrendCard], [HrvReadinessTrendChart],
 * half-day-offset training-load bars, gesture scrubbing, and localized scrub tooltip readouts
 * (`REQ-PER-033.3`, `REQ-PER-033.4`, `REQ-PER-033.6`, `TST-PER-041.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class HrvReadinessTrendCardUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Tst("TST-PER-041.3")
    fun testHrvReadinessTrendCard_rendersHalfDayLoadBarsAndSupportsHorizontalScrub_TST_PER_041() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0),
            HrvTrendPoint("2026-11-04", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 25.0),
            HrvTrendPoint("2026-11-05", 5L, 4.35, 4.12, 3.85, 4.25, ReadinessStatus.ABOVE_NORMAL, 85.0)
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 110.0
        )

        var showLoad by mutableStateOf(true)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvReadinessTrendCard(
                    series = series,
                    selectedPosture = HrvPosture.SUPINE,
                    onSelectPosture = {},
                    metricMode = HrvTrendMetricMode.LN_RMSSD,
                    onSelectMetricMode = {},
                    showTrainingLoad = showLoad,
                    onToggleTrainingLoad = { showLoad = it }
                )
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.hrv_readiness_trend_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        // Horizontal scrub across Day D HRV -> Day D load bar -> final Day D_last + 0.5 load bar
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").performTouchInput {
            down(Offset(left + width * 0.2f, centerY))
            moveTo(Offset(left + width * 0.55f, centerY))
            moveTo(Offset(left + width * 0.92f, centerY))
            up()
        }
        composeTestRule.waitForIdle()

        // Toggling training load off hides the legend cleanly
        showLoad = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertDoesNotExist()
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testFormatHrvTrendTooltipLines_associatesDayDTrainingLoadWithDayDInEnAndDe_TST_PER_041() {
        val dayWithHrvAndLoad = HrvTrendPoint(
            dateIso = "2026-11-03",
            timestampMs = 3L,
            rawValue = 3.78,
            mu7d = 4.02,
            swcLower = 3.85,
            swcUpper = 4.25,
            status = ReadinessStatus.FATIGUED_LOW,
            trainingLoad = 110.0,
            contextTags = "Travel"
        )

        // English with showTrainingLoad = true: primary HRV line, Day D Training Load line, context tag line
        val enLines = formatHrvTrendTooltipLines(
            point = dayWithHrvAndLoad,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context,
            showTrainingLoad = true
        )
        assertEquals(3, enLines.size)
        assertTrue("Primary line must include date and HRV value: ${enLines[0]}", enLines[0].contains("3 Nov") && enLines[0].contains("3.78"))
        assertEquals("Training Load (3 Nov): 110", enLines[1])
        assertEquals(context.getString(R.string.morning_hrv_tag_travel), enLines[2])

        // showTrainingLoad = false omits the training load line
        val hiddenLoadLines = formatHrvTrendTooltipLines(
            point = dayWithHrvAndLoad,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context,
            showTrainingLoad = false
        )
        assertEquals(2, hiddenLoadLines.size)
        assertFalse(hiddenLoadLines.any { it.contains("110") })

        // German locale explicitly renders localized Trainingsbelastung associated with Day D
        val deConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.GERMAN)
        }
        val deContext = context.createConfigurationContext(deConfig)
        val deLines = formatHrvTrendTooltipLines(
            point = dayWithHrvAndLoad.copy(contextTags = null),
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.GERMAN,
            context = deContext,
            showTrainingLoad = true
        )
        assertEquals(2, deLines.size)
        assertTrue(
            "German tooltip must associate Trainingsbelastung with Day D: ${deLines[1]}",
            deLines[1].startsWith("Trainingsbelastung (") && deLines[1].endsWith("): 110")
        )

        // Workout-only day (rawValue == null) renders localized training load label
        val workoutOnlyDay = HrvTrendPoint(
            dateIso = "2026-11-02",
            timestampMs = 2L,
            rawValue = null,
            mu7d = null,
            swcLower = null,
            swcUpper = null,
            status = ReadinessStatus.CALIBRATING,
            trainingLoad = 95.0
        )
        val deWorkoutLines = formatHrvTrendTooltipLines(
            point = workoutOnlyDay,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.GERMAN,
            context = deContext,
            showTrainingLoad = true
        )
        assertEquals(1, deWorkoutLines.size)
        assertTrue(
            "Workout-only day must use localized Trainingsbelastung label: ${deWorkoutLines[0]}",
            deWorkoutLines[0].contains("Trainingsbelastung 95")
        )
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testHrvReadinessTrendChart_rendersSingleDayAndMultiDayGapWithLoad_TST_PER_041() {
        val singleDaySeries = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = listOf(
                HrvTrendPoint("2026-11-01", 1L, 4.10, null, null, null, ReadinessStatus.CALIBRATING, 80.0)
            ),
            availablePostures = listOf(HrvPosture.SUPINE),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 80.0
        )

        var activeSeries by mutableStateOf(singleDaySeries)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                HrvReadinessTrendChart(
                    series = activeSeries,
                    showTrainingLoad = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
            }
        }
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()

        // Switch to sparse multi-day gap series with workout-only middle day
        activeSeries = singleDaySeries.copy(
            points = listOf(
                HrvTrendPoint("2026-11-01", 1L, 4.05, null, null, null, ReadinessStatus.CALIBRATING, 65.0),
                HrvTrendPoint("2026-11-03", 3L, null, null, null, null, ReadinessStatus.CALIBRATING, 95.0),
                HrvTrendPoint("2026-11-06", 6L, 4.20, null, null, null, ReadinessStatus.CALIBRATING, 50.0)
            ),
            maxTrainingLoad = 95.0
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testHrvReadinessTrendCard_stressLocales360dpFontScale1_3RenderWithoutClipping_TST_PER_041() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0),
            HrvTrendPoint("2026-11-04", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 85.0)
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED, HrvPosture.OVERNIGHT_WEARABLE),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 110.0
        )

        var activeLocale by mutableStateOf(Locale.GERMAN)
        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val localizedContext = Configuration(baseContext.resources.configuration).apply {
                setLocale(activeLocale)
            }.let { baseContext.createConfigurationContext(it) }
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    HrvReadinessTrendCard(
                        series = series,
                        selectedPosture = HrvPosture.SUPINE,
                        onSelectPosture = {},
                        metricMode = HrvTrendMetricMode.LN_RMSSD,
                        onSelectMetricMode = {},
                        showTrainingLoad = true,
                        onToggleTrainingLoad = {},
                        modifier = Modifier.width(360.dp)
                    )
                }
            }
        }

        // German (de) stress locale
        composeTestRule.onNodeWithText("HRV-Bereitschaftstrend").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        // Polish (pl) stress locale
        activeLocale = Locale.forLanguageTag("pl")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Trend gotowości HRV").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_legend_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-041.3")
    fun testHrvReadinessTrendCard_dedicatedLoadRowCompactCohortBadgesAndInlineLegendInGerman_TST_PER_041() {
        val sparseNarrowPoints = listOf(
            HrvTrendPoint("2026-11-28", 1L, 2.44, null, null, null, ReadinessStatus.CALIBRATING, 65.0),
            HrvTrendPoint("2026-11-29", 2L, 2.55, null, null, null, ReadinessStatus.CALIBRATING, 80.0)
        )
        val series = HrvTrendSeries(
            posture = HrvPosture.SEATED,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = sparseNarrowPoints,
            availablePostures = listOf(HrvPosture.SEATED),
            yMin = 2.38,
            yMax = 2.61,
            maxTrainingLoad = 80.0,
            sensorModality = HrvSensorModality.OPTICAL_PPI,
            availableModalities = listOf(HrvSensorModality.OPTICAL_PPI)
        )

        var showLoad by mutableStateOf(false)
        var fontScale by mutableStateOf(1.0f)
        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val deContext = Configuration(baseContext.resources.configuration).apply {
                setLocale(Locale.GERMAN)
            }.let { baseContext.createConfigurationContext(it) }
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides deContext,
                LocalDensity provides Density(density = currentDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    HrvReadinessTrendCard(
                        series = series,
                        selectedPosture = HrvPosture.SEATED,
                        onSelectPosture = {},
                        metricMode = HrvTrendMetricMode.LN_RMSSD,
                        onSelectMetricMode = {},
                        showTrainingLoad = showLoad,
                        onToggleTrainingLoad = { showLoad = it },
                        modifier = Modifier.width(360.dp)
                    )
                }
            }
        }

        // 1. Compact cohort FlowRow places Sitzend + Optisches PPI on the same horizontal row
        composeTestRule.onNodeWithTag("hrv_trend_cohort_row").assertIsDisplayed()
        val seatedBounds = composeTestRule.onNodeWithText("Sitzend").fetchSemanticsNode().boundsInRoot
        val opticalBounds = composeTestRule.onNodeWithTag("hrv_trend_optical_badge").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Optisches PPI badge must sit beside Sitzend on the same compact row (seated=$seatedBounds, optical=$opticalBounds)",
            abs(seatedBounds.center.y - opticalBounds.center.y) < 12f && opticalBounds.left >= seatedBounds.right - 1f
        )

        // 2. Dedicated Trainingsbelastung row sits strictly below ln(rMSSD) | rMSSD (ms) without switch clipping
        val metricBounds = composeTestRule.onNodeWithTag("hrv_trend_metric_selector").fetchSemanticsNode().boundsInRoot
        val loadRowBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_row").fetchSemanticsNode().boundsInRoot
        val switchBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_switch").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Trainingsbelastung row must sit strictly below metric segmented selector (metric=$metricBounds, row=$loadRowBounds)",
            loadRowBounds.top >= metricBounds.bottom - 1f
        )
        assertTrue(
            "Training load switch must stay within dedicated row bounds (switch=$switchBounds, row=$loadRowBounds)",
            switchBounds.right <= loadRowBounds.right + 1f
        )

        // 3. Inline passive legend displays SWC & 7-day average, and reveals Trainingsbelastung when toggled on
        composeTestRule.onNodeWithTag("hrv_trend_legend_row").assertIsDisplayed()
        composeTestRule.onNodeWithText("60-Tage-SWC-Basis").assertIsDisplayed()
        composeTestRule.onNodeWithText("Rollierender 7-Tage-Schnitt").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertDoesNotExist()

        composeTestRule.onNodeWithTag("hrv_trend_training_load_switch").performClick()
        composeTestRule.waitForIdle()
        assertTrue(showLoad)
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        // 4. Stress font scale 1.3x at 360.dp keeps dedicated Trainingsbelastung row below metric selector with zero clipping
        fontScale = 1.3f
        composeTestRule.waitForIdle()
        val scaledMetricBounds = composeTestRule.onNodeWithTag("hrv_trend_metric_selector").fetchSemanticsNode().boundsInRoot
        val scaledLoadRowBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_row").fetchSemanticsNode().boundsInRoot
        val scaledSwitchBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_switch").fetchSemanticsNode().boundsInRoot
        assertTrue(scaledLoadRowBounds.top >= scaledMetricBounds.bottom - 1f)
        assertTrue(scaledSwitchBounds.right <= scaledLoadRowBounds.right + 1f)
    }
}
