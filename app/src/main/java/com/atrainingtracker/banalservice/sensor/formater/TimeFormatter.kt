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

package com.atrainingtracker.banalservice.sensor.formater

import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class TimeFormatter : MyFormatter<Number> {
    override fun format(value: Number?): String {
        if (value == null) {
            return "--:--:--"
        }
        val s = value.toInt()
        val hours = s / SECONDS_PER_HOUR
        val minutes = (s % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = s % SECONDS_PER_MINUTE
        return String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    }

    @Suppress("FunctionNaming", "ReturnCount")
    fun format_with_units(value: Number?): String {
        if (value == null) {
            return "--:--:--"
        }
        var seconds = value.toLong()
        return if (seconds < SECONDS_PER_MINUTE) {
            String.format(Locale.getDefault(), "%d sec", seconds)
        } else if (seconds < SECONDS_PER_HOUR) {
            val minutes = TimeUnit.SECONDS.toMinutes(seconds)
            seconds -= TimeUnit.MINUTES.toSeconds(minutes)
            String.format(Locale.getDefault(), "%d:%02d min", minutes, seconds)
        } else if (seconds < SECONDS_PER_100_HOURS) {
            val hours = TimeUnit.SECONDS.toHours(seconds)
            val minutes = TimeUnit.SECONDS.toMinutes(seconds) - TimeUnit.HOURS.toMinutes(hours)
            seconds = seconds - TimeUnit.HOURS.toSeconds(hours) - TimeUnit.MINUTES.toSeconds(minutes)
            String.format(Locale.getDefault(), "%d:%02d:%02d h", hours, minutes, seconds)
        } else {
            val hours = TimeUnit.SECONDS.toHours(seconds)
            String.format(Locale.getDefault(), "%d h", hours)
        }
    }

    /** Formats signed PR delta: `"0:00"` tie, `"±M:SS"` (<60m), `"±H:MM:SS"` (>=60m) (`REQ-TRK-106.6`). */
    @JvmOverloads
    fun formatSignedDelta(deltaSeconds: Long, locale: Locale = Locale.getDefault()): String {
        if (deltaSeconds == 0L) return String.format(locale, "%d:%02d", 0, 0)
        val sign = if (deltaSeconds < 0L) "-" else "+"
        val absSec = if (deltaSeconds == Long.MIN_VALUE) Long.MAX_VALUE else abs(deltaSeconds)
        return if (absSec < SECONDS_PER_HOUR) {
            String.format(locale, "%s%d:%02d", sign, absSec / SECONDS_PER_MINUTE, absSec % SECONDS_PER_MINUTE)
        } else {
            val hours = absSec / SECONDS_PER_HOUR
            val minutes = (absSec % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
            String.format(locale, "%s%d:%02d:%02d", sign, hours, minutes, absSec % SECONDS_PER_MINUTE)
        }
    }

    /**
     * Formats a duration in seconds into a compact bar/chart label (`"<1m"`, `"45m"`, `"1.5h"`,
     * `"2h"`, `"12h"`) honoring [locale]'s decimal separator (`REQ-UI-2809.1`).
     */
    fun formatCompactDuration(
        durationSeconds: Double,
        locale: Locale = Locale.getDefault()
    ): String {
        if (!durationSeconds.isFinite() || durationSeconds <= 0.0) return ""
        val totalSec = durationSeconds.toLong()
        return when {
            totalSec < SECONDS_PER_MINUTE -> "<1m"
            totalSec < SECONDS_PER_HOUR -> "${totalSec / SECONDS_PER_MINUTE}m"
            totalSec < SECONDS_PER_10_HOURS -> formatSubTenHourCompact(totalSec, locale)
            else -> "${(totalSec / SECONDS_PER_HOUR_DOUBLE).roundToInt()}h"
        }
    }

    private fun formatSubTenHourCompact(totalSec: Long, locale: Locale): String {
        val hours = totalSec / SECONDS_PER_HOUR
        val minutes = (totalSec % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val decimalSep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val frac = (minutes / MINUTES_PER_HOUR_DOUBLE * TENTHS_PER_HOUR).roundToInt()
        return when {
            minutes < MIN_FRACTIONAL_MINUTES || frac == 0 -> "${hours}h"
            frac >= TENTHS_PER_HOUR -> "${hours + 1}h"
            else -> "${hours}${decimalSep}${frac}h"
        }
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60
        private const val SECONDS_PER_HOUR = 3600
        private const val SECONDS_PER_10_HOURS = 10 * 3600
        private const val SECONDS_PER_100_HOURS = 100 * 3600
        private const val MIN_FRACTIONAL_MINUTES = 6
        private const val TENTHS_PER_HOUR = 10
        private const val MINUTES_PER_HOUR_DOUBLE = 60.0
        private const val SECONDS_PER_HOUR_DOUBLE = 3600.0
    }
}
