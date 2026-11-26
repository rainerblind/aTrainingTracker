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

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.google.android.gms.maps.model.LatLng
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying null-safe barometric altitude sensor initialization,
 * raw altitude fallback, and correction dispatch (REQ-CON-013, TST-CON-004, ATT-1353).
 */
// Linked test specs: TST-CON-002, TST-BUG-007, TST-FIL-051, TST-FIL-051.2, TST-FIL-051.3
class AltitudeFromPressureDeviceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockHardwareSensorManager: SensorManager
    private lateinit var mockPressureSensor: Sensor
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private lateinit var mockKnownLocationsDbManager: KnownLocationsDatabaseManager

    private lateinit var latSensor: MySensor<Number>
    private lateinit var lngSensor: MySensor<Number>
    private lateinit var accuracySensor: MySensor<Number>

    private val intentExtras = mutableMapOf<String, Any>()

    @Before
    fun setUp() {
        intentExtras.clear()

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers {
            intentExtras[firstArg()] = secondArg<Double>()
            self as Intent
        }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers {
            intentExtras[firstArg()] = secondArg<Long>()
            self as Intent
        }
        every { anyConstructed<Intent>().getDoubleExtra(any<String>(), any<Double>()) } answers {
            (intentExtras[firstArg()] as? Double) ?: secondArg()
        }
        every { anyConstructed<Intent>().getLongExtra(any<String>(), any<Long>()) } answers {
            (intentExtras[firstArg()] as? Long) ?: secondArg()
        }
        every { anyConstructed<Intent>().action } answers { AltitudeFromPressureDevice.ALTITUDE_CORRECTION_INTENT }

        mockkStatic(SensorManager::class)
        every { SensorManager.getAltitude(any(), any()) } answers {
            val pressure = secondArg<Float>()
            (44330.0 * (1.0 - Math.pow((pressure / 1013.25), 0.19029495718363465))).toFloat()
        }

        mockkStatic(DevicesDatabaseManager::class)
        mockDevicesDbManager = mockk(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager
        every { mockDevicesDbManager.getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_PRESSURE) } returns 201L

        mockkStatic(KnownLocationsDatabaseManager::class)
        mockKnownLocationsDbManager = mockk(relaxed = true)
        every { KnownLocationsDatabaseManager.getInstance(any()) } returns mockKnownLocationsDbManager

        mockPressureSensor = mockk(relaxed = true)
        mockHardwareSensorManager = mockk(relaxed = true)
        every { mockHardwareSensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockPressureSensor

        mockContext = mockk(relaxed = true)
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockHardwareSensorManager
        every { mockContext.packageName } returns "com.atrainingtracker"

        mockSensorManager = mockk(relaxed = true)

        latSensor = MySensor(mockk(relaxed = true), SensorType.LATITUDE)
        lngSensor = MySensor(mockk(relaxed = true), SensorType.LONGITUDE)
        accuracySensor = MySensor(mockk(relaxed = true), SensorType.ACCURACY)
        every { mockSensorManager.getSensor(SensorType.LATITUDE) } returns latSensor
        every { mockSensorManager.getSensor(SensorType.LONGITUDE) } returns lngSensor
        every { mockSensorManager.getSensor(SensorType.ACCURACY) } returns accuracySensor
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /**
     * TST-CON-004.1: Cold-start null sensor value resilience.
     * When mAltitudeSensor.getValue() is null, setAltitudeCorrection falls back to mLastRawAltitude.
     */
    @Test
    fun testSetAltitudeCorrection_whenSensorValueNull_fallsBackToLastRawAltitude() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val altitudeSensor = device.altitudeSensor
        assertNotNull("Altitude sensor must be created", altitudeSensor)
        assertNull("On cold-start, sensor value must be null", altitudeSensor.value)

        // Set valid raw altitude (simulating pressure sensor fired first reading)
        device.lastRawAltitude = 500.0

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit

        // Act: target location reference altitude is 520.0m
        device.setAltitudeCorrection(520.0)

        // Assert: correction should be 520.0 - 500.0 = +20.0m
        assertEquals(20.0, device.altitudeCorrection, 0.001)

        // Verify broadcast was dispatched
        verify(exactly = 1) { mockContext.sendBroadcast(any()) }
        assertEquals(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_INTENT, broadcastSlot.captured.action)
        assertEquals(20.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 0.001)
    }

    /**
     * TST-CON-008.1: Post-warmup calibration calculates absolute offset from raw pressure and emits delta.
     */
    @Test
    fun testSetAltitudeCorrection_whenSensorValuePresent_calculatesDeltaFromCurrentValue() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 500.0
        // Set initial correction of +10.0m (target was 510.0m)
        device.setAltitudeCorrection(510.0)
        assertEquals(10.0, device.altitudeCorrection, 0.001)

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit
        clearMocks(mockContext, answers = false)

        // Act: update target altitude to 520.0m
        device.setAltitudeCorrection(520.0)

        // Assert: new absolute correction is 520.0 - 500.0 = +20.0m
        assertEquals(20.0, device.altitudeCorrection, 0.001)

        // Verify broadcast was dispatched with the delta offset (20.0 - 10.0 = +10.0m)
        verify(exactly = 1) { mockContext.sendBroadcast(any()) }
        assertEquals(10.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 0.001)
        assertEquals(520.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)
    }

    /**
     * TST-CON-008.2: Oscillation immunity under repeated calibration calls (The "Kurz zum Bäcker #14" feedback defect reproduction).
     * Simulates 10 interleaved cycles of handlePressureMeasurement and setAltitudeCorrection(507.0).
     */
    @Test
    fun testSetAltitudeCorrection_repeatedCalls_doesNotOscillate() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 450.0

        val broadcastList = mutableListOf<Double>()
        every { mockContext.sendBroadcast(any()) } answers {
            val intent = firstArg<Intent>()
            broadcastList.add(intent.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0))
        }

        // First calibration to 507.0m
        device.setAltitudeCorrection(507.0)
        assertEquals(57.0, device.altitudeCorrection, 0.001)
        assertEquals(507.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)
        assertEquals(1, broadcastList.size)
        assertEquals(57.0, broadcastList[0], 0.001)

        // Simulate 10 sequential iterations of pressure events and re-calibration
        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 450.0f

        for (i in 1..10) {
            device.handlePressureMeasurement(testPressure)
            assertEquals("Sensor value must stay locked at 507.0 after pressure measurement", 507.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)
            assertEquals("Correction must not oscillate to 0.0", 57.0, device.altitudeCorrection, 0.001)

            // Re-invoke setAltitudeCorrection with same target altitude (507.0m)
            device.setAltitudeCorrection(507.0)
            assertEquals("Correction must remain strictly 57.0m", 57.0, device.altitudeCorrection, 0.001)
            assertEquals("Sensor reading must remain 507.0m", 507.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)
        }

        // Zero additional broadcasts must have been emitted across all 10 re-calibrations!
        assertEquals("No additional broadcasts during redundant calibration loop", 1, broadcastList.size)
    }

    /**
     * TST-CON-008.3: Calibrate idempotency skips redundant work.
     */
    @Test
    fun testCalibrate_idempotency_skipsRedundantWork() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 450.0

        var broadcastCount = 0
        every { mockContext.sendBroadcast(any()) } answers { broadcastCount++ }

        // Initial calibration
        val firstResult = device.calibrate(507.0)
        assertTrue(firstResult)
        assertTrue(device.isCalibrated)
        assertEquals(1, broadcastCount)

        // Second calibration with same reference altitude
        val secondResult = device.calibrate(507.0)
        assertTrue("Idempotent calibrate returns true immediately", secondResult)
        assertEquals("Zero additional broadcasts on idempotent call", 1, broadcastCount)
    }

    /**
     * TST-CON-004.3: Double-fault graceful degradation.
     * When both mAltitudeSensor.getValue() is null and mLastRawAltitude is NaN, returns cleanly.
     */
    @Test
    fun testSetAltitudeCorrection_whenBothSensorValueAndLastRawAltitudeUnavailable_handlesGracefully() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        assertNull(device.altitudeSensor.value)
        assertTrue(device.lastRawAltitude.isNaN())

        // Act
        device.setAltitudeCorrection(520.0)

        // Assert: no crash, correction remains default 0.0, zero broadcasts sent
        assertEquals(0.0, device.altitudeCorrection, 0.001)
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
    }

    /**
     * TST-CON-004.4: Zero-correction suppression.
     * When calculated correction is 0.0, no broadcast is emitted.
     */
    @Test
    fun testSetAltitudeCorrection_whenCorrectionIsZero_suppressesBroadcast() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 520.0

        // Act: target altitude matches current raw value
        device.setAltitudeCorrection(520.0)

        // Assert
        assertEquals(0.0, device.altitudeCorrection, 0.001)
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
    }

    /**
     * TST-CON-004.5: End-to-end cold-start sensor event integration (The ATT-1353 Crash Reproduction).
     * Simulates delivering the first pressure measurement when GPS location is already known.
     */
    @Test
    fun testOnSensorChanged_coldStartWithKnownLocation_initializesAndEmitsWithoutCrashing() {
        // Arrange
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)

        // GPS coordinates already available with trusted accuracy (<= 15 m)
        latSensor.newValue(48.65)
        lngSensor.newValue(9.06)
        accuracySensor.newValue(5.0)

        // Known location found at (48.65, 9.06) with reference altitude 520.0m
        val mockLocation = KnownLocationsDatabaseManager.MyLocation(
            1L,
            48.65,
            9.06,
            "Home Test Base",
            520.0,
            50,
            10
        )
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns mockLocation

        // Mock SensorManager.getAltitude to return 500.0f for this test pressure value
        val testPressure = 954.61f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 500.0f

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit

        // Act: dispatch the first pressure measurement
        device.handlePressureMeasurement(testPressure)

        // Assert: initialized without NullPointerException / SIGABRT
        assertTrue("Pressure sensor must be marked initialized", device.isPressureSensorInitialized)
        assertEquals("Raw altitude must be 500.0", 500.0, device.lastRawAltitude, 0.001)
        assertEquals("Altitude correction must be +20.0", 20.0, device.altitudeCorrection, 0.001)

        // Sensor value must now reflect corrected reference altitude (500 + 20 = 520)
        assertEquals(520.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)

        // Verify broadcast was dispatched
        verify(exactly = 1) { mockContext.sendBroadcast(any()) }
        assertEquals(20.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 0.001)

        // ATT-1447 / REQ-DAT-015 / TST-DAT-010.1: Altimeter calibration operates read-only on sensor warmup.
        // verify learnLocation is NEVER invoked on sensor initialization.
        verify(exactly = 0) {
            mockKnownLocationsDbManager.learnLocation(any<LatLng>(), any(), any())
        }
    }

    /**
     * TST-DAT-009.4: When known location is NOT found, raw altitude is emitted without correction,
     * and learnLocation is NOT called synchronously (preventing speculative uncalibrated entries).
     */
    @Test
    fun testOnSensorChanged_whenKnownLocationNotFound_doesNotTriggerCorrection() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)

        latSensor.newValue(48.65)
        lngSensor.newValue(9.06)
        accuracySensor.newValue(5.0)

        // No known location found
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns null

        val testPressure = 954.61f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 500.0f

        // Act
        device.handlePressureMeasurement(testPressure)

        // Assert
        assertTrue(device.isPressureSensorInitialized)
        assertEquals(0.0, device.altitudeCorrection, 0.001)
        assertEquals(500.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
        verify(exactly = 0) { mockKnownLocationsDbManager.learnLocation(any<LatLng>(), any(), any()) }
    }

    /**
     * TST-UI-153.1: Explicit calibration via calibrate(referenceAltitude) when raw altitude is ready.
     * Updates correction, marks calibrated, and broadcasts ALTITUDE_CORRECTION_INTENT.
     */
    @Test
    fun testCalibrate_whenRawAltitudeAvailable_setsCorrectionAndMarksCalibrated() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 366.0
        assertFalse("Initially not calibrated", device.isCalibrated)

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit

        // Act: calibrate to 436.0m
        val result = device.calibrate(436.0)

        // Assert
        assertTrue("Calibration accepted immediately", result)
        assertTrue("Device reports calibrated", device.isCalibrated)
        assertEquals(70.0, device.altitudeCorrection, 0.001) // 436.0 - 366.0

        verify(exactly = 1) { mockContext.sendBroadcast(any()) }
        assertEquals(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_INTENT, broadcastSlot.captured.action)
        assertEquals(70.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 0.001)
    }

    /**
     * TST-UI-153.2: Deferred calibration via calibrate(referenceAltitude) during sensor warmup.
     * When lastRawAltitude is NaN, pending reference altitude is saved and applied on the first pressure reading.
     */
    @Test
    fun testCalibrate_whenRawAltitudeUnavailable_defersCalibrationUntilFirstPressureMeasurement() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        assertTrue(device.lastRawAltitude.isNaN())
        assertFalse(device.isCalibrated)

        // Act 1: calibrate requested before sensor has emitted any pressure reading
        val result = device.calibrate(436.0)
        assertFalse("Calibration returned false indicating queued for sensor warmup", result)
        assertFalse("Device is NOT yet calibrated until raw reading arrives", device.isCalibrated)
        assertEquals(0.0, device.altitudeCorrection, 0.001)

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit

        // Act 2: first pressure reading arrives (raw altitude = 366.0m)
        val testPressure = 970.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 366.0f
        device.handlePressureMeasurement(testPressure)

        // Assert: pending calibration applied
        assertTrue("Device is now calibrated", device.isCalibrated)
        assertEquals(70.0, device.altitudeCorrection, 0.001) // 436 - 366
        assertEquals(436.0, (device.altitudeSensor.value as Number).toDouble(), 0.001)

        verify(exactly = 1) { mockContext.sendBroadcast(any()) }
        assertEquals(70.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 0.001)
    }

    /**
     * TST-UI-153.3: Calibration state resets cleanly on device shutDown().
     */
    @Test
    fun testShutDown_resetsCalibrationState() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        device.lastRawAltitude = 366.0
        device.calibrate(436.0)
        assertTrue(device.isCalibrated)

        // Constructor registered receivers (MyDevice accumulator receiver + GPS provider receiver)
        verify(exactly = 2) { ContextCompat.registerReceiver(any(), any(), any(), any()) }

        // Act
        device.shutDown()

        // Assert
        assertFalse("isCalibrated must be reset on shutdown", device.isCalibrated)
        // No redundant registerReceiver was called during shutDown; count remains 2
        verify(exactly = 2) { ContextCompat.registerReceiver(any(), any(), any(), any()) }
    }

    /**
     * TST-TRK-057.3: Calibration baseline spike immunity (REQ-TRK-057.2).
     * Calibration during a +40m transient pulse anchors to the filtered baseline,
     * preventing permanent calibration distortion.
     */
    @Test
    fun testCalibrationBaseline_anchorsToFilteredAltitudeDuringSpike() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val normalPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, normalPressure) } returns 450.0f

        // Feed normal baseline for 10 samples
        repeat(10) {
            device.handlePressureMeasurement(normalPressure)
        }
        assertEquals("Filtered baseline should be 450.0m", 450.0, device.filteredRawAltitude, 0.5)

        // Simulate a sudden +40m compression transient
        val spikePressure = 955.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, spikePressure) } returns 490.0f
        device.handlePressureMeasurement(spikePressure)

        // Raw altitude is 490.0, but filtered baseline should remain ~450.0
        assertEquals(490.0, device.lastRawAltitude, 0.001)
        assertEquals(450.0, device.filteredRawAltitude, 1.0)

        val broadcastSlot = slot<Intent>()
        every { mockContext.sendBroadcast(capture(broadcastSlot)) } returns Unit

        // Calibrate to 500.0m during the spike
        val calibrated = device.calibrate(500.0)
        assertTrue(calibrated)

        // Target: 500.0 - 450.0 = +50.0m. Without filter, it would have been 500.0 - 490.0 = +10.0m (40m error).
        assertEquals("Correction offset must anchor to filtered baseline (approx +50m)", 50.0, device.altitudeCorrection, 1.5)
        assertEquals(50.0, broadcastSlot.captured.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0), 1.5)
    }

    // REQ-STB-025.3 / TST-STB-025.3: Silent resume re-anchoring before & after first TYPE_PRESSURE emits zero retroactive broadcast
    @Test
    fun testReanchorSilently_beforeAndAfterFirstPressure_alignsWithoutRetroactiveBroadcast_TST_STB_025_3() {
        val rawIsaPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, rawIsaPressure) } returns 450.8f

        // 1. Pre-pressure silent re-anchor (dedicated silent-pending flag path)
        val deviceBefore = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        deviceBefore.reanchorSilently(430.6)
        deviceBefore.handlePressureMeasurement(rawIsaPressure)

        assertTrue("Pre-pressure silent re-anchor must mark sensor initialized", deviceBefore.isPressureSensorInitialized)
        assertTrue("Pre-pressure silent re-anchor must mark sensor calibrated", deviceBefore.isCalibrated)
        assertEquals("Correction offset must absorb -20.2 m ISA jump", -20.2, deviceBefore.altitudeCorrection, 0.05)
        assertEquals(
            "Published altitude must match lastAltitudeM (430.6 m)",
            430.6,
            (deviceBefore.altitudeSensor.value as Number).toDouble(),
            0.05
        )
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }

        // 2. Post-pressure silent re-anchor (when pressure already arrived before applyResumedState)
        val deviceAfter = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        deviceAfter.handlePressureMeasurement(rawIsaPressure)
        deviceAfter.reanchorSilently(430.6)

        assertTrue(deviceAfter.isPressureSensorInitialized)
        assertTrue(deviceAfter.isCalibrated)
        assertEquals(-20.2, deviceAfter.altitudeCorrection, 0.05)
        assertEquals(430.6, (deviceAfter.altitudeSensor.value as Number).toDouble(), 0.05)
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
    }

    private fun offsetLatNorth(lat: Double, metersNorth: Double): Double = lat + (metersNorth / 111194.9266)

    /**
     * TST-FIL-051.2: RAM-first GNSS accuracy pre-gate defers initPressureSensor() during coarse/indoor
     * startup with ZERO SQLite getMyLocation() calls and leaves isPressureSensorInitialized == false,
     * then initializes cleanly on the first trusted (<= 15 m) fix.
     */
    @Test
    fun testColdIndoorUntrustedAccuracy_defersInitWithZeroSqliteQueriesUntilTrustedFix_tstFil051_2() {
        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val homeLat = 48.655000
        val homeLon = 9.060000
        latSensor.newValue(offsetLatNorth(homeLat, 2.8))
        lngSensor.newValue(homeLon)

        val homeLoc = KnownLocationsDatabaseManager.MyLocation(
            1L, homeLat, homeLon, "Zu Hause", 438.0, 300, 40, true, ElevationSource.MANUAL_USER
        )
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns homeLoc

        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 418.0f

        // 15 pressure events across untrusted accuracies (null, 25 m, 0 m, NaN) -> 0 SQLite queries, uninitialized
        for (badAcc in listOf<Double?>(null, 25.0, 25.0, 25.0, 0.0, Double.NaN, 15.1, 40.0)) {
            accuracySensor.newValue(badAcc)
            device.handlePressureMeasurement(testPressure)
        }
        assertFalse("Must stay uninitialized during untrusted indoor fixes", device.isPressureSensorInitialized)
        assertFalse(device.isCalibrated)
        verify(exactly = 0) { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) }
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }

        // User steps outside -> GNSS accuracy tightens to 5.0 m -> single-shot init & calibration!
        accuracySensor.newValue(5.0)
        device.handlePressureMeasurement(testPressure)

        assertTrue(device.isPressureSensorInitialized)
        assertTrue(device.isCalibrated)
        assertEquals(20.0, device.altitudeCorrection, 0.05)
        assertEquals(438.0, (device.altitudeSensor.value as Number).toDouble(), 0.05)
        verify(exactly = 1) { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) }

        // Subsequent pressure events must NOT re-query SQLite
        repeat(5) { device.handlePressureMeasurement(testPressure) }
        verify(exactly = 1) { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) }
        device.shutDown()
    }

    /**
     * TST-FIL-051.2: Warmup at the outer 198.5 m rim of an unlocked KnownLocation must NOT calibrate
     * to the center's 452 m altitude and must NOT call upsertLocationByGeofence (which would overwrite
     * the KnownLocation in DB), instead using read-only DEM baseline (435 m).
     */
    @Test
    fun testOuterRimWarmup_suppressesKnownLocationUsesReadOnlyDemBaselineWithoutDbOverwrite_tstFil051_2() {
        val mockElevationService = mockk<ElevationService>()
        mockkObject(ElevationService.Companion)
        every { ElevationService.getInstance() } returns mockElevationService

        val demDone = CountDownLatch(1)
        every { mockElevationService.fetchElevation(any(), any()) } answers {
            ElevationResult.Success(435.0, firstArg(), secondArg())
        }

        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val centerLat = 48.660000
        val centerLon = 9.070000
        latSensor.newValue(offsetLatNorth(centerLat, 198.5))
        lngSensor.newValue(centerLon)
        accuracySensor.newValue(5.0)

        val hillsideLoc = KnownLocationsDatabaseManager.MyLocation(
            2L, centerLat, centerLon, "Straße Ohne Straßennamen, Schönaich", 452.0, 200, 2, false, ElevationSource.INTERNET_DEM
        )
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns hillsideLoc

        val broadcastDeltas = mutableListOf<Double>()
        every { mockContext.sendBroadcast(any()) } answers {
            val intent = firstArg<Intent>()
            broadcastDeltas.add(intent.getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0))
            demDone.countDown()
        }

        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 421.0f

        device.handlePressureMeasurement(testPressure)
        assertTrue("Read-only DEM baseline must complete", demDone.await(3, TimeUnit.SECONDS))

        assertTrue(device.isPressureSensorInitialized)
        assertTrue(device.isCalibrated)
        // Anchored to read-only DEM (435 - 421 = +14 m), NEVER to distant center (452 - 421 = +31 m)
        assertEquals(14.0, device.altitudeCorrection, 0.1)
        assertEquals(1, broadcastDeltas.size)
        assertEquals(14.0, broadcastDeltas[0], 0.1)
        verify(exactly = 0) {
            mockKnownLocationsDbManager.upsertLocationByGeofence(any(), any(), any(), any(), any(), any())
        }
        device.shutDown()
    }

    /**
     * TST-FIL-051.2: A slow async DEM callback finishing after an intervening manual or center
     * calibration must be ignored by applyAsyncDemBaselineIfUncalibrated (0 overwrite, 0 extra broadcast).
     */
    @Test
    fun testStaleAsyncDemCompletion_afterInterveningCalibration_isIgnoredWithoutOverwriteOrBroadcast_tstFil051_2() {
        val mockElevationService = mockk<ElevationService>()
        mockkObject(ElevationService.Companion)
        every { ElevationService.getInstance() } returns mockElevationService

        val demStarted = CountDownLatch(1)
        val releaseDem = CountDownLatch(1)
        val demFinished = CountDownLatch(1)
        every { mockElevationService.fetchElevation(any(), any()) } answers {
            demStarted.countDown()
            releaseDem.await(3, TimeUnit.SECONDS)
            ElevationResult.Success(420.0, firstArg(), secondArg())
        }

        val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val centerLat = 48.660000
        val centerLon = 9.070000
        latSensor.newValue(offsetLatNorth(centerLat, 198.5))
        lngSensor.newValue(centerLon)
        accuracySensor.newValue(5.0)
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns KnownLocationsDatabaseManager.MyLocation(
            2L, centerLat, centerLon, "Rim", 452.0, 200, 1, false, ElevationSource.INTERNET_DEM
        )

        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 415.0f

        val broadcastDeltas = mutableListOf<Double>()
        every { mockContext.sendBroadcast(any()) } answers {
            broadcastDeltas.add(firstArg<Intent>().getDoubleExtra(AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE, 0.0))
        }

        // Kick off rim read-only async DEM fetch
        device.handlePressureMeasurement(testPressure)
        assertTrue("Async DEM fetch must start", demStarted.await(3, TimeUnit.SECONDS))

        // Intervening manual/center calibration arrives BEFORE slow DEM finishes
        assertTrue(device.calibrate(445.0))
        assertEquals(30.0, device.altitudeCorrection, 0.1)
        assertEquals(1, broadcastDeltas.size)

        // Release slow DEM response (420 m) and wait briefly for executor task to drain
        releaseDem.countDown()
        // Direct synchronous verification + executor drain via second task
        device.applyAsyncDemBaselineIfUncalibrated(420.0)
        demFinished.await(150, TimeUnit.MILLISECONDS)

        // Must retain 445.0 m (+30 m correction) with ZERO overwrite and ZERO second broadcast
        assertEquals(30.0, device.altitudeCorrection, 0.1)
        assertEquals(1, broadcastDeltas.size)
        device.shutDown()
    }

    /**
     * TST-FIL-051.2: Unlocked KnownLocation disagreeing > 15 m with local cached DEM is rejected
     * even within 10 m, while locked/MANUAL_USER stays authoritative.
     */
    @Test
    fun testUnlockedDemMismatchRejected_vsLockedManualUserAllowed_tstFil051_2() {
        val mockElevationService = mockk<ElevationService>()
        mockkObject(ElevationService.Companion)
        every { ElevationService.getInstance() } returns mockElevationService
        every { mockElevationService.fetchElevation(any(), any()) } returns ElevationResult.NetworkError("offline")

        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 420.0f

        // 1. Unlocked AUTO_LEARNED 452 m vs local DEM 435 m (17 m diff) at d = 10 m -> rejected
        val unlockedDevice = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        unlockedDevice.setLocalDemLookupForTesting { _, _ -> 435.0 }
        latSensor.newValue(offsetLatNorth(48.660000, 10.0))
        lngSensor.newValue(9.070000)
        accuracySensor.newValue(5.0)
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns KnownLocationsDatabaseManager.MyLocation(
            10L, 48.660000, 9.070000, "Stale Unlocked", 452.0, 200, 1, false, ElevationSource.AUTO_LEARNED
        )
        unlockedDevice.handlePressureMeasurement(testPressure)
        assertFalse("Unlocked >15m DEM mismatch must not calibrate to stale KnownLocation", unlockedDevice.isCalibrated)
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
        unlockedDevice.shutDown()

        // 2. Locked MANUAL_USER 452 m vs local DEM 435 m at d = 10 m -> authoritative, allowed
        val lockedDevice = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        lockedDevice.setLocalDemLookupForTesting { _, _ -> 435.0 }
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns KnownLocationsDatabaseManager.MyLocation(
            11L, 48.660000, 9.070000, "Surveyed Peak", 452.0, 200, 5, true, ElevationSource.MANUAL_USER
        )
        lockedDevice.handlePressureMeasurement(testPressure)
        assertTrue("Locked MANUAL_USER must calibrate authoritatively", lockedDevice.isCalibrated)
        assertEquals(32.0, lockedDevice.altitudeCorrection, 0.1)
        lockedDevice.shutDown()

        // 3. Guard against null myLocation.latLng / null source (Java interop safety)
        val nullFieldsDevice = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        val mockBrokenLoc = mockk<KnownLocationsDatabaseManager.MyLocation>(relaxed = true)
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns mockBrokenLoc
        nullFieldsDevice.handlePressureMeasurement(testPressure)
        assertTrue(nullFieldsDevice.isPressureSensorInitialized)
        assertFalse(nullFieldsDevice.isCalibrated)
        nullFieldsDevice.shutDown()
    }

    /**
     * TST-FIL-051.3: Replays all 4 rim points from the 3 Pixel 10 sessions through
     * AltitudeFromPressureDevice warmup verifying zero spurious KnownLocation calibrations,
     * while Zu Hause center (d = 2.8 m) calibrates accurately to 438.0 m.
     */
    @Test
    fun testEmpiricalPixel10RimWarmupSessions_zeroSpuriousKnownLocationCalibrations_tstFil051_3() {
        val mockElevationService = mockk<ElevationService>()
        mockkObject(ElevationService.Companion)
        every { ElevationService.getInstance() } returns mockElevationService
        every { mockElevationService.fetchElevation(any(), any()) } returns ElevationResult.NetworkError("offline")

        val testPressure = 960.0f
        every { SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, testPressure) } returns 421.0f

        data class RimCase(val name: String, val distM: Double, val radiusM: Int, val centerAlt: Double)
        val rimCases = listOf(
            RimCase("Straße Ohne Straßennamen, Schönaich", 198.5, 200, 452.0),
            RimCase("Silcherstraße, Schönaich", 199.7, 200, 441.0),
            RimCase("Böblinger Straße", 197.4, 200, 435.0),
            RimCase("Bahnhofstraße", 199.6, 200, 448.0),
            RimCase("Zu Hause Rim", 295.0, 300, 438.0)
        )

        val rimDevices = mutableListOf<AltitudeFromPressureDevice>()
        for (c in rimCases) {
            val device = AltitudeFromPressureDevice(mockContext, mockSensorManager)
            latSensor.newValue(offsetLatNorth(48.660000, c.distM))
            lngSensor.newValue(9.070000)
            accuracySensor.newValue(5.0)
            every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns KnownLocationsDatabaseManager.MyLocation(
                100L, 48.660000, 9.070000, c.name, c.centerAlt, c.radiusM, 1, false, ElevationSource.INTERNET_DEM
            )
            device.handlePressureMeasurement(testPressure)
            assertFalse("Rim case ${c.name} at ${c.distM}m must NOT calibrate", device.isCalibrated)
            assertEquals(0.0, device.altitudeCorrection, 0.001)
            rimDevices.add(device)
        }
        verify(exactly = 0) { mockContext.sendBroadcast(any()) }
        rimDevices.forEach { it.shutDown() }

        // Zu Hause center (d = 2.8 m) calibrates accurately to 438.0 m
        val homeDevice = AltitudeFromPressureDevice(mockContext, mockSensorManager)
        latSensor.newValue(offsetLatNorth(48.655000, 2.8))
        lngSensor.newValue(9.060000)
        accuracySensor.newValue(4.5)
        every { mockKnownLocationsDbManager.getMyLocation(any<LatLng>()) } returns KnownLocationsDatabaseManager.MyLocation(
            1L, 48.655000, 9.060000, "Zu Hause", 438.0, 300, 50, true, ElevationSource.MANUAL_USER
        )
        homeDevice.handlePressureMeasurement(testPressure)
        assertTrue(homeDevice.isCalibrated)
        assertEquals(17.0, homeDevice.altitudeCorrection, 0.1)
        assertEquals(438.0, (homeDevice.altitudeSensor.value as Number).toDouble(), 0.1)
        homeDevice.shutDown()
    }
}
