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

package com.atrainingtracker.banalservice.tpms

import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import java.util.Random
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [DualWheelTpmsEstimator] (`REQ-SEN-030.1`, `REQ-SEN-036.2`, `REQ-SEN-037`,
 * `TST-SEN-030.1`, `TST-SEN-036.2`, `TST-SEN-037`, `ATT-7753`, `ATT-9948`, `ATT-9949`).
 */
class DualWheelTpmsEstimatorTest {

    private lateinit var estimator: DualWheelTpmsEstimator

    @Before
    fun setUp() {
        estimator = DualWheelTpmsEstimator()
    }

    @Test
    fun testBaselineLock_at800m_locksCorrectRatio() {
        assertFalse(estimator.isStartLocked)

        // Feed 390 steps of 2.0 m (780 m total < 800 m)
        repeat(390) {
            val alert = estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.0,
                speedMps = 5.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
            assertNull("No alert during baseline acquisition", alert)
            assertFalse(estimator.isStartLocked)
        }

        // Feed 15 more steps (30 m -> 810 m total >= 800 m)
        repeat(15) {
            estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.0,
                speedMps = 5.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
        }

        assertTrue("Baseline ratio must lock at >= 800m", estimator.isStartLocked)
        assertEquals(1.0, estimator.startRatio, 0.001)
    }

    @Test
    fun testDualWheelRatio_rearAndFrontPunctures_detectedReliably() {
        // 1. Lock baseline at >= 800 m with rho_start = 1.0
        repeat(410) {
            estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.0,
                speedMps = 6.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
        }
        assertTrue(estimator.isStartLocked)

        // 2. Simulate rear puncture: rear circumference drops by 1.8%, so rear revs = 1.0183
        var rearAlert: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null
        var distanceToAlert = 0.0
        for (i in 0 until 800) {
            val alert = estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.0183,
                speedMps = 6.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
            distanceToAlert += 2.0
            if (alert != null) {
                rearAlert = alert
                break
            }
        }

        assertNotNull("Rear puncture alert must trigger reliably", rearAlert)
        assertTrue(rearAlert is DualWheelTpmsEstimator.DualWheelTpmsAlert.RearPuncture)
        assertEquals(WheelPosition.REAR, rearAlert!!.position)
        assertTrue("Detection distance ($distanceToAlert m) should be <= 1600m", distanceToAlert <= 1600.0)

        // 3. Reset session and test Front Puncture
        estimator.resetSession()
        assertFalse(estimator.isStartLocked)

        repeat(410) {
            estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.0,
                speedMps = 6.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
        }
        assertTrue(estimator.isStartLocked)

        var frontAlert: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null
        distanceToAlert = 0.0
        for (i in 0 until 800) {
            val alert = estimator.processStep(
                deltaRevsFront = 1.0183,
                deltaRevsRear = 1.0,
                speedMps = 6.0,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 2.0
            )
            distanceToAlert += 2.0
            if (alert != null) {
                frontAlert = alert
                break
            }
        }

        assertNotNull("Front puncture alert must trigger reliably", frontAlert)
        assertTrue(frontAlert is DualWheelTpmsEstimator.DualWheelTpmsAlert.FrontPuncture)
        assertEquals(WheelPosition.FRONT, frontAlert!!.position)
        assertTrue("Detection distance ($distanceToAlert m) should be <= 1600m", distanceToAlert <= 1600.0)
    }

    @Test
    fun testGating_corneringTurnSamples_rejectedWithZeroAlerts() {
        repeat(410) {
            estimator.processStep(1.0, 1.0, speedMps = 6.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0)
        }
        assertTrue(estimator.isStartLocked)

        repeat(500) {
            val alert = estimator.processStep(
                deltaRevsFront = 1.0,
                deltaRevsRear = 1.05,
                speedMps = 6.0,
                yawRateRadPerSec = Math.toRadians(15.0),
                stepDistanceMeters = 2.0
            )
            assertNull("Turn samples with high yaw-rate must be discarded with zero alerts", alert)
        }
        assertFalse(estimator.rearAlertFired)
        assertFalse(estimator.frontAlertFired)
    }

    @Test
    fun testGating_lowSpeed_rejectedWithZeroAlerts() {
        repeat(500) {
            val alert = estimator.processStep(1.0, 1.0, speedMps = 2.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0)
            assertNull(alert)
        }
        assertFalse("Baseline should not lock at speeds < 3.0 m/s", estimator.isStartLocked)
    }

