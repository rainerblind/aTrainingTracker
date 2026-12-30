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
import com.atrainingtracker.database.SqliteSchemaUtils;
import com.atrainingtracker.database.SqliteConnectionConfig;
import com.atrainingtracker.database.TrackingSQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.trainingtracker.database.EquipmentMutationNotifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

// import com.google.common.collect.Sets;

public class EquipmentDbHelper extends TrackingSQLiteOpenHelper {
    // 1 -> mtb, 2 -> cross, 3 -> road, 4 -> time trial
    public static final int MTB = 1;
    public static final int CROSS = 2;
    public static final int ROAD = 3;
    public static final int TT = 4;
    // The different tables
    public static final String EQUIPMENT = "Equipment";
    public static final String LINKS = "Links";
    // columns
    public static final String C_ID = BaseColumns._ID;
    public static final String EQUIPMENT_ID = "EquipmentId";
    public static final String NAME = "Name";
    public static final String SPORT_TYPE = "SportType";
    public static final String STRAVA_NAME = "StravaName";
    public static final String STRAVA_ID = "StravaId";
    public static final String FRAME_TYPE = "FrameType";
    public static final String ANT_DEVICE_ID = "ANTDeviceId";
    public static final String RETIRED = "Retired";
    public static final String WHEEL_POSITION = "wheel_position";
    public static final String TABLE_WHEEL_CIRCUMFERENCE_HISTORY = "WheelCircumferenceHistory";
    public static final String C_HISTORY_EQUIPMENT_ID = "equipment_id";
    public static final String C_HISTORY_TIMESTAMP = "timestamp";
    public static final String C_HISTORY_WHEEL_POSITION = "wheel_position";
    public static final String C_HISTORY_CIRCUMFERENCE_MM = "circumference_mm";
    public static final String C_HISTORY_SOURCE = "source";
    public static final String DB_NAME = "Equipment.db";
    public static final int DB_VERSION = 7;
    public static final String INDEX_LINKS_EQUIPMENT_DEVICE = "idx_links_equipment_device";
    public static final String INDEX_EQUIPMENT_STRAVA_ID_UNIQUE = "idx_equipment_strava_id_unique";
    private static final String CREATE_INDEX_LINKS_UNIQUE =
            "CREATE UNIQUE INDEX IF NOT EXISTS " + INDEX_LINKS_EQUIPMENT_DEVICE
                    + " ON " + LINKS + " (" + EQUIPMENT_ID + ", " + ANT_DEVICE_ID + ")";
    private static final String CREATE_INDEX_STRAVA_ID_UNIQUE =
            "CREATE UNIQUE INDEX IF NOT EXISTS " + INDEX_EQUIPMENT_STRAVA_ID_UNIQUE
                    + " ON " + EQUIPMENT + " (" + STRAVA_ID + ") WHERE "
                    + STRAVA_ID + " IS NOT NULL AND TRIM(" + STRAVA_ID + ") != ''";
    private static final String TAG = "EquipmentDbHelper";
    private static final boolean DEBUG = com.atrainingtracker.BuildConfig.DEBUG;
    private static final String CREATE_EQUIPMENT_TABLE = "create table if not exists " + EQUIPMENT + " ("
            + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
            + NAME + " text,"
            + SPORT_TYPE + " text,"
            + FRAME_TYPE + " int,"
            + STRAVA_NAME + " text,"
            + STRAVA_ID + " text,"
            + RETIRED + " int default 0)";
    private static final String CREATE_LINKS_TABLE = "create table if not exists " + LINKS + " ("
            // + C_ID          + " INTEGER PRIMARY KEY AUTOINCREMENT, "
            + EQUIPMENT_ID + " int,"
            + ANT_DEVICE_ID + " int,"
            + WHEEL_POSITION + " text default 'UNSPECIFIED')";
    private static final String CREATE_WHEEL_CIRCUMFERENCE_HISTORY_TABLE = "create table if not exists " + TABLE_WHEEL_CIRCUMFERENCE_HISTORY + " ("
            + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
            + C_HISTORY_EQUIPMENT_ID + " int not null, "
            + C_HISTORY_TIMESTAMP + " int not null, "
            + C_HISTORY_WHEEL_POSITION + " text not null, "
            + C_HISTORY_CIRCUMFERENCE_MM + " int not null, "
            + C_HISTORY_SOURCE + " text);";
    private final Context mContext;
    private final AtomicBoolean mDispatchReconciliationOnOpen = new AtomicBoolean(false);
    private static volatile EquipmentDbHelper sInstance;

