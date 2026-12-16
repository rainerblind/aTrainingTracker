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

import android.content.Context
import android.text.format.DateFormat
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * Result data class for elevation-aware dynamic ETA predictions (REQ-MAP-029, REQ-MAP-086).
 */
data class EtaResult(
    val remainingDistanceMeters: Double,
    val remainingElevationGainMeters: Double,
    val durationSeconds: Double,
    val clockTimeMillis: Long,
    val formattedClockTime: String,
    val formattedDuration: String
)

/**
 * Standalone calculation engine for elevation-aware dynamic ETA predictions (REQ-MAP-029, REQ-MAP-086.4).
 *
 * Models athletic travel duration using Naismith's rule and VAM (Velocità Ascensionale Media):
 *   T_remaining = (D_remaining / V_flat) + (H_climb / VAM_climb)
 */
object ElevationAwareEtaCalculator {

    // Default flat speeds in m/s (20 km/h for bike, 10 km/h for run, 5 km/h for walk)
    const val DEFAULT_CYCLING_FLAT_SPEED_MPS = 20.0 / 3.6
    const val DEFAULT_RUNNING_FLAT_SPEED_MPS = 10.0 / 3.6
    const val DEFAULT_WALKING_FLAT_SPEED_MPS = 5.0 / 3.6

    // Default VAM (vertical ascent rate) in m/s (500 m/h for bike, 400 m/h for run, 350 m/h for walk)
    const val DEFAULT_CYCLING_VAM_MPS = 500.0 / 3600.0
    const val DEFAULT_RUNNING_VAM_MPS = 400.0 / 3600.0
    const val DEFAULT_WALKING_VAM_MPS = 350.0 / 3600.0

    private const val MIN_LIVE_SPEED_MPS = 1.5
    private const val BIKE_MIN_SPEED_MPS = 3.0
    private const val BIKE_MAX_SPEED_MPS = 15.0
    private const val RUN_MIN_SPEED_MPS = 1.5
    private const val RUN_MAX_SPEED_MPS = 6.0
    private const val WALK_MIN_SPEED_MPS = 0.8
    private const val WALK_MAX_SPEED_MPS = 3.0

    private const val MILLIS_PER_SECOND = 1000.0
    private const val SECONDS_PER_MINUTE = 60L
    private const val HALF_MINUTE_SECONDS = 30L
    private const val MINUTES_PER_HOUR = 60L
    private const val MAX_ETA_DURATION_SECONDS = 365.0 * 86_400.0
    private const val MAX_CACHED_LOCALE_FORMATTERS = 32

    private val formatter24h: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val formatters12h = ConcurrentHashMap<Locale, DateTimeFormatter>()

    /**
     * Calculates hysteresis-filtered positive elevation gain along the remaining forward path
     * segments using [GeoMath.calculateElevationGain] (`2.0 m` dead-band hysteresis).
     */
    @JvmStatic
    @JvmOverloads
    fun calculateClimbAlongPath(
        path: List<PathPoint>,
        startIndex: Int,
        tFraction: Double = 0.0
    ): Double {
        if (path.size < 2 || startIndex < 0 || startIndex >= path.size - 1) return 0.0

        val safeT = if (tFraction.isFinite()) tFraction.coerceIn(0.0, 1.0) else 0.0
        val interpolatedAlt = interpolateAltitude(path[startIndex].altitude, path[startIndex + 1].altitude, safeT)

        val altitudes = Iterable {
            object : Iterator<Double?> {
                private var emitInterpolated = interpolatedAlt != null
                private var idx = startIndex + 1
                override fun hasNext(): Boolean = emitInterpolated || idx < path.size
                override fun next(): Double? {
                    if (emitInterpolated) {
                        emitInterpolated = false
                        return interpolatedAlt
                    }
                    if (idx >= path.size) throw NoSuchElementException()
                    return path[idx++].altitude
                }
            }
        }
        return GeoMath.calculateElevationGain(altitudes)
    }

