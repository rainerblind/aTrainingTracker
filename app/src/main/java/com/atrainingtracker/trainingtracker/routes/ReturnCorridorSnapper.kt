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
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.geo.GeoMath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint

/**
 * Result of snapping athlete coordinates to a return navigation corridor.
 */
data class CorridorSnapResult(
    val destinationName: String,
    val isHomeDestination: Boolean,
    val remainingDistanceMeters: Double,
    val remainingClimbMeters: Double,
    val isReverseReturn: Boolean = false,
    val snappedRouteId: Long? = null,
    val crossTrackDistanceMeters: Double = 0.0,
    val nearestSegmentIndex: Int = 0,
    val path: List<PathPoint> = emptyList()
)

/**
 * Evaluates athlete GPS coordinates against the active route, candidate saved routes,
 * or direct geodesic home vector to compute remaining return metrics (REQ-MAP-029, REQ-MAP-086.2).
 */
object ReturnCorridorSnapper {

    const val MAX_HOME_SEARCH_RADIUS_METERS = 500.0
    const val MAX_CORRIDOR_MATCH_RADIUS_METERS = 200.0

    /**
     * Calculates the return navigation state given athlete coordinates, optional live altitude,
     * active route, home destination, candidate saved routes, reverse return flag, and optional
     * [context] for localized destination labels.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun snapToCorridor(
        currentLat: Double,
        currentLng: Double,
        currentAltitude: Double? = null,
        activeRoute: RouteWithPath? = null,
        homeDestination: HomeDestination? = null,
        savedRoutes: List<RouteWithPath> = emptyList(),
        forceReverseReturn: Boolean = false,
        context: Context? = null
    ): CorridorSnapResult? {
        if (!currentLat.isFinite() || !currentLng.isFinite()) return null

        val activeSnap = activeRoute?.takeIf { it.path.isNotEmpty() }?.let {
            snapActiveRoute(
                currentLat = currentLat,
                currentLng = currentLng,
                route = it,
                isReverseReturn = forceReverseReturn,
                homeDestination = homeDestination,
                context = context
            )
        }
        return activeSnap ?: homeDestination?.let { home ->
            val candidateSnap = if (savedRoutes.isNotEmpty()) {
                findBestCandidateRouteToHome(currentLat, currentLng, home, savedRoutes, context)
            } else {
                null
            }
            candidateSnap ?: snapGeodesicToHome(currentLat, currentLng, currentAltitude, home)
        }
    }

    /**
     * Snaps current location to route path and computes remaining distance & climb.
     */
    @JvmStatic
    @JvmOverloads
    @Suppress("LongParameterList")
    fun snapActiveRoute(
        currentLat: Double,
        currentLng: Double,
        route: RouteWithPath,
        isReverseReturn: Boolean,
        homeDestination: HomeDestination? = null,
        context: Context? = null
    ): CorridorSnapResult {
        val path = route.path
        val projection = if (path.isNotEmpty()) GeoMath.projectOntoPolyline(path, currentLat, currentLng) else null
        if (projection == null) {
            return CorridorSnapResult(
                destinationName = route.summary.name,
                isHomeDestination = false,
                remainingDistanceMeters = 0.0,
                remainingClimbMeters = 0.0,
                isReverseReturn = if (path.isNotEmpty()) isReverseReturn else false,
                snappedRouteId = route.summary.id,
                crossTrackDistanceMeters = if (path.isNotEmpty()) Double.POSITIVE_INFINITY else 0.0,
                path = path
            )
        }

        val totalDist = path.last().distance
        val safeTotalDist = if (totalDist.isFinite()) totalDist.coerceAtLeast(0.0) else 0.0
        val rawAlongRoute = path.first().distance + projection.alongTrackDistance
        val currentDistAlongRoute = if (rawAlongRoute.isFinite()) {
            rawAlongRoute.coerceIn(0.0, safeTotalDist)
        } else {
            0.0
        }

        val remainingDist = if (isReverseReturn) {
            currentDistAlongRoute
        } else {
            (safeTotalDist - currentDistAlongRoute).coerceAtLeast(0.0)
        }
        val remainingClimb = if (isReverseReturn) {
            ElevationAwareEtaCalculator.calculateReverseClimbAlongPath(path, projection.segmentIndex, projection.t)
        } else {
            ElevationAwareEtaCalculator.calculateClimbAlongPath(path, projection.segmentIndex, projection.t)
        }

        val targetEndpoint = if (isReverseReturn) path.first().latLng else path.last().latLng
        val isHome = isNearHome(targetEndpoint.latitude, targetEndpoint.longitude, homeDestination)
        val destName = when {
            isHome && homeDestination != null -> homeDestination.name
            isReverseReturn -> formatReverseStartDestination(route.summary.name, context)
            else -> route.summary.name
        }

        return CorridorSnapResult(
            destinationName = destName,
            isHomeDestination = isHome,
            remainingDistanceMeters = remainingDist,
            remainingClimbMeters = remainingClimb,
            isReverseReturn = isReverseReturn,
            snappedRouteId = route.summary.id,
            crossTrackDistanceMeters = projection.crossTrackDistanceMeters,
            nearestSegmentIndex = projection.segmentIndex,
            path = path
        )
    }

