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
import android.database.sqlite.SQLiteFullException;
import android.database.sqlite.SQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.trainingtracker.TrainingApplication;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class LapsDatabaseManager extends BaseDatabaseManager<LapsDatabaseManager.LapsDbHelper> {

    private static final String TAG = LapsDatabaseManager.class.getName();
    private static final boolean DEBUG = TrainingApplication.getDebug(true);
    private static final DateTimeFormatter UTC_TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US).withZone(ZoneOffset.UTC);

    // --- Singleton Pattern Implementation ---

    private static volatile LapsDatabaseManager cInstance;

    // Private constructor to prevent direct instantiation
    private LapsDatabaseManager(@NonNull Context context) {
        // The helper is instantiated with the application context to prevent leaks.
        super(new LapsDbHelper(SqliteConnectionConfig.normalizeApplicationContext(context)));
    }

    /**
     * Gets the single, thread-safe instance of the LapsDatabaseManager.
     *
     * @param context Any context, will be converted to application context.
     * @return The singleton instance.
     */
    @NonNull
    public static LapsDatabaseManager getInstance(@NonNull Context context) {
        // Use double-checked locking for thread-safe lazy initialization.
        if (cInstance == null) {
            synchronized (LapsDatabaseManager.class) {
                if (cInstance == null) {
                    cInstance = new LapsDatabaseManager(context);
                }
            }
        }
        return cInstance;
    }

    /**
     * Resets the singleton instance for Robolectric/unit tests so each test uses a fresh SQLite DB.
     */
    @androidx.annotation.VisibleForTesting
    public static synchronized void resetForTesting(@Nullable LapsDatabaseManager testInstance) {
        if (cInstance != null && (testInstance == null || !cInstance.equals(testInstance))) {
            try {
                cInstance.closeDatabase();
            } catch (Exception ignored) {
            }
        }
        cInstance = testInstance;
    }

    // --- End of Singleton Pattern ---


    // --- High-level helper methods ---

    /**
     * Inserts a new lap record into the database.
     *
     * <p>Functional Description: Writes a completed lap's metrics (time, distance, speed, etc.) to the
     * {@link Laps#TABLE} table for the specified workout.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002} and defect fix {@code ATT-896},
     * attempts to persist zero-duration/zero-distance phantom laps (where {@code lapTime <= 0} and
     * {@code lapDistance <= 0.0}) are strictly rejected and logged as warnings. Additionally, {@code averageSpeed}
     * is guarded against {@link Double#NaN} or infinite values.
     *
     * @param workoutId The ID of the workout.
     * @param lapNr The 1-based lap sequence number.
     * @param timeStart The ISO start timestamp of the lap.
     * @param lapTime The total time of the lap in seconds.
     * @param lapDistance The total distance of the lap in meters.
     * @param averageSpeed The average speed of the lap in m/s.
     * @param name Optional lap name/title.
     * @param description Optional lap description.
     * @return {@code true} if the lap row was persisted, {@code false} if rejected or failed.
     */
    public boolean saveLap(long workoutId, long lapNr, @Nullable String timeStart, int lapTime, double lapDistance, double averageSpeed, @Nullable String name, @Nullable String description) {
        return saveLap(workoutId, lapNr, timeStart, lapTime, lapDistance, averageSpeed, name, description, null);
    }

    /**
     * Inserts a new lap record with optional persisted Running Dynamics averages (`REQ-EXP-054.3`, `Laps.db` v4).
     *
     * @return {@code true} if the lap row was persisted, {@code false} if rejected or failed (`REQ-STB-061.2`).
     */
    public boolean saveLap(
            long workoutId,
            long lapNr,
            @Nullable String timeStart,
            int lapTime,
            double lapDistance,
            double averageSpeed,
            @Nullable String name,
            @Nullable String description,
            @Nullable LapRunningDynamics runningDynamics) {
        if (DEBUG)
            Log.i(TAG, "saveLap: workoutId=" + workoutId + ", lapNr=" + lapNr + ", timeStart=" + timeStart + ", lapTime=" + lapTime + ", lapDistance=" + lapDistance + ", name=" + name);

        // ATT-896 / REQ-TRK-002: Strict rejection of zero-duration / zero-distance laps
        if (lapTime <= 0 && lapDistance <= 0.0) {
            Log.w(TAG, "Rejecting zero-duration/zero-distance lap for workoutId: " + workoutId + ", lapNr: " + lapNr);
            return false;
        }

        double safeAverageSpeed = (Double.isNaN(averageSpeed) || Double.isInfinite(averageSpeed))
                ? ((lapTime > 0) ? (lapDistance / lapTime) : 0.0)
                : averageSpeed;

        // REQ-TRK-090.2: Derive UTC start timestamp from lap duration when caller omits timeStart
        String resolvedTimeStart = timeStart;
        if (resolvedTimeStart == null && lapTime > 0) {
            long fallbackStartMs = Math.max(0L, System.currentTimeMillis() - (lapTime * 1000L));
            resolvedTimeStart = UTC_TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(fallbackStartMs));
        }

        // Create and fill content values
        ContentValues values = new ContentValues();
        values.put(Laps.WORKOUT_ID, workoutId);
        values.put(Laps.LAP_NR, lapNr);
        if (resolvedTimeStart != null) {
            values.put(Laps.TIME_START, resolvedTimeStart);
        }
        values.put(Laps.TIME_TOTAL_s, lapTime);
        values.put(Laps.DISTANCE_TOTAL_m, lapDistance);
        values.put(Laps.SPEED_AVERAGE_mps, safeAverageSpeed);
        if (name != null) {
            values.put(Laps.NAME, name);
        }
        if (description != null) {
            values.put(Laps.DESCRIPTION, description);
        }
        putRunningDynamics(values, runningDynamics);

        try {
            long rowId = getDatabase().insertOrThrow(Laps.TABLE, null, values);
            return rowId != -1L;
        } catch (Exception e) {
            Log.e(TAG, "Error saving lap for workoutId: " + workoutId, e);
            return false;
        }
    }

    private static void putFiniteDouble(@NonNull ContentValues values, @NonNull String column, @Nullable Double value) {
        if (value != null && !Double.isNaN(value) && !Double.isInfinite(value)) {
            values.put(column, value);
        }
    }

    private static void putFiniteDoubleOrNull(@NonNull ContentValues values, @NonNull String column, @Nullable Double value) {
        if (value != null && !Double.isNaN(value) && !Double.isInfinite(value)) {
            values.put(column, value);
        } else {
            values.putNull(column);
        }
    }

    private static void putRunningDynamics(@NonNull ContentValues values, @Nullable LapRunningDynamics runningDynamics) {
        if (runningDynamics == null) {
            return;
        }
        putFiniteDouble(values, Laps.AVG_VERTICAL_OSCILLATION_cm, runningDynamics.getAvgVerticalOscillationCm());
        putFiniteDouble(values, Laps.AVG_GROUND_CONTACT_TIME_ms, runningDynamics.getAvgGroundContactTimeMs());
        putFiniteDouble(values, Laps.AVG_GROUND_CONTACT_BALANCE_pct, runningDynamics.getAvgGroundContactBalancePct());
        putFiniteDouble(values, Laps.AVG_STEP_LENGTH_m, runningDynamics.getAvgStepLengthM());
        putFiniteDouble(values, Laps.AVG_VERTICAL_RATIO_pct, runningDynamics.getAvgVerticalRatioPct());
    }

    @Nullable
    private static Double getNullableDouble(@NonNull Cursor cursor, int columnIndex) {
        return (columnIndex != -1 && !cursor.isNull(columnIndex)) ? cursor.getDouble(columnIndex) : null;
    }

    public boolean saveLap(long workoutId, long lapNr, @Nullable String timeStart, int lapTime, double lapDistance, double averageSpeed) {
        return saveLap(workoutId, lapNr, timeStart, lapTime, lapDistance, averageSpeed, null, null);
    }

    /**
     * Creates and saves a new lap entry in the database.
     * This is the preferred way to create a new lap.
     * @param workoutId The ID of the workout this lap belongs to.
     * @param lapNr The number of the lap.
     * @param lapTime The total time of the lap in seconds.
     * @param lapDistance The total distance of the lap in meters.
     * @param averageSpeed The average speed of the lap in m/s.
     * @return {@code true} if the lap row was persisted, {@code false} if rejected or failed.
     */
    public boolean saveLap(long workoutId, long lapNr, int lapTime, double lapDistance, double averageSpeed) {
        return saveLap(workoutId, lapNr, null, lapTime, lapDistance, averageSpeed, null, null);
    }

    /**
     * Deletes all lap data associated with a specific workoutId.
     * This is the preferred way to delete laps, as it encapsulates the logic.
     * @param workoutId The ID of the workout to delete laps for.
     */
    public void deleteWorkout(long workoutId) {
        SQLiteDatabase db = getDatabase();
        try {
            int rowsAffected = db.delete(Laps.TABLE, Laps.WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
            if (DEBUG) Log.d(TAG, "Deleted " + rowsAffected + " laps for workoutId: " + workoutId);
        } catch (Exception e) {
            Log.e(TAG, "Error deleting laps for workoutId: " + workoutId, e);
        }
    }

    /**
     * Retrieves all recorded valid laps for a specific workout, ordered by lap number ascending.
     *
     * <p>Functional Description: Queries {@link Laps#TABLE} for all laps associated with {@code workoutId}.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002} and {@code ATT-896}, historical corrupted
     * or empty phantom laps (where {@code TIME_TOTAL_s <= 0 AND DISTANCE_TOTAL_m <= 0}) are filtered out
     * at the database layer to ensure they never render in UI summaries or export files.
     *
     * @param workoutId The workout ID.
     * @return List of LapData objects, or empty list if no laps found.
     */
    @NonNull
    public java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData> getLaps(long workoutId) {
        java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData> laps = new java.util.ArrayList<>();
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(
                Laps.TABLE,
                null,
                Laps.WORKOUT_ID + " = ? AND (" + Laps.TIME_TOTAL_s + " > 0 OR " + Laps.DISTANCE_TOTAL_m + " > 0)",
                new String[]{String.valueOf(workoutId)},
                null,
                null,
                Laps.LAP_NR + " ASC, " + Laps.C_ID + " ASC"
        )) {
            if (cursor != null) {
                int idIdx = cursor.getColumnIndexOrThrow(Laps.C_ID);
                int workoutIdIdx = cursor.getColumnIndexOrThrow(Laps.WORKOUT_ID);
                int lapNrIdx = cursor.getColumnIndexOrThrow(Laps.LAP_NR);
                int timeStartIdx = cursor.getColumnIndex(Laps.TIME_START);
                int timeTotalIdx = cursor.getColumnIndexOrThrow(Laps.TIME_TOTAL_s);
                int distTotalIdx = cursor.getColumnIndexOrThrow(Laps.DISTANCE_TOTAL_m);
                int speedAvgIdx = cursor.getColumnIndexOrThrow(Laps.SPEED_AVERAGE_mps);
                int nameIdx = cursor.getColumnIndex(Laps.NAME);
                int descIdx = cursor.getColumnIndex(Laps.DESCRIPTION);
                int avgVoIdx = cursor.getColumnIndex(Laps.AVG_VERTICAL_OSCILLATION_cm);
                int avgGctIdx = cursor.getColumnIndex(Laps.AVG_GROUND_CONTACT_TIME_ms);
                int avgGctbIdx = cursor.getColumnIndex(Laps.AVG_GROUND_CONTACT_BALANCE_pct);
                int avgStepIdx = cursor.getColumnIndex(Laps.AVG_STEP_LENGTH_m);
                int avgVrIdx = cursor.getColumnIndex(Laps.AVG_VERTICAL_RATIO_pct);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idIdx);
                    long wId = cursor.getLong(workoutIdIdx);
                    long lapNr = cursor.getLong(lapNrIdx);
                    String timeStart = timeStartIdx != -1 && !cursor.isNull(timeStartIdx) ? cursor.getString(timeStartIdx) : null;
                    int timeTotal = cursor.getInt(timeTotalIdx);
                    double distTotal = cursor.getDouble(distTotalIdx);
                    double speedAvg = cursor.getDouble(speedAvgIdx);
                    String name = nameIdx != -1 && !cursor.isNull(nameIdx) ? cursor.getString(nameIdx) : null;
                    String desc = descIdx != -1 && !cursor.isNull(descIdx) ? cursor.getString(descIdx) : null;

                    laps.add(new com.atrainingtracker.trainingtracker.domain.laps.LapData(
                            id, wId, lapNr, timeStart, timeTotal, distTotal, speedAvg, name, desc,
                            getNullableDouble(cursor, avgVoIdx),
                            getNullableDouble(cursor, avgGctIdx),
                            getNullableDouble(cursor, avgGctbIdx),
                            getNullableDouble(cursor, avgStepIdx),
                            getNullableDouble(cursor, avgVrIdx)
                    ));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying laps for workoutId=" + workoutId, e);
        }
        return laps;
    }

    /**
     * Retrieves laps for multiple workouts in chunked vectorized queries, eliminating N+1 operations.
     *
     * <p>Functional Description: Queries {@link Laps#TABLE} in chunks of up to 500 workouts.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002} and {@code ATT-896}, phantom laps with
     * {@code TIME_TOTAL_s <= 0 AND DISTANCE_TOTAL_m <= 0} are strictly excluded.
     *
     * @param workoutIds The collection of workout IDs.
     * @return Map of workoutId to list of LapData objects.
     */
    @NonNull
    public java.util.Map<Long, java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData>> getLapsForWorkouts(@NonNull java.util.List<Long> workoutIds) {
        java.util.Map<Long, java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData>> result = new java.util.HashMap<>();
        if (workoutIds.isEmpty()) {
            return result;
        }

        SQLiteDatabase db = getDatabase();
        final int chunkSize = 500;
        for (int i = 0; i < workoutIds.size(); i += chunkSize) {
            java.util.List<Long> chunk = workoutIds.subList(i, Math.min(i + chunkSize, workoutIds.size()));
            StringBuilder sb = new StringBuilder();
            String[] args = new String[chunk.size()];
            for (int k = 0; k < chunk.size(); k++) {
                if (k > 0) sb.append(",");
                sb.append("?");
                args[k] = String.valueOf(chunk.get(k));
            }

            try (Cursor cursor = db.query(
                    Laps.TABLE,
                    null,
                    Laps.WORKOUT_ID + " IN (" + sb.toString() + ") AND (" + Laps.TIME_TOTAL_s + " > 0 OR " + Laps.DISTANCE_TOTAL_m + " > 0)",
                    args,
                    null,
                    null,
                    Laps.WORKOUT_ID + " ASC, " + Laps.LAP_NR + " ASC, " + Laps.C_ID + " ASC"
            )) {
                if (cursor != null) {
                    int idIdx = cursor.getColumnIndexOrThrow(Laps.C_ID);
                    int workoutIdIdx = cursor.getColumnIndexOrThrow(Laps.WORKOUT_ID);
                    int lapNrIdx = cursor.getColumnIndexOrThrow(Laps.LAP_NR);
                    int timeStartIdx = cursor.getColumnIndex(Laps.TIME_START);
                    int timeTotalIdx = cursor.getColumnIndexOrThrow(Laps.TIME_TOTAL_s);
                    int distTotalIdx = cursor.getColumnIndexOrThrow(Laps.DISTANCE_TOTAL_m);
                    int speedAvgIdx = cursor.getColumnIndexOrThrow(Laps.SPEED_AVERAGE_mps);
                    int nameIdx = cursor.getColumnIndex(Laps.NAME);
                    int descIdx = cursor.getColumnIndex(Laps.DESCRIPTION);
                    int avgVoIdx = cursor.getColumnIndex(Laps.AVG_VERTICAL_OSCILLATION_cm);
                    int avgGctIdx = cursor.getColumnIndex(Laps.AVG_GROUND_CONTACT_TIME_ms);
                    int avgGctbIdx = cursor.getColumnIndex(Laps.AVG_GROUND_CONTACT_BALANCE_pct);
                    int avgStepIdx = cursor.getColumnIndex(Laps.AVG_STEP_LENGTH_m);
                    int avgVrIdx = cursor.getColumnIndex(Laps.AVG_VERTICAL_RATIO_pct);

                    while (cursor.moveToNext()) {
                        long id = cursor.getLong(idIdx);
                        long wId = cursor.getLong(workoutIdIdx);
                        long lapNr = cursor.getLong(lapNrIdx);
                        String timeStart = timeStartIdx != -1 && !cursor.isNull(timeStartIdx) ? cursor.getString(timeStartIdx) : null;
                        int timeTotal = cursor.getInt(timeTotalIdx);
                        double distTotal = cursor.getDouble(distTotalIdx);
                        double speedAvg = cursor.getDouble(speedAvgIdx);
                        String name = nameIdx != -1 && !cursor.isNull(nameIdx) ? cursor.getString(nameIdx) : null;
                        String desc = descIdx != -1 && !cursor.isNull(descIdx) ? cursor.getString(descIdx) : null;

                        java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData> list = result.get(wId);
                        if (list == null) {
                            list = new java.util.ArrayList<>();
                            result.put(wId, list);
                        }
                        list.add(new com.atrainingtracker.trainingtracker.domain.laps.LapData(
                                id, wId, lapNr, timeStart, timeTotal, distTotal, speedAvg, name, desc,
                                getNullableDouble(cursor, avgVoIdx),
                                getNullableDouble(cursor, avgGctIdx),
                                getNullableDouble(cursor, avgGctbIdx),
                                getNullableDouble(cursor, avgStepIdx),
                                getNullableDouble(cursor, avgVrIdx)
                        ));
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error batch querying laps for workouts", e);
            }
        }
        return result;
    }

    /**
     * Updates custom name and description for an existing lap.
     *
     * @param workoutId The workout ID.
     * @param lapNr The lap number.
     * @param name The custom name or null.
     * @param description The custom description or null.
     * @return true if updated successfully, false otherwise.
     */
    public boolean updateLapDetails(long workoutId, long lapNr, @Nullable String name, @Nullable String description) {
        SQLiteDatabase db = getDatabase();
        ContentValues cv = new ContentValues();
        cv.put(Laps.NAME, name);
        cv.put(Laps.DESCRIPTION, description);
        try {
            int updated = db.update(Laps.TABLE, cv, Laps.WORKOUT_ID + " = ? AND " + Laps.LAP_NR + " = ?",
                    new String[]{String.valueOf(workoutId), String.valueOf(lapNr)});
            return updated > 0;
        } catch (Exception e) {
            Log.e(TAG, "Error updating lap details: workoutId=" + workoutId + ", lapNr=" + lapNr, e);
            return false;
        }
    }

    /**
     * Replaces existing laps for a cropped workout with the recalculated laps.
     * Preserves name and description notes, updates sequential contiguous lapNr (1..K),
     * and strictly removes phantom / zero-duration laps.
     *
     * @param workoutId The ID of the workout.
     * @param recalculatedLaps The list of updated LapData objects.
     */
    public void replaceCroppedLaps(long workoutId, @NonNull java.util.List<com.atrainingtracker.trainingtracker.domain.laps.LapData> recalculatedLaps) {
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            db.delete(Laps.TABLE, Laps.WORKOUT_ID + " = ?", new String[]{String.valueOf(workoutId)});
            long newLapNr = 1;
            for (com.atrainingtracker.trainingtracker.domain.laps.LapData lap : recalculatedLaps) {
                // Reject zero-duration/zero-distance phantom laps (REQ-TRK-002 / ATT-896)
                if (lap.getTimeTotalS() <= 0 && lap.getDistanceTotalM() <= 0.0) {
                    continue;
                }
                double avgSpeed = lap.getSpeedAverageMps();
                double safeAverageSpeed = (Double.isNaN(avgSpeed) || Double.isInfinite(avgSpeed))
                        ? ((lap.getTimeTotalS() > 0) ? (lap.getDistanceTotalM() / lap.getTimeTotalS()) : 0.0)
                        : avgSpeed;

                ContentValues values = new ContentValues();
                values.put(Laps.WORKOUT_ID, workoutId);
                values.put(Laps.LAP_NR, newLapNr++);
                if (lap.getTimeStart() != null) {
                    values.put(Laps.TIME_START, lap.getTimeStart());
                }
                values.put(Laps.TIME_TOTAL_s, lap.getTimeTotalS());
                values.put(Laps.DISTANCE_TOTAL_m, lap.getDistanceTotalM());
                values.put(Laps.SPEED_AVERAGE_mps, safeAverageSpeed);
                if (lap.getName() != null) {
                    values.put(Laps.NAME, lap.getName());
                }
                if (lap.getDescription() != null) {
                    values.put(Laps.DESCRIPTION, lap.getDescription());
                }
                putRunningDynamics(values, lap.toRunningDynamicsOrNull());
                db.insertOrThrow(Laps.TABLE, null, values);
            }

            // Invariant: Retained workout must never have zero laps (prevents UI crash)
            if (newLapNr == 1) {
                ContentValues fallbackLap = new ContentValues();
                fallbackLap.put(Laps.WORKOUT_ID, workoutId);
                fallbackLap.put(Laps.LAP_NR, 1);
                fallbackLap.put(Laps.TIME_TOTAL_s, 1);
                fallbackLap.put(Laps.DISTANCE_TOTAL_m, 0.0);
                fallbackLap.put(Laps.SPEED_AVERAGE_mps, 0.0);
                db.insertOrThrow(Laps.TABLE, null, fallbackLap);
            }

            db.setTransactionSuccessful();
        } catch (SQLiteFullException e) {
            Log.e(TAG, "Disk full during replaceCroppedLaps, rolling back cleanly: " + e.getMessage(), e);
            throw e;
        } catch (Exception e) {
            Log.e(TAG, "Transaction aborted during replaceCroppedLaps, rolling back cleanly: " + e.getMessage(), e);
            throw e;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Synchronizes persisted lap distances and average speeds in {@link Laps#TABLE} after
     * post-workout ERTS odometry smoothing updates {@code WorkoutSummaries.db} (REQ-FIL-025.4, ATT-8705).
     *
     * <p>Uses exact per-{@code LAP_NR} smoothed segment distances when available and falls back to
     * proportional scaling across existing laps when sample lap boundaries are absent, preserving
     * {@code TIME_TOTAL_s}, {@code TIME_START}, {@code NAME}, and {@code DESCRIPTION}.
     *
     * @param workoutId The workout ID whose laps should be synchronized.
     * @param smoothedLapDistancesM Map of 1-based lap number to smoothed distance in meters.
     * @param totalSmoothedDistanceM Total smoothed workout distance in meters.
     */
    public void syncLapDistancesAndSpeeds(
            long workoutId,
            @NonNull java.util.Map<Long, Double> smoothedLapDistancesM,
            double totalSmoothedDistanceM) {
        if (Double.isNaN(totalSmoothedDistanceM) || Double.isInfinite(totalSmoothedDistanceM) || totalSmoothedDistanceM < 0.0) {
            return;
        }

        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            java.util.List<long[]> lapMeta = new java.util.ArrayList<>();
            java.util.List<Double> existingDists = new java.util.ArrayList<>();
            try (Cursor cursor = db.query(
                    Laps.TABLE,
                    new String[]{Laps.C_ID, Laps.LAP_NR, Laps.TIME_TOTAL_s, Laps.DISTANCE_TOTAL_m},
                    Laps.WORKOUT_ID + " = ?",
                    new String[]{String.valueOf(workoutId)},
                    null,
                    null,
                    Laps.LAP_NR + " ASC, " + Laps.C_ID + " ASC")) {
                if (cursor != null) {
                    int idIdx = cursor.getColumnIndexOrThrow(Laps.C_ID);
                    int lapNrIdx = cursor.getColumnIndexOrThrow(Laps.LAP_NR);
                    int timeIdx = cursor.getColumnIndexOrThrow(Laps.TIME_TOTAL_s);
                    int distIdx = cursor.getColumnIndexOrThrow(Laps.DISTANCE_TOTAL_m);
                    while (cursor.moveToNext()) {
                        long rowId = cursor.getLong(idIdx);
                        long lapNr = cursor.getLong(lapNrIdx);
                        int timeTotalS = cursor.getInt(timeIdx);
                        double existingDist = cursor.isNull(distIdx) ? 0.0 : cursor.getDouble(distIdx);
                        lapMeta.add(new long[]{rowId, lapNr, timeTotalS});
                        existingDists.add(existingDist);
                    }
                }
            }

            if (lapMeta.isEmpty()) {
                db.setTransactionSuccessful();
                return;
            }

            double matchedDistanceSum = 0.0;
            double unmatchedExistingSum = 0.0;
            int unmatchedCount = 0;
            for (int i = 0; i < lapMeta.size(); i++) {
                long lapNr = lapMeta.get(i)[1];
                Double segDist = smoothedLapDistancesM.get(lapNr);
                if (segDist != null && !Double.isNaN(segDist) && !Double.isInfinite(segDist) && segDist >= 0.0) {
                    matchedDistanceSum += segDist;
                } else {
                    unmatchedExistingSum += Math.max(0.0, existingDists.get(i));
                    unmatchedCount++;
                }
            }

            double remainingTotalDist = Math.max(0.0, totalSmoothedDistanceM - matchedDistanceSum);
            for (int i = 0; i < lapMeta.size(); i++) {
                long rowId = lapMeta.get(i)[0];
                long lapNr = lapMeta.get(i)[1];
                int timeTotalS = (int) lapMeta.get(i)[2];

                Double segDist = smoothedLapDistancesM.get(lapNr);
                double newDist;
                if (segDist != null && !Double.isNaN(segDist) && !Double.isInfinite(segDist) && segDist >= 0.0) {
                    newDist = segDist;
                } else if (unmatchedExistingSum > 0.0) {
                    newDist = Math.max(0.0, existingDists.get(i)) * (remainingTotalDist / unmatchedExistingSum);
                } else {
                    newDist = (unmatchedCount > 0) ? (remainingTotalDist / unmatchedCount) : 0.0;
                }

                double safeDist = (Double.isNaN(newDist) || Double.isInfinite(newDist) || newDist < 0.0) ? 0.0 : newDist;
                double newAvgSpeed = (timeTotalS > 0) ? (safeDist / timeTotalS) : 0.0;
                if (Double.isNaN(newAvgSpeed) || Double.isInfinite(newAvgSpeed)) {
                    newAvgSpeed = 0.0;
                }

                ContentValues cv = new ContentValues();
                cv.put(Laps.DISTANCE_TOTAL_m, safeDist);
                cv.put(Laps.SPEED_AVERAGE_mps, newAvgSpeed);
                db.update(Laps.TABLE, cv, Laps.C_ID + " = ?", new String[]{String.valueOf(rowId)});
            }

            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e(TAG, "Error synchronizing lap distances/speeds for workoutId=" + workoutId, e);
            throw e;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Synchronizes persisted per-lap Running Dynamics averages in {@link Laps#TABLE} (`REQ-FIL-075.3`).
     * Applies {@code singleLapFallback} strictly when {@code lapCount == 1}; writes all 5 nullable RD
     * columns via {@link #putFiniteDoubleOrNull} on matched laps; leaves unmatched/non-RD untouched.
     */
    public void syncLapRunningDynamics(
            long workoutId, @NonNull java.util.Map<Long, LapRunningDynamics> lapRdByNr,
            @Nullable LapRunningDynamics singleLapFallback) {
        syncLapRunningDynamics(workoutId, lapRdByNr, singleLapFallback, java.util.Collections.emptySet());
    }

    public void syncLapRunningDynamics(
            long workoutId, @NonNull java.util.Map<Long, LapRunningDynamics> lapRdByNr,
            @Nullable LapRunningDynamics singleLapFallback, @NonNull java.util.Set<Long> clearedLapNrs) {
        boolean hasFallback = singleLapFallback != null && singleLapFallback.hasAnyValue();
        boolean hasClears = !clearedLapNrs.isEmpty();
        if (workoutId <= 0L || (lapRdByNr.isEmpty() && !hasFallback && !hasClears)) return;
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            java.util.List<long[]> lapRows = new java.util.ArrayList<>();
            try (Cursor cursor = db.query(Laps.TABLE, new String[]{Laps.C_ID, Laps.LAP_NR},
                    Laps.WORKOUT_ID + " = ?", new String[]{String.valueOf(workoutId)},
                    null, null, Laps.LAP_NR + " ASC, " + Laps.C_ID + " ASC")) {
                if (cursor != null) {
                    int idIdx = cursor.getColumnIndexOrThrow(Laps.C_ID);
                    int lapNrIdx = cursor.getColumnIndexOrThrow(Laps.LAP_NR);
                    while (cursor.moveToNext()) lapRows.add(new long[]{cursor.getLong(idIdx), cursor.getLong(lapNrIdx)});
                }
            }
            boolean allowSingleFallback = lapRows.size() == 1 && hasFallback;
            boolean clearSingleFallback = lapRows.size() == 1 && !hasFallback && hasClears;
            for (long[] row : lapRows) {
                LapRunningDynamics rd = lapRdByNr.get(row[1]);
                if (rd == null && allowSingleFallback) rd = singleLapFallback;
                boolean shouldClear = rd == null && (clearedLapNrs.contains(row[1]) || clearSingleFallback);
                if ((rd == null || !rd.hasAnyValue()) && !shouldClear) continue;
                ContentValues cv = new ContentValues();
                putFiniteDoubleOrNull(cv, Laps.AVG_VERTICAL_OSCILLATION_cm, rd != null ? rd.getAvgVerticalOscillationCm() : null);
                putFiniteDoubleOrNull(cv, Laps.AVG_GROUND_CONTACT_TIME_ms, rd != null ? rd.getAvgGroundContactTimeMs() : null);
                putFiniteDoubleOrNull(cv, Laps.AVG_GROUND_CONTACT_BALANCE_pct, rd != null ? rd.getAvgGroundContactBalancePct() : null);
                putFiniteDoubleOrNull(cv, Laps.AVG_STEP_LENGTH_m, rd != null ? rd.getAvgStepLengthM() : null);
                putFiniteDoubleOrNull(cv, Laps.AVG_VERTICAL_RATIO_pct, rd != null ? rd.getAvgVerticalRatioPct() : null);
                db.update(Laps.TABLE, cv, Laps.C_ID + " = ?", new String[]{String.valueOf(row[0])});
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e(TAG, "Error synchronizing lap Running Dynamics for workoutId=" + workoutId, e);
            throw e;
        } finally {
            db.endTransaction();
        }
    }


    // the columns of the table
    public static final class Laps {
        public static final String TABLE = "Laps";

        public static final String C_ID = BaseColumns._ID;
        public static final String WORKOUT_ID = "workoutID";
        public static final String LAP_NR = "lapNr";
        public static final String TIME_START = "timeStart";
        public static final String TIME_TOTAL_s = "timeTotal_s";
        public static final String DISTANCE_TOTAL_m = "distanceTotal_m";
        public static final String SPEED_AVERAGE_mps = "speedAverage_mps";
        public static final String NAME = "name";
        public static final String DESCRIPTION = "description";
        public static final String AVG_VERTICAL_OSCILLATION_cm = "avgVerticalOscillation_cm";
        public static final String AVG_GROUND_CONTACT_TIME_ms = "avgGroundContactTime_ms";
        public static final String AVG_GROUND_CONTACT_BALANCE_pct = "avgGroundContactBalance_pct";
        public static final String AVG_STEP_LENGTH_m = "avgStepLength_m";
        public static final String AVG_VERTICAL_RATIO_pct = "avgVerticalRatio_pct";
    }

    public static class LapsDbHelper extends SQLiteOpenHelper {
        public static final String DB_NAME = "Laps.db";
        public static final int DB_VERSION = 4; // Bumped to 4 for Running Dynamics lap average columns (REQ-EXP-054.3, ATT-8191)
        protected static final String CREATE_TABLE = "create table " + Laps.TABLE + " ("
                + Laps.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + Laps.WORKOUT_ID + " int,"
                + Laps.LAP_NR + " int,"
                + Laps.TIME_START + " DATETIME DEFAULT CURRENT_TIMESTAMP,"
                + Laps.TIME_TOTAL_s + " int,"
                + Laps.DISTANCE_TOTAL_m + " real,"
                + Laps.SPEED_AVERAGE_mps + " real,"
                + Laps.NAME + " TEXT,"
                + Laps.DESCRIPTION + " TEXT,"
                + Laps.AVG_VERTICAL_OSCILLATION_cm + " real,"
                + Laps.AVG_GROUND_CONTACT_TIME_ms + " real,"
                + Laps.AVG_GROUND_CONTACT_BALANCE_pct + " real,"
                + Laps.AVG_STEP_LENGTH_m + " real,"
                + Laps.AVG_VERTICAL_RATIO_pct + " real)";
        public static final String CREATE_INDEX_WORKOUT_ID = "CREATE INDEX IF NOT EXISTS idx_laps_workout_id ON "
                + Laps.TABLE + " (" + Laps.WORKOUT_ID + ");";
        private static final String TAG = "LapsDbHelper";
        private static final boolean DEBUG = false;

        // Constructor
        public LapsDbHelper(Context context) {
            super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onConfigure(@NonNull SQLiteDatabase db) {
            super.onConfigure(db);
            SqliteConnectionConfig.configureConnection(db);
        }

        // Called only once, first time the DB is created
        @Override
        public void onCreate(@NonNull SQLiteDatabase db) {

            db.execSQL(CREATE_TABLE);
            db.execSQL(CREATE_INDEX_WORKOUT_ID);

            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_TABLE);
        }

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) {
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.NAME, "TEXT", null);
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.DESCRIPTION, "TEXT", null);
            }

            if (oldVersion < 3) {
                db.execSQL(CREATE_INDEX_WORKOUT_ID);
            }

            if (oldVersion < 4) {
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.AVG_VERTICAL_OSCILLATION_cm, "real", null);
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.AVG_GROUND_CONTACT_TIME_ms, "real", null);
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.AVG_GROUND_CONTACT_BALANCE_pct, "real", null);
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.AVG_STEP_LENGTH_m, "real", null);
                SqliteSchemaUtils.addColumnIfNotExists(db, Laps.TABLE, Laps.AVG_VERTICAL_RATIO_pct, "real", null);
            }

            if (DEBUG) Log.d(TAG, "onUpgraded from " + oldVersion + " to " + newVersion);
        }

        @Override
        public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            SqliteConnectionConfig.throwUnsupportedDowngrade(DB_NAME, oldVersion, newVersion);
        }
    }

}
