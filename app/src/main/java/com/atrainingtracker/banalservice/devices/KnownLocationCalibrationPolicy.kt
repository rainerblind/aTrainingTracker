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

package com.atrainingtracker.banalservice.devices

import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM domain policy gating automatic barometric altimeter calibration from Known Locations
 * (`StartLocation2Altitude.db`) strictly independently of the user-configured 200-300 m
 * location-naming geofence radius (`REQ-FIL-051`, `ATT-9753`).
 *
 * Shared across both automatic calibration entry points:
 * - [AttFusedDevice] / [AttFusedVerticalController] (barometric sensor warmup)
 * - `TrackingTabsViewModel.locationCalibrationStatus` (1-Hz live cockpit geofence monitor)
 */
object KnownLocationCalibrationPolicy {

    /** Maximum horizontal distance from a Known Location center for automatic barometric calibration. */
    const val MAX_CALIBRATION_PROXIMITY_METERS: Double = 30.0

    /** Maximum trusted GNSS horizontal accuracy (1-sigma CEP) allowed for automatic calibration. */
    const val MAX_CALIBRATION_GNSS_ACCURACY_METERS: Double = 15.0

    /** Maximum allowed disagreement between an unlocked Known Location and local DEM at the user's position. */
    const val MAX_UNLOCKED_DEM_DISAGREEMENT_METERS: Double = 15.0

    /** Base allowed delta (m) for already-calibrated mid-workout automatic recalibration. */
    const val BASE_MID_WORKOUT_AUTO_DELTA_METERS: Double = 10.0

    /** Additional allowed barometric weather-drift budget (m/h) for mid-workout automatic recalibration. */
    const val MAX_BARO_WEATHER_DRIFT_METERS_PER_HOUR: Double = 15.0

    /** Upper cap (m) on the mid-workout automatic recalibration drift envelope. */
    const val MAX_MID_WORKOUT_AUTO_DELTA_CAP_METERS: Double = 30.0

    /** Lower exclusive physical sanity bound for reference altitude (m). */
    const val MIN_VALID_ALTITUDE_METERS: Double = -500.0

    /** Upper exclusive physical sanity bound for reference altitude (m). */
    const val MAX_VALID_ALTITUDE_METERS: Double = 9000.0

    private const val EARTH_RADIUS_METERS: Double = 6371000.0
    private const val MILLIS_PER_HOUR: Double = 3_600_000.0

    enum class RejectionReason {
        NONE,
        INVALID_ALTITUDE,
        INVALID_GEOFENCE_RADIUS,
        OUTSIDE_CALIBRATION_PROXIMITY,
        UNTRUSTED_GNSS_ACCURACY,
        NON_AUTHORITATIVE_MID_WORKOUT,
        UNLOCKED_DEM_MISMATCH,
        IMPLAUSIBLE_MID_WORKOUT_DELTA
    }

    data class Decision(
        val shouldCalibrate: Boolean,
        val reason: RejectionReason,
        val effectiveCalibrationRadiusMeters: Double
    )

