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
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [ErtsDemReferenceResolver] (`REQ-FIL-094.3`, `TST-FIL-094.3`, `ATT-10623`).
 */
class ErtsDemReferenceResolverTest {

    @Tst("TST-FIL-094.3")
    @Test
    fun testOfflineHgtAndDemCacheResolutionWithCorruptSeedAndGpsFallback_tstFil094_3() {
        // 1. Pass 1 (.hgt) full coverage preserves coastal 0.0 m and skips ElevationCache DB completely
        var cacheCountCalls = 0
        var cacheLookupCalls = 0
        val fullHgt = ErtsDemReferenceResolver.resolveOfflineDemElevations(
            latitudes = listOf(48.65674, 53.55108, 0.0, null),
            longitudes = listOf(9.05454, 9.99368, 0.0, 9.05454),
            hgtBatchLookup = { coords ->
                assertEquals("Null-Island and null coordinates must be excluded from .hgt batch", 2, coords.size)
                listOf(438.2, 0.0)
            },
            cacheCountProvider = { cacheCountCalls++; 10L },
            cacheItemLookup = { _, _ -> cacheLookupCalls++; null }
        )
        assertEquals(438.2, fullHgt[0], 1e-6)
        assertEquals("Pass-1 coastal 0.0 m .hgt elevation must be preserved", 0.0, fullHgt[1], 1e-6)
        assertTrue("Null-Island row must remain NaN", fullHgt[2].isNaN())
        assertTrue("Null coordinate row must remain NaN", fullHgt[3].isNaN())
        assertEquals("Pass 2 cacheCount must NOT be invoked when Pass 1 covers all valid rows", 0, cacheCountCalls)
        assertEquals("Pass 2 cacheItemLookup must NOT be invoked when Pass 1 covers all valid rows", 0, cacheLookupCalls)

        // 2. Empty-cache fast path: getCacheCount() == 0L triggers zero cache item queries
        var emptyCacheItemQueries = 0
        val emptyCacheRes = ErtsDemReferenceResolver.resolveOfflineDemElevations(
            latitudes = listOf(48.65674, 48.65680, 48.65690),
            longitudes = listOf(9.05454, 9.05460, 9.05470),
            hgtBatchLookup = { coords -> List(coords.size) { null } },
            cacheCountProvider = { 0L },
            cacheItemLookup = { _, _ -> emptyCacheItemQueries++; null }
        )
        assertTrue(emptyCacheRes.all { it.isNaN() })
        assertEquals("Empty ElevationCache must execute zero item queries", 0, emptyCacheItemQueries)

        // 3. Pass 2 deduplicates (latE5, lonE5), accepts SOURCE_DEM_CACHE, rejects ROUTE/SEGMENT/corrupt 0.0 m & out-of-range .hgt
        val queriedPairs = mutableListOf<Pair<Int, Int>>()
        val mixedRes = ErtsDemReferenceResolver.resolveOfflineDemElevations(
            latitudes = listOf(
                48.65674, // 0: valid .hgt -> 438.0
                48.65675, // 1: out-of-range .hgt (-600) -> falls back to SOURCE_DEM_CACHE (441.5)
                48.65675, // 2: duplicate (latE5, lonE5) -> deduplicated cache hit (441.5)
                48.65676, // 3: SOURCE_ROUTE_SEED -> rejected -> NaN (GPS fallback)
                48.65677, // 4: SOURCE_SEGMENT_SEED -> rejected -> NaN (GPS fallback)
                48.65678, // 5: corrupt 0.0 m DEM_CACHE -> rejected -> NaN (GPS fallback)
                48.65679  // 6: cache miss -> NaN (GPS fallback)
            ),
            longitudes = listOf(9.05454, 9.05455, 9.05455, 9.05456, 9.05457, 9.05458, 9.05459),
            hgtBatchLookup = { listOf(438.0, -600.0, 9500.0, Double.NaN, null, null, null) },
            cacheCountProvider = { 5L },
            cacheItemLookup = { latE5, lonE5 ->
                queriedPairs.add(latE5 to lonE5)
                when (latE5) {
                    ElevationCacheDatabaseManager.toE5(48.65675) ->
                        ElevationCacheItem(1L, latE5, lonE5, 441.5, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 1L)
                    ElevationCacheDatabaseManager.toE5(48.65676) ->
                        ElevationCacheItem(2L, latE5, lonE5, 410.0, ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, 1L)
                    ElevationCacheDatabaseManager.toE5(48.65677) ->
                        ElevationCacheItem(3L, latE5, lonE5, 415.0, ElevationCacheDatabaseManager.SOURCE_SEGMENT_SEED, 1L)
                    ElevationCacheDatabaseManager.toE5(48.65678) ->
                        ElevationCacheItem(4L, latE5, lonE5, 0.0, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 1L)
                    else -> null
                }
            }
        )
        assertEquals(438.0, mixedRes[0], 1e-6)
        assertEquals(441.5, mixedRes[1], 1e-6)
        assertEquals(441.5, mixedRes[2], 1e-6)
        assertTrue("SOURCE_ROUTE_SEED must be rejected", mixedRes[3].isNaN())
        assertTrue("SOURCE_SEGMENT_SEED must be rejected", mixedRes[4].isNaN())
        assertTrue("Corrupt 0.0 m DEM_CACHE seed must be rejected", mixedRes[5].isNaN())
        assertTrue("Uncached coordinate must remain NaN for GPS fallback", mixedRes[6].isNaN())
        assertEquals("Duplicate (latE5, lonE5) must be queried strictly once", 5, queriedPairs.size)

        // 4. Plain-JVM SDK_INT == 0 production overload short-circuits safely without touching Android Context/DB
        val mockCtx = mockk<Context>(relaxed = true)
        val jvmSafe = ErtsDemReferenceResolver.resolveOfflineDemElevations(
            mockCtx, listOf(48.65674), listOf(9.05454)
        )
        assertEquals(1, jvmSafe.size)
        assertTrue("Plain-JVM SDK_INT == 0 production call must safely return NaN", jvmSafe[0].isNaN())
    }
}
