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

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.repositories.DeviceTelemetry
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.DominantSide
import com.atrainingtracker.trainingtracker.ui.tracking.PedalBalanceState
import com.atrainingtracker.trainingtracker.ui.tracking.PedalBalanceTier
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryState
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeWarningLevel
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeState
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.LocationCalibrationStatus
import com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs.TrackingSensorStatusBar
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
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
 * Behavioral Robolectric Compose UI verification suite for `ATT-10681`
 * (`REQ-UI-2800.11`–`REQ-UI-2800.14`, `TST-UI-2800.5`):
 * - Proves per-tile `StateFlow` isolation (`0` extra recompositions on unchanged sibling tiles and
 *   outer `SensorGridScreen` chrome across 10 consecutive 1-Hz clock ticks).
 * - Proves `@Immutable` sibling skipping even for direct `SensorGridScreen(state = ...)` callers.
 * - Proves `TrackingFieldStateStore.reconcileFields` preserves exact object identity (`===`).
 * - Proves `TrackingSensorStatusBar` records `0` recompositions on 1-Hz `allTelemetry` &
 *   `currentAltitude` ticks while closed and subscribes live when tapped.
 * - Proves `TrackingMapContainer` defers heavy map host mounting until pager settles (`isMapReady`).
 * - Captures Rule 8.5 Light, AMOLED Dark, and German stress-locale visual evidence PNGs.
 */
