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

import com.atrainingtracker.banalservice.devices.BarometricAltitudeFilter
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for [KinematicAltitudeSlopeEkf] verifying 2-State constant slope tracking,
 * standstill drift clamping ($dh = 0, Q_g = 0$), 3-State thermal drift absorption, and Huber gating
 * (REQ-FIL-016.1, REQ-FIL-016.2, TST-FIL-016.1, ATT-6279).
 */
class KinematicAltitudeSlopeEkfTest {

    private lateinit var ekf: KinematicAltitudeSlopeEkf

    @Before
    fun setUp() {
        ekf = KinematicAltitudeSlopeEkf()
    }

    /**
     * TST-FIL-016.1a: Constant +8% slope tracking at 5 m/s.
     * Over 60 seconds (total distance = 300m, climb = 24m), estimated altitude and slope converge cleanly.
     */
    @Test
    fun testConstantSlopeTracking_reachesTargetSlopeAndAltitude() {
        val initialAlt = 100.0
        val targetSlope = 0.08 // +8%
        val speedMps = 5.0
        val dtSec = 1.0

        var trueAlt = initialAlt
        ekf.updateBarometer(trueAlt, isStandstill = false)

        repeat(60) {
            trueAlt += targetSlope * speedMps * dtSec
            ekf.predict(dtSec, speedMps)
            ekf.updateBarometer(trueAlt, isStandstill = false)
        }

        assertEquals("Final altitude should match 124m within 0.2m", 124.0, ekf.altitude, 0.2)
        assertEquals("Estimated slope should match 8% within 0.5%", targetSlope, ekf.slope, 0.005)
        assertEquals("Slope percent should be ~8%", 8.0, ekf.slopePercent, 0.5)
        assertEquals("Vertical speed should be ~0.4 m/s", 0.4, ekf.getVerticalSpeedMps(speedMps), 0.03)
        assertEquals("VAM should be ~1440 m/h", 1440.0, ekf.getVamMph(speedMps), 100.0)
    }

    /**
     * TST-FIL-016.1b: Standstill drift clamping ($v = 0$).
     * When stationary, weather front / temperature drift (+10m over 60s) must NOT accumulate false climb.
     */
    @Test
    fun testStandstillClamping_producesZeroClimbAndNoSlopeOscillation() {
        val initialAlt = 500.0
        ekf.updateBarometer(initialAlt, isStandstill = true)

        var driftingBaro = initialAlt
        repeat(60) {
            driftingBaro += 0.166 // +10m total drift
            ekf.predict(1.0, 0.0) // Standstill v=0
            ekf.updateBarometer(driftingBaro, isStandstill = true)

            assertEquals("Ground altitude must remain clamped to initial altitude", initialAlt, ekf.altitude, 1e-6)
            assertEquals("Slope must remain 0 at standstill", 0.0, ekf.slope, 1e-6)
            assertEquals("Vertical speed must be 0 m/s at standstill", 0.0, ekf.getVerticalSpeedMps(0.0), 1e-6)
            assertEquals("VAM must be 0 m/h at standstill", 0.0, ekf.getVamMph(0.0), 1e-6)
        }
    }

    /**
     * TST-FIL-016.1c: 3-State thermal drift absorption anchored by DEM.
     * In 3-State mode on flat terrain (0%), pocket warming drift (+0.2 m/min) is absorbed into baroBias,
     * while elevation remains smooth and anchored to 200m DEM reference.
     */
    @Test
    fun testThreeStateMode_isolatesThermalWeatherDrift_anchoredByDem() {
        ekf.setMode(true)
        val trueAlt = 200.0
        val speedMps = 5.0
        val dtSec = 1.0

        ekf.updateReferenceAltitude(trueAlt)
        ekf.updateBarometer(trueAlt, isStandstill = false)

        var baroDriftAlt = trueAlt
        val driftRateMps = 0.2 / 60.0 // +0.2 m/min

        for (sec in 1..120) {
            baroDriftAlt += driftRateMps
            ekf.predict(dtSec, speedMps)
            ekf.updateBarometer(baroDriftAlt, isStandstill = false)

            if (sec % 10 == 0) {
                // Periodic 10s DEM anchor
                ekf.updateReferenceAltitude(trueAlt)
            }
        }

        // True altitude was constant 200m; total drift was 0.4m
        assertEquals("Estimated altitude should remain close to 200m DEM", trueAlt, ekf.altitude, 0.3)
        assertTrue("baroBias should absorb positive drift", ekf.baroBias > 0.1)
        assertEquals("Slope should remain near 0% on flat road", 0.0, ekf.slope, 0.01)
    }

    /**
     * TST-FIL-016.1d: Huber innovation down-weighting on gross outlier spike.
     */
    @Test
    fun testHuberDownweighting_rejectsGrossBarometricSpike() {
        val baseline = 300.0
        ekf.updateBarometer(baseline, isStandstill = false)

        // 10s warmup
        repeat(10) {
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(baseline, isStandstill = false)
        }

        // Sudden +50m transient pressure spike (e.g. pocket slam)
        ekf.predict(1.0, 5.0)
        ekf.updateBarometer(baseline + 50.0, isStandstill = false)

        // Huber gating should prevent altitude from jumping +50m
        assertTrue(
            "Altitude after +50m spike should be heavily damped (was ${ekf.altitude})",
            ekf.altitude < baseline + 5.0
        )
    }

    /**
     * Finding 5: dtSec clamping to MAX_DT_SEC (5.0s).
     * Even if a huge dtSec (e.g. 1800s after pause) is passed, predict() clamps propagation step.
     */
    @Test
    fun testPredict_clampsLargeDtSec() {
        val initialAlt = 200.0
        ekf.updateBarometer(initialAlt, isStandstill = false)

        // Predict with 1800s dtSec at 5 m/s
        ekf.predict(1800.0, 5.0)

        // Without clamp, dtSec=1800 at 5 m/s would give deltaDist=9000m and p00 > 800,000.
        // With MAX_DT_SEC (5.0s), deltaDist is 25m, so p00 is bounded (< 10.0).
        assertTrue("p00 growth must be bounded by MAX_DT_SEC (was ${ekf.p00})", ekf.p00 < 10.0)
    }

