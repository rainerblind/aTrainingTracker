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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.util.MetricFormatterContext
import kotlin.math.abs

private const val MIN_VALID_SPEED_MPS = 0.001
private const val SPEED_EQUALITY_EPSILON = 1e-5
private const val COLLAPSED_LAPS_LIMIT = 3

/**
 * Pure helper functions for lap badge computation and list display logic.
 */
object WorkoutLapsHelper {
    const val WEIGHT_LAP_NAME = 1.35f
    const val WEIGHT_TIME = 0.9f
    const val WEIGHT_DISTANCE = 1.2f
    const val WEIGHT_PACE_SPEED = 0.8f
    const val BADGE_WIDTH_DP = 26

    enum class PerformanceBadge { FASTEST_RABBIT, SLOWEST_HEDGEHOG, NONE }

    fun determineBadges(laps: List<LapData>): Map<Long, PerformanceBadge> {
        val validSpeeds = laps.map { it.speedAverageMps }.filter { it > MIN_VALID_SPEED_MPS }
        val fastestSpeed = validSpeeds.maxOrNull()
        val slowestSpeed = validSpeeds.minOrNull()
        val hasDistinctRange = validSpeeds.distinct().size > 1 && fastestSpeed != null && slowestSpeed != null
        return if (!hasDistinctRange) {
            emptyMap()
        } else {
            laps.associate { lap ->
                val badge = when {
                    abs(lap.speedAverageMps - fastestSpeed) < SPEED_EQUALITY_EPSILON ->
                        PerformanceBadge.FASTEST_RABBIT
                    abs(lap.speedAverageMps - slowestSpeed) < SPEED_EQUALITY_EPSILON ->
                        PerformanceBadge.SLOWEST_HEDGEHOG
                    else -> PerformanceBadge.NONE
                }
                lap.lapNr to badge
            }
        }
    }

    fun getDisplayedRows(rows: List<LapRowUiState>, isExpanded: Boolean): List<LapRowUiState> {
        return if (isExpanded || rows.size <= COLLAPSED_LAPS_LIMIT) {
            rows
        } else {
            rows.take(COLLAPSED_LAPS_LIMIT)
        }
    }

    fun shouldShowVisualizer(mode: LapDisplayMode): Boolean =
        mode == LapDisplayMode.VISUALIZER_ONLY

    fun shouldShowTable(mode: LapDisplayMode): Boolean =
        mode == LapDisplayMode.TABLE_ONLY

    /**
     * Pure mapper function converting domain [LapData] models and formatters into immutable
     * [LapRowUiState]s.
     */
    @Suppress("LongParameterList")
    fun buildLapRowUiStates(
        laps: List<LapData>,
        bSportType: BSportType = BSportType.UNKNOWN,
        timeFormatter: (Long) -> String,
        distanceFormatter: (Double) -> String,
        paceFormatter: (Double) -> String,
        speedFormatter: (Double) -> String,
        fastestBadgeDescription: String? = null,
        slowestBadgeDescription: String? = null,
        onLapClick: ((LapData) -> Unit)? = null
    ): List<LapRowUiState> {
        if (laps.isEmpty()) return emptyList()
        val isRunningSport = (bSportType == BSportType.RUN)
        val badges = determineBadges(laps)

        return laps.mapIndexed { index, lap ->
            val lapIndex = index + 1
            val displayName = lap.getDisplayName(lapIndex)
            val badge = badges[lap.lapNr] ?: PerformanceBadge.NONE
            val badgeEmoji = when (badge) {
                PerformanceBadge.FASTEST_RABBIT -> "\uD83D\uDC07"
                PerformanceBadge.SLOWEST_HEDGEHOG -> "\uD83E\uDD94"
                PerformanceBadge.NONE -> null
            }
            val badgeDesc = when (badge) {
                PerformanceBadge.FASTEST_RABBIT -> fastestBadgeDescription
                PerformanceBadge.SLOWEST_HEDGEHOG -> slowestBadgeDescription
                PerformanceBadge.NONE -> null
            }

            val speedPaceFormatted = if (isRunningSport) {
                if (lap.speedAverageMps > MIN_VALID_SPEED_MPS) {
                    paceFormatter(1.0 / lap.speedAverageMps)
                } else {
                    "--"
                }
            } else {
                speedFormatter(lap.speedAverageMps)
            }

            LapRowUiState(
                lapNr = lap.lapNr,
                displayName = displayName,
                description = lap.description,
                timeFormatted = timeFormatter(lap.timeTotalS.toLong()),
                distanceFormatted = distanceFormatter(lap.distanceTotalM),
                speedPaceFormatted = speedPaceFormatted,
                badgeEmoji = badgeEmoji,
                badgeDescription = badgeDesc,
                onClick = if (onLapClick != null) {
                    { onLapClick(lap) }
                } else {
                    null
                }
            )
        }
    }

    /**
     * Overload using central [MetricFormatterContext].
     */
    fun buildLapRowUiStates(
        laps: List<LapData>,
        bSportType: BSportType = BSportType.UNKNOWN,
        formatters: MetricFormatterContext,
        fastestBadgeDescription: String? = null,
        slowestBadgeDescription: String? = null,
        onLapClick: ((LapData) -> Unit)? = null
    ): List<LapRowUiState> {
        return buildLapRowUiStates(
            laps = laps,
            bSportType = bSportType,
            timeFormatter = { formatters.time.format(it) },
            distanceFormatter = { formatters.distance.format_with_units(it) },
            paceFormatter = { formatters.pace.format(it) },
            speedFormatter = { formatters.speed.format(it) },
            fastestBadgeDescription = fastestBadgeDescription,
            slowestBadgeDescription = slowestBadgeDescription,
            onLapClick = onLapClick
        )
    }
}
