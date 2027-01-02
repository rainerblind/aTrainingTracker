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

package com.atrainingtracker.banalservice;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.util.LifecycleUtils;
import com.atrainingtracker.banalservice.devices.DeviceManager;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlBridge;
import com.atrainingtracker.banalservice.devices.ant_plus.AntAdapterAvailabilityTracker;
import com.atrainingtracker.banalservice.devices.MyDevice;
import com.atrainingtracker.banalservice.devices.MyRemoteDevice;
import com.atrainingtracker.banalservice.devices.RrBeatListener;
import com.atrainingtracker.banalservice.sensor.MyAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.ProxySensor;
import com.atrainingtracker.banalservice.sensor.SensorData;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator;
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository;
import com.atrainingtracker.banalservice.filters.FilterData;
import com.atrainingtracker.banalservice.filters.FilterManager;
import com.atrainingtracker.banalservice.filters.FilteredSensorData;
import com.atrainingtracker.banalservice.odometry.AltitudeSource;
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary;
import com.atrainingtracker.banalservice.odometry.MultisportTransitionBridge;
import com.atrainingtracker.banalservice.odometry.MultisportTransitionEvent;
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge;
import com.atrainingtracker.banalservice.odometry.VehicleDrivingDetector;
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc;

import java.util.EnumSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import static com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_NEW_LAP;
import static com.atrainingtracker.trainingtracker.TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import javax.annotation.Nullable;

