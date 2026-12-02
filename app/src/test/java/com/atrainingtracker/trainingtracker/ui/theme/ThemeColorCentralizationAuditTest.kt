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

package com.atrainingtracker.trainingtracker.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural and unit test suite verifying Compose theme color centralization and zero hardcoded
 * color hex literals outside Color.kt (REQ-UI-381, TST-UI-344).
 */
class ThemeColorCentralizationAuditTest {

    private val projectRoot: File by lazy {
        var dir = File(System.getProperty("user.dir") ?: ".")
        while (!File(dir, "app").exists() && dir.parentFile != null) {
            dir = dir.parentFile!!
        }
        dir
    }

    /**
     * TST-UI-344.1 / TST-UI-061 (REQ-UI-056): Recursively scans all Kotlin files in
     * app/src/main/java and asserts strictly 0 occurrences of Color(0x outside Color.kt.
     */
    @Test
    fun verifyZeroHexColorsOutsideColorKt() {
        // TST-UI-061
        val srcDir = File(projectRoot, "app/src/main/java")
        assertTrue("app/src/main/java must exist", srcDir.isDirectory)

        val violations = mutableListOf<String>()

        srcDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "Color.kt" }
            .forEach { file ->
                file.useLines { lines ->
                    lines.forEachIndexed { index, line ->
                        // Match Color(0x with leading or trailing whitespace, ignoring comments that describe tokens
                        if (line.contains("Color(0x") && !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*")) {
                            violations.add("${file.relativeTo(projectRoot).path}:${index + 1}: ${line.trim()}")
                        }
                    }
                }
            }

