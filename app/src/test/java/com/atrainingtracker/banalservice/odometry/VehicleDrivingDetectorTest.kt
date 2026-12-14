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

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.domain.crop.VehicleDrivingTrimMath
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [VehicleDrivingDetector] (`ATT-9834`, `REQ-FIL-059.1`–`.3`,
 * `TST-FIL-059.1`–`.3`).
 */
// Linked test specs: TST-FIL-059
@Suppress("MagicNumber")
class VehicleDrivingDetectorTest {

    private fun anchorAt(sec: Int, distM: Double): MultisportTelemetryAnchor =
        MultisportTelemetryAnchor(
            timestampMs = 1_760_000_000_000L + sec * 1_000L,
            activeTimeS = sec,
            totalTimeS = sec,
            totalDistanceM = distM
        )

    private fun tick(
        detector: VehicleDrivingDetector,
        sec: Int,
        distM: Double,
        speedMps: Double?,
        sport: BSportType,
        mode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
        hw: MultisportHardwareSignals = MultisportHardwareSignals(),
        accM: Double? = 8.0,
        altM: Double? = 400.0,
        altSrc: AltitudeSource = if (altM != null) AltitudeSource.FUSED_OR_BARO_MSL else AltitudeSource.NONE,
        slopePct: Double? = null,
        footstrike: Boolean = false,
        gyroRms: Double? = 0.12,
        impactRms: Double? = 0.35,
        isTracking: Boolean = true,
        isPaused: Boolean = false,
        isLocked: Boolean = false,
        isDismissed: Boolean = false,
        monoMs: Long = sec * 1_000L,
        gnssTsMs: Long? = monoMs
    ): VehicleDrivingEvent? = detector.onTick(
        VehicleDrivingTelemetry(
            carriageMode = mode,
            sportContext = sport,
            isUserSportLocked = isLocked,
            hardwareSignals = hw,
            anchor = anchorAt(sec, distM),
            isTracking = isTracking,
            isPausedOrAutoPaused = isPaused,
            monotonicTimestampMs = monoMs,
            gnssSpeedMps = speedMps,
            gnssAccuracyMeters = accM,
            gnssTimestampMs = gnssTsMs,
            altitudeM = altM,
            altitudeSource = altSrc,
            fusedSlopePercent = slopePct,
            hasActiveRunFootstrike = footstrike,
            gyroRmsRadPerSec = gyroRms,
            impactRmsMps2 = impactRms,
            isDismissedForSession = isDismissed
        )
    )