    /**
     * Calculates hysteresis-filtered positive elevation gain along the path in reverse direction
     * (backtracking to start) using [GeoMath.calculateElevationGain] (`2.0 m` dead-band hysteresis).
     *
     * Supports `endIndex == path.size - 1` when positioned at the terminal route vertex.
     */
    @JvmStatic
    @JvmOverloads
    fun calculateReverseClimbAlongPath(
        path: List<PathPoint>,
        endIndex: Int,
        tFraction: Double = 0.0
    ): Double {
        if (path.size < 2 || endIndex < 0 || endIndex >= path.size) return 0.0

        val safeT = if (tFraction.isFinite()) tFraction.coerceIn(0.0, 1.0) else 0.0
        val interpolatedAlt = if (endIndex < path.size - 1) {
            interpolateAltitude(path[endIndex].altitude, path[endIndex + 1].altitude, safeT)
        } else {
            null
        }

        val altitudes = Iterable {
            object : Iterator<Double?> {
                private var emitInterpolated = interpolatedAlt != null
                private var idx = endIndex
                override fun hasNext(): Boolean = emitInterpolated || idx >= 0
                override fun next(): Double? {
                    if (emitInterpolated) {
                        emitInterpolated = false
                        return interpolatedAlt
                    }
                    if (idx < 0) throw NoSuchElementException()
                    return path[idx--].altitude
                }
            }
        }
        return GeoMath.calculateElevationGain(altitudes)
    }

    /**
     * Calculates the dynamic elevation-aware ETA with bounds/finiteness safety, localized duration
     * strings, and cached 12h/24h arrival clock formatting (REQ-MAP-086.4).
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun calculateEta(
        remainingDistanceMeters: Double,
        remainingClimbMeters: Double,
        currentSpeedMps: Double? = null,
        sportType: BSportType = BSportType.BIKE,
        currentTimeMillis: Long = System.currentTimeMillis(),
        context: Context? = null,
        is24HourFormat: Boolean? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): EtaResult {
        val dist = sanitizeNonNegative(remainingDistanceMeters)
        val climb = sanitizeNonNegative(remainingClimbMeters)

        val effectiveFlatSpeed = resolveEffectiveFlatSpeed(currentSpeedMps, sportType)
        val defaultVam = resolveDefaultVam(sportType)

        val rawDurationSeconds = (dist / effectiveFlatSpeed) + (climb / defaultVam)
        val totalDurationSeconds = if (rawDurationSeconds.isFinite()) {
            rawDurationSeconds.coerceIn(0.0, MAX_ETA_DURATION_SECONDS)
        } else {
            0.0
        }

        val durationMillis = (totalDurationSeconds * MILLIS_PER_SECOND).roundToLong().coerceAtLeast(0L)
        val arrivalClockMillis = safeAddMillis(currentTimeMillis, durationMillis)
        val use24Hour = is24HourFormat ?: resolve24HourPreference(context)

        return EtaResult(
            remainingDistanceMeters = dist,
            remainingElevationGainMeters = climb,
            durationSeconds = totalDurationSeconds,
            clockTimeMillis = arrivalClockMillis,
            formattedClockTime = formatClockTime(arrivalClockMillis, use24Hour, zoneId, locale),
            formattedDuration = formatDuration(totalDurationSeconds, context)
        )
    }

    /**
     * Formats an approximate travel duration in seconds using localized string resources when
     * [context] is available, falling back cleanly to English templates in headless JVM tests.
     */
    @JvmStatic
    @JvmOverloads
    fun formatDuration(durationSeconds: Double, context: Context? = null): String {
        val totalSecs = if (durationSeconds.isFinite()) {
            durationSeconds.coerceIn(0.0, MAX_ETA_DURATION_SECONDS).roundToLong()
        } else {
            0L
        }
        val totalMinutes = (totalSecs + HALF_MINUTE_SECONDS) / SECONDS_PER_MINUTE

        return when {
            totalMinutes < 1L -> resolveString(context, R.string.nav_eta_less_than_min) ?: "< 1 min"
            totalMinutes < MINUTES_PER_HOUR -> {
                resolveString(context, R.string.nav_eta_minutes, totalMinutes) ?: "~$totalMinutes min"
            }
            else -> {
                val hours = totalMinutes / MINUTES_PER_HOUR
                val mins = totalMinutes % MINUTES_PER_HOUR
                if (mins == 0L) {
                    resolveString(context, R.string.nav_eta_hours, hours) ?: "~$hours h"
                } else {
                    resolveString(context, R.string.nav_eta_hours_minutes, hours, mins) ?: "~$hours h $mins min"
                }
            }
        }
    }

