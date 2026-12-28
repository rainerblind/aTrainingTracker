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

package com.atrainingtracker.trainingtracker.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.atrainingtracker.database.BaseDatabaseManager;
import com.atrainingtracker.database.SqliteConnectionConfig;
import com.atrainingtracker.database.SqliteSchemaUtils;
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator;
import android.database.sqlite.SQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData;
import com.atrainingtracker.database.CursorProvider;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils;
import com.google.android.gms.maps.model.LatLng;
import com.google.maps.android.PolyUtil;

import org.jetbrains.annotations.NotNull;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Orchestrates all persistent storage operations for high-level workout session metadata.
 *
 * This manager provides a thread-safe interface to the `WorkoutSummaries` and `ExtremumValues`
 * SQLite tables. It handles session identity, equipment links, analytical aggregates (extrema),
 * and spatial boundaries.
 *
 * Architectural Role: Primary data management layer for workout history summaries.
 * Threading: Methods should generally be called from background contexts to avoid UI block.
 */
public class WorkoutSummariesDatabaseManager extends BaseDatabaseManager<WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper> {
    private static final String TAG = "WorkoutSummariesDatabaseManager";
    private static final boolean DEBUG = TrainingApplication.getDebug(true);

    private static volatile WorkoutSummariesDatabaseManager cInstance;
    private Context mContext = null;

    /**
     * Protected constructor to allow subclassing in unit tests.
     */
    protected WorkoutSummariesDatabaseManager(Context context) {
        super(createDbHelper(context));
        if (context != null) {
            Context appContext = context.getApplicationContext();
            this.mContext = appContext != null ? appContext : context;
        }
    }

    @Nullable
    private static WorkoutSummariesDbHelper createDbHelper(@Nullable Context context) {
        if (context == null) return null;
        Context appContext = context.getApplicationContext();
        return new WorkoutSummariesDbHelper(appContext != null ? appContext : context);
    }

    /**
     * Provides the thread-safe singleton instance of the manager.
     * Uses double-checked locking for lazy initialization.
     *
     * @param context The application context.
     * @return The authoritative manager instance.
     */
    @NonNull
    public static WorkoutSummariesDatabaseManager getInstance(@NonNull Context context) {
        // Use double-checked locking for thread-safe lazy initialization.
        if (cInstance == null) {
            synchronized (WorkoutSummariesDatabaseManager.class) {
                if (cInstance == null) {
                    // Pass the application context to avoid memory leaks.
                    Context appContext = context.getApplicationContext();
                    cInstance = new WorkoutSummariesDatabaseManager(appContext != null ? appContext : context);
                }
            }
        }
        return cInstance;
    }

