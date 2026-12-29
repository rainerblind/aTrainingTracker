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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [RadarStandstillHoldPolicy] sport auto-pause threshold resolution and
 * standstill state transitions (`ATT-10894`, `REQ-TRK-110.1`, `TST-TRK-110.1`).
 */
class RadarOverlaySessionStateTest {

    @Test
    @Tst("TST-TRK-110.1")
    fun resolveStandstillThresholdMps_usesSportConfigAndFallsBackTo3KmhWhenDisabled_tstTrk110_1() {
        val fallbackMps = MyHelper.UserUnit2mps(3.0, MyUnits.METRIC)

        // Enabled bike metric threshold (5 km/h)
        val bikeConfig = TuningConfig(autoPauseBikeEnabled = true, autoPauseBikeSpeedThreshold = 5)
        assertEquals(
            MyHelper.UserUnit2mps(5.0, MyUnits.METRIC),
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(bikeConfig, BSportType.BIKE, MyUnits.METRIC),
            1e-6
        )

        // Enabled bike imperial threshold (2 mph)
        val bikeImperialConfig = TuningConfig(autoPauseBikeEnabled = true, autoPauseBikeSpeedThreshold = 2)
        assertEquals(
            MyHelper.UserUnit2mps(2.0, MyUnits.IMPERIAL),
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(bikeImperialConfig, BSportType.BIKE, MyUnits.IMPERIAL),
            1e-6
        )

        // Disabled bike auto-pause -> fallback to 3.0 km/h (~0.8333 m/s)
        val disabledBike = TuningConfig(autoPauseBikeEnabled = false, autoPauseBikeSpeedThreshold = 5)
        assertEquals(
            fallbackMps,
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(disabledBike, BSportType.BIKE, MyUnits.METRIC),
            1e-6
        )

        // Enabled run & other thresholds vs disabled fallback
        val runEnabled = TuningConfig(autoPauseRunEnabled = true, autoPauseRunSpeedThreshold = 4)
        assertEquals(
            MyHelper.UserUnit2mps(4.0, MyUnits.METRIC),
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(runEnabled, BSportType.RUN, MyUnits.METRIC),
            1e-6
        )
        assertEquals(
            fallbackMps,
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(TuningConfig(autoPauseRunEnabled = false), BSportType.RUN, MyUnits.METRIC),
            1e-6
        )
        val otherEnabled = TuningConfig(autoPauseOtherEnabled = true, autoPauseOtherSpeedThreshold = 2)
        assertEquals(
            MyHelper.UserUnit2mps(2.0, MyUnits.METRIC),
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(otherEnabled, BSportType.UNKNOWN, MyUnits.METRIC),
            1e-6
        )
        assertEquals(
            fallbackMps,
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(TuningConfig(autoPauseOtherEnabled = false), BSportType.UNKNOWN, MyUnits.METRIC),
            1e-6
        )

        // Invalid configured threshold <= 0 safely falls back to 3.0 km/h
        val invalidZero = TuningConfig(autoPauseBikeEnabled = true, autoPauseBikeSpeedThreshold = 0)
        assertEquals(
            fallbackMps,
            RadarStandstillHoldPolicy.resolveStandstillThresholdMps(invalidZero, BSportType.BIKE, MyUnits.METRIC),
            1e-6
        )
    }

    @Test
    @Tst("TST-TRK-110.1")
    fun isRiderInStandstill_enforcesSpeedPrecedenceAutoPauseFallbackAndSafetyGuards_tstTrk110_1() {
        val thresholdMps = MyHelper.UserUnit2mps(3.0, MyUnits.METRIC) // 0.8333... m/s

        // At/below threshold -> standstill immediately even before auto-pause triggers
        assertTrue(RadarStandstillHoldPolicy.isRiderInStandstill(0.0, thresholdMps, isAutoPaused = false))
        assertTrue(RadarStandstillHoldPolicy.isRiderInStandstill(thresholdMps, thresholdMps, isAutoPaused = false))
        assertTrue(RadarStandstillHoldPolicy.isRiderInStandstill(0.5, thresholdMps, isAutoPaused = true))

        // Above threshold -> clears IMMEDIATELY even while isAutoPaused is still in resume debounce
        assertFalse(RadarStandstillHoldPolicy.isRiderInStandstill(thresholdMps + 0.05, thresholdMps, isAutoPaused = false))
        assertFalse(RadarStandstillHoldPolicy.isRiderInStandstill(2.5, thresholdMps, isAutoPaused = true))

        // Absent / non-finite / negative speed -> falls back strictly to isAutoPaused
        assertFalse("Speedless simulator without auto-pause must NOT trigger standstill", RadarStandstillHoldPolicy.isRiderInStandstill(null, thresholdMps, isAutoPaused = false))
        assertTrue("Auto-paused with null speed sensor stays in standstill", RadarStandstillHoldPolicy.isRiderInStandstill(null, thresholdMps, isAutoPaused = true))
        assertFalse(RadarStandstillHoldPolicy.isRiderInStandstill(Double.NaN, thresholdMps, isAutoPaused = false))
        assertTrue(RadarStandstillHoldPolicy.isRiderInStandstill(Double.POSITIVE_INFINITY, thresholdMps, isAutoPaused = true))
        assertFalse(RadarStandstillHoldPolicy.isRiderInStandstill(-1.0, thresholdMps, isAutoPaused = false))
    }
}
