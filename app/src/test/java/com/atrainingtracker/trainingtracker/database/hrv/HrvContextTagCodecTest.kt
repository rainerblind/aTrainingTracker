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

package com.atrainingtracker.trainingtracker.database.hrv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests verifying backward-compatible encoding and parsing of HRV readiness context
 * tags with optional alcohol portions (`REQ-HRV-054`, `TST-HRV-054.1`).
 */
class HrvContextTagCodecTest {

    @Test
    fun encode_serializesAlcoholPortionsAndSortsDeterministically_TST_HRV_054_1() {
        assertNull(HrvContextTagCodec.encode(emptySet(), null))
        assertNull(HrvContextTagCodec.encode(emptySet(), 2))
        assertEquals("Rest,Travel", HrvContextTagCodec.encode(setOf("Travel", "Rest"), null))
        assertEquals("Alcohol:1", HrvContextTagCodec.encode(setOf("Alcohol"), 1))
        assertEquals("Alcohol:2", HrvContextTagCodec.encode(setOf("Alcohol"), 2))
        assertEquals("Alcohol:3", HrvContextTagCodec.encode(setOf("Alcohol"), 3))
        assertEquals("Alcohol:4+", HrvContextTagCodec.encode(setOf("Alcohol"), 4))
        assertEquals("Alcohol:4+", HrvContextTagCodec.encode(setOf("Alcohol"), 7))
        assertEquals(
            "Alcohol:2,Sick,Travel",
            HrvContextTagCodec.encode(setOf("Travel", "Alcohol", "Sick"), 2)
        )
        assertEquals(
            "Alcohol,Rest",
            HrvContextTagCodec.encode(setOf("Rest", "Alcohol"), null)
        )
    }

    @Test
    fun parse_handlesLegacyPlainAlcoholAndQuantifiedPortions_TST_HRV_054_1() {
        // Legacy plain "Alcohol" without count
        val legacySingle = HrvContextTagCodec.parse("Alcohol")
        assertEquals(listOf(ParsedHrvContextTag("Alcohol", count = null, isPlus = false)), legacySingle)
        assertNull(legacySingle.first().formattedCount)
        assertTrue(HrvContextTagCodec.hasAlcoholTag("Alcohol"))
        assertNull(HrvContextTagCodec.extractAlcoholPortions("Alcohol"))

        // Legacy mixed tags
        val legacyMixed = HrvContextTagCodec.parse("Alcohol,Rest")
        assertEquals(
            listOf(
                ParsedHrvContextTag("Alcohol", null, false),
                ParsedHrvContextTag("Rest", null, false)
            ),
            legacyMixed
        )

        // Legacy custom historical tags
        val legacyCustom = HrvContextTagCodec.parse("REST_DAY,GOOD_SLEEP")
        assertEquals(
            listOf(
                ParsedHrvContextTag("REST_DAY", null, false),
                ParsedHrvContextTag("GOOD_SLEEP", null, false)
            ),
            legacyCustom
        )

        // Quantified Alcohol:2 and Alcohol:4+
        val twoDrinks = HrvContextTagCodec.parse("Alcohol:2,Travel")
        assertEquals(
            listOf(
                ParsedHrvContextTag("Alcohol", count = 2, isPlus = false),
                ParsedHrvContextTag("Travel", count = null, isPlus = false)
            ),
            twoDrinks
        )
        assertEquals("2", twoDrinks.first().formattedCount)
        assertEquals(2, HrvContextTagCodec.extractAlcoholPortions("Alcohol:2,Travel"))

        val fourPlus = HrvContextTagCodec.parse("Alcohol:4+,Sick")
        assertEquals(
            listOf(
                ParsedHrvContextTag("Alcohol", count = 4, isPlus = true),
                ParsedHrvContextTag("Sick", count = null, isPlus = false)
            ),
            fourPlus
        )
        assertEquals("4+", fourPlus.first().formattedCount)
        assertEquals(4, HrvContextTagCodec.extractAlcoholPortions("Alcohol:4+,Sick"))

        // Arbitrary integer count from external/future source
        val fiveExact = HrvContextTagCodec.parse("Alcohol:5")
        assertEquals(listOf(ParsedHrvContextTag("Alcohol", count = 5, isPlus = false)), fiveExact)
        assertEquals("5", fiveExact.first().formattedCount)
    }

    @Test
    fun parse_defensivelyHandlesBlankAndMalformedTokens_TST_HRV_054_1() {
        assertEquals(emptyList<ParsedHrvContextTag>(), HrvContextTagCodec.parse(null))
        assertEquals(emptyList<ParsedHrvContextTag>(), HrvContextTagCodec.parse("   "))
        assertEquals(emptyList<ParsedHrvContextTag>(), HrvContextTagCodec.parse(", , :3 ,"))
        assertFalse(HrvContextTagCodec.hasAlcoholTag(null))
        assertFalse(HrvContextTagCodec.hasAlcoholTag("Rest,Travel"))

        assertEquals(
            listOf(ParsedHrvContextTag("Alcohol", count = null, isPlus = false)),
            HrvContextTagCodec.parse("Alcohol:")
        )
        assertEquals(
            listOf(ParsedHrvContextTag("Alcohol", count = null, isPlus = false)),
            HrvContextTagCodec.parse("Alcohol:0")
        )
        assertEquals(
            listOf(ParsedHrvContextTag("Alcohol", count = null, isPlus = false)),
            HrvContextTagCodec.parse("Alcohol:-2")
        )
        assertEquals(
            listOf(ParsedHrvContextTag("Alcohol", count = null, isPlus = false)),
            HrvContextTagCodec.parse("Alcohol:abc")
        )
    }

    @Test
    fun roundTrip_encodeThenParsePreservesAllPortionOptions_TST_HRV_054_1() {
        for (option in HrvContextTagCodec.ALCOHOL_PORTION_OPTIONS) {
            val encoded = HrvContextTagCodec.encode(setOf(HrvContextTagCodec.TAG_ALCOHOL, HrvContextTagCodec.TAG_REST), option)
            val parsed = HrvContextTagCodec.parse(encoded)
            assertEquals(2, parsed.size)
            assertEquals(HrvContextTagCodec.TAG_ALCOHOL, parsed[0].key)
            assertEquals(option, parsed[0].count)
            assertEquals(option >= HrvContextTagCodec.MAX_ALCOHOL_PORTIONS, parsed[0].isPlus)
            assertEquals(HrvContextTagCodec.formatPortionValue(option), parsed[0].formattedCount)
            assertEquals(HrvContextTagCodec.TAG_REST, parsed[1].key)
        }
    }

    @Test
    fun extractAlcoholPortions_resolvesNonNullCountAcrossDuplicateAlcoholTokens_TST_HRV_054_1() {
        assertEquals(2, HrvContextTagCodec.extractAlcoholPortions("Alcohol,Alcohol:2"))
        assertEquals(2, HrvContextTagCodec.extractAlcoholPortions("Alcohol:2,Alcohol"))
        assertEquals(4, HrvContextTagCodec.extractAlcoholPortions("Rest,Alcohol,Alcohol:4+,Travel"))
        assertNull(HrvContextTagCodec.extractAlcoholPortions("Alcohol,Alcohol"))
    }
}
