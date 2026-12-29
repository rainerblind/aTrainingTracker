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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure-JVM unit tests for [CanopyHeadingRecoveryHelper] covering post-stop carriage transitions,
 * sustained 3/4-element antipodal-safe `ROTVEC` orientation shifts, two-tier cadence-backed canopy
 * fallback, and pre-EKF measured-ENU canopy chord heading/speed estimation (`REQ-FIL-078`, `TST-FIL-078`).
 */
class CanopyHeadingRecoveryHelperTest {

    private fun yawQuat4(yawDeg: Double, flipSign: Boolean = false): FloatArray {
        val half = Math.toRadians(yawDeg) * 0.5
        val s = if (flipSign) -1.0 else 1.0
        return floatArrayOf(0f, 0f, (s * sin(half)).toFloat(), (s * cos(half)).toFloat())
    }

    private fun yawQuat3(yawDeg: Double): FloatArray {
        val half = Math.toRadians(yawDeg) * 0.5
        return floatArrayOf(0f, 0f, sin(half).toFloat())
    }

    @Test
    @Tst("TST-FIL-078.1")
    fun carriageTransitionAndSustainedRotVecShift_unlockHeadingWhileExcludingOscillatingModes_tstFil078_1() {
        val helper = CanopyHeadingRecoveryHelper()

        // 1. Carriage transition: STATIONARY -> RUN_WAIST_HIP and WALKING_TRANSITION -> BIKE_HANDLEBAR trigger unlock
        assertFalse(helper.observeCarriageMode(PhoneCarriageMode.STATIONARY))
        assertTrue(helper.observeCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP))
        assertFalse("Same mode must not re-trigger", helper.observeCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP))
        assertFalse(helper.observeCarriageMode(PhoneCarriageMode.WALKING_TRANSITION))
        assertTrue(helper.observeCarriageMode(PhoneCarriageMode.BIKE_HANDLEBAR))

        // 2. Invalid / NaN / zero-norm quaternions must be rejected safely
        assertFalse(helper.recordRotationVectorAndCheckShift(floatArrayOf(0f, 0f, 0f, 0f), PhoneCarriageMode.RUN_WAIST_HIP, 1_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(floatArrayOf(Float.NaN, 0f, 0f, 1f), PhoneCarriageMode.RUN_WAIST_HIP, 1_500L))
        assertFalse(helper.recordRotationVectorAndCheckShift(floatArrayOf(0f, 0f), PhoneCarriageMode.RUN_WAIST_HIP, 2_000L))

        // 3. Sustained >= 60 deg 3-element & antipodal-flipped 4-element ROTVEC shift in RUN_WAIST_HIP unlocks + 3 s debounce
        helper.reset()
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat3(0.0), PhoneCarriageMode.RUN_WAIST_HIP, 1_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0, flipSign = true), PhoneCarriageMode.RUN_WAIST_HIP, 1_500L))
        // Still at 0 deg (antipodal -q must compute 0 deg angle, NOT 360 deg)
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0, flipSign = false), PhoneCarriageMode.RUN_WAIST_HIP, 2_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0, flipSign = true), PhoneCarriageMode.RUN_WAIST_HIP, 3_000L))
        // Now rotate by +90 deg vs [800..1500] ms (t=2000) and [1700..2600] ms (t=1500) -> unlocks once + 3 s debounce
        assertTrue(
            "Sustained 90 deg orientation shift in RUN_WAIST_HIP must unlock heading",
            helper.recordRotationVectorAndCheckShift(yawQuat4(90.0, flipSign = true), PhoneCarriageMode.RUN_WAIST_HIP, 3_500L)
        )
        // Within 3 s debounce window must NOT re-fire
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(180.0, flipSign = false), PhoneCarriageMode.RUN_WAIST_HIP, 4_500L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(180.0), PhoneCarriageMode.RUN_WAIST_HIP, 5_500L))

        // 4. Handling shift during STATIONARY latches pending unlock until resuming RUN_WAIST_HIP
        helper.reset()
        helper.observeCarriageMode(PhoneCarriageMode.STATIONARY)
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0), PhoneCarriageMode.STATIONARY, 1_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0), PhoneCarriageMode.STATIONARY, 2_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(120.0), PhoneCarriageMode.STATIONARY, 3_000L))
        assertFalse(
            "Shift during STATIONARY latches instead of unlocking while stopped",
            helper.recordRotationVectorAndCheckShift(yawQuat4(120.0), PhoneCarriageMode.STATIONARY, 4_000L)
        )
        assertTrue("Resuming RUN_WAIST_HIP consumes latched handling shift", helper.observeCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP))

        // 5. Oscillating modes (BIKE_FRONT_POCKET, RUN_BICEP_ARM, RUN_HANDHELD), > 3 s gaps, & backward ts clear ring
        helper.reset()
        for (oscMode in listOf(PhoneCarriageMode.BIKE_FRONT_POCKET, PhoneCarriageMode.RUN_BICEP_ARM, PhoneCarriageMode.RUN_HANDHELD)) {
            assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0), oscMode, 1_000L))
            assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(120.0), oscMode, 2_000L))
            assertFalse("Oscillating mode $oscMode must never trigger unlock", helper.recordRotationVectorAndCheckShift(yawQuat4(120.0), oscMode, 3_000L))
        }
        helper.reset()
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0), PhoneCarriageMode.RUN_WAIST_HIP, 1_000L))
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(0.0), PhoneCarriageMode.RUN_WAIST_HIP, 2_000L))
        // > 3 s gap clears ring so 90 deg jump after gap does not trigger immediately
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(90.0), PhoneCarriageMode.RUN_WAIST_HIP, 6_000L))
        // Backward timestamp clears ring safely
        assertFalse(helper.recordRotationVectorAndCheckShift(yawQuat4(90.0), PhoneCarriageMode.RUN_WAIST_HIP, 5_000L))
        helper.reset()
        assertFalse(helper.observeCarriageMode(PhoneCarriageMode.RUN_WAIST_HIP))
    }

    @Test
    @Tst("TST-FIL-078.2")
    fun twoTierCanopyFallback_selectsFreshGnssFusedOrRelaxedRawGpsAndBlocksIndoorStationary_tstFil078_2() {
        val helper = CanopyHeadingRecoveryHelper()
        val lat0 = 48.72; val lon0 = 9.05

        // First 2 degraded raw fixes (< 3 consecutive) must NOT activate canopy fallback
        helper.recordFallbackFusedFix(lat0 + 0.0001, lon0, speedMps = 2.6, accuracyMeters = 5.0, timestampMs = 2_000L)
        val r1 = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 35.0, timestampMs = 1_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 84.0, hasActiveRunFootstrike = true
        )
        assertFalse(r1.isCanopyFallbackActive)
        val r2 = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 38.0, timestampMs = 2_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 84.0, hasActiveRunFootstrike = true
        )
        assertFalse(r2.isCanopyFallbackActive)

        // 3rd consecutive degraded fix (even acc = 56.6 m > 50 m raw GPS spike!) selects Tier-1 fresh GNSS_FUSED
        helper.recordFallbackFusedFix(lat0 + 0.0002, lon0 + 0.0001, speedMps = 2.7, accuracyMeters = 5.5, timestampMs = 2_800L)
        val tier1 = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 56.6, timestampMs = 3_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 84.0, hasActiveRunFootstrike = false
        )
        assertTrue("Tier 1 must activate on 3rd degraded fix even when raw GPS is 56.6 m", tier1.isCanopyFallbackActive)
        assertTrue("Tier 1 must select GNSS_FUSED position", tier1.useFusedPosition)
        assertEquals("effAcc = max(12.0, 2*5.5) = 12.0 m", 12.0, tier1.effAccuracyMeters, 1e-6)
        assertEquals(lat0 + 0.0002, tier1.effLat, 1e-9)
        assertEquals(2.7, tier1.fallbackSpeedMps, 1e-9)

        // Larger GNSS_FUSED acc = 8.0 m -> effAcc = 16.0 m
        helper.recordFallbackFusedFix(lat0 + 0.0003, lon0 + 0.0002, speedMps = 2.6, accuracyMeters = 8.0, timestampMs = 3_900L)
        val tier1Wide = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 40.0, timestampMs = 4_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = Double.NaN, hasActiveRunFootstrike = true
        )
        assertTrue(tier1Wide.isCanopyFallbackActive && tier1Wide.useFusedPosition)
        assertEquals(16.0, tier1Wide.effAccuracyMeters, 1e-6)

        // Bounded live HAL delivery-skew (-50 ms lead: fusedTs > rawTs) MUST still accept Tier-1 GNSS_FUSED
        helper.recordFallbackFusedFix(lat0 + 0.0004, lon0 + 0.0003, speedMps = 2.6, accuracyMeters = 5.0, timestampMs = 4_550L)
        val tier1LeadOk = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 38.0, timestampMs = 4_500L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 84.0, hasActiveRunFootstrike = true
        )
        assertTrue("Small -50 ms HAL delivery lead must be accepted as Tier-1 GNSS_FUSED", tier1LeadOk.isCanopyFallbackActive && tier1LeadOk.useFusedPosition)

        // Excessive future skew (-1000 ms lead > 500 ms cap) MUST reject Tier-1 GNSS_FUSED and fall back to Tier 2
        helper.recordFallbackFusedFix(lat0 + 0.0005, lon0 + 0.0004, speedMps = 2.6, accuracyMeters = 5.0, timestampMs = 5_800L)
        val tier1LeadReject = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 38.0, timestampMs = 4_800L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 84.0, hasActiveRunFootstrike = true
        )
        assertTrue("Tier 2 must remain active when future-skewed GNSS_FUSED is rejected", tier1LeadReject.isCanopyFallbackActive)
        assertFalse("Excessive -1000 ms future skew must NOT use GNSS_FUSED", tier1LeadReject.useFusedPosition)

        // Stale GNSS_FUSED (> 2.5 s old) falls back to Tier 2 relaxed raw GPS (<= 50 m)
        val tier2 = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 45.0, timestampMs = 9_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 82.0, hasActiveRunFootstrike = true
        )
        assertTrue("Tier 2 must activate when GNSS_FUSED is stale and raw GPS <= 50 m", tier2.isCanopyFallbackActive)
        assertFalse("Tier 2 must not use stale fused position", tier2.useFusedPosition)
        assertEquals(UnicycleOdometryEkf.CANOPY_RELAXED_MAX_ACCURACY_METERS, tier2.maxPositionAccuracyMeters, 1e-6)

        // Indoor / stationary / walking / wheel-stopped / accel-at-rest / low-cadence MUST block fallback
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 9_000L, isStationary = true, isStationaryByClassifier = false, isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 9_500L, isStationary = false, isStationaryByClassifier = true, isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 10_000L, isStationary = false, isStationaryByClassifier = false, isIndoorMode = true, isWheelStationary = false, isAccelAtRest = false, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 10_500L, isStationary = false, isStationaryByClassifier = false, isIndoorMode = false, isWheelStationary = true, isAccelAtRest = false, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 11_000L, isStationary = false, isStationaryByClassifier = false, isIndoorMode = false, isWheelStationary = false, isAccelAtRest = true, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 11_500L, isStationary = false, isStationaryByClassifier = false, isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false, activeMode = PhoneCarriageMode.WALKING_TRANSITION, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true).isCanopyFallbackActive)
        assertFalse(helper.evaluateCanopyFallback(lat0, lon0, 35.0, 12_000L, isStationary = false, isStationaryByClassifier = false, isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false, activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 40.0, hasActiveRunFootstrike = false).isCanopyFallbackActive)

        // Open-sky fix (<= 20 m) resets consecutive degraded counter and stays dormant
        val openSky = helper.evaluateCanopyFallback(
            lat0, lon0, rawAccuracyMeters = 6.0, timestampMs = 13_000L, isStationary = false, isStationaryByClassifier = false,
            isIndoorMode = false, isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.RUN_WAIST_HIP, imuCadenceStridesPerMin = 85.0, hasActiveRunFootstrike = true
        )
        assertFalse(openSky.isCanopyFallbackActive)
    }

    @Test
    @Tst("TST-FIL-078.2")
    fun directedCanopyChordHeading_seedsUnanchored150DegTurnAndUpdatesAnchoredHeading_tstFil078_2() {
        val helper = CanopyHeadingRecoveryHelper()
        // ENU atan2(dN, dE): bearing 150 deg SE -> East = +sin(150)=+0.5, North = +cos(150)=-0.866 -> enuRad = -60 deg
        val bearingSeRad = Math.toRadians(150.0)
        val expectedEnuRad = Math.toRadians(-60.0)
        val speed = 2.6

        // 1. Unanchored Tier-2 measured-ENU progression SE (150 deg) over 10 s -> emits seedHeadingRad + canopySpeedMps
        var seeded: CanopyChordResult? = null
        for (sec in 0..10) {
            val res = helper.recordMeasuredEnuAndEvaluateCanopyChord(
                effEastM = sec * speed * sin(bearingSeRad),
                effNorthM = sec * speed * cos(bearingSeRad),
                effAccuracyMeters = 25.0,
                timestampMs = 1_000L + sec * 1_000L,
                isCanopyActive = true,
                isStationary = false,
                isIndoorMode = false,
                hasAnchoredHeading = false,
                useFusedPosition = false,
                hasBaselineEst = false,
                wheelSuppresses6B = false
            )
            if (res.seedHeadingRad != null) seeded = res
        }
        assertNotNull("Unanchored 150 deg canopy progression must emit seedHeadingRad", seeded)
        val dSeed = seeded!!.seedHeadingRad!! - expectedEnuRad
        val seedErr = abs(kotlin.math.atan2(sin(dSeed), cos(dSeed)))
        assertTrue("Seed heading must match ENU -60 deg (150 deg SE) within 5 deg (err=${Math.toDegrees(seedErr)} deg)", seedErr < Math.toRadians(5.0))
        assertNotNull("Tier-2 canopy chord must emit canopySpeedMps", seeded.canopySpeedMps)
        assertTrue("Tier-2 canopy chord speed must be ~2.6 m/s (was ${seeded.canopySpeedMps})", seeded.canopySpeedMps!! in 2.2..3.0)

        // 2. Anchored Tier-1 progression emits anchoredUpdateHeadingRad (after accumulating >= 10 m) & suppresses canopySpeedMps
        var anchored: CanopyChordResult? = null
        for (sec in 11..16) {
            val res = helper.recordMeasuredEnuAndEvaluateCanopyChord(
                effEastM = sec * speed * sin(bearingSeRad),
                effNorthM = sec * speed * cos(bearingSeRad),
                effAccuracyMeters = 12.0,
                timestampMs = 1_000L + sec * 1_000L,
                isCanopyActive = true,
                isStationary = false,
                isIndoorMode = false,
                hasAnchoredHeading = true,
                useFusedPosition = true,
                hasBaselineEst = false,
                wheelSuppresses6B = false
            )
            if (res.anchoredUpdateHeadingRad != null) anchored = res
        }
        assertNotNull("Anchored canopy chord must emit anchoredUpdateHeadingRad", anchored)
        assertNull("Tier-1 fused position must suppress Tier-2 canopySpeedMps", anchored!!.canopySpeedMps)

        // clearCleanSkyChordAnchor() MUST preserve canopy chord ring (does not wipe chSize)
        helper.clearCleanSkyChordAnchor()
        val preserved = helper.recordMeasuredEnuAndEvaluateCanopyChord(
            effEastM = 20 * speed * sin(bearingSeRad), effNorthM = 20 * speed * cos(bearingSeRad),
            effAccuracyMeters = 12.0, timestampMs = 21_000L,
            isCanopyActive = true, isStationary = false, isIndoorMode = false,
            hasAnchoredHeading = true, useFusedPosition = true, hasBaselineEst = false, wheelSuppresses6B = false
        )
        assertNotNull("clearCleanSkyChordAnchor() must preserve canopy chord ring", preserved.anchoredUpdateHeadingRad)

        // 3. Gap > 5 s and backward timestamp clear chord ring cleanly (no stale chord emitted)
        val afterGap = helper.recordMeasuredEnuAndEvaluateCanopyChord(
            effEastM = 50.0, effNorthM = -80.0, effAccuracyMeters = 15.0, timestampMs = 30_000L,
            isCanopyActive = true, isStationary = false, isIndoorMode = false,
            hasAnchoredHeading = true, useFusedPosition = false, hasBaselineEst = false, wheelSuppresses6B = false
        )
        assertNull("Gap > 5 s must clear chord ring", afterGap.anchoredUpdateHeadingRad)
        val afterBackward = helper.recordMeasuredEnuAndEvaluateCanopyChord(
            effEastM = 60.0, effNorthM = -90.0, effAccuracyMeters = 15.0, timestampMs = 29_000L,
            isCanopyActive = true, isStationary = false, isIndoorMode = false,
            hasAnchoredHeading = true, useFusedPosition = false, hasBaselineEst = false, wheelSuppresses6B = false
        )
        assertNull("Backward timestamp must clear chord ring", afterBackward.anchoredUpdateHeadingRad)
    }

    @Test
    @Tst("TST-FIL-083.2")
    fun testWalkingTransitionCanopyFallbackAndRestGating_tstFil083_2() {
        val helper = CanopyHeadingRecoveryHelper()
        // 1. WALKING_TRANSITION without active pocket walking must NOT activate canopy fallback
        helper.recordFallbackFusedFix(48.5201, 9.0551, 0.9, 6.0, 10_000L)
        for (i in 0..3) {
            val noWalk = helper.evaluateCanopyFallback(
                48.5205, 9.0555, 28.0, 10_000L + i * 1_000L,
                isStationary = false, isStationaryByClassifier = false, isIndoorMode = false,
                isWheelStationary = false, isAccelAtRest = false,
                activeMode = PhoneCarriageMode.WALKING_TRANSITION,
                imuCadenceStridesPerMin = Double.NaN, hasActiveRunFootstrike = false,
                hasActivePocketWalking = false
            )
            assertFalse("WALKING_TRANSITION without pocket walking must not activate fallback", noWalk.isCanopyFallbackActive)
        }

        // 2. With active pocket walking, Tier 1 GNSS_FUSED activates after MIN_CONSECUTIVE_DEGRADED_FIXES
        helper.reset()
        helper.recordFallbackFusedFix(48.5202, 9.0552, 1.0, 5.5, 22_000L)
        var tier1: CanopyFallbackDecision? = null
        for (i in 0..2) {
            tier1 = helper.evaluateCanopyFallback(
                48.5208, 9.0558, 30.0, 20_000L + i * 1_000L,
                isStationary = false, isStationaryByClassifier = false, isIndoorMode = false,
                isWheelStationary = false, isAccelAtRest = false,
                activeMode = PhoneCarriageMode.WALKING_TRANSITION,
                imuCadenceStridesPerMin = Double.NaN, hasActiveRunFootstrike = false,
                hasActivePocketWalking = true
            )
        }
        assertTrue("Active pocket walking must enable Tier-1 fused canopy fallback", tier1!!.useFusedPosition)
        assertTrue("Tier-1 fallback must set isCanopyFallbackActive", tier1.isCanopyFallbackActive)

        // 3. Rest / stationary / indoor / wheel-stopped must block WALKING_TRANSITION canopy fallback
        val blockedRest = helper.evaluateCanopyFallback(
            48.5208, 9.0558, 30.0, 23_000L,
            isStationary = false, isStationaryByClassifier = false, isIndoorMode = false,
            isWheelStationary = false, isAccelAtRest = true,
            activeMode = PhoneCarriageMode.WALKING_TRANSITION,
            imuCadenceStridesPerMin = Double.NaN, hasActiveRunFootstrike = false,
            hasActivePocketWalking = true
        )
        assertFalse("Accel at rest must block WALKING_TRANSITION canopy fallback", blockedRest.isCanopyFallbackActive)
        val blockedIndoor = helper.evaluateCanopyFallback(
            48.5208, 9.0558, 30.0, 24_000L,
            isStationary = false, isStationaryByClassifier = false, isIndoorMode = true,
            isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.WALKING_TRANSITION,
            imuCadenceStridesPerMin = Double.NaN, hasActiveRunFootstrike = false,
            hasActivePocketWalking = true
        )
        assertFalse("Indoor mode must block WALKING_TRANSITION canopy fallback", blockedIndoor.isCanopyFallbackActive)

        // 4. Walking canopy chord threshold (0.40 m/s) emits heading at 0.55 m/s strolling speed
        val walkHelper = CanopyHeadingRecoveryHelper()
        var chordHeading: Double? = null
        for (sec in 0..25) {
            val res = walkHelper.recordMeasuredEnuAndEvaluateCanopyChord(
                effEastM = sec * 0.55, effNorthM = 0.0, effAccuracyMeters = 12.0,
                timestampMs = 50_000L + sec * 1_000L,
                isCanopyActive = true, isStationary = false, isIndoorMode = false,
                hasAnchoredHeading = false, useFusedPosition = false, hasBaselineEst = false,
                wheelSuppresses6B = false,
                minChordSpeedMps = CanopyHeadingRecoveryHelper.WALKING_CANOPY_CHORD_MIN_SPEED_MPS
            )
            if (res.seedHeadingRad != null) chordHeading = res.seedHeadingRad
        }
        assertNotNull("Strolling 0.55 m/s canopy chord must seed heading", chordHeading)

        // 5. Guarded >= 3 s raw-GNSS blackout Tier-1 GNSS_FUSED consumption & deduplication
        val boHelper = CanopyHeadingRecoveryHelper()
        boHelper.recordFallbackFusedFix(48.5210, 9.0560, 1.1, 6.0, 102_000L)
        assertNull(
            "Blackout < 3 s raw silence must NOT consume fallback fix",
            boHelper.consumeBlackoutFallbackFusedFix(
                102_000L, lastRawGnssTsMs = 100_000L, isStationary = false, isIndoorMode = false,
                isWheelStationary = false, isAccelAtRest = false,
                activeMode = PhoneCarriageMode.WALKING_TRANSITION, hasActivePocketWalking = true
            )
        )
        boHelper.recordFallbackFusedFix(48.5211, 9.0561, 1.1, 6.0, 104_000L)
        val consumed = boHelper.consumeBlackoutFallbackFusedFix(
            104_000L, lastRawGnssTsMs = 100_000L, isStationary = false, isIndoorMode = false,
            isWheelStationary = false, isAccelAtRest = false,
            activeMode = PhoneCarriageMode.WALKING_TRANSITION, hasActivePocketWalking = true
        )
        assertNotNull("Blackout >= 3 s raw silence during active pocket walking must consume Tier-1 fix", consumed)
        assertTrue(consumed!!.useFusedPosition && consumed.isCanopyFallbackActive)
        assertNull(
            "Duplicate fusedTsMs must not be re-consumed",
            boHelper.consumeBlackoutFallbackFusedFix(
                104_500L, lastRawGnssTsMs = 100_000L, isStationary = false, isIndoorMode = false,
                isWheelStationary = false, isAccelAtRest = false,
                activeMode = PhoneCarriageMode.WALKING_TRANSITION, hasActivePocketWalking = true
            )
        )
        boHelper.recordFallbackFusedFix(48.5212, 9.0562, 1.1, 6.0, 106_000L)
        assertNull(
            "Stationary state must block blackout Tier-1 consumption",
            boHelper.consumeBlackoutFallbackFusedFix(
                106_000L, lastRawGnssTsMs = 100_000L, isStationary = true, isIndoorMode = false,
                isWheelStationary = false, isAccelAtRest = false,
                activeMode = PhoneCarriageMode.WALKING_TRANSITION, hasActivePocketWalking = true
            )
        )
    }
}
