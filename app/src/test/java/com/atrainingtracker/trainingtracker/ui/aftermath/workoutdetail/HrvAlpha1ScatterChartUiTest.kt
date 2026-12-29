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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Behavioral Robolectric Compose UI tests for [HrvAlpha1ScatterChart], [HrvAlpha1ScatterCard],
 * and [HrvThresholdSummaryCard] verifying:
 * - Dynamic T1/T2 scatter dot zone coloring (`REQ-HRV-044.3`, `TST-HRV-044.2`)
 * - Slow-to-fast Pace X-axis auto-scaling & full-width point distribution in Metric & Imperial (`TST-PER-043.8`)
 * - Hoisted lockstep mode synchronization & consistent `--` physiological gating (`TST-PER-044.8`)
 * - Modality-aware subtitles, Zone Comparison visibility/subtitle scoping, and HR tooltip alignment (`TST-PER-045.12`)
 * - Multi-locale stress layout (`en`, `de`, `pl` at `360.dp @ 1.3x`) & `Rule 8.5` screenshot captures
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w420dp-h1800dp-xhdpi")
class HrvAlpha1ScatterChartUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getUnit() } returns MyUnits.METRIC
    }

    @After
    fun tearDown() {
        unmockkStatic(TrainingApplication::class)
    }

    @Test
    fun testScatterDots_useCustomT1T2ThresholdsRatherThanDefaults() {
        val singlePoint = listOf(
            PathPoint(
                distance = 100.0,
                latLng = LatLng(0.0, 0.0),
                timeSec = 10L,
                hr = 145,
                hrvDfaA1 = 0.80,
                hrvArtifactRate = 0.0
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .testTag("scatter_custom_thresholds")
                ) {
                    HrvAlpha1ScatterChart(
                        points = singlePoint,
                        intensityMode = HrvScatterIntensityMode.HEART_RATE,
                        t1 = 0.90f,
                        t2 = 0.60f
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("scatter_custom_thresholds")
            .captureToImage()
            .asAndroidBitmap()

        val expectedBlendedOrange = lerp(Color.White, TTColor.Zone3, 0.65f)
        assertTrue(
            "Scatter dot at alpha1=0.80 with t1=0.90 must render blended Zone3 orange",
            bitmapContainsColorNear(bmp, expectedBlendedOrange, tolerance = 14)
        )
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testPaceScatterChart_spreadsRunningPointsAcrossFullWidthSlowToFast_MetricAndImperial() {
        val runningPoints = buildProgressiveRunningPoints()
        var activeUnit by mutableStateOf(MyUnits.METRIC)

        composeTestRule.setContent {
            val unit = activeUnit
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .testTag("scatter_pace_${unit.name}")
                ) {
                    HrvAlpha1ScatterChart(
                        points = runningPoints,
                        intensityMode = HrvScatterIntensityMode.PACE
                    )
                }
            }
        }

        for (unit in listOf(MyUnits.METRIC, MyUnits.IMPERIAL)) {
            every { TrainingApplication.getUnit() } returns unit
            composeTestRule.runOnIdle { activeUnit = unit }
            composeTestRule.waitForIdle()
            val bmp = composeTestRule.onNodeWithTag("scatter_pace_${unit.name}")
                .captureToImage()
                .asAndroidBitmap()

            // Zone2 green dots (slower speeds -> higher alpha1) must appear in the left half,
            // Zone4 red dots (faster speeds -> lower alpha1) must appear in the right half — proving
            // slow-to-fast left-to-right orientation and full chart width utilization (not squashed into leftmost 5%).
            val blendedZone2 = lerp(Color.White, TTColor.Zone2, 0.65f)
            val blendedZone4 = lerp(Color.White, TTColor.Zone4, 0.65f)

            val zone2XPositions = findColorXPositions(bmp, blendedZone2, tolerance = 16)
            val zone4XPositions = findColorXPositions(bmp, blendedZone4, tolerance = 16)
            assertTrue("[$unit] Expected Zone2 green dots in Pace scatter", zone2XPositions.isNotEmpty())
            assertTrue("[$unit] Expected Zone4 red dots in Pace scatter", zone4XPositions.isNotEmpty())

            val meanZone2X = zone2XPositions.average()
            val meanZone4X = zone4XPositions.average()
            assertTrue(
                "[$unit] Slow aerobic dots (meanX=$meanZone2X) must sit left of fast anaerobic dots (meanX=$meanZone4X)",
                meanZone2X < meanZone4X
            )
            assertTrue(
                "[$unit] Fast anaerobic dots (maxX=${zone4XPositions.max()}) must extend past 60% of chart width (${bmp.width * 0.6})",
                zone4XPositions.max() > bmp.width * 0.6
            )
        }
    }

    @Test
    @Tst("TST-PER-044.8", "TST-PER-045.12")
    fun testHoistedModeSyncConsistentGatingAndModalityAwareZoneComparison() {
        val noisyRunningPoints = buildNoisyRunningPoints()

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                var selectedMode by remember {
                    mutableStateOf(
                        HrvScatterMath.defaultIntensityMode(hasHr = true, hasPower = false, hasPace = true)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HrvAlpha1ScatterCard(
                        points = noisyRunningPoints,
                        selectedMode = selectedMode,
                        onSelectMode = { selectedMode = it }
                    )
                    HrvThresholdSummaryCard(
                        points = noisyRunningPoints,
                        configuredFtp = 250,
                        configuredHrMax = 190,
                        onUpdateHrZones = { _, _ -> },
                        selectedMode = selectedMode,
                        onSelectMode = { selectedMode = it }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // 1. Unified default starts on HEART_RATE on BOTH cards
        composeTestRule.onNodeWithTag("hrv_scatter_mode_hr_chip").assertIsSelected()
        composeTestRule.onNodeWithTag("hrv_threshold_mode_hr_chip").assertIsSelected()

        // 2. Running workout without power shows zero Cycling/Coggan Power copy & single >5%
        composeTestRule.onNodeWithTag("hrv_scatter_subtitle")
            .assertTextContains("Heart Rate & Pace", substring = true)
        composeTestRule.onNodeWithTag("hrv_scatter_artifact_footnote")
            .assertTextContains(">5%", substring = true)
        composeTestRule.onNodeWithTag("hrv_zone_comparison_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hrv_zone_comparison_subtitle")
            .assertTextContains("Heart Rate Zones", substring = true)

        // 3. Noisy flat scatter (R² < 0.10) emits "--" consistently on BOTH cards in HR mode
        assertSubtreeContainsText("hrv_scatter_t1_metric", "--")
        assertSubtreeContainsText("hrv_scatter_t2_metric", "--")
        assertSubtreeContainsText("hrv_threshold_hrvt1_metric", "--")
        assertSubtreeContainsText("hrv_threshold_hrvt2_metric", "--")

        // 4. Tapping Pace on Card 1 switches BOTH cards to PACE in lockstep & hides HR/Power Zone Comparison
        composeTestRule.onNodeWithTag("hrv_scatter_mode_pace_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("hrv_scatter_mode_pace_chip").assertIsSelected()
        composeTestRule.onNodeWithTag("hrv_threshold_mode_pace_chip").assertIsSelected()
        assertSubtreeContainsText("hrv_threshold_hrvt1_metric", "Aerobic Pace (T1)")
        assertSubtreeContainsText("hrv_threshold_hrvt2_metric", "Anaerobic Pace (T2)")
        assertSubtreeContainsText("hrv_scatter_t1_metric", "--")
        assertSubtreeContainsText("hrv_threshold_hrvt1_metric", "--")
        composeTestRule.onNodeWithTag("hrv_zone_comparison_section").assertDoesNotExist()

        // 5. Tapping Heart Rate on Card 2 switches BOTH cards back to HEART_RATE & restores Zone Comparison
        composeTestRule.onNodeWithTag("hrv_threshold_mode_hr_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("hrv_scatter_mode_hr_chip").assertIsSelected()
        composeTestRule.onNodeWithTag("hrv_threshold_mode_hr_chip").assertIsSelected()
        composeTestRule.onNodeWithTag("hrv_zone_comparison_section").assertIsDisplayed()
    }

    @Test
    @Tst("TST-PER-044.8")
    fun testStressLocales_enDePl_noParenthesisSplitAndConfidenceBadgeClearance() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val noisyRunningPoints = buildNoisyRunningPoints()

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeTestRule,
            baseContext = baseContext,
            locales = listOf("en", "de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HrvAlpha1ScatterCard(
                            points = noisyRunningPoints,
                            selectedMode = HrvScatterIntensityMode.HEART_RATE
                        )
                        HrvThresholdSummaryCard(
                            points = noisyRunningPoints,
                            configuredFtp = 250,
                            configuredHrMax = 190,
                            onUpdateHrZones = { _, _ -> },
                            selectedMode = HrvScatterIntensityMode.HEART_RATE
                        )
                    }
                }
            },
            verify = { localeTag, localizedContext ->
                // 1. Segmented buttons stay single-line with zero overflow
                val card1Bounds = composeTestRule.onNodeWithTag("hrv_scatter_mode_segmented_buttons").getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    composeTestRule.onNodeWithTag("hrv_scatter_mode_hr_chip"),
                    label = "$localeTag Card1 HR chip",
                    containerBounds = card1Bounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    composeTestRule.onNodeWithTag("hrv_scatter_mode_pace_chip"),
                    label = "$localeTag Card1 Pace chip",
                    containerBounds = card1Bounds
                )

                val card2Bounds = composeTestRule.onNodeWithTag("hrv_threshold_mode_selector").getUnclippedBoundsInRoot()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    composeTestRule.onNodeWithTag("hrv_threshold_mode_hr_chip"),
                    label = "$localeTag Card2 HR chip",
                    containerBounds = card2Bounds
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    composeTestRule.onNodeWithTag("hrv_threshold_mode_pace_chip"),
                    label = "$localeTag Card2 Pace chip",
                    containerBounds = card2Bounds
                )

                // 2. Card 1 (α1 = 0.75) / (α1 = 0.50) stays unbroken on one line (never splits mid-parenthesis)
                assertParenthesisLineUnbroken(
                    composeTestRule.onNodeWithTag("hrv_scatter_t1_metric").fetchSemanticsNode(),
                    label = "$localeTag Card1 T1 label"
                )
                assertParenthesisLineUnbroken(
                    composeTestRule.onNodeWithTag("hrv_scatter_t2_metric").fetchSemanticsNode(),
                    label = "$localeTag Card1 T2 label"
                )

                // 3. Confidence badge maintains >= 8 dp clearance from N: ... (either horizontally or wrapped vertically)
                val badgeBounds = composeTestRule.onNodeWithTag("hrv_threshold_confidence_badge").getUnclippedBoundsInRoot()
                val statsBounds = composeTestRule.onNodeWithTag("hrv_threshold_stats_group").getUnclippedBoundsInRoot()
                val sameLine = statsBounds.top < badgeBounds.bottom && badgeBounds.top < statsBounds.bottom
                if (sameLine) {
                    val hGap = statsBounds.left - badgeBounds.right
                    assertTrue(
                        "[$localeTag] Confidence badge and N: stats must have >= 8.dp horizontal gap, got $hGap",
                        hGap >= 7.5.dp
                    )
                } else {
                    val vGap = statsBounds.top - badgeBounds.bottom
                    assertTrue(
                        "[$localeTag] Wrapped stats row must clear badge cleanly (>= 4.dp), got $vGap",
                        vGap >= 4.dp
                    )
                }

                // 4. Locale-specific copy checks
                val expectedFootnote = localizedContext.getString(R.string.hrv_scatter_artifact_suppressed)
                assertFalse("[$localeTag] Footnote must not contain %%", expectedFootnote.contains("%%"))
                if (localeTag == "de") {
                    assertSubtreeContainsText("hrv_threshold_provenance_badge", "Frischefenster")
                } else if (localeTag == "pl") {
                    assertSubtreeContainsText("hrv_threshold_provenance_badge", "świeże okno 10–60 min")
                }
            }
        )
    }

    @Test
    @Tst("TST-PER-043.8")
    fun testCaptureRule85VisualInspectionScreenshots() {
        val captureEnabled = System.getProperty("att.captureScreenshots") == "true" ||
            System.getenv("ATT_CAPTURE_SCREENSHOTS") == "true"
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val imgDir = resolveWalkthroughImgDir()

        data class CaptureSpec(
            val fileName: String,
            val locale: String,
            val darkTheme: Boolean,
            val amoled: Boolean,
            val unit: MyUnits,
            val points: List<PathPoint>,
            val mode: HrvScatterIntensityMode,
            val widthDp: Int = 412,
            val fontScale: Float = 1.0f
        )

        val specs = listOf(
            CaptureSpec(
                fileName = "ATT-10311_01_running_pace_en_light.png",
                locale = "en",
                darkTheme = false,
                amoled = false,
                unit = MyUnits.METRIC,
                points = buildProgressiveRunningPoints(),
                mode = HrvScatterIntensityMode.PACE
            ),
            CaptureSpec(
                fileName = "ATT-10311_02_running_hr_de_light.png",
                locale = "de",
                darkTheme = false,
                amoled = false,
                unit = MyUnits.METRIC,
                points = buildNoisyRunningPoints(),
                mode = HrvScatterIntensityMode.HEART_RATE,
                widthDp = 360,
                fontScale = 1.0f
            ),
            CaptureSpec(
                fileName = "ATT-10311_03_running_pace_de_dark.png",
                locale = "de",
                darkTheme = true,
                amoled = false,
                unit = MyUnits.METRIC,
                points = buildProgressiveRunningPoints(),
                mode = HrvScatterIntensityMode.PACE,
                widthDp = 360,
                fontScale = 1.3f
            ),
            CaptureSpec(
                fileName = "ATT-10311_04_cycling_hr_pl_amoled.png",
                locale = "pl",
                darkTheme = true,
                amoled = true,
                unit = MyUnits.METRIC,
                points = buildCyclingTriModalPoints(),
                mode = HrvScatterIntensityMode.HEART_RATE,
                widthDp = 360,
                fontScale = 1.0f
            ),
            CaptureSpec(
                fileName = "ATT-10311_05_running_pace_en_amoled_imperial.png",
                locale = "en",
                darkTheme = true,
                amoled = true,
                unit = MyUnits.IMPERIAL,
                points = buildProgressiveRunningPoints(),
                mode = HrvScatterIntensityMode.PACE
            )
        )

        var activeSpec by mutableStateOf(specs.first())

        composeTestRule.setContent {
            val spec = activeSpec
            val localizedContext = StressLocaleComposeTestHelper.createLocalizedContext(baseContext, spec.locale, spec.fontScale)
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalDensity provides Density(density = baseDensity.density, fontScale = spec.fontScale)
            ) {
                ATrainingTrackerTheme(
                    darkTheme = spec.darkTheme,
                    amoled = spec.amoled,
                    setWindowColors = false
                ) {
                    Column(
                        modifier = Modifier
                            .width(spec.widthDp.dp)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(12.dp)
                            .testTag("att_10311_capture_root"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HrvAlpha1ScatterCard(
                            points = spec.points,
                            selectedMode = spec.mode,
                            onSelectMode = {}
                        )
                        HrvThresholdSummaryCard(
                            points = spec.points,
                            configuredFtp = 250,
                            configuredHrMax = 190,
                            onUpdateFtp = {},
                            onUpdateHrZones = { _, _ -> },
                            selectedMode = spec.mode,
                            onSelectMode = {}
                        )
                    }
                }
            }
        }

        for (spec in specs) {
            every { TrainingApplication.getUnit() } returns spec.unit
            composeTestRule.runOnIdle { activeSpec = spec }
            composeTestRule.waitForIdle()
            val bmp = composeTestRule.onNodeWithTag("att_10311_capture_root")
                .captureToImage()
                .asAndroidBitmap()
            assertTrue("Captured bitmap for ${spec.fileName} must be non-empty", bmp.width > 100 && bmp.height > 200)
            if (captureEnabled) {
                imgDir.mkdirs()
                FileOutputStream(File(imgDir, spec.fileName)).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
    }

    private fun resolveWalkthroughImgDir(): File {
        val candidates = listOf(
            File("docs/engineering/walkthroughs/img"),
            File("../docs/engineering/walkthroughs/img")
        )
        return candidates.firstOrNull { it.parentFile?.exists() == true } ?: candidates.first()
    }

    private fun buildProgressiveRunningPoints(): List<PathPoint> {
        // 20-minute progressive run: 9:30 min/km (1.75 m/s) -> 6:40 min/km (2.50 m/s), alpha1 0.96 -> 0.42
        val result = mutableListOf<PathPoint>()
        val startSec = 600L
        val endSec = 1800L
        for (t in startSec..endSec step 5L) {
            val frac = (t - startSec).toDouble() / (endSec - startSec).toDouble()
            val speedMps = 1.75 + frac * 0.75
            val hr = (132 + frac * 46).toInt()
            val a1 = 0.96 - frac * 0.54
            result.add(
                PathPoint(
                    distance = (t - startSec) * 2.1,
                    latLng = LatLng(48.1, 11.5),
                    altitude = 500.0,
                    timeSec = t,
                    hr = hr,
                    power = null,
                    speedMps = speedMps,
                    hrvDfaA1 = a1,
                    hrvArtifactRate = 0.7
                )
            )
        }
        return result
    }

    private fun buildNoisyRunningPoints(): List<PathPoint> {
        // Mirrors 2026-12-07_173436 rauskommen #8: 48 min fresh window, HR + Pace (no Power), flat/noisy R² < 0.10
        val result = mutableListOf<PathPoint>()
        for (min in 10 until 58) {
            val isEven = min % 2 == 0
            val hr = 142 + (min % 7) * 3
            val speedMps = 1.80 + (min % 5) * 0.16
            val a1 = if (isEven) 0.93 else 0.43
            for (offsetSec in 0L until 60L step 15L) {
                result.add(
                    PathPoint(
                        distance = min * 120.0 + offsetSec * 2.0,
                        latLng = LatLng(48.1, 11.5),
                        altitude = 500.0,
                        timeSec = min * 60L + offsetSec,
                        hr = hr,
                        power = null,
                        speedMps = speedMps,
                        hrvDfaA1 = a1,
                        hrvArtifactRate = 0.7
                    )
                )
            }
        }
        return result
    }

    private fun buildCyclingTriModalPoints(): List<PathPoint> {
        val result = mutableListOf<PathPoint>()
        val startSec = 600L
        val endSec = 2400L
        for (t in startSec..endSec step 10L) {
            val frac = (t - startSec).toDouble() / (endSec - startSec).toDouble()
            val hr = (128 + frac * 48).toInt()
            val power = (165 + frac * 135).toInt()
            val speedMps = 6.5 + frac * 3.5
            val a1 = 0.95 - frac * 0.53
            result.add(
                PathPoint(
                    distance = (t - startSec) * 8.0,
                    latLng = LatLng(48.1, 11.5),
                    altitude = 500.0,
                    timeSec = t,
                    hr = hr,
                    power = power,
                    speedMps = speedMps,
                    hrvDfaA1 = a1,
                    hrvArtifactRate = 0.9
                )
            )
        }
        return result
    }

    private fun assertSubtreeContainsText(tag: String, expectedSubstring: String) {
        val root = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val texts = mutableListOf<String>()
        fun collect(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { texts.add(it.text) }
            node.children.forEach(::collect)
        }
        collect(root)
        assertTrue(
            "Node '$tag' subtree texts $texts must contain '$expectedSubstring'",
            texts.any { it.contains(expectedSubstring) }
        )
    }

    private fun assertParenthesisLineUnbroken(root: SemanticsNode, label: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        fun visit(node: SemanticsNode) {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.let { action ->
                val out = mutableListOf<TextLayoutResult>()
                if (action.invoke(out)) {
                    layouts.addAll(out)
                }
            }
            node.children.forEach(::visit)
        }
        visit(root)

        val targetLayout = layouts.firstOrNull { it.layoutInput.text.text.contains("(α1") }
        assertTrue("[$label] Expected label containing '(α1'", targetLayout != null)
        targetLayout!!
        val fullText = targetLayout.layoutInput.text.text
        val openIdx = fullText.indexOf("(α1")
        val closeIdx = fullText.indexOf(')', startIndex = openIdx)
        assertTrue("[$label] Expected closing ')' in '$fullText'", closeIdx > openIdx)

        val openLine = targetLayout.getLineForOffset(openIdx)
        val closeLine = targetLayout.getLineForOffset(closeIdx)
        assertTrue(
            "[$label] Parenthetical '(α1 = X.XX)' must stay unbroken on a single line (openLine=$openLine, closeLine=$closeLine, text='$fullText')",
            openLine == closeLine
        )
    }

    private fun bitmapContainsColorNear(bitmap: Bitmap, target: Color, tolerance: Int = 14): Boolean =
        findColorXPositions(bitmap, target, tolerance).isNotEmpty()

    private fun findColorXPositions(bitmap: Bitmap, target: Color, tolerance: Int = 14): List<Int> {
        val targetArgb = target.toArgb()
        val tr = android.graphics.Color.red(targetArgb)
        val tg = android.graphics.Color.green(targetArgb)
        val tb = android.graphics.Color.blue(targetArgb)
        val xs = mutableListOf<Int>()

        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val px = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(px) < 200) continue
                val dr = abs(android.graphics.Color.red(px) - tr)
                val dg = abs(android.graphics.Color.green(px) - tg)
                val db = abs(android.graphics.Color.blue(px) - tb)
                if (dr <= tolerance && dg <= tolerance && db <= tolerance) {
                    xs.add(x)
                }
            }
        }
        return xs
    }
}
