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

/**
 * Filter horizon for the retrospective discovery engine (REQ-SPT-002).
 */
sealed interface SportingHorizon {
    val key: String
    val label: String

    data object AllTime : SportingHorizon {
        override val key: String = "ALL_TIME"
        override val label: String = "All-Time"
    }

    data class Year(val year: Int) : SportingHorizon {
        override val key: String = year.toString()
        override val label: String = year.toString()
    }
}

/**
 * Sport filter selection (REQ-SPT-002).
 */
enum class SportingSportFilter {
    ALL,
    CYCLING,
    RUNNING
}

/**
 * Aggregated hero totals and planetary equivalents (REQ-SPT-002, Pillar 1).
 */
data class SportingHeroTotals(
    val totalDistanceKm: Double = 0.0,
    val equatorPercentage: Double = 0.0,
    val totalWorkouts: Int = 0,
    val totalActiveHours: Double = 0.0,
    val nonstopDays: Double = 0.0,
    val totalElevationM: Int = 0,
    val everestMultiplier: Double = 0.0,
    val favoriteRoutesCount: Int = 0
)

/**
 * Biological and mechanical Hidden Gems discovered from SQLite telemetry (REQ-SPT-003, Pillar 2).
 */
data class SportingHiddenGems(
    val pedalRevolutions: Long = 0L,
    val cadenceTrackedRidesCount: Int = 0,
    val estimatedHeartbeats: Long = 0L,
    val hrTrackedWorkoutsCount: Int = 0,
    val mechanicalKwh: Double = 0.0,
    val mechanicalKj: Double = 0.0,
    val powerTrackedWorkoutsCount: Int = 0,
    val ebikeKmEquivalent: Double = 0.0,
    val espressosEquivalent: Int = 0,
    val phoneChargesEquivalent: Int = 0,
    val mostActiveHourStart: Int? = null,
    val mostActiveDayOfWeek: Int? = null,
    val ritualWorkoutsCount: Int = 0,
    val explorerWorkoutsCount: Int = 0,
    val ritualPercentage: Int = 0,
    val recurringRoutesCount: Int = 0
)

/**
 * Milestone entry celebrating single workout highlights (REQ-SPT-003, Pillar 3).
 */
data class SportingMilestone(
    val id: String,
    val emoji: String,
    val title: String,
    val subtitle: String,
    val value: String,
    val workoutId: Long? = null
)

/**
 * Canonical strongly-typed trophy identifier preventing brittle string-ID icon mismatches
 * (`REQ-SPT-003`, `REQ-SPT-005.2`, `ATT-9841`).
 */
enum class SportingBadgeType(val id: String) {
    CENTURY_RIDER("century_rider"),
    EVEREST_CLUB("everest_club"),
    DAWN_PATROL("dawn_patrol"),
    MILLION_CRANKS("million_cranks"),
    PIONEER_ATHLETE("pioneer_athlete"),
    LOCAL_LEGEND("local_legend"),
    HUMAN_POWER_PLANT("human_power_plant"),
    HALF_WAY_WORLD("half_way_world"),
    HALF_MARATHON_FINISHER("half_marathon_finisher"),
    MARATHON_FINISHER("marathon_finisher"),
    CONSISTENCY_STREAK("consistency_streak"),
    RACE_COMPETITOR("race_competitor"),
    PODIUM_TOP_TEN("podium_top_ten"),
    EPIC_ADVENTURER("epic_adventurer");

    companion object {
        /**
         * Resolves a canonical or legacy trophy [id] string to its [SportingBadgeType].
         */
        fun fromId(id: String): SportingBadgeType? = when (id) {
            "human_powerplant" -> HUMAN_POWER_PLANT
            "halfway_world" -> HALF_WAY_WORLD
            else -> entries.firstOrNull { it.id == id }
        }
    }
}

/**
 * Unlocked or lock-progress achievement trophy with optional progressive multi-tier levels
 * (`REQ-SPT-003`, `REQ-SPT-005`, `ATT-9841`, `ATT-10017`).
 */
