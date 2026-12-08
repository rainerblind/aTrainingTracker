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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.BroadcastReceiver
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.AttFusedDevice
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Robolectric verification for `REQ-STB-045.2` (`TST-STB-045.2`, `ATT-10141`):
 * confirms all 6 internal [BroadcastReceiver]s registered during [BANALServiceRepository]
 * initialization are tracked and idempotently unregistered on [BANALServiceRepository.resetForTesting].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BANALServiceRepositoryReceiverCleanupRobolectricTest {

    private val expectedActions = setOf(
        TrainingApplication.TRACKING_STATE_CHANGED,
        BANALService.LAP_SUMMARY,
        AttFusedDevice.ALTITUDE_CORRECTION_INTENT,
        BANALService.RESET_ACCUMULATORS_INTENT,
        BANALService.CALIBRATION_FACTOR_CHANGED,
        BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT
    )

    @Before
    fun setUp() {
        BANALServiceRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        BANALServiceRepository.resetForTesting(null)
    }

    @Suppress("UNCHECKED_CAST")
    private fun trackedReceivers(repo: BANALServiceRepository): List<BroadcastReceiver> {
        val field = BANALServiceRepository::class.java.getDeclaredField("registeredReceivers")
        field.isAccessible = true
        return (field.get(repo) as List<BroadcastReceiver>).toList()
    }

    @Test
    @Tst("TST-STB-045.2")
    fun resetForTesting_unregistersAllSixBroadcastReceiversIdempotently() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)

        val repo = BANALServiceRepository.getInstance(app)
        val tracked = trackedReceivers(repo)
        assertEquals("init must register and track all 6 BroadcastReceivers", 6, tracked.size)

        val registeredWrappers = shadowApp.registeredReceivers.filter { wrapper ->
            tracked.any { it === wrapper.broadcastReceiver }
        }
        assertEquals("ShadowApplication must hold all 6 registered receivers", 6, registeredWrappers.size)

        val registeredActions = registeredWrappers.flatMap { wrapper ->
            (0 until wrapper.intentFilter.countActions()).map { wrapper.intentFilter.getAction(it) }
        }.toSet()
        assertEquals("All 6 expected repository broadcast actions must be registered", expectedActions, registeredActions)

        // Teardown via resetForTesting(null) must unregister every single tracked receiver cleanly
        BANALServiceRepository.resetForTesting(null)

        val remainingWrappers = shadowApp.registeredReceivers.filter { wrapper ->
            tracked.any { it === wrapper.broadcastReceiver }
        }
        assertTrue(
            "All 6 receivers must be unregistered after resetForTesting(null), remaining=${remainingWrappers.size}",
            remainingWrappers.isEmpty()
        )
        assertTrue("trackedReceivers list must be drained after reset", trackedReceivers(repo).isEmpty())

        // Second call must remain completely idempotent with zero exceptions
        repo.unregisterAllReceivers()
        BANALServiceRepository.resetForTesting(null)
    }
}
