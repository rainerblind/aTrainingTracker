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

package com.atrainingtracker.trainingtracker.ui.climbs

import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 9-Language Localization Parity Test for Climb Detail view strings (REQ-UI-300, TST-UI-260).
 */
class ClimbDetailLocalizationTest {

    private val requiredKeys = listOf(
        "routes_climb_max_grade",
        "routes_climb_avg_grade",
        "routes_climb_start_at",
        "routes_climbs_section_title",
        "climb_route_counter"
    )

    @Tst("TST-UI-260", "TST-UI-2815")
    @Test
    fun testClimbDetailLocalization_allKeysExistAcrossAll9Languages() {
        for (locale in LocalizationTestCache.LOCALES) {
            val strings = LocalizationTestCache.getStrings(locale)
            assertTrue("strings.xml must exist and contain keys for locale $locale", strings.isNotEmpty())

            for (key in requiredKeys) {
                val text = strings[key]?.trim()
                assertTrue("Locale '$locale' must define non-empty string resource '$key'", !text.isNullOrEmpty())
            }
        }
    }
}
