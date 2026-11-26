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

package com.atrainingtracker.trainingtracker.ui.tracking

import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [WPrimeBatteryMath] verifying mathematical normalization,
 * discrete warning levels, clamping bounds, stale transitions, and denominator stability
 * conforming to REQ-UI-416.2 and TST-UI-379.1.
 */
class WPrimeBatteryMathTest {

    @Test
    fun testBatteryNormalizationAcrossLevels() {
        // TST-UI-379.1 / ATT-9726: 5-zone anaerobic reserve scale (80/50/25/10% -> Zone1..Zone5)
        val now = 10_000L

        // 1. Full (80..100%): 18.0 kJ / 20.0 kJ -> 90% (Zone1 Lime)
        val stateFull = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 18.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(18.0, stateFull.remainingKj!!, 1e-4)
        assertEquals(20.0, stateFull.totalKj, 1e-4)
        assertEquals(90, stateFull.percentage)
        assertEquals(0.90f, stateFull.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.FULL, stateFull.warningLevel)
        assertEquals(TTColor.Zone1, stateFull.batteryColor)
        assertFalse(stateFull.isWarning)
        assertFalse(stateFull.isStale)

        // 2. Normal (50..79%): 13.0 kJ / 20.0 kJ -> 65% (Zone2 Green)
        val stateNormal = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 13.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(13.0, stateNormal.remainingKj!!, 1e-4)
        assertEquals(65, stateNormal.percentage)
        assertEquals(0.65f, stateNormal.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.NORMAL, stateNormal.warningLevel)
        assertEquals(TTColor.Zone2, stateNormal.batteryColor)
        assertFalse(stateNormal.isWarning)
        assertFalse(stateNormal.isStale)

        // 3. Low (25..49%): 7.0 kJ / 20.0 kJ -> 35% (Zone3 Orange)
        val stateLow = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 7.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(7.0, stateLow.remainingKj!!, 1e-4)
        assertEquals(35, stateLow.percentage)
        assertEquals(0.35f, stateLow.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.LOW, stateLow.warningLevel)
        assertEquals(TTColor.Zone3, stateLow.batteryColor)
        assertFalse(stateLow.isWarning)
        assertFalse(stateLow.isStale)

        // 4. Critical (10..24%): 3.5 kJ / 20.0 kJ -> 18% (Zone4 Red, warning border ON)
        val stateCritical = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 3.5,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(3.5, stateCritical.remainingKj!!, 1e-4)
        assertEquals(18, stateCritical.percentage)
        assertEquals(0.175f, stateCritical.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.CRITICAL, stateCritical.warningLevel)
        assertEquals(TTColor.Zone4, stateCritical.batteryColor)
        assertTrue(stateCritical.isWarning)
        assertFalse(stateCritical.isStale)

        // 5. Depleted / Exhausted (0..9%): 1.0 kJ / 20.0 kJ -> 5% (Zone5 Violet, warning border ON)
        val stateExhausted = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 1.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(1.0, stateExhausted.remainingKj!!, 1e-4)
        assertEquals(5, stateExhausted.percentage)
        assertEquals(0.05f, stateExhausted.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.DEPLETED, stateExhausted.warningLevel)
        assertEquals(TTColor.Zone5, stateExhausted.batteryColor)
        assertTrue(stateExhausted.isWarning)
        assertFalse(stateExhausted.isStale)

        // 6. Fully empty (0%): 0.0 kJ / 20.0 kJ -> 0% (Zone5 Violet, warning border ON)
        val stateDepleted = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 0.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(0.0, stateDepleted.remainingKj!!, 1e-4)
        assertEquals(0, stateDepleted.percentage)
        assertEquals(0.0f, stateDepleted.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.DEPLETED, stateDepleted.warningLevel)
        assertEquals(TTColor.Zone5, stateDepleted.batteryColor)
        assertTrue(stateDepleted.isWarning)
        assertFalse(stateDepleted.isStale)
    }

    @Test
    fun testExactFiveZoneBoundaries_andThemeContrastTokens() {
        // TST-UI-379.1 / ATT-9726: Exact 80/50/25/10% boundaries + WCAG AA Light/Dark contrast tokens
        val now = 10_000L
        fun pctState(pct: Int) = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = pct.toDouble(),
            totalKj = 100.0,
            timestampMs = now,
            nowMs = now
        )

        assertEquals(WPrimeWarningLevel.FULL, pctState(80).warningLevel)
        assertEquals(TTColor.Zone1, pctState(80).batteryColor)
        assertFalse(pctState(80).isWarning)

