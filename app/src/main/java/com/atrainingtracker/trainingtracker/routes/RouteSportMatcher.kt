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

/**
 * Pure sport-discipline compatibility predicate shared by route matching and UI route ranking
 * (REQ-UI-310, REQ-GEO-004.2 / ATT-2668, ATT-10231).
 */
object RouteSportMatcher {

    /**
     * Checks if a route's sport type is compatible with the active sport discipline.
     */
    fun matchesSport(routeSport: BSportType, activeSport: BSportType?): Boolean {
        if (activeSport == null || activeSport == BSportType.UNKNOWN || activeSport == BSportType.CONFLICT) {
            return true
        }
        return routeSport == activeSport || routeSport == BSportType.UNKNOWN
    }
}
