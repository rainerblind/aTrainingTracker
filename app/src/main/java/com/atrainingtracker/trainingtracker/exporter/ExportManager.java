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

package com.atrainingtracker.trainingtracker.exporter;

import static com.atrainingtracker.trainingtracker.exporter.ExportStatusChangedBroadcaster.broadcastExportStatusChanged;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries;
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager;
import com.atrainingtracker.trainingtracker.exporter.uploader.DropboxUploader;
import com.atrainingtracker.trainingtracker.exporter.uploader.GoogleDriveUploader;
import com.atrainingtracker.trainingtracker.exporter.uploader.StravaUploader;
import com.atrainingtracker.trainingtracker.exporter.writer.CSVFileWriter;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.trainingtracker.exporter.writer.FitFileWriter;
import com.atrainingtracker.trainingtracker.exporter.writer.GCFileWriter;
import com.atrainingtracker.trainingtracker.exporter.writer.GPXFileWriter;
import com.atrainingtracker.trainingtracker.exporter.writer.RawSensorFileExporter;
import com.atrainingtracker.trainingtracker.exporter.writer.TCXFileWriter;
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData;

import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class ExportManager {
    private static final String TAG = "ExportManager";
    private static final boolean DEBUG = com.atrainingtracker.BuildConfig.DEBUG;
    @Nullable
    protected final Context mContext;
    // protected static HashMap<String, EnumMap<ExportType, EnumMap<FileFormat, ExportStatus>>> cCash = new HashMap<String, EnumMap<ExportType, EnumMap<FileFormat, ExportStatus>>>();
    private final ExportStatusDatabaseManager exportStatusDatabaseManager;

    public ExportManager(Context context) {
        mContext = context;
        exportStatusDatabaseManager = ExportStatusDatabaseManager.getInstance(context);
    }

    public static String getUniqueWorkName(@NonNull String fileBaseName, @NonNull FileFormat fileFormat) {
        return "export_" + fileBaseName + "_" + fileFormat.name();
    }

    /** Export-type-scoped unique WorkManager name for targeted retries ({@code REQ-EXP-060.1}). */
    public static String getRetryUniqueWorkName(@NonNull String fileBaseName, @NonNull ExportType exportType, @NonNull FileFormat fileFormat) {
        return "export_retry_" + fileBaseName + "_" + exportType.name() + "_" + fileFormat.name();
    }


    public static BaseExporter getExporter(@NonNull Context context, @NonNull ExportInfo exportInfo) {
        switch (exportInfo.getExportType()) {
            case FILE:
                return switch (exportInfo.getFileFormat()) {
                    case CSV -> new CSVFileWriter(context);
                    case GC -> new GCFileWriter(context);
                    case TCX -> new TCXFileWriter(context);
                    case GPX -> new GPXFileWriter(context);
                    case FIT -> new FitFileWriter(context);
                    case RAW_SENSOR -> new RawSensorFileExporter(context);
                    case STRAVA -> new FitFileWriter(context);
                    default -> new NotYetImplementedExporter(context);
                };
            case DROPBOX:
                return new DropboxUploader(context);
            case GOOGLE_DRIVE:
                return new GoogleDriveUploader(context);
            case COMMUNITY:
                return switch (exportInfo.getFileFormat()) {
                    case STRAVA -> new StravaUploader(context);
                    default -> new NotYetImplementedExporter(context);
                };
        }
        // this should never happen
        if (DEBUG) { // when are in developing mode, we throw an exception
            Log.e(TAG, "Unexpected value: " + exportInfo.getExportType());
            throw new IllegalStateException("Unexpected value: " + exportInfo.getFileFormat());
        } else {  // in production, we return something that does nothing
            return new NotYetImplementedExporter(context);
        }
    }

    /** Method to inform the ExportManager that a new workout has been started.
     * It initializes all possible export options to UNWANTED and only sets the
     * relevant ones to TRACKING.
     *
     * @param fileBaseName The unique identifier for the new workout.
     */
    public void newWorkout(String fileBaseName) {
        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)) {
            Log.w(TAG, "Cannot start newWorkout for invalid fileBaseName: " + fileBaseName);
            return;
        }
        if (DEBUG) Log.d(TAG, "newWorkout: " + fileBaseName);

        // initialize all with UNWANTED
        ContentValues values = new ContentValues();
        for (FileFormat fileFormat : FileFormat.values()) {
            for (ExportType exportType : ExportType.values()) {
                values.clear();
                values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
                values.put(ExportStatusDatabaseManager.FORMAT, fileFormat.name());
                values.put(ExportStatusDatabaseManager.TYPE, exportType.name());
                values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.UNWANTED.name());

                exportStatusDatabaseManager.addExportStatus(values);
            }
        }

        // create a shortcut ContentValue for TRACKING
        ContentValues TRACKING = new ContentValues();
        TRACKING.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.TRACKING.name());

        // 3. now, set all relevant to TRACKING

        for (FileFormat fileFormat : ExportType.FILE.getExportToFileFormats()) {
            if (TrainingApplication.exportToFile(fileFormat)) {
                exportStatusDatabaseManager.updateExportStatus(TRACKING, fileBaseName, ExportType.FILE, fileFormat);
            }
        }

        if (TrainingApplication.uploadToDropbox() && TrainingApplication.uploadWorkoutsToDropbox()) {
            for (FileFormat fileFormat : ExportType.DROPBOX.getExportToFileFormats()) {
                // Ein Upload zu Dropbox macht nur Sinn, wenn das Dateiformat prinzipiell auch generiert wird.
                if (TrainingApplication.exportToFile(fileFormat)) {
                    exportStatusDatabaseManager.updateExportStatus(TRACKING, fileBaseName, ExportType.DROPBOX, fileFormat);
                }
            }
        }

        if (TrainingApplication.uploadToGoogleDrive() && TrainingApplication.uploadWorkoutsToGoogleDrive()) {
            for (FileFormat fileFormat : ExportType.GOOGLE_DRIVE.getExportToFileFormats()) {
                if (TrainingApplication.exportToFile(fileFormat)) {
                    exportStatusDatabaseManager.updateExportStatus(TRACKING, fileBaseName, ExportType.GOOGLE_DRIVE, fileFormat);
                }
            }
        }

        for (FileFormat fileFormat : ExportType.COMMUNITY.getExportToFileFormats()) {
            if (TrainingApplication.uploadToCommunity(fileFormat)) {
                exportStatusDatabaseManager.updateExportStatus(TRACKING, fileBaseName, ExportType.COMMUNITY, fileFormat);
            }
        }

        broadcastExportStatusChanged(mContext, fileBaseName);
    }


    /** Method to inform the ExportManager that a workout has been finished.
     * This method changes the status of all currently 'TRACKING' exports to 'TRACKING_FINISHED'
     * by calling the corresponding method in the repository.
     *
     * @param fileBaseName The unique identifier for the finished workout.
     */
    public void workoutFinished(String fileBaseName) {
        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)) {
            Log.w(TAG, "Cannot finish workout for invalid fileBaseName: " + fileBaseName);
            return;
        }
        if (DEBUG) Log.d(TAG, "workoutFinished: " + fileBaseName);

        // simply delegate to the repository.
        int updatedRows = exportStatusDatabaseManager.workoutFinished(fileBaseName);

        if (DEBUG) Log.d(TAG, "workoutFinished: Updated " + updatedRows + " rows to WAITING status.");

        broadcastExportStatusChanged(mContext, fileBaseName);
    }

    /** method to trigger the ExportManager to export a Workout to the various file formats and upload it to the cloud later on.
     *
     * @param workoutData
     */
    public void exportWorkout(WorkoutData workoutData) {
        if (workoutData == null || !ExportStatusDatabaseManager.isValidFileBaseName(workoutData.getFileBaseName())) {
            Log.w(TAG, "Cannot exportWorkout for null or invalid workoutData");
            return;
        }
        if (DEBUG) Log.d(TAG, "exportWorkout: " + workoutData.getFileBaseName());

        // Android Health Connect automatic workout synchronization (ATT-3052 / REQ-SET-103, ATT-7669)
        Boolean syncHc = workoutData.getSyncToHealthConnect();
        boolean shouldSyncHc = (syncHc != null) ? syncHc : TrainingApplication.syncToHealthConnect();
        if (shouldSyncHc && mContext != null) {
            boolean forceSync = Boolean.TRUE.equals(syncHc);
            com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager.syncWorkoutAsync(mContext, workoutData, forceSync);
        }

        for (FileFormat fileFormat : FileFormat.values()) {
            if (TrainingApplication.exportToFile(fileFormat)) {
                if (fileFormat == FileFormat.STRAVA && workoutData.getUploadToStrava() == 0) {
                    continue;
                }
                startFullExportProcess(workoutData.getFileBaseName(), fileFormat);
            }
        }
    }

    /**
     * Overload to trigger export directly with fileBaseName and FileFormat.
     */
    public void exportWorkoutTo(@NonNull String fileBaseName, @NonNull FileFormat fileFormat) {
        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)) {
            Log.w(TAG, "Cannot exportWorkoutTo for invalid fileBaseName: " + fileBaseName);
            return;
        }
        ContentValues values = new ContentValues();
        values.put(ExportStatusDatabaseManager.ANSWER, "");
        exportStatusDatabaseManager.updateExportStatus(values, fileBaseName, ExportType.FILE, fileFormat);
        startFullExportProcess(fileBaseName, fileFormat);
        broadcastExportStatusChanged(mContext, fileBaseName);
    }

    /** method to trigger the ExportManager to export a specific workout and FileFormat
     *
     * @param workoutId: The workout ID
     * @param fileFormat: The specific FileFormat
     */
    public void exportWorkoutTo(long workoutId, @NonNull FileFormat fileFormat) {
        Log.i(TAG, "exportWorkoutTo: workoutId=" + workoutId + ", format=" + fileFormat.name());

        String fileBaseName = getFileBaseName(workoutId);

        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)) {
            Log.e(TAG, "could not find valid fileBaseName of workout " + workoutId + ": " + fileBaseName);
            return;
        } else {
            Log.i(TAG, "exportWorkoutTo resolved fileBaseName: " + fileBaseName);
        }

        exportWorkoutTo(fileBaseName, fileFormat);
    }

    private static final Executor DEFAULT_RECOVERY_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "GoogleDriveExportRecovery");
        thread.setDaemon(true);
        return thread;
    });
    @Nullable
    private static volatile Executor sRecoveryExecutorOverride;

    private static final Executor DEFAULT_RETRY_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "FailedExportRetry");
        thread.setDaemon(true);
        return thread;
    });
    @Nullable
    private static volatile Executor sRetryExecutorOverride;

    @VisibleForTesting
    public static void setRecoveryExecutorForTesting(@Nullable Executor executor) {
        sRecoveryExecutorOverride = executor;
    }

    @VisibleForTesting
    public static void setRetryExecutorForTesting(@Nullable Executor executor) {
        sRetryExecutorOverride = executor;
    }

    /** Dispatches {@link #retryFailedExports} off the Main Thread ({@code REQ-EXP-060.1}). */
    public static void retryFailedExportsAsync(
            @NonNull Context context, @NonNull WorkoutData workoutData,
            @Nullable ExportType exportType, @NonNull List<FileFormat> failedFormats) {
        final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final List<FileFormat> formatsCopy = new ArrayList<>(failedFormats);
        final Executor executor = sRetryExecutorOverride != null ? sRetryExecutorOverride : DEFAULT_RETRY_EXECUTOR;
        executor.execute(() -> {
            try {
                new ExportManager(appContext).retryFailedExports(workoutData, exportType, formatsCopy);
            } catch (Exception e) {
                Log.w(TAG, "Failed retrying exports asynchronously for " + workoutData.getFileBaseName(), e);
            }
        });
    }

    /** Enqueues deduplicated failed-export retries scoped by {@code exportType} ({@code REQ-EXP-060.1}). */
    public void retryFailedExports(
            @NonNull WorkoutData workoutData, @Nullable ExportType exportType, @NonNull List<FileFormat> failedFormats) {
        if (workoutData == null || !ExportStatusDatabaseManager.isValidFileBaseName(workoutData.getFileBaseName())
                || failedFormats == null || failedFormats.isEmpty()) {
            Log.w(TAG, "Cannot retryFailedExports for invalid workoutData or empty formats");
            return;
        }
        String fileBaseName = workoutData.getFileBaseName();
        Set<FileFormat> uniqueFormats = new LinkedHashSet<>(failedFormats);
        for (FileFormat format : uniqueFormats) {
            if (format == null) continue;
            if (format == FileFormat.HEALTH_CONNECT) {
                if (mContext != null) {
                    com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
                            .syncWorkoutAsync(mContext, workoutData, true);
                }
            } else if (exportType == null || exportType == ExportType.FILE) {
                exportWorkoutTo(fileBaseName, format);
            } else {
                retrySingleCloudExport(fileBaseName, exportType, format);
            }
        }
    }

    private void retrySingleCloudExport(@NonNull String fileBaseName, @NonNull ExportType exportType, @NonNull FileFormat fileFormat) {
        if (mContext == null) return;
        ExportInfo uploadInfo = new ExportInfo(fileBaseName, fileFormat, exportType);
        if (!TrainingApplication.isWorkManagerAvailable()) {
            Log.e(TAG, "WorkManager is unavailable on this device; cannot retry " + uploadInfo);
            updateStatus(uploadInfo, ExportStatus.FINISHED_FAILED, "WorkManager unavailable on device");
            broadcastExportStatusChanged(mContext, fileBaseName);
            return;
        }
        try {
            ExportInfo fileInfo = new ExportInfo(fileBaseName, fileFormat, ExportType.FILE);
            boolean localReady = isLocalExportReadyForCloudRetry(fileBaseName, fileFormat, fileInfo);
            OneTimeWorkRequest uploadWork = createWorkRequest(uploadInfo);
            String uniqueWorkName = getRetryUniqueWorkName(fileBaseName, exportType, fileFormat);
            updateStatus(uploadInfo, ExportStatus.WAITING, "");
            if (localReady) {
                WorkManager.getInstance(mContext)
                        .beginUniqueWork(uniqueWorkName, ExistingWorkPolicy.REPLACE, uploadWork).enqueue();
            } else {
                OneTimeWorkRequest fileWork = createWorkRequest(fileInfo);
                updateStatus(fileInfo, ExportStatus.WAITING, "");
                WorkManager.getInstance(mContext)
                        .beginUniqueWork(uniqueWorkName, ExistingWorkPolicy.REPLACE, fileWork).then(uploadWork).enqueue();
            }
            broadcastExportStatusChanged(mContext, fileBaseName);
        } catch (JSONException e) {
            Log.e(TAG, "Could not create retry WorkRequest due to JSONException for " + uploadInfo, e);
            updateStatus(uploadInfo, ExportStatus.FINISHED_FAILED, "Interner Fehler bei Job-Erstellung");
            broadcastExportStatusChanged(mContext, fileBaseName);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to schedule retry export job with WorkManager for " + uploadInfo, t);
            updateStatus(uploadInfo, ExportStatus.FINISHED_FAILED, "WorkManager unavailable on device");
            broadcastExportStatusChanged(mContext, fileBaseName);
        }
    }

    private boolean isLocalExportReadyForCloudRetry(@NonNull String fileBaseName, @NonNull FileFormat format, @NonNull ExportInfo fileInfo) {
        if (exportStatusDatabaseManager.getExportStatus(fileInfo) != ExportStatus.FINISHED_SUCCESS) return false;
        if (!format.isDerivedExportFile()) return true; // RAW_SENSOR multi-sidecars do not use a single fileEnding path.
        if (mContext == null || format.getFileEnding().isEmpty()) return false;
        File baseDir = BaseExporter.getBaseDirFile(mContext);
        String basePath = baseDir != null ? baseDir.getPath() : null;
        if (basePath == null || basePath.isEmpty()) return false;
        return new File(baseDir, format.getDirName() + File.separator + fileBaseName + format.getFileEnding()).exists();
    }

    /**
     * Dispatches {@link #recoverStuckGoogleDriveExports(Context)} off the Main Thread using an
     * application-lifetime background executor so dialog dismissal cannot cancel recovery
     * ({@code REQ-SET-156.4}).
     */
    public static void recoverStuckGoogleDriveExportsAsync(@NonNull Context context) {
        final Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        final Executor executor = sRecoveryExecutorOverride != null
                ? sRecoveryExecutorOverride
                : DEFAULT_RECOVERY_EXECUTOR;
        executor.execute(() -> {
            try {
                recoverStuckGoogleDriveExports(appContext);
            } catch (Exception e) {
                Log.w(TAG, "Failed recovering stuck Google Drive exports asynchronously", e);
            }
        });
    }

    /**
     * Recovers all Google Drive exports that failed due to null/unlinked credentials,
     * transitioning their database status to WAITING and re-scheduling their WorkManager jobs.
     */
    public static void recoverStuckGoogleDriveExports(@NonNull Context context) {
        if (!TrainingApplication.isWorkManagerAvailable()) return;
        ExportStatusDatabaseManager repo = ExportStatusDatabaseManager.getInstance(context);
        List<String> recoveredBaseNames = repo.recoverStuckCredentialExports(
                ExportType.GOOGLE_DRIVE, "Google Drive credential is null or not linked"
        );
        if (recoveredBaseNames.isEmpty()) {
            return;
        }

        ExportManager exportManager = new ExportManager(context);
        for (String fileBaseName : recoveredBaseNames) {
            for (FileFormat format : ExportType.GOOGLE_DRIVE.getExportToFileFormats()) {
                if (TrainingApplication.exportToFile(format)) {
                    try {
                        ExportInfo info = new ExportInfo(fileBaseName, format, ExportType.GOOGLE_DRIVE);
                        OneTimeWorkRequest work = exportManager.createWorkRequest(info);
                        WorkManager.getInstance(context).enqueue(work);
                    } catch (Throwable t) {
                        Log.e(TAG, "Failed re-enqueueing recovered Google Drive export for " + fileBaseName, t);
                    }
                }
            }
            broadcastExportStatusChanged(context, fileBaseName);
        }
    }

    /**
     * Defensive pre-crop / pre-re-export cache invalidation: cancels running export tasks and deletes
     * ONLY regenerable derived export cache files ({@link FileFormat#isDerivedExportFile()}).
     * Irreplaceable live-recorded raw sensor sidecars ({@link FileFormat#RAW_SENSOR}, i.e.
     * {@code files/raw_sensor/*.polar_raw.csv.gz}, {@code *.phone_raw.csv.gz}, and {@code *.tmp})
     * are strictly preserved and may only be deleted via explicit workout deletion cascade or
     * {@code PolarRawTelemetryPruner} retention pruning (REQ-EXP-048.2).
     * Marks export status as WAITING so that subsequent export refreshes cleanly (REQ-DAT-029.4).
     *
     * @param fileBaseName The unique workout base name.
     */
    public void invalidateWorkoutExport(@NonNull String fileBaseName) {
        if (DEBUG) Log.d(TAG, "invalidateWorkoutExport: " + fileBaseName);
        if (mContext == null) return;
        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)) {
            Log.w(TAG, "Cannot invalidate export for invalid fileBaseName: " + fileBaseName);
            return;
        }

        // 1. Cancel running / scheduled WorkManager tasks for this workout
        try {
            WorkManager workManager = WorkManager.getInstance(mContext);
            workManager.cancelAllWorkByTag(fileBaseName);
            workManager.cancelUniqueWork("export_" + fileBaseName);
            for (FileFormat format : FileFormat.values()) {
                workManager.cancelUniqueWork(getUniqueWorkName(fileBaseName, format));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not cancel WorkManager tasks for " + fileBaseName, t);
        }

        // 2. Delete cached derived export files defensively (never delete irreplaceable raw sensor sidecars; REQ-EXP-048.2)
        File baseDir = BaseExporter.getBaseDirFile(mContext);
        String basePath = baseDir != null ? baseDir.getPath() : null;
        if (basePath != null && !basePath.isEmpty()) {
            for (FileFormat format : FileFormat.values()) {
                if (!format.isDerivedExportFile() || format.getFileEnding().isEmpty()) {
                    continue;
                }
                try {
                    File targetFile = new File(baseDir, format.getDirName() + File.separator + fileBaseName + format.getFileEnding());
                    if (targetFile.exists()) {
                        boolean deleted = targetFile.delete();
                        if (DEBUG) Log.d(TAG, "Deleted export file: " + targetFile.getAbsolutePath() + " (success=" + deleted + ")");
                    }
                    // Also clean residual pre-upgrade Strava/*.tcx so fallback upload cannot pick up stale pre-crop TCX (REQ-EXP-051.2)
                    if (format == FileFormat.STRAVA) {
                        File legacyStravaTcx = new File(baseDir, format.getDirName() + File.separator + fileBaseName + ".tcx");
                        if (legacyStravaTcx.exists()) {
                            boolean deletedLegacy = legacyStravaTcx.delete();
                            if (DEBUG) Log.d(TAG, "Deleted legacy Strava TCX cache: " + legacyStravaTcx.getAbsolutePath() + " (success=" + deletedLegacy + ")");
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed deleting cached export file for " + format + ": " + fileBaseName, t);
                }
            }
        }

        // 3. Mark export status as WAITING in DB
        try {
            ContentValues values = new ContentValues();
            values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.WAITING.name());
            values.put(ExportStatusDatabaseManager.ANSWER, "");
            for (FileFormat format : FileFormat.values()) {
                exportStatusDatabaseManager.updateExportStatus(values, fileBaseName, null, format);
            }
            broadcastExportStatusChanged(mContext, fileBaseName);
        } catch (Throwable t) {
            Log.w(TAG, "Failed resetting export status in database for " + fileBaseName, t);
        }
    }

    /***********************************************************************************************
     * non-public stuff
     **********************************************************************************************/

    private void startFullExportProcess(String fileBaseName, FileFormat fileFormat) {
        if (!ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName) || fileFormat == FileFormat.HEALTH_CONNECT) {
            Log.w(TAG, "Cannot startFullExportProcess for invalid fileBaseName: " + fileBaseName + " or format " + fileFormat);
            return;
        }
        Log.i(TAG, "startFullExportProcess: fileBaseName=" + fileBaseName + ", format=" + fileFormat);

        try {
            // work request for exporting to file
            ExportInfo fileExportInfo = new ExportInfo(fileBaseName, fileFormat, ExportType.FILE);
            OneTimeWorkRequest fileCreationWork = createWorkRequest(fileExportInfo);

            // update the export status
            updateStatus(fileExportInfo, ExportStatus.WAITING, null);

            // create a empty list for the upload requests
            List<OneTimeWorkRequest> uploadWorks = new ArrayList<>();

            // Dropbox-Upload (when requested)
            if (TrainingApplication.uploadToDropbox() && TrainingApplication.uploadWorkoutsToDropbox()
                    && Arrays.asList(ExportType.DROPBOX.getExportToFileFormats()).contains(fileFormat)) {
                ExportInfo dropboxExportInfo = new ExportInfo(fileBaseName, fileFormat, ExportType.DROPBOX);
                uploadWorks.add(createWorkRequest(dropboxExportInfo));
                updateStatus(dropboxExportInfo, ExportStatus.WAITING, null); // set state ot WAITING
                Log.i(TAG, "Scheduled Dropbox upload work for " + fileBaseName);
            }

            // Google Drive-Upload (when requested)
            if (TrainingApplication.uploadToGoogleDrive() && TrainingApplication.uploadWorkoutsToGoogleDrive()
                    && Arrays.asList(ExportType.GOOGLE_DRIVE.getExportToFileFormats()).contains(fileFormat)) {
                ExportInfo googleDriveExportInfo = new ExportInfo(fileBaseName, fileFormat, ExportType.GOOGLE_DRIVE);
                uploadWorks.add(createWorkRequest(googleDriveExportInfo));
                updateStatus(googleDriveExportInfo, ExportStatus.WAITING, null); // set state to WAITING
                Log.i(TAG, "Scheduled Google Drive upload work for " + fileBaseName + " (" + fileFormat + ")");
            }

            // Community-Upload, (when requested)
            if (TrainingApplication.uploadToCommunity(fileFormat)) {
                ExportInfo communityExportInfo = new ExportInfo(fileBaseName, fileFormat, ExportType.COMMUNITY);
                uploadWorks.add(createWorkRequest(communityExportInfo));
                updateStatus(communityExportInfo, ExportStatus.WAITING, null); // set state ot WAITING
                Log.i(TAG, "Scheduled Community upload work for " + fileBaseName + " (" + fileFormat + ")");
            }

            // Check if WorkManager is available on this device
            if (!TrainingApplication.isWorkManagerAvailable()) {
                Log.e(TAG, "WorkManager is unavailable on this device; cannot schedule export.");
                ContentValues values = new ContentValues();
                values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.FINISHED_FAILED.name());
                values.put(ExportStatusDatabaseManager.ANSWER, "WorkManager unavailable on device");
                exportStatusDatabaseManager.updateExportStatus(values, fileBaseName, null, fileFormat);
                broadcastExportStatusChanged(mContext, fileBaseName);
                return;
            }

            // create the queue and start.
            String uniqueWorkName = getUniqueWorkName(fileBaseName, fileFormat);
            if (uploadWorks.isEmpty()) {
                Log.i(TAG, "Enqueuing unique file-only export for " + fileBaseName + " (" + fileFormat + ")");
                WorkManager.getInstance(mContext)
                        .beginUniqueWork(uniqueWorkName, ExistingWorkPolicy.REPLACE, fileCreationWork)
                        .enqueue();
            } else {
                Log.i(TAG, "Enqueuing unique fileCreationWork followed by " + uploadWorks.size() + " uploadWorks for " + fileBaseName + " (" + fileFormat + ")");
                WorkManager.getInstance(mContext)
                        .beginUniqueWork(uniqueWorkName, ExistingWorkPolicy.REPLACE, fileCreationWork)
                        .then(uploadWorks)
                        .enqueue();
            }

            // now, that everything is scheduled, we send an broadcast.
            broadcastExportStatusChanged(mContext, fileBaseName);

        } catch (JSONException e) {
            Log.e(TAG, "Could not create WorkRequest due to JSONException", e);

            ContentValues values = new ContentValues();
            values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.FINISHED_FAILED.name());
            values.put(ExportStatusDatabaseManager.ANSWER, "Interner Fehler bei Job-Erstellung");  // TODO: Text
            exportStatusDatabaseManager.updateExportStatus(values, fileBaseName, null, fileFormat);   // note that exportType is set to null to update all.
            broadcastExportStatusChanged(mContext, fileBaseName);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to schedule export job with WorkManager", t);

            ContentValues values = new ContentValues();
            values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.FINISHED_FAILED.name());
            values.put(ExportStatusDatabaseManager.ANSWER, "WorkManager unavailable on device");
            exportStatusDatabaseManager.updateExportStatus(values, fileBaseName, null, fileFormat);
            broadcastExportStatusChanged(mContext, fileBaseName);
        }
    }

    private void updateStatus(ExportInfo info, ExportStatus status, String answer) {
        ContentValues values = new ContentValues();
        values.put(ExportStatusDatabaseManager.EXPORT_STATUS, status.name());
        if (answer != null) {
            values.put(ExportStatusDatabaseManager.ANSWER, answer);
        }
        exportStatusDatabaseManager.updateExportStatus(values, info);
    }

    OneTimeWorkRequest createWorkRequest(ExportInfo exportInfo) throws JSONException {

        Data inputData = new Data.Builder()
                .putString(ExportWorker.KEY_EXPORT_INFO, exportInfo.toJson())
                .build();


        NetworkType networkType = NetworkType.CONNECTED;
        if (exportInfo.getExportType() == ExportType.FILE) {
            networkType = NetworkType.NOT_REQUIRED;
        } else if (exportInfo.getExportType() == ExportType.GOOGLE_DRIVE && TrainingApplication.uploadToGoogleDriveOnlyOnWifi()) {
            networkType = NetworkType.UNMETERED;
        } else if (exportInfo.getExportType() == ExportType.DROPBOX && TrainingApplication.uploadToDropboxOnlyOnWifi()) {
            networkType = NetworkType.UNMETERED;
        }

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .build();

        return new OneTimeWorkRequest.Builder(ExportWorker.class)
                .setInputData(inputData)
                .setConstraints(constraints)
                .addTag(exportInfo.getFileBaseName())
                .addTag(exportInfo.toString())
                .build();
    }

    /*
    private synchronized void exportingFailed(@NonNull ExportInfo exportInfo, String answer) {
        //  update the DB accordingly
        ContentValues values = new ContentValues();

        values.put(ExportStatusDatabaseManager.EXPORT_STATUS, ExportStatus.FINISHED_FAILED.name());
        values.put(ExportStatusDatabaseManager.ANSWER, answer);

        exportStatusDatabaseManager.updateExportStatus(values, exportInfo);

        broadcastExportStatusChanged(mContext, fileBaseName);
    }
     */



    /** simple helper method to get the baseFileName from a given workoutId */
    private String getFileBaseName(long workoutId) {
        SQLiteDatabase db = WorkoutSummariesDatabaseManager.getInstance(mContext).getDatabase();

        try (Cursor cursor = db.query(WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.FILE_BASE_NAME},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null,
                null,
                null)) {
            return CursorUtils.mapFirst(cursor, null, c -> c.getString(0));
        }
    }
}
