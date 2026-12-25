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

import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

/**
 * Localization audit test verifying 100% translation parity and format specifier token parity
 * across all 9 supported locales for contextual zone onboarding strings (REQ-UI-374.5, `TST-UI-337.5`).
 */
class ZoneOnboardingLocalizationTest {

    private val expectedKeys = listOf(
        "zone_onboarding_hr_banner",
        "zone_onboarding_pwr_banner",
        "zone_onboarding_dismiss"
    )

    private val formatSpecifierPattern = Pattern.compile("%(\\d+\\$)?[\\d\\.]*[dfsu%]")

    @Test
    @Tst("TST-UI-337.5", "TST-GEO-004.4")
    fun testZoneOnboardingStrings_existInAllNineLocales() {
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in expectedKeys) {
                val value = strings[key]
                assertTrue("Locale $locale must define string '$key'", value != null)
                assertFalse("Locale $locale string '$key' must not be empty", value!!.trim().isEmpty())
            }
        }
    }

    @Test
    @Tst("TST-UI-337.5", "TST-GEO-004.4")
    fun testZoneOnboardingStrings_formatSpecifierParityAcrossLocales() {
        val baseStrings = LocalizationTestCache.getStrings("values")
        val baseTokensByKey = expectedKeys.associateWith { key ->
            extractTokens(baseStrings[key] ?: error("Base string '$key' not found"))
        }

        for (locale in LocalizationTestCache.LOCALES.filter { it != "values" }) {
            val strings = LocalizationTestCache.getStrings(locale)
            for (key in expectedKeys) {
                val value = strings[key] ?: error("String '$key' not found in $locale")
                val tokens = extractTokens(value)
                val expectedTokens = baseTokensByKey[key] ?: emptyList()

                assertEquals(
                    "Format token count mismatch for key '$key' in locale $locale",
                    expectedTokens.size,
                    tokens.size
                )
                assertEquals(
                    "Format tokens must match base string for key '$key' in locale $locale",
                    expectedTokens.sorted(),
                    tokens.sorted()
                )
            }
        }
    }

    private fun extractTokens(text: String): List<String> {
        val matcher = formatSpecifierPattern.matcher(text)
        val tokens = mutableListOf<String>()
        while (matcher.find()) {
            tokens.add(matcher.group())
        }
        return tokens
    }
}
