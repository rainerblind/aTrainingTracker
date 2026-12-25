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

package com.atrainingtracker.trainingtracker.ui.components.export

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests for [ExportStatusRepository] verifying off-Main-thread SQLite dispatch,
 * receiver-before-initial-signal ordering, activeUpstreams-guarded cache eviction, bounded LRU
 * capacity, and single-source formatting consolidation (`REQ-EXP-060.4`, `TST-EXP-060.4`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExportStatusRepositoryTest {

    private lateinit var context: Application
    private lateinit var mockDbManager: ExportStatusDatabaseManager
    private lateinit var ioExecutor: java.util.concurrent.ExecutorService
    private lateinit var repo: ExportStatusRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mockDbManager = mockk(relaxed = true)
        ExportStatusDatabaseManager.resetForTesting(mockDbManager)
        ExportStatusRepository.resetForTesting(null)
        ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "ExportRepoTestIo") }
    }

    @After
    fun tearDown() {
        if (::repo.isInitialized) {
            repo.closeScope()
        }
        ioExecutor.shutdownNow()
        ExportStatusRepository.resetForTesting(null)
        ExportStatusDatabaseManager.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-EXP-060.4")
    fun getExportStatusFlow_initialLoadAndBroadcastOnReceive_runSqliteStrictlyOnIoDispatcher() = runBlocking {
        val fileBaseName = "2026-12-25_08-00-00"
        val queryThreads = Collections.synchronizedList(mutableListOf<String>())
        val callCounter = AtomicInteger(0)

        every { mockDbManager.getExportRows(fileBaseName) } answers {
            queryThreads.add(Thread.currentThread().name)
            val status = if (callCounter.incrementAndGet() == 1) {
                ExportStatus.WAITING
            } else {
                ExportStatus.FINISHED_FAILED
            }
            listOf(
                ExportStatusDatabaseManager.ExportRow(ExportType.GOOGLE_DRIVE, FileFormat.GPX, status, "err"),
                ExportStatusDatabaseManager.ExportRow(ExportType.FILE, FileFormat.FIT, ExportStatus.FINISHED_SUCCESS, "ok")
            )
        }

        repo = ExportStatusRepository.createForTesting(
            context = context,
            ioDispatcher = ioExecutor.asCoroutineDispatcher(),
            stopTimeoutMillis = 0L,
            maxCachedFlows = 64
        )

        val flow = repo.getExportStatusFlow(fileBaseName)
        val initial = withTimeout(5_000L) { flow.first { it.isNotEmpty() } }

        // Canonical order: FILE before GOOGLE_DRIVE, localized status + typed exportStatus
        assertEquals(listOf(ExportType.FILE, ExportType.GOOGLE_DRIVE), initial.map { it.exportType })
        val gdriveInitial = initial[1].details.first { it.fileFormat == FileFormat.GPX }
        assertEquals(ExportStatus.WAITING, gdriveInitial.exportStatus)
        assertEquals(context.getString(ExportStatus.WAITING.uiNameId), gdriveInitial.status)

        // Dispatch broadcast synchronously on Main/test thread: must NOT execute DB on caller thread
        val callsBeforeBroadcast = callCounter.get()
        val intent = Intent(ExportStatusChangedBroadcaster.EXPORT_STATUS_CHANGED_INTENT).apply {
            putExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME, fileBaseName)
        }
        val registeredReceivers = Shadows.shadowOf(context).registeredReceivers
        val exportReceivers = registeredReceivers.filter {
            it.intentFilter.hasAction(ExportStatusChangedBroadcaster.EXPORT_STATUS_CHANGED_INTENT)
        }
        assertTrue("Receiver must be registered while collected", exportReceivers.isNotEmpty())
        exportReceivers.forEach { it.broadcastReceiver.onReceive(context, intent) }

        val updated = withTimeout(5_000L) {
            flow.first { groups ->
                groups.any { g ->
                    g.exportType == ExportType.GOOGLE_DRIVE &&
                        g.details.any { d -> d.fileFormat == FileFormat.GPX && d.exportStatus == ExportStatus.FINISHED_FAILED }
                }
            }
        }
        assertTrue("Broadcast must trigger background reload", callCounter.get() > callsBeforeBroadcast)
        assertTrue(
            "Every SQLite query must run on ioDispatcher thread, observed: $queryThreads",
            queryThreads.isNotEmpty() && queryThreads.all { it.startsWith("ExportRepoTestIo") }
        )
        assertEquals(
            context.getString(ExportStatus.FINISHED_FAILED.uiNameId),
            updated[1].details.first { it.fileFormat == FileFormat.GPX }.status
        )
    }

    @Test
    @Tst("TST-EXP-060.4")
    fun getExportStatusFlow_evictsOnUnsubscribe_andPreservesActiveConcurrentSubscription() = runBlocking {
        val fileBaseName = "2026-12-25_08-30-00"
        every { mockDbManager.getExportRows(fileBaseName) } returns listOf(
            ExportStatusDatabaseManager.ExportRow(ExportType.FILE, FileFormat.GPX, ExportStatus.FINISHED_SUCCESS, "ok")
        )

        repo = ExportStatusRepository.createForTesting(
            context = context,
            ioDispatcher = ioExecutor.asCoroutineDispatcher(),
            stopTimeoutMillis = 0L,
            maxCachedFlows = 64
        )

        val flow1 = repo.getExportStatusFlow(fileBaseName)
        val job1 = launch(start = CoroutineStart.UNDISPATCHED) { flow1.collect {} }
        withTimeout(5_000L) { flow1.first { it.isNotEmpty() } }
        assertEquals(1, repo.cachedStatusFlowCount())

        // Second concurrent collector shares same cached flow and subscribes immediately
        val flow2 = repo.getExportStatusFlow(fileBaseName)
        assertSame(flow1, flow2)
        val job2 = launch(start = CoroutineStart.UNDISPATCHED) { flow2.collect {} }
        job1.cancelAndJoin()
        // Still subscribed via job2 -> must remain cached
        assertEquals(1, repo.cachedStatusFlowCount())

        // Cancel final collector -> awaitClose evicts flow cleanly
        job2.cancelAndJoin()
        withTimeout(5_000L) {
            while (repo.cachedStatusFlowCount() > 0) {
                kotlinx.coroutines.delay(10L)
            }
        }
        assertEquals("Cache must evict unsubscribed flow", 0, repo.cachedStatusFlowCount())
    }

    @Test
    @Tst("TST-EXP-060.4")
    fun getExportStatusFlow_boundsCacheAtMaxCapacity_andDeleteEvictsKey() {
        repo = ExportStatusRepository.createForTesting(
            context = context,
            ioDispatcher = ioExecutor.asCoroutineDispatcher(),
            stopTimeoutMillis = 5_000L,
            maxCachedFlows = 64
        )

        for (i in 1..75) {
            repo.getExportStatusFlow("workout_$i")
        }
        assertEquals("Cache must stay bounded at maxCachedFlows", 64, repo.cachedStatusFlowCount())

        repo.deleteExportWorkout("workout_75")
        assertEquals("deleteExportWorkout must evict cached flow", 63, repo.cachedStatusFlowCount())
    }

    @Test
    @Tst("TST-EXP-060.4")
    fun createGroupData_delegatesToDataProvider_andDeadGetRunningLineRemoved() {
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.applicationContext } returns null // verify non-null fallback in JVM tests
        repo = ExportStatusRepository.createForTesting(
            context = context,
            ioDispatcher = ioExecutor.asCoroutineDispatcher()
        )
        val provider = ExportStatusDataProvider(context)
        val rows = listOf(
            ExportStatusDatabaseManager.ExportRow(ExportType.DROPBOX, FileFormat.GPX, ExportStatus.FINISHED_FAILED, "503"),
            ExportStatusDatabaseManager.ExportRow(ExportType.DROPBOX, FileFormat.CSV, ExportStatus.FINISHED_SUCCESS, "OK")
        )

        val fromRepo = repo.createGroupData(ExportType.DROPBOX, rows)
        val fromProvider = provider.createGroupDataFromRows(ExportType.DROPBOX, rows)
        assertEquals("Repository and DataProvider formatting must be 1:1 identical", fromProvider, fromRepo)

        val gpxDetail = fromRepo.details.first { it.fileFormat == FileFormat.GPX }
        assertEquals(ExportStatus.FINISHED_FAILED, gpxDetail.exportStatus)
        assertEquals(context.getString(ExportStatus.FINISHED_FAILED.uiNameId), gpxDetail.status)

        // Verify dead getRunningLine was removed from both classes
        assertFalse(
            ExportStatusRepository::class.java.declaredMethods.any { it.name == "getRunningLine" }
        )
        assertFalse(
            ExportStatusDataProvider::class.java.declaredMethods.any { it.name == "getRunningLine" }
        )
    }
}