    /**
     * Pure-JVM Haversine great-circle distance in meters between two WGS84 coordinates.
     * Returns [Double.POSITIVE_INFINITY] if any input coordinate is non-finite.
     */
    @JvmStatic
    fun haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) {
            return Double.POSITIVE_INFINITY
        }
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val a = (sinDLat * sinDLat +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sinDLon * sinDLon)
            .coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Returns `true` iff [accuracyMeters] is a finite, strictly positive GNSS horizontal accuracy
     * within [MAX_CALIBRATION_GNSS_ACCURACY_METERS].
     */
    @JvmStatic
    fun isTrustedGnssAccuracy(accuracyMeters: Double?): Boolean {
        return accuracyMeters != null &&
            accuracyMeters.isFinite() &&
            accuracyMeters > 0.0 &&
            accuracyMeters <= MAX_CALIBRATION_GNSS_ACCURACY_METERS
    }

    /**
     * Computes the maximum plausible mid-workout automatic recalibration delta (m) given elapsed
     * milliseconds since the prior calibration.
     */
    @JvmStatic
    fun maxMidWorkoutAutoDeltaMeters(elapsedSinceLastCalibrationMs: Long): Double {
        val elapsedHours = if (elapsedSinceLastCalibrationMs > 0L) {
            elapsedSinceLastCalibrationMs / MILLIS_PER_HOUR
        } else {
            0.0
        }
        return min(
            MAX_MID_WORKOUT_AUTO_DELTA_CAP_METERS,
            BASE_MID_WORKOUT_AUTO_DELTA_METERS + MAX_BARO_WEATHER_DRIFT_METERS_PER_HOUR * elapsedHours
        )
    }

    /**
     * Evaluates whether an automatic Known Location barometric altimeter calibration is permitted.
     * Manual user calibration (`TrackingTabsViewModel.calibrateAltitude`) bypasses this policy.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluate(
        distanceMeters: Double,
        geofenceRadiusMeters: Int,
        accuracyMeters: Double?,
        referenceAltitudeMeters: Double,
        isLocked: Boolean,
        elevationSource: ElevationSource?,
        localDemAltitudeMeters: Double? = null,
        isActiveWorkout: Boolean = false,
        isAlreadyCalibrated: Boolean = false,
        currentCalibratedAltitudeMeters: Double? = null,
        elapsedSinceLastCalibrationMs: Long = -1L
    ): Decision {
        if (!referenceAltitudeMeters.isFinite() ||
            referenceAltitudeMeters <= MIN_VALID_ALTITUDE_METERS ||
            referenceAltitudeMeters >= MAX_VALID_ALTITUDE_METERS
        ) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.INVALID_ALTITUDE,
                effectiveCalibrationRadiusMeters = 0.0
            )
        }

        if (geofenceRadiusMeters <= 0) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.INVALID_GEOFENCE_RADIUS,
                effectiveCalibrationRadiusMeters = 0.0
            )
        }

        val effectiveRadius = min(geofenceRadiusMeters.toDouble(), MAX_CALIBRATION_PROXIMITY_METERS)
        if (!distanceMeters.isFinite() || distanceMeters < 0.0 || distanceMeters > effectiveRadius) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY,
                effectiveCalibrationRadiusMeters = effectiveRadius
            )
        }

        if (!isTrustedGnssAccuracy(accuracyMeters)) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.UNTRUSTED_GNSS_ACCURACY,
                effectiveCalibrationRadiusMeters = effectiveRadius
            )
        }

        val isAuthoritative = isLocked || elevationSource == ElevationSource.MANUAL_USER
        if (isActiveWorkout && isAlreadyCalibrated && !isAuthoritative) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.NON_AUTHORITATIVE_MID_WORKOUT,
                effectiveCalibrationRadiusMeters = effectiveRadius
            )
        }

        if (!isAuthoritative &&
            localDemAltitudeMeters != null &&
            localDemAltitudeMeters.isFinite() &&
            abs(referenceAltitudeMeters - localDemAltitudeMeters) > MAX_UNLOCKED_DEM_DISAGREEMENT_METERS
        ) {
            return Decision(
                shouldCalibrate = false,
                reason = RejectionReason.UNLOCKED_DEM_MISMATCH,
                effectiveCalibrationRadiusMeters = effectiveRadius
            )
        }

        if (isActiveWorkout &&
            isAlreadyCalibrated &&
            currentCalibratedAltitudeMeters != null &&
            currentCalibratedAltitudeMeters.isFinite()
        ) {
            val deltaMeters = abs(referenceAltitudeMeters - currentCalibratedAltitudeMeters)
            val maxAllowedDelta = maxMidWorkoutAutoDeltaMeters(elapsedSinceLastCalibrationMs)
            if (deltaMeters > maxAllowedDelta) {
                return Decision(
                    shouldCalibrate = false,
                    reason = RejectionReason.IMPLAUSIBLE_MID_WORKOUT_DELTA,
                    effectiveCalibrationRadiusMeters = effectiveRadius
                )
            }
        }

        return Decision(
            shouldCalibrate = true,
            reason = RejectionReason.NONE,
            effectiveCalibrationRadiusMeters = effectiveRadius
        )
    }
}
