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

import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-JVM geographic coordinate pair for fast route coverage checks (`REQ-MAP-074.1`).
 */
data class OfflineRouteGeoPoint(
    val lat: Double,
    val lon: Double
) {
    /** Returns `true` when finite, within WGS84 limits, and not Null Island `(0.0, 0.0)`. */
    fun isValid(): Boolean =
        lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0 &&
            !(abs(lat) < NULL_ISLAND_EPSILON && abs(lon) < NULL_ISLAND_EPSILON)

    private companion object {
        const val NULL_ISLAND_EPSILON = 1e-5
    }
}

/**
 * Classification of how well installed offline Mapsforge `.map` packs cover a planned route
 * (`REQ-MAP-074.1`).
 */
enum class OfflineRouteCoverageStatus {
    /** Route has no valid geometry or bounding box; suppress indicator and prompt. */
    UNKNOWN,

    /** 100% of sampled route coordinates lie inside the union of installed `.map` bounds. */
    FULLY_COVERED,

    /** Route starts/runs inside installed `.map` bounds but crosses into an uncovered area. */
    PARTIALLY_COVERED,

    /** Installed `.map` packs exist on device, but 0% of the route overlaps them. */
    NOT_COVERED,

    /** Zero valid `.map` files are installed on device. */
    NO_MAPS_INSTALLED
}

/**
 * Result of pre-ride offline map coverage evaluation for a route (`REQ-MAP-074.1`, `REQ-MAP-074.2`).
 *
 * @property status High-level coverage verdict.
 * @property coveragePercent Integer percentage `[0, 100]`; `100` iff [status] is
 *   [OfflineRouteCoverageStatus.FULLY_COVERED], and clamped to `<= 99` when any point is uncovered.
 * @property totalSampledPoints Number of valid route sample points evaluated.
 * @property coveredPointCount Number of sampled points contained by >= 1 installed `.map` box.
 * @property missingRegions Ordered catalog regions suggested for 1-tap download covering the gap.
 * @property hasUnmatchedGap `true` when uncovered route points lie outside every static catalog pack.
 */
data class OfflineRouteCoverageResult(
    val status: OfflineRouteCoverageStatus,
    val coveragePercent: Int,
    val totalSampledPoints: Int,
    val coveredPointCount: Int,
    val missingRegions: List<OfflineMapRegion> = emptyList(),
    val hasUnmatchedGap: Boolean = false
) {
    val isFullyCovered: Boolean
        get() = status == OfflineRouteCoverageStatus.FULLY_COVERED

    val needsDownload: Boolean
        get() = status == OfflineRouteCoverageStatus.PARTIALLY_COVERED ||
            status == OfflineRouteCoverageStatus.NOT_COVERED ||
            status == OfflineRouteCoverageStatus.NO_MAPS_INSTALLED

    val totalMissingApproxMb: Int
        get() = missingRegions.sumOf { it.approxSizeMb }

    companion object {
        val UNKNOWN = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.UNKNOWN,
            coveragePercent = 0,
            totalSampledPoints = 0,
            coveredPointCount = 0,
            missingRegions = emptyList(),
            hasUnmatchedGap = false
        )
    }
}

/**
 * Pure-JVM O(N) pre-ride route offline map coverage checker & greedy missing-region recommender
 * (`REQ-MAP-074.1`, `REQ-MAP-074.2`, `ATT-8172`).
 *
 * Performs zero disk scans or Mapsforge rendering: callers supply already-indexed
 * [InstalledOfflineMap] header bounding boxes from [OfflineMapRepository] and route polyline
 * coordinates or summary bounds, finishing in `< 1 ms`.
 */
object OfflineRouteCoverageChecker {
    /** Upper bound on evenly spaced polyline samples (extrema are always included). */
    const val MAX_SAMPLED_POINTS = 128

    /** Maximum distinct missing regional packs recommended for 1-tap download. */
    const val MAX_MISSING_REGIONS = 4

    /**
     * Zero-nagging activation gate (`REQ-MAP-074.2`):
     * evaluates coverage ONLY when the athlete uses [MapBaseSource.OFFLINE_OSM] OR when the
     * device currently lacks network connectivity. Users exclusively on online Google Maps with
     * active connectivity receive zero coverage banners or prompts.
     */
    @JvmStatic
    fun shouldEvaluateCoverage(
        baseSource: MapBaseSource,
        isNetworkAvailable: Boolean
    ): Boolean = baseSource == MapBaseSource.OFFLINE_OSM || !isNetworkAvailable

