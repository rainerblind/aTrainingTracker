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

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvZoneBandCard
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZoneRow
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldView
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Unit & Compose UI behavioral test suite verifying theme-aware zone background tint alpha
 * resolution, WCAG 2.1 AA contrast (`>= 4.5:1`) for `onSurface` text across all physiological
 * zones on Light, Dark, and AMOLED surfaces, and actual rendered background tint behavior across
 * cockpit tiles ([SensorFieldView]) and zone settings preview cards ([ZoneRow], [HrvZoneBandCard])
 * (`REQ-UI-169.6`, `REQ-UI-172.2`, `TST-UI-121`, `TST-UI-124`, `ATT-10892`, `ATT-10929`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w480dp-h800dp-xhdpi")
class ZoneBackgroundTintAlphaTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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
    fun cockpitTilesAndSettingsPreviewCards_renderThemeAwareZoneTintAlphaInLightDarkAndAmoled() {
        val zoneColor = TTColor.Zone2
        val themes = listOf(
            ThemeExpectation("Light", darkTheme = false, amoled = false, scheme = LightColorScheme, expectedAlpha = 0.12f),
            ThemeExpectation("Dark", darkTheme = true, amoled = false, scheme = DarkColorScheme, expectedAlpha = 0.28f),
            ThemeExpectation("AMOLED", darkTheme = true, amoled = true, scheme = AmoledDarkColorScheme, expectedAlpha = 0.28f)
        )

        var activeCase by mutableStateOf<RenderCase?>(null)
        composeTestRule.setContent {
            activeCase?.let { current ->
                key(current.tag) {
                    ATrainingTrackerTheme(
                        darkTheme = current.theme.darkTheme,
                        amoled = current.theme.amoled,
                        setWindowColors = false
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.testTag(current.tag)
                        ) {
                            current.content()
                        }
                    }
                }
            }
        }

        fun renderCase(theme: ThemeExpectation, tag: String, content: @Composable () -> Unit): String {
            val scopedTag = "${theme.name}_$tag"
            composeTestRule.runOnIdle {
                activeCase = RenderCase(theme = theme, tag = scopedTag, content = content)
            }
            composeTestRule.waitForIdle()
            return scopedTag
        }

        for (theme in themes) {
            val expectedBgArgb = zoneColor.copy(alpha = theme.expectedAlpha)
                .compositeOver(theme.scheme.surface)
                .toArgb()
            val staleLightAlphaBgArgb = zoneColor.copy(alpha = TTColor.ZONE_BACKGROUND_TINT_ALPHA_LIGHT)
                .compositeOver(theme.scheme.surface)
                .toArgb()
            val untintedSurfaceArgb = theme.scheme.surface.toArgb()

            val tintedFieldTag = renderCase(theme, tag = "sensor_field_tinted") {
                Box(modifier = Modifier.width(240.dp).height(96.dp)) {
                    SensorFieldView(
                        fieldState = SensorFieldState(
                            configHash = 1,
                            sensorFieldId = 1L,
                            rowNr = 0,
                            colNr = 0,
                            viewSize = ViewSize.NORMAL,
                            label = "HR Z2",
                            filterDescription = "",
                            value = "142",
                            units = "bpm",
                            zoneColor = zoneColor,
                            zoneDisplayOptions = ZoneDisplayOptions(
                                showBackground = true,
                                showLeftBar = true,
                                showRightBar = true,
                                showTextColor = false
                            ),
                            sensorType = SensorType.HR
                        ),
                        screenMode = ScreenMode.TRACKING
                    )
                }
            }
            assertRenderedCardTint(
                componentName = "SensorFieldView",
                theme = theme,
                tag = tintedFieldTag,
                expectedBgArgb = expectedBgArgb,
                staleLightAlphaBgArgb = staleLightAlphaBgArgb
            )

            val untintedFieldTag = renderCase(theme, tag = "sensor_field_untinted") {
                Box(modifier = Modifier.width(240.dp).height(96.dp)) {
                    SensorFieldView(
                        fieldState = SensorFieldState(
                            configHash = 2,
                            sensorFieldId = 2L,
                            rowNr = 0,
                            colNr = 0,
                            viewSize = ViewSize.NORMAL,
                            label = "HR Z2",
                            filterDescription = "",
                            value = "142",
                            units = "bpm",
                            zoneColor = zoneColor,
                            zoneDisplayOptions = ZoneDisplayOptions(
                                showBackground = false,
                                showLeftBar = true,
                                showRightBar = true,
                                showTextColor = false
                            ),
                            sensorType = SensorType.HR
                        ),
                        screenMode = ScreenMode.TRACKING
                    )
                }
            }
            val untintedBitmap = composeTestRule.onNodeWithTag(untintedFieldTag)
                .captureToImage()
                .asAndroidBitmap()
            val untintedPixels = countInteriorMatchingPixels(untintedBitmap, untintedSurfaceArgb)
            val unexpectedTintPixels = countInteriorMatchingPixels(untintedBitmap, expectedBgArgb)
            assertTrue(
                "${theme.name} SensorFieldView(showBackground=false) must render surface background (found $untintedPixels)",
                untintedPixels > 200
            )
            assertEquals(
                "${theme.name} SensorFieldView(showBackground=false) must not render tinted background",
                0,
                unexpectedTintPixels
            )

            val zoneRowTag = renderCase(theme, tag = "zone_row") {
                Box(modifier = Modifier.width(320.dp)) {
                    ZoneRow(
                        zoneLabel = "Zone 2",
                        minValue = 133,
                        maxValue = 148,
                        onMinChange = {},
                        onMaxChange = {},
                        containerColor = zoneColor
                    )
                }
            }
            assertRenderedCardTint(
                componentName = "ZoneRow",
                theme = theme,
                tag = zoneRowTag,
                expectedBgArgb = expectedBgArgb,
                staleLightAlphaBgArgb = staleLightAlphaBgArgb
            )

            val hrvCardTag = renderCase(theme, tag = "hrv_zone_band_card") {
                Box(modifier = Modifier.width(320.dp)) {
                    HrvZoneBandCard(
                        zoneLabel = "Aerobic",
                        rangeDescription = "α1 > 0.75",
                        guidance = "Below AeT (VT1)",
                        containerColor = zoneColor
                    )
                }
            }
            assertRenderedCardTint(
                componentName = "HrvZoneBandCard",
                theme = theme,
                tag = hrvCardTag,
                expectedBgArgb = expectedBgArgb,
                staleLightAlphaBgArgb = staleLightAlphaBgArgb
            )
        }
    }

    private data class ThemeExpectation(
        val name: String,
        val darkTheme: Boolean,
        val amoled: Boolean,
        val scheme: ColorScheme,
        val expectedAlpha: Float
    )

    private data class RenderCase(
        val theme: ThemeExpectation,
        val tag: String,
        val content: @Composable () -> Unit
    )

    private fun assertRenderedCardTint(
        componentName: String,
        theme: ThemeExpectation,
        tag: String,
        expectedBgArgb: Int,
        staleLightAlphaBgArgb: Int
    ) {
        val bitmap = composeTestRule.onNodeWithTag(tag)
            .captureToImage()
            .asAndroidBitmap()
        val expectedPixels = countInteriorMatchingPixels(bitmap, expectedBgArgb)
        assertTrue(
            "${theme.name} $componentName must render zone tint alpha ${theme.expectedAlpha} " +
                "(expected pixels > 200, found $expectedPixels)",
            expectedPixels > 200
        )

        if (theme.darkTheme) {
            val stalePixels = countInteriorMatchingPixels(bitmap, staleLightAlphaBgArgb)
            assertEquals(
                "${theme.name} $componentName must not fall back to hardcoded 0.12f light tint alpha",
                0,
                stalePixels
            )
        }
    }

    private fun countInteriorMatchingPixels(
        bitmap: Bitmap,
        targetArgb: Int,
        channelTolerance: Int = 2,
        edgeMarginPx: Int = 12
    ): Int {
        val startX = edgeMarginPx.coerceAtMost(bitmap.width / 4)
        val endX = (bitmap.width - edgeMarginPx).coerceAtLeast(startX)
        val startY = edgeMarginPx.coerceAtMost(bitmap.height / 4)
        val endY = (bitmap.height - edgeMarginPx).coerceAtLeast(startY)

        val targetR = android.graphics.Color.red(targetArgb)
        val targetG = android.graphics.Color.green(targetArgb)
        val targetB = android.graphics.Color.blue(targetArgb)

        var matches = 0
        for (y in startY until endY) {
            for (x in startX until endX) {
                val px = bitmap.getPixel(x, y)
                if (abs(android.graphics.Color.red(px) - targetR) <= channelTolerance &&
                    abs(android.graphics.Color.green(px) - targetG) <= channelTolerance &&
                    abs(android.graphics.Color.blue(px) - targetB) <= channelTolerance
                ) {
                    matches++
                }
            }
        }
        return matches
    }
}
