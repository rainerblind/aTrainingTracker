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

package com.atrainingtracker.trainingtracker.ui.settings.tuning

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Formats pace ceiling values for Expert Settings in Metric (min/km) and Imperial (min/mi).
 * (REQ-UI-243 / ATT-2014 / REQ-SET-158.1)
 */
object TuningPaceCeilingFormatter {

    /**
     * Formats a pace ceiling given in min/km into human-readable text (`REQ-UI-243`, `REQ-SET-157.4`, `REQ-SET-158.1`).
     * In Metric: e.g. "3:00 min/km"
     * In Imperial: converts to min/mi, e.g. "4:50 min/mi"
     * Non-finite, negative, or overflowing values safely return `"-- min/km"` or `"-- min/mi"`.
     */
    @JvmOverloads
    fun formatPaceCeiling(paceMinKm: Float, isMetric: Boolean, context: Context? = null): String {
        val unitLabel = if (isMetric) {
            context?.getString(R.string.units_pace_metric) ?: "min/km"
        } else {
            context?.getString(R.string.units_pace_imperial) ?: "min/mi"
        }
        val totalSecDouble = if (!paceMinKm.isFinite() || paceMinKm < 0f) {
            Double.NaN
        } else if (isMetric) {
            paceMinKm.toDouble() * 60.0
        } else {
            paceMinKm.toDouble() * 60.0 * (BANALService.METER_PER_MILE / 1000.0)
        }
        return if (!totalSecDouble.isFinite() || totalSecDouble < 0.0 || totalSecDouble > Int.MAX_VALUE.toDouble()) {
            "-- $unitLabel"
        } else {
            val totalSec = totalSecDouble.roundToInt()
            String.format(Locale.getDefault(), "%d:%02d %s", totalSec / 60, totalSec % 60, unitLabel)
        }
    }
}
