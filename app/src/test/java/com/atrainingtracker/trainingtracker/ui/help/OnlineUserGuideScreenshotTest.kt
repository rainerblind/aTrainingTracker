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

package com.atrainingtracker.trainingtracker.ui.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.banalservice.ui.devices.editdevice.AttFusedAltitudeDraftConfig
import com.atrainingtracker.banalservice.ui.devices.editdevice.AttFusedDraftConfig
import com.atrainingtracker.banalservice.ui.devices.editdevice.AttFusedHardwareAvailability
import com.atrainingtracker.banalservice.ui.devices.editdevice.AttFusedUnifiedConfigContent
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.settings.ProfileXAxisDomain
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.RadarTrafficSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvAlpha1ScatterCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvScatterIntensityMode
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetails
import com.atrainingtracker.trainingtracker.ui.components.workoutdetails.WorkoutDetailsData
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraph
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.settings.zones.HrvDfaA1SettingsContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarEdgeOverlay
import com.atrainingtracker.trainingtracker.ui.tracking.radar.RadarLightQuickSwitchSheetContent
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/**
 * Generates and validates authentic 1080x2400 English (`docs/guide/img/`) and German
 * (`docs/guide/img/de/`) Jetpack Compose screenshots for the Online User Guide
 * (`ATT-8976`, `ATT-10555`, `REQ-PRO-033`).
 *
 * Uses [GoldenScreenshotOutput] so routine unit tests write only to untracked build outputs;
 * pass `-DupdateGoldenScreenshots=true` to regenerate tracked `docs/guide/img/` PNGs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnlineUserGuideScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun captureWorkoutDetailOverview_en() {
        renderRoot { WorkoutDetailOverviewShowcase(isGerman = false) }
        captureAndVerify("docs/guide/img/08_workout_detail.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-420dpi")
    fun captureWorkoutDetailOverview_de() {
        renderRoot { WorkoutDetailOverviewShowcase(isGerman = true) }
        captureAndVerify("docs/guide/img/de/08_workout_detail.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun captureRadarOverlayAndLightSheet_en() {
        renderRoot { RadarShowcase() }
        captureAndVerify("docs/guide/img/02_radar_light_sheet.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-420dpi")
    fun captureRadarOverlayAndLightSheet_de() {
        renderRoot { RadarShowcase() }
        captureAndVerify("docs/guide/img/de/02_radar_light_sheet.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun captureAttFusedUnifiedConfig_en() {
        renderRoot { AttFusedConfigShowcase() }
        captureAndVerify("docs/guide/img/02_att_fused_config.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-420dpi")
    fun captureAttFusedUnifiedConfig_de() {
        renderRoot { AttFusedConfigShowcase() }
        captureAndVerify("docs/guide/img/de/02_att_fused_config.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun captureHrvDfaA1ZonesTab_en() {
        renderRoot { HrvZonesShowcase(isGerman = false) }
        captureAndVerify("docs/guide/img/07_hrv_dfa_a1.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-420dpi")
    fun captureHrvDfaA1ZonesTab_de() {
        renderRoot { HrvZonesShowcase(isGerman = true) }
        captureAndVerify("docs/guide/img/de/07_hrv_dfa_a1.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "en-rUS-w412dp-h915dp-420dpi")
    fun captureAftermathHrvDfaA1_en() {
        renderRoot { AftermathHrvShowcase(isGerman = false) }
        captureAndVerify("docs/guide/img/08_hrv_dfa_aftermath.png")
    }

    @Test
    @Tst("TST-UI-2828.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-420dpi")
    fun captureAftermathHrvDfaA1_de() {
        renderRoot { AftermathHrvShowcase(isGerman = true) }
        captureAndVerify("docs/guide/img/de/08_hrv_dfa_aftermath.png")
    }

    private fun renderRoot(content: @Composable () -> Unit) {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TAG_ROOT)
                ) {
                    content()
                }
            }
        }
    }

    private fun captureAndVerify(trackedRelativePath: String) {
        val bmp = composeTestRule.onNodeWithTag(TAG_ROOT)
            .captureToImage()
            .asAndroidBitmap()

        assertTrue("Screenshot width must be >= $MIN_WIDTH px (got ${bmp.width})", bmp.width >= MIN_WIDTH)
        assertTrue("Screenshot height must be >= $MIN_HEIGHT px (got ${bmp.height})", bmp.height >= MIN_HEIGHT)

        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = trackedRelativePath
        )
        assertTrue("Screenshot file must exist: ${outFile.path}", outFile.exists())
        assertTrue("Screenshot must exceed $MIN_PNG_BYTES bytes: ${outFile.length()}", outFile.length() > MIN_PNG_BYTES)
        assertTrue("Screenshot must be under 1 MB: ${outFile.length()}", outFile.length() < MAX_PNG_BYTES)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun WorkoutDetailOverviewShowcase(isGerman: Boolean) {
        val headerData = WorkoutHeaderData(
            workoutName = if (isGerman) "Schönbuch Runde #29" else "Schoenbuch Loop #29",
            formattedDate = if (isGerman) "13.12.2026" else "Dec 13, 2026",
            formattedTime = "08:15",
            startTimeS = 1_797_146_100L,
            bSportType = BSportType.BIKE,
            sportName = if (isGerman) "Radeln" else "Road Cycling",
            equipmentName = "Canyon Endurace",
            commute = false,
            trainer = false,
            uploadToStrava = 0,
            clusterId = 1L,
            clusterName = if (isGerman) "Schönbuch-Runde" else "Schoenbuch Loop",
            finished = true,
            startLocationName = if (isGerman) "Zu Hause, Schönaich" else "Home, Schoenaich"
        )
        val detailsData = WorkoutDetailsData(
            totalDistance = 48_600.0,
            activeTimeSec = 5_538L,
            totalTimeSec = 5_800L,
            avgSpeedMps = 8.78,
            ascentMeters = 640L,
            descentMeters = 640L,
            bSportType = BSportType.BIKE,
            maxDisplacement = 18_400.0,
            minWPrimeBalKj = 12.4,
            minWPrimeBalPct = 62.0,
            efficiencyFactor = 1.56,
            aerobicDecouplingPct = 2.8,
            isPowerBasedEfficiency = true,
            normalizedPowerWatts = 238.0,
            intensityFactor = 0.85,
            tss = 112.0,
            workKj = 1_240.0,
            avgPowerToWeight = 3.12,
            maxPowerToWeight = 8.40,
            variabilityIndex = 1.07
        )
        val radarSummary = RadarTrafficSummary(
            totalVehicles = 42,
            vehiclesPerKm = 0.9,
            vehiclesPerHour = 27.3,
            maxApproachSpeedMps = 15.0,
            maxVehicleSpeedMps = 24.4,
            highThreatPassCount = 2,
            closePassCount = 1,
            minPassingDistanceM = 1.4,
            heavyVehicleCount = 3
        )
        val tabs = if (isGerman) {
            listOf("Übersicht", "Karte & Diagramme", "Zonen")
        } else {
            listOf("Overview", "Map & Graphs", "Zones")
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(modifier = Modifier.height(12.dp))
            WorkoutHeader(
                data = headerData,
                onExport = {},
                onSaveAsRoute = {},
                onDeleteRequest = {},
                menuEnabled = false,
                onClusterClick = {},
                onOpenTabsConfig = {},
                onChangeCluster = {},
                onEditWorkout = {},
                onShareWorkout = {}
            )
            PrimaryScrollableTabRow(selectedTabIndex = 0, edgePadding = 8.dp) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = idx == 0,
                        onClick = {},
                        text = { Text(text = label, maxLines = 1, softWrap = false) }
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    WorkoutDetails(
                        data = detailsData,
                        enableCogganPowerMetrics = true,
                        showCogganPowerInWorkoutSummary = true,
                        enableAerobicEfficiencyModel = false,
                        showAerobicEfficiencyInWorkoutSummary = false,
                        enableCriticalPowerModel = false,
                        showCriticalPowerInWorkoutSummary = false
                    )
                }
                RadarTrafficSummaryCard(summary = radarSummary)
            }
        }
    }

    @Composable
    private fun RadarShowcase() {
        val radarState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 64f,
                    approachSpeedMps = 16.4f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    vehicleSizeCategory = VehicleSizeCategory.CAR,
                    laneState = LaneState.PASSING_LANE,
                    lateralOffsetMeters = -1.9f
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 126f,
                    approachSpeedMps = 12.2f,
                    threatLevel = ThreatLevel.APPROACHING,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS,
                    laneState = LaneState.IN_RIDER_LANE,
                    lateralOffsetMeters = -0.3f
                )
            ),
            lastUpdateRealtimeMs = 1_000L,
            lightMode = RadarLightMode.DAY_FLASH,
            isLightControlSupported = true,
            source = RadarSource.BLE,
            isAutoMode = true
        )

        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                RadarEdgeOverlay(
                    radarState = radarState,
                    edgeSide = RadarEdgeSide.RIGHT,
                    overlayMode = RadarOverlayMode.SMART_OVERLAY,
                    trafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
                    modifier = Modifier.fillMaxSize()
                )
            }
            HorizontalDivider()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(top = 12.dp, bottom = 12.dp)) {
                    Text(
                        text = stringResource(R.string.radar_light_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    RadarLightQuickSwitchSheetContent(
                        currentMode = RadarLightMode.DAY_FLASH,
                        availableModes = listOf(
                            RadarLightMode.OFF,
                            RadarLightMode.SOLID,
                            RadarLightMode.PELOTON,
                            RadarLightMode.DAY_FLASH,
                            RadarLightMode.NIGHT_FLASH
                        ),
                        isStvzo = false,
                        isAutoMode = true,
                        isLightControlSupported = true,
                        snoozeState = RadarAudioSnoozeState.INACTIVE,
                        onModeSelected = {},
                        onAutoSelected = {},
                        onSnoozeSelected = {},
                        onResumeAudio = {},
                        onDismiss = {}
                    )
                }
            }
        }
    }

    @Composable
    private fun AttFusedConfigShowcase() {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = "ATT-Fused",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = stringResource(R.string.device_att_fused_capabilities_both),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            AttFusedUnifiedConfigContent(
                positionDraft = AttFusedDraftConfig(
                    positionFusionEnabled = true,
                    gnssEnabled = true,
                    wheelEnabled = true,
                    gyroEnabled = true,
                    autoCalibEnabled = true
                ),
                altitudeDraft = AttFusedAltitudeDraftConfig(
                    altitudeFusionEnabled = true,
                    barometerEnabled = true,
                    demEnabled = true,
                    gpsEnabled = true,
                    speedEnabled = true
                ),
                availability = AttFusedHardwareAvailability(
                    gnssAvailable = true,
                    wheelAvailable = true,
                    gyroAvailable = true,
                    autoCalibAvailable = true,
                    baroAvailable = true,
                    demAvailable = true,
                    gpsAvailable = true,
                    speedAvailable = true
                ),
                onPositionDraftChanged = {},
                onAltitudeDraftChanged = {},
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun HrvZonesShowcase(isGerman: Boolean) {
        val tabLabels = if (isGerman) {
            listOf("HF (Laufen)", "HF (Radeln)", "Leistung", stringResource(R.string.tab_hrv_dfa_a1))
        } else {
            listOf("HR (Run)", "HR (Bike)", "Power", stringResource(R.string.tab_hrv_dfa_a1))
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.title_edit_zones),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            PrimaryScrollableTabRow(selectedTabIndex = 3, edgePadding = 8.dp) {
                tabLabels.forEachIndexed { idx, title ->
                    Tab(
                        selected = idx == 3,
                        onClick = {},
                        text = { Text(text = title, maxLines = 1) }
                    )
                }
            }
            HrvDfaA1SettingsContent(
                onOpenHrvTest = {},
                modifier = Modifier.weight(1f)
            )
        }
    }

    @Composable
    private fun AftermathHrvShowcase(isGerman: Boolean) {
        val hrvPath = buildHrvSamplePath()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isGerman) "HRV & DFA α1 Auswertung" else "HRV & DFA α1 Analysis",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            ElevatedCard(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.hrv_dfa_a1),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    TelemetryMetricGraph(
                        pathPoints = hrvPath,
                        metricType = TelemetryMetricType.HRV_DFA_A1,
                        currentDistance = null,
                        onDistanceSelected = {},
                        xAxisDomain = ProfileXAxisDomain.TIME,
                        bSportType = BSportType.BIKE,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                    )
                }
            }
            HrvAlpha1ScatterCard(
                points = hrvPath,
                isSmoothedStream = false,
                selectedMode = HrvScatterIntensityMode.HEART_RATE
            )
        }
    }

    private fun buildHrvSamplePath(): List<PathPoint> {
        return List(HRV_SAMPLE_COUNT) { idx ->
            val fraction = idx / (HRV_SAMPLE_COUNT - 1).toDouble()
            val timeSec = idx * 30L
            val distance = idx * 240.0
            val hr = (118 + fraction * 58 + 3.0 * sin(idx * 0.4)).toInt()
            val power = (140 + fraction * 175 + 10.0 * sin(idx * 0.35)).toInt()
            val dfa = (1.08 - fraction * 0.68 + 0.04 * sin(idx * 0.55)).coerceIn(0.32, 1.25)
            PathPoint(
                distance = distance,
                latLng = LatLng(48.660 + idx * 0.0005, 9.065 + idx * 0.0006),
                altitude = 435.0 + idx * 1.4,
                timeSec = timeSec,
                hr = hr,
                power = power,
                speedMps = 8.2 + fraction * 1.6,
                hrvDfaA1 = dfa,
                hrvRmssd = (52.0 - fraction * 36.0).coerceAtLeast(10.0),
                hrvArtifactRate = 0.8
            )
        }
    }

    companion object {
        private const val TAG_ROOT = "online_user_guide_screenshot_root"
        private const val MIN_WIDTH = 1000
        private const val MIN_HEIGHT = 2000
        private const val MIN_PNG_BYTES = 25_000L
        private const val MAX_PNG_BYTES = 1_000_000L
        private const val HRV_SAMPLE_COUNT = 72
    }
}