    @Test
    fun testProcessTelemetry_cumulativeDistanceTracking() {
        var alert: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null
        var frontDist = 1000.0
        var rearDist = 1000.0

        // Lock baseline (>= 800 m at 2.105 m/tick -> 420 ticks)
        repeat(420) {
            frontDist += 2.105
            rearDist += 2.105
            alert = estimator.processTelemetry(
                frontDistanceMeters = frontDist,
                rearDistanceMeters = rearDist,
                speedMps = 5.0,
                yawRateRadPerSec = 0.0
            )
            assertNull(alert)
        }
        assertTrue(estimator.isStartLocked)

        // Inject 1.8% rear slow puncture
        for (i in 0 until 800) {
            frontDist += 2.105
            rearDist += 2.105 * 1.018
            alert = estimator.processTelemetry(
                frontDistanceMeters = frontDist,
                rearDistanceMeters = rearDist,
                speedMps = 5.0,
                yawRateRadPerSec = 0.0
            )
            if (alert != null) break
        }

        assertNotNull(alert)
        assertTrue(alert is DualWheelTpmsEstimator.DualWheelTpmsAlert.RearPuncture)
    }

    // REQ-SEN-036.2 / TST-SEN-036.2
    @Test
    @Tst("TST-SEN-036.2")
    fun testUncalibratedFlag_suppressesRatioAccumulationAndAlertsAndSurvivesResetSession_tstSen036_2() {
        estimator.isCalibrated = false

        // Feed > 800 m baseline + > 1,500 m severe 2.0% rear deflation: must emit zero alerts and accumulate nothing
        repeat(420) {
            assertNull(estimator.processStep(1.0, 1.0, speedMps = 6.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0))
        }
        assertFalse("Uncalibrated dual estimator must not lock startRatio", estimator.isStartLocked)

        repeat(800) {
            assertNull(estimator.processStep(1.0, 1.020, speedMps = 6.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0))
        }
        assertFalse(estimator.rearAlertFired)
        assertFalse(estimator.frontAlertFired)

        // resetSession() must preserve isCalibrated = false
        estimator.resetSession()
        assertFalse("resetSession() must preserve isCalibrated flag", estimator.isCalibrated)

        // Once calibrated, normal >= 800 m lock and >= 1.5–2.0% disjoint-block puncture detection resume cleanly
        estimator.isCalibrated = true
        repeat(420) {
            assertNull(estimator.processStep(1.0, 1.0, speedMps = 6.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0))
        }
        assertTrue(estimator.isStartLocked)
        var detected: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null
        repeat(800) {
            val res = estimator.processStep(1.0, 1.020, speedMps = 6.0, yawRateRadPerSec = 0.0, stepDistanceMeters = 2.0)
            if (res != null && detected == null) detected = res
        }
        assertTrue(detected is DualWheelTpmsEstimator.DualWheelTpmsAlert.RearPuncture)
    }

    // REQ-SEN-037.1 / TST-SEN-037.1
    @Test
    @Tst("TST-SEN-037.1")
    fun testAsyncStaggeredAndAlternatingPollingStalls_conservesRevolutionsWithZeroAlerts_tstSen037_1() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        var trueRevs = 0.0
        var reportedFrontRevs = 0L
        var reportedRearRevs = 0L

