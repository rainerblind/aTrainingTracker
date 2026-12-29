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

package com.atrainingtracker.trainingtracker.elevation

import java.net.URI
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Pure-JVM WGS84 bounding box for 1°×1° SRTM1 DEM tile coverage planning (`REQ-MAP-081.6`). */
data class DemGeoBounds(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double
) {
    /** Returns `true` iff all bounds are finite, within WGS84 limits, and non-inverted. */
    fun isValid(): Boolean =
        minLat.isFinite() && maxLat.isFinite() &&
            minLon.isFinite() && maxLon.isFinite() &&
            minLat in MIN_LAT..MAX_LAT && maxLat in MIN_LAT..MAX_LAT &&
            minLon in MIN_LON..MAX_LON && maxLon in MIN_LON..MAX_LON &&
            minLat <= maxLat && minLon <= maxLon

    private companion object {
        private const val MIN_LAT = -90.0
        private const val MAX_LAT = 90.0
        private const val MIN_LON = -180.0
        private const val MAX_LON = 180.0
    }
}

/**
 * Planned batch of missing 1°×1° Skadi SRTM1 `.hgt.gz` tiles covering installed offline maps
 * (`REQ-MAP-081.6`, `ATT-10047`).
 */
data class OfflineDemDownloadPlan(
    val tileIds: List<String> = emptyList(),
    val totalMissingCount: Int = 0,
    val capped: Boolean = false
) {
    val estimatedDownloadBytes: Long
        get() = tileIds.size.toLong() * OfflineDemTilePlanner.AVG_SKADI_GZ_BYTES

    val estimatedDiskBytes: Long
        get() = tileIds.size.toLong() * HgtDemReader.SRTM1_FILE_SIZE_BYTES

    val isEmpty: Boolean
        get() = tileIds.isEmpty()
}

/**
 * Pure-JVM 1°×1° SRTM1 tile coordinate math, AWS Open Data / Mapzen Skadi URL builder/validator,
 * and bounded missing-tile batch planner (`REQ-MAP-081.6`, `ATT-10047`).
 *
 * URL pattern: `https://elevation-tiles-prod.s3.amazonaws.com/skadi/<N48>/<N48E009>.hgt.gz`.
 */
object OfflineDemTilePlanner {
    const val SKADI_HOST: String = "elevation-tiles-prod.s3.amazonaws.com"
    const val SKADI_BASE_URL: String = "https://$SKADI_HOST/skadi"
    const val MAX_TILES_PER_BATCH: Int = 64
    const val AVG_SKADI_GZ_BYTES: Long = 7L * 1024L * 1024L

    private const val MIN_LAT_FLOOR = -90
    private const val MAX_LAT_FLOOR = 89
    private const val MIN_LON_FLOOR = -180
    private const val MAX_LON_FLOOR = 179
    private const val MAX_ENUMERATED_GRID_TILES = 4096
    private const val LAT_BAND_LENGTH = 3
    private const val LON_DEG_START_INDEX = 4
    private const val TILE_CENTER_OFFSET = 0.5
    private val SKADI_PATH_REGEX = Regex("^/skadi/([NS]\\d{2})/([NS]\\d{2}[EW]\\d{3})\\.hgt\\.gz$")

    /** Parses a canonical tile ID or `.hgt` filename into signed `(latFloor, lonFloor)` degrees. */
    @JvmStatic
    fun parseTileIdDegrees(rawTileIdOrFileName: String?): Pair<Int, Int>? =
        canonicalizeTileId(rawTileIdOrFileName)?.let { canonical ->
            val latMag = canonical.substring(1, LAT_BAND_LENGTH).toIntOrNull()
            val lonMag = canonical.substring(LON_DEG_START_INDEX).toIntOrNull()
            if (latMag != null && lonMag != null) {
                val lat = if (canonical[0] == 'N') latMag else -latMag
                val lon = if (canonical[LAT_BAND_LENGTH] == 'E') lonMag else -lonMag
                lat to lon
            } else {
                null
            }
        }

