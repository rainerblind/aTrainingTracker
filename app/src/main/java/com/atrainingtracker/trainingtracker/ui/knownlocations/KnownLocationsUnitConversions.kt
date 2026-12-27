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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import com.atrainingtracker.trainingtracker.util.LocaleNumberParser
import java.util.Locale
import kotlin.math.round

/**
 * Unit conversion and formatting utilities for known start locations.
 *
 * Standards:
 * - Metric Display: 0.1m resolution when decimal, integer meters when whole.
 * - Imperial Display: Nearest whole foot ($1\text{m} = \frac{1}{0.3048}\text{ft}$).
 * - Imperial to Metric Save: $h_{\text{m}} = \text{round}(h_{\text{ft}} \times 0.3048 \times 10.0) / 10.0$.
 *
 * Traceability: REQ-UI-165, TST-UI-117.5.
 */
object KnownLocationsUnitConversions {
    const val FEET_TO_METERS = 0.3048
    private const val TENTHS_SCALE = 10.0
    private const val MIN_VALID_ALTITUDE = -500.0
    private const val MAX_VALID_ALTITUDE = 9000.0
    private const val INVALID_ALTITUDE_PLACEHOLDER = "--"

    /**
     * Converts meters to feet rounded to the nearest whole foot.
     * Returns `0L` for non-finite inputs (`REQ-STB-058.1`).
     */
    fun metersToFeet(meters: Double): Long {
        if (!meters.isFinite()) return 0L
        val rounded = round(meters / FEET_TO_METERS)
        return if (rounded.isFinite()) rounded.toLong() else 0L
    }

    /**
     * Converts feet to meters rounded to 0.1m precision for persistent storage.
     */
    fun feetToMeters(feet: Double): Double {
        if (!feet.isFinite()) return Double.NaN
        return round(feet * FEET_TO_METERS * TENTHS_SCALE) / TENTHS_SCALE
    }

    /**
     * Formats altitude for UI cards and markers based on metric/imperial preference.
     * Returns `"--"` for non-finite inputs (`REQ-STB-058.1`).
     */
    fun formatAltitude(meters: Double, isMetric: Boolean): String {
        if (!meters.isFinite()) return INVALID_ALTITUDE_PLACEHOLDER
        return if (isMetric) {
            val rounded = round(meters * TENTHS_SCALE) / TENTHS_SCALE
            if (!rounded.isFinite()) {
                INVALID_ALTITUDE_PLACEHOLDER
            } else if (rounded % 1.0 == 0.0) {
                "${rounded.toLong()} m"
            } else {
                String.format(Locale.US, "%.1f m", rounded)
            }
        } else {
            val feet = metersToFeet(meters)
            "$feet ft"
        }
    }

    /**
     * Formats altitude for editable text input (without unit suffix).
     * Returns `""` for non-finite inputs (`REQ-STB-058.1`).
     */
    fun formatAltitudeForEdit(meters: Double, isMetric: Boolean): String {
        if (!meters.isFinite()) return ""
        return if (isMetric) {
            val rounded = round(meters * TENTHS_SCALE) / TENTHS_SCALE
            if (!rounded.isFinite()) {
                ""
            } else if (rounded % 1.0 == 0.0) {
                "${rounded.toLong()}"
            } else {
                String.format(Locale.US, "%.1f", rounded)
            }
        } else {
            "${metersToFeet(meters)}"
        }
    }

    /**
     * Parses user input text into meters, handling decimal commas and points (`REQ-STB-058.1`).
     * Converts feet to meters prior to validating `[-500.0, 9000.0]` m bounds so valid imperial
     * elevations (`-1,640 ft .. 29,527 ft`) are accepted cleanly.
     */
    fun parseInputToMeters(input: String, isMetric: Boolean): Double? {
        val parsed = LocaleNumberParser.parseFiniteDoubleOrNull(input) ?: return null
        val meters = if (isMetric) {
            round(parsed * TENTHS_SCALE) / TENTHS_SCALE
        } else {
            feetToMeters(parsed)
        }
        return if (meters.isFinite() && meters in MIN_VALID_ALTITUDE..MAX_VALID_ALTITUDE) {
            meters
        } else {
            null
        }
    }

    /**
     * Formats geofence radius for UI presentation.
     * In Metric mode: "200 m"
     * In Imperial mode: "200 m (656 ft)"
     */
    fun formatRadius(meters: Int, isMetric: Boolean): String {
        return if (isMetric) {
            "$meters m"
        } else {
            val feet = metersToFeet(meters.toDouble())
            "$meters m ($feet ft)"
        }
    }
}
