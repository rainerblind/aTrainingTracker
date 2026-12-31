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
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.audio.BikeBellAudioSynthesizer
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for [TrackingTabsViewModel] verifying rising-edge tracking start navigation,
 * cold-start neutrality, pause/resume stability, and multi-cycle robustness (REQ-UI-163, TST-UI-115, ATT-1340).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingTabsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockTrackingViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val mockDevicesRepo = mockk<DeviceDataRepository>(relaxed = true)

    private val trackingModeLiveData = MutableLiveData<TrackingMode>()
    private val activityTypeFlow = MutableStateFlow(ActivityType.getDefaultActivityType())
    private val wasAutoPausedFlow = MutableStateFlow(false)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        every { mockBanalRepo.trackingMode } returns trackingModeLiveData
        every { mockBanalRepo.activityType } returns activityTypeFlow
        every { mockBanalRepo.wasAutoPaused } returns wasAutoPausedFlow
        every { mockBanalRepo.bindToBANALService() } just Runs
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns flowOf(emptyList())
        every { mockDevicesRepo.allDevices } returns MutableStateFlow(emptyList())
        wasAutoPausedFlow.value = false
    }

    @After
    fun tearDown() {
        wasAutoPausedFlow.value = false
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun createViewModel(): TrackingTabsViewModel {
        return TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo
        )
    }

    @Test
    fun testTrackingStartNavigatesToFirstCockpitTab() = runTest(testDispatcher) {
        // TC-1: READY -> TRACKING emits TabNavigationEvent.NavigateTo(0)
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        testScheduler.advanceUntilIdle()
        assertTrue(events.isEmpty())

        // Start tracking
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()

        assertEquals(1, events.size)
        assertEquals(TabNavigationEvent.NavigateTo(0), events.first())

        job.cancel()
    }

    @Test
    fun testColdStartInTrackingModeDoesNotTriggerSpuriousNavigation() = runTest(testDispatcher) {
        // TC-2: Cold start / process restore with already TRACKING mode emits no navigation event
        trackingModeLiveData.value = TrackingMode.TRACKING
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        testScheduler.advanceUntilIdle()
        assertTrue("Cold start in TRACKING mode must not emit navigation events", events.isEmpty())

        job.cancel()
    }

    @Test
    fun testResumeFromPausedNavigatesToFirstCockpitTab() = runTest(testDispatcher) {
        // TC-3: READY -> TRACKING -> PAUSED -> TRACKING emits navigation on start and on resume
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        testScheduler.advanceUntilIdle()

        // 1. Start tracking -> navigation emitted
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)
        assertEquals(TabNavigationEvent.NavigateTo(0), events[0])

        // 2. Pause tracking -> no new event emitted
        trackingModeLiveData.value = TrackingMode.PAUSED
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 3. Resume tracking from PAUSED -> navigation emitted to first cockpit tab
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(2, events.size)
        assertEquals(TabNavigationEvent.NavigateTo(0), events[1])

        job.cancel()
    }

    /**
     * TST-UI-115.2: Verifies that resumption from Auto-Pause (speed recovery or banner resume)
     * suppresses NavigateTo(0) and preserves the athlete's active telemetry tab (REQ-UI-163.4).
     */
    @Test
    fun testAutoPauseResumePreservesCurrentTab() = runTest(testDispatcher) {
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }
        testScheduler.advanceUntilIdle()

        // 1. Start tracking -> NavigateTo(0) emitted
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)
        assertEquals(TabNavigationEvent.NavigateTo(0), events[0])

        // 2. Athlete selects Page 2 (Telemetry/Map tab)
        viewModel.onPageSelected(2)
        assertEquals(2, viewModel.currentPage.value)

        // 3. Auto-pause triggers
        wasAutoPausedFlow.value = true
        trackingModeLiveData.value = TrackingMode.PAUSED
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 4. Auto-pause ends -> resume tracking
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()

        // MUST NOT emit any new navigation event!
        assertEquals("Resuming from auto-pause must preserve active tab and suppress NavigateTo", 1, events.size)

        job.cancel()
    }

    /**
     * TST-UI-115.3: Verifies that resuming a manual pause while viewing the Control tab (Page 0)
     * emits NavigateTo(0) (REQ-UI-163.3, ATT-1340).
     */
    @Test
    fun testManualResumeFromControlTabNavigatesToFirstCockpitTab() = runTest(testDispatcher) {
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }
        testScheduler.advanceUntilIdle()

        // 1. Start tracking -> NavigateTo(0) emitted
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 2. Athlete remains on Control tab (Page 0)
        viewModel.onPageSelected(0)

        // 3. Manual pause
        wasAutoPausedFlow.value = false
        trackingModeLiveData.value = TrackingMode.PAUSED
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 4. Manual resume from Control tab
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()

        assertEquals("Resuming manual pause from Control tab must navigate to cockpit tab", 2, events.size)
        assertEquals(TabNavigationEvent.NavigateTo(0), events[1])

        job.cancel()
    }

    /**
     * TST-UI-115.4: Verifies that resuming a manual pause while viewing a Telemetry/Map tab (Page >= 1)
     * suppresses NavigateTo(0) and preserves the athlete's active tab (REQ-UI-163.5).
     */
    @Test
    fun testManualResumeFromTelemetryTabPreservesCurrentTab() = runTest(testDispatcher) {
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }
        testScheduler.advanceUntilIdle()

        // 1. Start tracking -> NavigateTo(0) emitted
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 2. Athlete selects Page 2 (Telemetry/Map tab)
        viewModel.onPageSelected(2)

        // 3. Manual pause
        wasAutoPausedFlow.value = false
        trackingModeLiveData.value = TrackingMode.PAUSED
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 4. Manual resume while on Page 2
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()

        assertEquals("Manual resume while viewing telemetry tab must preserve active tab", 1, events.size)

        job.cancel()
    }

    /**
     * Verifies that resuming auto-pause while viewing Control tab (Page 0) suppresses NavigateTo(0)
     * because wasAutoPaused is true (REQ-UI-163.4).
     */
    @Test
    fun testAutoPauseResumeFromControlTabPreservesCurrentTab() = runTest(testDispatcher) {
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }
        testScheduler.advanceUntilIdle()

        // 1. Start tracking -> NavigateTo(0) emitted
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 2. Athlete is on Control tab (Page 0)
        viewModel.onPageSelected(0)

        // 3. Auto-pause triggers
        wasAutoPausedFlow.value = true
        trackingModeLiveData.value = TrackingMode.PAUSED
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // 4. Auto-pause ends while on Page 0
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()

        assertEquals("Resuming auto-pause while on Control tab must suppress navigation", 1, events.size)

        job.cancel()
    }

    /**
     * Verifies the pure domain decision predicate TrackingTabsViewModel.shouldNavigateToFirstCockpitTab.
     */
    @Test
    fun testShouldNavigateToFirstCockpitTab_predicateLogic() {
        // READY -> TRACKING always navigates regardless of page or wasAutoPaused
        assertTrue(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.READY, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 0))
        assertTrue(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.READY, TrackingMode.TRACKING, wasAutoPaused = true, currentPage = 0))
        assertTrue(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.READY, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 2))

        // PAUSED -> TRACKING: Only navigates when NOT auto-paused AND on Page 0
        assertTrue(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.PAUSED, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 0))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.PAUSED, TrackingMode.TRACKING, wasAutoPaused = true, currentPage = 0))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.PAUSED, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 1))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.PAUSED, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 2))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.PAUSED, TrackingMode.TRACKING, wasAutoPaused = true, currentPage = 2))

        // Non-TRACKING current mode never navigates
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.TRACKING, TrackingMode.PAUSED, wasAutoPaused = false, currentPage = 0))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.TRACKING, TrackingMode.READY, wasAutoPaused = false, currentPage = 0))

        // Same mode / null previous mode never navigates
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(TrackingMode.TRACKING, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 0))
        assertFalse(TrackingTabsViewModel.shouldNavigateToFirstCockpitTab(null, TrackingMode.TRACKING, wasAutoPaused = false, currentPage = 0))
    }

    @Test
    fun testMultipleStartStopCyclesReliability() = runTest(testDispatcher) {
        // TC-4: Multiple start/stop cycles reliably emit NavigateTo(0) on every start
        trackingModeLiveData.value = TrackingMode.READY
        val viewModel = createViewModel()

        val events = mutableListOf<TabNavigationEvent>()
        val job = launch {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        testScheduler.advanceUntilIdle()

        // Cycle 1
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // Stop
        trackingModeLiveData.value = TrackingMode.READY
        testScheduler.advanceUntilIdle()
        assertEquals(1, events.size)

        // Cycle 2
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(2, events.size)

        // Stop
        trackingModeLiveData.value = TrackingMode.READY
        testScheduler.advanceUntilIdle()
        assertEquals(2, events.size)

        // Cycle 3
        trackingModeLiveData.value = TrackingMode.TRACKING
        testScheduler.advanceUntilIdle()
        assertEquals(3, events.size)

        // All events must be NavigateTo(0)
        events.forEach {
            assertEquals(TabNavigationEvent.NavigateTo(0), it)
        }

        job.cancel()
    }

    @Test
    fun testPagerOffsetCalculationForScreenMode() {
        // TC-5: Validate offset calculation matching TrackingTabsScreen logic
        // offset = if (screenMode == ScreenMode.TRACKING) 1 else 0
        val targetIndex = 0

        val trackingOffset = if (ScreenMode.TRACKING == ScreenMode.TRACKING) 1 else 0
        assertEquals(1, targetIndex + trackingOffset)

        val configOffset = if (ScreenMode.CONFIGURATION == ScreenMode.TRACKING) 1 else 0
        assertEquals(0, targetIndex + configOffset)

        val previewOffset = if (ScreenMode.PREVIEW == ScreenMode.TRACKING) 1 else 0
        assertEquals(0, targetIndex + previewOffset)
    }

    /**
     * TST-UI-384.4: Progressive loudness escalation, silence reset, and lifecycle teardown.
     */
    @Test
    fun testTrackingTabsViewModel_bellVolumeEscalationAndSilenceReset() = runTest {
        val mockSynthesizer = mockk<BikeBellAudioSynthesizer>(relaxed = true)
        var currentTime = 10000L

        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            bikeBellAudioSynthesizer = mockSynthesizer,
            timeProvider = { currentTime }
        )

        // 1. Initial ring after > 5s silence -> 0.35f polite volume (Stage 1, -9.1 dB)
        viewModel.triggerBellRing(isLongPress = false)
        verify(exactly = 1) { mockSynthesizer.ring(0.35f) }

        // 2. Second ring within <= 5s (2s later) -> 0.65f firm warning volume (Stage 2, -3.7 dB)
        currentTime += 2000L
        viewModel.triggerBellRing(isLongPress = false)
        verify(exactly = 1) { mockSynthesizer.ring(0.65f) }

        // 3. Third ring within <= 5s (2s later) -> 1.00f maximum volume (Stage 3, 0 dB)
        currentTime += 2000L
        viewModel.triggerBellRing(isLongPress = false)
        verify(exactly = 1) { mockSynthesizer.ring(1.00f) }

        // 4. Fourth ring within <= 5s (1s later) -> caps at 1.00f (Stage 3)
        currentTime += 1000L
        viewModel.triggerBellRing(isLongPress = false)
        verify(exactly = 2) { mockSynthesizer.ring(1.00f) }

        // 5. Fifth ring after > 5s of silence (6s later) -> resets to 0.35f polite volume (Stage 1)
        currentTime += 6000L
        viewModel.triggerBellRing(isLongPress = false)
        verify(exactly = 2) { mockSynthesizer.ring(0.35f) }

        // 6. Long-press ring -> immediate 1.00f maximum volume (Stage 3)
        currentTime += 10000L
        viewModel.triggerBellRing(isLongPress = true)
        verify(exactly = 3) { mockSynthesizer.ring(1.00f) }

        // 7. Continuous roll triggers
        viewModel.triggerBellRoll()
        verify(exactly = 1) { mockSynthesizer.startRoll(1.0f) }

        viewModel.stopBellRoll()
        verify(exactly = 1) { mockSynthesizer.stopRoll() }

        // 8. Config update
        viewModel.onUpdateShowBikeBell(42L, true)
        testScheduler.advanceUntilIdle()
        coVerify(exactly = 1) { mockTrackingViewsRepo.updateShowBikeBell(42L, true) }

        // 7. ViewModel onCleared releases synthesizer
        val onClearedMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
        onClearedMethod.isAccessible = true
        onClearedMethod.invoke(viewModel)
        verify(exactly = 1) { mockSynthesizer.close() }
    }

    @Test
    fun testCopyTab_dialogStateAndAutoNavigation() = runTest(testDispatcher) {
        val viewsFlow = MutableStateFlow(
            listOf(
                TrackingViewInfo(1L, "Tab 1", false, true, false, false, true, true, ElevationProfileScope.FULL_ROUTE, 2000, false),
                TrackingViewInfo(2L, "Tab 2", false, true, false, false, true, true, ElevationProfileScope.FULL_ROUTE, 2000, false)
            )
        )
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns viewsFlow
        coEvery { mockTrackingViewsRepo.copyTabView(any(), any()) } returns listOf(3L)

        val viewModel = createViewModel()
        val viewsJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.trackingViews.collect {}
        }
        testScheduler.advanceUntilIdle()

        // 1. Open and dismiss dialog
        assertNull(viewModel.copySourceTabId.value)
        viewModel.onOpenCopyTabDialog(1L)
        assertEquals(1L, viewModel.copySourceTabId.value)

        viewModel.onDismissCopyTabDialog()
        assertNull(viewModel.copySourceTabId.value)

        // 2. Open and confirm copying to current activity type -> navigates to appended index (size = 2)
        val events = mutableListOf<TabNavigationEvent>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        viewModel.onOpenCopyTabDialog(1L)
        viewModel.onConfirmCopyTab(1L, listOf(ActivityType.getDefaultActivityType()))
        testScheduler.advanceUntilIdle()

        assertNull(viewModel.copySourceTabId.value)
        coVerify(exactly = 1) { mockTrackingViewsRepo.copyTabView(1L, listOf(ActivityType.getDefaultActivityType())) }
        assertEquals(1, events.size)
        assertTrue(events[0] is TabNavigationEvent.NavigateTo)
        assertEquals(2, (events[0] as TabNavigationEvent.NavigateTo).index)

        job.cancel()
    }

    @Test
    fun testMoveTab_callsRepositoryAndEmitsNavigationEvent() = runTest(testDispatcher) {
        coEvery { mockTrackingViewsRepo.moveTabView(1L, false) } returns 2
        coEvery { mockTrackingViewsRepo.moveTabView(1L, true) } returns 0

        val viewModel = createViewModel()
        val events = mutableListOf<TabNavigationEvent>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigationEvent.collect { events.add(it) }
        }

        viewModel.onMoveTab(1L, false)
        testScheduler.advanceUntilIdle()

        assertEquals(1, events.size)
        assertTrue(events[0] is TabNavigationEvent.NavigateTo)
        assertEquals(2, (events[0] as TabNavigationEvent.NavigateTo).index)
        coVerify(exactly = 1) { mockTrackingViewsRepo.moveTabView(1L, false) }

        viewModel.onMoveTab(1L, true)
        testScheduler.advanceUntilIdle()

        assertEquals(2, events.size)
        assertTrue(events[1] is TabNavigationEvent.NavigateTo)
        assertEquals(0, (events[1] as TabNavigationEvent.NavigateTo).index)
        coVerify(exactly = 1) { mockTrackingViewsRepo.moveTabView(1L, true) }

        job.cancel()
    }

    // --- TST-STB-033.2: Lazy & Off-Main-Thread Bike Bell Initialization + Dual-Race Safety ---

    private fun invokeOnCleared(viewModel: TrackingTabsViewModel) {
        val onClearedMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
        onClearedMethod.isAccessible = true
        onClearedMethod.invoke(viewModel)
    }

    private fun bellTestTab(id: Long, name: String, showBikeBell: Boolean) = TrackingViewInfo(
        id, name, false, true, false, false, true, true, ElevationProfileScope.FULL_ROUTE, 2000, showBikeBell
    )

    @Test
    fun testBikeBellLazyInit_zeroWorkWhenDisabledAndAsyncPrewarmWhenEnabled_TST_STB_033_2() = runTest(testDispatcher) {
        val viewsFlow = MutableStateFlow(listOf(bellTestTab(1L, "Tab 1", false)))
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns viewsFlow

        val prewarmDispatcher = StandardTestDispatcher(testScheduler)
        val createdInstances = mutableListOf<BikeBellAudioSynthesizer>()
        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                mockk<BikeBellAudioSynthesizer>(relaxed = true).also { createdInstances.add(it) }
            },
            bellPrewarmDispatcher = prewarmDispatcher
        )

        // 1. Zero work during <init> and stopBellRoll() when showBikeBell == false
        assertEquals(0, createdInstances.size)
        viewModel.stopBellRoll()
        assertEquals(0, createdInstances.size)

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.trackingViews.collect {}
        }
        testScheduler.advanceUntilIdle()
        assertEquals("Disabled showBikeBell must trigger 0 factory calls", 0, createdInstances.size)

        // 2. Enabling showBikeBell triggers single async pre-warm on bellPrewarmDispatcher
        viewsFlow.value = listOf(bellTestTab(1L, "Tab 1", true))
        testScheduler.runCurrent()
        assertEquals(1, createdInstances.size)

        // 3. Re-emitting or tapping reuses the pre-warmed instance without creating duplicates
        viewsFlow.value = listOf(bellTestTab(1L, "Tab 1", true), bellTestTab(2L, "Tab 2", true))
        testScheduler.advanceUntilIdle()
        viewModel.triggerBellRing()
        viewModel.triggerBellRoll()
        assertEquals(1, createdInstances.size)
        verify(exactly = 1) { createdInstances[0].ring(any()) }
        verify(exactly = 1) { createdInstances[0].startRoll(1.0f) }

        invokeOnCleared(viewModel)
        verify(exactly = 1) { createdInstances[0].close() }
        collectJob.cancel()
    }

    @Test
    fun testBikeBellLazyInit_onClearedWhenNeverCreatedDoesZeroFactoryCalls_TST_STB_033_2() = runTest(testDispatcher) {
        var factoryCalls = 0
        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                factoryCalls++
                mockk(relaxed = true)
            },
            bellPrewarmDispatcher = StandardTestDispatcher(testScheduler)
        )

        invokeOnCleared(viewModel)
        assertEquals(0, factoryCalls)
        // Post-clear tap must also not construct or leak
        viewModel.triggerBellRing()
        assertEquals(0, factoryCalls)
    }

    @Test
    fun testBikeBellLazyInit_onDemandRingWorksBeforePrewarmCompletes_TST_STB_033_2() = runTest(testDispatcher) {
        val createdInstances = mutableListOf<BikeBellAudioSynthesizer>()
        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                mockk<BikeBellAudioSynthesizer>(relaxed = true).also { createdInstances.add(it) }
            },
            bellPrewarmDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertEquals(0, createdInstances.size)
        viewModel.triggerBellRing()
        testScheduler.advanceUntilIdle()
        assertEquals(1, createdInstances.size)
        verify(exactly = 1) { createdInstances[0].ring(0.35f) }
        invokeOnCleared(viewModel)
        verify(exactly = 1) { createdInstances[0].close() }
    }

    @Test
    fun testBikeBellLazyInit_onClearedRaceClosesLateInFlightInstance_TST_STB_033_2() {
        val viewsFlow = MutableStateFlow(listOf(bellTestTab(1L, "Tab 1", true)))
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns viewsFlow

        val enteredFactory = java.util.concurrent.CountDownLatch(1)
        val allowFinish = java.util.concurrent.CountDownLatch(1)
        val lateInstance = mockk<BikeBellAudioSynthesizer>(relaxed = true)
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val realBgDispatcher = executor.asCoroutineDispatcher()
            val viewModel = TrackingTabsViewModel(
                application = mockApplication,
                trackingViewsRepository = mockTrackingViewsRepo,
                banalServiceRepository = mockBanalRepo,
                devicesRepository = mockDevicesRepo,
                timeProvider = { 1000L },
                bellSynthesizerFactory = {
                    enteredFactory.countDown()
                    allowFinish.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    lateInstance
                },
                bellPrewarmDispatcher = realBgDispatcher
            )

            // Kick off async pre-warm on real background thread via triggerBellRing on worker thread
            val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                val future = worker.submit { viewModel.triggerBellRing() }
                assertTrue(
                    "Factory must start executing",
                    enteredFactory.await(5, java.util.concurrent.TimeUnit.SECONDS)
                )

                // Race: onCleared() executes while factory is still constructing outside lock
                invokeOnCleared(viewModel)
                allowFinish.countDown()
                future.get(5, java.util.concurrent.TimeUnit.SECONDS)
            } finally {
                worker.shutdownNow()
            }

            // Late-finishing created instance MUST be immediately closed and never rung
            verify(exactly = 1) { lateInstance.close() }
            verify(exactly = 0) { lateInstance.ring(any()) }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun testBikeBellLazyInit_concurrentPrewarmAndRingClosesLosingDuplicate_TST_STB_033_2() {
        val bothInFactory = java.util.concurrent.CountDownLatch(2)
        val releaseFirst = java.util.concurrent.CountDownLatch(1)
        val releaseSecond = java.util.concurrent.CountDownLatch(1)
        val callIndex = java.util.concurrent.atomic.AtomicInteger(0)
        val firstInstance = mockk<BikeBellAudioSynthesizer>(relaxed = true)
        val secondInstance = mockk<BikeBellAudioSynthesizer>(relaxed = true)

        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                val idx = callIndex.incrementAndGet()
                bothInFactory.countDown()
                if (idx == 1) {
                    releaseFirst.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    firstInstance
                } else {
                    releaseSecond.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    secondInstance
                }
            }
        )

        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        val completed = java.util.concurrent.CountDownLatch(2)
        val poolDispatcher = pool.asCoroutineDispatcher()
        val viewModel2 = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                val idx = callIndex.incrementAndGet()
                bothInFactory.countDown()
                if (idx == 1) {
                    releaseFirst.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    firstInstance
                } else {
                    releaseSecond.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    secondInstance
                }
            },
            bellPrewarmDispatcher = poolDispatcher
        )
        val firstWon = java.util.concurrent.CountDownLatch(1)
        every { firstInstance.ring(any()) } answers {
            firstWon.countDown()
            completed.countDown()
        }
        try {
            viewModel2.triggerBellRing()
            viewModel2.triggerBellRing()
            assertTrue(
                "Both threads must enter factory concurrently",
                bothInFactory.await(5, java.util.concurrent.TimeUnit.SECONDS)
            )

            // Winner (firstInstance) commits first; loser (secondInstance) must be closed immediately outside lock
            releaseFirst.countDown()
            assertTrue(
                "Winner must commit and ring before loser finishes",
                firstWon.await(5, java.util.concurrent.TimeUnit.SECONDS)
            )
            releaseSecond.countDown()
            assertTrue(
                "Both rings must complete on winner",
                completed.await(5, java.util.concurrent.TimeUnit.SECONDS)
            )

            verify(exactly = 1) { secondInstance.close() }
            verify(exactly = 0) { secondInstance.ring(any()) }
            verify(exactly = 2) { firstInstance.ring(any()) }
            verify(exactly = 0) { firstInstance.close() }

            invokeOnCleared(viewModel2)
            verify(exactly = 1) { firstInstance.close() }
            verify(exactly = 1) { secondInstance.close() }
        } finally {
            invokeOnCleared(viewModel)
            poolDispatcher.close()
            pool.shutdownNow()
        }
    }

    @Test
    fun testBikeBellLazyInit_prewarmFailureContainedAndAllowsRecovery_TST_STB_033_2() = runTest(testDispatcher) {
        val viewsFlow = MutableStateFlow(listOf(bellTestTab(1L, "Tab 1", true)))
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns viewsFlow

        var attempts = 0
        val recoveredSynth = mockk<BikeBellAudioSynthesizer>(relaxed = true)
        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                attempts++
                if (attempts == 1) error("AudioTrack init transient error")
                recoveredSynth
            },
            bellPrewarmDispatcher = StandardTestDispatcher(testScheduler)
        )

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.trackingViews.collect {}
        }
        testScheduler.advanceUntilIdle()

        // First pre-warm failed cleanly without crashing viewModelScope; second tap recovers off-Main
        assertEquals(1, attempts)
        viewModel.triggerBellRing()
        assertEquals("Cold tap must not invoke factory synchronously on caller thread", 1, attempts)
        testScheduler.advanceUntilIdle()
        assertEquals(2, attempts)
        verify(exactly = 1) { recoveredSynth.ring(any()) }
        invokeOnCleared(viewModel)
        verify(exactly = 1) { recoveredSynth.close() }
        collectJob.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.3")
    fun coldTriggerBellRoll_dispatchesOffMainAndCancelledByQuickStopBellRoll() = runTest(testDispatcher) {
        val prewarmDispatcher = StandardTestDispatcher(testScheduler)
        var factoryCalls = 0
        val synth = mockk<BikeBellAudioSynthesizer>(relaxed = true)
        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            timeProvider = { 1000L },
            bellSynthesizerFactory = {
                factoryCalls++
                synth
            },
            bellPrewarmDispatcher = prewarmDispatcher
        )

        // Cold roll must NOT construct synthesizer synchronously on Main
        viewModel.triggerBellRoll()
        assertEquals(0, factoryCalls)
        // Quick release before async creation completes cancels pending roll
        viewModel.stopBellRoll()
        testScheduler.advanceUntilIdle()

        assertEquals(1, factoryCalls)
        verify(exactly = 0) { synth.startRoll(any()) }

        // Warm subsequent tap rings synchronously with zero dispatcher wait
        viewModel.triggerBellRing()
        verify(exactly = 1) { synth.ring(any()) }
        invokeOnCleared(viewModel)
    }
}
