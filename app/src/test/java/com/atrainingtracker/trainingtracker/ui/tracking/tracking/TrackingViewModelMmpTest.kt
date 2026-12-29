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
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.tracking.MmpBenchmark
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewsRepository
import io.mockk.clearMocks
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Unit and contract tests for [TrackingViewModel] MMP curve telemetry extraction,
 * automatic MMP filter registration (initial, runtime toggle, late service bind),
 * reactive historical PR benchmark [MutableStateFlow], and zero-tile live curve population
 * conforming to REQ-TRK-058.6, REQ-TRK-058.7, and TST-TRK-058.6/7 (ATT-9719).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingViewModelMmpTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val createdViewModels = mutableListOf<TrackingViewModel>()
    private lateinit var app: Application
    private lateinit var viewModel: TrackingViewModel
    private val trackingViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
    private val banalServiceRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val liveSegmentsRepo = mockk<LiveSegmentsRepository>(relaxed = true)
    private val routesRepo = mockk<RoutesRepository>(relaxed = true)
    private val workoutRepo = mockk<WorkoutRepository>(relaxed = true)

    private val mutationEvents = MutableSharedFlow<WorkoutMutationEvent>(extraBufferCapacity = 16)
    private val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
    private val viewInfoFlow = MutableStateFlow<TrackingViewInfo?>(null)
    private val sensorConfigsFlow = MutableStateFlow(emptyList<com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig>())
    private val sectionDividersFlow = MutableStateFlow(emptyList<com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo>())
    private val activityTypeFlow = MutableStateFlow(ActivityType.BIKE_POWER)
    private val isServiceConnectedFlow = MutableStateFlow(false)

    private val benchmarkPRs = mapOf(
        5 to 600.0,
        60 to 400.0,
        300 to 300.0,
        1200 to 250.0
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = mockk(relaxed = true)
        every { workoutRepo.workoutMutationEvents } returns mutationEvents
        every { workoutRepo.getHistoricalPowerBenchmarks() } returns benchmarkPRs
        every { banalServiceRepo.allFilteredSensorData } returns sensorDataFlow
        every { banalServiceRepo.activityType } returns activityTypeFlow
        every { banalServiceRepo.isServiceConnected } returns isServiceConnectedFlow
        every { trackingViewsRepo.getSensorFieldConfigsForView(1L) } returns sensorConfigsFlow
        every { trackingViewsRepo.getTrackingViewInfoFlow(1L) } returns viewInfoFlow
        every { trackingViewsRepo.getSectionDividersFlow(1L) } returns sectionDividersFlow

        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { vm ->
            runCatching {
                val clearMethod = androidx.lifecycle.ViewModel::class.java
                    .getDeclaredMethod("clear\$lifecycle_viewmodel_release")
                clearMethod.isAccessible = true
                clearMethod.invoke(vm)
            }
        }
        createdViewModels.clear()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): TrackingViewModel = TrackingViewModel(
        application = app,
        trackingViewsRepository = trackingViewsRepo,
        banalServiceRepository = banalServiceRepo,
        liveSegmentsRepository = liveSegmentsRepo,
        routesRepository = routesRepo,
        viewId = 1L,
        defaultDispatcher = testDispatcher,
        workoutRepository = workoutRepo
    ).also { createdViewModels.add(it) }

    private fun createData(sensorType: SensorType, value: Double): FilteredSensorData<Double> {
        return FilteredSensorData(
            sensorType,
            value,
            value.toInt().toString(),
            "PowerMeter",
            FilterType.INSTANTANEOUS,
            1.0
        )
    }

    private fun mmpViewInfo(showMmp: Boolean) = TrackingViewInfo(
        tabViewId = 1L,
        name = "Power+",
        showMap = false,
        showLapButton = false,
        showLiveSegments = false,
        showElevationProfile = false,
        showMmpCurve = showMmp
    )

    @Test
    fun extractMmpCurveData_correctlyExtractsRollingMeansAndPeaks() {
        val sensorDataList = listOf(
            createData(SensorType.POWER, 280.0),
            createData(SensorType.POWER_5S, 520.0),
            createData(SensorType.POWER_1M, 380.0),
            createData(SensorType.POWER_5M, 310.0),
            createData(SensorType.POWER_20M, 260.0),
            createData(SensorType.POWER_PEAK_5S, 650.0),
            createData(SensorType.POWER_PEAK_1M, 410.0),
            createData(SensorType.POWER_PEAK_5M, 320.0),
            createData(SensorType.POWER_PEAK_20M, 270.0)
        )

        val curveData = viewModel.extractMmpCurveData(sensorDataList, benchmarkPRs)

        assertEquals(280.0, curveData.instantaneousPower!!, 0.001)
        assertEquals(520.0, curveData.rollingMeans[5]!!, 0.001)
        assertEquals(380.0, curveData.rollingMeans[60]!!, 0.001)
        assertEquals(310.0, curveData.rollingMeans[300]!!, 0.001)
        assertEquals(260.0, curveData.rollingMeans[1200]!!, 0.001)
        assertEquals(650.0, curveData.peakPowers[5]!!, 0.001)
        assertEquals(410.0, curveData.peakPowers[60]!!, 0.001)
        assertEquals(320.0, curveData.peakPowers[300]!!, 0.001)
        assertEquals(270.0, curveData.peakPowers[1200]!!, 0.001)
        assertEquals(4, curveData.referencePoints.size)
        assertEquals(600.0, curveData.referencePoints[5]!!, 0.001)

        val breakthroughs = curveData.getBreakthroughs()
        assertEquals(4, breakthroughs.size)
        assertEquals(50.0, breakthroughs.first { it.benchmark == MmpBenchmark.SPRINT_5S }.deltaWatts, 0.001)
    }

    @Test
    fun showMmpCurveEnabled_autoRegistersAll8MmpFiltersWithoutManualTilesAndPopulatesCurve() {
        val registered = mutableListOf<FilterData>()
        every { banalServiceRepo.createFilter(capture(registered)) } returns Unit

        // Zero manual MMP tiles in LayoutRowsTable (sensorConfigsFlow is empty)
        viewInfoFlow.value = mmpViewInfo(showMmp = true)

        assertEquals(
            MmpSensorFilterHelper.MMP_SENSOR_TYPES.toSet(),
            registered.map { it.sensorType }.toSet()
        )
        assertTrue(registered.all { it.deviceName == null && it.filterType == FilterType.INSTANTANEOUS && it.filterConstant == 1.0 })

        // Emit live filtered sensor data for all 8 MMP sensors
        sensorDataFlow.value = listOf(
            createData(SensorType.POWER, 240.0),
            createData(SensorType.POWER_5S, 310.0),
            createData(SensorType.POWER_1M, 280.0),
            createData(SensorType.POWER_5M, 255.0),
            createData(SensorType.POWER_20M, 234.0),
            createData(SensorType.POWER_PEAK_5S, 620.0),
            createData(SensorType.POWER_PEAK_1M, 410.0),
            createData(SensorType.POWER_PEAK_5M, 315.0),
            createData(SensorType.POWER_PEAK_20M, 260.0)
        )

        val state = viewModel.uiState.value
        assertTrue(state.showMmpCurve)
        assertTrue("No manual tiles needed", state.fields.isEmpty())
        assertEquals(620.0, state.mmpCurveData.peakPowers[5]!!, 0.001)
        assertEquals(260.0, state.mmpCurveData.peakPowers[1200]!!, 0.001)
        assertEquals(310.0, state.mmpCurveData.rollingMeans[5]!!, 0.001)
        assertEquals(234.0, state.mmpCurveData.rollingMeans[1200]!!, 0.001)
    }

    @Test
    fun onUpdateShowMmpCurve_registersAll8FiltersImmediatelyAtRuntimeAndDelegates() = runTest {
        val registered = mutableListOf<FilterData>()
        every { banalServiceRepo.createFilter(capture(registered)) } returns Unit

        viewModel.onUpdateShowMmpCurve(true)
        coVerify { trackingViewsRepo.updateShowMmpCurve(1L, true) }
        assertEquals(8, registered.size)
        assertEquals(MmpSensorFilterHelper.MMP_SENSOR_TYPES.toSet(), registered.map { it.sensorType }.toSet())

        registered.clear()
        viewModel.onUpdateShowMmpCurve(false)
        coVerify { trackingViewsRepo.updateShowMmpCurve(1L, false) }
        assertTrue("Disabling MMP curve must not register filters", registered.isEmpty())
    }

    @Test
    fun lateServiceBinding_reRegistersMmpFiltersWhenConnectedWhileShowMmpCurveActive() {
        viewInfoFlow.value = mmpViewInfo(showMmp = true)
        clearMocks(banalServiceRepo, answers = false, recordedCalls = true)

        // Simulate late service bind / reconnect
        isServiceConnectedFlow.value = true

        for (sensorType in MmpSensorFilterHelper.MMP_SENSOR_TYPES) {
            verify(atLeast = 1) {
                banalServiceRepo.createFilter(
                    match { it.sensorType == sensorType && it.deviceName == null && it.filterType == FilterType.INSTANTANEOUS }
                )
            }
        }
    }

    @Test
    fun asyncHistoricalPowerBenchmarks_emitReactivelyWithoutUnrelatedSensorTick() {
        val releaseIoLatch = CountDownLatch(1)
        val delayedPRs = mapOf(5 to 710.0, 60 to 440.0, 300 to 330.0, 1200 to 275.0)
        every { workoutRepo.getHistoricalPowerBenchmarks() } answers {
            releaseIoLatch.await(3, TimeUnit.SECONDS)
            delayedPRs
        }

        viewInfoFlow.value = mmpViewInfo(showMmp = true)
        val freshVm = createViewModel()

        // Initial emission occurs while IO is still blocked -> empty PR map
        assertTrue(freshVm.uiState.value.mmpReferencePoints.isEmpty())

        // Release IO load WITHOUT emitting any new sensor tick
        releaseIoLatch.countDown()

        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline && freshVm.uiState.value.mmpReferencePoints != delayedPRs) {
            Thread.sleep(15L)
        }
        assertEquals(delayedPRs, freshVm.uiState.value.mmpReferencePoints)
        assertEquals(delayedPRs, freshVm.uiState.value.mmpCurveData.referencePoints)
    }

    @Test
    fun trackingScreenState_defaultsPreserveInvariants() {
        val state = TrackingScreenState()
        assertFalse(state.showMmpCurve)
        assertNotNull(state.mmpCurveData)
        assertTrue(state.mmpCurveData.peakPowers.isEmpty())
        assertTrue(state.mmpReferencePoints.isEmpty())
    }

    @Test
    fun workoutDeletedMutationEvent_reloadsHistoricalPowerBenchmarksReactively() {
        viewInfoFlow.value = mmpViewInfo(showMmp = true)
        val updatedPRs = mapOf(5 to 450.0, 60 to 350.0)
        every { workoutRepo.getHistoricalPowerBenchmarks() } returns updatedPRs

        assertTrue(mutationEvents.tryEmit(WorkoutMutationEvent.Deleted(workoutId = 42L)))

        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline && viewModel.uiState.value.mmpReferencePoints != updatedPRs) {
            Thread.sleep(15L)
        }
        assertEquals(updatedPRs, viewModel.uiState.value.mmpReferencePoints)
        assertEquals(updatedPRs, viewModel.uiState.value.mmpCurveData.referencePoints)
    }

    @Test
    fun workoutFinalizedBackfillEvent_immediatelyUpdatesUiStateReferencePoints_TST_DAT_052_4() {
        val backfilledPRs = mapOf(5 to 850.0, 60 to 460.0, 300 to 340.0, 1200 to 290.0)
        every { workoutRepo.getHistoricalPowerBenchmarks() } returns backfilledPRs

        assertTrue(mutationEvents.tryEmit(com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent.Finalized(workoutId = -1L)))

        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline && viewModel.uiState.value.mmpReferencePoints != backfilledPRs) {
            Thread.sleep(20L)
        }
        assertEquals(backfilledPRs, viewModel.uiState.value.mmpReferencePoints)
        assertEquals(backfilledPRs, viewModel.uiState.value.mmpCurveData.referencePoints)
    }

    @Test
    fun extractMmpCurveData_deterministicallyPrefersCanonicalBestInstantaneousFilterInEitherOrder() {
        val averagedPower = FilteredSensorData(SensorType.POWER, 200.0, "200", null, FilterType.MOVING_AVERAGE_TIME, 3.0)
        val pinnedPower = FilteredSensorData(SensorType.POWER, 215.0, "215", "Stages", FilterType.INSTANTANEOUS, 1.0)
        val canonicalPower = FilteredSensorData(SensorType.POWER, 285.0, "285", null, FilterType.INSTANTANEOUS, 1.0)

        val smoothed5s = FilteredSensorData(SensorType.POWER_5S, 300.0, "300", null, FilterType.MOVING_AVERAGE_TIME, 10.0)
        val pinned5s = FilteredSensorData(SensorType.POWER_5S, 310.0, "310", "Stages", FilterType.INSTANTANEOUS, 1.0)
        val canonical5s = FilteredSensorData(SensorType.POWER_5S, 520.0, "520", null, FilterType.INSTANTANEOUS, 1.0)

        val pinnedPeak5s = FilteredSensorData(SensorType.POWER_PEAK_5S, 590.0, "590", "Stages", FilterType.INSTANTANEOUS, 1.0)
        val canonicalPeak5s = FilteredSensorData(SensorType.POWER_PEAK_5S, 645.0, "645", null, FilterType.INSTANTANEOUS, 1.0)

        val nonCanonicalFirst = listOf(averagedPower, pinnedPower, canonicalPower, smoothed5s, pinned5s, canonical5s, pinnedPeak5s, canonicalPeak5s)
        val canonicalFirst = nonCanonicalFirst.reversed()

        val resultA = MmpSensorFilterHelper.extractMmpCurveData(nonCanonicalFirst, emptyMap())
        val resultB = MmpSensorFilterHelper.extractMmpCurveData(canonicalFirst, emptyMap())

        for (result in listOf(resultA, resultB)) {
            assertEquals(285.0, result.instantaneousPower!!, 0.001)
            assertEquals(520.0, result.rollingMeans[5]!!, 0.001)
            assertEquals(645.0, result.peakPowers[5]!!, 0.001)
        }

        // Fallback when only non-canonical filters exist
        val fallback = MmpSensorFilterHelper.extractMmpCurveData(listOf(averagedPower, pinned5s, pinnedPeak5s), emptyMap())
        assertEquals(200.0, fallback.instantaneousPower!!, 0.001)
        assertEquals(310.0, fallback.rollingMeans[5]!!, 0.001)
        assertEquals(590.0, fallback.peakPowers[5]!!, 0.001)
    }

    @Test
    fun onUpdateMmpPrReferenceWindow_switchesWindowAndReloadsWindowFilteredBenchmarks_TST_DAT_053_4() {
        val window90d = com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow.LAST_90_DAYS
        val rolling90dPRs = mapOf(5 to 580.0, 60 to 390.0, 300 to 295.0, 1200 to 245.0)
        every { workoutRepo.getHistoricalPowerBenchmarks(window90d) } returns rolling90dPRs
        viewInfoFlow.value = mmpViewInfo(showMmp = true)

        viewModel.onUpdateMmpPrReferenceWindow(window90d)

        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline &&
            viewModel.uiState.value.mmpCurveData.referenceWindow != window90d
        ) {
            Thread.sleep(15L)
        }
        assertEquals(window90d, viewModel.uiState.value.mmpCurveData.referenceWindow)
        assertEquals(rolling90dPRs, viewModel.uiState.value.mmpReferencePoints)
        assertEquals(rolling90dPRs, viewModel.uiState.value.mmpCurveData.referencePoints)
    }
}
