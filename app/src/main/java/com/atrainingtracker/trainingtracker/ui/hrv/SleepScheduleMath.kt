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

import java.time.LocalTime
import java.util.Locale

/**
 * Pure-JVM math and formatting utilities for Morning Check Bedtime & Wake-up sleep input (`REQ-HRV-055.2`).
 *
 * All clock times are represented as local minutes since midnight in `[0, 1439]`.
 */
object SleepScheduleMath {

    const val MINUTES_PER_HOUR = 60
    const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR // 1440
    const val STEP_MINUTES = 5
    const val MAX_REASONABLE_DEFAULT_DURATION_MIN = 14 * MINUTES_PER_HOUR // 840 (14h)
    const val SLIDER_MIN_MINUTES = 180
    const val SLIDER_MAX_MINUTES = 720
    const val DEFAULT_SLEEP_DURATION_MIN = 450
    private const val ROUND_HALF_STEP_OFFSET = 2

    /**
     * Normalizes any integer minute offset into the canonical local day range `[0, 1439]`
     * using [Math.floorMod] so negative deltas wrap cleanly across midnight.
     */
    @JvmStatic
    fun normalizeMinutes(minutesOfDay: Int): Int = Math.floorMod(minutesOfDay, MINUTES_PER_DAY)

    /**
     * Computes sleep duration in minutes from [bedtimeMin] to [wakeTimeMin] with midnight wrap-around:
     * `Math.floorMod(wakeMin - bedMin, 1440)`.
     *
     * Explicitly returns `0` (`"0h 00m"`) when `normalizeMinutes(bedtimeMin) == normalizeMinutes(wakeTimeMin)`.
     */
    @JvmStatic
    fun computeDurationMinutes(bedtimeMin: Int, wakeTimeMin: Int): Int =
        Math.floorMod(normalizeMinutes(wakeTimeMin) - normalizeMinutes(bedtimeMin), MINUTES_PER_DAY)

    /**
     * Adjusts a clock time by [deltaMinutes] (e.g. `-5` or `+5`), wrapping seamlessly across midnight.
     */
    @JvmStatic
    fun stepMinutes(currentMin: Int, deltaMinutes: Int): Int =
        normalizeMinutes(normalizeMinutes(currentMin) + deltaMinutes)

    /**
     * Rounds a local wall-clock time (`hour`, `minute`) to the nearest 5-minute increment,
     * wrapping `23:58..23:59` cleanly to `00:00` (`0`).
     */
    @JvmStatic
    fun roundToNearest5Minutes(hour: Int, minute: Int): Int {
        val rawMinutes = normalizeMinutes(hour * MINUTES_PER_HOUR + minute)
        val rounded = ((rawMinutes + ROUND_HALF_STEP_OFFSET) / STEP_MINUTES) * STEP_MINUTES
        return normalizeMinutes(rounded)
    }

    /**
     * Resolves the smart default wake-up time on fresh Morning Check launch (`REQ-HRV-055.2`).
     *
     * Uses current local time rounded to the nearest 5 minutes strictly when:
     * 1. [nowLocalTime] is before [cutoffHour] (`nowLocalTime.hour < cutoffHour`, matching Start Screen cutoff), AND
     * 2. The resulting sleep duration from [bedtimeMin] is within `1..MAX_REASONABLE_DEFAULT_DURATION_MIN` (`<= 14h`).
     *
     * Otherwise falls back to [lastSavedWakeMin].
     */
    @JvmStatic
    fun resolveSmartDefaultWakeMin(
        nowLocalTime: LocalTime,
        cutoffHour: Int,
        bedtimeMin: Int,
        lastSavedWakeMin: Int
    ): Int {
        val fallback = normalizeMinutes(lastSavedWakeMin)
        if (nowLocalTime.hour >= cutoffHour) {
            return fallback
        }
        val candidateWake = roundToNearest5Minutes(nowLocalTime.hour, nowLocalTime.minute)
        val candidateDuration = computeDurationMinutes(bedtimeMin, candidateWake)
        return if (candidateDuration in 1..MAX_REASONABLE_DEFAULT_DURATION_MIN) {
            candidateWake
        } else {
            fallback
        }
    }

    /**
     * Formats local minutes since midnight as `HH:MM` (24-hour clock, e.g. `"23:05"`, `"06:35"`).
     */
    @JvmStatic
    fun formatTimeHHMM(minutesOfDay: Int, locale: Locale = Locale.getDefault()): String {
        val normalized = normalizeMinutes(minutesOfDay)
        val hour = normalized / MINUTES_PER_HOUR
        val minute = normalized % MINUTES_PER_HOUR
        return String.format(locale, "%02d:%02d", hour, minute)
    }

    /**
     * Formats a sleep duration in minutes as `"Xh YYm"` (e.g. `"7h 25m"`, `"0h 00m"`).
     */
    @JvmStatic
    fun formatDuration(durationMinutes: Int, locale: Locale = Locale.getDefault()): String {
        val safeMinutes = durationMinutes.coerceAtLeast(0)
        val hours = safeMinutes / MINUTES_PER_HOUR
        val mins = safeMinutes % MINUTES_PER_HOUR
        return String.format(locale, "%dh %02dm", hours, mins)
    }

    /**
     * Formats a recorded bedtime–wake-up pair as `"HH:MM – HH:MM"` (e.g. `"23:05 – 06:35"`).
     */
    @JvmStatic
    fun formatSleepRange(
        bedtimeMin: Int,
        wakeTimeMin: Int,
        locale: Locale = Locale.getDefault()
    ): String = "${formatTimeHHMM(bedtimeMin, locale)} – ${formatTimeHHMM(wakeTimeMin, locale)}"
}
