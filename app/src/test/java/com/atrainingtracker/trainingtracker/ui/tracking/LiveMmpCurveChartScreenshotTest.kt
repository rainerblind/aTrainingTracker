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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Compose UI & Rule 8.5 Light/Dark screenshot verification for [LiveMmpCurveChart]
 * (REQ-TRK-058.4, REQ-TRK-058.6, TST-TRK-058.4, ATT-9719).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp-xhdpi")
class LiveMmpCurveChartScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun rendersPopulatedFirstMinuteAndPrOnlyCurvesInLightAndDarkThemes() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(760.dp)
                    .background(Color(0xFF888888))
                    .padding(8.dp)
                    .testTag("att_9719_live_mmp_comparison"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        MmpChartColumn(title = "Light Theme — Live MMP (5s..20m)")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.weight(1f)
                    ) {
                        MmpChartColumn(title = "Dark / AMOLED — Live MMP (5s..20m)")
                    }
                }
            }
        }

        // Assert breakthrough PR badge renders in both Light & Dark populated cards
        val prNodes = composeTestRule.onAllNodesWithText("5s +30W", substring = true)
        prNodes[0].assertIsDisplayed()
        prNodes[1].assertIsDisplayed()

        val bmp = composeTestRule.onNodeWithTag("att_9719_live_mmp_comparison")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9719_live_mmp_light_dark.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Screenshot must exist", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 0)
        assertTrue("Rendered bitmap must have expected width", bmp.width > 400)
    }

    @Composable
    private fun MmpChartColumn(title: String) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            // 1. Populated 20m live session with PR breakthrough on 5s & 5m
            LiveMmpCurveChart(
                curveData = LiveMmpCurveData(
                    rollingMeans = mapOf(5 to 320.0, 60 to 275.0, 300 to 248.0, 1200 to 234.0),
                    peakPowers = mapOf(5 to 680.0, 60 to 415.0, 300 to 315.0, 1200 to 258.0),
                    instantaneousPower = 290.0,
                    referencePoints = mapOf(5 to 650.0, 60 to 430.0, 300 to 310.0, 1200 to 265.0)
                )
            )

            // 2. First-minute single-point state (5s peak + 5s rolling + 1s indicator + PR reference)
            LiveMmpCurveChart(
                curveData = LiveMmpCurveData(
                    rollingMeans = mapOf(5 to 265.0),
                    peakPowers = mapOf(5 to 410.0),
                    instantaneousPower = 250.0,
                    referencePoints = mapOf(5 to 650.0, 60 to 430.0, 300 to 310.0, 1200 to 265.0)
                )
            )

            // 3. Pre-ride reactive PR reference curve only (zero dead zone across 5s..20m)
            LiveMmpCurveChart(
                curveData = LiveMmpCurveData(
                    referencePoints = mapOf(5 to 650.0, 60 to 430.0, 300 to 310.0, 1200 to 265.0)
                )
            )
        }
    }
}
