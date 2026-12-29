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

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * Pure-JVM unit tests for [RaceResultFormState], [RaceDistancePreset], and [RaceResultFormatting]
 * (`REQ-WKO-040`, `TST-WKO-040`, `ATT-9026`).
 */
// Linked test specs: TST-WKO-040
class RaceResultFormStateTest {

    private fun sampleWorkout(): WorkoutData = WorkoutData(
        id = 101L,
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
        race = true,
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
    fun testOfficialTimeParsingAndFormatting_roundTripsWholeAndFractionalTimes() {
        assertEquals(2_538_000L, RaceResultFormatting.parseOfficialTimeMs("42:18"))
        assertEquals("42:18", RaceResultFormatting.formatOfficialTime(2_538_000L))

        assertEquals(2_538_500L, RaceResultFormatting.parseOfficialTimeMs("42:18.5"))
        assertEquals("42:18.5", RaceResultFormatting.formatOfficialTime(2_538_500L))

        assertEquals(2_538_350L, RaceResultFormatting.parseOfficialTimeMs("42:18.35"))
        assertEquals("42:18.35", RaceResultFormatting.formatOfficialTime(2_538_350L))

        assertEquals(11_662_050L, RaceResultFormatting.parseOfficialTimeMs("3:14:22.05"))
        assertEquals("3:14:22.05", RaceResultFormatting.formatOfficialTime(11_662_050L))

        // Comma decimal separator accepted for European keyboards
        assertEquals(1_194_500L, RaceResultFormatting.parseOfficialTimeMs("19:54,5"))

        // Centisecond rounding rollover (59.996s -> 01:00)
        assertEquals("01:00", RaceResultFormatting.formatOfficialTime(59_996L))

        // Invalid inputs rejected
        assertNull(RaceResultFormatting.parseOfficialTimeMs(""))
        assertNull(RaceResultFormatting.parseOfficialTimeMs("0:00"))
        assertNull(RaceResultFormatting.parseOfficialTimeMs("42:60"))
        assertNull(RaceResultFormatting.parseOfficialTimeMs("1:60:00"))
        assertNull(RaceResultFormatting.parseOfficialTimeMs("42:18.123"))
        assertNull(RaceResultFormatting.parseOfficialTimeMs("abc"))
    }

    @Test
    fun testDistancePresets_preserveExactCanonicalMetersAcrossMetricAndImperial() {
        val workout = sampleWorkout()
        val expected = mapOf(
            RaceDistancePreset.PRESET_5K to 5_000.0,
            RaceDistancePreset.PRESET_10K to 10_000.0,
            RaceDistancePreset.PRESET_HALF_MARATHON to 21_097.5,
            RaceDistancePreset.PRESET_MARATHON to 42_195.0
        )

        for (units in listOf(MyUnits.METRIC, MyUnits.IMPERIAL)) {
            expected.forEach { (preset, meters) ->
                val state = RaceResultFormState().selectPreset(preset, units)
                val result = state.toRaceResult(workout, units)
                assertNotNull("Preset $preset in ${units.name} must map to RaceResult", result)
                assertEquals(preset.categoryKey, result!!.distanceCategory)
                assertEquals(meters, result.officialDistanceM!!, 0.0001)
                assertFalse(state.validate(units).hasErrors)
            }
        }
    }

    @Test
    fun testCustomDistance_supportsDecimalCommaAndMetricImperialConversion() {
        val workout = sampleWorkout()
        val metricState = RaceResultFormState().updateCustomDistanceText("15,5")
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, metricState.distancePreset)
        val metricResult = metricState.toRaceResult(workout, MyUnits.METRIC)
        assertNotNull(metricResult)
        assertEquals(RaceDistanceCategory.CAT_CUSTOM, metricResult!!.distanceCategory)
        assertEquals(15_500.0, metricResult.officialDistanceM!!, 0.01)

        val imperialState = RaceResultFormState().updateCustomDistanceText("10")
        val imperialResult = imperialState.toRaceResult(workout, MyUnits.IMPERIAL)
        assertNotNull(imperialResult)
        assertEquals(16_093.44, imperialResult!!.officialDistanceM!!, 0.01)
    }

