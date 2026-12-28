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

package com.atrainingtracker.trainingtracker.ui.hrv

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.util.Locale

/**
 * Pure-JVM unit tests for [SleepScheduleMath] (`REQ-HRV-055.2`, `TST-HRV-055.1`).
 */
class SleepScheduleMathTest {

    @Test
    @Tst("TST-HRV-055.1")
    fun testComputeDurationMinutes_midnightWrapAndEqualTime_TST_HRV_055_1() {
        // AC 2: 23:15 -> 06:40 = 445m (7h 25m)
        assertEquals(445, SleepScheduleMath.computeDurationMinutes(23 * 60 + 15, 6 * 60 + 40))
        // AC 2: 00:30 -> 07:00 = 390m (6h 30m)
        assertEquals(390, SleepScheduleMath.computeDurationMinutes(30, 7 * 60))
        // Explicit equal-time boundary: 07:00 -> 07:00 = 0m ("0h 00m")
        assertEquals(0, SleepScheduleMath.computeDurationMinutes(7 * 60, 7 * 60))
        assertEquals("0h 00m", SleepScheduleMath.formatDuration(0, Locale.US))
        // Negative inputs normalized via Math.floorMod
        assertEquals(1435, SleepScheduleMath.normalizeMinutes(-5))
        assertEquals(0, SleepScheduleMath.normalizeMinutes(1440))
    }

    @Test
    @Tst("TST-HRV-055.1")
    fun testStepMinutes_wrapsCleanlyAcrossMidnight_TST_HRV_055_1() {
        assertEquals(0, SleepScheduleMath.stepMinutes(23 * 60 + 55, 5))
        assertEquals(23 * 60 + 55, SleepScheduleMath.stepMinutes(0, -5))
        assertEquals(6 * 60 + 35, SleepScheduleMath.stepMinutes(6 * 60 + 30, 5))
        assertEquals(6 * 60 + 25, SleepScheduleMath.stepMinutes(6 * 60 + 30, -5))
    }

    @Test
    @Tst("TST-HRV-055.1")
    fun testRoundToNearest5Minutes_roundsAndWraps2358To0000_TST_HRV_055_1() {
        // AC 3: 06:32 -> 06:30
        assertEquals(6 * 60 + 30, SleepScheduleMath.roundToNearest5Minutes(6, 32))
        assertEquals(6 * 60 + 35, SleepScheduleMath.roundToNearest5Minutes(6, 33))
        assertEquals(6 * 60 + 30, SleepScheduleMath.roundToNearest5Minutes(6, 30))
        // Midnight wrap-around rounding: 23:58 -> 00:00, 23:57 -> 23:55
        assertEquals(0, SleepScheduleMath.roundToNearest5Minutes(23, 58))
        assertEquals(23 * 60 + 55, SleepScheduleMath.roundToNearest5Minutes(23, 57))
    }

    @Test
    @Tst("TST-HRV-055.1")
    fun testResolveSmartDefaultWakeMin_cutoff14hAndZeroGuards_TST_HRV_055_1() {
        val bed2245 = 22 * 60 + 45
        val fallbackWake0615 = 6 * 60 + 15

        // Before cutoff (06:32 < 08:00), valid duration -> 06:30
        assertEquals(
            6 * 60 + 30,
            SleepScheduleMath.resolveSmartDefaultWakeMin(
                nowLocalTime = LocalTime.of(6, 32),
                cutoffHour = 8,
                bedtimeMin = bed2245,
                lastSavedWakeMin = fallbackWake0615
            )
        )

        // At or past cutoff (08:00 >= 08:00, 10:15 >= 08:00) -> fallback 06:15
        assertEquals(
            fallbackWake0615,
            SleepScheduleMath.resolveSmartDefaultWakeMin(
                nowLocalTime = LocalTime.of(8, 0),
                cutoffHour = 8,
                bedtimeMin = bed2245,
                lastSavedWakeMin = fallbackWake0615
            )
        )
        assertEquals(
            fallbackWake0615,
            SleepScheduleMath.resolveSmartDefaultWakeMin(
                nowLocalTime = LocalTime.of(10, 15),
                cutoffHour = 8,
                bedtimeMin = bed2245,
                lastSavedWakeMin = fallbackWake0615
            )
        )

        // Duration > 14h (bed 16:00 -> now 06:30 = 14h 30m = 870m > 840m) -> fallback 06:15
        assertEquals(
            fallbackWake0615,
            SleepScheduleMath.resolveSmartDefaultWakeMin(
                nowLocalTime = LocalTime.of(6, 30),
                cutoffHour = 8,
                bedtimeMin = 16 * 60,
                lastSavedWakeMin = fallbackWake0615
            )
        )

        // Duration == 0m (bed 06:30 -> now 06:32 rounds to 06:30) -> fallback 06:15
        assertEquals(
            fallbackWake0615,
            SleepScheduleMath.resolveSmartDefaultWakeMin(
                nowLocalTime = LocalTime.of(6, 32),
                cutoffHour = 8,
                bedtimeMin = 6 * 60 + 30,
                lastSavedWakeMin = fallbackWake0615
            )
        )
    }

    @Test
    @Tst("TST-HRV-055.1")
    fun testFormatters_hhmmDurationAndRange_TST_HRV_055_1() {
        assertEquals("23:05", SleepScheduleMath.formatTimeHHMM(23 * 60 + 5, Locale.US))
        assertEquals("06:35", SleepScheduleMath.formatTimeHHMM(6 * 60 + 35, Locale.US))
        assertEquals("7h 25m", SleepScheduleMath.formatDuration(445, Locale.US))
        assertEquals("23:05 – 06:35", SleepScheduleMath.formatSleepRange(23 * 60 + 5, 6 * 60 + 35, Locale.US))
    }
}
