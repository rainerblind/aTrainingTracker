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

package com.atrainingtracker.trainingtracker.climbs

import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.google.android.gms.maps.model.LatLng
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure geometric and corridor engine for identifying, deduplicating, and consolidating
 * overlapping climbs along identical road segments (REQ-CLM-011, TST-CLM-011, REQ-GEO-005.1).
 */
object ClimbDeduplicator {

    const val DEFAULT_ENDPOINT_THRESHOLD_METERS = 100.0f
    const val DEFAULT_CORRIDOR_TOLERANCE_METERS = 40.0
    const val DEFAULT_MIN_OVERLAP_FRACTION = 0.70
    const val MAX_HEADING_DIFFERENCE_DEGREES = 45.0

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val FULL_CIRCLE_DEGREES = 360.0
    private const val HALF_FACTOR = 0.5
    private const val GAIN_RELATIVE_TOLERANCE = 0.50
    private const val GAIN_ABSOLUTE_TOLERANCE_METERS = 25.0
    private const val CORRIDOR_SAMPLE_DIVISOR = 15

    /**
     * Pure spherical distance calculation (Haversine formula) in meters with clamped radicand
     * preventing `NaN` on antipodal points (`REQ-GEO-005.1`).
     */
    private fun isFinitePair(lat: Double, lng: Double): Boolean = lat.isFinite() && lng.isFinite()

