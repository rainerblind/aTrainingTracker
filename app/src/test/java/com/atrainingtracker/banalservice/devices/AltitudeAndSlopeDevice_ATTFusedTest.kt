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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [AltitudeAndSlopeDevice_ATTFused] lifecycle, sensor registration,
 * pressure and DEM ingestion, kinematic prediction, and metrics emission
 * (REQ-FIL-016.1, REQ-FIL-016.4, TST-FIL-016.4, ATT-6279).
 */
@Suppress("ClassNaming")
class AltitudeAndSlopeDevice_ATTFusedTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private lateinit var mockHardwareSensorManager: SensorManager

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        mockkStatic(SensorManager::class)
        every { SensorManager.getAltitude(any(), any()) } answers {
            val pressure = secondArg<Float>()
            (44330.0 * (1.0 - Math.pow((pressure / 1013.25), 0.19029495718363465))).toFloat()
        }

        mockContext = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockDevicesDbManager = mockk(relaxed = true)
        mockHardwareSensorManager = mockk(relaxed = true)

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager
        every { mockDevicesDbManager.altitudeAndSlopeAttFusedDeviceId } returns 42L

        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockHardwareSensorManager
        every { mockContext.getString(any()) } returns "ATT Fused (Höhe und Steigung)"
        every { mockContext.packageName } returns "com.atrainingtracker"

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Float>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Int>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }

        mockkObject(AttFusedAltitudePreferences)
        every { AttFusedAltitudePreferences.isEffectiveBarometerActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveSpeedActive(any()) } returns true
        every { AttFusedAltitudePreferences.getEffectiveState(any()) } answers {
            AttFusedAltitudePreferences.EffectiveState(
                isBarometerActive = AttFusedAltitudePreferences.isEffectiveBarometerActive(firstArg()),
                isDemActive = AttFusedAltitudePreferences.isEffectiveDemActive(firstArg()),
                isGpsActive = AttFusedAltitudePreferences.isEffectiveGpsActive(firstArg()),
                isSpeedActive = AttFusedAltitudePreferences.isEffectiveSpeedActive(firstArg())
            )
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testDeviceCreation_registersAllFiveSensors() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)

        assertNotNull("Altitude sensor must be created", device.mAltitudeSensor)
        assertNotNull("Slope sensor must be created", device.mSlopeSensor)
        assertNotNull("Vertical speed sensor must be created", device.mVerticalSpeedSensor)
        assertNotNull("Ascent sensor must be created", device.mAscentSensor)
        assertNotNull("Descent sensor must be created", device.mDescentSensor)

        val registeredTypes = device.sensors.map { it.sensorType }
        assertTrue(registeredTypes.contains(SensorType.ALTITUDE))
        assertTrue(registeredTypes.contains(SensorType.SLOPE))
        assertTrue(registeredTypes.contains(SensorType.VERTICAL_SPEED))
        assertTrue(registeredTypes.contains(SensorType.ASCENT))
        assertTrue(registeredTypes.contains(SensorType.DESCENT))
    }

    @Test
    fun testHandlePressureMeasurement_initializesAndPublishesAltitude() {
        // 1. 3-State mode (DEM active): initializes EKF on sample #1, defers unanchored emission during 5 s grace (REQ-FIL-040.3),
        //    and falls back cleanly at >= 5 s if offline.
        val device3State = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device3State.handlePressureMeasurement(1013.25f, 1000L)
        assertTrue("EKF must be initialized after first measurement", device3State.ekf.isInitialized)
        assertEquals(0.0, device3State.ekf.altitude, 1.0)
        assertEquals("Unanchored 3-State must defer publication inside 5 s grace", null, device3State.mAltitudeSensor?.value)
        device3State.calculateMetrics(6000L)
        assertNotNull("3-State offline fallback must publish at >= 5 s", device3State.mAltitudeSensor?.value)
        assertEquals(0.0, (device3State.mAltitudeSensor?.value as Number).toDouble(), 1.0)

        // 2. 2-State mode (barometer-only): publishes immediately at t = 0 ms
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        every { AttFusedAltitudePreferences.getEffectiveState(any()) } returns
            AttFusedAltitudePreferences.EffectiveState(
                isBarometerActive = true,
                isDemActive = false,
                isGpsActive = false,
                isSpeedActive = true
            )
        val device2State = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device2State.handlePressureMeasurement(1013.25f, 1000L)
        assertTrue("2-State EKF must be initialized after first measurement", device2State.ekf.isInitialized)
        assertNotNull("2-State altitude sensor must publish immediately", device2State.mAltitudeSensor?.value)
        assertEquals(0.0, (device2State.mAltitudeSensor?.value as Number).toDouble(), 1.0)
    }

    @Test
    fun testHandleReferenceAltitude_updatesEkfState() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)

        device.handleReferenceAltitude(450.0, isDem = true)

        assertTrue(device.ekf.isInitialized)
        assertEquals(450.0, device.ekf.altitude, 0.5)
        assertEquals(450.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)
    }

    @Test
    fun testClimbingCycle_accumulatesAscentAndUpdatesSlope() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 5.0 // 5 m/s
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        // Initialize at 100m
        device.handleReferenceAltitude(100.0, isDem = true)

        // Step through 10 seconds of climb (+0.4m per second = 8% slope at 5 m/s)
        var altitude = 100.0
        var timeMs = 1000L
        for (i in 1..10) {
            timeMs += 1000L
            altitude += 0.4
            val pressureHpa = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - altitude / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(pressureHpa, timeMs)
            device.calculateMetrics(timeMs)
        }

        val ascentVal = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Ascent sensor should have accumulated climb (> 2m, was $ascentVal)", ascentVal > 2.0)
        assertTrue("Altitude sensor should reflect climb (was ${device.mAltitudeSensor?.value})",
            (device.mAltitudeSensor?.value as Number).toDouble() > 102.0)
    }

    @Test
    fun testShutDown_resetsEkfAndCleansUp() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.handleReferenceAltitude(300.0)
        assertTrue(device.ekf.isInitialized)

        device.shutDown()
        assertFalse("EKF should be reset on shutdown", device.ekf.isInitialized)
    }

    /**
     * Finding 1: Caches preference and pairing states in memory; refreshes via snapshot.
     */
    @Test
    fun testFinding1_cachesPreferenceAndPairingStates_inMemory() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)

        assertTrue(device.isEffectiveBarometer)
        assertTrue(device.isEffectiveDem)
        assertFalse(device.isEffectiveGps)
        assertTrue(device.isEffectiveSpeed)

        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        device.refreshCachedPreferences()

        assertFalse(device.isEffectiveDem)
        assertTrue(device.isEffectiveGps)
    }

    /**
     * Finding 2: Concurrency safety across calculateMetrics() and handlePressureMeasurement().
     */
    @Test
    fun testFinding2_concurrencyBetweenMetricsAndPressureMeasurement() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 4.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        device.handleReferenceAltitude(100.0, isDem = true)

        val threads = mutableListOf<Thread>()
        var caughtError: Exception? = null

        repeat(4) { t ->
            val thread = Thread {
                try {
                    repeat(100) { i ->
                        if (t % 2 == 0) {
                            device.calculateMetrics(1000L + i * 200L)
                        } else {
                            val pressure = 1013.25f - (i * 0.1f)
                            device.handlePressureMeasurement(pressure, 1000L + i * 200L)
                        }
                    }
                } catch (e: Exception) {
                    caughtError = e
                }
            }
            threads.add(thread)
            thread.start()
        }

        threads.forEach { it.join() }
        assertFalse("Concurrent execution must not throw exceptions: $caughtError", caughtError != null)
        assertTrue("Altitude must remain finite and positive", (device.mAltitudeSensor?.value as Number).toDouble() > 0.0)
    }

    /**
     * Finding 3: DEM reference altitude is ingested ONLY when demSensor.lastUpdateTimestamp > mLastDemUpdateTimestampMs.
     * Prevents static DEM over-ingestion from collapsing P00 covariance.
     */
    @Test
    fun testFinding3_demTimestampGating_preventsCovarianceCollapse() {
        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } returns 400.0
        every { demSensor.lastUpdateTimestamp } returns 1000L
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.handlePressureMeasurement(1013.25f, 1000L)

        // First calculateMetrics: ingests DEM at timestamp 1000L
        device.calculateMetrics(1000L)
        assertEquals(1000L, device.lastDemUpdateTimestampMs)
        val p00AfterFirstIngest = device.ekf.p00

        // 10 subsequent calculateMetrics with SAME timestamp 1000L (static DEM)
        repeat(10) { i ->
            device.calculateMetrics(2000L + i * 1000L)
        }

        // P00 should NOT have collapsed down to 1e-6 because static DEM was ignored!
        assertTrue("P00 must not collapse on static DEM (was ${device.ekf.p00})", device.ekf.p00 >= p00AfterFirstIngest * 0.5)

        // Now new DEM fix arrives at timestamp 25000L with 410m
        every { demSensor.value } returns 410.0
        every { demSensor.lastUpdateTimestamp } returns 25000L

        device.calculateMetrics(25000L)
        assertEquals(25000L, device.lastDemUpdateTimestampMs)
    }

    /**
     * Finding 4: Ingests GPS elevation in 3-State mode when isEffectiveGpsActive is enabled.
     */
    @Test
    fun testFinding4_gpsElevationIngestion_whenGpsActive() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true

        val gpsSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { gpsSensor.value } returns 600.0
        every { gpsSensor.lastUpdateTimestamp } returns 5000L
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GPS)
        } returns gpsSensor

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 5.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        assertTrue("EKF must be in 3-State mode when GPS is active", device.ekf.is3StateMode)

        // Initialize at 590m (within 3-sigma of GPS 600m to avoid Huber gate rejection)
        val pressure590m = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 590.0 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(pressure590m, 4000L)
        device.calculateMetrics(5000L)

        assertEquals("GPS timestamp must be recorded", 5000L, device.lastGpsUpdateTimestampMs)
        // With R_gps = 16.0 and P00 ~ 0.25, Kalman gain K0 ~ 0.0154, updating elevation by ~+0.15m towards 600m
        assertTrue("Altitude should adjust towards GPS 600m (was ${device.ekf.altitude})", device.ekf.altitude > 590.1)
    }

    /**
     * Finding 5: Workout pause updates mLastStepTimestampMs and clamps dtSec to MAX_DT_SEC (5.0s).
     */
    @Test
    fun testFinding5_workoutPause_clampsDtSecAndPreventsSpike() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.handleReferenceAltitude(250.0, isDem = true)

        // Pause workout
        every { TrainingApplication.isPaused() } returns true
        device.calculateMetrics(1000L)

        val p00BeforeResume = device.ekf.p00

        // Resume after 30 minutes (1800s pause)
        every { TrainingApplication.isPaused() } returns false
        device.calculateMetrics(1801000L)

        // dtSec must have been clamped to 5.0s, preventing massive covariance explosion
        assertTrue("Covariance growth must be bounded by MAX_DT_SEC", device.ekf.p00 < p00BeforeResume + 1.0)
    }

    // TST-FIL-020.1: DEM reference precedence over unnormalized WGS84 GPS altitude
    @Test
    fun testDemReferencePrecedence_overridesGpsAltitude_tstFil020_1() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } returns 500.0
        every { demSensor.lastUpdateTimestamp } returns 5000L
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val gpsSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { gpsSensor.value } returns 547.5 // WGS84 ellipsoid offset by +47.5m!
        every { gpsSensor.lastUpdateTimestamp } returns 5000L
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GPS)
        } returns gpsSensor

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 5.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        val pressure500m = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 500.0 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(pressure500m, 4000L)
        device.calculateMetrics(5000L)

        // Assert DEM was ingested and GPS was bypassed
        assertEquals("DEM timestamp must be recorded", 5000L, device.lastDemUpdateTimestampMs)
        assertEquals("GPS update must be bypassed due to DEM precedence", 0L, device.lastGpsUpdateTimestampMs)
    }

    // TST-FIL-020.2: 5-Hz barometric micro-ripple hysteresis deadband rejection
    @Test
    fun testBarometricMicroRippleHysteresisRejection_tstFil020_2() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 5.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        val basePressure = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 500.0 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(basePressure, 1000L)
        device.calculateMetrics(1000L)

        // Feed 300 5-Hz samples (60 seconds) with micro-ripples <= ±0.4m
        var tMs = 1200L
        for (i in 0 until 300) {
            val rippleAlt = 500.0 + 0.35 * kotlin.math.sin(i * 0.5)
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - rippleAlt / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(p, tMs)
            if (i % 5 == 0) {
                device.calculateMetrics(tMs)
            }
            tMs += 200L
        }

        // Hysteresis deadband (2.0m) must reject 100% of micro-ripples
        val ascent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val descent = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertEquals("Ascent must remain exactly 0.0m on micro-ripples", 0.0, ascent, 1e-6)
        assertEquals("Descent must remain exactly 0.0m on micro-ripples", 0.0, descent, 1e-6)
    }

    // TST-FIL-020.3: True terrain climbing ascent accumulation with hysteresis
    @Test
    fun testTerrainClimbAccumulation_withHysteresis_tstFil020_3() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 5.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        val basePressure = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 500.0 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(basePressure, 1000L)
        device.calculateMetrics(1000L)

        // Climb ~25m from 500m over 30 seconds (+0.84m/s, within physical slew limit)
        var currentAlt = 500.0
        var tMs = 2000L
        for (i in 0 until 30) {
            currentAlt += 0.84
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - currentAlt / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(p, tMs)
            device.calculateMetrics(tMs)
            tMs += 1000L
        }

        val ascent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Cumulative ascent must reflect the climb (was $ascent)", ascent in 22.0..26.0)
    }

    // TST-FIL-020.4: Locale-invariant technical device identifier
    @Test
    fun testTechnicalDeviceName_localeInvariant_tstFil020_4() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        assertEquals(
            "Device name must be canonical technical identifier",
            AltitudeAndSlopeDevice_ATTFused.TECHNICAL_DEVICE_NAME,
            device.name
        )
        assertEquals("att_fused_altitude_slope", device.name)
    }

    // TST-FIL-022.3: Initial 3-state DEM calibration jump resets hysteresis anchor (0.0 m bogus descent)
    @Test
    fun testCalibrationJumpAscentDescentGuard_zeroBogusDescentAndRealClimbAfterward_tstFil022_3() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 0.0 // Standstill at start
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } returns 438.0
        every { demSensor.lastUpdateTimestamp } returns 5000L
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        // Early barometer arrives at 568.4 m (+130.4 m weather offset) before DEM lock
        val p568 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 568.4 / 44330.0, 5.255).toFloat()
        repeat(5) { idx ->
            device.handlePressureMeasurement(p568, 1000L + idx * 200L)
        }
        assertTrue("EKF must initialize internally on sample #1", device.ekf.isInitialized)
        assertEquals(568.4, device.ekf.altitude, 1.0)
        assertEquals("3-State startup grace suppresses uncalibrated 568.4 m cliff before DEM lock (REQ-FIL-040.3)", null, device.mAltitudeSensor?.value)

        // First DEM fix (438.0 m) arrives at calculateMetrics(5000L)
        device.calculateMetrics(5000L)

        assertEquals("Fused altitude must anchor at 438.0 m DEM", 438.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)
        assertEquals(
            "Initial -130.4 m calibration jump must add 0.0 m bogus ascent",
            0.0,
            (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0,
            1e-6
        )
        assertEquals(
            "Initial -130.4 m calibration jump must add 0.0 m bogus descent",
            0.0,
            (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0,
            1e-6
        )

        // Now ride uphill +25 m (438 -> 463 m) at 5 m/s (+0.83 m/s within slew limit)
        every { speedSensor.value } returns 5.0
        var baroAlt = 568.4
        var trueAlt = 438.0
        var tMs = 6000L
        for (i in 1..30) {
            baroAlt += 25.0 / 30.0
            trueAlt += 25.0 / 30.0
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
            every { demSensor.value } returns trueAlt
            every { demSensor.lastUpdateTimestamp } returns tMs
            device.handlePressureMeasurement(p, tMs)
            device.calculateMetrics(tMs)
            tMs += 1000L
        }

        val ascentAfterClimb = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val descentAfterClimb = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Post-lock real 25 m climb must accumulate ~25 m ascent (was $ascentAfterClimb)", ascentAfterClimb in 22.0..27.0)
        assertEquals("Descent must stay 0.0 m during pure climb", 0.0, descentAfterClimb, 1e-6)
    }

    // TST-FIL-023.2: Pre-stop -21% slope clears to 0% on sustained standstill instead of staying frozen
    @Test
    fun testStandstillSlopeClearing_publishesZeroInsteadOfFrozenNegativeSlope_tstFil023_2() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 6.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        var currentAlt = 500.0
        every { demSensor.value } answers { currentAlt }
        var demTs = 1000L
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.calculateMetrics(1000L)

        // Ride downhill -20% at 6.0 m/s for 20s
        var tMs = 2000L
        for (i in 1..20) {
            currentAlt -= 1.2
            demTs = tMs
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - currentAlt / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(p, tMs)
            device.calculateMetrics(tMs)
            tMs += 1000L
        }
        val slopeBeforeStop = device.mSlopeSensor?.value ?: 0
        assertTrue("Slope before stop must be strongly negative (was $slopeBeforeStop%)", slopeBeforeStop <= -10)

        val ascentAtStop = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val descentAtStop = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0

        // Stop for 13 seconds (t=200..213s scenario)
        every { speedSensor.value } returns 0.0
        val pStop = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - currentAlt / 44330.0, 5.255).toFloat()
        for (i in 1..13) {
            device.handlePressureMeasurement(pStop, tMs)
            device.calculateMetrics(tMs)
            tMs += 1000L
        }

        assertEquals("Slope must clear to 0% at sustained stop", 0, device.mSlopeSensor?.value)
        assertEquals(ascentAtStop, (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
        assertEquals(descentAtStop, (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
    }

    // TST-FIL-023.3: Walking-speed roll-away (0.85 m/s) prevents +29% slope & ascent inflation while keeping +8% climbs
    @Test
    fun testLowSpeedRollAway_suppressesSlopeSpikeAndAscentInflation_tstFil023_3() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 0.85
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        var demAlt = 442.0
        every { demSensor.value } answers { demAlt }
        var demTs = 1000L
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.calculateMetrics(1000L)

        // Roll away at 0.85 m/s for 30s on flat 442m DEM with +/- 0.35m 5-Hz baro chatter
        var maxAbsSlope = 0
        var tMs = 2000L
        for (sec in 0 until 30) {
            for (sub in 0 until 5) {
                val baroAlt = 442.0 + 0.35 * kotlin.math.sin((sec * 5 + sub) * 0.9)
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, tMs + sub * 200L)
                maxAbsSlope = maxOf(maxAbsSlope, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
            demTs = tMs
            device.calculateMetrics(tMs)
            maxAbsSlope = maxOf(maxAbsSlope, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            tMs += 1000L
        }

        val ascentAfterFlatWalk = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Flat low-speed roll-away must not spike slope (max was $maxAbsSlope%)", maxAbsSlope < 10)
        assertTrue("Flat low-speed roll-away must not inflate ascent (was $ascentAfterFlatWalk m)", ascentAfterFlatWalk < 2.0)

        // Transition to genuine +8% climb at 5.0 m/s (+0.4 m/s) for 60s -> ~24 m ascent
        every { speedSensor.value } returns 5.0
        for (sec in 1..60) {
            demAlt += 0.4
            demTs = tMs
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - demAlt / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(p, tMs)
            device.calculateMetrics(tMs)
            tMs += 1000L
        }

        val ascentAfterClimb = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val slopeOnClimb = device.mSlopeSensor?.value ?: 0
        assertTrue("Real +8% climb must accumulate ~24 m ascent (was $ascentAfterClimb)", ascentAfterClimb in 21.0..27.0)
        assertTrue("Real +8% climb must report positive slope 5..11% (was $slopeOnClimb%)", slopeOnClimb in 5..11)
    }

    // TST-FIL-026.1: 5-Hz jeans-pocket pedaling oscillations (±1.2 m) + ±8 m pulses on flat 438 m DEM keep slope within ±2% and ascent/descent 0.0 m
    @Test
    fun testFiveHzJeansPocketPedalingOscillations_rateMatchedAndSlopeBounded_tstFil026_1() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 6.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        val flatDemAlt = 438.0
        every { demSensor.value } returns flatDemAlt
        var demTs = 1000L
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.calculateMetrics(1000L)

        var maxAbsSlopeAfterWarmup = 0
        var tMs = 2000L
        for (sec in 0 until 60) {
            for (sub in 0 until 5) {
                val tSec = sec + sub * 0.2
                val pedalingRipple = 1.2 * kotlin.math.sin(2.0 * Math.PI * 1.25 * tSec)
                val pulse = when (sec) {
                    20 -> -8.05
                    21 -> 6.87
                    40 -> 4.11
                    41 -> -4.84
                    else -> 0.0
                }
                val baroAlt = flatDemAlt + pedalingRipple + pulse
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, tMs + sub * 200L)
            }
            demTs = tMs
            device.calculateMetrics(tMs)
            if (sec >= 5) {
                maxAbsSlopeAfterWarmup = maxOf(maxAbsSlopeAfterWarmup, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
            tMs += 1000L
        }

        val ascent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val descent = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Flat-road slope under 5-Hz pocket jitter must stay within ±2% (max was $maxAbsSlopeAfterWarmup%)", maxAbsSlopeAfterWarmup <= 2)
        assertEquals("Flat-road ascent must remain 0.0 m (was $ascent)", 0.0, ascent, 1e-6)
        assertEquals("Flat-road descent must remain 0.0 m (was $descent)", 0.0, descent, 1e-6)
        assertEquals("Fused altitude must stay anchored near 438.0 m", flatDemAlt, device.ekf.altitude, 1.5)
    }

    // TST-FIL-026.1: Synthetic 2 km Zum Bäcker #57 replay (435..446 m envelope, 5-Hz ±1.2 m jitter & ±8 m pulses) keeps totals in 10..16 m
    @Test
    fun testSyntheticZumBaecker57Replay_preventsAscentInflation_tstFil026_1() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 6.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        var demAlt = 438.0
        every { demSensor.value } answers { demAlt }
        var demTs = 1000L
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.calculateMetrics(1000L)

        var maxFlatSlopePct = 0
        var tMs = 2000L
        // 334 s at 6.0 m/s ≈ 2,004 m loop within 435..446 m DEM envelope (+17 m / -17 m terrain -> 10..16 m post-hysteresis)
        for (sec in 0 until 334) {
            demAlt = when {
                sec < 85 -> 438.0
                sec < 140 -> 438.0 + 8.0 * ((sec - 85) / 55.0) // +8 m -> 446 m
                sec < 210 -> 446.0 - 11.0 * ((sec - 140) / 70.0) // -11 m -> 435 m
                sec < 275 -> 435.0 + 9.0 * ((sec - 210) / 65.0) // +9 m -> 444 m
                else -> 444.0 - 6.0 * ((sec - 275) / 59.0) // -6 m -> 438 m
            }
            for (sub in 0 until 5) {
                val tSec = sec + sub * 0.2
                val pedalingRipple = 1.2 * kotlin.math.sin(2.0 * Math.PI * 1.25 * tSec) +
                    0.35 * kotlin.math.sin(2.0 * Math.PI * 0.35 * tSec)
                val pulse = when (sec) {
                    50 -> -8.05
                    51 -> 6.87
                    185 -> 4.11
                    186 -> -4.84
                    255 -> -6.5
                    else -> 0.0
                }
                val baroAlt = demAlt + 130.4 + pedalingRipple + pulse
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, tMs + sub * 200L)
            }
            demTs = tMs
            device.calculateMetrics(tMs)
            if (sec in 31..84) {
                maxFlatSlopePct = maxOf(maxFlatSlopePct, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
            tMs += 1000L
        }

        val totalAscent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val totalDescent = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Flat segment (t=31..85s) slope must stay within ±2% (max was $maxFlatSlopePct%)", maxFlatSlopePct <= 2)
        assertTrue("2 km replay ascent must stay within 10..16 m (was $totalAscent m)", totalAscent in 10.0..16.0)
        assertTrue("2 km replay descent must stay within 10..16 m (was $totalDescent m)", totalDescent in 10.0..16.0)
    }

    // TST-FIL-026.3: shutDown() clears pending sub-second aggregator buffer cleanly across restarts
    @Test
    fun testShutDown_clearsSubSecondBaroBucket_acrossRestart_tstFil026_3() {
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)

        val p500 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE * Math.pow(1.0 - 500.0 / 44330.0, 5.255).toFloat()
        val p520 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE * Math.pow(1.0 - 520.0 / 44330.0, 5.255).toFloat()
        val p400 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE * Math.pow(1.0 - 400.0 / 44330.0, 5.255).toFloat()

        device.handlePressureMeasurement(p500, 1000L)
        assertTrue(device.ekf.isInitialized)
        // Buffer 4 sub-second samples at 520 m without flushing
        repeat(4) { idx ->
            device.handlePressureMeasurement(p520, 1200L + idx * 200L)
        }

        device.shutDown()
        assertFalse("shutDown must reset EKF", device.ekf.isInitialized)

        // Restart at 400 m: immediate 1st-sample init with zero leakage from pre-shutdown 520 m bucket
        device.handlePressureMeasurement(p400, 2000L)
        assertTrue(device.ekf.isInitialized)
        assertEquals(400.0, device.ekf.altitude, 1.0)
        assertEquals(400.0, device.baroFilter.getSlewAltitude(), 1.0)
    }

    // TST-FIL-028.3: Carriage mode observation adapts baro window/slew & rBaro smoothly via MySensorManager
    @Test
    fun testAdaptiveBaroWindowAndRBaro_respondsSmoothlyToCarriageModeAndFallsBackUnknown_tstFil028_3() {
        val realSensorManager = MySensorManager(mockContext)
        val mockFusedSpeedDevice = io.mockk.mockk<MyDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.SPEED_AND_LOCATION_ATT_FUSED
        }
        val carriageSensor = MySensor<Int>(mockFusedSpeedDevice, SensorType.ACTIVITY_AND_CARRIAGE_MODE)

        // When ACTIVITY_AND_CARRIAGE_MODE is absent, device cleanly uses UNKNOWN defaults (rBaro=0.25, win=7, slew=1.2)
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, realSensorManager, autoStartScheduler = false)
        val p400 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE * Math.pow(1.0 - 400.0 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(p400, 1000L)
        assertEquals(PhoneCarriageMode.UNKNOWN, device.resolvedCarriageModeForTest())
        assertEquals(KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, device.effectiveRBaroForTest(), 1e-6)
        assertEquals(7, device.baroFilter.medianWindowSize)

        // Register live carriage sensor and transition Handlebar -> Front Pocket -> Stationary
        realSensorManager.registerSensor(carriageSensor)
        carriageSensor.newValue(PhoneCarriageMode.BIKE_HANDLEBAR.code)
        device.handlePressureMeasurement(p400, 2000L)
        assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, device.resolvedCarriageModeForTest())
        assertEquals(3, device.baroFilter.medianWindowSize)
        assertEquals(1.2, device.baroFilter.maxSlewRateMps, 1e-6)

        carriageSensor.newValue(PhoneCarriageMode.BIKE_FRONT_POCKET.code)
        var tMs = 3000L
        repeat(6) {
            device.handlePressureMeasurement(p400, tMs)
            tMs += 1000L
        }
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, device.resolvedCarriageModeForTest())
        assertEquals(9, device.baroFilter.medianWindowSize)
        assertEquals(0.7, device.baroFilter.maxSlewRateMps, 1e-6)
        assertTrue(
            "Effective rBaro must rise smoothly toward 2.0 m^2 in front pocket (was ${device.effectiveRBaroForTest()})",
            device.effectiveRBaroForTest() > 1.7
        )

        device.shutDown()
        assertEquals(KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, device.effectiveRBaroForTest(), 1e-6)
    }

    // REQ-FIL-037.3 / TST-FIL-037.3: Synthetic Pixel 10 Kurze Runde var 2 #53 loop replay with repeated 13-21 m DEM grid jumps and baro weather drift
    @Test
    fun testSyntheticPixel10KurzeRunde53LoopReplay_gatesDemGridJumpsAndPreservesMslClosure_tstFil037_3() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false

        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 2.0 // ~2.0 m/s running pace
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        var demAlt = 440.0
        every { demSensor.value } answers { demAlt }
        var demTs = 1000L
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.calculateMetrics(1000L)

        var maxAbsSlopePct = 0
        var maxAltRateMps = 0.0
        var prevAlt = Double.NaN
        var tMs = 2000L

        // 720 s (~1.44 km loop at 2.0 m/s): +30 m climb, -15 m dip, +30 m climb, -45 m descent => 60 m true ascent & 60 m true descent
        for (sec in 0 until 720) {
            val trueAlt = when {
                sec < 60 -> 440.0
                sec < 210 -> 440.0 + 30.0 * ((sec - 60) / 150.0) // +30 m -> 470 m (+10% grade)
                sec < 310 -> 470.0 - 15.0 * ((sec - 210) / 100.0) // -15 m -> 455 m (-7.5% grade)
                sec < 460 -> 455.0 + 30.0 * ((sec - 310) / 150.0) // +30 m -> 485 m (+10% grade)
                sec < 660 -> 485.0 - 45.0 * ((sec - 460) / 200.0) // -45 m -> 440 m (-11.25% grade)
                else -> 440.0
            }

            // Inject repeated abrupt 13-21 m DEM grid-cell jumps / 1-2 s bounces on top of true elevation
            val demGridArtifact = when (sec) {
                25, 26 -> -13.0
                90 -> 18.0
                150, 151 -> -21.0
                260 -> 15.0
                350, 351 -> -14.0
                410 -> 21.0
                520, 521 -> -17.0
                600 -> 14.0
                685 -> -13.0
                else -> 0.0
            }
            demAlt = trueAlt + demGridArtifact
            demTs = tMs

            // Barometer has +130.4 m synoptic offset + gradual +3.0 m weather drift across the 12 min loop
            val weatherDrift = 3.0 * (sec / 720.0)
            val baroAlt = trueAlt + 130.4 + weatherDrift
            val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
            device.handlePressureMeasurement(p, tMs)
            device.calculateMetrics(tMs)

            if (sec >= 10) {
                val currAlt = device.ekf.altitude
                if (!prevAlt.isNaN()) {
                    maxAltRateMps = maxOf(maxAltRateMps, kotlin.math.abs(currAlt - prevAlt))
                }
                prevAlt = currAlt
                maxAbsSlopePct = maxOf(maxAbsSlopePct, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
            tMs += 1000L
        }

        val totalAscent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val totalDescent = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        val closingAlt = device.ekf.altitude

        assertTrue("Live ascent must stay in 55..75 m despite DEM grid jumps (was $totalAscent m)", totalAscent in 55.0..75.0)
        assertTrue("Live descent must stay in 55..75 m despite DEM grid jumps (was $totalDescent m)", totalDescent in 55.0..75.0)
        assertTrue("Live slope must remain physically plausible without +/-35% DEM spikes (max was $maxAbsSlopePct%)", maxAbsSlopePct <= 20)
        assertTrue("Live |dAlt/dt| must remain smooth without DEM step teleports (max was $maxAltRateMps m/s)", maxAltRateMps < 1.5)
        assertTrue("Closing altitude must stay anchored near 440.0 m MSL (was $closingAlt m)", kotlin.math.abs(closingAlt - 440.0) <= 5.0)
    }

    // REQ-STB-025.3 / TST-STB-025.3: Silent live EKF re-anchor on resume prevents +20 m / +56 m ISA step & ascent jump in 3-State & 2-State
    @Test
    fun testReanchorOnResume_bothThreeStateAndTwoState_preventsStepAndAscentJump_TST_STB_025_3() {
        val baroIsaAltM = 487.3
        val rawPressureHpa = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - baroIsaAltM / 44330.0, 5.255).toFloat()

        // 1. 3-State mode (DEM/GPS active): re-anchor BEFORE first barometer event
        val device3State = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device3State.ekf.setMode(true)
        device3State.reanchorOnResume(430.6)
        assertTrue("EKF must be initialized after reanchorOnResume", device3State.ekf.isInitialized)
        assertEquals(430.6, device3State.ekf.altitude, 0.05)

        device3State.handlePressureMeasurement(rawPressureHpa, 1_000_000L)
        assertEquals(
            "3-State first barometer sample must be absorbed into baroBias without jumping to 487.3 m",
            430.6,
            device3State.ekf.altitude,
            0.2
        )
        assertEquals("baroBias must absorb +56.7 m ISA offset", baroIsaAltM - 430.6, device3State.ekf.baroBias, 0.5)
        val ascent3 = (device3State.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertEquals("Zero phantom ascent on resume re-anchor", 0.0, ascent3, 0.01)

        // 2. 2-State mode (barometer-only): re-anchor BEFORE and AFTER first barometer event
        val ekf2State = com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf()
        ekf2State.setMode(false)
        ekf2State.reanchorOnResume(430.6)
        assertTrue("2-State EKF must be initialized after reanchorOnResume", ekf2State.isInitialized)
        ekf2State.updateBarometer(baroIsaAltM, isStandstill = false, speedMps = 3.2)
        assertEquals("2-State first barometer sample must keep resumed 430.6 m", 430.6, ekf2State.altitude, 0.2)
        // Subsequent +1.5 m climb on barometer propagates cleanly to 432.1 m
        ekf2State.predict(1.0, 3.2)
        ekf2State.updateBarometer(baroIsaAltM + 1.5, isStandstill = false, speedMps = 3.2)
        assertTrue("2-State subsequent baro delta must still track relative climb", ekf2State.altitude in 431.0..432.5)
    }

    // REQ-FIL-040.1 / TST-FIL-040.1: ~13 Hz asymmetric 0.92 Hz 70-88 m pocket-compression wave on flat DEM
    // and full loop must keep live altitude within <= 2.0 m (no +6.7 m / +10% phantom hill) and ascent/descent within <= 20%.
    @Test
    fun testPocketCompressionAliasing_flatAndFullLoop_eliminatesPhantomHill_TST_FIL_040_1() {
        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 6.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val carriageSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { carriageSensor.value } returns com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_FRONT_POCKET.code
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ACTIVITY_AND_CARRIAGE_MODE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        } returns carriageSensor

        var demAlt = 437.0
        var demTs = 1_000L
        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } answers { demAlt }
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.handleReferenceAltitude(437.0, isDem = true, nowMs = 1_000L)

        // 1. Flat DEM 436-438 m (t = 25..65 s) with ~13 Hz asymmetric 0.92 Hz 80 m p-p pocket wave + +35 m QNH offset
        var maxFlatAltErrM = 0.0
        var maxFlatSlopePct = 0
        var baroTsMs = 2_000L
        for (sec in 2..65) {
            val trueAlt = 437.0 + kotlin.math.sin(sec / 10.0) // gentle 436..438 m flat road
            demAlt = trueAlt
            demTs = sec * 1_000L
            val secEndMs = (sec + 1) * 1_000L
            while (baroTsMs < secEndMs) {
                val tSec = baroTsMs / 1000.0
                val wave = if (sec >= 20) {
                    val phase = 2.0 * Math.PI * 0.92 * tSec
                    40.0 * kotlin.math.sin(phase) - 8.0 * kotlin.math.sin(2.0 * phase)
                } else {
                    0.0
                }
                val baroAlt = trueAlt + 35.0 + wave
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, baroTsMs)
                baroTsMs += 77L
            }
            device.calculateMetrics(sec * 1_000L)
            if (sec in 25..65) {
                maxFlatAltErrM = maxOf(maxFlatAltErrM, kotlin.math.abs(device.ekf.altitude - trueAlt))
                maxFlatSlopePct = maxOf(maxFlatSlopePct, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
        }
        assertTrue("Pocket wave must inflate baroDispersionVar (> 100 m^2, was ${device.baroDispersionVarForTest()})", device.baroDispersionVarForTest() > 100.0)
        assertTrue("Flat pocket-wave live altitude error must stay <= 2.0 m (was $maxFlatAltErrM m)", maxFlatAltErrM <= 2.0)
        assertTrue("Flat pocket-wave live slope must not show phantom +10% hill (max was $maxFlatSlopePct%)", maxFlatSlopePct <= 4)

        // Pause/resume gap (> 3 s) clears stale dispersion variance
        val resumeTs = 80_000L
        val pCalm = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - (437.0 + 35.0) / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(pCalm, resumeTs)
        assertEquals("Pause gap > 3 s must clear stale dispersion variance", 0.0, device.baroDispersionVarForTest(), 1e-9)

        // 2. Full-loop cycling replay (+60 m climb / -60 m descent) under continuous ~13 Hz 0.92 Hz 75 m pocket waves
        val loopDevice = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        loopDevice.refreshCachedPreferences()
        demAlt = 440.0
        demTs = 1_000L
        loopDevice.handleReferenceAltitude(440.0, isDem = true, nowMs = 1_000L)

        var loopBaroTs = 2_000L
        for (sec in 2..261) {
            val idx = sec - 2
            val trueAlt = when {
                idx < 30 -> 440.0
                idx < 130 -> 440.0 + 60.0 * ((idx - 30) / 100.0) // +60 m climb (+10% grade at 6 m/s)
                idx < 150 -> 500.0
                idx < 230 -> 500.0 - 60.0 * ((idx - 150) / 80.0) // -60 m descent
                else -> 440.0 // 30 s flat closing stretch symmetric with 30 s flat start
            }
            demAlt = trueAlt
            demTs = sec * 1_000L
            val secEndMs = (sec + 1) * 1_000L
            while (loopBaroTs < secEndMs) {
                val tSec = loopBaroTs / 1000.0
                val phase = 2.0 * Math.PI * 0.92 * tSec
                val wave = 37.5 * kotlin.math.sin(phase) - 7.5 * kotlin.math.sin(2.0 * phase)
                val baroAlt = trueAlt + 35.0 + wave
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                loopDevice.handlePressureMeasurement(p, loopBaroTs)
                loopBaroTs += 77L
            }
            loopDevice.calculateMetrics(sec * 1_000L)
        }
        val loopAscent = (loopDevice.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val loopDescent = (loopDevice.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue("Full-loop live ascent under pocket wave must stay within 20% of 60 m (48..72 m, was $loopAscent m)", loopAscent in 48.0..72.0)
        assertTrue("Full-loop live descent under pocket wave must stay within 20% of 60 m (48..72 m, was $loopDescent m)", loopDescent in 48.0..72.0)
        assertTrue("Full-loop closing altitude must stay within 2.5 m of 440 m (was ${loopDevice.ekf.altitude} m)", kotlin.math.abs(loopDevice.ekf.altitude - 440.0) <= 2.5)
    }

    // REQ-FIL-040.1 / TST-FIL-040.1: Calm handlebar 10% climb (5 m/s) & fast -12% alpine descent (18 m/s)
    // keep dispersionVarM2 == 0.0 and track true altitude & slope promptly without lag.
    @Test
    fun testCalmHandlebarClimbAndFastAlpineDescent_zeroDispersionAndPromptTracking_TST_FIL_040_1() {
        var speedMps = 5.0
        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } answers { speedMps }
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val carriageSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { carriageSensor.value } returns com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR.code
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ACTIVITY_AND_CARRIAGE_MODE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        } returns carriageSensor

        var demAlt = 500.0
        var demTs = 1_000L
        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } answers { demAlt }
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.handleReferenceAltitude(500.0, isDem = true, nowMs = 1_000L)

        // 1. 20 s calm 10% climb at 5 m/s (+0.5 m/s)
        var tMs = 2_000L
        var trueAlt = 500.0
        for (sec in 2..21) {
            val secEnd = (sec + 1) * 1_000L
            while (tMs < secEnd) {
                trueAlt += 0.05 // 10 Hz * +0.05 m = +0.5 m/s
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - trueAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, tMs)
                tMs += 100L
            }
            demAlt = trueAlt
            demTs = sec * 1_000L
            device.calculateMetrics(sec * 1_000L)
            assertEquals("Calm handlebar climb must keep dispersionVarM2 == 0.0", 0.0, device.baroDispersionVarForTest(), 1e-9)
        }
        val climbSlopePct = device.ekf.slopePercent
        assertTrue("Calm 10% climb must track grade promptly (7..13%, was $climbSlopePct%)", climbSlopePct in 7.0..13.0)
        assertTrue("Calm climb altitude must track true elevation within 2 m (true=$trueAlt, ekf=${device.ekf.altitude})", kotlin.math.abs(device.ekf.altitude - trueAlt) <= 2.0)

        // 2. 15 s fast -12% alpine descent at 18 m/s (-2.16 m/s)
        speedMps = 18.0
        for (sec in 22..36) {
            val secEnd = (sec + 1) * 1_000L
            while (tMs < secEnd) {
                trueAlt -= 0.216 // 10 Hz * -0.216 m = -2.16 m/s
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - trueAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, tMs)
                tMs += 100L
            }
            demAlt = trueAlt
            demTs = sec * 1_000L
            device.calculateMetrics(sec * 1_000L)
            assertEquals("Fast -12% alpine descent must keep dispersionVarM2 == 0.0", 0.0, device.baroDispersionVarForTest(), 1e-9)
        }
        val descentSlopePct = device.ekf.slopePercent
        assertTrue("Fast -12% alpine descent must track negative grade promptly (-15..-8%, was $descentSlopePct%)", descentSlopePct in -15.0..-8.0)
    }

    // REQ-FIL-040.3 / TST-FIL-040.3: 3-State startup grace eliminates 470.9 -> 435.0 m cliff on t=2 s DEM lock,
    // falls back cleanly at >= 5 s offline with 0.0 m bogus descent on late DEM, and clears dispersion on reanchorOnResume().
    @Test
    fun testStartupReferenceGrace_eliminatesCliffAndPreservesOfflineFallback_TST_FIL_040_3() {
        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 4.0
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        // 1. 3-State startup: +35.9 m QNH offset (470.9 m baro vs 435.0 m DEM arriving at t = 2 s)
        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        val p470 = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
            Math.pow(1.0 - 470.9 / 44330.0, 5.255).toFloat()
        device.handlePressureMeasurement(p470, 10_000L)
        device.calculateMetrics(11_000L)
        assertTrue("EKF must be initialized internally at t = 0 s", device.ekf.isInitialized)
        assertEquals("Uncalibrated 470.9 m must NOT be published during 5 s grace", null, device.mAltitudeSensor?.value)

        // DEM arrives at t = 2 s -> emits calibrated 435.0 m immediately with 0.0 m phantom ascent/descent
        device.handleReferenceAltitude(435.0, isDem = true, nowMs = 12_000L)
        assertEquals(435.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)
        assertEquals(0.0, (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
        assertEquals(0.0, (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)

        // 2. Offline workout (no DEM/GPS for >= 5 s): falls back cleanly to baro at t = 5 s,
        //    and late DEM at t = 12 s still resets anchor with 0.0 m bogus descent (REQ-FIL-022.3).
        val offlineDevice = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        offlineDevice.refreshCachedPreferences()
        offlineDevice.handlePressureMeasurement(p470, 20_000L)
        offlineDevice.calculateMetrics(24_000L)
        assertEquals("Offline 3-State still defers at t = 4 s", null, offlineDevice.mAltitudeSensor?.value)
        offlineDevice.calculateMetrics(25_000L)
        assertNotNull("Offline 3-State must fall back cleanly at t = 5 s", offlineDevice.mAltitudeSensor?.value)
        assertEquals(470.9, (offlineDevice.mAltitudeSensor?.value as Number).toDouble(), 1.0)
        // Late DEM lock at t = 12 s (-35.9 m calibration step) -> 0.0 m bogus descent
        offlineDevice.handleReferenceAltitude(435.0, isDem = true, nowMs = 32_000L)
        assertEquals(435.0, (offlineDevice.mAltitudeSensor?.value as Number).toDouble(), 0.5)
        assertEquals(0.0, (offlineDevice.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)

        // 3. reanchorOnResume() publishes immediately and resets any pre-pause baro dispersion variance
        val resumeDevice = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        resumeDevice.refreshCachedPreferences()
        resumeDevice.reanchorOnResume(435.0)
        assertEquals(435.0, (resumeDevice.mAltitudeSensor?.value as Number).toDouble(), 0.1)
        assertEquals(0.0, resumeDevice.baroDispersionVarForTest(), 1e-9)
    }

    // REQ-FIL-054.3 / TST-FIL-054.3: Synthetic Pixel 10 RUN_WAIST_HIP loop (~70 m true gain) combining 12.6 Hz
    // ~7.5 m IQR waist-belt footstrike pressure swings with repeated +/-14..21 m DEM tile-edge jumps & 15-30 s plateaus
    // keeps live ascent/descent within +/-20% (56..84 m), eliminates +29..31% DEM slope spikes, and closes within < 3 m.
    @Test
    fun testWaistBeltRunningWithDemTileEdgeJumps_suppressesAscentInflationAndSlopeSpikes_tstFil054_3() {
        val speedSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { speedSensor.value } returns 2.3
        every { mockSensorManager.getSensor(SensorType.SPEED_mps) } returns speedSensor

        val carriageSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { carriageSensor.value } returns PhoneCarriageMode.RUN_WAIST_HIP.code
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ACTIVITY_AND_CARRIAGE_MODE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        } returns carriageSensor

        var demAlt = 438.0
        var demTs = 1_000L
        val demSensor = mockk<com.atrainingtracker.banalservice.sensor.MySensor<Number>>(relaxed = true)
        every { demSensor.value } answers { demAlt }
        every { demSensor.lastUpdateTimestamp } answers { demTs }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.handleReferenceAltitude(438.0, isDem = true, nowMs = 1_000L)

        var maxAbsSlopePct = 0
        var baroTsMs = 2_000L
        // 720 s closed loop: +35 m climb, -15 m dip, +35 m climb, -55 m descent => 70 m true ascent & 70 m true descent
        for (sec in 2..721) {
            val idx = sec - 2
            val trueAlt = when {
                idx < 60 -> 438.0
                idx < 210 -> 438.0 + 35.0 * ((idx - 60) / 150.0)
                idx < 290 -> 473.0 - 15.0 * ((idx - 210) / 80.0)
                idx < 440 -> 458.0 + 35.0 * ((idx - 290) / 150.0)
                idx < 660 -> 493.0 - 55.0 * ((idx - 440) / 220.0)
                else -> 438.0
            }
            // Repeated single-second +/-14..21 m DEM tile-edge bounces & 15-30 s hillside plateaus matching 2026-11-26_162202
            val demArtifact = when {
                idx == 100 || idx == 102 -> -15.0
                idx in 103..116 -> -14.0
                idx in 230..258 -> 21.0
                idx == 260 || idx == 262 || idx == 264 -> 18.0
                idx == 380 || idx == 382 -> -14.0
                idx in 383..396 -> -14.0
                idx == 510 || idx == 512 -> 16.0
                else -> 0.0
            }
            demAlt = trueAlt + demArtifact
            demTs = sec * 1_000L

            // ~12.6 Hz (79 ms) waist-belt running footstrike pouch pressure oscillation (~7.5 m IQR, 2.8 Hz) + +25 m QNH offset
            val secEndMs = (sec + 1) * 1_000L
            while (baroTsMs < secEndMs) {
                val tSec = baroTsMs / 1000.0
                val footstrikeWave = 5.5 * kotlin.math.sin(2.0 * Math.PI * 2.8 * tSec)
                val baroAlt = trueAlt + 25.0 + footstrikeWave
                val p = SensorManager.PRESSURE_STANDARD_ATMOSPHERE *
                    Math.pow(1.0 - baroAlt / 44330.0, 5.255).toFloat()
                device.handlePressureMeasurement(p, baroTsMs)
                baroTsMs += 79L
            }
            device.calculateMetrics(sec * 1_000L)
            if (idx >= 15) {
                maxAbsSlopePct = maxOf(maxAbsSlopePct, kotlin.math.abs(device.mSlopeSensor?.value ?: 0))
            }
        }

        val totalAscent = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
        val totalDescent = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
        assertTrue(
            "Waist-belt running live ascent with DEM jumps must stay within 56..84 m (was $totalAscent m)",
            totalAscent in 56.0..84.0
        )
        assertTrue(
            "Waist-belt running live descent with DEM jumps must stay within 56..84 m (was $totalDescent m)",
            totalDescent in 56.0..84.0
        )
        assertTrue(
            "Spurious +29..31% DEM-chatter slope spikes must be eliminated (max |slope| was $maxAbsSlopePct%)",
            maxAbsSlopePct <= 16
        )
        assertTrue(
            "Closed-loop altitude must remain within < 3.0 m of 438.0 m (was ${device.ekf.altitude} m)",
            kotlin.math.abs(device.ekf.altitude - 438.0) < 3.0
        )
    }

    private fun pressureForAltM(altM: Double): Float =
        (SensorManager.PRESSURE_STANDARD_ATMOSPHERE * Math.pow(1.0 - altM / 44330.0, 5.255)).toFloat()

    private fun bindRefSensors(
        demAlt: () -> Double?,
        demTs: () -> Long,
        gpsAlt: () -> Double?,
        gpsTs: () -> Long
    ) {
        val demSensor = mockk<MySensor<Number>>(relaxed = true)
        every { demSensor.value } answers { demAlt() }
        every { demSensor.lastUpdateTimestamp } answers { demTs() }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION)
        } returns demSensor

        val gpsSensor = mockk<MySensor<Number>>(relaxed = true)
        every { gpsSensor.value } answers { gpsAlt() }
        every { gpsSensor.lastUpdateTimestamp } answers { gpsTs() }
        every {
            mockSensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GPS)
        } returns gpsSensor
    }

    private fun assertGpsDeferredUntilDemLock(baroBeforeGps: Boolean) {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        var demVal: Double? = null
        var demTs = 0L
        var gpsTs = if (baroBeforeGps) 12_000L else 10_000L
        bindRefSensors({ demVal }, { demTs }, { 444.03 }, { gpsTs })

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        if (baroBeforeGps) {
            device.handlePressureMeasurement(pressureForAltM(470.0), 10_000L)
        }
        device.calculateMetrics(gpsTs)
        assertEquals("GPS must be deferred during 5 s DEM grace", 0L, device.lastGpsUpdateTimestampMs)
        assertFalse("EKF must stay unanchored while waiting for DEM", device.ekf.hasReferenceAnchor)
        assertEquals("No uncalibrated GPS altitude emitted during grace", null, device.mAltitudeSensor?.value)

        demVal = 438.0
        demTs = gpsTs + 2_000L
        device.calculateMetrics(demTs)
        assertEquals("DEM must anchor cleanly within grace", demTs, device.lastDemUpdateTimestampMs)
        assertEquals("GPS must remain unconsumed after DEM anchors", 0L, device.lastGpsUpdateTimestampMs)
        assertEquals(438.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)
        assertEquals(0.0, (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
        assertEquals(0.0, (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
    }

    // REQ-FIL-058.1 / TST-FIL-058.1: Cold GPS altitude at t=2 s (both after baro and before baro)
    // is deferred during STARTUP_REFERENCE_GRACE_MS so DEM anchors first with 0.0 m phantom descent.
    @Test
    fun testStartupDemGrace_defersGpsUntilDemAnchorsWithoutPhantomDescent_tstFil058_1() {
        assertGpsDeferredUntilDemLock(baroBeforeGps = true)
        assertGpsDeferredUntilDemLock(baroBeforeGps = false)
    }

    private fun assertPostGraceFallbackAndShutDownRestart() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        var gpsTs = 12_000L
        bindRefSensors({ null }, { 0L }, { 444.03 }, { gpsTs })

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()
        device.handlePressureMeasurement(pressureForAltM(470.0), 10_000L)
        device.calculateMetrics(14_000L)
        assertEquals("Still deferred at t=4 s despite unpopulated DEM (0L)", 0L, device.lastGpsUpdateTimestampMs)
        assertEquals(null, device.mAltitudeSensor?.value)

        // At t=5 s (no new GPS fix since t=2 s), cached GPS fix anchors immediately without deadlock
        device.calculateMetrics(15_000L)
        assertEquals("Cached GPS fix must anchor at >= 5 s", 12_000L, device.lastGpsUpdateTimestampMs)
        assertTrue(device.ekf.hasReferenceAnchor)
        assertEquals(444.03, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)

        // shutDown() resets grace window cleanly for next workout restart
        device.shutDown()
        gpsTs = 22_000L
        device.handlePressureMeasurement(pressureForAltM(470.0), 20_000L)
        device.calculateMetrics(22_000L)
        assertEquals("Restart after shutDown() must restore fresh 5 s grace", 0L, device.lastGpsUpdateTimestampMs)
        assertEquals(null, device.mAltitudeSensor?.value)
    }

    // REQ-FIL-058.2 / TST-FIL-058.2: Cached GPS falls back at >= 5 s (even with 0L DEM), shutDown()
    // resets grace, reanchorOnResume() bypasses grace (0 ms), and DEM-disabled anchors GPS immediately.
    @Test
    fun testStartupDemGrace_fallsBackToGpsAfterGraceAndAnchorsImmediatelyWhenDemDisabled_tstFil058_2() {
        assertPostGraceFallbackAndShutDownRestart()

        // Gate 3 watchpoint: reanchorOnResume(438.0) under DEM+GPS with unpopulated DEM (0L) -> 0 ms delay
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        bindRefSensors({ null }, { 0L }, { 444.03 }, { 12_000L })
        val resumeDev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        resumeDev.refreshCachedPreferences()
        resumeDev.reanchorOnResume(438.0)
        resumeDev.handlePressureMeasurement(pressureForAltM(470.0), 10_000L)
        resumeDev.calculateMetrics(12_000L)
        assertEquals("reanchorOnResume() must bypass startup grace (0 ms)", 12_000L, resumeDev.lastGpsUpdateTimestampMs)

        // DEM disabled (GPS-only): immediate GPS anchoring at t=2 s without 5 s grace
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        val gpsOnlyDev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        gpsOnlyDev.refreshCachedPreferences()
        gpsOnlyDev.handlePressureMeasurement(pressureForAltM(470.0), 10_000L)
        gpsOnlyDev.calculateMetrics(12_000L)
        assertEquals("GPS-only mode must anchor immediately at t=2 s", 12_000L, gpsOnlyDev.lastGpsUpdateTimestampMs)
        assertTrue(gpsOnlyDev.ekf.hasReferenceAnchor)
    }

    private fun feedIndoorIsaWait(device: AltitudeAndSlopeDevice_ATTFused, startMs: Long, seconds: Int) {
        val p313 = pressureForAltM(312.94)
        for (sec in 0..seconds) {
            device.handlePressureMeasurement(p313, startMs + sec * 1_000L)
            device.calculateMetrics(startMs + sec * 1_000L)
            assertEquals("Unanchored raw ISA must not publish during wait", null, device.mAltitudeSensor?.value)
        }
    }

    private fun assertStartInAutoPauseAndFreshTrackingGrace() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        var demVal: Double? = null
        var demTs = 0L
        bindRefSensors({ demVal }, { demTs }, { null }, { 0L })

        val dev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        dev.refreshCachedPreferences()

        // Start-in-Auto-Pause indoors (isTracking=true, isAutoPaused=true) for 12 s: must not burn grace
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns true
        feedIndoorIsaWait(dev, startMs = 1_000L, seconds = 12)

        // Auto-pause ends -> fresh 5 s grace starts at t=14 s; offline fallback only at >= 19 s
        every { TrainingApplication.isAutoPaused() } returns false
        dev.handlePressureMeasurement(pressureForAltM(312.94), 14_000L)
        dev.calculateMetrics(16_000L)
        assertEquals("Fresh grace must still defer at +2 s after recording starts", null, dev.mAltitudeSensor?.value)
        dev.calculateMetrics(19_000L)
        assertEquals(312.94, (dev.mAltitudeSensor?.value as Number).toDouble(), 1.0)

        // Post-offline onAccumulatorsReset() clears stale unanchored ISA & grace clocks
        dev.resetAccumulatorsForTest()
        assertEquals("Unanchored ISA must clear on accumulator reset", null, dev.mAltitudeSensor?.value)
        dev.handlePressureMeasurement(pressureForAltM(312.94), 25_000L)
        dev.calculateMetrics(27_000L)
        assertEquals("Fresh 5 s grace must apply after reset", null, dev.mAltitudeSensor?.value)
        demVal = 438.0
        demTs = 28_000L
        dev.calculateMetrics(28_000L)
        assertEquals(438.0, (dev.mAltitudeSensor?.value as Number).toDouble(), 0.5)
    }

    // REQ-FIL-063.1 / TST-FIL-063.1: Indoor READY (>10 s) & Start-in-Auto-Pause suppress raw ISA (312.94 m),
    // preserve fresh 5 s tracking grace, and clean up unanchored state on onAccumulatorsReset() while keeping anchors.
    @Test
    fun testIndoorPreStartWait_suppressesRawIsaPreservesFreshTrackingGraceAndReset_tstFil063_1() {
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        var demVal: Double? = null
        var demTs = 0L
        bindRefSensors({ demVal }, { demTs }, { null }, { 0L })

        val device = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        device.refreshCachedPreferences()

        // 1. Pre-start indoor READY wait for 12 s: raw ISA 312.94 m must never publish
        every { TrainingApplication.isTracking() } returns false
        every { TrainingApplication.isPaused() } returns true
        feedIndoorIsaWait(device, startMs = 1_000L, seconds = 12)

        // 2. User walks outside in READY -> DEM 438.0 m arrives before Start -> anchors immediately on baro flush
        demVal = 438.0
        demTs = 14_000L
        device.handlePressureMeasurement(pressureForAltM(312.94), 14_500L)
        assertTrue("EKF must anchor on DEM prior to tracking start", device.ekf.hasReferenceAnchor)
        assertEquals(438.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)
        assertEquals(0.0, (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)
        assertEquals(0.0, (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 1e-6)

        // 3. Start tracking (RESET_ACCUMULATORS_INTENT): valid DEM anchor survives intact for r=0
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        device.resetAccumulatorsForTest()
        assertEquals(438.0, (device.mAltitudeSensor?.value as Number).toDouble(), 0.5)

        assertStartInAutoPauseAndFreshTrackingGrace()
    }

    // REQ-FIL-063.2 / REQ-FIL-063.3 / TST-FIL-063.2: Pre-populated DEM anchors directly inside baro callback before
    // calculateMetrics(), READY DEM+GPS defers cold GPS, and 2-State publishes immediately in READY & TRACKING.
    @Test
    fun testPrePublishDemAnchoringInBaroCallbackAndTwoStateParity_tstFil063_2() {
        // 1. DEM already populated on MySensorManager before any calculateMetrics() call
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        bindRefSensors({ 438.0 }, { 9_000L }, { null }, { 0L })

        val demReadyDev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        demReadyDev.refreshCachedPreferences()
        demReadyDev.handlePressureMeasurement(pressureForAltM(312.94), 10_000L)
        assertTrue("Baro callback must consume available DEM immediately", demReadyDev.ekf.hasReferenceAnchor)
        assertEquals(438.0, (demReadyDev.mAltitudeSensor?.value as Number).toDouble(), 0.5)

        // 2. Pre-tracking READY with DEM+GPS defers cold GPS (444.03 m) until DEM arrives
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns true
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns true
        every { TrainingApplication.isTracking() } returns false
        every { TrainingApplication.isPaused() } returns true
        var demVal: Double? = null
        var demTs = 0L
        bindRefSensors({ demVal }, { demTs }, { 444.03 }, { 10_000L })
        val readyDualDev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        readyDualDev.refreshCachedPreferences()
        readyDualDev.handlePressureMeasurement(pressureForAltM(312.94), 20_000L)
        assertEquals("Cold GPS must stay deferred in READY", 0L, readyDualDev.lastGpsUpdateTimestampMs)
        assertEquals(null, readyDualDev.mAltitudeSensor?.value)
        demVal = 438.0
        demTs = 21_000L
        readyDualDev.handlePressureMeasurement(pressureForAltM(312.94), 21_500L)
        assertEquals(438.0, (readyDualDev.mAltitudeSensor?.value as Number).toDouble(), 0.5)

        // 3. 2-State barometer-only mode publishes immediately in READY and TRACKING
        every { AttFusedAltitudePreferences.isEffectiveDemActive(any()) } returns false
        every { AttFusedAltitudePreferences.isEffectiveGpsActive(any()) } returns false
        val twoStateDev = AltitudeAndSlopeDevice_ATTFused(mockContext, mockSensorManager, autoStartScheduler = false)
        twoStateDev.refreshCachedPreferences()
        twoStateDev.handlePressureMeasurement(pressureForAltM(312.94), 30_000L)
        assertEquals(312.94, (twoStateDev.mAltitudeSensor?.value as Number).toDouble(), 1.0)
    }
}
