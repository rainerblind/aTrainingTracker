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
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import com.atrainingtracker.database.BaseDatabaseManager;
import com.atrainingtracker.database.SqliteConnectionConfig;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.trainingtracker.elevation.ElevationResult;
import com.atrainingtracker.trainingtracker.elevation.ElevationService;
import com.atrainingtracker.trainingtracker.elevation.ElevationSource;
import com.atrainingtracker.util.CursorUtils;
import com.google.android.gms.maps.model.LatLng;

import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Orchestrates the persistent storage and retrieval of known geographical locations.
 *
 * This manager maintains a spatial database of "Known Locations" (Starting points). It
 * features an automated "Altitude Discovery" engine that refines altitude estimates
 * using a weighted moving average of raw barometric samples recorded at the start of
 * each workout.
 *
 * Architectural Role: Spatial knowledge base for sensor calibration.
 * Threading: Methods should generally be called from background contexts to avoid UI block.
 */
public class KnownLocationsDatabaseManager extends BaseDatabaseManager<KnownLocationsDatabaseManager.KnownLocationsDbHelper> {
    public static final int DEFAULT_RADIUS = 200;
    private static final String TAG = KnownLocationsDatabaseManager.class.getName();
    private static final boolean DEBUG = BANALService.getDebug(false);

    // --- Modern Singleton Pattern ---
    private static volatile KnownLocationsDatabaseManager cInstance;
    private static final AtomicBoolean sHealingDispatched = new AtomicBoolean(false);

    public static void resetHealingDispatchedForTesting() {
        sHealingDispatched.set(false);
    }

    private final Context mContext;

    // Private constructor
    private KnownLocationsDatabaseManager(@NonNull Context context) {
        super(new KnownLocationsDbHelper(SqliteConnectionConfig.normalizeApplicationContext(context)));
        mContext = SqliteConnectionConfig.normalizeApplicationContext(context);
    }

    @NonNull
    public static KnownLocationsDatabaseManager getInstance(@NonNull Context context) {
        if (cInstance == null) {
            synchronized (KnownLocationsDatabaseManager.class) {
                if (cInstance == null) {
                    cInstance = new KnownLocationsDatabaseManager(context);
                }
            }
        }
        return cInstance;
    }

    /**
     * Closes any active database handle and resets the singleton instance for deterministic tests.
     */
    @androidx.annotation.VisibleForTesting
    public static synchronized void resetForTesting(@Nullable KnownLocationsDatabaseManager newInstance) {
        if (cInstance != null && (newInstance == null || !cInstance.equals(newInstance))) {
            try {
                cInstance.closeDatabase();
            } catch (Exception ignored) {
            }
        }
        cInstance = newInstance;
    }

    /**
     * Convenience overload resetting the singleton instance to {@code null} for tests.
     */
    @androidx.annotation.VisibleForTesting
    public static synchronized void resetForTesting() {
        resetForTesting(null);
    }
    // --- End of Singleton Pattern ---

    @Deprecated
    public void addStartAltitude(String name, int altitude, double latitude, double longitude) {
        if (DEBUG) Log.d(TAG, "addStartAltitude: " + name + " " + altitude + "m");

        ContentValues values = new ContentValues();

        values.put(KnownLocationsDbHelper.NAME, name);
        values.put(KnownLocationsDbHelper.ALTITUDE, altitude);
        values.put(KnownLocationsDbHelper.LONGITUDE, longitude);
        values.put(KnownLocationsDbHelper.LATITUDE, latitude);

        SQLiteDatabase db = getDatabase();
        try {
            db.insert(KnownLocationsDbHelper.TABLE, null, values);
        } catch (SQLException e) {
            Log.e(TAG, "Error while writing" + e);
        }
    }

    @Nullable
    public MyLocation addNewLocation(String name, int altitude, int radius, double latitude, double longitude, @NonNull ExtremaType type) {
        return addNewLocation(name, (double) altitude, radius, latitude, longitude, type, false, ElevationSource.LEGACY_RAW);
    }

    @Nullable
    public MyLocation addNewLocation(String name, double altitude, int radius, double latitude, double longitude, @NonNull ExtremaType type, boolean isLocked, @NonNull ElevationSource source) {
        int initialHitCount = (source == ElevationSource.MANUAL_USER) ? 0 : 1;
        return addNewLocation(name, altitude, radius, latitude, longitude, type, isLocked, source, initialHitCount);
    }

