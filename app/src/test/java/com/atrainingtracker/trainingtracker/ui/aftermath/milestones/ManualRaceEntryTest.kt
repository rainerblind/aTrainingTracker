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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsFormState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Pure-JVM unit tests for manual historical race entry validation, same-day overlap matching,
 * default-name upgrade rules, chronological list interleaving, and [RacesAndEpicsViewModel]
 * standalone CRUD / overlap-linking flows (`REQ-REV-026`, `TST-REV-026.1`, `TST-REV-026.2`, `ATT-9866`).
 */
// Linked test specs: TST-REV-026
@OptIn(ExperimentalCoroutinesApi::class)
class ManualRaceEntryTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var application: Application
    private lateinit var workoutRepo: WorkoutRepository
    private lateinit var workoutsFlow: MutableStateFlow<List<WorkoutData>>
    private lateinit var raceResultsVersionFlow: MutableStateFlow<Long>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        application = mockk(relaxed = true)
        workoutRepo = mockk(relaxed = true)
        workoutsFlow = MutableStateFlow(emptyList())
        raceResultsVersionFlow = MutableStateFlow(0L)

        mockkObject(WorkoutRepository)
        every { WorkoutRepository.getInstance(application) } returns workoutRepo
        every { workoutRepo.allWorkouts } returns workoutsFlow
        every { workoutRepo.raceResultsVersion } returns raceResultsVersionFlow
        every { workoutRepo.getAllRaceResults() } returns emptyList()
        every { workoutRepo.getWorkoutPhotosForWorkouts(any(), any()) } returns emptyMap()
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun buildWorkout(
        id: Long,
        name: String,
        fileBaseName: String = "2026-05-10_09-00-00",
        sportName: String = "Running",
        sportType: BSportType = BSportType.RUN,
        localDateTime: LocalDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
        race: Boolean = false,
        finished: Boolean = true,
        distanceM: Double = 10_000.0,
        activeTimeSec: Long = 2_400L,
        description: String? = null
    ): WorkoutData = WorkoutData(
        id = id,
        finished = finished,
        fileBaseName = fileBaseName,
        workoutName = name,
        sportId = if (sportType == BSportType.RUN) 2L else 1L,
        sportName = sportName,
        bSportType = sportType,
        startTimeS = localDateTime.toEpochSecond(ZoneOffset.UTC),
        formattedDate = formatManualRaceDisplayDate(localDateTime.toLocalDate()),
        formattedTime = String.format(java.util.Locale.US, "%02d:%02d", localDateTime.hour, localDateTime.minute),
        localDateTime = localDateTime,
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = race,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 4.1,
        ascentMeters = 60L,
        descentMeters = 60L,
        minAltitude = null,
        maxAltitude = null,
        description = description,
        goal = null,
        method = null,
        stravaSportName = if (sportType == BSportType.RUN) "Run" else "Ride"
    )

    @Test
    fun manualRaceFormState_validatesRequiredNameReusedResultRulesAndRoundTripsNotes_tstRev026_1() {
        val blankName = ManualRaceFormState(
            eventNameText = "   ",
            raceDate = LocalDate.of(2019, 4, 7),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState(
                officialTimeText = "bad-time",
                placeOverallText = "120",
                totalFinishersText = "50",
                resultsUrlText = "ftp://invalid"
            )
        )
        val errors = blankName.validate(MyUnits.METRIC)
        assertTrue(errors.hasErrors)
        assertEquals(R.string.race_manual_error_event_name_required, errors.eventNameErrorRes)
        assertEquals(R.string.race_result_error_invalid_time, errors.resultErrors.officialTimeErrorRes)
        assertEquals(R.string.race_result_error_place_exceeds_total, errors.resultErrors.placeOverallErrorRes)
        assertEquals(R.string.race_result_error_invalid_url, errors.resultErrors.resultsUrlErrorRes)
        assertNull(blankName.toStandaloneRaceResult(MyUnits.METRIC))

        val valid = ManualRaceFormState(
            eventNameText = "  Berlin Half Marathon 2019 ",
            raceDate = LocalDate.of(2019, 4, 7),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState()
                .selectPreset(RaceDistancePreset.PRESET_HALF_MARATHON, MyUnits.METRIC)
                .copy(
                    officialTimeText = "1:28:42",
                    placeOverallText = "184",
                    totalFinishersText = "24500",
                    ageGroupText = "M35-39",
                    placeAgeGroupText = "22",
                    totalAgeGroupFinishersText = "3100",
                    bibNumberText = "4821",
                    resultsUrlText = "https://results.example.org/2019/4821"
                ),
            notesText = "  Negative split through Tiergarten. "
        )
        assertFalse(valid.validate(MyUnits.METRIC).hasErrors)
        val result = valid.toStandaloneRaceResult(MyUnits.METRIC)
        assertNotNull(result)
        assertNull(result!!.workoutId)
        assertEquals("Berlin Half Marathon 2019", result.eventName)
        assertEquals("2019-04-07", result.raceDate)
        assertEquals("RUN", result.bSport)
        assertEquals(RaceDistanceCategory.CAT_HALF_MARATHON, result.distanceCategory)
        assertEquals(21_097.5, result.officialDistanceM!!, 0.001)
        assertEquals(5_322_000L, result.officialTimeMs)
        assertEquals("Negative split through Tiergarten.", result.notes)

        // Hydrating back via fromRaceResult preserves all fields including notes
        val hydrated = ManualRaceFormState.fromRaceResult(result.copy(id = 44L), MyUnits.METRIC)
        assertTrue(hydrated.isEditing)
        assertEquals(44L, hydrated.editingRaceResultId)
        assertEquals("Berlin Half Marathon 2019", hydrated.eventNameText)
        assertEquals(LocalDate.of(2019, 4, 7), hydrated.raceDate)
        assertEquals(RaceSportType.RUN, hydrated.sportType)
        assertEquals("Negative split through Tiergarten.", hydrated.notesText)
    }

    @Test
    fun findSameDayOverlapCandidates_prioritizesMatchingSportAndExcludesAlreadyLinked_tstRev026_1() {
        val targetDate = LocalDate.of(2026, 5, 10)
        val bikeMorning = buildWorkout(
            id = 1L,
            name = "Warmup Commute",
            sportType = BSportType.BIKE,
            sportName = "Cycling",
            localDateTime = LocalDateTime.of(2026, 5, 10, 7, 30)
        )
        val runUnflagged = buildWorkout(
            id = 2L,
            name = "Running",
            sportType = BSportType.RUN,
            localDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
            race = false
        )
        val runFlaggedNoResult = buildWorkout(
            id = 3L,
            name = "Afternoon 5K",
            sportType = BSportType.RUN,
            localDateTime = LocalDateTime.of(2026, 5, 10, 15, 0),
            race = true
        )
        val runAlreadyLinked = buildWorkout(
            id = 4L,
            name = "Already Linked Race",
            sportType = BSportType.RUN,
            localDateTime = LocalDateTime.of(2026, 5, 10, 11, 0),
            race = true
        )
        val otherDayRun = buildWorkout(
            id = 5L,
            name = "Next Day Run",
            sportType = BSportType.RUN,
            localDateTime = LocalDateTime.of(2026, 5, 11, 9, 0)
        )
        val unfinishedActiveRun = buildWorkout(
            id = 6L,
            name = "Active Recording",
            sportType = BSportType.RUN,
            localDateTime = LocalDateTime.of(2026, 5, 10, 8, 30),
            finished = false
        )

        val existingResults = listOf(
            RaceResult(id = 90L, workoutId = 4L, eventName = "Existing Linked"),
            RaceResult(id = 91L, workoutId = null, eventName = "Standalone Same Day", raceDate = "2026-05-10")
        )

        val candidates = findSameDayOverlapCandidates(
            targetDate = targetDate,
            preferredSport = BSportType.RUN,
            allWorkouts = listOf(bikeMorning, runFlaggedNoResult, runAlreadyLinked, runUnflagged, otherDayRun, unfinishedActiveRun),
            existingRaceResults = existingResults
        )

        // Matching sport unflagged first (2), then matching sport flagged without result (3), then other sport same day (1).
        // Already-linked (4), different date (5), and unfinished active recording (6) are excluded.
        assertEquals(listOf(2L, 3L, 1L), candidates.map { it.id })
    }

    @Test
    fun shouldReplaceWorkoutNameAndApplyLinkedMetadata_upgradesDefaultsAndPreservesCustomNames_tstRev026_1() {
        val blankName = buildWorkout(id = 1L, name = "  ")
        val fileBaseName = buildWorkout(id = 2L, name = "2026-05-10_09-00-00", fileBaseName = "2026-05-10_09-00-00")
        val sportDefault = buildWorkout(id = 3L, name = "Running", sportName = "Running")
        val sportWithDate = buildWorkout(id = 4L, name = "Running 2026-05-10", sportName = "Running")
        val customName = buildWorkout(id = 5L, name = "Neckar Valley Long Run", description = "Existing athlete notes")

        assertTrue(shouldReplaceWorkoutNameWithRaceEvent(blankName, "City 10K"))
        assertTrue(shouldReplaceWorkoutNameWithRaceEvent(fileBaseName, "City 10K"))
        assertTrue(shouldReplaceWorkoutNameWithRaceEvent(sportDefault, "City 10K"))
        assertTrue(shouldReplaceWorkoutNameWithRaceEvent(sportWithDate, "City 10K"))
        assertFalse(shouldReplaceWorkoutNameWithRaceEvent(customName, "City 10K"))

        val updatedDefault = applyLinkedRaceMetadataToWorkout(sportDefault, "City 10K", "Fast course")
        assertTrue(updatedDefault.race)
        assertEquals("City 10K", updatedDefault.workoutName)
        assertEquals("Fast course", updatedDefault.description)

        val updatedCustom = applyLinkedRaceMetadataToWorkout(customName, "City 10K", "New notes")
        assertTrue(updatedCustom.race)
        assertEquals("Neckar Valley Long Run", updatedCustom.workoutName)
        assertEquals("Existing athlete notes", updatedCustom.description)
    }

    @Test
    fun interleaveRaceListItems_andCombinedHallOfFameStats_interleaveChronologically_tstRev026_1() {
        val w2026 = buildWorkout(
            id = 10L,
            name = "2026 City 10K",
            localDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
            race = true,
            distanceM = 10_000.0,
            activeTimeSec = 2_300L
        )
        val w2024 = buildWorkout(
            id = 11L,
            name = "2024 Autumn Half",
            localDateTime = LocalDateTime.of(2024, 10, 12, 9, 0),
            race = true,
            distanceM = 21_100.0,
            activeTimeSec = 5_200L
        )
        val standalone2025 = RaceResult(
            id = 50L,
            workoutId = null,
            bSport = "RUN",
            raceDate = "2025-04-06",
            eventName = "2025 Historic Marathon",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 11_100_000L
        )
        val standalone2018 = RaceResult(
            id = 51L,
            workoutId = null,
            bSport = "BIKE",
            raceDate = "2018-07-01",
            eventName = "2018 Classic Gran Fondo",
            officialDistanceM = 120_000.0,
            officialTimeMs = 14_400_000L
        )

        val interleaved = interleaveRaceListItems(
            races = listOf(w2026, w2024),
            raceResults = listOf(standalone2025, standalone2018),
            zoneId = ZoneOffset.UTC
        )
        assertEquals(listOf("w_10", "sr_50", "w_11", "sr_51"), interleaved.map { it.stableKey })

        val stats = calculateRaceMilestoneAggregateStats(listOf(w2026, w2024), listOf(standalone2025, standalone2018))
        assertEquals(4, stats.workoutCount)
        assertEquals(193_295.0, stats.totalDistanceMeters, 0.01)
        assertEquals(2_300L + 5_200L + 11_100L + 14_400L, stats.totalActiveTimeSec)
    }

    @Test
    fun viewModel_manualRaceCrudAndOverlapLinkingFlow_tstRev026_2() = runTest(testDispatcher) {
        val persisted = mutableListOf<RaceResult>()
        var nextId = 100L
        every { workoutRepo.getAllRaceResults() } answers { persisted.toList() }
        every { workoutRepo.upsertRaceResult(any()) } answers {
            val arg = firstArg<RaceResult>()
            val assignedId = if (arg.id > 0L) arg.id else nextId++
            persisted.removeAll { it.id == assignedId }
            persisted.add(arg.copy(id = assignedId))
            assignedId
        }
        every { workoutRepo.deleteRaceResultById(any()) } answers {
            val id = firstArg<Long>()
            persisted.removeAll { it.id == id }
        }

        val sameDayWorkout = buildWorkout(
            id = 77L,
            name = "Running",
            sportName = "Running",
            localDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
            race = false
        )
        coEvery { workoutRepo.findSameDayRaceCandidates(LocalDate.of(2019, 4, 7), BSportType.RUN) } returns emptyList()
        coEvery { workoutRepo.findSameDayRaceCandidates(LocalDate.of(2026, 5, 10), BSportType.RUN) } returns listOf(sameDayWorkout)

        val linkedWorkoutSlot = slot<WorkoutData>()
        val linkedResultSlot = slot<RaceResult>()
        coEvery { workoutRepo.linkRaceResultToWorkout(capture(linkedWorkoutSlot), capture(linkedResultSlot)) } answers {
            val assignedId = nextId++
            persisted.add(linkedResultSlot.captured.copy(id = assignedId))
            workoutsFlow.value = listOf(linkedWorkoutSlot.captured)
            assignedId
        }

        val viewModel = RacesAndEpicsViewModel(application, testDispatcher)
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        // 1. Add standalone race on date with NO same-day workouts -> saves directly with workoutId == null
        viewModel.openAddManualRace()
        assertNotNull(viewModel.manualRaceForm.value)
        val draft2019 = ManualRaceFormState(
            eventNameText = "Historic 10K 2019",
            raceDate = LocalDate.of(2019, 4, 7),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState()
                .selectPreset(RaceDistancePreset.PRESET_10K, MyUnits.METRIC)
                .copy(officialTimeText = "41:30"),
            notesText = "Great weather"
        )
        viewModel.submitManualRaceForm(draft2019)
        advanceUntilIdle()

        assertNull(viewModel.manualRaceForm.value)
        assertNull(viewModel.pendingSameDayLink.value)
        assertEquals(1, viewModel.uiState.value.raceResults.size)
        val createdStandalone = viewModel.uiState.value.raceResults.single()
        assertNull(createdStandalone.workoutId)
        assertEquals("Historic 10K 2019", createdStandalone.eventName)
        assertEquals("Great weather", createdStandalone.notes)

        // 2. Edit standalone race -> updates in place without triggering overlap prompt
        viewModel.openEditStandaloneRace(createdStandalone)
        val edited = viewModel.manualRaceForm.value!!.copy(eventNameText = "Historic 10K Updated")
        viewModel.submitManualRaceForm(edited)
        advanceUntilIdle()
        assertEquals("Historic 10K Updated", viewModel.uiState.value.raceResults.single().eventName)
        assertNull(viewModel.pendingSameDayLink.value)

        // 3. Add new manual race on date WITH same-day workout -> opens overlap prompt; dismiss restores draft
        val draftOverlap = ManualRaceFormState(
            eventNameText = "City Spring 10K",
            raceDate = LocalDate.of(2026, 5, 10),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState()
                .selectPreset(RaceDistancePreset.PRESET_10K, MyUnits.METRIC)
                .copy(officialTimeText = "39:55"),
            notesText = "PB!"
        )
        viewModel.submitManualRaceForm(draftOverlap)
        advanceUntilIdle()
        assertNotNull("Overlap prompt must open when same-day workout exists", viewModel.pendingSameDayLink.value)
        assertEquals(listOf(77L), viewModel.pendingSameDayLink.value!!.candidates.map { it.id })

        viewModel.dismissPendingSameDayLink()
        assertNull(viewModel.pendingSameDayLink.value)
        assertEquals("City Spring 10K", viewModel.manualRaceForm.value?.eventNameText)

        // 4. Re-submit and choose Link as Race -> marks workout race=true, replaces default name, links workoutId
        viewModel.submitManualRaceForm(draftOverlap)
        advanceUntilIdle()
        viewModel.linkPendingRaceToWorkout(sameDayWorkout)
        advanceUntilIdle()

        assertNull(viewModel.pendingSameDayLink.value)
        coVerify(exactly = 1) { workoutRepo.linkRaceResultToWorkout(any(), any()) }
        assertTrue(linkedWorkoutSlot.captured.race)
        assertEquals("City Spring 10K", linkedWorkoutSlot.captured.workoutName)
        assertEquals(77L, linkedResultSlot.captured.workoutId)
        assertEquals(2, viewModel.uiState.value.raceResults.size)

        // 5. Submit again on same-day overlap and choose Save Standalone -> persists workoutId = null
        val draftStandaloneOnOverlapDay = draftOverlap.copy(eventNameText = "Separate Race Same Day")
        viewModel.submitManualRaceForm(draftStandaloneOnOverlapDay)
        advanceUntilIdle()
        assertNotNull(viewModel.pendingSameDayLink.value)
        viewModel.savePendingRaceStandalone()
        advanceUntilIdle()
        assertNull(viewModel.pendingSameDayLink.value)
        assertTrue(persisted.any { it.eventName == "Separate Race Same Day" && it.workoutId == null })

        // 6. Delete standalone race -> removes row and refreshes uiState
        viewModel.requestDeleteStandaloneRace(createdStandalone)
        assertEquals(createdStandalone.id, viewModel.pendingDeleteStandaloneRace.value?.id)
        viewModel.confirmDeleteStandaloneRace()
        advanceUntilIdle()

        verify(exactly = 1) { workoutRepo.deleteRaceResultById(createdStandalone.id) }
        assertTrue(viewModel.uiState.value.raceResults.none { it.id == createdStandalone.id })
        collector.cancel()
    }

    @Test
    fun viewModel_concurrentDoubleTapMutations_insertOnlyOnceAndExposeSavingState_tstRev026_2() = runTest(testDispatcher) {
        val persisted = mutableListOf<RaceResult>()
        var nextId = 200L
        val overlapQueryGate = CompletableDeferred<List<WorkoutData>>()
        val linkGate = CompletableDeferred<Long>()

        every { workoutRepo.getAllRaceResults() } answers { persisted.toList() }
        every { workoutRepo.upsertRaceResult(any()) } answers {
            val arg = firstArg<RaceResult>()
            val assignedId = if (arg.id > 0L) arg.id else nextId++
            persisted.add(arg.copy(id = assignedId))
            assignedId
        }
        every { workoutRepo.deleteRaceResultById(any()) } answers {
            val id = firstArg<Long>()
            persisted.removeAll { it.id == id }
        }
        coEvery { workoutRepo.findSameDayRaceCandidates(LocalDate.of(2019, 4, 7), BSportType.RUN) } coAnswers {
            overlapQueryGate.await()
        }

        val sameDayWorkout = buildWorkout(
            id = 88L,
            name = "Running",
            sportName = "Running",
            localDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
            race = false
        )
        coEvery { workoutRepo.findSameDayRaceCandidates(LocalDate.of(2026, 5, 10), BSportType.RUN) } returns listOf(sameDayWorkout)
        coEvery { workoutRepo.linkRaceResultToWorkout(any(), any()) } coAnswers { linkGate.await() }

        val viewModel = RacesAndEpicsViewModel(application, testDispatcher)
        val collector = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        // 1. Rapid double-tap on submitManualRaceForm while IO lookup is suspended -> only 1 standalone insert
        val draftNoOverlap = ManualRaceFormState(
            eventNameText = "Double Tap 10K",
            raceDate = LocalDate.of(2019, 4, 7),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState().selectPreset(RaceDistancePreset.PRESET_10K, MyUnits.METRIC)
        )
        viewModel.openAddManualRace()
        viewModel.submitManualRaceForm(draftNoOverlap)
        runCurrent()
        assertTrue("isSavingManualRace must be true while mutation is in flight", viewModel.isSavingManualRace.value)

        // Second tap while first mutation is suspended must be ignored
        viewModel.submitManualRaceForm(draftNoOverlap)
        overlapQueryGate.complete(emptyList())
        advanceUntilIdle()

        assertFalse("isSavingManualRace must reset to false after completion", viewModel.isSavingManualRace.value)
        verify(exactly = 1) { workoutRepo.upsertRaceResult(match { it.eventName == "Double Tap 10K" }) }
        assertEquals(1, persisted.count { it.eventName == "Double Tap 10K" })

        // 2. Rapid double-tap on savePendingRaceStandalone -> only 1 standalone insert
        val draftOverlap = draftNoOverlap.copy(
            eventNameText = "Overlap Double Tap Standalone",
            raceDate = LocalDate.of(2026, 5, 10)
        )
        viewModel.submitManualRaceForm(draftOverlap)
        advanceUntilIdle()
        assertNotNull(viewModel.pendingSameDayLink.value)

        viewModel.savePendingRaceStandalone()
        viewModel.savePendingRaceStandalone()
        advanceUntilIdle()
        verify(exactly = 1) { workoutRepo.upsertRaceResult(match { it.eventName == "Overlap Double Tap Standalone" }) }

        // 3. Rapid double-tap on linkPendingRaceToWorkout while IO link is suspended -> only 1 link call
        val draftLink = draftOverlap.copy(eventNameText = "Overlap Double Tap Link")
        viewModel.submitManualRaceForm(draftLink)
        advanceUntilIdle()
        assertNotNull(viewModel.pendingSameDayLink.value)

        viewModel.linkPendingRaceToWorkout(sameDayWorkout)
        runCurrent()
        assertTrue(viewModel.isSavingManualRace.value)
        viewModel.linkPendingRaceToWorkout(sameDayWorkout)
        linkGate.complete(300L)
        advanceUntilIdle()

        assertFalse(viewModel.isSavingManualRace.value)
        coVerify(exactly = 1) { workoutRepo.linkRaceResultToWorkout(any(), any()) }

        // 4. Rapid double-tap on confirmDeleteStandaloneRace -> only 1 delete call
        val target = persisted.first()
        viewModel.requestDeleteStandaloneRace(target)
        viewModel.confirmDeleteStandaloneRace()
        viewModel.confirmDeleteStandaloneRace()
        advanceUntilIdle()
        verify(exactly = 1) { workoutRepo.deleteRaceResultById(target.id) }

        collector.cancel()
    }

    @Test
    fun selectSport_reconcilesIncompatiblePreset_andLegacyBikeHydrationPreservesDistance() {
        val runMarathon = ManualRaceFormState(
            eventNameText = "Spring Classic",
            raceDate = LocalDate.of(2025, 5, 1),
            sportType = RaceSportType.RUN
        ).selectPreset(RaceDistancePreset.PRESET_MARATHON, MyUnits.METRIC)
        assertEquals(RaceDistancePreset.PRESET_MARATHON, runMarathon.raceResultForm.distancePreset)
        assertEquals("42.195", runMarathon.raceResultForm.officialDistanceText)

        // Switching Run -> Bike clears Marathon preset to Custom and clears stale 42.195 distance
        val switchedToBike = runMarathon.selectSport(RaceSportType.BIKE, MyUnits.METRIC)
        assertEquals(RaceSportType.BIKE, switchedToBike.sportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, switchedToBike.raceResultForm.distancePreset)
        assertEquals("", switchedToBike.raceResultForm.officialDistanceText)

        // Selecting Bike 100 km preset persists CAT_100K with exact 100_000.0 m
        val bike100k = switchedToBike.selectPreset(RaceDistancePreset.PRESET_100K, MyUnits.METRIC)
        val savedBike = bike100k.toStandaloneRaceResult(MyUnits.METRIC)
        assertNotNull(savedBike)
        assertEquals("BIKE", savedBike!!.bSport)
        assertEquals(RaceDistanceCategory.CAT_100K, savedBike.distanceCategory)
        assertEquals(100_000.0, savedBike.officialDistanceM!!, 0.001)

        // Switching Bike(100 km) -> Other resets incompatible cycling preset
        val switchedToOther = bike100k.selectSport(RaceSportType.OTHER, MyUnits.METRIC)
        assertEquals(RaceSportType.OTHER, switchedToOther.sportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, switchedToOther.raceResultForm.distancePreset)
        assertEquals("", switchedToOther.raceResultForm.officialDistanceText)

        // Legacy standalone Bike row with HALF_MARATHON hydrates as Custom while preserving 21.098 distance
        val legacyBikeRow = RaceResult(
            id = 55L,
            workoutId = null,
            bSport = "BIKE",
            raceDate = "2023-06-18",
            eventName = "Legacy Short Bike Race",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 2_280_000L
        )
        val hydratedLegacy = ManualRaceFormState.fromRaceResult(legacyBikeRow, MyUnits.METRIC)
        assertEquals(RaceSportType.BIKE, hydratedLegacy.sportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, hydratedLegacy.raceResultForm.distancePreset)
        assertEquals("21.098", hydratedLegacy.raceResultForm.officialDistanceText)
        assertEquals("38:00", hydratedLegacy.raceResultForm.officialTimeText)
    }

    @Tst("TST-REV-027.2")
    @Test
    fun triathlonManualEntry_presetsSplitsValidationAndLinkedSavePreservesTriathlon_tstRev027_2() {
        val triDraft = ManualRaceFormState(
            eventNameText = "Kraichgau 70.3",
            raceDate = LocalDate.of(2026, 6, 7),
            sportType = RaceSportType.TRIATHLON
        )
            .selectPreset(RaceDistancePreset.PRESET_TRI_MIDDLE_70_3, MyUnits.METRIC)
            .updateTriathlonSplits(
                TriathlonSplitsFormState(
                    swimTimeText = "34:00",
                    swimDistanceText = "1900",
                    t1TimeText = "03:10",
                    bikeTimeText = "2:35:00",
                    bikeDistanceText = "90",
                    t2TimeText = "02:20",
                    runTimeText = "1:38:30",
                    runDistanceText = "21.1"
                )
            )
            .applySummedSplitsToOfficialTime()

        assertFalse(triDraft.validate(MyUnits.METRIC).hasErrors)
        assertEquals("4:53:00", triDraft.raceResultForm.officialTimeText)

        val standalone = triDraft.toStandaloneRaceResult(MyUnits.METRIC)
        assertNotNull(standalone)
        assertEquals(RaceSportType.TRIATHLON.storageKey, standalone!!.bSport)
        assertEquals(RaceDistanceCategory.CAT_TRI_MIDDLE_70_3, standalone.distanceCategory)
        assertEquals(113_000.0, standalone.officialDistanceM!!, 0.01)
        assertEquals(17_580_000L, standalone.officialTimeMs)
        val splits = standalone.triathlonSplits!!
        assertEquals(1_900.0, splits.swimDistanceM!!, 0.01)
        assertEquals(90_000.0, splits.bikeDistanceM!!, 0.01)
        assertEquals(21_100.0, splits.runDistanceM!!, 0.01)

        // Linking a Triathlon entry to a same-day BIKE workout preserves bSport="TRIATHLON" and splits
        val sameDayBike = buildWorkout(id = 91L, name = "Cycling", sportType = BSportType.BIKE)
        val linked = triDraft.toLinkedRaceResult(sameDayBike, MyUnits.METRIC)
        assertNotNull(linked)
        assertEquals(91L, linked!!.workoutId)
        assertEquals(RaceSportType.TRIATHLON.storageKey, linked.bSport)
        assertEquals(standalone.triathlonSplits, linked.triathlonSplits)

        // Hydrating standalone Triathlon preserves sport, preset, and all splits
        val hydrated = ManualRaceFormState.fromRaceResult(standalone.copy(id = 77L), MyUnits.METRIC)
        assertEquals(RaceSportType.TRIATHLON, hydrated.sportType)
        assertEquals(RaceDistancePreset.PRESET_TRI_MIDDLE_70_3, hydrated.raceResultForm.distancePreset)
        assertEquals("34:00", hydrated.raceResultForm.triathlonSplits.swimTimeText)
        assertEquals("1900", hydrated.raceResultForm.triathlonSplits.swimDistanceText)
    }
}
