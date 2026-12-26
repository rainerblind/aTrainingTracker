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
import kotlin.math.ceil
import kotlin.math.max

private const val MIN_REMAINING_KWH = 0.1
private const val WORLD_TIER_HALF = 1
private const val WORLD_TIER_1X = 2
private const val WORLD_TIER_2X = 3
private const val WORLD_TIER_3X = 4
private const val WORLD_TIER_5X = 5
private const val WORLD_MULT_2X = 2
private const val WORLD_MULT_3X = 3
private const val WORLD_MULT_5X = 5

internal data class WorldTierCopy(
    val name: String,
    val subtitle: String,
    val storyTitle: String,
    val storyText: String,
    val nextTierTitle: String
)

/**
 * Resolves localized progressive tier copy for the global distance badge (`HALF_WAY_WORLD`:
 * `0.5× -> 1× Around the World -> 2× -> 3× -> 5× -> To the Moon`) (`REQ-SPT-003`, `ATT-10017`).
 */
internal object SportingJourneyWorldBadgeBuilder {

    fun build(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tier = SportingJourneyTierCatalog.evaluateProgressiveTier(
            currentValue = input.totalDistanceKm,
            thresholds = SportingJourneyTierCatalog.WORLD_DISTANCE_TIER_KM
        )
        val remaining = formatJourneyDistance(
            tier.remainingToNext.coerceAtLeast(1.0),
            0,
            input.isImperial,
            input.locale
        )
        val nextLabel = if (tier.isMaxTier) {
            ""
        } else {
            SportingJourneyBadgeCatalog.formatProgressToGo(context, tier.fractionToNext, remaining, input.locale)
        }
        val copy = resolveWorldTierCopy(context, input, tier, nextLabel)
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context = context,
            locale = input.locale,
            type = SportingBadgeType.HALF_WAY_WORLD,
            name = copy.name,
            subtitle = copy.subtitle,
            storyTitle = copy.storyTitle,
            storyText = copy.storyText,
            workoutId = null,
            tier = tier,
            nextTierTitle = copy.nextTierTitle,
            nextProgressLabel = nextLabel
        )
    }

    private fun resolveWorldTierCopy(
        context: Context,
        input: BadgeEvaluationInput,
        tier: ProgressiveTierProgress,
        lockedOrNextLabel: String
    ): WorldTierCopy {
        val distText = formatJourneyDistance(input.totalDistanceKm, 0, input.isImperial, input.locale)
        val eqMult = input.totalDistanceKm / SportingJourneyCalculator.EARTH_EQUATOR_KM
        return when (tier.tierLevel) {
            0 -> buildLockedCopy(context, input, lockedOrNextLabel)
            WORLD_TIER_HALF -> buildHalfCopy(context, input, distText)
            WORLD_TIER_1X -> buildOneLapCopy(context, input, distText, eqMult)
            WORLD_TIER_2X, WORLD_TIER_3X, WORLD_TIER_5X ->
                buildMultiLapCopy(context, input, tier.tierLevel, distText, eqMult)
            else -> buildMoonCopy(context, input, distText, eqMult)
        }
    }

    private fun buildLockedCopy(
        context: Context,
        input: BadgeEvaluationInput,
        lockedLabel: String
    ): WorldTierCopy {
        val title = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_title,
            "Half-Way Around World"
        )
        return WorldTierCopy(
            name = title,
            subtitle = formatJourneyDistance(
                SportingJourneyCalculator.HALF_WAY_WORLD_KM,
                0,
                input.isImperial,
                input.locale
            ),
            storyTitle = title,
            storyText = SportingJourneyBadgeCatalog.buildLockedStory(context, lockedLabel, input.locale),
            nextTierTitle = title
        )
    }

    private fun buildHalfCopy(
        context: Context,
        input: BadgeEvaluationInput,
        distText: String
    ): WorldTierCopy = WorldTierCopy(
        name = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_title,
            "Half-Way Around World"
        ),
        subtitle = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_half_sub,
            "0.5× Equator"
        ),
        storyTitle = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_story_title,
            "Half-Way Around the World — Unlocked!"
        ),
        storyText = SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_badge_world_story_unit,
            "Covered %1\$s, passing halfway around Earth.",
            input.locale,
            distText
        ),
        nextTierTitle = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_1x_title,
            "Around the World"
        )
    )

    private fun buildOneLapCopy(
        context: Context,
        input: BadgeEvaluationInput,
        distText: String,
        eqMult: Double
    ): WorldTierCopy = WorldTierCopy(
        name = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_1x_title,
            "Around the World"
        ),
        subtitle = SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_equator_completed_laps,
            "%1\$d× Equator",
            input.locale,
            1
        ),
        storyTitle = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_world_1x_story_title,
            "Around the World — Unlocked!"
        ),
        storyText = SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_badge_world_multi_story_unit,
            "Covered %1\$s (%2\$.1f× Earth's Equator).",
            input.locale,
            distText,
            eqMult
        ),
        nextTierTitle = SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_badge_world_nx_title,
            "%1\$d× Around the World",
            input.locale,
            WORLD_MULT_2X
        )
    )

    private fun buildMultiLapCopy(
        context: Context,
        input: BadgeEvaluationInput,
        tierLevel: Int,
        distText: String,
        eqMult: Double
    ): WorldTierCopy {
        val mult = when (tierLevel) {
            WORLD_TIER_2X -> WORLD_MULT_2X
            WORLD_TIER_3X -> WORLD_MULT_3X
            else -> WORLD_MULT_5X
        }
        val nextTitle = when (tierLevel) {
            WORLD_TIER_2X -> formatMultiTitle(context, input.locale, WORLD_MULT_3X)
            WORLD_TIER_3X -> formatMultiTitle(context, input.locale, WORLD_MULT_5X)
            else -> SportingJourneyBadgeCatalog.str(
                context,
                R.string.sporting_journey_badge_moon_title,
                "To the Moon"
            )
        }
        return WorldTierCopy(
            name = formatMultiTitle(context, input.locale, mult),
            subtitle = SportingJourneyBadgeCatalog.strFmt(
                context,
                R.string.sporting_journey_equator_completed_laps,
                "%1\$d× Equator",
                input.locale,
                mult
            ),
            storyTitle = SportingJourneyBadgeCatalog.strFmt(
                context,
                R.string.sporting_journey_badge_world_nx_story_title,
                "%1\$d× Around the World — Unlocked!",
                input.locale,
                mult
            ),
            storyText = SportingJourneyBadgeCatalog.strFmt(
                context,
                R.string.sporting_journey_badge_world_multi_story_unit,
                "Covered %1\$s (%2\$.1f× Earth's Equator).",
                input.locale,
                distText,
                eqMult
            ),
            nextTierTitle = nextTitle
        )
    }

    private fun buildMoonCopy(
        context: Context,
        input: BadgeEvaluationInput,
        distText: String,
        eqMult: Double
    ): WorldTierCopy = WorldTierCopy(
        name = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_moon_title,
            "To the Moon"
        ),
        subtitle = formatJourneyDistance(
            SportingJourneyTierCatalog.MOON_DISTANCE_KM,
            0,
            input.isImperial,
            input.locale
        ),
        storyTitle = SportingJourneyBadgeCatalog.str(
            context,
            R.string.sporting_journey_badge_moon_story_title,
            "To the Moon — Unlocked!"
        ),
        storyText = SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_badge_moon_story_unit,
            "Covered %1\$s — reaching the average distance to the Moon (%2\$.1f× Equator).",
            input.locale,
            distText,
            eqMult
        ),
        nextTierTitle = ""
    )

    private fun formatMultiTitle(context: Context, locale: Locale, mult: Int): String =
        SportingJourneyBadgeCatalog.strFmt(
            context,
            R.string.sporting_journey_badge_world_nx_title,
            "%1\$d× Around the World",
            locale,
            mult
        )

    fun buildMillionCranks(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tier = SportingJourneyTierCatalog.evaluateProgressiveTier(
            input.totalRevolutions.toDouble(), SportingJourneyTierCatalog.CRANKS_TIER_REVS
        )
        val delta = SportingJourneyBadgeCatalog.strFmt(
            context, R.string.sporting_journey_progress_remaining_revs, "%1\$s revs", input.locale,
            String.format(input.locale, "%,d", ceil(tier.remainingToNext).toLong().coerceAtLeast(1L))
        )
        val nextLabel = SportingJourneyBadgeCatalog.nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = SportingJourneyBadgeCatalog.resolveIntTierLabels(
            context, input.locale, tier, SportingJourneyTierCatalog.CRANKS_TIER_MILLIONS,
            R.string.sporting_journey_badge_cranks_tier_sub, "%1\$dM+ Revolutions",
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_cranks_sub, "1M+ Revolutions")
        )
        val story = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_cranks_story_count,
                "Turned the pedals %1\$s times across cadence-tracked rides.", input.locale,
                String.format(input.locale, "%,d", input.totalRevolutions)
            )
        } else {
            SportingJourneyBadgeCatalog.buildLockedStory(context, nextLabel, input.locale)
        }
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context, input.locale, SportingBadgeType.MILLION_CRANKS,
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_cranks_title, "Million Cranks"),
            subtitle,
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_cranks_story_title, "Pedal Power"),
            story, null, tier, nextTitle, nextLabel
        )
    }

    fun buildHumanPowerPlant(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.POWER_PLANT_TIER_KWH
        val safeMechanicalKwh = input.mechanicalKwh.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val safeMechanicalKj = input.totalMechanicalKj.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val forceTier1 = if (safeMechanicalKj >= SportingJourneyCalculator.HUMAN_POWER_PLANT_KJ) 1 else 0
        val tier = SportingJourneyTierCatalog.evaluateProgressiveTier(safeMechanicalKwh, tiers, forceTier1)
        val remKwh = tier.remainingToNext.takeIf { it.isFinite() }?.coerceAtLeast(MIN_REMAINING_KWH)
            ?: MIN_REMAINING_KWH
        val delta = "${String.format(input.locale, "%.1f", remKwh)} kWh"
        val nextLabel = SportingJourneyBadgeCatalog.nextProgressLabel(context, tier, delta, input.locale)
        val subtitle = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_powerplant_tier_sub, "%1\$s kWh",
                input.locale, String.format(input.locale, "%,.0f", tiers[tier.tierLevel - 1])
            )
        } else {
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_powerplant_sub, "60 kWh Club")
        }
        val nextTitle = if (tier.isMaxTier) {
            ""
        } else {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_powerplant_tier_sub, "%1\$s kWh",
                input.locale, String.format(input.locale, "%,.0f", tiers[tier.tierLevel])
            )
        }
        val story = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_powerplant_story_text,
                "Generated %1\$.1f kWh (%2\$s kJ).", input.locale,
                safeMechanicalKwh, String.format(input.locale, "%,.0f", safeMechanicalKj)
            )
        } else {
            SportingJourneyBadgeCatalog.buildLockedStory(context, nextLabel, input.locale)
        }
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context, input.locale, SportingBadgeType.HUMAN_POWER_PLANT,
            SportingJourneyBadgeCatalog.str(
                context, R.string.sporting_journey_badge_powerplant_title, "Human Power Plant"
            ),
            subtitle,
            SportingJourneyBadgeCatalog.str(
                context, R.string.sporting_journey_badge_powerplant_story_title, "Watt Machine"
            ),
            story, null, tier, nextTitle, nextLabel
        )
    }

    fun buildDawnPatrol(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.DAWN_PATROL_TIER_STARTS
        val tier = SportingJourneyTierCatalog.evaluateProgressiveIntTier(input.earlyMorningStarts, tiers)
        val delta = SportingJourneyBadgeCatalog.formatRemainingCount(
            context, input.locale, ceil(tier.remainingToNext).toInt().coerceAtLeast(1),
            R.string.sporting_journey_progress_remaining_starts, "%1\$d start",
            R.string.sporting_journey_progress_remaining_starts_plural, "%1\$d starts"
        )
        val nextLabel = SportingJourneyBadgeCatalog.nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = SportingJourneyBadgeCatalog.resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_dawn_tier_sub, "%1\$d+ Starts",
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_dawn_sub, "Early Morning Starts")
        )
        val story = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_dawn_story_text,
                "%1\$d launches before 07:00.", input.locale, input.earlyMorningStarts
            )
        } else {
            SportingJourneyBadgeCatalog.buildLockedStory(context, nextLabel, input.locale)
        }
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context, input.locale, SportingBadgeType.DAWN_PATROL,
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_dawn_title, "Dawn Patrol"),
            subtitle,
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_dawn_story_title, "Early Riser"),
            story, null, tier, nextTitle, nextLabel
        )
    }

    fun buildLocalLegend(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tiers = SportingJourneyTierCatalog.ROUTE_MASTER_TIER_LOOPS
        val forceTier1 = if (input.recurringRoutesCount >= SportingJourneyCalculator.ROUTE_MASTER_CLUSTERS) 1 else 0
        val raw = SportingJourneyTierCatalog.evaluateProgressiveIntTier(input.ritualCount, tiers, forceTier1)
        val tier = if (!raw.isUnlocked) {
            val clusterFrac = SportingJourneyCalculator.calculateProgressFraction(
                input.recurringRoutesCount.toDouble(), SportingJourneyCalculator.ROUTE_MASTER_CLUSTERS.toDouble()
            )
            raw.copy(fractionToNext = max(clusterFrac, raw.fractionToNext))
        } else {
            raw
        }
        val delta = SportingJourneyBadgeCatalog.formatRemainingCount(
            context, input.locale, ceil(tier.remainingToNext).toInt().coerceAtLeast(1),
            R.string.sporting_journey_progress_remaining_loop_one, "%1\$d loop",
            R.string.sporting_journey_progress_remaining_loops, "%1\$d loops"
        )
        val nextLabel = SportingJourneyBadgeCatalog.nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = SportingJourneyBadgeCatalog.resolveIntTierLabels(
            context, input.locale, tier, tiers, R.string.sporting_journey_badge_legend_tier_sub, "%1\$d+ Loops",
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_legend_sub, "Signature Loops")
        )
        val story = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_legend_story_text,
                "Conquered %1\$d signature loops.", input.locale, input.ritualCount
            )
        } else {
            SportingJourneyBadgeCatalog.buildLockedStory(context, nextLabel, input.locale)
        }
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context, input.locale, SportingBadgeType.LOCAL_LEGEND,
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_legend_title, "Route Master"),
            subtitle,
            SportingJourneyBadgeCatalog.str(
                context, R.string.sporting_journey_badge_legend_story_title, "Route Master"
            ),
            story, null, tier, nextTitle, nextLabel
        )
    }

    fun buildPioneerAthlete(context: Context, input: BadgeEvaluationInput): SportingAchievement {
        val tier = SportingJourneyTierCatalog.evaluateProgressiveTier(
            input.daysSinceFirst.toDouble(), SportingJourneyTierCatalog.PIONEER_TIER_DAYS
        )
        val delta = SportingJourneyBadgeCatalog.strFmt(
            context, R.string.sporting_journey_progress_remaining_days, "%1\$s d", input.locale,
            String.format(input.locale, "%,d", ceil(tier.remainingToNext).toLong().coerceAtLeast(1L))
        )
        val nextLabel = SportingJourneyBadgeCatalog.nextProgressLabel(context, tier, delta, input.locale)
        val (subtitle, nextTitle) = SportingJourneyBadgeCatalog.resolveIntTierLabels(
            context, input.locale, tier, SportingJourneyTierCatalog.PIONEER_TIER_YEARS,
            R.string.sporting_journey_badge_pioneer_tier_sub, "%1\$d+ yr",
            SportingJourneyBadgeCatalog.str(context, R.string.sporting_journey_badge_pioneer_sub, "Longtime Veteran")
        )
        val story = if (tier.isUnlocked) {
            SportingJourneyBadgeCatalog.strFmt(
                context, R.string.sporting_journey_badge_pioneer_story_text,
                "Training with aTrainingTracker for %1\$d days.", input.locale, input.daysSinceFirst
            )
        } else {
            SportingJourneyBadgeCatalog.buildLockedStory(context, nextLabel, input.locale)
        }
        return SportingJourneyBadgeCatalog.progressiveBadge(
            context, input.locale, SportingBadgeType.PIONEER_ATHLETE,
            SportingJourneyBadgeCatalog.str(
                context, R.string.sporting_journey_badge_pioneer_title, "ANT+ & BLE Pioneer"
            ),
            subtitle,
            SportingJourneyBadgeCatalog.str(
                context, R.string.sporting_journey_badge_pioneer_story_title, "Long-term History"
            ),
            story, null, tier, nextTitle, nextLabel
        )
    }
}
