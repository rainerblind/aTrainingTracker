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

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.trainingtracker.elevation.ElevationSource

/**
 * Pure visibility predicate governing which Favorite Locations (Lieblingsorte) render on the
 * Main Map given the shared configurable minimum-starts threshold (`REQ-UI-466.1`, `ATT-10326`).
 *
 * A [KnownLocationItem] is visible on the Main Map iff at least one of the following holds:
 * 1. It is explicitly focused / deep-linked (e.g., opened via "Show on Map" / [focusedLocationId]).
 * 2. It is the athlete's designated Home base (`item.isHome`).
 * 3. It is a manually created or user-maintained location (`item.hitCount == 0` or
 *    `item.source == ElevationSource.MANUAL_USER`).
 * 4. Its recorded visit frequency meets or exceeds the configured threshold (`item.hitCount >= minStarts`).
 */
object KnownLocationVisibilityPolicy {

    /**
     * Returns `true` if [item] is a manually created or user-maintained location
     * (`item.hitCount == 0`, `effectiveStarts == 0`, or `item.source == ElevationSource.MANUAL_USER`)
     * (`REQ-UI-466.1`, `ATT-10326`, `ATT-10333`).
     */
    fun isManualLocation(
        item: KnownLocationItem,
        effectiveStarts: Int = item.hitCount
    ): Boolean = item.hitCount == 0 ||
        effectiveStarts == 0 ||
        item.source == ElevationSource.MANUAL_USER

    /**
     * Evaluates whether [item] should be shown on the Main Map for threshold [minStarts]
     * and optional explicitly focused [focusedLocationId].
     */
    fun isVisibleOnMainMap(
        item: KnownLocationItem,
        minStarts: Int,
        focusedLocationId: Long? = null
    ): Boolean = (focusedLocationId != null && focusedLocationId > 0L && item.id == focusedLocationId) ||
        item.isHome ||
        isManualLocation(item) ||
        item.hitCount >= minStarts

    /**
     * Filters [locations] for Main Map presentation preserving order.
     */
    fun filterForMainMap(
        locations: List<KnownLocationItem>,
        minStarts: Int,
        focusedLocationId: Long? = null
    ): List<KnownLocationItem> = locations.filter { item ->
        isVisibleOnMainMap(item = item, minStarts = minStarts, focusedLocationId = focusedLocationId)
    }
}