    // TST-FIL-059.1: AC-1 urban car after run + mid-dwell passive RUN -> BIKE coasting flip
    @Test
    fun urbanCarAfterRun_detectsWithPreDriveExitAnchorEvenWhenKinematicSportFlipsToBike_tstFil059_1() {
        val detector = VehicleDrivingDetector()
        var dist = 0.0

        // 0..19 s: Active run at 3.2 m/s with footstrikes
        for (sec in 0..19) {
            val ev = tick(
                detector, sec, dist, speedMps = 3.2, sport = BSportType.RUN,
                mode = PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, gyroRms = 1.4, impactRms = 3.2
            )
            assertNull(ev)
            dist += 3.2
        }
        val expectedStopDist = dist - 3.2
        assertEquals(BSportType.RUN, detector.currentEstablishedPreDriveSport)

        // 20..29 s: Stationary / walking to car
        for (sec in 20..29) {
            assertNull(
                tick(detector, sec, dist, speedMps = 0.2, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        assertNotNull(detector.pendingPreDriveExitAnchor)
        assertEquals(19, detector.pendingPreDriveExitAnchor!!.activeTimeS)

        // 30..50 s: Driving 40 km/h (11.1 m/s) flat; at t=35 s passive kinematic sport flips RUN -> BIKE!
        var emitted: VehicleDrivingEvent? = null
        for (sec in 30..50) {
            val passiveSport = if (sec >= 35) BSportType.BIKE else BSportType.RUN
            val passiveMode = if (sec >= 35) PhoneCarriageMode.BIKE_HANDLEBAR else PhoneCarriageMode.UNKNOWN
            val ev = tick(
                detector, sec, dist, speedMps = 11.1, sport = passiveSport,
                mode = passiveMode, footstrike = false, gyroRms = 0.15, impactRms = 0.4
            )
            if (ev != null) {
                assertNull("Must emit at most once per session", emitted)
                emitted = ev
            }
            dist += 11.1
        }

        assertNotNull("Expected urban car event after 18 s dwell despite coasting flip", emitted)
        assertEquals(VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING, emitted!!.triggerReason)
        assertEquals(19, emitted.preDriveExitAnchor.activeTimeS)
        assertEquals(expectedStopDist, emitted.preDriveExitAnchor.totalDistanceM, 0.01)
        assertEquals(48, emitted.confirmedAnchor.activeTimeS)
        assertEquals(11.1, emitted.detectedSpeedMps, 0.05)
        assertFalse(emitted.hadPriorActiveBikeHardware)
    }

    // TST-FIL-059.1: AC-2 car after bike ride with prior bike sensors gone silent + 15 s corroborated dwell
    @Test
    fun carAfterBikeRide_priorBikeSensorsSilent_detectsWithCorroboratedDwellAndExitAnchor_tstFil059_1() {
        val detector = VehicleDrivingDetector()
        val activeBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = true, hardwareSportType = BSportType.BIKE)
        val silentBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = false, hardwareSportType = BSportType.BIKE)
        var dist = 0.0
        var alt = 300.0

        // 0..19 s: Active cycling with bike sensors
        for (sec in 0..19) {
            assertNull(
                tick(detector, sec, dist, speedMps = 8.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR, hw = activeBikeHw, altM = alt)
            )
            dist += 8.0
        }

        // 20..29 s: Stationary loading bike onto rack (sensors silent)
        for (sec in 20..29) {
            assertNull(
                tick(detector, sec, dist, speedMps = 0.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.STATIONARY, hw = silentBikeHw, altM = alt)
            )
        }

        // 30..50 s: Car accelerates to 55 km/h (15.3 m/s) on +0.5% grade (4 s for 60 m grade span + 15 s dwell -> 49 s)
        var emitted: VehicleDrivingEvent? = null
        for (sec in 30..50) {
            val ev = tick(
                detector, sec, dist, speedMps = 15.3, sport = BSportType.BIKE,
                mode = PhoneCarriageMode.BIKE_HANDLEBAR, hw = silentBikeHw, altM = alt
            )
            if (ev != null) emitted = ev
            dist += 15.3
            alt += 15.3 * 0.005
        }

        assertNotNull("Expected corroborated 15 s vehicle detection after bike sensors went silent", emitted)
        assertEquals(VehicleDrivingTriggerReason.BIKE_POST_STOP_ACCELERATION, emitted!!.triggerReason)
        assertTrue(emitted.hadPriorActiveBikeHardware)
        assertEquals(19, emitted.preDriveExitAnchor.activeTimeS)
        assertEquals(49, emitted.confirmedAnchor.activeTimeS)
        val observedGrade = emitted.observedGradePercent
        assertTrue(observedGrade != null && observedGrade >= 0.0)
    }

    // TST-FIL-059.1: Same-sport bakery stop reset, direct acceleration anchor, and SportSpeedPriors scaling
    @Test
    fun bakeryStopReset_directAccelerationAnchor_andSportSpeedPriorsScaling_tstFil059_1() {
        val elitePriors = SportSpeedPriors(maxWalkSpeedMps = 2.0, minBikeSpeedMps = 2.5, maxRunSpeedMps = 6.5)
        val detector = VehicleDrivingDetector(sportSpeedPriors = elitePriors)
        var dist = 0.0

        // Bakery stop during bike ride then normal cycling resume >= 8 s clears stale exit anchor
        for (sec in 0..9) {
            tick(detector, sec, dist, speedMps = 7.5, sport = BSportType.BIKE, mode = PhoneCarriageMode.BIKE_HANDLEBAR)
            dist += 7.5
        }
        for (sec in 10..15) {
            tick(detector, sec, dist, speedMps = 0.0, sport = BSportType.BIKE, mode = PhoneCarriageMode.STATIONARY)
        }
        assertNotNull(detector.pendingPreDriveExitAnchor)
        for (sec in 16..26) {
            tick(detector, sec, dist, speedMps = 7.5, sport = BSportType.BIKE, mode = PhoneCarriageMode.BIKE_HANDLEBAR)
            dist += 7.5
        }
        assertNull(
            "Resuming normal cycling >= 8 s must clear stale preDriveExitAnchor",
            detector.pendingPreDriveExitAnchor
        )

        // Elite runner priors (maxRun=6.5 -> ceiling=8.5 m/s): 8.0 m/s must NOT trigger
        val runDet = VehicleDrivingDetector(sportSpeedPriors = elitePriors)
        var runDist = 0.0
        for (sec in 0..25) {
            assertNull(tick(runDet, sec, runDist, speedMps = 8.0, sport = BSportType.RUN, altM = 200.0))
            runDist += 8.0
        }
        // Direct acceleration to 9.0 m/s without a prior stop gap captures last active-run boundary (sec = 25)
        var emitted: VehicleDrivingEvent? = null
        for (sec in 26..50) {
            val ev = tick(runDet, sec, runDist, speedMps = 9.0, sport = BSportType.RUN, altM = 200.0)
            if (ev != null) emitted = ev
            runDist += 9.0
        }
        assertNotNull(emitted)
        assertEquals(25, emitted!!.preDriveExitAnchor.activeTimeS)
    }

    // TST-FIL-059.2: AC-3 steep alpine cycling descent (-6% at 68 km/h) + datum switch & vertical spike immunity
    @Test
    fun alpineCyclingDescent_includingDatumSwitchAndVerticalSpike_emitsZeroEvents_tstFil059_2() {
        val detector = VehicleDrivingDetector()
        var dist = 0.0
        var altMsl = 1800.0

        for (sec in 0..75) {
            // Simulate a transient FUSED_OR_BARO_MSL -> GNSS_WGS84 (+47.5 m ellipsoid jump!) at t=30..35 s
            // and a single-tick +30 m vertical spike at t=50 s
            val (sampleAlt, sampleSrc) = when {
                sec in 30..35 -> (altMsl + 47.5) to AltitudeSource.GNSS_WGS84
                sec == 50 -> (altMsl + 30.0) to AltitudeSource.FUSED_OR_BARO_MSL
                else -> altMsl to AltitudeSource.FUSED_OR_BARO_MSL
            }
            val ev = tick(
                detector, sec, dist, speedMps = 18.9, sport = BSportType.BIKE,
                mode = PhoneCarriageMode.BIKE_HANDLEBAR, altM = sampleAlt, altSrc = sampleSrc,
                slopePct = -6.0, gyroRms = 0.15, impactRms = 0.4
            )
            assertNull("Alpine -6% cycling descent at 68 km/h must NEVER trigger (t=$sec)", ev)
            dist += 18.9
            altMsl -= 18.9 * 0.06
        }
    }

    // TST-FIL-059.2: Downhill skiing / unknown barometer-free immunity + mild-grade 70 km/h & 90 km/h highway triggers
    @Test
    fun downhillSkiingAndBaroFreeImmunity_andHighwayThresholds_tstFil059_2() {
        // Downhill skiing (UNKNOWN, -15% grade, 16 m/s, carving gyro 1.2 rad/s) -> 0 events
        val skiDet = VehicleDrivingDetector()
        var dist = 0.0
        var alt = 2200.0
        for (sec in 0..45) {
            assertNull(
                tick(skiDet, sec, dist, speedMps = 16.0, sport = BSportType.UNKNOWN,
                    altM = alt, gyroRms = 1.2, impactRms = 1.1)
            )
            dist += 16.0
            alt -= 16.0 * 0.15
        }

        // Barometer/altitude-free UNKNOWN at 15 m/s (54 km/h) -> blocked (cannot rule out steep descent)
        val noAltDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..30) {
            assertNull(
                tick(noAltDet, sec, dist, speedMps = 15.0, sport = BSportType.UNKNOWN,
                    altM = null, altSrc = AltitudeSource.NONE, slopePct = null)
            )
            dist += 15.0
        }

        // Mild-grade highway (20.0 m/s = 72 km/h on -2.0% grade) -> HIGHWAY_MILD_GRADE_SPEED
        val hwyDet = VehicleDrivingDetector()
        dist = 0.0
        alt = 500.0
        var hwyEv: VehicleDrivingEvent? = null
        for (sec in 0..25) {
            val ev = tick(hwyDet, sec, dist, speedMps = 20.0, sport = BSportType.BIKE, altM = alt)
            if (ev != null) hwyEv = ev
            dist += 20.0
            alt -= 20.0 * 0.02
        }
        assertNotNull(hwyEv)
        assertEquals(VehicleDrivingTriggerReason.HIGHWAY_MILD_GRADE_SPEED, hwyEv!!.triggerReason)

        // Extreme highway (26.0 m/s = 93.6 km/h even on -5% grade) -> EXTREME_HIGHWAY_SPEED
        val extDet = VehicleDrivingDetector()
        dist = 0.0
        alt = 900.0
        var extEv: VehicleDrivingEvent? = null
        for (sec in 0..25) {
            val ev = tick(extDet, sec, dist, speedMps = 26.0, sport = BSportType.BIKE, altM = alt)
            if (ev != null) extEv = ev
            dist += 26.0
            alt -= 26.0 * 0.05
        }
        assertNotNull(extEv)
        assertEquals(VehicleDrivingTriggerReason.EXTREME_HIGHWAY_SPEED, extEv!!.triggerReason)
    }

    // TST-FIL-059.3: AC-4 active bike HW veto (e-bike 50 km/h flat) & active footstrike veto
    @Test
    fun activeBikeHardwareAndActiveFootstrike_strictlyVetoDetection_tstFil059_3() {
        val bikeDet = VehicleDrivingDetector()
        val activeBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = true, hardwareSportType = BSportType.BIKE)
        var dist = 0.0
        for (sec in 0..40) {
            assertNull(
                tick(bikeDet, sec, dist, speedMps = 14.5, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR, hw = activeBikeHw, altM = 300.0)
            )
            dist += 14.5
        }

