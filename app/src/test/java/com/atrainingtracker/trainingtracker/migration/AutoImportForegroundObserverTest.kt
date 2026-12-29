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

package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.oauth.DbxCredential
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests for [AutoImportForegroundObserver] verifying foreground `ON_START` Auto-Import
 * triggering, 15-minute cooldown suppression, idempotent attachment, detach cleanup, and
 * plain-JVM (`SDK_INT == 0`) safety (`REQ-MIG-070.5`, `TST-MIG-070.5`).
 */
class AutoImportForegroundObserverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        AutoImportManager.resetForTesting()
        AutoImportForegroundObserver.resetGlobalForTesting()
    }

    @After
    fun tearDown() {
        AutoImportForegroundObserver.resetGlobalForTesting()
        AutoImportManager.resetForTesting()
        unmockkAll()
    }

    @Test
    @Tst("TST-MIG-070.5")
    fun testOnStartTriggersForegroundSyncAndDetachStopsDelivery() {
        val mockCtx = mockk<Context>(relaxed = true)
        val owner = FakeLifecycleOwner()
        val triggerCount = AtomicInteger(0)

        val observer = AutoImportForegroundObserver(
            appContext = mockCtx,
            onForegroundTrigger = { triggerCount.incrementAndGet() },
            processLifecycleProvider = { owner.lifecycle },
            mainThreadDispatcher = { it.run() }
        )

        // Idempotent double attach registers only once
        observer.attach()
        observer.attach()

        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        assertEquals(0, triggerCount.get())

        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(1, triggerCount.get())

        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals(2, triggerCount.get())

        observer.detach()
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertEquals("Detached observer must not trigger again", 2, triggerCount.get())
    }

    @Test
    @Tst("TST-MIG-070.5")
    fun testForegroundResumeHonors15MinuteCooldownEndToEnd() {
        val cacheDir = tempFolder.newFolder("cache")
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.applicationContext } returns mockCtx
        every { mockCtx.cacheDir } returns cacheDir
        every { mockCtx.noBackupFilesDir } returns tempFolder.newFolder("nobackup")

        mockkStatic(TrainingApplication::class)
        var lastSyncTime = 1_000_000L
        var nowMs = lastSyncTime + AutoImportManager.COOLDOWN_MILLIS + 1_000L

        every { TrainingApplication.isAutoImportEnabled() } returns true
        every { TrainingApplication.isAutoImportDropboxEnabled() } returns true
        every { TrainingApplication.isAutoImportGoogleDriveEnabled() } returns false
        every { TrainingApplication.uploadToDropbox() } returns true
        every { TrainingApplication.readDropboxCredential() } returns mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.getAutoImportFormat() } returns "fit"
        every { TrainingApplication.isSyncImportedWorkoutsToHealthConnect() } returns false
        every { TrainingApplication.uploadImportedWorkoutsToStrava() } returns false
        every { TrainingApplication.getAutoImportLastSyncTime() } answers { lastSyncTime }
        every { TrainingApplication.setAutoImportLastSyncTime(any()) } answers { lastSyncTime = firstArg() }
        every { TrainingApplication.setAutoImportLastSyncResult(any()) } just Runs
        every { TrainingApplication.getDropboxAccountEmail() } returns "athlete@example.com"
        every { TrainingApplication.getGoogleDriveAccountEmail() } returns null

        val syncCalls = AtomicInteger(0)
        val firstSyncDone = CountDownLatch(1)
        AutoImportManager.clockProvider = { nowMs }
        AutoImportManager.snapshotProvider = { ExistingWorkoutsSnapshot() }
        AutoImportManager.dropboxIncrementalLister = { _, _, _ ->
            syncCalls.incrementAndGet()
            firstSyncDone.countDown()
            AutoImportManager.SourceIncrementalBatch(emptyList(), isComplete = true)
        }

        val owner = FakeLifecycleOwner()
        val observer = AutoImportForegroundObserver(
            appContext = mockCtx,
            onForegroundTrigger = { AutoImportManager.triggerSyncIfNeeded(it) },
            processLifecycleProvider = { owner.lifecycle },
            mainThreadDispatcher = { it.run() }
        )
        observer.attach()

        // 1. >15 min elapsed -> fires automatically on ON_START
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertTrue("Expected foreground Auto-Import to fire", firstSyncDone.await(5, TimeUnit.SECONDS))
        // Wait briefly for syncIncremental finally block to release isSyncingState
        val deadline = System.currentTimeMillis() + 2_000L
        while (AutoImportManager.isSyncing() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L)
        }
        assertEquals(1, syncCalls.get())

        // 2. Immediate foreground return within 15-min cooldown -> suppressed
        nowMs += 60_000L
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        assertFalse(AutoImportManager.isSyncing())
        assertEquals(1, syncCalls.get())
    }

    @Test
    @Tst("TST-MIG-070.5")
    fun testAttachGlobalNoOpsSafelyOnPlainJvmSdkIntZero() {
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.applicationContext } returns mockCtx
        AutoImportForegroundObserver.attachGlobal(mockCtx)
        AutoImportForegroundObserver.resetGlobalForTesting()
    }
}
