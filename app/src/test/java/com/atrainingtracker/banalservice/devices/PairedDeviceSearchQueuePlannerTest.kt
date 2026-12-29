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

import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque

/**
 * Pure-JVM unit tests for [PairedDeviceSearchQueuePlanner] (`REQ-CON-076.2`, `.3`, `.4`, `TST-CON-077.3`).
 */
class PairedDeviceSearchQueuePlannerTest {

    private fun mockRemote(
        id: Long,
        type: DeviceType,
        receiving: Boolean = false,
        connectedInSession: Boolean = false
    ): MyRemoteDevice = mockk<MyRemoteDevice>(relaxed = true).apply {
        every { deviceId } returns id
        every { deviceType } returns type
        every { isReceivingData } returns receiving
        every { hasConnectedInSession() } returns connectedInSession
    }

    @Test
    @Tst("TST-CON-077.3")
    fun planSearchQueue_activeReadyScoped_evictsNeverConnectedClampsCurrentAndSeedsMatchingCurrent_tstCon077_3() {
        val bikeCur = mockRemote(1L, DeviceType.BIKE_SPEED)
        val bikePower = mockRemote(2L, DeviceType.BIKE_POWER)
        val bikeConnected = mockRemote(3L, DeviceType.BIKE_RADAR, receiving = true, connectedInSession = true)
        val hrm = mockRemote(4L, DeviceType.HRM)

        val remoteMap = linkedMapOf(1L to bikeCur, 2L to bikePower, 3L to bikeConnected, 4L to hrm)
        val queue = ArrayDeque<MyRemoteDevice>().apply { addLast(bikePower); addLast(hrm) }
        val tries = linkedMapOf(bikeCur to 3, bikePower to 3, hrm to 1)

        val plan = PairedDeviceSearchQueuePlanner.planSearchQueue(
            currentlySearching = bikeCur,
            activeSearchDeviceTypeFilter = null,
            existingRemoteDevices = remoteMap.values.toList(),
            remoteDevices = remoteMap,
            searchQueue = queue,
            deviceTries = tries,
            filterDeviceType = DeviceType.HRM,
            isWorkoutActive = false,
            freeTierQuotaRestricted = false,
            maxFreeExternalDevices = 1,
            defaultSearchTries = 3
        )

        assertFalse(plan.shouldStartNewCycle)
        assertTrue(plan.shouldRefreshBleSession)
        assertEquals(DeviceType.HRM, plan.nextActiveFilter)
        assertEquals(listOf(hrm), queue.toList())
        assertEquals(1, tries[bikeCur])
        assertEquals(3, tries[hrm])
        assertEquals(listOf(bikePower), plan.devicesToShutDown)
        assertFalse("Never-connected evicted bike power must be removed from remoteDevices", remoteMap.containsKey(2L))
        assertTrue("Actively receiving bike radar must remain untouched", remoteMap.containsKey(3L))
        assertTrue("In-flight currentlySearching must NOT be in devicesToShutDown", !plan.devicesToShutDown.contains(bikeCur))
        assertEquals(listOf(bikeCur, hrm), plan.bleSessionDevices)

        // Race check: currentlySearching already matches HRM with null tries (registerCreatedRemoteDevice race)
        val raceTries = HashMap<MyRemoteDevice, Int>()
        val racePlan = PairedDeviceSearchQueuePlanner.planSearchQueue(
            currentlySearching = hrm,
            activeSearchDeviceTypeFilter = null,
            existingRemoteDevices = listOf(hrm),
            remoteDevices = linkedMapOf(4L to hrm),
            searchQueue = ArrayDeque(),
            deviceTries = raceTries,
            filterDeviceType = DeviceType.HRM,
            isWorkoutActive = false,
            freeTierQuotaRestricted = false,
            maxFreeExternalDevices = 1,
            defaultSearchTries = 3
        )
        assertEquals("Matching currentlySearching tries must be seeded to defaultSearchTries", 3, raceTries[hrm])
        assertEquals(DeviceType.HRM, racePlan.nextActiveFilter)
    }

