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
import java.util.Locale

/**
 * Pure-JVM unit tests for [RaceHistoryEvaluator] (`REQ-REV-020`, `TST-REV-021.1`, `ATT-9027`).
 */
// Linked test specs: TST-REV-021
class RaceHistoryEvaluatorTest {

    private fun sampleWorkout(id: Long, race: Boolean, sport: BSportType = BSportType.RUN): WorkoutData =
        WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "w_$id",
            workoutName = "Workout $id",
            sportId = 1L,
            sportName = if (sport == BSportType.RUN) "Running" else "Cycling",
            bSportType = sport,
            startTimeS = 1_750_000_000L + id * 1_000L,
            formattedDate = "10.05.2026",
            formattedTime = "09:00",
            localDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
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
            totalDistance = 10_000.0,
            maxDisplacement = null,
            activeTimeSec = 2_400L,
            totalTimeSec = 2_400L,
            avgSpeedMps = 4.16,
            ascentMeters = 50L,
            descentMeters = 50L,
            minAltitude = null,
            maxAltitude = null,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Run"
        )

    @Test
    fun standard10kProgression_plotsOfficialTimeChronologicallyAndHighlightsPr() {
        val results = listOf(
            RaceResult(
                id = 2L,
                workoutId = 20L,
                bSport = "RUN",
                raceDate = "2026-10-18",
                eventName = "Autumn 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_382_000L, // 39:42 PR
                placeOverall = 2,
                totalFinishers = 500,
                placeAgeGroup = 1,
                totalAgeGroupFinishers = 80
            ),
            RaceResult(
                id = 1L,
                workoutId = 10L,
                bSport = "RUN",
                raceDate = "2024-04-14",
                eventName = "Spring 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_610_000L, // 43:30
                placeOverall = 45,
                totalFinishers = 500,
                placeAgeGroup = 8,
                totalAgeGroupFinishers = 80
            ),
            RaceResult(
                id = 3L,
                workoutId = 30L,
                bSport = "RUN",
                raceDate = "2025-05-11",
                eventName = "River 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_475_000L, // 41:15
                placeOverall = 20,
                totalFinishers = 500,
                placeAgeGroup = 3,
                totalAgeGroupFinishers = 80
            )
        )

        val eval = RaceHistoryEvaluator.evaluate(
            raceResults = results,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_10K,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )

        val perf = eval.performanceSeries
        assertEquals(RacePerformancePlotMode.OFFICIAL_TIME, perf.plotMode)
        assertEquals(3, perf.points.size)
        // Chronological order: 2024 -> 2025 -> 2026
        assertEquals("Spring 10K", perf.points[0].entry.eventName)
        assertEquals("River 10K", perf.points[1].entry.eventName)
        assertEquals("Autumn 10K", perf.points[2].entry.eventName)
        // PR highlighted & athletic faster-is-higher (normalizedY == 1f for fastest time)
        assertEquals("rr_2", perf.prEntryKey)
        assertFalse(perf.points[0].isPr)
        assertTrue(perf.points[2].isPr)
        assertEquals(0f, perf.points[0].normalizedY, 0.001f)
        assertEquals(1f, perf.points[2].normalizedY, 0.001f)
        assertEquals("39:42", perf.yAxisTopLabel)
        assertEquals("43:30", perf.yAxisBottomLabel)
        // Career summary totals & podiums
        assertEquals(3, eval.careerSummary.totalRaces)
        assertEquals(1, eval.careerSummary.overallPodiums)
        assertEquals(2, eval.careerSummary.ageGroupPodiums)
        assertEquals(1, eval.careerSummary.standardPrs.size)
        assertEquals("39:42", eval.careerSummary.standardPrs.first().formattedTime)
    }

    @Test
    fun unitConversion_honorsMetricAndImperialForRunPaceAndBikeSpeed() {
        val run10k = RaceResult(
            id = 1L,
            bSport = "RUN",
            raceDate = "2026-05-01",
            eventName = "City 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_400_000L // 40:00 -> 4:00 min/km, ~6:26 min/mile
        )
        val bike40k = RaceResult(
            id = 2L,
            bSport = "BIKE",
            raceDate = "2026-06-01",
            eventName = "Time Trial 40K",
            distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
            officialDistanceM = 40_000.0,
            officialTimeMs = 3_600_000L // 1:00:00 -> 40.0 km/h, ~24.9 mile/h
        )

        val metricEntries = RaceHistoryEvaluator.resolveActiveRaceEntries(
            listOf(run10k, bike40k), emptyList(), MyUnits.METRIC, Locale.US
        )
        val imperialEntries = RaceHistoryEvaluator.resolveActiveRaceEntries(
            listOf(run10k, bike40k), emptyList(), MyUnits.IMPERIAL, Locale.US
        )

        val metricRun = metricEntries.first { it.sportType == RaceSportType.RUN }
        val imperialRun = imperialEntries.first { it.sportType == RaceSportType.RUN }
        assertEquals("4:00 min/km", metricRun.formattedPaceOrSpeed)
        assertEquals("6:26 min/mile", imperialRun.formattedPaceOrSpeed)

        val metricBike = metricEntries.first { it.sportType == RaceSportType.BIKE }
        val imperialBike = imperialEntries.first { it.sportType == RaceSportType.BIKE }
        assertEquals("40.0 km/h", metricBike.formattedPaceOrSpeed)
        assertEquals("24.9 mile/h", imperialBike.formattedPaceOrSpeed)
    }

    @Test
    fun customDistance_plotsPaceOrSpeedAndSupportsOptionalDistanceFilter() {
        val customRuns = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2024-06-01",
                eventName = "Trail 15K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 15_000.0,
                officialTimeMs = 4_500_000L // 75:00 -> 5:00 min/km
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2025-06-01",
                eventName = "Mountain 30K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 30_000.0,
                officialTimeMs = 10_800_000L // 3:00:00 -> 6:00 min/km
            ),
            RaceResult(
                id = 3L,
                bSport = "RUN",
                raceDate = "2026-06-01",
                eventName = "Fast 15K",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 15_000.0,
                officialTimeMs = 4_050_000L // 67:30 -> 4:30 min/km (PR pace)
            )
        )

        val unfiltered = RaceHistoryEvaluator.evaluate(
            raceResults = customRuns,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(RacePerformancePlotMode.OFFICIAL_PACE, unfiltered.performanceSeries.plotMode)
        assertEquals(3, unfiltered.performanceSeries.points.size)
        assertEquals(2, unfiltered.customDistanceOptions.size)
        assertEquals(listOf("15 km", "30 km"), unfiltered.customDistanceOptions.map { it.label })
        assertEquals("rr_3", unfiltered.performanceSeries.prEntryKey)
        assertEquals(1f, unfiltered.performanceSeries.points.last().normalizedY, 0.001f)

        val filtered15k = RaceHistoryEvaluator.evaluate(
            raceResults = customRuns,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            selectedCustomDistanceKey = "15 km",
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(2, filtered15k.filteredEntries.size)
        assertEquals(2, filtered15k.performanceSeries.points.size)
        assertEquals("15 km", filtered15k.selectedCustomDistanceKey)
    }

    @Test
    fun placementSeries_computesPercentilesOmitsMissingDenominatorsAndSupportsRankMode() {
        val results = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2024-04-01",
                eventName = "Race A",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_600_000L,
                placeOverall = 100,
                totalFinishers = 500, // Top 20.0%
                placeAgeGroup = 10,
                totalAgeGroupFinishers = 100 // Top 10.0%
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2025-04-01",
                eventName = "Race B (no denominator)",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_500_000L,
                placeOverall = 35,
                totalFinishers = null, // missing denominator -> omitted from percentile mode
                placeAgeGroup = 5,
                totalAgeGroupFinishers = null
            ),
            RaceResult(
                id = 3L,
                bSport = "RUN",
                raceDate = "2026-04-01",
                eventName = "Race C",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_400_000L,
                placeOverall = 25,
                totalFinishers = 1_000, // Top 2.5% (best overall)
                placeAgeGroup = 2,
                totalAgeGroupFinishers = 100 // Top 2.0% (best AG, podium)
            )
        )

        val pctEval = RaceHistoryEvaluator.evaluate(
            raceResults = results,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_10K,
            placementMode = RacePlacementMode.PERCENTILE,
            locale = Locale.US
        )
        assertEquals(2, pctEval.placementSeries.overallPoints.size)
        assertEquals(2, pctEval.placementSeries.ageGroupPoints.size)
        assertEquals(1, pctEval.placementSeries.omittedMissingDenominatorCount)
        // Best percentile (2.0% AG on Race C) maps to top (1.0f); worst (20.0% Overall on Race A) maps to bottom (0.0f)
        assertEquals(0f, pctEval.placementSeries.overallPoints.first().normalizedY, 0.001f)
        assertEquals(1f, pctEval.placementSeries.ageGroupPoints.last().normalizedY, 0.001f)
        assertTrue(pctEval.placementSeries.ageGroupPoints.last().isPodium)

        val rankEval = RaceHistoryEvaluator.evaluate(
            raceResults = results,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_10K,
            placementMode = RacePlacementMode.RANK,
            locale = Locale.US
        )
        assertEquals(3, rankEval.placementSeries.overallPoints.size)
        assertEquals(3, rankEval.placementSeries.ageGroupPoints.size)
        assertEquals(0, rankEval.placementSeries.omittedMissingDenominatorCount)
        assertEquals("#2", rankEval.placementSeries.yAxisTopLabel)
        assertEquals("#100", rankEval.placementSeries.yAxisBottomLabel)
    }

    @Test
    fun edgeCases_emptySingleIdenticalOutlierAndActiveRaceFiltering() {
        // 1. Empty state
        val emptyEval = RaceHistoryEvaluator.evaluate(emptyList(), emptyList())
        assertTrue(emptyEval.allActiveEntries.isEmpty())
        assertTrue(emptyEval.performanceSeries.isEmpty)
        assertTrue(emptyEval.placementSeries.isEmpty)

        // 2. Active race filtering: exclude workout with race == false, keep race == true & standalone
        val activeWorkout = sampleWorkout(id = 10L, race = true, sport = BSportType.RUN)
        val inactiveWorkout = sampleWorkout(id = 20L, race = false, sport = BSportType.RUN)
        val mixedResults = listOf(
            RaceResult(id = 1L, workoutId = 10L, bSport = "RUN", raceDate = "2026-01-10", distanceCategory = "5K", officialTimeMs = 1_200_000L),
            RaceResult(id = 2L, workoutId = 20L, bSport = "RUN", raceDate = "2026-02-10", distanceCategory = "5K", officialTimeMs = 1_100_000L),
            RaceResult(id = 3L, workoutId = null, bSport = "UNKNOWN", raceDate = "2026-03-10", distanceCategory = "5K", officialTimeMs = 1_300_000L),
            RaceResult(id = 4L, workoutId = null, bSport = "BIKE", raceDate = "2026-03-11", distanceCategory = "CUSTOM", officialDistanceM = 20_000.0, officialTimeMs = 1_800_000L)
        )
        val activeEval = RaceHistoryEvaluator.evaluate(mixedResults, listOf(activeWorkout, inactiveWorkout))
        assertEquals(3, activeEval.allActiveEntries.size)
        // Canonical sport order: RUN, BIKE, OTHER (Other strictly far right!)
        assertEquals(listOf(RaceSportType.RUN, RaceSportType.BIKE, RaceSportType.OTHER), activeEval.availableSports)

        // 3. Single race centered at (0.5f, 0.5f)
        assertTrue(activeEval.performanceSeries.isSinglePoint)
        assertEquals(0.5f, activeEval.performanceSeries.points.single().normalizedX, 0.001f)
        assertEquals(0.5f, activeEval.performanceSeries.points.single().normalizedY, 0.001f)

        // 4. IQR outlier clamping for N >= 4
        val outlierResults = listOf(
            RaceResult(id = 1L, bSport = "RUN", raceDate = "2022-01-01", distanceCategory = "10K", officialTimeMs = 2_400_000L),
            RaceResult(id = 2L, bSport = "RUN", raceDate = "2023-01-01", distanceCategory = "10K", officialTimeMs = 2_460_000L),
            RaceResult(id = 3L, bSport = "RUN", raceDate = "2024-01-01", distanceCategory = "10K", officialTimeMs = 2_430_000L),
            RaceResult(id = 4L, bSport = "RUN", raceDate = "2025-01-01", distanceCategory = "10K", officialTimeMs = 2_490_000L),
            RaceResult(id = 5L, bSport = "RUN", raceDate = "2026-01-01", distanceCategory = "10K", officialTimeMs = 5_400_000L) // extreme slow outlier
        )
        val outlierEval = RaceHistoryEvaluator.evaluate(outlierResults, emptyList())
        assertTrue(outlierEval.performanceSeries.points.last().isClampedOutlier)
        assertEquals(0f, outlierEval.performanceSeries.points.last().normalizedY, 0.001f)

        // 5. Invalid percentile denominators return null
        assertNull(RaceHistoryEvaluator.calculatePercentile(10, 5))
        assertNull(RaceHistoryEvaluator.calculatePercentile(0, 100))
        assertNull(RaceHistoryEvaluator.calculatePercentile(5, null))
        assertEquals(5.0, RaceHistoryEvaluator.calculatePercentile(5, 100)!!, 0.001)

        // 6. Nearest point hit testing
        val hit = RaceHistoryEvaluator.findNearestNormalizedPoint(
            points = outlierEval.performanceSeries.points,
            normalizedX = { it.normalizedX },
            normalizedY = { it.normalizedY },
            touchX = 0f,
            touchY = 0f,
            plotWidthPx = 400f,
            plotHeightPx = 200f,
            maxDistancePx = 30f
        )
        assertNotNull(hit)
        assertEquals("rr_1", hit!!.entry.entryKey)
    }

    @Test
    fun shortCustomDistances_preserveDistinctKeysAndUnifiedPrTieBreaking() {
        val trackRaces = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2025-06-01",
                eventName = "Track 200m Early",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 200.0,
                officialTimeMs = 26_000L
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2026-06-01",
                eventName = "Track 200m Tie",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 200.0,
                officialTimeMs = 26_000L // exact speed tie -> earlier epoch wins PR
            ),
            RaceResult(
                id = 3L,
                bSport = "RUN",
                raceDate = "2026-07-01",
                eventName = "Track 400m",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 400.0,
                officialTimeMs = 58_000L
            )
        )

        val metricEval = RaceHistoryEvaluator.evaluate(
            raceResults = trackRaces,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(listOf("200 m", "400 m"), metricEval.customDistanceOptions.map { it.label })
        assertTrue(metricEval.customDistanceOptions.none { it.label == "--" })
        // Unified PR tie-breaker picks earlier race on identical speed
        assertEquals("rr_1", metricEval.performanceSeries.prEntryKey)

        val filtered200m = RaceHistoryEvaluator.evaluate(
            raceResults = trackRaces,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            selectedCustomDistanceKey = "200 m",
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(2, filtered200m.filteredEntries.size)

        val imperialEval = RaceHistoryEvaluator.evaluate(
            raceResults = trackRaces,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            unit = MyUnits.IMPERIAL,
            locale = Locale.US
        )
        assertEquals(2, imperialEval.customDistanceOptions.size)
        assertTrue(imperialEval.customDistanceOptions.none { it.label == "--" || it.label.startsWith("0.0 ") })
    }

    @Test
    fun axisLabels_centerFlatDomainsAndPreserveDistinctSingleRacePlacementBounds() {
        val singleRace = listOf(
            RaceResult(
                id = 10L,
                bSport = "RUN",
                raceDate = "2026-10-18",
                eventName = "Solo Championship 10K",
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialDistanceM = 10_000.0,
                officialTimeMs = 2_400_000L, // 40:00
                placeOverall = 18,
                totalFinishers = 500, // 3.6%
                placeAgeGroup = 2,
                totalAgeGroupFinishers = 100 // 2.0%
            )
        )

        // Single performance point (flat domain) -> centered at yMid, empty yTop & yBottom
        val pctEval = RaceHistoryEvaluator.evaluate(
            raceResults = singleRace,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_10K,
            placementMode = RacePlacementMode.PERCENTILE,
            locale = Locale.US
        )
        assertEquals("", pctEval.performanceSeries.yAxisTopLabel)
        assertEquals("40:00", pctEval.performanceSeries.yAxisMidLabel)
        assertEquals("", pctEval.performanceSeries.yAxisBottomLabel)

        // Single race with distinct Overall (3.6%) & AG (2.0%) -> non-flat domain retains yTop & yBottom!
        assertEquals("2.0%", pctEval.placementSeries.yAxisTopLabel)
        assertEquals("3.6%", pctEval.placementSeries.yAxisBottomLabel)

        val rankEval = RaceHistoryEvaluator.evaluate(
            raceResults = singleRace,
            workouts = emptyList(),
            selectedSport = BSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_10K,
            placementMode = RacePlacementMode.RANK,
            locale = Locale.US
        )
        assertEquals("#2", rankEval.placementSeries.yAxisTopLabel)
        assertEquals("#18", rankEval.placementSeries.yAxisBottomLabel)
    }

    @Test
    fun cyclingStandardBuckets_computePrsAndSportAwareInference_whilePreservingLegacyTokens() {
        val bikeRaces = listOf(
            RaceResult(
                id = 101L,
                bSport = "BIKE",
                raceDate = "2024-08-18",
                eventName = "Cyclassics 100 (2024)",
                distanceCategory = RaceDistanceCategory.CAT_100K,
                officialDistanceM = 100_000.0,
                officialTimeMs = 9_900_000L // 2:45:00
            ),
            RaceResult(
                id = 102L,
                bSport = "BIKE",
                raceDate = "2025-08-17",
                eventName = "Cyclassics 100 (2025)",
                distanceCategory = RaceDistanceCategory.CAT_100K,
                officialDistanceM = 100_000.0,
                officialTimeMs = 9_420_000L // 2:37:00 (PR)
            ),
            RaceResult(
                id = 103L,
                bSport = "BIKE",
                raceDate = "2025-06-01",
                eventName = "Regional 40K TT",
                distanceCategory = null, // inferred from distance for BIKE
                officialDistanceM = 40_000.0,
                officialTimeMs = 3_480_000L // 58:00
            ),
            RaceResult(
                id = 104L,
                bSport = "BIKE",
                raceDate = "2023-05-14",
                eventName = "Legacy Bike Half Token",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 2_220_000L // 37:00
            ),
            RaceResult(
                id = 105L,
                bSport = "BIKE",
                raceDate = "2025-07-10",
                eventName = "Short Criterium",
                distanceCategory = null,
                officialDistanceM = 42_195.0, // must NOT infer running Marathon for BIKE
                officialTimeMs = 3_720_000L
            )
        )

        val eval = RaceHistoryEvaluator.evaluate(
            raceResults = bikeRaces,
            workouts = emptyList(),
            selectedSport = BSportType.BIKE,
            selectedBucket = RaceDistanceBucket.CAT_100K,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )

        assertEquals(RaceSportType.BIKE, eval.selectedSport)
        assertEquals(RaceDistanceBucket.CAT_100K, eval.selectedBucket)
        assertEquals(RacePerformancePlotMode.OFFICIAL_TIME, eval.performanceSeries.plotMode)
        assertEquals("rr_102", eval.performanceSeries.prEntryKey)
        assertTrue(eval.availableBuckets.contains(RaceDistanceBucket.CAT_40K_TT))
        assertTrue(eval.availableBuckets.contains(RaceDistanceBucket.CAT_100K))
        // Legacy explicit HALF_MARATHON token still deserializes without loss
        assertTrue(eval.availableBuckets.contains(RaceDistanceBucket.CAT_HALF_MARATHON))
        // Uncategorized 42.195 km bike race stays CUSTOM rather than inferring running MARATHON
        assertFalse(eval.availableBuckets.contains(RaceDistanceBucket.CAT_MARATHON))
        assertTrue(eval.availableBuckets.contains(RaceDistanceBucket.CAT_CUSTOM))

        // Career PRs include standard cycling buckets
        val pr100k = eval.careerSummary.standardPrs.firstOrNull { it.bucket == RaceDistanceBucket.CAT_100K }
        assertNotNull(pr100k)
        assertEquals("2:37:00", pr100k!!.formattedTime)
        val pr40k = eval.careerSummary.standardPrs.firstOrNull { it.bucket == RaceDistanceBucket.CAT_40K_TT }
        assertNotNull(pr40k)
        assertEquals("58:00", pr40k!!.formattedTime)

        // Sport-aware inference check for UNKNOWN (Other) excludes Half Marathon / Marathon
        assertEquals(
            RaceDistanceBucket.CAT_CUSTOM,
            RaceHistoryEvaluator.resolveDistanceBucket(null, 21_097.5, BSportType.UNKNOWN)
        )
        assertEquals(
            RaceDistanceBucket.CAT_10K,
            RaceHistoryEvaluator.resolveDistanceBucket(null, 10_000.0, BSportType.UNKNOWN)
        )
    }

    @Tst("TST-REV-027.3")
    @Test
    fun triathlonBuckets_officialTimePlotModeCustomPrAndOmittedCombinedPace_tstRev027_3() {
        val olympicSplits = TriathlonSplits(
            swimTimeMs = 1_560_000L,
            swimDistanceM = 1_500.0,
            t1TimeMs = 120_000L,
            bikeTimeMs = 3_900_000L,
            bikeDistanceM = 40_000.0,
            t2TimeMs = 95_000L,
            runTimeMs = 2_425_000L,
            runDistanceM = 10_000.0
        )
        val mixedSportResults = listOf(
            RaceResult(id = 1L, bSport = "RUN", raceDate = "2025-04-01", distanceCategory = RaceDistanceCategory.CAT_10K, officialDistanceM = 10_000.0, officialTimeMs = 2_400_000L),
            RaceResult(id = 2L, bSport = "BIKE", raceDate = "2025-05-01", distanceCategory = RaceDistanceCategory.CAT_100K, officialDistanceM = 100_000.0, officialTimeMs = 9_600_000L),
            RaceResult(id = 3L, bSport = "UNKNOWN", raceDate = "2025-06-01", distanceCategory = RaceDistanceCategory.CAT_5K, officialDistanceM = 5_000.0, officialTimeMs = 1_500_000L),
            RaceResult(
                id = 4L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2025-07-10",
                eventName = "Hamburg Olympic 2025",
                distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
                officialTimeMs = 8_400_000L
            ),
            RaceResult(
                id = 5L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2026-07-12",
                eventName = "Hamburg Olympic 2026",
                distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
                officialTimeMs = 8_100_000L,
                triathlonSplits = olympicSplits
            ),
            RaceResult(
                id = 6L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2026-06-01",
                eventName = "Inferred Sprint Tri",
                distanceCategory = null,
                officialDistanceM = 25_750.0,
                officialTimeMs = 4_200_000L
            ),
            RaceResult(
                id = 7L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2024-08-01",
                eventName = "Custom 60K Tri Early",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 60_000.0,
                officialTimeMs = 10_200_000L // 2:50:00
            ),
            RaceResult(
                id = 8L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2025-08-01",
                eventName = "Custom 60K Tri Fast",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 60_000.0,
                officialTimeMs = 9_600_000L // 2:40:00 (PR when 60 km distance-scoped)
            ),
            RaceResult(
                id = 9L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2026-08-01",
                eventName = "Custom 80K Tri",
                distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
                officialDistanceM = 80_000.0,
                officialTimeMs = 12_600_000L // 3:30:00
            )
        )

        // 1. Canonical sport order places TRIATHLON before OTHER (Other strictly far right)
        val triEval = RaceHistoryEvaluator.evaluate(
            raceResults = mixedSportResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_OLYMPIC,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(
            listOf(RaceSportType.RUN, RaceSportType.BIKE, RaceSportType.TRIATHLON, RaceSportType.OTHER),
            triEval.availableSports
        )
        assertEquals(RaceSportType.TRIATHLON, triEval.selectedSport)
        assertEquals(RacePerformancePlotMode.OFFICIAL_TIME, triEval.performanceSeries.plotMode)
        assertEquals("rr_5", triEval.performanceSeries.prEntryKey)
        assertTrue(triEval.availableBuckets.contains(RaceDistanceBucket.CAT_TRI_SPRINT))
        assertTrue(triEval.availableBuckets.contains(RaceDistanceBucket.CAT_TRI_OLYMPIC))
        assertTrue(triEval.availableBuckets.contains(RaceDistanceBucket.CAT_CUSTOM))

        // Combined pace/speed is omitted ("") for Triathlon, and splits pass through
        val olympic2026 = triEval.filteredEntries.single { it.entryKey == "rr_5" }
        assertEquals("", olympic2026.formattedPaceOrSpeed)
        assertEquals(olympicSplits, olympic2026.triathlonSplits)

        // Career PRs include standard Triathlon buckets
        val prOlympic = triEval.careerSummary.standardPrs.firstOrNull { it.bucket == RaceDistanceBucket.CAT_TRI_OLYMPIC }
        assertNotNull(prOlympic)
        assertEquals("2:15:00", prOlympic!!.formattedTime)
        val prSprint = triEval.careerSummary.standardPrs.firstOrNull { it.bucket == RaceDistanceBucket.CAT_TRI_SPRINT }
        assertNotNull(prSprint)
        assertEquals("1:10:00", prSprint!!.formattedTime)

        // 2. Gate 3 Guardrail #2: Custom Triathlon forces OFFICIAL_TIME plot mode; mixed distances have null PR,
        //    while distance-scoped Custom Triathlon ranks PR by fastest officialTimeMs
        val customMixed = RaceHistoryEvaluator.evaluate(
            raceResults = mixedSportResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(RacePerformancePlotMode.OFFICIAL_TIME, customMixed.performanceSeries.plotMode)
        assertEquals(3, customMixed.performanceSeries.points.size)
        assertNull("Mixed unscoped Custom Triathlon distances must not falsely highlight a single PR", customMixed.performanceSeries.prEntryKey)

        val customScoped60k = RaceHistoryEvaluator.evaluate(
            raceResults = mixedSportResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            selectedCustomDistanceKey = "60 km",
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(RacePerformancePlotMode.OFFICIAL_TIME, customScoped60k.performanceSeries.plotMode)
        assertEquals(2, customScoped60k.performanceSeries.points.size)
        assertEquals("rr_8", customScoped60k.performanceSeries.prEntryKey)
        assertTrue(customScoped60k.performanceSeries.points.last().isPr)
    }

    @Tst("TST-REV-021.1")
    @Test
    fun resolveDefaultPlacementMode_defaultsToRankWhenPercentileInsufficientAndRankPlottable() {
        val rankOnlyResults = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2013-09-29",
                eventName = "36. Schönbuch-Halbmarathon (2013)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_792_000L, // 1:53:12 -> 5:21 min/km
                placeOverall = 412,
                totalFinishers = null,
                placeAgeGroup = 55,
                totalAgeGroupFinishers = null
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2014-09-28",
                eventName = "37. Schönbuch-Halbmarathon (2014)",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 6_240_000L,
                placeOverall = 285,
                totalFinishers = null,
                placeAgeGroup = 38,
                totalAgeGroupFinishers = null
            )
        )

        // 0 Top-% points + 2 Rank-# points -> smart default selects RANK
        val autoEval = RaceHistoryEvaluator.evaluate(
            raceResults = rankOnlyResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            placementMode = null,
            locale = Locale.GERMANY
        )
        assertEquals(RacePlacementMode.RANK, autoEval.placementSeries.mode)
        assertEquals(2, autoEval.placementSeries.overallPoints.size)
        assertEquals(2, autoEval.placementSeries.ageGroupPoints.size)

        // Manual override to PERCENTILE is still honored
        val manualPctEval = RaceHistoryEvaluator.evaluate(
            raceResults = rankOnlyResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            placementMode = RacePlacementMode.PERCENTILE,
            locale = Locale.GERMANY
        )
        assertEquals(RacePlacementMode.PERCENTILE, manualPctEval.placementSeries.mode)
        assertTrue(manualPctEval.placementSeries.isEmpty)
        assertEquals(2, manualPctEval.placementSeries.omittedMissingDenominatorCount)

        // 1 Top-% point (< 2) + 2 Rank-# points -> smart default still selects RANK
        val singlePctResults = listOf(
            rankOnlyResults[0].copy(totalFinishers = 1_200),
            rankOnlyResults[1]
        )
        val singlePctEval = RaceHistoryEvaluator.evaluate(
            raceResults = singlePctResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            placementMode = null,
            locale = Locale.US
        )
        assertEquals(RacePlacementMode.RANK, singlePctEval.placementSeries.mode)

        // >= 2 Top-% points -> defaults to PERCENTILE
        val fullPctResults = listOf(
            rankOnlyResults[0].copy(totalFinishers = 1_200),
            rankOnlyResults[1].copy(totalFinishers = 1_300)
        )
        val fullPctEval = RaceHistoryEvaluator.evaluate(
            raceResults = fullPctResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            placementMode = null,
            locale = Locale.US
        )
        assertEquals(RacePlacementMode.PERCENTILE, fullPctEval.placementSeries.mode)

        // Only 1 Rank-# point (< 2) -> stays PERCENTILE
        val singleRankEval = RaceHistoryEvaluator.evaluate(
            raceResults = listOf(rankOnlyResults[0]),
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            placementMode = null,
            locale = Locale.US
        )
        assertEquals(RacePlacementMode.PERCENTILE, singleRankEval.placementSeries.mode)
    }

    @Tst("TST-REV-021.1")
    @Test
    fun careerSummary_scopesTotalsToSelectedSport_andComputesBestFinishesAndSeasons() {
        val mixedResults = listOf(
            RaceResult(
                id = 1L,
                bSport = "RUN",
                raceDate = "2012-09-23",
                eventName = "HM 2012",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_820_000L,
                placeOverall = 45,
                totalFinishers = 1_000,
                placeAgeGroup = 11
            ),
            RaceResult(
                id = 2L,
                bSport = "RUN",
                raceDate = "2013-09-22",
                eventName = "HM 2013",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_520_000L,
                placeOverall = 14,
                totalFinishers = 1_000,
                placeAgeGroup = 5
            ),
            RaceResult(
                id = 3L,
                bSport = "RUN",
                raceDate = "2014-09-21",
                eventName = "Marathon 2014",
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialDistanceM = 42_195.0,
                officialTimeMs = 11_700_000L,
                placeOverall = 210,
                totalFinishers = 4_000,
                placeAgeGroup = 24
            ),
            RaceResult(
                id = 4L,
                bSport = "TRIATHLON",
                raceDate = "2013-07-07",
                eventName = "Tri 2013",
                distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
                officialDistanceM = 51_500.0,
                officialTimeMs = 8_700_000L,
                placeOverall = 32,
                totalFinishers = 600,
                placeAgeGroup = 2
            ),
            RaceResult(
                id = 5L,
                bSport = "TRIATHLON",
                raceDate = "2014-07-06",
                eventName = "Tri 2014",
                distanceCategory = RaceDistanceCategory.CAT_TRI_MIDDLE_70_3,
                officialDistanceM = 113_000.0,
                officialTimeMs = 17_400_000L,
                placeOverall = 80,
                totalFinishers = 900,
                placeAgeGroup = 9
            )
        )

        val runEval = RaceHistoryEvaluator.evaluate(
            raceResults = mixedResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            locale = Locale.US
        )
        assertEquals(RaceSportType.RUN, runEval.careerSummary.selectedSport)
        assertEquals(3, runEval.careerSummary.totalRaces)
        assertEquals(0, runEval.careerSummary.overallPodiums)
        assertEquals(0, runEval.careerSummary.ageGroupPodiums)
        assertEquals(14, runEval.careerSummary.bestOverallPlace)
        assertEquals(1.4, runEval.careerSummary.bestOverallPercentilePct ?: 0.0, 0.01)
        assertEquals(5, runEval.careerSummary.bestAgeGroupPlace)
        assertEquals(3, runEval.careerSummary.seasonCount)

        val triEval = RaceHistoryEvaluator.evaluate(
            raceResults = mixedResults,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            locale = Locale.US
        )
        assertEquals(RaceSportType.TRIATHLON, triEval.careerSummary.selectedSport)
        assertEquals(2, triEval.careerSummary.totalRaces)
        assertEquals(0, triEval.careerSummary.overallPodiums)
        assertEquals(1, triEval.careerSummary.ageGroupPodiums)
        assertEquals(32, triEval.careerSummary.bestOverallPlace)
        assertEquals(2, triEval.careerSummary.bestAgeGroupPlace)
        assertEquals(2, triEval.careerSummary.seasonCount)
    }

    @Test
    @Tst("TST-REV-021.1")
    fun adaptiveXAxisTicks_multiYearAndSingleSeasonSpans_produceDistinctIntermediateTicks() {
        val multiYearHms = listOf(
            RaceResult(id = 1L, bSport = "RUN", raceDate = "2004-06-13", eventName = "HM 2004", distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON, officialDistanceM = 21_097.5, officialTimeMs = 6_900_000L, placeOverall = 520, totalFinishers = 1_500),
            RaceResult(id = 2L, bSport = "RUN", raceDate = "2007-06-10", eventName = "HM 2007", distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON, officialDistanceM = 21_097.5, officialTimeMs = 6_420_000L, placeOverall = 380, totalFinishers = 1_600),
            RaceResult(id = 3L, bSport = "RUN", raceDate = "2010-09-26", eventName = "HM 2010", distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON, officialDistanceM = 21_097.5, officialTimeMs = 6_180_000L, placeOverall = 240, totalFinishers = 1_700),
            RaceResult(id = 4L, bSport = "RUN", raceDate = "2013-09-29", eventName = "HM 2013", distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON, officialDistanceM = 21_097.5, officialTimeMs = 5_940_000L, placeOverall = 180, totalFinishers = 1_800)
        )
        val multiYearEval = RaceHistoryEvaluator.evaluate(
            raceResults = multiYearHms,
            workouts = emptyList(),
            selectedSport = RaceSportType.RUN,
            selectedBucket = RaceDistanceBucket.CAT_HALF_MARATHON,
            locale = Locale.GERMANY
        )

        val perfTicks = multiYearEval.performanceSeries.xAxisTicks
        val placeTicks = multiYearEval.placementSeries.xAxisTicks
        assertTrue("Expected 3..5 X-axis ticks, got ${perfTicks.size}", perfTicks.size in 3..5)
        assertEquals(perfTicks.size, perfTicks.map { it.label }.distinct().size)
        assertEquals("2004", perfTicks.first().label)
        assertEquals("2013", perfTicks.last().label)
        assertTrue(perfTicks.zipWithNext().all { (a, b) -> b.normalizedX > a.normalizedX })
        assertTrue("Placement chart must also carry 3..5 multi-year ticks", placeTicks.size in 3..5)
        assertEquals("2004", placeTicks.first().label)
        assertEquals("2013", placeTicks.last().label)

        // 4-tick multi-year Ironman span 2007..2013 -> 2007, 2009, 2011, 2013
        val start2007 = java.time.LocalDate.of(2007, 7, 1).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val end2013 = java.time.LocalDate.of(2013, 7, 1).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val ironmanTicks = RaceHistoryChartMath.computeTimeAxisTicks(
            minEpochSec = start2007,
            maxEpochSec = end2013,
            pointCount = 7,
            locale = Locale.GERMANY,
            desiredTickCount = 4
        )
        assertEquals(listOf("2007", "2009", "2011", "2013"), ironmanTicks.map { it.label })

        // Single-season span (Mar..Oct 2026) -> 3..5 distinct MMM yy ticks
        val startMar = java.time.LocalDate.of(2026, 3, 15).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val endOct = java.time.LocalDate.of(2026, 10, 18).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val seasonTicks = RaceHistoryChartMath.computeTimeAxisTicks(startMar, endOct, 4, Locale.US, desiredTickCount = 4)
        assertTrue(seasonTicks.size in 3..4)
        assertEquals(seasonTicks.size, seasonTicks.map { it.label }.distinct().size)
        assertTrue(seasonTicks.first().label.contains("26"))

        // Short < 60-day span -> distinct day-month ticks
        val startMay = java.time.LocalDate.of(2026, 5, 1).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val endJun = java.time.LocalDate.of(2026, 6, 15).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()
        val shortTicks = RaceHistoryChartMath.computeTimeAxisTicks(startMay, endJun, 3, Locale.US, desiredTickCount = 3)
        assertEquals(3, shortTicks.size)
        assertEquals(3, shortTicks.map { it.label }.distinct().size)

        // Single point -> 1 centered tick at 0.5f
        val singleTick = RaceHistoryChartMath.computeTimeAxisTicks(startMay, startMay, 1, Locale.US)
        assertEquals(1, singleTick.size)
        assertEquals(0.5f, singleTick.single().normalizedX, 0.001f)
    }

    @Test
    @Tst("TST-REV-027.3")
    fun triathlonSplitTrendModes_gateSelectorPlotLegsHighlightLegPbSkipMissingAndFormatUnits() {
        val triRaces = listOf(
            RaceResult(
                id = 1L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2007-06-24",
                eventName = "Ironman Zürich (2007)",
                distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
                officialTimeMs = 37_800_000L, // 10:30:00
                triathlonSplits = TriathlonSplits(
                    swimTimeMs = 3_420_000L, // 57:00 -> fastest SWIM PB! (3.8km -> 1:30 min/100m)
                    bikeTimeMs = 19_800_000L, // 5:30:00
                    runTimeMs = 13_800_000L // 3:50:00
                )
            ),
            RaceResult(
                id = 2L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2009-07-12",
                eventName = "Challenge Roth (2009)",
                distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
                officialTimeMs = 36_000_000L, // 10:00:00
                triathlonSplits = TriathlonSplits(
                    swimTimeMs = 3_800_000L, // 1:03:20
                    bikeTimeMs = 18_000_000L, // 5:00:00 -> fastest BIKE PB! (180km -> 36.0 km/h)
                    runTimeMs = null // missing run split -> cleanly skipped in RUN mode
                )
            ),
            RaceResult(
                id = 3L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2011-07-10",
                eventName = "Challenge Roth (2011)",
                distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
                officialTimeMs = 35_400_000L, // 9:50:00 -> fastest TOTAL PB!
                triathlonSplits = TriathlonSplits(
                    swimTimeMs = 3_720_000L, // 1:02:00
                    bikeTimeMs = 18_360_000L, // 5:06:00
                    runTimeMs = 12_660_000L // 3:31:00 -> fastest RUN PB! (42.2km -> 5:00 min/km)
                )
            ),
            RaceResult(
                id = 4L,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = "2013-07-14",
                eventName = "Ironman Frankfurt (2013)",
                distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
                officialDistanceM = RaceDistanceCategory.DIST_TRI_FULL_TOTAL_M,
                officialTimeMs = 36_600_000L, // 10:10:00
                triathlonSplits = null // no splits at all -> skipped in leg modes
            )
        )

        // Total mode: 4 points, rr_3 is Total PB, selector supported (>= 2 split races)
        val totalEval = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.TOTAL,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertTrue(totalEval.supportsTriathlonSplitTrends)
        assertEquals(TriathlonTrendDiscipline.TOTAL, totalEval.selectedTriathlonDiscipline)
        assertEquals(4, totalEval.performanceSeries.points.size)
        assertEquals("rr_3", totalEval.performanceSeries.prEntryKey)
        assertEquals("", totalEval.performanceSeries.points.first().formattedLegPaceOrSpeed)

        // Swim mode: skips rr_4 (no splits), 3 points, rr_1 is Swim PB (normalizedY == 1f), formats min/100m
        val swimEval = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.SWIM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(TriathlonTrendDiscipline.SWIM, swimEval.performanceSeries.triathlonDiscipline)
        assertEquals(3, swimEval.performanceSeries.points.size)
        assertEquals("rr_1", swimEval.performanceSeries.prEntryKey)
        assertTrue(swimEval.performanceSeries.points.first().isPr)
        assertEquals(1f, swimEval.performanceSeries.points.first().normalizedY, 0.001f)
        assertEquals("57:00", swimEval.performanceSeries.points.first().formattedMetricTime)
        assertEquals("1:30 min/100m", swimEval.performanceSeries.points.first().formattedLegPaceOrSpeed)

        // Imperial Swim pace -> min/100yd
        val swimImperial = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.SWIM,
            unit = MyUnits.IMPERIAL,
            locale = Locale.US
        )
        assertTrue(swimImperial.performanceSeries.points.first().formattedLegPaceOrSpeed.endsWith("min/100yd"))

        // Bike mode: skips rr_4, 3 points, rr_2 is Bike PB (36.0 km/h / 22.4 mile/h)
        val bikeEval = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.BIKE,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(3, bikeEval.performanceSeries.points.size)
        assertEquals("rr_2", bikeEval.performanceSeries.prEntryKey)
        val bikePbPoint = bikeEval.performanceSeries.points.single { it.isPr }
        assertEquals("5:00:00", bikePbPoint.formattedMetricTime)
        assertEquals("36.0 km/h", bikePbPoint.formattedLegPaceOrSpeed)

        val bikeImperial = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.BIKE,
            unit = MyUnits.IMPERIAL,
            locale = Locale.US
        )
        assertEquals("22.4 mile/h", bikeImperial.performanceSeries.points.single { it.isPr }.formattedLegPaceOrSpeed)

        // Run mode: skips both rr_2 (null runTimeMs) and rr_4 (null splits) -> 2 points, rr_3 is Run PB (5:00 min/km)
        val runEval = RaceHistoryEvaluator.evaluate(
            raceResults = triRaces,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.RUN,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertEquals(2, runEval.performanceSeries.points.size)
        assertEquals("rr_3", runEval.performanceSeries.prEntryKey)
        val runPbPoint = runEval.performanceSeries.points.single { it.isPr }
        assertEquals("3:31:00", runPbPoint.formattedMetricTime)
        assertEquals("5:00 min/km", runPbPoint.formattedLegPaceOrSpeed)

        // Fewer than 2 races with splits -> selector disabled and discipline safely coerced to TOTAL
        val singleSplitEval = RaceHistoryEvaluator.evaluate(
            raceResults = listOf(triRaces.first(), triRaces.last()),
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_TRI_FULL,
            triathlonDiscipline = TriathlonTrendDiscipline.SWIM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertFalse(singleSplitEval.supportsTriathlonSplitTrends)
        assertEquals(TriathlonTrendDiscipline.TOTAL, singleSplitEval.selectedTriathlonDiscipline)
        assertEquals(2, singleSplitEval.performanceSeries.points.size)

        // Custom Triathlon without leg distances -> omits leg pace/speed cleanly without crashing
        val customTriNoLegDist = listOf(
            RaceResult(id = 21L, bSport = "TRIATHLON", raceDate = "2024-06-01", distanceCategory = RaceDistanceCategory.CAT_CUSTOM, officialDistanceM = 60_000.0, officialTimeMs = 9_600_000L, triathlonSplits = TriathlonSplits(swimTimeMs = 1_500_000L)),
            RaceResult(id = 22L, bSport = "TRIATHLON", raceDate = "2025-06-01", distanceCategory = RaceDistanceCategory.CAT_CUSTOM, officialDistanceM = 60_000.0, officialTimeMs = 9_300_000L, triathlonSplits = TriathlonSplits(swimTimeMs = 1_440_000L))
        )
        val customSwim = RaceHistoryEvaluator.evaluate(
            raceResults = customTriNoLegDist,
            workouts = emptyList(),
            selectedSport = RaceSportType.TRIATHLON,
            selectedBucket = RaceDistanceBucket.CAT_CUSTOM,
            triathlonDiscipline = TriathlonTrendDiscipline.SWIM,
            unit = MyUnits.METRIC,
            locale = Locale.US
        )
        assertTrue(customSwim.supportsTriathlonSplitTrends)
        assertEquals(2, customSwim.performanceSeries.points.size)
        assertEquals("", customSwim.performanceSeries.points.last().formattedLegPaceOrSpeed)
    }
}
