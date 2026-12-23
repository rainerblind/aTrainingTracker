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

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

/**
 * Pure JVM unit tests for Races & Epics milestone filtering, Hall-of-Fame aggregation,
 * story text resolution, and navigation route/drawer contracts (`REQ-REV-019`, `TST-REV-020`, `ATT-9023`).
 */
// Linked test specs: TST-REV-020
class RacesAndEpicsModelsTest {

    private fun sampleWorkout(
        id: Long,
        name: String,
        startTimeS: Long = id * 1_000L,
        race: Boolean = false,
        epic: Boolean = false,
        commute: Boolean = false,
        trainer: Boolean = false,
        distanceM: Double = 10_000.0,
        ascentM: Long = 100L,
        activeTimeSec: Long = 1_800L,
        description: String? = null,
        goal: String? = null
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "w_$id",
        workoutName = name,
        sportId = 1L,
        sportName = "Running",
        bSportType = BSportType.RUN,
        startTimeS = startTimeS,
        formattedDate = "10.10.2026",
        formattedTime = "08:00",
        localDateTime = LocalDateTime.of(2026, 10, 10, 8, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = commute,
        trainer = trainer,
        race = race,
        epic = epic,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 4.0,
        ascentMeters = ascentM,
        descentMeters = ascentM,
        minAltitude = null,
        maxAltitude = null,
        description = description,
        goal = goal,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun filterRaceWorkouts_returnsOnlyRacesSortedDescending_andIncludesDualTagged() {
        val workouts = listOf(
            sampleWorkout(1L, "Morning Commute", startTimeS = 5000L, commute = true),
            sampleWorkout(2L, "Indoor Intervals", startTimeS = 4000L, trainer = true),
            sampleWorkout(3L, "Old 10K Race", startTimeS = 1000L, race = true),
            sampleWorkout(4L, "Alpine Century", startTimeS = 3000L, epic = true),
            sampleWorkout(5L, "Mountain Marathon", startTimeS = 6000L, race = true, epic = true)
        )

        val races = filterRaceWorkouts(workouts)

        assertEquals(listOf(5L, 3L), races.map { it.id })
    }

    @Test
    fun filterEpicWorkouts_returnsOnlyEpicsSortedDescending_andIncludesDualTagged() {
        val workouts = listOf(
            sampleWorkout(1L, "Morning Commute", startTimeS = 5000L, commute = true),
            sampleWorkout(2L, "Indoor Intervals", startTimeS = 4000L, trainer = true),
            sampleWorkout(3L, "Old 10K Race", startTimeS = 1000L, race = true),
            sampleWorkout(4L, "Alpine Century", startTimeS = 3000L, epic = true),
            sampleWorkout(5L, "Mountain Marathon", startTimeS = 6000L, race = true, epic = true)
        )

        val epics = filterEpicWorkouts(workouts)

        assertEquals(listOf(5L, 4L), epics.map { it.id })
    }

    @Test
    fun calculateMilestoneAggregateStats_sumsTotalsAndSanitizesInvalidValues() {
        assertEquals(MilestoneAggregateStats(), calculateMilestoneAggregateStats(emptyList()))

        val workouts = listOf(
            sampleWorkout(1L, "Race A", race = true, distanceM = 21_100.0, ascentM = 120L, activeTimeSec = 5_100L),
            sampleWorkout(2L, "Race B", race = true, distanceM = 42_195.0, ascentM = 340L, activeTimeSec = 10_800L),
            sampleWorkout(3L, "Corrupt Telemetry", race = true, distanceM = Double.NaN, ascentM = -50L, activeTimeSec = -10L)
        )

        val stats = calculateMilestoneAggregateStats(workouts)

        assertEquals(3, stats.workoutCount)
        assertEquals(63_295.0, stats.totalDistanceMeters, 0.001)
        assertEquals(460L, stats.totalAscentMeters)
        assertEquals(15_900L, stats.totalActiveTimeSec)
    }

    @Test
    fun resolveMilestoneStoryText_prefersDescriptionThenGoalThenNull() {
        val withDescAndGoal = sampleWorkout(1L, "A", description = "  Great race! ", goal = "Sub 40")
        val withGoalOnly = sampleWorkout(2L, "B", description = "   ", goal = " Finish strong ")
        val withNeither = sampleWorkout(3L, "C", description = null, goal = "")

        assertEquals("Great race!", resolveMilestoneStoryText(withDescAndGoal))
        assertEquals("Finish strong", resolveMilestoneStoryText(withGoalOnly))
        assertNull(resolveMilestoneStoryText(withNeither))
    }

    @Test
    fun navRoutes_mapsRacesEpicsBidirectionally_andNotABottomSheet() {
        assertEquals("races_epics", NavRoutes.RACES_EPICS)
        assertEquals(NavRoutes.RACES_EPICS, NavRoutes.fromDrawerItemId(R.id.drawer_races_epics))
        assertEquals(R.id.drawer_races_epics, NavRoutes.toDrawerItemId(NavRoutes.RACES_EPICS))
        assertNull(NavRoutes.toBottomSheetType(R.id.drawer_races_epics))
    }

    @Test
    fun appNavigationDrawer_placesRacesEpicsInTrainingGroupWithMonochromeTint() {
        val groups = createDrawerGroups(R.string.tab_start, isDebug = false)
        val trainingGroup = groups.first { it.titleRes == R.string.drawer__training }
        val item = trainingGroup.items.firstOrNull { it.id == R.id.drawer_races_epics }

        assertTrue("drawer_races_epics must be registered under Training group", item != null)
        val athleteProfileIdx = trainingGroup.items.indexOfFirst { it.id == R.id.drawer_athlete_profile }
        val racesEpicsIdx = trainingGroup.items.indexOfFirst { it.id == R.id.drawer_races_epics }
        assertTrue("drawer_races_epics must appear directly below drawer_athlete_profile (ATT-9774)", racesEpicsIdx == athleteProfileIdx + 1)
        assertEquals(R.id.drawer_races_epics, trainingGroup.items.lastOrNull()?.id)
        assertEquals(R.drawable.ic_races_epics, item!!.iconRes)
        assertEquals(R.string.drawer_races_epics, item.titleRes)
        assertTrue("drawer_races_epics icon must enable theme-aware monochrome tinting", item.tintIcon)
    }

    @Test
    fun hasShowcaseDisplayableResult_rejectsEmptyOrUrlOnlyAndAcceptsOfficialMetrics() {
        assertFalse(RaceResult(workoutId = 1L).hasShowcaseDisplayableResult())
        assertFalse(
            RaceResult(workoutId = 1L, resultsUrl = "https://results.example.com/1")
                .hasShowcaseDisplayableResult()
        )
        assertFalse(
            RaceResult(workoutId = 1L, distanceCategory = RaceDistanceCategory.CAT_CUSTOM)
                .hasShowcaseDisplayableResult()
        )

        assertTrue(
            RaceResult(workoutId = 1L, distanceCategory = RaceDistanceCategory.CAT_10K)
                .hasShowcaseDisplayableResult()
        )
        assertTrue(RaceResult(workoutId = 1L, officialDistanceM = 15_000.0).hasShowcaseDisplayableResult())
        assertTrue(RaceResult(workoutId = 1L, officialTimeMs = 2_400_000L).hasShowcaseDisplayableResult())
        assertTrue(RaceResult(workoutId = 1L, placeOverall = 14).hasShowcaseDisplayableResult())
        assertTrue(RaceResult(workoutId = 1L, placeAgeGroup = 2).hasShowcaseDisplayableResult())
        assertTrue(RaceResult(workoutId = 1L, bibNumber = "1482").hasShowcaseDisplayableResult())
    }

    @Test
    fun calculateRaceHallOfFameOfficialStats_countsUniquePodiumsTopTenAndIgnoresUnlinked() {
        val races = listOf(
            sampleWorkout(10L, "Half Marathon", race = true),
            sampleWorkout(11L, "City 10K", race = true),
            sampleWorkout(12L, "Trail 20K", race = true),
            sampleWorkout(13L, "Marathon Without Placements", race = true)
        )
        val results = listOf(
            // Dual overall + AG podium -> counts as 1 unique podium race, 1 overall, 1 AG, and Top 10%
            RaceResult(
                workoutId = 10L,
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialTimeMs = 4_800_000L,
                placeOverall = 2,
                totalFinishers = 500,
                placeAgeGroup = 1,
                totalAgeGroupFinishers = 80
            ),
            // Non-podium overall Top 10% + AG podium #3 -> counts as 1 podium race and Top 10%
            RaceResult(
                workoutId = 11L,
                distanceCategory = RaceDistanceCategory.CAT_10K,
                officialTimeMs = 2_310_000L,
                placeOverall = 14,
                totalFinishers = 1_240,
                placeAgeGroup = 3,
                totalAgeGroupFinishers = 90
            ),
            // Outside Top 10% and non-podium
            RaceResult(
                workoutId = 12L,
                officialDistanceM = 20_000.0,
                placeOverall = 80,
                totalFinishers = 400
            ),
            // Time-only without placements
            RaceResult(
                workoutId = 13L,
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialTimeMs = 11_400_000L
            ),
            // Standalone historical race (workoutId == null) IS included in Races Hall-of-Fame (ATT-9866);
            // orphan/non-race workoutId (999L) MUST still be ignored.
            RaceResult(id = 501L, workoutId = null, placeOverall = 1, totalFinishers = 100),
            RaceResult(id = 502L, workoutId = 999L, placeOverall = 1, totalFinishers = 100)
        )

        val stats = calculateRaceHallOfFameOfficialStats(races, results)
        assertEquals(5, stats.officialResultsCount)
        assertEquals(3, stats.podiumCount)
        assertEquals(2, stats.overallPodiums)
        assertEquals(2, stats.ageGroupPodiums)
        assertEquals(3, stats.topTenPercentCount)
        assertTrue(stats.hasPlacementHighlights)

        val noPlacementsStats = calculateRaceHallOfFameOfficialStats(
            races = listOf(sampleWorkout(13L, "Marathon", race = true)),
            raceResults = listOf(RaceResult(workoutId = 13L, officialTimeMs = 11_400_000L))
        )
        assertEquals(1, noPlacementsStats.officialResultsCount)
        assertFalse(noPlacementsStats.hasPlacementHighlights)
    }

    @Test
    fun podiumBadgeColors_andIntegerFormatting_workAcrossThemesAndLocales() {
        for (isDark in listOf(false, true)) {
            assertNotNull(TTColor.resolvePodiumBadgeColors(1, isDark))
            assertNotNull(TTColor.resolvePodiumBadgeColors(2, isDark))
            assertNotNull(TTColor.resolvePodiumBadgeColors(3, isDark))
            assertNull(TTColor.resolvePodiumBadgeColors(0, isDark))
            assertNull(TTColor.resolvePodiumBadgeColors(4, isDark))
        }
        assertEquals("1,240", formatMilestoneInteger(1_240, Locale.US))
        assertEquals("1.240", formatMilestoneInteger(1_240, Locale.GERMANY))
    }

    @Test
    @Tst("TST-REV-020.4", "TST-REV-027.3")
    fun resolveLinkedRaceHeader_prefersRaceResultSportAndEventNameOnRacesTab_andPreservesEpicsAndFallbacks() {
        val bikeSplitWorkout = sampleWorkout(
            id = 401L,
            name = "City Triathlon Heilbronn, Bike Split",
            race = true,
            epic = true
        ).copy(
            bSportType = BSportType.BIKE,
            sportName = "Radeln"
        )
        val triResult = RaceResult(
            id = 51L,
            workoutId = 401L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            eventName = "4. Sparkassen CityTriathlon Heilbronn"
        )

        val racesTriHeader = resolveLinkedRaceHeader(bikeSplitWorkout, triResult, isRaceTab = true)
        assertEquals("4. Sparkassen CityTriathlon Heilbronn", racesTriHeader.title)
        assertEquals(R.drawable.bsport_triathlon, racesTriHeader.sportIconResId)
        assertEquals(R.string.race_history_sport_triathlon, racesTriHeader.sportLabelRes)

        // Linked running workout with date-prefixed exportName prefers non-blank eventName
        val runWorkout = sampleWorkout(id = 402L, name = "28/10/2012 Frankfurt Marathon", race = true)
        val runResult = RaceResult(
            id = 52L,
            workoutId = 402L,
            bSport = RaceSportType.RUN.storageKey,
            eventName = "Frankfurt Marathon"
        )
        val racesRunHeader = resolveLinkedRaceHeader(runWorkout, runResult, isRaceTab = true)
        assertEquals("Frankfurt Marathon", racesRunHeader.title)
        assertEquals(R.drawable.bsport_run, racesRunHeader.sportIconResId)
        assertEquals(R.string.race_history_sport_run, racesRunHeader.sportLabelRes)

        // Blank bSport and blank eventName fall back cleanly to workout metadata
        val sparseResult = RaceResult(id = 53L, workoutId = 401L, bSport = "  ", eventName = " ")
        val fallbackHeader = resolveLinkedRaceHeader(bikeSplitWorkout, sparseResult, isRaceTab = true)
        assertEquals("City Triathlon Heilbronn, Bike Split", fallbackHeader.title)
        assertEquals(BSportType.BIKE.iconResId, fallbackHeader.sportIconResId)
        assertNull(fallbackHeader.sportLabelRes)
        assertEquals("Radeln", fallbackHeader.fallbackSportName)

        // Epics tab ignores RaceResult overrides
        val epicsHeader = resolveLinkedRaceHeader(bikeSplitWorkout, triResult, isRaceTab = false)
        assertEquals("City Triathlon Heilbronn, Bike Split", epicsHeader.title)
        assertEquals(BSportType.BIKE.iconResId, epicsHeader.sportIconResId)
        assertNull(epicsHeader.sportLabelRes)
    }

    @Test
    @Tst("TST-REV-020.1", "TST-REV-026.1")
    fun smartHallOfFameAscent_disciplineBreakdown_sportFilter_andYearGrouping_att10737() {
        val linkedRuns = (1L..5L).map { idx ->
            sampleWorkout(
                id = 600L + idx,
                name = "City HM #$idx",
                race = true,
                distanceM = 21_097.5,
                ascentM = 180L,
                activeTimeSec = 5_400L,
                startTimeS = 1_400_000_000L + idx * 86_400L
            ).copy(localDateTime = LocalDateTime.of(2014, 5, idx.toInt(), 9, 0))
        }
        val standaloneTris = (1L..11L).map { idx ->
            RaceResult(
                id = 700L + idx,
                workoutId = null,
                bSport = RaceSportType.TRIATHLON.storageKey,
                raceDate = if (idx <= 5L) "2014-07-0$idx" else "2013-06-${10 + idx}",
                eventName = "Triathlon #$idx",
                distanceCategory = if (idx <= 6L) {
                    RaceDistanceCategory.CAT_TRI_MIDDLE_70_3
                } else {
                    RaceDistanceCategory.CAT_TRI_OLYMPIC
                },
                officialDistanceM = 113_000.0,
                officialTimeMs = 18_000_000L
            )
        }
        val standaloneMarathons = (1L..8L).map { idx ->
            RaceResult(
                id = 800L + idx,
                workoutId = null,
                bSport = RaceSportType.RUN.storageKey,
                raceDate = "2012-10-0$idx",
                eventName = "Marathon #$idx",
                distanceCategory = RaceDistanceCategory.CAT_MARATHON,
                officialDistanceM = 42_195.0,
                officialTimeMs = 11_400_000L
            )
        }
        val standaloneHms = (1L..11L).map { idx ->
            RaceResult(
                id = 900L + idx,
                workoutId = null,
                bSport = RaceSportType.RUN.storageKey,
                raceDate = "2011-09-${10 + idx}",
                eventName = "Half Marathon #$idx",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_600_000L
            )
        }
        val linkedHmResults = linkedRuns.map { w ->
            RaceResult(
                id = 500L + w.id,
                workoutId = w.id,
                bSport = RaceSportType.RUN.storageKey,
                raceDate = "2014-05-01",
                distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
                officialDistanceM = 21_097.5,
                officialTimeMs = 5_400_000L
            )
        }
        val allResults = linkedHmResults + standaloneTris + standaloneMarathons + standaloneHms
        val allItems = interleaveRaceListItems(linkedRuns, allResults)

        // 35 races where only 5 have elevation (30 standalone) -> misleading Hoch MUST be omitted
        val allStats = calculateRaceListAggregateStats(allItems)
        assertEquals(35, allStats.workoutCount)
        assertEquals(5, allStats.entriesWithAscentCount)
        assertFalse(shouldShowRaceHallOfFameAscent(allStats))

        // Mostly GPS-tracked races -> ascent IS shown
        val gpsOnlyStats = calculateMilestoneAggregateStats(linkedRuns)
        assertTrue(shouldShowRaceHallOfFameAscent(gpsOnlyStats))

        // Populated sports in canonical order (Run, Triathlon — Bike & Other omitted)
        val availableSports = extractAvailableRaceListSports(allItems)
        assertEquals(listOf(RaceSportType.RUN, RaceSportType.TRIATHLON), availableSports)

        // All-sport discipline breakdown: 16x HM, 11x Triathlon, 8x Marathon
        val allBreakdown = calculateRaceDisciplineBreakdown(allItems, activeSportFilter = null)
        assertEquals(listOf(16, 11, 8), allBreakdown.map { it.count })
        assertEquals(
            listOf(
                R.string.race_history_dist_half_marathon,
                R.string.race_history_sport_triathlon,
                R.string.race_history_dist_marathon
            ),
            allBreakdown.map { it.labelRes }
        )

        // Filtering to Triathlon updates items, stats, year dividers, and distance breakdown
        val triItems = filterRaceListItemsBySport(allItems, RaceSportType.TRIATHLON)
        assertEquals(11, triItems.size)
        assertEquals(11, calculateRaceListAggregateStats(triItems).workoutCount)
        val triYears = groupRaceListItemsByYear(triItems)
        assertEquals(listOf(2014, 2013), triYears.map { it.year })
        assertEquals(listOf(5, 6), triYears.map { it.items.size })
        val triBreakdown = calculateRaceDisciplineBreakdown(triItems, activeSportFilter = RaceSportType.TRIATHLON)
        assertEquals(listOf(6, 5), triBreakdown.map { it.count })
        assertEquals(
            listOf(R.string.race_history_dist_tri_middle, R.string.race_history_dist_tri_olympic),
            triBreakdown.map { it.labelRes }
        )
    }
}
