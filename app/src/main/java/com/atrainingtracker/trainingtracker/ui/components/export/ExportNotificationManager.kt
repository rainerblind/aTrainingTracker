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
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat

/**
 * Manages live and completed workout export notifications across File, Dropbox, Google Drive,
 * and Communities (`REQ-EXP-060.2`, `REQ-EXP-060.3`).
 */
class ExportNotificationManager private constructor(
    private val context: Context,
    private val notificationManager: NotificationManagerCompat = NotificationManagerCompat.from(context),
    private val dataProvider: ExportStatusDataProvider = ExportStatusDataProvider(context),
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val debugEnabled: Boolean = BuildConfig.DEBUG
) {
    internal data class ExportNotificationSnapshot(
        val fileBaseName: String,
        val activeTypes: List<ExportType>,
        val isStillRunning: Boolean,
        val isFinished: Boolean,
        val seq: Long
    )

    private data class NotificationSequenceState(
        var latestSeq: Long = 0L,
        var publishedSeq: Long = 0L,
        var inFlight: Int = 0,
        var latestSnapshot: ExportNotificationSnapshot? = null
    )

    private val stateLock = Any()
    private val activeExports = mutableMapOf<String, MutableMap<ExportType, MutableSet<FileFormat>>>()
    private val sequenceStates = mutableMapOf<String, NotificationSequenceState>()

    /** Records export transition, evicts completed entries, and publishes lock-free with overwrite protection. */
    fun updateNotification(exportInfo: ExportInfo, isFinished: Boolean) {
        if (debugEnabled) Log.i(TAG, "updateNotification: $exportInfo isFinished=$isFinished")
        publishSnapshot(recordStatusAndAcquireSnapshot(exportInfo, isFinished))
    }

    /** Updates active export tracking under [stateLock], evicting empty nested maps and finished workout keys. */
    fun updateExportStatus(exportInfo: ExportInfo, isFinished: Boolean) {
        val (fileBaseName, fileFormat, exportType) = exportInfo
        synchronized(stateLock) {
            mutateActiveExportsLocked(fileBaseName, exportType, fileFormat, isFinished)
            if (debugEnabled) logActiveExportsLocked()
        }
    }

    /** Publishes a notification reflecting the current in-memory state for [exportInfo]. */
    fun showNotification(exportInfo: ExportInfo) {
        val fileBaseName = exportInfo.fileBaseName
        val snapshot = synchronized(stateLock) {
            val activeTypes = activeTypesInOrderLocked(fileBaseName)
            acquireSequenceSnapshotLocked(fileBaseName, activeTypes, isFinished = activeTypes.isEmpty())
        }
        publishSnapshot(snapshot)
    }

    @SuppressLint("NewApi")
    internal fun isMissingPermission(sdkInt: Int = sdkIntProvider()): Boolean {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) return false
        return ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    }

    @VisibleForTesting
    internal fun activeExportCount(): Int = synchronized(stateLock) { activeExports.size }

    @VisibleForTesting
    internal fun sequenceStateCount(): Int = synchronized(stateLock) { sequenceStates.size }

    @VisibleForTesting
    internal fun isHoldingStateLock(): Boolean = Thread.holdsLock(stateLock)

    private fun recordStatusAndAcquireSnapshot(
        exportInfo: ExportInfo,
        isFinished: Boolean
    ): ExportNotificationSnapshot {
        val (fileBaseName, fileFormat, exportType) = exportInfo
        return synchronized(stateLock) {
            mutateActiveExportsLocked(fileBaseName, exportType, fileFormat, isFinished)
            val activeTypes = activeTypesInOrderLocked(fileBaseName)
            val snapshot = acquireSequenceSnapshotLocked(fileBaseName, activeTypes, isFinished)
            if (debugEnabled) logActiveExportsLocked()
            snapshot
        }
    }

    private fun acquireSequenceSnapshotLocked(
        fileBaseName: String,
        activeTypes: List<ExportType>,
        isFinished: Boolean
    ): ExportNotificationSnapshot {
        val seqState = sequenceStates.getOrPut(fileBaseName) { NotificationSequenceState() }
        seqState.latestSeq += 1L
        seqState.inFlight += 1
        val snapshot = ExportNotificationSnapshot(
            fileBaseName = fileBaseName,
            activeTypes = activeTypes,
            isStillRunning = activeTypes.isNotEmpty(),
            isFinished = isFinished,
            seq = seqState.latestSeq
        )
        seqState.latestSnapshot = snapshot
        return snapshot
    }

    private fun mutateActiveExportsLocked(
        fileBaseName: String,
        exportType: ExportType,
        fileFormat: FileFormat,
        isFinished: Boolean
    ) {
        if (isFinished) {
            if (debugEnabled) Log.i(TAG, "updateExportStatus: removing fileFormat $fileFormat")
            val exportTypeMap = activeExports[fileBaseName] ?: return
            val fileFormatSet = exportTypeMap[exportType] ?: return
            fileFormatSet.remove(fileFormat)
            if (fileFormatSet.isEmpty()) exportTypeMap.remove(exportType)
            if (exportTypeMap.isEmpty()) activeExports.remove(fileBaseName)
        } else {
            activeExports.getOrPut(fileBaseName) { mutableMapOf() }
                .getOrPut(exportType) { mutableSetOf() }
                .add(fileFormat)
        }
    }

    private fun activeTypesInOrderLocked(fileBaseName: String): List<ExportType> {
        val exportTypeMap = activeExports[fileBaseName] ?: return emptyList()
        return ORDERED_EXPORT_TYPES.filter { exportTypeMap[it]?.isNotEmpty() == true }
    }

    @SuppressLint("MissingPermission")
    private fun publishSnapshot(initialSnapshot: ExportNotificationSnapshot) {
        val fileBaseName = initialSnapshot.fileBaseName
        var currentSnapshot: ExportNotificationSnapshot? = initialSnapshot
        try {
            while (currentSnapshot != null) {
                val snapshot = currentSnapshot
                if (isMissingPermission()) return
                val notification = buildNotification(snapshot)
                if (isStaleBeforeNotify(fileBaseName, snapshot.seq)) return
                notificationManager.notify(generateNotificationId(fileBaseName), notification)
                currentSnapshot = reconcileAfterNotify(fileBaseName, snapshot.seq)
            }
        } finally {
            releaseInFlight(fileBaseName)
        }
    }

    private fun isStaleBeforeNotify(fileBaseName: String, mySeq: Long): Boolean =
        synchronized(stateLock) {
            val state = sequenceStates[fileBaseName]
            state != null && mySeq < state.latestSeq
        }

    private fun reconcileAfterNotify(fileBaseName: String, mySeq: Long): ExportNotificationSnapshot? =
        synchronized(stateLock) {
            val state = sequenceStates[fileBaseName] ?: return null
            val wasOutOfOrder = state.publishedSeq > mySeq
            state.publishedSeq = maxOf(state.publishedSeq, mySeq)
            if (wasOutOfOrder || state.latestSeq > state.publishedSeq) state.latestSnapshot else null
        }

    private fun releaseInFlight(fileBaseName: String) {
        synchronized(stateLock) {
            val state = sequenceStates[fileBaseName] ?: return
            state.inFlight = (state.inFlight - 1).coerceAtLeast(0)
            if (state.inFlight == 0) sequenceStates.remove(fileBaseName)
        }
    }

    private fun buildNotification(snapshot: ExportNotificationSnapshot): Notification {
        val fileBaseName = snapshot.fileBaseName
        val title = context.getString(R.string.export_notification__title, fileBaseName)
        val expandedView = RemoteViews(context.packageName, R.layout.export_notification__expanded)

        dataProvider.createOrderedGroupDataList(fileBaseName).forEach { groupData ->
            expandedView.addView(R.id.notification_main_container, createGroupRemoteView(groupData))
        }

        return NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__EXPORT)
            .setSmallIcon(R.drawable.ic_stat_notify_logo)
            .setContentTitle(title)
            .setContentText(getContentText(snapshot))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomBigContentView(expandedView)
            .setOngoing(snapshot.isStillRunning)
            .setAutoCancel(!snapshot.isStillRunning)
            .setContentIntent(createPendingIntentStartWorkoutListActivity(fileBaseName))
            .build()
    }

    private fun createGroupRemoteView(data: ExportStatusGroupData): RemoteViews =
        RemoteViews(context.packageName, R.layout.export_notification__group).apply {
            setTextViewText(R.id.group_title, data.groupTitle)
            updateRemoteViewLine(this, R.id.line_waiting, data.waitingLine)
            updateRemoteViewLine(this, R.id.line_running, data.runningLine)
            updateRemoteViewLine(this, R.id.line_succeeded, data.succeededLine)
            updateRemoteViewLine(this, R.id.line_failed, data.failedLine)
        }

    private fun updateRemoteViewLine(remoteViews: RemoteViews, viewId: Int, text: String?) {
        if (text != null) {
            remoteViews.setTextViewText(viewId, text)
            remoteViews.setViewVisibility(viewId, View.VISIBLE)
        } else {
            remoteViews.setViewVisibility(viewId, View.GONE)
        }
    }

    internal fun getContentText(snapshot: ExportNotificationSnapshot): String {
        if (debugEnabled) Log.i(TAG, "getContentText: ${snapshot.fileBaseName}")
        return when {
            snapshot.activeTypes.isNotEmpty() -> {
                val activeList = snapshot.activeTypes.joinToString(", ") { context.getString(it.uiId) }
                context.getString(R.string.export_notification__summary__in_progress_to, activeList)
            }
            snapshot.isFinished -> context.getString(R.string.export_notification__summary__finished)
            else -> context.getString(R.string.export_notification__summary__started)
        }
    }

    private fun createPendingIntentStartWorkoutListActivity(fileBaseName: String? = null): PendingIntent {
        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            putExtra(
                MainActivityWithNavigation.SELECTED_FRAGMENT,
                MainActivityWithNavigation.SelectedFragment.WORKOUT_LIST.name
            )
            fileBaseName?.let { putExtra(ExportStatusChangedBroadcaster.EXTRA_FILE_BASE_NAME, it) }
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        val requestCode = fileBaseName?.hashCode() ?: 0
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }

    private fun generateNotificationId(fileBaseName: String): Int = fileBaseName.hashCode()

    private fun logActiveExportsLocked() {
        if (!debugEnabled) return
        Log.d(TAG, "Current state of activeExports (count=${activeExports.size}):")
        activeExports.forEach { (file, exportTypeMap) ->
            val details = exportTypeMap.entries.joinToString("; ") { (type, formats) ->
                "${type.name}:[${formats.joinToString(",") { it.name }}]"
            }
            Log.d(TAG, "  File: $file -> $details")
        }
    }

    companion object {
        private const val TAG = "ExportNotificationManager"

        /** Canonical ordered export types rendered in expanded notifications (`REQ-EXP-060.2`). */
        val ORDERED_EXPORT_TYPES: List<ExportType> = ExportStatusDataProvider.ORDERED_EXPORT_TYPES

        @Volatile
        private var sInstance: ExportNotificationManager? = null

        fun getInstance(context: Context): ExportNotificationManager =
            sInstance ?: synchronized(this) {
                val appContext = context.applicationContext ?: context
                sInstance ?: ExportNotificationManager(appContext).also { sInstance = it }
            }

        @VisibleForTesting
        internal fun createForTesting(
            context: Context,
            notificationManager: NotificationManagerCompat = NotificationManagerCompat.from(context),
            dataProvider: ExportStatusDataProvider = ExportStatusDataProvider(context),
            sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
            debugEnabled: Boolean = false
        ): ExportNotificationManager =
            ExportNotificationManager(context, notificationManager, dataProvider, sdkIntProvider, debugEnabled)

        @VisibleForTesting
        fun resetForTesting(testInstance: ExportNotificationManager? = null) {
            sInstance = testInstance
        }
    }
}

