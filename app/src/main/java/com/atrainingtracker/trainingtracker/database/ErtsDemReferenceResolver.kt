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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Build
import com.atrainingtracker.banalservice.devices.KnownLocationCalibrationPolicy
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.google.android.gms.maps.model.LatLng
import java.io.IOException
import kotlin.math.abs

/**
 * Offline terrain DEM & Known-Location reference resolver for post-workout ERTS
 * (`REQ-FIL-094.3`, `REQ-FIL-096.1`, `ATT-10623`, `ATT-10751`) when `WorkoutSamples.db` lacks a
 * legacy DEM column: Pass 1 batch-reads local `.hgt` tiles (`O(1)` tile opens, preserving coastal
 * `0.0 m`); Pass 2 lazily queries deduplicated SQL-filtered `SOURCE_DEM_CACHE` entries (`toleranceE5 = 20`)
 * strictly when Pass 1 leaves unresolved rows and `getCacheCount() > 0L`; Pass 3 unconditionally
 * anchors matching valid GNSS rows via fail-closed [KnownLocationCalibrationPolicy] against
 * `StartLocation2Altitude.db`.
 */
object ErtsDemReferenceResolver {
    private const val MIN_VALID_ELEVATION_M = -500.0
    private const val MAX_VALID_ELEVATION_M = 9000.0
    private const val CORRUPT_ZERO_SEED_EPSILON = 1e-4
    private const val LEGACY_DEM_CACHE_TOLERANCE_E5 = 2
    private const val WIDENED_DEM_CACHE_TOLERANCE_E5 = ElevationCacheDatabaseManager.DEFAULT_DEM_CACHE_TOLERANCE_E5
    private const val TIE_DISTANCE_EPSILON_M = 1e-3
    private const val LON_MASK = 0xFFFFFFFFL
    private const val LAT_SHIFT_BITS = 32

    /** Resolved offline elevations (`NaN` if unresolved) plus Known-Location anchor mask (`REQ-FIL-096.1`). */
    class OfflineReferenceResult(val elevations: DoubleArray, val isKnownLocationMask: BooleanArray)

    /** Production entry point (`Build.VERSION.SDK_INT == 0` guarded; invoke post-cursor on IO). */
    fun resolveOfflineDemElevations(
        context: Context,
        latitudes: List<Double?>,
        longitudes: List<Double?>
    ): DoubleArray {
        val count = minOf(latitudes.size, longitudes.size)
        if (count == 0 || Build.VERSION.SDK_INT == 0) return DoubleArray(count) { Double.NaN }
        var lazyDb: ElevationCacheDatabaseManager? = null
        val db: () -> ElevationCacheDatabaseManager? = {
            lazyDb ?: runCatchingDb { ElevationCacheDatabaseManager.getInstance(context) }?.also { lazyDb = it }
        }
        return resolveOfflineDemElevations(
            latitudes, longitudes,
            hgtBatchLookup = { coords -> readHgtSafe(context, coords) },
            cacheCountProvider = { runCatchingDb { db()?.getCacheCount() } ?: 0L },
            cacheItemLookup = { e5Lat, e5Lon ->
                runCatchingDb { db()?.getElevationItem(e5Lat, e5Lon, LEGACY_DEM_CACHE_TOLERANCE_E5) }
            }
        )
    }

    /**
     * 3-pass resolver: `.hgt` -> widened `SOURCE_DEM_CACHE` -> fail-closed Known Locations (`REQ-FIL-096.1`).
     */
    fun resolveOfflineDemAndKnownLocationReferences(
        context: Context,
        latitudes: List<Double?>,
        longitudes: List<Double?>,
        accuraciesM: List<Double?>
    ): OfflineReferenceResult {
        val count = minOf(latitudes.size, longitudes.size)
        if (count == 0 || Build.VERSION.SDK_INT == 0) {
            return OfflineReferenceResult(DoubleArray(count) { Double.NaN }, BooleanArray(count))
        }
        var lazyDb: ElevationCacheDatabaseManager? = null
        val db: () -> ElevationCacheDatabaseManager? = {
            lazyDb ?: runCatchingDb { ElevationCacheDatabaseManager.getInstance(context) }?.also { lazyDb = it }
        }
        return resolveOfflineDemAndKnownLocationReferences(
            latitudes, longitudes, accuraciesM,
            hgtBatchLookup = { coords -> readHgtSafe(context, coords) },
            cacheCountProvider = { runCatchingDb { db()?.getCacheCount() } ?: 0L },
            demCacheItemLookup = { e5Lat, e5Lon ->
                runCatchingDb { db()?.getNearestDemCacheItem(e5Lat, e5Lon, WIDENED_DEM_CACHE_TOLERANCE_E5) }
            },
            knownLocationsProvider = {
                runCatchingDb { KnownLocationsDatabaseManager.getInstance(context).allLocations } ?: emptyList()
            }
        )
    }

