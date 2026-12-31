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

package com.atrainingtracker.trainingtracker

import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Configuration
import androidx.work.WorkManager
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.migration.AutoImportForegroundObserver
import com.atrainingtracker.trainingtracker.migration.BackupWorker
import com.atrainingtracker.trainingtracker.migration.RestoreJournalManager
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSyncWorker
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaSecurityMigration
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.PeriodsRepository
import com.atrainingtracker.trainingtracker.repositories.PersistencePortBootstrap
import com.atrainingtracker.trainingtracker.repositories.WorkoutPolarBackfillAdapter
import com.atrainingtracker.trainingtracker.routes.StravaRoutesSyncWorker
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.segments.StravaSegmentsSyncWorker
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager
import com.atrainingtracker.trainingtracker.ui.common.ComposeHandwritingResilience
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapGraphicInitializer

/**
 * Coordinates cold-start domain observer registration, startup migrations, notification channels,
 * and background warmup hooks extracted from [TrainingApplication] (ATT-10221 / REQ-ARC-012.2..3).
 */
object AppBootstrapCoordinator {

    private const val TAG = "AppBootstrapCoordinator"
    private const val SP_MIGRATION_WORKOUT_CLUSTERS = "migration_workout_clusters_v2"
    private val DEBUG: Boolean = BuildConfig.DEBUG

    private val radarConfigObserver: (TuningConfig) -> Unit = { config ->
        SmartBrakeLightDetector.isEnabled = config.radarBrakeLightEnabled
        RadarLightController.onPreferencesUpdated(config)
    }

    /**
     * Idempotently wires domain-layer observers to [TuningPreferencesDataStore] so the settings
     * DataStore never imports or mutates hardware/sensor singletons directly (REQ-ARC-012.2).
     */
    @JvmStatic
    fun registerDomainObservers() {
        TuningPreferencesDataStore.registerConfigObserver(radarConfigObserver)
    }

    /**
     * Executes core startup bootstrap hooks (credentials migration, persistence ports, resilience
     * guards, dynamic icon lifecycle, and Strava security migration).
     */
    @JvmStatic
    fun initializeCoreComponents(app: TrainingApplication) {
        registerDomainObservers()
        AuthCredentialsStore.migrateLegacyCredentials(app)
        PolarOfflineGattCoordinator.setBackfillPersistencePort(WorkoutPolarBackfillAdapter)
        PersistencePortBootstrap.install()
        ComposeHandwritingResilience.install()
        RestoreJournalManager.recoverInterruptedRestoreIfNecessary(app)
        AutoImportForegroundObserver.attachGlobal(app)
        LauncherIconManager.getInstance(app).init()
        StravaSecurityMigration.runMigrationIfRequired(app)
    }

    /**
     * Schedules periodic WorkManager sync jobs when WorkManager is available on this platform.
     */
    @JvmStatic
    fun scheduleBackgroundWorkers(context: Context, workManagerAvailable: Boolean) {
        if (workManagerAvailable) {
            BackupWorker.schedule(context)
            StravaSegmentsSyncWorker.schedule(context)
            StravaRoutesSyncWorker.schedule(context)
            StravaEquipmentSyncWorker.schedule(context)
        } else {
            Log.w(TAG, "Skipping BackupWorker scheduling because WorkManager is unavailable on this device.")
        }
    }

    /**
     * Triggers deferred map prewarming, legacy location healing, equipment reconciliation,
     * obsolete period database cleanup, and resumable workout cluster history migration.
     */
    @JvmStatic
    fun initializeDeferredSubsystems(app: Application, prefs: SharedPreferences?) {
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(app)
        OfflineMapGraphicInitializer.initialize(app)
        runWorkoutClusterMigrationAsync(app, prefs)
        KnownLocationsDatabaseManager.getInstance(app).healLegacyLocationsAsync()
        if (DatabaseBackfillManager.hasPendingEquipmentReconciliation(app)) {
            DatabaseBackfillManager.reconcileEquipmentDuplicatesAsync(app)
        }
        PeriodsRepository.cleanupObsoletePeriodDatabasesAsync(app)
    }

