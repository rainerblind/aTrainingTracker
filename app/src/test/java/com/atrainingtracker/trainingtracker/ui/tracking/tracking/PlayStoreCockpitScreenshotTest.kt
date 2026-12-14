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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.RadarClearMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeState
import com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarEdgeOverlay
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.BikeBellButton
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.RadarLightButton
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/**
 * Generates and validates authentic 1080x2400 active-workout Jetpack Compose Play Store cockpit
 * screenshots in German (`de`) and English (`en`) (ATT-8977, REQ-STP-004, TST-STP-004).
 *
 * Uses [GoldenScreenshotOutput] so routine unit test runs write only to untracked build outputs;
 * pass `-DupdateGoldenScreenshots=true` to regenerate tracked `docs/store_presence/screenshots/` PNGs.
 */
// Linked test specs: TST-STP-004
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class PlayStoreCockpitScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var previousTrackingMode: TrackingMode

    @Before
    fun setUp() {
        previousTrackingMode = TrainingApplication.getTrackingMode()
        TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
    }

    @After
    fun tearDown() {
        TrainingApplication.setTrackingModeForTesting(previousTrackingMode)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h800dp-xxhdpi")
    fun captureActiveCockpit_de() {
        captureCockpit(
            isGerman = true,
            trackedRelativePath = "docs/store_presence/screenshots/de/01_cockpit_tracking.png"
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "en-rUS-w360dp-h800dp-xxhdpi")
    fun captureActiveCockpit_en() {
        captureCockpit(
            isGerman = false,
            trackedRelativePath = "docs/store_presence/screenshots/en/01_cockpit_tracking.png"
        )
    }

    private fun captureCockpit(isGerman: Boolean, trackedRelativePath: String) {
        val fixture = buildCockpitTelemetryFixture()
        assertZoneGaugeConsistency(fixture)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                val fields = buildCockpitFields(isGerman = isGerman, fixture = fixture)
                PlayStoreCockpitContent(
                    fields = fields,
                    radarState = fixture.radarState
                )
            }
        }

        val bmp = composeTestRule.onNodeWithTag("play_store_cockpit_root")
            .captureToImage()
            .asAndroidBitmap()

        assertEquals("Cockpit screenshot width must be 1080 px", 1080, bmp.width)
        assertEquals("Cockpit screenshot height must be 2400 px", 2400, bmp.height)

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = trackedRelativePath
        )
        assertTrue("Screenshot file must exist: ${outFile.path}", outFile.exists())
        assertTrue("Screenshot file must exceed 50 KB: ${outFile.length()}", outFile.length() > 50_000L)
    }

    private fun buildCockpitTelemetryFixture(): CockpitTelemetryFixture {
        val hrSparkline = buildBlendedSparkline(
            targetEndValue = HR_BPM_VALUE.toFloat(),
            minClamp = 122f,
            maxClamp = 165f
        ) { idx ->
            139f + 16f * sin(idx * 0.14f) + 5f * sin(idx * 0.37f) + idx * 0.08f
        }
        val powerSparkline = buildBlendedSparkline(
            targetEndValue = POWER_WATTS_VALUE.toFloat(),
            minClamp = 135f,
            maxClamp = 365f
        ) { idx ->
            220f + 54f * sin(idx * 0.17f) + 26f * sin(idx * 0.42f) + if (idx in 38..48) 52f else 0f
        }
        val speedSparkline = buildBlendedSparkline(
            targetEndValue = SPEED_KMH_VALUE,
            minClamp = 24.0f,
            maxClamp = 38.5f
        ) { idx ->
            30.5f + 3.2f * sin(idx * 0.15f) + 1.4f * sin(idx * 0.35f)
        }

        val hrThresholds = SparklineZoneThresholds(
            cutoffs = HR_CUTOFFS.map { it.toFloat() },
            zoneColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
            useThemeStrokeContrast = true
        )
        val powerThresholds = SparklineZoneThresholds(
            cutoffs = POWER_CUTOFFS.map { it.toFloat() },
            zoneColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
            useThemeStrokeContrast = true
        )
        val hrGauge = ZoneGaugeMath.calculateZoneGaugeState(
            value = HR_BPM_VALUE,
            zoneType = SettingsDataStore.ZoneType.HR_BIKE,
            cutoffs = HR_CUTOFFS
        )
        val powerGauge = ZoneGaugeMath.calculateZoneGaugeState(
            value = POWER_WATTS_VALUE,
            zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
            cutoffs = POWER_CUTOFFS
        )

        return CockpitTelemetryFixture(
            hrSparkline = hrSparkline,
            powerSparkline = powerSparkline,
            speedSparkline = speedSparkline,
            hrThresholds = hrThresholds,
            powerThresholds = powerThresholds,
            hrGauge = hrGauge,
            powerGauge = powerGauge,
            radarState = buildRadarState()
        )
    }

    private fun buildBlendedSparkline(
        targetEndValue: Float,
        minClamp: Float,
        maxClamp: Float,
        rawFormula: (Int) -> Float
    ): List<Float> {
        val raw = List(SPARKLINE_SAMPLE_COUNT) { idx -> rawFormula(idx) }
        val offset = targetEndValue - raw.last()
        val lastIndex = (SPARKLINE_SAMPLE_COUNT - 1).toFloat()
        return raw.mapIndexed { idx, sample ->
            val blend = idx / lastIndex
            (sample + offset * blend).coerceIn(minClamp, maxClamp)
        }
    }

    private fun buildRadarState(): RadarState = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.APPROACHING,
        targets = listOf(
            RadarTarget(
                targetId = 1,
                rangeMeters = 42f,
                approachSpeedMps = 11.5f,
                threatLevel = ThreatLevel.APPROACHING,
                vehicleSizeCategory = VehicleSizeCategory.CAR,
                laneState = LaneState.PASSING_LANE
            ),
            RadarTarget(
                targetId = 2,
                rangeMeters = 126f,
                approachSpeedMps = 13.0f,
                threatLevel = ThreatLevel.APPROACHING,
                vehicleSizeCategory = VehicleSizeCategory.CAR,
                laneState = LaneState.IN_RIDER_LANE
            )
        ),
        lastUpdateRealtimeMs = 1000L,
        lightMode = RadarLightMode.DAY_FLASH,
        isLightControlSupported = true,
        source = RadarSource.BLE,
        isAutoMode = true
    )

    private fun assertZoneGaugeConsistency(fixture: CockpitTelemetryFixture) {
        assertSingleGaugeMatchesValueAndSparkline(
            label = "HR",
            value = HR_BPM_VALUE,
            cutoffs = HR_CUTOFFS,
            isPower = false,
            gauge = fixture.hrGauge,
            sparklineTail = fixture.hrSparkline.last()
        )
        assertSingleGaugeMatchesValueAndSparkline(
            label = "Power",
            value = POWER_WATTS_VALUE,
            cutoffs = POWER_CUTOFFS,
            isPower = true,
            gauge = fixture.powerGauge,
            sparklineTail = fixture.powerSparkline.last()
        )
    }

    private fun assertSingleGaugeMatchesValueAndSparkline(
        label: String,
        value: Double,
        cutoffs: List<Int>,
        isPower: Boolean,
        gauge: ZoneGaugeState,
        sparklineTail: Float
    ) {
        val expectedZone = ZoneGaugeMath.calculateActiveZoneIndex(value, cutoffs, isPower)
        val tailZone = ZoneGaugeMath.calculateActiveZoneIndex(sparklineTail.toDouble(), cutoffs, isPower)
        assertEquals("$label activeZoneIndex must match displayed value $value", expectedZone, gauge.activeZoneIndex)
        assertEquals("$label sparkline tail ($sparklineTail) must match active zone", expectedZone, tailZone)

        val zoneIndex = requireNotNull(gauge.activeZoneIndex) { "$label activeZoneIndex must not be null" }
        val needle = requireNotNull(gauge.needleFraction) { "$label needleFraction must not be null" }
        val segStart = gauge.segmentWeights.take(zoneIndex - 1).sum()
        val segEnd = segStart + gauge.segmentWeights[zoneIndex - 1]
        assertTrue(
            "$label needle ($needle) must lie inside Z$zoneIndex segment [$segStart, $segEnd]",
            needle in segStart..segEnd
        )
        assertNotNull("$label gauge must define segment weights", gauge.segmentWeights.getOrNull(zoneIndex - 1))
    }

    @Composable
    private fun buildCockpitFields(
        isGerman: Boolean,
        fixture: CockpitTelemetryFixture
    ): List<SensorFieldState> = buildTopAndMidRowFields(isGerman, fixture) + buildHeroZoneFields(fixture)

    @Composable
    private fun buildTopAndMidRowFields(
        isGerman: Boolean,
        fixture: CockpitTelemetryFixture
    ): List<SensorFieldState> = listOf(
        SensorFieldState(
            configHash = 1,
            sensorFieldId = 1,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.XSMALL,
            label = stringResource(R.string.time_active_short),
            filterDescription = "",
            value = "0:46:18",
            units = "",
            zoneColor = Color.Transparent,
            sensorType = SensorType.TIME_ACTIVE
        ),
        SensorFieldState(
            configHash = 2,
            sensorFieldId = 2,
            rowNr = 0,
            colNr = 1,
            viewSize = ViewSize.XSMALL,
            label = stringResource(R.string.distance_short),
            filterDescription = "",
            value = if (isGerman) "24,82" else "24.82",
            units = "km",
            zoneColor = Color.Transparent,
            sensorType = SensorType.DISTANCE_m
        ),
        SensorFieldState(
            configHash = 3,
            sensorFieldId = 3,
            rowNr = 0,
            colNr = 2,
            viewSize = ViewSize.XSMALL,
            label = stringResource(R.string.time_of_day_short),
            filterDescription = "",
            value = "10:42",
            units = "",
            zoneColor = Color.Transparent,
            sensorType = SensorType.TIME_OF_DAY
        ),
        SensorFieldState(
            configHash = 4,
            sensorFieldId = 4,
            rowNr = 1,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = stringResource(R.string.speed_short),
            filterDescription = "",
            value = if (isGerman) "32,4" else "32.4",
            units = "km/h",
            zoneColor = Color.Transparent,
            sensorType = SensorType.SPEED_mps,
            showGraph = true,
            sparklineSamples = fixture.speedSparkline,
            sparklineSpanSeconds = 300
        ),
        SensorFieldState(
            configHash = 5,
            sensorFieldId = 5,
            rowNr = 1,
            colNr = 1,
            viewSize = ViewSize.NORMAL,
            label = stringResource(R.string.cadence_short),
            filterDescription = "",
            value = "91",
            units = "/min",
            zoneColor = Color.Transparent,
            sensorType = SensorType.CADENCE
        )
    )

    @Composable
    private fun buildHeroZoneFields(fixture: CockpitTelemetryFixture): List<SensorFieldState> {
        val gaugeDisplay = ZoneDisplayOptions(
            showBackground = false,
            showLeftBar = false,
            showRightBar = false,
            showTextColor = false,
            showGauge = true
        )
        return listOf(
            SensorFieldState(
                configHash = 6,
                sensorFieldId = 6,
                rowNr = 2,
                colNr = 0,
                viewSize = ViewSize.NORMAL,
                label = stringResource(R.string.heart_rate_short),
                filterDescription = "",
                value = HR_BPM_VALUE.toInt().toString(),
                units = "bpm",
                zoneColor = TTColor.Zone4,
                zoneDisplayOptions = gaugeDisplay,
                zoneGaugeState = fixture.hrGauge,
                sensorType = SensorType.HR,
                showBar = true,
                showGraph = true,
                sparklineSamples = fixture.hrSparkline,
                sparklineSpanSeconds = 300,
                graphColor = "DYNAMIC_ZONE",
                sparklineZoneThresholds = fixture.hrThresholds
            ),
            SensorFieldState(
                configHash = 7,
                sensorFieldId = 7,
                rowNr = 3,
                colNr = 0,
                viewSize = ViewSize.NORMAL,
                label = stringResource(R.string.power_short),
                filterDescription = "3s",
                value = POWER_WATTS_VALUE.toInt().toString(),
                units = "W",
                zoneColor = TTColor.Zone4,
                zoneDisplayOptions = gaugeDisplay,
                zoneGaugeState = fixture.powerGauge,
                sensorType = SensorType.POWER,
                showBar = true,
                showGraph = true,
                sparklineSamples = fixture.powerSparkline,
                sparklineSpanSeconds = 300,
                graphColor = "DYNAMIC_ZONE",
                sparklineZoneThresholds = fixture.powerThresholds
            )
        )
    }

    @Composable
    private fun PlayStoreCockpitContent(
        fields: List<SensorFieldState>,
        radarState: RadarState
    ) {
        val mockActions = object : GridActions {
            override fun onEditField(fieldState: SensorFieldState) {}
            override fun onDeleteField(fieldState: SensorFieldState) {}
            override fun onAddRow(beforeRow: Int) {}
            override fun onAddCol(atRow: Int, beforeCol: Int) {}
        }

        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .size(width = 360.dp, height = 800.dp)
                .testTag("play_store_cockpit_root")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                CockpitTopBarAndTabs()
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE)
                    ) {
                        SensorGridScreen(
                            state = TrackingScreenState(
                                fields = fields,
                                showBikeBell = true,
                                showRadarLight = true,
                                showLapButton = false
                            ),
                            screenMode = ScreenMode.TRACKING,
                            gridActions = mockActions,
                            currentLocationFlow = MutableStateFlow(LatLng(48.6618, 9.0672)),
                            liveSegments = MutableStateFlow(emptyList()),
                            activityType = ActivityType.BIKE_POWER
                        )
                    }

                    RadarEdgeOverlay(
                        radarState = radarState,
                        edgeSide = RadarEdgeSide.RIGHT,
                        clearMode = RadarClearMode.SLIM_RAIL,
                        overlayMode = RadarOverlayMode.COMPACT_STRIP,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                    )

                    CockpitBottomActionRow(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp)
                    )
                }
            }
        }
    }

    @Composable
    private fun CockpitBottomActionRow(modifier: Modifier = Modifier) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadarLightButton(
                trackingMode = TrackingMode.TRACKING,
                lightMode = RadarLightMode.DAY_FLASH,
                isAutoMode = true,
                isLightControlAvailable = true,
                onShortTap = {}
            )
            BikeBellButton(
                trackingMode = TrackingMode.TRACKING,
                onSingleRing = {}
            )
        }
    }

    @Composable
    private fun CockpitTopBarAndTabs() {
        CockpitStatusTopBar()
        CockpitTabRow()
    }

    @Composable
    private fun CockpitStatusTopBar() {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        STATUS_BAR_ICONS.forEach { resId ->
                            Icon(
                                painter = painterResource(resId),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CockpitTabRow() {
        val tabs = listOf(
            stringResource(R.string.Tracking),
            stringResource(R.string.text_default).replaceFirstChar { it.uppercase() },
            stringResource(R.string.tab_power),
            stringResource(R.string.tab_map)
        )

        PrimaryScrollableTabRow(
            selectedTabIndex = 1,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            edgePadding = 4.dp,
            minTabWidth = 56.dp,
            divider = {}
        ) {
            tabs.forEachIndexed { index, title ->
                val selected = index == 1
                Tab(
                    selected = selected,
                    onClick = {},
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        softWrap = false,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                    )
                }
            }
        }
    }

    private data class CockpitTelemetryFixture(
        val hrSparkline: List<Float>,
        val powerSparkline: List<Float>,
        val speedSparkline: List<Float>,
        val hrThresholds: SparklineZoneThresholds,
        val powerThresholds: SparklineZoneThresholds,
        val hrGauge: ZoneGaugeState,
        val powerGauge: ZoneGaugeState,
        val radarState: RadarState
    )

    companion object {
        private const val SPARKLINE_SAMPLE_COUNT = 60
        private const val HR_BPM_VALUE = 154.0
        private const val POWER_WATTS_VALUE = 245.0
        private const val SPEED_KMH_VALUE = 32.4f
        private val HR_CUTOFFS = listOf(115, 134, 150, 166)
        private val POWER_CUTOFFS = listOf(140, 190, 228, 265, 305, 380)
        private val STATUS_BAR_ICONS = listOf(
            R.drawable.ic_time_active,
            R.drawable.ic_location,
            R.drawable.ic_altitude,
            R.drawable.ic_distance,
            R.drawable.ic_speed,
            R.drawable.ic_cadence,
            R.drawable.ic_heart_rate,
            R.drawable.ic_power,
            R.drawable.ic_radar
        )
    }
}
