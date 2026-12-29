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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapStorage
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM verification tests for [GoogleMapsAvailabilityGuard] and [vectorToBitmap]
 * (`REQ-STB-029`, `REQ-STB-031`, `TST-STB-029`, `TST-STB-031`, `ATT-9880`, `ATT-9903`).
 */
// Linked test specs: TST-STB-029, TST-STB-029.1, TST-STB-029.2, TST-STB-031, TST-STB-031.1, TST-STB-031.2
class GoogleMapsAvailabilityGuardTest {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
    }

    @After
    fun tearDown() {
        GoogleMapsAvailabilityGuard.resetForTesting()
    }

    // Linked test specs: TST-STB-029.1
    @Test
    fun isGoogleMapsReady_healthyPlayServicesAndResources_cachesTrueAcrossThreads() {
        val statusCalls = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)
        val reportedErrors = AtomicInteger(0)

        GoogleMapsAvailabilityGuard.playServicesStatusProvider = {
            statusCalls.incrementAndGet()
            ConnectionResult.SUCCESS
        }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = {
            probeCalls.incrementAndGet()
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ ->
            reportedErrors.incrementAndGet()
        }

        val workerCount = 8
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(workerCount)
        val results = BooleanArray(workerCount)
        val executor = Executors.newFixedThreadPool(workerCount)
        try {
            for (i in 0 until workerCount) {
                executor.execute {
                    startLatch.await()
                    results[i] = GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext)
                    doneLatch.countDown()
                }
            }
            startLatch.countDown()
            doneLatch.await()
        } finally {
            executor.shutdownNow()
        }

        assertTrue(results.all { it })
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(1, statusCalls.get())
        assertEquals(1, probeCalls.get())
        assertEquals(0, reportedErrors.get())
    }

    // Linked test specs: TST-STB-029.1
    @Test
    fun isGoogleMapsReady_grapheneOsGmscompatNpe_catchesReportsOnceAndCachesFalse() {
        val probeCalls = AtomicInteger(0)
        val reported = mutableListOf<Pair<String, Throwable>>()
        val mockPm = mockk<PackageManager>()
        every { mockContext.packageManager } returns mockPm
        every {
            mockPm.getResourcesForApplication(GoogleMapsAvailabilityGuard.GMS_PACKAGE_NAME)
        } answers {
            probeCalls.incrementAndGet()
            throw NullPointerException(
                "Attempt to invoke virtual method 'int java.lang.String.length()' on a null object reference"
            )
        }

        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { stage, err ->
            reported.add(stage to err)
        }

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(1, probeCalls.get())
        assertEquals(1, reported.size)
        assertTrue(reported.single().second is NullPointerException)
    }

    // Linked test specs: TST-STB-029.1
    @Test
    fun isGoogleMapsReady_missingPlayServices_returnsFalseWithoutProbingResourcesOrReporting() {
        val statusCalls = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)
        val reportedErrors = AtomicInteger(0)

        GoogleMapsAvailabilityGuard.playServicesStatusProvider = {
            statusCalls.incrementAndGet()
            ConnectionResult.SERVICE_MISSING
        }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { probeCalls.incrementAndGet() }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> reportedErrors.incrementAndGet() }

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(2, statusCalls.get())
        assertEquals(0, probeCalls.get())
        assertEquals(0, reportedErrors.get())
    }

    // Linked test specs: TST-STB-029.1
    @Test
    fun isGoogleMapsReady_transientPlayServicesStatus_recoversAutomaticallyWhenSuccessWithoutReset() {
        var playStatus = ConnectionResult.SERVICE_UPDATING
        val statusCalls = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)
        val reportedErrors = AtomicInteger(0)

        GoogleMapsAvailabilityGuard.playServicesStatusProvider = {
            statusCalls.incrementAndGet()
            playStatus
        }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { probeCalls.incrementAndGet() }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> reportedErrors.incrementAndGet() }

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(0, probeCalls.get())

        playStatus = ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(0, probeCalls.get())

        playStatus = ConnectionResult.SUCCESS
        assertTrue(
            "Transient Play Services status must not poison cache once SUCCESS is returned",
            GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext)
        )
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(3, statusCalls.get())
        assertEquals(1, probeCalls.get())
        assertEquals(0, reportedErrors.get())
    }

    // Linked test specs: TST-STB-029.1
    @Test
    fun invalidateCache_allowsCleanReprobeAfterLatchedThrowableFailure() {
        var shouldThrow = true
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = {
            if (shouldThrow) throw NullPointerException("gmscompat")
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        shouldThrow = false
        assertFalse(
            "Latched Throwable failure must persist until invalidateCache()",
            GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext)
        )

        GoogleMapsAvailabilityGuard.invalidateCache()
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun safeInitialize_healthyDevice_initializesExactlyOnceAndCachesTrue() {
        val initCalls = AtomicInteger(0)
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, callback ->
            initCalls.incrementAndGet()
            callback(MapsInitializer.Renderer.LATEST)
            ConnectionResult.SUCCESS
        }

        assertTrue(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        assertTrue(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(1, initCalls.get())
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun safeInitialize_mapsInitializerThrowsRuntimeException_catchesAndMarksUnavailable() {
        val reported = mutableListOf<Throwable>()
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ ->
            throw IllegalStateException("GmsCore maps dynamite broken")
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, err -> reported.add(err) }

        assertFalse(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(1, reported.size)
        assertTrue(reported.single() is IllegalStateException)
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun safeInitialize_mapsInitializerReturnsNonSuccess_returnsFalseWithoutPermanentCachePoisoning() {
        var initStatus = ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED
        val initCalls = AtomicInteger(0)
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, callback ->
            initCalls.incrementAndGet()
            if (initStatus == ConnectionResult.SUCCESS) callback(MapsInitializer.Renderer.LATEST)
            initStatus
        }

        assertFalse(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        initStatus = ConnectionResult.SUCCESS
        assertTrue(
            "Transient non-SUCCESS MapsInitializer status must recover on subsequent call",
            GoogleMapsAvailabilityGuard.safeInitialize(mockContext)
        )
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(2, initCalls.get())
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun safeInitialize_whenGmsResourcesProbeFails_skipsMapsInitializer() {
        val initCalls = AtomicInteger(0)
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { throw NullPointerException("gmscompat") }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ ->
            initCalls.incrementAndGet()
            ConnectionResult.SUCCESS
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        assertFalse(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        assertEquals(0, initCalls.get())
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun safeInitialize_offMainThreadOnAndroidSdk_skipsWithoutPoisoningCache() {
        val initCalls = AtomicInteger(0)
        var onMainThread = false
        GoogleMapsAvailabilityGuard.sdkIntProvider = { 34 }
        GoogleMapsAvailabilityGuard.mainThreadChecker = { onMainThread }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ ->
            initCalls.incrementAndGet()
            ConnectionResult.SUCCESS
        }

        assertFalse(GoogleMapsAvailabilityGuard.safeInitialize(mockContext))
        assertEquals(0, initCalls.get())

        onMainThread = true
        assertTrue(
            "Off-main-thread skip must not poison cachedReady = false",
            GoogleMapsAvailabilityGuard.safeInitialize(mockContext)
        )
        assertEquals(1, initCalls.get())
    }

    // Linked test specs: TST-STB-029.1, TST-STB-029.2
    @Test
    fun recordFailureAndMarkUnavailable_flipsHealthyCacheToFalseAndReports() {
        val reported = mutableListOf<String>()
        GoogleMapsAvailabilityGuard.setReadyForTesting(true)
        GoogleMapsAvailabilityGuard.nonFatalReporter = { stage, _ -> reported.add(stage) }

        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        GoogleMapsAvailabilityGuard.recordFailureAndMarkUnavailable(
            "CleanupMapView.onStart",
            NullPointerException("GmsCoreFileServerClientHooks")
        )
        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(listOf("CleanupMapView.onStart"), reported)
    }

    // Linked test specs: TST-STB-029.2
    @Test
    fun vectorToBitmap_whenBitmapDescriptorFactoryUninitialized_returnsNullSafely() {
        mockkStatic(android.graphics.Color::class)
        mockkStatic(ContextCompat::class)
        mockkStatic(BitmapDescriptorFactory::class)
        try {
            every { android.graphics.Color.colorToHSV(any(), any()) } just Runs
            every { ContextCompat.getDrawable(any(), any()) } returns null
            every { BitmapDescriptorFactory.defaultMarker(any()) } throws
                NullPointerException("IBitmapDescriptorFactory is not initialized")
            every { BitmapDescriptorFactory.defaultMarker() } throws
                NullPointerException("IBitmapDescriptorFactory is not initialized")

            assertNull(vectorToBitmap(mockContext, resId = -1, sizeDp = 24, tint = Color.Red))
            assertNull(vectorToBitmap(mockContext, resId = 12345, sizeDp = 24, tint = Color.Red))
        } finally {
            unmockkStatic(BitmapDescriptorFactory::class)
            unmockkStatic(ContextCompat::class)
            unmockkStatic(android.graphics.Color::class)
        }
    }

    // Linked test specs: TST-STB-031.1
    @Test
    fun prewarmAndInitializeAsync_runsStoragePrewarmStrictlyBeforeMainThreadInitWithSingleProbe() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val counts = IntArray(4) // 0:prewarm, 1:status, 2:resources, 3:mapsInit
        val queuedBg = Collections.synchronizedList(mutableListOf<Runnable>())
        val queuedMain = Collections.synchronizedList(mutableListOf<Runnable>())

        GoogleMapsAvailabilityGuard.backgroundExecutor = { queuedBg.add(it) }
        GoogleMapsAvailabilityGuard.mainThreadPoster = { events.add("mainPost"); queuedMain.add(it) }
        GoogleMapsAvailabilityGuard.storagePrewarmer = { counts[0]++; events.add("prewarm") }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = {
            counts[1]++; events.add("probe:status"); ConnectionResult.SUCCESS
        }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { counts[2]++; events.add("probe:resources") }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, onReady ->
            counts[3]++; events.add("mapsInit"); onReady(MapsInitializer.Renderer.LATEST); ConnectionResult.SUCCESS
        }

        invokeConcurrently(8) { GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext) }

        assertEquals(MapsReadinessState.WARMING_UP, GoogleMapsAvailabilityGuard.readinessState.value)
        assertEquals(1, queuedBg.size)
        assertEquals(0, counts[3])

        queuedBg.single().run()
        assertEquals(MapsReadinessState.WARMING_UP, GoogleMapsAvailabilityGuard.readinessState.value)
        assertEquals(1, queuedMain.size)
        assertEquals(0, counts[3])

        queuedMain.single().run()
        assertEquals(MapsReadinessState.READY, GoogleMapsAvailabilityGuard.readinessState.value)
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(listOf(1, 1, 1, 1), counts.toList())
        assertEquals(listOf("prewarm", "probe:status", "probe:resources", "mainPost", "mapsInit"), events)
    }

    private fun invokeConcurrently(workers: Int, block: () -> Unit) {
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(workers)
        val pool = Executors.newFixedThreadPool(workers)
        try {
            repeat(workers) {
                pool.execute { startLatch.await(); block(); doneLatch.countDown() }
            }
            startLatch.countDown()
            doneLatch.await()
        } finally {
            pool.shutdownNow()
        }
    }

    // Linked test specs: TST-STB-031.1
    @Test
    fun defaultStoragePrewarm_touchesAllExternalAndCacheDirectoriesEvenWhenOneThrows() {
        every { mockContext.getExternalFilesDirs(null) } throws SecurityException("FUSE busy")
        every { mockContext.getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME) } returns File("/tmp/maps")
        every { mockContext.externalCacheDirs } returns arrayOf(File("/tmp/ext_cache"))
        every { mockContext.cacheDir } returns File("/tmp/cache")
        every { mockContext.filesDir } returns File("/tmp/files")

        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ -> ConnectionResult.SUCCESS }

        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)

        assertEquals(MapsReadinessState.READY, GoogleMapsAvailabilityGuard.readinessState.value)
        verify(exactly = 1) { mockContext.getExternalFilesDirs(null) }
        verify(exactly = 1) { mockContext.getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME) }
        verify(exactly = 1) { mockContext.externalCacheDirs }
        verify(exactly = 1) { mockContext.cacheDir }
        verify(exactly = 1) { mockContext.filesDir }
    }

    // Linked test specs: TST-STB-031.2
    @Test
    fun prewarmAndInitializeAsync_storagePrewarmerThrows_degradesGracefullyToReady() {
        GoogleMapsAvailabilityGuard.storagePrewarmer = { throw SecurityException("Storage unmounted") }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ -> ConnectionResult.SUCCESS }

        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)

        assertEquals(MapsReadinessState.READY, GoogleMapsAvailabilityGuard.readinessState.value)
        assertTrue(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
    }

    // Linked test specs: TST-STB-031.2
    @Test
    fun prewarmAndInitializeAsync_staleCallbacksFencedByGenerationAfterFailureOrInvalidate() {
        val queuedBg = mutableListOf<Runnable>()
        val queuedMain = mutableListOf<Runnable>()
        val initCalls = AtomicInteger(0)

        GoogleMapsAvailabilityGuard.backgroundExecutor = { queuedBg.add(it) }
        GoogleMapsAvailabilityGuard.mainThreadPoster = { queuedMain.add(it) }
        GoogleMapsAvailabilityGuard.storagePrewarmer = { }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ ->
            initCalls.incrementAndGet()
            ConnectionResult.SUCCESS
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        // Case A: runtime failure recorded while background prewarm is still queued
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)
        GoogleMapsAvailabilityGuard.recordFailureAndMarkUnavailable(
            "CleanupMapView.onStart",
            IllegalStateException("fail")
        )
        queuedBg.removeFirst().run()
        assertEquals(0, queuedMain.size)
        assertEquals(0, initCalls.get())
        assertEquals(MapsReadinessState.UNAVAILABLE, GoogleMapsAvailabilityGuard.readinessState.value)

        // Case B: invalidateCache() called after background step posted main runnable
        GoogleMapsAvailabilityGuard.invalidateCache()
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)
        queuedBg.removeFirst().run()
        assertEquals(1, queuedMain.size)
        GoogleMapsAvailabilityGuard.invalidateCache()
        queuedMain.removeFirst().run()
        assertEquals(0, initCalls.get())
        assertEquals(MapsReadinessState.WARMING_UP, GoogleMapsAvailabilityGuard.readinessState.value)
    }

    // Linked test specs: TST-STB-031.2
    @Test
    fun prewarmAndInitializeAsync_grapheneOsNpe_latchesUnavailableWithoutPostingMapsInit() {
        val prewarmCalls = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)
        val mainPosts = AtomicInteger(0)
        val initCalls = AtomicInteger(0)

        GoogleMapsAvailabilityGuard.storagePrewarmer = { prewarmCalls.incrementAndGet() }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = {
            probeCalls.incrementAndGet()
            throw NullPointerException("GmsCoreFileServerClientHooks")
        }
        GoogleMapsAvailabilityGuard.mainThreadPoster = { mainPosts.incrementAndGet(); it.run() }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ ->
            initCalls.incrementAndGet()
            ConnectionResult.SUCCESS
        }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)

        assertEquals(MapsReadinessState.UNAVAILABLE, GoogleMapsAvailabilityGuard.readinessState.value)
        assertEquals(1, prewarmCalls.get())
        assertEquals(1, probeCalls.get())
        assertEquals(0, mainPosts.get())
        assertEquals(0, initCalls.get())
    }

    // Linked test specs: TST-STB-031.2
    @Test
    fun prewarmAndInitializeAsync_transientNonSuccess_recoversSilentlyWithoutWarmingUpFlicker() {
        var playStatus = ConnectionResult.SERVICE_UPDATING
        val queuedBg = mutableListOf<Runnable>()
        val queuedMain = mutableListOf<Runnable>()

        GoogleMapsAvailabilityGuard.backgroundExecutor = { queuedBg.add(it) }
        GoogleMapsAvailabilityGuard.mainThreadPoster = { queuedMain.add(it) }
        GoogleMapsAvailabilityGuard.storagePrewarmer = { }
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { playStatus }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ -> ConnectionResult.SUCCESS }

        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)
        queuedBg.removeFirst().run()
        assertEquals(MapsReadinessState.UNAVAILABLE, GoogleMapsAvailabilityGuard.readinessState.value)
        assertTrue(queuedMain.isEmpty())

        // Silent retry after Play Services finishes updating: stays UNAVAILABLE (never flickers WARMING_UP)
        playStatus = ConnectionResult.SUCCESS
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(mockContext)
        assertEquals(
            "Retry from transient UNAVAILABLE must not flicker WARMING_UP",
            MapsReadinessState.UNAVAILABLE,
            GoogleMapsAvailabilityGuard.readinessState.value
        )
        queuedBg.removeFirst().run()
        assertEquals(1, queuedMain.size)
        queuedMain.removeFirst().run()
        assertEquals(MapsReadinessState.READY, GoogleMapsAvailabilityGuard.readinessState.value)
    }

    // Linked test specs: TST-STB-031.2
    @Test
    fun isGoogleMapsReady_whenProbeThrows_syncsReadinessStateToUnavailable() {
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { ConnectionResult.SUCCESS }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { throw NullPointerException("gmscompat") }
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        assertFalse(GoogleMapsAvailabilityGuard.isGoogleMapsReady(mockContext))
        assertEquals(MapsReadinessState.UNAVAILABLE, GoogleMapsAvailabilityGuard.readinessState.value)
    }
}
