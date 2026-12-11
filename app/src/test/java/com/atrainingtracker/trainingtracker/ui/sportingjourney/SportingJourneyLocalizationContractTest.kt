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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.regex.Pattern

/**
 * Localization contract tests for "My Sporting Journey" (REQ-SPT-005.1, REQ-SPT-005.2, TST-SPT-006.1, TST-SPT-012.2).
 *
 * Verifies:
 * 1. Zero decorative inline Unicode emojis across all 9 supported locales (ATT-5400 / REQ-UI-458.3).
 * 2. Elimination of Strava/Garmin/Spotify-mimicking wording & keys ("Local Legend", "Year in Sport",
 *    "Sportjahr", "Wrapped", "Strava", "Garmin") and developer jargon ("SQLite") across all 9 locales.
 * 3. 100% key parity across all 9 locale directories, including `sporting_journey_subtitle_year`
 *    and `sporting_journey_card_year_title`.
 */
class SportingJourneyLocalizationContractTest {

    private val localeDirs = listOf(
        "values",
        "values-de",
        "values-es",
        "values-fr",
        "values-it",
        "values-ja",
        "values-nl",
        "values-pl",
        "values-pt"
    )

    // ATT-5400 regex pattern forbidding decorative emojis in string resources
    private val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")

    private val forbiddenCompetitorTerms = listOf(
        "local legend",
        "year in sport",
        "sportjahr",
        "wrapped",
        "strava",
        "garmin"
    )

    private fun findResDir(): File {
        val candidates = listOf(
            File("app/src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("Cannot find res directory among candidates: $candidates")
    }

    @Tst("TST-SPT-006", "TST-SPT-012")
    @Test
    fun testAllLocales_zeroEmojisAndZeroJargon() {
        val resDir = findResDir()
        for (dirName in localeDirs) {
            val file = File(resDir, "$dirName/strings_sporting_journey.xml")
            assertTrue("File must exist: ${file.path}", file.exists())
            val content = file.readText()
            val lower = content.lowercase(Locale.ROOT)

            // 1. Emoji check (ATT-5400)
            val matcher = emojiPattern.matcher(content)
            val foundEmojis = mutableListOf<String>()
            while (matcher.find()) {
                foundEmojis.add(matcher.group())
            }
            assertTrue(
                "Locale '$dirName' must contain zero decorative emojis per ATT-5400, but found: $foundEmojis",
                foundEmojis.isEmpty()
            )

            // 2. Strava / Garmin / Spotify competitor wording & key check (ATT-10076)
            for (forbidden in forbiddenCompetitorTerms) {
                assertFalse(
                    "Locale '$dirName' must not contain competitor/legacy wording '$forbidden'",
                    lower.contains(forbidden)
                )
            }

            // 3. Raw SQLite developer jargon check
            assertFalse(
                "Locale '$dirName' must not contain raw developer jargon 'SQLite'",
                content.contains("SQLite")
            )

            // 4. Authentic aTrainingTracker annual review keys present with %1$d
            assertTrue(
                "Locale '$dirName' must define sporting_journey_subtitle_year",
                content.contains("""name="sporting_journey_subtitle_year"""")
            )
            assertTrue(
                "Locale '$dirName' must define sporting_journey_card_year_title",
                content.contains("""name="sporting_journey_card_year_title"""")
            )
        }
    }

    @Tst("TST-SPT-006", "TST-SPT-012")
    @Test
    fun testAllLocales_keyParity() {
        val resDir = findResDir()
        val keyPattern = Pattern.compile("""name="([^"]+)"""")

        val baseFile = File(resDir, "values/strings_sporting_journey.xml")
        val baseKeys = mutableSetOf<String>()
        val baseMatcher = keyPattern.matcher(baseFile.readText())
        while (baseMatcher.find()) {
            baseMatcher.group(1)?.let { baseKeys.add(it) }
        }

        assertTrue("Base file must declare keys", baseKeys.isNotEmpty())

        for (dirName in localeDirs.filter { it != "values" }) {
            val file = File(resDir, "$dirName/strings_sporting_journey.xml")
            val localeKeys = mutableSetOf<String>()
            val matcher = keyPattern.matcher(file.readText())
            while (matcher.find()) {
                matcher.group(1)?.let { localeKeys.add(it) }
            }

            val missing = baseKeys - localeKeys
            val extra = localeKeys - baseKeys
            assertEquals(
                "Locale '$dirName' must have 100% key parity with base. Missing: $missing, Extra: $extra",
                baseKeys,
                localeKeys
            )
        }
    }

    @Tst("TST-SPT-012")
    @Test
    fun testAllLocales_allTimeSubtitleFactualNoFloweryCopy() {
        val resDir = findResDir()
        val subtitlePattern = Pattern.compile("""<string\s+name="sporting_journey_subtitle_all_time">([^<]+)</string>""")
        val forbiddenFloweryPhrases = listOf(
            "tells a story",
            "erzählt eine geschichte",
            "cuenta una historia",
            "raconte une histoire",
            "racconta una storia",
            "紡ぐ物語",
            "vertelt een verhaal",
            "opowiada historię",
            "conta uma história"
        )

        for (dirName in localeDirs) {
            val file = File(resDir, "$dirName/strings_sporting_journey.xml")
            val content = file.readText()
            val matcher = subtitlePattern.matcher(content)
            assertTrue("Locale '$dirName' must define sporting_journey_subtitle_all_time", matcher.find())
            val subtitleValue = matcher.group(1) ?: ""
            assertTrue(
                "Locale '$dirName' sporting_journey_subtitle_all_time must retain %1\$s date specifier: $subtitleValue",
                subtitleValue.contains("%1\$s")
            )
            assertTrue(
                "Locale '$dirName' sporting_journey_subtitle_all_time must retain %2\$d days specifier: $subtitleValue",
                subtitleValue.contains("%2\$d")
            )
            val lower = subtitleValue.lowercase(Locale.ROOT)
            for (phrase in forbiddenFloweryPhrases) {
                assertFalse(
                    "Locale '$dirName' sporting_journey_subtitle_all_time must use concise factual wording without '$phrase': $subtitleValue",
                    lower.contains(phrase)
                )
            }
        }
    }

    @Tst("TST-SPT-011")
    @Test
    fun testAllLocales_progressiveTierLabelsOmitDenominator() {
        val resDir = findResDir()
        val keys = listOf(
            "sporting_journey_badge_tier_pill",
            "sporting_journey_badge_tier_max_pill",
            "sporting_journey_badge_max_tier_reached"
        )
        for (dirName in localeDirs) {
            val file = File(resDir, "$dirName/strings_sporting_journey.xml")
            val content = file.readText()
            for (key in keys) {
                val pattern = Pattern.compile("""<string\s+name="$key">([^<]+)</string>""")
                val matcher = pattern.matcher(content)
                assertTrue("Locale '$dirName' must define $key", matcher.find())
                val value = matcher.group(1) ?: ""
                assertFalse(
                    "Locale '$dirName' $key must omit '/Y' denominator: $value",
                    value.contains("/") || value.contains("%2\$d")
                )
                if (key == "sporting_journey_badge_max_tier_reached") {
                    assertFalse(
                        "Locale '$dirName' $key must omit '%1\$d' tier fraction: $value",
                        value.contains("%1\$d")
                    )
                } else {
                    assertTrue(
                        "Locale '$dirName' $key must retain '%1\$d' tier level: $value",
                        value.contains("%1\$d")
                    )
                }
            }
        }
    }
}
