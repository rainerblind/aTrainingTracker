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

package com.atrainingtracker.banalservice.odometry

import android.content.Context
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class PocketWalkingPdrEstimatorTest {

    private fun feedPocketWalk(
        pdr: PocketWalkingPdrEstimator,
        startMs: Long,
        durationSec: Double,
        strideHz: Double,
        gyroAmpRadS: Double,
        accAmpMps2: Double,
        accStepMs: Long = 20L,
        gyroStepMs: Long = 20L,
        gravY: Double = 0.92,
        mode: PhoneCarriageMode = PhoneCarriageMode.WALKING_TRANSITION,
        worldYawFn: (Double) -> Double = { 0.0 }
    ): Long {
        val gravZ = kotlin.math.sqrt((1.0 - gravY * gravY).coerceAtLeast(0.0))
        val g = PocketWalkingPdrEstimator.GRAVITY_MPS2
        val endMs = startMs + (durationSec * 1_000.0).toLong()
        var nextAcc = startMs
        var nextGyro = startMs
        var lastTs = startMs
        while (nextAcc <= endMs || nextGyro <= endMs) {
            if (nextAcc <= nextGyro) {
                val tSec = (nextAcc - startMs) / 1_000.0
                val stepOsc = accAmpMps2 * sin(2.0 * PI * (2.0 * strideHz) * tSec)
                val ay = gravY * g + gravY * stepOsc
                val az = gravZ * g + gravZ * stepOsc
                pdr.ingestAccelerometer(0.15 * sin(2.0 * PI * strideHz * tSec), ay, az, nextAcc)
                lastTs = nextAcc
                nextAcc += accStepMs
            } else {
                val tSec = (nextGyro - startMs) / 1_000.0
                val wx = gyroAmpRadS * sin(2.0 * PI * strideHz * tSec)
                val wz = 0.25 * gyroAmpRadS * cos(2.0 * PI * strideHz * tSec)
                pdr.ingestGyroAndSmoothYaw(
                    wx, 0.0, wz, worldYawFn(tSec), gyroStepMs / 1_000.0, nextGyro, mode
                )
                lastTs = nextGyro
                nextGyro += gyroStepMs
            }
        }
        return lastTs
    }

    private fun feedStandstill(
        pdr: PocketWalkingPdrEstimator,
        startMs: Long,
        durationSec: Double,
        withGyro: Boolean = true,
        singleFidgetAtSec: Double? = null
    ): Long {
        val g = PocketWalkingPdrEstimator.GRAVITY_MPS2
        val endMs = startMs + (durationSec * 1_000.0).toLong()
        var ts = startMs
        while (ts <= endMs) {
            val tSec = (ts - startMs) / 1_000.0
            val fidget = if (singleFidgetAtSec != null && abs(tSec - singleFidgetAtSec) < 0.06) 1.6 else 0.0
            pdr.ingestAccelerometer(0.04, 0.94 * g + fidget, 0.34 * g, ts)
            if (withGyro) {
                pdr.ingestGyroAndSmoothYaw(
                    0.04 + fidget * 0.5, 0.02, 0.03, 0.01, 0.02, ts, PhoneCarriageMode.WALKING_TRANSITION
                )
            }
            ts += 20L
        }
        return endMs
    }

    @Test
    @Tst("TST-FIL-083.1")
    fun testStrideZuptOutOfPocketMissingGyroCalibrationAndYawSmoothing_tstFil083_1() {
        // 1. Heterogeneous 50 Hz, 100 Hz ACC + 50 Hz GYRO (Pixel 10), and 200 Hz parity on slow stroll & brisk walk
        val rateConfigs = listOf(Pair(20L, 20L), Pair(10L, 20L), Pair(5L, 5L))
        val strollSpeeds = ArrayList<Double>()
        for ((accDt, gyroDt) in rateConfigs) {
            val pdr = PocketWalkingPdrEstimator()
            val endStroll = feedPocketWalk(
                pdr, startMs = 1_000L, durationSec = 8.0, strideHz = 0.67, // ~40 strides/min slow strolling
                gyroAmpRadS = 1.6, accAmpMps2 = 1.8, accStepMs = accDt, gyroStepMs = gyroDt
            )
            assertTrue("Strolling must confirm walking for dt=($accDt,$gyroDt)", pdr.isConfirmedWalking(endStroll))
            assertFalse("Active walking must not be stationary", pdr.isConfirmedStationary(endStroll))
            val prior = pdr.evaluateSpeedPrior(
                endStroll, PhoneCarriageMode.WALKING_TRANSITION, 0.7, isWheelMoving = false, isVehicleDriving = false
            )
            assertTrue("Strolling prior must be active", prior.active && prior.isConfirmedWalking)
            assertTrue("Strolling prior must stay in [0.15, 2.30] (was ${prior.speedMps})", prior.speedMps in 0.15..2.30)
            strollSpeeds.add(prior.speedMps)
        }
        assertTrue(
            "50/100/200 Hz streams must agree within 0.15 m/s (speeds=$strollSpeeds)",
            strollSpeeds.max() - strollSpeeds.min() <= 0.15
        )

        // 2. Brisk walk vs standstill ZUPT rejecting isolated single fidget impulse
        val pdr = PocketWalkingPdrEstimator()
        val endBrisk = feedPocketWalk(
            pdr, startMs = 1_000L, durationSec = 6.0, strideHz = 1.0, // 60 strides/min brisk walk
            gyroAmpRadS = 2.6, accAmpMps2 = 3.2
        )
        assertTrue("Brisk walk must confirm walking", pdr.isConfirmedWalking(endBrisk))
        val briskPrior = pdr.evaluateSpeedPrior(endBrisk, PhoneCarriageMode.WALKING_TRANSITION, 1.3, false, false)
        assertTrue("Brisk walk speed must exceed strolling speed", briskPrior.speedMps > strollSpeeds.first())

        val endStand = feedStandstill(pdr, startMs = endBrisk + 20L, durationSec = 5.0, singleFidgetAtSec = 1.0)
        assertFalse("Standstill + single fidget must not confirm walking", pdr.isConfirmedWalking(endStand))
        assertTrue("Standstill >= 1.5 s must confirm ZUPT stationary", pdr.isConfirmedStationary(endStand))
        val statPrior = pdr.evaluateSpeedPrior(endStand, PhoneCarriageMode.WALKING_TRANSITION, 0.2, false, false)
        assertTrue("Standstill prior must emit 0.0 m/s", statPrior.active && statPrior.isConfirmedStationary && statPrior.speedMps == 0.0)

        // 3. Out-of-pocket (|gravY| < 0.65) suppresses thigh-swing & calibration, recovers after >= 1.5 s back in pocket
        val endOop = feedPocketWalk(
            pdr, startMs = endStand + 20L, durationSec = 4.0, strideHz = 0.85,
            gyroAmpRadS = 2.2, accAmpMps2 = 0.4, gravY = 0.20
        )
        assertTrue("Horizontal hand orientation |gravY|<0.65 must flag out-of-pocket", pdr.isOutOfPocketNow)
        assertFalse("Out-of-pocket hand waving must not confirm gyro pocket walking", pdr.isConfirmedWalking(endOop))
        val endBackInPocket = feedPocketWalk(
            pdr, startMs = endOop + 20L, durationSec = 5.0, strideHz = 0.85,
            gyroAmpRadS = 2.0, accAmpMps2 = 2.4, gravY = 0.94
        )
        assertFalse("Returning to pocket >= 1.5 s must clear out-of-pocket flag", pdr.isOutOfPocketNow)
        assertTrue("In-pocket walking must resume cleanly", pdr.isConfirmedWalking(endBackInPocket))

        // 4. Missing-gyro ACC-only fallback (both standstill ZUPT and rhythmic ACC-only walking)
        val accOnly = PocketWalkingPdrEstimator()
        val endAccStat = feedStandstill(accOnly, startMs = 1_000L, durationSec = 4.0, withGyro = false)
        assertTrue("Missing gyro standstill must confirm ACC-only ZUPT", accOnly.isConfirmedStationary(endAccStat))
        var tsAcc = endAccStat + 20L
        for (i in 0..350) {
            val tSec = i * 0.02
            val ay = 0.95 * PocketWalkingPdrEstimator.GRAVITY_MPS2 + 2.8 * sin(2.0 * PI * 1.8 * tSec)
            accOnly.ingestAccelerometer(0.1, ay, 0.31 * PocketWalkingPdrEstimator.GRAVITY_MPS2, tsAcc)
            tsAcc += 20L
        }
        assertTrue("Missing gyro rhythmic steps must confirm ACC-only walking", accOnly.isConfirmedWalking(tsAcc - 20L))
        val accPrior = accOnly.evaluateSpeedPrior(tsAcc - 20L, PhoneCarriageMode.WALKING_TRANSITION, 1.0, false, false)
        assertTrue("ACC-only prior must be active with higher variance", accPrior.active && accPrior.speedVariance >= 0.35)

        // 5. Online bounded speed calibration: clean chords converge, noisy acc > 10 m rejected, clamped [0.15, 2.30]
        val calPdr = PocketWalkingPdrEstimator()
        var calTs = feedPocketWalk(calPdr, startMs = 1_000L, durationSec = 4.0, strideHz = 0.8, gyroAmpRadS = 1.6, accAmpMps2 = 1.9)
        val lat0 = 48.5200
        val lon0 = 9.0550
        val trueSpeed = 1.45
        for (sec in 0..35) {
            val segStart = calTs + 20L
            calTs = feedPocketWalk(calPdr, segStart, durationSec = 1.0, strideHz = 0.8, gyroAmpRadS = 1.6, accAmpMps2 = 1.9)
            val dLat = (trueSpeed * sec) / 111_111.0
            calPdr.observeCleanGnssChord(
                lat0 + dLat, lon0, accuracyMeters = 4.5, timestampMs = calTs,
                mode = PhoneCarriageMode.WALKING_TRANSITION, isWheelMoving = false, isVehicleDriving = false
            )
        }
        assertTrue("Clean straight chords must lock calibration", calPdr.isCalibrationLocked)
        val gainAfterClean = calPdr.currentPersonalGain
        val offsetAfterClean = calPdr.currentPersonalOffsetMps
        assertTrue("Personal gain must stay bounded [0.65, 1.45]", gainAfterClean in 0.65..1.45)
        assertTrue("Personal offset must stay bounded [-0.20, 0.20]", offsetAfterClean in -0.20..0.20)
        // Noisy acc > 10 m chords must NOT poison calibration
        for (sec in 36..55) {
            calTs = feedPocketWalk(calPdr, calTs + 20L, 1.0, 0.8, 1.6, 1.9)
            calPdr.observeCleanGnssChord(
                lat0 + (0.2 * sec) / 111_111.0, lon0, accuracyMeters = 22.0, timestampMs = calTs,
                mode = PhoneCarriageMode.WALKING_TRANSITION, isWheelMoving = false, isVehicleDriving = false
            )
        }
        assertEquals("Noisy acc > 10 m chords must not alter gain", gainAfterClean, calPdr.currentPersonalGain, 1e-9)
        assertEquals("Noisy acc > 10 m chords must not alter offset", offsetAfterClean, calPdr.currentPersonalOffsetMps, 1e-9)

        // 6. Stride-window yaw smoothing across 50 Hz and 400 Hz: cancels ±2.5 rad/s wobble, preserves 90° turn integral
        for (dtMs in listOf(20L, 5L)) {
            val yawPdr = PocketWalkingPdrEstimator()
            val dtSec = dtMs / 1_000.0
            var integratedAngle = 0.0
            var wobbleSumSq = 0.0
            var wobbleCount = 0
            var tMs = 1_000L
            val totalSteps = (12.0 / dtSec).toInt()
            for (k in 0 until totalSteps) {
                val tSec = k * dtSec
                val wobble = 2.5 * sin(2.0 * PI * (1.0 / 1.35) * tSec)
                // Smooth 90° turn between t=3.0s and t=6.0s (PI/2 over 3 s)
                val trueTurn = if (tSec in 3.0..6.0) (PI / 2.0) / 3.0 else 0.0
                val smoothed = yawPdr.ingestGyroAndSmoothYaw(
                    1.8 * sin(2.0 * PI * 0.74 * tSec), 0.0, 0.0,
                    trueTurn + wobble, dtSec, tMs, PhoneCarriageMode.WALKING_TRANSITION
                )
                if (tSec in 2.0..10.0) integratedAngle += smoothed * dtSec
                if (tSec >= 8.0) { wobbleSumSq += smoothed * smoothed; wobbleCount++ }
                tMs += dtMs
            }
            val wobbleRms = kotlin.math.sqrt(wobbleSumSq / wobbleCount)
            assertTrue("Yaw smoother at dt=${dtMs}ms must attenuate ±2.5 rad/s wobble (rms=$wobbleRms)", wobbleRms < 0.35)
            assertEquals("90° turn integral must be preserved at dt=${dtMs}ms", PI / 2.0, integratedAngle, 0.12)
            // Non-WALKING_TRANSITION mode must bypass yaw smoothing unchanged
            val bypass = yawPdr.ingestGyroAndSmoothYaw(0.1, 0.0, 0.0, 1.234, dtSec, tMs, PhoneCarriageMode.BIKE_HANDLEBAR)
            assertEquals("Non-walking mode must bypass yaw smoother unchanged", 1.234, bypass, 1e-9)
        }

        // 7. Cycling, running, wheel, vehicle driving, >2.5 m/s pre-latch vehicle ramp-up, NaN & pause/reset safety
        assertFalse(calPdr.evaluateSpeedPrior(calTs, PhoneCarriageMode.BIKE_FRONT_POCKET, 1.0, false, false).active)
        assertFalse(calPdr.evaluateSpeedPrior(calTs, PhoneCarriageMode.RUN_WAIST_HIP, 1.0, false, false).active)
        assertFalse(calPdr.evaluateSpeedPrior(calTs, PhoneCarriageMode.WALKING_TRANSITION, 1.0, isWheelMoving = true, false).active)
        assertFalse(calPdr.evaluateSpeedPrior(calTs, PhoneCarriageMode.WALKING_TRANSITION, 1.0, false, isVehicleDriving = true).active)
        assertFalse(
            "Pre-latch vehicle ramp-up (>2.5 m/s) must suppress pocket PDR",
            calPdr.evaluateSpeedPrior(calTs, PhoneCarriageMode.WALKING_TRANSITION, currentSpeedMps = 4.5, false, false).active
        )
        calPdr.ingestAccelerometer(Double.NaN, Double.POSITIVE_INFINITY, 0.0, calTs + 20L)
        val nanYaw = calPdr.ingestGyroAndSmoothYaw(Double.NaN, 0.0, 0.0, Double.NaN, 0.02, calTs + 20L, PhoneCarriageMode.WALKING_TRANSITION)
        assertTrue("NaN gyro input must return finite yaw", nanYaw.isFinite())
        calPdr.onPauseResumed()
        assertFalse("onPauseResumed must clear transient walking state", calPdr.isConfirmedWalking(calTs + 40L))
        assertTrue("onPauseResumed must preserve converged calibration", calPdr.isCalibrationLocked)
        assertEquals(gainAfterClean, calPdr.currentPersonalGain, 1e-9)
        calPdr.reset()
        assertFalse("reset must clear calibration lock", calPdr.isCalibrationLocked)
        assertEquals(1.0, calPdr.currentPersonalGain, 1e-9)
        assertEquals(0.0, calPdr.currentPersonalOffsetMps, 1e-9)
    }

    @Test
    @Tst("TST-FIL-083.1")
    fun testNonThighWalkingWithTrustedGpsDoesNotPinWhileDriftingStandstillStillPins_tstFil083_1() {
        val g = PocketWalkingPdrEstimator.GRAVITY_MPS2

        // 1. Hand / chest-pocket / backpack walking: quiet gyro (hgyro < 0.15 rad/s) + active vertical ACC (~1.5 m/s^2)
        val nonThighPdr = PocketWalkingPdrEstimator()
        var ts = 1_000L
        for (i in 0..300) { // 6 s @ 50 Hz
            val tSec = i * 0.02
            val stepOsc = 2.0 * sin(2.0 * PI * 1.8 * tSec)
            nonThighPdr.ingestAccelerometer(0.1, 0.94 * g + stepOsc, 0.34 * g, ts)
            nonThighPdr.ingestGyroAndSmoothYaw(0.05, 0.03, 0.04, 0.02, 0.02, ts, PhoneCarriageMode.WALKING_TRANSITION)
            ts += 20L
        }
        val endNonThigh = ts - 20L
        assertFalse(
            "Quiet gyro with active vertical walking ACC must NOT confirm standstill ZUPT",
            nonThighPdr.isConfirmedStationary(endNonThigh)
        )
        assertFalse(
            "Non-thigh walking with active ACC must NOT pin even without GPS speed",
            nonThighPdr.isStationaryPinningActive(
                endNonThigh, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false
            )
        )
        assertFalse(
            "Non-thigh walking with trusted GPS 1.2 m/s (acc=5 m) must NOT pin",
            nonThighPdr.isStationaryPinningActive(
                endNonThigh, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false,
                hasGpsSpd = true, gpsSpd = 1.2, gpsAcc = 5.0
            )
        )

        // 2. Smooth gimbal/stroller walk (BOTH gyro and ACC quiet) with trusted GPS 1.2 m/s (acc=5 m) -> MUST NOT pin
        val smoothPdr = PocketWalkingPdrEstimator()
        val endSmooth = feedStandstill(smoothPdr, startMs = 1_000L, durationSec = 4.0, withGyro = true)
        assertTrue("Both gyro and ACC quiet >= 1 s confirms IMU stillness", smoothPdr.isConfirmedStationary(endSmooth))
        assertFalse(
            "Trusted moving GPS (1.2 m/s, acc=5 m) must veto pocket ZUPT pinning",
            smoothPdr.isStationaryPinningActive(
                endSmooth, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false,
                hasGpsSpd = true, gpsSpd = 1.2, gpsAcc = 5.0
            )
        )
        assertFalse(
            "Fresh trusted moving GNSS within recency window must veto 50-Hz outage ZUPT",
            smoothPdr.isStationaryPinningActive(
                endSmooth + 500L, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false,
                lastTrustedMovingGnssMs = endSmooth
            )
        )

        // 3. Drifting raw GPS (acc=22 m, untrusted speed 1.2 m/s) + confirmed pocket standstill -> MUST pin (AC #1)
        assertTrue(
            "Drifting raw GPS (acc=22 m) + confirmed pocket standstill must STILL pin (AC #1)",
            smoothPdr.isStationaryPinningActive(
                endSmooth, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false,
                hasGpsSpd = true, gpsSpd = 1.2, gpsAcc = 22.0
            )
        )
        val afterAlleyWait = feedStandstill(smoothPdr, startMs = endSmooth + 20L, durationSec = 4.0, withGyro = true)
        assertTrue(
            "Stale trusted moving GNSS (>3 s) + confirmed pocket standstill must pin during alley drift",
            smoothPdr.isStationaryPinningActive(
                afterAlleyWait, PhoneCarriageMode.WALKING_TRANSITION, wheelMoving = false, vehicle = false,
                lastTrustedMovingGnssMs = endSmooth
            )
        )
    }

    @Test
    @Tst("TST-FIL-083.4")
    fun testLifecycleZeroAllocationAndGovernanceContracts_tstFil083_4() {
        // 1. Pure-Kotlin zero-Android-dependency & zero-dynamic-collection check via reflection
        val fields = PocketWalkingPdrEstimator::class.java.declaredFields
        for (f in fields) {
            assertFalse(
                "PocketWalkingPdrEstimator must not hold Android framework field ${f.name}: ${f.type.name}",
                f.type.name.startsWith("android.")
            )
            assertFalse(
                "PocketWalkingPdrEstimator must not hold dynamic collection field ${f.name}: ${f.type.name}",
                Collection::class.java.isAssignableFrom(f.type) || Map::class.java.isAssignableFrom(f.type)
            )
        }

        // 2. Quantitative JVM zero-allocation verification over 10,000 warmed-up hot-path IMU samples
        val allocPdr = PocketWalkingPdrEstimator()
        val quat = doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        val g = PocketWalkingPdrEstimator.GRAVITY_MPS2
        var tsHot = 1_000L
        for (i in 0 until 2_000) {
            val tSec = i * 0.02
            allocPdr.ingestAccelerometer(0.1, 0.93 * g + 2.0 * sin(2.0 * PI * 1.6 * tSec), 0.37 * g, tsHot, quat)
            allocPdr.ingestGyroAndSmoothYaw(
                1.8 * cos(2.0 * PI * 0.8 * tSec), 0.0, 0.05, 0.2, 0.02, tsHot,
                PhoneCarriageMode.WALKING_TRANSITION, quat
            )
            tsHot += 20L
        }
        val mfClass = Class.forName("java.lang.management.ManagementFactory")
        val tmxBean = mfClass.getMethod("getThreadMXBean").invoke(null)
        val sunTmxClass = Class.forName("com.sun.management.ThreadMXBean")
        assertTrue("JVM must support ThreadMXBean allocation measurement", sunTmxClass.isInstance(tmxBean))
        val isSupported = sunTmxClass.getMethod("isThreadAllocatedMemorySupported").invoke(tmxBean) as Boolean
        assertTrue("JVM ThreadMXBean must support thread allocated memory", isSupported)
        sunTmxClass.getMethod("setThreadAllocatedMemoryEnabled", Boolean::class.javaPrimitiveType).invoke(tmxBean, true)
        val getAllocBytes = sunTmxClass.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val tid = Thread.currentThread().id
        val beforeBytes = getAllocBytes.invoke(tmxBean, tid) as Long
        for (i in 0 until 5_000) {
            val tSec = i * 0.02
            allocPdr.ingestAccelerometer(0.1, 0.93 * g + 2.0 * sin(2.0 * PI * 1.6 * tSec), 0.37 * g, tsHot, quat)
            allocPdr.ingestGyroAndSmoothYaw(
                1.8 * cos(2.0 * PI * 0.8 * tSec), 0.0, 0.05, 0.2, 0.02, tsHot,
                PhoneCarriageMode.WALKING_TRANSITION, quat
            )
            tsHot += 20L
        }
        val afterBytes = getAllocBytes.invoke(tmxBean, tid) as Long
        // Allow small fixed boxing overhead strictly from reflective invoke(tmxBean, tid) itself (<= 256 bytes);
        // 10,000 hot-path calls would allocate >= 160,000 bytes if even 1 object per call escaped!
        val allocatedBytes = afterBytes - beforeBytes
        assertTrue(
            "Hot-path 10,000 IMU calls must allocate ~0 heap bytes (measured=$allocatedBytes bytes)",
            allocatedBytes <= 256L
        )

        // 3. Repeated onPauseResumed/reset idempotency & throttled outage speed prior gating
        val pdr = PocketWalkingPdrEstimator()
        val endTs = feedPocketWalk(pdr, 1_000L, 5.0, 0.8, 1.8, 2.1)
        val p1 = pdr.evaluateThrottledOutageSpeedPrior(
            endTs, lastFreshMovingGnssMs = endTs - 4_000L, mode = PhoneCarriageMode.WALKING_TRANSITION,
            currentSpeedMps = 0.8, isWheelMoving = false, isVehicleDriving = false
        )
        assertNotNull("Outage > 2 s during active pocket walking must emit throttled prior", p1)
        val p2 = pdr.evaluateThrottledOutageSpeedPrior(
            endTs + 200L, lastFreshMovingGnssMs = endTs - 4_000L, mode = PhoneCarriageMode.WALKING_TRANSITION,
            currentSpeedMps = 0.8, isWheelMoving = false, isVehicleDriving = false
        )
        assertNull("Outage speed prior must throttle within 1 s interval", p2)
        pdr.onPauseResumed(); pdr.onPauseResumed(); pdr.reset(); pdr.reset()
        assertFalse(pdr.isConfirmedWalking(endTs + 2_000L))
        assertFalse(pdr.isConfirmedStationary(endTs + 2_000L))

        // 4. Lock-free VehicleDrivingDetector @Volatile read & non-BANALService VehicleDrivingBridge check
        val detector = VehicleDrivingDetector()
        assertFalse("Fresh VehicleDrivingDetector must report isVehicleDrivingCurrentlyActive == false", detector.isVehicleDrivingCurrentlyActive)
        val mockCtx = mockk<Context>(relaxed = true)
        assertFalse(
            "Non-BANALService context must evaluate lock-free VehicleDrivingBridge.isVehicleDrivingActive safely",
            VehicleDrivingBridge.isVehicleDrivingActive(mockCtx)
        )
    }
}
