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

package com.atrainingtracker.trainingtracker.zones

import com.atrainingtracker.trainingtracker.util.LocaleNumberParser

/**
 * Locale-aware integer number parser for training zone inputs (`REQ-UI-373.9`, `REQ-SET-136.2`).
 *
 * Delegates to canonical [LocaleNumberParser.parseRoundedIntOrNull] to handle standard ASCII digits,
 * whitespace/non-breaking space stripping, thousands-grouping vs decimal separators, and rounding
 * without duplicating parsing logic (`coding_standards.md` §1.1).
 */
object ZoneNumberParser {

    /**
     * Parses a rounded integer from raw text input safely.
     *
     * @param raw Input string from user text field.
     * @return Parsed and rounded integer, or null if input is empty, blank, invalid, or overflows [Int].
     */
    fun parseIntOrNull(raw: String): Int? = LocaleNumberParser.parseRoundedIntOrNull(raw)
}
