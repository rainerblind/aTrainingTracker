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

package com.atrainingtracker.banalservice.devices.power

import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.repositories.PowerMeterCalibrationOutcome
import com.atrainingtracker.trainingtracker.repositories.PowerMeterControlRepository
import com.atrainingtracker.trainingtracker.repositories.PowerMeterCrankLengthOutcome
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerMeterControlBridgeTest {

    private class FakeClient(private val deviceId: Long) : PowerMeterCalibrationClient {
        var listener: PowerMeterSnapshotListener? = null
        var pendingCalCallback: PowerMeterCalibrationCallback? = null
        var pendingCrankCallback: PowerMeterCrankLengthCallback? = null
        var cancelledReason: PowerMeterCalibrationError? = null
        var snapshot = PowerMeterControlSnapshot(
            deviceId = deviceId,
            isConnected = true,
            offsetCompensationSupported = true,
            crankLengthSupport = CrankLengthSupport.SUPPORTED
        )

        override fun getControlSnapshot(): PowerMeterControlSnapshot = snapshot

        override fun setSnapshotListener(listener: PowerMeterSnapshotListener?) {
            this.listener = listener
            listener?.onSnapshotChanged(snapshot)
        }

        override fun requestManualZeroOffset(callback: PowerMeterCalibrationCallback?) {
            pendingCalCallback = callback
        }

        override fun requestCrankLength(callback: PowerMeterCrankLengthCallback?) {
            pendingCrankCallback = callback
        }

        override fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?) {
            pendingCrankCallback = callback
        }

        override fun cancelPendingRequests(reason: PowerMeterCalibrationError) {
            cancelledReason = reason
            val cal = pendingCalCallback
            val crank = pendingCrankCallback
            pendingCalCallback = null
            pendingCrankCallback = null
            cal?.onCalibrationFailure(reason)
            crank?.onCrankLengthFailure(reason)
        }
    }

    @Test
    @Tst("TST-CON-084.3")
    fun bridge_routesByDeviceId_dispatchesOnMain_suppressesCancelled_andClearsOnDestroy() {
        var dispatchCount = 0
        val bridge = PowerMeterControlBridge { r ->
            dispatchCount++
            r.run()
        }
        val client = FakeClient(55L)
        bridge.attachClientLookup { id -> if (id == 55L) client else null }

        // Unknown device returns NOT_CONNECTED
        var unknownErr: PowerMeterCalibrationError? = null
        bridge.requestManualZeroOffset(999L, object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { unknownErr = error }
        })
        assertEquals(PowerMeterCalibrationError.NOT_CONNECTED, unknownErr)
        assertEquals(1, dispatchCount)

        // Cancelled handle drops late callback without leaking or firing
        var lateFired = false
        val handle = bridge.requestManualZeroOffset(55L, object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { lateFired = true }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { lateFired = true }
        })
        handle.cancel()
        client.pendingCalCallback?.onCalibrationSuccess(400)
        assertFalse(lateFired)

        // Active command fails cleanly on clearOnServiceDestroy()
        var destroyErr: PowerMeterCalibrationError? = null
        bridge.requestManualZeroOffset(55L, object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { destroyErr = error }
        })
        bridge.clearOnServiceDestroy()
        assertEquals(PowerMeterCalibrationError.DISCONNECTED, destroyErr)
        assertEquals(PowerMeterCalibrationError.DISCONNECTED, client.cancelledReason)
        assertNull(client.listener)
        assertTrue(bridge.snapshots.value.isEmpty())
    }

    @Test
    @Tst("TST-CON-084.3")
    fun repository_persistsCrankLengthStrictlyOnHardwareSuccess() = runTest {
        val bridge = PowerMeterControlBridge { it.run() }
        val client = FakeClient(77L)
        bridge.attachClientLookup { id -> if (id == 77L) client else null }

        val deviceDataRepo = mockk<DeviceDataRepository>(relaxed = true)
        coEvery { deviceDataRepo.updateCrankLengthMm(77L, 172.5) } returns true

        val repo = PowerMeterControlRepository(deviceDataRepo) { bridge }

        // Hardware failure must NOT persist crank length
        val failClient = object : PowerMeterCalibrationClient by client {
            override fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?) {
                callback?.onCrankLengthFailure(PowerMeterCalibrationError.UNSUPPORTED)
            }
        }
        bridge.registerClient(77L, failClient)
        val failOutcome = repo.applyCrankLength(77L, 172.5)
        assertEquals(PowerMeterCrankLengthOutcome.Failure(PowerMeterCalibrationError.UNSUPPORTED), failOutcome)
        coVerify(exactly = 0) { deviceDataRepo.updateCrankLengthMm(any(), any()) }

        // Hardware success persists 172.5 mm via DeviceDataRepository
        val okClient = object : PowerMeterCalibrationClient by client {
            override fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?) {
                callback?.onCrankLengthSuccess(172.5)
            }
            override fun requestManualZeroOffset(callback: PowerMeterCalibrationCallback?) {
                callback?.onCalibrationSuccess(-15)
            }
        }
        bridge.registerClient(77L, okClient)
        val okOutcome = repo.applyCrankLength(77L, 172.5)
        assertEquals(PowerMeterCrankLengthOutcome.Success(172.5), okOutcome)
        coVerify(exactly = 1) { deviceDataRepo.updateCrankLengthMm(77L, 172.5) }

        val calOutcome = repo.requestManualZeroOffset(77L)
        assertEquals(PowerMeterCalibrationOutcome.Success(-15), calOutcome)
    }
}
