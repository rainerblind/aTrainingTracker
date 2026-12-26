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
 * Canonical formatter for slope/gradient percentages across climbs, segments, and UI surfaces (`§1.1`).
 */
class GradeFormatter : MyFormatter<Number> {

    override fun format(value: Number?): String = format(value, Locale.getDefault())

    fun format(value: Number?, locale: Locale = Locale.getDefault()): String {
        val d = value?.toDouble()
        if (d == null || !d.isFinite()) return "--"
        return String.format(locale, "%.1f", d)
    }

    @Suppress("FunctionNaming")
    fun format_with_units(value: Number?): String = formatWithUnits(value, Locale.getDefault())

    fun formatWithUnits(value: Number?, locale: Locale = Locale.getDefault()): String {
        val d = value?.toDouble()
        if (d == null || !d.isFinite()) return "--"
        return String.format(locale, "%.1f%%", d)
    }

    @JvmOverloads
    fun formatAverage(value: Number?, locale: Locale = Locale.getDefault()): String {
        val d = value?.toDouble()
        if (d == null || !d.isFinite()) return "--"
        return String.format(locale, "Ø %.1f%%", d)
    }

    @JvmOverloads
    fun formatMax(value: Number?, locale: Locale = Locale.getDefault()): String {
        val d = value?.toDouble()
        if (d == null || !d.isFinite()) return "--"
        return String.format(locale, "%.1f%% Max", d)
    }
}
