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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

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
}