    @Test
    @Tst("TST-CON-077.3")
    fun planSearchQueue_activeWorkoutPromotesWithoutEvictionAndScopedToUnscopedWidens_tstCon077_3() {
        val bikeCur = mockRemote(10L, DeviceType.BIKE_SPEED)
        val bikePower = mockRemote(11L, DeviceType.BIKE_POWER)
        val hrm = mockRemote(12L, DeviceType.HRM)

        val remoteMap = linkedMapOf(10L to bikeCur, 11L to bikePower, 12L to hrm)
        val queue = ArrayDeque<MyRemoteDevice>().apply { addLast(bikePower); addLast(hrm) }
        val tries = linkedMapOf(bikeCur to 3, bikePower to 3, hrm to 2)

        // 1. Active TRACKING/PAUSED workout: promote HRM to head without evicting bikePower or clamping bikeCur
        val workoutPlan = PairedDeviceSearchQueuePlanner.planSearchQueue(
            currentlySearching = bikeCur,
            activeSearchDeviceTypeFilter = null,
            existingRemoteDevices = remoteMap.values.toList(),
            remoteDevices = remoteMap,
            searchQueue = queue,
            deviceTries = tries,
            filterDeviceType = DeviceType.HRM,
            isWorkoutActive = true,
            freeTierQuotaRestricted = false,
            maxFreeExternalDevices = 1,
            defaultSearchTries = 3
        )
        assertEquals(listOf(hrm, bikePower), queue.toList())
        assertEquals(3, tries[bikeCur])
        assertEquals(3, tries[hrm])
        assertTrue(workoutPlan.devicesToShutDown.isEmpty())
        assertNull("Workout queue remains unscoped", workoutPlan.nextActiveFilter)

        // 2. Active scoped (HRM) -> unscoped widening: keep hrm2 ahead of newly added bike sensors & clear filter
        val hrm2 = mockRemote(13L, DeviceType.HRM)
        val widenQueue = ArrayDeque<MyRemoteDevice>().apply { addFirst(bikePower); addLast(hrm2) }
        val widenTries = HashMap<MyRemoteDevice, Int>()
        val widenPlan = PairedDeviceSearchQueuePlanner.planSearchQueue(
            currentlySearching = hrm,
            activeSearchDeviceTypeFilter = DeviceType.HRM,
            existingRemoteDevices = listOf(hrm, hrm2, bikeCur, bikePower),
            remoteDevices = linkedMapOf(12L to hrm, 13L to hrm2, 10L to bikeCur, 11L to bikePower),
            searchQueue = widenQueue,
            deviceTries = widenTries,
            filterDeviceType = null,
            isWorkoutActive = false,
            freeTierQuotaRestricted = false,
            maxFreeExternalDevices = 1,
            defaultSearchTries = 3
        )
        assertFalse(widenPlan.shouldStartNewCycle)
        assertTrue(widenPlan.shouldRefreshBleSession)
        assertNull("Widening must clear activeSearchDeviceTypeFilter", widenPlan.nextActiveFilter)
        assertSame("Matching HRM must remain ahead of widened non-HRM sensors", hrm2, widenQueue.peekFirst())
        assertTrue(widenQueue.contains(bikePower))
        assertTrue(widenQueue.contains(bikeCur))
        assertEquals(3, widenTries[hrm])
        assertEquals(3, widenTries[bikePower])
        assertEquals(listOf(hrm, hrm2, bikePower, bikeCur), widenPlan.bleSessionDevices)

        // 3. Active unscoped -> unscoped: no-op
        val noopPlan = PairedDeviceSearchQueuePlanner.planSearchQueue(
            currentlySearching = hrm,
            activeSearchDeviceTypeFilter = null,
            existingRemoteDevices = listOf(hrm),
            remoteDevices = linkedMapOf(12L to hrm),
            searchQueue = ArrayDeque(),
            deviceTries = HashMap(),
            filterDeviceType = null,
            isWorkoutActive = false,
            freeTierQuotaRestricted = false,
            maxFreeExternalDevices = 1,
            defaultSearchTries = 3
        )
        assertFalse(noopPlan.shouldStartNewCycle)
        assertFalse(noopPlan.shouldRefreshBleSession)
        assertTrue(noopPlan.bleSessionDevices.isEmpty())
    }
}
