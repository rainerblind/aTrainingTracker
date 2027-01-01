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

package com.atrainingtracker.trainingtracker.util

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.repositories.RadarTrafficSummary
import java.util.Locale

/**
 * Formats a [RadarTrafficSummary] into a concise, standardized single-line string
 * suitable for Strava activity descriptions and workout share texts (`REQ-RAD-007`, `REQ-ARC-013.1`).
 */
object RadarTrafficSummaryFormatter {

    /**
     * Builds the localized Radar Traffic & Close-Pass Summary single line.
     *
     * @param summary The post-workout radar traffic aggregation model, or null.
     * @param context Application context used for localized string resources.
     * @return Formatted single-line string, or null if summary is null or has zero vehicle passes.
     */
    fun format(summary: RadarTrafficSummary?, context: Context): String? {
        if (summary == null || summary.totalVehicles <= 0) {
            return null
        }

        val densityStr = String.format(Locale.getDefault(), "%.1f", summary.vehiclesPerKm.finiteNonNegative())
        val parts = mutableListOf(
            context.getString(R.string.radar_summary_header, summary.totalVehicles, densityStr)
        )
        val safeMinPassingDist = summary.minPassingDistanceM?.takeIf { it.isFinite() && it >= 0.0 }
        val hasV2Metrics = summary.closePassCount > 0 || summary.heavyVehicleCount > 0 || safeMinPassingDist != null
        val maxVehKmh = Math.round(summary.maxVehicleSpeedMps.finiteNonNegative() * 3.6).toInt()

        if (hasV2Metrics) {
            appendV2Parts(parts, summary, safeMinPassingDist, context)
            parts.add(context.getString(R.string.radar_summary_max_speed_simple, maxVehKmh.toString()))
        } else {
            val maxAppKmh = Math.round(summary.maxApproachSpeedMps.finiteNonNegative() * 3.6).toInt()
            parts.add(context.getString(R.string.radar_summary_max_speed, maxVehKmh.toString(), maxAppKmh.toString()))
        }

        return parts.joinToString(" • ")
    }

    private fun Double.finiteNonNegative(): Double = takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

    private fun appendV2Parts(
        parts: MutableList<String>,
        summary: RadarTrafficSummary,
        safeMinPassingDist: Double?,
        context: Context
    ) {
        if (summary.closePassCount > 0) {
            val minDistStr = String.format(Locale.getDefault(), "%.2f", safeMinPassingDist ?: 1.5)
            val closePassStr = if (summary.closePassCount == 1) {
                context.getString(R.string.radar_summary_close_passes_singular, minDistStr)
            } else {
                context.getString(R.string.radar_summary_close_passes, summary.closePassCount, minDistStr)
            }
            parts.add(closePassStr)
        }
        if (summary.heavyVehicleCount > 0) {
            val heavyVehStr = if (summary.heavyVehicleCount == 1) {
                context.getString(R.string.radar_summary_heavy_vehicles_singular)
            } else {
                context.getString(R.string.radar_summary_heavy_vehicles, summary.heavyVehicleCount)
            }
            parts.add(heavyVehStr)
        }
    }
}
