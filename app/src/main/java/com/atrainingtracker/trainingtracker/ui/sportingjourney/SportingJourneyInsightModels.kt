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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import com.atrainingtracker.trainingtracker.climbs.ClimbCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Structured official race placement category enabling 9-language localized rendering without
 * hardcoded English tokens (`REQ-SPT-003`, `REQ-SPT-007.1`).
 */
enum class PodiumPlacementKind {
    OVERALL_PODIUM,
    AGE_GROUP_PODIUM,
    OVERALL_TOP_TEN_PERCENT,
    AGE_GROUP_TOP_TEN_PERCENT
}

/**
 * Strongly-typed official race placement badge value (`REQ-SPT-003`, `REQ-SPT-007.1`).
 */
data class PodiumPlacement(
    val kind: PodiumPlacementKind,
    val value: Int
)

/**
 * Official personal record for a standard race distance preset from `RaceResults.official_time_ms`
 * (`REQ-SPT-007.1`, `ATT-9840`). Supports both workout-linked and standalone race results.
 */
data class SportingRacePr(
    val preset: RaceDistancePreset,
    val officialTimeMs: Long,
    val eventName: String,
    val dateFormatted: String,
    val workoutId: Long? = null
)

/**
 * Standout `EPIC = 1` workout highlighted in the Races & Epics Spotlight (`REQ-SPT-007.1`, `ATT-9840`).
 */
data class SportingEpicHighlight(
    val workoutId: Long,
    val name: String,
    val dateFormatted: String,
    val storyCallout: String? = null,
    val distanceKm: Double = 0.0,
    val elevationM: Int = 0,
    val photoFilePath: String? = null
)

/**
 * Aggregated Races & Epics spotlight payload combining official `RaceResults` PRs/podiums
 * and `EPIC = 1` adventures (`REQ-SPT-007.1`, `ATT-9840`).
 */
data class SportingRaceAndEpicSpotlight(
    val racePrs: List<SportingRacePr> = emptyList(),
    val totalRacesCount: Int = 0,
    val podiumCount: Int = 0,
    val bestPlacement: PodiumPlacement? = null,
    val bestPlacementEventName: String? = null,
    val bestPlacementWorkoutId: Long? = null,
    val epicWorkouts: List<SportingEpicHighlight> = emptyList()
) {
    val hasContent: Boolean
        get() = racePrs.isNotEmpty() || podiumCount > 0 || bestPlacement != null || epicWorkouts.isNotEmpty()
}

/**
 * Deterministic calendar consistency streak summary (`REQ-SPT-007.2`, `ATT-9840`).
 */
data class SportingConsistencyStreaks(
    val longestWeekStreak: Int = 0,
    val longestDailyStreak: Int = 0,
    val currentWeekStreak: Int = 0,
    val currentDailyStreak: Int = 0,
    val activeDaysCount: Int = 0,
    val activeWeeksCount: Int = 0
) {
    val hasContent: Boolean
        get() = longestWeekStreak > 0 || longestDailyStreak > 0

    val hasActiveStreak: Boolean
        get() = currentWeekStreak >= 2 || currentDailyStreak >= 2
}

/**
 * #1 equipment companion (bike or running shoe) for the selected horizon and sport (`REQ-SPT-007.3`, `ATT-9840`).
 */
data class SportingGearCompanion(
    val equipmentId: Long,
    val name: String,
    val sportType: String? = null,
    val workoutCount: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val totalActiveHours: Double = 0.0
)

/**
 * Commute & estimated CO₂ avoided summary using a transparent `160 g/km` reference (`REQ-SPT-007.3`, `ATT-9840`).
 */
data class SportingCommuteImpact(
    val commuteCount: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val co2AvoidedKg: Double = 0.0
) {
    val hasContent: Boolean
        get() = commuteCount > 0
}

/**
 * Hardest / longest categorized climb spotlight (`REQ-SPT-007.4`, `ATT-9840`).
 */
data class SportingClimbSpotlight(
    val name: String,
    val category: ClimbCategory,
    val distanceMeters: Double,
    val elevationGainMeters: Double,
    val avgGradePercent: Double,
    val workoutId: Long? = null,
    val workoutName: String? = null
)

/**
 * Categorized climbs (`HC`, `Cat 1–4`) summary (`REQ-SPT-007.4`, `ATT-9840`).
 */
data class SportingClimbsSummary(
    val totalCategorizedClimbs: Int = 0,
    val hcCount: Int = 0,
    val cat1Count: Int = 0,
    val cat2Count: Int = 0,
    val cat3Count: Int = 0,
    val cat4Count: Int = 0,
    val spotlightClimb: SportingClimbSpotlight? = null
) {
    val hasContent: Boolean
        get() = totalCategorizedClimbs > 0
}

