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

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.ln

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

    @Test
    @Tst("TST-HRV-054.4")
    fun encodeAndParse_structuredInjuredAndSick_preservesSeverityAllCanonicalKeysAndSiblingTags_TST_HRV_054_4() {
        val injuredDetails = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_MODERATE,
            detailKeys = HrvContextTagCodec.INJURED_REGION_KEYS.toSet(),
            note = "left outer knee"
        )
        val sickDetails = StructuredHrvTagDetails(
            severity = HrvContextTagCodec.SEVERITY_SEVERE,
            detailKeys = HrvContextTagCodec.SICK_SYMPTOM_KEYS.toSet(),
            note = "38.5C chills"
        )

        val encoded = HrvContextTagCodec.encode(
            selectedTags = setOf(
                HrvContextTagCodec.TAG_TRAVEL,
                HrvContextTagCodec.TAG_INJURED,
                HrvContextTagCodec.TAG_SICK,
                HrvContextTagCodec.TAG_ALCOHOL
            ),
            alcoholPortions = 2,
            injuredDetails = injuredDetails,
            sickDetails = sickDetails
        )
        assertNotNull(encoded)

        val parsed = HrvContextTagCodec.parse(encoded)
        assertEquals(4, parsed.size)
        assertEquals(HrvContextTagCodec.TAG_ALCOHOL, parsed[0].key)
        assertEquals(2, parsed[0].count)

        assertEquals(HrvContextTagCodec.TAG_INJURED, parsed[1].key)
        assertEquals(HrvContextTagCodec.SEVERITY_MODERATE, parsed[1].severity)
        assertEquals(HrvContextTagCodec.INJURED_REGION_KEYS, parsed[1].detailKeys)
        assertEquals("left outer knee", parsed[1].note)
        assertEquals(10, parsed[1].detailKeys.size)
        assertEquals(HrvContextTagCodec.DETAIL_OTHER, parsed[1].detailKeys.last())

        assertEquals(HrvContextTagCodec.TAG_SICK, parsed[2].key)
        assertEquals(HrvContextTagCodec.SEVERITY_SEVERE, parsed[2].severity)
        assertEquals(HrvContextTagCodec.SICK_SYMPTOM_KEYS, parsed[2].detailKeys)
        assertEquals("38.5C chills", parsed[2].note)
        assertEquals(7, parsed[2].detailKeys.size)
        assertEquals(HrvContextTagCodec.DETAIL_OTHER, parsed[2].detailKeys.last())

        assertEquals(HrvContextTagCodec.TAG_TRAVEL, parsed[3].key)
    }

    @Test
    @Tst("TST-HRV-054.4")
    fun roundTrip_notesWithDelimitersQuotesPercentAndUnicode_neverCorruptsTokenSplitting_TST_HRV_054_4() {
        val trickyInjuredNote = "left outer knee, stairs: 50%; a|b=c \"quoted\" 'ok' äöüß łóżko 左膝"
        val trickySickNote = "38,5°C; %2C literal: throat|headache=100%"

        val encoded = HrvContextTagCodec.encode(
            selectedTags = setOf(
                HrvContextTagCodec.TAG_INJURED,
                HrvContextTagCodec.TAG_SICK,
                HrvContextTagCodec.TAG_ALCOHOL,
                HrvContextTagCodec.TAG_REST
            ),
            alcoholPortions = 4,
            injuredDetails = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
                note = trickyInjuredNote
            ),
            sickDetails = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MILD,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER, HrvContextTagCodec.SYMPTOM_SORE_THROAT),
                note = trickySickNote
            )
        )
        assertNotNull(encoded)
        // Top-level comma count must match exactly 4 tags (3 commas)
        assertEquals(3, encoded!!.count { it == ',' })

        val parsed = HrvContextTagCodec.parse(encoded)
        assertEquals(4, parsed.size)
        assertEquals(4, HrvContextTagCodec.extractAlcoholPortions(encoded))

        val restoredInjured = HrvContextTagCodec.extractInjuredDetails(encoded)
        assertEquals(
            StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.DETAIL_OTHER),
                note = trickyInjuredNote
            ),
            restoredInjured
        )

        val restoredSick = HrvContextTagCodec.extractSickDetails(encoded)
        assertEquals(
            StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MILD,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER, HrvContextTagCodec.SYMPTOM_SORE_THROAT),
                note = trickySickNote
            ),
            restoredSick
        )
    }

    @Test
    @Tst("TST-HRV-054.4")
    fun parse_legacyPlainSickAndMalformedStructuredPayloads_behaveDefensively_TST_HRV_054_4() {
        val legacySick = HrvContextTagCodec.parse("Sick,Alcohol:2,Travel")
        assertEquals(3, legacySick.size)
        assertEquals(ParsedHrvContextTag("Sick", null, false, null, emptyList(), null), legacySick[0])
        assertNull(HrvContextTagCodec.extractSickDetails("Sick,Alcohol:2,Travel"))
        assertEquals(
            StructuredHrvTagDetails(severity = HrvContextTagCodec.SEVERITY_MILD),
            HrvContextTagCodec.extractCarryOverDetails("Sick,Alcohol:2,Travel", HrvContextTagCodec.TAG_SICK)
        )
        assertNull(HrvContextTagCodec.extractCarryOverDetails("Alcohol:2,Travel", HrvContextTagCodec.TAG_INJURED))

        // Malformed severity and percent escapes never throw
        val malformed = HrvContextTagCodec.parse("Injured:s=99;d=|knee||;n=%ZZbad%2")
        assertEquals(1, malformed.size)
        assertEquals(HrvContextTagCodec.TAG_INJURED, malformed[0].key)
        assertNull(malformed[0].severity)
        assertEquals(listOf("knee"), malformed[0].detailKeys)
        assertEquals("%ZZbad%2", malformed[0].note)
    }

    @Test
    @Tst("TST-HRV-054.4")
    fun hrvReadinessCalculator_formulaIsInvariantToInjuredAndSickTags_TST_HRV_054_4() {
        val baseDate = LocalDate.of(2026, 11, 1)
        val plainEntries = (0 until 20).map { day ->
            val rmssd = 55.0 + (day % 5) * 3.0
            HrvReadinessEntry(
                id = (day + 1).toLong(),
                timestampMs = 1_760_000_000_000L + day * 86_400_000L,
                dateIso = baseDate.plusDays(day.toLong()).toString(),
                timezoneId = "UTC",
                restingHrBpm = 50,
                rmssdMs = rmssd,
                lnRmssd = ln(rmssd),
                hrvScore100 = 20.0 * ln(rmssd),
                artifactRatePct = 1.0,
                durationSec = 60,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true,
                contextTags = null
            )
        }
        val structuredTag = HrvContextTagCodec.encode(
            selectedTags = setOf(HrvContextTagCodec.TAG_INJURED, HrvContextTagCodec.TAG_SICK),
            injuredDetails = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_SEVERE,
                detailKeys = setOf(HrvContextTagCodec.REGION_KNEE, HrvContextTagCodec.REGION_CALF),
                note = "left outer knee, stairs"
            ),
            sickDetails = StructuredHrvTagDetails(
                severity = HrvContextTagCodec.SEVERITY_MODERATE,
                detailKeys = setOf(HrvContextTagCodec.SYMPTOM_FEVER),
                note = "chills"
            )
        )
        val taggedEntries = plainEntries.map { it.copy(contextTags = structuredTag) }

        val targetDate = baseDate.plusDays(19).toString()
        val plainResult = HrvReadinessCalculator.calculateReadiness(targetDate, HrvPosture.SUPINE, plainEntries)
        val taggedResult = HrvReadinessCalculator.calculateReadiness(targetDate, HrvPosture.SUPINE, taggedEntries)

        assertEquals(plainResult.status, taggedResult.status)
        assertEquals(plainResult.mu7d, taggedResult.mu7d)
        assertEquals(plainResult.mu60d, taggedResult.mu60d)
        assertEquals(plainResult.sigma60d, taggedResult.sigma60d)
        assertEquals(plainResult.swcLower, taggedResult.swcLower)
        assertEquals(plainResult.swcUpper, taggedResult.swcUpper)
    }
}