    /** Pure-JVM injectable batch DEM resolver (`Pass 1 .hgt` -> lazy `Pass 2 SOURCE_DEM_CACHE`). */
    internal fun resolveOfflineDemElevations(
        latitudes: List<Double?>,
        longitudes: List<Double?>,
        hgtBatchLookup: (List<LatLng>) -> List<Double?>,
        cacheCountProvider: () -> Long,
        cacheItemLookup: (Int, Int) -> ElevationCacheItem?
    ): DoubleArray {
        val count = minOf(latitudes.size, longitudes.size)
        val resolved = DoubleArray(count) { Double.NaN }
        val validIndices = ArrayList<Int>(count); val validCoords = ArrayList<LatLng>(count)
        for (i in 0 until count) {
            val lat = latitudes[i]; val lon = longitudes[i]
            if (ExtendedRtsOdometrySmoother.hasValidGnssFix(lat, lon)) {
                validIndices.add(i); validCoords.add(LatLng(lat!!, lon!!))
            }
        }
        if (validIndices.isNotEmpty()) {
            val hgtResults = hgtBatchLookup(validCoords); val unresolved = ArrayList<Int>()
            for (k in validIndices.indices) {
                val idx = validIndices[k]; val alt = hgtResults.getOrNull(k)
                if (alt != null && isValidElevation(alt)) resolved[idx] = alt else unresolved.add(idx)
            }
            if (unresolved.isNotEmpty() && cacheCountProvider() > 0L) {
                fillFromDemCache(latitudes, longitudes, unresolved, cacheItemLookup, resolved)
            }
        }
        return resolved
    }

    /** Pure-JVM injectable 3-pass resolver (`.hgt` -> widened `SOURCE_DEM_CACHE` -> fail-closed Known Locations). */
    internal fun resolveOfflineDemAndKnownLocationReferences(
        latitudes: List<Double?>,
        longitudes: List<Double?>,
        accuraciesM: List<Double?>,
        hgtBatchLookup: (List<LatLng>) -> List<Double?>,
        cacheCountProvider: () -> Long,
        demCacheItemLookup: (Int, Int) -> ElevationCacheItem?,
        knownLocationsProvider: () -> List<KnownLocationsDatabaseManager.MyLocation>
    ): OfflineReferenceResult {
        val resolved = resolveOfflineDemElevations(
            latitudes, longitudes, hgtBatchLookup, cacheCountProvider, demCacheItemLookup
        )
        val isKnownLocation = BooleanArray(resolved.size)
        val candidates = knownLocationsProvider().filter { isEligibleKnownLocation(it) }
        if (candidates.isEmpty()) return OfflineReferenceResult(resolved, isKnownLocation)

        for (i in resolved.indices) {
            val lat = latitudes[i]; val lon = longitudes[i]; val acc = accuraciesM.getOrNull(i)
            if (!ExtendedRtsOdometrySmoother.hasValidGnssFix(lat, lon) ||
                !KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(acc)
            ) continue
            val matched = selectBestKnownLocation(lat!!, lon!!, acc!!, resolved[i].takeIf { it.isFinite() }, candidates)
            if (matched != null) { resolved[i] = matched.altitude; isKnownLocation[i] = true }
        }
        return OfflineReferenceResult(resolved, isKnownLocation)
    }

