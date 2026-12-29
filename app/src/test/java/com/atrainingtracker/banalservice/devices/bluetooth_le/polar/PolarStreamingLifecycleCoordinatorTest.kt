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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.settings.SensorSearchSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PolarStreamingLifecycleCoordinatorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        PolarStreamingLifecycleCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        PolarStreamingLifecycleCoordinator.resetForTesting()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    @Test
    @Tst("TST-CON-070.1")
    fun testActiveWorkoutBackoffCap_capsTrackingAndPausedAt10sAndPreservesRestingPolicy_TST_CON_070_1() {
        // Configure 2-minute (120_000 ms) periodic re-search preset (matching field run 2026-12-02_190618)
        SensorSearchSettings.setPeriodicResearchEnabled(context, true)
        SensorSearchSettings.setPeriodicResearchFinalPeriodSec(context, 120)

        for (activeMode in listOf(TrackingMode.TRACKING, TrackingMode.PAUSED)) {
            var current = 1_000L
            val effectiveSeq = mutableListOf<Long>()
            repeat(8) {
                val eff = PolarStreamingLifecycleCoordinator.computeEffectiveReconnectDelayMs(current, activeMode, context)
                effectiveSeq.add(eff)
                current = PolarStreamingLifecycleCoordinator.computeNextReconnectDelayMs(eff, activeMode, context)
            }
            assertEquals(
                "Active $activeMode backoff must progress 1s->2s->4s->8s->10s->10s",
                listOf(1_000L, 2_000L, 4_000L, 8_000L, 10_000L, 10_000L, 10_000L, 10_000L),
                effectiveSeq
            )
        }

        // Disabled periodic re-search (legacy 16s ceiling) is also capped at 10s during active workouts
        SensorSearchSettings.setPeriodicResearchEnabled(context, false)
        assertEquals(
            10_000L,
            PolarStreamingLifecycleCoordinator.computeEffectiveReconnectDelayMs(16_000L, TrackingMode.TRACKING, context)
        )
        assertEquals(
            10_000L,
            PolarStreamingLifecycleCoordinator.computeNextReconnectDelayMs(8_000L, TrackingMode.TRACKING, context)
        )

        // Resting READY preserves SensorReconnectBackoffPolicy (1s..120s when enabled)
        SensorSearchSettings.setPeriodicResearchEnabled(context, true)
        SensorSearchSettings.setPeriodicResearchFinalPeriodSec(context, 120)
        var restingCurrent = 1_000L
        val restingSeq = mutableListOf<Long>()
        repeat(8) {
            val eff = PolarStreamingLifecycleCoordinator.computeEffectiveReconnectDelayMs(restingCurrent, TrackingMode.READY, context)
            restingSeq.add(eff)
            restingCurrent = PolarStreamingLifecycleCoordinator.computeNextReconnectDelayMs(eff, TrackingMode.READY, context)
        }
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 64_000L, 120_000L),
            restingSeq
        )
    }

    @Test
    @Tst("TST-CON-070.2")
    fun testDemandRegistry_routesPhasedLeasesFlickerFreeAndBidirectionalEdges_TST_CON_070_2() {
        // Live-sensor route classification
        assertTrue(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("start_tracking"))
        assertTrue(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("sensors"))
        assertTrue(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("morning_hrv"))
        assertTrue(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("morning_hrv?forceFullHrv=true"))
        assertTrue(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("hrv_test"))
        assertFalse(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("workouts"))
        assertFalse(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("workouts?pushed=true&workoutId=42"))
        assertFalse(PolarStreamingLifecycleCoordinator.isLiveSensorRoute("periods"))
        assertFalse(PolarStreamingLifecycleCoordinator.isLiveSensorRoute(null))

        val edges = mutableListOf<Boolean>()
        val listener: (Boolean) -> Unit = { edges.add(it) }
        PolarStreamingLifecycleCoordinator.registerDemandListener(listener)

        assertFalse(PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer())
        assertFalse(PolarStreamingLifecycleCoordinator.isStreamingDemanded(TrackingMode.READY, isSearchingForNewDevices = false))
        assertTrue(PolarStreamingLifecycleCoordinator.isStreamingDemanded(TrackingMode.TRACKING, isSearchingForNewDevices = false))
        assertTrue(PolarStreamingLifecycleCoordinator.isStreamingDemanded(TrackingMode.PAUSED, isSearchingForNewDevices = false))
        assertTrue(PolarStreamingLifecycleCoordinator.isStreamingDemanded(TrackingMode.READY, isSearchingForNewDevices = true))

        // Rising edge on entering live-sensor UI (START_TRACKING), zero flicker on live-to-live route switch (SENSORS)
        PolarStreamingLifecycleCoordinator.setLiveSensorUiActive(true)
        PolarStreamingLifecycleCoordinator.setLiveSensorUiActive(true)
        assertEquals(listOf(true), edges)
        assertTrue(PolarStreamingLifecycleCoordinator.isStreamingDemanded(TrackingMode.READY, isSearchingForNewDevices = false))

        // Phase-scoped consumer lease keeps demand active across UI backgrounding until lease releases
        val leaseToken = Any()
        PolarStreamingLifecycleCoordinator.acquireConsumerLease(leaseToken)
        PolarStreamingLifecycleCoordinator.setLiveSensorUiActive(false)
        assertTrue(PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer())
        assertEquals("Lease must prevent premature falling edge while measurement active", listOf(true), edges)

        PolarStreamingLifecycleCoordinator.releaseConsumerLease(leaseToken)
        assertFalse(PolarStreamingLifecycleCoordinator.hasActiveLiveConsumer())
        assertEquals("Falling edge must fire once both UI and lease are inactive", listOf(true, false), edges)

        // Returning to live UI fires rising edge again
        PolarStreamingLifecycleCoordinator.setLiveSensorUiActive(true)
        assertEquals(listOf(true, false, true), edges)

        PolarStreamingLifecycleCoordinator.unregisterDemandListener(listener)
    }

    @Test
    @Tst("TST-CON-070.2")
    fun testPairedDeviceSearchWakeUp_coalescesConcurrentRequestsOntoMainPosterAndSkipsWhenAlreadySearching_TST_CON_070_2() {
        val mockDm = io.mockk.mockk<com.atrainingtracker.banalservice.devices.DeviceManager>(relaxed = true)
        io.mockk.every { mockDm.isSearchingForNewRemoteDevices() } returns false
        val dmField = com.atrainingtracker.banalservice.BANALService::class.java
            .getDeclaredField("cDeviceManager")
            .apply { isAccessible = true }
        val prevDm = dmField.get(null)
        dmField.set(null, mockDm)

        val posted = java.util.concurrent.CopyOnWriteArrayList<Runnable>()
        PolarStreamingLifecycleCoordinator.mainThreadWakeUpPoster = { task -> posted.add(task) }

        try {
            // Two concurrent background threads racing wake-up coalesce strictly into 1 Main-Looper Runnable
            val startLatch = java.util.concurrent.CountDownLatch(1)
            val doneLatch = java.util.concurrent.CountDownLatch(2)
            repeat(2) {
                Thread {
                    startLatch.await()
                    PolarStreamingLifecycleCoordinator.requestPairedDeviceSearchWakeUp()
                    doneLatch.countDown()
                }.start()
            }
            startLatch.countDown()
            assertTrue(doneLatch.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals("Concurrent dual-bridge wake-up must coalesce to 1 Main-thread runnable", 1, posted.size)

            posted.removeAt(0).run()
            io.mockk.verify(exactly = 1) { mockDm.startSearchForPairedDevices() }

            // Once drained, another wake-up posts again, and skips when DeviceManager is already searching
            io.mockk.every { mockDm.isSearchingForNewRemoteDevices() } returns true
            PolarStreamingLifecycleCoordinator.requestPairedDeviceSearchWakeUp()
            assertEquals(1, posted.size)
            posted.removeAt(0).run()
            io.mockk.verify(exactly = 1) { mockDm.startSearchForPairedDevices() }
        } finally {
            dmField.set(null, prevDm)
        }
    }
}
