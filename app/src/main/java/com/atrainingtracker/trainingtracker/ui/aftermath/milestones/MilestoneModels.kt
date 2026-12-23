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

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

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
    val totalActiveTimeSec: Long = 0L,
    val entriesWithAscentCount: Int = 0
)

/**
 * Single discipline count pill displayed in the Races Hall-of-Fame summary (`REQ-REV-019.3.1`,
 * `ATT-10737`), e.g. `11× Triathlon`, `8× Marathon`, `16× Half Marathon`.
 */
@Immutable
data class RaceDisciplineBreakdownItem(
    val key: String,
    @param:StringRes val labelRes: Int,
    val count: Int
)

/**
 * Chronological year group of [RaceListItem] entries rendered under a year divider header in
 * **Races -> List** (`REQ-REV-026.3.1`, `ATT-10737`).
 */
@Immutable
data class RaceYearSection(
    val year: Int?,
    val items: List<RaceListItem>
)

/**
 * Official placement highlights displayed in the Races Hall-of-Fame summary card
 * (`REQ-REV-019.5`, `ATT-9843`).
 */
@Immutable
data class RaceHallOfFameOfficialStats(
    val officialResultsCount: Int = 0,
    val podiumCount: Int = 0,
    val overallPodiums: Int = 0,
    val ageGroupPodiums: Int = 0,
    val topTenPercentCount: Int = 0
) {
    val hasPlacementHighlights: Boolean
        get() = podiumCount > 0 || topTenPercentCount > 0
}

/**
 * Immutable UI state for [RacesAndEpicsScreen] (`REQ-REV-019`, `REQ-REV-020`, `ATT-9023`, `ATT-9027`, `ATT-9843`).
 */
@Immutable
data class RacesAndEpicsUiState(
    val raceWorkouts: List<WorkoutData> = emptyList(),
    val epicWorkouts: List<WorkoutData> = emptyList(),
    val raceResults: List<RaceResult> = emptyList(),
    val raceStats: MilestoneAggregateStats = MilestoneAggregateStats(),
    val raceOfficialStats: RaceHallOfFameOfficialStats = RaceHallOfFameOfficialStats(),
    val epicStats: MilestoneAggregateStats = MilestoneAggregateStats(),
    val workoutPhotos: Map<Long, List<WorkoutPhotoEntry>> = emptyMap(),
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
    var entriesWithAscent = 0
    for (workout in workouts) {
        if (workout.totalDistance.isFinite() && workout.totalDistance > 0.0) {
            distanceSum += workout.totalDistance
        }
        if (workout.ascentMeters > 0L) {
            ascentSum += workout.ascentMeters
            entriesWithAscent += 1
        }
        if (workout.activeTimeSec > 0L) {
            activeTimeSum += workout.activeTimeSec
        }
    }
    return MilestoneAggregateStats(
        workoutCount = workouts.size,
        totalDistanceMeters = distanceSum,
        totalAscentMeters = ascentSum,
        totalActiveTimeSec = activeTimeSum,
        entriesWithAscentCount = entriesWithAscent
    )
}

/**
 * Computes Races Hall-of-Fame aggregate totals combining GPS-tracked [races] and standalone
 * historical [raceResults] (`workoutId == null`) (`REQ-REV-026.3`, `ATT-9866`).
 */
fun calculateRaceMilestoneAggregateStats(
    races: List<WorkoutData>,
    raceResults: List<RaceResult>
): MilestoneAggregateStats {
    val base = calculateMilestoneAggregateStats(races)
    val standalone = raceResults.filter { it.workoutId == null }
    if (standalone.isEmpty()) return base
    var distanceSum = base.totalDistanceMeters
    var activeTimeSum = base.totalActiveTimeSec
    for (result in standalone) {
        val dist = result.officialDistanceM
        if (dist != null && dist.isFinite() && dist > 0.0) {
            distanceSum += dist
        }
        val timeMs = result.officialTimeMs
        if (timeMs != null && timeMs > 0L) {
            activeTimeSum += timeMs / MILESTONE_MILLIS_PER_SECOND
        }
    }
    return base.copy(
        workoutCount = base.workoutCount + standalone.size,
        totalDistanceMeters = distanceSum,
        totalActiveTimeSec = activeTimeSum
    )
}