    public static void setInstanceForTesting(@Nullable WorkoutSummariesDatabaseManager instance) {
        synchronized (WorkoutSummariesDatabaseManager.class) {
            if (cInstance != null && cInstance != instance) {
                try {
                    cInstance.closeDatabase();
                } catch (Throwable ignored) {
                }
            }
            cInstance = instance;
        }
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////
    // some high level helper methods
    ////////////////////////////////////////////////////////////////////////////////////////////////

    /**
     * Persists all user-editable and analytical fields for a workout session.
     *
     * Implementation: Updates the primary session row with current metadata, including
     * sport identity, equipment links, descriptive text, and spatial bounding boxes.
     *
     * @param workoutData The exhaustive session data to persist.
     */
    public void updateWorkoutData(WorkoutData workoutData) {
        if (DEBUG) Log.i(TAG, "updateWorkoutData for workoutId: " + workoutData.getId());

        ContentValues values = new ContentValues();

        // workout name
        values.put(WorkoutSummaries.WORKOUT_NAME, workoutData.getWorkoutName());

        // sport and equipment
        values.put(WorkoutSummaries.SPORT_ID, workoutData.getSportId());
        values.put(WorkoutSummaries.B_SPORT, workoutData.getBSportType().name());
        long equipmentId = workoutData.getEquipmentId();
        if (equipmentId == -1) {  // when the equipmentId is -1, the link to the equipment is removed.
            values.putNull(WorkoutSummaries.EQUIPMENT_ID);
        }
        else {
            values.put(WorkoutSummaries.EQUIPMENT_ID, equipmentId);
        }

        // description, goal, and method
        values.put(WorkoutSummaries.DESCRIPTION, workoutData.getDescription());
        values.put(WorkoutSummaries.GOAL, workoutData.getGoal());
        values.put(WorkoutSummaries.METHOD, workoutData.getMethod());

        // commute and trainer
        values.put(WorkoutSummaries.COMMUTE, workoutData.getCommute());
        values.put(WorkoutSummaries.TRAINER, workoutData.getTrainer());

        // race (ATT-2005)
        values.put(WorkoutSummaries.RACE, workoutData.getRace() ? 1 : 0);

        // epic (ATT-9021 / REQ-DAT-050.1)
        values.put(WorkoutSummaries.EPIC, workoutData.getEpic() ? 1 : 0);

        // excludeFromPrs (ATT-9817 / REQ-DAT-053.2) & powerOutlierState (ATT-10641 / REQ-DAT-053.7)
        values.put(WorkoutSummaries.EXCLUDE_FROM_PRS, workoutData.getExcludeFromPrs() ? 1 : 0);
        values.put(WorkoutSummaries.POWER_OUTLIER_STATE, workoutData.getPowerOutlierState().getDbCode());

        // rpe and feel (ATT-6879)
        if (workoutData.getRpe() != null) {
            values.put(WorkoutSummaries.RPE, workoutData.getRpe());
        } else {
            values.putNull(WorkoutSummaries.RPE);
        }
        if (workoutData.getFeel() != null) {
            values.put(WorkoutSummaries.FEEL, workoutData.getFeel());
        } else {
            values.putNull(WorkoutSummaries.FEEL);
        }

        // source (ATT-2186)
        if (workoutData.getSource() != null) {
            values.put(WorkoutSummaries.SOURCE, workoutData.getSource().name());
        }

        // individual Strava upload
        values.put(WorkoutSummaries.UPLOAD_TO_STRAVA, workoutData.getUploadToStrava());

        // cluster association (SCRUM-191)
        values.put(WorkoutSummaries.CLUSTER_ID, workoutData.getClusterId());

        // spatial bounds (ATT-352)
        if (workoutData.getMinLat() != null) values.put(WorkoutSummaries.BOUND_MIN_LAT, workoutData.getMinLat());
        if (workoutData.getMinLng() != null) values.put(WorkoutSummaries.BOUND_MIN_LNG, workoutData.getMinLng());
        if (workoutData.getMaxLat() != null) values.put(WorkoutSummaries.BOUND_MAX_LAT, workoutData.getMaxLat());
        if (workoutData.getMaxLng() != null) values.put(WorkoutSummaries.BOUND_MAX_LNG, workoutData.getMaxLng());

        getDatabase().update(WorkoutSummaries.TABLE,
                values,
                WorkoutSummaries.C_ID + "=" + workoutData.getId(),
                null);
    }

    /**
     * Persists or updates the deduplicated JSON diagnostic recording errors payload for a workout (REQ-TRK-053.1).
     */
    public void updateRecordingErrors(long workoutId, String errorsJson) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.RECORDING_ERRORS, errorsJson);
        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Clears any persisted diagnostic recording errors for a workout, setting it to NULL (REQ-TRK-053.1).
     */
    public void clearRecordingErrors(long workoutId) {
        ContentValues values = new ContentValues();
        values.putNull(WorkoutSummaries.RECORDING_ERRORS);
        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Persists Polar H10 retry sync pending metadata when stop-time backfill times out (REQ-SET-106.1, ATT-7919).
     */
    public void setPolarSyncPending(long workoutId, @Nullable String polarDeviceId, @Nullable String polarExerciseId, long expectedStartMs, long expectedEndMs) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.POLAR_DEVICE_ID, polarDeviceId);
        values.put(WorkoutSummaries.POLAR_EXERCISE_ID, polarExerciseId);
        values.put(WorkoutSummaries.POLAR_EXPECTED_START_MS, expectedStartMs);
        values.put(WorkoutSummaries.POLAR_EXPECTED_END_MS, expectedEndMs);
        values.put(WorkoutSummaries.POLAR_SYNC_PENDING, 1);
        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Clears Polar H10 retry sync pending flag for a workout (REQ-SET-106.3, REQ-SET-106.4, ATT-7919).
     */
    public void clearPolarSyncPending(long workoutId) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.POLAR_SYNC_PENDING, 0);
        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Updates swim metrics and sport classification in WorkoutSummaries (REQ-SET-111, ATT-8001).
     */
    public void updateSwimMetrics(long workoutId, long sportId, @NonNull String bSportName, double distanceTotalM, int laps, double avgSpeedMps) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.SPORT_ID, sportId);
        values.put(WorkoutSummaries.B_SPORT, bSportName);
        values.put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceTotalM);
        values.put(WorkoutSummaries.LAPS, laps);
        values.put(WorkoutSummaries.SPEED_AVERAGE_mps, avgSpeedMps);
        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * In-memory record representing pending Polar H10 sync metadata (REQ-SET-106.1, ATT-7919).
     */
    public static class PolarPendingSyncData {
        @Nullable public final String deviceId;
        @Nullable public final String exerciseId;
        public final long expectedStartMs;
        public final long expectedEndMs;
        public final boolean isPending;

        public PolarPendingSyncData(@Nullable String deviceId, @Nullable String exerciseId, long expectedStartMs, long expectedEndMs, boolean isPending) {
            this.deviceId = deviceId;
            this.exerciseId = exerciseId;
            this.expectedStartMs = expectedStartMs;
            this.expectedEndMs = expectedEndMs;
            this.isPending = isPending;
        }
    }

    /**
     * Retrieves pending Polar H10 sync metadata for a workout (REQ-SET-106.3, ATT-7919).
     */
    @Nullable
    public PolarPendingSyncData getPolarPendingSyncData(long workoutId) {
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                new String[]{
                        WorkoutSummaries.POLAR_DEVICE_ID,
                        WorkoutSummaries.POLAR_EXERCISE_ID,
                        WorkoutSummaries.POLAR_EXPECTED_START_MS,
                        WorkoutSummaries.POLAR_EXPECTED_END_MS,
                        WorkoutSummaries.POLAR_SYNC_PENDING
                },
                WorkoutSummaries.C_ID + "=?",
                new String[]{String.valueOf(workoutId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String devId = cursor.getString(0);
                String exId = cursor.getString(1);
                long startMs = cursor.getLong(2);
                long endMs = cursor.getLong(3);
                boolean pending = cursor.getInt(4) == 1;
                return new PolarPendingSyncData(devId, exId, startMs, endMs, pending);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting polar pending sync data for workout " + workoutId, e);
        }
        return null;
    }

    /**
     * Applies an inferred identity (Equipment, Strava) to a workout based on its SportType.
     * Use this during learning or cluster assignment (SCRUM-200).
     */
    public void applyInferredIdentity(long workoutId, EquipmentAndSportTypeDiscoveryManager.InferredIdentity identity) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.SPORT_ID, identity.getSportId());
        values.put(WorkoutSummaries.B_SPORT, identity.getBSportType().name());

        long equipmentId = identity.getEquipmentId();
        if (equipmentId == -1) {
            values.putNull(WorkoutSummaries.EQUIPMENT_ID);
        } else {
            values.put(WorkoutSummaries.EQUIPMENT_ID, equipmentId);
        }

        SQLiteDatabase db = getDatabase();
        String[] idArg = new String[]{String.valueOf(workoutId)};
        db.beginTransaction();
        try {
            // Only populate UPLOAD_TO_STRAVA when undecided (SQL NULL or -1); preserve explicit 0 opt-out / 1 opt-in (ATT-9150, ATT-1116, REQ-STB-060.4.1)
            try (Cursor c = db.query(WorkoutSummaries.TABLE, new String[]{WorkoutSummaries.UPLOAD_TO_STRAVA},
                    WorkoutSummaries.C_ID + "=?", idArg, null, null, null)) {
                if (!c.moveToFirst()) return;
                if (c.isNull(0) || c.getInt(0) == -1) {
                    values.put(WorkoutSummaries.UPLOAD_TO_STRAVA, identity.getUploadToStrava());
                }
            }
            db.update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", idArg);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Finds the most frequent sportId associated with a specific cluster.
     * Used to refine the "probable sport" for a route family.
     * It's safer to do it in WorkoutClusterEngine.migrateHistory
     */
    public long getMostFrequentSportIdForCluster(long clusterId) {
        if (clusterId == -1) return -1;
        String sql = "SELECT " + WorkoutSummaries.SPORT_ID + ", COUNT(*) as cnt FROM " + WorkoutSummaries.TABLE +
                " WHERE " + WorkoutSummaries.CLUSTER_ID + " = ?" +
                " GROUP BY " + WorkoutSummaries.SPORT_ID +
                " ORDER BY cnt DESC LIMIT 1";
        try (Cursor cursor = getDatabase().rawQuery(sql, new String[]{String.valueOf(clusterId)})) {
            if (cursor.moveToFirst()) {
                return cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID));
            }
        }
        return -1;
    }

    /**
     * Clears the cluster ID for any workout linked to it (SCRUM-217).
     */
    public int clearClusterLink(long clusterId) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.CLUSTER_ID, -1L);
        return getDatabase().update(WorkoutSummaries.TABLE, values,
                WorkoutSummaries.CLUSTER_ID + "=?", new String[]{String.valueOf(clusterId)});
    }

    /**
     * Reassigns all workouts linked to source cluster ID to target cluster ID (ATT-5666 / REQ-SET-089).
     *
     * @param sourceId the source cluster ID whose workouts should be reassigned
     * @param targetId the target cluster ID to assign the workouts to
     * @return the number of updated rows
     */
    public int reassignClusterWorkouts(long sourceId, long targetId) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.CLUSTER_ID, targetId);
        return getDatabase().update(WorkoutSummaries.TABLE, values,
                WorkoutSummaries.CLUSTER_ID + "=?", new String[]{String.valueOf(sourceId)});
    }

    /**
     * Reassigns specific workouts to a new cluster (REQ-SET-096.5, ATT-5900).
     *
     * @param workoutIds list of workout IDs to reassign
     * @param newClusterId the target cluster ID
     * @return the number of updated rows
     */
    public int reassignWorkoutsToCluster(@NonNull List<Long> workoutIds, long newClusterId) {
        if (workoutIds.isEmpty()) {
            return 0;
        }
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.CLUSTER_ID, newClusterId);
        SQLiteDatabase db = getDatabase();
        int updated = 0;
        db.beginTransaction();
        try {
            for (Long id : workoutIds) {
                updated += db.update(WorkoutSummaries.TABLE, values,
                        WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(id)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return updated;
    }

    /**
     * Calculates comprehensive performance, volume, and recency statistics for all Workout Clusters (REQ-SET-068).
     *
     * @return Map of clusterId to WorkoutClusterStats.
     */
    @NonNull
    public Map<Long, WorkoutClusterStats> getWorkoutClusterStatsForAllClusters() {
        Map<Long, WorkoutClusterStats> results = new HashMap<>();
        String sql = "SELECT " +
                WorkoutSummaries.CLUSTER_ID + ", " +
                "COUNT(*) AS cnt, " +
                "MAX(strftime('%s', " + WorkoutSummaries.TIME_START + ")) AS lastHitEpochS, " +
                "MAX(" + WorkoutSummaries.TIME_START + ") AS lastHitDateStr, " +
                "AVG(" + WorkoutSummaries.SPEED_AVERAGE_mps + ") AS avgSpeedMps, " +
                "AVG(" + WorkoutSummaries.TIME_ACTIVE_s + ") AS avgDurationSec, " +
                "MIN(CASE WHEN " + WorkoutSummaries.FINISHED + " = 1 AND " + WorkoutSummaries.TIME_ACTIVE_s + " > 0 THEN " + WorkoutSummaries.TIME_ACTIVE_s + " ELSE NULL END) AS bestDurationSec, " +
                "SUM(" + WorkoutSummaries.DISTANCE_TOTAL_m + ") AS totalDistanceMeters, " +
                "SUM(" + WorkoutSummaries.ASCENDING + ") AS totalAscentMeters, " +
                "SUM(" + WorkoutSummaries.TIME_ACTIVE_s + ") AS totalActiveTimeSec " +
                "FROM " + WorkoutSummaries.TABLE + " " +
                "WHERE " + WorkoutSummaries.CLUSTER_ID + " > 0 " +
                "GROUP BY " + WorkoutSummaries.CLUSTER_ID;

        try (Cursor cursor = getDatabase().rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long clusterId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CLUSTER_ID));
                int workoutCount = cursor.getInt(cursor.getColumnIndexOrThrow("cnt"));

                int epochCol = cursor.getColumnIndexOrThrow("lastHitEpochS");
                Long lastHitEpochS = cursor.isNull(epochCol) ? null : cursor.getLong(epochCol);

                int dateCol = cursor.getColumnIndexOrThrow("lastHitDateStr");
                String lastHitDateStr = cursor.isNull(dateCol) ? null : cursor.getString(dateCol);

                int speedCol = cursor.getColumnIndexOrThrow("avgSpeedMps");
                double avgSpeedMps = cursor.isNull(speedCol) ? 0.0 : cursor.getDouble(speedCol);

                int avgDurCol = cursor.getColumnIndexOrThrow("avgDurationSec");
                long avgDurationSec = cursor.isNull(avgDurCol) ? 0L : cursor.getLong(avgDurCol);

                int bestDurCol = cursor.getColumnIndexOrThrow("bestDurationSec");
                Long bestDurationSec = cursor.isNull(bestDurCol) ? null : cursor.getLong(bestDurCol);

                int distCol = cursor.getColumnIndexOrThrow("totalDistanceMeters");
                double totalDistanceMeters = cursor.isNull(distCol) ? 0.0 : cursor.getDouble(distCol);

                int ascentCol = cursor.getColumnIndexOrThrow("totalAscentMeters");
                long totalAscentMeters = cursor.isNull(ascentCol) ? 0L : cursor.getLong(ascentCol);

                int activeTimeCol = cursor.getColumnIndexOrThrow("totalActiveTimeSec");
                long totalActiveTimeSec = cursor.isNull(activeTimeCol) ? 0L : cursor.getLong(activeTimeCol);

                WorkoutClusterStats stats = new WorkoutClusterStats(
                        clusterId,
                        workoutCount,
                        lastHitEpochS,
                        lastHitDateStr,
                        avgSpeedMps,
                        avgDurationSec,
                        bestDurationSec,
                        totalDistanceMeters,
                        totalAscentMeters,
                        totalActiveTimeSec
                );
                results.put(clusterId, stats);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error calculating workout cluster stats", e);
        }
        return results;
    }

    /**
     * Calculates performance, volume, and recency statistics for a single Workout Cluster (REQ-SET-068).
     *
     * @param clusterId The ID of the workout cluster.
     * @return WorkoutClusterStats for the cluster, or default empty stats if none found.
     */
    @NonNull
    public WorkoutClusterStats getWorkoutClusterStats(long clusterId) {
        if (clusterId <= 0) {
            return new WorkoutClusterStats(clusterId, 0, null, null, 0.0, 0L, null, 0.0, 0L, 0L);
        }
        String sql = "SELECT " +
                WorkoutSummaries.CLUSTER_ID + ", " +
                "COUNT(*) AS cnt, " +
                "MAX(strftime('%s', " + WorkoutSummaries.TIME_START + ")) AS lastHitEpochS, " +
                "MAX(" + WorkoutSummaries.TIME_START + ") AS lastHitDateStr, " +
                "AVG(" + WorkoutSummaries.SPEED_AVERAGE_mps + ") AS avgSpeedMps, " +
                "AVG(" + WorkoutSummaries.TIME_ACTIVE_s + ") AS avgDurationSec, " +
                "MIN(CASE WHEN " + WorkoutSummaries.FINISHED + " = 1 AND " + WorkoutSummaries.TIME_ACTIVE_s + " > 0 THEN " + WorkoutSummaries.TIME_ACTIVE_s + " ELSE NULL END) AS bestDurationSec, " +
                "SUM(" + WorkoutSummaries.DISTANCE_TOTAL_m + ") AS totalDistanceMeters, " +
                "SUM(" + WorkoutSummaries.ASCENDING + ") AS totalAscentMeters, " +
                "SUM(" + WorkoutSummaries.TIME_ACTIVE_s + ") AS totalActiveTimeSec " +
                "FROM " + WorkoutSummaries.TABLE + " " +
                "WHERE " + WorkoutSummaries.CLUSTER_ID + " = ?";

        try (Cursor cursor = getDatabase().rawQuery(sql, new String[]{String.valueOf(clusterId)})) {
            if (cursor.moveToFirst()) {
                int countCol = cursor.getColumnIndexOrThrow("cnt");
                int workoutCount = cursor.getInt(countCol);
                if (workoutCount > 0) {
                    int epochCol = cursor.getColumnIndexOrThrow("lastHitEpochS");
                    Long lastHitEpochS = cursor.isNull(epochCol) ? null : cursor.getLong(epochCol);

                    int dateCol = cursor.getColumnIndexOrThrow("lastHitDateStr");
                    String lastHitDateStr = cursor.isNull(dateCol) ? null : cursor.getString(dateCol);

                    int speedCol = cursor.getColumnIndexOrThrow("avgSpeedMps");
                    double avgSpeedMps = cursor.isNull(speedCol) ? 0.0 : cursor.getDouble(speedCol);

                    int avgDurCol = cursor.getColumnIndexOrThrow("avgDurationSec");
                    long avgDurationSec = cursor.isNull(avgDurCol) ? 0L : cursor.getLong(avgDurCol);

                    int bestDurCol = cursor.getColumnIndexOrThrow("bestDurationSec");
                    Long bestDurationSec = cursor.isNull(bestDurCol) ? null : cursor.getLong(bestDurCol);

                    int distCol = cursor.getColumnIndexOrThrow("totalDistanceMeters");
                    double totalDistanceMeters = cursor.isNull(distCol) ? 0.0 : cursor.getDouble(distCol);

                    int ascentCol = cursor.getColumnIndexOrThrow("totalAscentMeters");
                    long totalAscentMeters = cursor.isNull(ascentCol) ? 0L : cursor.getLong(ascentCol);

                    int activeTimeCol = cursor.getColumnIndexOrThrow("totalActiveTimeSec");
                    long totalActiveTimeSec = cursor.isNull(activeTimeCol) ? 0L : cursor.getLong(activeTimeCol);

                    return new WorkoutClusterStats(
                            clusterId,
                            workoutCount,
                            lastHitEpochS,
                            lastHitDateStr,
                            avgSpeedMps,
                            avgDurationSec,
                            bestDurationSec,
                            totalDistanceMeters,
                            totalAscentMeters,
                            totalActiveTimeSec
                    );
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error calculating stats for cluster " + clusterId, e);
        }
        return new WorkoutClusterStats(clusterId, 0, null, null, 0.0, 0L, null, 0.0, 0L, 0L);
    }

    /**
     * Retrieves a cursor for a specific workout ID.
     */
    @CursorProvider
    public Cursor getWorkoutCursor(long workoutId) {
        return getDatabase().query(WorkoutSummaries.TABLE,
                null,
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null);
    }

    /**
     * Returns a cursor for all workouts sorted descending (newest first).
     */
    @CursorProvider
    public Cursor getCursorForAllWorkouts() {
        return getDatabase().query(
                WorkoutSummaries.TABLE,
                null, null, null, null, null,
                WorkoutSummaries.TIME_START + " DESC"
        );
    }

    /**
     * Returns a cursor for all workouts sorted ascending (oldest first).
     */
    @CursorProvider
    public Cursor getCursorForAllWorkoutsAsc() {
        return getDatabase().query(
                WorkoutSummaries.TABLE,
                null, null, null, null, null,
                WorkoutSummaries.TIME_START + " ASC"
        );
    }

    /**
     * Returns the total count of finished workouts in WorkoutSummaries.
     * Used by GarageLeagueDetector and summary analytics.
     */
    public int getFinishedWorkoutCount() {
        String query = "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE + " WHERE " + WorkoutSummaries.FINISHED + " = 1";
        try (Cursor c = getDatabase().rawQuery(query, null)) {
            return (c != null && c.moveToFirst()) ? c.getInt(0) : 0;
        } catch (Exception e) {
            Log.e(TAG, "Error querying finished workout count: " + e.getMessage(), e);
            return 0;
        }
    }

    /** Returns true if a finished workout started on [localDate] in the default local timezone (ATT-9798 / REQ-UI-525.3). */
    public boolean hasWorkoutOnDate(@NonNull LocalDate localDate) { return hasWorkoutOnDate(localDate, ZoneId.systemDefault()); }

    /** Returns true if a finished workout started on [localDate] in [zoneId] (converting UTC timeStart to local day bounds). */
    public boolean hasWorkoutOnDate(@NonNull LocalDate localDate, @NonNull ZoneId zoneId) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) return false;
        long startS = localDate.atStartOfDay(zoneId).toInstant().getEpochSecond();
        long endS = localDate.plusDays(1).atStartOfDay(zoneId).toInstant().getEpochSecond();
        String query = "SELECT 1 FROM " + WorkoutSummaries.TABLE + " WHERE " + WorkoutSummaries.FINISHED + " = 1 AND "
                + WorkoutSummaries.TIME_START + " IS NOT NULL AND CAST(strftime('%s', " + WorkoutSummaries.TIME_START
                + ") AS INTEGER) >= ? AND CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) < ? LIMIT 1";
        try (Cursor c = db.rawQuery(query, new String[]{String.valueOf(startS), String.valueOf(endS)})) {
            return c != null && c.moveToFirst();
        } catch (Exception e) { Log.e(TAG, "Error checking workout on date: " + localDate, e); return false; }
    }

    /**
     * Returns the total count of finished workouts for a specific sportId.
     * Used for milestone workout auto-naming and jubilee celebration tracking (REQ-REV-001 / ATT-2308).
     */
    public int getFinishedWorkoutCountForSport(long sportId) {
        String query = "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE +
                " WHERE " + WorkoutSummaries.FINISHED + " = 1 AND " + WorkoutSummaries.SPORT_ID + " = ?";
        try (Cursor c = getDatabase().rawQuery(query, new String[]{String.valueOf(sportId)})) {
            return (c != null && c.moveToFirst()) ? c.getInt(0) : 0;
        } catch (Exception e) {
            Log.e(TAG, "Error querying finished workout count for sport " + sportId + ": " + e.getMessage(), e);
            return 0;
        }
    }

    /**
     * Returns the total count of finished workouts for a BSportType.
     * Used for milestone tracking when sportId is ambiguous or unassigned (REQ-REV-001 / ATT-2308).
     */
    public int getFinishedWorkoutCountForSportType(BSportType bSportType) {
        if (bSportType == null || bSportType == BSportType.UNKNOWN) {
            return 0;
        }
        String query = "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE +
                " WHERE " + WorkoutSummaries.FINISHED + " = 1 AND " + WorkoutSummaries.B_SPORT + " = ?";
        try (Cursor c = getDatabase().rawQuery(query, new String[]{bSportType.name()})) {
            return (c != null && c.moveToFirst()) ? c.getInt(0) : 0;
        } catch (Exception e) {
            Log.e(TAG, "Error querying finished workout count for sport type " + bSportType + ": " + e.getMessage(), e);
            return 0;
        }
    }

    /**
     * Returns a cursor for all workouts within a specific time range.
     * Used for hierarchical periods (ATT-346) and analytical rollups.
     *
     * @param startTimeS Start of range in seconds.
     * @param endTimeS End of range in seconds.
     * @return A cursor sorted by start time ascending.
     */
    @CursorProvider
    public Cursor getWorkoutsInRangeCursor(long startTimeS, long endTimeS) {
        String selection = "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) >= CAST(? AS INTEGER) AND " +
                "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) <= CAST(? AS INTEGER) AND " +
                WorkoutSummaries.FINISHED + " = 1";
        String[] selectionArgs = {String.valueOf(startTimeS), String.valueOf(endTimeS)};
        return getDatabase().query(
                WorkoutSummaries.TABLE,
                null, selection, selectionArgs, null, null,
                WorkoutSummaries.TIME_START + " ASC"
        );
    }

    @Nullable
    public String getBaseFileName(long workoutId) {
        return getBaseFileName(getDatabase(), workoutId);
    }

    @Nullable
    public String getBaseFileName(SQLiteDatabase db, long workoutId) {
        if (DEBUG) Log.i(TAG, "getBaseFileName for workoutId: " + workoutId);

        String baseFileName = null;

        try (Cursor cursor = db.query(WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.FILE_BASE_NAME},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                baseFileName = cursor.getString(cursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME));
            }
        } // Cursor is closed here, even if an exception occurs.

        return baseFileName;

    }

    /**
     * Returns a set of all non-null, lowercased fileBaseNames stored in WorkoutSummaries (REQ-MIG-050.1).
     * Used for zero-I/O in-memory deduplication during bulk import operations.
     */
    @NonNull
    public java.util.Set<String> getAllFileBaseNames() {
        java.util.Set<String> baseNames = new java.util.HashSet<>();
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.FILE_BASE_NAME},
                WorkoutSummaries.FILE_BASE_NAME + " IS NOT NULL",
                null,
                null, null, null)) {
            int colIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME);
            while (cursor.moveToNext()) {
                String name = cursor.getString(colIdx);
                if (name != null && !name.trim().isEmpty()) {
                    baseNames.add(name.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching all fileBaseNames: " + e.getMessage(), e);
        }
        return baseNames;
    }


    @Nullable
    public Double getDouble(long workoutId, String key) {
        if (DEBUG) Log.i(TAG, "getDouble for workoutId: " + workoutId + ", " + key);

        Double value = null;

        try(Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(key);
                if (!cursor.isNull(index)) {
                    value = cursor.getDouble(index);
                }
            }
        } // Cursor is closed here, even if an exception occurs.

        return value;
    }

    @Nullable
    public Double getDouble(@Nullable String baseFileName, String key) {
        if (DEBUG) Log.i(TAG, "getDouble for baseFileName: " + baseFileName + ", " + key);

        if (baseFileName == null) {
            Log.d(TAG, "WTF: baseFileName is null!");
            return null;
        }

        Double value = null;

        try(Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.FILE_BASE_NAME + "=?",
                new String[]{baseFileName},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(key);
                if (!cursor.isNull(index)) {
                    value = cursor.getDouble(index);
                }
            }
        }

        return value;
    }

    @Nullable
    public String getString(long workoutId, String key) {
        if (DEBUG) Log.i(TAG, "getString(" + workoutId + ", " + key + ")");

        String value = null;

        try (Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null,
                null,
                null)) {

            if (cursor.moveToFirst()) {
                value = cursor.getString(cursor.getColumnIndex(key));
            }
        }

        return value;
    }

    @Nullable
    public Integer getInt(long workoutId, String key) {
        if (DEBUG) Log.i(TAG, "getInt for workoutId: " + workoutId + ", " + key);

        Integer value = null;

        try(Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(key);
                if (!cursor.isNull(index)) {
                    value = cursor.getInt(index);
                }
            }
        }

        return value;
    }

    @Nullable
    public Integer getInt(@Nullable String baseFileName, String key) {
        if (DEBUG) Log.i(TAG, "getInt for baseFileName: " + baseFileName + ", " + key);

        if (baseFileName == null) {
            return null;
        }

        Integer value = null;

        try (Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.FILE_BASE_NAME + "=?",
                new String[]{baseFileName},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(key);
                if (!cursor.isNull(index)) {
                    value = cursor.getInt(index);
                }
            }
        }

        return value;
    }

    @Nullable
    public Long getLong(long workoutId, String key) {
        if (DEBUG) Log.i(TAG, "getLong for workoutId: " + workoutId + ", " + key);

        Long value = null;

        try(Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{key},
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(key);
                if (!cursor.isNull(index)) {
                    value = cursor.getLong(index);
                }
            }
        }

        return value;
    }

    /**
     * Retrieves the authoritative count of workouts currently assigned to a cluster (ATT-318).
     */
    public int getWorkoutCountForCluster(long clusterId) {
        if (clusterId <= 0) return 0;
        try (Cursor cursor = getDatabase().rawQuery(
                "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE + " WHERE " + WorkoutSummaries.CLUSTER_ID + " = ?",
                new String[]{String.valueOf(clusterId)})) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        }
        return 0;
    }

    /**
     * Retrieves the authoritative workout counts for all clusters in one query (ATT-318).
     */
    public java.util.Map<Long, Integer> getWorkoutCountsForAllClusters() {
        java.util.Map<Long, Integer> counts = new java.util.HashMap<>();
        try (Cursor cursor = getDatabase().rawQuery(
                "SELECT " + WorkoutSummaries.CLUSTER_ID + ", COUNT(*) FROM " + WorkoutSummaries.TABLE +
                " WHERE " + WorkoutSummaries.CLUSTER_ID + " > 0 GROUP BY " + WorkoutSummaries.CLUSTER_ID,
                null)) {
            while (cursor.moveToNext()) {
                counts.put(cursor.getLong(0), cursor.getInt(1));
            }
        }
        return counts;
    }

    /**
     * Retrieves the peak value (Min/Mean/Max) for a specific sensor in a workout.
     */
    @Nullable
    public Double getExtremaValue(long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType) {
        return getExtremaValue(getDatabase(), workoutId, sensorType, extremaType);
    }

    /**
     * Retrieves the athlete's historical peak power PR benchmarks (5s, 1m, 5m, 20m) across eligible past workouts
     * enforcing duration-dependent physiological ceilings and `excludeFromPrs = 0` (`REQ-TRK-058.6`, `REQ-DAT-052.5`, `REQ-DAT-053.1`/`.2`).
     */
    @NonNull
    public Map<Integer, Double> getHistoricalPowerBenchmarks() {
        return WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks(getDatabase());
    }

    /**
     * Retrieves the peak value using an explicit database connection.
     */
    @Nullable
    public Double getExtremaValue(SQLiteDatabase db, long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType) {
        Double extremaValue = null;

        try(Cursor cursor = db.query(WorkoutSummaries.TABLE_EXTREMA_VALUES,
                new String[]{WorkoutSummaries.VALUE},
                WorkoutSummaries.WORKOUT_ID + "=? AND " + WorkoutSummaries.SENSOR_TYPE + "=? AND " + WorkoutSummaries.EXTREMA_TYPE + "=?",
                new String[]{Long.toString(workoutId), sensorType.name(), extremaType.name()},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndexOrThrow(WorkoutSummaries.VALUE);
                if (!cursor.isNull(index)) {
                    extremaValue = cursor.getDouble(index);
                }
                if (DEBUG)
                    Log.i(TAG, "got " + extremaValue + " for " + extremaType.name() + " " + sensorType.name() + " of workout " + workoutId);
            } else {
                if (DEBUG)
                    Log.d(TAG, "there seems to be no entry for " + extremaType.name() + " " + sensorType.name() + " in workout " + workoutId);
            }
        }
        return extremaValue;
    }

    /**
     * Retrieves the geographical position associated with a sensor peak.
     */
    @Nullable
    public LatLng getExtremaPosition(long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType) {
        LatLng position = null;

        try(Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE_EXTREMA_VALUES,
                new String[]{WorkoutSummaries.LATITUDE, WorkoutSummaries.LONGITUDE},
                WorkoutSummaries.WORKOUT_ID + "=? AND " + WorkoutSummaries.SENSOR_TYPE + "=? AND " + WorkoutSummaries.EXTREMA_TYPE + "=?",
                new String[]{Long.toString(workoutId), sensorType.name(), extremaType.name()},
                null, null, null)) {

            if (cursor.moveToFirst()) {
                int latIdx = cursor.getColumnIndex(WorkoutSummaries.LATITUDE);
                int lonIdx = cursor.getColumnIndex(WorkoutSummaries.LONGITUDE);
                if (!cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                    position = new LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx));
                }
            }
        }
        return position;
    }

    /**
     * ATT-1734 / REQ-DAT-016: Retrieves all valid starting coordinates across all recorded workouts.
     * Queries TABLE_EXTREMA_VALUES where SENSOR_TYPE is LATITUDE, EXTREMA_TYPE is START,
     * and both LATITUDE and LONGITUDE are non-null.
     */
    @NonNull
    public List<LatLng> getAllWorkoutStartLocations() {
        SQLiteDatabase db = getDatabase();
        if (db == null) {
            throw new IllegalStateException("WorkoutSummaries database is unavailable");
        }
        List<LatLng> locations = new LinkedList<>();
        String selection = WorkoutSummaries.SENSOR_TYPE + "=? AND " + WorkoutSummaries.EXTREMA_TYPE + "=? AND "
                + WorkoutSummaries.LATITUDE + " IS NOT NULL AND " + WorkoutSummaries.LONGITUDE + " IS NOT NULL";
        String[] selectionArgs = new String[]{SensorType.LATITUDE.name(), ExtremaType.START.name()};

        try (Cursor cursor = db.query(WorkoutSummaries.TABLE_EXTREMA_VALUES,
                new String[]{WorkoutSummaries.LATITUDE, WorkoutSummaries.LONGITUDE},
                selection, selectionArgs, null, null, null)) {

            if (cursor != null) {
                int latIdx = cursor.getColumnIndex(WorkoutSummaries.LATITUDE);
                int lonIdx = cursor.getColumnIndex(WorkoutSummaries.LONGITUDE);
                while (cursor.moveToNext()) {
                    if (latIdx != -1 && lonIdx != -1 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                        locations.add(new LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx)));
                    }
                }
            }
        }
        return locations;
    }

    /**
     * ATT-3859 / REQ-UI-401.2: Retrieves lightweight training load summaries for all finished workouts
     * in a single batch query to populate the Performance Management Chart (PMC).
     */
    @NonNull
    public List<com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample> getWorkoutTrainingLoadRecords() {
        List<com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample> results = new ArrayList<>();
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return results;
        }

        String sql = "SELECT w." + WorkoutSummaries.C_ID + ", "
                + "CAST(strftime('%s', w." + WorkoutSummaries.TIME_START + ") AS INTEGER) * 1000 AS start_ms, "
                + "IFNULL(w." + WorkoutSummaries.TIME_ACTIVE_s + ", 0) AS active_s, "
                + "w." + WorkoutSummaries.RPE + " AS workout_rpe, "
                + "w." + WorkoutSummaries.B_SPORT + " AS workout_bsport, "
                + "MAX(CASE WHEN e." + WorkoutSummaries.SENSOR_TYPE + " = 'TSS' AND e." + WorkoutSummaries.EXTREMA_TYPE + " IN ('END', 'AVG', 'MAX') THEN e." + WorkoutSummaries.VALUE + " END) AS power_tss, "
                + "MAX(CASE WHEN e." + WorkoutSummaries.SENSOR_TYPE + " = 'NORMALIZED_POWER' AND e." + WorkoutSummaries.EXTREMA_TYPE + " IN ('END', 'AVG') THEN e." + WorkoutSummaries.VALUE + " END) AS np_watts, "
                + "MAX(CASE WHEN e." + WorkoutSummaries.SENSOR_TYPE + " = 'POWER' AND e." + WorkoutSummaries.EXTREMA_TYPE + " = 'AVG' THEN e." + WorkoutSummaries.VALUE + " END) AS avg_power, "
                + "MAX(CASE WHEN e." + WorkoutSummaries.SENSOR_TYPE + " = 'HR' AND e." + WorkoutSummaries.EXTREMA_TYPE + " = 'AVG' THEN e." + WorkoutSummaries.VALUE + " END) AS avg_hr "
                + "FROM " + WorkoutSummaries.TABLE + " w "
                + "LEFT JOIN " + WorkoutSummaries.TABLE_EXTREMA_VALUES + " e ON w." + WorkoutSummaries.C_ID + " = e." + WorkoutSummaries.WORKOUT_ID + " "
                + "WHERE w." + WorkoutSummaries.FINISHED + " = 1 "
                + "GROUP BY w." + WorkoutSummaries.C_ID + " "
                + "ORDER BY start_ms ASC";

        try (Cursor cursor = db.rawQuery(sql, null)) {
            if (cursor != null) {
                int startMsIdx = cursor.getColumnIndex("start_ms");
                int activeSIdx = cursor.getColumnIndex("active_s");
                int rpeIdx = cursor.getColumnIndex("workout_rpe");
                int bSportIdx = cursor.getColumnIndex("workout_bsport");
                int tssIdx = cursor.getColumnIndex("power_tss");
                int npIdx = cursor.getColumnIndex("np_watts");
                int pwrIdx = cursor.getColumnIndex("avg_power");
                int hrIdx = cursor.getColumnIndex("avg_hr");

                while (cursor.moveToNext()) {
                    long startMs = (startMsIdx != -1 && !cursor.isNull(startMsIdx)) ? cursor.getLong(startMsIdx) : 0L;
                    int activeS = (activeSIdx != -1 && !cursor.isNull(activeSIdx)) ? cursor.getInt(activeSIdx) : 0;
                    Integer rpe = (rpeIdx != -1 && !cursor.isNull(rpeIdx)) ? cursor.getInt(rpeIdx) : null;
                    String rawBSport = (bSportIdx != -1 && !cursor.isNull(bSportIdx)) ? cursor.getString(bSportIdx) : null;
                    BSportType bSportType = BSportType.UNKNOWN;
                    if (rawBSport != null) {
                        try { bSportType = BSportType.valueOf(rawBSport); } catch (IllegalArgumentException ignored) { bSportType = BSportType.UNKNOWN; }
                    }
                    Double powerTss = (tssIdx != -1 && !cursor.isNull(tssIdx)) ? cursor.getDouble(tssIdx) : null;
                    Double npWatts = (npIdx != -1 && !cursor.isNull(npIdx)) ? cursor.getDouble(npIdx) : null;
                    Double avgPower = (pwrIdx != -1 && !cursor.isNull(pwrIdx)) ? cursor.getDouble(pwrIdx) : null;
                    Double avgHr = (hrIdx != -1 && !cursor.isNull(hrIdx)) ? cursor.getDouble(hrIdx) : null;

                    if (startMs > 0L) {
                        results.add(new com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample(
                                startMs,
                                activeS,
                                powerTss,
                                npWatts,
                                avgPower,
                                avgHr,
                                rpe,
                                bSportType
                        ));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying workout training load records: " + e.getMessage(), e);
        }

        return results;
    }

    /**
     * DTO holding encoded spatial and analytical streams for a workout session ({@code REQ-TRK-031.1}).
     */
    public static class EncodedStreams {
        @Nullable public final String mapPolyline;
        @Nullable public final String altitudeStream;
        @Nullable public final String distanceStream;

        public EncodedStreams(@Nullable String mapPolyline, @Nullable String altitudeStream, @Nullable String distanceStream) {
            this.mapPolyline = mapPolyline;
            this.altitudeStream = altitudeStream;
            this.distanceStream = distanceStream;
        }
    }

    /**
     * Fetches the persisted encoded map polyline, altitude stream, and distance stream for a workout
     * in a single targeted query ({@code REQ-TRK-031.1}).
     *
     * @param workoutId The ID of the workout session.
     * @return An {@link EncodedStreams} record, or {@code null} if no summary row exists.
     */
    @Nullable
    public EncodedStreams getEncodedStreams(long workoutId) {
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.MAP_POLYLINE, WorkoutSummaries.ALTITUDE_STREAM, WorkoutSummaries.DISTANCE_STREAM},
                WorkoutSummaries.C_ID + "=?",
                new String[]{String.valueOf(workoutId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int polyIdx = cursor.getColumnIndex(WorkoutSummaries.MAP_POLYLINE);
                int altIdx = cursor.getColumnIndex(WorkoutSummaries.ALTITUDE_STREAM);
                int distIdx = cursor.getColumnIndex(WorkoutSummaries.DISTANCE_STREAM);
                String poly = (polyIdx != -1 && !cursor.isNull(polyIdx)) ? cursor.getString(polyIdx) : null;
                String alt = (altIdx != -1 && !cursor.isNull(altIdx)) ? cursor.getString(altIdx) : null;
                String dist = (distIdx != -1 && !cursor.isNull(distIdx)) ? cursor.getString(distIdx) : null;
                return new EncodedStreams(poly, alt, dist);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying encoded streams for workout " + workoutId, e);
        }
        return null;
    }

    /**
     * DTO for batch extrema lookups (ATT-359, REQ-TRK-031.1).
     */
    public static class ExtremaRecord {
        public final long workoutId;
        public final SensorType sensorType;
        public final ExtremaType extremaType;
        public final double value;
        public final LatLng position;
        @Nullable public final Integer count;

        public ExtremaRecord(long workoutId, SensorType sensorType, ExtremaType extremaType, double value, LatLng position) {
            this(workoutId, sensorType, extremaType, value, position, null);
        }

        public ExtremaRecord(long workoutId, SensorType sensorType, ExtremaType extremaType, double value, LatLng position, @Nullable Integer count) {
            this.workoutId = workoutId;
            this.sensorType = sensorType;
            this.extremaType = extremaType;
            this.value = value;
            this.position = position;
            this.count = count;
        }
    }

    /**
     * Fetches all extrema records for a batch of workout IDs in a single query (ATT-359).
     * Reduces O(N) queries to O(1) for high-performance list loading.
     *
     * @param workoutIds A collection of IDs to fetch peaks for.
     * @return A list of [ExtremaRecord] objects.
     */
    public List<ExtremaRecord> getExtremaForWorkouts(java.util.Collection<Long> workoutIds) {
        List<ExtremaRecord> records = new ArrayList<>();
        if (workoutIds == null || workoutIds.isEmpty()) return records;
        SQLiteDatabase db = getDatabase();
        for (String[] chunkArgs : SqliteSchemaUtils.chunkLongIdsAsStrings(workoutIds)) {
            String selection = WorkoutSummaries.WORKOUT_ID + " IN (" + SqliteSchemaUtils.buildInPlaceholders(chunkArgs.length) + ")";
            try (Cursor cursor = db.query(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, selection, chunkArgs, null, null, null)) {
                int wIdIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_ID);
                int sensorIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.SENSOR_TYPE);
                int typeIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.EXTREMA_TYPE);
                int valIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.VALUE);
                int latIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.LATITUDE);
                int lonIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.LONGITUDE);
                int countIdx = cursor.getColumnIndex(WorkoutSummaries.COUNT);

                while (cursor.moveToNext()) {
                    LatLng pos = (!cursor.isNull(latIdx) && !cursor.isNull(lonIdx))
                            ? new LatLng(cursor.getDouble(latIdx), cursor.getDouble(lonIdx)) : null;
                    Integer count = (countIdx != -1 && !cursor.isNull(countIdx)) ? cursor.getInt(countIdx) : null;
                    SensorType sensorType = EnumUtils.safeValueOfOrNull(SensorType.class, cursor.getString(sensorIdx), TAG);
                    ExtremaType extremaType = EnumUtils.safeValueOfOrNull(ExtremaType.class, cursor.getString(typeIdx), TAG);
                    if (sensorType == null || extremaType == null) {
                        Log.w(TAG, "Skipping corrupted or unrecognized extrema record at cursor pos " + cursor.getPosition());
                        continue;
                    }
                    records.add(new ExtremaRecord(cursor.getLong(wIdIdx), sensorType, extremaType, cursor.getDouble(valIdx), pos, count));
                }
            }
        }
        return records;
    }

    /**
     * Stichtag timestamp for Pioneer Early Adopter eligibility: 2027-01-31 23:59:59 (ATT-51 / ATT-6291 / REQ-SET-085).
     */
    public static final String PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59";

    /**
     * Checks if at least one historical workout exists with start time on or before the specified cutoff timestamp (REQ-SET-085).
     *
     * @param cutoffTimestamp SQLite-compatible datetime string (e.g. "2027-01-31 23:59:59").
     * @return true if at least one workout started before or at the cutoff.
     */
    public boolean hasWorkoutBefore(@NonNull String cutoffTimestamp) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        String query = "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE
                + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != '' AND " + WorkoutSummaries.TIME_START + " <= ?";
        try (Cursor cursor = db.rawQuery(query, new String[]{cutoffTimestamp})) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0) > 0;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking workout before cutoff: " + cutoffTimestamp, e);
        }
        return false;
    }

    /**
     * Convenience method checking whether the athlete qualifies as a Pioneer Early Adopter (ATT-51 / REQ-SET-085).
     */
    public boolean hasPioneerEarlyAdopterWorkout() {
        return hasWorkoutBefore(PIONEER_CUTOFF_TIMESTAMP);
    }

    /**
     * Resolves the earliest workout year from the WorkoutSummaries database (REQ-SET-085.3, ATT-5371).
     *
     * @return Earliest 4-digit year as an Integer (e.g. 2021), or null if no workouts exist or an error occurs.
     */
    @Nullable
    public Integer getEarliestWorkoutYear() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return null;
        }
        String query = "SELECT MIN(" + WorkoutSummaries.TIME_START + ") FROM " + WorkoutSummaries.TABLE + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != ''";
        try (Cursor cursor = db.rawQuery(query, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String earliestTime = cursor.getString(0);
                if (earliestTime != null && earliestTime.length() >= 4) {
                    try {
                        return Integer.parseInt(earliestTime.substring(0, 4));
                    } catch (NumberFormatException e) {
                        Log.e(TAG, "Error parsing earliest workout year from timestamp: " + earliestTime, e);
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying earliest workout year", e);
        }
        return null;
    }

    /**
     * Checks if there is an unfinalized workout in the database (ATT-635).
     *
     * @return true if the most recent workout exists and has FINISHED == 0.
     */
    public boolean hasUnfinishedWorkout() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        String selection = "(" + WorkoutSummaries.FINISHED + " IS NULL OR " + WorkoutSummaries.FINISHED + " = 0)";
        try (Cursor cursor = db.query(
                WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.C_ID, WorkoutSummaries.FINISHED},
                selection,
                null,
                null,
                null,
                WorkoutSummaries.C_ID + " DESC",
                "1"
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking for unfinished workout: " + e.getMessage(), e);
        }
        return false;
    }

    /**
     * Finalizes any unfinished workout in the database (ATT-635, ATT-3165 / REQ-UI-345).
     */
    public void discardOrFinishUnfinishedWorkout() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return;
        }
        try {
            ContentValues values = new ContentValues();
            values.put(WorkoutSummaries.FINISHED, 1);
            String whereClause = "(" + WorkoutSummaries.FINISHED + " IS NULL OR " + WorkoutSummaries.FINISHED + " = 0)";
            db.update(WorkoutSummaries.TABLE, values, whereClause, null);
        } catch (Exception e) {
            Log.e(TAG, "Error finalizing unfinished workout: " + e.getMessage(), e);
        }
    }

    /**
     * Marks a specific workout as finished (ATT-987 / REQ-UI-146).
     *
     * @param workoutId ID of the workout to mark as finished.
     */
    public void setWorkoutFinished(long workoutId) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return;
        }
        try {
            ContentValues values = new ContentValues();
            values.put(WorkoutSummaries.FINISHED, 1);
            db.update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + " = ?", new String[]{String.valueOf(workoutId)});
        } catch (Exception e) {
            Log.e(TAG, "Error setting workout " + workoutId + " to finished: " + e.getMessage(), e);
        }
    }

    /**
     * Atomically updates or inserts a sensor peak value and its location.
     */
    public void updateExtremaValue(long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position) {
        updateExtremaValue(getDatabase(), workoutId, sensorType, extremaType, value, position, null);
    }

    /**
     * Atomically updates or inserts a sensor peak value, its location, and its sample count ({@code REQ-TRK-031.1}).
     */
    public void updateExtremaValue(long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position, @Nullable Integer count) {
        updateExtremaValue(getDatabase(), workoutId, sensorType, extremaType, value, position, count);
    }

    /**
     * Implementation for extrema update using an explicit database handle.
     */
    public void updateExtremaValue(SQLiteDatabase db, long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position) {
        updateExtremaValue(db, workoutId, sensorType, extremaType, value, position, null);
    }

    /**
     * Implementation for extrema update with optional sample count using an explicit database handle ({@code REQ-TRK-031.1}).
     */
    public void updateExtremaValue(SQLiteDatabase db, long workoutId, @NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position, @Nullable Integer count) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.WORKOUT_ID, workoutId);
        values.put(WorkoutSummaries.SENSOR_TYPE, sensorType.name());
        values.put(WorkoutSummaries.EXTREMA_TYPE, extremaType.name());
        values.put(WorkoutSummaries.VALUE, value);
        if (position != null) {
            values.put(WorkoutSummaries.LATITUDE, position.latitude);
            values.put(WorkoutSummaries.LONGITUDE, position.longitude);
        }
        if (count != null) {
            values.put(WorkoutSummaries.COUNT, count);
        }

        String where = WorkoutSummaries.WORKOUT_ID + "=? AND " + WorkoutSummaries.SENSOR_TYPE + "=? AND " + WorkoutSummaries.EXTREMA_TYPE + "=?";
        String[] args = {String.valueOf(workoutId), sensorType.name(), extremaType.name()};

        if (db.update(WorkoutSummaries.TABLE_EXTREMA_VALUES, values, where, args) == 0
                && db.insertWithOnConflict(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, values, SQLiteDatabase.CONFLICT_IGNORE) == -1L) {
            db.update(WorkoutSummaries.TABLE_EXTREMA_VALUES, values, where, args);
        }
    }

    /**
     * Updates the map polyline and analytical streams (Altitude/Distance) for a workout.
     *
     * Implementation: Also recalculates the spatial bounding box (N/S/E/W) based on the
     * provided polyline to ensure zero-latency map focus in the list view (ATT-352).
     */
    public void updateMapAndStreams(long workoutId, String polyline, String altitudeStream, String distanceStream) {
        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.MAP_POLYLINE, polyline);
        values.put(WorkoutSummaries.ALTITUDE_STREAM, altitudeStream);
        values.put(WorkoutSummaries.DISTANCE_STREAM, distanceStream);

        StreamSummaryCalculator.GeoBounds bounds = StreamSummaryCalculator.computeBoundsFromPolyline(polyline);
        if (bounds != null) {
            values.put(WorkoutSummaries.BOUND_MIN_LAT, bounds.getMinLat());
            values.put(WorkoutSummaries.BOUND_MIN_LNG, bounds.getMinLng());
            values.put(WorkoutSummaries.BOUND_MAX_LAT, bounds.getMaxLat());
            values.put(WorkoutSummaries.BOUND_MAX_LNG, bounds.getMaxLng());
        }

        getDatabase().update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Data holder representing an extrema record to persist or update.
     */
    public static class ExtremaUpdateRecord {
        @NonNull public final SensorType sensorType;
        @NonNull public final ExtremaType extremaType;
        public final double value;
        @Nullable public final LatLng position;
        @Nullable public final Integer count;

        public ExtremaUpdateRecord(@NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position) {
            this(sensorType, extremaType, value, position, null);
        }

        public ExtremaUpdateRecord(@NonNull SensorType sensorType, @NonNull ExtremaType extremaType, double value, @Nullable LatLng position, @Nullable Integer count) {
            this.sensorType = sensorType;
            this.extremaType = extremaType;
            this.value = value;
            this.position = position;
            this.count = count;
        }
    }

    /** Updates cropped summary scalars and upserts recomputed extrema without wiping unrelated sensors (`REQ-WKO-041.3`). */
    public void updateCroppedWorkoutSummary(long workoutId, @NonNull ContentValues summaryValues, @Nullable java.util.List<ExtremaUpdateRecord> extremaUpdates) {
        updateCroppedWorkoutSummary(workoutId, summaryValues, extremaUpdates, null);
    }

    /** Updates cropped summary scalars, clears only {@code staleSensorsToClear} (+ EF/Decoupling), and upserts {@code extremaUpdates}. */
    public void updateCroppedWorkoutSummary(long workoutId, @NonNull ContentValues summaryValues,
            @Nullable java.util.List<ExtremaUpdateRecord> extremaUpdates, @Nullable java.util.Collection<SensorType> staleSensorsToClear) {
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            if (summaryValues.size() > 0) db.update(WorkoutSummaries.TABLE, summaryValues, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
            if (staleSensorsToClear != null) {
                String wid = String.valueOf(workoutId);
                for (SensorType stale : staleSensorsToClear) {
                    db.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.WORKOUT_ID + "=? AND " + WorkoutSummaries.SENSOR_TYPE + "=?", new String[]{wid, stale.name()});
                }
                db.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.WORKOUT_ID + "=? AND " + WorkoutSummaries.EXTREMA_TYPE + " IN (?,?)",
                        new String[]{wid, ExtremaType.EFFICIENCY_FACTOR.name(), ExtremaType.AEROBIC_DECOUPLING.name()});
            }
            if (extremaUpdates != null) {
                for (ExtremaUpdateRecord record : extremaUpdates) {
                    updateExtremaValue(db, workoutId, record.sensorType, record.extremaType, record.value, record.position, record.count);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Concatenates new data segments to existing map and data streams.
     * Use this during live tracking for incremental persistence.
     */
    public void appendToMapAndStreams(long workoutId, String polylineSuffix, String altitudeSuffix, String distanceSuffix) {
        String sql = "UPDATE " + WorkoutSummaries.TABLE + " SET "
                + WorkoutSummaries.MAP_POLYLINE + " = IFNULL(" + WorkoutSummaries.MAP_POLYLINE + ", '') || ?, "
                + WorkoutSummaries.DISTANCE_STREAM + " = IFNULL(" + WorkoutSummaries.DISTANCE_STREAM + ", '') || ?, "
                + WorkoutSummaries.ALTITUDE_STREAM + " = IFNULL(" + WorkoutSummaries.ALTITUDE_STREAM + ", '') || ? "
                + " WHERE " + WorkoutSummaries.C_ID + " = ?";
        getDatabase().execSQL(sql, new Object[]{polylineSuffix, distanceSuffix, altitudeSuffix, workoutId});
    }

    /**
     * ATT-38: Shifts all altitude-related summary data by the given offset.
     * This includes shifting existing extrema and re-encoding the altitude stream.
     */
    public void shiftAltitudeData(long workoutId, double offset) {
        shiftAltitudeData(workoutId, offset, -1L, -1L);
    }

    /**
     * REQ-TRK-047.2: Shifts or interpolates altitude stream and extrema.
     * When t0Ms <= 0, applies uniform shift (Case A).
     * When t0Ms > 0, applies piecewise-linear drift interpolation across [t0, t1] (Case B).
     */
    public void shiftAltitudeData(long workoutId, double offset, long t0Ms, long t1Ms) {
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            String stream = getString(workoutId, WorkoutSummaries.ALTITUDE_STREAM);
            if (t0Ms <= 0 || t1Ms <= t0Ms) {
                // Case A: Uniform shift
                String extremaSql = "UPDATE " + WorkoutSummaries.TABLE_EXTREMA_VALUES +
                        " SET " + WorkoutSummaries.VALUE + " = " + WorkoutSummaries.VALUE + " + ?" +
                        " WHERE " + WorkoutSummaries.WORKOUT_ID + " = ? AND " +
                        WorkoutSummaries.SENSOR_TYPE + " = ?";
                db.execSQL(extremaSql, new Object[]{offset, workoutId, SensorType.ALTITUDE.name()});

                if (stream != null && !stream.isEmpty()) {
                    List<Double> alts = NumericalEncodingUtils.INSTANCE.decodeDoubles(stream);
                    List<Double> shiftedAlts = new ArrayList<>(alts.size());
                    for (Double a : alts) shiftedAlts.add(a + offset);

                    // Recompute ascent and descent from updated altitude profile (ATT-4845, REQ-DAT-047.4)
                    StreamSummaryCalculator.AscentDescent ascentDescent = StreamSummaryCalculator.computeAscentDescentRaw(shiftedAlts);

                    ContentValues streamValues = new ContentValues();
                    streamValues.put(WorkoutSummaries.ALTITUDE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(shiftedAlts));
                    streamValues.put(WorkoutSummaries.ASCENDING, ascentDescent.getAscending());
                    streamValues.put(WorkoutSummaries.DESCENDING, ascentDescent.getDescending());
                    db.update(WorkoutSummaries.TABLE, streamValues, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
                }
            } else {
                // Case B: Piecewise-linear drift interpolation over [t0Ms, t1Ms] + AVG sync (REQ-STB-047.4)
                WorkoutSummariesSchemaAndAltitudeHelper.applyCaseBAltitudeShift(db, this, workoutId, stream, offset, t0Ms, t1Ms);
            }

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * REQ-FIL-018.2 / REQ-FIL-018.3: Synchronizes WorkoutSummaries altitude stream, ascent/descent,
     * and MIN/MAX/AVG extrema directly from LiveWorkoutSession's epoch-guarded state so
     * pre-crash stream points and 1-Hz average denominators remain intact.
     */
    public void syncAltitudeSummaryFromSession(
            long workoutId,
            @Nullable List<Double> sampledAltitudes,
            double ascent,
            double descent,
            @Nullable com.atrainingtracker.trainingtracker.tracker.model.AltitudeStatsSnapshot altStats) {
        if (workoutId <= 0) {
            return;
        }
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            if (sampledAltitudes != null && !sampledAltitudes.isEmpty()) {
                ContentValues streamValues = new ContentValues();
                streamValues.put(WorkoutSummaries.ALTITUDE_STREAM, NumericalEncodingUtils.INSTANCE.encodeDoubles(sampledAltitudes));
                streamValues.put(WorkoutSummaries.ASCENDING, ascent);
                streamValues.put(WorkoutSummaries.DESCENDING, descent);
                db.update(WorkoutSummaries.TABLE, streamValues, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
            }

            if (altStats != null) {
                double min = altStats.min;
                double max = altStats.max;
                int count = altStats.count;
                double avg = altStats.average;
                if (Double.isFinite(min) && min != Double.MAX_VALUE) {
                    updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, min, null);
                }
                if (Double.isFinite(max) && max != -Double.MAX_VALUE) {
                    updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, max, null);
                }
                if (count > 0 && Double.isFinite(avg)) {
                    updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, avg, null, count);
                }
            }

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Sanitizes historical workouts contaminated with runaway altitude shifts (REQ-CON-017).
     *
     * @deprecated Automated background mutation of historical workout altitude data is prohibited (REQ-CON-017, ATT-3990).
     * Database opening MUST remain passive and side-effect free to preserve legitimate mountain climbs.
     * @return count of sanitized workouts
     */
    @Deprecated
    public int sanitizeCorruptedAltitudeWorkouts() {
        SQLiteDatabase db = getDatabase();
        int repairedCount = 0;

        // 1. Identify corrupted workout IDs
        List<Long> corruptedWorkoutIds = new ArrayList<>();
        String query = "SELECT max_t." + WorkoutSummaries.WORKOUT_ID + " FROM " + WorkoutSummaries.TABLE_EXTREMA_VALUES + " max_t "
                + " JOIN " + WorkoutSummaries.TABLE_EXTREMA_VALUES + " min_t ON max_t." + WorkoutSummaries.WORKOUT_ID + " = min_t." + WorkoutSummaries.WORKOUT_ID
                + " WHERE max_t." + WorkoutSummaries.SENSOR_TYPE + " = 'ALTITUDE' AND max_t." + WorkoutSummaries.EXTREMA_TYPE + " = 'MAX' AND max_t." + WorkoutSummaries.VALUE + " > 4000.0 "
                + " AND min_t." + WorkoutSummaries.SENSOR_TYPE + " = 'ALTITUDE' AND min_t." + WorkoutSummaries.EXTREMA_TYPE + " = 'MIN' AND min_t." + WorkoutSummaries.VALUE + " < 1000.0";

        try (Cursor cursor = db.rawQuery(query, null)) {
            while (cursor.moveToNext()) {
                corruptedWorkoutIds.add(cursor.getLong(0));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to query corrupted altitude workouts: " + e.getMessage());
            return 0;
        }

        if (corruptedWorkoutIds.isEmpty()) {
            return 0;
        }

        db.beginTransaction();
        try {
            for (long workoutId : corruptedWorkoutIds) {
                String stream = getString(workoutId, WorkoutSummaries.ALTITUDE_STREAM);
                if (stream == null || stream.isEmpty()) continue;

                List<Double> alts = NumericalEncodingUtils.INSTANCE.decodeDoubles(stream);
                if (alts.isEmpty()) continue;

                // Find valid baseline from first point < 1500m
                double validBaseline = -1.0;
                for (double alt : alts) {
                    if (alt >= -500.0 && alt < 1500.0) {
                        validBaseline = alt;
                        break;
                    }
                }
                if (validBaseline < 0) {
                    validBaseline = 500.0;
                }

                // Replace corrupted leading points (> 2000m) with validBaseline
                List<Double> sanitizedAlts = new ArrayList<>(alts.size());
                double minAlt = Double.MAX_VALUE;
                double maxAlt = -Double.MAX_VALUE;
                double sumAlt = 0.0;

                for (double alt : alts) {
                    double sanitized = (alt > 2000.0) ? validBaseline : alt;
                    sanitizedAlts.add(sanitized);
                    if (sanitized < minAlt) minAlt = sanitized;
                    if (sanitized > maxAlt) maxAlt = sanitized;
                    sumAlt += sanitized;
                }

                if (sanitizedAlts.isEmpty()) continue;
                double avgAlt = sumAlt / sanitizedAlts.size();

                // Update stream
                ContentValues streamValues = new ContentValues();
                streamValues.put(WorkoutSummaries.ALTITUDE_STREAM, NumericalEncodingUtils.INSTANCE.encodeDoubles(sanitizedAlts));
                db.update(WorkoutSummaries.TABLE, streamValues, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});

                // Update Extrema
                updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MIN, minAlt, null);
                updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.MAX, maxAlt, null);
                updateExtremaValue(db, workoutId, SensorType.ALTITUDE, ExtremaType.AVG, avgAlt, null);

                // Sanitize raw samples table if available
                String baseFileName = getString(workoutId, WorkoutSummaries.FILE_BASE_NAME);
                if (baseFileName != null && !baseFileName.isEmpty() && mContext != null) {
                    try {
                        String samplesTable = WorkoutSamplesDatabaseManager.getTableName(baseFileName);
                        WorkoutSamplesDatabaseManager samplesManager = WorkoutSamplesDatabaseManager.getInstance(mContext);
                        SQLiteDatabase samplesDb = samplesManager.getDatabase();
                        samplesDb.execSQL("UPDATE " + samplesTable + " SET " + SensorType.ALTITUDE.name()
                                + " = " + validBaseline + " WHERE " + SensorType.ALTITUDE.name() + " > 2000.0");
                    } catch (Exception ex) {
                        Log.w(TAG, "Could not sanitize raw samples table for workout " + workoutId + ": " + ex.getMessage());
                    }
                }

                repairedCount++;
                Log.i(TAG, "Sanitized corrupted altitude workout " + workoutId + ": max updated to " + maxAlt + "m");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        return repairedCount;
    }


    /**
     * Persists the list of sensor types that were active during a workout, idempotently
     * deduplicating against existing {@code AccumulatedSensors} rows for {@code workoutId}
     * inside a transaction ({@code REQ-TRK-084.3}).
     */
    public synchronized void saveAccumulatedSensorTypes(long workoutId, @NonNull Iterable<SensorType> sensorTypes) {
        saveAccumulatedSensorTypes(getDatabase(), workoutId, sensorTypes);
    }

    /**
     * Explicit-{@link SQLiteDatabase} overload binding {@code AccumulatedSensors} upserts directly
     * to {@code summariesDb} (joining an active caller transaction when present, {@code REQ-DAT-052.4}).
     */
    public synchronized void saveAccumulatedSensorTypes(@NonNull SQLiteDatabase summariesDb, long workoutId, @NonNull Iterable<SensorType> sensorTypes) {
        if (DEBUG) Log.i(TAG, "saveAccumulatedSensors for workoutId: " + workoutId);
        if (workoutId <= 0 || !sensorTypes.iterator().hasNext()) {
            return;
        }

        boolean manageTransaction = !summariesDb.inTransaction();
        if (manageTransaction) {
            summariesDb.beginTransaction();
        }
        try {
            Set<String> existingSensorNames = new HashSet<>();
            try (Cursor cursor = summariesDb.query(
                    WorkoutSummaries.TABLE_ACCUMULATED_SENSORS,
                    new String[]{WorkoutSummaries.SENSOR_TYPE},
                    WorkoutSummaries.WORKOUT_ID + "=?",
                    new String[]{Long.toString(workoutId)},
                    null, null, null)) {
                if (cursor != null) {
                    int colIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE);
                    while (cursor.moveToNext()) {
                        if (colIdx >= 0) {
                            String name = cursor.getString(colIdx);
                            if (name != null) {
                                existingSensorNames.add(name);
                            }
                        }
                    }
                }
            }

            ContentValues values = new ContentValues();
            values.put(WorkoutSummaries.WORKOUT_ID, workoutId);

            for (SensorType sensorType : sensorTypes) {
                if (sensorType == null) continue;
                String sensorName = sensorType.name();
                if (!existingSensorNames.add(sensorName)) {
                    continue;
                }
                if (DEBUG) Log.i(TAG, "saving sensorType: " + sensorName);
                values.put(WorkoutSummaries.SENSOR_TYPE, sensorName);
                summariesDb.insert(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, null, values);
            }
            if (manageTransaction) {
                summariesDb.setTransactionSuccessful();
            }
        } finally {
            if (manageTransaction) {
                summariesDb.endTransaction();
            }
        }
    }

    /**
     * Retrieves the set of sensor types recorded for a specific workout.
     */
    @NonNull
    public Set<SensorType> getAccumulatedSensorTypes(long workoutId) {
        if (DEBUG) Log.i(TAG, "getAccumulatedSensorTypes for workoutId: " + workoutId);

        Set<SensorType> accumulatedSensorTypesSet = new HashSet<>();
        if (workoutId <= 0) {
            return accumulatedSensorTypesSet;
        }

        try (Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS,
                new String[]{WorkoutSummaries.SENSOR_TYPE}, // columns
                WorkoutSummaries.WORKOUT_ID + "=?", // selection
                new String[]{Long.toString(workoutId)}, //selectionArgs,
                null, null, null)) { // groupBy, having, orderBy)

            if (cursor != null) {
                int colIdx = cursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE);
                while (colIdx >= 0 && cursor.moveToNext()) {
                    String sensorTypeName = cursor.getString(colIdx);
                    if (DEBUG) Log.i(TAG, "got sensor: " + sensorTypeName);
                    SensorType sensorType = EnumUtils.safeValueOfOrNull(SensorType.class, sensorTypeName, TAG);
                    if (sensorType != null) {
                        accumulatedSensorTypesSet.add(sensorType);
                    } else {
                        Log.w(TAG, "Skipping unrecognized accumulated sensor type: " + sensorTypeName);
                    }
                }
            }
        }

        return accumulatedSensorTypesSet;
    }


    /**
     * Retrieves all workout IDs whose start time is older than the specified retention threshold.
     *
     * @param days Number of days of workout history to preserve.
     * @return List of unique workout IDs older than {@code days} days.
     */
    @NonNull
    public List<Long> getOldWorkouts(int days) {
        if (DEBUG) Log.i(TAG, "getOldWorkouts(" + days + ")");

        List<Long> oldWorkoutIds = new LinkedList<>();

        try (Cursor cursor = getDatabase().query(WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.C_ID}, // columns
                WorkoutSummaries.TIME_START + " <= datetime('now', '-' || ? || ' days')", // selection
                new String[]{String.valueOf(days)}, // selectionArgs
                null, null, null)) { // groupBy, having, orderBy

            while (cursor.moveToNext()) {
                long workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID));
                if (DEBUG) Log.i(TAG, "adding " + workoutId + " to oldWorkoutId List");
                oldWorkoutIds.add(workoutId);
            }
        }

        return oldWorkoutIds;
    }

    /**
     * Retrieves the start timestamp of a workout session, formatted for a specific timezone.
     */
    public String getStartTime(String fileBaseName, String timeZone) {
        if (DEBUG) Log.i(TAG, "getStartTime: fileBaseName=" + fileBaseName);
        if (fileBaseName == null || timeZone == null) {
            return null;
        }
        String startTime = null;
        String sql = "SELECT datetime(" + WorkoutSummaries.TIME_START + ", ?) FROM "
                + WorkoutSummaries.TABLE + " WHERE " + WorkoutSummaries.FILE_BASE_NAME + "=?";
        try (Cursor cursor = getDatabase().rawQuery(sql, new String[]{timeZone, fileBaseName})) {
            if (cursor != null && cursor.moveToFirst()) {
                startTime = cursor.getString(0);
            }
        }
        return startTime;
    }

    /**
     * Surgically deletes a workout and its related metadata from the summary, accumulated sensors,
     * and extrema tables.
     *
     * <p><b>Security and Concurrency Notice:</b> This method only purges summary database tables.
     * It does NOT purge raw sensor sample tables in {@code WorkoutSamples.db} or lap records in
     * {@code Laps.db}. For complete user-initiated workout deletion across all databases, always
     * invoke {@link WorkoutDeletionHelper#deleteWorkout(long)}.
     * This method is exposed publicly to support low-level compensatory rollback during transactional
     * import pipelines (e.g. {@code LegacyImportEngine}) and orphan data repair utilities
     * (e.g. {@code OrphanDataDiagnosticHelper}). Callers are responsible for coordinating cross-database
     * mutex synchronization.</p>
     *
     * @param workoutId The internal unique primary key (_id) of the workout summary to remove.
     * @return true if the deletion operations completed without error.
     */
    public boolean deleteWorkout(long workoutId) {
        if (DEBUG) Log.i(TAG, "deleteWorkout: workoutId=" + workoutId);

        SQLiteDatabase dbSummaries = getDatabase();
        if (dbSummaries == null || !dbSummaries.isOpen()) {
            return false;
        }
        String baseFileName = getBaseFileName(dbSummaries, workoutId);

        String[] workoutIdArg = new String[]{String.valueOf(workoutId)};
        dbSummaries.beginTransaction();
        try {
            dbSummaries.delete(WorkoutSummaries.TABLE, WorkoutSummaries.C_ID + "=?", workoutIdArg);
            dbSummaries.delete(WorkoutSummaries.TABLE_ACCUMULATED_SENSORS, WorkoutSummaries.WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.delete(WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.delete(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, WorkoutSummaries.WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.delete(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, WorkoutSummaries.CPD_WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.delete(RaceResultsSchema.TABLE, RaceResultsSchema.WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.delete(WorkoutPauseSchema.TABLE, WorkoutPauseSchema.WORKOUT_ID + "=?", workoutIdArg);
            dbSummaries.setTransactionSuccessful();
        } finally {
            dbSummaries.endTransaction();
        }
        deleteWorkoutPhotoFiles(workoutId);

        if (baseFileName != null && !baseFileName.trim().isEmpty()) {
            try {
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryPruner.deleteSidecar(mContext, baseFileName);
            } catch (Throwable t) {
                Log.w(TAG, "Error deleting polar raw sidecar for " + baseFileName + ": " + t.getMessage());
            }
        }

        return true;
    }

    public void deleteWorkoutPhotoFiles(long workoutId) {
        if (mContext != null) {
            java.io.File photoDir = new java.io.File(mContext.getFilesDir(), "workout_photos/" + workoutId);
            if (photoDir.exists() && photoDir.isDirectory()) {
                java.io.File[] files = photoDir.listFiles();
                if (files != null) {
                    for (java.io.File f : files) {
                        f.delete();
                    }
                }
                photoDir.delete();
            }
        }
    }

    public long insertPhoto(long workoutId, @NonNull String filePath, @Nullable Long takenAtMs,
                            @Nullable Double latitude, @Nullable Double longitude, @Nullable String caption) {
        SQLiteDatabase db = getDatabase();
        ContentValues cv = new ContentValues();
        cv.put(WorkoutSummaries.WORKOUT_ID, workoutId);
        cv.put(WorkoutSummaries.PHOTO_FILE_PATH, filePath);
        if (takenAtMs != null) {
            cv.put(WorkoutSummaries.PHOTO_TAKEN_AT_MS, takenAtMs);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_TAKEN_AT_MS);
        }
        if (latitude != null) {
            cv.put(WorkoutSummaries.PHOTO_LATITUDE, latitude);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_LATITUDE);
        }
        if (longitude != null) {
            cv.put(WorkoutSummaries.PHOTO_LONGITUDE, longitude);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_LONGITUDE);
        }
        if (caption != null) {
            cv.put(WorkoutSummaries.PHOTO_CAPTION, caption);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_CAPTION);
        }
        return db.insert(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, null, cv);
    }

    @NonNull
    public List<WorkoutPhotoEntry> getPhotosForWorkout(long workoutId) {
        List<WorkoutPhotoEntry> photos = new ArrayList<>();
        SQLiteDatabase db = getDatabase();
        String[] columns = {
                WorkoutSummaries.C_ID,
                WorkoutSummaries.WORKOUT_ID,
                WorkoutSummaries.PHOTO_FILE_PATH,
                WorkoutSummaries.PHOTO_TAKEN_AT_MS,
                WorkoutSummaries.PHOTO_LATITUDE,
                WorkoutSummaries.PHOTO_LONGITUDE,
                WorkoutSummaries.PHOTO_CAPTION
        };
        try (Cursor cursor = db.query(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, columns,
                WorkoutSummaries.WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)},
                null, null, WorkoutSummaries.C_ID + " ASC")) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID);
                int wIdCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_ID);
                int fileCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_FILE_PATH);
                int timeCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_TAKEN_AT_MS);
                int latCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_LATITUDE);
                int lngCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_LONGITUDE);
                int capCol = cursor.getColumnIndexOrThrow(WorkoutSummaries.PHOTO_CAPTION);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    long wId = cursor.getLong(wIdCol);
                    String filePath = cursor.getString(fileCol);
                    Long takenAtMs = cursor.isNull(timeCol) ? null : cursor.getLong(timeCol);
                    Double lat = cursor.isNull(latCol) ? null : cursor.getDouble(latCol);
                    Double lng = cursor.isNull(lngCol) ? null : cursor.getDouble(lngCol);
                    String caption = cursor.isNull(capCol) ? null : cursor.getString(capCol);

                    photos.add(new WorkoutPhotoEntry(id, wId, filePath, takenAtMs, lat, lng, caption));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching photos for workout " + workoutId, e);
        }
        return photos;
    }

    /**
     * Updates the geographic coordinates of a persisted photo entry (REQ-UI-448.4 / ATT-5479).
     *
     * @param photoId Database row ID (_id) of the photo in workout_photos.
     * @param latitude New latitude, or null if invalid or unassigned.
     * @param longitude New longitude, or null if invalid or unassigned.
     * @return true if exactly one row was updated, false otherwise.
     */
    public boolean updatePhotoCoordinates(long photoId, @Nullable Double latitude, @Nullable Double longitude) {
        SQLiteDatabase db = getDatabase();
        ContentValues cv = new ContentValues();
        if (latitude != null) {
            cv.put(WorkoutSummaries.PHOTO_LATITUDE, latitude);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_LATITUDE);
        }
        if (longitude != null) {
            cv.put(WorkoutSummaries.PHOTO_LONGITUDE, longitude);
        } else {
            cv.putNull(WorkoutSummaries.PHOTO_LONGITUDE);
        }
        int rows = db.update(WorkoutSummaries.TABLE_WORKOUT_PHOTOS, cv,
                WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(photoId)});
        return rows > 0;
    }

    public boolean deletePhoto(long photoId) {
        SQLiteDatabase db = getDatabase();
        String filePath = null;
        try (Cursor cursor = db.query(WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                new String[]{WorkoutSummaries.PHOTO_FILE_PATH},
                WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(photoId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                filePath = cursor.getString(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying photo file path before deletion: " + photoId, e);
        }

        int deleted = db.delete(WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(photoId)});

        if (filePath != null) {
            try {
                java.io.File file = new java.io.File(filePath);
                if (file.exists()) {
                    file.delete();
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not delete physical photo file: " + filePath, e);
            }
        }
        return deleted > 0;
    }

    public boolean deletePhotosForWorkout(long workoutId) {
        deleteWorkoutPhotoFiles(workoutId);
        SQLiteDatabase db = getDatabase();
        db.delete(WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                WorkoutSummaries.WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
        return true;
    }

    /**
     * Saves or updates 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    public void saveCardioPowerDynamics(long workoutId, @NonNull CardioPowerDynamicsRecord record) {
        SQLiteDatabase db = getDatabase();
        ContentValues cv = new ContentValues();
        cv.put(WorkoutSummaries.CPD_WORKOUT_ID, workoutId);
        cv.put(WorkoutSummaries.CPD_TAU_START, record.getTauStart());
        cv.put(WorkoutSummaries.CPD_HR0_START, record.getHr0Start());
        cv.put(WorkoutSummaries.CPD_K_START, record.getKStart());
        cv.put(WorkoutSummaries.CPD_HR200_START, record.getHr200Start());
        cv.put(WorkoutSummaries.CPD_R2_START, record.getR2Start());
        cv.put(WorkoutSummaries.CPD_RMSE_START, record.getRmseStart());

        if (record.getTauEnd() != null) cv.put(WorkoutSummaries.CPD_TAU_END, record.getTauEnd());
        else cv.putNull(WorkoutSummaries.CPD_TAU_END);

        if (record.getHr0End() != null) cv.put(WorkoutSummaries.CPD_HR0_END, record.getHr0End());
        else cv.putNull(WorkoutSummaries.CPD_HR0_END);

        if (record.getKEnd() != null) cv.put(WorkoutSummaries.CPD_K_END, record.getKEnd());
        else cv.putNull(WorkoutSummaries.CPD_K_END);

        if (record.getHr200End() != null) cv.put(WorkoutSummaries.CPD_HR200_END, record.getHr200End());
        else cv.putNull(WorkoutSummaries.CPD_HR200_END);

        if (record.getR2End() != null) cv.put(WorkoutSummaries.CPD_R2_END, record.getR2End());
        else cv.putNull(WorkoutSummaries.CPD_R2_END);

        if (record.getRmseEnd() != null) cv.put(WorkoutSummaries.CPD_RMSE_END, record.getRmseEnd());
        else cv.putNull(WorkoutSummaries.CPD_RMSE_END);

        if (record.getDeltaHr200() != null) cv.put(WorkoutSummaries.CPD_DELTA_HR200, record.getDeltaHr200());
        else cv.putNull(WorkoutSummaries.CPD_DELTA_HR200);

        if (record.getDeltaTau() != null) cv.put(WorkoutSummaries.CPD_DELTA_TAU, record.getDeltaTau());
        else cv.putNull(WorkoutSummaries.CPD_DELTA_TAU);

        if (record.getDeltaHr0() != null) cv.put(WorkoutSummaries.CPD_DELTA_HR0, record.getDeltaHr0());
        else cv.putNull(WorkoutSummaries.CPD_DELTA_HR0);

        int updated = db.update(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, cv,
                WorkoutSummaries.CPD_WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
        if (updated == 0) {
            db.insertWithOnConflict(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    /**
     * Retrieves stored 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    @Nullable
    public CardioPowerDynamicsRecord getCardioPowerDynamics(long workoutId) {
        SQLiteDatabase db = getDatabase();
        String selection = WorkoutSummaries.CPD_WORKOUT_ID + "=?";
        String[] selectionArgs = new String[]{String.valueOf(workoutId)};

        try (Cursor cursor = db.query(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, null,
                selection, selectionArgs, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return parseCardioPowerDynamicsRecord(cursor, workoutId);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying cardio_power_dynamics for workout " + workoutId, e);
        }
        return null;
    }

    /**
     * Batch query for cardio power dynamics across multiple workouts (REQ-REV-010 / ATT-3905).
     */
    @NonNull
    public java.util.Map<Long, CardioPowerDynamicsRecord> getCardioPowerDynamicsForWorkouts(@NonNull java.util.Collection<Long> workoutIds) {
        java.util.Map<Long, CardioPowerDynamicsRecord> result = new java.util.HashMap<>();
        if (workoutIds.isEmpty()) return result;
        SQLiteDatabase db = getDatabase();
        for (String[] chunkArgs : SqliteSchemaUtils.chunkLongIdsAsStrings(workoutIds)) {
            String selection = WorkoutSummaries.CPD_WORKOUT_ID + " IN (" + SqliteSchemaUtils.buildInPlaceholders(chunkArgs.length) + ")";
            try (Cursor cursor = db.query(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS, null,
                    selection, chunkArgs, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    long workoutId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_WORKOUT_ID));
                    result.put(workoutId, parseCardioPowerDynamicsRecord(cursor, workoutId));
                }
            } catch (Exception e) {
                Log.e(TAG, "Error querying batch cardio_power_dynamics", e);
            }
        }
        return result;
    }

    private CardioPowerDynamicsRecord parseCardioPowerDynamicsRecord(Cursor cursor, long workoutId) {
        double tauStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_TAU_START));
        double hr0Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR0_START));
        double kStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_K_START));
        double hr200Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR200_START));
        double r2Start = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_R2_START));
        double rmseStart = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_RMSE_START));

        int tauEndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_TAU_END);
        Double tauEnd = cursor.isNull(tauEndIdx) ? null : cursor.getDouble(tauEndIdx);

        int hr0EndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR0_END);
        Double hr0End = cursor.isNull(hr0EndIdx) ? null : cursor.getDouble(hr0EndIdx);

        int kEndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_K_END);
        Double kEnd = cursor.isNull(kEndIdx) ? null : cursor.getDouble(kEndIdx);

        int hr200EndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_HR200_END);
        Double hr200End = cursor.isNull(hr200EndIdx) ? null : cursor.getDouble(hr200EndIdx);

        int r2EndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_R2_END);
        Double r2End = cursor.isNull(r2EndIdx) ? null : cursor.getDouble(r2EndIdx);

        int rmseEndIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_RMSE_END);
        Double rmseEnd = cursor.isNull(rmseEndIdx) ? null : cursor.getDouble(rmseEndIdx);

        int deltaHr200Idx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_DELTA_HR200);
        Double deltaHr200 = cursor.isNull(deltaHr200Idx) ? null : cursor.getDouble(deltaHr200Idx);

        int deltaTauIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_DELTA_TAU);
        Double deltaTau = cursor.isNull(deltaTauIdx) ? null : cursor.getDouble(deltaTauIdx);

        int deltaHr0Idx = cursor.getColumnIndexOrThrow(WorkoutSummaries.CPD_DELTA_HR0);
        Double deltaHr0 = cursor.isNull(deltaHr0Idx) ? null : cursor.getDouble(deltaHr0Idx);

        return new CardioPowerDynamicsRecord(
                workoutId,
                tauStart,
                hr0Start,
                kStart,
                hr200Start,
                r2Start,
                rmseStart,
                tauEnd,
                hr0End,
                kEnd,
                hr200End,
                r2End,
                rmseEnd,
                deltaHr200,
                deltaTau,
                deltaHr0
        );
    }

    /**
     * Deletes stored cardio power dynamics for a workout.
     */
    public void deleteCardioPowerDynamics(long workoutId) {
        SQLiteDatabase db = getDatabase();
        db.delete(WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS,
                WorkoutSummaries.CPD_WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
    }

    /**
     * Retrieves longitudinal fitness trend samples for workouts with model fit R^2 >= minR2 (REQ-REV-011 / ATT-3906).
     *
     * @param minR2 Minimum model fit quality threshold (typically 0.50).
     * @return List of CardioPowerTrendSample sorted ascending by start timestamp.
     */
    @NonNull
    public java.util.List<CardioPowerTrendSample> getCardioPowerDynamicsFitnessTrendSamples(double minR2) {
        java.util.List<CardioPowerTrendSample> samples = new java.util.ArrayList<>();
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return samples;
        }

        String sql = "SELECT w." + WorkoutSummaries.C_ID + " AS workout_id, "
                + "w." + WorkoutSummaries.TIME_START + " AS time_start_str, "
                + "cpd.* "
                + "FROM " + WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS + " cpd "
                + "INNER JOIN " + WorkoutSummaries.TABLE + " w ON w." + WorkoutSummaries.C_ID + " = cpd." + WorkoutSummaries.CPD_WORKOUT_ID + " "
                + "WHERE cpd." + WorkoutSummaries.CPD_R2_START + " >= ? "
                + "ORDER BY w." + WorkoutSummaries.TIME_START + " ASC";

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));

        String[] selectionArgs = new String[]{String.valueOf(minR2)};
        try (Cursor cursor = db.rawQuery(sql, selectionArgs)) {
            while (cursor != null && cursor.moveToNext()) {
                long workoutId = cursor.getLong(cursor.getColumnIndexOrThrow("workout_id"));
                String timeStartStr = cursor.getString(cursor.getColumnIndexOrThrow("time_start_str"));
                long startMs = 0L;
                if (timeStartStr != null && !timeStartStr.trim().isEmpty()) {
                    try {
                        Date d = sdf.parse(timeStartStr);
                        if (d != null) {
                            startMs = d.getTime();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error parsing time_start: " + timeStartStr, e);
                    }
                }
                CardioPowerDynamicsRecord record = parseCardioPowerDynamicsRecord(cursor, workoutId);
                samples.add(new CardioPowerTrendSample(workoutId, startMs, record));
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying cardio power dynamics fitness trend samples", e);
        }
        return samples;
    }

    /**
     * DTO for aggregated workout statistics (Equipment or Sport Type).
     */
    public static class Stats {
        public double totalDistanceM = 0;
        public long totalActiveTimeS = 0;
        public int totalAscentM = 0;
        public String firstUsage = null;
        public String lastUsage = null;
        public int count = 0;
    }

    /**
     * Internal helper to calculate total statistics for a specific column/ID pair.
     */
    private Stats getStatsForColumn(String column, long id) {
        String safeColumn = WorkoutSummariesSchemaAndAltitudeHelper.requireAllowedStatsColumn(column);
        Stats stats = new Stats();
        SQLiteDatabase db = getDatabase();

        String[] columns = {
                "SUM(" + WorkoutSummaries.DISTANCE_TOTAL_m + ")",
                "SUM(" + WorkoutSummaries.TIME_ACTIVE_s + ")",
                "SUM(" + WorkoutSummaries.ASCENDING + ")",
                "MIN(" + WorkoutSummaries.TIME_START + ")",
                "MAX(" + WorkoutSummaries.TIME_START + ")",
                "COUNT(*)" // count of workouts
        };

        try (Cursor cursor = db.query(
                WorkoutSummaries.TABLE,
                columns,
                safeColumn + "=?",
                new String[]{String.valueOf(id)},
                null, null, null)) {

            if (cursor != null && cursor.moveToFirst()) {
                stats.totalDistanceM = cursor.getDouble(0);
                stats.totalActiveTimeS = cursor.getLong(1);
                stats.totalAscentM = cursor.getInt(2);
                stats.firstUsage = cursor.getString(3);
                stats.lastUsage = cursor.getString(4);
                stats.count = cursor.getInt(5); // Extract count
            }
        }

        return stats;
    }

    /**
     * Aggregates workout statistics for a specific piece of equipment.
     */
    public Stats getEquipmentStats(long equipmentId) {
        return getStatsForColumn(WorkoutSummaries.EQUIPMENT_ID, equipmentId);
    }

    /**
     * Aggregates workout statistics for a specific sport type.
     */
    public Stats getSportTypeStats(long sportTypeId) {
        return getStatsForColumn(WorkoutSummaries.SPORT_ID, sportTypeId);
    }

    /**
     * Aggregates statistics for a specific category within a time range.
     *
     * @param column The database column to filter by (e.g., EQUIPMENT_ID).
     * @param id The value of the column (e.g., specific equipment ID).
     * @param startTimeS Start of range in seconds.
     * @param endTimeS End of range in seconds.
     * @return A [Stats] object containing the totals for the period.
     */
    public Stats getStatsForPeriod(String column, long id, long startTimeS, long endTimeS) {
        String safeColumn = WorkoutSummariesSchemaAndAltitudeHelper.requireAllowedStatsColumn(column);
        Stats stats = new Stats();
        SQLiteDatabase db = getDatabase();

        String[] columns = {
                "SUM(" + WorkoutSummaries.DISTANCE_TOTAL_m + ")",
                "SUM(" + WorkoutSummaries.TIME_ACTIVE_s + ")",
                "SUM(" + WorkoutSummaries.ASCENDING + ")",
                "MIN(" + WorkoutSummaries.TIME_START + ")",
                "MAX(" + WorkoutSummaries.TIME_START + ")",
                "COUNT(*)"
        };

        // Compare DATETIME column against numeric unix timestamps via explicit INTEGER cast on both sides (REQ-STB-047.1)
        String selection = safeColumn + "=? AND " +
                "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) >= CAST(? AS INTEGER) AND " +
                "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) <= CAST(? AS INTEGER)";

        String[] selectionArgs = {
                String.valueOf(id),
                String.valueOf(startTimeS),
                String.valueOf(endTimeS)
        };

        try (Cursor cursor = db.query(WorkoutSummaries.TABLE, columns, selection, selectionArgs, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                stats.totalDistanceM = cursor.getDouble(0);
                stats.totalActiveTimeS = cursor.getLong(1);
                stats.totalAscentM = cursor.getInt(2);
                stats.firstUsage = cursor.getString(3);
                stats.lastUsage = cursor.getString(4);
                stats.count = cursor.getInt(5);
            }
        }
        return stats;
    }

    /**
     * Aggregates statistics for a specific piece of equipment within a time range.
     */
    public Stats getEquipmentStatsForPeriod(long equipmentId, long startTimeS, long endTimeS) {
        return getStatsForPeriod(WorkoutSummaries.EQUIPMENT_ID, equipmentId, startTimeS, endTimeS);
    }

    /**
     * Aggregates statistics for a specific sport type within a time range.
     */
    public Stats getSportTypeStatsForPeriod(long sportTypeId, long startTimeS, long endTimeS) {
        return getStatsForPeriod(WorkoutSummaries.SPORT_ID, sportTypeId, startTimeS, endTimeS);
    }

    public static final class WorkoutSummaries {
        public static final String TABLE = "WorkoutSummaries";
        public static final String TABLE_EXTREMA_VALUES = "ExtremumValues";
        public static final String TABLE_ACCUMULATED_SENSORS = "AccumulatedSensors";

        public static final String C_ID = BaseColumns._ID;

        public static final String WORKOUT_NAME = "exportName";
        public static final String FILE_BASE_NAME = "fileBaseName";
        // public static final String ATHLETE_NAME = "athleteName"; 2026-01: no longer supported/needed
        public static final String GOAL = "goal";
        public static final String METHOD = "method";
        public static final String EQUIPMENT_ID = "equipmentId";
        public static final String DESCRIPTION = "description";
        // public static final String SAMPLING_TIME = "samplingTime"; 2026-01: no longer supported/needed.  Will be always 1.
        public static final String B_SPORT = "Sport";                 // intentionally the same name.  This avoids creating a new column and leaving the old one unused when upgrading
        public static final String SPORT_ID = "sportId";
        // use WorkoutSummariesDatabaseManager.getStartTime to access this field
        public static final String TIME_START = "timeStart";            // might be moved to the extrema (START) values?
        public static final String TIME_ACTIVE_s = "timeActive_s";
        public static final String TIME_TOTAL_s = "timeTotal_s";
        public static final String DISTANCE_TOTAL_m = "distanceTotal_m";
        public static final String SPEED_AVERAGE_mps = "speedAverage_mps";     // should be moved to the extrema (MEAN) values
        public static final String GC_DATA = "GCData";
        public static final String CALORIES = "calories";
        public static final String LAPS = "laps";
        public static final String FINISHED = "finished";
        // new entries in version 4 of the db
        // public static final String PRIVATE = "private";  2026-01 no longer supported / needed.
        public static final String COMMUTE = "commute";
        public static final String TRAINER = "trainer";
        public static final String UPLOAD_TO_STRAVA = "uploadToStrava";                             // added in Version 16 (08.05.2026)
        public static final String ASCENDING = "ascending";
        public static final String DESCENDING = "descending";
        public static final String MAP_POLYLINE = "mapPolyline"; // added in Version 13
        public static final String DISTANCE_STREAM = "distanceStream"; // added in Version 14
        public static final String ALTITUDE_STREAM = "altitudeStream"; // added in Version 14
        public static final String CLUSTER_ID = "clusterId"; // added in Version 20
        public static final String BOUND_MIN_LAT = "boundMinLat"; // added in Version 21
        public static final String BOUND_MIN_LNG = "boundMinLng"; // added in Version 21
        public static final String BOUND_MAX_LAT = "boundMaxLat"; // added in Version 21
        public static final String BOUND_MAX_LNG = "boundMaxLng"; // added in Version 21
        public static final String RACE = "race"; // added in Version 23 (02.10.2026, ATT-2005)
        public static final String SOURCE = "source"; // added in Version 24 (03.10.2026, ATT-2186)
        public static final String RECORDING_ERRORS = "recordingErrors"; // added in Version 28 (08.11.2026, ATT-5886)
        public static final String RPE = "rpe"; // added in Version 30 (11.11.2026, ATT-6879)
        public static final String FEEL = "feel"; // added in Version 30 (11.11.2026, ATT-6879)
        public static final String POLAR_DEVICE_ID = "polarDeviceId"; // added in Version 31 (ATT-7919)
        public static final String POLAR_EXERCISE_ID = "polarExerciseId"; // added in Version 31 (ATT-7919)
        public static final String POLAR_EXPECTED_START_MS = "polarExpectedStartMs"; // added in Version 31 (ATT-7919)
        public static final String POLAR_EXPECTED_END_MS = "polarExpectedEndMs"; // added in Version 31 (ATT-7919)
        public static final String POLAR_SYNC_PENDING = "polarSyncPending"; // added in Version 31 (ATT-7919)
        public static final String EPIC = "epic"; // added in Version 32 (ATT-9021 / REQ-DAT-050.1)
        public static final String EXCLUDE_FROM_PRS = "excludeFromPrs"; // added in Version 34 (ATT-9817 / REQ-DAT-053.2)
        public static final String POWER_OUTLIER_STATE = "powerOutlierState"; // added in Version 39 (ATT-10641 / REQ-DAT-053.7)
        // new entries in version 5 of the DB
        @Deprecated
        public static final String EXTREMA_VALUES_CALCULATED = "extremumValuesCalculated";
        // new entries in version 6 of the DB
        public static final String SAMPLES_COLUMN_ID = "samplesColumnId";
        // columns of the EXTREMA table
        public static final String WORKOUT_ID = "workoutID";

        // public static final String ALTITUDE_MAX         = "altitudeMax";
        // public static final String CADENCE_MEAN         = "cadenceMean";
        // public static final String CADENCE_MAX          = "cadenceMax";
        // public static final String HR_MEAN              = "HRMean";
        // public static final String HR_MAX               = "HRMax";
        // public static final String PACE_spm_MEAN        = "paceMean";
        // public static final String PACE_spm_MAX         = "paceMax";    // the maximal pace would be the one with the smallest value
        // public static final String SPEED_mps_MEAN       = "speedMean";
        // public static final String SPEED_mps_MAX        = "speedMax";
        // public static final String POWER_MEAN           = "powerMean";
        // public static final String POWER_MAX            = "powerMax";
        // temperature? max, mean, min?
        public static final String EXTREMA_TYPE = "extremumType";
        public static final String SENSOR_TYPE = "sensorType";
        public static final String VALUE = "value";
        public static final String LATITUDE = "latitude";
        public static final String LONGITUDE = "longitude";
        public static final String COUNT = "count"; // added in Version 25 (ATT-3987)

        public static final String TABLE_WORKOUT_PHOTOS = "workout_photos";
        public static final String PHOTO_FILE_PATH = "file_path";
        public static final String PHOTO_TAKEN_AT_MS = "taken_at_ms";
        public static final String PHOTO_LATITUDE = "latitude";
        public static final String PHOTO_LONGITUDE = "longitude";
        public static final String PHOTO_CAPTION = "caption";

        // cardio_power_dynamics table (ATT-3904 / DB Version 29)
        public static final String TABLE_CARDIO_POWER_DYNAMICS = "cardio_power_dynamics";
        public static final String CPD_WORKOUT_ID = "workout_id";
        public static final String CPD_TAU_START = "tau_start";
        public static final String CPD_HR0_START = "hr0_start";
        public static final String CPD_K_START = "k_start";
        public static final String CPD_HR200_START = "hr200_start";
        public static final String CPD_R2_START = "r2_start";
        public static final String CPD_RMSE_START = "rmse_start";
        public static final String CPD_TAU_END = "tau_end";
        public static final String CPD_HR0_END = "hr0_end";
        public static final String CPD_K_END = "k_end";
        public static final String CPD_HR200_END = "hr200_end";
        public static final String CPD_R2_END = "r2_end";
        public static final String CPD_RMSE_END = "rmse_end";
        public static final String CPD_DELTA_HR200 = "delta_hr200";
        public static final String CPD_DELTA_TAU = "delta_tau";
        public static final String CPD_DELTA_HR0 = "delta_hr0";

        public final static int ENCODING_STEP_SIZE = 20;  // twenty seconds (Introduced in Version 15)
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////
    // The database itself
    ////////////////////////////////////////////////////////////////////////////////////////////////
    public static class WorkoutSummariesDbHelper extends SQLiteOpenHelper {
        private final Context mContext;

        public static final String DB_NAME = "WorkoutSummaries.db";
        // public static final int DB_VERSION  = 4; // upgrade to Version 4 around November 2015
        // public static final int DB_VERSION  = 5; // upgrade to Version 5 at 1. December 2015
        // public static final int DB_VERSION = 6; // upgrade to Version 6 at 7. December 2015
        // public static final int DB_VERSION = 7; // upgrade to Version 7 at 16. May 2016
        // public static final int DB_VERSION = 8; // upgrade to Version 8 at 1. June 2016
        // public static final int DB_VERSION = 9; // upgrade to Version 9 at 7. June 2016
        // public static final int DB_VERSION = 10; // upgrade to Version 10 at 8. June 2016
        // public static final int DB_VERSION = 11; // upgrade to Version 11 at 19. 01. 2017
        // public static final int DB_VERSION = 12; // upgrade to Version 12 at 22.01.2026
        // public static final int DB_VERSION = 13; // upgrade to Version 13 at 05.05.2026
        // public static final int DB_VERSION = 14; // upgrade to Version 14 at 05.05.2026
        // public static final int DB_VERSION = 15; // upgrade to Version 15 at 06.05.2026: Unique step size for encoding map polyline, distance, and elevation: ENCODIN_STEP_SIZE
        // public static final int DB_VERSION = 16; // upgrade to Version 16 at 08.05.2026: Added uploadToStrava
        // public static final int DB_VERSION = 17; // 08.05.2026: Bugfix: add eventually missing columns (altitude and distance stream)
        // public static final int DB_VERSION = 21; // 25.07.2026 Added bounding box for performance (ATT-352)
        // public static final int DB_VERSION = 22; // 01.10.2026 Added composite index on extrema table for start location queries (ATT-1734)
        // public static final int DB_VERSION = 23; // 02.10.2026 Added race column (ATT-2005)
        // public static final int DB_VERSION = 25; // 18.10.2026 Added count column to extrema table (ATT-3987)
        // public static final int DB_VERSION = 26; // 21.10.2026 Added missing indexes on extrema and summaries tables (REQ-DAT-034, ATT-4008)
        // public static final int DB_VERSION = 27; // 04.11.2026 Added workout_photos table (ATT-43)
        // public static final int DB_VERSION = 28; // 08.11.2026 Added recordingErrors column (ATT-5886)
        // public static final int DB_VERSION = 29; // 10.11.2026 Added cardio_power_dynamics table (ATT-3904)
        // public static final int DB_VERSION = 30; // 11.11.2026 Added rpe and feel columns (ATT-6879)
        // public static final int DB_VERSION = 31; // 15.11.2026 Added Polar H10 retry sync pending columns (ATT-7919)
        // public static final int DB_VERSION = 32; // 23.11.2026 Added epic workout flag column (ATT-9021 / REQ-DAT-050.1)
        // public static final int DB_VERSION = 33; // 25.11.2026 Added RaceResults companion table & date index (ATT-9025 / REQ-DAT-051.1)
        public static final int DB_VERSION = 39; // 18.12.2026 Added powerOutlierState override column (ATT-10641 / REQ-DAT-053.7)

        protected static final String CREATE_TABLE = "create table " + WorkoutSummaries.TABLE + " ("
                + WorkoutSummaries.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + WorkoutSummaries.WORKOUT_NAME + " text,"
                + WorkoutSummaries.FILE_BASE_NAME + " text,"
                // + WorkoutSummaries.ATHLETE_NAME + " text,"  // removed in verison 12
                + WorkoutSummaries.DESCRIPTION + " text,"
                + WorkoutSummaries.GOAL + " text,"
                + WorkoutSummaries.METHOD + " text,"
                // + WorkoutSummaries.SPORT + " text,"
                + WorkoutSummaries.B_SPORT + " text,"
                + WorkoutSummaries.SPORT_ID + " int,"
                + WorkoutSummaries.EQUIPMENT_ID + " int,"
                // + WorkoutSummaries.SAMPLING_TIME + " int,"  // removed in version 12.
                + WorkoutSummaries.TIME_START + " DATETIME DEFAULT CURRENT_TIMESTAMP,"
                + WorkoutSummaries.TIME_ACTIVE_s + " int,"
                + WorkoutSummaries.TIME_TOTAL_s + " int,"
                + WorkoutSummaries.DISTANCE_TOTAL_m + " real,"
                + WorkoutSummaries.SPEED_AVERAGE_mps + " real,"
                + WorkoutSummaries.GC_DATA + " text,"
                + WorkoutSummaries.CALORIES + " int,"
                + WorkoutSummaries.LAPS + " int,"
                + WorkoutSummaries.FINISHED + " int," // end of version 3
                // + WorkoutSummaries.PRIVATE + " int,"  removed in version 12.
                + WorkoutSummaries.COMMUTE + " int,"
                + WorkoutSummaries.TRAINER + " int,"
                + WorkoutSummaries.UPLOAD_TO_STRAVA + " int DEFAULT -1," // added in Version 16 (-1: check preferences, 0: no, 1: yes)
                + WorkoutSummaries.ASCENDING + " int,"
                + WorkoutSummaries.DESCENDING + " int," // end of version 4
                + WorkoutSummaries.MAP_POLYLINE + " text,"    // added in Version 13
                + WorkoutSummaries.DISTANCE_STREAM + " text," // added in Version 14
                + WorkoutSummaries.ALTITUDE_STREAM + " text," // added in Version 14
                + WorkoutSummaries.CLUSTER_ID + " int DEFAULT -1," // added in Version 20
                + WorkoutSummaries.EXTREMA_VALUES_CALCULATED + " int,"
                + WorkoutSummaries.BOUND_MIN_LAT + " real,"   // added in Version 21
                + WorkoutSummaries.BOUND_MIN_LNG + " real,"   // added in Version 21
                + WorkoutSummaries.BOUND_MAX_LAT + " real,"   // added in Version 21
                + WorkoutSummaries.BOUND_MAX_LNG + " real,"   // added in Version 21
                + WorkoutSummaries.RACE + " int DEFAULT 0, "  // added in Version 23
                + WorkoutSummaries.SOURCE + " text DEFAULT 'TRACKED', "  // added in Version 24
                + WorkoutSummaries.RECORDING_ERRORS + " text, "  // added in Version 28
                + WorkoutSummaries.RPE + " int, "  // added in Version 30 (ATT-6879)
                + WorkoutSummaries.FEEL + " int, "  // added in Version 30 (ATT-6879)
                + WorkoutSummaries.POLAR_DEVICE_ID + " text, "  // added in Version 31 (ATT-7919)
                + WorkoutSummaries.POLAR_EXERCISE_ID + " text, "  // added in Version 31 (ATT-7919)
                + WorkoutSummaries.POLAR_EXPECTED_START_MS + " int DEFAULT 0, "  // added in Version 31 (ATT-7919)
                + WorkoutSummaries.POLAR_EXPECTED_END_MS + " int DEFAULT 0, "  // added in Version 31 (ATT-7919)
                + WorkoutSummaries.POLAR_SYNC_PENDING + " int DEFAULT 0, "  // added in Version 31 (ATT-7919)
                + WorkoutSummaries.EPIC + " int DEFAULT 0, "  // added in Version 32 (ATT-9021)
                + WorkoutSummaries.EXCLUDE_FROM_PRS + " int DEFAULT 0, "  // added in Version 34 (ATT-9817)
                + WorkoutSummaries.POWER_OUTLIER_STATE + " int DEFAULT 0)";  // added in Version 39 (ATT-10641)

        protected static final String CREATE_TABLE_EXTREMA_VALUES = "CREATE TABLE IF NOT EXISTS " + WorkoutSummaries.TABLE_EXTREMA_VALUES + " ("
                + WorkoutSummaries.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + WorkoutSummaries.WORKOUT_ID + " int,"
                + WorkoutSummaries.EXTREMA_TYPE + " text,"
                + WorkoutSummaries.SENSOR_TYPE + " text,"
                + WorkoutSummaries.VALUE + " real," // end of version 5
                + WorkoutSummaries.LATITUDE + " real,"
                + WorkoutSummaries.LONGITUDE + " real,"
                + WorkoutSummaries.SAMPLES_COLUMN_ID + " int,"
                + WorkoutSummaries.COUNT + " int)";

        protected static final String CREATE_TABLE_ACCUMULATED_SENSORS = "CREATE TABLE IF NOT EXISTS " + WorkoutSummaries.TABLE_ACCUMULATED_SENSORS + " ("
                + WorkoutSummaries.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + WorkoutSummaries.WORKOUT_ID + " int,"
                + WorkoutSummaries.SENSOR_TYPE + " text)";

        protected static final String CREATE_TABLE_WORKOUT_PHOTOS = "CREATE TABLE IF NOT EXISTS " + WorkoutSummaries.TABLE_WORKOUT_PHOTOS + " ("
                + WorkoutSummaries.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + WorkoutSummaries.WORKOUT_ID + " INTEGER NOT NULL, "
                + WorkoutSummaries.PHOTO_FILE_PATH + " TEXT NOT NULL, "
                + WorkoutSummaries.PHOTO_TAKEN_AT_MS + " INTEGER, "
                + WorkoutSummaries.PHOTO_LATITUDE + " REAL, "
                + WorkoutSummaries.PHOTO_LONGITUDE + " REAL, "
                + WorkoutSummaries.PHOTO_CAPTION + " TEXT)";

        protected static final String CREATE_TABLE_CARDIO_POWER_DYNAMICS = "CREATE TABLE IF NOT EXISTS " + WorkoutSummaries.TABLE_CARDIO_POWER_DYNAMICS + " ("
                + WorkoutSummaries.CPD_WORKOUT_ID + " INTEGER PRIMARY KEY, "
                + WorkoutSummaries.CPD_TAU_START + " REAL, "
                + WorkoutSummaries.CPD_HR0_START + " REAL, "
                + WorkoutSummaries.CPD_K_START + " REAL, "
                + WorkoutSummaries.CPD_HR200_START + " REAL, "
                + WorkoutSummaries.CPD_R2_START + " REAL, "
                + WorkoutSummaries.CPD_RMSE_START + " REAL, "
                + WorkoutSummaries.CPD_TAU_END + " REAL, "
                + WorkoutSummaries.CPD_HR0_END + " REAL, "
                + WorkoutSummaries.CPD_K_END + " REAL, "
                + WorkoutSummaries.CPD_HR200_END + " REAL, "
                + WorkoutSummaries.CPD_R2_END + " REAL, "
                + WorkoutSummaries.CPD_RMSE_END + " REAL, "
                + WorkoutSummaries.CPD_DELTA_HR200 + " REAL, "
                + WorkoutSummaries.CPD_DELTA_TAU + " REAL, "
                + WorkoutSummaries.CPD_DELTA_HR0 + " REAL, "
                // Referential cascade is enforced explicitly inside deleteWorkout() transaction; PRAGMA foreign_keys stays off to preserve REQ-CON-017 passive onOpen & orphan-cleanup tests.
                + "FOREIGN KEY(" + WorkoutSummaries.CPD_WORKOUT_ID + ") REFERENCES "
                + WorkoutSummaries.TABLE + "(" + WorkoutSummaries.C_ID + ") ON DELETE CASCADE)";

        private static final String TAG = "WorkoutSummariesDbHelper";
        private static final boolean DEBUG = TrainingApplication.getDebug(true);

        // Constructor
        public WorkoutSummariesDbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);

            this.mContext = context.getApplicationContext();
        }
        // TODO: add location (latitude and longitude) and add them when needed

        @Override
        public void onConfigure(@NonNull SQLiteDatabase db) {
            super.onConfigure(db);
            SqliteConnectionConfig.configureConnection(db);
        }

        @Override
        public void onOpen(@NonNull SQLiteDatabase db) {
            // REQ-CON-017 / ATT-3990: Passive hook; zero side-effects, zero mutations, zero thread allocations.
        }

        // Called only once, first time the DB is created
        @Override
        public void onCreate(@NonNull SQLiteDatabase db) {

            db.execSQL(CREATE_TABLE);
            if (DEBUG) Log.d(TAG, "onCreate sql: " + CREATE_TABLE);

            // new in version 4:
            db.execSQL(CREATE_TABLE_EXTREMA_VALUES);
            if (DEBUG) Log.d(TAG, "onCreate sql: " + CREATE_TABLE_EXTREMA_VALUES);

            db.execSQL(CREATE_TABLE_ACCUMULATED_SENSORS);
            if (DEBUG) Log.d(TAG, "onCreate sql: " + CREATE_TABLE_ACCUMULATED_SENSORS);

            // index for start location queries (ATT-1734)
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_extrema_sensor_extrema ON " + WorkoutSummaries.TABLE_EXTREMA_VALUES
                    + " (" + WorkoutSummaries.SENSOR_TYPE + ", " + WorkoutSummaries.EXTREMA_TYPE + ")");

            // unique composite index prefixed by workoutId for extrema lookup & race-free upsert (REQ-DAT-034, REQ-STB-047.3)
            db.execSQL(WorkoutSummariesSchemaAndAltitudeHelper.CREATE_UNIQUE_EXTREMA_INDEX_SQL);

            // index on clusterId for cluster workouts lookup (REQ-DAT-034 / ATT-4008)
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_summaries_cluster_id ON " + WorkoutSummaries.TABLE
                    + " (" + WorkoutSummaries.CLUSTER_ID + ")");

            // case-insensitive index for deduplication and lookup (REQ-MIG-042 / ATT-3991)
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_summaries_file_base_name_nocase ON "
                    + WorkoutSummaries.TABLE + " (" + WorkoutSummaries.FILE_BASE_NAME + " COLLATE NOCASE)");

            // workout photos table and index (REQ-DAT-038 / ATT-43)
            db.execSQL(CREATE_TABLE_WORKOUT_PHOTOS);
            if (DEBUG) Log.d(TAG, "onCreate sql: " + CREATE_TABLE_WORKOUT_PHOTOS);
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_workout_photos_workout_id ON " + WorkoutSummaries.TABLE_WORKOUT_PHOTOS
                    + " (" + WorkoutSummaries.WORKOUT_ID + ")");

            // cardio_power_dynamics table (REQ-REV-009 / ATT-3904)
            db.execSQL(CREATE_TABLE_CARDIO_POWER_DYNAMICS);
            if (DEBUG) Log.d(TAG, "onCreate sql: " + CREATE_TABLE_CARDIO_POWER_DYNAMICS);

            // RaceResults companion table and date index (REQ-DAT-051.1 / ATT-9025)
            db.execSQL(RaceResultsSchema.CREATE_TABLE_SQL);
            db.execSQL(RaceResultsSchema.CREATE_INDEX_RACE_DATE_SQL);
            db.execSQL(WorkoutPauseSchema.CREATE_TABLE_SQL);
            db.execSQL(WorkoutPauseSchema.CREATE_INDEX_WORKOUT_START_SQL);
        }

        private void addColumn(@NonNull SQLiteDatabase db, String table, String column, String type, String defaultValue) {
            SqliteSchemaUtils.addColumnIfNotExists(db, table, column, type, defaultValue);
        }

        /**
         * Safely and fail-fast adds a column to a table only if it does not already exist (REQ-STB-049.3).
         */
        private void addColumnIfNotExists(SQLiteDatabase db, String tableName, String columnName, String columnType, String defaultValue) {
            SqliteSchemaUtils.addColumnIfNotExists(db, tableName, columnName, columnType, defaultValue);
        }

        private boolean doesTableExist(@NonNull SQLiteDatabase db, @NonNull String tableName) {
            try (Cursor cursor = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", new String[]{tableName})) {
                return cursor != null && cursor.moveToFirst();
            } catch (Exception e) {
                return false;
            }
        }

        private boolean doesColumnExist(@NonNull SQLiteDatabase db, @NonNull String tableName, @NonNull String columnName) {
            return SqliteSchemaUtils.hasColumn(db, tableName, columnName);
        }

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 4) {
                Log.i(TAG, "upgrading to DB version 4");
                // addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.PRIVATE, "int");  // removed in version 12
                addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.COMMUTE, "int", "0");
                addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.TRAINER, "int", "0");
                addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.ASCENDING, "int", "0");
                addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.DESCENDING, "int", "0");

                db.execSQL(CREATE_TABLE_EXTREMA_VALUES);
                db.execSQL(CREATE_TABLE_ACCUMULATED_SENSORS);
            }

            if (oldVersion < 5) {  // this version of the database was never released.
                Log.i(TAG, "upgrading to DB version 5");

                addColumn(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXTREMA_VALUES_CALCULATED, "int", "0");
            }

            if (oldVersion < 6) {
                Log.i(TAG, "upgrading to DB version 6");

                // must not be executed because when upgrading from version 4, this column is already present!
                // addColumn(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.SAMPLES_COLUMN_ID, "int");
            }

            if (oldVersion < 7) {
                Log.i(TAG, "upgrading to DB version 7");

                // add MaxLineDistance Stuff but this did not work as expected
            }

            if (oldVersion < 10 && doesTableExist(db, "WorkoutNamePatterns")) {
                addColumnIfNotExists(db, "WorkoutNamePatterns", "counter", "int", "0");
            }

            if (oldVersion < 11) {
                Log.i(TAG, "upgrading to DB version 11");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.SPORT_ID, "int", "0");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.B_SPORT, "text", null);

                if (doesColumnExist(db, WorkoutSummaries.TABLE, "sport")) {
                    ContentValues contentValues = new ContentValues();
                    try (Cursor cursor = db.query(WorkoutSummaries.TABLE,
                            new String[]{WorkoutSummaries.C_ID, "sport"},
                            null, null,
                            null, null, null)) {
                        if (cursor != null) {
                            int idCol = cursor.getColumnIndex(WorkoutSummaries.C_ID);
                            int sportCol = cursor.getColumnIndex("sport");
                            while (cursor.moveToNext()) {
                                contentValues.clear();
                                long id = idCol != -1 ? cursor.getLong(idCol) : -1L;
                                String sport = sportCol != -1 ? cursor.getString(sportCol) : "";
                                contentValues.put(WorkoutSummaries.SPORT_ID, SportTypeDatabaseManager.getSportTypeIdFromTTSportTypeName(sport));
                                contentValues.put(WorkoutSummaries.B_SPORT, SportTypeDatabaseManager.getBSportType(sport).name());
                                db.update(WorkoutSummaries.TABLE, contentValues,
                                        WorkoutSummaries.C_ID + "=?", new String[]{Long.toString(id)});
                            }
                        }
                    }
                }

                if (doesTableExist(db, "WorkoutNamePatterns")) {
                    addColumnIfNotExists(db, "WorkoutNamePatterns", "sportId", "text", "'???'");

                    if (doesColumnExist(db, "WorkoutNamePatterns", "sport")) {
                        ContentValues contentValues = new ContentValues();
                        try (Cursor cursor = db.query("WorkoutNamePatterns",
                                new String[]{WorkoutSummaries.C_ID, "sport"},
                                null, null,
                                null, null, null)) {
                            if (cursor != null) {
                                int idCol = cursor.getColumnIndex(WorkoutSummaries.C_ID);
                                int sportCol = cursor.getColumnIndex("sport");
                                while (cursor.moveToNext()) {
                                    contentValues.clear();
                                    long id = idCol != -1 ? cursor.getLong(idCol) : -1L;
                                    String sport = sportCol != -1 ? cursor.getString(sportCol) : "";
                                    contentValues.put("sportId", String.valueOf(SportTypeDatabaseManager.getSportTypeIdFromTTSportTypeName(sport)));
                                    db.update("WorkoutNamePatterns", contentValues,
                                            WorkoutSummaries.C_ID + "=?", new String[]{Long.toString(id)});
                                }
                            }
                        }
                    }
                }
            }

            if (oldVersion < 12) {
                // do nothing.  The removed rows does not matter.
            }

            if (oldVersion < 13) {
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.MAP_POLYLINE, "text", "''");
            }

            if (oldVersion < 14) {
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.DISTANCE_STREAM, "text", "''");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.ALTITUDE_STREAM, "text", "''");
            }

            if (oldVersion < 16) {
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.UPLOAD_TO_STRAVA, "int", "-1");
            }

            if (oldVersion < 17) {
                // Bugfix for version 14 error: ensure columns exist
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.DISTANCE_STREAM, "text", "''");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.ALTITUDE_STREAM, "text", "''");

                // REQ-MIG-046.2: Heavy cross-database backfill excised from synchronous onUpgrade.
                // Dispatched asynchronously off UI thread by DatabaseBackfillManager.
            }

            // 18 failed due ot a bug
            if (oldVersion < 19) {
                Log.i(TAG, "upgrading to DB version 19");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.LATITUDE, "real", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.LONGITUDE, "real", null);

                // REQ-MIG-046.2: Heavy cross-database backfill excised from synchronous onUpgrade.
                // Dispatched asynchronously off UI thread by DatabaseBackfillManager.
            }

            if (oldVersion < 20) {
                Log.i(TAG, "upgrading to DB version 20");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.CLUSTER_ID, "int", "-1");

                // Trigger re-learning to populate clusterIds
                // We'll run migration logic after upgrade finished in TrainingApplication or here?
                // It's safer to do it in RouteClusterEngine.migrateHistory
            }

            if (oldVersion < 21) {
                Log.i(TAG, "upgrading to DB version 21 (Adding spatial bounds)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MIN_LAT, "real", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MIN_LNG, "real", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MAX_LAT, "real", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.BOUND_MAX_LNG, "real", null);

                // REQ-MIG-046.2: Heavy cross-database backfill excised from synchronous onUpgrade.
                // Dispatched asynchronously off UI thread by DatabaseBackfillManager.
            }

            if (oldVersion < 22) {
                Log.i(TAG, "upgrading to DB version 22 (Adding composite index on extrema table for start locations)");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_extrema_sensor_extrema ON " + WorkoutSummaries.TABLE_EXTREMA_VALUES
                        + " (" + WorkoutSummaries.SENSOR_TYPE + ", " + WorkoutSummaries.EXTREMA_TYPE + ")");
            }

            if (oldVersion < 23) {
                Log.i(TAG, "upgrading to DB version 23 (Adding race column)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RACE, "int", "0");
            }

            if (oldVersion < 24) {
                Log.i(TAG, "upgrading to DB version 24 (Adding source column)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.SOURCE, "text", "'TRACKED'");
            }

            if (oldVersion < 25) {
                Log.i(TAG, "upgrading to DB version 25 (Adding count column to extrema table)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE_EXTREMA_VALUES, WorkoutSummaries.COUNT, "int", null);
            }

            if (oldVersion < 26) {
                Log.i(TAG, "upgrading to DB version 26 (Adding composite extrema index, clusterId index, and fileBaseName NOCASE index)");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_extrema_workout_sensor_extrema ON " + WorkoutSummaries.TABLE_EXTREMA_VALUES
                        + " (" + WorkoutSummaries.WORKOUT_ID + ", " + WorkoutSummaries.SENSOR_TYPE + ", " + WorkoutSummaries.EXTREMA_TYPE + ")");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_summaries_cluster_id ON " + WorkoutSummaries.TABLE
                        + " (" + WorkoutSummaries.CLUSTER_ID + ")");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_summaries_file_base_name_nocase ON "
                        + WorkoutSummaries.TABLE + " (" + WorkoutSummaries.FILE_BASE_NAME + " COLLATE NOCASE)");
            }

            if (oldVersion < 27) {
                Log.i(TAG, "upgrading to DB version 27 (Adding workout_photos table and index)");
                db.execSQL(CREATE_TABLE_WORKOUT_PHOTOS);
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_workout_photos_workout_id ON " + WorkoutSummaries.TABLE_WORKOUT_PHOTOS
                        + " (" + WorkoutSummaries.WORKOUT_ID + ")");
            }

            if (oldVersion < 28) {
                Log.i(TAG, "upgrading to DB version 28 (Adding recordingErrors column)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RECORDING_ERRORS, "text", null);
            }

            if (oldVersion < 29) {
                Log.i(TAG, "upgrading to DB version 29 (Adding cardio_power_dynamics table)");
                db.execSQL(CREATE_TABLE_CARDIO_POWER_DYNAMICS);
            }

            if (oldVersion < 30) {
                Log.i(TAG, "upgrading to DB version 30 (Adding rpe and feel columns to WorkoutSummaries)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.RPE, "int", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.FEEL, "int", null);
            }

            if (oldVersion < 31) {
                Log.i(TAG, "upgrading to DB version 31 (Adding polar offline sync retry columns)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_DEVICE_ID, "text", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXERCISE_ID, "text", null);
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXPECTED_START_MS, "int", "0");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_EXPECTED_END_MS, "int", "0");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.POLAR_SYNC_PENDING, "int", "0");
            }

            if (oldVersion < 32) {
                Log.i(TAG, "upgrading to DB version 32 (Adding epic column)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EPIC, "int", "0");
            }

            if (oldVersion < 33) {
                Log.i(TAG, "upgrading to DB version 33 (Adding RaceResults table and index)");
                db.execSQL(RaceResultsSchema.CREATE_TABLE_SQL);
                db.execSQL(RaceResultsSchema.CREATE_INDEX_RACE_DATE_SQL);
            }

            if (oldVersion < 34) {
                Log.i(TAG, "upgrading to DB version 34 (Adding excludeFromPrs column)");
                addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EXCLUDE_FROM_PRS, "int", "0");
            }
            if (oldVersion < 35) {
                db.execSQL(WorkoutPauseSchema.CREATE_TABLE_SQL);
                db.execSQL(WorkoutPauseSchema.CREATE_INDEX_WORKOUT_START_SQL);
            }
            if (oldVersion < 36) {
                addColumnIfNotExists(db, RaceResultsSchema.TABLE, RaceResultsSchema.NOTES, "TEXT", null);
            }
            if (oldVersion < 37) RaceResultsSchema.migrateToV37(db);
            if (oldVersion < 38) WorkoutSummariesSchemaAndAltitudeHelper.migrateToV38(db);
            if (oldVersion < 39) WorkoutSummariesSchemaAndAltitudeHelper.migrateToV39(db);
        }

        @Override
        public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            SqliteConnectionConfig.throwUnsupportedDowngrade(DB_NAME, oldVersion, newVersion);
        }

        public void migrateSpatialBounds(SQLiteDatabase db) {
            migrateSpatialBoundsStatic(db);
        }

        public static void migrateSpatialBoundsStatic(@NonNull SQLiteDatabase db) {
            Log.i(TAG, "Populating spatial bounds for existing workouts...");
            String selection = WorkoutSummaries.BOUND_MIN_LAT + " IS NULL AND "
                    + WorkoutSummaries.MAP_POLYLINE + " IS NOT NULL AND "
                    + WorkoutSummaries.MAP_POLYLINE + " != ''";
            List<long[]> idsAndBoundsIds = new ArrayList<>();
            List<StreamSummaryCalculator.GeoBounds> computedBounds = new ArrayList<>();
            try (Cursor cursor = db.query(WorkoutSummaries.TABLE,
                    new String[]{WorkoutSummaries.C_ID, WorkoutSummaries.MAP_POLYLINE},
                    selection, null, null, null, null)) {
                int idIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.C_ID);
                int polylineIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE);
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idIdx);
                    String polyline = cursor.getString(polylineIdx);
                    StreamSummaryCalculator.GeoBounds bounds = StreamSummaryCalculator.computeBoundsFromPolyline(polyline);
                    if (bounds != null) {
                        idsAndBoundsIds.add(new long[]{id});
                        computedBounds.add(bounds);
                    }
                }
            }
            if (computedBounds.isEmpty()) return;
            db.beginTransaction();
            try {
                ContentValues cv = new ContentValues();
                for (int i = 0; i < computedBounds.size(); i++) {
                    StreamSummaryCalculator.GeoBounds bounds = computedBounds.get(i);
                    cv.clear();
                    cv.put(WorkoutSummaries.BOUND_MIN_LAT, bounds.getMinLat());
                    cv.put(WorkoutSummaries.BOUND_MIN_LNG, bounds.getMinLng());
                    cv.put(WorkoutSummaries.BOUND_MAX_LAT, bounds.getMaxLat());
                    cv.put(WorkoutSummaries.BOUND_MAX_LNG, bounds.getMaxLng());
                    db.update(WorkoutSummaries.TABLE, cv, WorkoutSummaries.C_ID + "=?",
                            new String[]{String.valueOf(idsAndBoundsIds.get(i)[0])});
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }

        public void migrateExtremaPositions(SQLiteDatabase summariesDb) {
            migrateExtremaPositions(mContext, summariesDb);
        }

        public static void migrateExtremaPositions(@NonNull Context context, @NonNull SQLiteDatabase summariesDb) {
            Log.i(TAG, "Starting migration of extrema positions...");
            WorkoutSummariesDatabaseManager summariesManager = WorkoutSummariesDatabaseManager.getInstance(context);
            WorkoutSamplesDatabaseManager samplesManager = WorkoutSamplesDatabaseManager.getInstance(context);
            String selection = WorkoutSummaries.LATITUDE + " IS NULL AND " + WorkoutSummaries.EXTREMA_TYPE + " != ?";
            String[] selectionArgs = {ExtremaType.AVG.name()};
            String[] columns = {WorkoutSummaries.WORKOUT_ID, WorkoutSummaries.SENSOR_TYPE, WorkoutSummaries.EXTREMA_TYPE, WorkoutSummaries.VALUE};
            List<ExtremaUpdateRecord> pending = new ArrayList<>();
            List<Long> pendingWorkoutIds = new ArrayList<>();
            try (Cursor extremaCursor = summariesDb.query(WorkoutSummaries.TABLE_EXTREMA_VALUES, columns, selection, selectionArgs, null, null, null)) {
                int workoutIdIdx = extremaCursor.getColumnIndex(WorkoutSummaries.WORKOUT_ID);
                int sensorTypeIdx = extremaCursor.getColumnIndex(WorkoutSummaries.SENSOR_TYPE);
                int extremaTypeIdx = extremaCursor.getColumnIndex(WorkoutSummaries.EXTREMA_TYPE);
                int valueIdx = extremaCursor.getColumnIndex(WorkoutSummaries.VALUE);
                while (extremaCursor.moveToNext()) {
                    String sensorTypeName = extremaCursor.getString(sensorTypeIdx);
                    String extremaTypeName = extremaCursor.getString(extremaTypeIdx);
                    SensorType sensorType = EnumUtils.safeValueOfOrNull(SensorType.class, sensorTypeName, TAG);
                    ExtremaType extremaType = EnumUtils.safeValueOfOrNull(ExtremaType.class, extremaTypeName, TAG);
                    if (sensorType == null || extremaType == null) {
                        Log.w(TAG, "Skipping legacy position migration for unrecognized enum: " + sensorTypeName + " " + extremaTypeName);
                        continue;
                    }
                    pendingWorkoutIds.add(extremaCursor.getLong(workoutIdIdx));
                    pending.add(new ExtremaUpdateRecord(sensorType, extremaType, extremaCursor.getDouble(valueIdx), null));
                }
            }
            if (pending.isEmpty()) return;
            List<ExtremaUpdateRecord> resolved = new ArrayList<>();
            List<Long> resolvedWorkoutIds = new ArrayList<>();
            for (int i = 0; i < pending.size(); i++) {
                long workoutId = pendingWorkoutIds.get(i);
                ExtremaUpdateRecord item = pending.get(i);
                WorkoutSamplesDatabaseManager.LatLngValue legacyPos = samplesManager.getExtremaPosition(
                        summariesDb, summariesManager, workoutId, item.sensorType, item.extremaType);
                if (legacyPos != null && legacyPos.latLng != null) {
                    resolvedWorkoutIds.add(workoutId);
                    resolved.add(new ExtremaUpdateRecord(item.sensorType, item.extremaType, item.value, legacyPos.latLng));
                }
            }
            if (resolved.isEmpty()) return;
            summariesDb.beginTransaction();
            try {
                for (int i = 0; i < resolved.size(); i++) {
                    ExtremaUpdateRecord r = resolved.get(i);
                    summariesManager.updateExtremaValue(summariesDb, resolvedWorkoutIds.get(i),
                            r.sensorType, r.extremaType, r.value, r.position);
                }
                summariesDb.setTransactionSuccessful();
            } finally {
                summariesDb.endTransaction();
            }
        }

        /**
         * Combined migration for polylines and numerical streams.
         * Only one pass through the summaries table is performed.
         */
        public void migrateExistingWorkouts(SQLiteDatabase db, boolean forceRecalc) {
            migrateExistingWorkouts(mContext, db, forceRecalc);
        }

        public static void migrateExistingWorkouts(@NonNull Context context, @NonNull SQLiteDatabase db, boolean forceRecalc) {
            Log.i(TAG, "Starting combined migration (forceRecalc=" + forceRecalc + ")...");
            String selection = null;
            if (!forceRecalc) {
                selection = "(" + WorkoutSummaries.MAP_POLYLINE + " = '' OR " +
                        WorkoutSummaries.DISTANCE_STREAM + " = '' OR " +
                        WorkoutSummaries.ALTITUDE_STREAM + " = '')";
            }
            String[] projection = {WorkoutSummaries.C_ID, WorkoutSummaries.FILE_BASE_NAME};
            List<Long> workoutIds = new ArrayList<>();
            List<String> baseFileNames = new ArrayList<>();
            try (Cursor summaryCursor = db.query(WorkoutSummaries.TABLE, projection, selection, null, null, null, null)) {
                int idIdx = summaryCursor.getColumnIndex(WorkoutSummaries.C_ID);
                int fileIdx = summaryCursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME);
                while (summaryCursor.moveToNext()) {
                    long workoutId = summaryCursor.getLong(idIdx);
                    String baseFileName = summaryCursor.getString(fileIdx);
                    if (baseFileName != null) {
                        workoutIds.add(workoutId);
                        baseFileNames.add(baseFileName);
                    }
                }
            }
            for (int i = 0; i < workoutIds.size(); i++) {
                migrateOneWorkout(context, db, workoutIds.get(i), baseFileNames.get(i));
            }
        }

        public static void migrateOneWorkout(@NonNull Context context, @NonNull SQLiteDatabase db, long workoutId, @NonNull String baseFileName) {
            SQLiteDatabase samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).getDatabase();
            String tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName);
            try (Cursor tc = samplesDb.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
                    new String[]{baseFileName})) {
                if (tc == null || !tc.moveToFirst()) return;
            }
            List<LatLng> latLngs = new ArrayList<>();
            List<Double> altitudes = new ArrayList<>();
            List<Double> distances = new ArrayList<>();
            try (Cursor cursor = samplesDb.query(tableName, null, null, null, null, null, null)) {
                if (cursor != null) {
                    int latIdx = cursor.getColumnIndex("LATITUDE");
                    int lonIdx = cursor.getColumnIndex("LONGITUDE");
                    int altIdx = cursor.getColumnIndex("ALTITUDE");
                    int distIdx = cursor.getColumnIndex("DISTANCE_m");
                    if (cursor.moveToFirst()) {
                        do {
                            if (latIdx != -1 && lonIdx != -1 && !cursor.isNull(latIdx) && !cursor.isNull(lonIdx)) {
                                double lat = cursor.getDouble(latIdx);
                                double lon = cursor.getDouble(lonIdx);
                                if (Double.isFinite(lat) && Double.isFinite(lon)) {
                                    latLngs.add(new LatLng(lat, lon));
                                }
                            }
                            if (altIdx != -1 && distIdx != -1) {
                                if (!cursor.isNull(altIdx) && !cursor.isNull(distIdx)) {
                                    double alt = cursor.getDouble(altIdx);
                                    double dist = cursor.getDouble(distIdx);
                                    if (Double.isFinite(alt) && Double.isFinite(dist)) {
                                        altitudes.add(alt);
                                        distances.add(dist);
                                    }
                                }
                            } else if (distIdx != -1 && !cursor.isNull(distIdx)) {
                                double dist = cursor.getDouble(distIdx);
                                if (Double.isFinite(dist)) {
                                    distances.add(dist);
                                }
                            }
                        } while (cursor.move(WorkoutSummaries.ENCODING_STEP_SIZE));
                    }
                }
            }
            ContentValues values = new ContentValues();
            String encodedPolyline = StreamSummaryCalculator.encodePolyline(latLngs);
            if (encodedPolyline != null) {
                values.put(WorkoutSummaries.MAP_POLYLINE, encodedPolyline);
            }
            if (!altitudes.isEmpty()) {
                values.put(WorkoutSummaries.ALTITUDE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(altitudes));
            }
            if (!distances.isEmpty()) {
                values.put(WorkoutSummaries.DISTANCE_STREAM, StreamSummaryCalculator.encodeDoubleStreamOrEmpty(distances));
            }
            if (values.size() > 0) {
                db.beginTransaction();
                try {
                    db.update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + "=?", new String[]{String.valueOf(workoutId)});
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            }
        }
    }
}
