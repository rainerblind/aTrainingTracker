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

import androidx.compose.ui.graphics.compositeOver
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Unit & contract test suite verifying theme-aware zone background tint alpha resolution,
 * WCAG 2.1 AA contrast (`>= 4.5:1`) for `onSurface` text across all physiological zones on
 * Light, Dark, and AMOLED surfaces, and shared-helper parity across cockpit tiles and zone
 * settings preview cards (`REQ-UI-169.6`, `REQ-UI-172.2`, `TST-UI-121`, `TST-UI-124`, `ATT-10892`).
 */
class ZoneBackgroundTintAlphaTest {

    private val projectRoot: File by lazy {
        var dir = File(System.getProperty("user.dir") ?: ".")
        while (!File(dir, "app").exists() && dir.parentFile != null) {
            dir = dir.parentFile!!
        }
        dir
    }

    private val allPhysiologicalZones = listOf(
        "Zone1" to TTColor.Zone1,
        "Zone2" to TTColor.Zone2,
        "Zone3" to TTColor.Zone3,
        "Zone4" to TTColor.Zone4,
        "Zone5" to TTColor.Zone5,
        "Zone6" to TTColor.Zone6,
        "Zone7" to TTColor.Zone7
    )

    private val hrvDfaA1Zones = listOf(
        "HRV_Aerobic_Zone2" to TTColor.Zone2,
        "HRV_Threshold_Zone3" to TTColor.Zone3,
        "HRV_Anaerobic_Zone4" to TTColor.Zone4
    )

    @Test
    @Tst("TST-UI-124")
    fun resolveZoneBackgroundTintAlpha_returns012ForLightAnd028ForDarkAndAmoled() {
        val lightAlpha = TTColor.resolveZoneBackgroundTintAlpha(LightColorScheme)
        val darkAlpha = TTColor.resolveZoneBackgroundTintAlpha(DarkColorScheme)
        val amoledAlpha = TTColor.resolveZoneBackgroundTintAlpha(AmoledDarkColorScheme)

        assertEquals(0.12f, lightAlpha, 1e-6f)
        assertEquals(0.28f, darkAlpha, 1e-6f)
        assertEquals(0.28f, amoledAlpha, 1e-6f)
        assertTrue(
            "Dark/AMOLED zone tint alpha ($darkAlpha) must remain within [0.25f, 0.30f]",
            darkAlpha in 0.25f..0.30f && amoledAlpha in 0.25f..0.30f
        )
    }

    @Test
    @Tst("TST-UI-121")
    fun onSurfaceTextContrast_meetsWcagAaAcrossAllZonesInDarkAndAmoledThemes() {
        val darkThemes = listOf(
            "Dark" to DarkColorScheme,
            "AMOLED" to AmoledDarkColorScheme
        )

        for ((themeName, scheme) in darkThemes) {
            val alpha = TTColor.resolveZoneBackgroundTintAlpha(scheme)
            assertEquals("Expected 0.28f for $themeName", 0.28f, alpha, 1e-6f)

            for ((zoneName, zoneColor) in allPhysiologicalZones) {
                val tintedBg = zoneColor.copy(alpha = alpha).compositeOver(scheme.surface)
                val contrast = TTColor.calculateContrastRatio(scheme.onSurface, tintedBg)
                assertTrue(
                    "$themeName $zoneName tinted card onSurface contrast (${"%.2f".format(contrast)}:1) must be >= 4.5:1",
                    contrast >= 4.5
                )
            }

            // Also verify HRV DFA-a1 range badge pill (0.25f overlay on tinted card) preserves >= 4.5:1 contrast
            for ((zoneName, zoneColor) in hrvDfaA1Zones) {
                val cardBg = zoneColor.copy(alpha = alpha).compositeOver(scheme.surface)
                val pillBg = zoneColor.copy(alpha = 0.25f).compositeOver(cardBg)
                val contrast = TTColor.calculateContrastRatio(scheme.onSurface, pillBg)
                assertTrue(
                    "$themeName $zoneName range badge pill contrast (${"%.2f".format(contrast)}:1) must be >= 4.5:1",
                    contrast >= 4.5
                )
            }
        }
    }

    @Test
    @Tst("TST-UI-124")
    fun onSurfaceTextContrast_lightThemeUnchangedAt012AcrossAllZones() {
        val alpha = TTColor.resolveZoneBackgroundTintAlpha(LightColorScheme)
        assertEquals(0.12f, alpha, 1e-6f)

        for ((zoneName, zoneColor) in allPhysiologicalZones) {
            val tintedBg = zoneColor.copy(alpha = alpha).compositeOver(LightColorScheme.surface)
            val contrast = TTColor.calculateContrastRatio(LightColorScheme.onSurface, tintedBg)
            assertTrue(
                "Light $zoneName tinted card onSurface contrast (${"%.2f".format(contrast)}:1) must be >= 4.5:1",
                contrast >= 4.5
            )
        }
    }

    @Test
    @Tst("TST-UI-124")
    fun cockpitTilesAndSettingsPreviewCards_delegateToSharedZoneTintAlphaHelper() {
        val sensorFieldView = File(
            projectRoot,
            "app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/SensorFieldView.kt"
        ).readText()
        val zonePreviewComponents = File(
            projectRoot,
            "app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/zones/ZonePreviewComponents.kt"
        ).readText()
        val hrvSettingsSection = File(
            projectRoot,
            "app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/zones/HrvDfaA1SettingsSection.kt"
        ).readText()

        assertTrue(
            "SensorFieldView must call TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)",
            sensorFieldView.contains("TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)")
        )
        assertFalse(
            "SensorFieldView must not hardcode zoneColor.copy(alpha = 0.12f)",
            sensorFieldView.contains("zoneColor.copy(alpha = 0.12f)")
        )

        val zoneRowBlock = zonePreviewComponents.substringAfter("fun ZoneRow(")
            .substringBefore("fun IntegerInputField(")
        assertTrue(
            "ZoneRow must call TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)",
            zoneRowBlock.contains("TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)")
        )
        assertFalse(
            "ZoneRow must not hardcode containerColor.copy(alpha = 0.12f)",
            zoneRowBlock.contains("containerColor.copy(alpha = 0.12f)")
        )

        val hrvBandCardBlock = hrvSettingsSection.substringAfter("fun HrvZoneBandCard(")
            .substringBefore("private fun rememberSliderGestureIsolationModifier(")
        assertTrue(
            "HrvZoneBandCard must call TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)",
            hrvBandCardBlock.contains("TTColor.resolveZoneBackgroundTintAlpha(MaterialTheme.colorScheme)")
        )
        assertFalse(
            "HrvZoneBandCard must not hardcode containerColor.copy(alpha = 0.12f)",
            hrvBandCardBlock.contains("containerColor.copy(alpha = 0.12f)")
        )
    }
}