        val runDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..40) {
            assertNull(
                tick(runDet, sec, dist, speedMps = 10.5, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, altM = 300.0)
            )
            dist += 10.5
        }
    }

    // TST-FIL-059.3: AC-5 GPS spikes, acc > 25 m, teleport > 70 m/s, staleness > 5 s, pause & reset
    @Test
    fun gpsSpikesStalenessPauseFreezeAndStopReset_rejectFalsePositives_tstFil059_3() {
        val detector = VehicleDrivingDetector()
        var dist = 0.0

        // 5 s GPS spike to 26 m/s -> rejected
        for (sec in 0..4) {
            assertNull(tick(detector, sec, dist, speedMps = 26.0, sport = BSportType.RUN, altM = 200.0))
            dist += 26.0
        }
        // Back to normal run speed
        for (sec in 5..10) {
            assertNull(tick(detector, sec, dist, speedMps = 3.0, sport = BSportType.RUN, footstrike = true))
            dist += 3.0
        }

        // Poor accuracy (35 m > 25 m) for 25 s -> rejected
        for (sec in 11..35) {
            assertNull(tick(detector, sec, dist, speedMps = 15.0, sport = BSportType.RUN, accM = 35.0))
            dist += 15.0
        }

        // Implausible teleport speed (85 m/s > 70 m/s) for 25 s -> rejected
        for (sec in 36..60) {
            assertNull(tick(detector, sec, dist, speedMps = 85.0, sport = BSportType.RUN, accM = 10.0))
            dist += 85.0
        }

        // Stale GNSS (> 5 s old) -> rejected
        detector.reset()
        detector.onGnssSample(15.0, 8.0, 200.0, AltitudeSource.GNSS_MSL, monotonicTimestampMs = 1_000L)
        for (sec in 1..25) {
            val ev = detector.onTick(
                VehicleDrivingTelemetry(
                    sportContext = BSportType.RUN,
                    anchor = anchorAt(sec, sec * 15.0),
                    isTracking = true,
                    isPausedOrAutoPaused = false,
                    monotonicTimestampMs = sec * 1_000L
                )
            )
            assertNull("Stale GNSS > 5 s must not confirm driving (sec=$sec)", ev)
        }

        // Pause freezes dwell (does NOT advance during pause) & clears grade ring; !isTracking resets
        val pauseDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..10) { // 10 s of dwell accumulated
            assertNull(tick(pauseDet, sec, dist, speedMps = 12.0, sport = BSportType.RUN, altM = 300.0))
            dist += 12.0
        }
        for (sec in 11..40) { // 30 s paused -> must NOT confirm during pause!
            assertNull(
                tick(pauseDet, sec, dist, speedMps = 12.0, sport = BSportType.RUN, altM = 300.0, isPaused = true)
            )
        }
        // Resume: only 10 s had elapsed before pause, so 1 s after resume is still < 18 s!
        assertNull(tick(pauseDet, 41, dist + 12.0, speedMps = 12.0, sport = BSportType.RUN, altM = 300.0))

        // !isTracking clears everything cleanly
        assertNull(tick(pauseDet, 42, dist + 24.0, speedMps = 12.0, sport = BSportType.RUN, isTracking = false))
        assertEquals(BSportType.UNKNOWN, pauseDet.currentEstablishedPreDriveSport)
        assertNull(pauseDet.pendingPreDriveExitAnchor)
    }

    // TST-FIL-059.6: AC-1 slow walking / Christmas market stroll (WALKING_TRANSITION & GPS-only UNKNOWN)
    // and alternating 0.4 / 0.6 m/s GPS-only slow stroll preserved
    @Tst("TST-FIL-059.6")
    @Test
    fun slowWalkingMarketStrollAndAlternatingGpsOnlyStroll_preservesFinalWalk_tstFil059_6() {
        // 1. 30-min market walk (RUN + WALKING_TRANSITION) with stall stops & final 10-min 0.7..1.0 m/s stroll
        val marketDet = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..1799) {
            val isStallStop = sec in 600..659 || sec in 1140..1199
            val spd = when {
                isStallStop -> 0.0
                sec < 600 -> 1.35
                else -> 0.7 + ((sec % 4) * 0.1)
            }
            val mode = if (isStallStop) PhoneCarriageMode.STATIONARY else PhoneCarriageMode.WALKING_TRANSITION
            assertNull(tick(marketDet, sec, dist, speedMps = spd, sport = BSportType.RUN, mode = mode))
            dist += spd
        }
        val expectedMarketWalkDist = dist - (0.7 + ((1799 % 4) * 0.1))
        for (sec in 1800..1829) {
            assertNull(
                tick(marketDet, sec, dist, speedMps = 0.15, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        val rampSpeeds = doubleArrayOf(1.0, 3.0, 5.5, 7.0)
        for (idx in rampSpeeds.indices) {
            val sec = 1830 + idx
            assertNull(tick(marketDet, sec, dist, speedMps = rampSpeeds[idx], sport = BSportType.RUN))
            dist += rampSpeeds[idx]
        }
        var marketEv: VehicleDrivingEvent? = null
        for (sec in 1834..1860) {
            val ev = tick(marketDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) marketEv = ev
            dist += 15.0
        }
        assertNotNull("Expected driving confirmation after market stroll", marketEv)
        assertEquals(1799, marketEv!!.preDriveExitAnchor.activeTimeS)
        assertEquals(expectedMarketWalkDist, marketEv.preDriveExitAnchor.totalDistanceM, 0.01)
        assertTrue(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(marketEv))

        // 2. Default GPS-only (UNKNOWN sport + UNKNOWN carriage) slow walk -> 30 s boarding -> 15 m/s drive
        val gpsOnlyDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..1799) {
            val isStop = sec in 600..659
            val spd = if (isStop) 0.0 else 0.85
            assertNull(tick(gpsOnlyDet, sec, dist, speedMps = spd, sport = BSportType.UNKNOWN))
            dist += spd
        }
        for (sec in 1800..1829) {
            assertNull(tick(gpsOnlyDet, sec, dist, speedMps = 0.1, sport = BSportType.UNKNOWN))
        }
        for (idx in rampSpeeds.indices) {
            val sec = 1830 + idx
            assertNull(tick(gpsOnlyDet, sec, dist, speedMps = rampSpeeds[idx], sport = BSportType.UNKNOWN))
            dist += rampSpeeds[idx]
        }
        var gpsOnlyEv: VehicleDrivingEvent? = null
        for (sec in 1834..1865) {
            val ev = tick(gpsOnlyDet, sec, dist, speedMps = 15.0, sport = BSportType.UNKNOWN)
            if (ev != null) gpsOnlyEv = ev
            dist += 15.0
        }
        assertNotNull("Expected driving confirmation on GPS-only slow walk", gpsOnlyEv)
        assertEquals(1799, gpsOnlyEv!!.preDriveExitAnchor.activeTimeS)

        // 3. Alternating 0.4 / 0.6 m/s GPS-only slow stroll must NOT be consumed by isolated-blip bridging
        val altDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            val spd = if (sec % 2 == 0) 0.4 else 0.6
            assertNull(tick(altDet, sec, dist, speedMps = spd, sport = BSportType.RUN))
            dist += spd
        }
        for (sec in 120..149) {
            assertNull(tick(altDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN))
        }
        var altEv: VehicleDrivingEvent? = null
        for (sec in 150..175) {
            val ev = tick(altDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) altEv = ev
            dist += 15.0
        }
        assertNotNull("Expected driving confirmation after alternating 0.4/0.6 m/s stroll", altEv)
        assertEquals(119, altEv!!.preDriveExitAnchor.activeTimeS)
    }

    // TST-FIL-059.6: AC-2 2-min unpaused/auto-paused car idle and > 20 s parking-lot exit ramp trimmed
    @Tst("TST-FIL-059.6")
    @Test
    fun idleInCarTwoMinutesAutoPausedAndLongParkingLotRamp_trimsFullIdleAndRamp_tstFil059_6() {
        // 1. Run -> 120 s unpaused stationary car idle -> 4 s pull-out ramp -> 15 m/s drive
        val runDet = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(runDet, sec, dist, speedMps = 3.2, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, gyroRms = 1.2, impactRms = 2.8)
            )
            dist += 3.2
        }
        for (sec in 120..239) {
            assertNull(
                tick(runDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        val pullOut = doubleArrayOf(1.5, 3.5, 6.0, 7.0)
        for (idx in pullOut.indices) {
            val sec = 240 + idx
            assertNull(tick(runDet, sec, dist, speedMps = pullOut[idx], sport = BSportType.RUN))
            dist += pullOut[idx]
        }
        var runEv: VehicleDrivingEvent? = null
        for (sec in 244..270) {
            val ev = tick(runDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) runEv = ev
            dist += 15.0
        }
        assertNotNull(runEv)
        assertEquals(119, runEv!!.preDriveExitAnchor.activeTimeS)

        // 2. Bike ride with active HW -> 10 s stationary + 110 s auto-paused idle -> ramp -> 15.3 m/s drive
        val bikeDet = VehicleDrivingDetector()
        val activeBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = true, hardwareSportType = BSportType.BIKE)
        val silentBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = false, hardwareSportType = BSportType.BIKE)
        dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(bikeDet, sec, dist, speedMps = 8.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR, hw = activeBikeHw)
            )
            dist += 8.0
        }
        for (sec in 120..129) {
            assertNull(
                tick(bikeDet, sec, dist, speedMps = 0.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.STATIONARY, hw = silentBikeHw)
            )
        }
        for (sec in 130..239) {
            assertNull(
                tick(bikeDet, sec, dist, speedMps = 0.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.STATIONARY, hw = silentBikeHw, isPaused = true)
            )
        }
        for (idx in pullOut.indices) {
            val sec = 240 + idx
            assertNull(tick(bikeDet, sec, dist, speedMps = pullOut[idx], sport = BSportType.BIKE, hw = silentBikeHw))
            dist += pullOut[idx]
        }
        var bikeEv: VehicleDrivingEvent? = null
        for (sec in 244..275) {
            val ev = tick(bikeDet, sec, dist, speedMps = 15.3, sport = BSportType.BIKE, hw = silentBikeHw)
            if (ev != null) bikeEv = ev
            dist += 15.3
        }
        assertNotNull(bikeEv)
        assertTrue(bikeEv!!.hadPriorActiveBikeHardware)
        assertEquals(119, bikeEv.preDriveExitAnchor.activeTimeS)

        // 3. 30 s boarding + 25 s parking-lot exit ramp (4.5..8.0 m/s) preserves fallbackExitAnchor (Step D)
        val lotDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(lotDet, sec, dist, speedMps = 0.9, sport = BSportType.UNKNOWN,
                    mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.9
        }
        for (sec in 120..149) {
            assertNull(
                tick(lotDet, sec, dist, speedMps = 0.0, sport = BSportType.UNKNOWN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        for (sec in 150..174) {
            val rampSpd = 4.5 + ((sec - 150) * 3.5 / 24.0)
            assertNull(tick(lotDet, sec, dist, speedMps = rampSpd, sport = BSportType.UNKNOWN))
            dist += rampSpd
        }
        var lotEv: VehicleDrivingEvent? = null
        for (sec in 175..205) {
            val ev = tick(lotDet, sec, dist, speedMps = 15.0, sport = BSportType.UNKNOWN)
            if (ev != null) lotEv = ev
            dist += 15.0
        }
        assertNotNull("Expected confirmation after 25 s parking-lot exit ramp", lotEv)
        assertEquals(119, lotEv!!.preDriveExitAnchor.activeTimeS)
    }

    // TST-FIL-059.6: AC-3 >300 s ring wraparound, isolated 1-tick GPS glitch, brief crosswalk walk & pause resume reset
    @Tst("TST-FIL-059.6")
    @Test
    fun ringBufferWraparoundBeyond300sAndIsolatedGpsBlip_preservesWalkEndAnchor_tstFil059_6() {
        // 1. 400 s stationary idle (> 300-slot ring horizon) falls back to walk-end preDriveExitAnchor
        val wrapDet = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(wrapDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.85
        }
        for (sec in 120..519) {
            assertNull(
                tick(wrapDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        var wrapEv: VehicleDrivingEvent? = null
        for (sec in 520..545) {
            val ev = tick(wrapDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) wrapEv = ev
            dist += 15.0
        }
        assertNotNull(wrapEv)
        assertEquals(119, wrapEv!!.preDriveExitAnchor.activeTimeS)

        // 2. Isolated 1-tick 0.7 m/s GPS glitch inside 120 s car idle is bridged cleanly
        val blipDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(tick(blipDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN))
            dist += 0.85
        }
        for (sec in 120..239) {
            val spd = if (sec == 180) 0.7 else 0.0
            assertNull(tick(blipDet, sec, dist, speedMps = spd, sport = BSportType.RUN))
            dist += spd
        }
        var blipEv: VehicleDrivingEvent? = null
        for (sec in 240..265) {
            val ev = tick(blipDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) blipEv = ev
            dist += 15.0
        }
        assertNotNull(blipEv)
        assertEquals(119, blipEv!!.preDriveExitAnchor.activeTimeS)

        // 3. Short < 8 s final crosswalk walk before boarding is preserved by backward inflection lookup
        val crossDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(crossDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.85
        }
        for (sec in 120..124) {
            assertNull(
                tick(crossDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        for (sec in 125..129) {
            assertNull(
                tick(crossDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.85
        }
        for (sec in 130..159) {
            assertNull(
                tick(crossDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
            )
        }
        var crossEv: VehicleDrivingEvent? = null
        for (sec in 160..185) {
            val ev = tick(crossDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) crossEv = ev
            dist += 15.0
        }
        assertNotNull(crossEv)
        assertEquals(129, crossEv!!.preDriveExitAnchor.activeTimeS)

        // 4. Pause resets normalSportResumeMs so split 5 s + 5 s walk across a pause does not prematurely clear anchor
        val pauseResetDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..59) {
            tick(pauseResetDet, sec, dist, speedMps = 3.0, sport = BSportType.RUN, mode = PhoneCarriageMode.RUN_WAIST_HIP)
            dist += 3.0
        }
        for (sec in 60..69) {
            tick(pauseResetDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY)
        }
        for (sec in 70..74) {
            tick(pauseResetDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN, mode = PhoneCarriageMode.WALKING_TRANSITION)
            dist += 0.85
        }
        for (sec in 75..84) {
            tick(pauseResetDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN,
                mode = PhoneCarriageMode.STATIONARY, isPaused = true)
        }
        for (sec in 85..89) {
            tick(pauseResetDet, sec, dist, speedMps = 0.85, sport = BSportType.RUN, mode = PhoneCarriageMode.WALKING_TRANSITION)
            dist += 0.85
        }
        assertNotNull("Pause must reset normalSportResumeMs", pauseResetDet.pendingPreDriveExitAnchor)
        assertEquals(59, pauseResetDet.pendingPreDriveExitAnchor!!.activeTimeS)
    }

    // TST-FIL-059.6: AC-3 cyclist UNKNOWN garage-walk -> ride isolation & immediate start-driving fallback
    @Tst("TST-FIL-059.6")
    @Test
    fun cyclistGarageWalkThenRide_andImmediateAccelerationWithoutStopGap_tstFil059_6() {
        // 1. UNKNOWN-sport cyclist walking bike 15 s at 0.8 m/s then riding 8.0 m/s (BIKE_HANDLEBAR) -> 0 events
        val garageDet = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..14) {
            assertNull(
                tick(garageDet, sec, dist, speedMps = 0.8, sport = BSportType.UNKNOWN,
                    mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.8
        }
        assertEquals(BSportType.UNKNOWN, garageDet.currentEstablishedPreDriveSport)
        for (sec in 15..60) {
            assertNull(
                "Normal 28.8 km/h bike ride after garage walk must NOT false-trigger (sec=$sec)",
                tick(garageDet, sec, dist, speedMps = 8.0, sport = BSportType.UNKNOWN,
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR)
            )
            dist += 8.0
        }
        assertEquals(BSportType.BIKE, garageDet.currentEstablishedPreDriveSport)

        // 2. Tracking starts already driving (no prior sport/stop gap) -> falls back to candidateStartAnchor
        val directDet = VehicleDrivingDetector()
        dist = 0.0
        var directEv: VehicleDrivingEvent? = null
        for (sec in 0..25) {
            val ev = tick(directDet, sec, dist, speedMps = 15.3, sport = BSportType.BIKE)
            if (ev != null) directEv = ev
            dist += 15.3
        }
        assertNotNull(directEv)
        assertEquals(4, directEv!!.preDriveExitAnchor.activeTimeS)
        assertFalse(VehicleDrivingTrimMath.isAnchorEligibleForLiveTrim(directEv))
    }

    // TST-FIL-059.6 (Stage 6 Bounce 1/5 Finding 1): Mid-drive stop sign / traffic light before 18 s confirmation
    // must NOT steal preDriveExitAnchor from the true pre-boarding walk/run boundary
    @Tst("TST-FIL-059.6")
    @Test
    fun midDriveStopSignBeforeConfirmation_doesNotStealPreDriveExitAnchor_tstFil059_6() {
        // 1. RUN-mode runner (2.5 m/s x 120 s) -> 30 s STATIONARY -> 0..10 m/s ramp (10 s) -> 10 m/s (10 s)
        //    -> 6 s stop sign -> 0..15 m/s ramp -> cruise => anchor MUST land at 119 (NOT 169!)
        val det = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(det, sec, dist, speedMps = 2.5, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, gyroRms = 1.2, impactRms = 2.6)
            )
            dist += 2.5
        }
        for (sec in 120..149) {
            assertNull(tick(det, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY))
        }
        for (sec in 150..159) {
            val spd = (sec - 149).toDouble() // 1..10 m/s
            assertNull(tick(det, sec, dist, speedMps = spd, sport = BSportType.RUN))
            dist += spd
        }
        for (sec in 160..169) {
            assertNull(tick(det, sec, dist, speedMps = 10.0, sport = BSportType.RUN))
            dist += 10.0
        }
        for (sec in 170..175) {
            assertNull(tick(det, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY))
        }
        val departRamp = doubleArrayOf(2.0, 5.0, 9.0, 12.0, 15.0)
        var emitted: VehicleDrivingEvent? = null
        for (idx in departRamp.indices) {
            val sec = 176 + idx
            val ev = tick(det, sec, dist, speedMps = departRamp[idx], sport = BSportType.RUN)
            if (ev != null) emitted = ev
            dist += departRamp[idx]
        }
        for (sec in 181..205) {
            val ev = tick(det, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) emitted = ev
            dist += 15.0
        }
        assertNotNull("Expected confirmation after stop-sign acceleration", emitted)
        assertEquals(119, emitted!!.preDriveExitAnchor.activeTimeS)

        // 2. Pure GPS-only (UNKNOWN carriage everywhere) with braking before stop sign still anchors at 119
        val gpsDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 2.5, sport = BSportType.RUN))
            dist += 2.5
        }
        for (sec in 120..149) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN))
        }
        for (sec in 150..159) {
            val spd = (sec - 149).toDouble()
            assertNull(tick(gpsDet, sec, dist, speedMps = spd, sport = BSportType.RUN))
            dist += spd
        }
        val brake = doubleArrayOf(7.0, 4.0, 1.0)
        for (idx in brake.indices) {
            val sec = 160 + idx
            assertNull(tick(gpsDet, sec, dist, speedMps = brake[idx], sport = BSportType.RUN))
            dist += brake[idx]
        }
        for (sec in 163..168) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN))
        }
        var gpsEv: VehicleDrivingEvent? = null
        for (sec in 169..195) {
            val ev = tick(gpsDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) gpsEv = ev
            dist += 15.0
        }
        assertNotNull(gpsEv)
        assertEquals(119, gpsEv!!.preDriveExitAnchor.activeTimeS)

        // 3. UNKNOWN-sport GPS-only walker -> 30 s boarding -> 10 m/s urban drive (< 12.5 m/s) -> 6 s stop sign -> 15 m/s
        val unknownDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(tick(unknownDet, sec, dist, speedMps = 0.9, sport = BSportType.UNKNOWN))
            dist += 0.9
        }
        for (sec in 120..149) {
            assertNull(tick(unknownDet, sec, dist, speedMps = 0.0, sport = BSportType.UNKNOWN))
        }
        for (sec in 150..159) {
            val spd = (sec - 149).toDouble()
            assertNull(tick(unknownDet, sec, dist, speedMps = spd, sport = BSportType.UNKNOWN))
            dist += spd
        }
        for (sec in 160..169) {
            assertNull(tick(unknownDet, sec, dist, speedMps = 10.0, sport = BSportType.UNKNOWN))
            dist += 10.0
        }
        for (sec in 170..175) {
            assertNull(tick(unknownDet, sec, dist, speedMps = 0.0, sport = BSportType.UNKNOWN))
        }
        var unknownEv: VehicleDrivingEvent? = null
        for (sec in 176..205) {
            val ev = tick(unknownDet, sec, dist, speedMps = 15.0, sport = BSportType.UNKNOWN)
            if (ev != null) unknownEv = ev
            dist += 15.0
        }
        assertNotNull("Expected confirmation for UNKNOWN sport after mid-drive stop sign", unknownEv)
        assertEquals(119, unknownEv!!.preDriveExitAnchor.activeTimeS)

        // 4. BIKE with active HW -> 30 s boarding (silent HW) -> 10 m/s drive -> 6 s stop sign -> 15.3 m/s
        val bikeStopDet = VehicleDrivingDetector()
        val activeBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = true, hardwareSportType = BSportType.BIKE)
        val silentBikeHw = MultisportHardwareSignals(hasActiveBikeHardware = false, hardwareSportType = BSportType.BIKE)
        dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(bikeStopDet, sec, dist, speedMps = 8.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.BIKE_HANDLEBAR, hw = activeBikeHw)
            )
            dist += 8.0
        }
        for (sec in 120..149) {
            assertNull(
                tick(bikeStopDet, sec, dist, speedMps = 0.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.STATIONARY, hw = silentBikeHw)
            )
        }
        for (sec in 150..169) {
            assertNull(tick(bikeStopDet, sec, dist, speedMps = 10.0, sport = BSportType.BIKE, hw = silentBikeHw))
            dist += 10.0
        }
        for (sec in 170..175) {
            assertNull(
                tick(bikeStopDet, sec, dist, speedMps = 0.0, sport = BSportType.BIKE,
                    mode = PhoneCarriageMode.STATIONARY, hw = silentBikeHw)
            )
        }
        var bikeStopEv: VehicleDrivingEvent? = null
        for (sec in 176..205) {
            val ev = tick(bikeStopDet, sec, dist, speedMps = 15.3, sport = BSportType.BIKE, hw = silentBikeHw)
            if (ev != null) bikeStopEv = ev
            dist += 15.3
        }
        assertNotNull("Expected confirmation for BIKE after mid-drive stop sign", bikeStopEv)
        assertEquals(119, bikeStopEv!!.preDriveExitAnchor.activeTimeS)
    }

    // TST-FIL-059.6 (Stage 6 Bounce 1/5 Finding 2): 12 s 1.0 m/s uncorroborated UNKNOWN car-park creep
    // after 30 s boarding must NOT clear or poison preDriveExitAnchor
    @Tst("TST-FIL-059.6")
    @Test
    fun carParkCreepAfterBoarding_doesNotClearOrPoisonPreDriveExitAnchor_tstFil059_6() {
        // 1. Corroborated walk (WALKING_TRANSITION) -> 30 s STATIONARY -> 12 s 1.0 m/s UNKNOWN creep -> ramp -> 15 m/s
        val det = VehicleDrivingDetector()
        var dist = 0.0
        for (sec in 0..119) {
            assertNull(
                tick(det, sec, dist, speedMps = 0.9, sport = BSportType.RUN, mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 0.9
        }
        for (sec in 120..149) {
            assertNull(tick(det, sec, dist, speedMps = 0.0, sport = BSportType.RUN, mode = PhoneCarriageMode.STATIONARY))
        }
        for (sec in 150..161) {
            assertNull(tick(det, sec, dist, speedMps = 1.0, sport = BSportType.RUN, mode = PhoneCarriageMode.UNKNOWN))
            dist += 1.0
        }
        val ramp = doubleArrayOf(3.0, 6.0, 9.0, 12.0)
        for (idx in ramp.indices) {
            val sec = 162 + idx
            assertNull(tick(det, sec, dist, speedMps = ramp[idx], sport = BSportType.RUN))
            dist += ramp[idx]
        }
        var emitted: VehicleDrivingEvent? = null
        for (sec in 166..190) {
            val ev = tick(det, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) emitted = ev
            dist += 15.0
        }
        assertNotNull(emitted)
        assertEquals(119, emitted!!.preDriveExitAnchor.activeTimeS)

        // 2. Pure GPS-only (UNKNOWN everywhere): 120 s walk -> 30 s stop -> 12 s 1.0 m/s creep -> ramp -> 15 m/s
        val gpsDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 0.9, sport = BSportType.RUN))
            dist += 0.9
        }
        for (sec in 120..149) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 0.0, sport = BSportType.RUN))
        }
        for (sec in 150..161) {
            assertNull(tick(gpsDet, sec, dist, speedMps = 1.0, sport = BSportType.RUN))
            dist += 1.0
        }
        for (idx in ramp.indices) {
            val sec = 162 + idx
            assertNull(tick(gpsDet, sec, dist, speedMps = ramp[idx], sport = BSportType.RUN))
            dist += ramp[idx]
        }
        var gpsEv: VehicleDrivingEvent? = null
        for (sec in 166..190) {
            val ev = tick(gpsDet, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) gpsEv = ev
            dist += 15.0
        }
        assertNotNull(gpsEv)
        assertEquals(119, gpsEv!!.preDriveExitAnchor.activeTimeS)

        // 3. UNKNOWN sport: 120 s walk -> 30 s boarding -> 12 s 1.0 m/s creep -> 6 s exit-gate stop -> 15 m/s
        val gateDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..119) {
            assertNull(tick(gateDet, sec, dist, speedMps = 0.9, sport = BSportType.UNKNOWN))
            dist += 0.9
        }
        for (sec in 120..149) {
            assertNull(tick(gateDet, sec, dist, speedMps = 0.0, sport = BSportType.UNKNOWN))
        }
        for (sec in 150..161) {
            assertNull(tick(gateDet, sec, dist, speedMps = 1.0, sport = BSportType.UNKNOWN))
            dist += 1.0
        }
        for (sec in 162..167) {
            assertNull(tick(gateDet, sec, dist, speedMps = 0.0, sport = BSportType.UNKNOWN))
        }
        var gateEv: VehicleDrivingEvent? = null
        for (sec in 168..195) {
            val ev = tick(gateDet, sec, dist, speedMps = 15.0, sport = BSportType.UNKNOWN)
            if (ev != null) gateEv = ev
            dist += 15.0
        }
        assertNotNull("Expected confirmation after creep + exit-gate stop", gateEv)
        assertEquals(119, gateEv!!.preDriveExitAnchor.activeTimeS)
    }

    // TST-FIL-059.6 (Stage 6 Bounce 1/5 Finding 3c): Ring-wrapped fallback re-latch branch
    // (startIdx == 0 && fallbackMs > sampleAt(0).ts) trims full ring without under-trimming mid-idle
    @Tst("TST-FIL-059.6")
    @Test
    fun ringWrappedFallbackReLatchBranch_trimsFullRingWithoutUnderTrimmingMidIdle_tstFil059_6() {
        val det = VehicleDrivingDetector()
        var dist = 0.0
        // 0..400 s: paused with UNKNOWN carriage and zero prior sport -> preDriveExitAnchor stays null
        // until candidateStartAnchor latches at t = 401 s (fallbackMs = 401_000L > sampleAt(0).ts = 120_000L)
        for (sec in 0..400) {
            assertNull(
                tick(det, sec, dist, speedMps = null, sport = BSportType.RUN,
                    mode = PhoneCarriageMode.UNKNOWN, isPaused = true)
            )
        }
        assertNull(det.pendingPreDriveExitAnchor)
        var emitted: VehicleDrivingEvent? = null
        for (sec in 401..425) {
            val ev = tick(det, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (ev != null) emitted = ev
            dist += 15.0
        }
        assertNotNull(emitted)
        assertTrue(
            "Expected ring-horizon start (<= 125 s), not late fallback (401 s), got ${emitted!!.preDriveExitAnchor.activeTimeS}",
            emitted.preDriveExitAnchor.activeTimeS <= 125
        )
    }

    // REQ-FIL-083.2 / TST-FIL-083.2 (ATT-10461 Bounce 1/5 Finding 3): Vehicle driving active flag clears
    // on dismissal OR sustained walking so pocket PDR is re-enabled after alighting or dismissing false positive.
    @Tst("TST-FIL-083.2")
    @Test
    fun vehicleDrivingActiveFlag_clearsOnDismissalAndSustainedWalkingToReEnablePdr_tstFil083_2() {
        // 1. Confirmed driving -> dismissal clears isVehicleDrivingCurrentlyActive immediately
        val detDismiss = VehicleDrivingDetector()
        var dist = 0.0
        var ev: VehicleDrivingEvent? = null
        for (sec in 0..25) {
            val out = tick(detDismiss, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (out != null) ev = out
            dist += 15.0
        }
        assertNotNull("Expected vehicle driving confirmation", ev)
        assertTrue("hasEmittedEvent must be true", detDismiss.hasEmittedEvent)
        assertTrue("isVehicleDrivingCurrentlyActive must be true right after confirmation", detDismiss.isVehicleDrivingCurrentlyActive)

        detDismiss.dismissForCurrentSession()
        assertFalse(
            "Dismissing vehicle alert must clear isVehicleDrivingCurrentlyActive so pocket PDR re-enables",
            detDismiss.isVehicleDrivingCurrentlyActive
        )
        assertTrue("hasEmittedEvent preserves single-alert-per-session latch", detDismiss.hasEmittedEvent)

        // 2. Confirmed driving -> alighting and walking >= 10 s clears isVehicleDrivingCurrentlyActive
        val detWalk = VehicleDrivingDetector()
        dist = 0.0
        ev = null
        for (sec in 0..25) {
            val out = tick(detWalk, sec, dist, speedMps = 15.0, sport = BSportType.RUN)
            if (out != null) ev = out
            dist += 15.0
        }
        assertNotNull(ev)
        assertTrue(detWalk.isVehicleDrivingCurrentlyActive)
        // Walk for 12 s in WALKING_TRANSITION at 1.1 m/s
        for (sec in 26..37) {
            assertNull(
                tick(detWalk, sec, dist, speedMps = 1.1, sport = BSportType.RUN, mode = PhoneCarriageMode.WALKING_TRANSITION)
            )
            dist += 1.1
        }
        assertFalse(
            "Sustained walking >= 10 s after alighting must clear isVehicleDrivingCurrentlyActive so pocket PDR re-enables",
            detWalk.isVehicleDrivingCurrentlyActive
        )
    }

    // REQ-FIL-059.6 / TST-FIL-059.7 (ATT-10469): Cycling-conflicted & single-tick-after-5_000L-ms-gap footstrike,
    // footstrike-free RUN_* under sport=BIKE, and user-locked sport must NOT overwrite BIKE; sustained post-arm latches RUN.
    @Tst("TST-FIL-059.7")
    @Test
    fun transientFootstrikeDuringCycling_doesNotOverwriteBikeLatchAndAllowsSustainedT2Run_tstFil059_7() {
        // 1. Sensor-free cycling (BIKE_JERSEY_BACK + sport=BIKE) + footstrike blips + RUN_WAIST_HIP flicker -> 0 events
        val bikeDet = VehicleDrivingDetector()
        var dist = 0.0; var alt = 500.0
        for (sec in 0..19) {
            assertNull(tick(bikeDet, sec, dist, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt))
            dist += 5.0
        }
        assertEquals(BSportType.BIKE, bikeDet.currentEstablishedPreDriveSport)
        for (sec in 20..22) { // Single & multi-tick footstrike in BIKE_JERSEY_BACK at 3.81 m/s
            assertNull(tick(bikeDet, sec, dist, 3.81, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, footstrike = true, altM = alt))
            dist += 3.81
        }
        assertNull(tick(bikeDet, 23, dist, 2.2, BSportType.BIKE, PhoneCarriageMode.WALKING_TRANSITION, footstrike = true, altM = alt))
        dist += 2.2
        for (sec in 24..28) { // Footstrike-free RUN_WAIST_HIP flicker while sportContext == BIKE
            assertNull(tick(bikeDet, sec, dist, 4.2, BSportType.BIKE, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = false, altM = alt))
            dist += 4.2
        }
        assertEquals(BSportType.BIKE, bikeDet.currentEstablishedPreDriveSport)
        for (sec in 29..58) { // 30 s @ 8.0 m/s (28.8 km/h) on -2.4% downhill -> 0 driving events
            assertNull("Downhill 28.8 km/h cycling must not false-trigger (t=$sec)",
                tick(bikeDet, sec, dist, 8.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt, slopePct = -2.4))
            dist += 8.0; alt -= 8.0 * 0.024
        }

        // 2. Single qualifying footstrike tick after 5_000L ms gap arms to 0L (credits 0 gap dt); >= 3 s post-arm latches RUN
        val gapDet = VehicleDrivingDetector()
        assertNull(tick(gapDet, 0, 0.0, 0.0, BSportType.UNKNOWN, PhoneCarriageMode.STATIONARY, monoMs = 0L))
        assertNull(tick(gapDet, 5, 3.0, 3.0, BSportType.UNKNOWN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, monoMs = 5_000L))
        assertEquals("Single tick after 5_000L ms gap must arm only", BSportType.UNKNOWN, gapDet.currentEstablishedPreDriveSport)
        assertNull(tick(gapDet, 6, 6.0, 3.0, BSportType.UNKNOWN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, monoMs = 6_000L))
        assertNull(tick(gapDet, 7, 9.0, 3.0, BSportType.UNKNOWN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, monoMs = 7_000L))
        assertEquals(BSportType.UNKNOWN, gapDet.currentEstablishedPreDriveSport)
        assertNull(tick(gapDet, 8, 12.0, 3.0, BSportType.UNKNOWN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, monoMs = 8_000L))
        assertEquals(BSportType.RUN, gapDet.currentEstablishedPreDriveSport)

        // 3. Triathlon T2 (BIKE -> RUN): 5_000L ms gap + 1 tick must not latch; pause resets dwell; >= 5 s post-arm latches RUN
        val t2Det = VehicleDrivingDetector()
        for (sec in 0..9) tick(t2Det, sec, sec * 5.0, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK)
        tick(t2Det, 14, 50.0, 3.2, BSportType.BIKE, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, monoMs = 14_000L)
        assertEquals("T2 single tick after 5_000L ms gap must not latch RUN", BSportType.BIKE, t2Det.currentEstablishedPreDriveSport)
        for (sec in 15..17) tick(t2Det, sec, 50.0 + (sec - 14) * 3.2, 3.2, BSportType.BIKE, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true)
        assertEquals(BSportType.BIKE, t2Det.currentEstablishedPreDriveSport)
        tick(t2Det, 18, 60.0, 0.0, BSportType.BIKE, PhoneCarriageMode.STATIONARY, isPaused = true)
        for (sec in 19..23) tick(t2Det, sec, 60.0 + (sec - 18) * 3.2, 3.2, BSportType.BIKE, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true)
        assertEquals("Pause must reset T2 footstrike dwell", BSportType.BIKE, t2Det.currentEstablishedPreDriveSport)
        tick(t2Det, 24, 80.0, 3.2, BSportType.BIKE, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true)
        assertEquals(BSportType.RUN, t2Det.currentEstablishedPreDriveSport)

        // 4. isUserSportLocked == true skips footstrike establishedPreDriveSport mutation while still vetoing driving
        val lockDet = VehicleDrivingDetector()
        for (sec in 0..4) tick(lockDet, sec, sec * 5.0, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, isLocked = true)
        for (sec in 5..30) {
            assertNull(tick(lockDet, sec, 25.0 + (sec - 4) * 14.0, 14.0, BSportType.BIKE, PhoneCarriageMode.UNKNOWN, footstrike = true, isLocked = true))
        }
        assertEquals(BSportType.BIKE, lockDet.currentEstablishedPreDriveSport)
    }

    // REQ-FIL-059.7 / TST-FIL-059.7 (ATT-10469): >= 30 s post-arm sub-ceiling corroborated cycling recovers RUN -> BIKE
    // (after 5_000L ms gap & across cycling-conflicted blip) while < 30 s pull-out, pause, lock, & >= 7.5 m/s coasting stay RUN.
    @Tst("TST-FIL-059.7")
    @Test
    fun corroboratedSubCeilingCycling_recoversFromRunLatchWhilePreservingRunToCarCoasting_tstFil059_7() {
        // 1. Prior RUN -> 5_000L ms gap -> 30 s post-arm cycling (with 1 cycling-conflicted blip held) -> BIKE & 0 events
        val recDet = VehicleDrivingDetector()
        var dist = 0.0; var alt = 500.0
        for (sec in 0..14) {
            tick(recDet, sec, dist, 3.1, BSportType.RUN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, altM = alt)
            dist += 3.1
        }
        for (sec in 15..19) tick(recDet, sec, dist, 0.0, BSportType.RUN, PhoneCarriageMode.STATIONARY, altM = alt)
        assertNotNull(recDet.pendingPreDriveExitAnchor)
        tick(recDet, 24, dist, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt, monoMs = 24_000L)
        dist += 5.0
        assertEquals(BSportType.RUN, recDet.currentEstablishedPreDriveSport)
        for (sec in 25..39) {
            tick(recDet, sec, dist, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt); dist += 5.0
        }
        // Single-tick cycling-conflicted footstrike blip at 3.8 m/s (held without resetting or advancing recovery)
        tick(recDet, 40, dist, 3.8, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, footstrike = true, altM = alt); dist += 3.8
        for (sec in 41..54) {
            tick(recDet, sec, dist, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt); dist += 5.0
        }
        assertEquals("At 29 s post-arm (5 s gap not credited), must still be RUN", BSportType.RUN, recDet.currentEstablishedPreDriveSport)
        tick(recDet, 55, dist, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt); dist += 5.0
        assertEquals(BSportType.BIKE, recDet.currentEstablishedPreDriveSport)
        assertNull("Recovery to BIKE must clear stale preDriveExitAnchor", recDet.pendingPreDriveExitAnchor)
        for (sec in 56..85) {
            assertNull("Post-recovery 29.5 km/h downhill cycling must emit 0 events (t=$sec)",
                tick(recDet, sec, dist, 8.2, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK, altM = alt, slopePct = -2.4))
            dist += 8.2; alt -= 8.2 * 0.024
        }

        // 2. < 30 s (20 s) urban car pull-out before 11.1 m/s car drive -> preserves RUN & emits RUN_EXCEEDED_SPEED_CEILING
        val carDet = VehicleDrivingDetector()
        dist = 0.0
        for (sec in 0..19) {
            tick(carDet, sec, dist, 3.2, BSportType.RUN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true, gyroRms = 1.4, impactRms = 3.0)
            dist += 3.2
        }
        for (sec in 20..29) tick(carDet, sec, dist, 0.0, BSportType.RUN, PhoneCarriageMode.STATIONARY)
        for (sec in 30..49) {
            assertNull(tick(carDet, sec, dist, 5.5, BSportType.BIKE, PhoneCarriageMode.BIKE_HANDLEBAR, gyroRms = 0.15, impactRms = 0.35))
            dist += 5.5
        }
        assertEquals(BSportType.RUN, carDet.currentEstablishedPreDriveSport)
        var emitted: VehicleDrivingEvent? = null
        for (sec in 50..72) {
            val ev = tick(carDet, sec, dist, 11.1, BSportType.BIKE, PhoneCarriageMode.BIKE_HANDLEBAR, gyroRms = 0.15, impactRms = 0.35)
            if (ev != null) emitted = ev
            dist += 11.1
        }
        assertNotNull("Expected RUN_EXCEEDED_SPEED_CEILING after < 30 s pull-out", emitted)
        assertEquals(VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING, emitted!!.triggerReason)
        assertEquals(19, emitted.preDriveExitAnchor.activeTimeS)

        // 3. Pause resets recovery dwell (20 s + pause + 20 s stays RUN) & user-locked RUN blocks recovery
        val pauseDet = VehicleDrivingDetector()
        for (sec in 0..9) tick(pauseDet, sec, sec * 3.0, 3.0, BSportType.RUN, PhoneCarriageMode.RUN_WAIST_HIP, footstrike = true)
        for (sec in 10..29) tick(pauseDet, sec, 30.0 + (sec - 9) * 5.0, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK)
        tick(pauseDet, 30, 130.0, 0.0, BSportType.BIKE, PhoneCarriageMode.STATIONARY, isPaused = true)
        for (sec in 31..50) tick(pauseDet, sec, 130.0 + (sec - 30) * 5.0, 5.0, BSportType.BIKE, PhoneCarriageMode.BIKE_JERSEY_BACK)
        assertEquals("Pause must reset bikeRecoveryFromRunMs", BSportType.RUN, pauseDet.currentEstablishedPreDriveSport)

        val lockedDet = VehicleDrivingDetector()
        for (sec in 0..5) tick(lockedDet, sec, sec * 3.0, 3.0, BSportType.RUN, PhoneCarriageMode.RUN_WAIST_HIP, isLocked = true)
        for (sec in 6..45) tick(lockedDet, sec, 18.0 + (sec - 5) * 5.0, 5.0, BSportType.RUN, PhoneCarriageMode.BIKE_JERSEY_BACK, isLocked = true)
        assertEquals("User-locked RUN must stay RUN", BSportType.RUN, lockedDet.currentEstablishedPreDriveSport)
    }
}
