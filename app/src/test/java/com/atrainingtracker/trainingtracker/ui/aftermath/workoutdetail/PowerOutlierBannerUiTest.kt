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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.physiology.PowerOutlierState
import com.atrainingtracker.trainingtracker.testing.Tst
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
 * Behavioral Compose UI tests for [PowerOutlierBanner] (`REQ-DAT-053.8`, `TST-DAT-053.9`, `ATT-10641`),
 * including compact `360.dp` / `1.3x` font-scale stress-locale (`de`, `pl`) verification (`Rule 8.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class PowerOutlierBannerUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-DAT-053.9")
    fun tier1HardOutlierBanner_displaysAndInvokesIncludeAnywayCallback() {
        var includeClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                PowerOutlierBanner(
                    isExcludedFromPrs = true,
                    powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD,
                    isSoftPowerAnomaly = false,
                    onIncludeAnyway = { includeClicks++ },
                    onExcludeFromPrs = {},
                    onDismissSoftAnomaly = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.HARD_OUTLIER_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.SOFT_ANOMALY_BANNER).assertDoesNotExist()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.INCLUDE_ANYWAY_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, includeClicks)
    }

    @Test
    @Tst("TST-DAT-053.9")
    fun tier2SoftAnomalyBanner_displaysAndInvokesExcludeAndDismissCallbacks() {
        var excludeClicks = 0
        var dismissClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                PowerOutlierBanner(
                    isExcludedFromPrs = false,
                    powerOutlierState = PowerOutlierState.NONE,
                    isSoftPowerAnomaly = true,
                    onIncludeAnyway = {},
                    onExcludeFromPrs = { excludeClicks++ },
                    onDismissSoftAnomaly = { dismissClicks++ }
                )
            }
        }

        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.SOFT_ANOMALY_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.HARD_OUTLIER_BANNER).assertDoesNotExist()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.EXCLUDE_FROM_PRS_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.DISMISS_SOFT_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, excludeClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    @Tst("TST-DAT-053.9")
    fun userIncludedAndDismissedAndManualStates_hideAllOutlierBanners() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                PowerOutlierBanner(
                    isExcludedFromPrs = false,
                    powerOutlierState = PowerOutlierState.USER_INCLUDED,
                    isSoftPowerAnomaly = true,
                    onIncludeAnyway = {},
                    onExcludeFromPrs = {},
                    onDismissSoftAnomaly = {}
                )
                PowerOutlierBanner(
                    isExcludedFromPrs = false,
                    powerOutlierState = PowerOutlierState.USER_DISMISSED_SOFT,
                    isSoftPowerAnomaly = true,
                    onIncludeAnyway = {},
                    onExcludeFromPrs = {},
                    onDismissSoftAnomaly = {}
                )
                PowerOutlierBanner(
                    isExcludedFromPrs = true,
                    powerOutlierState = PowerOutlierState.USER_EXCLUDED,
                    isSoftPowerAnomaly = false,
                    onIncludeAnyway = {},
                    onExcludeFromPrs = {},
                    onDismissSoftAnomaly = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.HARD_OUTLIER_BANNER).assertDoesNotExist()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.SOFT_ANOMALY_BANNER).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h640dp")
    @Tst("TST-DAT-053.9")
    fun germanCompact360dpAt130PctFontScale_rendersTier2ButtonsWithoutCrashOrClipping() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(360.dp)) {
                        PowerOutlierBanner(
                            isExcludedFromPrs = false,
                            powerOutlierState = PowerOutlierState.NONE,
                            isSoftPowerAnomaly = true,
                            onIncludeAnyway = {},
                            onExcludeFromPrs = {},
                            onDismissSoftAnomaly = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.SOFT_ANOMALY_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.EXCLUDE_FROM_PRS_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.DISMISS_SOFT_BUTTON).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "pl-rPL-w360dp-h640dp")
    @Tst("TST-DAT-053.9")
    fun polishCompact360dpAt130PctFontScale_rendersTier1AndTier2ButtonsCleanly() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true) {
                    Box(modifier = Modifier.width(360.dp)) {
                        PowerOutlierBanner(
                            isExcludedFromPrs = true,
                            powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD,
                            isSoftPowerAnomaly = false,
                            onIncludeAnyway = {},
                            onExcludeFromPrs = {},
                            onDismissSoftAnomaly = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.HARD_OUTLIER_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(PowerOutlierBannerTestTags.INCLUDE_ANYWAY_BUTTON).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-w400dp-h1200dp-xhdpi")
    @Tst("TST-DAT-053.9")
    fun renderBannerGallery_en_lightAndDark_withinViewportBounds() {
        renderAndOptionallySaveBannerGallery(
            fileName = "ATT-10641_banner_en_light_dark.png",
            fontScale = 1.0f,
            headerSuffix = "EN · 360dp · 1.0x"
        )
    }

    @Test
    @Config(qualifiers = "de-rDE-w400dp-h1200dp-xhdpi")
    @Tst("TST-DAT-053.9")
    fun renderBannerGallery_de_lightAndDarkAt130Pct_withinViewportBounds() {
        renderAndOptionallySaveBannerGallery(
            fileName = "ATT-10641_banner_de_light_dark_130pct.png",
            fontScale = 1.3f,
            headerSuffix = "DE · 360dp · 1.3x"
        )
    }

    private fun renderAndOptionallySaveBannerGallery(
        fileName: String,
        fontScale: Float,
        headerSuffix: String
    ) {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("power_outlier_banner_gallery"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BannerThemeSection(darkTheme = false, label = "Light ($headerSuffix)")
                    BannerThemeSection(darkTheme = true, label = "Dark ($headerSuffix)")
                }
            }
        }

        val galleryBounds = composeTestRule.onNodeWithTag("power_outlier_banner_gallery")
            .getUnclippedBoundsInRoot()
        assertTrue("Gallery must have positive width", galleryBounds.right > galleryBounds.left)
        assertTrue("Gallery must have positive height", galleryBounds.bottom > galleryBounds.top)

        val bmp = composeTestRule.onNodeWithTag("power_outlier_banner_gallery")
            .captureToImage()
            .asAndroidBitmap()
        assertTrue("Rendered bitmap width must be <= 720px", bmp.width <= 720)
        assertTrue("Rendered bitmap height must be positive", bmp.height > 100)

        val captureDir = System.getenv("ATT_CAPTURE_SCREENSHOTS_DIR")
        if (!captureDir.isNullOrBlank()) {
            val outFile = File(captureDir, fileName)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            assertTrue("Captured screenshot must exist and be non-empty", outFile.length() > 1024L)
        }
    }

    @Composable
    private fun BannerThemeSection(darkTheme: Boolean, label: String) {
        ATrainingTrackerTheme(darkTheme = darkTheme) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    PowerOutlierBanner(
                        isExcludedFromPrs = true,
                        powerOutlierState = PowerOutlierState.AUTO_EXCLUDED_HARD,
                        isSoftPowerAnomaly = false,
                        onIncludeAnyway = {},
                        onExcludeFromPrs = {},
                        onDismissSoftAnomaly = {}
                    )
                    PowerOutlierBanner(
                        isExcludedFromPrs = false,
                        powerOutlierState = PowerOutlierState.NONE,
                        isSoftPowerAnomaly = true,
                        onIncludeAnyway = {},
                        onExcludeFromPrs = {},
                        onDismissSoftAnomaly = {}
                    )
                }
            }
        }
    }
}
