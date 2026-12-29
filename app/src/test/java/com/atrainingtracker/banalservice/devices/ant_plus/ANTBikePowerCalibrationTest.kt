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

package com.atrainingtracker.banalservice.devices.ant_plus

import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.power.AutoZeroState
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterCancellable
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.banalservice.devices.power.PowerMeterTimeoutScheduler
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.AutoZeroStatus
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CalibrationId
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CalibrationMessage
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankLengthSetting
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankLengthStatus
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankParameters
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.IAutoZeroStatusReceiver
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.ICalibrationMessageReceiver
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.ICrankParametersReceiver
import com.dsi.ant.plugins.antplus.pcc.defines.DeviceState
import com.dsi.ant.plugins.antplus.pcc.defines.RequestStatus
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc.IRequestFinishedReceiver
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.EnumSet

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ANTBikePowerCalibrationTest {

    private class FakeTimeoutScheduler : PowerMeterTimeoutScheduler {
        data class Entry(val delayMs: Long, val action: Runnable, var cancelled: Boolean = false)
        val entries = mutableListOf<Entry>()

        override fun schedule(delayMs: Long, action: Runnable): PowerMeterCancellable {
            val e = Entry(delayMs, action)
            entries += e
            return object : PowerMeterCancellable {
                override fun cancel() { e.cancelled = true }
            }
        }

        fun fireLatest() {
            val active = entries.lastOrNull { !it.cancelled } ?: return
            active.action.run()
        }
    }

    private fun newMockPcc(): AntPlusBikePowerPcc {
        val pcc = mockk<AntPlusBikePowerPcc>(relaxed = true)
        every { pcc.requestManualCalibration(any()) } returns true
        every { pcc.requestCrankParameters(any()) } returns true
        every { pcc.requestSetCrankParameters(any(), any(), any()) } returns true
        return pcc
    }

    @Test
    @Tst("TST-CON-084.1")
    fun antDevice_processingRequestKeepsReceivingAndSensorsRegistered_andLinkLossFailsPending() {
        val ctx = RuntimeEnvironment.getApplication()
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        val device = object : ANTBikePowerDevice(ctx, sensorManager, 42L, 12345) {
            fun areSensorsRegisteredForTest(): Boolean = sensorsRegistered()
        }
        val pcc = newMockPcc()
        val calReqSlot = slot<IRequestFinishedReceiver>()
        every { pcc.requestManualCalibration(capture(calReqSlot)) } returns true

        device.setSpecificPcc(pcc)
        device.onDeviceStateChangeHandler(DeviceState.TRACKING)
        device.subscribeSpecificEvents()

        assertTrue(device.isReceivingData())
        assertTrue(device.areSensorsRegisteredForTest())

        // Transition into PROCESSING_REQUEST during outbound calibration
        var receivedError: PowerMeterCalibrationError? = null
        device.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { receivedError = error }
        })
        device.onDeviceStateChangeHandler(DeviceState.PROCESSING_REQUEST)
        assertTrue("PROCESSING_REQUEST must remain receiving", device.isReceivingData())
        assertTrue("Sensors must stay registered during PROCESSING_REQUEST", device.areSensorsRegisteredForTest())
        assertNull(receivedError)

        // Sudden transient link drop to SEARCHING aborts pending request with DISCONNECTED but RETAINS PCC
        device.onDeviceStateChangeHandler(DeviceState.SEARCHING)
        assertFalse(device.isReceivingData())
        assertTrue("Transient SEARCHING must retain bikePowerPcc", device.bikePowerPcc === pcc)
        assertEquals(PowerMeterCalibrationError.DISCONNECTED, receivedError)
        assertFalse(device.getControlSnapshot().isConnected)

        // While SEARCHING, outbound requests fail immediately with NOT_CONNECTED
        var searchingError: PowerMeterCalibrationError? = null
        device.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { searchingError = error }
        })
        assertEquals(PowerMeterCalibrationError.NOT_CONNECTED, searchingError)

        // Recovery to TRACKING restores calibration availability on the same PCC and succeeds on retry
        val calMsgSlot = slot<ICalibrationMessageReceiver>()
        every { pcc.subscribeCalibrationMessageEvent(capture(calMsgSlot)) } returns Unit
        device.onDeviceStateChangeHandler(DeviceState.TRACKING)
        assertTrue(device.isReceivingData())
        assertTrue(device.getControlSnapshot().isConnected)
        assertTrue(device.getControlSnapshot().offsetCompensationSupported)

        var recoveredOffset: Int? = null
        device.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { recoveredOffset = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {}
        })
        verify(exactly = 2) { pcc.requestManualCalibration(any()) }

        // onNewCalibrationFactor() after a SEARCHING -> TRACKING cycle still re-subscribes wheel receivers
        device.onNewCalibrationFactor()
        verify(exactly = 2) { pcc.subscribeCalculatedWheelSpeedEvent(any()) }
        verify(exactly = 2) { pcc.subscribeCalculatedWheelDistanceEvent(any()) }

        // Complete the recovered calibration cleanly via CalibrationMessage
        calMsgSlot.captured.onNewCalibrationMessage(
            0L,
            EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java),
            CalibrationMessage(CalibrationId.GENERAL_CALIBRATION_SUCCESS, 128, null, null)
        )
        assertEquals(128, recoveredOffset)

        // Permanent DEAD state releases access, nulls bikePowerPcc, and aborts any in-flight command
        var deadError: PowerMeterCalibrationError? = null
        device.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { deadError = error }
        })
        device.onDeviceStateChangeHandler(DeviceState.DEAD)
        assertFalse(device.isReceivingData())
        assertNull("Permanent DEAD must clear bikePowerPcc", device.bikePowerPcc)
        assertEquals(PowerMeterCalibrationError.DISCONNECTED, deadError)
    }

    @Test
    @Tst("TST-CON-084.1")
    fun coordinator_twoPhaseCalibrationSuccessFailureAutoZeroAndTimeout() {
        val scheduler = FakeTimeoutScheduler()
        var nowMs = 1_000L
        val coordinator = AntBikePowerCalibrationCoordinator(10L, scheduler, { nowMs })
        val pcc = newMockPcc()

        val calMsgSlot = slot<ICalibrationMessageReceiver>()
        val autoZeroSlot = slot<IAutoZeroStatusReceiver>()
        val crankParamsSlot = slot<ICrankParametersReceiver>()
        val manualFinishSlot = slot<IRequestFinishedReceiver>()

        every { pcc.subscribeCalibrationMessageEvent(capture(calMsgSlot)) } returns Unit
        every { pcc.subscribeAutoZeroStatusEvent(capture(autoZeroSlot)) } returns Unit
        every { pcc.subscribeCrankParametersEvent(capture(crankParamsSlot)) } returns Unit
        every { pcc.requestManualCalibration(capture(manualFinishSlot)) } returns true

        coordinator.attachAndSubscribe(pcc)
        // Re-entry (e.g. from onNewCalibrationFactor) must NOT re-trigger crank probe for same PCC
        coordinator.attachAndSubscribe(pcc)
        verify(exactly = 1) { pcc.requestCrankParameters(any()) }

        // Auto-Zero updates
        autoZeroSlot.captured.onNewAutoZeroStatus(0L, EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java), AutoZeroStatus.ON)
        assertEquals(AutoZeroState.ON, coordinator.getControlSnapshot().autoZeroState)

        // Two-phase calibration: RequestStatus.SUCCESS alone stays Calibrating until CalibrationMessage arrives
        var successOffset: Int? = null
        var failureErr: PowerMeterCalibrationError? = null
        coordinator.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { successOffset = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { failureErr = error }
        })
        assertEquals(PowerMeterOperationState.Calibrating, coordinator.getControlSnapshot().operationState)

        // Single-flight busy guard rejects concurrent command
        var busyErr: PowerMeterCalibrationError? = null
        coordinator.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { busyErr = error }
        })
        assertEquals(PowerMeterCalibrationError.BUSY, busyErr)

        manualFinishSlot.captured.onNewRequestFinished(RequestStatus.SUCCESS)
        assertEquals(PowerMeterOperationState.Calibrating, coordinator.getControlSnapshot().operationState)
        assertNull(successOffset)

        // Phase 2: GENERAL_CALIBRATION_SUCCESS with signed offset -42
        val successMsg = CalibrationMessage(CalibrationId.GENERAL_CALIBRATION_SUCCESS, -42, null, null)
        nowMs = 2_000L
        calMsgSlot.captured.onNewCalibrationMessage(0L, EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java), successMsg)
        assertEquals(-42, successOffset)
        assertNull(failureErr)
        assertEquals(PowerMeterOperationState.CalibrationSuccess(-42, 2_000L), coordinator.getControlSnapshot().operationState)

        // CTF_ZERO_OFFSET support
        var ctfOffset: Int? = null
        coordinator.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { ctfOffset = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {}
        })
        manualFinishSlot.captured.onNewRequestFinished(RequestStatus.SUCCESS)
        val ctfMsg = CalibrationMessage(CalibrationId.CTF_ZERO_OFFSET, null, 615, null)
        calMsgSlot.captured.onNewCalibrationMessage(0L, EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java), ctfMsg)
        assertEquals(615, ctfOffset)

        // GENERAL_CALIBRATION_FAIL
        var failCode: PowerMeterCalibrationError? = null
        coordinator.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { failCode = error }
        })
        val failMsg = CalibrationMessage(CalibrationId.GENERAL_CALIBRATION_FAIL, null, null, null)
        calMsgSlot.captured.onNewCalibrationMessage(0L, EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java), failMsg)
        assertEquals(PowerMeterCalibrationError.OPERATION_FAILED, failCode)

        // 15 s timeout terminates deterministically
        var timeoutErr: PowerMeterCalibrationError? = null
        coordinator.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { timeoutErr = error }
        })
        scheduler.fireLatest()
        assertEquals(PowerMeterCalibrationError.TIMEOUT, timeoutErr)
    }

    @Test
    @Tst("TST-CON-084.1")
    fun coordinator_spiderMeterUnsupportedAndPedalCrankLengthSetDirectCompletion() {
        val scheduler = FakeTimeoutScheduler()
        var capabilityConfirmedCount = 0
        val coordinator = AntBikePowerCalibrationCoordinator(11L, scheduler, { 5_000L }) {
            capabilityConfirmedCount++
        }
        val spiderPcc = newMockPcc()
        val probeFinishSlot = slot<IRequestFinishedReceiver>()
        every { spiderPcc.requestCrankParameters(capture(probeFinishSlot)) } returns true

        coordinator.attachAndSubscribe(spiderPcc)
        // Spider meter (e.g. Team Zwatt Zpider) replies FAIL_NOT_SUPPORTED
        probeFinishSlot.captured.onNewRequestFinished(RequestStatus.FAIL_NOT_SUPPORTED)
        assertEquals(CrankLengthSupport.UNSUPPORTED, coordinator.getControlSnapshot().crankLengthSupport)

        var unsupportedErr: PowerMeterCalibrationError? = null
        coordinator.setCrankLength(172.5, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) {}
            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) { unsupportedErr = error }
        })
        assertEquals(PowerMeterCalibrationError.UNSUPPORTED, unsupportedErr)

        // Connect pedal power meter reporting valid 170.0 mm crank length
        val pedalPcc = newMockPcc()
        val crankParamsSlot = slot<ICrankParametersReceiver>()
        val setFinishSlot = slot<IRequestFinishedReceiver>()
        every { pedalPcc.subscribeCrankParametersEvent(capture(crankParamsSlot)) } returns Unit
        every {
            pedalPcc.requestSetCrankParameters(
                CrankLengthSetting.MANUAL_CRANK_LENGTH,
                BigDecimal.valueOf(172.5),
                capture(setFinishSlot)
            )
        } returns true

        coordinator.attachAndSubscribe(pedalPcc)
        val validParams = mockk<CrankParameters> {
            every { crankLengthStatus } returns CrankLengthStatus.SET_MANUALLY
            every { fullCrankLength } returns BigDecimal.valueOf(170.0)
        }
        crankParamsSlot.captured.onNewCrankParameters(0L, EnumSet.noneOf(com.dsi.ant.plugins.antplus.pcc.defines.EventFlag::class.java), validParams)
        assertEquals(CrankLengthSupport.SUPPORTED, coordinator.getControlSnapshot().crankLengthSupport)
        assertEquals(170.0, coordinator.getControlSnapshot().hardwareCrankLengthMm!!, 1e-6)
        assertEquals(1, capabilityConfirmedCount)

        // requestSetCrankParameters completes directly on RequestStatus.SUCCESS
        var confirmedMm: Double? = null
        coordinator.setCrankLength(172.5, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) { confirmedMm = crankLengthMm }
            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {}
        })
        setFinishSlot.captured.onNewRequestFinished(RequestStatus.SUCCESS)
        assertEquals(172.5, confirmedMm!!, 1e-6)
        assertEquals(172.5, coordinator.getControlSnapshot().hardwareCrankLengthMm!!, 1e-6)

        // ANT+ Bike Power profile max is 236.5 mm (0xFD): 236.5 succeeds; 237.0/237.5 rejected before touching PCC
        every {
            pedalPcc.requestSetCrankParameters(
                CrankLengthSetting.MANUAL_CRANK_LENGTH,
                BigDecimal.valueOf(236.5),
                capture(setFinishSlot)
            )
        } returns true
        var maxAcceptedMm: Double? = null
        coordinator.setCrankLength(236.5, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) { maxAcceptedMm = crankLengthMm }
            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {}
        })
        setFinishSlot.captured.onNewRequestFinished(RequestStatus.SUCCESS)
        assertEquals(236.5, maxAcceptedMm!!, 1e-6)

        var overMaxError: PowerMeterCalibrationError? = null
        coordinator.setCrankLength(237.0, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) {}
            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) { overMaxError = error }
        })
        assertEquals(PowerMeterCalibrationError.INVALID_OPERAND, overMaxError)
        verify(exactly = 0) {
            pedalPcc.requestSetCrankParameters(any(), BigDecimal.valueOf(237.0), any())
        }
    }
}
