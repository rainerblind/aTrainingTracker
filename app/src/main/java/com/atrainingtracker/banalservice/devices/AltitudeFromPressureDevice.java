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
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import com.atrainingtracker.util.LifecycleUtils;

import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.database.ExtremaType;
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager;
import com.atrainingtracker.trainingtracker.elevation.ElevationResult;
import com.atrainingtracker.trainingtracker.elevation.ElevationService;
import com.atrainingtracker.trainingtracker.elevation.ElevationSource;
import com.google.android.gms.maps.model.LatLng;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// TODO: use database or preferences to store whether or not the pressure sensor is available.  really necessary??

/**
 * Driver for the internal smartphone barometric pressure sensor, providing high-precision altitude.
 *
 * This device implements barometric formula logic to derive altitude from raw pressure. It
 * features an automated "Location Learning" loop that utilizes GPS-confirmed starting
 * locations to correct the pressure sensor's baseline drift.
 *
 * Architectural Role: Internal hardware sensor driver.
 */
public class AltitudeFromPressureDevice extends MyDevice
        implements SensorEventListener {
    public static final String ALTITUDE_CORRECTION_VALUE = "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.ALTITUDE_CORRECTION_VALUE";
    public static final String ALTITUDE_CORRECTION_INTENT = "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.ALTITUDE_CORRECTION_INTENT";
    public static final String PREV_CALIBRATION_TIME_MS_EXTRA = "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.PREV_CALIBRATION_TIME_MS_EXTRA";
    public static final String CALIBRATION_TIME_MS_EXTRA = "com.atrainingtracker.banalservice.Devices.AltitudeFromPressureDevice.CALIBRATION_TIME_MS_EXTRA";
    protected static final double MY_PRESSURE_STANDARD_ATMOSPHERE = 1013.25;
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected final IntentFilter mGPSProviderEnabledFilter = new IntentFilter(BANALService.LOCATION_AVAILABLE_INTENT);
    protected MySensor<Number> mAltitudeSensor;

    protected Sensor mPressureSensor;
    protected boolean mPressureSensorRegistered = false;
    private final String TAG = "AltitudeFromPressureDev";
    private double mAltitudeCorrection = 0;
    private double mLastRawAltitude = Double.NaN;
    // REQ-TRK-057.1 & REQ-TRK-057.2: Non-linear outlier-filtered barometric altitude baseline
    private final BarometricAltitudeFilter mAltitudeFilter = new BarometricAltitudeFilter();
    private double mFilteredRawAltitude = Double.NaN;
    private double mPendingReferenceAltitude = Double.NaN;
    private double mPendingSilentAnchorAltitude = Double.NaN;
    private boolean mPressureSensorInitialized = false;
    private boolean mIsCalibrated = false;
    private long mLastCalibrationTimeMs = -1L;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    @FunctionalInterface
    interface LocalDemLookup {
        @Nullable
        Double lookup(double latitude, double longitude);
    }

    @Nullable
    private LocalDemLookup mLocalDemLookup = (lat, lon) -> {
        if (Build.VERSION.SDK_INT == 0) {
            return null;
        }
        try {
            return com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
                    .getInstance(mContext)
                    .getElevation(lat, lon, 2);
        } catch (Throwable t) {
            return null;
        }
    };
    private final BroadcastReceiver mGPSProviderEnabledReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            AltitudeFromPressureDevice.this.initPressureSensor();
        }
    };

    public AltitudeFromPressureDevice(Context context, MySensorManager mySensorManager) {
        super(context, mySensorManager, DeviceType.ALTITUDE_FROM_PRESSURE);

        mDeviceId = mDevicesDatabaseManager.getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_PRESSURE);

        SensorManager sensorManager = (SensorManager) mContext.getSystemService(Context.SENSOR_SERVICE);
        mPressureSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
        if (mPressureSensor != null) {
            if (DEBUG) Log.d(TAG, "Woho, we have a pressure sensor!");
            sensorManager.registerListener(this, mPressureSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }

        ContextCompat.registerReceiver(context, mGPSProviderEnabledReceiver, mGPSProviderEnabledFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public String getName() {
        return mContext.getString(R.string.devices_altitude_from_pressure);
    }

    @Override
    protected void addSensors() {
        if (DEBUG) Log.d(TAG, "addSensors");

        mAltitudeSensor = new MySensor<Number>(this, SensorType.ALTITUDE);
        addSensor(mAltitudeSensor);
    }

    @Override
    public void shutDown() {
        super.shutDown();
        mExecutor.shutdown();
        ((SensorManager) mContext.getSystemService(Context.SENSOR_SERVICE)).unregisterListener(this);

        LifecycleUtils.safeUnregisterReceiver(mContext, mGPSProviderEnabledReceiver, TAG);
        mPendingReferenceAltitude = Double.NaN;
        mPendingSilentAnchorAltitude = Double.NaN;
        mIsCalibrated = false;
        mLastCalibrationTimeMs = -1L;
        mAltitudeFilter.reset();
        mFilteredRawAltitude = Double.NaN;
    }


    /**
     * Assumes that GPS and Pressure Sensor are ready.
     * Enforces RAM-first GNSS accuracy pre-gating before querying SQLite or latching
     * {@link #mPressureSensorInitialized}, and delegates KnownLocation calibration eligibility
     * to {@link KnownLocationCalibrationPolicy} (REQ-FIL-051.2).
     */
    private synchronized void initPressureSensor() {
        if (DEBUG) Log.d(TAG, "initPressureSensor");
        if (mPressureSensorInitialized) {
            return;
        }

        double baseAltitude = !Double.isNaN(mFilteredRawAltitude) ? mFilteredRawAltitude : mLastRawAltitude;
        MySensor<?> latSensor = mMySensorManager.getSensor(SensorType.LATITUDE);
        MySensor<?> lonSensor = mMySensorManager.getSensor(SensorType.LONGITUDE);
        if (Double.isNaN(baseAltitude)
                || latSensor == null
                || lonSensor == null
                || latSensor.getValue() == null
                || lonSensor.getValue() == null
                || mAltitudeSensor == null) {
            return;
        }

        // REQ-FIL-051.2: RAM-first GNSS accuracy check BEFORE SQLite query & BEFORE latching mPressureSensorInitialized
        MySensor<?> accuracySensor = mMySensorManager.getSensor(SensorType.ACCURACY);
        Double accuracyMeters = (accuracySensor != null && accuracySensor.getValue() instanceof Number)
                ? ((Number) accuracySensor.getValue()).doubleValue()
                : null;
        if (!KnownLocationCalibrationPolicy.isTrustedGnssAccuracy(accuracyMeters)) {
            if (DEBUG) Log.d(TAG, "Deferring initPressureSensor: untrusted GNSS accuracy=" + accuracyMeters);
            return;
        }

        mPressureSensorInitialized = true;

        double latitude = ((Number) latSensor.getValue()).doubleValue();
        double longitude = ((Number) lonSensor.getValue()).doubleValue();
        LatLng currentLatLng = new LatLng(latitude, longitude);
        KnownLocationsDatabaseManager knownLocationsDb = KnownLocationsDatabaseManager.getInstance(mContext);
        KnownLocationsDatabaseManager.MyLocation myLocation = knownLocationsDb.getMyLocation(currentLatLng);

        if (myLocation != null) {
            if (myLocation.latLng != null) {
                double distanceMeters = KnownLocationCalibrationPolicy.haversineDistanceMeters(
                        latitude, longitude, myLocation.latLng.latitude, myLocation.latLng.longitude);
                Double localDemAlt = mLocalDemLookup != null ? mLocalDemLookup.lookup(latitude, longitude) : null;
                KnownLocationCalibrationPolicy.Decision decision = KnownLocationCalibrationPolicy.evaluate(
                        distanceMeters,
                        myLocation.radius,
                        accuracyMeters,
                        myLocation.altitude,
                        myLocation.isLocked,
                        myLocation.source,
                        localDemAlt,
                        false,
                        mIsCalibrated,
                        null,
                        -1L);
                if (decision.getShouldCalibrate()) {
                    if (DEBUG) Log.i(TAG, "Location found within calibration proximity (" + distanceMeters + "m): " + myLocation.name + " (Reference Alt: " + myLocation.altitude + "m, source: " + myLocation.source + ")");
                    setAltitudeCorrection(myLocation.altitude);
                    mAltitudeSensor.newValue(myLocation.altitude);

                    if (myLocation.source == ElevationSource.LEGACY_RAW && !myLocation.isLocked) {
                        healLocationAsync(myLocation);
                        knownLocationsDb.healLegacyLocationsAsync();
                    }
                    // ATT-1447 / REQ-DAT-015: Altimeter calibration operates strictly read-only on sensor warmup.
                    // Workout starts are recorded authoritatively in TrackerService on START_NORMAL.
                    return;
                }
                if (DEBUG) Log.i(TAG, "Suppressing KnownLocation rim/guarded calibration for '" + myLocation.name + "' (d=" + distanceMeters + "m, reason=" + decision.getReason() + ")");
            }
            // REQ-FIL-051.2: Geofence rim rejection -> read-only DEM baseline (never mutate KnownLocation DB)
            fetchDemBaselineOnlyAsync(latitude, longitude);
        } else {
            fetchDemOrFallbackAsync(latitude, longitude);
        }
    }

    private void healLocationAsync(@NonNull KnownLocationsDatabaseManager.MyLocation location) {
        mExecutor.execute(() -> {
            ElevationResult result = ElevationService.getInstance().fetchElevation(location.latLng.latitude, location.latLng.longitude);
            if (result instanceof ElevationResult.Success success) {
                if (DEBUG) Log.i(TAG, "Async healed location " + location.name + " to DEM elevation: " + success.getElevationMeters() + "m");
                KnownLocationsDatabaseManager db = KnownLocationsDatabaseManager.getInstance(mContext);
                KnownLocationsDatabaseManager.MyLocation current = db.getMyLocation(location.id);
                if (current != null && !current.isLocked) {
                    current.altitude = success.getElevationMeters();
                    String locationName = current.name;
                    if (com.atrainingtracker.trainingtracker.location.LocationNameResolver.isPlaceholderName(locationName)) {
                        locationName = com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(mContext, current.latLng.latitude, current.latLng.longitude);
                    }
                    KnownLocationsDatabaseManager.MyLocation updated = new KnownLocationsDatabaseManager.MyLocation(
                            current.id, current.latLng.latitude, current.latLng.longitude,
                            locationName, success.getElevationMeters(), current.radius, current.hitCount,
                            false, ElevationSource.INTERNET_DEM);
                    db.updateMyLocation(current.id, updated);
                    setAltitudeCorrection(success.getElevationMeters());
                }
            }
        });
    }

    private void fetchDemOrFallbackAsync(double latitude, double longitude) {
        mExecutor.execute(() -> {
            ElevationResult result = ElevationService.getInstance().fetchElevation(latitude, longitude);
            if (result instanceof ElevationResult.Success success) {
                double demAlt = success.getElevationMeters();
                if (DEBUG) Log.i(TAG, "Fetched DEM elevation: " + demAlt + "m for (" + latitude + ", " + longitude + ")");
                KnownLocationsDatabaseManager db = KnownLocationsDatabaseManager.getInstance(mContext);
                String resolvedName = com.atrainingtracker.trainingtracker.location.LocationNameResolver.resolveLocationNameBlocking(mContext, latitude, longitude);
                db.upsertLocationByGeofence(new LatLng(latitude, longitude), demAlt, resolvedName,
                        ExtremaType.START, ElevationSource.INTERNET_DEM, false);
                applyAsyncDemBaselineIfUncalibrated(demAlt);
            } else {
                if (DEBUG) Log.d(TAG, "DEM lookup unsuccessful (" + result + "), maintaining default/GPS fallback.");
            }
        });
    }

    /**
     * Fetches a read-only DEM baseline for the athlete's actual position without mutating
     * {@code StartLocation2Altitude.db} (REQ-FIL-051.2).
     */
    private void fetchDemBaselineOnlyAsync(double latitude, double longitude) {
        mExecutor.execute(() -> {
            ElevationResult result = ElevationService.getInstance().fetchElevation(latitude, longitude);
            if (result instanceof ElevationResult.Success success) {
                double demAlt = success.getElevationMeters();
                if (DEBUG) Log.i(TAG, "Fetched read-only DEM baseline: " + demAlt + "m for (" + latitude + ", " + longitude + ")");
                applyAsyncDemBaselineIfUncalibrated(demAlt);
            } else {
                if (DEBUG) Log.d(TAG, "Read-only DEM lookup unsuccessful (" + result + "), maintaining uncalibrated fallback.");
            }
        });
    }

    /**
     * Applies an asynchronous DEM baseline strictly when the altimeter is still uncalibrated,
     * preventing slow background DEM responses from overwriting intervening manual or center
     * calibrations or injecting spurious retroactive ramps (REQ-FIL-051.2).
     */
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    synchronized void applyAsyncDemBaselineIfUncalibrated(double demAlt) {
        if (mIsCalibrated) {
            if (DEBUG) Log.d(TAG, "Skipping stale async DEM baseline (" + demAlt + "m): altimeter already calibrated.");
            return;
        }
        setAltitudeCorrection(demAlt);
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setLocalDemLookupForTesting(@Nullable LocalDemLookup lookup) {
        mLocalDemLookup = lookup;
    }


    /**
     * Set the barometric altitude correction offset (REQ-CON-017).
     * Calculates new correction strictly relative to raw barometric pressure (mLastRawAltitude),
     * updates the sensor reading to correctAltitude, and broadcasts the incremental deltaOffset
     * to ongoing sessions if and only if |deltaOffset| >= 0.1m.
     */
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setAltitudeCorrection(double correctAltitude) {
        double baseAltitude = !Double.isNaN(mFilteredRawAltitude) ? mFilteredRawAltitude : mLastRawAltitude;
        if (DEBUG) Log.d(TAG, "setAltitudeCorrection: target=" + correctAltitude + ", base=" + baseAltitude + ", currentCorr=" + mAltitudeCorrection);

        if (Double.isNaN(baseAltitude)) {
            Log.w(TAG, "Cannot set altitude correction: base altitude is NaN, caching pending target.");
            mPendingReferenceAltitude = correctAltitude;
            return;
        }

        // 1. Calculate new absolute correction strictly relative to filtered barometric baseline (REQ-TRK-057.2)
        double newCorrection = correctAltitude - baseAltitude;

        // 2. Calculate delta shift to broadcast to ongoing session
        double deltaOffset = newCorrection - mAltitudeCorrection;

        // 3. Commit absolute correction state
        mAltitudeCorrection = newCorrection;
        mIsCalibrated = true;

        // 4. Update published sensor reading
        if (mAltitudeSensor != null) {
            mAltitudeSensor.newValue(baseAltitude + mAltitudeCorrection);
        }

        long prevCalTimeMs = mLastCalibrationTimeMs;
        long currentCalTimeMs = System.currentTimeMillis();
        mLastCalibrationTimeMs = currentCalTimeMs;

        // 5. Broadcast delta shift only if significant (>= 0.1m)
        if (Math.abs(deltaOffset) >= 0.1) {
            Intent intent = new Intent(ALTITUDE_CORRECTION_INTENT)
                    .setPackage(mContext.getPackageName())
                    .putExtra(ALTITUDE_CORRECTION_VALUE, deltaOffset)
                    .putExtra(PREV_CALIBRATION_TIME_MS_EXTRA, prevCalTimeMs)
                    .putExtra(CALIBRATION_TIME_MS_EXTRA, currentCalTimeMs);
            mContext.sendBroadcast(intent);
        }
    }

    /**
     * Calibrate the barometric altimeter to a ground-truth reference elevation (REQ-UI-199, REQ-CON-017).
     * If the raw barometric pressure reading is ready, computes the correction offset immediately,
     * updates the sensor value, sets the calibrated state, and broadcasts ALTITUDE_CORRECTION_INTENT.
     * If the sensor is already calibrated within 0.5m of referenceAltitude, returns true immediately (idempotent).
     * If the sensor is still in warmup (base altitude is NaN), stores the target elevation as pending
     * and automatically applies it upon receiving the first pressure event.
     *
     * @param referenceAltitude Target ground-truth elevation in meters.
     * @return true if calibration was applied immediately or already valid, false if queued for sensor warmup.
     */
    public synchronized boolean calibrate(double referenceAltitude) {
        if (Double.isNaN(referenceAltitude) || referenceAltitude <= -500.0 || referenceAltitude >= 9000.0) {
            return false;
        }

        double baseAltitude = !Double.isNaN(mFilteredRawAltitude) ? mFilteredRawAltitude : mLastRawAltitude;

        if (isCalibrated() && !Double.isNaN(baseAltitude)) {
            double currentAltitude = baseAltitude + mAltitudeCorrection;
            if (Math.abs(currentAltitude - referenceAltitude) < 0.5) {
                if (DEBUG) Log.d(TAG, "calibrate: already calibrated to " + currentAltitude + " m (target: " + referenceAltitude + " m), skipping redundant work.");
                return true;
            }
        }

        if (!Double.isNaN(baseAltitude)) {
            setAltitudeCorrection(referenceAltitude);
            mPressureSensorInitialized = true;
            mIsCalibrated = true;
            mPendingReferenceAltitude = Double.NaN;
            if (mAltitudeSensor != null) {
                mAltitudeSensor.newValue(baseAltitude + mAltitudeCorrection);
            }
            return true;
        } else {
            mPendingReferenceAltitude = referenceAltitude;
            return false;
        }
    }

    /**
     * Silently re-anchors barometric correction to [lastAltitudeM] after mid-workout crash/service
     * recovery without broadcasting {@link #ALTITUDE_CORRECTION_INTENT} so pre-crash workout rows
     * are never shifted retroactively ({@code REQ-STB-025.3}).
     */
    public synchronized void reanchorSilently(double lastAltitudeM) {
        if (!Double.isFinite(lastAltitudeM) || lastAltitudeM <= -500.0 || lastAltitudeM >= 9000.0) {
            return;
        }
        double baseAltitude = !Double.isNaN(mFilteredRawAltitude) ? mFilteredRawAltitude : mLastRawAltitude;
        if (!Double.isNaN(baseAltitude)) {
            mAltitudeCorrection = lastAltitudeM - baseAltitude;
            mPressureSensorInitialized = true;
            mIsCalibrated = true;
            mPendingReferenceAltitude = Double.NaN;
            mPendingSilentAnchorAltitude = Double.NaN;
            if (mAltitudeSensor != null) {
                mAltitudeSensor.newValue(baseAltitude + mAltitudeCorrection);
            }
        } else {
            mPendingSilentAnchorAltitude = lastAltitudeM;
        }
    }

    public synchronized boolean isCalibrated() {
        return mIsCalibrated;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    double getAltitudeCorrection() {
        return mAltitudeCorrection;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setLastRawAltitude(double rawAltitude) {
        mLastRawAltitude = rawAltitude;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    double getLastRawAltitude() {
        return mLastRawAltitude;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    MySensor<Number> getAltitudeSensor() {
        return mAltitudeSensor;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    boolean isPressureSensorInitialized() {
        return mPressureSensorInitialized;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setPressureSensorInitialized(boolean initialized) {
        mPressureSensorInitialized = initialized;
    }

    public synchronized void resetCalibrationState() {
        mLastCalibrationTimeMs = -1L;
        mIsCalibrated = false;
        mAltitudeCorrection = 0.0;
        mPendingReferenceAltitude = Double.NaN;
        mPendingSilentAnchorAltitude = Double.NaN;
        mAltitudeFilter.reset();
        mFilteredRawAltitude = Double.NaN;
    }

    public synchronized long getLastCalibrationTimeMs() {
        return mLastCalibrationTimeMs;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setLastCalibrationTimeMs(long timeMs) {
        mLastCalibrationTimeMs = timeMs;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    double getFilteredRawAltitude() {
        return mFilteredRawAltitude;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void setFilteredRawAltitude(double filteredAltitude) {
        mFilteredRawAltitude = filteredAltitude;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    BarometricAltitudeFilter getAltitudeFilter() {
        return mAltitudeFilter;
    }


    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (sensor.equals(mPressureSensor)) {
            if (DEBUG) Log.d(TAG, "Accuracy of pressure sensor changed");
            // TODO do something?
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (DEBUG) Log.d(TAG, "onSensorChanged");

        if (!mPressureSensorRegistered) {
            mPressureSensorRegistered = true;

            registerSensors();
        }

        handlePressureMeasurement(event.values[0]);
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    synchronized void handlePressureMeasurement(float pressureHpa) {
        mLastRawAltitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, pressureHpa);
        // REQ-TRK-057.1: Apply non-linear outlier rejection to raw altitude stream
        mFilteredRawAltitude = mAltitudeFilter.filter(mLastRawAltitude, System.currentTimeMillis());

        if (!Double.isNaN(mPendingSilentAnchorAltitude)) {
            double target = mPendingSilentAnchorAltitude;
            mPendingSilentAnchorAltitude = Double.NaN;
            mAltitudeCorrection = target - mFilteredRawAltitude;
            mPressureSensorInitialized = true;
            mIsCalibrated = true;
        } else if (!Double.isNaN(mPendingReferenceAltitude)) {
            calibrate(mPendingReferenceAltitude);
        } else if (!mPressureSensorInitialized) {
            initPressureSensor();
        }
        mAltitudeSensor.newValue(mFilteredRawAltitude + mAltitudeCorrection);
    }

//    protected double getAltitude(double p0, double p)
//    {
//        return 44330 * (1-Math.pow((p/p0), 1/5.255));
//    }

}