    /**
     * Inserts a new known location row with an explicit initial [HIT_COUNT] (`REQ-DAT-016.6`, `ATT-10487`).
     */
    @Nullable
    public MyLocation addNewLocation(String name, double altitude, int radius, double latitude, double longitude,
                                     @NonNull ExtremaType type, boolean isLocked, @NonNull ElevationSource source,
                                     int initialHitCount) {
        int sanitizedHitCount = Math.max(0, initialHitCount);
        if (DEBUG)
            Log.d(TAG, "addNewLocation: " + name + " " + altitude + " m" + ", radius=" + radius + ", type=" + type
                    + ", locked=" + isLocked + ", source=" + source + ", hitCount=" + sanitizedHitCount);

        MyLocation myLocation = null;

        ContentValues values = new ContentValues();

        values.put(KnownLocationsDbHelper.NAME, name);
        values.put(KnownLocationsDbHelper.ALTITUDE, altitude);
        values.put(KnownLocationsDbHelper.RADIUS, radius);
        values.put(KnownLocationsDbHelper.LONGITUDE, longitude);
        values.put(KnownLocationsDbHelper.LATITUDE, latitude);
        values.put(KnownLocationsDbHelper.EXTREMA_TYPE, type.name());
        values.put(KnownLocationsDbHelper.HIT_COUNT, sanitizedHitCount);
        values.put(KnownLocationsDbHelper.IS_LOCKED, isLocked ? 1 : 0);
        values.put(KnownLocationsDbHelper.SOURCE, source.name());

        try {
            long id = getDatabase().insert(KnownLocationsDbHelper.TABLE, null, values);
            if (id == -1L) {
                Log.e(TAG, "Failed to insert known location: " + name);
                return null;
            }
            myLocation = new MyLocation(id, latitude, longitude, name, altitude, radius, sanitizedHitCount, isLocked, source);
        } catch (SQLException e) {
            Log.e(TAG, "Error while writing" + e);
        }

        return myLocation;
    }

    @NonNull
    private MyLocation cursorToMyLocation(@NonNull Cursor cursor) {
        int isLockedIndex = cursor.getColumnIndex(KnownLocationsDbHelper.IS_LOCKED);
        boolean isLocked = isLockedIndex != -1 && cursor.getInt(isLockedIndex) == 1;

        int sourceIndex = cursor.getColumnIndex(KnownLocationsDbHelper.SOURCE);
        ElevationSource source = sourceIndex != -1 ? ElevationSource.fromString(cursor.getString(sourceIndex)) : ElevationSource.LEGACY_RAW;

        int isHomeIndex = cursor.getColumnIndex(KnownLocationsDbHelper.IS_HOME);
        boolean isHome = isHomeIndex != -1 && cursor.getInt(isHomeIndex) == 1;

        int idIdx = cursor.getColumnIndex(KnownLocationsDbHelper.C_ID);
        int latIdx = cursor.getColumnIndex(KnownLocationsDbHelper.LATITUDE);
        int lonIdx = cursor.getColumnIndex(KnownLocationsDbHelper.LONGITUDE);
        int nameIdx = cursor.getColumnIndex(KnownLocationsDbHelper.NAME);
        int altIdx = cursor.getColumnIndex(KnownLocationsDbHelper.ALTITUDE);
        int radIdx = cursor.getColumnIndex(KnownLocationsDbHelper.RADIUS);
        int hitIdx = cursor.getColumnIndex(KnownLocationsDbHelper.HIT_COUNT);

        return new MyLocation(
                idIdx != -1 ? cursor.getLong(idIdx) : -1L,
                latIdx != -1 ? cursor.getDouble(latIdx) : 0.0,
                lonIdx != -1 ? cursor.getDouble(lonIdx) : 0.0,
                nameIdx != -1 ? cursor.getString(nameIdx) : "",
                altIdx != -1 ? cursor.getDouble(altIdx) : 0.0,
                radIdx != -1 ? cursor.getInt(radIdx) : DEFAULT_RADIUS,
                hitIdx != -1 ? cursor.getInt(hitIdx) : 0,
                isLocked,
                source,
                isHome);
    }

