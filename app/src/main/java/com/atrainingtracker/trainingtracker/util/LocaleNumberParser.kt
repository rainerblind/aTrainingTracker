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

package com.atrainingtracker.trainingtracker.util

/**
 * Pure locale-aware finite decimal parser for user-entered numeric text fields (`REQ-TRK-101.2`).
 *
 * Accepts explicit ASCII digits `[0-9]` with either `.` or `,` decimal separators and an optional
 * leading `+`/`-` sign, while rejecting non-finite tokens (`NaN`, `Infinity`), overflow,
 * scientific notation, Java numeric suffixes (`d`/`f`), multiple separators, and non-ASCII digits.
 */
object LocaleNumberParser {

    private val FINITE_DECIMAL_REGEX = Regex("^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$")

    /**
     * Parses [input] into a finite [Double], accepting both `.` and `,` as decimal separator.
     *
     * @return Finite parsed [Double], or `null` when [input] is blank, malformed, or non-finite.
     */
    fun parseFiniteDoubleOrNull(input: String): Double? {
        val trimmed = input.trim()
        return trimmed
            .takeIf { it.isNotEmpty() && FINITE_DECIMAL_REGEX.matches(it) }
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() }
    }
}
