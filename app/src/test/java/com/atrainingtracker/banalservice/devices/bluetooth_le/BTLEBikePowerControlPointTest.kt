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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.Manifest
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.os.Looper
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterCancellable
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterTimeoutScheduler
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BTLEBikePowerControlPointTest {

    private class FakeTimeoutScheduler : PowerMeterTimeoutScheduler {
        val actions = mutableListOf<Pair<Runnable, BooleanArray>>()
        override fun schedule(delayMs: Long, action: Runnable): PowerMeterCancellable {
            val flag = booleanArrayOf(false)
            actions += action to flag
            return object : PowerMeterCancellable {
                override fun cancel() { flag[0] = true }
            }
        }
        fun fireActive() {
            actions.lastOrNull { !it.second[0] }?.first?.run()
        }
    }

    @Test
    @Tst("TST-CON-084.2")
    fun codec_encodesAndDecodesCpsV11PayloadsStrictly() {
        // Feature bits 9, 12, 19
        val pedalFeat = BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x09, 0x12, 0x08, 0x00))
        assertNotNull(pedalFeat)
        assertTrue(pedalFeat!!.offsetCompensationSupported)
        assertTrue(pedalFeat.crankLengthAdjustmentSupported)
        assertTrue(pedalFeat.enhancedOffsetCompensationSupported)

        val spiderFeat = BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x09, 0x02, 0x08, 0x00))!!
        assertTrue(spiderFeat.offsetCompensationSupported)
        assertFalse(spiderFeat.crankLengthAdjustmentSupported)
        assertTrue(spiderFeat.enhancedOffsetCompensationSupported)

        // OpCodes: 0x0C, 0x10 (decimal 16, NEVER 0x16 or 0x08), 0x04 (172.5 mm == 345 == [0x04, 0x59, 0x01]), 0x05
        assertArrayEquals(byteArrayOf(0x0C), BleCyclingPowerControlPointCodec.encodeStartOffsetCompensation())
        assertArrayEquals(byteArrayOf(0x10), BleCyclingPowerControlPointCodec.encodeStartEnhancedOffsetCompensation())
        assertArrayEquals(byteArrayOf(0x05), BleCyclingPowerControlPointCodec.encodeRequestCrankLength())
        assertArrayEquals(byteArrayOf(0x04, 0x59, 0x01), BleCyclingPowerControlPointCodec.encodeSetCrankLength(172.5))
        assertNull(BleCyclingPowerControlPointCodec.encodeSetCrankLength(172.3))
        assertNull(BleCyclingPowerControlPointCodec.encodeSetCrankLength(90.0))

        // Positive & negative signed SINT16 offset + Enhanced 0x10 optional trailing manufacturer bytes (length > 5)
        val posResp = BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x0C, 0x01, 0x00, 0x02))
            as BleControlPointResponse.OffsetCompensationSuccess
        assertEquals(512, posResp.offsetValue)

        val negEnhancedWithMfr = BleCyclingPowerControlPointCodec.decodeResponse(
            byteArrayOf(0x20, 0x10, 0x01, 0x88.toByte(), 0xFF.toByte(), 0xAA.toByte(), 0xBB.toByte())
        ) as BleControlPointResponse.OffsetCompensationSuccess
        assertEquals(-120, negEnhancedWithMfr.offsetValue)

        // CPS v1.1 Enhanced Incorrect Calibration Position: [0x20, 0x10, 0x04, 0x01]
        val posErr = BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x10, 0x04, 0x01))
            as BleControlPointResponse.Failure
        assertEquals(PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION, posErr.error)

        // Defensive non-standard 0x05 mapping
        val nonStdPosErr = BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x0C, 0x05))
            as BleControlPointResponse.Failure
        assertEquals(PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION, nonStdPosErr.error)

        // Standard 0x02 / 0x03 / 0x04 errors
        assertEquals(
            PowerMeterCalibrationError.UNSUPPORTED,
            (BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x04, 0x02)) as BleControlPointResponse.Failure).error
        )
        assertEquals(
            PowerMeterCalibrationError.INVALID_OPERAND,
            (BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x04, 0x03)) as BleControlPointResponse.Failure).error
        )
        assertEquals(
            PowerMeterCalibrationError.OPERATION_FAILED,
            (BleCyclingPowerControlPointCodec.decodeResponse(byteArrayOf(0x20, 0x0C, 0x04)) as BleControlPointResponse.Failure).error
        )

        // BikePowerSensorsHelper bit mapping for Bits 9, 12, 19
        val flags = BTLEBikePowerDevice.btFeature2BikePowerSensorFlags(pedalFeat.rawBitmask)
        assertTrue(BikePowerSensorsHelper.isOffsetCompensationSupported(flags))
        assertTrue(BikePowerSensorsHelper.isCrankLengthAdjustmentSupported(flags))
        assertTrue(BikePowerSensorsHelper.isEnhancedOffsetCompensationSupported(flags))
    }

    @Test
    @Tst("TST-CON-084.2")
    fun controller_enhancedFallbackTo0x0C_crankLength_timeout_andCccdFailure() {
        val written = mutableListOf<Pair<Long, ByteArray>>()
        val scheduler = FakeTimeoutScheduler()
        val controller = BleCyclingPowerControlPointController(
            deviceId = 7L,
            writeCommand = { id, payload -> written += id to payload },
            timeoutScheduler = scheduler,
            clockMs = { 10_000L }
        )

        // CCCD failure immediately rejects calibration without waiting 15 s
        controller.onServiceConfigured(hasControlPoint = true, enablingCccd = true)
        controller.onCccdWriteResult(false)
        var cccdFailErr: PowerMeterCalibrationError? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { cccdFailErr = error }
        })
        assertEquals(PowerMeterCalibrationError.OPERATION_FAILED, cccdFailErr)

        // Reconnect with CCCD success + pedal features (Bits 9, 12, 19)
        controller.onServiceConfigured(hasControlPoint = true, enablingCccd = true)
        controller.onCccdWriteResult(true)
        controller.onFeaturesRead(BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x09, 0x12, 0x08, 0x00))!!)

        // Auto-probe sent 0x05; reply 172.5 mm
        assertArrayEquals(byteArrayOf(0x05), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x05, 0x01, 0x59, 0x01))
        assertEquals(CrankLengthSupport.SUPPORTED, controller.getSnapshot().crankLengthSupport)
        assertEquals(172.5, controller.getSnapshot().hardwareCrankLengthMm!!, 1e-6)

        // Enhanced 0x10 -> sensor replies 0x02 Not Supported -> automatic fallback to 0x0C (never 0x08 or 0x16)
        var offsetResult: Int? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { offsetResult = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {}
        })
        assertArrayEquals(byteArrayOf(0x10), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x10, 0x02))
        assertArrayEquals(byteArrayOf(0x0C), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x0C, 0x01, 0x2C, 0x01)) // +300
        assertEquals(300, offsetResult)
        assertTrue(written.none { it.second[0] == 0x08.toByte() || it.second[0] == 0x16.toByte() })

        // Set crank length 175.0 mm -> [0x04, 0x5E, 0x01]
        var appliedMm: Double? = null
        controller.setCrankLength(175.0, object : PowerMeterCrankLengthCallback {
            override fun onCrankLengthSuccess(crankLengthMm: Double) { appliedMm = crankLengthMm }
            override fun onCrankLengthFailure(error: PowerMeterCalibrationError) {}
        })
        assertArrayEquals(byteArrayOf(0x04, 0x5E, 0x01), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x04, 0x01))
        assertEquals(175.0, appliedMm!!, 1e-6)

        // 15 s timeout terminates cleanly
        var timeoutErr: PowerMeterCalibrationError? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { timeoutErr = error }
        })
        scheduler.fireActive()
        assertEquals(PowerMeterCalibrationError.TIMEOUT, timeoutErr)

        // Disconnect aborts in-flight command cleanly
        var disconnectErr: PowerMeterCalibrationError? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { disconnectErr = error }
        })
        controller.onDisconnected()
        assertEquals(PowerMeterCalibrationError.DISCONNECTED, disconnectErr)
    }

    @Test
    @Tst("TST-CON-084.2")
    fun controller_capsNullAndUnsupportedFeatures_neverOptimisticallyEnableOffsetCalibration() {
        val written = mutableListOf<Pair<Long, ByteArray>>()
        val controller = BleCyclingPowerControlPointController(
            deviceId = 8L,
            writeCommand = { id, payload -> written += id to payload },
            timeoutScheduler = FakeTimeoutScheduler(),
            clockMs = { 20_000L }
        )

        // Before 0x2A65 read (caps == null), neither service config nor CCCD readiness enables calibration.
        controller.onServiceConfigured(hasControlPoint = true, enablingCccd = true)
        assertFalse(controller.getSnapshot().offsetCompensationSupported)

        controller.onCccdWriteResult(true)
        assertFalse(controller.getSnapshot().offsetCompensationSupported)

        var nullCapsErr: PowerMeterCalibrationError? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { nullCapsErr = error }
        })
        assertEquals(PowerMeterCalibrationError.UNSUPPORTED, nullCapsErr)
        assertTrue(written.isEmpty())

        // ZW73-59847-like 0x2A65 flags: Power Balance (Bit 0) + Crank Rev (Bit 3), NO Bit 9 / NO Bit 19.
        val unsupportedCaps = BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x09, 0x00, 0x00, 0x00))!!
        controller.onFeaturesRead(unsupportedCaps)
        assertFalse(controller.getSnapshot().offsetCompensationSupported)
        assertEquals(CrankLengthSupport.UNSUPPORTED, controller.getSnapshot().crankLengthSupport)

        var unsupportedErr: PowerMeterCalibrationError? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { unsupportedErr = error }
        })
        assertEquals(PowerMeterCalibrationError.UNSUPPORTED, unsupportedErr)
        assertTrue(written.isEmpty())

        // Compliant BLE with Bit 9 (OFFSET_COMPENSATION) enables 0x0C calibration.
        val bit9Caps = BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x00, 0x02, 0x00, 0x00))!!
        controller.onFeaturesRead(bit9Caps)
        assertTrue(controller.getSnapshot().offsetCompensationSupported)

        var bit9Offset: Int? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { bit9Offset = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {}
        })
        assertArrayEquals(byteArrayOf(0x0C), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x0C, 0x01, 0x0A, 0x00))
        assertEquals(10, bit9Offset)

        // Compliant BLE with Bit 19 (ENHANCED_OFFSET_COMPENSATION) only enables 0x10 calibration.
        val bit19Caps = BleCyclingPowerControlPointCodec.decodeFeatureFlags(byteArrayOf(0x00, 0x00, 0x08, 0x00))!!
        controller.onFeaturesRead(bit19Caps)
        assertTrue(controller.getSnapshot().offsetCompensationSupported)

        var bit19Offset: Int? = null
        controller.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) { bit19Offset = offsetValue }
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) {}
        })
        assertArrayEquals(byteArrayOf(0x10), written.last().second)
        controller.onIndicationReceived(byteArrayOf(0x20, 0x10, 0x01, 0xF6.toByte(), 0xFF.toByte()))
        assertEquals(-10, bit19Offset)
    }

    @Test
    @Tst("TST-CON-084.2")
    fun btleDevice_syncWriteFailureFailsImmediatelyWithout15sHang_andCccdEnablesIndications() {
        val ctx = RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val sensorManager = mockk<MySensorManager>(relaxed = true)
        val device = BTLEBikePowerDevice(ctx, sensorManager, 99L, "AA:BB:CC:DD:EE:01")

        val gatt = mockk<BluetoothGatt>(relaxed = true)
        val service = mockk<BluetoothGattService>(relaxed = true)
        val measChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val featChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val cpChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val cpCccd = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) } returns service
        every { service.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)) } returns measChar
        every { service.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE) } returns featChar
        every { service.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT) } returns cpChar
        every { measChar.uuid } returns BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER)
        every { featChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE
        every { cpChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT
        every { cpChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns cpCccd
        every { cpCccd.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG
        every { cpCccd.characteristic } returns cpChar
        every { gatt.setCharacteristicNotification(any(), true) } returns true
        every { gatt.writeDescriptor(cpCccd) } returns true
        every { gatt.writeCharacteristic(cpChar) } returns false // Synchronous write failure!

        device.setBluetoothGattForTesting(gatt)
        device.configureServices(gatt)
        shadowOf(Looper.getMainLooper()).idle()

        // Complete 0x2A66 CCCD enablement (Binder-thread style callback dispatched onto mHandler)
        device.onDescriptorWriteCompleted(gatt, cpCccd, BluetoothGatt.GATT_SUCCESS)
        shadowOf(Looper.getMainLooper()).idle()

        // Before 0x2A65 confirms Bit 9 or Bit 19, calibration must NOT be optimistically enabled (ATT-10992).
        assertFalse(device.getControlSnapshot().offsetCompensationSupported)

        // Deliver 0x2A65 Feature flags confirming Bit 9 (OFFSET_COMPENSATION)
        every { featChar.value } returns byteArrayOf(0x00, 0x02, 0x00, 0x00)
        device.onOtherCharacteristicUpdate(gatt, featChar)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(device.getControlSnapshot().offsetCompensationSupported)

        // Drain initial queued read/descriptor ops
        while (device.isGattOperationPendingForTesting) {
            device.onGattOperationCompleted()
            shadowOf(Looper.getMainLooper()).idle()
        }

        // Now request calibration: gatt.writeCharacteristic() returns false synchronously -> must fail immediately!
        var immediateFail: PowerMeterCalibrationError? = null
        device.requestManualZeroOffset(object : PowerMeterCalibrationCallback {
            override fun onCalibrationSuccess(offsetValue: Int?) {}
            override fun onCalibrationFailure(error: PowerMeterCalibrationError) { immediateFail = error }
        })
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PowerMeterCalibrationError.OPERATION_FAILED, immediateFail)
        verify(exactly = 1) { gatt.writeCharacteristic(cpChar) }
        device.shutDown()
    }
}