    /**
     * Returns `true` iff the 1°×1° SRTM tile [tileIdOrFileName] overlaps [bounds] using the exact
     * same integer floor/ceil boundary semantics as [tilesForBounds] (unbounded, zero grid allocation)
     * for shared-border-safe `.hgt` garbage collection (`REQ-MAP-080.2`, `REQ-MAP-081.6`, `ATT-10166`).
     */
    @JvmStatic
    fun isTileCoveredByBounds(tileIdOrFileName: String?, bounds: DemGeoBounds): Boolean {
        val coords = if (bounds.isValid()) parseTileIdDegrees(tileIdOrFileName) else null
        return if (coords == null) {
            false
        } else {
            val startLat = floor(bounds.minLat).toInt().coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
            val endLat = (ceil(bounds.maxLat).toInt() - 1).coerceIn(startLat, MAX_LAT_FLOOR)
            val startLon = floor(bounds.minLon).toInt().coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
            val endLon = (ceil(bounds.maxLon).toInt() - 1).coerceIn(startLon, MAX_LON_FLOOR)
            coords.first in startLat..endLat && coords.second in startLon..endLon
        }
    }

    /**
     * Returns `true` iff [tileIdOrFileName] is required by at least one valid bounding box in
     * [boundsList] (`REQ-MAP-080.2`, `REQ-MAP-081.6`, `ATT-10166`).
     */
    @JvmStatic
    fun isTileCoveredByAnyBounds(tileIdOrFileName: String?, boundsList: List<DemGeoBounds>): Boolean =
        boundsList.any { isTileCoveredByBounds(tileIdOrFileName, it) }

    /** Formats canonical tile ID without extension (e.g. `48, 9 -> "N48E009"`, `-1, -79 -> "S01W079"`). */
    @JvmStatic
    fun tileIdFromDegrees(latFloor: Int, lonFloor: Int): String {
        val clampedLat = latFloor.coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
        val clampedLon = lonFloor.coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
        val latChar = if (clampedLat >= 0) 'N' else 'S'
        val lonChar = if (clampedLon >= 0) 'E' else 'W'
        return String.format(Locale.ROOT, "%c%02d%c%03d", latChar, abs(clampedLat), lonChar, abs(clampedLon))
    }

    /** Normalizes a tile ID (`n48e009` or `N48E009.hgt`) to canonical uppercase `N48E009`, or `null`. */
    @JvmStatic
    fun canonicalizeTileId(rawTileIdOrFileName: String?): String? {
        val trimmed = rawTileIdOrFileName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withExt = if (trimmed.endsWith(OfflineDemStorage.HGT_EXTENSION, ignoreCase = true)) {
            trimmed
        } else {
            "$trimmed${OfflineDemStorage.HGT_EXTENSION}"
        }
        return OfflineDemStorage.canonicalizeHgtFileName(withExt)
            ?.removeSuffix(OfflineDemStorage.HGT_EXTENSION)
    }

    /** Returns the Skadi latitude band folder (`N48`, `S01`) for a canonical tile ID, or `null`. */
    @JvmStatic
    fun latBandForTileId(tileIdOrFileName: String?): String? =
        canonicalizeTileId(tileIdOrFileName)?.take(LAT_BAND_LENGTH)

    /** Builds the trusted HTTPS Skadi `.hgt.gz` URL for [tileIdOrFileName], or `null` if invalid. */
    @JvmStatic
    fun skadiUrlForTile(tileIdOrFileName: String?): String? {
        val canonicalId = canonicalizeTileId(tileIdOrFileName) ?: return null
        val band = canonicalId.take(LAT_BAND_LENGTH)
        return "$SKADI_BASE_URL/$band/$canonicalId.hgt.gz"
    }

