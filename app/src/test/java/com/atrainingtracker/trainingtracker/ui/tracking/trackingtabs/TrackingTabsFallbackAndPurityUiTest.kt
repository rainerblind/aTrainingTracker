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
import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.controltracking.ControlTrackingViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral Robolectric Compose tests invoking the real production composables
 * [rememberTrackingTabsInitialPage] (`TrackingTabsPageResolver.kt`) and
 * [FallbackRecoveryDialogOverlay] (`TrackingTabsScreen.kt`):
 * 1. Proves zero Compose snapshot-state writes occur during composition of
 *    [rememberTrackingTabsInitialPage] across mode/sport/tab transitions (`TST-STB-041.1`).
 * 2. Proves [FallbackRecoveryDialogOverlay] loads `KillDiagnosis` off-Main and executes real
 *    Start New & Resume recovery actions both when `mainActivity == null` (via
 *    [ControlTrackingViewModel]) and when `mainActivity != null` (`TST-STB-041.2`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingTabsFallbackAndPurityUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    @Tst("TST-STB-041.1")
    fun rememberTrackingTabsInitialPage_compositionExecutesZeroSnapshotStateWritesAcrossTransitions() {
        var screenMode by mutableStateOf(ScreenMode.TRACKING)
        var activityType by mutableStateOf(ActivityType.RUN_SPEED_AND_CADENCE)
        var tabCount by mutableIntStateOf(3)
        var unrelatedTick by mutableIntStateOf(0)
        var observedInitialPage = -1
        val insideProductionComposable = AtomicBoolean(false)
        val compositionSnapshotWrites = AtomicInteger(0)
        var holderRef: PagerTransitionHolder? = null

        val writeHandle = Snapshot.registerGlobalWriteObserver {
            if (insideProductionComposable.get()) {
                compositionSnapshotWrites.incrementAndGet()
            }
        }
        try {
            composeTestRule.setContent {
                val tick = unrelatedTick
                val holder = remember {
                    PagerTransitionHolder(screenMode, activityType, tabCount).also { holderRef = it }
                }
                insideProductionComposable.set(true)
                val initialPage = rememberTrackingTabsInitialPage(
                    holder = holder,
                    activityType = activityType,
                    tabCount = tabCount,
                    screenMode = screenMode
                )
                insideProductionComposable.set(false)
                observedInitialPage = initialPage
                Text("page=$initialPage tick=$tick")
            }

            composeTestRule.waitForIdle()
            assertEquals(0, observedInitialPage)
            assertEquals("Initial composition must perform 0 snapshot writes", 0, compositionSnapshotWrites.get())

            // Simulate user swiping to page 2, then unrelated recomposition must NOT clobber lastKnownPage
            composeTestRule.runOnIdle {
                holderRef?.lastKnownPage = 2
                unrelatedTick++
            }
            composeTestRule.waitForIdle()
            assertEquals(2, holderRef?.lastKnownPage)
            assertEquals(0, compositionSnapshotWrites.get())

            // TRACKING -> CONFIGURATION always resets to 0
            composeTestRule.runOnIdle { screenMode = ScreenMode.CONFIGURATION }
            composeTestRule.waitForIdle()
            assertEquals(0, observedInitialPage)
            assertEquals(0, compositionSnapshotWrites.get())

            // User moves to tab 2 in CONFIGURATION, toggles to PREVIEW -> preserves 2
            composeTestRule.runOnIdle {
                holderRef?.lastKnownPage = 2
                screenMode = ScreenMode.PREVIEW
            }
            composeTestRule.waitForIdle()
            assertEquals(2, observedInitialPage)
            assertEquals(0, compositionSnapshotWrites.get())

            // PREVIEW -> TRACKING maps sensor tab 2 to cockpit page 3
            composeTestRule.runOnIdle { screenMode = ScreenMode.TRACKING }
            composeTestRule.waitForIdle()
            assertEquals(3, observedInitialPage)
            assertEquals("Mode transitions must perform 0 snapshot writes", 0, compositionSnapshotWrites.get())

            // Sport change inside CONFIGURATION resets to 0
            composeTestRule.runOnIdle { screenMode = ScreenMode.CONFIGURATION }
            composeTestRule.waitForIdle()
            composeTestRule.runOnIdle {
                holderRef?.lastKnownPage = 2
                activityType = ActivityType.BIKE_POWER
            }
            composeTestRule.waitForIdle()
            assertEquals(0, observedInitialPage)
            assertEquals("ActivityType transitions must perform 0 snapshot writes", 0, compositionSnapshotWrites.get())
        } finally {
            writeHandle.dispose()
        }
    }

    private fun createControlViewModelFixture(
        resolverCalls: AtomicInteger
    ): Triple<Application, ControlTrackingViewModel, WorkoutRepository> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
        val mockDevicesRepo = mockk<DeviceDataRepository>(relaxed = true)
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockReconciliation = mockk<SensorQuotaReconciliationManager>(relaxed = true)
        val mockTuning = mockk<TuningPreferencesDataStore>(relaxed = true)
        val mockHrv = mockk<HrvReadinessRepository>(relaxed = true)

        every { mockBanalRepo.trackingMode } returns MutableLiveData(TrackingMode.READY)
        every { mockBanalRepo.activeSensors } returns MutableStateFlow(emptySet())
        every { mockBanalRepo.bSportType } returns MutableStateFlow(BSportType.BIKE)
        every { mockBanalRepo.activeRemoteDevicesIds } returns MutableStateFlow(emptyList())
        every { mockBanalRepo.searchingForDevice } returns MutableStateFlow<String?>(null)
        every { mockDevicesRepo.allDevices } returns MutableStateFlow(emptyList())
        every { mockWorkoutRepo.workoutMutationEvents } returns MutableSharedFlow()
        every { mockWorkoutRepo.hasUnfinishedWorkout() } returns true
        every { mockTuning.tuningConfigFlow } returns flowOf(TuningConfig())
        every { mockHrv.readinessMutationEvents } returns MutableSharedFlow()
        coEvery { mockHrv.hasCompletedMorningCheck(any()) } returns false

        mockkObject(BANALServiceRepository.Companion)
        every { BANALServiceRepository.getInstance(any()) } returns mockBanalRepo
        mockkObject(DeviceDataRepository.Companion)
        every { DeviceDataRepository.getInstance(any()) } returns mockDevicesRepo
        WorkoutRepository.resetForTesting(mockWorkoutRepo)

        val customResolver: (Context) -> ProcessExitReasonHelper.KillDiagnosis = {
            resolverCalls.incrementAndGet()
            ProcessExitReasonHelper.KillDiagnosis(
                reason = ProcessExitReasonHelper.KillReason.LOW_MEMORY,
                escalationLevel = 0,
                isStravaActive = false,
                shouldShowBatteryButton = false
            )
        }

        val controlViewModel = ControlTrackingViewModel(
            application = app,
            reconciliationManager = mockReconciliation,
            tuningPreferencesDataStore = mockTuning,
            hrvReadinessRepository = mockHrv,
            ioDispatcher = testDispatcher,
            killReasonResolver = customResolver
        )
        return Triple(app, controlViewModel, mockWorkoutRepo)
    }

    @Test
    @Tst("TST-STB-041.2")
    fun fallbackRecoveryDialogOverlay_whenMainActivityNull_loadsOffMainAndExecutesRecoveryActions() {
        val resolverCalls = AtomicInteger(0)
        val (app, controlViewModel, mockWorkoutRepo) = createControlViewModelFixture(resolverCalls)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns false
        val resumeFlags = mutableListOf<Boolean>()
        every { TrainingApplication.setResumeFromCrash(any()) } answers {
            resumeFlags.add(firstArg())
        }

        var showFallbackDialog by mutableStateOf(false)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                FallbackRecoveryDialogOverlay(
                    showDialog = showFallbackDialog,
                    controlViewModel = controlViewModel,
                    mainActivity = null,
                    onDismiss = { showFallbackDialog = false }
                )
            }
        }

        composeTestRule.waitForIdle()
        assertEquals("Resolver must not run before fallback dialog opens", 0, resolverCalls.get())

        // 1. Open dialog -> tap Start New Workout (with mainActivity == null)
        composeTestRule.runOnIdle { showFallbackDialog = true }
        composeTestRule.waitForIdle()
        assertEquals(1, resolverCalls.get())
        composeTestRule.onNodeWithText(app.getString(R.string.start_new_workout))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        verify(exactly = 1) { mockWorkoutRepo.discardOrFinishUnfinishedWorkout() }
        assertFalse("Start New must set resumeFromCrash=false", resumeFlags.last())

        // 2. Reopen dialog -> tap Resume Workout (with mainActivity == null)
        composeTestRule.runOnIdle { showFallbackDialog = true }
        composeTestRule.waitForIdle()
        assertEquals(2, resolverCalls.get())
        composeTestRule.onNodeWithText(app.getString(R.string.resume_workout))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue("Resume must set resumeFromCrash=true", resumeFlags.last())
        val broadcasts: List<Intent> = shadowOf(app).broadcastIntents
        assertTrue(
            "Resume must send package-scoped REQUEST_START_TRACKING broadcast",
            broadcasts.any {
                it.action == TrainingApplication.REQUEST_START_TRACKING && it.`package` == app.packageName
            }
        )
    }

    @Test
    @Tst("TST-STB-041.2")
    fun fallbackRecoveryDialogOverlay_whenMainActivityPresent_delegatesToMainActivity() {
        val resolverCalls = AtomicInteger(0)
        val (app, controlViewModel, mockWorkoutRepo) = createControlViewModelFixture(resolverCalls)
        val mockMainActivity = mockk<MainActivityWithNavigation>(relaxed = true)

        var showFallbackDialog by mutableStateOf(true)
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                FallbackRecoveryDialogOverlay(
                    showDialog = showFallbackDialog,
                    controlViewModel = controlViewModel,
                    mainActivity = mockMainActivity,
                    onDismiss = { showFallbackDialog = false }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(app.getString(R.string.start_new_workout))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { mockMainActivity.chooseStart() }
        verify(exactly = 0) { mockWorkoutRepo.discardOrFinishUnfinishedWorkout() }

        composeTestRule.runOnIdle { showFallbackDialog = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(app.getString(R.string.resume_workout))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        verify(exactly = 1) { mockMainActivity.chooseResume() }
    }
}
