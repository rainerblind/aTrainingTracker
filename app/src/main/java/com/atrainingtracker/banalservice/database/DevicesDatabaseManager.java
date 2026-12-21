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
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Build;
import android.provider.BaseColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.HrmSensorCapabilityHelper;
import com.atrainingtracker.banalservice.devices.Manufacturer;
import com.atrainingtracker.banalservice.devices.PairedRemoteDeviceRecord;
import com.atrainingtracker.banalservice.devices.SensorOrdering;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikePowerDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.database.CursorProvider;
import com.atrainingtracker.database.DatabaseConstants;
import com.atrainingtracker.util.CursorUtils;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GooglePlayServicesUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import com.atrainingtracker.database.BaseDatabaseManager;
import com.atrainingtracker.database.SqliteSchemaUtils;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DevicesDatabaseManager extends BaseDatabaseManager<DevicesDatabaseManager.DevicesDbHelper> {
    private static final String TAG = DevicesDatabaseManager.class.getName();
    private static final boolean DEBUG = BANALService.getDebug(false);

    public interface BatteryUpdateListener { void onBatteryUpdated(long deviceId, int percentage); }
    private static volatile BatteryUpdateListener sBatteryUpdateListener;
    public static void setBatteryUpdateListener(@Nullable BatteryUpdateListener listener) { sBatteryUpdateListener = listener; }

    // --- Modern Singleton Pattern ---
    private static volatile DevicesDatabaseManager cInstance;
    private final Context mContext;

    @androidx.annotation.VisibleForTesting
    protected DevicesDatabaseManager(@NonNull Context context) {
        super(new DevicesDbHelper(context.getApplicationContext()));
        this.mContext = context.getApplicationContext();
    }

    @NonNull
    public static DevicesDatabaseManager getInstance(@NonNull Context context) {
        if (cInstance == null) {
            synchronized (DevicesDatabaseManager.class) {
                if (cInstance == null) {
                    cInstance = new DevicesDatabaseManager(context);
                }
            }
        }
        return cInstance;
    }

    @androidx.annotation.VisibleForTesting
    public static void resetForTesting() {
        synchronized (DevicesDatabaseManager.class) {
            if (cInstance != null) {
                try {
                    cInstance.closeDatabase();
                } catch (Throwable ignored) {
                }
                cInstance = null;
            }
        }
    }
    // --- End of Singleton Pattern ---


    // Simple helper class (can be a static inner class or separate file)
    public static class RemoteDeviceUIDataCacheItem {
        public long id;
        public String name;
        public DeviceType type;
        public Protocol protocol;
        public RemoteDeviceUIDataCacheItem(long id, String name, DeviceType type, Protocol protocol) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.protocol = protocol;
        }
    }

    public List<RemoteDeviceUIDataCacheItem> getAllDevicesForCache() {
        List<RemoteDeviceUIDataCacheItem> list = new ArrayList<>();
        try (Cursor cursor = getCursorForAllDevices()) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(cursor.getColumnIndex(DevicesDbHelper.C_ID));
                    String name = BleDisStringSanitizer.sanitize(cursor.getString(cursor.getColumnIndex(DevicesDbHelper.NAME)));
                    DeviceType deviceType = DeviceType.fromPersistedNameOrNull(cursor.getString(cursor.getColumnIndex(DevicesDbHelper.DEVICE_TYPE)));
                    Protocol protocol = EnumUtils.safeValueOfOrNull(Protocol.class, cursor.getString(cursor.getColumnIndex(DevicesDbHelper.PROTOCOL)), TAG);
                    if (deviceType == null || protocol == null) {
                        Log.w(TAG, "Skipping device with invalid DeviceType or Protocol at id " + id);
                        continue;
                    }
                    list.add(new RemoteDeviceUIDataCacheItem(id, name, deviceType, protocol));
                }
            }
        }
        return list;
    }



    @CursorProvider
    public Cursor getDeviceCursor(long deviceId) {
        return getDatabase().query(DevicesDbHelper.DEVICES,
                null,
                DevicesDbHelper.C_ID + "=?",
                new String[]{Long.toString(deviceId)},
                null,
                null,
                null);
    }

    @CursorProvider
    public Cursor getCursorForAllDevices() {
        return getDatabase().query(
                DevicesDbHelper.DEVICES,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    public boolean isANTDeviceInDB(DeviceType deviceType, int antDeviceNumber) {
        if (DEBUG) Log.d(TAG, "isANTDeviceInDB");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.ANT_DEVICE_NUMBER + "=?",
                new String[]{Protocol.ANT_PLUS.name(), deviceType.name(), Integer.toString(antDeviceNumber)},
                null,
                null,
                null)) {
            return cursor != null && cursor.getCount() > 0;
        }
    }

    public boolean haveTemperatureDevice() {
        if (DEBUG) Log.i(TAG, "haveTemperatureDevice");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.DEVICE_TYPE + "=?",
                new String[]{DeviceType.ENVIRONMENT.name()},
                null,
                null,
                null)) {
            return cursor != null && cursor.getCount() > 0;
        }
    }

    public boolean haveHeartRateDevice() {
        if (DEBUG) Log.i(TAG, "haveHeartRateDevice");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.DEVICE_TYPE + "=?",
                new String[]{DeviceType.HRM.name()},
                null,
                null,
                null)) {
            return cursor != null && cursor.getCount() > 0;
        }
    }

    public long getDeviceId(DeviceType deviceType, int antDeviceNumber) {
        if (DEBUG) Log.d(TAG, "getDeviceId");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.ANT_DEVICE_NUMBER + "=?",
                new String[]{Protocol.ANT_PLUS.name(), deviceType.name(), Integer.toString(antDeviceNumber)},
                null,
                null,
                null)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.INVALID_ID, c -> {
                int colIdx = c.getColumnIndex(DevicesDbHelper.C_ID);
                return colIdx >= 0 ? c.getLong(colIdx) : DatabaseConstants.INVALID_ID;
            });
        }
    }

    public boolean isBluetoothDeviceInDB(DeviceType deviceType, String bluetooth_address) {
        if (DEBUG) Log.d(TAG, "isBluetoothDeviceInDB");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.BT_ADDRESS + "=?",
                new String[]{Protocol.BLUETOOTH_LE.name(), deviceType.name(), bluetooth_address},
                null,
                null,
                null)) {
            return cursor != null && cursor.getCount() > 0;
        }
    }

    public long getDeviceId(DeviceType deviceType, String bluetooth_address) {
        if (DEBUG) Log.d(TAG, "getDeviceId");

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.BT_ADDRESS + "=?",
                new String[]{Protocol.BLUETOOTH_LE.name(), deviceType.name(), bluetooth_address},
                null,
                null,
                null)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.INVALID_ID, c -> {
                int colIdx = c.getColumnIndex(DevicesDbHelper.C_ID);
                return colIdx >= 0 ? c.getLong(colIdx) : DatabaseConstants.INVALID_ID;
            });
        }
    }

    /**
     * Maximum number of simultaneously paired external (BLE/ANT+) devices allowed on the Free Core tier (REQ-SET-083, ATT-9931).
     * Internal smartphone sensors ({@link Protocol#SMARTPHONE}) are permanently free and excluded from this limit.
     */
    public static final int MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1;

    /**
     * Returns the total number of paired devices across all protocols (SMARTPHONE, BLUETOOTH_LE, ANT_PLUS).
     * Note: Free Core quota evaluation uses external BLE/ANT+ devices only (see {@link #MAX_FREE_EXTERNAL_PAIRED_DEVICES}).
     *
     * @return count of devices currently marked paired.
     */
    public int getPairedDevicesCount() {
        if (DEBUG) Log.d(TAG, "getPairedDevicesCount()");
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return 0;
        }
        try (Cursor cursor = db.rawQuery(
                "SELECT COUNT(*) FROM " + DevicesDbHelper.DEVICES + " WHERE " + DevicesDbHelper.PAIRED + " > 0", null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error counting paired devices", e);
        }
        return 0;
    }

    /**
     * Checks if at least one real, paired remote device (protocol ANT+ or Bluetooth LE with paired > 0)
     * exists in the database (REQ-UI-259).
     *
     * @return true if at least one paired remote device is registered in SQLite, false otherwise.
     */
    public boolean hasPairedRemoteDevices() {
        if (DEBUG) Log.d(TAG, "hasPairedRemoteDevices()");
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        try (Cursor cursor = db.query(
                DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PAIRED + " > 0 AND (" + DevicesDbHelper.PROTOCOL + "=? OR " + DevicesDbHelper.PROTOCOL + "=?)",
                new String[]{Protocol.ANT_PLUS.name(), Protocol.BLUETOOTH_LE.name()},
                null,
                null,
                null,
                "1"
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking paired remote devices", e);
            return false;
        }
    }

    /**
     * Checks whether at least one paired wheel speed sensor exists (ATT-7751 / REQ-SEN-028.4).
     */
    public boolean hasPairedWheelSpeedSensor() {
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        try (Cursor cursor = db.query(
                DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PAIRED + " > 0 AND (" + DevicesDbHelper.DEVICE_TYPE + "=? OR " + DevicesDbHelper.DEVICE_TYPE + "=?)",
                new String[]{DeviceType.BIKE_SPEED.name(), DeviceType.BIKE_SPEED_AND_CADENCE.name()},
                null,
                null,
                null,
                "1"
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking paired wheel speed sensor", e);
            return false;
        }
    }

    /**
     * Checks whether at least one paired Bluetooth LE device exists in the database (ATT-3998 / REQ-PRI-006).
     *
     * @return true if at least one paired Bluetooth LE device is registered in SQLite, false otherwise.
     */
    public boolean hasPairedBluetoothDevices() {
        if (DEBUG) Log.d(TAG, "hasPairedBluetoothDevices()");
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        try (Cursor cursor = db.query(
                DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PAIRED + " > 0 AND " + DevicesDbHelper.PROTOCOL + "=?",
                new String[]{Protocol.BLUETOOTH_LE.name()},
                null,
                null,
                null,
                "1"
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking paired Bluetooth devices", e);
            return false;
        }
    }

    /**
     * Checks whether at least one paired Heart Rate (HRM) device exists in the database (ATT-7532 / REQ-UI-525.2).
     *
     * @return true if at least one paired HRM device is registered in SQLite, false otherwise.
     */
    public boolean hasPairedHeartRateDevices() {
        if (DEBUG) Log.d(TAG, "hasPairedHeartRateDevices()");
        SQLiteDatabase db = getDatabase();
        if (db == null || !db.isOpen()) {
            return false;
        }
        try (Cursor cursor = db.query(
                DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PAIRED + " > 0 AND " + DevicesDbHelper.DEVICE_TYPE + "=?",
                new String[]{DeviceType.HRM.name()},
                null,
                null,
                null,
                "1"
        )) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking paired heart rate devices", e);
            return false;
        }
    }

    public DeviceIdAndNameLists getDeviceIdAndNameLists(SensorType sensorType) {
        if (DEBUG) Log.i(TAG, "getDeviceIdAndNameLists(" + sensorType + ")");

        Set deviceTypeSet = DeviceType.getDeviceTypeList(sensorType);

        if (deviceTypeSet == null) {
            return null;
        }

        LinkedList<Long> deviceIdsList = new LinkedList<>();
        LinkedList<String> namesList = new LinkedList<>();

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                null,
                null,
                null,
                null,
                null,
                null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    DeviceType deviceType = DeviceType.fromPersistedNameOrNull(cursor.getString(cursor.getColumnIndex(DevicesDbHelper.DEVICE_TYPE)));
                    if (deviceType == null) {
                        continue;
                    }
                    long deviceId = cursor.getLong(cursor.getColumnIndex(DevicesDbHelper.C_ID));

                    if (deviceTypeSet.contains(deviceType)) {
                        if (DEBUG) Log.i(TAG, "checking " + deviceType);

                        if (deviceType == DeviceType.BIKE_POWER) {  // Ok, a Bike Power Sensor.  Here, we have to check the flags
                            int sensorFlags = getBikePowerSensorFlags(deviceId);
                            switch (sensorType) {
                                case CADENCE:
                                    if (!BikePowerSensorsHelper.isCrankRevolutionDataSupported(sensorFlags)) {
                                        continue;
                                    }
                                    break;

                                case DISTANCE_m:
                                case DISTANCE_m_LAP:
                                    if (!(BikePowerSensorsHelper.isWheelDistanceDataSupported(sensorFlags)
                                            || BikePowerSensorsHelper.isWheelRevolutionDataSupported(sensorFlags))) {
                                        continue;
                                    }
                                    break;

                                case PACE_spm:
                                case SPEED_mps:
                                    if (!(BikePowerSensorsHelper.isWheelSpeedDataSupported(sensorFlags)
                                            || BikePowerSensorsHelper.isWheelRevolutionDataSupported(sensorFlags))) {
                                        continue;
                                    }
                                    break;

                                case PEDAL_POWER_BALANCE:
                                    if (!BikePowerSensorsHelper.isPowerBalanceSupported(sensorFlags)) {
                                        continue;
                                    }
                                    break;

                                case PEDAL_SMOOTHNESS_L:
                                case PEDAL_SMOOTHNESS_R:
                                case PEDAL_SMOOTHNESS:
                                    if (!BikePowerSensorsHelper.isPedalSmoothnessSupported(sensorFlags)) {
                                        continue;
                                    }
                                    break;

                                case TORQUE:
                                    if (!BikePowerSensorsHelper.isTorqueDataSupported(sensorFlags)) {
                                        continue;
                                    }
                                    break;

                                case TORQUE_EFFECTIVENESS_L:
                                case TORQUE_EFFECTIVENESS_R:
                                    if (!BikePowerSensorsHelper.isTorqueEffectivenessSupported(sensorFlags)) {
                                        continue;
                                    }
                                    break;

                                case POWER:
                                    break; // always add
                            }
                        } else if (deviceType == DeviceType.HRM) {
                            int protocolIdx = cursor.getColumnIndex(DevicesDbHelper.PROTOCOL);
                            int nameIdx = cursor.getColumnIndex(DevicesDbHelper.NAME);
                            int mfgIdx = cursor.getColumnIndex(DevicesDbHelper.MANUFACTURER_NAME);
                            int btAddrIdx = cursor.getColumnIndex(DevicesDbHelper.BT_ADDRESS);
                            Protocol protocol = protocolIdx >= 0
                                    ? EnumUtils.safeValueOfOrNull(Protocol.class, cursor.getString(protocolIdx), TAG)
                                    : null;
                            String name = nameIdx >= 0 ? BleDisStringSanitizer.sanitize(cursor.getString(nameIdx)) : null;
                            String manufacturer = mfgIdx >= 0 ? BleDisStringSanitizer.sanitize(cursor.getString(mfgIdx)) : null;
                            String btAddress = btAddrIdx >= 0 ? cursor.getString(btAddrIdx) : null;
                            int imuIdx = cursor.getColumnIndex(DevicesDbHelper.POLAR_LIVE_IMU_ENABLED);
                            boolean liveImu = imuIdx >= 0 && !cursor.isNull(imuIdx) && cursor.getInt(imuIdx) == 1;
                            if (!HrmSensorCapabilityHelper.isSensorSupported(mContext, sensorType, protocol, name, manufacturer, btAddress, liveImu)) {
                                continue;
                            }
                        }

                        // now, add the deviceId and the name of the device
                        String sanitizedDeviceName = BleDisStringSanitizer.sanitize(cursor.getString(cursor.getColumnIndex(DevicesDbHelper.NAME)));
                        if (DEBUG) Log.i(TAG, "adding deviceId: " + deviceId + ", name: " + sanitizedDeviceName);
                        deviceIdsList.add(deviceId);
                        namesList.add(sanitizedDeviceName);
                    }
                }
            }
        }

        return new DeviceIdAndNameLists(deviceIdsList, namesList);
    }

    /**
     * @return the id of the device within the database or -1 if the device is already in the database or -2 when an SQLException was caught.
     */
    public long insertNewAntDeviceIntoDB(DeviceType deviceType, String name, int antDeviceNumber, boolean paired, String manufacturer, int batteryPercentage) {
        if (DEBUG)
            Log.d(TAG, "insertNewAntDeviceIntoDB: " + deviceType + " " + name + " " + antDeviceNumber);

        long result = -1;

        SQLiteDatabase db = getDatabase();

        // first, check whether device is already in database
        try (Cursor cursor = db.query(DevicesDbHelper.DEVICES,
                null,
                DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.ANT_DEVICE_NUMBER + "=?",
                new String[]{deviceType.name(), Integer.toString(antDeviceNumber)},
                null,
                null,
                null)) {

            if (cursor != null && cursor.getCount() > 0) {
                // device already known
                // => do nothing
                if (DEBUG) Log.d(TAG, "initDB: device already known");
                result = -1;
            } else {  // device not yet known (that should be the case)
                try {
                    ContentValues values = new ContentValues();
                    values.put(DevicesDbHelper.PROTOCOL, Protocol.ANT_PLUS.name());
                    values.put(DevicesDbHelper.ANT_DEVICE_NUMBER, antDeviceNumber);
                    values.put(DevicesDbHelper.DEVICE_TYPE, deviceType.name());
                    values.put(DevicesDbHelper.PAIRED, paired);
                    values.put(DevicesDbHelper.NAME, BleDisStringSanitizer.sanitize(name));
                    values.put(DevicesDbHelper.MANUFACTURER_NAME, BleDisStringSanitizer.sanitize(manufacturer));
                    values.put(DevicesDbHelper.CALIBRATION_FACTOR, deviceType.getDefaultCalibrationFactor());
                    values.put(DevicesDbHelper.LAST_ACTIVE, getLastActiveString());
                    values.put(DevicesDbHelper.LAST_BATTERY_PERCENTAGE, batteryPercentage);

                    result = db.insert(DevicesDbHelper.DEVICES, null, values);
                } catch (SQLException e) {
                    Log.e(TAG, "Error while writing" + e);
                    result = -2;
                }
            }
        }

        return result;
    }

    public long insertNewBluetoothDeviceIntoDB(DeviceType deviceType,
                                                      String bluetoothMACAddress,
                                                      String name,
                                                      String manufacturer,
                                                      int batteryPercentage,
                                                      boolean paired) {
        if (DEBUG)
            Log.d(TAG, "insertNewBluetoothDeviceIntoDB: " + deviceType + " " + name + " " + bluetoothMACAddress);

        long result = -1;

        SQLiteDatabase db = getDatabase();

        // first, check whether device is already in database
        try (Cursor cursor = db.query(DevicesDbHelper.DEVICES,
                null,
                DevicesDbHelper.DEVICE_TYPE + "=? AND " + DevicesDbHelper.BT_ADDRESS + "=?",
                new String[]{deviceType.name(), bluetoothMACAddress},
                null,
                null,
                null)) {

            if (cursor != null && cursor.getCount() > 0) {
                // device already known
                // => do nothing
                if (DEBUG) Log.d(TAG, "initDB: device already known");
                result = -1;
            } else {  // device not yet known (that should be the case)
                try {
                    ContentValues values = new ContentValues();
                    values.put(DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name());
                    values.put(DevicesDbHelper.BT_ADDRESS, bluetoothMACAddress);
                    values.put(DevicesDbHelper.DEVICE_TYPE, deviceType.name());
                    values.put(DevicesDbHelper.PAIRED, paired);
                    values.put(DevicesDbHelper.NAME, BleDisStringSanitizer.sanitize(name));
                    values.put(DevicesDbHelper.MANUFACTURER_NAME, BleDisStringSanitizer.sanitize(manufacturer));
                    values.put(DevicesDbHelper.CALIBRATION_FACTOR, deviceType.getDefaultCalibrationFactor());
                    values.put(DevicesDbHelper.LAST_ACTIVE, getLastActiveString());
                    if (batteryPercentage >= 0) {
                        values.put(DevicesDbHelper.LAST_BATTERY_PERCENTAGE, batteryPercentage);
                    }

                    result = db.insert(DevicesDbHelper.DEVICES, null, values);
                } catch (SQLException e) {
                    Log.e(TAG, "Error while writing" + e);
                    result = -2;
                }
            }
        }

        return result;
    }

    /**
     * get the calibration factor from the database
     **/
    public double getCalibrationFactor(long deviceID) {
        if (DEBUG) Log.d(TAG, "readCalibrationFactor");

        double calibrationFactor = 1;
        boolean found = false;

        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = getCursor(db, deviceID, DevicesDbHelper.CALIBRATION_FACTOR)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                calibrationFactor = cursor.getDouble(0);
                found = true;
            }
        }

        if (!found) {
            if (DEBUG) Log.d(TAG, "readCalibrationFactor: device calibration factor is missing or NULL");
            try (Cursor fallbackCursor = getCursor(db, deviceID, DevicesDbHelper.DEVICE_TYPE)) {
                if (fallbackCursor != null && fallbackCursor.moveToFirst() && !fallbackCursor.isNull(0)) {
                    DeviceType deviceType = DeviceType.fromPersistedNameOrNull(fallbackCursor.getString(0));
                    if (deviceType != null) {
                        calibrationFactor = deviceType.getDefaultCalibrationFactor();
                    }
                }
            }
        }

        return calibrationFactor;
    }

    public double getBaselineCircumference(long deviceID) {
        double baseline = 0.0;
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = getCursor(db, deviceID, DevicesDbHelper.BASELINE_CIRCUMFERENCE)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                baseline = cursor.getDouble(0);
            }
        }
        return baseline;
    }

    public void setBaselineCircumference(long deviceID, double baselineCircumference) {
        SQLiteDatabase db = getDatabase();
        ContentValues values = new ContentValues();
        values.put(DevicesDbHelper.BASELINE_CIRCUMFERENCE, baselineCircumference);
        db.update(DevicesDbHelper.DEVICES, values, DevicesDbHelper.C_ID + "=?", new String[]{String.valueOf(deviceID)});
    }

    /**
     * Sentinel persisted in {@link DevicesDbHelper#BASELINE_CIRCUMFERENCE} when the user explicitly
     * resets the iTPMS tire-pressure baseline, arming silent GNSS calibration on the next ride
     * without backfilling legacy history (REQ-SEN-036.4, ATT-9948).
     */
    public static final double BASELINE_PENDING_RECALIBRATION = -1.0;

    public void resetBaselineCircumference(long deviceID) {
        setBaselineCircumference(deviceID, BASELINE_PENDING_RECALIBRATION);
    }

    /** Atomically updates calibration factor and arms next-ride baseline recalibration (`REQ-SET-147.5`). */
    public int resetBaselineCircumferenceWithCalibration(long deviceID, double circumferenceMeters) {
        ContentValues values = new ContentValues();
        values.put(DevicesDbHelper.CALIBRATION_FACTOR, circumferenceMeters);
        values.put(DevicesDbHelper.BASELINE_CIRCUMFERENCE, BASELINE_PENDING_RECALIBRATION);
        return updateDeviceFields(deviceID, values);
    }

    /** Updates validated fields on a device row (`REQ-SET-147.5`). */
    public int updateDeviceFields(long deviceID, @NonNull ContentValues values) {
        if (values.size() == 0) return 0;
        return getDatabase().update(DevicesDbHelper.DEVICES, values,
                DevicesDbHelper.C_ID + "=?", new String[]{Long.toString(deviceID)});
    }

    /** Returns all paired remote devices for {@code protocol} (`REQ-SET-147.5`). */
    @NonNull
    public List<PairedRemoteDeviceRecord> getPairedRemoteDevices(@NonNull Protocol protocol) {
        List<PairedRemoteDeviceRecord> list = new ArrayList<>();
        SQLiteDatabase db = getDatabase();
        if (db == null) return list;
        String[] cols = {DevicesDbHelper.C_ID, DevicesDbHelper.PAIRED, DevicesDbHelper.DEVICE_TYPE,
                DevicesDbHelper.ANT_DEVICE_NUMBER, DevicesDbHelper.BT_ADDRESS};
        try (Cursor c = db.query(DevicesDbHelper.DEVICES, cols,
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.PAIRED + "=1",
                new String[]{protocol.name()}, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    list.add(new PairedRemoteDeviceRecord(
                            c.getLong(0), c.getInt(1) > 0,
                            DeviceType.fromPersistedNameOrNull(c.getString(2)),
                            c.getInt(3), c.getString(4)));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "getPairedRemoteDevices failed for " + protocol, e);
        }
        return list;
    }

    /** Bulk snapshot of bike power sensor flags keyed by device ID (`REQ-SET-147.5`). */
    @NonNull
    public Map<Long, Integer> getAllBikePowerSensorFlags() {
        Map<Long, Integer> map = new HashMap<>();
        try (Cursor c = getDatabase().query(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                new String[]{DevicesDbHelper.DEVICE_ID, DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS},
                null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) map.put(c.getLong(0), c.getInt(1));
        } catch (Exception e) { Log.w(TAG, "getAllBikePowerSensorFlags failed: " + e.getMessage()); }
        return map;
    }

    /** Bulk snapshot of sanitized device names keyed by device ID (`REQ-SET-147.5`). */
    @NonNull
    public Map<Long, String> getAllDeviceNames() {
        Map<Long, String> map = new HashMap<>();
        try (Cursor c = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID, DevicesDbHelper.NAME},
                null, null, null, null, null)) {
            if (c != null) while (c.moveToNext()) {
                String s = BleDisStringSanitizer.sanitize(c.getString(1));
                if (s != null) map.put(c.getLong(0), s);
            }
        } catch (Exception e) { Log.w(TAG, "getAllDeviceNames failed: " + e.getMessage()); }
        return map;
    }

    public boolean isPolarH10OfflineRecordingEnabled(long deviceID) {
        boolean enabled = true;
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = getCursor(db, deviceID, DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                enabled = cursor.getInt(0) == 1;
            }
        }
        return enabled;
    }

    public void setPolarH10OfflineRecordingEnabled(long deviceID, boolean enabled) {
        SQLiteDatabase db = getDatabase();
        ContentValues values = new ContentValues();
        values.put(DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING, enabled ? 1 : 0);
        db.update(DevicesDbHelper.DEVICES, values, DevicesDbHelper.C_ID + "=?", new String[]{String.valueOf(deviceID)});
    }

    /**
     * Returns whether live Polar IMU streaming (ACC/GYRO) is opted in for [deviceID] (REQ-SET-112.1, ATT-8016).
     */
    public boolean isPolarLiveImuEnabled(long deviceID) {
        boolean enabled = false;
        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = getCursor(db, deviceID, DevicesDbHelper.POLAR_LIVE_IMU_ENABLED)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                enabled = cursor.getInt(0) == 1;
            }
        }
        return enabled;
    }

    /**
     * Persists live Polar IMU streaming opt-in state for [deviceID] (REQ-SET-112.1, ATT-8016).
     */
    public void setPolarLiveImuEnabled(long deviceID, boolean enabled) {
        SQLiteDatabase db = getDatabase();
        ContentValues values = new ContentValues();
        values.put(DevicesDbHelper.POLAR_LIVE_IMU_ENABLED, enabled ? 1 : 0);
        db.update(DevicesDbHelper.DEVICES, values, DevicesDbHelper.C_ID + "=?", new String[]{String.valueOf(deviceID)});
    }

    public boolean isFootPodAutoCalibrateEnabled(long deviceID) { return DevicesDatabaseMigrationV19Helper.isFootPodAutoCalibrateEnabled(getDatabase(), deviceID); }
    public void setFootPodAutoCalibrateEnabled(long deviceID, boolean enabled) { DevicesDatabaseMigrationV19Helper.setFootPodAutoCalibrateEnabled(getDatabase(), deviceID, enabled); }
    public void setCalibrationFactor(long deviceID, double factor) { DevicesDatabaseMigrationV19Helper.setCalibrationFactor(getDatabase(), deviceID, factor); }

    public boolean isPaired(long deviceID) {
        boolean result = false;

        SQLiteDatabase db = getDatabase();
        try (Cursor cursor = getCursor(db, deviceID, DevicesDbHelper.PAIRED)) {
            if (cursor != null && cursor.moveToFirst()) {
                result = cursor.getLong(0) > 0;
            }
        }

        return result;
    }

    public DeviceType getDeviceType(long deviceId) {
        return DeviceType.fromPersistedName(getString(deviceId, DevicesDbHelper.DEVICE_TYPE), DeviceType.DUMMY);
    }

    @Nullable
    public String getManufacturerName(long deviceId) {
        return BleDisStringSanitizer.sanitize(getString(deviceId, DevicesDbHelper.MANUFACTURER_NAME));
    }

    @Nullable
    public String getDeviceName(long deviceId) {
        return BleDisStringSanitizer.sanitize(getString(deviceId, DevicesDbHelper.NAME));
    }

    public int getAntDeviceNumber(long deviceId) {
        return getInt(deviceId, DevicesDbHelper.ANT_DEVICE_NUMBER);
    }

    public String getBluetoothMACAddress(long deviceId) {
        return getString(deviceId, DevicesDbHelper.BT_ADDRESS);
    }

    public Protocol getProtocol(long deviceId) {
        return EnumUtils.safeValueOf(Protocol.class, getString(deviceId, DevicesDbHelper.PROTOCOL), Protocol.ALL, TAG);
    }

    public void setManufacturerName(long deviceId, String manufacturerName) {
        setString(deviceId, DevicesDbHelper.MANUFACTURER_NAME, BleDisStringSanitizer.sanitize(manufacturerName));
    }

    public void setLastActive(long deviceId) {
        setString(deviceId, DevicesDbHelper.LAST_ACTIVE, getLastActiveString());
    }

    public void setBatteryPercentage(long deviceId, int percentage) {
        setInt(deviceId, DevicesDbHelper.LAST_BATTERY_PERCENTAGE, percentage);
        BatteryUpdateListener listener = sBatteryUpdateListener;
        if (listener != null) {
            try { listener.onBatteryUpdated(deviceId, percentage); } catch (Throwable t) { Log.e(TAG, "Error notifying battery listener", t); }
        }
    }

    public void putBikePowerSensorFlags(long deviceId, int sensorFlags) {
        if (DEBUG)
            Log.i(TAG, "putBikePowerSensorFlags: deviceId=" + deviceId + ", sensorFlags=" + sensorFlags);

        ContentValues values = new ContentValues();
        values.put(DevicesDbHelper.DEVICE_ID, deviceId);
        values.put(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS, sensorFlags);

        int updates = getDatabase().update(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                values,
                DevicesDbHelper.DEVICE_ID + "=?",
                new String[]{deviceId + ""});

        if (updates == 0) { // not known yet
            getDatabase().insert(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                    null,
                    values);
        }
    }

    public int getBikePowerSensorFlags(long deviceId) {
        if (DEBUG) Log.i(TAG, "getBikePowerSensorFlags: deviceId=" + deviceId);

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                null,
                DevicesDbHelper.DEVICE_ID + "=?",
                new String[]{deviceId + ""},
                null, null, null)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.EMPTY_COUNT, c -> {
                int colIdx = c.getColumnIndex(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS);
                return colIdx >= 0 ? c.getInt(colIdx) : DatabaseConstants.EMPTY_COUNT;
            });
        }
    }

    @Nullable
    private String getString(long deviceID, String key) {
        if (DEBUG) Log.i(TAG, "getString: deviceID=" + deviceID + ", key=" + key);

        try (Cursor cursor = getCursor(getDatabase(), deviceID, key)) {
            return CursorUtils.mapFirst(cursor, null, c -> c.getString(0));
        }
    }

    private int getInt(long deviceID, String key) {
        if (DEBUG) Log.i(TAG, "getInt: deviceID=" + deviceID + ", key=" + key);

        try (Cursor cursor = getCursor(getDatabase(), deviceID, key)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.EMPTY_COUNT, c -> c.getInt(0));
        }
    }

    public List<NameAndBatteryPercentage> getCriticalBatteryDevices(int batteryPercentage) {
        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                null,
                DevicesDbHelper.LAST_BATTERY_PERCENTAGE + " >= 0 AND " + DevicesDbHelper.LAST_BATTERY_PERCENTAGE + " <= ?",
                new String[]{batteryPercentage + ""},
                null, null, null)) {
            return CursorUtils.mapList(cursor, c -> new NameAndBatteryPercentage(
                    BleDisStringSanitizer.sanitize(c.getString(c.getColumnIndex(DevicesDbHelper.NAME))),
                    c.getInt(c.getColumnIndex(DevicesDbHelper.LAST_BATTERY_PERCENTAGE)),
                    c.getLong(c.getColumnIndex(DevicesDbHelper.C_ID))));
        }
    }

    private void setString(long deviceID, String key, String value) {
        if (DEBUG)
            Log.i(TAG, "setString: deviceID=" + deviceID + ", key=" + key + ", value=" + value);

        // TODO: list with allowed keys?

        ContentValues values = new ContentValues();
        values.put(key, value);

        int updates = getDatabase().update(DevicesDbHelper.DEVICES,
                values,
                DevicesDbHelper.C_ID + "=?",
                new String[]{Long.toString(deviceID)});

        if (updates == 0) { // not known yet
            if (DEBUG) Log.d(TAG, "set: there should already be an entry in the database");
        }
    }

    private static final Set<String> ALLOWED_INT_COLUMNS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            DevicesDbHelper.LAST_BATTERY_PERCENTAGE,
            DevicesDbHelper.PAIRED,
            DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING,
            DevicesDbHelper.POLAR_LIVE_IMU_ENABLED
    )));

    private void setInt(long deviceID, String key, int value) {
        if (DEBUG) Log.i(TAG, "setInt: deviceID=" + deviceID + ", key=" + key + ", value=" + value);

        if (key == null || !ALLOWED_INT_COLUMNS.contains(key)) {
            throw new IllegalArgumentException("Unsupported int column for setInt: " + key);
        }

        ContentValues values = new ContentValues();
        values.put(key, value);

        int updates = getDatabase().update(DevicesDbHelper.DEVICES,
                values,
                DevicesDbHelper.C_ID + "=?",
                new String[]{Long.toString(deviceID)});

        if (updates == 0) { // not known yet
            if (DEBUG) Log.d(TAG, "set: there should already be an entry in the database");
        }
    }

    private static String getLastActiveString() {
        String currentTime = LastActiveDateFormatter.formatNow();
        if (DEBUG) Log.i(TAG, "currentTime=" + currentTime);
        return currentTime;
        // return (new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)).format(new Date());  // TODO: localize?
    }

    @CursorProvider
    protected static Cursor getCursor(SQLiteDatabase db, long deviceID, String column) {
        if (DEBUG) Log.d(TAG, "deviceID=" + deviceID + ", column=" + column);
        return db.query(DevicesDbHelper.DEVICES,
                new String[]{column},
                DevicesDbHelper.C_ID + "=?",
                new String[]{Long.toString(deviceID)},
                null,
                null,
                null);
    }

    /**
     * Simple data class to hold basic sensor identification.
     */
    public static class SimpleSensorInfo {
        public final long id;
        public final String name;
        @Nullable
        public final DeviceType deviceType;

        public SimpleSensorInfo(long id, String name) {
            this(id, name, null);
        }

        public SimpleSensorInfo(long id, String name, @Nullable DeviceType deviceType) {
            this.id = id;
            this.name = name;
            this.deviceType = deviceType;
        }

        @Nullable
        public DeviceType getDeviceType() {
            return deviceType;
        }
    }

    public static boolean isBikeSensor(@Nullable DeviceType type) {
        if (type == null) return false;
        return type.getSportType() == BSportType.BIKE
                || type == DeviceType.BIKE_SPEED
                || type == DeviceType.BIKE_CADENCE
                || type == DeviceType.BIKE_SPEED_AND_CADENCE
                || type == DeviceType.BIKE_POWER
                || type == DeviceType.BIKE_RADAR;
    }

    public static boolean isRunSensor(@Nullable DeviceType type) {
        if (type == null) return false;
        return type.getSportType() == BSportType.RUN
                || type == DeviceType.RUN_SPEED;
    }

    public static boolean isSharedSensor(@Nullable DeviceType type) {
        if (type == null) return false;
        // Heart rate straps are worn on the body rather than mounted on bikes or shoes (REQ-UI-2808).
        return type == DeviceType.ENVIRONMENT;
    }

    /**
     * Returns a list of equipment-linkable sensors filtered by the sport type, including
     * universally shared mounted sensors ({@link DeviceType#ENVIRONMENT}) and excluding built-in
     * smartphone sensors and body-worn HR monitors (REQ-UI-256, REQ-UI-2808).
     *
     * @param sportType The sport type (Cycling, Running, etc.) to filter relevant sensors.
     * @return A list of SimpleSensorInfo objects.
     */
    public List<SimpleSensorInfo> getSensorsForSportType(BSportType sportType) {
        List<SimpleSensorInfo> sensors = new ArrayList<>();

        // Basic selection: Get ID and Name, excluding built-in smartphone devices and body-worn HRM straps
        String selection = DevicesDbHelper.NAME + " IS NOT NULL AND " + DevicesDbHelper.NAME + " != ''"
                + " AND COALESCE(" + DevicesDbHelper.PROTOCOL + ", '') != '" + Protocol.SMARTPHONE.name() + "'"
                + " AND COALESCE(" + DevicesDbHelper.DEVICE_TYPE + ", '') != '" + DeviceType.HRM.name() + "'";

        if (sportType == BSportType.BIKE) {
            selection += " AND (" + DevicesDbHelper.DEVICE_TYPE + " LIKE 'BIKE%' OR " + DevicesDbHelper.DEVICE_TYPE + " = 'ENVIRONMENT')";
        }
        else if (sportType == BSportType.RUN) {
            selection += " AND (" + DevicesDbHelper.DEVICE_TYPE + " LIKE 'RUN%' OR " + DevicesDbHelper.DEVICE_TYPE + " = 'ENVIRONMENT')";
        }

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID, DevicesDbHelper.NAME, DevicesDbHelper.DEVICE_TYPE},
                selection,
                null, null, null, DevicesDbHelper.NAME + " COLLATE NOCASE ASC")) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndex(DevicesDbHelper.C_ID);
                int nameCol = cursor.getColumnIndex(DevicesDbHelper.NAME);
                int typeCol = cursor.getColumnIndex(DevicesDbHelper.DEVICE_TYPE);

                while (cursor.moveToNext()) {
                    DeviceType dt = (typeCol != -1 && !cursor.isNull(typeCol))
                            ? DeviceType.fromPersistedNameOrNull(cursor.getString(typeCol))
                            : null;
                    sensors.add(new SimpleSensorInfo(
                            cursor.getLong(idCol),
                            BleDisStringSanitizer.sanitize(cursor.getString(nameCol)),
                            dt
                    ));
                }
            }
        }

        sensors.sort((s1, s2) -> {
            if (s1 == null && s2 == null) return 0;
            if (s1 == null) return 1;
            if (s2 == null) return -1;
            return SensorOrdering.compareSensors(s1.deviceType, s1.name, s1.id, s2.deviceType, s2.name, s2.id, sportType);
        });

        return sensors;
    }

    /**
     * Returns all paired external remote sensors (ANT+ and Bluetooth LE), excluding internal smartphone sensors (REQ-UI-256).
     *
     * @return Alphabetically sorted list of SimpleSensorInfo objects.
     */
    public List<SimpleSensorInfo> getAllRemoteSensors() {
        List<SimpleSensorInfo> sensors = new ArrayList<>();
        String selection = DevicesDbHelper.NAME + " IS NOT NULL AND " + DevicesDbHelper.NAME + " != ''"
                + " AND (" + DevicesDbHelper.PROTOCOL + " = 'ANT_PLUS' OR " + DevicesDbHelper.PROTOCOL + " = 'BLUETOOTH_LE'"
                + " OR " + DevicesDbHelper.DEVICE_TYPE + " LIKE 'BIKE%' OR " + DevicesDbHelper.DEVICE_TYPE + " LIKE 'RUN%'"
                + " OR " + DevicesDbHelper.DEVICE_TYPE + " = 'HRM' OR " + DevicesDbHelper.DEVICE_TYPE + " = 'ENVIRONMENT')";

        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES,
                new String[]{DevicesDbHelper.C_ID, DevicesDbHelper.NAME, DevicesDbHelper.DEVICE_TYPE},
                selection,
                null, null, null, DevicesDbHelper.NAME + " COLLATE NOCASE ASC")) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndex(DevicesDbHelper.C_ID);
                int nameCol = cursor.getColumnIndex(DevicesDbHelper.NAME);
                int typeCol = cursor.getColumnIndex(DevicesDbHelper.DEVICE_TYPE);

                while (cursor.moveToNext()) {
                    DeviceType dt = (typeCol != -1 && !cursor.isNull(typeCol))
                            ? DeviceType.fromPersistedNameOrNull(cursor.getString(typeCol))
                            : null;
                    sensors.add(new SimpleSensorInfo(
                            cursor.getLong(idCol),
                            BleDisStringSanitizer.sanitize(cursor.getString(nameCol)),
                            dt
                    ));
                }
            }
        }

        return sensors;
    }

    public long getSpeedAndLocationGPSDeviceId() { return getSmartphoneDeviceId(DeviceType.SPEED_AND_LOCATION_GPS); }
    public long getSpeedAndLocationGoogleFusedDeviceId() { return getSmartphoneDeviceId(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED); }
    public long getAttFusedDeviceId() { return getSmartphoneDeviceId(DeviceType.ATT_FUSED); }
    public long getSpeedAndLocationAttFusedDeviceId() { return getSmartphoneDeviceId(DeviceType.SPEED_AND_LOCATION_ATT_FUSED); }
    public long getAltitudeAndSlopeAttFusedDeviceId() { return getSmartphoneDeviceId(DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED); }
    @SuppressWarnings("deprecation")
    public long getAltitudeFromPositionDeviceId() { return getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_POSITION); }
    @SuppressWarnings("deprecation")
    public long getAltitudeFromPressureDeviceId() { return getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_PRESSURE); }

    public long getSmartphoneDeviceId(DeviceType deviceType) {
        if (deviceType == null) return DatabaseConstants.INVALID_ID;
        long id = querySmartphoneDeviceId(deviceType);
        if (id != DatabaseConstants.INVALID_ID) return id;
        DeviceType canonical = deviceType.canonical();
        return canonical != deviceType ? querySmartphoneDeviceId(canonical) : DatabaseConstants.INVALID_ID;
    }

    private long querySmartphoneDeviceId(DeviceType deviceType) {
        try (Cursor cursor = getDatabase().query(DevicesDbHelper.DEVICES, new String[]{DevicesDbHelper.C_ID},
                DevicesDbHelper.PROTOCOL + "=? AND " + DevicesDbHelper.DEVICE_TYPE + "=?",
                new String[]{Protocol.SMARTPHONE.name(), deviceType.name()}, null, null, null)) {
            return CursorUtils.mapFirst(cursor, DatabaseConstants.INVALID_ID, c -> {
                int colIdx = c.getColumnIndex(DevicesDbHelper.C_ID);
                return colIdx >= 0 ? c.getLong(colIdx) : DatabaseConstants.INVALID_ID;
            });
        }
    }

    /**
     * ATT-353: Ensures an internal smartphone device exists in the DB.
     * Surgically inserts the record if missing, without duplicates.
     */
    public void ensureSmartphoneDeviceExists(DeviceType type, String name) {
        ensureSmartphoneDeviceExists(type, name, true);
    }

    public void ensureSmartphoneDeviceExists(DeviceType type, String name, boolean defaultPaired) {
        if (getSmartphoneDeviceId(type) != -1L) return;

        ContentValues contentValues = new ContentValues();
        contentValues.put(DevicesDbHelper.PROTOCOL, Protocol.SMARTPHONE.name());
        contentValues.put(DevicesDbHelper.DEVICE_TYPE, type.name());
        contentValues.put(DevicesDbHelper.PAIRED, defaultPaired ? 1 : 0);
        contentValues.put(DevicesDbHelper.NAME, name);
        contentValues.put(DevicesDbHelper.MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(type));
        getDatabase().insert(DevicesDbHelper.DEVICES, null, contentValues);
    }

    public int deleteDevice(long deviceId) {
        if (DEBUG) Log.d(TAG, "deleteDevice: deviceId=" + deviceId);

        SQLiteDatabase db = getDatabase();
        int affectedRows = 0;
        String[] idArg = new String[]{Long.toString(deviceId)};
        try {
            db.beginTransaction();
            try {
                db.delete(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE, DevicesDbHelper.DEVICE_ID + "=?", idArg);
                affectedRows = db.delete(DevicesDbHelper.DEVICES, DevicesDbHelper.C_ID + "=?", idArg);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            if (affectedRows == 0 && DEBUG) {
                Log.w(TAG, "deleteDevice: No device found with ID " + deviceId + " to delete.");
            }
        } catch (SQLException e) {
            Log.e(TAG, "Error while deleting device with ID " + deviceId, e);
            return -1;
        }

        return affectedRows;
    }


    public static class DeviceIdAndNameLists {
        public final LinkedList<Long> deviceIds;
        public final LinkedList<String> names;

        DeviceIdAndNameLists(LinkedList<Long> deviceIds, LinkedList<String> names) {
            this.deviceIds = deviceIds;
            this.names = names;
        }
    }

    public static class NameAndBatteryPercentage {
        public String name;
        public int batteryPercentage;
        public long deviceId;

        public NameAndBatteryPercentage(String name, int batteryPercentage, long deviceId) {
            this.name = name;
            this.batteryPercentage = batteryPercentage;
            this.deviceId = deviceId;
        }
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////
    // the databaseHelper itself
    ////////////////////////////////////////////////////////////////////////////////////////////////
    public static class DevicesDbHelper extends SQLiteOpenHelper {
        public static final String C_ID = BaseColumns._ID;
        // DB name
        public static final String DEVICES = "Devices" + 4;  // starting with version 4, we add the version number to the table
        public static final String PROTOCOL = "protocol";
        // ANT+ specific
        public static final String ANT_DEVICE_NUMBER = "deviceNumber";
        // Bluetooth specific
        public static final String BT_ADDRESS = "BT_adress";
        // General device info
        public static final String DEVICE_TYPE = "deviceType";
        public static final String PAIRED = "paired";
        public static final String NAME = "name";
        public static final String CALIBRATION_FACTOR = "calibrationFactor";
        public static final String LAST_ACTIVE = "lastActive";
        // new in (Version 4)
        public static final String MANUFACTURER_NAME = "manufacturerName";
        // public static final String ANT_C_WHERE_DEVICE      = ANT_DEVICE_NUMBER + "=? AND " + ANT_DEVICE_TYPE_BYTE + "=?";
        public static final String LAST_BATTERY_PERCENTAGE = "lastBatteryPercentage";
        // new in version 5
        @Deprecated
        public static final String BT_FEATURE = "btFeature";
        // new in version 6
        public static final String BIKE_POWER_SENSOR_FLAGS_TABLE = "bikePowerSensorFlagsTable";
        public static final String DEVICE_ID = "deviceId";
        public static final String BIKE_POWER_SENSOR_FLAGS = "bikePowerSensorFlags";
        public static final String BASELINE_CIRCUMFERENCE = "baselineCircumference";
        public static final String POLAR_H10_OFFLINE_RECORDING = "polarH10OfflineRecording";
        public static final String POLAR_LIVE_IMU_ENABLED = "polarLiveImuEnabled";
        public static final String FOOT_POD_AUTO_CALIBRATE = "footPodAutoCalibrate";
        public static final String CRANK_LENGTH_MM = "crankLengthMm";
        public static final String DB_NAME = "Devices.db";
        // static final int DB_VERSION = 4;
        // static final int DB_VERSION = 5;    // upgraded at 30.12.2016 to support storing of BT features
        // static final int DB_VERSION = 6;    // upgraded at 30.01.2018 to replace storing of BT features (for Bike Power) to all Bike Power Devices
        // static final int DB_VERSION = 7;    // upgraded at 20.03.2018: added the location devices to this database
        // static final int DB_VERSION = 8;    // upgraded at 01.11.2026: added baselineCircumference for iTPMS
        // static final int DB_VERSION = 9;    // upgraded at 03.11.2026: renamed legacy ALTITUDE_FROM_PRESSURE default names (ATT-5073)
        // static final int DB_VERSION = 10;   // upgraded at 06.11.2026: excised obsolete SPEED_AND_LOCATION_NETWORK (ATT-5492)
        // static final int DB_VERSION = 11;   // upgraded at 14.11.2026: added SPEED_AND_LOCATION_ATT_FUSED (ATT-7751)
        // static final int DB_VERSION = 12;   // upgraded at 14.11.2026: added ALTITUDE_AND_SLOPE_ATT_FUSED (ATT-6279)
        // static final int DB_VERSION = 13;   // upgraded at 15.11.2026: added polarH10OfflineRecording (ATT-7762)
        // static final int DB_VERSION = 14;   // upgraded at 16.11.2026: added polarLiveImuEnabled (ATT-8016)
        // static final int DB_VERSION = 15;   // upgraded at 24.11.2026: sanitized NUL bytes in Devices4 (ATT-8996)
        // static final int DB_VERSION = 16;   // upgraded at 25.11.2026: removed 'ATT ' prefix from Fused titles and fixed smartphone manufacturers (ATT-8111)
        // static final int DB_VERSION = 17;   // upgraded at 29.11.2026: unified ATT_FUSED smartphone sensor & cross-DB ID remap (ATT-9860)
        public static final int DB_VERSION = 20;   // upgraded at 21.12.2026: added crankLengthMm (ATT-6077)
        private static final String TAG = "DeviceDbHelper";
        private static final boolean DEBUG = BANALService.getDebug(false);
        private static final String DEVICES_V3 = "Devices";               // in version 3, the table was simply called Devices
        @Deprecated
        private static final String TABLE_BT_SPECIFIC = "BTSpecific";
        // Strings to create the tables
        private static final String CREATE_DEVICE_DB_4 = "create table " + DEVICES + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + PROTOCOL + " text, "
                + ANT_DEVICE_NUMBER + " int, "
                + BT_ADDRESS + " text, "
                + DEVICE_TYPE + " text, "
                + PAIRED + " int, "
                + NAME + " text, "
                + MANUFACTURER_NAME + " text, "
                + CALIBRATION_FACTOR + " real,"
                + LAST_ACTIVE + " text,"
                + LAST_BATTERY_PERCENTAGE + " int)";
        private static final String CREATE_DEVICE_DB_8 = "create table " + DEVICES + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + PROTOCOL + " text, "
                + ANT_DEVICE_NUMBER + " int, "
                + BT_ADDRESS + " text, "
                + DEVICE_TYPE + " text, "
                + PAIRED + " int, "
                + NAME + " text, "
                + MANUFACTURER_NAME + " text, "
                + CALIBRATION_FACTOR + " real,"
                + LAST_ACTIVE + " text,"
                + LAST_BATTERY_PERCENTAGE + " int,"
                + BASELINE_CIRCUMFERENCE + " real DEFAULT 0.0)";
        private static final String CREATE_DEVICE_DB_14 = "create table " + DEVICES + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + PROTOCOL + " text, "
                + ANT_DEVICE_NUMBER + " int, "
                + BT_ADDRESS + " text, "
                + DEVICE_TYPE + " text, "
                + PAIRED + " int, "
                + NAME + " text, "
                + MANUFACTURER_NAME + " text, "
                + CALIBRATION_FACTOR + " real,"
                + LAST_ACTIVE + " text,"
                + LAST_BATTERY_PERCENTAGE + " int,"
                + BASELINE_CIRCUMFERENCE + " real DEFAULT 0.0,"
                + POLAR_H10_OFFLINE_RECORDING + " int DEFAULT 1,"
                + POLAR_LIVE_IMU_ENABLED + " int DEFAULT 0,"
                + FOOT_POD_AUTO_CALIBRATE + " int DEFAULT 1,"
                + CRANK_LENGTH_MM + " real DEFAULT NULL)";
        @Deprecated
        private static final String CREATE_BT_SPECIFIC_5 = "create table " + TABLE_BT_SPECIFIC + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + BT_ADDRESS + " text, "
                + BT_FEATURE + " int)";
        private static final String CREATE_BIKE_POWER_SENSORS_TABLE_6 = "create table " + BIKE_POWER_SENSOR_FLAGS_TABLE + " ("
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + DEVICE_ID + " int, "
                + BIKE_POWER_SENSOR_FLAGS + " int)";
        // old (Version 3) stuff
        private static final String ANT_DEVICE_TYPE_BYTE = "deviceType";          // changed to general device type
        private static final String OWNER = "owner";               // removed
        private static final String MANUFACTURER_ID = "manufacturerID";      // changed to manufacturer string (in version 3, this is the manufacturer id as defined by ANT+)
        private static final String LAST_BATTERY_STATUS = "lastBatteryStatus";   // changed to battery percentage  (in version 3, this is an integer that represents the BatteryStatus as defined by the ANT+ plugin API)
        // old (Version 3)
        private static final String CREATE_DEVICE_DB_3 = "create table " + DEVICES_V3 + " ("
                //+ C_ID + " int primary key autoincrement, "
                + C_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + ANT_DEVICE_NUMBER + " int, "       // ANT+ specific
                + ANT_DEVICE_TYPE_BYTE + " int, "       // ANT+ specific
                + PAIRED + " int, "
                + NAME + " text, "
                + OWNER + " text, "      // not needed, remove
                + MANUFACTURER_ID + " int, "       // ANT+ specific, change to string (MANUFACTURER_NAME)
                + CALIBRATION_FACTOR + " real,"
                + LAST_ACTIVE + " text,"
                + LAST_BATTERY_STATUS + " int)";       // currently ANT+ specific, change to battery percentage as in bluetooth
        private final Context mContext;

        // Constructor
        public DevicesDbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
            mContext = context;
        }

        // Called only once, first time the DB is created
        @Override
        public void onCreate(SQLiteDatabase db) {

            switch (DB_VERSION) {
                case 3:
                    db.execSQL(CREATE_DEVICE_DB_3);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_3);
                    break;

                case 4:
                    db.execSQL(CREATE_DEVICE_DB_4);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_4);
                    break;

                case 5:
                    db.execSQL(CREATE_DEVICE_DB_4);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_4);
                    db.execSQL(CREATE_BT_SPECIFIC_5);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_BT_SPECIFIC_5);
                    break;

                case 6:
                    db.execSQL(CREATE_DEVICE_DB_4);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_4);
                    db.execSQL(CREATE_BIKE_POWER_SENSORS_TABLE_6);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_BIKE_POWER_SENSORS_TABLE_6);
                    break;

                case 7:
                    db.execSQL(CREATE_DEVICE_DB_4);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_4);
                    db.execSQL(CREATE_BIKE_POWER_SENSORS_TABLE_6);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_BIKE_POWER_SENSORS_TABLE_6);

                    addLocationDevicesToDb(db);
                    break;

                case 8:
                case 9:
                case 10:
                case 11:
                case 12:
                case 13:
                case 14:
                case 15:
                case 16:
                case 17:
                case 18:
                case 19: case 20:
                    db.execSQL(CREATE_DEVICE_DB_14);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_DEVICE_DB_14);
                    db.execSQL(CREATE_BIKE_POWER_SENSORS_TABLE_6);
                    if (DEBUG) Log.d(TAG, "onCreated sql: " + CREATE_BIKE_POWER_SENSORS_TABLE_6);

                    addLocationDevicesToDb(db);
                    break;
            }

        }

        //Called whenever newVersion != oldVersion
        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            Log.i(TAG, "onUpgrade: oldVersion=" + oldVersion + ", newVersion=" + newVersion);

            if (oldVersion <= 3) {
                DevicesDatabaseMigrationV3Helper.migrateFromV3(db, () -> onCreate(db));
                return;
            }

            if (oldVersion <= 4) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version 4");
                db.execSQL(CREATE_BT_SPECIFIC_5);
            }

            if (oldVersion <= 5) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version 5");

                db.execSQL(CREATE_BIKE_POWER_SENSORS_TABLE_6);

                // copy stuff form the old Bluetooth specific features table to the new bike power specific one...'

                // get a cursor with all rows
                try (Cursor cursor = db.query(TABLE_BT_SPECIFIC,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )) {
                    if (cursor != null) {
                        while (cursor.moveToNext()) {
                            String btAddress = cursor.getString(cursor.getColumnIndex(BT_ADDRESS));
                            int btFeature = cursor.getInt(cursor.getColumnIndex(BT_FEATURE));
                            int sensorFlags = BTLEBikePowerDevice.btFeature2BikePowerSensorFlags(btFeature);  // translate BT feature to new Bike Power sensors flag

                            if (DEBUG)
                                Log.i(TAG, "migrating btAddress=" + btAddress + ", btFeature=" + btFeature + ", flags=" + sensorFlags);

                            try (Cursor cursor1 = db.query(DEVICES,
                                    null,
                                    BT_ADDRESS + " = ?",
                                    new String[]{btAddress},
                                    null, null, null)) {
                                if (cursor1 != null && cursor1.moveToFirst()) {
                                    int cIdIdx = cursor1.getColumnIndex(C_ID);
                                    int deviceId = cIdIdx >= 0 ? cursor1.getInt(cIdIdx) : -1;

                                    if (DEBUG) Log.i(TAG, "migrating deviceId=" + deviceId);

                                    ContentValues values = new ContentValues();
                                    values.put(DevicesDbHelper.DEVICE_ID, deviceId);
                                    values.put(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS, sensorFlags);

                                    db.insert(DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                                            null,
                                            values);
                                }
                            }
                        }
                    }
                }

                // finally, remove the unnecessary table
                db.execSQL("DROP TABLE IF EXISTS " + TABLE_BT_SPECIFIC);

            }

            if (oldVersion <= 6) {
                addLocationDevicesToDb(db);
            }

            if (oldVersion <= 7) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version 7 to 8 (adding baselineCircumference)");
                db.execSQL("ALTER TABLE " + DEVICES + " ADD COLUMN " + BASELINE_CIRCUMFERENCE + " real DEFAULT 0.0");
            }

            if (oldVersion <= 8) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version 8 to 9 (updating legacy ALTITUDE_FROM_PRESSURE default names)");
                migrateAltitudeFromPressureLegacyNames(db);
            }

            if (oldVersion <= 9) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 9 to 10 (excising obsolete SPEED_AND_LOCATION_NETWORK)");
                migrateRemoveSpeedAndLocationNetwork(db);
            }

            if (oldVersion <= 10) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 10 to 11 (adding SPEED_AND_LOCATION_ATT_FUSED)");
                migrateAddSpeedAndLocationAttFused(db);
            }

            if (oldVersion <= 11) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 11 to 12 (adding ALTITUDE_AND_SLOPE_ATT_FUSED)");
                migrateAddAltitudeAndSlopeAttFused(db);
            }

            if (oldVersion <= 12 && newVersion >= 13) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 12 to 13 (adding polarH10OfflineRecording)");
                addColumnIfMissing(db, POLAR_H10_OFFLINE_RECORDING, "int DEFAULT 1");
            }

            if (oldVersion <= 13 && newVersion >= 14) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 13 to 14 (adding polarLiveImuEnabled)");
                addColumnIfMissing(db, POLAR_LIVE_IMU_ENABLED, "int DEFAULT 0");
            }

            if (oldVersion <= 14 && newVersion >= 15) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 14 to 15 (sanitizing NUL bytes in Devices4)");
                BleDisStringSanitizer.sanitizeExistingDevicesTable(db);
            }

            if (oldVersion <= 15 && newVersion >= 16) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 15 to 16 (cleaning Fused titles and smartphone manufacturers)");
                DevicesDatabaseMigrationV16Helper.migrateAttFusedTitlesAndSmartphoneManufacturers(db, mContext);
            }

            if (oldVersion <= 16 && newVersion >= 17) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 16 to 17 (unifying ATT_FUSED device row)");
                DevicesDatabaseMigrationV17Helper.migrateToUnifiedAttFused(db, mContext);
            }

            if (oldVersion <= 17 && newVersion >= 18) {
                if (DEBUG) Log.i(TAG, "onUpgrade: upgrading from Version <= 17 to 18 (absorbing Barometer & DEM into ATT_FUSED)");
                DevicesDatabaseMigrationV18Helper.absorbStandaloneAltitudeDevicesIntoAttFused(db, mContext);
            }
            if (oldVersion <= 18 && newVersion >= 19) DevicesDatabaseMigrationV19Helper.addFootPodAutoCalibrateColumn(db);
            if (oldVersion <= 19 && newVersion >= 20) DevicesDatabaseMigrationV20Helper.addCrankLengthMmColumn(db);
        }

        private static void addColumnIfMissing(SQLiteDatabase db, String columnName, String columnDef) {
            SqliteSchemaUtils.addColumnIfNotExists(db, DEVICES, columnName, columnDef);
        }

        /**
         * Idempotent migration adding ALTITUDE_AND_SLOPE_ATT_FUSED virtual device
         * to Devices4 table (REQ-FIL-016.3, ATT-6279, ATT-8111).
         */
        public long migrateAddAltitudeAndSlopeAttFused(SQLiteDatabase db) {
            try (Cursor cursor = db.query(DEVICES, new String[]{C_ID},
                    PROTOCOL + "=? AND " + DEVICE_TYPE + "=?",
                    new String[]{Protocol.SMARTPHONE.name(), DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.name()},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    if (DEBUG) Log.i(TAG, "migrateAddAltitudeAndSlopeAttFused: already exists");
                    return cursor.getLong(0);
                }
            }
            ContentValues contentValues = new ContentValues();
            contentValues.put(PROTOCOL, Protocol.SMARTPHONE.name());
            contentValues.put(DEVICE_TYPE, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.name());
            contentValues.put(PAIRED, false);
            contentValues.put(NAME, getStringSafely(R.string.devices_altitude_slope_ATT_fused, "Fused (Altitude & Slope)"));
            contentValues.put(MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED));
            long id = db.insert(DEVICES, null, contentValues);
            if (DEBUG) Log.i(TAG, "migrateAddAltitudeAndSlopeAttFused: inserted row id " + id);
            return id;
        }

        /**
         * Idempotent migration adding SPEED_AND_LOCATION_ATT_FUSED virtual device
         * to Devices4 table (REQ-SEN-028.1, ATT-7751, ATT-8111).
         */
        public long migrateAddSpeedAndLocationAttFused(SQLiteDatabase db) {
            try (Cursor cursor = db.query(DEVICES, new String[]{C_ID},
                    PROTOCOL + "=? AND " + DEVICE_TYPE + "=?",
                    new String[]{Protocol.SMARTPHONE.name(), DeviceType.SPEED_AND_LOCATION_ATT_FUSED.name()},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    if (DEBUG) Log.i(TAG, "migrateAddSpeedAndLocationAttFused: already exists");
                    return cursor.getLong(0);
                }
            }
            ContentValues contentValues = new ContentValues();
            contentValues.put(PROTOCOL, Protocol.SMARTPHONE.name());
            contentValues.put(DEVICE_TYPE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED.name());
            contentValues.put(PAIRED, false);
            contentValues.put(NAME, getStringSafely(R.string.devices_location_ATT_fused, "Odometry Fused"));
            contentValues.put(MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(DeviceType.SPEED_AND_LOCATION_ATT_FUSED));
            long id = db.insert(DEVICES, null, contentValues);
            if (DEBUG) Log.i(TAG, "migrateAddSpeedAndLocationAttFused: inserted row id " + id);
            return id;
        }

        /**
         * Idempotent migration deleting obsolete SPEED_AND_LOCATION_NETWORK devices
         * from Devices4 table (REQ-SEN-027.2, ATT-5492).
         */
        public int migrateRemoveSpeedAndLocationNetwork(SQLiteDatabase db) {
            int deleted = db.delete(DEVICES, DEVICE_TYPE + " = ?", new String[]{"SPEED_AND_LOCATION_NETWORK"});
            if (DEBUG) Log.i(TAG, "migrateRemoveSpeedAndLocationNetwork: deleted " + deleted + " obsolete network location rows");
            return deleted;
        }

        /**
         * Idempotent migration updating legacy default names for ALTITUDE_FROM_PRESSURE devices
         * across all 9 locales while strictly preserving custom user renames (REQ-SEN-026.2, ATT-5073).
         */
        @SuppressWarnings("deprecation")
        public int migrateAltitudeFromPressureLegacyNames(SQLiteDatabase db) {
            String newName = getStringSafely(R.string.devices_altitude_from_pressure, "Barometer");
            String[] legacyNames = new String[] {
                "Air Pressure",
                "Luftdruck",
                "Presión Aire",
                "Pression Air",
                "Pressione Aria",
                "気圧",
                "Luchtdruk",
                "Ciśnienie pow.",
                "Pressão do Ar"
            };
            int updated = DevicesDatabaseMigrationV16Helper.updateLegacyDeviceNames(db, DeviceType.ALTITUDE_FROM_PRESSURE, newName, legacyNames);
            if (DEBUG) Log.i(TAG, "migrateAltitudeFromPressureLegacyNames: updated " + updated + " legacy rows to " + newName);
            return updated;
        }

        private String getStringSafely(int resId, String fallback) {
            try {
                return mContext != null ? mContext.getString(resId) : fallback;
            } catch (Exception e) {
                return fallback;
            }
        }

        void addLocationDevicesToDb(SQLiteDatabase db) {
            boolean playServicesAvailable;
            try {
                playServicesAvailable = !com.atrainingtracker.BuildConfig.IS_OPEN_SOURCE_BUILD && GooglePlayServicesUtil.isGooglePlayServicesAvailable(mContext) == ConnectionResult.SUCCESS;
            } catch (Exception e) {
                playServicesAvailable = false;
            }

            ContentValues contentValues = new ContentValues();
            contentValues.put(PROTOCOL, Protocol.SMARTPHONE.name());
            contentValues.put(DEVICE_TYPE, DeviceType.SPEED_AND_LOCATION_GPS.name());
            contentValues.put(PAIRED, !playServicesAvailable);
            contentValues.put(NAME, getStringSafely(R.string.devices_location_GPS, "GPS"));
            contentValues.put(MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(DeviceType.SPEED_AND_LOCATION_GPS));
            db.insert(DEVICES, null, contentValues);

            contentValues = new ContentValues();
            contentValues.put(PROTOCOL, Protocol.SMARTPHONE.name());
            contentValues.put(DEVICE_TYPE, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED.name());
            contentValues.put(PAIRED, playServicesAvailable);
            contentValues.put(NAME, getStringSafely(R.string.devices_location_GoogleFused, "Google Fused"));
            contentValues.put(MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED));
            db.insert(DEVICES, null, contentValues);

            contentValues = new ContentValues();
            contentValues.put(PROTOCOL, Protocol.SMARTPHONE.name());
            contentValues.put(DEVICE_TYPE, DeviceType.ATT_FUSED.name());
            contentValues.put(PAIRED, false);
            contentValues.put(NAME, getStringSafely(R.string.track_type_att_fused, "ATT Fused"));
            contentValues.put(MANUFACTURER_NAME, Manufacturer.getSmartphoneManufacturer(DeviceType.ATT_FUSED));
            db.insert(DEVICES, null, contentValues);
        }
    }
}
