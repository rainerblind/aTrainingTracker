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

import kotlin.math.roundToLong

/**
 * Pure locale-aware finite decimal and rounded integer parser for user-entered numeric text fields
 * (`REQ-TRK-101.2`, `REQ-SET-136.2`).
 *
 * [parseFiniteDoubleOrNull] accepts explicit ASCII digits `[0-9]` with either `.` or `,` decimal
 * separators and an optional leading `+`/`-` sign, while rejecting non-finite tokens (`NaN`,
 * `Infinity`), overflow, scientific notation, Java numeric suffixes (`d`/`f`), multiple separators,
 * and non-ASCII digits.
 *
 * [parseRoundedIntOrNull] strips grouping whitespace and distinguishes thousands-grouping separators
 * from decimal separators before delegating to [parseFiniteDoubleOrNull] and rounding to [Int].
 */
object LocaleNumberParser {

    private const val HALF_ROUND_EPSILON = 0.5
    private val FINITE_DECIMAL_REGEX = Regex("^[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)$")
    private val SINGLE_GROUPED_INT_REGEX = Regex("^[1-9][0-9]{0,2}(?:[.,][0-9]{3})+$")
    private val COMMA_GROUPED_PREFIX_REGEX = Regex("^[1-9][0-9]{0,2}(?:,[0-9]{3})+$")
    private val DOT_GROUPED_PREFIX_REGEX = Regex("^[1-9][0-9]{0,2}(?:\\.[0-9]{3})+$")
    private val DIGITS_ONLY_REGEX = Regex("^[0-9]*$")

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

    /**
     * Parses [input] into a rounded [Int], stripping whitespace/NBSP grouping and distinguishing
     * thousands-grouping separators (`"1,200"`, `"1.200"`, `"1,234.5"`) from decimal separators
     * (`"250,5"` -> `251`, `"250.9"` -> `251`) before delegating to [parseFiniteDoubleOrNull].
     *
     * @return Rounded [Int], or `null` when [input] is blank, invalid, or overflows [Int].
     */
    fun parseRoundedIntOrNull(input: String): Int? {
        val cleaned = input.takeIf { it.isNotBlank() }
            ?.replace(" ", "")
            ?.replace("\u00A0", "")
            ?.replace("\u202F", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val sign = cleaned?.let { if (it[0] == '+' || it[0] == '-') it[0].toString() else "" }.orEmpty()
        val body = cleaned?.let { if (sign.isNotEmpty()) it.substring(1) else it }.orEmpty()
        val normalizedBody = body.takeIf { it.isNotEmpty() }?.let(::normalizeGroupingSeparators)

        val parsed = normalizedBody?.let { parseFiniteDoubleOrNull(sign + it) }
            ?.takeIf {
                it >= Int.MIN_VALUE.toDouble() - HALF_ROUND_EPSILON &&
                    it < Int.MAX_VALUE.toDouble() + HALF_ROUND_EPSILON
            }
        return parsed?.roundToLong()
            ?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }
            ?.toInt()
    }

    private fun normalizeGroupingSeparators(body: String): String? {
        val hasDot = '.' in body
        val hasComma = ',' in body
        return when {
            hasDot && hasComma -> normalizeMixedSeparators(body)
            hasDot -> normalizeSingleSeparatorType(body, '.')
            hasComma -> normalizeSingleSeparatorType(body, ',')
            else -> body
        }
    }

    private fun normalizeMixedSeparators(body: String): String? {
        val lastDot = body.lastIndexOf('.')
        val lastComma = body.lastIndexOf(',')
        val decimalIdx = maxOf(lastDot, lastComma)
        val groupingRegex = if (lastDot > lastComma) {
            COMMA_GROUPED_PREFIX_REGEX
        } else {
            DOT_GROUPED_PREFIX_REGEX
        }
        val groupingSep = if (lastDot > lastComma) "," else "."
        val intPart = body.substring(0, decimalIdx)
        val fracPart = body.substring(decimalIdx + 1)
        val isValid = groupingRegex.matches(intPart) && DIGITS_ONLY_REGEX.matches(fracPart)
        return if (isValid) intPart.replace(groupingSep, "") + "." + fracPart else null
    }

    private fun normalizeSingleSeparatorType(body: String, sep: Char): String? {
        val sepCount = body.count { it == sep }
        return when {
            sepCount > 1 && !SINGLE_GROUPED_INT_REGEX.matches(body) -> null
            SINGLE_GROUPED_INT_REGEX.matches(body) -> body.replace(sep.toString(), "")
            else -> body
        }
    }
}
