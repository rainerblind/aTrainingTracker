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
}