        assertEquals(WPrimeWarningLevel.NORMAL, pctState(79).warningLevel)
        assertEquals(TTColor.Zone2, pctState(79).batteryColor)
        assertEquals(WPrimeWarningLevel.NORMAL, pctState(50).warningLevel)
        assertEquals(TTColor.Zone2, pctState(50).batteryColor)
        assertFalse(pctState(50).isWarning)

        assertEquals(WPrimeWarningLevel.LOW, pctState(49).warningLevel)
        assertEquals(TTColor.Zone3, pctState(49).batteryColor)
        assertEquals(WPrimeWarningLevel.LOW, pctState(25).warningLevel)
        assertEquals(TTColor.Zone3, pctState(25).batteryColor)
        assertFalse("25% is still LOW (not warning)", pctState(25).isWarning)

        assertEquals(WPrimeWarningLevel.CRITICAL, pctState(24).warningLevel)
        assertEquals(TTColor.Zone4, pctState(24).batteryColor)
        assertTrue("24% (<25%) must trigger warning", pctState(24).isWarning)
        assertEquals(WPrimeWarningLevel.CRITICAL, pctState(10).warningLevel)
        assertEquals(TTColor.Zone4, pctState(10).batteryColor)
        assertTrue("10% (<25%) must trigger warning", pctState(10).isWarning)

        assertEquals(WPrimeWarningLevel.DEPLETED, pctState(9).warningLevel)
        assertEquals(TTColor.Zone5, pctState(9).batteryColor)
        assertTrue("9% (<10%) must keep warning", pctState(9).isWarning)

        // High-contrast theme stroke mapping preserves Zone1StrokeLight..Zone5StrokeDark
        assertEquals(TTColor.Zone1StrokeLight, TTColor.resolveZoneStrokeContrast(TTColor.Zone1, isDarkTheme = false))
        assertEquals(TTColor.Zone2StrokeLight, TTColor.resolveZoneStrokeContrast(TTColor.Zone2, isDarkTheme = false))
        assertEquals(TTColor.Zone3StrokeLight, TTColor.resolveZoneStrokeContrast(TTColor.Zone3, isDarkTheme = false))
        assertEquals(TTColor.Zone4StrokeLight, TTColor.resolveZoneStrokeContrast(TTColor.Zone4, isDarkTheme = false))
        assertEquals(TTColor.Zone5StrokeLight, TTColor.resolveZoneStrokeContrast(TTColor.Zone5, isDarkTheme = false))

