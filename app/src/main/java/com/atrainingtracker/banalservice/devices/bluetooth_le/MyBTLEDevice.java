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

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.MyRemoteDevice;
import com.atrainingtracker.banalservice.devices.SensorReconnectBackoffPolicy;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.TrackingMode;

import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

public abstract class MyBTLEDevice extends MyRemoteDevice {
    private static final boolean DEBUG = BANALService.getDebug(false);
    private final String TAG = "MyBTLEDevice";
    private static final int SEARCH_PERIOD = 10 * 1000;
    private static final int READ_BATTERY_PERCENTAGE_PERIOD = 5 * 60 * 1000;
    private static final long INITIAL_RECONNECT_DELAY_MS = 1000L;
    private static final long MAX_RECONNECT_DELAY_MS = 16000L;
    private static final long NEVER_CONNECTED_WORKOUT_RECONNECT_FLOOR_MS = 60_000L;
    static final long SCAN_QUOTA_WINDOW_MS = BleScanCoordinator.SCAN_QUOTA_WINDOW_MS;
    static final int MAX_SCANS_IN_WINDOW = BleScanCoordinator.MAX_SCANS_IN_WINDOW;
    protected String mAddress;
    private final Object mGattLock = new Object();
    protected volatile BluetoothGatt mBluetoothGatt;
    private BluetoothGatt mConfiguredGatt;
    private BluetoothGatt mRejectedMismatchGatt;
    private boolean mCurrentGattAutoConnect = false;
    protected final Queue<BluetoothGattCharacteristic> mReadCharacteristicQueue = new ConcurrentLinkedQueue<BluetoothGattCharacteristic>();
    protected volatile State mState = State.DISCONNECTED;
    Handler mHandler;
    protected volatile BluetoothGattCharacteristic mBatteryCharacteristic;
    protected volatile boolean mIsShutDown = false;
    private final BleGattTeardownCoordinator mTeardownCoordinator = new BleGattTeardownCoordinator();
    private final BleBatteryDiagnosticLatch mBatteryDiagnostics = new BleBatteryDiagnosticLatch();
    private volatile boolean mIsGattPaused = false;
    private volatile long mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
    private volatile boolean mIsScanning = false;
    private ScanCallback mScanCallback;
    private volatile BleScanCoordinator.SubscriptionToken mScanToken = null;
    private volatile int mPendingDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
    private volatile int mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
    private volatile boolean mHasConnectedInSession = false;
    private volatile boolean mIsBackgroundReconnecting = false;

    public interface GattOperation {
        boolean execute(BluetoothGatt gatt);
    }

    public static class WriteDescriptorOp implements GattOperation {
        private final BluetoothGattDescriptor descriptor;
        private final byte[] value;

        public WriteDescriptorOp(BluetoothGattDescriptor descriptor, byte[] value) {
            this.descriptor = descriptor;
            this.value = value;
        }
        public BluetoothGattDescriptor getDescriptor() { return descriptor; }
        public byte[] getValue() { return value; }

        @Override
        @android.annotation.SuppressLint("MissingPermission")
        public boolean execute(BluetoothGatt gatt) {
            if (descriptor == null || gatt == null) return false;
            descriptor.setValue(value);
            try {
                return gatt.writeDescriptor(descriptor);
            } catch (SecurityException e) {
                Log.w("MyBTLEDevice", "Missing BLUETOOTH_CONNECT permission writing descriptor", e);
                return false;
            }
        }
    }

    public static class ReadCharacteristicOp implements GattOperation {
        private final BluetoothGattCharacteristic characteristic;

        public ReadCharacteristicOp(BluetoothGattCharacteristic characteristic) { this.characteristic = characteristic; }
        public BluetoothGattCharacteristic getCharacteristic() { return characteristic; }

        @Override
        @android.annotation.SuppressLint("MissingPermission")
        public boolean execute(BluetoothGatt gatt) {
            if (characteristic == null || gatt == null) return false;
            try {
                return gatt.readCharacteristic(characteristic);
            } catch (SecurityException e) {
                Log.w("MyBTLEDevice", "Missing BLUETOOTH_CONNECT permission reading characteristic", e);
                return false;
            }
        }
    }

    public static class WriteCharacteristicOp implements GattOperation {
        private final BluetoothGattCharacteristic characteristic;
        private final byte[] value;

        public WriteCharacteristicOp(BluetoothGattCharacteristic characteristic, byte[] value) {
            this.characteristic = characteristic;
            this.value = value;
        }
        public BluetoothGattCharacteristic getCharacteristic() { return characteristic; }
        public byte[] getValue() { return value; }

        @Override
        @android.annotation.SuppressLint("MissingPermission")
        public boolean execute(BluetoothGatt gatt) {
            if (characteristic == null || gatt == null) return false;
            int properties = characteristic.getProperties();
            // Prefer acknowledged Write Request (WRITE_TYPE_DEFAULT) whenever PROPERTY_WRITE is supported (REQ-CON-031.2).
            if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            else if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            characteristic.setValue(value);
            try {
                return gatt.writeCharacteristic(characteristic);
            } catch (SecurityException e) {
                Log.w("MyBTLEDevice", "Missing BLUETOOTH_CONNECT permission writing characteristic", e);
                return false;
            }
        }
    }

    public static class RequestMtuOp implements GattOperation {
        private final int mtu;

        public RequestMtuOp(int mtu) { this.mtu = mtu; }
        public int getMtu() { return mtu; }

        @Override
        @android.annotation.SuppressLint("MissingPermission")
        public boolean execute(BluetoothGatt gatt) {
            if (gatt == null) return false;
            try {
                return gatt.requestMtu(mtu);
            } catch (SecurityException e) {
                Log.w("MyBTLEDevice", "Missing BLUETOOTH_CONNECT permission requesting MTU", e);
                return false;
            }
        }
    }

    protected final Queue<GattOperation> mGattQueue = new ConcurrentLinkedQueue<>();
    private volatile boolean mGattOperationPending = false;
    private static final long GATT_OP_TIMEOUT_MS = 2500L;

