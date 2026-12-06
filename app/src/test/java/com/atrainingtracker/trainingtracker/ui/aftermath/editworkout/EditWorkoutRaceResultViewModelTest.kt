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

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.EditWorkoutFieldPreferences
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * ViewModel unit tests verifying Official Race Result loading, preset/field editing, validation
 * gating, explicit Clear deletion, and Non-Destructive Untoggle Policy in [EditWorkoutViewModel]
 * (`REQ-WKO-040.1`..`REQ-WKO-040.3`, `TST-WKO-040`, `ATT-9026`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
// Linked test specs: TST-WKO-040
class EditWorkoutRaceResultViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockWorkoutRepository: WorkoutRepository
    private lateinit var mockEquipmentRepository: EquipmentRepository
    private lateinit var mockSportTypesRepository: SportTypesRepository
    private lateinit var mockSportTypeDatabaseManager: SportTypeDatabaseManager
    private lateinit var mockDiscoveryManager: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var mockPrefManager: MyPreferenceManager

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
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC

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
        mockPrefManager = mockk(relaxed = true)

        WorkoutRepository.resetForTesting(mockWorkoutRepository)
        EquipmentRepository.resetForTesting(mockEquipmentRepository)
        SportTypesRepository.resetForTesting(mockSportTypesRepository)
        SportTypeDatabaseManager.resetForTesting(mockSportTypeDatabaseManager)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscoveryManager)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        every { mockWorkoutRepository.initialWorkoutLoaded } returns initialWorkoutLoadedLiveEvent
        every { mockWorkoutRepository.allWorkouts } returns MutableStateFlow(emptyList())
        coEvery { mockWorkoutRepository.loadWorkout(any()) } just Runs
        coEvery { mockWorkoutRepository.loadRaceResultForWorkout(any()) } returns null

        every { mockEquipmentRepository.equipmentList } returns emptyList()
        every { mockSportTypesRepository.sportTypesList } returns emptyList()

        every { mockDiscoveryManager.getSpeedBasedSportTypeNames(any(), any()) } returns setOf("Run")
        every { mockDiscoveryManager.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscoveryManager.getLinkedSportTypeIds(any<Long>()) } returns emptySet<Long>()

        every { mockPrefManager.editWorkoutFieldPreferencesFlow } returns flowOf(EditWorkoutFieldPreferences())
        every { mockPrefManager.workoutCardPreferencesFlow } returns flowOf(WorkoutCardSectionPreferences())
        mockkObject(MyPreferenceManager.Companion)
        every { MyPreferenceManager.getInstance(any()) } returns mockPrefManager
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun sampleWorkout(id: Long = 55L, isRace: Boolean = false): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "2026-10-12_0900",
        workoutName = "Autumn City 10K",
        sportId = 2L,
        sportName = "Run",
        bSportType = BSportType.RUN,
        startTimeS = 1_760_259_600L,
        formattedDate = "2026-10-12",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = isRace,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 10_140.0,
        maxDisplacement = null,
        activeTimeSec = 2_538L,
        totalTimeSec = 2_545L,
        avgSpeedMps = 4.0,
        ascentMeters = 45L,
        descentMeters = 45L,
        minAltitude = null,
        maxAltitude = null,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun testSelect10KPresetAndSave_persistsOfficialRaceResultAtomically() = runTest {
        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = false)
        advanceUntilIdle()

        viewModel.updateIsRace(true)
        viewModel.selectRaceDistancePreset(RaceDistancePreset.PRESET_10K)
        viewModel.updateRaceOfficialTime("42:18")
        viewModel.updateRacePlaceOverall("14")
        viewModel.updateRaceTotalFinishers("320")
        viewModel.updateRaceAgeGroup("M40-44")
        viewModel.updateRacePlaceAgeGroup("3")
        viewModel.updateRaceTotalAgeGroupFinishers("45")
        viewModel.updateRaceBibNumber("1482")
        viewModel.updateRaceResultsUrl("https://results.example.org/10k/1482")

        assertTrue(viewModel.saveChanges())

        val workoutSlot = slot<WorkoutData>()
        val raceSlot = slot<RaceResult>()
        verify(exactly = 1) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(
                userEditedWorkout = capture(workoutSlot),
                raceResultToUpsert = capture(raceSlot),
                deleteRaceResult = false
            )
        }
        assertTrue(workoutSlot.captured.race)
        val persisted = raceSlot.captured
        assertEquals(55L, persisted.workoutId)
        assertEquals(RaceDistanceCategory.CAT_10K, persisted.distanceCategory)
        assertEquals(10_000.0, persisted.officialDistanceM!!, 0.001)
        assertEquals(2_538_000L, persisted.officialTimeMs)
        assertEquals(14, persisted.placeOverall)
        assertEquals(320, persisted.totalFinishers)
        assertEquals("M40-44", persisted.ageGroup)
        assertEquals(3, persisted.placeAgeGroup)
        assertEquals(45, persisted.totalAgeGroupFinishers)
        assertEquals("1482", persisted.bibNumber)
        assertEquals("https://results.example.org/10k/1482", persisted.resultsUrl)
    }

    @Test
    fun testNonDestructiveUntogglePolicy_togglingRaceOffPreservesExistingRaceResultInDb() = runTest {
        val existing = RaceResult(
            id = 7L,
            workoutId = 55L,
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 5_385_000L,
            placeOverall = 28,
            totalFinishers = 640,
            ageGroup = "M40-44",
            placeAgeGroup = 5,
            totalAgeGroupFinishers = 82
        )
        coEvery { mockWorkoutRepository.loadRaceResultForWorkout(55L) } returns existing

        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true)
        advanceUntilIdle()

        // Existing RaceResult loaded into form state
        assertTrue(viewModel.raceResultForm.value.hasPersistedResult)
        assertEquals(RaceDistancePreset.PRESET_HALF_MARATHON, viewModel.raceResultForm.value.distancePreset)
        assertEquals("1:29:45", viewModel.raceResultForm.value.officialTimeText)

        // Toggle Race OFF and save -> must NOT delete persisted RaceResult
        viewModel.updateIsRace(false)
        assertTrue(viewModel.saveChanges())

        verify(exactly = 1) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(
                userEditedWorkout = match { !it.race },
                raceResultToUpsert = null,
                deleteRaceResult = false
            )
        }

        // Toggling Race back ON still shows the loaded fields intact
        viewModel.updateIsRace(true)
        assertEquals(RaceDistancePreset.PRESET_HALF_MARATHON, viewModel.raceResultForm.value.distancePreset)
        assertEquals("1:29:45", viewModel.raceResultForm.value.officialTimeText)
    }

    @Test
    fun testExplicitClearResultAction_deletesPersistedRaceResultOnSave() = runTest {
        val existing = RaceResult(
            id = 7L,
            workoutId = 55L,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_538_000L
        )
        coEvery { mockWorkoutRepository.loadRaceResultForWorkout(55L) } returns existing

        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true)
        advanceUntilIdle()

        viewModel.clearRaceResult()
        assertTrue(viewModel.raceResultForm.value.pendingDelete)
        assertFalse(viewModel.raceResultForm.value.hasAnyInput())

        assertTrue(viewModel.saveChanges())
        verify(exactly = 1) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(
                userEditedWorkout = match { it.race },
                raceResultToUpsert = null,
                deleteRaceResult = true
            )
        }
    }

    @Test
    fun testValidationBlocksSaveWhileRaceOn_butDoesNotBlockWhenRaceToggledOff() = runTest {
        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true)
        advanceUntilIdle()

        viewModel.updateRaceOfficialTime("99:99")
        viewModel.updateRacePlaceOverall("400")
        viewModel.updateRaceTotalFinishers("320")

        assertFalse(viewModel.saveChanges())
        assertTrue(viewModel.showRaceResultValidation.value)
        verify(exactly = 0) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(any(), any(), any())
        }

        // Toggling Race OFF hides form and allows non-destructive save
        viewModel.updateIsRace(false)
        assertTrue(viewModel.saveChanges())
        verify(exactly = 1) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(
                userEditedWorkout = match { !it.race },
                raceResultToUpsert = null,
                deleteRaceResult = false
            )
        }
    }

    @Test
    fun testSportSwitchFromRunToBike_reconcilesIncompatibleMarathonPreset() = runTest {
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(2L, "Run", BSportType.RUN),
            com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(3L, "Road Bike", BSportType.BIKE)
        )
        every { mockSportTypesRepository.getBSportType(3L) } returns BSportType.BIKE
        every { mockSportTypesRepository.getStravaName(3L) } returns "Ride"

        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true)
        advanceUntilIdle()

        viewModel.selectRaceDistancePreset(RaceDistancePreset.PRESET_MARATHON)
        assertEquals(RaceDistancePreset.PRESET_MARATHON, viewModel.raceResultForm.value.distancePreset)
        assertEquals("42.195", viewModel.raceResultForm.value.officialDistanceText)

        viewModel.updateSportName("Road Bike")
        advanceUntilIdle()
        assertEquals(BSportType.BIKE, viewModel.workoutData.value?.bSportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, viewModel.raceResultForm.value.distancePreset)
        assertEquals("", viewModel.raceResultForm.value.officialDistanceText)
    }

    @Test
    fun testLegacyBikeRaceWithHalfMarathonPreset_hydratesAsCustomPreservingDistance() = runTest {
        val legacyBikeRace = RaceResult(
            id = 8L,
            workoutId = 55L,
            bSport = "BIKE",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 2_400_000L
        )
        coEvery { mockWorkoutRepository.loadRaceResultForWorkout(55L) } returns legacyBikeRace

        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true).copy(
            sportId = 3L,
            sportName = "Road Bike",
            bSportType = BSportType.BIKE
        )
        advanceUntilIdle()

        assertEquals(RaceDistancePreset.PRESET_CUSTOM, viewModel.raceResultForm.value.distancePreset)
        assertEquals("21.098", viewModel.raceResultForm.value.officialDistanceText)
        assertEquals("40:00", viewModel.raceResultForm.value.officialTimeText)
    }

    @Tst("TST-REV-027.2")
    @Test
    fun testLinkedTriathlonHydrationSaveAndSportSwitchPreservation_tstRev027_2() = runTest {
        every { mockSportTypesRepository.sportTypesList } returns listOf(
            com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(2L, "Run", BSportType.RUN),
            com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo(3L, "Road Bike", BSportType.BIKE)
        )
        every { mockSportTypesRepository.getBSportType(2L) } returns BSportType.RUN
        every { mockSportTypesRepository.getStravaName(2L) } returns "Run"

        val persistedTri = RaceResult(
            id = 12L,
            workoutId = 55L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
            officialTimeMs = 8_100_000L,
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 1_560_000L,
                swimDistanceM = 1_500.0,
                t1TimeMs = 120_000L,
                bikeTimeMs = 3_900_000L,
                bikeDistanceM = 40_000.0,
                t2TimeMs = 100_000L,
                runTimeMs = 2_420_000L,
                runDistanceM = 10_000.0
            )
        )
        coEvery { mockWorkoutRepository.loadRaceResultForWorkout(55L) } returns persistedTri

        val viewModel = EditWorkoutViewModel(mockApplication, 55L, testDispatcher)
        initialWorkoutLoadedLiveEvent.value = sampleWorkout(id = 55L, isRace = true).copy(
            sportId = 3L,
            sportName = "Road Bike",
            bSportType = BSportType.BIKE
        )
        advanceUntilIdle()

        // Gate 3 Guardrail #4: Reopening linked Triathlon on a BIKE workout must keep PRESET_TRI_OLYMPIC (NOT downgrade to CUSTOM)
        val loadedForm = viewModel.raceResultForm.value
        assertEquals(RaceSportType.TRIATHLON, loadedForm.raceSportOverride)
        assertEquals(RaceDistancePreset.PRESET_TRI_OLYMPIC, loadedForm.distancePreset)
        assertEquals("26:00", loadedForm.triathlonSplits.swimTimeText)
        assertEquals("1500", loadedForm.triathlonSplits.swimDistanceText)

        // Changing workout sport from Road Bike to Run must NOT clobber explicit TRIATHLON race override or preset
        viewModel.updateSportName("Run")
        assertEquals(BSportType.RUN, viewModel.workoutData.value?.bSportType)
        assertEquals(RaceSportType.TRIATHLON, viewModel.raceResultForm.value.raceSportOverride)
        assertEquals(RaceDistancePreset.PRESET_TRI_OLYMPIC, viewModel.raceResultForm.value.distancePreset)

        // Updating swim time & saving persists bSport == "TRIATHLON" and updated splits
        viewModel.updateRaceTriathlonSplits(
            viewModel.raceResultForm.value.triathlonSplits.copy(swimTimeText = "25:30")
        )
        assertTrue(viewModel.saveChanges())

        val raceSlot = slot<RaceResult>()
        verify(exactly = 1) {
            mockWorkoutRepository.saveWorkoutWithRaceResult(
                userEditedWorkout = any(),
                raceResultToUpsert = capture(raceSlot),
                deleteRaceResult = false
            )
        }
        assertEquals(RaceSportType.TRIATHLON.storageKey, raceSlot.captured.bSport)
        assertEquals(RaceDistanceCategory.CAT_TRI_OLYMPIC, raceSlot.captured.distanceCategory)
        assertEquals(1_530_000L, raceSlot.captured.triathlonSplits?.swimTimeMs)
        assertEquals(40_000.0, raceSlot.captured.triathlonSplits?.bikeDistanceM!!, 0.01)
    }
}
