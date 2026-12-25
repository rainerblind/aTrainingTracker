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
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterManager
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.filters.TimedMovingAverageFilter
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.ProxySensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying stabilized VAM calculation, linear regression smoothing,
 * stationary gating, flat road deadband, and outlier clamping (REQ-FIL-012, TST-FIL-004, ATT-1621).
 */
class VerticalSpeedAndSlopeDeviceTest {

    private val windowSize = VerticalSpeedAndSlopeDevice.VAM_WINDOW_SIZE // 15

    @After
    fun tearDown() {
        BANALService.setFilterManager(null)
        unmockkAll()
    }

    @Test
    fun testCalculateLinearRegressionSlope_withLinearRamp_computesExactSlope() {
        val history = DoubleArray(windowSize)
        val rateOfAscentMps = 0.2222 // ~800 m/h
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * rateOfAscentMps)
        }

        val slope = VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, windowSize, 0)
        assertEquals(rateOfAscentMps, slope, 0.001)
    }

    @Test
    fun testCalculateLinearRegressionSlope_insufficientSamples_returnsZero() {
        val history = DoubleArray(windowSize) { 100.0 }
        assertEquals(0.0, VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, 0, 0), 0.0001)
        assertEquals(0.0, VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, 1, 1), 0.0001)
        assertEquals(0.0, VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(null, 5, 0), 0.0001)
    }

    @Test
    fun testCalculateLinearRegressionSlope_warmup_computesImmediateDynamicSlope() {
        val history = DoubleArray(windowSize)
        history[0] = 100.0
        history[1] = 100.5 // 0.5 m/s delta across 2 samples

        val slope2 = VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, 2, 2)
        assertEquals(0.5, slope2, 0.001)

        history[2] = 101.0 // 0.5 m/s across 3 samples
        val slope3 = VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, 3, 3)
        assertEquals(0.5, slope3, 0.001)
    }

    @Test
    fun testCalculateVam_stationaryIndoorNoise_suppressedToZero() {
        val history = DoubleArray(windowSize)
        // Oscillating altitude representing stationary indoor/basement GPS noise (+-0.03 m/s = +-108 m/h)
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (if (i % 2 == 0) 0.15 else -0.15)
        }

        // Speed is 0.0 m/s (stationary), minSpeed is 0.5 m/s
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 0.0, 0.5)
        assertEquals("Stationary noise below 150 m/h must be clamped to 0", 0, vam)
    }

    @Test
    fun testCalculateVam_stationaryElevator_preservesGenuineAscent() {
        val history = DoubleArray(windowSize)
        val climbRateMps = 0.5 // 1800 m/h
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * climbRateMps)
        }

        // Horizontal speed is 0.0 m/s (e.g. elevator or ski lift), but vertical movement is genuine (1800 m/h >= 150 m/h)
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 0.0, 0.5)
        assertEquals(1800, vam)
    }

    @Test
    fun testCalculateVam_steadyClimb_convergesAccurately() {
        val history = DoubleArray(windowSize)
        val targetVam = 800.0 // 800 m/h
        val mps = targetVam / 3600.0
        for (i in 0 until windowSize) {
            history[i] = 250.0 + (i * mps)
        }

        // Moving at 5.0 m/s (> minSpeed 0.5 m/s)
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 5.0, 0.5)
        assertEquals(800, vam)
    }

    @Test
    fun testCalculateVam_flatRoadDeadband_clampsMicroFluctuationsToZero() {
        val history = DoubleArray(windowSize)
        // Tiny barometric drift of 0.005 m/s (~18 m/h < 35 m/h deadband)
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * 0.005)
        }

        // Moving at 8.0 m/s on flat road
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 8.0, 0.5)
        assertEquals("Micro-fluctuations below 35 m/h must clamp to 0", 0, vam)
    }

    @Test
    fun testCalculateVam_steadyDescent_convergesToNegativeVam() {
        val history = DoubleArray(windowSize)
        val targetVam = -600.0 // -600 m/h
        val mps = targetVam / 3600.0
        for (i in 0 until windowSize) {
            history[i] = 500.0 + (i * mps)
        }

        // Moving at 10.0 m/s downhill
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 10.0, 0.5)
        assertEquals(-600, vam)
    }

    @Test
    fun testCalculateVam_glitchOutlierClamping_boundsExtremeJumps() {
        val history = DoubleArray(windowSize)
        // Extreme positive anomaly: +20 m/s = 72,000 m/h
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * 20.0)
        }

        val vamMax = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 5.0, 0.5)
        assertEquals("Extreme jump must be clamped to +3000 m/h", 3000, vamMax)

        // Extreme negative anomaly: -20 m/s = -72,000 m/h
        for (i in 0 until windowSize) {
            history[i] = 500.0 - (i * 20.0)
        }
        val vamMin = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 5.0, 0.5)
        assertEquals("Extreme negative jump must be clamped to -8000 m/h", -8000, vamMin)
    }

    @Test
    fun testCircularBufferWrapping_maintainsCorrectChronologicalOrder() {
        val history = DoubleArray(windowSize)
        val rateMps = 0.25 // 900 m/h

        // Simulate 30 samples inserted into size 15 ring buffer
        var head = 0
        for (step in 0 until 30) {
            history[head] = step * rateMps
            head = (head + 1) % windowSize
        }

        // History count is full windowSize (15)
        val slope = VerticalSpeedAndSlopeDevice.calculateLinearRegressionSlope(history, windowSize, head)
        assertEquals(rateMps, slope, 0.001)

        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, head, 6.0, 0.5)
        assertEquals(900, vam)
    }

    @Test
    fun testCalculateVam_degradedGpsAccuracy_suppressesVamToZero() {
        val history = DoubleArray(windowSize)
        val rateMps = 0.5 // 1800 m/h climb ramp
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * rateMps)
        }

        // Horizontal speed is 2.0 m/s (moving), but GPS accuracy is degraded (28.0m > 20.0m)
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 2.0, 0.5, 28.0)
        assertEquals("Degraded GPS accuracy (> 20.0m) must suppress VAM to 0", 0, vam)
    }

    @Test
    fun testCalculateVam_lowSpeedIndoorWander_suppressedByElevatedDeadband() {
        val history = DoubleArray(windowSize)
        // Simulated multipath wander: 110 m/h altitude drift (< 150 m/h deadband)
        val driftMps = 110.0 / 3600.0
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * driftMps)
        }

        // Phantom horizontal speed from wander is 0.8 m/s (0.5 <= speed < 1.2 m/s), accuracy is 12.0m (<= 20m)
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 0.8, 0.5, 12.0)
        assertEquals("Low-speed indoor GPS wander with raw VAM < 150 m/h must be clamped to 0", 0, vam)
    }

    @Test
    fun testCalculateVam_lowSpeedGenuineClimb_preserved() {
        val history = DoubleArray(windowSize)
        // Genuine steep climb or elevator: 600 m/h (> 150 m/h)
        val climbMps = 600.0 / 3600.0
        for (i in 0 until windowSize) {
            history[i] = 100.0 + (i * climbMps)
        }

        // Low speed 0.8 m/s (e.g. steep mountain hiking or walking up stairs), accuracy 8.0m
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 0.8, 0.5, 8.0)
        assertEquals("Genuine vertical rate >= 150 m/h at low speed must be preserved", 600, vam)
    }

    @Test
    fun testCalculateVam_backwardCompatibleFiveParamOverload_worksIdentically() {
        val history = DoubleArray(windowSize)
        val targetVam = 800.0
        val mps = targetVam / 3600.0
        for (i in 0 until windowSize) {
            history[i] = 250.0 + (i * mps)
        }

        // Calling 5-param overload delegates to accuracy = 0.0m
        val vam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 5.0, 0.5)
        assertEquals(800, vam)
    }

    /**
     * TST-FIL-004.4: Replicates Workout #455 trace (GPS 492.0m -> DEM 438.0m at standstill,
     * followed by first 20m movement) and asserts that re-seeding eliminates the +22.5m DESCENT
     * jump and -59% SLOPE spike (REQ-FIL-012.5, ATT-5373).
     */
    @Test
    fun testStandstillAltitudeSourceTransition_suppressesDescentAndSlopeArtifacts() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        val mockFilterManager = mockk<FilterManager>()
        BANALService.setFilterManager(mockFilterManager)
        every { mockFilterManager.createFilter(any()) } returns Unit
        every { mockFilterManager.shiftFilter(any(), any()) } returns Unit

        var altitudeFilterVal = 492.0
        var altitudeSuperFilterVal = 492.0
        var speedFilterVal = 0.0

        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            if (fd.sensorType == SensorType.ALTITUDE) {
                if (fd.filterConstant == 21.0) {
                    FilteredSensorData(SensorType.ALTITUDE, altitudeFilterVal, "$altitudeFilterVal m", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                } else {
                    FilteredSensorData(SensorType.ALTITUDE, altitudeSuperFilterVal, "$altitudeSuperFilterVal m", null, FilterType.MOVING_AVERAGE_TIME, 300.0)
                }
            } else if (fd.sensorType == SensorType.SPEED_mps) {
                FilteredSensorData(SensorType.SPEED_mps, speedFilterVal, "$speedFilterVal km/h", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
            } else {
                FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        every { mockFilterManager.reseedFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val num = secondArg<Number>().toDouble()
            if (fd.filterConstant == 21.0) {
                altitudeFilterVal = num
            } else if (fd.filterConstant == 300.0) {
                altitudeSuperFilterVal = num
            }
        }

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)

        // GPS Device emitting 492.0m WGS84 ellipsoid height
        val gpsDevice = mockk<MyDevice>(relaxed = true)
        every { gpsDevice.name } returns "SpeedAndLocationDevice (GPS)"
        val gpsSensor = mockk<MySensor<Number>>(relaxed = true)
        every { gpsSensor.device } returns gpsDevice
        every { gpsSensor.value } returns 492.0

        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns gpsSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)

        // Second 1 & 2: Standstill with GPS (492.0m)
        device.calculateMetrics()
        assertEquals(gpsDevice, device.lastAltitudeSourceDevice)

        device.calculateMetrics()
        assertEquals("Descent during GPS warmup must be 0.0m", 0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

        // Second 3: Standstill (distance = 0.0m) - DEM elevation arrives (438.0m, a -54.0m geoid undulation drop!)
        val demDevice = mockk<MyDevice>(relaxed = true)
        every { demDevice.name } returns "AltitudeFromPositionDevice"
        val demSensor = mockk<MySensor<Number>>(relaxed = true)
        every { demSensor.device } returns demDevice
        every { demSensor.value } returns 438.0
        every { proxySensor.bestSensor } returns demSensor

        device.calculateMetrics()

        assertEquals("Source device must transition to DEM device", demDevice, device.lastAltitudeSourceDevice)
        assertEquals("Super-filtered reference must be reseeded to DEM altitude (438.0m)", 438.0, device.lastAltitudeSuperFiltered, 0.001)
        assertEquals("Descent must remain strictly 0.0m upon DEM transition at standstill", 0.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        assertEquals("Vertical speed must remain 0 m/h upon DEM transition at standstill", 0, (device.verticalSpeedSensor.value as Number).toInt())

        // Seconds 11 to 16: Athlete starts riding (speed = 4.0 m/s > minSpeed 0.5 m/s) on flat/gentle DEM terrain
        speedFilterVal = 4.0
        for (sec in 11..16) {
            altitudeFilterVal = 438.0 + (sec - 10) * 0.05
            altitudeSuperFilterVal = 438.0 + (sec - 10) * 0.02
            device.calculateMetrics()
            val slope = (device.slopeSensor.value as Number).toInt()
            assertTrue("Slope must not jump to negative anomaly like -59% (actual: $slope%)", slope >= -5)
        }

        assertEquals("Total descent must remain strictly 0.0m throughout initial riding", 0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-004.5: Verifies that ALTITUDE_CORRECTION_INTENT uniformly shifts super-filtered altitude
     * and delegates shiftFilter to BANALService for both filters (REQ-FIL-012.6, ATT-5373).
     */
    @Test
    fun testAltitudeCorrectionIntent_shiftsFiltersAndSuperFilteredAltitude() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        val baroSensor = mockk<MySensor<Number>>(relaxed = true)
        every { baroSensor.device } returns baroDevice
        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns baroSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        device.lastAltitudeSuperFiltered = 500.0

        val intent = mockk<Intent>()
        every { intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 25.0

        device.altitudeCorrectionReceiver.onReceive(mockContext, intent)

        assertEquals("Super-filtered altitude must shift by +25.0m", 525.0, device.lastAltitudeSuperFiltered, 0.001)
        verify(exactly = 1) { mockFilterManager.shiftFilter(match { it.filterConstant == 21.0 }, 25.0) }
        verify(exactly = 0) { mockFilterManager.shiftFilter(match { it.filterConstant == 300.0 }, any()) }

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.1a: Verifies that ALTITUDE_CORRECTION_INTENT is ignored when ATTFused or DEM
     * is the active canonical SensorType.ALTITUDE source (REQ-FIL-024.1, ATT-8707).
     */
    @Test
    fun testAltitudeCorrectionIntent_ignoredWhenATTFusedOrDemIsActiveAltitudeSource() {
        for (nonBaroType in listOf(DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, DeviceType.ALTITUDE_FROM_POSITION)) {
            mockkConstructor(Intent::class)
            every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
            mockkStatic(ContextCompat::class)
            every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
            mockkStatic(DevicesDatabaseManager::class)
            every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

            val mockFilterManager = mockk<FilterManager>(relaxed = true)
            BANALService.setFilterManager(mockFilterManager)

            val mockContext = mockk<Context>(relaxed = true)
            val mockSensorManager = mockk<MySensorManager>(relaxed = true)
            val nonBaroDevice = mockk<MyDevice>(relaxed = true)
            every { nonBaroDevice.deviceType } returns nonBaroType
            val nonBaroSensor = mockk<MySensor<Number>>(relaxed = true)
            every { nonBaroSensor.device } returns nonBaroDevice
            val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
            every { proxySensor.bestSensor } returns nonBaroSensor
            every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

            val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
            device.lastAltitudeSuperFiltered = 438.0
            device.lastAltitude = 438.0

            val intent = mockk<Intent>()
            every { intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 100.0

            device.altitudeCorrectionReceiver.onReceive(mockContext, intent)

            assertEquals("Super-filtered altitude must NOT shift for $nonBaroType", 438.0, device.lastAltitudeSuperFiltered, 0.001)
            assertEquals("Last altitude must NOT shift for $nonBaroType", 438.0, device.lastAltitude, 0.001)
            verify(exactly = 0) { mockFilterManager.shiftFilter(any(), any()) }

            device.shutDown()
            BANALService.setFilterManager(null)
            unmockkAll()
        }
    }

    /**
     * TST-FIL-024.1b: Verifies active ALTITUDE_FROM_PRESSURE shifts wrapped ring-buffer slots
     * alongside FilterManager filters and baseline fields (REQ-FIL-024.1, REQ-FIL-024.4).
     */
    @Test
    fun testAltitudeCorrectionIntent_shiftsWrappedRingBufferWhenBaroIsActive() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> FilteredSensorData(SensorType.ALTITUDE, 338.0, "338 m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 5.0, "5 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        val baroSensor = mockk<MySensor<Number>>(relaxed = true)
        every { baroSensor.device } returns baroDevice
        every { baroSensor.value } returns 338.0
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns baroSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        // Fill past VAM_WINDOW_SIZE (15) to wrap ring buffer head
        repeat(18) { device.calculateMetrics() }
        assertEquals(3, device.altitudeHistoryHead)
        assertEquals(windowSize, device.altitudeHistoryCount)

        val intent = mockk<Intent>()
        every { intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 100.0
        device.altitudeCorrectionReceiver.onReceive(mockContext, intent)

        assertEquals(438.0, device.lastAltitudeSuperFiltered, 0.001)
        assertEquals(438.0, device.lastAltitude, 0.001)
        for (idx in 0 until windowSize) {
            assertEquals("Wrapped slot $idx must shift by +100.0m", 438.0, device.getAltitudeHistoryAt(idx), 0.001)
        }
        verify(exactly = 1) { mockFilterManager.shiftFilter(match { it.filterConstant == 21.0 }, 100.0) }
        verify(exactly = 0) { mockFilterManager.shiftFilter(match { it.filterConstant == 300.0 }, any()) }

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.2: Verifies synchronized onAccumulatorsReset() clears stale pre-workout baselines
     * and prevents phantom startup descent on RESET_ACCUMULATORS_INTENT (REQ-FIL-024.2).
     */
    @Test
    fun testOnAccumulatorsReset_clearsStaleAltitudeStateAndPreventsStartupPhantomDescent() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var currentFilteredAlt = 540.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> FilteredSensorData(SensorType.ALTITUDE, currentFilteredAlt, "$currentFilteredAlt m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 0.0, "0 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val attFusedDevice = mockk<MyDevice>(relaxed = true)
        every { attFusedDevice.deviceType } returns DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
        val attFusedSensor = mockk<MySensor<Number>>(relaxed = true)
        every { attFusedSensor.device } returns attFusedDevice
        every { attFusedSensor.value } returns 540.0
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns attFusedSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        repeat(5) { device.calculateMetrics() }

        // Simulate workout start accumulator reset while new baseline is 438.0m
        device.onAccumulatorsReset()

        assertEquals(null, device.lastAltitudeSuperFiltered)
        assertEquals(null, device.lastAltitude)
        assertEquals(null, device.lastAltitudeSourceDevice)
        assertEquals(0, device.altitudeHistoryCount)
        assertEquals(0, device.altitudeHistoryHead)

        currentFilteredAlt = 438.0
        every { attFusedSensor.value } returns 438.0
        device.calculateMetrics()

        assertEquals("Descent must be 0.0m after accumulator reset", 0.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        assertEquals("Ascent must be 0.0m after accumulator reset", 0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.3a: Verifies same-device step discontinuity (e.g. ATTFused initial Baro-to-DEM
     * re-anchor snap 538m -> 438m) triggers reseedAltitudeFilters without phantom descent or -203% slope.
     */
    @Test
    fun testSameDeviceAltitudeStep_reseedsFiltersWithoutPhantomDescentOrSlope() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var filter21 = 538.0
        var filter300 = 538.0
        var speedVal = 2.5
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> {
                    val v = if (fd.filterConstant == 21.0) filter21 else filter300
                    FilteredSensorData(SensorType.ALTITUDE, v, "$v m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                }
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, speedVal, "$speedVal m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        every { mockFilterManager.reseedFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val num = secondArg<Number>().toDouble()
            if (fd.filterConstant == 21.0) filter21 = num else filter300 = num
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val attFusedDevice = mockk<MyDevice>(relaxed = true)
        every { attFusedDevice.name } returns "ATT Fused Altitude"
        every { attFusedDevice.deviceType } returns DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
        var rawAlt = 538.0
        val attFusedSensor = mockk<MySensor<Number>>(relaxed = true)
        every { attFusedSensor.device } returns attFusedDevice
        every { attFusedSensor.value } answers { rawAlt }
        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns attFusedSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        // Row 0: uncalibrated initial baro sample
        device.calculateMetrics()

        // Row 1: same ATTFused device snaps -100m to DEM anchor (538m -> 438m)
        rawAlt = 438.0
        device.calculateMetrics()

        assertEquals(438.0, device.lastAltitudeSuperFiltered, 0.001)
        assertEquals(438.0, device.lastAltitude, 0.001)
        assertEquals("Descent must stay 0.0m after same-device step reseed", 0.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        assertEquals("Ascent must stay 0.0m after same-device step reseed", 0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
        assertEquals("Slope must not spike to -203% on same-device step", 0, (device.slopeSensor.value as Number).toInt())
        verify(exactly = 1) { mockFilterManager.reseedFilter(match { it.filterConstant == 21.0 }, 438.0) }
        verify(exactly = 0) { mockFilterManager.reseedFilter(match { it.filterConstant == 300.0 }, any()) }

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.3b: Verifies genuine steady-state climb and descent (+0.5 m/s and -0.5 m/s
     * at 5.0 m/s horizontal speed) integrate ASCENT, DESCENT, VAM, and SLOPE without false reseeding.
     */
    @Test
    fun testSteadyStateClimbAndDescent_preservedWithSameDeviceGuard() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var currentAlt = 400.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> FilteredSensorData(SensorType.ALTITUDE, currentAlt, "$currentAlt m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 5.0, "5 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val attFusedDevice = mockk<MyDevice>(relaxed = true)
        every { attFusedDevice.deviceType } returns DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
        val attFusedSensor = mockk<MySensor<Number>>(relaxed = true)
        every { attFusedSensor.device } returns attFusedDevice
        every { attFusedSensor.value } answers { currentAlt }
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns attFusedSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)

        // 10s steady climb at +0.5 m/s (10% grade at 5.0 m/s, 1800 m/h VAM)
        device.calculateMetrics() // baseline 400.0m
        repeat(10) {
            currentAlt += 0.5
            device.calculateMetrics()
        }
        assertEquals(5.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
        assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        assertEquals(1800, (device.verticalSpeedSensor.value as Number).toInt())
        assertEquals(10, (device.slopeSensor.value as Number).toInt())

        // 6s steady descent at -0.5 m/s
        repeat(6) {
            currentAlt -= 0.5
            device.calculateMetrics()
        }
        assertEquals(3.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        verify(exactly = 0) { mockFilterManager.reseedFilter(any(), any()) }

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.1c: Reproduces the Cold Stage 6 active-barometer calibration race where
     * AltitudeFromPressureDevice updates its sensor value (>= 15.0m) and calculateMetrics()
     * executes before asynchronous ALTITUDE_CORRECTION_INTENT delivery; verifies zero premature
     * reseed and zero double-shift.
     */
    @Test
    fun testActiveBaroCalibrationAboveThreshold_beforeCorrectionBroadcast_noDoubleShiftOrReseed() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var filter21 = 413.0
        var filter300 = 413.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> {
                    val v = if (fd.filterConstant == 21.0) filter21 else filter300
                    FilteredSensorData(SensorType.ALTITUDE, v, "$v m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                }
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 3.0, "3 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        every { mockFilterManager.shiftFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val d = secondArg<Double>()
            if (fd.filterConstant == 21.0) filter21 += d else filter300 += d
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.name } returns "Barometer"
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        var rawAlt = 413.0
        val baroSensor = mockk<MySensor<Number>>(relaxed = true)
        every { baroSensor.device } returns baroDevice
        every { baroSensor.value } answers { rawAlt }
        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns baroSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        // Steady pre-calibration baseline at 413.0m
        device.calculateMetrics()
        device.calculateMetrics()
        assertEquals(413.0, device.lastAltitudeSuperFiltered, 0.001)

        // Baro calibrates +25.0m (413m -> 438m): newValue() updates synchronously before Intent arrives
        rawAlt = 438.0
        device.calculateMetrics()

        verify(exactly = 0) { mockFilterManager.reseedFilter(any(), any()) }
        assertEquals("Super-filtered baseline must remain 413.0m until broadcast shift", 413.0, device.lastAltitudeSuperFiltered, 0.001)

        // Now asynchronous ALTITUDE_CORRECTION_INTENT (+25.0m) arrives
        val intent = mockk<Intent>()
        every { intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 25.0
        device.altitudeCorrectionReceiver.onReceive(mockContext, intent)

        assertEquals("Must shift once to 438.0m, never double-shift to 463.0m", 438.0, device.lastAltitudeSuperFiltered, 0.001)
        assertEquals(438.0, filter21, 0.001)
        verify(exactly = 1) { mockFilterManager.shiftFilter(match { it.filterConstant == 21.0 }, 25.0) }
        verify(exactly = 0) { mockFilterManager.shiftFilter(match { it.filterConstant == 300.0 }, any()) }

        // Subsequent ticks at calibrated 438.0m produce zero phantom ascent/descent, slope, or VAM
        repeat(3) {
            device.calculateMetrics()
            assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
            assertEquals(0, (device.slopeSensor.value as Number).toInt())
        }
        assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
        assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-024.3c: Verifies non-finite delta (NaN, +/-Infinity) in ALTITUDE_CORRECTION_INTENT
     * and non-finite rawAlt in checkAltitudeSourceTransition() are rejected without poisoning baselines.
     */
    @Test
    fun testNonFiniteDeltaAndRawAltitude_rejectedCleanly() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> FilteredSensorData(SensorType.ALTITUDE, 438.0, "438 m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 2.0, "2 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        var rawAlt = 438.0
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns baroDevice
        every { altSensor.value } answers { rawAlt }
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns altSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        device.calculateMetrics()
        assertEquals(438.0, device.lastAltitude, 0.001)
        assertEquals(438.0, device.lastAltitudeSuperFiltered, 0.001)

        // Reject NaN, +Infinity, -Infinity deltas in ALTITUDE_CORRECTION_INTENT
        for (badDelta in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val intent = mockk<Intent>()
            every { intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns badDelta
            device.altitudeCorrectionReceiver.onReceive(mockContext, intent)
        }
        verify(exactly = 0) { mockFilterManager.shiftFilter(any(), any()) }
        assertEquals(438.0, device.lastAltitudeSuperFiltered, 0.001)
        assertEquals(438.0, device.lastAltitude, 0.001)

        // Reject +Infinity, -Infinity, NaN rawAlt on same-device ATTFused or baro ticks
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
        for (badRaw in listOf(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN)) {
            rawAlt = badRaw
            device.calculateMetrics()
        }
        verify(exactly = 0) { mockFilterManager.reseedFilter(any(), any()) }
        assertEquals(438.0, device.lastAltitude, 0.001)
        assertEquals(438.0, device.lastAltitudeSuperFiltered, 0.001)

        device.shutDown()
        unmockkAll()
    }

    /**
     * TST-FIL-072.3 (Stage 6 Bounce 1/5): Verifies VerticalSpeedAndSlopeDevice accepts
     * AttFusedDevice.ALTITUDE_CORRECTION_INTENT for canonical ATT_FUSED (< 15 m smooth shift,
     * >= 15 m broadcast-first shift, AND >= 15 m 1-Hz timer-race reseed without double-shift).
     */
    @Test
    fun testAttFusedCalibrationBroadcast_shiftsUnder15mAndSuppresses1HzRaceDoubleShiftAbove15m_tstFil072_3() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var filter21 = 413.0
        var filter300 = 413.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> {
                    val v = if (fd.filterConstant == 21.0) filter21 else filter300
                    FilteredSensorData(SensorType.ALTITUDE, v, "$v m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                }
                SensorType.SPEED_mps -> FilteredSensorData(SensorType.SPEED_mps, 3.0, "3 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        every { mockFilterManager.shiftFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val d = secondArg<Double>()
            if (fd.filterConstant == 21.0) filter21 += d else filter300 += d
        }
        every { mockFilterManager.reseedFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val num = secondArg<Number>().toDouble()
            if (fd.filterConstant == 21.0) filter21 = num else filter300 = num
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val attFusedDevice = mockk<MyDevice>(relaxed = true)
        every { attFusedDevice.name } returns "att_fused"
        every { attFusedDevice.deviceType } returns DeviceType.ATT_FUSED
        var rawAlt = 413.0
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns attFusedDevice
        every { altSensor.value } answers { rawAlt }
        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns altSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        try {
            // Establish flat baseline at 413.0 m
            repeat(3) { device.calculateMetrics() }
            assertEquals(413.0, device.lastAltitudeSuperFiltered, 0.001)

            // 1. Sub-threshold (< 15 m) manual calibration (+8.0 m -> 421.0 m) MUST shift filters cleanly
            rawAlt = 421.0
            val smallIntent = mockk<Intent>()
            every { smallIntent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 8.0
            device.altitudeCorrectionReceiver.onReceive(mockContext, smallIntent)
            assertEquals(421.0, device.lastAltitudeSuperFiltered, 0.001)
            assertEquals(421.0, filter21, 0.001)
            repeat(3) {
                device.calculateMetrics()
                assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
                assertEquals(0, (device.slopeSensor.value as Number).toInt())
            }
            assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
            assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

            // 2. Large (>= 15 m) calibration (+25.0 m -> 446.0 m) where broadcast arrives BEFORE 1-Hz tick
            rawAlt = 446.0
            val largeBeforeTickIntent = mockk<Intent>()
            every { largeBeforeTickIntent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 25.0
            device.altitudeCorrectionReceiver.onReceive(mockContext, largeBeforeTickIntent)
            assertEquals(446.0, device.lastAltitudeSuperFiltered, 0.001)
            assertEquals(446.0, filter21, 0.001)
            repeat(3) {
                device.calculateMetrics()
                assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
                assertEquals(0, (device.slopeSensor.value as Number).toInt())
            }
            verify(exactly = 0) { mockFilterManager.reseedFilter(any(), any()) }
            assertEquals(446.0, device.lastAltitudeSuperFiltered, 0.001)
            assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
            assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

            // 3. Large (>= 15 m) calibration (+30.0 m -> 476.0 m) where 1-Hz tick races BEFORE async broadcast
            rawAlt = 476.0
            device.calculateMetrics() // checkAltitudeSourceTransition() reseeds cleanly to 476.0 m
            verify(exactly = 1) { mockFilterManager.reseedFilter(match { it.filterConstant == 21.0 }, 476.0) }
            assertEquals(476.0, device.lastAltitudeSuperFiltered, 0.001)

            val racingIntent = mockk<Intent>()
            every { racingIntent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0) } returns 30.0
            device.altitudeCorrectionReceiver.onReceive(mockContext, racingIntent)
            assertEquals("Racing broadcast must NOT double-shift 476.0 -> 506.0", 476.0, device.lastAltitudeSuperFiltered, 0.001)
            assertEquals(476.0, filter21, 0.001)
            repeat(3) {
                device.calculateMetrics()
                assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
                assertEquals(0, (device.slopeSensor.value as Number).toInt())
            }
            assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
            assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)
        } finally {
            device.shutDown()
        }
    }

    /**
     * TST-FIL-092.1: Reproduces workout 2026-12-17_060455 (pre-pause -643 m/h descent, 235s bakery
     * auto-pause with 0.0 m/s filling 21s cSpeedFilter and t=431.21s +20m baro glitch, followed by
     * resume at 1.92..2.92 m/s over 442.53..442.15 m) and asserts zero -38% slope spike.
     */
    @Tst("TST-FIL-092.1")
    @Test
    fun testBakeryAutoPauseResumeSequence_2026_12_17_060455_clearsHistoryAndPreventsMinus38SlopeSpike_tstFil092_1() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

        var paused = false
        var autoPaused = false
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } answers { paused }
        every { TrainingApplication.isAutoPaused() } answers { autoPaused }
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        var clockMs = 189_000L
        val altFilter = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 21L) { clockMs }
        val altSuperFilter = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 300L) { clockMs }
        val speedFilter = TimedMovingAverageFilter(null, SensorType.SPEED_mps, 21L) { clockMs }

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when {
                fd.sensorType == SensorType.ALTITUDE && fd.filterConstant == 21.0 -> altFilter.filteredSensorData
                fd.sensorType == SensorType.ALTITUDE -> altSuperFilter.filteredSensorData
                fd.sensorType == SensorType.SPEED_mps -> speedFilter.filteredSensorData
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        every { mockFilterManager.reseedFilter(any(), any()) } answers {
            val fd = firstArg<FilterData>()
            val num = secondArg<Number?>()
            when {
                fd.sensorType == SensorType.ALTITUDE && fd.filterConstant == 21.0 -> altFilter.reseed(num)
                fd.sensorType == SensorType.ALTITUDE -> altSuperFilter.reseed(num)
                fd.sensorType == SensorType.SPEED_mps -> speedFilter.reseed(num)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val attFusedDevice = mockk<MyDevice>(relaxed = true)
        every { attFusedDevice.deviceType } returns DeviceType.ATT_FUSED
        var currentAlt = 445.32
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns attFusedDevice
        every { altSensor.value } answers { currentAlt }
        val proxySensor = mockk<ProxySensor<Number>>(relaxed = true)
        every { proxySensor.bestSensor } returns altSensor
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns proxySensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        try {
            // Phase 1: Pre-pause descent (-643 m/h = -0.1786 m/s) from t=175..204 (saturating 21s filter) ending at 442.64 m
            for (sec in 175..204) {
                clockMs = sec * 1_000L
                currentAlt = 442.64 + (204 - sec) * 0.1786
                altFilter.newValue(currentAlt)
                altSuperFilter.newValue(currentAlt)
                speedFilter.newValue(3.0)
                device.calculateMetrics()
            }
            assertEquals(15, device.altitudeHistoryCount)
            val prePauseVam = (device.verticalSpeedSensor.value as Number).toInt()
            assertTrue("Expected pre-pause descent < -500 m/h, was $prePauseVam", prePauseVam < -500)
            val ascentBeforePause = (device.ascentSensor.value as Number).toDouble()
            val descentBeforePause = (device.descentSensor.value as Number).toDouble()

            // Phase 2: 235s bakery auto-pause (t=205..439); speed=0.0 fills 21s cSpeedFilter & t=431s glitch arrives
            autoPaused = true
            for (sec in 205..439) {
                clockMs = sec * 1_000L
                val sampleAlt = if (sec == 431) 462.60 else 442.60
                currentAlt = sampleAlt
                altFilter.newValue(sampleAlt)
                altSuperFilter.newValue(sampleAlt)
                speedFilter.newValue(0.0)
                device.calculateMetrics()
            }

            // Phase 3: Auto-pause resumes at t=440..448 on flat village street (442.53 -> 442.15 m)
            autoPaused = false
            val resumeTrace = listOf(
                440 to (1.92 to 442.53),
                441 to (2.20 to 442.49),
                442 to (2.48 to 442.44),
                443 to (2.74 to 442.40),
                444 to (2.91 to 442.35),
                445 to (2.92 to 442.29),
                446 to (2.87 to 442.24),
                447 to (2.75 to 442.19),
                448 to (2.52 to 442.15)
            )
            val observedSlopes = mutableListOf<Int>()
            for ((index, entry) in resumeTrace.withIndex()) {
                val (sec, pair) = entry
                val (spd, alt) = pair
                clockMs = sec * 1_000L
                currentAlt = alt
                altFilter.newValue(alt)
                altSuperFilter.newValue(alt)
                speedFilter.newValue(spd)
                device.calculateMetrics()

                val slope = (device.slopeSensor.value as Number).toInt()
                observedSlopes.add(slope)
                if (index < VerticalSpeedAndSlopeDevice.POST_PAUSE_MIN_MOVING_SAMPLES - 1) {
                    assertEquals("Slope must remain 0% during post-resume warmup tick ${index + 1}", 0, slope)
                } else {
                    assertTrue("Post-resume slope at t=$sec must stay within [-5, +5]%, was $slope%", slope in -5..5)
                }
            }
            assertTrue("No -38% spike permitted in post-resume sequence: $observedSlopes", observedSlopes.all { it > -10 })
            val ascentDelta = (device.ascentSensor.value as Number).toDouble() - ascentBeforePause
            val descentDelta = (device.descentSensor.value as Number).toDouble() - descentBeforePause
            assertEquals("Pause glitch must not add phantom ascent (delta=$ascentDelta)", 0.0, ascentDelta, 0.001)
            assertTrue("Post-resume descent delta must remain <= 0.5m (delta=$descentDelta)", descentDelta <= 0.5)
        } finally {
            device.shutDown()
        }
    }

    /**
     * TST-FIL-092.2: Verifies manual pause and TRACKING_STATE_CHANGED broadcast resume reset
     * mAltitudeHistory & cSpeedFilter, suppress slope during 4 warm-up ticks, and clamp finite slope to [-35, 35]%.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-092.2")
    @Test
    fun testManualPauseAndTrackingStateBroadcastResume_resetsRingBufferAndGatesSlopeWarmup_tstFil092_2() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

        var paused = false
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } answers { paused }
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var alt21 = 300.0
        var alt300 = 300.0
        var speed21 = 3.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when {
                fd.sensorType == SensorType.ALTITUDE && fd.filterConstant == 21.0 ->
                    FilteredSensorData(SensorType.ALTITUDE, alt21, "$alt21 m", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                fd.sensorType == SensorType.ALTITUDE ->
                    FilteredSensorData(SensorType.ALTITUDE, alt300, "$alt300 m", null, FilterType.MOVING_AVERAGE_TIME, 300.0)
                fd.sensorType == SensorType.SPEED_mps ->
                    FilteredSensorData(SensorType.SPEED_mps, speed21, "$speed21 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val altDevice = mockk<MyDevice>(relaxed = true)
        every { altDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns altDevice
        every { altSensor.value } answers { alt21 }
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns altSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        try {
            // Steep pre-pause descent (-0.6 m/s at 1.0 m/s -> clamped to -35%)
            repeat(6) {
                alt21 -= 0.6
                alt300 -= 0.6
                speed21 = 1.0
                device.calculateMetrics()
            }
            assertEquals(-35, (device.slopeSensor.value as Number).toInt())
            assertEquals(6, device.altitudeHistoryCount)

            // Pause and resume via TRACKING_STATE_CHANGED broadcast without intermediate paused tick
            paused = true
            device.trackingStateChangedReceiver.onReceive(mockContext, Intent(TrainingApplication.TRACKING_STATE_CHANGED))
            paused = false
            alt21 = 296.0
            alt300 = 296.0
            device.trackingStateChangedReceiver.onReceive(mockContext, Intent(TrainingApplication.TRACKING_STATE_CHANGED))

            assertEquals("Ring buffer must reset on broadcast resume", 0, device.altitudeHistoryCount)
            assertEquals("Slope must reset to 0% on resume", 0, (device.slopeSensor.value as Number).toInt())
            assertEquals("VAM must reset to 0 m/h on resume", 0, (device.verticalSpeedSensor.value as Number).toInt())
            assertTrue(device.isPostResumeGateActive)
            verify(atLeast = 1) { mockFilterManager.reseedFilter(match { it.sensorType == SensorType.SPEED_mps }, null) }

            // First 4 moving ticks stay gated at 0%, 5th moving tick emits clamped physical slope
            speed21 = 1.0
            for (tick in 1..4) {
                alt21 += 0.6
                alt300 += 0.6
                device.calculateMetrics()
                assertEquals(tick, device.postResumeMovingSampleCount)
                assertEquals(0, (device.slopeSensor.value as Number).toInt())
            }
            alt21 += 0.6
            alt300 += 0.6
            device.calculateMetrics()
            assertFalse(device.isPostResumeGateActive)
            assertEquals("Steep +0.6 m/s at 1.0 m/s (+60%) must clamp to +35%", 35, (device.slopeSensor.value as Number).toInt())
        } finally {
            device.shutDown()
        }
    }

    /**
     * TST-FIL-092.3: Verifies isolated single-sample altitude glitches (+20.0 m / -10.0 m) are
     * rejected during both stationary and moving segments while consecutive climbs pass cleanly.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-092.3")
    @Test
    fun testIsolatedSingleSampleAltitudeGlitch_rejectedDuringStationaryAndMovingTicks_tstFil092_3() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)

        var alt21 = 442.0
        var alt300 = 442.0
        var speed21 = 0.0
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when {
                fd.sensorType == SensorType.ALTITUDE && fd.filterConstant == 21.0 ->
                    FilteredSensorData(SensorType.ALTITUDE, alt21, "$alt21 m", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                fd.sensorType == SensorType.ALTITUDE ->
                    FilteredSensorData(SensorType.ALTITUDE, alt300, "$alt300 m", null, FilterType.MOVING_AVERAGE_TIME, 300.0)
                fd.sensorType == SensorType.SPEED_mps ->
                    FilteredSensorData(SensorType.SPEED_mps, speed21, "$speed21 m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }

        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns baroDevice
        every { altSensor.value } answers { alt21 }
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns altSensor

        val device = VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
        try {
            // Stationary baseline at 442.0 m
            repeat(5) { device.calculateMetrics() }

            // Single-sample +20.0 m spike at standstill (t=431s glitch style) -> rejected
            alt21 = 462.0
            alt300 = 462.0
            device.calculateMetrics()
            assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
            assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
            alt21 = 442.0
            alt300 = 442.0
            device.calculateMetrics()
            assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
            assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

            // Moving flat baseline at 2.5 m/s, interrupted by single-sample -10.0 m glitch -> rejected
            speed21 = 2.5
            repeat(4) { device.calculateMetrics() }
            alt21 = 432.0
            alt300 = 432.0
            device.calculateMetrics()
            assertEquals(0, (device.slopeSensor.value as Number).toInt())
            assertEquals(0, (device.verticalSpeedSensor.value as Number).toInt())
            alt21 = 442.0
            alt300 = 442.0
            device.calculateMetrics()
            assertEquals(0, (device.slopeSensor.value as Number).toInt())
            assertEquals(0.0, (device.ascentSensor.value as Number).toDouble(), 0.001)
            assertEquals(0.0, (device.descentSensor.value as Number).toDouble(), 0.001)

            // Genuine consecutive climb (+2.0 m step corroborated by +0.5 m continuation <= 1.2 m/s) is accepted
            alt21 = 444.0
            alt300 = 444.0
            device.calculateMetrics() // 1st sample held provisionally
            alt21 = 444.5
            alt300 = 444.5
            device.calculateMetrics() // 2nd sample within 1.2 m/s of 444.0 corroborates genuine rise
            assertTrue((device.verticalSpeedSensor.value as Number).toInt() > 0)
            assertTrue((device.slopeSensor.value as Number).toInt() > 0)
        } finally {
            device.shutDown()
        }
    }

    /**
     * TST-FIL-092.4a: Reproduces the 2026-12-21_195915 stationary basement pocket-pressure transient
     * (436.4 -> 427.0 -> 445.4 -> 421.6 -> 437.0 m at 0 m/s) across direct 1-Hz steps, real 21 s / 300 s
     * TimedMovingAverageFilters, and a 2-tick corroborated plateau spike, asserting no 3000 m/h spike
     * and ASCENT/DESCENT <= 1.0 m.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-092.4")
    @Test
    fun testStationaryBasementPocketPressureTransient_suppresses3000MphSpikeAndLimitsAscentDescent_tstFil092_4() {
        val basementTrace = listOf(436.4, 427.0, 445.4, 421.6, 437.0, 437.0, 437.0, 437.0)

        // 1. Direct 1-Hz altitude sequence at 0 m/s
        run {
            var alt = 436.4
            val device = createStandardDevice(altProvider = { alt }, speedProvider = { 0.0 })
            try {
                for (sample in basementTrace) {
                    alt = sample
                    device.calculateMetrics()
                    val vam = (device.verticalSpeedSensor.value as Number).toInt()
                    assertTrue("Stationary basement VAM must not spike to +/-3000 m/h (was $vam)", kotlin.math.abs(vam) < 3000)
                }
                assertTrue("Direct trace ASCENT must stay <= 1.0 m", (device.ascentSensor.value as Number).toDouble() <= 1.0)
                assertTrue("Direct trace DESCENT must stay <= 1.0 m", (device.descentSensor.value as Number).toDouble() <= 1.0)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }

        // 2. Real 21s / 300s TimedMovingAverageFilter feeding the basement transient at 0 m/s
        run {
            var clockMs = 5_000L
            val alt21 = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 21L) { clockMs }
            val alt300 = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 300L) { clockMs }
            var rawAlt = 436.4
            val device = createFilterBackedDevice(
                altFilter = alt21,
                altSuperFilter = alt300,
                rawAltProvider = { rawAlt },
                speedProvider = { 0.0 }
            )
            try {
                for ((idx, sample) in basementTrace.withIndex()) {
                    clockMs = (5 + idx) * 1_000L
                    rawAlt = sample
                    alt21.newValue(sample)
                    alt300.newValue(sample)
                    device.calculateMetrics()
                    val vam = (device.verticalSpeedSensor.value as Number).toInt()
                    assertTrue("Filtered basement VAM must not spike to +/-3000 m/h (was $vam)", kotlin.math.abs(vam) < 3000)
                }
                assertTrue("Filtered trace ASCENT must stay <= 1.0 m", (device.ascentSensor.value as Number).toDouble() <= 1.0)
                assertTrue("Filtered trace DESCENT must stay <= 1.0 m", (device.descentSensor.value as Number).toDouble() <= 1.0)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }

        // 3. 2-tick corroborated plateau (+18.4 m squeeze held 2s before returning) must slew-clamp, not teleport +20.5 m
        run {
            var alt = 436.4
            val device = createStandardDevice(altProvider = { alt }, speedProvider = { 0.0 })
            try {
                repeat(5) { device.calculateMetrics() }
                for (sample in listOf(427.0, 445.4, 444.8, 421.6, 437.0, 437.0)) {
                    alt = sample
                    device.calculateMetrics()
                    val vam = (device.verticalSpeedSensor.value as Number).toInt()
                    assertTrue("2-tick plateau VAM must not spike to +/-3000 m/h (was $vam)", kotlin.math.abs(vam) < 3000)
                }
                assertTrue("2-tick plateau ASCENT must stay <= 1.0 m", (device.ascentSensor.value as Number).toDouble() <= 1.0)
                assertTrue("2-tick plateau DESCENT must stay <= 1.0 m", (device.descentSensor.value as Number).toDouble() <= 1.0)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }
    }

    /**
     * TST-FIL-092.4b: Verifies legitimate climbs/descents (+-0.1..+-1.5 m/s while moving) and
     * slow stair ascents (+0.3 m/s at 0.2..0.8 m/s) remain accurate under the slew-rate and stationary guards.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-092.4")
    @Test
    fun testLegitimateClimbingDescendingAndStairAscent_preservedWithSlewGuard_tstFil092_4() {
        var alt = 400.0
        var speed = 2.0
        val movingDevice = createStandardDevice(altProvider = { alt }, speedProvider = { speed })
        try {
            // 1. Gentle moving climb: +0.15 m/s (540 m/h) at 2.0 m/s for 20s -> +3.0 m ASCENT (>= 2.5 m hysteresis), 540 m/h VAM
            movingDevice.calculateMetrics()
            repeat(20) {
                alt += 0.15
                movingDevice.calculateMetrics()
            }
            assertEquals(3.0, (movingDevice.ascentSensor.value as Number).toDouble(), 0.01)
            assertEquals(540, (movingDevice.verticalSpeedSensor.value as Number).toInt())

            // 2. Steep moving descent: -1.5 m/s (-5400 m/h unclipped within [-8000, +3000] m/h) at 5.0 m/s for 15s -> +22.5 m DESCENT, -30% slope
            speed = 5.0
            repeat(15) {
                alt -= 1.5
                movingDevice.calculateMetrics()
            }
            assertEquals(22.5, (movingDevice.descentSensor.value as Number).toDouble(), 0.01)
            assertEquals(-5400, (movingDevice.verticalSpeedSensor.value as Number).toInt())
            val steepSlope = (movingDevice.slopeSensor.value as Number).toInt()
            assertTrue("Expected steep negative slope <= -20%, was $steepSlope%", steepSlope <= -20)

            // 3. Slow moving stair/trail climb at 0.8 m/s (>= minSpeed 0.5 m/s) climbing +0.3 m/s for 15s -> +4.5 m ASCENT, 1080 m/h VAM
            val ascentBeforeStair = (movingDevice.ascentSensor.value as Number).toDouble()
            speed = 0.8
            repeat(15) {
                alt += 0.3
                movingDevice.calculateMetrics()
            }
            assertEquals(4.5, (movingDevice.ascentSensor.value as Number).toDouble() - ascentBeforeStair, 0.01)
            assertEquals(1080, (movingDevice.verticalSpeedSensor.value as Number).toInt())
        } finally {
            movingDevice.shutDown()
            unmockkAll()
        }

        // 4. Slow indoor stair ascent at 0.2 m/s (< minSpeed 0.5 m/s) climbing +0.3 m/s for 21s (+6.3 m) -> booked via 2.0 m hysteresis & 1080 m/h VAM
        var stairAlt = 400.0
        val stairDevice = createStandardDevice(altProvider = { stairAlt }, speedProvider = { 0.2 })
        try {
            stairDevice.calculateMetrics()
            repeat(21) {
                stairAlt += 0.3
                stairDevice.calculateMetrics()
            }
            assertEquals(6.3, (stairDevice.ascentSensor.value as Number).toDouble(), 0.01)
            assertEquals(1080, (stairDevice.verticalSpeedSensor.value as Number).toInt())
        } finally {
            stairDevice.shutDown()
        }
    }

    /**
     * TST-FIL-102.1: Verifies 21 s filtered altitude + 2.5 m peak-tracking hysteresis tracks rolling
     * 1-4 minute hills (~385 m, Schönbuch Runde #5 profile) within +-15% of ground truth while
     * suppressing 30-min flat baro jitter and post-climb stationary pocket-pressure squeezes.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-102.1")
    @Test
    fun testRollingTerrain1To4MinHills_shortWindowHysteresisWithin15PctAndSuppressesJitter_tstFil102_1() {
        val hills = listOf(
            60 to 20.0, 90 to 28.0, 120 to 35.0, 180 to 45.0, 240 to 55.0,
            75 to 22.0, 105 to 30.0, 150 to 40.0, 60 to 18.0, 120 to 32.0,
            90 to 25.0, 180 to 35.0
        ) // Ground truth total = 385.0 m up / 385.0 m down
        val groundTruth = hills.sumOf { it.second }
        assertEquals(385.0, groundTruth, 1e-6)

        // 1. Smooth rolling hills + realistic barometric noise (+-0.25 m) through real 21 s TimedMovingAverageFilter
        run {
            val rng = java.util.Random(42L)
            val trace = mutableListOf(400.0)
            for ((dur, gain) in hills) {
                val base = trace.last()
                for (t in 1..dur) {
                    trace.add(base + gain * 0.5 * (1.0 - kotlin.math.cos(Math.PI * t / dur)))
                }
                val peak = trace.last()
                for (t in 1..dur) {
                    trace.add(peak - gain * 0.5 * (1.0 - kotlin.math.cos(Math.PI * t / dur)))
                }
                repeat(20) { trace.add(trace.last()) }
            }
            val noisyTrace = trace.map { it + rng.nextGaussian() * 0.25 }

            var clockMs = 1_000L
            val alt21 = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 21L) { clockMs }
            val unusedSuper = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 300L) { clockMs }
            var rawAlt = noisyTrace.first()
            val device = createFilterBackedDevice(alt21, unusedSuper, { rawAlt }, { 7.0 })
            try {
                for ((idx, sample) in noisyTrace.withIndex()) {
                    clockMs = (idx + 1) * 1_000L
                    rawAlt = sample
                    alt21.newValue(sample)
                    device.calculateMetrics()
                }
                val asc = (device.ascentSensor.value as Number).toDouble()
                val desc = (device.descentSensor.value as Number).toDouble()
                val minAllowed = groundTruth * 0.85
                val maxAllowed = groundTruth * 1.15
                assertTrue("Smooth rolling ASCENT ($asc m) must be within +-15% of $groundTruth m", asc in minAllowed..maxAllowed)
                assertTrue("Smooth rolling DESCENT ($desc m) must be within +-15% of $groundTruth m", desc in minAllowed..maxAllowed)
                assertTrue("Closed-loop |ASC - DESC| must stay <= 5.0 m (was ${kotlin.math.abs(asc - desc)})", kotlin.math.abs(asc - desc) <= 5.0)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }

        // 2. Worst-case sharp triangular 1-4 minute hills totaling 385 m
        run {
            val triTrace = mutableListOf(400.0)
            for ((dur, gain) in hills) {
                val base = triTrace.last()
                for (t in 1..dur) triTrace.add(base + gain * t / dur)
                val peak = triTrace.last()
                for (t in 1..dur) triTrace.add(peak - gain * t / dur)
            }
            var clockMs = 1_000L
            val alt21 = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 21L) { clockMs }
            val unusedSuper = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 300L) { clockMs }
            var rawAlt = triTrace.first()
            val device = createFilterBackedDevice(alt21, unusedSuper, { rawAlt }, { 7.0 })
            try {
                for ((idx, sample) in triTrace.withIndex()) {
                    clockMs = (idx + 1) * 1_000L
                    rawAlt = sample
                    alt21.newValue(sample)
                    device.calculateMetrics()
                }
                val asc = (device.ascentSensor.value as Number).toDouble()
                val desc = (device.descentSensor.value as Number).toDouble()
                assertTrue("Triangular rolling ASCENT ($asc m) must be within +-15% of $groundTruth m", asc in (groundTruth * 0.85)..(groundTruth * 1.15))
                assertTrue("Triangular rolling DESCENT ($desc m) must be within +-15% of $groundTruth m", desc in (groundTruth * 0.85)..(groundTruth * 1.15))
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }

        // 3. 30-min flat road barometric jitter (+-0.4 m) must accumulate <= 1.0 m phantom climb
        run {
            val rng = java.util.Random(42L)
            var clockMs = 1_000L
            val alt21 = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 21L) { clockMs }
            val unusedSuper = TimedMovingAverageFilter(null, SensorType.ALTITUDE, 300L) { clockMs }
            var rawAlt = 400.0
            val device = createFilterBackedDevice(alt21, unusedSuper, { rawAlt }, { 7.0 })
            try {
                for (sec in 1..1800) {
                    clockMs = sec * 1_000L
                    rawAlt = 400.0 + rng.nextGaussian() * 0.4
                    alt21.newValue(rawAlt)
                    device.calculateMetrics()
                }
                assertTrue("30-min flat baro ASCENT must stay <= 1.0 m", (device.ascentSensor.value as Number).toDouble() <= 1.0)
                assertTrue("30-min flat baro DESCENT must stay <= 1.0 m", (device.descentSensor.value as Number).toDouble() <= 1.0)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }

        // 4. Post-climb moving -> stationary stop + 2-tick corroborated +18 m pocket squeeze -> 0.0 m phantom gain
        run {
            var alt = 400.0
            var speed = 5.0
            val device = createStandardDevice(altProvider = { alt }, speedProvider = { speed })
            try {
                device.calculateMetrics()
                repeat(20) {
                    alt += 0.5
                    device.calculateMetrics()
                }
                assertEquals(10.0, (device.ascentSensor.value as Number).toDouble(), 0.01)

                // Athlete stops at traffic light and squeezes phone (+18 m held for 2 ticks)
                speed = 0.0
                for (sample in listOf(428.0, 428.0, 410.0, 410.0)) {
                    alt = sample
                    device.calculateMetrics()
                }
                assertEquals("Post-climb stop pocket squeeze must add 0.0 m phantom ascent", 10.0, (device.ascentSensor.value as Number).toDouble(), 0.01)
                assertEquals("Post-climb stop pocket squeeze must add 0.0 m phantom descent", 0.0, (device.descentSensor.value as Number).toDouble(), 0.01)
            } finally {
                device.shutDown()
                unmockkAll()
            }
        }
    }

    /**
     * TST-FIL-102.2 (VerticalSpeedAndSlopeDevice): Verifies fast descents (-3200 to -7200 m/h) pass
     * unclipped under asymmetric [-8000, +3000] m/h bounds while GPS multipath step glitches remain clamped.
     */
    @Suppress("DEPRECATION")
    @Tst("TST-FIL-102.2")
    @Test
    fun testFastDescentVamUnclippedToMinus8000AndMultipathGlitchClamped_tstFil102_2() {
        for (targetVam in listOf(-3200, -4500, -6000, -7200)) {
            val history = DoubleArray(windowSize)
            val mps = targetVam / 3600.0
            for (i in 0 until windowSize) {
                history[i] = 800.0 + i * mps
            }
            val actualVam = VerticalSpeedAndSlopeDevice.calculateVam(history, windowSize, 0, 13.5, 0.5, 5.0)
            assertEquals("Fast descent $targetVam m/h must not clip at -3000 m/h", targetVam, actualVam)
        }

        // Live 1-Hz calculateMetrics() at 45 km/h (12.5 m/s) on -10% grade (-1.25 m/s = -4500 m/h)
        var alt = 600.0
        val device = createStandardDevice(altProvider = { alt }, speedProvider = { 12.5 })
        try {
            device.calculateMetrics()
            repeat(15) {
                alt -= 1.25
                device.calculateMetrics()
            }
            val liveVam = (device.verticalSpeedSensor.value as Number).toInt()
            assertEquals("Live -10% @ 45 km/h descent must emit -4500 m/h unclipped", -4500, liveVam)
        } finally {
            device.shutDown()
            unmockkAll()
        }

        // Multipath glitches (+-20 m/s = +-72,000 m/h) remain strictly bounded to [-8000, +3000] m/h
        val upGlitch = DoubleArray(windowSize) { i -> 100.0 + i * 20.0 }
        val downGlitch = DoubleArray(windowSize) { i -> 500.0 - i * 20.0 }
        assertEquals(3000, VerticalSpeedAndSlopeDevice.calculateVam(upGlitch, windowSize, 0, 12.5, 0.5, 5.0))
        assertEquals(-8000, VerticalSpeedAndSlopeDevice.calculateVam(downGlitch, windowSize, 0, 12.5, 0.5, 5.0))
    }

    @Suppress("DEPRECATION")
    private fun createStandardDevice(
        altProvider: () -> Double,
        speedProvider: () -> Double
    ): VerticalSpeedAndSlopeDevice {
        val mockFilterManager = mockBaseFilterManager()
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when (fd.sensorType) {
                SensorType.ALTITUDE -> {
                    val v = altProvider()
                    FilteredSensorData(SensorType.ALTITUDE, v, "$v m", null, FilterType.MOVING_AVERAGE_TIME, fd.filterConstant)
                }
                SensorType.SPEED_mps -> {
                    val s = speedProvider()
                    FilteredSensorData(SensorType.SPEED_mps, s, "$s m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                }
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        return buildDeviceWithBaroSensor(altProvider)
    }

    @Suppress("DEPRECATION")
    private fun createFilterBackedDevice(
        altFilter: TimedMovingAverageFilter,
        altSuperFilter: TimedMovingAverageFilter,
        rawAltProvider: () -> Double,
        speedProvider: () -> Double
    ): VerticalSpeedAndSlopeDevice {
        val mockFilterManager = mockBaseFilterManager()
        every { mockFilterManager.getFilteredSensorData(any()) } answers {
            val fd = firstArg<FilterData>()
            when {
                fd.sensorType == SensorType.ALTITUDE && fd.filterConstant == 21.0 -> altFilter.filteredSensorData
                fd.sensorType == SensorType.ALTITUDE -> altSuperFilter.filteredSensorData
                fd.sensorType == SensorType.SPEED_mps -> {
                    val s = speedProvider()
                    FilteredSensorData(SensorType.SPEED_mps, s, "$s m/s", null, FilterType.MOVING_AVERAGE_TIME, 21.0)
                }
                else -> FilteredSensorData(SensorType.ACCURACY, 5.0, "5 m", null, FilterType.INSTANTANEOUS, 1.0)
            }
        }
        return buildDeviceWithBaroSensor(rawAltProvider)
    }

    private fun mockBaseFilterManager(): FilterManager {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        val mockFilterManager = mockk<FilterManager>(relaxed = true)
        BANALService.setFilterManager(mockFilterManager)
        return mockFilterManager
    }

    @Suppress("DEPRECATION")
    private fun buildDeviceWithBaroSensor(rawAltProvider: () -> Double): VerticalSpeedAndSlopeDevice {
        val mockContext = mockk<Context>(relaxed = true)
        val mockSensorManager = mockk<MySensorManager>(relaxed = true)
        val baroDevice = mockk<MyDevice>(relaxed = true)
        every { baroDevice.deviceType } returns DeviceType.ALTITUDE_FROM_PRESSURE
        val altSensor = mockk<MySensor<Number>>(relaxed = true)
        every { altSensor.device } returns baroDevice
        every { altSensor.value } answers { rawAltProvider() }
        every { mockSensorManager.getSensor(SensorType.ALTITUDE) } returns altSensor
        return VerticalSpeedAndSlopeDevice(mockContext, mockSensorManager, false)
    }
}
