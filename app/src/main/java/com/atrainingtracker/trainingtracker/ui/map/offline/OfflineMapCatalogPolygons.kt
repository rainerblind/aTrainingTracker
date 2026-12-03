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

package com.atrainingtracker.trainingtracker.ui.map.offline

import kotlin.math.abs

/**
 * Simplified WGS84 regional boundary polygons and point-in-polygon geometry for irregular border
 * regions in [OfflineMapCatalog] (`REQ-MAP-074.2`, `ATT-9863`).
 *
 * Prevents overlapping coarse rectangular bounding boxes from recommending the wrong neighboring
 * pack near irregular borders (e.g., Thüringen vs Sachsen/Czechia in Vogtland/Erzgebirge,
 * Alsace vs Switzerland/Baden-Württemberg near Strasbourg/Basel, Switzerland vs Austria/Bayern
 * around Lake Constance).
 */
internal object OfflineMapCatalogPolygons {
    private const val MIN_POLYGON_VERTICES = 3
    private const val EDGE_EPSILON_DEG = 1e-6
    private const val HALF = 0.5

    private fun pt(lat: Double, lon: Double): OfflineRouteGeoPoint = OfflineRouteGeoPoint(lat, lon)

    private val POLYGONS_BY_REGION_ID: Map<String, List<OfflineRouteGeoPoint>> = mapOf(
        "de_bayern" to listOf(
            pt(50.56, 9.95), pt(50.32, 10.75), pt(50.45, 11.40), pt(50.34, 11.92),
            pt(50.25, 12.10), pt(50.10, 12.23), pt(49.85, 12.45), pt(49.30, 12.90),
            pt(48.80, 13.70), pt(48.57, 13.84), pt(48.10, 12.90), pt(47.50, 13.05),
            pt(47.62, 12.10), pt(47.45, 11.35), pt(47.27, 10.20), pt(47.55, 9.85),
            pt(47.53, 9.65), pt(47.60, 9.65), pt(47.90, 10.10), pt(48.42, 10.02),
            pt(48.95, 10.22), pt(49.55, 9.80), pt(49.78, 9.45), pt(49.65, 9.05),
            pt(50.12, 8.97)
        ),
        "de_baden_wuerttemberg" to listOf(
            pt(49.79, 9.50), pt(49.55, 9.80), pt(48.95, 10.22), pt(48.42, 10.02),
            pt(47.90, 10.10), pt(47.58, 9.62), pt(47.66, 9.18), pt(47.62, 8.21),
            pt(47.59, 7.60), pt(48.03, 7.58), pt(48.57, 7.80), pt(49.01, 8.31),
            pt(49.55, 8.43), pt(49.55, 9.05)
        ),
        "de_sachsen" to listOf(
            pt(51.68, 12.95), pt(51.55, 14.75), pt(51.15, 15.04), pt(50.85, 14.84),
            pt(50.73, 13.76), pt(50.42, 12.97), pt(50.35, 12.46), pt(50.25, 12.34),
            pt(50.18, 12.32), pt(50.18, 12.28), pt(50.26, 12.24), pt(50.32, 11.98),
            pt(50.48, 11.95), pt(50.65, 12.25), pt(50.95, 12.58), pt(51.18, 12.25),
            pt(51.45, 12.18)
        ),
        "de_thueringen" to listOf(
            pt(51.65, 10.80), pt(51.35, 11.65), pt(51.05, 12.55), pt(50.65, 12.25),
            pt(50.45, 11.92), pt(50.38, 11.40), pt(50.30, 11.10), pt(50.21, 10.75),
            pt(50.42, 10.20), pt(50.60, 9.90), pt(51.05, 9.88), pt(51.42, 10.05)
        ),
        "eu_czech_republic" to listOf(
            pt(51.06, 14.35), pt(50.85, 14.85), pt(50.35, 17.50), pt(49.55, 18.86),
            pt(48.61, 16.95), pt(48.55, 14.33), pt(48.80, 13.75), pt(49.30, 12.92),
            pt(49.85, 12.45), pt(50.10, 12.23), pt(50.22, 12.09), pt(50.31, 12.18),
            pt(50.26, 12.24), pt(50.18, 12.27), pt(50.18, 12.33), pt(50.25, 12.34),
            pt(50.35, 12.46), pt(50.42, 12.97), pt(50.73, 13.76)
        ),
        "eu_france_alsace" to listOf(
            pt(49.04, 7.95), pt(48.98, 8.21), pt(48.58, 7.79), pt(48.03, 7.57),
            pt(47.59, 7.56), pt(47.46, 7.35), pt(47.46, 7.05), pt(47.82, 6.88),
            pt(48.45, 7.12), pt(48.95, 7.35)
        ),
        "eu_switzerland" to listOf(
            pt(47.78, 8.63), pt(47.64, 9.18), pt(47.48, 9.57), pt(47.05, 9.53),
            pt(46.92, 10.48), pt(46.50, 10.45), pt(46.20, 9.60), pt(45.82, 9.02),
            pt(45.95, 7.75), pt(45.88, 7.00), pt(46.18, 5.96), pt(46.55, 6.10),
            pt(47.10, 6.75), pt(47.47, 7.05), pt(47.58, 7.57), pt(47.62, 8.20)
        ),
        "eu_austria" to listOf(
            pt(49.02, 15.05), pt(48.62, 16.95), pt(47.70, 17.16), pt(46.90, 16.50),
            pt(46.60, 15.80), pt(46.37, 14.55), pt(46.68, 12.30), pt(46.88, 10.48),
            pt(47.08, 9.56), pt(47.53, 9.68), pt(47.55, 9.85), pt(47.27, 10.22),
            pt(47.44, 11.35), pt(47.61, 12.10), pt(47.48, 13.02), pt(48.10, 12.90),
            pt(48.56, 13.84), pt(48.75, 13.90)
        )
    )

