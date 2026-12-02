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

import android.content.Context
import com.atrainingtracker.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_LOCKED_PERCENT = 99
private const val MIN_REMAINING_KM = 0.1
private const val MIN_REMAINING_KWH = 0.1

/**
 * Aggregated inputs required to build the sport-adaptive and Race/Epic trophy catalog
 * (`REQ-SPT-003`, `REQ-SPT-005.5`, `ATT-9841`).
 */
internal data class BadgeEvaluationInput(
    val sportFilter: SportingSportFilter,
    val totalDistanceKm: Double,
    val totalElevationM: Int,
    val everestMultiplier: Double,
    val earlyMorningStarts: Int,
    val totalRevolutions: Long,
    val daysSinceFirst: Long,
    val recurringRoutesCount: Int,
    val ritualCount: Int,
    val mechanicalKwh: Double,
    val totalMechanicalKj: Double,
    val bikeStats: BikeBadgeStats,
    val runStats: RunBadgeStats,
    val longestStreakWeeks: Int,
    val raceStats: RaceBadgeStats,
    val epicStats: EpicBadgeStats,
    val isImperial: Boolean,
    val locale: Locale
)

/**
 * Evaluates sport-adaptive, consistency, and Races & Epics trophies with normalized progress
 * fractions and unit/locale-aware remaining-delta captions (`REQ-SPT-003`, `ATT-9841`).
 */
internal object SportingJourneyBadgeCatalog {

    fun buildAchievements(context: Context, input: BadgeEvaluationInput): List<SportingAchievement> {
        val list = mutableListOf<SportingAchievement>()
        val isRunning = input.sportFilter == SportingSportFilter.RUNNING
        val isCycling = input.sportFilter == SportingSportFilter.CYCLING
        val includeCycling = isCycling ||
            (input.sportFilter == SportingSportFilter.ALL &&
                (input.bikeStats.bikeWorkoutsCount > 0 || input.runStats.runWorkoutsCount == 0))
        val includeRunning = isRunning ||
            (input.sportFilter == SportingSportFilter.ALL && input.runStats.runWorkoutsCount > 0)

        if (includeCycling) {
            list.add(buildCenturyRider(context, input))
        }
        if (includeRunning) {
            list.add(buildHalfMarathon(context, input))
            list.add(buildMarathon(context, input))
        }
        list.add(buildEverestClub(context, input))
        list.add(buildConsistencyStreak(context, input))
        list.add(buildRaceCompetitor(context, input))
        list.add(buildPodiumTopTen(context, input))
        list.add(buildEpicAdventurer(context, input))
        if (includeCycling) {
            list.add(buildMillionCranks(context, input))
            list.add(buildHumanPowerPlant(context, input))
        }
        list.add(buildDawnPatrol(context, input))
        list.add(buildLocalLegend(context, input))
        list.add(buildPioneerAthlete(context, input))
        list.add(buildHalfWayWorld(context, input))
        return list
    }

