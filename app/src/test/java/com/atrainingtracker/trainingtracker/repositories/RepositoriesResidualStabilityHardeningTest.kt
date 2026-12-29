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

package com.atrainingtracker.trainingtracker.repositories

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.climbs.ClimbScoringFormula
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Deterministic JVM unit verification for residual `repositories/` stability fixes
 * (`REQ-STB-063.1`–`.4`, `TST-STB-063.1`–`.4`, `ATT-11001`).
 *
 * Enforces zero `Thread.sleep` and zero private-field reflection across all assertions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RepositoriesResidualStabilityHardeningTest {

    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        RoutesRepository.resetForTesting(null)
        FootPodCalibrationSessionCoordinator.resetForTesting()
        BANALServiceRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    @After
    fun tearDown() {
        RoutesRepository.resetForTesting(null)
        FootPodCalibrationSessionCoordinator.resetForTesting()
        BANALServiceRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    // -------------------------------------------------------------------------
    // TST-STB-063.1: RoutesRepository scope handler & uncaught async launch isolation
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-063.1")
    fun routesRepository_scopeHasExceptionHandler_andRefreshAndStravaAsyncIsolateFailures() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mockRoutesDb = mockk<RoutesDatabaseManager>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        val tuningFlow = MutableStateFlow(TuningConfig(climbScoringFormula = ClimbScoringFormula.FIETS))
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true) {
            every { tuningConfigFlow } returns tuningFlow
            coEvery { getTuningConfig() } answers { tuningFlow.value }
        }
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningStore)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        every { mockRoutesDb.pruneExpiredStravaRoutes(any()) } returns 0
        every { mockRoutesDb.getAllRoutes() } returns emptyList()

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getStravaAccessToken() } returns null
        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns null

        val sampleRoute = RouteWithPath(
            summary = RouteSummary(
                id = 7L,
                externalId = "ext-7",
                name = "Recovered Route",
                description = "",
                isSelected = false,
                distance = 5000.0,
                elevationGain = 80.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = emptyList()
        )

        val repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, dispatcher)
        try {
            advanceUntilIdle()

            // 1. repositoryScope installs a CoroutineExceptionHandler and survives uncaught child errors
            assertNotNull(
                "repositoryScope must install a CoroutineExceptionHandler",
                repo.repositoryScope.coroutineContext[CoroutineExceptionHandler]
            )
            val siblingRan = AtomicBoolean(false)
            repo.repositoryScope.launch { throw IllegalStateException("Uncaught child failure") }
            repo.repositoryScope.launch { siblingRan.set(true) }
            advanceUntilIdle()
            assertTrue("SupervisorJob + CoroutineExceptionHandler must keep sibling tasks alive", siblingRan.get())
            assertTrue("repositoryScope must remain active after handled exception", repo.repositoryScope.isActive)
            verify(atLeast = 1) { Log.e(any(), match { it.contains("Uncaught exception") }, any()) }

            // 2. refreshRoutes() isolates SQLiteException and recovers on subsequent refresh
            val sqliteErr = mockk<SQLiteException>(relaxed = true)
            every { mockRoutesDb.getAllRoutes() } throws sqliteErr
            repo.refreshRoutes()
            advanceUntilIdle()
            verify(atLeast = 1) { Log.w(any(), match { it.contains("Failed to refresh routes") }, sqliteErr) }
            assertTrue(repo.allRoutes.value.isEmpty())

            every { mockRoutesDb.getAllRoutes() } returns listOf(sampleRoute)
            repo.refreshRoutes()
            advanceUntilIdle()
            assertEquals(listOf(sampleRoute), repo.allRoutes.value)

            // 3. Formula collector isolates per-emission SQLite failure and stays alive for next formula change
            every { mockRoutesDb.getAllRoutes() } throws sqliteErr
            tuningFlow.value = TuningConfig(climbScoringFormula = ClimbScoringFormula.STRAVA_GARMIN)
            advanceUntilIdle()
            every { mockRoutesDb.getAllRoutes() } returns listOf(sampleRoute)
            tuningFlow.value = TuningConfig(climbScoringFormula = ClimbScoringFormula.FIETS)
            advanceUntilIdle()
            assertEquals(listOf(sampleRoute), repo.allRoutes.value)

            // 4. syncRoutesFromStravaAsync isolates syncRoutesFromStrava() throw, resets isSyncing, invokes onComplete(false)
            val completedResults = mutableListOf<Boolean>()
            every { StravaHelper.getRefreshedAccessToken() } throws IOException("Strava outage")
            repo.syncRoutesFromStravaAsync { completedResults.add(it) }
            advanceUntilIdle()
            assertEquals(listOf(false), completedResults)
            assertFalse("isSyncing must be false after failing async sync", repo.isSyncing.value)
            verify(atLeast = 1) { Log.e(any(), match { it.contains("Failed to sync routes from Strava") }, any()) }

            // 5. syncRoutesFromStravaAsync isolates throwing onComplete callback
            every { StravaHelper.getRefreshedAccessToken() } returns null
            repo.syncRoutesFromStravaAsync { throw IllegalStateException("Caller callback exploded") }
            advanceUntilIdle()
            verify(atLeast = 1) { Log.w(any(), match { it.contains("completion callback") }, any()) }

            // 6. CancellationException propagates cleanly without invoking onComplete or logging sync error
            val cancelledCallbackInvoked = AtomicBoolean(false)
            every { StravaHelper.getRefreshedAccessToken() } throws CancellationException("Sync cancelled")
            repo.syncRoutesFromStravaAsync { cancelledCallbackInvoked.set(true) }
            advanceUntilIdle()
            assertFalse("Cancellation must NOT invoke onComplete", cancelledCallbackInvoked.get())
            assertFalse("isSyncing must reset on cancellation", repo.isSyncing.value)
        } finally {
            repo.cancelScope()
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-063.2: FootPodCalibrationSessionCoordinator managed scope & cancellation
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-063.2")
    fun footPodCoordinator_launchIoTask_usesManagedScopeCancelledByStopObservingWithoutOrphans() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockEquipRepo = mockk<EquipmentRepository>(relaxed = true)
        val dbResolveCount = AtomicInteger(0)

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb
        every { mockDevicesDb.getCalibrationFactor(any()) } answers {
            dbResolveCount.incrementAndGet()
            1.02
        }
        every { mockDevicesDb.isFootPodAutoCalibrateEnabled(any()) } returns true
        every { mockEquipRepo.resolveUniqueActiveRunShoeForDevice(any()) } returns null
        EquipmentRepository.resetForTesting(mockEquipRepo)

        // BANALService.getDeviceManager() safely returns null when no service is running
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } returns mockk(relaxed = true)
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } returns mockk(relaxed = true)
        every { anyConstructed<Intent>().setPackage(any()) } returns mockk(relaxed = true)

        val broadcastCount = AtomicInteger(0)
        val coordinator = FootPodCalibrationSessionCoordinator.getInstance(mockContext)
        coordinator.ioDispatcher = dispatcher
        coordinator.broadcastDispatcher = { _, _ -> broadcastCount.incrementAndGet() }

        // 1. Enqueue multiple tasks WITHOUT startObserving() -> stopObservingAndReset() MUST cancel all of them
        coordinator.syncFactorForDeviceAsync(101L)
        coordinator.syncFactorForDeviceAsync(102L)
        coordinator.syncActiveFactorsAsync()
        coordinator.stopObservingAndReset()
        advanceUntilIdle()

        assertEquals(
            "stopObservingAndReset() must cancel pre-startObserving queued tasks (zero orphan scopes)",
            0,
            dbResolveCount.get()
        )
        assertEquals(0, broadcastCount.get())

        // 2. Calling syncFactorForDeviceAsync WITHOUT startObserving() still executes when not stopped
        coordinator.syncFactorForDeviceAsync(201L)
        advanceUntilIdle()
        assertEquals(1, dbResolveCount.get())
        assertEquals(1, broadcastCount.get())

        // 3. startObserving() -> stopObservingAndReset() -> startObserving() lifecycle restart works cleanly
        coordinator.startObserving()
        coordinator.stopObservingAndReset()
        advanceUntilIdle()
        assertEquals("Cancelled startObserving() must not run queued sync", 1, dbResolveCount.get())

        coordinator.startObserving()
        coordinator.syncFactorForDeviceAsync(202L)
        advanceUntilIdle()
        assertTrue("Restarted coordinator must execute async sync tasks", dbResolveCount.get() >= 2)
        assertTrue("Restarted coordinator must broadcast resolved factors", broadcastCount.get() >= 2)

        coordinator.stopObservingAndReset()
    }

    // -------------------------------------------------------------------------
    // TST-STB-063.3: BANALServiceRepository bindService(false) guarded unbind
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-063.3")
    fun banalServiceRepository_bindServiceFalse_callsGuardedUnbind_andPreservesThrowAndSyncConnect() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        BANALServiceRepository.setDispatcherForTesting(testDispatcher)

        val connSlot = slot<ServiceConnection>()
        val repo = BANALServiceRepository.getInstance(mockContext)
        try {
            // 1. bindService(...) == false calls unbindService(conn) once and rolls back for retry
            every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } returns false
            every { mockContext.unbindService(any<ServiceConnection>()) } just Runs

            repo.bindToBANALService()
            verify(exactly = 1) { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
            verify(exactly = 1) { mockContext.unbindService(connSlot.captured) }

            // 2. Guarded against unattached/Robolectric unbindService IllegalArgumentException; state still rolls back
            every {
                mockContext.unbindService(any<ServiceConnection>())
            } throws IllegalArgumentException("Service not registered")
            repo.acquireForegroundHostBinding()
            verify(exactly = 2) { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
            verify(exactly = 2) { mockContext.unbindService(any<ServiceConnection>()) }

            // Subsequent acquireForegroundHostBinding retries bindService cleanly (lease rolled back)
            every { mockContext.bindService(any<Intent>(), capture(connSlot), any<Int>()) } returns true
            every { mockContext.unbindService(any<ServiceConnection>()) } just Runs
            repo.acquireForegroundHostBinding()
            verify(exactly = 3) { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) }
            repo.releaseForegroundHostBinding()
            verify(exactly = 3) { mockContext.unbindService(any<ServiceConnection>()) }

            // 3. Throwing SecurityException propagates WITHOUT calling unbindService
            every {
                mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>())
            } throws SecurityException("Denied")
            try {
                repo.bindToBANALService()
                fail("Expected SecurityException to propagate")
            } catch (_: SecurityException) {
                // Expected
            }
            verify(exactly = 3) { mockContext.unbindService(any<ServiceConnection>()) }

            // 4. Synchronous re-entrant onServiceConnected returning false retains binding without unbindService
            val mockBinder = mockk<BANALService.BANALServiceComm>(relaxed = true)
            every { mockContext.bindService(any<Intent>(), any<ServiceConnection>(), any<Int>()) } answers {
                secondArg<ServiceConnection>().onServiceConnected(ComponentName("pkg", "cls"), mockBinder)
                false
            }
            repo.bindToBANALService()
            runCurrent()
            assertTrue("Synchronous connect must leave repository connected", repo.isServiceConnected.value)
            verify(exactly = 3) { mockContext.unbindService(any<ServiceConnection>()) }

            repo.forceUnbindFromBANALService()
            runCurrent()
            assertFalse("forceUnbind must disconnect repository", repo.isServiceConnected.value)
            verify(exactly = 4) { mockContext.unbindService(any<ServiceConnection>()) }
        } finally {
            repo.forceUnbindFromBANALService()
            runCurrent()
        }
    }

    // -------------------------------------------------------------------------
    // TST-STB-063.4: TrainingLoadThresholdResolver & KnownLocationsRepository catch narrowing
    // -------------------------------------------------------------------------

    @Test
    @Tst("TST-STB-063.4")
    fun trainingLoadThresholdResolver_logsExceptions_andPropagatesCancellationAndErrors() {
        mockkObject(SettingsDataStore.Companion)
        mockkStatic(SettingsDataStoreJavaHelper::class)
        mockkObject(AthleteMetricsDatabaseManager.Companion)

        // 1. readSettingsFallbacks: Exception logs & degrades; CancellationException & Error propagate
        every { SettingsDataStore.getInstance(any()) } throws IllegalStateException("Store unavailable")
        assertEquals(HrThresholdFallbacks(), TrainingLoadThresholdResolver.readSettingsFallbacks(mockContext))
        verify(atLeast = 1) { Log.w(any(), match { it.contains("HR threshold fallbacks") }, any()) }

        every { SettingsDataStore.getInstance(any()) } throws CancellationException("cancelled")
        assertThrows(CancellationException::class.java) {
            TrainingLoadThresholdResolver.readSettingsFallbacks(mockContext)
        }

        every { SettingsDataStore.getInstance(any()) } throws AssertionError("fatal error")
        assertThrows(AssertionError::class.java) {
            TrainingLoadThresholdResolver.readSettingsFallbacks(mockContext)
        }

        // 2. resolveEffectiveFtpAndWeight: Exception logs & returns 0.0; CancellationException & Error propagate
        every { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(any(), any()) } throws IllegalStateException("FTP fail")
        every { SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(any(), any()) } throws IllegalStateException("Wt fail")
        assertEquals(0.0 to 0.0, TrainingLoadThresholdResolver.resolveEffectiveFtpAndWeight(mockContext, 1000L, null))
        verify(atLeast = 1) { Log.w(any(), match { it.contains("effective FTP") }, any()) }
        verify(atLeast = 1) { Log.w(any(), match { it.contains("effective weight") }, any()) }

        every { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(any(), any()) } throws CancellationException("ftp cancel")
        assertThrows(CancellationException::class.java) {
            TrainingLoadThresholdResolver.resolveEffectiveFtpAndWeight(mockContext, 1000L, null)
        }

        every { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(any(), any()) } returns 250
        every { SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(any(), any()) } throws AssertionError("weight error")
        assertThrows(AssertionError::class.java) {
            TrainingLoadThresholdResolver.resolveEffectiveFtpAndWeight(mockContext, 1000L, null)
        }

        // 3. loadHrMetricEntries (safeQuery): Exception logs & returns empty; CancellationException & Error propagate
        val mockMetricsDb = mockk<AthleteMetricsDatabaseManager>()
        every { mockMetricsDb.getEntriesByType(any()) } throws IllegalStateException("DB read failed")
        val emptyEntries = TrainingLoadThresholdResolver.loadHrMetricEntries(mockMetricsDb)
        assertTrue(emptyEntries.hrRest.isEmpty())
        verify(atLeast = 1) { Log.w(any(), match { it.contains("Failed to query athlete metric") }, any()) }

        every { mockMetricsDb.getEntriesByType(AthleteMetricType.HR_REST_BPM) } throws CancellationException("query cancel")
        assertThrows(CancellationException::class.java) {
            TrainingLoadThresholdResolver.loadHrMetricEntries(mockMetricsDb)
        }

        every { mockMetricsDb.getEntriesByType(AthleteMetricType.HR_REST_BPM) } throws AssertionError("query error")
        assertThrows(AssertionError::class.java) {
            TrainingLoadThresholdResolver.loadHrMetricEntries(mockMetricsDb)
        }

        // 4. resolveAfterEdit: extrema & AthleteMetricsDatabaseManager exceptions log; Cancellation & Error propagate
        val mockSummaries = mockk<WorkoutSummariesDatabaseManager>()
        val oldWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { rpe } returns 4
            every { bSportType } returns BSportType.BIKE
            every { sportId } returns 1L
            every { startTimeS } returns 1_760_000_000L
            every { activeTimeSec } returns 3600L
        }
        val editedWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { rpe } returns 8
            every { bSportType } returns BSportType.BIKE
            every { sportId } returns 1L
            every { startTimeS } returns 1_760_000_000L
            every { activeTimeSec } returns 3600L
        }
        every { SettingsDataStore.getInstance(any()) } throws IllegalStateException("no store")
        every { SettingsDataStoreJavaHelper.resolveEffectiveFtpAt(any(), any()) } returns null
        every { SettingsDataStoreJavaHelper.resolveEffectiveWeightKgAt(any(), any()) } returns 0f
        every { mockSummaries.getExtremaForWorkouts(any()) } throws IllegalStateException("extrema fail")
        every { AthleteMetricsDatabaseManager.getInstance(any()) } throws IllegalStateException("metrics db fail")

        TrainingLoadThresholdResolver.resolveAfterEdit(mockContext, mockSummaries, oldWorkout, editedWorkout)
        verify(atLeast = 1) { Log.w(any(), match { it.contains("Failed to load extrema") }, any()) }
        verify(atLeast = 1) { Log.w(any(), match { it.contains("AthleteMetricsDatabaseManager unavailable") }, any()) }

        every { mockSummaries.getExtremaForWorkouts(any()) } throws CancellationException("extrema cancel")
        assertThrows(CancellationException::class.java) {
            TrainingLoadThresholdResolver.resolveAfterEdit(mockContext, mockSummaries, oldWorkout, editedWorkout)
        }

        every { mockSummaries.getExtremaForWorkouts(any()) } returns emptyList()
        every { AthleteMetricsDatabaseManager.getInstance(any()) } throws AssertionError("metrics fatal")
        assertThrows(AssertionError::class.java) {
            TrainingLoadThresholdResolver.resolveAfterEdit(mockContext, mockSummaries, oldWorkout, editedWorkout)
        }
    }

    @Test
    @Tst("TST-STB-063.4")
    fun knownLocationsRepository_narrowsCatchesToException_logsFailures_andPropagatesCancellationAndErrors() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mockKnownDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val mockElevation = mockk<ElevationService>(relaxed = true)
        every { mockKnownDb.allLocations } returns emptyList()

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        mockkObject(RoutesDatabaseManager.Companion)
        mockkStatic(KnownLocationsDatabaseManager::class)
        every { KnownLocationsDatabaseManager.getInstance(any()) } returns mockKnownDb

        // 1. Recoverable Exception in summariesDbManager & routesDbManager init logs & degrades cleanly
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } throws IllegalStateException("summaries err")
        every { RoutesDatabaseManager.getInstance(any()) } throws IllegalStateException("routes err")
        val degradedRepo = KnownLocationsRepository(
            context = mockContext,
            databaseManager = mockKnownDb,
            elevationService = mockElevation,
            dbDispatcher = dispatcher,
            ioDispatcher = dispatcher
        )
        try {
            advanceUntilIdle()
            verify(atLeast = 1) { Log.w(any(), match { it.contains("WorkoutSummariesDatabaseManager unavailable") }, any()) }
            verify(atLeast = 1) { Log.w(any(), match { it.contains("RoutesDatabaseManager unavailable") }, any()) }
        } finally {
            degradedRepo.cancelScopeForTesting()
        }

        // 2. Error in WorkoutSummariesDatabaseManager.getInstance propagates (never swallowed)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } throws AssertionError("summaries fatal")
        assertThrows(AssertionError::class.java) {
            KnownLocationsRepository(
                context = mockContext,
                databaseManager = mockKnownDb,
                elevationService = mockElevation,
                dbDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )
        }

        // 3. CancellationException in RoutesDatabaseManager.getInstance propagates
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        every { RoutesDatabaseManager.getInstance(any()) } throws CancellationException("routes cancelled")
        assertThrows(CancellationException::class.java) {
            KnownLocationsRepository(
                context = mockContext,
                databaseManager = mockKnownDb,
                elevationService = mockElevation,
                dbDispatcher = dispatcher,
                ioDispatcher = dispatcher
            )
        }

        // 4. getInstance(context): Exception on applicationContext logs & falls back; Error propagates
        every { RoutesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)
        val throwingAppContext = mockk<Context>(relaxed = true)
        every { throwingAppContext.applicationContext } throws IllegalStateException("no app context")
        val instance = KnownLocationsRepository.getInstance(throwingAppContext)
        try {
            verify(atLeast = 1) { Log.w(any(), match { it.contains("applicationContext unavailable") }, any()) }
            assertNotNull(instance)
        } finally {
            KnownLocationsRepository.resetForTesting(null)
        }

        val errorAppContext = mockk<Context>(relaxed = true)
        every { errorAppContext.applicationContext } throws AssertionError("appContext fatal")
        assertThrows(AssertionError::class.java) {
            KnownLocationsRepository.getInstance(errorAppContext)
        }
    }

    private fun <T : Throwable> assertThrows(expected: Class<T>, block: () -> Unit) {
        try {
            block()
            fail("Expected ${expected.simpleName} to be thrown")
        } catch (t: Throwable) {
            if (!expected.isInstance(t)) {
                throw AssertionError("Expected ${expected.simpleName} but caught ${t::class.java.simpleName}", t)
            }
        }
    }
}
