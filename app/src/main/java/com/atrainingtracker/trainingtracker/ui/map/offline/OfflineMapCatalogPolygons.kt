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

    private fun chainPolylines(vararg chains: List<OfflineRouteGeoPoint>): List<OfflineRouteGeoPoint> {
        val result = ArrayList<OfflineRouteGeoPoint>()
        for (chain in chains) {
            for (point in chain) {
                if (result.isEmpty() || result.last() != point) {
                    result.add(point)
                }
            }
        }
        if (result.size > 1 && result.first() == result.last()) {
            result.removeAt(result.lastIndex)
        }
        return result
    }

    // Shared Central European border polylines (exact reversed chains guarantee zero crossing edges
    // and zero interior overlap across all 8 neighboring regional polygons).
    private val BORDER_BY_TH = listOf(
        pt(50.560, 9.950), pt(50.320, 10.750), pt(50.335, 11.180), pt(50.450, 11.400),
        pt(50.390, 11.895)
    )
    private val BORDER_BY_SN = listOf(
        pt(50.390, 11.895), pt(50.350, 12.000), pt(50.3175, 12.1008)
    )
    private val BORDER_SN_TH = listOf(
        pt(50.390, 11.895), pt(50.450, 11.920), pt(50.650, 12.250), pt(51.050, 12.550)
    )
    private val BORDER_BY_CZ = listOf(
        pt(50.3175, 12.1008), pt(50.250, 12.100), pt(50.175, 12.190), pt(50.100, 12.230),
        pt(50.030, 12.350), pt(49.910, 12.500), pt(49.760, 12.460), pt(49.550, 12.660),
        pt(49.330, 12.900), pt(49.240, 13.090), pt(49.128, 13.218), pt(49.020, 13.400),
        pt(48.920, 13.560), pt(48.835, 13.730), pt(48.771, 13.839)
    )
    private val BORDER_SN_CZ = listOf(
        pt(50.3175, 12.1008), pt(50.320, 12.165), pt(50.310, 12.205), pt(50.285, 12.230),
        pt(50.260, 12.240), pt(50.245, 12.248), pt(50.232, 12.275), pt(50.215, 12.275),
        pt(50.188, 12.279), pt(50.175, 12.305), pt(50.1755, 12.315), pt(50.182, 12.331),
        pt(50.191, 12.339), pt(50.204, 12.332), pt(50.218, 12.336), pt(50.250, 12.350),
        pt(50.295, 12.400), pt(50.320, 12.460),
        pt(50.345, 12.470), pt(50.367, 12.482), pt(50.392, 12.506), pt(50.412, 12.575),
        pt(50.427, 12.720), pt(50.415, 12.950), pt(50.413, 12.990), pt(50.455, 13.030),
        pt(50.495, 13.030), pt(50.520, 13.140), pt(50.550, 13.225), pt(50.585, 13.310),
        pt(50.615, 13.435), pt(50.598, 13.465), pt(50.645, 13.535), pt(50.715, 13.665),
        pt(50.729, 13.758), pt(50.775, 13.860), pt(50.810, 14.000), pt(50.880, 14.232),
        pt(50.960, 14.280), pt(50.990, 14.300), pt(51.022, 14.430), pt(50.995, 14.580),
        pt(50.935, 14.595), pt(50.922, 14.630), pt(50.895, 14.645), pt(50.875, 14.635),
        pt(50.845, 14.655), pt(50.835, 14.705), pt(50.822, 14.750), pt(50.830, 14.795),
        pt(50.8706, 14.8230)
    )
    private val BORDER_CZ_AT = listOf(
        pt(48.771, 13.839), pt(48.610, 14.320), pt(48.750, 14.750), pt(49.020, 15.050),
        pt(48.850, 15.800), pt(48.750, 16.500), pt(48.620, 16.950)
    )
    private val BORDER_BY_AT = listOf(
        pt(48.771, 13.839), pt(48.580, 13.830), pt(48.520, 13.680), pt(48.565, 13.490),
        pt(48.545, 13.445), pt(48.460, 13.418), pt(48.320, 13.230), pt(48.263, 13.028),
        pt(48.205, 12.925), pt(48.155, 12.838), pt(48.000, 12.815), pt(47.940, 12.940),
        pt(47.905, 12.950), pt(47.825, 12.990), pt(47.740, 12.950), pt(47.695, 13.055),
        pt(47.625, 13.095), pt(47.500, 13.055), pt(47.465, 12.920), pt(47.575, 12.810),
        pt(47.655, 12.740), pt(47.685, 12.570), pt(47.672, 12.470), pt(47.695, 12.350),
        pt(47.615, 12.190), pt(47.610, 12.020), pt(47.565, 11.730), pt(47.515, 11.500),
        pt(47.410, 11.275), pt(47.420, 10.985), pt(47.545, 10.750), pt(47.530, 10.450),
        pt(47.272, 10.180), pt(47.370, 10.100), pt(47.550, 9.850), pt(47.535, 9.735),
        pt(47.535, 9.650), pt(47.550, 9.560)
    )
    private val BORDER_BY_BW = listOf(
        pt(47.550, 9.560), pt(47.580, 9.620), pt(47.630, 9.830), pt(47.670, 10.050),
        pt(47.900, 10.100), pt(48.220, 10.090), pt(48.320, 10.020), pt(48.385, 9.975),
        pt(48.399, 9.997), pt(48.415, 10.025), pt(48.460, 10.120), pt(48.550, 10.280),
        pt(48.750, 10.420), pt(48.950, 10.220), pt(49.370, 10.150), pt(49.550, 9.800),
        pt(49.790, 9.500)
    )
    private val BORDER_BW_CH = listOf(
        pt(47.550, 9.560), pt(47.655, 9.175), pt(47.665, 8.850), pt(47.710, 8.750),
        pt(47.785, 8.630), pt(47.730, 8.460), pt(47.620, 8.400), pt(47.610, 8.215),
        pt(47.5618, 8.0610), pt(47.547, 7.949), pt(47.556, 7.792), pt(47.544, 7.670),
        pt(47.582, 7.605), pt(47.589, 7.589)
    )
    private val BORDER_CH_AT = listOf(
        pt(47.550, 9.560), pt(47.495, 9.575), pt(47.080, 9.560), pt(46.880, 10.480)
    )
    private val BORDER_BW_ALSACE = listOf(
        pt(47.589, 7.589), pt(48.030, 7.580), pt(48.580, 7.790), pt(48.980, 8.210),
        pt(49.040, 7.950)
    )
    private val BORDER_ALSACE_CH = listOf(
        pt(47.589, 7.589), pt(47.470, 7.050)
    )

    private val POLYGONS_BY_REGION_ID: Map<String, List<OfflineRouteGeoPoint>> = mapOf(
        "de_bayern" to chainPolylines(
            BORDER_BY_TH,
            BORDER_BY_SN,
            BORDER_BY_CZ,
            BORDER_BY_AT,
            BORDER_BY_BW,
            listOf(pt(49.790, 9.500), pt(49.650, 9.050), pt(50.120, 8.970))
        ),
        "de_baden_wuerttemberg" to chainPolylines(
            BORDER_BY_BW.asReversed(),
            BORDER_BW_CH,
            BORDER_BW_ALSACE,
            listOf(pt(49.040, 7.950), pt(49.550, 8.430), pt(49.550, 9.050))
        ),
        "de_sachsen" to chainPolylines(
            listOf(pt(51.680, 12.950), pt(51.550, 14.750), pt(51.150, 15.040)),
            BORDER_SN_CZ.asReversed(),
            BORDER_BY_SN.asReversed(),
            BORDER_SN_TH,
            listOf(pt(51.050, 12.550), pt(51.180, 12.250), pt(51.450, 12.180), pt(51.600, 12.580))
        ),
        "de_thueringen" to chainPolylines(
            listOf(pt(51.650, 10.800), pt(51.350, 11.650)),
            BORDER_SN_TH.asReversed(),
            BORDER_BY_TH.asReversed(),
            listOf(pt(50.560, 9.950), pt(50.600, 9.900), pt(51.050, 9.880), pt(51.420, 10.050))
        ),
        "eu_czech_republic" to chainPolylines(
            BORDER_SN_CZ,
            listOf(pt(50.8706, 14.8230), pt(50.350, 17.500), pt(49.550, 18.860)),
            BORDER_CZ_AT.asReversed(),
            BORDER_BY_CZ.asReversed()
        ),
        "eu_france_alsace" to chainPolylines(
            BORDER_BW_ALSACE.asReversed(),
            BORDER_ALSACE_CH,
            listOf(pt(47.470, 7.050), pt(47.820, 6.880), pt(48.450, 7.120), pt(48.950, 7.350))
        ),
        "eu_switzerland" to chainPolylines(
            BORDER_BW_CH.asReversed(),
            BORDER_CH_AT,
            listOf(
                pt(46.880, 10.480), pt(46.500, 10.450), pt(46.200, 9.600), pt(45.820, 9.020),
                pt(45.950, 7.750), pt(45.880, 7.000), pt(46.180, 5.960), pt(46.550, 6.100),
                pt(47.100, 6.750)
            ),
            BORDER_ALSACE_CH.asReversed()
        ),
        "eu_austria" to chainPolylines(
            BORDER_CZ_AT,
            listOf(
                pt(48.620, 16.950), pt(47.700, 17.160), pt(46.900, 16.500), pt(46.600, 15.800),
                pt(46.370, 14.550), pt(46.680, 12.300)
            ),
            BORDER_CH_AT.asReversed(),
            BORDER_BY_AT.asReversed()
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

    /** Returns `true` when `(lat, lon)` lies on any boundary segment of [polygon]. */
    fun isPointOnBoundary(
        lat: Double,
        lon: Double,
        polygon: List<OfflineRouteGeoPoint>
    ): Boolean =
        polygon.size >= MIN_POLYGON_VERTICES &&
            polygon.indices.any { idx ->
                val prevIdx = if (idx == 0) polygon.lastIndex else idx - 1
                isPointOnSegment(lat, lon, polygon[idx], polygon[prevIdx])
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