    private fun interpolateAltitude(alt1: Double?, alt2: Double?, safeT: Double): Double? {
        val a1 = alt1?.takeIf { it.isFinite() }
        val a2 = alt2?.takeIf { it.isFinite() }
        return if (a1 != null && a2 != null) (a1 + safeT * (a2 - a1)).takeIf { it.isFinite() } else null
    }

    private fun sanitizeNonNegative(value: Double): Double =
        if (value.isFinite()) value.coerceAtLeast(0.0) else 0.0

    private fun resolveEffectiveFlatSpeed(currentSpeedMps: Double?, sportType: BSportType): Double {
        if (currentSpeedMps != null && currentSpeedMps.isFinite() && currentSpeedMps > MIN_LIVE_SPEED_MPS) {
            return when (sportType) {
                BSportType.BIKE -> currentSpeedMps.coerceIn(BIKE_MIN_SPEED_MPS, BIKE_MAX_SPEED_MPS)
                BSportType.RUN -> currentSpeedMps.coerceIn(RUN_MIN_SPEED_MPS, RUN_MAX_SPEED_MPS)
                else -> currentSpeedMps.coerceIn(WALK_MIN_SPEED_MPS, WALK_MAX_SPEED_MPS)
            }
        }
        return when (sportType) {
            BSportType.BIKE -> DEFAULT_CYCLING_FLAT_SPEED_MPS
            BSportType.RUN -> DEFAULT_RUNNING_FLAT_SPEED_MPS
            else -> DEFAULT_WALKING_FLAT_SPEED_MPS
        }
    }

    private fun resolveDefaultVam(sportType: BSportType): Double = when (sportType) {
        BSportType.BIKE -> DEFAULT_CYCLING_VAM_MPS
        BSportType.RUN -> DEFAULT_RUNNING_VAM_MPS
        else -> DEFAULT_WALKING_VAM_MPS
    }

    private fun safeAddMillis(baseMillis: Long, deltaMillis: Long): Long {
        if (deltaMillis <= 0L) return baseMillis
        return if (baseMillis > Long.MAX_VALUE - deltaMillis) Long.MAX_VALUE else baseMillis + deltaMillis
    }

    private fun resolve24HourPreference(context: Context?): Boolean {
        if (context == null) return true
        return try {
            DateFormat.is24HourFormat(context)
        } catch (_: RuntimeException) {
            true
        }
    }

    private fun formatClockTime(
        epochMillis: Long,
        use24Hour: Boolean,
        zoneId: ZoneId,
        locale: Locale
    ): String {
        val formatter = if (use24Hour) {
            formatter24h
        } else {
            if (formatters12h.size >= MAX_CACHED_LOCALE_FORMATTERS && !formatters12h.containsKey(locale)) {
                formatters12h.clear()
            }
            formatters12h.computeIfAbsent(locale) { DateTimeFormatter.ofPattern("h:mm a", it) }
        }
        val safeInstant = try {
            Instant.ofEpochMilli(epochMillis)
        } catch (_: RuntimeException) {
            Instant.EPOCH
        }
        return formatter.format(safeInstant.atZone(zoneId))
    }

    private fun resolveString(context: Context?, resId: Int, vararg args: Any): String? {
        if (context == null) return null
        return try {
            val resolved = if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
            resolved.takeIf { it.isNotBlank() }
        } catch (_: RuntimeException) {
            null
        }
    }
}
