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
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.LiveSparklineBuffer
import com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ViewSize
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingViewModelLifecycleAndConcurrencyTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val createdViewModels = mutableListOf<TrackingViewModel>()

    private lateinit var app: Application
    private lateinit var trackingViewsRepo: TrackingViewsRepository
    private lateinit var banalServiceRepo: BANALServiceRepository
    private lateinit var liveSegmentsRepo: LiveSegmentsRepository
    private lateinit var routesRepo: RoutesRepository
    private lateinit var workoutRepo: WorkoutRepository

    private val configsFlow = MutableStateFlow<List<SensorFieldConfig>>(emptyList())
    private val sensorDataFlow = MutableStateFlow<List<FilteredSensorData<*>>>(emptyList())
    private val viewInfoFlow = MutableStateFlow<TrackingViewInfo?>(
        TrackingViewInfo(
            tabViewId = 1L,
            name = "Main",
            showMap = false,
            showLapButton = false,
            showLiveSegments = false,
            showElevationProfile = true
        )
    )
    private val dividersFlow = MutableStateFlow<List<SectionDividerInfo>>(emptyList())
    private val activityTypeFlow = MutableStateFlow(ActivityType.BIKE_POWER)
    private val sparklineTickFlow = MutableStateFlow(0L)
    private val wPrimeHeartbeatFlow = MutableStateFlow(0L)
    private val pathPointsFlow = MutableStateFlow<List<PathPoint>>(emptyList())
    private val isServiceConnectedFlow = MutableStateFlow(false)
    private val trackingModeLiveData = MutableLiveData(TrackingMode.READY)
    private val mutationEventsFlow = MutableSharedFlow<WorkoutMutationEvent>(extraBufferCapacity = 16)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = androidx.test.core.app.ApplicationProvider.getApplicationContext()
        trackingViewsRepo = mockk(relaxed = true)
        banalServiceRepo = mockk(relaxed = true)
        liveSegmentsRepo = mockk(relaxed = true)
        routesRepo = mockk(relaxed = true)
        workoutRepo = mockk(relaxed = true)

        every { trackingViewsRepo.getSensorFieldConfigsForView(1L) } returns configsFlow
        every { trackingViewsRepo.getTrackingViewInfoFlow(1L) } returns viewInfoFlow
        every { trackingViewsRepo.getSectionDividersFlow(1L) } returns dividersFlow
        every { banalServiceRepo.allFilteredSensorData } returns sensorDataFlow
        every { banalServiceRepo.activityType } returns activityTypeFlow
        every { banalServiceRepo.sparklineTick } returns sparklineTickFlow
        every { banalServiceRepo.wPrimeTelemetryHeartbeat } returns wPrimeHeartbeatFlow
        every { banalServiceRepo.currentPathPoints } returns pathPointsFlow
        every { banalServiceRepo.isServiceConnected } returns isServiceConnectedFlow
        every { banalServiceRepo.trackingMode } returns trackingModeLiveData
        every { banalServiceRepo.registerSparklineBuffer(any(), any(), any(), any(), any(), any(), any()) } answers {
            LiveSparklineBuffer(secondArg())
        }
        every { banalServiceRepo.resolveHrvDeviceStatus(any()) } returns
            BANALServiceRepository.HrvDeviceStatus(HrvSignalQualityStatus.VALID, null)
        every { workoutRepo.workoutMutationEvents } returns mutationEventsFlow
        every { workoutRepo.getHistoricalPowerBenchmarks() } returns emptyMap()
    }

    @After
    fun tearDown() {
        createdViewModels.forEach(::clearViewModel)
        createdViewModels.clear()
        Dispatchers.resetMain()
    }

    private fun clearViewModel(vm: TrackingViewModel) {
        androidx.lifecycle.ViewModelStore().apply {
            put("vm", vm)
            clear()
        }
    }

    private fun createVm(
        defaultDispatcher: kotlinx.coroutines.CoroutineDispatcher = testDispatcher,
        ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = testDispatcher
    ): TrackingViewModel = TrackingViewModel(
        application = app,
        trackingViewsRepository = trackingViewsRepo,
        banalServiceRepository = banalServiceRepo,
        liveSegmentsRepository = liveSegmentsRepo,
        routesRepository = routesRepo,
        viewId = 1L,
        defaultDispatcher = defaultDispatcher,
        workoutRepository = workoutRepo,
        ioDispatcher = ioDispatcher
    ).also { createdViewModels.add(it) }

    private fun sparklineFieldConfig(id: Long, sensorType: SensorType, showGraph: Boolean = true) = SensorFieldConfig(
        sensorFieldId = id,
        rowNr = 0,
        colNr = id.toInt(),
        sensorType = sensorType,
        sourceDeviceId = -1L,
        sourceDeviceName = null,
        viewSize = ViewSize.NORMAL,
        filterType = FilterType.INSTANTANEOUS,
        filterConstant = 1.0,
        showGraph = showGraph,
        graphHorizonSeconds = 300
    )

    @Test
    @Tst("TST-STB-040.1")
    fun sparklineBuffers_unregisteredOnTileRemovalDisableDeleteAndOnCleared() = runTest {
        configsFlow.value = listOf(
            sparklineFieldConfig(10L, SensorType.HR, showGraph = true),
            sparklineFieldConfig(20L, SensorType.POWER, showGraph = true)
        )
        val vm = createVm()

        // Toggle showGraph off on 10L and remove 20L -> both must unregister
        configsFlow.value = listOf(
            sparklineFieldConfig(10L, SensorType.HR, showGraph = false),
            sparklineFieldConfig(30L, SensorType.CADENCE, showGraph = true)
        )
        verify(atLeast = 1) { banalServiceRepo.removeSparklineBuffer(10L) }
        verify(atLeast = 1) { banalServiceRepo.removeSparklineBuffer(20L) }

        // onCleared() must unregister remaining owned 30L
        clearViewModel(vm)
        verify(atLeast = 1) { banalServiceRepo.removeSparklineBuffer(30L) }
    }

    @Test
    @Tst("TST-STB-040.1")
    fun offScreenTab_isUiActiveFalse_halts1HzPipelinesWhilePreserving0HzSparklineRegistration() = runTest {
        val hrConfig = sparklineFieldConfig(101L, SensorType.HR, showGraph = true)
        configsFlow.value = listOf(hrConfig)
        val vm = createVm()

        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 140.0, "140", null, FilterType.INSTANTANEOUS, 1.0)
        )
        assertEquals("140", vm.uiState.value.fields.single().value)

        // Move tab off-screen
        vm.setUiActive(false)
        assertEquals(0, sensorDataFlow.subscriptionCount.value)
        assertEquals(0, sparklineTickFlow.subscriptionCount.value)
        assertEquals(0, pathPointsFlow.subscriptionCount.value)

        // 1-Hz telemetry and path updates do zero UI work while inactive
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HR, 175.0, "175", null, FilterType.INSTANTANEOUS, 1.0)
        )
        pathPointsFlow.value = listOf(PathPoint(0.0, com.google.android.gms.maps.model.LatLng(48.13, 11.57), 500.0))
        assertEquals("140", vm.uiState.value.fields.single().value)
        assertTrue(vm.uiState.value.pathPoints.isEmpty())

        // 0-Hz config change still registers new sparkline buffer for background accumulation
        configsFlow.value = listOf(hrConfig, sparklineFieldConfig(102L, SensorType.POWER, showGraph = true))
        verify(atLeast = 1) {
            banalServiceRepo.registerSparklineBuffer(102L, 300, SensorType.POWER, FilterType.INSTANTANEOUS, 1.0, null, -1L)
        }

        // Return tab on-screen -> immediately catches up to latest telemetry and path points
        vm.setUiActive(true)
        assertEquals("175", vm.uiState.value.fields.first { it.sensorFieldId == 101L }.value)
        assertEquals(1, vm.uiState.value.pathPoints.size)
    }

    @Test
    @Tst("TST-STB-040.1")
    fun reactiveActivityType_updatesZoneResolutionWithoutConfigReload() = runTest {
        activityTypeFlow.value = ActivityType.RUN_SPEED_AND_CADENCE
        configsFlow.value = listOf(sparklineFieldConfig(201L, SensorType.POWER, showGraph = false))
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.POWER, 260.0, "260", null, FilterType.INSTANTANEOUS, 1.0)
        )
        val vm = createVm()
        val runColor = vm.uiState.value.fields.single().zoneColor

        // Switch activityType to BIKE_POWER without touching configsFlow -> power zones activate reactively
        activityTypeFlow.value = ActivityType.BIKE_POWER
        val bikeColor = vm.uiState.value.fields.single().zoneColor
        assertTrue("Expected zone color to update reactively when activityType changes", runColor != bikeColor)
    }

    @Test
    @Tst("TST-STB-040.1")
    fun structuralKeyEquality_separatesColliding32BitHashes() {
        val vm = createVm()
        val collidingHash = 99999
        val hrField = SensorFieldState(
            configHash = collidingHash,
            sensorFieldId = 1L,
            rowNr = 0,
            colNr = 0,
            viewSize = ViewSize.NORMAL,
            label = "HR",
            filterDescription = "",
            value = "--",
            units = "bpm",
            zoneColor = androidx.compose.ui.graphics.Color.Transparent,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0
        )
        val powerField = hrField.copy(
            sensorFieldId = 2L,
            colNr = 1,
            label = "Power",
            units = "W",
            sensorType = SensorType.POWER
        )

        val applyMethod = TrackingViewModel::class.java.getDeclaredMethod(
            "applySensorData",
            List::class.java,
            List::class.java,
            ActivityType::class.java
        )
        applyMethod.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val updated = applyMethod.invoke(
            vm,
            listOf(hrField, powerField),
            listOf(FilteredSensorData(SensorType.HR, 152.0, "152", null, FilterType.INSTANTANEOUS, 1.0)),
            ActivityType.BIKE_POWER
        ) as List<SensorFieldState>

        assertEquals("152", updated[0].value)
        assertEquals("--", updated[1].value)
    }

    @Test
    @Tst("TST-STB-040.1")
    fun bestSensorHrvArtifactRate_nullDeviceName_gatesWithoutNpeAndCallsProviderOncePerTick() = runTest {
        configsFlow.value = listOf(
            SensorFieldConfig(
                sensorFieldId = 301L,
                rowNr = 0,
                colNr = 0,
                sensorType = SensorType.HRV_DFA_A1,
                sourceDeviceId = -1L,
                sourceDeviceName = null,
                viewSize = ViewSize.NORMAL,
                filterType = FilterType.INSTANTANEOUS,
                filterConstant = 1.0
            )
        )
        every { banalServiceRepo.resolveHrvDeviceStatus(null) } returns
            BANALServiceRepository.HrvDeviceStatus(HrvSignalQualityStatus.VALID, null)
        val vm = createVm()
        io.mockk.clearMocks(banalServiceRepo, answers = false, recordedCalls = true)

        // Emit HRV_ARTIFACT_RATE with deviceName == null ("Best Sensor") -> must NOT throw NPE in ConcurrentHashMap
        sensorDataFlow.value = listOf(
            FilteredSensorData(SensorType.HRV_ARTIFACT_RATE, 25.0, "25", null, FilterType.INSTANTANEOUS, 1.0),
            FilteredSensorData(SensorType.HRV_DFA_A1, null, "--", null, FilterType.INSTANTANEOUS, 1.0)
        )

        val dfaField = vm.uiState.value.fields.single()
        assertTrue("Expected Best Sensor (null deviceName) DFA a1 tile to be artifact-gated", dfaField.isArtifactGated)
        verify(exactly = 1) { banalServiceRepo.resolveHrvDeviceStatus(null) }
    }

    @Test
    @Tst("TST-STB-040.1")
    fun serializedBenchmarksAndCancellationPropagation_useInjectedIoDispatcher() = runTest {
        val ioDispatcher = StandardTestDispatcher(testScheduler)
        val benchmarkCalls = AtomicInteger(0)
        every { workoutRepo.getHistoricalPowerBenchmarks() } answers {
            benchmarkCalls.incrementAndGet()
            mapOf(60 to 350.0)
        }
        val vm = createVm(defaultDispatcher = testDispatcher, ioDispatcher = ioDispatcher)
        assertEquals("Benchmarks must not execute synchronously before ioDispatcher runs", 0, benchmarkCalls.get())

        // Burst multiple mutations before ioDispatcher executes -> CONFLATED channel serializes/coalesces
        mutationEventsFlow.tryEmit(WorkoutMutationEvent.Finalized(1L))
        mutationEventsFlow.tryEmit(WorkoutMutationEvent.Finalized(2L))
        testScheduler.advanceUntilIdle()

        assertTrue("Benchmarks must run on injected ioDispatcher", benchmarkCalls.get() >= 1)
        assertEquals(350.0, vm.uiState.value.mmpReferencePoints[60] ?: 0.0, 0.01)
    }

    @Test
    @Tst("TST-STB-040.1")
    fun refreshHistoricalPowerBenchmarks_rethrowsCancellationException() {
        val vm = createVm()
        every { workoutRepo.getHistoricalPowerBenchmarks() } throws CancellationException("cancelled")
        val method = TrackingViewModel::class.java.getDeclaredMethod(
            "refreshHistoricalPowerBenchmarks",
            com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow::class.java
        )
        method.isAccessible = true
        val thrown = try {
            method.invoke(vm, com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow.ALL_TIME)
            null
        } catch (e: java.lang.reflect.InvocationTargetException) {
            e.targetException
        }
        assertTrue(
            "Expected CancellationException to propagate, got $thrown",
            thrown is CancellationException
        )
    }
}