private const val MILESTONE_MILLIS_PER_SECOND = 1_000L
private const val MILESTONE_PODIUM_MAX_PLACE = 3
private const val MILESTONE_TOP_TEN_PERCENT_THRESHOLD = 0.10
private const val MIN_VALID_RACE_YEAR = 1970

/**
 * Returns `true` when [this] carries at least one official race attribute rendered in the
 * Races showcase card's Official Result Strip (`REQ-REV-019.5`, `ATT-9843`).
 */
fun RaceResult.hasShowcaseDisplayableResult(): Boolean {
    val hasPreset = RaceDistancePreset.fromCategoryKey(distanceCategory)
        ?.takeIf { it != RaceDistancePreset.PRESET_CUSTOM } != null
    val hasDistance = officialDistanceM != null && officialDistanceM.isFinite() && officialDistanceM > 0.0
    val hasTime = officialTimeMs != null && officialTimeMs > 0L
    val hasPlacements = (placeOverall != null && placeOverall > 0) ||
        (placeAgeGroup != null && placeAgeGroup > 0) ||
        (placeGender != null && placeGender > 0)
    val hasBib = !bibNumber.isNullOrBlank()
    return hasPreset || hasDistance || hasTime || hasPlacements || hasBib || hasAnyTriathlonSplit()
}

/**
 * Computes official podium and top-10% highlights across active [races] linked to [raceResults]
 * for the Races Hall-of-Fame card (`REQ-REV-019.5`, `ATT-9843`).
 *
 * A race finishing on both the overall and age-group podium counts once toward
 * [RaceHallOfFameOfficialStats.podiumCount] while still recording separate
 * [RaceHallOfFameOfficialStats.overallPodiums] and [RaceHallOfFameOfficialStats.ageGroupPodiums] totals.
 */
fun calculateRaceHallOfFameOfficialStats(
    races: List<WorkoutData>,
    raceResults: List<RaceResult>
): RaceHallOfFameOfficialStats {
    if (raceResults.isEmpty()) return RaceHallOfFameOfficialStats()
    val activeRaceIds = races.mapTo(HashSet()) { it.id }
    val activeResults = collectUniqueActiveRaceResults(activeRaceIds, raceResults)
    val overallPodiums = activeResults.count { isPodiumPlace(it.placeOverall) }
    val ageGroupPodiums = activeResults.count { isPodiumPlace(it.placeAgeGroup) }
    val podiumRaces = activeResults.count { isPodiumPlace(it.placeOverall) || isPodiumPlace(it.placeAgeGroup) }
    val topTenPercentRaces = activeResults.count { result ->
        isTopTenPercentPlacement(result.placeOverall, result.totalFinishers) ||
            isTopTenPercentPlacement(result.placeAgeGroup, result.totalAgeGroupFinishers)
    }
    return RaceHallOfFameOfficialStats(
        officialResultsCount = activeResults.size,
        podiumCount = podiumRaces,
        overallPodiums = overallPodiums,
        ageGroupPodiums = ageGroupPodiums,
        topTenPercentCount = topTenPercentRaces
    )
}

private fun collectUniqueActiveRaceResults(
    activeRaceIds: Set<Long>,
    raceResults: List<RaceResult>
): List<RaceResult> {
    val seenWorkoutIds = HashSet<Long>()
    val seenStandaloneIds = HashSet<Long>()
    return raceResults.filter { result ->
        if (!result.hasShowcaseDisplayableResult()) return@filter false
        val wid = result.workoutId
        if (wid != null) {
            wid in activeRaceIds && seenWorkoutIds.add(wid)
        } else {
            if (result.id > 0L) seenStandaloneIds.add(result.id) else true
        }
    }
}

private fun isPodiumPlace(place: Int?): Boolean =
    place != null && place in 1..MILESTONE_PODIUM_MAX_PLACE

private fun isTopTenPercentPlacement(place: Int?, totalFinishers: Int?): Boolean =
    place != null &&
        totalFinishers != null &&
        place >= 1 &&
        totalFinishers >= place &&
        (place.toDouble() / totalFinishers.toDouble()) <= MILESTONE_TOP_TEN_PERCENT_THRESHOLD