    private final Runnable mGattTimeoutRunnable = () -> {
        if (mIsShutDown) return;
        Log.w(TAG, "GATT operation timed out after " + GATT_OP_TIMEOUT_MS + " ms; forcing queue advance");
        onGattOperationCompleted();
    };
    private final Runnable mServiceDiscoveryTimeoutRunnable = () -> {
        final BluetoothGatt timedOutGatt;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mState != State.CONNECTED_TO_GATT || mBluetoothGatt == null) return;
            timedOutGatt = mBluetoothGatt;
        }
        rejectMismatchedOrFailedDiscovery(timedOutGatt, "service discovery timed out");
    };

    /** Returns {@code true} iff {@code address} is a BLE Random Static Address ({@code (firstOctet & 0xC0) == 0xC0}). */
    public static boolean isRandomStaticAddress(String address) {
        if (address == null || address.trim().isEmpty()) return false;
        String[] parts = address.trim().split(":");
        if (parts.length != 6) return false;
        try { return (Integer.parseInt(parts[0], 16) & 0xC0) == 0xC0; }
        catch (NumberFormatException e) { return false; }
    }

    @SuppressLint("NewApi")
    protected BluetoothDevice getBluetoothDevice(BluetoothAdapter btAdapter) {
        if (btAdapter == null || mAddress == null) {
            mPendingDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
            return null;
        }
        if (getBuildVersionSdkInt() >= Build.VERSION_CODES.TIRAMISU) {
            int addressType = BleAddressTypeStore.resolveAddressTypeForConnect(mContext, mAddress);
            mPendingDirectConnectAddressType = addressType;
            return btAdapter.getRemoteLeDevice(mAddress, addressType);
        } else {
            mPendingDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
            return btAdapter.getRemoteDevice(mAddress);
        }
    }

    protected int getBuildVersionSdkInt() { return Build.VERSION.SDK_INT; }

    private boolean hasBluetoothConnectPermission() { return BANALService.hasBluetoothConnectPermission(mContext, getBuildVersionSdkInt()); }

    @SuppressLint("MissingPermission")
    protected void triggerGattConnect(final BluetoothDevice dev, final boolean autoConnect) {
        if (mIsShutDown || mIsGattPaused) return;
        final int pendingAddrType = mPendingDirectConnectAddressType;
        mHandler.post(() -> {
            if (mIsShutDown || mIsGattPaused || dev == null || !hasBluetoothConnectPermission()) return;
            final boolean shouldConnect;
            synchronized (mGattLock) {
                shouldConnect = !mIsShutDown && !mIsGattPaused && mBluetoothGatt == null
                        && (mState == State.SEARCHING || (mIsBackgroundReconnecting && mState == State.DISCONNECTED));
            }
            if (!shouldConnect) return;
            if (DEBUG) Log.i(TAG, "Connecting GATT (autoConnect=" + autoConnect + ")");
            final BluetoothGatt newGatt = dev.connectGatt(mContext, autoConnect, mGattCallback, BluetoothDevice.TRANSPORT_LE);
            if (newGatt == null) return;
            final boolean closeStale;
            synchronized (mGattLock) {
                if (!mIsShutDown && !mIsGattPaused && mBluetoothGatt == null
                        && (mState == State.SEARCHING || (mIsBackgroundReconnecting && mState == State.DISCONNECTED))) {
                    mBluetoothGatt = newGatt;
                    mRejectedMismatchGatt = null;
                    mTeardownCoordinator.clearSupersededGatt(newGatt);
                    mCurrentGattAutoConnect = autoConnect;
                    mLastDirectConnectAddressType = pendingAddrType;
                    closeStale = false;
                } else {
                    closeStale = true;
                }
            }
            if (closeStale) closeGattSafely(newGatt, "superseded direct connectGatt");
        });
    }

    /** Initiates shared scan assistance via {@link BleScanCoordinator} ({@code REQ-CON-023.2}, {@code REQ-CON-070.1}). */
    private boolean startScanAssistance(BluetoothAdapter adapter) {
        if (mIsScanning || mIsShutDown || adapter == null || !adapter.isEnabled()) return false;
        BleScanCoordinator.TargetSpec target = new BleScanCoordinator.TargetSpec(mAddress, null, false);
        BleScanCoordinator.ScanSubscriber subscriber = new BleScanCoordinator.ScanSubscriber() {
            @Override public boolean getStopUnderlyingScanOnMatch() { return false; }
            @Override public boolean matches(@NonNull ScanResult result, @Nullable String normalizedMac, @Nullable String advertisedName) {
                if (mAddress == null) return false;
                if (normalizedMac != null) return mAddress.equalsIgnoreCase(normalizedMac);
                BluetoothDevice d = result.getDevice();
                return d != null && mAddress.equalsIgnoreCase(d.getAddress());
            }
            @Override public void onTargetMatched(@NonNull ScanResult result, @Nullable String normalizedMac, @Nullable String advertisedName) { handleScanAssistMatched(result); }
            @Override public void onScanFailed(int errorCode) { handleScanAssistFailed(errorCode); }
        };
        BleScanCoordinator.SubscriptionHandle handle = BleScanCoordinator.subscribe(mContext, adapter, target, subscriber, getBuildVersionSdkInt());
        BleScanCoordinator.SubscribeStatus status = handle.getStatus();
        if (status == BleScanCoordinator.SubscribeStatus.STARTED_SHARED || status == BleScanCoordinator.SubscribeStatus.STARTED_NEW) {
            mScanToken = handle.getToken();
            mScanCallback = handle.getCallbackForTesting();
            mIsScanning = true;
            if (DEBUG) Log.i(TAG, "Scan assist subscribed (" + status + ") for " + mAddress);
            return false;
        }
        mScanToken = null;
        mIsScanning = false;
        return status == BleScanCoordinator.SubscribeStatus.CACHE_HIT;
    }

    @SuppressLint("MissingPermission")
    private void handleScanAssistMatched(final ScanResult result) {
        stopScanAssistance();
        if (result == null || result.getDevice() == null || mIsShutDown || mIsGattPaused) return;
        final BluetoothDevice dev = result.getDevice();
        if (DEBUG) Log.i(TAG, "Scan assist discovered target device: " + mAddress);
        BleAddressTypeStore.recordFromBluetoothDevice(mContext, dev, getBuildVersionSdkInt());
        final Runnable connectTask = () -> {
            if (mIsShutDown || mIsGattPaused) return;
            final BluetoothGatt gattToClose;
            final boolean shouldConnect;
            final boolean needUnregister;
            synchronized (mGattLock) {
                shouldConnect = !mIsShutDown && !mIsGattPaused && hasBluetoothConnectPermission()
                        && (mState == State.SEARCHING || (mIsBackgroundReconnecting && mState == State.DISCONNECTED));
                if (shouldConnect) {
                    gattToClose = mBluetoothGatt;
                    needUnregister = sensorsRegistered();
                    clearGattTrackingLocked();
                    mTeardownCoordinator.markSupersededGatt(gattToClose);
                    mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                } else {
                    gattToClose = null;
                    needUnregister = false;
                }
            }
            if (shouldConnect && (gattToClose != null || needUnregister)) {
                finishGattTeardownOutsideLock(gattToClose, needUnregister, true, "superseded scan-assist GATT");
            }
            if (!shouldConnect) return;
            if (DEBUG) Log.i(TAG, "Connecting GATT using scan-resolved device handle");
            final BluetoothGatt newGatt = dev.connectGatt(mContext, false, mGattCallback, BluetoothDevice.TRANSPORT_LE);
            if (newGatt == null) return;
            final boolean closeNewGatt;
            synchronized (mGattLock) {
                if (!mIsShutDown && !mIsGattPaused && mBluetoothGatt == null
                        && (mState == State.SEARCHING || (mIsBackgroundReconnecting && mState == State.DISCONNECTED))) {
                    mBluetoothGatt = newGatt;
                    mRejectedMismatchGatt = null;
                    mTeardownCoordinator.clearSupersededGatt(newGatt);
                    mCurrentGattAutoConnect = false;
                    closeNewGatt = false;
                } else {
                    closeNewGatt = true;
                }
            }
            if (closeNewGatt) closeGattSafely(newGatt, "superseded scan-assist GATT");
        };
        if (mHandler == null || !mHandler.post(connectTask)) connectTask.run();
    }

    private void handleScanAssistFailed(int errorCode) {
        Log.w(TAG, "Scan assist failed with code: " + errorCode + "; falling back to direct connect");
        mIsScanning = false;
        mScanToken = null;
        if (mIsShutDown || mIsGattPaused) return;
        BluetoothManager btManager = (BluetoothManager) mContext.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter btAdapter = (btManager != null) ? btManager.getAdapter() : null;
        triggerGattConnect(getBluetoothDevice(btAdapter), isMidSessionOrWorkoutActive());
    }

    protected void stopScanAssistance() {
        final BleScanCoordinator.SubscriptionToken token = mScanToken;
        mScanToken = null;
        mIsScanning = false;
        if (token != null) BleScanCoordinator.unsubscribe(token);
    }

    /** Obtains an immutable snapshot {@link BluetoothGattCharacteristic} with cloned payload ({@code REQ-CON-020.1}). */
    protected BluetoothGattCharacteristic obtainSnapshotCharacteristic(BluetoothGattCharacteristic source, byte[] payload) {
        if (mIsShutDown) return null;
        BluetoothGattCharacteristic snapshot = new BluetoothGattCharacteristic(source.getUuid(), source.getProperties(), source.getPermissions());
        snapshot.setValue(payload != null ? payload.clone() : null);
        return snapshot;
    }

    private final Runnable mReconnectRunnable = this::attemptBackgroundReconnect;
    private final Runnable mSearchTimeoutRunnable = () -> {
        if (DEBUG) Log.i(TAG, "search time out");
        stopScanAssistance();
        final boolean recordDirectFailure;
        final int failedDirectType;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) return;
            recordDirectFailure = !mHasConnectedInSession && mBluetoothGatt != null
                    && mLastDirectConnectAddressType != BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
            failedDirectType = mLastDirectConnectAddressType;
            if (recordDirectFailure) mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
        }
        if (recordDirectFailure) BleAddressTypeStore.recordDirectConnectFailure(mAddress, failedDirectType);
        if (DEBUG) Log.i(TAG, "device is not receiving data, so this search failed");
        if (mHasConnectedInSession) {
            Log.i(TAG, "Search timed out for session-connected device: persisting reconnect");
            long delay;
            synchronized (mGattLock) {
                if (mIsShutDown || mIsGattPaused || mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) return;
                if (mState == State.SEARCHING) mState = State.DISCONNECTED;
                mIsBackgroundReconnecting = true;
                delay = SensorReconnectBackoffPolicy.effectiveDelayMs(mCurrentReconnectDelayMs, mContext);
                mCurrentReconnectDelayMs = SensorReconnectBackoffPolicy.nextDelayMs(delay, mContext);
            }
            Log.i(TAG, "Scheduling next reconnect attempt in " + delay + " ms (next backoff: " + mCurrentReconnectDelayMs + " ms)");
            mHandler.removeCallbacks(mReconnectRunnable);
            mHandler.postDelayed(mReconnectRunnable, delay);
            synchronized (mGattLock) {
                if (mBluetoothGatt == null && !mIsShutDown && !mIsGattPaused && mState == State.DISCONNECTED) {
                    BluetoothManager btManager = (BluetoothManager) mContext.getSystemService(Context.BLUETOOTH_SERVICE);
                    BluetoothAdapter btAdapter = (btManager != null) ? btManager.getAdapter() : null;
                    triggerGattConnect(getBluetoothDevice(btAdapter), true);
                }
            }
            if (isSearching()) notifyStopSearching(false);
        } else if (isMidSessionOrWorkoutActive()) {
            Log.i(TAG, "Search timed out for never-connected active-workout device: converging to passive autoConnect");
            boolean needOpenPassiveGatt = false;
            boolean needReplaceNonAutoConnectGatt = false;
            synchronized (mGattLock) {
                if (mIsShutDown || mIsGattPaused || mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) return;
                if (mState == State.SEARCHING) mState = State.DISCONNECTED;
                mIsBackgroundReconnecting = true;
                if (mBluetoothGatt == null) needOpenPassiveGatt = true;
                else if (!mCurrentGattAutoConnect) needReplaceNonAutoConnectGatt = true;
            }
            mHandler.removeCallbacks(mReconnectRunnable);
            if (needReplaceNonAutoConnectGatt) {
                disconnectFromGattInternal(() -> {
                    final BluetoothDevice dev;
                    synchronized (mGattLock) {
                        if (mIsShutDown || mIsGattPaused || mState != State.DISCONNECTED
                                || mBluetoothGatt != null || !isMidSessionOrWorkoutActive()) return;
                        mIsBackgroundReconnecting = true;
                        BluetoothManager btManager = (BluetoothManager) mContext.getSystemService(Context.BLUETOOTH_SERVICE);
                        BluetoothAdapter btAdapter = (btManager != null) ? btManager.getAdapter() : null;
                        dev = getBluetoothDevice(btAdapter);
                    }
                    if (dev != null) triggerGattConnect(dev, true);
                }, true, false);
            } else if (needOpenPassiveGatt) {
                final BluetoothDevice dev;
                synchronized (mGattLock) {
                    if (!mIsShutDown && !mIsGattPaused && mState == State.DISCONNECTED && mBluetoothGatt == null) {
                        BluetoothManager btManager = (BluetoothManager) mContext.getSystemService(Context.BLUETOOTH_SERVICE);
                        BluetoothAdapter btAdapter = (btManager != null) ? btManager.getAdapter() : null;
                        dev = getBluetoothDevice(btAdapter);
                    } else dev = null;
                }
                if (dev != null) triggerGattConnect(dev, true);
            }
            if (isSearching()) notifyStopSearching(false);
        } else {
            synchronized (mGattLock) {
                if (mIsShutDown || mIsGattPaused || mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) return;
            }
            disconnectFromGattInternal(null, false, true);
            if (isSearching()) notifyStopSearching(false);
        }
    };

    private final Runnable mBatteryReadRunnable = () -> {
        if (mIsShutDown) return;
        final BluetoothGattCharacteristic batteryChar = mBatteryCharacteristic;
        if (batteryChar != null) enqueueReadCharacteristic(batteryChar);
    };
    private final BluetoothGattCallback mGattCallback = new BluetoothGattCallback() {
        @Override @android.annotation.SuppressLint("MissingPermission")
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (DEBUG)
                Log.i(TAG, "onConnectionStateChange: status=" + status + ", newState=" + newState);

            if (mIsShutDown) {
                closeGattSafely(gatt, "late callback after shutdown");
                return;
            }

            final boolean isPaused;
            final BluetoothGatt currentGatt;
            final boolean ignoreStaleGatt;
            synchronized (mGattLock) {
                isPaused = mIsGattPaused;
                currentGatt = mBluetoothGatt;
                boolean isRejectedMismatch = (gatt != null && gatt == mRejectedMismatchGatt);
                if (isRejectedMismatch && newState == BluetoothProfile.STATE_DISCONNECTED) {
                    mRejectedMismatchGatt = null;
                }
                boolean isSuperseded = (!isRejectedMismatch && gatt != null && gatt != currentGatt
                        && mTeardownCoordinator.consumeSupersededGatt(gatt, newState == BluetoothProfile.STATE_DISCONNECTED));
                ignoreStaleGatt = isRejectedMismatch || isSuperseded;
            }
            if (ignoreStaleGatt) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    closeGattSafely(gatt, "late STATE_CONNECTED for rejected/superseded GATT");
                }
                return;
            }
            if (isPaused) {
                if (gatt != currentGatt) {
                    closeGattSafely(gatt, "stale callback while paused");
                }
                return;
            }
            if (currentGatt != null && gatt != currentGatt) {
                if (DEBUG) Log.d(TAG, "Ignoring onConnectionStateChange from stale or superseded BluetoothGatt instance");
                return;
            }

            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                if (currentGatt == null || gatt != currentGatt) {
                    if (DEBUG) Log.d(TAG, "Ignoring STATE_CONNECTED from null/stale BluetoothGatt instance");
                    closeGattSafely(gatt, "stale/null-GATT STATE_CONNECTED");
                    return;
                }
                if (DEBUG) Log.i(TAG, "Connected to GATT server");
                stopScanAssistance();

                final boolean accepted;
                final boolean closeStale;
                final int confirmedDirectType;
                synchronized (mGattLock) {
                    if (mIsShutDown || mIsGattPaused || mBluetoothGatt == null || gatt != mBluetoothGatt) {
                        accepted = false;
                        closeStale = (gatt != null && gatt != mBluetoothGatt);
                        confirmedDirectType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                    } else {
                        accepted = true;
                        closeStale = false;
                        confirmedDirectType = mLastDirectConnectAddressType;
                        mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                        mState = State.CONNECTED_TO_GATT;
                        mConfiguredGatt = null;
                        mRejectedMismatchGatt = null;
                        mGattQueue.clear();
                        mGattOperationPending = false;
                        mBatteryCharacteristic = null;
                        mBatteryDiagnostics.reset();
                        mReadCharacteristicQueue.clear();
                        mIsBackgroundReconnecting = false;
                        if (mHandler != null) {
                            mHandler.removeCallbacks(mReconnectRunnable);
                            mHandler.removeCallbacks(mSearchTimeoutRunnable);
                            mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                            mHandler.removeCallbacks(mGattTimeoutRunnable);
                            mHandler.removeCallbacks(mBatteryReadRunnable);
                        }
                    }
                }
                if (!accepted) {
                    if (closeStale) {
                        closeGattSafely(gatt, "stale STATE_CONNECTED TOCTOU");
                    }
                    return;
                }
                BleAddressTypeStore.recordFromBluetoothDevice(mContext, gatt != null ? gatt.getDevice() : null, getBuildVersionSdkInt());
                if (confirmedDirectType != BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN) {
                    BleAddressTypeStore.recordConfirmedAddressType(mContext, mAddress, confirmedDirectType);
                }
                final Runnable discoverTask = () -> {
                    if (!hasBluetoothConnectPermission()) {
                        rejectMismatchedOrFailedDiscovery(gatt, "missing BLUETOOTH_CONNECT for discoverServices");
                        return;
                    }
                    final BluetoothGatt activeGatt;
                    synchronized (mGattLock) {
                        if (mIsShutDown || mIsGattPaused || mState != State.CONNECTED_TO_GATT
                                || mBluetoothGatt == null || mBluetoothGatt != gatt) return;
                        activeGatt = mBluetoothGatt;
                    }
                    boolean started = false;
                    try {
                        started = activeGatt.discoverServices();
                    } catch (SecurityException | IllegalStateException e) {
                        Log.w(TAG, "discoverServices threw", e);
                    }
                    if (!started) {
                        rejectMismatchedOrFailedDiscovery(activeGatt, "discoverServices returned false");
                        return;
                    }
                    synchronized (mGattLock) {
                        if (!mIsShutDown && !mIsGattPaused && mBluetoothGatt == activeGatt
                                && mState == State.CONNECTED_TO_GATT && mHandler != null) {
                            mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                            mHandler.postDelayed(mServiceDiscoveryTimeoutRunnable, TrainingApplication.getBtleSearchPeriodMs());
                        }
                    }
                };
                if (mHandler == null || !mHandler.post(discoverTask)) {
                    rejectMismatchedOrFailedDiscovery(gatt, "failed to post discoverServices");
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || (newState == BluetoothProfile.STATE_CONNECTED && status != BluetoothGatt.GATT_SUCCESS)) {
                Log.i(TAG, "Disconnected from GATT server (status=" + status + ").");
                final boolean abortDisconnect;
                final boolean recordDirectFailure;
                final int failedDirectType;
                synchronized (mGattLock) {
                    if (mIsGattPaused || (mBluetoothGatt != null && gatt != mBluetoothGatt)) {
                        abortDisconnect = true;
                        recordDirectFailure = false;
                        failedDirectType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                    } else {
                        abortDisconnect = false;
                        recordDirectFailure = !mHasConnectedInSession && mBluetoothGatt != null
                                && mLastDirectConnectAddressType != BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                        failedDirectType = mLastDirectConnectAddressType;
                        mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
                        mState = State.DISCONNECTED;
                    }
                }
                if (abortDisconnect) {
                    return;
                }
                if (recordDirectFailure) {
                    BleAddressTypeStore.recordDirectConnectFailure(mAddress, failedDirectType);
                }
                unregisterSensors();

                disconnectFromGattInternal(null, false, true);

                boolean stopInitialSearch = false;
                synchronized (mGattLock) {
                    if (!mIsShutDown && !mIsGattPaused) {
                        stopInitialSearch = isSearching();
                        if (mHasConnectedInSession || isMidSessionOrWorkoutActive()) {
                            long delay = SensorReconnectBackoffPolicy.effectiveDelayMs(mCurrentReconnectDelayMs, mContext);
                            if (!mHasConnectedInSession && isMidSessionOrWorkoutActive()) {
                                delay = Math.max(delay, NEVER_CONNECTED_WORKOUT_RECONNECT_FLOOR_MS);
                            }
                            mCurrentReconnectDelayMs = SensorReconnectBackoffPolicy.nextDelayMs(delay, mContext);
                            Log.i(TAG, "Scheduling reconnect in " + delay + " ms (next backoff: " + mCurrentReconnectDelayMs + " ms)");
                            mHandler.removeCallbacks(mReconnectRunnable);
                            mHandler.postDelayed(mReconnectRunnable, delay);
                        }
                    }
                }
                if (stopInitialSearch) notifyStopSearching(false);
            } else {
                Log.d(TAG, "unhandled state: " + newState);
            }
        }

        @Override
        @android.annotation.SuppressLint("MissingPermission")
        public void onServicesDiscovered(final BluetoothGatt gatt, final int status) {
            Log.i(TAG, "onServiceDiscovered (status=" + status + ")");
            mHandler.post(() -> {
                synchronized (mGattLock) {
                    if (mIsShutDown || mIsGattPaused || mBluetoothGatt == null || gatt != mBluetoothGatt) return;
                    if (mHandler != null) mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                }
                if (status != BluetoothGatt.GATT_SUCCESS || !hasRequiredTargetService(gatt)) {
                    rejectMismatchedOrFailedDiscovery(gatt, status != BluetoothGatt.GATT_SUCCESS
                            ? ("onServicesDiscovered status=" + status)
                            : BleGattServiceValidator.describeMissingTarget(getDeviceType(), gatt));
                    return;
                }
                BluetoothGattService btGattService = gatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY);
                if (btGattService != null) {
                    BluetoothGattCharacteristic btGattChar = btGattService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL);
                    if (btGattChar != null) {
                        mBatteryCharacteristic = btGattChar;
                        enqueueReadCharacteristic(btGattChar);
                        try {
                            gatt.setCharacteristicNotification(btGattChar, true);
                        } catch (SecurityException e) {
                            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling battery notification", e);
                        }
                    }
                }
                readNextCharacteristic(gatt);
            });
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU) @Override
        public void onCharacteristicRead(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value, int status) {
            handleCharacteristicRead(gatt, characteristic, value, status);
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            handleCharacteristicRead(gatt, characteristic, characteristic != null ? characteristic.getValue() : null, status);
        }

        private void handleCharacteristicRead(BluetoothGatt gatt, @Nullable BluetoothGattCharacteristic characteristic, @Nullable byte[] value, int status) {
            if (!isActiveGattCallback(gatt)) return;
            if (status == BluetoothGatt.GATT_SUCCESS && characteristic != null && value != null) {
                BluetoothGattCharacteristic snapshot = obtainSnapshotCharacteristic(characteristic, value.clone());
                if (snapshot != null) {
                    BleDisReconnectBackfillHelper.onDisCharacteristicRead(MyBTLEDevice.this, gatt, snapshot);
                    characteristicUpdate(gatt, snapshot);
                }
            } else {
                UUID uuid = characteristic != null ? characteristic.getUuid() : null;
                mBatteryDiagnostics.onReadRejected(TAG, mAddress, uuid, status, value == null);
                if (characteristic != null && (BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL.equals(uuid) || characteristic == mBatteryCharacteristic)) {
                    scheduleNextBatteryRead(gatt, characteristic);
                }
            }
            onGattOperationCompleted();
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU) @Override
        public void onCharacteristicChanged(@NonNull BluetoothGatt gatt, @NonNull BluetoothGattCharacteristic characteristic, @NonNull byte[] value) {
            handleCharacteristicChanged(gatt, characteristic, value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            handleCharacteristicChanged(gatt, characteristic, characteristic != null ? characteristic.getValue() : null);
        }

        /** Clones incoming payload bytes into an immutable snapshot to prevent buffer races ({@code REQ-CON-020.1}). */
        private void handleCharacteristicChanged(final BluetoothGatt gatt, final BluetoothGattCharacteristic characteristic, final byte[] value) {
            if (mIsShutDown || characteristic == null) return;
            if (DEBUG) Log.i(TAG, "handleCharacteristicChanged: " + characteristic.getUuid());
            byte[] rawBytes = value != null ? value : characteristic.getValue();
            if (rawBytes == null) {
                mBatteryDiagnostics.onNotifyNullPayload(TAG, mAddress, characteristic.getUuid());
                return;
            }
            BluetoothGattCharacteristic snapshot = obtainSnapshotCharacteristic(characteristic, rawBytes.clone());
            if (snapshot != null) characteristicUpdate(gatt, snapshot);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            if (!isActiveGattCallback(gatt)) return;
            if (DEBUG) Log.i(TAG, "onDescriptorWrite: " + (descriptor != null ? descriptor.getUuid() : "null") + " status: " + status);
            onDescriptorWriteCompleted(gatt, descriptor, status);
            onGattOperationCompleted();
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (!isActiveGattCallback(gatt)) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "onCharacteristicWrite failed: " + (characteristic != null ? characteristic.getUuid() : "null") + " status=" + status);
            } else if (DEBUG) {
                Log.i(TAG, "onCharacteristicWrite: " + (characteristic != null ? characteristic.getUuid() : "null") + " status: " + status);
            }
            onCharacteristicWriteCompleted(gatt, characteristic, status);
            onGattOperationCompleted();
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            if (!isActiveGattCallback(gatt)) return;
            if (DEBUG) Log.i(TAG, "onMtuChanged: mtu=" + mtu + " status=" + status);
            onMtuConfigurationCompleted(gatt, mtu, status);
            onGattOperationCompleted();
        }
    };

    /** Constructs a BLE device wrapper bound to the application main-looper handler. */
    public MyBTLEDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType, long deviceId, String address) {
        super(context, mySensorManager, deviceType, deviceId);
        mAddress = address;
        mHandler = new Handler(mContext.getMainLooper());
    }

    @Override
    public Protocol getProtocol() { return Protocol.BLUETOOTH_LE; }

    private void scheduleNextBatteryRead(@Nullable BluetoothGatt gatt, @Nullable BluetoothGattCharacteristic characteristic) {
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mBluetoothGatt == null || gatt != mBluetoothGatt) return;
            if (mBatteryCharacteristic == null && characteristic != null) mBatteryCharacteristic = characteristic;
            if (mHandler != null) {
                mHandler.removeCallbacks(mBatteryReadRunnable);
                mHandler.postDelayed(mBatteryReadRunnable, READ_BATTERY_PERCENTAGE_PERIOD);
            }
        }
    }

    private boolean isActiveGattCallback(@Nullable BluetoothGatt gatt) {
        synchronized (mGattLock) { return !mIsShutDown && !mIsGattPaused && mBluetoothGatt != null && gatt == mBluetoothGatt; }
    }

    private void clearGattTrackingLocked() {
        mGattQueue.clear();
        mGattOperationPending = false;
        mBluetoothGatt = null;
        mConfiguredGatt = null;
        mCurrentGattAutoConnect = false;
        mBatteryCharacteristic = null;
        mBatteryDiagnostics.reset();
    }

    /** Subclass hook invoked strictly outside {@code mGattLock} after GATT/sensor teardown ({@code REQ-CON-071.4}). */
    protected void onGattTeardownCleanup() {}

    private void finishGattTeardownOutsideLock(@Nullable final BluetoothGatt gatt, boolean unregister, boolean closeSync, String reason) {
        if (mHandler != null) {
            mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
            mHandler.removeCallbacks(mBatteryReadRunnable);
            mHandler.removeCallbacks(mGattTimeoutRunnable);
        }
        mReadCharacteristicQueue.clear();
        if (unregister) unregisterSensors();
        if (unregister || gatt != null) onGattTeardownCleanup();
        if (gatt != null) {
            if (closeSync || isOnHandlerLooper()) {
                closeGattSafely(gatt, reason);
            } else {
                mTeardownCoordinator.trackPendingClose(gatt);
                final Runnable closeTask = () -> {
                    if (mTeardownCoordinator.claimPendingClose(gatt)) closeGattSafely(gatt, reason);
                };
                if (mHandler == null || !mHandler.post(closeTask)) closeTask.run();
            }
        }
    }

    public void pauseGattOperations() {
        final BluetoothGatt gattToClose;
        final boolean shouldUnregisterSensors;
        synchronized (mGattLock) {
            mIsGattPaused = true;
            shouldUnregisterSensors = (mBluetoothGatt != null || mState != State.DISCONNECTED || sensorsRegistered());
            mState = State.DISCONNECTED;
            mRejectedMismatchGatt = null;
            gattToClose = mBluetoothGatt;
            clearGattTrackingLocked();
        }
        stopScanAssistance();
        if (mHandler != null) {
            mHandler.removeCallbacks(mSearchTimeoutRunnable);
            mHandler.removeCallbacks(mReconnectRunnable);
        }
        finishGattTeardownOutsideLock(gattToClose, shouldUnregisterSensors, true, "pauseGattOperations");
    }

    private void closeGattSafely(@Nullable BluetoothGatt gatt, String reason) { BleGattTeardownCoordinator.closeGattSafely(gatt, hasBluetoothConnectPermission(), reason); }

    public void resumeGattOperations() {
        boolean startBackgroundReconnect;
        synchronized (mGattLock) {
            mIsGattPaused = false;
            if (mState != State.DISCONNECTED || mIsShutDown) {
                return;
            }
            startBackgroundReconnect = mIsBackgroundReconnecting;
        }
        if (startBackgroundReconnect) {
            attemptBackgroundReconnect();
        } else {
            startSearching();
        }
    }

    public boolean isGattPaused() { return mIsGattPaused; }
    public String getAddress() { return mAddress; }

    @Override
    public void startSearching() {
        final BluetoothGatt staleGatt;
        final boolean needUnregister;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused) {
                Log.w(TAG, "Ignoring startSearching() because device is shut down or GATT is paused");
                return;
            }
            if (DEBUG) Log.i(TAG, "startSearching()");
            if (mHasConnectedInSession) {
                mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
            }
            if (mBluetoothGatt != null || mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) {
                staleGatt = mBluetoothGatt;
                needUnregister = sensorsRegistered();
                clearGattTrackingLocked();
                mTeardownCoordinator.markSupersededGatt(staleGatt);
            } else {
                staleGatt = null;
                needUnregister = false;
            }
            notifyStartSearching();

            mIsBackgroundReconnecting = false;
            mState = State.SEARCHING;

            mHandler.removeCallbacks(mSearchTimeoutRunnable);
            mHandler.removeCallbacks(mReconnectRunnable);
            mHandler.postDelayed(mSearchTimeoutRunnable, TrainingApplication.getBtleSearchPeriodMs());
        }

        if (staleGatt != null || needUnregister) {
            finishGattTeardownOutsideLock(staleGatt, needUnregister, true, "startSearching stale GATT");
        }
        initiateScanAndConnect(true);
    }

    /**
     * Executes a decoupled background reconnect cycle without re-entering {@link State#SEARCHING}
     * or {@code MyRemoteDevice.mSearching} so {@link com.atrainingtracker.banalservice.devices.DeviceManager}
     * queue scans never deadlock ({@code REQ-CON-051.2}, {@code REQ-SET-123.2}).
     *
     * <p>For never-connected paired devices during active workouts ({@code !mHasConnectedInSession &&
     * isMidSessionOrWorkoutActive()}), skips active scan-assist and {@link #mSearchTimeoutRunnable}
     * to converge passively on OS-managed {@code autoConnect = true} without consuming Android's
     * 30-second BLE scan quota.</p>
     */
    protected void attemptBackgroundReconnect() {
        final boolean allowScanAssist;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused) {
                return;
            }
            if (mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) {
                return;
            }
            mIsBackgroundReconnecting = true;
            allowScanAssist = mHasConnectedInSession;
            mHandler.removeCallbacks(mSearchTimeoutRunnable);
            mHandler.removeCallbacks(mReconnectRunnable);
            if (allowScanAssist || !isMidSessionOrWorkoutActive()) {
                mHandler.postDelayed(mSearchTimeoutRunnable, TrainingApplication.getBtleSearchPeriodMs());
            }
        }

        initiateScanAndConnect(allowScanAssist);
    }

    private void initiateScanAndConnect(boolean allowScanAssist) {
        final BluetoothManager btManager = (BluetoothManager) mContext.getSystemService(Context.BLUETOOTH_SERVICE);
        final BluetoothAdapter btAdapter = (btManager != null) ? btManager.getAdapter() : null;

        if (btAdapter == null) {
            Log.w(TAG, "BluetoothAdapter is null, cannot startSearching()");
            if (isSearching()) {
                notifyStopSearching(false);
            }
            return;
        }

        final BluetoothDevice device = getBluetoothDevice(btAdapter);

        boolean matchedFromCache = allowScanAssist && startScanAssistance(btAdapter);

        boolean autoConnect = isMidSessionOrWorkoutActive();
        if (!matchedFromCache && (!mIsScanning || autoConnect)) {
            triggerGattConnect(device, autoConnect);
        }
    }

    protected void disconnectFromGatt() { disconnectFromGatt(null); }

    /**
     * Clears pending GATT queues, disconnects/closes any active {@link BluetoothGatt} on
     * {@code mHandler}, and invokes {@code onGattClosed} strictly after close completes ({@code REQ-CON-050.1}).
     */
    protected void disconnectFromGatt(@Nullable final Runnable onGattClosed) {
        disconnectFromGattInternal(onGattClosed, false, false);
    }

    private void disconnectFromGattInternal(@Nullable final Runnable onGattClosed, final boolean onlyIfNotAutoConnectDisconnected, final boolean skipIfPaused) {
        if (DEBUG) Log.i(TAG, "disconnectFromGatt()");

        final BluetoothGatt gattToClose;
        synchronized (mGattLock) {
            if (skipIfPaused && mIsGattPaused) return;
            if (onlyIfNotAutoConnectDisconnected && (mIsShutDown || mState != State.DISCONNECTED || mBluetoothGatt == null || mCurrentGattAutoConnect)) {
                return;
            }
            mState = State.DISCONNECTED;
            if (!onlyIfNotAutoConnectDisconnected) {
                mIsBackgroundReconnecting = false;
            }
            gattToClose = mBluetoothGatt;
            clearGattTrackingLocked();
        }

        stopScanAssistance();
        if (mHandler != null) {
            mHandler.removeCallbacks(mSearchTimeoutRunnable);
            mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
            mHandler.removeCallbacks(mBatteryReadRunnable);
            mHandler.removeCallbacks(mGattTimeoutRunnable);
        }
        mReadCharacteristicQueue.clear();

        if (gattToClose != null) {
            if (onGattClosed == null && isOnHandlerLooper()) { closeGattSafely(gattToClose, "disconnectFromGatt"); }
            else {
                mTeardownCoordinator.trackPendingClose(gattToClose);
                final Runnable closeRunnable = () -> {
                    try { if (mTeardownCoordinator.claimPendingClose(gattToClose)) closeGattSafely(gattToClose, "disconnectFromGatt"); }
                    finally { BleGattTeardownCoordinator.runCallbackSafely(onGattClosed); }
                };
                if (mHandler == null || !mHandler.post(closeRunnable)) closeRunnable.run();
            }
        } else if (onGattClosed != null) {
            final Runnable cbTask = () -> BleGattTeardownCoordinator.runCallbackSafely(onGattClosed);
            if (mHandler == null || !mHandler.post(cbTask)) cbTask.run();
        }
    }

    private boolean isOnHandlerLooper() {
        if (mHandler == null) return false;
        try {
            Looper handlerLooper = mHandler.getLooper();
            return handlerLooper != null && handlerLooper == Looper.myLooper();
        } catch (RuntimeException e) { return false; }
    }

    /**
     * Tears down a silent GATT connection and schedules a clean reconnect attempt when not shut
     * down or GATT-paused ({@code ATT-9155}, {@code REQ-CON-054.3}).
     */
    protected void triggerSilentConnectionReconnect() {
        unregisterSensors();
        disconnectFromGatt();
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused) {
                return;
            }
            mIsBackgroundReconnecting = true;
            mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
        }
        if (mHandler != null) {
            mHandler.removeCallbacks(mReconnectRunnable);
            mHandler.postDelayed(mReconnectRunnable, INITIAL_RECONNECT_DELAY_MS);
        }
    }

    @Override
    public boolean isReceivingData() {
        return mState == State.CONNECTED_WITH_SERVICE;
    }

    @Override public void shutDown() { performShutDown(); }

    /** Routes teardown completion through {@link #shutDown()} so subclass cleanup runs before all callbacks ({@code REQ-CON-050.1}, {@code REQ-CON-072.1}). */
    @Override
    public void shutDown(@Nullable Runnable onTeardownComplete) {
        if (mTeardownCoordinator.enqueueShutdownCallback(onTeardownComplete)) {
            if (onTeardownComplete != null) {
                final Runnable cbTask = () -> BleGattTeardownCoordinator.runCallbackSafely(onTeardownComplete);
                if (mHandler == null || !mHandler.post(cbTask)) cbTask.run();
            }
            return;
        }
        shutDown();
    }

    private void performShutDown() {
        mIsShutDown = true;
        mHasConnectedInSession = false;
        if (!mTeardownCoordinator.tryStartShutdown()) return;
        if (DEBUG) Log.i(TAG, "shutDown()");
        stopScanAssistance();
        final BluetoothGatt activeGatt;
        synchronized (mGattLock) {
            mState = State.DISCONNECTED;
            mIsBackgroundReconnecting = false;
            mRejectedMismatchGatt = null;
            mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
            activeGatt = mBluetoothGatt;
            clearGattTrackingLocked();
            if (mHandler != null) {
                mHandler.removeCallbacks(mSearchTimeoutRunnable);
                mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                mHandler.removeCallbacks(mReconnectRunnable);
                mHandler.removeCallbacks(mBatteryReadRunnable);
                mHandler.removeCallbacksAndMessages(null);
            }
        }
        mReadCharacteristicQueue.clear();
        final List<BluetoothGatt> gattsToClose = mTeardownCoordinator.drainPendingCloses(activeGatt);
        final Runnable teardownTask = () -> {
            try { for (BluetoothGatt gatt : gattsToClose) closeGattSafely(gatt, "shutDown"); }
            finally { mTeardownCoordinator.completeShutdownAndDispatchCallbacks(); }
        };
        if (mHandler == null || !mHandler.post(teardownTask)) teardownTask.run();
        super.shutDown();
    }

    @Override
    protected void notifyStopSearching(boolean success) {
        stopScanAssistance();
        if (success) {
            mHandler.removeCallbacks(mSearchTimeoutRunnable);
            mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
            mHandler.removeCallbacks(mReconnectRunnable);
            synchronized (mGattLock) {
                mHasConnectedInSession = true;
                mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
            }
        }
        super.notifyStopSearching(success);
    }

    @Override
    public boolean hasConnectedInSession() {
        return mHasConnectedInSession;
    }

    @Override
    public void resetSessionConnectionState() {
        BluetoothGatt gattToClose = null;
        boolean toreDown = false;
        synchronized (mGattLock) {
            if (mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE) return;
            mHasConnectedInSession = false;
            mRejectedMismatchGatt = null;
            mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
            if (mHandler != null) mHandler.removeCallbacks(mReconnectRunnable);
            if (mState == State.DISCONNECTED && !isSearching() && !mIsGattPaused) {
                mIsBackgroundReconnecting = false;
                gattToClose = mBluetoothGatt;
                clearGattTrackingLocked();
                toreDown = true;
            }
        }
        super.resetSessionConnectionState();
        if (!toreDown) return;
        stopScanAssistance();
        finishGattTeardownOutsideLock(gattToClose, false, false, "resetSessionConnectionState");
    }

    public void setHasConnectedInSessionForTesting(boolean hasConnected) { mHasConnectedInSession = hasConnected; }

    public boolean isMidSessionOrWorkoutActive() {
        return mHasConnectedInSession || (TrainingApplication.getTrackingMode() == TrackingMode.TRACKING || TrainingApplication.getTrackingMode() == TrackingMode.PAUSED);
    }

    @Override
    public boolean shouldKeepAliveOnSearchTimeout() { return !mIsShutDown && isMidSessionOrWorkoutActive(); }

    boolean isBackgroundReconnectingForTesting() { return mIsBackgroundReconnecting; }

    void setBackgroundReconnectingForTesting(boolean flag) { mIsBackgroundReconnecting = flag; }

    boolean isCurrentGattAutoConnectForTesting() { synchronized (mGattLock) { return mCurrentGattAutoConnect; } }

    /** Returns {@code true} when this BLE device holds active search, reconnect, GATT, or sensor state ({@code REQ-CON-071.3}). */
    public boolean hasActiveGattOrRegisteredSensors() {
        synchronized (mGattLock) {
            return !mIsShutDown && !mIsGattPaused
                    && (mState != State.DISCONNECTED || mBluetoothGatt != null
                    || sensorsRegistered() || mIsBackgroundReconnecting || mIsScanning);
        }
    }

    /** Tears down active BLE search, GATT, and sensor state when Bluetooth turns OFF ({@code REQ-CON-070.3}, {@code REQ-CON-071.3}). */
    public void onBluetoothAdapterTurnedOff() {
        stopScanAssistance();
        final boolean wasSearching;
        final boolean needUnregister;
        final BluetoothGatt staleGatt;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused) return;
            if (mHandler != null) {
                mHandler.removeCallbacks(mSearchTimeoutRunnable);
                mHandler.removeCallbacks(mReconnectRunnable);
            }
            wasSearching = isSearching();
            needUnregister = sensorsRegistered();
            staleGatt = mBluetoothGatt;
            mState = State.DISCONNECTED;
            mIsBackgroundReconnecting = false;
            mRejectedMismatchGatt = null;
            mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
            clearGattTrackingLocked();
        }
        finishGattTeardownOutsideLock(staleGatt, needUnregister, false, "BT STATE_OFF reset");
        if (wasSearching) notifyStopSearching(false);
    }

    /** Resets backoff and closes stale pre-toggle GATT handles on Bluetooth {@code STATE_ON} ({@code REQ-CON-070.3}, {@code REQ-CON-071.3}). */
    public void onBluetoothAdapterTurnedOn() {
        final BluetoothGatt staleGatt;
        final boolean needUnregister;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mState != State.DISCONNECTED) return;
            mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
            mIsBackgroundReconnecting = false;
            mRejectedMismatchGatt = null;
            needUnregister = sensorsRegistered();
            staleGatt = mBluetoothGatt;
            clearGattTrackingLocked();
            mLastDirectConnectAddressType = BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN;
            if (mHandler != null) {
                mHandler.removeCallbacks(mReconnectRunnable);
                mHandler.removeCallbacks(mSearchTimeoutRunnable);
            }
        }
        if (staleGatt != null || needUnregister) {
            finishGattTeardownOutsideLock(staleGatt, needUnregister, false, "BT STATE_ON reset");
        }
    }

    public static void clearScanTimestampsForTesting() {
        BleScanCoordinator.resetForTesting();
        BleAddressTypeStore.clearForTesting();
    }
    public static int getScanTimestampsCountForTesting() { return BleScanCoordinator.getQuotaCountForTesting(); }
    public static void addScanTimestampForTesting(long timestamp) { BleScanCoordinator.addQuotaTimestampForTesting(timestamp); }
    boolean isScanningForTesting() { return mIsScanning; }
    ScanCallback getScanCallbackForTesting() { return mScanCallback; }
    boolean isShutDown() { return mIsShutDown; }
    long getCurrentReconnectDelayMs() { return mCurrentReconnectDelayMs; }
    Runnable getSearchTimeoutRunnable() { return mSearchTimeoutRunnable; }
    Runnable getServiceDiscoveryTimeoutRunnable() { return mServiceDiscoveryTimeoutRunnable; }
    Runnable getReconnectRunnable() { return mReconnectRunnable; }
    BluetoothGattCallback getGattCallbackForTesting() { return mGattCallback; }

    void characteristicUpdateForTesting(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        characteristicUpdate(gatt, characteristic);
    }

    protected abstract void measurementCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic);

    private void characteristicUpdate(final BluetoothGatt gatt, final BluetoothGattCharacteristic characteristic) {
        if (DEBUG) Log.i(TAG, "characteristicUpdate");

        if (characteristic.getValue() == null) {
            if (DEBUG) Log.w(TAG, "characteristic value is null for " + characteristic.getUuid());
            return;
        }

        if (isMeasurementCharacteristic(characteristic.getUuid())) {
            mHandler.post(() -> {
                synchronized (mGattLock) {
                    if (mIsShutDown || gatt != mBluetoothGatt || mState != State.CONNECTED_WITH_SERVICE) return;
                }
                measurementCharacteristicUpdate(gatt, characteristic);
            });
        }
        if (BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL.equals(characteristic.getUuid())) {
            Integer batteryPercentage = mBatteryDiagnostics.parseAndDiagnose(TAG, mAddress, characteristic.getValue());
            if (batteryPercentage != null) setBatteryPercentage(batteryPercentage);
            scheduleNextBatteryRead(gatt, characteristic);
        } else {
            onOtherCharacteristicUpdate(gatt, characteristic);
        }
    }

    /**
     * Determines whether the given characteristic UUID represents a primary telemetry
     * measurement stream for this device type (REQ-CON-030.1).
     * Subclasses (e.g. {@link BTLERadarDevice}) may override to accept multi-characteristic streams (V1 & V2).
     */
    protected boolean isMeasurementCharacteristic(@NonNull UUID uuid) {
        UUID expected = BluetoothConstants.getCharacteristicUUID(getDeviceType());
        return expected != null && expected.equals(uuid);
    }

    public boolean isMeasurementCharacteristicForTesting(@NonNull UUID uuid) {
        return isMeasurementCharacteristic(uuid);
    }

    protected void onOtherCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
    }

    protected void onDescriptorWriteCompleted(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
    }

    /**
     * Subclass hook invoked after a GATT characteristic write completes (REQ-CON-031.2, ATT-7737).
     */
    protected void onCharacteristicWriteCompleted(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
    }

    protected void onMtuConfigurationCompleted(BluetoothGatt gatt, int mtu, int status) {
    }

    public void enqueueGattOperation(GattOperation op) {
        if (op == null || mIsShutDown) {
            return;
        }
        mGattQueue.add(op);
        processNextGattOperation();
    }
    public void enqueueRequestMtu(int mtu) { enqueueGattOperation(new RequestMtuOp(mtu)); }
    public void enqueueWriteDescriptor(BluetoothGattDescriptor descriptor, byte[] value) { enqueueGattOperation(new WriteDescriptorOp(descriptor, value)); }
    public void enqueueReadCharacteristic(BluetoothGattCharacteristic characteristic) { enqueueGattOperation(new ReadCharacteristicOp(characteristic)); }
    public void enqueueWriteCharacteristic(BluetoothGattCharacteristic characteristic, byte[] value) { enqueueGattOperation(new WriteCharacteristicOp(characteristic, value)); }

    protected void processNextGattOperation() {
        synchronized (mGattLock) {
            if (mGattOperationPending || mIsShutDown) {
                return;
            }
            final GattOperation op = mGattQueue.poll();
            if (op != null) {
                mGattOperationPending = true;
                if (mHandler != null) {
                    mHandler.removeCallbacks(mGattTimeoutRunnable);
                    mHandler.postDelayed(mGattTimeoutRunnable, GATT_OP_TIMEOUT_MS);
                    mHandler.post(() -> {
                        boolean success = false;
                        try {
                            if (hasBluetoothConnectPermission()) {
                                final BluetoothGatt currentGatt;
                                synchronized (mGattLock) { currentGatt = mBluetoothGatt; }
                                if (currentGatt != null) success = op.execute(currentGatt);
                            }
                        } catch (Exception e) { Log.w(TAG, "Exception executing queued GATT operation", e); }
                        if (!success) {
                            if (DEBUG) Log.w(TAG, "Queued GATT op execute returned false; advancing queue");
                            onGattOperationCompleted();
                        }
                    });
                } else {
                    mGattOperationPending = false;
                }
            }
        }
    }

    protected void onGattOperationCompleted() {
        if (mHandler != null) {
            mHandler.removeCallbacks(mGattTimeoutRunnable);
        }
        synchronized (mGattLock) {
            mGattOperationPending = false;
        }
        processNextGattOperation();
    }

    public Queue<GattOperation> getGattQueueForTesting() { return mGattQueue; }
    public boolean isGattOperationPendingForTesting() { return mGattOperationPending; }
    public void setBluetoothGattForTesting(BluetoothGatt gatt) {
        synchronized (mGattLock) {
            if (gatt == null || gatt != mBluetoothGatt) {
                mConfiguredGatt = null;
            }
            if (gatt != null) {
                mRejectedMismatchGatt = null;
                mTeardownCoordinator.clearSupersededGatt(gatt);
            }
            mBluetoothGatt = gatt;
        }
    }
    /** Returns {@code true} iff {@code gatt} exposes the required target service & measurement characteristic ({@code REQ-CON-074.1}). */
    protected boolean hasRequiredTargetService(@NonNull BluetoothGatt gatt) { return BleGattServiceValidator.hasRequiredTargetService(getDeviceType(), gatt); }
    private void rejectMismatchedOrFailedDiscovery(@Nullable final BluetoothGatt gatt, String reason) {
        final BluetoothGatt staleGatt;
        final boolean needUnregister;
        final boolean wasSearching;
        final boolean hadConnectedPreviously;
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mBluetoothGatt == null || (gatt != null && gatt != mBluetoothGatt)) return;
            staleGatt = mBluetoothGatt;
            needUnregister = sensorsRegistered();
            wasSearching = isSearching();
            hadConnectedPreviously = mHasConnectedInSession;
            mState = State.DISCONNECTED;
            mIsBackgroundReconnecting = false;
            mRejectedMismatchGatt = staleGatt;
            clearGattTrackingLocked();
            if (mHandler != null) {
                mHandler.removeCallbacks(mSearchTimeoutRunnable);
                mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                mHandler.removeCallbacks(mReconnectRunnable);
                mHandler.removeCallbacks(mBatteryReadRunnable);
                mHandler.removeCallbacks(mGattTimeoutRunnable);
            }
        }
        Log.w(TAG, "Rejecting BLE GATT (" + getDeviceType() + ", " + mAddress + "): " + reason);
        finishGattTeardownOutsideLock(staleGatt, needUnregister, true, reason);
        if (hadConnectedPreviously) {
            synchronized (mGattLock) {
                if (!mIsShutDown && !mIsGattPaused && mState == State.DISCONNECTED && mBluetoothGatt == null && mHandler != null) {
                    long delay = SensorReconnectBackoffPolicy.effectiveDelayMs(mCurrentReconnectDelayMs, mContext);
                    mCurrentReconnectDelayMs = SensorReconnectBackoffPolicy.nextDelayMs(delay, mContext);
                    mHandler.removeCallbacks(mReconnectRunnable);
                    mHandler.postDelayed(mReconnectRunnable, delay);
                }
            }
        }
        if (wasSearching) notifyStopSearching(false);
    }
    @androidx.annotation.VisibleForTesting
    public void setStateForTesting(State state) { synchronized (mGattLock) { mState = state; } }
    protected void readNextCharacteristic() { readNextCharacteristic(null); }

    protected void readNextCharacteristic(@Nullable final BluetoothGatt expectedGatt) {
        if (DEBUG) Log.i(TAG, "readNextCharacteristic");
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || (expectedGatt != null && (mBluetoothGatt == null || expectedGatt != mBluetoothGatt))) {
                return;
            }
        }

        BluetoothGattCharacteristic gattChar = mReadCharacteristicQueue.poll();
        if (gattChar != null) {
            if (DEBUG) Log.i(TAG, "queue is not empty, so we read the next characteristic");
            do {
                enqueueReadCharacteristic(gattChar);
            } while ((gattChar = mReadCharacteristicQueue.poll()) != null);
        } else {
            final BluetoothGatt candidateGatt;
            synchronized (mGattLock) {
                if (mIsShutDown || mIsGattPaused || (expectedGatt != null && (mBluetoothGatt == null || expectedGatt != mBluetoothGatt))) {
                    return;
                }
                candidateGatt = mBluetoothGatt;
            }
            if (candidateGatt != null && !hasRequiredTargetService(candidateGatt)) {
                rejectMismatchedOrFailedDiscovery(candidateGatt, BleGattServiceValidator.describeMissingTarget(getDeviceType(), candidateGatt));
                return;
            }
            final boolean needRegister;
            final boolean needConfigure;
            final boolean wasSearching;
            final BluetoothGatt targetGatt;
            synchronized (mGattLock) {
                if (mIsShutDown || mIsGattPaused || mBluetoothGatt != candidateGatt
                        || (expectedGatt != null && (mBluetoothGatt == null || expectedGatt != mBluetoothGatt))) {
                    return;
                }
                needRegister = !sensorsRegistered();
                targetGatt = mBluetoothGatt;
                needConfigure = (targetGatt != null && mConfiguredGatt != targetGatt);
                if (!needRegister && !needConfigure) return;
                mState = State.CONNECTED_WITH_SERVICE;
                mHasConnectedInSession = true;
                mCurrentReconnectDelayMs = INITIAL_RECONNECT_DELAY_MS;
                mRejectedMismatchGatt = null;
                if (needConfigure) mConfiguredGatt = targetGatt;
                if (mHandler != null) {
                    mHandler.removeCallbacks(mSearchTimeoutRunnable);
                    mHandler.removeCallbacks(mServiceDiscoveryTimeoutRunnable);
                    mHandler.removeCallbacks(mReconnectRunnable);
                }
                wasSearching = isSearching();
            }
            setLastActive();
            if (needRegister) registerSensors();
            if (wasSearching) notifyStopSearching(true);

            final BluetoothGatt expected = (expectedGatt != null) ? expectedGatt : targetGatt;
            final Runnable configureTask = () -> {
                if (!hasBluetoothConnectPermission()) {
                    rollbackConfiguredGatt(needConfigure, targetGatt);
                    return;
                }
                final BluetoothGatt gatt;
                synchronized (mGattLock) {
                    if (mIsShutDown || mIsGattPaused || mState != State.CONNECTED_WITH_SERVICE) return;
                    gatt = mBluetoothGatt;
                    if (gatt == null || (expected != null && gatt != expected) || mConfiguredGatt != gatt) return;
                }
                configureServices(gatt);
                BleDisReconnectBackfillHelper.enqueueMissingManufacturerRead(this, gatt);
            };
            if (mHandler == null || !mHandler.post(configureTask)) {
                rollbackConfiguredGatt(needConfigure, targetGatt);
            }
        }
    }

    private void rollbackConfiguredGatt(boolean needConfigure, @Nullable BluetoothGatt targetGatt) {
        if (!needConfigure) return;
        synchronized (mGattLock) {
            if (mConfiguredGatt == targetGatt) mConfiguredGatt = null;
        }
    }

    void applyBackfilledManufacturerName(BluetoothGatt gatt, String name) {
        synchronized (mGattLock) {
            if (mIsShutDown || mIsGattPaused || mBluetoothGatt == null || gatt != mBluetoothGatt) {
                return;
            }
        }
        setManufacturerName(name);
    }

    @android.annotation.SuppressLint("MissingPermission")
    protected void configureServices(BluetoothGatt gatt) {
        BluetoothGattService btGattService = gatt.getService(BluetoothConstants.getServiceUUID(getDeviceType()));
        if (btGattService == null) {
            Log.d(TAG, "WTF, we expected a service here!");
            return;
        }
        BluetoothGattCharacteristic btGattChar = btGattService.getCharacteristic(BluetoothConstants.getCharacteristicUUID(getDeviceType()));
        if (btGattChar == null) {
            Log.d(TAG, "Expected characteristic not found!");
            return;
        }
        try {
            gatt.setCharacteristicNotification(btGattChar, true);
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling characteristic notification", e);
            return;
        }

        BluetoothGattDescriptor descriptor = btGattChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
        if (descriptor != null) {
            enqueueWriteDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        }

        // Chained battery CCCD write (REQ-CON-007, ATT-3312) via queue
        if (mBatteryCharacteristic != null && (mBatteryCharacteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            BluetoothGattDescriptor batteryDescriptor = mBatteryCharacteristic.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
            if (batteryDescriptor != null) {
                enqueueWriteDescriptor(batteryDescriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            }
        }
    }

    protected enum State {DISCONNECTED, SEARCHING, CONNECTED_TO_GATT, CONNECTED_WITH_SERVICE}
}