    /** Returns the configured boundary polygon for [regionId], or an empty list if box-only. */
    fun forRegionId(regionId: String): List<OfflineRouteGeoPoint> =
        POLYGONS_BY_REGION_ID[regionId].orEmpty()

    /**
     * Pure-JVM even-odd ray-casting point-in-polygon check with boundary segment inclusion.
     */
    fun containsPoint(
        lat: Double,
        lon: Double,
        polygon: List<OfflineRouteGeoPoint>
    ): Boolean {
        if (polygon.size < MIN_POLYGON_VERTICES) return false
        var inside = false
        var onEdge = false
        var prevIdx = polygon.lastIndex
        var idx = 0
        while (idx < polygon.size && !onEdge) {
            val a = polygon[idx]
            val b = polygon[prevIdx]
            if (isPointOnSegment(lat, lon, a, b)) {
                onEdge = true
            } else if (rayCrossesSegment(lat, lon, a, b)) {
                inside = !inside
            }
            prevIdx = idx
            idx++
        }
        return onEdge || inside
    }

    private fun rayCrossesSegment(
        lat: Double,
        lon: Double,
        a: OfflineRouteGeoPoint,
        b: OfflineRouteGeoPoint
    ): Boolean {
        val crossesLatitude = (a.lat > lat) != (b.lat > lat)
        return crossesLatitude && lon < (b.lon - a.lon) * (lat - a.lat) / (b.lat - a.lat) + a.lon
    }

    /** Approximate degree-squared area computed via the planar Shoelace formula. */
    fun polygonAreaDegSq(polygon: List<OfflineRouteGeoPoint>): Double {
        if (polygon.size < MIN_POLYGON_VERTICES) return 0.0
        var sum = 0.0
        for (i in polygon.indices) {
            val current = polygon[i]
            val next = polygon[(i + 1) % polygon.size]
            sum += current.lon * next.lat - next.lon * current.lat
        }
        return abs(sum) * HALF
    }

    private fun isPointOnSegment(
        lat: Double,
        lon: Double,
        a: OfflineRouteGeoPoint,
        b: OfflineRouteGeoPoint
    ): Boolean {
        val minLat = minOf(a.lat, b.lat) - EDGE_EPSILON_DEG
        val maxLat = maxOf(a.lat, b.lat) + EDGE_EPSILON_DEG
        val minLon = minOf(a.lon, b.lon) - EDGE_EPSILON_DEG
        val maxLon = maxOf(a.lon, b.lon) + EDGE_EPSILON_DEG
        if (lat !in minLat..maxLat || lon !in minLon..maxLon) {
            return false
        }
        val cross = (lon - a.lon) * (b.lat - a.lat) - (lat - a.lat) * (b.lon - a.lon)
        return abs(cross) <= EDGE_EPSILON_DEG
    }
}
