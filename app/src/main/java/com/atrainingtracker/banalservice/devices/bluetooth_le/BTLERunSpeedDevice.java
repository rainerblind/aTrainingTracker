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

package com.atrainingtracker.banalservice.devices.bluetooth_le;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.content.Context;
import android.util.Log;

import androidx.annotation.VisibleForTesting;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.odometry.RawFootPodDistanceProvider;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class BTLERunSpeedDevice extends MyBTLEDevice implements RawFootPodDistanceProvider {
    private static final boolean DEBUG = BANALService.getDebug(false);
    private static final long MAX_PLAUSIBLE_RAW_TICK_DELTA = 100_000L; // 10 km in 0.1 m units
    private final ScheduledExecutorService mScheduler = Executors.newScheduledThreadPool(1);
    private final Object mDistanceLock = new Object();
    protected MySensor<Integer> mCadenceSensor;
    protected MySensor<Double> mSpeedSensor;
    protected MySensor<Double> mPaceSensor;
    protected MyDoubleAccumulatorSensor mDistanceSensor;    // WTF: a distance sensor is not always present in bluetooth devices!
    protected MyDoubleAccumulatorSensor mLapDistanceSensor;
    private final String TAG = "BTLERunSpeedDevice";
    private static final long PACKET_TIMEOUT_THRESHOLD_MS = 5000L;
    private volatile boolean mDistancePresent;
    private volatile double mDistance = 0;
    private volatile double mSpeed;
    private double mRawSpeed = 0.0;
    private long mLastRawHardwareTicks = -1L;
    private double mRawCumulativeDistanceMeters = 0.0;
    private double mCalibratedCumulativeDistanceMeters = 0.0;
    private volatile long mLastMeasurementTimestamp;
    final Runnable distanceCalculator = new Runnable() {
        public void run() {
            if (!mDistancePresent) {
                long now = System.currentTimeMillis();
                final double calibratedTotal;
                synchronized (mDistanceLock) {
                    if (mLastMeasurementTimestamp > 0 && (now - mLastMeasurementTimestamp) <= PACKET_TIMEOUT_THRESHOLD_MS) {
                        double deltaRaw = mRawSpeed;
                        mRawCumulativeDistanceMeters += deltaRaw;
                        mCalibratedCumulativeDistanceMeters += deltaRaw * mCalibrationFactor;
                        mDistance = mCalibratedCumulativeDistanceMeters;
                        calibratedTotal = mCalibratedCumulativeDistanceMeters;
                    } else {
                        if (DEBUG) {
                            Log.d(TAG, "distanceCalculator: packet timeout or no measurement, skipping distance accumulation");
                        }
                        return;
                    }
                }
                if (DEBUG) Log.d(TAG, "had to calc distance (in meters): " + calibratedTotal);
                if (mDistanceSensor != null) {
                    mDistanceSensor.accumulate(calibratedTotal);
                }
                if (mLapDistanceSensor != null) {
                    mLapDistanceSensor.accumulate(calibratedTotal);
                }
            }
        }
    };
    //TODO: there might be a stride length sensor
    private final ScheduledFuture mDistanceCalculatorHandle;

    /**
     * constructor
     **/
    public BTLERunSpeedDevice(Context context, MySensorManager mySensorManager, long deviceID, String address) {
        super(context, mySensorManager, DeviceType.RUN_SPEED, deviceID, address);
        if (DEBUG) Log.d(TAG, "creating BT run speed device");

        mDistanceCalculatorHandle = mScheduler.scheduleAtFixedRate(distanceCalculator, 0, // initial delay
                1, // sampling time
                TimeUnit.SECONDS);
    }

    @Override
    protected void addSensors() {
        mCadenceSensor = new MySensor<Integer>(this, SensorType.CADENCE);
        mSpeedSensor = new MySensor<Double>(this, SensorType.SPEED_mps);
        mPaceSensor = new MySensor<Double>(this, SensorType.PACE_spm);
        mDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m, true);
        mLapDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m_LAP, true);

        addSensor(mCadenceSensor);
        addSensor(mSpeedSensor);
        addSensor(mPaceSensor);
        addSensor(mDistanceSensor);
        addSensor(mLapDistanceSensor);
    }

    @Override
    protected void newLap() {
        if (mLapDistanceSensor != null) {
            mLapDistanceSensor.reset();
        }
    }

    @Override
    protected void measurementCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (characteristic == null) {
            return;
        }
        byte[] value = characteristic.getValue();
        if (value == null || value.length < 4) {
            if (DEBUG) Log.w(TAG, "measurementCharacteristicUpdate: packet too short or null");
            return;
        }

        try {
            Integer flag = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
            if (flag == null) {
                return;
            }

            boolean stride_length_present = (flag & 0x01) != 0;
            if (DEBUG) Log.i(TAG, "stride length " + (stride_length_present ? "" : "not ") + "present");
            mDistancePresent = (flag & 0x02) != 0;
            // boolean walking                = (flag & 0x04) == 0;
            // boolean running                = (flag & 0x04) == 0;
            int distance_offset = stride_length_present ? 6 : 4;
            if (DEBUG) Log.i(TAG, "distance_offset=" + distance_offset);

            Integer speedInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 1); // Unit is in m/s with a resolution of 1/256 s
            if (speedInt != null) {
                double rawSpd = speedInt / 256.0;
                final double calibratedSpeed;
                synchronized (mDistanceLock) {
                    mRawSpeed = rawSpd;
                    calibratedSpeed = mCalibrationFactor * rawSpd;
                    mSpeed = calibratedSpeed;
                    mLastMeasurementTimestamp = System.currentTimeMillis();
                }
                mSpeedSensor.newValue(calibratedSpeed);
                if (calibratedSpeed > 0.0) {
                    mPaceSensor.newValue(1.0 / calibratedSpeed);
                } else {
                    mPaceSensor.newValue(null);
                }
            }

            Integer cadence = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 3);
            if (cadence != null && mCadenceSensor != null) {
                mCadenceSensor.newValue(cadence);
            }

            if (stride_length_present) {
                if (value.length >= 6) {
                    Integer strideLength = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 4);
                    if (DEBUG && strideLength != null) {
                        Log.i(TAG, "strideLength=" + strideLength + " cm");
                    }
                } else {
                    Log.w(TAG, "Stride length present in flags but packet truncated: length=" + value.length);
                }
            }

            if (mDistancePresent) {
                if (value.length >= distance_offset + 4) {
                    Integer rawDistance = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, distance_offset);
                    if (rawDistance != null) {
                        long rawTicks = rawDistance.longValue() & 0xFFFFFFFFL;
                        final double calibratedTotal;
                        synchronized (mDistanceLock) {
                            double deltaRaw = 0.0;
                            if (mLastRawHardwareTicks < 0L) {
                                mLastRawHardwareTicks = rawTicks;
                            } else {
                                long deltaTicks = (rawTicks - mLastRawHardwareTicks) & 0xFFFFFFFFL;
                                if (deltaTicks <= MAX_PLAUSIBLE_RAW_TICK_DELTA) {
                                    deltaRaw = deltaTicks / 10.0;
                                }
                                mLastRawHardwareTicks = rawTicks;
                            }
                            mRawCumulativeDistanceMeters += deltaRaw;
                            mCalibratedCumulativeDistanceMeters += deltaRaw * mCalibrationFactor;
                            mDistance = mCalibratedCumulativeDistanceMeters;
                            calibratedTotal = mCalibratedCumulativeDistanceMeters;
                        }
                        if (DEBUG) Log.d(TAG, "got distance (in meters): " + calibratedTotal);
                        mDistanceSensor.accumulate(calibratedTotal);
                        mLapDistanceSensor.accumulate(calibratedTotal);
                    }
                } else {
                    Log.w(TAG, "Distance present in flags but packet truncated: length=" + value.length + ", offset=" + distance_offset);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error parsing RSC characteristic notification", e);
        }
    }

    @Override
    protected void registerSensors() {
        super.registerSensors();
        if (mContext != null && mDeviceId > 0L) {
            try {
                com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
                        .getInstance(mContext).syncFactorForDeviceAsync(mDeviceId);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onNewCalibrationFactor() {
        synchronized (mDistanceLock) {
            mSpeed = mCalibrationFactor * mRawSpeed;
        }
    }

    @Override
    protected void unregisterSensors() {
        super.unregisterSensors();
        synchronized (mDistanceLock) {
            mSpeed = 0.0;
            mRawSpeed = 0.0;
            mLastRawHardwareTicks = -1L;
            mLastMeasurementTimestamp = 0L;
        }
    }

    @Override
    public double getRawCumulativeDistanceMeters() {
        synchronized (mDistanceLock) {
            return mRawCumulativeDistanceMeters;
        }
    }

    @Override
    public double getActiveCalibrationFactor() {
        return mCalibrationFactor;
    }

    @Override
    public void shutDown() {
        super.shutDown();

        if (mDistanceCalculatorHandle != null) {
            mDistanceCalculatorHandle.cancel(true);
        }
        mScheduler.shutdownNow();
    }

    @VisibleForTesting
    public ScheduledExecutorService getSchedulerForTesting() {
        return mScheduler;
    }

    @VisibleForTesting
    public ScheduledFuture<?> getDistanceCalculatorHandleForTesting() {
        return mDistanceCalculatorHandle;
    }

    @VisibleForTesting
    public Runnable getDistanceCalculatorRunnableForTesting() {
        return distanceCalculator;
    }

    @VisibleForTesting
    public double getSpeedForTesting() {
        synchronized (mDistanceLock) {
            return mSpeed;
        }
    }

    @VisibleForTesting
    public void setSpeedForTesting(double speed) {
        synchronized (mDistanceLock) {
            this.mSpeed = speed;
            double factor = mCalibrationFactor > 1e-6 ? mCalibrationFactor : 1.0;
            this.mRawSpeed = speed / factor;
        }
    }

    @VisibleForTesting
    public double getDistanceForTesting() {
        synchronized (mDistanceLock) {
            return mDistance;
        }
    }

    @VisibleForTesting
    public void setDistanceForTesting(double distance) {
        synchronized (mDistanceLock) {
            this.mDistance = distance;
            this.mCalibratedCumulativeDistanceMeters = distance;
            double factor = mCalibrationFactor > 1e-6 ? mCalibrationFactor : 1.0;
            this.mRawCumulativeDistanceMeters = distance / factor;
        }
    }

    @VisibleForTesting
    public void setCalibrationFactorForTesting(double factor) {
        synchronized (mDistanceLock) {
            this.mCalibrationFactor = factor;
        }
        onNewCalibrationFactor();
    }

    @VisibleForTesting
    public boolean isDistancePresentForTesting() {
        return mDistancePresent;
    }

    @VisibleForTesting
    public void setDistancePresentForTesting(boolean distancePresent) {
        this.mDistancePresent = distancePresent;
    }

    @VisibleForTesting
    public long getLastMeasurementTimestampForTesting() {
        return mLastMeasurementTimestamp;
    }

    @VisibleForTesting
    public void setLastMeasurementTimestampForTesting(long timestamp) {
        this.mLastMeasurementTimestamp = timestamp;
    }

    @VisibleForTesting
    public void onMeasurementCharacteristicUpdateForTesting(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        measurementCharacteristicUpdate(gatt, characteristic);
    }
}