    /** Strictly validates an HTTPS URL targeting the trusted AWS Open Data Mapzen Skadi bucket. */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun isTrustedSkadiUrl(url: String?): Boolean {
        val parsed = url?.trim()?.takeIf { it.isNotEmpty() }?.let {
            try { URI(it) } catch (_: Throwable) { null }
        }
        val path = parsed?.rawPath
        val match = if (path != null) SKADI_PATH_REGEX.matchEntire(path) else null
        val band = match?.groupValues?.getOrNull(1)
        val tileId = match?.groupValues?.getOrNull(2)
        val validSchemeAndHost = parsed != null &&
            parsed.scheme.equals("https", ignoreCase = true) &&
            parsed.host.equals(SKADI_HOST, ignoreCase = true) &&
            parsed.userInfo == null &&
            parsed.rawQuery == null &&
            parsed.rawFragment == null
        return validSchemeAndHost &&
            band != null &&
            tileId != null &&
            tileId.startsWith(band) &&
            canonicalizeTileId(tileId) == tileId
    }

    private val SKADI_REDIRECT_HOST_REGEX =
        Regex("^elevation-tiles-prod\\.s3(?:[.-][a-z]{2}-[a-z0-9-]+-\\d+)?\\.amazonaws\\.com$")

    /** Returns `true` iff [host] stays inside the AWS Skadi bucket/regional S3 allowlist (`REQ-MAP-087.4`). */
    @JvmStatic
    fun isTrustedSkadiRedirectHost(host: String?): Boolean {
        val normalized = host?.trim()?.lowercase(Locale.ROOT) ?: return false
        return SKADI_REDIRECT_HOST_REGEX.matches(normalized)
    }

    /** Returns `true` iff [scheme]/[host] stays strictly HTTPS on an allowlisted Skadi S3 host (`REQ-MAP-087.4`). */
    @JvmStatic
    fun isTrustedSkadiRedirectUrl(scheme: String?, host: String?): Boolean =
        scheme.equals("https", ignoreCase = true) && isTrustedSkadiRedirectHost(host)

    /**
     * Derives all canonical 1°×1° SRTM1 tile IDs overlapping [bounds], prioritized center-outward
     * when truncated at [maxTiles] so oversized continent packs never allocate unbounded grids.
     */
    @JvmStatic
    fun tilesForBounds(
        bounds: DemGeoBounds,
        maxTiles: Int = MAX_TILES_PER_BATCH
    ): List<String> {
        if (!bounds.isValid() || maxTiles <= 0) return emptyList()
        val startLat = floor(bounds.minLat).toInt().coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
        val endLat = (ceil(bounds.maxLat).toInt() - 1).coerceIn(startLat, MAX_LAT_FLOOR)
        val startLon = floor(bounds.minLon).toInt().coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
        val endLon = (ceil(bounds.maxLon).toInt() - 1).coerceIn(startLon, MAX_LON_FLOOR)
        val totalCells = (endLat - startLat + 1).toLong() * (endLon - startLon + 1).toLong()
        return if (totalCells <= maxTiles.toLong()) {
            collectRangeSorted(startLat, endLat, startLon, endLon)
        } else {
            collectCenterOutward(bounds, startLat, endLat, startLon, endLon, maxTiles)
        }
    }

