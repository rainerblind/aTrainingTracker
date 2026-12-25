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
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRetrySyncCoordinator
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Unit tests verifying workout classification tag handling in [EditWorkoutViewModel]
 * pursuant to REQ-REV-013.2 and TST-REV-014.1 (ATT-7517).
 *
 * Verifies mutual exclusivity between Commute and Trainer (Indoor),
 * while keeping Race independently combinable.
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-UNT-007
class EditWorkoutViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockSportTypeDatabaseManager: SportTypeDatabaseManager
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine

    private val initialWorkoutLoadedLiveEvent = MutableLiveData<WorkoutData>()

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

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.syncToHealthConnect() } returns false

        mockApplication = mockk(relaxed = true)
        every { mockApplication.getString(R.string.all_sports) } returns "+ all sports +"
        every { mockApplication.getString(R.string.all_shoes) } returns "+ all shoes +"
        every { mockApplication.getString(R.string.all_bikes) } returns "+ all bikes +"
        every { mockApplication.getString(R.string.no_equipment) } returns "- none -"
        every {
            mockApplication.getString(R.string.cluster_autoname_format, *anyVararg())
        } answers {
            val formatArgs = args[1] as Array<*>
            val name = formatArgs[0]
            val count = formatArgs[1]
            "$name #$count"
        }
        every {
            mockApplication.getString(R.string.workout_name_ride_from_with_distance, *anyVararg())
        } answers {
            val formatArgs = args[1] as Array<*>
            "Fahrt ab ${formatArgs[0]} (${formatArgs[1]})"
        }
        every { TrainingApplication.getUnit() } returns com.atrainingtracker.trainingtracker.MyUnits.METRIC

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
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE)
        )
        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveEvent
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
        PolarRetrySyncCoordinator.resetForTesting()
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)

        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createTestWorkout(
        commute: Boolean = false,
        trainer: Boolean = false,
        race: Boolean = false
    ): WorkoutData {
        return WorkoutData(
            id = 42L,
            finished = true,
            fileBaseName = "test_42",
            workoutName = "Test Ride",
            sportId = 1L,
            sportName = "Road Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1000L,
            formattedDate = "2026-11-13",
            formattedTime = "10:00",
            localDateTime = LocalDateTime.now(),
            commute = commute,
            trainer = trainer,
            race = race,
            equipmentName = null,
            equipmentId = -1L,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 10000.0,
            maxDisplacement = 5000.0,
            activeTimeSec = 1800L,
            totalTimeSec = 2000L,
            avgSpeedMps = 5.55,
            ascentMeters = 100L,
            descentMeters = 100L,
            minAltitude = 50.0,
            maxAltitude = 150.0,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Ride"
        )
    }

    private fun createViewModel(initialWorkout: WorkoutData): EditWorkoutViewModel {
        coEvery { mockWorkoutRepository.loadWorkout(initialWorkout.id) } coAnswers {
            initialWorkoutLoadedLiveEvent.value = initialWorkout
        }
        val vm = EditWorkoutViewModel(mockApplication, initialWorkout.id, testDispatcher)
        testDispatcher.scheduler.advanceUntilIdle()
        return vm
    }

    @Test
    fun testUpdateIsCommute_setsCommuteTrueAndClearsTrainer() {
        val initial = createTestWorkout(commute = false, trainer = true, race = false)
        val viewModel = createViewModel(initial)

        assertTrue("Initially trainer should be true", viewModel.workoutData.value?.trainer == true)
        assertFalse("Initially commute should be false", viewModel.workoutData.value?.commute == true)

        viewModel.updateIsCommute(true)

        val updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertTrue("Commute must be true after updateIsCommute(true)", updated!!.commute)
        assertFalse("Trainer must be cleared to false when commute is selected", updated.trainer)
    }

    @Test
    fun testUpdateIsTrainer_setsTrainerTrueAndClearsCommute() {
        val initial = createTestWorkout(commute = true, trainer = false, race = false)
        val viewModel = createViewModel(initial)

        assertTrue("Initially commute should be true", viewModel.workoutData.value?.commute == true)
        assertFalse("Initially trainer should be false", viewModel.workoutData.value?.trainer == true)

        viewModel.updateIsTrainer(true)

        val updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertTrue("Trainer must be true after updateIsTrainer(true)", updated!!.trainer)
        assertFalse("Commute must be cleared to false when trainer is selected", updated.commute)
    }

    @Test
    fun testUpdateIsRace_operatesIndependentlyOfCommuteAndTrainer() {
        val initial = createTestWorkout(commute = true, trainer = false, race = false)
        val viewModel = createViewModel(initial)

        viewModel.updateIsRace(true)

        var updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertTrue("Race must be true", updated!!.race)
        assertTrue("Commute must remain true", updated.commute)
        assertFalse("Trainer must remain false", updated.trainer)

        // Now toggle to trainer
        viewModel.updateIsTrainer(true)
        updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertTrue("Trainer must now be true", updated!!.trainer)
        assertFalse("Commute must now be false", updated.commute)
        assertTrue("Race must still remain true when trainer is toggled (Zwift race)", updated.race)

        // Toggle race off
        viewModel.updateIsRace(false)
        updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertFalse("Race must now be false", updated!!.race)
        assertTrue("Trainer must remain true", updated.trainer)
    }

    @Test
    fun testTogglingCommuteOff_doesNotAffectTrainer() {
        val initial = createTestWorkout(commute = true, trainer = false, race = false)
        val viewModel = createViewModel(initial)

        viewModel.updateIsCommute(false)

        val updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertFalse("Commute must be false", updated!!.commute)
        assertFalse("Trainer must remain false", updated.trainer)
    }

    // --- TST-SET-105 & TST-SET-061: Workout Name Sovereignty & Lieblingsorte Fallback (ATT-10915) ---

    @Test
    @Tst("TST-SET-105.1")
    fun testApplyClusterIdentity_whenNotManuallyEdited_updatesWorkoutName_TST_SET_105_1() {
        val initial = createTestWorkout()
        val viewModel = createViewModel(initial)
        assertFalse(viewModel.userManuallyChangedWorkoutName)

        val targetCluster = WorkoutCluster(
            id = 55L,
            name = "Morning Route",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.01,
            maxDispLat = 48.005,
            maxDispLng = 11.005,
            refDistance = 10000.0,
            hitCount = 2,
            hasCounter = true,
            bSportType = BSportType.BIKE,
            probableSportId = 1L
        )

        viewModel.applyClusterIdentity(targetCluster)

        val updated = viewModel.workoutData.value!!
        assertEquals("Morning Route #3", updated.workoutName)
        assertEquals(55L, updated.clusterId)
        assertEquals("Morning Route", updated.clusterName)
        assertFalse(viewModel.userManuallyChangedWorkoutName)
        verify { mockWorkoutRepository.assignClusterToWorkout(initial.id, 55L) }
    }

    @Test
    @Tst("TST-SET-105.2")
    fun testApplyClusterIdentity_whenManuallyEdited_preservesCustomNameAndSurvivesReload_TST_SET_105_2() {
        val initial = createTestWorkout()
        val viewModel = createViewModel(initial)
        viewModel.updateWorkoutName("Einkaufstour Heiligabend")
        assertTrue(viewModel.userManuallyChangedWorkoutName)

        val targetCluster = WorkoutCluster(
            id = 55L,
            name = "Pendelstrecke",
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.01,
            endLng = 11.01,
            maxDispLat = 48.005,
            maxDispLng = 11.005,
            refDistance = 10000.0,
            hitCount = 2,
            hasCounter = true,
            bSportType = BSportType.BIKE,
            probableSportId = 1L
        )

        viewModel.applyClusterIdentity(targetCluster)

        val updated = viewModel.workoutData.value!!
        assertEquals(55L, updated.clusterId)
        assertEquals("Pendelstrecke", updated.clusterName)
        assertEquals("Einkaufstour Heiligabend", updated.workoutName)
        assertTrue(viewModel.userManuallyChangedWorkoutName)
        verify { mockWorkoutRepository.assignClusterToWorkout(initial.id, 55L, "Einkaufstour Heiligabend") }

        // Background reload with stale or updated cluster name must preserve typed name
        initialWorkoutLoadedLiveEvent.value = initial.copy(
            clusterId = 55L,
            clusterName = "Pendelstrecke",
            workoutName = "Pendelstrecke #3"
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Einkaufstour Heiligabend", viewModel.workoutData.value?.workoutName)
        assertTrue(viewModel.userManuallyChangedWorkoutName)
    }

    @Test
    @Tst("TST-SET-105.3")
    fun testUnassignCluster_whenManuallyEdited_preservesCustomNameAndManualFlag_TST_SET_105_3() {
        val initial = createTestWorkout().copy(
            clusterId = 55L,
            clusterName = "Hausrunde",
            workoutName = "Hausrunde #12",
            fileBaseName = "test_42"
        )
        val viewModel = createViewModel(initial)
        viewModel.updateWorkoutName("Einkaufstour Heiligabend")
        assertTrue(viewModel.userManuallyChangedWorkoutName)

        viewModel.unassignCluster()
        testDispatcher.scheduler.advanceUntilIdle()

        val updated = viewModel.workoutData.value!!
        assertEquals(-1L, updated.clusterId)
        assertNull(updated.clusterName)
        assertEquals("Einkaufstour Heiligabend", updated.workoutName)
        assertTrue(viewModel.userManuallyChangedWorkoutName)
        verify { mockWorkoutRepository.unassignClusterFromWorkout(initial.id) }

        // Background reload emitted by unassignClusterFromWorkout must preserve custom name
        initialWorkoutLoadedLiveEvent.value = initial.copy(clusterId = -1L, clusterName = null)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Einkaufstour Heiligabend", viewModel.workoutData.value?.workoutName)
    }

    @Test
    @Tst("TST-SET-105.4")
    fun testUnassignCluster_autoNamedWorkout_resolvesLieblingsorteOffMainAndFallsBackToFileBaseName_TST_SET_105_4() {
        val homeLatLng = LatLng(48.1000, 11.5000)
        val homeLoc = KnownLocationsDatabaseManager.MyLocation(
            1L, homeLatLng.latitude, homeLatLng.longitude, "Zuhause", 500.0, 200, 10, false,
            com.atrainingtracker.trainingtracker.elevation.ElevationSource.MANUAL_USER
        )
        val mockKnownRepo = mockk<KnownLocationsRepository>(relaxed = true)
        every { mockKnownRepo.getMyLocation(homeLatLng) } returns homeLoc
        KnownLocationsRepository.resetForTesting(mockKnownRepo)

        val initial = createTestWorkout().copy(
            clusterId = 55L,
            clusterName = "Hausrunde",
            workoutName = "Hausrunde #12",
            fileBaseName = "2026-12-24_08-00",
            totalDistance = 14200.0,
            startLatLng = homeLatLng,
            endLatLng = homeLatLng
        )
        val viewModel = createViewModel(initial)

        viewModel.unassignCluster()
        // Synchronous immediate fallback before ioDispatcher executes
        assertEquals(-1L, viewModel.workoutData.value?.clusterId)
        assertNull(viewModel.workoutData.value?.clusterName)
        verify(exactly = 0) { mockKnownRepo.getMyLocation(any()) }

        // Off-Main ioDispatcher resolves Lieblingsorte auto-name
        testDispatcher.scheduler.advanceUntilIdle()
        verify(atLeast = 1) { mockKnownRepo.getMyLocation(homeLatLng) }
        val expectedAutoName = viewModel.workoutData.value?.workoutName ?: ""
        assertTrue("Expected localized Zuhause 14.2 km name, got '$expectedAutoName'",
            expectedAutoName.contains("Zuhause") && expectedAutoName.contains("14"))

        // Stale initialWorkoutLoaded from unassignClusterFromWorkout must NOT revert to "Hausrunde #12"
        initialWorkoutLoadedLiveEvent.value = initial.copy(
            clusterId = -1L,
            clusterName = null,
            workoutName = "Hausrunde #12"
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(expectedAutoName, viewModel.workoutData.value?.workoutName)

        // When no Lieblingsort matches, falls back to fileBaseName
        every { mockKnownRepo.getMyLocation(any()) } returns null
        val noLocViewModel = createViewModel(initial)
        noLocViewModel.unassignCluster()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("2026-12-24_08-00", noLocViewModel.workoutData.value?.workoutName)
    }

    @Test
    @Tst("TST-SET-105.4")
    fun testUnassignCluster_concurrentUserEditCancelsInFlightLieblingsorteLookup_TST_SET_105_4() {
        val homeLatLng = LatLng(48.1000, 11.5000)
        val homeLoc = KnownLocationsDatabaseManager.MyLocation(
            1L, homeLatLng.latitude, homeLatLng.longitude, "Zuhause", 500.0, 200, 10, false,
            com.atrainingtracker.trainingtracker.elevation.ElevationSource.MANUAL_USER
        )
        val mockKnownRepo = mockk<KnownLocationsRepository>(relaxed = true)
        every { mockKnownRepo.getMyLocation(homeLatLng) } returns homeLoc
        KnownLocationsRepository.resetForTesting(mockKnownRepo)

        val initial = createTestWorkout().copy(
            clusterId = 55L,
            clusterName = "Hausrunde",
            workoutName = "Hausrunde #12",
            fileBaseName = "2026-12-24_08-00",
            totalDistance = 14200.0,
            startLatLng = homeLatLng,
            endLatLng = homeLatLng
        )
        val viewModel = createViewModel(initial)

        viewModel.unassignCluster()
        // User immediately types custom name before ioDispatcher completes
        viewModel.updateWorkoutName("Typed During Lookup")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Typed During Lookup", viewModel.workoutData.value?.workoutName)
        assertTrue(viewModel.userManuallyChangedWorkoutName)
    }

    @Test
    @Tst("TST-SET-105.5")
    fun testUnassignCluster_previouslySavedDistinctCustomName_isPreserved_TST_SET_105_5() {
        val initial = createTestWorkout().copy(
            clusterId = 55L,
            clusterName = "Hausrunde",
            workoutName = "Weihnachtseinkauf",
            fileBaseName = "2026-12-24_08-00"
        )
        val viewModel = createViewModel(initial)
        assertFalse(viewModel.userManuallyChangedWorkoutName)

        viewModel.unassignCluster()
        testDispatcher.scheduler.advanceUntilIdle()

        val updated = viewModel.workoutData.value!!
        assertEquals(-1L, updated.clusterId)
        assertNull(updated.clusterName)
        assertEquals("Weihnachtseinkauf", updated.workoutName)

        // Stale reload must also keep "Weihnachtseinkauf"
        initialWorkoutLoadedLiveEvent.value = initial.copy(
            clusterId = -1L,
            clusterName = null,
            workoutName = "Hausrunde"
        )
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("Weihnachtseinkauf", viewModel.workoutData.value?.workoutName)
    }

    @Test
    @Tst("TST-SET-061")
    fun testCreateNewCluster_preservesManualNameAndUpdatesUnmodifiedName_TST_SET_061() {
        // Unmodified workout adopts new cluster name
        val unmodified = createTestWorkout()
        val vmUnmodified = createViewModel(unmodified)
        vmUnmodified.createNewCluster("Morning Loop", hasCounter = true)
        assertEquals("Morning Loop", vmUnmodified.workoutData.value?.clusterName)
        assertEquals("Morning Loop", vmUnmodified.workoutData.value?.workoutName)
        assertFalse(vmUnmodified.userManuallyChangedWorkoutName)
        verify { mockWorkoutRepository.createNewClusterFromWorkout(any<WorkoutData>(), "Morning Loop", true, null) }

        // Manually edited workout preserves custom title and passes customWorkoutName
        val edited = createTestWorkout().copy(id = 43L)
        val vmEdited = createViewModel(edited)
        vmEdited.updateWorkoutName("Einkaufstour Heiligabend")
        vmEdited.createNewCluster("Stadt-Runde", hasCounter = true)

        val updated = vmEdited.workoutData.value!!
        assertEquals("Stadt-Runde", updated.clusterName)
        assertEquals("Einkaufstour Heiligabend", updated.workoutName)
        assertTrue(vmEdited.userManuallyChangedWorkoutName)
        verify {
            mockWorkoutRepository.createNewClusterFromWorkout(
                any<WorkoutData>(), "Stadt-Runde", true, "Einkaufstour Heiligabend"
            )
        }
    }

    @Test
    fun testEditWorkoutViewModel_initializesAndUpdatesSyncToHealthConnect() {
        // TST-REV-015.1: Initialize ViewModel with sample workout data having syncToHealthConnect = null
        every { TrainingApplication.syncToHealthConnect() } returns true
        val initial = createTestWorkout().copy(syncToHealthConnect = null)
        val viewModel = createViewModel(initial)

        // Verify loaded workoutData.value?.syncToHealthConnect matches TrainingApplication.syncToHealthConnect()
        assertEquals(true, viewModel.workoutData.value?.syncToHealthConnect)

        // Invoke viewModel.updateSyncToHealthConnect(false), assert == false
        viewModel.updateSyncToHealthConnect(false)
        assertEquals(false, viewModel.workoutData.value?.syncToHealthConnect)

        // Invoke viewModel.updateSyncToHealthConnect(true), assert == true
        viewModel.updateSyncToHealthConnect(true)
        assertEquals(true, viewModel.workoutData.value?.syncToHealthConnect)
    }

    /**
     * TST-INT-002 (REQ-EXP-006): Selecting a sport type configured with "- No upload -"
     * (stravaName == null) disables Strava upload on the edited workout (uploadToStrava == 0).
     */
    @Test
    fun testOnSportTypeSelected_noUploadStravaMapping_setsUploadToStravaZero_TST_INT_002() {
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(99L, "Private Walk", BSportType.UNKNOWN)
        )
        every { mockSportTypesRepository.getBSportType(99L) } returns BSportType.UNKNOWN
        every { mockSportTypesRepository.getStravaName(99L) } returns null

        val initial = createTestWorkout().copy(uploadToStrava = 1, stravaSportName = "Ride")
        val viewModel = createViewModel(initial)

        viewModel.updateSportName("Private Walk")
        testDispatcher.scheduler.advanceUntilIdle()

        val updated = viewModel.workoutData.value
        assertNotNull(updated)
        assertEquals(99L, updated!!.sportId)
        assertNull("Strava name must be null for '- No upload -'", updated.stravaSportName)
        assertEquals("uploadToStrava must be 0 when Strava mapping is null", 0, updated.uploadToStrava)
    }

    /**
     * TST-SET-046 (REQ-SET-018): Reactive Editor Suggestions.
     * Verifies editing a Running workout on a Cycling cluster starts with score > 5.0,
     * and calling updateSportName("Road Cycling") triggers debounced fetchClusterSuggestions
     * dropping score below 1.0 (penalty removed).
     */
    @Test
    fun testUpdateSportName_reactivelyRefreshesClusterSuggestionsAndDropsScore_TST_SET_046() {
        // TST-SET-046
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(2L, "Running", BSportType.RUN)
        )
        every { mockSportTypesRepository.getBSportType(1L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getBSportType(2L) } returns BSportType.RUN
        every { mockSportTypesRepository.getStravaName(any()) } returns "Ride"
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every {
            mockDiscoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, any<Double>())
        } returns setOf(BSportType.RUN, BSportType.BIKE)

        val cyclingCluster = WorkoutCluster(
            id = 88L,
            name = "River Bike Loop",
            probableSportId = 1L,
            startLat = 48.0,
            startLng = 11.0,
            endLat = 48.0,
            endLng = 11.0,
            maxDispLat = 48.05,
            maxDispLng = 11.05,
            refDistance = 10000.0,
            hitCount = 4,
            bSportType = BSportType.BIKE
        )

        every {
            mockClusterEngine.getClusterScores(
                any<com.google.android.gms.maps.model.LatLng>(),
                any<com.google.android.gms.maps.model.LatLng>(),
                any<com.google.android.gms.maps.model.LatLng>(),
                any<Double>(),
                any<String>(),
                match<Set<BSportType>> { it == setOf(BSportType.RUN) || !it.contains(BSportType.BIKE) },
                isNull(),
                isNull(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(cyclingCluster to 5.15)
        every {
            mockClusterEngine.getClusterScores(
                any<com.google.android.gms.maps.model.LatLng>(),
                any<com.google.android.gms.maps.model.LatLng>(),
                any<com.google.android.gms.maps.model.LatLng>(),
                any<Double>(),
                any<String>(),
                match<Set<BSportType>> { it.contains(BSportType.BIKE) },
                isNull(),
                isNull(),
                minAltValue = any(),
                maxAltValue = any()
            )
        } returns listOf(cyclingCluster to 0.15)

        val runningWorkout = createTestWorkout().copy(
            sportId = 2L,
            sportName = "Running",
            bSportType = BSportType.RUN,
            avgSpeedMps = 0.0,
            startLatLng = com.google.android.gms.maps.model.LatLng(48.0, 11.0),
            endLatLng = com.google.android.gms.maps.model.LatLng(48.0, 11.0),
            maxDisplacementLatLng = com.google.android.gms.maps.model.LatLng(48.05, 11.05)
        )

        val viewModel = createViewModel(runningWorkout)
        testDispatcher.scheduler.advanceTimeBy(600)
        testDispatcher.scheduler.advanceUntilIdle()

        val initialScore = viewModel.clusterSuggestions.value.firstOrNull()?.second
        assertNotNull("Initial suggestion must be emitted", initialScore)
        assertTrue("Initial mismatched RUN->BIKE score must exceed 5.0, was $initialScore", initialScore!! > 5.0)

        // Switch sport to Road Cycling via updateSportName
        viewModel.updateSportName("Road Cycling")
        testDispatcher.scheduler.advanceTimeBy(600)
        testDispatcher.scheduler.advanceUntilIdle()

        val updatedScore = viewModel.clusterSuggestions.value.firstOrNull()?.second
        assertNotNull("Updated suggestion must be emitted after sport switch", updatedScore)
        assertTrue("Matching BIKE score must drop below 1.0, was $updatedScore", updatedScore!! < 1.0)
    }

    @Test
    fun testReactiveTelemetryRefresh_preservesAllUserEditsAndSkipsSuggestionRewrites_tstTrk091_2() {
        // REQ-TRK-091.2 / TST-TRK-091.2
        val workoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns workoutsFlow

        val initial = createTestWorkout().copy(
            id = 2414L,
            workoutName = "Auto Run",
            totalDistance = 5000.0,
            avgSpeedMps = 3.0,
            ascentMeters = 20L,
            mapPolyline = "raw_poly",
            polarSyncPending = false,
            recordingErrors = """["warn"]"""
        )
        val viewModel = createViewModel(initial)
        testDispatcher.scheduler.advanceUntilIdle()

        // User edits multiple metadata fields while background Polar/ERTS post-processing is running
        viewModel.updateWorkoutName("Custom Interval Session")
        viewModel.updateRpe(8)
        viewModel.updateFeel(4)
        viewModel.updateDescription("Great negative splits")
        viewModel.updateGoal("Threshold")
        viewModel.updateMethod("4x8min")
        viewModel.updateIsCommute(true)
        viewModel.updateIsRace(true)
        viewModel.updateSyncToHealthConnect(true)
        viewModel.clearRecordingErrors()
        testDispatcher.scheduler.advanceUntilIdle()

        val sportBeforeRefresh = viewModel.suggestedSportTypeName
        val equipBeforeRefresh = viewModel.suggestedEquipmentName

        // Background post-processing completes and refreshes telemetry into repository.allWorkouts
        val refreshedFromRepo = initial.copy(
            workoutName = "Auto Run", // stale DB name before user taps Save
            rpe = null,
            feel = null,
            description = "",
            commute = false,
            race = false,
            totalDistance = 5320.5,
            avgSpeedMps = 3.45,
            ascentMeters = 68L,
            mapPolyline = "smoothed_erts_poly",
            polarSyncPending = true,
            recordingErrors = """["warn"]"""
        )
        workoutsFlow.value = listOf(refreshedFromRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val merged = viewModel.workoutData.value!!
        // Telemetry fields refreshed reactively
        assertEquals(5320.5, merged.totalDistance, 0.001)
        assertEquals(3.45, merged.avgSpeedMps, 0.001)
        assertEquals(68L, merged.ascentMeters)
        assertEquals("smoothed_erts_poly", merged.mapPolyline)
        assertTrue(merged.polarSyncPending)

        // All user edits strictly preserved
        assertEquals("Custom Interval Session", merged.workoutName)
        assertEquals(8, merged.rpe)
        assertEquals(4, merged.feel)
        assertEquals("Great negative splits", merged.description)
        assertEquals("Threshold", merged.goal)
        assertEquals("4x8min", merged.method)
        assertTrue(merged.commute)
        assertTrue(merged.race)
        assertEquals(true, merged.syncToHealthConnect)
        assertNull("User-cleared recordingErrors must stay cleared", merged.recordingErrors)
        assertEquals(sportBeforeRefresh, viewModel.suggestedSportTypeName)
        assertEquals(equipBeforeRefresh, viewModel.suggestedEquipmentName)
    }

    @Test
    fun testCreateNewClusterInitialReload_adoptsClusterIdWhileAllWorkoutsRefreshPreservesIt_tstTrk091_2() {
        // REQ-TRK-091.2 / TST-TRK-091.2 (Gate 4 regression guard for createNewCluster -> Save)
        val workoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns workoutsFlow

        val initial = createTestWorkout().copy(
            id = 2414L,
            workoutName = "Evening Ride",
            clusterId = -1L,
            clusterName = null,
            totalDistance = 12000.0
        )
        val viewModel = createViewModel(initial)
        testDispatcher.scheduler.advanceUntilIdle()

        // User edits RPE/description and triggers createNewCluster() which re-emits initialWorkoutLoaded with new clusterId
        viewModel.updateRpe(7)
        viewModel.updateDescription("Windy loop")
        viewModel.createNewCluster("River Loop", hasCounter = true)
        initialWorkoutLoadedLiveEvent.value = initial.copy(
            clusterId = 77L,
            clusterName = "River Loop",
            workoutName = "River Loop #1"
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(77L, viewModel.workoutData.value?.clusterId)
        assertEquals("River Loop", viewModel.workoutData.value?.clusterName)
        assertEquals(7, viewModel.workoutData.value?.rpe)
        assertEquals("Windy loop", viewModel.workoutData.value?.description)

        // Subsequent background telemetry refresh arrives on repository.allWorkouts with stale clusterId=-1L
        workoutsFlow.value = listOf(
            initial.copy(
                clusterId = -1L,
                clusterName = null,
                totalDistance = 12450.0,
                ascentMeters = 140L
            )
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val merged = viewModel.workoutData.value!!
        assertEquals(12450.0, merged.totalDistance, 0.001)
        assertEquals(140L, merged.ascentMeters)
        assertEquals("Adopted clusterId must remain preserved across telemetry refresh", 77L, merged.clusterId)
        assertEquals("River Loop", merged.clusterName)
        assertEquals(7, merged.rpe)
        assertEquals("Windy loop", merged.description)
    }

    @Test
    fun testDismissPolarSyncPending_clearsStatePersistsAndSurvivesStaleRefresh_tstSet129_2() {
        // REQ-SET-127.2 / TST-SET-129.2 (ATT-9174)
        val workoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns workoutsFlow

        val initial = createTestWorkout().copy(
            id = 2417L,
            polarSyncPending = true,
            polarExerciseId = "verity:/U/0/HR.BPB",
            polarDeviceId = "24825632"
        )
        val viewModel = createViewModel(initial)
        assertTrue(viewModel.workoutData.value?.polarSyncPending == true)

        viewModel.dismissPolarSyncPending()

        assertFalse("polarSyncPending must clear immediately on dismiss", viewModel.workoutData.value?.polarSyncPending == true)
        verify(exactly = 1) { mockWorkoutRepository.dismissPolarSyncPending(2417L) }

        // Stale allWorkouts emission before DB update commits must not re-open dismissed banner
        workoutsFlow.value = listOf(initial.copy(polarSyncPending = true, totalDistance = 10150.0))
        testDispatcher.scheduler.advanceUntilIdle()

        val merged = viewModel.workoutData.value!!
        assertFalse("Dismissed polarSyncPending must stay false across stale refresh", merged.polarSyncPending)
        assertEquals(10150.0, merged.totalDistance, 0.001)
    }

    @Test
    fun testPolarRetrySyncCompletion_refreshesMatchingWorkoutAndPreservesUserEdits_tstSet129_3() {
        // REQ-SET-127.3 / TST-SET-129.3 (ATT-9174)
        PolarRetrySyncCoordinator.resetForTesting()
        PolarRetrySyncCoordinator.dispatcher = Dispatchers.Unconfined
        PolarRetrySyncCoordinator.syncExecutorOverride = { _, _, _ -> true }

        val workoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns workoutsFlow

        val initial = createTestWorkout().copy(
            id = 2417L,
            workoutName = "Auto Run",
            polarSyncPending = true,
            polarExerciseId = "verity:/U/0/HR.BPB",
            polarDeviceId = "24825632",
            totalDistance = 5000.0
        )
        val viewModel = createViewModel(initial)
        viewModel.updateWorkoutName("Edited Morning Run")
        viewModel.updateDescription("Felt strong")

        // Unrelated workout completion must NOT refresh workout 2417
        PolarRetrySyncCoordinator.startSync(mockApplication, 9999L, "verity:", "failed")
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { mockWorkoutRepository.refreshWorkout(2417L) }

        // Matching workout completion triggers refreshWorkout(2417L)
        PolarRetrySyncCoordinator.startSync(mockApplication, 2417L, "verity:/U/0/HR.BPB", "failed")
        testDispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { mockWorkoutRepository.refreshWorkout(2417L) }

        // Repository emits refreshed workout with polarSyncPending=false and updated telemetry
        workoutsFlow.value = listOf(
            initial.copy(
                workoutName = "Auto Run",
                description = "",
                polarSyncPending = false,
                totalDistance = 5320.0,
                ascentMeters = 88L
            )
        )
        testDispatcher.scheduler.advanceUntilIdle()

        val merged = viewModel.workoutData.value!!
        assertFalse(merged.polarSyncPending)
        assertEquals(5320.0, merged.totalDistance, 0.001)
        assertEquals(88L, merged.ascentMeters)
        assertEquals("Edited Morning Run", merged.workoutName)
        assertEquals("Felt strong", merged.description)
    }

    @Test
    fun testUpdateIsEpic_operatesIndependentlyOfCommuteTrainerAndRace_tstDat050_2() {
        val initial = createTestWorkout(commute = true, trainer = false, race = true)
        val viewModel = createViewModel(initial)

        assertFalse("Initially epic should be false", viewModel.workoutData.value?.epic == true)

        viewModel.updateIsEpic(true)
        var updated = viewModel.workoutData.value!!
        assertTrue("Epic must be true after updateIsEpic(true)", updated.epic)
        assertTrue("Race must remain true alongside epic", updated.race)
        assertTrue("Commute must remain true alongside epic", updated.commute)
        assertFalse("Trainer must remain false", updated.trainer)

        // Switching commute -> trainer must keep epic and race intact
        viewModel.updateIsTrainer(true)
        updated = viewModel.workoutData.value!!
        assertTrue("Trainer must be true", updated.trainer)
        assertFalse("Commute must be cleared by trainer", updated.commute)
        assertTrue("Epic must remain true when trainer toggled", updated.epic)
        assertTrue("Race must remain true when trainer toggled", updated.race)

        // Toggling epic off must not affect race or trainer
        viewModel.updateIsEpic(false)
        updated = viewModel.workoutData.value!!
        assertFalse("Epic must be false after updateIsEpic(false)", updated.epic)
        assertTrue("Race must remain true when epic toggled off", updated.race)
        assertTrue("Trainer must remain true when epic toggled off", updated.trainer)
    }

    @Test
    fun testMergeTelemetryPreservingUserEdits_preservesEpicFlag_tstDat050_2() {
        val current = createTestWorkout(commute = false, trainer = false, race = true).copy(epic = true)
        val fresh = createTestWorkout(commute = false, trainer = false, race = false).copy(
            epic = false,
            totalDistance = 123456.0,
            ascentMeters = 3200L
        )

        val merged = EditWorkoutViewModel.mergeTelemetryPreservingUserEdits(current, fresh)

        assertTrue("User-edited epic flag must survive telemetry refresh", merged.epic)
        assertTrue("User-edited race flag must survive telemetry refresh", merged.race)
        assertEquals(123456.0, merged.totalDistance, 0.001)
        assertEquals(3200L, merged.ascentMeters)
    }

    @Test
    fun testSportTypesChanged_refreshesSportTypeNamesWithoutRestart_TST_SET_134_3() {
        val initial = createTestWorkout()
        val viewModel = createViewModel(initial)

        // Expand full list ("+ all sports +")
        viewModel.updateSportName("+ all sports +")
        assertEquals(listOf("Road Cycling"), viewModel.sportTypeNames.value)

        // Simulate Swimming activation in SportTypesRepository
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(6L, "Swimming", BSportType.UNKNOWN)
        )
        every { mockSportTypesRepository.getBSportType(6L) } returns BSportType.UNKNOWN
        every { mockSportTypesRepository.getStravaName(6L) } returns "Swim"

        SportTypesRepository.notifySportTypesChanged()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("Road Cycling", "Swimming"), viewModel.sportTypeNames.value)

        viewModel.updateSportName("Swimming")
        assertEquals(6L, viewModel.workoutData.value?.sportId)
        assertEquals("Swimming", viewModel.workoutData.value?.sportName)
    }

    @Test
    fun testUpdateExcludeFromPrs_operatesIndependentlyAndSurvivesTelemetryMerge_TST_DAT_053_2() {
        val initial = createTestWorkout(commute = true, trainer = false, race = true).copy(
            epic = true,
            excludeFromPrs = false
        )
        val viewModel = createViewModel(initial)

        viewModel.updateExcludeFromPrs(true)
        var updated = viewModel.workoutData.value!!
        assertTrue("excludeFromPrs must be true after updateExcludeFromPrs(true)", updated.excludeFromPrs)
        assertTrue("commute must stay true", updated.commute)
        assertTrue("race must stay true", updated.race)
        assertTrue("epic must stay true", updated.epic)

        val fresh = createTestWorkout(commute = false, trainer = false, race = false).copy(
            excludeFromPrs = false,
            totalDistance = 42000.0
        )
        val merged = EditWorkoutViewModel.mergeTelemetryPreservingUserEdits(updated, fresh)
        assertTrue("User-edited excludeFromPrs flag must survive telemetry refresh", merged.excludeFromPrs)
        assertEquals(42000.0, merged.totalDistance, 0.001)

        viewModel.updateExcludeFromPrs(false)
        updated = viewModel.workoutData.value!!
        assertFalse("excludeFromPrs must clear to false", updated.excludeFromPrs)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-WKO-041.6")
    fun testAsyncPostTrimRefresh_adoptsRefreshedAutoNameSportClusterAndCommuteWhenUntouched_TST_WKO_041_6() {
        val allWorkoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "Walk", BSportType.UNKNOWN)
        )
        every { mockSportTypesRepository.getBSportType(5L) } returns BSportType.UNKNOWN

        val preTrim = createTestWorkout(commute = true, trainer = false, race = false).copy(
            workoutName = "2026-12-06_walk",
            sportId = 1L,
            sportName = "Road Cycling",
            bSportType = BSportType.BIKE,
            clusterId = -1L,
            clusterName = null,
            totalDistance = 15200.0,
            avgSpeedMps = 8.4
        )
        val viewModel = createViewModel(preTrim)

        val postTrim = preTrim.copy(
            workoutName = "Walk from Park A (3.2 km)",
            sportId = 5L,
            sportName = "Walk",
            bSportType = BSportType.UNKNOWN,
            stravaSportName = "Walk",
            clusterId = 12L,
            clusterName = "Park Loop",
            commute = false,
            trainer = false,
            totalDistance = 3200.0,
            avgSpeedMps = 1.35
        )
        allWorkoutsFlow.value = listOf(postTrim)
        testDispatcher.scheduler.advanceUntilIdle()

        val current = viewModel.workoutData.value!!
        assertEquals("Untouched workoutName must adopt post-trim auto-name", "Walk from Park A (3.2 km)", current.workoutName)
        assertEquals("Untouched sport must adopt post-trim sport", 5L, current.sportId)
        assertEquals("Walk", current.sportName)
        assertEquals(BSportType.UNKNOWN, current.bSportType)
        assertEquals("Untouched cluster must adopt post-trim cluster", 12L, current.clusterId)
        assertEquals("Park Loop", current.clusterName)
        assertFalse("Untouched commute flag must adopt post-trim false", current.commute)
        assertEquals(3200.0, current.totalDistance, 0.001)
        assertEquals("Walk", viewModel.suggestedSportTypeName)
        assertEquals(BSportType.UNKNOWN, viewModel.currentBSportType)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-WKO-041.6")
    fun testAsyncPostTrimRefresh_preservesManualUserNameSportClusterAndCommuteEdits_TST_WKO_041_6() {
        val allWorkoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            SimpleSportTypeInfo(1L, "Road Cycling", BSportType.BIKE),
            SimpleSportTypeInfo(5L, "Walk", BSportType.UNKNOWN),
            SimpleSportTypeInfo(6L, "Hiking", BSportType.UNKNOWN)
        )
        every { mockSportTypesRepository.getBSportType(6L) } returns BSportType.UNKNOWN
        every { mockSportTypesRepository.getStravaName(6L) } returns "Hike"

        val preTrim = createTestWorkout(commute = false, trainer = false, race = false).copy(
            workoutName = "2026-12-06_walk",
            totalDistance = 15200.0
        )
        val viewModel = createViewModel(preTrim)

        // User edits workout name, sport, and commute while Stop & Trim runs asynchronously
        viewModel.updateWorkoutName("Morning Dog Walk")
        viewModel.updateSportName("Hiking")
        viewModel.updateIsCommute(true)

        val postTrim = preTrim.copy(
            workoutName = "Walk from Park A (3.2 km)",
            sportId = 5L,
            sportName = "Walk",
            bSportType = BSportType.UNKNOWN,
            stravaSportName = "Walk",
            clusterId = 12L,
            clusterName = "Park Loop",
            commute = false,
            trainer = false,
            totalDistance = 3200.0,
            avgSpeedMps = 1.35
        )
        allWorkoutsFlow.value = listOf(postTrim)
        testDispatcher.scheduler.advanceUntilIdle()

        val current = viewModel.workoutData.value!!
        assertEquals("Manual workout name must never be clobbered", "Morning Dog Walk", current.workoutName)
        assertEquals("Manual sport selection must never be clobbered", 6L, current.sportId)
        assertEquals("Hiking", current.sportName)
        assertTrue("Manual commute toggle must never be clobbered", current.commute)
        assertEquals("Trimmed distance telemetry must still refresh", 3200.0, current.totalDistance, 0.001)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-WKO-041.6")
    fun testAsyncPostTrimRefresh_syncsSuggestedEquipmentWhenSportUnchangedAndPreservesManualEdit_TST_WKO_041_6() {
        val allWorkoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        val gravelBike = com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData(
            99L, "Gravel Bike", BSportType.BIKE, 3, "Canyon", "gravel"
        )
        val roadBike = com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData(
            100L, "Road Bike", BSportType.BIKE, 3, "Trek", "road"
        )
        every { mockEquipmentRepository.equipmentList } returns listOf(gravelBike, roadBike)
        every { mockDiscoveryManager.getEquipmentNamesForSport("Road Cycling") } returns setOf("Gravel Bike", "Road Bike")

        val preTrim = createTestWorkout().copy(
            sportId = 1L,
            sportName = "Road Cycling",
            bSportType = BSportType.BIKE,
            equipmentId = -1L,
            equipmentName = null,
            totalDistance = 25000.0
        )
        val viewModel = createViewModel(preTrim)
        assertNull("Initial suggestedEquipmentName should be null", viewModel.suggestedEquipmentName)

        // Post-trim resolves hardware equipment while sport stays unchanged ("Road Cycling")
        val postTrim = preTrim.copy(
            equipmentId = 99L,
            equipmentName = "Gravel Bike",
            totalDistance = 12000.0
        )
        allWorkoutsFlow.value = listOf(postTrim)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Gravel Bike", viewModel.workoutData.value?.equipmentName)
        assertEquals(
            "Equipment dropdown must sync suggestedEquipmentName even when sport is unchanged",
            "Gravel Bike",
            viewModel.suggestedEquipmentName
        )

        // User manually changes equipment -> subsequent refresh must preserve user's selection
        viewModel.updateEquipmentName("Road Bike")
        assertEquals("Road Bike", viewModel.suggestedEquipmentName)
        allWorkoutsFlow.value = listOf(postTrim.copy(totalDistance = 11950.0))
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Road Bike", viewModel.workoutData.value?.equipmentName)
        assertEquals("Road Bike", viewModel.suggestedEquipmentName)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-WKO-041.6")
    fun testAsyncPostTrimRefresh_recomputesClusterSuggestionsWhenGeometryChangesWithSameNameAndSport_TST_WKO_041_6() {
        val allWorkoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkoutData>>(emptyList())
        every { mockWorkoutRepository.allWorkouts } returns allWorkoutsFlow
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscoveryManager.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.UNKNOWN)

        val start = com.google.android.gms.maps.model.LatLng(48.6900, 9.0100)
        val uncutEnd = com.google.android.gms.maps.model.LatLng(48.8000, 9.2000)
        val trimmedEnd = com.google.android.gms.maps.model.LatLng(48.6901, 9.0101)
        val trimmedApex = com.google.android.gms.maps.model.LatLng(48.6950, 9.0100)
        val parkCluster = WorkoutCluster(
            id = 44L,
            name = "Park Loop",
            probableSportId = 5L,
            startLat = start.latitude,
            startLng = start.longitude,
            endLat = trimmedEnd.latitude,
            endLng = trimmedEnd.longitude,
            maxDispLat = trimmedApex.latitude,
            maxDispLng = trimmedApex.longitude,
            refDistance = 3200.0,
            hitCount = 3,
            bSportType = BSportType.UNKNOWN
        )
        every {
            mockClusterEngine.getClusterScores(
                start = any(), end = eq(uncutEnd), apex = any(), distance = any(),
                workoutName = any(), candidateSportTypes = any(),
                minAltPos = any(), maxAltPos = any(), workoutPolyline = any(),
                minAltValue = any(), maxAltValue = any()
            )
        } returns emptyList()
        every {
            mockClusterEngine.getClusterScores(
                start = any(), end = eq(trimmedEnd), apex = eq(trimmedApex), distance = eq(3200.0),
                workoutName = any(), candidateSportTypes = any(),
                minAltPos = any(), maxAltPos = any(), workoutPolyline = any(),
                minAltValue = any(), maxAltValue = any()
            )
        } returns listOf(parkCluster to 0.05)

        val preTrim = createTestWorkout().copy(
            workoutName = "My Custom Walk",
            sportId = 5L,
            sportName = "Walk",
            bSportType = BSportType.UNKNOWN,
            startLatLng = start,
            endLatLng = uncutEnd,
            maxDisplacementLatLng = uncutEnd,
            totalDistance = 15200.0,
            mapPolyline = "uncut_poly",
            avgSpeedMps = 8.4
        )
        val viewModel = createViewModel(preTrim)
        viewModel.updateWorkoutName("My Custom Walk")
        testDispatcher.scheduler.advanceTimeBy(600L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue("Uncut geometry must produce no cluster suggestions", viewModel.clusterSuggestions.value.isEmpty())

        // Post-trim updates geometry/distance while workoutName & bSportType stay identical
        val postTrim = preTrim.copy(
            endLatLng = trimmedEnd,
            maxDisplacementLatLng = trimmedApex,
            totalDistance = 3200.0,
            mapPolyline = "trimmed_poly",
            avgSpeedMps = 1.35
        )
        allWorkoutsFlow.value = listOf(postTrim)
        testDispatcher.scheduler.advanceTimeBy(600L)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.clusterSuggestions.value.size)
        assertEquals("Park Loop", viewModel.clusterSuggestions.value.first().first.name)
    }
}
