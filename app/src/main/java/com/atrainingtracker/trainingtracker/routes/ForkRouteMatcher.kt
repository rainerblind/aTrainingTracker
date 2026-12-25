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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.geo.PolylineProjection
import com.google.android.gms.maps.model.LatLng
import kotlin.math.cos

/**
 * Matches athlete trajectory against candidate routes along an outbound corridor.
 *
 * Conforms to REQ-MAP-031 clause 1, REQ-MAP-038 clauses 1 & 2, and REQ-GEO-003.
 */
object ForkRouteMatcher {

    const val MAX_CORRIDOR_TOLERANCE_METERS = 50.0
    const val MIN_SHARED_PREFIX_METERS = 300.0
    const val BOUNDING_BOX_CORRIDOR_MARGIN_METERS = 100.0

    private const val METERS_PER_DEGREE_LAT = 111_000.0
    private const val MIN_COS_LAT = 0.01

    /**
     * Checks if a geographic coordinate falls within a bounding box expanded by a corridor margin.
     *
     * Conforms to REQ-MAP-038 clause 1.
     */
    fun isPointWithinBoundingBox(
        point: LatLng,
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        marginMeters: Double = BOUNDING_BOX_CORRIDOR_MARGIN_METERS
    ): Boolean {
        val deltaLat = marginMeters / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(point.latitude)).coerceAtLeast(MIN_COS_LAT)
        val deltaLng = marginMeters / (METERS_PER_DEGREE_LAT * cosLat)

        return point.latitude >= (minLat - deltaLat) &&
            point.latitude <= (maxLat + deltaLat) &&
            point.longitude >= (minLng - deltaLng) &&
            point.longitude <= (maxLng + deltaLng)
    }

    /**
     * Projects a coordinate onto a polyline path via canonical [GeoMath.projectOntoPolyline]
     * and returns the canonical [PolylineProjection] (REQ-GEO-003).
     */
    fun projectOntoPolyline(point: LatLng, path: List<PathPoint>): PolylineProjection {
        return GeoMath.projectOntoPolyline(path, point) ?: PolylineProjection(
            projectedLatLng = point,
            segmentIndex = 0,
            t = 0.0,
            alongTrackDistance = 0.0,
            crossTrackDistanceMeters = Double.MAX_VALUE,
            progressFraction = 0f,
            interpolatedAltitude = null,
            instantaneousGradePercent = null
        )
    }

    /**
     * Evaluates stored routes and filters down to candidates sharing the athlete's current outbound corridor.
     * Applies O(1) spatial bounding-box rejection and sport-type pre-filtering before polyline projections.
     *
     * Conforms to REQ-MAP-031 clause 1 and REQ-MAP-038 clauses 1 & 2.
     */
    fun findCandidateRoutes(
        allRoutes: List<RouteWithPath>,
        currentPos: LatLng,
        recentHistory: List<LatLng>? = null,
        activeSportType: BSportType? = null,
        requireSelected: Boolean = false
    ): List<RouteWithPath> {
        val deltaLat = BOUNDING_BOX_CORRIDOR_MARGIN_METERS / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(currentPos.latitude)).coerceAtLeast(MIN_COS_LAT)
        val deltaLng = BOUNDING_BOX_CORRIDOR_MARGIN_METERS / (METERS_PER_DEGREE_LAT * cosLat)

        return allRoutes.filter { route ->
            matchesCorridorCandidate(
                route = route,
                currentPos = currentPos,
                recentHistory = recentHistory,
                activeSportType = activeSportType,
                requireSelected = requireSelected,
                deltaLat = deltaLat,
                deltaLng = deltaLng
            )
        }
    }

    @Suppress("LongParameterList")
    private fun matchesCorridorCandidate(
        route: RouteWithPath,
        currentPos: LatLng,
        recentHistory: List<LatLng>?,
        activeSportType: BSportType?,
        requireSelected: Boolean,
        deltaLat: Double,
        deltaLng: Double
    ): Boolean {
        val prefilterPassed = route.path.size >= 2 &&
            (!requireSelected || route.summary.isSelected) &&
            (activeSportType == null || RouteSportMatcher.matchesSport(route.summary.bSportType, activeSportType)) &&
            isInsideRouteBoundingBox(route, currentPos, deltaLat, deltaLng)
        if (!prefilterPassed) return false

        val proj = projectOntoPolyline(currentPos, route.path)
        return proj.crossTrackDistanceMeters <= MAX_CORRIDOR_TOLERANCE_METERS &&
            hasSufficientSharedPrefix(route.path, proj, recentHistory)
    }

    private fun isInsideRouteBoundingBox(
        route: RouteWithPath,
        currentPos: LatLng,
        deltaLat: Double,
        deltaLng: Double
    ): Boolean {
        val minLat = route.summary.minLat ?: route.path.minOf { it.latLng.latitude }
        val maxLat = route.summary.maxLat ?: route.path.maxOf { it.latLng.latitude }
        val minLng = route.summary.minLng ?: route.path.minOf { it.latLng.longitude }
        val maxLng = route.summary.maxLng ?: route.path.maxOf { it.latLng.longitude }

        val latInRange = currentPos.latitude in (minLat - deltaLat)..(maxLat + deltaLat)
        val lngInRange = currentPos.longitude in (minLng - deltaLng)..(maxLng + deltaLng)
        return latInRange && lngInRange
    }

    private fun hasSufficientSharedPrefix(
        path: List<PathPoint>,
        proj: PolylineProjection,
        recentHistory: List<LatLng>?
    ): Boolean = if (recentHistory.isNullOrEmpty()) {
        proj.alongTrackDistance >= MIN_SHARED_PREFIX_METERS
    } else {
        val projOldest = projectOntoPolyline(recentHistory.first(), path)
        val sharedDistance = proj.alongTrackDistance - projOldest.alongTrackDistance
        projOldest.crossTrackDistanceMeters <= MAX_CORRIDOR_TOLERANCE_METERS &&
            (sharedDistance >= MIN_SHARED_PREFIX_METERS || proj.alongTrackDistance >= MIN_SHARED_PREFIX_METERS)
    }
}
