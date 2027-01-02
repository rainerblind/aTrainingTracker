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

import android.util.Log
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheItem
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * Unit tests verifying [AttFusedDemResolver] direct cache lookup, async `ElevationService` upgrade,
 * corrupt-zero seed filtering, Null-Island rejection, E5 dedup, single-flight guard, and
 * `@Volatile isShutDown` callback gating (`REQ-FIL-064.3`, `TST-FIL-064.2`, `ATT-9859`).
 */
class AttFusedDemResolverTest {

    private lateinit var mockCacheDb: ElevationCacheDatabaseManager
    private lateinit var mockElevationService: ElevationService
    private val resolved = mutableListOf<Double>()

    private class InlineExecutorService : AbstractExecutorService() {
        private var shutdownFlag = false
        override fun shutdown() { shutdownFlag = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdownFlag = true; return mutableListOf() }
        override fun isShutdown(): Boolean = shutdownFlag
        override fun isTerminated(): Boolean = shutdownFlag
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { if (!shutdownFlag) command.run() }
    }

    private class CapturingExecutorService : AbstractExecutorService() {
        val pending = mutableListOf<Runnable>()
        private var shutdownFlag = false
        override fun shutdown() { shutdownFlag = true }
        override fun shutdownNow(): MutableList<Runnable> { shutdownFlag = true; return pending }
        override fun isShutdown(): Boolean = shutdownFlag
        override fun isTerminated(): Boolean = shutdownFlag
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { pending.add(command) }
    }

    @Before
    fun setUp() {
        resolved.clear()
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        mockCacheDb = mockk(relaxed = true)
        mockElevationService = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createResolver(executor: ExecutorService = InlineExecutorService()): AttFusedDemResolver =
        AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = executor,
            wallClockMsProvider = { 1_700_000_000_000L },
            onElevationResolved = { resolved.add(it) }
        )

    @Test
    fun demCacheHitEmitsImmediatelyWithoutNetworkCall() {
        val lat = 48.77580
        val lon = 9.18290
        val cached = ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 247.5,
            source = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
            updatedAt = 1_699_999_000_000L
        )
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns cached

        createResolver().resolveLocation(lat, lon)

