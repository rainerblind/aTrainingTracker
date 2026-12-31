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
import com.atrainingtracker.trainingtracker.database.WorkoutSummaryUpdate;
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
            if (cInstance != null && (instance == null || !cInstance.equals(instance))) {
                try {
                    cInstance.closeDatabase();
                } catch (Exception ignored) {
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
    public void updateWorkoutData(WorkoutSummaryUpdate workoutData) {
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
                WorkoutSummaries.C_ID + "=?",
                new String[]{String.valueOf(workoutData.getId())});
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
        return WorkoutSummariesClusterStatsQueries.getWorkoutClusterStatsForAllClusters(getDatabase());
    }

    /**
     * Calculates performance, volume, and recency statistics for a single Workout Cluster (REQ-SET-068).
     *
     * @param clusterId The ID of the workout cluster.
     * @return WorkoutClusterStats for the cluster, or default empty stats if none found.
     */
    @NonNull
    public WorkoutClusterStats getWorkoutClusterStats(long clusterId) {
        return WorkoutSummariesClusterStatsQueries.getWorkoutClusterStats(getDatabase(), clusterId);
    }

    /**
     * Functional row-mapper callback executed while a {@link Cursor} is positioned on a matching row;
     * the manager closes the underlying cursor deterministically via try-with-resources (`REQ-DAT-055.3`).
     */
    @FunctionalInterface
    public interface CursorRowMapper<T> {
        @Nullable
        T map(@NonNull Cursor cursor);
    }

    /**
     * Functional cursor consumer executed inside a try-with-resources scope so callers never assume
     * manual {@link Cursor} close ownership (`REQ-DAT-055.3`).
     */
    @FunctionalInterface
    public interface CursorConsumer {
        void accept(@NonNull Cursor cursor);
    }

    /**
     * Queries a single workout summary row by ID and maps it inside an internally-closed cursor
     * scope (`REQ-DAT-055.3`, retiring `@CursorProvider getWorkoutCursor`).
     */
    @Nullable
    public <T> T queryWorkoutById(long workoutId, @NonNull CursorRowMapper<T> mapper) {
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                null,
                WorkoutSummaries.C_ID + "=?",
                new String[]{Long.toString(workoutId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return mapper.map(cursor);
            }
            return null;
        }
    }

    /**
     * Explicit column projection for workout list hydration ({@link #queryAllWorkoutsDesc(CursorConsumer)}),
     * matching every column read by {@code WorkoutDataMapper.readCursorSnapshot} while excluding
     * unused legacy columns ({@code GC_DATA}, {@code B_SPORT}, {@code LAPS}, {@code EXTREMA_VALUES_CALCULATED})
     * ({@code REQ-STB-061.3}).
     */
    public static final String[] WORKOUT_LIST_COLUMNS = new String[]{
            WorkoutSummaries.C_ID,
            WorkoutSummaries.SPORT_ID,
            WorkoutSummaries.EQUIPMENT_ID,
            WorkoutSummaries.TIME_START,
            WorkoutSummaries.FILE_BASE_NAME,
            WorkoutSummaries.DISTANCE_TOTAL_m,
            WorkoutSummaries.MAP_POLYLINE,
            WorkoutSummaries.ALTITUDE_STREAM,
            WorkoutSummaries.DISTANCE_STREAM,
            WorkoutSummaries.WORKOUT_NAME,
            WorkoutSummaries.CLUSTER_ID,
            WorkoutSummaries.FINISHED,
            WorkoutSummaries.COMMUTE,
            WorkoutSummaries.TRAINER,
            WorkoutSummaries.RACE,
            WorkoutSummaries.EPIC,
            WorkoutSummaries.EXCLUDE_FROM_PRS,
            WorkoutSummaries.POWER_OUTLIER_STATE,
            WorkoutSummaries.SOURCE,
            WorkoutSummaries.UPLOAD_TO_STRAVA,
            WorkoutSummaries.BOUND_MIN_LAT,
            WorkoutSummaries.BOUND_MIN_LNG,
            WorkoutSummaries.BOUND_MAX_LAT,
            WorkoutSummaries.BOUND_MAX_LNG,
            WorkoutSummaries.TIME_ACTIVE_s,
            WorkoutSummaries.TIME_TOTAL_s,
            WorkoutSummaries.SPEED_AVERAGE_mps,
            WorkoutSummaries.ASCENDING,
            WorkoutSummaries.DESCENDING,
            WorkoutSummaries.DESCRIPTION,
            WorkoutSummaries.GOAL,
            WorkoutSummaries.METHOD,
            WorkoutSummaries.CALORIES,
            WorkoutSummaries.RECORDING_ERRORS,
            WorkoutSummaries.RPE,
            WorkoutSummaries.FEEL,
            WorkoutSummaries.POLAR_SYNC_PENDING,
            WorkoutSummaries.POLAR_DEVICE_ID,
            WorkoutSummaries.POLAR_EXERCISE_ID,
            WorkoutSummaries.POLAR_EXPECTED_START_MS,
            WorkoutSummaries.POLAR_EXPECTED_END_MS
    };

    /**
     * Explicit 10-column projection for ascending full-history cluster scans ({@link #queryAllWorkoutsAsc(CursorConsumer)}),
     * matching {@code ClusterWorkoutCandidateDto.fromCursor} and omitting large {@code ALTITUDE_STREAM},
     * {@code DISTANCE_STREAM}, {@code GC_DATA}, and text columns from 2 MB {@code CursorWindow}s ({@code REQ-STB-061.3}).
     */
    public static final String[] CLUSTER_CANDIDATE_COLUMNS = new String[]{
            WorkoutSummaries.C_ID,
            WorkoutSummaries.WORKOUT_NAME,
            WorkoutSummaries.FILE_BASE_NAME,
            WorkoutSummaries.SPORT_ID,
            WorkoutSummaries.DISTANCE_TOTAL_m,
            WorkoutSummaries.MAP_POLYLINE,
            WorkoutSummaries.BOUND_MIN_LAT,
            WorkoutSummaries.BOUND_MIN_LNG,
            WorkoutSummaries.BOUND_MAX_LAT,
            WorkoutSummaries.BOUND_MAX_LNG
    };

    /**
     * Streams all workouts sorted descending (newest first) projecting only {@link #WORKOUT_LIST_COLUMNS}
     * inside an internally-closed cursor scope (`REQ-DAT-055.3`).
     */
    public void queryAllWorkoutsDesc(@NonNull CursorConsumer consumer) {
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                WORKOUT_LIST_COLUMNS, null, null, null, null,
                WorkoutSummaries.TIME_START + " DESC")) {
            if (cursor != null) {
                consumer.accept(cursor);
            }
        }
    }

    /**
     * Streams all workouts sorted ascending (oldest first) projecting only {@link #CLUSTER_CANDIDATE_COLUMNS}
     * inside an internally-closed cursor scope (`REQ-DAT-055.3`).
     */
    public void queryAllWorkoutsAsc(@NonNull CursorConsumer consumer) {
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                CLUSTER_CANDIDATE_COLUMNS, null, null, null, null,
                WorkoutSummaries.TIME_START + " ASC")) {
            if (cursor != null) {
                consumer.accept(cursor);
            }
        }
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
     * Streams all finished workouts within {@code [startTimeS, endTimeS]} sorted by start time
     * ascending inside an internally-closed cursor scope (`REQ-DAT-055.3`).
     *
     * @param startTimeS Start of range in seconds.
     * @param endTimeS End of range in seconds.
     * @param consumer Callback consuming the cursor before automatic closure.
     */
    public void queryWorkoutsInRange(long startTimeS, long endTimeS, @NonNull CursorConsumer consumer) {
        String selection = "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) >= CAST(? AS INTEGER) AND " +
                "CAST(strftime('%s', " + WorkoutSummaries.TIME_START + ") AS INTEGER) <= CAST(? AS INTEGER) AND " +
                WorkoutSummaries.FINISHED + " = 1";
        String[] selectionArgs = {String.valueOf(startTimeS), String.valueOf(endTimeS)};
        try (Cursor cursor = getDatabase().query(
                WorkoutSummaries.TABLE,
                null, selection, selectionArgs, null, null,
                WorkoutSummaries.TIME_START + " ASC")) {
            if (cursor != null) {
                consumer.accept(cursor);
            }
        }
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
        return WorkoutSummariesExtremaQueries.getAllWorkoutStartLocations(getDatabase());
    }

    /**
     * ATT-3859 / REQ-UI-401.2: Retrieves lightweight training load summaries for all finished workouts
     * in a single batch query to populate the Performance Management Chart (PMC).
     */
    @NonNull
    public List<com.atrainingtracker.trainingtracker.physiology.WorkoutTrainingLoadSample> getWorkoutTrainingLoadRecords() {
        return WorkoutSummariesExtremaQueries.getWorkoutTrainingLoadRecords(getDatabase());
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
        return WorkoutSummariesExtremaQueries.getEncodedStreams(getDatabase(), workoutId);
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
        return WorkoutSummariesExtremaQueries.getExtremaForWorkouts(getDatabase(), workoutIds);
    }

    /**
     * Stichtag timestamp for Pioneer Early Adopter eligibility: 2027-01-31 23:59:59 (ATT-51 / ATT-6291 / REQ-SET-085).
     */
    public static final String PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59";

    /** SQLite predicate restricting Pioneer queries to native TRACKED or legacy NULL/blank SOURCE (REQ-SET-085.2, .5 / ATT-11052). */
    private static final String TRACKED_SOURCE_FILTER =
            "COALESCE(NULLIF(TRIM(" + WorkoutSummaries.SOURCE + "), ''), '"
                    + WorkoutSource.TRACKED.name() + "') = '" + WorkoutSource.TRACKED.name() + "'";

    /** Checks if at least one native TRACKED (or legacy NULL/blank SOURCE) workout started on or before cutoffTimestamp (REQ-SET-085.2). */
    public boolean hasWorkoutBefore(@NonNull String cutoffTimestamp) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        String query = "SELECT COUNT(*) FROM " + WorkoutSummaries.TABLE
                + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != '' AND "
                + WorkoutSummaries.TIME_START + " <= ? AND " + TRACKED_SOURCE_FILTER;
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
     * Resolves the earliest natively tracked workout year from the WorkoutSummaries database
     * (REQ-SET-085.5, ATT-5371, ATT-11052).
     *
     * @return Earliest 4-digit year of a TRACKED (or legacy NULL/blank SOURCE) workout, or null if none exist.
     */
    @Nullable
    public Integer getEarliestWorkoutYear() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return null;
        }
        String query = "SELECT MIN(" + WorkoutSummaries.TIME_START + ") FROM " + WorkoutSummaries.TABLE
                + " WHERE TRIM(" + WorkoutSummaries.TIME_START + ") != '' AND " + TRACKED_SOURCE_FILTER;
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
     * Returns the {@code FILE_BASE_NAME} of the most recent unfinished workout ({@code FINISHED = 0}),
     * or {@code null} when no unfinished workout exists (`REQ-ARC-011.1`, `ATT-10145`).
     */
    @Nullable
    public String getLatestUnfinishedWorkoutBaseFileName() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return null;
        }
        String selection = WorkoutSummaries.FINISHED + " = 0";
        try (Cursor cursor = db.query(
                WorkoutSummaries.TABLE,
                new String[]{WorkoutSummaries.FILE_BASE_NAME},
                selection,
                null,
                null,
                null,
                WorkoutSummaries.C_ID + " DESC",
                "1"
        )) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying latest unfinished workout baseFileName: " + e.getMessage(), e);
        }
        return null;
    }

    /**
     * Finalizes any unfinished workout in the database (ATT-635, ATT-3165 / REQ-UI-345, REQ-STB-064.1).
     *
     * @return Number of unfinished workout rows updated to {@code FINISHED = 1}.
     * @throws IllegalStateException if the database handle is null or closed.
     */
    public int discardOrFinishUnfinishedWorkout() {
        return discardOrFinishUnfinishedWorkout(null);
    }

    /**
     * Finalizes unfinished workouts, optionally excluding active {@code excludeWorkoutId} (REQ-STB-064.1).
     */
    public int discardOrFinishUnfinishedWorkout(@Nullable Long excludeWorkoutId) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            throw new IllegalStateException("Cannot finalize unfinished workouts: WorkoutSummaries.db is closed");
        }
        try {
            ContentValues values = new ContentValues();
            values.put(WorkoutSummaries.FINISHED, 1);
            String whereClause = "(" + WorkoutSummaries.FINISHED + " IS NULL OR " + WorkoutSummaries.FINISHED + " = 0)";
            String[] whereArgs = null;
            if (excludeWorkoutId != null && excludeWorkoutId > 0L) {
                whereClause = whereClause + " AND " + WorkoutSummaries.C_ID + " != ?";
                whereArgs = new String[]{String.valueOf(excludeWorkoutId)};
            }
            return db.update(WorkoutSummaries.TABLE, values, whereClause, whereArgs);
        } catch (RuntimeException e) {
            Log.e(TAG, "Error finalizing unfinished workout: " + e.getMessage(), e);
            throw e;
        }
    }

    /**
     * Marks a specific workout as finished; returns false if {@code workoutId <= 0} or absent (REQ-STB-064.1).
     */
    public boolean setWorkoutFinished(long workoutId) {
        if (workoutId <= 0L) return false;
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            throw new IllegalStateException("Cannot mark workout " + workoutId + " finished: WorkoutSummaries.db is closed");
        }
        try {
            ContentValues values = new ContentValues();
            values.put(WorkoutSummaries.FINISHED, 1);
            return db.update(WorkoutSummaries.TABLE, values, WorkoutSummaries.C_ID + " = ?",
                    new String[]{String.valueOf(workoutId)}) > 0;
        } catch (RuntimeException e) {
            Log.e(TAG, "Error setting workout " + workoutId + " to finished: " + e.getMessage(), e);
            throw e;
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
            } catch (Exception e) {
                if (e instanceof java.util.concurrent.CancellationException) throw (java.util.concurrent.CancellationException) e;
                Log.w(TAG, "Error deleting polar raw sidecar for " + baseFileName + ": " + e.getMessage());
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
        return WorkoutSummariesMapStreamQueries.insertPhoto(
                getDatabase(), workoutId, filePath, takenAtMs, latitude, longitude, caption);
    }

    @NonNull
    public List<WorkoutPhotoEntry> getPhotosForWorkout(long workoutId) {
        return WorkoutSummariesMapStreamQueries.getPhotosForWorkout(getDatabase(), workoutId);
    }

    /**
     * Updates the geographic coordinates of a persisted photo entry (REQ-UI-448.4 / ATT-5479).
     */
    public boolean updatePhotoCoordinates(long photoId, @Nullable Double latitude, @Nullable Double longitude) {
        return WorkoutSummariesMapStreamQueries.updatePhotoCoordinates(getDatabase(), photoId, latitude, longitude);
    }

    public boolean deletePhoto(long photoId) {
        return WorkoutSummariesMapStreamQueries.deletePhoto(getDatabase(), photoId);
    }

    public boolean deletePhotosForWorkout(long workoutId) {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        db.delete(WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
                WorkoutSummaries.WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
        deleteWorkoutPhotoFiles(workoutId);
        return true;
    }

    /**
     * Saves or updates 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    public void saveCardioPowerDynamics(long workoutId, @NonNull CardioPowerDynamicsRecord record) {
        WorkoutSummariesMapStreamQueries.saveCardioPowerDynamics(getDatabase(), workoutId, record);
    }

    /**
     * Retrieves stored 1st-order dynamical Power-HR parameters for a workout (REQ-REV-009 / ATT-3904).
     */
    @Nullable
    public CardioPowerDynamicsRecord getCardioPowerDynamics(long workoutId) {
        return WorkoutSummariesMapStreamQueries.getCardioPowerDynamics(getDatabase(), workoutId);
    }

    /**
     * Batch query for cardio power dynamics across multiple workouts (REQ-REV-010 / ATT-3905).
     */
    @NonNull
    public java.util.Map<Long, CardioPowerDynamicsRecord> getCardioPowerDynamicsForWorkouts(@NonNull java.util.Collection<Long> workoutIds) {
        return WorkoutSummariesMapStreamQueries.getCardioPowerDynamicsForWorkouts(getDatabase(), workoutIds);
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
     */
    @NonNull
    public java.util.List<CardioPowerTrendSample> getCardioPowerDynamicsFitnessTrendSamples(double minR2) {
        return WorkoutSummariesMapStreamQueries.getCardioPowerDynamicsFitnessTrendSamples(getDatabase(), minR2);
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
        return WorkoutSummariesClusterStatsQueries.getStatsForColumn(getDatabase(), column, id);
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
     */
    public Stats getStatsForPeriod(String column, long id, long startTimeS, long endTimeS) {
        return WorkoutSummariesClusterStatsQueries.getStatsForPeriod(getDatabase(), column, id, startTimeS, endTimeS);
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
                + WorkoutSummaries.SPORT_ID + " int DEFAULT 0,"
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
                + WorkoutSummaries.MAP_POLYLINE + " text DEFAULT '',"    // added in Version 13
                + WorkoutSummaries.DISTANCE_STREAM + " text DEFAULT ''," // added in Version 14
                + WorkoutSummaries.ALTITUDE_STREAM + " text DEFAULT ''," // added in Version 14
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
            super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);

            this.mContext = SqliteConnectionConfig.normalizeApplicationContext(context);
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

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            WorkoutSummariesMigrationHelper.upgrade(db, oldVersion);
        }

        @Override
        public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            SqliteConnectionConfig.throwUnsupportedDowngrade(DB_NAME, oldVersion, newVersion);
        }

        public void migrateSpatialBounds(SQLiteDatabase db) {
            migrateSpatialBoundsStatic(db);
        }

        public static void migrateSpatialBoundsStatic(@NonNull SQLiteDatabase db) {
            WorkoutSummariesMigrationHelper.migrateSpatialBoundsStatic(db);
        }

        public void migrateExtremaPositions(SQLiteDatabase summariesDb) {
            migrateExtremaPositions(mContext, summariesDb);
        }

        public static void migrateExtremaPositions(@NonNull Context context, @NonNull SQLiteDatabase summariesDb) {
            WorkoutSummariesMigrationHelper.migrateExtremaPositions(context, summariesDb);
        }

        /**
         * Combined migration for polylines and numerical streams.
         * Only one pass through the summaries table is performed.
         */
        public void migrateExistingWorkouts(SQLiteDatabase db, boolean forceRecalc) {
            migrateExistingWorkouts(mContext, db, forceRecalc);
        }

        public static void migrateExistingWorkouts(@NonNull Context context, @NonNull SQLiteDatabase db, boolean forceRecalc) {
            WorkoutSummariesMigrationHelper.migrateExistingWorkouts(context, db, forceRecalc);
        }

        public static void migrateOneWorkout(@NonNull Context context, @NonNull SQLiteDatabase db, long workoutId, @NonNull String baseFileName) {
            WorkoutSummariesMigrationHelper.migrateOneWorkout(context, db, workoutId, baseFileName);
        }
    }
}
