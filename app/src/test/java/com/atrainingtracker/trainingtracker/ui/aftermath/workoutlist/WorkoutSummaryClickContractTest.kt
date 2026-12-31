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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.model.LiveWorkoutCardStateStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Behavioral Compose UI contract tests for [WorkoutSummary] verifying section click routing
 * across telemetry chart and zone distribution containers and passive gesture mode
 * (`REQ-UI-247`, `TST-UI-206.2`, `REQ-UI-2829.3`, `ATT-10158`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class WorkoutSummaryClickContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var application: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        LiveWorkoutCardStateStore.Default.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        TuningPreferencesDataStore.setInstanceForTesting(mockk(relaxed = true))

        mockWorkoutRepository = mockk(relaxed = true)
        every { mockWorkoutRepository.getWorkoutPhotos(any()) } returns emptyList()
        coEvery { mockWorkoutRepository.getWorkoutTrackPoints(any(), TrackType.BEST) } returns listOf(
            PathPoint(distance = 0.0, latLng = LatLng(48.13, 11.57), altitude = 500.0, timeSec = 0L, hr = 140, power = 210, speedMps = 3.2),
            PathPoint(distance = 500.0, latLng = LatLng(48.14, 11.58), altitude = 510.0, timeSec = 150L, hr = 152, power = 240, speedMps = 3.5)
        )
        val zoneEntries = listOf(
            ZoneTimeEntry(1, R.string.zone_1_label, 300L, 50f, TTColor.Zone1),
            ZoneTimeEntry(2, R.string.zone_2_label, 300L, 50f, TTColor.Zone2)
        )
        coEvery { mockWorkoutRepository.getHeartRateZoneDistribution(any(), any()) } returns ZoneDistributionData(
            totalActiveTimeSec = 600L,
            entries = zoneEntries
        )
        coEvery { mockWorkoutRepository.getPowerZoneDistribution(any()) } returns ZoneDistributionData(
            totalActiveTimeSec = 600L,
            entries = zoneEntries
        )
        WorkoutRepository.resetForTesting(mockWorkoutRepository)
    }

    @After
    fun tearDown() {
        LiveWorkoutCardStateStore.Default.clear()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.READY)
        TrainingApplication.setActiveWorkoutIdForTesting(-1L)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleWorkout(): WorkoutData = WorkoutData(
        id = 601L,
        finished = true,
        fileBaseName = "2026-12-30_bike_601",
        workoutName = "Click Contract Ride",
        sportId = 1L,
        sportName = "Cycling",
        bSportType = BSportType.BIKE,
        startTimeS = 1767000000L,
        formattedDate = "30.12.2026",
        formattedTime = "11:00",
        localDateTime = LocalDateTime.of(2026, 12, 30, 11, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 12_000.0,
        maxDisplacement = 4000.0,
        activeTimeSec = 1800L,
        totalTimeSec = 1820L,
        avgSpeedMps = 6.67,
        ascentMeters = 90L,
        descentMeters = 90L,
        minAltitude = 480.0,
        maxAltitude = 570.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = null
    )

    @Test
    @Tst("TST-UI-2829.3")
    fun testWorkoutSummary_routesChartAndZoneContainerClicksAndKeepsPassiveGestures() {
        val clickedSections = mutableListOf<WorkoutSectionType>()
        var mapClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                WorkoutSummary(
                    workoutData = sampleWorkout(),
                    isPlayServiceAvailable = false,
                    onExport = {},
                    onSaveAsRoute = {},
                    onDeleteRequest = {},
                    onEditWorkout = {},
                    onMapClick = { mapClicks++ },
                    onSectionClick = { clickedSections.add(it) },
                    preferences = WorkoutCardSectionPreferences(
                        showDetails = false,
                        showExtrema = false,
                        showLaps = false,
                        showDescription = false,
                        showMapPreview = false,
                        showElevationProfile = false,
                        showTelemetryCharts = true,
                        showZoneAnalysis = true,
                        showGradeDistribution = false,
                        showStrava = false,
                        showRpeAndFeel = false,
                        showPhotos = false,
                        showExportStatus = false
                    ),
                    workoutSectionsOrder = listOf(WorkoutSectionType.CHARTS, WorkoutSectionType.ZONES)
                )
            }
        }
        composeTestRule.waitForIdle()

        val chartsNodes = composeTestRule.onAllNodesWithTag("workout_summary_section_${WorkoutSectionType.CHARTS.name}")
        val zonesNodes = composeTestRule.onAllNodesWithTag("workout_summary_section_${WorkoutSectionType.ZONES.name}")
        val firstChartNode = chartsNodes[0]
        val firstZoneNode = zonesNodes[0]

        firstChartNode.assertIsDisplayed()
        firstZoneNode.assertIsDisplayed()

        firstChartNode.performClick()
        firstZoneNode.performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(WorkoutSectionType.CHARTS, WorkoutSectionType.ZONES), clickedSections)

        // Horizontal drag inside passive TelemetryMetricGraph container does not crash or route to map
        firstChartNode.performTouchInput {
            down(Offset(left + width * 0.2f, centerY))
            moveTo(Offset(left + width * 0.8f, centerY))
            up()
        }
        composeTestRule.waitForIdle()

        assertEquals(0, mapClicks)
    }
}