    /**
     * Samples up to [maxSamples] representative valid points from [points], always preserving the
     * first point, last point, and all 4 geographic extrema (`minLat`, `maxLat`, `minLon`, `maxLon`)
     * so border excursions on long routes are never missed.
     *
     * When [points] contains no valid coordinates, falls back to a deterministic 3×3 grid across
     * [fallbackBounds] so summary-only routes can still be checked against multi-map unions.
     */
    @JvmStatic
    fun sampleRoutePoints(
        points: List<OfflineRouteGeoPoint>,
        fallbackBounds: OfflineMapBounds? = null,
        maxSamples: Int = MAX_SAMPLED_POINTS
    ): List<OfflineRouteGeoPoint> {
        val valid = points.filter { it.isValid() }
        if (valid.isNotEmpty()) {
            val budget = maxSamples.coerceAtLeast(8)
            if (valid.size <= budget) {
                return valid
            }

            var minLatIdx = 0
            var maxLatIdx = 0
            var minLonIdx = 0
            var maxLonIdx = 0
            for (i in 1 until valid.size) {
                val p = valid[i]
                if (p.lat < valid[minLatIdx].lat) minLatIdx = i
                if (p.lat > valid[maxLatIdx].lat) maxLatIdx = i
                if (p.lon < valid[minLonIdx].lon) minLonIdx = i
                if (p.lon > valid[maxLonIdx].lon) maxLonIdx = i
            }

            val selectedIndices = LinkedHashSet<Int>(budget + 4)
            selectedIndices.add(0)
            selectedIndices.add(valid.lastIndex)
            selectedIndices.add(minLatIdx)
            selectedIndices.add(maxLatIdx)
            selectedIndices.add(minLonIdx)
            selectedIndices.add(maxLonIdx)

            val strideCount = (budget - 4).coerceAtLeast(2)
            val step = (valid.lastIndex).toDouble() / (strideCount - 1).toDouble()
            for (k in 0 until strideCount) {
                val idx = (k * step).roundToInt().coerceIn(0, valid.lastIndex)
                selectedIndices.add(idx)
            }

            return selectedIndices.sorted().map { valid[it] }
        }

        if (fallbackBounds != null && fallbackBounds.isValid()) {
            val midLat = (fallbackBounds.minLat + fallbackBounds.maxLat) / 2.0
            val midLon = (fallbackBounds.minLon + fallbackBounds.maxLon) / 2.0
            val lats = listOf(fallbackBounds.minLat, midLat, fallbackBounds.maxLat).distinct()
            val lons = listOf(fallbackBounds.minLon, midLon, fallbackBounds.maxLon).distinct()
            val grid = ArrayList<OfflineRouteGeoPoint>(lats.size * lons.size)
            for (lat in lats) {
                for (lon in lons) {
                    val candidate = OfflineRouteGeoPoint(lat, lon)
                    if (candidate.isValid()) {
                        grid.add(candidate)
                    }
                }
            }
            return grid
        }

        return emptyList()
    }

    /**
     * Evaluates route coverage against the union of [installedMaps] header bounding boxes and
     * computes missing [OfflineMapCatalog] recommendations via greedy set-cover (`REQ-MAP-074.1`,
     * `REQ-MAP-074.2`).
     */
    @JvmStatic
    fun evaluateCoverage(
        routePoints: List<OfflineRouteGeoPoint>,
        routeBounds: OfflineMapBounds? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS,
        maxMissingRegions: Int = MAX_MISSING_REGIONS
    ): OfflineRouteCoverageResult {
        val samples = sampleRoutePoints(routePoints, fallbackBounds = routeBounds)
        if (samples.isEmpty()) {
            return OfflineRouteCoverageResult.UNKNOWN
        }

        val installedBounds = installedMaps.mapNotNull { map ->
            map.boundingBox?.takeIf { it.isValid() }
        }

        if (installedBounds.isEmpty()) {
            val (missing, hasUnmatched) = matchMissingCatalogRegions(
                uncoveredPoints = samples,
                installedMaps = installedMaps,
                catalogRegions = catalogRegions,
                maxMissingRegions = maxMissingRegions
            )
            return OfflineRouteCoverageResult(
                status = OfflineRouteCoverageStatus.NO_MAPS_INSTALLED,
                coveragePercent = 0,
                totalSampledPoints = samples.size,
                coveredPointCount = 0,
                missingRegions = missing,
                hasUnmatchedGap = hasUnmatched
            )
        }

        var coveredCount = 0
        val uncovered = ArrayList<OfflineRouteGeoPoint>()
        for (point in samples) {
            val isCovered = installedBounds.any { box -> box.contains(point.lat, point.lon) }
            if (isCovered) {
                coveredCount++
            } else {
                uncovered.add(point)
            }
        }

        if (uncovered.isEmpty()) {
            return OfflineRouteCoverageResult(
                status = OfflineRouteCoverageStatus.FULLY_COVERED,
                coveragePercent = 100,
                totalSampledPoints = samples.size,
                coveredPointCount = samples.size,
                missingRegions = emptyList(),
                hasUnmatchedGap = false
            )
        }

        val rawPercent = ((coveredCount * 100.0) / samples.size.toDouble()).roundToInt()
        val status = if (coveredCount > 0) {
            OfflineRouteCoverageStatus.PARTIALLY_COVERED
        } else {
            OfflineRouteCoverageStatus.NOT_COVERED
        }
        val clampedPercent = when (status) {
            OfflineRouteCoverageStatus.PARTIALLY_COVERED -> rawPercent.coerceIn(1, 99)
            else -> 0
        }

        val (missing, hasUnmatched) = matchMissingCatalogRegions(
            uncoveredPoints = uncovered,
            installedMaps = installedMaps,
            catalogRegions = catalogRegions,
            maxMissingRegions = maxMissingRegions
        )

        return OfflineRouteCoverageResult(
            status = status,
            coveragePercent = clampedPercent,
            totalSampledPoints = samples.size,
            coveredPointCount = coveredCount,
            missingRegions = missing,
            hasUnmatchedGap = hasUnmatched
        )
    }

