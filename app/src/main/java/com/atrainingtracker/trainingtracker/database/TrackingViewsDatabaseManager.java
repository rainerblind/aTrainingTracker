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
import android.database.sqlite.SQLiteOpenHelper;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;

import com.atrainingtracker.banalservice.ActivityType;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;
import com.atrainingtracker.banalservice.filters.FilterData;
import com.atrainingtracker.banalservice.filters.FilterType;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.util.EnumUtils;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;


public class TrackingViewsDatabaseManager extends BaseDatabaseManager<TrackingViewsDatabaseManager.TrackingViewsDbHelper> {
    private static final String TAG = "TrackingViewsDatabaseManager";
    private static final boolean DEBUG = TrainingApplication.getDebug(false);

    // singleton pattern
    private static volatile TrackingViewsDatabaseManager cInstance;

    private static final class RowsSchemaCapabilities {
        final SQLiteDatabase db;
        final int dbVersion;
        final boolean hasShowColumns;
        final boolean hasColWeightColumn;
        final boolean hasGraphColumns;
        final boolean hasGraphColorColumn;

        RowsSchemaCapabilities(
                SQLiteDatabase db,
                int dbVersion,
                boolean hasShowColumns,
                boolean hasColWeightColumn,
                boolean hasGraphColumns,
                boolean hasGraphColorColumn
        ) {
            this.db = db;
            this.dbVersion = dbVersion;
            this.hasShowColumns = hasShowColumns;
            this.hasColWeightColumn = hasColWeightColumn;
            this.hasGraphColumns = hasGraphColumns;
            this.hasGraphColorColumn = hasGraphColorColumn;
        }
    }

    private volatile RowsSchemaCapabilities mCachedRowsSchema;

    private TrackingViewsDatabaseManager(@NonNull Context context) {
        super(new TrackingViewsDbHelper(SqliteConnectionConfig.normalizeApplicationContext(context)));
    }

    @NonNull
    public static TrackingViewsDatabaseManager getInstance(@NonNull Context context) {
        if (cInstance == null) {
            synchronized (TrackingViewsDatabaseManager.class) {
                if (cInstance == null) {
                    cInstance = new TrackingViewsDatabaseManager(context);
                }
            }
        }
        return cInstance;
    }

