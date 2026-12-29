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

import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import java.util.Locale

/**
 * Unit-aware formatter for [com.atrainingtracker.banalservice.sensor.SensorType.STEP_LENGTH].
 * Formats internal meters (`m`) to 2 decimal places in Metric (`m`) or Imperial (`ft`, `/ METER_PER_FOOT`)
 * (`REQ-EXP-054.1`, `ATT-8191`).
 */
class StepLengthFormatter : MyFormatter<Number> {

    override fun format(value: Number?): String = format(value, TrainingApplication.getUnit(), Locale.getDefault())

    /** Formats [value] (internal `m`) using explicit [units] and [locale] for deterministic testing. */
    fun format(value: Number?, units: MyUnits, locale: Locale = Locale.getDefault()): String {
        val meters = value?.toDouble()
        if (meters == null || !meters.isFinite() || meters < 0.0) {
            return PLACEHOLDER
        }
        val converted = when (units) {
            MyUnits.METRIC -> meters
            MyUnits.IMPERIAL -> meters / BANALService.METER_PER_FOOT
        }
        return String.format(locale, "%.2f", converted)
    }

    /** Formats [value] (internal `m`) with its resolved unit suffix (`"1.15 m"` / `"3.77 ft"`). */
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
            context.getString(MyHelper.getShortAltitudeUnitNameId())
        } else {
            if (units == MyUnits.IMPERIAL) "ft" else "m"
        }
        return "$formatted $unitLabel"
    }

    companion object {
        private const val PLACEHOLDER = "--"
    }
}
