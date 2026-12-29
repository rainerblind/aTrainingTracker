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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutMapScrubberPanel
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutScrubberTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMultiSourceSampleDiscovery
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.AmoledDarkColorScheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * End-to-end SQLite symmetry, multi-sensor overlay, physiological form/symmetry band math,
 * config-sheet, full-screen scrubber UI, and Rule 8.5 stress-locale screenshot tests for
 * `ATT-10308` (`REQ-REV-028`, `TST-REV-028.1`..`TST-REV-028.4`).
 */
// Linked test specs: TST-REV-028, TST-REV-028.1, TST-REV-028.2, TST-REV-028.3, TST-REV-028.4
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1800dp-xxhdpi")
class AftermathExtendedTelemetryChartsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        WorkoutRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
        WorkoutRepository.resetForTesting(null)
    }

    private fun buildExtendedPath(pointCount: Int = 48): List<PathPoint> = (0 until pointCount).map { idx ->
        val p = idx.toDouble() / (pointCount - 1).coerceAtLeast(1)
        val voCm = (7.2 + sin(p * 7.0) * 1.5 + p * 0.9).coerceIn(5.8, 11.2)
        val gctMs = (228.0 + cos(p * 6.0) * 22.0 + p * 28.0).coerceIn(198.0, 305.0)
        val stepM = (1.12 + sin(p * 5.0) * 0.14 - p * 0.06).coerceIn(0.88, 1.32)
        val vrPct = (6.8 + cos(p * 6.0) * 2.1 + p * 1.6).coerceIn(5.6, 10.8)
        val gctBalPct = (50.0 + sin(p * 6.5) * 1.6).coerceIn(47.8, 52.2)
        val tempC = -3.5 + p * 7.5 // crosses 0.0 °C freezing reference cleanly
        PathPoint(
            distance = idx * 100.0,
            latLng = LatLng(48.1371 + idx * 0.0004, 11.5754 + idx * 0.0003),
            altitude = 520.0 + sin(p * 4.0) * 12.0,
            timeSec = idx * 28L,
            hr = 146 + (sin(p * 5.0) * 10.0).toInt(),
            speedMps = 3.45 + cos(p * 4.0) * 0.25,
            cadence = 176 + (sin(p * 4.0) * 4.0).toInt(),
            verticalOscillationCm = voCm,
            groundContactTimeMs = gctMs,
            stepLengthM = stepM,
            verticalRatioPct = vrPct,
            groundContactBalancePct = gctBalPct,
            temperatureC = tempC
        )
    }

    private fun buildMultiSourceOverlays(path: List<PathPoint>): Map<TelemetryMetricType, List<TelemetrySourceSeries>> {
        fun series(
            metric: TelemetryMetricType,
            srcA: String,
            colA: String,
            srcB: String,
            colB: String,
            extractA: (PathPoint) -> Double,
            extractB: (PathPoint) -> Double
        ): List<TelemetrySourceSeries> {
            val ptsA = path.map { TelemetrySourcePoint(it.distance, it.timeSec, extractA(it)) }
            val ptsB = path.map { TelemetrySourcePoint(it.distance, it.timeSec, extractB(it)) }
            return listOf(
                TelemetrySourceSeries(metric, srcA, colA, ptsA, ptsA.map { it.value }.average()),
                TelemetrySourceSeries(metric, srcB, colB, ptsB, ptsB.map { it.value }.average())
            )
        }
        return mapOf(
            TelemetryMetricType.VERTICAL_OSCILLATION to series(
                TelemetryMetricType.VERTICAL_OSCILLATION,
                "Polar H10", "VERTICAL_OSCILLATION (Polar H10)",
                "ATT Fused", "VERTICAL_OSCILLATION_att_fused",
                { (it.verticalOscillationCm ?: 8.0) - 0.3 },
                { (it.verticalOscillationCm ?: 8.0) + 0.4 }
            ),
            TelemetryMetricType.GROUND_CONTACT_TIME to series(
                TelemetryMetricType.GROUND_CONTACT_TIME,
                "Polar H10", "GROUND_CONTACT_TIME (Polar H10)",
                "ATT Fused", "GROUND_CONTACT_TIME_att_fused",
                { (it.groundContactTimeMs ?: 240.0) - 6.0 },
                { (it.groundContactTimeMs ?: 240.0) + 8.0 }
            ),
            TelemetryMetricType.STEP_LENGTH to series(
                TelemetryMetricType.STEP_LENGTH,
                "Polar H10", "STEP_LENGTH (Polar H10)",
                "ATT Fused", "STEP_LENGTH_att_fused",
                { (it.stepLengthM ?: 1.1) + 0.04 },
                { (it.stepLengthM ?: 1.1) - 0.03 }
            ),
            TelemetryMetricType.VERTICAL_RATIO to series(
                TelemetryMetricType.VERTICAL_RATIO,
                "Polar H10", "VERTICAL_RATIO (Polar H10)",
                "ATT Fused", "VERTICAL_RATIO_att_fused",
                { (it.verticalRatioPct ?: 7.5) - 0.3 },
                { (it.verticalRatioPct ?: 7.5) + 0.4 }
            ),
            TelemetryMetricType.GROUND_CONTACT_BALANCE to series(
                TelemetryMetricType.GROUND_CONTACT_BALANCE,
                "Garmin HRM-Pro", "GROUND_CONTACT_BALANCE (Garmin HRM-Pro)",
                "ATT Fused", "GROUND_CONTACT_BALANCE_att_fused",
                { (it.groundContactBalancePct ?: 50.0) + 0.3 },
                { (it.groundContactBalancePct ?: 50.0) - 0.2 }
            ),
            TelemetryMetricType.TEMPERATURE to series(
                TelemetryMetricType.TEMPERATURE,
                "Garmin Tempe", "TEMPERATURE (Garmin Tempe)",
                "Phone", "TEMPERATURE (Phone)",
                { (it.temperatureC ?: 0.0) - 0.8 },
                { (it.temperatureC ?: 0.0) + 1.2 }
            )
        )
    }

    @Test
    @Tst("TST-REV-028.1")
    fun workoutRepositoryAndMultiSourceDiscovery_loadsFourNewMetricsAndOverlaysSymmetrically() = runBlocking {
        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)

        val fullBase = "att10308_full_multi"
        val singleBase = "att10308_single_source"

        val fullId = summariesManager.database.insert(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, fullBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "rauskommen #8")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 1)
            }
        )
        val singleId = summariesManager.database.insert(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, singleBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Single Source Run")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 1)
            }
        )

        val fullTable = WorkoutSamplesDatabaseManager.getTableName(fullBase)
        val singleTable = WorkoutSamplesDatabaseManager.getTableName(singleBase)
        samplesManager.database.execSQL("DROP TABLE IF EXISTS $fullTable")
        samplesManager.database.execSQL("DROP TABLE IF EXISTS $singleTable")

        samplesManager.database.execSQL(
            """
            CREATE TABLE $fullTable (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                TIME TEXT,
                TIME_ACTIVE INTEGER,
                DISTANCE_m REAL,
                LATITUDE REAL,
                LONGITUDE REAL,
                VERTICAL_OSCILLATION REAL,
                "VERTICAL_OSCILLATION (Polar H10)" REAL,
                VERTICAL_OSCILLATION_att_fused REAL,
                GROUND_CONTACT_TIME REAL,
                "GROUND_CONTACT_TIME (Polar H10)" REAL,
                GROUND_CONTACT_TIME_att_fused REAL,
                STEP_LENGTH REAL,
                "STEP_LENGTH (Polar H10)" REAL,
                STEP_LENGTH_att_fused REAL,
                VERTICAL_RATIO REAL,
                "VERTICAL_RATIO (Polar H10)" REAL,
                VERTICAL_RATIO_att_fused REAL,
                GROUND_CONTACT_BALANCE REAL,
                "GROUND_CONTACT_BALANCE (Garmin HRM-Pro)" REAL,
                GROUND_CONTACT_BALANCE_att_fused REAL,
                TEMPERATURE REAL,
                "TEMPERATURE (Garmin Tempe)" REAL,
                "TEMPERATURE (Phone)" REAL
            )
            """.trimIndent()
        )
        samplesManager.database.execSQL(
            """
            CREATE TABLE $singleTable (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                TIME TEXT,
                TIME_ACTIVE INTEGER,
                DISTANCE_m REAL,
                LATITUDE REAL,
                LONGITUDE REAL,
                VERTICAL_OSCILLATION REAL,
                "VERTICAL_OSCILLATION (Polar H10)" REAL
            )
            """.trimIndent()
        )

        val temps = listOf(-4.5, 0.0, 2.5)
        for (i in temps.indices) {
            samplesManager.database.insert(
                fullTable,
                null,
                ContentValues().apply {
                    put("TIME_ACTIVE", i * 10L)
                    put("DISTANCE_m", i * 40.0)
                    put("LATITUDE", 48.137 + i * 0.0003)
                    put("LONGITUDE", 11.575 + i * 0.0003)
                    put("VERTICAL_OSCILLATION", 8.2 + i * 0.3)
                    put("\"VERTICAL_OSCILLATION (Polar H10)\"", 8.0 + i * 0.3)
                    put("VERTICAL_OSCILLATION_att_fused", 8.5 + i * 0.3)
                    put("GROUND_CONTACT_TIME", 236.0 + i * 5.0)
                    put("\"GROUND_CONTACT_TIME (Polar H10)\"", 232.0 + i * 5.0)
                    put("GROUND_CONTACT_TIME_att_fused", 244.0 + i * 5.0)
                    put("STEP_LENGTH", 1.10 + i * 0.05)
                    put("\"STEP_LENGTH (Polar H10)\"", 1.12 + i * 0.05)
                    put("STEP_LENGTH_att_fused", 1.08 + i * 0.05)
                    put("VERTICAL_RATIO", 7.4 + i * 0.4)
                    put("\"VERTICAL_RATIO (Polar H10)\"", 7.2 + i * 0.4)
                    put("VERTICAL_RATIO_att_fused", 7.8 + i * 0.4)
                    put("GROUND_CONTACT_BALANCE", 49.5 + i * 0.5)
                    put("\"GROUND_CONTACT_BALANCE (Garmin HRM-Pro)\"", 49.7 + i * 0.5)
                    put("GROUND_CONTACT_BALANCE_att_fused", 49.3 + i * 0.5)
                    put("TEMPERATURE", temps[i])
                    put("\"TEMPERATURE (Garmin Tempe)\"", temps[i] - 0.5)
                    put("\"TEMPERATURE (Phone)\"", temps[i] + 1.5)
                }
            )
            samplesManager.database.insert(
                singleTable,
                null,
                ContentValues().apply {
                    put("TIME_ACTIVE", i * 10L)
                    put("DISTANCE_m", i * 40.0)
                    put("LATITUDE", 48.137 + i * 0.0003)
                    put("LONGITUDE", 11.575 + i * 0.0003)
                    put("VERTICAL_OSCILLATION", 8.0 + i * 0.2)
                    put("\"VERTICAL_OSCILLATION (Polar H10)\"", 8.0 + i * 0.2)
                }
            )
        }

        val repo = WorkoutRepository.getInstance(context)
        val gpsPoints = repo.getWorkoutTrackPoints(fullId, TrackType.BEST)
        val tracklessPoints = repo.getWorkoutTelemetryPoints(fullId)
        val detailBundle = repo.loadWorkoutDetailTelemetry(fullId, BSportType.RUN)
        val bundleBest = detailBundle.tracks[TrackType.BEST].orEmpty()

        assertEquals(3, gpsPoints.size)
        assertEquals(3, tracklessPoints.size)
        assertEquals(3, bundleBest.size)

        for (i in temps.indices) {
            for (pt in listOf(gpsPoints[i], tracklessPoints[i], bundleBest[i])) {
                assertEquals(1.10 + i * 0.05, pt.stepLengthM!!, 1e-6)
                assertEquals(7.4 + i * 0.4, pt.verticalRatioPct!!, 1e-6)
                assertEquals(49.5 + i * 0.5, pt.groundContactBalancePct!!, 1e-6)
                assertEquals(temps[i], pt.temperatureC!!, 1e-6)
            }
        }

        // All 6 metrics discover >= 2 overlay sources (including negative & zero temperature samples!)
        for (metric in listOf(
            TelemetryMetricType.VERTICAL_OSCILLATION,
            TelemetryMetricType.GROUND_CONTACT_TIME,
            TelemetryMetricType.STEP_LENGTH,
            TelemetryMetricType.VERTICAL_RATIO,
            TelemetryMetricType.GROUND_CONTACT_BALANCE,
            TelemetryMetricType.TEMPERATURE
        )) {
            val overlays = detailBundle.multiSensorOverlays[metric]
            assertNotNull("Expected multi-source overlays for $metric", overlays)
            assertEquals("Expected 2 sources for $metric", 2, overlays!!.size)
        }
        val tempOverlays = detailBundle.multiSensorOverlays[TelemetryMetricType.TEMPERATURE]!!
        assertEquals(
            "All 3 samples including negative & 0.0 °C must be retained in temperature overlay",
            3,
            tempOverlays.first().points.size
        )

        // Single-source workout hides overlays cleanly and omits unrecorded metrics
        val singleBundle = repo.loadWorkoutDetailTelemetry(singleId, BSportType.RUN)
        assertTrue(singleBundle.multiSensorOverlays.isEmpty())
        val singleKinds = availableTelemetryChartKinds(singleBundle.tracks[TrackType.BEST], enableCriticalPowerModel = false)
        assertEquals(listOf(TelemetryChartKind.VERTICAL_OSCILLATION), singleKinds)

        // Sample validity checks
        assertTrue(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.TEMPERATURE, -12.5))
        assertTrue(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.TEMPERATURE, 0.0))
        assertFalse(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.STEP_LENGTH, 0.0))
        assertFalse(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.GROUND_CONTACT_BALANCE, 0.0))
        assertFalse(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.GROUND_CONTACT_BALANCE, 101.0))
        assertTrue(WorkoutMultiSourceSampleDiscovery.isValidOverlaySample(TelemetryMetricType.GROUND_CONTACT_BALANCE, 50.0))
    }

    @Test
    @Tst("TST-REV-028.1")
    fun multiSourceOverlaysUi_toggleVoGctAndNewChartsAndHideOnSingleSource() {
        val path = buildExtendedPath(pointCount = 24)
        val overlays = buildMultiSourceOverlays(path)
        var showMultiSource by mutableStateOf(true)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.RUN,
                        tuningConfig = TuningConfig(
                            showStepLength = true,
                            showVerticalOscillation = true,
                            showGroundContactTime = true,
                            showVerticalRatio = true,
                            showGroundContactBalance = true
                        ),
                        selectedDistance = 500.0,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        hiddenCharts = setOf(
                            TelemetryChartKind.SPEED_PACE,
                            TelemetryChartKind.CADENCE,
                            TelemetryChartKind.HEART_RATE
                        ),
                        multiSensorOverlays = if (showMultiSource) overlays else emptyMap()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Toggle Polar H10 & ATT Fused on VO and GCT -> mean legends appear and scrub header updates
        composeTestRule.onNodeWithTag("multi_source_layers_button_VERTICAL_OSCILLATION").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Polar H10", substring = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_VERTICAL_OSCILLATION").assertIsDisplayed()

        composeTestRule.onNodeWithTag("multi_source_layers_button_GROUND_CONTACT_TIME").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(
            hasText("ATT Fused", substring = true) and hasText("ms)", substring = true)
        ).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_GROUND_CONTACT_TIME").assertIsDisplayed()

        // Toggle multi-source layers button also present on all 4 new charts
        composeTestRule.onNodeWithTag("multi_source_layers_button_STEP_LENGTH").assertIsDisplayed()
        composeTestRule.onNodeWithTag("multi_source_layers_button_VERTICAL_RATIO").assertIsDisplayed()
        composeTestRule.onNodeWithTag("multi_source_layers_button_GROUND_CONTACT_BALANCE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("multi_source_layers_button_TEMPERATURE").assertIsDisplayed()

        // Switch to single-source (empty overlays) -> all layer toggle buttons vanish cleanly
        composeTestRule.runOnIdle { showMultiSource = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_source_layers_button_VERTICAL_OSCILLATION").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_GROUND_CONTACT_TIME").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_STEP_LENGTH").assertDoesNotExist()
        composeTestRule.onNodeWithTag("multi_source_layers_button_TEMPERATURE").assertDoesNotExist()
    }

    @Test
    @Tst("TST-REV-028.3")
    fun verticalRatioFormBandsGctBalanceSymmetryStepLengthSpanAndNegativeTemp_mathAndOverrides() {
        // 1. Garmin 5-tier Vertical Ratio boundaries (< 6.1 | 6.1–7.4 | 7.5–8.6 | 8.7–10.1 | > 10.1%)
        assertEquals(1, RunningDynamicsChartMath.determineVerticalRatioBand(6.0))
        assertEquals(2, RunningDynamicsChartMath.determineVerticalRatioBand(6.1))
        assertEquals(2, RunningDynamicsChartMath.determineVerticalRatioBand(7.4))
        assertEquals(3, RunningDynamicsChartMath.determineVerticalRatioBand(7.5))
        assertEquals(3, RunningDynamicsChartMath.determineVerticalRatioBand(8.6))
        assertEquals(4, RunningDynamicsChartMath.determineVerticalRatioBand(8.7))
        assertEquals(4, RunningDynamicsChartMath.determineVerticalRatioBand(10.1))
        assertEquals(5, RunningDynamicsChartMath.determineVerticalRatioBand(10.2))

        val vrBands = RunningDynamicsChartMath.calculateVerticalRatioFormBands(5.0, 11.5, isDarkTheme = false)
        assertEquals(5, vrBands.size)
        assertEquals(TTColor.RunningFormFairBandTintLight, vrBands[3].color)

        val vrGradient = TelemetryZoneMath.buildMetricZoneGradientStops(
            metricType = TelemetryMetricType.VERTICAL_RATIO,
            zoneBands = vrBands,
            dataMin = 5.0,
            dataMax = 11.5,
            isDarkSurface = false,
            hasCustomColorOverride = false
        )
        assertTrue("VR default must produce 5-tier vertical gradient stops", vrGradient.size >= 8)
        val vrOverrideGradient = TelemetryZoneMath.buildMetricZoneGradientStops(
            metricType = TelemetryMetricType.VERTICAL_RATIO,
            zoneBands = vrBands,
            dataMin = 5.0,
            dataMax = 11.5,
            isDarkSurface = false,
            hasCustomColorOverride = true
        )
        assertTrue("VR custom color override must fall back to monochrome", vrOverrideGradient.isEmpty())
        assertNull(
            TelemetryZoneMath.resolveMetricZoneStrokeColor(
                metricType = TelemetryMetricType.VERTICAL_RATIO,
                value = 9.0,
                hrThresholds = null,
                powerThresholds = null,
                dfaA1ThresholdT1 = 0.75f,
                dfaA1ThresholdT2 = 0.50f,
                isDarkSurface = false,
                hasCustomColorOverride = true
            )
        )

        // 2. GCT Balance 50.0% center symmetry bands & P2/P98 IQR outlier clamping
        val gctbWithSpike = List(30) { 49.6 + (it % 5) * 0.2 } + listOf(72.0)
        val (balMin, balMax) = RunningDynamicsChartMath.calculateGroundContactBalanceYAxisBounds(gctbWithSpike)
        assertEquals(50.0, (balMin + balMax) / 2.0, 1e-6)
        assertTrue("Outlier spike 72% must be clamped by P2/P98 IQR: max=$balMax", balMax < 55.0)
        val symBands = RunningDynamicsChartMath.calculateGroundContactBalanceSymmetryBands(47.5, 52.5, isDarkTheme = false)
        assertEquals(5, symBands.size)
        assertEquals(listOf(50.0), RunningDynamicsChartMath.calculateGroundContactBalanceThresholdDashes(47.5, 52.5))

        // 3. Step Length sub-1.0 Metric span utilizes full canvas vertical height via mapTelemetryValueToY
        val slMetricBounds = RunningDynamicsChartMath.calculateStepLengthYAxisBounds(listOf(0.95, 1.05, 1.18, 1.24), MyUnits.METRIC)
        val slSpan = slMetricBounds.second - slMetricBounds.first
        assertTrue("Metric Step Length span should be compact (< 1.0 m) for typical runs: $slSpan", slSpan in 0.4..0.95)
        val topY = TelemetryZoneMath.mapTelemetryValueToY(slMetricBounds.second, slMetricBounds.first, slMetricBounds.second, 8f, 100f, false)
        val botY = TelemetryZoneMath.mapTelemetryValueToY(slMetricBounds.first, slMetricBounds.first, slMetricBounds.second, 8f, 100f, false)
        assertEquals(8f, topY, 0.01f)
        assertEquals(108f, botY, 0.01f)
        // Imperial conversion
        assertEquals(1.0 / BANALService.METER_PER_FOOT, resolveOverlayValueForChart(1.0, TelemetryMetricType.STEP_LENGTH, MyUnits.IMPERIAL)!!, 1e-5)

        // 4. Negative winter temperatures in °C and °F
        val winterC = List(25) { -8.0 + it * 0.2 } + listOf(42.0) // 42°C spike clamped by IQR
        val (tMinC, tMaxC) = RunningDynamicsChartMath.calculateTemperatureYAxisBounds(winterC, MyUnits.METRIC)
        assertTrue("Negative winter min must stay below 0 °C: $tMinC", tMinC <= -8.0)
        assertTrue("Temperature outlier spike must be clamped: $tMaxC", tMaxC < 10.0)
        assertEquals(14.0, resolveOverlayValueForChart(-10.0, TelemetryMetricType.TEMPERATURE, MyUnits.IMPERIAL)!!, 1e-5)
        assertEquals("-3.5 °C", formatOverlayScalarWithUnit(-3.5, TelemetryMetricType.TEMPERATURE, MyUnits.METRIC, locale = Locale.US))
        assertEquals("25.7 °F", formatOverlayScalarWithUnit(-3.5, TelemetryMetricType.TEMPERATURE, MyUnits.IMPERIAL, locale = Locale.US))
        assertEquals("-4°", TelemetryMetricUtils.formatYAxisValue(-4.0, TelemetryMetricType.TEMPERATURE, Locale.US))
        assertEquals("Ø -2.3°", TelemetryMetricUtils.formatAverageYAxisLabel(-2.3, TelemetryMetricType.TEMPERATURE, Locale.US))
        assertEquals("0°", TelemetryMetricUtils.formatYAxisValue(-0.01, TelemetryMetricType.TEMPERATURE, Locale.US))
    }

    @Test
    @Tst("TST-REV-028.4")
    fun fullScreenMapScrubberPanel_displaysAndSwitchesAllSixExtendedMetrics() {
        val path = buildExtendedPath(pointCount = 24)
        val available = resolveAvailableScrubberMetrics(path)
        var selected by mutableStateOf(FullScreenScrubberMetric.VERTICAL_RATIO)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    FullScreenWorkoutMapScrubberPanel(
                        path = path,
                        bSportType = BSportType.RUN,
                        availableMetrics = available,
                        selectedMetric = selected,
                        onSelectMetric = { selected = it },
                        isCollapsed = false,
                        onCollapsedChange = {},
                        selectedDistance = path[10].distance,
                        activeScrubPoint = path[10],
                        onDistanceSelected = {},
                        tuningConfig = TuningConfig(
                            showStepLength = true,
                            showVerticalOscillation = true,
                            showGroundContactTime = true,
                            showVerticalRatio = true,
                            showGroundContactBalance = true
                        )
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        for (metric in listOf(
            FullScreenScrubberMetric.VERTICAL_OSCILLATION,
            FullScreenScrubberMetric.GROUND_CONTACT_TIME,
            FullScreenScrubberMetric.STEP_LENGTH,
            FullScreenScrubberMetric.VERTICAL_RATIO,
            FullScreenScrubberMetric.GROUND_CONTACT_BALANCE,
            FullScreenScrubberMetric.TEMPERATURE
        )) {
            assertTrue("Expected $metric in available scrubber metrics", metric in available)
            composeTestRule.runOnIdle { selected = metric }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.activeMetricGraph(metric)).assertIsDisplayed()
            composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.READOUT_PILL).assertIsDisplayed()
        }
    }

    @Test
    @Tst("TST-REV-028.2", "TST-REV-028.4")
    fun renderVisualAuditScreenshots_lightDarkAmoledAndGermanPolishStressLocales() {
        val path = buildExtendedPath(pointCount = 48)
        val overlays = buildMultiSourceOverlays(path)
        val hiddenBase = setOf(
            TelemetryChartKind.SPEED_PACE,
            TelemetryChartKind.CADENCE,
            TelemetryChartKind.HEART_RATE
        )

        @Composable
        fun ExtendedChartsHarness(
            locale: Locale,
            fontScale: Float,
            darkTheme: Boolean,
            amoled: Boolean,
            testTag: String
        ) {
            val baseConfig = LocalConfiguration.current
            val localizedConfig = Configuration(baseConfig).apply {
                setLocales(LocaleList(locale))
            }
            val baseDensity = LocalDensity.current
            val baseContext = ApplicationProvider.getApplicationContext<Context>()
            val localizedContext = baseContext.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(baseDensity.density, fontScale),
                androidx.compose.ui.platform.LocalContext provides localizedContext
            ) {
                val content: @Composable () -> Unit = {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag(testTag)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            TelemetryChartStack(
                                path = path,
                                bSportType = BSportType.RUN,
                                tuningConfig = TuningConfig(
                                    showStepLength = true,
                                    showVerticalOscillation = true,
                                    showGroundContactTime = true,
                                    showVerticalRatio = true,
                                    showGroundContactBalance = true
                                ),
                                selectedDistance = 1800.0,
                                onDistanceSelected = {},
                                activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth(),
                                hiddenCharts = hiddenBase,
                                multiSensorOverlays = overlays
                            )
                        }
                    }
                }
                if (amoled) {
                    MaterialTheme(colorScheme = AmoledDarkColorScheme, content = content)
                } else {
                    ATrainingTrackerTheme(darkTheme = darkTheme, content = content)
                }
            }
        }

        // 1. EN Light (with VO & GCT multi-source overlays enabled!)
        var mode by mutableStateOf("en_light")
        composeTestRule.setContent {
            when (mode) {
                "en_light" -> ExtendedChartsHarness(Locale.US, 1.0f, darkTheme = false, amoled = false, testTag = "att10308_en_light")
                "de_dark" -> ExtendedChartsHarness(Locale.GERMANY, 1.3f, darkTheme = true, amoled = false, testTag = "att10308_de_dark")
                "pl_amoled" -> ExtendedChartsHarness(Locale("pl", "PL"), 1.3f, darkTheme = true, amoled = true, testTag = "att10308_pl_amoled")
                "de_config" -> {
                    val baseConfig = LocalConfiguration.current
                    val deConfig = Configuration(baseConfig).apply { setLocales(LocaleList(Locale.GERMANY)) }
                    val baseDensity = LocalDensity.current
                    val deContext = ApplicationProvider.getApplicationContext<Context>().createConfigurationContext(deConfig)
                    CompositionLocalProvider(
                        LocalConfiguration provides deConfig,
                        LocalDensity provides Density(baseDensity.density, 1.3f),
                        androidx.compose.ui.platform.LocalContext provides deContext
                    ) {
                        ATrainingTrackerTheme(darkTheme = false) {
                            Surface(modifier = Modifier.width(360.dp).testTag("att10308_de_config")) {
                                TelemetryChartsConfigSheetBody(
                                    availableKinds = listOf(
                                        TelemetryChartKind.SPEED_PACE,
                                        TelemetryChartKind.HEART_RATE,
                                        TelemetryChartKind.VERTICAL_OSCILLATION,
                                        TelemetryChartKind.GROUND_CONTACT_TIME,
                                        TelemetryChartKind.STEP_LENGTH,
                                        TelemetryChartKind.VERTICAL_RATIO,
                                        TelemetryChartKind.GROUND_CONTACT_BALANCE,
                                        TelemetryChartKind.TEMPERATURE
                                    ),
                                    chartOrder = DEFAULT_TELEMETRY_CHART_ORDER,
                                    hiddenCharts = emptySet(),
                                    isRunning = true,
                                    onToggleChartVisibility = {},
                                    onChartOrderChange = {},
                                    onResetOrder = {},
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        // Toggle Polar H10 + ATT Fused on VO so screenshot visibly proves multi-source overlay curves & legend
        composeTestRule.onNodeWithTag("multi_source_layers_button_VERTICAL_OSCILLATION").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Polar H10", substring = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ATT Fused", substring = true).performClick()
        composeTestRule.waitForIdle()
        val f1 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10308_en_light").captureToImage().asAndroidBitmap(),
            "ATT-10308_01_extended_charts_en_light.png"
        )
        assertTrue(f1.exists() && f1.length() > 10_000L)

        composeTestRule.runOnIdle { mode = "de_dark" }
        composeTestRule.waitForIdle()
        val f2 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10308_de_dark").captureToImage().asAndroidBitmap(),
            "ATT-10308_02_extended_charts_de_dark_130pct.png"
        )
        assertTrue(f2.exists() && f2.length() > 10_000L)

        composeTestRule.runOnIdle { mode = "pl_amoled" }
        composeTestRule.waitForIdle()
        val f3 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10308_pl_amoled").captureToImage().asAndroidBitmap(),
            "ATT-10308_03_extended_charts_pl_amoled_130pct.png"
        )
        assertTrue(f3.exists() && f3.length() > 10_000L)

        composeTestRule.runOnIdle { mode = "de_config" }
        composeTestRule.waitForIdle()
        val f4 = GoldenScreenshotOutput.saveBitmapPng(
            composeTestRule.onNodeWithTag("att10308_de_config").captureToImage().asAndroidBitmap(),
            "ATT-10308_04_config_sheet_de_light_130pct.png"
        )
        assertTrue(f4.exists() && f4.length() > 10_000L)
    }

    @Test
    @Tst("TST-REV-028.1", "TST-REV-028.3", "TST-REV-028.4")
    fun localizedGctBalanceLabels_threadThroughOverlayScrubberAndMetricUtilsFormatters() {
        val plLocale = Locale.forLanguageTag("pl")
        val frLocale = Locale.FRENCH

        // 1. formatOverlayScalarWithUnit & formatTelemetryHeaderWithOverlays (Polish L/P + French G/D)
        val plOverlayScalar = formatOverlayScalarWithUnit(
            rawValue = 50.8,
            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
            unit = MyUnits.METRIC,
            locale = plLocale,
            gctLeftLabel = "L",
            gctRightLabel = "P"
        )
        assertEquals("50,8% L / 49,2% P", plOverlayScalar)

        val frSeries = TelemetrySourceSeries(
            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
            columnName = "GROUND_CONTACT_BALANCE (HRM-Pro)",
            sourceName = "HRM-Pro",
            points = listOf(TelemetrySourcePoint(distance = 100.0, timeSec = 30L, value = 49.4)),
            meanValue = 49.4
        )
        val frOverlayHeader = formatTelemetryHeaderWithOverlays(
            baseHeading = "Équilibre temps contact sol",
            activePrimaryText = "50,6% G / 49,4% D",
            metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
            activeOverlays = listOf(frSeries),
            overlayScrubTarget = 100.0,
            isTimeDomain = false,
            unit = MyUnits.METRIC,
            locale = frLocale,
            gctLeftLabel = "G",
            gctRightLabel = "D"
        )
        assertTrue(
            "French overlay scrub header must localize G/D labels: $frOverlayHeader",
            frOverlayHeader.contains("HRM-Pro: 49,4% G / 50,6% D")
        )

        // 2. formatFullScreenScrubReadout (Polish L/P + French G/D + default EN L/R)
        val gctPoint = PathPoint(
            distance = 1200.0,
            latLng = LatLng(48.137, 11.575),
            timeSec = 360L,
            groundContactBalancePct = 51.2
        )
        val plScrub = formatFullScreenScrubReadout(
            point = gctPoint,
            selectedMetric = FullScreenScrubberMetric.GROUND_CONTACT_BALANCE,
            bSportType = BSportType.RUN,
            unit = MyUnits.METRIC,
            locale = plLocale,
            gctLeftLabel = "L",
            gctRightLabel = "P"
        )
        assertEquals("51,2% L / 48,8% P", plScrub.selectedMetricText)

        val frScrub = formatFullScreenScrubReadout(
            point = gctPoint,
            selectedMetric = FullScreenScrubberMetric.GROUND_CONTACT_BALANCE,
            bSportType = BSportType.RUN,
            unit = MyUnits.METRIC,
            locale = frLocale,
            gctLeftLabel = "G",
            gctRightLabel = "D"
        )
        assertEquals("51,2% G / 48,8% D", frScrub.selectedMetricText)

        val enDefaultScrub = formatFullScreenScrubReadout(
            point = gctPoint,
            selectedMetric = FullScreenScrubberMetric.GROUND_CONTACT_BALANCE,
            bSportType = BSportType.RUN,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals("51.2% L / 48.8% R", enDefaultScrub.selectedMetricText)

        // 3. TelemetryMetricUtils.formatValue (Polish L/P + French G/D + default EN L/R)
        val speedFormatter = com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter()
        val paceFormatter = com.atrainingtracker.banalservice.sensor.formater.PaceFormatter()
        assertEquals(
            "50,4% L / 49,6% P",
            TelemetryMetricUtils.formatValue(
                value = 50.4,
                metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                unit = MyUnits.METRIC,
                speedFormatter = speedFormatter,
                paceFormatter = paceFormatter,
                locale = plLocale,
                gctLeftLabel = "L",
                gctRightLabel = "P"
            )
        )
        assertEquals(
            "50,4% G / 49,6% D",
            TelemetryMetricUtils.formatValue(
                value = 50.4,
                metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                unit = MyUnits.METRIC,
                speedFormatter = speedFormatter,
                paceFormatter = paceFormatter,
                locale = frLocale,
                gctLeftLabel = "G",
                gctRightLabel = "D"
            )
        )
        assertEquals(
            "50.4% L / 49.6% R",
            TelemetryMetricUtils.formatValue(
                value = 50.4,
                metricType = TelemetryMetricType.GROUND_CONTACT_BALANCE,
                unit = MyUnits.METRIC,
                speedFormatter = speedFormatter,
                paceFormatter = paceFormatter,
                locale = Locale.US
            )
        )
    }
}
