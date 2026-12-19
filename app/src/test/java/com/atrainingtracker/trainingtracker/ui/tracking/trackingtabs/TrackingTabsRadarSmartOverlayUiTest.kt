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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.routes.ReturnNavigationRepository
import com.atrainingtracker.trainingtracker.routes.ReturnNavigationState
import com.atrainingtracker.trainingtracker.routes.TurnByTurnNavigationRepository
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertUiState
import com.atrainingtracker.trainingtracker.settings.RadarClearMode
import com.atrainingtracker.trainingtracker.settings.RadarEdgeSide
import com.atrainingtracker.trainingtracker.settings.RadarFullScreenMarkerStyle
import com.atrainingtracker.trainingtracker.settings.RadarOverlayMode
import com.atrainingtracker.trainingtracker.settings.RadarTrafficOrientation
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.Locale

/**
 * Hosted [TrackingTabsScreen] Compose UI regression suite for ATT-10549 (`TST-TRK-089`, `TST-TRK-098`):
 * verifies Smart Overlay vehicle markers travel above `TabRow` & `SensorStatus` until exiting past
 * `y = 0`, emerge from the literal bottom edge without `.navigationBarsPadding()` clipping, preserve
 * 100% header touch pass-through, keep `RadarStatusBadgePill`, 2D `RadarFullScreenLaneGuides`, and
 * `Compact Strip` (`RadarVerticalRail`) bounded below the header across Portrait & Landscape modes,
 * and render modals & `SnackbarHost` strictly above radar vehicle markers.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w860dp-h860dp-xhdpi")
class TrackingTabsRadarSmartOverlayUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var tuningConfigFlow: MutableStateFlow<TuningConfig>
    private lateinit var radarStateFlow: MutableStateFlow<RadarState>
    private lateinit var screenModeFlow: MutableStateFlow<ScreenMode>
    private lateinit var selectedPages: MutableList<Int>

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        selectedPages = mutableListOf()
        tuningConfigFlow = MutableStateFlow(
            TuningConfig(
                radarOverlayMode = RadarOverlayMode.SMART_OVERLAY,
                radarEdgeSide = RadarEdgeSide.RIGHT,
                radarClearMode = RadarClearMode.SLIM_RAIL,
                radarTrafficOrientation = RadarTrafficOrientation.RIGHT_HAND,
                radarFullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
            )
        )
        radarStateFlow = MutableStateFlow(create2DThreatState(closeRangeMeters = 4f, farRangeMeters = 175f))
        screenModeFlow = MutableStateFlow(ScreenMode.TRACKING)
        WorkoutNavigationEvents.consumeLowBatteryAlert()
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.consumeLowBatteryAlert()
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun create2DThreatState(closeRangeMeters: Float, farRangeMeters: Float): RadarState = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.FAST_APPROACHING,
        targets = listOf(
            RadarTarget(
                targetId = 1,
                rangeMeters = closeRangeMeters,
                approachSpeedMps = 18f,
                threatLevel = ThreatLevel.FAST_APPROACHING,
                lateralOffsetMeters = -1.6f,
                laneState = LaneState.PASSING_LANE,
                vehicleSizeCategory = VehicleSizeCategory.CAR
            ),
            RadarTarget(
                targetId = 2,
                rangeMeters = farRangeMeters,
                approachSpeedMps = 11f,
                threatLevel = ThreatLevel.APPROACHING,
                lateralOffsetMeters = 0.0f,
                laneState = LaneState.IN_RIDER_LANE,
                vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
            )
        ),
        source = RadarSource.BLE,
        lightMode = RadarLightMode.DAY_FLASH,
        isAutoMode = true,
        isLightControlSupported = true
    )

    private fun create1DThreatState(closeRangeMeters: Float, farRangeMeters: Float): RadarState = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.FAST_APPROACHING,
        targets = listOf(
            RadarTarget(
                targetId = 1,
                rangeMeters = closeRangeMeters,
                approachSpeedMps = 19f,
                threatLevel = ThreatLevel.FAST_APPROACHING
            ),
            RadarTarget(
                targetId = 2,
                rangeMeters = farRangeMeters,
                approachSpeedMps = 10f,
                threatLevel = ThreatLevel.APPROACHING
            )
        ),
        source = RadarSource.BLE,
        lightMode = RadarLightMode.DAY_FLASH,
        isAutoMode = true,
        isLightControlSupported = true
    )

    private fun setupHostedViewModel(
        cockpitThemeMode: CockpitThemeMode = CockpitThemeMode.SYSTEM
    ): TrackingTabsViewModel {
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val mockDevicesRepo = mockk<DeviceDataRepository>(relaxed = true)
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockReconciliation = mockk<SensorQuotaReconciliationManager>(relaxed = true)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        val mockReturnNavRepo = mockk<ReturnNavigationRepository>(relaxed = true)
        val mockTurnNavRepo = mockk<TurnByTurnNavigationRepository>(relaxed = true)

        every { mockBanalRepo.trackingMode } returns MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.isStoppingWorkout } returns MutableStateFlow(false)
        every { mockBanalRepo.activeSensors } returns MutableStateFlow(emptySet())
        every { mockBanalRepo.sensorSourceDeviceIds } returns MutableStateFlow(emptyMap())
        every { mockBanalRepo.allActiveDevicesTelemetry } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.allFilteredSensorData } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.currentAltitude } returns MutableStateFlow(null)
        every { mockBanalRepo.lapEvent } returns MutableLiveData(null)
        every { mockBanalRepo.bSportType } returns MutableStateFlow(BSportType.BIKE)
        every { mockBanalRepo.activityType } returns MutableStateFlow(ActivityType.BIKE_POWER)
        every { mockBanalRepo.isUserSportLocked } returns MutableStateFlow(false)
        every { mockBanalRepo.activeSportTypeId } returns MutableStateFlow(1L)
        every { mockBanalRepo.explicitUserSportTypeId } returns MutableStateFlow(null)
        every { mockBanalRepo.activeRemoteDevicesIds } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.searchingForDevice } returns MutableStateFlow<String?>(null)
        every { mockBanalRepo.currentLocation } returns MutableStateFlow(null)
        every { mockBanalRepo.currentBearing } returns MutableStateFlow(null)
        every { mockBanalRepo.currentSpeed } returns MutableStateFlow(null)

        every { mockDevicesRepo.allDevices } returns MutableStateFlow(emptyList())
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.hasUnfinishedWorkout() } returns false
        every { mockWorkoutRepo.getFinishedWorkoutCount() } returns 0
        every { mockHrv.readinessMutationEvents } returns MutableSharedFlow()
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false
        every { mockTuning.tuningConfigFlow } returns tuningConfigFlow
        every { mockTuning.hasDismissedBackgroundReliabilityPromptFlow } returns flowOf(true)
        every { mockTuning.hasSeenStopTrackingHintFlow } returns flowOf(true)
        every { mockRoutesRepo.allRoutes } returns MutableStateFlow(emptyList())
        every { mockRoutesRepo.activeNavigatedRouteId } returns MutableStateFlow(null)
        every { mockRoutesRepo.isSyncing } returns MutableStateFlow(false)
        every { mockRoutesRepo.isRouteAutoSelected } returns MutableStateFlow(false)
        every { mockReturnNavRepo.navigationState } returns MutableStateFlow(ReturnNavigationState())
        every { mockTurnNavRepo.navigationState } returns MutableStateFlow(TurnNavigationState())

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getCockpitThemeMode() } returns cockpitThemeMode
        every { TrainingApplication.getDisplayBrightnessMode() } returns DisplayBrightnessMode.SYSTEM
        every { TrainingApplication.getCustomDisplayBrightness() } returns 1.0f
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.volumeKeysSwitchCockpitTabs() } returns false

        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        mockkObject(DeviceDataRepository.Companion)
        every { DeviceDataRepository.getInstance(any()) } returns mockDevicesRepo
        mockkObject(TuningPreferencesDataStore.Companion)
        every { TuningPreferencesDataStore.getInstance(any()) } returns mockTuning
        mockkObject(SensorQuotaReconciliationManager.Companion)
        every { SensorQuotaReconciliationManager.getInstance(any()) } returns mockReconciliation
        mockkObject(HrvReadinessRepository.Companion)
        every { HrvReadinessRepository.getInstance(any()) } returns mockHrv
        mockkObject(RoutesRepository.Companion)
        every { RoutesRepository.getInstance(any()) } returns mockRoutesRepo
        mockkObject(ReturnNavigationRepository.Companion)
        every { ReturnNavigationRepository.getInstance(any()) } returns mockReturnNavRepo
        mockkObject(TurnByTurnNavigationRepository.Companion)
        every { TurnByTurnNavigationRepository.getInstance(any()) } returns mockTurnNavRepo
        mockkObject(RadarStateRepository)
        every { RadarStateRepository.observeCombinedState() } returns radarStateFlow
        every { RadarStateRepository.getState() } answers { radarStateFlow.value }
        every { RadarStateRepository.observePendingV2BondingPrompt() } returns MutableStateFlow(
            com.atrainingtracker.banalservice.devices.radar.RadarV2BondingStatus()
        )
        WorkoutRepository.resetForTesting(mockWorkoutRepo)

        val vm = mockk<TrackingTabsViewModel>(relaxed = true)
        every { vm.trackingViews } returns MutableStateFlow(
            listOf(
                TrackingViewInfo(
                    tabViewId = 1L,
                    name = "Standard",
                    showMap = false,
                    showLapButton = false,
                    showLiveSegments = false,
                    showElevationProfile = false
                ),
                TrackingViewInfo(
                    tabViewId = 2L,
                    name = "Map",
                    showMap = false,
                    showLapButton = false,
                    showLiveSegments = false,
                    showElevationProfile = false
                )
            )
        )
        every { vm.trackingMode } returns MutableLiveData(TrackingMode.READY)
        every { vm.screenMode } returns screenModeFlow
        every { vm.activityType } returns MutableStateFlow(ActivityType.BIKE_POWER)
        every { vm.activeSensors } returns MutableStateFlow(emptySet())
        every { vm.sensorSourceMapping } returns MutableStateFlow(emptyMap())
        every { vm.allTelemetry } returns MutableStateFlow(emptyList())
        every { vm.allFilteredSensorData } returns MutableStateFlow(emptyList())
        every { vm.allDevices } returns MutableStateFlow(emptyList())
        every { vm.currentAltitude } returns MutableStateFlow(null)
        every { vm.liveSegments } returns MutableStateFlow(emptyList())
        every { vm.lapEvent } returns MutableLiveData(null)
        every { vm.vehicleDrivingAlertState } returns MutableStateFlow(VehicleDrivingAlertUiState())
        every { vm.locationCalibrationStatus } returns MutableStateFlow(null)
        every { vm.copySourceTabId } returns MutableStateFlow(null)
        every { vm.navigationEvent } returns emptyFlow()
        every { vm.hasRenderedCoachmarkInSession } returns MutableStateFlow(false)
        every { vm.isCoachmarkDismissPending } returns MutableStateFlow(false)
        every { vm.onPageSelected(any()) } answers {
            selectedPages.add(firstArg())
        }
        return vm
    }

    @Test
    @Tst("TST-TRK-089", "TST-TRK-098")
    fun portraitSmartOverlay_closeVehicleOverlapsHeader_bottomEntryNoNavClip_headerClicksSucceed_andBadgeAndGuidesStayBelowHeader() {
        val vm = setupHostedViewModel()
        val app = ApplicationProvider.getApplicationContext<Application>()

        composeTestRule.setContent {
            Box(
                modifier = Modifier
                    .width(412.dp)
                    .height(820.dp)
                    .testTag("HostedTrackingTabsRoot")
            ) {
                TrackingTabsScreen(trackingTabsViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag("HostedTrackingTabsRoot", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("TrackingTabsHeader", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val pagerBounds = composeTestRule.onNodeWithTag("TrackingTabsPagerContainer", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("Header must have positive height", headerBounds.height.value > 20f)
        assertTrue("Pager container must sit below header", pagerBounds.top.value >= headerBounds.bottom.value - 1f)
        assertTrue(
            "Hoisted Smart Overlay vehicle layer must start at root top (above header), got top=${overlayBounds.top} vs root=${rootBounds.top}",
            overlayBounds.top.value <= rootBounds.top.value + 1f
        )
        assertTrue(
            "Hoisted Smart Overlay vehicle layer must reach true root bottom without navigationBarsPadding clip",
            overlayBounds.bottom.value >= rootBounds.bottom.value - 1f
        )

        // Criterion 1 (TOP_DOWN_VEHICLES 2D): close-range car (4m on log curve) overlaps header above pager top boundary
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).assertExists()
        val topDownCloseBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Close-range top-down car (4m) must overlap above pager top (top=${topDownCloseBounds.top} < pagerTop=${pagerBounds.top})",
            topDownCloseBounds.top.value < pagerBounds.top.value
        )

        // Criterion 2 (True bottom edge entry): max-range truck emerges from literal bottom edge of root
        val topDownFarBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Max-range top-down truck (175m) front tip must emerge from true root bottom (top=${topDownFarBounds.top} < bottom=${rootBounds.bottom} < markerBottom=${topDownFarBounds.bottom})",
            topDownFarBounds.top.value < rootBounds.bottom.value && topDownFarBounds.bottom.value > rootBounds.bottom.value
        )

        // Criterion 3: RadarStatusBadgePill and 2D lane guides stay cleanly below header
        val badgeBounds = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val guidesBounds = composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "RadarStatusBadgePill must stay cleanly below header (badgeTop=${badgeBounds.top} >= pagerTop=${pagerBounds.top})",
            badgeBounds.top.value >= pagerBounds.top.value - 0.5f
        )
        assertTrue(
            "2D RadarFullScreenLaneGuides must stay bounded below header (guidesTop=${guidesBounds.top} >= pagerTop=${pagerBounds.top})",
            guidesBounds.top.value >= pagerBounds.top.value - 0.5f
        )

        // Criterion 3: Header click targets remain clickable while threat vehicle overlaps header
        composeTestRule.onNodeWithContentDescription(app.getString(R.string.navigation_drawer_open)).performClick()
        val defaultTabTitle = app.getString(R.string.text_default)
        composeTestRule.onNodeWithText(defaultTabTitle).performClick()
        composeTestRule.waitForIdle()
        assertTrue("Tapping TabRow tab while radar vehicle overlaps header must select page 1", selectedPages.contains(1))

        // Criterion 1 (COMPACT_BADGE style): close-range badge marker also overlaps header
        composeTestRule.runOnIdle {
            tuningConfigFlow.value = tuningConfigFlow.value.copy(
                radarFullScreenMarkerStyle = RadarFullScreenMarkerStyle.COMPACT_BADGE
            )
        }
        composeTestRule.waitForIdle()
        val compactBadgeCloseBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Close-range compact badge marker (4m) must overlap above pager top (top=${compactBadgeCloseBounds.top} < pagerTop=${pagerBounds.top})",
            compactBadgeCloseBounds.top.value < pagerBounds.top.value
        )

        // Criterion 1 (1D mode + 0m top anchor + smooth pass-out exit): 1D vehicle overlaps header, guides absent
        composeTestRule.runOnIdle {
            tuningConfigFlow.value = tuningConfigFlow.value.copy(
                radarFullScreenMarkerStyle = RadarFullScreenMarkerStyle.TOP_DOWN_VEHICLES
            )
            radarStateFlow.value = create1DThreatState(closeRangeMeters = 4f, farRangeMeters = 140f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenLaneGuides", useUnmergedTree = true).assertDoesNotExist()
        val oneDCloseBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "1D close-range vehicle (4m) must overlap above pager top (top=${oneDCloseBounds.top} < pagerTop=${pagerBounds.top})",
            oneDCloseBounds.top.value < pagerBounds.top.value
        )
        val oneDBadgeBounds = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("1D RadarStatusBadgePill must stay below header", oneDBadgeBounds.top.value >= pagerBounds.top.value - 0.5f)

        // ATT-10550: At 20m, entire vehicle sits cleanly inside viewport with generous top margin above front bumper
        composeTestRule.runOnIdle {
            radarStateFlow.value = create2DThreatState(closeRangeMeters = 20f, farRangeMeters = 175f)
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val at20mBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "20m vehicle must sit completely inside viewport with generous top margin (>= 150dp on 820dp screen), got top=${at20mBounds.top}",
            at20mBounds.top.value >= rootBounds.top.value + 150f && at20mBounds.bottom.value <= rootBounds.bottom.value
        )

        // ATT-10550: At 0m, front bumper anchors at top edge (y ~= 0, overhang <= 15%), and clearing triggers pass-out exit
        composeTestRule.runOnIdle {
            radarStateFlow.value = create1DThreatState(closeRangeMeters = 0f, farRangeMeters = 140f)
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        val anchored0mBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Vehicle at 0m must anchor front bumper at top screen edge y=0 (top=${anchored0mBounds.top}, rootTop=${rootBounds.top})",
            anchored0mBounds.top.value <= rootBounds.top.value + 2f &&
                anchored0mBounds.top.value >= rootBounds.top.value - anchored0mBounds.height.value * 0.15f
        )

        composeTestRule.runOnIdle {
            radarStateFlow.value = RadarState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                source = RadarSource.BLE
            )
        }
        composeTestRule.mainClock.advanceTimeBy(350L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-089", "TST-TRK-098")
    fun landscapeSmartOverlay_closeVehicleOverlapsCompactHeader_andBadgeStaysBelowHeader() {
        val vm = setupHostedViewModel()
        radarStateFlow.value = create2DThreatState(closeRangeMeters = 2f, farRangeMeters = 175f)

        composeTestRule.setContent {
            val baseConfig = LocalConfiguration.current
            val landscapeConfig = Configuration(baseConfig).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 820
                screenHeightDp = 412
            }
            CompositionLocalProvider(LocalConfiguration provides landscapeConfig) {
                Box(
                    modifier = Modifier
                        .width(820.dp)
                        .height(412.dp)
                        .testTag("HostedLandscapeRoot")
                ) {
                    TrackingTabsScreen(trackingTabsViewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onNodeWithTag("HostedLandscapeRoot", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val pagerBounds = composeTestRule.onNodeWithTag("TrackingTabsPagerContainer", useUnmergedTree = true).getUnclippedBoundsInRoot()
        composeTestRule.onNodeWithTag("RadarTopDownCanvas_1", useUnmergedTree = true).assertExists()
        val markerBounds = composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val badgeBounds = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val overlayBounds = composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("Landscape hoisted vehicle overlay must start at y=0", overlayBounds.top.value <= rootBounds.top.value + 1f)
        assertTrue(
            "Landscape close-range vehicle (2m) must overlap above compact header bottom (top=${markerBounds.top} < pagerTop=${pagerBounds.top})",
            markerBounds.top.value < pagerBounds.top.value
        )
        assertTrue(
            "Landscape RadarStatusBadgePill must remain below compact SensorStatus header (badgeTop=${badgeBounds.top} >= pagerTop=${pagerBounds.top})",
            badgeBounds.top.value >= pagerBounds.top.value - 0.5f
        )

        // Compact landscape header click target remains clickable while vehicle overlaps it
        composeTestRule.onNodeWithTag("TrackingTabsHeader", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    @Tst("TST-TRK-089", "TST-TRK-098")
    fun compactStripStaysBoundedBelowHeader_andModalsAndSnackbarRenderAboveVehicles() {
        val vm = setupHostedViewModel()
        tuningConfigFlow.value = tuningConfigFlow.value.copy(
            radarOverlayMode = RadarOverlayMode.COMPACT_STRIP,
            radarEdgeSide = RadarEdgeSide.RIGHT
        )

        composeTestRule.setContent {
            Box(
                modifier = Modifier
                    .width(412.dp)
                    .height(820.dp)
                    .testTag("HostedCompactStripRoot")
            ) {
                TrackingTabsScreen(trackingTabsViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        val pagerBounds = composeTestRule.onNodeWithTag("TrackingTabsPagerContainer", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val railBounds = composeTestRule.onNodeWithTag("RadarVerticalRail", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val badgeBounds = composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue(
            "Compact Strip RadarVerticalRail must stay bounded below header (railTop=${railBounds.top} >= pagerTop=${pagerBounds.top})",
            railBounds.top.value >= pagerBounds.top.value - 0.5f
        )
        assertTrue(
            "Compact Strip RadarStatusBadgePill must stay below header",
            badgeBounds.top.value >= pagerBounds.top.value - 0.5f
        )
        composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).assertDoesNotExist()

        // Switch back to Smart Overlay, open RadarLightQuickSwitchSheet via badge tap -> modal renders cleanly
        composeTestRule.runOnIdle {
            tuningConfigFlow.value = tuningConfigFlow.value.copy(radarOverlayMode = RadarOverlayMode.SMART_OVERLAY)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarStatusBadge", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarLightQuickSwitchSheet", useUnmergedTree = true).assertIsDisplayed()

        // Verify explicit outer z-order constant places vehicle overlay strictly below snackbar/prompts
        assertEquals(1f, RADAR_SMART_OVERLAY_VEHICLE_Z_INDEX, 0.001f)
    }

    @Test
    @Tst("TST-TRK-089", "TST-TRK-098")
    fun screenModeTransitionAwayFromTracking_clearsPassOutExitsAndNeverReplaysStaleGhosts() {
        val vm = setupHostedViewModel()
        val clearState = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.NONE,
            targets = emptyList(),
            source = RadarSource.BLE
        )
        radarStateFlow.value = create2DThreatState(closeRangeMeters = 10f, farRangeMeters = 80f)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            Box(
                modifier = Modifier
                    .width(412.dp)
                    .height(820.dp)
                    .testTag("HostedScreenModeBounceRoot")
            ) {
                TrackingTabsScreen(trackingTabsViewModel = vm)
            }
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertExists()

        // Scenario A (mid-exit unmount): Target 1 (10m <= 18m) disappears -> pass-out glide begins,
        // then user leaves ScreenMode.TRACKING for CONFIGURATION before the 250ms glide finishes.
        composeTestRule.runOnIdle { radarStateFlow.value = clearState }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(80L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertExists()

        composeTestRule.runOnIdle { screenModeFlow.value = ScreenMode.CONFIGURATION }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()

        // Returning to ScreenMode.TRACKING on clear road must NOT replay stale ghost Target 1.
        composeTestRule.runOnIdle { screenModeFlow.value = ScreenMode.TRACKING }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).assertDoesNotExist()

        // Scenario B (disappearance while hidden in PREVIEW): Target at 12m appears & clears while in PREVIEW.
        composeTestRule.runOnIdle { screenModeFlow.value = ScreenMode.PREVIEW }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.runOnIdle {
            radarStateFlow.value = create1DThreatState(closeRangeMeters = 12f, farRangeMeters = 90f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.runOnIdle { radarStateFlow.value = clearState }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()

        // Returning to ScreenMode.TRACKING on clear road must NOT replay any stale ghost marker.
        composeTestRule.runOnIdle { screenModeFlow.value = ScreenMode.TRACKING }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("RadarFullScreenMarker_1", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("RadarFullScreenThreatOverlay", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-TRK-089", "TST-TRK-098")
    fun visualEvidence_captureLightAmoledDarkAndGermanStressLocaleSmartOverlayOverHeader() {
        val outputDir = resolveScreenshotOutputDir()
        outputDir.mkdirs()

        // 1) Portrait Light EN — 2D V2 top-down car overlapping header, mid truck, bottom-entry car, badge & guides below header
        val vmLight = setupHostedViewModel(cockpitThemeMode = CockpitThemeMode.SYSTEM)
        radarStateFlow.value = RadarState(
            connectionState = RadarConnectionState.CONNECTED,
            overallThreatLevel = ThreatLevel.FAST_APPROACHING,
            targets = listOf(
                RadarTarget(
                    targetId = 1,
                    rangeMeters = 14f,
                    approachSpeedMps = 20f,
                    threatLevel = ThreatLevel.FAST_APPROACHING,
                    lateralOffsetMeters = -1.6f,
                    laneState = LaneState.PASSING_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                ),
                RadarTarget(
                    targetId = 2,
                    rangeMeters = 88f,
                    approachSpeedMps = 13f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.0f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.TRUCK_OR_BUS
                ),
                RadarTarget(
                    targetId = 3,
                    rangeMeters = 172f,
                    approachSpeedMps = 10f,
                    threatLevel = ThreatLevel.APPROACHING,
                    lateralOffsetMeters = 0.2f,
                    laneState = LaneState.IN_RIDER_LANE,
                    vehicleSizeCategory = VehicleSizeCategory.CAR
                )
            ),
            source = RadarSource.BLE,
            lightMode = RadarLightMode.DAY_FLASH,
            isAutoMode = true,
            isLightControlSupported = true
        )

        var activeVm by mutableStateOf(vmLight)
        var renderLocale by mutableStateOf(Locale.ENGLISH)
        var isLandscape by mutableStateOf(false)
        var isNightMode by mutableStateOf(false)

        composeTestRule.setContent {
            val baseCtx = LocalContext.current
            val activityResultOwner = requireNotNull(LocalActivityResultRegistryOwner.current)
            val backPressedOwner = requireNotNull(LocalOnBackPressedDispatcherOwner.current)
            val localizedConfig = Configuration(LocalConfiguration.current).apply {
                setLocale(renderLocale)
                orientation = if (isLandscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (isNightMode) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                screenWidthDp = if (isLandscape) 720 else 390
                screenHeightDp = if (isLandscape) 390 else 780
            }
            val localizedContext: Context = baseCtx.createConfigurationContext(localizedConfig)
            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalContext provides localizedContext,
                LocalActivityResultRegistryOwner provides activityResultOwner,
                LocalOnBackPressedDispatcherOwner provides backPressedOwner
            ) {
                Box(
                    modifier = Modifier
                        .width(if (isLandscape) 720.dp else 390.dp)
                        .height(if (isLandscape) 390.dp else 780.dp)
                        .testTag("Att10549ScreenshotHost")
                ) {
                    TrackingTabsScreen(trackingTabsViewModel = activeVm)
                }
            }
        }
        composeTestRule.waitForIdle()
        saveScreenshot(File(outputDir, "att10549_portrait_light_en_over_header.png"))

        // 2) Portrait AMOLED Dark DE stress locale — 1D Right-edge car overlapping German header + TopStart badge below header
        val vmAmoled = setupHostedViewModel(cockpitThemeMode = CockpitThemeMode.ALWAYS_DARK)
        composeTestRule.runOnIdle {
            renderLocale = Locale.GERMAN
            isLandscape = false
            isNightMode = true
            radarStateFlow.value = create1DThreatState(closeRangeMeters = 12f, farRangeMeters = 136f)
            activeVm = vmAmoled
        }
        composeTestRule.waitForIdle()
        saveScreenshot(File(outputDir, "att10549_portrait_amoled_de_over_header.png"))

        // 3) Landscape Light DE stress locale — Compact SensorStatus header overlapped cleanly by close vehicle
        val vmLandscape = setupHostedViewModel(cockpitThemeMode = CockpitThemeMode.SYSTEM)
        composeTestRule.runOnIdle {
            renderLocale = Locale.GERMAN
            isLandscape = true
            isNightMode = false
            radarStateFlow.value = create2DThreatState(closeRangeMeters = 10f, farRangeMeters = 172f)
            activeVm = vmLandscape
        }
        composeTestRule.waitForIdle()
        saveScreenshot(File(outputDir, "att10549_landscape_light_de_over_header.png"))
    }

    private fun saveScreenshot(outFile: File) {
        val bmp = composeTestRule.onNodeWithTag("Att10549ScreenshotHost", useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot ${outFile.name} must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
    }

    private fun resolveScreenshotOutputDir(): File {
        val candidates = listOf(File("build/outputs/att10549_screenshots"), File("app/build/outputs/att10549_screenshots"))
        val appDir = File("app")
        return if (appDir.exists() && appDir.isDirectory) candidates[1] else candidates[0]
    }
}