    /**
     * Convenience wrapper accepting Compose [PathPoint] coordinates and optional nullable bounds
     * from `RouteSummary` / `MapRoute`.
     */
    @JvmStatic
    fun evaluateRoutePath(
        path: List<PathPoint>,
        minLat: Double? = null,
        minLng: Double? = null,
        maxLat: Double? = null,
        maxLng: Double? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS
    ): OfflineRouteCoverageResult {
        val points = path.map { OfflineRouteGeoPoint(it.latLng.latitude, it.latLng.longitude) }
        val summaryBounds = if (minLat != null && minLng != null && maxLat != null && maxLng != null) {
            OfflineMapBounds(minLat = minLat, minLon = minLng, maxLat = maxLat, maxLon = maxLng)
                .takeIf { it.isValid() }
        } else {
            null
        }
        return evaluateCoverage(
            routePoints = points,
            routeBounds = summaryBounds,
            installedMaps = installedMaps,
            catalogRegions = catalogRegions
        )
    }

    /** Convenience wrapper for [RouteWithPath] used in route lists and quick route selector. */
    @JvmStatic
    fun evaluateRoute(
        route: RouteWithPath,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS
    ): OfflineRouteCoverageResult = evaluateRoutePath(
        path = route.path,
        minLat = route.summary.minLat,
        minLng = route.summary.minLng,
        maxLat = route.summary.maxLat,
        maxLng = route.summary.maxLng,
        installedMaps = installedMaps,
        catalogRegions = catalogRegions
    )

    /**
     * Greedy set-cover selecting up to [maxMissingRegions] non-installed catalog packs that cover
     * the uncovered route coordinates, breaking ties by smallest geographic area so specific
     * regional packs win over larger overlapping boxes (`REQ-MAP-074.2`).
     */
    private fun matchMissingCatalogRegions(
        uncoveredPoints: List<OfflineRouteGeoPoint>,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>,
        maxMissingRegions: Int
    ): Pair<List<OfflineMapRegion>, Boolean> {
        if (uncoveredPoints.isEmpty() || catalogRegions.isEmpty() || maxMissingRegions <= 0) {
            return emptyList<OfflineMapRegion>() to uncoveredPoints.isNotEmpty()
        }

        val installedRegionIds = installedMaps.mapNotNull { it.catalogRegionId }.toSet()
        val installedFileNames = installedMaps.map { it.fileName.lowercase(Locale.ROOT) }.toSet()

        val candidates = catalogRegions.filter { region ->
            region.id !in installedRegionIds &&
                region.fileName.lowercase(Locale.ROOT) !in installedFileNames &&
                region.boundingBox.isValid()
        }

        val remaining = uncoveredPoints.toMutableList()
        val selected = ArrayList<OfflineMapRegion>(maxMissingRegions)
        val usedIds = HashSet<String>()

        while (remaining.isNotEmpty() && selected.size < maxMissingRegions) {
            var bestRegion: OfflineMapRegion? = null
            var bestCoverCount = 0
            var bestArea = Double.POSITIVE_INFINITY

            for (candidate in candidates) {
                if (candidate.id in usedIds) continue
                var count = 0
                for (pt in remaining) {
                    if (candidate.boundingBox.contains(pt.lat, pt.lon)) {
                        count++
                    }
                }
                if (count > 0) {
                    val area = candidate.boundingBox.areaDegSq()
                    if (count > bestCoverCount || (count == bestCoverCount && area < bestArea)) {
                        bestRegion = candidate
                        bestCoverCount = count
                        bestArea = area
                    }
                }
            }

            val chosen = bestRegion ?: break
            selected.add(chosen)
            usedIds.add(chosen.id)
            remaining.removeAll { pt -> chosen.boundingBox.contains(pt.lat, pt.lon) }
        }

        return selected to remaining.isNotEmpty()
    }
}
