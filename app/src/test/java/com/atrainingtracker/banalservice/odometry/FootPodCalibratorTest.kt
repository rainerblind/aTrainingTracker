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

    @Test
    @Tst("TST-SEN-047.1")
    fun windowedBearingCourseRate_absorbsGnssJitterAcrossWrapBoundaries_andRejectsTurnsAndUTurns() {
        val metersPerDegLat = 111_132.0

        // 1. Straight run crossing +/-180 deg with single-sample GNSS heading jitter (+/-6..10 deg) -> converges!
        val calPm180 = FootPodCalibrator(initialFactor = 1.0)
        var lat = 48.0
        var rawPodM = 0.0
        for (sec in 0..480) {
            val baseBearing = if (sec % 2 == 0) 179.0 else -179.0
            val jitter = when {
                sec > 10 && sec % 15 == 0 -> 9.0
                sec > 10 && sec % 15 == 7 -> -8.0
                else -> 0.0
            }
            var noisyBearing = baseBearing + jitter
            if (noisyBearing > 180.0) noisyBearing -= 360.0
            if (noisyBearing < -180.0) noisyBearing += 360.0
            calPm180.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = noisyBearing, timestampMs = 10_000L + sec * 1_000L
            )
            lat -= 3.5 / metersPerDegLat
            rawPodM += 3.5 / 1.040
        }
        assertTrue("Straight run crossing +/-180 deg with GNSS jitter must converge", calPm180.isConverged)
        assertEquals(1.040, calPm180.calibrationFactor, 0.005)
        assertEquals("Single-sample +/-8..9 deg jitter over 3s window must not reject yaw", 0, calPm180.getDiagnosticsSnapshot().rejectedYaw)

        // 2. Straight run crossing 0/360 deg boundary with GNSS jitter (+/-7..10 deg) -> converges!
        val cal360 = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0
        rawPodM = 0.0
        for (sec in 0..480) {
            val baseBearing = if (sec % 2 == 0) 359.0 else 1.0
            val jitter = if (sec > 10 && sec % 14 == 0) 9.5 else 0.0
            val noisyBearing = (baseBearing + jitter + 360.0) % 360.0
            cal360.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = noisyBearing, timestampMs = 10_000L + sec * 1_000L
            )
            lat += 3.5 / metersPerDegLat
            rawPodM += 3.5 / 0.960
        }
        assertTrue("Straight run crossing 0/360 deg with GNSS jitter must converge", cal360.isConverged)
        assertEquals(0.960, cal360.calibrationFactor, 0.005)

        // 3. Sustained 5 deg/s curve (yawRateRadPerSec = null) -> 0 updates
        val calCurve = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0; rawPodM = 0.0
        for (sec in 0..200) {
            val b = (sec * 5.0) % 360.0
            calCurve.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = b, timestampMs = 10_000L + sec * 1_000L
            )
            lat += 3.5 / metersPerDegLat
            rawPodM += 3.5 / 1.08
        }
        assertEquals("Sustained 5 deg/s curve must yield 0 updates", 0, calCurve.updateCount)
        assertTrue(calCurve.getDiagnosticsSnapshot().rejectedYaw > 0)

        // 4. Fast 360-deg loop in 3 seconds (120 deg/s -> naive wrapped diff would alias 0->360 to 0!) -> 0 updates
        val calFastUTurn = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0; rawPodM = 0.0
        for (sec in 0..180) {
            val b = (sec * 120.0) % 360.0
            calFastUTurn.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = b, timestampMs = 10_000L + sec * 1_000L
            )
            lat += 3.5 / metersPerDegLat
            rawPodM += 3.5 / 1.08
        }
        assertEquals("Fast 120 deg/s U-turns must never alias to 0 deg/s", 0, calFastUTurn.updateCount)
        assertTrue(calFastUTurn.getDiagnosticsSnapshot().rejectedYaw > 0)

        // 5. Explicit rigid-mount yawRateRadPerSec still takes precedence over straight bearingDeg
        val calRigid = FootPodCalibrator(initialFactor = 1.0)
        runStraightFlatSimulation(calRigid, trueFactor = 1.08, yawRateRadPerSec = 0.15, bearingDeg = 0.0, durationSeconds = 120)
        assertEquals(0, calRigid.updateCount)
        assertTrue(calRigid.getDiagnosticsSnapshot().rejectedYaw > 0)
    }

    @Test
    @Tst("TST-SEN-047.1")
    fun guardrails_stationaryDeltaPodZeroTurn_highRateRingOverflow_modeSwitch_andDiagnosticsLifecycle() {
        val metersPerDegLat = 111_132.0

        // Guardrail 1: Multi-second deltaPod == 0.0 stop + 180 deg turn followed by straight resumption
        val calStop = FootPodCalibrator(initialFactor = 1.0)
        var lat = 48.0
        var rawPodM = 0.0
        var tMs = 10_000L
        // Run straight North for 10s (~35 m, < 45 m pending segment)
        for (sec in 0..10) {
            if (sec > 0) {
                lat += 3.5 / metersPerDegLat
                rawPodM += 3.5 / 1.05
            }
            calStop.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = 0.0, timestampMs = tMs
            )
            tMs += 1_000L
        }
        // Stop for 15s (deltaPod == 0.0, speed == 0.0) while turning 180 deg to South
        for (sec in 0 until 15) {
            calStop.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 0.0, cadenceSpm = 0.0,
                yawRateRadPerSec = null, bearingDeg = (sec * 12.0), timestampMs = tMs
            )
            tMs += 1_000L
        }
        // Immediately resume running straight South (bearing = 180 deg) with true factor 1.05
        val yawRejBeforeResume = calStop.getDiagnosticsSnapshot().rejectedYaw
        for (sec in 0..480) {
            lat -= 3.5 / metersPerDegLat
            rawPodM += 3.5 / 1.05
            calStop.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = 180.0, timestampMs = tMs
            )
            tMs += 1_000L
        }
        assertTrue("Resumption after stationary deltaPod==0 stop + 180 deg turn must converge", calStop.isConverged)
        assertEquals(1.05, calStop.calibrationFactor, 0.005)
        assertEquals(
            "Pre-stop bearing history must be cleared so resumption has zero yaw rejections",
            yawRejBeforeResume,
            calStop.getDiagnosticsSnapshot().rejectedYaw
        )

        // Guardrail 1b: Delayed pod packet (deltaPod == 0.0 while moving >= 1.5 m/s, dist2d < 1.0 m) preserves prevBearingDeg
        val calDelayed = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0; rawPodM = 0.0; tMs = 10_000L
        for (sec in 0..480) {
            val isDelayedPod = sec in setOf(5, 25, 45)
            if (sec > 0 && !isDelayedPod) {
                lat += 3.5 / metersPerDegLat
                rawPodM += 3.5 / 1.04
            }
            calDelayed.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 4.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = null, bearingDeg = if (isDelayedPod) 90.0 else 0.0, timestampMs = tMs
            )
            tMs += 1_000L
        }
        assertTrue("Delayed pod packet with dist2d < 1.0m must not corrupt prevBearingDeg", calDelayed.isConverged)
        assertEquals(1.04, calDelayed.calibrationFactor, 0.005)

        // Guardrail 2: 10 Hz GNSS ring overflow (> 16 slots) + mode switch (yawRate != null -> null)
        val calHighRate = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0; rawPodM = 0.0; tMs = 50_000L
        for (tick in 0..3_000) { // 300 seconds at 10 Hz (dt = 100 ms)
            if (tick > 0) {
                lat += 0.35 / metersPerDegLat
                rawPodM += 0.35 / 1.035
            }
            // First 400 ticks use explicit yawRate = 0.0 (BIKE_HANDLEBAR), then switch to null (RUN_WAIST_HIP)
            val explicitYaw = if (tick < 400) 0.0 else null
            calHighRate.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = 3.5, cadenceSpm = 172.0,
                yawRateRadPerSec = explicitYaw, bearingDeg = 0.0, timestampMs = tMs
            )
            tMs += 100L
        }
        assertTrue("10 Hz ring wrap and mode switch must converge cleanly", calHighRate.isConverged)
        assertEquals(1.035, calHighRate.calibrationFactor, 0.005)
        assertEquals(0, calHighRate.getDiagnosticsSnapshot().rejectedYaw)

        // Guardrail 3: DiagnosticsSnapshot preserves rejection counters across breakSegment() and clears in reset()
        val calDiag = FootPodCalibrator(initialFactor = 1.0)
        calDiag.processStep(5.0, 5.0, 25.0, 1.0, 50.0, 0.08, 0.20)
        val snapBeforeBreak = calDiag.getDiagnosticsSnapshot()
        assertEquals(1, snapBeforeBreak.rejectedAccuracy)
        assertEquals(1, snapBeforeBreak.rejectedSpeedCadence)
        assertEquals(1, snapBeforeBreak.rejectedSlope)
        assertEquals(1, snapBeforeBreak.rejectedYaw)

        calDiag.breakSegment()
        val snapAfterBreak = calDiag.getDiagnosticsSnapshot()
        assertEquals("breakSegment() must preserve rejection counters", snapBeforeBreak, snapAfterBreak)

        calDiag.reset()
        val snapAfterReset = calDiag.getDiagnosticsSnapshot()
        assertEquals(0, snapAfterReset.rejectedAccuracy)
        assertEquals(0, snapAfterReset.rejectedSpeedCadence)
        assertEquals(0, snapAfterReset.rejectedSlope)
        assertEquals(0, snapAfterReset.rejectedYaw)
        assertEquals(0, snapAfterReset.rejectedOutlier)
    }

    @Test
    @Tst("TST-SEN-044.1", "TST-SEN-047.1")
    fun gentleCurvesAndFastStrideBursts_rejectedByStraightnessHeadingSpanAndSteadySpeedGates_tstSen044_1() {
        val metersPerDegLat = 111_132.0
        val metersPerDegLon = 111_132.0 * kotlin.math.cos(Math.toRadians(48.0))

        // 1. Sustained gentle 3.5 deg/s circular curve at 2.2 m/s (~72 deg bend over 45 m, chord/arc ~ 0.94 < 0.985)
        val calGentleCurve = FootPodCalibrator(initialFactor = 1.02)
        var lat = 48.0; var lon = 11.0; var rawPodM = 0.0; var headingDeg = 0.0
        for (sec in 0..240) {
            if (sec > 0) {
                headingDeg = (headingDeg + 3.5) % 360.0
                val rad = Math.toRadians(headingDeg)
                lat += (2.2 * kotlin.math.cos(rad)) / metersPerDegLat
                lon += (2.2 * kotlin.math.sin(rad)) / metersPerDegLon
                rawPodM += 2.2 / 0.95
            }
            calGentleCurve.processTelemetry(
                lat = lat, lon = lon, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = 2.2, cadenceSpm = 166.0,
                yawRateRadPerSec = null, bearingDeg = headingDeg, timestampMs = 10_000L + sec * 1_000L
            )
        }
        assertEquals("Gentle 3.5 deg/s curve (~72 deg / 45 m) must yield 0 updates", 0, calGentleCurve.updateCount)
        assertTrue("Curved window rejection must increment rejectedYaw", calGentleCurve.getDiagnosticsSnapshot().rejectedYaw > 0)
        assertEquals(1.02, calGentleCurve.calibrationFactor, 1e-9)

        // 2. Gentle S-bend (+15 deg then -15 deg => 30 deg heading span > 25 deg despite 0 deg net delta)
        val calSBend = FootPodCalibrator(initialFactor = 1.02)
        lat = 48.0; lon = 11.0; rawPodM = 0.0
        for (sec in 0..240) {
            val phase = sec % 20
            val bDeg = when {
                phase < 10 -> -15.0 + phase * 3.0
                else -> 15.0 - (phase - 10) * 3.0
            }
            if (sec > 0) {
                val rad = Math.toRadians(bDeg)
                lat += (2.2 * kotlin.math.cos(rad)) / metersPerDegLat
                lon += (2.2 * kotlin.math.sin(rad)) / metersPerDegLon
                rawPodM += 2.2 / 0.96
            }
            calSBend.processTelemetry(
                lat = lat, lon = lon, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = 2.2, cadenceSpm = 166.0,
                yawRateRadPerSec = null, bearingDeg = (bDeg + 360.0) % 360.0, timestampMs = 10_000L + sec * 1_000L
            )
        }
        assertEquals("S-bend exceeding 25 deg heading span must yield 0 updates", 0, calSBend.updateCount)
        assertTrue(calSBend.getDiagnosticsSnapshot().rejectedYaw > 0)

        // 3. Fast-stride bursts (2.2 -> 4.0 -> 1.6 m/s with 0.8656 pod over-read) -> rejected by |dv/dt| & settle cooldown
        val calStrides = FootPodCalibrator(initialFactor = 1.02)
        lat = 48.0; rawPodM = 0.0
        for (sec in 0..200) {
            val cycle = sec % 22
            val spd = when {
                cycle < 4 -> 2.2
                cycle in 4..6 -> 2.2 + (cycle - 3) * 0.6 // +0.6 m/s^2 > 0.45
                cycle in 7..14 -> 4.0 // 8 s plateau (32 m after 3 s cooldown = 20 m < 45 m)
                cycle in 15..18 -> 4.0 - (cycle - 14) * 0.6 // -0.6 m/s^2 > 0.45
                else -> 1.6
            }
            if (sec > 0) {
                lat += spd / metersPerDegLat
                rawPodM += spd / 0.8656
            }
            calStrides.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = spd, cadenceSpm = 178.0,
                yawRateRadPerSec = null, bearingDeg = 0.0, timestampMs = 10_000L + sec * 1_000L
            )
        }
        assertEquals("Fast-stride bursts must yield 0 updates", 0, calStrides.updateCount)
        assertTrue(calStrides.getDiagnosticsSnapshot().rejectedSpeedCadence > 0)

        // 4. Smooth sub-threshold speed ramp (2.2 -> 3.8 m/s at 0.20 m/s^2) -> rejected by > 25% speed spread gate
        val calRamp = FootPodCalibrator(initialFactor = 1.02)
        lat = 48.0; rawPodM = 0.0
        for (sec in 0..160) {
            val p = sec % 16
            val spd = if (p <= 8) 2.2 + p * 0.20 else 3.8 - (p - 8) * 0.20
            if (sec > 0) {
                lat += spd / metersPerDegLat
                rawPodM += spd / 0.90
            }
            calRamp.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = spd, cadenceSpm = 170.0,
                yawRateRadPerSec = null, bearingDeg = 0.0, timestampMs = 10_000L + sec * 1_000L
            )
        }
        assertEquals("Smooth speed ramp exceeding 25% spread must yield 0 updates", 0, calRamp.updateCount)
        assertTrue(calRamp.getDiagnosticsSnapshot().rejectedSpeedCadence > 0)

        // 5. Steady straight flat Z2 run (2.2 +/- 0.12 m/s, straightness == 1.0) converges cleanly
        val calSteady = FootPodCalibrator(initialFactor = 1.0)
        lat = 48.0; rawPodM = 0.0
        for (sec in 0..420) {
            val spd = 2.2 + if (sec % 2 == 0) 0.10 else -0.10
            if (sec > 0) {
                lat += spd / metersPerDegLat
                rawPodM += spd / 1.015
            }
            calSteady.processTelemetry(
                lat = lat, lon = 11.0, elevationMeters = 500.0, rawPodCumulativeDistanceMeters = rawPodM,
                gnssAccuracyMeters = 3.0, speedMps = spd, cadenceSpm = 166.0,
                yawRateRadPerSec = null, bearingDeg = 0.0, timestampMs = 10_000L + sec * 1_000L
            )
        }
        assertTrue("Steady straight Z2 run must converge cleanly", calSteady.isConverged)
        assertEquals(1.015, calSteady.calibrationFactor, 0.005)
    }
}
