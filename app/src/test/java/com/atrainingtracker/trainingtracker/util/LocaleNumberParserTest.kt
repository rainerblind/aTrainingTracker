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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for [LocaleNumberParser] verifying `.`/`,` decimal acceptance and rejection of
 * non-finite, malformed, suffixed, and non-ASCII numeric strings (`REQ-TRK-101.2`, `TST-TRK-101.2`).
 */
class LocaleNumberParserTest {

    @Test
    @Tst("TST-TRK-101.2")
    fun parseFiniteDoubleOrNull_acceptsDotAndCommaDecimalsWithSignAndWhitespace_tstTrk101_2() {
        assertEquals(512.5, LocaleNumberParser.parseFiniteDoubleOrNull("512.5")!!, 1e-9)
        assertEquals(512.5, LocaleNumberParser.parseFiniteDoubleOrNull("512,5")!!, 1e-9)
        assertEquals(0.8, LocaleNumberParser.parseFiniteDoubleOrNull(" 0,8 ")!!, 1e-9)
        assertEquals(0.25, LocaleNumberParser.parseFiniteDoubleOrNull("0,25")!!, 1e-9)
        assertEquals(0.8, LocaleNumberParser.parseFiniteDoubleOrNull(",8")!!, 1e-9)
        assertEquals(0.8, LocaleNumberParser.parseFiniteDoubleOrNull(".8")!!, 1e-9)
        assertEquals(512.0, LocaleNumberParser.parseFiniteDoubleOrNull("512,")!!, 1e-9)
        assertEquals(512.0, LocaleNumberParser.parseFiniteDoubleOrNull("512.")!!, 1e-9)
        assertEquals(-86.5, LocaleNumberParser.parseFiniteDoubleOrNull("-86,5")!!, 1e-9)
        assertEquals(450.2, LocaleNumberParser.parseFiniteDoubleOrNull("+450.2")!!, 1e-9)
        assertEquals(0.0, LocaleNumberParser.parseFiniteDoubleOrNull("0")!!, 1e-9)
    }

    @Test
    @Tst("TST-TRK-101.2")
    fun parseFiniteDoubleOrNull_rejectsNonFiniteOverflowSuffixesMultiSeparatorsAndNonAscii_tstTrk101_2() {
        val invalidInputs = listOf(
            "",
            "   ",
            ".",
            ",",
            "-",
            "+",
            "NaN",
            "Infinity",
            "-Infinity",
            "+Infinity",
            "1e309",
            "1e5",
            "9".repeat(400),
            "0.8d",
            "0.8D",
            "0.8f",
            "0.8F",
            "0x1.0p0",
            "1,2,3",
            "1.2.3",
            "1.234,5",
            "1,234.5",
            "abc",
            "٥١٢,٥",
            "５１２,５"
        )
        for (raw in invalidInputs) {
            assertNull("Expected null for invalid input '$raw'", LocaleNumberParser.parseFiniteDoubleOrNull(raw))
        }
    }

    @Test
    @Tst("TST-SET-136.2", "TST-UI-336.5")
    fun parseRoundedIntOrNull_handlesGroupingSeparatorsDecimalsAndRejectsInvalid_tstSet136_2() {
        assertEquals(1200, LocaleNumberParser.parseRoundedIntOrNull("1,200"))
        assertEquals(1200, LocaleNumberParser.parseRoundedIntOrNull("1.200"))
        assertEquals(251, LocaleNumberParser.parseRoundedIntOrNull("250,5"))
        assertEquals(251, LocaleNumberParser.parseRoundedIntOrNull("250.9"))
        assertEquals(1235, LocaleNumberParser.parseRoundedIntOrNull("1,234.5"))
        assertEquals(1235, LocaleNumberParser.parseRoundedIntOrNull("1.234,5"))
        assertNull(LocaleNumberParser.parseRoundedIntOrNull("1,2.3"))
        assertNull(LocaleNumberParser.parseRoundedIntOrNull("999999999999"))
        assertNull(LocaleNumberParser.parseRoundedIntOrNull("٥١٢"))
    }
}