    /**
     * Plans missing Skadi SRTM1 tile IDs across [boundsList], excluding already-installed tiles
     * ([installedFileNames]) and known HTTP-404 ocean tiles ([unavailableTileIds]), capped at
     * [maxTiles] per WorkManager batch.
     */
    @JvmStatic
    fun planMissingTiles(
        boundsList: List<DemGeoBounds>,
        installedFileNames: Set<String>,
        unavailableTileIds: Set<String> = emptySet(),
        maxTiles: Int = MAX_TILES_PER_BATCH
    ): OfflineDemDownloadPlan {
        val validBounds = boundsList.filter { it.isValid() }
        if (validBounds.isEmpty() || maxTiles <= 0) return OfflineDemDownloadPlan()

        val excluded = buildSet {
            for (name in installedFileNames) {
                canonicalizeTileId(name)?.let(::add)
            }
            for (id in unavailableTileIds) {
                canonicalizeTileId(id)?.let(::add)
            }
        }
        val orderedUnique = LinkedHashSet<String>()
        var totalEstimatedCells = 0L
        for (bounds in validBounds) {
            val count = countTilesInBounds(bounds)
            totalEstimatedCells += count
            val limitForBox = if (count <= MAX_ENUMERATED_GRID_TILES.toLong()) {
                count.toInt()
            } else {
                maxTiles
            }
            for (tileId in tilesForBounds(bounds, maxTiles = limitForBox)) {
                if (tileId !in excluded) {
                    orderedUnique.add(tileId)
                }
            }
        }
        val missingCount = orderedUnique.size
        val selected = if (missingCount <= maxTiles) {
            orderedUnique.sorted()
        } else {
            orderedUnique.take(maxTiles)
        }
        val effectiveTotal = if (totalEstimatedCells > MAX_ENUMERATED_GRID_TILES.toLong()) {
            missingCount.coerceAtLeast(maxTiles + 1)
        } else {
            missingCount
        }
        return OfflineDemDownloadPlan(
            tileIds = selected,
            totalMissingCount = effectiveTotal,
            capped = effectiveTotal > maxTiles
        )
    }

    private fun countTilesInBounds(bounds: DemGeoBounds): Long {
        val startLat = floor(bounds.minLat).toInt().coerceIn(MIN_LAT_FLOOR, MAX_LAT_FLOOR)
        val endLat = (ceil(bounds.maxLat).toInt() - 1).coerceIn(startLat, MAX_LAT_FLOOR)
        val startLon = floor(bounds.minLon).toInt().coerceIn(MIN_LON_FLOOR, MAX_LON_FLOOR)
        val endLon = (ceil(bounds.maxLon).toInt() - 1).coerceIn(startLon, MAX_LON_FLOOR)
        return (endLat - startLat + 1).toLong() * (endLon - startLon + 1).toLong()
    }

    private fun collectRangeSorted(
        startLat: Int,
        endLat: Int,
        startLon: Int,
        endLon: Int
    ): List<String> {
        val list = ArrayList<String>((endLat - startLat + 1) * (endLon - startLon + 1))
        for (lat in startLat..endLat) {
            for (lon in startLon..endLon) {
                list.add(tileIdFromDegrees(lat, lon))
            }
        }
        list.sort()
        return list
    }

    private fun collectCenterOutward(
        bounds: DemGeoBounds,
        startLat: Int,
        endLat: Int,
        startLon: Int,
        endLon: Int,
        maxTiles: Int
    ): List<String> {
        val centerLat = (bounds.minLat + bounds.maxLat) / 2.0
        val centerLon = (bounds.minLon + bounds.maxLon) / 2.0
        val cLat = floor(centerLat).toInt().coerceIn(startLat, endLat)
        val cLon = floor(centerLon).toInt().coerceIn(startLon, endLon)
        val windowRadius = ceil(kotlin.math.sqrt(maxTiles.toDouble())).toInt() + 2
        val winStartLat = (cLat - windowRadius).coerceAtLeast(startLat)
        val winEndLat = (cLat + windowRadius).coerceAtMost(endLat)
        val winStartLon = (cLon - windowRadius).coerceAtLeast(startLon)
        val winEndLon = (cLon + windowRadius).coerceAtMost(endLon)

        val candidates = ArrayList<Pair<Double, String>>()
        for (lat in winStartLat..winEndLat) {
            val dLat = (lat + TILE_CENTER_OFFSET) - centerLat
            for (lon in winStartLon..winEndLon) {
                val dLon = (lon + TILE_CENTER_OFFSET) - centerLon
                candidates.add((dLat * dLat + dLon * dLon) to tileIdFromDegrees(lat, lon))
            }
        }
        candidates.sortWith(compareBy<Pair<Double, String>> { it.first }.thenBy { it.second })
        return candidates.take(maxTiles).map { it.second }
    }
}