/**
 * Single outdoor temperature extreme bound to a specific workout (`REQ-SPT-007.4`, `ATT-9840`).
 */
data class SportingTemperatureExtreme(
    val tempCelsius: Double,
    val workoutId: Long,
    val workoutName: String,
    val dateFormatted: String
)

/**
 * Coldest and hottest plausible outdoor sessions (`-30..55 °C`) from `ExtremumValues` (`REQ-SPT-007.4`, `ATT-9840`).
 */
data class SportingTemperatureExtremes(
    val coldest: SportingTemperatureExtreme? = null,
    val hottest: SportingTemperatureExtreme? = null
) {
    val hasContent: Boolean
        get() = coldest != null || hottest != null
}

/**
 * Valid WGS-84 workout footprint coordinate (Null-Island `(0.0, 0.0)` excluded, `REQ-SPT-007.5`).
 */
data class SportingFootprintPoint(
    val latitude: Double,
    val longitude: Double
)

/**
 * Top *Lieblingsort* spotlight from `KnownLocations` (`REQ-SPT-007.5`, `ATT-9840`).
 */
data class SportingLocationSpotlight(
    val name: String,
    val visitCount: Int,
    val isHome: Boolean = false
)

/**
 * Most-ridden *Lieblingsstrecke* spotlight from `RouteClusters` (`REQ-SPT-007.5`, `ATT-9840`).
 */
data class SportingRouteSpotlight(
    val clusterId: Long,
    val name: String,
    val visitCount: Int,
    val distanceKm: Double,
    val latestWorkoutId: Long? = null
)

/**
 * Logarithmic distance zone relative to the athlete's Home / origin anchor (`REQ-SPT-007.5`, `ATT-10473`).
 */
enum class FootprintDistanceZone {
    HOME_TURF,
    REGION,
    TRAVEL,
    WORLDWIDE
}

/**
 * 8-sector compass direction for flat-map bearing readouts (`REQ-SPT-007.5`, `ATT-10473`).
 */
enum class CompassSector {
    N,
    NE,
    E,
    SE,
    S,
    SW,
    W,
    NW
}

/**
 * Grouping origin of a [SportingFootprintCluster] on the Home-Turf Polar Radar
 * (`REQ-SPT-007.5`, `ATT-10634`):
 * - [ROUTE_CLUSTER]: Workouts explicitly linked to a named *Lieblingsstrecke* (`RouteCluster`).
 * - [UNLINKED]: Unlinked (or orphaned) workouts grouped separately by spatial proximity.
 */
enum class FootprintClusterSource {
    ROUTE_CLUSTER,
    UNLINKED
}

/**
 * Grouped cluster of valid GPS workouts plotted on the Home-Turf Polar Radar
 * (`REQ-SPT-007.5`, `ATT-10473`, `ATT-10558`, `ATT-10634`).
 */
data class SportingFootprintCluster(
    val id: Int,
    val workoutCount: Int,
    val distanceKm: Double,
    val bearingDeg: Double,
    val zone: FootprintDistanceZone,
    val label: String,
    val latestWorkoutId: Long,
    val workoutIds: List<Long> = listOf(latestWorkoutId),
    val routeClusterId: Long? = null
) {
    val isRouteCluster: Boolean
        get() = routeClusterId != null && routeClusterId > 0L

    val source: FootprintClusterSource
        get() = if (isRouteCluster) FootprintClusterSource.ROUTE_CLUSTER else FootprintClusterSource.UNLINKED

    val isMultiWorkout: Boolean
        get() = workoutCount > 1 || workoutIds.size > 1

    val effectiveWorkoutIds: List<Long>
        get() = workoutIds.ifEmpty { listOf(latestWorkoutId) }
}

/**
 * Geographic footprint & Home-Turf Polar Radar spotlight (`REQ-SPT-007.5`, `ATT-9840`, `ATT-10473`, `ATT-10634`).
 */
data class SportingGeographicFootprint(
    val topLocations: List<SportingLocationSpotlight> = emptyList(),
    val favoriteRoute: SportingRouteSpotlight? = null,
    val clusters: List<SportingFootprintCluster> = emptyList(),
    val maxRadiusKm: Double = 0.0,
    val isHomeAnchor: Boolean = false,
    val anchorLabel: String? = null,
    val footprintPoints: List<SportingFootprintPoint> = emptyList(),
    val geographicSpanKm: Double = 0.0
) {
    val hasRadarData: Boolean
        get() = clusters.isNotEmpty()

    val routeClusterCount: Int
        get() = clusters.count { it.isRouteCluster }

    val routeClusterWorkoutCount: Int
        get() = clusters.filter { it.isRouteCluster }.sumOf { it.workoutCount }

    val unlinkedClusterCount: Int
        get() = clusters.count { !it.isRouteCluster }

    val unlinkedWorkoutCount: Int
        get() = clusters.filter { !it.isRouteCluster }.sumOf { it.workoutCount }

    val hasContent: Boolean
        get() = topLocations.isNotEmpty() || favoriteRoute != null || hasRadarData
}

