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

package com.atrainingtracker.banalservice.sensor

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.IntegerFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Pure-JVM verification suite for Running Dynamics taxonomy, formatters, `MyHelper` units,
 * and automatic `VERTICAL_RATIO` derivation (`REQ-EXP-054.1`, `REQ-EXP-054.2`, `ATT-8191`).
 */
class RunningDynamicsFormattersAndMathTest {

    @Before
    fun setUp() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns null
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
    }

    @After
    fun tearDown() {
        unmockkStatic(TrainingApplication::class)
    }

    @Test
    @Tst("TST-EXP-054.1")
    fun testSensorTypeOrdinalsIconsAndDeviceMapping_preservedAndConsistent() {
        assertEquals(65, SensorType.VERTICAL_OSCILLATION.ordinal)
        assertEquals(66, SensorType.GROUND_CONTACT_TIME.ordinal)
        assertEquals(67, SensorType.ACTIVITY_AND_CARRIAGE_MODE.ordinal)
        assertEquals(68, SensorType.GROUND_CONTACT_BALANCE.ordinal)
        assertEquals(69, SensorType.STEP_LENGTH.ordinal)
        assertEquals(70, SensorType.VERTICAL_RATIO.ordinal)

        val rdSensors = listOf(
            SensorType.VERTICAL_OSCILLATION,
            SensorType.GROUND_CONTACT_TIME,
            SensorType.GROUND_CONTACT_BALANCE,
            SensorType.STEP_LENGTH,
            SensorType.VERTICAL_RATIO
        )
        rdSensors.forEach { sensor ->
            assertEquals(SensorCategory.SPEED_PACE_AND_DISTANCE, sensor.category)
            assertEquals(SensorSubCategory.RUNNING_DYNAMICS, sensor.subCategory)
            assertEquals(R.drawable.ic_cadence, sensor.iconResId)
        }

        val stepDevices = DeviceType.getDeviceTypeList(SensorType.STEP_LENGTH)
        assertTrue(stepDevices.contains(DeviceType.RUN_SPEED))
        assertFalse(stepDevices.contains(DeviceType.HRM))
        // ATT-10359 / REQ-SET-149.4 & ATT-10360 / REQ-FIL-080.2: GROUND_CONTACT_BALANCE is emitted by Polar H10 (HRM, capability-gated) and confidence-gated Smartphone waist-belt (ATT_FUSED)
        assertTrue(DeviceType.getDeviceTypeList(SensorType.GROUND_CONTACT_BALANCE).contains(DeviceType.HRM))
        assertTrue(DeviceType.getDeviceTypeList(SensorType.GROUND_CONTACT_BALANCE).contains(DeviceType.ATT_FUSED))
        assertFalse(DeviceType.getDeviceTypeList(SensorType.VERTICAL_RATIO).contains(DeviceType.HRM))
    }

    @Test
    @Tst("TST-EXP-054.1")
    fun testVerticalOscillationFormatter_metricImperialAndGuards() {
        val formatter = SensorType.VERTICAL_OSCILLATION.myFormatter as VerticalOscillationFormatter
        assertEquals("8.5", formatter.format(8.5, MyUnits.METRIC, Locale.US))
        assertEquals("8.5 cm", formatter.formatWithUnits(8.5, MyUnits.METRIC, Locale.US))
        assertEquals("3.3", formatter.format(8.5, MyUnits.IMPERIAL, Locale.US))
        assertEquals("3.3 in", formatter.formatWithUnits(8.5, MyUnits.IMPERIAL, Locale.US))
        assertEquals("8,5", formatter.format(8.5, MyUnits.METRIC, Locale.GERMANY))

        assertEquals("--", formatter.format(null, MyUnits.METRIC, Locale.US))
        assertEquals("--", formatter.format(Double.NaN, MyUnits.METRIC, Locale.US))
        assertEquals("--", formatter.format(Double.POSITIVE_INFINITY, MyUnits.METRIC, Locale.US))
        assertEquals("--", formatter.format(-1.0, MyUnits.METRIC, Locale.US))
        assertEquals("--", formatter.formatWithUnits(null, MyUnits.IMPERIAL, Locale.US))
    }

    @Test
    @Tst("TST-EXP-054.1")
    fun testGroundContactBalanceFormatter_boundsLocalizedAndDominant() {
        val formatter = SensorType.GROUND_CONTACT_BALANCE.myFormatter as GroundContactBalanceFormatter
        assertEquals("49.8% L / 50.2% R", formatter.format(49.8, Locale.US, "L", "R"))
        assertEquals("50.4% L / 49.6% R", formatter.format(50.4, Locale.US, "L", "R"))
        assertEquals("49,8% G / 50,2% D", formatter.format(49.8, Locale.FRANCE, "G", "D"))

        // Dominant side follows Garmin FIT Left-foot % convention
        assertEquals("50.4% L", formatter.formatDominant(50.4, Locale.US, "L", "R"))
        assertEquals("50.0% L", formatter.formatDominant(50.0, Locale.US, "L", "R"))
        assertEquals("50.2% R", formatter.formatDominant(49.8, Locale.US, "L", "R"))

        // Strict [0.0, 100.0] bounds (reject < 0 and > 100)
        assertEquals("0.0% L / 100.0% R", formatter.format(0.0, Locale.US, "L", "R"))
        assertEquals("100.0% L / 0.0% R", formatter.format(100.0, Locale.US, "L", "R"))
        assertEquals("--", formatter.format(-0.1, Locale.US, "L", "R"))
        assertEquals("--", formatter.format(100.1, Locale.US, "L", "R"))
        assertEquals("--", formatter.format(Double.NaN, Locale.US, "L", "R"))
        assertEquals("--", formatter.format(null, Locale.US, "L", "R"))
        assertEquals("--", formatter.formatDominant(105.0, Locale.US, "L", "R"))

        // Compact single-value left-share formatting + localized unit helper for Extrema table (ATT-10485)
        assertEquals("46.8", formatter.formatLeftShareNumeric(46.8, Locale.US))
        assertEquals("50.9", formatter.formatLeftShareNumeric(50.9, Locale.US))
        assertEquals("53.5", formatter.formatLeftShareNumeric(53.5, Locale.US))
        assertEquals("46,8", formatter.formatLeftShareNumeric(46.8, Locale.GERMANY))
        assertEquals("50,9", formatter.formatLeftShareNumeric(50.9, Locale.GERMANY))
        assertEquals("53,5", formatter.formatLeftShareNumeric(53.5, Locale.GERMANY))
        assertEquals("0.0", formatter.formatLeftShareNumeric(0.0, Locale.US))
        assertEquals("100.0", formatter.formatLeftShareNumeric(100.0, Locale.US))
        assertEquals("--", formatter.formatLeftShareNumeric(-0.1, Locale.US))
        assertEquals("--", formatter.formatLeftShareNumeric(100.1, Locale.US))
        assertEquals("--", formatter.formatLeftShareNumeric(Double.NaN, Locale.US))
        assertEquals("--", formatter.formatLeftShareNumeric(null, Locale.US))

        assertEquals("% L", GroundContactBalanceFormatter.formatLeftShareUnit("L"))
        assertEquals("% G", GroundContactBalanceFormatter.formatLeftShareUnit("G"))
        assertEquals("% I", GroundContactBalanceFormatter.formatLeftShareUnit("I"))
        assertEquals("% S", GroundContactBalanceFormatter.formatLeftShareUnit("S"))
        assertEquals("% E", GroundContactBalanceFormatter.formatLeftShareUnit("E"))
        assertEquals("% 左", GroundContactBalanceFormatter.formatLeftShareUnit("左"))
        assertEquals("% L", GroundContactBalanceFormatter.formatLeftShareUnit("  "))
    }

    @Test
    @Tst("TST-EXP-054.1")
    fun testStepLengthVerticalRatioAndGctFormatters_andMyHelperUnits() {
        val stepFormatter = SensorType.STEP_LENGTH.myFormatter as StepLengthFormatter
        assertEquals("1.15", stepFormatter.format(1.15, MyUnits.METRIC, Locale.US))
        assertEquals("1.15 m", stepFormatter.formatWithUnits(1.15, MyUnits.METRIC, Locale.US))
        assertEquals("3.77", stepFormatter.format(1.15, MyUnits.IMPERIAL, Locale.US))
        assertEquals("3.77 ft", stepFormatter.formatWithUnits(1.15, MyUnits.IMPERIAL, Locale.US))
        assertEquals("--", stepFormatter.format(-0.5, MyUnits.METRIC, Locale.US))
        assertEquals("--", stepFormatter.format(null, MyUnits.IMPERIAL, Locale.US))

        val vrFormatter = SensorType.VERTICAL_RATIO.myFormatter as VerticalRatioFormatter
        assertEquals("8.4", vrFormatter.format(8.4, Locale.US))
        assertEquals("8.4 %", vrFormatter.formatWithUnits(8.4, Locale.US))
        assertEquals("--", vrFormatter.format(-0.1, Locale.US))
        assertEquals("--", vrFormatter.format(Double.NaN, Locale.US))

        val gctFormatter = SensorType.GROUND_CONTACT_TIME.myFormatter as IntegerFormatter
        assertEquals("242", gctFormatter.format(242.4))
        assertEquals("--", gctFormatter.format(null))

        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
        assertEquals(R.string.units_cm, MyHelper.getUnitsId(SensorType.VERTICAL_OSCILLATION))
        assertEquals(R.string.units_cm, MyHelper.getShortUnitsId(SensorType.VERTICAL_OSCILLATION))
        assertEquals(R.string.units_altitude_metric, MyHelper.getUnitsId(SensorType.STEP_LENGTH))
        assertEquals(R.string.units_altitude_short_metric, MyHelper.getShortUnitsId(SensorType.STEP_LENGTH))
        assertEquals(R.string.units_none, MyHelper.getUnitsId(SensorType.GROUND_CONTACT_BALANCE))
        assertEquals(R.string.units_percent, MyHelper.getUnitsId(SensorType.VERTICAL_RATIO))

        every { TrainingApplication.getUnit() } returns MyUnits.IMPERIAL
        assertEquals(R.string.units_inch, MyHelper.getUnitsId(SensorType.VERTICAL_OSCILLATION))
        assertEquals(R.string.units_inch, MyHelper.getShortUnitsId(SensorType.VERTICAL_OSCILLATION))
        assertEquals(R.string.units_altitude_imperial, MyHelper.getUnitsId(SensorType.STEP_LENGTH))
        assertEquals(R.string.units_altitude_short_imperial, MyHelper.getShortUnitsId(SensorType.STEP_LENGTH))
    }

    @Test
    @Tst("TST-EXP-054.2")
    fun testRunningDynamicsMath_deriveAndResolveVerticalRatio() {
        assertEquals(8.5, RunningDynamicsMath.deriveVerticalRatioPct(8.5, 1.00)!!, 1e-6)
        assertEquals(7.5, RunningDynamicsMath.deriveVerticalRatioPct(9.0, 1.20)!!, 1e-6)

        // Out-of-bounds / invalid inputs return null
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(null, 1.00))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(8.5, null))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(8.5, 0.0))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(8.5, 0.1))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(0.5, 1.0))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(26.0, 1.0))
        assertNull(RunningDynamicsMath.deriveVerticalRatioPct(Double.NaN, 1.0))

        // Explicit VR takes precedence over derived VR; fallback derives when absent or invalid
        assertEquals(9.1, RunningDynamicsMath.resolveVerticalRatioPct(9.1, 8.5, 1.00)!!, 1e-6)
        assertEquals(8.5, RunningDynamicsMath.resolveVerticalRatioPct(null, 8.5, 1.00)!!, 1e-6)
        assertEquals(8.5, RunningDynamicsMath.resolveVerticalRatioPct(Double.NaN, 8.5, 1.00)!!, 1e-6)
    }
}