/**
 * Locale-aware grouped integer formatter for finisher counts (e.g. `1,240` in `en`, `1.240` in `de`).
 */
fun formatMilestoneInteger(value: Int, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(value)

/**
 * Returns `true` when the Races Hall-of-Fame card should show cumulative Ascent (`Hoch`)
 * (`REQ-REV-019.3.1`, `ATT-10737`).
 *
 * Omits misleading near-zero totals when `totalAscentMeters <= 0` or fewer than half of the active
 * races carry recorded elevation gain (e.g. 30/35 standalone historical entries with `0 m` ascent).
 */
fun shouldShowRaceHallOfFameAscent(stats: MilestoneAggregateStats): Boolean =
    stats.totalAscentMeters > 0L &&
        stats.workoutCount > 0 &&
        stats.entriesWithAscentCount * 2 >= stats.workoutCount

/**
 * Resolves the canonical [RaceSportType] for a [RaceListItem] (honoring linked `RaceResult.bSport`
 * such as `"TRIATHLON"` over raw GPS `BSportType`).
 */
fun RaceListItem.resolvedSportType(): RaceSportType = when (this) {
    is RaceListItem.StandaloneRace -> sportType
    is RaceListItem.LinkedWorkout -> {
        val raw = raceResult?.bSport?.trim()?.takeIf { it.isNotEmpty() }
        if (raw != null) {
            RaceSportType.fromStorageKey(raw, fallback = workout.bSportType)
        } else {
            RaceSportType.fromBSportType(workout.bSportType)
        }
    }
}

/**
 * Resolves the calendar year for a [RaceListItem] for chronological year section headers
 * (`REQ-REV-026.3.1`, `ATT-10737`).
 */
fun RaceListItem.resolvedYear(zoneId: ZoneId = ZoneId.systemDefault()): Int? = when (this) {
    is RaceListItem.LinkedWorkout -> {
        val localYear = workout.localDateTime.year
        when {
            localYear > MIN_VALID_RACE_YEAR -> localYear
            workout.startTimeS > 0L -> Instant.ofEpochSecond(workout.startTimeS).atZone(zoneId).year
            else -> null
        }
    }
    is RaceListItem.StandaloneRace -> {
        parseManualRaceLocalDate(raceResult.raceDate)?.year
            ?: if (sortEpochSec > 0L) Instant.ofEpochSecond(sortEpochSec).atZone(zoneId).year else null
    }
}

/**
 * Extracts populated [RaceSportType] values present in [items] in canonical order
 * (`[Run, Bike, Triathlon, Other]` with `Other` far right per `Design Guidelines §1.2`).
 */
fun extractAvailableRaceListSports(items: List<RaceListItem>): List<RaceSportType> {
    if (items.isEmpty()) return emptyList()
    val present = items.mapTo(HashSet()) { it.resolvedSportType() }
    return RaceSportType.CANONICAL_ORDER.filter { it in present }
}

/**
 * Filters [items] strictly to [selectedSport], or returns [items] unmodified when `null` (`All`).
 */
fun filterRaceListItemsBySport(
    items: List<RaceListItem>,
    selectedSport: RaceSportType?
): List<RaceListItem> = if (selectedSport == null) {
    items
} else {
    items.filter { it.resolvedSportType() == selectedSport }
}

/**
 * Groups already reverse-chronologically ordered [items] into [RaceYearSection] buckets sorted
 * newest-year-first (`2014`, `2013`, …; unparseable dates last).
 */
fun groupRaceListItemsByYear(
    items: List<RaceListItem>,
    zoneId: ZoneId = ZoneId.systemDefault()
): List<RaceYearSection> {
    if (items.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<Int?, MutableList<RaceListItem>>()
    for (item in items) {
        grouped.getOrPut(item.resolvedYear(zoneId)) { mutableListOf() }.add(item)
    }
    return grouped.entries
        .sortedWith(compareByDescending<Map.Entry<Int?, MutableList<RaceListItem>>> { it.key ?: Int.MIN_VALUE })
        .map { (year, sectionItems) -> RaceYearSection(year = year, items = sectionItems) }
}

private data class RaceListItemMetricSample(
    val distanceMeters: Double,
    val ascentMeters: Long,
    val activeTimeSec: Long,
    val hasAscent: Boolean
)

private fun extractRaceListItemMetrics(item: RaceListItem): RaceListItemMetricSample = when (item) {
    is RaceListItem.LinkedWorkout -> {
        val dist = item.workout.totalDistance.takeIf { it.isFinite() && it > 0.0 }
            ?: item.raceResult?.officialDistanceM?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        val ascent = item.workout.ascentMeters.coerceAtLeast(0L)
        val sec = item.workout.activeTimeSec.takeIf { it > 0L }
            ?: item.raceResult?.officialTimeMs?.takeIf { it > 0L }?.div(MILESTONE_MILLIS_PER_SECOND)
            ?: 0L
        RaceListItemMetricSample(dist, ascent, sec, ascent > 0L)
    }
    is RaceListItem.StandaloneRace -> {
        val dist = item.raceResult.officialDistanceM?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val sec = item.raceResult.officialTimeMs?.takeIf { it > 0L }?.div(MILESTONE_MILLIS_PER_SECOND) ?: 0L
        RaceListItemMetricSample(dist, 0L, sec, false)
    }
}

/**
 * Computes Hall-of-Fame aggregate totals strictly over a (possibly sport-filtered) list of
 * [RaceListItem] entries (`REQ-REV-019.3.1`, `REQ-REV-026.3.1`, `ATT-10737`).
 */
fun calculateRaceListAggregateStats(items: List<RaceListItem>): MilestoneAggregateStats {
    if (items.isEmpty()) return MilestoneAggregateStats()
    var distanceSum = 0.0
    var ascentSum = 0L
    var activeTimeSum = 0L
    var entriesWithAscent = 0
    for (item in items) {
        val sample = extractRaceListItemMetrics(item)
        distanceSum += sample.distanceMeters
        ascentSum += sample.ascentMeters
        activeTimeSum += sample.activeTimeSec
        if (sample.hasAscent) entriesWithAscent += 1
    }
    return MilestoneAggregateStats(
        workoutCount = items.size,
        totalDistanceMeters = distanceSum,
        totalAscentMeters = ascentSum,
        totalActiveTimeSec = activeTimeSum,
        entriesWithAscentCount = entriesWithAscent
    )
}

/**
 * Computes official podium and top-10% highlights strictly over [items] so Hall-of-Fame highlights
 * stay synchronized with the active **Races -> List** sport filter (`ATT-10737`).
 */
fun calculateRaceListOfficialStats(items: List<RaceListItem>): RaceHallOfFameOfficialStats {
    if (items.isEmpty()) return RaceHallOfFameOfficialStats()
    val races = items.mapNotNull { (it as? RaceListItem.LinkedWorkout)?.workout }
    val results = items.mapNotNull { item ->
        when (item) {
            is RaceListItem.LinkedWorkout -> item.raceResult
            is RaceListItem.StandaloneRace -> item.raceResult
        }
    }
    return calculateRaceHallOfFameOfficialStats(races, results)
}

private const val MAX_HOF_DISCIPLINE_CHIPS = 5

/**
 * Computes compact discipline/distance breakdown counts for the Races Hall-of-Fame card
 * (e.g. `11× Triathlon · 8× Marathon · 16× Half Marathon` when viewing All, or distance breakdown
 * within a single active sport filter) (`REQ-REV-019.3.1`, `ATT-10737`).
 */
fun calculateRaceDisciplineBreakdown(
    items: List<RaceListItem>,
    activeSportFilter: RaceSportType? = null,
    maxChips: Int = MAX_HOF_DISCIPLINE_CHIPS
): List<RaceDisciplineBreakdownItem> {
    if (items.isEmpty() || maxChips <= 0) return emptyList()
    val distinctSports = items.mapTo(HashSet()) { it.resolvedSportType() }
    val breakDownByDistance = activeSportFilter != null || distinctSports.size == 1
    val counts = LinkedHashMap<String, Pair<Int, Int>>() // key -> (labelRes, count)
    for (item in items) {
        val (key, labelRes) = resolveDisciplineBucket(item, breakDownByDistance)
        val prev = counts[key]
        counts[key] = labelRes to ((prev?.second ?: 0) + 1)
    }
    return counts.entries
        .map { (key, pair) -> RaceDisciplineBreakdownItem(key = key, labelRes = pair.first, count = pair.second) }
        .sortedWith(compareByDescending<RaceDisciplineBreakdownItem> { it.count }.thenBy { it.key })
        .take(maxChips)
}

private fun resolveDisciplineBucket(
    item: RaceListItem,
    breakDownByDistance: Boolean
): Pair<String, Int> {
    val sport = item.resolvedSportType()
    val result = when (item) {
        is RaceListItem.LinkedWorkout -> item.raceResult
        is RaceListItem.StandaloneRace -> item.raceResult
    }
    val distanceBucket = result?.let {
        RaceHistoryEvaluator.resolveDistanceBucket(it.distanceCategory, it.officialDistanceM, sport)
    }
    if (!breakDownByDistance) {
        return when (sport) {
            RaceSportType.TRIATHLON -> "triathlon" to R.string.race_history_sport_triathlon
            RaceSportType.BIKE -> "bike" to R.string.race_history_sport_bike
            RaceSportType.OTHER -> "other" to R.string.race_history_sport_other
            RaceSportType.RUN -> resolveRunCategoryChip(distanceBucket)
        }
    }
    return resolveDistanceCategoryChip(distanceBucket, sport)
}

private fun resolveRunCategoryChip(bucket: RaceDistanceBucket?): Pair<String, Int> = when (bucket) {
    RaceDistanceBucket.CAT_MARATHON -> "run_marathon" to R.string.race_history_dist_marathon
    RaceDistanceBucket.CAT_HALF_MARATHON -> "run_hm" to R.string.race_history_dist_half_marathon
    RaceDistanceBucket.CAT_10K -> "run_10k" to R.string.race_history_dist_10k
    RaceDistanceBucket.CAT_5K -> "run_5k" to R.string.race_history_dist_5k
    else -> "run" to R.string.race_history_sport_run
}

private fun resolveDistanceCategoryChip(
    bucket: RaceDistanceBucket?,
    sport: RaceSportType
): Pair<String, Int> = when (bucket) {
    RaceDistanceBucket.CAT_5K -> "5k" to R.string.race_history_dist_5k
    RaceDistanceBucket.CAT_10K -> "10k" to R.string.race_history_dist_10k
    RaceDistanceBucket.CAT_HALF_MARATHON -> "hm" to R.string.race_history_dist_half_marathon
    RaceDistanceBucket.CAT_MARATHON -> "marathon" to R.string.race_history_dist_marathon
    RaceDistanceBucket.CAT_40K_TT -> "40k_tt" to R.string.race_history_dist_40k_tt
    RaceDistanceBucket.CAT_100K -> "100k" to R.string.race_history_dist_100k
    RaceDistanceBucket.CAT_150K -> "150k" to R.string.race_history_dist_150k
    RaceDistanceBucket.CAT_200K -> "200k" to R.string.race_history_dist_200k
    RaceDistanceBucket.CAT_TRI_SPRINT -> "tri_sprint" to R.string.race_history_dist_tri_sprint
    RaceDistanceBucket.CAT_TRI_OLYMPIC -> "tri_olympic" to R.string.race_history_dist_tri_olympic
    RaceDistanceBucket.CAT_TRI_MIDDLE_70_3 -> "tri_middle" to R.string.race_history_dist_tri_middle
    RaceDistanceBucket.CAT_TRI_FULL -> "tri_full" to R.string.race_history_dist_tri_full
    RaceDistanceBucket.CAT_CUSTOM -> "custom" to R.string.race_history_dist_custom
    null -> sport.storageKey.lowercase(Locale.US) to sport.labelRes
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
 * Test tags for [RacesAndEpicsScreen] and [MilestoneShowcaseComponents] (`TST-REV-020`, `ATT-9023`, `ATT-9843`).
 */
object MilestoneTestTags {
    const val SCREEN = "races_epics_screen"
    const val COLLAPSING_HEADER = "races_epics_collapsing_header"
    const val HEADER_TITLE_ROW = "races_epics_header_title_row"
    const val TAB_RACES = "races_epics_tab_races"
    const val TAB_EPICS = "races_epics_tab_epics"
    const val RACES_LIST = "races_epics_races_list"
    const val EPICS_LIST = "races_epics_epics_list"
    const val RACES_HALL_OF_FAME = "races_epics_races_hall_of_fame"
    const val RACES_HALL_OF_FAME_ASCENT = "races_epics_hof_ascent"
    const val RACES_HALL_OF_FAME_DISCIPLINE_CHIPS = "races_epics_hof_discipline_chips"
    const val RACES_HALL_OF_FAME_OFFICIAL_HIGHLIGHTS = "races_epics_hof_official_highlights"
    const val RACES_HALL_OF_FAME_PODIUMS = "races_epics_hof_podiums"
    const val RACES_HALL_OF_FAME_TOP_TEN = "races_epics_hof_top_ten"
    const val RACES_LIST_SPORT_FILTER_ROW = "races_epics_list_sport_filter_row"
    const val RACES_LIST_SPORT_FILTER_ALL = "races_epics_list_sport_filter_all"
    const val EPICS_HALL_OF_FAME = "races_epics_epics_hall_of_fame"
    const val RACES_EXTENSION_SLOT = "races_epics_races_extension_slot"
    const val EMPTY_RACES = "races_epics_empty_races"
    const val EMPTY_EPICS = "races_epics_empty_epics"
    const val WORKOUT_NOTES = "races_epics_workout_notes"
    const val WORKOUT_MAP_PREVIEW = "races_epics_workout_map_preview"

    fun workoutCard(workoutId: Long): String = "races_epics_card_$workoutId"
    fun distinctionBadge(workoutId: Long, isRace: Boolean): String =
        "races_epics_distinction_${workoutId}_${if (isRace) "race" else "epic"}"
    fun listSportFilterChip(sport: RaceSportType): String = "races_epics_list_sport_filter_${sport.storageKey}"
    fun yearHeader(year: Int?): String = "races_epics_year_header_${year ?: "unknown"}"
    fun disciplineChip(key: String): String = "races_epics_hof_discipline_$key"
    fun officialResultStrip(workoutId: Long): String = "races_epics_official_result_$workoutId"
    fun officialDistanceBadge(workoutId: Long): String = "races_epics_official_distance_$workoutId"
    fun officialTime(workoutId: Long): String = "races_epics_official_time_$workoutId"
    fun overallPlacementBadge(workoutId: Long): String = "races_epics_overall_place_$workoutId"
    fun ageGroupPlacementBadge(workoutId: Long): String = "races_epics_ag_place_$workoutId"
    fun genderPlacementBadge(workoutId: Long): String = "races_epics_gender_place_$workoutId"
    fun bibBadge(workoutId: Long): String = "races_epics_bib_$workoutId"
    fun photoStrip(workoutId: Long): String = "races_epics_photo_strip_$workoutId"
    fun photoThumbnail(workoutId: Long, index: Int): String = "races_epics_photo_${workoutId}_$index"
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
    const val CAREER_OVERALL_PODIUMS = "race_history_career_overall_podiums"
    const val CAREER_AG_PODIUMS = "race_history_career_ag_podiums"
    const val CAREER_BEST_FINISH = "race_history_career_best_finish"
    const val CAREER_BEST_AG = "race_history_career_best_ag"
    const val CAREER_SEASONS = "race_history_career_seasons"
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
    const val SELECTED_POINT_SPLITS = "race_history_selected_point_splits"
    const val TRIATHLON_DISCIPLINE_ROW = "race_history_triathlon_discipline_row"
    const val TRIATHLON_SPLIT_EMPTY_HINT = "race_history_triathlon_split_empty_hint"

    fun sportChip(sport: String): String = "race_history_sport_$sport"
    fun distanceChip(bucketKey: String): String = "race_history_dist_$bucketKey"
    fun customDistanceChip(key: String): String = "race_history_custom_dist_$key"
    fun triathlonDisciplineChip(disciplineKey: String): String = "race_history_tri_discipline_$disciplineKey"
    fun entryRow(entryKey: String): String = "race_history_entry_$entryKey"
}
