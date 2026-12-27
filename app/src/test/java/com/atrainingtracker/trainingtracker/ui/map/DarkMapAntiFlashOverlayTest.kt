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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.maps.android.compose.MapType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Robolectric Compose UI & unit tests for [DarkMapAntiFlashOverlay] and
 * [DarkMapStyle] verifying dark map background color, conditional anti-flash pixel masking,
 * and theme-aware map property resolution (REQ-MAP-021, TST-MAP-023.1–.3; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w200dp-h200dp-mdpi")
class DarkMapAntiFlashOverlayTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Tst("TST-UI-2824.2")
    fun testDarkMapBackgroundColorConstant() {
        assertEquals(
            "Default dark map background color must be #121212",
            Color(0xFF121212),
            DarkMapStyle.DARK_MAP_BACKGROUND_COLOR
        )
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testDarkMapAntiFlashOverlay_rendersDarkMaskOnlyWhenDarkAndNotLoaded() {
        var isDark by mutableStateOf(true)
        var isMapLoaded by mutableStateOf(false)
        val sentinelColor = Color.Red

        composeRule.setContent {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(sentinelColor)
                    .testTag("anti_flash_host")
            ) {
                DarkMapAntiFlashOverlay(
                    isMapLoaded = isMapLoaded,
                    isDark = isDark
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Dark mode, map initializing -> overlay active (#121212 obscures red sentinel)
        val darkLoadingBmp = composeRule.onNodeWithTag("anti_flash_host").captureToImage().asAndroidBitmap()
        assertEquals(
            DarkMapStyle.DARK_MAP_BACKGROUND_COLOR.toArgb(),
            darkLoadingBmp.getPixel(darkLoadingBmp.width / 2, darkLoadingBmp.height / 2)
        )

        // 2. Dark mode, map loaded -> overlay removed (underlying sentinel visible)
        composeRule.runOnUiThread { isMapLoaded = true }
        composeRule.waitForIdle()
        val darkLoadedBmp = composeRule.onNodeWithTag("anti_flash_host").captureToImage().asAndroidBitmap()
        assertEquals(
            sentinelColor.toArgb(),
            darkLoadedBmp.getPixel(darkLoadedBmp.width / 2, darkLoadedBmp.height / 2)
        )

        // 3. Light mode, map initializing -> overlay never masks light mode tiles
        composeRule.runOnUiThread {
            isDark = false
            isMapLoaded = false
        }
        composeRule.waitForIdle()
        val lightLoadingBmp = composeRule.onNodeWithTag("anti_flash_host").captureToImage().asAndroidBitmap()
        assertEquals(
            sentinelColor.toArgb(),
            lightLoadingBmp.getPixel(lightLoadingBmp.width / 2, lightLoadingBmp.height / 2)
        )
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testDarkMapStyle_andPathPreviewMapUseDarkCanvasInDarkTheme() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DarkMapStyle.clearCache()

        val darkProps = DarkMapStyle.resolveMapProperties(isDark = true, context = context)
        assertEquals(MapType.NORMAL, darkProps.mapType)
        assertNotNull("Dark mode must resolve MapStyleOptions from R.raw.map_style_dark", darkProps.mapStyleOptions)

        val lightProps = DarkMapStyle.resolveMapProperties(isDark = false, context = context)
        assertEquals(MapType.TERRAIN, lightProps.mapType)
        assertNull(lightProps.mapStyleOptions)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    PathPreviewMap(
                        modifier = Modifier
                            .size(120.dp)
                            .testTag("dark_preview_map")
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val previewBmp = composeRule.onNodeWithTag("dark_preview_map").captureToImage().asAndroidBitmap()
        // Sample off the 4-step inspection grid lines (at 0.25/0.50/0.75) to assert DarkMapCanvas background
        assertEquals(
            DarkMapStyle.DARK_MAP_BACKGROUND_COLOR.toArgb(),
            previewBmp.getPixel(4, 4)
        )
    }
}
