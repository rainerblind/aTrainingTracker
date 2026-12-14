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

package com.atrainingtracker.banalservice.odometry

import android.app.Application
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.ant_plus.ANTRunSpeedDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERunSpeedDevice
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Pure-math and hardware-driver tests for [FootPodCalibrator], [ANTRunSpeedDevice], and
 * [BTLERunSpeedDevice] (`REQ-SEN-044.1`, `TST-SEN-044.1`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FootPodCalibratorTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
    }

    @After
    fun tearDown() {
        DevicesDatabaseManager.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
    }

    private fun runStraightFlatSimulation(
        calibrator: FootPodCalibrator,
        trueFactor: Double,
        durationSeconds: Int = 360,
        speedMps: Double = 3.5,
        cadenceSpm: Double? = 172.0,
        accuracyM: Double = 4.0,
        slopeRatio: Double = 0.0,
        yawRateRadPerSec: Double? = 0.0,
        bearingDeg: Double? = 0.0,
        startLat: Double = 48.0,
        startLon: Double = 11.0,
        startMonoMs: Long = 10_000L,
        startPodRawM: Double = 0.0
    ): Pair<Long, Double> {
        val metersPerDegLat = 111_132.0
        var lat = startLat
        var altM = 500.0
        var rawPodM = startPodRawM
        var tMs = startMonoMs

        for (sec in 0..durationSeconds) {
            calibrator.processTelemetry(
                lat = lat,
                lon = startLon,
                elevationMeters = altM,
                rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = accuracyM,
                speedMps = speedMps,
                cadenceSpm = cadenceSpm,
                yawRateRadPerSec = yawRateRadPerSec,
                bearingDeg = bearingDeg,
                timestampMs = tMs
            )
            lat += speedMps / metersPerDegLat
            altM += speedMps * slopeRatio
            rawPodM += speedMps / trueFactor
            tMs += 1_000L
        }
        return tMs to rawPodM
    }

    @Test
    @Tst("TST-SEN-044.1")
    fun straightFlatRun_convergesWithinHalfPercent_forOverAndUnderReportingPods() {
        // Pod under-reports raw distance (true factor = 1.045)
        val calHigh = FootPodCalibrator(initialFactor = 1.0)
        runStraightFlatSimulation(calHigh, trueFactor = 1.045, durationSeconds = 480)
        assertTrue("Calibrator must converge after straight flat run", calHigh.isConverged)
        assertTrue("Should trigger online persistence delta >= 0.005", calHigh.shouldPersistOnlineUpdate())
        assertEquals(1.045, calHigh.calibrationFactor, 0.005)
        assertTrue("Variance must drop below convergence threshold", calHigh.variance < FootPodCalibrator.MAX_CONVERGENCE_VARIANCE)

        // Pod over-reports raw distance (true factor = 0.955)
        val calLow = FootPodCalibrator(initialFactor = 1.0)
        runStraightFlatSimulation(calLow, trueFactor = 0.955, durationSeconds = 480)
        assertTrue(calLow.isConverged)
        assertEquals(0.955, calLow.calibrationFactor, 0.005)
    }

    @Test
    @Tst("TST-SEN-044.1")
    fun kinematicAndGnssGates_rejectSlowWalkLowCadenceSteepSlopeSharpTurnsAndPoorAccuracy() {
        // 1. Slow speed (< 1.5 m/s)
        val calSlow = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calSlow, trueFactor = 1.08, speedMps = 1.1, durationSeconds = 200)
        assertEquals(0, calSlow.updateCount)
        assertEquals(1.0, calSlow.calibrationFactor, 1e-6)

        // 2. Low cadence (< 65 spm)
        val calLowCad = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calLowCad, trueFactor = 1.08, cadenceSpm = 52.0, durationSeconds = 200)
        assertEquals(0, calLowCad.updateCount)

        // 3. Steep slope (|slope| > 3.5%)
        val calSteep = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calSteep, trueFactor = 1.08, slopeRatio = 0.06, durationSeconds = 200)
        assertEquals(0, calSteep.updateCount)

        // 4. Sharp turn via yawRate (>= 4 deg/s = 0.07 rad/s)
        val calTurn = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calTurn, trueFactor = 1.08, yawRateRadPerSec = 0.15, durationSeconds = 200)
        assertEquals(0, calTurn.updateCount)

        // 5. Poor GNSS accuracy (> 15 m)
        val calBadAcc = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calBadAcc, trueFactor = 1.08, accuracyM = 25.0, durationSeconds = 200)
        assertEquals(0, calBadAcc.updateCount)

        // 6. Absent cadence (null) is still accepted on valid running speed
        val calNoCad = FootPodCalibrator(1.0)
        runStraightFlatSimulation(calNoCad, trueFactor = 1.04, cadenceSpm = null, durationSeconds = 240)
        assertTrue(calNoCad.updateCount > 0)
        assertEquals(1.04, calNoCad.calibrationFactor, 0.008)
    }

    @Test
    @Tst("TST-SEN-044.1")
    fun outlierRejectionBoundsClampingAndPauseBreak_preserveLearnedState() {
        val cal = FootPodCalibrator(1.0)
        // Out-of-bounds initial factor clamps to [0.75, 1.30]
        assertEquals(FootPodCalibrator.MIN_CALIBRATION_FACTOR, FootPodCalibrator(0.5).calibrationFactor, 1e-9)
        assertEquals(FootPodCalibrator.MAX_CALIBRATION_FACTOR, FootPodCalibrator(1.8).calibrationFactor, 1e-9)

        // Run valid first segment then break for pause
        val (tAfter, rawAfter) = runStraightFlatSimulation(cal, trueFactor = 1.05, durationSeconds = 120)
        val updatesBeforePause = cal.updateCount
        assertTrue(updatesBeforePause > 0)
        val factorBeforePause = cal.calibrationFactor

        cal.breakSegment()
        // Outlier segment with 2.0x ratio (outside [0.65, 1.45]) must be rejected
        runStraightFlatSimulation(
            cal,
            trueFactor = 2.0,
            durationSeconds = 60,
            startLat = 48.02,
            startMonoMs = tAfter + 60_000L,
            startPodRawM = rawAfter + 500.0
        )
        assertEquals("Outlier ratio 2.0 must not alter filter", updatesBeforePause, cal.updateCount)
        assertEquals(factorBeforePause, cal.calibrationFactor, 1e-9)
    }

    @Test
    @Tst("TST-SEN-044.1")
    fun antRunSpeedDevice_nullPacketNoOpIncrementalFactorChangeAndReconnectReanchor() {
        val db = DevicesDatabaseManager.getInstance(context)
        val deviceId = db.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Stryd ANT+", 4242, true, "Stryd", 90)
        db.setCalibrationFactor(deviceId, 1.0)

        val sensorManager = MySensorManager(context)
        val dev = ANTRunSpeedDevice(context, sensorManager, deviceId, 4242)
        try {
            // Seed anchor at 100.0 m raw, then advance +50.0 m -> calibrated 50.0 m
            dev.onDistanceMeasurementForTesting(BigDecimal("100.0"))
            dev.onDistanceMeasurementForTesting(BigDecimal("150.0"))
            assertEquals(50.0, dev.getRawCumulativeDistanceMeters(), 1e-6)
            assertEquals(50.0, dev.getCalibratedCumulativeDistanceForTesting(), 1e-6)

            // Null packet must be a strict no-op (fixes historical accumulate(0.0) phantom jump!)
            dev.onDistanceMeasurementForTesting(null)
            assertEquals(50.0, dev.getRawCumulativeDistanceMeters(), 1e-6)
            assertEquals(50.0, dev.getCalibratedCumulativeDistanceForTesting(), 1e-6)

            // Live calibration factor update to 1.10 must ONLY scale subsequent deltas (no retroactive jump!)
            val intent = Intent(BANALService.CALIBRATION_FACTOR_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, deviceId)
                putExtra(BANALService.CALIBRATION_FACTOR, 1.10)
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(1.10, dev.calibrationFactor, 1e-6)

            dev.onDistanceMeasurementForTesting(BigDecimal("200.0")) // +50 raw * 1.10 = +55 calibrated
            assertEquals(100.0, dev.getRawCumulativeDistanceMeters(), 1e-6)
            assertEquals(105.0, dev.getCalibratedCumulativeDistanceForTesting(), 1e-6)

            // Hardware counter reset (negative delta) re-anchors cleanly without jump
            dev.onDistanceMeasurementForTesting(BigDecimal("5.0"))
            assertEquals(100.0, dev.getRawCumulativeDistanceMeters(), 1e-6)
            dev.onDistanceMeasurementForTesting(BigDecimal("15.0")) // +10 raw * 1.10 = +11 calibrated
            assertEquals(110.0, dev.getRawCumulativeDistanceMeters(), 1e-6)
            assertEquals(116.0, dev.getCalibratedCumulativeDistanceForTesting(), 1e-6)
        } finally {
            dev.shutDown()
        }
    }

    @Test
    @Tst("TST-SEN-044.1")
    fun btleRunSpeedDevice_uint32WrapIncrementalDeltaAndRawDistanceProvider() {
        val db = DevicesDatabaseManager.getInstance(context)
        val deviceId = db.insertNewBluetoothDeviceIntoDB(DeviceType.RUN_SPEED, "AA:BB:CC:DD:EE:99", "Stryd BLE", "Stryd", 90, true)
        db.setCalibrationFactor(deviceId, 1.0)

        val sensorManager = MySensorManager(context)
        val dev = BTLERunSpeedDevice(context, sensorManager, deviceId, "AA:BB:CC:DD:EE:99")
        val mockGatt = mockk<BluetoothGatt>(relaxed = true)

        fun buildRscCharacteristic(speedRaw: Int, cadence: Int, totalDistTicks: Long): BluetoothGattCharacteristic {
            val c = mockk<BluetoothGattCharacteristic>(relaxed = true)
            // Flags bit 1 (0x02) = Total Distance Present; length >= 8
            val bytes = ByteArray(8)
            bytes[0] = 0x02
            every { c.value } returns bytes
            every { c.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0) } returns 0x02
            every { c.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 1) } returns speedRaw
            every { c.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 3) } returns cadence
            every { c.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, 4) } returns totalDistTicks.toInt()
            return c
        }

        try {
            // Seed near UINT32 max (0xFFFFFFFA = 4294967290)
            dev.onMeasurementCharacteristicUpdateForTesting(mockGatt, buildRscCharacteristic(768, 170, 0xFFFFFFFAL))
            assertEquals(0.0, dev.getRawCumulativeDistanceMeters(), 1e-6)

            // Wrap past 2^32 to 0x00000064 (delta = 6 + 100 = 106 ticks = 10.6 m)
            dev.onMeasurementCharacteristicUpdateForTesting(mockGatt, buildRscCharacteristic(768, 170, 0x00000064L))
            assertEquals(10.6, dev.getRawCumulativeDistanceMeters(), 1e-5)

            // Change calibration factor mid-run to 1.05 and advance +100 ticks (10.0 m raw -> 10.5 m calibrated)
            val intent = Intent(BANALService.CALIBRATION_FACTOR_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, deviceId)
                putExtra(BANALService.CALIBRATION_FACTOR, 1.05)
                setPackage(context.packageName)
            }
            context.sendBroadcast(intent)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            dev.onMeasurementCharacteristicUpdateForTesting(mockGatt, buildRscCharacteristic(768, 170, 0x000000C8L))
            assertEquals(20.6, dev.getRawCumulativeDistanceMeters(), 1e-5)
            assertTrue(abs(dev.getDistanceForTesting() - (10.6 + 10.5)) < 1e-4)
        } finally {
            dev.shutDown()
        }
    }
}
