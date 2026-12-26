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
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class AltitudeFormatter : MyFormatter<Number> {
    override fun format(value: Number?): String {
        if (value == null) {
            return "--"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> String.format(Locale.getDefault(), "%.0f", value.toDouble())
            MyUnits.IMPERIAL -> {
                val imperialAlt = value.toDouble() / BANALService.METER_PER_FOOT
                String.format(Locale.getDefault(), "%.0f", imperialAlt)
            }
        }
    }

    @Suppress("FunctionNaming")
    fun format_with_units(value: Number?): String {
        if (value == null || !value.toDouble().isFinite()) {
            return "--"
        }

        val context = TrainingApplication.getAppContext()
        val units = if (context != null) {
            context.getString(MyHelper.getShortAltitudeUnitNameId())
        } else {
            if (TrainingApplication.getUnit() == MyUnits.IMPERIAL) "ft" else "m"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> String.format(Locale.getDefault(), "%,.0f %s", value.toDouble(), units)
            MyUnits.IMPERIAL -> {
                val imperialAlt = value.toDouble() / BANALService.METER_PER_FOOT
                String.format(Locale.getDefault(), "%,.0f %s", imperialAlt, units)
            }
        }
    }

    @Suppress("FunctionNaming")
    fun format_3(value: Number?): String {
        if (value == null) {
            return "--"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> String.format(Locale.getDefault(), "%.3f", value.toDouble())
            MyUnits.IMPERIAL -> {
                val imperialAlt = value.toDouble() / BANALService.METER_PER_FOOT
                String.format(Locale.getDefault(), "%.3f", imperialAlt)
            }
        }
    }

    /**
     * Formats an altitude/ascent value in meters into a compact bar/chart label (`"250m"`, `"820ft"`)
     * honoring [unit] and [locale] (`REQ-UI-2809.1`).
     */
    fun formatCompactWithUnits(
        meters: Double,
        unit: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (!meters.isFinite() || meters <= 0.0) return ""
        return when (unit) {
            MyUnits.IMPERIAL -> {
                val feet = meters / BANALService.METER_PER_FOOT
                if (feet.isFinite()) String.format(locale, "%dft", feet.roundToInt()) else ""
            }
            MyUnits.METRIC -> String.format(locale, "%dm", meters.roundToInt())
        }
    }

    /**
     * Formats an altitude/ascent value in meters as a grouped whole number with units
     * (`"88,450 m"`, `"290,190 ft"`) honoring explicit [unit] and [locale] (`REQ-SPT-010.2`).
     */
    fun formatWholeWithUnits(
        meters: Double,
        unit: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        val safeMeters = if (meters.isFinite()) meters else 0.0
        val value = when (unit) {
            MyUnits.IMPERIAL -> (safeMeters / BANALService.METER_PER_FOOT).roundToLong()
            MyUnits.METRIC -> safeMeters.roundToLong()
        }
        val unitSuffix = if (unit == MyUnits.IMPERIAL) "ft" else "m"
        return "${String.format(locale, "%,d", value)} $unitSuffix"
    }
}
