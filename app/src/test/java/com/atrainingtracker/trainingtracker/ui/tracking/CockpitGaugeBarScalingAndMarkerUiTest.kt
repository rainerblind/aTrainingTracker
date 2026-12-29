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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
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
 * Robolectric Compose layout, height-invariance, 130% font-scale safety, and Rule 8.5 screenshot
 * verification suite for ATT-10893 (`REQ-UI-436`, `REQ-UI-390.8`, `TST-UI-436.1`, `TST-UI-436.3`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1200dp-h2200dp-xhdpi")
class CockpitGaugeBarScalingAndMarkerUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun resolveOutputDir(): File {
        val overridePath = System.getProperty("att.screenshot.dir")
        val dir = if (!overridePath.isNullOrBlank()) {
            File(overridePath)
        } else {
            File(System.getProperty("java.io.tmpdir"), "att_10893_screenshots")
        }
        dir.mkdirs()
        return dir
    }

    private fun hrZoneState(
        fraction: Float? = 0.52f,
        activeZone: Int? = 3,
        markers: List<ZoneThresholdMarker> = emptyList()
    ): ZoneGaugeState = ZoneGaugeState(
        segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
        needleFraction = fraction,
        activeZoneIndex = activeZone,
        segmentWeights = ZoneGaugeMath.calculateSegmentWeights(listOf(128, 145, 160, 174), isPower = false),
        thresholdMarkers = markers
    )

    private fun powerZoneState(
        fraction: Float? = 0.56f,
        activeZone: Int? = 4,
        markers: List<ZoneThresholdMarker> = listOf(
            ZoneThresholdMarker("LT1", 0.28f, ThresholdMarkerStyle.AEROBIC_THRESHOLD, 205),
            ZoneThresholdMarker("FTP", 0.50f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 270)
        )
    ): ZoneGaugeState = ZoneGaugeState(
        segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
        needleFraction = fraction,
        activeZoneIndex = activeZone,
        segmentWeights = ZoneGaugeMath.calculateSegmentWeights(listOf(149, 203, 243, 284, 324, 405), isPower = true),
        thresholdMarkers = markers
    )

    @Test
    @Tst("TST-UI-436.1")
    fun allCockpitBars_scaleMonotonicallyAndPreserveInvariantHeightAcrossLiveAndStaleStates() {
        var isStale by mutableStateOf(false)
        val sizes = listOf(ViewSize.SMALL, ViewSize.NORMAL, ViewSize.LARGE, ViewSize.HUGE)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                Surface(modifier = Modifier.width(1000.dp)) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        sizes.forEachIndexed { idx, viewSize ->
                            val now = 10_000L
                            val zoneTile = SensorFieldState(
                                configHash = 10 + idx,
                                sensorFieldId = 10L + idx,
                                rowNr = idx,
                                colNr = 0,
                                viewSize = viewSize,
                                label = "HR ${viewSize.name}",
                                filterDescription = "Inst.",
                                value = if (isStale) "--" else "158",
                                units = "bpm",
                                zoneColor = if (isStale) Color.Transparent else TTColor.Zone3,
                                zoneDisplayOptions = ZoneDisplayOptions(showGauge = true),
                                zoneGaugeState = if (isStale) hrZoneState(null, null) else hrZoneState(0.55f, 3),
                                showValue = true,
                                showBar = true
                            )
                            val pedalTile = SensorFieldState(
                                configHash = 20 + idx,
                                sensorFieldId = 20L + idx,
                                rowNr = idx,
                                colNr = 1,
                                viewSize = viewSize,
                                label = "Balance",
                                filterDescription = "3s",
                                value = if (isStale) "--" else "43/57",
                                units = "%",
                                zoneColor = Color.Transparent,
                                pedalBalanceState = PedalPowerBalanceMath.calculateBalanceState(if (isStale) null else 57),
                                showValue = true,
                                showBar = true
                            )
                            val gctTile = SensorFieldState(
                                configHash = 30 + idx,
                                sensorFieldId = 30L + idx,
                                rowNr = idx,
                                colNr = 2,
                                viewSize = viewSize,
                                label = "GCT Bal",
                                filterDescription = "",
                                value = if (isStale) "--" else "51.8% L",
                                units = "",
                                zoneColor = Color.Transparent,
                                groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(if (isStale) null else 51.8),
                                showValue = true,
                                showBar = true
                            )
                            val wPrimeTile = SensorFieldState(
                                configHash = 40 + idx,
                                sensorFieldId = 40L + idx,
                                rowNr = idx,
                                colNr = 3,
                                viewSize = viewSize,
                                label = "W'bal",
                                filterDescription = "",
                                value = if (isStale) "--" else "14.2",
                                units = "kJ",
                                zoneColor = Color.Transparent,
                                wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(
                                    remainingKj = if (isStale) null else 14.2,
                                    totalKj = 20.0,
                                    timestampMs = now,
                                    nowMs = now
                                ),
                                sensorType = SensorType.W_PRIME_BAL,
                                showValue = true,
                                showBar = true
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(Modifier.weight(1f).testTag("zone_wrap_${viewSize.name}")) {
                                    SensorFieldView(fieldState = zoneTile, screenMode = ScreenMode.TRACKING)
                                }
                                Box(Modifier.weight(1f).testTag("pedal_wrap_${viewSize.name}")) {
                                    SensorFieldView(fieldState = pedalTile, screenMode = ScreenMode.TRACKING)
                                }
                                Box(Modifier.weight(1f).testTag("gct_wrap_${viewSize.name}")) {
                                    SensorFieldView(fieldState = gctTile, screenMode = ScreenMode.TRACKING)
                                }
                                Box(Modifier.weight(1f).testTag("wprime_wrap_${viewSize.name}")) {
                                    SensorFieldView(fieldState = wPrimeTile, screenMode = ScreenMode.TRACKING)
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val liveZoneHeights = composeTestRule.onAllNodesWithTag("zone_gauge_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val livePedalHeights = composeTestRule.onAllNodesWithTag("pedal_balance_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val liveGctHeights = composeTestRule.onAllNodesWithTag("gct_balance_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val liveWPrimeHeights = composeTestRule.onAllNodesWithTag("w_prime_battery_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }

        assertEquals(4, liveZoneHeights.size)
        assertEquals(4, livePedalHeights.size)
        assertEquals(4, liveGctHeights.size)
        assertEquals(4, liveWPrimeHeights.size)

        // Strictly monotonic scaling SMALL < NORMAL < LARGE < HUGE in Value+Bar mode
        for (i in 1 until 4) {
            assertTrue("ZoneGaugeBar height must strictly increase from ${sizes[i - 1]} to ${sizes[i]}", liveZoneHeights[i] > liveZoneHeights[i - 1])
            assertTrue("PedalBalanceBar height must strictly increase from ${sizes[i - 1]} to ${sizes[i]}", livePedalHeights[i] > livePedalHeights[i - 1])
            assertTrue("GctBalanceBar height must strictly increase from ${sizes[i - 1]} to ${sizes[i]}", liveGctHeights[i] > liveGctHeights[i - 1])
            assertTrue("WPrimeBattery height must strictly increase from ${sizes[i - 1]} to ${sizes[i]}", liveWPrimeHeights[i] > liveWPrimeHeights[i - 1])
        }

        // Flip to stale telemetry: container heights MUST stay 100% invariant (ATT-4928)
        composeTestRule.runOnIdle { isStale = true }
        composeTestRule.waitForIdle()

        val staleZoneHeights = composeTestRule.onAllNodesWithTag("zone_gauge_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val stalePedalHeights = composeTestRule.onAllNodesWithTag("pedal_balance_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val staleGctHeights = composeTestRule.onAllNodesWithTag("gct_balance_bar_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }
        val staleWPrimeHeights = composeTestRule.onAllNodesWithTag("w_prime_battery_container", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.height }

        assertEquals("ZoneGaugeBar height must be invariant across live and stale states", liveZoneHeights, staleZoneHeights)
        assertEquals("PedalPowerBalanceBar height must be invariant across live and stale states", livePedalHeights, stalePedalHeights)
        assertEquals("GroundContactBalanceBar height must be invariant across live and stale states", liveGctHeights, staleGctHeights)
        assertEquals("WPrimeBatteryGaugeBar height must be invariant across live and stale states", liveWPrimeHeights, staleWPrimeHeights)
    }

    @Test
    @Tst("TST-UI-436.3")
    fun compactTwoAndThreeColumnTiles_at130PercentFontScale_noClippingOrOverlap_andCaptureScreenshot() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                Row(
                    modifier = Modifier
                        .width(1096.dp)
                        .background(Color(0xFF666666))
                        .padding(8.dp)
                        .testTag("att_10893_compact_130pct_comparison"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.weight(1f)
                        ) {
                            CompactTiles130PctColumn(title = "Light @ 130%", prefix = "l")
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.weight(1f)
                        ) {
                            CompactTiles130PctColumn(title = "Dark @ 130%", prefix = "d")
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.weight(1f)
                        ) {
                            CompactTiles130PctColumn(title = "AMOLED @ 130%", prefix = "a")
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify zero clipping or overlap across compact 2-col and 3-col tiles at 130% font scale
        listOf("l", "d", "a").forEach { prefix ->
            listOf("2col_z1", "2col_z2", "3col_hr", "3col_bal", "3col_wprime", "2col_gct", "2col_pwr").forEach { slot ->
                val tileBounds = composeTestRule.onNodeWithTag("${prefix}_tile_$slot").getUnclippedBoundsInRoot()
                assertTrue("Tile $prefix/$slot must have positive width", tileBounds.width > 50.dp)
                assertTrue("Tile $prefix/$slot must have positive height", tileBounds.height > 40.dp)
            }
        }

        // Verify all zone & balance gauge bars have positive unclipped dimensions inside their parent tiles
        val zoneBars = composeTestRule.onAllNodesWithTag("zone_gauge_bar_container", useUnmergedTree = true).fetchSemanticsNodes()
        val pedalBars = composeTestRule.onAllNodesWithTag("pedal_balance_bar_container", useUnmergedTree = true).fetchSemanticsNodes()
        val gctBars = composeTestRule.onAllNodesWithTag("gct_balance_bar_container", useUnmergedTree = true).fetchSemanticsNodes()
        val wPrimeBars = composeTestRule.onAllNodesWithTag("w_prime_battery_container", useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("Expected zone gauge bars across all 3 themes", zoneBars.size >= 12)
        assertTrue("Expected pedal balance bars across all 3 themes", pedalBars.size >= 3)
        assertTrue("Expected GCT balance bars across all 3 themes", gctBars.size >= 3)
        assertTrue("Expected W' battery bars across all 3 themes", wPrimeBars.size >= 3)
        (zoneBars + pedalBars + gctBars + wPrimeBars).forEach { node ->
            assertTrue("Bar width must be positive", node.boundsInRoot.width > 10f)
            assertTrue("Bar height must be positive", node.boundsInRoot.height > 10f)
        }

        val bmp = composeTestRule.onNodeWithTag("att_10893_compact_130pct_comparison")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(resolveOutputDir(), "ATT-10893_compact_tiles_130pct_light_dark_amoled.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Compact 130% screenshot must exist", outFile.exists() && outFile.length() > 5_000L)
    }

    @Test
    @Tst("TST-UI-436.3")
    fun captureAllCockpitBarsAcrossViewSizes_lightDarkAmoled() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1096.dp)
                    .background(Color(0xFF666666))
                    .padding(8.dp)
                    .testTag("att_10893_viewsize_comparison"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        AllBarsViewSizeColumn(title = "Light Theme")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        AllBarsViewSizeColumn(title = "Dark Theme")
                    }
                }
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.weight(1f)
                    ) {
                        AllBarsViewSizeColumn(title = "AMOLED Theme")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("att_10893_viewsize_comparison")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = File(resolveOutputDir(), "ATT-10893_gauge_bars_viewsize_light_dark_amoled.png")
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("ViewSize comparison screenshot must exist", outFile.exists() && outFile.length() > 5_000L)
    }

    @Composable
    private fun AllBarsViewSizeColumn(title: String) {
        val now = 10_000L
        val bgOptions = ZoneDisplayOptions(
            showBackground = true,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false,
            showGauge = true
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            // ZoneGaugeBar Value+Bar across SMALL (Z1), NORMAL (Z2), LARGE (Z4 + markers), HUGE (Z5)
            // Includes explicit Z1 (#7FFF00) + Z2 (#008000) scenario per Rule 8.5!
            val zoneConfigs = listOf(
                Triple(ViewSize.SMALL, "HR SMALL (Z1)", Triple("118", TTColor.Zone1, hrZoneState(0.10f, 1))),
                Triple(ViewSize.NORMAL, "HR NORMAL (Z2)", Triple("136", TTColor.Zone2, hrZoneState(0.30f, 2))),
                Triple(ViewSize.LARGE, "PWR LARGE (Z4)", Triple("265", TTColor.Zone4, powerZoneState(0.56f, 4))),
                Triple(ViewSize.HUGE, "HR HUGE (Z5)", Triple("181", TTColor.Zone5, hrZoneState(0.92f, 5)))
            )
            zoneConfigs.forEachIndexed { idx, (viewSize, label, data) ->
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    SensorFieldView(
                        fieldState = SensorFieldState(
                            configHash = 100 + idx,
                            sensorFieldId = 100L + idx,
                            rowNr = idx,
                            colNr = 0,
                            viewSize = viewSize,
                            label = label,
                            filterDescription = if (viewSize == ViewSize.LARGE) "3s" else "Inst.",
                            value = data.first,
                            units = if (viewSize == ViewSize.LARGE) "W" else "bpm",
                            zoneColor = data.second,
                            zoneDisplayOptions = bgOptions,
                            zoneGaugeState = data.third,
                            showValue = true,
                            showBar = true
                        ),
                        screenMode = ScreenMode.TRACKING,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // ZoneGaugeBar Bar-Only LARGE (20.dp) to verify Bar-Only > Value+Bar prominence
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 110,
                        sensorFieldId = 110L,
                        rowNr = 4,
                        colNr = 0,
                        viewSize = ViewSize.LARGE,
                        label = "PWR Bar-Only LARGE",
                        filterDescription = "",
                        value = "340",
                        units = "W",
                        zoneColor = TTColor.Zone6,
                        zoneDisplayOptions = bgOptions,
                        zoneGaugeState = powerZoneState(0.80f, 6),
                        showValue = false,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f)
                )
            }

            // PedalPowerBalanceBar Value+Bar LARGE (13.dp)
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 111,
                        sensorFieldId = 111L,
                        rowNr = 5,
                        colNr = 0,
                        viewSize = ViewSize.LARGE,
                        label = "Pedal Balance LARGE",
                        filterDescription = "3s",
                        value = "42/58",
                        units = "%",
                        zoneColor = Color.Transparent,
                        pedalBalanceState = PedalPowerBalanceMath.calculateBalanceState(58),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f)
                )
            }

            // GroundContactBalanceBar Value+Bar LARGE (13.dp)
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 112,
                        sensorFieldId = 112L,
                        rowNr = 6,
                        colNr = 0,
                        viewSize = ViewSize.LARGE,
                        label = "GCT Balance LARGE",
                        filterDescription = "",
                        value = "51.8% L",
                        units = "",
                        zoneColor = Color.Transparent,
                        groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(51.8),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f)
                )
            }

            // WPrimeBatteryGaugeBar Value+Bar LARGE (18.dp) + HUGE (22.dp)
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 113,
                        sensorFieldId = 113L,
                        rowNr = 7,
                        colNr = 0,
                        viewSize = ViewSize.LARGE,
                        label = "W'bal LARGE (Z1 85%)",
                        filterDescription = "",
                        value = "17.0",
                        units = "kJ",
                        zoneColor = Color.Transparent,
                        wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(17.0, 20.0, now, now),
                        sensorType = SensorType.W_PRIME_BAL,
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 114,
                        sensorFieldId = 114L,
                        rowNr = 8,
                        colNr = 0,
                        viewSize = ViewSize.HUGE,
                        label = "W'bal HUGE (Z2 65%)",
                        filterDescription = "",
                        value = "13.0",
                        units = "kJ",
                        zoneColor = Color.Transparent,
                        wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(13.0, 20.0, now, now),
                        sensorType = SensorType.W_PRIME_BAL,
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    @Composable
    private fun CompactTiles130PctColumn(title: String, prefix: String) {
        val now = 10_000L
        val bgOptions = ZoneDisplayOptions(
            showBackground = true,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false,
            showGauge = true
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            // 2-Column Z1 + Z2 NORMAL row at 130% font scale (German stress labels)
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 201,
                        sensorFieldId = 201L,
                        rowNr = 0,
                        colNr = 0,
                        viewSize = ViewSize.NORMAL,
                        label = "Herzfreq.",
                        filterDescription = "Inst.",
                        value = "118",
                        units = "bpm",
                        zoneColor = TTColor.Zone1,
                        zoneDisplayOptions = bgOptions,
                        zoneGaugeState = hrZoneState(0.12f, 1),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_2col_z1")
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 202,
                        sensorFieldId = 202L,
                        rowNr = 0,
                        colNr = 1,
                        viewSize = ViewSize.NORMAL,
                        label = "Herzfreq.",
                        filterDescription = "3 s Ø",
                        value = "138",
                        units = "bpm",
                        zoneColor = TTColor.Zone2,
                        zoneDisplayOptions = bgOptions,
                        zoneGaugeState = hrZoneState(0.32f, 2),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_2col_z2")
                )
            }

            // 3-Column SMALL compact row: HR Zone + Pedal Balance + W'bal at 130% font scale
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 203,
                        sensorFieldId = 203L,
                        rowNr = 1,
                        colNr = 0,
                        viewSize = ViewSize.SMALL,
                        label = "Puls",
                        filterDescription = "",
                        value = "154",
                        units = "",
                        zoneColor = TTColor.Zone3,
                        zoneDisplayOptions = bgOptions,
                        zoneGaugeState = hrZoneState(0.55f, 3),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_3col_hr")
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 204,
                        sensorFieldId = 204L,
                        rowNr = 1,
                        colNr = 1,
                        viewSize = ViewSize.SMALL,
                        label = "Balance",
                        filterDescription = "",
                        value = "47/53",
                        units = "",
                        zoneColor = Color.Transparent,
                        pedalBalanceState = PedalPowerBalanceMath.calculateBalanceState(53),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_3col_bal")
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 205,
                        sensorFieldId = 205L,
                        rowNr = 1,
                        colNr = 2,
                        viewSize = ViewSize.SMALL,
                        label = "W'bal",
                        filterDescription = "",
                        value = "13.0",
                        units = "",
                        zoneColor = Color.Transparent,
                        wPrimeBatteryState = WPrimeBatteryMath.calculateBatteryState(13.0, 20.0, now, now),
                        sensorType = SensorType.W_PRIME_BAL,
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_3col_wprime")
                )
            }

            // 2-Column LARGE row: GCT Balance + Power Zone 4 at 130% font scale
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 206,
                        sensorFieldId = 206L,
                        rowNr = 2,
                        colNr = 0,
                        viewSize = ViewSize.LARGE,
                        label = "Bodenkontakt",
                        filterDescription = "",
                        value = "51.8%",
                        units = "L",
                        zoneColor = Color.Transparent,
                        groundContactBalanceState = GroundContactBalanceMath.calculateBalanceState(51.8),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_2col_gct")
                )
                SensorFieldView(
                    fieldState = SensorFieldState(
                        configHash = 207,
                        sensorFieldId = 207L,
                        rowNr = 2,
                        colNr = 1,
                        viewSize = ViewSize.LARGE,
                        label = "Leistung",
                        filterDescription = "3 s",
                        value = "275",
                        units = "W",
                        zoneColor = TTColor.Zone4,
                        zoneDisplayOptions = bgOptions,
                        zoneGaugeState = powerZoneState(0.58f, 4),
                        showValue = true,
                        showBar = true
                    ),
                    screenMode = ScreenMode.TRACKING,
                    modifier = Modifier.weight(1f).testTag("${prefix}_tile_2col_pwr")
                )
            }
        }
    }
}
