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

package com.atrainingtracker.trainingtracker.domain.pauses

import java.util.Locale
import kotlin.math.abs

/**
 * Classification of how a workout pause originated (`REQ-WKO-042.1`).
 */
enum class WorkoutPauseType {
    AUTO,
    MANUAL,
    UNKNOWN;

    companion object {
        /**
         * Safely parses a persisted [WorkoutPauseType] name, defaulting to [UNKNOWN].
         */
        @JvmStatic
        fun fromStoredValue(raw: String?): WorkoutPauseType {
            val normalized = raw?.trim()?.uppercase(Locale.US) ?: return UNKNOWN
            return entries.firstOrNull { it.name == normalized } ?: UNKNOWN
        }
    }
}

/**
 * Provenance of pauses returned by `WorkoutPauseRepository` (`REQ-WKO-042.3`), shared with `ATT-9904`.
 */
enum class WorkoutPauseSource {
    EXPLICIT,
    RETROACTIVE_SAMPLES
}

/**
 * Immutable domain representation of a single workout pause (`REQ-WKO-042.1`, `REQ-WKO-042.3`).
 */
data class WorkoutPause(
    val id: Long = 0L,
    val workoutId: Long,
    val pauseType: WorkoutPauseType,
    val startTimeMs: Long,
    val endTimeMs: Long?,
    val durationSec: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val distanceM: Double? = null,
    val source: WorkoutPauseSource = WorkoutPauseSource.EXPLICIT
) {
    /**
     * `true` iff [latitude] and [longitude] form a finite, in-bounds, non-Null-Island coordinate.
     */
    val hasValidLocation: Boolean
        get() = WorkoutPauseGeoSanitizer.isValidCoordinate(latitude, longitude)
}

/**
 * Unified query result returned by `WorkoutPauseRepository` for both `ATT-9895` and `ATT-9904`.
 */
data class WorkoutPauseQueryResult(
    val pauses: List<WorkoutPause>,
    val source: WorkoutPauseSource
) {
    /** Pauses that carry a valid mappable GPS fix. */
    val mappablePauses: List<WorkoutPause>
        get() = pauses.filter { it.hasValidLocation }
}

/**
 * Coordinate validation helper rejecting non-finite, out-of-range, and Null-Island `(0.0, 0.0)`
 * coordinates (`docs/coding_standards.md` §5.9, `REQ-WKO-042.2`).
 */
object WorkoutPauseGeoSanitizer {
    private const val MAX_LATITUDE = 90.0
    private const val MAX_LONGITUDE = 180.0
    private const val NULL_ISLAND_EPSILON = 1e-5

    /**
     * Returns `true` when [latitude] and [longitude] represent a usable geographic fix.
     */
    @JvmStatic
    fun isValidCoordinate(latitude: Double?, longitude: Double?): Boolean =
        latitude != null &&
            longitude != null &&
            latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -MAX_LATITUDE..MAX_LATITUDE &&
            longitude in -MAX_LONGITUDE..MAX_LONGITUDE &&
            !(abs(latitude) < NULL_ISLAND_EPSILON && abs(longitude) < NULL_ISLAND_EPSILON)

    /**
     * Returns a sanitized `(lat, lng)` pair or `(null, null)` when coordinates are invalid.
     */
    @JvmStatic
    fun sanitizeOrNull(latitude: Double?, longitude: Double?): Pair<Double?, Double?> =
        if (isValidCoordinate(latitude, longitude)) latitude to longitude else null to null
}

/**
 * Compact duration formatting for Workout Detail map pill markers (`REQ-WKO-042.4`).
 */
object WorkoutPauseDurationFormatter {
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L

    /**
     * Formats [durationSec] into compact pill strings: `45s`, `3:12`, or `1:05:12`.
     */
    @JvmStatic
    fun formatPillDuration(durationSec: Long): String {
        val clamped = durationSec.coerceAtLeast(0L)
        if (clamped < SECONDS_PER_MINUTE) {
            return "${clamped}s"
        }
        val hours = clamped / SECONDS_PER_HOUR
        val minutes = (clamped % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = clamped % SECONDS_PER_MINUTE
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}
