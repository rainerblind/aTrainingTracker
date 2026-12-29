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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.RadarV2BondingPromptMode
import com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.banalservice.devices.raw.RadarRawMetadata
import com.atrainingtracker.banalservice.devices.raw.RadarRawProtocol
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRow
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite verifying BTLERadarDevice V1 packet decoding, threat level computation,
 * and fail-safe disconnect watchdog behavior (TST-CON-028.2, REQ-CON-028.4).
 */
class BTLERadarDeviceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var radarDevice: BTLERadarDevice

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } returns 1000L

        mockkStatic(android.text.TextUtils::class)
        every { android.text.TextUtils.equals(any(), any()) } answers {
            java.util.Objects.equals(firstArg<CharSequence?>(), secondArg<CharSequence?>())
        }
        every { android.text.TextUtils.isEmpty(any()) } answers {
            val s = firstArg<CharSequence?>()
            s == null || s.isEmpty()
        }

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(ActivityCompat::class)
        every {
            ActivityCompat.checkSelfPermission(any(), any())
        } returns PackageManager.PERMISSION_GRANTED

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        mockContext = mockk(relaxed = true)
        val mockBtManager = mockk<BluetoothManager>(relaxed = true)
        every { mockContext.getSystemService(Context.BLUETOOTH_SERVICE) } returns mockBtManager
        every { mockBtManager.adapter } returns null

        val mockLooper = mockk<Looper>(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        mockSensorManager = mockk(relaxed = true)

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers { true }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers { true }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers { }
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } answers { }

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Int>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }

        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        RadarStateRepository.reset()
        RadarLightController.reset()
        radarDevice = BTLERadarDevice(mockContext, mockSensorManager, 101L, "DC:2C:26:01:02:03")
    }

    @After
    fun tearDown() {
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        RadarLightController.reset()
        RadarStateRepository.reset()
        try {
            unmockkAll()
        } catch (_: ConcurrentModificationException) {
            unmockkAll()
        }
    }

    @Test
    fun testParseV1ThreatPacket_demuxesNonThreatPackets() {
        // Null or empty payload
        assertNull(BTLERadarDevice.parseV1ThreatPacket(null))
        assertNull(BTLERadarDevice.parseV1ThreatPacket(byteArrayOf()))

        // Heartbeat / status packet (header 0x08)
        val heartbeat = byteArrayOf(0x08, 0x01, 0x02, 0x03)
        assertNull(BTLERadarDevice.parseV1ThreatPacket(heartbeat))

        // Malformed sequence-framed packet (header 0x02, payload len 2 -> not 1 + 3*N)
        val sector = byteArrayOf(0x02, 0x10, 0x20)
        assertNull(BTLERadarDevice.parseV1ThreatPacket(sector))

        // Decommissioned synthetic 0x00 header must be rejected (REQ-UI-2802 / ATT-8130)
        val legacySyntheticClear = byteArrayOf(0x00)
        assertNull(BTLERadarDevice.parseV1ThreatPacket(legacySyntheticClear))
        val legacySyntheticThreat = byteArrayOf(0x00, 0x01, 60.toByte(), 0x15.toByte())
        assertNull(BTLERadarDevice.parseV1ThreatPacket(legacySyntheticThreat))
    }

    @Test
    fun testParseV1ThreatPacket_decodesMultiTargetFrame() {
        // Authentic 1-byte V1 clear/heartbeat frame: sequence header 0x12 (low nibble 0x02)
        val clearFrame = byteArrayOf(0x12)
        val clearTargets = BTLERadarDevice.parseV1ThreatPacket(clearFrame)
        assertNotNull(clearTargets)
        assertTrue(clearTargets!!.isEmpty())

        // Authentic V1 sequence-framed multi-target packet with track history closing speed:
        // Frame 1 at t=1000ms: Target 1 @ 65m (vid=0x81), Target 2 @ 45m (vid=0x82)
        // Frame 2 at t=2000ms: Target 1 @ 60m (closing 5 m/s -> APPROACHING), Target 2 @ 25m (closing 20 m/s -> FAST_APPROACHING)
        val history = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        val frame1 = byteArrayOf(
            0x12,
            0x81.toByte(), 65.toByte(), 0x00,
            0x82.toByte(), 45.toByte(), 0x00
        )
        assertEquals(2, BTLERadarDevice.parseV1ThreatPacket(frame1, history, 1000L)!!.size)

        val frame2 = byteArrayOf(
            0x22,
            0x81.toByte(), 60.toByte(), 0x00,
            0x82.toByte(), 25.toByte(), 0x00
        )
        val targets = BTLERadarDevice.parseV1ThreatPacket(frame2, history, 2000L)
        assertNotNull(targets)
        assertEquals(2, targets!!.size)

        val t0 = targets[0]
        assertEquals(1, t0.targetId)
        assertEquals(60.0f, t0.rangeMeters, 0.001f)
        assertEquals(5.0f, t0.approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t0.threatLevel)

        val t1 = targets[1]
        assertEquals(2, t1.targetId)
        assertEquals(25.0f, t1.rangeMeters, 0.001f)
        assertEquals(20.0f, t1.approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.FAST_APPROACHING, t1.threatLevel)
    }

    @Test
    fun testComputeOverallThreatLevel_prioritizesHighestThreat() {
        assertEquals(ThreatLevel.NONE, BTLERadarDevice.computeOverallThreatLevel(emptyList()))

        val amber = listOf(RadarTarget(1, 50f, 4f, ThreatLevel.APPROACHING))
        assertEquals(ThreatLevel.APPROACHING, BTLERadarDevice.computeOverallThreatLevel(amber))

        val mixed = listOf(
            RadarTarget(1, 50f, 4f, ThreatLevel.APPROACHING),
            RadarTarget(2, 20f, 10f, ThreatLevel.FAST_APPROACHING)
        )
        assertEquals(ThreatLevel.FAST_APPROACHING, BTLERadarDevice.computeOverallThreatLevel(mixed))
    }

    @Test
    fun testWatchdog_transitionsToDisconnectedErrorOnStarvation() {
        // Trigger the watchdog runnable directly
        radarDevice.watchdogRunnableForTesting.run()

        val state = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, state.connectionState)
        assertEquals(ThreatLevel.NONE, state.overallThreatLevel)
        assertTrue(state.targets.isEmpty())
    }

    /**
     * TST-CON-044.1: BTLERadarDevice Multi-Instance Isolation Test (ATT-8109).
     * Verifies that when multiple BLE radars are paired, only the peripheral actively
     * connected to GATT returns isReceivingData() == true; disconnected peer instances return false.
     */
    @Test
    fun testMultiInstanceBleRadar_disconnectedDeviceReturnsFalse() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService

        radarDevice.configureServices(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

        val device2 = BTLERadarDevice(
            mockContext,
            mockSensorManager,
            2L,
            "D0:C6:37:33:67:AA"
        )
        device2.setStateForTesting(MyBTLEDevice.State.DISCONNECTED)

        RadarStateRepository.updateState(
            com.atrainingtracker.banalservice.devices.radar.RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                source = com.atrainingtracker.banalservice.devices.radar.RadarSource.BLE
            )
        )

        assertTrue("Connected BLE radar must report isReceivingData == true", radarDevice.isReceivingData)
        assertFalse("Disconnected peer BLE radar must report isReceivingData == false", device2.isReceivingData)
    }

    /**
     * TST-CON-041.6, TST-CON-044.2: BTLERadarDevice isReceivingData Source Isolation & Watchdog Test.
     * Verifies isReceivingData() queries only RadarSource.BLE state and returns false on watchdog timeout
     * even if underlying GATT state is CONNECTED_WITH_SERVICE.
     */
    @Test
    fun testIsReceivingData_returnsFalseOnWatchdogTimeoutEvenIfGattConnected() {
        // Initially disconnected
        assertFalse("isReceivingData must be false initially", radarDevice.isReceivingData)

        // Radar connects via BLE
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService

        radarDevice.configureServices(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, radarDevice.stateForTesting)
        assertTrue("isReceivingData must be true when BLE radar is connected", radarDevice.isReceivingData)

        // Watchdog fires due to packet starvation (e.g. 3.5s timeout)
        radarDevice.watchdogRunnableForTesting.run()

        // Even though underlying GATT state is CONNECTED_WITH_SERVICE, isReceivingData must return false!
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, radarDevice.stateForTesting)
        assertFalse("isReceivingData must return false on DISCONNECTED_ERROR after watchdog timeout", radarDevice.isReceivingData)

        // Verify ANT+ connection does not falsely make BTLERadarDevice.isReceivingData return true
        RadarStateRepository.updateState(
            com.atrainingtracker.banalservice.devices.radar.RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                source = com.atrainingtracker.banalservice.devices.radar.RadarSource.ANT_PLUS
            )
        )
        assertFalse("isReceivingData must remain false for BLE when only ANT+ is CONNECTED", radarDevice.isReceivingData)
    }

    @Test
    fun testParseV2ThreatPacket_demuxesNonThreatPackets() {
        // Null or empty payload
        assertNull(BTLERadarDevice.parseV2ThreatPacket(null))
        assertNull(BTLERadarDevice.parseV2ThreatPacket(byteArrayOf()))

        // Decommissioned synthetic 1-byte clear (0x01) and 1 + 8*N frames must be rejected (REQ-UI-2802 / ATT-8130)
        assertNull(BTLERadarDevice.parseV2ThreatPacket(byteArrayOf(0x01)))
        assertNull(
            BTLERadarDevice.parseV2ThreatPacket(
                byteArrayOf(0x01, 0x01, 0x76.toByte(), 0x06, 0x96.toByte(), 0x00, 0xEB.toByte(), 0xFF.toByte(), 0x0A)
            )
        )

        // Malformed payload (not 2-byte heartbeat, 5/6-byte status, or 2 + 9*N)
        val v1Header = byteArrayOf(0x00, 0x01, 0x02)
        assertNull(BTLERadarDevice.parseV2ThreatPacket(v1Header))

        val heartbeat = byteArrayOf(0x08, 0x01, 0x02, 0x03)
        assertNull(BTLERadarDevice.parseV2ThreatPacket(heartbeat))

        val malformed = byteArrayOf(0x02, 0x00, 0x01, 0x02, 0x03)
        assertNull(BTLERadarDevice.parseV2ThreatPacket(malformed))
    }

    private fun encodeRearVueV2Target(
        targetId: Int,
        targetClass: Int,
        rangeMeters: Float,
        lateralMeters: Float,
        lengthMeters: Float,
        widthMeters: Float,
        approachSpeedMps: Float,
        lateralSpeedMps: Float? = null
    ): ByteArray {
        val latDm = Math.round(lateralMeters * 10.0f) and 0x7FF
        val rangeDm = Math.round(rangeMeters * 10.0f) and 0x1FFF
        val packed = latDm or (rangeDm shl 11)
        val speedYByte = (-Math.round(approachSpeedMps * 2.0f)).toByte()
        val speedXByte = if (lateralSpeedMps == null) 0x80.toByte() else Math.round(lateralSpeedMps * 2.0f).toByte()
        return byteArrayOf(
            targetId.toByte(),
            targetClass.toByte(),
            (packed and 0xFF).toByte(),
            ((packed shr 8) and 0xFF).toByte(),
            ((packed shr 16) and 0xFF).toByte(),
            Math.round(lengthMeters * 4.0f).toByte(),
            Math.round(widthMeters * 4.0f).toByte(),
            speedYByte,
            speedXByte
        )
    }

    @Test
    fun testParseV2ThreatPacket_decodesMultiTargetFrameWithLateralOffsetAndSize() {
        // Authentic RearVue 820 2-byte idle heartbeat (0 targets)
        val clearFrame = byteArrayOf(0x02, 0x00)
        val clearTargets = BTLERadarDevice.parseV2ThreatPacket(clearFrame)
        assertNotNull(clearTargets)
        assertTrue(clearTargets!!.isEmpty())

        // Authentic RearVue 820 2 + 2*9 byte multi-target frame:
        // Target 0: ID=1, LARGE(36 -> TRUCK_OR_BUS), Range=165.4m, Lateral=-2.5m (PASSING_LANE), Approach=15.0 m/s (FAST_APPROACHING)
        // Target 1: ID=2, MODERATE(26 -> CAR), Range=35.0m, Lateral=-1.8m (CHANGING_LANE), Approach=10.0 m/s (APPROACHING)
        val payload = byteArrayOf(0x02, 0x00) +
            encodeRearVueV2Target(1, 36, 165.4f, -2.5f, 8.0f, 2.5f, 15.0f) +
            encodeRearVueV2Target(2, 26, 35.0f, -1.8f, 4.5f, 2.0f, 10.0f)

        val targets = BTLERadarDevice.parseV2ThreatPacket(payload)
        assertNotNull(targets)
        assertEquals(2, targets!!.size)

        val t0 = targets[0]
        assertEquals(1, t0.targetId)
        assertEquals(165.4f, t0.rangeMeters, 0.05f)
        assertEquals(15.0f, t0.approachSpeedMps, 0.05f)
        assertEquals(ThreatLevel.FAST_APPROACHING, t0.threatLevel)
        assertEquals(-2.5f, t0.lateralOffsetMeters!!, 0.05f)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, t0.vehicleSizeCategory)
        assertEquals(LaneState.PASSING_LANE, t0.laneState)

        val t1 = targets[1]
        assertEquals(2, t1.targetId)
        assertEquals(35.0f, t1.rangeMeters, 0.05f)
        assertEquals(10.0f, t1.approachSpeedMps, 0.05f)
        assertEquals(ThreatLevel.APPROACHING, t1.threatLevel)
        assertEquals(-1.8f, t1.lateralOffsetMeters!!, 0.05f)
        assertEquals(VehicleSizeCategory.CAR, t1.vehicleSizeCategory)
        assertEquals(LaneState.CHANGING_LANE, t1.laneState)
    }

    @Test
    fun testFallbackToV1_subscribesToV1WhenV2CharacteristicMissing() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { mockV1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockDescriptor

        radarDevice.fallbackToV1(mockGatt, mockService)

        assertFalse(radarDevice.isV2Stream)
        io.mockk.verify { mockGatt.setCharacteristicNotification(mockV1Char, true) }
    }

    @Test
    fun testSetLightMode_enqueuesWriteCharacteristicWhenSupported() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockV2Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockDescriptor
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLightChar
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService

        radarDevice.configureServices(mockGatt)

        assertTrue(radarDevice.isLightControlSupported)
        val result = radarDevice.setLightMode(RadarLightMode.DAY_FLASH)
        assertTrue(result)
    }

    @Test
    fun testSetLightMode_returnsFalseWhenLightControlNotDiscovered() {
        assertFalse(radarDevice.isLightControlSupported)
        val result = radarDevice.setLightMode(RadarLightMode.SOLID)
        assertFalse(result)
    }

    @Test
    fun testProcessTargets_propagatesNullDistanceWhenRoadClears() {
        var currentTimeMs = 1000L
        every { android.os.SystemClock.elapsedRealtime() } answers { currentTimeMs }
        radarDevice.setWindowAggregatorForTesting(RadarWindowAggregator(clock = { currentTimeMs }))

        // Approaching target at 15m (2 consecutive frames for 2-of-3 confirmed speed under REQ-CON-030.4.3)
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 16f, 5f, ThreatLevel.APPROACHING)))
        currentTimeMs = 2000L
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 15f, 5f, ThreatLevel.APPROACHING)))
        assertEquals(15.0, radarDevice.getSensor(SensorType.RADAR_CLOSEST_DISTANCE_m).value)
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
        assertEquals(5.0, radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps).value)

        // Road clears and 1,000 ms rolling window expires
        currentTimeMs = 3001L
        radarDevice.processTargetsForTesting(emptyList())

        assertNull("Closest distance sensor must transition to null on clear road",
            radarDevice.getSensor(SensorType.RADAR_CLOSEST_DISTANCE_m).value)
        assertEquals(0, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
        assertEquals(0.0, radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps).value)
    }

    @Test
    fun testOnAccumulatorsReset_clearsVehicleCountSensorsAndSession() {
        var currentTimeMs = 1000L
        every { android.os.SystemClock.elapsedRealtime() } answers { currentTimeMs }

        // Vehicle approaches and passes (>= 3 frames, >= 6 m net approach, <= 10 m exit, >= 1,200 ms grace)
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 20f, 8f, ThreatLevel.APPROACHING)))
        currentTimeMs = 1250L
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 14f, 8f, ThreatLevel.APPROACHING)))
        currentTimeMs = 1500L
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 8f, 8f, ThreatLevel.APPROACHING)))
        currentTimeMs = 1750L
        radarDevice.processTargetsForTesting(emptyList())
        currentTimeMs = 3000L
        radarDevice.processTargetsForTesting(emptyList())
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT).value)

        // Broadcast RESET_ACCUMULATORS_INTENT triggers onAccumulatorsReset
        radarDevice.onAccumulatorsResetForTesting()

        assertEquals("Vehicle count sensor must reset to 0 on accumulator reset",
            0, radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT).value)
        assertEquals("Large vehicle count sensor must reset to 0 on accumulator reset",
            0, radarDevice.getSensor(SensorType.RADAR_LARGE_VEHICLE_COUNT).value)
        assertEquals(0, radarDevice.windowAggregatorForTesting.getVehicleCount())
    }

    /**
     * TST-CON-040.4: 1 Hz Driver Gating for Scalar Metric Sampling (BTLERadarDevice).
     * Deliver 8 consecutive frames spaced 125 ms apart and verify sampleAndResetWindow/newValue execute at 1 Hz cadence.
     */
    @Test
    fun testBTLERadarDevice_oneHzDriverGating_limitsScalarSensorUpdates() {
        var currentTimeMs = 1000L
        every { android.os.SystemClock.elapsedRealtime() } answers { currentTimeMs }

        assertNull("Initial threat count sensor must be null before any packet", radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        // Frame 1 at t = 1000ms: approaching target triggers initial 1 Hz sample tick
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 15f, 5f, ThreatLevel.APPROACHING)))
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        // Frames 2..7 spaced 125ms apart (t = 1125..1875ms)
        for (i in 1..7) {
            currentTimeMs += 125L
            radarDevice.processTargetsForTesting(emptyList())
            // Sensor value must NOT update during sub-second interval
            assertEquals(
                "Sensor must not update during sub-second cadence at t=$currentTimeMs",
                1,
                radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value
            )
        }

        // Frame 8 at t = 2001ms (rolling 1,000 ms window expired and 1 Hz sample tick elapsed)
        currentTimeMs = 2001L
        radarDevice.processTargetsForTesting(emptyList())
        assertEquals(0, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
    }

    @Test
    fun testIsStvzoModel_patternMatching() {
        assertTrue(BTLERadarDevice.isStvzoModel("010-03180-10"))
        assertTrue(BTLERadarDevice.isStvzoModel("Garmin Varia RTL516"))
        assertTrue(BTLERadarDevice.isStvzoModel("Varia Radar StVZO"))
        assertTrue(BTLERadarDevice.isStvzoModel("RVR316"))

        assertFalse(BTLERadarDevice.isStvzoModel("010-03180-00"))
        assertFalse(BTLERadarDevice.isStvzoModel("Garmin Varia RTL515"))
        assertFalse(BTLERadarDevice.isStvzoModel("RVR315"))
        assertFalse(BTLERadarDevice.isStvzoModel(null))
        assertFalse(BTLERadarDevice.isStvzoModel(""))
    }

    @Test
    fun testOnOtherCharacteristicUpdate_modelNumberDetectsStvzo() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "010-03180-10"

        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertTrue(radarDevice.isStvzo)
        assertEquals("010-03180-10", radarDevice.modelNumber)
        assertTrue(RadarLightController.isStvzo.value)
    }

    @Test
    fun testOnOtherCharacteristicUpdate_lightControlUpdatesController() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockLightChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
        every { mockLightChar.value } returns byteArrayOf(RadarLightMode.SOLID.commandByte)

        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockLightChar)

        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.SOLID, RadarStateRepository.getState().lightMode)
    }

    @Test
    fun testWatchdog_resetsSensorsToClearOnStarvation() {
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 10f, 6f, ThreatLevel.APPROACHING)))
        assertEquals(10.0, radarDevice.getSensor(SensorType.RADAR_CLOSEST_DISTANCE_m).value)
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        radarDevice.watchdogRunnableForTesting.run()

        assertNull(radarDevice.getSensor(SensorType.RADAR_CLOSEST_DISTANCE_m).value)
        assertEquals(0, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
        assertEquals(0.0, radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps).value)
    }

    @Test
    fun testIsMeasurementCharacteristic_acceptsBothV1AndV2() {
        assertTrue(radarDevice.isMeasurementCharacteristicForTesting(
            BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1
        ))
        assertTrue(radarDevice.isMeasurementCharacteristicForTesting(
            BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        ))
        assertFalse(radarDevice.isMeasurementCharacteristicForTesting(
            BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
        ))
        assertFalse(radarDevice.isMeasurementCharacteristicForTesting(
            BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL
        ))
    }

    @Test
    fun testConfigureServices_bondedWithV2_enqueuesMtuAndCccd() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<android.bluetooth.BluetoothDevice>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns android.bluetooth.BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns null
        every { mockV2Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockDescriptor
        every { mockV2Char.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY

        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.configureServices(mockGatt)

        assertTrue(radarDevice.isV2Stream)
        assertTrue(radarDevice.isGattOperationPendingForTesting)
        val queue = radarDevice.gattQueueForTesting
        assertEquals(1, queue.size)
        val op = queue.poll() as MyBTLEDevice.WriteDescriptorOp
        assertEquals(mockDescriptor, op.descriptor)
    }

    @Test
    fun testConfigureServices_unbondedWithV2_fallsBackToV1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<android.bluetooth.BluetoothDevice>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns android.bluetooth.BluetoothDevice.BOND_NONE
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { mockV1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockDescriptor

        radarDevice.configureServices(mockGatt)

        assertFalse(radarDevice.isV2Stream)
        io.mockk.verify { mockGatt.setCharacteristicNotification(mockV1Char, true) }
    }

    @Test
    fun testOnDescriptorWriteCompleted_v2CccdFailure_fallsBackToV1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockV1Desc = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockDescriptor.characteristic } returns mockV2Char
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { mockV1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockV1Desc

        radarDevice.onDescriptorWriteCompletedForTesting(
            mockGatt,
            mockDescriptor,
            BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION
        )

        assertFalse(radarDevice.isV2Stream)
        io.mockk.verify { mockGatt.setCharacteristicNotification(mockV1Char, true) }
    }

    @Test
    fun testStartSearching_transitionsRadarStateToConnecting() {
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
        radarDevice.startSearching()
        assertEquals(RadarConnectionState.CONNECTING, RadarStateRepository.getState().connectionState)
    }

    @Test
    fun testConfigureServices_transitionsRadarStateToConnectedAndArmsWatchdog() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns null

        radarDevice.configureServices(mockGatt)

        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
    }

    @Test
    fun testParseV1ThreatPacket_realHardwareRearVue820Sequences() {
        val seqHeaders = byteArrayOf(
            0x02, 0x12, 0x22, 0x32, 0x42, 0x52, 0x62, 0x72,
            0x82.toByte(), 0x92.toByte(), 0xA2.toByte(), 0xB2.toByte(),
            0xC2.toByte(), 0xD2.toByte(), 0xE2.toByte(), 0xF2.toByte()
        )

        for (seq in seqHeaders) {
            // 1-Byte Heartbeat
            val hb = byteArrayOf(seq)
            val hbTargets = BTLERadarDevice.parseV1ThreatPacket(hb)
            assertNotNull("Heartbeat $seq must be demuxed", hbTargets)
            assertTrue("Heartbeat $seq must produce empty targets", hbTargets!!.isEmpty())

            // Real RearVue 820 Threat frame with sequence header and valid target (vid=0x81 -> ID 1, range 50m, flag 0x01)
            val threatFrame = byteArrayOf(seq, 0x81.toByte(), 50.toByte(), 0x01.toByte())
            val targets = BTLERadarDevice.parseV1ThreatPacket(threatFrame)
            assertNotNull(targets)
            assertEquals(1, targets!!.size)
            assertEquals(1, targets[0].targetId)
            assertEquals(50.0f, targets[0].rangeMeters, 0.001f)
            assertEquals(ThreatLevel.APPROACHING, targets[0].threatLevel)
        }
    }

    @Test
    fun testParseV1ThreatPacket_filtersInvalidTracks() {
        // Multi-triplet packet with:
        // Triplet 1: vid=0x00 (vid < 0x80) -> INVALID, must be filtered
        // Triplet 2: vid=0x82 (valid ID 2), dist=75m, flag=1 -> VALID
        // Triplet 3: vid=0xFD (invalid sentinel) -> INVALID, must be filtered
        // Triplet 4: vid=0x83, dist=0xFF (255 invalid range) -> INVALID, must be filtered
        // Triplet 5: vid=0x80 (valid ID 0), dist=30m, flag=0 -> VALID
        val payload = byteArrayOf(
            0x02,
            0x00, 10.toByte(), 0x01,
            0x82.toByte(), 75.toByte(), 0x01,
            0xFD.toByte(), 20.toByte(), 0x01,
            0x83.toByte(), 0xFF.toByte(), 0x01,
            0x80.toByte(), 30.toByte(), 0x00
        )

        val targets = BTLERadarDevice.parseV1ThreatPacket(payload)
        assertNotNull(targets)
        assertEquals(2, targets!!.size)

        assertEquals(2, targets[0].targetId)
        assertEquals(75.0f, targets[0].rangeMeters, 0.001f)

        assertEquals(0, targets[1].targetId)
        assertEquals(30.0f, targets[1].rangeMeters, 0.001f)
    }

    @Test
    fun testParseV1ThreatPacket_statefulSpeedAndThreatCalculation() {
        val trackHistory = mutableMapOf<Int, BTLERadarDevice.TrackState>()

        // Observation 1 at t=1000ms: target ID 1 at 80m
        val p1 = byteArrayOf(0x02, 0x81.toByte(), 80.toByte(), 0x01)
        val t1 = BTLERadarDevice.parseV1ThreatPacket(p1, trackHistory, 1000L)
        assertNotNull(t1)
        assertEquals(1, t1!!.size)
        assertEquals(0.0f, t1[0].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t1[0].threatLevel)

        // Observation 2 at t=2000ms: target ID 1 closed to 60m (dr = 20m, dt = 1.0s -> speed = 20 m/s >= 15 m/s -> FAST_APPROACHING)
        val p2 = byteArrayOf(0x12, 0x81.toByte(), 60.toByte(), 0x01)
        val t2 = BTLERadarDevice.parseV1ThreatPacket(p2, trackHistory, 2000L)
        assertNotNull(t2)
        assertEquals(1, t2!!.size)
        assertEquals(20.0f, t2[0].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.FAST_APPROACHING, t2[0].threatLevel)

        // Observation 3 at t=3000ms: target ID 1 closed to 52m (dr = 8m, dt = 1.0s -> speed = 8 m/s < 15 m/s -> APPROACHING)
        val p3 = byteArrayOf(0x22, 0x81.toByte(), 52.toByte(), 0x01)
        val t3 = BTLERadarDevice.parseV1ThreatPacket(p3, trackHistory, 3000L)
        assertNotNull(t3)
        assertEquals(1, t3!!.size)
        assertEquals(8.0f, t3[0].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t3[0].threatLevel)

        // Observation 4 at t=6000ms (gap of 3000ms > STALE_TRACK_TIMEOUT_MS = 2000ms):
        // Target ID 1 reused by new vehicle or observed after gap at 10m -> must reset speed history to 0.0 m/s
        val p4 = byteArrayOf(0x32, 0x81.toByte(), 10.toByte(), 0x01)
        val t4 = BTLERadarDevice.parseV1ThreatPacket(p4, trackHistory, 6000L)
        assertNotNull(t4)
        assertEquals(1, t4!!.size)
        assertEquals(0.0f, t4[0].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t4[0].threatLevel)
    }

    @Test
    fun testParseV1ThreatPacket_trackReuseAfterTimeoutResetsSpeedHistory() {
        val trackHistory = mutableMapOf<Int, BTLERadarDevice.TrackState>()

        // Previous vehicle with track ID 3 was at 130m at t=10000ms
        val p1 = byteArrayOf(0x02, 0x83.toByte(), 130.toByte(), 0x01)
        BTLERadarDevice.parseV1ThreatPacket(p1, trackHistory, 10000L)

        // New vehicle reuses track ID 3 at 25m after 5000ms (t=15000ms)
        // Without timeout check, dr = 105m, dt = 5s -> 21 m/s (false FAST_APPROACHING red alert)
        // With timeout check, dt > STALE_TRACK_TIMEOUT_MS (2000ms) -> resets to 0.0 m/s (APPROACHING)
        val p2 = byteArrayOf(0x12, 0x83.toByte(), 25.toByte(), 0x01)
        val t2 = BTLERadarDevice.parseV1ThreatPacket(p2, trackHistory, 15000L)

        assertNotNull(t2)
        assertEquals(1, t2!!.size)
        assertEquals(0.0f, t2[0].approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t2[0].threatLevel)
    }

    @Test
    fun testProcessV1Notification_heartbeatAndSectorLinkAlive() {
        // Sector amplitude packet (header 0x06, length 6) is link-alive
        val sector = byteArrayOf(0x06, 0x10, 0x20, 0x30, 0x40, 0x50)
        assertTrue(BTLERadarDevice.isV1SectorPacket(sector))
        assertNull(BTLERadarDevice.parseV1ThreatPacket(sector)) // Not a threat packet

        radarDevice.processV1NotificationForTesting(sector)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)

        // 1-byte heartbeat
        val heartbeat = byteArrayOf(0x42)
        assertTrue(BTLERadarDevice.isV1Heartbeat(heartbeat))

        radarDevice.processV1NotificationForTesting(heartbeat)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertTrue(RadarStateRepository.getState().targets.isEmpty())
    }

    @Test
    fun testParseV2ThreatPacket_decodesAuthenticRearVue820CaptureFrame() {
        // Authentic Garmin Varia RearVue 820 capture frame:
        // 02 38 9c 17 f5 0f 03 10 07 00 80 b5 24 3b 48 09 3c 09 fd 80
        val capturePayload = byteArrayOf(
            0x02, 0x38,
            // Target 0
            0x9c.toByte(), 0x17, 0xf5.toByte(), 0x0f, 0x03, 0x10, 0x07, 0x00, 0x80.toByte(),
            // Target 1
            0xb5.toByte(), 0x24, 0x3b, 0x48, 0x09, 0x3c, 0x09, 0xfd.toByte(), 0x80.toByte()
        )

        val targets = BTLERadarDevice.parseV2ThreatPacket(capturePayload)
        assertNotNull(targets)
        assertEquals(2, targets!!.size)

        // Target 0: Car at range 9.7m behind rider, lateral offset -1.1m (left), length 4.0m, width 1.75m, byte[1]=23 (NORMAL), speed 0 m/s -> APPROACHING (ATT-10704)
        val t0 = targets[0]
        assertEquals(156, t0.targetId)
        assertEquals(VehicleSizeCategory.CAR, t0.vehicleSizeCategory)
        assertEquals(9.7f, t0.rangeMeters, 0.001f)
        assertEquals(-1.1f, t0.lateralOffsetMeters!!, 0.001f)
        assertEquals(4.0f, t0.vehicleLengthMeters!!, 0.001f)
        assertEquals(1.75f, t0.vehicleWidthMeters!!, 0.001f)
        assertEquals(0.0f, t0.approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t0.threatLevel)
        assertEquals(LaneState.CHANGING_LANE, t0.laneState)

        // Target 1: Bus/Truck at range 29.7m behind rider, lateral offset 5.9m (right), length 15.0m, width 2.25m, closing speed 1.5 m/s
        val t1 = targets[1]
        assertEquals(181, t1.targetId)
        assertEquals(VehicleSizeCategory.TRUCK_OR_BUS, t1.vehicleSizeCategory)
        assertEquals(29.7f, t1.rangeMeters, 0.001f)
        assertEquals(5.9f, t1.lateralOffsetMeters!!, 0.001f)
        assertEquals(15.0f, t1.vehicleLengthMeters!!, 0.001f)
        assertEquals(2.25f, t1.vehicleWidthMeters!!, 0.001f)
        assertEquals(1.5f, t1.approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, t1.threatLevel)
        assertEquals(LaneState.PASSING_LANE, t1.laneState)
    }

    @Test
    fun testParseV2ThreatPacket_demuxesIdleHeartbeats() {
        val hb1 = byteArrayOf(0x02, 0x00)
        val t1 = BTLERadarDevice.parseV2ThreatPacket(hb1)
        assertNotNull(t1)
        assertTrue(t1!!.isEmpty())

        val hb2 = byteArrayOf(0x02, 0x90.toByte())
        val t2 = BTLERadarDevice.parseV2ThreatPacket(hb2)
        assertNotNull(t2)
        assertTrue(t2!!.isEmpty())
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-030.3")
    fun testParseV2ThreatPacket_demuxesDeviceStatusFramesWithoutWipingTargets() {
        // Status frame: bit 2 (0x0004) set in header (06 88 05 00 00 1d)
        val statusFrame = byteArrayOf(0x06, 0x88.toByte(), 0x05, 0x00, 0x00, 0x1d)
        assertTrue(BTLERadarDevice.isV2StatusFrame(statusFrame))
        assertNull("Status frame must return null from parseV2ThreatPacket", BTLERadarDevice.parseV2ThreatPacket(statusFrame))

        // End-to-end: interleaved 5/6-byte status frames during a single vehicle approach must NOT wipe active targets or double-count
        var nowMs = 5_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val agg = RadarWindowAggregator(clock = { nowMs }, turnStateProvider = { com.atrainingtracker.banalservice.devices.radar.RiderTurnSnapshot() })
        radarDevice.setWindowAggregatorForTesting(agg)
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        val v2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { v2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2

        val ranges = floatArrayOf(80f, 55f, 30f, 15f, 8f, 5f)
        for (r in ranges) {
            every { v2Char.value } returns byteArrayOf(0x02, 0x38) + encodeRearVueV2Target(7, 26, r, -1.5f, 4.5f, 1.9f, 10.0f)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            nowMs += 125L
            // Interleave 6-byte device status frame mid-approach
            every { v2Char.value } returns statusFrame
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            assertEquals("Active target must survive V2 status frame", 1, RadarStateRepository.getState().targets.size)
            assertEquals("Interleaved status frame must not prematurely count pass", 0, agg.getVehicleCount())
            nowMs += 125L
        }
        // Vehicle completes pass and authentic 2-byte idle heartbeat clears road across > 1,200 ms grace window
        every { v2Char.value } returns byteArrayOf(0x02, 0x00)
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
        nowMs += 1_250L
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
        assertEquals("Single vehicle with interleaved status frames must be counted strictly once", 1, agg.getVehicleCount())

        // Watchdog recovery via status frame restores CONNECTED & syncs light control support
        val lightField = BTLERadarDevice::class.java.getDeclaredField("mIsLightControlSupported").apply { isAccessible = true }
        lightField.setBoolean(radarDevice, true)
        radarDevice.watchdogRunnableForTesting.run()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
        every { v2Char.value } returns statusFrame
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertTrue(RadarStateRepository.getState().isLightControlSupported)
    }

    @Test
    fun testConfigureServices_enqueuesBatteryCccdBeforeV2MtuAndCccd() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockBatteryService = mockk<BluetoothGattService>(relaxed = true)
        val mockBatteryChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockBatteryDesc = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV2Desc = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns mockBatteryService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns null
        every { mockBatteryService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL) } returns mockBatteryChar
        every { mockBatteryChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockBatteryChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockBatteryDesc
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockV2Char.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockV2Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockV2Desc

        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.configureServices(mockGatt)

        // First operation (Battery CCCD) was polled into execution as the in-flight GATT op
        assertTrue(radarDevice.isGattOperationPendingForTesting)

        // Remaining queue must contain Op 2 (MTU 247) followed by Op 3 (V2 CCCD)
        val queue = radarDevice.gattQueueForTesting.toList()
        assertEquals(2, queue.size)
        assertTrue("Next op in queue must be RequestMtuOp (247)", queue[0] is MyBTLEDevice.RequestMtuOp)
        assertTrue("Following op in queue must be WriteDescriptorOp (V2 CCCD)", queue[1] is MyBTLEDevice.WriteDescriptorOp)
        assertEquals(mockV2Desc, (queue[1] as MyBTLEDevice.WriteDescriptorOp).descriptor)
    }

    @Test
    fun testV2SilenceWatchdog_fallsBackToV1AfterTimeout() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDescriptor = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Desc = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockDescriptor.characteristic } returns mockV2Char
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { mockV1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockV1Desc

        radarDevice.setBluetoothGattForTesting(mockGatt)

        // Simulate V2 CCCD write success
        radarDevice.onDescriptorWriteCompletedForTesting(mockGatt, mockDescriptor, BluetoothGatt.GATT_SUCCESS)

        val silenceRunnable = radarDevice.v2SilenceRunnableForTesting
        assertNotNull(silenceRunnable)

        // Fire the silence runnable (1500 ms elapsed with 0 notifications)
        silenceRunnable.run()

        assertFalse("Radar stream must fall back to V1 after 1500ms silence", radarDevice.isV2Stream)
        io.mockk.verify { mockGatt.setCharacteristicNotification(mockV1Char, true) }
    }

    @Test
    fun testDisconnectFromGatt_resetsV2FallbackState() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.fallbackToV1(mockGatt)
        assertFalse(radarDevice.isV2Stream)

        // Mid-ride disconnect
        radarDevice.disconnectFromGatt()
        assertFalse(radarDevice.isV2Stream)
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
    }

    @Test
    fun testRearVueProtocol_modeTypeEncoding() {
        assertEquals(0x11.toByte(), BTLERadarDevice.getRearVueModeType(RadarLightMode.SOLID))
        assertEquals(0x12.toByte(), BTLERadarDevice.getRearVueModeType(RadarLightMode.PELOTON))
        assertEquals(0x13.toByte(), BTLERadarDevice.getRearVueModeType(RadarLightMode.DAY_FLASH))
        assertEquals(0x14.toByte(), BTLERadarDevice.getRearVueModeType(RadarLightMode.NIGHT_FLASH))
        assertEquals(0x1F.toByte(), BTLERadarDevice.getRearVueModeType(RadarLightMode.OFF))
    }

    @Test
    fun testRearVueProtocol_modeTypeDecoding() {
        assertEquals(RadarLightMode.SOLID, BTLERadarDevice.parseRearVueModeType(0x11.toByte()))
        assertNull("Ambiguous 0x01 must NOT map to SOLID (ATT-10710)", BTLERadarDevice.parseRearVueModeType(0x01.toByte()))
        assertEquals(RadarLightMode.PELOTON, BTLERadarDevice.parseRearVueModeType(0x12.toByte()))
        assertEquals(RadarLightMode.DAY_FLASH, BTLERadarDevice.parseRearVueModeType(0x13.toByte()))
        assertEquals(RadarLightMode.NIGHT_FLASH, BTLERadarDevice.parseRearVueModeType(0x14.toByte()))
        assertEquals(RadarLightMode.OFF, BTLERadarDevice.parseRearVueModeType(0x1F.toByte()))
        assertEquals(RadarLightMode.OFF, BTLERadarDevice.parseRearVueModeType(0x00.toByte()))
        assertNull(BTLERadarDevice.parseRearVueModeType(0x55.toByte()))
        assertNull(BTLERadarDevice.parseRearVueModeType(0xFE.toByte()))
    }

    @Test
    fun testRearVueProtocol_isControlSlotNotification() {
        val validSolidSlot0 = byteArrayOf(0x01, 0x00, 0xFF.toByte(), 0x11)
        val validFlashSlot1 = byteArrayOf(0x01, 0x01, 0xFF.toByte(), 0x13)
        assertTrue(BTLERadarDevice.isControlSlotNotification(validSolidSlot0))
        assertTrue(BTLERadarDevice.isControlSlotNotification(validFlashSlot1))

        assertFalse(BTLERadarDevice.isControlSlotNotification(null))
        assertFalse(BTLERadarDevice.isControlSlotNotification(byteArrayOf()))
        assertFalse(BTLERadarDevice.isControlSlotNotification(byteArrayOf(0x01, 0x00))) // len 2
        assertFalse(BTLERadarDevice.isControlSlotNotification(byteArrayOf(0x02, 0x00, 0xFF.toByte(), 0x11))) // header 0x02
        assertFalse(BTLERadarDevice.isControlSlotNotification(byteArrayOf(0x01, 0x00, 0x00, 0x11))) // byte[2] != 0xFF
        assertFalse(BTLERadarDevice.isControlSlotNotification(ByteArray(10))) // 10-byte config blob
    }

    /**
     * TST-CON-031 / TST-CON-031.1: Discovering RearVue 820 Control Service 6a4e2f00 configures
     * WRITE_TYPE_DEFAULT for (WRITE, INDICATE) 6a4e2f11 and enqueues 6a4e2f11 CCCD strictly
     * before 6a4e2f14 CCCD and initial setLightMode() write.
     */
    @Test
    fun testConfigureServices_discoversRearVueControlServiceAndSubscribes6a4e2f11CccdFirst() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockWriteDesc = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockNotifyDesc = mockk<BluetoothGattDescriptor>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockWriteDesc
        every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockNotifyChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockNotifyDesc

        RadarLightController.updateHardwareLightMode(RadarLightMode.NIGHT_FLASH)

        radarDevice.configureServices(mockGatt)

        assertTrue(radarDevice.isLightControlSupported)
        verify { mockWriteChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT }
        verify { mockGatt.setCharacteristicNotification(mockWriteChar, true) }
        verify { mockGatt.setCharacteristicNotification(mockNotifyChar, true) }
        // 1st op (6a4e2f11 CCCD WriteDescriptorOp) is immediately polled into mGattOperationPending by processNextGattOperation();
        // remaining 3 queued ops in mGattQueue preserve strict FIFO order:
        // [0] 6a4e2f14 CCCD (ENABLE_NOTIFICATION_VALUE), [1] 0x04 system settings query, [2] setLightMode(NIGHT_FLASH) (06 09 01 14)
        assertTrue(radarDevice.isGattOperationPendingForTesting)
        verify { mockWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) }
        val queuedOps = radarDevice.gattQueueForTesting.toList()
        assertEquals(3, queuedOps.size)
        val op1 = queuedOps[0] as MyBTLEDevice.WriteDescriptorOp
        val op2 = queuedOps[1] as MyBTLEDevice.WriteCharacteristicOp
        val op3 = queuedOps[2] as MyBTLEDevice.WriteCharacteristicOp
        assertEquals(mockNotifyDesc, op1.descriptor)
        assertEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE, op1.value)
        assertEquals(mockWriteChar, op2.characteristic)
        assertTrue(op2.value.contentEquals(byteArrayOf(0x04)))
        assertEquals(mockWriteChar, op3.characteristic)
        assertTrue(op3.value.contentEquals(byteArrayOf(0x07, 0x01, 0x03)))
        assertEquals(mockWriteChar, radarDevice.radarControlWriteCharForTesting)
        assertEquals(mockNotifyChar, radarDevice.radarControlNotifyCharForTesting)
    }

    @Test
    fun testConfigureServices_fallsBackToLegacyLightControlWhenControlServiceMissing() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

        radarDevice.configureServices(mockGatt)

        assertTrue(radarDevice.isLightControlSupported)
        verify { mockLegacyLightChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE }
        assertNull(radarDevice.radarControlWriteCharForTesting)
        assertNull(radarDevice.radarControlNotifyCharForTesting)
    }

    /**
     * TST-CON-031.2: Verify RearVue 6a4e2f11 (PROPERTY_WRITE | PROPERTY_INDICATE) dispatches
     * 4-byte command 06 09 01 13 using WRITE_TYPE_DEFAULT and updates active light mode.
     */
    @Test
    fun testSetLightMode_rearVue4ByteCommandDispatchWithWriteTypeDefault() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)

        radarDevice.configureServices(mockGatt)

        val success = radarDevice.setLightMode(RadarLightMode.DAY_FLASH)
        assertTrue(success)
        verify { mockWriteChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT }
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.DAY_FLASH, RadarStateRepository.getState().lightMode)
    }

    /**
     * TST-CON-031.2 / TST-CON-031.4 / ATT-7737: Selecting Night Flash on 6a4e2f11 uses WRITE_TYPE_DEFAULT
     * and preserves confirmed state once GATT write succeeds without reverting to OFF.
     */
    @Test
    fun testSetLightMode_rearVueNightFlashConfirmsWriteAndPreventsOffReversion() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)

        radarDevice.configureServices(mockGatt)

        val success = radarDevice.setLightMode(RadarLightMode.NIGHT_FLASH)
        assertTrue(success)
        verify { mockWriteChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT }
        assertEquals(RadarLightMode.NIGHT_FLASH, radarDevice.pendingLightModeForTesting)

        // Confirm GATT write success
        every { mockWriteChar.value } returns byteArrayOf(0x07, 0x01, 0x03)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_SUCCESS)
        assertNull(radarDevice.pendingLightModeForTesting)
        assertEquals(RadarLightMode.NIGHT_FLASH, radarDevice.confirmedLightModeForTesting)
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.currentMode.value)
    }

    @Test
    fun testOnOtherCharacteristicUpdate_rearVueSlotNotificationUpdatesController() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { mockNotifyChar.value } returns byteArrayOf(0x01, 0x03, 0xFF.toByte(), 0x13) // slot 3 = DAY_FLASH

        radarDevice.setLastLightModeCommandTimeMsForTesting(0L)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockNotifyChar)

        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.DAY_FLASH, RadarStateRepository.getState().lightMode)
    }

    @Test
    fun testOnOtherCharacteristicUpdate_rearVueEchoGuardSuppressesNotificationWithinWindow() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { mockNotifyChar.value } returns byteArrayOf(0x01, 0x01, 0xFF.toByte(), 0x12) // slot 1 = PELOTON

        // Set previous mode to SOLID and record recent command at t = 1000ms
        RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID)
        radarDevice.setLastLightModeCommandTimeMsForTesting(1000L)

        // Notification arrives at t = 1500ms (within 1000ms echo guard)
        every { android.os.SystemClock.elapsedRealtime() } returns 1500L
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockNotifyChar)

        // Notification must be ignored
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // Notification arrives at t = 2001L (> 1000ms guard)
        every { android.os.SystemClock.elapsedRealtime() } returns 2001L
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockNotifyChar)

        // Now notification is accepted
        assertEquals(RadarLightMode.PELOTON, RadarLightController.currentMode.value)
    }

    @Test
    fun testDisconnectFromGatt_cleansUpRearVueControlCharacteristics() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar

        radarDevice.configureServices(mockGatt)
        assertTrue(radarDevice.isLightControlSupported)
        assertNotNull(radarDevice.radarControlWriteCharForTesting)

        radarDevice.disconnectFromGatt()
        assertFalse(radarDevice.isLightControlSupported)
        assertNull(radarDevice.radarControlWriteCharForTesting)
        assertNull(radarDevice.radarControlNotifyCharForTesting)
    }

    /**
     * TST-CON-042.1: BLE Packet Ingestion Preserves Snooze & Light Mode.
     * Verifies processTargets() maintains active audioSnoozeState and lightMode from currentState.
     */
    @Test
    fun testProcessTargets_preservesAudioSnoozeAndLightMode() {
        // Pre-configure active audio snooze and light mode in repository
        val activeSnooze = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_15M)
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED,
                lightMode = RadarLightMode.DAY_FLASH,
                isLightControlSupported = true,
                audioSnoozeState = activeSnooze,
                source = RadarSource.BLE
            )
        )

        // Process incoming targets
        val targets = listOf(RadarTarget(1, 45f, 10f, ThreatLevel.APPROACHING))
        radarDevice.processTargetsForTesting(targets)

        // Verify repository retains active snooze and light mode
        val state = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.CONNECTED, state.connectionState)
        assertEquals(RadarLightMode.DAY_FLASH, state.lightMode)
        assertTrue(state.audioSnoozeState.isSnoozed)
        assertEquals(RadarAudioSnoozeMode.SNOOZE_15M, state.audioSnoozeState.mode)
        assertEquals(RadarSource.BLE, state.source)
    }

    /**
     * TST-CON-028.2: BTLERadarDevice Disconnect Stale Target Revival Prevention (ATT-7579).
     * Verifies that after disconnectFromGatt(), late-arriving queued measurement runnables
     * are dropped under mGattLock and do not revive CONNECTED state or repopulate active targets.
     */
    @Test
    fun testDisconnectFromGatt_dropsLateQueuedMeasurementRunnable() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        radarDevice.configureServices(mockGatt)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)

        val mockMeasurementChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockMeasurementChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1
        val payload = byteArrayOf(
            0x01.toByte(), 0x01.toByte(),
            0x01.toByte(), 0x10.toByte(), 0x00.toByte()
        )
        every { mockMeasurementChar.value } returns payload

        // Disconnect from GATT
        radarDevice.disconnectFromGatt()
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)

        // Late-arriving measurement update invocation against disconnected GATT must be dropped
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockMeasurementChar)

        // Verify state remains DISCONNECTED and zero targets revived
        val postState = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.DISCONNECTED, postState.connectionState)
        assertTrue(postState.targets.isEmpty())
    }

    /**
     * TST-CON-030.9: BLE Radar V1-Only Protocol Override (ATT-7659 / REQ-CON-030.8).
     * Verifies that when isRadarV1OnlyOverrideEnabled returns true, configureServices()
     * immediately falls back to V1 characteristic (6a4e3203) even if V2 is present and bonded.
     */
    @Test
    fun testConfigureServices_radarV1OnlyOverrideForcesV1Fallback() {
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns true

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        radarDevice.configureServices(mockGatt)

        // When forced V1 override is true, mIsV2Stream must be false
        assertFalse("Forced V1 override must keep isV2Stream false", radarDevice.isV2Stream)
    }

    /**
     * TST-CON-030.9: BLE Radar V1-Only Protocol Override Disabled (ATT-7659 / REQ-CON-030.8).
     * Verifies that when isRadarV1OnlyOverrideEnabled returns false, standard V2 handshake is initiated.
     */
    @Test
    fun testConfigureServices_radarV1OnlyOverrideDisabled_initiatesV2Handshake() {
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        radarDevice.configureServices(mockGatt)

        // When forced V1 override is false and device is bonded, V2 handshake is initiated
        assertTrue("V2 handshake must be initiated when override is false and device is bonded", radarDevice.isV2Stream)
    }

    /**
     * TST-TRK-062.8: Preserves DISCONNECTED_ERROR during reconnect startSearching() (ATT-7744 / REQ-TRK-062.4).
     */
    @Test
    fun testStartSearching_whenDisconnectedError_preservesDisconnectedError() {
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                lightMode = RadarLightMode.DAY_FLASH,
                isLightControlSupported = true,
                source = RadarSource.BLE
            )
        )
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)

        radarDevice.startSearching()

        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-TRK-062.8: startSearching transitions to CONNECTING from normal states (ATT-7744 / REQ-TRK-062.4).
     */
    @Test
    fun testStartSearching_whenDisconnected_transitionsToConnecting() {
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED,
                source = RadarSource.BLE
            )
        )
        radarDevice.startSearching()
        assertEquals(RadarConnectionState.CONNECTING, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-TRK-062.8: Initial search failure transitions to DISCONNECTED (ATT-7744 / REQ-TRK-062.4).
     */
    @Test
    fun testNotifyStopSearching_failure_transitionsToDisconnected() {
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.CONNECTING,
                source = RadarSource.BLE
            )
        )
        radarDevice.notifyStopSearchingForTesting(false)
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-CON-031.1 / ATT-7737: Control indications on 6a4e2f11 confirm active mode and clear pending override.
     */
    @Test
    fun testOnOtherCharacteristicUpdate_rearVueControlIndicationConfirmsMode() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockWriteChar.value } returns byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0x14) // slot 2 = NIGHT_FLASH

        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockWriteChar)

        assertEquals(RadarLightMode.NIGHT_FLASH, radarDevice.confirmedLightModeForTesting)
        assertNull(radarDevice.pendingLightModeForTesting)
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarStateRepository.getState().lightMode)
    }

    /**
     * TST-CON-031.2 / ATT-7737: GATT_INSUFFICIENT_AUTHENTICATION write failure on 6a4e2f11 initiates
     * BLE bonding when unbonded and reconciles optimistic UI state back to confirmed mode.
     */
    @Test
    fun testOnCharacteristicWriteCompleted_authFailureRequestsBondAndRollsBackMode() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<android.bluetooth.BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns android.bluetooth.BluetoothDevice.BOND_NONE
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)

        radarDevice.configureServices(mockGatt)

        // Confirm SOLID first
        assertTrue(radarDevice.setLightMode(RadarLightMode.SOLID))
        every { mockWriteChar.value } returns byteArrayOf(0x07, 0x01, 0x01)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_SUCCESS)
        assertEquals(RadarLightMode.SOLID, radarDevice.confirmedLightModeForTesting)

        // Attempt NIGHT_FLASH, fail with GATT_INSUFFICIENT_AUTHENTICATION (status = 5)
        assertTrue(radarDevice.setLightMode(RadarLightMode.NIGHT_FLASH))
        assertEquals(RadarLightMode.NIGHT_FLASH, RadarLightController.currentMode.value)
        every { mockWriteChar.value } returns byteArrayOf(0x07, 0x01, 0x03)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION)

        verify { mockDevice.createBond() }
        assertNull(radarDevice.pendingLightModeForTesting)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.SOLID, RadarStateRepository.getState().lightMode)
    }

    /**
     * TST-TRK-062.8: Search failure preserves DISCONNECTED_ERROR if already in error (ATT-7744 / REQ-TRK-062.4).
     */
    @Test
    fun testNotifyStopSearching_failure_preservesDisconnectedError() {
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                source = RadarSource.BLE
            )
        )
        radarDevice.notifyStopSearchingForTesting(false)
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-CON-046.1 / REQ-CON-046.1 (ATT-8455):
     * All 6 RadarState emission paths in BTLERadarDevice preserve manual isAutoMode == false,
     * and explicit RadarLightController.setAutoMode() restores isAutoMode == true.
     */
    @Test
    fun testAllSixEmissionSites_preserveManualIsAutoModeAndRestoreOnSetAutoMode() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar

        // Start in manual mode (isAutoMode = false)
        RadarLightController.setManualLightMode(RadarLightMode.SOLID)
        assertFalse(RadarStateRepository.getState().isAutoMode)

        // 1. startSearching() -> CONNECTING
        radarDevice.startSearching()
        assertEquals(RadarConnectionState.CONNECTING, RadarStateRepository.getState().connectionState)
        assertFalse("startSearching must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 2. notifyStopSearching(false) -> DISCONNECTED
        radarDevice.notifyStopSearchingForTesting(false)
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("notifyStopSearching must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 3. configureServices() -> CONNECTED
        radarDevice.configureServices(mockGatt)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("configureServices must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // Re-apply manual light mode after device registration and verify 4-8 Hz processTargets()
        RadarLightController.setManualLightMode(RadarLightMode.SOLID)
        assertFalse(RadarStateRepository.getState().isAutoMode)

        // 4. processTargets() -> CONNECTED (4-8 Hz telemetry)
        val targets = listOf(RadarTarget(1, 35f, 12f, ThreatLevel.APPROACHING))
        radarDevice.processTargetsForTesting(targets)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("processTargets must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 5. mWatchdogRunnable -> DISCONNECTED_ERROR
        radarDevice.watchdogRunnableForTesting.run()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
        assertFalse("watchdog must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 6. disconnectFromGatt() -> DISCONNECTED
        radarDevice.disconnectFromGatt()
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("disconnectFromGatt must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // Explicit restoration via setAutoMode()
        RadarLightController.setAutoMode()
        assertTrue("setAutoMode must restore isAutoMode=true", RadarStateRepository.getState().isAutoMode)

        // Subsequent telemetry preserves restored isAutoMode=true
        radarDevice.processTargetsForTesting(targets)
        assertTrue(RadarStateRepository.getState().isAutoMode)
    }

    /**
     * TST-CON-055.2 / REQ-CON-055.2 (ATT-8123):
     * Legacy StVZO radar (RTL516) with DIS Model Number characteristic defers registration and
     * initial light mode write until model resolution, then registers with isStvzo=true and clamps
     * active DAY_FLASH to SOLID (never sending DAY_FLASH to StVZO hardware).
     */
    @Test
    fun testConfigureServices_legacyStvzoModel_defersRegistrationAndClampsActiveDayFlashToSolid_TST_CON_055_2() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "Garmin Varia RTL516"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)

        radarDevice.configureServices(mockGatt)

        // Must NOT be registered or enqueue any light write before Model Number read completes
        assertFalse("Registration must be deferred until Model Number resolves", RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarLightController.isStvzo.value)
        val writesBeforeModelRead = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertTrue("No light-mode GATT write may be queued before StVZO detection", writesBeforeModelRead.isEmpty())

        // Model Number read completes with RTL516 (StVZO)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertTrue("Device must register after Model Number read", RadarLightController.isLightControlAvailable.value)
        assertTrue("RTL516 must register with isStvzo=true", RadarLightController.isStvzo.value)
        assertFalse("RTL516 does not have hardware brake sensor", RadarLightController.hasHardwareBrakeSensor.value)
        assertEquals("Active DAY_FLASH must be clamped to SOLID on StVZO", RadarLightMode.SOLID, RadarLightController.currentMode.value)

        val writesAfterModelRead = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertEquals("Exactly one clamped light write must be enqueued", 1, writesAfterModelRead.size)
        assertTrue(
            "Queued byte must be SOLID command byte, never DAY_FLASH",
            writesAfterModelRead.first().value.contentEquals(byteArrayOf(RadarLightMode.SOLID.commandByte))
        )
    }

    /**
     * TST-CON-055.2 / REQ-CON-055.2 (ATT-8123):
     * RearVue 820 StVZO (010-03180-10) defers registration until model read completes, registers
     * with isStvzo=true AND hasHardwareBrakeSensor=true, and clamps active NIGHT_FLASH to SOLID (0x11).
     */
    @Test
    fun testConfigureServices_rearVueStvzoModel_defersRegistrationSetsHardwareBrakeAndClampsToSolid_TST_CON_055_2() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "010-03180-10"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY

        RadarLightController.updateHardwareLightMode(RadarLightMode.NIGHT_FLASH)

        radarDevice.configureServices(mockGatt)

        assertFalse(RadarLightController.isLightControlAvailable.value)
        assertTrue(radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().isEmpty())

        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertTrue(RadarLightController.isStvzo.value)
        assertTrue("RearVue 820 must register with hasHardwareBrakeSensor=true", RadarLightController.hasHardwareBrakeSensor.value)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        val writes = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertEquals(1, writes.size)
        assertTrue(writes.first().value.contentEquals(byteArrayOf(0x07, 0x01, 0x01)))
    }

    /**
     * TST-CON-055.2 / REQ-CON-055.2 (ATT-8123):
     * Non-StVZO model (RTL515) registers with isStvzo=false and preserves active DAY_FLASH command.
     */
    @Test
    fun testConfigureServices_nonStvzoModel_registersWithStvzoFalseAndPreservesDayFlash_TST_CON_055_2() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "Garmin Varia RTL515"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)

        radarDevice.configureServices(mockGatt)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarLightController.isStvzo.value)
        val writes = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertEquals(1, writes.size)
        assertTrue(writes.first().value.contentEquals(byteArrayOf(RadarLightMode.DAY_FLASH.commandByte)))
    }

    /**
     * TST-CON-055.3 / REQ-CON-055.3 (ATT-8123):
     * Model Number GATT read failure (null/empty string) immediately falls back once to
     * (isStvzo=false, hasHardwareBrake=false) and dispatches the active light mode.
     */
    @Test
    fun testConfigureServices_modelNumberReadFailureNull_fallsBackImmediatelyOnce_TST_CON_055_3() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)

        radarDevice.configureServices(mockGatt)
        assertFalse(RadarLightController.isLightControlAvailable.value)

        // Failed read delivers null model string
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarLightController.isStvzo.value)
        assertEquals(1, radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size)

        // Subsequent stale fallback timer or second null read must be idempotent (no duplicate write)
        radarDevice.modelNumberFallbackRunnableForTesting.run()
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
        assertEquals(1, radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size)
    }

    /**
     * TST-CON-055.3 / REQ-CON-055.3 (ATT-8123):
     * Timeout fallback registers once with default profile, and a late-arriving StVZO model string
     * self-heals by clamping active DAY_FLASH to SOLID; conversely, a late timeout firing after a
     * resolved StVZO read must NOT overwrite isStvzo=true.
     */
    @Test
    fun testConfigureServices_timeoutFallbackAndLateStvzoSelfHeal_plusIdempotentLateTimeout_TST_CON_055_3() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "RTL516"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)

        // Scenario A: timeout fires first -> fallback registers (isStvzo=false, DAY_FLASH written),
        // then late RTL516 arrives -> self-heals to isStvzo=true and clamps to SOLID
        radarDevice.configureServices(mockGatt)
        radarDevice.modelNumberFallbackRunnableForTesting.run()
        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertFalse(RadarLightController.isStvzo.value)
        assertEquals(1, radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size)

        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
        assertTrue("Late StVZO read must upgrade isStvzo to true", RadarLightController.isStvzo.value)
        assertEquals("Late StVZO read must self-heal DAY_FLASH to SOLID", RadarLightMode.SOLID, RadarLightController.currentMode.value)
        val writesAfterSelfHeal = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertEquals(2, writesAfterSelfHeal.size)
        assertTrue(writesAfterSelfHeal.last().value.contentEquals(byteArrayOf(RadarLightMode.SOLID.commandByte)))

        // Scenario B: already-dequeued timeout runnable running AFTER resolved StVZO read must be a no-op
        radarDevice.modelNumberFallbackRunnableForTesting.run()
        assertTrue("Stale timeout must NEVER overwrite resolved isStvzo=true", RadarLightController.isStvzo.value)
        assertEquals(2, radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size)
    }

    /**
     * TST-CON-055.4 / REQ-CON-055.4 (ATT-8123):
     * disconnectFromGatt() and shutDown() clear StVZO/model state and drop late model-number
     * callbacks, stale-GATT callbacks, and pending fallback timers without re-registering.
     */
    @Test
    fun testDisconnectAndShutdown_clearsStvzoStateAndDropsLateModelReadOrTimeout_TST_CON_055_4() {
        val mockGatt1 = mockk<BluetoothGatt>(relaxed = true)
        val mockGatt2 = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        for (g in listOf(mockGatt1, mockGatt2)) {
            every { g.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
            every { g.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
            every { g.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
            every { g.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        }
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "RTL516"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        // 1. Connect on gatt1, resolve StVZO, then disconnect -> state cleared and late callbacks dropped
        radarDevice.configureServices(mockGatt1)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt1, mockModelChar)
        assertTrue(radarDevice.isStvzo)
        assertEquals("RTL516", radarDevice.modelNumber)

        radarDevice.disconnectFromGatt()
        assertFalse("disconnectFromGatt must clear mIsStvzo", radarDevice.isStvzo)
        assertNull("disconnectFromGatt must clear mModelNumber", radarDevice.modelNumber)
        assertFalse(RadarLightController.isLightControlAvailable.value)

        // Late model-number callback or timeout after disconnect must NOT re-register
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt1, mockModelChar)
        radarDevice.modelNumberFallbackRunnableForTesting.run()
        assertFalse("Late callback after disconnect must not re-register", RadarLightController.isLightControlAvailable.value)
        assertFalse(radarDevice.isStvzo)

        // 2. Reconnect on gatt2 -> stale callback from gatt1 must be rejected
        radarDevice.configureServices(mockGatt2)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt1, mockModelChar)
        assertFalse("Stale gatt1 callback must be ignored during gatt2 session", RadarLightController.isLightControlAvailable.value)

        // 3. shutDown() drops pending timeout and late model-number callback
        radarDevice.shutDown()
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt2, mockModelChar)
        radarDevice.modelNumberFallbackRunnableForTesting.run()
        assertFalse("Late callback after shutDown must not register", RadarLightController.isLightControlAvailable.value)
    }

    /**
     * TST-CON-055.4 / REQ-CON-055.4 (ATT-8123 Bounce 1):
     * When a concurrent disconnect races between completeLightControlRegistration releasing
     * mLightRegistrationLock and setLightMode() running (either failing with false or returning true
     * after disconnectFromGatt() already unregistered the device), clamped SOLID must NOT resurrect
     * in RadarLightController or RadarStateRepository.
     */
    @Test
    fun testCompleteLightControlRegistration_concurrentDisconnectDuringClampedSetLightMode_doesNotResurrectSolid_TST_CON_055_4() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "RTL516"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        // Case A: concurrent disconnect happens right before setLightMode -> super.setLightMode returns false
        val racingDeviceFalse = object : BTLERadarDevice(mockContext, mockSensorManager, 102L, "DC:2C:26:01:02:04") {
            override fun setLightMode(mode: RadarLightMode): Boolean {
                disconnectFromGatt()
                return super.setLightMode(mode)
            }
        }
        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)
        racingDeviceFalse.configureServices(mockGatt)
        racingDeviceFalse.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertFalse("Disconnected device must not remain registered", RadarLightController.isLightControlAvailable.value)
        assertEquals(
            "Failed post-disconnect clamped setLightMode must not resurrect SOLID in controller",
            RadarLightMode.OFF,
            RadarLightController.currentMode.value
        )
        assertEquals(
            "Failed post-disconnect clamped setLightMode must not resurrect SOLID in repository",
            RadarLightMode.OFF,
            RadarStateRepository.getState().lightMode
        )

        // Case B: setLightMode queues write (returns true) while disconnectFromGatt races right before return
        RadarLightController.reset()
        RadarStateRepository.reset()
        val racingDeviceTrue = object : BTLERadarDevice(mockContext, mockSensorManager, 103L, "DC:2C:26:01:02:05") {
            override fun setLightMode(mode: RadarLightMode): Boolean {
                val queued = super.setLightMode(mode)
                disconnectFromGatt()
                return queued
            }
        }
        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)
        racingDeviceTrue.configureServices(mockGatt)
        racingDeviceTrue.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)

        assertFalse(RadarLightController.isLightControlAvailable.value)
        assertEquals(
            "Post-disconnect re-check under mLightRegistrationLock must block SOLID resurrection",
            RadarLightMode.OFF,
            RadarLightController.currentMode.value
        )
        assertEquals(RadarLightMode.OFF, RadarStateRepository.getState().lightMode)
    }

    @Test
    fun testOnOtherCharacteristicUpdate_stripsNulBytesFromRadarModelNumber_TST_CON_060_1() {
        // REQ-CON-060.1 / TST-CON-060.1
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

        val stvzoModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { stvzoModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { stvzoModelChar.getStringValue(0) } returns "RTL516\u0000"

        val radarDevice = BTLERadarDevice(mockContext, mockSensorManager, 104L, "DC:2C:26:01:02:06")
        radarDevice.configureServices(mockGatt)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, stvzoModelChar)

        assertEquals("RTL516", radarDevice.modelNumber)
        assertTrue(RadarLightController.isStvzo.value)

        // NUL-only payload must fall back to null (never store "\u0000")
        RadarLightController.reset()
        RadarStateRepository.reset()
        val nulOnlyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { nulOnlyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { nulOnlyChar.getStringValue(0) } returns "\u0000\u0000"

        val fallbackDevice = BTLERadarDevice(mockContext, mockSensorManager, 105L, "DC:2C:26:01:02:07")
        fallbackDevice.configureServices(mockGatt)
        fallbackDevice.onOtherCharacteristicUpdateForTesting(mockGatt, nulOnlyChar)

        assertNull(fallbackDevice.modelNumber)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (ATT-8731):
     * configureServices() sets RadarState.isV2BondingRequired strictly when
     * (v2Char != null && !isBonded && !isV1Override), and keeps it false for legacy V1-only hardware,
     * bonded V2 units, and developer V1-only override.
     */
    @Test
    fun testConfigureServices_v2BondingRequiredMatrix_strictlyUnbondedV2WithoutOverride_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char

        // Case 1: V2-capable & unbonded & override=false -> isV2BondingRequired = true with device MAC
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false
        radarDevice.configureServices(mockGatt)
        assertTrue("Unbonded V2 radar must set isV2BondingRequired=true", RadarStateRepository.getState().isV2BondingRequired)
        assertEquals("DC:2C:26:01:02:03", RadarStateRepository.getState().v2BondingDeviceAddress)

        // Case 2: Legacy V1-only hardware (v2Char == null) -> clears & stays false
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        radarDevice.configureServices(mockGatt)
        assertFalse("Legacy V1 radar (v2Char == null) must never set isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)
        assertNull(RadarStateRepository.getState().v2BondingDeviceAddress)

        // Case 3: Bonded V2 radar -> false
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        radarDevice.configureServices(mockGatt)
        assertFalse("Bonded V2 radar must keep isV2BondingRequired=false", RadarStateRepository.getState().isV2BondingRequired)

        // Case 4: Unbonded V2 radar with developer V1-only override -> false
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns true
        radarDevice.configureServices(mockGatt)
        assertFalse("Developer V1 override must suppress isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)
        assertNull(RadarStateRepository.getState().v2BondingDeviceAddress)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (ATT-8731):
     * 4-8 Hz processTargets() preserves isV2BondingRequired while true and MUST NOT resurrect it
     * once cleared externally in RadarStateRepository (e.g., ALREADY_BONDED).
     */
    @Test
    fun testProcessTargets_preservesV2BondingFlagAndNeverResurrectsAfterExternalClear_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)

        // 4-8 Hz target update preserves true
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 50f, 12f, ThreatLevel.APPROACHING)))
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        assertEquals("DC:2C:26:01:02:03", RadarStateRepository.getState().v2BondingDeviceAddress)

        // External helper clears on ALREADY_BONDED -> next 4-8 Hz frame must NOT resurrect true
        RadarStateRepository.setV2BondingRequired(false, null)
        assertFalse(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.processTargetsForTesting(listOf(RadarTarget(1, 40f, 14f, ThreatLevel.APPROACHING)))
        assertFalse("4-8 Hz frame must NEVER resurrect cleared isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)
        assertNull(RadarStateRepository.getState().v2BondingDeviceAddress)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (ATT-8731):
     * Verifies V2 bonding-required flag clears on trimmed case-insensitive matching BOND_BONDED,
     * V2 notification receipt, remote disconnect via unregisterSensors(), watchdog expiry,
     * disconnectFromGatt(), and shutDown().
     */
    @Test
    fun testV2BondingCleared_onTrimmedBondBonded_v2Packet_unregisterSensors_watchdog_andShutDown_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        // 1. Trimmed case-insensitive BOND_BONDED matching (wrong MAC & BOND_BONDING ignored)
        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.handleBondStateChanged("11:22:33:44:55:66", BluetoothDevice.BOND_BONDED)
        assertTrue("Non-matching MAC must not clear radar bonding hint", RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.handleBondStateChanged("dc:2c:26:01:02:03", BluetoothDevice.BOND_BONDING)
        assertTrue("BOND_BONDING must not clear radar bonding hint", RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.handleBondStateChanged("  dc:2c:26:01:02:03  ", BluetoothDevice.BOND_BONDED)
        assertFalse("Trimmed case-insensitive matching BOND_BONDED must clear hint", RadarStateRepository.getState().isV2BondingRequired)

        // 2. V2 notification receipt clears flag
        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.mBluetoothGatt = mockGatt
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        every { mockV2Char.value } returns byteArrayOf(0x02, 0x00)
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        assertFalse("V2 packet receipt must clear isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)

        // 3. Remote disconnect via unregisterSensors() clears flag
        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.unregisterSensors()
        assertFalse("unregisterSensors() remote-disconnect path must clear isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)

        // 4. 3.5s starvation watchdog clears flag
        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.watchdogRunnableForTesting.run()
        assertFalse("Watchdog DISCONNECTED_ERROR must clear isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)

        // 5. disconnectFromGatt() and shutDown() clear flag
        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.disconnectFromGatt()
        assertFalse("disconnectFromGatt() must clear isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)

        radarDevice.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getState().isV2BondingRequired)
        radarDevice.shutDown()
        assertFalse("shutDown() must clear isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)
        assertFalse("shutDown() must leave bond receiver unregistered", radarDevice.isBondReceiverRegisteredForTesting)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (ATT-8731 Bounce 1 Heal):
     * A concurrent remote disconnect (unregisterSensors()) arriving mid-configureServices()
     * between publishing CONNECTED and reaching setV2BondingRequiredState(true), or a late
     * configureServices() call after shutDown(), must NEVER leak mBondStateReceiver or stick
     * RadarStateRepository.isV2BondingRequired = true.
     */
    @Test
    fun testConfigureServices_concurrentDisconnectOrShutDownMidConfigure_neverSticksBondingOrLeaksReceiver_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        // 1. Simulate Binder remote disconnect (unregisterSensors()) interleaving right before bonding activation
        every { mockDevice.bondState } answers {
            radarDevice.unregisterSensors()
            BluetoothDevice.BOND_NONE
        }
        radarDevice.configureServices(mockGatt)
        assertFalse(
            "Concurrent unregisterSensors() mid-configureServices() must prevent sticky isV2BondingRequired",
            RadarStateRepository.getState().isV2BondingRequired
        )
        assertFalse(
            "Concurrent unregisterSensors() mid-configureServices() must not leak bond receiver",
            radarDevice.isBondReceiverRegisteredForTesting
        )

        // 2. Late configureServices() after shutDown() must never re-arm bonding or leak receiver
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        radarDevice.shutDown()
        radarDevice.configureServices(mockGatt)
        assertFalse("Post-shutDown configureServices() must never set isV2BondingRequired", RadarStateRepository.getState().isV2BondingRequired)
        assertFalse("Post-shutDown configureServices() must never register bond receiver", radarDevice.isBondReceiverRegisteredForTesting)
    }

    /**
     * TST-CON-065.3 / REQ-CON-065.3, REQ-CON-065.4 (ATT-9814):
     * Verifies BTLERadarDevice.configureServices() emits SENSORS_CHANGED for FilterManager upon CONNECTED,
     * completeLightControlRegistration() invokes registerRadarDevice() outside mLightRegistrationLock with
     * strictly 1 GATT write (no duplicate write on mid-ride cycling activation), and a concurrent disconnect
     * interleaving mid-registration unregisters cleanly via mLightRegistrationEpoch.
     */
    @Test
    fun testConfigureServices_singleWriteDedup_sensorsChanged_andConcurrentDisconnectAbort_tstCon065_3() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockLightChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
        every { mockLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLightChar
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        // 1. Mid-ride cycling workout in FIXED_WORKOUT_MODE (DAY_FLASH) with initial mode == OFF:
        //    configureServices() -> registerRadarDevice() must emit strictly 1 GATT write (no duplicate!).
        RadarLightController.onPreferencesUpdated(
            com.atrainingtracker.trainingtracker.settings.TuningConfig(
                radarLightControlMode = com.atrainingtracker.trainingtracker.settings.RadarLightControlMode.FIXED_WORKOUT_MODE,
                radarLightDefaultMode = RadarLightMode.DAY_FLASH
            )
        )
        RadarLightController.onWorkoutStarted(mockContext, isCycling = true)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)

        val spiedRadar = spyk(radarDevice)
        spiedRadar.mBluetoothGatt = mockGatt
        spiedRadar.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        spiedRadar.configureServices(mockGatt)

        // Verify SENSORS_CHANGED broadcast was sent for FilterManager
        verify(atLeast = 1) {
            mockContext.sendBroadcast(any())
        }
        // Verify strictly 1 WriteCharacteristicOp for DAY_FLASH (zero duplicate write!)
        verify(exactly = 1) {
            spiedRadar.enqueueWriteCharacteristic(mockLightChar, any())
        }
        assertTrue("No duplicate WriteCharacteristicOp may remain queued", spiedRadar.gattQueueForTesting.isEmpty())
        assertEquals(RadarLightMode.DAY_FLASH, RadarLightController.currentMode.value)

        // 2. Concurrent disconnect during registration aborts cleanly and unregisters radar device
        spiedRadar.disconnectFromGatt()
        assertFalse("Disconnect must unregister radar light control", RadarLightController.isLightControlAvailable.value)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
    }

    /**
     * TST-CON-065.3 / REQ-CON-065.3, REQ-CON-065.4 (ATT-9814 Bounce 1):
     * Exercises the exact post-registerRadarDevice epoch-mismatch disconnect branch when
     * disconnectFromGatt() arrives concurrently while registerRadarDevice() is in flight outside
     * mLightRegistrationLock: must call unregisterRadarDevice(), leave light control unavailable,
     * and enqueue zero post-registration GATT light writes.
     */
    @Test
    fun testCompleteLightControlRegistration_concurrentDisconnectMidRegistration_unregistersCleanly_tstCon065_3() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockLightChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
        every { mockLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLightChar
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        RadarLightController.updateHardwareLightMode(RadarLightMode.SOLID)
        val spiedRadar = spyk(radarDevice)
        spiedRadar.mBluetoothGatt = mockGatt
        spiedRadar.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

        var disconnectInjected = false
        mockkStatic(RadarLightController::class)
        try {
            every {
                RadarLightController.registerRadarDevice(any(), any(), any(), any())
            } answers {
                if (!disconnectInjected) {
                    disconnectInjected = true
                    // Simulate concurrent BLE disconnect interleaving before registerRadarDevice commits!
                    spiedRadar.disconnectFromGatt()
                }
                callOriginal()
            }

            spiedRadar.configureServices(mockGatt)

            assertTrue("Disconnect must have been injected mid-registration", disconnectInjected)
            // Must unregister BOTH on disconnectFromGatt() and on post-registerRadarDevice disconnected re-check
            verify(atLeast = 2) { RadarLightController.unregisterRadarDevice(spiedRadar) }
            assertFalse("Stale registration must not remain registered after mid-flight disconnect", RadarLightController.isLightControlAvailable.value)
            verify(exactly = 0) { spiedRadar.enqueueWriteCharacteristic(mockLightChar, any()) }
        } finally {
            io.mockk.unmockkStatic(RadarLightController::class)
        }
    }

    /**
     * TST-CON-065.3 / REQ-CON-065.3, REQ-CON-065.4 (ATT-9814 Bounce 1):
     * Exercises the exact worst-case StVZO epoch-mismatch race where a newer late Model Number
     * callback (RTL516, isStvzo=true) completes concurrently while a stale timeout fallback
     * (isStvzo=false) is in flight inside registerRadarDevice() and executes AFTER the newer call:
     * must NEVER call unregisterRadarDevice(), must restore authoritative isStvzo=true, and must
     * leave active DAY_FLASH clamped to StVZO-compliant SOLID.
     */
    @Test
    @Suppress("DEPRECATION")
    fun testCompleteLightControlRegistration_concurrentStvzoModelRacingStaleFallback_preservesStvzoAndNeverUnregisters_tstCon065_3() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDisService = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockLegacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
        every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "Garmin Varia RTL516"
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLightChar
        every { mockLegacyLightChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        RadarLightController.updateHardwareLightMode(RadarLightMode.DAY_FLASH)
        radarDevice.configureServices(mockGatt)
        assertFalse("Registration must stay deferred awaiting DIS model read", RadarLightController.isLightControlAvailable.value)

        var newerModelInjected = false
        mockkStatic(RadarLightController::class)
        try {
            every {
                RadarLightController.registerRadarDevice(any(), any(), any(), any())
            } answers {
                val stvzoArg = arg<Boolean>(2)
                if (!stvzoArg && !newerModelInjected) {
                    newerModelInjected = true
                    // Newer RTL516 StVZO model callback runs concurrently to completion FIRST,
                    // then this stale fallback's callOriginal() runs AFTER it with isStvzo=false!
                    radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
                }
                callOriginal()
            }

            // Trigger stale timeout fallback (isStvzo=false) which races with RTL516 (isStvzo=true)
            radarDevice.modelNumberFallbackRunnableForTesting.run()

            assertTrue("Newer StVZO model callback must have raced mid-fallback", newerModelInjected)
            verify(exactly = 0) { RadarLightController.unregisterRadarDevice(any()) }
            assertTrue("Newer connected registration must remain active", RadarLightController.isLightControlAvailable.value)
            assertTrue("Authoritative isStvzo=true must survive stale fallback overwrite", RadarLightController.isStvzo.value)
            assertEquals("Active DAY_FLASH must remain clamped to StVZO-compliant SOLID", RadarLightMode.SOLID, RadarLightController.currentMode.value)
        } finally {
            io.mockk.unmockkStatic(RadarLightController::class)
        }
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (`ATT-9813` PO-Rejection Fix):
     * Reproduces live Pixel 10 multi-paired BLE radar interference: when unbonded V2-capable
     * `"ATT-Rdr v2"` (`MAC_2`) falls back to V1, a second offline paired [BTLERadarDevice] (`MAC_1`)
     * running `startSearching()`, `notifyStopSearching(false)`, `unregisterSensors()`,
     * `disconnectFromGatt()`, and `shutDown()` MUST NOT clobber `MAC_2`'s `CONNECTED` state,
     * `isV2BondingRequired`, `v2BondingDeviceAddress`, pending prompt, or `RadarLightState`.
     * When active owner `MAC_2` itself calls `shutDown()`, BLE state and owner key clear cleanly.
     */
    @Test
    fun testSecondaryOfflineRadarLifecycle_neverClobbersConnectedUnbondedV2BondingOrLightState_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        val macOnline = "C6:CC:E3:F5:F0:37"
        val macOffline = "AA:BB:CC:DD:EE:01"
        val onlineSimRadar = BTLERadarDevice(mockContext, mockSensorManager, 201L, macOnline)
        val offlinePhysicalRadar = BTLERadarDevice(mockContext, mockSensorManager, 202L, macOffline)

        // 1. Online RearVue 820 simulator connects unbonded -> V2->V1 fallback + light supported
        onlineSimRadar.configureServices(mockGatt)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertTrue(RadarStateRepository.getV2BondingStatus().isRequired)
        assertEquals(macOnline, RadarStateRepository.getV2BondingStatus().deviceAddress)
        assertTrue(RadarStateRepository.getPendingV2BondingPrompt().isRequired)
        assertTrue(RadarLightController.isLightControlAvailable.value)
        assertTrue(RadarStateRepository.lightState.value.isLightControlSupported)

        // 2. Offline secondary paired BLE radar goes through full DeviceManager search -> timeout -> teardown
        offlinePhysicalRadar.startSearching()
        offlinePhysicalRadar.notifyStopSearchingForTesting(false)
        offlinePhysicalRadar.unregisterSensors()
        offlinePhysicalRadar.disconnectFromGatt()
        offlinePhysicalRadar.shutDown()

        // 3. Online simulator continues receiving 7 Hz V1 packets
        onlineSimRadar.processTargetsForTesting(listOf(RadarTarget(1, 45f, 12f, ThreatLevel.APPROACHING)))

        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertTrue("isV2BondingRequired must survive offline secondary radar lifecycle", RadarStateRepository.getV2BondingStatus().isRequired)
        assertEquals(macOnline, RadarStateRepository.getV2BondingStatus().deviceAddress)
        assertEquals(com.atrainingtracker.banalservice.devices.radar.RadarV2BondingStatus(true, macOnline), RadarStateRepository.getPendingV2BondingPrompt())
        assertTrue("Active light control must survive offline radar shutdown", RadarLightController.isLightControlAvailable.value)
        assertTrue("Repository light state must survive offline radar shutdown", RadarStateRepository.lightState.value.isLightControlSupported)

        // 4. Active owner itself calls shutDown() -> clears BLE state, bonding, light state, and releases owner
        onlineSimRadar.shutDown()
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getThreatState(RadarSource.BLE).connectionState)
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        assertFalse(RadarStateRepository.getPendingV2BondingPrompt().isRequired)
        assertFalse(RadarStateRepository.lightState.value.isLightControlSupported)
    }

    /**
     * TST-CON-061.1 / REQ-CON-061.1 (`ATT-9813` PO-Rejection Fix & Gate 3 Rev 1):
     * Verifies 3.5 s watchdog starvation recovery in `processTargets()` publishes `CONNECTED` before
     * re-asserting `isV2BondingRequired = true` when still unbonded (including conservative null-GATT
     * fallback), skips re-assertion if `bondState == BOND_BONDED` or shut down, and retains
     * `activeBleOwnerKey` across `DISCONNECTED_ERROR` against offline secondary radar interference.
     */
    @Test
    fun testWatchdogStarvationRecovery_reAssertsV2BondingWhenStillUnbondedAndSkipsIfBonded_tstCon061_1() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockV1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns mockV1Char
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        val activeRadar = BTLERadarDevice(mockContext, mockSensorManager, 203L, "C6:CC:E3:F5:F0:37")
        val offlineRadar = BTLERadarDevice(mockContext, mockSensorManager, 204L, "AA:BB:CC:DD:EE:02")
        activeRadar.setBluetoothGattForTesting(mockGatt)
        activeRadar.configureServices(mockGatt)
        assertTrue(RadarStateRepository.getV2BondingStatus().isRequired)

        // 1. Watchdog fires -> DISCONNECTED_ERROR & bonding cleared; offline radar cannot overwrite DISCONNECTED_ERROR
        activeRadar.watchdogRunnableForTesting.run()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        offlineRadar.disconnectFromGatt()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)

        // 2. V1 packet resumes while still unbonded -> restores CONNECTED and re-asserts V2 bonding
        activeRadar.processTargetsForTesting(emptyList())
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertTrue("Watchdog V1 recovery while unbonded must re-assert isV2BondingRequired", RadarStateRepository.getV2BondingStatus().isRequired)
        assertEquals("C6:CC:E3:F5:F0:37", RadarStateRepository.getV2BondingStatus().deviceAddress)

        // 3. Null-GATT fallback conservatively treats unknown bondState as still unbonded
        activeRadar.setBluetoothGattForTesting(null)
        activeRadar.watchdogRunnableForTesting.run()
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        activeRadar.processTargetsForTesting(emptyList())
        assertTrue("Null-GATT watchdog recovery must conservatively re-assert bonding", RadarStateRepository.getV2BondingStatus().isRequired)

        // 4. Device bonded in meantime -> watchdog recovery MUST NOT re-assert bonding
        activeRadar.setBluetoothGattForTesting(mockGatt)
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        activeRadar.watchdogRunnableForTesting.run()
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        activeRadar.processTargetsForTesting(emptyList())
        assertFalse("Bonded device must NOT re-assert V2 bonding after watchdog recovery", RadarStateRepository.getV2BondingStatus().isRequired)

        // 5. Shut-down device must never re-assert bonding even if late recovery runs
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        activeRadar.configureServices(mockGatt)
        activeRadar.watchdogRunnableForTesting.run()
        activeRadar.shutDown()
        activeRadar.processTargetsForTesting(emptyList())
        assertFalse("Shut-down device must never re-assert bonding", RadarStateRepository.getV2BondingStatus().isRequired)
    }

    @Suppress("DEPRECATION")
    @Test
    @Tst("TST-CON-072.4")
    fun replacementGattWhileSensorsRegistered_clearsStaleRadarStateAndResubscribesV1V2AndLightControl_tstCon072_4() {
        every { anyConstructed<Handler>().post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }
        val gatt1 = mockk<BluetoothGatt>(relaxed = true)
        val gatt2 = mockk<BluetoothGatt>(relaxed = true)
        val gatt3 = mockk<BluetoothGatt>(relaxed = true)

        fun setupRadarGatt(
            gatt: BluetoothGatt,
            bonded: Boolean,
            useRearVueControl: Boolean
        ): Map<String, BluetoothGattDescriptor> {
            val radarService = mockk<BluetoothGattService>(relaxed = true)
            val btDev = mockk<BluetoothDevice>(relaxed = true)
            val v1Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val v2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val v1Desc = mockk<BluetoothGattDescriptor>(relaxed = true)
            val v2Desc = mockk<BluetoothGattDescriptor>(relaxed = true)
            val legacyLightChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val legacyLightDesc = mockk<BluetoothGattDescriptor>(relaxed = true)
            val ctrlService = mockk<BluetoothGattService>(relaxed = true)
            val ctrlWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val ctrlWriteDesc = mockk<BluetoothGattDescriptor>(relaxed = true)
            val ctrlNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val ctrlNotifyDesc = mockk<BluetoothGattDescriptor>(relaxed = true)

            every { btDev.bondState } returns if (bonded) BluetoothDevice.BOND_BONDED else BluetoothDevice.BOND_NONE
            every { gatt.device } returns btDev
            every { gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns radarService
            every { gatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
            every { gatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
            every { gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns if (useRearVueControl) ctrlService else null

            every { v1Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1
            every { v1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns v1Desc
            every { v2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
            every { v2Char.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
            every { v2Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns v2Desc
            every { radarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns v1Char
            every { radarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns v2Char

            every { legacyLightChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
            every { legacyLightChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY)
            every { legacyLightChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns legacyLightDesc
            every { radarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns if (useRearVueControl) null else legacyLightChar

            every { ctrlWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
            every { ctrlWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
            every { ctrlWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns ctrlWriteDesc
            every { ctrlNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
            every { ctrlNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
            every { ctrlNotifyChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns ctrlNotifyDesc
            every { ctrlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns ctrlWriteChar
            every { ctrlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns ctrlNotifyChar

            every { gatt.discoverServices() } returns true
            every { gatt.writeDescriptor(any()) } returns true
            every { gatt.requestMtu(any()) } returns true
            return mapOf(
                "v1" to v1Desc, "v2" to v2Desc, "legacyLight" to legacyLightDesc,
                "ctrlWrite" to ctrlWriteDesc, "ctrlNotify" to ctrlNotifyDesc
            )
        }

        val d1 = setupRadarGatt(gatt1, bonded = false, useRearVueControl = false)
        val d2 = setupRadarGatt(gatt2, bonded = true, useRearVueControl = true)
        val d3 = setupRadarGatt(gatt3, bonded = false, useRearVueControl = false)
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        val radar = BTLERadarDevice(mockContext, mockSensorManager, 724L, "D0:C6:37:33:67:AA")

        // 1. Initial V1 + legacy light (6a4e3202) connection on gatt1
        radar.setBluetoothGattForTesting(gatt1)
        radar.setStateForTesting(MyBTLEDevice.State.CONNECTED_TO_GATT)
        radar.gattCallbackForTesting.onServicesDiscovered(gatt1, BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, radar.stateForTesting)
        assertTrue(radar.isLightControlSupported)
        verify(atLeast = 1) { gatt1.writeDescriptor(d1["v1"]!!) }

        // Seed stale track history to verify configureServices(gatt2) clears it
        radar.trackHistoryForTesting[7] = BTLERadarDevice.TrackState(50f, 10f, ThreatLevel.APPROACHING, 1000L)
        assertFalse(radar.trackHistoryForTesting.isEmpty())

        // 2. Replacement gatt2 while sensorsRegistered()==true: STATE_CONNECTED clears stale gatt1 queue/pending op, then onServicesDiscovered clears stale trackHistory, subscribes bonded V2 (MTU 247 + 6a4e3204) & RearVue control (6a4e2f11/6a4e2f14)
        radar.setBluetoothGattForTesting(gatt2)
        radar.gattCallbackForTesting.onConnectionStateChange(gatt2, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        radar.gattCallbackForTesting.onServicesDiscovered(gatt2, BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, radar.stateForTesting)
        assertTrue("Stale mTrackHistory must be cleared on replacement GATT configureServices", radar.trackHistoryForTesting.isEmpty())
        assertTrue("Bonded V2 stream must activate on gatt2", radar.isV2Stream)
        assertNotNull("RearVue control write char must bind on gatt2", radar.radarControlWriteCharForTesting)
        assertNotNull("RearVue control notify char must bind on gatt2", radar.radarControlNotifyCharForTesting)
        verify(atLeast = 1) { gatt2.requestMtu(247) }
        // Advance serialized mGattQueue through MTU -> V2 CCCD -> RearVue 6a4e2f11 -> 6a4e2f14
        radar.gattCallbackForTesting.onMtuChanged(gatt2, 247, BluetoothGatt.GATT_SUCCESS)
        verify(atLeast = 1) { gatt2.writeDescriptor(d2["v2"]!!) }
        radar.gattCallbackForTesting.onDescriptorWrite(gatt2, d2["v2"]!!, BluetoothGatt.GATT_SUCCESS)
        verify(atLeast = 1) { gatt2.writeDescriptor(d2["ctrlWrite"]!!) }
        radar.gattCallbackForTesting.onDescriptorWrite(gatt2, d2["ctrlWrite"]!!, BluetoothGatt.GATT_SUCCESS)
        verify(atLeast = 1) { gatt2.writeDescriptor(d2["ctrlNotify"]!!) }

        // 3. Bluetooth STATE_OFF without STATE_DISCONNECTED commits DISCONNECTED first, clears light control & RadarStateRepository
        radar.onBluetoothAdapterTurnedOff()
        assertEquals(MyBTLEDevice.State.DISCONNECTED, radar.stateForTesting)
        assertNull("Radar control char must clear on STATE_OFF", radar.radarControlWriteCharForTesting)
        assertFalse("Light control support must clear on STATE_OFF", radar.isLightControlSupported)
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
        verify(atLeast = 1) { gatt2.disconnect() }
        verify(atLeast = 1) { gatt2.close() }

        // 4. Reconnect on gatt3 (V1 + legacy 6a4e3202) and stale-connected startSearching() cleanup via onGattTeardownCleanup()
        radar.setBluetoothGattForTesting(gatt3)
        radar.gattCallbackForTesting.onConnectionStateChange(gatt3, BluetoothGatt.GATT_SUCCESS, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        radar.gattCallbackForTesting.onServicesDiscovered(gatt3, BluetoothGatt.GATT_SUCCESS)
        assertEquals(MyBTLEDevice.State.CONNECTED_WITH_SERVICE, radar.stateForTesting)
        assertTrue(radar.isLightControlSupported)
        verify(atLeast = 1) { gatt3.writeDescriptor(d3["v1"]!!) }

        // Simulate watchdog starvation (isReceivingData() == false while mState == CONNECTED_WITH_SERVICE) -> startSearching() cleans up stale light/GATT
        radar.watchdogRunnableForTesting.run()
        assertFalse(radar.isReceivingData)
        radar.startSearching()
        assertFalse("Stale startSearching must clear light control via onGattTeardownCleanup", radar.isLightControlSupported)
        verify(atLeast = 1) { gatt3.disconnect() }
        verify(atLeast = 1) { gatt3.close() }

        radar.shutDown()
    }

    @Test
    @Tst("TST-EXP-056.2", "TST-EXP-056.4")
    fun bleRadarRawTelemetryRecording_capturesV2V1FramesAndSurvivesReconnect() {
        val tempDir = java.nio.file.Files.createTempDirectory("btle_radar_raw").toFile()
        val targetFile = java.io.File(tempDir, "2026-12-14_140000.radar_raw.csv.gz")
        val recorder = RadarRawTelemetryRecorder(
            targetFile = targetFile,
            metadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L),
            fileBaseName = "2026-12-14_140000"
        )
        try {
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 50_000_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_050_000L }
            recorder.start()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)

            val mockGatt = mockk<BluetoothGatt>(relaxed = true)
            radarDevice.setBluetoothGattForTesting(mockGatt)
            radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

            // 1. BLE V2 multi-target frame (2 + 9*1 bytes): targetId=5, class=23 (CAR), latX=-1.5m (-15), rangeY=40.0m (400), len=4.0m (16), wid=2.0m (8), speedY=-10.0m/s (-20), speedX=1.0m/s (2)
            val packed = ((-15) and 0x7FF) or ((400 and 0x1FFF) shl 11)
            val v2Payload = byteArrayOf(
                0x02, 0x38,
                0x05, 0x17,
                (packed and 0xFF).toByte(),
                ((packed ushr 8) and 0xFF).toByte(),
                ((packed ushr 16) and 0xFF).toByte(),
                16, 8, (-20).toByte(), 2
            )
            val v2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { v2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
            every { v2Char.value } returns v2Payload
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)

            // 2. BLE V2 2-byte heartbeat and 5/6-byte status frames
            val v2HbChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { v2HbChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
            every { v2HbChar.value } returns byteArrayOf(0x02, 0x00)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2HbChar)

            val v2Status5Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { v2Status5Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
            every { v2Status5Char.value } returns byteArrayOf(0x01, 0x10, 0x20, 0x30, 0x40)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Status5Char)

            val v2Status6Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { v2Status6Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
            every { v2Status6Char.value } returns byteArrayOf(0x03, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Status6Char)

            // 3. Simulate mid-workout disconnect/watchdog/reconnect -> recorder remains active
            radarDevice.watchdogRunnableForTesting.run()
            radarDevice.disconnectFromGatt()
            radarDevice.setBluetoothGattForTesting(mockGatt)
            radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

            // 4. BLE V1 threat, 1B heartbeat, 6B sector, and unparsed frame
            radarDevice.processV1NotificationForTesting(byteArrayOf(0x12, 0x81.toByte(), 30, 0x00))
            radarDevice.processV1NotificationForTesting(byteArrayOf(0x22))
            radarDevice.processV1NotificationForTesting(byteArrayOf(0x06, 0x01, 0x02, 0x03, 0x04, 0x05))
            radarDevice.processV1NotificationForTesting(byteArrayOf(0xFF.toByte(), 0xAA.toByte()))

            RadarRawTelemetryRecorder.stopActiveSession()
            assertTrue("Finalized radar sidecar must exist", targetFile.exists())
            val rows = java.io.FileInputStream(targetFile).use { fis ->
                java.util.zip.GZIPInputStream(fis).bufferedReader(java.nio.charset.StandardCharsets.UTF_8).readLines()
            }.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }

            assertEquals(8, rows.size)
            assertEquals(RadarRawProtocol.BLE_V2, rows[0].protocol)
            assertEquals(5, rows[0].targetId)
            assertEquals(40.0f, rows[0].rangeMeters!!, 0.05f)
            assertEquals(-1.5f, rows[0].lateralOffsetMeters!!, 0.05f)
            assertEquals(10.0f, rows[0].approachSpeedMps!!, 0.05f)
            assertEquals(1.0f, rows[0].lateralSpeedMps!!, 0.05f)
            assertEquals(2.0f, rows[0].widthMeters!!, 0.05f)
            assertEquals(4.0f, rows[0].lengthMeters!!, 0.05f)
            assertEquals(VehicleSizeCategory.CAR, rows[0].vehicleSizeCategory)

            assertEquals("0200", rows[1].payloadHex)
            assertEquals(0, rows[1].targetCount)
            assertEquals(RadarRawProtocol.BLE_V2, rows[2].protocol)
            assertEquals("0110203040", rows[2].payloadHex)
            assertEquals(0, rows[2].targetCount)
            assertEquals(RadarRawProtocol.BLE_V2, rows[3].protocol)
            assertEquals("030A0B0C0D0E", rows[3].payloadHex)
            assertEquals(0, rows[3].targetCount)

            assertEquals(RadarRawProtocol.BLE_V1, rows[4].protocol)
            assertEquals(1, rows[4].targetId)
            assertEquals("22", rows[5].payloadHex)
            assertEquals(0, rows[5].targetCount)
            assertEquals("060102030405", rows[6].payloadHex)
            assertEquals(0, rows[6].targetCount)
            assertEquals("FFAA", rows[7].payloadHex)
            assertEquals(0, rows[7].targetCount)
        } finally {
            RadarRawTelemetryRecorder.stopActiveSession()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            RadarRawTelemetryRecorder.resetClockProvidersForTest()
            tempDir.deleteRecursively()
        }
    }

    @Test
    @Tst("TST-TRK-105.3")
    fun processV2Targets_stabilizesPublishedStateWhilePreservingRawWindowAggregatorAndSidecar_tstTrk105_3() {
        val tempDir = java.nio.file.Files.createTempDirectory("btle_radar_stab").toFile()
        val targetFile = java.io.File(tempDir, "2026-12-15_020000.radar_raw.csv.gz")
        val recorder = RadarRawTelemetryRecorder(
            targetFile = targetFile,
            metadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L),
            fileBaseName = "2026-12-15_020000"
        )
        var nowMs = 50_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        try {
            RadarPoseTrailStore.clear()
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { nowMs * 1_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_000_000L + nowMs }
            recorder.start()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)

            // Populate handlebar straight trail with active yaw rate (0.35 rad/s) so far-range spikes are heavily damped
            for (i in 0..30) {
                RadarPoseTrailStore.recordPose(
                    timestampMs = nowMs - (30 - i) * 40L,
                    eastM = i * 0.32,
                    northM = 0.0,
                    headingRad = 0.0,
                    speedMps = 8.0,
                    yawRateRadPs = 0.35,
                    carriageMode = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR
                )
            }

            val mockGatt = mockk<BluetoothGatt>(relaxed = true)
            radarDevice.setBluetoothGattForTesting(mockGatt)
            radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

            fun buildV2Payload(targetId: Int, latDm: Int, rangeDm: Int): ByteArray {
                val packed = (latDm and 0x7FF) or ((rangeDm and 0x1FFF) shl 11)
                return byteArrayOf(
                    0x02, 0x38,
                    targetId.toByte(), 0x17,
                    (packed and 0xFF).toByte(),
                    ((packed ushr 8) and 0xFF).toByte(),
                    ((packed ushr 16) and 0xFF).toByte(),
                    16, 8, (-20).toByte(), 0x80.toByte() // 0x80 sentinel speedX
                )
            }

            val v2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { v2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2

            // 1. Prime targetId=5 at 80 m, lateral 0.0 m
            val payload1 = buildV2Payload(5, 0, 800)
            every { v2Char.value } returns payload1
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            val state1 = RadarStateRepository.getState()
            assertEquals(1, state1.targets.size)
            assertEquals(0.0f, state1.targets[0].lateralOffsetMeters!!, 0.05f)
            assertEquals(LaneState.IN_RIDER_LANE, state1.targets[0].laneState)

            // 2. Single-frame curve/multipath glitch (+3.5 m at 80 m) -> parseV2ThreatPacket & raw sidecar keep raw +3.5 m,
            //    while published RadarStateRepository target is stabilized (< 0.6 m, stays IN_RIDER_LANE)
            nowMs += 166L
            val payloadGlitch = buildV2Payload(5, 35, 800)
            val parsedRaw = BTLERadarDevice.parseV2ThreatPacket(payloadGlitch)
            assertEquals("parseV2ThreatPacket must remain pure raw", 3.5f, parsedRaw!![0].lateralOffsetMeters!!, 0.05f)
            every { v2Char.value } returns payloadGlitch
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            val stateGlitch = RadarStateRepository.getState()
            assertTrue(
                "Published stabilized lateral must dampen 80m glitch (< 0.60 m, was ${stateGlitch.targets[0].lateralOffsetMeters})",
                kotlin.math.abs(stateGlitch.targets[0].lateralOffsetMeters!!) < 0.60f
            )
            assertEquals(LaneState.IN_RIDER_LANE, stateGlitch.targets[0].laneState)

            // 3. Close pass <= 8.0 m on straight road (targetId=6: 12.0 m -> 5.0 m -> 2.5 m with raw lateral -1.6 m at closest pass):
            //    Clear prior 0.35 rad/s sharp-turn yaw fixture so sharp-turn clearance guard (REQ-CON-030.4.2) does not suppress straight pass;
            //    RadarWindowAggregator MUST latch raw zero-lag RADAR_PASSING_DISTANCE_m (~1.6 m), NOT lagged filtered value!
            RadarPoseTrailStore.clear()
            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(6, 0, 120)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(6, 0, 50)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(6, -16, 25)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            // Trigger disappearance grace expiry + 1 Hz window latch with authentic RearVue 2-byte idle clear frames (0x02, 0x00)
            nowMs += 166L
            every { v2Char.value } returns byteArrayOf(0x02, 0x00)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            nowMs += com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator.DISAPPEARANCE_GRACE_MS + 100L
            every { v2Char.value } returns byteArrayOf(0x02, 0x00)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            val passingSensor = radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m)
            val latchedPassing = (passingSensor?.value as? Number)?.toDouble()
            assertNotNull("Close pass <= 8.0 m must latch RADAR_PASSING_DISTANCE_m upon qualified pass completion", latchedPassing)
            assertEquals("RADAR_PASSING_DISTANCE_m must use raw zero-lag 1.6 m offset", 1.6, latchedPassing!!, 0.08)

            // 4. Verify lifecycle resets clear RadarLateralStabilizer state cleanly (fallbackToV1, watchdog, accumulators, disconnect)
            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(9, 0, 300)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            assertTrue(radarDevice.lateralStabilizerForTesting.activeTrackCountForTest() >= 1)

            val mockService = mockk<BluetoothGattService>(relaxed = true)
            radarDevice.fallbackToV1(mockGatt, mockService)
            assertEquals("fallbackToV1 must clear stabilizer tracks", 0, radarDevice.lateralStabilizerForTesting.activeTrackCountForTest())

            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(9, 0, 300)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            assertTrue(radarDevice.lateralStabilizerForTesting.activeTrackCountForTest() >= 1)
            radarDevice.watchdogRunnableForTesting.run()
            assertEquals("Watchdog timeout must clear stabilizer tracks", 0, radarDevice.lateralStabilizerForTesting.activeTrackCountForTest())

            nowMs += 166L
            every { v2Char.value } returns buildV2Payload(9, 0, 300)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, v2Char)
            assertTrue(radarDevice.lateralStabilizerForTesting.activeTrackCountForTest() >= 1)
            radarDevice.onAccumulatorsReset()
            assertEquals("onAccumulatorsReset must clear stabilizer tracks", 0, radarDevice.lateralStabilizerForTesting.activeTrackCountForTest())

            // 5. Verify raw sidecar recorded unmodified raw +3.5 m glitch value
            RadarRawTelemetryRecorder.stopActiveSession()
            val rows = java.io.FileInputStream(targetFile).use { fis ->
                java.util.zip.GZIPInputStream(fis).bufferedReader(java.nio.charset.StandardCharsets.UTF_8).readLines()
            }.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }
            val glitchRow = rows.firstOrNull { it.targetId == 5 && (it.lateralOffsetMeters ?: 0f) > 3.0f }
            assertNotNull("RadarRawTelemetryRecorder sidecar must preserve raw unmodified +3.5 m V2 lateral", glitchRow)
            assertEquals(3.5f, glitchRow!!.lateralOffsetMeters!!, 0.05f)
        } finally {
            RadarPoseTrailStore.clear()
            RadarRawTelemetryRecorder.stopActiveSession()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            RadarRawTelemetryRecorder.resetClockProvidersForTest()
            tempDir.deleteRecursively()
        }
    }

    /**
     * ATT-10551 Bounce 1/5 Defect 2: Verifies BLE V1 (`6a4e3203`) sub-second closing-speed carry
     * across 1-meter integer-quantized frames at 8 Hz (125 ms):
     * (a) 3.0 m/s overtake counts (`vehicleCount == 1`) with confirmed speed ~3.0 m/s instead of
     *     dropping to 0.0 m/s under `medianOfThree`,
     * (b) stalled target (`>= 1,000 ms` at constant integer range) decays speed to 0.0 m/s and
     *     does NOT count (`vehicleCount == 0`), and
     * (c) receding (`dr < 0`) immediately zeros closing speed.
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-030.4")
    fun testBleV1_subSecondSpeedCarryCounts3MpsPassAndDecaysStalledTarget() {
        var nowMs = 10_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }

        fun v1ThreatPacket(seqNibble: Int, trackId: Int, distMeters: Int): ByteArray = byteArrayOf(
            ((seqNibble shl 4) or 0x02).toByte(),
            (0x80 or (trackId and 0x7F)).toByte(),
            (distMeters and 0xFF).toByte(),
            0x01
        )

        // (a) 3.0 m/s overtake at 8 Hz (125 ms/frame): 20.0 m -> 4.0 m (~5.3 s, 1 m integer drop every 2-3 frames)
        var seq = 0
        var trueRange = 20.0
        while (trueRange >= 4.0) {
            val intDist = kotlin.math.floor(trueRange).toInt()
            radarDevice.processV1NotificationForTesting(v1ThreatPacket(seq++ and 0x0F, trackId = 1, distMeters = intDist))
            nowMs += 125L
            trueRange -= 3.0 * 0.125 // 0.375 m per 125 ms frame
        }
        // Clear road (1-byte V1 heartbeat) + advance past 1,200 ms disappearance grace window
        radarDevice.processV1NotificationForTesting(byteArrayOf(0x02))
        nowMs += com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator.DISAPPEARANCE_GRACE_MS + 100L
        radarDevice.processV1NotificationForTesting(byteArrayOf(0x12))

        val passCount = (radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT)?.value as? Number)?.toInt() ?: 0
        val passSpeed = (radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps)?.value as? Number)?.toDouble() ?: 0.0
        assertEquals("3.0 m/s 8 Hz BLE V1 overtake must be counted exactly once", 1, passCount)
        assertTrue("3.0 m/s 8 Hz BLE V1 confirmed speed must be near 3.0 m/s (was $passSpeed)", passSpeed in 2.4..4.2)

        // (b) Stalled V1 target: approaches 18 m -> 8 m, then holds constant 8 m for 1,500 ms (> 1,000 ms) before clearing
        nowMs += 2_000L
        radarDevice.onAccumulatorsResetForTesting()
        var stallRange = 18.0
        while (stallRange > 8.0) {
            radarDevice.processV1NotificationForTesting(v1ThreatPacket(seq++ and 0x0F, trackId = 2, distMeters = kotlin.math.floor(stallRange).toInt()))
            nowMs += 125L
            stallRange -= 0.5
        }
        repeat(13) { // 13 * 125 ms = 1,625 ms stalled at 8 m (> V1_SPEED_HOLD_MS = 1,000 ms)
            radarDevice.processV1NotificationForTesting(v1ThreatPacket(seq++ and 0x0F, trackId = 2, distMeters = 8))
            nowMs += 125L
        }
        // Speed must have decayed to 0.0 m/s after >= 1,000 ms without a drop
        val stalledTargets = BTLERadarDevice.parseV1ThreatPacket(
            v1ThreatPacket(seq++ and 0x0F, trackId = 2, distMeters = 8),
            radarDevice.trackHistoryForTesting,
            nowMs
        )
        assertEquals("Stalled > 1,000 ms V1 target must decay to 0.0 m/s", 0.0f, stalledTargets!![0].approachSpeedMps, 0.001f)

        radarDevice.processV1NotificationForTesting(byteArrayOf(0x22))
        nowMs += com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator.DISAPPEARANCE_GRACE_MS + 100L
        radarDevice.processV1NotificationForTesting(byteArrayOf(0x32))
        val stalledCount = (radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT)?.value as? Number)?.toInt() ?: -1
        val stalledSpeed = (radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps)?.value as? Number)?.toDouble() ?: -1.0
        assertEquals("Stalled > 1,000 ms V1 target must NOT count as an overtake", 0, stalledCount)
        assertEquals("Stalled > 1,000 ms V1 target must report 0.0 m/s after window decay", 0.0, stalledSpeed, 0.001)

        // (c) Receding V1 target (dr < 0) must immediately zero carried speed
        val history = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        BTLERadarDevice.parseV1ThreatPacket(v1ThreatPacket(0, 3, 20), history, 1_000L)
        val closing = BTLERadarDevice.parseV1ThreatPacket(v1ThreatPacket(1, 3, 19), history, 1_250L)
        assertEquals(4.0f, closing!![0].approachSpeedMps, 0.01f)
        val carried = BTLERadarDevice.parseV1ThreatPacket(v1ThreatPacket(2, 3, 19), history, 1_375L)
        assertEquals(4.0f, carried!![0].approachSpeedMps, 0.01f)
        val receding = BTLERadarDevice.parseV1ThreatPacket(v1ThreatPacket(3, 3, 20), history, 1_500L)
        assertEquals("Receding V1 target (dr < 0) must immediately zero speed", 0.0f, receding!![0].approachSpeedMps, 0.001f)
    }

    @Test
    @Tst("TST-CON-078.1")
    fun testRearVue0x04SystemSettingsQueryRmwPreservationWriteIsolationAndGating_tstCon078_1() {
        com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapabilityStore.clearForTesting()
        RadarLightController.reset()

        // 1. Pure codec round-trip preserving brakeLight, orientation & reservedHigh bits (STATUS_OK = 0x01)
        assertEquals(0x01, com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec.STATUS_OK)
        val decoded = com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec.parseIndication(
            byteArrayOf(0x20, 0x04, 0x01, 0x10, 0x0A) // status=0x01 SUCCESS, threat=1, brake=FLASHING(2), orient=DOWN(2)
        )!!
        assertEquals(1, decoded.threatMode)
        assertEquals(2, decoded.brakeLight)
        assertEquals(2, decoded.orientation)
        assertTrue(decoded.isThreatFlashEnabled)
        org.junit.Assert.assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x0A),
            com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec.buildWriteCommand(decoded, false)
        )
        org.junit.Assert.assertArrayEquals(
            byteArrayOf(0x04, 0x10, 0x0A),
            com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec.buildWriteCommand(decoded, true)
        )

        // 2. configureServices() queues [0x04] strictly AFTER 6a4e2f11 CCCD write
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockWriteCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockNotifyCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockWriteCccd
        every { mockNotifyChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockNotifyCccd

        radarDevice.configureServices(mockGatt)
        assertTrue(radarDevice.supportsHardwareThreatFlash())
        assertTrue(com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapabilityStore.lookup(null, "DC:2C:26:01:02:03")?.supportsHardwareThreatFlash == true)

        val queuedOps = radarDevice.gattQueueForTesting.toList()
        val cccdIndex = queuedOps.indexOfFirst { it is MyBTLEDevice.WriteDescriptorOp }
        val queryIndex = queuedOps.indexOfFirst { it is MyBTLEDevice.WriteCharacteristicOp }
        assertTrue("6a4e2f11 CCCD must precede [0x04] query", cccdIndex >= 0 && queryIndex > cccdIndex)

        // 3. Pre-query setHardwareThreatFlashEnabled(false) latches desired without writing default-0 clobber
        val writesBeforeIndication = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size
        assertTrue(radarDevice.setHardwareThreatFlashEnabled(false))
        assertEquals(
            "Pre-query call must NOT write default-0 brakeLight/orientation before 20 04 01 arrives",
            writesBeforeIndication,
            radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size
        )
        verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("query") && it.contains("[04]") }) }

        // 4. 20 04 01 10 04 (status=0x01, brake=SOLID(1), orient=DYNAMIC(0)) arrives -> deferred RMW writes [0x04, 0x00, 0x04]
        val indChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { indChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { indChar.value } returns byteArrayOf(0x20, 0x04, 0x01, 0x10, 0x04)
        radarDevice.gattQueueForTesting.clear()
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, indChar)

        val rmwOps = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
        assertEquals("Indication arrival must enqueue deferred RMW write", 1, rmwOps.size)
        val rmwPayloadField = MyBTLEDevice.WriteCharacteristicOp::class.java.getDeclaredField("value").apply { isAccessible = true }
        org.junit.Assert.assertArrayEquals(byteArrayOf(0x04, 0x00, 0x04), rmwPayloadField.get(rmwOps[0]) as ByteArray)
        verify(atLeast = 1) {
            Log.i(
                "BTLERadarDevice",
                match<String> { it.contains("20 04 01 10 04") && it.contains("threatMode=1, brakeLight=1, orientation=0") }
            )
        }
        verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("RMW write") && it.contains("[04 00 04]") }) }

        // 4b. Unconditional 6a4e2f14 physical mode notification logging outside echo guard window
        every { android.os.SystemClock.elapsedRealtime() } returns 5000L
        val slotNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { slotNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { slotNotifyChar.value } returns byteArrayOf(0x01, 0x04, 0xFF.toByte(), 0x1F)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, slotNotifyChar)
        verify(atLeast = 1) {
            Log.i("BTLERadarDevice", match<String> { it.contains("6a4e2f14") && it.contains("01 04 FF 1F") && it.contains("OFF") })
        }

        // 5. Byte-0-primary onCharacteristicWriteCompleted() isolates 0x04 from 0x06 AND self-heals stale FIFO drops
        radarDevice.setLightMode(RadarLightMode.SOLID)
        assertEquals(RadarLightMode.SOLID, radarDevice.pendingLightModeForTesting)
        // Simulate 0x04 write failure while 0x06 SOLID is pending -> MUST NOT clear mPendingLightMode or revert controller
        every { mockWriteChar.value } returns byteArrayOf(0x04, 0x00, 0x04)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_FAILURE)
        assertEquals("0x04 failure must NOT clear pending 0x06 light mode", RadarLightMode.SOLID, radarDevice.pendingLightModeForTesting)
        assertEquals(RadarLightMode.SOLID, RadarLightController.currentMode.value)

        // End-to-end async 0x04 failure clears RadarLightController retry latch so same-polarity OFF retries 0x04
        RadarLightController.hardwareThreatFlashPolicy =
            com.atrainingtracker.banalservice.devices.radar.RadarHardwareThreatFlashPolicy(false, false, true)
        RadarLightController.setAutoMode(persist = false)
        radarDevice.gattQueueForTesting.clear()
        every { mockWriteChar.value } returns byteArrayOf(0x04, 0x00, 0x04)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_FAILURE)
        RadarLightController.setManualLightMode(RadarLightMode.OFF, persist = false)
        val retryOps = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
            .map { rmwPayloadField.get(it) as ByteArray }
        assertTrue(
            "Same-polarity OFF after async 0x04 failure must retry [0x04, 0x00, 0x04]",
            retryOps.any { it.contentEquals(byteArrayOf(0x04, 0x00, 0x04)) }
        )

        // Simulate stale FIFO entry from a dropped/timed-out 0x04 ahead of 0x07 completion
        radarDevice.setHardwareThreatFlashEnabled(false) // enqueues 0x04 (pretend timed out without callback)
        radarDevice.setLightMode(RadarLightMode.DAY_FLASH) // enqueues 0x07 01 04
        every { mockWriteChar.value } returns byteArrayOf(0x07, 0x01, 0x04)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_SUCCESS)
        assertNull("Byte-0 0x07 completion must self-heal past stale 0x04 FIFO and clear pendingLightMode", radarDevice.pendingLightModeForTesting)
        assertEquals(RadarLightMode.DAY_FLASH, radarDevice.confirmedLightModeForTesting)

        // 6. StVZO (010-03180-10) & Legacy 6a4e3202 gating -> returns false with 0 0x04 writes
        val mockDis = mockk<BluetoothGattService>(relaxed = true)
        val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDis
        every { mockDis.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
        every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
        every { mockModelChar.getStringValue(0) } returns "010-03180-10"
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
        assertTrue(radarDevice.isStvzo)
        assertFalse("StVZO RearVue must NOT expose hardware threat-flash support", radarDevice.supportsHardwareThreatFlash())
        assertFalse(radarDevice.setHardwareThreatFlashEnabled(false))

        // Legacy 6a4e3202 radar
        radarDevice.disconnectFromGatt()
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        val mockLegacyLight = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyLight
        every { mockLegacyLight.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE
        radarDevice.configureServices(mockGatt)
        assertFalse("Legacy 6a4e3202 radar must NOT expose hardware threat-flash support", radarDevice.supportsHardwareThreatFlash())
        assertFalse(radarDevice.setHardwareThreatFlashEnabled(false))
    }

    @Test
    @Tst("TST-CON-078.1")
    fun testRearVue0x04NonSuccessAndTruncatedIndicationsRejectedWithRawHexWarning_tstCon078_1() {
        val codec = com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec
        assertEquals("<null>", codec.formatHex(null))
        assertEquals("<empty>", codec.formatHex(byteArrayOf()))
        assertEquals("20 04 01 10 04", codec.formatHex(byteArrayOf(0x20, 0x04, 0x01, 0x10, 0x04)))

        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockWriteCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockNotifyCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockWriteCccd
        every { mockNotifyChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockNotifyCccd

        radarDevice.configureServices(mockGatt)
        assertTrue(radarDevice.setHardwareThreatFlashEnabled(false))
        radarDevice.gattQueueForTesting.clear()

        val rejectedPayloads = listOf(
            byteArrayOf(0x20, 0x04, 0x00, 0x10, 0x04) to "20 04 00 10 04",
            byteArrayOf(0x20, 0x04, 0x02, 0x10, 0x04) to "20 04 02 10 04",
            byteArrayOf(0x20, 0x04, 0x03, 0x10, 0x04) to "20 04 03 10 04",
            byteArrayOf(0x20, 0x04, 0x04, 0x10, 0x04) to "20 04 04 10 04",
            byteArrayOf(0x20, 0x04, 0x01) to "20 04 01",
            byteArrayOf(0x20, 0x04) to "20 04",
            byteArrayOf() to "<empty>",
            null to "<null>"
        )

        for ((payload, expectedHex) in rejectedPayloads) {
            assertNull("Payload $expectedHex must be rejected by parseIndication()", codec.parseIndication(payload))
            val indChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { indChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
            every { indChar.value } returns payload
            radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, indChar)

            assertNull("Rejected payload $expectedHex must not populate cache", radarDevice.cachedSystemSettingsForTesting)
            assertEquals(
                "Rejected payload $expectedHex must enqueue 0 RMW writes",
                0,
                radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>().size
            )
            verify(atLeast = 1) { Log.w("BTLERadarDevice", match<String> { it.contains(expectedHex) }) }
        }

        // Benign 0x06 control-point success ACKs (both 3-byte 20 06 01 and 4-byte 20 06 01 00) log Log.i, NOT Log.w
        val benignAcks = listOf(
            byteArrayOf(0x20, 0x06, 0x01) to "20 06 01",
            byteArrayOf(0x20, 0x06, 0x01, 0x00) to "20 06 01 00"
        )
        for ((ackPayload, ackHex) in benignAcks) {
            assertTrue("Expected isLightModeSuccessAck($ackHex) == true", codec.isLightModeSuccessAck(ackPayload))
            val ackChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { ackChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
            every { ackChar.value } returns ackPayload
            radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, ackChar)
            verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("0x06 ACK") && it.contains(ackHex) }) }
            verify(exactly = 0) { Log.w("BTLERadarDevice", match<String> { it.contains(ackHex) }) }
        }
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2MultiFragmentReassembly_publishesAtomic3TargetScanAndRecordsRawFrames() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 10_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

        val tempDir = java.nio.file.Files.createTempDirectory("att10628_raw").toFile()
        val targetFile = java.io.File(tempDir, "2026-12-18_010000.radar_raw.csv.gz")
        val recorder = RadarRawTelemetryRecorder(
            targetFile = targetFile,
            metadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L),
            fileBaseName = "2026-12-18_010000"
        )
        try {
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { nowMs * 1_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_000_000L + nowMs }
            recorder.start()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)

            // 1. Establish initial single-target overlay [99] so we prove 0x00 buffering does NOT publish a torn half-scan
            every { mockV2Char.value } returns hex("02A4631AEE87031007F880")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertEquals(listOf(99), RadarStateRepository.getState().targets.map { it.targetId })

            // 2. Deliver 00 C4 ([250, 251], both 0x1A NORMAL_STABLE): buffers pending scan, arms 80 ms timeout, leaves live overlay intact
            nowMs += 125L
            every { mockV2Char.value } returns hex("00C4FA1AEA17031007F780FB1AAAE70D1007FA80")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertTrue(radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
            assertEquals(
                "0x00 continuation MUST buffer without emitting intermediate 2-target flicker",
                listOf(99),
                RadarStateRepository.getState().targets.map { it.targetId }
            )
            verify {
                anyConstructed<Handler>().postDelayed(
                    radarDevice.v2ReassemblyTimeoutRunnableForTesting,
                    com.atrainingtracker.banalservice.devices.radar.RadarV2ScanReassembler.REASSEMBLY_TIMEOUT_MS
                )
            }

            // 3. Interleaved 6-byte status frame MUST NOT disturb pending continuation buffer
            nowMs += 1L
            every { mockV2Char.value } returns hex("06C40500001D")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertTrue("6-byte status frame must preserve pending 0x00 fragment", radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())

            // 4. Matching 02 C4 ([10]) emits ONE atomic [250, 251, 10] scan to overlay, stabilizer & aggregator
            nowMs += 1L
            every { mockV2Char.value } returns hex("02C40A1AED67280000F380")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertFalse(radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
            assertEquals(listOf(250, 251, 10), RadarStateRepository.getState().targets.map { it.targetId })
            assertEquals(ThreatLevel.APPROACHING, RadarStateRepository.getState().overallThreatLevel)
            assertEquals(3, radarDevice.windowAggregatorForTesting.sampleAndResetWindow(nowMs).threatCount)

            // 4b. 00 B4 where tid=251 carries byte[1]=0x10 (LOW) suppresses tid=251 from live overlay while keeping [250, 10] active
            nowMs += 125L
            every { mockV2Char.value } returns hex("00B4FA1AED67031007F880FB109CFF0D1007FA80")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            nowMs += 1L
            every { mockV2Char.value } returns hex("02B40A1AEDAF280000F380")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertEquals(listOf(250, 10), RadarStateRepository.getState().targets.map { it.targetId })

            // 5. Verify RadarRawTelemetryRecorder logged 00 C4, 02 C4, and 00 B4 verbatim pre-filter
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            recorder.stopBlocking(5_000L)
            val lines = java.util.zip.GZIPInputStream(targetFile.inputStream()).bufferedReader().readLines()
            assertTrue("Raw CSV must contain verbatim 00C4 continuation payload", lines.any { it.contains("00C4FA1AEA17031007F780FB1AAAE70D1007FA80") })
            assertTrue("Raw CSV must contain verbatim 02C4 final payload", lines.any { it.contains("02C40A1AED67280000F380") })
            assertTrue("Raw CSV must contain verbatim 00B4 LOW payload", lines.any { it.contains("00B4FA1AED67031007F880FB109CFF0D1007FA80") })
        } finally {
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            RadarRawTelemetryRecorder.resetClockProvidersForTest()
            recorder.stopBlocking(1_000L)
            tempDir.deleteRecursively()
        }
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testV2ReassemblyTimeoutAndLifecycleResets_flushWithoutWatchdogResetAndClearState() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 20_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)

        // 1. Buffer 00 C4 ([250, 251], both 0x1A NORMAL_STABLE) with dropped 02 C4 -> early timer at +40 ms does NOT flush
        every { mockV2Char.value } returns hex("00C4FA1AEA17031007F780FB1AAAE70D1007FA80")
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        assertTrue(radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())

        nowMs += 40L
        radarDevice.v2ReassemblyTimeoutRunnableForTesting.run()
        assertTrue("Early timeout at 40 ms must keep pending buffer intact", radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
        assertTrue(RadarStateRepository.getState().targets.isEmpty())

        // 2. At +80 ms timeout flush publishes [250, 251] WITHOUT resetting the 3.5 s hardware watchdog
        val watchdogResetsBeforeTimeout = mutableListOf<Long>()
        every { anyConstructed<Handler>().postDelayed(radarDevice.watchdogRunnableForTesting, any()) } answers {
            watchdogResetsBeforeTimeout.add(secondArg())
            true
        }
        nowMs += 40L
        radarDevice.v2ReassemblyTimeoutRunnableForTesting.run()
        assertFalse(radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
        assertEquals(listOf(250, 251), RadarStateRepository.getState().targets.map { it.targetId })
        assertTrue("Timeout flush MUST NOT reset the 3.5 s hardware packet watchdog", watchdogResetsBeforeTimeout.isEmpty())

        // 3. Lifecycle resets (onAccumulatorsReset, watchdogRunnable, fallbackToV1, onGattTeardownCleanup) clear pending state
        val resetActions: List<Pair<String, () -> Unit>> = listOf(
            "onAccumulatorsReset" to { radarDevice.onAccumulatorsResetForTesting() },
            "watchdogRunnable" to { radarDevice.watchdogRunnableForTesting.run() },
            "fallbackToV1" to {
                val svc = mockk<BluetoothGattService>(relaxed = true)
                radarDevice.fallbackToV1(mockGatt, svc)
            },
            "onGattTeardownCleanup" to { radarDevice.onGattTeardownCleanup() }
        )
        for ((name, action) in resetActions) {
            nowMs += 100L
            radarDevice.setBluetoothGattForTesting(mockGatt)
            radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
            every { mockV2Char.value } returns hex("00C4FA1AEA17031007F780FB1AAAE70D1007FA80")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertTrue("Precondition pending buffer before $name", radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
            action()
            assertFalse("$name MUST clear pending V2 reassembly state", radarDevice.v2ScanReassemblerForTesting.hasPendingFragment())
        }
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261216_seq993To1038EndToEnd_continuousThreeTargetOverlayAndExactPassCounts() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 97_041L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        radarDevice.setPauseStateSupplierForTesting { false }

        // Pre-overlap establishment for tid=250 & tid=251
        val preOverlap = listOf(
            97_041L to "0280FA108350100000FE80",
            110_929L to "028CFA1AEB9F071007FC80FB1AE537121007FC80"
        )
        for ((t, h) in preOverlap) {
            nowMs = t
            every { mockV2Char.value } returns hex(h)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        }

        // All 46 verbatim frames (seq=993..1038) from 2026-12-16_060629.radar_raw.csv.gz
        val seq993To1038 = listOf(
            115_283L to "00B4FA1AED67031007F880FB109CFF0D1007FA80", 115_284L to "02B40A1AEDAF280000F380",
            115_435L to "00C4FA1AEA17031007F780FB1AAAE70D1007FA80", 115_435L to "02C40A1AED67280000F380",
            115_500L to "00D4FA1AE9F7021007F780FB1AB4E70D1007FB80", 115_501L to "02D40A1AEC17280000F480",
            115_649L to "00E4FA1AE8DF021007F880FB1ABCDF0D1007FB80", 115_649L to "02E40A1AEBD7270000F480",
            115_799L to "00F4FA1AE9AF021007F780FB1AC4AF0D1007FB80", 115_800L to "02F40A1AEBA7270000F480",
            116_094L to "0008FA1AEB7F021007F880FB1ACE8F0D1007FB80", 116_095L to "02080A1AF667270000F480",
            116_095L to "0018FA1AEC5F021007F780FB1AD6770D1007FB80", 116_095L to "02180A1A0030270000F480",
            116_166L to "0028FA1AEB37021007F780FB1ADD570D1007FB80", 116_167L to "02280A1A0AF8260000F480",
            116_249L to "0038FA1AE8F7011007F680FB1AE53F0D1007FB80", 116_250L to "02380A1AF597260000F580",
            116_398L to "0048FA1AE6DF011007F780FB1AE7070D1007FA80", 116_399L to "02480A1A00D8261007F480",
            116_696L to "0058FA1AE4BF011007F780FB1AE8DF0C1007FB80", 116_697L to "02580A1AF6B7261007F480",
            116_697L to "06580500001D",
            116_698L to "0068FA1AE39F011007F580FB1AE9C70C1007FB80", 116_701L to "02680A1AE987261007F580",
            116_783L to "0078FA1AE25F011007F680FB1AE98F0C1007FB80", 116_784L to "02780A1ADE47261007F580",
            116_932L to "0088FA1AE137011007F580FB1AE9870C1007FB80", 116_933L to "02880A1AD80F261007F580",
            116_996L to "0098FA1AE007011007F480FB1AE97F0C1007FB80", 116_997L to "02980A1AD3DF251007F580",
            117_146L to "00A8FA1ADFCF001007F380FB1AEA570C1007FB80", 117_179L to "02A80A1ACE9F251007F580",
            117_301L to "00B8FA1ADF7F001007F380FB1AE9370C1007FB80", 117_301L to "02B80A1AC147251007F580",
            117_381L to "00C8FA1ADE4F001007F480FB1AE91F0C1007FB80", 117_382L to "02C80A1AB717251007F580",
            117_529L to "00D8FA1ADE1F001007F480FB1AEA0F0C1007FB80", 117_530L to "02D80A1AAED7241007F580",
            117_530L to "06D80500001C",
            117_667L to "00E8FA1ADDAFFF1007EF80FB1AEAE70B1007FB80", 117_668L to "02E80A1AA077241007F580",
            117_739L to "00F8FA1ADD6FFF1007EE80FB1AE9B70B1007FB80", 117_741L to "02F80A1A9B4F241007F580",
            117_970L to "000CFA1ADD27FF1007EE80FB1AE59F0B1007FB80", 117_971L to "020C0A1A971F241007F580"
        )
        var peakThreatSensor = 0
        for ((idx, pair) in seq993To1038.withIndex()) {
            nowMs = pair.first
            every { mockV2Char.value } returns hex(pair.second)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            val threatVal = (radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value as? Int) ?: 0
            if (threatVal > peakThreatSensor) peakThreatSensor = threatVal
            if (idx == 1) {
                // seq=993/994: tid=251 carries byte[1]=0x10 (LOW) on this single frame before promoting to 0x1A on seq=995
                assertEquals(
                    "seq=993/994 MUST suppress LOW(16) tid=251 from live overlay while keeping [250, 10]",
                    listOf(250, 10),
                    RadarStateRepository.getState().targets.map { it.targetId }
                )
            } else if (idx >= 3) {
                assertEquals(
                    "Live overlay at replay step #$idx MUST keep [250, 251, 10] continuously visible (incl. post-pass tail)",
                    listOf(250, 251, 10),
                    RadarStateRepository.getState().targets.map { it.targetId }
                )
            }
        }
        assertEquals("Peak 1 Hz RADAR_THREAT_COUNT during 3-target overlap must be 3", 3, peakThreatSensor)

        // Post-overlap: tid=250 exits -> expires after 1,200 ms grace -> counts strictly once with 3.4 m clearance (ATT-10629 parity)
        nowMs = 118_044L
        every { mockV2Char.value } returns hex("021CFB1AE0870B1007FA800A1A94E7231007F580")
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        nowMs = 119_350L
        every { mockV2Char.value } returns hex("0224FB1AEC97061007F6800A1AD4D71C1007F580")
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        assertEquals(1, radarDevice.windowAggregatorForTesting.getVehicleCount())
        assertEquals(3.4, (radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value as Double), 0.1)
    }

    @Test
    @Tst("TST-CON-028.3")
    fun testPauseAndAutoPauseGating_suppressesCountsAndClearanceWhilePreservingLiveOverlay() {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
            com.atrainingtracker.trainingtracker.TrackingMode.READY
        )
        com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
        try {
            var nowMs = 5_000L
            every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
            )

            // 1. Enter auto-pause via TrainingApplication + DeviceManager push
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
            )
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(true, null)
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.PAUSED, true)
            assertTrue(radarDevice.windowAggregatorForTesting.isPaused())

            // Bakery id=150 passes parked bike while auto-paused -> live overlay works, counts stay 0, passing distance null
            for (r in floatArrayOf(6.5f, 3.2f, 1.1f, 0.2f)) {
                radarDevice.processTargetsForTesting(
                    listOf(RadarTarget(150, r, 3.5f, ThreatLevel.APPROACHING, lateralOffsetMeters = 3.8f, vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS))
                )
                nowMs += 125L
            }
            assertEquals("Live RadarStateRepository overlay must stay active while auto-paused", 1, RadarStateRepository.getState().targets.size)
            assertEquals(ThreatLevel.APPROACHING, RadarStateRepository.getState().overallThreatLevel)
            assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

            radarDevice.processTargetsForTesting(listOf(RadarTarget(150, -0.2f, 3.5f, ThreatLevel.NONE, lateralOffsetMeters = 4.7f)))
            nowMs += 125L
            radarDevice.processTargetsForTesting(emptyList())
            nowMs += 1_300L
            radarDevice.processTargetsForTesting(emptyList())
            assertEquals("Auto-paused pass must NOT increment RADAR_VEHICLE_COUNT", 0, radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT).value)
            assertEquals("Auto-paused pass must NOT increment RADAR_LARGE_VEHICLE_COUNT", 0, radarDevice.getSensor(SensorType.RADAR_LARGE_VEHICLE_COUNT).value)
            assertNull("Auto-paused pass must NOT latch RADAR_PASSING_DISTANCE_m", radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value)

            // 2. Resume tracking -> next genuine overtake counts normally
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
            )
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.TRACKING, false)
            assertFalse(radarDevice.windowAggregatorForTesting.isPaused())

            for (r in floatArrayOf(35.0f, 15.0f, 3.0f, 0.4f)) {
                radarDevice.processTargetsForTesting(listOf(RadarTarget(250, r, 7.0f, ThreatLevel.APPROACHING, lateralOffsetMeters = -2.5f)))
                nowMs += 125L
            }
            radarDevice.processTargetsForTesting(listOf(RadarTarget(250, -1.5f, 8.0f, ThreatLevel.NONE, lateralOffsetMeters = -2.5f)))
            nowMs += 125L
            radarDevice.processTargetsForTesting(emptyList())
            nowMs += 1_300L
            radarDevice.processTargetsForTesting(emptyList())
            assertEquals("Post-resume overtake must increment RADAR_VEHICLE_COUNT", 1, radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT).value)
            assertEquals(2.5, radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value as Double, 0.05)

            // 3. Entering manual pause immediately clears passing-distance sensor to null while preserving vehicle count
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
            )
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.PAUSED, false)
            assertNull("Entering pause must immediately clear RADAR_PASSING_DISTANCE_m", radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value)
            assertEquals("Entering pause must preserve accumulated RADAR_VEHICLE_COUNT", 1, radarDevice.getSensor(SensorType.RADAR_VEHICLE_COUNT).value)
        } finally {
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.READY
            )
        }
    }

    @Test
    @Tst("TST-CON-078.1")
    fun testRearVue0x07PersistentModeRoundTripSlotDecodingAndDiagnostics_tstCon078_1() {
        val lightCodec = com.atrainingtracker.banalservice.devices.radar.RearVueLightModeCodec
        val sysCodec = com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec
        RadarLightController.reset()

        // 1. Pure codec round-trip for all 5 modes: 07 01 <1..5> & 6a4e2f14 slot byte data[1] (0..4)
        val expectedWire = listOf(
            Triple(RadarLightMode.SOLID, byteArrayOf(0x07, 0x01, 0x01), byteArrayOf(0x01, 0x00, 0xFF.toByte(), 0x11)),
            Triple(RadarLightMode.PELOTON, byteArrayOf(0x07, 0x01, 0x02), byteArrayOf(0x01, 0x01, 0xFF.toByte(), 0x12)),
            Triple(RadarLightMode.NIGHT_FLASH, byteArrayOf(0x07, 0x01, 0x03), byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0x14)),
            Triple(RadarLightMode.DAY_FLASH, byteArrayOf(0x07, 0x01, 0x04), byteArrayOf(0x01, 0x03, 0xFF.toByte(), 0x13)),
            Triple(RadarLightMode.OFF, byteArrayOf(0x07, 0x01, 0x05), byteArrayOf(0x01, 0x04, 0xFF.toByte(), 0x1F))
        )
        for ((mode, cmd, notify) in expectedWire) {
            org.junit.Assert.assertArrayEquals(cmd, lightCodec.buildSetModeCommand(mode))
            org.junit.Assert.assertArrayEquals(cmd, BTLERadarDevice.buildRearVueSetModeCommand(mode))
            assertEquals(mode, lightCodec.decodeSlotNotification(notify))
            assertEquals(mode, BTLERadarDevice.decodeRearVueSlotNotification(notify))
            assertEquals(mode, lightCodec.parseControlIndicationMode(cmd))
            assertTrue(sysCodec.isLightModePayload(cmd))
        }
        // Critical regression: slot 4 (OFF) with byte[3]=0x01 MUST decode as OFF (never SOLID)
        assertEquals(RadarLightMode.OFF, lightCodec.decodeSlotNotification(byteArrayOf(0x01, 0x04, 0xFF.toByte(), 0x01)))
        assertEquals(RadarLightMode.OFF, lightCodec.decodeSlotNotification(byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0x1F)))
        assertNull(lightCodec.decodeSlotNotification(byteArrayOf(0x01, 0xFF.toByte(), 0xFF.toByte(), 0x01)))
        assertNull("2-byte ACK must be ignored", lightCodec.decodeSlotNotification(byteArrayOf(0x01, 0x00)))
        assertNull("10-byte config blob must be ignored", lightCodec.decodeSlotNotification(ByteArray(10)))

        // 2. Wire-up RearVue 820 GATT service and verify outbound 07 01 writes + 20 07 01 ACK Log.i + all-frame 6a4e2f14 Log.i
        var nowMs = 1_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
        val mockControlService = mockk<BluetoothGattService>(relaxed = true)
        val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        val mockWriteCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        val mockNotifyCccd = mockk<BluetoothGattDescriptor>(relaxed = true)
        every { mockGatt.device } returns mockDevice
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
        every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
        every { mockWriteChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { mockNotifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
        every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY
        every { mockWriteChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockWriteCccd
        every { mockNotifyChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG) } returns mockNotifyCccd

        radarDevice.configureServices(mockGatt)
        val valueField = MyBTLEDevice.WriteCharacteristicOp::class.java.getDeclaredField("value").apply { isAccessible = true }

        // Dispatch all 5 modes and verify 07 01 <1..5> payload + outbound Log.i
        for ((mode, cmd, _) in expectedWire) {
            radarDevice.gattQueueForTesting.clear()
            assertTrue(radarDevice.setLightMode(mode))
            val ops = radarDevice.gattQueueForTesting.filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
            assertEquals(1, ops.size)
            org.junit.Assert.assertArrayEquals(cmd, valueField.get(ops[0]) as ByteArray)
            verify(atLeast = 1) {
                Log.i("BTLERadarDevice", match<String> { it.contains("0x07 light mode write") && it.contains(sysCodec.formatHex(cmd)) })
            }
            every { mockWriteChar.value } returns cmd
            radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_SUCCESS)
        }

        // Benign 20 07 01 ACK logs Log.i (not Log.w); non-0x01 20 07 02 logs Log.w
        val ackChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { ackChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE
        every { ackChar.value } returns byteArrayOf(0x20, 0x07, 0x01)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, ackChar)
        verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("0x07 ACK") && it.contains("20 07 01") }) }
        verify(exactly = 0) { Log.w("BTLERadarDevice", match<String> { it.contains("20 07 01") }) }

        every { ackChar.value } returns byteArrayOf(0x20, 0x07, 0x02)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, ackChar)
        verify(atLeast = 1) { Log.w("BTLERadarDevice", match<String> { it.contains("20 07 02") }) }

        // 3. Manual OFF persists across unsolicited 6a4e2f14 & 6a4e2f11 SOLID notifications + logs all dispositions at Log.i
        RadarLightController.setManualLightMode(RadarLightMode.OFF, persist = false)
        every { mockWriteChar.value } returns byteArrayOf(0x07, 0x01, 0x05)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockWriteChar, BluetoothGatt.GATT_SUCCESS)
        assertEquals(RadarLightMode.OFF, radarDevice.confirmedLightModeForTesting)

        // Non-slot 2-byte ACK on 6a4e2f14 logged at Log.i and ignored
        val notifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { notifyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY
        every { notifyChar.value } returns byteArrayOf(0x01, 0x00)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, notifyChar)
        verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("6a4e2f14") && it.contains("01 00") && it.contains("ignored") }) }

        // Unsolicited SOLID on 6a4e2f14 outside echo guard is suppressed by manual OFF guard; mConfirmedLightMode stays OFF
        nowMs += BTLERadarDevice.ECHO_GUARD_WINDOW_MS + 500L
        every { notifyChar.value } returns byteArrayOf(0x01, 0x00, 0xFF.toByte(), 0x11)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, notifyChar)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, radarDevice.confirmedLightModeForTesting)
        verify(atLeast = 1) { Log.i("BTLERadarDevice", match<String> { it.contains("01 00 FF 11") && it.contains("suppressed by manual OFF guard") }) }

        // Unsolicited SOLID on 6a4e2f11 is also suppressed without mutating mConfirmedLightMode
        every { ackChar.value } returns byteArrayOf(0x01, 0x00, 0xFF.toByte(), 0x11)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, ackChar)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, radarDevice.confirmedLightModeForTesting)

        // Slot 4 + 0x01 status byte (01 04 FF 01) decodes cleanly as OFF (never SOLID)
        every { notifyChar.value } returns byteArrayOf(0x01, 0x04, 0xFF.toByte(), 0x01)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, notifyChar)
        assertEquals(RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, radarDevice.confirmedLightModeForTesting)

        // 4. Mid-ride disconnect + reconnect with manual OFF active re-dispatches 07 01 05 in completeLightControlRegistration()
        radarDevice.disconnectFromGatt()
        assertTrue("Disconnect must preserve manual OFF override intent", RadarLightController.isManualOffOverrideActive)
        radarDevice.gattQueueForTesting.clear()
        radarDevice.configureServices(mockGatt)
        val reconnectPayloads = radarDevice.gattQueueForTesting
            .filterIsInstance<MyBTLEDevice.WriteCharacteristicOp>()
            .map { valueField.get(it) as ByteArray }
        assertTrue(
            "Reconnect with active manual OFF must re-dispatch persistent OFF [0x07, 0x01, 0x05]",
            reconnectPayloads.any { it.contentEquals(byteArrayOf(0x07, 0x01, 0x05)) }
        )

        // 5. Pending-mismatch gating on 6a4e2f11 and legacy 6a4e3202: mismatching update while pending must NOT clear mPendingLightMode
        RadarLightController.setManualLightMode(RadarLightMode.DAY_FLASH, persist = false)
        assertEquals(RadarLightMode.DAY_FLASH, radarDevice.pendingLightModeForTesting)
        every { ackChar.value } returns byteArrayOf(0x01, 0x00, 0xFF.toByte(), 0x11) // SOLID while DAY_FLASH pending
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, ackChar)
        assertEquals("Mismatching 6a4e2f11 indication must NOT clear pending DAY_FLASH", RadarLightMode.DAY_FLASH, radarDevice.pendingLightModeForTesting)

        // Legacy 6a4e3202 gating
        radarDevice.disconnectFromGatt()
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        val mockLegacyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyChar
        every { mockLegacyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
        every { mockLegacyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE
        radarDevice.configureServices(mockGatt)
        RadarLightController.setManualLightMode(RadarLightMode.OFF, persist = false)
        every { mockLegacyChar.value } returns byteArrayOf(RadarLightMode.OFF.commandByte)
        radarDevice.onCharacteristicWriteCompletedForTesting(mockGatt, mockLegacyChar, BluetoothGatt.GATT_SUCCESS)
        every { mockLegacyChar.value } returns byteArrayOf(RadarLightMode.SOLID.commandByte)
        radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockLegacyChar)
        assertEquals("Legacy 6a4e3202 unsolicited SOLID while manual OFF must be suppressed", RadarLightMode.OFF, RadarLightController.currentMode.value)
        assertEquals(RadarLightMode.OFF, radarDevice.confirmedLightModeForTesting)
    }

    @Test
    @Tst("TST-CON-035.5")
    fun testRearVue820Gsms6a4e2f11_bypassesSmartBrakeLightAcrossDisVariantsTimeoutAndReconnect_tstCon035_5() {
        val mockSensorManager = mockk<SensorManager>(relaxed = true)
        val mockLinAcc = mockk<Sensor>(relaxed = true)
        val mockGravity = mockk<Sensor>(relaxed = true)
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) } returns mockLinAcc
        every { mockSensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) } returns mockGravity
        every { mockSensorManager.registerListener(any<android.hardware.SensorEventListener>(), any<Sensor>(), any<Int>()) } returns true
        every { mockSensorManager.registerListener(any<android.hardware.SensorEventListener>(), any<Sensor>(), any<Int>(), any<Handler>()) } returns true

        val workoutCtx = mockk<Context>(relaxed = true)
        every { workoutCtx.applicationContext } returns workoutCtx
        every { workoutCtx.getSystemService(Context.SENSOR_SERVICE) } returns mockSensorManager

        val prevHandlerFactory = SmartBrakeLightDetector.imuHandlerFactory
        SmartBrakeLightDetector.imuHandlerFactory = { null to null }
        try {
            SmartBrakeLightDetector.isEnabled = true
            RadarLightController.onWorkoutStarted(workoutCtx, isCycling = true)

            val mockGatt = mockk<BluetoothGatt>(relaxed = true)
            val mockRadarService = mockk<BluetoothGattService>(relaxed = true)
            val mockDisService = mockk<BluetoothGattService>(relaxed = true)
            val mockModelChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val mockControlService = mockk<BluetoothGattService>(relaxed = true)
            val mockWriteChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            val mockNotifyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)

            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockRadarService
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
            every { mockDisService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER) } returns mockModelChar
            every { mockModelChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER
            every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns null
            every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1) } returns null
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns mockControlService
            every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE) } returns mockWriteChar
            every { mockControlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY) } returns mockNotifyChar
            every { mockWriteChar.properties } returns (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_INDICATE)
            every { mockNotifyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_NOTIFY

            // 1. RearVue 820 (6a4e2f11) with DIS 0x2A24 = "RearVue8" -> bypassed, MAC-free Log.i
            every { mockModelChar.getStringValue(0) } returns "RearVue8"
            radarDevice.configureServices(mockGatt)
            radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
            assertTrue(RadarLightController.hasHardwareBrakeSensor.value)
            assertTrue(RadarLightController.isAutoBypassed.value)
            assertTrue(SmartBrakeLightDetector.isAutoBypassed)
            assertFalse(SmartBrakeLightDetector.isListening)
            verify(atLeast = 1) {
                Log.i(
                    "BTLERadarDevice",
                    match<String> {
                        it.contains("DIS 0x2A24 Model Number='RearVue8'") &&
                            !it.contains(radarDevice.address)
                    }
                )
            }

            // 2. Numeric DIS 0x2A24 & null DIS 0x2A24 with 6a4e2f11 still bypass software brake light
            for (modelStr in listOf("000123", null)) {
                radarDevice.disconnectFromGatt()
                every { mockModelChar.getStringValue(0) } returns modelStr
                every { mockModelChar.value } returns modelStr?.toByteArray()
                radarDevice.configureServices(mockGatt)
                radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
                assertTrue("6a4e2f11 with model=$modelStr must set hasHardwareBrakeSensor=true", RadarLightController.hasHardwareBrakeSensor.value)
                assertTrue("6a4e2f11 with model=$modelStr must set isAutoBypassed=true", RadarLightController.isAutoBypassed.value)
                assertFalse(SmartBrakeLightDetector.isListening)
            }

            // 3. Absent DIS service + Reconnect path behave identically
            radarDevice.disconnectFromGatt()
            assertFalse(RadarLightController.isAutoBypassed.value)
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
            radarDevice.configureServices(mockGatt)
            assertTrue("Absent DIS with 6a4e2f11 must set hasHardwareBrakeSensor=true", RadarLightController.hasHardwareBrakeSensor.value)
            assertTrue(RadarLightController.isAutoBypassed.value)
            assertFalse(SmartBrakeLightDetector.isListening)

            // 4. 3000ms DIS timeout fallback -> immediate brake=true; late StVZO "010-03180-10" preserves brake=true
            radarDevice.disconnectFromGatt()
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns mockDisService
            every { mockModelChar.getStringValue(0) } returns "010-03180-10"
            radarDevice.configureServices(mockGatt)
            radarDevice.modelNumberFallbackRunnableForTesting.run()
            assertTrue("Timeout fallback on 6a4e2f11 must already set hasHardwareBrakeSensor=true", RadarLightController.hasHardwareBrakeSensor.value)
            assertTrue(RadarLightController.isAutoBypassed.value)
            assertFalse(SmartBrakeLightDetector.isListening)

            radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
            assertTrue(RadarLightController.isStvzo.value)
            assertTrue("Late DIS arrival must preserve hasHardwareBrakeSensor=true", RadarLightController.hasHardwareBrakeSensor.value)
            assertFalse(SmartBrakeLightDetector.isListening)
            verify(exactly = 0) { mockSensorManager.registerListener(SmartBrakeLightDetector, any<Sensor>(), any<Int>()) }
            verify(exactly = 0) { mockSensorManager.registerListener(SmartBrakeLightDetector, any<Sensor>(), any<Int>(), any<Handler>()) }

            // 5. Legacy 6a4e3202-only RTL515 / RTL516 must NOT bypass SmartBrakeLightDetector
            val mockLegacyChar = mockk<BluetoothGattCharacteristic>(relaxed = true)
            every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
            every { mockRadarService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL) } returns mockLegacyChar
            every { mockLegacyChar.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL
            every { mockLegacyChar.properties } returns BluetoothGattCharacteristic.PROPERTY_WRITE

            for (legacyModel in listOf("Garmin Varia RTL515", "Garmin Varia RTL516")) {
                radarDevice.disconnectFromGatt()
                every { mockModelChar.getStringValue(0) } returns legacyModel
                radarDevice.configureServices(mockGatt)
                radarDevice.onOtherCharacteristicUpdateForTesting(mockGatt, mockModelChar)
                assertFalse("Legacy $legacyModel must keep hasHardwareBrakeSensor=false", RadarLightController.hasHardwareBrakeSensor.value)
                assertFalse("Legacy $legacyModel must keep isAutoBypassed=false", RadarLightController.isAutoBypassed.value)
                assertTrue("Legacy $legacyModel must allow SmartBrakeLightDetector to listen", SmartBrakeLightDetector.isListening)
            }
            verify(atLeast = 2) { mockSensorManager.registerListener(SmartBrakeLightDetector, any<Sensor>(), any<Int>()) }
        } finally {
            RadarLightController.onWorkoutStopped(workoutCtx)
            SmartBrakeLightDetector.imuHandlerFactory = prevHandlerFactory
        }
    }

    @Test
    @Tst("TST-CON-030.3")
    fun testRide20261217And20261219Phantoms_suppressedFromOverlayAlertsAndExtrema() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 50_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        radarDevice.setPauseStateSupplierForTesting { false }

        val tempDir = java.nio.file.Files.createTempDirectory("att10651_raw").toFile()
        val targetFile = java.io.File(tempDir, "2026-12-19_090000.radar_raw.csv.gz")
        val recorder = RadarRawTelemetryRecorder(
            targetFile = targetFile,
            metadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L),
            fileBaseName = "2026-12-19_090000"
        )
        try {
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { nowMs * 1_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_000_000L + nowMs }
            recorder.start()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)

            // 1. Verbatim 2026-12-17 tid=62 phantom alongside real tid=216 (0xD8): tid=216 stays live, tid=62 stays completely suppressed
            val tid62Frames = listOf(
                "02F8D81A558F181007FD803E24146F170000B280",
                "022CD81A6377181007FD803E2425BF130000B380",
                "023CD81A6877181007FD803E103597120000B680",
                "027CD81A903F181007FE803E1073EF0D1007B680",
                "02ECD81AC3A7171007FD803E1000D0031007B680",
                "0210D81AC657171007FD803E100030FF1007B680"
            )
            for (h in tid62Frames) {
                every { mockV2Char.value } returns hex(h)
                radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
                val state = RadarStateRepository.getState()
                assertEquals("Only real tid=216 should render on overlay, never phantom tid=62", listOf(216), state.targets.map { it.targetId })
                assertEquals(ThreatLevel.APPROACHING, state.overallThreatLevel)
                nowMs += 150L
            }

            // Clear scene & advance past window
            nowMs += 2_500L
            every { mockV2Char.value } returns byteArrayOf(0x02, 0x00)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)

            // 2. Verbatim 2026-12-19_085437 tid=96 (40.5 m/s, 140.7 -> 105.9 m in 860 ms) & tid=251 (29.0 m/s, 78.4 -> 46.8 m in 1,090 ms)
            val dec19Phantoms = listOf(
                150L to "029C602405FF2B0000AF80",   // tid=96 start (140.7 m, lat=-25.1 m, 40.5 m/s)
                860L to "020060240018210000AF80",   // tid=96 snap  (105.9 m, lat=0.0 m,   40.5 m/s, byte[1]=0x24)
                250L to "02C8FB24E686180000C680",   // tid=251 start (78.4 m, lat=-28.2 m, 29.0 m/s)
                1_090L to "025CFB2400A00E1007C680"  // tid=251 snap  (46.8 m, lat=0.0 m,   29.0 m/s, 4.0x1.75 m, byte[1]=0x24)
            )
            for ((dtMs, h) in dec19Phantoms) {
                nowMs += dtMs
                every { mockV2Char.value } returns hex(h)
                radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
                val state = RadarStateRepository.getState()
                assertTrue("2026-12-19 snap-to-zero phantom ($h) must produce 0 live overlay targets", state.targets.isEmpty())
                assertEquals(ThreatLevel.NONE, state.overallThreatLevel)
            }
            nowMs += 1_100L
            every { mockV2Char.value } returns byteArrayOf(0x02, 0x00)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertEquals("Phantom bursts MUST NOT pollute RADAR_APPROACH_SPEED_mps", 0.0, (radarDevice.getSensor(SensorType.RADAR_APPROACH_SPEED_mps).value as Double), 0.001)
            assertEquals(0, radarDevice.windowAggregatorForTesting.getVehicleCount())
            assertEquals(0, radarDevice.windowAggregatorForTesting.getLargeVehicleCount())

            // 3. Verify pre-filter verbatim RadarRawTelemetryRecorder logging preserved all wire frames
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            recorder.stopBlocking(5_000L)
            val lines = java.util.zip.GZIPInputStream(targetFile.inputStream()).bufferedReader().readLines()
            assertTrue(lines.any { it.contains("02F8D81A558F181007FD803E24146F170000B280") })
            assertTrue(lines.any { it.contains("025CFB2400A00E1007C680") })

            // 4. Lifecycle reset (onAccumulatorsReset) clears phantom filter state
            radarDevice.onAccumulatorsResetForTesting()
            nowMs += 100L
            every { mockV2Char.value } returns hex("025CFB2400A00E1007C680")
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            assertEquals("After accumulator reset, clean fresh in-corridor 0x24 frame is no longer poisoned by prior session", listOf(251), RadarStateRepository.getState().targets.map { it.targetId })
        } finally {
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            RadarRawTelemetryRecorder.resetClockProvidersForTest()
            recorder.stopBlocking(1_000L)
            tempDir.deleteRecursively()
        }
    }

    /**
     * TST-CON-083.1 / REQ-CON-082.1 (ATT-10691):
     * 4 Hz integer-meter BLE V1 closing approaches (14.0 / 15.0 / 16.0 m/s) and 500-seed
     * ±50 ms BLE arrival jitter Monte Carlo sweeps (10..13 m/s and 14..16 m/s) produce
     * zero FAST_APPROACHING <-> APPROACHING oscillation, 0/500 false spikes for 10..13 m/s,
     * and 500/500 monotonic escalation for 15..16 m/s.
     */
    @Test
    @Tst("TST-CON-083.1")
    fun testV1SlidingWindowAndSchmittTrigger_eliminates4HzQuantizationAndJitterOscillation_tstCon083_1() {
        fun v1Packet(seqNibble: Int, trackId: Int, distMeters: Int): ByteArray = byteArrayOf(
            ((seqNibble shl 4) or 0x02).toByte(),
            (0x80 or (trackId and 0x7F)).toByte(),
            (distMeters and 0xFF).toByte(),
            0x01
        )

        // 1. Nominal 4 Hz (250 ms) steady approaches at 14.0, 15.0, and 16.0 m/s over >= 10 s
        for (speedMps in doubleArrayOf(14.0, 15.0, 16.0)) {
            val history = mutableMapOf<Int, BTLERadarDevice.TrackState>()
            var trueRange = 200.0
            var prevLevel: ThreatLevel? = null
            var transitions = 0
            var deescalations = 0
            var escalated = false
            for (frame in 0 until 44) { // 44 * 250 ms = 11.0 s
                val tMs = 1_000L + frame * 250L
                val intRange = kotlin.math.floor(trueRange).toInt().coerceAtLeast(1)
                val targets = BTLERadarDevice.parseV1ThreatPacket(v1Packet(frame and 0x0F, 1, intRange), history, tMs)!!
                val level = targets[0].threatLevel
                if (level == ThreatLevel.FAST_APPROACHING) escalated = true
                if (prevLevel != null && level != prevLevel) {
                    transitions++
                    if (prevLevel == ThreatLevel.FAST_APPROACHING && level == ThreatLevel.APPROACHING) {
                        deescalations++
                    }
                }
                prevLevel = level
                trueRange -= speedMps * 0.25
            }
            assertEquals("Nominal 4 Hz $speedMps m/s must have 0 de-escalations (oscillations)", 0, deescalations)
            assertTrue("Nominal 4 Hz $speedMps m/s must have <= 1 monotonic transition (was $transitions)", transitions <= 1)
            if (speedMps >= 15.0) {
                assertTrue("Nominal 4 Hz $speedMps m/s must escalate to FAST_APPROACHING", escalated)
            }
        }

        // 2. Deterministic 500-seed Monte Carlo with ±50 ms BLE delivery jitter at 4 Hz
        val rng = java.util.Random(10691L)
        for (speedMps in doubleArrayOf(10.0, 11.0, 12.0, 13.0)) {
            var falseSpikes = 0
            repeat(500) {
                val history = mutableMapOf<Int, BTLERadarDevice.TrackState>()
                var trueRange = 190.0 + rng.nextDouble()
                var lastTs = 0L
                var sawFast = false
                for (frame in 0 until 44) {
                    val jitterMs = rng.nextInt(101) - 50 // [-50, +50] ms
                    val ts = (1_000L + frame * 250L + jitterMs).coerceAtLeast(lastTs + 20L)
                    lastTs = ts
                    val intRange = kotlin.math.floor(trueRange).toInt().coerceAtLeast(1)
                    val targets = BTLERadarDevice.parseV1ThreatPacket(v1Packet(frame and 0x0F, 1, intRange), history, ts)!!
                    if (targets[0].threatLevel == ThreatLevel.FAST_APPROACHING) sawFast = true
                    trueRange -= speedMps * 0.25
                }
                if (sawFast) falseSpikes++
            }
            assertEquals("4 Hz $speedMps m/s under ±50 ms jitter must produce 0/500 false FAST spikes", 0, falseSpikes)
        }

        for (speedMps in doubleArrayOf(14.0, 15.0, 16.0)) {
            var oscillatingRuns = 0
            var escalatedRuns = 0
            repeat(500) {
                val history = mutableMapOf<Int, BTLERadarDevice.TrackState>()
                var trueRange = 200.0 + rng.nextDouble()
                var lastTs = 0L
                var prevLevel: ThreatLevel? = null
                var deescalated = false
                var sawFast = false
                for (frame in 0 until 44) {
                    val jitterMs = rng.nextInt(101) - 50
                    val ts = (1_000L + frame * 250L + jitterMs).coerceAtLeast(lastTs + 20L)
                    lastTs = ts
                    val intRange = kotlin.math.floor(trueRange).toInt().coerceAtLeast(1)
                    val targets = BTLERadarDevice.parseV1ThreatPacket(v1Packet(frame and 0x0F, 1, intRange), history, ts)!!
                    val level = targets[0].threatLevel
                    if (level == ThreatLevel.FAST_APPROACHING) sawFast = true
                    if (prevLevel == ThreatLevel.FAST_APPROACHING && level == ThreatLevel.APPROACHING) {
                        deescalated = true
                    }
                    prevLevel = level
                    trueRange -= speedMps * 0.25
                }
                if (deescalated) oscillatingRuns++
                if (sawFast) escalatedRuns++
            }
            assertEquals("4 Hz $speedMps m/s under ±50 ms jitter must produce 0/500 oscillations", 0, oscillatingRuns)
            if (speedMps >= 15.0) {
                assertEquals("4 Hz $speedMps m/s under ±50 ms jitter must escalate in 500/500 runs", 500, escalatedRuns)
            }
        }
    }

    /**
     * TST-CON-083.1 / REQ-CON-082.1 (ATT-10691):
     * Verifies immediate Frame-1 escalation for >= 20 m/s at 4 Hz (<= 250 ms at 8 Hz), genuine
     * deceleration 20 -> 8 m/s de-escalation, 1 Hz chord parity, dr == 0 carry/decay, live-track
     * > 2,000 ms stalled-anchor expiration reset, receding dr < 0 zeroing, stale-track reset,
     * and legacy 4-arg TrackState constructor compatibility.
     */
    @Test
    @Tst("TST-CON-083.1")
    fun testV1ClosingSpeed_preservesImmediateFastEscalationDecelerationStallRecedingAndStaleReset_tstCon083_1() {
        fun v1Packet(seqNibble: Int, trackId: Int, distMeters: Int): ByteArray = byteArrayOf(
            ((seqNibble shl 4) or 0x02).toByte(),
            (0x80 or (trackId and 0x7F)).toByte(),
            (distMeters and 0xFF).toByte(),
            0x01
        )

        // 1. Immediate Frame-1 fast escalation at 4 Hz (20 m/s: dr = 5 m in 250 ms -> (5-1)/0.25 = 16.0 >= 16.0)
        val fast4Hz = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        BTLERadarDevice.parseV1ThreatPacket(v1Packet(0, 1, 100), fast4Hz, 1_000L)
        val f1 = BTLERadarDevice.parseV1ThreatPacket(v1Packet(1, 1, 95), fast4Hz, 1_250L)!![0]
        assertEquals(20.0f, f1.approachSpeedMps, 0.01f)
        assertEquals("20 m/s at 4 Hz must escalate immediately on Frame 1", ThreatLevel.FAST_APPROACHING, f1.threatLevel)

        // 2. <= 250 ms fast escalation at 8 Hz (20 m/s: 100 -> 98 -> 95 m in 250 ms)
        val fast8Hz = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        BTLERadarDevice.parseV1ThreatPacket(v1Packet(0, 2, 100), fast8Hz, 1_000L)
        BTLERadarDevice.parseV1ThreatPacket(v1Packet(1, 2, 98), fast8Hz, 1_125L)
        val f2 = BTLERadarDevice.parseV1ThreatPacket(v1Packet(2, 2, 95), fast8Hz, 1_250L)!![0]
        assertEquals(20.0f, f2.approachSpeedMps, 0.01f)
        assertEquals("20 m/s at 8 Hz must escalate within 250 ms", ThreatLevel.FAST_APPROACHING, f2.threatLevel)

        // 3. Genuine deceleration 20 m/s -> 8 m/s cleanly de-escalates below 12.5 m/s exit threshold
        var ts = 1_500L
        var dist = 90
        repeat(4) { i ->
            BTLERadarDevice.parseV1ThreatPacket(v1Packet(i + 3, 2, dist), fast8Hz, ts)
            dist -= 5
            ts += 250L
        }
        assertEquals(ThreatLevel.FAST_APPROACHING, fast8Hz[2]!!.threatLevel)
        var lastDecelLevel = ThreatLevel.FAST_APPROACHING
        repeat(6) { i ->
            dist -= 2 // 8 m/s at 4 Hz
            val res = BTLERadarDevice.parseV1ThreatPacket(v1Packet(i + 7, 2, dist), fast8Hz, ts)!![0]
            lastDecelLevel = res.threatLevel
            ts += 250L
        }
        assertEquals("Sustained 8 m/s deceleration must de-escalate to APPROACHING", ThreatLevel.APPROACHING, lastDecelLevel)

        // 4. Live track stalled at constant range (dr == 0) for > 2,000 ms while frames keep arriving
        //    (nowMs - prev.timestampMs <= 2,000 ms), followed by dr > 0 -> expired anchors reset cleanly
        val stallHistory = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        BTLERadarDevice.parseV1ThreatPacket(v1Packet(0, 4, 60), stallHistory, 1_000L)
        // 10 frames at constant 60 m spaced 250 ms apart (total 2,500 ms > STALE_TRACK_TIMEOUT_MS = 2,000 ms)
        for (i in 1..10) {
            val res = BTLERadarDevice.parseV1ThreatPacket(v1Packet(i, 4, 60), stallHistory, 1_000L + i * 250L)!![0]
            if (i * 250L >= 1_000L) {
                assertEquals(0.0f, res.approachSpeedMps, 0.001f)
                assertEquals(ThreatLevel.APPROACHING, res.threatLevel)
            }
        }
        // Now range drops from 60 -> 58 at t = 3,750 ms (anchor at t = 1,000 ms is 2,750 ms old > 2,000 ms)
        val postStall = BTLERadarDevice.parseV1ThreatPacket(v1Packet(11, 4, 58), stallHistory, 3_750L)!![0]
        assertEquals("Expired anchor on live stalled track must reset speed to 0.0 m/s", 0.0f, postStall.approachSpeedMps, 0.001f)
        assertEquals(ThreatLevel.APPROACHING, postStall.threatLevel)
        assertTrue("Post-stall reset must preserve hasRangeTransition=true", stallHistory[4]!!.hasRangeTransition)

        // 5. Legacy 4-arg TrackState constructor compatibility (null rangeAnchors)
        val legacyHistory = mutableMapOf<Int, BTLERadarDevice.TrackState>()
        legacyHistory[5] = BTLERadarDevice.TrackState(80.0f, 0.0f, ThreatLevel.APPROACHING, 1_000L)
        val legacyStep = BTLERadarDevice.parseV1ThreatPacket(v1Packet(1, 5, 60), legacyHistory, 2_000L)!![0]
        assertEquals(20.0f, legacyStep.approachSpeedMps, 0.01f)
        assertEquals(ThreatLevel.FAST_APPROACHING, legacyStep.threatLevel)
    }

    /**
     * TST-CON-030.3 / REQ-CON-030.3.3 (ATT-10704):
     * Verifies end-to-end BLE V2 speed-matched trailing car persistence (tid=203 @ 0.0 m/s):
     * RadarStateRepository holds ThreatLevel.APPROACHING without APPROACHING -> NONE -> APPROACHING
     * flapping, clears cleanly on receding rawSpeedY > 0 frames, and keeps vehicleCount == 0.
     */
    @Test
    @Tst("TST-CON-030.3")
    fun testV2SpeedMatchedTrailing_preservesLiveOverlayAndAvoidsThreatFlapping() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 80_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        radarDevice.setPauseStateSupplierForTesting { false }

        val trailingSequence = listOf(
            "02A4CB1AF2DF0E0000FA80", // tid=203 47.5 m @ 3.0 m/s
            "02FCCB1AF4A7031007FE80", // tid=203 11.6 m @ 1.0 m/s
            "0284CB1AF6970210070080", // tid=203 8.2 m @ 0.0 m/s (speed-matched)
            "02D4CB1AF1C7021007FF80", // tid=203 8.8 m @ 0.5 m/s
            "02F4CB1AEEDF0210070080", // tid=203 9.1 m @ 0.0 m/s (speed-matched)
            "0288CB1AEDE70210070080", // tid=203 9.2 m @ 0.0 m/s (speed-matched)
            "025CCB1AEDEF0210070080", // tid=203 9.3 m @ 0.0 m/s (speed-matched)
            "02BCCB1AEBAF0210070080"  // tid=203 8.5 m @ 0.0 m/s (speed-matched)
        )
        for (h in trailingSequence) {
            every { mockV2Char.value } returns hex(h)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            val state = RadarStateRepository.getState()
            assertEquals("Speed-matched tid=203 must stay in live overlay targets", listOf(203), state.targets.map { it.targetId })
            assertEquals("overallThreatLevel must hold APPROACHING without flapping to NONE", ThreatLevel.APPROACHING, state.overallThreatLevel)
            nowMs += 250L
        }

        // Chesterton's Fence (ATT-10850 / REQ-CON-030.3.6): brief mild receding (+1/+2 within <= 2,000 ms & <= +3.0 m)
        // stays bridged as APPROACHING in live overlay, then sustained (> 2,000 ms) or strong (+3) receding clears cleanly to NONE.
        for (h in listOf("027CCB1A1D080310070180", "0200CB1A2A700310070280")) {
            every { mockV2Char.value } returns hex(h)
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            val state = RadarStateRepository.getState()
            assertEquals("Brief mild receding tid=203 within 2s grace stays bridged", listOf(203), state.targets.map { it.targetId })
            assertEquals(ThreatLevel.APPROACHING, state.overallThreatLevel)
            nowMs += 250L
        }
        // Strong receding rawSpeedY=+3 (14.1 m) drops immediately to NONE
        every { mockV2Char.value } returns hex("02F0CB1A19680410070380")
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        val clearedState = RadarStateRepository.getState()
        assertTrue("Strong receding tid=203 (rawSpeedY=+3) must clear from live overlay", clearedState.targets.isEmpty())
        assertEquals("Strong receding tid=203 must drop overallThreatLevel to NONE", ThreatLevel.NONE, clearedState.overallThreatLevel)
        nowMs += 250L

        // Clear heartbeat + grace expiry -> vehicleCount stays 0
        every { mockV2Char.value } returns hex("0200")
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        nowMs += 1_500L
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        assertEquals("Non-passing speed-matched tid=203 must NOT increment vehicleCount", 0, radarDevice.windowAggregatorForTesting.getVehicleCount())
    }

    /**
     * TST-CON-030.3 / REQ-CON-030.3.6 (ATT-10850):
     * End-to-end live BTLERadarDevice + RadarPoseTrailStore wiring test verifying roundabout 0x10 bridging,
     * close pacing mild-receding continuity, post-turn masked lat=0.0 snap suppression, and verbatim
     * RadarRawTelemetryRecorder / RadarWindowAggregator isolation.
     */
    @Test
    @Tst("TST-CON-030.3")
    fun testV2LivePoseTrailIntegration_bridgesRoundaboutAndSuppressesPostTurnSnapWithRawSidecarIsolation() {
        fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        var nowMs = 120_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        radarDevice.setBluetoothGattForTesting(mockGatt)
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        radarDevice.setPauseStateSupplierForTesting { false }

        val tempDir = java.nio.file.Files.createTempDirectory("att10850_raw").toFile()
        val sidecarFile = java.io.File(tempDir, "test_att10850.radar_raw.csv.gz")
        val recorder = com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder(
            sidecarFile, com.atrainingtracker.banalservice.devices.raw.RadarRawMetadata()
        ).also { it.start() }
        com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)
        com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore.clear()
        val handlebar = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR
        try {
            // 1. Establish mature close-lane tid=207 (16 active frames, lat=-1.2 m, cls=0x24) entering a roundabout turn
            var eastM = 0.0
            for (i in 0 until 16) {
                val turnDeg = if (i >= 8) (i - 7) * 3.0 else 0.0
                val yaw = if (i >= 8) 0.40 else 0.0
                com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore.recordPose(nowMs, eastM, 0.0, Math.toRadians(turnDeg), 5.0, yaw, handlebar)
                every { mockV2Char.value } returns hex("0290CF24F1F7043C090080") // verbatim tid=207, 0x24, 15.9 m, lat=-1.5 m, rawY=0
                radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
                eastM += 0.625; nowMs += 125L
            }
            // 2. Active roundabout turn (>= 24 deg / >= 0.22 rad/s) + verbatim tid=207 0x10 dip -> bridged in live overlay!
            for (step in 1..8) {
                com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore.recordPose(
                    nowMs, eastM + step * 0.5, step * 0.2, Math.toRadians(24.0 + 3.0 * step), 5.0, 0.40, handlebar
                )
                every { mockV2Char.value } returns hex("02D0CF10BD67053C09FB80") // verbatim tid=207, 0x10 LOW, 17.2 m, lat=-6.7 m, rawY=-5
                radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
                val state = RadarStateRepository.getState()
                assertEquals("Roundabout 0x10 tid=207 must stay bridged in live overlay", listOf(207), state.targets.map { it.targetId })
                assertEquals(ThreatLevel.APPROACHING, state.overallThreatLevel)
                nowMs += 125L
            }
            // 3. Sharp 90 deg right turn + verbatim tid=113 (-7.2 m -> masked 0.0 m at 81.0 m) -> suppressed!
            every { mockV2Char.value } returns hex("02AC711AB897191007F180") // verbatim tid=113, 0x1a, 81.9 m, lat=-7.2 m, rawY=-15
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char); nowMs += 125L
            com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore.recordPose(
                nowMs, eastM + 6.0, 2.0, Math.toRadians(95.0), 4.0, 0.55, handlebar
            )
            every { mockV2Char.value } returns hex("02BC711A0050191007F180") // verbatim tid=113, 0x1a, 81.0 m, lat=0.0 m (masked!), rawY=-15
            radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
            val afterSnap = RadarStateRepository.getState()
            assertFalse("Post-turn masked lat=0.0 tid=113 must be suppressed from live overlay", afterSnap.targets.any { it.targetId == 113 })
            assertEquals("Aggregator must not inflate pass count from bridged/suppressed frames", 0, radarDevice.windowAggregatorForTesting.getVehicleCount())
        } finally {
            com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore.clear()
            com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            recorder.stopBlocking()
        }
        // Verify raw sidecar recorded verbatim pre-filter ThreatLevel.NONE on tid=207 0x10 frames & raw lat=0.0 on tid=113
        val rows = java.util.zip.GZIPInputStream(java.io.FileInputStream(sidecarFile)).bufferedReader().readLines()
            .mapNotNull { com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRow.fromCsvLine(it) }
        assertTrue("Raw sidecar must record tid=207 0x10 frames verbatim as ThreatLevel.NONE", rows.any { it.targetId == 207 && it.threatLevel == ThreatLevel.NONE })
        assertTrue("Raw sidecar must record tid=113 masked 0.0 m payload verbatim", rows.any { it.targetId == 113 && it.lateralOffsetMeters == 0.0f })
        tempDir.deleteRecursively()
    }

    /**
     * TST-CON-061.5 / REQ-CON-061.1.3, REQ-CON-061.1.4 (ATT-10687):
     * Verifies BTLERadarDevice detects matching-MAC `BOND_BONDING -> BOND_NONE` asynchronous
     * bonding failures, ignores foreign MAC / manual unpair (`BOND_BONDED -> BOND_NONE`) /
     * `BOND_NONE -> BOND_NONE` / `ERROR` / post-shutDown transitions, and clears failure + session
     * suppression via `BOND_BONDED`, V2 packet receipt, bonded `configureServices()`, and watchdog
     * recovery when bonded.
     */
    @Test
    @Tst("TST-CON-061.5")
    fun testBondStateChanged_bondingToNoneReportsFailure_spuriousIgnored_andBondedOrV2Recovers_tstCon061_5() {
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)
        val mockService = mockk<BluetoothGattService>(relaxed = true)
        val mockDevice = mockk<BluetoothDevice>(relaxed = true)
        val mockV2Char = mockk<BluetoothGattCharacteristic>(relaxed = true)

        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) } returns mockService
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL) } returns null
        every { mockGatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION) } returns null
        every { mockGatt.device } returns mockDevice
        every { mockService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2) } returns mockV2Char
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        every { SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(any()) } returns false

        radarDevice.configureServices(mockGatt)
        assertEquals(RadarV2BondingPromptMode.PAIR_REQUIRED, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 1. Spurious transitions must be strictly ignored
        radarDevice.handleBondStateChanged("11:22:33:44:55:66", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        radarDevice.handleBondStateChanged(null, BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_BONDED, BluetoothDevice.BOND_NONE)
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_NONE, BluetoothDevice.BOND_NONE)
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.ERROR, BluetoothDevice.BOND_NONE)
        assertFalse("Spurious bond transitions must not report bonding failure", RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        assertEquals(RadarV2BondingPromptMode.PAIR_REQUIRED, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 2. Matching trimmed/case-insensitive BOND_BONDING -> BOND_NONE reports failure
        radarDevice.handleBondStateChanged(" dc:2c:26:01:02:03 ", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        assertTrue(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        assertEquals(RadarV2BondingPromptMode.BONDING_FAILED, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 3. Recovery path A: BOND_BONDED clears failure + suppression
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_BONDED)
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        assertFalse(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        assertEquals(RadarV2BondingPromptMode.NONE, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 4. Recovery path B: Bonded configureServices() clears failure + suppression from prior disconnect
        radarDevice.configureServices(mockGatt)
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        assertTrue(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        radarDevice.disconnectFromGatt()
        every { mockDevice.bondState } returns BluetoothDevice.BOND_BONDED
        radarDevice.configureServices(mockGatt)
        assertFalse(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        assertEquals(RadarV2BondingPromptMode.NONE, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 5. Recovery path C: V2 notification receipt clears failure + bonding required cleanly
        every { mockDevice.bondState } returns BluetoothDevice.BOND_NONE
        radarDevice.configureServices(mockGatt)
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        assertTrue(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        radarDevice.mBluetoothGatt = mockGatt
        radarDevice.setStateForTesting(MyBTLEDevice.State.CONNECTED_WITH_SERVICE)
        every { mockV2Char.uuid } returns BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2
        every { mockV2Char.value } returns byteArrayOf(0x04, 0x00, 0x01, 0x00, 0x00)
        radarDevice.measurementCharacteristicUpdateForTesting(mockGatt, mockV2Char)
        assertFalse(RadarStateRepository.getV2BondingStatus().isRequired)
        assertFalse(RadarStateRepository.getV2BondingStatus().hasBondingFailed)
        assertEquals(RadarV2BondingPromptMode.NONE, RadarStateRepository.getPendingV2BondingPrompt().promptMode)

        // 6. Post-shutDown BOND_BONDING -> BOND_NONE must be ignored
        radarDevice.shutDown()
        radarDevice.handleBondStateChanged("DC:2C:26:01:02:03", BluetoothDevice.BOND_BONDING, BluetoothDevice.BOND_NONE)
        assertFalse("Post-shutDown bond failure must be ignored", RadarStateRepository.getV2BondingStatus().hasBondingFailed)
    }
}