    /**
     * Creates application notification channels and removes the retired legacy tracking channel.
     */
    @JvmStatic
    fun createNotificationChannels(context: Context) {
        val notificationManager = context.getSystemService(NotificationManager::class.java) ?: return
        notificationManager.deleteNotificationChannel(TrainingApplication.NOTIFICATION_CHANNEL__TRACKING)

        val channels = listOf(
            Triple(
                TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2,
                R.string.notification_channel_name__tracking,
                R.string.notification_channel_description__tracking
            ) to NotificationManager.IMPORTANCE_LOW,
            Triple(
                TrainingApplication.NOTIFICATION_CHANNEL__EXPORT,
                R.string.notification_channel_name__export,
                R.string.notification_channel_description__export
            ) to NotificationManager.IMPORTANCE_LOW,
            Triple(
                TrainingApplication.NOTIFICATION_CHANNEL__SENSOR_BATTERY,
                R.string.notification_channel_name__sensor_battery,
                R.string.notification_channel_description__sensor_battery
            ) to NotificationManager.IMPORTANCE_DEFAULT
        )
        channels.forEach { (meta, importance) ->
            val (id, nameRes, descRes) = meta
            val channel = NotificationChannel(id, context.getString(nameRes), importance).apply {
                description = context.getString(descRes)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    @JvmStatic
    fun runWorkoutClusterMigrationAsync(context: Context, prefs: SharedPreferences?) {
        if (prefs == null || prefs.getBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, false)) {
            return
        }
        val summariesExist = context.getDatabasePath(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
            .exists()
        val routesExist = context.getDatabasePath(RoutesDatabaseManager.RoutesDbHelper.DB_NAME).exists()
        if (!summariesExist && !routesExist) {
            prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply()
            return
        }
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            executeWorkoutClusterMigrationIfPending(context, prefs)
        }, "WorkoutClusterMigration").start()
    }

    @JvmStatic
    fun initWorkManager(context: Context): Boolean = runCatching {
        val config = Configuration.Builder().build()
        runCatching {
            WorkManager.initialize(context, config)
        }.onFailure { err ->
            if (err !is IllegalStateException) throw err
            if (DEBUG) Log.w(TAG, "WorkManager already initialized: ${err.message}")
        }
        WorkManager.getInstance(context)
        if (DEBUG) Log.i(TAG, "WorkManager initialized successfully")
        true
    }.onFailure { err ->
        Log.e(TAG, "WorkManager failed to initialize (non-standard platform JobScheduler)", err)
    }.getOrDefault(false)

    @JvmStatic
    fun buildTrackingNotificationBuilder(context: Context): NotificationCompat.Builder {
        val bundle = Bundle().apply {
            putString(
                MainActivityWithNavigation.SELECTED_FRAGMENT,
                MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING.name
            )
        }
        val intent = Intent(context, MainActivityWithNavigation::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtras(bundle)
            action = "TrackerService"
        }
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2)
            .setSmallIcon(R.drawable.ic_stat_notify_logo)
            .setContentTitle(context.getString(R.string.TrainingTracker))
            .setContentText(context.getString(R.string.notification_tracking))
            .setContentIntent(pendingIntent)
    }

    @JvmStatic
    @SuppressLint("RestrictedApi")
    fun populateTrackingNotificationActions(
        context: Context,
        builder: NotificationCompat.Builder,
        isSearching: Boolean,
        isPaused: Boolean
    ) {
        builder.mActions?.clear()
        val pkg = context.packageName
        if (!isSearching) {
            val searchIntent = Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                .putExtra(BANALService.EXTRA_MANUAL_SEARCH, true)
                .setPackage(pkg)
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.research_icon,
                    context.getString(R.string.research),
                    PendingIntent.getBroadcast(context, 0, searchIntent, PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
        }
        if (isPaused) {
            val resumeIntent = Intent(TrainingApplication.REQUEST_RESUME_FROM_PAUSED).setPackage(pkg)
            val stopIntent = Intent(TrainingApplication.REQUEST_STOP_TRACKING).setPackage(pkg)
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.control_start,
                    context.getString(R.string.Resume),
                    PendingIntent.getBroadcast(context, 0, resumeIntent, PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.control_stop,
                    context.getString(R.string.Stop),
                    PendingIntent.getBroadcast(context, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
        } else {
            val pauseIntent = Intent(TrainingApplication.REQUEST_PAUSE_TRACKING).setPackage(pkg)
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.control_pause,
                    context.getString(R.string.Pause),
                    PendingIntent.getBroadcast(context, 0, pauseIntent, PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
        }
    }

    @JvmStatic
    fun resolveNotificationSummary(context: Context, searchingDevice: String?, isPaused: Boolean): String =
        when {
            searchingDevice != null && isPaused ->
                context.getString(R.string.notification_pause_and_searching_format, searchingDevice)
            searchingDevice != null ->
                context.getString(R.string.notification_tracking_and_searching_format, searchingDevice)
            isPaused ->
                context.getString(R.string.notification_paused)
            else ->
                context.getString(R.string.notification_tracking)
        }

    @JvmStatic
    fun shouldStartInAutoPause(context: Context): Boolean {
        val autoPauseConfig = SettingsDataStoreJavaHelper.getAutoPauseConfig(context)
        val banalRepo = BANALServiceRepository.getInstance(context)
        val sportType = runCatching { banalRepo.bSportType.value }
            .onFailure { Log.w(TAG, "Could not resolve initial sport type: ${it.message}") }
            .getOrNull() ?: BSportType.UNKNOWN
        val speedMps = runCatching { (banalRepo.currentSpeed.value as? Number)?.toDouble() }
            .onFailure { Log.w(TAG, "Could not resolve initial speed: ${it.message}") }
            .getOrNull()
        val hasSpeedSource = runCatching { banalRepo.hasSpeedSource }
            .onFailure { Log.w(TAG, "Could not resolve hasSpeedSource: ${it.message}") }
            .getOrDefault(false)
        return AutoPauseManager.shouldStartInAutoPause(autoPauseConfig, sportType, speedMps, hasSpeedSource)
    }

    @JvmStatic
    fun executeWorkoutClusterMigrationIfPending(context: Context, prefs: SharedPreferences?): Boolean {
        if (prefs == null || prefs.getBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, false)) {
            return false
        }
        return runCatching {
            val engine = WorkoutClusterEngine.getInstance(context)
            if (!engine.hasPendingHistoryMigration(context)) {
                prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply()
                if (DEBUG) Log.i(TAG, "Workout Cluster History Migration skipped (already migrated).")
                false
            } else {
                if (DEBUG) Log.i(TAG, "Starting Workout Cluster History Migration...")
                engine.migrateHistory(context)
                prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply()
                if (DEBUG) Log.i(TAG, "Workout Cluster History Migration Finished.")
                true
            }
        }.onFailure { err ->
            Log.e(TAG, "Workout Cluster History Migration failed; will resume on next launch.", err)
        }.getOrDefault(false)
    }
}
