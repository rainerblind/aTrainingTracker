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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [ZoneNumberParser], verifying delegation to [LocaleNumberParser],
 * space/NBSP stripping, thousands-grouping vs decimal separators, rounding, and null-safety.
 *
 * Covers [TST-UI-336.5] and [TST-SET-136.2].
 */
class ZoneNumberParserTest {

    @Test
    @Tst("TST-UI-336.5")
    fun parseIntOrNull_standardDigits_parsesCorrectly() {
        assertEquals(250, ZoneNumberParser.parseIntOrNull("250"))
        assertEquals(50, ZoneNumberParser.parseIntOrNull("50"))
        assertEquals(600, ZoneNumberParser.parseIntOrNull("600"))
    }

    @Test
    @Tst("TST-UI-336.5")
    fun parseIntOrNull_whitespaceAndNbsp_cleansAndParses() {
        assertEquals(250, ZoneNumberParser.parseIntOrNull(" 250 "))
        assertEquals(250, ZoneNumberParser.parseIntOrNull("\u00A0250\u00A0"))
        assertEquals(250, ZoneNumberParser.parseIntOrNull("2 5 0"))
        assertEquals(1200, ZoneNumberParser.parseIntOrNull("1 200"))
        assertEquals(1200, ZoneNumberParser.parseIntOrNull("1\u00A0200"))
        assertEquals(1200, ZoneNumberParser.parseIntOrNull("1\u202F200"))
    }

    @Test
    @Tst("TST-UI-336.5", "TST-SET-136.2")
    fun parseIntOrNull_thousandsGroupingSeparators_parsesFullInteger() {
        assertEquals(1200, ZoneNumberParser.parseIntOrNull("1,200"))
        assertEquals(1200, ZoneNumberParser.parseIntOrNull("1.200"))
        assertEquals(-1200, ZoneNumberParser.parseIntOrNull("-1,200"))
        assertEquals(12345, ZoneNumberParser.parseIntOrNull("12,345"))
        assertEquals(1234567, ZoneNumberParser.parseIntOrNull("1,234,567"))
        assertEquals(1234567, ZoneNumberParser.parseIntOrNull("1.234.567"))
        assertEquals(1235, ZoneNumberParser.parseIntOrNull("1,234.5"))
        assertEquals(1235, ZoneNumberParser.parseIntOrNull("1.234,5"))
    }

    @Test
    @Tst("TST-UI-336.5", "TST-SET-136.2")
    fun parseIntOrNull_decimalSeparators_roundsHalfUpToInteger() {
        assertEquals(251, ZoneNumberParser.parseIntOrNull("250,5"))
        assertEquals(251, ZoneNumberParser.parseIntOrNull("250.7"))
        assertEquals(251, ZoneNumberParser.parseIntOrNull("250.9"))
        assertEquals(250, ZoneNumberParser.parseIntOrNull("250.4"))
        assertEquals(250, ZoneNumberParser.parseIntOrNull("250,4"))
        assertEquals(0, ZoneNumberParser.parseIntOrNull("0.250"))
        assertEquals(1, ZoneNumberParser.parseIntOrNull(",8"))
    }

    @Test
    @Tst("TST-UI-336.5", "TST-SET-136.2")
    fun parseIntOrNull_invalidAndOverflowStrings_returnsNullSafely() {
        assertNull(ZoneNumberParser.parseIntOrNull(""))
        assertNull(ZoneNumberParser.parseIntOrNull("   "))
        assertNull(ZoneNumberParser.parseIntOrNull("abc"))
        assertNull(ZoneNumberParser.parseIntOrNull("-"))
        assertNull(ZoneNumberParser.parseIntOrNull("!@#"))
        assertNull(ZoneNumberParser.parseIntOrNull("1,2.3"))
        assertNull(ZoneNumberParser.parseIntOrNull("1.2,3"))
        assertNull(ZoneNumberParser.parseIntOrNull("1,2,3"))
        assertNull(ZoneNumberParser.parseIntOrNull("1.2.3"))
        assertNull(ZoneNumberParser.parseIntOrNull("NaN"))
        assertNull(ZoneNumberParser.parseIntOrNull("Infinity"))
        assertNull(ZoneNumberParser.parseIntOrNull("1e5"))
        assertNull(ZoneNumberParser.parseIntOrNull("999999999999"))
    }
}