    fun computeDistanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        if (!isFinitePair(lat1, lng1) || !isFinitePair(lat2, lng2)) {
            return Double.NaN
        }
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(GeoMath.wrapDeltaLongitude(lng2 - lng1))
        val rawA = sin(dLat / 2.0).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2.0).pow(2)
        val a = rawA.coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Calculates the forward azimuth / heading in degrees (`[0.0, 360.0)`) from `(lat1, lng1)` to `(lat2, lng2)`.
     */
    fun computeHeading(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLng = Math.toRadians(GeoMath.wrapDeltaLongitude(lng2 - lng1))
        val lat1Rad = Math.toRadians(lat1)
        val lat2Rad = Math.toRadians(lat2)
        val y = sin(dLng) * cos(lat2Rad)
        val x = cos(lat1Rad) * sin(lat2Rad) - sin(lat1Rad) * cos(lat2Rad) * cos(dLng)
        val heading = Math.toDegrees(atan2(y, x))
        return (heading + FULL_CIRCLE_DEGREES) % FULL_CIRCLE_DEGREES
    }

    /**
     * Computes the perpendicular distance in meters from point [p] to segment `[[a], [b]]`
     * via canonical [GeoMath.distanceToSegmentMeters] (REQ-GEO-003).
     */
    fun distanceToSegmentMeters(p: LatLng, a: LatLng, b: LatLng): Double =
        GeoMath.distanceToSegmentMeters(p, a, b)

    enum class MetadataPreFilterResult {
        NO_MATCH,
        ENDPOINT_MATCH,
        NEEDS_CORRIDOR_CHECK
    }

    /**
     * Computes a conservative axis-aligned bounding box from climb endpoints and total path length
     * using the triangle-inequality ellipse bound with antimeridian wraparound safety
     * (`REQ-STB-021.1`, `REQ-GEO-005.1`).
     */
    fun buildConservativeBoundingBox(
        startLat: Double,
        startLng: Double,
        endLat: Double,
        endLng: Double,
        distanceMeters: Double
    ): GeoBoundingBox {
        val minLa = minOf(startLat, endLat)
        val maxLa = maxOf(startLat, endLat)
        val (minLn, maxLn) = GeoBoundingBox.minimalLongitudeSpan(listOf(startLng, endLng))
        val straightDist = computeDistanceMeters(startLat, startLng, endLat, endLng)
        if (!straightDist.isFinite() || !distanceMeters.isFinite() || distanceMeters <= straightDist) {
            return GeoBoundingBox(minLa, maxLa, minLn, maxLn)
        }
        val slackSq = (distanceMeters * distanceMeters - straightDist * straightDist).coerceAtLeast(0.0)
        val slackMeters = HALF_FACTOR * sqrt(slackSq)
        val meanLat = (minLa + maxLa) / 2.0
        val deltaLat = GeoMath.metersToLatitudeDegrees(slackMeters, meanLat)
        val deltaLng = GeoMath.metersToLongitudeDegrees(slackMeters, meanLat)
        val (expandedMinLng, expandedMaxLng) = GeoBoundingBox.expandLongitudeSpan(minLn, maxLn, deltaLng)
        return GeoBoundingBox(
            minLat = minLa - deltaLat,
            maxLat = maxLa + deltaLat,
            minLng = expandedMinLng,
            maxLng = expandedMaxLng
        )
    }

    /**
     * Evaluates Steps 0–3 of [isDuplicateOrOverlapping] using lightweight climb metadata only,
     * allowing callers to resolve endpoint matches or reject non-candidates without loading `pathPoints`
     * (REQ-CLM-011.1, REQ-STB-021.1).
     */
    @Suppress("LongParameterList")
    fun preFilterMetadata(
        idA: Long,
        boxA: GeoBoundingBox,
        startLatA: Double,
        startLngA: Double,
        endLatA: Double,
        endLngA: Double,
        gainA: Double,
        idB: Long,
        boxB: GeoBoundingBox,
        startLatB: Double,
        startLngB: Double,
        endLatB: Double,
        endLngB: Double,
        gainB: Double,
        thresholdMeters: Float = DEFAULT_ENDPOINT_THRESHOLD_METERS
    ): MetadataPreFilterResult {
        val effectiveThreshold = maxOf(thresholdMeters, DEFAULT_ENDPOINT_THRESHOLD_METERS)
        return when {
            idA != 0L && idA == idB -> MetadataPreFilterResult.ENDPOINT_MATCH
            !boxA.overlaps(boxB, effectiveThreshold.toDouble()) -> MetadataPreFilterResult.NO_MATCH
            else -> evaluateEndpointAndHeadingPreFilter(
                startLatA, startLngA, endLatA, endLngA, gainA,
                startLatB, startLngB, endLatB, endLngB, gainB,
                effectiveThreshold
            )
        }
    }

    @Suppress("LongParameterList")
    private fun evaluateEndpointAndHeadingPreFilter(
        startLatA: Double,
        startLngA: Double,
        endLatA: Double,
        endLngA: Double,
        gainA: Double,
        startLatB: Double,
        startLngB: Double,
        endLatB: Double,
        endLngB: Double,
        gainB: Double,
        effectiveThreshold: Float
    ): MetadataPreFilterResult {
        val startDist = computeDistanceMeters(startLatA, startLngA, startLatB, startLngB)
        val endDist = computeDistanceMeters(endLatA, endLngA, endLatB, endLngB)
        if (startDist <= effectiveThreshold && endDist <= effectiveThreshold) {
            return MetadataPreFilterResult.ENDPOINT_MATCH
        }
        val headingA = computeHeading(startLatA, startLngA, endLatA, endLngA)
        val headingB = computeHeading(startLatB, startLngB, endLatB, endLngB)
        val diff = abs(headingA - headingB)
        val bearingDiff = minOf(diff, FULL_CIRCLE_DEGREES - diff)
        val maxGain = maxOf(gainA, gainB)
        val gainCompatible = abs(gainA - gainB) <= maxGain * GAIN_RELATIVE_TOLERANCE + GAIN_ABSOLUTE_TOLERANCE_METERS
        return if (bearingDiff <= MAX_HEADING_DIFFERENCE_DEGREES && gainCompatible) {
            MetadataPreFilterResult.NEEDS_CORRIDOR_CHECK
        } else {
            MetadataPreFilterResult.NO_MATCH
        }
    }

    /**
     * Evaluates whether two climbs represent identical or heavily overlapping ascents along
     * the same road segment (REQ-CLM-011.1).
     */
    fun isDuplicateOrOverlapping(
        climbA: Climb,
        climbB: Climb,
        thresholdMeters: Float = DEFAULT_ENDPOINT_THRESHOLD_METERS
    ): Boolean {
        val preFilter = preFilterMetadata(
            idA = climbA.id, boxA = climbA.boundingBox,
            startLatA = climbA.startLat, startLngA = climbA.startLng,
            endLatA = climbA.endLat, endLngA = climbA.endLng, gainA = climbA.elevationGainMeters,
            idB = climbB.id, boxB = climbB.boundingBox,
            startLatB = climbB.startLat, startLngB = climbB.startLng,
            endLatB = climbB.endLat, endLngB = climbB.endLng, gainB = climbB.elevationGainMeters,
            thresholdMeters = thresholdMeters
        )
        return when (preFilter) {
            MetadataPreFilterResult.NO_MATCH -> false
            MetadataPreFilterResult.ENDPOINT_MATCH -> true
            MetadataPreFilterResult.NEEDS_CORRIDOR_CHECK -> checkCorridorOverlap(climbA, climbB)
        }
    }

    private fun checkCorridorOverlap(climbA: Climb, climbB: Climb): Boolean {
        val shorter = if (climbA.distanceMeters <= climbB.distanceMeters) climbA else climbB
        val longer = if (climbA.distanceMeters <= climbB.distanceMeters) climbB else climbA
        val shorterPoints = resolveLatLngPath(shorter)
        val longerPoints = resolveLatLngPath(longer)

        val step = maxOf(1, shorterPoints.size / CORRIDOR_SAMPLE_DIVISOR)
        val samplePoints = shorterPoints.filterIndexed { index, _ ->
            index % step == 0 || index == shorterPoints.lastIndex
        }
        if (samplePoints.isEmpty()) return false

        val totalSamples = samplePoints.size
        val requiredMatches = ceil(totalSamples * DEFAULT_MIN_OVERLAP_FRACTION).toInt()
        var matchedCount = 0
        var index = 0

        while (
            index < totalSamples &&
            matchedCount < requiredMatches &&
            matchedCount + (totalSamples - index) >= requiredMatches
        ) {
            if (isPointWithinCorridor(samplePoints[index], longerPoints)) {
                matchedCount++
            }
            index++
        }
        return matchedCount >= requiredMatches
    }

    private fun resolveLatLngPath(climb: Climb): List<LatLng> =
        if (climb.pathPoints.size >= 2) {
            climb.pathPoints.map { it.latLng }
        } else {
            listOf(climb.startLatLng, climb.endLatLng)
        }

    private fun isPointWithinCorridor(p: LatLng, polyline: List<LatLng>): Boolean {
        val pLat = p.latitude
        val pLng = p.longitude
        val deltaLat = GeoMath.metersToLatitudeDegrees(DEFAULT_CORRIDOR_TOLERANCE_METERS, pLat)
        val deltaLng = GeoMath.metersToLongitudeDegrees(DEFAULT_CORRIDOR_TOLERANCE_METERS, pLat)
        val pMinLat = pLat - deltaLat
        val pMaxLat = pLat + deltaLat
        val (pMinLng, pMaxLng) = GeoBoundingBox.expandLongitudeSpan(pLng, pLng, deltaLng)

        for (i in 0 until polyline.size - 1) {
            val a = polyline[i]
            val b = polyline[i + 1]
            val segMinLat = minOf(a.latitude, b.latitude)
            val segMaxLat = maxOf(a.latitude, b.latitude)
            if (pMinLat <= segMaxLat && pMaxLat >= segMinLat) {
                val (segMinLng, segMaxLng) = GeoBoundingBox.minimalLongitudeSpan(
                    listOf(a.longitude, b.longitude)
                )
                if (GeoBoundingBox.longitudeSpansOverlap(pMinLng, pMaxLng, segMinLng, segMaxLng) &&
                    distanceToSegmentMeters(p, a, b) <= DEFAULT_CORRIDOR_TOLERANCE_METERS
                ) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Filters a list of climbs for presentation / map rendering, ensuring that only non-overlapping
     * canonical climbs are displayed (REQ-CLM-011.3).
     */
    fun deduplicateForDisplay(
        climbs: List<Climb>,
        thresholdMeters: Float = DEFAULT_ENDPOINT_THRESHOLD_METERS
    ): List<Climb> {
        if (climbs.size < 2) return climbs
        val result = mutableListOf<Climb>()
        for (climb in climbs) {
            if (result.none { isDuplicateOrOverlapping(climb, it, thresholdMeters) }) {
                result.add(climb)
            }
        }
        return result
    }
}
