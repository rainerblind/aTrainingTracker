package com.atrainingtracker.trainingtracker.routes

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure geodesic calculation utilities for great-circle distance and initial azimuth bearing.
 *
 * Implements standard spherical trigonometry algorithms (WGS-84 radius 6371 km) with zero
 * Android framework dependencies, ensuring fast deterministic execution in background navigation
 * algorithms and headless unit tests.
 */
object GeoUtils {

    const val EARTH_RADIUS_METERS = 6371000.0

    private const val FULL_CIRCLE_DEGREES = 360.0
    private const val HALF_CIRCLE_DEGREES = 180.0
    private const val SIGNED_DELTA_OFFSET_DEGREES = 540.0
    private const val MIN_LATITUDE_DEGREES = -90.0
    private const val MAX_LATITUDE_DEGREES = 90.0
    private const val MIN_LONGITUDE_DEGREES = -180.0
    private const val MAX_LONGITUDE_DEGREES = 180.0
    private const val NULL_ISLAND_EPSILON_DEGREES = 1e-5

    /**
     * Calculates the great-circle geodesic distance in meters between two geographic coordinates
     * using the Haversine formula.
     *
     * @param lat1 Latitude of first point in degrees
     * @param lon1 Longitude of first point in degrees
     * @param lat2 Latitude of second point in degrees
     * @param lon2 Longitude of second point in degrees
     * @param earthRadiusMeters Mean Earth radius in meters (defaults to 6,371,000.0 m)
     * @return Distance in meters
     */
    @JvmOverloads
    fun haversineDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        earthRadiusMeters: Double = EARTH_RADIUS_METERS
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val a = (
            sinHalfLat * sinHalfLat +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sinHalfLon * sinHalfLon
            ).coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return earthRadiusMeters * c
    }

    /**
     * Computes the initial forward azimuth bearing in degrees clockwise from True North (0°..360°)
     * along the great-circle path from (lat1, lng1) to (lat2, lng2).
     *
     * @param lat1 Latitude of source point in degrees
     * @param lng1 Longitude of source point in degrees
     * @param lat2 Latitude of target point in degrees
     * @param lng2 Longitude of target point in degrees
     * @return Normalized azimuth bearing in degrees [0.0, 360.0)
     */
    fun calculateInitialBearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaLambda = Math.toRadians(lng2 - lng1)

        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        val theta = atan2(y, x)

        return (Math.toDegrees(theta) + FULL_CIRCLE_DEGREES) % FULL_CIRCLE_DEGREES
    }

    /**
     * Computes the unsigned smallest angular difference between two bearings in degrees `[0.0, 180.0]`.
     */
    fun angularDifferenceDegrees(angle1: Double, angle2: Double): Double {
        val diff = abs((angle1 - angle2) % FULL_CIRCLE_DEGREES)
        return if (diff > HALF_CIRCLE_DEGREES) FULL_CIRCLE_DEGREES - diff else diff
    }

    /**
     * Computes the signed angle difference (`targetBearing - referenceBearing`) normalized to `[-180.0, 180.0]`.
     */
    fun signedAngleDeltaDegrees(targetBearing: Double, referenceBearing: Double): Double {
        val wrapped = ((targetBearing - referenceBearing) % FULL_CIRCLE_DEGREES + SIGNED_DELTA_OFFSET_DEGREES) %
            FULL_CIRCLE_DEGREES
        return wrapped - HALF_CIRCLE_DEGREES
    }

    /**
     * Evaluates whether the given geographic coordinates represent a valid, authentic GPS fix (REQ-UI-448.3).
     *
     * Coordinates are considered valid iff:
     * 1. Both latitude and longitude are non-null and finite (not NaN or Infinite).
     * 2. Latitude is within standard WGS-84 bounds [-90.0, 90.0].
     * 3. Longitude is within standard WGS-84 bounds [-180.0, 180.0].
     * 4. Coordinates do NOT point to "Null Island" (`abs(lat) < 1e-5 && abs(lng) < 1e-5`), which
     *    typically results from zeroed EXIF rational tags (0/1, 0/1) or uninitialized SQLite columns.
     *
     * @param latitude Latitude in degrees, or null.
     * @param longitude Longitude in degrees, or null.
     * @return true if coordinates represent a valid, non-Null-Island position.
     */
    @JvmStatic
    fun isValidGpsCoordinate(latitude: Double?, longitude: Double?): Boolean {
        val valid = latitude != null &&
            longitude != null &&
            latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in MIN_LATITUDE_DEGREES..MAX_LATITUDE_DEGREES &&
            longitude in MIN_LONGITUDE_DEGREES..MAX_LONGITUDE_DEGREES &&
            !(abs(latitude) < NULL_ISLAND_EPSILON_DEGREES && abs(longitude) < NULL_ISLAND_EPSILON_DEGREES)
        return valid
    }
}
