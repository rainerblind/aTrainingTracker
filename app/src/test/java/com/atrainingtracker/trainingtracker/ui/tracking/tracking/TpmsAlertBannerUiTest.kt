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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral Compose UI & Rule 8.5 screenshot verification suite for [TpmsAlertBanner]
 * (`REQ-TRK-050.5`, `TST-TRK-050.5`, `ATT-9950`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1140dp-h700dp-xhdpi")
class TpmsAlertBannerUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val warningAlert = WorkoutNavigationEvents.TpmsAlert(
        title = "Low Tire Pressure",
        message = "Wheel circumference is 0.8% below pumped baseline. Consider pumping your tires.",
        severity = WorkoutNavigationEvents.TpmsAlertSeverity.WARNING,
        dropPercentage = 0.8
    )

    private val criticalAlert = WorkoutNavigationEvents.TpmsAlert(
        title = "Slow Puncture Detected",
        message = "Effective wheel circumference dropped by 1.4%. Check tire pressure immediately.",
        severity = WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL,
        dropPercentage = 1.4
    )

    @Test
    @Tst("TST-TRK-050.5")
    fun testWarningAndCriticalRendering_enforcesEnlargedTypographyIconAnd56dpDismiss() {
        var activeAlert by mutableStateOf(warningAlert)
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    TpmsAlertBanner(
                        alert = activeAlert,
                        onDismiss = { dismissCount++ }
                    )
                }
            }
        }

        assertEnlargedBannerMetrics()

        // Clicking dismiss invokes callback cleanly once
        composeTestRule.onNodeWithTag(TPMS_ALERT_DISMISS_BUTTON_TAG).performClick()
        assertEquals(1, dismissCount)

        // Switching to CRITICAL resets single-fire guard via key(alert) and preserves metrics
        activeAlert = criticalAlert
        composeTestRule.waitForIdle()
        assertEnlargedBannerMetrics()

        composeTestRule.onNodeWithContentDescription("Dismiss")
            .assertIsDisplayed()
            .performClick()
        assertEquals(2, dismissCount)
    }

    @Test
    @Tst("TST-TRK-050.5")
    fun testSwipeLeft_dismissesBannerCleanlyOnce() {
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    TpmsAlertBanner(
                        alert = criticalAlert,
                        onDismiss = { dismissCount++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(TPMS_ALERT_SWIPE_BOX_TAG)
            .assertIsDisplayed()
            .performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()

        assertEquals("Swipe left must invoke onDismiss cleanly once", 1, dismissCount)
    }

    @Test
    @Tst("TST-TRK-050.5")
    fun testSwipeRight_dismissesBannerCleanlyOnce() {
        var dismissCount = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    TpmsAlertBanner(
                        alert = warningAlert,
                        onDismiss = { dismissCount++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(TPMS_ALERT_SWIPE_BOX_TAG)
            .assertIsDisplayed()
            .performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()

        assertEquals("Swipe right must invoke onDismiss cleanly once", 1, dismissCount)
    }

    @Test
    @Tst("TST-TRK-050.5")
    fun testSwipeInsideHorizontalPager_dismissesBannerWithoutChangingTab() {
        var activeAlert by mutableStateOf<WorkoutNavigationEvents.TpmsAlert?>(warningAlert)
        var dismissCount = 0
        var observedPage = -1

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                val pagerState = rememberPagerState(initialPage = 1, pageCount = { 3 })
                observedPage = pagerState.currentPage
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.width(360.dp).fillMaxSize()
                ) { page ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Text(text = "Cockpit Tab $page", modifier = Modifier.align(Alignment.Center))
                        if (page == 1 && activeAlert != null) {
                            TpmsAlertBanner(
                                alert = activeAlert!!,
                                onDismiss = {
                                    dismissCount++
                                    activeAlert = null
                                },
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag(TPMS_ALERT_SWIPE_BOX_TAG)
            .performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()

        assertEquals(1, dismissCount)
        assertEquals("Swiping banner left must not flip HorizontalPager tab", 1, observedPage)

        // Mount critical alert and swipe right inside HorizontalPager
        activeAlert = criticalAlert
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TPMS_ALERT_SWIPE_BOX_TAG)
            .performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()

        assertEquals(2, dismissCount)
        assertEquals("Swiping banner right must not flip HorizontalPager tab", 1, observedPage)
    }

    @Test
    @Tst("TST-TRK-050.5")
    fun testCaptureThemesScreenshot_lightDarkAmoled() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1112.dp)
                    .background(Color(0xFF777777))
                    .padding(8.dp)
                    .testTag("att9950_themes_panel"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemePreviewColumn(label = "Light (360dp)", darkTheme = false, amoled = false)
                ThemePreviewColumn(label = "Dark (360dp)", darkTheme = true, amoled = false)
                ThemePreviewColumn(label = "AMOLED (360dp)", darkTheme = true, amoled = true)
            }
        }

        val bitmap = composeTestRule.onNodeWithTag("att9950_themes_panel")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9950/screenshots/ATT-9950_tpms_banner_themes.png"
        )
        assertTrue("Themes screenshot must exist", outFile.exists())
        assertTrue("Themes screenshot must be non-empty", outFile.length() > 0)
    }

    @Test
    @Tst("TST-TRK-050.5")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h900dp-xhdpi")
    fun testGermanStressLocale360dpAnd130FontScale_noClippingAndCapturePng() {
        verifyLocalizedStressLayout(
            panelTag = "att9950_de_stress_panel",
            screenshotName = "ATT-9950_tpms_banner_de_360dp_130pct.png",
            normalLabel = "DE 360dp 1.0x",
            scaledLabel = "DE 360dp 1.3x"
        )
    }

    @Test
    @Tst("TST-TRK-050.5")
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h900dp-xhdpi")
    fun testPolishStressLocale360dpAnd130FontScale_noClippingAndCapturePng() {
        verifyLocalizedStressLayout(
            panelTag = "att9950_pl_stress_panel",
            screenshotName = "ATT-9950_tpms_banner_pl_360dp_130pct.png",
            normalLabel = "PL 360dp 1.0x",
            scaledLabel = "PL 360dp 1.3x"
        )
    }

    private fun verifyLocalizedStressLayout(
        panelTag: String,
        screenshotName: String,
        normalLabel: String,
        scaledLabel: String
    ) {
        composeTestRule.setContent {
            val criticalLocalized = WorkoutNavigationEvents.TpmsAlert(
                title = stringResource(R.string.itpms_slow_puncture_alert_title),
                message = stringResource(R.string.itpms_slow_puncture_alert_message, "1.4%"),
                severity = WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL,
                dropPercentage = 1.4
            )
            val warningLocalized = WorkoutNavigationEvents.TpmsAlert(
                title = stringResource(R.string.itpms_low_pressure_reminder_title),
                message = stringResource(R.string.itpms_low_pressure_reminder_message, "0.8%"),
                severity = WorkoutNavigationEvents.TpmsAlertSeverity.WARNING,
                dropPercentage = 0.8
            )

            Column(
                modifier = Modifier
                    .width(360.dp)
                    .background(Color(0xFF777777))
                    .padding(4.dp)
                    .testTag(panelTag),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = normalLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                            TpmsAlertBanner(alert = warningLocalized, onDismiss = {})
                            TpmsAlertBanner(alert = criticalLocalized, onDismiss = {})
                        }
                    }
                }
                val baseDensity = LocalDensity.current
                val baseConfig = LocalConfiguration.current
                val scaledConfig = Configuration(baseConfig).apply { fontScale = 1.3f }
                CompositionLocalProvider(
                    LocalDensity provides Density(baseDensity.density, fontScale = 1.3f),
                    LocalConfiguration provides scaledConfig
                ) {
                    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(
                                    text = scaledLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                                Box(modifier = Modifier.testTag("scaled_critical_holder")) {
                                    TpmsAlertBanner(alert = criticalLocalized, onDismiss = {})
                                }
                            }
                        }
                    }
                }
            }
        }

        // Verify scaled 1.3x dismiss button remains >= 56dp x 56dp and stays fully inside banner
        val scaledBannerBounds = composeTestRule
            .onNodeWithTag("scaled_critical_holder")
            .getUnclippedBoundsInRoot()
        val dismissNodes = composeTestRule.onAllNodes(
            androidx.compose.ui.test.hasTestTag(TPMS_ALERT_DISMISS_BUTTON_TAG)
        )
        val scaledDismiss = dismissNodes[2]
        scaledDismiss
            .assertIsDisplayed()
            .assertWidthIsAtLeast(56.dp)
            .assertHeightIsAtLeast(56.dp)
        val dismissBounds = scaledDismiss.getUnclippedBoundsInRoot()
        assertTrue(
            "Dismiss button must not clip past right edge of 360dp banner at 1.3x font scale",
            dismissBounds.right <= scaledBannerBounds.right
        )

        val bitmap = composeTestRule.onNodeWithTag(panelTag)
            .captureToImage()
            .asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9950/screenshots/$screenshotName"
        )
        assertTrue("Stress locale screenshot must exist", outFile.exists())
        assertTrue("Stress locale screenshot must be non-empty", outFile.length() > 0)
    }

    private fun assertEnlargedBannerMetrics() {
        composeTestRule.onNodeWithTag(TPMS_ALERT_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TPMS_ALERT_ICON_TAG)
            .assertIsDisplayed()
            .assertWidthIsAtLeast(36.dp)
            .assertHeightIsAtLeast(36.dp)
        composeTestRule.onNodeWithTag(TPMS_ALERT_DISMISS_BUTTON_TAG)
            .assertIsDisplayed()
            .assertWidthIsAtLeast(56.dp)
            .assertHeightIsAtLeast(56.dp)

        val titleLayout = composeTestRule.onNodeWithTag(TPMS_ALERT_TITLE_TAG).extractTextLayoutResult()
        assertNotNull("Title TextLayoutResult must be available", titleLayout)
        val titleStyle = titleLayout!!.layoutInput.style
        assertTrue(
            "Title fontSize (${titleStyle.fontSize}) must be >= 20.sp",
            titleStyle.fontSize >= 20.sp
        )
        assertEquals(
            "Title fontWeight must be Bold",
            FontWeight.Bold,
            titleStyle.fontWeight
        )

        val messageLayout = composeTestRule.onNodeWithTag(TPMS_ALERT_MESSAGE_TAG).extractTextLayoutResult()
        assertNotNull("Message TextLayoutResult must be available", messageLayout)
        val messageStyle = messageLayout!!.layoutInput.style
        assertTrue(
            "Message fontSize (${messageStyle.fontSize}) must be >= 16.sp",
            messageStyle.fontSize >= 16.sp
        )
    }

    private fun SemanticsNodeInteraction.extractTextLayoutResult(): TextLayoutResult? {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        action.action?.invoke(results)
        return results.firstOrNull()
    }

    @Composable
    private fun ThemePreviewColumn(label: String, darkTheme: Boolean, amoled: Boolean) {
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
                    TpmsAlertBanner(alert = warningAlert, onDismiss = {})
                    TpmsAlertBanner(alert = criticalAlert, onDismiss = {})
                }
            }
        }
    }
}
