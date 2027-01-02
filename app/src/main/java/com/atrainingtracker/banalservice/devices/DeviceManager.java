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

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.atrainingtracker.R;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.util.LifecycleUtils;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeCadenceDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikePowerDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeSpeedAndCadenceDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeSpeedDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTEnvironmentDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTHeartRateDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.ANTRunSpeedDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.AntAdapterAvailabilityTracker;
import com.atrainingtracker.banalservice.devices.ant_plus.MyANTDevice;
import com.atrainingtracker.banalservice.devices.ant_plus.search_new.ANTSearchForNewDevicesEngineMultiDeviceSearch;
import com.atrainingtracker.banalservice.devices.ant_plus.search_new.ANTSearchForNewDevicesEngineMultiDeviceSearch.IANTAsyncSearchEngineInterface;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeCadenceDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikePowerDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeSpeedAndCadenceDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeSpeedDevice;
import com.atrainingtracker.banalservice.devices.hrv.HRVMetricsDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEHeartRateDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERunSpeedDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothAdapterStateMonitor;
import com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridge;
import com.atrainingtracker.banalservice.devices.bluetooth_le.search_new.BTSearchForNewDevicesEngine;
import com.atrainingtracker.banalservice.devices.bluetooth_le.search_new.BTSearchForNewDevicesEngine.IBTSearchForNewDevicesEngineInterface;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.MyAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.TrackingMode;
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager;
import com.dsi.ant.plugins.antplus.pccbase.MultiDeviceSearch;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GooglePlayServicesUtil;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

import static com.atrainingtracker.banalservice.BSportType.UNKNOWN;

import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;


