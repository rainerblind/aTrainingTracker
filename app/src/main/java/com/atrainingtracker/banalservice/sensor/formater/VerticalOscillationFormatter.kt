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

import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import java.util.Locale

/**
 * Unit-aware formatter for [com.atrainingtracker.banalservice.sensor.SensorType.VERTICAL_OSCILLATION].
 * Formats internal centimeters (`cm`) to 1 decimal place in Metric (`cm`) or Imperial (`in`, `/ 2.54`)
 * (`REQ-EXP-054.1`, `ATT-8191`).
 */
class VerticalOscillationFormatter : MyFormatter<Number> {

    override fun format(value: Number?): String = format(value, TrainingApplication.getUnit(), Locale.getDefault())

    /** Formats [value] (internal `cm`) using explicit [units] and [locale] for deterministic testing. */
    fun format(value: Number?, units: MyUnits, locale: Locale = Locale.getDefault()): String {
        val cm = value?.toDouble()
        if (cm == null || !cm.isFinite() || cm < 0.0) {
            return PLACEHOLDER
        }
        val converted = when (units) {
            MyUnits.METRIC -> cm
            MyUnits.IMPERIAL -> cm / RunningDynamicsMath.CM_PER_INCH
        }
        return String.format(locale, "%.1f", converted)
    }

    /** Formats [value] (internal `cm`) with its resolved unit suffix (`"8.5 cm"` / `"3.3 in"`). */
    fun formatWithUnits(
        value: Number?,
        units: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        val formatted = format(value, units, locale)
        if (formatted == PLACEHOLDER) {
            return PLACEHOLDER
        }
        val context = TrainingApplication.getAppContext()
        val unitLabel = if (context != null && units == TrainingApplication.getUnit()) {
            context.getString(MyHelper.getVerticalOscillationUnitNameId())
        } else {
            if (units == MyUnits.IMPERIAL) "in" else "cm"
        }
        return "$formatted $unitLabel"
    }

    companion object {
        private const val PLACEHOLDER = "--"
    }
}
