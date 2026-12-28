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

package com.atrainingtracker.banalservice.devices.bluetooth_le.search_new;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator;
import android.os.Build;
import android.os.Handler;
import android.os.ParcelUuid;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.SearchForNewDevicesInterface;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikePowerDevice;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleAddressTypeStore;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryDiagnosticLatch;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleScanCoordinator;
import com.atrainingtracker.banalservice.devices.bluetooth_le.BluetoothConstants;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Asynchronous Bluetooth Low Energy (BLE) peripheral discovery engine.
 *
 * <p>Architectural Role: Responsible for initiating BLE advertisement scans, filtering peripherals
 * by GATT service UUIDs corresponding to requested {@link DeviceType}s, connecting to newly discovered
 * devices, querying device name, manufacturer, and battery characteristics, and notifying the host service
 * via {@link IBTSearchForNewDevicesEngineInterface}. Handles Android version-specific permissions
 * (BLUETOOTH_ADMIN and ACCESS_FINE_LOCATION on API &lt; 31, BLUETOOTH_SCAN on API 31+).
 *
 * <p>Threading Constraints: Public control methods ({@link #startAsyncSearch()}, {@link #stopAsyncSearch()})
 * are called from the service main/worker thread. GATT callbacks and asynchronous discovery events are
 * posted to {@link #mHandler} associated with the service looper.
 */
public class BTSearchForNewDevicesEngine
        implements SearchForNewDevicesInterface {
    private static final String TAG = "BTSearchForNewDevicesE";
    private static final boolean DEBUG = BANALService.getDebug(false);

    protected Context mContext;
    protected Handler mHandler;
    protected DeviceType mDeviceType;
    protected Map<String, BluetoothGatt> mBTGatts = new HashMap<String, BluetoothGatt>();
    protected Map<String, Boolean> mInformedDevices = new HashMap<String, Boolean>();
    protected Map<String, String> mNameMap = new HashMap<String, String>();
    protected Map<String, String> mManufacturerMap = new HashMap<String, String>();
    protected Map<String, Integer> mBatteryPercentage = new HashMap<String, Integer>();
    private final Map<String, BleBatteryDiagnosticLatch> mBatteryDiagnosticsByAddress = new ConcurrentHashMap<String, BleBatteryDiagnosticLatch>();
    protected Map<String, Queue<BluetoothGattCharacteristic>> mReadCharacteristicQueue = new HashMap<String, Queue<BluetoothGattCharacteristic>>();
    protected Set<String> mConnectedGattProbes = new HashSet<String>();
    protected final Set<String> mHandledAddresses = new HashSet<String>();
    protected final Set<String> mMatchedCscDevices = new HashSet<String>();
    protected final Map<String, Integer> mBikePowerFeatureMap = new HashMap<String, Integer>();
    private long mSessionGeneration = 0L;
    protected BluetoothManager mBluetoothManager;
    BluetoothAdapter mBluetoothAdapter;
    final DevicesDatabaseManager mDevicesDatabaseManager;

    volatile boolean scanning = false;
    private volatile boolean mQuotaExhaustedProbeActive = false;
    private volatile BleScanCoordinator.InteractiveDiscoveryToken mInteractiveToken = null;
    private volatile Runnable mDeferredScanRetryRunnable = null;
    private final IBTSearchForNewDevicesEngineInterface mCallbackInterface;
    // callback to get the manufacturer and battery percentage
    // also check whether this is a bike speed, bike cadence, or combined speed and cadence device
    /* package */ final BluetoothGattCallback mGattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(final BluetoothGatt gatt, final int status, final int newState) {
            if (DEBUG)
                Log.i(TAG, "onConnectionStateChange: status=" + status + ", newState=" + newState);
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                if (DEBUG)
                    Log.i(TAG, "Connected to GATT server, attempting to start service discovery");

                mHandler.post(() -> {
                    if (gatt == null || gatt.getDevice() == null) return;
                    if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S
                            && ActivityCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                        return;
                    }
                    final String address = gatt.getDevice().getAddress();
                    if (address == null) return;
                    BleAddressTypeStore.recordFromBluetoothDevice(mContext, gatt.getDevice(), getBuildVersionSdkInt());
                    synchronized (BTSearchForNewDevicesEngine.this) {
                        if (mBTGatts.get(address) != gatt) return;
                        mNameMap.put(address, BleDisStringSanitizer.sanitize(gatt.getDevice().getName()));
                    }
                    try {
                        gatt.discoverServices();
                    } catch (RuntimeException e) {
                        Log.w(TAG, "discoverServices failed for " + address + ": " + e.getMessage());
                        handleFailedProbeGatt(address, gatt);
                    }
                });
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED
                    || (newState == BluetoothProfile.STATE_CONNECTED && status != BluetoothGatt.GATT_SUCCESS)) {
                if (DEBUG) Log.i(TAG, "Disconnected from GATT server (status=" + status + ").");
                mHandler.post(() -> {
                    if (gatt != null && gatt.getDevice() != null) {
                        handleFailedProbeGatt(gatt.getDevice().getAddress(), gatt);
                    }
                });
            }
        }

        @Override
        public void onServicesDiscovered(final BluetoothGatt gatt, final int status) {
            if (DEBUG) Log.i(TAG, "onServiceDiscovered");

            mHandler.post(() -> {
                if (gatt == null || gatt.getDevice() == null) return;
                String address = gatt.getDevice().getAddress();
                if (address == null) return;
                final boolean isConnectedProbe;
                synchronized (BTSearchForNewDevicesEngine.this) {
                    if (mBTGatts.get(address) != gatt) return;
                    isConnectedProbe = mConnectedGattProbes.contains(address);
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleFailedProbeGatt(address, gatt);
                    return;
                }
                if (isConnectedProbe && !hasTargetServiceForConnectedProbe(gatt)) {
                    closeNonMatchingConnectedProbe(address, gatt);
                    return;
                }
                synchronized (BTSearchForNewDevicesEngine.this) {
                    if (mBTGatts.get(address) != gatt) return;
                    mReadCharacteristicQueue.put(address, new LinkedList<BluetoothGattCharacteristic>());
                }

                enqueueCharacteristicIfPresent(address,
                        gatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION),
                        BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME);

                if (mDeviceType == DeviceType.HRM) {
                    boolean hasPmd = gatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) != null;
                    boolean hasPftp = gatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) != null;
                    boolean hasHrService = gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) != null;
                    if (hasPmd || hasPftp || hasHrService) {
                        PolarOfflineCapabilityStore.recordGattServiceCapabilities(mContext, address, hasPmd, hasPftp);
                    }
                    if (hasPmd || hasPftp) {
                        BluetoothGattService disService = gatt.getService(BluetoothConstants.UUID_SERVICE_DEVICE_INFORMATION);
                        enqueueCharacteristicIfPresent(address, disService, BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER);
                        enqueueCharacteristicIfPresent(address, disService, BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER);
                    }
                }

                enqueueCharacteristicIfPresent(address,
                        gatt.getService(BluetoothConstants.UUID_SERVICE_BATTERY),
                        BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL);

                enqueueCharacteristicIfPresent(address,
                        gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_SPEED_AND_CADENCE)),
                        BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE);

                enqueueCharacteristicIfPresent(address,
                        gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)),
                        BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE);

                readNextCharacteristic(address);
            });
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        @Override
        public void onCharacteristicRead(@NonNull final BluetoothGatt gatt, @NonNull final BluetoothGattCharacteristic characteristic, @NonNull final byte[] value, final int status) {
            handleCharacteristicRead(gatt, characteristic, value, status);
        }

        @SuppressLint("LongLogTag")
        @Override
        public void onCharacteristicRead(final BluetoothGatt gatt, final BluetoothGattCharacteristic characteristic, final int status) {
            final byte[] rawVal = (status == BluetoothGatt.GATT_SUCCESS && characteristic != null) ? characteristic.getValue() : null;
            handleCharacteristicRead(gatt, characteristic, rawVal, status);
        }

        @SuppressLint("LongLogTag")
        private void handleCharacteristicRead(@Nullable final BluetoothGatt gatt, @Nullable final BluetoothGattCharacteristic characteristic, @Nullable final byte[] rawVal, final int status) {
            final UUID charUuid = (characteristic != null) ? characteristic.getUuid() : null;
            final byte[] clonedVal = (status == BluetoothGatt.GATT_SUCCESS && rawVal != null) ? rawVal.clone() : null;
            if (DEBUG) Log.i(TAG, "onCharacteristicRead: " + charUuid);
            mHandler.post(() -> {
                if (gatt == null || gatt.getDevice() == null || characteristic == null) return;
                String address = gatt.getDevice().getAddress();
                if (address == null) return;
                synchronized (BTSearchForNewDevicesEngine.this) {
                    if (mBTGatts.get(address) != gatt) return;
                }
                if (status == BluetoothGatt.GATT_SUCCESS && clonedVal != null) {
                    if (BluetoothConstants.UUID_CHARACTERISTIC_BATTERY_LEVEL.equals(charUuid)) {
                        Integer batteryPercentage = getBatteryDiagnosticLatch(address)
                                .parseAndDiagnose(TAG, address, clonedVal);
                        if (batteryPercentage != null) {
                            if (DEBUG) Log.d(TAG, "got battery percentage: " + batteryPercentage);
                            synchronized (BTSearchForNewDevicesEngine.this) { mBatteryPercentage.put(address, batteryPercentage); }
                        }
                    } else if (BluetoothConstants.UUID_CHARACTERISTIC_MANUFACTURER_NAME.equals(charUuid)) {
                        String manufacturerName = decodeSanitizedString(clonedVal, characteristic);
                        if (DEBUG) Log.d(TAG, "got manufacturer: " + manufacturerName);
                        if (manufacturerName != null) {
                            synchronized (BTSearchForNewDevicesEngine.this) { mManufacturerMap.put(address, manufacturerName); }
                        }
                    } else if (BluetoothConstants.UUID_CHARACTERISTIC_MODEL_NUMBER.equals(charUuid)) {
                        String modelNumber = decodeSanitizedString(clonedVal, characteristic);
                        if (DEBUG) Log.d(TAG, "got model number: " + modelNumber);
                        if (modelNumber != null && PolarOfflineCapabilityStore.hasPolarServiceCapability(mContext, address)) {
                            PolarOfflineCapabilityStore.recordDisMetadata(mContext, address, modelNumber, null);
                        }
                    } else if (BluetoothConstants.UUID_CHARACTERISTIC_SERIAL_NUMBER.equals(charUuid)) {
                        String serialNumber = decodeSanitizedString(clonedVal, characteristic);
                        if (DEBUG) Log.d(TAG, "got serial number: " + serialNumber);
                        if (serialNumber != null && PolarOfflineCapabilityStore.hasPolarServiceCapability(mContext, address)
                                && PolarOfflineCapabilityStore.isValidCanonicalPolarId(serialNumber)) {
                            PolarOfflineCapabilityStore.recordDisMetadata(mContext, address, null, serialNumber);
                            PolarOfflineGattCoordinator.registerDeviceAliases(serialNumber, address);
                        }
                    } else if (BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE.equals(charUuid)) {
                        if (DEBUG) Log.i(TAG, "Received cycling speed and cadence feature");
                        Integer flag = (clonedVal.length >= 1)
                                ? (clonedVal[0] & 0xFF)
                                : characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                        if (flag != null) {
                            DeviceType deviceType = null;
                            switch (flag & 0x03) {
                                case 0x01: deviceType = DeviceType.BIKE_SPEED; break;
                                case 0x02: deviceType = DeviceType.BIKE_CADENCE; break;
                                case 0x03: deviceType = DeviceType.BIKE_SPEED_AND_CADENCE; break;
                            }
                            if (deviceType == getDeviceType()) {
                                if (DEBUG) Log.i(TAG, "FTW: we found a device with the correct device type");
                                synchronized (BTSearchForNewDevicesEngine.this) { mMatchedCscDevices.add(address); }
                            } else if (DEBUG) {
                                Log.i(TAG, "hm, the device type is not correct");
                            }
                        }
                    } else if (BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE.equals(charUuid)
                            && getDeviceType() == DeviceType.BIKE_POWER) {
                        Integer feature = (clonedVal.length >= 4)
                                ? ((clonedVal[0] & 0xFF) | ((clonedVal[1] & 0xFF) << 8)
                                | ((clonedVal[2] & 0xFF) << 16) | ((clonedVal[3] & 0xFF) << 24))
                                : characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, 0);
                        if (feature != null) {
                            synchronized (BTSearchForNewDevicesEngine.this) { mBikePowerFeatureMap.put(address, feature); }
                        }
                    } else {
                        Log.d(TAG, "unknown characteristic: " + charUuid);
                    }
                } else {
                    getBatteryDiagnosticLatch(address).onReadRejected(TAG, address, charUuid, status, clonedVal == null);
                    if (DEBUG) {
                        Log.w(TAG, "onCharacteristicRead failed for " + charUuid + " status: " + status);
                    }
                }
                readNextCharacteristic(address);
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (DEBUG) Log.i(TAG, "onCharacteristicChanged: " + characteristic.getUuid());
            // should never ever be called here
        }
    };

    // Device scan callback.
    /* package */ final ScanCallback mScanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BleScanCoordinator.clearPlatformRejectionBackoff();
            if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S
                    && ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            final BluetoothDevice device = result != null ? result.getDevice() : null;
            final String address = device != null ? device.getAddress() : null;
            if (address == null || address.isEmpty()) return;
            BleAddressTypeStore.recordFromBluetoothDevice(mContext, device, getBuildVersionSdkInt());
            if (DEBUG) Log.i(TAG, "wow, we found a device: address=" + address + ", name=" + device.getName());

            final long sessionGen;
            synchronized (BTSearchForNewDevicesEngine.this) {
                if (mHandledAddresses.contains(address) || mBTGatts.containsKey(address)) return;
                mHandledAddresses.add(address);
                sessionGen = mSessionGeneration;
            }
            connectDiscoveryGattAsync(device, address, sessionGen, false);
        }

        @Override
        public void onScanFailed(int errorCode) {
            Log.e(TAG, "Scan failed with error: " + errorCode);
            scanning = false;
            cancelDeferredScanRetry();
            BleScanCoordinator.recordPlatformScanRejection(errorCode);
            releaseInteractiveDiscoveryToken();
        }
    };

    public BTSearchForNewDevicesEngine(Context context, DeviceType deviceType, IBTSearchForNewDevicesEngineInterface callbackInterface) {
        mContext = context;

        mHandler = new Handler(mContext.getMainLooper());

        mDeviceType = deviceType;
        mCallbackInterface = callbackInterface;

        mBluetoothManager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;

        mDevicesDatabaseManager = DevicesDatabaseManager.getInstance(mContext);
    }

    // 	@Override
    public DeviceType getDeviceType() {
        return mDeviceType;
    }

    /**
     * Appends a characteristic to the device's read queue if and only if both the service
     * and the characteristic exist and are non-null (REQ-CON-018).
     */
    protected void enqueueCharacteristicIfPresent(String address, BluetoothGattService service, UUID charUuid) {
        if (service != null && charUuid != null) {
            BluetoothGattCharacteristic characteristic = service.getCharacteristic(charUuid);
            if (characteristic != null) {
                synchronized (this) {
                    Queue<BluetoothGattCharacteristic> queue = mReadCharacteristicQueue.get(address);
                    if (queue != null) {
                        queue.add(characteristic);
                    }
                }
            }
        }
    }

    private BleBatteryDiagnosticLatch getBatteryDiagnosticLatch(@NonNull String address) {
        BleBatteryDiagnosticLatch latch = mBatteryDiagnosticsByAddress.get(address);
        if (latch == null) {
            BleBatteryDiagnosticLatch created = new BleBatteryDiagnosticLatch();
            BleBatteryDiagnosticLatch existing = mBatteryDiagnosticsByAddress.putIfAbsent(address, created);
            latch = (existing != null) ? existing : created;
        }
        return latch;
    }

    /**
     * Resets and clears all internal connection, discovery, and peripheral metadata maps (REQ-CON-018, REQ-CON-068).
     */
    protected void resetTrackingState() {
        final List<BluetoothGatt> gattsToClose;
        mQuotaExhaustedProbeActive = false;
        cancelDeferredScanRetry();
        synchronized (this) {
            mSessionGeneration++;
            gattsToClose = new ArrayList<BluetoothGatt>(mBTGatts.values());
            mBTGatts.clear();
            mConnectedGattProbes.clear();
            mReadCharacteristicQueue.clear();
            mInformedDevices.clear();
            mNameMap.clear();
            mManufacturerMap.clear();
            mBatteryPercentage.clear();
            mBatteryDiagnosticsByAddress.clear();
            mHandledAddresses.clear();
            mMatchedCscDevices.clear();
            mBikePowerFeatureMap.clear();
        }
        for (final BluetoothGatt btGatt : gattsToClose) {
            if (btGatt != null) {
                mHandler.post(() -> closeGattSafely(btGatt, "reset"));
            } else {
                Log.d(TAG, "WTF: btGatt == null");
            }
        }
    }

    /**
     * Returns the active Android platform API version code.
     *
     * <p>Architectural Role: Overridable in test suites to verify version-gated BLE permission and scan behavior
     * across pre-Android 12 (API &lt; 31) and Android 12+ (API 31+) environments.
     *
     * <p>Threading Constraints: Thread-safe, non-blocking.
     *
     * @return active Android Build SDK version code (Build.VERSION.SDK_INT)
     */
    protected int getBuildVersionSdkInt() {
        return Build.VERSION.SDK_INT;
    }

    /**
     * Initiates asynchronous Bluetooth Low Energy scanning for sensors matching {@link #getDeviceType()}.
     *
     * <p>Architectural Role: Verifies platform permissions (BLUETOOTH_SCAN on API 31+, BLUETOOTH_ADMIN
     * and ACCESS_FINE_LOCATION on API &lt; 31), configures low-latency aggressive scan settings,
     * and registers the BLE scan callback with defensive error handling to prevent state lockups.
     *
     * <p>Threading Constraints: Must be invoked from the main thread or service handler thread.
     */
    @Override
    public void startAsyncSearch() {
        if (DEBUG) Log.i(TAG, "startAsyncSearch()");
        if (scanning) {
            if (DEBUG) Log.i(TAG, "already searching");
            return;
        }
        resetTrackingState();
        releaseInteractiveDiscoveryToken();
        if (DEBUG) Log.i(TAG, "starting to search for " + getDeviceType().name() + " devices");
        if (!hasScanPermission()) return;
        if (mBluetoothAdapter == null || mBluetoothAdapter.getBluetoothLeScanner() == null) {
            Log.e(TAG, "BluetoothLeScanner is null (is Bluetooth on?)");
            return;
        }
        final long expectedGen;
        synchronized (this) { expectedGen = mSessionGeneration; }
        mInteractiveToken = BleScanCoordinator.beginInteractiveDiscovery();
        launchInteractiveScanAttempt(expectedGen, true);
    }

    private boolean hasScanPermission() {
        if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "BLUETOOTH_SCAN permission not granted"); return false;
            }
        } else {
            if (ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_ADMIN) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "BLUETOOTH_ADMIN permission not granted"); return false;
            }
            if (ContextCompat.checkSelfPermission(mContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "ACCESS_FINE_LOCATION permission not granted"); return false;
            }
        }
        return true;
    }

    private void launchInteractiveScanAttempt(final long expectedGen, final boolean probeConnectedOnExhaustion) {
        synchronized (this) { if (mSessionGeneration != expectedGen) return; }
        if (scanning) return;
        if (!hasScanPermission()) {
            releaseInteractiveDiscoveryToken();
            return;
        }
        final BluetoothLeScanner scanner = mBluetoothAdapter != null ? mBluetoothAdapter.getBluetoothLeScanner() : null;
        if (scanner == null) {
            Log.e(TAG, "BluetoothLeScanner is null (is Bluetooth on?)");
            releaseInteractiveDiscoveryToken();
            return;
        }
        final Long quotaTs = BleScanCoordinator.tryAcquireQuotaSlot();
        if (quotaTs == null) {
            Log.w(TAG, "BLE scan quota exhausted; deferring new-device scan (probing connected GATT)");
            mQuotaExhaustedProbeActive = true;
            if (probeConnectedOnExhaustion) probeAlreadyConnectedGattDevices();
            scheduleDeferredScanRetry(expectedGen);
            return;
        }
        mQuotaExhaustedProbeActive = false;
        scanning = true;
        if (getDeviceType() == DeviceType.HRM) PolarOfflineGattCoordinator.disconnectUnpairedSessions(mContext);
        List<ScanFilter> filters = buildScanFilters(getDeviceType());
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT).build();
        try {
            scanner.startScan(filters, settings, mScanCallback);
            if (probeConnectedOnExhaustion) probeAlreadyConnectedGattDevices();
        } catch (SecurityException | IllegalStateException e) {
            Log.e(TAG, "Failed to start BLE scan: " + e.getMessage(), e);
            BleScanCoordinator.rollbackQuotaSlot(quotaTs);
            releaseInteractiveDiscoveryToken();
            scanning = false;
        }
    }

    private void scheduleDeferredScanRetry(final long expectedGen) {
        cancelDeferredScanRetry();
        final long delayMs = Math.max(1L,
                BleScanCoordinator.nextAvailableSlotDelayMs(BleScanCoordinator.ScanPriority.INTERACTIVE));
        final Runnable retry = () -> {
            mDeferredScanRetryRunnable = null;
            final boolean active;
            synchronized (this) { active = mSessionGeneration == expectedGen; }
            if (active && mQuotaExhaustedProbeActive && !scanning) launchInteractiveScanAttempt(expectedGen, false);
        };
        mDeferredScanRetryRunnable = retry;
        if (mHandler != null) {
            try { mHandler.postDelayed(retry, delayMs); } catch (RuntimeException e) {
                Log.w(TAG, "Unable to schedule deferred BLE discovery retry: " + e.getMessage());
            }
        }
    }

    private void cancelDeferredScanRetry() {
        final Runnable pending = mDeferredScanRetryRunnable;
        mDeferredScanRetryRunnable = null;
        if (pending != null && mHandler != null) {
            try { mHandler.removeCallbacks(pending); } catch (RuntimeException ignored) { /* unstubbed test Handler */ }
        }
    }

    private void releaseInteractiveDiscoveryToken() {
        final BleScanCoordinator.InteractiveDiscoveryToken token = mInteractiveToken;
        mInteractiveToken = null;
        if (token != null) BleScanCoordinator.endInteractiveDiscovery(token);
    }

    /**
     * Enumerates BLE peripherals already connected at the Android GATT profile layer so unpaired
     * sensors that suppressed advertisements while connected (e.g., Polar Verity Sense) can be
     * rediscovered without power-cycling ({@code ATT-9155}, {@code REQ-CON-054.2}).
     */
    protected void probeAlreadyConnectedGattDevices() {
        if (mBluetoothManager == null) {
            return;
        }
        if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }
        final List<BluetoothDevice> connectedDevices;
        try {
            connectedDevices = mBluetoothManager.getConnectedDevices(BluetoothProfile.GATT);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to enumerate connected GATT devices: " + e.getMessage());
            return;
        }
        if (connectedDevices == null || connectedDevices.isEmpty()) {
            return;
        }
        for (final BluetoothDevice device : connectedDevices) {
            if (device == null) {
                continue;
            }
            final String address = device.getAddress();
            if (address == null || address.isEmpty() || isAlreadyPairedInDb(address)) continue;
            final long sessionGen;
            synchronized (this) {
                if (mHandledAddresses.contains(address) || mBTGatts.containsKey(address)) continue;
                mHandledAddresses.add(address);
                mConnectedGattProbes.add(address);
                sessionGen = mSessionGeneration;
            }
            connectDiscoveryGattAsync(device, address, sessionGen, true);
        }
    }

    private void connectDiscoveryGattAsync(final BluetoothDevice device, final String address, final long sessionGen, final boolean isConnectedProbe) {
        mHandler.post(() -> {
            if (DEBUG) Log.i(TAG, "trying to connect to Gatt");
            boolean denied = getBuildVersionSdkInt() >= Build.VERSION_CODES.S
                    && ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED;
            if ((isConnectedProbe && !scanning && !mQuotaExhaustedProbeActive) || denied) {
                synchronized (BTSearchForNewDevicesEngine.this) {
                    if (sessionGen == mSessionGeneration) {
                        if (isConnectedProbe) mConnectedGattProbes.remove(address);
                        mHandledAddresses.remove(address);
                    }
                }
                return;
            }
            synchronized (BTSearchForNewDevicesEngine.this) {
                if (sessionGen != mSessionGeneration || !mHandledAddresses.contains(address) || mBTGatts.containsKey(address)) return;
            }
            BluetoothGatt gatt = null;
            try {
                gatt = device.connectGatt(mContext, false, mGattCallback, BluetoothDevice.TRANSPORT_LE);
            } catch (RuntimeException e) {
                Log.w(TAG, "Failed connecting discovery GATT for " + address + ": " + e.getMessage());
            }
            boolean closeStaleGatt = false;
            synchronized (BTSearchForNewDevicesEngine.this) {
                boolean active = (!isConnectedProbe || scanning || mQuotaExhaustedProbeActive)
                        && sessionGen == mSessionGeneration
                        && mHandledAddresses.contains(address)
                        && !mBTGatts.containsKey(address);
                if (gatt != null && active) {
                    mBTGatts.put(address, gatt);
                } else {
                    if (gatt != null) closeStaleGatt = true;
                    if (sessionGen == mSessionGeneration) {
                        if (isConnectedProbe) mConnectedGattProbes.remove(address);
                        mHandledAddresses.remove(address);
                    }
                }
            }
            if (closeStaleGatt) closeGattSafely(gatt, address);
        });
    }

    private boolean isAlreadyPairedInDb(String address) {
        if (mDevicesDatabaseManager == null) {
            return false;
        }
        try {
            if (!mDevicesDatabaseManager.isBluetoothDeviceInDB(mDeviceType, address)) {
                return false;
            }
            long deviceId = mDevicesDatabaseManager.getDeviceId(mDeviceType, address);
            return deviceId > 0 && mDevicesDatabaseManager.isPaired(deviceId);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasTargetServiceForConnectedProbe(BluetoothGatt gatt) {
        if (gatt == null) {
            return false;
        }
        UUID serviceUuid = BluetoothConstants.getServiceUUID(mDeviceType);
        if (serviceUuid != null && gatt.getService(serviceUuid) != null) {
            return true;
        }
        if (mDeviceType == DeviceType.BIKE_RADAR) {
            return gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) != null
                    || gatt.getService(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER) != null;
        }
        return false;
    }

    private void closeNonMatchingConnectedProbe(String address, BluetoothGatt expectedGatt) {
        if (address == null || expectedGatt == null) return;
        final boolean matched;
        synchronized (this) {
            matched = (mBTGatts.get(address) == expectedGatt);
            if (matched) {
                mConnectedGattProbes.remove(address);
                mBTGatts.remove(address);
                mReadCharacteristicQueue.remove(address);
            }
        }
        if (matched) closeGattSafely(expectedGatt, address);
    }

    /** Releases and closes a peripheral's discovery {@link BluetoothGatt} without stopping scan ({@code REQ-CON-068.1}). */
    protected void releaseDiscoveryGatt(String address) {
        final BluetoothGatt gatt;
        synchronized (this) { gatt = mBTGatts.get(address); }
        if (gatt != null) releaseDiscoveryGatt(address, gatt);
    }

    protected boolean releaseDiscoveryGatt(String address, BluetoothGatt expectedGatt) {
        if (address == null || expectedGatt == null) return false;
        final boolean released;
        synchronized (this) {
            released = (mBTGatts.get(address) == expectedGatt);
            if (released) {
                mBTGatts.remove(address);
                Queue<BluetoothGattCharacteristic> queue = mReadCharacteristicQueue.get(address);
                if (queue != null) queue.clear();
                mConnectedGattProbes.remove(address);
            }
        }
        if (released) closeGattSafely(expectedGatt, address);
        return released;
    }

    private void handleFailedProbeGatt(String address, BluetoothGatt gatt) {
        if (address == null || gatt == null) {
            return;
        }
        final boolean matched;
        synchronized (this) {
            matched = (mBTGatts.get(address) == gatt);
            if (matched) {
                mBTGatts.remove(address);
                mReadCharacteristicQueue.remove(address);
                mConnectedGattProbes.remove(address);
                mMatchedCscDevices.remove(address);
                mBikePowerFeatureMap.remove(address);
                if (!mInformedDevices.containsKey(address)) {
                    mHandledAddresses.remove(address);
                }
            }
        }
        if (matched) {
            closeGattSafely(gatt, address);
        }
    }

    protected void closeGattSafely(BluetoothGatt gatt, String address) {
        if (gatt == null) {
            return;
        }
        if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            gatt.disconnect();
        } catch (RuntimeException e) {
            Log.w(TAG, "Error disconnecting discovery GATT for " + address + ": " + e.getMessage());
        } finally {
            try {
                gatt.close();
            } catch (RuntimeException e) {
                Log.w(TAG, "Error closing discovery GATT for " + address + ": " + e.getMessage());
            }
        }
    }

    /**
     * Terminates active Bluetooth Low Energy peripheral discovery and resets internal tracking state.
     *
     * <p>Architectural Role: Deregisters the active BLE scan callback with defensive error handling
     * (catching platform {@link SecurityException} or {@link IllegalStateException} if Bluetooth was disabled
     * or permissions were revoked concurrently) and guarantees clean teardown via {@link #resetTrackingState()}.
     *
     * <p>Threading Constraints: May be called from any thread; internal GATT disconnections are scheduled via handler.
     */
    private static String decodeSanitizedString(byte[] clonedVal, BluetoothGattCharacteristic characteristic) {
        if (clonedVal.length > 0) {
            return BleDisStringSanitizer.sanitize(new String(clonedVal, java.nio.charset.StandardCharsets.UTF_8));
        }
        return BleDisStringSanitizer.readSanitizedString(characteristic);
    }

    @Override
    public void stopAsyncSearch() {
        if (DEBUG) Log.i(TAG, "stopAsyncSearch()");
        mQuotaExhaustedProbeActive = false;
        cancelDeferredScanRetry();
        try {
            final boolean wasScanning = scanning;
            scanning = false;
            if (wasScanning) {
                final boolean hasScanPerm = getBuildVersionSdkInt() < Build.VERSION_CODES.S
                        || ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_SCAN)
                                == PackageManager.PERMISSION_GRANTED;
                final BluetoothLeScanner scanner = (hasScanPerm && mBluetoothAdapter != null)
                        ? mBluetoothAdapter.getBluetoothLeScanner()
                        : null;
                if (scanner != null) {
                    try {
                        scanner.stopScan(mScanCallback);
                    } catch (SecurityException | IllegalStateException e) {
                        Log.w(TAG, "Failed to stop BLE scan: " + e.getMessage(), e);
                    }
                }
            }
            resetTrackingState();
        } finally {
            releaseInteractiveDiscoveryToken();
        }
    }

    protected void newDeviceFound(String address) {
        final String name;
        final String manufacturer;
        final int battery;
        synchronized (this) {
            if (mInformedDevices.containsKey(address)) {
                return;
            }
            mInformedDevices.put(address, true);
            name = mNameMap.get(address);
            manufacturer = mManufacturerMap.get(address);
            battery = mBatteryPercentage.containsKey(address) ? mBatteryPercentage.get(address) : -1;
        }
        mCallbackInterface.onNewDeviceFound(getDeviceType(), address, name, manufacturer, battery);
    }

    protected void readNextCharacteristic(final String address) {
        if (DEBUG) Log.i(TAG, "readNextCharacteristic: " + address);

        final BluetoothGatt gatt;
        final boolean hasMore;
        final BluetoothGattCharacteristic characteristic;
        synchronized (this) {
            gatt = mBTGatts.get(address);
            if (gatt == null) {
                Log.d(TAG, "WTF: gatt == null!");
                return;
            }
            Queue<BluetoothGattCharacteristic> queue = mReadCharacteristicQueue.get(address);
            hasMore = (queue != null && !queue.isEmpty());
            characteristic = hasMore ? queue.poll() : null;
        }

        if (hasMore) {
            if (DEBUG) Log.i(TAG, "queue is not empty, so we read the next characteristic");
            if (characteristic != null) {
                if (DEBUG) Log.i(TAG, "UUID of characteristic: " + characteristic.getUuid());
                mHandler.post(() -> {
                    if (getBuildVersionSdkInt() >= Build.VERSION_CODES.S
                            && ContextCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                        return;
                    }
                    synchronized (BTSearchForNewDevicesEngine.this) {
                        if (mBTGatts.get(address) != gatt) return;
                    }
                    boolean success = false;
                    try {
                        success = gatt.readCharacteristic(characteristic);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "readCharacteristic threw for " + characteristic.getUuid() + ": " + e.getMessage());
                    }
                    if (!success) {
                        if (DEBUG) Log.w(TAG, "readCharacteristic failed to enqueue for: " + characteristic.getUuid());
                        readNextCharacteristic(address);
                    }
                });
            } else {
                readNextCharacteristic(address);
            }
        }
        // queue is empty => evaluate target-service checks before releasing discovery GATT, then notify (REQ-CON-068.1)
        else {
            final boolean shouldNotify;
            if (mDeviceType == DeviceType.BIKE_CADENCE || mDeviceType == DeviceType.BIKE_SPEED
                    || mDeviceType == DeviceType.BIKE_SPEED_AND_CADENCE) {
                synchronized (this) {
                    shouldNotify = mMatchedCscDevices.contains(address);
                }
            } else if (mDeviceType == DeviceType.BIKE_POWER) {
                final boolean hasPowerFeature;
                synchronized (this) {
                    hasPowerFeature = mBikePowerFeatureMap.containsKey(address);
                }
                shouldNotify = hasPowerFeature
                        || gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER)) != null;
            } else if (mDeviceType == DeviceType.BIKE_RADAR) {
                shouldNotify = gatt.getService(BluetoothConstants.UUID_SERVICE_RADAR) != null
                        || gatt.getService(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER) != null;
            } else {
                if (mDeviceType == DeviceType.HRM) {
                    boolean hasPmd = gatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PMD) != null;
                    boolean hasPftp = gatt.getService(BluetoothConstants.UUID_SERVICE_POLAR_PFTP) != null;
                    boolean hasHrService = gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.HRM)) != null;
                    if (hasPmd || hasPftp || hasHrService) {
                        PolarOfflineCapabilityStore.recordGattServiceCapabilities(mContext, address, hasPmd, hasPftp);
                    }
                }
                shouldNotify = true;
            }

            if (releaseDiscoveryGatt(address, gatt) && shouldNotify) {
                newDeviceFound(address);
                if (mDeviceType == DeviceType.BIKE_POWER) {
                    final Integer powerFeature;
                    synchronized (this) {
                        powerFeature = mBikePowerFeatureMap.remove(address);
                    }
                    if (powerFeature != null && mDevicesDatabaseManager != null) {
                        long deviceId = mDevicesDatabaseManager.getDeviceId(DeviceType.BIKE_POWER, address);
                        if (deviceId > 0) {
                            int mergedFlags = mDevicesDatabaseManager.getBikePowerSensorFlags(deviceId)
                                    | BTLEBikePowerDevice.btFeature2BikePowerSensorFlags(powerFeature);
                            mDevicesDatabaseManager.putBikePowerSensorFlags(deviceId, mergedFlags);
                        }
                    }
                }
            }
        }
    }

    /**
     * Constructs Bluetooth LE scan filters scoped to the target device type (REQ-CON-028.3).
     */
    protected List<ScanFilter> buildScanFilters(DeviceType deviceType) {
        UUID serviceUuid = BluetoothConstants.getServiceUUID(deviceType);
        if (serviceUuid == null) {
            return null;
        }
        if (deviceType == DeviceType.BIKE_RADAR) {
            ParcelUuid radarUuid = new ParcelUuid(serviceUuid);
            ParcelUuid memberUuid = new ParcelUuid(BluetoothConstants.UUID_SERVICE_GARMIN_MEMBER);
            return java.util.Arrays.asList(
                    new ScanFilter.Builder().setServiceUuid(radarUuid).build(),
                    new ScanFilter.Builder().setServiceData(radarUuid, null).build(),
                    new ScanFilter.Builder().setServiceUuid(memberUuid).build(),
                    new ScanFilter.Builder().setServiceData(memberUuid, null).build()
            );
        }
        return Collections.singletonList(new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(serviceUuid))
                .build());
    }

    public interface IBTSearchForNewDevicesEngineInterface {
        void onSearchStopped();

        void onNewDeviceFound(DeviceType deviceType,
                              String BluetoothMACAddress,
                              String name,
                              String manufacturer,
                              int batteryPercentage);
    }

}
