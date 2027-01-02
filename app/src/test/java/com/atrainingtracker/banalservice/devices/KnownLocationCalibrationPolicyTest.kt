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

import com.atrainingtracker.banalservice.devices.KnownLocationCalibrationPolicy.RejectionReason
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [KnownLocationCalibrationPolicy] covering boundary thresholds,
 * GNSS accuracy gating, unlocked DEM consistency, mid-workout drift envelope, Haversine math,
 * and empirical replay of all 3 Pixel 10 sessions (REQ-FIL-051, TST-FIL-051.1, TST-FIL-051.3).
 */
// Linked test specs: TST-FIL-051, TST-FIL-051.1, TST-FIL-051.3
class KnownLocationCalibrationPolicyTest {

    @Test
    fun testProximityBoundaries_tightRadiusAndSmallGeofenceCap_tstFil051_1() {
        val atCap = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 30.0,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER
        )
        assertTrue(atCap.shouldCalibrate)
        assertEquals(RejectionReason.NONE, atCap.reason)
        assertEquals(30.0, atCap.effectiveCalibrationRadiusMeters, 0.001)

        val justOutsideCap = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 30.1,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER
        )
        assertFalse(justOutsideCap.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, justOutsideCap.reason)
        assertEquals(30.0, justOutsideCap.effectiveCalibrationRadiusMeters, 0.001)

        // User-configured small geofence radius (< 30 m) is respected as tighter cap
        val insideSmallRadius = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 15.0,
            geofenceRadiusMeters = 15,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER
        )
        assertTrue(insideSmallRadius.shouldCalibrate)
        assertEquals(15.0, insideSmallRadius.effectiveCalibrationRadiusMeters, 0.001)

        val outsideSmallRadius = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 15.1,
            geofenceRadiusMeters = 15,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER
        )
        assertFalse(outsideSmallRadius.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, outsideSmallRadius.reason)

        // Invalid radius / distance guards
        assertEquals(
            RejectionReason.INVALID_GEOFENCE_RADIUS,
            KnownLocationCalibrationPolicy.evaluate(0.0, 0, 5.0, 438.0, true, ElevationSource.MANUAL_USER).reason
        )
        assertEquals(
            RejectionReason.INVALID_GEOFENCE_RADIUS,
            KnownLocationCalibrationPolicy.evaluate(0.0, -50, 5.0, 438.0, true, ElevationSource.MANUAL_USER).reason
        )
        assertEquals(
            RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY,
            KnownLocationCalibrationPolicy.evaluate(-1.0, 200, 5.0, 438.0, true, ElevationSource.MANUAL_USER).reason
        )
        assertEquals(
            RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY,
            KnownLocationCalibrationPolicy.evaluate(Double.NaN, 200, 5.0, 438.0, true, ElevationSource.MANUAL_USER).reason
        )
    }

    @Test
    fun testGnssAccuracyBoundaries_trustedVsCoarseNullZeroNan_tstFil051_1() {
        assertTrue(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(15.0))
        assertTrue(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(0.1))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(15.1))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(null))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(0.0))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(-3.0))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(Double.NaN))
        assertFalse(KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(Double.POSITIVE_INFINITY))

        val atLimit = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 5.0,
            geofenceRadiusMeters = 200,
            accuracyMeters = 15.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER
        )
        assertTrue(atLimit.shouldCalibrate)

        for (badAcc in listOf<Double?>(null, 0.0, -1.0, 15.1, 25.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val res = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 2.8,
                geofenceRadiusMeters = 300,
                accuracyMeters = badAcc,
                referenceAltitudeMeters = 438.0,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER
            )
            assertFalse("Accuracy $badAcc must be rejected", res.shouldCalibrate)
            assertEquals(RejectionReason.UNTRUSTED_GNSS_ACCURACY, res.reason)
        }
    }

    @Test
    fun testAltitudePhysicalBounds_tstFil051_1() {
        for (badAlt in listOf(-500.0, -600.0, 9000.0, 9500.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val res = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 2.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = badAlt,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER
            )
            assertFalse("Altitude $badAlt must be rejected", res.shouldCalibrate)
            assertEquals(RejectionReason.INVALID_ALTITUDE, res.reason)
        }
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 2.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = -499.9,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER
            ).shouldCalibrate
        )
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 2.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 8999.9,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER
            ).shouldCalibrate
        )
    }

    @Test
    fun testUnlockedDemConsistencyGuard_vsLockedManualUserAuthority_tstFil051_1() {
        // Unlocked within 15.0 m -> allowed
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 10.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 450.0,
                isLocked = false,
                elevationSource = ElevationSource.AUTO_LEARNED,
                localDemAltitudeMeters = 435.0
            ).shouldCalibrate
        )

        // Unlocked > 15.0 m (both AUTO_LEARNED and null source) -> rejected
        for (src in listOf<ElevationSource?>(ElevationSource.AUTO_LEARNED, ElevationSource.LEGACY_RAW, null)) {
            val res = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 10.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 452.0,
                isLocked = false,
                elevationSource = src,
                localDemAltitudeMeters = 435.0
            )
            assertFalse("Unlocked source=$src with 17m DEM mismatch must be rejected", res.shouldCalibrate)
            assertEquals(RejectionReason.UNLOCKED_DEM_MISMATCH, res.reason)
        }

        // Locked or MANUAL_USER -> authoritative despite 17m DEM difference (REQ-DAT-007)
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 10.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 452.0,
                isLocked = true,
                elevationSource = ElevationSource.INTERNET_DEM,
                localDemAltitudeMeters = 435.0
            ).shouldCalibrate
        )
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 10.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 452.0,
                isLocked = false,
                elevationSource = ElevationSource.MANUAL_USER,
                localDemAltitudeMeters = 435.0
            ).shouldCalibrate
        )
    }

    @Test
    fun testMidWorkoutDriftEnvelope_andUncalibratedReadyBypasses_tstFil051_1() {
        assertEquals(10.0, KnownLocationCalibrationPolicy.maxMidWorkoutAutoDeltaMeters(-1L), 0.001)
        assertEquals(10.0, KnownLocationCalibrationPolicy.maxMidWorkoutAutoDeltaMeters(0L), 0.001)
        assertEquals(17.5, KnownLocationCalibrationPolicy.maxMidWorkoutAutoDeltaMeters(1_800_000L), 0.001)
        assertEquals(25.0, KnownLocationCalibrationPolicy.maxMidWorkoutAutoDeltaMeters(3_600_000L), 0.001)
        assertEquals(30.0, KnownLocationCalibrationPolicy.maxMidWorkoutAutoDeltaMeters(7_200_000L), 0.001)

        // Active workout, already calibrated, 20 min elapsed -> envelope = 15.0 m
        val weatherDriftOk = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 5.0,
            geofenceRadiusMeters = 300,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 434.0,
            elapsedSinceLastCalibrationMs = 1_200_000L
        )
        assertTrue(weatherDriftOk.shouldCalibrate)

        val implausibleJump = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 15.0,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 470.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 440.0,
            elapsedSinceLastCalibrationMs = 1_200_000L
        )
        assertFalse(implausibleJump.shouldCalibrate)
        assertEquals(RejectionReason.IMPLAUSIBLE_MID_WORKOUT_DELTA, implausibleJump.reason)

        // Initial uncalibrated startup allows full +/-60 m QNH offset
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 2.8,
                geofenceRadiusMeters = 300,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 438.0,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER,
                isActiveWorkout = true,
                isAlreadyCalibrated = false,
                currentCalibratedAltitudeMeters = 378.0,
                elapsedSinceLastCalibrationMs = -1L
            ).shouldCalibrate
        )

        // READY mode (not active workout) allows arbitrary elevation change (e.g. drove to trailhead)
        assertTrue(
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 5.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 1200.0,
                isLocked = true,
                elevationSource = ElevationSource.MANUAL_USER,
                isActiveWorkout = false,
                isAlreadyCalibrated = true,
                currentCalibratedAltitudeMeters = 438.0,
                elapsedSinceLastCalibrationMs = 60_000L
            ).shouldCalibrate
        )
    }

    @Test
    fun testHaversineDistanceMeters_matchesGeodesicAndGuardsNonFinite_tstFil051_1() {
        assertEquals(0.0, KnownLocationCalibrationPolicy.haversineDistanceMeters(48.65, 9.06, 48.65, 9.06), 1e-6)
        // 0.001 deg latitude ~= 111.195 m
        val latStep = KnownLocationCalibrationPolicy.haversineDistanceMeters(48.650, 9.06, 48.651, 9.06)
        assertEquals(111.195, latStep, 0.2)
        // Non-finite guard
        assertTrue(KnownLocationCalibrationPolicy.haversineDistanceMeters(Double.NaN, 9.06, 48.65, 9.06).isInfinite())
    }

    @Test
    fun testEmpiricalThreePixel10SessionsReplay_zeroRimCalibrationsAndCenterPreserved_tstFil051_3() {
        // Common start at 'Zu Hause' (d = 2.8 m, radius = 300 m, alt = 438.0 m, DEM = 438.0 m)
        val homeStart = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 2.8,
            geofenceRadiusMeters = 300,
            accuracyMeters = 4.5,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER,
            localDemAltitudeMeters = 438.0,
            isActiveWorkout = true,
            isAlreadyCalibrated = false
        )
        assertTrue("Zu Hause center start must calibrate", homeStart.shouldCalibrate)

        // Session 1 (2026-11-26_162202, Short Run): t=765s rim graze at 'Straße Ohne Straßennamen' (d=198.5m, r=200m, alt=452m, DEM=435m)
        val runRim = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 198.5,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 452.0,
            isLocked = false,
            elevationSource = ElevationSource.INTERNET_DEM,
            localDemAltitudeMeters = 435.0,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 421.0,
            elapsedSinceLastCalibrationMs = 765_000L
        )
        assertFalse(runRim.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, runRim.reason)

        // Session 1 & 2 return: 'Zu Hause' outer rim re-entry (d=295.0m, r=300m) must NOT fire prematurely
        val homeRimReturn = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 295.0,
            geofenceRadiusMeters = 300,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 438.0,
            isLocked = true,
            elevationSource = ElevationSource.MANUAL_USER,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 440.0,
            elapsedSinceLastCalibrationMs = 2_528_000L
        )
        assertFalse(homeRimReturn.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, homeRimReturn.reason)

        // Session 2 (2026-11-25_223826, Evening Walk): t=1308s 'Silcherstraße' (d=199.7m, r=200m, alt=441m, DEM=444m)
        val walkRim = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 199.7,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 441.0,
            isLocked = false,
            elevationSource = ElevationSource.INTERNET_DEM,
            localDemAltitudeMeters = 444.0,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 451.0,
            elapsedSinceLastCalibrationMs = 1_308_000L
        )
        assertFalse(walkRim.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, walkRim.reason)

        // Session 3 (2026-11-26_060303, Bakery Tour): t=54s 'Böblinger Straße' (d=197.4m) & t=142s 'Bahnhofstraße' (d=199.6m)
        val bakeryRim1 = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 197.4,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 435.0,
            isLocked = false,
            elevationSource = ElevationSource.INTERNET_DEM,
            localDemAltitudeMeters = 438.0,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 438.5,
            elapsedSinceLastCalibrationMs = 54_000L
        )
        assertFalse(bakeryRim1.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, bakeryRim1.reason)

        val bakeryRim2 = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 199.6,
            geofenceRadiusMeters = 200,
            accuracyMeters = 5.0,
            referenceAltitudeMeters = 448.0,
            isLocked = false,
            elevationSource = ElevationSource.INTERNET_DEM,
            localDemAltitudeMeters = 442.0,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 444.4,
            elapsedSinceLastCalibrationMs = 142_000L
        )
        assertFalse(bakeryRim2.shouldCalibrate)
        assertEquals(RejectionReason.OUTSIDE_CALIBRATION_PROXIMITY, bakeryRim2.reason)
    }

    @Test
    @Tst("TST-FIL-104.1")
    fun testMidWorkoutNonAuthoritativeBlocked_vsLockedManualAndUncalibratedAllowed_tstFil104_1() {
        // 1. All 4 mid-run unlocked INTERNET_DEM sites from 2026-12-29_121601 (d <= 30 m, acc <= 15 m) MUST be rejected
        //    with NON_AUTHORITATIVE_MID_WORKOUT when isActiveWorkout && isAlreadyCalibrated, even if DEM also disagrees.
        data class MidRunSite(val name: String, val d: Double, val acc: Double, val refAlt: Double, val curAlt: Double, val demAlt: Double, val elapsedMs: Long)
        val unlockedSites = listOf(
            MidRunSite("Pulsweg", 25.7, 6.0, 442.0, 436.88, 439.1, 205_000L),
            MidRunSite("Hanns-Klemm-Straße", 28.9, 11.7, 469.0, 464.98, 450.0, 1_809_000L), // >15m DEM diff still returns NON_AUTHORITATIVE_MID_WORKOUT
            MidRunSite("Carl-Zeiss-Straße", 29.7, 13.8, 459.0, 455.56, 452.0, 1_924_000L),
            MidRunSite("Schönaich Roter Berg", 23.9, 8.0, 444.0, 448.04, 446.0, 2_632_000L)
        )
        for (site in unlockedSites) {
            val res = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = site.d,
                geofenceRadiusMeters = 200,
                accuracyMeters = site.acc,
                referenceAltitudeMeters = site.refAlt,
                isLocked = false,
                elevationSource = ElevationSource.INTERNET_DEM,
                localDemAltitudeMeters = site.demAlt,
                isActiveWorkout = true,
                isAlreadyCalibrated = true,
                currentCalibratedAltitudeMeters = site.curAlt,
                elapsedSinceLastCalibrationMs = site.elapsedMs
            )
            assertFalse("${site.name} must NOT hard-recalibrate mid-workout", res.shouldCalibrate)
            assertEquals("${site.name} must return NON_AUTHORITATIVE_MID_WORKOUT", RejectionReason.NON_AUTHORITATIVE_MID_WORKOUT, res.reason)
        }

        // 2. Non-authoritative sources (AUTO_LEARNED, LEGACY_RAW, null) blocked even when currentCalibratedAltitudeMeters == null
        for (src in listOf<ElevationSource?>(ElevationSource.AUTO_LEARNED, ElevationSource.LEGACY_RAW, null)) {
            val res = KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 5.0,
                geofenceRadiusMeters = 200,
                accuracyMeters = 5.0,
                referenceAltitudeMeters = 450.0,
                isLocked = false,
                elevationSource = src,
                localDemAltitudeMeters = 450.0,
                isActiveWorkout = true,
                isAlreadyCalibrated = true,
                currentCalibratedAltitudeMeters = null,
                elapsedSinceLastCalibrationMs = 600_000L
            )
            assertFalse("Unlocked source=$src must be rejected mid-workout even with null currentAlt", res.shouldCalibrate)
            assertEquals(RejectionReason.NON_AUTHORITATIVE_MID_WORKOUT, res.reason)
        }

        // 3. Criterion 2: Authoritative locked OR MANUAL_USER sites remain permitted mid-workout within weather-drift envelope
        val lockedMidRun = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 10.0,
            geofenceRadiusMeters = 300,
            accuracyMeters = 6.0,
            referenceAltitudeMeters = 435.0,
            isLocked = true,
            elevationSource = ElevationSource.INTERNET_DEM,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 438.0,
            elapsedSinceLastCalibrationMs = 1_800_000L
        )
        assertTrue("Locked site within drift envelope must remain permitted mid-workout", lockedMidRun.shouldCalibrate)
        assertEquals(RejectionReason.NONE, lockedMidRun.reason)

        val manualMidRun = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 10.0,
            geofenceRadiusMeters = 300,
            accuracyMeters = 6.0,
            referenceAltitudeMeters = 435.0,
            isLocked = false,
            elevationSource = ElevationSource.MANUAL_USER,
            isActiveWorkout = true,
            isAlreadyCalibrated = true,
            currentCalibratedAltitudeMeters = 438.0,
            elapsedSinceLastCalibrationMs = 1_800_000L
        )
        assertTrue("MANUAL_USER site within drift envelope must remain permitted mid-workout", manualMidRun.shouldCalibrate)
        assertEquals(RejectionReason.NONE, manualMidRun.reason)

        // 4. Uncalibrated startup & READY standby unlocked sites remain permitted when local DEM agrees (and blocked when >15m off)
        assertTrue(
            "Uncalibrated startup at unlocked site agreeing with DEM must remain permitted",
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 8.0, geofenceRadiusMeters = 200, accuracyMeters = 5.0,
                referenceAltitudeMeters = 442.0, isLocked = false, elevationSource = ElevationSource.INTERNET_DEM,
                localDemAltitudeMeters = 440.0, isActiveWorkout = true, isAlreadyCalibrated = false
            ).shouldCalibrate
        )
        assertTrue(
            "READY standby at unlocked site agreeing with DEM must remain permitted",
            KnownLocationCalibrationPolicy.evaluate(
                distanceMeters = 8.0, geofenceRadiusMeters = 200, accuracyMeters = 5.0,
                referenceAltitudeMeters = 442.0, isLocked = false, elevationSource = ElevationSource.INTERNET_DEM,
                localDemAltitudeMeters = 440.0, isActiveWorkout = false, isAlreadyCalibrated = true
            ).shouldCalibrate
        )
        val uncalibratedDemMismatch = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = 8.0, geofenceRadiusMeters = 200, accuracyMeters = 5.0,
            referenceAltitudeMeters = 469.0, isLocked = false, elevationSource = ElevationSource.INTERNET_DEM,
            localDemAltitudeMeters = 450.0, isActiveWorkout = true, isAlreadyCalibrated = false
        )
        assertFalse(uncalibratedDemMismatch.shouldCalibrate)
        assertEquals(RejectionReason.UNLOCKED_DEM_MISMATCH, uncalibratedDemMismatch.reason)
    }
}
