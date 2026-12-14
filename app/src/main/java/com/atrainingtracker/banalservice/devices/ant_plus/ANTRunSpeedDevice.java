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

package com.atrainingtracker.banalservice.devices.ant_plus;

import android.content.Context;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.odometry.RawFootPodDistanceProvider;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc.ICalorieDataReceiver;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc.IDistanceReceiver;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc.IInstantaneousCadenceReceiver;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc.IInstantaneousSpeedReceiver;
import com.dsi.ant.plugins.antplus.pcc.AntPlusStrideSdmPcc.IStrideCountReceiver;
import com.dsi.ant.plugins.antplus.pcc.defines.EventFlag;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc;
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle;

import java.math.BigDecimal;

/**
 * Stride Based Speed and Distance MyANTDevice
 */
public class ANTRunSpeedDevice extends MyANTDevice implements RawFootPodDistanceProvider {
    private static final String TAG = "ANTRunSpeedDevice";
    private static final boolean DEBUG = BANALService.getDebug(false);
    private final Object mDistanceLock = new Object();
    private double mLastRawHardwareDistance = Double.NaN;
    private double mRawCumulativeDistanceMeters = 0.0;
    private double mCalibratedCumulativeDistanceMeters = 0.0;
    protected MySensor<Double> mCadenceSensor;
    protected MySensor<Double> mSpeedSensor;
    protected MySensor<Double> mPaceSensor;
    protected MyDoubleAccumulatorSensor mDistanceSensor;
    protected MyDoubleAccumulatorSensor mLapDistanceSensor;
    protected MyIntegerAccumulatorSensor mStridesSensor;
    protected MyIntegerAccumulatorSensor mCaloriesSensor;
    private AntPlusStrideSdmPcc mStrideSdmPcc = null;


    /**
     * constructor
     */
    public ANTRunSpeedDevice(Context context, MySensorManager mySensorManager, long deviceID, int antDeviceNumber) {
        super(context, mySensorManager, DeviceType.RUN_SPEED, deviceID, antDeviceNumber);
    }

    @Override
    protected void addSensors() {
        mCadenceSensor = new MySensor<Double>(this, SensorType.CADENCE);
        mSpeedSensor = new MySensor<Double>(this, SensorType.SPEED_mps);
        mPaceSensor = new MySensor<Double>(this, SensorType.PACE_spm);
        mDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m, true);
        mLapDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m_LAP, true);
        mStridesSensor = new MyIntegerAccumulatorSensor(this, SensorType.STRIDES, true);
        mCaloriesSensor = new MyIntegerAccumulatorSensor(this, SensorType.CALORIES, true);

        addSensor(mCadenceSensor);
        addSensor(mSpeedSensor);
        addSensor(mPaceSensor);
        addSensor(mDistanceSensor);
        addSensor(mLapDistanceSensor);
        addSensor(mStridesSensor);
        addSensor(mCaloriesSensor);
    }

    @Override
    protected void newLap() {
        if (mLapDistanceSensor != null) {
            mLapDistanceSensor.reset();
        }
    }

    @Override
    protected PccReleaseHandle requestAccess() {
        return AntPlusStrideSdmPcc.requestAccess(mContext, getANTDeviceNumber(), 0, new MyResultReceiver<AntPlusStrideSdmPcc>(), new MyDeviceStateChangeReceiver());
    }


    @Override
    protected void setSpecificPcc(AntPluginPcc antPluginPcc) {
        mStrideSdmPcc = (AntPlusStrideSdmPcc) antPluginPcc;
    }


    @Override
    protected void registerSensors() {
        super.registerSensors();
        if (mContext != null && mDeviceId > 0L) {
            try {
                com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
                        .getInstance(mContext).syncFactorForDeviceAsync(mDeviceId);
            } catch (Throwable ignored) { }
        }
    }

    @Override
    protected void subscribeSpecificEvents() {
        synchronized (mDistanceLock) { mLastRawHardwareDistance = Double.NaN; }
        if (mStrideSdmPcc == null) return;
        mStrideSdmPcc.subscribeCalorieDataEvent((ts, flags, cal) -> mCaloriesSensor.accumulate((int) cal));
        mStrideSdmPcc.subscribeDistanceEvent((ts, flags, dist) -> processRawDistanceMeasurement(dist));
        mStrideSdmPcc.subscribeInstantaneousCadenceEvent((ts, flags, cad) -> {
            if (cad != null) mCadenceSensor.newValue(cad.doubleValue());
        });
        mStrideSdmPcc.subscribeInstantaneousSpeedEvent((ts, flags, spd) -> {
            if (spd != null) {
                double speed = mCalibrationFactor * spd.doubleValue();
                mSpeedSensor.newValue(speed);
                mPaceSensor.newValue(speed > 0.0 ? 1.0 / speed : null);
            } else {
                mSpeedSensor.newValue(0.0);
                mPaceSensor.newValue(null);
            }
        });
        mStrideSdmPcc.subscribeStrideCountEvent((ts, flags, strides) -> mStridesSensor.accumulate((int) strides));
    }

    @Override protected void onNewCalibrationFactor() { /* volatile mCalibrationFactor applied incrementally */ }
    @Override protected void unregisterSensors() {
        super.unregisterSensors();
        synchronized (mDistanceLock) { mLastRawHardwareDistance = Double.NaN; }
    }
    @Override public double getRawCumulativeDistanceMeters() { synchronized (mDistanceLock) { return mRawCumulativeDistanceMeters; } }
    @Override public double getActiveCalibrationFactor() { return mCalibrationFactor; }

    private void processRawDistanceMeasurement(@androidx.annotation.Nullable BigDecimal cumulativeDistance) {
        if (cumulativeDistance == null) return;
        double rawHardware = cumulativeDistance.doubleValue();
        if (!Double.isFinite(rawHardware) || rawHardware < 0.0) return;
        final double calibratedTotal;
        synchronized (mDistanceLock) {
            double deltaRaw = 0.0;
            if (Double.isNaN(mLastRawHardwareDistance) || rawHardware < mLastRawHardwareDistance) {
                mLastRawHardwareDistance = rawHardware;
            } else {
                deltaRaw = rawHardware - mLastRawHardwareDistance;
                mLastRawHardwareDistance = rawHardware;
            }
            mRawCumulativeDistanceMeters += deltaRaw;
            mCalibratedCumulativeDistanceMeters += deltaRaw * mCalibrationFactor;
            calibratedTotal = mCalibratedCumulativeDistanceMeters;
        }
        if (mDistanceSensor != null) mDistanceSensor.accumulate(calibratedTotal);
        if (mLapDistanceSensor != null) mLapDistanceSensor.accumulate(calibratedTotal);
    }

    @androidx.annotation.VisibleForTesting public void onDistanceMeasurementForTesting(@androidx.annotation.Nullable BigDecimal d) { processRawDistanceMeasurement(d); }
    @androidx.annotation.VisibleForTesting public void setCalibrationFactorForTesting(double f) { synchronized (mDistanceLock) { mCalibrationFactor = f; } }
    @androidx.annotation.VisibleForTesting public double getCalibratedCumulativeDistanceForTesting() { synchronized (mDistanceLock) { return mCalibratedCumulativeDistanceMeters; } }
    @Override protected void subscribeCommonEvents() { onNewCommonPccFound(mStrideSdmPcc); }
}
