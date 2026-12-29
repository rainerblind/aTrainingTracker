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
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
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
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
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
            val baseConfig = LocalConfiguration.current
            val localizedContext = Configuration(baseConfig).apply {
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
            val baseConfig = LocalConfiguration.current
            val deContext = Configuration(baseConfig).apply {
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

    @Test
    @Tst("TST-HRV-057")
    fun testHrvReadinessTrendCard_restingHrToggleUpdatesTitleLegendAndScrubTooltipInEnDeEs_TST_HRV_057() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 48),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0, restingHrBpm = 56, contextTags = "Travel"),
            HrvTrendPoint("2026-11-04", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 25.0, restingHrBpm = 51)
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

        var showRestingHr by mutableStateOf(false)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                HrvReadinessTrendCard(
                    series = series,
                    selectedPosture = HrvPosture.SUPINE,
                    onSelectPosture = {},
                    metricMode = HrvTrendMetricMode.LN_RMSSD,
                    onSelectMetricMode = {},
                    showTrainingLoad = true,
                    onToggleTrainingLoad = {},
                    showRestingHr = showRestingHr,
                    onToggleRestingHr = { showRestingHr = it }
                )
            }
        }

        // Initially RHR is off: standard title & no RHR legend swatch
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_readiness_trend_title)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_legend").assertDoesNotExist()

        // RHR row sits cleanly below Trainingsbelastung row without switch clipping
        val loadRowBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_row").fetchSemanticsNode().boundsInRoot
        val rhrRowBounds = composeTestRule.onNodeWithTag("hrv_trend_resting_hr_row").fetchSemanticsNode().boundsInRoot
        val rhrSwitchBounds = composeTestRule.onNodeWithTag("hrv_trend_resting_hr_switch").fetchSemanticsNode().boundsInRoot
        assertTrue(rhrRowBounds.top >= loadRowBounds.bottom - 1f)
        assertTrue(rhrSwitchBounds.right <= rhrRowBounds.right + 1f)

        // Toggle RHR ON -> header updates to combined HRV & Resting HR title and reveals RHR legend swatch
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_switch").performClick()
        composeTestRule.waitForIdle()
        assertTrue(showRestingHr)
        composeTestRule.onNodeWithText(context.getString(R.string.hrv_readiness_trend_title_with_rhr)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_legend").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()

        // Horizontal scrub across Day D HRV/RHR and Day D + 0.5 load bar with right-hand bpm Y-axis active
        composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").performTouchInput {
            down(Offset(left + width * 0.25f, centerY))
            moveTo(Offset(left + width * 0.60f, centerY))
            moveTo(Offset(left + width * 0.85f, centerY))
            up()
        }
        composeTestRule.waitForIdle()

        // Tooltip lines include localized RHR when showRestingHr == true and omit when false
        val day3 = samplePoints[2]
        val enRhrLines = formatHrvTrendTooltipLines(
            point = day3,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context,
            showTrainingLoad = true,
            showRestingHr = true
        )
        assertEquals(4, enRhrLines.size)
        assertEquals("Resting HR: 56 bpm", enRhrLines[1])
        assertEquals("Training Load (3 Nov): 110", enRhrLines[2])

        val enNoRhrLines = formatHrvTrendTooltipLines(
            point = day3,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.ENGLISH,
            context = context,
            showTrainingLoad = true,
            showRestingHr = false
        )
        assertFalse(enNoRhrLines.any { it.contains("56 bpm") })

        val deContext = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.GERMAN) }
        )
        val deRhrLines = formatHrvTrendTooltipLines(
            point = day3.copy(contextTags = null),
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.GERMAN,
            context = deContext,
            showTrainingLoad = false,
            showRestingHr = true
        )
        assertEquals(2, deRhrLines.size)
        assertEquals("Ruhepuls: 56 bpm", deRhrLines[1])

        val esContext = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("es")) }
        )
        val esRhrLines = formatHrvTrendTooltipLines(
            point = day3.copy(contextTags = null),
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            locale = Locale.forLanguageTag("es"),
            context = esContext,
            showTrainingLoad = false,
            showRestingHr = true
        )
        assertEquals("FC en reposo: 56 ppm", esRhrLines[1])
    }

    @Test
    @Tst("TST-HRV-057")
    fun testHrvReadinessTrendCard_restingHrStressLocales360dpFontScale1_3EnDePlNoClipping_TST_HRV_057() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-01", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50),
            HrvTrendPoint("2026-11-02", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 48),
            HrvTrendPoint("2026-11-03", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0, restingHrBpm = 56),
            HrvTrendPoint("2026-11-04", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 85.0, restingHrBpm = 51)
        )
        val seriesWithRhr = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = samplePoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED, HrvPosture.OVERNIGHT_WEARABLE),
            yMin = 3.6,
            yMax = 4.5,
            maxTrainingLoad = 110.0
        )

        var activeLocale by mutableStateOf(Locale.ENGLISH)
        var activeSeries by mutableStateOf(seriesWithRhr)
        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val baseConfig = LocalConfiguration.current
            val localizedContext = Configuration(baseConfig).apply {
                setLocale(activeLocale)
            }.let { baseContext.createConfigurationContext(it) }
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    HrvReadinessTrendCard(
                        series = activeSeries,
                        selectedPosture = HrvPosture.SUPINE,
                        onSelectPosture = {},
                        metricMode = HrvTrendMetricMode.LN_RMSSD,
                        onSelectMetricMode = {},
                        showTrainingLoad = true,
                        onToggleTrainingLoad = {},
                        showRestingHr = true,
                        onToggleRestingHr = {},
                        modifier = Modifier.width(360.dp)
                    )
                }
            }
        }

        val expectedByLocale = listOf(
            Triple(Locale.ENGLISH, "HRV & Resting HR Trend", "Resting HR (bpm)"),
            Triple(Locale.GERMAN, "HRV- & Ruhepuls-Trend", "Ruhepuls (bpm)"),
            Triple(Locale.forLanguageTag("pl"), "Trend HRV i tętna spoczynkowego", "Tętno spoczynkowe (bpm)")
        )

        expectedByLocale.forEach { (locale, expectedTitle, expectedToggle) ->
            activeLocale = locale
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedTitle).assertIsDisplayed()
            composeTestRule.onNodeWithTag("hrv_trend_resting_hr_row").assertIsDisplayed()
            composeTestRule.onNodeWithTag("hrv_trend_resting_hr_legend").assertIsDisplayed()
            composeTestRule.onNodeWithTag("hrv_trend_training_load_legend").assertIsDisplayed()
            composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()

            val loadRowBounds = composeTestRule.onNodeWithTag("hrv_trend_training_load_row").fetchSemanticsNode().boundsInRoot
            val rhrRowBounds = composeTestRule.onNodeWithTag("hrv_trend_resting_hr_row").fetchSemanticsNode().boundsInRoot
            val rhrSwitchBounds = composeTestRule.onNodeWithTag("hrv_trend_resting_hr_switch").fetchSemanticsNode().boundsInRoot
            val canvasBounds = composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").fetchSemanticsNode().boundsInRoot
            assertTrue(
                "[$locale] RHR row ($expectedToggle) must sit below training load row",
                rhrRowBounds.top >= loadRowBounds.bottom - 1f
            )
            assertTrue(
                "[$locale] RHR switch must not clip beyond row right edge",
                rhrSwitchBounds.right <= rhrRowBounds.right + 1f
            )
            assertTrue(
                "[$locale] Canvas must sit cleanly below RHR toggle row",
                canvasBounds.top >= rhrRowBounds.bottom - 1f
            )
        }

        // Graceful omission when active series has no RHR readings (even with showRestingHr == true)
        activeLocale = Locale.GERMAN
        activeSeries = seriesWithRhr.copy(points = samplePoints.map { it.copy(restingHrBpm = null) })
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("HRV-Bereitschaftstrend").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_trend_resting_hr_legend").assertDoesNotExist()
    }

    @Test
    @Tst("TST-HRV-057")
    fun testHrvReadinessTrendCard_rendersRhrPixelsAndCaptures360dpStressLocaleBitmaps_TST_HRV_057() {
        val samplePoints = listOf(
            HrvTrendPoint("2026-11-25", 1L, 4.10, 4.05, 3.85, 4.25, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50),
            HrvTrendPoint("2026-11-26", 2L, 4.22, 4.10, 3.85, 4.25, ReadinessStatus.OPTIMAL, 40.0, restingHrBpm = 48),
            HrvTrendPoint("2026-11-27", 3L, 3.78, 4.02, 3.85, 4.25, ReadinessStatus.FATIGUED_LOW, 110.0, restingHrBpm = 56, contextTags = "Travel"),
            HrvTrendPoint("2026-11-28", 4L, 4.15, 4.06, 3.85, 4.25, ReadinessStatus.OPTIMAL, 25.0, restingHrBpm = 51),
            HrvTrendPoint("2026-11-29", 5L, 4.35, 4.12, 3.85, 4.25, ReadinessStatus.ABOVE_NORMAL, 85.0, restingHrBpm = 47)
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

        var activeLocale by mutableStateOf(Locale.ENGLISH)
        var darkTheme by mutableStateOf(false)
        var amoledTheme by mutableStateOf(false)
        var showRestingHr by mutableStateOf(true)
        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val baseConfig = LocalConfiguration.current
            val localizedContext = Configuration(baseConfig).apply {
                setLocale(activeLocale)
            }.let { baseContext.createConfigurationContext(it) }
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalDensity provides Density(density = currentDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoledTheme) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .testTag("att10042_capture_root")
                    ) {
                        HrvReadinessTrendCard(
                            series = series,
                            selectedPosture = HrvPosture.SUPINE,
                            onSelectPosture = {},
                            metricMode = HrvTrendMetricMode.LN_RMSSD,
                            onSelectMetricMode = {},
                            showTrainingLoad = true,
                            onToggleTrainingLoad = {},
                            showRestingHr = showRestingHr,
                            onToggleRestingHr = {}
                        )
                    }
                }
            }
        }

        val screenshotDirProp = System.getProperty("att10042.screenshotDir")
            ?: System.getenv("ATT10042_SCREENSHOT_DIR")
        val outDir = screenshotDirProp?.takeIf { it.isNotBlank() }?.let { raw ->
            val candidate = File(raw)
            if (candidate.isAbsolute) candidate else File(if (File("..", "docs").exists()) File("..") else File("."), raw)
        }

        data class CaptureCase(
            val locale: Locale,
            val isDark: Boolean,
            val isAmoled: Boolean,
            val rhrEnabled: Boolean,
            val fileName: String
        )

        val cases = listOf(
            CaptureCase(Locale.ENGLISH, isDark = false, isAmoled = false, rhrEnabled = true, fileName = "ATT-10042_en_light_360dp_1_3x_rhr_active.png"),
            CaptureCase(Locale.GERMAN, isDark = false, isAmoled = false, rhrEnabled = false, fileName = "ATT-10042_de_light_360dp_1_3x_rhr_off.png"),
            CaptureCase(Locale.GERMAN, isDark = false, isAmoled = false, rhrEnabled = true, fileName = "ATT-10042_de_light_360dp_1_3x_rhr_active.png"),
            CaptureCase(Locale.forLanguageTag("pl"), isDark = false, isAmoled = false, rhrEnabled = true, fileName = "ATT-10042_pl_light_360dp_1_3x_rhr_active.png"),
            CaptureCase(Locale.GERMAN, isDark = true, isAmoled = false, rhrEnabled = true, fileName = "ATT-10042_de_dark_360dp_1_3x_rhr_active.png"),
            CaptureCase(Locale.GERMAN, isDark = true, isAmoled = true, rhrEnabled = true, fileName = "ATT-10042_de_amoled_360dp_1_3x_rhr_active.png")
        )

        val prevDefaultLocale = Locale.getDefault()
        try {
            var rhrOffAccentPixels = -1
            var rhrOnDeAccentPixels = -1
            cases.forEach { case ->
                Locale.setDefault(case.locale)
                activeLocale = case.locale
                darkTheme = case.isDark
                amoledTheme = case.isAmoled
                showRestingHr = case.rhrEnabled
                composeTestRule.waitForIdle()

                val canvasBmp = composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas")
                    .captureToImage()
                    .asAndroidBitmap()
                val expectedAccent = if (case.isDark) TTColor.HrvRestingHrAccentDark.toArgb() else TTColor.HrvRestingHrAccentLight.toArgb()
                val accentPixels = countMatchingColorPixels(canvasBmp, expectedAccent)
                if (case.rhrEnabled) {
                    assertTrue(
                        "[${case.fileName}] Canvas must paint visible RHR overlay/axis pixels (found=$accentPixels)",
                        accentPixels > 40
                    )
                    if (case.locale == Locale.GERMAN && !case.isDark) {
                        rhrOnDeAccentPixels = accentPixels
                    }
                } else {
                    rhrOffAccentPixels = accentPixels
                }

                if (outDir != null) {
                    outDir.mkdirs()
                    val cardBmp = composeTestRule.onNodeWithTag("att10042_capture_root")
                        .captureToImage()
                        .asAndroidBitmap()
                    FileOutputStream(File(outDir, case.fileName)).use { out ->
                        cardBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            }
            assertTrue(
                "Enabling RHR must visibly add RHR overlay/axis pixels compared to RHR OFF (off=$rhrOffAccentPixels, on=$rhrOnDeAccentPixels)",
                rhrOnDeAccentPixels > rhrOffAccentPixels + 40
            )
        } finally {
            Locale.setDefault(prevDefaultLocale)
        }
    }

    @Test
    @Tst("TST-HRV-057")
    fun testHrvReadinessTrendCard_reclaimsHorizontalWidthAndPaintsWeekendShadingAcrossThemes_TST_HRV_057() {
        // Exact PO screenshot window: Sat 28 Nov -> Fri 4 Dec (1 weekend at left edge)
        val poWindowPoints = listOf(
            HrvTrendPoint("2026-11-28", 1L, 2.44, null, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = 73),
            HrvTrendPoint("2026-11-29", 2L, 2.55, null, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = 77),
            HrvTrendPoint("2026-11-30", 3L, 3.07, 2.69, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = 75),
            HrvTrendPoint("2026-12-03", 4L, null, 2.69, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = null),
            HrvTrendPoint("2026-12-04", 5L, 2.38, 2.61, null, null, ReadinessStatus.CALIBRATING, null, restingHrBpm = 77)
        )
        val poSeries = HrvTrendSeries(
            posture = HrvPosture.SEATED,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = poWindowPoints,
            availablePostures = listOf(HrvPosture.SEATED),
            yMin = 2.25,
            yMax = 3.15,
            maxTrainingLoad = 0.0,
            sensorModality = HrvSensorModality.OPTICAL_PPI,
            availableModalities = listOf(HrvSensorModality.OPTICAL_PPI)
        )

        // Multi-week window (15 days: Fri 20 Nov -> Fri 4 Dec) with 2 full weekends, SWC corridor, load bars, and RHR
        val multiWeekPoints = listOf(
            HrvTrendPoint("2026-11-20", 1L, 4.02, 4.00, 3.85, 4.22, ReadinessStatus.OPTIMAL, 55.0, restingHrBpm = 52),
            HrvTrendPoint("2026-11-21", 2L, 4.12, 4.04, 3.85, 4.22, ReadinessStatus.OPTIMAL, 95.0, restingHrBpm = 50),
            HrvTrendPoint("2026-11-22", 3L, 3.94, 4.01, 3.85, 4.22, ReadinessStatus.OPTIMAL, 110.0, restingHrBpm = 54),
            HrvTrendPoint("2026-11-23", 4L, 3.80, 3.96, 3.85, 4.22, ReadinessStatus.FATIGUED_LOW, 25.0, restingHrBpm = 56),
            HrvTrendPoint("2026-11-25", 5L, 4.18, 4.03, 3.85, 4.22, ReadinessStatus.OPTIMAL, 70.0, restingHrBpm = 51),
            HrvTrendPoint("2026-11-27", 6L, 4.25, 4.09, 3.85, 4.22, ReadinessStatus.ABOVE_NORMAL, 60.0, restingHrBpm = 49),
            HrvTrendPoint("2026-11-28", 7L, 4.10, 4.10, 3.85, 4.22, ReadinessStatus.OPTIMAL, 105.0, restingHrBpm = 51),
            HrvTrendPoint("2026-11-29", 8L, 3.98, 4.08, 3.85, 4.22, ReadinessStatus.OPTIMAL, 85.0, restingHrBpm = 53),
            HrvTrendPoint("2026-11-30", 9L, 3.88, 4.03, 3.85, 4.22, ReadinessStatus.OPTIMAL, 30.0, restingHrBpm = 55),
            HrvTrendPoint("2026-12-02", 10L, 4.20, 4.08, 3.85, 4.22, ReadinessStatus.OPTIMAL, 65.0, restingHrBpm = 50),
            HrvTrendPoint("2026-12-04", 11L, 4.30, 4.14, 3.85, 4.22, ReadinessStatus.ABOVE_NORMAL, 45.0, restingHrBpm = 48)
        )
        val multiWeekSeries = HrvTrendSeries(
            posture = HrvPosture.SUPINE,
            metricMode = HrvTrendMetricMode.LN_RMSSD,
            points = multiWeekPoints,
            availablePostures = listOf(HrvPosture.SUPINE, HrvPosture.SEATED),
            yMin = 3.65,
            yMax = 4.40,
            maxTrainingLoad = 110.0
        )

        var activeSeries by mutableStateOf(poSeries)
        var activeLocale by mutableStateOf(Locale.GERMAN)
        var darkTheme by mutableStateOf(false)
        var amoledTheme by mutableStateOf(false)
        var showRestingHr by mutableStateOf(true)
        var showTrainingLoad by mutableStateOf(false)
        var viewportWidthDp by mutableStateOf(412.dp)
        var fontScale by mutableStateOf(1.0f)

        val prevDefaultLocale = Locale.getDefault()
        Locale.setDefault(Locale.GERMAN)
        try {
        composeTestRule.setContent {
            val baseContext = LocalContext.current
            val baseConfig = LocalConfiguration.current
            val localizedContext = Configuration(baseConfig).apply {
                setLocale(activeLocale)
            }.let { baseContext.createConfigurationContext(it) }
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalDensity provides Density(density = currentDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoledTheme) {
                    Column(
                        modifier = Modifier
                            .width(viewportWidthDp)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(16.dp)
                            .testTag("att10072_capture_root"),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Button(
                            onClick = {},
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("att10072_top_cta")
                        ) {
                            Text(text = localizedContext.getString(R.string.hrv_measure_morning_cta))
                        }
                        HrvReadinessTrendCard(
                            series = activeSeries,
                            selectedPosture = activeSeries.posture,
                            onSelectPosture = {},
                            metricMode = HrvTrendMetricMode.LN_RMSSD,
                            onSelectMetricMode = {},
                            showTrainingLoad = showTrainingLoad,
                            onToggleTrainingLoad = {},
                            showRestingHr = showRestingHr,
                            onToggleRestingHr = {},
                            modifier = Modifier.testTag("att10072_trend_card")
                        )
                    }
                }
            }
        }

        // 1. Card edges align 1:1 with the top full-width CTA button (zero wasted double outer margin)
        val ctaBounds = composeTestRule.onNodeWithTag("att10072_top_cta").fetchSemanticsNode().boundsInRoot
        val cardBounds = composeTestRule.onNodeWithTag("att10072_trend_card").fetchSemanticsNode().boundsInRoot
        val canvasBounds = composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").fetchSemanticsNode().boundsInRoot
        assertEquals("Trend card left must align flush with top CTA button", ctaBounds.left, cardBounds.left, 1.5f)
        assertEquals("Trend card right must align flush with top CTA button", ctaBounds.right, cardBounds.right, 1.5f)
        assertTrue(
            "Canvas must reclaim horizontal card width (canvasW=${canvasBounds.width}, cardW=${cardBounds.width})",
            canvasBounds.width >= cardBounds.width * 0.94f
        )

        // 2. Verify weekend shading pixels appear inside Sat–Sun (28–30 Nov) and not on Wed–Thu (2–3 Dec)
        val poCanvasBmp = composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas")
            .captureToImage()
            .asAndroidBitmap()
        // Sample clean background band at y = 25% of canvas height (below top pad, above curves/ticks)
        val sampleY = (poCanvasBmp.height * 0.25f).toInt()
        // In PO 6-day span (Sat 28 Nov .. Fri 4 Dec), x ~ 28% is Sunday (shaded) and x ~ 75% is Wednesday (white)
        val weekendPixel = poCanvasBmp.getPixel((poCanvasBmp.width * 0.28f).toInt(), sampleY)
        val weekdayPixel = poCanvasBmp.getPixel((poCanvasBmp.width * 0.75f).toInt(), sampleY)
        val weekendR = (weekendPixel shr 16) and 0xFF
        val weekdayR = (weekdayPixel shr 16) and 0xFF
        assertTrue(
            "Weekend column must be subtly shaded darker than pure-white weekday column in Light mode " +
                "(weekendR=$weekendR, weekdayR=$weekdayR)",
            weekendR < weekdayR - 4 && weekendR > 225
        )

        val screenshotDirProp = System.getProperty("att10072.screenshotDir")
            ?: System.getenv("ATT10072_SCREENSHOT_DIR")
        val outDir = screenshotDirProp?.takeIf { it.isNotBlank() }?.let { raw ->
            val candidate = File(raw)
            if (candidate.isAbsolute) candidate else File(if (File("..", "docs").exists()) File("..") else File("."), raw)
        }

        data class VisualCase(
            val series: HrvTrendSeries,
            val locale: Locale,
            val isDark: Boolean,
            val isAmoled: Boolean,
            val rhrOn: Boolean,
            val loadOn: Boolean,
            val widthDp: androidx.compose.ui.unit.Dp,
            val scale: Float,
            val fileName: String
        )

        val visualCases = listOf(
            VisualCase(poSeries, Locale.GERMAN, false, false, true, false, 412.dp, 1.0f, "ATT-10072_412dp_de_light_po_rhr_on.png"),
            VisualCase(multiWeekSeries, Locale.GERMAN, false, false, true, true, 412.dp, 1.0f, "ATT-10072_412dp_de_light_multiweek_rhr_load_on.png"),
            VisualCase(multiWeekSeries, Locale.GERMAN, false, false, false, true, 412.dp, 1.0f, "ATT-10072_412dp_de_light_multiweek_rhr_off.png"),
            VisualCase(multiWeekSeries, Locale.ENGLISH, false, false, true, true, 360.dp, 1.3f, "ATT-10072_360dp_1_3x_en_light_rhr_on.png"),
            VisualCase(multiWeekSeries, Locale.GERMAN, false, false, true, true, 360.dp, 1.3f, "ATT-10072_360dp_1_3x_de_light_rhr_on.png"),
            VisualCase(multiWeekSeries, Locale.forLanguageTag("pl"), false, false, true, true, 360.dp, 1.3f, "ATT-10072_360dp_1_3x_pl_light_rhr_on.png"),
            VisualCase(multiWeekSeries, Locale.GERMAN, true, false, true, true, 360.dp, 1.3f, "ATT-10072_360dp_1_3x_de_dark_rhr_on.png"),
            VisualCase(multiWeekSeries, Locale.GERMAN, true, true, true, true, 360.dp, 1.3f, "ATT-10072_360dp_1_3x_de_amoled_rhr_on.png")
        )

        visualCases.forEach { c ->
            Locale.setDefault(c.locale)
            activeSeries = c.series
            activeLocale = c.locale
            darkTheme = c.isDark
            amoledTheme = c.isAmoled
            showRestingHr = c.rhrOn
            showTrainingLoad = c.loadOn
            viewportWidthDp = c.widthDp
            fontScale = c.scale
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("hrv_readiness_trend_canvas").assertIsDisplayed()
            if (outDir != null) {
                outDir.mkdirs()
                val bmp = composeTestRule.onNodeWithTag("att10072_capture_root")
                    .captureToImage()
                    .asAndroidBitmap()
                FileOutputStream(File(outDir, c.fileName)).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
        } finally {
            Locale.setDefault(prevDefaultLocale)
        }
    }

    private fun countMatchingColorPixels(bitmap: Bitmap, targetArgb: Int, tolerance: Int = 28): Int {
        val tr = (targetArgb shr 16) and 0xFF
        val tg = (targetArgb shr 8) and 0xFF
        val tb = targetArgb and 0xFF
        var count = 0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val pr = (px shr 16) and 0xFF
                val pg = (px shr 8) and 0xFF
                val pb = px and 0xFF
                if (abs(pr - tr) <= tolerance && abs(pg - tg) <= tolerance && abs(pb - tb) <= tolerance) {
                    count++
                }
            }
        }
        return count
    }
}
