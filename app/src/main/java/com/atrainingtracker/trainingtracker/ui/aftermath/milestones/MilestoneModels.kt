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

import androidx.compose.runtime.Immutable
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData

/**
 * Primary tabs of the dedicated Races & Epics showcase destination (`REQ-REV-019.1`, `ATT-9023`).
 */
enum class MilestoneTab {
    RACES,
    EPICS
}

/**
 * Extensible sub-view mode for the Races tab so future Race History Evaluation (`ATT-9027`)
 * plugs directly into the Races tab without refactoring top-level navigation (`REQ-REV-019.2`).
 */
enum class RacesSubView {
    LIST
}

/**
 * Aggregate Hall-of-Fame totals for a milestone workout category (`REQ-REV-019.3`, `ATT-9023`).
 */
@Immutable
data class MilestoneAggregateStats(
    val workoutCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val totalAscentMeters: Long = 0L,
    val totalActiveTimeSec: Long = 0L
)

/**
 * Immutable UI state for [RacesAndEpicsScreen] (`REQ-REV-019`, `ATT-9023`).
 */
@Immutable
data class RacesAndEpicsUiState(
    val raceWorkouts: List<WorkoutData> = emptyList(),
    val epicWorkouts: List<WorkoutData> = emptyList(),
    val raceStats: MilestoneAggregateStats = MilestoneAggregateStats(),
    val epicStats: MilestoneAggregateStats = MilestoneAggregateStats(),
    val isLoading: Boolean = false
)

/**
 * Filters workouts strictly flagged as `race == true` in reverse-chronological order (`REQ-REV-019.1`).
 * Workouts flagged as both `race` and `epic` are retained here as well as in [filterEpicWorkouts];
 * routine commutes and indoor sessions without `race == true` are strictly excluded.
 */
fun filterRaceWorkouts(workouts: List<WorkoutData>): List<WorkoutData> =
    workouts
        .filter { it.race }
        .sortedByDescending { it.startTimeS }

/**
 * Filters workouts strictly flagged as `epic == true` in reverse-chronological order (`REQ-REV-019.1`).
 * Workouts flagged as both `race` and `epic` are retained here as well as in [filterRaceWorkouts];
 * routine commutes and indoor sessions without `epic == true` are strictly excluded.
 */
fun filterEpicWorkouts(workouts: List<WorkoutData>): List<WorkoutData> =
    workouts
        .filter { it.epic }
        .sortedByDescending { it.startTimeS }

/**
 * Computes Hall-of-Fame aggregate totals for [workouts], sanitizing non-finite or negative values
 * (`REQ-REV-019.3`, `ATT-9023`).
 */
fun calculateMilestoneAggregateStats(workouts: List<WorkoutData>): MilestoneAggregateStats {
    if (workouts.isEmpty()) return MilestoneAggregateStats()
    var distanceSum = 0.0
    var ascentSum = 0L
    var activeTimeSum = 0L
    for (workout in workouts) {
        if (workout.totalDistance.isFinite() && workout.totalDistance > 0.0) {
            distanceSum += workout.totalDistance
        }
        if (workout.ascentMeters > 0L) {
            ascentSum += workout.ascentMeters
        }
        if (workout.activeTimeSec > 0L) {
            activeTimeSum += workout.activeTimeSec
        }
    }
    return MilestoneAggregateStats(
        workoutCount = workouts.size,
        totalDistanceMeters = distanceSum,
        totalAscentMeters = ascentSum,
        totalActiveTimeSec = activeTimeSum
    )
}

/**
 * Resolves the primary story/notes snippet to highlight on a milestone workout card.
 * Prefers [WorkoutData.description] and falls back to [WorkoutData.goal] when description is blank.
 */
fun resolveMilestoneStoryText(workout: WorkoutData): String? {
    val description = workout.description?.trim().takeUnless { it.isNullOrEmpty() }
    if (description != null) return description
    return workout.goal?.trim().takeUnless { it.isNullOrEmpty() }
}

/**
 * Test tags for [RacesAndEpicsScreen] and [MilestoneShowcaseComponents] (`TST-REV-020`, `ATT-9023`).
 */
object MilestoneTestTags {
    const val SCREEN = "races_epics_screen"
    const val TAB_RACES = "races_epics_tab_races"
    const val TAB_EPICS = "races_epics_tab_epics"
    const val RACES_HALL_OF_FAME = "races_epics_races_hall_of_fame"
    const val EPICS_HALL_OF_FAME = "races_epics_epics_hall_of_fame"
    const val RACES_EXTENSION_SLOT = "races_epics_races_extension_slot"
    const val EMPTY_RACES = "races_epics_empty_races"
    const val EMPTY_EPICS = "races_epics_empty_epics"
    const val WORKOUT_NOTES = "races_epics_workout_notes"
    const val WORKOUT_MAP_PREVIEW = "races_epics_workout_map_preview"

    fun workoutCard(workoutId: Long): String = "races_epics_card_$workoutId"
}
