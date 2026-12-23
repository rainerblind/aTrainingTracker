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

import static java.lang.Math.abs;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.filters.FilterData;
import com.atrainingtracker.banalservice.filters.FilterType;
import com.atrainingtracker.banalservice.filters.FilteredSensorData;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.ProxySensor;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.util.LifecycleUtils;

import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * a device to calculate the vertical speed, slope, ascent, and descent.
 */
public class VerticalSpeedAndSlopeDevice extends MyDevice {


    private static final String TAG = "VerticalSpeedAndSlopeDevice";
    private static final Boolean DEBUG = BANALService.getDebug(false);

    private final ScheduledExecutorService mScheduler = createScheduler();

    private MySensor<Integer> mVerticalSpeedSensor;
    private MySensor<Integer> mSlopeSensor;
    private MyDoubleAccumulatorSensor mAscentSensor;
    private MyDoubleAccumulatorSensor mDescentSensor;

    private Double mLastAltitude;
    private Double mLastAltitudeSuperFiltered;
    private MyDevice mLastAltitudeSourceDevice;

    // VAM linear regression sliding window (REQ-FIL-012, ATT-1621)
    public static final int VAM_WINDOW_SIZE = 15;
    private final double[] mAltitudeHistory = new double[VAM_WINDOW_SIZE];
    private int mAltitudeHistoryCount = 0;
    private int mAltitudeHistoryHead = 0;

    // Tuning parameters
    private static final FilterData cAltitudeFilter = new FilterData(null, SensorType.ALTITUDE, FilterType.MOVING_AVERAGE_TIME, 21);
    private static final FilterData cAltitudeSuperFilter = new FilterData(null, SensorType.ALTITUDE, FilterType.MOVING_AVERAGE_TIME, 5*60);
    private static final FilterData cSpeedFilter = new FilterData(null, SensorType.SPEED_mps, FilterType.MOVING_AVERAGE_TIME, 21);
    private static final FilterData cAccuracyFilter = new FilterData(null, SensorType.ACCURACY, FilterType.INSTANTANEOUS, 1);
    private static final double MIN_SPEED = 0.5;  // min speed to calculate slope

    // GPS Accuracy and Low-Speed Wander Gating Thresholds (REQ-FIL-012, TST-FIL-004, ATT-1738)
    public static final double VAM_MAX_GPS_ACCURACY_METERS = 20.0;
    public static final double VAM_LOW_SPEED_DRIFT_THRESHOLD_MPS = 1.2;

    // Instantaneous same-device altitude step threshold for EKF/source re-anchor re-seeding (REQ-FIL-024.3, ATT-8707)
    public static final double ALTITUDE_STEP_RESEED_THRESHOLD_METERS = 15.0;

    // Post-pause slope warm-up & physical grade / single-sample spike bounds (REQ-FIL-092, ATT-10650, ATT-10836)
    public static final int POST_PAUSE_MIN_MOVING_SAMPLES = 5;
    public static final int STATIONARY_VAM_WARMUP_SAMPLES = 5;
    public static final double MAX_PHYSICAL_SLOPE_PERCENT = 35.0;
    public static final double MAX_VERTICAL_STEP_BASE_MPS = BarometricAltitudeFilter.DEFAULT_MAX_SLEW_RATE_MPS;
    public static final double MAX_MOVING_VERTICAL_STEP_BASE_MPS = 1.6;
    public static final double STATIONARY_ASCENT_DESCENT_HYSTERESIS_METERS = 2.0;

    // Tracks recent same-device step reseed delta to suppress double-shift if 1-Hz calculateMetrics()
    // raced ahead of asynchronous AttFusedDevice.ALTITUDE_CORRECTION_INTENT delivery (REQ-FIL-072.3).
    private double mPendingReseedStepDelta = 0.0;
    private int mPendingReseedTicksRemaining = 0;

    private boolean mWasPausedOrAutoPaused = false;
    private boolean mPostResumeGateActive = false;
    private int mPostResumeMovingSampleCount = 0;
    @Nullable
    private Double mLastHistoryAltitude = null;
    @Nullable
    private Double mPendingGlitchAltitude = null;
    @Nullable
    private Double mLastSlewSuperAltitude = null;
    @Nullable
    private Double mPendingSuperGlitchAltitude = null;

