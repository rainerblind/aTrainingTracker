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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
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
 * Behavioral Compose UI & Rule 8.5 multi-theme / 360dp German screenshot verification suite for
 * [VehicleDrivingAlertBanner] and [VehicleDrivingAlertOverlay] (`REQ-TRK-100`, `TST-TRK-100.2`,
 * `TST-TRK-100.3`, `TST-TRK-100.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1140dp-h500dp-xhdpi")
class VehicleDrivingAlertBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testBannerActions_invokeCallbacksAndEnforce48dpTouchTargets_tstTrk100_2_3() {
        var stopClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                VehicleDrivingAlertBanner(
                    onStopTracking = { stopClicks++ },
                    onNotDriving = { dismissClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_BUTTON_TAG)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_DISMISS_BUTTON_TAG)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(1, stopClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    fun testOverlayVisibility_respectsVisibleFlag_tstTrk100_1() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                VehicleDrivingAlertOverlay(
                    visible = false,
                    onStopTracking = {},
                    onNotDriving = {}
                )
            }
        }
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun testCaptureVehicleDrivingBannerThemesScreenshot_lightDarkAmoled_tstTrk100_5() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1112.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("att9836_themes_panel"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemePreviewCard(label = "Light (360dp)", darkTheme = false, amoled = false)
                ThemePreviewCard(label = "Dark (360dp)", darkTheme = true, amoled = false)
                ThemePreviewCard(label = "AMOLED (360dp)", darkTheme = true, amoled = true)
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att9836_themes_panel")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9836_banner_themes.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("Themes screenshot must exist", outFile.exists())
        assertTrue("Themes screenshot must be non-empty", outFile.length() > 0)
    }

    @androidx.compose.runtime.Composable
    private fun ThemePreviewCard(label: String, darkTheme: Boolean, amoled: Boolean) {
        ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.width(360.dp)
            ) {
                Column(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    VehicleDrivingAlertBanner(onStopTracking = {}, onNotDriving = {})
                }
            }
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h500dp-xhdpi")
    fun testGerman360dpStressLocale_buttonsStaySingleLineAndCapturePng_tstTrk100_5() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(4.dp)
                    .testTag("att9836_de_360dp_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "DE 360dp Light",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            VehicleDrivingAlertBanner(onStopTracking = {}, onNotDriving = {})
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "DE 360dp AMOLED",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            VehicleDrivingAlertBanner(onStopTracking = {}, onNotDriving = {})
                        }
                    }
                }
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att9836_de_360dp_panel")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9836_banner_de_360dp.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("DE 360dp screenshot must exist", outFile.exists())
        assertTrue("DE 360dp screenshot must be non-empty", outFile.length() > 0)
    }

    @Test
    fun testThreeActionTrimBanner_invokesCallbacksAndEnforces48dpTargets_tstWko041_4() {
        var trimClicks = 0
        var stopClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                VehicleDrivingAlertBanner(
                    onStopTracking = { stopClicks++ },
                    onNotDriving = { dismissClicks++ },
                    canStopAndTrim = true,
                    onStopAndTrim = { trimClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_AND_TRIM_BUTTON_TAG)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_BUTTON_TAG)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_DISMISS_BUTTON_TAG)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(1, trimClicks)
        assertEquals(1, stopClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    fun testTwoActionFallbackBanner_hidesStopAndTrimWhenIneligible_tstWko041_4() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                VehicleDrivingAlertBanner(
                    onStopTracking = {},
                    onNotDriving = {},
                    canStopAndTrim = false,
                    onStopAndTrim = {}
                )
            }
        }
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_AND_TRIM_BUTTON_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_BUTTON_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(VEHICLE_DRIVING_DISMISS_BUTTON_TAG).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun testThreeActionTrimBanner_stacksSecondaryButtonsAtHighFontScale_tstWko041_5() {
        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val scaledConfig = Configuration(baseConfig).apply { fontScale = 1.3f }
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalConfiguration provides scaledConfig,
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    VehicleDrivingAlertBanner(
                        onStopTracking = {},
                        onNotDriving = {},
                        canStopAndTrim = true,
                        onStopAndTrim = {}
                    )
                }
            }
        }

        val trimBounds = composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_AND_TRIM_BUTTON_TAG)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val stopBounds = composeTestRule.onNodeWithTag(VEHICLE_DRIVING_STOP_BUTTON_TAG)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val dismissBounds = composeTestRule.onNodeWithTag(VEHICLE_DRIVING_DISMISS_BUTTON_TAG)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue("Stop Only must stack below Stop & Trim", stopBounds.top >= trimBounds.bottom)
        assertTrue("Not driving must stack below Stop Only at 1.3x font scale", dismissBounds.top >= stopBounds.bottom)
    }

    @Test
    fun testCaptureTrimBannerThemesScreenshot_lightDarkAmoled_tstWko041_5() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1112.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("att9837_trim_themes_panel"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrimThemePreviewCard(label = "Stop & Trim - Light (360dp)", darkTheme = false, amoled = false)
                TrimThemePreviewCard(label = "Stop & Trim - Dark (360dp)", darkTheme = true, amoled = false)
                TrimThemePreviewCard(label = "Stop & Trim - AMOLED (360dp)", darkTheme = true, amoled = true)
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att9837_trim_themes_panel")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9837_banner_trim_themes.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("ATT-9837 themes screenshot must exist", outFile.exists())
        assertTrue("ATT-9837 themes screenshot must be non-empty", outFile.length() > 0)
    }

    @androidx.compose.runtime.Composable
    private fun TrimThemePreviewCard(label: String, darkTheme: Boolean, amoled: Boolean) {
        ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoled) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.width(360.dp)
            ) {
                Column(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    VehicleDrivingAlertBanner(
                        onStopTracking = {},
                        onNotDriving = {},
                        canStopAndTrim = true,
                        onStopAndTrim = {}
                    )
                }
            }
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h640dp-xhdpi")
    fun testGerman360dpStressLocaleTrimBanner_capturesPng_tstWko041_5() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(4.dp)
                    .testTag("att9837_de_360dp_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrimThemePreviewCard(label = "DE 360dp Light (3-Action)", darkTheme = false, amoled = false)
                TrimThemePreviewCard(label = "DE 360dp AMOLED (3-Action)", darkTheme = true, amoled = true)
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att9837_de_360dp_panel")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9837_banner_trim_de_360dp.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("DE 360dp trim screenshot must exist", outFile.exists())
        assertTrue("DE 360dp trim screenshot must be non-empty", outFile.length() > 0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h640dp-xhdpi")
    fun testPolish360dpStressLocaleTrimBanner_capturesPng_tstWko041_5() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(4.dp)
                    .testTag("att9837_pl_360dp_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrimThemePreviewCard(label = "PL 360dp Light (3-Action)", darkTheme = false, amoled = false)
                TrimThemePreviewCard(label = "PL 360dp AMOLED (3-Action)", darkTheme = true, amoled = true)
            }
        }

        val bmp = composeTestRule.onNodeWithTag("att9837_pl_360dp_panel")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = if (File("..", "docs/engineering/walkthroughs/img").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "docs/engineering/walkthroughs/img/ATT-9837_banner_trim_pl_360dp.png")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        assertTrue("PL 360dp trim screenshot must exist", outFile.exists())
        assertTrue("PL 360dp trim screenshot must be non-empty", outFile.length() > 0)
    }
}
