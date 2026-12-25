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

import android.location.Location
import android.os.Build
import android.os.SystemClock
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.google.android.gms.maps.model.LatLng
import java.util.concurrent.ConcurrentHashMap

/**
 * Intelligent background detector that identifies whether the athlete is currently
 * riding or running on a saved route (REQ-MAP-024 / REQ-GEO-004.1 / ATT-1835).
 */
class RouteAutoDetector(
    private val startProximityThresholdMeters: Float = DEFAULT_START_PROXIMITY_METERS,
    private val pathProximityThresholdMeters: Float = DEFAULT_PATH_PROXIMITY_METERS,
    private val headingThresholdDegrees: Float = DEFAULT_HEADING_THRESHOLD_DEGREES,
    private val dismissalCooldownMillis: Long = DEFAULT_DISMISSAL_COOLDOWN_MILLIS,
    private val clockMillis: () -> Long = ::defaultMonotonicMillis
) {

    private val dismissedRoutes = ConcurrentHashMap<Long, Long>()

    /**
     * Evaluates user's current location against available routes.
     * Returns the best candidate RouteWithPath if detected, or null.
     */
    fun evaluate(
        location: Location,
        routes: List<RouteWithPath>,
        currentlyActiveRouteId: Long?,
        currentTimeMillis: Long = clockMillis()
    ): RouteWithPath? {
        return evaluateMatchingRoutes(location, routes, currentlyActiveRouteId, currentTimeMillis).firstOrNull()
    }

    /**
     * Evaluates user's current location against available routes and returns all matching candidates
     * sorted by closest proximity distance ascending, then recency (syncedAt) descending (REQ-UI-289).
     */
    fun evaluateMatchingRoutes(
        location: Location,
        routes: List<RouteWithPath>,
        currentlyActiveRouteId: Long?,
        currentTimeMillis: Long = clockMillis()
    ): List<RouteWithPath> {
        if (routes.isEmpty()) return emptyList()
        pruneExpiredDismissals(currentTimeMillis)

        val matchingRoutes = mutableListOf<Pair<RouteWithPath, Float>>()

        for (route in routes) {
            if (shouldSkipRoute(route, currentlyActiveRouteId, currentTimeMillis)) {
                continue
            }
            val matchedDistance = matchRouteDistance(location, route.path)
            if (matchedDistance != null) {
                matchingRoutes.add(Pair(route, matchedDistance))
            }
        }

        return matchingRoutes
            .sortedWith(
                compareBy<Pair<RouteWithPath, Float>> { it.second }
                    .thenByDescending { it.first.summary.syncedAt }
                    .thenBy { it.first.summary.name }
            )
            .map { it.first }
    }

    private fun shouldSkipRoute(
        route: RouteWithPath,
        currentlyActiveRouteId: Long?,
        currentTimeMillis: Long
    ): Boolean {
        val routeId = route.summary.id
        val isAlreadyActive = currentlyActiveRouteId != null && currentlyActiveRouteId == routeId
        val dismissedAt = dismissedRoutes[routeId]
        val isInCooldown = dismissedAt != null &&
            currentTimeMillis >= dismissedAt &&
            (currentTimeMillis - dismissedAt) < dismissalCooldownMillis
        return isAlreadyActive || isInCooldown || route.path.isEmpty()
    }

    private fun matchRouteDistance(location: Location, path: List<PathPoint>): Float? {
        val useHeading = location.hasBearing() && location.speed >= MIN_HEADING_SPEED_MPS
        val startMatch = matchStartPoint(location, path, useHeading)
        if (startMatch != null) return startMatch
        return findMinimumMatchingSegmentDistance(location, path, useHeading)
    }

    private fun matchStartPoint(location: Location, path: List<PathPoint>, useHeading: Boolean): Float? {
        val startPoint = path.first()
        val distToStart = computeDistanceMeters(
            location.latitude,
            location.longitude,
            startPoint.latLng.latitude,
            startPoint.latLng.longitude
        )
        if (distToStart > startProximityThresholdMeters) return null
        return if (!useHeading || path.size <= 1) {
            distToStart
        } else {
            val segmentBearing = computeBearing(startPoint.latLng, path[1].latLng)
            val angleDiff = computeAngleDifference(location.bearing, segmentBearing)
            if (angleDiff <= headingThresholdDegrees) distToStart else null
        }
    }

    private fun findMinimumMatchingSegmentDistance(
        location: Location,
        path: List<PathPoint>,
        useHeading: Boolean
    ): Float? {
        var bestDistance: Float? = null
        for (i in 0 until (path.size - 1)) {
            val p1 = path[i].latLng
            val p2 = path[i + 1].latLng
            val distToSegment = distanceToSegmentMeters(location.latitude, location.longitude, p1, p2)
            val isCloserMatch = distToSegment <= pathProximityThresholdMeters &&
                (bestDistance == null || distToSegment < bestDistance)
            if (isCloserMatch) {
                val headingMatches = !useHeading ||
                    computeAngleDifference(location.bearing, computeBearing(p1, p2)) <= headingThresholdDegrees
                if (headingMatches) {
                    bestDistance = distToSegment
                }
            }
        }
        return bestDistance
    }

    private fun pruneExpiredDismissals(nowMillis: Long) {
        val iterator = dismissedRoutes.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val elapsed = nowMillis - entry.value
            if (elapsed >= dismissalCooldownMillis) {
                iterator.remove()
            }
        }
    }

    /**
     * Suppresses a route candidate from being suggested again during the cooldown window.
     */
    fun dismissRoute(routeId: Long, currentTimeMillis: Long = clockMillis()) {
        pruneExpiredDismissals(currentTimeMillis)
        dismissedRoutes[routeId] = currentTimeMillis
    }

    /**
     * Clears all cooldown dismissals.
     */
    fun clearDismissals() {
        dismissedRoutes.clear()
    }

    /**
     * Returns the current number of active cooldown dismissal entries (visible for diagnostics/tests).
     */
    internal fun activeDismissalCount(): Int = dismissedRoutes.size

    companion object {
        private const val DEFAULT_START_PROXIMITY_METERS = 100f
        private const val DEFAULT_PATH_PROXIMITY_METERS = 50f
        private const val DEFAULT_HEADING_THRESHOLD_DEGREES = 45f
        private const val DEFAULT_DISMISSAL_COOLDOWN_MILLIS = 15L * 60L * 1000L
        private const val MIN_HEADING_SPEED_MPS = 1.5f
        private const val NANOS_PER_MILLI = 1_000_000L

        private fun defaultMonotonicMillis(): Long {
            return if (Build.VERSION.SDK_INT == 0) {
                System.nanoTime() / NANOS_PER_MILLI
            } else {
                SystemClock.elapsedRealtime()
            }
        }

        fun computeDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            return GeoUtils.haversineDistanceMeters(lat1, lon1, lat2, lon2).toFloat()
        }

        fun computeBearing(
            lat1Deg: Double,
            lon1Deg: Double,
            lat2Deg: Double,
            lon2Deg: Double
        ): Float {
            return GeoUtils.calculateInitialBearing(lat1Deg, lon1Deg, lat2Deg, lon2Deg).toFloat()
        }

        fun computeBearing(from: LatLng, to: LatLng): Float =
            computeBearing(from.latitude, from.longitude, to.latitude, to.longitude)

        fun computeAngleDifference(angle1: Float, angle2: Float): Float {
            return GeoUtils.angularDifferenceDegrees(angle1.toDouble(), angle2.toDouble()).toFloat()
        }

        fun distanceToSegmentMeters(
            pointLat: Double,
            pointLng: Double,
            p1: LatLng,
            p2: LatLng
        ): Float {
            return GeoMath.distanceToSegmentMeters(pointLat, pointLng, p1, p2).toFloat()
        }
    }
}