    private final BroadcastReceiver mTrackingStateChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            synchronized (VerticalSpeedAndSlopeDevice.this) {
                if (TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()) {
                    mWasPausedOrAutoPaused = true;
                } else if (mWasPausedOrAutoPaused) {
                    mWasPausedOrAutoPaused = false;
                    resetOnPauseResumeLocked();
                }
            }
        }
    };

    @SuppressWarnings("deprecation")
    private static boolean isCalibrationCapableAltitudeDevice(@Nullable MyDevice device) {
        if (device == null || device.getDeviceType() == null) return false;
        DeviceType type = device.getDeviceType();
        return type == DeviceType.ALTITUDE_FROM_PRESSURE || type == DeviceType.ATT_FUSED;
    }

    private final BroadcastReceiver mAltitudeCorrectionReceiver = new BroadcastReceiver() {
        @Override
        @SuppressWarnings("deprecation")
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            double delta = intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0);
            if (!Double.isFinite(delta) || Math.abs(delta) < 0.1 || Math.abs(delta) > 500.0) return;

            // REQ-FIL-024.1 / REQ-FIL-072.3: Only shift filters when barometric / ATT_FUSED is the canonical ALTITUDE source.
            MySensor<?> activeAltSensor = resolveActiveAltitudeSensor();
            MyDevice activeDevice = (activeAltSensor != null) ? activeAltSensor.getDevice() : null;
            if (!isCalibrationCapableAltitudeDevice(activeDevice)) {
                if (DEBUG) Log.d(TAG, "Ignoring ALTITUDE_CORRECTION_INTENT (active source is not barometric/ATT_FUSED)");
                return;
            }

            synchronized (VerticalSpeedAndSlopeDevice.this) {
                // Guard against >= 15 m 1-Hz timer-race double-shift on ATT_FUSED where checkAltitudeSourceTransition()
                // already re-seeded filters to the post-calibration value before this async broadcast arrived.
                if (activeDevice.getDeviceType().canonical() == DeviceType.ATT_FUSED
                        && mPendingReseedTicksRemaining > 0
                        && Math.abs(mPendingReseedStepDelta) >= ALTITUDE_STEP_RESEED_THRESHOLD_METERS
                        && Math.abs(delta - mPendingReseedStepDelta) <= 2.0) {
                    if (DEBUG) Log.d(TAG, "Skipping duplicate shift after same-device step reseed (delta=" + delta + ")");
                    mPendingReseedStepDelta = 0.0;
                    mPendingReseedTicksRemaining = 0;
                    return;
                }
                mPendingReseedStepDelta = 0.0;
                mPendingReseedTicksRemaining = 0;
                if (mLastAltitudeSuperFiltered != null) {
                    mLastAltitudeSuperFiltered += delta;
                }
                if (mLastSlewSuperAltitude != null) {
                    mLastSlewSuperAltitude += delta;
                }
                if (mPendingSuperGlitchAltitude != null) {
                    mPendingSuperGlitchAltitude += delta;
                }
                if (mLastAltitude != null) {
                    mLastAltitude += delta;
                }
                if (mLastHistoryAltitude != null) {
                    mLastHistoryAltitude += delta;
                }
                if (mPendingGlitchAltitude != null) {
                    mPendingGlitchAltitude += delta;
                }
                int validCount = Math.min(mAltitudeHistoryCount, VAM_WINDOW_SIZE);
                int startIndex = (mAltitudeHistoryHead - validCount + VAM_WINDOW_SIZE) % VAM_WINDOW_SIZE;
                for (int k = 0; k < validCount; k++) {
                    int actualIndex = (startIndex + k) % VAM_WINDOW_SIZE;
                    mAltitudeHistory[actualIndex] += delta;
                }
                BANALService.shiftFilter(cAltitudeFilter, delta);
                BANALService.shiftFilter(cAltitudeSuperFilter, delta);
            }
        }
    };

    public VerticalSpeedAndSlopeDevice(Context context, MySensorManager mySensorManager) {
        this(context, mySensorManager, true);
    }

    @VisibleForTesting
    public VerticalSpeedAndSlopeDevice(Context context, MySensorManager mySensorManager, boolean autoStartScheduler) {
        super(context, mySensorManager, DeviceType.VERTICAL_SPEED_AND_SLOPE);
        if (DEBUG) Log.i(TAG, "VerticalSpeedAndSlopeDevice");

        BANALService.createFilter(cAltitudeFilter);
        BANALService.createFilter(cAltitudeSuperFilter);
        BANALService.createFilter(cSpeedFilter);
        BANALService.createFilter(cAccuracyFilter);

        ContextCompat.registerReceiver(mContext, mAltitudeCorrectionReceiver,
                new IntentFilter(AttFusedDevice.ALTITUDE_CORRECTION_INTENT),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(mContext, mTrackingStateChangedReceiver,
                new IntentFilter(TrainingApplication.TRACKING_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);

        registerSensors();

        if (autoStartScheduler) {
            mScheduler.scheduleWithFixedDelay(this::runScheduledMetricsTick, 1, 1, TimeUnit.SECONDS);
        }
    }

    /** Creates the named daemon executor for 1-Hz vertical speed/slope metrics ({@code REQ-STB-051.4}). */
    protected ScheduledExecutorService createScheduler() {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "VerticalSpeedAndSlope-1Hz");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Executes a 1-Hz tick with exception containment so {@link #mScheduler} never dies ({@code REQ-STB-051.4}). */
    @VisibleForTesting
    void runScheduledMetricsTick() {
        try {
            calculateMetrics();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            try {
                Log.w(TAG, "Error during 1 Hz vertical speed/slope metrics tick; continuing scheduler", e);
            } catch (RuntimeException ignored) { /* Plain JVM unit tests without android.util.Log */ }
        }
    }

    @Override
    public String getName() {
        return "Vertical speed and slope";
    }

    @Override
    public void shutDown() {
        super.shutDown();
        LifecycleUtils.safeUnregisterReceiver(mContext, mAltitudeCorrectionReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(mContext, mTrackingStateChangedReceiver, TAG);

        if (mScheduler != null && !mScheduler.isShutdown()) {
            mScheduler.shutdownNow();
        }
    }

    @Override
    protected void addSensors() {
        if (DEBUG) Log.i(TAG, "addSensors()");

        mVerticalSpeedSensor = new MySensor<>(this, SensorType.VERTICAL_SPEED);
        mSlopeSensor = new MySensor<>(this, SensorType.SLOPE);
        mAscentSensor = new MyDoubleAccumulatorSensor(this, SensorType.ASCENT, true);
        mDescentSensor = new MyDoubleAccumulatorSensor(this, SensorType.DESCENT, true);

        addSensor(mVerticalSpeedSensor);
        addSensor(mSlopeSensor);
        addSensor(mAscentSensor);
        addSensor(mDescentSensor);
    }

    /**
     * Calculates the least-squares linear regression slope (in m/s) over an equidistant 1Hz altitude history.
     *
     * @param history Circular buffer of altitude samples.
     * @param count Number of valid samples in the buffer (up to VAM_WINDOW_SIZE).
     * @param headIndex Index where the next sample will be inserted.
     * @return Estimated rate of change in m/s (slope beta).
     */
    public static double calculateLinearRegressionSlope(double[] history, int count, int headIndex) {
        if (history == null || count < 2) {
            return 0.0;
        }

        int m = Math.min(count, history.length);
        // chronological order: oldest sample is at (headIndex - m + history.length) % history.length
        int startIndex = (headIndex - m + history.length) % history.length;

        double center = (m - 1) / 2.0;
        double sumNumerator = 0.0;

        for (int k = 0; k < m; k++) {
            int actualIndex = (startIndex + k) % history.length;
            double x_k = history[actualIndex];
            sumNumerator += (k - center) * x_k;
        }

        double denominator = (m * (m * m - 1.0)) / 12.0;
        if (denominator == 0.0) {
            return 0.0;
        }

        return sumNumerator / denominator;
    }

    /**
     * Backward-compatible overload resolving VAM with default acceptable accuracy (0.0m).
     */
    public static int calculateVam(double[] history, int count, int headIndex, double speedMps, double minSpeed) {
        return calculateVam(history, count, headIndex, speedMps, minSpeed, 0.0);
    }

    /**
     * Resolves the filtered, stabilized vertical speed in m/h with location accuracy gating,
     * low-speed drift damping, stationary suppression, noise deadband, and outlier boundary clamping
     * (REQ-FIL-012, TST-FIL-004, ATT-1621, ATT-1738).
     *
     * @param history Circular buffer of altitude samples.
     * @param count Number of valid samples in buffer.
     * @param headIndex Index of next insertion.
     * @param speedMps Current horizontal speed in m/s.
     * @param minSpeed Minimum horizontal speed threshold in m/s.
     * @param accuracyMeters Current GPS horizontal accuracy in meters (NaN or <= 20.0m considered acceptable).
     * @return Stabilized vertical speed in m/h.
     */
    public static int calculateVam(double[] history, int count, int headIndex, double speedMps, double minSpeed, double accuracyMeters) {
        // Location Accuracy Gating: if GPS accuracy is degraded (> 20.0m), suppress VAM noise (REQ-FIL-012, ATT-1738)
        if (!Double.isNaN(accuracyMeters) && accuracyMeters > VAM_MAX_GPS_ACCURACY_METERS) {
            return 0;
        }

        double slopeMps = calculateLinearRegressionSlope(history, count, headIndex);
        double rawVam = slopeMps * 3600.0;

        double verticalSpeed;
        if (Math.abs(speedMps) < minSpeed) {
            // Stationary athlete: suppress ambient barometric/GPS jitter (< 150 m/h)
            // but preserve genuine vertical movement (e.g. elevator, ski lift >= 150 m/h)
            if (Math.abs(rawVam) < 150.0) {
                verticalSpeed = 0.0;
            } else {
                verticalSpeed = rawVam;
            }
        } else if (Math.abs(speedMps) < VAM_LOW_SPEED_DRIFT_THRESHOLD_MPS) {
            // Low-speed GPS drift / indoor wander (0.5 <= speed < 1.2 m/s):
            // Enforce elevated deadband (< 150 m/h) to reject phantom speed jitter
            if (Math.abs(rawVam) < 150.0) {
                verticalSpeed = 0.0;
            } else {
                verticalSpeed = rawVam;
            }
        } else {
            // Moving athlete at athletic speed (>= 1.2 m/s): apply flat terrain noise deadband (< 35 m/h)
            if (Math.abs(rawVam) < 35.0) {
                verticalSpeed = 0.0;
            } else {
                verticalSpeed = rawVam;
            }
        }

        // Clamp to physical athletic bounds [-3000, 3000] m/h to reject GPS multipath step glitches
        verticalSpeed = Math.max(-3000.0, Math.min(3000.0, verticalSpeed));
        return (int) Math.round(verticalSpeed);
    }

    @Override
    protected synchronized void onAccumulatorsReset() {
        super.onAccumulatorsReset();
        mLastAltitudeSuperFiltered = null;
        mLastSlewSuperAltitude = null;
        mPendingSuperGlitchAltitude = null;
        mLastAltitude = null;
        mLastAltitudeSourceDevice = null;
        mPendingReseedStepDelta = 0.0;
        mPendingReseedTicksRemaining = 0;
        mWasPausedOrAutoPaused = false;
        mPostResumeGateActive = false;
        mPostResumeMovingSampleCount = 0;
        mLastHistoryAltitude = null;
        mPendingGlitchAltitude = null;
        mAltitudeHistoryHead = 0;
        mAltitudeHistoryCount = 0;
        Arrays.fill(mAltitudeHistory, 0.0);
    }

    /**
     * Resets ring-buffer history, speed/altitude moving-average filters, and post-resume slope
     * warm-up state across manual or auto-pause resume transitions ({@code REQ-FIL-092.1}).
     */
    @VisibleForTesting
    synchronized void resetOnPauseResume() {
        resetOnPauseResumeLocked();
    }

    private void resetOnPauseResumeLocked() {
        mAltitudeHistoryHead = 0;
        mAltitudeHistoryCount = 0;
        Arrays.fill(mAltitudeHistory, 0.0);
        mLastHistoryAltitude = null;
        mPendingGlitchAltitude = null;
        mLastAltitudeSuperFiltered = null;
        mLastSlewSuperAltitude = null;
        mPendingSuperGlitchAltitude = null;
        mPendingReseedStepDelta = 0.0;
        mPendingReseedTicksRemaining = 0;

        Double rawAlt = resolveFiniteActiveAltitude();
        mLastAltitude = rawAlt;
        BANALService.reseedFilter(cSpeedFilter, null);
        BANALService.reseedFilter(cAltitudeFilter, rawAlt);
        BANALService.reseedFilter(cAltitudeSuperFilter, rawAlt);

        mPostResumeMovingSampleCount = 0;
        mPostResumeGateActive = true;
        if (mVerticalSpeedSensor != null) {
            mVerticalSpeedSensor.newValue(0);
        }
        if (mSlopeSensor != null) {
            mSlopeSensor.newValue(0);
        }
    }

    @Nullable
    private Double resolveFiniteActiveAltitude() {
        MySensor<?> altSensor = resolveActiveAltitudeSensor();
        if (altSensor == null) {
            return null;
        }
        Object val = altSensor.getValue();
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            if (Double.isFinite(d)) {
                return d;
            }
        }
        return null;
    }

    @VisibleForTesting
    synchronized void calculateMetrics() {
        if (DEBUG) Log.i(TAG, "calculateMetrics()");

        if (TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()) {
            mWasPausedOrAutoPaused = true;
            return;
        }
        if (mWasPausedOrAutoPaused) {
            mWasPausedOrAutoPaused = false;
            resetOnPauseResumeLocked();
        }

        // Check for active altitude source transition (REQ-FIL-012.5, ATT-5373)
        checkAltitudeSourceTransition();

        // get current values
        FilteredSensorData<Double> altitudeFilteredSensorData = BANALService.getFilteredSensorData(cAltitudeFilter);
        FilteredSensorData<Double> speedFilteredSensorData = BANALService.getFilteredSensorData(cSpeedFilter);
        FilteredSensorData<Double> accuracyFilteredSensorData = BANALService.getFilteredSensorData(cAccuracyFilter);

        // check if we have finite filtered altitude values
        if (altitudeFilteredSensorData == null
                || altitudeFilteredSensorData.getValue() == null
                || !Double.isFinite(altitudeFilteredSensorData.getValue())) {
            if (DEBUG) Log.i(TAG, "calculateMetrics(): no finite filtered altitude -> return");
            return;
        }

        double speed_mps = (speedFilteredSensorData != null
                && speedFilteredSensorData.getValue() != null
                && Double.isFinite(speedFilteredSensorData.getValue()))
                ? speedFilteredSensorData.getValue() : 0.0;
        double minSpeed = com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper.getSlopeMinSpeed(mContext);
        double accuracyMeters = (accuracyFilteredSensorData != null
                && accuracyFilteredSensorData.getValue() != null
                && Double.isFinite(accuracyFilteredSensorData.getValue()))
                ? accuracyFilteredSensorData.getValue() : 0.0;

        // Filter isolated single-sample vertical outliers & clamp corroborated jumps before updating history (REQ-FIL-092.3, REQ-FIL-092.4).
        double currentAltitude = altitudeFilteredSensorData.getValue();
        double maxVerticalStep = computeMaxVerticalStep(speed_mps, minSpeed);
        boolean rejectedSingleSampleSpike = !acceptHistoryAltitudeSample(currentAltitude, maxVerticalStep);

        boolean stationaryWarmupPending = Math.abs(speed_mps) < minSpeed
                && mAltitudeHistoryCount < STATIONARY_VAM_WARMUP_SAMPLES;
        int vertical_speed = stationaryWarmupPending
                ? 0
                : calculateVam(mAltitudeHistory, mAltitudeHistoryCount, mAltitudeHistoryHead, speed_mps, minSpeed, accuracyMeters);
        mVerticalSpeedSensor.newValue(vertical_speed);

        // calculate the slope using smoothed linear regression slope (m/s) if moving and past post-pause warm-up
        publishSlopeIfReady(speedFilteredSensorData, speed_mps, minSpeed);

        if (rejectedSingleSampleSpike) {
            return;
        }

        // similar procedure for the ascent and descent with slew-rate guard and stationary hysteresis (REQ-FIL-092.4)
        altitudeFilteredSensorData = BANALService.getFilteredSensorData(cAltitudeSuperFilter);
        if (altitudeFilteredSensorData == null
                || altitudeFilteredSensorData.getValue() == null
                || !Double.isFinite(altitudeFilteredSensorData.getValue())) {
            return;
        }

        updateAscentAndDescent(altitudeFilteredSensorData.getValue(), speed_mps, minSpeed, maxVerticalStep);
    }

    private static final class SlewStepResult {
        final double acceptedAltitude;
        @Nullable
        final Double nextPendingGlitch;
        final boolean accepted;

        SlewStepResult(double acceptedAltitude, @Nullable Double nextPendingGlitch, boolean accepted) {
            this.acceptedAltitude = acceptedAltitude;
            this.nextPendingGlitch = nextPendingGlitch;
            this.accepted = accepted;
        }
    }

    private static double computeMaxVerticalStep(double speedMps, double minSpeed) {
        double absSpeed = Math.abs(speedMps);
        if (absSpeed < minSpeed) {
            return MAX_VERTICAL_STEP_BASE_MPS;
        }
        return BarometricAltitudeFilter.computeSpeedCoupledSlewRateMps(
                MAX_MOVING_VERTICAL_STEP_BASE_MPS, absSpeed);
    }

    private static SlewStepResult evaluateSlewGuardedStep(
            double candidateAltitude,
            @Nullable Double lastAccepted,
            @Nullable Double pendingGlitch,
            double maxVerticalStep) {
        if (lastAccepted == null) {
            return new SlewStepResult(candidateAltitude, null, true);
        }
        double delta = candidateAltitude - lastAccepted;
        if (Math.abs(delta) <= maxVerticalStep) {
            return new SlewStepResult(candidateAltitude, null, true);
        }
        if (pendingGlitch != null && Math.abs(candidateAltitude - pendingGlitch) <= maxVerticalStep) {
            double clampedAltitude = lastAccepted + Math.copySign(maxVerticalStep, delta);
            return new SlewStepResult(clampedAltitude, null, true);
        }
        return new SlewStepResult(lastAccepted, candidateAltitude, false);
    }

    private void updateAscentAndDescent(
            double superAltitude,
            double speedMps,
            double minSpeed,
            double maxVerticalStep) {
        if (mLastAltitudeSuperFiltered == null || mLastSlewSuperAltitude == null) {
            mLastAltitudeSuperFiltered = superAltitude;
            mLastSlewSuperAltitude = superAltitude;
            mPendingSuperGlitchAltitude = null;
            return;
        }

        SlewStepResult step = evaluateSlewGuardedStep(
                superAltitude, mLastSlewSuperAltitude, mPendingSuperGlitchAltitude, maxVerticalStep);
        mPendingSuperGlitchAltitude = step.nextPendingGlitch;
        mLastSlewSuperAltitude = step.acceptedAltitude;
        if (!step.accepted) {
            return;
        }

        double deltaFromAnchor = step.acceptedAltitude - mLastAltitudeSuperFiltered;
        if (Math.abs(speedMps) < minSpeed
                && Math.abs(deltaFromAnchor) < STATIONARY_ASCENT_DESCENT_HYSTERESIS_METERS) {
            return;
        }

        mLastAltitudeSuperFiltered = step.acceptedAltitude;
        if (deltaFromAnchor > 0.0) {
            mAscentSensor.increment(deltaFromAnchor);
        } else if (deltaFromAnchor < 0.0) {
            mDescentSensor.increment(-deltaFromAnchor);
        }
    }

    /**
     * Rejects uncorroborated single-sample vertical excursions and slew-clamps corroborated
     * consecutive steps exceeding the physical vertical slew limit ({@code REQ-FIL-092.3}, {@code REQ-FIL-092.4}).
     *
     * @return {@code true} if {@code candidateAltitude} was accepted into the history buffer, {@code false} if rejected as a spike.
     */
    private boolean acceptHistoryAltitudeSample(double candidateAltitude, double maxVerticalStep) {
        Double baseline = (mAltitudeHistoryCount > 0) ? mLastHistoryAltitude : null;
        SlewStepResult step = evaluateSlewGuardedStep(
                candidateAltitude, baseline, mPendingGlitchAltitude, maxVerticalStep);
        mPendingGlitchAltitude = step.nextPendingGlitch;

        mAltitudeHistory[mAltitudeHistoryHead] = step.acceptedAltitude;
        mAltitudeHistoryHead = (mAltitudeHistoryHead + 1) % VAM_WINDOW_SIZE;
        if (mAltitudeHistoryCount < VAM_WINDOW_SIZE) {
            mAltitudeHistoryCount++;
        }
        mLastHistoryAltitude = step.acceptedAltitude;
        return step.accepted;
    }

    private void publishSlopeIfReady(
            @Nullable FilteredSensorData<Double> speedFilteredSensorData,
            double speedMps,
            double minSpeed) {
        if (speedFilteredSensorData == null || speedFilteredSensorData.getValue() == null) {
            return;
        }
        if (abs(speedMps) <= minSpeed) {
            if (DEBUG) Log.i(TAG, "calculateMetrics(): speed is too low");
            return;
        }
        if (mPostResumeGateActive) {
            mPostResumeMovingSampleCount++;
            if (mPostResumeMovingSampleCount < POST_PAUSE_MIN_MOVING_SAMPLES) {
                return;
            }
            mPostResumeGateActive = false;
        }
        double slopeMps = calculateLinearRegressionSlope(mAltitudeHistory, mAltitudeHistoryCount, mAltitudeHistoryHead);
        double slopePercentage = slopeMps / speedMps * 100.0;
        if (!Double.isFinite(slopePercentage)) {
            return;
        }
        double clampedSlope = Math.max(-MAX_PHYSICAL_SLOPE_PERCENT, Math.min(MAX_PHYSICAL_SLOPE_PERCENT, slopePercentage));
        if (DEBUG) Log.i(TAG, "calculateMetrics(): slopePercentage=" + clampedSlope);
        mSlopeSensor.newValue((int) Math.round(clampedSlope));
    }

    /**
     * Unwraps any {@link ProxySensor} decorators around {@link SensorType#ALTITUDE} to return the
     * active leaf sensor backing canonical altitude.
     */
    @Nullable
    protected MySensor<?> resolveActiveAltitudeSensor() {
        if (mMySensorManager == null) return null;
        MySensor<?> altSensor = mMySensorManager.getSensor(SensorType.ALTITUDE);
        while (altSensor instanceof ProxySensor<?>) {
            altSensor = ((ProxySensor<?>) altSensor).getBestSensor();
        }
        return altSensor;
    }

    /**
     * Checks whether the active source device backing {@link SensorType#ALTITUDE} has transitioned
     * (e.g. from GPS ellipsoid to DEM elevation or barometric pressure) or experienced a large
     * same-device step discontinuity (e.g. EKF initial DEM/GPS anchor snap) and re-seeds filters
     * to eliminate phantom historical decay and linear regression slope jumps
     * (REQ-FIL-012.5, REQ-FIL-024.3, ATT-5373, ATT-8707).
     */
    @SuppressWarnings("deprecation")
    protected synchronized void checkAltitudeSourceTransition() {
        MySensor<?> altSensor = resolveActiveAltitudeSensor();
        if (altSensor == null) return;

        MyDevice currentDevice = altSensor.getDevice();
        if (currentDevice == null) return;

        Object val = altSensor.getValue();
        Double rawAlt = (val instanceof Number) ? ((Number) val).doubleValue() : null;
        boolean hasValidRawAlt = rawAlt != null && Double.isFinite(rawAlt);

        if (mLastAltitudeSourceDevice != null && currentDevice != mLastAltitudeSourceDevice) {
            if (hasValidRawAlt) {
                if (DEBUG) Log.i(TAG, "Altitude source transitioned from "
                        + mLastAltitudeSourceDevice.getName() + " to "
                        + currentDevice.getName() + ", rawAlt=" + rawAlt);
                reseedAltitudeFilters(rawAlt);
                mLastAltitudeSourceDevice = currentDevice;
            }
        } else if (mLastAltitudeSourceDevice == null) {
            mLastAltitudeSourceDevice = currentDevice;
            if (hasValidRawAlt) {
                mLastAltitude = rawAlt;
            }
        } else if (hasValidRawAlt) {
            // Exclude ALTITUDE_FROM_PRESSURE from same-device step reseeding: its calibration jumps
            // are shifted coherently via ALTITUDE_CORRECTION_INTENT without double-shifting filters.
            if (currentDevice.getDeviceType() != DeviceType.ALTITUDE_FROM_PRESSURE
                    && mLastAltitude != null
                    && Math.abs(rawAlt - mLastAltitude) >= ALTITUDE_STEP_RESEED_THRESHOLD_METERS) {
                double stepDelta = rawAlt - mLastAltitude;
                if (DEBUG) Log.i(TAG, "Same-device altitude step detected on "
                        + currentDevice.getName() + ": " + mLastAltitude + " -> " + rawAlt
                        + "; reseeding filters");
                reseedAltitudeFilters(rawAlt);
                mPendingReseedStepDelta = stepDelta;
                mPendingReseedTicksRemaining = 2;
            } else {
                if (mPendingReseedTicksRemaining > 0) {
                    mPendingReseedTicksRemaining--;
                    if (mPendingReseedTicksRemaining == 0) {
                        mPendingReseedStepDelta = 0.0;
                    }
                }
                mLastAltitude = rawAlt;
            }
        }
    }

    /**
     * Re-seeds internal filters, baseline references, and history ring buffer with the new authoritative
     * raw altitude upon source device transition (REQ-FIL-012.5, ATT-5373).
     *
     * @param rawAlt the initial altitude sample emitted by the new active source device.
     */
    protected synchronized void reseedAltitudeFilters(double rawAlt) {
        BANALService.reseedFilter(cAltitudeFilter, rawAlt);
        BANALService.reseedFilter(cAltitudeSuperFilter, rawAlt);

        mLastAltitudeSuperFiltered = rawAlt;
        mLastSlewSuperAltitude = rawAlt;
        mPendingSuperGlitchAltitude = null;
        mLastAltitude = rawAlt;
        mLastHistoryAltitude = null;
        mPendingGlitchAltitude = null;

        for (int i = 0; i < VAM_WINDOW_SIZE; i++) {
            mAltitudeHistory[i] = rawAlt;
        }
        mAltitudeHistoryHead = 0;
        mAltitudeHistoryCount = 0;
    }

    @VisibleForTesting
    BroadcastReceiver getTrackingStateChangedReceiver() {
        return mTrackingStateChangedReceiver;
    }

    @VisibleForTesting
    boolean isPostResumeGateActive() {
        return mPostResumeGateActive;
    }

    @VisibleForTesting
    int getPostResumeMovingSampleCount() {
        return mPostResumeMovingSampleCount;
    }

    @VisibleForTesting
    BroadcastReceiver getAltitudeCorrectionReceiver() {
        return mAltitudeCorrectionReceiver;
    }

    @VisibleForTesting
    MySensor<Integer> getVerticalSpeedSensor() {
        return mVerticalSpeedSensor;
    }

    @VisibleForTesting
    MySensor<Integer> getSlopeSensor() {
        return mSlopeSensor;
    }

    @VisibleForTesting
    MyDoubleAccumulatorSensor getAscentSensor() {
        return mAscentSensor;
    }

    @VisibleForTesting
    MyDoubleAccumulatorSensor getDescentSensor() {
        return mDescentSensor;
    }

    @VisibleForTesting
    MyDevice getLastAltitudeSourceDevice() {
        return mLastAltitudeSourceDevice;
    }

    @VisibleForTesting
    void setLastAltitudeSourceDevice(MyDevice device) {
        mLastAltitudeSourceDevice = device;
    }

    @VisibleForTesting
    Double getLastAltitudeSuperFiltered() {
        return mLastAltitudeSuperFiltered;
    }

    @VisibleForTesting
    void setLastAltitudeSuperFiltered(Double alt) {
        mLastAltitudeSuperFiltered = alt;
        mLastSlewSuperAltitude = alt;
    }

    @VisibleForTesting
    Double getLastAltitude() {
        return mLastAltitude;
    }

    @VisibleForTesting
    void setLastAltitude(Double alt) {
        mLastAltitude = alt;
    }

    @VisibleForTesting
    int getAltitudeHistoryCount() {
        return mAltitudeHistoryCount;
    }

    @VisibleForTesting
    int getAltitudeHistoryHead() {
        return mAltitudeHistoryHead;
    }

    @VisibleForTesting
    double getAltitudeHistoryAt(int index) {
        return mAltitudeHistory[index];
    }
}
