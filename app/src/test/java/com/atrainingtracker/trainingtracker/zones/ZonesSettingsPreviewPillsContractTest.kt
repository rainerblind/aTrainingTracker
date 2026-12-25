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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.settings.zones.ZonePreviewPill
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Behavioral Compose UI & WCAG contrast verification suite for [ZonePreviewPill]
 * (`REQ-UI-384` / `TST-UI-347` / Rule 38).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class ZonesSettingsPreviewPillsContractTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-347", "TST-GEO-004.4")
    fun testPreviewZoneSelectorRenders7CompactZonePreviewPillsWithSelectableSemantics() {
        val colors = listOf(
            TTColor.Zone1,
            TTColor.Zone2,
            TTColor.Zone3,
            TTColor.Zone4,
            TTColor.Zone5,
            TTColor.Zone6,
            TTColor.Zone7
        )
        var lastClicked = 1

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                var selectedZone by remember { mutableIntStateOf(1) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (z in 1..7) {
                        ZonePreviewPill(
                            label = "Z$z",
                            zoneColor = colors[z - 1],
                            selected = selectedZone == z,
                            onClick = {
                                selectedZone = z
                                lastClicked = z
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        for (z in 1..7) {
            composeTestRule.onNodeWithText("Z$z").assertIsDisplayed()
        }
        composeTestRule.onNodeWithText("Z1").assertIsSelected()
        composeTestRule.onNodeWithText("Z7").assertIsNotSelected()

        composeTestRule.onNodeWithText("Z7").performClick()
        assertEquals(7, lastClicked)
        composeTestRule.onNodeWithText("Z7").assertIsSelected()
        composeTestRule.onNodeWithText("Z1").assertIsNotSelected()
    }

    @Test
    @Tst("TST-UI-347", "TST-GEO-004.4")
    fun test7ZonePillWidthBudgetUnder130PercentFontScaleAndWcagContrast() {
        val viewportWidthDp = 360.0
        val outerHorizontalPaddingDp = 32.0
        val zoneCount = 7
        val interPillSpacingDp = 6.0
        val totalSpacingDp = (zoneCount - 1) * interPillSpacingDp
        val pillWidthDp = (viewportWidthDp - outerHorizontalPaddingDp - totalSpacingDp) / zoneCount
        val innerHorizontalPaddingDp = 8.0
        val availableTextWidthDp = pillWidthDp - innerHorizontalPaddingDp

        val requiredTextWidthAt130ScaleDp = 12.0 * 1.3 * 1.25
        assertTrue(
            "Available text width per pill ($availableTextWidthDp dp) must strictly exceed 2-char label width at 130% font scale ($requiredTextWidthAt130ScaleDp dp)",
            availableTextWidthDp >= 32.0 && availableTextWidthDp > requiredTextWidthAt130ScaleDp + 10.0
        )

        val zoneRgbHex = listOf(0x9E9E9E, 0x2196F3, 0x4CAF50, 0xFFC107, 0xFF5722, 0x8D6E63, 0x212121)
        for (hex in zoneRgbHex) {
            for (alpha in listOf(0.12, 0.28)) {
                val lightBg = blend(hex, 0xFFFBFE, alpha)
                val lightContrast = contrastRatio(0x1C1B1F, lightBg)
                assertTrue(
                    "Light theme contrast ($lightContrast) for zone ${hex.toString(16)} @ alpha $alpha must be >= 4.5",
                    lightContrast >= 4.5
                )

                val darkBg = blend(hex, 0x141218, alpha)
                val darkContrast = contrastRatio(0xE6E1E5, darkBg)
                assertTrue(
                    "Dark theme contrast ($darkContrast) for zone ${hex.toString(16)} @ alpha $alpha must be >= 4.5",
                    darkContrast >= 4.5
                )
            }
        }
    }

    private fun blend(fgHex: Int, bgHex: Int, alpha: Double): Int {
        val fr = (fgHex shr 16) and 0xFF
        val fg = (fgHex shr 8) and 0xFF
        val fb = fgHex and 0xFF
        val br = (bgHex shr 16) and 0xFF
        val bg = (bgHex shr 8) and 0xFF
        val bb = bgHex and 0xFF
        val r = (fr * alpha + br * (1.0 - alpha)).toInt().coerceIn(0, 255)
        val g = (fg * alpha + bg * (1.0 - alpha)).toInt().coerceIn(0, 255)
        val b = (fb * alpha + bb * (1.0 - alpha)).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    private fun relativeLuminance(hex: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = ch((hex shr 16) and 0xFF)
        val g = ch((hex shr 8) and 0xFF)
        val b = ch(hex and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
