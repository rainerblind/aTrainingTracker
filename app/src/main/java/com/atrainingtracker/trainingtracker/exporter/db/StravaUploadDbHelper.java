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

package com.atrainingtracker.trainingtracker.exporter.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import com.atrainingtracker.database.TrackingSQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries;

public class StravaUploadDbHelper extends TrackingSQLiteOpenHelper {
    // The different tables
    public static final String TABLE = "StravaUploads";
    // columns
    public static final String C_ID = BaseColumns._ID;
    public static final String UPLOAD_ID = "UploadId";
    public static final String ACTIVITY_ID = "ActivityId";
    public static final String STATUS = "Status";
    public static final String STRAVA_ACTIVITY_DATA = "StravaActivity";
    public static final String DB_NAME = "StravaUpload.db";
    public static final int DB_VERSION = 6;
    private static final String TAG = "StravaUploadDbHelper";
    private static final boolean DEBUG = false;
    private static final String CREATE_TABLE = "create table " + TABLE + " ("
            + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
            + WorkoutSummaries.FILE_BASE_NAME + " text,"    // forms as a key
            + UPLOAD_ID + " text,"
            + ACTIVITY_ID + " text,"
            + STATUS + " text,"
            + STRAVA_ACTIVITY_DATA + " text)";

    private static volatile StravaUploadDbHelper sInstance;

