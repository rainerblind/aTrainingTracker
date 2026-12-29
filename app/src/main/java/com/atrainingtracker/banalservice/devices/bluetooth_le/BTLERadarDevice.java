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

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.radar.LaneState;
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState;
import com.atrainingtracker.banalservice.devices.radar.RadarHardwareCapabilityStore;
import com.atrainingtracker.banalservice.devices.radar.RadarLatchedSnapshot;
import com.atrainingtracker.banalservice.devices.radar.RadarLateralStabilizer;
import com.atrainingtracker.banalservice.devices.radar.RadarLightController;
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode;
import com.atrainingtracker.banalservice.devices.radar.RadarLightState;
import com.atrainingtracker.banalservice.devices.radar.RadarSource;
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository;
import com.atrainingtracker.banalservice.devices.radar.RadarTarget;
import com.atrainingtracker.banalservice.devices.radar.RadarThreatState;
import com.atrainingtracker.banalservice.devices.radar.RadarV1SpeedEstimator;
import com.atrainingtracker.banalservice.devices.radar.RadarV2BondingStatus;
import com.atrainingtracker.banalservice.devices.radar.RadarV2DecodedFrame;
import com.atrainingtracker.banalservice.devices.radar.RadarV2FilteredScan;
import com.atrainingtracker.banalservice.devices.radar.RadarV2PacketDecoder;
import com.atrainingtracker.banalservice.devices.radar.RadarV2PhantomTrackFilter;
import com.atrainingtracker.banalservice.devices.radar.RadarV2ReassemblyResult;
import com.atrainingtracker.banalservice.devices.radar.RadarV2ScanReassembler;
import com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator;
import com.atrainingtracker.banalservice.devices.radar.RearVueLightModeCodec;
import com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettings;
import com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsCodec;
import com.atrainingtracker.banalservice.devices.radar.RearVueSystemSettingsSession;
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel;
import com.atrainingtracker.banalservice.devices.radar.V1RangeAnchorHistory;
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory;
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.trainingtracker.TrackingMode;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper;
import com.atrainingtracker.util.LifecycleUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.atrainingtracker.banalservice.devices.radar.RadarLightDeviceClient;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Bluetooth Low Energy cycling radar protocol driver for Garmin Varia (REQ-CON-028.4).
 *
 * Subscribes to V1 characteristic 6a4e3203, demuxes threat packets from heartbeats/sector frames,
 * publishes high-rate (4–8 Hz) multi-target streams to [RadarStateRepository], maintains a 3.5s
 * fail-safe disconnect watchdog, and latches 1 Hz scalar metrics via [RadarWindowAggregator].
 */
public class BTLERadarDevice extends MyBTLEDevice implements RadarLightDeviceClient {
    private static final String TAG = "BTLERadarDevice";
    private static final boolean DEBUG = BANALService.getDebug(false);

    public static final long WATCHDOG_TIMEOUT_MS = 3500L;
    public static final long STALE_TRACK_TIMEOUT_MS = 2000L;
    public static final long STALE_TRACK_MOVING_MS = 800L;
    public static final long STALE_TRACK_PARKED_MS = 5000L;
    public static final long V1_SPEED_HOLD_MS = 1000L;
    public static final long V2_SILENCE_TIMEOUT_MS = 1500L;
    public static final long MODEL_NUMBER_READ_TIMEOUT_MS = 3000L;

    public static class TrackState {
        public final float rangeMeters;
        public final float approachSpeedMps;
        public final ThreatLevel threatLevel;
        public final long timestampMs;
        public final long lastRangeChangeMs;
        public final boolean hasRangeTransition;
        @Nullable public final V1RangeAnchorHistory rangeAnchors;

        public TrackState(float rangeMeters, float approachSpeedMps, ThreatLevel threatLevel, long timestampMs) {
            this(rangeMeters, approachSpeedMps, threatLevel, timestampMs, timestampMs, false, null);
        }

        public TrackState(float rangeMeters, float approachSpeedMps, ThreatLevel threatLevel,
                long timestampMs, long lastRangeChangeMs, boolean hasRangeTransition) {
            this(rangeMeters, approachSpeedMps, threatLevel, timestampMs, lastRangeChangeMs, hasRangeTransition, null);
        }

        public TrackState(float rangeMeters, float approachSpeedMps, ThreatLevel threatLevel,
                long timestampMs, long lastRangeChangeMs, boolean hasRangeTransition,
                @Nullable V1RangeAnchorHistory rangeAnchors) {
            this.rangeMeters = rangeMeters; this.approachSpeedMps = approachSpeedMps;
            this.threatLevel = threatLevel; this.timestampMs = timestampMs;
            this.lastRangeChangeMs = lastRangeChangeMs; this.hasRangeTransition = hasRangeTransition;
            this.rangeAnchors = rangeAnchors;
        }
    }

    private final java.util.Map<Integer, TrackState> mTrackHistory = new java.util.HashMap<>();

    protected MySensor<Integer> mThreatCountSensor;
    protected MySensor<Double> mClosestDistanceSensor;
    protected MySensor<Double> mApproachSpeedSensor;
    protected MySensor<Integer> mVehicleCountSensor;
    protected MySensor<Double> mPassingDistanceSensor;
    protected MySensor<Integer> mLargeVehicleCountSensor;

