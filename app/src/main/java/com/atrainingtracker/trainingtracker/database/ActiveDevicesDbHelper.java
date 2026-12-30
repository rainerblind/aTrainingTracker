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
import com.atrainingtracker.database.SqliteConnectionConfig;
import com.atrainingtracker.database.TrackingSQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.LinkedList;
import java.util.List;

// DB Helper to store which ANT Devices were active at a certain workout
public class ActiveDevicesDbHelper extends TrackingSQLiteOpenHelper {
    public static final String DB_NAME = "ActiveDevices.db";
    public static final int DB_VERSION = 2; // Bumped to 2 for non-destructive dedup + UNIQUE(workoutID, deviceDbId) index (REQ-STB-049.4)
    private static final String TAG = "ActiveDevicesDbHelper";
    private static final boolean DEBUG = false;

    private static volatile ActiveDevicesDbHelper sInstance;

    @NonNull
    public static ActiveDevicesDbHelper getInstance(@NonNull Context context) {
        if (sInstance == null) {
            synchronized (ActiveDevicesDbHelper.class) {
                if (sInstance == null) {
                    sInstance = new ActiveDevicesDbHelper(SqliteConnectionConfig.normalizeApplicationContext(context));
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
    public static void resetForTesting(ActiveDevicesDbHelper newInstance) {
        synchronized (ActiveDevicesDbHelper.class) {
            if (sInstance != null && (newInstance == null || !sInstance.equals(newInstance))) {
                try {
                    sInstance.close();
                } catch (Exception ignored) {
                }
            }
            sInstance = newInstance;
        }
    }

    // Constructor
    public ActiveDevicesDbHelper(Context context) {
        super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);
    }

    // Called only once, first time the DB is created
    @Override
    public void onCreate(@NonNull SQLiteDatabase db) {

        db.execSQL(ActiveDevices.CREATE_TABLE);
        db.execSQL(ActiveDevices.CREATE_UNIQUE_INDEX_WORKOUT_DEVICE);

        if (DEBUG) Log.d(TAG, "onCreated sql: " + ActiveDevices.CREATE_TABLE);
    }

    //Called whenever newVersion != oldVersion
    @Override
    public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL(ActiveDevices.CREATE_TABLE);
            db.execSQL("DELETE FROM " + ActiveDevices.TABLE + " WHERE " + ActiveDevices.C_ID + " NOT IN ("
                    + "SELECT MIN(" + ActiveDevices.C_ID + ") FROM " + ActiveDevices.TABLE
                    + " GROUP BY " + ActiveDevices.WORKOUT_ID + ", " + ActiveDevices.DEVICE_DB_ID + ")");
            db.execSQL(ActiveDevices.CREATE_UNIQUE_INDEX_WORKOUT_DEVICE);
        }

        if (DEBUG) Log.d(TAG, "onUpgraded from " + oldVersion + " to " + newVersion);
    }

    @NonNull
    public List<Long> getDatabaseIdsOfActiveDevices(long workoutId) {
        if (DEBUG) Log.d(TAG, "getDatabaseIdsOfActiveDevices workoutId=" + workoutId);

        List<Long> result = new LinkedList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor cursor = db.query(ActiveDevices.TABLE,
                null,
                ActiveDevices.WORKOUT_ID + "=?",
                new String[]{workoutId + ""},
                null,
                null,
                null)) {

            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(ActiveDevices.DEVICE_DB_ID);
                if (index >= 0) {
                    do {
                        if (DEBUG)
                            Log.d(TAG, "adding " + cursor.getInt(index));
                        result.add(cursor.getLong(index));
                    } while (cursor.moveToNext());
                }
            }
        }

        return result;
    }

    /**
     * Incrementally persists an active device ID for the given workout ID if not already present.
     * Thread-safe and idempotent to support continuous tracking updates during active workouts.
     */
    public synchronized void addActiveDevice(long workoutId, long deviceDbId) {
        if (workoutId <= 0 || deviceDbId < 0) {
            return;
        }
        SQLiteDatabase db = getWritableDatabase();
        boolean exists;
        try (Cursor cursor = db.query(ActiveDevices.TABLE,
                new String[]{ActiveDevices.C_ID},
                ActiveDevices.WORKOUT_ID + "=? AND " + ActiveDevices.DEVICE_DB_ID + "=?",
                new String[]{String.valueOf(workoutId), String.valueOf(deviceDbId)},
                null,
                null,
                null)) {
            exists = (cursor != null && cursor.moveToFirst());
        }
        if (!exists) {
            ContentValues values = new ContentValues();
            values.put(ActiveDevices.WORKOUT_ID, workoutId);
            values.put(ActiveDevices.DEVICE_DB_ID, deviceDbId);
            db.insertWithOnConflict(ActiveDevices.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE);
            if (DEBUG) Log.d(TAG, "addActiveDevice: inserted workoutId=" + workoutId + ", deviceDbId=" + deviceDbId);
        }
    }

    /**
     * Deletes all persisted active-device rows associated with the given workout ID (REQ-DAT-049.1).
     *
     * @param workoutId The workout ID whose active-device rows should be purged.
     * @return The number of deleted rows.
     */
    public synchronized int deleteWorkout(long workoutId) {
        if (workoutId <= 0) {
            return 0;
        }
        SQLiteDatabase db = getWritableDatabase();
        if (db == null || !db.isOpen()) {
            return 0;
        }
        return db.delete(ActiveDevices.TABLE, ActiveDevices.WORKOUT_ID + "=?", new String[]{String.valueOf(workoutId)});
    }


    public static final class ActiveDevices {
        public static final String TABLE = "ActiveDevices";

        public static final String C_ID = BaseColumns._ID;
        public static final String WORKOUT_ID = "workoutID";
        public static final String DEVICE_DB_ID = "deviceDbId";

        public static final String INDEX_WORKOUT_DEVICE_UNIQUE = "idx_active_devices_workout_device";

        private static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + WORKOUT_ID + " int,"
                + DEVICE_DB_ID + " int)";

        private static final String CREATE_UNIQUE_INDEX_WORKOUT_DEVICE =
                "CREATE UNIQUE INDEX IF NOT EXISTS " + INDEX_WORKOUT_DEVICE_UNIQUE
                        + " ON " + TABLE + " (" + WORKOUT_ID + ", " + DEVICE_DB_ID + ")";

    }

}
