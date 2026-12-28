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

package com.atrainingtracker.trainingtracker.ui.branding

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.LifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class LauncherIconManagerTest {

    private lateinit var context: Context
    private lateinit var packageManager: PackageManager
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        packageManager = context.packageManager
    }

    @Test
    fun testFromTierMapping() {
        assertEquals(LauncherIconVariant.STANDARD, LauncherIconVariant.fromTier(SupporterTier.FREE))
        assertEquals(LauncherIconVariant.PIONEER, LauncherIconVariant.fromTier(SupporterTier.PIONEER))
        assertEquals(LauncherIconVariant.BRONZE, LauncherIconVariant.fromTier(SupporterTier.BRONZE))
        assertEquals(LauncherIconVariant.SILVER, LauncherIconVariant.fromTier(SupporterTier.SILVER))
        assertEquals(LauncherIconVariant.GOLD, LauncherIconVariant.fromTier(SupporterTier.GOLD))
        assertEquals(LauncherIconVariant.DIAMOND, LauncherIconVariant.fromTier(SupporterTier.DIAMOND))
        assertEquals(LauncherIconVariant.OPEN_SOURCE, LauncherIconVariant.fromTier(SupporterTier.OPEN_SOURCE))
    }

    @Test
    @Tst("TST-UI-2811.2")
    fun testOpenSourceUnlockMatrix_lockedInPlayAndExcludesPaidIconsInOpenSource_tstUi2811_2() {
        // STANDARD is always unlocked even in Open Source edition
        assertTrue(LauncherIconVariant.STANDARD.isUnlocked(SupporterTier.OPEN_SOURCE, isPioneer = false))
        // OPEN_SOURCE is strictly unlocked only when effectiveTier == OPEN_SOURCE
        assertTrue(LauncherIconVariant.OPEN_SOURCE.isUnlocked(SupporterTier.OPEN_SOURCE, isPioneer = false))
        for (playTier in listOf(
            SupporterTier.FREE,
            SupporterTier.PIONEER,
            SupporterTier.BRONZE,
            SupporterTier.SILVER,
            SupporterTier.GOLD,
            SupporterTier.DIAMOND
        )) {
            assertFalse(
                "OPEN_SOURCE icon must stay locked for Play tier $playTier",
                LauncherIconVariant.OPEN_SOURCE.isUnlocked(playTier, isPioneer = (playTier == SupporterTier.PIONEER))
            )
        }
        // Paid Play icons BRONZE..DIAMOND remain locked when effectiveTier == OPEN_SOURCE despite rank = 6
        for (paidIcon in listOf(
            LauncherIconVariant.BRONZE,
            LauncherIconVariant.SILVER,
            LauncherIconVariant.GOLD,
            LauncherIconVariant.DIAMOND
        )) {
            assertFalse(
                "Paid Play icon $paidIcon must stay locked for OPEN_SOURCE edition",
                paidIcon.isUnlocked(SupporterTier.OPEN_SOURCE, isPioneer = false)
            )
        }
        // PIONEER unlocks for OPEN_SOURCE only if user is genuinely a Pioneer
        assertFalse(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.OPEN_SOURCE, isPioneer = false))
        assertTrue(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.OPEN_SOURCE, isPioneer = true))
    }

    @Test
    fun testUnlockHierarchy() {
        // STANDARD is always unlocked for all tiers
        assertTrue(LauncherIconVariant.STANDARD.isUnlocked(SupporterTier.FREE, isPioneer = false))
        assertTrue(LauncherIconVariant.STANDARD.isUnlocked(SupporterTier.BRONZE, isPioneer = false))

        // PIONEER unlocked only for Pioneers or Diamond
        assertFalse(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.FREE, isPioneer = false))
        assertFalse(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.GOLD, isPioneer = false))
        assertTrue(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.FREE, isPioneer = true))
        assertTrue(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.PIONEER, isPioneer = false))
        assertTrue(LauncherIconVariant.PIONEER.isUnlocked(SupporterTier.DIAMOND, isPioneer = false))

        // Tiered icons unlock based on rank >= tier.rank
        assertFalse(LauncherIconVariant.BRONZE.isUnlocked(SupporterTier.FREE, isPioneer = false))
        assertTrue(LauncherIconVariant.BRONZE.isUnlocked(SupporterTier.BRONZE, isPioneer = false))
        assertTrue(LauncherIconVariant.BRONZE.isUnlocked(SupporterTier.SILVER, isPioneer = false))

        assertFalse(LauncherIconVariant.GOLD.isUnlocked(SupporterTier.SILVER, isPioneer = false))
        assertTrue(LauncherIconVariant.GOLD.isUnlocked(SupporterTier.GOLD, isPioneer = false))
        assertTrue(LauncherIconVariant.GOLD.isUnlocked(SupporterTier.DIAMOND, isPioneer = false))

        assertFalse(LauncherIconVariant.DIAMOND.isUnlocked(SupporterTier.GOLD, isPioneer = false))
        assertTrue(LauncherIconVariant.DIAMOND.isUnlocked(SupporterTier.DIAMOND, isPioneer = false))
    }

    @Test
    fun testApplyLauncherIconEnablesTargetAndDisablesOthersWithDontKillApp() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"

        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        val changed = manager.applyLauncherIcon(LauncherIconVariant.GOLD)
        assertTrue("State should report changed", changed)

        // Verify GOLD is enabled with DONT_KILL_APP
        val goldComponent = ComponentName("com.atrainingtracker", LauncherIconVariant.GOLD.aliasName)
        verify {
            mockPm.setComponentEnabledSetting(
                goldComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }

        // Verify STANDARD is disabled with DONT_KILL_APP
        val standardComponent = ComponentName("com.atrainingtracker", LauncherIconVariant.STANDARD.aliasName)
        verify {
            mockPm.setComponentEnabledSetting(
                standardComponent,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    @Test
    fun testApplyDesiredLauncherIconResolvesFromProFeatureManager() = runTest(testDispatcher) {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.GOLD)

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false }
        )

        val changed = manager.applyDesiredLauncherIcon()
        assertTrue("State should report changed", changed)

        val goldComponent = ComponentName("com.atrainingtracker", LauncherIconVariant.GOLD.aliasName)
        verify {
            mockPm.setComponentEnabledSetting(
                goldComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    @Test
    fun testDeferredActivationSuppressedDuringActiveTracking() = runTest(testDispatcher) {
        var isTracking = true
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.GOLD)

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { isTracking }
        )

        val owner = mockk<LifecycleOwner>()

        // When tracking is active, onStop should NOT dispatch component updates
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()

        verify(exactly = 0) {
            mockPm.setComponentEnabledSetting(any(), any(), any())
        }

        // When tracking is stopped, onStop triggers component updates
        isTracking = false
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        manager.onStop(owner)
        testScheduler.advanceUntilIdle()

        verify(atLeast = 1) {
            mockPm.setComponentEnabledSetting(any(), any(), eq(PackageManager.DONT_KILL_APP))
        }
    }

    @Test
    @Tst("TST-STB-055.1")
    fun testOnStop_defersOffMainWhenAppTaskHasMultipleActivitiesOrForeignTopActivity() = runTest(testDispatcher) {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.PIONEER)

        var taskStackEvaluatedCount = 0
        var externalActivityPresent = true
        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            hasExternalActivityOnTaskStack = {
                taskStackEvaluatedCount++
                externalActivityPresent
            },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        val owner = mockk<LifecycleOwner>()
        manager.onStop(owner)
        // Binder appTasks query must NEVER execute synchronously on Main thread during onStop()
        assertEquals("appTasks check must be deferred off Main thread onto ioDispatcher", 0, taskStackEvaluatedCount)

        testScheduler.advanceUntilIdle()
        assertEquals(1, taskStackEvaluatedCount)
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }

        // Direct verification of defaultHasExternalActivityOnTaskStack helper across all task shapes
        val mockAm = mockk<ActivityManager>()
        val taskContext = mockk<Context>()
        every { taskContext.packageName } returns "com.atrainingtracker"
        every { taskContext.getSystemService(Context.ACTIVITY_SERVICE) } returns mockAm

        // numActivities == 2 (e.g., Settings stacked on our Task) -> true
        val multiTask = mockk<ActivityManager.AppTask>()
        val multiInfo = ActivityManager.RecentTaskInfo().apply {
            numActivities = 2
            topActivity = ComponentName("com.android.settings", "com.android.settings.spa.SpaActivity")
        }
        every { multiTask.taskInfo } returns multiInfo
        every { mockAm.appTasks } returns listOf(multiTask)
        assertTrue(LauncherIconManager.defaultHasExternalActivityOnTaskStack(taskContext))

        // numActivities == 1 but foreign topActivity -> true
        val foreignTask = mockk<ActivityManager.AppTask>()
        val foreignInfo = ActivityManager.RecentTaskInfo().apply {
            numActivities = 1
            topActivity = ComponentName("com.google.android.permissioncontroller", "GrantPermissionsActivity")
        }
        every { foreignTask.taskInfo } returns foreignInfo
        every { mockAm.appTasks } returns listOf(foreignTask)
        assertTrue(LauncherIconManager.defaultHasExternalActivityOnTaskStack(taskContext))

        // Clean single-activity own task -> false
        val ownTask = mockk<ActivityManager.AppTask>()
        val ownInfo = ActivityManager.RecentTaskInfo().apply {
            numActivities = 1
            topActivity = ComponentName("com.atrainingtracker", "com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation")
        }
        every { ownTask.taskInfo } returns ownInfo
        every { mockAm.appTasks } returns listOf(ownTask)
        assertFalse(LauncherIconManager.defaultHasExternalActivityOnTaskStack(taskContext))

        // Real ActivityManager throwing SecurityException -> fail-closed true
        every { mockAm.appTasks } throws SecurityException("OEM restriction")
        assertTrue(LauncherIconManager.defaultHasExternalActivityOnTaskStack(taskContext))

        // Strict unstubbed mock Context (getSystemService throws MockKException) -> false
        assertFalse(LauncherIconManager.defaultHasExternalActivityOnTaskStack(mockContext))
    }

    @Test
    @Tst("TST-STB-055.1")
    fun testExternalNavigationSuppression_defersOnStopAndResetsOnStart() = runTest(testDispatcher) {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.PIONEER)

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            hasExternalActivityOnTaskStack = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        val owner = mockk<LifecycleOwner>()
        manager.suppressNextStopForExternalNavigation()
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }

        // Returning to foreground clears suppression so next clean Home exit executes swap
        manager.onStart(owner)
        assertFalse(manager.isExternalNavigationSuppressed())
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) {
            mockPm.setComponentEnabledSetting(
                ComponentName("com.atrainingtracker", LauncherIconVariant.PIONEER.aliasName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    @Test
    @Tst("TST-STB-055.1")
    fun testChainedActivityResultLaunch_preservesSuppressionAcrossOnResumeAndDefersNextOnStop() = runTest(testDispatcher) {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.PIONEER)

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            hasExternalActivityOnTaskStack = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )
        val owner = mockk<LifecycleOwner>()

        // 1. Initial fine-location detour armed -> host pauses -> ProcessLifecycleOwner.onStop defers
        manager.suppressNextStopForExternalNavigation()
        manager.onHostActivityPaused()
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }

        // 2. Android ActivityThread.performResumeActivity(): onStart -> deliverResults chains bgLocation/Settings -> onResume
        manager.onStart(owner)
        manager.suppressNextStopForExternalNavigation() // armed inside deliverResults() BEFORE onResume()
        manager.onHostActivityResumed() // MUST NOT wipe out ARMED_IN_FOREGROUND!
        assertTrue("Chained ActivityResult launch must survive onResume()", manager.isExternalNavigationSuppressed())

        // 3. Chained Settings/PermissionController pauses host and triggers onStop -> MUST still defer!
        manager.onHostActivityPaused()
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }

        // 4. Non-chained return clears suppression on onResume(), so clean Home exit swaps icon
        manager.onStart(owner)
        manager.onHostActivityResumed()
        assertFalse(manager.isExternalNavigationSuppressed())
        manager.onHostActivityPaused()
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) {
            mockPm.setComponentEnabledSetting(
                ComponentName("com.atrainingtracker", LauncherIconVariant.PIONEER.aliasName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    @Test
    @Tst("TST-STB-055.1")
    fun testOnStop_abortsQueuedCoroutineIfReturnedToForegroundOrProcessStartedOrTracking() = runTest(testDispatcher) {
        var isTracking = false
        var processStarted = false
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val mockProFeatureManager = mockk<ProFeatureManager>()
        every { mockProFeatureManager.effectiveTier } returns MutableStateFlow(SupporterTier.PIONEER)

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockProFeatureManager,
            coroutineScope = this,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { isTracking },
            hasExternalActivityOnTaskStack = { false },
            isProcessLifecycleStartedProvider = { processStarted },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )
        val owner = mockk<LifecycleOwner>()

        // Case A: onStart() fires while IO coroutine is queued -> must abort
        manager.onStop(owner)
        manager.onStart(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }

        // Case B: ProcessLifecycleOwner reports STARTED before IO coroutine executes -> must abort
        processStarted = true
        manager.onStop(owner)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }
        processStarted = false

        // Case C: Tracking flips true before IO coroutine executes -> must abort
        manager.onStop(owner)
        isTracking = true
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }
    }

    @Test
    @Tst("TST-STB-055.2")
    fun testApplyLauncherIcon_enablesTargetStrictlyBeforeDisablingPreviousAlias() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        val changed = manager.applyLauncherIcon(LauncherIconVariant.PIONEER)
        assertTrue(changed)

        val pioneer = ComponentName("com.atrainingtracker", LauncherIconVariant.PIONEER.aliasName)
        val standard = ComponentName("com.atrainingtracker", LauncherIconVariant.STANDARD.aliasName)
        verifyOrder {
            mockPm.setComponentEnabledSetting(
                pioneer,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            mockPm.setComponentEnabledSetting(
                standard,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        // Manifest-default disabled aliases (BRONZE..OPEN_SOURCE) must receive 0 redundant IPC calls
        verify(exactly = 2) { mockPm.setComponentEnabledSetting(any(), any(), any()) }
    }

    @Test
    @Tst("TST-STB-055.2")
    fun testApplyLauncherIcon_defaultStateMatchingPlayAndOpenSourceExecutesZeroIpcCalls() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        // Play flavor default: STANDARD already enabled in manifest -> 0 IPC calls
        val playManager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )
        assertFalse(playManager.applyLauncherIcon(LauncherIconVariant.STANDARD))

        // Open Source flavor default: OPEN_SOURCE already enabled in manifest -> 0 IPC calls
        val ossManager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.OPEN_SOURCE }
        )
        assertFalse(ossManager.applyLauncherIcon(LauncherIconVariant.OPEN_SOURCE))

        verify(exactly = 0) { mockPm.setComponentEnabledSetting(any(), any(), any()) }
    }

    @Test
    @Tst("TST-STB-055.2")
    fun testApplyLauncherIcon_targetEnableFailureDoesNotDisableExistingAlias() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val pioneer = ComponentName("com.atrainingtracker", LauncherIconVariant.PIONEER.aliasName)
        every {
            mockPm.setComponentEnabledSetting(
                pioneer,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        } throws SecurityException("Simulated PM failure")

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        assertFalse(manager.applyLauncherIcon(LauncherIconVariant.PIONEER))
        verify(exactly = 0) {
            mockPm.setComponentEnabledSetting(
                ComponentName("com.atrainingtracker", LauncherIconVariant.STANDARD.aliasName),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                any()
            )
        }
    }

    @Test
    @Tst("TST-STB-056.1")
    fun testApplyLauncherIcon_serializesConcurrentMutationsUnderLock_tstStb056_1() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockPm.getComponentEnabledSetting(any()) } returns PackageManager.COMPONENT_ENABLED_STATE_DEFAULT

        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val callIndex = AtomicInteger(0)

        every { mockPm.setComponentEnabledSetting(any(), any(), any()) } answers {
            val active = inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(active, Math::max)
            if (callIndex.getAndIncrement() == 0) {
                firstEntered.countDown()
                releaseFirst.await(2, TimeUnit.SECONDS)
            }
            inFlight.decrementAndGet()
        }

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        val failure = AtomicReference<Throwable?>(null)
        val t1 = thread {
            runCatching { manager.applyLauncherIcon(LauncherIconVariant.GOLD) }.onFailure { failure.compareAndSet(null, it) }
        }
        assertTrue("First thread should enter PM mutation", firstEntered.await(2, TimeUnit.SECONDS))
        val secondStarted = CountDownLatch(1)
        val t2 = thread {
            secondStarted.countDown()
            runCatching { manager.applyLauncherIcon(LauncherIconVariant.DIAMOND) }.onFailure { failure.compareAndSet(null, it) }
        }
        assertTrue("Second thread should start", secondStarted.await(2, TimeUnit.SECONDS))
        val waitDeadline = System.currentTimeMillis() + 2_000L
        while (t2.state == Thread.State.RUNNABLE && System.currentTimeMillis() < waitDeadline) {
            Thread.yield()
        }
        assertTrue("Second thread should block on PM lock before deadline (state=${t2.state})", t2.state != Thread.State.RUNNABLE)
        releaseFirst.countDown()
        t1.join(3_000)
        t2.join(3_000)

        assertEquals("Unexpected thread failure: ${failure.get()}", null, failure.get())
        assertEquals("Concurrent PM mutations must be strictly serialized", 1, maxInFlight.get())
    }

    @Test
    @Tst("TST-STB-056.1")
    fun testApplyLauncherIcon_propagatesFatalErrorAndCancellationWhileCatchingException_tstStb056_1() {
        val mockPm = mockk<PackageManager>(relaxed = true)
        val mockContext = mockk<Context>()
        every { mockContext.packageManager } returns mockPm
        every { mockContext.packageName } returns "com.atrainingtracker"

        val manager = LauncherIconManager(
            context = mockContext,
            proFeatureManager = mockk(relaxed = true),
            coroutineScope = testScope,
            ioDispatcher = testDispatcher,
            isTrackingProvider = { false },
            defaultManifestVariantProvider = { LauncherIconVariant.STANDARD }
        )

        every { mockPm.getComponentEnabledSetting(any()) } throws SecurityException("non-fatal PM error")
        assertFalse("Non-fatal Exception should return false", manager.applyLauncherIcon(LauncherIconVariant.GOLD))

        every { mockPm.getComponentEnabledSetting(any()) } throws CancellationException("cancelled")
        var cancellationPropagated = false
        try {
            manager.applyLauncherIcon(LauncherIconVariant.GOLD)
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }
        assertTrue("CancellationException must propagate untouched", cancellationPropagated)

        every { mockPm.getComponentEnabledSetting(any()) } throws AssertionError("fatal JVM error")
        var errorPropagated = false
        try {
            manager.applyLauncherIcon(LauncherIconVariant.GOLD)
        } catch (_: AssertionError) {
            errorPropagated = true
        }
        assertTrue("Fatal JVM Error must propagate untouched", errorPropagated)
    }
}