    @Test
    fun testValidation_rejectsOutOfBoundsPlacementsMalformedTimeDistanceAndUnsafeUrls() {
        val invalid = RaceResultFormState(
            distancePreset = RaceDistancePreset.PRESET_CUSTOM,
            officialDistanceText = "-5",
            officialTimeText = "42:99",
            placeOverallText = "350",
            totalFinishersText = "320",
            placeAgeGroupText = "0",
            totalAgeGroupFinishersText = "45",
            placeGenderText = "200",
            totalGenderFinishersText = "190",
            resultsUrlText = "javascript:alert(1)"
        )
        val errors = invalid.validate(MyUnits.METRIC)
        assertTrue(errors.hasErrors)
        assertEquals(R.string.race_result_error_invalid_distance, errors.distanceErrorRes)
        assertEquals(R.string.race_result_error_invalid_time, errors.officialTimeErrorRes)
        assertEquals(R.string.race_result_error_place_exceeds_total, errors.placeOverallErrorRes)
        assertEquals(R.string.race_result_error_invalid_number, errors.placeAgeGroupErrorRes)
        assertEquals(R.string.race_result_error_place_exceeds_total, errors.placeGenderErrorRes)
        assertEquals(R.string.race_result_error_invalid_url, errors.resultsUrlErrorRes)
        assertNull(invalid.toRaceResult(sampleWorkout(), MyUnits.METRIC))
    }

    @Test
    fun testPercentileAndUrlValidation_andRoundTripMapping() {
        assertEquals("4.4", RaceResultFormatting.formatTopPercentile(14, 320))
        assertEquals("6.7", RaceResultFormatting.formatTopPercentile(3, 45))
        assertEquals("0.1", RaceResultFormatting.formatTopPercentile(1, 5000))
        assertNull(RaceResultFormatting.formatTopPercentile(321, 320))
        assertNull(RaceResultFormatting.formatTopPercentile(0, 320))

        assertTrue(RaceResultFormatting.isValidResultsUrl("https://results.example.org/2026/10k"))
        assertTrue(RaceResultFormatting.isValidResultsUrl("http://timing.local/race?id=42"))
        assertFalse(RaceResultFormatting.isValidResultsUrl("ftp://results.example.org"))
        assertFalse(RaceResultFormatting.isValidResultsUrl("https://has space.org"))
        assertFalse(RaceResultFormatting.isValidResultsUrl("https://"))

        val original = RaceResult(
            id = 9L,
            workoutId = 101L,
            bSport = "RUN",
            sportId = 2L,
            raceDate = "2026-10-12 09:00:00",
            eventName = "Autumn City 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_538_000L,
            placeOverall = 14,
            totalFinishers = 320,
            ageGroup = "M40-44",
            placeAgeGroup = 3,
            totalAgeGroupFinishers = 45,
            placeGender = 11,
            totalGenderFinishers = 190,
            bibNumber = "1482",
            resultsUrl = "https://results.example.org/10k/1482"
        )
        val form = RaceResultFormState.fromRaceResult(original, MyUnits.METRIC)
        assertTrue(form.hasPersistedResult)
        assertFalse(form.pendingDelete)
        assertEquals(RaceDistancePreset.PRESET_10K, form.distancePreset)
        assertEquals("10", form.officialDistanceText)
        assertEquals("42:18", form.officialTimeText)

        val roundTripped = form.toRaceResult(sampleWorkout(), MyUnits.METRIC)
        assertEquals(original, roundTripped)
    }

    @Test
    fun testApplyTrackedValuesAndClearAll_behaviour() {
        val workout = sampleWorkout()
        val prefilled = RaceResultFormState().applyTrackedValues(workout, MyUnits.METRIC)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, prefilled.distancePreset)
        assertEquals("10.14", prefilled.officialDistanceText)
        assertEquals("42:25", prefilled.officialTimeText)

