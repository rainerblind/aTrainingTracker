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
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Unit tests verifying [TrackOnMapAftermathViewModel] coroutine concurrency:
 * - Cancelling in-flight loadJob on rapid workout switches
 * (REQ-UI-427.1, TST-UI-392.1, ATT-4018).
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-RAD-006
class TrackOnMapAftermathViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private lateinit var mockWorkoutRepo: WorkoutRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkObject(WorkoutRepository.Companion)
        mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { WorkoutRepository.getInstance(any()) } returns mockWorkoutRepo
        coEvery { mockWorkoutRepo.getWorkoutTrackPoints(any(), any()) } returns emptyList()
        coEvery { mockWorkoutRepo.getWorkoutTelemetryPoints(any()) } returns emptyList()
        coEvery { mockWorkoutRepo.loadTracklessWorkoutTelemetry(any()) } returns (emptyList<PathPoint>() to emptyMap())
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(any(), any()) } returns WorkoutRepository.WorkoutDetailTelemetry(emptyMap(), null, null)
        coEvery { mockWorkoutRepo.getWorkoutMarkers(any()) } returns emptyList()
        coEvery { mockWorkoutRepo.getHeartRateZoneDistribution(any(), any()) } returns null
        coEvery { mockWorkoutRepo.getPowerZoneDistribution(any()) } returns null

        mockkObject(SegmentsRepository.Companion)
        val mockSegmentsRepo = mockk<SegmentsRepository>(relaxed = true)
        every { SegmentsRepository.getInstance(any()) } returns mockSegmentsRepo
        every { mockSegmentsRepo.allSegmentsWithPath } returns MutableStateFlow(emptyList())

        mockkObject(RoutesRepository.Companion)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        every { RoutesRepository.getInstance(any()) } returns mockRoutesRepo
        every { mockRoutesRepo.allRoutes } returns MutableStateFlow(emptyList())

        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefManager.enabledTrackTypesFlow } returns MutableStateFlow(emptySet())
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)
    }

    @After
    fun tearDown() {
        MyPreferenceManager.setInstanceForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun createWorkout(id: Long): WorkoutData {
        return WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "workout_$id",
            workoutName = "Test Workout $id",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1700000000L,
            formattedDate = "2026-10-21",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.now(),
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 5000.0,
            maxDisplacement = 2000.0,
            activeTimeSec = 1000L,
            totalTimeSec = 1100L,
            avgSpeedMps = 5.0,
            ascentMeters = 50L,
            descentMeters = 50L,
            minAltitude = 200.0,
            maxAltitude = 250.0,
            startLatLng = null,
            endLatLng = null,
            maxDisplacementLatLng = null,
            description = null,
            goal = null,
            method = null,
            stravaSportName = null
        )
    }

    @Test
    fun loadAftermathData_cancelsPreviousInFlightJob() = runTest(testDispatcher) {
        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        val workout1 = createWorkout(101L)
        val workout2 = createWorkout(102L)

        viewModel.loadAftermathData(workout1)
        val job1 = viewModel.currentLoadJob
        assertNotNull("First loadJob must not be null", job1)
        assertTrue("First loadJob must be active", job1!!.isActive)

        viewModel.loadAftermathData(workout2)
        assertTrue("Previous loadJob must be cancelled immediately", job1.isCancelled)
        val job2 = viewModel.currentLoadJob
        assertNotNull("Second loadJob must not be null", job2)
        assertTrue("Second loadJob must be active", job2!!.isActive)

        advanceUntilIdle()
    }

    @Test
    fun loadAftermathData_populatesLoadedWorkoutId() = runTest(testDispatcher) {
        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        assertNull("Initial loadedWorkoutId must be null", viewModel.uiState.value.loadedWorkoutId)

        val workout = createWorkout(101L)
        viewModel.loadAftermathData(workout)

        assertEquals("loadedWorkoutId must match workout ID immediately", 101L, viewModel.uiState.value.loadedWorkoutId)
        advanceUntilIdle()
        assertEquals("loadedWorkoutId must be retained after completion", 101L, viewModel.uiState.value.loadedWorkoutId)
    }

    @Test
    fun loadAftermathData_sameWorkout_preservesTracksWithoutPhase1Wipe() = runTest(testDispatcher) {
        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        val polyline = PolyUtil.encode(listOf(LatLng(48.137, 11.575), LatLng(48.138, 11.576)))
        val workout1 = createWorkout(201L).copy(mapPolyline = polyline)

        // First load populates tracks
        viewModel.loadAftermathData(workout1)
        advanceUntilIdle()
        assertFalse("Tracks should be populated after first load", viewModel.uiState.value.tracks.isEmpty())
        val initialTracks = viewModel.uiState.value.tracks

        // Updated workout with same ID (e.g. lap split / move / export broadcast)
        val workout1Updated = workout1.copy(workoutName = "Updated Workout 201")
        viewModel.loadAftermathData(workout1Updated)

        // Verify tracks were NOT wiped synchronously in Phase 1
        assertFalse("Tracks must remain populated in Phase 1 for same workout", viewModel.uiState.value.tracks.isEmpty())
        assertEquals("Tracks instance must be preserved in Phase 1", initialTracks, viewModel.uiState.value.tracks)

        advanceUntilIdle()
        assertFalse("Tracks must remain populated after reload completion", viewModel.uiState.value.tracks.isEmpty())
        assertEquals(201L, viewModel.uiState.value.loadedWorkoutId)
    }

    @Test
    fun loadAftermathData_differentWorkout_executesPhase1Wipe() = runTest(testDispatcher) {
        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        val polyline = PolyUtil.encode(listOf(LatLng(48.137, 11.575), LatLng(48.138, 11.576)))
        val workoutA = createWorkout(301L).copy(mapPolyline = polyline)
        val workoutB = createWorkout(302L).copy(mapPolyline = "")

        // Load workout A
        viewModel.loadAftermathData(workoutA)
        advanceUntilIdle()
        assertFalse("Tracks should be populated for workout A", viewModel.uiState.value.tracks.isEmpty())

        // Switching to workout B must wipe tracks synchronously in Phase 1 to prevent ghost data
        viewModel.loadAftermathData(workoutB)
        assertTrue("Tracks must be wiped immediately in Phase 1 for different workout", viewModel.uiState.value.tracks.isEmpty())
        assertEquals(302L, viewModel.uiState.value.loadedWorkoutId)

        advanceUntilIdle()
        assertTrue("Tracks remain empty for workout B without polyline", viewModel.uiState.value.tracks.isEmpty())
    }

    @Test
    fun updateFtp_persistsPowerZonesAndUpdatesUiState() = runTest(testDispatcher) {
        val mockSettingsDataStore = mockk<com.atrainingtracker.trainingtracker.settings.SettingsDataStore>(relaxed = true)
        val mockAthleteMetricsRepo = mockk<com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository>(relaxed = true)

        mockkObject(com.atrainingtracker.trainingtracker.settings.SettingsDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore

        mockkObject(com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.Companion)
        every { com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.getInstance(any()) } returns mockAthleteMetricsRepo

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        viewModel.updateFtp(280)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockSettingsDataStore.saveCalculatedPowerZones(280, any())
        }
        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.FTP_WATTS,
                value = 280.0,
                timestampMs = any()
            )
        }

        assertNotNull(viewModel.uiState.value.powerThresholds)
        assertEquals(294, viewModel.uiState.value.powerThresholds?.z4Max)
    }

    @Test
    fun updateHrZones_persistsHeartRateZonesAndUpdatesUiState() = runTest(testDispatcher) {
        val mockSettingsDataStore = mockk<com.atrainingtracker.trainingtracker.settings.SettingsDataStore>(relaxed = true)
        val mockAthleteMetricsRepo = mockk<com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository>(relaxed = true)

        mockkObject(com.atrainingtracker.trainingtracker.settings.SettingsDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore
        mockkObject(com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.Companion)
        every { com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.getInstance(any()) } returns mockAthleteMetricsRepo

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        viewModel.updateHrZones(newHrvt1 = 145, newHrvt2 = 172)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LT1_HR_BIKE_BPM,
                value = 145.0,
                timestampMs = any()
            )
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LTHR_BIKE_BPM,
                value = 172.0,
                timestampMs = any()
            )
        }
        coVerify(exactly = 1) {
            mockSettingsDataStore.saveCalculatedHeartRateZones(
                zoneType = any(),
                hrMax = any(),
                hrRest = any(),
                method = "HRVT_ANCHORS",
                cutoffs = match { it[1] == 145 && it[3] == 172 }
            )
        }

        assertNotNull(viewModel.uiState.value.hrThresholds)
        assertEquals(145, viewModel.uiState.value.hrThresholds?.z2Max)
        assertEquals(172, viewModel.uiState.value.hrThresholds?.z4Max)
    }

    @Test
    fun updateHrZonesAndFtp_persistSportSpecificHrvThresholdsAndOptionalZoneRecalc_TST_SET_135_4() = runTest(testDispatcher) {
        val mockSettingsDataStore = mockk<com.atrainingtracker.trainingtracker.settings.SettingsDataStore>(relaxed = true)
        val mockAthleteMetricsRepo = mockk<com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository>(relaxed = true)

        mockkObject(com.atrainingtracker.trainingtracker.settings.SettingsDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore
        mockkObject(com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.Companion)
        every { com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.getInstance(any()) } returns mockAthleteMetricsRepo

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)

        // Cycling workout: HRVT1=142, HRVT2=168 with recalculateZones=false persists thresholds without overwriting zones
        viewModel.loadAftermathData(createWorkout(401L).copy(bSportType = BSportType.BIKE))
        advanceUntilIdle()
        viewModel.updateHrZones(newHrvt1 = 142, newHrvt2 = 168, recalculateZones = false)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LT1_HR_BIKE_BPM,
                value = 142.0,
                timestampMs = any()
            )
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LTHR_BIKE_BPM,
                value = 168.0,
                timestampMs = any()
            )
        }
        coVerify(exactly = 0) {
            mockSettingsDataStore.saveCalculatedHeartRateZones(any(), any(), any(), any(), any())
        }

        // Running workout: persists RUN threshold types
        viewModel.loadAftermathData(createWorkout(402L).copy(bSportType = BSportType.RUN))
        advanceUntilIdle()
        viewModel.updateHrZones(newHrvt1 = 148, newHrvt2 = 174, recalculateZones = false)
        advanceUntilIdle()
        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LT1_HR_RUN_BPM,
                value = 148.0,
                timestampMs = any()
            )
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LTHR_RUN_BPM,
                value = 174.0,
                timestampMs = any()
            )
        }

        // Power acceptance with optional LT1 power watts
        viewModel.updateFtp(newFtp = 280, lt1PowerWatts = 210, recalculateZones = false)
        advanceUntilIdle()
        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.FTP_WATTS,
                value = 280.0,
                timestampMs = any()
            )
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.LT1_PWR_BIKE_WATTS,
                value = 210.0,
                timestampMs = any()
            )
        }
        coVerify(exactly = 0) { mockSettingsDataStore.saveCalculatedPowerZones(any(), any()) }
    }

    @Test
    fun updateHrZones_whenHrvt2ExceedsConfiguredHrMax_persistsAutoBumpedHrMaxToRepository() = runTest(testDispatcher) {
        val mockSettingsDataStore = mockk<com.atrainingtracker.trainingtracker.settings.SettingsDataStore>(relaxed = true)
        val mockAthleteMetricsRepo = mockk<com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository>(relaxed = true)

        every { mockSettingsDataStore.hrMaxBikeFlow } returns kotlinx.coroutines.flow.flowOf(170)
        every { mockSettingsDataStore.hrMaxFlow } returns kotlinx.coroutines.flow.flowOf(170)
        every { mockSettingsDataStore.hrRestFlow } returns kotlinx.coroutines.flow.flowOf(50)

        mockkObject(com.atrainingtracker.trainingtracker.settings.SettingsDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(any()) } returns mockSettingsDataStore
        mockkObject(com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.Companion)
        every { com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.getInstance(any()) } returns mockAthleteMetricsRepo

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        viewModel.loadAftermathData(createWorkout(403L).copy(bSportType = BSportType.BIKE))
        advanceUntilIdle()

        // HRVT2 = 175 >= configured Bike HRmax = 170 -> auto-bumps HRmax to 185 and persists via repository
        viewModel.updateHrZones(newHrvt1 = 150, newHrvt2 = 175, recalculateZones = true)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockAthleteMetricsRepo.addEntry(
                metricType = com.atrainingtracker.trainingtracker.database.AthleteMetricType.HR_MAX_BIKE_BPM,
                value = 185.0,
                timestampMs = any()
            )
        }
        coVerify(exactly = 1) {
            mockSettingsDataStore.saveCalculatedHeartRateZones(
                zoneType = com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType.HR_BIKE,
                hrMax = 185,
                hrRest = 50,
                method = "HRVT_ANCHORS",
                cutoffs = match { it[1] == 150 && it[3] == 175 }
            )
        }
    }

    @Test
    fun loadAftermathData_populatesIsSmoothedHrvStreamFromWorkoutRepository() = runTest(testDispatcher) {
        coEvery { mockWorkoutRepo.isWorkoutHrvSmoothed(101L) } returns true

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        assertFalse("Initial isSmoothedHrvStream must be false", viewModel.uiState.value.isSmoothedHrvStream)

        val workout = createWorkout(101L)
        viewModel.loadAftermathData(workout)
        advanceUntilIdle()

        assertTrue("isSmoothedHrvStream must be populated from repository", viewModel.uiState.value.isSmoothedHrvStream)
    }

    @Test
    fun loadAftermathData_populatesActivityCarriageTimelineForTracklessAndResetsOnSwitch() = runTest(testDispatcher) {
        // TST-PER-053.3: Verify trackless workout propagation + stale timeline clearing on workout switch + GPS branch
        val expectedTimeline = com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageTimeline(
            segments = listOf(
                com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageSegment(
                    mode = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP,
                    startSec = 0L,
                    endSec = 60L,
                    durationSeconds = 60L,
                    distanceMeters = 0.0,
                    durationPercentage = 100f,
                    distancePercentage = 0f
                )
            ),
            modeSummaries = listOf(
                com.atrainingtracker.trainingtracker.ui.aftermath.ActivityCarriageModeSummary(
                    mode = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP,
                    durationSeconds = 60L,
                    distanceMeters = 0.0,
                    durationPercentage = 100f,
                    distancePercentage = 0f,
                    segmentCount = 1
                )
            ),
            totalDurationSeconds = 60L,
            totalDistanceMeters = 0.0,
            startSec = 0L,
            endSec = 60L
        )
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(201L, any()) } returns WorkoutRepository.WorkoutDetailTelemetry(
            tracks = emptyMap(),
            hrZoneDistribution = null,
            powerZoneDistribution = null,
            activityCarriageTimeline = expectedTimeline
        )
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(202L, any()) } returns WorkoutRepository.WorkoutDetailTelemetry(
            tracks = mapOf(
                TrackType.BEST to listOf(
                    PathPoint(0.0, com.google.android.gms.maps.model.LatLng(48.1, 11.5)),
                    PathPoint(100.0, com.google.android.gms.maps.model.LatLng(48.101, 11.501))
                )
            ),
            hrZoneDistribution = null,
            powerZoneDistribution = null,
            activityCarriageTimeline = null
        )

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        viewModel.loadAftermathData(createWorkout(201L).copy(trainer = true))
        advanceUntilIdle()

        assertEquals(expectedTimeline, viewModel.uiState.value.activityCarriageTimeline)

        // Switching to GPS workout without carriage data clears stale timeline
        viewModel.loadAftermathData(createWorkout(202L))
        advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.activityCarriageTimeline)

        // GPS workout with carriage data propagates via tracks branch (L253-257)
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(203L, any()) } returns WorkoutRepository.WorkoutDetailTelemetry(
            tracks = mapOf(
                TrackType.BEST to listOf(
                    PathPoint(0.0, com.google.android.gms.maps.model.LatLng(48.2, 11.6)),
                    PathPoint(150.0, com.google.android.gms.maps.model.LatLng(48.202, 11.602))
                )
            ),
            hrZoneDistribution = null,
            powerZoneDistribution = null,
            activityCarriageTimeline = expectedTimeline
        )
        viewModel.loadAftermathData(createWorkout(203L))
        advanceUntilIdle()
        assertEquals(expectedTimeline, viewModel.uiState.value.activityCarriageTimeline)
    }

    @Test
    fun testReloadSameWorkoutAfterDeferredSync_refreshesHrZonesAndTelemetryWithoutDroppingTracks() = runTest {
        // TST-SET-121.3
        val initialTracks = mapOf(
            TrackType.BEST to listOf(
                PathPoint(0.0, LatLng(48.1, 11.5)),
                PathPoint(100.0, LatLng(48.101, 11.501))
            )
        )
        val updatedHrZones = com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData(
            totalActiveTimeSec = 300L,
            entries = listOf(
                com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry(
                    zoneIndex = 2,
                    zoneLabelResId = com.atrainingtracker.R.string.zone_2_label,
                    durationSec = 300L,
                    percentage = 100f,
                    color = androidx.compose.ui.graphics.Color.Green
                )
            )
        )

        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(301L, any()) } returnsMany listOf(
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = initialTracks,
                hrZoneDistribution = null,
                powerZoneDistribution = null
            ),
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = initialTracks,
                hrZoneDistribution = updatedHrZones,
                powerZoneDistribution = null
            )
        )

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        val workout = createWorkout(301L)

        viewModel.loadAftermathData(workout)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.hrZoneDistribution)
        assertEquals(1, viewModel.uiState.value.tracks.size)

        viewModel.loadAftermathData(workout.copy(polarSyncPending = false))
        advanceUntilIdle()
        assertEquals(301L, viewModel.uiState.value.loadedWorkoutId)
        assertEquals(updatedHrZones, viewModel.uiState.value.hrZoneDistribution)
        assertEquals(1, viewModel.uiState.value.tracks.size)
    }

    /**
     * TST-UI-056 (REQ-MAP-013): Verifies toggling technical track types persists via
     * MyPreferenceManager and survives ViewModel recreation.
     */
    @Test
    fun toggleTrackTypeEnabled_persistsSelectionAcrossViewModelRecreation_TST_UI_056() = runTest(testDispatcher) {
        // TST-UI-056
        val persistedTrackTypes = MutableStateFlow(setOf(TrackType.BEST.name))
        val mockPrefManager = mockk<MyPreferenceManager>(relaxed = true)
        every { mockPrefManager.enabledTrackTypesFlow } returns persistedTrackTypes
        coEvery { mockPrefManager.setTrackTypeEnabled(any(), any()) } answers {
            val typeName = firstArg<String>()
            val enabled = secondArg<Boolean>()
            persistedTrackTypes.value = if (enabled) {
                persistedTrackTypes.value + typeName
            } else {
                persistedTrackTypes.value - typeName
            }
        }
        MyPreferenceManager.setInstanceForTesting(mockPrefManager)

        val vm1 = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        val collectJob1 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm1.enabledTrackTypes.collect()
        }
        advanceUntilIdle()
        assertEquals(setOf(TrackType.BEST), vm1.enabledTrackTypes.value)

        vm1.toggleTrackTypeEnabled(TrackType.GPS)
        advanceUntilIdle()
        assertTrue(vm1.enabledTrackTypes.value.contains(TrackType.GPS))
        collectJob1.cancel()

        // Recreate ViewModel simulating workout reopen -> persisted preference restored
        val vm2 = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        val collectJob2 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm2.enabledTrackTypes.collect()
        }
        advanceUntilIdle()
        assertEquals(setOf(TrackType.BEST, TrackType.GPS), vm2.enabledTrackTypes.value)
        collectJob2.cancel()
    }

    /**
     * TST-MAP-072.1 (REQ-MAP-069.3): Verifies cold-start async hydration of climbs and favorite
     * locations updates AftermathMapUIState reactively after loadAftermathData() completes and
     * survives subsequent workout switches without resetting to emptyList().
     */
    @Test
    fun reactiveClimbsAndKnownLocations_hydrateAfterColdStartAndSurviveWorkoutSwitch() = runTest(testDispatcher) {
        val climbsFlow = MutableStateFlow<List<Climb>>(emptyList())
        val locationsFlow = MutableStateFlow<List<KnownLocationItem>>(emptyList())
        val viewModel = TrackOnMapAftermathViewModel(
            application = mockApplication,
            ioDispatcher = testDispatcher,
            climbsFlowProvider = { climbsFlow },
            knownLocationsFlowProvider = { locationsFlow }
        )

        // Cold-start workout load finishes while repositories are still hydrating from SQLite
        viewModel.loadAftermathData(createWorkout(101L))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.climbs.isEmpty())
        assertTrue(viewModel.uiState.value.knownLocations.isEmpty())

        // Repositories finish async hydration later -> uiState updates reactively without re-opening workout
        val hydratedClimb = Climb(
            id = 77L,
            name = "Olympiaberg",
            routeId = 10L,
            startLat = 48.168,
            startLng = 11.5463,
            endLat = 48.1765,
            endLng = 11.562,
            distanceMeters = 600.0,
            elevationGainMeters = 45.0,
            avgGradePercent = 7.5,
            maxGradePercent = 11.0,
            category = ClimbCategory.CAT_4
        )
        val hydratedLocation = KnownLocationItem(
            id = 88L,
            name = "Olympiapark",
            altitude = 515.0,
            radius = 100,
            latLng = LatLng(48.1731, 11.5466),
            hitCount = 5,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )
        climbsFlow.value = listOf(hydratedClimb)
        locationsFlow.value = listOf(hydratedLocation)
        advanceUntilIdle()

        assertEquals(listOf(hydratedClimb), viewModel.uiState.value.climbs)
        assertEquals(listOf(hydratedLocation), viewModel.uiState.value.knownLocations)

        // Switching to another workout must preserve already-hydrated global climbs & favorite locations
        viewModel.loadAftermathData(createWorkout(202L))
        advanceUntilIdle()
        assertEquals(listOf(hydratedClimb), viewModel.uiState.value.climbs)
        assertEquals(listOf(hydratedLocation), viewModel.uiState.value.knownLocations)
    }

    /**
     * TST-UI-279 (REQ-UI-319, ATT-10019): Workout detail and full-screen map segments use the
     * two-layer X-Ray z-index sandwich (`zIndex = 4f`, `overlayZIndex = 30f`, `isDashed = true`)
     * so stretches overlapping the tracked workout (`12f`) appear dashed pixel-for-pixel while
     * bare stretches render uniformly solid at contextual alpha with zero double-darkening.
     */
    @Tst("TST-UI-279")
    @Test
    fun loadAftermathData_emitsTwoLayerXRaySandwichSegmentsForTrackAndFullscreenMaps() = runTest(testDispatcher) {
        val trackLatLngs = (0..12).map { i -> LatLng(48.1370, 11.5700 + i * 0.0005) }
        val trackPath = trackLatLngs.mapIndexed { idx, pt -> PathPoint(distance = idx * 37.0, latLng = pt, altitude = 520.0) }
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(777L, BSportType.BIKE) } returns
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = mapOf(TrackType.BEST to trackPath),
                hrZoneDistribution = null,
                powerZoneDistribution = null
            )

        val partialOverlapPts = (2..8).map { i -> LatLng(48.1370, 11.5700 + i * 0.0005) } +
            (1..4).map { i -> LatLng(48.1370 + i * 0.0005, 11.5740) }
        val offTrackPts = (0..6).map { i -> LatLng(48.1500, 11.5900 + i * 0.0005) }

        val partialSegment = com.atrainingtracker.trainingtracker.segments.SegmentWithPath(
            summary = com.atrainingtracker.trainingtracker.segments.SegmentSummary(
                stravaId = 5001L, name = "Partial-Overlap Climb", bSportType = BSportType.BIKE,
                climbCategory_raw = 0, climbCategory = "", prTime_raw = 60, prTime = "1:00",
                city = "Munich", distance = "0.4 km", distance_raw = 400.0, averageGrade_raw = 3.0,
                averageGrade = "3.0%", maxGrade = "5.0%", elevationGain_raw = 10.0, elevationGain = "10 m",
                elevationMin = "520 m", elevationMax = "530 m", map_polyline = ""
            ),
            path = partialOverlapPts.mapIndexed { idx, pt -> PathPoint(idx * 37.0, pt, 520.0) },
            latLngs = partialOverlapPts
        )
        val offTrackSegment = partialSegment.copy(
            summary = partialSegment.summary.copy(stravaId = 5002L, name = "Nearby Off-Track"),
            path = offTrackPts.mapIndexed { idx, pt -> PathPoint(idx * 37.0, pt, 520.0) },
            latLngs = offTrackPts
        )
        every { SegmentsRepository.getInstance(any()).allSegmentsWithPath } returns
            MutableStateFlow(listOf(partialSegment, offTrackSegment))

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        viewModel.loadAftermathData(createWorkout(777L))
        advanceUntilIdle()

        val uiSegments = viewModel.uiState.value.segments
        assertEquals(2, uiSegments.size)
        uiSegments.forEach { seg ->
            assertTrue("Segment ${seg.stravaId} must enable two-layer X-Ray sandwich (REQ-UI-319)", seg.isDashed)
            assertEquals(MapVisualization.SEGMENT_BASE_Z_INDEX, seg.zIndex, 0.001f)
            assertEquals(MapVisualization.SEGMENT_Z_INDEX, seg.overlayZIndex ?: -1f, 0.001f)
            assertEquals(MapVisualization.SEGMENT_DASH_PATTERN, seg.pattern)
        }
        val bestTrack = viewModel.uiState.value.tracks.first { it.type == TrackType.BEST }
        assertTrue(
            "Workout track base (${bestTrack.zIndex}) must sit strictly between segment base (${MapVisualization.SEGMENT_BASE_Z_INDEX}) and overlay (${MapVisualization.SEGMENT_Z_INDEX})",
            bestTrack.zIndex > MapVisualization.SEGMENT_BASE_Z_INDEX &&
                bestTrack.zIndex < MapVisualization.SEGMENT_Z_INDEX
        )

        val fullscreen = resolveFullscreenWorkoutMapContent(
            tracks = viewModel.uiState.value.tracks,
            segments = uiSegments,
            routes = viewModel.uiState.value.routes,
            markers = viewModel.uiState.value.markers,
            lapSegment = emptyList(),
            lapStartMarkerTitle = "Lap Start",
            lapEndMarkerTitle = "Lap End",
            enabledTrackTypes = setOf(TrackType.BEST),
            showTechnicalTracks = false
        )
        fullscreen.segments.forEach { seg ->
            assertTrue(seg.isDashed)
            assertEquals(MapVisualization.SEGMENT_BASE_Z_INDEX, seg.zIndex, 0.001f)
            assertEquals(MapVisualization.SEGMENT_Z_INDEX, seg.overlayZIndex ?: -1f, 0.001f)
        }
    }

    /**
     * TST-PER-046.8 (REQ-PER-038, ATT-10351): Even when `PolyUtil.simplify` collapses a straight-line
     * 61-min run (`3,661` 1-Hz GPS samples) down to a handful of corner vertices for Google Maps,
     * `TrackOnMapAftermathViewModel` preserves pre-simplification `hrvTelemetryPath` and full-resolution
     * `hrvDurabilityResult` (both via `loadWorkoutDetailTelemetry` and the pre-simplification fallback).
     */
    @Tst("TST-PER-046.8")
    @Test
    fun loadAftermathData_preservesPreSimplificationHrvTelemetryAndDurabilityDespitePolyUtilSimplify() = runTest(testDispatcher) {
        val refSpeed = 2.161
        // Straight-line road with 2 sharp 90-deg turns -> PolyUtil.simplify collapses 3,661 pts to < 10 vertices!
        val fullRunPath = (1..3661).map { t ->
            val latLng = when {
                t <= 1200 -> LatLng(48.1000 + t * 0.00001, 11.5000)
                t <= 2400 -> LatLng(48.1120, 11.5000 + (t - 1200) * 0.00001)
                else -> LatLng(48.1120 + (t - 2400) * 0.00001, 11.5120)
            }
            PathPoint(
                distance = t * refSpeed,
                latLng = latLng,
                altitude = 520.0,
                timeSec = t.toLong(),
                hr = 148,
                power = null,
                speedMps = refSpeed,
                hrvDfaA1 = if (t > 2761) 0.72 else 0.43,
                hrvArtifactRate = 0.3
            )
        }
        val expectedDurability = com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCalculator.calculateDurability(fullRunPath)
        val expectedHrvPath = com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCalculator.sampleUniformHrvTelemetry(fullRunPath)

        // 1. Primary path: loadWorkoutDetailTelemetry provides pre-simplification HRV path & durability result
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(8469L, BSportType.RUN) } returns
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = mapOf(TrackType.BEST to fullRunPath),
                hrZoneDistribution = null,
                powerZoneDistribution = null,
                hrvTelemetryPath = expectedHrvPath,
                hrvDurabilityResult = expectedDurability
            )

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        viewModel.loadAftermathData(createWorkout(8469L).copy(bSportType = BSportType.RUN))
        advanceUntilIdle()

        val statePrimary = viewModel.uiState.value
        val simplifiedBest = statePrimary.tracks.first { it.type == TrackType.BEST }.path
        assertTrue("Map polyline must still be simplified by PolyUtil (< 50 vertices), got ${simplifiedBest.size}", simplifiedBest.size < 50)
        assertEquals(expectedHrvPath.size, statePrimary.hrvTelemetryPath.size)
        assertEquals(com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityStatus.VALID, statePrimary.hrvDurabilityResult?.status)
        assertEquals(com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityRegime.MEDIUM_ENDURANCE, statePrimary.hrvDurabilityResult?.regime)
        assertEquals(901L, statePrimary.hrvDurabilityResult?.freshMatchedSeconds)
        assertEquals(900L, statePrimary.hrvDurabilityResult?.lateMatchedSeconds)

        // 2. Fallback path: loadWorkoutDetailTelemetry returns empty HRV fields -> ViewModel derives from fullPath BEFORE PolyUtil.simplify
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(8470L, BSportType.RUN) } returns
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = mapOf(TrackType.BEST to fullRunPath),
                hrZoneDistribution = null,
                powerZoneDistribution = null
            )
        viewModel.loadAftermathData(createWorkout(8470L).copy(bSportType = BSportType.RUN))
        advanceUntilIdle()

        val stateFallback = viewModel.uiState.value
        assertTrue("Fallback map polyline must still be simplified (< 50 vertices)", stateFallback.tracks.first { it.type == TrackType.BEST }.path.size < 50)
        assertEquals(expectedHrvPath.size, stateFallback.hrvTelemetryPath.size)
        assertEquals(com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityStatus.VALID, stateFallback.hrvDurabilityResult?.status)
        assertEquals(901L, stateFallback.hrvDurabilityResult?.freshMatchedSeconds)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-052.6")
    fun loadAftermathData_propagatesTracklessSingleSourceNamesAndResetsOnWorkoutSwitch() = runTest {
        val indoorPoints = listOf(
            PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), timeSec = 0L, hr = 142, power = 210),
            PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), timeSec = 10L, hr = 146, power = 225)
        )
        val expectedSources = mapOf(
            TelemetryMetricType.HEART_RATE to "Polar H10",
            TelemetryMetricType.POWER to "Assioma Duo"
        )
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(104841L, BSportType.BIKE) } returns
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = emptyMap(),
                hrZoneDistribution = null,
                powerZoneDistribution = null,
                singleSourceNames = expectedSources
            )
        coEvery { mockWorkoutRepo.loadTracklessWorkoutTelemetry(104841L) } returns (indoorPoints to emptyMap())

        val viewModel = TrackOnMapAftermathViewModel(mockApplication, ioDispatcher = testDispatcher)
        viewModel.loadAftermathData(createWorkout(104841L).copy(bSportType = BSportType.BIKE, mapPolyline = ""))
        advanceUntilIdle()

        val tracklessState = viewModel.uiState.value
        assertEquals(2, tracklessState.telemetryPath.size)
        assertEquals(expectedSources, tracklessState.singleSourceNames)

        // Switching to a different legacy workout (!isSameWorkout) must reset stale singleSourceNames cleanly
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(104842L, BSportType.RUN) } returns
            WorkoutRepository.WorkoutDetailTelemetry(
                tracks = emptyMap(),
                hrZoneDistribution = null,
                powerZoneDistribution = null,
                singleSourceNames = emptyMap()
            )
        coEvery { mockWorkoutRepo.loadTracklessWorkoutTelemetry(104842L) } returns (emptyList<PathPoint>() to emptyMap())

        viewModel.loadAftermathData(createWorkout(104842L).copy(bSportType = BSportType.RUN, mapPolyline = ""))
        // Immediate Phase 1 reset before IO coroutine completes
        assertTrue(
            "Switching workouts (!isSameWorkout) must clear singleSourceNames immediately",
            viewModel.uiState.value.singleSourceNames.isEmpty()
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.singleSourceNames.isEmpty())
    }

    @Tst("TST-STB-053.4")
    @Test
    fun loadAftermathData_toleratesMalformedPolylinePreservesConcurrentStateAndPropagatesCancellation() = runTest(testDispatcher) {
        val climbsFlow = MutableStateFlow<List<Climb>>(emptyList())
        val locationsFlow = MutableStateFlow<List<KnownLocationItem>>(emptyList())
        val expectedMarkers = listOf(
            LocationMarker(position = LatLng(48.137, 11.575), iconResId = 0, title = "Start")
        )
        coEvery { mockWorkoutRepo.getWorkoutMarkers(any()) } returns expectedMarkers

        val viewModel = TrackOnMapAftermathViewModel(
            application = mockApplication,
            ioDispatcher = testDispatcher,
            climbsFlowProvider = { climbsFlow },
            knownLocationsFlowProvider = { locationsFlow }
        )

        // Malformed polyline & encoded streams must not abort Phases 3-8
        val malformedWorkout = createWorkout(5001L).copy(
            mapPolyline = "~~~truncated_malformed_polyline",
            encodedAltitudes = "~~~bad",
            encodedDistances = "~~~bad"
        )
        viewModel.loadAftermathData(malformedWorkout)
        advanceUntilIdle()
        assertEquals(expectedMarkers, viewModel.uiState.value.markers)
        assertFalse(viewModel.uiState.value.isLoading)

        // Verify CancellationException in loadWorkoutDetailTelemetry propagates (cancelling loadJob rather than falling back)
        coEvery { mockWorkoutRepo.loadWorkoutDetailTelemetry(5002L, any()) } throws kotlinx.coroutines.CancellationException("cancelled mid-load")
        viewModel.loadAftermathData(createWorkout(5002L))
        advanceUntilIdle()
        assertTrue("CancellationException must cancel loadJob instead of being swallowed", viewModel.currentLoadJob?.isCancelled == true)

        // Verify atomic _uiState.update preserves concurrently hydrated climbs/knownLocations across updateFtp/updateHrZones
        val hydratedClimb = Climb(
            id = 91L, name = "Peak", routeId = 1L,
            startLat = 48.1, startLng = 11.5, endLat = 48.2, endLng = 11.6,
            distanceMeters = 500.0, elevationGainMeters = 40.0, avgGradePercent = 8.0, maxGradePercent = 12.0,
            category = ClimbCategory.CAT_4
        )
        climbsFlow.value = listOf(hydratedClimb)
        advanceUntilIdle()
        val mockSettings = mockk<com.atrainingtracker.trainingtracker.settings.SettingsDataStore>(relaxed = true)
        val mockMetrics = mockk<com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository>(relaxed = true)
        mockkObject(com.atrainingtracker.trainingtracker.settings.SettingsDataStore.Companion)
        every { com.atrainingtracker.trainingtracker.settings.SettingsDataStore.getInstance(any()) } returns mockSettings
        mockkObject(com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.Companion)
        every { com.atrainingtracker.trainingtracker.ui.athleteprofile.AthleteMetricsRepository.getInstance(any()) } returns mockMetrics
        viewModel.updateFtp(290)
        viewModel.updateHrZones(145, 172)
        advanceUntilIdle()
        assertEquals(listOf(hydratedClimb), viewModel.uiState.value.climbs)
        assertNotNull(viewModel.uiState.value.powerThresholds)
        assertNotNull(viewModel.uiState.value.hrThresholds)
    }

    @Tst("TST-STB-053.4")
    @Test
    fun simplifyPathPoints_preservesDuplicateOutAndBackClosedLoopVerticesAndGuardsNonPositiveTolerance() {
        // Out-and-back / closed loop with > 800 points and stationary duplicate coordinates
        val start = LatLng(48.1000, 11.5000)
        val fullLoop = buildList {
            // 100 stationary duplicate points at start
            for (i in 0 until 100) add(PathPoint(distance = i * 0.1, latLng = start, altitude = 500.0 + i * 0.01, timeSec = i.toLong()))
            // Outbound leg to turnaround (350 pts)
            for (i in 1..350) {
                val f = i / 350.0
                add(PathPoint(distance = 10.0 + i * 10.0, latLng = LatLng(48.1000 + f * 0.02, 11.5000 + f * 0.02), altitude = 520.0 + i * 0.1, timeSec = (100 + i).toLong()))
            }
            // Return leg back to exact start coordinate (closed loop, 400 pts)
            for (i in 1..400) {
                val f = 1.0 - (i / 400.0)
                add(PathPoint(distance = 3510.0 + i * 10.0, latLng = LatLng(48.1000 + f * 0.02, 11.5000 + f * 0.02), altitude = 555.0 - i * 0.1, timeSec = (450 + i).toLong()))
            }
        }
        assertTrue(fullLoop.size > 800)
        assertEquals(fullLoop.first().latLng, fullLoop.last().latLng)
        val turnaroundPoint = fullLoop[449]

        val simplified = simplifyPathPoints(fullLoop, toleranceMeters = 5.0)
        assertTrue("Closed loop must split at farthest turnaround vertex (got ${simplified.size} pts)", simplified.size >= 3)
        assertEquals("First point must keep index 0 distance", fullLoop.first().distance, simplified.first().distance, 1e-6)
        assertEquals("Last point must keep final loop distance (not collide with index 0)", fullLoop.last().distance, simplified.last().distance, 1e-6)
        assertTrue("Turnaround vertex with exact telemetry must be preserved", simplified.any { it == turnaroundPoint })

        // Non-positive or NaN tolerance returns fullPath unchanged
        assertEquals(fullLoop.size, simplifyPathPoints(fullLoop, 0.0).size)
        assertEquals(fullLoop.size, simplifyPathPoints(fullLoop, Double.NaN).size)
    }
}
