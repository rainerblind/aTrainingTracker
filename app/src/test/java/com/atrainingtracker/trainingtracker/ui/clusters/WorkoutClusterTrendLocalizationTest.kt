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

package com.atrainingtracker.trainingtracker.ui.clusters

import com.atrainingtracker.trainingtracker.testing.Tst

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Localization parity test for Workout Cluster Progression Trend strings (REQ-SET-078 / TST-SET-078.5).
 * Validates 9-locale parity across English, German, Spanish, French, Italian, Japanese, Dutch, Polish, and Portuguese.
 */
class WorkoutClusterTrendLocalizationTest {

    private val locales = listOf("", "-de", "-es", "-fr", "-it", "-ja", "-nl", "-pl", "-pt")

    private val requiredKeys = listOf(
        "cluster_trend_title",
        "cluster_trend_duration",
        "cluster_trend_speed",
        "cluster_trend_pace",
        "cluster_trend_pr",
        "cluster_trend_avg",
        "cluster_trend_outlier"
    )

    private fun findResDir(): File {
        val candidates = listOf(
            File("app/src/main/res"),
            File("src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("res directory not found in candidates: $candidates")
    }

    private fun parseStringResource(file: File, stringName: String): String? {
        val dbFactory = DocumentBuilderFactory.newInstance()
        val dBuilder = dbFactory.newDocumentBuilder()
        val doc = dBuilder.parse(file)
        doc.documentElement.normalize()

        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val item = stringNodes.item(i)
            if (item is Element && item.getAttribute("name") == stringName) {
                return item.textContent
            }
        }
        return null
    }

    @Tst("TST-SET-078.5")
    @Test
    fun testAllTrendStringsPresentAndNonEmptyInAll9Locales() {
        val resDir = findResDir()

        for (loc in locales) {
            val folderName = if (loc.isEmpty()) "values" else "values$loc"
            val stringsFile = File(resDir, "$folderName/strings.xml")
            assertTrue("Expected strings file at: ${stringsFile.absolutePath}", stringsFile.exists())

            for (key in requiredKeys) {
                val value = parseStringResource(stringsFile, key)
                assertNotNull("Missing key '$key' in locale '$folderName'", value)
                assertTrue("Empty value for key '$key' in locale '$folderName'", value!!.trim().isNotEmpty())
            }
        }
    }
}