public class BANALService
        extends Service {
    private static final boolean DEBUG = BuildConfig.DEBUG;

    /**
     * the Log TAG
     */
    public static final String TAG = "BANALService";
    public static final double METER_PER_MILE = 1609.344;
    public static final double METER_PER_FOOT = 0.3048;

    public static final double DEFAULT_BIKE_CALIBRATION_FACTOR = 2.1;
    public static final double MIN_SPEED = 0.001;
    public static final int MAX_PACE = 10;

    // TODO: reorganize: All Strings/Intents that are used globally, must be moved to TrainingApplication.
    // TODO: only those, that are only used within BANALService stay here
    //
    // TODO: work with Broadcasts (and helper methods to send these broadcasts -> TrainingApplication.requestStartTracking())
    // TODO: naming: prefix REQUEST when initiated by the user...

    // TODO: super strange/complex might be solved later


    // TODO: rename them because they have nothing to do with tracking???
    // public static final String START_TRACKING_INTENT             = "com.atrainingtracker.banalservice.START_TRACKING_INTENT";
    public static final String SPORT_TYPE_CHANGED_BY_USER_INTENT = "com.atrainingtracker.banalservice.SPORT_TYPE_CHANGED_BY_USER_INTENT";
    public static final String MULTISPORT_TRANSITION_INTENT = "com.atrainingtracker.banalservice.MULTISPORT_TRANSITION_INTENT";
    public static final String COLD_START_SPORT_ESTABLISHED_INTENT = "com.atrainingtracker.banalservice.COLD_START_SPORT_ESTABLISHED_INTENT";
    public static final String VEHICLE_DRIVING_DETECTED_INTENT = "com.atrainingtracker.banalservice.VEHICLE_DRIVING_DETECTED_INTENT";

    public static final String LAP_SUMMARY = "com.atrainingtracker.banalservice.LAP_SUMMARY";
    public static final String PREV_LAP_NR = "com.atrainingtracker.banalservice.PREV_LAP_NR";
    public static final String PREV_LAP_TIME_S = "com.atrainingtracker.banalservice.PREV_LAP_TIME_S";
    public static final String PREV_LAP_TIME_STRING = "com.atrainingtracker.banalservice.PREV_LAP_TIME_STRING";
    public static final String PREV_LAP_DISTANCE_m = "com.atrainingtracker.banalservice.PREV_LAP_DISTANCE_m";
    public static final String PREV_LAP_DISTANCE_STRING = "com.atrainingtracker.banalservice.PREV_LAP_DISTANCE_STRING";
    public static final String PREV_LAP_SPEED_mps = "com.atrainingtracker.banalservice.PREV_LAP_SPEED_mps";
    public static final String PREV_LAP_SPEED_STRING = "com.atrainingtracker.banalservice.PREV_LAP_SPEED_STRING";
    public static final String IS_PAUSE = "com.atrainingtracker.banalservice.IS_PAUSE";

    public static final String NEW_TIME_EVENT_INTENT = "com.atrainingtracker.banalservice.NEW_TIME_EVENT_INTENT";
    // public static final String START_TIMER_INTENT    = "de.rainerblind.banalservice.START_TIMER_INTENT";
    // public static final String STOP_TIMER_INTENT     = "de.rainerblind.banalservice.STOP_TIMER_INTENT";

    public static final String RESET_ACCUMULATORS_INTENT = "com.atrainingtracker.banalservice.RESET_ACCUMULATORS_INTENT";
    /** Optional boolean extra on {@link #RESET_ACCUMULATORS_INTENT} to clear manual sport lock at session end ({@code REQ-SEN-043.1}). */
    public static final String EXTRA_CLEAR_USER_SPORT_SELECTION = "com.atrainingtracker.banalservice.EXTRA_CLEAR_USER_SPORT_SELECTION";

    public static final String PAIRING_CHANGED = "com.atrainingtracker.banalservice.PAIRING_CHANGED";
    public static final String PAIRED = "com.atrainingtracker.banalservice.PAIRED";
    public static final String POLAR_LIVE_IMU_CHANGED = "com.atrainingtracker.banalservice.POLAR_LIVE_IMU_CHANGED";
    public static final String POLAR_LIVE_IMU_ENABLED = "com.atrainingtracker.banalservice.POLAR_LIVE_IMU_ENABLED";
    public static final String POLAR_PPI_ENABLED = "com.atrainingtracker.banalservice.POLAR_PPI_ENABLED";

    public static final String SENSORS_CHANGED = "com.atrainingtracker.banalservice.SENSORS_CHANGED";

    public static final String LOCATION_AVAILABLE_INTENT = "com.atrainingtracker.banalservice.GPS_AVAILABLE_INTENT";
    public static final String LOCATION_UNAVAILABLE_INTENT = "com.atrainingtracker.banalservice.GPS_UNAVAILABLE_INTENT";
    public static final String NEW_LOCATION_INTENT = "com.atrainingtracker.banalservice.NEW_LOCATION_INTENT";
    public static final String LOCATION_PROVIDER = "com.atrainingtracker.banalservice.LOCATION_PROVIDER";
    public static final String LATITUDE = "com.atrainingtracker.banalservice.LATITUDE";
    public static final String LONGITUDE = "com.atrainingtracker.banalservice.LONGITUDE";

    // public static final String START_SEARCHING_INTENT                 = "com.trainingtracker.banalservice.START_SEARCHING_INTENT";
    // now, via REQUEST_SEARCH_FOR_PAIRED_DEVICES (or similar)

    public static final String START_SEARCHING_FOR_NEW_DEVICES_INTENT = "com.trainingtracker.banalservice.START_SEARCHING_FOR_NEW_DEVICES_INTENT";
    public static final String STOP_SEARCHING_FOR_NEW_DEVICES_INTENT = "com.trainingtracker.banalservice.STOP_SEARCHING_FOR_NEW_DEVICES_INTENT";
    public static final String NEW_DEVICE_FOUND_INTENT = "com.trainingtracker.banalservice.NEW_DEVICE_FOUND_INTENT";  // send when a non paired device is found!

    public static final String SEARCHING_STARTED_FOR_ONE_INTENT = "com.trainingtracker.banalservice.SEARCHING_STARTED_FOR_ONE_INTENT";
    public static final String DEVICE_TYPE = "com.trainingtracker.banalservice.DEVICE_TYPE";
    public static final String DEVICE_ID = "com.trainingtracker.banalservice.DEVICE_ID";
    public static final String DEVICE_NAME = "com.trainingtracker.banalservice.DEVICE_NAME";
    public static final String PROTOCOL = "com.trainingtracker.banalservice.PROTOCOL";

    public static final String SEARCHING_STOPPED_FOR_ONE_INTENT = "com.trainingtracker.banalservice.SEARCHING_STOPPED_FOR_ONE_INTENT";
    public static final String SEARCHING_FINISHED_SUCCESS = "com.trainingtracker.banalservcie.SEARCHING_FINISHED_SUCCESS";

    public static final String SEARCHING_STARTED_FOR_ALL_INTENT = "com.trainingtracker.banalservice.SEARCHING_STARTED_FOR_ALL_INTENT";
    public static final String SEARCHING_FINISHED_FOR_ALL_INTENT = "com.trainingtracker.banalservice.SEARCHING_FINISHED_FOR_ALL_INTENT";
    public static final String EXTRA_SEARCH_DEVICE_TYPE = "com.atrainingtracker.banalservice.EXTRA_SEARCH_DEVICE_TYPE";
    /** Optional boolean extra on {@code REQUEST_START_SEARCH_FOR_PAIRED_DEVICES} marking explicit manual search ({@code REQ-CON-079.3}). */
    public static final String EXTRA_MANUAL_SEARCH = "com.atrainingtracker.banalservice.EXTRA_MANUAL_SEARCH";

    public static final String CALIBRATION_FACTOR_CHANGED = "com.trainingtracker.banalservice.CALIBRATION_FACTOR_CHANGED";
    public static final String CALIBRATION_FACTOR = "com.trainingtracker.banalservice.CALIBRATION_FACTOR";

    public static final String URI_ANT_RADIO_SERVICE = "com.dsi.ant.service.socket";
    public static final String URI_ANT_USB_SERVICE = "com.dsi.ant.usbservice";

    public static final int INIT_LAP_NR = 1;
    private static volatile Context cServiceContext;
    @SuppressLint("StaticFieldLeak") // Cleared in onDestroy(); exposes active sport context while keeping getServiceContext() leak-free.
    private static volatile BANALService cServiceInstance;
    private static volatile DeviceManager cDeviceManager;
    private static volatile MySensorManager cSensorManager;
    private static volatile FilterManager cFilterManager;
    protected volatile ActivityType mActivityTypeMax = ActivityType.getDefaultActivityType();
    private volatile boolean mIsIndoorMode = false;

    @Nullable
    public static Context getServiceContext() {
        return cServiceContext;
    }

    @Nullable
    public static MySensorManager getSensorManager() {
        return cSensorManager;
    }

    @VisibleForTesting
    public static void setSensorManagerForTesting(@Nullable MySensorManager sensorManager) {
        cSensorManager = sensorManager;
    }

    @VisibleForTesting
    public static void setServiceContextForTesting(@Nullable Context context) {
        cServiceContext = context;
    }

    @VisibleForTesting
    public static void setServiceInstanceForTesting(@Nullable BANALService service) {
        cServiceInstance = service;
    }

    /***********************************************************************************************/

    public static boolean getDebug(boolean defaultVal) {
        return DEBUG && defaultVal;
    }

    protected BroadcastReceiver mStartSearchForPairedDevices = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && intent.getBooleanExtra(EXTRA_MANUAL_SEARCH, false)) {
                AntAdapterAvailabilityTracker.reset();
            }
            startSearchForPairedDevices(parseSearchDeviceTypeFilter(intent));
        }
    };

    @Nullable
    private static DeviceType parseSearchDeviceTypeFilter(@Nullable Intent intent) {
        if (intent == null) return null;
        DeviceType parsed = DeviceType.fromPersistedNameOrNull(intent.getStringExtra(EXTRA_SEARCH_DEVICE_TYPE));
        return (parsed == DeviceType.ALL) ? null : parsed;
    }
    protected BroadcastReceiver mNewLapReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            newLap(intent.getBooleanExtra(IS_PAUSE, false));
        }
    };
    protected BroadcastReceiver mResetAccumulatorsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            clearInferredSportTelemetry();
            if (intent != null && intent.getBooleanExtra(EXTRA_CLEAR_USER_SPORT_SELECTION, false)) {
                clearUserSelectedSportType(false);
            }
            try {
                FootPodCalibrationSessionCoordinator coordinator = FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull();
                if (coordinator == null && context != null) {
                    Context appCtx = context.getApplicationContext();
                    if (appCtx != null) coordinator = FootPodCalibrationSessionCoordinator.getInstance(appCtx);
                }
                if (coordinator != null) coordinator.syncActiveFactorsAsync();
            } catch (Throwable ignored) {
                // Absorb null/unattached Context or coordinator faults so accumulator reset never aborts (REQ-SEN-044.6).
            }
        }
    };
    private static final class UserSportSelection {
        static final UserSportSelection NONE = new UserSportSelection(-1L, BSportType.UNKNOWN, false);
        final long sportTypeId;
        @NonNull final BSportType bSportType;
        final boolean isDetailed;
        UserSportSelection(long sportTypeId, @NonNull BSportType bSportType, boolean isDetailed) {
            this.sportTypeId = sportTypeId;
            this.bSportType = bSportType;
            this.isDetailed = isDetailed;
        }
    }
    // Kept synchronized alongside mUserSportSelection for DetailedDesignParityContractTest reflection parity.
    @SuppressWarnings("PMD.UnusedPrivateField")
    private volatile long mUserSelectedSportTypeId = -1;
    @NonNull
    private volatile BSportType mUserSelectedBSportType = BSportType.UNKNOWN;
    private volatile boolean mHaveUserSelectedSportType = false;
    @NonNull
    private volatile UserSportSelection mUserSportSelection = UserSportSelection.NONE;
    private final Object mUserSportLock = new Object();
    private volatile boolean mIsDestroyed = false;
    private final AtomicLong mSportSelectionGeneration = new AtomicLong(0L);
    private final Object mDbExecutorLock = new Object();
    @Nullable
    private volatile ExecutorService mOwnedDbExecutor = null;
    @Nullable
    private volatile Executor mDbExecutorOverride = null;

    @VisibleForTesting
    public void setDbExecutorForTesting(@Nullable Executor executor) { mDbExecutorOverride = executor; }

    @Nullable
    private Executor resolveDbExecutor() {
        if (mIsDestroyed) return null;
        Executor override = mDbExecutorOverride;
        if (override != null) return override;
        boolean hasMain = false;
        try { hasMain = Looper.getMainLooper() != null && this.getClass() == BANALService.class && !"robolectric".equalsIgnoreCase(android.os.Build.FINGERPRINT); } catch (Throwable ignored) { }
        if (!hasMain) return Runnable::run;
        synchronized (mDbExecutorLock) {
            if (mIsDestroyed) return null;
            ExecutorService exec = mOwnedDbExecutor;
            if (exec == null || exec.isShutdown()) {
                mOwnedDbExecutor = exec = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "BANAL-DB-IO"); t.setDaemon(true); return t; });
            }
            return exec;
        }
    }

    private void submitDbTask(@NonNull Runnable task) {
        if (mIsDestroyed) return;
        Executor exec = resolveDbExecutor();
        if (exec == null) return;
        try { exec.execute(task); } catch (java.util.concurrent.RejectedExecutionException e) { Log.d(TAG, "Ignoring DB task during BANALService teardown"); }
    }
    @NonNull
    private volatile BSportType mInferredBSportType = BSportType.UNKNOWN;
    @NonNull
    private volatile BSportType mMultisportBSportType = BSportType.UNKNOWN;
    @NonNull
    private volatile BSportType mResolvedBSportType = BSportType.UNKNOWN;
    @Nullable
    private volatile MovingSpeedSummary mMovingSpeedSummary = null;
    @NonNull
    private final VehicleDrivingDetector mVehicleDrivingDetector = new VehicleDrivingDetector();
    private volatile boolean mVehicleDrivingAlertDismissed = false;
    private final com.atrainingtracker.banalservice.devices.ClockTickListener mVehicleDrivingClockTickListener =
            snapshot -> VehicleDrivingBridge.evaluateOnClockTick(BANALService.this, snapshot);
    private final com.atrainingtracker.banalservice.devices.ClockTickListener mItpmsClockTickListener =
            snapshot -> com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.onClockTick(BANALService.this, snapshot);
    private final MySensorManager.WheelMeasurementListener mItpmsWheelMeasurementListener =
            com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.createWheelMeasurementListener();

    @VisibleForTesting
    com.atrainingtracker.banalservice.devices.ClockTickListener getItpmsClockTickListenerForTesting() {
        return mItpmsClockTickListener;
    }

    @VisibleForTesting
    MySensorManager.WheelMeasurementListener getItpmsWheelMeasurementListenerForTesting() {
        return mItpmsWheelMeasurementListener;
    }

    public static long getDefaultSportTypeId() {
        return SportTypesRepository.getDefaultSportTypeId();
    }

    public static boolean isANTPluginServiceInstalled(Context context) {
        if (DEBUG)
            Log.d(TAG, "plugin Service Version: " + AntPluginPcc.getInstalledPluginsVersionString(context));
        return AntPluginPcc.getInstalledPluginsVersionString(context) != null;
    }

    public static boolean isANTRadioServiceInstalled() {
        return TrainingApplication.isAppInstalled(URI_ANT_RADIO_SERVICE);
    }

    public static boolean isANTUSBServiceInstalled() {
        return TrainingApplication.isAppInstalled(URI_ANT_USB_SERVICE);
    }

    public static boolean hasUsbHostFeature(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
    }

    public static boolean areAllANTServicesInstalled(Context context) {
        return isANTPluginServiceInstalled(context)
                && isANTRadioServiceInstalled()
                // && hasUsbHostFeature(context)
                && isANTUSBServiceInstalled();
    }

    /** Checks BLE GATT connect permission: true on API 26–30; BLUETOOTH_CONNECT on API 31+ ({@code REQ-STB-051.3}). */
    @SuppressLint("InlinedApi")
    public static boolean hasBluetoothConnectPermission(@Nullable Context context) {
        return hasBluetoothConnectPermission(context, Build.VERSION.SDK_INT);
    }

    @VisibleForTesting
    @SuppressLint("InlinedApi")
    public static boolean hasBluetoothConnectPermission(@Nullable Context context, int sdkInt) {
        if (context == null) return false;
        if (sdkInt < Build.VERSION_CODES.S) return true;
        return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isProtocolSupported(Context context, Protocol protocol) {
        return isProtocolSupported(context, protocol, Build.VERSION.SDK_INT);
    }

    @VisibleForTesting
    public static boolean isProtocolSupported(Context context, Protocol protocol, int sdkInt) {
        if (context == null || protocol == null) return false;
        switch (protocol) {
            case ANT_PLUS:
                return areAllANTServicesInstalled(context); // TODO: more precise test possible?
            case BLUETOOTH_LE:  // HW available and have the permission.
                return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
                        && hasBluetoothConnectPermission(context, sdkInt);
            default:
                return false;
        }
    }

    /* filtered stuff */
    @VisibleForTesting
    public static void setFilterManager(FilterManager filterManager) {
        cFilterManager = filterManager;
    }

    public static void createFilter(FilterData filterData) {
        FilterManager filterManager = cFilterManager;
        if (filterManager != null) {
            filterManager.createFilter(filterData);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> FilteredSensorData<T> getFilteredSensorData(FilterData filterData) {
        FilterManager filterManager = cFilterManager;
        return filterManager != null ? (FilteredSensorData<T>) filterManager.getFilteredSensorData(filterData) : null;
    }

    protected static List<FilteredSensorData<?>> getAllFilteredSensorData() {
        FilterManager filterManager = cFilterManager;
        return filterManager != null ? filterManager.getAllFilteredSensorData() : new LinkedList<>();
    }

    /**
     * Shifts buffered values in the specified filter uniformly by delta (REQ-FIL-012.6, ATT-5373).
     */
    public static void shiftFilter(FilterData filterData, double delta) {
        FilterManager filterManager = cFilterManager;
        if (filterManager != null) {
            filterManager.shiftFilter(filterData, delta);
        }
    }

    /**
     * Clears and reseeds the specified filter with a new baseline value (REQ-FIL-012.5, ATT-5373).
     */
    public static void reseedFilter(FilterData filterData, Number value) {
        FilterManager filterManager = cFilterManager;
        if (filterManager != null) {
            filterManager.reseedFilter(filterData, value);
        }
    }

    /* non-filtered stuff */  // outdated?
    protected static SensorData getSensorData(SensorType sensorType) {
        if (DEBUG) Log.d(TAG, "getBestSensorData(" + sensorType.name() + ")");

        MySensorManager sensorManager = cSensorManager;
        if (sensorManager == null) {
            return null;
        }
        MySensor sensor = sensorManager.getSensor(sensorType);
        if (sensor instanceof ProxySensor && ((ProxySensor<?>) sensor).getSourceSensor() == null) {
            return null;
        }
        return sensor == null ? null : sensor.getSensorData();
    }

    public static boolean isSearching() {
        DeviceManager dm = cDeviceManager;
        boolean searching = dm != null && dm.isSearchingForARemoteDevice();
        if (DEBUG) Log.d(TAG, "isSearching(): returning " + searching);
        return searching;
    }

    @Nullable
    public static DeviceManager getDeviceManager() {
        return cDeviceManager;
    }

    private static final PowerMeterControlBridge sPowerMeterControlBridge = new PowerMeterControlBridge();
    @NonNull public static PowerMeterControlBridge getPowerMeterControlBridge() { return sPowerMeterControlBridge; }

    /**
     * Returns the currently active [BSportType] from the live [BANALService] instance or its [DeviceManager].
     */
    @NonNull
    public static BSportType getActiveBSportType() {
        BANALService instance = cServiceInstance;
        if (instance != null) {
            return instance.getBSportType();
        }
        Context ctx = cServiceContext;
        if (ctx instanceof BANALService) {
            return ((BANALService) ctx).getBSportType();
        }
        DeviceManager dm = cDeviceManager;
        return dm != null ? dm.getSportType() : BSportType.UNKNOWN;
    }

    private static BANALService activeInstance() {
        return cServiceInstance != null ? cServiceInstance : (cServiceContext instanceof BANALService ? (BANALService) cServiceContext : null);
    }

    /** Tier 1/2 sport type only (excludes Tier 3 kinematic inference, REQ-FIL-030.2). */
    @NonNull
    public static BSportType getAuthoritativeActiveBSportType() {
        BANALService inst = activeInstance();
        if (inst != null) return inst.getAuthoritativeBSportType();
        DeviceManager dm = cDeviceManager;
        return dm != null ? dm.getSportType() : BSportType.UNKNOWN;
    }

    /** Publishes Tier 3 inferred sport and moving-speed summary to the live instance (REQ-FIL-030.3). */
    public static void updateActiveInferredSportTelemetry(@NonNull BSportType inferredSport, @Nullable MovingSpeedSummary summary) {
        BANALService inst = activeInstance();
        if (inst != null) inst.setInferredSportTelemetry(inferredSport, summary);
    }

    /** Publishes Tier 4 auto-resolved sport (e.g. Spaziergang -> RUN) to the live instance (REQ-FIL-046.1). */
    public static void updateActiveResolvedBSportType(@NonNull BSportType resolvedSport) {
        BANALService inst = activeInstance();
        if (inst != null) inst.setResolvedBSportType(resolvedSport);
    }

    /** Effective active BSportType for live cadence/stride gating (Tier 1..4, REQ-FIL-046.1). */
    @NonNull
    public static BSportType getEffectiveActiveBSportType() {
        BANALService inst = activeInstance();
        if (inst != null) return inst.getEffectiveBSportType();
        DeviceManager dm = cDeviceManager;
        return dm != null ? dm.getSportType() : BSportType.UNKNOWN;
    }

    @Nullable
    public static SensorData getActiveSensorData(@NonNull SensorType sensorType) { return getSensorData(sensorType); }

    public static boolean isActiveUserSportLocked() {
        BANALService inst = activeInstance();
        return inst != null && inst.isUserSportLocked();
    }

    public static void notifyActiveMultisportTransition(@NonNull MultisportTransitionEvent event) {
        BANALService inst = activeInstance();
        if (inst != null) inst.onConfirmedMultisportTransition(event);
    }

    public static void notifyActiveColdStartSportEstablished(@NonNull BSportType target) {
        BANALService inst = activeInstance();
        if (inst != null) inst.onColdStartSportEstablished(target);
    }

    public static void forwardActiveVehicleGnssSample(@Nullable Double speedMps, @Nullable Double accuracyMeters,
                                                      @Nullable Double altitudeM, @NonNull AltitudeSource source,
                                                      long monotonicTimestampMs) {
        BANALService inst = activeInstance();
        if (inst != null) inst.mVehicleDrivingDetector.onGnssSample(speedMps, accuracyMeters, altitudeM, source, monotonicTimestampMs);
    }

    public static void dismissActiveVehicleDrivingAlertForCurrentWorkout() {
        BANALService inst = activeInstance();
        if (inst != null) inst.dismissVehicleDrivingAlertForCurrentWorkout();
    }

    public static boolean isActiveVehicleDrivingAlertDismissed() {
        BANALService inst = activeInstance();
        return inst != null && inst.isVehicleDrivingAlertDismissed();
    }

    /** Lock-free check whether the active service's vehicle detector is currently active & undismissed (`REQ-FIL-083.2`). */
    public static boolean isActiveVehicleDrivingDetected() {
        BANALService inst = activeInstance();
        return inst != null && !inst.isVehicleDrivingAlertDismissed()
                && inst.mVehicleDrivingDetector.isVehicleDrivingCurrentlyActive();
    }

    public static void notifyActiveVehicleDrivingDetected(@NonNull VehicleDrivingEvent event) {
        BANALService inst = activeInstance();
        if (inst != null) inst.onConfirmedVehicleDriving(event);
    }

    /**
     * Silently re-anchors live barometric altitude devices to the last persisted finite workout
     * altitude upon mid-workout crash/service recovery without broadcasting retroactive shifts
     * ({@code REQ-STB-025.3}).
     */
    public static void reanchorBarometricAltitudeOnResume(double lastAltitudeM) {
        if (!Double.isFinite(lastAltitudeM) || lastAltitudeM <= -500.0 || lastAltitudeM >= 9000.0) {
            return;
        }
        DeviceManager dm = cDeviceManager;
        if (dm == null) {
            return;
        }
        com.atrainingtracker.banalservice.devices.AttFusedDevice attFusedDevice = dm.getAttFusedDevice();
        if (attFusedDevice != null) {
            attFusedDevice.reanchorOnResume(lastAltitudeM);
        }
    }

    /** Forwards live Google Fused fixes lock-free to ATT Fused for canopy fallback ({@code REQ-FIL-078.2}). */
    public static void forwardGoogleFusedLocationToAttFused(@Nullable android.location.Location location) {
        DeviceManager dm = (location != null) ? cDeviceManager : null;
        com.atrainingtracker.banalservice.devices.AttFusedDevice att = (dm != null) ? dm.getAttFusedDevice() : null;
        if (att != null) att.onFallbackFusedLocation(location);
    }

    /**
     * Lazily initializes GPS and Fused location devices when ACCESS_FINE_LOCATION
     * permission is granted during an active service session (REQ-PRI-004, ATT-2357).
     */
    public static void checkOrInitializeLocationDevices() {
        DeviceManager deviceManager = cDeviceManager;
        if (deviceManager != null) {
            deviceManager.checkOrInitializeLocationDevices();
        }
    }

    /**
     * REQ-TRK-077.1: Sets indoor mode on BANALService, propagating to DeviceManager and active SpeedAndLocationDevices.
     */
    public void setIndoorMode(boolean indoorMode) {
        mIsIndoorMode = indoorMode;
        DeviceManager deviceManager = cDeviceManager;
        if (deviceManager != null) {
            deviceManager.setIndoorMode(indoorMode);
        }
    }

    /**
     * REQ-TRK-077.1: Returns whether indoor mode is active on BANALService or its DeviceManager.
     */
    public boolean isIndoorMode() {
        DeviceManager deviceManager = cDeviceManager;
        return deviceManager != null ? deviceManager.isIndoorMode() : mIsIndoorMode;
    }

    /**
     * REQ-TRK-077.1: Static method to set indoor mode on current active DeviceManager.
     */
    public static void setStaticIndoorMode(boolean indoorMode) {
        DeviceManager deviceManager = cDeviceManager;
        if (deviceManager != null) {
            deviceManager.setIndoorMode(indoorMode);
        }
    }

    /**
     * REQ-TRK-077.1: Static method to query indoor mode from current active DeviceManager.
     */
    public static boolean isStaticIndoorMode() {
        DeviceManager deviceManager = cDeviceManager;
        return deviceManager != null && deviceManager.isIndoorMode();
    }

    /**
     * REQ-TRK-077.1 / REQ-SET-147.1: Updates indoor mode off-Main based on the given sport type id.
     */
    public void updateIndoorModeForSportType(long sportTypeId) {
        final long gen = mSportSelectionGeneration.get();
        submitDbTask(() -> {
            if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
            boolean isIndoor = false;
            try {
                isIndoor = getSportTypesRepository().isIndoorSportType(sportTypeId);
            } catch (Throwable t) {
                Log.w(TAG, "Error resolving indoor status for sport type " + sportTypeId, t);
            }
            if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
            setIndoorMode(isIndoor);
        });
    }

    public static List<MySensor> getSensorList(SensorType sensorType) {
        DeviceManager deviceManager = cDeviceManager;
        return deviceManager != null ? deviceManager.getSensorList(sensorType) : new LinkedList<>();
    }

    public static List<MyAccumulatorSensor> getAccumulatorSensorList(SensorType sensorType) {
        DeviceManager deviceManager = cDeviceManager;
        return deviceManager != null ? deviceManager.getAccumulatorSensorList(sensorType) : new LinkedList<>();
    }

    public static Object getInitialValue(SensorType sensorType) {
        MySensorManager sensorManager = cSensorManager;
        return sensorManager != null ? sensorManager.getInitialValue(sensorType) : null;
    }

    public static void setInitialSensorValue(SensorType sensorType, Double initialValue) {
        if (DEBUG)
            Log.d(TAG, "setInitialSensorValue: sensorType=" + sensorType + ", value=" + initialValue);
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            sensorManager.setInitialValue(sensorType, initialValue);
        }
        for (MyAccumulatorSensor<Double> myAccumulatorSensor : getAccumulatorSensorList(sensorType)) {
            if (DEBUG) Log.d(TAG, "initializing Sensor " + myAccumulatorSensor);
            myAccumulatorSensor.setInitialValue(initialValue);
        }
    }

    public static void setInitialSensorValue(SensorType sensorType, Integer initialValue) {
        if (DEBUG)
            Log.d(TAG, "setInitialSensorValue: sensorType=" + sensorType + ", value=" + initialValue);
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            sensorManager.setInitialValue(sensorType, initialValue);
        }
        for (MyAccumulatorSensor<Integer> myAccumulatorSensor : getAccumulatorSensorList(sensorType)) {
            if (DEBUG) Log.d(TAG, "initializing Sensor " + myAccumulatorSensor);
            myAccumulatorSensor.setInitialValue(initialValue);
        }
    }

    /** Retroactively re-anchors live integer/double accumulators without mutating MySensorManager initial values (REQ-FIL-031.2). */
    @SuppressWarnings("unchecked")
    public static void resetAccumulatorSensorsTo(@NonNull SensorType sensorType, @NonNull Integer targetValue) {
        for (MyAccumulatorSensor<Integer> s : getAccumulatorSensorList(sensorType)) s.resetTo(targetValue);
    }
    @SuppressWarnings("unchecked")
    public static void resetAccumulatorSensorsTo(@NonNull SensorType sensorType, @NonNull Double targetValue) {
        for (MyAccumulatorSensor<Double> s : getAccumulatorSensorList(sensorType)) s.resetTo(targetValue);
    }
    /** Advances device lap accumulators directly (no LAP_SUMMARY popup) and anchors new-leg deltas (REQ-FIL-031.2). */
    public static void advanceLapsForMultisport(int lapAdvanceCount, int newLegTimeLapS, double newLegDistLapM) {
        DeviceManager dm = cDeviceManager;
        if (dm != null) for (int i = 0; i < lapAdvanceCount; i++) dm.newLap();
        resetAccumulatorSensorsTo(SensorType.TIME_LAP, Math.max(0, newLegTimeLapS));
        resetAccumulatorSensorsTo(SensorType.DISTANCE_m_LAP, Math.max(0.0, newLegDistLapM));
    }

    private void setUserSelectedSportTypeId(long sportTypeId) {
        if (sportTypeId <= 0L) {
            clearUserSelectedSportType(true);
            return;
        }
        final long gen = mSportSelectionGeneration.incrementAndGet();
        submitDbTask(() -> {
            if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
            BSportType resolvedSportType = BSportType.UNKNOWN;
            boolean isIndoor = false;
            try {
                SportTypesRepository repo = getSportTypesRepository();
                BSportType lookedUp = repo.getBSportType(sportTypeId);
                if (lookedUp != null) resolvedSportType = lookedUp;
                isIndoor = repo.isIndoorSportType(sportTypeId);
            } catch (Throwable t) {
                Log.w(TAG, "Error resolving sport metadata for sport type " + sportTypeId, t);
            }
            synchronized (mUserSportLock) {
                if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
                // Publish immutable pair atomically before setting mHaveUserSelectedSportType (no torn pair).
                mUserSportSelection = new UserSportSelection(sportTypeId, resolvedSportType, true);
                mUserSelectedSportTypeId = sportTypeId;
                mUserSelectedBSportType = resolvedSportType;
                mHaveUserSelectedSportType = true;
            }
            setIndoorMode(isIndoor);
            sendBroadcast(new Intent(SPORT_TYPE_CHANGED_BY_USER_INTENT)
                    .setPackage(this.getPackageName()));
            if (TrainingApplication.startSearchWhenUserChangesSport()) {
                sendBroadcast(new Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                        .setPackage(this.getPackageName()));
            }
        });
    }

    private SportTypesRepository mSportTypesRepository;
    private SportTypesRepository getSportTypesRepository() {
        if (mSportTypesRepository == null) {
            mSportTypesRepository = SportTypesRepository.Companion.getInstance(this);
        }
        return mSportTypesRepository;
    }

    public BSportType getUserSelectedBSportType() {
        return mHaveUserSelectedSportType ? mUserSportSelection.bSportType : null;
    }

    /** Returns explicit user-selected detailed sportTypeId (> 0), or -1L for Auto / base-only selection (REQ-TRK-104.3). */
    public long getExplicitUserSelectedSportTypeId() {
        UserSportSelection sel = mUserSportSelection;
        return (mHaveUserSelectedSportType && sel.isDetailed) ? sel.sportTypeId : -1L;
    }

    private void setUserSelectedBSportType(@Nullable BSportType bSportType) {
        if (bSportType == null) {
            clearUserSelectedSportType(true);
            return;
        }
        final long defaultSportTypeId = SportTypesRepository.getSportTypeId(bSportType);
        final long gen = mSportSelectionGeneration.incrementAndGet();
        submitDbTask(() -> {
            if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
            boolean isIndoor = false;
            try {
                isIndoor = getSportTypesRepository().isIndoorSportType(defaultSportTypeId);
            } catch (Throwable t) {
                Log.w(TAG, "Error resolving indoor metadata for base sport " + bSportType, t);
            }
            synchronized (mUserSportLock) {
                if (mIsDestroyed || gen != mSportSelectionGeneration.get()) return;
                mUserSportSelection = new UserSportSelection(defaultSportTypeId, bSportType, false);
                mUserSelectedSportTypeId = -1L;
                mUserSelectedBSportType = bSportType;
                mHaveUserSelectedSportType = true;
            }
            setIndoorMode(isIndoor);
            sendBroadcast(new Intent(SPORT_TYPE_CHANGED_BY_USER_INTENT)
                    .setPackage(this.getPackageName()));
            if (TrainingApplication.startSearchWhenUserChangesSport()) {
                sendBroadcast(new Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                        .setPackage(this.getPackageName()));
            }
        });
    }

    private void clearUserSelectedSportType(boolean triggerDeviceSearch) {
        mSportSelectionGeneration.incrementAndGet();
        final boolean wasLocked;
        synchronized (mUserSportLock) {
            wasLocked = mHaveUserSelectedSportType;
            mHaveUserSelectedSportType = false;
            mUserSportSelection = UserSportSelection.NONE;
            mUserSelectedSportTypeId = -1;
            mUserSelectedBSportType = BSportType.UNKNOWN;
        }
        if (!wasLocked) {
            return;
        }
        mActivityTypeMax = ActivityType.getDefaultActivityType();
        updateIndoorModeForSportType(getSportTypeId());
        try {
            sendBroadcast(new Intent(SPORT_TYPE_CHANGED_BY_USER_INTENT)
                    .setPackage(this.getPackageName()));
            if (triggerDeviceSearch && TrainingApplication.startSearchWhenUserChangesSport()) {
                sendBroadcast(new Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                        .setPackage(this.getPackageName()));
            }
        } catch (Throwable ignored) {
            // Detached JVM unit-test context without broadcast infrastructure
        }
    }

    /** Tier 1 (user selection) or Tier 2 (external hardware) sport type only (REQ-FIL-030.2). */
    @NonNull
    public BSportType getAuthoritativeBSportType() {
        if (mHaveUserSelectedSportType) return mUserSportSelection.bSportType;
        DeviceManager dm = cDeviceManager;
        return dm != null ? dm.getSportType() : BSportType.UNKNOWN;
    }

    public boolean isUserSportLocked() { return mHaveUserSelectedSportType; }

    public void setInferredSportTelemetry(@NonNull BSportType inferredSport, @Nullable MovingSpeedSummary summary) {
        mInferredBSportType = (inferredSport == BSportType.BIKE || inferredSport == BSportType.RUN) ? inferredSport : BSportType.UNKNOWN;
        mMovingSpeedSummary = summary;
    }

    /** Applies a confirmed multisport transition when Tier 1 user lock is inactive (REQ-FIL-031.2). */
    public void onConfirmedMultisportTransition(@NonNull MultisportTransitionEvent event) {
        if (mHaveUserSelectedSportType) return;
        BSportType target = event.getToSport();
        if (target != BSportType.BIKE && target != BSportType.RUN) return;
        mMultisportBSportType = target;
        mActivityTypeMax = ActivityType.getDefaultActivityType();
        getActivityType();
        sendBroadcast(MultisportTransitionBridge.toIntent(event, getPackageName()));
    }

    /** Commits cold-start UNKNOWN -> BIKE/RUN lock without emitting a lap-splitting transition (REQ-FIL-031.6). */
    public void onColdStartSportEstablished(@NonNull BSportType target) {
        if (mHaveUserSelectedSportType || mMultisportBSportType != BSportType.UNKNOWN) return;
        if (target != BSportType.BIKE && target != BSportType.RUN) return;
        mMultisportBSportType = target;
        mActivityTypeMax = ActivityType.getDefaultActivityType();
        getActivityType();
        try {
            sendBroadcast(new Intent(COLD_START_SPORT_ESTABLISHED_INTENT).setPackage(getPackageName()));
        } catch (Throwable ignored) {
            // Minimal JVM test contexts may omit broadcast infrastructure.
        }
    }

    public void clearInferredSportTelemetry() {
        mInferredBSportType = BSportType.UNKNOWN;
        mMultisportBSportType = BSportType.UNKNOWN;
        mResolvedBSportType = BSportType.UNKNOWN;
        mMovingSpeedSummary = null;
        mVehicleDrivingAlertDismissed = false;
        mVehicleDrivingDetector.reset();
        com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.resetSessionState();
        if (this.equals(cServiceInstance)) VehicleDrivingBridge.refreshSportSpeedPriorsAsync(this, mVehicleDrivingDetector);
    }

    /** Returns the service-owned pure-JVM motorized vehicle driving detector (REQ-FIL-059.4). */
    @NonNull
    public VehicleDrivingDetector getVehicleDrivingDetector() { return mVehicleDrivingDetector; }

    /** Suppresses further vehicle-driving alerts for the remainder of the current workout (REQ-FIL-059.4). */
    public void dismissVehicleDrivingAlertForCurrentWorkout() {
        mVehicleDrivingAlertDismissed = true;
        mVehicleDrivingDetector.dismissForCurrentSession();
    }

    public boolean isVehicleDrivingAlertDismissed() { return mVehicleDrivingAlertDismissed; }

    /** Broadcasts package-scoped VEHICLE_DRIVING_DETECTED_INTENT unless dismissed for this workout (REQ-FIL-059.4). */
    public void onConfirmedVehicleDriving(@NonNull VehicleDrivingEvent event) {
        if (mVehicleDrivingAlertDismissed) return;
        sendBroadcast(VehicleDrivingBridge.toIntent(event, getPackageName()));
    }

    /** Sets Tier 4 auto-resolved BSportType fallback for cadence/stride gating (REQ-FIL-046.1). */
    public void setResolvedBSportType(@NonNull BSportType resolvedSport) {
        mResolvedBSportType = (resolvedSport == BSportType.BIKE || resolvedSport == BSportType.RUN)
                ? resolvedSport : BSportType.UNKNOWN;
    }

    /** Tier 1 (User incl. OTHER) > 1.5 (Multisport) > 2 (HW) > 3 (Kinematic) > 4 (Resolved) (REQ-FIL-046.1). */
    @NonNull
    public BSportType getEffectiveBSportType() {
        if (mHaveUserSelectedSportType) return mUserSportSelection.bSportType;
        BSportType primary = getBSportType();
        if (primary != BSportType.UNKNOWN && primary != BSportType.CONFLICT) return primary;
        return mResolvedBSportType;
    }

    @Nullable
    public MovingSpeedSummary getMovingSpeedSummary() { return mMovingSpeedSummary; }

    @NonNull
    public BSportType getBSportType() {
        if (mHaveUserSelectedSportType) return mUserSportSelection.bSportType;
        BSportType multisport = mMultisportBSportType;
        if (multisport == BSportType.BIKE || multisport == BSportType.RUN) return multisport;
        BSportType authoritative = getAuthoritativeBSportType();
        if (authoritative != BSportType.UNKNOWN && authoritative != BSportType.CONFLICT) return authoritative;
        return mInferredBSportType;
    }

    public long getSportTypeId() {
        UserSportSelection sel = mUserSportSelection;
        return mHaveUserSelectedSportType ? sel.sportTypeId : SportTypesRepository.getSportTypeId(getBSportType());
    }

    public long getSportTypeId(double avgSpd) {
        UserSportSelection sel = mUserSportSelection;
        if (mHaveUserSelectedSportType && sel.isDetailed) return sel.sportTypeId;
        List<Long> ids = getSportTypesRepository().getSportTypesIdList(getBSportType(), avgSpd);
        return (ids != null && !ids.isEmpty()) ? ids.get(0) : SportTypesRepository.getDefaultSportTypeId();
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new BANALServiceComm();
    }

    protected void startSearchForPairedDevices() {
        startSearchForPairedDevices(null);
    }

    protected void startSearchForPairedDevices(@Nullable DeviceType filterDeviceType) {
        DeviceManager deviceManager = cDeviceManager;
        if (deviceManager != null) {
            deviceManager.startSearchForPairedDevices(filterDeviceType);
        }
    }

    protected void newLap() {
        newLap(false);
    }

    protected void newLap(boolean isPause) {
        if (DEBUG) Log.i(TAG, "newLap, isPause=" + isPause);

        // if (cPaused == true) { return; }

        if (TrainingApplication.startSearchWhenNewLap()) {
            sendBroadcast(new Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .setPackage(getPackageName()));
        }

        com.atrainingtracker.banalservice.sensor.LapTelemetrySnapshot lapSnapshot =
                com.atrainingtracker.banalservice.sensor.LapTelemetryExtractor.extract(
                        getSensorData(SensorType.LAP_NR),
                        getSensorData(SensorType.TIME_LAP),
                        getSensorData(SensorType.DISTANCE_m_LAP));

        int prevLapNr = lapSnapshot.lapNr;
        int lapTime_s = lapSnapshot.lapTimeSeconds;
        String lapTime = lapSnapshot.lapTimeDisplay;
        double lapDistance = lapSnapshot.lapDistanceMeters;
        String lapDistance_String = lapSnapshot.lapDistanceDisplay;
        double lapSpeed = lapSnapshot.lapSpeedMps;
        String lapSpeedString = SensorType.SPEED_mps.getMyFormatter().format(lapSpeed);

        DeviceManager deviceManager = cDeviceManager;
        if (deviceManager != null) {
            deviceManager.newLap();
        }

        // send broadcast with these values
        Intent intent = new Intent(BANALService.LAP_SUMMARY)
                .putExtra(BANALService.PREV_LAP_NR, prevLapNr)
                .putExtra(PREV_LAP_TIME_S, lapTime_s)
                .putExtra(PREV_LAP_TIME_STRING, lapTime)
                .putExtra(PREV_LAP_DISTANCE_m, lapDistance)
                .putExtra(PREV_LAP_DISTANCE_STRING, lapDistance_String)
                .putExtra(PREV_LAP_SPEED_mps, lapSpeed)
                .putExtra(PREV_LAP_SPEED_STRING, lapSpeedString)
                .putExtra(IS_PAUSE, isPause)
                .setPackage(getPackageName());
        sendBroadcast(intent);
    }

    protected Set<SensorType> getAvailableSensorTypeSet() {

        Set<SensorType> sensorTypeSet = EnumSet.noneOf(SensorType.class);
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            for (MySensor mySensor : sensorManager.getSensors()) {
                if (mySensor instanceof ProxySensor && ((ProxySensor<?>) mySensor).getSourceSensor() == null) {
                    continue;
                }
                sensorTypeSet.add(mySensor.getSensorType());
            }
        }

        return sensorTypeSet;
    }

    protected Set<SensorType> getAccumulatedSensorTypeSet() {
        MySensorManager sensorManager = cSensorManager;
        return sensorManager != null ? sensorManager.getAccumulatedSensorTypeSet() : EnumSet.noneOf(SensorType.class);
    }

    protected String getMainSensorStringValue(long deviceID) {
        DeviceManager deviceManager = cDeviceManager;
        return deviceManager != null ? deviceManager.getMainSensorStringValue(deviceID) : "";
    }

    @NonNull
    protected ActivityType getActivityType() {
        if (DEBUG) Log.d(TAG, "getActivityType");

        ActivityType result = ActivityType.getDefaultActivityType();

        Set<SensorType> sensorTypes = getAvailableSensorTypeSet();
        BSportType sportType = getBSportType();

        switch (sportType) {
            case RUN:
                result = ActivityType.RUN_SPEED_AND_CADENCE;
                break;

            case BIKE:
                if (sensorTypes.contains(SensorType.POWER)) {
                    result = ActivityType.BIKE_POWER;
                }
                else
                    result = ActivityType.BIKE_SPEED_AND_CADENCE;
                break;

            default:
                result = ActivityType.GENERIC_HR;
                break;
        }

        if (result.ordinal() > mActivityTypeMax.ordinal()) {
            mActivityTypeMax = result;
        }

        if (!TrainingApplication.changeSportWhenDeviceGetsLost()) {
            result = mActivityTypeMax;
        }

        if (DEBUG) Log.d(TAG, "getActivityType: returning " + result);
        return result;
    }

    protected List<SensorData> getBestSensorData()  // get the SensorData from the SensorListenersSensors, i.e., the 'best' values
    {
        if (DEBUG) Log.d(TAG, "getBestSensorData()");

        LinkedList<SensorData> sensorDataList = new LinkedList<>();
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            for (MySensor mySensor : sensorManager.getSensors()) {  // gets the ProxySensors
                if (mySensor instanceof ProxySensor && ((ProxySensor<?>) mySensor).getSourceSensor() == null) {
                    continue;
                }
                sensorDataList.add(mySensor.getSensorData());
            }
        }

        return sensorDataList;
    }

    protected List<SensorData> getAllButBestSensorData()  // get the SensorData from all but the best Sensors.  Maybe the best sensors are handled special?
    {
        LinkedList<SensorData> sensorDataLinkedList = new LinkedList<>();
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            for (MySensor mySensor : sensorManager.getAllButBestSensors()) {
                sensorDataLinkedList.add(mySensor.getSensorData());
            }
        }

        return sensorDataLinkedList;
    }

    protected List<SensorData> getAllSensorData()  // get the SensorData from all Sensors
    {
        LinkedList<SensorData> sensorDataLinkedList = new LinkedList<>();
        MySensorManager sensorManager = cSensorManager;
        if (sensorManager != null) {
            for (MySensor mySensor : sensorManager.getAllSensors()) {
                sensorDataLinkedList.add(mySensor.getSensorData());
            }
        }

        return sensorDataLinkedList;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (DEBUG) Log.d(TAG, "onCreate");
        mIsDestroyed = false;

        cServiceContext = this.getApplicationContext();
        cServiceInstance = this;
        cSensorManager = new MySensorManager(this);
        cDeviceManager = new DeviceManager(this, cSensorManager);
        sPowerMeterControlBridge.attachDeviceManager(cDeviceManager);
        if (mIsIndoorMode) {
            cDeviceManager.setIndoorMode(true);
        } else {
            updateIndoorModeForSportType(getSportTypeId());
        }
        cFilterManager = new FilterManager(this, cDeviceManager, cSensorManager);

        // when there is a FilterManager, we can create the devices that need filtered data.
        cDeviceManager.createVerticalSpeedAndSlopeDevice();
        cDeviceManager.createCyclingPowerMetricsDevice();
        cDeviceManager.createHrvMetricsDevice();
        cDeviceManager.addClockTickListener(mVehicleDrivingClockTickListener);
        cDeviceManager.addClockTickListener(mItpmsClockTickListener);
        cSensorManager.addWheelMeasurementListener(mItpmsWheelMeasurementListener);
        VehicleDrivingBridge.refreshSportSpeedPriorsAsync(this, mVehicleDrivingDetector);
        if (getBaseContext() != null) {
            try {
                Context appCtx = getApplicationContext();
                if (appCtx != null) FootPodCalibrationSessionCoordinator.getInstance(appCtx).startObserving();
            } catch (Throwable ignored) {
                // Absorb coordinator startup faults so receiver registration always completes (REQ-SEN-044.6).
            }
        }

        ContextCompat.registerReceiver(this, mStartSearchForPairedDevices, new IntentFilter(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mNewLapReceiver, new IntentFilter(REQUEST_NEW_LAP), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mResetAccumulatorsReceiver, new IntentFilter(RESET_ACCUMULATORS_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (DEBUG) Log.d(TAG, "onDestroy");
        // Non-blocking shutdownNow() is required here; ExecutorService.close() (JDK 19+/API 35+) blocks on termination.
        @SuppressWarnings("PMD.CloseResource")
        ExecutorService ownedExec;
        synchronized (mDbExecutorLock) {
            mIsDestroyed = true;
            mSportSelectionGeneration.incrementAndGet();
            ownedExec = mOwnedDbExecutor;
            mOwnedDbExecutor = null;
        }
        if (ownedExec != null && !ownedExec.isShutdown()) ownedExec.shutdownNow();

        DeviceManager deviceManager = cDeviceManager;
        MySensorManager sensorManager = cSensorManager;
        FilterManager filterManager = cFilterManager;

        sPowerMeterControlBridge.clearOnServiceDestroy();
        if (deviceManager != null) {
            // DeviceManager.shutDown() sets mIsShutDown = true before stopping new-device search (REQ-CON-068.4)
            deviceManager.removeClockTickListener(mVehicleDrivingClockTickListener);
            deviceManager.removeClockTickListener(mItpmsClockTickListener);
            deviceManager.shutDown();
        }
        if (sensorManager != null) {
            sensorManager.removeWheelMeasurementListener(mItpmsWheelMeasurementListener);
            sensorManager.shutDown();
        }
        if (filterManager != null) {
            filterManager.shutDown();
        }

        cDeviceManager = null;
        cSensorManager = null;
        cFilterManager = null;
        cServiceInstance = null;
        cServiceContext = null;
        try {
            FootPodCalibrationSessionCoordinator coordinator = FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull();
            if (coordinator != null) coordinator.stopObservingAndReset();
        } catch (Throwable ignored) {
            // Absorb coordinator teardown faults without cold-instantiating on null base context (REQ-SEN-044.6).
        }
        synchronized (mUserSportLock) {
            mHaveUserSelectedSportType = false;
            mUserSportSelection = UserSportSelection.NONE;
            mUserSelectedSportTypeId = -1;
            mUserSelectedBSportType = BSportType.UNKNOWN;
        }
        clearInferredSportTelemetry();

        LifecycleUtils.safeUnregisterReceiver(this, mResetAccumulatorsReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mNewLapReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mStartSearchForPairedDevices, TAG);
    }

    /***********************************************************************************************/
    /* Broadcast Receivers                                                                         */

    /**
     * should be implemented by an Activity with a connection to the BANALService that wants to share this connection
     * with its Fragments
     */
    public interface GetBanalServiceInterface {
        void registerConnectionStatusListener(ConnectionStatusListener connectionStatusListener);

        BANALServiceComm getBanalServiceComm();

        // corresponding broadcasts should be send by the class that implements this interface
        // TODO: but there must be only one class that sends this broadcast???
        // maybe we need the listeners approach here!!!
        // String CONNECTED_TO_BANALSERVICE      = "com.atrainingtracker.banalservice.BANALService.CONNECTED_TO_BANALSERVICE";
        // String DISCONNECTED_FROM_BANALSERVICE = "com.atrainingtracker.banalservice.BANALService.DISCONNECTED_FROM_BANALSERVICE";
        interface ConnectionStatusListener {
            void connectedToBanalService();

            void disconnectedFromBanalService();
        }
    }

    public class BANALServiceComm extends Binder {

        // only when searching for paired device?
        @Nullable
        public String getNameOfSearchingDevice() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getNameOfSearchingDevice() : null;
        }

        public void startSearchForNewRemoteDevices(Protocol protocol, DeviceType deviceType) {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.startSearchForNewRemoteDevices(protocol, deviceType);
            }
        }

        public void stopSearchForNewRemoteDevices() {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.stopSearchForNewRemoteDevices();
            }
        }

        public boolean isSearchingForNewRemoteDevices() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null && deviceManager.isSearchingForNewRemoteDevices();
        }

        @Nullable
        public DeviceType getNewRemoteDeviceTypeCurrentlySearchingFor() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getNewRemoteDeviceTypeCurrentlySearchingFor() : null;
        }

        public Set<SensorType> getAvailableSensorTypeSet() {
            return BANALService.this.getAvailableSensorTypeSet();
        }

        public Set<SensorType> getAccumulatedSensorTypeSet() {
            return BANALService.this.getAccumulatedSensorTypeSet();
        }

        public List<SensorData> getBestSensorData() {
            return BANALService.this.getBestSensorData();
        }

        public List<SensorData> getAllSensorData() {
            return BANALService.this.getAllSensorData();
        }

        public List<SensorData> getAllButBestSensorData() {
            return BANALService.this.getAllButBestSensorData();
        }

        public void createFilter(FilterData filterData) {
            BANALService.createFilter(filterData);
        }

        @SuppressWarnings("unchecked")
        public <T> FilteredSensorData<T> getFilteredSensorData(FilterData filterData) {
            return (FilteredSensorData<T>) BANALService.getFilteredSensorData(filterData);
        }

        public List<FilteredSensorData<?>> getAllFilteredSensorData() {
            return BANALService.getAllFilteredSensorData();
        }

        public SensorData getBestSensorData(SensorType sensorType) { return getSensorData(sensorType); }

        public boolean calibrateAltimeter(double referenceAltitude) {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null && deviceManager.calibrateAltimeter(referenceAltitude);
        }

        public boolean isAltimeterCalibrated() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null && deviceManager.isAltimeterCalibrated();
        }

        @Nullable
        public Double getCurrentDemAltitude(double latitude, double longitude) {
            DeviceManager dm = cDeviceManager;
            return dm != null ? dm.getCurrentDemAltitude(latitude, longitude) : null;
        }

        public long getSourceDeviceId(SensorType sensorType) {
            MySensorManager sensorManager = cSensorManager;
            if (sensorManager == null) {
                return -1;
            }
            MySensor sensor = sensorManager.getSensor(sensorType);
            if (sensor instanceof ProxySensor) {
                return ((ProxySensor) sensor).getSourceDeviceId();
            } else if (sensor != null && sensor.getDevice() != null) {
                return sensor.getDevice().getDeviceId();
            }
            return -1;
        }

        public String getMainSensorStringValue(long deviceID) { return BANALService.this.getMainSensorStringValue(deviceID); }

        @NonNull
        public BSportType getBSportType() { return BANALService.this.getBSportType(); }

        /** Tier 1 (user selection) or Tier 2 (external hardware) sport type only (REQ-FIL-030.2, REQ-WKO-041.6). */
        @NonNull
        public BSportType getAuthoritativeBSportType() {
            return BANALService.this.getAuthoritativeBSportType();
        }

        public void setResolvedBSportType(@NonNull BSportType resolvedSport) {
            BANALService.this.setResolvedBSportType(resolvedSport);
        }

        @Nullable
        public BSportType getUserSelectedBSportType() {
            return BANALService.this.getUserSelectedBSportType();
        }

        @Nullable
        public MovingSpeedSummary getMovingSpeedSummary() {
            return BANALService.this.getMovingSpeedSummary();
        }

        public long getSportTypeId() {
            return BANALService.this.getSportTypeId();
        }

        public long getSportTypeId(double avgSpd) {
            return BANALService.this.getSportTypeId(avgSpd);
        }

        public long getExplicitUserSelectedSportTypeId() {
            return BANALService.this.getExplicitUserSelectedSportTypeId();
        }

        public void setUserSelectedSportTypeId(long sportTypeId) {
            BANALService.this.setUserSelectedSportTypeId(sportTypeId);
        }

        public void setUserSelectedSportType(@Nullable BSportType bSportType) {
            BANALService.this.setUserSelectedBSportType(bSportType);
        }

        public void clearUserSelectedSportType() {
            BANALService.this.clearUserSelectedSportType(true);
        }

        public boolean isUserSportLocked() {
            return BANALService.this.isUserSportLocked();
        }

        public void setIndoorMode(boolean indoorMode) {
            BANALService.this.setIndoorMode(indoorMode);
        }

        public boolean isIndoorMode() {
            return BANALService.this.isIndoorMode();
        }

        public void updateIndoorModeForSportType(long sportTypeId) {
            BANALService.this.updateIndoorModeForSportType(sportTypeId);
        }

        // without the speed and location devices.
        public List<Long> getDatabaseIdsOfActiveRemoteDevices() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getDatabaseIdsOfActiveRemoteDevices() : new LinkedList<>();
        }

        // only the remote devices (without the speed and location devices of the smartphone)
        public List<MyRemoteDevice> getActiveRemoteDevices() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getActiveRemoteDevices() : new LinkedList<>();
        }

        // including the location devices.
        public List<MyDevice> getActiveDevicesIncludingSpeedAndLocationDevices() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getActiveDevicesIncludingSpeedAndLocationDevices() : new LinkedList<>();
        }

        public List<Long> getIdsOfNewlyFoundDevices() {
            DeviceManager deviceManager = cDeviceManager;
            return deviceManager != null ? deviceManager.getIdsOfNewlyFoundDevices() : new LinkedList<>();
        }

        @NonNull
        public ActivityType getActivityType() {
            return BANALService.this.getActivityType();
        }

        public String getAccumulatedGCDataString() {
            MySensorManager sensorManager = cSensorManager;
            if (sensorManager == null) {
                return MySensorManager.EMPTY_GC_DATA;
            }
            MySensor sensor = sensorManager.getSensor(SensorType.ACCUMULATED_SENSORS);
            return sensor != null ? sensor.getStringValue() : MySensorManager.EMPTY_GC_DATA;
        }

        public String getGCDataString() {
            MySensorManager sensorManager = cSensorManager;
            if (sensorManager == null) {
                return MySensorManager.EMPTY_GC_DATA;
            }
            MySensor sensor = sensorManager.getSensor(SensorType.SENSORS);
            return sensor != null ? sensor.getStringValue() : MySensorManager.EMPTY_GC_DATA;
        }

        public void addRrBeatListener(@NonNull RrBeatListener listener) {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.addRrBeatListener(listener);
            }
        }

        public void removeRrBeatListener(@NonNull RrBeatListener listener) {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.removeRrBeatListener(listener);
            }
        }

        public void addClockTickListener(@NonNull com.atrainingtracker.banalservice.devices.ClockTickListener listener) {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.addClockTickListener(listener);
            }
        }

        public void removeClockTickListener(@NonNull com.atrainingtracker.banalservice.devices.ClockTickListener listener) {
            DeviceManager deviceManager = cDeviceManager;
            if (deviceManager != null) {
                deviceManager.removeClockTickListener(listener);
            }
        }

        public void dismissVehicleDrivingAlertForCurrentWorkout() {
            BANALService.this.dismissVehicleDrivingAlertForCurrentWorkout();
        }

        public boolean isVehicleDrivingAlertDismissed() {
            return BANALService.this.isVehicleDrivingAlertDismissed();
        }

        @Nullable
        public int[] adjustClockActiveAndLapTimeSeconds(int deltaSeconds) {
            DeviceManager dm = cDeviceManager;
            com.atrainingtracker.banalservice.devices.ClockDevice clock = dm != null ? dm.getClockDevice() : null;
            return clock != null ? clock.adjustActiveAndLapTimeSeconds(deltaSeconds) : null;
        }
    }
}