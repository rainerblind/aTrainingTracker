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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM unit tests for [WorldYawRateLatchIntegrator] (`REQ-FIL-090.1`, `TST-FIL-090.1`).
 */
class WorldYawRateLatchIntegratorTest {

    @Test
    @Tst("TST-FIL-090.1")
    fun testStrideBeatAntiAliasingExactIntervalOutageFallbackAndNonFiniteGuards_tstFil090_1() {
        val integrator = WorldYawRateLatchIntegrator()

        // 1. 50-Hz hip-belt 1.34 Hz +/-2.0 rad/s stride-periodic sway over 30 s with 1.25 s window
        //    must cancel beat aliasing (RMS < 0.25 rad/s vs raw 1-Hz point-sampled RMS ~1.4 rad/s).
        val latched = ArrayList<Double>(30)
        val rawPoint = ArrayList<Double>(30)
        val dt = 0.02
        for (sec in 0 until 30) {
            var lastRaw = 0.0
            for (k in 0 until 50) {
                val tMs = sec * 1_000L + k * 20L
                val tSec = tMs / 1_000.0
                val yaw = 2.0 * sin(2.0 * PI * 1.34 * tSec)
                lastRaw = yaw
                integrator.recordSample(yaw, dt, PhoneCarriageMode.RUN_WAIST_HIP.profile.yawWindowSec, tMs)
            }
            rawPoint.add(lastRaw)
            val rate = integrator.latchForLocationEpoch(
                PhoneCarriageMode.RUN_WAIST_HIP.profile.yawWindowSec,
                sec * 1_000L + 980L
            )
            assertNotNull("Expected 1-Hz latched rate at sec=$sec", rate)
            latched.add(rate!!)
        }
        val latchedRms = sqrt(latched.drop(2).sumOf { it * it } / (latched.size - 2))
        val rawRms = sqrt(rawPoint.drop(2).sumOf { it * it } / (rawPoint.size - 2))
        assertTrue("Latched 1.25 s ring RMS ($latchedRms) must cancel stride-beat aliasing (< 0.25 rad/s)", latchedRms < 0.25)
        assertTrue("Raw 1-Hz point-sampled RMS ($rawRms) confirms strong beat aliasing (> 0.8 rad/s)", rawRms > 0.8)

        // 2. Exact 1.0 s interval integration for BIKE_HANDLEBAR (zero lag on sudden turn step)
        integrator.reset()
        assertEquals(0, integrator.ringSize())
        // Pre-GNSS emits running ring mean immediately on sample 1
        val preGnss = integrator.recordSample(0.2, 0.02, 1.0, 20L)
        assertNotNull(preGnss)
        assertEquals(0.2, preGnss!!, 1e-9)
        // First GNSS latch anchors clock; next 1 s carries pure 0.5 rad/s turn
        assertNotNull(integrator.latchForLocationEpoch(1.0, 1_000L))
        for (k in 1..50) {
            val em = integrator.recordSample(0.5, 0.02, 1.0, 1_000L + k * 20L)
            assertNull("No mid-interval emission expected before 1,500 ms outage", em)
        }
        val exactRate = integrator.latchForLocationEpoch(1.0, 2_000L)
        assertNotNull(exactRate)
        assertEquals("BIKE_HANDLEBAR 1.0 s window must emit exact interval integral 0.5 rad/s", 0.5, exactRate!!, 1e-9)

        // 3. Too-short interval (< 0.05 s) returns null without wiping accumulators
        assertNull(integrator.recordSample(0.4, 0.02, 1.0, 2_020L))
        assertNull(integrator.latchForLocationEpoch(1.0, 2_020L))

        // 4. GNSS outage (>= 1,500 ms after last latch) emits 1-s outage buckets from recordSample()
        var outageEmissions = 0
        var lastOutageRate = Double.NaN
        for (k in 2..150) {
            val tMs = 2_000L + k * 20L
            val em = integrator.recordSample(0.3, 0.02, 1.0, tMs)
            if (em != null) {
                outageEmissions++
                lastOutageRate = em
            }
        }
        assertTrue("GNSS outage >= 1,500 ms must emit >= 2 fallback buckets (got $outageEmissions)", outageEmissions >= 2)
        assertEquals(0.3, lastOutageRate, 1e-6)
    }

    @Test
    @Tst("TST-FIL-090.1")
    fun testNonFiniteWindowAndInvalidSampleGuardsPreserveRingEviction_tstFil090_1() {
        val integrator = WorldYawRateLatchIntegrator()
        assertNull(integrator.recordSample(Double.NaN, 0.02, 1.0, 10L))
        assertNull(integrator.recordSample(0.5, 0.0, 1.0, 20L))
        assertNull(integrator.recordSample(0.5, -0.02, 1.0, 30L))
        assertEquals(0, integrator.ringSize())
        for (k in 1..120) {
            integrator.recordSample(0.1, 0.02, Double.NaN, k * 20L)
        }
        assertTrue(
            "NaN targetWindowSec must still evict ring to ~1.0 s (~50 samples, was ${integrator.ringSize()})",
            integrator.ringSize() in 45..55
        )
        for (k in 121..240) {
            integrator.recordSample(0.1, 0.02, Double.POSITIVE_INFINITY, k * 20L)
        }
        assertTrue(
            "+Infinity targetWindowSec must still evict ring to ~1.0 s (~50 samples, was ${integrator.ringSize()})",
            integrator.ringSize() in 45..55
        )
        integrator.reset()
        assertEquals(0, integrator.ringSize())
    }
}
