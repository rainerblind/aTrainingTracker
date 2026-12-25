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

import android.Manifest
import android.app.Application
import android.app.Notification
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests for [ExportNotificationManager] covering Google Drive ordering, Android 9-12
 * POST_NOTIFICATIONS gating, activeExports/sequenceState eviction, lock-free single-query I/O,
 * out-of-order concurrent overwrite reconciliation, and DEBUG log gating
 * (`REQ-EXP-060.2`, `REQ-EXP-060.3`, `TST-EXP-060.2`, `TST-EXP-060.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ExportNotificationManagerTest {

    private lateinit var context: Application
    private lateinit var mockNotificationManager: NotificationManagerCompat
    private lateinit var mockDbManager: ExportStatusDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mockNotificationManager = mockk(relaxed = true)
        mockDbManager = mockk(relaxed = true)
        ExportStatusDatabaseManager.resetForTesting(mockDbManager)
        ExportStatusRepository.resetForTesting(null)
        ExportNotificationManager.resetForTesting(null)
    }

    @After
    fun tearDown() {
        ExportNotificationManager.resetForTesting(null)
        ExportStatusRepository.resetForTesting(null)
        ExportStatusDatabaseManager.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-EXP-060.2")
    fun orderedExportTypes_includesGoogleDriveBetweenDropboxAndCommunity() {
        assertEquals(
            listOf(ExportType.FILE, ExportType.DROPBOX, ExportType.GOOGLE_DRIVE, ExportType.COMMUNITY),
            ExportNotificationManager.ORDERED_EXPORT_TYPES
        )
    }

    @Test
    @Tst("TST-EXP-060.2")
    fun isMissingPermission_api28To32ReturnsFalseWhenDenied_api33PlusEnforcesGrant() {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val manager = ExportNotificationManager.createForTesting(
            context = context,
            notificationManager = mockNotificationManager,
            debugEnabled = false
        )

        assertFalse("API 28 must not require POST_NOTIFICATIONS", manager.isMissingPermission(Build.VERSION_CODES.P))
        assertFalse("API 30 must not require POST_NOTIFICATIONS", manager.isMissingPermission(Build.VERSION_CODES.R))
        assertFalse("API 32 must not require POST_NOTIFICATIONS", manager.isMissingPermission(Build.VERSION_CODES.S_V2))
        assertTrue("API 33 must deny when POST_NOTIFICATIONS missing", manager.isMissingPermission(Build.VERSION_CODES.TIRAMISU))
        assertTrue("API 34 must deny when POST_NOTIFICATIONS missing", manager.isMissingPermission(Build.VERSION_CODES.UPSIDE_DOWN_CAKE))

        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse("API 33 must allow when POST_NOTIFICATIONS granted", manager.isMissingPermission(Build.VERSION_CODES.TIRAMISU))
    }

    @Test
    @Tst("TST-EXP-060.2")
    fun updateNotification_postsGoogleDriveGroupOnApi30EvenWhenPostNotificationsDenied() {
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val fileBaseName = "2026-12-25_09-00-00"
        every { mockDbManager.getExportRows(fileBaseName) } returns listOf(
            ExportStatusDatabaseManager.ExportRow(
                ExportType.GOOGLE_DRIVE,
                FileFormat.FIT,
                ExportStatus.PROCESSING,
                "Uploading..."
            )
        )

        val manager = ExportNotificationManager.createForTesting(
            context = context,
            notificationManager = mockNotificationManager,
            sdkIntProvider = { Build.VERSION_CODES.R },
            debugEnabled = false
        )

        val captured = slot<Notification>()
        every { mockNotificationManager.notify(any(), capture(captured)) } returns Unit

        val info = ExportInfo(fileBaseName, FileFormat.FIT, ExportType.GOOGLE_DRIVE)
        manager.updateNotification(info, isFinished = false)

        verify(exactly = 1) { mockNotificationManager.notify(fileBaseName.hashCode(), any()) }
        verify(exactly = 1) { mockDbManager.getExportRows(fileBaseName) }
        val expectedText = context.getString(
            R.string.export_notification__summary__in_progress_to,
            context.getString(ExportType.GOOGLE_DRIVE.uiId)
        )
        assertEquals(expectedText, captured.captured.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue((captured.captured.flags and Notification.FLAG_ONGOING_EVENT) != 0)
    }

    @Test
    @Tst("TST-EXP-060.3")
    fun updateNotification_evictsFinishedWorkout_preservesFinishedSummary_andExecutesDbAndNotifyLockFree() {
        val fileBaseName = "2026-12-25_10-00-00"
        val heldLockDuringDb = AtomicBoolean(false)
        val heldLockDuringNotify = AtomicBoolean(false)

        val manager = ExportNotificationManager.createForTesting(
            context = context,
            notificationManager = mockNotificationManager,
            sdkIntProvider = { Build.VERSION_CODES.R },
            debugEnabled = false
        )

        every { mockDbManager.getExportRows(fileBaseName) } answers {
            if (manager.isHoldingStateLock()) heldLockDuringDb.set(true)
            listOf(
                ExportStatusDatabaseManager.ExportRow(
                    ExportType.DROPBOX,
                    FileFormat.GPX,
                    ExportStatus.FINISHED_SUCCESS,
                    "OK"
                )
            )
        }

        val posted = mutableListOf<Notification>()
        every { mockNotificationManager.notify(any(), any()) } answers {
            if (manager.isHoldingStateLock()) heldLockDuringNotify.set(true)
            posted.add(secondArg())
        }

        val info = ExportInfo(fileBaseName, FileFormat.GPX, ExportType.DROPBOX)
        manager.updateNotification(info, isFinished = false)
        assertEquals(1, manager.activeExportCount())
        assertEquals(0, manager.sequenceStateCount())

        manager.updateNotification(info, isFinished = true)
        assertEquals("Completed workout must be evicted from activeExports", 0, manager.activeExportCount())
        assertEquals("sequenceStates must be evicted once inFlight == 0", 0, manager.sequenceStateCount())
        assertFalse("stateLock must NOT be held during SQLite read", heldLockDuringDb.get())
        assertFalse("stateLock must NOT be held during NotificationManager.notify", heldLockDuringNotify.get())
        verify(exactly = 2) { mockDbManager.getExportRows(fileBaseName) } // 1 query per notification (not 4)

        val finalNotification = posted.last()
        assertEquals(
            context.getString(R.string.export_notification__summary__finished),
            finalNotification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        )
        assertEquals(0, finalNotification.flags and Notification.FLAG_ONGOING_EVENT)
        assertTrue((finalNotification.flags and Notification.FLAG_AUTO_CANCEL) != 0)
    }

    @Test
    @Tst("TST-EXP-060.3")
    fun updateNotification_outOfOrderConcurrentStartAfterFinish_reconcilesToFinishedNotification() {
        val fileBaseName = "2026-12-25_11-00-00"
        every { mockDbManager.getExportRows(fileBaseName) } returns listOf(
            ExportStatusDatabaseManager.ExportRow(
                ExportType.FILE,
                FileFormat.GPX,
                ExportStatus.FINISHED_SUCCESS,
                "OK"
            )
        )

        val t1EnteredNotify = CountDownLatch(1)
        val allowT1ToFinishNotify = CountDownLatch(1)
        val notifyCount = AtomicInteger(0)
        val postedOngoingFlags = Collections.synchronizedList(mutableListOf<Boolean>())

        val manager = ExportNotificationManager.createForTesting(
            context = context,
            notificationManager = mockNotificationManager,
            sdkIntProvider = { Build.VERSION_CODES.R },
            debugEnabled = false
        )

        every { mockNotificationManager.notify(any(), any()) } answers {
            val notification = secondArg<Notification>()
            val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
            val callIndex = notifyCount.incrementAndGet()
            if (callIndex == 1 && isOngoing) {
                // Stall seq 1 inside notify() so seq 2 (isFinished=true) overtakes and publishes first.
                t1EnteredNotify.countDown()
                assertTrue(allowT1ToFinishNotify.await(5, TimeUnit.SECONDS))
            }
            postedOngoingFlags.add(isOngoing)
        }

        val info = ExportInfo(fileBaseName, FileFormat.GPX, ExportType.FILE)
        val thread1 = Thread { manager.updateNotification(info, isFinished = false) }
        thread1.start()
        assertTrue("Thread 1 should enter notify()", t1EnteredNotify.await(5, TimeUnit.SECONDS))

        // Thread 2 runs finish notification to completion (publishedSeq = 2, isOngoing = false).
        manager.updateNotification(info, isFinished = true)

        // Now release Thread 1 so its stale notify(ongoing=true) finishes AFTER Thread 2.
        allowT1ToFinishNotify.countDown()
        thread1.join(5_000L)
        assertFalse("Thread 1 must finish cleanly", thread1.isAlive)

        assertTrue("Expected at least 3 notifications (seq2, stale seq1, reconciled seq2)", postedOngoingFlags.size >= 3)
        assertFalse(
            "Final published notification MUST be reconciled to non-ongoing finished state: $postedOngoingFlags",
            postedOngoingFlags.last()
        )
        assertEquals(0, manager.activeExportCount())
        assertEquals(0, manager.sequenceStateCount())
    }

    @Test
    @Tst("TST-EXP-060.3")
    fun updateNotification_debugDisabled_emitsZeroDebugLogs() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        val fileBaseName = "2026-12-25_12-00-00"
        every { mockDbManager.getExportRows(fileBaseName) } returns emptyList()

        val manager = ExportNotificationManager.createForTesting(
            context = context,
            notificationManager = mockNotificationManager,
            sdkIntProvider = { Build.VERSION_CODES.R },
            debugEnabled = false
        )

        val info = ExportInfo(fileBaseName, FileFormat.FIT, ExportType.FILE)
        manager.updateNotification(info, isFinished = false)
        manager.updateNotification(info, isFinished = true)

        verify(exactly = 0) { Log.d("ExportNotificationManager", any()) }
        verify(exactly = 0) { Log.i("ExportNotificationManager", any()) }
    }
}