    // public static Integer getStartAltitude(Context context, double latitude, double longitude)
    @Nullable
    public MyLocation getMyLocation(@NonNull LatLng latLng) {
        MyLocation myLocation = null;

        Location currentLocation = new Location("");
        currentLocation.setLatitude(latLng.latitude);
        currentLocation.setLongitude(latLng.longitude);

        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                null,
                null,
                null,
                null,
                null)) {  // sorting

            Location startLocation = new Location("");
            double minDistance = Double.MAX_VALUE;
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    int radIdx = cursor.getColumnIndex(KnownLocationsDbHelper.RADIUS);
                    int latIdx = cursor.getColumnIndex(KnownLocationsDbHelper.LATITUDE);
                    int lonIdx = cursor.getColumnIndex(KnownLocationsDbHelper.LONGITUDE);
                    if (radIdx == -1 || latIdx == -1 || lonIdx == -1) {
                        continue;
                    }

                    int radius = cursor.getInt(radIdx);
                    startLocation.setLatitude(cursor.getDouble(latIdx));
                    startLocation.setLongitude(cursor.getDouble(lonIdx));
                    float distance = currentLocation.distanceTo(startLocation);
                    if (DEBUG) Log.d(TAG, "distance to current location:" + distance);

                    if (distance < radius) { // acceptable start location
                        if (distance < minDistance) {
                            minDistance = distance;
                            myLocation = cursorToMyLocation(cursor);
                        }
                    }
                }
            }
        }

        return myLocation;
    }

    public void deleteId(long id) {
        getDatabase().delete(KnownLocationsDbHelper.TABLE,
                KnownLocationsDbHelper.C_ID + "=?",
                new String[]{id + ""});
    }

    /**
     * ATT-5889 / REQ-SET-095.5: Atomically merges source location into target location.
     * Updates target's coordinates, radius, altitude, lock status, and home base status,
     * and deletes the source location within a single SQLite transaction.
     *
     * @param targetId Primary key of target location.
     * @param sourceId Primary key of source location to be deleted.
     * @param newLat Updated latitude for target.
     * @param newLng Updated longitude for target.
     * @param newRadius Updated radius for target.
     * @param newAltitude Consolidated reference altitude.
     * @param newIsLocked Consolidated altitude lock flag.
     * @param newSource Consolidated elevation provenance.
     * @param newIsHome Consolidated home base status.
     */
    public void mergeLocations(long targetId, long sourceId, double newLat, double newLng,
                               int newRadius, double newAltitude, boolean newIsLocked,
                               @NonNull ElevationSource newSource, boolean newIsHome) {
        if (targetId == sourceId || targetId <= 0 || sourceId <= 0) {
            return;
        }
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put(KnownLocationsDbHelper.LATITUDE, newLat);
            values.put(KnownLocationsDbHelper.LONGITUDE, newLng);
            values.put(KnownLocationsDbHelper.RADIUS, newRadius);
            values.put(KnownLocationsDbHelper.ALTITUDE, newAltitude);
            values.put(KnownLocationsDbHelper.IS_LOCKED, newIsLocked ? 1 : 0);
            values.put(KnownLocationsDbHelper.SOURCE, newSource.name());
            values.put(KnownLocationsDbHelper.IS_HOME, newIsHome ? 1 : 0);

            updateId(targetId, values);
            deleteId(sourceId);

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void updateLocation(long id, @NonNull LatLng latLng) {
        ContentValues contentValues = new ContentValues();
        contentValues.put(KnownLocationsDbHelper.LATITUDE, latLng.latitude);
        contentValues.put(KnownLocationsDbHelper.LONGITUDE, latLng.longitude);

        updateId(id, contentValues);
    }

    public void updateMyLocation(long id, @NonNull MyLocation myLocation) {
        ContentValues contentValues = new ContentValues();
        contentValues.put(KnownLocationsDbHelper.NAME, myLocation.name);
        contentValues.put(KnownLocationsDbHelper.ALTITUDE, myLocation.altitude);
        contentValues.put(KnownLocationsDbHelper.LATITUDE, myLocation.latLng.latitude);
        contentValues.put(KnownLocationsDbHelper.LONGITUDE, myLocation.latLng.longitude);
        contentValues.put(KnownLocationsDbHelper.RADIUS, myLocation.radius);
        contentValues.put(KnownLocationsDbHelper.HIT_COUNT, myLocation.hitCount);
        contentValues.put(KnownLocationsDbHelper.IS_LOCKED, myLocation.isLocked ? 1 : 0);
        contentValues.put(KnownLocationsDbHelper.SOURCE, myLocation.source.name());
        contentValues.put(KnownLocationsDbHelper.IS_HOME, myLocation.isHome ? 1 : 0);

        updateId(id, contentValues);
    }

    /**
     * Atomically sets the designated home location for return navigation (REQ-MAP-034).
     * Enforces single-home exclusivity across StartLocation2Altitude.db.
     * If id <= 0, clears home designation on all rows.
     */
    public void setHomeLocation(long id) {
        SQLiteDatabase db = getDatabase();
        db.beginTransaction();
        try {
            ContentValues clearValues = new ContentValues();
            clearValues.put(KnownLocationsDbHelper.IS_HOME, 0);
            db.update(KnownLocationsDbHelper.TABLE, clearValues, null, null);

            if (id > 0) {
                ContentValues setValues = new ContentValues();
                setValues.put(KnownLocationsDbHelper.IS_HOME, 1);
                db.update(KnownLocationsDbHelper.TABLE, setValues,
                        KnownLocationsDbHelper.C_ID + "=?",
                        new String[]{String.valueOf(id)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Clears home designation from all locations.
     */
    public void clearHomeLocation() {
        setHomeLocation(0);
    }

    /**
     * Queries and returns the currently designated home location, or null if none is set.
     */
    @Nullable
    public MyLocation getHomeLocation() {
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                KnownLocationsDbHelper.IS_HOME + "=1",
                null, null, null, null, "1")) {
            return CursorUtils.mapFirst(cursor, this::cursorToMyLocation);
        }
    }

    public void updateLocation(long id, @NonNull String name, double altitude, @NonNull ElevationSource source, boolean isLocked) {
        ContentValues contentValues = new ContentValues();
        contentValues.put(KnownLocationsDbHelper.NAME, name);
        contentValues.put(KnownLocationsDbHelper.ALTITUDE, altitude);
        contentValues.put(KnownLocationsDbHelper.SOURCE, source.name());
        contentValues.put(KnownLocationsDbHelper.IS_LOCKED, isLocked ? 1 : 0);

        updateId(id, contentValues);
    }

    public void updateLocation(long id, @NonNull String name, double altitude, int radius, @NonNull ElevationSource source, boolean isLocked) {
        ContentValues contentValues = new ContentValues();
        contentValues.put(KnownLocationsDbHelper.NAME, name);
        contentValues.put(KnownLocationsDbHelper.ALTITUDE, altitude);
        contentValues.put(KnownLocationsDbHelper.RADIUS, radius);
        contentValues.put(KnownLocationsDbHelper.SOURCE, source.name());
        contentValues.put(KnownLocationsDbHelper.IS_LOCKED, isLocked ? 1 : 0);

        updateId(id, contentValues);
    }

    private void updateId(long id, ContentValues contentValues) {
        getDatabase().update(KnownLocationsDbHelper.TABLE,
                contentValues,
                KnownLocationsDbHelper.C_ID + "=?",
                new String[]{id + ""});
    }

    @Nullable
    public MyLocation getMyLocation(long myLocationId) {
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                KnownLocationsDbHelper.C_ID + "=?",
                new String[]{Long.toString(myLocationId)},
                null,
                null,
                null,
                null)) {
            return CursorUtils.mapFirst(cursor, this::cursorToMyLocation);
        }
    }

    /**
     * ATT-39 / ATT-1366 / REQ-DAT-007: Records a visit to a workout start location.
     * Increments the hit count without altering the reference altitude, preserving
     * authoritative DEM elevations, user-locked values, and established baselines.
     */
    private boolean tryIncrementExistingNamedLocation(@NonNull LatLng pos) {
        synchronized (this) {
            MyLocation existing = getMyLocation(pos);
            if (existing == null || com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(existing.name)) {
                return false;
            }
            SQLiteDatabase db = getDatabase();
            db.beginTransaction();
            try {
                ContentValues values = new ContentValues();
                values.put(KnownLocationsDbHelper.HIT_COUNT, existing.hitCount + 1);
                updateId(existing.id, values);
                if (DEBUG) Log.d(TAG, "Incremented hitCount for '" + existing.name + "' to " + (existing.hitCount + 1));
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            return true;
        }
    }

    public void learnLocation(@Nullable LatLng pos, @Nullable Double altitude, @NonNull ExtremaType type) {
        if (pos == null || altitude == null || !Double.isFinite(altitude)
                || !Double.isFinite(pos.latitude) || !Double.isFinite(pos.longitude)) return;

        // Phase 1: Single-read fast path under monitor for existing named locations (REQ-STB-048.2).
        if (tryIncrementExistingNamedLocation(pos)) return;

        // Phase 2: Resolve human-readable name strictly outside synchronized(this) and outside SQLite transactions.
        String resolvedName = com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(mContext, pos.latitude, pos.longitude);

        // Phase 3: Re-check under monitor + fast write transaction to defeat TOCTOU without blocking I/O.
        synchronized (this) {
            SQLiteDatabase db = getDatabase();
            db.beginTransaction();
            try {
                MyLocation existing = getMyLocation(pos);
                if (existing != null) {
                    ContentValues values = new ContentValues();
                    values.put(KnownLocationsDbHelper.HIT_COUNT, existing.hitCount + 1);
                    if (com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(existing.name)
                            && !com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(resolvedName)) {
                        values.put(KnownLocationsDbHelper.NAME, resolvedName);
                    }
                    updateId(existing.id, values);
                    if (DEBUG) Log.d(TAG, "Incremented hitCount for '" + existing.name + "' to " + (existing.hitCount + 1) + " (isLocked=" + existing.isLocked + ")");
                } else {
                    addNewLocation(resolvedName, (double) Math.round(altitude), DEFAULT_RADIUS, pos.latitude, pos.longitude, type, false, ElevationSource.AUTO_LEARNED);
                    if (DEBUG) Log.d(TAG, "Discovered new location at " + pos + " with altitude " + altitude + "m");
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    /**
     * ATT-1447 / REQ-DAT-015: Records an athlete-initiated workout start at the given GPS coordinate.
     * If the coordinate falls within the geofence radius of an existing known location, increments its hitCount by 1.
     * If no known location exists, discovers and creates a new location with hitCount = 1.
     */
    public void recordWorkoutStart(@Nullable LatLng pos) {
        recordWorkoutStart(pos, null);
    }

    public void recordWorkoutStart(@Nullable LatLng pos, @Nullable Double altitude) {
        if (pos == null || !Double.isFinite(pos.latitude) || !Double.isFinite(pos.longitude)) return;

        // Phase 1: Single-read fast path under monitor for existing named locations (REQ-STB-048.2).
        if (tryIncrementExistingNamedLocation(pos)) return;

        // Phase 2: Resolve human-readable name strictly outside synchronized(this) and outside SQLite transactions.
        String resolvedName = com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(mContext, pos.latitude, pos.longitude);

        // Phase 3: Re-check under monitor + fast write transaction; dispatch async healing strictly outside lock/tx.
        boolean shouldHealAsync = false;
        synchronized (this) {
            SQLiteDatabase db = getDatabase();
            db.beginTransaction();
            try {
                MyLocation existing = getMyLocation(pos);
                if (existing != null) {
                    ContentValues values = new ContentValues();
                    values.put(KnownLocationsDbHelper.HIT_COUNT, existing.hitCount + 1);
                    if (com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(existing.name)
                            && !com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(resolvedName)) {
                        values.put(KnownLocationsDbHelper.NAME, resolvedName);
                    }
                    updateId(existing.id, values);
                    if (DEBUG) Log.d(TAG, "Recorded workout start for '" + existing.name + "': hitCount incremented to " + (existing.hitCount + 1));
                } else {
                    boolean hasValidAlt = altitude != null && Double.isFinite(altitude);
                    double altToStore = hasValidAlt ? Math.round(altitude) : 0.0;
                    ElevationSource source = hasValidAlt ? ElevationSource.AUTO_LEARNED : ElevationSource.LEGACY_RAW;
                    MyLocation created = addNewLocation(resolvedName, altToStore, DEFAULT_RADIUS, pos.latitude, pos.longitude, ExtremaType.START, false, source);
                    if (created != null && source == ElevationSource.LEGACY_RAW) {
                        shouldHealAsync = true;
                    }
                    if (DEBUG) Log.d(TAG, "Recorded workout start at new location: " + resolvedName + " (hitCount = 1)");
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        if (shouldHealAsync) {
            healLegacyLocationsAsync();
        }
    }

    /**
     * ATT-1734 / REQ-DAT-016: Reconciles hitCount for all known locations against authoritative
     * workout start locations extracted from WorkoutSummaries.TABLE_EXTREMA_VALUES without pruning
     * 0-start rows (fail-safe when route start locations are not supplied).
     *
     * @param startLocations List of all recorded workout starting coordinates.
     * @return Number of locations whose hitCount was updated/reconciled.
     */
    public int reconcileHitCountsWithWorkoutSummaries(@Nullable List<LatLng> startLocations) {
        return reconcileHitCountsWithWorkoutSummaries(startLocations, null);
    }

    /**
     * ATT-1734 / ATT-10487 / REQ-DAT-016: Reconciles hitCount for all known locations against
     * authoritative workout start locations and, when [routeStartLocations] is non-null, prunes
     * non-manual, unlocked, non-home 0-start orphans that do not anchor any stored Route
     * (`d <= loc.radius`, preserving `REQ-UI-186`).
     *
     * @param startLocations List of all recorded workout starting coordinates; if null, no-op.
     * @param routeStartLocations List of all stored Route starting coordinates; if null, 0 rows are pruned.
     * @return Number of locations updated or pruned.
     */
    public int reconcileHitCountsWithWorkoutSummaries(
            @Nullable List<LatLng> startLocations,
            @Nullable List<LatLng> routeStartLocations) {
        if (startLocations == null) return 0;
        final boolean canPruneOrphans = (routeStartLocations != null);
        int reconciledCount = 0;

        synchronized (this) {
            SQLiteDatabase db = getDatabase();
            db.beginTransaction();
            try {
                List<MyLocation> locations = getAllLocations();
                for (MyLocation loc : locations) {
                    if (loc == null || loc.latLng == null) continue;
                    int count = countPointsWithinRadius(loc, startLocations, false);
                    boolean shouldPrune = canPruneOrphans
                            && count == 0
                            && !loc.isHome
                            && loc.source != ElevationSource.MANUAL_USER
                            && !loc.isLocked
                            && countPointsWithinRadius(loc, routeStartLocations, true) == 0;
                    if (shouldPrune) {
                        deleteId(loc.id);
                        reconciledCount++;
                        if (DEBUG) {
                            Log.i(TAG, "Pruned orphan 0-start location '" + loc.name + "' (id=" + loc.id + ", source=" + loc.source + ")");
                        }
                    } else if (loc.hitCount != count) {
                        ContentValues values = new ContentValues();
                        values.put(KnownLocationsDbHelper.HIT_COUNT, count);
                        updateId(loc.id, values);
                        reconciledCount++;
                        if (DEBUG) {
                            Log.i(TAG, "Reconciled hitCount for '" + loc.name + "': " + loc.hitCount + " -> " + count);
                        }
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        return reconciledCount;
    }

    private int countPointsWithinRadius(@NonNull MyLocation loc, @NonNull List<LatLng> points, boolean stopOnFirstMatch) {
        if (points.isEmpty()) return 0;
        double latDelta = loc.radius / 111139.0;
        double cosLat = Math.cos(Math.toRadians(loc.latLng.latitude));
        double lngDelta = loc.radius / (111139.0 * Math.max(0.01, Math.abs(cosLat)));
        double minLat = loc.latLng.latitude - latDelta;
        double maxLat = loc.latLng.latitude + latDelta;
        double minLng = loc.latLng.longitude - lngDelta;
        double maxLng = loc.latLng.longitude + lngDelta;

        int count = 0;
        for (LatLng pos : points) {
            if (pos == null) continue;
            if (pos.latitude < minLat || pos.latitude > maxLat ||
                    pos.longitude < minLng || pos.longitude > maxLng) {
                continue;
            }
            float dist = com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.Companion.distanceBetween(loc.latLng, pos);
            if (dist <= loc.radius) {
                count++;
                if (stopOnFirstMatch) {
                    return 1;
                }
            }
        }
        return count;
    }

    /**
     * ATT-1366 / REQ-DAT-007: Atomically upserts a location within the spatial geofence radius.
     * Prevents TOCTOU race conditions between concurrent sensor starts and asynchronous DEM resolution.
     */
    @Nullable
    public MyLocation upsertLocationByGeofence(@NonNull LatLng latLng, double altitude, @NonNull String name,
                                              @NonNull ExtremaType type, @NonNull ElevationSource source, boolean isLocked) {
        synchronized (this) {
            SQLiteDatabase db = getDatabase();
            db.beginTransaction();
            try {
                MyLocation existing = getMyLocation(latLng);
                if (existing != null) {
                    if (!existing.isLocked || source == ElevationSource.MANUAL_USER) {
                        ContentValues values = new ContentValues();
                        values.put(KnownLocationsDbHelper.ALTITUDE, altitude);
                        values.put(KnownLocationsDbHelper.SOURCE, source.name());
                        values.put(KnownLocationsDbHelper.IS_LOCKED, isLocked ? 1 : 0);
                        if (!name.isEmpty() && (!existing.isLocked || !com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(name))) {
                            values.put(KnownLocationsDbHelper.NAME, name);
                        }
                        updateId(existing.id, values);
                    } else if (com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(existing.name)
                            && !com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(name)) {
                        ContentValues values = new ContentValues();
                        values.put(KnownLocationsDbHelper.NAME, name);
                        updateId(existing.id, values);
                    }
                    db.setTransactionSuccessful();
                    return getMyLocation(existing.id);
                } else {
                    int initialHitCount = (source == ElevationSource.MANUAL_USER) ? 0 : 1;
                    MyLocation created = addNewLocation(name, altitude, DEFAULT_RADIUS, latLng.latitude, latLng.longitude, type, isLocked, source, initialHitCount);
                    db.setTransactionSuccessful();
                    return created;
                }
            } finally {
                db.endTransaction();
            }
        }
    }

    /**
     * Queries all unlocked legacy locations requiring DEM elevation healing (REQ-DAT-014).
     */
    @NonNull
    public List<MyLocation> getLegacyLocations() {
        String whereClause = KnownLocationsDbHelper.IS_LOCKED + "=0 AND ("
                + KnownLocationsDbHelper.SOURCE + "=? OR "
                + KnownLocationsDbHelper.SOURCE + "=? OR "
                + KnownLocationsDbHelper.SOURCE + " IS NULL)";
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                whereClause,
                new String[]{ElevationSource.LEGACY_RAW.name(), ElevationSource.AUTO_LEARNED.name()},
                null,
                null,
                null)) {
            return CursorUtils.mapList(cursor, this::cursorToMyLocation);
        }
    }

    /**
     * Executes batch healing of unlocked legacy locations using the default ElevationService (REQ-DAT-014).
     */
    public int healLegacyLocations() {
        return healLegacyLocations(ElevationService.getInstance());
    }

    /**
     * Executes batch healing of unlocked legacy locations with the provided ElevationService.
     * Chunks requests into batches of 50 to guarantee URL length limits are respected.
     */
    public int healLegacyLocations(@NonNull ElevationService elevationService) {
        List<MyLocation> legacyLocations = getLegacyLocations();
        if (legacyLocations.isEmpty()) {
            return 0;
        }

        final int CHUNK_SIZE = 50;
        int totalHealed = 0;

        for (int i = 0; i < legacyLocations.size(); i += CHUNK_SIZE) {
            int end = Math.min(i + CHUNK_SIZE, legacyLocations.size());
            List<MyLocation> chunk = legacyLocations.subList(i, end);

            List<LatLng> coordinates = new LinkedList<>();
            for (MyLocation loc : chunk) {
                coordinates.add(loc.latLng);
            }

            ElevationResult result = elevationService.fetchBatchElevations(coordinates);
            if (result instanceof ElevationResult.BatchSuccess batchSuccess) {
                List<Double> elevations = batchSuccess.getElevations();
                int count = Math.min(chunk.size(), elevations.size());
                // Resolve placeholder names strictly outside synchronized(this) and SQLite transactions (REQ-STB-048.2).
                String[] resolvedNames = new String[count];
                for (int j = 0; j < count; j++) {
                    if (elevations.get(j) != null) {
                        MyLocation loc = chunk.get(j);
                        if (com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(loc.name)) {
                            String candidate = com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(
                                    mContext, loc.latLng.latitude, loc.latLng.longitude);
                            if (!com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(candidate)) {
                                resolvedNames[j] = candidate;
                            }
                        }
                    }
                }
                synchronized (this) {
                    SQLiteDatabase db = getDatabase();
                    db.beginTransaction();
                    int chunkHealed = 0;
                    try {
                        for (int j = 0; j < count; j++) {
                            Double elevation = elevations.get(j);
                            if (elevation != null) {
                                MyLocation loc = chunk.get(j);
                                // REQ-STB-048.2: Re-read under monitor + tx to defeat TOCTOU against concurrent lock/rename/delete.
                                MyLocation current = getMyLocation(loc.id);
                                if (current == null || current.isLocked) {
                                    continue;
                                }
                                ContentValues values = new ContentValues();
                                values.put(KnownLocationsDbHelper.ALTITUDE, elevation);
                                values.put(KnownLocationsDbHelper.SOURCE, ElevationSource.INTERNET_DEM.name());
                                if (resolvedNames[j] != null
                                        && com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(current.name)) {
                                    values.put(KnownLocationsDbHelper.NAME, resolvedNames[j]);
                                }
                                updateId(loc.id, values);
                                chunkHealed++;
                            }
                        }
                        db.setTransactionSuccessful();
                    } finally {
                        db.endTransaction();
                    }
                    totalHealed += chunkHealed;
                }
            } else {
                Log.w(TAG, "Failed to batch heal legacy location chunk: " + result);
            }
        }

        if (DEBUG) Log.i(TAG, "Healed " + totalHealed + " of " + legacyLocations.size() + " legacy locations with Open-Meteo DEM elevations.");
        return totalHealed;
    }

    /**
     * Asynchronously executes batch healing of legacy locations in a background thread (REQ-DAT-014).
     * Protected by session-level idempotency to prevent redundant concurrent runs.
     */
    public void healLegacyLocationsAsync() {
        if (!sHealingDispatched.compareAndSet(false, true)) {
            if (DEBUG) Log.d(TAG, "Legacy location batch healing already dispatched this session.");
            return;
        }
        new Thread(() -> {
            try {
                healLegacyLocations();
            } catch (Exception e) {
                Log.w(TAG, "Background legacy location healing failed: " + e.getMessage());
            }
        }, "LegacyLocationHealer").start();
    }

    @NonNull
    public List<MyLocation> getAllLocations() {
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                null,
                null,
                null,
                null,
                KnownLocationsDbHelper.HIT_COUNT + " DESC, " + KnownLocationsDbHelper.NAME + " ASC")) {
            return CursorUtils.mapList(cursor, this::cursorToMyLocation);
        }
    }

    @NonNull
    public List<String> getMyLocationNameList() {
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                null,
                null,
                null,
                null,
                null,
                null)) {
            return CursorUtils.mapList(cursor, c -> {
                int colIdx = c.getColumnIndex(KnownLocationsDbHelper.NAME);
                return colIdx != -1 ? c.getString(colIdx) : "";
            });
        }
    }

    @NonNull
    public List<NamedLatLng> getLocationsList(@NonNull ExtremaType extremaType) {
        try (Cursor cursor = getDatabase().query(KnownLocationsDbHelper.TABLE,
                null,
                KnownLocationsDbHelper.EXTREMA_TYPE + "=?",
                new String[]{extremaType.name()},
                null,
                null,
                null,
                null)) {
            return CursorUtils.mapList(cursor, c -> {
                int latIdx = c.getColumnIndex(KnownLocationsDbHelper.LATITUDE);
                int lonIdx = c.getColumnIndex(KnownLocationsDbHelper.LONGITUDE);
                int nameIdx = c.getColumnIndex(KnownLocationsDbHelper.NAME);
                double latitude = latIdx != -1 ? c.getDouble(latIdx) : 0.0;
                double longitude = lonIdx != -1 ? c.getDouble(lonIdx) : 0.0;
                String name = nameIdx != -1 ? c.getString(nameIdx) : "";
                return new NamedLatLng(new LatLng(latitude, longitude), name);
            });
        }
    }

    public static class MyLocation {
        public final long id;
        @NonNull
        public final LatLng latLng;
        public String name;
        public double altitude;
        public int radius;
        public int hitCount;
        public final boolean isLocked;
        @NonNull
        public final ElevationSource source;
        public final boolean isHome;

        public MyLocation(long id, double lat, double lng, String name, double altitude, int radius, int hitCount) {
            this(id, lat, lng, name, altitude, radius, hitCount, false, ElevationSource.LEGACY_RAW, false);
        }

        public MyLocation(long id, double lat, double lng, String name, double altitude, int radius, int hitCount, boolean isLocked, @NonNull ElevationSource source) {
            this(id, lat, lng, name, altitude, radius, hitCount, isLocked, source, false);
        }

        public MyLocation(long id, double lat, double lng, String name, double altitude, int radius, int hitCount, boolean isLocked, @NonNull ElevationSource source, boolean isHome) {
            this.id = id;
            latLng = new LatLng(lat, lng);
            this.name = name;
            this.altitude = altitude;
            this.radius = radius;
            this.hitCount = hitCount;
            this.isLocked = isLocked;
            this.source = source != null ? source : ElevationSource.LEGACY_RAW;
            this.isHome = isHome;
        }
    }

    public record NamedLatLng(LatLng latLng, String name) {
    }


    ////////////////////////////////////////////////////////////////////////////////////////////////
    // finally, the database itself
    ////////////////////////////////////////////////////////////////////////////////////////////////

    public static class KnownLocationsDbHelper extends SQLiteOpenHelper {
        public static final String DB_NAME = "StartLocation2Altitude.db";
        public static final int DB_VERSION = 6;
        public static final String TABLE = "StartLocation2Altitude";
        public static final String C_ID = BaseColumns._ID;
        public static final String NAME = "name";
        public static final String EXTREMA_TYPE = "extremumType";
        public static final String ALTITUDE = "altitude";
        public static final String LONGITUDE = "longitude";
        public static final String LATITUDE = "latitude";
        public static final String RADIUS = "radius";
        public static final String HIT_COUNT = "hitCount";
        public static final String IS_LOCKED = "is_locked";
        public static final String SOURCE = "source";
        public static final String IS_HOME = "is_home";
        protected static final String TAG = KnownLocationsDbHelper.class.getName();
        protected static final boolean DEBUG = BANALService.getDebug(false);
        protected static final String CREATE_TABLE_V4 = "create table " + TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + NAME + " text,"
                + EXTREMA_TYPE + " text,"
                + ALTITUDE + " real,"
                + LONGITUDE + " real,"
                + LATITUDE + " real,"
                + RADIUS + " int,"
                + HIT_COUNT + " int)";
        protected static final String CREATE_TABLE_V5 = "create table " + TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + NAME + " text,"
                + EXTREMA_TYPE + " text,"
                + ALTITUDE + " real,"
                + LONGITUDE + " real,"
                + LATITUDE + " real,"
                + RADIUS + " int,"
                + HIT_COUNT + " int,"
                + IS_LOCKED + " integer default 0,"
                + SOURCE + " text default 'LEGACY_RAW')";
        protected static final String CREATE_TABLE_V6 = "create table " + TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + NAME + " text,"
                + EXTREMA_TYPE + " text,"
                + ALTITUDE + " real,"
                + LONGITUDE + " real,"
                + LATITUDE + " real,"
                + RADIUS + " int,"
                + HIT_COUNT + " int,"
                + IS_LOCKED + " integer default 0,"
                + SOURCE + " text default 'LEGACY_RAW',"
                + IS_HOME + " integer default 0)";

        // Constructor
        public KnownLocationsDbHelper(Context context) {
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
            db.execSQL(CREATE_TABLE_V6);
            if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_TABLE_V6);
        }

        private void addColumn(@NonNull SQLiteDatabase db, String column, String type) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + column + " " + type + ";");
        }

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {

            if (oldVersion < 2) {
                addColumn(db, RADIUS, "int");

                ContentValues contentValues = new ContentValues();
                contentValues.put(RADIUS, DEFAULT_RADIUS);
                db.update(TABLE, contentValues, null, null);
            }

            if (oldVersion < 3) {
                addColumn(db, EXTREMA_TYPE, "text");

                ContentValues contentValues = new ContentValues();
                contentValues.put(EXTREMA_TYPE, ExtremaType.START.name());
                db.update(TABLE, contentValues, null, null);
            }

            if (oldVersion < 4) {
                addColumn(db, HIT_COUNT, "int");
                db.execSQL("ALTER TABLE " + TABLE + " RENAME TO tmp_" + TABLE + ";");
                db.execSQL(CREATE_TABLE_V4);
                db.execSQL("INSERT INTO " + TABLE + " (" + C_ID + ", " + NAME + ", " + EXTREMA_TYPE + ", " + ALTITUDE + ", " + LONGITUDE + ", " + LATITUDE + ", " + RADIUS + ", " + HIT_COUNT + ") " +
                        "SELECT " + C_ID + ", " + NAME + ", " + EXTREMA_TYPE + ", CAST(" + ALTITUDE + " AS REAL), " + LONGITUDE + ", " + LATITUDE + ", " + RADIUS + ", 1 FROM tmp_" + TABLE + ";");
                db.execSQL("DROP TABLE tmp_" + TABLE + ";");
            }

            if (oldVersion < 5) {
                addColumn(db, IS_LOCKED, "integer default 0");
                addColumn(db, SOURCE, "text default 'LEGACY_RAW'");
            }

            if (oldVersion < 6) {
                addColumn(db, IS_HOME, "integer default 0");
            }
        }

        @Override
        public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
            SqliteConnectionConfig.throwUnsupportedDowngrade(DB_NAME, oldVersion, newVersion);
        }
    }


}
