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

package com.atrainingtracker.trainingtracker.ui.routes

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.routes.RouteAutoDetector
import com.google.android.gms.maps.model.LatLng

private const val DEFAULT_FILTER_RADIUS_METERS = 1000.0f

/**
 * Route proximity filtering and sport compatibility helpers (REQ-UI-281, REQ-UI-310).
 */
object RouteProximityRanker {

    /**
     * Checks if a route's sport type is compatible with the active sport discipline (REQ-UI-310 / ATT-2668).
     */
    fun matchesSport(routeSport: BSportType, activeSport: BSportType?): Boolean {
        if (activeSport == null || activeSport == BSportType.UNKNOWN || activeSport == BSportType.CONFLICT) {
            return true
        }
        return routeSport == activeSport || routeSport == BSportType.UNKNOWN
    }

    /**
     * Filters routes strictly within [radiusMeters] from [currentLocation], matching [activeSport],
     * and sorts qualifying routes by recency descending, then distance ascending, then name (REQ-UI-281).
     */
    fun filterAndRankRoutes(
        routes: List<RouteWithPath>,
        currentLocation: LatLng?,
        radiusMeters: Float = DEFAULT_FILTER_RADIUS_METERS,
        activeSport: BSportType? = null
    ): List<RouteWithPath> {
        if (routes.isEmpty() || currentLocation == null) return emptyList()

        val qualifyingRoutes = mutableListOf<Pair<RouteWithPath, Float>>()
        for (route in routes) {
            if (!matchesSport(route.summary.bSportType, activeSport)) {
                continue
            }
            val startPoint = route.path.firstOrNull()?.latLng ?: continue
            val dist = RouteAutoDetector.computeDistanceMeters(
                currentLocation.latitude,
                currentLocation.longitude,
                startPoint.latitude,
                startPoint.longitude
            )
            if (dist <= radiusMeters) {
                qualifyingRoutes.add(Pair(route, dist))
            }
        }

        return qualifyingRoutes
            .sortedWith(
                compareByDescending<Pair<RouteWithPath, Float>> { it.first.summary.syncedAt }
                    .thenBy { it.second }
                    .thenBy { it.first.summary.name }
            )
            .map { it.first }
    }
}
