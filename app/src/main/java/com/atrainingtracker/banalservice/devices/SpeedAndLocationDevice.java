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

import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper;

import java.util.ArrayDeque;
import java.util.Deque;


public abstract class SpeedAndLocationDevice extends MyDevice implements SensorEventListener {
    public static final double ACCURACY_THRESHOLD = 200;
    public static final long INACTIVITY_TIMEOUT_MS = 10000L;
    public static final long DECAY_INTERVAL_MS = 1000L;
    public static final double DECAY_FACTOR = 0.5;
    public static final double SPEED_ZERO_THRESHOLD = 0.1;
    // REQ-FIL-100.1: Cold-start & unpin degraded-accuracy fallback speed-spike guard thresholds
    public static final double COLD_START_DEGRADED_ACCURACY_M = 15.0;
    public static final double COLD_START_DEGRADED_MAX_SPEED_MPS = 6.0;
    public static final int ESTABLISHED_OUTDOOR_MOTION_TICKS = 3;

    protected static final int SAMPLING_TIME = 1000;
    protected static final int MIN_DISTANCE = 0;
    private static final String TAG = "GPSSpeedAndLocationDevice";
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected volatile boolean LocationAvailable = false;
    protected MySensor<Double> mLongitudeSensor;
    protected MySensor<Double> mLatitudeSensor;
    protected MySensor<Double> mAccuracySensor;
    protected MySensor<Double> mBearingSensor;
    protected MySensor<Double> mAltitudeSensor;
    protected MySensor<Double> mSpeedSensor;
    protected MySensor<Double> mLineDistanceSensor;
    protected MySensor<Double> mPaceSensor;
    protected MyDoubleAccumulatorSensor mDistanceSensor;
    protected MyDoubleAccumulatorSensor mLapDistanceSensor;
    protected Location mPrevLocation, mStartLocation = null;
    double mDistance, mSpeed;
    protected boolean mIsDecaying = false;

    // REQ-TRK-048.2 & REQ-TRK-048.3: Stationary anchor coordinates and pinning state
    protected Location mStationaryAnchor = null;
    protected volatile boolean mIsStationaryPinned = false;
    protected double mFilteredLatitude = Double.NaN;
    protected double mFilteredLongitude = Double.NaN;

    // REQ-TRK-074.3: Consecutive stationary candidate updates required before entering stationary pinned state
    public static final int STATIONARY_PINNING_HYSTERESIS_TICKS = 3;
    protected int mStationaryHysteresisCount = 0;
    // REQ-FIL-100.1: Consecutive non-spiked unpinned moving fixes establishing steady-state outdoor motion
    protected int mEstablishedMotionFixCount = 0;

    // REQ-TRK-077.1: Indoor GPS suppression mode flag
    protected volatile boolean mIsIndoorMode = false;

    // REQ-TRK-077.3: Hardware accelerometer listener & rolling rest-variance engine
    public static final double ACCELEROMETER_REST_VARIANCE_THRESHOLD = 0.05;
    public static final long ACCELEROMETER_WINDOW_MS = 2000L;
    public static final long ACCELEROMETER_STALENESS_MS = 1000L;
    protected Sensor mAccelerometerSensor = null;
    protected boolean mAccelRegistered = false;

    private static class AccelSample {
        final long timestampMs;
        final double norm;

        AccelSample(long timestampMs, double norm) {
            this.timestampMs = timestampMs;
            this.norm = norm;
        }
    }

    private final Deque<AccelSample> mAccelSamples = new ArrayDeque<>();

    protected Handler mWatchdogHandler;
    private final Runnable mInactivityRunnable = new Runnable() {
        @Override
        public void run() {
            onInactivityTimeout();
        }
    };
    private final Runnable mDecayRunnable = new Runnable() {
        @Override
        public void run() {
            triggerDecayTick();
        }
    };


