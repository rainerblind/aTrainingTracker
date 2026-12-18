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

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.GridActions
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.LocalSensorGridHostContext
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.SensorGridHostContext
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.SensorGridScreen
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingScreenState
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.StopTrackingCoachmarkBanner
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification suite for `ATT-10683` (`REQ-UI-2812`, `TST-UI-2812`):
 * - Verifies `StopTrackingCoachmarkBanner` wraps cleanly with zero visual overflow / mid-word
 *   ellipsis across `360 dp` and `411 dp` viewports, `130%` font scale, and all 9 locales, while
 *   enforcing `>= 48.dp` CTA and dismiss touch targets.
 * - Verifies 3-column `SensorGridScreen` / `SensorFieldView` tiles (`Steigung` + `5 s Ø`, `slope`
 *   + `5 s Ø`, `Schrittfreq.` + `5 s Ø` at `colWeight = 0.9f`) render with zero hard mid-word
 *   clipping across `360–411 dp` and `130%` font scale, while wider 1-/2-column tiles preserve
 *   side-by-side single-line headers.
 * - Captures `Rule 8.5` multi-theme Light & Dark/AMOLED `de`/`en` visual evidence PNGs.
 */
// Linked test specs: TST-UI-2812, TST-UI-2812.1, TST-UI-2812.2, TST-UI-2812.3
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class CockpitTextClippingComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val noOpGridActions = object : GridActions {
        override fun onEditField(fieldState: SensorFieldState) {}
        override fun onDeleteField(fieldState: SensorFieldState) {}
        override fun onAddRow(beforeRow: Int) {}
        override fun onAddCol(atRow: Int, beforeCol: Int) {}
    }

    private fun extractTextLayoutResult(tag: String): TextLayoutResult {
        val node: SemanticsNode = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("Node '$tag' must support GetTextLayoutResult", action?.invoke(results) == true)
        assertTrue("Node '$tag' must produce a TextLayoutResult", results.isNotEmpty())
        return results.first()
    }

    private fun assertZeroTextClippingOrEllipsis(tag: String, contextDesc: String, expectedSingleLine: Boolean = false) {
        val layout = extractTextLayoutResult(tag)
        val fullText = layout.layoutInput.text.text
        val visibleEnd = layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)
        val diag = "text='$fullText' lines=${layout.lineCount} visibleEnd=$visibleEnd/${fullText.length} " +
            "size=${layout.size} mpW=${layout.multiParagraph.width} mpH=${layout.multiParagraph.height} " +
            "overflowW=${layout.didOverflowWidth} overflowH=${layout.didOverflowHeight}"

        if (expectedSingleLine) {
            assertEquals("$contextDesc must remain single-line ($diag)", 1, layout.lineCount)
        }
        assertFalse("$contextDesc must not overflow vertically ($diag)", layout.didOverflowHeight)
        assertEquals(
            "$contextDesc must render all characters without mid-word clipping ($diag)",
            fullText.length,
            visibleEnd
        )
        for (line in 0 until layout.lineCount) {
            assertFalse("$contextDesc line $line must not ellipsize ($diag)", layout.isLineEllipsized(line))
            val renderedLineWidth = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue(
                "$contextDesc line $line glyph width ($renderedLineWidth) exceeds box width (${layout.size.width}) ($diag)",
                renderedLineWidth <= layout.size.width + 1.5f
            )
        }
    }
    private fun localizedContext(languageTag: String): Pair<Context, Configuration> {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val locale = Locale.forLanguageTag(languageTag)
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
        }
        return baseContext.createConfigurationContext(config) to config
    }

    private fun buildStandardCockpitFields(isGerman: Boolean): List<SensorFieldState> {
        val hrCutoffs = listOf(132, 145, 158, 171)
        return listOf(
            SensorFieldState(
                configHash = 1,
                sensorFieldId = 201L,
                rowNr = 1,
                colNr = 1,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Aktiv" else "active",
                filterDescription = "",
                value = "00:42:18",
                units = "",
                zoneColor = Color.Transparent,
                sensorType = SensorType.TIME_ACTIVE
            ),
            SensorFieldState(
                configHash = 2,
                sensorFieldId = 202L,
                rowNr = 1,
                colNr = 2,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Dist." else "dist.",
                filterDescription = "",
                value = "18.4",
                units = "km",
                zoneColor = Color.Transparent,
                sensorType = SensorType.DISTANCE_m
            ),
            SensorFieldState(
                configHash = 3,
                sensorFieldId = 203L,
                rowNr = 1,
                colNr = 3,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Uhrzeit" else "time of day",
                filterDescription = "",
                value = "14:28",
                units = "",
                zoneColor = Color.Transparent,
                sensorType = SensorType.TIME_OF_DAY
            ),
            SensorFieldState(
                configHash = 4,
                sensorFieldId = 204L,
                rowNr = 2,
                colNr = 1,
                viewSize = ViewSize.HUGE,
                label = if (isGerman) "Geschw." else "spd",
                filterDescription = "2 s Ø",
                value = "28.4",
                units = "km/h",
                zoneColor = Color.Transparent,
                sensorType = SensorType.SPEED_mps,
                showGraph = true,
                sparklineSamples = listOf(24.5f, 26.2f, 27.1f, 28.0f, 28.4f, 27.9f, 28.4f),
                sparklineSpanSeconds = 300
            ),
            SensorFieldState(
                configHash = 5,
                sensorFieldId = 205L,
                rowNr = 3,
                colNr = 1,
                viewSize = ViewSize.LARGE,
                label = if (isGerman) "HF" else "HR",
                filterDescription = "3 s Ø",
                value = "152",
                units = "bpm",
                zoneColor = TTColor.Zone3,
                zoneDisplayOptions = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = false, showGauge = true),
                zoneGaugeState = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
                    needleFraction = 0.54f,
                    activeZoneIndex = 3,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(hrCutoffs, isPower = false)
                ),
                sensorType = SensorType.HR,
                showBar = true,
                showGraph = true,
                sparklineSamples = listOf(145f, 148f, 150f, 151f, 152f, 151f, 152f),
                sparklineSpanSeconds = 300,
                graphColor = "DYNAMIC_ZONE",
                sparklineZoneThresholds = SparklineZoneThresholds(
                    cutoffs = listOf(132f, 145f, 158f, 171f),
                    zoneColors = ZoneGaugeMath.HR_SEGMENT_COLORS
                )
            ),
            SensorFieldState(
                configHash = 6,
                sensorFieldId = 206L,
                rowNr = 4,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = if (isGerman) "Höhe" else "alt.",
                filterDescription = "",
                value = "451",
                units = "m",
                zoneColor = Color.Transparent,
                sensorType = SensorType.ALTITUDE,
                colWeight = 1.0f
            ),
            SensorFieldState(
                configHash = 7,
                sensorFieldId = 207L,
                rowNr = 4,
                colNr = 2,
                viewSize = ViewSize.NORMAL,
                label = if (isGerman) "Steigung" else "slope",
                filterDescription = "5 s Ø",
                value = "6.4",
                units = "%",
                zoneColor = Color.Transparent,
                sensorType = SensorType.SLOPE,
                colWeight = 0.9f
            ),
            SensorFieldState(
                configHash = 8,
                sensorFieldId = 208L,
                rowNr = 4,
                colNr = 3,
                viewSize = ViewSize.NORMAL,
                label = if (isGerman) "Hoch" else "ascent",
                filterDescription = "",
                value = "382",
                units = "m",
                zoneColor = Color.Transparent,
                sensorType = SensorType.ASCENT,
                colWeight = 1.1f
            )
        )
    }

    @Test
    @Tst("TST-UI-2812.1")
    fun testStopTrackingCoachmarkBanner_deAndEn_360dpAnd411dp_zeroEllipsisAnd48dpTargets() {
        var widthDp by mutableStateOf(360.dp)
        var fontScale by mutableStateOf(1.0f)
        var langTag by mutableStateOf("de")
        var showTabClicks = 0
        var dismissClicks = 0

        composeRule.setContent {
            val (ctx, cfg) = localizedContext(langTag)
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides ctx,
                LocalConfiguration provides cfg,
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(widthDp)) {
                        StopTrackingCoachmarkBanner(
                            onShowControlTab = { showTabClicks++ },
                            onDismiss = { dismissClicks++ }
                        )
                    }
                }
            }
        }

        val matrix = listOf(
            Triple("de", 360.dp, 1.0f),
            Triple("de", 411.dp, 1.0f),
            Triple("de", 360.dp, 1.3f),
            Triple("en", 360.dp, 1.0f),
            Triple("en", 411.dp, 1.0f),
            Triple("en", 360.dp, 1.3f)
        )

        for ((locale, width, scale) in matrix) {
            composeRule.runOnIdle {
                langTag = locale
                widthDp = width
                fontScale = scale
            }
            composeRule.waitForIdle()

            assertZeroTextClippingOrEllipsis(
                tag = "stop_tracking_coachmark_hint_text",
                contextDesc = "Coachmark hint (locale=$locale width=$width fontScale=$scale)"
            )
            assertZeroTextClippingOrEllipsis(
                tag = "stop_tracking_coachmark_show_tab_text",
                contextDesc = "Coachmark CTA (locale=$locale width=$width fontScale=$scale)",
                expectedSingleLine = true
            )

            val density = composeRule.density.density
            val showBtnBounds = composeRule.onNodeWithTag("stop_tracking_coachmark_show_tab_button")
                .fetchSemanticsNode().boundsInRoot
            val dismissBtnBounds = composeRule.onNodeWithTag("stop_tracking_coachmark_dismiss_button")
                .fetchSemanticsNode().boundsInRoot
            val hintBounds = composeRule.onNodeWithTag("stop_tracking_coachmark_hint_text", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot

            assertTrue(
                "Show Control CTA width must be >= 48dp",
                showBtnBounds.width / density >= 47.5f
            )
            assertTrue(
                "Show Control CTA height must be >= 48dp",
                showBtnBounds.height / density >= 47.5f
            )
            assertTrue(
                "Dismiss button width must be >= 48dp",
                dismissBtnBounds.width / density >= 47.5f
            )
            assertTrue(
                "Dismiss button height must be >= 48dp",
                dismissBtnBounds.height / density >= 47.5f
            )
            assertTrue(
                "Hint text must not overlap Dismiss button horizontally",
                hintBounds.right <= dismissBtnBounds.left + 1f
            )
            assertTrue(
                "Show Control CTA row must sit cleanly below hint text without vertical overlap",
                showBtnBounds.top >= hintBounds.bottom - 1f
            )
        }

        composeRule.onNodeWithTag("stop_tracking_coachmark_show_tab_button").performClick()
        composeRule.onNodeWithTag("stop_tracking_coachmark_dismiss_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, showTabClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    @Tst("TST-UI-2812.1")
    fun testStopTrackingCoachmarkBanner_allNineLocales_360dp_zeroVisualOverflow() {
        val locales = listOf("en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        var activeLocale by mutableStateOf("en")

        composeRule.setContent {
            val (ctx, cfg) = localizedContext(activeLocale)
            CompositionLocalProvider(
                LocalContext provides ctx,
                LocalConfiguration provides cfg
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(360.dp)) {
                        StopTrackingCoachmarkBanner(onShowControlTab = {}, onDismiss = {})
                    }
                }
            }
        }

        for (locale in locales) {
            composeRule.runOnIdle { activeLocale = locale }
            composeRule.waitForIdle()

            assertZeroTextClippingOrEllipsis(
                tag = "stop_tracking_coachmark_hint_text",
                contextDesc = "Coachmark hint (locale='$locale' 360dp)"
            )
            assertZeroTextClippingOrEllipsis(
                tag = "stop_tracking_coachmark_show_tab_text",
                contextDesc = "Coachmark CTA (locale='$locale' 360dp)",
                expectedSingleLine = true
            )
        }
    }

    @Test
    @Tst("TST-UI-2812.2")
    fun testThreeColumnSensorGrid_deSteigungAndEnSlopeWith5sAvg_360dpAnd411dp_zeroMidWordClipping() {
        var widthDp: Dp by mutableStateOf(360.dp)
        var fontScale by mutableStateOf(1.0f)
        var slopeLabel by mutableStateOf("Steigung")
        var isGerman by mutableStateOf(true)
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme {
                    Box(modifier = Modifier.width(widthDp)) {
                        val hostContext = SensorGridHostContext(
                            trackingModeOverride = TrackingMode.TRACKING,
                            isAutoPausedOverride = false,
                            tuningConfigOverride = TuningConfig()
                        )
                        val fields = buildStandardCockpitFields(isGerman = isGerman).map { f ->
                            if (f.sensorFieldId == 207L) f.copy(label = slopeLabel) else f
                        }
                        CompositionLocalProvider(LocalSensorGridHostContext provides hostContext) {
                            SensorGridScreen(
                                state = TrackingScreenState(
                                    showMap = false,
                                    showElevationProfile = false,
                                    showLiveSegments = false,
                                    showLiveClimbs = false,
                                    showNavigationHints = false,
                                    fields = fields
                                ),
                                screenMode = ScreenMode.TRACKING,
                                gridActions = noOpGridActions,
                                currentLocationFlow = locationFlow,
                                liveSegments = segmentsFlow
                            )
                        }
                    }
                }
            }
        }

        val cases = listOf(
            // German Standard Steigung + 5 s Ø at 360dp, 411dp, and 130% font scale
            Triple("Steigung", 360.dp, 1.0f),
            Triple("Steigung", 411.dp, 1.0f),
            Triple("Steigung", 360.dp, 1.3f),
            // Ultra-long German sensor label stress case in 0.9f 3-column tile
            Triple("Schrittfreq.", 360.dp, 1.0f),
            // Dutch & English slope labels
            Triple("helling", 360.dp, 1.0f),
            Triple("slope", 360.dp, 1.0f),
            Triple("slope", 411.dp, 1.0f)
        )

        for ((label, width, scale) in cases) {
            composeRule.runOnIdle {
                slopeLabel = label
                isGerman = label != "slope"
                widthDp = width
                fontScale = scale
            }
            composeRule.waitForIdle()

            assertZeroTextClippingOrEllipsis(
                tag = "sensor_field_label_207",
                contextDesc = "3-column tile label '$label' (width=$width fontScale=$scale)",
                expectedSingleLine = true
            )
            assertZeroTextClippingOrEllipsis(
                tag = "sensor_field_filter_207",
                contextDesc = "3-column tile filter '5 s Ø' for '$label' (width=$width fontScale=$scale)",
                expectedSingleLine = true
            )

            val labelBounds = composeRule.onNodeWithTag("sensor_field_label_207", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val filterBounds = composeRule.onNodeWithTag("sensor_field_filter_207", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot

            val separatedHorizontally = labelBounds.right <= filterBounds.left + 1f
            val separatedVertically = labelBounds.bottom <= filterBounds.top + 1f
            assertTrue(
                "Label '$label' and '5 s Ø' must be cleanly separated either side-by-side or stacked " +
                    "(label=$labelBounds, filter=$filterBounds)",
                separatedHorizontally || separatedVertically
            )
        }
    }

    @Test
    @Tst("TST-UI-2812.2")
    fun testWideOneAndTwoColumnSensorTiles_preserveSideBySideSingleLineHeader() {
        val wideSlopeTile = SensorFieldState(
            configHash = 10,
            sensorFieldId = 301L,
            rowNr = 1,
            colNr = 1,
            viewSize = ViewSize.NORMAL,
            label = "Steigung",
            filterDescription = "5 s Ø",
            value = "6.4",
            units = "%",
            zoneColor = Color.Transparent,
            sensorType = SensorType.SLOPE
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.width(200.dp)) {
                    SensorFieldView(
                        fieldState = wideSlopeTile,
                        screenMode = ScreenMode.TRACKING,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertZeroTextClippingOrEllipsis(
            tag = "sensor_field_label_301",
            contextDesc = "Wide 2-column label",
            expectedSingleLine = true
        )
        assertZeroTextClippingOrEllipsis(
            tag = "sensor_field_filter_301",
            contextDesc = "Wide 2-column filter",
            expectedSingleLine = true
        )

        val labelBounds = composeRule.onNodeWithTag("sensor_field_label_301", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val filterBounds = composeRule.onNodeWithTag("sensor_field_filter_301", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Wide 2-column tile must keep label and filter side-by-side (label=$labelBounds, filter=$filterBounds)",
            labelBounds.right < filterBounds.left && kotlin.math.abs(labelBounds.top - filterBounds.top) < 8f
        )
    }

    @Test
    @Tst("TST-UI-2812.3")
    fun testCaptureRule8_5_cockpitBannerAndThreeColumnSteigungScreenshots() {
        val rootDir = resolveProjectRoot()
        val imgDir = File(rootDir, "docs/engineering/test_evidence/tickets/ATT-10683/screenshots").apply { mkdirs() }

        data class CaptureScenario(
            val fileName: String,
            val langTag: String,
            val widthDp: Dp,
            val darkTheme: Boolean,
            val amoled: Boolean
        )

        val scenarios = listOf(
            CaptureScenario("ATT-10683_cockpit_de_light_411dp.png", "de", 411.dp, darkTheme = false, amoled = false),
            CaptureScenario("ATT-10683_cockpit_de_amoled_360dp.png", "de", 360.dp, darkTheme = true, amoled = true),
            CaptureScenario("ATT-10683_cockpit_en_light_411dp.png", "en", 411.dp, darkTheme = false, amoled = false),
            CaptureScenario("ATT-10683_cockpit_en_dark_360dp.png", "en", 360.dp, darkTheme = true, amoled = false)
        )

        var activeScenario by mutableStateOf(scenarios.first())
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())

        composeRule.setContent {
            val scenario = activeScenario
            val (ctx, cfg) = localizedContext(scenario.langTag)
            CompositionLocalProvider(
                LocalContext provides ctx,
                LocalConfiguration provides cfg
            ) {
                ATrainingTrackerTheme(darkTheme = scenario.darkTheme, amoled = scenario.amoled) {
                    val bgColor = if (scenario.amoled) Color.Black else MaterialTheme.colorScheme.background
                    Surface(
                        color = bgColor,
                        modifier = Modifier
                            .width(scenario.widthDp)
                            .fillMaxSize()
                            .testTag("att10683_screenshot_root")
                    ) {
                        Box(modifier = Modifier.fillMaxSize().background(bgColor)) {
                            val hostContext = SensorGridHostContext(
                                trackingModeOverride = TrackingMode.TRACKING,
                                isAutoPausedOverride = false,
                                tuningConfigOverride = TuningConfig()
                            )
                            CompositionLocalProvider(LocalSensorGridHostContext provides hostContext) {
                                SensorGridScreen(
                                    state = TrackingScreenState(
                                        showMap = false,
                                        showElevationProfile = false,
                                        showLiveSegments = false,
                                        showLiveClimbs = false,
                                        showNavigationHints = false,
                                        fields = buildStandardCockpitFields(isGerman = scenario.langTag == "de")
                                    ),
                                    screenMode = ScreenMode.TRACKING,
                                    gridActions = noOpGridActions,
                                    currentLocationFlow = locationFlow,
                                    liveSegments = segmentsFlow
                                )
                            }
                            StopTrackingCoachmarkBanner(
                                onShowControlTab = {},
                                onDismiss = {},
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    }
                }
            }
        }

        for (scenario in scenarios) {
            composeRule.runOnIdle { activeScenario = scenario }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("stop_tracking_coachmark_banner").assertIsDisplayed()
            val bitmap = composeRule.onNodeWithTag("att10683_screenshot_root")
                .captureToImage()
                .asAndroidBitmap()
            val outFile = File(imgDir, scenario.fileName)
            if (!outFile.exists() || java.lang.Boolean.getBoolean("att10683.captureScreenshots")) {
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
            }
            assertTrue("Rendered bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
            assertTrue("Screenshot must exist and be non-empty: ${outFile.absolutePath}", outFile.length() > 1_000L)
        }
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            if (File(dir, "gradlew").exists() && File(dir, "settings.gradle").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        return File(".").canonicalFile
    }
}