    /**
     * Finding 2: Thread-safety across concurrent predict and update operations.
     */
    @Test
    fun testConcurrency_predictAndUpdateWithoutCorruption() {
        ekf.updateBarometer(100.0, isStandstill = false)
        val threads = mutableListOf<Thread>()
        var caughtError: Exception? = null

        repeat(4) { t ->
            val thread = Thread {
                try {
                    repeat(200) { i ->
                        if (t % 2 == 0) {
                            ekf.predict(1.0, 5.0)
                        } else {
                            ekf.updateBarometer(100.0 + (i % 10), isStandstill = false)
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
        assertFalse("Concurrent EKF predict and update must not throw exceptions: $caughtError", caughtError != null)
        assertTrue("Altitude must be a valid finite number", !ekf.altitude.isNaN() && !ekf.altitude.isInfinite())
        assertTrue("Covariance p00 must be positive", ekf.p00 > 0.0)
    }

    /**
     * TST-FIL-022.1: 3-State Baro-before-Ref +130.4 m weather-pressure offset at standstill (ATT-8575).
     */
    @Test
    fun testThreeStateBaroBeforeRef_anchorsAndAbsorbs130mWeatherOffsetAtStandstill() {
        ekf.setMode(true)

        // Barometer arrives first at standstill with +130.4 m synoptic offset (568.4 m vs 438.0 m true)
        repeat(10) {
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(568.4, isStandstill = true)
        }
        assertTrue("Unanchored 3-state p00 must exceed 0.25 (was ${ekf.p00})", ekf.p00 > 0.25)

        // Single DEM anchor arrives at 438.0 m
        val reanchored = ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue("Initial DEM arrival after barometer must report reanchored=true", reanchored)
        assertEquals("Altitude must anchor at 438.0 m DEM", 438.0, ekf.altitude, 0.5)
        assertEquals("baroBias must absorb +130.4 m weather offset", 130.4, ekf.baroBias, 0.5)

        // Subsequent 5-Hz standstill & moving barometer readings at 568.4 m must NOT pull altitude back
        repeat(10) {
            ekf.predict(0.2, 0.0)
            ekf.updateBarometer(568.4, isStandstill = true)
        }
        repeat(10) {
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(568.4, isStandstill = false)
        }

        assertEquals("Altitude must stay anchored at 438.0 m", 438.0, ekf.altitude, 0.5)
        assertEquals("baroBias must remain ~130.4 m", 130.4, ekf.baroBias, 0.5)
    }

    /**
     * TST-FIL-022.2: 3-State Ref-before-Baro +130.4 m offset, 2-State p00 preservation, and reset/setMode hygiene.
     */
    @Test
    fun testThreeStateRefBeforeBaro_andTwoStateGuard_preservesP00AndClearsFlags() {
        // 1. Ref-before-Baro in 3-state mode
        ekf.setMode(true)
        val initialRefReanchored = ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertFalse("First-ever initialization via DEM has no prior jump", initialRefReanchored)
        assertTrue(ekf.hasReferenceAnchor)

        repeat(10) {
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(568.4, isStandstill = false)
        }
        repeat(10) {
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(568.4, isStandstill = true)
        }
        assertEquals("Altitude must remain near 438.0 m without Huber pull", 438.0, ekf.altitude, 0.5)
        assertEquals("baroBias must absorb +130.4 m weather offset", 130.4, ekf.baroBias, 0.5)

        // 2. reset() & setMode() clear flags cleanly; 2-state preserves p00 = varBaro
        ekf.reset()
        assertFalse(ekf.isInitialized)
        assertFalse(ekf.hasReferenceAnchor)
        assertFalse(ekf.hasBarometerSample)

        ekf.setMode(false)
        ekf.updateBarometer(200.0, isStandstill = false)
        assertEquals("2-state mode must preserve p00 = varBaro (0.25)", KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, ekf.p00, 1e-6)
        ekf.predict(1800.0, 5.0)
        assertTrue("2-state p00 must stay < 10.0 after MAX_DT_SEC clamp", ekf.p00 < 10.0)
    }

    /**
     * Stage 6 Bounce 1/3 regression: GPS-before-DEM coarse initial anchor followed by standstill baro warmup
     * must NOT freeze baroBias against subsequent async DEM fixes.
     */
    @Test
    fun testThreeStateGpsBeforeDem_recoversFromCoarseGpsAnchorWithoutBiasFreeze() {
        ekf.setMode(true)

        // 1. Standstill baro warmup (+130.4 m weather offset)
        repeat(5) {
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(568.4, isStandstill = true)
        }

        // 2. Coarse GPS anchor arrives (+15 m error above true 438.0 m)
        val reanchored = ekf.updateReferenceAltitude(453.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS)
        assertTrue(reanchored)
        assertEquals(453.0, ekf.altitude, 0.5)

        // 3. 15s standstill baro updates must NOT collapse p22 below p00
        repeat(15) {
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(568.4, isStandstill = true)
        }
        assertTrue("p22 (${ekf.p22}) must not collapse below p00 (${ekf.p00}) during standstill", ekf.p22 >= ekf.p00)

        // 4. Async DEM fixes arrive at 438.0 m across standstill & moving phases
        repeat(5) {
            ekf.predict(1.0, 0.0)
            ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            ekf.updateBarometer(568.4, isStandstill = true)
        }
        repeat(15) {
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(568.4, isStandstill = false)
            if (it % 3 == 0) {
                ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            }
        }

        assertEquals("Altitude must recover from coarse GPS anchor to 438.0 m DEM", 438.0, ekf.altitude, 1.0)
        assertEquals("baroBias must converge to +130.4 m", 130.4, ekf.baroBias, 1.0)
    }

    /**
     * Stage 6 Bounce 1/3 regression: Initialized 2-State -> 3-State transition via setMode(true)
     * must restore unanchored p00 = DEFAULT_UNANCHORED_ALT_VAR, zero p01/p10, and re-anchor cleanly.
     */
    @Test
    fun testTwoStateToThreeStateTransition_resetsUnanchoredP00AndReanchorsCleanly() {
        ekf.setMode(false)
        ekf.updateBarometer(200.0, isStandstill = false)
        repeat(10) { i ->
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(201.0 + i, isStandstill = false)
        }
        assertTrue("2-state climb must produce non-zero p01 covariance", ekf.p01 != 0.0)

        // Mid-ride switch from 2-State to 3-State
        ekf.setMode(true)
        assertEquals(KinematicAltitudeSlopeEkf.DEFAULT_UNANCHORED_ALT_VAR, ekf.p00, 1e-6)
        assertEquals(0.0, ekf.p01, 1e-9)
        assertEquals(0.0, ekf.p10, 1e-9)
        assertEquals(0.0, ekf.baroBias, 1e-9)
        assertEquals(100.0, ekf.p22, 1e-6)
        assertFalse(ekf.hasReferenceAnchor)

        val currentBaro = ekf.altitude
        val reanchored = ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue(reanchored)
        assertEquals(438.0, ekf.altitude, 1e-6)
        assertEquals(currentBaro - 438.0, ekf.baroBias, 1e-6)
        assertEquals(0.0, ekf.p12, 1e-9)
        assertEquals(0.0, ekf.p21, 1e-9)
    }

    // TST-FIL-023.2: Pre-stop -21% slope decays cleanly to 0% during sustained standstill while preserving baroBias
    @Test
    fun testStandstillSlopeDecay_clearsPreStopSlopeAndPreservesBaroBias_tstFil023_2() {
        ekf.setMode(true)
        var trueAlt = 480.0
        val weatherOffset = 130.4
        ekf.updateReferenceAltitude(trueAlt, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(trueAlt + weatherOffset, isStandstill = false, speedMps = 6.0)

        // Ride downhill -20% at 6.0 m/s for 20s
        repeat(20) {
            trueAlt += -0.20 * 6.0
            ekf.predict(1.0, 6.0)
            ekf.updateBarometer(trueAlt + weatherOffset, isStandstill = false, speedMps = 6.0)
        }
        assertTrue("Pre-stop slope must be strongly negative (was ${ekf.slopePercent}%)", ekf.slopePercent < -12.0)

        val altAtStop = ekf.altitude
        val biasAtStop = ekf.baroBias

        // Sustained 15s bakery stop (speed = 0.0 m/s)
        repeat(15) {
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(trueAlt + weatherOffset, isStandstill = true, speedMps = 0.0)
        }

        assertEquals("Altitude must stay clamped during stop", altAtStop, ekf.altitude, 1e-6)
        assertEquals("baroBias must remain preserved during stop", biasAtStop, ekf.baroBias, 0.5)
        assertTrue("Standstill slope must decay near 0% (was ${ekf.slopePercent}%)", kotlin.math.abs(ekf.slopePercent) < 1.0)
    }

    // TST-FIL-023.3: Low-speed roll-away (0.85 m/s) over flat DEM damps baro chatter without +29% spike
    @Test
    fun testLowSpeedBaroChatter_dampedWithout29PercentSpike_tstFil023_3() {
        ekf.setMode(true)
        val flatAlt = 442.0
        ekf.updateReferenceAltitude(flatAlt, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(flatAlt, isStandstill = false, speedMps = 5.0)

        // Simulate 1000m prior riding so p11 would have inflated without MAX_SLOPE_VARIANCE
        repeat(200) {
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(flatAlt, isStandstill = false, speedMps = 5.0)
        }

        // Roll away at walking speed (0.85 m/s) for 30s with +/- 0.35 m 5-Hz baro noise
        var maxAbsSlopePct = 0.0
        for (sec in 0 until 30) {
            ekf.predict(1.0, 0.85)
            repeat(5) { sub ->
                val noise = 0.35 * kotlin.math.sin((sec * 5 + sub) * 0.9)
                ekf.updateBarometer(flatAlt + noise, isStandstill = false, speedMps = 0.85)
                maxAbsSlopePct = maxOf(maxAbsSlopePct, kotlin.math.abs(ekf.slopePercent))
            }
        }

        assertTrue("Low-speed slope must not spike to +/-29% (max was $maxAbsSlopePct%)", maxAbsSlopePct < 8.0)
        assertTrue("Flat altitude must remain stable (was ${ekf.altitude})", kotlin.math.abs(ekf.altitude - flatAlt) < 1.5)
    }

    // TST-FIL-023.2 (Bounce 1/3): Standstill slope decay symmetrically decays p12/p21 in 3-state mode
    @Test
    fun testStandstillSlopeDecay_decaysP12SymmetricallyInThreeStateMode_tstFil023_2() {
        ekf.setMode(true)
        var alt = 450.0
        ekf.updateReferenceAltitude(alt, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(alt + 50.0, isStandstill = false, speedMps = 6.0)

        repeat(15) {
            alt += 0.6
            ekf.predict(1.0, 6.0)
            ekf.updateBarometer(alt + 50.0, isStandstill = false, speedMps = 6.0)
        }
        val p12BeforeStop = ekf.p12
        assertTrue("Moving 3-state climb should produce non-zero p12 (was $p12BeforeStop)", kotlin.math.abs(p12BeforeStop) > 1e-6)
        assertEquals(p12BeforeStop, ekf.p21, 1e-12)

        repeat(15) {
            ekf.predict(1.0, 0.0)
        }
        assertEquals(0.0, ekf.slope, 1e-6)
        assertEquals("p12 and p21 must remain symmetric after standstill decay", ekf.p12, ekf.p21, 1e-12)
        assertTrue(
            "p12 must decay symmetrically during standstill slope decay (before=$p12BeforeStop, after=${ekf.p12})",
            kotlin.math.abs(ekf.p12) < kotlin.math.abs(p12BeforeStop) * 0.1
        )
    }

    // TST-FIL-026.2: Cyclic sign-reversing ±1.2 m jitter inflates adaptive varBaro to damp slope <= ±2%, while steady +0.83 m/s climbs stay unattenuated
    @Test
    fun testAdaptiveJitterVariance_dampsCyclicOscillationsAndPreservesSteadyClimb_tstFil026_2() {
        assertEquals(0.25, KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, 1e-9)

        // 1. Cyclic sign-reversing ±1.2 m oscillations at 6.0 m/s (2-State mode)
        ekf.setMode(false)
        ekf.updateBarometer(438.0, isStandstill = false, speedMps = 6.0)
        assertEquals(0.25, ekf.p00, 1e-6)

        var maxAbsSlopeAfterAttack = 0.0
        for (i in 1..40) {
            ekf.predict(1.0, 6.0)
            val sign = if (i % 2 == 0) 1.0 else -1.0
            ekf.updateBarometer(438.0 + 1.2 * sign, isStandstill = false, speedMps = 6.0)
            if (i >= 10) {
                maxAbsSlopeAfterAttack = maxOf(maxAbsSlopeAfterAttack, kotlin.math.abs(ekf.slopePercent))
            }
        }
        assertTrue("Adaptive jitter variance must scale up under cyclic reversals (was ${ekf.adaptiveBaroJitterVar})", ekf.adaptiveBaroJitterVar > 5.0)
        assertTrue("Post-attack slope under ±1.2 m oscillations must stay <= 2% (max was $maxAbsSlopeAfterAttack%)", maxAbsSlopeAfterAttack <= 2.0)

        // 2. Steady monotonic +0.83 m/s climb at 5.0 m/s must NOT trigger jitter inflation
        ekf.reset()
        ekf.setMode(false)
        var alt = 438.0
        ekf.updateBarometer(alt, isStandstill = false, speedMps = 5.0)
        repeat(30) {
            alt += 0.83
            ekf.predict(1.0, 5.0)
            ekf.updateBarometer(alt, isStandstill = false, speedMps = 5.0)
        }
        assertEquals("Steady monotonic climb must keep adaptiveBaroJitterVar at 0.0", 0.0, ekf.adaptiveBaroJitterVar, 1e-6)
        assertEquals("Steady climb altitude must converge without lag", 438.0 + 30 * 0.83, ekf.altitude, 1.5)
        assertTrue("Steady +16.6% climb slope must converge accurately (was ${ekf.slopePercent}%)", ekf.slopePercent in 13.5..19.5)
    }

    // REQ-FIL-037.1 / TST-FIL-037.1: Coherent DEM/GPS variance hierarchy, baro/standstill slope decoupling, 3x3 Joseph SPD, and DEM-only slope preservation
    @Test
    fun testCoherentVarianceRetuningAndBaroSlopeDecouplingWithJosephSpd_tstFil037_1() {
        assertEquals(25.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM, 1e-9)
        assertEquals(64.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS, 1e-9)
        assertTrue(
            "DEFAULT_VAR_GPS must exceed DEFAULT_VAR_DEM to preserve REQ-FIL-020.1 hierarchy",
            KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS > KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM
        )
        assertEquals(0.25, KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, 1e-9)

        // 1. 3-State moving flat road with barometer + DEM: abrupt 13m & 21m DEM jumps decouple slope and preserve symmetric SPD covariance
        ekf.setMode(true)
        ekf.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)

        // Guard against invalid refAltM / varRef inputs
        assertFalse(ekf.updateReferenceAltitude(Double.NaN, 25.0))
        assertFalse(ekf.updateReferenceAltitude(440.0, 0.0))
        assertFalse(ekf.updateReferenceAltitude(440.0, -5.0))
        assertFalse(ekf.updateReferenceAltitude(440.0, Double.POSITIVE_INFINITY))

        repeat(20) {
            ekf.predict(1.0, 2.0)
            ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
            ekf.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }
        val altBeforeJump = ekf.altitude
        val slopeBeforeJump = ekf.slope

        // Inject -13 m and +21 m DEM jumps while barometer stays flat
        ekf.predict(1.0, 2.0)
        ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
        ekf.updateReferenceAltitude(427.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertEquals("Slope must stay decoupled from DEM jump when barometer is active", slopeBeforeJump, ekf.slope, 1e-6)
        assertTrue("Altitude pull on -13 m DEM jump must be heavily damped (delta=${ekf.altitude - altBeforeJump})", kotlin.math.abs(ekf.altitude - altBeforeJump) < 0.5)
        assertSymmetricSpd3x3(ekf)

        ekf.predict(1.0, 2.0)
        ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
        ekf.updateReferenceAltitude(448.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue("Slope must stay within +/-1% on flat terrain despite +21 m DEM jump (was ${ekf.slopePercent}%)", kotlin.math.abs(ekf.slopePercent) < 1.0)
        assertTrue("Altitude must stay within 0.5 m of 440 m (was ${ekf.altitude})", kotlin.math.abs(ekf.altitude - 440.0) < 0.5)
        assertSymmetricSpd3x3(ekf)

        // 2. Barometer-free DEM-only climb (!hasBarometerSample) must still estimate positive slope
        ekf.reset()
        ekf.setMode(true)
        var demClimb = 440.0
        ekf.updateReferenceAltitude(demClimb, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        repeat(40) {
            demClimb += 0.4 // +8% climb at 5.0 m/s
            ekf.predict(1.0, 5.0)
            ekf.updateReferenceAltitude(demClimb, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            assertSymmetricSpd3x3(ekf)
        }
        assertFalse(ekf.hasBarometerSample)
        assertTrue("Barometer-free DEM-only climb must produce positive slope > 3% (was ${ekf.slopePercent}%)", ekf.slopePercent > 3.0)
    }

    // REQ-FIL-037.2 / TST-FIL-037.2: Post-anchor step-discrepancy gating, tracker advancement, Huber variance inflation, Ref-before-Baro/standstill tracking, and high-precision anchor bypass
    @Test
    fun testStepDiscrepancyGatingTrackerAdvancementHuberAndHighPrecisionGuard_tstFil037_2() {
        // 1. Transient 440 -> 427 -> 440 m and 440 -> 461 -> 440 m DEM bounces with flat barometer
        ekf.setMode(true)
        ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
        assertTrue(ekf.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM))

        repeat(15) {
            ekf.predict(1.0, 2.0)
            ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
            ekf.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }
        val p00Baseline = ekf.p00

        // Bounce sequence: -13 m, back to 440, +21 m for 2 ticks (tests both step gate & Huber variance inflation), back to 440
        val demBounces = listOf(427.0, 440.0, 461.0, 461.0, 440.0)
        for (demVal in demBounces) {
            ekf.predict(1.0, 2.0)
            ekf.updateBarometer(570.4, isStandstill = false, speedMps = 2.0)
            ekf.updateReferenceAltitude(demVal, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            assertTrue("Bounce DEM=$demVal must keep altitude within 0.5 m of 440 m (was ${ekf.altitude})", kotlin.math.abs(ekf.altitude - 440.0) < 0.5)
            assertTrue("Bounce DEM=$demVal must not cause slope spike (was ${ekf.slopePercent}%)", kotlin.math.abs(ekf.slopePercent) < 1.0)
            assertSymmetricSpd3x3(ekf)
        }
        assertTrue(
            "p00 must not collapse during multi-tick DEM outliers (baseline=$p00Baseline, after=${ekf.p00})",
            ekf.p00 >= p00Baseline * 0.5
        )

        // 2. Ref-before-Baro seeding & standstill baro drift tracking: first post-anchor DEM jump must gate cleanly
        ekf.reset()
        ekf.setMode(true)
        ekf.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(570.4, isStandstill = true, speedMps = 0.0) // Ref-before-Baro seeds lastRefBaroAltM
        // Standstill baro drifts +0.3 m while stationary
        repeat(5) { i ->
            ekf.predict(1.0, 0.0)
            ekf.updateBarometer(570.4 + 0.06 * (i + 1), isStandstill = true, speedMps = 0.0)
        }
        // First post-anchor DEM sample jumps -15 m while baro only moved +0.3 m -> must gate!
        ekf.predict(1.0, 2.0)
        ekf.updateBarometer(570.7, isStandstill = false, speedMps = 2.0)
        ekf.updateReferenceAltitude(425.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue(
            "Ref-before-Baro first post-anchor -15 m DEM jump must be gated (alt=${ekf.altitude})",
            kotlin.math.abs(ekf.altitude - 440.0) < 0.5
        )

        // 3. High-precision known-location/manual calibration anchor (varRef = 0.5 <= 1.0) bypasses step gating
        val altBeforeCalibration = ekf.altitude
        ekf.updateReferenceAltitude(452.0, varRef = 0.5)
        assertTrue(
            "High-precision anchor (varRef=0.5 <= 1.0) must bypass step gating and pull altitude immediately (before=$altBeforeCalibration, after=${ekf.altitude})",
            ekf.altitude - altBeforeCalibration > 6.0
        )
    }

    // REQ-FIL-040.2 / TST-FIL-040.2: Corrupted high-dispersion barometer (varBaro > 16 m^2) never vetoes true flat DEM,
    // clears lastRefBaroAltM so post-recovery ticks stay clean, and preserves healthy-baro REQ-FIL-037.2 step gating.
    @Test
    fun testCorruptedBaroDispersion_doesNotVetoFlatDemAndRecoversCleanly_TST_FIL_040_2() {
        val ekf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        ekf.updateBarometer(473.0, varBaro = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, isStandstill = false, speedMps = 6.0)

        // Establish steady flat baseline on healthy barometer
        repeat(5) {
            ekf.predict(1.0, 6.0)
            ekf.updateBarometer(473.0, varBaro = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, isStandstill = false, speedMps = 6.0)
            ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }

        // Inject +10 m monotonic pocket-aliasing baro bias with high dispersion varBaro = 1000.0 (> 16.0)
        // on flat 438.0 m DEM: DEM step-gate MUST NOT inflate rDem to veto flat 438.0 m reference.
        for (sec in 1..20) {
            ekf.predict(1.0, 6.0)
            ekf.updateBarometer(473.0 + 0.5 * sec, varBaro = 1000.0, isStandstill = false, speedMps = 6.0)
            ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            assertTrue(
                "Flat DEM must stabilize altitude within 1.5 m despite high-var biased baro (sec=$sec, alt=${ekf.altitude})",
                kotlin.math.abs(ekf.altitude - 438.0) <= 1.5
            )
            assertSymmetricSpd3x3(ekf)
        }

        // Recovery tick: barometer drops back to clean 473.0 m with healthy varBaro = 0.25.
        // Because lastRefBaroAltM was cleared during corruption, this recovery tick MUST NOT trigger
        // a false step discrepancy against the corrupted 483.0 m baseline.
        ekf.predict(1.0, 6.0)
        ekf.updateBarometer(473.0, varBaro = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, isStandstill = false, speedMps = 6.0)
        ekf.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue(
            "Post-recovery altitude must remain anchored near 438.0 m (alt=${ekf.altitude})",
            kotlin.math.abs(ekf.altitude - 438.0) <= 1.5
        )

        // Subsequent healthy tick: abrupt -15 m DEM grid jump while healthy baro stays flat MUST still be gated (REQ-FIL-037.2)
        val altBeforeDemJump = ekf.altitude
        ekf.predict(1.0, 6.0)
        ekf.updateBarometer(473.0, varBaro = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO, isStandstill = false, speedMps = 6.0)
        ekf.updateReferenceAltitude(423.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue(
            "Healthy barometer after recovery must restore REQ-FIL-037.2 DEM jump gating (before=$altBeforeDemJump, after=${ekf.altitude})",
            kotlin.math.abs(ekf.altitude - altBeforeDemJump) < 0.8
        )
    }

    // REQ-FIL-048.1 / TST-FIL-048.1: Datum-invariant k2=-k0 in 3-State updateReferenceAltitude eliminates
    // persistent -12%..-25% negative-slope tug-of-war under 7-min +12 m urban DEM plateaus while keeping
    // 3x3 Joseph SPD covariance intact across damped low-speed barometer updates and long rides.
    @Test
    fun testPersistentUrbanDemPlateau_datumInvariantBiasCouplingEliminatesNegativeSlopeTugOfWar_tstFil048_1() {
        for (walkBaroVar in listOf(1.5, 4.0)) {
            val f = KinematicAltitudeSlopeEkf(is3StateMode = true)
            f.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            f.updateBarometer(470.0, varBaro = walkBaroVar, isStandstill = false, speedMps = 1.25)

            // 420 s flat city walk warmup, followed by 420 s (7 min) urban SRTM DEM +12 m plateau
            // while barometer remains flat within +/-0.4 m (reproducing 2026-11-23_171814 rows 420..840)
            var minSlopePct = 0.0
            var maxSlopePct = 0.0
            for (t in 0 until 840) {
                val baro = 470.0 + 0.3 * kotlin.math.sin(t * 0.25)
                val dem = if (t < 420) 440.0 else 452.0
                f.predict(1.0, 1.25)
                f.updateBarometer(baro, varBaro = walkBaroVar, isStandstill = false, speedMps = 1.25)
                f.updateReferenceAltitude(dem, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
                assertSymmetricSpd3x3(f)
                if (t >= 420) {
                    minSlopePct = minOf(minSlopePct, f.slopePercent)
                    maxSlopePct = maxOf(maxSlopePct, f.slopePercent)
                }
            }
            assertTrue(
                "varBaro=$walkBaroVar: 7-min +12 m DEM plateau must keep live slope within [-3%, +3%] (got [$minSlopePct%, $maxSlopePct%])",
                minSlopePct >= -3.0 && maxSlopePct <= 3.0
            )
            assertTrue(
                "varBaro=$walkBaroVar: baroBias must absorb datum shift smoothly (bias=${f.baroBias}, alt=${f.altitude})",
                kotlin.math.abs((f.altitude + f.baroBias) - 470.0) <= 1.5
            )
        }

        // Verify exact 3x3 Joseph SPD in updateBarometer under damped low-speed gainScale < 1.0 (0.75 m/s)
        // and multi-hour bounded covariance stability (3,600 ticks)
        val longRun = KinematicAltitudeSlopeEkf(is3StateMode = true)
        longRun.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        longRun.updateBarometer(470.0, varBaro = 1.5, isStandstill = false, speedMps = 0.75)
        for (t in 1..3600) {
            val v = if (t <= 120) 0.75 else 5.0
            longRun.predict(1.0, v)
            longRun.updateBarometer(470.0, varBaro = 1.5, isStandstill = false, speedMps = v)
            longRun.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            if (t <= 120 || t % 100 == 0) {
                assertSymmetricSpd3x3(longRun)
            }
        }
        assertTrue("Long-run p00 must stay bounded (was ${longRun.p00})", longRun.p00 in 1e-6..5.0)
        assertTrue("Long-run p22 must stay bounded (was ${longRun.p22})", longRun.p22 in 1e-6..5.0)
    }

    // REQ-FIL-048.3 / TST-FIL-048.3: Genuine sustained +12% hiking climb (1.2 m/s, 100 s) and
    // -10% cycling descent (12.0 m/s, 100 s) converge cleanly on both barometer-equipped and barometer-free streams.
    @Test
    fun testGenuineHikingClimbAndCyclingDescent_baroAndBaroFreePreserved_tstFil048_3() {
        for (hasBaro in listOf(true, false)) {
            // 1. Sustained +12% hiking climb at 1.2 m/s (+14.4 m over 100 s / 120 m)
            val hike = KinematicAltitudeSlopeEkf(is3StateMode = true)
            hike.updateReferenceAltitude(500.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            if (hasBaro) hike.updateBarometer(530.0, varBaro = 1.5, isStandstill = false, speedMps = 1.2)
            for (t in 1..100) {
                val trueAlt = 500.0 + 0.144 * t
                hike.predict(1.0, 1.2)
                if (hasBaro) hike.updateBarometer(trueAlt + 30.0, varBaro = 1.5, isStandstill = false, speedMps = 1.2)
                hike.updateReferenceAltitude(trueAlt, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
                assertSymmetricSpd3x3(hike)
            }
            assertTrue(
                "hasBaro=$hasBaro: +12% hiking climb at 1.2 m/s must converge near +12% (got ${hike.slopePercent}%)",
                hike.slopePercent in 9.5..14.0
            )

            // 2. Sustained -10% cycling descent at 12.0 m/s (-120 m over 100 s)
            val descent = KinematicAltitudeSlopeEkf(is3StateMode = true)
            descent.updateReferenceAltitude(1000.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            if (hasBaro) descent.updateBarometer(1030.0, varBaro = 0.25, isStandstill = false, speedMps = 12.0)
            for (t in 1..100) {
                val trueAlt = 1000.0 - 1.2 * t
                descent.predict(1.0, 12.0)
                if (hasBaro) descent.updateBarometer(trueAlt + 30.0, varBaro = 0.25, isStandstill = false, speedMps = 12.0)
                descent.updateReferenceAltitude(trueAlt, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
                assertSymmetricSpd3x3(descent)
            }
            assertTrue(
                "hasBaro=$hasBaro: -10% cycling descent at 12 m/s must converge near -10% (got ${descent.slopePercent}%)",
                descent.slopePercent in -12.0..-8.5
            )
        }
    }

    // REQ-FIL-054.1 / TST-FIL-054.1: Baro-independent physical DEM self-step gate, repeated-jump rough-DEM chatter
    // memory, barometer-present k1Eff=0 & datum-invariant k2 blend under varBaro > 16 m^2, Baro-before-Ref 500 m
    // pre-anchor reset, and coarse GPS -> DEM accuracy upgrade leaving demJumpScore == 0.0 & demChatterVarM2 == 0.0.
    @Test
    fun testPhysicalDemSelfStepGateChatterMemoryAndAnchorUpgrades_tstFil054_1() {
        // 1. Elevated baro dispersion (varBaro = 64.0 > 16.0) + repeated +/-8..21 m DEM jumps & plateaus
        val f = KinematicAltitudeSlopeEkf(is3StateMode = true)
        f.updateReferenceAltitude(437.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        f.updateBarometer(567.4, varBaro = 64.0, isStandstill = false, speedMps = 2.2)

        repeat(10) {
            f.predict(1.0, 2.2)
            f.updateBarometer(567.4, varBaro = 64.0, isStandstill = false, speedMps = 2.2)
            f.updateReferenceAltitude(437.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            assertSymmetricSpd3x3(f)
        }

        // Inject real 2026-11-26_162202 tile-edge jump sequence while barometer stays flat
        val demJumps = listOf(422.0, 437.0, 426.0, 422.0, 422.0, 413.0, 434.0, 434.0, 442.0, 434.0, 442.0)
        var maxAbsSlopePct = 0.0
        for (dem in demJumps) {
            f.predict(1.0, 2.2)
            f.updateBarometer(567.4, varBaro = 64.0, isStandstill = false, speedMps = 2.2)
            f.updateReferenceAltitude(dem, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            assertSymmetricSpd3x3(f)
            maxAbsSlopePct = maxOf(maxAbsSlopePct, kotlin.math.abs(f.slopePercent))
        }
        assertTrue(
            "Repeated DEM jumps under varBaro=64 must latch demChatterVarM2 > 0 (was ${f.demChatterVarM2})",
            f.demChatterVarM2 > 0.0 && f.demChatterVarM2 <= KinematicAltitudeSlopeEkf.MAX_DEM_CHATTER_VAR
        )
        assertTrue(
            "Barometer-present slope decoupling + datum-invariant k2 must keep |slope| < 5% (max was $maxAbsSlopePct%)",
            maxAbsSlopePct < 5.0
        )

        // Clean ticks decay demChatterVarM2 monotonically; high-precision anchor (varRef <= 1.0) clears immediately
        val chatterBeforeDecay = f.demChatterVarM2
        f.predict(1.0, 2.2)
        f.updateBarometer(567.4, varBaro = 64.0, isStandstill = false, speedMps = 2.2)
        f.updateReferenceAltitude(442.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue("Clean DEM tick must decay demChatterVarM2", f.demChatterVarM2 < chatterBeforeDecay)

        f.updateReferenceAltitude(437.0, varRef = 0.5)
        assertEquals("High-precision calibration must clear demChatterVarM2", 0.0, f.demChatterVarM2, 1e-9)
        assertEquals("High-precision calibration must clear demJumpScore", 0.0, f.demJumpScoreForTest(), 1e-9)

        // 2. Gate 3 Watchpoint (i): Baro-before-Ref 500 m pre-anchor travel -> initial DEM lock resets distSinceLastRefM = 0
        //    so an immediate -15 m DEM jump on the very next tick is strictly gated even when varBaro > 16 m^2.
        val preMove = KinematicAltitudeSlopeEkf(is3StateMode = true)
        preMove.updateBarometer(570.0, varBaro = 64.0, isStandstill = false, speedMps = 5.0)
        repeat(100) {
            preMove.predict(1.0, 5.0) // 500 m pre-anchor travel
            preMove.updateBarometer(570.0, varBaro = 64.0, isStandstill = false, speedMps = 5.0)
        }
        assertTrue("Initial DEM arrival after Baro must re-anchor", preMove.updateReferenceAltitude(440.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM))
        assertEquals(0.0, preMove.demJumpScoreForTest(), 1e-9)
        assertEquals(0.0, preMove.demChatterVarM2, 1e-9)

        // Next 1 s tick: 2 m travel + immediate -15 m DEM jump (440 -> 425 m) MUST be gated by self-step gate
        preMove.predict(1.0, 2.0)
        preMove.updateBarometer(570.0, varBaro = 64.0, isStandstill = false, speedMps = 2.0)
        preMove.updateReferenceAltitude(425.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertTrue(
            "Immediate -15 m DEM jump after 500 m pre-anchor travel must be gated (alt=${preMove.altitude})",
            kotlin.math.abs(preMove.altitude - 440.0) < 1.0
        )
        assertEquals("Single post-anchor jump must charge demJumpScore to 1.0 (below 1.3 chatter latch)", 1.0, preMove.demJumpScoreForTest(), 1e-9)
        assertEquals("Single jump must not latch demChatterVarM2", 0.0, preMove.demChatterVarM2, 1e-9)

        // 3. Gate 3 Watchpoint (ii): Initial coarse GPS anchor (varRef=64.0) -> DEM accuracy upgrade (varRef=25.0, -15 m)
        //    preserves single-tick step protection while leaving demJumpScore == 0.0 and demChatterVarM2 == 0.0.
        val gpsUpgrade = KinematicAltitudeSlopeEkf(is3StateMode = true)
        gpsUpgrade.updateReferenceAltitude(453.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS)
        gpsUpgrade.updateBarometer(568.4, varBaro = 0.25, isStandstill = true, speedMps = 0.0)
        gpsUpgrade.predict(1.0, 0.0)
        gpsUpgrade.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertEquals("GPS->DEM accuracy upgrade must leave demJumpScore == 0.0", 0.0, gpsUpgrade.demJumpScoreForTest(), 1e-9)
        assertEquals("GPS->DEM accuracy upgrade must leave demChatterVarM2 == 0.0", 0.0, gpsUpgrade.demChatterVarM2, 1e-9)
        assertTrue(
            "Single-tick step protection must still damp abrupt -15 m jump on the upgrade tick (alt=${gpsUpgrade.altitude})",
            kotlin.math.abs(gpsUpgrade.altitude - 453.0) < 2.0
        )
        assertSymmetricSpd3x3(gpsUpgrade)
    }

    // REQ-FIL-054.2 / TST-FIL-054.2: Criterion 2 — 10–30 m weather / coarse-anchor offset converges b_baro
    // cleanly to true DEM elevation with < 3.0 m closed-loop error over 30–60 s.
    @Test
    fun testWeatherOffset10To30m_convergesBaroBiasUnder3mWithin30To60s_tstFil054_2() {
        for (offsetM in listOf(10.0, 25.0, 30.0)) {
            val f = KinematicAltitudeSlopeEkf(is3StateMode = true)
            val trueDem = 440.0
            f.updateBarometer(trueDem + offsetM, varBaro = 0.5, isStandstill = false, speedMps = 2.5)
            // Start with coarse initial GPS anchor biased by +offsetM
            f.updateReferenceAltitude(trueDem + offsetM, KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS)
            for (sec in 1..60) {
                f.predict(1.0, 2.5)
                f.updateBarometer(trueDem + offsetM, varBaro = 0.5, isStandstill = false, speedMps = 2.5)
                f.updateReferenceAltitude(trueDem, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
                assertSymmetricSpd3x3(f)
            }
            assertTrue(
                "offset=${offsetM}m: altitude must converge within < 3.0 m of true DEM after 60 s (got ${f.altitude})",
                kotlin.math.abs(f.altitude - trueDem) < 3.0
            )
            assertTrue(
                "offset=${offsetM}m: baroBias must converge within < 3.0 m of ${offsetM}m (got ${f.baroBias})",
                kotlin.math.abs(f.baroBias - offsetM) < 3.0
            )
        }
    }

    // REQ-FIL-072.3 / TST-FIL-072.3: Manual calibration in 2-State & 3-State before/after baro + bounds guard.
    @Test
    fun testCalibrateReferenceAltitude_twoStateAndThreeStateAndBoundsGuard_tstFil072_3() {
        // 1. Out-of-bounds & non-finite values must be rejected cleanly
        val guardEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        assertFalse(guardEkf.calibrateReferenceAltitude(Double.NaN))
        assertFalse(guardEkf.calibrateReferenceAltitude(Double.POSITIVE_INFINITY))
        assertFalse(guardEkf.calibrateReferenceAltitude(-500.1))
        assertFalse(guardEkf.calibrateReferenceAltitude(9000.1))
        assertFalse(guardEkf.isInitialized)

        // 2. 3-State after baro warmup: absorbs weather offset into baroBias with tight p00=0.25 and SPD covariance
        val threeState = KinematicAltitudeSlopeEkf(is3StateMode = true)
        threeState.updateBarometer(570.0, isStandstill = true)
        assertTrue(threeState.calibrateReferenceAltitude(440.0))
        assertEquals(440.0, threeState.altitude, 1e-6)
        assertEquals(130.0, threeState.baroBias, 1e-6)
        assertEquals(KinematicAltitudeSlopeEkf.HIGH_PRECISION_ANCHOR_VAR, threeState.p00, 1e-6)
        assertTrue(threeState.hasReferenceAnchor)
        assertSymmetricSpd3x3(threeState)

        // 3. 3-State BEFORE first barometer sample: seeds altitude & hasReferenceAnchor; first baro absorbs bias
        val preBaro3 = KinematicAltitudeSlopeEkf(is3StateMode = true)
        assertTrue(preBaro3.calibrateReferenceAltitude(440.0))
        assertEquals(440.0, preBaro3.altitude, 1e-6)
        assertEquals(0.0, preBaro3.baroBias, 1e-6)
        assertTrue(preBaro3.hasReferenceAnchor)
        preBaro3.updateBarometer(570.0, isStandstill = true)
        assertEquals(440.0, preBaro3.altitude, 0.5)
        assertEquals(130.0, preBaro3.baroBias, 0.5)
        assertSymmetricSpd3x3(preBaro3)

        // 4. 2-State before and after barometer: anchors altitude directly with HIGH_PRECISION_ANCHOR_VAR
        val twoState = KinematicAltitudeSlopeEkf(is3StateMode = false)
        assertTrue(twoState.calibrateReferenceAltitude(320.0))
        assertEquals(320.0, twoState.altitude, 1e-6)
        assertEquals(0.0, twoState.baroBias, 1e-6)
        assertEquals(KinematicAltitudeSlopeEkf.HIGH_PRECISION_ANCHOR_VAR, twoState.p00, 1e-6)
        twoState.updateBarometer(330.0, isStandstill = false)
        assertTrue(twoState.calibrateReferenceAltitude(350.0))
        assertEquals(350.0, twoState.altitude, 1e-6)
        assertEquals(0.0, twoState.baroBias, 1e-6)
    }

    private fun assertSymmetricSpd3x3(filter: KinematicAltitudeSlopeEkf) {
        assertEquals("p01/p10 must be symmetric", filter.p01, filter.p10, 1e-12)
        assertEquals("p02/p20 must be symmetric", filter.p02, filter.p20, 1e-12)
        assertEquals("p12/p21 must be symmetric", filter.p12, filter.p21, 1e-12)
        assertTrue("p00 must be positive (${filter.p00})", filter.p00 > 0.0)
        assertTrue("p11 must be positive (${filter.p11})", filter.p11 > 0.0)
        assertTrue("p22 must be positive (${filter.p22})", filter.p22 > 0.0)
        val minor01 = filter.p00 * filter.p11 - filter.p01 * filter.p10
        val minor02 = filter.p00 * filter.p22 - filter.p02 * filter.p20
        val minor12 = filter.p11 * filter.p22 - filter.p12 * filter.p21
        val det = filter.p00 * (filter.p11 * filter.p22 - filter.p12 * filter.p21) -
            filter.p01 * (filter.p10 * filter.p22 - filter.p12 * filter.p20) +
            filter.p02 * (filter.p10 * filter.p21 - filter.p11 * filter.p20)
        assertTrue("2x2 minor01 must be positive ($minor01)", minor01 > 0.0)
        assertTrue("2x2 minor02 must be positive ($minor02)", minor02 > 0.0)
        assertTrue("2x2 minor12 must be positive ($minor12)", minor12 > 0.0)
        assertTrue("3x3 determinant must be positive ($det)", det > 0.0)
    }

    // REQ-FIL-093.3 / TST-FIL-093.3: Live BIKE_HANDLEBAR BarometricAltitudeFilter(window=5, slew=1.2) +
    // KinematicAltitudeSlopeEkf(rBaro=0.75) rejects 10-20 m 1-s wind gusts without b_baro corruption or slope spikes.
    @Tst("TST-FIL-093.3")
    @Test
    fun bikeHandlebarWindGustSpikes10To20m_doNotCorruptBaroBiasOrEmitSpuriousSlope_tstFil093_3() {
        val profile = PhoneCarriageMode.BIKE_HANDLEBAR.profile
        assertEquals(5, profile.baroMedianWindowSize)
        assertEquals(0.75, profile.rBaroM2, 1e-9)
        assertEquals(0.75, profile.ertsBaroVarianceM2, 1e-9)
        assertEquals(1.2, profile.baroMaxSlewRateMps, 1e-9)

        val liveEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        val baroFilter = BarometricAltitudeFilter().apply {
            setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
        }
        val baseTs = 1_766_040_000_000L
        var maxFlatSlope = 0.0
        var maxBiasShift = 0.0
        var baselineBias = Double.NaN
        for (t in 0 until 80) {
            val gust = when (t) {
                25 -> 15.0
                45 -> -12.0
                60 -> 20.0
                else -> 0.0
            }
            val filtered = baroFilter.filterSlewOnly(497.0 + gust, baseTs + t * 1_000L, 6.0)
            if (t > 0) liveEkf.predict(1.0, 6.0)
            liveEkf.updateBarometer(filtered, varBaro = profile.rBaroM2, isStandstill = false, speedMps = 6.0)
            liveEkf.updateReferenceAltitude(438.0, varRef = 25.0)
            if (t == 20) baselineBias = liveEkf.baroBias
            if (t > 20) {
                maxFlatSlope = kotlin.math.max(maxFlatSlope, kotlin.math.abs(liveEkf.slopePercent))
                maxBiasShift = kotlin.math.max(maxBiasShift, kotlin.math.abs(liveEkf.baroBias - baselineBias))
            }
        }
        assertTrue("Filtered live BIKE_HANDLEBAR gusts must keep |slope| <= 1.0% (was $maxFlatSlope%)", maxFlatSlope <= 1.0)
        assertTrue("Filtered live BIKE_HANDLEBAR gusts must keep |delta b_baro| <= 0.5 m (was $maxBiasShift m)", maxBiasShift <= 0.5)
        assertSymmetricSpd3x3(liveEkf)

        // Genuine +6% climb with an embedded +18 m 1-s wind gust stays responsive & unattenuated
        val climbEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        baroFilter.reset()
        for (t in 0 until 70) {
            val trueAlt = 440.0 + t * 5.0 * 0.06
            val gust = if (t == 35) 18.0 else 0.0
            val filtered = baroFilter.filterSlewOnly(trueAlt + 58.0 + gust, baseTs + 200_000L + t * 1_000L, 5.0)
            if (t > 0) climbEkf.predict(1.0, 5.0)
            climbEkf.updateBarometer(filtered, varBaro = profile.rBaroM2, isStandstill = false, speedMps = 5.0)
            climbEkf.updateReferenceAltitude(trueAlt, varRef = 25.0)
        }
        assertTrue("Live BIKE_HANDLEBAR +6% climb slope must stay in 4.5..7.5% (was ${climbEkf.slopePercent}%)",
            climbEkf.slopePercent in 4.5..7.5)
        assertSymmetricSpd3x3(climbEkf)
    }

    // REQ-FIL-094.1 / TST-FIL-094.1: Calibrated-anchor covariance tightening (pre-reset anchorBaroVarM2,
    // Ref-before-Baro p22, preserved moving slope), calibrated DEM/GPS variance floors, and lastReferenceDatumShiftM.
    @Tst("TST-FIL-094.1")
    @Test
    fun testCalibratedAnchorCovarianceRetentionAndReferenceVarianceFloor_tstFil094_1() {
        // 1. Moving baro-equipped EKF with elevated pre-calibration pocket/wind baro variance (12.0 m^2)
        val ekf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        for (t in 0..25) {
            val trueAlt = 460.0 + t * 3.0 * 0.05 // +5% climb at 3 m/s
            if (t > 0) ekf.predict(1.0, 3.0)
            ekf.updateBarometer(trueAlt - 75.0, varBaro = if (t == 25) 12.0 else 0.25, isStandstill = false, speedMps = 3.0)
            if (t == 0) ekf.updateReferenceAltitude(460.0, varRef = 25.0)
        }
        val slopeBeforeCal = ekf.slope
        assertTrue("Pre-calibration moving slope must be positive (was $slopeBeforeCal)", slopeBeforeCal > 0.03)
        assertFalse(ekf.isExplicitlyCalibratedAnchor)

        assertTrue(ekf.calibrateReferenceAltitude(468.0))
        assertTrue(ekf.isExplicitlyCalibratedAnchor)
        assertEquals(KinematicAltitudeSlopeEkf.HIGH_PRECISION_ANCHOR_VAR, ekf.p00, 1e-9)
        assertEquals("Moving slope must be preserved across explicit calibration", slopeBeforeCal, ekf.slope, 1e-9)
        assertTrue("p11 must be tightened <= DEFAULT_CALIBRATED_SLOPE_VAR (was ${ekf.p11})",
            ekf.p11 <= KinematicAltitudeSlopeEkf.DEFAULT_CALIBRATED_SLOPE_VAR + 1e-12)
        assertEquals(
            "p22 must capture pre-reset anchorBaroVarM2=12.0 before resetting lastBaroVarM2=rBaro",
            12.25,
            ekf.p22,
            1e-9
        )
        assertEquals(0.0, ekf.lastReferenceDatumShiftM, 1e-12)

        // 2. Subsequent -6.0 m offset DEM updates are strongly damped by CALIBRATED_DEM_VAR_FLOOR_M2 (150 m^2)
        //    vs uncalibrated 25 m^2, and report exact lastReferenceDatumShiftM = k0 * yEff
        val uncalEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        uncalEkf.updateBarometer(393.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
        uncalEkf.updateReferenceAltitude(468.0, varRef = 25.0)
        var calShiftSum = 0.0
        for (t in 1..20) {
            ekf.predict(1.0, 3.0)
            ekf.updateBarometer(393.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
            val preAlt = ekf.altitude
            assertFalse(ekf.updateReferenceAltitude(462.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM))
            assertEquals("lastReferenceDatumShiftM must match exact altitude shift", ekf.altitude - preAlt, ekf.lastReferenceDatumShiftM, 1e-9)
            calShiftSum += ekf.lastReferenceDatumShiftM

            uncalEkf.predict(1.0, 3.0)
            uncalEkf.updateBarometer(393.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
            uncalEkf.updateReferenceAltitude(462.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }
        assertTrue("Calibrated EKF must resist -6 m DEM pull much better than uncalibrated (cal=${ekf.altitude}, uncal=${uncalEkf.altitude})",
            ekf.altitude > uncalEkf.altitude + 1.5)
        assertTrue("Cumulative negative shift must be negative ($calShiftSum)", calShiftSum < -0.05)

        // Non-finite reference input resets lastReferenceDatumShiftM to 0.0 cleanly
        assertFalse(ekf.updateReferenceAltitude(Double.NaN, varRef = 25.0))
        assertEquals(0.0, ekf.lastReferenceDatumShiftM, 1e-12)

        // 3. Ref-before-Baro explicit calibration retains p22=100.0 without baro, then tightens p22 on first baro arrival
        val preBaroEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        assertTrue(preBaroEkf.calibrateReferenceAltitude(438.0))
        assertEquals("Without baro sample, p22 must stay 100.0", 100.0, preBaroEkf.p22, 1e-9)
        preBaroEkf.updateBarometer(360.0, varBaro = 1.5, isStandstill = false, speedMps = 3.0)
        assertEquals("Ref-before-Baro calibrated arrival must tighten p22 = max(1.0, p00 + safeVarBaro)", 1.75, preBaroEkf.p22, 1e-9)
        preBaroEkf.predict(1.0, 3.0)
        preBaroEkf.updateBarometer(361.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
        assertTrue("First second +1.0 m climb after Ref-before-Baro calibration must achieve >10x un-tightened gain (alt=${preBaroEkf.altitude})",
            preBaroEkf.altitude > 438.10)
        for (sec in 2..12) {
            preBaroEkf.predict(1.0, 3.0)
            preBaroEkf.updateBarometer(360.0 + sec * 0.5, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
        }
        assertTrue("Sustained climb after Ref-before-Baro calibration must track cleanly (alt=${preBaroEkf.altitude})",
            preBaroEkf.altitude > 442.0)

        // 4. markExplicitlyCalibratedAnchor(), reanchorOnResume(), setMode(), and reset() lifecycle invariants
        val lifeEkf = KinematicAltitudeSlopeEkf(is3StateMode = true)
        lifeEkf.updateBarometer(360.0, varBaro = 0.25)
        lifeEkf.updateReferenceAltitude(438.0, varRef = 25.0)
        assertFalse(lifeEkf.isExplicitlyCalibratedAnchor)
        lifeEkf.markExplicitlyCalibratedAnchor()
        assertTrue(lifeEkf.isExplicitlyCalibratedAnchor)
        lifeEkf.reanchorOnResume(438.0)
        assertFalse("reanchorOnResume must clear isExplicitlyCalibratedAnchor", lifeEkf.isExplicitlyCalibratedAnchor)
        assertTrue(lifeEkf.calibrateReferenceAltitude(440.0))
        lifeEkf.setMode(false)
        assertFalse("setMode must clear isExplicitlyCalibratedAnchor", lifeEkf.isExplicitlyCalibratedAnchor)
        lifeEkf.setMode(true)
        assertTrue(lifeEkf.calibrateReferenceAltitude(440.0))
        lifeEkf.reset()
        assertFalse("reset must clear isExplicitlyCalibratedAnchor", lifeEkf.isExplicitlyCalibratedAnchor)
        assertEquals(0.0, lifeEkf.lastReferenceDatumShiftM, 1e-12)
        assertSymmetricSpd3x3(ekf)
    }

    @Tst("TST-FIL-097.3")
    @Test
    fun testStandstillBaroBiasGraceVarianceGateAndFloor_tstFil097_3() {
        // 1. Anchored 3-state EKF: transient t < 2.0 s filter lag & noisy varBaro > 16 m^2 must NOT mutate baroBias
        val f = KinematicAltitudeSlopeEkf(is3StateMode = true)
        f.updateBarometer(568.0, varBaro = 0.75, isStandstill = false, speedMps = 5.0)
        f.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        val biasBeforeStop = f.baroBias
        val altBeforeStop = f.altitude

        // Pre-grace standstill tick (standstillDurationSec = 1.0 < 2.0 s) with -3.0 m filter lag
        f.predict(1.0, 0.0)
        f.updateBarometer(565.0, varBaro = 0.75, isStandstill = true, speedMps = 0.0)
        assertEquals("t < 2.0 s standstill must not mutate baroBias", biasBeforeStop, f.baroBias, 1e-9)
        assertEquals("Altitude must stay clamped during standstill", altBeforeStop, f.altitude, 1e-9)

        // Settled standstill (t >= 2.0 s) but noisy pocket spike (varBaro = 25.0 > 16.0 m^2) must NOT mutate baroBias
        f.predict(1.0, 0.0)
        f.predict(1.0, 0.0)
        assertTrue(f.standstillDurationSec >= KinematicAltitudeSlopeEkf.STANDSTILL_SLOPE_GRACE_SEC)
        f.updateBarometer(556.0, varBaro = 25.0, isStandstill = true, speedMps = 0.0)
        assertEquals("Noisy standstill (varBaro > 16 m^2) must not mutate baroBias", biasBeforeStop, f.baroBias, 1e-9)
        assertEquals("Altitude must stay clamped during noisy standstill", altBeforeStop, f.altitude, 1e-9)
        assertSymmetricSpd3x3(f)

        // Verify lastBaroAltM still updated unconditionally during gated standstill via calibrateReferenceAltitude()
        val calProbe = KinematicAltitudeSlopeEkf(is3StateMode = true)
        calProbe.updateBarometer(568.0, varBaro = 0.75, isStandstill = false, speedMps = 5.0)
        calProbe.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        calProbe.predict(1.0, 0.0)
        calProbe.updateBarometer(565.0, varBaro = 0.75, isStandstill = true, speedMps = 0.0)
        assertTrue(calProbe.calibrateReferenceAltitude(440.0))
        assertEquals("Gated standstill must still update internal lastBaroAltM", 565.0 - 440.0, calProbe.baroBias, 1e-6)

        // 2. Settled clean standstill (t >= 2.0 s, varBaro = 0.75) tracks steady weather drift with >= 4.0 m^2 floor
        val p22BeforeClean = f.p22
        f.updateBarometer(570.0, varBaro = 0.75, isStandstill = true, speedMps = 0.0)
        val expectedMaxGain = p22BeforeClean / (p22BeforeClean + KinematicAltitudeSlopeEkf.STANDSTILL_BIAS_VAR_FLOOR_M2)
        val biasDelta = f.baroBias - biasBeforeStop
        assertTrue("Clean settled standstill must track weather drift positively (delta=$biasDelta)", biasDelta > 0.0)
        assertTrue(
            "Standstill bias step must obey >= 4.0 m^2 floor (delta=$biasDelta, max=${2.0 * expectedMaxGain + 1e-6})",
            biasDelta <= 2.0 * expectedMaxGain + 1e-6
        )
        assertTrue("p22 (${f.p22}) must never collapse below p00 (${f.p00})", f.p22 >= f.p00)
        assertSymmetricSpd3x3(f)

        // 3. Ref-before-Baro initialization remains intact at standstillDurationSec == 0
        val refFirst = KinematicAltitudeSlopeEkf(is3StateMode = true)
        refFirst.updateReferenceAltitude(438.0, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        refFirst.updateBarometer(568.4, varBaro = 0.75, isStandstill = true, speedMps = 0.0)
        assertEquals(438.0, refFirst.altitude, 1e-6)
        assertEquals(130.4, refFirst.baroBias, 1e-6)
        assertSymmetricSpd3x3(refFirst)
    }

    // REQ-FIL-098.2 / TST-FIL-098.2: C^0-continuous noise-aware calibrated reference floor taper over [3.0, 10.0] m^2
    @Tst("TST-FIL-098.2")
    @Test
    fun testCalibratedReferenceVarianceFloorNoiseTaperAndSpd_tstFil098_2() {
        fun singleDemPull(baroVarM2: Double, varRefM2: Double = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM): Pair<Double, KinematicAltitudeSlopeEkf> {
            val f = KinematicAltitudeSlopeEkf(is3StateMode = true)
            f.updateBarometer(450.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
            f.calibrateReferenceAltitude(450.0)
            f.predict(1.0, 3.0)
            f.updateBarometer(450.0, varBaro = baroVarM2, isStandstill = false, speedMps = 3.0)
            val pre = f.altitude
            f.updateReferenceAltitude(444.0, varRef = varRefM2)
            assertSymmetricSpd3x3(f)
            return (pre - f.altitude) to f
        }

        // 1. Clean calibrated baro (0.25, 2.0, 3.0 m^2) preserves exact 150 m^2 DEM / 900 m^2 GPS floor
        val (pull025, _) = singleDemPull(0.25)
        val (pull200, _) = singleDemPull(2.0)
        val (pull300, _) = singleDemPull(3.0)
        // Note: slightly larger baroVar increases p00 slightly during baro update; compare against uncalibrated baseline
        val (pullMid, _) = singleDemPull(6.5)
        val (pullHigh, _) = singleDemPull(10.0)
        val (pullVeryHigh, _) = singleDemPull(15.0)
        assertTrue("Clean baro (<= 3.0 m^2) must resist -6 m DEM pull strongly (pull300=$pull300)", pull300 < 0.03)
        assertTrue("Mid-taper (6.5 m^2) must pull strictly more than clean (3.0 m^2): $pullMid vs $pull300", pullMid > pull300 * 1.3)
        assertTrue("Full-relax (10.0 m^2) must pull strictly more than mid-taper (6.5 m^2): $pullHigh vs $pullMid", pullHigh > pullMid * 1.8)
        assertTrue("Above 10.0 m^2 stays relaxed without regression ($pullVeryHigh vs $pullHigh)", pullVeryHigh >= pullHigh * 0.95)
        assertTrue("Clean 0.25 and 2.0 m^2 stay tightly protected ($pull025, $pull200)", pull025 < 0.03 && pull200 < 0.03)

        // 2. GPS floor (900 m^2 -> 64 m^2) also tapers smoothly and bounds sustained +11 m noisy waist-pocket drift
        val cleanCal = KinematicAltitudeSlopeEkf(is3StateMode = true)
        val noisyCal = KinematicAltitudeSlopeEkf(is3StateMode = true)
        cleanCal.updateBarometer(450.0, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
        cleanCal.calibrateReferenceAltitude(450.0)
        noisyCal.updateBarometer(450.0, varBaro = 2.0, isStandstill = false, speedMps = 3.0)
        noisyCal.calibrateReferenceAltitude(450.0)
        for (t in 1..180) {
            val driftedBaro = 450.0 + 11.0 * kotlin.math.min(1.0, t / 60.0)
            cleanCal.predict(1.0, 3.0)
            cleanCal.updateBarometer(driftedBaro, varBaro = 0.25, isStandstill = false, speedMps = 3.0)
            cleanCal.updateReferenceAltitude(450.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)

            noisyCal.predict(1.0, 3.0)
            noisyCal.updateBarometer(driftedBaro, varBaro = 12.0, isStandstill = false, speedMps = 3.0)
            noisyCal.updateReferenceAltitude(450.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }
        assertTrue(
            "Noisy calibrated baro (12 m^2) must let DEM correct +11 m drift within <= 2.5 m (got ${noisyCal.altitude - 450.0} m)",
            kotlin.math.abs(noisyCal.altitude - 450.0) <= 2.5
        )
        assertTrue(
            "Clean calibrated baro (0.25 m^2) must still strongly resist DEM pull relative to noisy (clean=${cleanCal.altitude}, noisy=${noisyCal.altitude})",
            cleanCal.altitude > noisyCal.altitude + 2.0
        )
        assertSymmetricSpd3x3(cleanCal)
        assertSymmetricSpd3x3(noisyCal)

        // 3. 1-Hz cyclic pocket jitter (adaptiveBaroJitterVar > 8 m^2 with varBaro = 2.0) also relaxes calibrated floor
        val jitterCal = KinematicAltitudeSlopeEkf(is3StateMode = true)
        jitterCal.updateBarometer(450.0, varBaro = 2.0, isStandstill = false, speedMps = 3.0)
        jitterCal.calibrateReferenceAltitude(450.0)
        for (t in 1..10) {
            jitterCal.predict(1.0, 3.0)
            val sign = if (t % 2 == 0) 1.0 else -1.0
            jitterCal.updateBarometer(450.0 + 1.5 * sign, varBaro = 2.0, isStandstill = false, speedMps = 3.0)
        }
        assertTrue("Cyclic oscillation must elevate adaptiveBaroJitterVar >= 8.0 (was ${jitterCal.adaptiveBaroJitterVar})",
            jitterCal.adaptiveBaroJitterVar >= 8.0)
        val preJitterAlt = jitterCal.altitude
        jitterCal.updateReferenceAltitude(444.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        val jitterPull = preJitterAlt - jitterCal.altitude
        assertTrue("Cyclic jitter must relax calibrated DEM floor strictly above clean baro ($jitterPull vs $pull200)",
            jitterPull > pull200 * 3.0)
        assertSymmetricSpd3x3(jitterCal)

        // 4. Non-finite baro/reference inputs never corrupt calibrated taper or SPD covariance
        jitterCal.updateBarometer(Double.NaN, varBaro = Double.NaN, isStandstill = false, speedMps = 3.0)
        assertFalse(jitterCal.updateReferenceAltitude(Double.NaN, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM))
        assertTrue(jitterCal.altitude.isFinite())
        assertSymmetricSpd3x3(jitterCal)

        // 5. Oscillating baro noise inside (3.0, 10.0) m^2 never triggers false isAccuracyUpgrade or wipes
        //    rough-DEM chatter memory (demJumpScore / demChatterVarM2) on constant-source DEM (REQ-FIL-054.1)
        val chatterCal = KinematicAltitudeSlopeEkf(is3StateMode = true)
        chatterCal.updateBarometer(450.0, varBaro = 3.5, isStandstill = false, speedMps = 3.0)
        chatterCal.calibrateReferenceAltitude(450.0)
        chatterCal.predict(1.0, 3.0)
        chatterCal.updateBarometer(450.0, varBaro = 3.5, isStandstill = false, speedMps = 3.0)
        chatterCal.updateReferenceAltitude(450.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        // Step baro noise UP across (3.0, 10.0) m^2 on rough-DEM jump ticks so calibratedVarRef strictly decreases
        val oscillatingBaroVars = doubleArrayOf(5.0, 7.5, 4.0, 8.5, 4.5, 9.5)
        val roughDemSequence = doubleArrayOf(465.0, 450.0, 465.0, 450.0, 465.0, 450.0)
        for (i in oscillatingBaroVars.indices) {
            chatterCal.predict(1.0, 3.0)
            chatterCal.updateBarometer(450.0, varBaro = oscillatingBaroVars[i], isStandstill = false, speedMps = 3.0)
            chatterCal.updateReferenceAltitude(roughDemSequence[i], varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        }
        assertTrue(
            "Oscillating baro noise in (3, 10) m^2 must preserve rough-DEM demJumpScore >= 2.0 " +
                "(was ${chatterCal.demJumpScoreForTest()})",
            chatterCal.demJumpScoreForTest() >= 2.0
        )
        assertTrue(
            "Oscillating baro noise in (3, 10) m^2 must preserve rough-DEM demChatterVarM2 >= 500.0 " +
                "(was ${chatterCal.demChatterVarM2})",
            chatterCal.demChatterVarM2 >= 500.0
        )
        assertTrue(
            "Rough-DEM chatter protection must keep calibrated altitude shielded within <= 3.0 m of 450 m " +
                "(was ${chatterCal.altitude})",
            kotlin.math.abs(chatterCal.altitude - 450.0) <= 3.0
        )
        // Genuine source accuracy upgrade (GPS 64 m^2 -> DEM 25 m^2) still resets chatter memory cleanly
        chatterCal.predict(1.0, 3.0)
        chatterCal.updateBarometer(450.0, varBaro = 5.0, isStandstill = false, speedMps = 3.0)
        chatterCal.updateReferenceAltitude(450.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS)
        chatterCal.predict(1.0, 3.0)
        chatterCal.updateBarometer(450.0, varBaro = 5.0, isStandstill = false, speedMps = 3.0)
        chatterCal.updateReferenceAltitude(450.0, varRef = KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
        assertEquals(0.0, chatterCal.demJumpScoreForTest(), 1e-9)
        assertEquals(0.0, chatterCal.demChatterVarM2, 1e-9)
        assertSymmetricSpd3x3(chatterCal)
    }
}
