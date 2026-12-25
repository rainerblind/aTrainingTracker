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

package com.atrainingtracker.trainingtracker.ui.routes

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * TST-UI-234.3: 9-Language Localization Audit verifying all route climbs strings
 * exist, are non-empty, and preserve format specifiers across all supported locales (REQ-UI-274).
 */
class RouteClimbsLocalizationTest {

    private val locales = listOf("", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")

    private val expectedKeys = listOf(
        "routes_climb_count",
        "routes_climbs_section_title",
        "routes_climb_start_at",
        "routes_climb_avg_grade",
        "climb_category_hc",
        "climb_category_cat1",
        "climb_category_cat2",
        "climb_category_cat3",
        "climb_category_cat4",
        "climb_category_uc"
    )

    @Tst("TST-UI-234.3")
    @Test
    fun testRouteClimbsStringsParityAcrossAll9Locales() {
        val resDir = findResDirectory()

        for (locale in locales) {
            val dirName = if (locale.isEmpty()) "values" else "values-$locale"
            val file = File(resDir, "$dirName/strings.xml")
            assertTrue("strings.xml must exist for locale $dirName", file.exists())

            val stringMap = parseStringsFile(file)
            for (key in expectedKeys) {
                assertTrue(
                    "Key '$key' must exist in $dirName/strings.xml",
                    stringMap.containsKey(key)
                )
                assertFalse(
                    "Value for '$key' in $dirName/strings.xml must not be blank",
                    stringMap[key].isNullOrBlank()
                )
            }

            // Verify format specifiers
            val countVal = stringMap["routes_climb_count"]!!
            assertTrue("routes_climb_count in $dirName must contain %d", countVal.contains("%d"))

            val titleVal = stringMap["routes_climbs_section_title"]!!
            assertTrue("routes_climbs_section_title in $dirName must contain %d", titleVal.contains("%d"))

            val startVal = stringMap["routes_climb_start_at"]!!
            assertTrue("routes_climb_start_at in $dirName must contain %s", startVal.contains("%s"))

            val gradeVal = stringMap["routes_climb_avg_grade"]!!
            assertTrue("routes_climb_avg_grade in $dirName must contain %1$.1f", gradeVal.contains("%1$.1f") || gradeVal.contains("%.1f"))
        }
    }

    private fun findResDirectory(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("res directory not found in candidates: $candidates")
    }

    private fun parseStringsFile(file: File): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(file)
        val stringNodes = doc.getElementsByTagName("string")

        for (i in 0 until stringNodes.length) {
            val element = stringNodes.item(i) as Element
            val name = element.getAttribute("name")
            val text = element.textContent
            map[name] = text
        }
        return map
    }
}
