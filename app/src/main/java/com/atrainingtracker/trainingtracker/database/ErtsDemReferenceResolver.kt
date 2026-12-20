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
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.google.android.gms.maps.model.LatLng
import java.io.IOException
import kotlin.math.abs

/**
 * Offline terrain DEM reference resolver for post-workout ERTS (`REQ-FIL-094.3`, `ATT-10623`) when
 * `WorkoutSamples.db` lacks a legacy DEM column: Pass 1 batch-reads local `.hgt` tiles (`O(1)` tile
 * opens, preserving coastal `0.0 m`); Pass 2 lazily queries deduplicated `SOURCE_DEM_CACHE` entries
 * strictly when Pass 1 leaves unresolved rows and `getCacheCount() > 0L`.
 */
object ErtsDemReferenceResolver {
    private const val MIN_VALID_ELEVATION_M = -500.0
    private const val MAX_VALID_ELEVATION_M = 9000.0
    private const val CORRUPT_ZERO_SEED_EPSILON = 1e-4
    private const val DEM_CACHE_TOLERANCE_E5 = 2
    private const val LON_MASK = 0xFFFFFFFFL
    private const val LAT_SHIFT_BITS = 32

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
                runCatchingDb { db()?.getElevationItem(e5Lat, e5Lon, DEM_CACHE_TOLERANCE_E5) }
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