    @NonNull
    public static StravaUploadDbHelper getInstance(@NonNull Context context) {
        if (sInstance == null) {
            synchronized (StravaUploadDbHelper.class) {
                if (sInstance == null) {
                    sInstance = new StravaUploadDbHelper(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    @androidx.annotation.VisibleForTesting
    public static void resetForTesting() {
        resetForTesting(null);
    }

    @androidx.annotation.VisibleForTesting
    public static void resetForTesting(StravaUploadDbHelper newInstance) {
        synchronized (StravaUploadDbHelper.class) {
            if (sInstance != null && !java.util.Objects.equals(sInstance, newInstance)) {
                try {
                    sInstance.close();
                } catch (Exception ignored) {
                }
            }
            sInstance = newInstance;
        }
    }

    // Constructor
    public StravaUploadDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(@NonNull SQLiteDatabase db) {
        db.execSQL(CREATE_TABLE);

        if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_TABLE);

    }

    @Override
    public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 4) {
            // Migrating from 3 to 4 added the original 'Feedback' column (now renamed)
            // But since we are at 6 now, we skip directly to the latest schema logic.
            db.execSQL("drop table if exists " + TABLE);
            onCreate(db);
        } else if (oldVersion == 4) {
            // Version 4 had 'Feedback', Version 5 uses 'StravaActivity'
            // We safely migrate the data by renaming the column
            try {
                db.beginTransaction();
                // 1. Rename existing column from Feedback to StravaActivity
                db.execSQL("ALTER TABLE " + TABLE + " RENAME COLUMN Feedback TO " + STRAVA_ACTIVITY_DATA);
                db.setTransactionSuccessful();
            } catch (SQLException e) {
                Log.e(TAG, "Failed to migrate Feedback column: " + e.getMessage());
                // Fallback: recreate if migration fails
                db.execSQL("drop table if exists " + TABLE);
                onCreate(db);
            } finally {
                db.endTransaction();
            }
        }

        if (oldVersion < 6) {
            // REQ-EXP-013: Deterministic row migration from legacy raw Strava JSON to minimized v:2 JSON
            migrateToMinimizedStravaActivity(db);
        }
    }

    @Override
    public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
        Log.w(TAG, "Downgrading database from version " + oldVersion + " to " + newVersion);
        // Dual-format parser handles both v1 and v2 safely without DDL modifications
    }

    /**
     * Iterates through legacy Strava activity records and minimizes them in-place (REQ-EXP-013).
     * Corrupt or unparseable JSON blobs safely become null, preventing migration failure.
     */
    public void migrateToMinimizedStravaActivity(@NonNull SQLiteDatabase db) {
        String query = "SELECT " + C_ID + ", " + STRAVA_ACTIVITY_DATA + " FROM " + TABLE
                + " WHERE " + STRAVA_ACTIVITY_DATA + " IS NOT NULL"
                + " AND " + STRAVA_ACTIVITY_DATA + " NOT LIKE '%\"v\":2%'";

        try (Cursor cursor = db.rawQuery(query, null)) {
            int idCol = cursor.getColumnIndexOrThrow(C_ID);
            int dataCol = cursor.getColumnIndexOrThrow(STRAVA_ACTIVITY_DATA);
            while (cursor.moveToNext()) {
                long rowId = cursor.getLong(idCol);
                String rawJson = cursor.getString(dataCol);
                String minimized = null;
                try {
                    minimized = com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaActivityParser.minimize(rawJson);
                } catch (Exception e) {
                    Log.w(TAG, "Corrupt legacy JSON on row " + rowId + ", clearing to null", e);
                }

                ContentValues values = new ContentValues();
                values.put(STRAVA_ACTIVITY_DATA, minimized);
                db.update(TABLE, values, C_ID + "=?", new String[]{String.valueOf(rowId)});
            }
        } catch (SQLException e) {
            Log.e(TAG, "Failed to migrate StravaActivity to v2", e);
            throw e;
        }
    }

    public void updateOrInsert(String fileBaseName, ContentValues values) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            int updates = db.update(TABLE,
                    values,
                    WorkoutSummaries.FILE_BASE_NAME + "=?",
                    new String[]{fileBaseName});
            if (updates < 1) {
                db.insert(TABLE, null, values);
                if (DEBUG) Log.d(TAG, "added " + fileBaseName);
            } else {
                if (DEBUG) Log.d(TAG, "updated " + fileBaseName);
            }
            db.setTransactionSuccessful();
        } catch (SQLException e) {
            Log.e(TAG, "Exception in updateOrInsert for " + fileBaseName + ": " + e.getMessage(), e);
        } finally {
            db.endTransaction();
        }
    }

    public void updateStatus(String fileBaseName, String status) {
        if (DEBUG) Log.d(TAG, "updateStatus: " + fileBaseName + " status: " + status);

        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
        values.put(STATUS, status);
        updateOrInsert(fileBaseName, values);
    }

    public void updateUploadId(String fileBaseName, String id) {
        if (DEBUG) Log.d(TAG, "updateStatus: " + fileBaseName + " id: " + id);

        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
        values.put(UPLOAD_ID, id);
        updateOrInsert(fileBaseName, values);
    }

    public void updateActivityId(String fileBaseName, String activity_id) {
        if (DEBUG) Log.d(TAG, "updateStatus: " + fileBaseName + " activity_id: " + activity_id);

        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
        values.put(ACTIVITY_ID, activity_id);
        updateOrInsert(fileBaseName, values);
    }

    public void updateStravaActivityData(String fileBaseName, String activityData) {
        if (DEBUG) Log.d(TAG, "updateStravaActivityData: " + fileBaseName);

        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
        values.put(STRAVA_ACTIVITY_DATA, activityData);
        updateOrInsert(fileBaseName, values);
    }

    public void updateAll(String fileBaseName, String upload_id, String activity_id, String status, String activityData) {
        if (DEBUG)
            Log.d(TAG, "updateAll: " + fileBaseName + " upload_id: " + upload_id + " activity_id: " + activity_id + " status: " + status);

        ContentValues values = new ContentValues();
        values.put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName);
        values.put(UPLOAD_ID, upload_id);
        values.put(ACTIVITY_ID, activity_id);
        values.put(STATUS, status);
        values.put(STRAVA_ACTIVITY_DATA, activityData);
        updateOrInsert(fileBaseName, values);
    }

    @Nullable
    public String getActivityId(String fileBaseName) {
        if (DEBUG) Log.d(TAG, "getActivityId: " + fileBaseName);

        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE, null, WorkoutSummaries.FILE_BASE_NAME + "=?", new String[]{fileBaseName}, null, null, null)) {
            String activityId = null;
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(ACTIVITY_ID);
                if (idx != -1 && !cursor.isNull(idx)) {
                    activityId = cursor.getString(idx);
                }
            } else {
                Log.e(TAG, "in getActivityId: no entry or invalid entry for " + fileBaseName);
            }

            if (DEBUG) Log.d(TAG, "ActivityId: " + activityId);
            return activityId;
        }
    }

    /**
     * Returns a set of all non-null, non-empty Strava ActivityIds stored in StravaUploads (REQ-MIG-050.1).
     * Used for zero-I/O in-memory deduplication during bulk import operations.
     */
    @NonNull
    public java.util.Set<String> getAllActivityIds() {
        java.util.Set<String> activityIds = new java.util.HashSet<>();
        try (Cursor cursor = getReadableDatabase().query(
                TABLE,
                new String[]{ACTIVITY_ID},
                ACTIVITY_ID + " IS NOT NULL",
                null,
                null, null, null)) {
            int colIdx = cursor.getColumnIndexOrThrow(ACTIVITY_ID);
            while (cursor.moveToNext()) {
                String id = cursor.getString(colIdx);
                if (id != null && !id.trim().isEmpty()) {
                    activityIds.add(id.trim());
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching all ActivityIds: " + e.getMessage(), e);
        }
        return activityIds;
    }


    @Nullable
    public String getStravaActivityData(String fileBaseName) {
        if (DEBUG) Log.d(TAG, "getStravaActivityData: " + fileBaseName);

        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(TABLE, null, WorkoutSummaries.FILE_BASE_NAME + "=?", new String[]{fileBaseName}, null, null, null)) {
            String activityData = null;
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(STRAVA_ACTIVITY_DATA);
                if (idx != -1 && !cursor.isNull(idx)) {
                    activityData = cursor.getString(idx);
                }
            }

            return activityData;
        }
    }

    /**
     * Fetches Strava activity JSON data for a batch of workout filenames (ATT-359).
     * Reduces O(N) queries to O(1) using parameterized SQL queries (REQ-EXP-021, ATT-4012).
     */
    public java.util.Map<String, String> getStravaActivityDataForWorkouts(java.util.Collection<String> fileNames) {
        java.util.Map<String, String> results = new java.util.HashMap<>();
        if (fileNames == null || fileNames.isEmpty()) return results;

        java.util.List<String> validNames = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String name : fileNames) {
            if (name != null && !name.isEmpty() && seen.add(name)) {
                validNames.add(name);
            }
        }
        if (validNames.isEmpty()) return results;

        SQLiteDatabase db = getReadableDatabase();
        final int chunkSize = 500;
        for (int i = 0; i < validNames.size(); i += chunkSize) {
            java.util.List<String> chunk = validNames.subList(i, Math.min(i + chunkSize, validNames.size()));
            StringBuilder placeholders = new StringBuilder();
            String[] args = new String[chunk.size()];
            for (int k = 0; k < chunk.size(); k++) {
                if (k > 0) placeholders.append(",");
                placeholders.append("?");
                args[k] = chunk.get(k);
            }

            String selection = WorkoutSummaries.FILE_BASE_NAME + " IN (" + placeholders + ")";
            try (Cursor cursor = db.query(TABLE, new String[]{WorkoutSummaries.FILE_BASE_NAME, STRAVA_ACTIVITY_DATA}, selection, args, null, null, null)) {
                int nameIdx = cursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME);
                int dataIdx = cursor.getColumnIndexOrThrow(STRAVA_ACTIVITY_DATA);

                while (cursor.moveToNext()) {
                    if (!cursor.isNull(dataIdx)) {
                        results.put(cursor.getString(nameIdx), cursor.getString(dataIdx));
                    }
                }
            }
        }
        return results;
    }

    public int deleteWorkout(String fileBaseName) {
        if (DEBUG) Log.d(TAG, "deleteWorkout: " + fileBaseName);
        SQLiteDatabase db = getWritableDatabase();
        return db.delete(TABLE, WorkoutSummaries.FILE_BASE_NAME + "=?", new String[]{fileBaseName});
    }

    /**
     * Purges all Strava upload records, activity JSON, and Strava activity IDs.
     * Invoked during deauthorization or token revocation (REQ-EXT-009).
     */
    public int clearAllStravaData() {
        if (DEBUG) Log.d(TAG, "clearAllStravaData");
        SQLiteDatabase db = getWritableDatabase();
        return db.delete(TABLE, null, null);
    }

    /**
     * Executes a full WAL checkpoint to ensure all unlinked and deleted data pages are cleared (REQ-EXP-013).
     */
    public void checkpointWal() {
        try (Cursor c = getWritableDatabase().rawQuery("PRAGMA wal_checkpoint(FULL)", null)) {
            if (c.moveToFirst()) {
                if (DEBUG) Log.d(TAG, "WAL checkpoint completed: busy=" + c.getInt(0) + " log=" + c.getInt(1) + " checkpointed=" + c.getInt(2));
            }
        } catch (Exception e) {
            Log.w(TAG, "WAL checkpoint failed", e);
        }
    }
}
