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

import com.atrainingtracker.trainingtracker.ui.climbs.getClimbGradeColor as resolveLiveClimbGradeColor
import com.atrainingtracker.trainingtracker.ui.map.TelemetryZoneMath
import com.atrainingtracker.trainingtracker.ui.map.getElevationGradeColor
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
     * TST-UI-344.3: Asserts that ClimbDetailSheet and LiveClimbSheet delegate elevation profile
     * gradient shading to the shared ElevationProfile / getElevationGradeColor / TTColor tokens
     * and contain zero duplicate inline slope threshold when blocks.
     */
    @Test
    fun verifyClimbSheetsDelegateToSharedHelper() {
        val climbsDir = File(projectRoot, "app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs")
        val climbDetailSheetFile = File(climbsDir, "ClimbDetailSheet.kt")
        val climbOnMapScreenFile = File(climbsDir, "ClimbOnMapScreen.kt")
        val liveClimbSheetFile = File(climbsDir, "LiveClimbSheet.kt")
        val elevationProfileFile = File(
            projectRoot,
            "app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/ElevationProfile.kt"
        )
        val elevationProfileMathFile = File(
            projectRoot,
            "app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/ElevationProfileMath.kt"
        )

        assertTrue("ClimbDetailSheet.kt must exist", climbDetailSheetFile.exists())
        assertTrue("ClimbOnMapScreen.kt must exist", climbOnMapScreenFile.exists())
        assertTrue("LiveClimbSheet.kt must exist", liveClimbSheetFile.exists())
        assertTrue("ElevationProfile.kt must exist", elevationProfileFile.exists())
        assertTrue("ElevationProfileMath.kt must exist", elevationProfileMathFile.exists())

        val detailContent = climbDetailSheetFile.readText()
        assertTrue(
            "ClimbDetailSheet must delegate map & elevation rendering to ClimbOnMapScreen",
            detailContent.contains("ClimbOnMapScreen(")
        )

        val onMapContent = climbOnMapScreenFile.readText()
        assertTrue(
            "ClimbOnMapScreen must delegate map & elevation profile rendering to MapDetailLayout",
            onMapContent.contains("MapDetailLayout(")
        )
        assertTrue(
            "ClimbOnMapScreen must reuse shared ClimbCategoryChip",
            onMapContent.contains("ClimbCategoryChip(")
        )

        val liveContent = liveClimbSheetFile.readText()
        assertTrue(
            "LiveClimbSheet must delegate shaded elevation rendering to ElevationProfile",
            liveContent.contains("ElevationProfile(") && liveContent.contains("climbGradientShading = true")
        )
        assertTrue(
            "LiveClimbSheet.getClimbGradeColor must delegate directly to getElevationGradeColor",
            liveContent.contains("fun getClimbGradeColor(gradePercent: Double): Color = getElevationGradeColor(gradePercent)")
        )
        assertTrue(
            "LiveClimbSheet must delegate category colors to TTColor.ClimbCategory* tokens",
            liveContent.contains("TTColor.ClimbCategoryHc") &&
                liveContent.contains("TTColor.ClimbCategory1") &&
                liveContent.contains("TTColor.ClimbCategoryUncategorized")
        )

        val elevationProfileContent = elevationProfileFile.readText() + "\n" + elevationProfileMathFile.readText()
        assertTrue(
            "ElevationProfile must delegate climbGradientShading segment colors to getClimbGradeColor / getElevationGradeColor",
            elevationProfileContent.contains("getClimbGradeColor(grade)") &&
                elevationProfileContent.contains("getElevationGradeColor(grade)")
        )

        val inlineThresholdRegex = Regex("""\bgrade(?:Percent)?\s*<\s*\d+(?:\.\d+)?\s*->""")
        listOf(
            "ClimbDetailSheet.kt" to detailContent,
            "ClimbOnMapScreen.kt" to onMapContent,
            "LiveClimbSheet.kt" to liveContent
        ).forEach { (fileName, content) ->
            assertTrue(
                "$fileName must not contain duplicated inline slope threshold when blocks",
                !inlineThresholdRegex.containsMatchIn(content)
            )
        }

        // Behavioral parity: climb grade helper must resolve identically to getElevationGradeColor (TTColor.Zone1..Zone7)
        val probeGrades = listOf(
            -5.0 to TTColor.Zone1,
            0.0 to TTColor.Zone1,
            1.99 to TTColor.Zone1,
            2.0 to TTColor.Zone2,
            4.99 to TTColor.Zone2,
            5.0 to TTColor.Zone3,
            9.99 to TTColor.Zone3,
            10.0 to TTColor.Zone4,
            14.99 to TTColor.Zone4,
            15.0 to TTColor.Zone5,
            19.99 to TTColor.Zone5,
            20.0 to TTColor.Zone6,
            24.99 to TTColor.Zone6,
            25.0 to TTColor.Zone7,
            35.0 to TTColor.Zone7,
            Double.NaN to TTColor.Zone1
        )
        for ((grade, expectedZoneColor) in probeGrades) {
            val resolvedClimbColor = resolveLiveClimbGradeColor(grade)
            assertEquals(
                "getClimbGradeColor($grade) must delegate cleanly to getElevationGradeColor($grade)",
                getElevationGradeColor(grade),
                resolvedClimbColor
            )
            assertEquals(
                "getClimbGradeColor($grade) must resolve to canonical $expectedZoneColor",
                expectedZoneColor,
                resolvedClimbColor
            )
        }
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

    /**
     * TST-UI-2798.1 / ATT-10831: Enforces the canonical physiological zone palette invariant across
     * `Color.kt` and all production Kotlin sources in `app/src/main/java`:
     * - Zero darkened/remapped `Zone1StrokeLight..Zone6StrokeLight`, `Zone7StrokeLight`, or
     *   `Zone1StrokeDark..Zone6StrokeDark` tokens exist in `TTColor` or production code.
     * - Zero general zone remapping indirection (`zoneStrokeColor`, `resolveZoneStrokeContrast`,
     *   `useThemeStrokeContrast`) exists in `TTColor` or production code.
     * - `TTColor.resolveCanonicalZoneColor(1..6, *)` equals `TelemetryZoneMath.ZONE_COLORS[z - 1]`
     *   verbatim across Light, Dark, and AMOLED, while `Zone7` uses `Zone7StrokeDark` strictly on
     *   Dark/AMOLED surfaces (`>= 3.0:1` WCAG contrast).
     */
    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-UI-2798.1")
    fun verifyCanonicalZonePalette_noDarkenedZ1ToZ6StrokeTokensOrRemaps_tstUi2798_1() {
        val forbiddenTokenPattern = Regex("""\bZone(?:[1-6]Stroke(?:Light|Dark)|7StrokeLight)\b""")
        val forbiddenHelperPattern = Regex("""\b(?:zoneStrokeColor|resolveZoneStrokeContrast|useThemeStrokeContrast)\b""")

        // 1. Reflection guard on TTColor members (fields + methods)
        val ttColorClass = TTColor::class.java
        val forbiddenMembers = (ttColorClass.declaredFields.map { it.name } + ttColorClass.declaredMethods.map { it.name })
            .filter { name ->
                forbiddenTokenPattern.containsMatchIn(name) || forbiddenHelperPattern.containsMatchIn(name)
            }
        assertTrue(
            "TTColor must not expose darkened Z1..Z6 stroke tokens or general remapping helpers: $forbiddenMembers",
            forbiddenMembers.isEmpty()
        )

        // 2. Source-scan guard across all production Kotlin files (including Color.kt)
        val srcDir = File(projectRoot, "app/src/main/java")
        assertTrue("app/src/main/java must exist", srcDir.isDirectory)
        val violations = mutableListOf<String>()
        srcDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.useLines { lines ->
                    lines.forEachIndexed { index, rawLine ->
                        val trimmed = rawLine.trimStart()
                        if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) return@forEachIndexed
                        val codePart = rawLine.substringBefore("//")
                        if (forbiddenTokenPattern.containsMatchIn(codePart) || forbiddenHelperPattern.containsMatchIn(codePart)) {
                            violations.add("${file.relativeTo(projectRoot).path}:${index + 1}: ${codePart.trim()}")
                        }
                    }
                }
            }
        assertTrue(
            "Found forbidden darkened Z1..Z6 zone stroke tokens or remapping helpers in production code:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )

        // 3. Exact canonical parity between TTColor.resolveCanonicalZoneColor and TelemetryZoneMath.ZONE_COLORS
        assertEquals(7, TelemetryZoneMath.ZONE_COLORS.size)
        for (zone in 1..6) {
            val canonical = TelemetryZoneMath.ZONE_COLORS[zone - 1]
            assertEquals(
                "Z$zone on Light must equal canonical TelemetryZoneMath.ZONE_COLORS[${zone - 1}]",
                canonical,
                TTColor.resolveCanonicalZoneColor(zone, isDarkTheme = false)
            )
            assertEquals(
                "Z$zone on Dark/AMOLED must equal canonical TelemetryZoneMath.ZONE_COLORS[${zone - 1}]",
                canonical,
                TTColor.resolveCanonicalZoneColor(zone, isDarkTheme = true)
            )
        }

        // 4. Single narrow Zone7 Dark/AMOLED contrast fallback exception
        assertEquals(
            "Z7 on Light must remain canonical TTColor.Zone7 (#000000)",
            TTColor.Zone7,
            TTColor.resolveCanonicalZoneColor(7, isDarkTheme = false)
        )
        val z7Dark = TTColor.resolveCanonicalZoneColor(7, isDarkTheme = true)
        assertEquals(TTColor.Zone7StrokeDark, z7Dark)
        assertTrue(
            "Z7 Dark fallback must achieve >= 3.0:1 on DarkSurface",
            TTColor.calculateContrastRatio(z7Dark, DarkSurface) >= 3.0
        )
        assertTrue(
            "Z7 Dark fallback must achieve >= 3.0:1 on AmoledSurface",
            TTColor.calculateContrastRatio(z7Dark, AmoledSurface) >= 3.0
        )
    }
}
