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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * End-to-end unit, SQLite persistence symmetry, Compose UI, and `Rule 8.5` screenshot verification
 * tests for Aftermath Running Dynamics charts (`VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME`) in
 * [TelemetryChartStack] (`REQ-REV-025`, `TST-REV-025`, `ATT-9969`).
 */
// Linked test specs: TST-REV-025, TST-REV-025.1, TST-REV-025.2, TST-REV-025.3, TST-REV-025.4
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1400dp-xxhdpi")
class RunningDynamicsTelemetryChartsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
    }

    private fun buildRunningDynamicsPath(pointCount: Int = 48): List<PathPoint> = (0 until pointCount).map { idx ->
        val progress = idx.toDouble() / (pointCount - 1).coerceAtLeast(1)
        val voCm = (7.4 + sin(progress * 8.0) * 1.6 + progress * 1.1).coerceIn(5.8, 11.4)
        val gctMs = (224.0 + cos(progress * 6.5) * 24.0 + progress * 34.0).coerceIn(198.0, 308.0)
        PathPoint(
            distance = idx * 100.0,
            latLng = LatLng(48.1371 + idx * 0.0004, 11.5754 + idx * 0.0003),
            altitude = 520.0 + sin(progress * 4.0) * 12.0,
            timeSec = idx * 28L,
            hr = 148 + (sin(progress * 5.0) * 12.0).toInt(),
            speedMps = 3.45 + cos(progress * 4.0) * 0.25,
            cadence = 176 + (sin(progress * 4.0) * 4.0).toInt(),
            verticalOscillationCm = voCm,
            groundContactTimeMs = gctMs
        )
    }

    @Test
    @Tst("TST-REV-025.1")
    fun workoutRepository_loadsVerticalOscillationAndGroundContactTimeSymmetricallyAcrossAllThreeLoaders() = runBlocking {
        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val samplesManager = WorkoutSamplesDatabaseManager.getInstance(context)

        val rdBase = "att9969_rd_run"
        val legacyBase = "att9969_legacy_run"

        val rdWorkoutId = summariesManager.database.insert(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, rdBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Polar H10 Tempo Run")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 1)
            }
        )
        val legacyWorkoutId = summariesManager.database.insert(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FILE_BASE_NAME, legacyBase)
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_NAME, "Legacy Run Without RD")
                put(WorkoutSummariesDatabaseManager.WorkoutSummaries.FINISHED, 1)
            }
        )

        val rdTable = WorkoutSamplesDatabaseManager.getTableName(rdBase)
        val legacyTable = WorkoutSamplesDatabaseManager.getTableName(legacyBase)
        samplesManager.database.execSQL("DROP TABLE IF EXISTS $rdTable")
        samplesManager.database.execSQL("DROP TABLE IF EXISTS $legacyTable")

        samplesManager.database.execSQL(
            """
            CREATE TABLE $rdTable (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                TIME TEXT,
                TIME_ACTIVE INTEGER,
                DISTANCE_m REAL,
                LATITUDE REAL,
                LONGITUDE REAL,
                HR INTEGER,
                VERTICAL_OSCILLATION REAL,
                GROUND_CONTACT_TIME REAL
            )
            """.trimIndent()
        )
        samplesManager.database.execSQL(
            """
            CREATE TABLE $legacyTable (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                TIME TEXT,
                TIME_ACTIVE INTEGER,
                DISTANCE_m REAL,
                LATITUDE REAL,
                LONGITUDE REAL,
                HR INTEGER
            )
            """.trimIndent()
        )

        val expectedVo = listOf(7.8, 8.6, 9.4)
        val expectedGct = listOf(228.0, 245.0, 266.0)
        for (i in expectedVo.indices) {
            samplesManager.database.insert(
                rdTable,
                null,
                ContentValues().apply {
                    put("TIME_ACTIVE", i * 10L)
                    put("DISTANCE_m", i * 35.0)
                    put("LATITUDE", 48.137 + i * 0.0003)
                    put("LONGITUDE", 11.575 + i * 0.0003)
                    put("HR", 150 + i * 3)
                    put("VERTICAL_OSCILLATION", expectedVo[i])
                    put("GROUND_CONTACT_TIME", expectedGct[i])
                }
            )
            samplesManager.database.insert(
                legacyTable,
                null,
                ContentValues().apply {
                    put("TIME_ACTIVE", i * 10L)
                    put("DISTANCE_m", i * 35.0)
                    put("LATITUDE", 48.137 + i * 0.0003)
                    put("LONGITUDE", 11.575 + i * 0.0003)
                    put("HR", 145 + i * 2)
                }
            )
        }

        val repo = WorkoutRepository.getInstance(context)
        val gpsPoints = repo.getWorkoutTrackPoints(rdWorkoutId, TrackType.BEST)
        val tracklessPoints = repo.getWorkoutTelemetryPoints(rdWorkoutId)
        val detailBundle = repo.loadWorkoutDetailTelemetry(rdWorkoutId, BSportType.RUN)
        val bundleBestPoints = detailBundle.tracks[TrackType.BEST].orEmpty()

        assertEquals(3, gpsPoints.size)
        assertEquals(3, tracklessPoints.size)
        assertEquals(3, bundleBestPoints.size)

        for (i in expectedVo.indices) {
            assertEquals(expectedVo[i], gpsPoints[i].verticalOscillationCm!!, 1e-6)
            assertEquals(expectedGct[i], gpsPoints[i].groundContactTimeMs!!, 1e-6)
            assertEquals(expectedVo[i], tracklessPoints[i].verticalOscillationCm!!, 1e-6)
            assertEquals(expectedGct[i], tracklessPoints[i].groundContactTimeMs!!, 1e-6)
            assertEquals(expectedVo[i], bundleBestPoints[i].verticalOscillationCm!!, 1e-6)
            assertEquals(expectedGct[i], bundleBestPoints[i].groundContactTimeMs!!, 1e-6)
        }

        // Legacy workouts without VO/GCT columns remain completely unaffected (zero empty charts)
        val legacyPoints = repo.getWorkoutTrackPoints(legacyWorkoutId, TrackType.BEST)
        assertEquals(3, legacyPoints.size)
        assertTrue(legacyPoints.all { it.verticalOscillationCm == null && it.groundContactTimeMs == null })
        val legacyKinds = availableTelemetryChartKinds(legacyPoints, enableCriticalPowerModel = false)
        assertFalse(TelemetryChartKind.VERTICAL_OSCILLATION in legacyKinds)
        assertFalse(TelemetryChartKind.GROUND_CONTACT_TIME in legacyKinds)
        assertTrue(TelemetryChartKind.HEART_RATE in legacyKinds)
    }

    @Test
    @Tst("TST-REV-025.3")
    fun scalingFormattingAndPhysiologicalFormBands_supportMetricImperialAndOutlierClamping() {
        val origin = LatLng(0.0, 0.0)
        val sample = PathPoint(
            distance = 100.0,
            latLng = origin,
            timeSec = 30L,
            verticalOscillationCm = 8.89, // 3.5 in
            groundContactTimeMs = 242.4
        )
        val invalid = PathPoint(
            distance = 200.0,
            latLng = origin,
            timeSec = 60L,
            verticalOscillationCm = 0.0,
            groundContactTimeMs = Double.NaN
        )

        assertTrue(TelemetryMetricUtils.hasVerticalOscillationData(listOf(sample)))
        assertTrue(TelemetryMetricUtils.hasGroundContactTimeData(listOf(sample)))
        assertFalse(TelemetryMetricUtils.hasVerticalOscillationData(listOf(invalid)))
        assertFalse(TelemetryMetricUtils.hasGroundContactTimeData(listOf(invalid)))

        // Metric vs Imperial extraction & formatting
        assertEquals(8.89, TelemetryMetricUtils.extractMetricValue(sample, TelemetryMetricType.VERTICAL_OSCILLATION, MyUnits.METRIC)!!, 1e-6)
        assertEquals(
            8.89 / RunningDynamicsMath.CM_PER_INCH,
            TelemetryMetricUtils.extractMetricValue(sample, TelemetryMetricType.VERTICAL_OSCILLATION, MyUnits.IMPERIAL)!!,
            1e-6
        )
        assertEquals(242.4, TelemetryMetricUtils.extractMetricValue(sample, TelemetryMetricType.GROUND_CONTACT_TIME, MyUnits.METRIC)!!, 1e-6)
        assertEquals("8.9", TelemetryMetricUtils.formatYAxisValue(8.89, TelemetryMetricType.VERTICAL_OSCILLATION, Locale.US))
        assertEquals("8,9", TelemetryMetricUtils.formatYAxisValue(8.89, TelemetryMetricType.VERTICAL_OSCILLATION, Locale.GERMANY))
        assertEquals("242", TelemetryMetricUtils.formatYAxisValue(242.4, TelemetryMetricType.GROUND_CONTACT_TIME, Locale.US))
        assertEquals(
            "8.9 cm",
            TelemetryMetricUtils.formatValue(
                value = 8.89,
                metricType = TelemetryMetricType.VERTICAL_OSCILLATION,
                unit = MyUnits.METRIC,
                speedFormatter = SpeedFormatter(),
                paceFormatter = PaceFormatter(),
                locale = Locale.US
            )
        )
        assertEquals(
            "3.5 in",
            TelemetryMetricUtils.formatValue(
                value = 8.89 / RunningDynamicsMath.CM_PER_INCH,
                metricType = TelemetryMetricType.VERTICAL_OSCILLATION,
                unit = MyUnits.IMPERIAL,
                speedFormatter = SpeedFormatter(),
                paceFormatter = PaceFormatter(),
                locale = Locale.US
            )
        )
        assertEquals(
            "242 ms",
            TelemetryMetricUtils.formatValue(
                value = 242.4,
                metricType = TelemetryMetricType.GROUND_CONTACT_TIME,
                unit = MyUnits.METRIC,
                speedFormatter = SpeedFormatter(),
                paceFormatter = PaceFormatter(),
                locale = Locale.US
            )
        )
        assertEquals(
            8.89,
            resolveOverlayValueForChart(8.89, TelemetryMetricType.VERTICAL_OSCILLATION, MyUnits.METRIC)!!,
            1e-6
        )
        assertEquals(
            8.89 / RunningDynamicsMath.CM_PER_INCH,
            resolveOverlayValueForChart(8.89, TelemetryMetricType.VERTICAL_OSCILLATION, MyUnits.IMPERIAL)!!,
            1e-6
        )

        // Outlier-resilient bounds guard against brief walk/jump spikes
        val gctWithWalkSpike = List(30) { 230.0 + (it % 15) * 2.0 } + listOf(590.0)
        val (gctMin, gctMax) = RunningDynamicsChartMath.calculateGroundContactTimeYAxisBounds(gctWithWalkSpike)
        assertTrue("GCT upper bound should clamp isolated 590 ms walking spike: was $gctMax", gctMax <= 310.0)
        assertTrue("GCT lower bound should frame steady running range: was $gctMin", gctMin in 190.0..230.0)

        val voWithJumpSpike = List(30) { 7.6 + (it % 10) * 0.15 } + listOf(24.0)
        val (voMin, voMax) = RunningDynamicsChartMath.calculateVerticalOscillationYAxisBounds(voWithJumpSpike, MyUnits.METRIC)
        assertTrue("VO upper bound should clamp isolated 24 cm jump spike: was $voMax", voMax <= 12.0)
        assertTrue("VO lower bound should frame steady running range: was $voMin", voMin in 6.0..7.5)

        // 5-tier physiological form bands
        assertEquals(1, RunningDynamicsChartMath.determineVerticalOscillationBand(6.2, MyUnits.METRIC))
        assertEquals(2, RunningDynamicsChartMath.determineVerticalOscillationBand(7.5, MyUnits.METRIC))
        assertEquals(3, RunningDynamicsChartMath.determineVerticalOscillationBand(8.8, MyUnits.METRIC))
        assertEquals(4, RunningDynamicsChartMath.determineVerticalOscillationBand(10.2, MyUnits.METRIC))
        assertEquals(5, RunningDynamicsChartMath.determineVerticalOscillationBand(11.6, MyUnits.METRIC))

        assertEquals(1, RunningDynamicsChartMath.determineGroundContactTimeBand(202.0))
        assertEquals(2, RunningDynamicsChartMath.determineGroundContactTimeBand(225.0))
        assertEquals(3, RunningDynamicsChartMath.determineGroundContactTimeBand(255.0))
        assertEquals(4, RunningDynamicsChartMath.determineGroundContactTimeBand(285.0))
        assertEquals(5, RunningDynamicsChartMath.determineGroundContactTimeBand(318.0))

        val voBandsMetric = RunningDynamicsChartMath.calculateVerticalOscillationFormBands(MyUnits.METRIC, 5.0, 12.5, isDarkTheme = false)
        assertEquals(5, voBandsMetric.size)
        assertEquals(TTColor.RunningFormSuperiorLight, voBandsMetric[0].color)
        assertEquals(TTColor.RunningFormHighLight, voBandsMetric[4].color)

        val gctBandsDark = RunningDynamicsChartMath.calculateGroundContactTimeFormBands(190.0, 320.0, isDarkTheme = true)
        assertEquals(5, gctBandsDark.size)
        assertEquals(TTColor.RunningFormSuperiorDark, gctBandsDark[0].color)
        assertEquals(TTColor.RunningFormHighDark, gctBandsDark[4].color)
        assertEquals(listOf(210.0, 240.0, 270.0, 300.0), RunningDynamicsChartMath.calculateGroundContactTimeThresholdDashes(190.0, 320.0))
    }

    @Test
    @Tst("TST-REV-025.4")
    fun graphColorPreferences_providesDistinctDefaultsAndSharedMetricSensorKeysForRunningDynamics() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().clear().commit()

        assertEquals(TelemetryGraphColor.CYAN, TelemetryGraphColorPreferences.getDefaultColor(TelemetryMetricType.VERTICAL_OSCILLATION))
        assertEquals(TelemetryGraphColor.CYAN, TelemetryGraphColorPreferences.getDefaultColor(SensorType.VERTICAL_OSCILLATION))
        assertEquals(TelemetryGraphColor.CORAL, TelemetryGraphColorPreferences.getDefaultColor(TelemetryMetricType.GROUND_CONTACT_TIME))
        assertEquals(TelemetryGraphColor.CORAL, TelemetryGraphColorPreferences.getDefaultColor(SensorType.GROUND_CONTACT_TIME))
        assertEquals(
            TelemetryGraphColorPreferences.preferenceKey(TelemetryMetricType.VERTICAL_OSCILLATION),
            TelemetryGraphColorPreferences.preferenceKey(SensorType.VERTICAL_OSCILLATION)
        )
        assertEquals(
            TelemetryGraphColorPreferences.preferenceKey(TelemetryMetricType.GROUND_CONTACT_TIME),
            TelemetryGraphColorPreferences.preferenceKey(SensorType.GROUND_CONTACT_TIME)
        )

        TelemetryGraphColorPreferences.setGraphColor(prefs, TelemetryMetricType.VERTICAL_OSCILLATION, TelemetryGraphColor.MAGENTA)
        assertEquals(TelemetryGraphColor.MAGENTA, TelemetryGraphColorPreferences.getGraphColor(prefs, SensorType.VERTICAL_OSCILLATION))
        TelemetryGraphColorPreferences.resetGraphColor(prefs, TelemetryMetricType.VERTICAL_OSCILLATION)
        assertEquals(TelemetryGraphColor.CYAN, TelemetryGraphColorPreferences.getGraphColor(prefs, TelemetryMetricType.VERTICAL_OSCILLATION))
    }

    @Test
    @Tst("TST-REV-025.2")
    fun telemetryChartStack_rendersTogglesReordersAndSynchronizesRunningDynamicsCharts() {
        val path = buildRunningDynamicsPath()
        var domain by mutableStateOf(ProfileXAxisDomain.DISTANCE)
        var selectedDist by mutableStateOf<Double?>(1200.0)
        var hiddenCharts by mutableStateOf(emptySet<TelemetryChartKind>())
        var chartOrder by mutableStateOf(DEFAULT_TELEMETRY_CHART_ORDER)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.RUN,
                        tuningConfig = TuningConfig(),
                        selectedDistance = selectedDist,
                        onDistanceSelected = { selectedDist = it },
                        activeTelemetryDomain = domain,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        hiddenCharts = hiddenCharts,
                        onToggleChartVisibility = { kind ->
                            hiddenCharts = if (kind in hiddenCharts) hiddenCharts - kind else hiddenCharts + kind
                        },
                        chartOrder = chartOrder,
                        onChartOrderChange = { chartOrder = it },
                        onResetChartOrder = { chartOrder = DEFAULT_TELEMETRY_CHART_ORDER }
                    )
                }
            }
        }

        // Both charts present & display live scrub readouts in Distance domain
        composeTestRule.onNodeWithTag("telemetry_chart_section_VERTICAL_OSCILLATION").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_section_GROUND_CONTACT_TIME").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_header_title_VERTICAL_OSCILLATION").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_header_title_GROUND_CONTACT_TIME").assertIsDisplayed()

        // Toggle to Time domain and clear scrub selection -> headers switch to idle unit form cleanly
        composeTestRule.runOnIdle {
            domain = ProfileXAxisDomain.TIME
            selectedDist = null
        }
        composeTestRule.onNodeWithText("Vertical Oscillation (cm)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Ground Contact Time (ms)").assertIsDisplayed()

        // Open TelemetryChartsConfigSheet and toggle VO off, verify GCT remains visible
        composeTestRule.onNodeWithTag("charts_visibility_button").performClick()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.VERTICAL_OSCILLATION)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.VERTICAL_OSCILLATION)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.GROUND_CONTACT_TIME)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.GROUND_CONTACT_TIME)).assertIsDisplayed()

        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.VERTICAL_OSCILLATION)).performClick()
        assertTrue(TelemetryChartKind.VERTICAL_OSCILLATION in hiddenCharts)
        composeTestRule.onNodeWithTag("telemetry_chart_section_VERTICAL_OSCILLATION").assertDoesNotExist()
        composeTestRule.onNodeWithTag("telemetry_chart_section_GROUND_CONTACT_TIME").assertIsDisplayed()

        // Reorder GCT to top via moveTelemetryChartInOrder and verify order updates
        composeTestRule.runOnIdle {
            val available = availableTelemetryChartKinds(path, enableCriticalPowerModel = false)
            chartOrder = moveTelemetryChartInOrder(
                fullOrder = chartOrder,
                visibleAvailableOrder = available,
                fromAvailableIndex = available.indexOf(TelemetryChartKind.GROUND_CONTACT_TIME),
                toAvailableIndex = 0
            )
        }
        assertEquals(TelemetryChartKind.GROUND_CONTACT_TIME, chartOrder.first())
    }

    @Test
    @Tst("TST-REV-025.3")
    fun imperialVerticalOscillationBounds_guaranteeAtLeastOneInchSpanAndTopAxisAlignment() {
        val topPaddingPx = 24f
        val chartHeightPx = 160f

        val narrowRunInches = List(24) { idx ->
            val cm = 6.7 + (idx % 9) * 0.1 // 6.7..7.5 cm
            RunningDynamicsChartMath.verticalOscillationToDisplayUnit(cm, MyUnits.IMPERIAL)
        }
        val constantRunInches = List(20) {
            RunningDynamicsChartMath.verticalOscillationToDisplayUnit(6.6, MyUnits.IMPERIAL)
        }
        val lowEdgeInches = List(12) {
            RunningDynamicsChartMath.verticalOscillationToDisplayUnit(1.0, MyUnits.IMPERIAL)
        }

        for ((label, series) in listOf(
            "narrow 6.7..7.5 cm" to narrowRunInches,
            "constant 6.6 cm" to constantRunInches,
            "low edge 1.0 cm" to lowEdgeInches
        )) {
            val bounds = RunningDynamicsChartMath.calculateVerticalOscillationYAxisBounds(series, MyUnits.IMPERIAL)
            val span = bounds.second - bounds.first
            assertTrue(
                "Imperial VO span for $label must be >= 1.0 in to match TelemetryZoneMath.mapTelemetryValueToY: was $span ($bounds)",
                span >= 1.0
            )
            val topY = TelemetryZoneMath.mapTelemetryValueToY(
                value = bounds.second,
                dataMin = bounds.first,
                dataMax = bounds.second,
                topPaddingPx = topPaddingPx,
                chartHeightPx = chartHeightPx,
                isInverted = false
            )
            assertEquals("Top bound for $label must map directly to topPaddingPx", topPaddingPx, topY, 1e-4f)
        }
    }

    @Test
    @Tst("TST-REV-025.4")
    fun captureVisualVerificationScreenshots_lightDarkAmoledAndStressLocales() {
        val path = buildRunningDynamicsPath()
        val rdOnlyPath = path.map { pt ->
            pt.copy(hr = null, speedMps = null, cadence = null, altitude = null)
        }

        var captureMode by mutableStateOf(CaptureVariant.LIGHT_EN_SCRUB)

        composeTestRule.setContent {
            val variant = captureMode
            LocalizedHost(locale = variant.locale, fontScale = variant.fontScale) {
                ATrainingTrackerTheme(
                    darkTheme = variant.darkTheme,
                    amoled = variant.amoledDark,
                    setWindowColors = false
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("rd_capture_root")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        ) {
                            TelemetryChartStack(
                                path = rdOnlyPath,
                                bSportType = BSportType.RUN,
                                tuningConfig = TuningConfig(),
                                selectedDistance = variant.scrubDistance,
                                onDistanceSelected = {},
                                activeTelemetryDomain = variant.domain,
                                isTrackless = false,
                                zoomScale = 1.0f,
                                startDist = 0.0,
                                isPanMode = false,
                                onZoomChanged = { _, _ -> },
                                chartModifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        val variants = listOf(
            CaptureVariant.LIGHT_EN_SCRUB to "01_rd_charts_light_en_360dp.png",
            CaptureVariant.DARK_EN_IDLE to "02_rd_charts_dark_en_360dp.png",
            CaptureVariant.AMOLED_EN_TIME to "03_rd_charts_amoled_en_360dp.png",
            CaptureVariant.STRESS_DE_130 to "04_rd_charts_stress_de_360dp_130pct.png",
            CaptureVariant.STRESS_PL_130 to "05_rd_charts_stress_pl_360dp_130pct.png"
        )
        for ((variant, fileName) in variants) {
            composeTestRule.runOnIdle { captureMode = variant }
            composeTestRule.waitForIdle()
            val bmp = composeTestRule.onNodeWithTag("rd_capture_root").captureToImage().asAndroidBitmap()
            val outFile = GoldenScreenshotOutput.saveBitmapPng(
                bitmap = bmp,
                trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9969/screenshots/$fileName"
            )
            assertTrue("Captured screenshot must be non-empty: ${outFile.absolutePath}", outFile.length() > 1_000L)
        }
    }

    @Test
    @Tst("TST-REV-025.2")
    @Config(sdk = [34], application = Application::class, qualifiers = "de-rDE-w360dp-h900dp-xxhdpi", fontScale = 1.3f)
    fun captureConfigSheetStressLocaleDeScreenshot() {
        val path = buildRunningDynamicsPath()
        val availableKinds = availableTelemetryChartKinds(path, enableCriticalPowerModel = false)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("rd_sheet_capture_root")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        TelemetryChartsConfigSheetBody(
                            availableKinds = availableKinds,
                            chartOrder = DEFAULT_TELEMETRY_CHART_ORDER,
                            hiddenCharts = emptySet(),
                            isRunning = true,
                            onToggleChartVisibility = {},
                            onChartOrderChange = {},
                            onResetOrder = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Vertikale Oszillation").assertIsDisplayed()
        composeTestRule.onNodeWithText("Bodenkontaktzeit").assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.VERTICAL_OSCILLATION)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.GROUND_CONTACT_TIME)).assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("rd_sheet_capture_root").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9969/screenshots/06_rd_config_sheet_de_360dp_130pct.png"
        )
        assertTrue("Config sheet PNG must be non-empty", outFile.length() > 1_000L)
    }

    private enum class CaptureVariant(
        val locale: Locale,
        val fontScale: Float,
        val darkTheme: Boolean,
        val amoledDark: Boolean,
        val scrubDistance: Double?,
        val domain: ProfileXAxisDomain
    ) {
        LIGHT_EN_SCRUB(Locale.US, 1.0f, false, false, 1800.0, ProfileXAxisDomain.DISTANCE),
        DARK_EN_IDLE(Locale.US, 1.0f, true, false, null, ProfileXAxisDomain.DISTANCE),
        AMOLED_EN_TIME(Locale.US, 1.0f, true, true, 1200.0, ProfileXAxisDomain.TIME),
        STRESS_DE_130(Locale.GERMANY, 1.3f, false, false, null, ProfileXAxisDomain.DISTANCE),
        STRESS_PL_130(Locale.forLanguageTag("pl"), 1.3f, false, false, null, ProfileXAxisDomain.DISTANCE)
    }

    @Composable
    private fun LocalizedHost(
        locale: Locale,
        fontScale: Float,
        content: @Composable () -> Unit
    ) {
        val baseContext = LocalContext.current
        val baseConfig = LocalConfiguration.current
        val localizedConfig = remember(baseConfig, locale, fontScale) {
            Configuration(baseConfig).apply {
                setLocales(LocaleList(locale))
                this.fontScale = fontScale
            }
        }
        val localizedContext = remember(baseContext, localizedConfig) {
            baseContext.createConfigurationContext(localizedConfig)
        }
        val baseDensity = LocalDensity.current
        val scaledDensity = remember(baseDensity, fontScale) {
            Density(density = baseDensity.density, fontScale = fontScale)
        }
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides localizedConfig,
            LocalDensity provides scaledDensity
        ) {
            content()
        }
    }
}
