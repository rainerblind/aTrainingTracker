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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.tracker

import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying minimal single-type (`location`) Foreground Service type derivation in
 * TrackerService across Android API levels (REQ-TRK-015, REQ-TRK-022, TST-TRK-014.2, ATT-10168).
 */
class TrackerServiceFGSTypeTest {

    private class TestableTrackerService : TrackerService() {
        var fgLocationGranted = true
        var testSdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        override fun getBuildVersionSdkInt(): Int = testSdkInt
        override fun hasLocationPermission(): Boolean = fgLocationGranted

        public override fun determineForegroundServiceType(): Int = super.determineForegroundServiceType()
    }

    private lateinit var service: TestableTrackerService

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        service = TestableTrackerService()
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Tst("TST-TRK-014.2")
    @Test
    fun testDetermineForegroundServiceType_returnsLocationOnlyAcrossApiLevels() {
        for (api in listOf(
            Build.VERSION_CODES.O,
            Build.VERSION_CODES.TIRAMISU,
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            37
        )) {
            service.testSdkInt = api
            val fgsType = service.determineForegroundServiceType()
            assertEquals("API $api must return strictly FOREGROUND_SERVICE_TYPE_LOCATION", ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, fgsType)
            assertTrue(fgsType and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0)
            assertFalse(fgsType and ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH != 0)
            assertFalse(fgsType and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE != 0)
        }
    }

    @Tst("TST-TRK-014.2")
    @Test
    fun testTrackerService_deadHasHealthPermissionHelperRemoved() {
        val hasHealthMethod = TrackerService::class.java.declaredMethods.any { it.name == "hasHealthPermission" }
        assertFalse("Unreachable TrackerService.hasHealthPermission() must be removed (REQ-TRK-022.3)", hasHealthMethod)
    }
}
