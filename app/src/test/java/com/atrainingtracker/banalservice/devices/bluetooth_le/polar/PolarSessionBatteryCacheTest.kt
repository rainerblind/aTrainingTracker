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

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.atrainingtracker.trainingtracker.testing.Tst
import com.polar.sdk.api.PolarBleApi
import com.polar.sdk.api.errors.PolarBleSdkInternalException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM unit tests for [PolarSessionBatteryCache] and [resolveBatteryLevelFromSdk]
 * (`ATT-10014`, `REQ-CON-066.1`, `REQ-CON-066.2`, `TST-CON-066.1`, `TST-CON-066.2`).
 */
class PolarSessionBatteryCacheTest {

    @Tst("TST-CON-066.1")
    @Test
    fun testBatteryCache_normalizesKeysEnforcesBoundsAndResolvesMonotonicLatest_TST_CON_066_1() {
        val cache = PolarSessionBatteryCache()

        // Boundary 0% and 100% accepted; out-of-range rejected without clobbering
        cache.record(listOf("24:ac:ac:24:82:56\u0000 "), 0)
        assertEquals(0, cache.getLatest(listOf("24:AC:AC:24:82:56")))

        cache.record(listOf("24:AC:AC:24:82:56"), -1)
        cache.record(listOf("24:AC:AC:24:82:56"), 101)
        cache.record(listOf("24:AC:AC:24:82:56"), 255)
        assertEquals("Out-of-range readings must not overwrite valid cached level", 0, cache.getLatest(listOf("24:ac:ac:24:82:56")))

        // Separate pre-alias entries resolve deterministically to newest sequence regardless of query order
        cache.record(listOf("24:AC:AC:24:82:56"), 23)
        cache.record(listOf("24825632"), 85)
        assertEquals(85, cache.getLatest(listOf("24:AC:AC:24:82:56", "24825632")))
        assertEquals(85, cache.getLatest(listOf("24825632", "24:AC:AC:24:82:56")))

        cache.record(listOf("24:ac:ac:24:82:56"), 100)
        assertEquals(100, cache.getLatest(listOf("24825632", "24:AC:AC:24:82:56")))

        // Targeted clear removes normalized target aliases while preserving sibling devices
        cache.record(listOf("CAFE1234"), 90)
        cache.clear(listOf("24:ac:ac:24:82:56\u0000", "24825632"))
        assertNull(cache.getLatest(listOf("24:AC:AC:24:82:56", "24825632")))
        assertEquals(90, cache.getLatest(listOf("cafe1234")))

        cache.clearAll()
        assertNull(cache.getLatest(listOf("CAFE1234")))
    }

    @Tst("TST-CON-066.2")
    @Test
    fun testResolveBatteryLevelFromSdk_queriesCandidatesInPriorityOrderAndGuardsExceptions_TST_CON_066_2() {
        assertNull(resolveBatteryLevelFromSdk(null, listOf("24825632")))

        val api = mockk<PolarBleApi>()
        every { api.getBatteryLevel("PRIMARY_ID") } throws PolarBleSdkInternalException("PSFTP not ready")
        every { api.getBatteryLevel("INVALID_NEG") } returns -1
        every { api.getBatteryLevel("INVALID_HIGH") } returns 101
        every { api.getBatteryLevel("FALLBACK_ID") } returns 67
        every { api.getBatteryLevel("UNREACHED_ID") } returns 50

        val resolved = resolveBatteryLevelFromSdk(
            api,
            listOf("", "PRIMARY_ID", "INVALID_NEG", "INVALID_HIGH", "FALLBACK_ID", "UNREACHED_ID")
        )
        assertEquals(67, resolved)
        verify(exactly = 1) { api.getBatteryLevel("PRIMARY_ID") }
        verify(exactly = 1) { api.getBatteryLevel("FALLBACK_ID") }
        verify(exactly = 0) { api.getBatteryLevel("UNREACHED_ID") }

        val failingApi = mockk<PolarBleApi>()
        every { failingApi.getBatteryLevel(any()) } throws PolarBleSdkInternalException("PSFTP unready")
        assertNull(resolveBatteryLevelFromSdk(failingApi, listOf("24825632")))
    }
}