        val persisted = prefilled.copy(persistedResultId = 5L, hasPersistedResult = true)
        val cleared = persisted.clearAll()
        assertFalse(cleared.hasAnyInput())
        assertTrue(cleared.hasPersistedResult)
        assertTrue(cleared.pendingDelete)
    }

    @Test
    fun testFromRaceResult_toRaceResult_preservesPersistedNotesAcrossEditsAndClearAll() {
        val workout = sampleWorkout()
        val withNotes = RaceResult(
            id = 21L,
            workoutId = workout.id,
            bSport = "RUN",
            sportId = workout.sportId,
            raceDate = "2026-10-12 09:00:00",
            eventName = workout.workoutName,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_538_000L,
            bibNumber = "1482",
            notes = "  Negative split through Tiergarten; strong finish. "
        )

        val hydrated = RaceResultFormState.fromRaceResult(withNotes, MyUnits.METRIC)
        assertEquals("Negative split through Tiergarten; strong finish.", hydrated.persistedNotes)

        // Simulate editing another field in EditWorkoutScreen (e.g. bib number) and saving
        val edited = hydrated.copy(bibNumberText = "2044")
        val saved = edited.toRaceResult(workout, MyUnits.METRIC)
        assertNotNull(saved)
        assertEquals("2044", saved!!.bibNumber)
        assertEquals("Negative split through Tiergarten; strong finish.", saved.notes)

        // Notes-only linked RaceResult stays non-empty and preserves notes on save
        val notesOnlyResult = RaceResult(
            id = 22L,
            workoutId = workout.id,
            notes = "Linked race note only"
        )
        val notesOnlyForm = RaceResultFormState.fromRaceResult(notesOnlyResult, MyUnits.METRIC)
        assertTrue(notesOnlyForm.hasAnyInput())
        assertEquals("Linked race note only", notesOnlyForm.toRaceResult(workout, MyUnits.METRIC)?.notes)

        // Clearing the official race result also clears persistedNotes
        val cleared = hydrated.clearAll()
        assertNull(cleared.persistedNotes)
        assertFalse(cleared.hasAnyInput())
        assertTrue(cleared.pendingDelete)
    }

    @Test
    fun testSportSpecificPresets_cyclingCanonicalMeters_andSportSwitchReconciliation() {
        assertEquals(
            listOf(
                RaceDistancePreset.PRESET_5K,
                RaceDistancePreset.PRESET_10K,
                RaceDistancePreset.PRESET_HALF_MARATHON,
                RaceDistancePreset.PRESET_MARATHON,
                RaceDistancePreset.PRESET_CUSTOM
            ),
            RaceDistancePreset.presetsForSport(BSportType.RUN)
        )
        assertEquals(
            listOf(
                RaceDistancePreset.PRESET_40K_TT,
                RaceDistancePreset.PRESET_100K,
                RaceDistancePreset.PRESET_150K,
                RaceDistancePreset.PRESET_200K,
                RaceDistancePreset.PRESET_CUSTOM
            ),
            RaceDistancePreset.presetsForSport(BSportType.BIKE)
        )
        assertEquals(
            listOf(
                RaceDistancePreset.PRESET_5K,
                RaceDistancePreset.PRESET_10K,
                RaceDistancePreset.PRESET_CUSTOM
            ),
            RaceDistancePreset.presetsForSport(BSportType.UNKNOWN)
        )
        assertFalse(RaceDistancePreset.PRESET_HALF_MARATHON.isSupportedFor(BSportType.BIKE))
        assertFalse(RaceDistancePreset.PRESET_MARATHON.isSupportedFor(BSportType.BIKE))
        assertFalse(RaceDistancePreset.PRESET_HALF_MARATHON.isSupportedFor(BSportType.UNKNOWN))
        assertFalse(RaceDistancePreset.PRESET_MARATHON.isSupportedFor(BSportType.UNKNOWN))

        val bikeWorkout = sampleWorkout().copy(bSportType = BSportType.BIKE, sportName = "Bike")
        val bikeExpected = mapOf(
            RaceDistancePreset.PRESET_40K_TT to 40_000.0,
            RaceDistancePreset.PRESET_100K to 100_000.0,
            RaceDistancePreset.PRESET_150K to 150_000.0,
            RaceDistancePreset.PRESET_200K to 200_000.0
        )
        for (units in listOf(MyUnits.METRIC, MyUnits.IMPERIAL)) {
            bikeExpected.forEach { (preset, meters) ->
                val state = RaceResultFormState().selectPreset(preset, units)
                val result = state.toRaceResult(bikeWorkout, units)
                assertNotNull(result)
                assertEquals(preset.categoryKey, result!!.distanceCategory)
                assertEquals(meters, result.officialDistanceM!!, 0.0001)
                assertEquals(preset, RaceDistancePreset.fromCategoryKey(preset.categoryKey))
            }
        }

        // Interactive switch Run(Marathon) -> Bike resets to Custom and clears stale 42.195 text
        val marathonRun = RaceResultFormState().selectPreset(RaceDistancePreset.PRESET_MARATHON, MyUnits.METRIC)
        assertEquals("42.195", marathonRun.officialDistanceText)
        val switchedToBike = marathonRun.reconcilePresetForSport(BSportType.BIKE, MyUnits.METRIC)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, switchedToBike.distancePreset)
        assertEquals("", switchedToBike.officialDistanceText)

        // Custom text entered by user is preserved across sport switches
        val customRun = RaceResultFormState().updateCustomDistanceText("88.5")
        val customSwitched = customRun.reconcilePresetForSport(BSportType.BIKE, MyUnits.METRIC)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, customSwitched.distancePreset)
        assertEquals("88.5", customSwitched.officialDistanceText)

        // Compatible preset (10K) is preserved when switching Run -> Other
        val tenKRun = RaceResultFormState().selectPreset(RaceDistancePreset.PRESET_10K, MyUnits.METRIC)
        val tenKOther = tenKRun.reconcilePresetForSport(BSportType.UNKNOWN, MyUnits.METRIC)
        assertEquals(RaceDistancePreset.PRESET_10K, tenKOther.distancePreset)
        assertEquals("10", tenKOther.officialDistanceText)

        // Legacy persisted Bike row with HALF_MARATHON preserves distance text under Custom
        val legacyBike = RaceResult(
            id = 77L,
            workoutId = 200L,
            bSport = "BIKE",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5
        )
        val hydratedLegacy = RaceResultFormState.fromRaceResult(legacyBike, MyUnits.METRIC)
            .reconcilePresetForSport(BSportType.BIKE, MyUnits.METRIC, preserveDistanceAsCustom = true)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, hydratedLegacy.distancePreset)
        assertEquals("21.098", hydratedLegacy.officialDistanceText)
    }

    @Tst("TST-REV-027.2")
    @Test
    fun testTriathlonPresetsSplitsValidationSumHelperAndPresencePredicates_tstRev027_2() {
        assertEquals(
            listOf(
                RaceDistancePreset.PRESET_TRI_SPRINT,
                RaceDistancePreset.PRESET_TRI_OLYMPIC,
                RaceDistancePreset.PRESET_TRI_MIDDLE_70_3,
                RaceDistancePreset.PRESET_TRI_FULL,
                RaceDistancePreset.PRESET_CUSTOM
            ),
            RaceDistancePreset.presetsForSport(RaceSportType.TRIATHLON)
        )

        val bikeWorkout = sampleWorkout().copy(bSportType = BSportType.BIKE, sportName = "Road Bike")
        val triExpected = mapOf(
            RaceDistancePreset.PRESET_TRI_SPRINT to 25_750.0,
            RaceDistancePreset.PRESET_TRI_OLYMPIC to 51_500.0,
            RaceDistancePreset.PRESET_TRI_MIDDLE_70_3 to 113_000.0,
            RaceDistancePreset.PRESET_TRI_FULL to 226_000.0
        )
        for (units in listOf(MyUnits.METRIC, MyUnits.IMPERIAL)) {
            triExpected.forEach { (preset, meters) ->
                val state = RaceResultFormState(raceSportOverride = RaceSportType.TRIATHLON)
                    .selectPreset(preset, units)
                val result = state.toRaceResult(bikeWorkout, units)
                assertNotNull("Triathlon preset $preset in ${units.name} must produce RaceResult", result)
                assertEquals(RaceSportType.TRIATHLON.storageKey, result!!.bSport)
                assertEquals(preset.categoryKey, result.distanceCategory)
                assertEquals(meters, result.officialDistanceM!!, 0.001)
                assertFalse(state.validate(units, RaceSportType.TRIATHLON).hasErrors)
            }
        }

        // Swim distance conversion: Metric m & Imperial yd -> SI meters
        assertEquals("1500", RaceResultFormatting.formatSwimDistanceForInput(1_500.0, MyUnits.METRIC))
        assertEquals(1_500.0, RaceResultFormatting.parseSwimDistanceInputToMeters("1500", MyUnits.METRIC)!!, 0.01)
        val yd1640Meters = RaceResultFormatting.parseSwimDistanceInputToMeters("1640", MyUnits.IMPERIAL)!!
        assertEquals(1_640.0 * RaceResultFormatting.METERS_PER_YARD, yd1640Meters, 0.01)

        // Partial splits, sum-splits helper, and split-only/TRIATHLON-only hasAnyInput() (Gate 3 Guardrail #3)
        val triOnly = RaceResultFormState(raceSportOverride = RaceSportType.TRIATHLON)
        assertTrue("Explicit TRIATHLON raceSportOverride must satisfy hasAnyInput()", triOnly.hasAnyInput())

        val splitOnly = RaceResultFormState(
            triathlonSplits = TriathlonSplitsFormState(
                swimTimeText = "26:30",
                swimDistanceText = "1500",
                t1TimeText = "02:15",
                bikeTimeText = "1:05:00",
                bikeDistanceText = "40",
                t2TimeText = "01:45",
                runTimeText = "42:30",
                runDistanceText = "10"
            )
        )
        assertTrue("Split-only form state must satisfy hasAnyInput()", splitOnly.hasAnyInput())
        val summed = splitOnly.copy(raceSportOverride = RaceSportType.TRIATHLON)
            .applySummedSplitTimesToOfficialTime()
        // 26:30 + 2:15 + 1:05:00 + 1:45 + 42:30 = 2:18:00 = 8_280_000 ms
        assertEquals("2:18:00", summed.officialTimeText)

        val savedLinkedTri = summed.toRaceResult(bikeWorkout, MyUnits.METRIC)
        assertNotNull(savedLinkedTri)
        assertEquals(RaceSportType.TRIATHLON.storageKey, savedLinkedTri!!.bSport)
        assertEquals(8_280_000L, savedLinkedTri.officialTimeMs)
        assertEquals(
            TriathlonSplits(
                swimTimeMs = 1_590_000L,
                swimDistanceM = 1_500.0,
                t1TimeMs = 135_000L,
                bikeTimeMs = 3_900_000L,
                bikeDistanceM = 40_000.0,
                t2TimeMs = 105_000L,
                runTimeMs = 2_550_000L,
                runDistanceM = 10_000.0
            ),
            savedLinkedTri.triathlonSplits
        )

        // Non-triathlon sport omits splits cleanly
        val savedAsBike = splitOnly.copy(raceSportOverride = null).toRaceResult(bikeWorkout, MyUnits.METRIC)
        assertNull("Non-triathlon sport must omit triathlonSplits", savedAsBike?.triathlonSplits)

        // Invalid split time & negative distance fail validation
        val invalidSplits = RaceResultFormState(
            raceSportOverride = RaceSportType.TRIATHLON,
            triathlonSplits = TriathlonSplitsFormState(
                swimTimeText = "26:99",
                swimDistanceText = "-100",
                t1TimeText = "bad",
                bikeDistanceText = "0",
                runTimeText = "0:00"
            )
        )
        val splitErrors = invalidSplits.validate(MyUnits.METRIC, RaceSportType.TRIATHLON)
        assertTrue(splitErrors.hasErrors)
        assertTrue(splitErrors.triathlonSplitErrors.hasErrors)
        assertEquals(R.string.race_result_error_invalid_time, splitErrors.triathlonSplitErrors.swimTimeErrorRes)
        assertEquals(R.string.race_result_error_invalid_distance, splitErrors.triathlonSplitErrors.swimDistanceErrorRes)
        assertEquals(R.string.race_result_error_invalid_time, splitErrors.triathlonSplitErrors.t1TimeErrorRes)
        assertEquals(R.string.race_result_error_invalid_distance, splitErrors.triathlonSplitErrors.bikeDistanceErrorRes)
        assertEquals(R.string.race_result_error_invalid_time, splitErrors.triathlonSplitErrors.runTimeErrorRes)
        assertNull(invalidSplits.toRaceResult(bikeWorkout, MyUnits.METRIC))
    }
}