    private fun snapGeodesicToHome(
        currentLat: Double,
        currentLng: Double,
        currentAltitude: Double?,
        homeDestination: HomeDestination
    ): CorridorSnapResult {
        val homeLat = homeDestination.latLng.latitude
        val homeLng = homeDestination.latLng.longitude
        val rawDist = if (homeLat.isFinite() && homeLng.isFinite()) {
            AndroidGeoDistance.ellipsoidalDistanceMeters(currentLat, currentLng, homeLat, homeLng)
        } else {
            0.0
        }
        val dist = if (rawDist.isFinite()) rawDist.coerceAtLeast(0.0) else 0.0
        val climb = if (currentAltitude != null &&
            currentAltitude.isFinite() &&
            homeDestination.altitude.isFinite()
        ) {
            (homeDestination.altitude - currentAltitude).coerceAtLeast(0.0)
        } else {
            0.0
        }

        return CorridorSnapResult(
            destinationName = homeDestination.name,
            isHomeDestination = true,
            remainingDistanceMeters = dist,
            remainingClimbMeters = climb,
            isReverseReturn = false,
            snappedRouteId = null,
            crossTrackDistanceMeters = 0.0
        )
    }

    private fun findBestCandidateRouteToHome(
        currentLat: Double,
        currentLng: Double,
        homeDestination: HomeDestination,
        savedRoutes: List<RouteWithPath>,
        context: Context?
    ): CorridorSnapResult? {
        var bestResult: CorridorSnapResult? = null
        var minCrossTrack = Double.MAX_VALUE

        for (candidate in savedRoutes) {
            if (candidate.path.size < 2) continue

            val endPoint = candidate.path.last().latLng
            if (isNearHome(endPoint.latitude, endPoint.longitude, homeDestination)) {
                val snap = snapActiveRoute(
                    currentLat = currentLat,
                    currentLng = currentLng,
                    route = candidate,
                    isReverseReturn = false,
                    homeDestination = homeDestination,
                    context = context
                )
                if (snap.crossTrackDistanceMeters <= MAX_CORRIDOR_MATCH_RADIUS_METERS &&
                    snap.crossTrackDistanceMeters < minCrossTrack
                ) {
                    minCrossTrack = snap.crossTrackDistanceMeters
                    bestResult = snap
                }
            }

            val startPoint = candidate.path.first().latLng
            if (isNearHome(startPoint.latitude, startPoint.longitude, homeDestination)) {
                val snap = snapActiveRoute(
                    currentLat = currentLat,
                    currentLng = currentLng,
                    route = candidate,
                    isReverseReturn = true,
                    homeDestination = homeDestination,
                    context = context
                )
                if (snap.crossTrackDistanceMeters <= MAX_CORRIDOR_MATCH_RADIUS_METERS &&
                    snap.crossTrackDistanceMeters < minCrossTrack
                ) {
                    minCrossTrack = snap.crossTrackDistanceMeters
                    bestResult = snap
                }
            }
        }

        return bestResult
    }

    private fun isNearHome(lat: Double, lng: Double, homeDestination: HomeDestination?): Boolean {
        val home = homeDestination?.takeIf { lat.isFinite() && lng.isFinite() } ?: return false
        val homeLat = home.latLng.latitude
        val homeLng = home.latLng.longitude
        val dist = if (homeLat.isFinite() && homeLng.isFinite()) {
            AndroidGeoDistance.ellipsoidalDistanceMeters(lat, lng, homeLat, homeLng)
        } else {
            Double.NaN
        }
        return dist.isFinite() && dist <= MAX_HOME_SEARCH_RADIUS_METERS
    }

    private fun formatReverseStartDestination(routeName: String, context: Context?): String {
        val localized = if (context != null) {
            try {
                context.getString(R.string.nav_route_start_destination, routeName).takeIf { it.isNotBlank() }
            } catch (_: RuntimeException) {
                null
            }
        } else {
            null
        }
        return localized ?: "$routeName (Start)"
    }
}
