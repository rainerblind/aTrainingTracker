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

package com.atrainingtracker.trainingtracker.ui.components

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral & performance-invariant tests for [MmpDensityHeatmapRenderer] verifying off-composition
 * bitmap rasterization (`produceState`), preview-mode synchronous fallback, hoisted
 * [MmpHeatmapDrawCache] reuse, and Canvas draw path rendering (`REQ-UI-2828.1`, `TST-UI-2828.1`, `TST-UI-2828.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class MmpDensityHeatmapRendererTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleDensityGrid(): MmpDensityGrid = MmpDensityGrid(
        durationsSec = listOf(1, 5, 30, 60, 300, 1200),
        powerBinEdgesW = listOf(0.0, 100.0, 200.0, 300.0, 400.0, 500.0),
        normalizedIntensity = listOf(
            floatArrayOf(0.1f, 0.4f, 0.8f, 0.9f, 0.6f),
            floatArrayOf(0.1f, 0.5f, 0.9f, 0.8f, 0.3f),
            floatArrayOf(0.2f, 0.7f, 0.9f, 0.5f, 0.1f),
            floatArrayOf(0.3f, 0.8f, 0.7f, 0.3f, 0.0f),
            floatArrayOf(0.4f, 0.9f, 0.5f, 0.1f, 0.0f),
            floatArrayOf(0.5f, 0.8f, 0.3f, 0.0f, 0.0f)
        ),
        maxWatts = listOf(480.0, 440.0, 380.0, 340.0, 290.0, 250.0),
        medianWatts = listOf(310.0, 280.0, 240.0, 215.0, 195.0, 180.0),
        isAvailable = true
    )

    @Test
    @Tst("TST-UI-2828.1")
    fun buildHeatmapImageBitmap_returnsNullForUnavailableOrDegenerateInputs() {
        val unavailable = sampleDensityGrid().copy(isAvailable = false)
        assertNull(
            MmpDensityHeatmapRenderer.buildHeatmapImageBitmap(
                grid = unavailable,
                minDurationSec = 1,
                maxDurationSec = 1200,
                yAxisMaxWatts = 500.0,
                isDarkTheme = false
            )
        )
        assertNull(
            MmpDensityHeatmapRenderer.buildHeatmapImageBitmap(
                grid = sampleDensityGrid(),
                minDurationSec = 1,
                maxDurationSec = 1200,
                yAxisMaxWatts = 0.0,
                isDarkTheme = false
            )
        )
    }

    @Test
    @Tst("TST-UI-2828.1")
    fun buildHeatmapImageBitmap_validGridProducesExpectedDimensions() {
        val bitmap = MmpDensityHeatmapRenderer.buildHeatmapImageBitmap(
            grid = sampleDensityGrid(),
            minDurationSec = 1,
            maxDurationSec = 1200,
            yAxisMaxWatts = 500.0,
            isDarkTheme = true
        )
        assertNotNull("Valid density grid must rasterize to non-null ImageBitmap", bitmap)
        assertEquals(MmpDensityHeatmapRenderer.DEFAULT_BITMAP_WIDTH, bitmap!!.width)
        assertEquals(MmpDensityHeatmapRenderer.DEFAULT_BITMAP_HEIGHT, bitmap.height)
    }

    @Test
    @Tst("TST-UI-2828.1")
    fun rememberMmpDensityHeatmapBitmap_asyncAndDrawCacheRenderCleanly() {
        val grid = sampleDensityGrid()
        var hydratedBitmap: ImageBitmap? = null
        var firstCache: MmpHeatmapDrawCache? = null
        var secondCache: MmpHeatmapDrawCache? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                Surface {
                    val cache = rememberMmpHeatmapDrawCache()
                    if (firstCache == null) firstCache = cache else secondCache = cache

                    val bitmap = rememberMmpDensityHeatmapBitmap(
                        grid = grid,
                        minDurationSec = 1,
                        maxDurationSec = 1200,
                        yAxisMaxWatts = 500.0,
                        isDarkTheme = true,
                        dispatcher = Dispatchers.Unconfined
                    )
                    hydratedBitmap = bitmap

                    val colors = MaterialTheme.colorScheme
                    Canvas(
                        modifier = Modifier
                            .size(width = 320.dp, height = 160.dp)
                            .testTag("mmp_density_canvas")
                    ) {
                        drawMmpDensityHeatmap(bitmap, 0f, 0f, size.width, size.height)
                        drawMmpMedianCurve(
                            grid = grid,
                            minDurationSec = 1,
                            maxDurationSec = 1200,
                            yAxisMaxWatts = 500.0,
                            plotLeft = 0f,
                            plotTop = 0f,
                            plotWidth = size.width,
                            plotHeight = size.height,
                            isDarkTheme = true,
                            drawCache = cache
                        )
                        drawMmpScrubOverlay(
                            scrubDurationSec = 60,
                            maxWatts = 340.0,
                            medianWatts = 215.0,
                            minDurationSec = 1,
                            maxDurationSec = 1200,
                            yAxisMaxWatts = 500.0,
                            plotLeft = 0f,
                            plotTop = 0f,
                            plotWidth = size.width,
                            plotHeight = size.height,
                            cursorColor = colors.onSurface,
                            maxDotColor = colors.primary,
                            medianDotColor = colors.secondary,
                            surfaceColor = colors.surface
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("mmp_density_canvas").assertIsDisplayed()
        assertNotNull("produceState must hydrate heatmap bitmap", hydratedBitmap)
        if (secondCache != null) {
            assertSame("MmpHeatmapDrawCache must be hoisted across recompositions", firstCache, secondCache)
        }
    }

    @Test
    @Tst("TST-UI-2828.1")
    fun rememberMmpDensityHeatmapBitmap_inspectionModeRendersSynchronously() {
        val grid = sampleDensityGrid()
        var previewBitmap: ImageBitmap? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                ATrainingTrackerTheme(setWindowColors = false) {
                    previewBitmap = rememberMmpDensityHeatmapBitmap(
                        grid = grid,
                        minDurationSec = 1,
                        maxDurationSec = 1200,
                        yAxisMaxWatts = 500.0,
                        isDarkTheme = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertNotNull("Inspection mode must rasterize synchronously for @Preview", previewBitmap)
    }
}