/**
 * Workout photo memory tile metadata for the horizontal photo strip (`REQ-SPT-007.6`, `ATT-9840`).
 */
data class SportingPhotoMemory(
    val photoId: Long,
    val workoutId: Long,
    val filePath: String,
    val workoutName: String,
    val dateFormatted: String,
    val caption: String? = null
)

/**
 * Cross-database personal insights aggregate attached to [SportingJourneyData] (`REQ-SPT-007`, `ATT-9840`).
 */
data class SportingPersonalInsights(
    val racesAndEpics: SportingRaceAndEpicSpotlight? = null,
    val streaks: SportingConsistencyStreaks? = null,
    val gearCompanion: SportingGearCompanion? = null,
    val commuteImpact: SportingCommuteImpact? = null,
    val climbsSummary: SportingClimbsSummary? = null,
    val temperatureExtremes: SportingTemperatureExtremes? = null,
    val geographicFootprint: SportingGeographicFootprint? = null,
    val photoMemories: List<SportingPhotoMemory> = emptyList()
)

/**
 * Ranked official race placement shared by [SportingJourneyBadgeQueries] and
 * [SportingJourneyInsightQueries] (`REQ-SPT-011.1`, `coding_standards.md` §1.1).
 */
internal data class RankedRacePlacement(
    val workoutId: Long?,
    val eventName: String,
    val placement: PodiumPlacement,
    val tier: Int,
    val score: Int
)

/**
 * Returns `true` when [candidate] outranks [current] by placement tier or within-tier score.
 */
internal fun isBetterRacePlacement(
    candidate: RankedRacePlacement,
    current: RankedRacePlacement
): Boolean = candidate.tier < current.tier ||
    (candidate.tier == current.tier && candidate.score < current.score)

private const val RANK_TIER_OVERALL_PODIUM = 0
private const val RANK_TIER_AG_PODIUM = 1
private const val RANK_TIER_TOP_TEN = 2
private const val RANK_PERCENTILE_SCALE = 1000
private const val PLACEMENT_PERCENT_SCALE = 100.0

/**
 * Evaluates the highest qualifying official placement tier (Overall Podium > AG Podium >
 * Overall Top 10% > AG Top 10%) for both workout-linked and standalone `RaceResults` rows
 * (`REQ-SPT-011.1`, `coding_standards.md` §1.1).
 */
internal fun evaluateRacePlacement(
    workoutId: Long?,
    eventName: String,
    placeOverall: Int?,
    totalFinishers: Int?,
    placeAgeGroup: Int?,
    totalAgeGroup: Int?
): RankedRacePlacement? = when {
    SportingJourneyCalculator.isPodiumPlace(placeOverall) -> RankedRacePlacement(
        workoutId, eventName, PodiumPlacement(PodiumPlacementKind.OVERALL_PODIUM, placeOverall!!),
        RANK_TIER_OVERALL_PODIUM, placeOverall
    )
    SportingJourneyCalculator.isPodiumPlace(placeAgeGroup) -> RankedRacePlacement(
        workoutId, eventName, PodiumPlacement(PodiumPlacementKind.AGE_GROUP_PODIUM, placeAgeGroup!!),
        RANK_TIER_AG_PODIUM, placeAgeGroup
    )
    SportingJourneyCalculator.isTopTenPercentPlacement(placeOverall, totalFinishers) -> buildTopTenPlacement(
        workoutId, eventName, PodiumPlacementKind.OVERALL_TOP_TEN_PERCENT, placeOverall!!, totalFinishers!!
    )
    SportingJourneyCalculator.isTopTenPercentPlacement(placeAgeGroup, totalAgeGroup) -> buildTopTenPlacement(
        workoutId, eventName, PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT, placeAgeGroup!!, totalAgeGroup!!
    )
    else -> null
}

private fun buildTopTenPlacement(
    workoutId: Long?,
    eventName: String,
    kind: PodiumPlacementKind,
    place: Int,
    total: Int
): RankedRacePlacement {
    val ratio = place.toDouble() / total.toDouble()
    val pct = ceil(ratio * PLACEMENT_PERCENT_SCALE).toInt().coerceAtLeast(1)
    val scaledScore = ratio * RANK_PERCENTILE_SCALE
    return RankedRacePlacement(
        workoutId = workoutId,
        eventName = eventName,
        placement = PodiumPlacement(kind, pct),
        tier = RANK_TIER_TOP_TEN,
        score = if (scaledScore.isFinite()) scaledScore.roundToInt() else RANK_PERCENTILE_SCALE
    )
}
