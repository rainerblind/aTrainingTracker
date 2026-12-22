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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

abstract public class BTLEBikeDevice extends MyBTLEDevice {
    private static final int CSC_TIME_RESOLUTION_HZ = 1024;
    private static final boolean DEBUG = BANALService.getDebug(false);

    protected final CscRevolutionTracker mCscRevolutionTracker = new CscRevolutionTracker(CSC_TIME_RESOLUTION_HZ);
    protected MySensor<Double> mCadenceSensor;
    protected MySensor<Double> mSpeedSensor;
    protected MySensor<Double> mPaceSensor;
    protected MyDoubleAccumulatorSensor mDistanceSensor;
    protected MyDoubleAccumulatorSensor mLapDistanceSensor;
    private final String TAG = "BTLEBikeDevice";
    private final AtomicReference<Runnable> mWheelDecayRunnable = new AtomicReference<>(null);
    private volatile LongSupplier mClockMs = BlePowerStreamWatchdog::defaultMonotonicClockMs;


    /**
     * constructor
     **/
    public BTLEBikeDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType, long deviceID, String address) {
        super(context, mySensorManager, deviceType, deviceID, address);
    }

    protected void addCadenceSensor() {
        if (DEBUG) Log.i(TAG, "addCadenceSensor()");

        mCadenceSensor = new MySensor<Double>(this, SensorType.CADENCE);
        addSensor(mCadenceSensor);
    }

    protected void addSpeedAndDistanceSensors() {
        if (DEBUG) Log.i(TAG, "addSpeedAndDistanceSensors()");

        mSpeedSensor = new MySensor<Double>(this, SensorType.SPEED_mps);
        mPaceSensor = new MySensor<Double>(this, SensorType.PACE_spm);
        mDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m, true);
        mLapDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m_LAP, true);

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
    protected void unregisterSensors() {
        cancelWheelDecayTimer();
        super.unregisterSensors();
        mCscRevolutionTracker.reset();
    }

    @Override
    protected void onGattTeardownCleanup() {
        cancelWheelDecayTimer();
        super.onGattTeardownCleanup();
    }

    @Override
    public void pauseGattOperations() {
        super.pauseGattOperations();
        cancelWheelDecayTimer();
    }

    @Override
    public void shutDown() {
        super.shutDown();
        cancelWheelDecayTimer();
    }

    @VisibleForTesting
    public void setClockMsForTesting(@NonNull LongSupplier clockMs) {
        mClockMs = clockMs;
    }

    @VisibleForTesting
    @Nullable
    public Runnable getWheelDecayRunnableForTesting() {
        return mWheelDecayRunnable.get();
    }

    private void cancelWheelDecayTimer() {
        Runnable previous = mWheelDecayRunnable.getAndSet(null);
        if (previous != null && mHandler != null) {
            mHandler.removeCallbacks(previous);
        }
    }

    private void scheduleWheelDecayTimerIfNeeded(long nowMs) {
        if (mHandler == null || mIsShutDown || isGattPaused() || mSpeedSensor == null) {
            cancelWheelDecayTimer();
            return;
        }
        long delayMs = mCscRevolutionTracker.nextWheelDecayDelayMs(nowMs);
        if (delayMs == CscRevolutionTracker.NO_DECAY_TIMER_MS) {
            cancelWheelDecayTimer();
            return;
        }
        Runnable next = new Runnable() {
            @Override
            public void run() {
                onWheelDecayTimerFired(this);
            }
        };
        Runnable previous = mWheelDecayRunnable.getAndSet(next);
        if (previous != null) {
            mHandler.removeCallbacks(previous);
        }
        mHandler.postDelayed(next, delayMs);
        if (mIsShutDown || isGattPaused()) {
            mWheelDecayRunnable.compareAndSet(next, null);
            mHandler.removeCallbacks(next);
        }
    }

    private void onWheelDecayTimerFired(Runnable self) {
        if (mWheelDecayRunnable.get() != self) {
            return;
        }
        mWheelDecayRunnable.compareAndSet(self, null);
        if (mIsShutDown || isGattPaused() || mSpeedSensor == null) {
            return;
        }
        long nowMs = mClockMs.getAsLong();
        CscRevolutionTracker.WheelUpdate update =
                mCscRevolutionTracker.evaluateWheelDecay(mCalibrationFactor, nowMs);
        applyWheelDecayUpdate(update, mSpeedSensor, mPaceSensor, mMySensorManager, TAG, DEBUG);
        scheduleWheelDecayTimerIfNeeded(nowMs);
    }

    @Override
    protected void measurementCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (characteristic == null) {
            return;
        }
        byte[] value = characteristic.getValue();
        if (value == null || value.length < 1) {
            if (DEBUG) Log.w(TAG, "measurementCharacteristicUpdate: packet too short or null");
            return;
        }

        try {
            Integer flag = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
            if (flag == null) {
                return;
            }

            boolean wheelRevolutionDataPresent = (flag & 0x01) == 0x01;
            boolean crankRevolutionDataPresent = (flag & 0x02) == 0x02;

            int crankDataOffset = 1;
            if (wheelRevolutionDataPresent) {
                if (DEBUG) Log.i(TAG, "wheelRevolutionDataPresent");

                crankDataOffset = 7;

                if (value.length >= 7) {
                    Integer cumulativeWheelRevolutionsInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, 1);
                    Integer wheelEventTimeInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 5);

                    if (cumulativeWheelRevolutionsInt != null && wheelEventTimeInt != null) {
                        long cumulativeWheelRevolutions = cumulativeWheelRevolutionsInt.longValue() & 0xFFFFFFFFL;
                        long wheelEventTime = wheelEventTimeInt.longValue() & 0xFFFFL;

                        if (DEBUG)
                            Log.i(TAG, "revolutions: " + cumulativeWheelRevolutions + ", time: " + wheelEventTime);

                        if (mSpeedSensor != null) {  // necessary because there was a crash with this case in production.
                            long nowMs = mClockMs.getAsLong();
                            applyWheelSample(
                                    mCscRevolutionTracker,
                                    cumulativeWheelRevolutions,
                                    wheelEventTime,
                                    mCalibrationFactor,
                                    nowMs,
                                    mSpeedSensor,
                                    mPaceSensor,
                                    mDistanceSensor,
                                    mLapDistanceSensor,
                                    mMySensorManager,
                                    TAG,
                                    DEBUG);
                            scheduleWheelDecayTimerIfNeeded(nowMs);
                        }
                    }
                } else {
                    Log.w(TAG, "Wheel Revolution Data present in flags but packet truncated: length=" + value.length);
                    return;
                }
            }

            if (crankRevolutionDataPresent) {
                if (DEBUG) Log.i(TAG, "crankRevolutionDataPresent");

                if (value.length >= crankDataOffset + 4) {
                    Integer cumulativeCrankRevolutionsInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, crankDataOffset);
                    Integer crankEventTimeInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, crankDataOffset + 2);

                    if (cumulativeCrankRevolutionsInt != null && crankEventTimeInt != null) {
                        long cumulativeCrankRevolutions = cumulativeCrankRevolutionsInt.longValue() & 0xFFFFL;
                        long crankEventTime = crankEventTimeInt.longValue() & 0xFFFFL;

                        if (DEBUG)
                            Log.i(TAG, "revolutions: " + cumulativeCrankRevolutions + ", time: " + crankEventTime);

                        if (mCadenceSensor != null) {
                            applyCrankSample(
                                    mCscRevolutionTracker,
                                    cumulativeCrankRevolutions,
                                    crankEventTime,
                                    mCadenceSensor,
                                    TAG,
                                    DEBUG);
                        }
                    }
                } else {
                    Log.w(TAG, "Crank Revolution Data present in flags but packet truncated: length=" + value.length + ", offset=" + crankDataOffset);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error parsing CSC characteristic notification", e);
        }
    }

    static void applyWheelSample(
            CscRevolutionTracker tracker,
            long cumulativeWheelRevolutions,
            long wheelEventTime,
            double calibrationFactor,
            MySensor<Double> speedSensor,
            MySensor<Double> paceSensor,
            MyDoubleAccumulatorSensor distanceSensor,
            MyDoubleAccumulatorSensor lapDistanceSensor,
            MySensorManager wheelNotificationTarget,
            String tag,
            boolean debug) {
        applyWheelSample(
                tracker,
                cumulativeWheelRevolutions,
                wheelEventTime,
                calibrationFactor,
                BlePowerStreamWatchdog.defaultMonotonicClockMs(),
                speedSensor,
                paceSensor,
                distanceSensor,
                lapDistanceSensor,
                wheelNotificationTarget,
                tag,
                debug);
    }

    static void applyWheelSample(
            CscRevolutionTracker tracker,
            long cumulativeWheelRevolutions,
            long wheelEventTime,
            double calibrationFactor,
            long nowMs,
            MySensor<Double> speedSensor,
            MySensor<Double> paceSensor,
            MyDoubleAccumulatorSensor distanceSensor,
            MyDoubleAccumulatorSensor lapDistanceSensor,
            MySensorManager wheelNotificationTarget,
            String tag,
            boolean debug) {
        applyWheelSample(
                tracker,
                cumulativeWheelRevolutions,
                wheelEventTime,
                calibrationFactor,
                nowMs,
                speedSensor,
                paceSensor,
                distanceSensor,
                lapDistanceSensor,
                wheelNotificationTarget,
                wheelNotificationTarget,
                tag,
                debug);
    }

    static void applyWheelSample(
            CscRevolutionTracker tracker,
            long cumulativeWheelRevolutions,
            long wheelEventTime,
            double calibrationFactor,
            long nowMs,
            MySensor<Double> speedSensor,
            MySensor<Double> paceSensor,
            MyDoubleAccumulatorSensor distanceSensor,
            MyDoubleAccumulatorSensor lapDistanceSensor,
            @Nullable MySensorManager wheelNotificationTarget,
            @Nullable MySensorManager wheelEventTarget,
            String tag,
            boolean debug) {
        if (speedSensor == null) {
            return;
        }
        CscRevolutionTracker.WheelUpdate update = tracker.processWheel(
                cumulativeWheelRevolutions, wheelEventTime, calibrationFactor, nowMs);
        switch (update.getStatus()) {
            case COMPUTED:
                if (debug) Log.i(tag, "got new speed: " + update.getSpeedMps());
                speedSensor.newValue(update.getSpeedMps());
                Double paceSpm = update.getPaceSpm();
                if (paceSpm != null && paceSensor != null) {
                    paceSensor.newValue(paceSpm);
                }
                double deltaDistanceMeters = update.getDeltaDistanceMeters();
                if (debug) Log.i(tag, "got new distance delta: " + deltaDistanceMeters);
                if (Double.isFinite(deltaDistanceMeters) && deltaDistanceMeters >= 0.0) {
                    incrementWheelDistanceWithEventTime(
                            distanceSensor,
                            lapDistanceSensor,
                            deltaDistanceMeters,
                            wheelEventTarget,
                            update.getEventTimestampMonoMs());
                }
                if (wheelNotificationTarget != null) {
                    long sensorId = MySensorManager.resolveWheelSensorId(speedSensor);
                    wheelNotificationTarget.notifyWheelRevolutions(
                            sensorId, update.getRevDiff(), cumulativeWheelRevolutions, System.currentTimeMillis());
                }
                break;
            case DECAYED:
            case IDENTICAL_TICK_ZEROED:
                applyWheelDecayUpdate(update, speedSensor, paceSensor, wheelEventTarget, tag, debug);
                break;
            case IGNORED_OUT_OF_RANGE:
                Log.w(tag, "Discarded unplausible wheel sample: speed=" + update.getSpeedMps()
                        + " m/s (revDiff=" + update.getRevDiff() + ", timeDiff=" + update.getTimeDiff() + ")");
                break;
            case INITIAL_BASELINE:
            case NO_UPDATE:
                break;
        }
    }

    private static void incrementWheelDistanceWithEventTime(
            @Nullable MyDoubleAccumulatorSensor distanceSensor,
            @Nullable MyDoubleAccumulatorSensor lapDistanceSensor,
            double deltaDistanceMeters,
            @Nullable MySensorManager wheelEventTarget,
            long eventTimestampMonoMs) {
        boolean tagEventTime = eventTimestampMonoMs >= 0L && wheelEventTarget != null && distanceSensor != null;
        long distSensorId = tagEventTime ? MySensorManager.resolveWheelSensorId(distanceSensor) : 0L;
        if (tagEventTime) {
            wheelEventTarget.setPendingWheelEventTimestampMonoMs(distSensorId, eventTimestampMonoMs);
        }
        try {
            if (distanceSensor != null) {
                distanceSensor.increment(deltaDistanceMeters);
            }
            if (lapDistanceSensor != null) {
                lapDistanceSensor.increment(deltaDistanceMeters);
            }
        } finally {
            if (tagEventTime) {
                wheelEventTarget.clearPendingWheelEventTimestampMonoMs(distSensorId);
            }
        }
    }

    private static void applyWheelDecayUpdate(
            CscRevolutionTracker.WheelUpdate update,
            MySensor<Double> speedSensor,
            MySensor<Double> paceSensor,
            @Nullable MySensorManager wheelEventTarget,
            String tag,
            boolean debug) {
        if (speedSensor == null) {
            return;
        }
        if (update.getStatus() == CscRevolutionTracker.WheelStatus.DECAYED) {
            if (debug) Log.i(tag, "decayed wheel speed: " + update.getSpeedMps());
            boolean suppressFusion = wheelEventTarget != null;
            long speedSensorId = suppressFusion ? MySensorManager.resolveWheelSensorId(speedSensor) : 0L;
            Long previousSyntheticId = suppressFusion
                    ? wheelEventTarget.beginSyntheticWheelDecay(speedSensorId)
                    : null;
            try {
                speedSensor.newValue(update.getSpeedMps());
            } finally {
                if (suppressFusion) {
                    wheelEventTarget.endSyntheticWheelDecay(previousSyntheticId);
                }
            }
            Double paceSpm = update.getPaceSpm();
            if (paceSpm != null && paceSensor != null) {
                paceSensor.newValue(paceSpm);
            }
        } else if (update.getStatus() == CscRevolutionTracker.WheelStatus.IDENTICAL_TICK_ZEROED) {
            if (debug) Log.i(tag, "identical/stalled wheel times => reset speed to zero");
            speedSensor.newValue(0.0);
            if (paceSensor != null) {
                paceSensor.newValue(null);
            }
        }
    }

    static void applyCrankSample(
            CscRevolutionTracker tracker,
            long cumulativeCrankRevolutions,
            long crankEventTime,
            MySensor<Double> cadenceSensor,
            String tag,
            boolean debug) {
        if (cadenceSensor == null) {
            return;
        }
        CscRevolutionTracker.CrankUpdate update = tracker.processCrank(
                cumulativeCrankRevolutions, crankEventTime);
        switch (update.getStatus()) {
            case COMPUTED:
                if (debug) Log.i(tag, "got new cadence: " + update.getCadenceRpm());
                cadenceSensor.newValue(update.getCadenceRpm());
                break;
            case IDENTICAL_TICK_ZEROED:
                if (debug) Log.i(tag, "identical crank times => reset cadence to zero");
                cadenceSensor.newValue(0.0);
                break;
            case IGNORED_OUT_OF_RANGE:
                Log.w(tag, "Discarded unplausible cadence value: " + update.getCadenceRpm()
                        + " rpm (revDiff=" + update.getRevDiff() + ", timeDiff=" + update.getTimeDiff() + ")");
                break;
            case INITIAL_BASELINE:
            case NO_UPDATE:
                break;
        }
    }
}