data class SportingAchievement(
    val id: String,
    val emoji: String,
    val name: String,
    val subtitle: String,
    val isUnlocked: Boolean,
    val storyTitle: String,
    val storyText: String,
    val workoutId: Long? = null,
    val badgeType: SportingBadgeType = SportingBadgeType.fromId(id) ?: SportingBadgeType.PIONEER_ATHLETE,
    val progressFraction: Float = if (isUnlocked) 1f else 0f,
    val progressLabel: String = "",
    val tierLevel: Int = if (isUnlocked) 1 else 0,
    val maxTierLevel: Int = 1,
    val tierBadgeLabel: String = "",
    val nextTierTitle: String = "",
    val nextTierProgressFraction: Float = if (isUnlocked) 1f else progressFraction,
    val nextTierProgressLabel: String = "",
    val isMaxTier: Boolean = isUnlocked && tierLevel >= maxTierLevel
)

/**
 * Deterministic Athlete Archetype identifier derived from real offline telemetry ratios
 * (REQ-SPT-002, REQ-SPT-005, ATT-9835).
 */
enum class AthleteArchetypeId {
    DAWN_CLIMBER,
    WATT_ENGINE,
    ALL_WEATHER_EXPLORER,
    RITUAL_CENTURION,
    ENDURANCE_VOYAGER
}

/**
 * Concrete numeric telemetry inputs evaluated by [SportingJourneyCalculator.deriveAthleteArchetype].
 */
data class AthleteArchetypeInput(
    val totalWorkouts: Int,
    val totalDistanceKm: Double,
    val totalElevationM: Int,
    val earlyMorningWorkoutsCount: Int,
    val winterWorkoutsCount: Int,
    val ritualPercentage: Int,
    val longestWorkoutKm: Double,
    val mechanicalKwh: Double,
    val powerTrackedWorkoutsCount: Int
)

/**
 * Raw numeric evidence ratios supporting an [AthleteArchetype], formatted in the UI using the
 * active locale and Metric/Imperial unit preference.
 */
data class AthleteArchetypeEvidence(
    val earlyMorningPct: Int,
    val elevationMetersPerKm: Double,
    val explorerPct: Int,
    val winterPct: Int,
    val ritualPct: Int,
    val longestWorkoutKm: Double,
    val mechanicalKwh: Double,
    val powerTrackedWorkoutsCount: Int,
    val totalWorkouts: Int,
    val totalDistanceKm: Double
)

/**
 * Deterministic Athlete Archetype paired with the measured telemetry ratios that earned it.
 */
data class AthleteArchetype(
    val id: AthleteArchetypeId,
    val evidence: AthleteArchetypeEvidence
)

/**
 * Complete immutable aggregate state passed to [SportingJourneyScreen] (REQ-SPT-001..005).
 */
data class SportingJourneyData(
    val horizon: SportingHorizon = SportingHorizon.AllTime,
    val sportFilter: SportingSportFilter = SportingSportFilter.ALL,
    val availableYears: List<Int> = emptyList(),
    val heroTotals: SportingHeroTotals = SportingHeroTotals(),
    val athleteArchetype: AthleteArchetype? = null,
    val hiddenGems: SportingHiddenGems = SportingHiddenGems(),
    val milestones: List<SportingMilestone> = emptyList(),
    val achievements: List<SportingAchievement> = emptyList(),
    val firstWorkoutDateFormatted: String? = null,
    val daysSinceFirstWorkout: Long = 0L,
    val athleteName: String? = null,
    val monthlyDistanceKm: List<Double> = emptyList(),
    val visualCharts: SportingVisualChartsData = SportingVisualChartsData(),
    val personalInsights: SportingPersonalInsights = SportingPersonalInsights(),
    val sensorTelemetry: SportingSensorTelemetry = SportingSensorTelemetry(),
    val physiologyEvolution: SportingPhysiologyEvolution = SportingPhysiologyEvolution(),
    val isLoading: Boolean = false
)
