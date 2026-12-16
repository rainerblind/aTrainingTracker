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

package com.atrainingtracker.trainingtracker.routes

import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter

/**
 * State representing return navigation and dynamic elevation-aware arrival metrics
 * (REQ-MAP-029, REQ-MAP-086.2).
 */
data class ReturnNavigationState(
    val isActive: Boolean = false,
    val destinationName: String = "",
    val isHomeDestination: Boolean = false,
    val remainingDistanceMeters: Double = 0.0,
    val remainingElevationGainMeters: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val formattedDuration: String = "",
    val formattedClockTime: String = "",
    val isReverseReturn: Boolean = false,
    val isTakeMeHomeMode: Boolean = false,
    val snappedRouteId: Long? = null,
    val isDismissed: Boolean = false
) {
    val formattedRemainingDistance: String
        get() = distanceFormatter.format_with_units(remainingDistanceMeters)

    val formattedRemainingClimb: String
        get() = "+${altitudeFormatter.format_with_units(remainingElevationGainMeters)}"

    val hasRemainingMetrics: Boolean
        get() = isActive && remainingDistanceMeters > 0.0 && !isDismissed

    companion object {
        // Stateless, thread-safe formatters shared across reads to avoid per-recomposition allocations.
        private val distanceFormatter = DistanceFormatter()
        private val altitudeFormatter = AltitudeFormatter()
    }
}
