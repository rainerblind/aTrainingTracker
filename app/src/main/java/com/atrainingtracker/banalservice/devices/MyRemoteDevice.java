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
import com.atrainingtracker.trainingtracker.TrackingMode;
import com.atrainingtracker.util.LifecycleUtils;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.helpers.UIHelper;

/**
 * base class for remote devices that connect via ANT+ or Bluetooth
 */
public abstract class MyRemoteDevice extends MyDevice {
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected final IntentFilter mCalibrationFactorChangedFilter = new IntentFilter(BANALService.CALIBRATION_FACTOR_CHANGED);
    protected volatile double mCalibrationFactor = 1;
    private final String TAG = "MyRemoteDevice";
    private final BroadcastReceiver mCalibrationFactorChangedReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            long deviceId = intent.getLongExtra(BANALService.DEVICE_ID, -1);
            if (mDeviceId == deviceId) {
                mCalibrationFactor = intent.getDoubleExtra(BANALService.CALIBRATION_FACTOR, 1);
                if (DEBUG) Log.d(TAG, "got new calibrationFactor: " + mCalibrationFactor);
                onNewCalibrationFactor();
            }
        }
    };
    private final Object mSearchingLock = new Object();
    private volatile boolean mSearching = false;
    private volatile boolean mEverConnectedInSession = false;

    public MyRemoteDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType, long deviceId) {
        super(context, mySensorManager, deviceType);
        if (DEBUG) Log.i(TAG, "MyRemoteDevice()");

        mDeviceId = deviceId;

        mCalibrationFactor = mDevicesDatabaseManager.getCalibrationFactor(deviceId);
        ContextCompat.registerReceiver(context, mCalibrationFactorChangedReceiver, mCalibrationFactorChangedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }


    public double getCalibrationFactor() {
        return mCalibrationFactor;
    }

    abstract public Protocol getProtocol();


    public abstract void startSearching();

    protected void notifyStartSearching() {
        myLog("notifyStartSearching()");
        synchronized (mSearchingLock) {
            mSearching = true;
        }
        mContext.sendBroadcast(addSearchDetails(
                new Intent(BANALService.SEARCHING_STARTED_FOR_ONE_INTENT)
                .setPackage(mContext.getPackageName())));
    }

    protected void notifyStopSearching(boolean success) {
        myLog("notifyStopSearching(" + success + ")");
        if (success) {
            mEverConnectedInSession = true;
        }
        final boolean wasSearching;
        synchronized (mSearchingLock) {
            wasSearching = mSearching;
            mSearching = false;
        }
        if (!wasSearching) {
            return;
        }
        mContext.sendBroadcast(addSearchDetails(new Intent(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT))
                .putExtra(BANALService.SEARCHING_FINISHED_SUCCESS, success)
                .setPackage(mContext.getPackageName()));
    }

    /** Emits {@code SEARCHING_STOPPED_FOR_ONE_INTENT} when {@link #startSearching()} short-circuits without entering {@code mSearching}. */
    protected void notifySearchResult(boolean success) {
        if (success) mEverConnectedInSession = true;
        synchronized (mSearchingLock) { mSearching = false; }
        mContext.sendBroadcast(addSearchDetails(new Intent(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT))
                .putExtra(BANALService.SEARCHING_FINISHED_SUCCESS, success)
                .setPackage(mContext.getPackageName()));
    }

    public boolean isSearching() {
        return mSearching;
    }

    /**
     * Returns {@code true} if this sensor has connected at least once during the current session
     * and is therefore eligible for lost/MIA periodic re-search ({@code REQ-CON-052.2}).
     */
    public boolean hasConnectedInSession() {
        return mEverConnectedInSession;
    }

    protected void markConnectedInSession() {
        mEverConnectedInSession = true;
    }

    /**
     * Clears disconnected session-connected tracking and cancels background reconnect timers on
     * workout end while preserving actively connected devices ({@code REQ-CON-052.2}).
     */
    public void resetSessionConnectionState() {
        if (!isReceivingData()) {
            mEverConnectedInSession = false;
        }
    }

    /**
     * Returns {@code true} if this device should stay alive for decoupled background reconnection
     * when its sequential queue search tries expire ({@code REQ-CON-051.2}).
     */
    public boolean shouldKeepAliveOnSearchTimeout() {
        return false;
    }

    private Intent addSearchDetails(Intent intent) {
        intent.putExtra(BANALService.PROTOCOL, getProtocol().name());
        intent.putExtra(BANALService.DEVICE_TYPE, getDeviceType().name());
        intent.putExtra(BANALService.DEVICE_ID, getDeviceId());
        String name = getName();
        if (name != null) {
            intent.putExtra(BANALService.DEVICE_NAME, name);
        }
        return intent;
    }

    @Override
    public void shutDown() {
        if (DEBUG) Log.i(TAG, "shutDown()");
        mEverConnectedInSession = false;

        LifecycleUtils.safeUnregisterReceiver(mContext, mCalibrationFactorChangedReceiver, TAG);
        super.shutDown();
    }

    /**
     * Shuts down this device and invokes {@code onTeardownComplete} once any asynchronous hardware
     * teardown (such as Bluetooth GATT disconnect/close) has finished ({@code REQ-CON-050.1}).
     */
    public void shutDown(@Nullable Runnable onTeardownComplete) {
        shutDown();
        if (onTeardownComplete != null) {
            onTeardownComplete.run();
        }
    }

    abstract public boolean isReceivingData();


    protected void onNewCalibrationFactor() {
    }

    protected void onStartSearching() {
    }

    protected void onStopSearching() {
    }

    /** Notifies remote devices of workout tracking/pause mode transitions ({@code REQ-CON-030.4.6}). */
    public void onTrackingModeChanged(@NonNull TrackingMode mode, boolean isAutoPaused) {
    }


    @Override
    public String toString() {
        return mContext.getString(UIHelper.getNameId(getProtocol())) + " "
                + mContext.getString(UIHelper.getNameId(getDeviceType()));
    }

    protected void myLog(String logMessage) {
        if (DEBUG)
            Log.d(TAG, "(" + getClass().getName() + ", " + getDeviceType().name() + "): " + logMessage);
    }
}
