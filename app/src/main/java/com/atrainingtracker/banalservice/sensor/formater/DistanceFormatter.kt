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
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class DistanceFormatter : MyFormatter<Number> {
    override fun format(value: Number?): String {
        if (value == null) {
            return "--"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> {
                val km = value.toDouble() / METERS_PER_KILOMETER
                String.format(Locale.getDefault(), "%.2f", km)
            }
            MyUnits.IMPERIAL -> {
                val miles = value.toDouble() / BANALService.METER_PER_MILE
                String.format(Locale.getDefault(), "%.2f", miles)
            }
        }
    }

    @Suppress("FunctionNaming")
    fun format_with_units(value: Number?): String {
        if (value == null) {
            return "--"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> formatMetricWithUnits(value)
            MyUnits.IMPERIAL -> formatImperialWithUnits(value)
        }
    }

    private fun formatMetricWithUnits(value: Number): String {
        val intVal = value.toInt()
        val km = value.toDouble() / METERS_PER_KILOMETER
        return when {
            intVal < METERS_THRESHOLD_KM -> String.format(Locale.getDefault(), "%d m", intVal)
            intVal < DISTANCE_100_KM -> String.format(Locale.getDefault(), "%.2f km", km)
            intVal < DISTANCE_1000_KM -> String.format(Locale.getDefault(), "%.1f km", km)
            else -> String.format(Locale.getDefault(), "%,.0f km", km)
        }
    }

    private fun formatImperialWithUnits(value: Number): String {
        val d = value.toDouble()
        val miles = d / BANALService.METER_PER_MILE
        val feet = d / BANALService.METER_PER_FOOT
        return when {
            d < IMPERIAL_FEET_THRESHOLD -> String.format(Locale.getDefault(), "%.0f ft", feet)
            d < IMPERIAL_MILE_THRESHOLD -> String.format(Locale.getDefault(), "%.2f mile", miles)
            else -> String.format(Locale.getDefault(), "%,.0f mile", miles)
        }
    }

    @Suppress("FunctionNaming")
    fun format_3(value: Number?): String {
        if (value == null) {
            return "--"
        }

        return when (TrainingApplication.getUnit()) {
            MyUnits.METRIC -> {
                val km = value.toDouble() / METERS_PER_KILOMETER
                String.format(Locale.getDefault(), "%.3f", km)
            }
            MyUnits.IMPERIAL -> {
                val miles = value.toDouble() / BANALService.METER_PER_MILE
                String.format(Locale.getDefault(), "%.3f", miles)
            }
        }
    }

    /**
     * Formats a distance in meters into a compact bar/chart label (`"850m"`, `"8.5km"`, `"42km"`,
     * `"<0.1mi"`, `"5.3mi"`, `"26mi"`) honoring [unit] and [locale] (`REQ-UI-2809.1`).
     */
    fun formatCompactWithUnits(
        meters: Double,
        unit: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (!meters.isFinite() || meters <= 0.0) return ""
        return when (unit) {
            MyUnits.IMPERIAL -> {
                val miles = meters / BANALService.METER_PER_MILE
                val decimalSep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
                when {
                    miles < COMPACT_IMPERIAL_MIN_MILES -> "<0${decimalSep}1mi"
                    miles < COMPACT_IMPERIAL_TEN_MILES -> String.format(locale, "%.1fmi", miles)
                    else -> "${miles.roundToInt()}mi"
                }
            }
            MyUnits.METRIC -> when {
                meters < METERS_PER_KILOMETER -> "${meters.roundToInt()}m"
                meters < COMPACT_METRIC_TEN_KM -> String.format(locale, "%.1fkm", meters / METERS_PER_KILOMETER)
                else -> "${(meters / METERS_PER_KILOMETER).roundToInt()}km"
            }
        }
    }

    /**
     * Formats an official race/event distance in meters with adaptive precision (`"400 m"`,
     * `"10 km"`, `"21.1 km"`, `"42.20 km"`, `"0.25 mi"`, `"10 mi"`, `"13.1 mi"`) honoring [unit]
     * and [locale] (`REQ-UI-2809.1`).
     */
    fun formatOfficialWithUnits(
        meters: Double,
        unit: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        if (!meters.isFinite() || meters <= 0.0) return "--"
        return when (unit) {
            MyUnits.METRIC -> formatOfficialMetric(meters, locale)
            MyUnits.IMPERIAL -> formatOfficialImperial(meters, locale)
        }
    }

    private fun formatOfficialMetric(meters: Double, locale: Locale): String {
        if (meters < METERS_PER_KILOMETER) {
            return String.format(locale, "%d m", meters.roundToInt().coerceAtLeast(1))
        }
        val km = meters / METERS_PER_KILOMETER
        val kmTenths = km * OFFICIAL_TENTH_MULTIPLIER
        return when {
            abs(km - km.roundToInt()) < OFFICIAL_WHOLE_TOLERANCE ->
                String.format(locale, "%d km", km.roundToInt())
            abs(kmTenths - kmTenths.roundToInt()) < OFFICIAL_TENTH_TOLERANCE ->
                String.format(locale, "%.1f km", km)
            else -> String.format(locale, "%.2f km", km)
        }
    }

    private fun formatOfficialImperial(meters: Double, locale: Locale): String {
        val miles = meters / BANALService.METER_PER_MILE
        return when {
            miles < OFFICIAL_IMPERIAL_HALF_MILE -> String.format(locale, "%.2f mi", miles)
            abs(miles - miles.roundToInt()) < OFFICIAL_WHOLE_TOLERANCE ->
                String.format(locale, "%d mi", miles.roundToInt())
            else -> String.format(locale, "%.1f mi", miles)
        }
    }

    /**
     * Formats a distance in meters with fixed decimal precision (`"20,529.0 km"`, `"12,756.1 mi"`,
     * `"4,200 mi"`) honoring explicit [unit] and [locale] (`REQ-SPT-010.2`).
     */
    fun formatWithPrecision(
        meters: Double,
        decimals: Int,
        unit: MyUnits = TrainingApplication.getUnit(),
        locale: Locale = Locale.getDefault()
    ): String {
        val safeMeters = if (meters.isFinite()) meters else 0.0
        val pattern = if (decimals <= 0) "%,.0f" else "%,.${decimals}f"
        val value = when (unit) {
            MyUnits.IMPERIAL -> safeMeters / BANALService.METER_PER_MILE
            MyUnits.METRIC -> safeMeters / METERS_PER_KILOMETER
        }
        val unitSuffix = if (unit == MyUnits.IMPERIAL) "mi" else "km"
        return "${String.format(locale, pattern, value)} $unitSuffix"
    }

    companion object {
        private const val METERS_PER_KILOMETER = 1000.0
        private const val METERS_THRESHOLD_KM = 1000
        private const val DISTANCE_100_KM = 100_000
        private const val DISTANCE_1000_KM = 1_000_000
        private const val IMPERIAL_FEET_THRESHOLD = 1000.0
        private const val IMPERIAL_MILE_THRESHOLD = 1609344.0
        private const val COMPACT_IMPERIAL_MIN_MILES = 0.1
        private const val COMPACT_IMPERIAL_TEN_MILES = 10.0
        private const val COMPACT_METRIC_TEN_KM = 10_000.0
        private const val OFFICIAL_WHOLE_TOLERANCE = 0.01
        private const val OFFICIAL_TENTH_TOLERANCE = 0.05
        private const val OFFICIAL_TENTH_MULTIPLIER = 10.0
        private const val OFFICIAL_IMPERIAL_HALF_MILE = 0.5
        private const val SESSION_TEN_UNIT_THRESHOLD = 10.0
        private const val SESSION_INTEGER_TOLERANCE = 0.05

        /**
         * Formats total session distance for workout auto-naming honoring [unit] and [locale]
         * (`REQ-TRK-012`, `REQ-DAT-055.4`, `docs/coding_standards.md §1.1`).
         *
         * - `< 10.0` units: 1 decimal place (`"8.2 km"`, `"5.1 mi"`).
         * - `>= 10.0` units: 0 decimal places when within `0.05` of an integer (`"42 km"`, `"26 mi"`),
         *   otherwise 1 decimal place (`"42.5 km"`, `"26.2 mi"`).
         */
        @JvmStatic
        @JvmOverloads
        fun formatSessionDistance(
            distanceMeters: Double,
            unit: MyUnits = TrainingApplication.getUnit(),
            locale: Locale = Locale.getDefault()
        ): String {
            val isImperial = unit == MyUnits.IMPERIAL
            val dist = if (isImperial) {
                distanceMeters / BANALService.METER_PER_MILE
            } else {
                distanceMeters / METERS_PER_KILOMETER
            }
            val unitStr = shortUnitSuffix(unit)
            return if (dist < SESSION_TEN_UNIT_THRESHOLD) {
                String.format(locale, "%.1f %s", dist, unitStr)
            } else {
                val rounded = Math.round(dist)
                if (abs(dist - rounded) < SESSION_INTEGER_TOLERANCE) {
                    String.format(locale, "%d %s", rounded, unitStr)
                } else {
                    String.format(locale, "%.1f %s", dist, unitStr)
                }
            }
        }

        /**
         * Converts raw distance in meters into user display units (`km` or `mi`) safely (`REQ-SPT-011.3`).
         */
        fun metersToUserUnit(
            meters: Double,
            unit: MyUnits = TrainingApplication.getUnit()
        ): Double {
            if (!meters.isFinite()) return 0.0
            val converted = when (unit) {
                MyUnits.IMPERIAL -> meters / BANALService.METER_PER_MILE
                MyUnits.METRIC -> meters / METERS_PER_KILOMETER
            }
            return if (converted.isFinite()) converted else 0.0
        }

        /**
         * Returns the canonical short distance suffix (`"mi"` or `"km"`) for [unit] (`REQ-SPT-011.3`).
         */
        fun shortUnitSuffix(unit: MyUnits = TrainingApplication.getUnit()): String =
            if (unit == MyUnits.IMPERIAL) "mi" else "km"
    }
}
