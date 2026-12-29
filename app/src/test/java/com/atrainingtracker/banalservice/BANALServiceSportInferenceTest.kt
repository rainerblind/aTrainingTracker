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

package com.atrainingtracker.banalservice

import android.content.Intent
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric unit tests verifying `BANALService` 4-tier `BSportType` precedence,
 * `getAuthoritativeBSportType()` anti-circular isolation, unified `getSportTypeId*`,
 * explicit `WALK`/`OTHER` sovereignty, and `RESET_ACCUMULATORS_INTENT` / `onDestroy()` hygiene
 * (`ATT-8891`, `REQ-FIL-030.3`, `TST-FIL-030.3`).
 */
// Linked test specs: TST-FIL-030
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BANALServiceSportInferenceTest {

    @After
    fun tearDown() {
        BANALService.setServiceInstanceForTesting(null)
        BANALService.setServiceContextForTesting(null)
        BANALService.setSensorManagerForTesting(null)
        setStaticDeviceManager(null)
        unmockkAll()
    }

    @Test
    fun fourTierPrecedence_userAndHardwareAlwaysOverrideKinematicInference() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        val summary = MovingSpeedSummary(5.2, 5.0, 6.4, 60, 120.0)

        try {
            // Tier 4: Initially UNKNOWN
            assertEquals(BSportType.UNKNOWN, service.bSportType)
            assertEquals(BSportType.UNKNOWN, service.authoritativeBSportType)
            assertEquals(SportTypeDatabaseManager.getSportTypeId(BSportType.UNKNOWN), service.sportTypeId)

            // Tier 3: Kinematic BIKE activates when unselected & no external sensors
            service.setInferredSportTelemetry(BSportType.BIKE, summary)
            assertEquals(BSportType.BIKE, service.bSportType)
            assertEquals(BSportType.BIKE, BANALService.getActiveBSportType())
            assertEquals(BSportType.BIKE, binder.bSportType)
            assertEquals(SportTypeDatabaseManager.getSportTypeId(BSportType.BIKE), service.sportTypeId)
            assertEquals(summary, binder.movingSpeedSummary)
            // Anti-circular isolation: authoritative stays UNKNOWN!
            assertEquals(BSportType.UNKNOWN, service.authoritativeBSportType)
            assertEquals(BSportType.UNKNOWN, BANALService.getAuthoritativeActiveBSportType())

            // Tier 2: Paired external hardware sensor (RUN_SPEED) overrides Tier 3 BIKE
            val dmMock = mockk<DeviceManager>(relaxed = true)
            every { dmMock.sportType } returns BSportType.RUN
            setStaticDeviceManager(dmMock)
            assertEquals(BSportType.RUN, service.bSportType)
            assertEquals(BSportType.RUN, service.authoritativeBSportType)
            assertEquals(SportTypeDatabaseManager.getSportTypeId(BSportType.RUN), service.sportTypeId)

            // Tier 1: Explicit user selection OTHER (BSportType.UNKNOWN, sportId=1) overrides Tier 2 & Tier 3!
            binder.setUserSelectedSportTypeId(1L)
            assertEquals(BSportType.UNKNOWN, service.bSportType)
            assertEquals(BSportType.UNKNOWN, service.authoritativeBSportType)
            assertEquals(BSportType.UNKNOWN, binder.userSelectedBSportType)
            assertEquals(1L, service.sportTypeId)
            assertEquals(1L, service.getSportTypeId(6.5))

            // Explicit user selection WALK (sportId=4, BSportType.RUN) also holds Tier 1 precedence
            binder.setUserSelectedSportTypeId(4L)
            assertEquals(BSportType.RUN, service.bSportType)
            assertEquals(4L, service.sportTypeId)
            assertEquals(4L, service.getSportTypeId(6.5))
        } finally {
            setStaticDeviceManager(null)
            controller.destroy()
        }
    }

    @Test
    fun resetAccumulatorsIntent_clearsTier3AndMovingSummaryWhilePreservingUserSelection() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        val summary = MovingSpeedSummary(5.4, 5.1, 6.6, 90, 200.0)

        try {
            // Set user-selected OTHER (sportId=1, BSportType.UNKNOWN) AND inferred BIKE telemetry
            binder.setUserSelectedSportTypeId(1L)
            service.setInferredSportTelemetry(BSportType.BIKE, summary)
            assertNotNull(service.movingSpeedSummary)

            // Simulate RESET_ACCUMULATORS_INTENT broadcast at workout start
            service.mResetAccumulatorsReceiver.onReceive(service, Intent(BANALService.RESET_ACCUMULATORS_INTENT))

            // Tier 3 & moving summary cleared, while explicit user selection OTHER is preserved!
            assertNull(service.movingSpeedSummary)
            assertEquals(BSportType.UNKNOWN, binder.userSelectedBSportType)
            assertEquals(1L, service.sportTypeId)

            // Verify onDestroy() clears both Tier 1 and Tier 3 state
            controller.destroy()
            assertNull(service.userSelectedBSportType)
            assertNull(service.movingSpeedSummary)
            assertEquals(BSportType.UNKNOWN, service.bSportType)
        } catch (t: Throwable) {
            controller.destroy()
            throw t
        }
    }

    // TST-FIL-046.1: Tier-4 mResolvedBSportType precedence, anti-circular isolation, reset & fallback
    @Test
    fun tier4ResolvedBSportType_precedenceIsolationResetAndFallback_tstFil046_1() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        val summary = MovingSpeedSummary(5.2, 5.0, 6.4, 60, 120.0)

        try {
            // 1. Tier 4 RUN activates effectiveBSportType while keeping getBSportType() & authoritative UNKNOWN
            binder.setResolvedBSportType(BSportType.RUN)
            assertEquals(BSportType.RUN, service.effectiveBSportType)
            assertEquals(BSportType.RUN, BANALService.getEffectiveActiveBSportType())
            assertEquals(BSportType.UNKNOWN, service.bSportType)
            assertEquals(BSportType.UNKNOWN, service.authoritativeBSportType)

            // 2. Tier 3 kinematic BIKE overrides Tier 4 RUN immediately
            service.setInferredSportTelemetry(BSportType.BIKE, summary)
            assertEquals(BSportType.BIKE, service.effectiveBSportType)
            assertEquals(BSportType.BIKE, BANALService.getEffectiveActiveBSportType())

            // 3. Clearing Tier 3 restores Tier 4 until reset; Tier 2 hardware overrides Tier 3/4
            service.setInferredSportTelemetry(BSportType.UNKNOWN, null)
            assertEquals(BSportType.RUN, service.effectiveBSportType)
            val dmMock = mockk<DeviceManager>(relaxed = true)
            every { dmMock.sportType } returns BSportType.BIKE
            setStaticDeviceManager(dmMock)
            assertEquals(BSportType.BIKE, service.effectiveBSportType)

            // 4. Tier 1 explicit user OTHER (sportId=1, UNKNOWN) strictly overrides Tier 2..4
            binder.setUserSelectedSportTypeId(1L)
            assertEquals(BSportType.UNKNOWN, service.effectiveBSportType)
            assertEquals(BSportType.UNKNOWN, BANALService.getEffectiveActiveBSportType())

            // 5. RESET_ACCUMULATORS_INTENT clears Tier 4 mResolvedBSportType while preserving Tier 1
            setStaticDeviceManager(null)
            service.mResetAccumulatorsReceiver.onReceive(service, Intent(BANALService.RESET_ACCUMULATORS_INTENT))
            assertEquals(BSportType.UNKNOWN, service.effectiveBSportType)
            assertEquals(1L, service.sportTypeId)
        } finally {
            setStaticDeviceManager(null)
            controller.destroy()
        }

        // 6. Watchpoint 2: activeInstance() == null falls back to cDeviceManager.getSportType() / UNKNOWN
        assertEquals(BSportType.UNKNOWN, BANALService.getEffectiveActiveBSportType())
        val fallbackDm = mockk<DeviceManager>(relaxed = true)
        every { fallbackDm.sportType } returns BSportType.RUN
        setStaticDeviceManager(fallbackDm)
        try {
            assertEquals(BSportType.RUN, BANALService.getEffectiveActiveBSportType())
        } finally {
            setStaticDeviceManager(null)
        }
    }

    // TST-CON-065.3: Connected BLE & ANT+ DeviceType.BIKE_RADAR infer BSportType.BIKE via DeviceManager
    // while preserving Tier-1 user lock (RUN/OTHER) and exposing authoritative CONFLICT with RUN_SPEED.
    @Test
    fun bikeRadarSportInference_bleAndAntInferBike_preservesUserLockAndAuthoritativeConflict_tstCon065_3() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        val realDm = BANALService.getDeviceManager()!!
        val remoteDevicesField = DeviceManager::class.java.getDeclaredField("mMyRemoteDevices")
        remoteDevicesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val remoteDevices = remoteDevicesField.get(realDm) as MutableMap<Long, com.atrainingtracker.banalservice.devices.MyRemoteDevice>

        try {
            remoteDevices.clear()
            assertEquals(BSportType.UNKNOWN, service.bSportType)

            // 1. Receiving BLE Bike Radar -> DeviceManager & BANALService infer BSportType.BIKE
            val bleRadar = mockk<com.atrainingtracker.banalservice.devices.MyRemoteDevice>(relaxed = true)
            every { bleRadar.deviceType } returns com.atrainingtracker.banalservice.devices.DeviceType.BIKE_RADAR
            every { bleRadar.isReceivingData } returns true
            remoteDevices[101L] = bleRadar

            assertEquals(BSportType.BIKE, realDm.sportType)
            assertEquals(BSportType.BIKE, service.bSportType)
            assertEquals(BSportType.BIKE, BANALService.getActiveBSportType())
            assertEquals(BSportType.BIKE, BANALService.getAuthoritativeActiveBSportType())

            // 2. Receiving ANT+ Bike Radar alone also infers BSportType.BIKE
            remoteDevices.clear()
            val antRadar = mockk<com.atrainingtracker.banalservice.devices.MyRemoteDevice>(relaxed = true)
            every { antRadar.deviceType } returns com.atrainingtracker.banalservice.devices.DeviceType.BIKE_RADAR
            every { antRadar.isReceivingData } returns true
            remoteDevices[102L] = antRadar
            assertEquals(BSportType.BIKE, realDm.sportType)
            assertEquals(BSportType.BIKE, service.bSportType)

            // 3. Adding RUN_SPEED produces authoritative CONFLICT (swallowed to UNKNOWN by getBSportType())
            val runSpeed = mockk<com.atrainingtracker.banalservice.devices.MyRemoteDevice>(relaxed = true)
            every { runSpeed.deviceType } returns com.atrainingtracker.banalservice.devices.DeviceType.RUN_SPEED
            every { runSpeed.isReceivingData } returns true
            remoteDevices[103L] = runSpeed

            assertEquals(BSportType.CONFLICT, realDm.sportType)
            assertEquals(BSportType.CONFLICT, service.authoritativeBSportType)
            assertEquals(BSportType.CONFLICT, BANALService.getAuthoritativeActiveBSportType())
            assertEquals(BSportType.UNKNOWN, service.bSportType)

            // 4. Tier-1 explicit user lock (RUN or OTHER) strictly overrides connected Bike Radar
            remoteDevices.remove(103L)
            assertEquals(BSportType.BIKE, service.bSportType)
            binder.setUserSelectedSportTypeId(1L) // OTHER (BSportType.UNKNOWN)
            assertEquals(BSportType.UNKNOWN, service.bSportType)
            assertEquals(BSportType.UNKNOWN, service.authoritativeBSportType)
            assertEquals(true, BANALService.isActiveUserSportLocked())
        } finally {
            remoteDevices.clear()
            controller.destroy()
        }
    }

    @Test
    @Tst("TST-SEN-043.1")
    fun sessionEndResetAndExplicitUnlock_clearsUserSportLockWhilePreservingPreStartAndOther_tstSen043_1() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm

        try {
            // 1. Pre-start RUN selection survives bare RESET_ACCUMULATORS_INTENT (startTracking)
            binder.setUserSelectedSportType(BSportType.RUN)
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.RUN, binder.userSelectedBSportType)
            assertEquals(ActivityType.RUN_SPEED_AND_CADENCE, service.activityType)

            service.mResetAccumulatorsReceiver.onReceive(service, Intent(BANALService.RESET_ACCUMULATORS_INTENT))
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.RUN, binder.userSelectedBSportType)

            // 2. Post-workout/abort RESET_ACCUMULATORS_INTENT with EXTRA_CLEAR_USER_SPORT_SELECTION clears lock & mActivityTypeMax
            val endIntent = Intent(BANALService.RESET_ACCUMULATORS_INTENT)
                .putExtra(BANALService.EXTRA_CLEAR_USER_SPORT_SELECTION, true)
            service.mResetAccumulatorsReceiver.onReceive(service, endIntent)
            assertFalse(binder.isUserSportLocked)
            assertNull(binder.userSelectedBSportType)
            assertEquals(BSportType.UNKNOWN, service.bSportType)
            assertEquals(ActivityType.getDefaultActivityType(), service.mActivityTypeMax)

            // 3. Explicit unlock APIs: clearUserSelectedSportType(), setUserSelectedSportTypeId(<=0), setUserSelectedSportType(null)
            binder.setUserSelectedSportType(BSportType.BIKE)
            assertTrue(binder.isUserSportLocked)
            binder.clearUserSelectedSportType()
            assertFalse(binder.isUserSportLocked)
            assertNull(binder.userSelectedBSportType)

            binder.setUserSelectedSportType(BSportType.RUN)
            assertTrue(binder.isUserSportLocked)
            binder.setUserSelectedSportTypeId(-1L)
            assertFalse(binder.isUserSportLocked)

            binder.setUserSelectedSportType(BSportType.BIKE)
            assertTrue(binder.isUserSportLocked)
            binder.setUserSelectedSportType(null)
            assertFalse(binder.isUserSportLocked)

            // 4. Explicit OTHER (sportId=1 / BSportType.UNKNOWN) remains a locked Tier-1 sport choice (REQ-FIL-046.3)
            binder.setUserSelectedSportType(BSportType.UNKNOWN)
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.UNKNOWN, binder.userSelectedBSportType)

            // 5. Clearing cancels queued async DB sport lookup via monotonic generation fence
            val pendingTasks = mutableListOf<Runnable>()
            service.setDbExecutorForTesting { task -> pendingTasks.add(task) }
            binder.setUserSelectedSportType(BSportType.RUN)
            assertEquals(1, pendingTasks.size)
            service.mResetAccumulatorsReceiver.onReceive(service, endIntent)
            pendingTasks.forEach { it.run() }
            assertFalse(binder.isUserSportLocked)
            assertNull(binder.userSelectedBSportType)
        } finally {
            service.setDbExecutorForTesting(null)
            controller.destroy()
        }
    }

    @Test
    @Tst("TST-TRK-104.4")
    fun explicitDetailedVsBaseOnlySelection_indoorModeAndPostStopReset_tstTrk104_4() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        val sportRepo = com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.getInstance(service)
        val indoorSportId = sportRepo.saveSportType(
            com.atrainingtracker.trainingtracker.repositories.SportTypeSaveRequest(
                id = -1L,
                name = "Indoor Cycling",
                bSportType = BSportType.BIKE,
                minSpeed = 0.0,
                maxSpeed = 20.0,
                stravaName = "VirtualRide",
                tcxName = "Biking",
                gcName = "Ride",
                gcSubSport = "",
                linkedEquipmentIds = emptyList()
            )
        )

        try {
            // 1. Base-only BIKE selection locks BSportType but leaves explicitUserSelectedSportTypeId == -1L
            binder.setUserSelectedSportType(BSportType.BIKE)
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.BIKE, binder.userSelectedBSportType)
            assertEquals(BSportType.BIKE, service.bSportType)
            assertEquals(-1L, binder.explicitUserSelectedSportTypeId)
            assertFalse(service.isIndoorMode)

            // 2. Explicit detailed indoor cycling sport locks explicit ID verbatim & enables indoor mode
            assertTrue("Custom indoor sport must be inserted", indoorSportId > 0L)
            binder.setUserSelectedSportTypeId(indoorSportId)
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.BIKE, binder.userSelectedBSportType)
            assertEquals(indoorSportId, binder.explicitUserSelectedSportTypeId)
            assertEquals(indoorSportId, binder.sportTypeId)
            assertEquals(indoorSportId, binder.getSportTypeId(9.5))
            assertTrue("Indoor detailed sport must enable indoor mode", service.isIndoorMode)

            // 3. Clearing back to base-only BIKE releases explicit detailed lock & turns off indoor mode
            binder.setUserSelectedSportType(BSportType.BIKE)
            assertTrue(binder.isUserSportLocked)
            assertEquals(BSportType.BIKE, binder.userSelectedBSportType)
            assertEquals(-1L, binder.explicitUserSelectedSportTypeId)
            assertFalse("Returning to outdoor base BIKE must disable indoor mode", service.isIndoorMode)

            // 4. Re-select indoor sport then Stop workout -> resets back to Auto and clears indoor mode
            binder.setUserSelectedSportTypeId(indoorSportId)
            assertEquals(indoorSportId, binder.explicitUserSelectedSportTypeId)
            assertTrue(service.isIndoorMode)

            val stopIntent = Intent(BANALService.RESET_ACCUMULATORS_INTENT)
                .putExtra(BANALService.EXTRA_CLEAR_USER_SPORT_SELECTION, true)
            service.mResetAccumulatorsReceiver.onReceive(service, stopIntent)
            assertFalse(binder.isUserSportLocked)
            assertEquals(-1L, binder.explicitUserSelectedSportTypeId)
            assertNull(binder.userSelectedBSportType)
            assertFalse(service.isIndoorMode)
        } finally {
            if (indoorSportId > 0L) sportRepo.deleteSportTypeIfAllowed(indoorSportId)
            controller.destroy()
        }
    }

    private fun setStaticDeviceManager(dm: DeviceManager?) {
        val field = BANALService::class.java.getDeclaredField("cDeviceManager")
        field.isAccessible = true
        field.set(null, dm)
    }
}