    private volatile boolean mIsV2Stream = false;
    private volatile boolean mUnbondedV2FallbackActive = false;
    private volatile boolean mWatchdogStarved = false;
    private final Object mBondReceiverLock = new Object();
    private boolean mBondReceiverRegistered = false;
    private boolean mBondSessionActive = false;
    private boolean mBondDeviceShutDown = false;
    private final BroadcastReceiver mBondStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(intent.getAction())) {
                return;
            }
            int bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
            int previousBondState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR);
            BluetoothDevice device = getBluetoothDeviceExtra(intent);
            handleBondStateChanged(device != null ? device.getAddress() : null, previousBondState, bondState);
        }
    };
    private volatile BluetoothGattCharacteristic mLightControlCharacteristic;
    private volatile BluetoothGattCharacteristic mRadarControlWriteChar;
    private volatile BluetoothGattCharacteristic mRadarControlNotifyChar;
    private volatile long mLastLightModeCommandTimeMs = 0L;
    public static final long ECHO_GUARD_WINDOW_MS = 1000L;
    private volatile boolean mIsLightControlSupported = false;
    private volatile boolean mIsStvzo = false;
    private volatile boolean mHasHardwareBrakeSensor = false;
    private volatile String mModelNumber = null;
    private final Object mLightRegistrationLock = new Object();
    private long mLightRegistrationEpoch = 0L;
    private boolean mAwaitingModelNumberForRegistration = false;
    private boolean mDisconnectedSinceConfigure = false;
    @Nullable
    private BluetoothGatt mActiveRegistrationGatt = null;
    private volatile RadarLightMode mLastConfiguredLightMode = null;
    private volatile RadarLightMode mPendingLightMode = null;
    private volatile RadarLightMode mConfirmedLightMode = null;
    private final RearVueSystemSettingsSession mSystemSettingsSession = new RearVueSystemSettingsSession();
    private long mLastWindowSampleMs = 0L;

    private RadarWindowAggregator mWindowAggregator = new RadarWindowAggregator(SystemClock::elapsedRealtime);
    private final RadarLateralStabilizer mLateralStabilizer = new RadarLateralStabilizer();
    private final RadarV2ScanReassembler mV2ScanReassembler = new RadarV2ScanReassembler();
    private final RadarV2PhantomTrackFilter mV2PhantomTrackFilter = new RadarV2PhantomTrackFilter();
    private final Runnable mV2ReassemblyTimeoutRunnable = this::onV2ReassemblyTimeout;
    private BooleanSupplier mPauseStateSupplier = BTLERadarDevice::isTrackingPausedNow;

    private static boolean isTrackingPausedNow() {
        return TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused();
    }

    private void pruneStaleTracks(long nowMs) {
        synchronized (mTrackHistory) {
            java.util.Iterator<java.util.Map.Entry<Integer, TrackState>> it = mTrackHistory.entrySet().iterator();
            while (it.hasNext()) {
                TrackState state = it.next().getValue();
                long timeout = state.approachSpeedMps > 0.0f ? STALE_TRACK_MOVING_MS : STALE_TRACK_PARKED_MS;
                if (nowMs - state.timestampMs > timeout) {
                    it.remove();
                }
            }
        }
    }

    private final Runnable mV2SilenceRunnable = new Runnable() {
        @Override
        public void run() {
            if (DEBUG) Log.w(TAG, "V2 silence watchdog expired (1500ms with 0 notifications). Falling back to V1 (REQ-CON-030.2)");
            final BluetoothGatt gatt = mBluetoothGatt;
            if (gatt != null) {
                BluetoothGattService service = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR);
                if (service != null) {
                    fallbackToV1(gatt, service);
                }
            }
        }
    };

    private final Runnable mModelNumberFallbackRunnable = () ->
            completeLightControlRegistration(null, null, false, false, true, true);

    private final Runnable mWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (DEBUG) Log.w(TAG, "Radar packet starvation (3.5s timeout); transitioning to DISCONNECTED_ERROR");
            synchronized (mTrackHistory) {
                mTrackHistory.clear();
            }
            mLateralStabilizer.reset();
            cancelV2ReassemblyState();
            mWatchdogStarved = true;
            deactivateBondSession(false);
            if (publishBleState(RadarConnectionState.DISCONNECTED_ERROR, ThreatLevel.NONE, Collections.emptyList()) != null) {
                syncLightControlSupported();
            }
            resetSensorsToClear();
        }
    };

    @Nullable
    @SuppressWarnings("deprecation")
    private static BluetoothDevice getBluetoothDeviceExtra(@NonNull Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    private static boolean matchesDeviceAddress(@Nullable String expected, @Nullable String actual) {
        String normExpected = expected != null ? expected.trim() : "";
        String normActual = actual != null ? actual.trim() : "";
        if (normExpected.isEmpty()) {
            return true;
        }
        if (normActual.isEmpty()) {
            return false;
        }
        return normExpected.equalsIgnoreCase(normActual);
    }

    private void registerBondStateReceiverLocked() {
        if (mBondReceiverRegistered || mIsShutDown || mBondDeviceShutDown || mContext == null || Build.VERSION.SDK_INT == 0) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            ContextCompat.registerReceiver(mContext, mBondStateReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
            mBondReceiverRegistered = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to register ACTION_BOND_STATE_CHANGED receiver", e);
        }
    }

    private void unregisterBondStateReceiverLocked() {
        if (!mBondReceiverRegistered) {
            return;
        }
        mBondReceiverRegistered = false;
        if (mContext != null) {
            LifecycleUtils.safeUnregisterReceiver(mContext, mBondStateReceiver, TAG);
        }
    }

    private void deactivateBondSession(boolean permanentShutDown) {
        synchronized (mBondReceiverLock) {
            if (permanentShutDown) mBondDeviceShutDown = true;
            mBondSessionActive = false;
            unregisterBondStateReceiverLocked();
        }
        RadarStateRepository.setV2BondingRequired(false, mAddress);
    }

    /** Synchronizes V2 bonding status with [RadarStateRepository] and lazy receiver (`REQ-CON-061.1`). */
    private void setV2BondingRequiredState(boolean required) {
        if (required) {
            synchronized (mBondReceiverLock) {
                if (mIsShutDown || mBondDeviceShutDown || !mBondSessionActive) return;
                registerBondStateReceiverLocked();
            }
            RadarStateRepository.setV2BondingRequired(true, mAddress);
            boolean stillActive;
            synchronized (mBondReceiverLock) {
                stillActive = !mIsShutDown && !mBondDeviceShutDown && mBondSessionActive;
                if (!stillActive) unregisterBondStateReceiverLocked();
            }
            if (!stillActive) RadarStateRepository.setV2BondingRequired(false, mAddress);
        } else {
            synchronized (mBondReceiverLock) { unregisterBondStateReceiverLocked(); }
            RadarStateRepository.setV2BondingRequired(false, mAddress);
        }
    }

    void handleBondStateChanged(@Nullable String deviceAddress, int bondState) {
        handleBondStateChanged(deviceAddress, BluetoothDevice.ERROR, bondState);
    }

    /** Handles `ACTION_BOND_STATE_CHANGED` recovery (`BOND_BONDED`) & failure (`BOND_BONDING -> BOND_NONE`, `REQ-CON-061.1`). */
    void handleBondStateChanged(@Nullable String deviceAddress, int previousBondState, int bondState) {
        if (mIsShutDown || !matchesDeviceAddress(mAddress, deviceAddress)) return;
        if (bondState == BluetoothDevice.BOND_BONDED) {
            if (DEBUG) Log.i(TAG, "Radar peripheral bonded (" + deviceAddress + "); clearing V2 bonding hint.");
            mUnbondedV2FallbackActive = false;
            mWatchdogStarved = false;
            setV2BondingRequiredState(false);
            RadarStateRepository.markV2DeviceBonded(mAddress);
        } else if (previousBondState == BluetoothDevice.BOND_BONDING && bondState == BluetoothDevice.BOND_NONE) {
            Log.w(TAG, "Radar BLE bonding failed (" + deviceAddress + "): BOND_BONDING -> BOND_NONE.");
            RadarStateRepository.reportV2BondingFailed(mAddress);
        }
    }

    @Nullable
    private RadarThreatState publishBleState(RadarConnectionState connectionState, ThreatLevel threatLevel, List<RadarTarget> targets) {
        return RadarStateRepository.updateBleDeviceThreatState(mAddress, new RadarThreatState(
                connectionState, threatLevel, targets, SystemClock.elapsedRealtime(), RadarSource.BLE));
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void recoverV2BondingAfterWatchdogIfNeeded() {
        if (!mUnbondedV2FallbackActive || mIsV2Stream || mIsShutDown) return;
        BluetoothGatt gatt = mBluetoothGatt;
        BluetoothDevice dev = gatt != null ? gatt.getDevice() : null;
        boolean bondedNow = false;
        if (dev != null) {
            try { bondedNow = (dev.getBondState() == BluetoothDevice.BOND_BONDED); } catch (SecurityException ignored) { bondedNow = false; }
        }
        if (bondedNow) { mUnbondedV2FallbackActive = false; RadarStateRepository.markV2DeviceBonded(mAddress); return; }
        synchronized (mBondReceiverLock) {
            if (mIsShutDown || mBondDeviceShutDown) return;
            mBondSessionActive = true;
        }
        setV2BondingRequiredState(true);
    }

    private void syncLightControlSupported() {
        final boolean supported = mIsLightControlSupported;
        RadarStateRepository.updateLightState(current ->
                current.isLightControlSupported() == supported
                        ? current
                        : new RadarLightState(current.getLightMode(), supported, current.isAutoMode())
        );
    }

    public BTLERadarDevice(Context context, MySensorManager mySensorManager, long deviceID, String address) {
        super(context, mySensorManager, DeviceType.BIKE_RADAR, deviceID, address);
        mWindowAggregator.setPaused(mPauseStateSupplier.getAsBoolean());
        if (DEBUG) Log.d(TAG, "Creating BTLERadarDevice for " + address);
    }

    @Override
    public void onTrackingModeChanged(@NonNull TrackingMode mode, boolean isAutoPaused) {
        boolean paused = (mode == TrackingMode.PAUSED || isAutoPaused);
        mWindowAggregator.setPaused(paused);
        if (paused && mPassingDistanceSensor != null) mPassingDistanceSensor.newValue(null);
    }

    @Override
    public boolean isReceivingData() {
        return super.isReceivingData() && RadarStateRepository.getThreatState(RadarSource.BLE).getConnectionState() == RadarConnectionState.CONNECTED;
    }

    @Override
    public void startSearching() {
        super.startSearching();
        publishBleState(RadarConnectionState.CONNECTING, ThreatLevel.NONE, Collections.emptyList());
    }

    @Override
    protected void notifyStopSearching(boolean success) {
        super.notifyStopSearching(success);
        if (!success) {
            RadarStateRepository.clearBleConnectingState(mAddress);
        }
    }

    @Override
    protected void addSensors() {
        mThreatCountSensor = new MySensor<>(this, SensorType.RADAR_THREAT_COUNT);
        addSensor(mThreatCountSensor);

        mClosestDistanceSensor = new MySensor<>(this, SensorType.RADAR_CLOSEST_DISTANCE_m);
        addSensor(mClosestDistanceSensor);

        mApproachSpeedSensor = new MySensor<>(this, SensorType.RADAR_APPROACH_SPEED_mps);
        addSensor(mApproachSpeedSensor);

        mVehicleCountSensor = new MySensor<>(this, SensorType.RADAR_VEHICLE_COUNT);
        addSensor(mVehicleCountSensor);

        mPassingDistanceSensor = new MySensor<>(this, SensorType.RADAR_PASSING_DISTANCE_m);
        addSensor(mPassingDistanceSensor);

        mLargeVehicleCountSensor = new MySensor<>(this, SensorType.RADAR_LARGE_VEHICLE_COUNT);
        addSensor(mLargeVehicleCountSensor);
    }

    @Override
    @android.annotation.SuppressLint("MissingPermission")
    protected void configureServices(BluetoothGatt gatt) {
        BluetoothGattService btGattService = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR);
        if (btGattService == null) {
            if (DEBUG) Log.w(TAG, "Radar service not found!");
            return;
        }

        // Clear any prior V2 bonding hint/receiver before re-evaluating capabilities on (re-)connect (REQ-CON-061.1)
        mUnbondedV2FallbackActive = false;
        mWatchdogStarved = false;
        deactivateBondSession(false);

        // Radar service discovered: transition to CONNECTED and arm 3.5s fail-safe watchdog (ATT-7543 / REQ-CON-028.4)
        publishBleState(RadarConnectionState.CONNECTED, ThreatLevel.NONE, Collections.emptyList());
        synchronized (mBondReceiverLock) {
            mBondSessionActive = !mIsShutDown && !mBondDeviceShutDown;
        }
        syncLightControlSupported();
        notifySensorsChanged();
        if (mHandler != null) {
            mHandler.removeCallbacks(mV2SilenceRunnable);
            mHandler.removeCallbacks(mWatchdogRunnable);
            mHandler.postDelayed(mWatchdogRunnable, WATCHDOG_TIMEOUT_MS);
        }
        synchronized (mTrackHistory) { mTrackHistory.clear(); }
        cancelV2ReassemblyState();

        // Ensure Battery CCCD subscription (REQ-CON-007, ATT-3312, REQ-CON-030.1) is queued before V2
        if (mBatteryCharacteristic == null) {
            BluetoothGattService batteryService = gatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY);
            if (batteryService != null) {
                mBatteryCharacteristic = batteryService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL);
            }
        }
        if (mBatteryCharacteristic != null && (mBatteryCharacteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            try {
                gatt.setCharacteristicNotification(mBatteryCharacteristic, true);
            } catch (SecurityException e) {
                Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling battery notifications", e);
            }
            BluetoothGattDescriptor batteryDescriptor = mBatteryCharacteristic.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
            if (batteryDescriptor != null) {
                enqueueWriteDescriptor(batteryDescriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            }
        }

        if (mHandler != null) {
            mHandler.removeCallbacks(mModelNumberFallbackRunnable);
        }
        synchronized (mLightRegistrationLock) {
            mDisconnectedSinceConfigure = false;
            mActiveRegistrationGatt = gatt;
            mAwaitingModelNumberForRegistration = false;
            mIsStvzo = false;
            mHasHardwareBrakeSensor = false;
            mModelNumber = null;
        }

        // Device Information Service discovery for StVZO model number detection (ATT-6707 / REQ-CON-031.1 / REQ-CON-055.2)
        boolean awaitingModelRead = false;
        BluetoothGattService disService = gatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION);
        if (disService != null) {
            BluetoothGattCharacteristic modelChar = disService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER);
            if (modelChar != null) {
                awaitingModelRead = true;
                enqueueReadCharacteristic(modelChar);
            }
        }

        BluetoothGattCharacteristic v2Char = btGattService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2);
        BluetoothDevice device = gatt.getDevice();
        boolean isBonded = (device != null && device.getBondState() == BluetoothDevice.BOND_BONDED);
        boolean isV1Override = BuildConfig.DEBUG && SettingsDataStoreJavaHelper.isRadarV1OnlyOverrideEnabled(mContext);

        if (isV1Override) {
            Log.w(TAG, "Developer override enabled: radar_v1_only_override=true. Bypassing V2 discovery and forcing legacy V1 protocol (REQ-CON-030.8).");
            fallbackToV1(gatt, btGattService);
        } else if (v2Char != null && isBonded) {
            if (DEBUG) Log.i(TAG, "Garmin Varia V2 characteristic 6a4e3204 discovered and device is bonded. Initiating V2 handshake.");
            RadarStateRepository.markV2DeviceBonded(mAddress);
            mIsV2Stream = true;
            enqueueRequestMtu(247);

            try {
                gatt.setCharacteristicNotification(v2Char, true);
            } catch (SecurityException e) {
                Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling V2 radar notifications", e);
            }
            BluetoothGattDescriptor descriptor = v2Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
            if (descriptor != null) {
                byte[] val = (v2Char.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                enqueueWriteDescriptor(descriptor, val);
            }
        } else {
            if (v2Char != null && !isBonded) {
                Log.w(TAG, "Garmin Varia V2 requires LESC bonding, but device is not bonded (bondState=" + (device != null ? device.getBondState() : "null") + "). Falling back to V1.");
                mUnbondedV2FallbackActive = true;
                setV2BondingRequiredState(true);
            }
            fallbackToV1(gatt, btGattService);
        }

        // RearVue 820 tail light control service discovery (ATT-7545 / REQ-CON-031.1)
        BluetoothGattService controlService = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR_CONTROL);
        BluetoothGattCharacteristic controlWriteChar = controlService != null
                ? controlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE)
                : null;
        BluetoothGattCharacteristic controlNotifyChar = controlService != null
                ? controlService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY)
                : null;

        if (controlWriteChar != null && controlNotifyChar != null) {
            if (DEBUG) Log.i(TAG, "Garmin RearVue 820 control service 6a4e2f00 discovered (REQ-CON-031.1).");
            controlWriteChar.setWriteType(resolveControlWriteType(controlWriteChar));
            mRadarControlWriteChar = controlWriteChar;
            mRadarControlNotifyChar = controlNotifyChar;
            mLightControlCharacteristic = controlWriteChar;
            mIsLightControlSupported = true;

            // Garmin RearVue 820 requires subscribing 6a4e2f11 (WRITE, INDICATE) CCCD before control writes (REQ-CON-031.1).
            enableCharacteristicSubscription(gatt, controlWriteChar, true, "radar control write 6a4e2f11");
            enableCharacteristicSubscription(gatt, controlNotifyChar, false, "radar control notify 6a4e2f14");
        } else {
            mRadarControlWriteChar = null;
            mRadarControlNotifyChar = null;
            // Legacy tail light control characteristic fallback (ATT-5102 / REQ-CON-031.1)
            BluetoothGattCharacteristic lightChar = btGattService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL);
            if (lightChar != null) {
                if (DEBUG) Log.i(TAG, "Garmin Varia light control characteristic 6a4e3202 discovered (REQ-CON-031.1).");
                lightChar.setWriteType(resolveControlWriteType(lightChar));
                mLightControlCharacteristic = lightChar;
                mIsLightControlSupported = true;

                // Subscribe or read initial physical light mode
                if ((lightChar.getProperties() & (BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0) {
                    enableCharacteristicSubscription(gatt, lightChar, false, "legacy light 6a4e3202");
                } else if ((lightChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    enqueueReadCharacteristic(lightChar);
                }
            } else {
                mLightControlCharacteristic = null;
                mIsLightControlSupported = false;
            }
        }

        // Defer RadarLightController registration and initial light mode dispatch until Model Number read resolves (REQ-CON-055.2)
        if (mIsLightControlSupported && awaitingModelRead) {
            synchronized (mLightRegistrationLock) {
                if (!mIsShutDown && !mDisconnectedSinceConfigure) {
                    mAwaitingModelNumberForRegistration = true;
                    if (mHandler != null) mHandler.postDelayed(mModelNumberFallbackRunnable, MODEL_NUMBER_READ_TIMEOUT_MS);
                }
            }
        } else {
            completeLightControlRegistration(gatt, null, false, false, mIsLightControlSupported, false);
        }
    }

    private void completeLightControlRegistration(
            @Nullable BluetoothGatt sourceGatt, @Nullable String model, boolean isStvzo,
            boolean hasHardwareBrake, boolean reapplyActiveMode, boolean requirePending) {
        final boolean wasPending;
        boolean lightSupported, isLegacyLightOnly, curStvzo, curHasHardwareBrake;
        long expectedEpoch;
        final String loggedModel;
        synchronized (mLightRegistrationLock) {
            if (mIsShutDown || mDisconnectedSinceConfigure
                    || (sourceGatt != null && mActiveRegistrationGatt != null && sourceGatt != mActiveRegistrationGatt)
                    || (requirePending && !mAwaitingModelNumberForRegistration)) return;
            if (mHandler != null) mHandler.removeCallbacks(mModelNumberFallbackRunnable);
            wasPending = mAwaitingModelNumberForRegistration;
            mAwaitingModelNumberForRegistration = false;
            if (model != null) mModelNumber = model;
            loggedModel = mModelNumber;
            mIsStvzo = curStvzo = isStvzo;
            isLegacyLightOnly = (mRadarControlWriteChar == null);
            curHasHardwareBrake = hasHardwareBrake || !isLegacyLightOnly;
            mHasHardwareBrakeSensor = curHasHardwareBrake;
            lightSupported = mIsLightControlSupported;
            expectedEpoch = ++mLightRegistrationEpoch;
        }
        Log.i(TAG, "DIS 0x2A24 Model Number='" + loggedModel + "' during radar light registration (stvzo="
                + curStvzo + ", brake=" + curHasHardwareBrake + ", control6a4e2f11=" + !isLegacyLightOnly + ")");
        if (curStvzo) mSystemSettingsSession.clearDesiredForStvzo();
        RadarHardwareCapabilityStore.record(mContext, mAddress, !isLegacyLightOnly, curStvzo);
        final RadarLightMode preRegisterMode = RadarLightController.getCurrentMode().getValue();
        boolean superseded = false, disconnected = false;
        while (true) {
            RadarLightController.registerRadarDevice(this, lightSupported, curStvzo, curHasHardwareBrake);
            synchronized (mLightRegistrationLock) {
                if (mIsShutDown || mDisconnectedSinceConfigure) { disconnected = true; break; }
                if (mLightRegistrationEpoch == expectedEpoch
                        && (sourceGatt == null || mActiveRegistrationGatt == null || sourceGatt == mActiveRegistrationGatt)) break;
                superseded = true;
                expectedEpoch = mLightRegistrationEpoch;
                sourceGatt = mActiveRegistrationGatt;
                curStvzo = mIsStvzo;
                curHasHardwareBrake = mHasHardwareBrakeSensor;
                lightSupported = mIsLightControlSupported;
                isLegacyLightOnly = (mRadarControlWriteChar == null);
            }
        }
        if (disconnected) { RadarLightController.unregisterRadarDevice(this); return; }
        RadarLightMode activeMode = superseded ? RadarLightController.getCurrentMode().getValue() : preRegisterMode;
        boolean needsStvzoSelfHeal = curStvzo && activeMode != RadarLightMode.OFF && !activeMode.isStvzoCompliant();
        if (lightSupported && activeMode != RadarLightMode.OFF && ((!superseded && (reapplyActiveMode || wasPending)) || needsStvzoSelfHeal)) {
            RadarLightMode modeToApply = needsStvzoSelfHeal ? RadarLightMode.SOLID : activeMode;
            boolean writeQueued = setLightMode(modeToApply);
            if (writeQueued && modeToApply != activeMode && isLegacyLightOnly && isRegistrationEpochStillActive(sourceGatt, expectedEpoch)) {
                RadarLightController.updateHardwareLightMode(modeToApply, false);
            }
        } else if (lightSupported && activeMode == RadarLightMode.OFF
                && RadarLightController.isManualOffOverrideActive()
                && !superseded && (reapplyActiveMode || wasPending)) {
            setLightMode(RadarLightMode.OFF);
        }
    }

    private boolean isRegistrationEpochStillActive(@Nullable BluetoothGatt sourceGatt, long expectedEpoch) {
        synchronized (mLightRegistrationLock) {
            return !mIsShutDown && !mDisconnectedSinceConfigure && mLightRegistrationEpoch == expectedEpoch
                    && (sourceGatt == null || mActiveRegistrationGatt == null || sourceGatt == mActiveRegistrationGatt);
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    public void fallbackToV1(BluetoothGatt gatt, BluetoothGattService btGattService) {
        if (mHandler != null) {
            mHandler.removeCallbacks(mV2SilenceRunnable);
        }
        if (DEBUG) Log.i(TAG, "Falling back to legacy V1 characteristic 6a4e3203 (REQ-CON-030.2)");
        mIsV2Stream = false;
        mLateralStabilizer.reset();
        cancelV2ReassemblyState();
        BluetoothGattCharacteristic v1Char = btGattService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1);
        if (v1Char != null) {
            try {
                gatt.setCharacteristicNotification(v1Char, true);
            } catch (SecurityException e) {
                Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling V1 radar notifications", e);
            }
            BluetoothGattDescriptor descriptor = v1Char.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
            if (descriptor != null) {
                enqueueWriteDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            }
        } else {
            if (DEBUG) Log.w(TAG, "Neither V2 nor V1 radar characteristics found!");
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    public void fallbackToV1(@Nullable BluetoothGatt gatt) {
        if (gatt != null) {
            BluetoothGattService service = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR);
            if (service != null) {
                fallbackToV1(gatt, service);
            }
        }
    }

    @Override
    protected boolean isMeasurementCharacteristic(@NonNull UUID uuid) {
        return BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1.equals(uuid) ||
               BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2.equals(uuid);
    }

    @Override
    @android.annotation.SuppressLint("MissingPermission")
    protected void onDescriptorWriteCompleted(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        super.onDescriptorWriteCompleted(gatt, descriptor, status);
        if (descriptor != null) {
            BluetoothGattCharacteristic parentChar = descriptor.getCharacteristic();
            if (parentChar != null && BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2.equals(parentChar.getUuid())) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    if (DEBUG) Log.i(TAG, "V2 CCCD write succeeded; arming 1500ms silence watchdog");
                    if (mHandler != null) {
                        mHandler.removeCallbacks(mV2SilenceRunnable);
                        mHandler.postDelayed(mV2SilenceRunnable, V2_SILENCE_TIMEOUT_MS);
                    }
                } else {
                    Log.w(TAG, "V2 CCCD write failed with status " + status + "; falling back to V1 stream");
                    if (mHandler != null) {
                        mHandler.removeCallbacks(mV2SilenceRunnable);
                    }
                    if (gatt != null) {
                        BluetoothGattService service = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR);
                        if (service != null) {
                            fallbackToV1(gatt, service);
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void measurementCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (mIsShutDown || gatt != mBluetoothGatt || mState != State.CONNECTED_WITH_SERVICE) {
            return;
        }
        if (characteristic == null || characteristic.getValue() == null) {
            return;
        }

        if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V2.equals(characteristic.getUuid())) {
            if (mHandler != null) {
                mHandler.removeCallbacks(mV2SilenceRunnable);
            }
            boolean wasV2Stream = mIsV2Stream;
            mIsV2Stream = true;
            mUnbondedV2FallbackActive = false;
            mWatchdogStarved = false;
            RadarV2BondingStatus bondingStatus = RadarStateRepository.getV2BondingStatus();
            if (!wasV2Stream || bondingStatus.isRequired() || bondingStatus.getHasBondingFailed()) {
                setV2BondingRequiredState(false);
                RadarStateRepository.markV2DeviceBonded(mAddress);
            }
            byte[] payload = characteristic.getValue();
            if (isV2StatusFrame(payload)) {
                RadarRawTelemetryRecorder.recordBleV2Frame(mAddress, payload, Collections.emptyList());
                handleV2StatusFrame();
                return;
            }
            RadarV2DecodedFrame decoded = RadarV2PacketDecoder.decodeV2Packet(payload);
            RadarRawTelemetryRecorder.recordBleV2Frame(mAddress, payload, decoded != null ? decoded.getTargets() : null);
            if (decoded != null) {
                handleDecodedV2Frame(decoded);
            }
        } else if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_V1.equals(characteristic.getUuid())) {
            byte[] payload = characteristic.getValue();
            processV1Notification(payload);
        }
    }

    private void handleV2StatusFrame() {
        long nowMs = SystemClock.elapsedRealtime();
        pruneStaleTracks(nowMs);
        if (mHandler != null) {
            mHandler.removeCallbacks(mWatchdogRunnable);
            mHandler.postDelayed(mWatchdogRunnable, WATCHDOG_TIMEOUT_MS);
        }
        if (RadarStateRepository.getThreatState(RadarSource.BLE).getConnectionState() != RadarConnectionState.CONNECTED) {
            publishBleState(RadarConnectionState.CONNECTED, ThreatLevel.NONE, Collections.emptyList());
        }
        if (mWatchdogStarved) {
            mWatchdogStarved = false;
            recoverV2BondingAfterWatchdogIfNeeded();
        }
        if (mIsLightControlSupported) {
            syncLightControlSupported();
        }
    }

    private void cancelV2ReassemblyState() {
        if (mHandler != null) mHandler.removeCallbacks(mV2ReassemblyTimeoutRunnable);
        mV2ScanReassembler.reset();
        mV2PhantomTrackFilter.reset();
    }

    private void syncV2ReassemblyTimeout(@NonNull RadarV2ReassemblyResult result) {
        if (mHandler == null) return;
        mHandler.removeCallbacks(mV2ReassemblyTimeoutRunnable);
        if (result.getHasPending()) mHandler.postDelayed(mV2ReassemblyTimeoutRunnable, result.getPendingRemainingMs());
    }

    private void handleDecodedV2Frame(@NonNull RadarV2DecodedFrame decoded) {
        long nowMs = SystemClock.elapsedRealtime();
        if (mHandler != null) { mHandler.removeCallbacks(mWatchdogRunnable); mHandler.postDelayed(mWatchdogRunnable, WATCHDOG_TIMEOUT_MS); }
        if (mIsLightControlSupported) syncLightControlSupported();
        RadarV2ReassemblyResult result = mV2ScanReassembler.onDecodedFrame(decoded, nowMs);
        syncV2ReassemblyTimeout(result);
        for (List<RadarTarget> scan : result.getCompletedScans()) processTargets(scan, nowMs, false);
    }

    private void onV2ReassemblyTimeout() {
        if (mIsShutDown || mState != State.CONNECTED_WITH_SERVICE || !mIsV2Stream) return;
        long nowMs = SystemClock.elapsedRealtime();
        RadarV2ReassemblyResult result = mV2ScanReassembler.flushIfExpired(nowMs);
        syncV2ReassemblyTimeout(result);
        for (List<RadarTarget> scan : result.getCompletedScans()) processTargets(scan, nowMs, false);
    }

    private void processTargets(List<RadarTarget> targets) { processTargets(targets, SystemClock.elapsedRealtime(), true); }

    private void processTargets(List<RadarTarget> targets, long nowMs, boolean resetWatchdog) {
        pruneStaleTracks(nowMs);
        if (resetWatchdog && mHandler != null) { mHandler.removeCallbacks(mWatchdogRunnable); mHandler.postDelayed(mWatchdogRunnable, WATCHDOG_TIMEOUT_MS); }
        List<RadarTarget> displayInput = targets;
        List<RadarTarget> aggregatorInput = targets;
        if (mIsV2Stream) {
            RadarV2FilteredScan filtered = mV2PhantomTrackFilter.filterScan(targets, nowMs);
            displayInput = filtered.getLiveDisplayTargets();
            aggregatorInput = filtered.getAggregatorTargets();
        }
        List<RadarTarget> displayTargets = mIsV2Stream ? mLateralStabilizer.stabilizeTargets(displayInput, nowMs) : displayInput;
        publishBleState(RadarConnectionState.CONNECTED, computeOverallThreatLevel(displayTargets), displayTargets);
        if (resetWatchdog && mWatchdogStarved) { mWatchdogStarved = false; recoverV2BondingAfterWatchdogIfNeeded(); }
        if (resetWatchdog && mIsLightControlSupported) syncLightControlSupported();
        updateWindowAggregatorAndPublishScalars(aggregatorInput, nowMs);
    }

    private void updateWindowAggregatorAndPublishScalars(List<RadarTarget> targets, long nowMs) {
        // Sync pause/auto-pause gate before 1 Hz aggregation with raw zero-lag targets (REQ-TRK-105.2, REQ-CON-030.4.6)
        mWindowAggregator.setPaused(mPauseStateSupplier.getAsBoolean());
        mWindowAggregator.onTargetsUpdated(targets, nowMs);
        if (mLastWindowSampleMs == 0L || nowMs - mLastWindowSampleMs >= 1000L) {
            mLastWindowSampleMs = nowMs;
            RadarLatchedSnapshot snapshot = mWindowAggregator.sampleAndResetWindow(nowMs);
            if (mThreatCountSensor != null) mThreatCountSensor.newValue(snapshot.getThreatCount());
            if (mClosestDistanceSensor != null) mClosestDistanceSensor.newValue(snapshot.getClosestDistanceMeters());
            if (mApproachSpeedSensor != null) mApproachSpeedSensor.newValue(snapshot.getApproachSpeedMps());
            if (mVehicleCountSensor != null) mVehicleCountSensor.newValue(snapshot.getVehicleCount());
            if (mPassingDistanceSensor != null) mPassingDistanceSensor.newValue(snapshot.getPassingDistanceMeters());
            if (mLargeVehicleCountSensor != null) mLargeVehicleCountSensor.newValue(snapshot.getLargeVehicleCount());
        }
    }

    /**
     * Resets dynamic radar sensors to clear state (0 threats/speed, null distances).
     */
    private void resetSensorsToClear() {
        mLastWindowSampleMs = 0L;
        if (mThreatCountSensor != null) mThreatCountSensor.newValue(0);
        if (mClosestDistanceSensor != null) mClosestDistanceSensor.newValue(null);
        if (mApproachSpeedSensor != null) mApproachSpeedSensor.newValue(0.0);
        if (mPassingDistanceSensor != null) mPassingDistanceSensor.newValue(null);
    }

    @Override
    protected void onAccumulatorsReset() {
        super.onAccumulatorsReset();
        mLastWindowSampleMs = 0L;
        mWindowAggregator.resetSession();
        mWindowAggregator.setPaused(mPauseStateSupplier.getAsBoolean());
        mLateralStabilizer.reset();
        cancelV2ReassemblyState();
        if (mVehicleCountSensor != null) mVehicleCountSensor.newValue(0);
        if (mLargeVehicleCountSensor != null) mLargeVehicleCountSensor.newValue(0);
    }

    private void resetConnectionState() {
        if (mHandler != null) {
            mHandler.removeCallbacks(mWatchdogRunnable);
            mHandler.removeCallbacks(mV2SilenceRunnable);
            mHandler.removeCallbacks(mModelNumberFallbackRunnable);
        }
        mIsV2Stream = false;
        mLateralStabilizer.reset();
        cancelV2ReassemblyState();
        mUnbondedV2FallbackActive = false;
        mWatchdogStarved = false;
        deactivateBondSession(false);
        synchronized (mTrackHistory) {
            mTrackHistory.clear();
        }
        synchronized (mLightRegistrationLock) {
            mLightRegistrationEpoch++;
            mDisconnectedSinceConfigure = true;
            mActiveRegistrationGatt = null;
            mAwaitingModelNumberForRegistration = false;
            mIsStvzo = false;
            mHasHardwareBrakeSensor = false;
            mModelNumber = null;
        }
        RadarLightController.unregisterRadarDevice(this);
        mSystemSettingsSession.reset();
        mLightControlCharacteristic = null;
        mRadarControlWriteChar = null;
        mRadarControlNotifyChar = null;
        mLastLightModeCommandTimeMs = 0L;
        mLastConfiguredLightMode = null;
        mPendingLightMode = null;
        mConfirmedLightMode = null;
        mIsLightControlSupported = false;
    }

    @Override
    protected void unregisterSensors() {
        mUnbondedV2FallbackActive = false;
        mWatchdogStarved = false;
        deactivateBondSession(false);
        super.unregisterSensors();
    }

    private void publishBleDisconnectAndClearLight() {
        if (publishBleState(RadarConnectionState.DISCONNECTED, ThreatLevel.NONE, Collections.emptyList()) != null) {
            RadarStateRepository.updateLightState(current -> new RadarLightState(RadarLightMode.OFF, false, current.isAutoMode()));
        }
    }

    @Override
    protected void onGattTeardownCleanup() { resetConnectionState(); }

    @Override
    public void onBluetoothAdapterTurnedOff() {
        final boolean shouldReset = !mIsShutDown && !isGattPaused()
                && (mState == State.CONNECTED_TO_GATT || mState == State.CONNECTED_WITH_SERVICE || sensorsRegistered());
        super.onBluetoothAdapterTurnedOff();
        if (shouldReset) { publishBleDisconnectAndClearLight(); resetSensorsToClear(); }
    }

    @Override
    protected void disconnectFromGatt() {
        resetConnectionState();
        publishBleDisconnectAndClearLight();
        resetSensorsToClear();
        super.disconnectFromGatt();
    }

    @Override
    public void shutDown() {
        deactivateBondSession(true);
        resetConnectionState();
        publishBleDisconnectAndClearLight();
        mWindowAggregator.resetSession();
        super.shutDown();
    }

    /**
     * Dispatches a light mode command to the connected radar peripheral (REQ-CON-031.1, REQ-CON-031.2).
     *
     * On RearVue 820 peripherals with dedicated Control Service 6a4e2f00, formats a 3-byte persistent
     * command `07 01 <mode>` on characteristic 6a4e2f11 and performs an optimistic hardware mode update.
     * On legacy units (e.g. RTL515, RTL516), dispatches a 1-byte command on characteristic 6a4e3202.
     *
     * Queues write operation via [enqueueWriteCharacteristic] into the serialized GATT queue.
     *
     * @param mode Target radar tail light mode.
     * @return true if command was successfully enqueued, false if characteristic not supported.
     */
    /**
     * Selects the appropriate GATT write type from peripheral characteristic properties (REQ-CON-031.2).
     * Prefers WRITE_TYPE_DEFAULT whenever PROPERTY_WRITE is advertised (e.g. RearVue 820 6a4e2f11),
     * falling back to WRITE_TYPE_NO_RESPONSE strictly when only PROPERTY_WRITE_NO_RESPONSE is present.
     */
    public static int resolveControlWriteType(@NonNull BluetoothGattCharacteristic characteristic) {
        int properties = characteristic.getProperties();
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            return BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            return BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        }
        return BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
    }

    /**
     * Enables local GATT notification routing and queues 0x2902 CCCD subscription (REQ-CON-031.1).
     */
    @android.annotation.SuppressLint("MissingPermission")
    private void enableCharacteristicSubscription(@NonNull BluetoothGatt gatt,
                                                @NonNull BluetoothGattCharacteristic characteristic,
                                                boolean defaultToIndication,
                                                @NonNull String logLabel) {
        try {
            gatt.setCharacteristicNotification(characteristic, true);
            BluetoothGattDescriptor desc = characteristic.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
            if (desc != null) {
                int props = characteristic.getProperties();
                byte[] val;
                if ((props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                    val = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                } else if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    val = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                } else {
                    val = defaultToIndication
                            ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                            : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                }
                enqueueWriteDescriptor(desc, val);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling " + logLabel + " notifications", e);
        }
    }

    public boolean setLightMode(@NonNull RadarLightMode mode) {
        final BluetoothGattCharacteristic radarWriteChar = mRadarControlWriteChar;
        if (radarWriteChar != null) {
            byte[] cmd = RearVueLightModeCodec.buildSetModeCommand(mode);
            mPendingLightMode = mode;
            mLastLightModeCommandTimeMs = SystemClock.elapsedRealtime();
            mLastConfiguredLightMode = mode;
            enqueueControlWrite(radarWriteChar, cmd, false);
            RadarLightController.updateHardwareLightMode(mode, false);
            return true;
        }

        BluetoothGattCharacteristic lightChar = mLightControlCharacteristic;
        if (lightChar == null) {
            if (DEBUG) Log.w(TAG, "Cannot set light mode: characteristic not supported or disconnected");
            return false;
        }
        lightChar.setWriteType(resolveControlWriteType(lightChar));
        mPendingLightMode = mode;
        mLastConfiguredLightMode = mode;
        enqueueWriteCharacteristic(lightChar, new byte[]{mode.getCommandByte()});
        return true;
    }

    @Override
    public boolean supportsHardwareThreatFlash() {
        return mRadarControlWriteChar != null && !mIsStvzo;
    }

    @Override
    public boolean setHardwareThreatFlashEnabled(boolean enabled) {
        final BluetoothGattCharacteristic radarWriteChar = mRadarControlWriteChar;
        if (mIsShutDown || radarWriteChar == null || mIsStvzo) return false;
        byte[] payload = mSystemSettingsSession.requestThreatFlash(enabled, SystemClock.elapsedRealtime());
        if (payload != null) enqueueControlWrite(radarWriteChar, payload, true);
        return true;
    }

    private void enqueueControlWrite(@NonNull BluetoothGattCharacteristic radarWriteChar, @NonNull byte[] cmd, boolean isSystemSettings) {
        if (isSystemSettings) {
            Log.i(TAG, "RearVue 6a4e2f11 0x04 " + (cmd.length == 1 ? "query" : "RMW write")
                    + " [" + RearVueSystemSettingsCodec.formatHex(cmd) + "]");
        } else {
            Log.i(TAG, "RearVue 6a4e2f11 0x07 light mode write [" + RearVueSystemSettingsCodec.formatHex(cmd)
                    + "] -> " + mPendingLightMode);
        }
        radarWriteChar.setWriteType(resolveControlWriteType(radarWriteChar));
        mSystemSettingsSession.recordEnqueuedWrite(isSystemSettings);
        enqueueWriteCharacteristic(radarWriteChar, cmd);
    }

    private void handleSystemSettingsIndication(@NonNull RearVueSystemSettings parsed) {
        final BluetoothGattCharacteristic radarWriteChar = mRadarControlWriteChar;
        byte[] deferredWrite = mSystemSettingsSession.onIndication(parsed, mIsStvzo);
        if (deferredWrite != null && radarWriteChar != null) enqueueControlWrite(radarWriteChar, deferredWrite, true);
    }

    public boolean isLightControlSupported() {
        return mIsLightControlSupported;
    }

    public boolean isStvzo() {
        return mIsStvzo;
    }

    @Nullable
    public String getModelNumber() {
        return mModelNumber;
    }

    public static boolean isStvzoModel(@Nullable String model) {
        if (model == null) return false;
        String upper = model.toUpperCase(java.util.Locale.US);
        return upper.contains("010-03180-10") ||
               upper.contains("RTL516") ||
               upper.contains("STVZO") ||
               upper.contains("RVR316");
    }

    @Override
    protected void onOtherCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (characteristic == null || characteristic.getUuid() == null) return;

        if (BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER.equals(characteristic.getUuid())) {
            String model = BleDisStringSanitizer.readSanitizedString(characteristic);
            if (model != null && !model.isEmpty()) {
                completeLightControlRegistration(gatt, model, isStvzoModel(model), RadarLightController.isRearVue820Model(model), false, false);
            } else {
                completeLightControlRegistration(gatt, null, false, false, true, true);
            }
        } else if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL.equals(characteristic.getUuid())) {
            byte[] val = characteristic.getValue();
            if (val != null && val.length > 0) {
                RadarLightMode mode = RadarLightMode.fromCommandByte(val[0]);
                if (mPendingLightMode != null && mode != mPendingLightMode) {
                    if (DEBUG) Log.d(TAG, "Ignoring legacy 6a4e3202 mode " + mode + " while pending=" + mPendingLightMode);
                    return;
                }
                boolean isConfirmedPending = (mPendingLightMode != null && mode == mPendingLightMode);
                if (RadarLightController.updateHardwareLightMode(mode, !isConfirmedPending)) {
                    if (DEBUG) Log.i(TAG, "Read physical tail light mode: " + mode);
                    mConfirmedLightMode = mode;
                    mPendingLightMode = null;
                }
            }
        } else if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE.equals(characteristic.getUuid())) {
            byte[] val = characteristic.getValue();
            String hex = RearVueSystemSettingsCodec.formatHex(val);
            RearVueSystemSettings sysSettings = RearVueSystemSettingsCodec.parseIndication(val);
            if (sysSettings != null) {
                Log.i(TAG, "RearVue 6a4e2f11 0x04 indication [" + hex
                        + "] -> threatMode=" + sysSettings.getThreatMode()
                        + ", brakeLight=" + sysSettings.getBrakeLight()
                        + ", orientation=" + sysSettings.getOrientation());
                handleSystemSettingsIndication(sysSettings);
                return;
            }
            RadarLightMode confirmed = RearVueLightModeCodec.parseControlIndicationMode(val);
            if (confirmed != null) {
                if (mPendingLightMode != null && confirmed != mPendingLightMode) {
                    Log.i(TAG, "RearVue 6a4e2f11 mode indication [" + hex + "] -> " + confirmed + " (ignored while pending=" + mPendingLightMode + ")");
                    return;
                }
                boolean isConfirmedPending = (mPendingLightMode != null && confirmed == mPendingLightMode);
                if (RadarLightController.updateHardwareLightMode(confirmed, !isConfirmedPending)) {
                    Log.i(TAG, "RearVue 6a4e2f11 mode indication [" + hex + "] -> " + confirmed);
                    mConfirmedLightMode = confirmed;
                    mPendingLightMode = null;
                } else {
                    Log.i(TAG, "RearVue 6a4e2f11 mode indication [" + hex + "] -> " + confirmed + " (suppressed by manual OFF guard)");
                }
            } else if (RearVueSystemSettingsCodec.isLightModeSuccessAck(val)) {
                int ackOpcode = val[1] & 0xFF;
                Log.i(TAG, "RearVue 6a4e2f11 0x0" + Integer.toHexString(ackOpcode) + " ACK [" + hex + "]");
            } else {
                Log.w(TAG, "RearVue 6a4e2f11 rejected indication [" + hex + "]");
            }
        } else if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY.equals(characteristic.getUuid())) {
            byte[] val = characteristic.getValue();
            String hex = RearVueSystemSettingsCodec.formatHex(val);
            RadarLightMode mode = RearVueLightModeCodec.decodeSlotNotification(val);
            if (mode == null) {
                Log.i(TAG, "RearVue 6a4e2f14 notification [" + hex + "] -> ignored (non-slot/unknown)");
                return;
            }
            if (SystemClock.elapsedRealtime() - mLastLightModeCommandTimeMs < ECHO_GUARD_WINDOW_MS) {
                Log.i(TAG, "RearVue 6a4e2f14 notification [" + hex + "] -> " + mode + " (suppressed by echo guard)");
                return;
            }
            if (mPendingLightMode != null && mode != mPendingLightMode) {
                Log.i(TAG, "RearVue 6a4e2f14 notification [" + hex + "] -> " + mode + " (ignored while pending=" + mPendingLightMode + ")");
                return;
            }
            boolean isConfirmedPending = (mPendingLightMode != null && mode == mPendingLightMode);
            if (RadarLightController.updateHardwareLightMode(mode, !isConfirmedPending)) {
                mConfirmedLightMode = mode;
                mPendingLightMode = null;
                Log.i(TAG, "RearVue 6a4e2f14 physical light mode [" + hex + "] -> " + mode);
            } else {
                Log.i(TAG, "RearVue 6a4e2f14 notification [" + hex + "] -> " + mode + " (suppressed by manual OFF guard)");
            }
        }
    }

    /**
     * Handles BLE characteristic write completion for radar tail light control (REQ-CON-031.2, ATT-7737).
     * Promotes confirmed state on GATT_SUCCESS; on non-zero failure, triggers SMP bonding when
     * authentication/encryption is required and reconciles optimistic UI state cleanly.
     */
    @Override
    @android.annotation.SuppressLint("MissingPermission")
    protected void onCharacteristicWriteCompleted(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
        if (characteristic == null || characteristic.getUuid() == null) return;
        java.util.UUID uuid = characteristic.getUuid();
        if (!BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE.equals(uuid)
                && !BluetoothConstants.UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL.equals(uuid)) {
            return;
        }
        if (BluetoothConstants.UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE.equals(uuid)
                && mSystemSettingsSession.classifyWriteCompletion(characteristic.getValue())) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "RearVue 0x04 system settings GATT write failed status=" + status);
                initiateBondingIfAuthFailed(gatt, status);
                mSystemSettingsSession.onSystemSettingsWriteFailed();
                RadarLightController.onHardwareThreatFlashWriteFailed(this);
            }
            return;
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            RadarLightMode completed = mPendingLightMode != null ? mPendingLightMode : mLastConfiguredLightMode;
            if (completed != null) {
                mConfirmedLightMode = completed;
            }
            mPendingLightMode = null;
            if (DEBUG) Log.i(TAG, "Confirmed light control GATT write on " + uuid + " mode=" + completed);
            return;
        }

        Log.w(TAG, "Light control GATT write failed on " + uuid + " status=" + status);
        initiateBondingIfAuthFailed(gatt, status);
        RadarLightMode failedMode = mPendingLightMode != null ? mPendingLightMode : mLastConfiguredLightMode;
        mPendingLightMode = null;
        mLastLightModeCommandTimeMs = 0L;
        if (failedMode != null) {
            RadarLightController.onHardwareLightModeWriteFailed(failedMode, mConfirmedLightMode);
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void initiateBondingIfAuthFailed(@Nullable BluetoothGatt gatt, int status) {
        if (status != BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION && status != 15) return;
        BluetoothDevice device = gatt != null ? gatt.getDevice() : null;
        if (device == null) return;
        try {
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                Log.i(TAG, "Initiating BLE bonding after GATT auth/encryption failure (status=" + status + ")");
                device.createBond();
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission initiating BLE bond", e);
        }
    }

    /** Builds the 3-byte persistent RearVue 820 mode command `07 01 <mode>` (REQ-CON-031.2.2). */
    @NonNull
    public static byte[] buildRearVueSetModeCommand(@NonNull RadarLightMode mode) { return RearVueLightModeCodec.buildSetModeCommand(mode); }

    /** Maps [RadarLightMode] to the legacy RearVue 820 override type code (`0x11..0x1F`, REQ-CON-031.2). */
    public static byte getRearVueModeType(@NonNull RadarLightMode mode) { return RearVueLightModeCodec.getOverrideModeType(mode); }

    /** Decodes unambiguous RearVue 820 override type codes (`0x11..0x1F`, `0x00`; rejects `0x01`, REQ-CON-031.2). */
    @Nullable
    public static RadarLightMode parseRearVueModeType(byte type) { return RearVueLightModeCodec.parseOverrideModeType(type); }

    /** Decodes a 4-byte `6a4e2f14` slot notification (`01 [slot] ff [type]`) primarily via `data[1]` (REQ-CON-031.2.7). */
    @Nullable
    public static RadarLightMode decodeRearVueSlotNotification(@Nullable byte[] payload) { return RearVueLightModeCodec.decodeSlotNotification(payload); }

    /** Determines whether a `6a4e2f14` payload is a valid 4-byte slot notification `01 [slot] ff [type]` (REQ-CON-031.2). */
    public static boolean isControlSlotNotification(@Nullable byte[] payload) { return RearVueLightModeCodec.isControlSlotNotification(payload); }

    public static boolean isV1Heartbeat(@Nullable byte[] payload) {
        if (payload == null || payload.length != 1) return false;
        byte header = payload[0];
        return (header & 0x0F) == 0x02;
    }

    public static boolean isV1SectorPacket(@Nullable byte[] payload) {
        return payload != null && payload.length == 6 && payload[0] == 0x06;
    }

    public void processV1Notification(@Nullable byte[] payload) {
        if (payload == null || payload.length < 1) return;
        long nowMs = SystemClock.elapsedRealtime();

        // 1-Byte Heartbeat (~7 Hz when no vehicles present, cycling 0x02..0xF2)
        if (isV1Heartbeat(payload)) {
            RadarRawTelemetryRecorder.recordBleV1Frame(mAddress, payload, Collections.emptyList());
            synchronized (mTrackHistory) { mTrackHistory.clear(); }
            processTargets(Collections.emptyList());
            return;
        }

        // 6-Byte Sector Amplitude Packet (diagnostic frame emitted alongside heartbeats/threats)
        if (isV1SectorPacket(payload)) {
            RadarRawTelemetryRecorder.recordBleV1Frame(mAddress, payload, Collections.emptyList());
            pruneStaleTracks(nowMs);
            List<RadarTarget> active = new ArrayList<>();
            synchronized (mTrackHistory) {
                for (RadarTarget target : RadarStateRepository.getState().getTargets()) {
                    if (mTrackHistory.containsKey(target.getTargetId())) active.add(target);
                }
            }
            processTargets(active);
            return;
        }

        // Threat Packet (len >= 4, (len - 1) % 3 == 0)
        pruneStaleTracks(nowMs);
        List<RadarTarget> targets = parseV1ThreatPacket(payload, mTrackHistory, nowMs);
        RadarRawTelemetryRecorder.recordBleV1Frame(mAddress, payload, targets);
        if (targets != null) { processTargets(targets); }
    }

    /**
     * Demuxes and parses a Garmin Varia BLE V1 packet (characteristic 6a4e3203).
     *
     * Supports authentic sequence-framed headers (low nibble 0x02, cycling 0x02..0xF2).
     * Demuxes 1-byte heartbeats and multi-target threat triplets.
     */
    @Nullable
    public static List<RadarTarget> parseV1ThreatPacket(@Nullable byte[] payload) {
        return parseV1ThreatPacket(payload, null, SystemClock.elapsedRealtime());
    }

    @Nullable
    public static List<RadarTarget> parseV1ThreatPacket(
            @Nullable byte[] payload, @Nullable java.util.Map<Integer, TrackState> trackHistory, long nowMs) {
        if (payload == null || payload.length < 1 || (payload[0] & 0x0F) != 0x02) return null;
        if (payload.length == 1) return Collections.emptyList(); // 1-byte clear frame / heartbeat
        int targetPayloadLen = payload.length - 1;
        if (targetPayloadLen % 3 != 0) return null;

        int numTriplets = targetPayloadLen / 3;
        List<RadarTarget> targets = new ArrayList<>(numTriplets);
        for (int i = 0; i < numTriplets; i++) {
            int offset = 1 + i * 3;
            int vid = payload[offset] & 0xFF;
            int dist = payload[offset + 1] & 0xFF;
            if ((vid & 0x80) == 0 || vid == 0xFD || dist == 0xFF) continue;
            int trackId = vid & 0x7F;
            float rangeMeters = (float) dist;
            float approachSpeedMps = 0.0f;
            ThreatLevel threatLevel = ThreatLevel.APPROACHING;

            if (trackHistory != null) {
                synchronized (trackHistory) {
                    TrackState next = RadarV1SpeedEstimator.stepTrack(trackHistory.get(trackId), rangeMeters, nowMs);
                    approachSpeedMps = next.approachSpeedMps;
                    threatLevel = next.threatLevel;
                    trackHistory.put(trackId, next);
                }
            }
            targets.add(new RadarTarget(trackId, rangeMeters, approachSpeedMps, threatLevel));
        }
        return targets;
    }

    @NonNull
    public static ThreatLevel computeOverallThreatLevel(@NonNull List<RadarTarget> targets) {
        ThreatLevel overall = ThreatLevel.NONE;
        for (RadarTarget target : targets) {
            if (target.getThreatLevel() == ThreatLevel.FAST_APPROACHING) {
                return ThreatLevel.FAST_APPROACHING; // Red alert takes highest precedence
            } else if (target.getThreatLevel() == ThreatLevel.APPROACHING) {
                overall = ThreatLevel.APPROACHING;
            }
        }
        return overall;
    }

    /**
     * Returns true when [payload] is an authentic RearVue 820 5/6-byte V2 device-status frame
     * (header bit 2 `0x0004` set, `REQ-CON-030.3.2`).
     */
    public static boolean isV2StatusFrame(@Nullable byte[] payload) {
        return RadarV2PacketDecoder.isV2StatusFrame(payload);
    }

    /**
     * Demuxes and parses a Garmin Varia BLE V2 high-resolution packet (characteristic `6a4e3204`,
     * `REQ-CON-030.3.1`–`REQ-CON-030.3.3`), delegating pure wire decoding to [RadarV2PacketDecoder].
     */
    @Nullable
    public static List<RadarTarget> parseV2ThreatPacket(@Nullable byte[] payload) {
        return RadarV2PacketDecoder.parseV2ThreatPacket(payload);
    }

    public Runnable getV2SilenceRunnableForTesting() {
        return mV2SilenceRunnable;
    }

    @androidx.annotation.VisibleForTesting
    public Runnable getModelNumberFallbackRunnableForTesting() {
        return mModelNumberFallbackRunnable;
    }

    public boolean isV2Stream() {
        return mIsV2Stream;
    }

    public void notifyStopSearchingForTesting(boolean success) {
        notifyStopSearching(success);
    }

    public RadarWindowAggregator getWindowAggregatorForTesting() {
        return mWindowAggregator;
    }

    public void setWindowAggregatorForTesting(RadarWindowAggregator aggregator) {
        mWindowAggregator = aggregator;
    }

    public Runnable getWatchdogRunnableForTesting() {
        return mWatchdogRunnable;
    }

    public void processTargetsForTesting(List<RadarTarget> targets) {
        processTargets(targets);
    }

    public void onAccumulatorsResetForTesting() {
        onAccumulatorsReset();
    }

    public void onOtherCharacteristicUpdateForTesting(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        onOtherCharacteristicUpdate(gatt, characteristic);
    }

    public boolean isMeasurementCharacteristicForTesting(@NonNull UUID uuid) {
        return isMeasurementCharacteristic(uuid);
    }

    public java.util.Map<Integer, TrackState> getTrackHistoryForTesting() {
        return mTrackHistory;
    }

    public void processV1NotificationForTesting(@Nullable byte[] payload) {
        processV1Notification(payload);
    }

    public void onDescriptorWriteCompletedForTesting(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        onDescriptorWriteCompleted(gatt, descriptor, status);
    }

    @androidx.annotation.VisibleForTesting
    public BluetoothGattCharacteristic getRadarControlWriteCharForTesting() {
        return mRadarControlWriteChar;
    }

    @androidx.annotation.VisibleForTesting
    public BluetoothGattCharacteristic getRadarControlNotifyCharForTesting() {
        return mRadarControlNotifyChar;
    }

    @androidx.annotation.VisibleForTesting
    public void setLastLightModeCommandTimeMsForTesting(long timeMs) {
        mLastLightModeCommandTimeMs = timeMs;
    }

    @androidx.annotation.VisibleForTesting
    public void onCharacteristicWriteCompletedForTesting(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
        onCharacteristicWriteCompleted(gatt, characteristic, status);
    }

    @Nullable
    @androidx.annotation.VisibleForTesting
    public RadarLightMode getConfirmedLightModeForTesting() {
        return mConfirmedLightMode;
    }

    @Nullable
    @androidx.annotation.VisibleForTesting
    public RadarLightMode getPendingLightModeForTesting() {
        return mPendingLightMode;
    }

    @Override
    @androidx.annotation.VisibleForTesting
    public void setStateForTesting(State state) {
        super.setStateForTesting(state);
    }

    @androidx.annotation.VisibleForTesting
    public State getStateForTesting() {
        return mState;
    }

    @androidx.annotation.VisibleForTesting
    public void measurementCharacteristicUpdateForTesting(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        measurementCharacteristicUpdate(gatt, characteristic);
    }

    @androidx.annotation.VisibleForTesting
    public boolean isBondReceiverRegisteredForTesting() {
        synchronized (mBondReceiverLock) {
            return mBondReceiverRegistered;
        }
    }

    @androidx.annotation.VisibleForTesting
    public BroadcastReceiver getBondStateReceiverForTesting() { return mBondStateReceiver; }

    @Nullable @androidx.annotation.VisibleForTesting
    public RearVueSystemSettings getCachedSystemSettingsForTesting() {
        return mSystemSettingsSession.getCachedForTesting();
    }

    @androidx.annotation.VisibleForTesting
    public RadarLateralStabilizer getLateralStabilizerForTesting() { return mLateralStabilizer; }

    @androidx.annotation.VisibleForTesting
    public void setPauseStateSupplierForTesting(@NonNull BooleanSupplier supplier) { mPauseStateSupplier = supplier; }

    @androidx.annotation.VisibleForTesting
    public Runnable getV2ReassemblyTimeoutRunnableForTesting() { return mV2ReassemblyTimeoutRunnable; }

    @androidx.annotation.VisibleForTesting
    public RadarV2ScanReassembler getV2ScanReassemblerForTesting() { return mV2ScanReassembler; }
}
