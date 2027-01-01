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

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsSnapshot
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ThresholdMarkerStyle
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeBar
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeState
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric Compose UI verification for AMOLED-safe [ZoneGaugeBar] threshold ticks,
 * always-visible [ZoneThresholdOverviewBar], Live Preview toggle reactivity in [SettingsScreenContent],
 * and Expert-gated cockpit marker filtering (`REQ-SET-137`, `TST-SET-137.3`, `ATT-9626`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1800dp-xhdpi")
class ZoneThresholdMarkersUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
    }

    @Test
    fun zoneGaugeBar_rendersThresholdMarkersOnlyWhenNonEmpty_withAccessibilityDescription_TST_SET_137_3() {
        val cutoffs = listOf(149, 203, 243, 284, 324, 405)
        var markers by mutableStateOf(emptyList<ZoneThresholdMarker>())

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                ZoneGaugeBar(
                    state = ZoneGaugeMath.calculateZoneGaugeState(
                        value = 260.0,
                        zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
                        cutoffs = cutoffs,
                        thresholdMarkers = markers
                    ),
                    showBadge = true
                )
            }
        }
        composeTestRule.waitForIdle()

        // When showThresholdMarkers is OFF (empty list), zero threshold marker overlay is rendered
        composeTestRule.onNodeWithTag("zone_gauge_threshold_markers").assertDoesNotExist()
        composeTestRule.onNodeWithTag("zone_gauge_needle").assertIsDisplayed()

        // When enabled with FTP & CP markers, overlay renders with localized accessibility description
        markers = listOf(
            ZoneThresholdMarker("FTP", 0.48f, ThresholdMarkerStyle.PRIMARY_THRESHOLD, 270),
            ZoneThresholdMarker("CP", 0.51f, ThresholdMarkerStyle.CRITICAL_POWER, 280)
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("zone_gauge_threshold_markers")
            .assertIsDisplayed()
            .assertContentDescriptionContains("FTP 270", substring = true)
            .assertContentDescriptionContains("CP 280", substring = true)
    }

    @Test
    fun zoneThresholdOverviewBar_combinesCloseFtpCpAndDisplaysProportionalSegments_TST_SET_137_3() {
        val cutoffs = listOf(149, 203, 243, 284, 324, 405)
        val tuningAllOn = TuningConfig(
            enableCogganPowerMetrics = true,
            enableCriticalPowerModel = true,
            enableAerobicEfficiencyModel = true
        )
        val markers = ZoneGaugeMath.calculateThresholdMarkers(
            zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
            cutoffs = cutoffs,
            tuningConfig = tuningAllOn,
            ftp = 270,
            cpWatts = 280,
            lt1PwrBike = 205
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ZoneThresholdOverviewBar(
                    zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
                    cutoffs = cutoffs,
                    markers = markers
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("zone_threshold_overview_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("zone_overview_marker_pins").assertIsDisplayed()
        composeTestRule.onNodeWithText("Z1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Z7").assertIsDisplayed()
        composeTestRule.onNodeWithText("LT1 205").assertIsDisplayed()
        composeTestRule.onNodeWithText("FTP / CP").assertIsDisplayed()
    }

    @Test
    fun settingsScreenContent_overviewBarAlwaysVisible_andToggleUpdatesLivePreviewMarkers_TST_SET_137_3() {
        val cutoffs = listOf(149, 203, 243, 284, 324, 405)
        val tuning = TuningConfig(
            enableCogganPowerMetrics = true,
            enableCriticalPowerModel = true,
            enableAerobicEfficiencyModel = false
        )
        val markers = ZoneGaugeMath.calculateThresholdMarkers(
            zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
            cutoffs = cutoffs,
            tuningConfig = tuning,
            ftp = 270,
            cpWatts = 280
        )
        var displayOptions by mutableStateOf(ZoneDisplayOptions(showThresholdMarkers = false))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                SettingsScreenContent(
                    z1Max = cutoffs[0],
                    z2Max = cutoffs[1],
                    z3Max = cutoffs[2],
                    z4Max = cutoffs[3],
                    z5Max = cutoffs[4],
                    z6Max = cutoffs[5],
                    displayOptions = displayOptions,
                    zoneType = SettingsDataStore.ZoneType.PWR_BIKE,
                    onUpdateZone1Max = {},
                    onUpdateZone2Max = {},
                    onUpdateZone3Max = {},
                    onUpdateZone4Max = {},
                    onUpdateZone5Max = {},
                    onUpdateZone6Max = {},
                    onUpdateDisplayOptions = { displayOptions = it },
                    thresholdMarkers = markers
                )
            }
        }
        composeTestRule.waitForIdle()

        // Overview bar is always visible with markers even while Live Preview toggle is OFF
        composeTestRule.onNodeWithTag("zone_threshold_overview_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("zone_overview_marker_pins").assertIsDisplayed()
        composeTestRule.onNodeWithTag("zone_gauge_threshold_markers", useUnmergedTree = true).assertDoesNotExist()

        // Toggle "Threshold markers on bar" ON -> Live Preview ZoneGaugeBar immediately renders markers
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_threshold_markers))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("showThresholdMarkers must flip to true", displayOptions.showThresholdMarkers)
        composeTestRule.onNodeWithTag("zone_gauge_threshold_markers", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionContains("FTP 270", substring = true)
            .assertContentDescriptionContains("CP 280", substring = true)
    }

    @Test
    fun cockpitZoneGaugeState_respectsShowThresholdMarkersAndExpertGating_TST_SET_137_3() {
        val snapshot = SettingsSnapshot.DEFAULT.copy(
            ftp = 270,
            cpWatts = 280,
            lt1PwrBike = 205,
            pwrBikeDisplayOptions = ZoneDisplayOptions(showThresholdMarkers = false)
        )
        val cutoffs = snapshot.pwrBikeZoneMax
        val tuningCpOn = TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = true)
        val tuningCpOff = TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = false)

        // When showThresholdMarkers is OFF -> zero markers passed to ZoneGaugeState
        val offMarkers = if (snapshot.pwrBikeDisplayOptions.showThresholdMarkers) {
            ZoneGaugeMath.calculateThresholdMarkers(SettingsDataStore.ZoneType.PWR_BIKE, cutoffs, tuningCpOn, snapshot)
        } else emptyList()
        val offState: ZoneGaugeState = ZoneGaugeMath.calculateZoneGaugeState(250.0, SettingsDataStore.ZoneType.PWR_BIKE, cutoffs, thresholdMarkers = offMarkers)
        assertTrue(offState.thresholdMarkers.isEmpty())

        // When ON + CP enabled -> LT1 (decoupled from enableAerobicEfficiencyModel), FTP and CP markers present
        val onMarkers = ZoneGaugeMath.calculateThresholdMarkers(SettingsDataStore.ZoneType.PWR_BIKE, cutoffs, tuningCpOn, snapshot)
        assertEquals(listOf("LT1", "FTP", "CP"), onMarkers.map { it.label })

        // When CP disabled in Expert Settings -> CP omitted while LT1 & FTP remain
        val cpOffMarkers = ZoneGaugeMath.calculateThresholdMarkers(SettingsDataStore.ZoneType.PWR_BIKE, cutoffs, tuningCpOff, snapshot)
        assertEquals(listOf("LT1", "FTP"), cpOffMarkers.map { it.label })
    }

    @Test
    fun trackingViewModel_liveCockpitZoneGauge_togglesThresholdMarkersAndExpertGating_TST_SET_137_3() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val dataStore = SettingsDataStore.getInstance(app)
        val tuningStore = com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.getInstance(app)
        kotlinx.coroutines.runBlocking {
            dataStore.setFtp(270)
            dataStore.setCpWatts(280)
            dataStore.saveZoneDisplayOptions(
                SettingsDataStore.ZoneType.PWR_BIKE,
                ZoneDisplayOptions(showThresholdMarkers = false)
            )
            tuningStore.saveTuningConfig(
                TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = true)
            )
        }

        val trackingViewsRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository>(relaxed = true)
        val banalRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository>(relaxed = true)
        val segmentsRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository>(relaxed = true)
        val routesRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.repositories.RoutesRepository>(relaxed = true)
        val workoutRepo = io.mockk.mockk<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository>(relaxed = true)

        val powerField = com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig(
            sensorFieldId = 101L,
            rowNr = 0,
            colNr = 0,
            sensorType = com.atrainingtracker.banalservice.sensor.SensorType.POWER,
            sourceDeviceId = -1L,
            sourceDeviceName = null,
            viewSize = com.atrainingtracker.trainingtracker.ui.tracking.ViewSize.NORMAL,
            filterType = com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            showValue = true,
            showBar = true
        )
        val speedField = com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig(
            sensorFieldId = 102L,
            rowNr = 1,
            colNr = 0,
            sensorType = com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps,
            sourceDeviceId = -1L,
            sourceDeviceName = "GPS",
            viewSize = com.atrainingtracker.trainingtracker.ui.tracking.ViewSize.NORMAL,
            filterType = com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            showValue = true,
            showBar = false
        )
        val sensorDataFlow = kotlinx.coroutines.flow.MutableStateFlow<List<com.atrainingtracker.banalservice.filters.FilteredSensorData<*>>>(emptyList())
        io.mockk.every { banalRepo.activityType } returns kotlinx.coroutines.flow.MutableStateFlow(com.atrainingtracker.banalservice.ActivityType.BIKE_POWER)
        io.mockk.every { banalRepo.bSportType } returns kotlinx.coroutines.flow.MutableStateFlow(com.atrainingtracker.banalservice.BSportType.BIKE)
        io.mockk.every { banalRepo.allFilteredSensorData } returns sensorDataFlow
        io.mockk.every { banalRepo.currentTrack } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        io.mockk.every { banalRepo.currentSpeed } returns kotlinx.coroutines.flow.MutableStateFlow(null)
        io.mockk.every { banalRepo.currentBearing } returns kotlinx.coroutines.flow.MutableStateFlow(null)
        io.mockk.every { banalRepo.currentPathPoints } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        io.mockk.every { segmentsRepo.liveSegments } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        io.mockk.every { routesRepo.allRoutes } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        io.mockk.every { workoutRepo.workoutMutationEvents } returns kotlinx.coroutines.flow.MutableSharedFlow()
        io.mockk.coEvery { trackingViewsRepo.getActivityTypeForView(any()) } returns com.atrainingtracker.banalservice.ActivityType.BIKE_POWER
        io.mockk.every { trackingViewsRepo.getTrackingViewInfoFlow(any()) } returns kotlinx.coroutines.flow.flowOf(null)
        io.mockk.every { trackingViewsRepo.getSectionDividersFlow(any()) } returns kotlinx.coroutines.flow.flowOf(emptyList())
        io.mockk.every { trackingViewsRepo.getSensorFieldConfigsForView(any()) } returns kotlinx.coroutines.flow.flowOf(listOf(powerField, speedField))

        val vm = com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingViewModel(
            application = app,
            trackingViewsRepository = trackingViewsRepo,
            banalServiceRepository = banalRepo,
            liveSegmentsRepository = segmentsRepo,
            routesRepository = routesRepo,
            workoutRepository = workoutRepo,
            viewId = 1L
        )

        // 1. Initial: showThresholdMarkers == false -> zero threshold markers on live cockpit gauge
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.uiState.value.fields.any { it.sensorFieldId == 101L && it.zoneGaugeState != null }
        }
        val fieldOff = vm.uiState.value.fields.first { it.sensorFieldId == 101L }
        assertTrue("Cockpit gauge must have zero markers when OFF", fieldOff.zoneGaugeState!!.thresholdMarkers.isEmpty())

        // 2. Toggle showThresholdMarkers ON -> live cockpit gauge receives FTP & CP markers
        kotlinx.coroutines.runBlocking {
            dataStore.saveZoneDisplayOptions(
                SettingsDataStore.ZoneType.PWR_BIKE,
                ZoneDisplayOptions(showThresholdMarkers = true)
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.uiState.value.fields.firstOrNull { it.sensorFieldId == 101L }
                ?.zoneGaugeState?.thresholdMarkers?.map { it.label } == listOf("FTP", "CP")
        }

        // 2b. Regression (ATT-9626 Bounce 1/5): Emit a subsequent 1-Hz allFilteredSensorData tick
        // containing an unrelated sensor datum (SPEED) while POWER remains stale/idle; markers &
        // zoneDisplayOptions on the idle POWER field must NOT revert to stale cachedBaseFields.
        sensorDataFlow.value = listOf(
            com.atrainingtracker.banalservice.filters.FilteredSensorData(
                com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps,
                8.5,
                "8.5",
                "GPS",
                com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
                1.0
            )
        )
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.uiState.value.fields.firstOrNull { it.sensorFieldId == 102L }?.value == "8.5"
        }
        val powerAfterTick = vm.uiState.value.fields.first { it.sensorFieldId == 101L }
        assertTrue(
            "showThresholdMarkers must not revert after 1-Hz tick on idle field",
            powerAfterTick.zoneDisplayOptions.showThresholdMarkers
        )
        assertEquals(
            "Threshold markers must not revert after 1-Hz tick on idle field",
            listOf("FTP", "CP"),
            powerAfterTick.zoneGaugeState!!.thresholdMarkers.map { it.label }
        )

        // 3. Disable Critical Power in Expert Settings -> CP marker disappears immediately while FTP remains
        kotlinx.coroutines.runBlocking {
            tuningStore.saveTuningConfig(
                TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = false)
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.uiState.value.fields.firstOrNull { it.sensorFieldId == 101L }
                ?.zoneGaugeState?.thresholdMarkers?.map { it.label } == listOf("FTP")
        }

        // 3b. Emit another 1-Hz tick after Expert toggle -> stale POWER field still holds only FTP
        sensorDataFlow.value = listOf(
            com.atrainingtracker.banalservice.filters.FilteredSensorData(
                com.atrainingtracker.banalservice.sensor.SensorType.SPEED_mps,
                9.0,
                "9.0",
                "GPS",
                com.atrainingtracker.banalservice.filters.FilterType.INSTANTANEOUS,
                1.0
            )
        )
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.uiState.value.fields.firstOrNull { it.sensorFieldId == 102L }?.value == "9.0"
        }
        assertEquals(
            "Expert-gated markers must remain ['FTP'] after subsequent 1-Hz tick",
            listOf("FTP"),
            vm.uiState.value.fields.first { it.sensorFieldId == 101L }.zoneGaugeState!!.thresholdMarkers.map { it.label }
        )
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-137.3")
    fun zoneDisplayConfigSection_profileSwitchToggleAndApplyToAll_tstSet137_3() {
        var selectedProfile by mutableStateOf(com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget.HR_RUN)
        var options by mutableStateOf(ZoneDisplayOptions())
        var applyToAllClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                com.atrainingtracker.trainingtracker.ui.settings.ZoneDisplayConfigSection(
                    selectedProfile = selectedProfile,
                    displayOptions = options,
                    onUpdateDisplayOptions = { options = it },
                    onApplyToAll = { applyToAllClicks++ },
                    onProfileSelected = { selectedProfile = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        // HR_RUN shows Threshold Markers toggle and omits Gauge toggle
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_threshold_markers)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_gauge)).assertDoesNotExist()

        // Switch profile to HRV_DFA_A1 -> Gauge toggle appears and Threshold Markers hides
        composeTestRule.onNodeWithText(context.getString(R.string.tab_hrv_dfa_a1)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(com.atrainingtracker.trainingtracker.ui.settings.ZoneProfileTarget.HRV_DFA_A1, selectedProfile)
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_gauge)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_threshold_markers)).assertDoesNotExist()

        // Apply to All triggers callback
        composeTestRule.onNodeWithText(context.getString(R.string.zone_display_apply_all)).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, applyToAllClicks)
    }
}
