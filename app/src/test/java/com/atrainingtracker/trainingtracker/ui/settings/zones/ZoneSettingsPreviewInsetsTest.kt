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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore.ZoneType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests for `ATT-10497`:
 * 1. Verifies [SettingsScreenContent] renders localized preview tile labels (`R.string.graph_heading_heart_rate`
 *    and `R.string.graph_heading_power`) instead of hardcoded English `"Heart Rate"` / `"Power"` across
 *    supported locales (including German `de` and Polish `pl`).
 * 2. Verifies [SettingsScreenContent] applies `navigationBarsPadding()` after `verticalScroll(scrollState)`
 *    so the scrolled bottom Zone Live Preview card clears a 3-button Android navigation bar cleanly
 *    without clipping or double-insetting (Rule 41 / `ATT-3704`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h480dp-xxhdpi")
class ZoneSettingsPreviewInsetsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h900dp-xxhdpi")
    fun settingsScreenContent_hrPreviewLabel_isLocalizedInGerman() {
        renderZoneSettings(zoneType = ZoneType.HR_RUN)

        composeTestRule.onNodeWithTag("zone_live_preview_tile_card")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Herzfrequenz", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Heart Rate", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "de-w412dp-h900dp-xxhdpi")
    fun settingsScreenContent_powerPreviewLabel_isLocalizedInGerman() {
        renderZoneSettings(zoneType = ZoneType.PWR_BIKE)

        composeTestRule.onNodeWithTag("zone_live_preview_tile_card")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Leistung", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Power", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "pl-w412dp-h900dp-xxhdpi")
    fun settingsScreenContent_hrPreviewLabel_isLocalizedInPolish() {
        renderZoneSettings(zoneType = ZoneType.HR_BIKE)

        composeTestRule.onNodeWithTag("zone_live_preview_tile_card")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Tętno", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Heart Rate", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "pl-w412dp-h900dp-xxhdpi")
    fun settingsScreenContent_powerPreviewLabel_isLocalizedInPolish() {
        renderZoneSettings(zoneType = ZoneType.PWR_BIKE)

        composeTestRule.onNodeWithTag("zone_live_preview_tile_card")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("Moc", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Power", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun previewLabelStringResources_areTranslatedAcrossAllNineLocales() {
        val nonEnglishLocales = listOf("de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        for (lang in nonEnglishLocales) {
            val config = Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(lang))
            }
            val localizedCtx = context.createConfigurationContext(config)
            val hrLabel = localizedCtx.getString(R.string.graph_heading_heart_rate)
            val powerLabel = localizedCtx.getString(R.string.graph_heading_power)

            assertFalse("Locale '$lang' must define non-blank HR label", hrLabel.isBlank())
            assertFalse("Locale '$lang' must define non-blank Power label", powerLabel.isBlank())
            assertFalse("Locale '$lang' HR label must not fall back to English 'Heart Rate'", hrLabel == "Heart Rate")
            assertFalse("Locale '$lang' Power label must not fall back to English 'Power'", powerLabel == "Power")
        }
    }

    @Test
    fun settingsScreenContent_hrTab_clearsNavigationBarInsetsWhenScrolledToBottom() {
        verifyNavigationBarClearance(zoneType = ZoneType.HR_RUN)
    }

    @Test
    fun settingsScreenContent_powerTab_clearsNavigationBarInsetsWhenScrolledToBottom() {
        verifyNavigationBarClearance(zoneType = ZoneType.PWR_BIKE)
    }

    private fun renderZoneSettings(zoneType: ZoneType): View {
        lateinit var rootView: View
        composeTestRule.setContent {
            rootView = LocalView.current
            ATrainingTrackerTheme(darkTheme = false) {
                SettingsScreenContent(
                    z1Max = if (zoneType == ZoneType.PWR_BIKE) 140 else 130,
                    z2Max = if (zoneType == ZoneType.PWR_BIKE) 190 else 150,
                    z3Max = if (zoneType == ZoneType.PWR_BIKE) 230 else 165,
                    z4Max = if (zoneType == ZoneType.PWR_BIKE) 270 else 180,
                    z5Max = 320,
                    z6Max = 380,
                    displayOptions = ZoneDisplayOptions(),
                    zoneType = zoneType,
                    onUpdateZone1Max = {},
                    onUpdateZone2Max = {},
                    onUpdateZone3Max = {},
                    onUpdateZone4Max = {},
                    onUpdateZone5Max = {},
                    onUpdateZone6Max = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        return rootView
    }

    private fun verifyNavigationBarClearance(zoneType: ZoneType) {
        val rootView = renderZoneSettings(zoneType = zoneType)

        val verticalScrollMatcher = hasScrollAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val baselineScrollNode = composeTestRule.onAllNodes(verticalScrollMatcher).onLast().fetchSemanticsNode()
        val baselineMaxScrollPx = baselineScrollNode.config[SemanticsProperties.VerticalScrollAxisRange].maxValue()

        // Dispatch synthetic 3-button Android navigation bar inset: 144px = 48.dp at xxhdpi (density 3.0)
        val navBarPx = 144
        val navBarDp = 48.dp
        composeTestRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootView, insets)
        }
        composeTestRule.waitForIdle()

        val insetScrollNode = composeTestRule.onAllNodes(verticalScrollMatcher).onLast().fetchSemanticsNode()
        val insetMaxScrollPx = insetScrollNode.config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        val maxScrollDeltaPx = insetMaxScrollPx - baselineMaxScrollPx

        // Verify strictly 1x navigation bar height added to scrollable range (144px, never 0px or 288px)
        assertEquals(
            "ZoneType $zoneType must increase vertical scroll range by strictly 1x navBarPx ($navBarPx px)",
            navBarPx.toFloat(),
            maxScrollDeltaPx,
            4f
        )

        // Scroll all the way to the bottom
        composeTestRule.runOnUiThread {
            insetScrollNode.config[SemanticsActions.ScrollBy].action?.invoke(0f, insetMaxScrollPx)
        }
        composeTestRule.waitForIdle()

        val rootHeightDp = 480.dp
        val navBarTopDp = rootHeightDp - navBarDp
        val previewCardBottomDp = composeTestRule.onNodeWithTag("zone_live_preview_tile_card")
            .getUnclippedBoundsInRoot().bottom

        assertTrue(
            "ZoneType $zoneType live preview card bottom ($previewCardBottomDp) must clear nav bar top ($navBarTopDp) with >= 16dp breathing room",
            previewCardBottomDp <= navBarTopDp - 16.dp
        )
    }
}
