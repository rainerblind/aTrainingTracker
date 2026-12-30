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

package com.atrainingtracker.banalservice.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.odometry.SportSpeedBand;
import com.atrainingtracker.database.DatabaseConstants;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.banalservice.database.SportTypeMutationNotifier;

import java.util.ArrayList;
import com.atrainingtracker.database.BaseDatabaseManager;
import com.atrainingtracker.database.SqliteConnectionConfig;
import com.atrainingtracker.database.SqliteSchemaUtils;
import java.util.LinkedList;
import java.util.List;

public class SportTypeDatabaseManager extends BaseDatabaseManager<SportTypeDatabaseManager.SportTypeDbHelper> {

    private static final String TAG = "SportTypeDatabaseManager";
    private static final boolean DEBUG = TrainingApplication.getDebug(true);

    /**
     * Legacy pre-v4 reserved default sport ID ceiling (IDs 1..5: OTHER, RUN, BIKE, WALK, MTB).
     * Intentionally kept at {@code 5L} in v4+ because built-in Gravel and Hike rows are inserted
     * via SQLite AUTOINCREMENT on upgrade so pre-existing user custom sports at IDs 6..7 remain
     * untouched and eligible for orphan reconciliation ({@code REQ-MIG-044.2}, {@code REQ-SET-142.3}).
     */
    public static final long SYSTEM_SPORT_ID_THRESHOLD = 5L;

    // --- Modern Singleton Pattern ---
    private static volatile SportTypeDatabaseManager cInstance;
    private final Context mContext; // Store context for operations like getting drawables

    @androidx.annotation.VisibleForTesting
    protected SportTypeDatabaseManager(@NonNull Context context) {
        super(new SportTypeDbHelper(SqliteConnectionConfig.normalizeLocalizedApplicationContext(context)));
        this.mContext = SqliteConnectionConfig.normalizeLocalizedApplicationContext(context);
    }

    @NonNull
    public static SportTypeDatabaseManager getInstance(@NonNull Context context) {
        if (cInstance == null) {
            synchronized (SportTypeDatabaseManager.class) {
                if (cInstance == null) {
                    cInstance = new SportTypeDatabaseManager(context);
                }
            }
        }
        return cInstance;
    }

    @androidx.annotation.VisibleForTesting
    public static void resetForTesting(SportTypeDatabaseManager newInstance) {
        cInstance = newInstance;
    }
    // --- End of Singleton Pattern ---

    public static long getDefaultSportTypeId() {
        return 1;
    }