// Linked test specs: TST-UI-2800, TST-UI-2800.5
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class SensorGridRecompositionComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val noOpGridActions = object : GridActions {
        override fun onEditField(fieldState: SensorFieldState) {}
        override fun onDeleteField(fieldState: SensorFieldState) {}
        override fun onAddRow(beforeRow: Int) {}
        override fun onAddCol(atRow: Int, beforeCol: Int) {}
    }

    private fun buildCockpitFields(
        clockValue: String = "14:23:00",
        isGerman: Boolean = false
    ): List<SensorFieldState> {
        val hrCutoffs = listOf(132, 145, 158, 171)
        val pwrCutoffs = listOf(149, 203, 243, 284, 324, 405)
        return listOf(
            SensorFieldState(
                configHash = 1,
                sensorFieldId = 101L,
                rowNr = 1,
                colNr = 1,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Aktivzeit" else "Active Time",
                filterDescription = "",
                value = "01:12:45",
                units = "",
                zoneColor = Color.Transparent,
                sensorType = SensorType.TIME_ACTIVE
            ),
            SensorFieldState(
                configHash = 2,
                sensorFieldId = 102L,
                rowNr = 1,
                colNr = 2,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Distanz" else "Distance",
                filterDescription = "",
                value = "34.8",
                units = "km",
                zoneColor = Color.Transparent,
                sensorType = SensorType.DISTANCE_m
            ),
            SensorFieldState(
                configHash = 3,
                sensorFieldId = 103L,
                rowNr = 1,
                colNr = 3,
                viewSize = ViewSize.XSMALL,
                label = if (isGerman) "Uhrzeit" else "Clock",
                filterDescription = "",
                value = clockValue,
                units = "",
                zoneColor = Color.Transparent,
                sensorType = SensorType.TIME_OF_DAY
            ),
            SensorFieldState(
                configHash = 4,
                sensorFieldId = 104L,
                rowNr = 2,
                colNr = 1,
                viewSize = ViewSize.LARGE,
                label = if (isGerman) "Herzfrequenz" else "Heart Rate",
                filterDescription = "3s Ø",
                value = "154",
                units = "bpm",
                zoneColor = TTColor.Zone3,
                zoneDisplayOptions = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = false, showGauge = true),
                zoneGaugeState = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.HR_SEGMENT_COLORS,
                    needleFraction = 0.56f,
                    activeZoneIndex = 3,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(hrCutoffs, isPower = false)
                ),
                sensorType = SensorType.HR,
                showBar = true,
                showGraph = true,
                sparklineSamples = listOf(144f, 148f, 150f, 152f, 154f, 153f, 154f),
                sparklineSpanSeconds = 300,
                graphColor = "DYNAMIC_ZONE",
                sparklineZoneThresholds = SparklineZoneThresholds(
                    cutoffs = listOf(132f, 145f, 158f, 171f),
                    zoneColors = ZoneGaugeMath.HR_SEGMENT_COLORS
                )
            ),
            SensorFieldState(
                configHash = 5,
                sensorFieldId = 105L,
                rowNr = 2,
                colNr = 2,
                viewSize = ViewSize.LARGE,
                label = if (isGerman) "Leistung" else "Power",
                filterDescription = "3s Ø",
                value = "265",
                units = "W",
                zoneColor = TTColor.Zone4,
                zoneDisplayOptions = ZoneDisplayOptions(showBackground = true, showLeftBar = true, showRightBar = false, showGauge = true),
                zoneGaugeState = ZoneGaugeState(
                    segmentColors = ZoneGaugeMath.POWER_SEGMENT_COLORS,
                    needleFraction = 0.62f,
                    activeZoneIndex = 4,
                    segmentWeights = ZoneGaugeMath.calculateSegmentWeights(pwrCutoffs, isPower = true)
                ),
                sensorType = SensorType.POWER,
                showBar = true,
                showGraph = true,
                sparklineSamples = listOf(220f, 238f, 250f, 260f, 265f, 258f, 265f),
                sparklineSpanSeconds = 300,
                graphColor = "DYNAMIC_ZONE",
                sparklineZoneThresholds = SparklineZoneThresholds(
                    cutoffs = listOf(149f, 203f, 243f, 284f, 324f, 405f),
                    zoneColors = ZoneGaugeMath.POWER_SEGMENT_COLORS
                )
            ),
            SensorFieldState(
                configHash = 6,
                sensorFieldId = 106L,
                rowNr = 3,
                colNr = 1,
                viewSize = ViewSize.NORMAL,
                label = "W'bal",
                filterDescription = "",
                value = "14.2",
                units = "kJ",
                zoneColor = TTColor.Zone2,
                wPrimeBatteryState = WPrimeBatteryState(
                    remainingKj = 14.2,
                    totalKj = 20.0,
                    percentage = 71,
                    batteryFraction = 0.71f,
                    warningLevel = WPrimeWarningLevel.NORMAL,
                    batteryColor = TTColor.Zone2,
                    isWarning = false,
                    isStale = false,
                    timestampMs = 1_000L
                ),
                sensorType = SensorType.W_PRIME_BAL,
                showBar = true
            ),
            SensorFieldState(
                configHash = 7,
                sensorFieldId = 107L,
                rowNr = 3,
                colNr = 2,
                viewSize = ViewSize.NORMAL,
                label = if (isGerman) "Pedalbalance" else "Pedal Balance",
                filterDescription = "",
                value = "49/51",
                units = "%",
                zoneColor = Color.Transparent,
                pedalBalanceState = PedalBalanceState(
                    leftPercent = 49,
                    rightPercent = 51,
                    deviationPercent = 1,
                    dominantSide = DominantSide.RIGHT,
                    tier = PedalBalanceTier.OPTIMAL,
                    tierColor = TTColor.Zone2,
                    indicatorFraction = 0.55f,
                    isStale = false
                ),
                sensorType = SensorType.PEDAL_POWER_BALANCE,
                showBar = true
            )
        )
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testSensorGridScreen_perTileFlow_singleClockTickSkipsSiblingTilesAndOuterChrome() {
        val store = TrackingFieldStateStore()
        val initialFields = buildCockpitFields(clockValue = "14:23:00")
        val baseScreenState = TrackingScreenState(
            showMap = false,
            showElevationProfile = false,
            showLiveSegments = false,
            showLiveClimbs = false,
            showNavigationHints = false,
            fields = initialFields
        )
        store.publish(baseScreenState)

        val tileCounts = mutableMapOf<Long, Int>()
        var outerChromeRecompositions = 0
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())

        composeRule.setContent {
            ATrainingTrackerTheme {
                val chromeState by store.chromeState.collectAsState()
                SideEffect { outerChromeRecompositions++ }
                val hostContext = SensorGridHostContext(
                    fieldStateFlowProvider = store::observeField,
                    trackingModeOverride = TrackingMode.TRACKING,
                    isAutoPausedOverride = false,
                    tuningConfigOverride = TuningConfig(),
                    onTileRecomposed = { id -> tileCounts[id] = (tileCounts[id] ?: 0) + 1 }
                )
                CompositionLocalProvider(LocalSensorGridHostContext provides hostContext) {
                    SensorGridScreen(
                        state = chromeState,
                        screenMode = ScreenMode.TRACKING,
                        gridActions = noOpGridActions,
                        currentLocationFlow = locationFlow,
                        liveSegments = segmentsFlow
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("14:23:00").assertIsDisplayed()
        composeRule.onNodeWithText("154").assertIsDisplayed()
        composeRule.onNodeWithText("265").assertIsDisplayed()

        val baselineOuter = outerChromeRecompositions
        val baselineByTile = tileCounts.toMap()

        // Emit 10 consecutive 1-Hz clock ticks (only TIME_OF_DAY id=103 changes)
        var currentFields = initialFields
        for (sec in 1..10) {
            val nextClock = "14:23:${sec.toString().padStart(2, '0')}"
            val candidateFields = currentFields.map { field ->
                if (field.sensorFieldId == 103L) field.copy(value = nextClock) else field.copy()
            }
            currentFields = TrackingFieldStateStore.reconcileFields(currentFields, candidateFields)
            composeRule.runOnIdle {
                store.publish(baseScreenState.copy(fields = currentFields))
            }
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText("14:23:10").assertIsDisplayed()
        assertEquals(
            "Outer SensorGridScreen chrome must record 0 extra recompositions on 1-Hz clock ticks",
            baselineOuter,
            outerChromeRecompositions
        )
        assertEquals(
            "Ticking clock tile (id=103) must recompose exactly 10 times for 10 1-Hz ticks",
            (baselineByTile[103L] ?: 0) + 10,
            tileCounts[103L]
        )
        for (siblingId in listOf(101L, 102L, 104L, 105L, 106L, 107L)) {
            assertEquals(
                "Unchanged sibling tile (id=$siblingId) must record 0 extra recompositions on 1-Hz clock ticks",
                baselineByTile[siblingId],
                tileCounts[siblingId]
            )
        }
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testSensorGridScreen_directState_singleClockTickSkipsUnchangedSiblingTiles() {
        var screenState by mutableStateOf(
            TrackingScreenState(
                showMap = false,
                showElevationProfile = false,
                showLiveSegments = false,
                showLiveClimbs = false,
                showNavigationHints = false,
                fields = buildCockpitFields(clockValue = "09:00:00")
            )
        )
        val tileCounts = mutableMapOf<Long, Int>()
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())

        composeRule.setContent {
            ATrainingTrackerTheme {
                val hostContext = SensorGridHostContext(
                    trackingModeOverride = TrackingMode.TRACKING,
                    isAutoPausedOverride = false,
                    tuningConfigOverride = TuningConfig(),
                    onTileRecomposed = { id -> tileCounts[id] = (tileCounts[id] ?: 0) + 1 }
                )
                CompositionLocalProvider(LocalSensorGridHostContext provides hostContext) {
                    SensorGridScreen(
                        state = screenState,
                        screenMode = ScreenMode.TRACKING,
                        gridActions = noOpGridActions,
                        currentLocationFlow = locationFlow,
                        liveSegments = segmentsFlow
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("09:00:00").assertIsDisplayed()

        val baselineByTile = tileCounts.toMap()

        // Even WITHOUT per-tile StateFlow (direct TrackingScreenState updates), @Immutable tiles skip!
        for (sec in 1..5) {
            val nextClock = "09:00:${sec.toString().padStart(2, '0')}"
            composeRule.runOnIdle {
                val updatedFields = screenState.fields.map { f ->
                    if (f.sensorFieldId == 103L) f.copy(value = nextClock) else f.copy()
                }
                screenState = screenState.copy(fields = updatedFields)
            }
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithText("09:00:05").assertIsDisplayed()
        assertEquals(
            "Ticking clock tile (id=103) must recompose 5 times",
            (baselineByTile[103L] ?: 0) + 5,
            tileCounts[103L]
        )
        for (siblingId in listOf(101L, 102L, 104L, 105L, 106L, 107L)) {
            assertEquals(
                "Direct-state unchanged sibling tile (id=$siblingId) must skip recomposition via @Immutable",
                baselineByTile[siblingId],
                tileCounts[siblingId]
            )
        }
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testTrackingFieldStateStore_reconcilePreservesUnchangedReferencesAndChrome() {
        val initial = buildCockpitFields(clockValue = "10:00:00")
        val clonedIdentical = initial.map { it.copy() }
        val sameResult = TrackingFieldStateStore.reconcileFields(initial, clonedIdentical)
        assertSame("Identical snapshot must return previous list reference directly", initial, sameResult)

        val oneChanged = initial.map { f ->
            if (f.sensorFieldId == 103L) f.copy(value = "10:00:01") else f.copy()
        }
        val reconciled = TrackingFieldStateStore.reconcileFields(initial, oneChanged)
        assertNotSame(initial, reconciled)
        assertSame("Unchanged tile 101 must keep exact reference", initial[0], reconciled[0])
        assertSame("Unchanged tile 104 must keep exact reference", initial[3], reconciled[3])
        assertNotSame("Changed clock tile 103 must be updated", initial[2], reconciled[2])
        assertEquals("10:00:01", reconciled[2].value)

        val store = TrackingFieldStateStore()
        val state0 = TrackingScreenState(fields = initial)
        store.publish(state0)
        val chromeBefore = store.chromeState.value
        val clockFlow = store.observeField(103L, initial[2])
        val hrFlow = store.observeField(104L, initial[3])

        store.publish(state0.copy(fields = reconciled))
        assertSame("Value-only 1-Hz tick must not replace chromeState", chromeBefore, store.chromeState.value)
        assertEquals("10:00:01", clockFlow.value.value)
        assertSame("Unchanged per-field flow must keep identical reference", initial[3], hrFlow.value)

        // Layout mutation (adding a row/changing colWeight) MUST update chromeState
        val layoutChanged = reconciled.map { f ->
            if (f.sensorFieldId == 104L) f.copy(colWeight = 1.5f) else f
        }
        store.publish(state0.copy(fields = layoutChanged))
        assertNotSame("Layout weight change must emit updated chromeState", chromeBefore, store.chromeState.value)
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testTrackingSensorStatusBar_zeroRecompositionsOn1HzTelemetryWhenDialogClosedAndLiveDialogOnTap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activeSensorsFlow = MutableStateFlow(setOf(SensorType.TIME_ACTIVE, SensorType.HR, SensorType.ALTITUDE))
        val sourceMappingFlow = MutableStateFlow<Map<SensorType, Long>>(emptyMap())
        val allTelemetryFlow = MutableStateFlow<List<DeviceTelemetry>>(emptyList())
        val allDevicesFlow = MutableStateFlow<List<DeviceUiData>>(emptyList())
        val currentAltitudeFlow = MutableStateFlow<Double?>(510.0)
        val matchedLocationFlow = MutableStateFlow<LocationCalibrationStatus?>(null)

        var barRecompositions = 0
        composeRule.setContent {
            ATrainingTrackerTheme {
                TrackingSensorStatusBar(
                    activeSensorsFlow = activeSensorsFlow,
                    sourceMappingFlow = sourceMappingFlow,
                    allTelemetryFlow = allTelemetryFlow,
                    allDevicesFlow = allDevicesFlow,
                    currentAltitudeFlow = currentAltitudeFlow,
                    matchedLocationFlow = matchedLocationFlow,
                    onDeviceClick = {},
                    onCalibrateAltitude = { _, _, _ -> },
                    onMenuClick = {},
                    onSupporterClick = {},
                    onBarRecomposed = { barRecompositions++ }
                )
            }
        }
        composeRule.waitForIdle()
        val baseline = barRecompositions

        // Closed dialog -> zero subscriptions to 1-Hz telemetry & altitude flows
        assertEquals(0, allTelemetryFlow.subscriptionCount.value)
        assertEquals(0, currentAltitudeFlow.subscriptionCount.value)

        // Emit 10 consecutive 1-Hz telemetry + altitude updates while dialog is closed
        for (i in 1..10) {
            composeRule.runOnIdle {
                allTelemetryFlow.value = listOf(
                    DeviceTelemetry(
                        deviceId = i.toLong(),
                        mainValue = null,
                        allValues = emptyList(),
                        batteryPercentage = 95 - i
                    )
                )
                currentAltitudeFlow.value = 510.0 + i
            }
            composeRule.waitForIdle()
        }

        assertEquals(
            "TrackingSensorStatusBar must record 0 extra recompositions on 1-Hz telemetry while dialog is closed",
            baseline,
            barRecompositions
        )

        // Tap HR icon -> SensorSourceDialogHost mounts and subscribes live
        val hrDesc = SensorType.HR.getFullName(context)
        composeRule.onNodeWithContentDescription(hrDesc).performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Opening SensorSourceDialog must subscribe live to allTelemetryFlow",
            allTelemetryFlow.subscriptionCount.value > 0
        )
        assertTrue(
            "Opening SensorSourceDialog must subscribe live to currentAltitudeFlow",
            currentAltitudeFlow.subscriptionCount.value > 0
        )
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testTrackingMapContainer_defersMountUntilPagerSettles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val layersCd = context.getString(R.string.map_layers)
        val mapState = TrackingMapState(
            showMap = true,
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            bSportType = BSportType.BIKE
        )
        val locationFlow = MutableStateFlow<LatLng?>(LatLng(48.137, 11.575))
        var isMapReady by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    TrackingMapContainer(
                        mapState = mapState,
                        currentLocationFlow = locationFlow,
                        isTabActive = true,
                        isMapReady = isMapReady
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // While swiping (isMapReady = false): map container defers mounting AndroidView/layers chrome
        composeRule.onNodeWithContentDescription(layersCd).assertDoesNotExist()

        // Once pager settles (isMapReady = true): map container mounts cleanly
        composeRule.runOnIdle { isMapReady = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(layersCd).assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2800.5")
    fun testCaptureRule8_5_multiThemeAndGermanStressLocaleScreenshots() {
        val rootDir = resolveProjectRoot()
        val imgDir = File(rootDir, "docs/engineering/walkthroughs/img").apply { mkdirs() }

        val scenarios = listOf(
            Triple("ATT-10681_cockpit_light_en.png", false to false, false),
            Triple("ATT-10681_cockpit_amoled_en.png", true to true, false),
            Triple("ATT-10681_cockpit_light_de.png", false to false, true)
        )

        var activeDark by mutableStateOf(false)
        var activeAmoled by mutableStateOf(false)
        var activeGerman by mutableStateOf(false)
        val locationFlow = MutableStateFlow<LatLng?>(null)
        val segmentsFlow = MutableStateFlow<List<LiveSegment>>(emptyList())

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = activeDark, amoled = activeAmoled) {
                Surface(
                    color = if (activeAmoled) Color.Black else MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("att10681_screenshot_root")
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(if (activeAmoled) Color.Black else MaterialTheme.colorScheme.background)) {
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
                                    fields = buildCockpitFields(clockValue = "14:23:42", isGerman = activeGerman)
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

        for ((fileName, themePair, isGerman) in scenarios) {
            composeRule.runOnIdle {
                activeDark = themePair.first
                activeAmoled = themePair.second
                activeGerman = isGerman
            }
            composeRule.waitForIdle()
            val bitmap = composeRule.onNodeWithTag("att10681_screenshot_root")
                .captureToImage()
                .asAndroidBitmap()
            val outFile = File(imgDir, fileName)
            if (!outFile.exists() || java.lang.Boolean.getBoolean("att10681.captureScreenshots")) {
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