        // Simulate 13 km (2,000 ticks at 6.5 m/s) with periodic single-wheel AND alternating stalls
        for (tick in 1..2000) {
            trueRevs += 6.5 / circ
            val exactRevs = floor(trueRevs).toLong()
            when (tick % 6) {
                0 -> {
                    // Front stalls (d == 0), rear updates
                    reportedRearRevs = exactRevs
                }
                1 -> {
                    // Immediately alternating: front catches up, rear stalls (d == 0)
                    reportedFrontRevs = exactRevs
                }
                3 -> {
                    // Rear stalls (d == 0), front updates
                    reportedFrontRevs = exactRevs
                }
                else -> {
                    reportedFrontRevs = exactRevs
                    reportedRearRevs = exactRevs
                }
            }
            val alert = estimator.processTelemetry(
                frontDistanceMeters = reportedFrontRevs * circ,
                rearDistanceMeters = reportedRearRevs * circ,
                speedMps = 6.5,
                yawRateRadPerSec = 0.0,
                frontCalibrationMeters = circ,
                rearCalibrationMeters = circ
            )
            assertNull("Staggered/alternating async 1 Hz stalls must fire zero alerts at tick=$tick", alert)
        }
        assertTrue("Estimator must lock cleanly despite async stalls", estimator.isStartLocked)
        assertEquals(1.0, estimator.startRatio, 0.003)
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
    }

    // REQ-SEN-037.1 / TST-SEN-037.1
    @Test
    @Tst("TST-SEN-037.1")
    fun testProlongedDropoutAndInterleavedTurns_flushesSegmentAndResyncsCleanly_tstSen037_1() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        var trueFrontRevs = 0.0
        var trueRearRevs = 0.0
        var repFront = 0L
        var repRear = 0L

        for (tick in 1..1800) {
            val inTurn = tick % 90 in 70..78
            val inFrontDropout = tick in 600..608 // 9 consecutive front stalls (> 5)
            trueFrontRevs += (6.5 * if (inTurn) 1.045 else 1.0) / circ
            trueRearRevs += 6.5 / circ

            if (!inFrontDropout) repFront = floor(trueFrontRevs).toLong()
            // Also inject stale rear packet at turn exit boundary (tick % 90 == 78)
            if (tick % 90 != 78) repRear = floor(trueRearRevs).toLong()

            val yaw = if (inTurn) Math.toRadians(14.0) else 0.0
            val alert = estimator.processTelemetry(
                frontDistanceMeters = repFront * circ,
                rearDistanceMeters = repRear * circ,
                speedMps = 6.5,
                yawRateRadPerSec = yaw,
                frontCalibrationMeters = circ,
                rearCalibrationMeters = circ
            )
            assertNull("Dropout resync & cornering with stale packets must fire zero alerts at tick=$tick", alert)
        }
        assertTrue(estimator.isStartLocked)
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
    }

    // REQ-SEN-037.1 / TST-SEN-037.1
    @Test
    @Tst("TST-SEN-037.1")
    fun testNonFiniteInputs_flushAndClearAnchorsWithoutPoisoningState_tstSen037_1() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        var frontDist = 100.0
        var rearDist = 100.0

        // Seed valid telemetry, then inject NaN/Infinity into every numeric input
        repeat(5) {
            frontDist += 6.5
            rearDist += 6.5
            assertNull(estimator.processTelemetry(frontDist, rearDist, 6.5, 0.0, circ, circ))
        }
        assertNull(estimator.processTelemetry(Double.NaN, rearDist, 6.5, 0.0, circ, circ))
        assertNull(estimator.processTelemetry(frontDist, Double.POSITIVE_INFINITY, 6.5, 0.0, circ, circ))
        assertNull(estimator.processTelemetry(frontDist + 6.5, rearDist + 6.5, Double.NaN, 0.0, circ, circ))
        assertNull(estimator.processTelemetry(frontDist + 13.0, rearDist + 13.0, 6.5, Double.NaN, circ, circ))
        assertNull(estimator.processTelemetry(frontDist + 19.5, rearDist + 19.5, 6.5, 0.0, Double.NaN, circ))
        assertNull(estimator.processStep(Double.NaN, 1.0, 6.5, 0.0, 2.0))
        assertNull(estimator.processStep(1.0, Double.POSITIVE_INFINITY, 6.5, 0.0, 2.0))
        assertNull(estimator.processStep(1.0, 1.0, 6.5, 0.0, Double.NaN))
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)

        // Resume clean straight riding -> must lock cleanly and detect genuine 2.0% rear puncture
        frontDist += 26.0
        rearDist += 26.0
        repeat(150) {
            frontDist += 6.5
            rearDist += 6.5
            assertNull(estimator.processTelemetry(frontDist, rearDist, 6.5, 0.0, circ, circ))
        }
        assertTrue("Estimator must recover cleanly after non-finite inputs", estimator.isStartLocked)
        assertTrue(estimator.startRatio.isFinite() && estimator.startRatio > 0.0)

        var detected: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null
        repeat(260) {
            frontDist += 6.5
            rearDist += 6.5 / 0.98
            val res = estimator.processTelemetry(frontDist, rearDist, 6.5, 0.0, circ, circ)
            if (res != null && detected == null) detected = res
        }
        assertTrue(detected is DualWheelTpmsEstimator.DualWheelTpmsAlert.RearPuncture)
    }

    // REQ-SEN-037.2 / TST-SEN-037.2
    @Test
    @Tst("TST-SEN-037.2")
    fun testQuantizationJitterPlusMinusTwoRevsWithTurns_zeroFalsePositives_tstSen037_2() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        for (seed in 0L until 10L) {
            estimator.resetSession()
            val rng = Random(seed)
            var trueFrontRevs = 0.0
            var trueRearRevs = 0.0
            var lastFront = 0L
            var lastRear = 0L

            // 15 km ride (~2,300 ticks at 6.5 m/s) with ±2 rev independent jitter, 25% async stalls & turns
            for (tick in 1..2300) {
                val inTurn = tick % 60 in 45..52
                trueFrontRevs += (6.5 * if (inTurn) 1.04 else 1.0) / circ
                trueRearRevs += 6.5 / circ

                val jf = rng.nextInt(5) - 2 // [-2, +2]
                val jr = rng.nextInt(5) - 2 // [-2, +2]
                var repFront = maxOf(lastFront, floor(trueFrontRevs).toLong() + jf)
                var repRear = maxOf(lastRear, floor(trueRearRevs).toLong() + jr)
                val stallRoll = rng.nextDouble()
                if (stallRoll < 0.125) repFront = lastFront else if (stallRoll < 0.25) repRear = lastRear
                lastFront = repFront
                lastRear = repRear

                val alert = estimator.processTelemetry(
                    frontDistanceMeters = repFront * circ,
                    rearDistanceMeters = repRear * circ,
                    speedMps = 6.5,
                    yawRateRadPerSec = if (inTurn) Math.toRadians(12.0) else 0.0,
                    frontCalibrationMeters = circ,
                    rearCalibrationMeters = circ
                )
                assertNull("Seed $seed tick $tick must not false-alarm under ±2 rev jitter + turns", alert)
            }
            assertTrue("Seed $seed must lock baseline", estimator.isStartLocked)
        }
    }

    // REQ-SEN-037.2 / TST-SEN-037.2
    @Test
    @Tst("TST-SEN-037.2")
    fun testSustainedGenuinePuncture_1p5And2p0PercentFrontAndRear_detectedReliably_tstSen037_2() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        val scenarios = listOf(
            Triple(WheelPosition.REAR, 0.015, 11L),
            Triple(WheelPosition.REAR, 0.020, 22L),
            Triple(WheelPosition.FRONT, 0.015, 33L),
            Triple(WheelPosition.FRONT, 0.020, 44L)
        )

        for ((targetWheel, dropRatio, seed) in scenarios) {
            estimator.resetSession()
            val rng = Random(seed)
            var trueFrontRevs = 0.0
            var trueRearRevs = 0.0
            var lastFront = 0L
            var lastRear = 0L
            var detected: DualWheelTpmsEstimator.DualWheelTpmsAlert? = null

            for (tick in 1..700) {
                val punctureActive = tick > 200
                val cFront = if (punctureActive && targetWheel == WheelPosition.FRONT) circ * (1.0 - dropRatio) else circ
                val cRear = if (punctureActive && targetWheel == WheelPosition.REAR) circ * (1.0 - dropRatio) else circ
                trueFrontRevs += 6.5 / cFront
                trueRearRevs += 6.5 / cRear

                val jf = rng.nextInt(3) - 1 // ±1 rev realistic jitter
                val jr = rng.nextInt(3) - 1
                var repFront = maxOf(lastFront, floor(trueFrontRevs).toLong() + jf)
                var repRear = maxOf(lastRear, floor(trueRearRevs).toLong() + jr)
                val roll = rng.nextDouble()
                if (roll < 0.1) repFront = lastFront else if (roll < 0.2) repRear = lastRear
                lastFront = repFront
                lastRear = repRear

                val res = estimator.processTelemetry(
                    frontDistanceMeters = repFront * circ,
                    rearDistanceMeters = repRear * circ,
                    speedMps = 6.5,
                    yawRateRadPerSec = 0.0,
                    frontCalibrationMeters = circ,
                    rearCalibrationMeters = circ
                )
                if (res != null) {
                    detected = res
                    break
                }
            }

            assertNotNull("Expected $targetWheel puncture alert for ${dropRatio * 100}% drop", detected)
            assertEquals("Alert must pinpoint $targetWheel wheel", targetWheel, detected!!.position)
            assertTrue("Drop percentage must be positive", detected.dropPercentage > 0.0)
        }
    }

    // REQ-SEN-037.2 / TST-SEN-037.2
    @Test
    @Tst("TST-SEN-037.2")
    fun testDegenerateZeroSyySlope_fallsBackCleanlyWithoutFalseAlertOrZeroStartRatio_tstSen037_2() {
        // Single large synthetic step where syy could be degenerate with tiny rear step -> must stay finite > 0
        assertNull(
            estimator.processStep(
                deltaRevsFront = 400.0,
                deltaRevsRear = 1e-6,
                speedMps = 6.5,
                yawRateRadPerSec = 0.0,
                stepDistanceMeters = 850.0
            )
        )
        assertTrue("startRatio must lock via fallback when syy <= 1e-9", estimator.isStartLocked)
        assertTrue(
            "startRatio must be finite and strictly > 0.0 (never 0.0/NaN)",
            estimator.startRatio.isFinite() && estimator.startRatio > 0.0
        )

        // Matching tiny-syy live block must yield delta ~= 0.0 and zero false FrontPuncture
        val alert = estimator.processStep(
            deltaRevsFront = 400.0,
            deltaRevsRear = 1e-6,
            speedMps = 6.5,
            yawRateRadPerSec = 0.0,
            stepDistanceMeters = 550.0
        )
        assertNull("Degenerate syy <= 1e-9 live block must fall back cleanly without false FrontPuncture", alert)
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
    }

    // REQ-SEN-037.3 / TST-SEN-037.3
    @Test
    @Tst("TST-SEN-037.3")
    fun testNullAndNonFiniteYawRate_pausesEvaluationWithZeroAlerts_tstSen037_3() {
        var frontDist = 0.0
        var rearDist = 0.0
        repeat(400) { idx ->
            frontDist += 6.5 * 1.05
            rearDist += 6.5
            val yaw: Double? = if (idx % 2 == 0) null else Double.NaN
            val alert = estimator.processTelemetry(
                frontDistanceMeters = frontDist,
                rearDistanceMeters = rearDist,
                speedMps = 6.5,
                yawRateRadPerSec = yaw
            )
            assertNull("Null or non-finite yaw-rate must pause evaluation with zero alerts", alert)
        }
        assertFalse("Baseline must not lock when yaw-rate is null/non-finite", estimator.isStartLocked)
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
    }

    // REQ-SEN-037.1 / TST-SEN-037.1 (Stage 6 Bounce 1 Finding 3): Combined non-fresh tick must NOT reset stall counters
    @Test
    @Tst("TST-SEN-037.1")
    fun testDeadWheelWithHealthyWheelAsyncStagger_doesNotEvadeStallLimit_tstSen037_1() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        var fDist = 0.0
        var rDist = 0.0
        // Lock baseline cleanly (~900 m)
        repeat(150) {
            fDist += 6.5
            rDist += 6.5
            assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        }
        assertTrue(estimator.isStartLocked)
        val lockedRatio = estimator.startRatio

        // Rear dies (rDist frozen) while Front advances with a 1-tick async stagger every 3rd tick (!frontFresh && !rearFresh)
        repeat(120) { idx ->
            if (idx % 3 != 2) fDist += 6.5
            assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        }
        // Rear wakes up with +6.5 m after Front accumulated ~520 m -> old anchor MUST have been cleared at stall > 5
        fDist += 6.5
        rDist += 6.5
        assertNull("Post-dropout wake tick must re-anchor cleanly, never pairing 520 m vs 6.5 m", estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))

        // Continue normal 1:1 riding for 1.5 km -> zero false puncture alerts & ratio stays ~1.0
        repeat(240) {
            fDist += 6.5
            rDist += 6.5
            assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        }
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
        assertEquals(lockedRatio, estimator.currentRatio, 0.005)
    }

    // REQ-SEN-037.1 / TST-SEN-037.1 (Stage 6 Bounce 1 Finding 2): breakSegment() clears anchors & lastObserved without wiping lock
    @Test
    @Tst("TST-SEN-037.1")
    fun testBreakSegment_clearsAnchorsAndLastObservedWithoutWipingBaselineLock_tstSen037_1() {
        val circ = DualWheelTpmsEstimator.DEFAULT_WHEEL_CIRCUMFERENCE_METERS
        var fDist = 0.0
        var rDist = 0.0
        repeat(150) {
            fDist += 6.5
            rDist += 6.5
            assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        }
        assertTrue(estimator.isStartLocked)
        val lockedRatio = estimator.startRatio

        // Simulate disconnect / pause gap where Front jumped +32.5 m while Rear jumped +6.5 m
        estimator.breakSegment()
        assertTrue("breakSegment() must preserve baseline lock", estimator.isStartLocked)
        assertEquals(lockedRatio, estimator.startRatio, 1e-9)

        fDist += 32.5
        rDist += 6.5
        // First tick post-break captures fresh lastObserved only (no step consumed)
        val distBefore = estimator.slidingDistanceMeters
        assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        assertEquals(distBefore, estimator.slidingDistanceMeters, 1e-9)

        // Continue 1.2 km normal straight 1:1 riding -> zero false alerts and clean ratio
        repeat(200) {
            fDist += 6.5
            rDist += 6.5
            assertNull(estimator.processTelemetry(fDist, rDist, 6.5, 0.0, circ, circ))
        }
        assertFalse(estimator.frontAlertFired)
        assertFalse(estimator.rearAlertFired)
        assertEquals(lockedRatio, estimator.currentRatio, 0.005)
    }
}
