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

package com.atrainingtracker.banalservice.devices;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.atrainingtracker.util.LifecycleUtils;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryLevelValidator;
import com.atrainingtracker.banalservice.sensor.MyAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;


public abstract class MyDevice {
    private static final boolean DEBUG = BANALService.getDebug(false);
    private final IntentFilter resetAccumulatorsFilter = new IntentFilter(BANALService.RESET_ACCUMULATORS_INTENT);
    protected Context mContext;
    protected DeviceType mDeviceType;
    protected EnumMap<SensorType, MySensor> mSensorMap = new EnumMap<SensorType, MySensor>(SensorType.class);
    protected MySensorManager mMySensorManager;
    private final String TAG = "MyDevice";
    private volatile boolean mSensorsRegistered = false;

    protected final DevicesDatabaseManager mDevicesDatabaseManager;
    private volatile String mCachedDeviceName = null;
    private volatile String mCachedManufacturerName = null;
    protected long mDeviceId = -1;  // the id of the device within the database
    protected volatile int mBatteryPercentage = -1;

    private final BroadcastReceiver resetAccumulatorsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context arg0, Intent arg1) {
            if (DEBUG) Log.d(TAG, "resetAccumulatorsReceiver.onReceive()");
            for (MySensor mySensor : getSensors()) {
                if (mySensor instanceof MyAccumulatorSensor) {
                    ((MyAccumulatorSensor) mySensor).reset();
                }
            }
            onAccumulatorsReset();
        }
    };

    protected void onAccumulatorsReset() {
    }

    /**
     * Initializes the device, registers the accumulator-reset receiver, and invokes {@link #addSensors()}.
     *
     * <p><b>Construction-Order Invariant (ARC-07)</b>: Because {@link #addSensors()} executes during
     * {@code super(...)} before subclass field initializers run, subclasses MUST NOT declare explicit
     * {@code = null} (or non-default) field initializers on sensor fields assigned inside
     * {@link #addSensors()} (use uninitialized Java fields or Kotlin {@code lateinit var}), and
     * {@link #addSensors()} MUST NOT depend on subclass constructor parameters or initialized fields.
     * Subclasses that create sensors dynamically after construction (e.g. {@code AttFusedDevice})
     * should leave {@link #addSensors()} empty and add/register sensors in their own {@code init} block.
     */
    public MyDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType) {
        mContext = context;
        mMySensorManager = mySensorManager;
        mDeviceType = deviceType;
        mDevicesDatabaseManager = DevicesDatabaseManager.getInstance(mContext);

        ContextCompat.registerReceiver(mContext, resetAccumulatorsReceiver, resetAccumulatorsFilter, ContextCompat.RECEIVER_NOT_EXPORTED);

        addSensors();
    }

    protected void setLastActive() {
        mDevicesDatabaseManager.setLastActive(mDeviceId);
    }

    protected void setBatteryPercentage(int percentage) {
        if (!BleBatteryLevelValidator.isValidBatteryPercentage(percentage)) return;
        mBatteryPercentage = percentage;
        mDevicesDatabaseManager.setBatteryPercentage(mDeviceId, percentage);
    }

    public int getBatteryPercentage() {
        return mBatteryPercentage;
    }

    public long getDeviceId() {
        return mDeviceId;
    }

    public MySensorManager getMySensorManager() {
        return mMySensorManager;
    }

    // Note,  this will only work properly, when the device is in the database...
    @Nullable
    public String getName() {
        if (mCachedDeviceName != null) {
            return mCachedDeviceName;
        }
        String name = mDevicesDatabaseManager.getDeviceName(getDeviceId());
        if (name != null) {
            mCachedDeviceName = name;
        }
        return name;
    }

    public void invalidateDeviceNameCache() {
        mCachedDeviceName = null;
    }

    @Nullable
    public String getManufacturerName() {
        String cached = mCachedManufacturerName;
        if (cached != null) {
            return cached;
        }
        String manufacturer = mDevicesDatabaseManager.getManufacturerName(mDeviceId);
        if (manufacturer != null) {
            mCachedManufacturerName = manufacturer;
        }
        return manufacturer;
    }

    protected void setManufacturerName(String name) {
        if (DEBUG) Log.i(TAG, "woho, we have a manufacturer: " + name);
        mCachedManufacturerName = name;
        mDevicesDatabaseManager.setManufacturerName(mDeviceId, name);
    }

    public boolean isPaired() {
        return mDevicesDatabaseManager.isPaired(mDeviceId);
    }


    protected abstract void addSensors();

    protected synchronized void addSensor(MySensor mySensor) {
        if (DEBUG) {
            Log.d(TAG, "addSensor(" + mySensor.getSensorType().name() + ")");
        }

        MySensor previousSensor = mSensorMap.put(mySensor.getSensorType(), mySensor);
        if (previousSensor != null && previousSensor != mySensor) {
            if (DEBUG) {
                Log.d(TAG, "addSensor: replacing previous sensor instance for type " + mySensor.getSensorType().name());
            }
            previousSensor.deactivateSensor();
            if (mMySensorManager != null) {
                mMySensorManager.unregisterSensor(previousSensor);
            }
        }
    }

    protected synchronized void removeSensor(SensorType sensorType) {
        if (DEBUG) Log.d(TAG, "removeSensor(" + sensorType.name() + ")");

        mSensorMap.remove(sensorType);
    }

    protected void registerSensors() {
        if (DEBUG) {
            Log.d(TAG, "registerSensors()");
        }

        if (!mSensorsRegistered) {
            mMySensorManager.registerSensors(getSensors());
            mSensorsRegistered = true;
        }

        for (MySensor mySensor : getSensors()) {
            if (DEBUG) Log.d(TAG, "activating Sensor: " + mySensor.getSensorType().name());
            mySensor.activateSensor();
        }

        notifySensorsChanged();
    }

    protected void notifySensorsChanged() {
        mContext.sendBroadcast(new Intent(BANALService.SENSORS_CHANGED)
                .setPackage(mContext.getPackageName()));
    }

    protected void addAndRegisterSensor(MySensor mySensor) {
        // TODO; maybe, we should check whether this sensor is already added and registered???
        addSensor(mySensor);
        mMySensorManager.registerSensor(mySensor);
        mySensor.activateSensor();

        notifySensorsChanged();
    }

    // avoid calling notifySensorsChanged() several times...
    protected void addAndRegisterSensors(List<MySensor> mySensorList) {
        for (MySensor mySensor : mySensorList) {
            addSensor(mySensor);
            mMySensorManager.registerSensor(mySensor);
            mySensor.activateSensor();
        }

        notifySensorsChanged();
    }

    protected void unregisterSensors() {
        if (DEBUG) {
            Log.d(TAG, "unregisterSensors()");
        }

        // tell all sensors that the data is invalid
        for (MySensor mySensor : getSensors()) {
            mySensor.deactivateSensor();
        }

        if (mSensorsRegistered) {

            // then unregister all sensors
            mMySensorManager.unregisterSensors(getSensors());
            mSensorsRegistered = false;
        }

        notifySensorsChanged();
    }

    protected boolean sensorsRegistered() {
        return mSensorsRegistered;
    }

    public String getMainSensorStringValue() {
        MySensor mainSensor = getMainSensor();
        if (mainSensor == null) {
            SensorType fallbackType = getDeviceType().getMainSensorType();
            String formatted = (fallbackType != null) ? fallbackType.getMyFormatter().format(null) : null;
            return (formatted != null) ? formatted : "--";
        }
        return mainSensor.getStringValue();
    }

    protected MySensor getMainSensor() {
        return getSensor(getDeviceType().getMainSensorType());
    }

    @NonNull
    public SimpleSensorData getMainSensorData() {
        MySensor mainSensor = getMainSensor();
        if (mainSensor == null) {
            SensorType fallbackType = getDeviceType().getMainSensorType();
            if (fallbackType == null) {
                fallbackType = SensorType.ALTITUDE;
            }
            String formatted = fallbackType.getMyFormatter().format(null);
            return new SimpleSensorData((formatted != null) ? formatted : "--", fallbackType);
        }

        return new SimpleSensorData(mainSensor.getStringValue(), mainSensor.getSensorType());
    }

    public List<SimpleSensorData> getAllSensorData() {
        List<SimpleSensorData> sensorDataList = new ArrayList<>();

        for (MySensor sensor : getSensors()) {
            sensorDataList.add(new SimpleSensorData(sensor.getStringValue(), sensor.getSensorType()));
        }

        return sensorDataList;
    }

    public void shutDown() {
        if (DEBUG) Log.i(TAG, "shutDown(): " + mDeviceType.name());

        unregisterSensors();

        LifecycleUtils.safeUnregisterReceiver(mContext, resetAccumulatorsReceiver, TAG);
    }

    public final DeviceType getDeviceType() {
        return mDeviceType;
    }

    /**
     * returns the Sensors
     */
    public synchronized Collection<MySensor> getSensors() {
        return new ArrayList<>(mSensorMap.values());
    }

    public synchronized int getNrOfSensors() {
        return mSensorMap.size();
    }

    /**
     * returns the corresponding Sensor when available, otherwise null
     */
    public synchronized MySensor getSensor(SensorType sensorType) {
        return mSensorMap.get(sensorType);
    }

    protected void newLap() {
        if (DEBUG) Log.d(TAG, "newLap()");
    }

}
