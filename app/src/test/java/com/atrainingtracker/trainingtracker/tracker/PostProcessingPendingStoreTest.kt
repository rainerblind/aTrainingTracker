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

package com.atrainingtracker.trainingtracker.tracker

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator.HostController
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator.PostProcessingRequest
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator.PostProcessingSteps
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingNotificationManager.PostProcessingStage
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.RejectedExecutionException
import kotlin.coroutines.CoroutineContext

/**
 * Robolectric + coroutine durability suite for [PostProcessingPendingStore] and
 * [WorkoutPostProcessingCoordinator] (`REQ-WKO-044.2`, `TST-WKO-044.2`, `ATT-9943`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PostProcessingPendingStoreTest {

    private lateinit var appContext: Application

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        appContext.getSharedPreferences(PostProcessingPendingStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        WorkoutPostProcessingCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        WorkoutPostProcessingCoordinator.resetForTesting()
        appContext.getSharedPreferences(PostProcessingPendingStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sampleRequest(
        workoutId: Long = 501L,
        h10Armed: Boolean = true,
        verityArmed: Boolean = false,
        ertsEnabled: Boolean = true,
        trimToAnchor: MultisportTelemetryAnchor? = MultisportTelemetryAnchor(1_700_000_060_000L, 60, 65, 500.0)
    ) = PostProcessingRequest(
        workoutId = workoutId,
        baseFileName = "2026-11-30_100000",
        h10Armed = h10Armed,
        h10StartMs = 1_700_000_000_000L,
        h10ArmedToken = 99L,
        verityArmed = verityArmed,
        verityStartMs = 0L,
        verityArmedToken = 0L,
        ertsEnabled = ertsEnabled,
        workoutEndMs = 1_700_000_120_000L,
        trimToAnchor = trimToAnchor
    )

    private fun noopHost(onCompleted: (Boolean) -> Unit = {}, onStop: () -> Unit = {}): HostController =
        object : HostController {
            override fun startForegroundHost(context: Context): Boolean = true
            override fun stopForegroundHost(context: Context) { onStop() }
            override fun onStageStarted(
                context: Context,
                stage: PostProcessingStage,
                currentStep: Int,
                totalSteps: Int
            ) {}
            override fun onBatchCompleted(context: Context, hadWarning: Boolean) { onCompleted(hadWarning) }
        }

    @Test
    @Tst("TST-WKO-044.2")
    fun testPendingStore_roundTripAndCorruptKeyEviction_TST_WKO_044_2() {
        val rec = PostProcessingPendingStore.PendingRecord(
            request = sampleRequest(501L),
            deferredExportPending = true,
            syncToHealthConnect = true,
            recoveryAttempts = 1
        )
        PostProcessingPendingStore.save(appContext, rec)

        // Inject corrupted JSON key directly into SharedPreferences
        val prefs = appContext.getSharedPreferences(PostProcessingPendingStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("${PostProcessingPendingStore.KEY_PREFIX}999", "{not-valid-json").commit()

        val loaded = PostProcessingPendingStore.loadAll(appContext)
        assertEquals(1, loaded.size)
        assertEquals(rec, loaded.first())
        assertFalse(
            "Corrupted JSON key must be evicted immediately on loadAll()",
            prefs.contains("${PostProcessingPendingStore.KEY_PREFIX}999")
        )
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testStartupRecovery_oneShotSkipsLiveOwnedEvictsOrphansAndPoisonPills_TST_WKO_044_2() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val replayed = mutableListOf<Long>()

        // 1. Live-owned via markPending (simulating TrackerService mid-finalization) -> MUST NOT duplicate
        WorkoutPostProcessingCoordinator.markPending(appContext, 601L, "live_601")
        // 2. Deleted orphan workout -> MUST be deleted from store
        PostProcessingPendingStore.save(appContext, PostProcessingPendingStore.PendingRecord(sampleRequest(602L)))
        // 3. Poison-pill workout already at MAX_RECOVERY_ATTEMPTS (3) -> MUST be evicted without re-enqueue
        PostProcessingPendingStore.save(
            appContext,
            PostProcessingPendingStore.PendingRecord(
                request = sampleRequest(603L),
                recoveryAttempts = PostProcessingPendingStore.MAX_RECOVERY_ATTEMPTS
            )
        )
        // 4. Legitimate crashed workout (attempts=1) -> MUST recover, increment attempts, clear live BLE, then delete
        PostProcessingPendingStore.save(
            appContext,
            PostProcessingPendingStore.PendingRecord(
                request = sampleRequest(604L, h10Armed = true, trimToAnchor = null),
                deferredExportPending = true,
                syncToHealthConnect = false,
                recoveryAttempts = 1
            )
        )

        var recoveredH10Armed: Boolean? = null
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost()
        WorkoutPostProcessingCoordinator.workoutExistsOverride = { _, id -> id != 602L }
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean {
                recoveredH10Armed = true
                return true
            }
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean {
                replayed.add(workoutId)
                return false
            }
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = false
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }

        WorkoutPostProcessingCoordinator.recoverPendingWorkouts(appContext)
        // Second call in same process (e.g. Activity recreation) must be a one-shot no-op
        WorkoutPostProcessingCoordinator.recoverPendingWorkouts(appContext)
        advanceUntilIdle()

        assertEquals(listOf(604L), replayed)
        assertNull("Cold recovery must clear live-only BLE h10Armed token", recoveredH10Armed)

        val remainingIds = PostProcessingPendingStore.loadAll(appContext).map { it.request.workoutId }
        assertEquals("Only live-owned 601 should remain pending", listOf(601L), remainingIds)
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testCancellationException_retainsDurablePendingEntry_TST_WKO_044_2() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost()
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean {
                throw CancellationException("Process / scope cancelled mid-pipeline")
            }
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }

        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(701L, h10Armed = false, trimToAnchor = null))
        assertTrue(WorkoutPostProcessingCoordinator.deferExportIfPostProcessing(701L, syncToHealthConnect = true))
        advanceUntilIdle()

        val surviving = PostProcessingPendingStore.loadAll(appContext)
        assertEquals(1, surviving.size)
        assertEquals(701L, surviving.first().request.workoutId)
        assertTrue("Deferred export flag must persist across CancellationException", surviving.first().deferredExportPending)
        assertEquals(true, surviving.first().syncToHealthConnect)
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testSynchronousLaunchThrow_resetsIsDrainingAndStopsOrphanedFgs_TST_WKO_044_2() = runTest {
        var stopHostCalls = 0
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost(onStop = { stopHostCalls++ })
        WorkoutPostProcessingCoordinator.dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                throw RejectedExecutionException("Simulated dispatcher rejection")
            }
        }

        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(801L, h10Armed = false, trimToAnchor = null))
        assertEquals("Orphaned FGS must be stopped when launch throws synchronously", 1, stopHostCalls)

        // Switching back to healthy dispatcher must drain cleanly (isDraining was NOT wedged true!)
        val healthyDispatcher = StandardTestDispatcher(testScheduler)
        val processed = mutableListOf<Long>()
        WorkoutPostProcessingCoordinator.dispatcher = healthyDispatcher
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean {
                processed.add(workoutId)
                return true
            }
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }

        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(802L, h10Armed = false, trimToAnchor = null))
        advanceUntilIdle()
        assertEquals(listOf(801L, 802L), processed)
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testArmedStageFalse_flagsWarningWhileDataOptionalHrvErtsFalseDoesNot_TST_WKO_044_2() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val warnings = mutableListOf<Boolean>()
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost(onCompleted = { warnings.add(it) })

        // Case 1: Armed Polar H10 returns false -> MUST surface hadWarning = true
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean = false
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPhysiologyRecompute(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }
        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(901L, h10Armed = true, trimToAnchor = null))
        advanceUntilIdle()
        assertEquals(listOf(true), warnings)

        // Case 2: Unarmed workout where HRV and ERTS return false (HR-less indoor session) -> hadWarning = false
        warnings.clear()
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean = false
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = false
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }
        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(902L, h10Armed = false, trimToAnchor = null))
        advanceUntilIdle()
        assertEquals(listOf(false), warnings)
        assertNotNull(PostProcessingPendingStore.loadAll(appContext))
        assertTrue(PostProcessingPendingStore.loadAll(appContext).isEmpty())
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testRecoveryOfCrashedH10Workout_preservesDeferredPhysiologyRecompute_TST_WKO_044_2() = runTest {
        // Persist an h10Armed workout (simulating process kill after Stage 3 HR physiology was deferred)
        PostProcessingPendingStore.save(
            appContext,
            PostProcessingPendingStore.PendingRecord(
                request = sampleRequest(905L, h10Armed = true, trimToAnchor = null),
                deferredExportPending = false
            )
        )
        WorkoutPostProcessingCoordinator.resetForTesting()
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val physRecomputed = mutableListOf<PostProcessingRequest>()
        var h10BackfillCalled = false
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost()
        WorkoutPostProcessingCoordinator.workoutExistsOverride = { _, _ -> true }
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean {
                h10BackfillCalled = true
                return true
            }
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPhysiologyRecompute(context: Context, request: PostProcessingRequest): Boolean {
                physRecomputed.add(request)
                return true
            }
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }

        WorkoutPostProcessingCoordinator.recoverPendingWorkouts(appContext)
        advanceUntilIdle()

        assertFalse("Cold recovery must keep live BLE h10Armed cleared", h10BackfillCalled)
        assertEquals("Cold recovery must still run deferred physiology recompute", 1, physRecomputed.size)
        assertTrue(physRecomputed.single().physiologyRecomputePending)
        assertTrue(PostProcessingPendingStore.loadAll(appContext).isEmpty())
    }

    @Test
    @Tst("TST-WKO-044.2")
    fun testStoreRmwRaces_savePreservesDeferredExportAndCompletePreventsResurrection_TST_WKO_044_2() = runTest {
        // Race B: markPending + deferExportIfPostProcessing followed by save(deferredExportPending=false)
        WorkoutPostProcessingCoordinator.markPending(appContext, 910L, "2026-11-30_race_b")
        assertTrue(WorkoutPostProcessingCoordinator.deferExportIfPostProcessing(910L, syncToHealthConnect = true))
        PostProcessingPendingStore.save(
            appContext,
            PostProcessingPendingStore.PendingRecord(
                request = sampleRequest(910L, h10Armed = false, trimToAnchor = null),
                deferredExportPending = false,
                syncToHealthConnect = null
            )
        )
        val preserved = PostProcessingPendingStore.loadAll(appContext).single { it.request.workoutId == 910L }
        assertTrue("save() must not clobber already-persisted deferredExportPending", preserved.deferredExportPending)
        assertEquals(true, preserved.syncToHealthConnect)
        PostProcessingPendingStore.remove(appContext, 910L)

        // Race A: once processRequest completes and removes pending_<id>, deferExportIfPostProcessing must return false and never resurrect
        WorkoutPostProcessingCoordinator.resetForTesting()
        val testDispatcher = StandardTestDispatcher(testScheduler)
        WorkoutPostProcessingCoordinator.dispatcher = testDispatcher
        WorkoutPostProcessingCoordinator.hostControllerOverride = noopHost()
        WorkoutPostProcessingCoordinator.stepsOverride = object : PostProcessingSteps {
            override suspend fun runPolarH10Backfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runPolarVerityBackfill(context: Context, request: PostProcessingRequest): Boolean = true
            override suspend fun runHrvRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun runErtsRecompute(context: Context, workoutId: Long): Boolean = true
            override suspend fun reloadWorkout(context: Context, workoutId: Long) {}
            override suspend fun markExportWorkoutFinished(context: Context, baseFileName: String) {}
            override suspend fun loadFreshWorkoutForExport(context: Context, workoutId: Long): WorkoutData? = null
            override suspend fun triggerDeferredExport(context: Context, workoutData: WorkoutData) {}
        }

        WorkoutPostProcessingCoordinator.enqueue(appContext, sampleRequest(911L, h10Armed = false, trimToAnchor = null))
        advanceUntilIdle()
        assertFalse(
            "Post-completion deferExportIfPostProcessing must return false without resurrecting removed store record",
            WorkoutPostProcessingCoordinator.deferExportIfPostProcessing(911L, syncToHealthConnect = true)
        )
        assertTrue(
            "Removed store entry must not be resurrected for duplicate export",
            PostProcessingPendingStore.loadAll(appContext).none { it.request.workoutId == 911L }
        )
    }

    @Test
    @Tst("TST-WKO-041.6")
    fun serializeAndDeserialize_preservesPostTrimSportHintsAndClearTrimAnchorClearsDeferredFlag_TST_WKO_041_6() {
        val original = PostProcessingPendingStore.PendingRecord(
            request = sampleRequest(950L, h10Armed = false).copy(
                banalSportType = com.atrainingtracker.banalservice.BSportType.RUN,
                userSelectedSportType = com.atrainingtracker.banalservice.BSportType.BIKE,
                userSelectedSportTypeId = 4L,
                metadataDeferredToPostTrim = true
            ),
            deferredExportPending = false
        )
        val json = PostProcessingPendingStore.serialize(original)
        val restored = PostProcessingPendingStore.deserialize(json)
        assertNotNull(restored)
        assertEquals(com.atrainingtracker.banalservice.BSportType.RUN, restored!!.request.banalSportType)
        assertEquals(com.atrainingtracker.banalservice.BSportType.BIKE, restored.request.userSelectedSportType)
        assertEquals(4L, restored.request.userSelectedSportTypeId)
        assertTrue(restored.request.metadataDeferredToPostTrim)

        // Legacy JSON without new fields deserializes cleanly to safe defaults
        val legacyJson = """{"workoutId":951,"baseFileName":"legacy_951","h10Armed":false,"verityArmed":false,"ertsEnabled":false}"""
        val legacy = PostProcessingPendingStore.deserialize(legacyJson)
        assertNotNull(legacy)
        assertEquals(com.atrainingtracker.banalservice.BSportType.UNKNOWN, legacy!!.request.banalSportType)
        assertEquals(null, legacy.request.userSelectedSportType)
        assertEquals(-1L, legacy.request.userSelectedSportTypeId)
        assertFalse(legacy.request.metadataDeferredToPostTrim)

        // clearTrimAnchor clears both trimToAnchor and metadataDeferredToPostTrim
        PostProcessingPendingStore.save(appContext, original)
        PostProcessingPendingStore.clearTrimAnchor(appContext, 950L)
        val cleared = PostProcessingPendingStore.loadAll(appContext).single { it.request.workoutId == 950L }
        assertEquals(null, cleared.request.trimToAnchor)
        assertFalse(cleared.request.metadataDeferredToPostTrim)
    }
}