    @NonNull
    public static EquipmentDbHelper getInstance(@NonNull Context context) {
        if (sInstance == null) {
            synchronized (EquipmentDbHelper.class) {
                if (sInstance == null) {
                    sInstance = new EquipmentDbHelper(SqliteConnectionConfig.normalizeApplicationContext(context));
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
    public static void resetForTesting(EquipmentDbHelper newInstance) {
        synchronized (EquipmentDbHelper.class) {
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
    public EquipmentDbHelper(Context context) {
        super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);

        mContext = SqliteConnectionConfig.normalizeApplicationContext(context);
    }

    @NonNull
    public List<String> getLinkedEquipment(long workoutId) {
        if (DEBUG) Log.d(TAG, "getLinkedEquipment, workoutId=" + workoutId);

        return getLinkedEquipment(ActiveDevicesDbHelper.getInstance(mContext).getDatabaseIdsOfActiveDevices(workoutId));
    }

    @NonNull
    protected List<String> getLinkedEquipment(@Nullable List<Long> antDeviceIds) {
        if (DEBUG) Log.d(TAG, "getLinkedEquipment with antDeviceList");

        if (antDeviceIds == null || antDeviceIds.isEmpty()) {
            return new ArrayList<>();
        }

        Set<String> linkedEquipment = new HashSet<>();

        int i = 0;
        // find first device with linked equipment
        for (; i < antDeviceIds.size(); i++) {
            List<String> tmpEquipment = getLinkedEquipmentFromDeviceId(antDeviceIds.get(i));
            if (!tmpEquipment.isEmpty()) {
                if (DEBUG)
                    Log.d(TAG, "found device with linked equipment: " + i + ", " + antDeviceIds.get(i));
                linkedEquipment = new HashSet<>(tmpEquipment);
                break;
            } else {
                if (DEBUG) Log.d(TAG, "no linked equipment for " + i + ", " + antDeviceIds.get(i));
            }
        }

        // for the rest of the devices, we do a set intersectionL
        for (; i < antDeviceIds.size(); i++) {
            List<String> tmpEquipment = getLinkedEquipmentFromDeviceId(antDeviceIds.get(i));
            if (!tmpEquipment.isEmpty()) {
                linkedEquipment.retainAll(new HashSet<>(tmpEquipment));
                if (DEBUG) Log.d(TAG, "did set intersection for " + i + ", " + antDeviceIds.get(i));
            } else {
                if (DEBUG) Log.d(TAG, "no linked equipment for " + i + ", " + antDeviceIds.get(i));
            }
        }

        return new ArrayList<>(linkedEquipment);
    }

    @NonNull
    public List<String> getEquipment(@NonNull BSportType sportType) {
        return getEquipment(sportType, 0, false);
    }

    /**
     * Returns equipment names for {@code sportType}, optionally excluding retired items (`REQ-UI-158.14`).
     * When {@code sportType == BSportType.UNKNOWN}, returns equipment across all sport types.
     */
    @NonNull
    public List<String> getEquipment(@NonNull BSportType sportType, boolean activeOnly) {
        return getEquipment(sportType, 0, activeOnly);
    }

    @NonNull
    public List<String> getEquipment(@NonNull BSportType sportType, int frameType) {
        return getEquipment(sportType, frameType, false);
    }

    @NonNull
    public List<String> getEquipment(@NonNull BSportType sportType, int frameType, boolean activeOnly) {
        if (DEBUG)
            Log.d(TAG, "getEquipment, sportType=" + sportType.name() + ", frameType=" + frameType + ", activeOnly=" + activeOnly);

        SQLiteDatabase db = this.getReadableDatabase();
        StringBuilder selectionBuilder = new StringBuilder();
        List<String> args = new ArrayList<>();
        if (sportType != BSportType.UNKNOWN) {
            if (frameType != 0) {
                selectionBuilder.append(FRAME_TYPE).append("=? AND ");
                args.add(Long.toString(frameType));
            }
            selectionBuilder.append(SPORT_TYPE).append("=?");
            args.add(sportType.name());
        }
        if (activeOnly) {
            if (selectionBuilder.length() > 0) {
                selectionBuilder.append(" AND ");
            }
            selectionBuilder.append("(").append(RETIRED).append(" IS NULL OR ").append(RETIRED).append("=0)");
        }
        String selection = selectionBuilder.length() > 0 ? selectionBuilder.toString() : null;
        String[] selectionArgs = args.isEmpty() ? null : args.toArray(new String[0]);

        try (Cursor cursor = db.query(EQUIPMENT, null, selection, selectionArgs, null, null, null)) {
            return CursorUtils.mapList(cursor, c -> {
                int colIdx = c.getColumnIndex(NAME);
                String name = colIdx != -1 ? c.getString(colIdx) : null;
                return name != null ? name : "";
            });
        }
    }

    /**
     * Updates an existing equipment entry and synchronizes its linked sensors.
     *
     * @param id              The ID of the equipment to update.
     * @param name            The new name.
     * @param frameType       The new frame type (1-4 for bikes, 0 for others).
     * @param linkedDeviceIds The new list of sensor IDs to link to this equipment.
     */
    public void updateEquipment(long id, String name, int frameType, @NonNull List<Long> linkedDeviceIds, boolean isRetired) {
        updateEquipment(id, name, frameType, linkedDeviceIds, isRetired, null);
    }

    /**
     * Atomically updates equipment metadata, sensor links, and explicit wheel mounting positions
     * (`REQ-SEN-035.3`). Any linked device omitted from {@code wheelPositions} preserves its
     * previously persisted SQLite wheel position (defaulting to {@link WheelPosition#UNSPECIFIED}).
     */
    public void updateEquipment(
            long id,
            String name,
            int frameType,
            @NonNull List<Long> linkedDeviceIds,
            boolean isRetired,
            @Nullable java.util.Map<Long, WheelPosition> wheelPositions
    ) {
        if (id <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();

        // Start a transaction to ensure database integrity
        boolean succeeded = false;
        db.beginTransaction();
        try {
            // 1. Update the Equipment table
            ContentValues values = new ContentValues();
            values.put(NAME, name);
            values.put(FRAME_TYPE, frameType);
            values.put(RETIRED, isRetired ? 1 : 0);
            db.update(EQUIPMENT, values, C_ID + "=?", new String[]{String.valueOf(id)});

            // Query existing wheel positions to preserve them for untouched sensors during equipment updates
            java.util.Map<Long, WheelPosition> existingPositions = new java.util.HashMap<>();
            try {
                try (Cursor cursor = db.query(LINKS, new String[]{ANT_DEVICE_ID, WHEEL_POSITION},
                        EQUIPMENT_ID + "=?", new String[]{String.valueOf(id)}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int devCol = cursor.getColumnIndex(ANT_DEVICE_ID);
                        int posCol = cursor.getColumnIndex(WHEEL_POSITION);
                        do {
                            long devId = cursor.getLong(devCol);
                            WheelPosition pos = (posCol != -1 && !cursor.isNull(posCol))
                                    ? WheelPosition.fromString(cursor.getString(posCol))
                                    : WheelPosition.UNSPECIFIED;
                            existingPositions.put(devId, pos);
                        } while (cursor.moveToNext());
                    }
                }
            } catch (Throwable t) {
                // Graceful fallback when links table is not yet migrated or in unit tests with unmocked query
                if (DEBUG) Log.d(TAG, "Could not query existing positions in updateEquipment: " + t.getMessage());
            }

            // 2. Clear existing links for this equipment
            db.delete(LINKS, EQUIPMENT_ID + "=?", new String[]{String.valueOf(id)});

            // 3. Insert new links applying explicit draft wheelPositions and preserving untouched existing positions
            for (Long deviceId : linkedDeviceIds) {
                ContentValues linkValues = new ContentValues();
                linkValues.put(EQUIPMENT_ID, id);
                linkValues.put(ANT_DEVICE_ID, deviceId);
                WheelPosition pos;
                if (wheelPositions != null && wheelPositions.containsKey(deviceId)) {
                    pos = wheelPositions.get(deviceId);
                } else {
                    pos = existingPositions.get(deviceId);
                }
                linkValues.put(WHEEL_POSITION, pos != null ? pos.name() : WheelPosition.UNSPECIFIED.name());
                db.insertWithOnConflict(LINKS, null, linkValues, SQLiteDatabase.CONFLICT_REPLACE);
            }

            // Mark transaction as successful
            db.setTransactionSuccessful();
            succeeded = true;
            if (DEBUG) Log.d(TAG, "Successfully updated equipment " + id + " with " + linkedDeviceIds.size() + " sensors, isRetired=" + isRetired);
        } finally {
            db.endTransaction();
        }
        if (succeeded) {
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(null);
        }
    }

    public void updateEquipment(long id, String name, int frameType, @NonNull List<Long> linkedDeviceIds) {
        updateEquipment(id, name, frameType, linkedDeviceIds, isEquipmentRetired(id));
    }

    public void setEquipmentRetired(long id, boolean isRetired) {
        if (id <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(RETIRED, isRetired ? 1 : 0);
        int updated = db.update(EQUIPMENT, values, C_ID + "=?", new String[]{String.valueOf(id)});
        if (updated > 0) {
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(null);
        }
    }

    public boolean isEquipmentRetired(long id) {
        if (id <= 0) {
            return false;
        }
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.query(EQUIPMENT, new String[]{RETIRED}, C_ID + "=?", new String[]{String.valueOf(id)}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int colIdx = cursor.getColumnIndex(RETIRED);
                return colIdx != -1 && cursor.getInt(colIdx) == 1;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error checking isEquipmentRetired: " + id, e);
        }
        return false;
    }

    /**
     * Atomically adds a link between an equipment item and a sensor device (REQ-UI-256).
     *
     * @param equipmentId ID of the equipment (bike or shoe)
     * @param deviceId ID of the sensor device
     */
    public void addDeviceLink(long equipmentId, long deviceId) {
        addDeviceLink(equipmentId, deviceId, WheelPosition.UNSPECIFIED);
    }

    /**
     * REQ-SEN-029.1: Establishes a link with explicit wheel mounting position.
     *
     * @param equipmentId   ID of the equipment (bike or shoe)
     * @param deviceId      ID of the sensor device
     * @param wheelPosition FRONT, REAR, or UNSPECIFIED
     */
    public void addDeviceLink(long equipmentId, long deviceId, @NonNull WheelPosition wheelPosition) {
        if (equipmentId <= 0 || deviceId <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        boolean succeeded = false;
        String where = EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?";
        String[] args = new String[]{String.valueOf(equipmentId), String.valueOf(deviceId)};
        db.beginTransaction();
        try {
            ContentValues updateValues = new ContentValues();
            updateValues.put(WHEEL_POSITION, wheelPosition.name());
            if (db.update(LINKS, updateValues, where, args) == 0) {
                ContentValues insertValues = new ContentValues();
                insertValues.put(EQUIPMENT_ID, equipmentId);
                insertValues.put(ANT_DEVICE_ID, deviceId);
                insertValues.put(WHEEL_POSITION, wheelPosition.name());
                if (db.insertWithOnConflict(LINKS, null, insertValues, SQLiteDatabase.CONFLICT_IGNORE) == -1L) {
                    db.update(LINKS, updateValues, where, args);
                }
            }
            db.setTransactionSuccessful();
            succeeded = true;
            if (DEBUG) Log.d(TAG, "addDeviceLink: upserted eq " + equipmentId + " to device " + deviceId + " pos=" + wheelPosition);
        } catch (Exception e) {
            Log.e(TAG, "Error adding device link: eq=" + equipmentId + ", dev=" + deviceId, e);
        } finally {
            db.endTransaction();
        }
        if (succeeded) {
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(deviceId);
        }
    }

    /**
     * Atomically removes a link between an equipment item and a sensor device (REQ-UI-256).
     *
     * @param equipmentId ID of the equipment (bike or shoe)
     * @param deviceId ID of the sensor device
     */
    public void removeDeviceLink(long equipmentId, long deviceId) {
        if (equipmentId <= 0 || deviceId <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        try {
            int deleted = db.delete(LINKS, EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?",
                    new String[]{String.valueOf(equipmentId), String.valueOf(deviceId)});
            if (DEBUG) Log.d(TAG, "removeDeviceLink: unlinked eq " + equipmentId + " from device " + deviceId);
            if (deleted > 0) {
                EquipmentMutationNotifier.notifyEquipmentLinksChanged(deviceId);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error removing device link: eq=" + equipmentId + ", dev=" + deviceId, e);
        }
    }

    /** Removes all equipment links referencing {@code deviceId} on device deletion (`REQ-SET-147.1`). */
    public int removeAllLinksForDevice(long deviceId) {
        if (deviceId <= 0L) return 0;
        try {
            return this.getWritableDatabase().delete(LINKS, ANT_DEVICE_ID + "=?", new String[]{String.valueOf(deviceId)});
        } catch (Exception e) {
            Log.e(TAG, "Error removing all equipment links for device " + deviceId, e);
            return 0;
        }
    }

    /**
     * Toggles or sets a link between an equipment item and a sensor device (REQ-UI-256).
     *
     * @param equipmentId ID of the equipment (bike or shoe)
     * @param deviceId ID of the sensor device
     * @param isLinked True to establish link, false to remove
     */
    public void setDeviceLink(long equipmentId, long deviceId, boolean isLinked) {
        if (isLinked) {
            addDeviceLink(equipmentId, deviceId);
        } else {
            removeDeviceLink(equipmentId, deviceId);
        }
    }

    /**
     * REQ-SEN-029.1: Toggles or sets a link with an explicit wheel mounting position.
     *
     * @param equipmentId   ID of the equipment (bike or shoe)
     * @param deviceId      ID of the sensor device
     * @param isLinked      True to establish link, false to remove
     * @param wheelPosition FRONT, REAR, or UNSPECIFIED
     */
    public void setDeviceLink(long equipmentId, long deviceId, boolean isLinked, @NonNull WheelPosition wheelPosition) {
        if (isLinked) {
            addDeviceLink(equipmentId, deviceId, wheelPosition);
        } else {
            removeDeviceLink(equipmentId, deviceId);
        }
    }

    /**
     * REQ-SEN-029.2 / REQ-STB-043.4: Atomically resolves FRONT/REAR slot conflicts and upserts the
     * target sensor link inside one SQLite tx, emitting post-commit notifications for both swapped
     * and target sensors strictly after {@code endTransaction()}.
     */
    public boolean setWheelSensorLinkAtomic(
            long equipmentId, long sensorId, @NonNull WheelPosition wheelPosition, boolean swapConflict) {
        if (equipmentId <= 0L || sensorId <= 0L) {
            return false;
        }
        long swappedSensorId = -1L;
        boolean committed = false;
        try {
            SQLiteDatabase db = this.getWritableDatabase();
            db.beginTransaction();
            try {
                java.util.Map<Long, WheelPosition> existing = new java.util.HashMap<>();
                try (Cursor cursor = db.query(LINKS, new String[]{ANT_DEVICE_ID, WHEEL_POSITION},
                        EQUIPMENT_ID + "=?", new String[]{String.valueOf(equipmentId)}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int devCol = cursor.getColumnIndex(ANT_DEVICE_ID);
                        int posCol = cursor.getColumnIndex(WHEEL_POSITION);
                        do {
                            WheelPosition pos = (posCol != -1 && !cursor.isNull(posCol))
                                    ? WheelPosition.fromString(cursor.getString(posCol)) : WheelPosition.UNSPECIFIED;
                            existing.put(cursor.getLong(devCol), pos);
                        } while (cursor.moveToNext());
                    }
                }
                if ((wheelPosition == WheelPosition.FRONT || wheelPosition == WheelPosition.REAR) && swapConflict) {
                    long conflictId = -1L;
                    for (java.util.Map.Entry<Long, WheelPosition> entry : existing.entrySet()) {
                        if (entry.getKey() != sensorId && entry.getValue() == wheelPosition) {
                            conflictId = entry.getKey();
                            break;
                        }
                    }
                    if (conflictId > 0L) {
                        WheelPosition oldPos = existing.get(sensorId);
                        WheelPosition targetForConflict;
                        if (oldPos == WheelPosition.FRONT || oldPos == WheelPosition.REAR) {
                            targetForConflict = oldPos;
                        } else {
                            WheelPosition opposite = (wheelPosition == WheelPosition.FRONT)
                                    ? WheelPosition.REAR : WheelPosition.FRONT;
                            boolean oppositeTaken = false;
                            for (java.util.Map.Entry<Long, WheelPosition> e : existing.entrySet()) {
                                if (e.getKey() != sensorId && e.getKey() != conflictId && e.getValue() == opposite) {
                                    oppositeTaken = true;
                                    break;
                                }
                            }
                            targetForConflict = oppositeTaken ? WheelPosition.UNSPECIFIED : opposite;
                        }
                        ContentValues swapValues = new ContentValues();
                        swapValues.put(WHEEL_POSITION, targetForConflict.name());
                        db.update(LINKS, swapValues, EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?",
                                new String[]{String.valueOf(equipmentId), String.valueOf(conflictId)});
                        swappedSensorId = conflictId;
                    }
                }
                ContentValues targetValues = new ContentValues();
                targetValues.put(WHEEL_POSITION, wheelPosition.name());
                if (existing.containsKey(sensorId)) {
                    db.update(LINKS, targetValues, EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?",
                            new String[]{String.valueOf(equipmentId), String.valueOf(sensorId)});
                } else {
                    targetValues.put(EQUIPMENT_ID, equipmentId);
                    targetValues.put(ANT_DEVICE_ID, sensorId);
                    db.insertOrThrow(LINKS, null, targetValues);
                }
                db.setTransactionSuccessful();
                committed = true;
            } finally {
                db.endTransaction();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error atomically setting wheel sensor link: eq=" + equipmentId + ", dev=" + sensorId, e);
            return false;
        }
        if (committed) {
            if (swappedSensorId > 0L) {
                EquipmentMutationNotifier.notifyEquipmentLinksChanged(swappedSensorId);
            }
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(sensorId);
        }
        return committed;
    }

    /**
     * REQ-SEN-029.1: Updates the wheel mounting position of an existing equipment link.
     */
    public void updateDeviceLinkWheelPosition(long equipmentId, long deviceId, @NonNull WheelPosition wheelPosition) {
        if (equipmentId <= 0 || deviceId <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        try {
            ContentValues values = new ContentValues();
            values.put(WHEEL_POSITION, wheelPosition.name());
            int updated = db.update(LINKS, values, EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?",
                    new String[]{String.valueOf(equipmentId), String.valueOf(deviceId)});
            if (DEBUG) Log.d(TAG, "updateDeviceLinkWheelPosition: eq " + equipmentId + ", dev " + deviceId + " -> " + wheelPosition + " (rows: " + updated + ")");
            if (updated > 0) {
                EquipmentMutationNotifier.notifyEquipmentLinksChanged(deviceId);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error updating device link wheel position: eq=" + equipmentId + ", dev=" + deviceId, e);
        }
    }

    /**
     * REQ-SEN-029.1: Returns the wheel mounting position for a linked device on equipment.
     * Returns null if the sensor is not linked to the equipment.
     */
    @Nullable
    public WheelPosition getWheelPosition(long equipmentId, long deviceId) {
        if (equipmentId <= 0 || deviceId <= 0) {
            return null;
        }
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.query(LINKS, new String[]{WHEEL_POSITION},
                EQUIPMENT_ID + "=? AND " + ANT_DEVICE_ID + "=?",
                new String[]{String.valueOf(equipmentId), String.valueOf(deviceId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int col = cursor.getColumnIndex(WHEEL_POSITION);
                if (col != -1 && !cursor.isNull(col)) {
                    return WheelPosition.fromString(cursor.getString(col));
                }
                return WheelPosition.UNSPECIFIED;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying wheel position for eq=" + equipmentId + ", dev=" + deviceId, e);
        }
        return null;
    }

    /**
     * REQ-SEN-029.1: Returns a map of linked device IDs to their assigned wheel positions.
     */
    @NonNull
    public java.util.Map<Long, WheelPosition> getDeviceWheelPositionsForEquipment(long equipmentId) {
        if (equipmentId <= 0) {
            return Collections.emptyMap();
        }
        SQLiteDatabase db = this.getReadableDatabase();
        java.util.Map<Long, WheelPosition> map = new java.util.HashMap<>();
        try (Cursor cursor = db.query(LINKS, new String[]{ANT_DEVICE_ID, WHEEL_POSITION},
                EQUIPMENT_ID + "=?",
                new String[]{String.valueOf(equipmentId)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int devCol = cursor.getColumnIndex(ANT_DEVICE_ID);
                int posCol = cursor.getColumnIndex(WHEEL_POSITION);
                do {
                    long devId = cursor.getLong(devCol);
                    WheelPosition pos = (posCol != -1 && !cursor.isNull(posCol))
                            ? WheelPosition.fromString(cursor.getString(posCol))
                            : WheelPosition.UNSPECIFIED;
                    map.put(devId, pos);
                } while (cursor.moveToNext());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying device wheel positions for equipment " + equipmentId, e);
        }
        return map;
    }

    /** Bulk snapshot of equipment IDs keyed by equipment name (`REQ-SET-147.5`). */
    @NonNull
    public java.util.Map<String, Long> getAllEquipmentIdByName() {
        java.util.Map<String, Long> map = new java.util.HashMap<>();
        try (Cursor c = this.getReadableDatabase().query(EQUIPMENT, new String[]{C_ID, NAME}, null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                String n = c.getString(1);
                if (n != null) map.put(n, c.getLong(0));
            }
        } catch (Exception e) { Log.e(TAG, "Error loading equipment ID map", e); }
        return map;
    }

    /** Bulk snapshot of linked equipment names per device ID (`REQ-SET-147.5`). */
    @NonNull
    public java.util.Map<Long, List<String>> getAllLinkedEquipmentByDeviceId() {
        java.util.Map<Long, String> idToName = new java.util.HashMap<>();
        try (Cursor c = this.getReadableDatabase().query(EQUIPMENT, new String[]{C_ID, NAME}, null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                String n = c.getString(1);
                if (n != null) idToName.put(c.getLong(0), n);
            }
        } catch (Exception e) { Log.e(TAG, "Error loading equipment names for bulk links", e); }
        java.util.Map<Long, List<String>> result = new java.util.HashMap<>();
        try (Cursor c = this.getReadableDatabase().query(LINKS, new String[]{ANT_DEVICE_ID, EQUIPMENT_ID}, null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                long devId = c.getLong(0);
                String eqName = idToName.get(c.getLong(1));
                if (eqName != null) result.computeIfAbsent(devId, k -> new LinkedList<>()).add(eqName);
            }
        } catch (Exception e) { Log.e(TAG, "Error loading bulk device equipment links", e); }
        return result;
    }

    /** Bulk snapshot of retired equipment IDs (`Retired = 1`) for O(1) batch parity (`REQ-SET-147.5`). */
    @NonNull
    public java.util.Set<Long> getRetiredEquipmentIds() {
        java.util.Set<Long> retired = new java.util.HashSet<>();
        try (Cursor c = this.getReadableDatabase().query(EQUIPMENT, new String[]{C_ID}, RETIRED + "=1", null, null, null, null)) {
            if (c != null) while (c.moveToNext()) retired.add(c.getLong(0));
        } catch (Exception e) { Log.e(TAG, "Error loading retired equipment IDs", e); }
        return retired;
    }

    /** Bulk snapshot of device wheel positions keyed by equipment ID (`REQ-SET-147.5`). */
    @NonNull
    public java.util.Map<Long, java.util.Map<Long, WheelPosition>> getAllDeviceWheelPositionsByEquipmentId() {
        java.util.Map<Long, java.util.Map<Long, WheelPosition>> result = new java.util.HashMap<>();
        try (Cursor c = this.getReadableDatabase().query(LINKS, new String[]{EQUIPMENT_ID, ANT_DEVICE_ID, WHEEL_POSITION}, null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                long eqId = c.getLong(0);
                long devId = c.getLong(1);
                WheelPosition pos = !c.isNull(2) ? WheelPosition.fromString(c.getString(2)) : WheelPosition.UNSPECIFIED;
                result.computeIfAbsent(eqId, k -> new java.util.HashMap<>()).put(devId, pos);
            }
        } catch (Exception e) { Log.e(TAG, "Error loading bulk wheel positions", e); }
        return result;
    }

    /**
     * REQ-SEN-030.3: Persists a historical wheel circumference measurement record for a bike.
     */
    public long addCircumferenceHistory(long equipmentId, long timestampMs, @NonNull WheelPosition position, int circumferenceMm, @Nullable String source) {
        if (equipmentId <= 0 || circumferenceMm <= 0) {
            return -1L;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(C_HISTORY_EQUIPMENT_ID, equipmentId);
        values.put(C_HISTORY_TIMESTAMP, timestampMs);
        values.put(C_HISTORY_WHEEL_POSITION, position.name());
        values.put(C_HISTORY_CIRCUMFERENCE_MM, circumferenceMm);
        values.put(C_HISTORY_SOURCE, source != null ? source : WheelCircumferenceRecord.SOURCE_GNSS_AUTO);
        return db.insert(TABLE_WHEEL_CIRCUMFERENCE_HISTORY, null, values);
    }

    /**
     * REQ-SEN-030.3: Returns the chronological wheel circumference history records for a bike.
     */
    @NonNull
    public List<WheelCircumferenceRecord> getCircumferenceHistory(long equipmentId) {
        if (equipmentId <= 0) {
            return Collections.emptyList();
        }
        SQLiteDatabase db = this.getReadableDatabase();
        List<WheelCircumferenceRecord> list = new ArrayList<>();
        try (Cursor cursor = db.query(TABLE_WHEEL_CIRCUMFERENCE_HISTORY,
                new String[]{C_ID, C_HISTORY_EQUIPMENT_ID, C_HISTORY_TIMESTAMP, C_HISTORY_WHEEL_POSITION, C_HISTORY_CIRCUMFERENCE_MM, C_HISTORY_SOURCE},
                C_HISTORY_EQUIPMENT_ID + "=?",
                new String[]{String.valueOf(equipmentId)},
                null, null, C_HISTORY_TIMESTAMP + " ASC")) {
            if (cursor != null && cursor.moveToFirst()) {
                int idCol = cursor.getColumnIndex(C_ID);
                int eqCol = cursor.getColumnIndex(C_HISTORY_EQUIPMENT_ID);
                int timeCol = cursor.getColumnIndex(C_HISTORY_TIMESTAMP);
                int posCol = cursor.getColumnIndex(C_HISTORY_WHEEL_POSITION);
                int circCol = cursor.getColumnIndex(C_HISTORY_CIRCUMFERENCE_MM);
                int srcCol = cursor.getColumnIndex(C_HISTORY_SOURCE);
                do {
                    long id = cursor.getLong(idCol);
                    long eqId = cursor.getLong(eqCol);
                    long time = cursor.getLong(timeCol);
                    WheelPosition pos = WheelPosition.Companion.fromString(cursor.getString(posCol));
                    int circMm = cursor.getInt(circCol);
                    String src = cursor.getString(srcCol);
                    list.add(new WheelCircumferenceRecord(id, eqId, time, pos, circMm, src != null ? src : WheelCircumferenceRecord.SOURCE_GNSS_AUTO));
                } while (cursor.moveToNext());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying circumference history for equipment " + equipmentId, e);
        }
        return list;
    }

    /**
     * REQ-SEN-030.3: Clears or resets circumference history for an equipment item.
     */
    public int clearCircumferenceHistory(long equipmentId) {
        if (equipmentId <= 0) {
            return 0;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        return db.delete(TABLE_WHEEL_CIRCUMFERENCE_HISTORY, C_HISTORY_EQUIPMENT_ID + "=?", new String[]{String.valueOf(equipmentId)});
    }

    /**
     * REQ-SEN-030.2: Finds the assigned wheel position for a hardware sensor on a specific equipment item.
     */
    @NonNull
    public WheelPosition getWheelPositionForDevice(long equipmentId, long antDeviceId) {
        if (equipmentId <= 0 || antDeviceId <= 0) {
            return WheelPosition.UNSPECIFIED;
        }
        WheelPosition pos = getWheelPosition(equipmentId, antDeviceId);
        return pos != null ? pos : WheelPosition.UNSPECIFIED;
    }

    /**
     * REQ-SEN-030.2: Finds the assigned wheel position for a hardware sensor across active (non-retired) links.
     */
    @NonNull
    public WheelPosition getWheelPositionForDevice(long antDeviceId) {
        if (antDeviceId <= 0) {
            return WheelPosition.UNSPECIFIED;
        }
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT " + LINKS + "." + WHEEL_POSITION +
                " FROM " + LINKS +
                " INNER JOIN " + EQUIPMENT + " ON " + LINKS + "." + EQUIPMENT_ID + " = " + EQUIPMENT + "." + C_ID +
                " WHERE " + LINKS + "." + ANT_DEVICE_ID + "=? AND (" + EQUIPMENT + "." + RETIRED + " IS NULL OR " + EQUIPMENT + "." + RETIRED + "=0)" +
                " LIMIT 1";
        try (Cursor cursor = db.rawQuery(query, new String[]{String.valueOf(antDeviceId)})) {
            if (cursor != null && cursor.moveToFirst()) {
                int posCol = cursor.getColumnIndex(WHEEL_POSITION);
                if (posCol != -1 && !cursor.isNull(posCol)) {
                    return WheelPosition.Companion.fromString(cursor.getString(posCol));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error querying wheel position for device " + antDeviceId, e);
        }
        return WheelPosition.UNSPECIFIED;
    }

    /**
     * Deletes equipment, its circumference history, and its associated sensor links in one transaction.
     */
    public void deleteEquipment(long id) {
        if (id <= 0) {
            return;
        }
        SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(TABLE_WHEEL_CIRCUMFERENCE_HISTORY, C_HISTORY_EQUIPMENT_ID + "=?", new String[]{String.valueOf(id)});
            FootPodCalibrationStore.deleteForEquipment(db, id);
            db.delete(LINKS, EQUIPMENT_ID + "=?", new String[]{String.valueOf(id)});
            db.delete(EQUIPMENT, C_ID + "=?", new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        EquipmentMutationNotifier.notifyEquipmentLinksChanged(null);
        EquipmentMutationNotifier.notifyFootPodCalibrationHistoryChanged(id);
    }

    /** Deletes all foot pod calibration factors & history rows for a deleted device (`REQ-SEN-044.3`). */
    public void deleteFootPodCalibrationForDevice(long deviceId) {
        if (deviceId <= 0L) return;
        FootPodCalibrationStore.deleteForDevice(this.getWritableDatabase(), deviceId);
        EquipmentMutationNotifier.notifyFootPodCalibrationHistoryChanged(null);
    }


    /**
     * Data class for Equipment
     */
    public static class EquipmentData {
        public final long id;
        public final String name;
        public final BSportType sportType;
        public final int frameType;
        public final String stravaName;
        public final String stravaId;
        public final boolean isRetired;

        public EquipmentData(long id, String name, BSportType sportType, int frameType, String stravaName, String stravaId, boolean isRetired) {
            this.id = id;
            this.name = name;
            this.sportType = sportType;
            this.frameType = frameType;
            this.stravaName = stravaName;
            this.stravaId = stravaId;
            this.isRetired = isRetired;
        }

        public EquipmentData(long id, String name, BSportType sportType, int frameType, String stravaName, String stravaId) {
            this(id, name, sportType, frameType, stravaName, stravaId, false);
        }
    }

    /**
     * New method to get all Equipment IDs linked to a specific sport type
     */
    @NonNull
    public List<EquipmentData> getEquipmentItems(@NonNull BSportType sportType) {
        return getEquipmentItems(sportType, false);
    }

    @NonNull
    public List<EquipmentData> getEquipmentItems(@NonNull BSportType sportType, boolean activeOnly) {
        if (DEBUG) Log.d(TAG, "getEquipmentItems, sportType=" + sportType.name() + ", activeOnly=" + activeOnly);

        SQLiteDatabase db = this.getReadableDatabase();

        String selection = SPORT_TYPE + "=?";
        if (activeOnly) {
            selection += " AND (" + RETIRED + " IS NULL OR " + RETIRED + "=0)";
        }

        try (Cursor cursor = db.query(EQUIPMENT,
                new String[]{C_ID, NAME, SPORT_TYPE, FRAME_TYPE, STRAVA_NAME, STRAVA_ID, RETIRED},
                selection,
                new String[]{sportType.name()},
                null, null, null)) {

            return CursorUtils.mapList(cursor, c -> {
                int idIdx = c.getColumnIndex(C_ID);
                int nameIdx = c.getColumnIndex(NAME);
                int sportIdx = c.getColumnIndex(SPORT_TYPE);
                int frameIdx = c.getColumnIndex(FRAME_TYPE);
                int stravaNameIdx = c.getColumnIndex(STRAVA_NAME);
                int stravaIdIdx = c.getColumnIndex(STRAVA_ID);
                int retiredIdx = c.getColumnIndex(RETIRED);

                boolean isRetired = retiredIdx != -1 && c.getInt(retiredIdx) == 1;
                return new EquipmentData(
                        idIdx != -1 ? c.getLong(idIdx) : -1L,
                        nameIdx != -1 ? c.getString(nameIdx) : "",
                        EnumUtils.safeValueOf(BSportType.class, sportIdx != -1 ? c.getString(sportIdx) : null, BSportType.UNKNOWN, TAG),
                        frameIdx != -1 ? c.getInt(frameIdx) : 0,
                        stravaNameIdx != -1 ? c.getString(stravaNameIdx) : "",
                        stravaIdIdx != -1 ? c.getString(stravaIdIdx) : "",
                        isRetired
                );
            });
        }
    }

    // Get list of all equipment
    @NonNull
    public List<EquipmentData> getEquipmentItems() {
        return getEquipmentItems(false);
    }

    @NonNull
    public List<EquipmentData> getEquipmentItems(boolean activeOnly) {
        if (DEBUG) Log.d(TAG, "getEquipmentItems, activeOnly=" + activeOnly);

        SQLiteDatabase db = this.getReadableDatabase();

        String selection = activeOnly ? ("(" + RETIRED + " IS NULL OR " + RETIRED + "=0)") : null;

        try (Cursor cursor = db.query(EQUIPMENT,
                new String[]{C_ID, NAME, SPORT_TYPE, FRAME_TYPE, STRAVA_NAME, STRAVA_ID, RETIRED},
                selection,
                null,
                null, null, null)) {

            return CursorUtils.mapList(cursor, c -> {
                int idIdx = c.getColumnIndex(C_ID);
                int nameIdx = c.getColumnIndex(NAME);
                int sportIdx = c.getColumnIndex(SPORT_TYPE);
                int frameIdx = c.getColumnIndex(FRAME_TYPE);
                int stravaNameIdx = c.getColumnIndex(STRAVA_NAME);
                int stravaIdIdx = c.getColumnIndex(STRAVA_ID);
                int retiredIdx = c.getColumnIndex(RETIRED);

                boolean isRetired = retiredIdx != -1 && c.getInt(retiredIdx) == 1;
                return new EquipmentData(
                        idIdx != -1 ? c.getLong(idIdx) : -1L,
                        nameIdx != -1 ? c.getString(nameIdx) : "",
                        EnumUtils.safeValueOf(BSportType.class, sportIdx != -1 ? c.getString(sportIdx) : null, BSportType.UNKNOWN, TAG),
                        frameIdx != -1 ? c.getInt(frameIdx) : 0,
                        stravaNameIdx != -1 ? c.getString(stravaNameIdx) : "",
                        stravaIdIdx != -1 ? c.getString(stravaIdIdx) : "",
                        isRetired
                );
            });
        }
    }

    /**
     * New method to get all ANT device IDs linked to a specific Equipment ID
     */
    @NonNull
    public List<Long> getDeviceIdsForEquipment(long equipmentId) {
        if (equipmentId <= 0) {
            return Collections.emptyList();
        }
        SQLiteDatabase db = this.getReadableDatabase();

        try (Cursor cursor = db.query(LINKS,
                new String[]{ANT_DEVICE_ID},
                EQUIPMENT_ID + "=?",
                new String[]{Long.toString(equipmentId)},
                null, null, null)) {

            return CursorUtils.mapList(cursor, c -> c.getLong(0));
        }
    }

    @Nullable
    public String getLinkedEquipmentStringFromDeviceId(long deviceId) {
        String equipment = null;
        List<String> equipmentList = getLinkedEquipmentFromDeviceId(deviceId);
        if (!equipmentList.isEmpty()) {
            equipment = equipmentList.toString().replace("[", "").replace("]", "");
        }

        return equipment;
    }

    @NonNull
    public List<String> getLinkedEquipmentFromDeviceId(long deviceId) {
        if (DEBUG) Log.d(TAG, "getLinkedEquipmentFromDeviceId: " + deviceId);

        List<String> equipmentList = new LinkedList<>();
        SQLiteDatabase db = this.getReadableDatabase();

        try (Cursor linkCursor = db.query(LINKS,
                null,
                ANT_DEVICE_ID + "=?",
                new String[]{Long.toString(deviceId)},
                null,
                null,
                null)) {

            if (linkCursor != null && linkCursor.moveToFirst()) {
                if (DEBUG) Log.d(TAG, "got some linked equipment");
                int equipmentIdCol = linkCursor.getColumnIndex(EQUIPMENT_ID);
                do {
                    long equipmentId = equipmentIdCol != -1 ? linkCursor.getLong(equipmentIdCol) : -1L;
                    if (equipmentId <= 0L) {
                        continue;
                    }

                    try (Cursor equipmentCursor = db.query(EQUIPMENT,
                            null,
                            C_ID + "=?",
                            new String[]{Long.toString(equipmentId)},
                            null,
                            null,
                            null)) {
                        String name = CursorUtils.mapFirst(equipmentCursor, c -> {
                            int nameCol = c.getColumnIndex(NAME);
                            return nameCol != -1 ? c.getString(nameCol) : null;
                        });
                        if (name != null) {
                            if (DEBUG) Log.d(TAG, "adding " + name);
                            equipmentList.add(name);
                        } else {
                            Log.w(TAG, "Linked equipment id " + equipmentId + " not found in " + EQUIPMENT);
                        }
                    }
                } while (linkCursor.moveToNext());
            }
        }

        return equipmentList;
    }

    public List<Long> getLinkedEquipmentIdsFromDeviceId(long deviceId) {
        if (DEBUG) Log.d(TAG, "getLinkedEquipmentIdsFromDeviceId: " + deviceId);

        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor linkCursor = db.query(LINKS,
                null,
                ANT_DEVICE_ID + "=?",
                new String[]{Long.toString(deviceId)},
                null,
                null,
                null)) {

            return CursorUtils.mapList(linkCursor, c -> {
                int colIdx = c.getColumnIndex(EQUIPMENT_ID);
                return colIdx != -1 ? c.getLong(colIdx) : -1L;
            });
        }
    }



    public void setEquipmentLinks(int antDeviceId, @NonNull List<String> equipmentList) {
        if (DEBUG) Log.d(TAG, "setEquipmentLinks: " + antDeviceId);

        SQLiteDatabase db = this.getWritableDatabase();
        boolean succeeded = false;

        db.beginTransaction();
        try {
            // Query existing wheel positions inside the transaction to preserve them atomically (REQ-SEN-029, REQ-STB-047.3)
            java.util.Map<Long, WheelPosition> existingPositions = new java.util.HashMap<>();
            try {
                try (Cursor cursor = db.query(LINKS, new String[]{EQUIPMENT_ID, WHEEL_POSITION},
                        ANT_DEVICE_ID + "=?", new String[]{String.valueOf(antDeviceId)}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int eqCol = cursor.getColumnIndex(EQUIPMENT_ID);
                        int posCol = cursor.getColumnIndex(WHEEL_POSITION);
                        do {
                            long eqId = cursor.getLong(eqCol);
                            WheelPosition pos = (posCol != -1 && !cursor.isNull(posCol))
                                    ? WheelPosition.fromString(cursor.getString(posCol))
                                    : WheelPosition.UNSPECIFIED;
                            existingPositions.put(eqId, pos);
                        } while (cursor.moveToNext());
                    }
                }
            } catch (Throwable t) {
                // Graceful fallback when links table is not yet migrated or in unit tests with unmocked query
                if (DEBUG) Log.d(TAG, "Could not query existing positions in setEquipmentLinks: " + t.getMessage());
            }

            // first of all, delete all existing links
            db.delete(LINKS, ANT_DEVICE_ID + "=?", new String[]{String.valueOf(antDeviceId)});

            // insert new links preserving wheel positions and skipping unknown names (eqId <= 0)
            for (String equipmentName : equipmentList) {
                long eqId = getEquipmentId(db, equipmentName);
                if (eqId <= 0L) {
                    Log.w(TAG, "setEquipmentLinks: skipping unknown equipment name '" + equipmentName + "' for device " + antDeviceId);
                    continue;
                }
                if (DEBUG)
                    Log.d(TAG, "save " + equipmentName + ", id=" + eqId);
                ContentValues values = new ContentValues();
                values.put(ANT_DEVICE_ID, antDeviceId);
                values.put(EQUIPMENT_ID, eqId);
                WheelPosition pos = existingPositions.get(eqId);
                values.put(WHEEL_POSITION, pos != null ? pos.name() : WheelPosition.UNSPECIFIED.name());
                db.insertWithOnConflict(LINKS, null, values, SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
            succeeded = true;
            if (DEBUG) Log.d(TAG, "Successfully updated equipment links for device " + antDeviceId + " with " + equipmentList.size() + " items");
        } finally {
            db.endTransaction();
        }

        if (succeeded) {
            if (DEBUG) Log.d(TAG, "inserted");
            EquipmentMutationNotifier.notifyEquipmentLinksChanged((long) antDeviceId);
        }
    }

    private long getEquipmentId(@NonNull SQLiteDatabase db, @NonNull String equipmentName) {
        if (equipmentName == null) {
            return -1L;
        }
        String trimmed = equipmentName.trim();
        if (trimmed.isEmpty()) {
            return -1L;
        }

        String selection = "TRIM(" + NAME + ") = TRIM(?) COLLATE NOCASE OR TRIM(" + STRAVA_NAME + ") = TRIM(?) COLLATE NOCASE";
        String[] selectionArgs = new String[]{trimmed, trimmed};

        try (Cursor cursor = db.query(EQUIPMENT, new String[]{C_ID}, selection, selectionArgs, null, null, C_ID + " ASC")) {
            Long equipmentId = CursorUtils.mapFirst(cursor, c -> {
                int colIdx = c.getColumnIndex(C_ID);
                return colIdx != -1 ? c.getLong(colIdx) : -1L;
            });
            if (equipmentId != null && equipmentId != -1L) {
                return equipmentId;
            } else {
                if (DEBUG) Log.d(TAG, "getEquipmentId: no id to name: " + equipmentName);
                return -1L;
            }
        }
    }

    public long getEquipmentId(@NonNull String equipmentName) {
        SQLiteDatabase db = this.getReadableDatabase();
        return getEquipmentId(db, equipmentName);
    }

    @Nullable
    public String getEquipmentNameFromId(long equipmentId) {
        if (equipmentId <= 0) {
            return null;
        }

        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.query(EQUIPMENT, null, C_ID + "=?", new String[]{Long.toString(equipmentId)}, null, null, null)) {
            String equipmentName = CursorUtils.mapFirst(cursor, c -> {
                int colIdx = c.getColumnIndex(NAME);
                return colIdx != -1 ? c.getString(colIdx) : null;
            });
            if (equipmentName == null) {
                Log.e(TAG, "ERROR: in getEquipmentFromId: no name for id: " + equipmentId);
            }
            return equipmentName;
        }
    }

    @Nullable
    public String getStravaIdFromId(int equipmentId) {
        return getStravaIdFromId((long) equipmentId);
    }

    @Nullable
    public String getStravaIdFromId(long equipmentId) {
        if (equipmentId <= 0) {
            return null;
        }

        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.query(EQUIPMENT, null, C_ID + "=?", new String[]{Long.toString(equipmentId)}, null, null, null)) {
            String stravaId = CursorUtils.mapFirst(cursor, c -> {
                int colIdx = c.getColumnIndex(STRAVA_ID);
                return colIdx != -1 ? c.getString(colIdx) : null;
            });
            if (stravaId == null) {
                Log.e(TAG, "ERROR: in getStravaIdFromId: no stravaId for id: " + equipmentId);
            }
            return stravaId;
        }
    }

    private long getIdFromStravaId(@NonNull SQLiteDatabase db, @Nullable String stravaId) {
        if (stravaId == null || stravaId.trim().isEmpty()) {
            return -1;
        }
        try (Cursor cursor = db.query(EQUIPMENT, new String[]{C_ID},
                STRAVA_ID + "=?", new String[]{stravaId.trim()},
                null, null, null, "1")) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error looking up equipment by Strava ID: " + stravaId, e);
        }
        return -1;
    }

    public long getIdFromStravaId(@Nullable String stravaId) {
        if (stravaId == null || stravaId.trim().isEmpty()) {
            return -1;
        }
        return getIdFromStravaId(this.getReadableDatabase(), stravaId);
    }

    public long addOrUpdateStravaGear(@Nullable String stravaId, @NonNull String name, int frameType, @NonNull String sportType, boolean retired) {
        SQLiteDatabase db = this.getWritableDatabase();
        String trimmedName = name.trim();
        String trimmedStravaId = (stravaId != null && !stravaId.trim().isEmpty()) ? stravaId.trim() : null;

        ContentValues values = new ContentValues();
        values.put(STRAVA_NAME, trimmedName);
        if (trimmedStravaId != null) {
            values.put(STRAVA_ID, trimmedStravaId);
        } else {
            values.putNull(STRAVA_ID);
        }
        values.put(FRAME_TYPE, frameType);
        values.put(SPORT_TYPE, sportType);
        values.put(RETIRED, retired ? 1 : 0);
        // Note: values intentionally omits NAME for update calls to preserve user-customized local NAME!

        db.beginTransaction();
        try {
            long resultId = -1L;
            if (trimmedStravaId != null) {
                int updated = db.update(EQUIPMENT, values, STRAVA_ID + "=?", new String[]{trimmedStravaId});
                if (updated > 0) {
                    resultId = getIdFromStravaId(db, trimmedStravaId);
                }
            }

            if (resultId <= 0L) {
                // Select strictly ONE unlinked row (ORDER BY _id ASC LIMIT 1) to avoid multi-row UNIQUE violations (REQ-STB-047.3)
                String unlinkedSelection = "(TRIM(" + NAME + ") = TRIM(?) COLLATE NOCASE OR TRIM(" + STRAVA_NAME + ") = TRIM(?) COLLATE NOCASE) AND ("
                        + STRAVA_ID + " IS NULL OR " + STRAVA_ID + "='' OR TRIM(" + STRAVA_ID + ") = TRIM(" + NAME + ") COLLATE NOCASE OR TRIM(" + STRAVA_ID + ") = TRIM(?) COLLATE NOCASE)";
                long candidateId = -1L;
                try (Cursor candidateCursor = db.query(EQUIPMENT, new String[]{C_ID}, unlinkedSelection,
                        new String[]{trimmedName, trimmedName, trimmedName}, null, null, C_ID + " ASC", "1")) {
                    if (candidateCursor != null && candidateCursor.moveToFirst()) {
                        candidateId = candidateCursor.getLong(0);
                    }
                }
                if (candidateId > 0L) {
                    db.update(EQUIPMENT, values, C_ID + "=?", new String[]{String.valueOf(candidateId)});
                    resultId = candidateId;
                }
            }

            if (resultId <= 0L) {
                // Insert new row: populate NAME for the newly created row using CONFLICT_IGNORE upsert retry
                values.put(NAME, trimmedName);
                long newId = db.insertWithOnConflict(EQUIPMENT, null, values, SQLiteDatabase.CONFLICT_IGNORE);
                if (newId == -1L && trimmedStravaId != null) {
                    values.remove(NAME);
                    db.update(EQUIPMENT, values, STRAVA_ID + "=?", new String[]{trimmedStravaId});
                    resultId = getIdFromStravaId(db, trimmedStravaId);
                } else {
                    resultId = newId;
                }
                if (DEBUG) Log.i(TAG, "addOrUpdateStravaGear resolved id: " + resultId + " for stravaId: " + trimmedStravaId);
            }

            db.setTransactionSuccessful();
            return resultId;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Inserts new equipment and its linked sensors.
     * @return The ID of the newly created equipment.
     */
    public long addEquipment(String name, int frameType, List<Long> linkedDeviceIds) {
        return addEquipment(name, frameType, linkedDeviceIds, null);
    }

    /**
     * Atomically inserts new equipment alongside linked sensors and optional wheel mounting positions
     * (`REQ-SEN-035.3`).
     */
    public long addEquipment(
            String name,
            int frameType,
            List<Long> linkedDeviceIds,
            @Nullable java.util.Map<Long, WheelPosition> wheelPositions
    ) {
        if (DEBUG) Log.i(TAG, "addEquipment: " + name + ", " + frameType + ", " + linkedDeviceIds);

        SQLiteDatabase db = this.getWritableDatabase();
        long newId = -1;

        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put(NAME, name);
            values.put(FRAME_TYPE, frameType);
            if (frameType > 0 && frameType <= 4) {  // indeed a bike
                values.put(SPORT_TYPE, BSportType.BIKE.name());
            } else if (frameType == 0) {  // not a bike
                values.put(SPORT_TYPE, BSportType.RUN.name());
            } else {
                values.put(SPORT_TYPE, BSportType.UNKNOWN.name());
            }
            // Strava IDs would be null/empty for new local items

            newId = db.insert(EQUIPMENT, null, values);

            if (newId != -1 && linkedDeviceIds != null) {
                for (Long deviceId : linkedDeviceIds) {
                    ContentValues linkValues = new ContentValues();
                    linkValues.put(EQUIPMENT_ID, newId);
                    linkValues.put(ANT_DEVICE_ID, deviceId);
                    WheelPosition pos = (wheelPositions != null) ? wheelPositions.get(deviceId) : null;
                    linkValues.put(WHEEL_POSITION, pos != null ? pos.name() : WheelPosition.UNSPECIFIED.name());
                    db.insertWithOnConflict(LINKS, null, linkValues, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (newId != -1) {
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(null);
        }
        if (DEBUG) Log.i(TAG, "added equipment with id: " + newId);
        return newId;
    }

    @Override
    public void onCreate(@NonNull SQLiteDatabase db) {
        db.execSQL(CREATE_EQUIPMENT_TABLE);
        db.execSQL(CREATE_LINKS_TABLE);
        db.execSQL(CREATE_WHEEL_CIRCUMFERENCE_HISTORY_TABLE);
        db.execSQL(CREATE_INDEX_LINKS_UNIQUE);
        db.execSQL(CREATE_INDEX_STRAVA_ID_UNIQUE);
        FootPodCalibrationStore.createSchema(db);

        if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_EQUIPMENT_TABLE);
        if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_LINKS_TABLE);
        if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_WHEEL_CIRCUMFERENCE_HISTORY_TABLE);
    }

    @Override
    public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            SqliteSchemaUtils.addColumnIfNotExists(db, EQUIPMENT, RETIRED, "INTEGER", "0");
        }
        if (oldVersion < 3 && mContext != null) {
            // REQ-STB-048.3: Defer cross-DB duplicate equipment reconciliation off onUpgrade to DatabaseBackfillManager.
            DatabaseBackfillManager.markEquipmentReconciliationRequired(mContext);
            mDispatchReconciliationOnOpen.set(true);
        }
        if (oldVersion < 4) {
            SqliteSchemaUtils.addColumnIfNotExists(db, LINKS, WHEEL_POSITION, "text", "'UNSPECIFIED'");
        }
        if (oldVersion < 5) db.execSQL(CREATE_WHEEL_CIRCUMFERENCE_HISTORY_TABLE);
        if (oldVersion < 6) {
            // 1. Deduplicate Links(EquipmentId, ANTDeviceId) preferring non-UNSPECIFIED wheel_position then latest rowid (API 26+ SQLite 3.19)
            db.execSQL("DELETE FROM " + LINKS + " WHERE rowid NOT IN ("
                    + "SELECT COALESCE(MAX(CASE WHEN " + WHEEL_POSITION + " IS NOT NULL AND " + WHEEL_POSITION + " != '' AND "
                    + WHEEL_POSITION + " != 'UNSPECIFIED' THEN rowid END), MAX(rowid)) FROM " + LINKS
                    + " GROUP BY " + EQUIPMENT_ID + ", " + ANT_DEVICE_ID + ")");
            db.execSQL(CREATE_INDEX_LINKS_UNIQUE);
            // 2. Trim/null whitespace StravaId values, then deduplicate exact non-empty StravaId keeping lowest _id
            db.execSQL("UPDATE " + EQUIPMENT + " SET " + STRAVA_ID + " = NULLIF(TRIM(" + STRAVA_ID + "), '') WHERE " + STRAVA_ID + " IS NOT NULL");
            db.execSQL("UPDATE " + EQUIPMENT + " SET " + STRAVA_ID + " = NULL WHERE " + STRAVA_ID + " IS NOT NULL AND TRIM(" + STRAVA_ID + ") != '' "
                    + "AND " + C_ID + " NOT IN (SELECT MIN(" + C_ID + ") FROM " + EQUIPMENT
                    + " WHERE " + STRAVA_ID + " IS NOT NULL AND TRIM(" + STRAVA_ID + ") != '' GROUP BY " + STRAVA_ID + ")");
            db.execSQL(CREATE_INDEX_STRAVA_ID_UNIQUE);
        }
        if (oldVersion < 7) {
            FootPodCalibrationStore.createSchema(db);
        }
        if (DEBUG) Log.d(TAG, "onUpgraded from " + oldVersion + " to " + newVersion);
    }

    @Override
    public void onOpen(@NonNull SQLiteDatabase db) {
        super.onOpen(db);
        // REQ-STB-048.3: Dispatch first-session off-thread reconciliation post-onUpgrade (passive O(1) no-op otherwise).
        if (mContext != null && !db.isReadOnly() && mDispatchReconciliationOnOpen.compareAndSet(true, false)) {
            DatabaseBackfillManager.reconcileEquipmentDuplicatesAsync(mContext);
        }
    }

    public int reconcileEquipmentDuplicates() {
        return EquipmentReconciliationHelper.reconcileDuplicates(mContext, getWritableDatabase(), null, null);
    }

    /**
     * Unlinks all equipment from Strava by clearing StravaId and StravaName to NULL.
     * Preserves local equipment entities, hardware sensor pairings (LINKS), and sport type links (REQ-EXT-009).
     */
    public int unlinkAllStravaEquipment() {
        if (DEBUG) Log.d(TAG, "unlinkAllStravaEquipment");
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.putNull(STRAVA_ID);
        values.putNull(STRAVA_NAME);
        int updated = db.update(EQUIPMENT, values, null, null);
        if (updated > 0) {
            EquipmentMutationNotifier.notifyEquipmentLinksChanged(null);
        }
        return updated;
    }
}