    public SpeedAndLocationDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType) {
        super(context, mySensorManager, deviceType);
        if (DEBUG) {
            Log.d(TAG, "constructor");
        }
    }

    protected synchronized Handler getWatchdogHandler() {
        if (mWatchdogHandler == null) {
            try {
                Looper looper = null;
                if (mContext != null) {
                    looper = mContext.getMainLooper();
                }
                if (looper == null) {
                    looper = Looper.getMainLooper();
                }
                if (looper != null) {
                    mWatchdogHandler = new Handler(looper);
                }
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Cannot initialize Handler in current environment: " + t.getMessage());
            }
        }
        return mWatchdogHandler;
    }

    public synchronized void setWatchdogHandler(Handler handler) {
        mWatchdogHandler = handler;
    }

    protected synchronized void resetWatchdog() {
        Handler handler = getWatchdogHandler();
        if (handler != null) {
            try {
                handler.removeCallbacks(mInactivityRunnable);
                handler.removeCallbacks(mDecayRunnable);
                handler.postDelayed(mInactivityRunnable, INACTIVITY_TIMEOUT_MS);
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Failed to reset watchdog: " + t.getMessage());
            }
        }
    }

    protected synchronized void cancelWatchdog() {
        if (mWatchdogHandler != null) {
            try {
                mWatchdogHandler.removeCallbacks(mInactivityRunnable);
                mWatchdogHandler.removeCallbacks(mDecayRunnable);
            } catch (Throwable t) {
                if (DEBUG) Log.w(TAG, "Failed to cancel watchdog: " + t.getMessage());
            }
        }
    }

    protected synchronized void onInactivityTimeout() {
        if (DEBUG) Log.d(TAG, "onInactivityTimeout(): initiating speed decay");
        triggerDecayTick();
    }

    /**
     * Immediately publishes 0.0 m/s speed and null pace without altering pinned coordinates,
     * stationary anchor, previous location, or distance accumulators (REQ-FIL-041.1, ATT-9601).
     */
    protected synchronized void publishStationaryZeroSpeed() {
        cancelWatchdog();
        mIsDecaying = false;
        mSpeed = 0.0;
        if (mSpeedSensor != null) {
            mSpeedSensor.newValue(0.0);
        }
        if (mPaceSensor != null) {
            mPaceSensor.newValue(null);
        }
    }

    protected synchronized void triggerDecayTick() {
        if (mIsIndoorMode && hasIndoorExternalSpeedSource()) return;
        mIsDecaying = true;
        mSpeed = mSpeed * DECAY_FACTOR;
        if (mSpeed <= SPEED_ZERO_THRESHOLD) {
            mSpeed = 0.0;
            if (mSpeedSensor != null) {
                mSpeedSensor.newValue(0.0);
            }
            if (mPaceSensor != null) {
                mPaceSensor.newValue(null);
            }
            if (DEBUG) Log.d(TAG, "triggerDecayTick(): speed clamped to 0.0, decay stopped");
        } else {
            if (mSpeedSensor != null) {
                mSpeedSensor.newValue(mSpeed);
            }
            if (mPaceSensor != null) {
                mPaceSensor.newValue(1.0 / mSpeed);
            }
            Handler handler = getWatchdogHandler();
            if (handler != null) {
                try {
                    handler.postDelayed(mDecayRunnable, DECAY_INTERVAL_MS);
                } catch (Throwable t) {
                    if (DEBUG) Log.w(TAG, "Failed to schedule next decay tick: " + t.getMessage());
                }
            }
            if (DEBUG) Log.d(TAG, "triggerDecayTick(): speed decayed to " + mSpeed);
        }
    }

    public synchronized void triggerInactivityTimeoutForTesting() {
        onInactivityTimeout();
    }

    public synchronized void triggerDecayTickForTesting() {
        triggerDecayTick();
    }

    public synchronized double getSpeed() {
        return mSpeed;
    }

    public synchronized boolean isDecaying() {
        return mIsDecaying;
    }

    protected void LocationAvailable() {
        if (DEBUG) Log.d(TAG, "LocationAvailable()");

        if (!LocationAvailable) {
            LocationAvailable = true;
            registerSensors();
            registerAccelerometer();
            mContext.sendBroadcast(new Intent(BANALService.LOCATION_AVAILABLE_INTENT)
                    .setPackage(mContext.getPackageName()));
        }
    }

    protected void LocationUnavailable() {
        if (DEBUG) Log.d(TAG, "LocationUnavailable()");

        if (LocationAvailable) {
            LocationAvailable = false;
            unregisterSensors();
            unregisterAccelerometer();
            cancelWatchdog();
            if (mSpeed > 0) {
                triggerDecayTick();
            }
            mContext.sendBroadcast(new Intent(BANALService.LOCATION_UNAVAILABLE_INTENT)
                    .setPackage(mContext.getPackageName()));
        }
    }

    @Override
    protected void addSensors() {
        mLongitudeSensor = new MySensor<Double>(this, SensorType.LONGITUDE);
        mLatitudeSensor = new MySensor<Double>(this, SensorType.LATITUDE);
        mAccuracySensor = new MySensor<Double>(this, SensorType.ACCURACY);
        mBearingSensor = new MySensor<Double>(this, SensorType.BEARING);
        if (!managesOwnAltitudeSensor()) {
            mAltitudeSensor = new MySensor<Double>(this, SensorType.ALTITUDE);
        }
        mSpeedSensor = new MySensor<Double>(this, SensorType.SPEED_mps);
        mPaceSensor = new MySensor<Double>(this, SensorType.PACE_spm);
        mLineDistanceSensor = new MySensor<Double>(this, SensorType.LINE_DISTANCE_m);
        mDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m, true);
        mLapDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m_LAP, true);

        addSensor(mLongitudeSensor);
        addSensor(mLatitudeSensor);
        addSensor(mAccuracySensor);
        addSensor(mBearingSensor);
        if (!managesOwnAltitudeSensor() && mAltitudeSensor != null) {
            addSensor(mAltitudeSensor);
        }
        addSensor(mSpeedSensor);
        addSensor(mLineDistanceSensor);
        addSensor(mPaceSensor);
        addSensor(mDistanceSensor);
        addSensor(mLapDistanceSensor);

        mSpeedSensor.newValue(0.0);
        mPaceSensor.newValue(null);
    }

    @Override
    protected void newLap() {
        if (mLapDistanceSensor != null) {
            mLapDistanceSensor.reset();
        }
    }

    @Override
    protected synchronized void onAccumulatorsReset() {
        resetStartLocation();
        cancelWatchdog();
        mIsDecaying = false;
        mSpeed = 0.0;
        if (mSpeedSensor != null) {
            mSpeedSensor.newValue(0.0);
        }
        if (mPaceSensor != null) {
            mPaceSensor.newValue(null);
        }
    }

    @Override
    public synchronized void shutDown() {
        if (DEBUG) Log.i(TAG, "shutDown()");
        cancelWatchdog();
        mIsDecaying = false;
        mStationaryAnchor = null;
        mIsStationaryPinned = false;
        mStationaryHysteresisCount = 0;
        mEstablishedMotionFixCount = 0;
        mFilteredLatitude = Double.NaN;
        mFilteredLongitude = Double.NaN;
        mIsIndoorMode = false;
        unregisterAccelerometer();
        clearAccelerometerBuffer();
        super.shutDown();
    }

    public synchronized void resetStartLocation() {
        if (DEBUG) Log.i(TAG, "resetStartLocation()");
        mStartLocation = null;
        mPrevLocation = null;
        mStationaryAnchor = null;
        mIsStationaryPinned = false;
        mStationaryHysteresisCount = 0;
        mEstablishedMotionFixCount = 0;
        mFilteredLatitude = Double.NaN;
        mFilteredLongitude = Double.NaN;
        clearAccelerometerBuffer();
    }

    /**
     * REQ-TRK-048.2: Returns true if the device is currently pinned to a stationary GPS anchor coordinate.
     */
    public synchronized boolean isStationaryPinned() {
        return mIsStationaryPinned;
    }

    /**
     * REQ-TRK-048.2: Returns the currently pinned stationary GPS anchor location, or null if unpinned.
     */
    public synchronized Location getStationaryAnchor() {
        return mStationaryAnchor;
    }

    /**
     * REQ-TRK-074.3: Returns the current consecutive stationary candidate update count.
     */
    public synchronized int getStationaryHysteresisCount() {
        return mStationaryHysteresisCount;
    }

    /**
     * REQ-TRK-077.1: Sets whether indoor workout mode is active.
     * When true, GPS coordinate drift emission, speed, and distance accumulation are suppressed.
     */
    public synchronized void setIndoorMode(boolean isIndoorMode) {
        mIsIndoorMode = isIndoorMode;
        if (mIsIndoorMode && mPrevLocation != null && mStationaryAnchor == null) {
            mStationaryAnchor = mPrevLocation;
            mIsStationaryPinned = true;
            mStationaryHysteresisCount = 0;
            mEstablishedMotionFixCount = 0;
        }
    }

    /**
     * REQ-TRK-077.1: Returns whether indoor mode is active.
     */
    public synchronized boolean isIndoorMode() {
        return mIsIndoorMode;
    }

    /**
     * REQ-TRK-077.2: Returns true if an active connected external speed sensor (BIKE_SPEED,
     * BIKE_SPEED_AND_CADENCE, RUN_SPEED, BIKE_POWER) reported <= 0.1 m/s within the last 5 seconds.
     */
    public synchronized boolean isExternalSpeedSensorStationary() {
        return isExternalSpeedSensorStationary(System.currentTimeMillis());
    }

    /** Optional subclass hook excluding a fault-vetoed external speed sensor from standstill pinning (REQ-FIL-086.4). */
    protected boolean shouldIgnoreExternalSpeedStationary(DeviceType deviceType, long nowMs) { return false; }

    /** Optional subclass hook preserving active indoor external speed/pace while GPS remains pinned (REQ-FIL-086.2). */
    protected boolean hasIndoorExternalSpeedSource() { return false; }

    /**
     * REQ-TRK-077.2: Overload for testing and timestamp-synchronized evaluation.
     */
    public synchronized boolean isExternalSpeedSensorStationary(long nowMs) {
        if (mMySensorManager == null) {
            return false;
        }
        DeviceType[] candidateDeviceTypes = new DeviceType[] {
            DeviceType.BIKE_SPEED,
            DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.RUN_SPEED,
            DeviceType.BIKE_POWER
        };
        boolean hasFreshStationary = false;
        for (DeviceType deviceType : candidateDeviceTypes) {
            if (shouldIgnoreExternalSpeedStationary(deviceType, nowMs)) continue;
            MySensor<?> sensor = mMySensorManager.getSensorForDeviceType(SensorType.SPEED_mps, deviceType);
            if (sensor != null && sensor.isActivated()) {
                long lastUpdate = sensor.getLastUpdateTimestamp();
                long effectiveNow = nowMs;
                if (lastUpdate > 1_500_000_000_000L && nowMs < 1_500_000_000_000L) {
                    effectiveNow = System.currentTimeMillis();
                }
                long ageMs = Math.abs(effectiveNow - lastUpdate);
                if (lastUpdate > 0 && ageMs <= 5000) {
                    Object val = sensor.getValue();
                    if (val instanceof Number) {
                        double speedVal = ((Number) val).doubleValue();
                        if (speedVal > 0.1) {
                            return false;
                        } else if (speedVal >= 0.0) {
                            hasFreshStationary = true;
                        }
                    }
                }
            }
        }
        return hasFreshStationary;
    }

    private HandlerThread mImuHandlerThread = null;
    private Handler mImuHandler = null;

    @androidx.annotation.VisibleForTesting
    protected Handler createImuHandler() {
        if (mImuHandler != null) return mImuHandler;
        try {
            HandlerThread ht = new HandlerThread("SpeedLocImu", Process.THREAD_PRIORITY_BACKGROUND);
            ht.start();
            Looper looper = ht.getLooper();
            if (looper != null) {
                mImuHandlerThread = ht;
                mImuHandler = new Handler(looper);
                return mImuHandler;
            }
            ht.quitSafely();
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void quitImuHandlerThread() {
        HandlerThread ht = mImuHandlerThread; mImuHandlerThread = null; mImuHandler = null;
        if (ht != null) { try { ht.quitSafely(); } catch (Throwable ignored) { } }
    }

    /**
     * Registers the hardware accelerometer listener on a dedicated background HandlerThread (`REQ-SET-147.2`).
     */
    protected synchronized void registerAccelerometer() {
        if (mAccelRegistered) {
            return;
        }
        if (mContext != null) {
            try {
                SensorManager sm = (SensorManager) mContext.getSystemService(Context.SENSOR_SERVICE);
                if (sm != null) {
                    mAccelerometerSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                    if (mAccelerometerSensor != null) {
                        Handler handler = createImuHandler();
                        if (handler != null) {
                            sm.registerListener(this, mAccelerometerSensor, SensorManager.SENSOR_DELAY_UI, handler);
                        } else {
                            sm.registerListener(this, mAccelerometerSensor, SensorManager.SENSOR_DELAY_UI);
                        }
                        mAccelRegistered = true;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not register accelerometer: " + e.getMessage());
                quitImuHandlerThread();
            }
        }
    }

    /**
     * Unregisters the hardware accelerometer listener BEFORE quitting the HandlerThread (`REQ-SET-147.2`).
     */
    protected synchronized void unregisterAccelerometer() {
        if (!mAccelRegistered) {
            quitImuHandlerThread();
            return;
        }
        if (mContext != null) {
            try {
                SensorManager sm = (SensorManager) mContext.getSystemService(Context.SENSOR_SERVICE);
                if (sm != null) {
                    if (mAccelerometerSensor != null) {
                        sm.unregisterListener(this, mAccelerometerSensor);
                    } else {
                        sm.unregisterListener(this);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not unregister accelerometer: " + e.getMessage());
            }
        }
        mAccelRegistered = false;
        quitImuHandlerThread();
    }

    /**
     * REQ-TRK-077.3: Ingests an accelerometer measurement (x, y, z) in m/s^2.
     */
    public synchronized void processAccelerometerMeasurement(float x, float y, float z, long timestampMs) {
        double norm = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        mAccelSamples.addLast(new AccelSample(timestampMs, norm));
        purgeOldAccelerometerSamples(timestampMs);
    }

    private void purgeOldAccelerometerSamples(long nowMs) {
        long cutoff = nowMs - ACCELEROMETER_WINDOW_MS;
        while (!mAccelSamples.isEmpty() && mAccelSamples.peekFirst().timestampMs < cutoff) {
            mAccelSamples.removeFirst();
        }
    }

    public synchronized void clearAccelerometerBuffer() {
        mAccelSamples.clear();
    }

    public synchronized int getAccelerometerSampleSize() {
        return mAccelSamples.size();
    }

    public synchronized double getAccelerometerVariance() {
        return computeAccelerometerVariance();
    }

    private double computeAccelerometerVariance() {
        if (mAccelSamples.size() < 3) {
            return Double.NaN;
        }
        double sum = 0.0;
        for (AccelSample sample : mAccelSamples) {
            sum += sample.norm;
        }
        double mean = sum / mAccelSamples.size();
        double sumSqDiff = 0.0;
        for (AccelSample sample : mAccelSamples) {
            double diff = sample.norm - mean;
            sumSqDiff += diff * diff;
        }
        return sumSqDiff / mAccelSamples.size();
    }

    /**
     * REQ-TRK-077.3: Returns true if rolling variance of accelerometer norm over 1.5-2.0s is <= 0.05 (m/s^2)^2.
     */
    public synchronized boolean isAccelerometerAtRest() {
        return isAccelerometerAtRest(System.currentTimeMillis());
    }

    /**
     * REQ-TRK-077.3: Overload for testing and timestamp-synchronized evaluation.
     */
    public synchronized boolean isAccelerometerAtRest(long nowMs) {
        if (mAccelSamples.isEmpty()) {
            return false;
        }
        long effectiveNow = nowMs;
        long newestTs = mAccelSamples.peekLast().timestampMs;
        if (newestTs < 1_500_000_000_000L && nowMs > 1_500_000_000_000L) {
            effectiveNow = newestTs;
        } else if (newestTs > 1_500_000_000_000L && nowMs < 1_500_000_000_000L) {
            effectiveNow = System.currentTimeMillis();
        }
        purgeOldAccelerometerSamples(effectiveNow);
        if (mAccelSamples.size() < 3) {
            return false;
        }
        AccelSample newest = mAccelSamples.peekLast();
        if (newest == null || Math.abs(effectiveNow - newest.timestampMs) > ACCELEROMETER_STALENESS_MS) {
            return false;
        }
        double variance = computeAccelerometerVariance();
        return !Double.isNaN(variance) && variance <= ACCELEROMETER_REST_VARIANCE_THRESHOLD;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event != null && event.sensor != null && event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            if (event.values != null && event.values.length >= 3) {
                processAccelerometerMeasurement(event.values[0], event.values[1], event.values[2], System.currentTimeMillis());
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // No-op
    }

    /**
     * REQ-FIL-036.1: Optional subclass hook allowing corroborated cold-start motion to release
     * coarse-accuracy stationary pinning. Defaults to {@code false} so standalone GPS and Google
     * Fused devices retain identical behavior; evaluated strictly after {@code mIsIndoorMode}
     * and before {@code extStationary || accelAtRest} vetoes in {@link #onNewLocation(Location)}.
     */
    protected boolean shouldReleaseColdStartStationaryPin(Location location) {
        return false;
    }

    /**
     * REQ-STB-050.3: Returns {@code true} when a corroborated, freshly moving external wheel
     * sensor (>= 1.5 m/s) overrides the 2-second rolling accelerometer rest-variance veto on
     * outdoor roll-out (never bypassing {@code mIsIndoorMode} or {@code extStationary}).
     */
    protected boolean hasFreshMovingExternalWheel() {
        return false;
    }

    /**
     * Returns {@code true} when a subclass records raw GNSS locations directly before any in-place
     * fusion/mutation (e.g. {@link AttFusedDevice}), preventing duplicate rows in
     * {@link #onNewLocation(Location)} (REQ-EXP-045.1, ATT-9348).
     */
    protected boolean recordsRawLocationDirectly() {
        return false;
    }

    /**
     * Returns {@code true} when a subclass supplies EKF-fused speed in {@link Location#getSpeed()}
     * that must not be overwritten by the {@code REQ-TRK-056.2} raw geometric fallback across
     * post-pause coordinate snaps (REQ-FIL-041.3, ATT-9601). Defaults to {@code false} so
     * standalone GPS and Google Fused retain identical behavior.
     */
    protected boolean trustsFusedLocationSpeed() {
        return false;
    }

    /**
     * Returns {@code true} when a unified 3D subclass (e.g. {@code AttFusedDevice}) exclusively
     * owns {@link SensorType#ALTITUDE} lifecycle and publication so {@link #addSensors()} and
     * {@link #onNewLocation(Location)} do not create, shadow, or overwrite EKF altitude with raw
     * GNSS altitude (REQ-FIL-064.2, ATT-9859).
     */
    protected boolean managesOwnAltitudeSensor() {
        return false;
    }

    /** Optional subclass kinematic distance increment (m), or NaN for default 2D chord (REQ-FIL-074.1). */
    protected double resolveFusedDistanceIncrementMeters(Location location, long dtMs, double rawChordMeters) {
        return Double.NaN;
    }

    /** Notifies kinematic subclasses when indoor/stationary pinning suppresses distance (REQ-FIL-074.1). */
    protected void onDistanceSuppressedByStationaryPin() {
        // Default no-op for standalone GPS and Google Fused devices.
    }

    /** Returns true when a raw provider emits > 6 m/s at >= 15 m accuracy during cold-start/unpin (REQ-FIL-100.1). */
    protected boolean isColdStartDegradedSpeedSpike(
            boolean wasPinned, boolean isInitialFix, double accuracyMeters, double rawSpeedMps, double evalSpeedMps) {
        if (trustsFusedLocationSpeed() || !Double.isFinite(accuracyMeters)
                || accuracyMeters < COLD_START_DEGRADED_ACCURACY_M) {
            return false;
        }
        if (!isInitialFix && !wasPinned && mEstablishedMotionFixCount >= ESTABLISHED_OUTDOOR_MOTION_TICKS) {
            return false;
        }
        return (Double.isFinite(rawSpeedMps) && rawSpeedMps > COLD_START_DEGRADED_MAX_SPEED_MPS)
                || (Double.isFinite(evalSpeedMps) && evalSpeedMps > COLD_START_DEGRADED_MAX_SPEED_MPS);
    }

    private double applyFusedDistanceOverride(Location location, long dtMs, double rawChordMeters, double fallbackDelta) {
        double fusedDelta = resolveFusedDistanceIncrementMeters(location, dtMs, rawChordMeters);
        double safeFallback = Double.isFinite(fallbackDelta) ? Math.max(0.0, fallbackDelta) : 0.0;
        return Double.isFinite(fusedDelta) ? Math.max(0.0, fusedDelta) : safeFallback;
    }

    public void onNewLocation(Location location) {
        if (DEBUG) Log.i(TAG, "onNewLocation()");

        if (location != null) {
            if (!recordsRawLocationDirectly()) {
                com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel rawChannel =
                        getDeviceType() == DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED
                                ? com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GNSS_FUSED
                                : com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GNSS;
                com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder.recordLocation(
                        location, location.getTime() > 0L ? location.getTime() : System.currentTimeMillis(), rawChannel);
                com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge.forwardLocationSample(
                        mContext, location);
                if (getDeviceType() == DeviceType.SPEED_AND_LOCATION_GPS) {
                    com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.onRawGnssLocation(mContext, location);
                }
            }
            double accuracyThreshold = SettingsDataStoreJavaHelper.getGpsAccuracyThreshold(mContext);
            if (DEBUG)
                Log.d(TAG, "new location, provider: " + location.getProvider() + ", accuracy=" + location.getAccuracy() + ", threshold=" + accuracyThreshold);
            if (location.getAccuracy() <= accuracyThreshold) {
                LocationAvailable();
                resetWatchdog();

                // REQ-TRK-074.1: Ignore sub-interval (< 250ms) and duplicate fixes (rawDelta == 0.0 && dt < 900ms)
                if (mPrevLocation != null && location.getTime() > 0 && mPrevLocation.getTime() > 0) {
                    long dt_ms = location.getTime() - mPrevLocation.getTime();
                    double rawDelta = mPrevLocation.distanceTo(location);
                    if (dt_ms >= 0 && (dt_ms < 250 || (rawDelta == 0.0 && dt_ms < 900))) {
                        if (DEBUG) {
                            Log.d(TAG, "Ignoring duplicate/sub-interval location: dt=" + dt_ms + "ms, rawDelta=" + rawDelta + "m");
                        }
                        return;
                    }
                }

                // save the first location, i.e., the start location
                if (mStartLocation == null) {
                    mStartLocation = location;
                }

                // REQ-TRK-048.2: Dynamic accuracy-scaled deadband radius R = max(3.0m, 0.6 * accuracy)
                double deadbandRadius = Math.max(3.0, 0.6 * location.getAccuracy());
                // REQ-TRK-056.1: Dynamic accuracy-scaled escape radius for unpinning and movement gating
                double escapeRadius = Math.max(3.0, 1.5 * location.getAccuracy());
                boolean wasPinned = mIsStationaryPinned;
                boolean hasSpeed = location.hasSpeed() || location.getSpeed() > 0.0f;
                float rawSpeed = hasSpeed ? location.getSpeed() : -1.0f;
                boolean isDopplerStationary = hasSpeed && (rawSpeed <= SPEED_ZERO_THRESHOLD);

                double delta_distance = 0.0;
                long dt_ms = 0;
                if (mPrevLocation != null) {
                    dt_ms = location.getTime() - mPrevLocation.getTime();
                }

                double speed = 0.0;
                boolean degradedColdStartSpike = false;
                boolean teleportClamped = false;
                long evalTime = (location.getTime() > 0) ? location.getTime() : System.currentTimeMillis();
                boolean extStationary = isExternalSpeedSensorStationary(evalTime);
                boolean accelAtRest = isAccelerometerAtRest(evalTime);
                boolean effectiveAccelAtRest = accelAtRest && !hasFreshMovingExternalWheel();

                // REQ-TRK-048.1, REQ-TRK-048.2, REQ-TRK-048.4, REQ-TRK-077: Anchor pinning, deadband gating, and standstill coupling
                if (mIsIndoorMode) {
                    // REQ-TRK-077.1: Indoor GPS suppression unconditionally pins to anchor, clamps speed to 0.0,
                    // and suppresses GPS distance increments while allowing external sensors to record unimpeded.
                    if (mStationaryAnchor == null) {
                        mStationaryAnchor = location;
                    }
                    mIsStationaryPinned = true;
                    mStationaryHysteresisCount = 0;
                    mEstablishedMotionFixCount = 0;
                    delta_distance = 0.0;
                    speed = 0.0;
                    onDistanceSuppressedByStationaryPin();
                } else if (mIsStationaryPinned && mStationaryAnchor != null) {
                    mStationaryHysteresisCount = 0;
                    float distFromAnchor = mStationaryAnchor.distanceTo(location);
                    boolean shouldUnpin = false;
                    if (distFromAnchor > deadbandRadius) {
                        // Unpin if Doppler reports motion, provider lacks Doppler, OR displacement escapes accuracy noise floor
                        if (!hasSpeed || rawSpeed > SPEED_ZERO_THRESHOLD || distFromAnchor > escapeRadius) {
                            shouldUnpin = true;
                        }
                    }
                    // REQ-FIL-036.1: Cold-start release hook runs strictly after mIsIndoorMode and before extStationary/accelAtRest vetoes
                    if (!shouldUnpin && shouldReleaseColdStartStationaryPin(location)) {
                        shouldUnpin = true;
                    }

                    // REQ-TRK-077.2 & REQ-TRK-077.3 & REQ-STB-050.3: Block unpinning if external sensor standstill or IMU rest variance holds
                    if (shouldUnpin && (extStationary || effectiveAccelAtRest)) {
                        shouldUnpin = false;
                    }

                    if (shouldUnpin) {
                        // REQ-TRK-041.1 / REQ-FIL-100.1: Use single-step speed on degraded raw unpins to reject cellar teleports without livelock.
                        double calcSpeed = (dt_ms > 0 && dt_ms < 30000) ? (distFromAnchor / (dt_ms / 1000.0)) : 0.0;
                        double stepSpeed = (mPrevLocation != null && dt_ms > 0 && dt_ms < 30000)
                                ? (mPrevLocation.distanceTo(location) / (dt_ms / 1000.0)) : calcSpeed;
                        if (isColdStartDegradedSpeedSpike(true, false, location.getAccuracy(), hasSpeed ? rawSpeed : 0.0, stepSpeed)) {
                            mStationaryAnchor = location; mIsStationaryPinned = true;
                            mStationaryHysteresisCount = 0; mEstablishedMotionFixCount = 0;
                            delta_distance = 0.0; speed = 0.0;
                            onDistanceSuppressedByStationaryPin();
                        } else {
                            mIsStationaryPinned = false; delta_distance = distFromAnchor;
                            mStationaryAnchor = null; mStationaryHysteresisCount = 0;
                            if (calcSpeed > 70.0) { delta_distance = 0.0; calcSpeed = 0.0; teleportClamped = true; }
                            delta_distance = applyFusedDistanceOverride(location, dt_ms, distFromAnchor, delta_distance);
                            double fallbackSpeed = (!trustsFusedLocationSpeed() && location.getAccuracy() >= COLD_START_DEGRADED_ACCURACY_M)
                                    ? stepSpeed : calcSpeed;
                            if (fallbackSpeed > 70.0) fallbackSpeed = 0.0;
                            // REQ-TRK-056.2 / REQ-FIL-041.3: Fall back to geometric speed if provider reports zero or damped speed (< 0.2 * fallbackSpeed)
                            if (hasSpeed && rawSpeed > SPEED_ZERO_THRESHOLD && (trustsFusedLocationSpeed() || fallbackSpeed <= 1.0 || rawSpeed >= 0.2 * fallbackSpeed)) {
                                speed = rawSpeed;
                            } else if (fallbackSpeed > 0.0 && fallbackSpeed <= 70.0) {
                                speed = fallbackSpeed;
                            }
                        }
                    } else {
                        // Suppress distance creep and zero speed while pinned
                        mEstablishedMotionFixCount = 0;
                        delta_distance = 0.0;
                        speed = 0.0;
                        onDistanceSuppressedByStationaryPin();
                    }
                } else {
                    double rawDelta = (mPrevLocation != null) ? mPrevLocation.distanceTo(location) : 0.0;

                    // REQ-TRK-074.4 & REQ-TRK-048.1 & REQ-TRK-077.2 & REQ-TRK-077.3 & REQ-FIL-100.1: Immediate pinning on initial location fix
                    boolean initialDegradedSpike = (mPrevLocation == null) && isColdStartDegradedSpeedSpike(
                            false, true, location.getAccuracy(), hasSpeed ? rawSpeed : 0.0, 0.0);
                    if (mPrevLocation == null && (isDopplerStationary || !hasSpeed || extStationary || effectiveAccelAtRest || initialDegradedSpike)) {
                        mStationaryAnchor = location;
                        mIsStationaryPinned = true;
                        mStationaryHysteresisCount = 0;
                        mEstablishedMotionFixCount = 0;
                        delta_distance = 0.0;
                        speed = 0.0;
                        onDistanceSuppressedByStationaryPin();
                    } else {
                        // REQ-TRK-074.2 & REQ-TRK-077.2 & REQ-TRK-077.3: Candidate stationary update while moving evaluated against deadbandRadius
                        boolean isCandidateStationary = (isDopplerStationary && rawDelta <= deadbandRadius)
                                || (!hasSpeed && rawDelta <= deadbandRadius && mSpeed <= SPEED_ZERO_THRESHOLD)
                                || extStationary
                                || effectiveAccelAtRest;

                        if (isCandidateStationary) {
                            mStationaryHysteresisCount++;
                            if (mStationaryHysteresisCount >= STATIONARY_PINNING_HYSTERESIS_TICKS) {
                                // REQ-TRK-074.3: Enter pinned stationary state upon 3 consecutive low-displacement updates
                                mStationaryAnchor = location;
                                mIsStationaryPinned = true;
                                mStationaryHysteresisCount = 0;
                                mEstablishedMotionFixCount = 0;
                                delta_distance = 0.0;
                                speed = 0.0;
                                onDistanceSuppressedByStationaryPin();
                            } else {
                                // Transient candidate tick: treat as movement with geometric fallback, do NOT pin
                                delta_distance = rawDelta;
                                double calcSpeed = (dt_ms > 0 && dt_ms < 30000) ? (delta_distance / (dt_ms / 1000.0)) : 0.0;
                                if (isColdStartDegradedSpeedSpike(false, false, location.getAccuracy(), hasSpeed ? rawSpeed : 0.0, calcSpeed)) {
                                    delta_distance = 0.0; mEstablishedMotionFixCount = 0;
                                    speed = Math.min(mSpeed, COLD_START_DEGRADED_MAX_SPEED_MPS); degradedColdStartSpike = true;
                                } else {
                                    if (calcSpeed > 70.0) { delta_distance = 0.0; calcSpeed = 0.0; teleportClamped = true; }
                                    delta_distance = applyFusedDistanceOverride(location, dt_ms, rawDelta, delta_distance);
                                    if (hasSpeed && rawSpeed > SPEED_ZERO_THRESHOLD && (trustsFusedLocationSpeed() || calcSpeed <= 1.0 || rawSpeed >= 0.2 * calcSpeed)) {
                                        speed = rawSpeed;
                                    } else if (calcSpeed > 0.0 && calcSpeed <= 70.0) {
                                        speed = Math.min(calcSpeed, mSpeed);
                                    }
                                }
                            }
                        } else {
                            // Legitimate movement: reset streak (REQ-TRK-041.1 / REQ-FIL-100.1)
                            mStationaryHysteresisCount = 0;
                            delta_distance = rawDelta;
                            double calcSpeed = (dt_ms > 0 && dt_ms < 30000) ? (delta_distance / (dt_ms / 1000.0)) : 0.0;
                            if (isColdStartDegradedSpeedSpike(false, false, location.getAccuracy(), hasSpeed ? rawSpeed : 0.0, calcSpeed)) {
                                delta_distance = 0.0; mEstablishedMotionFixCount = 0;
                                speed = Math.min(mSpeed, COLD_START_DEGRADED_MAX_SPEED_MPS); degradedColdStartSpike = true;
                            } else {
                                if (calcSpeed > 70.0) { delta_distance = 0.0; calcSpeed = 0.0; teleportClamped = true; }
                                delta_distance = applyFusedDistanceOverride(location, dt_ms, rawDelta, delta_distance);
                                if (hasSpeed && rawSpeed > SPEED_ZERO_THRESHOLD && (trustsFusedLocationSpeed() || calcSpeed <= 1.0 || rawSpeed >= 0.2 * calcSpeed)) {
                                    speed = rawSpeed;
                                } else if (calcSpeed > 0.0 && calcSpeed <= 70.0) {
                                    speed = calcSpeed;
                                }
                            }
                        }
                    }
                }

                if (delta_distance > 0.0) {
                    mDistanceSensor.increment(delta_distance);
                    mLapDistanceSensor.increment(delta_distance);
                }

                // REQ-TRK-048.3: Stationary bearing lock
                double bearing = location.getBearing();
                if (bearing == 0.0f) {
                    if (!mIsStationaryPinned && mPrevLocation != null && delta_distance > 0.5) {
                        bearing = (mPrevLocation.bearingTo(location) + 360.0) % 360.0;
                    } else if (mBearingSensor.getValue() != null) {
                        bearing = mBearingSensor.getValue();
                    }
                } else {
                    if (mIsStationaryPinned && wasPinned && mBearingSensor.getValue() != null) {
                        // While continuously pinned, lock bearing to prevent jitter noise from spinning the compass
                        bearing = mBearingSensor.getValue();
                    }
                }
                mBearingSensor.newValue((bearing + 360.0) % 360.0);

                // Speed smoothing & pace (REQ-STB-050.3: avoid halving EKF-fused speed on unpin from 0.0)
                if (mIsIndoorMode && hasIndoorExternalSpeedSource()) {
                    mIsDecaying = false;
                } else {
                    if (mIsStationaryPinned) {
                        mSpeed = 0.0;
                    } else if (degradedColdStartSpike) {
                        mSpeed = speed;
                    } else if (mIsDecaying || mPrevLocation == null || dt_ms >= 3000 || (wasPinned && trustsFusedLocationSpeed())) {
                        mSpeed = speed;
                    } else {
                        mSpeed = (mSpeed + speed) / 2;
                    }
                    if (!mIsStationaryPinned && !degradedColdStartSpike && !teleportClamped && speed > SPEED_ZERO_THRESHOLD) {
                        mEstablishedMotionFixCount = Math.min(
                                ESTABLISHED_OUTDOOR_MOTION_TICKS, mEstablishedMotionFixCount + 1);
                    }
                    mIsDecaying = false;
                    mSpeedSensor.newValue(mSpeed);
                    if (mSpeed > SPEED_ZERO_THRESHOLD) {
                        mPaceSensor.newValue(1.0 / mSpeed);
                    } else {
                        mPaceSensor.newValue(null);
                    }
                }

                // REQ-TRK-048.2 & REQ-TRK-048.3: Coordinate stabilization & anchor emission
                double latToPublish;
                double lonToPublish;
                if (mIsStationaryPinned && mStationaryAnchor != null) {
                    latToPublish = mStationaryAnchor.getLatitude();
                    lonToPublish = mStationaryAnchor.getLongitude();
                    mFilteredLatitude = latToPublish;
                    mFilteredLongitude = lonToPublish;
                } else {
                    double rawLat = location.getLatitude();
                    double rawLon = location.getLongitude();
                    if (Double.isNaN(mFilteredLatitude) || Double.isNaN(mFilteredLongitude)) {
                        mFilteredLatitude = rawLat;
                        mFilteredLongitude = rawLon;
                    } else {
                        double alpha = Math.min(1.0, Math.max(0.2, mSpeed / 3.0));
                        mFilteredLatitude = mFilteredLatitude + alpha * (rawLat - mFilteredLatitude);
                        mFilteredLongitude = mFilteredLongitude + alpha * (rawLon - mFilteredLongitude);
                    }
                    latToPublish = mFilteredLatitude;
                    lonToPublish = mFilteredLongitude;
                }

                mLongitudeSensor.newValue(lonToPublish);
                mLatitudeSensor.newValue(latToPublish);
                mAccuracySensor.newValue(location.getAccuracy() + 0.0);
                if (!managesOwnAltitudeSensor() && mAltitudeSensor != null) {
                    Double altToPublish = MslAltitudeResolver.resolveMslAltitudeMeters(location, mContext);
                    if (altToPublish != null) {
                        mAltitudeSensor.newValue(altToPublish);
                    }
                }

                if (mIsStationaryPinned && mStationaryAnchor != null) {
                    mLineDistanceSensor.newValue(mStationaryAnchor.distanceTo(mStartLocation) + 0.0);
                } else {
                    mLineDistanceSensor.newValue(location.distanceTo(mStartLocation) + 0.0);
                }

                // finally, save the location
                mPrevLocation = location;

                // also broadcast that we have a new location
                Intent intent = new Intent(BANALService.NEW_LOCATION_INTENT)
                        .putExtra(BANALService.LATITUDE, latToPublish)
                        .putExtra(BANALService.LONGITUDE, lonToPublish)
                        .putExtra(BANALService.LOCATION_PROVIDER, location.getProvider())
                        .setPackage(mContext.getPackageName());
                mContext.sendBroadcast(intent);
            }
        }
    }

    /**
     * Re-registers location updates if permissions or providers became available after initialization (ATT-3045).
     */
    public void checkOrReRegisterLocationUpdates() {
        // Default no-op, overridden by subclasses that attach location listeners
    }
}
