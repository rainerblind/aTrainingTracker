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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.os.Build
import android.util.Log
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheItem
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Direct background DEM resolver prioritizing local offline `.hgt` tiles ([HgtDemReader],
 * `REQ-MAP-080.3`) and falling back seamlessly to [ElevationCacheDatabaseManager] and
 * [ElevationService] (`REQ-FIL-064.3`, `REQ-FIL-072.3`, `ATT-9859`, `ATT-9957`, `ATT-10046`):
 * runs strictly off 50-Hz IMU/main threads, absorbs idempotent background route/segment seeding,
 * rejects `(0.0, 0.0)` Null-Island and corrupt `0.0 m` seeds, upgrades neighbor seeds
 * (`REQ-SEN-025.7`), and gates callbacks on `@Volatile isShutDown`.
 */
@Suppress("TooGenericExceptionCaught")
class AttFusedDemResolver @JvmOverloads constructor(
    private val elevationCacheDbProvider: () -> ElevationCacheDatabaseManager,
    private val elevationService: ElevationService = ElevationService.getInstance(),
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(),
    private val wallClockMsProvider: () -> Long = System::currentTimeMillis,
    private val seedingAction: ((ElevationCacheDatabaseManager) -> Unit)? = null,
    private val localHgtLookup: ((Double, Double) -> Double?)? = null,
    private val onElevationResolved: (Double) -> Unit
) {
    constructor(context: Context, onElevationResolved: (Double) -> Unit) : this(
        elevationCacheDbProvider = { ElevationCacheDatabaseManager.getInstance(context) },
        seedingAction = if (Build.VERSION.SDK_INT == 0) {
            null
        } else {
            { db ->
                db.seedFromRoutes(RoutesDatabaseManager.getInstance(context))
                db.seedFromSegments(SegmentsRepository.getInstance(context))
            }
        },
        localHgtLookup = if (Build.VERSION.SDK_INT == 0) {
            null
        } else {
            { lat, lon -> HgtDemReader.readElevation(context, lat, lon) }
        },
        onElevationResolved = onElevationResolved
    )

    companion object {
        private const val TAG = "AttFusedDemResolver"
        private const val NULL_ISLAND_EPSILON = 1e-5
        private const val CORRUPT_ZERO_SEED_EPSILON = 1e-4
        private const val DEM_CACHE_SEARCH_RADIUS = 2
        private const val E5_COORDINATE_SCALE = 1e5
        const val MAX_LOCAL_DEM_MATCH_METERS = 50.0
    }

    private data class DemCacheSnapshot(val latE5: Int, val lonE5: Int, val altitudeM: Double)

    private val isDemQueryInFlight = AtomicBoolean(false)
    private val hasTriggeredSeeding = AtomicBoolean(false)

    @Volatile
    var isShutDown: Boolean = false
        private set

    @Volatile
    private var latestSnapshot: DemCacheSnapshot? = null

    /**
     * Triggers one-shot idempotent background seeding of `ElevationCache.db` from saved routes and
     * segments strictly on the background worker executor (`REQ-FIL-072.3`, `ATT-9957`).
     */
    fun triggerBackgroundSeedingAsync() {
        val action = seedingAction ?: return
        if (isShutDown || !hasTriggeredSeeding.compareAndSet(false, true)) return
        try {
            executor.execute {
                if (isShutDown) return@execute
                try {
                    val db = elevationCacheDbProvider()
                    if (!isShutDown) action(db)
                } catch (e: Exception) {
                    if (Build.VERSION.SDK_INT != 0) {
                        Log.w(TAG, "Background route/segment elevation seeding failed: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT != 0) {
                Log.d(TAG, "Skipped background DEM seeding submission: ${e.message}")
            }
        }
    }

    /** Schedules background DEM cache/network resolution for [latitude], [longitude]. */
    fun resolveLocation(latitude: Double, longitude: Double) {
        val validCoords = !isShutDown && latitude.isFinite() && longitude.isFinite() &&
            !(abs(latitude) < NULL_ISLAND_EPSILON && abs(longitude) < NULL_ISLAND_EPSILON)
        if (!validCoords) return
        val latE5 = ElevationCacheDatabaseManager.toE5(latitude)
        val lonE5 = ElevationCacheDatabaseManager.toE5(longitude)
        val cached = latestSnapshot
        if (cached != null && latE5 == cached.latE5 && lonE5 == cached.lonE5) return
        try {
            executor.execute { resolveOnWorker(latitude, longitude, latE5, lonE5) }
        } catch (e: Exception) {
            Log.d(TAG, "Skipped DEM lookup submission: ${e.message}")
        }
    }

    /**
     * Lock-free spatial lookup of the most recently resolved DEM elevation (`REQ-FIL-104.2`),
     * returning `null` when shut down, unpopulated, non-finite, or further than
     * [MAX_LOCAL_DEM_MATCH_METERS] from ([latitude], [longitude]).
     */
    fun getLatestElevationNear(latitude: Double, longitude: Double): Double? {
        val snapshot = if (isShutDown) null else latestSnapshot
        val alt = snapshot?.altitudeM?.takeIf { it.isFinite() } ?: return null
        val distM = KnownLocationCalibrationPolicy.haversineDistanceMeters(
            latitude,
            longitude,
            snapshot.latE5 / E5_COORDINATE_SCALE,
            snapshot.lonE5 / E5_COORDINATE_SCALE
        )
        return if (distM <= MAX_LOCAL_DEM_MATCH_METERS) alt else null
    }

    /** Clears coordinate dedup cache at workout accumulator boundaries. */
    fun reset() {
        latestSnapshot = null
    }

    /** Marks shut down and stops executor non-blockingly (never awaits under lock). */
    fun shutDown() {
        isShutDown = true
        isDemQueryInFlight.set(false)
        reset()
        try {
            if (!executor.isShutdown) executor.shutdown()
        } catch (e: Exception) {
            Log.d(TAG, "DEM executor shutdown warning: ${e.message}")
        }
    }

    fun isQueryInFlightForTest(): Boolean = isDemQueryInFlight.get()

    private fun resolveOnWorker(latitude: Double, longitude: Double, latE5: Int, lonE5: Int) {
        if (isShutDown) return
        val localElevation = tryResolveLocalHgt(latitude, longitude)
        if (!isShutDown && localElevation != null && localElevation.isFinite()) {
            emitIfActive(latE5, lonE5, localElevation)
        } else if (!isShutDown) {
            resolveFromCacheOrNetwork(latitude, longitude, latE5, lonE5)
        }
    }

    private fun tryResolveLocalHgt(latitude: Double, longitude: Double): Double? =
        localHgtLookup?.let { lookup ->
            try {
                lookup(latitude, longitude)
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT != 0) {
                    Log.w(TAG, "Local .hgt DEM lookup failed: ${e.message}")
                }
                null
            }
        }

    private fun resolveFromCacheOrNetwork(latitude: Double, longitude: Double, latE5: Int, lonE5: Int) {
        val db = try {
            elevationCacheDbProvider()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to obtain ElevationCacheDatabaseManager: ${e.message}")
            null
        }
        if (db == null || isShutDown) return
        val cachedItem = try {
            db.getElevationItem(latitude, longitude, DEM_CACHE_SEARCH_RADIUS)
        } catch (e: Exception) {
            Log.w(TAG, "ElevationCache lookup failed: ${e.message}")
            null
        }
        if (!isShutDown) {
            handleCacheLookupResult(db, latitude, longitude, latE5, lonE5, cachedItem)
        }
    }

    private fun handleCacheLookupResult(
        db: ElevationCacheDatabaseManager,
        latitude: Double,
        longitude: Double,
        latE5: Int,
        lonE5: Int,
        cachedItem: ElevationCacheItem?
    ) {
        if (cachedItem != null) {
            val isDemCache = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE == cachedItem.source
            val isCorruptZero = !isDemCache && abs(cachedItem.altitude) < CORRUPT_ZERO_SEED_EPSILON
            if (!isCorruptZero) emitIfActive(latE5, lonE5, cachedItem.altitude)
            if (!isDemCache) fetchDemElevationOnWorker(db, latitude, longitude, latE5, lonE5, cachedItem)
        } else {
            fetchDemElevationOnWorker(db, latitude, longitude, latE5, lonE5, null)
        }
    }

    private fun fetchDemElevationOnWorker(
        db: ElevationCacheDatabaseManager,
        latitude: Double,
        longitude: Double,
        latE5: Int,
        lonE5: Int,
        matchedSeedItem: ElevationCacheItem?
    ) {
        if (isShutDown || !isDemQueryInFlight.compareAndSet(false, true)) return
        try {
            val result = elevationService.fetchElevation(latitude, longitude)
            if (!isShutDown && result is ElevationResult.Success) {
                val demAlt = result.elevationMeters
                val now = wallClockMsProvider()
                val src = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE
                db.putElevationE5(latE5, lonE5, demAlt, src, now)
                if (matchedSeedItem != null && src != matchedSeedItem.source) {
                    db.putElevationE5(matchedSeedItem.latE5, matchedSeedItem.lonE5, demAlt, src, now)
                }
                emitIfActive(latE5, lonE5, demAlt)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Async DEM elevation fetch failed: ${e.message}")
        } finally {
            isDemQueryInFlight.set(false)
        }
    }

    private fun emitIfActive(latE5: Int, lonE5: Int, elevationM: Double) {
        if (isShutDown || !elevationM.isFinite()) return
        latestSnapshot = DemCacheSnapshot(latE5, lonE5, elevationM)
        if (!isShutDown) onElevationResolved(elevationM)
    }
}