        assertTrue(
            "Found ${violations.size} hardcoded Color(0x...) literals outside Color.kt:\n" +
                    violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    /**
     * TST-UI-344.2: Verifies that TTColor.getClimbGradeColor resolves exact gradient colors
     * across all interior and boundary grade values.
     */
    @Test
    fun verifyClimbGradeColor_allBandsAndBoundaries() {
        // Flat (< 3.0%) -> ClimbGradeFlat
        assertEquals(TTColor.ClimbGradeFlat, TTColor.getClimbGradeColor(-5.0))
        assertEquals(TTColor.ClimbGradeFlat, TTColor.getClimbGradeColor(0.0))
        assertEquals(TTColor.ClimbGradeFlat, TTColor.getClimbGradeColor(2.99))

        // Mild [3.0%, 6.0%) -> ClimbGradeMild
        assertEquals(TTColor.ClimbGradeMild, TTColor.getClimbGradeColor(3.0))
        assertEquals(TTColor.ClimbGradeMild, TTColor.getClimbGradeColor(4.5))
        assertEquals(TTColor.ClimbGradeMild, TTColor.getClimbGradeColor(5.99))

        // Medium [6.0%, 9.0%) -> ClimbGradeMedium
        assertEquals(TTColor.ClimbGradeMedium, TTColor.getClimbGradeColor(6.0))
        assertEquals(TTColor.ClimbGradeMedium, TTColor.getClimbGradeColor(7.5))
        assertEquals(TTColor.ClimbGradeMedium, TTColor.getClimbGradeColor(8.99))

        // Steep [9.0%, 12.0%) -> ClimbGradeSteep
        assertEquals(TTColor.ClimbGradeSteep, TTColor.getClimbGradeColor(9.0))
        assertEquals(TTColor.ClimbGradeSteep, TTColor.getClimbGradeColor(10.5))
        assertEquals(TTColor.ClimbGradeSteep, TTColor.getClimbGradeColor(11.99))

        // Severe [12.0%, 15.0%) -> ClimbGradeSevere
        assertEquals(TTColor.ClimbGradeSevere, TTColor.getClimbGradeColor(12.0))
        assertEquals(TTColor.ClimbGradeSevere, TTColor.getClimbGradeColor(13.5))
        assertEquals(TTColor.ClimbGradeSevere, TTColor.getClimbGradeColor(14.99))

        // Extreme (>= 15.0%) -> ClimbGradeExtreme
        assertEquals(TTColor.ClimbGradeExtreme, TTColor.getClimbGradeColor(15.0))
        assertEquals(TTColor.ClimbGradeExtreme, TTColor.getClimbGradeColor(22.0))
        assertEquals(TTColor.ClimbGradeExtreme, TTColor.getClimbGradeColor(35.0))
    }

    /**
     * TST-UI-344.3: Asserts that ClimbDetailSheet delegates gradient resolution to TTColor.getClimbGradeColor
     * and contains zero duplicate inline slope threshold when blocks.
     */
    @Test
    fun verifyClimbSheetsDelegateToSharedHelper() {
        val climbDetailSheetFile = File(projectRoot, "app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs/ClimbDetailSheet.kt")
        assertTrue("ClimbDetailSheet.kt must exist", climbDetailSheetFile.exists())

        val content = climbDetailSheetFile.readText()
        assertTrue(
            "ClimbDetailSheet must invoke TTColor.getClimbGradeColor(grade)",
            content.contains("TTColor.getClimbGradeColor(grade)")
        )
        assertTrue(
            "ClimbDetailSheet must not contain duplicated inline gradient when block",
            !content.contains("grade < 3.0 ->")
        )
    }

    /**
     * TST-MAP-059.2: Asserts that warm sequential "hot" palette color tokens exist in TTColor (ATT-4933 / REQ-MAP-057.2)
     * with valid ARGB values contrasting with base map hydrology and terrain.
     */
    @Test
    fun verifyHeatmapHotPaletteTokensInTTColor() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFFF176), TTColor.HeatmapHotYellow)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFF9800), TTColor.HeatmapHotOrange)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFE53935), TTColor.HeatmapHotRed)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF880E4F), TTColor.HeatmapHotDarkRed)
    }

    /**
     * TST-UI-384.5 / TST-UI-384.10: Asserts that warm orange bike bell theme tokens exist in TTColor (ATT-5283 / REQ-UI-421.2)
     * providing high WCAG AAA contrast between container and content.
     */
    @Test
    fun verifyBikeBellThemeTokensInTTColor() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFF9800), TTColor.BikeBellContainer)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), TTColor.BikeBellContent)
        val contrastRatio = TTColor.calculateContrastRatio(TTColor.BikeBellContent, TTColor.BikeBellContainer)
        assertTrue("BikeBell content on container contrast ratio ($contrastRatio) must be >= 7.0 (WCAG AAA)", contrastRatio >= 7.0)
    }

    /**
     * TST-SEN-038.4 (ATT-9951): Verifies centralized Front/Rear/Unspecified WheelCircumferenceHistoryChart
     * tokens achieve WCAG 2.1 AA contrast (>= 4.5:1) across Light (#FFFFFF & #F0F1F6 card), Dark (#16161A),
     * and AMOLED (#000000) surfaces with distinct Front vs. Rear colors.
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SEN-038.4")
    fun verifyWheelCircumferenceChartPalette_wcagContrastAndDistinctHues_tstSen038_4() {
        val light = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = false)
        val dark = TTColor.resolveWheelCircumferenceChartPalette(isDarkTheme = true)

        assertEquals(androidx.compose.ui.graphics.Color(0xFF1565C0), light.front)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFBF360C), light.rear)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF00796B), light.unspecified)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF64B5F6), dark.front)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFF8A65), dark.rear)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF4DB6AC), dark.unspecified)

        assertTrue("Light Front/Rear/Unspecified must be distinct", setOf(light.front, light.rear, light.unspecified).size == 3)
        assertTrue("Dark Front/Rear/Unspecified must be distinct", setOf(dark.front, dark.rear, dark.unspecified).size == 3)

        val lightCardBg = androidx.compose.ui.graphics.Color(0xFFF0F1F6)
        for ((name, color) in listOf("FrontLight" to light.front, "RearLight" to light.rear, "UnspecLight" to light.unspecified)) {
            val crWhite = TTColor.calculateContrastRatio(color, LightSurface)
            val crCard = TTColor.calculateContrastRatio(color, lightCardBg)
            assertTrue("$name on White ($crWhite) must be >= 4.5:1", crWhite >= 4.5)
            assertTrue("$name on Light card ($crCard) must be >= 4.5:1", crCard >= 4.5)
        }
        for ((name, color) in listOf("FrontDark" to dark.front, "RearDark" to dark.rear, "UnspecDark" to dark.unspecified)) {
            val crDark = TTColor.calculateContrastRatio(color, DarkSurface)
            val crAmoled = TTColor.calculateContrastRatio(color, AmoledSurface)
            assertTrue("$name on Dark ($crDark) must be >= 4.5:1", crDark >= 4.5)
            assertTrue("$name on AMOLED ($crAmoled) must be >= 4.5:1", crAmoled >= 4.5)
        }

        assertTrue("TelemetryGraphColor.isDarkSurface(LightColorScheme) must be false", !TelemetryGraphColor.isDarkSurface(LightColorScheme))
        assertTrue("TelemetryGraphColor.isDarkSurface(DarkColorScheme) must be true", TelemetryGraphColor.isDarkSurface(DarkColorScheme))
        assertTrue("TelemetryGraphColor.isDarkSurface(AmoledDarkColorScheme) must be true", TelemetryGraphColor.isDarkSurface(AmoledDarkColorScheme))
    }
}
