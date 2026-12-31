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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardSnapshot
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutMapScrubberPanel
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutScrubberTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsMetricRange
import com.atrainingtracker.trainingtracker.ui.aftermath.RunningDynamicsSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.fromWorkoutState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
import com.atrainingtracker.trainingtracker.ui.aftermath.applyLiveSnapshot
import com.atrainingtracker.trainingtracker.ui.aftermath.filterVisibleRunningDynamics
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.RunningDynamicsSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.components.workoutextrema.ExtremaDataRow
import com.atrainingtracker.trainingtracker.ui.map.FullScreenScrubberMetric
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartKind
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartStack
import com.atrainingtracker.trainingtracker.ui.map.TelemetryChartsConfigTestTags
import com.atrainingtracker.trainingtracker.ui.map.availableTelemetryChartKinds
import com.atrainingtracker.trainingtracker.ui.map.resolveAvailableScrubberMetrics
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.RunningDynamicsMetricInfoContent
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.RunningDynamicsMetricItem
import com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.RunningDynamicsSection
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.editsensorfield.shouldIncludeSensorType
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.util.Locale

/**
 * Comprehensive verification suite for Expert Settings Running Dynamics per-metric display toggles,
 * inline summaries, educational `(i)` info sheet, reactive 4-surface display gating, and `Rule 8.5`
 * `en` & `de` (`360.dp`, `1.3x`) screenshots (`ATT-10486`, `REQ-SET-152`, `TST-SET-152.1`..`.4`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h2000dp-xxhdpi")
class RunningDynamicsSettingsAndGatingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun appContext(): Context = ApplicationProvider.getApplicationContext()

    private fun allEnabledConfig(): TuningConfig = TuningConfig(
        showStepLength = true,
        showVerticalOscillation = true,
        showGroundContactTime = true,
        showVerticalRatio = true,
        showGroundContactBalance = true
    )

    private fun allDisabledConfig(): TuningConfig = TuningConfig(
        showStepLength = false,
        showVerticalOscillation = false,
        showGroundContactTime = false,
        showVerticalRatio = false,
        showGroundContactBalance = false
    )

    private fun sampleAllRdSummary(): RunningDynamicsSummary = RunningDynamicsSummary(
        stepLengthM = RunningDynamicsMetricRange(avg = 1.18, min = 0.94, max = 1.34),
        verticalOscillationCm = RunningDynamicsMetricRange(avg = 7.6, min = 6.2, max = 9.1),
        verticalRatioPct = RunningDynamicsMetricRange(avg = 6.4, min = 5.4, max = 8.1),
        groundContactTimeMs = RunningDynamicsMetricRange(avg = 232.0, min = 204.0, max = 268.0),
        groundContactBalancePct = RunningDynamicsMetricRange(avg = 51.2, min = 49.6, max = 52.1)
    )

    private fun sampleAllRdExtremaRows(): List<ExtremaDataRow> = listOf(
        ExtremaDataRow(sensorLabel = "HR", unitLabel = "bpm", minValue = "128", avgValue = "152", maxValue = "176", sensorType = SensorType.HR),
        ExtremaDataRow(sensorLabel = "Pace", unitLabel = "min/km", minValue = "4:20", avgValue = "4:55", maxValue = "5:30", sensorType = SensorType.PACE_spm),
        ExtremaDataRow(sensorLabel = "Step Len.", unitLabel = "m", minValue = "0.95", avgValue = "1.18", maxValue = "1.34", sensorType = SensorType.STEP_LENGTH),
        ExtremaDataRow(sensorLabel = "Vert. Osc.", unitLabel = "cm", minValue = "6.2", avgValue = "7.6", maxValue = "9.1", sensorType = SensorType.VERTICAL_OSCILLATION),
        ExtremaDataRow(sensorLabel = "GCT", unitLabel = "ms", minValue = "204", avgValue = "232", maxValue = "268", sensorType = SensorType.GROUND_CONTACT_TIME),
        ExtremaDataRow(sensorLabel = "Vert. Ratio", unitLabel = "%", minValue = "5.4", avgValue = "6.4", maxValue = "8.1", sensorType = SensorType.VERTICAL_RATIO),
        ExtremaDataRow(sensorLabel = "GCT Bal.", unitLabel = "%", minValue = "49.6", avgValue = "51.2", maxValue = "52.1", sensorType = SensorType.GROUND_CONTACT_BALANCE)
    )

    private fun sampleAllRdPath(): List<PathPoint> = listOf(
        PathPoint(
            distance = 0.0,
            latLng = LatLng(48.137, 11.575),
            altitude = 520.0,
            timeSec = 0L,
            hr = 145,
            speedMps = 3.5,
            cadence = 176,
            verticalOscillationCm = 7.4,
            groundContactTimeMs = 228.0,
            stepLengthM = 1.15,
            verticalRatioPct = 6.4,
            groundContactBalancePct = 50.6
        ),
        PathPoint(
            distance = 500.0,
            latLng = LatLng(48.141, 11.580),
            altitude = 528.0,
            timeSec = 140L,
            hr = 154,
            speedMps = 3.6,
            cadence = 178,
            verticalOscillationCm = 7.9,
            groundContactTimeMs = 236.0,
            stepLengthM = 1.21,
            verticalRatioPct = 6.6,
            groundContactBalancePct = 51.4
        ),
        PathPoint(
            distance = 1000.0,
            latLng = LatLng(48.146, 11.586),
            altitude = 532.0,
            timeSec = 278L,
            hr = 158,
            speedMps = 3.55,
            cadence = 177,
            verticalOscillationCm = 7.6,
            groundContactTimeMs = 232.0,
            stepLengthM = 1.18,
            verticalRatioPct = 6.5,
            groundContactBalancePct = 51.0
        )
    )

    private fun sampleWorkout(
        finished: Boolean = true,
        rdSummary: RunningDynamicsSummary? = sampleAllRdSummary(),
        extremaRows: List<ExtremaDataRow> = sampleAllRdExtremaRows()
    ): WorkoutData = WorkoutData(
        id = 701L,
        finished = finished,
        fileBaseName = "run_rd_gating",
        workoutName = "Morning RD Run",
        sportId = 2L,
        sportName = "Run",
        bSportType = BSportType.RUN,
        startTimeS = 1797000000L,
        formattedDate = "2026-12-14",
        formattedTime = "07:00",
        localDateTime = LocalDateTime.of(2026, 12, 14, 7, 0),
        equipmentName = "Pegasus",
        equipmentId = 1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 5_000.0,
        maxDisplacement = 2_500.0,
        activeTimeSec = 1400L,
        totalTimeSec = 1420L,
        avgSpeedMps = 3.57,
        ascentMeters = 30L,
        descentMeters = 28L,
        minAltitude = 520.0,
        maxAltitude = 535.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Run",
        runningDynamicsSummary = rdSummary,
        extremaRows = extremaRows
    )

    @Test
    @Tst("TST-SET-152.1")
    fun tuningConfigDefaults_persistenceRoundTripAndFactoryReset_honorRunningDynamicsDefaults() = runBlocking {
        val defaultConfig = TuningConfig()
        assertTrue(defaultConfig.showStepLength)
        assertTrue(defaultConfig.showVerticalOscillation)
        assertFalse(defaultConfig.showGroundContactTime)
        assertFalse(defaultConfig.showVerticalRatio)
        assertFalse(defaultConfig.showGroundContactBalance)

        val fakeStore = InMemoryPreferencesDataStore()
        val repo = TuningPreferencesDataStore.createForTesting(
            context = appContext(),
            testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            dataStoreOverride = fakeStore
        )

        val initial = repo.tuningConfigFlow.first()
        assertTrue(initial.showStepLength)
        assertTrue(initial.showVerticalOscillation)
        assertFalse(initial.showGroundContactTime)
        assertFalse(initial.showVerticalRatio)
        assertFalse(initial.showGroundContactBalance)

        // Flip every flag away from default, persist, and verify round-trip
        repo.saveTuningConfig(
            initial.copy(
                showStepLength = false,
                showVerticalOscillation = false,
                showGroundContactTime = true,
                showVerticalRatio = true,
                showGroundContactBalance = true
            )
        )
        val updated = repo.tuningConfigFlow.first()
        assertFalse(updated.showStepLength)
        assertFalse(updated.showVerticalOscillation)
        assertTrue(updated.showGroundContactTime)
        assertTrue(updated.showVerticalRatio)
        assertTrue(updated.showGroundContactBalance)

        // Global Reset to Defaults restores exact factory defaults
        repo.resetToDefaults()
        val reset = repo.tuningConfigFlow.first()
        assertTrue(reset.showStepLength)
        assertTrue(reset.showVerticalOscillation)
        assertFalse(reset.showGroundContactTime)
        assertFalse(reset.showVerticalRatio)
        assertFalse(reset.showGroundContactBalance)
    }

    @Test
    @Tst("TST-SET-152.2")
    fun expertSettingsRunningDynamicsSection_displaysDefaultsSummariesTogglesAndInfoSheets() {
        val context = appContext()
        val defaultSubtitle = TuningSubtitleFormatter.formatRunningDynamicsSubtitle(
            showStepLength = true,
            showVerticalOscillation = true,
            showGroundContactTime = false,
            showVerticalRatio = false,
            showGroundContactBalance = false,
            context = context
        )
        assertTrue(defaultSubtitle.contains(context.getString(R.string.step_length_short)))
        assertTrue(defaultSubtitle.contains(context.getString(R.string.vertical_oscillation_short)))
        assertFalse(defaultSubtitle.contains(context.getString(R.string.ground_contact_time_short)))

        val noneSubtitle = TuningSubtitleFormatter.formatRunningDynamicsSubtitle(
            showStepLength = false,
            showVerticalOscillation = false,
            showGroundContactTime = false,
            showVerticalRatio = false,
            showGroundContactBalance = false,
            context = context
        )
        assertEquals(context.getString(R.string.tuning_rd_none_enabled), noneSubtitle)

        var showStep by mutableStateOf(true)
        var showVo by mutableStateOf(true)
        var showGct by mutableStateOf(false)
        var showVr by mutableStateOf(false)
        var showBal by mutableStateOf(false)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    RunningDynamicsSection(
                        showStepLength = showStep,
                        onShowStepLengthChange = { showStep = it },
                        showVerticalOscillation = showVo,
                        onShowVerticalOscillationChange = { showVo = it },
                        showGroundContactTime = showGct,
                        onShowGroundContactTimeChange = { showGct = it },
                        showVerticalRatio = showVr,
                        onShowVerticalRatioChange = { showVr = it },
                        showGroundContactBalance = showBal,
                        onShowGroundContactBalanceChange = { showBal = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        fun switchIn(metric: RunningDynamicsMetricItem) =
            composeTestRule.onNode(
                switchRole and hasAnyAncestor(hasTestTag("rd_toggle_item_${metric.name}"))
            )

        // AC1: Fresh defaults — Step Length & VO ON, others OFF
        switchIn(RunningDynamicsMetricItem.STEP_LENGTH).assertIsOn()
        switchIn(RunningDynamicsMetricItem.VERTICAL_OSCILLATION).assertIsOn()
        switchIn(RunningDynamicsMetricItem.GROUND_CONTACT_TIME).assertIsOff()
        switchIn(RunningDynamicsMetricItem.VERTICAL_RATIO).assertIsOff()
        switchIn(RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE).assertIsOff()

        // Inline novice-friendly summaries displayed
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_step_length_summary)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_vertical_oscillation_summary)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_ground_contact_time_summary)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_vertical_ratio_summary)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_ground_contact_balance_summary)).assertIsDisplayed()

        // Interactive toggling updates state cleanly
        switchIn(RunningDynamicsMetricItem.GROUND_CONTACT_TIME).performClick()
        composeTestRule.waitForIdle()
        assertTrue(showGct)
        switchIn(RunningDynamicsMetricItem.GROUND_CONTACT_TIME).assertIsOn()

        // AC5: Tapping (i) opens educational info sheet with ranges & display-only guarantee
        composeTestRule.onNodeWithTag("rd_info_button_${RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE.name}")
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("rd_info_content_${RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE.name}")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_info_gct_balance_ranges))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.tuning_rd_info_section_display_only_title))
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("rd_info_sheet_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rd_info_content_${RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE.name}")
            .assertDoesNotExist()
    }

    @Test
    @Tst("TST-SET-152.3")
    fun fourSurfaces_reactivelyGateRunningDynamicsAcrossDefaultsTogglingAndAllOff() {
        // 1. Extrema Table filtering (pure + LiveWorkoutCardOverlay)
        val allRows = sampleAllRdExtremaRows()
        val defaultFilteredRows = allRows.filterVisibleRunningDynamics(TuningConfig())
        assertEquals(
            listOf(SensorType.HR, SensorType.PACE_spm, SensorType.STEP_LENGTH, SensorType.VERTICAL_OSCILLATION),
            defaultFilteredRows.map { it.sensorType }
        )

        val liveWorkout = sampleWorkout(finished = false)
        val liveOverlay = applyLiveSnapshot(
            workoutData = liveWorkout,
            snapshot = LiveWorkoutCardSnapshot(workoutId = liveWorkout.id, avgHeartRateBpm = 155.0),
            tuningConfig = TuningConfig()
        )
        assertEquals(
            listOf(SensorType.HR, SensorType.PACE_spm, SensorType.STEP_LENGTH, SensorType.VERTICAL_OSCILLATION),
            liveOverlay.extremaRows.map { it.sensorType }
        )

        val gctAndBalOn = TuningConfig(showGroundContactTime = true, showGroundContactBalance = true)
        assertEquals(
            listOf(
                SensorType.HR,
                SensorType.PACE_spm,
                SensorType.STEP_LENGTH,
                SensorType.VERTICAL_OSCILLATION,
                SensorType.GROUND_CONTACT_TIME,
                SensorType.GROUND_CONTACT_BALANCE
            ),
            allRows.filterVisibleRunningDynamics(gctAndBalOn).map { it.sensorType }
        )

        val noneRows = allRows.filterVisibleRunningDynamics(allDisabledConfig())
        assertEquals(listOf(SensorType.HR, SensorType.PACE_spm), noneRows.map { it.sensorType })

        // 2. RunningDynamicsSummary & WorkoutDetailSectionAvailability
        val fullSummary = sampleAllRdSummary()
        val defaultSummary = fullSummary.filterVisible(TuningConfig())
        assertNotNull(defaultSummary)
        assertNotNull(defaultSummary!!.stepLengthM)
        assertNotNull(defaultSummary.verticalOscillationCm)
        assertNull(defaultSummary.groundContactTimeMs)
        assertNull(defaultSummary.verticalRatioPct)
        assertNull(defaultSummary.groundContactBalancePct)

        assertNull(fullSummary.filterVisible(allDisabledConfig()))
        val gctOnlySummary = RunningDynamicsSummary(
            groundContactTimeMs = RunningDynamicsMetricRange(avg = 230.0, min = 210.0, max = 250.0)
        )
        assertNull(
            "Summary with only disabled GCT must return null under defaults",
            gctOnlySummary.filterVisible(TuningConfig())
        )
        val availAllOff = WorkoutDetailSectionAvailability.fromWorkoutState(
            workoutData = sampleWorkout(),
            showMap = false,
            hasGpsTrack = false,
            hasTracklessAltitude = false,
            hasAltitudeData = false,
            hasTelemetrySeries = false,
            hasZonesData = false,
            hasLapsData = false,
            tuningConfig = allDisabledConfig()
        )
        assertFalse("RD section availability must be false when all 5 metrics are OFF", availAllOff.hasRunningDynamics)

        // 3. Telemetry Charts & Full-Screen Scrubber
        val path = sampleAllRdPath()
        val defaultChartKinds = availableTelemetryChartKinds(path, TuningConfig())
        assertTrue(TelemetryChartKind.STEP_LENGTH in defaultChartKinds)
        assertTrue(TelemetryChartKind.VERTICAL_OSCILLATION in defaultChartKinds)
        assertFalse(TelemetryChartKind.GROUND_CONTACT_TIME in defaultChartKinds)
        assertFalse(TelemetryChartKind.VERTICAL_RATIO in defaultChartKinds)
        assertFalse(TelemetryChartKind.GROUND_CONTACT_BALANCE in defaultChartKinds)

        val enabledChartKinds = availableTelemetryChartKinds(path, gctAndBalOn)
        assertTrue(TelemetryChartKind.GROUND_CONTACT_TIME in enabledChartKinds)
        assertTrue(TelemetryChartKind.GROUND_CONTACT_BALANCE in enabledChartKinds)
        assertFalse(TelemetryChartKind.VERTICAL_RATIO in enabledChartKinds)

        val offChartKinds = availableTelemetryChartKinds(path, allDisabledConfig())
        assertTrue(
            listOf(
                TelemetryChartKind.STEP_LENGTH,
                TelemetryChartKind.VERTICAL_OSCILLATION,
                TelemetryChartKind.GROUND_CONTACT_TIME,
                TelemetryChartKind.VERTICAL_RATIO,
                TelemetryChartKind.GROUND_CONTACT_BALANCE
            ).none { it in offChartKinds }
        )

        val defaultScrubber = resolveAvailableScrubberMetrics(path, TuningConfig())
        assertTrue(FullScreenScrubberMetric.STEP_LENGTH in defaultScrubber)
        assertTrue(FullScreenScrubberMetric.VERTICAL_OSCILLATION in defaultScrubber)
        assertFalse(FullScreenScrubberMetric.GROUND_CONTACT_TIME in defaultScrubber)
        assertFalse(FullScreenScrubberMetric.VERTICAL_RATIO in defaultScrubber)
        assertFalse(FullScreenScrubberMetric.GROUND_CONTACT_BALANCE in defaultScrubber)

        // 4. Cockpit Sensor Picker (`shouldIncludeSensorType`)
        assertTrue(
            shouldIncludeSensorType(
                type = SensorType.STEP_LENGTH,
                initialSensorType = SensorType.SPEED_mps,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false
            )
        )
        assertTrue(
            shouldIncludeSensorType(
                type = SensorType.VERTICAL_OSCILLATION,
                initialSensorType = SensorType.SPEED_mps,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false
            )
        )
        assertFalse(
            shouldIncludeSensorType(
                type = SensorType.GROUND_CONTACT_TIME,
                initialSensorType = SensorType.SPEED_mps,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false
            )
        )
        assertFalse(
            shouldIncludeSensorType(
                type = SensorType.VERTICAL_RATIO,
                initialSensorType = SensorType.SPEED_mps,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false
            )
        )
        assertFalse(
            shouldIncludeSensorType(
                type = SensorType.GROUND_CONTACT_BALANCE,
                initialSensorType = SensorType.SPEED_mps,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false
            )
        )
        // Pre-existing saved tile configured with a disabled RD metric remains safely preserved
        assertTrue(
            shouldIncludeSensorType(
                type = SensorType.GROUND_CONTACT_BALANCE,
                initialSensorType = SensorType.GROUND_CONTACT_BALANCE,
                enableCogganPowerMetrics = true,
                enableCriticalPowerModel = false,
                showGroundContactBalance = false
            )
        )
    }

    @Test
    @Tst("TST-SET-152.3")
    fun aftermathComposeUi_reactsImmediatelyWhenRunningDynamicsTogglesChange() {
        var config by mutableStateOf(TuningConfig())
        val workout = sampleWorkout()
        val path = sampleAllRdPath()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RunningDynamicsSummaryCard(
                            summary = workout.runningDynamicsSummary,
                            workoutId = workout.id,
                            unitOverride = MyUnits.METRIC,
                            tuningConfig = config
                        )
                        TelemetryChartStack(
                            path = path,
                            bSportType = BSportType.RUN,
                            tuningConfig = config,
                            selectedDistance = null,
                            onDistanceSelected = {},
                            activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                            isTrackless = false,
                            zoomScale = 1.0f,
                            startDist = 0.0,
                            isPanMode = false,
                            onZoomChanged = { _, _ -> },
                            chartModifier = Modifier.fillMaxWidth()
                        )
                        FullScreenWorkoutMapScrubberPanel(
                            path = path,
                            bSportType = BSportType.RUN,
                            availableMetrics = resolveAvailableScrubberMetrics(path, config),
                            selectedMetric = FullScreenScrubberMetric.ELEVATION,
                            onSelectMetric = {},
                            isCollapsed = false,
                            onCollapsedChange = {},
                            selectedDistance = null,
                            activeScrubPoint = null,
                            onDistanceSelected = {},
                            tuningConfig = config
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // AC2: Default — Step Length & VO visible; GCT, VR, GCT Balance hidden across card, charts, scrubber
        composeTestRule.onNodeWithTag("rd_tile_step_length").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_vertical_oscillation").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_tile_ground_contact_time").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rd_tile_vertical_ratio").assertDoesNotExist()
        composeTestRule.onNodeWithTag("rd_gct_balance_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("telemetry_chart_section_STEP_LENGTH").assertExists()
        composeTestRule.onNodeWithTag("telemetry_chart_section_VERTICAL_OSCILLATION").assertExists()
        composeTestRule.onNodeWithTag("telemetry_chart_section_GROUND_CONTACT_TIME").assertDoesNotExist()
        composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.metricChip(FullScreenScrubberMetric.STEP_LENGTH))
            .assertExists()
        composeTestRule.onNodeWithTag(
            FullScreenWorkoutScrubberTestTags.metricChip(FullScreenScrubberMetric.GROUND_CONTACT_TIME)
        ).assertDoesNotExist()

        // Open Visible Charts sheet -> GCT is excluded from selector
        composeTestRule.onNodeWithTag("charts_visibility_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.STEP_LENGTH))
            .assertExists()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.GROUND_CONTACT_TIME))
            .assertDoesNotExist()
        // Dismiss config sheet by toggling config on next assertion after closing via confirm
        composeTestRule.onNodeWithText(appContext().getString(android.R.string.ok)).performClick()
        composeTestRule.waitForIdle()

        // AC3: Enable GCT & GCT Balance -> immediately revealed with historical data intact
        composeTestRule.runOnIdle {
            config = config.copy(showGroundContactTime = true, showGroundContactBalance = true)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("rd_tile_ground_contact_time").assertIsDisplayed()
        composeTestRule.onNodeWithTag("rd_gct_balance_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("telemetry_chart_section_GROUND_CONTACT_TIME").assertExists()
        composeTestRule.onNodeWithTag("telemetry_chart_section_GROUND_CONTACT_BALANCE").assertExists()
        composeTestRule.onNodeWithTag(
            FullScreenWorkoutScrubberTestTags.metricChip(FullScreenScrubberMetric.GROUND_CONTACT_TIME)
        ).assertExists()

        // AC6: Turn all 5 OFF -> RunningDynamicsSummaryCard hides completely & no RD charts/scrubber chips
        composeTestRule.runOnIdle {
            config = allDisabledConfig()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("telemetry_chart_section_STEP_LENGTH").assertDoesNotExist()
        composeTestRule.onNodeWithTag("telemetry_chart_section_VERTICAL_OSCILLATION").assertDoesNotExist()
        composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.metricChip(FullScreenScrubberMetric.STEP_LENGTH))
            .assertDoesNotExist()
    }

    @Test
    @Tst("TST-SET-152.3")
    fun workoutDetailTabbedContent_hidesExtremaRdRowsAndRdCardWhenAllOff() {
        val workout = sampleWorkout()
        var config by mutableStateOf(TuningConfig())

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val availability = WorkoutDetailSectionAvailability.fromWorkoutState(
                    workoutData = workout,
                    showMap = false,
                    hasGpsTrack = false,
                    hasTracklessAltitude = false,
                    hasAltitudeData = false,
                    hasTelemetrySeries = false,
                    hasZonesData = false,
                    hasLapsData = false,
                    hasPhotos = false,
                    tuningConfig = config
                )
                WorkoutDetailTabbedContent(
                    workoutData = workout,
                    tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                    availability = availability,
                    detailPreferences = WorkoutDetailPreferences(showPhotoAddButton = false),
                    tuningConfig = config,
                    activeScrubPath = null,
                    hasAltitudeData = false,
                    splitChartData = null,
                    selectedLapNr = null,
                    onSelectLapNr = {},
                    hrZoneDistribution = null,
                    powerZoneDistribution = null,
                    effectiveHrZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    effectivePowerZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    onHrZoneDisplayModeChange = {},
                    onPowerZoneDisplayModeChange = {},
                    useStatusBarsPadding = false,
                    onClusterClick = null,
                    onEditWorkout = null,
                    headerActions = {},
                    onOpenTabsConfig = {},
                    mapContent = {},
                    mapOverlay = {},
                    photosOverride = emptyList()
                )
            }
        }
        composeTestRule.waitForIdle()

        // Default: Step Len. & Vert. Osc. present in Extrema; GCT & GCT Bal. hidden
        composeTestRule.onNodeWithText("Step Len.").assertExists()
        composeTestRule.onNodeWithText("Vert. Osc.").assertExists()
        composeTestRule.onNodeWithText("GCT").assertDoesNotExist()
        composeTestRule.onNodeWithText("GCT Bal.").assertDoesNotExist()

        // All 5 OFF: RD card hidden AND no RD rows in Extrema table (HR & Pace remain)
        composeTestRule.runOnIdle { config = allDisabledConfig() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("running_dynamics_summary_card").assertDoesNotExist()
        composeTestRule.onNodeWithText("Step Len.").assertDoesNotExist()
        composeTestRule.onNodeWithText("Vert. Osc.").assertDoesNotExist()
        composeTestRule.onNodeWithText("HR").assertExists()
    }

    @Test
    @Tst("TST-SET-152.4")
    fun captureRunningDynamicsSettingsScreenshot_enLight360dp() {
        captureSectionAndInfoSheet(
            locale = Locale.ENGLISH,
            fontScale = 1.0f,
            darkTheme = false,
            fileName = "ATT-10486_rd_settings_en_360dp.png",
            tag = "capture_rd_en"
        )
    }

    @Test
    @Tst("TST-SET-152.4")
    fun captureRunningDynamicsSettingsScreenshot_deStress360dp130pct() {
        captureSectionAndInfoSheet(
            locale = Locale.GERMAN,
            fontScale = 1.3f,
            darkTheme = false,
            fileName = "ATT-10486_rd_settings_de_360dp_130pct.png",
            tag = "capture_rd_de"
        )
    }

    @Test
    @Tst("TST-SET-152.4")
    fun captureRunningDynamicsSettingsScreenshot_deDark360dp() {
        captureSectionAndInfoSheet(
            locale = Locale.GERMAN,
            fontScale = 1.0f,
            darkTheme = true,
            fileName = "ATT-10486_rd_settings_de_dark_360dp.png",
            tag = "capture_rd_de_dark"
        )
    }

    private fun captureSectionAndInfoSheet(
        locale: Locale,
        fontScale: Float,
        darkTheme: Boolean,
        fileName: String,
        tag: String
    ) {
        val baseContext = appContext()
        val localizedConfig = Configuration(baseContext.resources.configuration).apply {
            setLocales(LocaleList(locale))
            this.fontScale = fontScale
        }
        val localizedContext = baseContext.createConfigurationContext(localizedConfig)

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalContext provides localizedContext,
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme(darkTheme = darkTheme, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag(tag)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TuningAccordionSection(
                                icon = Icons.AutoMirrored.Filled.DirectionsRun,
                                title = stringResource(R.string.tuning_cat_running_dynamics),
                                subtitle = TuningSubtitleFormatter.formatRunningDynamicsSubtitle(
                                    showStepLength = true,
                                    showVerticalOscillation = true,
                                    showGroundContactTime = false,
                                    showVerticalRatio = false,
                                    showGroundContactBalance = false,
                                    context = localizedContext
                                ),
                                isExpanded = true,
                                onToggle = {}
                            ) {
                                RunningDynamicsSection(
                                    showStepLength = true,
                                    onShowStepLengthChange = {},
                                    showVerticalOscillation = true,
                                    onShowVerticalOscillationChange = {},
                                    showGroundContactTime = false,
                                    onShowGroundContactTimeChange = {},
                                    showVerticalRatio = false,
                                    onShowVerticalRatioChange = {},
                                    showGroundContactBalance = false,
                                    onShowGroundContactBalanceChange = {}
                                )
                            }
                            HorizontalDivider()
                            Text(
                                text = stringResource(RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE.titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            RunningDynamicsMetricInfoContent(
                                metric = RunningDynamicsMetricItem.GROUND_CONTACT_BALANCE
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bitmap = composeTestRule.onNodeWithTag(tag)
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10486/$fileName"
        )
        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 0L)
    }
}
