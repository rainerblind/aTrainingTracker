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
import java.io.File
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
            lat in MIN_LAT..MAX_LAT && lon in MIN_LON..MAX_LON &&
            !(abs(lat) < NULL_ISLAND_EPSILON && abs(lon) < NULL_ISLAND_EPSILON)

    private companion object {
        const val MIN_LAT = -90.0
        const val MAX_LAT = 90.0
        const val MIN_LON = -180.0
        const val MAX_LON = 180.0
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

    /** 100% of sampled route coordinates have verified map data across installed `.map` packs. */
    FULLY_COVERED,

    /** Route starts/runs inside installed `.map` coverage but crosses into an uncovered area. */
    PARTIALLY_COVERED,

    /** Installed `.map` packs exist on device, but 0% of the route is covered by their tiles. */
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
 * @property coveredPointCount Number of sampled points covered by >= 1 installed `.map` file.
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
 * Pure-JVM pre-ride route offline map coverage checker & polygon-aware greedy missing-region
 * recommender (`REQ-MAP-074.1`, `REQ-MAP-074.2`, `ATT-8172`, `ATT-9863`).
 *
 * Uses `O(1)` header [OfflineMapBounds] as a fast outer pre-filter, then verifies candidate points
 * against each installed `.map` file's binary sub-file tile-index table via
 * [OfflineMapTileIndexReader] so empty or background-only tiles outside a `.poly` clip (e.g.,
 * Saxony/Czechia inside `bayern.map`'s NE bbox corner, or Alsace inside `baden-wuerttemberg.map`)
 * are never falsely reported as `FULLY_COVERED`. Includes a bounded route-level memoization cache
 * cleared whenever installed maps reload.
 */
object OfflineRouteCoverageChecker {
    /** Upper bound on evenly spaced polyline samples (extrema are always included). */
    const val MAX_SAMPLED_POINTS = 128

    /** Maximum distinct missing regional packs recommended for 1-tap download. */
    const val MAX_MISSING_REGIONS = 4

    private const val MIN_POLYGON_VERTICES = 3
    private const val MIN_SAMPLE_BUDGET = 8
    private const val EXTREMA_RESERVED_SLOTS = 4
    private const val MIN_STRIDE_COUNT = 2
    private const val PERCENT_FULL = 100
    private const val PERCENT_MAX_PARTIAL = 99
    private const val PERCENT_SCALE = 100.0
    private const val HALF = 2.0
    private const val MAX_ROUTE_CACHE_ENTRIES = 256
    private const val CACHE_LOAD_FACTOR = 0.75f
    private const val HASH_MULTIPLIER = 31L

    private data class RouteMemoKey(
        val routeId: Long,
        val pathSize: Int,
        val pathSignature: Long,
        val bounds: OfflineMapBounds?,
        val installedMapsSignature: Long,
        val catalogRegionsSignature: Int
    )

    private data class BorderOwnershipContext(
        val catalogById: Map<String, OfflineMapRegion>,
        val catalogByFileName: Map<String, OfflineMapRegion>,
        val uninstalledPolygonNeighbors: List<OfflineMapRegion>
    )

    private val routeCacheLock = Any()
    private val routeCache = object : LinkedHashMap<RouteMemoKey, OfflineRouteCoverageResult>(
        MAX_ROUTE_CACHE_ENTRIES,
        CACHE_LOAD_FACTOR,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<RouteMemoKey, OfflineRouteCoverageResult>?
        ): Boolean = size > MAX_ROUTE_CACHE_ENTRIES
    }

    /** Clears the bounded route-coverage memoization cache (called on map reload / tests). */
    @JvmStatic
    fun clearCache() {
        synchronized(routeCacheLock) {
            routeCache.clear()
        }
    }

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
        return when {
            valid.isNotEmpty() -> downsampleValidPoints(valid, maxSamples)
            fallbackBounds != null && fallbackBounds.isValid() -> sampleFallbackGrid(fallbackBounds)
            else -> emptyList()
        }
    }

    private fun downsampleValidPoints(
        valid: List<OfflineRouteGeoPoint>,
        maxSamples: Int
    ): List<OfflineRouteGeoPoint> {
        val budget = maxSamples.coerceAtLeast(MIN_SAMPLE_BUDGET)
        if (valid.size <= budget) return valid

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

        val selectedIndices = LinkedHashSet<Int>(budget + EXTREMA_RESERVED_SLOTS)
        selectedIndices.add(0)
        selectedIndices.add(valid.lastIndex)
        selectedIndices.add(minLatIdx)
        selectedIndices.add(maxLatIdx)
        selectedIndices.add(minLonIdx)
        selectedIndices.add(maxLonIdx)

        val strideCount = (budget - EXTREMA_RESERVED_SLOTS).coerceAtLeast(MIN_STRIDE_COUNT)
        val step = valid.lastIndex.toDouble() / (strideCount - 1).toDouble()
        for (k in 0 until strideCount) {
            val idx = (k * step).roundToInt().coerceIn(0, valid.lastIndex)
            selectedIndices.add(idx)
        }
        return selectedIndices.sorted().map { valid[it] }
    }

    private fun sampleFallbackGrid(fallbackBounds: OfflineMapBounds): List<OfflineRouteGeoPoint> {
        val midLat = (fallbackBounds.minLat + fallbackBounds.maxLat) / HALF
        val midLon = (fallbackBounds.minLon + fallbackBounds.maxLon) / HALF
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

    /**
     * Evaluates route coverage against [installedMaps] using header [OfflineMapBounds] as a fast
     * outer pre-filter followed by binary `.map` tile-index verification (when backing files exist
     * on disk), and computes missing [OfflineMapCatalog] recommendations via polygon-aware greedy
     * set-cover (`REQ-MAP-074.1`, `REQ-MAP-074.2`, `ATT-9863`).
     */
    @JvmStatic
    fun evaluateCoverage(
        routePoints: List<OfflineRouteGeoPoint>,
        routeBounds: OfflineMapBounds? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS,
        maxMissingRegions: Int = MAX_MISSING_REGIONS
    ): OfflineRouteCoverageResult = evaluateCoverageInternal(
        routePoints = routePoints,
        routeBounds = routeBounds,
        installedMaps = installedMaps,
        catalogRegions = catalogRegions,
        maxMissingRegions = maxMissingRegions,
        tileCoverageEvaluator = ::defaultTileCoverageEvaluator
    )

    internal fun evaluateCoverageInternal(
        routePoints: List<OfflineRouteGeoPoint>,
        routeBounds: OfflineMapBounds? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS,
        maxMissingRegions: Int = MAX_MISSING_REGIONS,
        tileCoverageEvaluator: (InstalledOfflineMap, List<OfflineRouteGeoPoint>) -> BooleanArray? =
            ::defaultTileCoverageEvaluator
    ): OfflineRouteCoverageResult {
        val samples = sampleRoutePoints(routePoints, fallbackBounds = routeBounds)
        if (samples.isEmpty()) return OfflineRouteCoverageResult.UNKNOWN

        val validMaps = installedMaps.filter { it.boundingBox?.isValid() == true }
        return if (validMaps.isEmpty()) {
            buildNoMapsResult(samples, installedMaps, catalogRegions, maxMissingRegions)
        } else {
            evaluateSamplesAgainstMaps(
                samples = samples,
                validMaps = validMaps,
                installedMaps = installedMaps,
                catalogRegions = catalogRegions,
                maxMissingRegions = maxMissingRegions,
                tileCoverageEvaluator = tileCoverageEvaluator
            )
        }
    }

    private fun buildNoMapsResult(
        samples: List<OfflineRouteGeoPoint>,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>,
        maxMissingRegions: Int
    ): OfflineRouteCoverageResult {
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

    private fun evaluateSamplesAgainstMaps(
        samples: List<OfflineRouteGeoPoint>,
        validMaps: List<InstalledOfflineMap>,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>,
        maxMissingRegions: Int,
        tileCoverageEvaluator: (InstalledOfflineMap, List<OfflineRouteGeoPoint>) -> BooleanArray?
    ): OfflineRouteCoverageResult {
        val coveredFlags = resolveCoveredPointFlags(
            samples = samples,
            validMaps = validMaps,
            catalogRegions = catalogRegions,
            tileCoverageEvaluator = tileCoverageEvaluator
        )
        var coveredCount = 0
        val uncovered = ArrayList<OfflineRouteGeoPoint>()
        for (i in samples.indices) {
            if (coveredFlags[i]) {
                coveredCount++
            } else {
                uncovered.add(samples[i])
            }
        }

        if (uncovered.isEmpty()) {
            return OfflineRouteCoverageResult(
                status = OfflineRouteCoverageStatus.FULLY_COVERED,
                coveragePercent = PERCENT_FULL,
                totalSampledPoints = samples.size,
                coveredPointCount = samples.size,
                missingRegions = emptyList(),
                hasUnmatchedGap = false
            )
        }

        val rawPercent = ((coveredCount * PERCENT_SCALE) / samples.size.toDouble()).roundToInt()
        val status = if (coveredCount > 0) {
            OfflineRouteCoverageStatus.PARTIALLY_COVERED
        } else {
            OfflineRouteCoverageStatus.NOT_COVERED
        }
        val clampedPercent = if (status == OfflineRouteCoverageStatus.PARTIALLY_COVERED) {
            rawPercent.coerceIn(1, PERCENT_MAX_PARTIAL)
        } else {
            0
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

    private fun resolveCoveredPointFlags(
        samples: List<OfflineRouteGeoPoint>,
        validMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>,
        tileCoverageEvaluator: (InstalledOfflineMap, List<OfflineRouteGeoPoint>) -> BooleanArray?
    ): BooleanArray {
        val covered = BooleanArray(samples.size)
        val borderContext = buildBorderOwnershipContext(validMaps, catalogRegions)
        for (map in validMaps) {
            val box = map.boundingBox ?: continue
            val candidateIndices = ArrayList<Int>()
            val candidatePoints = ArrayList<OfflineRouteGeoPoint>()
            for (i in samples.indices) {
                if (!covered[i] && box.contains(samples[i].lat, samples[i].lon)) {
                    candidateIndices.add(i)
                    candidatePoints.add(samples[i])
                }
            }
            if (candidatePoints.isNotEmpty()) {
                val tileVerdicts = tileCoverageEvaluator(map, candidatePoints)
                val mapRegion = resolveCatalogRegion(map, borderContext)
                applyMapTileVerdicts(
                    covered = covered,
                    candidateIndices = candidateIndices,
                    samples = samples,
                    mapRegion = mapRegion,
                    borderContext = borderContext,
                    tileVerdicts = tileVerdicts
                )
            }
        }
        return covered
    }

    private fun applyMapTileVerdicts(
        covered: BooleanArray,
        candidateIndices: List<Int>,
        samples: List<OfflineRouteGeoPoint>,
        mapRegion: OfflineMapRegion?,
        borderContext: BorderOwnershipContext,
        tileVerdicts: BooleanArray?
    ) {
        for (k in candidateIndices.indices) {
            val tileCovered = tileVerdicts == null || (k < tileVerdicts.size && tileVerdicts[k])
            if (tileCovered) {
                val sampleIdx = candidateIndices[k]
                if (isPointAllowedForInstalledMap(samples[sampleIdx], mapRegion, borderContext)) {
                    covered[sampleIdx] = true
                }
            }
        }
    }

    private fun buildBorderOwnershipContext(
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>
    ): BorderOwnershipContext {
        val installedRegionIds = installedMaps.mapNotNull { it.catalogRegionId }.toSet()
        val installedFileNames = installedMaps.map { it.fileName.lowercase(Locale.ROOT) }.toSet()
        val byId = catalogRegions.associateBy { it.id }
        val byFileName = catalogRegions.associateBy { it.fileName.lowercase(Locale.ROOT) }
        val uninstalledNeighbors = catalogRegions.filter { region ->
            region.id !in installedRegionIds &&
                region.fileName.lowercase(Locale.ROOT) !in installedFileNames &&
                region.coveragePolygon.size >= MIN_POLYGON_VERTICES
        }
        return BorderOwnershipContext(
            catalogById = byId,
            catalogByFileName = byFileName,
            uninstalledPolygonNeighbors = uninstalledNeighbors
        )
    }

    private fun resolveCatalogRegion(
        map: InstalledOfflineMap,
        borderContext: BorderOwnershipContext
    ): OfflineMapRegion? =
        map.catalogRegionId?.let { borderContext.catalogById[it] }
            ?: borderContext.catalogByFileName[map.fileName.lowercase(Locale.ROOT)]

    /**
     * Prevents a catalog-matched pack's border-straddling z14 tile (`~1.6 km` wide at 50°N) from
     * marking a coordinate inside an uninstalled neighbor's `coveragePolygon` (e.g., Czechia
     * inside `sachsen.map`) as covered, while preserving:
     * 1. Full tile-index coverage for custom/SAF-imported `.map` files (`mapRegion == null`),
     * 2. Coverage inside `mapRegion`'s own `coveragePolygon` or outside all neighbor polygons,
     * 3. Coverage of uninstalled sub-regions by an installed same-country parent pack
     *    (`isFullCountryPack == true`, strictly directional — sub-regions never suppress parents).
     */
    private fun isPointAllowedForInstalledMap(
        point: OfflineRouteGeoPoint,
        mapRegion: OfflineMapRegion?,
        borderContext: BorderOwnershipContext
    ): Boolean = when {
        mapRegion == null -> true
        mapRegion.coveragePolygon.size >= MIN_POLYGON_VERTICES &&
            mapRegion.containsPoint(point.lat, point.lon) -> true
        else -> borderContext.uninstalledPolygonNeighbors.none { neighbor ->
            neighbor.id != mapRegion.id &&
                !isParentCountryPackOf(installedRegion = mapRegion, candidateNeighbor = neighbor) &&
                neighbor.containsPoint(point.lat, point.lon)
        }
    }

    private fun isParentCountryPackOf(
        installedRegion: OfflineMapRegion,
        candidateNeighbor: OfflineMapRegion
    ): Boolean =
        installedRegion.isFullCountryPack &&
            !candidateNeighbor.isFullCountryPack &&
            installedRegion.countryIsoCode.isNotBlank() &&
            installedRegion.countryIsoCode.equals(candidateNeighbor.countryIsoCode, ignoreCase = true)

    private fun defaultTileCoverageEvaluator(
        map: InstalledOfflineMap,
        points: List<OfflineRouteGeoPoint>
    ): BooleanArray? {
        val path = map.absolutePath
        return if (path.isBlank()) {
            null
        } else {
            OfflineMapTileIndexReader.evaluatePointsCovered(File(path), points)
        }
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
        val summaryBounds = buildSummaryBounds(minLat, minLng, maxLat, maxLng)
        return evaluateCoverage(
            routePoints = points,
            routeBounds = summaryBounds,
            installedMaps = installedMaps,
            catalogRegions = catalogRegions
        )
    }

    /**
     * Returns a previously memoized route coverage result for `(routeId, path, bounds, installedMaps)`
     * in O(1) without disk I/O, or `null` on cache miss (`REQ-MAP-074.1`, `ATT-9863`).
     */
    @JvmStatic
    fun getCachedRouteCoverage(
        routeId: Long,
        path: List<PathPoint>,
        minLat: Double? = null,
        minLng: Double? = null,
        maxLat: Double? = null,
        maxLng: Double? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS
    ): OfflineRouteCoverageResult? {
        val key = buildMemoKey(
            routeId = routeId,
            path = path,
            bounds = buildSummaryBounds(minLat, minLng, maxLat, maxLng),
            installedMaps = installedMaps,
            catalogRegions = catalogRegions
        )
        return synchronized(routeCacheLock) { routeCache[key] }
    }

    /**
     * Evaluates route coverage (intended for `Dispatchers.IO`) and memoizes the result under
     * `(routeId, path, bounds, installedMaps)` for Frame-0 UI cache hits (`REQ-MAP-074.1`,
     * `ATT-9863`).
     */
    @JvmStatic
    fun evaluateRoutePathCached(
        routeId: Long,
        path: List<PathPoint>,
        minLat: Double? = null,
        minLng: Double? = null,
        maxLat: Double? = null,
        maxLng: Double? = null,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS
    ): OfflineRouteCoverageResult {
        val key = buildMemoKey(
            routeId = routeId,
            path = path,
            bounds = buildSummaryBounds(minLat, minLng, maxLat, maxLng),
            installedMaps = installedMaps,
            catalogRegions = catalogRegions
        )
        synchronized(routeCacheLock) {
            routeCache[key]?.let { return it }
        }
        val computed = evaluateRoutePath(
            path = path,
            minLat = minLat,
            minLng = minLng,
            maxLat = maxLat,
            maxLng = maxLng,
            installedMaps = installedMaps,
            catalogRegions = catalogRegions
        )
        synchronized(routeCacheLock) {
            routeCache[key] = computed
        }
        return computed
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

    private fun buildSummaryBounds(
        minLat: Double?,
        minLng: Double?,
        maxLat: Double?,
        maxLng: Double?
    ): OfflineMapBounds? =
        if (minLat != null && minLng != null && maxLat != null && maxLng != null) {
            OfflineMapBounds(minLat = minLat, minLon = minLng, maxLat = maxLat, maxLon = maxLng)
                .takeIf { it.isValid() }
        } else {
            null
        }

    private fun buildMemoKey(
        routeId: Long,
        path: List<PathPoint>,
        bounds: OfflineMapBounds?,
        installedMaps: List<InstalledOfflineMap>,
        catalogRegions: List<OfflineMapRegion>
    ): RouteMemoKey {
        var pathSig = path.size.toLong()
        if (path.isNotEmpty()) {
            val first = path.first().latLng
            val mid = path[path.size / 2].latLng
            val last = path.last().latLng
            pathSig = mixHash(pathSig, first.latitude.toBits())
            pathSig = mixHash(pathSig, first.longitude.toBits())
            pathSig = mixHash(pathSig, mid.latitude.toBits())
            pathSig = mixHash(pathSig, mid.longitude.toBits())
            pathSig = mixHash(pathSig, last.latitude.toBits())
            pathSig = mixHash(pathSig, last.longitude.toBits())
        }
        var mapsSig = installedMaps.size.toLong()
        for (map in installedMaps) {
            mapsSig = mixHash(mapsSig, map.fileName.hashCode().toLong())
            mapsSig = mixHash(mapsSig, map.absolutePath.hashCode().toLong())
            mapsSig = mixHash(mapsSig, map.fileSizeBytes)
            mapsSig = mixHash(mapsSig, map.creationDateMs)
            mapsSig = mixHash(mapsSig, map.boundingBox.hashCode().toLong())
            mapsSig = mixHash(mapsSig, (map.catalogRegionId ?: "").hashCode().toLong())
        }
        val catalogSig = if (catalogRegions === OfflineMapCatalog.ALL_REGIONS) 0 else catalogRegions.hashCode()
        return RouteMemoKey(
            routeId = routeId,
            pathSize = path.size,
            pathSignature = pathSig,
            bounds = bounds,
            installedMapsSignature = mapsSig,
            catalogRegionsSignature = catalogSig
        )
    }

    private fun mixHash(acc: Long, value: Long): Long = acc * HASH_MULTIPLIER + value

    /**
     * Two-pass polygon-first greedy set-cover selecting up to [maxMissingRegions] non-installed
     * catalog packs covering [uncoveredPoints] (`REQ-MAP-074.2`, `ATT-9863`).
     *
     * Pass 1 matches strictly via [OfflineMapRegion.containsPoint] (using simplified regional
     * polygons where defined) so overlapping neighbor rectangles (e.g., Thüringen vs Sachsen/Czechia
     * or Alsace vs Switzerland) cannot mis-rank border gaps. Pass 2 falls back to coarse
     * [OfflineMapBounds.contains] only for any points left in narrow border slivers.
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

        runGreedySetCoverPass(remaining, candidates, selected, usedIds, maxMissingRegions) { r, pt ->
            r.containsPoint(pt.lat, pt.lon)
        }
        if (remaining.isNotEmpty() && selected.size < maxMissingRegions) {
            runGreedySetCoverPass(remaining, candidates, selected, usedIds, maxMissingRegions) { r, pt ->
                r.boundingBox.contains(pt.lat, pt.lon)
            }
        }
        return selected to remaining.isNotEmpty()
    }

    private fun runGreedySetCoverPass(
        remaining: MutableList<OfflineRouteGeoPoint>,
        candidates: List<OfflineMapRegion>,
        selected: MutableList<OfflineMapRegion>,
        usedIds: MutableSet<String>,
        maxMissingRegions: Int,
        matcher: (OfflineMapRegion, OfflineRouteGeoPoint) -> Boolean
    ) {
        var keepSearching = true
        while (remaining.isNotEmpty() && selected.size < maxMissingRegions && keepSearching) {
            val chosen = selectBestCandidate(remaining, candidates, usedIds, matcher)
            if (chosen == null) {
                keepSearching = false
            } else {
                selected.add(chosen)
                usedIds.add(chosen.id)
                remaining.removeAll { pt -> matcher(chosen, pt) }
            }
        }
    }

    private fun selectBestCandidate(
        remaining: List<OfflineRouteGeoPoint>,
        candidates: List<OfflineMapRegion>,
        usedIds: Set<String>,
        matcher: (OfflineMapRegion, OfflineRouteGeoPoint) -> Boolean
    ): OfflineMapRegion? {
        var bestRegion: OfflineMapRegion? = null
        var bestCoverCount = 0
        var bestArea = Double.POSITIVE_INFINITY

        for (candidate in candidates) {
            if (candidate.id in usedIds) continue
            val count = remaining.count { pt -> matcher(candidate, pt) }
            if (count > 0) {
                val area = candidate.effectiveAreaDegSq()
                val isBetter = count > bestCoverCount || (count == bestCoverCount && area < bestArea)
                if (isBetter) {
                    bestRegion = candidate
                    bestCoverCount = count
                    bestArea = area
                }
            }
        }
        return bestRegion
    }
}