    @VisibleForTesting
    public static void resetForTesting() {
        TrackingViewsDatabaseManager prev;
        synchronized (TrackingViewsDatabaseManager.class) {
            prev = cInstance;
            cInstance = null;
        }
        if (prev != null) {
            prev.mCachedRowsSchema = null;
            try {
                prev.closeDatabase();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public synchronized void closeDatabase() {
        mCachedRowsSchema = null;
        super.closeDatabase();
    }

    @Override
    public synchronized void setDatabaseForTesting(@Nullable SQLiteDatabase database) {
        mCachedRowsSchema = null;
        super.setDatabaseForTesting(database);
    }

    private static int safeGetVersion(@NonNull SQLiteDatabase db) {
        try {
            return db.getVersion();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private RowsSchemaCapabilities getRowsSchemaCapabilities(@NonNull SQLiteDatabase db) {
        int version = safeGetVersion(db);
        RowsSchemaCapabilities cached = mCachedRowsSchema;
        if (cached != null && cached.db == db && cached.dbVersion == version) {
            return cached;
        }
        java.util.Set<String> cols = SqliteSchemaUtils.getTableColumnNames(db, TrackingViewsDbHelper.ROWS_TABLE);
        RowsSchemaCapabilities fresh = new RowsSchemaCapabilities(
                db,
                version,
                cols.contains(TrackingViewsDbHelper.SHOW_VALUE),
                cols.contains(TrackingViewsDbHelper.COL_WEIGHT),
                cols.contains(TrackingViewsDbHelper.SHOW_GRAPH),
                cols.contains(TrackingViewsDbHelper.GRAPH_COLOR)
        );
        boolean allCapabilitiesPresent = fresh.hasShowColumns
                && fresh.hasColWeightColumn
                && fresh.hasGraphColumns
                && fresh.hasGraphColorColumn;
        if (!cols.isEmpty() && (version > 0 || allCapabilitiesPresent)) {
            mCachedRowsSchema = fresh;
        }
        return fresh;
    }





    public void updateNameOfTabView(long viewId, String name) {
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.NAME, name);

        getDatabase().update(TrackingViewsDbHelper.VIEWS_TABLE,
                values,
                TrackingViewsDbHelper.C_ID + "=?",
                new String[]{viewId + ""});

    }


    ////////////////////////////////////////////////////////////////////////////////////////////////
    // some high level methods
    ////////////////////////////////////////////////////////////////////////////////////////////////

    public void updateSensorView(
            long sensorFieldId,
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,
            FilterType filterType,
            double filterConstant
    ) {
        updateSensorView(
                sensorFieldId,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                true,
                TrackingViewsDbHelper.isBarSupportedSensorType(sensorType)
        );
    }

    public void updateSensorView(
            long sensorFieldId,
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar
    ) {
        updateSensorView(
                sensorFieldId,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                1.0f
        );
    }

    public void updateSensorView(
            long sensorFieldId,
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight
    ) {
        updateSensorView(
                sensorFieldId,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                colWeight,
                false,
                300
        );
    }

    public void updateSensorView(
            long sensorFieldId,
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight,
            boolean showGraph,
            int graphHorizonSeconds
    ) {
        updateSensorView(
                sensorFieldId,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                colWeight,
                showGraph,
                graphHorizonSeconds,
                TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        );
    }

    public void updateSensorView(
            long sensorFieldId,
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight,
            boolean showGraph,
            int graphHorizonSeconds,
            @Nullable String graphColor
    ) {
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.SENSOR_TYPE, sensorType.name());
        values.put(TrackingViewsDbHelper.VIEW_SIZE, viewSize.name());
        if (sourceDeviceId == null || sourceDeviceId < 0) {
            values.putNull(TrackingViewsDbHelper.SOURCE_DEVICE_ID);
        } else {
            values.put(TrackingViewsDbHelper.SOURCE_DEVICE_ID, sourceDeviceId);
        }
        values.put(TrackingViewsDbHelper.FILTER_TYPE, filterType.name());
        values.put(TrackingViewsDbHelper.FILTER_CONSTANT, filterConstant);
        SQLiteDatabase db = getDatabase();
        RowsSchemaCapabilities caps = getRowsSchemaCapabilities(db);
        if (caps.hasShowColumns) {
            values.put(TrackingViewsDbHelper.SHOW_VALUE, showValue ? 1 : 0);
            values.put(TrackingViewsDbHelper.SHOW_BAR, showBar ? 1 : 0);
        }
        if (caps.hasColWeightColumn) {
            values.put(TrackingViewsDbHelper.COL_WEIGHT, colWeight > 0f ? colWeight : 1.0f);
        }
        if (caps.hasGraphColumns) {
            values.put(TrackingViewsDbHelper.SHOW_GRAPH, showGraph ? 1 : 0);
            values.put(TrackingViewsDbHelper.GRAPH_HORIZON_S, graphHorizonSeconds);
        }
        if (caps.hasGraphColorColumn) {
            values.put(TrackingViewsDbHelper.GRAPH_COLOR, graphColor != null ? graphColor : TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR);
        }

        db.update(TrackingViewsDbHelper.ROWS_TABLE,
                values,
                TrackingViewsDbHelper.ROW_ID + "=?",
                new String[]{sensorFieldId + ""});
    }

    public void updateColWeight(long sensorFieldId, float colWeight) {
        if (sensorFieldId <= 0) return;
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.COL_WEIGHT, colWeight > 0f ? colWeight : 1.0f);
        getDatabase().update(TrackingViewsDbHelper.ROWS_TABLE, values,
                TrackingViewsDbHelper.ROW_ID + "=?", new String[]{Long.toString(sensorFieldId)});
    }

    public void updateRowSplit(long tabViewId, int rowNr, float leftWeight, float rightWeight) {
        if (tabViewId <= 0 || rowNr < 1) return;
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            ContentValues valLeft = new ContentValues();
            valLeft.put(TrackingViewsDbHelper.COL_WEIGHT, leftWeight > 0f ? leftWeight : 1.0f);
            db.update(TrackingViewsDbHelper.ROWS_TABLE, valLeft,
                    TrackingViewsDbHelper.VIEW_ID + "=? AND " + TrackingViewsDbHelper.ROW_NR + "=? AND " + TrackingViewsDbHelper.COL_NR + "=1",
                    new String[]{Long.toString(tabViewId), Integer.toString(rowNr)});

            ContentValues valRight = new ContentValues();
            valRight.put(TrackingViewsDbHelper.COL_WEIGHT, rightWeight > 0f ? rightWeight : 1.0f);
            db.update(TrackingViewsDbHelper.ROWS_TABLE, valRight,
                    TrackingViewsDbHelper.VIEW_ID + "=? AND " + TrackingViewsDbHelper.ROW_NR + "=? AND " + TrackingViewsDbHelper.COL_NR + "=2",
                    new String[]{Long.toString(tabViewId), Integer.toString(rowNr)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void insertSensorFieldAt(
            long tabViewId,
            int rowNr,
            int colNr,                        // -1 means new row
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,    // null means none = best
            FilterType filterType,
            double filterConstant) {
        insertSensorFieldAt(
                tabViewId,
                rowNr,
                colNr,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                true,
                TrackingViewsDbHelper.isBarSupportedSensorType(sensorType)
        );
    }

    public void insertSensorFieldAt(
            long tabViewId,
            int rowNr,
            int colNr,                        // -1 means new row
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,    // null means none = best
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar) {
        insertSensorFieldAt(
                tabViewId,
                rowNr,
                colNr,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                1.0f
        );
    }

    public void insertSensorFieldAt(
            long tabViewId,
            int rowNr,
            int colNr,                        // -1 means new row
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,    // null means none = best
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight) {
        insertSensorFieldAt(
                tabViewId,
                rowNr,
                colNr,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                colWeight,
                false,
                300
        );
    }

    public void insertSensorFieldAt(
            long tabViewId,
            int rowNr,
            int colNr,                        // -1 means new row
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,    // null means none = best
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight,
            boolean showGraph,
            int graphHorizonSeconds) {
        insertSensorFieldAt(
                tabViewId,
                rowNr,
                colNr,
                sensorType,
                viewSize,
                sourceDeviceId,
                filterType,
                filterConstant,
                showValue,
                showBar,
                colWeight,
                showGraph,
                graphHorizonSeconds,
                TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR
        );
    }

    public void insertSensorFieldAt(
            long tabViewId,
            int rowNr,
            int colNr,                        // -1 means new row
            SensorType sensorType,
            ViewSize viewSize,
            @Nullable Long sourceDeviceId,    // null means none = best
            FilterType filterType,
            double filterConstant,
            boolean showValue,
            boolean showBar,
            float colWeight,
            boolean showGraph,
            int graphHorizonSeconds,
            @Nullable String graphColor) {

        if (tabViewId <= 0 || rowNr < 1) {
            Log.w(TAG, "Invalid parameters for insertSensorFieldAt: tabViewId=" + tabViewId + ", rowNr=" + rowNr);
            return;
        }

        if (DEBUG) {
            Log.i(TAG, "insertSensorFieldAt(" + tabViewId + ", " + rowNr + ", " + colNr + ", " + sensorType.name() + ")");
        }

        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            if (colNr == -1) {  // new row -> add 1 to all rows with a larger rowNr
                String shiftRowsSql = "UPDATE " + TrackingViewsDbHelper.ROWS_TABLE +
                        " SET " + TrackingViewsDbHelper.ROW_NR + "=" + TrackingViewsDbHelper.ROW_NR + "+1" +
                        " WHERE " + TrackingViewsDbHelper.VIEW_ID + "=?" +
                        " AND " + TrackingViewsDbHelper.ROW_NR + " >= ?";
                db.execSQL(shiftRowsSql, new Object[]{tabViewId, rowNr});

                // Shift section dividers at or below rowNr down by 1 without UNIQUE(ViewId, RowNr) collisions (REQ-UI-411.2, REQ-STB-064.5)
                TrackingViewsGridMutationHelper.shiftSectionDividersCollisionSafe(db, tabViewId, ">= ?", rowNr, 1);

                colNr = 1;  // now, that this row is freed, we can give the colNr the correct value.
            } else {  // new col -> add 1 to all cols with a larger colNr and the same rowNr
                String shiftColsSql = "UPDATE " + TrackingViewsDbHelper.ROWS_TABLE +
                        " SET " + TrackingViewsDbHelper.COL_NR + "=" + TrackingViewsDbHelper.COL_NR + "+1" +
                        " WHERE " + TrackingViewsDbHelper.VIEW_ID + "=?" +
                        " AND " + TrackingViewsDbHelper.COL_NR + " >= ? AND " + TrackingViewsDbHelper.ROW_NR + "=?";
                db.execSQL(shiftColsSql, new Object[]{tabViewId, colNr, rowNr});
            }

            ContentValues values = new ContentValues();
            values.put(TrackingViewsDbHelper.VIEW_ID, tabViewId);
            values.put(TrackingViewsDbHelper.ROW_NR, rowNr);
            values.put(TrackingViewsDbHelper.COL_NR, colNr);
            values.put(TrackingViewsDbHelper.SENSOR_TYPE, sensorType.name());
            values.put(TrackingViewsDbHelper.VIEW_SIZE, viewSize.name());
            if (sourceDeviceId != null && sourceDeviceId >= 0) {
                values.put(TrackingViewsDbHelper.SOURCE_DEVICE_ID, sourceDeviceId);
            }
            values.put(TrackingViewsDbHelper.FILTER_TYPE, filterType.name());
            values.put(TrackingViewsDbHelper.FILTER_CONSTANT, filterConstant);
            RowsSchemaCapabilities caps = getRowsSchemaCapabilities(db);
            if (caps.hasShowColumns) {
                values.put(TrackingViewsDbHelper.SHOW_VALUE, showValue ? 1 : 0);
                values.put(TrackingViewsDbHelper.SHOW_BAR, showBar ? 1 : 0);
            }
            if (caps.hasColWeightColumn) {
                values.put(TrackingViewsDbHelper.COL_WEIGHT, colWeight > 0f ? colWeight : 1.0f);
            }
            if (caps.hasGraphColumns) {
                values.put(TrackingViewsDbHelper.SHOW_GRAPH, showGraph ? 1 : 0);
                values.put(TrackingViewsDbHelper.GRAPH_HORIZON_S, graphHorizonSeconds);
            }
            if (caps.hasGraphColorColumn) {
                values.put(TrackingViewsDbHelper.GRAPH_COLOR, graphColor != null ? graphColor : TrackingViewsDbHelper.DEFAULT_GRAPH_COLOR);
            }

            db.insertOrThrow(TrackingViewsDbHelper.ROWS_TABLE, null, values);

            // Normalize grid coordinates and synchronize section dividers (REQ-UI-413.5)
            normalizeGrid(db, tabViewId);

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }


    protected void updateBoolean(long viewId, String ID, boolean value) {
        ContentValues values = new ContentValues();
        values.put(ID, value ? 1 : 0);

        getDatabase().update(TrackingViewsDbHelper.VIEWS_TABLE,
                values,
                TrackingViewsDbHelper.C_ID + "=?",
                new String[]{viewId + ""});
    }

    public void updateShowMap(long viewId, boolean showMap) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_MAP, showMap);
    }

    public void updateShowLapButton(long viewId, boolean showLapButton) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_LAP_BUTTON, showLapButton);
    }

    public void updateShowLiveSegments(long viewId, boolean showLiveSegments) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS, showLiveSegments);
    }

    public void updateShowElevationProfile(long viewId, boolean showElevationProfile) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE, showElevationProfile);
    }

    public void updateShowLiveClimbs(long viewId, boolean showLiveClimbs) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_LIVE_CLIMBS, showLiveClimbs);
    }

    public void updateShowNavigationHints(long viewId, boolean showNavigationHints) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS, showNavigationHints);
    }

    public void updateShowBikeBell(long viewId, boolean showBikeBell) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_BIKE_BELL, showBikeBell);
    }

    public void updateShowMmpCurve(long viewId, boolean showMmpCurve) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_MMP_CURVE, showMmpCurve);
    }

    public void updateShowRadarLight(long viewId, boolean showRadarLight) {
        updateBoolean(viewId, TrackingViewsDbHelper.SHOW_RADAR_LIGHT, showRadarLight);
    }

    public void updateElevationProfileScope(long viewId, int scope) {
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.ELEVATION_PROFILE_SCOPE, scope);
        SQLiteDatabase db = getDatabase();
        db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, TrackingViewsDbHelper.C_ID + "=?", new String[]{Long.toString(viewId)});
    }

    public void updateElevationProfileLookahead(long viewId, int lookaheadMeters) {
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.ELEVATION_PROFILE_LOOKAHEAD, lookaheadMeters);
        SQLiteDatabase db = getDatabase();
        db.update(TrackingViewsDbHelper.VIEWS_TABLE, values, TrackingViewsDbHelper.C_ID + "=?", new String[]{Long.toString(viewId)});
    }

    public void deleteSensorField(long sensorFieldId) {
        if (DEBUG) Log.i(TAG, "deleteSensorField(" + sensorFieldId + ")");

        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            Long tabViewId;
            try (Cursor cursor = db.query(TrackingViewsDbHelper.ROWS_TABLE,
                    new String[]{TrackingViewsDbHelper.VIEW_ID},
                    TrackingViewsDbHelper.ROW_ID + "=?",
                    new String[]{String.valueOf(sensorFieldId)}, null, null, null)) {
                tabViewId = CursorUtils.mapFirst(cursor, c -> c.getLong(0));
            }

            db.delete(TrackingViewsDbHelper.ROWS_TABLE,
                    TrackingViewsDbHelper.ROW_ID + "=?", // note that due to historic reasons, whe ID of a sensor field is called ROW_ID :(
                    new String[]{String.valueOf(sensorFieldId)});

            if (tabViewId != null) {
                normalizeGrid(db, tabViewId);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Atomically swaps the grid coordinates (RowNr, ColNr) of two sensor fields (REQ-UI-200).
     */
    public void swapSensorFields(long fieldIdA, long fieldIdB) {
        if (fieldIdA == fieldIdB) {
            return;
        }
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            int rowA;
            int colA;
            int rowB;
            int colB;
            try (Cursor cursorA = db.query(TrackingViewsDbHelper.ROWS_TABLE,
                    new String[]{TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.COL_NR},
                    TrackingViewsDbHelper.ROW_ID + "=?",
                    new String[]{String.valueOf(fieldIdA)}, null, null, null);
                 Cursor cursorB = db.query(TrackingViewsDbHelper.ROWS_TABLE,
                    new String[]{TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.COL_NR},
                    TrackingViewsDbHelper.ROW_ID + "=?",
                    new String[]{String.valueOf(fieldIdB)}, null, null, null)) {

                if (cursorA != null && cursorB != null && cursorA.moveToFirst() && cursorB.moveToFirst()) {
                    rowA = cursorA.getInt(0);
                    colA = cursorA.getInt(1);
                    rowB = cursorB.getInt(0);
                    colB = cursorB.getInt(1);
                } else {
                    return;
                }
            }

            ContentValues valA = new ContentValues();
            valA.put(TrackingViewsDbHelper.ROW_NR, rowB);
            valA.put(TrackingViewsDbHelper.COL_NR, colB);
            db.update(TrackingViewsDbHelper.ROWS_TABLE, valA,
                    TrackingViewsDbHelper.ROW_ID + "=?",
                    new String[]{String.valueOf(fieldIdA)});

            ContentValues valB = new ContentValues();
            valB.put(TrackingViewsDbHelper.ROW_NR, rowA);
            valB.put(TrackingViewsDbHelper.COL_NR, colA);
            db.update(TrackingViewsDbHelper.ROWS_TABLE, valB,
                    TrackingViewsDbHelper.ROW_ID + "=?",
                    new String[]{String.valueOf(fieldIdB)});

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Repositions a sensor field to a designated target row and column slot,
     * compacting the origin row, adjusting row/column indices, and normalizing the grid (REQ-UI-200).
     *
     * @param sensorFieldId The ID of the sensor field to move.
     * @param targetRow The target row number.
     * @param targetCol The target column number, or -1 to create a new row at targetRow.
     */
    public void moveSensorField(long sensorFieldId, int targetRow, int targetCol) {
        TrackingViewsGridMutationHelper.moveSensorField(getDatabase(), sensorFieldId, targetRow, targetCol);
    }

    /**
     * Normalizes the rows and columns for a given tabViewId to ensure contiguous 1..N indices with zero gaps.
     */
    public void normalizeGrid(long tabViewId) {
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            TrackingViewsGridMutationHelper.normalizeGrid(db, tabViewId);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void normalizeGrid(SQLiteDatabase db, long tabViewId) {
        TrackingViewsGridMutationHelper.normalizeGrid(db, tabViewId);
    }

    @NonNull
    public ActivityType getActivityTypeForTab(long tabViewId) {
        return getActivityTypeForTab(getDatabase(), tabViewId);
    }

    private ActivityType getActivityTypeForTab(@NonNull SQLiteDatabase db, long tabViewId) {
        try (Cursor cursor = db.query(TrackingViewsDbHelper.VIEWS_TABLE,
                null,
                TrackingViewsDbHelper.C_ID + "=?",
                new String[]{String.valueOf(tabViewId)},
                null,
                null,
                null)) {
            ActivityType result = CursorUtils.mapFirst(cursor, c -> {
                int colIdx = c.getColumnIndex(TrackingViewsDbHelper.ACTIVITY_TYPE);
                return colIdx != -1 ? EnumUtils.safeValueOf(ActivityType.class, c.getString(colIdx), ActivityType.getDefaultActivityType(), TAG) : ActivityType.getDefaultActivityType();
            });
            return result != null ? result : ActivityType.getDefaultActivityType();
        }
    }

    public int getLayoutNr(long viewId) {
        try (Cursor cursor = getDatabase().query(TrackingViewsDbHelper.VIEWS_TABLE,
                null,
                TrackingViewsDbHelper.C_ID + "=?",
                new String[]{viewId + ""},
                null,
                null,
                null)) {
            Integer layoutNr = CursorUtils.mapFirst(cursor, c -> {
                int colIdx = c.getColumnIndex(TrackingViewsDbHelper.LAYOUT_NR);
                return colIdx != -1 ? c.getInt(colIdx) : -1;
            });
            return layoutNr != null ? layoutNr : -1;
        }
    }

    public void deleteTabView(long viewId) {
        TrackingViewsGridMutationHelper.deleteTabView(getDatabase(), viewId);
    }

    public void addEmptyTabView(long viewId, boolean addAfterLayout) {
        TrackingViewsGridMutationHelper.addEmptyTabView(getDatabase(), viewId, addAfterLayout);
    }

    /**
     * Reorders a tab view within its associated ActivityType by swapping it with its adjacent neighbor (REQ-UI-440.2).
     * Re-indexes all tabs for that ActivityType to sequential LAYOUT_NR values (1..N) within an atomic transaction.
     *
     * @param viewId The ID of the tab to move.
     * @param moveLeft True to move towards the start (lower index/layoutNr), false to move towards the end.
     * @return The new zero-based index of the moved tab within its ActivityType, or the unchanged index if boundary reached.
     */
    @WorkerThread
    public int moveTabView(long viewId, boolean moveLeft) {
        return TrackingViewsGridMutationHelper.moveTabView(getDatabase(), viewId, moveLeft);
    }

    /**
     * Deep-copies an existing tab view (including all its sensor fields in ROWS_TABLE
     * and all its section dividers in SECTION_DIVIDERS_TABLE) to one or more target ActivityType profiles.
     * Appends the new tab at the end of each target profile's layout list (layoutNr = max(layoutNr) + 1).
     * Executes atomically inside a SQLite transaction (REQ-UI-439.3, REQ-STB-060.4.1).
     *
     * @param sourceViewId The ID of the tab view in VIEWS_TABLE to clone.
     * @param targetTypes  The list of target ActivityType profiles to copy into.
     * @return List of newly generated view IDs in VIEWS_TABLE.
     */
    @WorkerThread
    @NonNull
    public List<Long> copyTabViewToActivityTypes(long sourceViewId, @NonNull List<ActivityType> targetTypes) {
        return TrackingViewsGridMutationHelper.copyTabViewToActivityTypes(getDatabase(), sourceViewId, targetTypes);
    }



    /** Pure persistence record for a row in {@link TrackingViewsDbHelper#VIEWS_TABLE} (`REQ-DAT-058.2`). */
    public record TrackingViewRecord(
            long tabViewId,
            @NonNull String rawName,
            boolean showMap,
            boolean showLapButton,
            boolean showLiveSegments,
            boolean showElevationProfile,
            boolean showLiveClimbs,
            boolean showNavigationHints,
            int elevationProfileScopeDbValue,
            int elevationProfileLookahead,
            boolean showBikeBell,
            boolean showMmpCurve,
            boolean showRadarLight
    ) {
    }

    /** Pure persistence record for a row in {@link TrackingViewsDbHelper#ROWS_TABLE} (`REQ-DAT-058.2`). */
    public record SensorFieldRecord(
            long sensorFieldId,
            int rowNr,
            int colNr,
            @NonNull ViewSize viewSize,
            @NonNull SensorType sensorType,
            @NonNull FilterType filterType,
            double filterConstant,
            long sourceDeviceId,
            boolean showValue,
            boolean showBar,
            boolean showGraph,
            int graphHorizonSeconds,
            float colWeight,
            @NonNull String graphColor
    ) {
    }

    @WorkerThread
    @Nullable
    public TrackingViewRecord getTrackingView(long tabViewId) {
        return TrackingViewsQueryHelper.getTrackingView(getDatabase(), tabViewId);
    }

    @WorkerThread
    @NonNull
    public List<TrackingViewRecord> getTrackingViews(@NonNull ActivityType activityType) {
        return TrackingViewsQueryHelper.getTrackingViews(getDatabase(), activityType);
    }

    @WorkerThread
    @NonNull
    public List<SensorFieldRecord> getSensorFieldRecordsForView(long tabViewId) {
        return TrackingViewsQueryHelper.getSensorFieldRecordsForView(getDatabase(), tabViewId);
    }

    @WorkerThread
    @Nullable
    public SensorFieldRecord getSensorFieldRecord(long sensorFieldId) {
        return TrackingViewsQueryHelper.getSensorFieldRecord(getDatabase(), sensorFieldId);
    }

    @WorkerThread
    public boolean hasAnyViewWithMmpCurve() {
        return TrackingViewsQueryHelper.hasAnyViewWithMmpCurve(getDatabase());
    }

    // TODO: create own helper class instad of passing a database manager.
    @NonNull
    public List<FilterData> getAllFilterData(DevicesDatabaseManager devicesDatabaseManager) {
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(TrackingViewsDbHelper.ROWS_TABLE,  // get cursor with all rows.  This is necessary, because the view and sport type and ... might change
                null,
                null,
                null,
                null, null, null)) {
            List<FilterData> rawList = CursorUtils.mapList(cursor, c -> {
                int sensorTypeIdx = c.getColumnIndex(TrackingViewsDbHelper.SENSOR_TYPE);
                String sensorTypeStr = sensorTypeIdx != -1 ? c.getString(sensorTypeIdx) : null;
                SensorType sensorType = EnumUtils.safeValueOf(SensorType.class, sensorTypeStr, SensorType.TIME_ACTIVE, TAG);

                int sourceDeviceIdx = c.getColumnIndex(TrackingViewsDbHelper.SOURCE_DEVICE_ID);
                int sourceDeviceId = sourceDeviceIdx != -1 ? c.getInt(sourceDeviceIdx) : -1;
                long normalizedDeviceId = sourceDeviceId > 0 ? sourceDeviceId : -1L;

                int filterTypeIdx = c.getColumnIndex(TrackingViewsDbHelper.FILTER_TYPE);
                String filterTypeStr = filterTypeIdx != -1 ? c.getString(filterTypeIdx) : null;
                FilterType filterType = EnumUtils.safeValueOf(FilterType.class, filterTypeStr, FilterType.INSTANTANEOUS, TAG);

                int filterConstIdx = c.getColumnIndex(TrackingViewsDbHelper.FILTER_CONSTANT);
                double filterConstant = filterConstIdx != -1 ? c.getDouble(filterConstIdx) : 1.0;

                return new FilterData(null, sensorType, filterType, filterConstant, normalizedDeviceId);
            });
            boolean hasPinnedDevice = false;
            for (FilterData fd : rawList) {
                if (fd.deviceId > 0L) {
                    hasPinnedDevice = true;
                    break;
                }
            }
            if (!hasPinnedDevice || devicesDatabaseManager == null) {
                return rawList;
            }
            Map<Long, String> deviceNames = devicesDatabaseManager.getAllDeviceNames();
            List<FilterData> resolved = new ArrayList<>(rawList.size());
            for (FilterData fd : rawList) {
                String deviceName = fd.deviceId > 0L ? deviceNames.get(fd.deviceId) : null;
                resolved.add(new FilterData(deviceName, fd.sensorType, fd.filterType, fd.filterConstant, fd.deviceId));
            }
            return resolved;
        }
    }


    /**
     * Non-destructively ensures the dedicated Power tab exists for {@link ActivityType#BIKE_POWER}
     * without overwriting or deleting existing user-customized tracking tabs (REQ-UI-409.2).
     */
    public void ensurePowerTabExistsForBikePower() {
        mDbHelper.ensurePowerTabExistsForBikePower(getDatabase());
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////
    // Section Dividers (REQ-UI-411)
    ////////////////////////////////////////////////////////////////////////////////////////////////

    public record SectionDividerData(long id, long viewId, int rowNr, @Nullable String title) {
    }

    @NonNull
    public List<SectionDividerData> getSectionDividers(long tabViewId) {
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(
                TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                new String[]{TrackingViewsDbHelper.C_ID, TrackingViewsDbHelper.VIEW_ID, TrackingViewsDbHelper.ROW_NR, TrackingViewsDbHelper.TITLE},
                TrackingViewsDbHelper.VIEW_ID + "=?",
                new String[]{String.valueOf(tabViewId)},
                null, null, TrackingViewsDbHelper.ROW_NR + " ASC")) {
            return CursorUtils.mapList(cursor, c -> {
                long id = c.getLong(0);
                long viewId = c.getLong(1);
                int rowNr = c.getInt(2);
                String title = c.isNull(3) ? null : c.getString(3);
                return new SectionDividerData(id, viewId, rowNr, title);
            });
        }
    }

    public void setSectionDivider(long viewId, int rowNr, @Nullable String title) {
        ContentValues values = new ContentValues();
        values.put(TrackingViewsDbHelper.VIEW_ID, viewId);
        values.put(TrackingViewsDbHelper.ROW_NR, rowNr);
        if (title != null && !title.trim().isEmpty()) {
            values.put(TrackingViewsDbHelper.TITLE, title.trim());
        } else {
            values.putNull(TrackingViewsDbHelper.TITLE);
        }
        getDatabase().insertWithOnConflict(
                TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
        );
    }

    public void deleteSectionDivider(long viewId, int rowNr) {
        getDatabase().delete(
                TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                TrackingViewsDbHelper.VIEW_ID + "=? AND " + TrackingViewsDbHelper.ROW_NR + "=?",
                new String[]{String.valueOf(viewId), String.valueOf(rowNr)}
        );
    }

    public void deleteSectionDividersForView(long viewId) {
        getDatabase().delete(
                TrackingViewsDbHelper.SECTION_DIVIDERS_TABLE,
                TrackingViewsDbHelper.VIEW_ID + "=?",
                new String[]{String.valueOf(viewId)}
        );
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////

    public static class TrackingViewsDbHelper extends SQLiteOpenHelper {
        public static final String DB_NAME = "FlexibleGenericView.db";
        // private static final boolean DEBUG = true;
        // public static final int DB_VERSION = 2;    // upgraded to version 2 at 16.2.2016
        // public static final int DB_VERSION = 3;       // upgraded to version 3 at 2.3.2016
        // public static final int DB_VERSION = 4;       // upgraded to version 4 at 3.1.2017
        // public static final int DB_VERSION = 5;       // upgraded to version 5 at 14.03.2018
        // public static final int DB_VERSION = 6;       // upgraded to version 6 at 17.04.2018
        // public static final int DB_VERSION = 7;       // upgraded to version 7 at 15.10.2019
        // public version 8 at 25.02.2026
        // public static final int DB_VERSION = 9;  // upgraded to version 9 at 12.04.2026: Adding Live Segments
        // public static final int DB_VERSION = 10; // upgraded to version 10 at 08.06.2026: Adding Elevation Profile
        // public static final int DB_VERSION = 11; // upgraded to version 11 at 03.10.2026: Repair missing ViewSize defaults in rows
        // public static final int DB_VERSION = 12; // upgraded to version 12 at 06.10.2026: Adding Live Climbs & Navigation Hints (ATT-2360)
        // public static final int DB_VERSION = 13; // upgraded to version 13 at 13.10.2026: Adding Elevation Profile Scope & Lookahead (ATT-3317)
        // public static final int DB_VERSION = 14; // upgraded to version 14 at 18.10.2026: Adding Section Dividers Table (ATT-4055)
        // public static final int DB_VERSION = 16; // upgraded to version 16 at 01.11.2026: Adding ShowValue and ShowBar columns to LayoutRowsTable (ATT-4841)
        // public static final int DB_VERSION = 17; // upgraded to version 17 at 01.11.2026: Adding ColWeight column to LayoutRowsTable (ATT-4861)
        // public static final int DB_VERSION = 18; // upgraded to version 18 at 01.11.2026: Sport-dependent bar gating & upgrade migration (ATT-4927)
        // public static final int DB_VERSION = 19; // upgraded to version 19 at 10.11.2026: Configurable live sparkline graph tiles & time horizon (ATT-1294)
        // public static final int DB_VERSION = 20; // upgraded to version 20 at 11.11.2026: Adding Live MMP Curve to Cockpit tracking layouts (ATT-6688)
        // public static final int DB_VERSION = 21; // upgraded to version 21 at 15.11.2026: Adding ShowRadarLight column to ViewsTable (ATT-7972)
        public static final int DB_VERSION = 22; // upgraded to version 22 at 16.11.2026: Adding GraphColor column to LayoutRowsTable (ATT-7760)
        public static final String VIEWS_TABLE = "ViewsTable";                // the table for the different 'tabs'
        public static final String ROWS_TABLE = "LayoutRowsTable";            // the table for the sensor fields within each tab
        public static final String SECTION_DIVIDERS_TABLE = "SectionDividersTable"; // new in version 14 (ATT-4055)
        public static final String C_ID = BaseColumns._ID;
        public static final String VIEW_ID = "ViewId";                        // for each sensor field, the id of the tab where it is embedded
        public static final String ROW_ID = "RowId";                          // the ID of each sensor field.  Due to historic reasons, the name is misleading.
        public static final String TITLE = "Title";                           // new in version 14: optional title for section divider
        // new in version 4
        public static final String ROW_NR = "RowNr";
        public static final String COL_NR = "ColNr";
        // public static final String SPORT_TYPE    = "ActivityType";
        // public static final String SENSOR_BITS   = "SensorBits";
        public static final String ACTIVITY_TYPE = "ActivityType";
        public static final String NAME = "Name";
        public static final String LAYOUT_NR = "LayoutNr";       // for each ActivityType, we might have different views/activities/layouts
        @Deprecated
        public static final String NEXT_POSITION = "NextPosition";   // this value is needed when a new row is added, never ever used
        public static final String SHOW_LAP_BUTTON = "ShowLapButton";
        public static final String SHOW_MAP = "ShowMap";
        // public static final String VIEW_ID       = "ViewID";
        public static final String SENSOR_TYPE = "SensorType";
        public static final String TEXT_SIZE = "TextSize";        // no longer needed in version 8
        public static final String VIEW_SIZE = "ViewSize";        // new in version 8
        public static final String SOURCE_DEVICE_ID = "SourceDeviceId";  // new in version 5
        public static final String FILTER_TYPE = "FilterType";      // new in version 6
        public static final String FILTER_CONSTANT = "FilterConstant";  // new in version 6  // TODO: add and use these
        public static final String SHOW_VALUE = "ShowValue";      // new in version 16 (ATT-4841)
        public static final String SHOW_BAR = "ShowBar";          // new in version 16 (ATT-4841)
        public static final String COL_WEIGHT = "ColWeight";      // new in version 17 (ATT-4861)
        public static final String SHOW_GRAPH = "ShowGraph";      // new in version 19 (ATT-1294)
        public static final String GRAPH_HORIZON_S = "GraphHorizonS"; // new in version 19 (ATT-1294)
        public static final String GRAPH_COLOR = "GraphColor"; // new in version 22 (ATT-7760)
        public static final String DEFAULT_GRAPH_COLOR = "GLOBAL_DEFAULT";
        public static final String DYNAMIC_ZONE_GRAPH_COLOR = "DYNAMIC_ZONE";
        // protected static final int SMALL = 20;                 removed in version 8
        // protected static final int MEDIUM = 25;                removed in version 8
        // protected static final int LARGE = 30;                 removed in version 8
        // protected static final int HUGE = 40;                  removed in version 8

        // new in V7 -> fullscreen and day/night
        protected static final String FULL_SCREEN = "FullScreen";        // currently, not used.
        protected static final String SYSTEM_SETTING = "SystemSetting";  // no longer supported
        protected static final String DAY = "Day";                       // no longer supported
        protected static final String NIGHT = "Night";                   // no longer supported

        // new in V9 -> Live Segments
        public static final String SHOW_LIVE_SEGMENTS = "ShowLiveSegments";
        // new in V10 -> Elevation Profile
        public static final String SHOW_ELEVATION_PROFILE = "ShowElevationProfile";
        // new in V12 -> Live Climbs & Navigation Hints (ATT-2360)
        public static final String SHOW_LIVE_CLIMBS = "ShowLiveClimbs";
        public static final String SHOW_NAVIGATION_HINTS = "ShowNavigationHints";
        // new in V13 -> Elevation Profile Scope & Lookahead (ATT-3317)
        public static final String ELEVATION_PROFILE_SCOPE = "ElevationProfileScope";
        public static final String ELEVATION_PROFILE_LOOKAHEAD = "ElevationProfileLookahead";
        // new in V15 -> Show Bike Bell (ATT-4281)
        public static final String SHOW_BIKE_BELL = "ShowBikeBell";
        // new in V20 -> Show MMP Curve (ATT-6688)
        public static final String SHOW_MMP_CURVE = "ShowMmpCurve";
        // new in V21 -> Show Radar Tail Light (ATT-7972)
        public static final String SHOW_RADAR_LIGHT = "ShowRadarLight";

        protected static final String CREATE_VIEWS_TABLE_V21 = "create table " + VIEWS_TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + ACTIVITY_TYPE + " text, "
                + NAME + " text, "
                + LAYOUT_NR + " int, "
                + NEXT_POSITION + " int, "
                + SHOW_LAP_BUTTON + " int, "
                + SHOW_MAP + " int, "
                + FULL_SCREEN + " int, "
                + SYSTEM_SETTING + " int, "
                + DAY + " int, "
                + NIGHT + " int, "
                + SHOW_LIVE_SEGMENTS + " int, "
                + SHOW_ELEVATION_PROFILE + " int, "
                + SHOW_LIVE_CLIMBS + " int DEFAULT 1, "
                + SHOW_NAVIGATION_HINTS + " int DEFAULT 1, "
                + ELEVATION_PROFILE_SCOPE + " int DEFAULT 0, "
                + ELEVATION_PROFILE_LOOKAHEAD + " int DEFAULT 2000, "
                + SHOW_BIKE_BELL + " int DEFAULT 0, "
                + SHOW_MMP_CURVE + " int DEFAULT 0, "
                + SHOW_RADAR_LIGHT + " int DEFAULT 0)";

        protected static final String CREATE_LAYOUTS_TABLE_V22 = "create table " + ROWS_TABLE + " ("
                + ROW_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + VIEW_ID + " int, "
                + ROW_NR + " int, "
                + COL_NR + " int, "
                + SENSOR_TYPE + " text, "
                + TEXT_SIZE + " int, "
                + VIEW_SIZE + " text, "
                + SOURCE_DEVICE_ID + " int, "
                + FILTER_TYPE + " text, "
                + FILTER_CONSTANT + " real, "
                + SHOW_VALUE + " int DEFAULT 1, "
                + SHOW_BAR + " int DEFAULT 0, "
                + COL_WEIGHT + " real DEFAULT 1.0, "
                + SHOW_GRAPH + " int DEFAULT 0, "
                + GRAPH_HORIZON_S + " int DEFAULT 300, "
                + GRAPH_COLOR + " text DEFAULT 'GLOBAL_DEFAULT')";

        protected static final String CREATE_SECTION_DIVIDERS_TABLE_V14 = "CREATE TABLE IF NOT EXISTS "
                + SECTION_DIVIDERS_TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + VIEW_ID + " INTEGER NOT NULL, "
                + ROW_NR + " INTEGER NOT NULL, "
                + TITLE + " TEXT, "
                + "UNIQUE(" + VIEW_ID + ", " + ROW_NR + ") ON CONFLICT REPLACE)";

        private final String TAG = TrackingViewsDbHelper.class.getName();
        private final Context mContext;
        @Nullable
        private V18ZoneDisplayOptions mPreloadedV18Options = null;

        // Constructor
        public TrackingViewsDbHelper(Context context) {
            super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);
            mContext = SqliteConnectionConfig.normalizeApplicationContext(context);
        }

        @Override
        public void onConfigure(@NonNull SQLiteDatabase db) {
            super.onConfigure(db);
            SqliteConnectionConfig.configureConnection(db);
            int currentVersion = db.getVersion();
            if (currentVersion > 0 && currentVersion < 18 && !db.inTransaction()) {
                mPreloadedV18Options = TrackingViewsDbMigrationHelper.loadV18ZoneDisplayOptions(mContext);
            }
        }

        @Override
        public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            SqliteConnectionConfig.throwUnsupportedDowngrade(DB_NAME, oldVersion, newVersion);
        }

        @Override
        public void onCreate(@NonNull SQLiteDatabase db) {
            db.execSQL(CREATE_VIEWS_TABLE_V21);
            db.execSQL(CREATE_LAYOUTS_TABLE_V22);
            db.execSQL(CREATE_SECTION_DIVIDERS_TABLE_V14);

            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_VIEWS_TABLE_V21);
            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_LAYOUTS_TABLE_V22);
            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_SECTION_DIVIDERS_TABLE_V14);

            TrackingViewsDefaultLayoutSeeder.seedDefaults(db, mContext);
        }

        /**
         * Non-destructively ensures the dedicated Power tab exists for {@link ActivityType#BIKE_POWER}
         * by querying {@link #VIEWS_TABLE} first and inserting the Power tab at layoutNr = 2 (shifting
         * subsequent BIKE_POWER layouts up by 1) only if absent (REQ-UI-409.2).
         *
         * @param db Writable SQLite database instance.
         */
        public void ensurePowerTabExistsForBikePower(@NonNull SQLiteDatabase db) {
            TrackingViewsDefaultLayoutSeeder.ensurePowerTabExistsForBikePower(db, mContext);
        }

        /**
         * Backward-compatible overload for seeding default tracking views with live climbs and navigation hints enabled.
         */
        public long addDefaultTab(@NonNull SQLiteDatabase db, @NonNull ActivityType activityType, String name, int layoutNr, boolean showLapButton, boolean showMap, boolean showLiveSegments, List<RowData> rowDataList) {
            return addDefaultTab(db, activityType, name, layoutNr, showLapButton, showMap, showLiveSegments, true, true, rowDataList);
        }

        /**
         * Backward-compatible overload for seeding default tracking views with live climbs and navigation hints enabled.
         */
        public long addDefaultTab(
                @NonNull SQLiteDatabase db,
                @NonNull ActivityType activityType,
                String name,
                int layoutNr,
                boolean showLapButton,
                boolean showMap,
                boolean showLiveSegments,
                boolean showLiveClimbs,
                boolean showNavigationHints,
                List<RowData> rowDataList
        ) {
            boolean isCycling = activityType == ActivityType.BIKE_SPEED_AND_CADENCE || activityType == ActivityType.BIKE_POWER;
            return addDefaultTab(db, activityType, name, layoutNr, showLapButton, showMap, showLiveSegments, showLiveClimbs, showNavigationHints, isCycling, rowDataList);
        }

        public long addDefaultTab(
                @NonNull SQLiteDatabase db,
                @NonNull ActivityType activityType,
                String name,
                int layoutNr,
                boolean showLapButton,
                boolean showMap,
                boolean showLiveSegments,
                boolean showLiveClimbs,
                boolean showNavigationHints,
                boolean showBikeBell,
                List<RowData> rowDataList
        ) {
            boolean isCycling = activityType == ActivityType.BIKE_SPEED_AND_CADENCE || activityType == ActivityType.BIKE_POWER;
            return addDefaultTab(db, activityType, name, layoutNr, showLapButton, showMap, showLiveSegments, showLiveClimbs, showNavigationHints, showBikeBell, isCycling, rowDataList);
        }

        public long addDefaultTab(
                @NonNull SQLiteDatabase db,
                @NonNull ActivityType activityType,
                String name,
                int layoutNr,
                boolean showLapButton,
                boolean showMap,
                boolean showLiveSegments,
                boolean showLiveClimbs,
                boolean showNavigationHints,
                boolean showBikeBell,
                boolean showRadarLight,
                List<RowData> rowDataList
        ) {
            return addDefaultTab(db, activityType, name, layoutNr, showLapButton, showMap, showLiveSegments,
                    showLiveClimbs, showNavigationHints, showBikeBell, showRadarLight, false, rowDataList);
        }

        public long addDefaultTab(
                @NonNull SQLiteDatabase db,
                @NonNull ActivityType activityType,
                String name,
                int layoutNr,
                boolean showLapButton,
                boolean showMap,
                boolean showLiveSegments,
                boolean showLiveClimbs,
                boolean showNavigationHints,
                boolean showBikeBell,
                boolean showRadarLight,
                boolean showMmpCurve,
                List<RowData> rowDataList
        ) {
            return TrackingViewsDefaultLayoutSeeder.addDefaultTab(
                    db, activityType, name, layoutNr, showLapButton, showMap, showLiveSegments,
                    showLiveClimbs, showNavigationHints, showBikeBell, showRadarLight, showMmpCurve, rowDataList);
        }

        @Override
        public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            V18ZoneDisplayOptions preloaded = mPreloadedV18Options;
            mPreloadedV18Options = null;
            TrackingViewsDbMigrationHelper.onUpgrade(db, oldVersion, newVersion, preloaded, mContext);
        }

        /**
         * Evaluates whether a given {@link SensorType} supports live sparkline rendering (REQ-TRK-059.2).
         * Returns true for numeric continuous and integer metrics; false for strings, timers, and coordinates.
         */
        public static boolean isGraphSupported(@Nullable SensorType sensorType) {
            if (sensorType == null) return false;
            return switch (sensorType) {
                case ACCUMULATED_SENSORS, SENSORS, TIME_OF_DAY, TIME_TOTAL, TIME_ACTIVE, TIME_LAP, LAP_NR, LATITUDE, LONGITUDE -> false;
                default -> true;
            };
        }

        public static boolean isBarSupported(@Nullable SensorType sensorType, @Nullable BSportType sportType) {
            if (sensorType == null || sportType == null) return false;
            if (sensorType == SensorType.HRV_DFA_A1) {
                return true;
            }
            if (sensorType == SensorType.HR) {
                return sportType == BSportType.RUN || sportType == BSportType.BIKE;
            }
            if (sensorType == SensorType.POWER || sensorType == SensorType.PEDAL_POWER_BALANCE || sensorType == SensorType.W_PRIME_BAL) {
                return sportType == BSportType.BIKE;
            }
            if (sensorType == SensorType.GROUND_CONTACT_BALANCE
                    || sensorType == SensorType.GROUND_CONTACT_TIME
                    || sensorType == SensorType.VERTICAL_OSCILLATION
                    || sensorType == SensorType.VERTICAL_RATIO) {
                return sportType == BSportType.RUN;
            }
            return false;
        }

        public static boolean isBarSupported(@Nullable SensorType sensorType, @Nullable ActivityType activityType) {
            if (sensorType == null || activityType == null) return false;
            return isBarSupported(sensorType, activityType.getSportType());
        }

        public static boolean isBarSupportedSensorType(SensorType sensorType) {
            if (sensorType == null) return false;
            return sensorType == SensorType.HR ||
                    sensorType == SensorType.POWER ||
                    sensorType == SensorType.PEDAL_POWER_BALANCE ||
                    sensorType == SensorType.W_PRIME_BAL ||
                    sensorType == SensorType.HRV_DFA_A1 ||
                    sensorType == SensorType.GROUND_CONTACT_BALANCE ||
                    sensorType == SensorType.GROUND_CONTACT_TIME ||
                    sensorType == SensorType.VERTICAL_OSCILLATION ||
                    sensorType == SensorType.VERTICAL_RATIO;
        }

        @NonNull
        public List<RowData> getDefaultStartRowDataList(ActivityType activityType) {
            return TrackingViewsDefaultLayoutSeeder.getDefaultStartRowDataList(activityType);
        }

        @NonNull
        public List<RowData> getDefaultPowerRowDataList() {
            return TrackingViewsDefaultLayoutSeeder.getDefaultPowerRowDataList();
        }

        @NonNull
        public List<RowData> getDefaultPowerPlusRowDataList() {
            return TrackingViewsDefaultLayoutSeeder.getDefaultPowerPlusRowDataList();
        }

        @NonNull
        public List<RowData> getDefaultMapRowDataList(ActivityType activityType) {
            return TrackingViewsDefaultLayoutSeeder.getDefaultMapRowDataList(activityType);
        }

        @NonNull
        public List<RowData> getDefaultLapRowDataList(ActivityType activityType) {
            return TrackingViewsDefaultLayoutSeeder.getDefaultLapRowDataList(activityType);
        }

        @NonNull
        public EnumMap<ActivityType, List<RowData>> createViewMap() {
            return TrackingViewsDefaultLayoutSeeder.createViewMap();
        }

        public record RowData(
                SensorType sensorType,
                ViewSize viewSize,
                int row,
                int col,
                float colWeight,
                boolean showValue,
                @Nullable Boolean showBar,
                boolean showGraph,
                int graphHorizonS,
                @NonNull String graphColor
        ) {
            public RowData(SensorType sensorType, ViewSize viewSize, int row, int col) {
                this(sensorType, viewSize, row, col, 1.0f, true, null, false, 300, DEFAULT_GRAPH_COLOR);
            }

            public RowData(SensorType sensorType, ViewSize viewSize, int row, int col, float colWeight) {
                this(sensorType, viewSize, row, col, colWeight, true, null, false, 300, DEFAULT_GRAPH_COLOR);
            }

            public boolean resolveShowBar(@NonNull ActivityType activityType) {
                return showBar != null ? showBar : isBarSupported(sensorType, activityType);
            }

            public RowData withDisplay(boolean showValue, @Nullable Boolean showBar) {
                return new RowData(sensorType, viewSize, row, col, colWeight, showValue, showBar, showGraph, graphHorizonS, graphColor);
            }

            public RowData withGraph(int horizonS, @NonNull String color) {
                return new RowData(sensorType, viewSize, row, col, colWeight, showValue, showBar, true, horizonS, color);
            }

            public RowData withGraph(int horizonS) {
                return withGraph(horizonS, DEFAULT_GRAPH_COLOR);
            }
        }

    }
}