    private fun selectBestKnownLocation(
        lat: Double,
        lon: Double,
        accM: Double,
        localDem: Double?,
        candidates: List<KnownLocationsDatabaseManager.MyLocation>
    ): KnownLocationsDatabaseManager.MyLocation? {
        var best: KnownLocationsDatabaseManager.MyLocation? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (loc in candidates) {
            val dist = KnownLocationCalibrationPolicy.haversineDistanceMeters(
                lat, lon, loc.latLng.latitude, loc.latLng.longitude
            )
            val decision = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = dist,
                geofenceRadiusMeters = loc.radius,
                accuracyMeters = accM,
                referenceAltitudeMeters = loc.altitude,
                isLocked = loc.isLocked,
                elevationSource = loc.source,
                localDemAltitudeMeters = localDem
            )
            if (decision.shouldCalibrate && (best == null || isBetterCandidate(loc, dist, best, bestDist))) {
                best = loc
                bestDist = dist
            }
        }
        return best
    }

    private fun isBetterCandidate(
        cand: KnownLocationsDatabaseManager.MyLocation,
        candDist: Double,
        best: KnownLocationsDatabaseManager.MyLocation,
        bestDist: Double
    ): Boolean {
        val candAuth = cand.isLocked || cand.source == ElevationSource.MANUAL_USER
        val bestAuth = best.isLocked || best.source == ElevationSource.MANUAL_USER
        val nameCmp = cand.name.orEmpty().compareTo(best.name.orEmpty())
        return when {
            abs(candDist - bestDist) > TIE_DISTANCE_EPSILON_M -> candDist < bestDist
            candAuth != bestAuth -> candAuth
            cand.hitCount != best.hitCount -> cand.hitCount > best.hitCount
            nameCmp != 0 -> nameCmp < 0
            else -> cand.id < best.id
        }
    }

    private fun isEligibleKnownLocation(loc: KnownLocationsDatabaseManager.MyLocation): Boolean {
        if (loc.radius <= 0 || !isValidElevation(loc.altitude)) return false
        val trustedZero = loc.isLocked || loc.source == ElevationSource.MANUAL_USER ||
            loc.source == ElevationSource.INTERNET_DEM
        return abs(loc.altitude) >= CORRUPT_ZERO_SEED_EPSILON || trustedZero
    }

    private fun fillFromDemCache(
        latitudes: List<Double?>, longitudes: List<Double?>, unresolved: List<Int>,
        cacheItemLookup: (Int, Int) -> ElevationCacheItem?, resolved: DoubleArray
    ) {
        val dedupCache = HashMap<Long, Double>()
        for (rowIdx in unresolved) {
            val latE5 = ElevationCacheDatabaseManager.toE5(latitudes[rowIdx]!!)
            val lonE5 = ElevationCacheDatabaseManager.toE5(longitudes[rowIdx]!!)
            val key = (latE5.toLong() shl LAT_SHIFT_BITS) or (lonE5.toLong() and LON_MASK)
            val cachedAlt = dedupCache.getOrPut(key) {
                val item = cacheItemLookup(latE5, lonE5)
                if (item != null && isValidDemCacheItem(item)) item.altitude else Double.NaN
            }
            if (cachedAlt.isFinite()) resolved[rowIdx] = cachedAlt
        }
    }

    private fun readHgtSafe(context: Context, coords: List<LatLng>): List<Double?> = try {
        HgtDemReader.readElevationsBatch(context, coords)
    } catch (_: IOException) { List(coords.size) { null } } catch (_: SecurityException) { List(coords.size) { null } }
    private inline fun <T> runCatchingDb(block: () -> T): T? = try { block() } catch (_: SQLiteException) {
        null
    } catch (_: IllegalStateException) { null } catch (_: SecurityException) { null }
    private fun isValidElevation(altM: Double): Boolean =
        altM.isFinite() && altM > MIN_VALID_ELEVATION_M && altM < MAX_VALID_ELEVATION_M
    private fun isValidDemCacheItem(item: ElevationCacheItem): Boolean =
        item.source == ElevationCacheDatabaseManager.SOURCE_DEM_CACHE &&
            isValidElevation(item.altitude) && abs(item.altitude) >= CORRUPT_ZERO_SEED_EPSILON
}