        assertEquals(TTColor.Zone1StrokeDark, TTColor.resolveZoneStrokeContrast(TTColor.Zone1, isDarkTheme = true))
        assertEquals(TTColor.Zone2StrokeDark, TTColor.resolveZoneStrokeContrast(TTColor.Zone2, isDarkTheme = true))
        assertEquals(TTColor.Zone3StrokeDark, TTColor.resolveZoneStrokeContrast(TTColor.Zone3, isDarkTheme = true))
        assertEquals(TTColor.Zone4StrokeDark, TTColor.resolveZoneStrokeContrast(TTColor.Zone4, isDarkTheme = true))
        assertEquals(TTColor.Zone5StrokeDark, TTColor.resolveZoneStrokeContrast(TTColor.Zone5, isDarkTheme = true))
    }

    @Test
    fun testClampingBounds() {
        val now = 10_000L

        // Remaining > Total: 25.0 kJ / 20.0 kJ -> 100%, fraction 1.0f
        val stateOver = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 25.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(20.0, stateOver.remainingKj!!, 1e-4)
        assertEquals(100, stateOver.percentage)
        assertEquals(1.0f, stateOver.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.FULL, stateOver.warningLevel)
        assertEquals(TTColor.Zone1, stateOver.batteryColor)

        // Remaining < 0: -5.0 kJ / 20.0 kJ -> 0%, fraction 0.0f
        val stateNegative = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = -5.0,
            totalKj = 20.0,
            timestampMs = now,
            nowMs = now
        )
        assertEquals(0.0, stateNegative.remainingKj!!, 1e-4)
        assertEquals(0, stateNegative.percentage)
        assertEquals(0.0f, stateNegative.batteryFraction!!, 1e-4f)
        assertEquals(WPrimeWarningLevel.DEPLETED, stateNegative.warningLevel)
        assertTrue(stateNegative.isWarning)
    }

    @Test
    fun testStaleTransition() {
        val timestamp = 10_000L

        // Fresh telemetry: exactly 3000 ms delta -> NOT stale
        val stateFresh = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 15.0,
            totalKj = 20.0,
            timestampMs = timestamp,
            nowMs = timestamp + 3000L
        )
        assertFalse(stateFresh.isStale)
        assertEquals(0.75f, stateFresh.batteryFraction!!, 1e-4f)

        // Expired telemetry: 3001 ms delta -> STALE
        val stateExpired = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = 15.0,
            totalKj = 20.0,
            timestampMs = timestamp,
            nowMs = timestamp + 3001L
        )
        assertTrue(stateExpired.isStale)
        assertNull(stateExpired.batteryFraction)
        assertEquals(0, stateExpired.percentage)
        assertFalse("Stale state must not trigger warning alert", stateExpired.isWarning)

        // Null telemetry
        val stateNull = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = null,
            totalKj = 20.0,
            timestampMs = timestamp,
            nowMs = timestamp
        )
        assertTrue(stateNull.isStale)
        assertNull(stateNull.batteryFraction)

        // Non-finite telemetry (NaN / Infinity)
        val stateNaN = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = Double.NaN,
            totalKj = 20.0,
            timestampMs = timestamp,
            nowMs = timestamp
        )
        assertTrue(stateNaN.isStale)

        val stateInf = WPrimeBatteryMath.calculateBatteryState(
            remainingKj = Double.POSITIVE_INFINITY,
            totalKj = 20.0,
            timestampMs = timestamp,
            nowMs = timestamp
        )
        assertTrue(stateInf.isStale)
    }

    @Test
    fun testMidSessionParameterChangeClamping() {
        val now = 10_000L
        val remaining = 10.0 // 10 kJ remaining

        // Baseline 20 kJ -> 50%
        val state20 = WPrimeBatteryMath.calculateBatteryState(remaining, 20.0, now, now)
        assertEquals(0.50f, state20.batteryFraction!!, 1e-4f)
        assertEquals(50, state20.percentage)

        // Baseline changed to 25 kJ -> 40%
        val state25 = WPrimeBatteryMath.calculateBatteryState(remaining, 25.0, now, now)
        assertEquals(0.40f, state25.batteryFraction!!, 1e-4f)
        assertEquals(40, state25.percentage)

        // Baseline changed to 15 kJ -> 67%
        val state15 = WPrimeBatteryMath.calculateBatteryState(remaining, 15.0, now, now)
        assertEquals(10.0f / 15.0f, state15.batteryFraction!!, 1e-4f)
        assertEquals(67, state15.percentage)

        // Baseline reduced below remaining (e.g. 8 kJ) -> clamped to 8 kJ (100%)
        val state8 = WPrimeBatteryMath.calculateBatteryState(remaining, 8.0, now, now)
        assertEquals(8.0, state8.remainingKj!!, 1e-4)
        assertEquals(1.0f, state8.batteryFraction!!, 1e-4f)
        assertEquals(100, state8.percentage)
    }

    @Test
    fun testDenominatorChangeStability() {
        val now = 10_000L
        val remaining = 10.0

        // As capacity changes 20 -> 25 -> 15 kJ, batteryFraction smoothly updates proportionally
        val f1 = WPrimeBatteryMath.calculateBatteryState(remaining, 20.0, now, now).batteryFraction!!
        val f2 = WPrimeBatteryMath.calculateBatteryState(remaining, 25.0, now, now).batteryFraction!!
        val f3 = WPrimeBatteryMath.calculateBatteryState(remaining, 15.0, now, now).batteryFraction!!

        assertEquals(0.50f, f1, 1e-4f)
        assertEquals(0.40f, f2, 1e-4f)
        assertEquals(0.6667f, f3, 1e-4f)
        assertTrue("Fraction must be between 0 and 1 without reset", f1 in 0f..1f && f2 in 0f..1f && f3 in 0f..1f)
    }

    @Test
    fun testZeroOrNegativeTotalKj() {
        val now = 10_000L
        val stateZero = WPrimeBatteryMath.calculateBatteryState(10.0, 0.0, now, now)
        assertTrue(stateZero.isStale)
        assertNull(stateZero.batteryFraction)
        assertFalse(stateZero.isWarning)

        val stateNegative = WPrimeBatteryMath.calculateBatteryState(10.0, -10.0, now, now)
        assertTrue(stateNegative.isStale)
        assertNull(stateNegative.batteryFraction)
        assertFalse(stateNegative.isWarning)

        // ATT-9726 Bounce 1: Non-finite totalKj (NaN / +Infinity / -Infinity) must NEVER crash roundToInt or emit non-stale warning
        for (invalidTotal in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val stateInvalid = WPrimeBatteryMath.calculateBatteryState(10.0, invalidTotal, now, now)
            assertTrue("totalKj=$invalidTotal must transition to stale", stateInvalid.isStale)
            assertNull("totalKj=$invalidTotal must clear batteryFraction", stateInvalid.batteryFraction)
            assertFalse("totalKj=$invalidTotal must not trigger warning", stateInvalid.isWarning)
            assertTrue("Sanitized totalKj must be finite >= 1.0", stateInvalid.totalKj.isFinite() && stateInvalid.totalKj >= 1.0)
        }
    }
}
