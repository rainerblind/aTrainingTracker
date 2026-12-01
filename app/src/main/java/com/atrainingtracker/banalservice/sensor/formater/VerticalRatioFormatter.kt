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

import java.util.Locale

/**
 * Formatter for [com.atrainingtracker.banalservice.sensor.SensorType.VERTICAL_RATIO].
 * Formats internal percentage (`%`) to 1 decimal place (`REQ-EXP-054.1`, `ATT-8191`).
 */
class VerticalRatioFormatter : MyFormatter<Number> {

    override fun format(value: Number?): String = format(value, Locale.getDefault())

    /** Formats [value] (internal `%`) using explicit [locale] for deterministic testing. */
    fun format(value: Number?, locale: Locale = Locale.getDefault()): String {
        val ratioPct = value?.toDouble()
        if (ratioPct == null || !ratioPct.isFinite() || ratioPct < 0.0) {
            return PLACEHOLDER
        }
        return String.format(locale, "%.1f", ratioPct)
    }

    /** Formats [value] (internal `%`) with `"%"` unit suffix (`"8.4 %"`). */
    fun formatWithUnits(value: Number?, locale: Locale = Locale.getDefault()): String {
        val formatted = format(value, locale)
        return if (formatted == PLACEHOLDER) PLACEHOLDER else "$formatted %"
    }

    companion object {
        private const val PLACEHOLDER = "--"
    }
}