    public List<Long> getSportTypesIdList() {
        if (DEBUG) Log.i(TAG, "getSportTypesIdList");

        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                null,
                SportType.IS_PLACEHOLDER + "=0", null,
                null, null, null)) {
            return CursorUtils.mapList(cursor, c -> c.getLong(c.getColumnIndex(SportType.C_ID)));
        }
    }

    public List<String> getSportTypesUiNameList() {
        if (DEBUG) Log.i(TAG, "getSportTypesUiNameList");

        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                null,
                SportType.IS_PLACEHOLDER + "=0", null,
                null, null, null)) {
            return CursorUtils.mapList(cursor, c -> c.getString(c.getColumnIndex(SportType.UI_NAME)));
        }
    }

    public List<Long> getSportTypesIdList(BSportType bSportType, double avgSpd) {
        if (DEBUG)
            Log.i(TAG, "getSportTypesIdList, bSportType=" + bSportType.name() + ", avgSpd=" + avgSpd);

        List<Long> result = new LinkedList<>();
        SQLiteDatabase db = getDatabase();

        String selection;
        String[] selectionArgs;
        if (bSportType == BSportType.UNKNOWN) {
            selection = SportType.MIN_AVG_SPEED + "<=? AND " + SportType.MAX_AVG_SPEED + ">? AND " + SportType.IS_PLACEHOLDER + "=0";
            selectionArgs = new String[]{Double.toString(avgSpd), Double.toString(avgSpd)};
        } else {
            selection = SportType.BASE_SPORT_TYPE + "=? AND " + SportType.MIN_AVG_SPEED + "<=? AND " + SportType.MAX_AVG_SPEED + ">? AND " + SportType.IS_PLACEHOLDER + "=0";
            selectionArgs = new String[]{bSportType.name(), Double.toString(avgSpd), Double.toString(avgSpd)};
        }

        try (Cursor cursor = db.query(SportType.TABLE, null, selection, selectionArgs, null, null, null)) {
            if (cursor != null && cursor.getCount() != 0) {
                while (cursor.moveToNext()) {
                    if (DEBUG)
                        Log.i(TAG, "adding " + cursor.getString(cursor.getColumnIndex(SportType.UI_NAME)));
                    result.add(cursor.getLong(cursor.getColumnIndex(SportType.C_ID)));
                }
            } else {
                result = getSportTypesIdList(bSportType);
            }
        }

        return result;
    }

    public List<String> getSportTypesUiNameList(BSportType bSportType, double avgSpd) {
        if (DEBUG)
            Log.i(TAG, "getSportTypesUiNameList, bSportType=" + bSportType.name() + ", avgSpd=" + avgSpd);

        List<String> result = new LinkedList<>();
        SQLiteDatabase db = getDatabase();

        String selection;
        String[] selectionArgs;
        if (bSportType == BSportType.UNKNOWN) {
            selection = SportType.MIN_AVG_SPEED + "<=? AND " + SportType.MAX_AVG_SPEED + ">? AND " + SportType.IS_PLACEHOLDER + "=0";
            selectionArgs = new String[]{Double.toString(avgSpd), Double.toString(avgSpd)};
        } else {
            selection = SportType.BASE_SPORT_TYPE + "=? AND " + SportType.MIN_AVG_SPEED + "<=? AND " + SportType.MAX_AVG_SPEED + ">? AND " + SportType.IS_PLACEHOLDER + "=0";
            selectionArgs = new String[]{bSportType.name(), Double.toString(avgSpd), Double.toString(avgSpd)};
        }

        try (Cursor cursor = db.query(SportType.TABLE, null, selection, selectionArgs, null, null, null)) {
            if (cursor != null && cursor.getCount() != 0) {
                while (cursor.moveToNext()) {
                    result.add(cursor.getString(cursor.getColumnIndex(SportType.UI_NAME)));
                }
            } else {
                result = getSportTypesUiNameList(bSportType);
            }
        }

        return result;
    }

    public List<Long> getSportTypesIdList(BSportType bSportType) {
        if (DEBUG) Log.i(TAG, "getSportTypesIdList, bSportType=" + bSportType.name());

        List<Long> result = new LinkedList<>();
        SQLiteDatabase db = getDatabase();

        try (Cursor cursor = db.query(SportType.TABLE,
                null,
                SportType.BASE_SPORT_TYPE + "=? AND " + SportType.IS_PLACEHOLDER + "=0",
                new String[]{bSportType.name()},
                null, null, null)) {

            if (cursor != null && cursor.getCount() != 0) {
                while (cursor.moveToNext()) {
                    if (DEBUG)
                        Log.i(TAG, "adding " + cursor.getString(cursor.getColumnIndex(SportType.UI_NAME)));
                    result.add(cursor.getLong(cursor.getColumnIndex(SportType.C_ID)));
                }
            } else {
                result.add(getSportTypeId(bSportType));
            }
        }

        return result;
    }

    public List<String> getSportTypesUiNameList(BSportType bSportType) {
        if (DEBUG) Log.i(TAG, "getSportTypesUiNameList, bSportType=" + bSportType.name());

        LinkedList<String> result = new LinkedList<>();

        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                null,
                SportType.BASE_SPORT_TYPE + "=? AND " + SportType.IS_PLACEHOLDER + "=0",
                new String[]{bSportType.name()},
                null, null, null)) {

            if (cursor != null && cursor.getCount() != 0) {
                while (cursor.moveToNext()) {
                    result.add(cursor.getString(cursor.getColumnIndex(SportType.UI_NAME)));
                }
            } else {
                result.add(getUIName(getSportTypeId(bSportType)));
            }
        }

        return result;
    }

    /**
     * Checks whether the sport type with the given ID is a temporary restored placeholder (REQ-MIG-044).
     *
     * @param id The sport type primary key ID.
     * @return {@code true} if the sport type exists and has is_placeholder == 1, {@code false} otherwise.
     */
    public boolean isPlaceholder(long id) {
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(SportType.TABLE,
                new String[]{SportType.IS_PLACEHOLDER},
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int colIdx = cursor.getColumnIndex(SportType.IS_PLACEHOLDER);
                return colIdx >= 0 && cursor.getInt(colIdx) == 1;
            }
        }
        return false;
    }

    @NonNull
    public BSportType getBSportType(long id) {
        if (DEBUG) Log.i(TAG, "getBsportType: id=" + id);
        return EnumUtils.safeValueOf(BSportType.class, getString(id, SportType.BASE_SPORT_TYPE), BSportType.UNKNOWN, TAG);
    }

    public String getUIName(long id) {
        return getString(id, SportType.UI_NAME);
    }

    public String getGcName(long id) {
        return getString(id, SportType.GOLDEN_CHEETAH_NAME);
    }

    /**
     * Returns persisted Golden Cheetah SubSport override for {@code id}, or {@code ""} when
     * unset/missing ({@code REQ-SET-143.1}). Never falls back to row {@code 1} ({@code Other}).
     */
    @NonNull
    public String getGcSubSport(long id) {
        if (id <= 0L) return SportType.DEFAULT_GOLDEN_CHEETAH_SUB_SPORT;
        try (Cursor c = getDatabase().query(SportType.TABLE, new String[]{SportType.GOLDEN_CHEETAH_SUB_SPORT},
                SportType.C_ID + "=?", new String[]{Long.toString(id)}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) {
                String raw = c.getString(0);
                if (raw != null) return raw.trim();
            }
        }
        return SportType.DEFAULT_GOLDEN_CHEETAH_SUB_SPORT;
    }

    /**
     * Persists trimmed Golden Cheetah SubSport override for {@code id} ({@code null}/blank -> {@code ""})
     * and notifies observers on mutation ({@code REQ-SET-143.1}).
     */
    public boolean updateGcSubSport(long id, @Nullable String gcSubSport) {
        if (id <= 0L) return false;
        ContentValues values = new ContentValues();
        values.put(SportType.GOLDEN_CHEETAH_SUB_SPORT, normalizeGcSubSport(gcSubSport));
        int updatedRows = getDatabase().update(SportType.TABLE, values, SportType.C_ID + "=?", new String[]{Long.toString(id)});
        if (updatedRows > 0) {
            SportTypeMutationNotifier.notifySportTypesChanged();
            return true;
        }
        return false;
    }

    @NonNull
    private static String normalizeGcSubSport(@Nullable String gcSubSport) {
        return gcSubSport == null ? SportType.DEFAULT_GOLDEN_CHEETAH_SUB_SPORT : gcSubSport.trim();
    }

    public String getStravaName(long id) {
        return getString(id, SportType.STRAVA_NAME);
    }

    // public String toString() { TODO  }
    // public int    getUIId()              { return UIId;              }

    public String getTcxName(long id) {
        return getString(id, SportType.TCX_NAME);
    }

    public String getRunkeeperName(long id) {
        return getString(id, SportType.RUNKEEPER_NAME);
    }

    public String getTrainingPeaksName(long id) {
        return getString(id, SportType.TRAINING_PEAKS_NAME);
    }

    public double getMinSpeed(long id) {
        return getDouble(id, SportType.MIN_AVG_SPEED);
    }

    public double getMaxSpeed(long id) {
        return getDouble(id, SportType.MAX_AVG_SPEED);
    }

    /**
     * Returns the persisted Tier-1 Offline OSM render theme preset name for {@code id}, or
     * {@code null} when inheriting from {@link BSportType}, when unset, or when {@code id} is
     * invalid/missing ({@code REQ-MAP-082.1}). Never falls back to row {@code 1} ({@code Other}).
     */
    @Nullable
    public String getOsmRenderTheme(long id) {
        if (id <= 0L) {
            return null;
        }
        try (Cursor cursor = getDatabase().query(
                SportType.TABLE,
                new String[]{SportType.OSM_RENDER_THEME},
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                String raw = cursor.getString(0);
                if (raw != null && !raw.trim().isEmpty()) {
                    return raw.trim();
                }
            }
        }
        return null;
    }

    /**
     * Updates the Tier-1 Offline OSM render theme preset name for {@code id} ({@code null} clears
     * the override to inherit from {@link BSportType}) and notifies reactive observers
     * ({@code REQ-MAP-082.1}).
     */
    public boolean updateOsmRenderTheme(long id, @Nullable String osmRenderTheme) {
        if (id <= 0L) {
            return false;
        }
        ContentValues values = new ContentValues();
        if (osmRenderTheme == null || osmRenderTheme.trim().isEmpty()) {
            values.putNull(SportType.OSM_RENDER_THEME);
        } else {
            values.put(SportType.OSM_RENDER_THEME, osmRenderTheme.trim());
        }
        int updatedRows = getDatabase().update(
                SportType.TABLE,
                values,
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)}
        );
        if (updatedRows > 0) {
            SportTypeMutationNotifier.notifySportTypesChanged();
            return true;
        }
        return false;
    }

    public long getSportTypeIdFromUIName(String UIName) {
        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                null,
                SportType.UI_NAME + "=?", new String[]{UIName},
                null, null, null)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.INVALID_ID, c -> {
                int colIdx = c.getColumnIndex(SportType.C_ID);
                return colIdx >= 0 ? c.getLong(colIdx) : DatabaseConstants.INVALID_ID;
            });
        }
    }

    public long getSportTypeIdFromTcxName(String tcxName) {
        long result = DatabaseConstants.INVALID_ID;
        if (tcxName == null) return result;

        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                new String[]{SportType.C_ID},
                SportType.TCX_NAME + "=? COLLATE NOCASE", new String[]{tcxName},
                null, null, null)) {
            result = CursorUtils.mapFirst(cursor, DatabaseConstants.INVALID_ID, c -> c.getLong(0));
        }

        if (result == -1L) {
            if (tcxName.equalsIgnoreCase("Cycling") || tcxName.equalsIgnoreCase("Ride")) {
                return getSportTypeIdFromTcxName("Biking");
            }
        }

        return result;
    }

    private String getString(long id, String col) {
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(SportType.TABLE,
                null,
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)},
                null, null, null)) {
            if (cursor != null && cursor.moveToNext()) {
                int colIdx = cursor.getColumnIndex(col);
                return colIdx >= 0 ? cursor.getString(colIdx) : null;
            }
        }

        // try to find the corresponding row of the 'other' sport type
        try (Cursor cursor = db.query(SportType.TABLE,
                null,
                SportType.C_ID + "=?",
                new String[]{Long.toString(1)},
                null, null, null)) {
            if (cursor != null && cursor.moveToNext()) {
                int colIdx = cursor.getColumnIndex(col);
                return colIdx >= 0 ? cursor.getString(colIdx) : null;
            }
        }

        return null;
    }

    private double getDouble(long id, String col) {
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(SportType.TABLE,
                null,
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)},
                null, null, null)) {
            if (cursor != null && cursor.moveToNext()) {
                int colIdx = cursor.getColumnIndex(col);
                return colIdx >= 0 ? cursor.getDouble(colIdx) : DatabaseConstants.EMPTY_METRIC;
            }
        }

        // try to find the corresponding row of the 'other' sport type
        try (Cursor cursor = db.query(SportType.TABLE,
                null,
                SportType.C_ID + "=?",
                new String[]{Long.toString(1)},
                null, null, null)) {
            if (cursor != null && cursor.moveToNext()) {
                int colIdx = cursor.getColumnIndex(col);
                return colIdx >= 0 ? cursor.getDouble(colIdx) : DatabaseConstants.EMPTY_METRIC;
            }
        }

        return DatabaseConstants.EMPTY_METRIC;
    }

    public List<String> getSportTypesList() {
        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                null,
                null, null,
                null, null, null)) {
            return CursorUtils.mapList(cursor, c -> c.getString(c.getColumnIndex(SportType.UI_NAME)));
        }
    }

    public long updateSportType(long id, String name, BSportType bSportType, Double minSpeed, Double maxSpeed, String stravaName, String tcxName, String gcName) {
        return updateSportTypeInternal(id, name, bSportType, minSpeed, maxSpeed, stravaName, tcxName, gcName, false, null, false, null);
    }

    /**
     * Overload of {@link #updateSportType} that also persists an explicit nullable
     * {@link SportType#OSM_RENDER_THEME} override ({@code null} inherits from {@link BSportType})
     * while preserving existing {@link SportType#GOLDEN_CHEETAH_SUB_SPORT} ({@code REQ-MAP-082.1}).
     */
    public long updateSportType(long id, String name, BSportType bSportType, Double minSpeed, Double maxSpeed, String stravaName, String tcxName, String gcName, @Nullable String osmRenderTheme) {
        return updateSportTypeInternal(id, name, bSportType, minSpeed, maxSpeed, stravaName, tcxName, gcName, true, osmRenderTheme, false, null);
    }

    /**
     * Updates or inserts a sport type including its configurable Golden Cheetah SubSport override
     * while preserving any existing {@link SportType#OSM_RENDER_THEME} ({@code REQ-SET-143.1}).
     */
    public long updateSportTypeWithGcSubSport(long id, String name, BSportType bSportType, Double minSpeed, Double maxSpeed, String stravaName, String tcxName, String gcName, @Nullable String gcSubSport) {
        return updateSportTypeInternal(id, name, bSportType, minSpeed, maxSpeed, stravaName, tcxName, gcName, false, null, true, gcSubSport);
    }

    /** Updates or inserts a sport type with both gcSubSport and optional osmRenderTheme ({@code REQ-MAP-084.1}). */
    public long updateSportTypeFull(long id, String name, BSportType bSportType, Double minSpeed, Double maxSpeed, String stravaName, String tcxName, String gcName, @Nullable String gcSubSport, boolean writeOsmRenderTheme, @Nullable String osmRenderTheme) {
        return updateSportTypeInternal(id, name, bSportType, minSpeed, maxSpeed, stravaName, tcxName, gcName, writeOsmRenderTheme, osmRenderTheme, true, gcSubSport);
    }

    private long updateSportTypeInternal(
            long id,
            String name,
            BSportType bSportType,
            Double minSpeed,
            Double maxSpeed,
            String stravaName,
            String tcxName,
            String gcName,
            boolean writeOsmRenderTheme,
            @Nullable String osmRenderTheme,
            boolean writeGcSubSport,
            @Nullable String gcSubSport
    ) {
        if (DEBUG) Log.i(TAG, "updateSportType, id=" + id + ", name=" + name + ", bSportType=" + bSportType + ", minSpeed=" + minSpeed + ", maxSpeed=" + maxSpeed);

        SQLiteDatabase db = getDatabase();

        ContentValues values = new ContentValues();
        values.put(SportTypeDatabaseManager.SportType.UI_NAME, name);
        values.put(SportType.BASE_SPORT_TYPE, bSportType.name());
        values.put(SportTypeDatabaseManager.SportType.MIN_AVG_SPEED, minSpeed);
        values.put(SportTypeDatabaseManager.SportType.MAX_AVG_SPEED, maxSpeed);
        values.put(SportTypeDatabaseManager.SportType.STRAVA_NAME, stravaName);
        values.put(SportTypeDatabaseManager.SportType.TCX_NAME, tcxName);
        values.put(SportTypeDatabaseManager.SportType.GOLDEN_CHEETAH_NAME, gcName);
        values.put(SportTypeDatabaseManager.SportType.IS_PLACEHOLDER, 0);
        if (writeOsmRenderTheme) {
            if (osmRenderTheme == null || osmRenderTheme.trim().isEmpty()) {
                values.putNull(SportType.OSM_RENDER_THEME);
            } else {
                values.put(SportType.OSM_RENDER_THEME, osmRenderTheme.trim());
            }
        }
        if (writeGcSubSport) {
            values.put(SportType.GOLDEN_CHEETAH_SUB_SPORT, normalizeGcSubSport(gcSubSport));
        }

        long resultId;
        boolean mutated = false;
        if (id == -1L) {
            resultId = db.insert(SportTypeDatabaseManager.SportType.TABLE, null, values);
            mutated = resultId != -1L;
        } else {
            int updatedRows = db.update(
                    SportTypeDatabaseManager.SportType.TABLE,
                    values,
                    SportTypeDatabaseManager.SportType.C_ID + "=?",
                    new String[]{Long.toString(id)}
            );
            resultId = id;
            mutated = updatedRows > 0;
        }

        if (mutated) {
            SportTypeMutationNotifier.notifySportTypesChanged();
        }
        return resultId;
    }

    public static class SimpleSportTypeInfo {
        public final long id;
        public final String name;
        public final BSportType bSportType;

        public SimpleSportTypeInfo(long id, String name, BSportType bSportType) {
            this.id = id;
            this.name = name;
            this.bSportType = bSportType;
        }
    }

    /**
     * Returns a list of sensors filtered by the sport type.
     *
     * @param bSportType The sport type (Cycling, Running, etc.) to filter relevant sensors.
     * @return A list of SimpleSensorInfo objects.
     */
    public List<SimpleSportTypeInfo> getSportTypes(BSportType bSportType) {
        List<SimpleSportTypeInfo> sensors = new ArrayList<>();

        // Basic selection: Get ID and Name, excluding placeholders (REQ-SET-147.4)
        String selection = SportType.UI_NAME + " IS NOT NULL AND " + SportType.UI_NAME + " != ''"
                + " AND COALESCE(" + SportType.IS_PLACEHOLDER + ", 0) = 0";

        if (bSportType == BSportType.BIKE) {
            selection += " AND (" + SportType.BASE_SPORT_TYPE + " = '" + BSportType.BIKE + "')";
        }
        else if (bSportType == BSportType.RUN) {
            selection += " AND (" + SportType.BASE_SPORT_TYPE + " = '" + BSportType.RUN + "')";
        }

        try (Cursor cursor = getDatabase().query(SportType.TABLE,
                new String[]{SportType.C_ID, SportType.UI_NAME, SportType.BASE_SPORT_TYPE},
                selection,
                null, null, null, SportType.UI_NAME + " ASC")) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndex(SportType.C_ID);
                int nameCol = cursor.getColumnIndex(SportType.UI_NAME);
                int bSportTypeCol = cursor.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE);

                while (cursor.moveToNext()) {
                    sensors.add(new SimpleSportTypeInfo(
                            cursor.getLong(idCol),
                            cursor.getString(nameCol),
                            EnumUtils.safeValueOf(BSportType.class, cursor.getString(bSportTypeCol), BSportType.UNKNOWN, TAG)
                    ));
                }
            }
        }

        return sensors;
    }

    /** Single-row projection of UI/TCX/Strava names for indoor-activity detection (`REQ-SET-147.1`). */
    @NonNull
    public String[] getSportTypeIndoorNames(long id) {
        try (Cursor c = getDatabase().query(SportType.TABLE,
                new String[]{SportType.UI_NAME, SportType.TCX_NAME, SportType.STRAVA_NAME},
                SportType.C_ID + "=?", new String[]{Long.toString(id)}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                return new String[]{c.getString(0), c.getString(1), c.getString(2)};
            }
        }
        return new String[]{null, null, null};
    }

    /** Returns all sport-type rows ordered by {@code MIN_AVG_SPEED ASC} (`REQ-SET-147.5`). */
    @NonNull
    public List<SportTypeRow> getAllSportTypeRecords() {
        List<SportTypeRow> list = new ArrayList<>();
        try (Cursor c = getDatabase().query(SportType.TABLE, null, null, null, null, null,
                SportType.MIN_AVG_SPEED + " ASC")) {
            if (c != null) {
                int idC = c.getColumnIndexOrThrow(SportType.C_ID), nameC = c.getColumnIndexOrThrow(SportType.UI_NAME);
                int baseC = c.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE), minC = c.getColumnIndexOrThrow(SportType.MIN_AVG_SPEED);
                int maxC = c.getColumnIndexOrThrow(SportType.MAX_AVG_SPEED), stravaC = c.getColumnIndexOrThrow(SportType.STRAVA_NAME);
                int tcxC = c.getColumnIndexOrThrow(SportType.TCX_NAME), gcC = c.getColumnIndexOrThrow(SportType.GOLDEN_CHEETAH_NAME);
                int subC = c.getColumnIndex(SportType.GOLDEN_CHEETAH_SUB_SPORT), phC = c.getColumnIndex(SportType.IS_PLACEHOLDER);
                int osmC = c.getColumnIndex(SportType.OSM_RENDER_THEME);
                while (c.moveToNext()) {
                    String sub = (subC != -1 && !c.isNull(subC) && c.getString(subC) != null) ? c.getString(subC).trim() : "";
                    String osm = (osmC != -1 && !c.isNull(osmC) && c.getString(osmC) != null) ? c.getString(osmC).trim() : null;
                    if (osm != null && osm.isEmpty()) osm = null;
                    list.add(new SportTypeRow(c.getLong(idC), c.getString(nameC),
                            EnumUtils.safeValueOf(BSportType.class, c.getString(baseC), BSportType.UNKNOWN, TAG),
                            c.getDouble(minC), c.getDouble(maxC), c.getString(stravaC), c.getString(tcxC),
                            c.getString(gcC), sub, phC != -1 && c.getInt(phC) == 1, osm));
                }
            }
        }
        return list;
    }

    /**
     * Returns speed-band projections for all active (non-placeholder) sport types
     * for off-main-thread odometry prior derivation ({@code REQ-FIL-047.1}, {@code ATT-9694}).
     */
    @NonNull
    public List<SportSpeedBand> getActiveSportTypeSpeedBands() {
        List<SportSpeedBand> bands = new ArrayList<>();
        String[] columns = new String[]{
                SportType.BASE_SPORT_TYPE,
                SportType.MIN_AVG_SPEED,
                SportType.MAX_AVG_SPEED,
                SportType.GOLDEN_CHEETAH_NAME,
                SportType.STRAVA_NAME,
                SportType.TCX_NAME
        };
        try (Cursor cursor = getDatabase().query(
                SportType.TABLE,
                columns,
                SportType.IS_PLACEHOLDER + "=0",
                null, null, null, null)) {
            if (cursor != null) {
                int baseCol = cursor.getColumnIndex(SportType.BASE_SPORT_TYPE);
                int minCol = cursor.getColumnIndex(SportType.MIN_AVG_SPEED);
                int maxCol = cursor.getColumnIndex(SportType.MAX_AVG_SPEED);
                int gcCol = cursor.getColumnIndex(SportType.GOLDEN_CHEETAH_NAME);
                int stravaCol = cursor.getColumnIndex(SportType.STRAVA_NAME);
                int tcxCol = cursor.getColumnIndex(SportType.TCX_NAME);
                while (cursor.moveToNext()) {
                    if (baseCol < 0 || minCol < 0 || maxCol < 0
                            || cursor.isNull(minCol) || cursor.isNull(maxCol)) {
                        continue;
                    }
                    BSportType baseSport = EnumUtils.safeValueOf(
                            BSportType.class, cursor.getString(baseCol), BSportType.UNKNOWN, TAG);
                    bands.add(new SportSpeedBand(
                            baseSport,
                            cursor.getDouble(minCol),
                            cursor.getDouble(maxCol),
                            gcCol >= 0 ? cursor.getString(gcCol) : null,
                            stravaCol >= 0 ? cursor.getString(stravaCol) : null,
                            tcxCol >= 0 ? cursor.getString(tcxCol) : null
                    ));
                }
            }
        }
        return bands;
    }

    /**
     * Translates a Strava activity name (e.g., "Ride", "Run") to the internal BSportType
     * by querying the database's mapping table.
     *
     * @param stravaName The activity type string received from Strava.
     * @return The corresponding BSportType, or BSportType.UNKNOWN if no match is found.
     */
    @NonNull
    public BSportType getBSportTypeFromStravaName(String stravaName) {
        if (stravaName == null || stravaName.isEmpty()) {
            return BSportType.UNKNOWN;
        }

        BSportType result = null;
        SQLiteDatabase db = getDatabase();

        // Query the table for a row where the Strava name matches
        // We use BASE_SPORT_TYPE to find the enum mapping
        try (Cursor cursor = db.query(SportType.TABLE,
                new String[]{SportType.BASE_SPORT_TYPE},
                SportType.STRAVA_NAME + "=? COLLATE NOCASE",
                new String[]{stravaName},
                null, null, null)) {

            if (cursor != null && cursor.moveToFirst()) {
                String bSportTypeName = cursor.getString(cursor.getColumnIndexOrThrow(SportType.BASE_SPORT_TYPE));
                result = EnumUtils.safeValueOfOrNull(BSportType.class, bSportTypeName, TAG);
            }
        }

        // Not found in the database. Use the hardcoded TTSportType mapping as a fallback
        if (result == null) {
            for (TTSportType ttType : TTSportType.values()) {
                if (ttType.getStravaName() != null && ttType.getStravaName().equalsIgnoreCase(stravaName)) {
                    result = ttType.getBSportType();
                    break;
                }
            }
        }

        // Final fallback if neither DB nor Enum contains the name
        return result != null ? result : BSportType.UNKNOWN;
    }

    public long getSportTypeIdFromStravaName(@Nullable String stravaName) {
        if (stravaName == null || stravaName.isEmpty()) {
            return -1L;
        }

        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = db.query(SportType.TABLE,
                new String[]{SportType.C_ID},
                SportType.STRAVA_NAME + "=? COLLATE NOCASE",
                new String[]{stravaName},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error looking up sport type ID by Strava name: " + stravaName, e);
        }

        // Fallback: Check TTSportType enum defaults
        for (TTSportType ttType : TTSportType.values()) {
            if (ttType.getStravaName() != null && ttType.getStravaName().equalsIgnoreCase(stravaName)) {
                try (Cursor cursor = db.query(SportType.TABLE,
                        new String[]{SportType.C_ID},
                        SportType.BASE_SPORT_TYPE + "=?",
                        new String[]{ttType.getBSportType().name()},
                        null, null, null, "1")) {
                    if (cursor != null && cursor.moveToFirst()) {
                        return cursor.getLong(0);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error looking up fallback sport type ID for: " + stravaName, e);
                }
            }
        }

        return -1L;
    }


    public static boolean canDelete(long id) {
        return id < 0 || id > 3;
    }

    /**
     * Resolves the ID of an active Swimming sport type row matching Strava ("Swim") or
     * GoldenCheetah ("swim") case-insensitively, or {@link DatabaseConstants#INVALID_ID}.
     */
    private long findActiveSwimSportTypeId(SQLiteDatabase db) {
        String selection = "(" + SportType.STRAVA_NAME + "=? COLLATE NOCASE OR "
                + SportType.GOLDEN_CHEETAH_NAME + "=? COLLATE NOCASE) AND "
                + SportType.IS_PLACEHOLDER + "=0";
        try (Cursor cursor = db.query(SportType.TABLE,
                new String[]{SportType.C_ID},
                selection,
                new String[]{TTSportType.SWIM.getStravaName(), TTSportType.SWIM.getGcName()},
                null, null, SportType.C_ID + " ASC", "1")) {
            if (cursor != null && cursor.moveToFirst()) {
                int idCol = cursor.getColumnIndex(SportType.C_ID);
                if (idCol >= 0) {
                    return cursor.getLong(idCol);
                }
            }
        }
        return DatabaseConstants.INVALID_ID;
    }

    /**
     * Returns true if an active Swimming sport type row already exists in SportType.db (REQ-SET-107.2).
     */
    public boolean isSwimSportTypeActivated() {
        return findActiveSwimSportTypeId(getDatabase()) != DatabaseConstants.INVALID_ID;
    }

    /**
     * Idempotently ensures the localized Swimming sport type exists in SportType.db without
     * polluting fresh installs or matching speed-based auto-detection (REQ-SET-107.1, REQ-SET-107.2).
     *
     * @return The existing or newly inserted sport type row ID.
     */
    public synchronized long ensureSwimSportTypeExists() {
        SQLiteDatabase db = getDatabase();
        long existingId = findActiveSwimSportTypeId(db);
        if (existingId != DatabaseConstants.INVALID_ID) {
            return existingId;
        }

        ContentValues cv = new ContentValues();
        String uiName = mContext != null
                ? mContext.getString(TTSportType.SWIM.getUIId())
                : TTSportType.SWIM.toString();
        cv.put(SportType.UI_NAME, uiName);
        cv.put(SportType.BASE_SPORT_TYPE, TTSportType.SWIM.getBSportType().name());
        cv.put(SportType.GOLDEN_CHEETAH_NAME, TTSportType.SWIM.getGcName());
        cv.put(SportType.GOLDEN_CHEETAH_SUB_SPORT, TTSportType.SWIM.getGcSubSport());
        cv.put(SportType.TCX_NAME, TTSportType.SWIM.getTcxName());
        cv.put(SportType.STRAVA_NAME, TTSportType.SWIM.getStravaName());
        cv.put(SportType.RUNKEEPER_NAME, TTSportType.SWIM.getRunkeeperName());
        cv.put(SportType.TRAINING_PEAKS_NAME, TTSportType.SWIM.getTrainingPeaksName());
        cv.put(SportType.MIN_AVG_SPEED, 0.0);
        cv.put(SportType.MAX_AVG_SPEED, 0.0);
        cv.put(SportType.IS_PLACEHOLDER, 0);
        long insertedId = db.insert(SportType.TABLE, null, cv);
        if (insertedId != -1L) {
            SportTypeMutationNotifier.notifySportTypesChanged();
        }
        return insertedId;
    }

    public void delete(long id) {
        if (!canDelete(id)) {
            return;
        }

        int deletedRows = getDatabase().delete(SportType.TABLE,
                SportType.C_ID + "=?",
                new String[]{Long.toString(id)});
        if (deletedRows > 0) {
            SportTypeMutationNotifier.notifySportTypesChanged();
        }
    }

    public static BSportType getBSportType(String ttSportTypeName) {
        TTSportType ttSportType = EnumUtils.safeValueOf(TTSportType.class, ttSportTypeName, TTSportType.OTHER, TAG);
        return ttSportType.getBSportType();
    }

    public static long getSportTypeId(BSportType bSportType) {
        return switch (bSportType) {
            case UNKNOWN -> 1;
            case RUN -> 2;
            case BIKE -> 3;
            default -> 1;
        };
    }

    public static long getSportTypeIdFromTTSportTypeName(String ttSportTypeName) {
        TTSportType ttSportType = EnumUtils.safeValueOf(TTSportType.class, ttSportTypeName, TTSportType.OTHER, TAG);
        return switch (ttSportType) {
            case OTHER -> 1;
            case RUN -> 2;
            case BIKE -> 3;
            case WALK -> 4;
            case MTB -> 5;
            default -> 1;
        };
    }


    private enum TTSportType {
        // only for the UI we use the R.string, others are hard coded because they should never ever be translated
        //                         UI Id    gc       gcSubSport         strava   tcx         Runkeeper           TrainingPeaks
        WALK(BSportType.RUN, R.string.sport_type_walk, "walk", "", "Walk", "Walking", "Walking", "Walk"),
        RUN(BSportType.RUN, R.string.sport_type_run, "run", "", "Run", "Running", "Running", "Run"),
        MTB(BSportType.BIKE, R.string.sport_type_MTB, "mtb", "Mountain", "MountainBikeRide", "Biking", "Mountain Biking", "MTB"),
        BIKE(BSportType.BIKE, R.string.sport_type_bike, "bike", "", "Ride", "Biking", "Cycling", "Bike"),
        GRAVEL(BSportType.BIKE, R.string.sport_type_gravel, "gravel", "Gravel Cycling", "GravelRide", "Biking", "Cycling", "Bike"),
        HIKE(BSportType.RUN, R.string.sport_type_hike, "hike", "Hiking", "Hike", "Walking", "Hiking", "Walk"),
        SWIM(BSportType.UNKNOWN, R.string.sport_type_swim, "swim", "", "Swim", "Other", "Swimming", "Swim"),
        OTHER(BSportType.UNKNOWN, R.string.sport_type_other, "", "", null, "Other", "Other", "Other");

        // TODO: Runkeeper: Running, Cycling, Mountain Biking, Walking, Hiking, Downhill Skiing, Cross-Country Skiing, Snowboarding, Skating, Swimming, Wheelchair, Rowing, Elliptical, Other
        // TODO: TrainingPeaks: Bike, Run, Walk, Swim, Brick, Cross train, Race, Day Off, Mountain Bike, Strength, XC Ski, Rowing, Other

        private final BSportType bSportType;
        private final int UIId;
        private final String gcName;
        private final String gcSubSport;
        private final String stravaName;
        private final String tcxName;
        private final String runkeeperName;
        private final String trainingPeaksName;

        TTSportType(BSportType bSportType, int UIId, String gcName, String gcSubSport, String stravaName, String tcxName, String runkeeperName, String trainingPeaksName) {
            this.bSportType = bSportType;
            this.UIId = UIId;
            this.gcName = gcName;
            this.gcSubSport = gcSubSport;
            this.stravaName = stravaName;
            this.tcxName = tcxName;
            this.runkeeperName = runkeeperName;
            this.trainingPeaksName = trainingPeaksName;
        }

        @Override
        public String toString() {
            Context appCtx = TrainingApplication.getAppContext();
            return appCtx != null ? appCtx.getString(UIId) : name();
        }

        public BSportType getBSportType() {
            return bSportType;
        }

        public int getUIId() {
            return UIId;
        }

        public String getGcName() {
            return gcName;
        }

        @NonNull
        public String getGcSubSport() {
            return gcSubSport;
        }

        public String getStravaName() {
            return stravaName;
        }

        public String getTcxName() {
            return tcxName;
        }

        public String getRunkeeperName() {
            return runkeeperName;
        }

        public String getTrainingPeaksName() {
            return trainingPeaksName;
        }

    }

    // the columns of the table
    public static final class SportType {
        public static final String TABLE = "SportTypes";

        public static final String C_ID = BaseColumns._ID;
        public static final String UI_NAME = "UIName";
        public static final String BASE_SPORT_TYPE = "baseSportType";
        public static final String GOLDEN_CHEETAH_NAME = "gcName";
        public static final String TCX_NAME = "tcxName";
        public static final String STRAVA_NAME = "stravaName";
        public static final String RUNKEEPER_NAME = "runkeeperName";
        public static final String TRAINING_PEAKS_NAME = "trainingPeaksName";
        public static final String MIN_AVG_SPEED = "minSpeed";
        public static final String MAX_AVG_SPEED = "maxSpeed";
        public static final String IS_PLACEHOLDER = "is_placeholder";
        /** Nullable Tier-1 Offline OSM render theme preset name ({@code NULL} = inherit {@link BSportType}). */
        public static final String OSM_RENDER_THEME = "osmRenderTheme";
        /** Configurable Golden Cheetah SubSport override ({@code ""} = automatic/default inference). */
        public static final String GOLDEN_CHEETAH_SUB_SPORT = "gcSubSport";

        public static final BSportType DEFAULT_BASE_SPORT_TYPE = BSportType.UNKNOWN;
        public static final String DEFAULT_GOLDEN_CHEETAH_NAME = "";
        public static final String DEFAULT_GOLDEN_CHEETAH_SUB_SPORT = "";
        public static final String DEFAULT_TCX_NAME = "Other";
        public static final String DEFAULT_STRAVA_NAME = "";
        public static final String DEFAULT_RUNKEEPER_NAME = "Other";
        public static final String DEFAULT_TRAINING_PEAKS_NAME = "Other";
        public static final double DEFAULT_MIN_AVG_SPEED = 0.0;
        public static final double DEFAULT_MAX_AVG_SPEED = 0.5;

        public static String getDefaultUiName(Context context) {
            return context.getString(R.string.sport_type_other);
        }
    }

    public static class SportTypeDbHelper extends SQLiteOpenHelper {
        public static final String DB_NAME = "SportType.db";
        public static final int DB_VERSION = 6;  // 08.12.2026: Added gcSubSport column with built-in defaults (ATT-10080)
        private static final String DEFAULT_OSM_THEME_BIKE = "MAPSFORGE_BIKER";
        private static final String DEFAULT_OSM_THEME_MTB = "HIKING_TRAIL";
        private static final String DEFAULT_OSM_THEME_GRAVEL = "CYCLING_GRAVEL";
        private static final double DEFAULT_MIN_WALK_SPEED_MPS = 0.1;
        private static final double DEFAULT_MAX_WALK_SPEED_MPS = 2.0;
        private static final double DEFAULT_MAX_RUN_SPEED_MPS = 4.0;
        private static final double DEFAULT_MAX_MTB_SPEED_MPS = 5.5;
        private static final double DEFAULT_MAX_BIKE_SPEED_MPS = 12.0;
        private static final double DEFAULT_MIN_GRAVEL_SPEED_MPS = 4.75;
        private static final double DEFAULT_MAX_GRAVEL_SPEED_MPS = 8.75;
        private static final String ENGLISH_GRAVEL_NAME = "Gravel";
        private static final String ENGLISH_HIKE_NAME = "Hike";
        private static final String ENGLISH_MTB_NAME = "MTB";
        protected static final String CREATE_TABLE = "create table " + SportType.TABLE + " ("
                + SportType.C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + SportType.UI_NAME + " text, "
                + SportType.BASE_SPORT_TYPE + " text, "
                + SportType.GOLDEN_CHEETAH_NAME + " text, "
                + SportType.TCX_NAME + " text, "
                + SportType.STRAVA_NAME + " text, "
                + SportType.RUNKEEPER_NAME + " text, "
                + SportType.TRAINING_PEAKS_NAME + " text, "
                + SportType.MIN_AVG_SPEED + " real, "
                + SportType.MAX_AVG_SPEED + " real, "
                + SportType.IS_PLACEHOLDER + " INTEGER DEFAULT 0, "
                + SportType.OSM_RENDER_THEME + " text, "
                + SportType.GOLDEN_CHEETAH_SUB_SPORT + " text DEFAULT '')";
        private static final String TAG = "SportTypeDbHelper";
        private static final boolean DEBUG = false;
        Context mContext;

        // Constructor
        public SportTypeDbHelper(Context context) {

            super(SqliteConnectionConfig.normalizeApplicationContext(context), DB_NAME, null, DB_VERSION);
            mContext = SqliteConnectionConfig.normalizeLocalizedApplicationContext(context);
        }

        /**
         * Resolves a validated {@code [min, max]} speed band, falling back to canonical defaults
         * whenever either bound is non-finite, negative, or inverted ({@code REQ-SET-142.1}).
         */
        @androidx.annotation.VisibleForTesting
        static double[] resolveSpeedBand(double min, double max, double fallbackMin, double fallbackMax) {
            if (!Double.isFinite(min) || !Double.isFinite(max) || min < 0.0 || min >= max) {
                return new double[]{fallbackMin, fallbackMax};
            }
            return new double[]{min, max};
        }

        private double resolveMinWalkSpeedMps() {
            try {
                return TrainingApplication.getMinWalkSpeed_mps();
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Falling back to default min walk speed", t);
                return DEFAULT_MIN_WALK_SPEED_MPS;
            }
        }

        private double resolveMaxWalkSpeedMps() {
            try {
                return TrainingApplication.getMaxWalkSpeed_mps();
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Falling back to default max walk speed", t);
                return DEFAULT_MAX_WALK_SPEED_MPS;
            }
        }

        private double resolveMaxRunSpeedMps() {
            try {
                return TrainingApplication.getMaxRunSpeed_mps();
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Falling back to default max run speed", t);
                return DEFAULT_MAX_RUN_SPEED_MPS;
            }
        }

        private double resolveMaxMtbSpeedMps() {
            try {
                return TrainingApplication.getMaxMTBSpeed_mps();
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Falling back to default max MTB speed", t);
                return DEFAULT_MAX_MTB_SPEED_MPS;
            }
        }

        private double resolveMaxBikeSpeedMps() {
            try {
                return TrainingApplication.getMaxBikeSpeed_mps();
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Falling back to default max bike speed", t);
                return DEFAULT_MAX_BIKE_SPEED_MPS;
            }
        }

        private double[] resolveGravelSpeedBand() {
            double maxRun = resolveMaxRunSpeedMps();
            double maxMtb = resolveMaxMtbSpeedMps();
            double maxBike = resolveMaxBikeSpeedMps();
            if (!Double.isFinite(maxRun) || !Double.isFinite(maxMtb) || !Double.isFinite(maxBike)
                    || maxRun < 0.0 || maxRun >= maxMtb || maxMtb >= maxBike) {
                return new double[]{DEFAULT_MIN_GRAVEL_SPEED_MPS, DEFAULT_MAX_GRAVEL_SPEED_MPS};
            }
            double gravelMin = (maxRun + maxMtb) / 2.0;
            double gravelMax = (maxMtb + maxBike) / 2.0;
            return resolveSpeedBand(gravelMin, gravelMax, DEFAULT_MIN_GRAVEL_SPEED_MPS, DEFAULT_MAX_GRAVEL_SPEED_MPS);
        }

        private double[] resolveHikeSpeedBand() {
            return resolveSpeedBand(
                    resolveMinWalkSpeedMps(),
                    resolveMaxWalkSpeedMps(),
                    DEFAULT_MIN_WALK_SPEED_MPS,
                    DEFAULT_MAX_WALK_SPEED_MPS
            );
        }

        @NonNull
        private String resolveLocalizedUiName(@NonNull TTSportType type, @NonNull String englishFallback) {
            if (mContext != null) {
                try {
                    String candidate = mContext.getString(type.getUIId());
                    if (candidate != null && !candidate.trim().isEmpty()) {
                        return candidate;
                    }
                } catch (Throwable t) {
                    if (DEBUG) Log.w(TAG, "Failed to resolve localized UI name from mContext for " + type, t);
                }
            }
            try {
                Context appCtx = TrainingApplication.getAppContext();
                if (appCtx != null) {
                    String candidate = appCtx.getString(type.getUIId());
                    if (candidate != null && !candidate.trim().isEmpty()) {
                        return candidate;
                    }
                }
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Failed to resolve localized UI name from TrainingApplication for " + type, t);
            }
            return englishFallback;
        }

        @NonNull
        private ContentValues buildDefaultSportContentValues(
                @NonNull TTSportType type,
                @NonNull String uiName,
                @NonNull double[] speedBand
        ) {
            ContentValues cv = new ContentValues();
            cv.put(SportType.UI_NAME, uiName);
            cv.put(SportType.BASE_SPORT_TYPE, type.getBSportType().name());
            cv.put(SportType.GOLDEN_CHEETAH_NAME, type.getGcName());
            cv.put(SportType.TCX_NAME, type.getTcxName());
            cv.put(SportType.STRAVA_NAME, type.getStravaName());
            cv.put(SportType.RUNKEEPER_NAME, type.getRunkeeperName());
            cv.put(SportType.TRAINING_PEAKS_NAME, type.getTrainingPeaksName());
            cv.put(SportType.MIN_AVG_SPEED, speedBand[0]);
            cv.put(SportType.MAX_AVG_SPEED, speedBand[1]);
            cv.put(SportType.IS_PLACEHOLDER, 0);
            return cv;
        }

        private boolean hasActiveSportType(
                @NonNull SQLiteDatabase db,
                @Nullable String localizedName,
                @Nullable String englishFallback,
                @Nullable String stravaName
        ) {
            String targetLocalized = localizedName != null ? localizedName.trim() : "";
            String targetEnglish = englishFallback != null ? englishFallback.trim() : "";
            String targetStrava = stravaName != null ? stravaName.trim() : "";

            try (Cursor cursor = db.query(
                    SportType.TABLE,
                    new String[]{SportType.UI_NAME, SportType.STRAVA_NAME},
                    "COALESCE(" + SportType.IS_PLACEHOLDER + ", 0) = 0",
                    null, null, null, null
            )) {
                if (cursor == null) {
                    return false;
                }
                int uiNameCol = cursor.getColumnIndex(SportType.UI_NAME);
                int stravaCol = cursor.getColumnIndex(SportType.STRAVA_NAME);
                while (cursor.moveToNext()) {
                    if (uiNameCol >= 0) {
                        String rowUiName = cursor.getString(uiNameCol);
                        if (rowUiName != null) {
                            String trimmedUiName = rowUiName.trim();
                            if (!trimmedUiName.isEmpty()
                                    && ((!targetLocalized.isEmpty() && trimmedUiName.equalsIgnoreCase(targetLocalized))
                                    || (!targetEnglish.isEmpty() && trimmedUiName.equalsIgnoreCase(targetEnglish)))) {
                                return true;
                            }
                        }
                    }
                    if (stravaCol >= 0 && !targetStrava.isEmpty()) {
                        String rowStravaName = cursor.getString(stravaCol);
                        if (rowStravaName != null) {
                            String trimmedStrava = rowStravaName.trim();
                            if (!trimmedStrava.isEmpty() && trimmedStrava.equalsIgnoreCase(targetStrava)) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        private void insertDefaultSportIfAbsent(
                @NonNull SQLiteDatabase db,
                @NonNull TTSportType type,
                @NonNull String englishFallback,
                @NonNull double[] speedBand
        ) {
            String uiName = resolveLocalizedUiName(type, englishFallback);
            if (hasActiveSportType(db, uiName, englishFallback, type.getStravaName())) {
                return;
            }
            ContentValues cv = buildDefaultSportContentValues(type, uiName, speedBand);
            long insertedId = db.insert(SportType.TABLE, null, cv);
            if (DEBUG) Log.i(TAG, type.name() + " upgraded/inserted with id=" + insertedId);
        }

        // Called only once, first time the DB is created
        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL(CREATE_TABLE);

            double minWalk = resolveMinWalkSpeedMps();
            double maxWalk = resolveMaxWalkSpeedMps();
            double maxRun = resolveMaxRunSpeedMps();
            double maxMtb = resolveMaxMtbSpeedMps();
            double maxBike = resolveMaxBikeSpeedMps();

            insertSeedRow(db, TTSportType.OTHER, "other", new double[]{0.0, minWalk});
            insertSeedRow(db, TTSportType.RUN, "run", new double[]{maxWalk, maxRun});
            insertSeedRow(db, TTSportType.BIKE, "bike", new double[]{maxMtb, maxBike});
            insertSeedRow(db, TTSportType.WALK, "walk", new double[]{minWalk, maxWalk});
            insertSeedRow(db, TTSportType.MTB, "MTB", new double[]{maxRun, maxMtb});
            insertSeedRow(db, TTSportType.GRAVEL, ENGLISH_GRAVEL_NAME, resolveGravelSpeedBand());
            insertSeedRow(db, TTSportType.HIKE, ENGLISH_HIKE_NAME, resolveHikeSpeedBand());

            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_TABLE);
        }

        @Nullable
        private static String defaultOsmRenderThemeFor(@NonNull TTSportType type) {
            return switch (type) {
                case BIKE -> DEFAULT_OSM_THEME_BIKE;
                case MTB -> DEFAULT_OSM_THEME_MTB;
                case GRAVEL -> DEFAULT_OSM_THEME_GRAVEL;
                default -> null;
            };
        }

        private static boolean equalsTrimIgnoreCase(@Nullable String actual, @Nullable String expected) {
            if (actual == null || expected == null) {
                return false;
            }
            String a = actual.trim();
            String e = expected.trim();
            return !a.isEmpty() && !e.isEmpty() && a.equalsIgnoreCase(e);
        }

        /**
         * Idempotently backfills Tier-1 Offline OSM render theme smart defaults for built-in cycling
         * sports ({@code Bike -> MAPSFORGE_BIKER}, {@code MTB -> HIKING_TRAIL},
         * {@code Gravel -> CYCLING_GRAVEL}) strictly where {@code osmRenderTheme IS NULL},
         * {@code COALESCE(is_placeholder, 0) = 0}, and {@code baseSportType = 'BIKE'}
         * ({@code REQ-MAP-082.1}). Safe across minimal v1 fixtures and non-English locales.
         */
        private void backfillDefaultOsmRenderThemes(@NonNull SQLiteDatabase db) {
            String localizedMtb = resolveLocalizedUiName(TTSportType.MTB, ENGLISH_MTB_NAME);
            String localizedGravel = resolveLocalizedUiName(TTSportType.GRAVEL, ENGLISH_GRAVEL_NAME);

            List<long[]> updates = new ArrayList<>();
            List<String> updateThemes = new ArrayList<>();
            try (Cursor cursor = db.query(
                    SportType.TABLE,
                    new String[]{SportType.C_ID, SportType.UI_NAME, SportType.STRAVA_NAME, SportType.GOLDEN_CHEETAH_NAME},
                    SportType.OSM_RENDER_THEME + " IS NULL AND COALESCE(" + SportType.IS_PLACEHOLDER + ", 0) = 0 AND "
                            + SportType.BASE_SPORT_TYPE + "=?",
                    new String[]{BSportType.BIKE.name()},
                    null, null, null
            )) {
                if (cursor != null) {
                    int idCol = cursor.getColumnIndex(SportType.C_ID);
                    int uiNameCol = cursor.getColumnIndex(SportType.UI_NAME);
                    int stravaCol = cursor.getColumnIndex(SportType.STRAVA_NAME);
                    int gcCol = cursor.getColumnIndex(SportType.GOLDEN_CHEETAH_NAME);
                    while (cursor.moveToNext()) {
                        if (idCol < 0) continue;
                        long rowId = cursor.getLong(idCol);
                        String uiName = uiNameCol >= 0 ? cursor.getString(uiNameCol) : null;
                        String stravaName = stravaCol >= 0 ? cursor.getString(stravaCol) : null;
                        String gcName = gcCol >= 0 ? cursor.getString(gcCol) : null;

                        String theme = null;
                        if (rowId == 3L) {
                            theme = DEFAULT_OSM_THEME_BIKE;
                        } else if (rowId == 5L
                                || equalsTrimIgnoreCase(stravaName, TTSportType.MTB.getStravaName())
                                || equalsTrimIgnoreCase(gcName, TTSportType.MTB.getGcName())
                                || equalsTrimIgnoreCase(uiName, ENGLISH_MTB_NAME)
                                || equalsTrimIgnoreCase(uiName, localizedMtb)) {
                            theme = DEFAULT_OSM_THEME_MTB;
                        } else if (equalsTrimIgnoreCase(stravaName, TTSportType.GRAVEL.getStravaName())
                                || equalsTrimIgnoreCase(gcName, TTSportType.GRAVEL.getGcName())
                                || equalsTrimIgnoreCase(uiName, ENGLISH_GRAVEL_NAME)
                                || equalsTrimIgnoreCase(uiName, localizedGravel)) {
                            theme = DEFAULT_OSM_THEME_GRAVEL;
                        }

                        if (theme != null) {
                            updates.add(new long[]{rowId});
                            updateThemes.add(theme);
                        }
                    }
                }
            }

            for (int i = 0; i < updates.size(); i++) {
                ContentValues cv = new ContentValues();
                cv.put(SportType.OSM_RENDER_THEME, updateThemes.get(i));
                db.update(
                        SportType.TABLE,
                        cv,
                        SportType.C_ID + "=? AND " + SportType.OSM_RENDER_THEME + " IS NULL",
                        new String[]{Long.toString(updates.get(i)[0])}
                );
            }
        }

        private void backfillDefaultGcSubSports(@NonNull SQLiteDatabase db) {
            String locMtb = resolveLocalizedUiName(TTSportType.MTB, ENGLISH_MTB_NAME);
            String locGravel = resolveLocalizedUiName(TTSportType.GRAVEL, ENGLISH_GRAVEL_NAME);
            String locHike = resolveLocalizedUiName(TTSportType.HIKE, ENGLISH_HIKE_NAME);
            String blankWhere = "(" + SportType.GOLDEN_CHEETAH_SUB_SPORT + " IS NULL OR TRIM(" + SportType.GOLDEN_CHEETAH_SUB_SPORT + ") = '')";
            List<Long> ids = new ArrayList<>();
            List<String> values = new ArrayList<>();
            try (Cursor c = db.query(
                    SportType.TABLE,
                    new String[]{SportType.C_ID, SportType.BASE_SPORT_TYPE, SportType.UI_NAME, SportType.STRAVA_NAME, SportType.GOLDEN_CHEETAH_NAME},
                    "COALESCE(" + SportType.IS_PLACEHOLDER + ", 0) = 0 AND " + blankWhere,
                    null, null, null, null)) {
                if (c != null) {
                    int idCol = c.getColumnIndex(SportType.C_ID);
                    int baseCol = c.getColumnIndex(SportType.BASE_SPORT_TYPE);
                    int uiCol = c.getColumnIndex(SportType.UI_NAME);
                    int stravaCol = c.getColumnIndex(SportType.STRAVA_NAME);
                    int gcCol = c.getColumnIndex(SportType.GOLDEN_CHEETAH_NAME);
                    while (c.moveToNext()) {
                        if (idCol < 0 || baseCol < 0) continue;
                        long rowId = c.getLong(idCol);
                        BSportType base = EnumUtils.safeValueOf(BSportType.class, c.getString(baseCol), BSportType.UNKNOWN, TAG);
                        String ui = uiCol >= 0 ? c.getString(uiCol) : null;
                        String strava = stravaCol >= 0 ? c.getString(stravaCol) : null;
                        String gc = gcCol >= 0 ? c.getString(gcCol) : null;
                        String sub = resolveDefaultGcSubSport(rowId, base, ui, strava, gc, locMtb, locGravel, locHike);
                        if (sub != null && !sub.isEmpty()) {
                            ids.add(rowId);
                            values.add(sub);
                        }
                    }
                }
            }
            for (int i = 0; i < ids.size(); i++) {
                ContentValues cv = new ContentValues();
                cv.put(SportType.GOLDEN_CHEETAH_SUB_SPORT, values.get(i));
                db.update(SportType.TABLE, cv, SportType.C_ID + "=? AND " + blankWhere, new String[]{Long.toString(ids.get(i))});
            }
        }

        @Nullable
        private static String resolveDefaultGcSubSport(
                long rowId, @NonNull BSportType base, @Nullable String ui, @Nullable String strava,
                @Nullable String gc, @NonNull String locMtb, @NonNull String locGravel, @NonNull String locHike) {
            if (base == BSportType.BIKE) {
                if (rowId == 5L || equalsTrimIgnoreCase(strava, TTSportType.MTB.getStravaName())
                        || equalsTrimIgnoreCase(gc, TTSportType.MTB.getGcName())
                        || equalsTrimIgnoreCase(ui, ENGLISH_MTB_NAME) || equalsTrimIgnoreCase(ui, locMtb)) {
                    return TTSportType.MTB.getGcSubSport();
                }
                if (equalsTrimIgnoreCase(strava, TTSportType.GRAVEL.getStravaName())
                        || equalsTrimIgnoreCase(gc, TTSportType.GRAVEL.getGcName())
                        || equalsTrimIgnoreCase(ui, ENGLISH_GRAVEL_NAME) || equalsTrimIgnoreCase(ui, locGravel)) {
                    return TTSportType.GRAVEL.getGcSubSport();
                }
            } else if (base == BSportType.RUN && (equalsTrimIgnoreCase(strava, TTSportType.HIKE.getStravaName())
                    || equalsTrimIgnoreCase(gc, TTSportType.HIKE.getGcName())
                    || equalsTrimIgnoreCase(ui, ENGLISH_HIKE_NAME) || equalsTrimIgnoreCase(ui, locHike))) {
                return TTSportType.HIKE.getGcSubSport();
            }
            return null;
        }

        private void insertSeedRow(
                @NonNull SQLiteDatabase db,
                @NonNull TTSportType type,
                @NonNull String englishFallback,
                @NonNull double[] speedBand
        ) {
            ContentValues cv = buildDefaultSportContentValues(
                    type,
                    resolveLocalizedUiName(type, englishFallback),
                    speedBand
            );
            String defaultTheme = defaultOsmRenderThemeFor(type);
            if (defaultTheme != null) {
                cv.put(SportType.OSM_RENDER_THEME, defaultTheme);
            } else {
                cv.putNull(SportType.OSM_RENDER_THEME);
            }
            cv.put(SportType.GOLDEN_CHEETAH_SUB_SPORT, type.getGcSubSport());
            long id = db.insert(SportType.TABLE, null, cv);
            if (DEBUG) Log.i(TAG, type.name() + " gets id=" + id);
        }

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            db.beginTransaction();
            try {
                // Ensure schema evolution (ALTER TABLE) is executed first before data updates
                if (oldVersion < 3) {
                    SqliteSchemaUtils.addColumnIfNotExists(db, SportType.TABLE, SportType.IS_PLACEHOLDER, "INTEGER DEFAULT 0");
                }

                if (oldVersion < 2) {
                    ContentValues cv = new ContentValues();
                    cv.put(SportType.BASE_SPORT_TYPE, BSportType.RUN.name());
                    db.update(
                        SportType.TABLE,
                        cv,
                        "(" + SportType.C_ID + "=4 OR " + SportType.UI_NAME + "=? COLLATE NOCASE) AND " + SportType.BASE_SPORT_TYPE + "=?",
                        new String[]{"walk", BSportType.UNKNOWN.name()}
                    );
                }

                if (oldVersion < 4 && newVersion >= 4) {
                    insertDefaultSportIfAbsent(db, TTSportType.GRAVEL, ENGLISH_GRAVEL_NAME, resolveGravelSpeedBand());
                    insertDefaultSportIfAbsent(db, TTSportType.HIKE, ENGLISH_HIKE_NAME, resolveHikeSpeedBand());
                }

                if (oldVersion < 5 && newVersion >= 5) {
                    SqliteSchemaUtils.addColumnIfNotExists(db, SportType.TABLE, SportType.OSM_RENDER_THEME, "text");
                    backfillDefaultOsmRenderThemes(db);
                }

                if (oldVersion < 6 && newVersion >= 6) {
                    SqliteSchemaUtils.addColumnIfNotExists(db, SportType.TABLE, SportType.GOLDEN_CHEETAH_SUB_SPORT, "text DEFAULT ''");
                    backfillDefaultGcSubSports(db);
                }

                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }

            if (DEBUG) Log.d(TAG, "onUpgraded from " + oldVersion + " to " + newVersion);
        }

        @Override
        public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            throw new SQLiteException("Downgrade from " + oldVersion + " to " + newVersion + " is not supported");
        }


    }

}