    private fun buildCenturyRider(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val thresholdKm = SportingJourneyCalculator.CENTURY_RIDER_KM
        val longestBikeKm = input.bikeStats.longestBikeKm
        val unlocked = longestBikeKm >= thresholdKm
        val fraction = SportingJourneyCalculator.calculateProgressFraction(longestBikeKm, thresholdKm)
        val remaining = formatJourneyDistance(
            (thresholdKm - longestBikeKm).coerceAtLeast(MIN_REMAINING_KM),
            1,
            input.isImperial,
            input.locale
        )
        val progressLabel = if (unlocked) "" else formatProgressToGo(context, fraction, remaining, input.locale)
        val subtitle = strFmt(
            context,
            R.string.sporting_journey_badge_distance_sub,
            "%1\$s+",
            input.locale,
            formatJourneyDistance(thresholdKm, 0, input.isImperial, input.locale)
        )
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_century_story_unit,
                "Conquered a %2\$s ride: %1\$s.",
                input.locale,
                input.bikeStats.longestBikeName.orEmpty(),
                formatJourneyDistance(longestBikeKm, 1, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.CENTURY_RIDER,
            name = str(context, R.string.sporting_journey_badge_century_title, "Century Rider"),
            subtitle = subtitle,
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_century_story_title, "Century Milestone"),
            storyText = story,
            workoutId = if (unlocked) input.bikeStats.longestBikeWorkoutId else null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildHalfMarathon(context: Context, input: BadgeEvaluationInput): SportingAchievement =
        buildRunDistanceBadge(
            context = context,
            input = input,
            badgeType = SportingBadgeType.HALF_MARATHON_FINISHER,
            thresholdKm = SportingJourneyCalculator.HALF_MARATHON_KM,
            titleRes = R.string.sporting_journey_badge_half_marathon_title,
            titleFallback = "Half-Marathon",
            storyTitleRes = R.string.sporting_journey_badge_half_marathon_story_title,
            storyTitleFallback = "Half-Marathon Finisher — Unlocked!",
            storyTextRes = R.string.sporting_journey_badge_half_marathon_story_text,
            storyTextFallback = "Completed a %2\$s run: %1\$s."
        )

    private fun buildMarathon(context: Context, input: BadgeEvaluationInput): SportingAchievement =
        buildRunDistanceBadge(
            context = context,
            input = input,
            badgeType = SportingBadgeType.MARATHON_FINISHER,
            thresholdKm = SportingJourneyCalculator.MARATHON_KM,
            titleRes = R.string.sporting_journey_badge_marathon_title,
            titleFallback = "Marathon Finisher",
            storyTitleRes = R.string.sporting_journey_badge_marathon_story_title,
            storyTitleFallback = "Marathon Finisher — Unlocked!",
            storyTextRes = R.string.sporting_journey_badge_marathon_story_text,
            storyTextFallback = "Conquered a %2\$s marathon run: %1\$s."
        )

    @Suppress("LongParameterList")
    private fun buildRunDistanceBadge(
        context: Context,
        input: BadgeEvaluationInput,
        badgeType: SportingBadgeType,
        thresholdKm: Double,
        titleRes: Int,
        titleFallback: String,
        storyTitleRes: Int,
        storyTitleFallback: String,
        storyTextRes: Int,
        storyTextFallback: String
    ): SportingAchievement {
        val longestRunKm = input.runStats.longestRunKm
        val unlocked = longestRunKm >= thresholdKm
        val fraction = SportingJourneyCalculator.calculateProgressFraction(longestRunKm, thresholdKm)
        val remaining = formatJourneyDistance(
            (thresholdKm - longestRunKm).coerceAtLeast(MIN_REMAINING_KM),
            1,
            input.isImperial,
            input.locale
        )
        val progressLabel = if (unlocked) "" else formatProgressToGo(context, fraction, remaining, input.locale)
        val subtitle = strFmt(
            context,
            R.string.sporting_journey_badge_distance_sub,
            "%1\$s+",
            input.locale,
            formatJourneyDistance(thresholdKm, 1, input.isImperial, input.locale)
        )
        val story = if (unlocked) {
            strFmt(
                context,
                storyTextRes,
                storyTextFallback,
                input.locale,
                input.runStats.longestRunName.orEmpty(),
                formatJourneyDistance(longestRunKm, 1, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = badgeType,
            name = str(context, titleRes, titleFallback),
            subtitle = subtitle,
            unlocked = unlocked,
            storyTitle = str(context, storyTitleRes, storyTitleFallback),
            storyText = story,
            workoutId = if (unlocked) input.runStats.longestRunWorkoutId else null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildEverestClub(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val thresholdM = SportingJourneyCalculator.MOUNT_EVEREST_METERS.roundToInt()
        val unlocked = input.totalElevationM >= thresholdM
        val fraction = SportingJourneyCalculator.calculateProgressFraction(
            input.totalElevationM.toDouble(),
            SportingJourneyCalculator.MOUNT_EVEREST_METERS
        )
        val remaining = formatJourneyElevation(
            (thresholdM - input.totalElevationM).coerceAtLeast(1),
            input.isImperial,
            input.locale
        )
        val progressLabel = if (unlocked) "" else formatProgressToGo(context, fraction, remaining, input.locale)
        val subtitle = strFmt(
            context,
            R.string.sporting_journey_badge_ascent_sub,
            "%1\$s Ascent",
            input.locale,
            formatJourneyElevation(thresholdM, input.isImperial, input.locale)
        )
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_everest_story_unit,
                "Accumulated %1\$s of total climbing (%2\$.1f× Mt. Everest).",
                input.locale,
                formatJourneyElevation(input.totalElevationM, input.isImperial, input.locale),
                input.everestMultiplier
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.EVEREST_CLUB,
            name = str(context, R.string.sporting_journey_badge_everest_title, "Everest Club"),
            subtitle = subtitle,
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_everest_story_title, "Summit Ascent"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildConsistencyStreak(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val targetWeeks = SportingJourneyCalculator.CONSISTENCY_STREAK_WEEKS
        val unlocked = input.longestStreakWeeks >= targetWeeks
        val fraction = SportingJourneyCalculator.calculateProgressFraction(
            input.longestStreakWeeks.toDouble(),
            targetWeeks.toDouble()
        )
        val remaining = (targetWeeks - input.longestStreakWeeks).coerceAtLeast(1)
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_weeks,
                "%1\$d wk",
                input.locale,
                remaining
            )
            formatProgressToGo(context, fraction, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_streak_story_text,
                "Stayed active for %1\$d consecutive calendar weeks.",
                input.locale,
                input.longestStreakWeeks
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.CONSISTENCY_STREAK,
            name = str(context, R.string.sporting_journey_badge_streak_title, "Consistency Streak"),
            subtitle = str(context, R.string.sporting_journey_badge_streak_sub, "12 Active Weeks"),
            unlocked = unlocked,
            storyTitle = str(
                context,
                R.string.sporting_journey_badge_streak_story_title,
                "Consistency Streak — Unlocked!"
            ),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildRaceCompetitor(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val target = SportingJourneyCalculator.RACE_COMPETITOR_TARGET
        val count = input.raceStats.raceCount
        val unlocked = count >= target
        val fraction = SportingJourneyCalculator.calculateProgressFraction(count.toDouble(), target.toDouble())
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_races,
                "%1\$d race",
                input.locale,
                (target - count).coerceAtLeast(1)
            )
            formatProgressToGo(context, fraction, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_race_story_text,
                "Completed %1\$d races. Latest: %2\$s.",
                input.locale,
                count,
                input.raceStats.latestRaceName.orEmpty()
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.RACE_COMPETITOR,
            name = str(context, R.string.sporting_journey_badge_race_title, "Race Competitor"),
            subtitle = str(context, R.string.sporting_journey_badge_race_sub, "Official & Tagged Races"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_race_story_title, "Race Competitor — Unlocked!"),
            storyText = story,
            workoutId = if (unlocked) input.raceStats.latestRaceWorkoutId else null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildPodiumTopTen(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val count = input.raceStats.podiumOrTopTenCount
        val unlocked = count >= 1
        val progressLabel = if (unlocked) {
            ""
        } else {
            formatProgressToGo(
                context,
                0f,
                str(context, R.string.sporting_journey_progress_remaining_podium, "#1–#3 / Top 10%"),
                input.locale
            )
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_podium_story_text,
                "Earned %1\$d official podium or top-10%% finishes. Best: %2\$s (%3\$s).",
                input.locale,
                count,
                input.raceStats.bestPodiumName.orEmpty(),
                formatPodiumPlacement(context, input.raceStats.bestPodiumPlacement, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.PODIUM_TOP_TEN,
            name = str(context, R.string.sporting_journey_badge_podium_title, "Podium / Top 10%"),
            subtitle = str(context, R.string.sporting_journey_badge_podium_sub, "Official Race Result"),
            unlocked = unlocked,
            storyTitle = str(
                context,
                R.string.sporting_journey_badge_podium_story_title,
                "Podium / Top 10% — Unlocked!"
            ),
            storyText = story,
            workoutId = if (unlocked) input.raceStats.bestPodiumWorkoutId else null,
            fraction = if (unlocked) 1f else 0f,
            progressLabel = progressLabel
        )
    }

    private fun buildEpicAdventurer(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val count = input.epicStats.epicCount
        val unlocked = count >= 1
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_epics,
                "%1\$d epic",
                input.locale,
                1
            )
            formatProgressToGo(context, 0f, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_epic_story_text,
                "Completed %1\$d epic workouts. Standout: %2\$s (%3\$s).",
                input.locale,
                count,
                input.epicStats.standoutEpicName.orEmpty(),
                formatJourneyDistance(input.epicStats.standoutEpicDistanceKm, 1, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.EPIC_ADVENTURER,
            name = str(context, R.string.sporting_journey_badge_epic_title, "Epic Adventurer"),
            subtitle = str(context, R.string.sporting_journey_badge_epic_sub, "Standout Epics"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_epic_story_title, "Epic Adventurer — Unlocked!"),
            storyText = story,
            workoutId = if (unlocked) input.epicStats.standoutEpicWorkoutId else null,
            fraction = if (unlocked) 1f else 0f,
            progressLabel = progressLabel
        )
    }

    private fun buildMillionCranks(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val target = SportingJourneyCalculator.MILLION_CRANKS_REVS
        val unlocked = input.totalRevolutions >= target
        val fraction = SportingJourneyCalculator.calculateProgressFraction(
            input.totalRevolutions.toDouble(),
            target.toDouble()
        )
        val remaining = (target - input.totalRevolutions).coerceAtLeast(1L)
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_revs,
                "%1\$s revs",
                input.locale,
                String.format(input.locale, "%,d", remaining)
            )
            formatProgressToGo(context, fraction, delta, input.locale)
        }
        val story = if (unlocked) {
            str(context, R.string.sporting_journey_badge_cranks_story_text, "Turned the pedals over 1 million times.")
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.MILLION_CRANKS,
            name = str(context, R.string.sporting_journey_badge_cranks_title, "Million Cranks"),
            subtitle = str(context, R.string.sporting_journey_badge_cranks_sub, "1M+ Revolutions"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_cranks_story_title, "Pedal Power"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildHumanPowerPlant(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val targetKwh = SportingJourneyCalculator.HUMAN_POWER_PLANT_KWH
        val unlocked = input.mechanicalKwh >= targetKwh ||
            input.totalMechanicalKj >= SportingJourneyCalculator.HUMAN_POWER_PLANT_KJ
        val fraction = SportingJourneyCalculator.calculateProgressFraction(input.mechanicalKwh, targetKwh)
        val remainingKwh = (targetKwh - input.mechanicalKwh).coerceAtLeast(MIN_REMAINING_KWH)
        val progressLabel = if (unlocked) {
            ""
        } else {
            formatProgressToGo(
                context,
                fraction,
                "${String.format(input.locale, "%.1f", remainingKwh)} kWh",
                input.locale
            )
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_powerplant_story_text,
                "Generated %1\$.1f kWh (%2\$s kJ).",
                input.locale,
                input.mechanicalKwh,
                String.format(input.locale, "%,.0f", input.totalMechanicalKj)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.HUMAN_POWER_PLANT,
            name = str(context, R.string.sporting_journey_badge_powerplant_title, "Human Power Plant"),
            subtitle = str(context, R.string.sporting_journey_badge_powerplant_sub, "60 kWh Club"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_powerplant_story_title, "Watt Machine"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildDawnPatrol(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val unlocked = input.earlyMorningStarts >= 1
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_starts,
                "%1\$d start",
                input.locale,
                1
            )
            formatProgressToGo(context, 0f, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_dawn_story_text,
                "%1\$d launches before 07:00.",
                input.locale,
                input.earlyMorningStarts
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.DAWN_PATROL,
            name = str(context, R.string.sporting_journey_badge_dawn_title, "Dawn Patrol"),
            subtitle = str(context, R.string.sporting_journey_badge_dawn_sub, "Early Morning Starts"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_dawn_story_title, "Early Riser"),
            storyText = story,
            workoutId = null,
            fraction = if (unlocked) 1f else 0f,
            progressLabel = progressLabel
        )
    }

    private fun buildLocalLegend(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val targetClusters = SportingJourneyCalculator.ROUTE_MASTER_CLUSTERS
        val targetRituals = SportingJourneyCalculator.ROUTE_MASTER_RITUALS
        val unlocked = input.recurringRoutesCount >= targetClusters || input.ritualCount >= targetRituals
        val fraction = max(
            SportingJourneyCalculator.calculateProgressFraction(
                input.recurringRoutesCount.toDouble(),
                targetClusters.toDouble()
            ),
            SportingJourneyCalculator.calculateProgressFraction(
                input.ritualCount.toDouble(),
                targetRituals.toDouble()
            )
        )
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_loops,
                "%1\$d loops",
                input.locale,
                (targetRituals - input.ritualCount).coerceAtLeast(1)
            )
            formatProgressToGo(context, fraction, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_legend_story_text,
                "Conquered %1\$d signature loops.",
                input.locale,
                input.ritualCount
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.LOCAL_LEGEND,
            name = str(context, R.string.sporting_journey_badge_legend_title, "Route Master"),
            subtitle = str(context, R.string.sporting_journey_badge_legend_sub, "Signature Loops"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_legend_story_title, "Route Master"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildPioneerAthlete(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val targetDays = SportingJourneyCalculator.PIONEER_DAYS
        val unlocked = input.daysSinceFirst >= targetDays
        val fraction = SportingJourneyCalculator.calculateProgressFraction(
            input.daysSinceFirst.toDouble(),
            targetDays.toDouble()
        )
        val remainingDays = (targetDays - input.daysSinceFirst).coerceAtLeast(1L)
        val progressLabel = if (unlocked) {
            ""
        } else {
            val delta = strFmt(
                context,
                R.string.sporting_journey_progress_remaining_days,
                "%1\$s d",
                input.locale,
                String.format(input.locale, "%,d", remainingDays)
            )
            formatProgressToGo(context, fraction, delta, input.locale)
        }
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_pioneer_story_text,
                "Training with aTrainingTracker for %1\$d days.",
                input.locale,
                input.daysSinceFirst
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.PIONEER_ATHLETE,
            name = str(context, R.string.sporting_journey_badge_pioneer_title, "ANT+ & BLE Pioneer"),
            subtitle = str(context, R.string.sporting_journey_badge_pioneer_sub, "Longtime Veteran"),
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_pioneer_story_title, "Long-term History"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    private fun buildHalfWayWorld(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val thresholdKm = SportingJourneyCalculator.HALF_WAY_WORLD_KM
        val unlocked = input.totalDistanceKm >= thresholdKm
        val fraction = SportingJourneyCalculator.calculateProgressFraction(input.totalDistanceKm, thresholdKm)
        val remaining = formatJourneyDistance(
            (thresholdKm - input.totalDistanceKm).coerceAtLeast(1.0),
            0,
            input.isImperial,
            input.locale
        )
        val progressLabel = if (unlocked) "" else formatProgressToGo(context, fraction, remaining, input.locale)
        val subtitle = formatJourneyDistance(thresholdKm, 0, input.isImperial, input.locale)
        val story = if (unlocked) {
            strFmt(
                context,
                R.string.sporting_journey_badge_world_story_unit,
                "Covered %1\$s, passing halfway around Earth.",
                input.locale,
                formatJourneyDistance(input.totalDistanceKm, 0, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            type = SportingBadgeType.HALF_WAY_WORLD,
            name = str(context, R.string.sporting_journey_badge_world_title, "Half-Way Around World"),
            subtitle = subtitle,
            unlocked = unlocked,
            storyTitle = str(context, R.string.sporting_journey_badge_world_story_title, "Global Milestone"),
            storyText = story,
            workoutId = null,
            fraction = fraction,
            progressLabel = progressLabel
        )
    }

    @Suppress("LongParameterList")
    private fun badge(
        type: SportingBadgeType,
        name: String,
        subtitle: String,
        unlocked: Boolean,
        storyTitle: String,
        storyText: String,
        workoutId: Long?,
        fraction: Float,
        progressLabel: String
    ): SportingAchievement = SportingAchievement(
        id = type.id,
        emoji = "",
        name = name,
        subtitle = subtitle,
        isUnlocked = unlocked,
        storyTitle = if (unlocked) storyTitle else name,
        storyText = storyText,
        workoutId = workoutId,
        badgeType = type,
        progressFraction = if (unlocked) 1f else fraction.coerceIn(0f, 1f),
        progressLabel = progressLabel
    )

    internal fun formatPodiumPlacement(
        context: Context,
        placement: PodiumPlacement?,
        locale: Locale
    ): String {
        if (placement == null) return ""
        val (resId, fallback) = when (placement.kind) {
            PodiumPlacementKind.OVERALL_PODIUM ->
                R.string.sporting_journey_podium_place_overall to "#%1\$d"
            PodiumPlacementKind.AGE_GROUP_PODIUM ->
                R.string.sporting_journey_podium_place_age_group to "#%1\$d AG"
            PodiumPlacementKind.OVERALL_TOP_TEN_PERCENT ->
                R.string.sporting_journey_podium_top_pct_overall to "Top %1\$d%%"
            PodiumPlacementKind.AGE_GROUP_TOP_TEN_PERCENT ->
                R.string.sporting_journey_podium_top_pct_age_group to "Top %1\$d%% AG"
        }
        return strFmt(context, resId, fallback, locale, placement.value)
    }

    private fun formatProgressToGo(
        context: Context,
        fraction: Float,
        remainingText: String,
        locale: Locale
    ): String {
        val pct = SportingJourneyCalculator.calculateProgressPercent(fraction)
            .coerceAtMost(MAX_LOCKED_PERCENT)
        return strFmt(
            context,
            R.string.sporting_journey_progress_to_go,
            "%1\$d%% · %2\$s to go",
            locale,
            pct,
            remainingText
        )
    }

    private fun buildLockedStory(context: Context, progressLabel: String, locale: Locale): String {
        val hint = str(context, R.string.sporting_journey_locked_hint, "Keep training to unlock!")
        return if (progressLabel.isBlank()) {
            hint
        } else {
            strFmt(
                context,
                R.string.sporting_journey_locked_progress_story,
                "Progress: %1\$s. %2\$s",
                locale,
                progressLabel,
                hint
            )
        }
    }

    private fun str(context: Context, resId: Int, fallback: String): String = try {
        context.getString(resId).takeIf { it.isNotBlank() } ?: fallback
    } catch (_: Throwable) {
        fallback
    }

    private fun strFmt(
        context: Context,
        resId: Int,
        fallback: String,
        locale: Locale,
        vararg args: Any
    ): String {
        val template = str(context, resId, fallback)
        return try {
            String.format(locale, template, *args)
        } catch (_: Throwable) {
            try {
                String.format(locale, fallback, *args)
            } catch (_: Throwable) {
                fallback
            }
        }
    }
}