        assertEquals(listOf(247.5), resolved)
        verify(exactly = 0) { mockElevationService.fetchElevation(any(), any()) }
    }

    @Test
    fun routeSeedEmitsImmediatelyThenUpgradesSelfAndNeighborSeedViaElevationService() {
        val lat = 48.77580
        val lon = 9.18290
        val neighborLatE5 = ElevationCacheDatabaseManager.toE5(lat) + 1
        val neighborLonE5 = ElevationCacheDatabaseManager.toE5(lon)
        val seed = ElevationCacheItem(
            latE5 = neighborLatE5,
            lonE5 = neighborLonE5,
            altitude = 240.0,
            source = ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED,
            updatedAt = 1_699_999_000_000L
        )
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns seed
        every { mockElevationService.fetchElevation(lat, lon) } returns ElevationResult.Success(252.3, lat, lon)

        createResolver().resolveLocation(lat, lon)

        assertEquals(listOf(240.0, 252.3), resolved)
        verify(exactly = 1) {
            mockCacheDb.putElevationE5(
                ElevationCacheDatabaseManager.toE5(lat),
                ElevationCacheDatabaseManager.toE5(lon),
                252.3,
                ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
                1_700_000_000_000L
            )
        }
        verify(exactly = 1) {
            mockCacheDb.putElevationE5(
                neighborLatE5,
                neighborLonE5,
                252.3,
                ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
                1_700_000_000_000L
            )
        }
    }

    @Test
    fun corruptZeroRouteSeedIsSkippedUntilDemUpgradeCompletes() {
        val lat = 48.77580
        val lon = 9.18290
        val zeroSeed = ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 0.0,
            source = ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED,
            updatedAt = 1_699_999_000_000L
        )
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns zeroSeed
        every { mockElevationService.fetchElevation(lat, lon) } returns ElevationResult.Success(312.0, lat, lon)

        createResolver().resolveLocation(lat, lon)

        assertEquals(listOf(312.0), resolved)
    }

    @Test
    fun nullIslandAndDuplicateE5CoordinatesAreRejected() {
        val lat = 48.77580
        val lon = 9.18290
        val cached = ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 250.0,
            source = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
            updatedAt = 1_699_999_000_000L
        )
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns cached
        val resolver = createResolver()

        resolver.resolveLocation(0.0, 0.0)
        resolver.resolveLocation(Double.NaN, lon)
        resolver.resolveLocation(lat, lon)
        resolver.resolveLocation(lat, lon)

        assertEquals(listOf(250.0), resolved)
        verify(exactly = 1) { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) }

        resolver.reset()
        resolver.resolveLocation(lat, lon)
        assertEquals(listOf(250.0, 250.0), resolved)
    }

    @Test
    fun singleFlightGuardPreventsConcurrentDuplicateElevationRequests() {
        val lat1 = 48.77580
        val lon1 = 9.18290
        val lat2 = 48.77650
        val lon2 = 9.18350
        every { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) } returns null
        lateinit var resolver: AttFusedDemResolver
        var sawInFlightDuringNestedCall = false
        every { mockElevationService.fetchElevation(lat1, lon1) } answers {
            sawInFlightDuringNestedCall = resolver.isQueryInFlightForTest()
            resolver.resolveLocation(lat2, lon2)
            ElevationResult.Success(260.0, lat1, lon1)
        }
        resolver = createResolver()

        resolver.resolveLocation(lat1, lon1)

        assertTrue(sawInFlightDuringNestedCall)
        assertFalse(resolver.isQueryInFlightForTest())
        assertEquals(listOf(260.0), resolved)
        verify(exactly = 1) { mockElevationService.fetchElevation(any(), any()) }
    }

    @Test
    fun shutDownSuppressesInFlightAndQueuedCallbacks() {
        val lat = 48.77580
        val lon = 9.18290
        val capturing = CapturingExecutorService()
        val resolver = createResolver(capturing)
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns null
        every { mockElevationService.fetchElevation(lat, lon) } answers {
            resolver.shutDown()
            ElevationResult.Success(275.0, lat, lon)
        }

        resolver.resolveLocation(lat, lon)
        assertEquals(1, capturing.pending.size)

        // Execute queued runnable: shutdown happens inside fetchElevation -> callback MUST be suppressed.
        capturing.pending.first().run()
        assertTrue(resolver.isShutDown)
        assertTrue(resolved.isEmpty())
        verify(exactly = 0) { mockCacheDb.putElevationE5(any(), any(), any(), any(), any()) }
    }

    @Test
    fun triggerBackgroundSeedingAsyncRunsOnceOffThreadAndSkipsAfterShutDown_tstFil072_3() {
        var seedCalls = 0
        val capturing = CapturingExecutorService()
        val resolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = capturing,
            wallClockMsProvider = { 1_700_000_000_000L },
            seedingAction = { seedCalls++ },
            onElevationResolved = { resolved.add(it) }
        )

        // Repeat calls must schedule strictly once via AtomicBoolean idempotency
        resolver.triggerBackgroundSeedingAsync()
        resolver.triggerBackgroundSeedingAsync()
        assertEquals(1, capturing.pending.size)
        assertEquals(0, seedCalls)

        capturing.pending.single().run()
        assertEquals(1, seedCalls)

        // Already-shut-down resolver must never schedule or run seeding
        var postShutdownSeedCalls = 0
        val capturing2 = CapturingExecutorService()
        val downResolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = capturing2,
            wallClockMsProvider = { 1_700_000_000_000L },
            seedingAction = { postShutdownSeedCalls++ },
            onElevationResolved = { resolved.add(it) }
        )
        downResolver.shutDown()
        downResolver.triggerBackgroundSeedingAsync()
        assertTrue(capturing2.pending.isEmpty())
        assertEquals(0, postShutdownSeedCalls)
    }

    @Test
    fun contextConstructorOnPureJvm_setsNullSeedingActionAndSkipsDbTouch_tstFil072_3() {
        val mockCtx = mockk<android.content.Context>(relaxed = true)
        io.mockk.mockkObject(ElevationCacheDatabaseManager.Companion)
        val resolver = AttFusedDemResolver(mockCtx) { resolved.add(it) }
        try {
            // On pure JVM (Build.VERSION.SDK_INT == 0), seedingAction is null so triggerBackgroundSeedingAsync()
            // returns immediately without touching ElevationCacheDatabaseManager.getInstance(context) or executor.
            resolver.triggerBackgroundSeedingAsync()
            verify(exactly = 0) { ElevationCacheDatabaseManager.Companion.getInstance(any()) }
        } finally {
            resolver.shutDown()
        }
    }

    @Tst("TST-MAP-080.3")
    @Test
    fun localHgtHitEmitsImmediatelyWithoutTouchingCacheDbOrElevationService() {
        val lat = 48.77580
        val lon = 9.18290
        val resolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = InlineExecutorService(),
            wallClockMsProvider = { 1_700_000_000_000L },
            localHgtLookup = { _, _ -> 318.75 },
            onElevationResolved = { resolved.add(it) }
        )

        resolver.resolveLocation(lat, lon)

        assertEquals(listOf(318.75), resolved)
        verify(exactly = 0) { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) }
        verify(exactly = 0) { mockCacheDb.putElevationE5(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { mockElevationService.fetchElevation(any(), any()) }
    }

    @Tst("TST-MAP-080.3")
    @Test
    fun localHgtMissAndExceptionFallBackSeamlesslyToCacheAndOpenMeteo() {
        val lat = 48.77580
        val lon = 9.18290
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns null
        every { mockElevationService.fetchElevation(lat, lon) } returns ElevationResult.Success(264.0, lat, lon)

        val resolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = InlineExecutorService(),
            wallClockMsProvider = { 1_700_000_000_000L },
            localHgtLookup = { _, _ -> throw java.io.IOException("disk busy") },
            onElevationResolved = { resolved.add(it) }
        )

        resolver.resolveLocation(lat, lon)

        assertEquals(listOf(264.0), resolved)
        verify(exactly = 1) { mockElevationService.fetchElevation(lat, lon) }
    }

    @Tst("TST-MAP-080.3")
    @Test
    fun shutDownDuringLocalHgtLookupSuppressesCallback() {
        val lat = 48.77580
        val lon = 9.18290
        lateinit var resolver: AttFusedDemResolver
        resolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = InlineExecutorService(),
            wallClockMsProvider = { 1_700_000_000_000L },
            localHgtLookup = { _, _ ->
                resolver.shutDown()
                512.0
            },
            onElevationResolved = { resolved.add(it) }
        )

        resolver.resolveLocation(lat, lon)

        assertTrue(resolver.isShutDown)
        assertTrue(resolved.isEmpty())
    }

    @Tst("TST-FIL-104.2")
    @Test
    fun getLatestElevationNear_enforces50mRadiusAndClearsOnResetShutDown_tstFil104_2() {
        val lat = 48.66000
        val lon = 9.07000
        val resolver = AttFusedDemResolver(
            elevationCacheDbProvider = { mockCacheDb },
            elevationService = mockElevationService,
            executor = InlineExecutorService(),
            wallClockMsProvider = { 1_700_000_000_000L },
            localHgtLookup = { _, _ -> 451.5 },
            onElevationResolved = { resolved.add(it) }
        )

        // Before any resolution -> null
        org.junit.Assert.assertNull(resolver.getLatestElevationNear(lat, lon))

        resolver.resolveLocation(lat, lon)
        // Exact & within 50 m (~22 m north) -> returns cached DEM
        assertEquals(451.5, resolver.getLatestElevationNear(lat, lon)!!, 1e-6)
        assertEquals(451.5, resolver.getLatestElevationNear(lat + 0.0002, lon)!!, 1e-6)
        // > 50 m away (~111 m north) or non-finite -> null (prevents stale cross-location DEM leak)
        org.junit.Assert.assertNull(resolver.getLatestElevationNear(lat + 0.001, lon))
        org.junit.Assert.assertNull(resolver.getLatestElevationNear(Double.NaN, lon))

        // reset() clears snapshot
        resolver.reset()
        org.junit.Assert.assertNull(resolver.getLatestElevationNear(lat, lon))

        // Re-populate then shutDown() clears snapshot and returns null
        resolver.resolveLocation(lat, lon)
        assertEquals(451.5, resolver.getLatestElevationNear(lat, lon)!!, 1e-6)
        resolver.shutDown()
        org.junit.Assert.assertNull(resolver.getLatestElevationNear(lat, lon))
    }
}
