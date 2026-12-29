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

package com.atrainingtracker.banalservice.sensor;

import android.util.Log;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.MyDevice;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;


public class MySensor<T> {
    private static final String TAG = "MySensor";
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected MyDevice mDevice;
    protected SensorType mSensorType;
    protected volatile T mValue = null;
    protected volatile boolean mActivated = true;
    protected final CopyOnWriteArrayList<SensorListener> mSensorListeners = new CopyOnWriteArrayList<>();
    protected volatile long mLastUpdateTimestamp = 0L;
    private final AtomicInteger mNonFiniteDropCount = new AtomicInteger(0);

    /**
     * Returns {@code true} when {@code value} is safe to publish: {@code null} (clear/disconnect),
     * non-numeric payloads, exact integer types, or finite floating-point numbers (REQ-TRK-102.1).
     */
    public static boolean isFiniteValue(Object value) {
        if (value == null || !(value instanceof Number)) return true;
        if (value instanceof Double) return Double.isFinite((Double) value);
        if (value instanceof Float) return Float.isFinite((Float) value);
        if (value instanceof Integer || value instanceof Long
                || value instanceof Short || value instanceof Byte) return true;
        return Double.isFinite(((Number) value).doubleValue());
    }

    /**
     * Emits a rate-limited warning (first 3 occurrences, then every 60th) when a non-finite
     * floating-point input is dropped, safely absorbing unmocked {@link Log} on plain JVM tests.
     */
    protected final void logNonFiniteDrop(String context, Object value) {
        int count = mNonFiniteDropCount.incrementAndGet();
        if (count <= 3 || count % 60 == 0) {
            try {
                Log.w(TAG, "Dropping non-finite value in " + context + " for "
                        + mDevice + ", " + mSensorType + ": " + value + " (drops=" + count + ")");
            } catch (Throwable ignored) {
                // Plain JVM unit tests without android.util.Log stubbed
            }
        }
    }

    public MySensor(MyDevice myDevice, SensorType sensorType) {
        mDevice = myDevice;
        mSensorType = sensorType;
        mActivated = true;
    }

    public void activateSensor() {
        mActivated = true;
    }

    public void deactivateSensor() {
        mActivated = false;
        mValue = null;
        for (SensorListener sensorListener : mSensorListeners) {
            sensorListener.newValue(null);
        }
    }

    public boolean isActivated() {
        return mActivated;
    }

    public void addSensorListener(SensorListener sensorListener) {
        if (DEBUG) Log.i(TAG, "addSensorListener() to " + mDevice + ", " + mSensorType);
        if (sensorListener == null) {
            return;
        }

        mSensorListeners.addIfAbsent(sensorListener);   // first, add the listener to the list
        if (mActivated) {
            sensorListener.newValue(mValue);    // then, inform the listener about the current value
        }
    }

    public void removeSensorListener(SensorListener sensorListener) {
        if (sensorListener == null) {
            return;
        }
        mSensorListeners.remove(sensorListener);
    }

    public void newValue(T value) {
        if (!isFiniteValue(value)) {
            logNonFiniteDrop("newValue", value);
            return;
        }
        if (DEBUG) Log.i(TAG, "newValue for " + mDevice + ", " + mSensorType + ": " + value);
        if (mActivated) {
            mValue = value;
            mLastUpdateTimestamp = System.currentTimeMillis();
            T currentValue = getValue();

            // inform all the listeners
            for (SensorListener sensorListener : mSensorListeners) {
                if (DEBUG) Log.i(TAG, "informing sensorListener " + sensorListener);

                sensorListener.newValue(currentValue);
            }
        }
    }

    public T getValue() {
        // Log.d(TAG, "getValue");
        if (mActivated) {
            return mValue;
        } else {
            return null;
        }
    }

    public String getStringValue() {
        return mSensorType.getMyFormatter().format(getValue());
    }

    public SensorType getSensorType() {
        return mSensorType;
    }

    public SensorValueType getSensorValueType() {
        return mSensorType.getSensorValueType();
    }

    public MyDevice getDevice() {
        return mDevice;
    }

    public String getDeviceName() {
        return mDevice != null ? mDevice.getName() : null;
    }

    /**
     * Returns the epoch timestamp (ms) when this sensor last received a value via {@link #newValue(Object)}.
     *
     * @return last update timestamp in milliseconds, or {@code 0L} if never updated.
     */
    public long getLastUpdateTimestamp() {
        return mLastUpdateTimestamp;
    }

    public SensorData<T> getSensorData() {
        return new SensorData<T>(getSensorType(), getValue(), getStringValue(), getDeviceName(), getLastUpdateTimestamp());
    }

    public interface SensorListener<T> {
        void newValue(T value);
    }

}   
