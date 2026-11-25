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
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData

/**
 * Primary tabs of the dedicated Races & Epics showcase destination (`REQ-REV-019.1`, `ATT-9023`).
 */
enum class MilestoneTab {
    RACES,
    EPICS
}

/**
 * Sub-view mode for the Races tab (`REQ-REV-019.2`, `REQ-REV-020.1`, `ATT-9023`, `ATT-9027`):
 * - [LIST]: Chronological celebratory list of Race workouts (`ATT-9023`).
 * - [HISTORY]: Multi-season Race History Evaluation with official time/pace & placement trends (`ATT-9027`).
 */
enum class RacesSubView {
    LIST,
    HISTORY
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
 * Immutable UI state for [RacesAndEpicsScreen] (`REQ-REV-019`, `REQ-REV-020`, `ATT-9023`, `ATT-9027`).
 */
@Immutable
data class RacesAndEpicsUiState(
    val raceWorkouts: List<WorkoutData> = emptyList(),
    val epicWorkouts: List<WorkoutData> = emptyList(),
    val raceResults: List<RaceResult> = emptyList(),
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

/**
 * Test tags for the Race History Evaluation sub-view (`REQ-REV-020`, `TST-REV-021`, `ATT-9027`).
 */
object RaceHistoryTestTags {
    const val SUBVIEW_SWITCHER = "race_history_subview_switcher"
    const val SUBVIEW_LIST = "race_history_subview_list"
    const val SUBVIEW_HISTORY = "race_history_subview_history"
    const val CONTENT = "race_history_content"
    const val CAREER_SUMMARY = "race_history_career_summary"
    const val EMPTY_STATE = "race_history_empty_state"
    const val EMPTY_FILTER_STATE = "race_history_empty_filter_state"
    const val PERFORMANCE_CHART_CARD = "race_history_performance_chart_card"
    const val PERFORMANCE_CHART_CANVAS = "race_history_performance_chart_canvas"
    const val PLACEMENT_CHART_CARD = "race_history_placement_chart_card"
    const val PLACEMENT_CHART_CANVAS = "race_history_placement_chart_canvas"
    const val PLACEMENT_MODE_PERCENTILE = "race_history_placement_mode_percentile"
    const val PLACEMENT_MODE_RANK = "race_history_placement_mode_rank"
    const val CUSTOM_DISTANCE_FILTER_ROW = "race_history_custom_distance_filter_row"
    const val CUSTOM_DISTANCE_ALL_CHIP = "race_history_custom_distance_all"
    const val SINGLE_RACE_NOTE = "race_history_single_race_note"
    const val OMITTED_DENOMINATORS_NOTE = "race_history_omitted_denominators_note"
    const val SELECTED_POINT_DETAIL = "race_history_selected_point_detail"

    fun sportChip(sport: String): String = "race_history_sport_$sport"
    fun distanceChip(bucketKey: String): String = "race_history_dist_$bucketKey"
    fun customDistanceChip(key: String): String = "race_history_custom_dist_$key"
    fun entryRow(entryKey: String): String = "race_history_entry_$entryKey"
}
