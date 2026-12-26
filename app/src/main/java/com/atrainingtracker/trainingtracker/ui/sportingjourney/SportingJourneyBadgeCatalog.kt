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
import android.content.res.Resources
import com.atrainingtracker.R
import java.util.IllegalFormatException
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val MAX_LOCKED_PERCENT = 99
private const val MIN_REMAINING_KM = 0.1

/**
 * Aggregated inputs required to build the sport-adaptive and Race/Epic trophy catalog
 * (`REQ-SPT-003`, `REQ-SPT-005.5`, `ATT-9841`, `ATT-10017`).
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
 * Evaluates sport-adaptive, consistency, Race/Epic, and progressive multi-tier cumulative trophies
 * with normalized progress fractions and unit/locale-aware captions (`REQ-SPT-003`, `ATT-9841`, `ATT-10017`).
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

        if (includeCycling) list.add(buildCenturyRider(context, input))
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
            list.add(SportingJourneyWorldBadgeBuilder.buildMillionCranks(context, input))
            list.add(SportingJourneyWorldBadgeBuilder.buildHumanPowerPlant(context, input))
        }
        list.add(SportingJourneyWorldBadgeBuilder.buildDawnPatrol(context, input))
        list.add(SportingJourneyWorldBadgeBuilder.buildLocalLegend(context, input))
        list.add(SportingJourneyWorldBadgeBuilder.buildPioneerAthlete(context, input))
        list.add(SportingJourneyWorldBadgeBuilder.build(context, input))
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
            context, R.string.sporting_journey_badge_distance_sub, "%1\$s+", input.locale,
            formatJourneyDistance(thresholdKm, 0, input.isImperial, input.locale)
        )
        val story = if (unlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_century_story_unit,
                "Conquered a %2\$s ride: %1\$s.", input.locale,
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
            context, input, SportingBadgeType.HALF_MARATHON_FINISHER,
            SportingJourneyCalculator.HALF_MARATHON_KM,
            R.string.sporting_journey_badge_half_marathon_title, "Half-Marathon",
            R.string.sporting_journey_badge_half_marathon_story_title, "Half-Marathon Finisher — Unlocked!",
            R.string.sporting_journey_badge_half_marathon_story_text, "Completed a %2\$s run: %1\$s."
        )

    private fun buildMarathon(context: Context, input: BadgeEvaluationInput): SportingAchievement =
        buildRunDistanceBadge(
            context, input, SportingBadgeType.MARATHON_FINISHER,
            SportingJourneyCalculator.MARATHON_KM,
            R.string.sporting_journey_badge_marathon_title, "Marathon Finisher",
            R.string.sporting_journey_badge_marathon_story_title, "Marathon Finisher — Unlocked!",
            R.string.sporting_journey_badge_marathon_story_text, "Conquered a %2\$s marathon run: %1\$s."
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
            (thresholdKm - longestRunKm).coerceAtLeast(MIN_REMAINING_KM), 1, input.isImperial, input.locale
        )
        val progressLabel = if (unlocked) "" else formatProgressToGo(context, fraction, remaining, input.locale)
        val subtitle = strFmt(
            context, R.string.sporting_journey_badge_distance_sub, "%1\$s+", input.locale,
            formatJourneyDistance(thresholdKm, 1, input.isImperial, input.locale)
        )
        val story = if (unlocked) {
            strFmt(
                context, storyTextRes, storyTextFallback, input.locale,
                input.runStats.longestRunName.orEmpty(),
                formatJourneyDistance(longestRunKm, 1, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, progressLabel, input.locale)
        }
        return badge(
            badgeType, str(context, titleRes, titleFallback), subtitle, unlocked,
            str(context, storyTitleRes, storyTitleFallback), story,
            if (unlocked) input.runStats.longestRunWorkoutId else null, fraction, progressLabel
        )
    }

    private fun buildEverestClub(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val mults = SportingJourneyTierCatalog.EVEREST_TIER_MULTIPLES
        val tier = SportingJourneyTierCatalog.evaluateProgressiveTier(
            input.totalElevationM.toDouble(), SportingJourneyTierCatalog.EVEREST_TIER_METERS
        )
        val remM = ceil(tier.remainingToNext).toInt().coerceAtLeast(1)
        val remText = formatJourneyElevation(remM, input.isImperial, input.locale)
        val nextLabel = nextProgressLabel(context, tier, remText, input.locale)
        val baseM = SportingJourneyCalculator.MOUNT_EVEREST_METERS.roundToInt()
        val lockedSub = strFmt(
            context, R.string.sporting_journey_badge_ascent_sub, "%1\$s Ascent", input.locale,
            formatJourneyElevation(baseM, input.isImperial, input.locale)
        )
        val (subtitle, nextTitle) = resolveIntTierLabels(
            context, input.locale, tier, mults,
            R.string.sporting_journey_badge_everest_tier_sub, "%1\$d× Mt. Everest", lockedSub
        )
        val story = if (tier.isUnlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_everest_story_unit,
                "Accumulated %1\$s of total climbing (%2\$.1f× Mt. Everest).", input.locale,
                formatJourneyElevation(input.totalElevationM, input.isImperial, input.locale), input.everestMultiplier
            )
        } else {
            buildLockedStory(context, nextLabel, input.locale)
        }
        return progressiveBadge(
            context, input.locale, SportingBadgeType.EVEREST_CLUB,
            str(context, R.string.sporting_journey_badge_everest_title, "Everest Club"), subtitle,
            str(context, R.string.sporting_journey_badge_everest_story_title, "Summit Ascent"),
            story, null, tier, nextTitle, nextLabel
        )
    }

    private fun buildConsistencyStreak(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.STREAK_TIER_WEEKS
        val tier = SportingJourneyTierCatalog.evaluateProgressiveIntTier(input.longestStreakWeeks, tiers)
        val rem = ceil(tier.remainingToNext).toInt().coerceAtLeast(1)
        val delta = strFmt(context, R.string.sporting_journey_progress_remaining_weeks, "%1\$d wk", input.locale, rem)
        val nextLabel = nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_streak_tier_sub, "%1\$d+ wk",
            str(context, R.string.sporting_journey_badge_streak_sub, "12 Active Weeks")
        )
        val story = if (tier.isUnlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_streak_story_text,
                "Stayed active for %1\$d consecutive calendar weeks.", input.locale, input.longestStreakWeeks
            )
        } else {
            buildLockedStory(context, nextLabel, input.locale)
        }
        return progressiveBadge(
            context, input.locale, SportingBadgeType.CONSISTENCY_STREAK,
            str(context, R.string.sporting_journey_badge_streak_title, "Consistency Streak"), subtitle,
            str(context, R.string.sporting_journey_badge_streak_story_title, "Consistency Streak — Unlocked!"),
            story, null, tier, nextTitle, nextLabel
        )
    }

    private fun buildRaceCompetitor(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.RACE_TIER_COUNTS
        val count = input.raceStats.raceCount
        val tier = SportingJourneyTierCatalog.evaluateProgressiveIntTier(count, tiers)
        val delta = formatRemainingCount(
            context, input.locale, ceil(tier.remainingToNext).toInt().coerceAtLeast(1),
            R.string.sporting_journey_progress_remaining_races, "%1\$d race",
            R.string.sporting_journey_progress_remaining_races_plural, "%1\$d races"
        )
        val nextLabel = nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_race_tier_sub, "%1\$d+ Races",
            str(context, R.string.sporting_journey_badge_race_sub, "Official & Tagged Races")
        )
        val story = if (tier.isUnlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_race_story_text,
                "Completed %1\$d races. Latest: %2\$s.", input.locale, count, input.raceStats.latestRaceName.orEmpty()
            )
        } else {
            buildLockedStory(context, nextLabel, input.locale)
        }
        return progressiveBadge(
            context, input.locale, SportingBadgeType.RACE_COMPETITOR,
            str(context, R.string.sporting_journey_badge_race_title, "Race Competitor"), subtitle,
            str(context, R.string.sporting_journey_badge_race_story_title, "Race Competitor — Unlocked!"),
            story, if (tier.isUnlocked) input.raceStats.latestRaceWorkoutId else null, tier, nextTitle, nextLabel
        )
    }

    private fun buildPodiumTopTen(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.PODIUM_TIER_COUNTS
        val count = input.raceStats.podiumOrTopTenCount
        val tier = SportingJourneyTierCatalog.evaluateProgressiveIntTier(count, tiers)
        val delta = if (!tier.isUnlocked) {
            str(context, R.string.sporting_journey_progress_remaining_podium, "#1–#3 / Top 10%")
        } else {
            formatRemainingCount(
                context, input.locale, ceil(tier.remainingToNext).toInt().coerceAtLeast(1),
                R.string.sporting_journey_progress_remaining_podium_one, "%1\$d podium",
                R.string.sporting_journey_progress_remaining_podiums, "%1\$d podiums"
            )
        }
        val nextLabel = nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_podium_tier_sub, "%1\$d+ Podiums",
            str(context, R.string.sporting_journey_badge_podium_sub, "Official Race Result")
        )
        val story = if (tier.isUnlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_podium_story_text,
                "Earned %1\$d official podium or top-10%% finishes. Best: %2\$s (%3\$s).", input.locale,
                count, input.raceStats.bestPodiumName.orEmpty(),
                formatPodiumPlacement(context, input.raceStats.bestPodiumPlacement, input.locale)
            )
        } else {
            buildLockedStory(context, nextLabel, input.locale)
        }
        return progressiveBadge(
            context, input.locale, SportingBadgeType.PODIUM_TOP_TEN,
            str(context, R.string.sporting_journey_badge_podium_title, "Podium / Top 10%"), subtitle,
            str(context, R.string.sporting_journey_badge_podium_story_title, "Podium / Top 10% — Unlocked!"),
            story, if (tier.isUnlocked) input.raceStats.bestPodiumWorkoutId else null, tier, nextTitle, nextLabel
        )
    }

    private fun buildEpicAdventurer(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.EPIC_TIER_COUNTS
        val count = input.epicStats.epicCount
        val tier = SportingJourneyTierCatalog.evaluateProgressiveIntTier(count, tiers)
        val delta = formatRemainingCount(
            context, input.locale, ceil(tier.remainingToNext).toInt().coerceAtLeast(1),
            R.string.sporting_journey_progress_remaining_epics, "%1\$d epic",
            R.string.sporting_journey_progress_remaining_epics_plural, "%1\$d epics"
        )
        val nextLabel = nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_epic_tier_sub, "%1\$d+ Epics",
            str(context, R.string.sporting_journey_badge_epic_sub, "Standout Epics")
        )
        val story = if (tier.isUnlocked) {
            strFmt(
                context, R.string.sporting_journey_badge_epic_story_text,
                "Completed %1\$d epic workouts. Standout: %2\$s (%3\$s).", input.locale,
                count, input.epicStats.standoutEpicName.orEmpty(),
                formatJourneyDistance(input.epicStats.standoutEpicDistanceKm, 1, input.isImperial, input.locale)
            )
        } else {
            buildLockedStory(context, nextLabel, input.locale)
        }
        return progressiveBadge(
            context, input.locale, SportingBadgeType.EPIC_ADVENTURER,
            str(context, R.string.sporting_journey_badge_epic_title, "Epic Adventurer"), subtitle,
            str(context, R.string.sporting_journey_badge_epic_story_title, "Epic Adventurer — Unlocked!"),
            story, if (tier.isUnlocked) input.epicStats.standoutEpicWorkoutId else null, tier, nextTitle, nextLabel
        )
    }

    @Suppress("LongParameterList")
    internal fun resolveIntTierLabels(
        context: Context,
        locale: Locale,
        tier: ProgressiveTierProgress,
        values: List<Int>,
        tierRes: Int,
        tierFallback: String,
        lockedSubtitle: String
    ): Pair<String, String> {
        val subtitle = if (tier.isUnlocked) {
            strFmt(context, tierRes, tierFallback, locale, values[tier.tierLevel - 1])
        } else {
            lockedSubtitle
        }
        val nextTitle = if (tier.isMaxTier) {
            ""
        } else {
            strFmt(context, tierRes, tierFallback, locale, values[tier.tierLevel])
        }
        return subtitle to nextTitle
    }

    internal fun nextProgressLabel(
        context: Context,
        tier: ProgressiveTierProgress,
        remainingText: String,
        locale: Locale
    ): String = if (tier.isMaxTier) "" else formatProgressToGo(context, tier.fractionToNext, remainingText, locale)

    @Suppress("LongParameterList")
    internal fun progressiveBadge(
        context: Context,
        locale: Locale,
        type: SportingBadgeType,
        name: String,
        subtitle: String,
        storyTitle: String,
        storyText: String,
        workoutId: Long?,
        tier: ProgressiveTierProgress,
        nextTierTitle: String,
        nextProgressLabel: String
    ): SportingAchievement {
        val unlocked = tier.isUnlocked
        val tierPill = when {
            !unlocked -> ""
            tier.isMaxTier -> strFmt(
                context, R.string.sporting_journey_badge_tier_max_pill, "Max · Tier %1\$d",
                locale, tier.tierLevel
            )
            else -> strFmt(
                context, R.string.sporting_journey_badge_tier_pill, "Tier %1\$d",
                locale, tier.tierLevel
            )
        }
        return SportingAchievement(
            id = type.id,
            emoji = "",
            name = name,
            subtitle = subtitle,
            isUnlocked = unlocked,
            storyTitle = if (unlocked) storyTitle else name,
            storyText = storyText,
            workoutId = workoutId,
            badgeType = type,
            progressFraction = if (unlocked) 1f else tier.fractionToNext.coerceIn(0f, 1f),
            progressLabel = if (unlocked) "" else nextProgressLabel,
            tierLevel = tier.tierLevel,
            maxTierLevel = tier.maxTierLevel,
            tierBadgeLabel = tierPill,
            nextTierTitle = if (tier.isMaxTier) "" else nextTierTitle,
            nextTierProgressFraction = tier.fractionToNext.coerceIn(0f, 1f),
            nextTierProgressLabel = if (tier.isMaxTier) "" else nextProgressLabel,
            isMaxTier = tier.isMaxTier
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
        progressLabel = progressLabel,
        tierLevel = if (unlocked) 1 else 0,
        maxTierLevel = 1,
        tierBadgeLabel = "",
        nextTierTitle = "",
        nextTierProgressFraction = if (unlocked) 1f else fraction.coerceIn(0f, 1f),
        nextTierProgressLabel = if (unlocked) "" else progressLabel,
        isMaxTier = unlocked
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

    @Suppress("LongParameterList")
    internal fun formatRemainingCount(
        context: Context,
        locale: Locale,
        remaining: Int,
        singularRes: Int,
        singularFallback: String,
        pluralRes: Int,
        pluralFallback: String
    ): String = if (remaining == 1) {
        strFmt(context, singularRes, singularFallback, locale, remaining)
    } else {
        strFmt(context, pluralRes, pluralFallback, locale, remaining)
    }

    internal fun formatProgressToGo(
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

    internal fun buildLockedStory(context: Context, progressLabel: String, locale: Locale): String {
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

    internal fun str(context: Context, resId: Int, fallback: String): String = try {
        context.getString(resId).takeIf { it.isNotBlank() } ?: fallback
    } catch (_: Resources.NotFoundException) {
        fallback
    } catch (_: RuntimeException) {
        fallback
    }

    internal fun strFmt(
        context: Context,
        resId: Int,
        fallback: String,
        locale: Locale,
        vararg args: Any
    ): String {
        val template = str(context, resId, fallback)
        return try {
            String.format(locale, template, *args)
        } catch (_: IllegalFormatException) {
            try {
                String.format(locale, fallback, *args)
            } catch (_: IllegalFormatException) {
                fallback
            }
        }
    }
}
