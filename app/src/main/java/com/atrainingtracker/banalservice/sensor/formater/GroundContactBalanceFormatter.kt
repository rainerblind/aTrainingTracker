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

import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.trainingtracker.TrainingApplication
import java.util.Locale

/**
 * Formatter for [com.atrainingtracker.banalservice.sensor.SensorType.GROUND_CONTACT_BALANCE].
 *
 * Internal value follows Garmin FIT `stance_time_balance` convention: left-foot ground contact share
 * in `[0.0, 100.0]` percent. Values outside `[0.0, 100.0]`, `null`, or non-finite render as `"--"`
 * (`REQ-EXP-054.1`, `ATT-8191`).
 */
class GroundContactBalanceFormatter : MyFormatter<Number> {

    override fun format(value: Number?): String {
        val (leftLabel, rightLabel) = resolveDirectionalLabels()
        return format(value, Locale.getDefault(), leftLabel, rightLabel)
    }

    /** Formats full bilateral symmetry pair (e.g. `"49.8% L / 50.2% R"`). */
    fun format(
        value: Number?,
        locale: Locale = Locale.getDefault(),
        leftLabel: String = DEFAULT_LEFT,
        rightLabel: String = DEFAULT_RIGHT
    ): String {
        val leftPct = value?.toDouble()
        if (!RunningDynamicsMath.isValidGroundContactBalancePct(leftPct)) {
            return PLACEHOLDER
        }
        val rightPct = FULL_PERCENT - leftPct!!
        return String.format(locale, "%.1f%% %s / %.1f%% %s", leftPct, leftLabel, rightPct, rightLabel)
    }

    /**
     * Formats the dominant side only using Garmin FIT left-foot `%` convention:
     * `leftPct >= 50.0` -> `"50.4% L"`, `leftPct < 50.0` -> `"50.2% R"`.
     */
    fun formatDominant(
        value: Number?,
        locale: Locale = Locale.getDefault(),
        leftLabel: String? = null,
        rightLabel: String? = null
    ): String {
        val leftPct = value?.toDouble()
        if (!RunningDynamicsMath.isValidGroundContactBalancePct(leftPct)) {
            return PLACEHOLDER
        }
        val resolvedLabels = if (leftLabel != null && rightLabel != null) {
            leftLabel to rightLabel
        } else {
            resolveDirectionalLabels()
        }
        val (lLabel, rLabel) = resolvedLabels
        val v = leftPct!!
        return if (v >= HALF_PERCENT) {
            String.format(locale, "%.1f%% %s", v, lLabel)
        } else {
            String.format(locale, "%.1f%% %s", FULL_PERCENT - v, rLabel)
        }
    }

    /**
     * Formats the left-foot ground contact share as a single locale-aware 1-decimal number
     * without inline `%` or directional suffix (e.g. `"50.9"` in English, `"50,9"` in German)
     * for compact tabular extrema columns whose unit badge displays `[% L]` (`ATT-10485`).
     *
     * Values outside `[0.0, 100.0]`, `null`, or non-finite render as `"--"`.
     */
    fun formatLeftShareNumeric(
        value: Number?,
        locale: Locale = Locale.getDefault()
    ): String {
        val leftPct = value?.toDouble()
        if (!RunningDynamicsMath.isValidGroundContactBalancePct(leftPct)) {
            return PLACEHOLDER
        }
        return String.format(locale, "%.1f", leftPct)
    }

    private fun resolveDirectionalLabels(): Pair<String, String> {
        val context = TrainingApplication.getAppContext() ?: return DEFAULT_LEFT to DEFAULT_RIGHT
        return runCatching {
            val left = context.getString(R.string.gct_balance_left_short).ifBlank { DEFAULT_LEFT }
            val right = context.getString(R.string.gct_balance_right_short).ifBlank { DEFAULT_RIGHT }
            left to right
        }.getOrDefault(DEFAULT_LEFT to DEFAULT_RIGHT)
    }

    companion object {
        private const val PLACEHOLDER = "--"
        private const val DEFAULT_LEFT = "L"
        private const val DEFAULT_RIGHT = "R"
        private const val HALF_PERCENT = 50.0
        private const val FULL_PERCENT = 100.0

        /**
         * Formats the compact tabular unit label for single-value left-share columns
         * (e.g. `"% L"`, `"% G"`, `"% I"`, `"% S"`, `"% E"`, `"% 左"`), reusing localized
         * [R.string.gct_balance_left_short] (`ATT-10485`).
         */
        fun formatLeftShareUnit(leftLabel: String = DEFAULT_LEFT): String {
            val resolved = leftLabel.ifBlank { DEFAULT_LEFT }
            return "% $resolved"
        }
    }
}
