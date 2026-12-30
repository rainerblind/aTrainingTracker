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
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPort
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Unit test suite verifying multi-sport candidate derivation, cost-minimization ranking,
 * and suggested sport dropdown expansion in [EditWorkoutViewModel] according to REQ-SET-064 and TST-SET-056 (ATT-820).
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-SET-021, TST-SET-056
class EditWorkoutClusteringTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockSportTypeDatabaseManager: SportTypeDatabaseManager
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine

    private val initialWorkoutLoadedLiveEvent = MutableLiveData<WorkoutData>()

    private val sportEinkaufen = SimpleSportTypeInfo(150L, "Einkaufen", BSportType.BIKE)
    private val sportRunning = SimpleSportTypeInfo(200L, "Running", BSportType.RUN)
    private val sportCycling = SimpleSportTypeInfo(100L, "Road Cycling", BSportType.BIKE)
    private val sportRadeln = SimpleSportTypeInfo(101L, "Radeln", BSportType.BIKE)
    private val sportGravel = SimpleSportTypeInfo(102L, "Gravel", BSportType.BIKE)

    private val clusterEinkaufen = WorkoutCluster(
        id = 10L,
        name = "Bakery Commute",
        startLat = 48.0,
        startLng = 11.0,
        endLat = 48.01,
        endLng = 11.01,
        maxDispLat = 48.005,
        maxDispLng = 11.005,
        refDistance = 2500.0,
        hitCount = 3,
        bSportType = BSportType.BIKE,
        probableSportId = 150L
    )

    private val clusterRunning = WorkoutCluster(
        id = 20L,
        name = "Bakery Commute Run",
        startLat = 48.0,
        startLng = 11.0,
        endLat = 48.01,
        endLng = 11.01,
        maxDispLat = 48.005,
        maxDispLng = 11.005,
        refDistance = 2500.0,
        hitCount = 2,
        bSportType = BSportType.RUN,
        probableSportId = 200L
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockApplication = mockk(relaxed = true)
        every { mockApplication.getString(R.string.all_sports) } returns "+ all sports +"
        every { mockApplication.getString(R.string.all_shoes) } returns "+ all shoes +"
        every { mockApplication.getString(R.string.all_bikes) } returns "+ all bikes +"
        every { mockApplication.getString(R.string.no_equipment) } returns "- none -"

        mockWorkoutRepository = mockk(relaxed = true)
        mockEquipmentRepository = mockk(relaxed = true)
        mockSportTypesRepository = mockk(relaxed = true)
        mockSportTypeDatabaseManager = mockk(relaxed = true)
        mockDiscoveryManager = mockk(relaxed = true)
        mockClusterEngine = mockk(relaxed = true)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        SportTypeDatabaseManager.resetForTesting(mockSportTypeDatabaseManager)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        every { mockEquipmentRepository.equipmentList } returns emptyList()
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            sportEinkaufen, sportRunning, sportCycling, sportRadeln, sportGravel
        )
        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveEvent

        every { mockSportTypeDatabaseManager.getBSportType(150L) } returns BSportType.BIKE
        every { mockSportTypeDatabaseManager.getBSportType(200L) } returns BSportType.RUN
        every { mockSportTypeDatabaseManager.getBSportType(100L) } returns BSportType.BIKE
        every { mockSportTypeDatabaseManager.getBSportType(101L) } returns BSportType.BIKE
        every { mockSportTypeDatabaseManager.getBSportType(102L) } returns BSportType.BIKE
        every { mockSportTypeDatabaseManager.getUIName(150L) } returns "Einkaufen"
        every { mockSportTypeDatabaseManager.getUIName(200L) } returns "Running"
        every { mockSportTypeDatabaseManager.getUIName(100L) } returns "Road Cycling"
        every { mockSportTypeDatabaseManager.getUIName(101L) } returns "Radeln"
        every { mockSportTypeDatabaseManager.getUIName(102L) } returns "Gravel"
        every { mockSportTypesRepository.getBSportType(any()) } answers { mockSportTypeDatabaseManager.getBSportType(firstArg()) }
        every { mockSportTypesRepository.getUIName(any()) } answers { mockSportTypeDatabaseManager.getUIName(firstArg()) }
        every { mockSportTypesRepository.getStravaName(any()) } answers { mockSportTypeDatabaseManager.getStravaName(firstArg()) }

        every { mockSportTypeDatabaseManager.getStravaName(any()) } returns null
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        com.atrainingtracker.trainingtracker.MyPreferenceManager.setInstanceForTesting(mockk(relaxed = true))
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            mockk(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.MyPreferenceManager.setInstanceForTesting(null)
        ClusterWorkoutDataPortRegistry.resetForTesting()
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)

        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createBakeryCommuteWorkout(
        bSportType: BSportType = BSportType.UNKNOWN,
        sportName: String = "Other",
        sportId: Long = 1L,
        avgSpeedMps: Double = 2.78
    ): WorkoutData {
        return WorkoutData(
            id = 42L,
            finished = true,
            fileBaseName = "commute_42",
            workoutName = "commute_42",
            sportId = sportId,
            sportName = sportName,
            bSportType = bSportType,
            startTimeS = 1773129600L,
            formattedDate = "10.09.2026",
            formattedTime = "07:30",
            localDateTime = LocalDateTime.now(),
            equipmentName = null,
            equipmentId = -1L,
            commute = true,
            trainer = false,
            mapPolyline = "mock_polyline",
            encodedAltitudes = "mock_alt",
            encodedDistances = "mock_dist",
            uploadToStrava = 0,
            totalDistance = 2500.0,
            maxDisplacement = 1200.0,
            activeTimeSec = 900L,
            totalTimeSec = 950L,
            avgSpeedMps = avgSpeedMps,
            ascentMeters = 20L,
            descentMeters = 20L,
            minAltitude = 500.0,
            maxAltitude = 520.0,
            minAltitudeLatLng = LatLng(48.0, 11.0),
            maxAltitudeLatLng = LatLng(48.005, 11.005),
            startLatLng = LatLng(48.0, 11.0),
            endLatLng = LatLng(48.01, 11.01),
            maxDisplacementLatLng = LatLng(48.005, 11.005),
            description = null,
            goal = null,
            method = null,
            stravaSportName = null
        )
    }

    @Test
    fun fetchClusterSuggestions_withSensorlessAmbiguousSpeed_evaluatesBothRunAndBikeCandidates() = runTest(testDispatcher) {
        // Given: Sensorless workout at 2.78 m/s (~10 km/h) matching both Running (RUN) and Einkaufen (BIKE)
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.UNKNOWN)
        every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, 2.78) } returns setOf(BSportType.RUN, BSportType.BIKE)

        val capturedCandidates = slot<Set<BSportType>>()
        every {
            mockClusterEngine.getClusterScores(
                start = any(),
                end = any(),
                apex = any(),
                distance = any(),
                workoutName = any(),
                candidateSportTypes = capture(capturedCandidates),
                minAltPos = any(),
                maxAltPos = any(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(clusterEinkaufen to 0.25, clusterRunning to 0.40)

        // When: Initializing ViewModel and loading workout
        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        // Then: Candidate sport types passed to cluster engine must contain both RUN and BIKE
        assertTrue(capturedCandidates.isCaptured)
        assertEquals(setOf(BSportType.RUN, BSportType.BIKE), capturedCandidates.captured)

        // And: Lowest cost cluster (Einkaufen, cost 0.25) is ranked #1 in suggestions
        val suggestions = viewModel.clusterSuggestions.value
        assertEquals(2, suggestions.size)
        assertEquals(clusterEinkaufen.id, suggestions[0].first.id)
        assertEquals(0.25, suggestions[0].second, 0.001)
        assertEquals(clusterRunning.id, suggestions[1].first.id)
        assertEquals(0.40, suggestions[1].second, 0.001)
    }

    @Test
    fun fetchClusterSuggestions_whenInitiallyGuessedAsRun_doesNotPenalizeBikeClusterWhenSpeedMatchesBoth() = runTest(testDispatcher) {
        // Given: Tracking completion guessed sport as RUN, but workout was sensorless and speed matches both RUN and BIKE
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.RUN, sportName = "Running", sportId = 200L)
        every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, 2.78) } returns setOf(BSportType.RUN, BSportType.BIKE)

        val capturedCandidates = slot<Set<BSportType>>()
        every {
            mockClusterEngine.getClusterScores(
                start = any(),
                end = any(),
                apex = any(),
                distance = any(),
                workoutName = any(),
                candidateSportTypes = capture(capturedCandidates),
                minAltPos = any(),
                maxAltPos = any(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(clusterEinkaufen to 0.25, clusterRunning to 0.40)

        // When: Initializing ViewModel
        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        // Then: Candidate sports must include BIKE despite workout.bSportType == RUN
        assertTrue(capturedCandidates.isCaptured)
        assertEquals(setOf(BSportType.RUN, BSportType.BIKE), capturedCandidates.captured)
        assertEquals(clusterEinkaufen.id, viewModel.clusterSuggestions.value.first().first.id)
    }

    @Test
    fun updateSuggestedSportTypeNames_withSensorlessAmbiguousSpeed_includesSportsAcrossBaseSports() = runTest(testDispatcher) {
        // Given: Sensorless workout matching both Running and Einkaufen
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.UNKNOWN)
        every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, 2.78) } returns setOf(BSportType.RUN, BSportType.BIKE)
        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(BSportType.UNKNOWN, 2.78) } returns setOf("Running", "Einkaufen")

        // When: Initializing ViewModel
        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        // Then: Suggested dropdown must contain both Running and Einkaufen
        val dropdownNames = viewModel.sportTypeNames.value
        assertNotNull(dropdownNames)
        assertTrue(dropdownNames!!.contains("Running"))
        assertTrue(dropdownNames.contains("Einkaufen"))
    }

    @Test
    fun fetchClusterSuggestions_withHardwareSensors_preservesStrictHardwareSovereignty() = runTest(testDispatcher) {
        // Given: Workout recorded with dedicated cadence sensor linked to BIKE (REQ-SET-030)
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.BIKE)
        every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns setOf(150L) // linked to Einkaufen (BIKE)
        every { mockSportTypeDatabaseManager.getBSportType(150L) } returns BSportType.BIKE

        val capturedCandidates = slot<Set<BSportType>>()
        every {
            mockClusterEngine.getClusterScores(
                start = any(),
                end = any(),
                apex = any(),
                distance = any(),
                workoutName = any(),
                candidateSportTypes = capture(capturedCandidates),
                minAltPos = any(),
                maxAltPos = any(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(clusterEinkaufen to 0.25)

        // When: Initializing ViewModel
        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        // Then: Candidates must strictly be {BIKE}, excluding RUN
        assertTrue(capturedCandidates.isCaptured)
        assertEquals(setOf(BSportType.BIKE), capturedCandidates.captured)
    }

    @Test
    fun fetchClusterSuggestions_whenUserManuallyChangesSport_restrictsCandidatesToSelectedSport() = runTest(testDispatcher) {
        // Given: Ambiguous workout loaded
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.UNKNOWN)
        every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, 2.78) } returns setOf(BSportType.RUN, BSportType.BIKE)

        val capturedCandidates = mutableListOf<Set<BSportType>>()
        every {
            mockClusterEngine.getClusterScores(
                start = any(),
                end = any(),
                apex = any(),
                distance = any(),
                workoutName = any(),
                candidateSportTypes = capture(capturedCandidates),
                minAltPos = any(),
                maxAltPos = any(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(clusterRunning to 0.30)

        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        // When: User explicitly changes sport to Running in UI dropdown
        viewModel.updateSportName("Running")
        advanceUntilIdle()

        // Then: The second call to getClusterScores must strictly be {RUN}
        assertTrue(capturedCandidates.size >= 2)
        assertEquals(setOf(BSportType.RUN), capturedCandidates.last())
    }

    /**
     * TST-PER-049.1: createNewCluster rejects blank-only names and trims leading/trailing
     * whitespace before updating UI state and persisting (REQ-PER-041.1).
     */
    @Test
    fun createNewCluster_trimsWhitespaceAndRejectsBlank_TST_PER_049_1() = runTest(testDispatcher) {
        val workout = createBakeryCommuteWorkout(bSportType = BSportType.BIKE)
        every { mockApplication.getString(R.string.cluster_autoname_format, *anyVararg()) } answers {
            val formatArgs = args[1] as Array<*>
            "${formatArgs[0]} #${formatArgs[1]}"
        }

        val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = workout
        advanceUntilIdle()

        viewModel.createNewCluster("   ", hasCounter = true)
        verify(exactly = 0) {
            mockWorkoutRepository.createNewClusterFromWorkout(any<WorkoutData>(), any(), any(), any())
        }

        viewModel.createNewCluster("  Kurze Runde  ", hasCounter = true)
        assertEquals("Kurze Runde", viewModel.workoutData.value?.clusterName)
        assertEquals("Kurze Runde", viewModel.workoutData.value?.workoutName)
        verify(exactly = 1) {
            mockWorkoutRepository.createNewClusterFromWorkout(
                match<WorkoutData> { it.id == 42L },
                "Kurze Runde",
                true,
                null
            )
        }
    }

    private fun seedRealClusterEngineForDetour(
        directPath: List<LatLng>,
        detourPath: List<LatLng>,
        start: LatLng,
        end: LatLng,
        apex: LatLng
    ) {
        val directCluster = WorkoutCluster(
            id = 101L, name = "Zum Bäcker",
            startLat = start.latitude, startLng = start.longitude,
            endLat = end.latitude, endLng = end.longitude,
            maxDispLat = apex.latitude, maxDispLng = apex.longitude,
            refDistance = 1900.0, hitCount = 1, bSportType = BSportType.BIKE, probableSportId = 150L,
            previewPaths = listOf(PolyUtil.encode(directPath))
        )
        val detourCluster = directCluster.copy(
            id = 102L, name = "Bäcker und Bank", previewPaths = listOf(PolyUtil.encode(detourPath))
        )
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.useSportTypeForClustering() } returns true
        every { TrainingApplication.useAltitudePosForClustering() } returns false
        every { TrainingApplication.getClusterTolEndpoints() } returns 200f
        every { TrainingApplication.getClusterTolApex() } returns 400f
        every { TrainingApplication.getClusterTolDistance() } returns 0.20f

        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        every { mockClusterRepo.getAllClustersSync() } returns listOf(detourCluster, directCluster)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        val mockPort = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { mockPort.getWorkoutCountsForAllClusters() } returns mapOf(101L to 1, 102L to 1)
        ClusterWorkoutDataPortRegistry.setTestOverride(mockPort)
        WorkoutClusterEngine.resetForTesting(null)
        every { mockApplication.applicationContext } returns mockApplication
    }

    @Test
    fun fetchClusterSuggestions_decodesWorkoutPolylineToDiscriminateMidRouteDetour_TST_SET_097() =
        runTest(testDispatcher) {
            val start = LatLng(48.6900, 9.0100)
            val end = LatLng(48.6901, 9.0101)
            val apex = LatLng(48.6980, 9.0100)
            val directPath = listOf(
                start, LatLng(48.6925, 9.0100), LatLng(48.6950, 9.0100), apex,
                LatLng(48.6950, 9.0102), LatLng(48.6925, 9.0102), end
            )
            // ~185 m eastward mid-route detour sharing identical start, end, and apex
            val detourPath = listOf(
                start, LatLng(48.6925, 9.0125), LatLng(48.6950, 9.0125), apex,
                LatLng(48.6950, 9.0102), LatLng(48.6925, 9.0102), end
            )
            seedRealClusterEngineForDetour(directPath, detourPath, start, end, apex)

            val workout = createBakeryCommuteWorkout(
                bSportType = BSportType.BIKE, sportName = "Einkaufen", sportId = 150L
            ).copy(
                workoutName = "Morning Ride",
                mapPolyline = PolyUtil.encode(directPath),
                totalDistance = 1900.0,
                startLatLng = start, endLatLng = end, maxDisplacementLatLng = apex,
                minAltitudeLatLng = null, maxAltitudeLatLng = null
            )
            every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns setOf(150L)

            val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
            initialWorkoutLoadedLiveEvent.value = workout
            advanceUntilIdle()

            val suggestions = viewModel.clusterSuggestions.value
            assertEquals(2, suggestions.size)
            assertEquals("Zum Bäcker", suggestions[0].first.name)
            assertEquals("Bäcker und Bank", suggestions[1].first.name)
            assertTrue(
                "Corridor deviation must penalize the ~185 m detour cluster",
                suggestions[1].second > suggestions[0].second + 0.08
            )
        }

    @Test
    @Tst("TST-SET-056")
    fun updateSuggestedSportTypeNames_multiSportEquipment_showsOnlyLinkedSportsAndCurrentSport_TST_SET_056() =
        runTest(testDispatcher) {
            // Criterion 4: Bike linked to {Radeln, Einkaufen} with speed outside Einkaufen bracket
            val workout = createBakeryCommuteWorkout(
                bSportType = BSportType.BIKE,
                sportName = "Radeln",
                sportId = 101L,
                avgSpeedMps = 7.5
            )
            every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns setOf(101L, 150L)
            every {
                mockDiscoveryManager.getSpeedBasedSportTypeNames(BSportType.BIKE, 7.5)
            } returns setOf("Road Cycling", "Gravel", "Radeln")

            val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
            initialWorkoutLoadedLiveEvent.value = workout
            advanceUntilIdle()

            assertEquals(
                listOf("Radeln", "Einkaufen", "+ all sports +"),
                viewModel.sportTypeNames.value
            )

            // When current sport is not in the bike's linked set, it stays visible alongside linked sports only
            val nonLinkedCurrent = workout.copy(sportName = "Road Cycling", sportId = 100L)
            initialWorkoutLoadedLiveEvent.value = nonLinkedCurrent
            advanceUntilIdle()
            assertEquals(
                listOf("Road Cycling", "Radeln", "Einkaufen", "+ all sports +"),
                viewModel.sportTypeNames.value
            )
        }

    @Test
    @Tst("TST-SET-056")
    fun updateSuggestedSportTypeNames_singleAndZeroLinkedSports_unionsClusterAndSpeedSuggestions_TST_SET_056() =
        runTest(testDispatcher) {
            // Criterion 5a: 1 linked sport (Road Cycling) + assigned cluster (Einkaufen) + speed (Gravel)
            every { mockClusterEngine.getClusterById(10L) } returns clusterEinkaufen
            every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns setOf(100L)
            every {
                mockDiscoveryManager.getSpeedBasedSportTypeNames(BSportType.BIKE, 7.5)
            } returns setOf("Gravel")

            val singleLinkedWorkout = createBakeryCommuteWorkout(
                bSportType = BSportType.BIKE,
                sportName = "Road Cycling",
                sportId = 100L,
                avgSpeedMps = 7.5
            ).copy(clusterId = 10L, clusterName = clusterEinkaufen.name)

            val vmSingle = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
            initialWorkoutLoadedLiveEvent.value = singleLinkedWorkout
            advanceUntilIdle()
            assertEquals(
                listOf("Road Cycling", "Einkaufen", "Gravel", "+ all sports +"),
                vmSingle.sportTypeNames.value
            )

            // Criterion 5b: 0 linked sports (sensorless) + assigned cluster (Einkaufen) + speed (Running)
            every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns emptySet()
            every { mockDiscoveryManager.getLinkedSportTypeNames(42L) } returns emptySet()
            every {
                mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, 2.78)
            } returns setOf(BSportType.RUN, BSportType.BIKE)
            every {
                mockDiscoveryManager.getSpeedBasedSportTypeNames(BSportType.UNKNOWN, 2.78)
            } returns setOf("Running")

            val sensorlessWorkout = createBakeryCommuteWorkout(
                bSportType = BSportType.UNKNOWN,
                sportName = "Other",
                sportId = 1L,
                avgSpeedMps = 2.78
            ).copy(clusterId = 10L, clusterName = clusterEinkaufen.name)

            val vmSensorless = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
            initialWorkoutLoadedLiveEvent.value = sensorlessWorkout
            advanceUntilIdle()
            assertEquals(
                listOf("Other", "Running", "Einkaufen", "+ all sports +"),
                vmSensorless.sportTypeNames.value
            )
        }

    @Test
    @Tst("TST-SET-056")
    fun updateSuggestedSportTypeNames_refreshesOnPostProcessingAndClusterSelection_TST_SET_056() =
        runTest(testDispatcher) {
            val allWorkoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
            every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
            every { mockDiscoveryManager.getLinkedSportTypeIds(42L) } returns setOf(100L)
            every {
                mockDiscoveryManager.getSpeedBasedSportTypeNames(BSportType.BIKE, 6.0)
            } returns setOf("Road Cycling")

            val initial = createBakeryCommuteWorkout(
                bSportType = BSportType.BIKE,
                sportName = "Road Cycling",
                sportId = 100L,
                avgSpeedMps = 6.0
            ).copy(clusterId = -1L, equipmentName = null, equipmentId = -1L)

            val viewModel = EditWorkoutViewModel(mockApplication, 42L, testDispatcher)
            initialWorkoutLoadedLiveEvent.value = initial
            advanceUntilIdle()
            assertEquals(listOf("Road Cycling", "+ all sports +"), viewModel.sportTypeNames.value)

            // Post-processing updates clusterId & equipmentName -> _sportTypeNames refreshes to include cluster sport
            every { mockClusterEngine.getClusterById(10L) } returns clusterEinkaufen
            allWorkoutsFlow.value = listOf(
                initial.copy(clusterId = 10L, clusterName = clusterEinkaufen.name, equipmentName = "CityBike", equipmentId = 77L)
            )
            advanceUntilIdle()
            assertTrue(
                "Post-processing cluster/equipment refresh must add Einkaufen",
                viewModel.sportTypeNames.value?.contains("Einkaufen") == true
            )

            // Reassigning cluster in editor via applyClusterIdentity refreshes _sportTypeNames directly
            val gravelCluster = clusterEinkaufen.copy(id = 30L, name = "Gravel Tour", probableSportId = 102L)
            viewModel.applyClusterIdentity(gravelCluster)
            advanceUntilIdle()
            assertTrue(
                "applyClusterIdentity must refresh _sportTypeNames with cluster sport",
                viewModel.sportTypeNames.value?.contains("Gravel") == true
            )
        }
}
