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
import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM, DataStore persistence, and behavioral Robolectric Compose UI tests for user-customizable
 * drag-and-drop telemetry chart ordering in Workout Details (`REQ-REV-021`, `TST-REV-022`, `ATT-9715`).
 *
 * Strictly performs zero `src/main` file reads (`REQ-PRO-049.1`).
 */
// Linked test specs: TST-REV-022, TST-REV-022.1, TST-REV-022.2
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1400dp-xxhdpi")
class TelemetryChartOrderAndSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun samplePath(): List<PathPoint> = (0..20).map { i ->
        PathPoint(
            distance = i * 50.0,
            latLng = LatLng(48.1371 + i * 0.0002, 11.5754 + i * 0.0002),
            altitude = 520.0 + sin(i * 0.25) * 20.0,
            timeSec = i * 8L,
            hr = 140 + (i % 15),
            power = 210 + (i % 35),
            cadence = 85 + (i % 10),
            speedMps = 7.5 + cos(i * 0.2) * 1.2,
            slope = cos(i * 0.25) * 4.5
        )
    }

    private fun sampleWorkoutData(): WorkoutData = WorkoutData(
        id = 9715L,
        finished = true,
        fileBaseName = "ride_9715.tcx",
        workoutName = "Telemetry Order Ride",
        sportId = 1L,
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1_760_000_000L,
        formattedDate = "26.11.2026",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 11, 26, 8, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 20_000.0,
        maxDisplacement = 8_000.0,
        activeTimeSec = 2400L,
        totalTimeSec = 2450L,
        avgSpeedMps = 8.33,
        ascentMeters = 220L,
        descentMeters = 220L,
        minAltitude = 500.0,
        maxAltitude = 560.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Test
    fun normalizeAndCodec_handlesUpgradeDowngradeUnknownTokensAndPartialLists() {
        // Null/blank decodes to exact ATT-9355 canonical default order
        assertEquals(DEFAULT_TELEMETRY_CHART_ORDER, decodeTelemetryChartOrder(null))
        assertEquals(DEFAULT_TELEMETRY_CHART_ORDER, decodeTelemetryChartOrder("   "))

        // Partial list with duplicates & unknown future tokens preserves user prefix and appends missing kinds
        val decoded = decodeTelemetryChartOrder("HEART_RATE, FUTURE_METRIC_V9, POWER, HEART_RATE, bad_token")
        assertEquals(
            listOf(
                TelemetryChartKind.HEART_RATE,
                TelemetryChartKind.POWER,
                TelemetryChartKind.SPEED_PACE,
                TelemetryChartKind.SLOPE,
                TelemetryChartKind.CADENCE,
                TelemetryChartKind.PEDAL_POWER_BALANCE,
                TelemetryChartKind.W_PRIME_BAL,
                TelemetryChartKind.HRV_DFA_A1,
                TelemetryChartKind.HRV_RMSSD,
                TelemetryChartKind.VERTICAL_OSCILLATION,
                TelemetryChartKind.GROUND_CONTACT_TIME,
                TelemetryChartKind.STEP_LENGTH,
                TelemetryChartKind.VERTICAL_RATIO,
                TelemetryChartKind.GROUND_CONTACT_BALANCE,
                TelemetryChartKind.TEMPERATURE
            ),
            decoded
        )
        assertFalse(isDefaultTelemetryChartOrder(decoded))
        assertTrue(isDefaultTelemetryChartOrder(DEFAULT_TELEMETRY_CHART_ORDER))

        // Encode -> Decode round-trip is lossless
        val encoded = encodeTelemetryChartOrder(decoded)
        assertEquals(decoded, decodeTelemetryChartOrder(encoded))
    }

    @Test
    fun moveTelemetryChartInOrder_reordersSubsetWhilePreservingUnrecordedMetrics() {
        // Workout only recorded SPEED_PACE and HEART_RATE (no SLOPE, CADENCE, POWER, etc.)
        val subset = listOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE)
        val movedUp = moveTelemetryChartInOrder(
            fullOrder = DEFAULT_TELEMETRY_CHART_ORDER,
            visibleAvailableOrder = subset,
            fromAvailableIndex = 1,
            toAvailableIndex = 0
        )
        assertEquals(
            listOf(
                TelemetryChartKind.HEART_RATE,
                TelemetryChartKind.SPEED_PACE,
                TelemetryChartKind.SLOPE,
                TelemetryChartKind.CADENCE,
                TelemetryChartKind.POWER,
                TelemetryChartKind.PEDAL_POWER_BALANCE,
                TelemetryChartKind.W_PRIME_BAL,
                TelemetryChartKind.HRV_DFA_A1,
                TelemetryChartKind.HRV_RMSSD,
                TelemetryChartKind.VERTICAL_OSCILLATION,
                TelemetryChartKind.GROUND_CONTACT_TIME,
                TelemetryChartKind.STEP_LENGTH,
                TelemetryChartKind.VERTICAL_RATIO,
                TelemetryChartKind.GROUND_CONTACT_BALANCE,
                TelemetryChartKind.TEMPERATURE
            ),
            movedUp
        )
        assertEquals(
            listOf(TelemetryChartKind.HEART_RATE, TelemetryChartKind.SPEED_PACE),
            orderAvailableTelemetryChartKinds(subset, movedUp)
        )

        // Move HEART_RATE back down past SPEED_PACE
        val movedDown = moveTelemetryChartInOrder(
            fullOrder = movedUp,
            visibleAvailableOrder = listOf(TelemetryChartKind.HEART_RATE, TelemetryChartKind.SPEED_PACE),
            fromAvailableIndex = 0,
            toAvailableIndex = 1
        )
        assertEquals(
            listOf(TelemetryChartKind.SPEED_PACE, TelemetryChartKind.HEART_RATE),
            orderAvailableTelemetryChartKinds(subset, movedDown)
        )
    }

    @Test
    fun myPreferenceManager_persistsAndResetsTelemetryChartOrderSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataStore = InMemoryPreferencesDataStore()
        val prefManager = MyPreferenceManager.createForTesting(context, dataStore)

        // Unset returns canonical default
        assertEquals(DEFAULT_TELEMETRY_CHART_ORDER, prefManager.telemetryChartOrderFlow.first())

        val customOrder = listOf(
            TelemetryChartKind.HEART_RATE,
            TelemetryChartKind.POWER,
            TelemetryChartKind.CADENCE,
            TelemetryChartKind.SPEED_PACE,
            TelemetryChartKind.SLOPE,
            TelemetryChartKind.W_PRIME_BAL,
            TelemetryChartKind.HRV_DFA_A1,
            TelemetryChartKind.HRV_RMSSD,
            TelemetryChartKind.VERTICAL_OSCILLATION,
            TelemetryChartKind.GROUND_CONTACT_TIME,
            TelemetryChartKind.STEP_LENGTH,
            TelemetryChartKind.VERTICAL_RATIO,
            TelemetryChartKind.GROUND_CONTACT_BALANCE,
            TelemetryChartKind.TEMPERATURE,
            TelemetryChartKind.PEDAL_POWER_BALANCE
        )
        prefManager.setTelemetryChartOrder(customOrder)
        assertEquals(customOrder, prefManager.telemetryChartOrderFlow.first())

        // Simulate upgrade from older app version storing only 2 keys + unknown future token
        dataStore.edit { prefs ->
            prefs[MyPreferenceManager.TELEMETRY_CHARTS_ORDER] = "POWER,FUTURE_VO2,HEART_RATE"
        }
        val upgraded = prefManager.telemetryChartOrderFlow.first()
        assertEquals(TelemetryChartKind.POWER, upgraded[0])
        assertEquals(TelemetryChartKind.HEART_RATE, upgraded[1])
        assertEquals(TelemetryChartKind.SPEED_PACE, upgraded[2])
        assertEquals(TelemetryChartKind.entries.size, upgraded.size)

        // Reset restores canonical default order
        prefManager.resetTelemetryChartOrder()
        assertEquals(DEFAULT_TELEMETRY_CHART_ORDER, prefManager.telemetryChartOrderFlow.first())
    }

    @Test
    fun configSheet_dragHandleReordersChartsImmediatelyAndResetRestoresCanonicalDefault() {
        val path = samplePath()
        var chartOrder by mutableStateOf(DEFAULT_TELEMETRY_CHART_ORDER)
        var hiddenCharts by mutableStateOf(emptySet<TelemetryChartKind>())
        var resetInvoked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.BIKE,
                        tuningConfig = TuningConfig(),
                        selectedDistance = 500.0,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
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
                        onResetChartOrder = {
                            resetInvoked = true
                            chartOrder = DEFAULT_TELEMETRY_CHART_ORDER
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially SPEED_PACE is strictly above HEART_RATE in the chart stack
        val initialSpeedTop = composeTestRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE")
            .getUnclippedBoundsInRoot().top
        val initialHrTop = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .getUnclippedBoundsInRoot().top
        assertTrue("SPEED_PACE must start above HEART_RATE", initialSpeedTop < initialHrTop)

        // Open "Visible Charts" config sheet
        composeTestRule.onNodeWithTag("charts_visibility_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.HEART_RATE))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.RESET_BUTTON).assertIsDisplayed()

        // Drag HEART_RATE handle upward across 4 rows (56.dp center-to-center pitch) to the top of the list
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.HEART_RATE))
            .performTouchInput {
                val stepPx = with(composeTestRule.density) { 64.dp.toPx() }
                down(center)
                repeat(5) {
                    moveBy(Offset(0f, -stepPx))
                }
                up()
            }
        composeTestRule.waitForIdle()

        assertEquals(
            "Dragging HEART_RATE up must place it first in persisted order",
            TelemetryChartKind.HEART_RATE,
            chartOrder.first()
        )

        // Sheet row order & underlying chart stack order both reflect HEART_RATE above SPEED_PACE
        val sheetHrTop = composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.HEART_RATE))
            .getUnclippedBoundsInRoot().top
        val sheetSpeedTop = composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.SPEED_PACE))
            .getUnclippedBoundsInRoot().top
        assertTrue("HEART_RATE row must sit above SPEED_PACE row in sheet", sheetHrTop < sheetSpeedTop)

        val reorderedHrTop = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .getUnclippedBoundsInRoot().top
        val reorderedSpeedTop = composeTestRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE")
            .getUnclippedBoundsInRoot().top
        assertTrue("HEART_RATE chart must render above SPEED_PACE chart", reorderedHrTop < reorderedSpeedTop)

        // Tap Reset to Default -> restores canonical ATT-9355 order
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.RESET_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertTrue("Reset button must invoke onResetChartOrder", resetInvoked)
        assertEquals(DEFAULT_TELEMETRY_CHART_ORDER, chartOrder)

        val resetSpeedTop = composeTestRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE")
            .getUnclippedBoundsInRoot().top
        val resetHrTop = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .getUnclippedBoundsInRoot().top
        assertTrue("Reset must place SPEED_PACE above HEART_RATE again", resetSpeedTop < resetHrTop)
    }

    @Test
    fun workoutDetailTabbedContent_appliesCustomChartOrderInModeAOverviewTabWithCharts() {
        val path = samplePath()
        val customOrder = listOf(
            TelemetryChartKind.POWER,
            TelemetryChartKind.HEART_RATE,
            TelemetryChartKind.SPEED_PACE,
            TelemetryChartKind.SLOPE,
            TelemetryChartKind.CADENCE,
            TelemetryChartKind.W_PRIME_BAL,
            TelemetryChartKind.HRV_DFA_A1,
            TelemetryChartKind.HRV_RMSSD
        )
        val overviewWithChartsTab = WorkoutDetailTabConfig(
            id = "custom_overview_with_charts",
            preset = WorkoutDetailTabPreset.OVERVIEW,
            sections = listOf(WorkoutDetailSectionType.CHARTS)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    WorkoutDetailTabbedContent(
                        workoutData = sampleWorkoutData(),
                        tabs = listOf(overviewWithChartsTab),
                        availability = WorkoutDetailSectionAvailability(hasCharts = true),
                        detailPreferences = WorkoutDetailPreferences(),
                        tuningConfig = TuningConfig(),
                        activeScrubPath = path,
                        hasAltitudeData = true,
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
                        chartOrder = customOrder,
                        onChartOrderChange = {},
                        onResetChartOrder = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val powerTop = composeTestRule.onNodeWithTag("telemetry_chart_section_POWER")
            .getUnclippedBoundsInRoot().top
        val hrTop = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .getUnclippedBoundsInRoot().top
        val speedTop = composeTestRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE")
            .getUnclippedBoundsInRoot().top

        assertTrue("POWER ($powerTop) must render above HEART_RATE ($hrTop)", powerTop < hrTop)
        assertTrue("HEART_RATE ($hrTop) must render above SPEED_PACE ($speedTop)", hrTop < speedTop)
    }

    @Test
    fun reorderingCharts_preservesPerChartMultiSensorOverlayState() {
        val path = samplePath()
        var chartOrder by mutableStateOf(DEFAULT_TELEMETRY_CHART_ORDER)
        val hrOverlays = listOf(
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Polar H10",
                columnName = "hr_primary",
                points = path.mapIndexed { idx, pt -> TelemetrySourcePoint(pt.distance, pt.timeSec, 145.0 + idx) },
                meanValue = 152.0
            ),
            TelemetrySourceSeries(
                metricType = TelemetryMetricType.HEART_RATE,
                sourceName = "Garmin HRM",
                columnName = "hr_secondary",
                points = path.mapIndexed { idx, pt -> TelemetrySourcePoint(pt.distance, pt.timeSec, 143.0 + idx) },
                meanValue = 150.0
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.BIKE,
                        tuningConfig = TuningConfig(),
                        selectedDistance = 500.0,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        multiSensorOverlays = mapOf(TelemetryMetricType.HEART_RATE to hrOverlays),
                        chartOrder = chartOrder,
                        onChartOrderChange = { chartOrder = it },
                        onResetChartOrder = { chartOrder = DEFAULT_TELEMETRY_CHART_ORDER }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Enable the secondary HR multi-sensor overlay
        composeTestRule.onNodeWithTag("multi_source_layers_button_HEART_RATE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Garmin HRM", substring = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_source_mean_legend_HEART_RATE").assertIsDisplayed()

        // Reorder HEART_RATE from position 5 to position 1
        composeTestRule.runOnIdle {
            chartOrder = listOf(
                TelemetryChartKind.HEART_RATE,
                TelemetryChartKind.SPEED_PACE,
                TelemetryChartKind.SLOPE,
                TelemetryChartKind.CADENCE,
                TelemetryChartKind.POWER,
                TelemetryChartKind.W_PRIME_BAL,
                TelemetryChartKind.HRV_DFA_A1,
                TelemetryChartKind.HRV_RMSSD
            )
        }
        composeTestRule.waitForIdle()

        // HEART_RATE moved to top AND retained its enabled multi-sensor overlay state via key(kind)
        val hrTop = composeTestRule.onNodeWithTag("telemetry_chart_section_HEART_RATE")
            .getUnclippedBoundsInRoot().top
        val speedTop = composeTestRule.onNodeWithTag("telemetry_chart_section_SPEED_PACE")
            .getUnclippedBoundsInRoot().top
        assertTrue("HEART_RATE must render above SPEED_PACE after reorder", hrTop < speedTop)
        composeTestRule.onNodeWithTag("multi_source_mean_legend_HEART_RATE").assertIsDisplayed()
    }

    @Test
    fun configSheet_asyncDelayedPersistence_doesNotSnapBackOnDragRelease() {
        val path = samplePath()
        var externalChartOrder by mutableStateOf(DEFAULT_TELEMETRY_CHART_ORDER)
        val queuedEmissions = mutableListOf<List<TelemetryChartKind>>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryChartStack(
                        path = path,
                        bSportType = BSportType.BIKE,
                        tuningConfig = TuningConfig(),
                        selectedDistance = 500.0,
                        onDistanceSelected = {},
                        activeTelemetryDomain = ProfileXAxisDomain.DISTANCE,
                        isTrackless = false,
                        zoomScale = 1.0f,
                        startDist = 0.0,
                        isPanMode = false,
                        onZoomChanged = { _, _ -> },
                        chartModifier = Modifier.fillMaxWidth(),
                        chartOrder = externalChartOrder,
                        // Simulate asynchronous DataStore write: queue emissions without updating external state immediately
                        onChartOrderChange = { queuedEmissions.add(it) },
                        onResetChartOrder = { queuedEmissions.add(DEFAULT_TELEMETRY_CHART_ORDER) }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Open sheet and drag HEART_RATE all the way to row 0, then release finger
        composeTestRule.onNodeWithTag("charts_visibility_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.HEART_RATE))
            .performTouchInput {
                val stepPx = with(composeTestRule.density) { 64.dp.toPx() }
                down(center)
                repeat(5) {
                    moveBy(Offset(0f, -stepPx))
                }
                up()
            }
        composeTestRule.waitForIdle()

        assertTrue("Drag must have emitted at least 2 incremental order updates", queuedEmissions.size >= 2)
        assertEquals(TelemetryChartKind.HEART_RATE, queuedEmissions.last().first())

        // 1. Immediately after finger-up (externalChartOrder still DEFAULT): sheet MUST NOT snap back
        val hrTopAfterRelease = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.HEART_RATE))
            .getUnclippedBoundsInRoot().top
        val speedTopAfterRelease = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.SPEED_PACE))
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "HEART_RATE row must stay above SPEED_PACE after drag release while DataStore write is still in flight",
            hrTopAfterRelease < speedTopAfterRelease
        )

        // 2. Stale pre-final emission arrives from async DataStore: sheet MUST still ignore it
        composeTestRule.runOnIdle {
            externalChartOrder = queuedEmissions.first()
        }
        composeTestRule.waitForIdle()
        val hrTopAfterStale = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.HEART_RATE))
            .getUnclippedBoundsInRoot().top
        val speedTopAfterStale = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.SPEED_PACE))
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "Stale intermediate DataStore emission must not revert optimistic sheet order",
            hrTopAfterStale < speedTopAfterStale
        )

        // 3. Final emission arrives from DataStore -> clears pendingOrder -> subsequent external update syncs cleanly
        composeTestRule.runOnIdle {
            externalChartOrder = queuedEmissions.last()
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            externalChartOrder = DEFAULT_TELEMETRY_CHART_ORDER
        }
        composeTestRule.waitForIdle()
        val speedTopAfterExternalReset = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.SPEED_PACE))
            .getUnclippedBoundsInRoot().top
        val hrTopAfterExternalReset = composeTestRule
            .onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.HEART_RATE))
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "Once DataStore confirms pendingOrder, subsequent external updates must sync into sheet",
            speedTopAfterExternalReset < hrTopAfterExternalReset
        )
    }

    @Tst("TST-STB-052.4")
    @Test
    fun configSheet_externalOrderMismatchClearsPendingOrderWithoutPermanentLatch_tstStb052_4() {
        val available = listOf(
            TelemetryChartKind.SPEED_PACE,
            TelemetryChartKind.SLOPE,
            TelemetryChartKind.CADENCE,
            TelemetryChartKind.POWER,
            TelemetryChartKind.HEART_RATE
        )
        var externalOrder by mutableStateOf(DEFAULT_TELEMETRY_CHART_ORDER)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    TelemetryChartsConfigSheetBody(
                        availableKinds = available,
                        chartOrder = externalOrder,
                        hiddenCharts = emptySet(),
                        isRunning = false,
                        onToggleChartVisibility = {},
                        // Simulate dropped/ignored persistence write
                        onChartOrderChange = {},
                        onResetOrder = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Drag HEART_RATE up so pendingOrder is set (but parent ignores callback)
        composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.dragHandle(TelemetryChartKind.HEART_RATE))
            .performTouchInput {
                val stepPx = with(composeTestRule.density) { 64.dp.toPx() }
                down(center)
                repeat(4) { moveBy(Offset(0f, -stepPx)) }
                up()
            }
        composeTestRule.waitForIdle()

        // An unrelated external chart order arrives (neither pendingOrder nor any emitted intermediate order)
        val newExternalOrder = listOf(
            TelemetryChartKind.POWER,
            TelemetryChartKind.CADENCE,
            TelemetryChartKind.SPEED_PACE,
            TelemetryChartKind.SLOPE,
            TelemetryChartKind.HEART_RATE
        )
        composeTestRule.runOnIdle {
            externalOrder = newExternalOrder
        }
        composeTestRule.waitForIdle()

        // Sheet MUST clear pendingOrder and reconcile to the new external order (POWER above HEART_RATE)
        val powerTop = composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.POWER))
            .getUnclippedBoundsInRoot().top
        val hrTop = composeTestRule.onNodeWithTag(TelemetryChartsConfigTestTags.chartRow(TelemetryChartKind.HEART_RATE))
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "Mismatched external chartOrder must clear pendingOrder and place POWER ($powerTop) above HEART_RATE ($hrTop)",
            powerTop < hrTop
        )
    }
}