public class DeviceManager {
    private static final String TAG = "DeviceManager";
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected volatile MyRemoteDevice cMyRemoteDeviceCurrentlySearchingFor = null;
    protected Context mContext;
    protected volatile ClockDevice mClockDevice;
    protected volatile BatteryDevice mBatteryDevice;
    protected volatile SpeedAndLocationDevice mSpeedAndLocationDevice_GPS, mSpeedAndLocationDevice_GoogleFused;
    protected volatile AttFusedDevice mAttFusedDevice;
    protected volatile boolean mIsIndoorMode = false;
    protected volatile VerticalSpeedAndSlopeDevice mVerticalSpeedAndSlopeDevice;
    protected volatile CyclingPowerMetricsDevice mCyclingPowerMetricsDevice;
    protected volatile HRVMetricsDevice mHrvMetricsDevice;
    protected IntentFilter mPairingChangedFilter = new IntentFilter(BANALService.PAIRING_CHANGED);
    protected IntentFilter mPolarLiveImuChangedFilter = new IntentFilter(BANALService.POLAR_LIVE_IMU_CHANGED);
    protected IntentFilter mSearchingStoppedForOneFilter = new IntentFilter(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT);
    protected IntentFilter mStartSearchingForNewDevicesFilter = new IntentFilter(BANALService.START_SEARCHING_FOR_NEW_DEVICES_INTENT);
    protected IntentFilter mStopSearchingForNewDevicesFilter = new IntentFilter(BANALService.STOP_SEARCHING_FOR_NEW_DEVICES_INTENT);
    protected MySensorManager mSensorManager;
    protected final Map<Long, MyRemoteDevice> mMyRemoteDevices = new ConcurrentHashMap<>();
    protected final Map<MyRemoteDevice, Integer> mMyRemoteDeviceTries = new ConcurrentHashMap<>();
    protected final Deque<MyRemoteDevice> mSearchQueue = new ConcurrentLinkedDeque<>();
    protected final List<Long> mNewlyFoundDevices = new CopyOnWriteArrayList<>();
    protected volatile ANTSearchForNewDevicesEngineMultiDeviceSearch mAntAsyncSearchEngine = null;
    protected volatile BTSearchForNewDevicesEngine mBTSearchForNewDevicesEngine = null;
    private final DeviceRegistryGateway mDeviceRegistry;
    @Nullable
    private volatile ExecutorService mOwnedDbExecutor;
    private final Executor mDbExecutor;
    private final Executor mMainExecutor;
    private final Object mDeviceDbLock = new Object();
    private final Object mRemoteDeviceLifecycleLock = new Object();
    private final Set<Long> mPendingTeardownDeviceIds = ConcurrentHashMap.newKeySet();
    private volatile boolean mIsShutDown = false;
    @Nullable
    private volatile DeviceType mActiveSearchDeviceTypeFilter = null;
    private int mSdkInt = Build.VERSION.SDK_INT;
    private volatile DeviceSearchPeriodicRetryCoordinator mPeriodicRetryCoordinator;
    private final BluetoothAdapterStateMonitor mBluetoothStateMonitor;
    private final AntAdapterAvailabilityTracker.UsbAttachMonitor mAntUsbAttachMonitor;
    private final BroadcastReceiver mStopSearchingForNewDevicesReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) Log.d(TAG, "Received StopSearchingForNewDevices Broadcast");

            stopSearchForNewRemoteDevices();
        }
    };
    BANALService mBanalService = null;
    private final BroadcastReceiver mSearchingStoppedForOneReceiver = new BroadcastReceiver() {
        // it was observed that this might be called from Remote Devices that are currently tracking
        // => not only from the device we are currently searching for
        // thus, we must be a little bit careful here.
        public void onReceive(Context context, Intent intent) {
            boolean success = intent.getBooleanExtra(BANALService.SEARCHING_FINISHED_SUCCESS, false);
            long deviceID = intent.getLongExtra(BANALService.DEVICE_ID, -1);
            if (DEBUG)
                Log.i(TAG, "finished searching for a remote device, success=" + success + ", deviceID=" + deviceID);
            final MyRemoteDevice deviceToGiveUp;
            final boolean shouldSearchNext;
            synchronized (mSearchQueue) {
                MyRemoteDevice current = cMyRemoteDeviceCurrentlySearchingFor;
                if (current != null && current.getDeviceId() == deviceID) {
                    cMyRemoteDeviceCurrentlySearchingFor = null;
                    deviceToGiveUp = getPeriodicRetryCoordinator().handleSearchStoppedForCurrentDevice(current, deviceID, success, mMyRemoteDevices, mMyRemoteDeviceTries, mSearchQueue,
                            () -> cMyRemoteDeviceCurrentlySearchingFor, () -> { detachIfRrBeatSource(current); current.shutDown(); }, DeviceManager.this::searchForNextRemoteDevice);
                    shouldSearchNext = true;
                } else {
                    deviceToGiveUp = null;
                    shouldSearchNext = false;
                    if (DEBUG) Log.d(TAG, "Ignoring search stop broadcast from non-active peripheral device ID: " + deviceID + " (0x" + Long.toHexString(deviceID) + ")");
                }
            }
            if (deviceToGiveUp != null) { detachIfRrBeatSource(deviceToGiveUp); deviceToGiveUp.shutDown(); }
            if (shouldSearchNext) searchForNextRemoteDevice();
        }
    };

    DeviceSearchPeriodicRetryCoordinator getPeriodicRetryCoordinator() {
        DeviceSearchPeriodicRetryCoordinator c = mPeriodicRetryCoordinator;
        if (c == null) synchronized (mSearchQueue) {
            c = mPeriodicRetryCoordinator;
            if (c == null) mPeriodicRetryCoordinator = c = new DeviceSearchPeriodicRetryCoordinator(mContext);
        }
        return c;
    }

    BroadcastReceiver getSearchingStoppedForOneReceiver() {
        return mSearchingStoppedForOneReceiver;
    }

    public java.util.Deque<MyRemoteDevice> getSearchQueue() {
        return mSearchQueue;
    }

    @VisibleForTesting public void addNewlyFoundDeviceForTesting(long deviceId) { mNewlyFoundDevices.add(deviceId); }
    @VisibleForTesting void setCurrentlySearchingForTesting(MyRemoteDevice device) { cMyRemoteDeviceCurrentlySearchingFor = device; }
    @VisibleForTesting Map<MyRemoteDevice, Integer> getMyRemoteDeviceTriesForTesting() { return mMyRemoteDeviceTries; }
    @VisibleForTesting Map<Long, MyRemoteDevice> getMyRemoteDevicesForTesting() { return mMyRemoteDevices; }
    @VisibleForTesting BroadcastReceiver getTrackingStateChangedReceiverForTesting() { return mTrackingStateChangedReceiver; }
    private final BroadcastReceiver mPairingChangedReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) Log.d(TAG, "pairing changed!");

            if (!(intent.hasExtra(BANALService.PAIRED) && intent.hasExtra(BANALService.DEVICE_ID))) {
                Log.d(TAG, "no extras passed, returning");
                return;
            }

            long deviceId = intent.getLongExtra(BANALService.DEVICE_ID, -1);
            boolean paired = intent.getBooleanExtra(BANALService.PAIRED, true);

            pairingChanged(deviceId, paired);
        }
    };
    private final BroadcastReceiver mPolarLiveImuChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!intent.hasExtra(BANALService.DEVICE_ID)) return;
            polarLiveImuChanged(intent.getLongExtra(BANALService.DEVICE_ID, -1));
        }
    };

    @VisibleForTesting
    public BroadcastReceiver getPolarLiveImuChangedReceiverForTesting() {
        return mPolarLiveImuChangedReceiver;
    }

    @VisibleForTesting
    public void setSdkIntForTesting(int sdkInt) {
        mSdkInt = sdkInt;
    }
    protected IntentFilter mTrackingStateChangedFilter = new IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED);

    private final BroadcastReceiver mTrackingStateChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            TrackingMode mode = TrainingApplication.getTrackingMode();
            boolean isAutoPaused = TrainingApplication.isAutoPaused();
            boolean wasAutoPaused = intent != null && intent.getBooleanExtra(TrainingApplication.EXTRA_WAS_AUTO_PAUSED, false);
            boolean recoverMia = getPeriodicRetryCoordinator().onTrackingModeChanged(mode, mMyRemoteDevices, wasAutoPaused);
            for (MyRemoteDevice remote : mMyRemoteDevices.values()) remote.onTrackingModeChanged(mode, isAutoPaused);
            if (mode == TrackingMode.READY || mode == TrackingMode.IDLE) {
                startSearchForPairedDevices();
            } else if (recoverMia) {
                recoverSessionLostMiaDevices();
            }
        }
    };
    // Callback interface for searching for ANT+
    IANTAsyncSearchEngineInterface mANTAsyncSearchEngineInterface = new IANTAsyncSearchEngineInterface() {
        public void onSearchStopped() {
            // TODO:inform user with a toast?
        }

        public void onNewDeviceFound(DeviceType deviceType, MultiDeviceSearch.MultiDeviceSearchResult deviceFound, boolean pairingRecommendation, String manufacturer, int batteryPercentage) {
            onNewDeviceFound(deviceType, deviceFound.getAntDeviceNumber(), deviceFound.getDeviceDisplayName(), pairingRecommendation, manufacturer, batteryPercentage);
        }

        @Override
        public void onNewDeviceFound(DeviceType deviceType, int antDeviceNumber, String deviceDisplayName, boolean pairingRecommendation, String manufacturer, int batteryPercentage) {
            if (mIsShutDown) return;
            if (DEBUG)
                Log.d(TAG, "onNewANTDeviceFound: " + deviceType.name() + ", Ant Nr:" + antDeviceNumber);

            long deviceId = -1;
            boolean isNew = false;
            boolean isWorkoutActive = false;
            boolean shouldAutoPair = true;

            synchronized (mDeviceDbLock) {
                isWorkoutActive = (TrainingApplication.getTrackingMode() == TrackingMode.TRACKING);
                if (!mDeviceRegistry.isANTDeviceInDB(deviceType, antDeviceNumber)) { // not yet known
                    if (DEBUG)
                        Log.d(TAG, "device is not yet in the database, so we have to add it to the database");

                    shouldAutoPair = shouldAutoPairNewlyFoundDevice();
                    deviceId = mDeviceRegistry.insertNewAntDeviceIntoDB(deviceType, deviceDisplayName, antDeviceNumber, shouldAutoPair, manufacturer, batteryPercentage);
                    isNew = true;
                } else {
                    if (DEBUG)
                        Log.i(TAG, "Device already in database, so we do not add it to the database");
                    deviceId = mDeviceRegistry.getDeviceId(deviceType, antDeviceNumber);

                    if (manufacturer != null) {
                        if (DEBUG) Log.i(TAG, "wow, we got a manufacturer: " + manufacturer);
                        mDeviceRegistry.setManufacturerName(deviceId, manufacturer);
                    }

                    if (batteryPercentage >= 0) {
                        if (DEBUG) Log.i(TAG, "wow, we got a battery percentage: " + batteryPercentage);
                        mDeviceRegistry.setBatteryPercentage(deviceId, batteryPercentage);
                    }
                }

                if (deviceId > 0) {
                    mNewlyFoundDevices.add(deviceId);
                } else {
                    Log.w(TAG, "Failed to insert or locate ANT device in DB: " + antDeviceNumber);
                }
            }

            if (deviceId > 0 && !mIsShutDown) {
                if (isNew && shouldAutoPair && !isWorkoutActive) {
                    pairingChanged(deviceId, true);
                }
                sendNewDeviceFoundBroadcast(deviceId);
            }
        }
    };
    // stuff for searching for Bluetooth le
    IBTSearchForNewDevicesEngineInterface mBTSearchInterface = new IBTSearchForNewDevicesEngineInterface() {
        public void onSearchStopped() {
            // TODO:inform user with a toast?
        }

        public void onNewDeviceFound(DeviceType deviceType,
                                     String BluetoothMACAddress,
                                     String name,
                                     String manufacturer,
                                     int batteryPercentage) {
            if (mIsShutDown) return;
            if (DEBUG)
                Log.d(TAG, "onNewBluetoothDeviceFound: " + deviceType.name() + ", BT address: " + BluetoothMACAddress);

            long deviceId = -1;
            boolean isNew = false;
            boolean isWorkoutActive = false;
            boolean shouldAutoPair = true;

            synchronized (mDeviceDbLock) {
                isWorkoutActive = (TrainingApplication.getTrackingMode() == TrackingMode.TRACKING);
                if (!mDeviceRegistry.isBluetoothDeviceInDB(deviceType, BluetoothMACAddress)) {
                    if (DEBUG) Log.d(TAG, "device is not yet in the database, so we have to add it");

                    shouldAutoPair = shouldAutoPairNewlyFoundDevice();
                    deviceId = mDeviceRegistry.insertNewBluetoothDeviceIntoDB(deviceType, BluetoothMACAddress, name, manufacturer, batteryPercentage, shouldAutoPair);
                    isNew = true;
                } else {
                    if (DEBUG) Log.d(TAG, "Device already in database, so we do not add it");
                    deviceId = mDeviceRegistry.getDeviceId(deviceType, BluetoothMACAddress);
                }

                if (deviceId > 0) {
                    mNewlyFoundDevices.add(deviceId);
                } else {
                    Log.w(TAG, "Failed to insert or locate Bluetooth device in DB: " + BluetoothMACAddress);
                }
            }

            if (deviceId > 0 && !mIsShutDown) {
                if (isNew && shouldAutoPair && !isWorkoutActive) {
                    pairingChanged(deviceId, true);
                }
                sendNewDeviceFoundBroadcast(deviceId);
            }
        }
    };
    // TODO: start search fo new
    private final BroadcastReceiver mStartSearchingForNewDevicesReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) Log.d(TAG, "Received StartSearchingForNewDevices Broadcast");

            if (!(intent.hasExtra(BANALService.PROTOCOL) && intent.hasExtra(BANALService.DEVICE_TYPE))) {
                Log.d(TAG, "no extras passed, returning");
                return;
            }

            Protocol protocol = EnumUtils.safeValueOfOrNull(Protocol.class, intent.getStringExtra(BANALService.PROTOCOL), TAG);
            DeviceType deviceType = DeviceType.fromPersistedNameOrNull(intent.getStringExtra(BANALService.DEVICE_TYPE));
            if (protocol == null || deviceType == null) {
                Log.e(TAG, "Cannot start device search: invalid or missing Protocol / DeviceType in intent extra");
                Intent stoppedIntent = new Intent(BANALService.SEARCHING_STOPPED_FOR_ONE_INTENT);
                stoppedIntent.setPackage(mContext.getPackageName());
                mContext.sendBroadcast(stoppedIntent);
                return;
            }
            startSearchForNewRemoteDevices(protocol, deviceType);
        }
    };

    private String getStringSafely(int resId, String fallback) {
        try {
            return mContext != null ? mContext.getString(resId) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    /**
     * Constructor
     **/
    public DeviceManager(BANALService banalService, MySensorManager mySensorManager) {
        this(banalService, mySensorManager, new DevicesDbRegistryAdapter(banalService), null, null);
    }

    @VisibleForTesting
    public DeviceManager(BANALService banalService, MySensorManager mySensorManager, DeviceRegistryGateway deviceRegistry) {
        this(banalService, mySensorManager, deviceRegistry, Runnable::run, Runnable::run);
    }

    @VisibleForTesting
    public DeviceManager(BANALService banalService, MySensorManager mySensorManager,
                         @Nullable DeviceRegistryGateway deviceRegistry,
                         @Nullable Executor dbExecutor, @Nullable Executor mainExecutor) {
        mContext = banalService;
        mBanalService = banalService;
        mPeriodicRetryCoordinator = new DeviceSearchPeriodicRetryCoordinator(mContext);
        mDeviceRegistry = deviceRegistry != null ? deviceRegistry : new DevicesDbRegistryAdapter(mContext);
        boolean useAsyncDefault = dbExecutor == null && banalService != null
                && banalService.getClass() == BANALService.class && isMainLooperAvailable()
                && !"robolectric".equalsIgnoreCase(Build.FINGERPRINT);
        if (dbExecutor != null) {
            mDbExecutor = dbExecutor;
        } else if (useAsyncDefault) {
            mOwnedDbExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "DeviceManager-DB-IO");
                t.setDaemon(true);
                return t;
            });
            mDbExecutor = mOwnedDbExecutor;
        } else {
            mDbExecutor = Runnable::run;
        }
        if (mainExecutor != null) {
            mMainExecutor = mainExecutor;
        } else if (useAsyncDefault) {
            Handler mainHandler = new Handler(Looper.getMainLooper());
            mMainExecutor = mainHandler::post;
        } else {
            mMainExecutor = Runnable::run;
        }

        mSensorManager = mySensorManager;

        mClockDevice = new ClockDevice(mContext, mSensorManager, false);
        if (banalService != null && banalService.getClass() == BANALService.class) {
            mClockDevice.startTimer();
        }
        mBatteryDevice = new BatteryDevice(mContext, mSensorManager);
        mAntUsbAttachMonitor = AntAdapterAvailabilityTracker.startSessionMonitor(mContext, () -> { if (!mIsShutDown && !isSearchingForNewRemoteDevices() && !isSearchingForARemoteDevice()) startSearchForPairedDevices(); });

        // Offload startup DB self-heal, location pairing checks, and initial paired search (REQ-SET-147.1).
        final String attFusedName = getStringSafely(R.string.track_type_att_fused, "ATT Fused");
        runOnDbExecutor(() -> {
            if (mIsShutDown) return;
            mDeviceRegistry.ensureSmartphoneDeviceExists(DeviceType.ATT_FUSED, false, attFusedName);
            final boolean gpsPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getSpeedAndLocationGPSDeviceId());
            final boolean fusedPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getSpeedAndLocationGoogleFusedDeviceId());
            final boolean attFusedPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getAttFusedDeviceId());
            runOnMainExecutor(() -> applyLocationDeviceInitialization(gpsPaired, fusedPaired, attFusedPaired));
            if (TrainingApplication.startSearchWhenAppStarts()) {
                executeSearchPlanOnDbThread(null, false);
            }
        });

        ContextCompat.registerReceiver(mContext, mPairingChangedReceiver, mPairingChangedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mPolarLiveImuChangedReceiver, mPolarLiveImuChangedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mSearchingStoppedForOneReceiver, mSearchingStoppedForOneFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mStartSearchingForNewDevicesReceiver, mStartSearchingForNewDevicesFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mStopSearchingForNewDevicesReceiver, mStopSearchingForNewDevicesFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mTrackingStateChangedReceiver, mTrackingStateChangedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        mBluetoothStateMonitor = new BluetoothAdapterStateMonitor(mContext, this::onBluetoothAdapterTurnedOff, this::onBluetoothAdapterTurnedOn);
        mBluetoothStateMonitor.register();
    }

    @VisibleForTesting BluetoothAdapterStateMonitor getBluetoothStateMonitorForTesting() { return mBluetoothStateMonitor; }

    void onBluetoothAdapterTurnedOff() {
        if (mIsShutDown) return;
        BleScanCoordinator.onBluetoothAdapterOff();
        final MyRemoteDevice bleToUnwind;
        synchronized (mSearchQueue) {
            mSearchQueue.removeIf(d -> d != null && d.getProtocol() == Protocol.BLUETOOTH_LE);
            MyRemoteDevice cur = cMyRemoteDeviceCurrentlySearchingFor;
            if (cur != null && cur.getProtocol() == Protocol.BLUETOOTH_LE) {
                cMyRemoteDeviceCurrentlySearchingFor = null;
                bleToUnwind = cur;
            } else {
                bleToUnwind = null;
            }
        }
        if (bleToUnwind instanceof MyBTLEDevice) ((MyBTLEDevice) bleToUnwind).onBluetoothAdapterTurnedOff();
        else if (bleToUnwind instanceof PolarOnlineStreamingBridge) ((PolarOnlineStreamingBridge) bleToUnwind).onBluetoothAdapterTurnedOff();
        for (MyRemoteDevice dev : getRemoteDeviceList()) {
            if (dev != bleToUnwind && dev instanceof MyBTLEDevice && ((MyBTLEDevice) dev).hasActiveGattOrRegisteredSensors()) {
                ((MyBTLEDevice) dev).onBluetoothAdapterTurnedOff();
            }
        }
        if (bleToUnwind != null) searchForNextRemoteDevice();
    }

    void onBluetoothAdapterTurnedOn() {
        if (mIsShutDown) return;
        getPeriodicRetryCoordinator().cancelAllPending();
        for (MyRemoteDevice dev : getRemoteDeviceList()) {
            if (dev instanceof MyBTLEDevice) ((MyBTLEDevice) dev).onBluetoothAdapterTurnedOn();
            else if (dev instanceof PolarOnlineStreamingBridge) ((PolarOnlineStreamingBridge) dev).resetBackoffForBluetoothStateOn();
        }
        if (!isSearchingForNewRemoteDevices() && !isSearchingForARemoteDevice()) startSearchForPairedDevices();
    }

    private static boolean isMainLooperAvailable() {
        try { return Looper.getMainLooper() != null; } catch (Throwable ignored) { return false; }
    }

    private void runOnDbExecutor(@Nonnull Runnable task) {
        if (mIsShutDown) return;
        try { mDbExecutor.execute(task); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    private void runOnMainExecutor(@Nonnull Runnable task) {
        if (mIsShutDown) return;
        mMainExecutor.execute(() -> { if (!mIsShutDown) task.run(); });
    }

    public void createVerticalSpeedAndSlopeDevice() {
        mVerticalSpeedAndSlopeDevice = new VerticalSpeedAndSlopeDevice(mContext, mSensorManager);
    }

    public void createCyclingPowerMetricsDevice() {
        mCyclingPowerMetricsDevice = new CyclingPowerMetricsDevice(mContext, mSensorManager);
    }

    public CyclingPowerMetricsDevice getCyclingPowerMetricsDevice() {
        return mCyclingPowerMetricsDevice;
    }

    private static final long RR_SOURCE_STALE_TIMEOUT_MS = 5000L;
    private static final int RR_PRIORITY_ECG = 0;
    private static final int RR_PRIORITY_ANT = 1;
    private static final int RR_PRIORITY_PPG = 2;
    private static final int RR_PRIORITY_OTHER = 3;

    private final List<RrBeatListener> mRrBeatListeners = new CopyOnWriteArrayList<>();
    private final Object mRrArbitrationLock = new Object();
    private final Map<RrBeatSource, RrBeatListener> mRrSourceRelayListeners = new ConcurrentHashMap<>();
    private final Map<RrBeatSource, Integer> mRrSourcePriorityCache = new ConcurrentHashMap<>();
    private RrBeatSource mActivePrimaryRrSource = null;
    private long mLastPrimaryRrBeatWallMs = 0L;
    private long mLastForwardedRrTimestampMs = 0L;
    private LongSupplier mRrClockMs = System::currentTimeMillis;

    public void createHrvMetricsDevice() {
        mHrvMetricsDevice = new HRVMetricsDevice(mContext, mSensorManager);
        for (MyRemoteDevice remote : mMyRemoteDevices.values()) {
            attachIfRrBeatSource(remote);
        }
    }

    public void addRrBeatListener(RrBeatListener listener) {
        if (listener != null && !mRrBeatListeners.contains(listener)) {
            mRrBeatListeners.add(listener);
            for (MyRemoteDevice remote : mMyRemoteDevices.values()) {
                attachIfRrBeatSource(remote);
            }
        }
    }

    public void removeRrBeatListener(RrBeatListener listener) {
        if (listener != null) {
            mRrBeatListeners.remove(listener);
        }
    }

    private int getRrSourcePriority(@Nonnull RrBeatSource source) {
        if (source instanceof BTLEHeartRateDevice) {
            BTLEHeartRateDevice btleDevice = (BTLEHeartRateDevice) source;
            String name = btleDevice.getName();
            String manufacturer = btleDevice.getManufacturerName();
            boolean isOpticalPolar = PolarOfflineGattCoordinator.isPolarVeritySenseDevice(
                    mContext,
                    name != null ? name : "",
                    manufacturer != null ? manufacturer : "",
                    btleDevice.getAddress()
            );
            return isOpticalPolar ? RR_PRIORITY_PPG : RR_PRIORITY_ECG;
        }
        if (source instanceof PolarOnlineStreamingBridge) {
            return ((PolarOnlineStreamingBridge) source).isVeritySense()
                    ? RR_PRIORITY_PPG
                    : RR_PRIORITY_ECG;
        }
        if (source instanceof ANTHeartRateDevice) {
            return RR_PRIORITY_ANT;
        }
        return RR_PRIORITY_OTHER;
    }

    private int getCachedRrSourcePriority(@Nonnull RrBeatSource source) {
        Integer cached = mRrSourcePriorityCache.get(source);
        if (cached != null) {
            return cached;
        }
        int resolved = getRrSourcePriority(source);
        mRrSourcePriorityCache.put(source, resolved);
        return resolved;
    }

    private void attachIfRrBeatSource(@Nullable Object candidate) {
        if (!(candidate instanceof RrBeatSource)) {
            return;
        }
        RrBeatSource source = (RrBeatSource) candidate;
        RrBeatListener relay = mRrSourceRelayListeners.computeIfAbsent(source, s -> {
            RrBeatListener created = event -> onArbitratedRrBeat(s, event);
            s.addRrBeatListener(created);
            return created;
        });
        if (relay == null) {
            return;
        }
    }

    private void detachIfRrBeatSource(@Nullable Object candidate) {
        if (!(candidate instanceof RrBeatSource)) {
            return;
        }
        RrBeatSource source = (RrBeatSource) candidate;
        RrBeatListener relay = mRrSourceRelayListeners.remove(source);
        if (relay != null) {
            source.removeRrBeatListener(relay);
        }
        synchronized (mRrArbitrationLock) {
            mRrSourcePriorityCache.remove(source);
            if (mActivePrimaryRrSource == source) {
                mActivePrimaryRrSource = null;
                mLastPrimaryRrBeatWallMs = 0L;
            }
        }
    }

    private void onArbitratedRrBeat(@Nonnull RrBeatSource source, @Nonnull RrBeatEvent event) {
        RrBeatEvent eventToForward = null;
        synchronized (mRrArbitrationLock) {
            if (!mRrSourceRelayListeners.containsKey(source)) {
                return;
            }
            long nowMs = mRrClockMs.getAsLong();
            boolean isPrimary = source == mActivePrimaryRrSource;
            boolean noPrimary = mActivePrimaryRrSource == null
                    || !mRrSourceRelayListeners.containsKey(mActivePrimaryRrSource);
            boolean primaryStale = !isPrimary
                    && !noPrimary
                    && (nowMs - mLastPrimaryRrBeatWallMs) > RR_SOURCE_STALE_TIMEOUT_MS;
            boolean higherPriority = !isPrimary
                    && !noPrimary
                    && !primaryStale
                    && getCachedRrSourcePriority(source) < getCachedRrSourcePriority(mActivePrimaryRrSource);

            if (isPrimary || noPrimary || primaryStale || higherPriority) {
                mActivePrimaryRrSource = source;
                mLastPrimaryRrBeatWallMs = nowMs;
                long monotonicTs = Math.max(event.getBeatTimestampMs(), mLastForwardedRrTimestampMs);
                mLastForwardedRrTimestampMs = monotonicTs;
                eventToForward = (monotonicTs == event.getBeatTimestampMs())
                        ? event
                        : event.copy(
                                monotonicTs,
                                event.getRrMs(),
                                event.getRawCounter(),
                                event.getProtocol(),
                                event.getGapBeats(),
                                event.getArtifactFlag()
                        );
            }
        }
        if (eventToForward != null) {
            HRVMetricsDevice hrvDevice = mHrvMetricsDevice;
            if (hrvDevice != null) {
                hrvDevice.onRrBeat(eventToForward);
            }
            for (RrBeatListener listener : mRrBeatListeners) {
                try {
                    listener.onRrBeat(eventToForward);
                } catch (Exception e) {
                    Log.e(TAG, "Error forwarding arbitrated RrBeatEvent", e);
                }
            }
        }
    }

    @VisibleForTesting
    public void registerRrBeatSourceForTesting(@Nonnull RrBeatSource source) {
        attachIfRrBeatSource(source);
    }

    @VisibleForTesting
    public void unregisterRrBeatSourceForTesting(@Nonnull RrBeatSource source) {
        detachIfRrBeatSource(source);
    }

    @VisibleForTesting
    public void setRrClockForTesting(@Nonnull LongSupplier clockMs) {
        synchronized (mRrArbitrationLock) {
            mRrClockMs = clockMs;
        }
    }

    @VisibleForTesting
    @Nullable
    public RrBeatSource getActivePrimaryRrSourceForTesting() {
        synchronized (mRrArbitrationLock) {
            return mActivePrimaryRrSource;
        }
    }

    public HRVMetricsDevice getHrvMetricsDevice() {
        return mHrvMetricsDevice;
    }

    public ClockDevice getClockDevice() {
        return mClockDevice;
    }

    public void addClockTickListener(@Nullable ClockTickListener listener) {
        ClockDevice clockDevice = mClockDevice;
        if (clockDevice != null && listener != null) {
            clockDevice.addClockTickListener(listener);
        }
    }

    public void removeClockTickListener(@Nullable ClockTickListener listener) {
        ClockDevice clockDevice = mClockDevice;
        if (clockDevice != null && listener != null) {
            clockDevice.removeClockTickListener(listener);
        }
    }

    public BatteryDevice getBatteryDevice() {
        return mBatteryDevice;
    }

    /**
     * Lazily checks and initializes GPS and Google Fused location devices if they
     * are currently null, paired in database, and ACCESS_FINE_LOCATION permission
     * has now been granted, or re-registers update listeners if already instantiated (REQ-PRI-004, ATT-2357, REQ-TRK-017, ATT-3045).
     */
    public void checkOrInitializeLocationDevices() {
        runOnDbExecutor(() -> {
            if (mIsShutDown) return;
            final boolean gpsPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getSpeedAndLocationGPSDeviceId());
            final boolean fusedPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getSpeedAndLocationGoogleFusedDeviceId());
            final boolean attFusedPaired = mDeviceRegistry.isPaired(mDeviceRegistry.getAttFusedDeviceId());
            runOnMainExecutor(() -> applyLocationDeviceInitialization(gpsPaired, fusedPaired, attFusedPaired));
        });
    }

    @FunctionalInterface
    private interface LocationDeviceCreator<T extends SpeedAndLocationDevice> { T create(); }

    /** Reconciles creation, re-registration, or teardown for a smartphone location device. */
    private <T extends SpeedAndLocationDevice> T reconcileLocationDevice(
            @Nullable T current, boolean paired, boolean shutdownIfUnpaired,
            java.util.function.BooleanSupplier canCreate, String label, LocationDeviceCreator<T> creator) {
        if (!paired) {
            if (shutdownIfUnpaired && current != null) { current.shutDown(); return null; }
            return current;
        }
        if (current != null) { current.checkOrReRegisterLocationUpdates(); return current; }
        if (!canCreate.getAsBoolean()) return null;
        try { T created = creator.create(); applyIndoorMode(created); return created; }
        catch (Exception e) { Log.w(TAG, "Could not initialize " + label + " location device: " + e.getMessage()); return null; }
    }

    private synchronized void applyLocationDeviceInitialization(boolean gpsPaired, boolean fusedPaired, boolean attFusedPaired) {
        if (gpsPaired) applyLocationDeviceState(DeviceType.SPEED_AND_LOCATION_GPS, true, false, false);
        if (fusedPaired) applyLocationDeviceState(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED, true, false, true);
        if (attFusedPaired) applyLocationDeviceState(DeviceType.ATT_FUSED, true, false, false);
    }

    public boolean isSearchingForARemoteDevice() {
        return cMyRemoteDeviceCurrentlySearchingFor != null;
    }

    public boolean isSearchingForNewRemoteDevices() {
        return mAntAsyncSearchEngine != null || mBTSearchForNewDevicesEngine != null;
    }

    public DeviceType getNewRemoteDeviceTypeCurrentlySearchingFor() {
        ANTSearchForNewDevicesEngineMultiDeviceSearch antEngine = mAntAsyncSearchEngine;
        if (antEngine != null) {
            return antEngine.getDeviceType();
        }
        BTSearchForNewDevicesEngine btEngine = mBTSearchForNewDevicesEngine;
        if (btEngine != null) {
            return btEngine.getDeviceType();
        }
        return null;
    }

    public void shutDown() {
        if (DEBUG) Log.d(TAG, "shutDown()");
        final List<MyDevice> devicesToShutDown = new ArrayList<>();
        synchronized (mRemoteDeviceLifecycleLock) {
            mIsShutDown = true;
            for (MyDevice d : new MyDevice[]{mClockDevice, mBatteryDevice, mVerticalSpeedAndSlopeDevice, mCyclingPowerMetricsDevice, mHrvMetricsDevice}) {
                if (d != null) devicesToShutDown.add(d);
            }
            devicesToShutDown.addAll(mMyRemoteDevices.values());
            mMyRemoteDevices.clear();
            synchronized (mSearchQueue) {
                cMyRemoteDeviceCurrentlySearchingFor = null;
                mActiveSearchDeviceTypeFilter = null;
                mSearchQueue.clear();
                mMyRemoteDeviceTries.clear();
            }
            mNewlyFoundDevices.clear();
        }
        final List<MyDevice> locationDevicesToShutDown = new ArrayList<>(3);
        synchronized (this) {
            if (mSpeedAndLocationDevice_GPS != null) { locationDevicesToShutDown.add(mSpeedAndLocationDevice_GPS); mSpeedAndLocationDevice_GPS = null; }
            if (mSpeedAndLocationDevice_GoogleFused != null) { locationDevicesToShutDown.add(mSpeedAndLocationDevice_GoogleFused); mSpeedAndLocationDevice_GoogleFused = null; }
            if (mAttFusedDevice != null) { locationDevicesToShutDown.add(mAttFusedDevice); mAttFusedDevice = null; }
        }
        // Non-blocking shutdownNow() is required here; ExecutorService.close() (JDK 19+/API 35+) blocks on termination.
        @SuppressWarnings("PMD.CloseResource")
        ExecutorService ownedExec = mOwnedDbExecutor;
        mOwnedDbExecutor = null;
        if (ownedExec != null && !ownedExec.isShutdown()) ownedExec.shutdownNow();
        if (mPeriodicRetryCoordinator != null) mPeriodicRetryCoordinator.shutDown();
        if (mBluetoothStateMonitor != null) mBluetoothStateMonitor.unregister();
        if (mAntUsbAttachMonitor != null) mAntUsbAttachMonitor.shutDown();
        BleScanCoordinator.endPairedSearchSession();
        mPendingTeardownDeviceIds.clear();

        stopSearchForNewRemoteDevices();
        for (MyDevice myDevice : devicesToShutDown) myDevice.shutDown();
        for (MyDevice locDevice : locationDevicesToShutDown) locDevice.shutDown();

        for (RrBeatSource source : new ArrayList<>(mRrSourceRelayListeners.keySet())) {
            detachIfRrBeatSource(source);
        }
        synchronized (mRrArbitrationLock) {
            mRrSourcePriorityCache.clear();
            mActivePrimaryRrSource = null;
            mLastPrimaryRrBeatWallMs = 0L;
            mLastForwardedRrTimestampMs = 0L;
        }

        mClockDevice = null;
        mBatteryDevice = null;
        mVerticalSpeedAndSlopeDevice = null;
        mCyclingPowerMetricsDevice = null;
        mHrvMetricsDevice = null;

        LifecycleUtils.safeUnregisterReceiver(mContext, mPairingChangedReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mPolarLiveImuChangedReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mSearchingStoppedForOneReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mStartSearchingForNewDevicesReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mStopSearchingForNewDevicesReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mTrackingStateChangedReceiver, TAG);
    }

    private void pairingChanged(long deviceId, boolean paired) {
        runOnDbExecutor(() -> {
            if (mIsShutDown) return;
            DeviceType locationType = resolveSmartphoneLocationType(deviceId);
            if (locationType != null) {
                runOnMainExecutor(() -> applyLocationDeviceState(locationType, paired, true, false));
                return;
            }
            if (mMyRemoteDevices.containsKey(deviceId)) {
                if (!paired) removeAndStopRemoteDevice(deviceId);
            } else if (!paired) {
                PolarOfflineGattCoordinator.forceDisconnectDevice(mContext, mDeviceRegistry.getBluetoothMACAddress(deviceId), null);
            } else {
                if (hasReachedFreeTierExternalQuota("pairingChanged()", " for device " + deviceId)) {
                    return;
                }
                MyRemoteDevice myRemoteDevice = createRemoteDevice(deviceId);
                if (myRemoteDevice != null) {
                    boolean active;
                    synchronized (mRemoteDeviceLifecycleLock) {
                        active = !mIsShutDown && mMyRemoteDevices.get(deviceId) == myRemoteDevice;
                        if (active) synchronized (mSearchQueue) {
                            mMyRemoteDeviceTries.put(myRemoteDevice, Math.max(1, TrainingApplication.getNumberOfSearchTries()));
                        }
                    }
                    if (active && !mIsShutDown && !isSearchingForARemoteDevice()) {
                        searchForNextRemoteDevice();
                    }
                }
            }
        });
    }

    @Nullable
    private DeviceType resolveSmartphoneLocationType(long deviceId) {
        if (deviceId == mDeviceRegistry.getSpeedAndLocationGPSDeviceId()) return DeviceType.SPEED_AND_LOCATION_GPS;
        if (deviceId == mDeviceRegistry.getSpeedAndLocationGoogleFusedDeviceId()) return DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED;
        if (deviceId == mDeviceRegistry.getAttFusedDeviceId()) return DeviceType.ATT_FUSED;
        return null;
    }

    private synchronized void applyLocationDeviceState(
            DeviceType locationType, boolean paired, boolean shutdownIfUnpaired, boolean checkPlayServices) {
        if (mIsShutDown) return;
        switch (locationType) {
            case SPEED_AND_LOCATION_GPS:
                mSpeedAndLocationDevice_GPS = reconcileLocationDevice(mSpeedAndLocationDevice_GPS, paired, shutdownIfUnpaired,
                        () -> TrainingApplication.havePermission(Manifest.permission.ACCESS_FINE_LOCATION)
                                && isProviderAvailableSafely((LocationManager) mContext.getSystemService(Context.LOCATION_SERVICE), LocationManager.GPS_PROVIDER),
                        "GPS", () -> new SpeedAndLocationDevice_GPS(mContext, mSensorManager));
                break;
            case SPEED_AND_LOCATION_GOOGLE_FUSED:
                mSpeedAndLocationDevice_GoogleFused = reconcileLocationDevice(mSpeedAndLocationDevice_GoogleFused, paired, shutdownIfUnpaired,
                        () -> !com.atrainingtracker.BuildConfig.IS_OPEN_SOURCE_BUILD && TrainingApplication.havePermission(Manifest.permission.ACCESS_FINE_LOCATION)
                                && (!checkPlayServices || GooglePlayServicesUtil.isGooglePlayServicesAvailable(mContext) == ConnectionResult.SUCCESS),
                        "Google Fused", () -> new SpeedAndLocationDevice_GoogleFused(mContext, mSensorManager));
                break;
            case ATT_FUSED:
                mAttFusedDevice = reconcileLocationDevice(mAttFusedDevice, paired, shutdownIfUnpaired, () -> true,
                        "ATT Fused", () -> new AttFusedDevice(mContext, mSensorManager));
                break;
            default:
                break;
        }
    }

    protected void searchForNextRemoteDevice() {
        if (DEBUG) Log.d(TAG, "searchForNextRemoteDevice");
        final MyRemoteDevice deviceToStart; final boolean queueExhausted;
        List<MyRemoteDevice> absentAntToShutDown = null;
        synchronized (mSearchQueue) {
            if (mIsShutDown || cMyRemoteDeviceCurrentlySearchingFor != null) return;
            MyRemoteDevice selected = null; boolean exhausted = false;
            while (true) {
                MyRemoteDevice next = mSearchQueue.pollFirst();
                cMyRemoteDeviceCurrentlySearchingFor = next;
                if (next == null) { mActiveSearchDeviceTypeFilter = null; exhausted = true; break; }
                else if (next.isSearching()) { Log.d(TAG, "BUG: should start searching for an already searching device"); break; }
                else if (next.isReceivingData()) { continue; }
                else if (next.getProtocol() == Protocol.ANT_PLUS && AntAdapterAvailabilityTracker.isAdapterAbsent()) {
                    absentAntToShutDown = getPeriodicRetryCoordinator().evictAbsentAntDeviceInLock(next, mMyRemoteDevices, mMyRemoteDeviceTries, absentAntToShutDown);
                    continue;
                }
                BSportType bSportType = mBanalService.getUserSelectedBSportType();
                if (!TrainingApplication.searchOnlyForSportSpecificDevices()
                        || bSportType == null || bSportType == UNKNOWN
                        || next.getDeviceType().getSportType() == UNKNOWN
                        || bSportType == next.getDeviceType().getSportType()) {
                    if (DEBUG) Log.i(TAG, "starting to search for the device at the head of the queue");
                    selected = next;
                    break;
                }
                if (DEBUG) Log.i(TAG, "Device type at the head of the search queue does not fit to the user selected sport type => this device will be ignored");
            }
            deviceToStart = selected; queueExhausted = exhausted;
        }
        getPeriodicRetryCoordinator().tearDownEvictedDevices(absentAntToShutDown, this::detachIfRrBeatSource);
        if (mIsShutDown) return;
        if (deviceToStart != null) {
            deviceToStart.getName();
            runOnMainExecutor(() -> {
                synchronized (mSearchQueue) {
                    if (mIsShutDown || cMyRemoteDeviceCurrentlySearchingFor != deviceToStart) return;
                }
                deviceToStart.startSearching();
            });
        } else if (queueExhausted) {
            BleScanCoordinator.endPairedSearchSession();
            mContext.sendBroadcast(new Intent(BANALService.SEARCHING_FINISHED_FOR_ALL_INTENT)
                    .setPackage(mContext.getPackageName()));
        }
    }

    public MyRemoteDevice getCurrentlySearchingForRemoteDevice() {
        synchronized (mSearchQueue) {
            return cMyRemoteDeviceCurrentlySearchingFor;
        }
    }

    @Nullable
    public String getNameOfSearchingDevice() {
        synchronized (mSearchQueue) {
            MyRemoteDevice current = cMyRemoteDeviceCurrentlySearchingFor;
            return current == null ? null : current.getName();
        }
    }

    public void startSearchForPairedDevices() {
        startSearchForPairedDevices(null);
    }

    /** Starts or reprioritizes paired-device search, optionally scoped to {@code filterDeviceType} ({@code REQ-CON-076}). */
    public void startSearchForPairedDevices(@Nullable DeviceType filterDeviceType) {
        runOnDbExecutor(() -> executeSearchPlanOnDbThread(filterDeviceType, false));
    }

    /** Recovers session-lost MIA sensors on auto-pause finish without searching never-connected home devices ({@code REQ-CON-052.2.4}). */
    void recoverSessionLostMiaDevices() {
        if (mIsShutDown) return;
        BSportType userSport = mBanalService != null ? mBanalService.getUserSelectedBSportType() : null;
        if (PairedDeviceSearchQueuePlanner.hasSessionLostMiaDevice(
                mMyRemoteDevices.values(), AntAdapterAvailabilityTracker.isAdapterAbsent(),
                userSport, TrainingApplication.searchOnlyForSportSpecificDevices())) {
            runOnDbExecutor(() -> executeSearchPlanOnDbThread(null, true));
        }
    }

    private void executeSearchPlanOnDbThread(@Nullable DeviceType filterDeviceType, boolean miaOnly) {
        if (mIsShutDown) return;
        if (DEBUG) Log.i(TAG, "executeSearchPlanOnDbThread(" + filterDeviceType + ", miaOnly=" + miaOnly + ")");
        if (!miaOnly) {
            getPeriodicRetryCoordinator().cancelPendingForSearch(filterDeviceType, mMyRemoteDevices.values());
            if (!AntAdapterAvailabilityTracker.isAdapterAbsent()) createPairedRemoteDevices(Protocol.ANT_PLUS, filterDeviceType);
            createPairedRemoteDevices(Protocol.BLUETOOTH_LE, filterDeviceType);
        }
        final TrackingMode mode = TrainingApplication.getTrackingMode();
        final BSportType userSport = mBanalService != null ? mBanalService.getUserSelectedBSportType() : null;
        final boolean sportSpecific = TrainingApplication.searchOnlyForSportSpecificDevices();
        final int searchTries = Math.max(1, TrainingApplication.getNumberOfSearchTries());
        final PairedDeviceSearchQueuePlanner.PlanResult plan;
        synchronized (mRemoteDeviceLifecycleLock) {
            if (mIsShutDown) return;
            synchronized (mSearchQueue) {
                plan = miaOnly
                        ? PairedDeviceSearchQueuePlanner.planMiaRecovery(cMyRemoteDeviceCurrentlySearchingFor, mActiveSearchDeviceTypeFilter, mMyRemoteDevices.values(), mSearchQueue, mMyRemoteDeviceTries, AntAdapterAvailabilityTracker.isAdapterAbsent(), searchTries, userSport, sportSpecific)
                        : PairedDeviceSearchQueuePlanner.planSearchQueue(cMyRemoteDeviceCurrentlySearchingFor, mActiveSearchDeviceTypeFilter, new ArrayList<>(mMyRemoteDevices.values()), mMyRemoteDevices, mSearchQueue, mMyRemoteDeviceTries, filterDeviceType, mode == TrackingMode.TRACKING || mode == TrackingMode.PAUSED, isFreeTierQuotaRestricted(), SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES, searchTries);
                mActiveSearchDeviceTypeFilter = plan.getNextActiveFilter();
            }
        }
        getPeriodicRetryCoordinator().applyPostPlanCleanup(plan.getDeviceIdsToCancelRetry(), plan.getDevicesToShutDown(), this::detachIfRrBeatSource);
        if (mIsShutDown) return;
        if (plan.getShouldStartNewCycle() || plan.getShouldRefreshBleSession()) {
            BleScanCoordinator.beginPairedSearchSessionForDevices(mContext, plan.getBleSessionDevices(), userSport, sportSpecific, mSdkInt);
        }
        if (plan.getShouldStartNewCycle()) {
            mContext.sendBroadcast(new Intent(BANALService.SEARCHING_STARTED_FOR_ALL_INTENT).setPackage(mContext.getPackageName()));
            searchForNextRemoteDevice();
        }
    }

    @Nonnull
    public BSportType getSportType() {
        if (DEBUG) Log.d(TAG, "getSportType");

        BSportType sportType = BSportType.UNKNOWN;

        for (MyRemoteDevice remoteDevice : getRemoteDeviceList()) {
            if (remoteDevice.isReceivingData()) {
                sportType = sportType.or(remoteDevice.getDeviceType().getSportType());
            }
        }

        if (DEBUG) Log.d(TAG, "getSportType: returning " + sportType);

        return sportType;
    }

    public String getMainSensorStringValue(long deviceId) {
        MyRemoteDevice remoteDevice = mMyRemoteDevices.get(deviceId);
        return (remoteDevice == null) ? getStringSafely(R.string.NoData, "No Data") : remoteDevice.getMainSensorStringValue();
    }

    public List<MyRemoteDevice> getActiveRemoteDevices() {
        List<MyRemoteDevice> result = new LinkedList<>();

        for (MyRemoteDevice remoteDevice : getRemoteDeviceList()) {
            if (remoteDevice.isReceivingData()) {
                result.add(remoteDevice);
            }
        }

        return result;
    }

    public List<SpeedAndLocationDevice> getActiveSpeedAndLocationDevices() {
        List<SpeedAndLocationDevice> result = new LinkedList<>();

        SpeedAndLocationDevice gps = mSpeedAndLocationDevice_GPS;
        if (gps != null) {
            result.add(gps);
        }

        SpeedAndLocationDevice fused = mSpeedAndLocationDevice_GoogleFused;
        if (fused != null) {
            result.add(fused);
        }

        SpeedAndLocationDevice attFused = mAttFusedDevice;
        if (attFused != null) {
            result.add(attFused);
        }

        return result;
    }

    public SpeedAndLocationDevice getSpeedAndLocationDevice_GPS() {
        return mSpeedAndLocationDevice_GPS;
    }

    public SpeedAndLocationDevice getSpeedAndLocationDevice_GoogleFused() {
        return mSpeedAndLocationDevice_GoogleFused;
    }

    /** Returns the unified 3D ATT-Fused device when paired, or {@code null} ({@code REQ-FIL-065.3}). */
    @Nullable
    public AttFusedDevice getAttFusedDevice() {
        return mAttFusedDevice;
    }

    /**
     * REQ-TRK-077.1: Sets indoor workout mode on DeviceManager and forwards to all active
     * SpeedAndLocationDevice instances. Newly created SpeedAndLocationDevices also inherit this setting.
     */
    public synchronized void setIndoorMode(boolean indoorMode) {
        mIsIndoorMode = indoorMode;
        for (SpeedAndLocationDevice device : getActiveSpeedAndLocationDevices()) {
            if (device != null) {
                device.setIndoorMode(indoorMode);
            }
        }
    }

    /**
     * REQ-TRK-077.1: Returns whether indoor mode is active on DeviceManager.
     */
    public synchronized boolean isIndoorMode() {
        return mIsIndoorMode;
    }

    private void applyIndoorMode(SpeedAndLocationDevice device) {
        if (device != null && mIsIndoorMode) {
            device.setIndoorMode(true);
        }
    }

    public List<MyDevice> getActiveDevicesIncludingSpeedAndLocationDevices() {
        List<MyDevice> result = new LinkedList<>();

        result.addAll(getActiveRemoteDevices());
        result.addAll(getActiveSpeedAndLocationDevices());

        return result;
    }

    public boolean calibrateAltimeter(double referenceAltitude) {
        AttFusedDevice attFusedDevice = mAttFusedDevice;
        if (attFusedDevice != null) {
            return attFusedDevice.calibrateAltimeter(referenceAltitude);
        }
        return false;
    }

    public boolean isAltimeterCalibrated() {
        AttFusedDevice attFusedDevice = mAttFusedDevice;
        return attFusedDevice != null && attFusedDevice.isAltimeterCalibrated();
    }

    @Nullable
    public Double getCurrentDemAltitude(double latitude, double longitude) {
        AttFusedDevice attFusedDevice = mAttFusedDevice;
        return attFusedDevice != null ? attFusedDevice.getCurrentDemAltitude(latitude, longitude) : null;
    }

    public List<Long> getIdsOfNewlyFoundDevices() {
        if (DEBUG) Log.i(TAG, "getIdsOfNewlyFoundDevices: " + mNewlyFoundDevices.size() + " devices found");
        return new ArrayList<>(mNewlyFoundDevices);
    }

    public List<Long> getDatabaseIdsOfActiveRemoteDevices() {
        List<Long> result = new LinkedList<Long>();

        for (MyRemoteDevice remoteDevice : getRemoteDeviceList()) {
            if (remoteDevice.isReceivingData()) {
                result.add(remoteDevice.getDeviceId());
            }
        }

        return result;
    }

    public LinkedList<MyRemoteDevice> getRemoteDeviceList() {
        if (DEBUG) Log.d(TAG, "getRemoteDeviceList: " + mMyRemoteDevices);
        if (mMyRemoteDevices != null) {
            return new LinkedList<>(mMyRemoteDevices.values());
        }
        else {
            return new LinkedList<>();
        }
    }

    @Nullable
    public MyBTLEDevice getBtleDeviceByAddress(@Nullable String address) {
        if (address == null) {
            return null;
        }
        for (MyRemoteDevice dev : getRemoteDeviceList()) {
            if (dev instanceof MyBTLEDevice) {
                MyBTLEDevice btleDev = (MyBTLEDevice) dev;
                if (address.equalsIgnoreCase(btleDev.getAddress())) {
                    return btleDev;
                }
            }
        }
        return null;
    }

    // TODO: not the best solution/approach
    protected List<MyDevice> getMyDeviceList() {
        if (DEBUG) Log.d(TAG, "getMyDeviceList");

        List<MyDevice> myDeviceList = new ArrayList<>();
        MyDevice[] localDevices = {
                mClockDevice, mBatteryDevice, mSpeedAndLocationDevice_GPS,
                mSpeedAndLocationDevice_GoogleFused, mAttFusedDevice,
                mVerticalSpeedAndSlopeDevice,
                mCyclingPowerMetricsDevice, mHrvMetricsDevice
        };
        for (MyDevice d : localDevices) {
            if (d != null) myDeviceList.add(d);
        }
        myDeviceList.addAll(getRemoteDeviceList());
        return myDeviceList;
    }

    public MyDevice getMyDeviceById(long deviceId) {
        if (deviceId <= 0L) return null;
        for (MyDevice myDevice : getMyDeviceList()) {
            if (myDevice.getDeviceId() == deviceId) return myDevice;
        }
        return null;
    }

    public MyDevice getMyDeviceByName(String deviceName) {
        if (deviceName == null) {
            return null;
        }

        for (MyDevice myDevice : getMyDeviceList()) {
            if (deviceName.equals(myDevice.getName())) {
                return myDevice;
            }
        }

        return null;
    }

    public void newLap() {
        if (DEBUG) Log.i(TAG, "newLap()");

        for (MyDevice myDevice : getMyDeviceList()) {
            myDevice.newLap();
        }
    }

    public List<MySensor> getSensorList(SensorType sensorType) {
        List<MySensor> mySensorList = new LinkedList<MySensor>();

        for (MyDevice myDevice : getMyDeviceList()) {
            MySensor mySensor = myDevice.getSensor(sensorType);
            if (mySensor != null) {
                mySensorList.add(mySensor);
            }
        }

        return mySensorList;
    }

    public List<MyAccumulatorSensor> getAccumulatorSensorList(SensorType sensorType) {
        List<MyAccumulatorSensor> myAccumulatorSensorList = new LinkedList<MyAccumulatorSensor>();

        for (MyDevice myDevice : getMyDeviceList()) {
            MySensor mySensor = myDevice.getSensor(sensorType);
            if (mySensor != null && mySensor instanceof MyAccumulatorSensor) {
                myAccumulatorSensorList.add((MyAccumulatorSensor) mySensor);
            }
        }

        return myAccumulatorSensorList;
    }

    /** Handles live Polar IMU/PPI toggles via ordered teardown and recreation ({@code REQ-CON-050.1}, {@code REQ-SET-155.4}). */
    private void polarLiveImuChanged(final long deviceId) {
        if (mIsShutDown || deviceId <= 0) return;
        runOnDbExecutor(() -> {
            if (mIsShutDown || !mDeviceRegistry.isPaired(deviceId)) return;
            if (mDeviceRegistry.getProtocol(deviceId) != Protocol.BLUETOOTH_LE || mDeviceRegistry.getDeviceType(deviceId) != DeviceType.HRM) return;
            String address = mDeviceRegistry.getBluetoothMACAddress(deviceId);
            boolean wantsBridge = mSdkInt >= Build.VERSION_CODES.TIRAMISU && mDeviceRegistry.isPolarLiveImuBridgeEligible(deviceId, address);
            boolean liveImu = mDeviceRegistry.isPolarLiveImuEnabled(deviceId);
            boolean ppi = mDeviceRegistry.isPolarPpiEnabled(deviceId);
            if (wantsBridge && !liveImu && !ppi) liveImu = true;
            MyRemoteDevice current = mMyRemoteDevices.get(deviceId);
            if (current != null && !mPendingTeardownDeviceIds.contains(deviceId)) {
                boolean alreadyMatching = wantsBridge
                        ? (current instanceof PolarOnlineStreamingBridge && ((PolarOnlineStreamingBridge) current).matchesStreamConfig(liveImu, ppi))
                        : (current instanceof BTLEHeartRateDevice);
                if (alreadyMatching) return;
            }
            if (!mPendingTeardownDeviceIds.add(deviceId)) return;
            if (current != null) removeAndStopRemoteDevice(deviceId, () -> onLiveImuTeardownComplete(deviceId));
            else onLiveImuTeardownComplete(deviceId);
        });
    }

    private void onLiveImuTeardownComplete(long deviceId) {
        runOnDbExecutor(() -> {
            try {
                if (mIsShutDown || !mDeviceRegistry.isPaired(deviceId) || mMyRemoteDevices.containsKey(deviceId)) return;
                MyRemoteDevice replacement = createRemoteDevice(deviceId);
                if (replacement != null && !mIsShutDown) {
                    mMyRemoteDeviceTries.put(replacement, Math.max(1, TrainingApplication.getNumberOfSearchTries()));
                    if (!isSearchingForARemoteDevice()) searchForNextRemoteDevice();
                }
            } finally {
                mPendingTeardownDeviceIds.remove(deviceId);
            }
        });
    }

    protected void removeAndStopRemoteDevice(long deviceId) {
        removeAndStopRemoteDevice(deviceId, null);
    }

    protected void removeAndStopRemoteDevice(long deviceId, @Nullable Runnable onTeardownComplete) {
        if (DEBUG) Log.d(TAG, "removeAndStopRemoteDevice(" + deviceId + ")");
        if (mPeriodicRetryCoordinator != null) mPeriodicRetryCoordinator.cancelDevice(deviceId);

        MyRemoteDevice myRemoteDevice = mMyRemoteDevices.remove(deviceId);
        if (myRemoteDevice != null) {
            detachIfRrBeatSource(myRemoteDevice);
            final boolean shouldSearchNext;
            synchronized (mSearchQueue) {
                mSearchQueue.remove(myRemoteDevice);
                if (cMyRemoteDeviceCurrentlySearchingFor == myRemoteDevice) {
                    cMyRemoteDeviceCurrentlySearchingFor = null;
                    shouldSearchNext = true;
                } else {
                    shouldSearchNext = false;
                }
            }
            if (shouldSearchNext) {
                searchForNextRemoteDevice();
            }
            mMyRemoteDeviceTries.remove(myRemoteDevice);
            myRemoteDevice.shutDown(onTeardownComplete);
        } else if (onTeardownComplete != null) {
            onTeardownComplete.run();
        }
    }

    public MyRemoteDevice createNewANTDevice(long deviceID, DeviceType deviceType, int antDeviceNumber) {
        if (mIsShutDown) return null;
        if (DEBUG) Log.d(TAG, "createNewANTDevice: " + deviceType.name());

        if (mMyRemoteDevices.containsKey(deviceID)) {
            if (DEBUG) Log.d(TAG, "device already created");
            return null;
        }

        MyANTDevice myANTDevice = null;
        MyRemoteDevice myRemoteDevice = null;

        switch (deviceType) {
            case HRM:
                if (DEBUG) Log.d(TAG, "create new HR device");
                myANTDevice = new ANTHeartRateDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case RUN_SPEED:
                if (DEBUG) Log.d(TAG, "create new RUN SPEED device");
                myANTDevice = new ANTRunSpeedDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case BIKE_SPEED:
                if (DEBUG) Log.d(TAG, "create new BIKE SPEED device");
                myANTDevice = new ANTBikeSpeedDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case BIKE_CADENCE:
                if (DEBUG) Log.d(TAG, "create new BIKE CADENCE device");
                myANTDevice = new ANTBikeCadenceDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case BIKE_SPEED_AND_CADENCE:
                if (DEBUG) Log.d(TAG, "creating combined BikeSpeedAndCadence device => speed and cadence");
                myANTDevice = new ANTBikeSpeedAndCadenceDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case BIKE_POWER:
                if (DEBUG) Log.d(TAG, "create new BIKE POWER device");
                myANTDevice = new ANTBikePowerDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case ENVIRONMENT:
                if (DEBUG) Log.d(TAG, "create new ENVIRONMENT device");
                myANTDevice = new ANTEnvironmentDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            case BIKE_RADAR:
                if (DEBUG) Log.d(TAG, "create new BIKE RADAR device");
                myRemoteDevice = new com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeRadarDevice(mContext, mSensorManager, deviceID, antDeviceNumber);
                break;
            default:
                if (DEBUG) Log.d(TAG, "ANT device not supported");
        }

        return registerCreatedRemoteDevice(deviceID, myANTDevice != null ? myANTDevice : myRemoteDevice);
    }

    @Nullable
    private MyRemoteDevice registerCreatedRemoteDevice(long deviceID, @Nullable MyRemoteDevice deviceToRegister) {
        if (deviceToRegister == null) return null;
        boolean rejected;
        synchronized (mRemoteDeviceLifecycleLock) {
            if (mIsShutDown) {
                rejected = true;
            } else {
                MyRemoteDevice existing = mMyRemoteDevices.putIfAbsent(deviceID, deviceToRegister);
                if (existing != null) {
                    rejected = true;
                } else {
                    attachIfRrBeatSource(deviceToRegister);
                    synchronized (mSearchQueue) {
                        if (!mSearchQueue.contains(deviceToRegister)) mSearchQueue.addFirst(deviceToRegister);
                    }
                    rejected = false;
                }
            }
        }
        if (rejected) {
            deviceToRegister.shutDown();
            return null;
        }
        return deviceToRegister;
    }

    @SuppressLint("NewApi")
    public MyRemoteDevice createNewBluetoothLEDevice(long deviceID, DeviceType deviceType, String address) {
        if (mIsShutDown) return null;
        if (DEBUG) Log.d(TAG, "createNewBluetoothDevice: " + deviceType.name());

        if (mMyRemoteDevices.containsKey(deviceID)) {
            if (DEBUG) Log.d(TAG, "device already created");
            return null;
        }

        MyBTLEDevice myBTLEDevice = null;
        MyRemoteDevice polarBridgeDevice = null;

        switch (deviceType) {
            case HRM:
                if (mSdkInt >= Build.VERSION_CODES.TIRAMISU && mDeviceRegistry.isPolarLiveImuBridgeEligible(deviceID, address)) {
                    boolean liveImu = mDeviceRegistry.isPolarLiveImuEnabled(deviceID);
                    boolean ppi = mDeviceRegistry.isPolarPpiEnabled(deviceID);
                    if (!liveImu && !ppi) liveImu = true;
                    polarBridgeDevice = new PolarOnlineStreamingBridge(mContext, mSensorManager, deviceID, address, liveImu, ppi);
                } else {
                    myBTLEDevice = new BTLEHeartRateDevice(mContext, mSensorManager, deviceID, address);
                }
                break;

            case RUN_SPEED:
                if (DEBUG) Log.d(TAG, "create new bluetooth run speed device");
                myBTLEDevice = new BTLERunSpeedDevice(mContext, mSensorManager, deviceID, address);
                break;

            case BIKE_SPEED:
                if (DEBUG) Log.i(TAG, "create new bluetooth bike speed device");
                myBTLEDevice = new BTLEBikeSpeedDevice(mContext, mSensorManager, deviceID, address);
                break;

            case BIKE_CADENCE:
                if (DEBUG) Log.i(TAG, "create new bluetooth bike cadence device");
                myBTLEDevice = new BTLEBikeCadenceDevice(mContext, mSensorManager, deviceID, address);
                break;

            case BIKE_SPEED_AND_CADENCE:
                if (DEBUG) Log.i(TAG, "create new bluetooth bike speed and cadence device");
                myBTLEDevice = new BTLEBikeSpeedAndCadenceDevice(mContext, mSensorManager, deviceID, address);
                break;

            case BIKE_POWER:
                if (DEBUG) Log.i(TAG, "create new bluetooth bike power device");
                myBTLEDevice = new BTLEBikePowerDevice(mContext, mSensorManager, deviceID, address);
                break;

            case BIKE_RADAR:
                if (DEBUG) Log.i(TAG, "create new bluetooth bike radar device");
                myBTLEDevice = new com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice(mContext, mSensorManager, deviceID, address);
                break;

            default:
                Log.i(TAG, "Bluetooth device not yet supported");
        }

        return registerCreatedRemoteDevice(deviceID, polarBridgeDevice != null ? polarBridgeDevice : myBTLEDevice);
    }

    // TODO: code is very similar to createPairedRemoteDevices, so the code might be merged?
    protected MyRemoteDevice createRemoteDevice(long deviceId) {
        if (mIsShutDown) return null;
        Protocol protocol = mDeviceRegistry.getProtocol(deviceId);
        DeviceType deviceType = mDeviceRegistry.getDeviceType(deviceId);
        MyRemoteDevice myRemoteDevice = null;

        if (protocol != null) {
            switch (protocol) {
                case ANT_PLUS:
                    AntAdapterAvailabilityTracker.reset();
                    myRemoteDevice = createNewANTDevice(deviceId, deviceType, mDeviceRegistry.getAntDeviceNumber(deviceId));
                    break;
                case BLUETOOTH_LE:
                    String address = mDeviceRegistry.getBluetoothMACAddress(deviceId);
                    myRemoteDevice = createNewBluetoothLEDevice(deviceId, deviceType, address);
                    break;
            }
        }

        return myRemoteDevice;
    }

    public void createPairedRemoteDevices(Protocol protocol) {
        createPairedRemoteDevices(protocol, null);
    }

    public void createPairedRemoteDevices(Protocol protocol, @Nullable DeviceType filterDeviceType) {
        if (mIsShutDown) return;
        if (DEBUG) Log.d(TAG, "createPairedRemoteDevices()");

        List<PairedRemoteDeviceRecord> pairedDevices = mDeviceRegistry.getPairedRemoteDeviceRecords(protocol);
        for (PairedRemoteDeviceRecord device : pairedDevices) {
            if (mIsShutDown) break;
            if (!device.isPaired()) continue;
            DeviceType deviceType = device.getDeviceType();
            if (deviceType == null || (filterDeviceType != null && deviceType != filterDeviceType)) continue;
            if (hasReachedFreeTierExternalQuota("createPairedRemoteDevices()", "", filterDeviceType)) break;
            long deviceID = device.getId();
            if (mMyRemoteDevices.containsKey(deviceID)) continue;
            switch (protocol) {
                case ANT_PLUS:
                    createNewANTDevice(deviceID, deviceType, device.getAntDeviceNumber());
                    break;
                case BLUETOOTH_LE:
                    createNewBluetoothLEDevice(deviceID, deviceType, device.getBtAddress());
                    break;
            }
        }
    }

    private boolean shouldAutoPairNewlyFoundDevice() {
        return !isFreeTierQuotaRestricted() || !mDeviceRegistry.hasPairedRemoteDevices();
    }

    private boolean hasReachedFreeTierExternalQuota(@Nullable String callerTag, @Nullable String suffix) {
        return hasReachedFreeTierExternalQuota(callerTag, suffix, null);
    }

    private boolean hasReachedFreeTierExternalQuota(
            @Nullable String callerTag, @Nullable String suffix, @Nullable DeviceType filterDeviceType) {
        if (!isFreeTierQuotaRestricted()) return false;
        int count;
        if (filterDeviceType == null) {
            count = mMyRemoteDevices.size();
        } else {
            count = 0;
            for (MyRemoteDevice dev : mMyRemoteDevices.values()) {
                if (dev.getDeviceType() == filterDeviceType || dev.isReceivingData()) count++;
            }
        }
        if (count < com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager.MAX_FREE_EXTERNAL_PAIRED_DEVICES) {
            return false;
        }
        if (callerTag != null) {
            Log.i(TAG, callerTag + ": Free tier external sensor quota reached (" + count + "), clamping connection" + (suffix != null ? suffix : ""));
        }
        return true;
    }

    @VisibleForTesting
    boolean isFreeTierQuotaRestricted() {
        try {
            com.atrainingtracker.trainingtracker.monetization.ProFeatureManager proManager =
                    com.atrainingtracker.trainingtracker.monetization.ProFeatureManager.getInstance(mContext);
            return !proManager.isProActive().getValue();
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to evaluate ProFeatureManager quota state ("
                    + e.getClass().getSimpleName() + "): " + e.getMessage());
            return false;
        }
    }

    public void startSearchForNewRemoteDevices(Protocol protocol, DeviceType deviceType) {
        if (DEBUG) Log.i(TAG, "startSearchForNewRemoteDevices");
        if (mIsShutDown || deviceType == DeviceType.ALL) return;
        mNewlyFoundDevices.clear();
        switch (protocol) {
            case ANT_PLUS:
                AntAdapterAvailabilityTracker.reset();
                ANTSearchForNewDevicesEngineMultiDeviceSearch prevAntEngine = mAntAsyncSearchEngine;
                if (prevAntEngine != null) prevAntEngine.stopAsyncSearch();
                ANTSearchForNewDevicesEngineMultiDeviceSearch newAntEngine = new ANTSearchForNewDevicesEngineMultiDeviceSearch(mContext, deviceType, mANTAsyncSearchEngineInterface);
                mAntAsyncSearchEngine = newAntEngine;
                if (mIsShutDown) { mAntAsyncSearchEngine = null; newAntEngine.stopAsyncSearch(); return; }
                newAntEngine.startAsyncSearch();
                break;
            case BLUETOOTH_LE:
                BTSearchForNewDevicesEngine prevBtEngine = mBTSearchForNewDevicesEngine;
                if (prevBtEngine != null) {
                    if (DEBUG) Log.i(TAG, "stopping previous asyncSearchEngine");
                    prevBtEngine.stopAsyncSearch();
                }
                BTSearchForNewDevicesEngine newBtEngine = new BTSearchForNewDevicesEngine(mContext, deviceType, mBTSearchInterface);
                mBTSearchForNewDevicesEngine = newBtEngine;
                if (mIsShutDown) { mBTSearchForNewDevicesEngine = null; newBtEngine.stopAsyncSearch(); return; }
                newBtEngine.startAsyncSearch();
                break;
        }
    }

    public void stopSearchForNewRemoteDevices() {
        if (DEBUG) Log.i(TAG, "stopSearchForNewRemoteDevices");

        Set<Long> newlyFoundSnapshot = new LinkedHashSet<>(mNewlyFoundDevices);
        mNewlyFoundDevices.clear();

        // ANT_PLUS:
        ANTSearchForNewDevicesEngineMultiDeviceSearch antEngine = mAntAsyncSearchEngine;
        mAntAsyncSearchEngine = null;
        if (antEngine != null) {
            antEngine.stopAsyncSearch();
        }

        // BLUETOOTH_LE:
        BTSearchForNewDevicesEngine btEngine = mBTSearchForNewDevicesEngine;
        mBTSearchForNewDevicesEngine = null;
        if (btEngine != null) {
            btEngine.stopAsyncSearch();
        }

        requeueStrandedNewlyFoundDevices(newlyFoundSnapshot);
    }

    /** Post-discovery safety net for stranded paired newly found sensors ({@code REQ-CON-068.3}, {@code REQ-SET-147.1}). */
    private void requeueStrandedNewlyFoundDevices(Set<Long> newlyFoundSnapshot) {
        if (mIsShutDown || newlyFoundSnapshot.isEmpty() || TrainingApplication.getTrackingMode() == TrackingMode.TRACKING) return;
        runOnDbExecutor(() -> {
            if (mIsShutDown || TrainingApplication.getTrackingMode() == TrackingMode.TRACKING) return;
            boolean queuedDuringActiveSearch = false;
            int tries = -1;
            for (Long deviceId : newlyFoundSnapshot) {
                if (mIsShutDown) return;
                if (deviceId == null || deviceId <= 0 || !mDeviceRegistry.isPaired(deviceId)) continue;
                MyRemoteDevice existing = mMyRemoteDevices.get(deviceId);
                if (existing != null && existing.isReceivingData()) continue;
                final boolean alreadyActiveOrQueued;
                final boolean idle;
                synchronized (mSearchQueue) {
                    alreadyActiveOrQueued = existing != null && (existing == cMyRemoteDeviceCurrentlySearchingFor || mSearchQueue.contains(existing));
                    idle = !isSearchingForARemoteDevice();
                }
                if (alreadyActiveOrQueued) continue;
                if (idle) {
                    startSearchForPairedDevices();
                    return;
                }
                if (tries < 0) tries = Math.max(1, TrainingApplication.getNumberOfSearchTries());
                if (existing == null) {
                    if (hasReachedFreeTierExternalQuota(null, null)) continue;
                    MyRemoteDevice recreated = createRemoteDevice(deviceId);
                    if (recreated != null) {
                        mMyRemoteDeviceTries.put(recreated, tries);
                        queuedDuringActiveSearch = true;
                    }
                } else {
                    synchronized (mSearchQueue) {
                        if (!existing.isReceivingData() && existing != cMyRemoteDeviceCurrentlySearchingFor && !mSearchQueue.contains(existing)) {
                            mMyRemoteDeviceTries.put(existing, tries);
                            mSearchQueue.addLast(existing);
                            queuedDuringActiveSearch = true;
                        }
                    }
                }
            }
            if (queuedDuringActiveSearch && !mIsShutDown && !isSearchingForARemoteDevice() && !mSearchQueue.isEmpty()) {
                searchForNextRemoteDevice();
            }
        });
    }

    /** Returns the active remote device matching {@code deviceId}, or {@code null} ({@code REQ-CON-083.3}). */
    @Nullable
    public MyRemoteDevice getRemoteDeviceById(long deviceId) {
        for (MyRemoteDevice d : getRemoteDeviceList()) { if (d != null && d.getDeviceId() == deviceId) return d; }
        return null;
    }

    protected void sendNewDeviceFoundBroadcast(long deviceId) {
        if (DEBUG) Log.i(TAG, "sendNewDeviceFountBroadcast");

        Intent intent = new Intent(BANALService.NEW_DEVICE_FOUND_INTENT)
                .putExtra(BANALService.DEVICE_ID, deviceId)
                .setPackage(mContext.getPackageName());
        mContext.sendBroadcast(intent);
    }

    private static boolean isProviderAvailableSafely(LocationManager locationManager, String provider) {
        if (locationManager == null || provider == null) {
            return false;
        }
        try {
            return locationManager.getProvider(provider) != null;
        } catch (IllegalArgumentException | SecurityException e) {
            Log.w(TAG, "Failed to query location provider " + provider + ": " + e.getMessage());
            return false;
        }
    }

}
