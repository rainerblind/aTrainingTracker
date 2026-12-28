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

package com.atrainingtracker.trainingtracker.tracker;

import android.app.Application;
import android.app.Notification;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import java.util.concurrent.CompletableFuture;
import com.atrainingtracker.util.EnumUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation;
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository;
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository;
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository;
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrRepository;
import com.atrainingtracker.trainingtracker.database.MilestoneAutoNamingManager;
import com.atrainingtracker.trainingtracker.database.WorkoutSource;

import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.BANALService.BANALServiceComm;
import com.atrainingtracker.banalservice.devices.AttFusedDevice;
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot;
import com.atrainingtracker.banalservice.sensor.LapTelemetryExtractor;
import com.atrainingtracker.banalservice.sensor.LapTelemetrySnapshot;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorData;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.sensor.SensorValueType;
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager;
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository;
import com.atrainingtracker.trainingtracker.exporter.ExportManager;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.database.ExtremaType;
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries;
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository;
import com.atrainingtracker.banalservice.devices.RrBeatEvent;
import com.atrainingtracker.banalservice.devices.RrBeatListener;
import com.atrainingtracker.trainingtracker.database.hrv.WorkoutRrInterval;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import com.atrainingtracker.database.SqliteSchemaUtils;
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils;
import com.atrainingtracker.banalservice.devices.radar.RadarLightController;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10OfflineController;
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarVeritySenseOfflineController;
import com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController;
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector;
import com.atrainingtracker.trainingtracker.audio.radar.RadarAlertManager;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseBroadcastCoordinator;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseState;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseTransition;
import com.atrainingtracker.trainingtracker.tracker.autopause.NonCausalAutoPauseController;
import com.atrainingtracker.trainingtracker.repositories.NonCausalAutoPauseSampleStore;
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper;
import com.atrainingtracker.trainingtracker.settings.TuningConfig;
import com.google.android.gms.maps.model.LatLng;
import com.google.maps.android.PolyUtil;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary;
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor;
import com.atrainingtracker.trainingtracker.tracker.model.AltitudeStatsSnapshot;
import com.atrainingtracker.trainingtracker.tracker.model.ExtremaUpdate;
import com.atrainingtracker.trainingtracker.tracker.model.ResumedWorkoutState;
import com.atrainingtracker.trainingtracker.tracker.model.TrackerBroadcastContracts;
import java.util.Locale;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The core background service responsible for live workout tracking and session persistence.
 *
 * This service manages the "1Hz Technical Sampling Loop" which ensures a deterministic
 * time-base for all recorded data. Its primary responsibilities include:
 * 1. **Data Acquisition**: Coordinating with BANALService to pull real-time sensor telemetry.
 * 2. **Session Persistence**: Maintaining the WorkoutSummaries and WorkoutSamples databases.
 * 3. **Lifecycle Management**: Handling Start/Stop/Pause states and implementing WakeLock
 *    protection to prevent data gaps during screen-off periods.
 * 4. **Post-Processing**: Calculating session averages and extrema (peaks) upon completion.
 *
 * Architectural Role: Primary business logic layer for real-time data recording.
 * Threading: Uses a dedicated ScheduledExecutorService for the high-precision sampling loop.
 */
public class TrackerService extends Service {
    public static final String WORKOUT_NAME = TrackerBroadcastContracts.WORKOUT_NAME;
    public static final String TRACKING_STARTED_INTENT = TrackerBroadcastContracts.TRACKING_STARTED_INTENT;
    public static final String TRACKING_FINISHED_INTENT = TrackerBroadcastContracts.TRACKING_FINISHED_INTENT;
    public static final String TRACKING_ABORTED_INTENT = TrackerBroadcastContracts.TRACKING_ABORTED_INTENT;
    public static final String WORKOUT_ID               = TrackerBroadcastContracts.WORKOUT_ID;
    public static final String WORKOUT_UPDATED_INTENT   = TrackerBroadcastContracts.WORKOUT_UPDATED_INTENT;

    // Same sensor types from the old thread. Used for Averages.
    @VisibleForTesting
    static final HashSet<SensorType> IMPORTANT_SENSOR_TYPES = new HashSet<>(SensorType.CORE_METRICS);
    static {
        java.util.Collections.addAll(
                IMPORTANT_SENSOR_TYPES,
                SensorType.W_PRIME_BAL, SensorType.PEDAL_POWER_BALANCE,
                SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME,
                SensorType.GROUND_CONTACT_BALANCE, SensorType.STEP_LENGTH, SensorType.VERTICAL_RATIO);
    }

    // Sensors to track for Min/Max and used for average if in IMPORTANT_SENSOR_TYPES
    private static final HashSet<SensorType> SENSORS_TO_TRACK = new HashSet<>(IMPORTANT_SENSOR_TYPES);
    static {
        SENSORS_TO_TRACK.add(SensorType.LATITUDE);
        SENSORS_TO_TRACK.add(SensorType.LONGITUDE);
        SENSORS_TO_TRACK.add(SensorType.LINE_DISTANCE_m);
        SENSORS_TO_TRACK.add(SensorType.W_PRIME_BAL);
        SENSORS_TO_TRACK.add(SensorType.RADAR_VEHICLE_COUNT);
        SENSORS_TO_TRACK.add(SensorType.RADAR_APPROACH_SPEED_mps);
        SENSORS_TO_TRACK.add(SensorType.RADAR_PASSING_DISTANCE_m);
        SENSORS_TO_TRACK.add(SensorType.RADAR_LARGE_VEHICLE_COUNT);
    }
    
    public static final String ACTION_STOP = "com.atrainingtracker.trainingtracker.tracker.TrackerService.ACTION_STOP";
    public static final String START_TYPE = "START_TYPE";
    public static final String EXTRA_INDOOR = "com.atrainingtracker.trainingtracker.tracker.EXTRA_INDOOR";
    private static final String TAG = "TrackerService";
    private static final boolean DEBUG = TrainingApplication.getDebug(false);
    protected final IntentFilter mAltitudeCorrectionFilter = new IntentFilter(AttFusedDevice.ALTITUDE_CORRECTION_INTENT);
    protected final IntentFilter mSearchingFinishedFilter = new IntentFilter(BANALService.SEARCHING_FINISHED_FOR_ALL_INTENT);
    protected final IntentFilter mLapSummaryFilter = new IntentFilter(BANALService.LAP_SUMMARY);
    private final ScheduledExecutorService mScheduler = Executors.newScheduledThreadPool(1);
    private final java.util.concurrent.ExecutorService mDbExecutor = Executors.newSingleThreadExecutor();
    private volatile CompletableFuture<Void> mFinalizationFuture = CompletableFuture.completedFuture(null);
    private volatile boolean mIsStopping = false;
    private volatile boolean mIsForegroundPromoted = false;
    private volatile boolean mBanalBound = false;
    private final AtomicInteger mSessionGeneration = new AtomicInteger(0);
    private final AtomicInteger mLifecycleGeneration = new AtomicInteger(0);
    private final ThreadLocal<Integer> mFinalizationSessionGeneration = new ThreadLocal<>();
    private final ThreadLocal<TrackerSessionContext> mFinalizationSessionContext = new ThreadLocal<>();
    private volatile TrackerSessionContext mSessionContext = TrackerSessionContext.create(0);
    private volatile boolean mReceiversRegistered = false;
    // we assume that we start while the BANAL Service is searching
    protected volatile boolean mSearching = true;
    protected volatile boolean mCreateNewLapWhenConnectedToBanalService = false;
    protected volatile boolean mResumeFromPausedWhenConnectedToBanalService = false;
    protected volatile boolean mResumeTrackingWhenConnectedToBanalService = false;
    @Nullable
    volatile BANALServiceComm mBanalService;
    private final AtomicInteger mSamplingErrorCount = new AtomicInteger(0);
    private volatile long mCachedSportTypeId = -1;
    private volatile String mCachedSportTypeUiName = null;
    public static final int SAMPLE_INSERT_FAILURE_INITIAL_BURST = 3;
    public static final int SAMPLE_INSERT_FAILURE_LOG_INTERVAL = 60;
    private final AtomicInteger mSampleInsertFailureCount = new AtomicInteger(0);
    private android.os.PowerManager.WakeLock wakeLock;
    private TrainingApplication mTrainingApplication;
    WorkoutRepository mWorkoutRepository;
    SportTypesRepository mSportTypesRepository;
    DeviceDataRepository mDeviceDataRepository;
    KnownLocationsRepository mKnownLocationsRepository;
    WorkoutRrRepository mWorkoutRrRepository;
    private final LiveWorkoutBroadcastTracker mBroadcastTracker = new LiveWorkoutBroadcastTracker(workoutId -> {
        try {
            LocalBroadcastManager.getInstance(TrackerService.this)
                    .sendBroadcast(new Intent(WORKOUT_UPDATED_INTENT).putExtra(WORKOUT_ID, workoutId));
        } catch (Throwable t) {
            Log.w(TAG, "Failed to broadcast WORKOUT_UPDATED_INTENT", t);
        }
    });
    @Nullable
    private volatile DebugHeapWatchdog mDebugHeapWatchdog;
    private final WorkoutPauseRecorder mPauseRecorder = new WorkoutPauseRecorder();

    @NonNull
    @VisibleForTesting
    DebugHeapWatchdog getDebugHeapWatchdog() {
        DebugHeapWatchdog existing = mDebugHeapWatchdog;
        if (existing == null) {
            existing = new DebugHeapWatchdog(getSafeContext());
            mDebugHeapWatchdog = existing;
        }
        return existing;
    }

    private Context getSafeContext() {
        try {
            Context ctx = getApplicationContext();
            if (ctx != null) {
                return ctx;
            }
        } catch (Throwable ignored) {
        }
        return this;
    }

    private WorkoutRepository getWorkoutRepository() {
        if (mWorkoutRepository == null) {
            mWorkoutRepository = WorkoutRepository.Companion.getInstance(getSafeContext());
        }
        return mWorkoutRepository;
    }

    private SportTypesRepository getSportTypesRepository() {
        if (mSportTypesRepository == null) {
            mSportTypesRepository = SportTypesRepository.Companion.getInstance(getSafeContext());
        }
        return mSportTypesRepository;
    }

    private DeviceDataRepository getDeviceDataRepository() {
        if (mDeviceDataRepository == null) {
            mDeviceDataRepository = DeviceDataRepository.Companion.getInstance(getSafeContext());
        }
        return mDeviceDataRepository;
    }

    private KnownLocationsRepository getKnownLocationsRepository() {
        if (mKnownLocationsRepository == null) {
            mKnownLocationsRepository = KnownLocationsRepository.Companion.getInstance(getSafeContext());
        }
        return mKnownLocationsRepository;
    }

    private WorkoutRrRepository getWorkoutRrRepository() {
        if (mWorkoutRrRepository == null) {
            mWorkoutRrRepository = WorkoutRrRepository.Companion.getInstance(getSafeContext());
        }
        return mWorkoutRrRepository;
    }
    private final SampleClockSynchronizer mSampleClockSynchronizer = new SampleClockSynchronizer(
            () -> mScheduler, () -> mIsStopping, this::runSamplingTick);
    private static final int RR_FLUSH_BATCH_THRESHOLD = 100;
    @VisibleForTesting volatile AtomicLong mLastRrFlushTimeMs = mSessionContext.getLastRrFlushTimeMs();
    private final java.util.concurrent.ExecutorService mRrFlushExecutor = Executors.newSingleThreadExecutor();
    @VisibleForTesting volatile ConcurrentLinkedQueue<WorkoutRrInterval> mLiveRrQueue = mSessionContext.getLiveRrQueue();

    private void installSessionContext(@NonNull TrackerSessionContext ctx) {
        mSessionContext = ctx;
        mMultisportLapCoordinator = ctx.getMultisportLapCoordinator();
        mLiveRrQueue = ctx.getLiveRrQueue();
        mLastRrFlushTimeMs = ctx.getLastRrFlushTimeMs();
        mDiagnosticCollector = ctx.getDiagnosticCollector();
        mActiveSessionDeviceIds = ctx.getActiveSessionDeviceIds();
    }

    private final RrBeatListener mRrBeatListener = new RrBeatListener() {
        @Override
        public void onRrBeat(@NonNull RrBeatEvent event) {
            if (mIsStopping || event.isOpticalPpi()) return;
            AutoPauseState state = mAutoPauseManager.getCurrentState();
            final TrackerSessionContext ctx = mSessionContext;
            final long workoutId = mWorkoutID;
            if (state != null && !state.isPaused() && workoutId > 0) {
                int idx = ctx.getRrBeatIndexCounter().getAndIncrement();
                long monotonicTimestampMs = ctx.getLastRrBeatTimestampMs().accumulateAndGet(
                        event.getBeatTimestampMs(), Math::max);
                ctx.getLiveRrQueue().add(new WorkoutRrInterval(
                        null, workoutId, idx, monotonicTimestampMs,
                        (float) event.getRrMs(), event.getArtifactFlag(), event.getGapBeats()));
                if (ctx.getLiveRrQueue().size() >= RR_FLUSH_BATCH_THRESHOLD) {
                    flushLiveRrQueueAsync(ctx, workoutId);
                }
            }
        }
    };

    private void maybeFlushLiveRrQueue() {
        AutoPauseState state = mAutoPauseManager.getCurrentState();
        final TrackerSessionContext ctx = mSessionContext;
        final long workoutId = mWorkoutID;
        if (mIsStopping || ctx.getLiveRrQueue().isEmpty() || workoutId <= 0 || state == null || state.isPaused()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (ctx.getLiveRrQueue().size() >= RR_FLUSH_BATCH_THRESHOLD
                || (now - ctx.getLastRrFlushTimeMs().get()) >= 30000L) {
            flushLiveRrQueueAsync(ctx, workoutId);
        }
    }

    private void submitOrInsertRrBatch(@NonNull TrackerSessionContext ctx, List<WorkoutRrInterval> batch, long workoutId, String mode) {
        if (!mRrFlushExecutor.isShutdown()) {
            try {
                ctx.setPendingRrFlushFuture(mRrFlushExecutor.submit(() -> {
                    try { getWorkoutRrRepository().insertIntervalsBlocking(batch); }
                    catch (Throwable t) { Log.e(TAG, "Error " + mode + " flushing live RR intervals for workout " + workoutId, t); }
                }));
                return;
            } catch (java.util.concurrent.RejectedExecutionException e) {
                Log.w(TAG, "mRrFlushExecutor shut down concurrently; flushing live RR inline for workout " + workoutId);
            }
        }
        try { getWorkoutRrRepository().insertIntervalsBlocking(batch); }
        catch (Throwable t) { Log.e(TAG, "Error inline flushing live RR intervals for workout " + workoutId, t); }
    }

    @VisibleForTesting void flushLiveRrQueueAsync() { flushLiveRrQueueAsync(mSessionContext, mWorkoutID); }

    private void flushLiveRrQueueAsync(@NonNull TrackerSessionContext ctx, long workoutId) {
        if (ctx.getLiveRrQueue().isEmpty() || workoutId <= 0) return;
        ctx.getLastRrFlushTimeMs().set(System.currentTimeMillis());
        synchronized (ctx.getRrFlushLock()) {
            final List<WorkoutRrInterval> batch = new ArrayList<>();
            WorkoutRrInterval item;
            while ((item = ctx.getLiveRrQueue().poll()) != null) batch.add(item);
            if (!batch.isEmpty()) submitOrInsertRrBatch(ctx, batch, workoutId, "asynchronously");
        }
    }

    @VisibleForTesting void flushLiveRrQueueSync(long workoutId) { flushLiveRrQueueSync(workoutId, mSessionContext); }

    private void flushLiveRrQueueSync(long workoutId, @NonNull TrackerSessionContext ctx) {
        Future<?> pending;
        synchronized (ctx.getRrFlushLock()) {
            final List<WorkoutRrInterval> batch = new ArrayList<>();
            WorkoutRrInterval item;
            while ((item = ctx.getLiveRrQueue().poll()) != null) batch.add(item);
            if (!batch.isEmpty()) submitOrInsertRrBatch(ctx, batch, workoutId, "synchronously");
            pending = ctx.getPendingRrFlushFuture();
        }
        if (pending != null) {
            try { pending.get(10, java.util.concurrent.TimeUnit.SECONDS); }
            catch (Throwable t) { Log.e(TAG, "Error waiting for pending RR flush for workout " + workoutId, t); }
        }
    }

    @VisibleForTesting ConcurrentLinkedQueue<WorkoutRrInterval> getLiveRrQueueForTesting() { return mSessionContext.getLiveRrQueue(); }
    @VisibleForTesting Future<?> getPendingRrFlushFutureForTesting() { return mSessionContext.getPendingRrFlushFuture(); }

    /**
     * Returns the cumulative count of sample row insertion failures during the current service
     * lifecycle ({@code REQ-TRK-029.3}).
     */
    @VisibleForTesting
    public int getSampleInsertFailureCount() {
        return mSampleInsertFailureCount.get();
    }

    /**
     * Returns the {@link CompletableFuture} that completes once the terminal {@code onDestroy()}
     * or {@code ACTION_STOP} workout finalization task on {@code mDbExecutor} has finished
     * ({@code REQ-TRK-033.2}, {@code REQ-TRK-034.3}).
     */
    @VisibleForTesting
    @NonNull
    public CompletableFuture<Void> getFinalizationFuture() {
        return mFinalizationFuture;
    }

    /**
     * Returns whether the 1 Hz {@code mScheduler} thread pool has been shut down ({@code REQ-TRK-033.1}).
     */
    @VisibleForTesting
    public boolean isSchedulerShutdownForTesting() {
        return mScheduler.isShutdown();
    }

    /**
     * Returns whether the single-threaded {@code mDbExecutor} has been shut down ({@code REQ-TRK-033.2}).
     */
    @VisibleForTesting
    public boolean isDbExecutorShutdownForTesting() {
        return mDbExecutor.isShutdown();
    }

    /**
     * Returns whether the service is currently executing graceful stop finalization ({@code REQ-TRK-034.2}).
     */
    @VisibleForTesting
    public boolean isStoppingForTesting() {
        return mIsStopping;
    }

    /**
     * Returns the monotonic session generation counter ({@code REQ-TRK-076.3}).
     */
    @VisibleForTesting
    public int getSessionGenerationForTesting() {
        return mSessionGeneration.get();
    }

    @VisibleForTesting
    public int getLifecycleGenerationForTesting() {
        return mLifecycleGeneration.get();
    }

    @VisibleForTesting
    @NonNull
    TrackerSessionContext getSessionContextForTesting() {
        return mSessionContext;
    }

    /**
     * Returns whether the background RR flush executor has been shut down ({@code REQ-TRK-076.1}).
     */
    @VisibleForTesting
    public boolean isRrFlushExecutorShutdownForTesting() {
        return mRrFlushExecutor.isShutdown();
    }

    /**
     * Stops the active 1 Hz sampling listener ({@code REQ-TRK-026.3}, {@code REQ-TRK-033.1}).
     */
    @VisibleForTesting
    void cancelTrackerHandle() {
        mSampleClockSynchronizer.stopSampling(mBanalService);
    }

    /**
     * Returns whether an instance of {@link TrackerService} is currently active ({@code REQ-TRK-034.1}).
     */
    public static boolean isRunning() {
        return sInstance != null;
    }

    /** Records an in-flight {@code startForegroundService()} handshake ({@code REQ-TRK-095.1}). */
    public static void markForegroundStartRequested() {
        sPendingStopBeforeStart.set(false);
        sFgsStartPending.set(true);
    }

    /** Defers rapid pre-start stop until {@code startForeground()} completes ({@code REQ-TRK-095.1}). */
    public static boolean requestStopIfForegroundStartPending() {
        if (!sFgsStartPending.get()) return false;
        sPendingStopBeforeStart.set(true);
        return true;
    }

    @VisibleForTesting
    public static void resetFgsStartStateForTesting() {
        sFgsStartPending.set(false);
        sPendingStopBeforeStart.set(false);
    }

    @Nullable
    public static TrackerService getInstance() {
        return sInstance;
    }

    @VisibleForTesting
    public static void setInstanceForTesting(@Nullable TrackerService instance) {
        sInstance = instance;
    }

    @VisibleForTesting
    public void setBanalBoundForTesting(boolean bound) {
        mBanalBound = bound;
    }

    /**
     * Immutable snapshot capturing all {@link BANALService} state and sensor telemetry required
     * for asynchronous workout database finalization on {@code mDbExecutor} ({@code REQ-TRK-035.1}).
     *
     * <p>Captured synchronously on the Android main thread at workout stop time, ensuring
     * deterministic persistence of the final lap, sensor accumulations, active device IDs,
     * and sport type classification even if {@code BANALService} is unbound or destroyed concurrently.
     */
    public static class BanalFinalizationSnapshot {
        public final int lapNr;
        public final int lapTime_s;
        public final double lapDistance_m;
        @NonNull public final Set<Long> activeRemoteDeviceIds;
        @NonNull public final Set<SensorType> accumulatedSensorTypes;
        @Nullable public final String accumulatedGCDataString;
        @NonNull public final BSportType bSportType;
        @NonNull public final BSportType authoritativeBSportType;
        @Nullable public final BSportType userSelectedSportType;
        public final long sportTypeId;
        public final long explicitUserSelectedSportTypeId;
        public final double avgSpeed;
        public final boolean avgSpeedCalculable;
        public final double totalDistance_m;
        public final int timeActive_s;
        @Nullable public final MovingSpeedSummary movingSpeedSummary;

        public BanalFinalizationSnapshot(int lapNr, int lapTime_s, double lapDistance_m,
                @Nullable Set<Long> activeRemoteDeviceIds, @Nullable Set<SensorType> accumulatedSensorTypes,
                @Nullable String accumulatedGCDataString, @Nullable BSportType bSportType,
                @Nullable BSportType userSelectedSportType, long sportTypeId) {
            this(lapNr, lapTime_s, lapDistance_m, activeRemoteDeviceIds, accumulatedSensorTypes,
                    accumulatedGCDataString, bSportType, userSelectedSportType, sportTypeId,
                    0.0, false, 0.0, 0, null);
        }

        public BanalFinalizationSnapshot(int lapNr, int lapTime_s, double lapDistance_m,
                @Nullable Set<Long> activeRemoteDeviceIds, @Nullable Set<SensorType> accumulatedSensorTypes,
                @Nullable String accumulatedGCDataString, @Nullable BSportType bSportType,
                @Nullable BSportType userSelectedSportType, long sportTypeId,
                double avgSpeed, boolean avgSpeedCalculable, double totalDistance_m, int timeActive_s) {
            this(lapNr, lapTime_s, lapDistance_m, activeRemoteDeviceIds, accumulatedSensorTypes,
                    accumulatedGCDataString, bSportType, userSelectedSportType, sportTypeId,
                    avgSpeed, avgSpeedCalculable, totalDistance_m, timeActive_s, null);
        }

        public BanalFinalizationSnapshot(int lapNr, int lapTime_s, double lapDistance_m,
                @Nullable Set<Long> activeRemoteDeviceIds, @Nullable Set<SensorType> accumulatedSensorTypes,
                @Nullable String accumulatedGCDataString, @Nullable BSportType bSportType,
                @Nullable BSportType userSelectedSportType, long sportTypeId,
                double avgSpeed, boolean avgSpeedCalculable, double totalDistance_m, int timeActive_s,
                @Nullable MovingSpeedSummary movingSpeedSummary) {
            this(lapNr, lapTime_s, lapDistance_m, activeRemoteDeviceIds, accumulatedSensorTypes,
                    accumulatedGCDataString, bSportType, userSelectedSportType, sportTypeId,
                    avgSpeed, avgSpeedCalculable, totalDistance_m, timeActive_s, movingSpeedSummary, bSportType);
        }

        public BanalFinalizationSnapshot(int lapNr, int lapTime_s, double lapDistance_m,
                @Nullable Set<Long> activeRemoteDeviceIds, @Nullable Set<SensorType> accumulatedSensorTypes,
                @Nullable String accumulatedGCDataString, @Nullable BSportType bSportType,
                @Nullable BSportType userSelectedSportType, long sportTypeId,
                double avgSpeed, boolean avgSpeedCalculable, double totalDistance_m, int timeActive_s,
                @Nullable MovingSpeedSummary movingSpeedSummary,
                @Nullable BSportType authoritativeBSportType) {
            this(lapNr, lapTime_s, lapDistance_m, activeRemoteDeviceIds, accumulatedSensorTypes,
                    accumulatedGCDataString, bSportType, userSelectedSportType, sportTypeId,
                    avgSpeed, avgSpeedCalculable, totalDistance_m, timeActive_s, movingSpeedSummary,
                    authoritativeBSportType, -1L);
        }

        public BanalFinalizationSnapshot(int lapNr, int lapTime_s, double lapDistance_m,
                @Nullable Set<Long> activeRemoteDeviceIds, @Nullable Set<SensorType> accumulatedSensorTypes,
                @Nullable String accumulatedGCDataString, @Nullable BSportType bSportType,
                @Nullable BSportType userSelectedSportType, long sportTypeId,
                double avgSpeed, boolean avgSpeedCalculable, double totalDistance_m, int timeActive_s,
                @Nullable MovingSpeedSummary movingSpeedSummary,
                @Nullable BSportType authoritativeBSportType, long explicitUserSelectedSportTypeId) {
            this.lapNr = lapNr;
            this.lapTime_s = lapTime_s;
            this.lapDistance_m = lapDistance_m;
            this.activeRemoteDeviceIds = activeRemoteDeviceIds != null
                    ? Collections.unmodifiableSet(new HashSet<>(activeRemoteDeviceIds))
                    : Collections.emptySet();
            this.accumulatedSensorTypes = accumulatedSensorTypes != null
                    ? Collections.unmodifiableSet(new HashSet<>(accumulatedSensorTypes))
                    : Collections.emptySet();
            this.accumulatedGCDataString = accumulatedGCDataString;
            this.bSportType = bSportType != null ? bSportType : BSportType.UNKNOWN;
            this.authoritativeBSportType = authoritativeBSportType != null ? authoritativeBSportType : BSportType.UNKNOWN;
            this.userSelectedSportType = userSelectedSportType;
            this.sportTypeId = sportTypeId;
            this.explicitUserSelectedSportTypeId = explicitUserSelectedSportTypeId;
            this.avgSpeed = avgSpeed;
            this.avgSpeedCalculable = avgSpeedCalculable;
            this.totalDistance_m = totalDistance_m;
            this.timeActive_s = timeActive_s;
            this.movingSpeedSummary = movingSpeedSummary;
        }

        @NonNull
        public static BanalFinalizationSnapshot capture(
                @Nullable BANALServiceComm banalService,
                @NonNull Context context,
                double avgSpeed,
                boolean avgSpeedCalculable) {
            return capture(banalService, context, avgSpeed, avgSpeedCalculable, 0.0, 0);
        }

        @NonNull
        public static BanalFinalizationSnapshot capture(
                @Nullable BANALServiceComm banalService,
                @NonNull Context context,
                double avgSpeed,
                boolean avgSpeedCalculable,
                double totalDistance_m,
                int timeActive_s) {
            if (banalService == null) {
                return new BanalFinalizationSnapshot(
                        0, 0, 0.0,
                        Collections.emptySet(),
                        Collections.emptySet(),
                        null,
                        BSportType.UNKNOWN,
                        null,
                        BANALService.getDefaultSportTypeId(),
                        avgSpeed,
                        avgSpeedCalculable,
                        totalDistance_m,
                        timeActive_s);
            }

            LapTelemetrySnapshot lap = LapTelemetryExtractor.extract(
                    banalService.getBestSensorData(SensorType.LAP_NR),
                    banalService.getBestSensorData(SensorType.TIME_LAP),
                    banalService.getBestSensorData(SensorType.DISTANCE_m_LAP),
                    false);
            int lapNr = lap.lapNr;
            int lapTime_s = lap.lapTimeSeconds;
            double lapDistance_m = lap.lapDistanceMeters;

            Set<Long> deviceIds = Collections.emptySet();
            try {
                List<Long> ids = banalService.getDatabaseIdsOfActiveRemoteDevices();
                if (ids != null) {
                    deviceIds = new HashSet<>(ids);
                }
            } catch (Throwable ignored) {
            }

            Set<SensorType> accumulatedSensors = Collections.emptySet();
            try {
                Set<SensorType> sensors = banalService.getAccumulatedSensorTypeSet();
                if (sensors != null) {
                    accumulatedSensors = new HashSet<>(sensors);
                }
            } catch (Throwable ignored) {
            }

            String gcData = null;
            try {
                gcData = banalService.getAccumulatedGCDataString();
            } catch (Throwable ignored) {
            }

            BSportType bSport = BSportType.UNKNOWN;
            try {
                BSportType sport = banalService.getBSportType();
                if (sport != null) {
                    bSport = sport;
                }
            } catch (Throwable ignored) {
            }

            BSportType authoritativeBSport = BSportType.UNKNOWN;
            try {
                BSportType auth = banalService.getAuthoritativeBSportType();
                if (auth != null) {
                    authoritativeBSport = auth;
                }
            } catch (Throwable ignored) {
            }

            BSportType userSelectedSport = null;
            try {
                userSelectedSport = banalService.getUserSelectedBSportType();
            } catch (Throwable ignored) {
            }
            long explicitUserSportId = -1L;
            try {
                explicitUserSportId = banalService.getExplicitUserSelectedSportTypeId();
            } catch (Throwable ignored) {
            }
            MovingSpeedSummary movingSummary = null;
            try {
                movingSummary = banalService.getMovingSpeedSummary();
            } catch (Throwable ignored) {
            }

            long sportTypeId = EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                    context, banalService, deviceIds, bSport, userSelectedSport, avgSpeed, avgSpeedCalculable, movingSummary);

            return new BanalFinalizationSnapshot(
                    lapNr, lapTime_s, lapDistance_m, deviceIds, accumulatedSensors, gcData,
                    bSport, userSelectedSport, sportTypeId, avgSpeed, avgSpeedCalculable,
                    totalDistance_m, timeActive_s, movingSummary, authoritativeBSport, explicitUserSportId);
        }
    }

    private final AutoPauseManager mAutoPauseManager = new AutoPauseManager();
    private final AutoPauseBroadcastCoordinator mAutoPauseCoordinator = new AutoPauseBroadcastCoordinator();
    private final NonCausalAutoPauseController mNonCausalAutoPauseController = new NonCausalAutoPauseController();
    private volatile NonCausalAutoPauseSampleStore mNonCausalAutoPauseSampleStore;

    private NonCausalAutoPauseSampleStore getNonCausalAutoPauseSampleStore() {
        NonCausalAutoPauseSampleStore store = mNonCausalAutoPauseSampleStore;
        if (store == null) {
            store = new NonCausalAutoPauseSampleStore(getSafeContext());
            mNonCausalAutoPauseSampleStore = store;
        }
        return store;
    }

    @VisibleForTesting
    NonCausalAutoPauseController getNonCausalAutoPauseControllerForTesting() { return mNonCausalAutoPauseController; }

    public AutoPauseManager getAutoPauseManager() {
        return mAutoPauseManager;
    }

    private RadarAlertManager mRadarAlertManager;
    private VehicleDrivingAlertManager mVehicleDrivingAlertManager;

    @VisibleForTesting
    @Nullable
    public RadarAlertManager getRadarAlertManager() {
        return mRadarAlertManager;
    }

    private static volatile TrackerService sInstance = null;
    private static final AtomicBoolean sFgsStartPending = new AtomicBoolean(false);
    private static final AtomicBoolean sPendingStopBeforeStart = new AtomicBoolean(false);

    public static void notifyManualResume() {
        TrackerService service = sInstance;
        if (service != null) {
            service.mAutoPauseCoordinator.invalidatePendingPause();
            service.mAutoPauseManager.onManualResume(TrainingApplication.isManualPauseLocked());
            service.mNonCausalAutoPauseController.onManualResume();
        }
    }

    public AutoPauseConfig getAutoPauseConfig() {
        return SettingsDataStoreJavaHelper.getAutoPauseConfig(this);
    }

    private int mExtremaDbUpdateCounter = 0;
    private static final int EXTREMA_DB_UPDATE_INTERVAL = 10; // Update Avg in DB every 10 seconds
    // int            mCalories        = 0;
    // double         mSpeedAverage_mps = 0.0;


    // int    mPrevLapTimeTotal_s      = 0;
    // double mPrevLapDistanceTotal_m  = 0.0;


    public static final int TRACKING_INTERRUPTED_NOTIFICATION_ID = 2;
    private volatile boolean mTrackingInterrupted = false;
    private volatile long mWorkoutID;
    @VisibleForTesting volatile Set<Long> mActiveSessionDeviceIds = mSessionContext.getActiveSessionDeviceIds();
    private volatile LiveWorkoutSession mLiveSession;
    private volatile boolean mIsRehydrating = false;
    private volatile boolean mIsResumingState = false;
    private volatile CompletableFuture<Void> mTableInitializationFuture = CompletableFuture.completedFuture(null);
    @VisibleForTesting volatile WorkoutRecordingErrorCollector mDiagnosticCollector = mSessionContext.getDiagnosticCollector();
    private volatile StartType mStartType;
    private volatile Boolean mExplicitIndoorOverride = null;
    private volatile boolean mWorkoutStartLocationRecorded = false;

    public CompletableFuture<Void> getTableInitializationFuture() {
        return mTableInitializationFuture;
    }

    @VisibleForTesting
    public WorkoutRecordingErrorCollector getDiagnosticCollector() {
        return mSessionContext.getDiagnosticCollector();
    }
    volatile MultisportLapCoordinator mMultisportLapCoordinator = mSessionContext.getMultisportLapCoordinator();
    final BroadcastReceiver mLapSummaryReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, @NonNull Intent intent) {
            final TrackerSessionContext ctx = mSessionContext;
            final TrackerSessionContext prev = mFinalizationSessionContext.get();
            mFinalizationSessionContext.set(ctx);
            try {
                final LiveWorkoutSession lapSession = mLiveSession;
                if (intent.getIntExtra(BANALService.PREV_LAP_TIME_S, 0) > 0 || intent.getDoubleExtra(BANALService.PREV_LAP_DISTANCE_m, 0.0) > 0.0) {
                    mNonCausalAutoPauseController.onLapBoundaryCrossed(intent.getIntExtra(BANALService.PREV_LAP_NR, 0) + 1, mTimeActive_s, System.currentTimeMillis(), WorkoutPauseRecorder.captureTick(mBanalService, mDistanceTotal_m));
                }
                ctx.getMultisportLapCoordinator().onLapSummaryIntent(intent, mWorkoutID, System.currentTimeMillis(),
                        mTimeActive_s, mTimeTotal_s, mDistanceTotal_m, mIsStopping, getWorkoutRepository(),
                        (nr, t, d, s) -> {
                            saveLap(nr, t, d, s);
                            return kotlin.Unit.INSTANCE;
                        },
                        id -> {
                            mBroadcastTracker.onDiscreteEdge(id);
                            return kotlin.Unit.INSTANCE;
                        },
                        mTableInitializationFuture, mDbExecutor, mSampleClockSynchronizer, () -> mWorkoutID,
                        () -> lapSession != null ? lapSession.consumeLapRunningDynamics() : null);
            } finally {
                if (prev != null) {
                    mFinalizationSessionContext.set(prev);
                } else {
                    mFinalizationSessionContext.remove();
                }
            }
        }
    };
    final BroadcastReceiver mMultisportTransitionReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, @NonNull Intent intent) {
            final TrackerSessionContext ctx = mSessionContext;
            final LiveWorkoutSession transSession = mLiveSession;
            mNonCausalAutoPauseController.onLapBoundaryCrossed(NonCausalAutoPauseController.resolveLapNr(mBanalService, null), mTimeActive_s, System.currentTimeMillis(), WorkoutPauseRecorder.captureTick(mBanalService, mDistanceTotal_m));
            ctx.getMultisportLapCoordinator().onMultisportTransitionIntent(TrackerService.this, intent, mBanalService,
                    () -> mWorkoutID, () -> mBaseFileName, () -> mIsStopping, getWorkoutRepository(),
                    mTableInitializationFuture, mDbExecutor,
                    id -> {
                        mBroadcastTracker.onDiscreteEdge(id);
                        return kotlin.Unit.INSTANCE;
                    },
                    mSampleClockSynchronizer,
                    () -> {
                        if (transSession != null) {
                            transSession.resetLapRunningDynamics();
                        }
                        return kotlin.Unit.INSTANCE;
                    });
            syncRadarLightCyclingState(mBanalService);
        }
    };
    final BroadcastReceiver mColdStartSportEstablishedReceiver = new BroadcastReceiver() { public void onReceive(Context c, @NonNull Intent i) { onColdStartSportEstablished(); } };
    private volatile String mBaseFileName;

    // private String mSport;  
    // private String mGCDataString;
    // private String[] mSensorNames;
    private volatile String mSamplesTableName;
    private volatile long mSessionEpochStartTimeMs = -1L;
    private final BroadcastReceiver mAltitudeCorrectionReceiver = new BroadcastReceiver() {

        @Override
        public void onReceive(Context context, @NonNull Intent intent) {
            double altitudeCorrection = intent.getDoubleExtra(AttFusedDevice.ALTITUDE_CORRECTION_VALUE, 0.0);
            if (altitudeCorrection == 0.0) return;

            // REQ-CON-017: Reject runaway retroactive shifts exceeding 500m
            if (Math.abs(altitudeCorrection) > 500.0) {
                Log.w(TAG, "Rejecting non-physical altitude correction shift: " + altitudeCorrection + " m");
                return;
            }

            long prevCalTimeMs = intent.getLongExtra(AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA, -1L);
            long currentCalTimeMs = intent.getLongExtra(AttFusedDevice.CALIBRATION_TIME_MS_EXTRA, System.currentTimeMillis());
            final long sessionEpochStartTimeMs = mSessionEpochStartTimeMs;

            // REQ-FIL-018.2: Only update canonical LiveWorkoutSession & WorkoutSummaries when pressure is the active canonical ALTITUDE source
            boolean isBaroCanonical = isBarometricCanonicalAltitude();

            if (DEBUG)
                Log.i(TAG, "Triggering atomic altitude correction by " + altitudeCorrection
                        + " m (prevCal=" + prevCalTimeMs + ", currentCal=" + currentCalTimeMs
                        + ", epochStart=" + sessionEpochStartTimeMs + ", baroCanonical=" + isBaroCanonical + ")");

            // 1. Live Session Update
            final LiveWorkoutSession session = mLiveSession;
            if (isBaroCanonical && session != null) {
                session.applyRetroactiveAltitudeCorrection(altitudeCorrection, prevCalTimeMs, currentCalTimeMs);
            }

            // 2. Database Synchronization (offloaded to DB executor via FIFO non-blocking barrier)
            mSampleClockSynchronizer.enqueueAfterInit(mTableInitializationFuture, mDbExecutor, () -> {
                final long workoutId = mWorkoutID;
                final String samplesTable = (mSamplesTableName != null && !mSamplesTableName.trim().isEmpty())
                        ? mSamplesTableName
                        : resolveSamplesTableNameSafely(mBaseFileName);
                if (mTrackingInterrupted || workoutId <= 0 || samplesTable == null || samplesTable.isEmpty()) {
                    Log.w(TAG, "Skipping altitude correction: invalid workoutId (" + workoutId + ") or samplesTable (" + samplesTable + ")");
                    return;
                }

                // 2a. Raw Samples drift/shift correction strictly scoped to barometric columns + baro-sourced canonical rows (REQ-FIL-018.1, REQ-FIL-018.2)
                int canonicalShifted = getWorkoutRepository().applyAltitudeDriftCorrection(
                        samplesTable, altitudeCorrection, prevCalTimeMs, currentCalTimeMs, sessionEpochStartTimeMs);

                // 2b. Summary Extrema and Elevation Stream sync only if barometric pressure is canonical (REQ-FIL-018.2, REQ-FIL-018.3, REQ-STB-037.3)
                if (isBaroCanonical && (canonicalShifted > 0 || sessionEpochStartTimeMs <= 0)) {
                    if (session != null) {
                        List<Double> altitudes = session.isAltitudeRehydrateDegraded() ? null : session.getSampledAltitudes();
                        AltitudeStatsSnapshot altSnapshot = null;
                        if (!session.isExtremaRehydrateDegraded()) {
                            LiveWorkoutSession.RunningStats altStats = session.getSensorStatsSnapshot(SensorType.ALTITUDE);
                            if (altStats != null) {
                                altSnapshot = new AltitudeStatsSnapshot(altStats.min, altStats.max, altStats.getAverage(), altStats.getCount());
                            }
                        }
                        if (altitudes != null || altSnapshot != null) {
                            getWorkoutRepository().syncAltitudeSummaryFromSession(
                                    workoutId, altitudes, session.getSampledAscent(), session.getSampledDescent(), altSnapshot);
                        }
                    } else {
                        getWorkoutRepository().shiftAltitudeData(workoutId, altitudeCorrection, prevCalTimeMs, currentCalTimeMs);
                    }
                }

                // 3. Notify UI/Repository to refresh from DB
                LocalBroadcastManager.getInstance(TrackerService.this).sendBroadcast(new Intent(WORKOUT_UPDATED_INTENT).putExtra(WORKOUT_ID, workoutId));
            }, ex -> Log.e(TAG, "Altitude shift skipped due to initialization failure: " + ex.getMessage()));
        }
    };

    private boolean isBarometricCanonicalAltitude() {
        BANALServiceComm banal = mBanalService;
        if (banal == null) {
            return true;
        }
        try {
            long bestAltDeviceId = banal.getSourceDeviceId(SensorType.ALTITUDE);
            if (bestAltDeviceId > 0) {
                long baroDeviceId = getDeviceDataRepository().getAltitudeFromPressureDeviceId();
                long attFusedDeviceId = getDeviceDataRepository().getAttFusedDeviceId();
                if (baroDeviceId > 0 || attFusedDeviceId > 0) {
                    return (baroDeviceId > 0 && bestAltDeviceId == baroDeviceId)
                            || (attFusedDeviceId > 0 && bestAltDeviceId == attFusedDeviceId);
                }
            }
        } catch (Throwable ignored) {
        }
        return true;
    }
    // private long   mLapNr           = BANALService.INIT_LAP_NR-1;
    volatile int mTimeTotal_s = 0;
    private volatile int mTimeActive_s = 0;
    private volatile double mDistanceTotal_m = 0.0;
    private final BroadcastReceiver mSearchingFinishedReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) Log.d(TAG, "searching finished");
            if (mSearching) {
                // mSearching = false done in updateDbsOnSearchingFinished
                onSearchingFinished();
            }
        }
    };

    private final BroadcastReceiver mUserSelectedSportTypeChangedReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, Intent intent) {
            if (DEBUG) Log.d(TAG, "user selected sport type changed");
            onUserSelectedSportTypeChanged();
        }
    };

    // finally the main tracking routine, triggered by ClockDevice's authoritative 1-Hz tick
    final Runnable tracker = () -> runSamplingTick(null);

    @VisibleForTesting
    void runSamplingTick(@Nullable ClockTickSnapshot clockSnapshot) {
            try {
                if (mIsStopping) {
                    return;
                }
                if (DEBUG) {
                    Log.d(TAG, "sampling/tracking");
                }

                final BANALServiceComm banalService = mBanalService;
                if (banalService != null) {

                    sampleAndWriteToDb(banalService, clockSnapshot);
                    maybeFlushLiveRrQueue();
                    if (BuildConfig.DEBUG) {
                        getDebugHeapWatchdog().onTick(mBaseFileName, banalService);
                    }

                    // update notification
                    if (DEBUG) Log.i(TAG, "updating notification");
                    if (mTrainingApplication != null) {
                        long sportTypeId = banalService.getSportTypeId();
                        String sportUiName;
                        if (sportTypeId == mCachedSportTypeId && mCachedSportTypeUiName != null) {
                            sportUiName = mCachedSportTypeUiName;
                        } else {
                            sportUiName = getSportTypesRepository().getUIName(sportTypeId);
                            mCachedSportTypeId = sportTypeId;
                            mCachedSportTypeUiName = sportUiName;
                        }
                        mTrainingApplication.updateTimeAndDistanceToNotification(
                                banalService.getBestSensorData(SensorType.TIME_ACTIVE),
                                banalService.getBestSensorData(SensorType.DISTANCE_m),
                                sportUiName);
                    }
                    if (DEBUG) Log.i(TAG, "updated notification");

                }
            } catch (Throwable t) {
                int errorCount = mSamplingErrorCount.incrementAndGet();
                if (shouldLogSampleInsertFailure(errorCount)) {
                    Log.e(TAG, "Error during 1 Hz sampling tick; continuing tracking loop (samplingErrorCount=" + errorCount + ")", t);
                }
            }
    }
    // class BANALConnection implements ServiceConnection
    private final ServiceConnection mBanalConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder service) {
            mBanalService = (BANALServiceComm) service;
            if (DEBUG) Log.i(TAG, "connected to BANAL Service");
            if (mBanalService != null) {
                if (!mIsStopping) mBanalService.addRrBeatListener(mRrBeatListener);
                applySportIndoorModeAsync(mBanalService);
                syncRadarLightCyclingState(mBanalService);
            }

            // ATT-3045: Ensure location devices are checked/initialized defensively when service connects
            BANALService.checkOrInitializeLocationDevices();

            // REQ-TRK-026.3 (ATT-3980): Restore resumed workout state (mWorkoutID, mBaseFileName,
            // mSamplesTableName, and initial sensor values including LAP_NR) BEFORE createNewLap()
            // or onSearchingFinished() executes.
            if (mResumeFromPausedWhenConnectedToBanalService) {
                recreateValuesWhenResuming();
                mResumeFromPausedWhenConnectedToBanalService = false;
            }
            if (mResumeTrackingWhenConnectedToBanalService) {
                recreateValuesWhenResuming();
                mResumeTrackingWhenConnectedToBanalService = false;
            }
            if (mCreateNewLapWhenConnectedToBanalService) {
                mCreateNewLapWhenConnectedToBanalService = false;
                mSampleClockSynchronizer.enqueueAfterInit(mTableInitializationFuture, mDbExecutor,
                        TrackerService.this::createNewLap, ex -> Log.e(TAG, "Deferred createNewLap skipped: " + ex.getMessage()));
            }

            if (!BANALService.isSearching()) {
                onSearchingFinished();
            }

            if (mStartType == StartType.START_NORMAL && mAutoPauseManager.getCurrentState() == AutoPauseState.TRACKING) {
                if (TrainingApplication.isAutoPaused()) {
                    mAutoPauseManager.setState(AutoPauseState.AUTO_PAUSED);
                    mAutoPauseManager.resetDebounceCounter();
                } else {
                    BSportType sportType = mBanalService.getBSportType();
                    if (sportType == null) {
                        sportType = BSportType.UNKNOWN;
                    }
                    AutoPauseConfig config = getAutoPauseConfig();
                    SensorData<Number> speedData = mBanalService.getBestSensorData(SensorType.SPEED_mps);
                    Double speedMps = (speedData != null && speedData.getValue() != null) ? speedData.getValue().doubleValue() : null;
                    boolean hasSpeedSource = (speedData != null);
                    if (AutoPauseManager.shouldStartInAutoPause(config, sportType, speedMps, hasSpeedSource)) {
                        mAutoPauseManager.setState(AutoPauseState.AUTO_PAUSED);
                        mAutoPauseManager.resetDebounceCounter();
                        if (mTrainingApplication != null) mTrainingApplication.pauseTracking(true);
                    }
                }
            }
            mSampleClockSynchronizer.onServiceConnected(mBanalService, mIsStopping);
        }

        public void onServiceDisconnected(ComponentName name) {
            if (mBanalService != null) {
                mBanalService.removeRrBeatListener(mRrBeatListener);
                mSampleClockSynchronizer.onServiceDisconnected(mBanalService);
            }
            mBanalService = null;
            if (DEBUG) Log.i(TAG, "disconnected from BANAL Service");
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        if (DEBUG) {
            Log.d(TAG, "onCreate");
        }

        // ATT-3045: Ensure location devices are checked/initialized defensively upon service creation
        BANALService.checkOrInitializeLocationDevices();

        Application app = getApplication();
        mTrainingApplication = (app instanceof TrainingApplication) ? (TrainingApplication) app : null;
        mWorkoutRepository = getWorkoutRepository();
        mSportTypesRepository = getSportTypesRepository();
        mDeviceDataRepository = getDeviceDataRepository();
        mKnownLocationsRepository = getKnownLocationsRepository();
        mWorkoutRrRepository = getWorkoutRrRepository();

        // Background initialization of database to avoid ANR during upgrade
        new Thread(() -> {
            try {
                getWorkoutRepository().warmUp();
            } catch (Exception e) {
                Log.e(TAG, "Error initializing WorkoutSummaries database", e);
            }
        }).start();

        // request bind to the BANAL Service
        bindService(new Intent(this, BANALService.class), mBanalConnection, Context.BIND_AUTO_CREATE);
        mBanalBound = true;

        registerTransientReceivers();

        try {
            mRadarAlertManager = new RadarAlertManager(this);
            mRadarAlertManager.start();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to initialize RadarAlertManager", t);
        }
        mVehicleDrivingAlertManager = VehicleDrivingAlertManager.createAndStart(this);

        acquireWakeLock();
    }

    private BroadcastReceiver[] transientReceivers() {
        return new BroadcastReceiver[]{mSearchingFinishedReceiver, mAltitudeCorrectionReceiver, mLapSummaryReceiver, mMultisportTransitionReceiver, mUserSelectedSportTypeChangedReceiver, mColdStartSportEstablishedReceiver};
    }

    protected synchronized void registerTransientReceivers() {
        if (!mReceiversRegistered) {
            try {
                IntentFilter[] filters = {mSearchingFinishedFilter, mAltitudeCorrectionFilter, mLapSummaryFilter, new IntentFilter(BANALService.MULTISPORT_TRANSITION_INTENT), new IntentFilter(BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT), new IntentFilter(BANALService.COLD_START_SPORT_ESTABLISHED_INTENT)};
                mReceiversRegistered = TrackerServiceLifecycleHelper.registerReceiversAtomically(this, transientReceivers(), filters, TAG);
            } catch (Throwable t) { Log.w(TAG, "Error registering transient receivers", t); }
        }
    }

    protected synchronized void unregisterTransientReceivers() {
        if (mReceiversRegistered) {
            try {
                TrackerServiceLifecycleHelper.unregisterReceiversSafely(this, transientReceivers(), TAG);
                mReceiversRegistered = false;
            } catch (Throwable t) { Log.w(TAG, "Error unregistering transient receivers", t); }
        }
    }

    protected synchronized void acquireWakeLock() {
        wakeLock = TrackerServiceLifecycleHelper.acquireOrRefreshWakeLock(this, wakeLock, TAG);
    }

    protected synchronized void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                if (DEBUG) Log.d(TAG, "WakeLock released");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Error releasing WakeLock", t);
        } finally {
            wakeLock = null;
        }
    }

    protected boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    protected boolean hasBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /**
     * Returns the active Android platform API version code.
     * Overridable in test suites to verify version-gated Foreground Service behavior.
     */
    protected int getBuildVersionSdkInt() {
        return Build.VERSION.SDK_INT;
    }

    /**
     * Returns the Foreground Service type bitmask for live workout tracking.
     * Strictly declares {@link ServiceInfo#FOREGROUND_SERVICE_TYPE_LOCATION} across all API levels
     * for Google Play permission minimization (REQ-TRK-015, REQ-TRK-022, ATT-10168).
     */
    protected int determineForegroundServiceType() {
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (DEBUG) {
            Log.d(TAG, "onStartCommand Received start id " + startId + ": " + intent);
        }

        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            return handleActionStop();
        }

        // On Android 14+ (API 34+), promoting a background service to a foreground service of type location
        // requires background location permission. If the service was recreated by the OS after being killed
        // (intent == null) and the user has not granted background location permission, starting the FGS
        // will throw a fatal SecurityException. We catch this condition early, notify the user, and gracefully stop.
        if (intent == null && !hasBackgroundLocationPermission()) {
            Log.w(TAG, "Recreating TrackerService in background without background location permission. Cannot start location FGS.");
            mTrackingInterrupted = true;
            showTrackingInterruptedNotification();
            performStopSelf();
            return Service.START_NOT_STICKY;
        }
        if (!promoteForegroundForStart()) {
            return Service.START_NOT_STICKY;
        }
        if (sPendingStopBeforeStart.getAndSet(false)) {
            if (DEBUG) Log.d(TAG, "onStartCommand: deferred pre-start stop fulfilled after FGS promotion");
            mIsStopping = true;
            mTrackingInterrupted = true;
            performIdempotentMainThreadTeardown(true);
            return Service.START_NOT_STICKY;
        }

        StartType startType;
        if (intent == null) {
            startType = StartType.RESUME_SERVICE_RECREATION;
        } else {
            startType = EnumUtils.safeValueOf(StartType.class, intent.getStringExtra(START_TYPE), StartType.START_NORMAL, TAG);
        }
        mStartType = startType;
        mWorkoutStartLocationRecorded = (startType != StartType.START_NORMAL);

        // ATT-7746 (REQ-TRK-076.3, REQ-TRK-076.4): If a workout was in the middle of stopping,
        // or a new session is starting, reset stopping/interrupted flags, increment session generation,
        // re-register transient receivers, and ensure wake lock and BANAL binding are active.
        if (mIsStopping) {
            if (DEBUG) {
                Log.d(TAG, "onStartCommand: new start received while service was stopping; resetting mIsStopping to false (startType=" + startType + ")");
            }
            mIsStopping = false;
        }
        mLifecycleGeneration.incrementAndGet();
        if (startType == StartType.START_NORMAL || mSessionGeneration.get() == 0) {
            int nextSessionGen = mSessionGeneration.incrementAndGet();
            VehicleDrivingStopTrimCoordinator.onSessionStarted(nextSessionGen);
        }
        mTrackingInterrupted = false;
        registerTransientReceivers();
        acquireWakeLock();
        if (!mBanalBound) {
            try {
                bindService(new Intent(this, BANALService.class), mBanalConnection, Context.BIND_AUTO_CREATE);
                mBanalBound = true;
            } catch (Throwable t) {
                Log.w(TAG, "Error rebinding BANALService in onStartCommand", t);
            }
        }
        if (startType == StartType.START_NORMAL || startType == StartType.RESUME_BY_USER || startType == StartType.RESUME_AUTOMATICALLY) {
            try {
                RadarLightController.onWorkoutStarted(this, RadarLightController.resolveIsCycling(mBanalService));
            } catch (Throwable ignored) {
            }
            if (intent != null && intent.hasExtra(EXTRA_INDOOR)) {
                boolean isIndoor = intent.getBooleanExtra(EXTRA_INDOOR, false);
                mExplicitIndoorOverride = isIndoor;
                if (mBanalService != null) {
                    mBanalService.setIndoorMode(isIndoor);
                } else {
                    BANALService.setStaticIndoorMode(isIndoor);
                }
            } else {
                mExplicitIndoorOverride = null;
                if (startType != StartType.START_NORMAL) applySportIndoorModeAsync(mBanalService);
            }
        } else {
            mExplicitIndoorOverride = null;
        }
        mAutoPauseCoordinator.invalidatePendingPause();
        switch (startType) {
            case START_NORMAL:
                mNonCausalAutoPauseController.reset();
                if (DEBUG) Log.d(TAG, "starting a new workout");
                if (TrainingApplication.isAutoPaused()) {
                    mAutoPauseManager.setState(AutoPauseState.AUTO_PAUSED);
                    mAutoPauseManager.resetDebounceCounter();
                }
                long startTimeMs = System.currentTimeMillis();
                mSessionEpochStartTimeMs = startTimeMs;
                try {
                    PolarH10OfflineController.setSessionStartTimeMs(startTimeMs);
                    PolarH10OfflineController.onWorkoutStarted(this);
                } catch (Throwable ignored) {
                }
                try {
                    PolarVeritySenseOfflineController.setSessionStartTimeMs(startTimeMs);
                    PolarVeritySenseOfflineController.onWorkoutStarted(this);
                } catch (Throwable ignored) {
                }
                // The workout name is just the date+time
                mBaseFileName = (new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US)).format(new Date());
                mWorkoutID = -1;
                if (BuildConfig.DEBUG) {
                    getDebugHeapWatchdog().startSession(mBaseFileName);
                }
                mSamplesTableName = WorkoutRepository.getSamplesTableName(mBaseFileName);
                mLiveSession = new LiveWorkoutSession(0, IMPORTANT_SENSOR_TYPES);
                mLiveSession.setSessionEpochStartTimeMs(startTimeMs);

                // REQ-STB-037.2: Install fresh per-session context without mutating any finalizing session
                final TrackerSessionContext initSession = TrackerSessionContext.create(mSessionGeneration.get());
                initSession.setBaseFileName(mBaseFileName);
                initSession.getMultisportLapCoordinator().resetForSession(startTimeMs, 0, 0, 0.0);
                installSessionContext(initSession);
                final String initBaseFileName = mBaseFileName;
                final LiveWorkoutSession initLiveSession = mLiveSession;

                final CompletableFuture<Void> initFuture = new CompletableFuture<>();
                mTableInitializationFuture = initFuture;

                SampleClockSynchronizer.submitSafely(mDbExecutor, () -> {
                    final long createdId;
                    final TrackerSessionContext prevCtx = mFinalizationSessionContext.get();
                    mFinalizationSessionContext.set(initSession);
                    try {
                        createdId = createNewWorkout();
                        if (createdId > 0) {
                            initSession.setCreatedWorkoutId(createdId);
                            if (mSessionContext == initSession) mWorkoutID = createdId;
                        }
                        updateActiveSessionDevices(mBanalService, initSession, createdId);
                        if (initLiveSession != null) initLiveSession.setWorkoutId(createdId);
                        getWorkoutRepository().createSamplesTable(initBaseFileName, Arrays.asList(SensorType.values()));
                        if (mSessionContext == initSession) {
                            try {
                                notifyTrackingStarted(createdId);
                            } catch (Throwable t) {
                                Log.w(TAG, "Error notifying tracking started after DB init for workout " + createdId, t);
                            }
                        }
                        initFuture.complete(null);
                    } catch (Throwable t) {
                        Log.e(TAG, "Fatal error initializing workout database asynchronously", t);
                        initSession.getDiagnosticCollector().record(
                                DiagnosticStage.INIT, t, "Fatal error initializing workout database asynchronously");
                        long orphanId = initSession.getCreatedWorkoutId();
                        if (orphanId <= 0 && mSessionContext == initSession) orphanId = mWorkoutID;
                        if (orphanId > 0) {
                            compensateFailedWorkoutInit(orphanId, initSession.getDiagnosticCollector());
                            if (mSessionContext == initSession) mWorkoutID = -1L;
                        }
                        if (mSessionContext == initSession) {
                            abortAsyncStartInit(initFuture, t, true);
                        } else {
                            initFuture.completeExceptionally(t);
                        }
                    } finally {
                        if (prevCtx != null) {
                            mFinalizationSessionContext.set(prevCtx);
                        } else {
                            mFinalizationSessionContext.remove();
                        }
                    }
                }, rej -> {
                    Log.w(TAG, "mDbExecutor rejected START_NORMAL DB init", rej);
                    if (mSessionContext == initSession) abortAsyncStartInit(initFuture, rej, false);
                    else initFuture.completeExceptionally(rej);
                });
                break;

            case RESUME_BY_USER:
            case RESUME_AUTOMATICALLY:
                Log.d(TAG, "resuming by user request or automatically");
                mAutoPauseManager.onManualResume(TrainingApplication.isManualPauseLocked());
                mNonCausalAutoPauseController.onManualResume();
                if (mTableInitializationFuture == null || mTableInitializationFuture.isDone()) {
                    mTableInitializationFuture = new CompletableFuture<>();
                }
                if (mBanalService != null) {
                    recreateValuesWhenResuming();
                    // mBanalService.resumeFromPaused();  already started by broadcast?
                } else {
                    mResumeFromPausedWhenConnectedToBanalService = true;
                }
                break;

            case RESUME_SERVICE_RECREATION:
                Log.d(TAG, "resuming after killed service");
                mNonCausalAutoPauseController.reset();
                mSessionEpochStartTimeMs = System.currentTimeMillis();
                if (mTableInitializationFuture == null || mTableInitializationFuture.isDone()) {
                    mTableInitializationFuture = new CompletableFuture<>();
                }
                // 3-Tier Startup State-Recovery Hierarchy (REQ-TRK-018):
                if (TrainingApplication.isManualPauseLocked()) {
                    Log.i(TAG, "Startup recovery Tier 1: restoring MANUAL_PAUSED");
                    if (mTrainingApplication != null) {
                        mTrainingApplication.pauseTracking(false);
                    }
                    mAutoPauseManager.setState(AutoPauseState.MANUAL_PAUSED);
                } else if (TrainingApplication.isAutoPaused()) {
                    Log.i(TAG, "Startup recovery Tier 2: restoring AUTO_PAUSED");
                    if (mTrainingApplication != null) {
                        mTrainingApplication.pauseTracking(true);
                    }
                    mAutoPauseManager.setState(AutoPauseState.AUTO_PAUSED);
                } else {
                    Log.i(TAG, "Startup recovery Tier 3: restoring TRACKING");
                    if (mTrainingApplication != null) {
                        mTrainingApplication.setTracking();
                    }
                    mAutoPauseManager.setState(AutoPauseState.TRACKING);
                }
                mAutoPauseManager.resetDebounceCounter();
                if (mBanalService != null) {
                    recreateValuesWhenResuming();
                    // mBanalService.resumeTracking(); already started by broadcast?
                } else {
                    mResumeTrackingWhenConnectedToBanalService = true;
                }
                break;
        }

        if (startType != StartType.START_NORMAL && mBaseFileName != null && !mBaseFileName.trim().isEmpty()) {
            mSamplesTableName = resolveSamplesTableNameSafely(mBaseFileName);
        }

        if (mBanalService != null && !BANALService.isSearching()) {
            onSearchingFinished();
        }

        if (mBanalService != null && !mIsStopping) mBanalService.addRrBeatListener(mRrBeatListener);
        mSampleClockSynchronizer.startSampling(mBanalService);
        return Service.START_STICKY;
    }

    private void compensateFailedWorkoutInit(long orphanId, @NonNull WorkoutRecordingErrorCollector collector) {
        boolean deleted = false;
        try { deleted = getWorkoutRepository().deleteWorkoutSummary(orphanId); }
        catch (Throwable t) { Log.w(TAG, "Failed to delete orphaned workout summary " + orphanId + " after init failure", t); }
        if (!deleted) {
            String errorJson = collector.toJson();
            if (errorJson != null) {
                try { getWorkoutRepository().updateRecordingErrors(orphanId, errorJson); }
                catch (Throwable t) { Log.w(TAG, "Failed to persist init diagnostic errors for orphaned workout " + orphanId, t); }
            }
            try { getWorkoutRepository().markWorkoutFinishedBlocking(orphanId); }
            catch (Throwable t) { Log.w(TAG, "Failed to mark orphaned workout " + orphanId + " finished after init failure", t); }
        }
    }

    private void abortAsyncStartInit(CompletableFuture<Void> initFuture, Throwable t, boolean showNotification) {
        initFuture.completeExceptionally(t);
        mTrackingInterrupted = true;
        cancelTrackerHandle();
        runOnMainThread(this::handleTrackingAborted);
        if (showNotification) showTrackingInterruptedNotification();
        performStopSelf();
    }

    protected Notification createFallbackForegroundNotification() {
        return TrackerServiceLifecycleHelper.buildFallbackTrackingNotification(this);
    }

    private boolean promoteForegroundForStart() {
        try {
            Notification notification = TrackerServiceLifecycleHelper.resolveForegroundNotification(
                    mTrainingApplication, this::createFallbackForegroundNotification, TAG);
            performStartForeground(TrainingApplication.TRACKING_NOTIFICATION_ID, notification, determineForegroundServiceType());
            mIsForegroundPromoted = true;
            sFgsStartPending.set(false);
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to start foreground service: " + e.getMessage(), e);
            sFgsStartPending.set(false);
            mIsForegroundPromoted = false;
            mTrackingInterrupted = true;
            if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) mTableInitializationFuture.cancel(false);
            cancelTrackerHandle();
            showTrackingInterruptedNotification();
            performStopSelf();
            return false;
        }
    }

    protected void performStopSelf() {
        stopSelf();
    }

    protected void performStartForeground(int id, Notification notification, int foregroundServiceType) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(id, notification, foregroundServiceType);
        } else {
            startForeground(id, notification);
        }
    }

    protected void performStopForeground() {
        stopForeground(true);
    }

    private void detachRrBeatListener() {
        BANALServiceComm banal = mBanalService;
        if (banal != null) {
            try {
                banal.removeRrBeatListener(mRrBeatListener);
            } catch (Throwable t) {
                Log.w(TAG, "Error removing RR beat listener", t);
            }
        }
    }

    protected synchronized void safeUnbindBanalService() {
        try {
            if (mBanalService != null) {
                detachRrBeatListener();
                mSampleClockSynchronizer.detach(mBanalService);
            }
            if (mBanalBound || mBanalService != null) {
                unbindService(mBanalConnection);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Error unbinding BANALService", t);
        } finally {
            mBanalBound = false;
        }
    }

    private void performIdempotentMainThreadTeardown(boolean stopSelf) {
        if (mTrackingInterrupted) {
            TrainingApplication.clearStoppingWorkoutState();
            com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.onTrackingAbortedIfInitialized();
            notifyTrackingAborted();
        }
        safeUnbindBanalService();
        mBanalService = null;
        releaseWakeLock();
        try {
            performStopForeground();
        } catch (Throwable t) {
            Log.w(TAG, "Error stopping foreground state during teardown", t);
        } finally {
            mIsForegroundPromoted = false;
        }
        if (stopSelf) {
            try {
                performStopSelf();
            } catch (Throwable t) {
                Log.w(TAG, "Error calling stopSelf during teardown", t);
            }
        }
    }

    /**
     * Handles graceful asynchronous workout finalization under foreground service priority
     * ({@code REQ-TRK-034.2}, {@code REQ-TRK-034.3}, {@code REQ-TRK-076.1}).
     *
     * <p>1. Cancels active 1 Hz tracker handle to stop periodic sampling ticks immediately.
     * Complete executor shutdown is deferred strictly to {@code onDestroy()} so newly started
     * sessions are never rejected ({@code REQ-TRK-076.1}).
     * <p>2. Retains active foreground service priority and notification so Android's Low Memory Killer
     * does not terminate the process during lengthy database finalization on {@code mDbExecutor}.
     * <p>3. Captures immutable local session snapshots and enqueues {@code finalizationTask} onto
     * the single-threaded FIFO {@code mDbExecutor} ({@code REQ-TRK-076.2}).
     * <p>4. In the completion callback of {@code finalizationTask}, checks {@code mSessionGeneration}
     * and dispatches main-thread teardown only if no new workout session has started ({@code REQ-TRK-076.3}).
     */
    protected int handleActionStop() {
        if (mIsStopping) {
            Log.w(TAG, "handleActionStop: ACTION_STOP received while already stopping; ignoring duplicate");
            return Service.START_NOT_STICKY;
        }
        if (mWorkoutID <= 0 && mBaseFileName == null) {
            VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor();
            TrainingApplication.clearStoppingWorkoutState();
            com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.onTrackingAbortedIfInitialized();
            notifyTrackingAborted();
            Log.w(TAG, "handleActionStop: ACTION_STOP received while not tracking; stopping self");
            if (sFgsStartPending.get() && !mIsForegroundPromoted) {
                if (!promoteForegroundForStart()) return Service.START_NOT_STICKY;
                performStopForeground();
                mIsForegroundPromoted = false;
            }
            performStopSelf();
            return Service.START_NOT_STICKY;
        }
        mIsStopping = true;
        if (DEBUG) Log.d(TAG, "handleActionStop: initiating foreground-protected async finalization");

        // ATT-7746 (REQ-TRK-076.1): Complete executor shutdown is deferred strictly to onDestroy().
        stopTrackingControllersAndTransientState(false);
        enqueueAsyncFinalization(false, mLifecycleGeneration.get());

        return Service.START_NOT_STICKY;
    }

    /**
     * Stops active sampling, offline sensor controllers, transient state, and broadcast receivers
     * across both {@link #handleActionStop()} and {@link #onDestroy()} ({@code REQ-TRK-094.1}).
     *
     * @param fromOnDestroy {@code true} during service destruction (shuts down scheduler/watchdog
     *                      and releases {@code mRadarAlertManager}, preserving radar simulator across
     *                      pause); {@code false} during explicit {@code ACTION_STOP} (stops radar
     *                      simulator/snooze and watchdog session while keeping executors alive).
     */
    private void stopTrackingControllersAndTransientState(boolean fromOnDestroy) {
        mExplicitIndoorOverride = null;
        cancelTrackerHandle();
        detachRrBeatListener();
        if (fromOnDestroy) {
            mScheduler.shutdownNow();
            if (BuildConfig.DEBUG && mDebugHeapWatchdog != null) {
                mDebugHeapWatchdog.shutdown();
            }
        } else if (BuildConfig.DEBUG && mDebugHeapWatchdog != null) {
            mDebugHeapWatchdog.stopSession();
        }

        mAutoPauseCoordinator.invalidatePendingPause();
        mNonCausalAutoPauseController.reset();
        mAutoPauseManager.release();
        mBroadcastTracker.reset();

        if (fromOnDestroy && mRadarAlertManager != null) {
            try {
                mRadarAlertManager.release();
            } catch (Throwable t) {
                Log.w(TAG, "Error releasing RadarAlertManager", t);
            }
            mRadarAlertManager = null;
        }
        VehicleDrivingAlertManager.onTrackerServiceStopped(mVehicleDrivingAlertManager, fromOnDestroy);
        if (fromOnDestroy) mVehicleDrivingAlertManager = null;

        RadarLightController.onWorkoutStopped(this);
        try {
            PolarH10OfflineController.onWorkoutStopped(this);
        } catch (Throwable ignored) {
        }
        try {
            PolarVeritySenseOfflineController.onWorkoutStopped(this);
        } catch (Throwable ignored) {
        }
        if (!fromOnDestroy) {
            RadarSnoozeController.reset();
        }

        unregisterTransientReceivers();
    }

    /**
     * Captures immutable finalization inputs and enqueues {@link #endWorkout} onto FIFO
     * {@code mDbExecutor} with main-thread teardown and executor-shutdown policy parameterized
     * between {@link #handleActionStop()} and {@link #onDestroy()} ({@code REQ-TRK-094.1}).
     */
    private void enqueueAsyncFinalization(boolean fromOnDestroy, @Nullable Integer stoppingLifecycleGeneration) {
        final BanalFinalizationSnapshot snapshot = BanalFinalizationSnapshot.capture(
                mBanalService, this, getAverageSpeed(), averageSpeedCalculateable(), mDistanceTotal_m, mTimeActive_s);
        final boolean interrupted = mTrackingInterrupted;
        final long stoppingWorkoutId = mWorkoutID;
        final String stoppingBaseFileName = mBaseFileName;
        final LiveWorkoutSession stoppingLiveSession = mLiveSession;
        final TrackerSessionContext stoppingSession = mSessionContext;
        final CompletableFuture<Void> finalizationFuture = new CompletableFuture<>();
        mFinalizationFuture = finalizationFuture;

        final int effectiveTrimGeneration = stoppingSession.getSessionGeneration() > 0
                ? stoppingSession.getSessionGeneration() : mSessionGeneration.get();
        Runnable finalizationTask = () -> {
            mFinalizationSessionGeneration.set(effectiveTrimGeneration);
            mFinalizationSessionContext.set(stoppingSession);
            long resolvedId = stoppingWorkoutId;
            try {
                if (!interrupted) {
                    long sessionCreatedId = stoppingSession.getCreatedWorkoutId();
                    resolvedId = stoppingWorkoutId > 0 ? stoppingWorkoutId
                            : (sessionCreatedId > 0 ? sessionCreatedId
                                    : (stoppingBaseFileName != null && stoppingBaseFileName.equals(mBaseFileName) ? mWorkoutID : stoppingWorkoutId));
                    endWorkout(snapshot, resolvedId, stoppingBaseFileName, stoppingLiveSession);
                }
            } catch (Throwable t) {
                Log.e(TAG, "Unexpected error during async workout finalization in "
                        + (fromOnDestroy ? "onDestroy" : "handleActionStop"), t);
            } finally {
                mFinalizationSessionContext.remove();
                mFinalizationSessionGeneration.remove();
                VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchorForGeneration(effectiveTrimGeneration, resolvedId);
                if (fromOnDestroy) {
                    mRrFlushExecutor.shutdown();
                }
                // ATT-7746 (REQ-TRK-076.3) & REQ-STB-037.2: Teardown checks, unbinding, and stopping execute
                // atomically on the Main Looper thread using mLifecycleGeneration to prevent races with concurrent onStartCommand.
                runOnMainThread(() -> {
                    try {
                        if (fromOnDestroy) {
                            performIdempotentMainThreadTeardown(false);
                        } else if (stoppingLifecycleGeneration != null
                                && mLifecycleGeneration.get() == stoppingLifecycleGeneration
                                && mIsStopping
                                && !sFgsStartPending.get()) {
                            performIdempotentMainThreadTeardown(true);
                        } else if (DEBUG) {
                            Log.d(TAG, "handleActionStop: New start received (lifecycleGen="
                                    + mLifecycleGeneration.get() + " vs stopping=" + stoppingLifecycleGeneration
                                    + ", isStopping=" + mIsStopping + "); suppressing stopSelf and teardown.");
                        }
                    } finally {
                        finalizationFuture.complete(null);
                    }
                });
            }
        };

        try {
            mDbExecutor.execute(finalizationTask);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            Log.w(TAG, "mDbExecutor already shut down"
                    + (fromOnDestroy ? " in onDestroy" : "") + "; running finalizationTask inline", e);
            finalizationTask.run();
        } finally {
            if (fromOnDestroy) {
                mDbExecutor.shutdown();
            }
        }
    }

    /**
     * Dispatches {@code action} to the Android main looper if available and the caller is on a
     * background thread; otherwise executes {@code action} inline ({@code REQ-TRK-033.3}).
     */
    protected void runOnMainThread(@NonNull Runnable action) {
        try {
            android.os.Looper mainLooper = android.os.Looper.getMainLooper();
            if (mainLooper != null && android.os.Looper.myLooper() != mainLooper) {
                if (new android.os.Handler(mainLooper).post(action)) {
                    return;
                }
            }
        } catch (Exception ignored) {
            // Fallback to inline execution if main thread handler dispatch fails
        }
        action.run();
    }

    /**
     * Resets {@link TrainingApplication} tracking state to {@code READY} and broadcasts
     * {@link #TRACKING_ABORTED_INTENT} when asynchronous workout initialization fails
     * ({@code REQ-TRK-033.3}).
     */
    protected void handleTrackingAborted() {
        TrainingApplication.resetTrackingStateOnAbort();
        if (mTrainingApplication != null) {
            mTrainingApplication.onTrackingAborted();
        }
        notifyTrackingAborted();
    }

    protected void notifyTrackingAborted() {
        try {
            Intent abortedIntent = new Intent(TRACKING_ABORTED_INTENT)
                    .setPackage(this.getPackageName());
            this.sendBroadcast(abortedIntent);
        } catch (Exception e) {
            Log.w(TAG, "Failed to broadcast TRACKING_ABORTED_INTENT", e);
        }
    }

    public static void showTrackingInterruptedNotification(Context context) {
        if (context == null) {
            return;
        }
        Intent resumeIntent = new Intent(context, MainActivityWithNavigation.class);
        resumeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        resumeIntent.putExtra(MainActivityWithNavigation.SELECTED_FRAGMENT, MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING.name());
        resumeIntent.putExtra(MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT, true);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(context, 0, resumeIntent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2)
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(context.getString(R.string.tracking_interrupted_notification_title))
                .setContentText(context.getString(R.string.tracking_interrupted_notification_text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        try {
            NotificationManagerCompat notificationManager = NotificationManagerCompat.from(context);
            if (ActivityCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                notificationManager.notify(TRACKING_INTERRUPTED_NOTIFICATION_ID, builder.build());
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to show tracking interrupted notification: " + e.getMessage(), e);
        }
    }

    protected void showTrackingInterruptedNotification() {
        showTrackingInterruptedNotification(this);
    }

    public boolean isTrackingInterrupted() {
        return mTrackingInterrupted;
    }

    void setTrackingInterruptedForTesting(boolean interrupted) {
        this.mTrackingInterrupted = interrupted;
    }

    @Override
    public IBinder onBind(Intent intent) {
        // TODO Auto-generated method stub
        return null;
    }

    protected void notifyTrackingStarted(long workoutId) {
        try {
            Intent trackingStartedIntent = new Intent(TRACKING_STARTED_INTENT)
                    .putExtra(WorkoutSummaries.WORKOUT_ID, workoutId)
                    .setPackage(this.getPackageName());
            this.sendBroadcast(trackingStartedIntent);
        } catch (Exception e) {
            Log.w(TAG, "Failed to broadcast TRACKING_STARTED_INTENT", e);
        }
        mBroadcastTracker.onSessionInitialized(workoutId, TrainingApplication.isPaused());
        mPauseRecorder.onSessionInitializedAsync(mDbExecutor, getSafeContext(), workoutId, mBanalService, mDistanceTotal_m);
    }

    protected void performSuperOnDestroy() {
        super.onDestroy();
    }

    /**
     * Tears down the tracking service without blocking the Android main thread ({@code REQ-TRK-033}).
     *
     * <p>1. Cancels {@code mTrackerHandle} and shuts down {@code mScheduler} ({@code REQ-TRK-033.1})
     * so the 1 Hz sampling pool thread is reclaimed and cannot enqueue further tasks onto
     * {@code mDbExecutor}.
     * <p>2. Releases main-thread resources ({@code mAutoPauseManager}, broadcast receivers,
     * {@code unbindService(mBanalConnection)}, {@code stopForeground}).
     * <p>3. Enqueues a terminal {@code finalizationTask} onto the single-threaded FIFO
     * {@code mDbExecutor} followed immediately by {@code mDbExecutor.shutdown()} ({@code REQ-TRK-033.2}),
     * ensuring all pending 1 Hz sample writes finish in FIFO order before {@link #endWorkout()}
     * executes off the main thread.
     */
    @Override
    public void onDestroy() {
        performSuperOnDestroy();
        mIsForegroundPromoted = false;
        if (sInstance == this) {
            sInstance = null;
        }
        if (DEBUG) Log.d(TAG, "onDestroy");

        if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) {
            mTableInitializationFuture.cancel(false);
        }

        // Stop 1 Hz sampling, shut down scheduler/watchdog, release main-thread controllers,
        // and unregister receivers while keeping mBanalService & wakeLock valid until finalization finishes.
        stopTrackingControllersAndTransientState(true);

        if (mIsStopping) {
            // ATT-6178 (REQ-TRK-034.4, REQ-TRK-033.2, REQ-TRK-076.1): Shut down executors without
            // blocking the Main Thread on mFinalizationFuture.get(...) or unbinding BANALService
            // while endWorkout() is still executing; the posted Main-Thread cleanup Runnable owns
            // idempotent teardown once endWorkout() finishes.
            mRrFlushExecutor.shutdown();
            mDbExecutor.shutdown();
            CompletableFuture<Void> future = mFinalizationFuture;
            if (future == null || future.isDone()) {
                safeUnbindBanalService();
                mBanalService = null;
                releaseWakeLock();
            }
            return;
        }

        enqueueAsyncFinalization(true, null);
    }

    /**
     * Resolves the quoted sample table name for the given {@code baseFileName} safely at the
     * service boundary ({@code REQ-TRK-026.2}, {@code ATT-3980}).
     */
    @Nullable
    @VisibleForTesting
    static String resolveSamplesTableNameSafely(@Nullable String baseFileName) {
        if (baseFileName == null || baseFileName.trim().isEmpty() || "null".equalsIgnoreCase(baseFileName.trim())) {
            Log.e(TAG, "Cannot resolve samples table name for invalid baseFileName: " + baseFileName);
            return null;
        }
        try {
            return WorkoutRepository.getSamplesTableName(baseFileName);
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Cannot resolve samples table name for invalid baseFileName: " + baseFileName, e);
            return null;
        }
    }

    private boolean runOnDbExecutor(@NonNull Runnable task) {
        if (mDbExecutor != null && !mDbExecutor.isShutdown()) {
            try {
                mDbExecutor.execute(task);
                return true;
            } catch (java.util.concurrent.RejectedExecutionException e) {
                Log.w(TAG, "DB task dropped: " + e.getMessage());
                return false;
            }
        }
        task.run();
        return true;
    }

    private void applySportIndoorModeAsync(@Nullable final BANALServiceComm banal) {
        final Boolean explicitIndoor = mExplicitIndoorOverride;
        if (explicitIndoor != null) {
            BANALServiceComm target = banal != null ? banal : mBanalService;
            if (target != null) {
                target.setIndoorMode(explicitIndoor);
            } else {
                BANALService.setStaticIndoorMode(explicitIndoor);
            }
            return;
        }
        runOnDbExecutor(() -> {
            try {
                Boolean overrideNow = mExplicitIndoorOverride;
                boolean isIndoor = overrideNow != null ? overrideNow : getSportTypesRepository().isIndoorSportType(getSportTypeId());
                BANALServiceComm target = banal != null ? banal : mBanalService;
                if (target != null) {
                    target.setIndoorMode(isIndoor);
                } else {
                    BANALService.setStaticIndoorMode(isIndoor);
                }
            } catch (Throwable ignored) {}
        });
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void recreateValuesWhenResuming() {
        if (mTableInitializationFuture == null || mTableInitializationFuture.isDone()) mTableInitializationFuture = new CompletableFuture<>();
        mIsResumingState = true;
        boolean submitted = runOnDbExecutor(() -> {
            try {
                ResumedWorkoutState state = getWorkoutRepository().getResumedWorkoutState();
                if (state == null) {
                    Log.w(TAG, "recreateValuesWhenResuming: No workout summary record found to resume.");
                    if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) {
                        mTableInitializationFuture.completeExceptionally(
                                new IllegalStateException("No workout summary record found to resume"));
                    }
                    return;
                }
                applyResumedState(state);
            } catch (Exception e) {
                Log.e(TAG, "recreateValuesWhenResuming: Failed to extract resume record from database", e);
                if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) {
                    mTableInitializationFuture.completeExceptionally(e);
                }
            } finally {
                mIsResumingState = false;
            }
        });
        if (!submitted) {
            mIsResumingState = false;
            if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) mTableInitializationFuture.completeExceptionally(new java.util.concurrent.RejectedExecutionException("mDbExecutor rejected resume"));
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void applyResumedState(@NonNull ResumedWorkoutState state) {
        final TrackerSessionContext resumeSession = mSessionContext;
        mBaseFileName = state.baseFileName;
        resumeSession.setBaseFileName(state.baseFileName);
        mSamplesTableName = resolveSamplesTableNameSafely(mBaseFileName);
        mWorkoutID = state.workoutId;
        resumeSession.setCreatedWorkoutId(state.workoutId);
        mTimeTotal_s = state.timeTotalS;
        mTimeActive_s = state.timeActiveS;
        mDistanceTotal_m = state.distanceTotalM;

        if (mSamplesTableName == null) {
            Log.e(TAG, "applyResumedState: Invalid baseFileName (" + mBaseFileName + ") for workoutId=" + mWorkoutID);
            if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) {
                mTableInitializationFuture.completeExceptionally(
                        new IllegalStateException("Invalid baseFileName on resume: " + mBaseFileName));
            }
            mTrackingInterrupted = true;
            showTrackingInterruptedNotification();
            performStopSelf();
            return;
        }

        Log.d(TAG, "resuming with mBaseFileName=" + mBaseFileName + ", mSamplesTableName=" + mSamplesTableName
                + ", mWorkoutId=" + mWorkoutID + ", time_total_s=" + mTimeTotal_s + ", time_active_s=" + mTimeActive_s
                + ", calories=" + state.calories + ", lapNr=" + state.lapNr + ", distance_m=" + mDistanceTotal_m
                + ", timeLap_s=" + state.timeLapS + ", distanceLap_m=" + state.distanceLapM);

        BANALService.setInitialSensorValue(SensorType.TIME_TOTAL, mTimeTotal_s);
        BANALService.setInitialSensorValue(SensorType.TIME_ACTIVE, mTimeActive_s);
        BANALService.setInitialSensorValue(SensorType.CALORIES, state.calories);
        BANALService.setInitialSensorValue(SensorType.LAP_NR, state.lapNr);
        BANALService.setInitialSensorValue(SensorType.DISTANCE_m, mDistanceTotal_m);
        BANALService.setInitialSensorValue(SensorType.ASCENT, state.ascent);
        BANALService.setInitialSensorValue(SensorType.DESCENT, state.descent);
        BANALService.setInitialSensorValue(SensorType.TIME_LAP, state.timeLapS);
        BANALService.setInitialSensorValue(SensorType.DISTANCE_m_LAP, state.distanceLapM);
        if (Double.isFinite(state.lastAltitudeM)) {
            BANALService.reanchorBarometricAltitudeOnResume(state.lastAltitudeM);
        }

        final long resumedWorkoutId = mWorkoutID;
        final String resumedBaseFileName = mBaseFileName;
        final int resumedTotalS = mTimeTotal_s;
        final int resumedActiveTimeS = mTimeActive_s;

        // ATT-4095 / REQ-WKO-044.1: Reuse live session while offloading RR/sport/recorder restoration to mDbExecutor
        if (mLiveSession != null && mLiveSession.getWorkoutId() == resumedWorkoutId && !mIsRehydrating) {
            Log.i(TAG, "applyResumedState: Reusing existing in-memory LiveWorkoutSession for workoutId=" + resumedWorkoutId);
            boolean submitted = runOnDbExecutor(() -> {
                try {
                    restoreResumedRrAndRecordersOnDb(resumeSession, resumedWorkoutId, resumedBaseFileName, resumedTotalS);
                } finally {
                    if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) mTableInitializationFuture.complete(null);
                    if (resumedWorkoutId > 0) {
                        try {
                            notifyTrackingStarted(resumedWorkoutId);
                        } catch (Throwable t) {
                            Log.w(TAG, "Error notifying tracking started on resumed reuse for workout " + resumedWorkoutId, t);
                        }
                    }
                }
            });
            if (!submitted) {
                mIsResumingState = false;
                if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) {
                    mTableInitializationFuture.completeExceptionally(new java.util.concurrent.RejectedExecutionException("mDbExecutor rejected live-reuse resume"));
                }
            }
            return;
        }

        resumeSession.getMultisportLapCoordinator().resetForSession(Math.max(0L, System.currentTimeMillis() - state.timeLapS * 1000L), Math.max(0, mTimeActive_s - state.timeLapS), Math.max(0, mTimeTotal_s - state.timeLapS), Math.max(0.0, mDistanceTotal_m - state.distanceLapM));
        if (mSessionEpochStartTimeMs <= 0L) mSessionEpochStartTimeMs = System.currentTimeMillis();
        final long epochStartMs = mSessionEpochStartTimeMs;
        if (mTableInitializationFuture == null || mTableInitializationFuture.isDone()) mTableInitializationFuture = new CompletableFuture<>();
        mIsRehydrating = true;
        SampleClockSynchronizer.executeOrRunInline(mDbExecutor, () -> {
            try {
                restoreResumedRrAndRecordersOnDb(resumeSession, resumedWorkoutId, resumedBaseFileName, resumedTotalS);
                LiveWorkoutSession newSession = new LiveWorkoutSession(resumedWorkoutId, IMPORTANT_SENSOR_TYPES);
                rehydrateLiveSession(newSession, resumedWorkoutId, resumedActiveTimeS, resumeSession);
                newSession.setSessionEpochStartTimeMs(epochStartMs);
                mLiveSession = newSession;
            } finally {
                mIsRehydrating = false;
                if (mTableInitializationFuture != null && !mTableInitializationFuture.isDone()) mTableInitializationFuture.complete(null);
                if (resumedWorkoutId > 0) {
                    try {
                        notifyTrackingStarted(resumedWorkoutId);
                    } catch (Throwable t) {
                        Log.w(TAG, "Error notifying tracking started after rehydration for workout " + resumedWorkoutId, t);
                    }
                }
            }
        });
    }

    private void restoreResumedRrAndRecordersOnDb(@NonNull TrackerSessionContext resumeSession, long workoutId, @Nullable String baseFileName, int timeTotalS) {
        try {
            int maxBeat = getWorkoutRrRepository().getMaxBeatIndexBlocking(workoutId);
            resumeSession.getRrBeatIndexCounter().set(maxBeat >= 0 ? maxBeat + 1 : 0);
        } catch (Throwable t) {
            Log.e(TAG, "Error restoring RR beat index counter on resume for workout " + workoutId, t);
            recordRehydrateDiagnostic(resumeSession, workoutId, t, "Error restoring RR beat index counter on resume", false);
        }
        long sportId = getSportTypeId();
        try {
            long resumedStartEpochMs = Math.max(0L, System.currentTimeMillis() - timeTotalS * 1000L);
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder.resumeOrStartActiveSession(
                    getApplicationContext(), baseFileName, resumedStartEpochMs, (int) sportId);
        } catch (Throwable t) { Log.w(TAG, "Error resuming PolarRawTelemetryRecorder active session: " + t.getMessage()); }
        try {
            BSportType resumedSport = getSportTypesRepository().getBSportType(sportId);
            propagateResolvedBSportType(resumedSport);
            com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder.resumeOrStartActiveSession(
                    getApplicationContext(), baseFileName, sportId, resumedSport != null ? resumedSport.ordinal() : -1);
            com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles.syncActiveSessionSportMetadata(sportId, resumedSport);
        } catch (Throwable t) { Log.w(TAG, "Error resuming SmartphoneRawTelemetryRecorder: " + t.getMessage()); }
        try {
            com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder.resumeOrStartActiveSession(
                    getApplicationContext(), baseFileName, sportId);
        } catch (Throwable t) {
            Log.w(TAG, "Error resuming RadarRawTelemetryRecorder: " + t.getMessage());
        }
    }

    private void syncFinalSportToRawSidecars(@Nullable BanalFinalizationSnapshot snapshot, long workoutId) {
        try {
            long dbSportId = workoutId > 0 ? getWorkoutRepository().getWorkoutSportId(workoutId) : -1L;
            long finalSportId = dbSportId > 0L ? dbSportId : (snapshot != null && snapshot.sportTypeId > 0L ? snapshot.sportTypeId : (mBanalService != null ? getSportTypeId() : -1L));
            if (finalSportId <= 0L) return;
            BSportType finalBSport = getSportTypesRepository().getBSportType(finalSportId);
            if ((finalBSport == null || finalBSport == BSportType.UNKNOWN) && snapshot != null && snapshot.bSportType != BSportType.UNKNOWN) finalBSport = snapshot.bSportType;
            com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles.syncActiveSessionSportMetadata(finalSportId, finalBSport);
        } catch (Throwable t) { Log.w(TAG, "Error syncing final sport metadata to raw sidecars: " + t.getMessage()); }
    }

    private void recordRehydrateDiagnostic(@NonNull TrackerSessionContext ctx, long workoutId, @Nullable Throwable cause, @NonNull String message, boolean persistToDb) {
        boolean shouldSync = ctx.getDiagnosticCollector().record(DiagnosticStage.REHYDRATE, cause, message);
        if (persistToDb && shouldSync && workoutId > 0) {
            String errorJson = ctx.getDiagnosticCollector().toJson();
            if (errorJson != null) {
                try { getWorkoutRepository().updateRecordingErrors(workoutId, errorJson); }
                catch (Throwable t) { Log.w(TAG, "Failed to persist REHYDRATE diagnostic error for workout " + workoutId, t); }
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void rehydrateLiveSession(long workoutId, int activeTimeSeconds) {
        final LiveWorkoutSession session = mLiveSession;
        if (session != null) rehydrateLiveSession(session, workoutId, activeTimeSeconds, mSessionContext);
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    void rehydrateLiveSession(@NonNull LiveWorkoutSession session, long workoutId, int activeTimeSeconds) {
        rehydrateLiveSession(session, workoutId, activeTimeSeconds, mSessionContext);
    }

    private void rehydrateLiveSession(@NonNull LiveWorkoutSession session, long workoutId, int activeTimeSeconds, @NonNull TrackerSessionContext ctx) {
        if (workoutId <= 0) return;
        try {
            WorkoutRepository workoutRepository = getWorkoutRepository();
            if (workoutRepository == null) return;

            // 1. Rehydrate encoded streams with independent per-stream fault isolation (REQ-STB-037.3)
            try {
                WorkoutSummariesDatabaseManager.EncodedStreams encodedStreams = workoutRepository.getEncodedStreams(workoutId);
                if (encodedStreams != null) {
                    List<LatLng> decodedLatLngs = Collections.emptyList();
                    if (encodedStreams.mapPolyline != null && !encodedStreams.mapPolyline.isEmpty()) {
                        try { decodedLatLngs = PolyUtil.decode(encodedStreams.mapPolyline); }
                        catch (Exception e) {
                            Log.w(TAG, "rehydrateLiveSession: Failed to decode mapPolyline for workout " + workoutId, e);
                            session.markPolylineRehydrateFailed();
                            recordRehydrateDiagnostic(ctx, workoutId, e, "Failed to decode mapPolyline during resume", true);
                        }
                    }
                    List<Double> decodedAltitudes = Collections.emptyList();
                    if (encodedStreams.altitudeStream != null && !encodedStreams.altitudeStream.isEmpty()) {
                        try { decodedAltitudes = NumericalEncodingUtils.INSTANCE.decodeDoubles(encodedStreams.altitudeStream); }
                        catch (Exception e) {
                            Log.w(TAG, "rehydrateLiveSession: Failed to decode altitudeStream for workout " + workoutId, e);
                            session.markAltitudeRehydrateFailed();
                            recordRehydrateDiagnostic(ctx, workoutId, e, "Failed to decode altitudeStream during resume", true);
                        }
                    }
                    List<Double> decodedDistances = Collections.emptyList();
                    if (encodedStreams.distanceStream != null && !encodedStreams.distanceStream.isEmpty()) {
                        try { decodedDistances = NumericalEncodingUtils.INSTANCE.decodeDoubles(encodedStreams.distanceStream); }
                        catch (Exception e) {
                            Log.w(TAG, "rehydrateLiveSession: Failed to decode distanceStream for workout " + workoutId, e);
                            session.markDistanceRehydrateFailed();
                            recordRehydrateDiagnostic(ctx, workoutId, e, "Failed to decode distanceStream during resume", true);
                        }
                    }
                    session.rehydrateStreams(decodedLatLngs, decodedAltitudes, decodedDistances);
                }
            } catch (Throwable t) {
                Log.e(TAG, "rehydrateLiveSession: Failed to load encoded streams for workoutId=" + workoutId, t);
                session.markPolylineRehydrateFailed();
                session.markAltitudeRehydrateFailed();
                session.markDistanceRehydrateFailed();
                recordRehydrateDiagnostic(ctx, workoutId, t, "Failed to load encoded streams during resume", true);
            }

            // 2. Rehydrate per-sensor extrema and running average sample counts (REQ-STB-037.3)
            try {
                List<WorkoutSummariesDatabaseManager.ExtremaRecord> extremaRecords =
                        workoutRepository.getExtremaForWorkouts(Collections.singletonList(workoutId));
                if (extremaRecords != null && !extremaRecords.isEmpty()) {
                    Map<SensorType, Double> minMap = new HashMap<>(), maxMap = new HashMap<>(), avgMap = new HashMap<>();
                    Map<SensorType, LatLng> minPosMap = new HashMap<>(), maxPosMap = new HashMap<>();
                    Map<SensorType, Integer> countMap = new HashMap<>();
                    Set<SensorType> sensorsWithExtrema = new HashSet<>();
                    LatLng persistedStartPos = null;
                    Double persistedStartLat = null, persistedStartLon = null;

                    for (WorkoutSummariesDatabaseManager.ExtremaRecord record : extremaRecords) {
                        if (record == null || record.sensorType == null || record.extremaType == null) continue;
                        if (record.extremaType == ExtremaType.START) {
                            if (record.position != null) persistedStartPos = record.position;
                            if (record.sensorType == SensorType.LATITUDE) persistedStartLat = record.value;
                            else if (record.sensorType == SensorType.LONGITUDE) persistedStartLon = record.value;
                            continue;
                        }
                        if (record.extremaType == ExtremaType.MIN) {
                            minMap.put(record.sensorType, record.value);
                            if (record.position != null) minPosMap.put(record.sensorType, record.position);
                            sensorsWithExtrema.add(record.sensorType);
                        } else if (record.extremaType == ExtremaType.MAX) {
                            maxMap.put(record.sensorType, record.value);
                            if (record.position != null) maxPosMap.put(record.sensorType, record.position);
                            sensorsWithExtrema.add(record.sensorType);
                        } else if (record.extremaType == ExtremaType.AVG) {
                            avgMap.put(record.sensorType, record.value);
                            if (record.count != null && record.count > 0) countMap.put(record.sensorType, record.count);
                            sensorsWithExtrema.add(record.sensorType);
                        }
                    }

                    if (session.getStartLatLng() == null) {
                        if (persistedStartPos != null) session.setStartLatLng(persistedStartPos);
                        else if (persistedStartLat != null && persistedStartLon != null) session.setStartLatLng(new LatLng(persistedStartLat, persistedStartLon));
                    }
                    for (SensorType sensorType : sensorsWithExtrema) {
                        Integer persistedCount = countMap.get(sensorType);
                        int sampleCount = (persistedCount != null && persistedCount > 0) ? persistedCount : (activeTimeSeconds > 0 ? activeTimeSeconds : 1);
                        session.rehydrateSensorStats(sensorType, minMap.get(sensorType), minPosMap.get(sensorType), maxMap.get(sensorType), maxPosMap.get(sensorType), avgMap.get(sensorType), sampleCount);
                    }
                    session.recordObservedSensorTypes(sensorsWithExtrema);
                }
            } catch (Throwable t) {
                Log.e(TAG, "rehydrateLiveSession: Failed to load extrema records for workoutId=" + workoutId, t);
                session.markExtremaRehydrateFailed();
                recordRehydrateDiagnostic(ctx, workoutId, t, "Failed to load extrema records during resume", true);
            }

            // Rehydrate previously persisted AccumulatedSensors entries so resumed workouts retain prior sensors (REQ-TRK-084.3)
            try {
                Set<SensorType> persistedObserved = workoutRepository.getAccumulatedSensorTypes(workoutId);
                if (persistedObserved != null && !persistedObserved.isEmpty()) session.recordObservedSensorTypes(persistedObserved);
            } catch (Throwable t) {
                Log.w(TAG, "rehydrateLiveSession: Could not rehydrate accumulated sensor types for workoutId=" + workoutId, t);
                recordRehydrateDiagnostic(ctx, workoutId, t, "Failed to rehydrate accumulated sensor types during resume", true);
            }
        } catch (Throwable t) {
            Log.e(TAG, "rehydrateLiveSession: Failed to rehydrate LiveWorkoutSession for workoutId=" + workoutId, t);
            session.markRehydrateFailed();
            recordRehydrateDiagnostic(ctx, workoutId, t, "Failed to rehydrate LiveWorkoutSession during resume", true);
        }
    }

    @VisibleForTesting
    @Nullable
    LiveWorkoutSession getLiveSession() {
        return mLiveSession;
    }

    @VisibleForTesting
    boolean isRehydrating() {
        return mIsRehydrating;
    }

    @VisibleForTesting
    long getWorkoutID() {
        return mWorkoutID;
    }

    @VisibleForTesting
    String getBaseFileName() {
        return mBaseFileName;
    }

    @VisibleForTesting
    String getSamplesTableName() {
        return mSamplesTableName;
    }

    @VisibleForTesting
    public ServiceConnection getBanalConnectionForTesting() {
        return mBanalConnection;
    }

    @VisibleForTesting
    int getTimeTotal_s() {
        return mTimeTotal_s;
    }

    @VisibleForTesting
    int getTimeActive_s() {
        return mTimeActive_s;
    }

    @VisibleForTesting
    double getDistanceTotal_m() {
        return mDistanceTotal_m;
    }

    /**
     * Returns the number of caught transient exceptions during the 1 Hz sampling loop ({@code REQ-TRK-027.1}, {@code ATT-3981}).
     */
    @VisibleForTesting
    int getSamplingErrorCount() {
        return mSamplingErrorCount.get();
    }

    /**
     * Finalizes and records the currently active lap at the conclusion of a workout session.
     *
     * <p>Functional Description: Queries {@link BANALService} for accumulated lap metrics
     * (lap number, lap time, and lap distance). If the lap metrics represent non-zero athletic effort,
     * it calculates the average lap speed and persists the lap record to {@link LapsDatabaseManager}.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002} and defect fix {@code ATT-896},
     * zero-duration/zero-distance phantom laps are strictly discarded to avoid persisting empty 0s splits
     * when a session is ended without active movement or immediately following a split. Additionally,
     * division by zero when calculating {@code lapSpeed} is safely guarded.
     */
    protected void createNewLap() {
        createNewLap(null);
    }

    protected void createNewLap(@Nullable BanalFinalizationSnapshot snapshot) {
        createNewLap(snapshot, mWorkoutID);
    }

    protected void createNewLap(@Nullable BanalFinalizationSnapshot snapshot, long workoutId) {
        createNewLap(snapshot, workoutId, mLiveSession, resolveFinalizationSessionContext());
    }

    private void createNewLap(
            @Nullable BanalFinalizationSnapshot snapshot,
            long workoutId,
            @Nullable LiveWorkoutSession liveSession,
            @NonNull TrackerSessionContext sessionContext) {
        if (DEBUG) Log.i(TAG, "createNewLap for workout " + workoutId);
        int prevLapNr, lapTime_s;
        double lapDistance;
        if (snapshot != null) {
            prevLapNr = snapshot.lapNr;
            lapTime_s = snapshot.lapTime_s;
            lapDistance = snapshot.lapDistance_m;
        } else {
            final BANALServiceComm banalService = mBanalService;
            if (banalService == null) {
                mCreateNewLapWhenConnectedToBanalService = true;
                return;
            }
            LapTelemetrySnapshot lap = LapTelemetryExtractor.extract(
                    banalService.getBestSensorData(SensorType.LAP_NR),
                    banalService.getBestSensorData(SensorType.TIME_LAP),
                    banalService.getBestSensorData(SensorType.DISTANCE_m_LAP), false);
            prevLapNr = lap.lapNr;
            lapTime_s = lap.lapTimeSeconds;
            lapDistance = lap.lapDistanceMeters;
        }
        // ATT-896 / REQ-TRK-002: Guard against saving zero-duration / zero-distance phantom laps
        if (lapTime_s <= 0 && lapDistance <= 0.0) {
            if (DEBUG) Log.i(TAG, "Discarding zero-duration/zero-distance lap in createNewLap");
            return;
        }
        double lapSpeed = (lapTime_s > 0) ? (lapDistance / lapTime_s) : 0.0;
        final TrackerSessionContext prev = mFinalizationSessionContext.get();
        mFinalizationSessionContext.set(sessionContext);
        try {
            sessionContext.getMultisportLapCoordinator().saveFinalLap(
                    getWorkoutRepository(), workoutId, prevLapNr, lapTime_s, lapDistance, lapSpeed,
                    (wId, nr, t, d, s) -> {
                        saveLap(wId, nr, t, d, s);
                        return kotlin.Unit.INSTANCE;
                    },
                    () -> liveSession != null ? liveSession.consumeLapRunningDynamics() : null);
        } finally {
            if (prev != null) {
                mFinalizationSessionContext.set(prev);
            } else {
                mFinalizationSessionContext.remove();
            }
        }
    }

    protected void saveLap(long lapNr, int lapTime, double lapDistance, double averageSpeed) {
        saveLap(mWorkoutID, lapNr, lapTime, lapDistance, averageSpeed);
        if (!mIsStopping) mBroadcastTracker.onDiscreteEdge(mWorkoutID);
    }

    protected void saveLap(long workoutId, long lapNr, int lapTime, double lapDistance, double averageSpeed) {
        if (DEBUG) Log.i(TAG, "saveLap: workoutId=" + workoutId + ", lapNr=" + lapNr + ", lapTime=" + lapTime + ", lapDistance=" + lapDistance + ", averageSpeed=" + averageSpeed);
        String timeStart = resolveFinalizationSessionContext().getMultisportLapCoordinator().consumeLapStartTimeUtc(lapTime); // REQ-TRK-090
        getWorkoutRepository().saveLap(workoutId, lapNr, timeStart, lapTime, lapDistance, averageSpeed, null, null);
    }

    /**
     *  get the 'best' sport type based on the available equipment and average speed.
     */
    protected long getSportTypeId() {
        final BANALServiceComm banalService = mBanalService;
        if (banalService != null) {
            long explicitUserSportId = banalService.getExplicitUserSelectedSportTypeId();
            if (explicitUserSportId > 0L) {
                return explicitUserSportId;
            }
            Set<Long> deviceIds = new HashSet<>(banalService.getDatabaseIdsOfActiveRemoteDevices());
            BSportType userSelectedSport = banalService.getUserSelectedBSportType();
            BSportType effectiveBSport = userSelectedSport != null ? userSelectedSport : banalService.getBSportType();
            EquipmentAndSportTypeDiscoveryManager discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(this);
            if (userSelectedSport != null) {
                return averageSpeedCalculateable()
                        ? discoveryManager.resolveSportTypeForLockedBaseSport(deviceIds, effectiveBSport, getAverageSpeed())
                        : discoveryManager.resolveSportTypeForLockedBaseSport(deviceIds, effectiveBSport);
            }
            return averageSpeedCalculateable()
                    ? discoveryManager.resolveSportType(deviceIds, effectiveBSport, getAverageSpeed())
                    : discoveryManager.resolveSportType(deviceIds, effectiveBSport);
        }

        return SportTypesRepository.getDefaultSportTypeId();
    }


    private void propagateResolvedBSportType(@Nullable BSportType bSport) {
        if (bSport == null) return;
        final BANALServiceComm banal = mBanalService;
        try {
            if (banal != null) {
                banal.setResolvedBSportType(bSport);
            } else {
                BANALService.updateActiveResolvedBSportType(bSport);
            }
        } catch (Throwable ignored) {
        }
    }

    // not necessary when resuming an already started workout
    protected long createNewWorkout() {

        if (DEBUG) Log.d(TAG, "createNewWorkout");

        final TrackerSessionContext ctx = resolveFinalizationSessionContext();
        final String baseFileName = ctx.getBaseFileName() != null ? ctx.getBaseFileName() : mBaseFileName;
        long sportTypeId = getSportTypeId();
        BSportType bSport = getSportTypesRepository().getBSportType(sportTypeId);
        propagateResolvedBSportType(bSport);
        try {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder.startActiveSession(
                    getApplicationContext(), baseFileName, mSessionEpochStartTimeMs, (int) sportTypeId);
        } catch (Throwable t) {
            Log.w(TAG, "Error starting PolarRawTelemetryRecorder: " + t.getMessage());
        }
        try {
            com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder.startActiveSession(
                    getApplicationContext(), baseFileName, sportTypeId, bSport != null ? bSport.ordinal() : -1);
        } catch (Throwable t) {
            Log.w(TAG, "Error starting SmartphoneRawTelemetryRecorder: " + t.getMessage());
        }
        try {
            com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder.startActiveSession(
                    getApplicationContext(), baseFileName, sportTypeId);
        } catch (Throwable t) {
            Log.w(TAG, "Error starting RadarRawTelemetryRecorder: " + t.getMessage());
        }
        try {
            com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles.syncActiveSessionSportMetadata(
                    sportTypeId, bSport);
        } catch (Throwable t) {
            Log.w(TAG, "Error syncing raw sidecar sport metadata: " + t.getMessage());
        }
        Boolean explicitIndoor = mExplicitIndoorOverride;
        boolean isIndoor = explicitIndoor != null ? explicitIndoor : false;
        if (explicitIndoor == null) {
            try {
                isIndoor = getSportTypesRepository().isIndoorSportType(sportTypeId);
            } catch (Throwable ignored) {
            }
        }
        if (mBanalService != null) {
            mBanalService.setIndoorMode(isIndoor);
        } else {
            BANALService.setStaticIndoorMode(isIndoor);
        }
        long workoutId = getWorkoutRepository().createNewTrackedWorkout(baseFileName, sportTypeId, bSport, isIndoor);
        if (workoutId > 0) {
            ctx.setCreatedWorkoutId(workoutId);
            if (mSessionContext == ctx) mWorkoutID = workoutId;
        }

        ExportManager exportManager = new ExportManager(this);
        exportManager.newWorkout(baseFileName);

        return workoutId;
    }


    protected void onSearchingFinished() {
        if (DEBUG) Log.d(TAG, "onSearchingFinished()");
        mSearching = false;
        final BANALServiceComm banalService = mBanalService;
        if (banalService == null) return;
        syncRadarLightCyclingState(banalService);
        enqueueSportMetadataSync(banalService, banalService.getGCDataString(), false, false, "Failed to update summaries DB on searching finished", "Skipped searching-finished sport update: ");
    }

    private void enqueueSportMetadataSync(@Nullable BANALServiceComm banalService, @Nullable String gcData, boolean updateIndoor, boolean coldStartOnly, @NonNull String errorMsg, @NonNull String skipPrefix) {
        mSampleClockSynchronizer.enqueueAfterInit(mTableInitializationFuture, mDbExecutor, () -> {
            try {
                if (mIsStopping || mWorkoutID <= 0) return;
                if (coldStartOnly && (banalService == null || banalService.isUserSportLocked())) return;
                long sportTypeId = getSportTypeId();
                BSportType bSport = getSportTypesRepository().getBSportType(sportTypeId);
                if (gcData != null || coldStartOnly) propagateResolvedBSportType(bSport);
                try {
                    com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles.syncActiveSessionSportMetadata(
                            sportTypeId, bSport);
                } catch (Throwable t) {
                    Log.w(TAG, "Error syncing raw sidecar sport metadata: " + t.getMessage());
                }
                Boolean trainerUpdate = null;
                if (updateIndoor && (!coldStartOnly || mExplicitIndoorOverride == null)) {
                    boolean isIndoor = false;
                    try {
                        isIndoor = getSportTypesRepository().isIndoorSportType(sportTypeId);
                    } catch (Throwable ignored) {
                    }
                    if (banalService != null) {
                        banalService.setIndoorMode(isIndoor);
                    } else {
                        BANALService.setStaticIndoorMode(isIndoor);
                    }
                    trainerUpdate = isIndoor;
                }
                syncRadarLightCyclingState(banalService);
                if (gcData != null) getWorkoutRepository().updateWorkoutSportAndGcData(mWorkoutID, sportTypeId, bSport, gcData);
                else getWorkoutRepository().updateWorkoutSport(mWorkoutID, sportTypeId, bSport, trainerUpdate);
                if (!mIsStopping && mWorkoutID > 0) mBroadcastTracker.onDiscreteEdge(mWorkoutID);
            } catch (Exception e) { Log.e(TAG, errorMsg, e); }
        }, ex -> Log.w(TAG, skipPrefix + ex.getMessage()));
    }

    private void onColdStartSportEstablished() {
        final BANALServiceComm banalService = mBanalService;
        if (banalService == null || mIsStopping || banalService.isUserSportLocked()) return;
        enqueueSportMetadataSync(banalService, null, true, true, "Failed to update cold-start sport type in summaries DB", "Skipped cold-start sport update: ");
    }

    private void onUserSelectedSportTypeChanged() {
        enqueueSportMetadataSync(mBanalService, null, true, false, "Failed to update sport type in summaries DB", "Skipped user sport-type update: ");
    }

    // TODO: the database entries should be correct even when this method is not called due to a crash
    // some stuff could be written earlier, others from the calling part (and then also executed when a crash is detected...), ...
    /**
     * Finalizes the active recording session and persists terminal summaries.
     *
     * <p>Functional Description: Closes out active laps, saves accumulated sensor types and
     * hardware metadata, marks the workout as finished in the summaries database, and dispatches
     * completion broadcasts.
     *
     * <p>Implementation Logic:
     * 1. Creates a final lap and persists active sensor devices and GC data.
     * 2. Sets {@link WorkoutSummaries#FINISHED} flag in {@link WorkoutSummaries#TABLE}.
     * 3. Finalizes live session auto-naming, triggers file export via {@link ExportManager}.
     * 4. Dispatches a system-level {@link #TRACKING_FINISHED_INTENT} with {@link #WORKOUT_ID} for app-level listeners.
     * 5. Dispatches {@link #WORKOUT_UPDATED_INTENT} and {@link #TRACKING_FINISHED_INTENT} containing {@link #WORKOUT_ID}
     *    via {@link LocalBroadcastManager} to notify internal data layers (e.g. {@code WorkoutRepository},
     *    {@code PeriodsRepository}, and {@code WorkoutClusterEngine}) for reactive period and cluster aggregation.
     */
    public void endWorkout() {
        endWorkout(null, mWorkoutID, mBaseFileName, mLiveSession);
    }

    public void endWorkout(@Nullable BanalFinalizationSnapshot snapshot) {
        endWorkout(snapshot, mWorkoutID, mBaseFileName, mLiveSession);
    }

    @NonNull
    private TrackerSessionContext resolveFinalizationSessionContext() {
        TrackerSessionContext threadCtx = mFinalizationSessionContext.get();
        return threadCtx != null ? threadCtx : mSessionContext;
    }

    public void endWorkout(
            @Nullable BanalFinalizationSnapshot snapshot,
            long workoutId,
            @Nullable String baseFileName,
            @Nullable LiveWorkoutSession liveSession) {
        endWorkout(snapshot, workoutId, baseFileName, liveSession, resolveFinalizationSessionContext());
    }

    void endWorkout(
            @Nullable BanalFinalizationSnapshot snapshot,
            long workoutId,
            @Nullable String baseFileName,
            @Nullable LiveWorkoutSession liveSession,
            @NonNull TrackerSessionContext sessionContext) {
        if (DEBUG) {
            Log.d(TAG, "endWorkout: workoutId=" + workoutId);
        }

        try {
            createNewLap(snapshot, workoutId, liveSession, sessionContext);
        } catch (Throwable t) {
            Log.e(TAG, "Error in createNewLap during endWorkout", t);
        }
        sessionContext.getMultisportLapCoordinator().reconcileWorkoutSamplesOnFinalization(getSafeContext(), baseFileName);

        final BANALServiceComm banalService = mBanalService;

        // store the ANT and BTLE Devices that were active during the workout
        if (DEBUG) Log.d(TAG, "storing active device list");
        try {
            Set<Long> activeDevices = new HashSet<>();
            if (snapshot != null && !snapshot.activeRemoteDeviceIds.isEmpty()) {
                activeDevices.addAll(snapshot.activeRemoteDeviceIds);
            } else if (banalService != null) {
                activeDevices.addAll(banalService.getDatabaseIdsOfActiveRemoteDevices());
            } else {
                activeDevices.addAll(sessionContext.getActiveSessionDeviceIds());
            }
            for (Long deviceDbId : activeDevices) {
                if (deviceDbId != null && deviceDbId >= 0) {
                    getDeviceDataRepository().recordActiveDevice(workoutId, deviceDbId);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error saving active devices during endWorkout", t);
        }

        // Persist remaining raw beat-to-beat RR intervals (REQ-PER-034.1, REQ-PER-034.2)
        try {
            if (workoutId > 0) {
                flushLiveRrQueueSync(workoutId, sessionContext);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error persisting workout RR intervals during endWorkout", t);
        }

        try {
            // 1. Critical state transition: commit FINISHED = 1 first in its own dedicated, minimal transaction (REQ-TRK-030.1)
            mPauseRecorder.onWorkoutStopped(getSafeContext(), workoutId, System.currentTimeMillis());
            try {
                WorkoutPostProcessingCoordinator.markPending(getSafeContext(), workoutId, baseFileName);
            } catch (Throwable t) {
                Log.w(TAG, "Non-fatal error persisting POST_PROCESSING_PENDING marker for workout " + workoutId, t);
            }
            try {
                getWorkoutRepository().markWorkoutFinishedBlocking(workoutId);
            } catch (Throwable t) {
                Log.e(TAG, "Error setting FINISHED=1 in summaries table during endWorkout", t);
            }

            // 2. Save the accumulated SensorTypes in an isolated block so failures cannot roll back FINISHED = 1
            // REQ-TRK-084.1: Persist live-observed non-null SensorTypes when liveSession is active;
            // retain snapshot/BANAL fallback when liveSession == null (REQ-TRK-035.3, TST-TRK-027.3).
            Set<SensorType> accumulatedSensors = (liveSession != null)
                    ? liveSession.getObservedSensorTypes()
                    : ((snapshot != null && !snapshot.accumulatedSensorTypes.isEmpty())
                            ? snapshot.accumulatedSensorTypes
                            : (banalService != null ? banalService.getAccumulatedSensorTypeSet() : null));
            if (accumulatedSensors != null) {
                try {
                    getWorkoutRepository().saveAccumulatedSensorTypes(workoutId, accumulatedSensors);
                } catch (Throwable t) {
                    Log.e(TAG, "Error saving accumulated sensor types during endWorkout", t);
                }
            }

            // 3. Update auxiliary summary metadata (GC_DATA, SPORT_ID, B_SPORT) in an isolated block
            // REQ-SEN-043.5: Derive GC_DATA strictly from liveSession observed non-null samples when active;
            // preserve snapshot/BANAL fallback when liveSession == null (REQ-TRK-035.3, TST-TRK-027.3).
            try {
                String gcData = (liveSession != null)
                        ? MySensorManager.buildGCDataString(accumulatedSensors)
                        : ((snapshot != null && snapshot.accumulatedGCDataString != null)
                                ? snapshot.accumulatedGCDataString
                                : (banalService != null ? banalService.getAccumulatedGCDataString() : null));

                long sportTypeId = (snapshot != null)
                        ? snapshot.sportTypeId
                        : (mBanalService != null ? getSportTypeId() : -1L);
                BSportType bSportType = (snapshot != null && snapshot.bSportType != BSportType.UNKNOWN)
                        ? snapshot.bSportType
                        : (sportTypeId > 0L ? getSportTypesRepository().getBSportType(sportTypeId) : BSportType.UNKNOWN);

                getWorkoutRepository().updateWorkoutAuxiliaryMetadata(workoutId, gcData, sportTypeId, bSportType);
            } catch (Throwable t) {
                Log.e(TAG, "Error updating auxiliary summary metadata during endWorkout", t);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error accessing WorkoutRepository during endWorkout", t);
        }

        final boolean h10Armed = PolarH10OfflineController.isRecordingArmed();
        MultisportTelemetryAnchor trimAnchor = null;
        try {
            Integer capturedGeneration = mFinalizationSessionGeneration.get();
            int effectiveGeneration = capturedGeneration != null
                    ? capturedGeneration
                    : (sessionContext.getSessionGeneration() > 0
                            ? sessionContext.getSessionGeneration() : mSessionGeneration.get());
            trimAnchor = VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor(
                    effectiveGeneration, workoutId);
        } catch (Throwable t) {
            Log.e(TAG, "Error consuming pending trim anchor for workout " + workoutId, t);
        }
        final boolean deferMetadataToPostTrim = trimAnchor != null;
        MilestoneAutoNamingManager.MilestoneCelebrationData celebrationData = null;
        try {
            // Finalize Live Session (Auto Name, Commute, Trainer deferred when Stop & Trim is armed; REQ-WKO-041.6)
            if (liveSession != null) {
                celebrationData = finalizeLiveSessionWithResult(
                        snapshot, workoutId, baseFileName, liveSession, h10Armed,
                        deferMetadataToPostTrim, sessionContext);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error finalizing live session during endWorkout", t);
        }

        syncFinalSportToRawSidecars(snapshot, workoutId);
        // ATT-10728 (REQ-TRK-109.1): Non-blocking detach of raw sidecars; GZIP drain/header rewrite & pruner run in Step 0 of WorkoutPostProcessingCoordinator.
        com.atrainingtracker.banalservice.devices.raw.RawSidecarFinalizationBatch detachedRawSidecars =
                com.atrainingtracker.banalservice.devices.raw.RawSidecarFinalizationBatch.detachAllActiveSessions();

        try {
            // ATT-9154 (REQ-TRK-091.1), ATT-8124 (REQ-TRK-093), ATT-9837 (REQ-WKO-041.2), ATT-9944 & ATT-10073 (REQ-WKO-041.6):
            // Enqueue post-processing (< 1 s) carrying trim anchor and untainted Tier-1/Tier-2 authoritative sport hints.
            BSportType banalSport = (snapshot != null)
                    ? snapshot.authoritativeBSportType
                    : (banalService != null && banalService.getAuthoritativeBSportType() != null
                            ? banalService.getAuthoritativeBSportType() : BSportType.UNKNOWN);
            BSportType userSelectedSport = (snapshot != null)
                    ? snapshot.userSelectedSportType
                    : (banalService != null ? banalService.getUserSelectedBSportType() : null);
            long userSelectedSportId = (snapshot != null)
                    ? snapshot.explicitUserSelectedSportTypeId
                    : (banalService != null ? banalService.getExplicitUserSelectedSportTypeId() : -1L);
            WorkoutPostProcessingCoordinator.enqueueFromEndWorkout(
                    getSafeContext(), workoutId, baseFileName, h10Armed, trimAnchor,
                    banalSport, userSelectedSport, userSelectedSportId, deferMetadataToPostTrim,
                    detachedRawSidecars);
        } catch (Throwable t) {
            Log.e(TAG, "Error enqueueing async post-workout processing for workout " + workoutId, t);
        } finally {
            try {
                // 1. Broadcast TRACKING_FINISHED_INTENT with WORKOUT_ID at system level
                Intent finishedIntent = new Intent(TRACKING_FINISHED_INTENT)
                        .setPackage(getPackageName())
                        .putExtra(WORKOUT_ID, workoutId);
                if (celebrationData != null) {
                    finishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_IS_FIRST_JUBILEE, true);
                    finishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_COUNT, celebrationData.getCount());
                    finishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_SPORT_NAME, celebrationData.getSportName());
                }
                sendBroadcast(finishedIntent);

                // 2. Broadcast TRACKING_FINISHED_INTENT via LocalBroadcastManager
                // for internal components (WorkoutRepository, etc.) to trigger reactive period & cluster updates (REQ-TRK-010, ATT-505)
                Intent localFinishedIntent = new Intent(TRACKING_FINISHED_INTENT)
                        .setPackage(getPackageName())
                        .putExtra(WORKOUT_ID, workoutId);
                if (celebrationData != null) {
                    localFinishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_IS_FIRST_JUBILEE, true);
                    localFinishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_COUNT, celebrationData.getCount());
                    localFinishedIntent.putExtra(MilestoneAutoNamingManager.EXTRA_MILESTONE_SPORT_NAME, celebrationData.getSportName());
                }
                LocalBroadcastManager.getInstance(this).sendBroadcast(localFinishedIntent);
            } catch (Throwable t) {
                Log.w(TAG, "Error broadcasting tracking finished intents during endWorkout", t);
            }
        }
    }

    private void syncRadarLightCyclingState(@Nullable final BANALServiceComm banalService) {
        try {
            RadarLightController.onActiveSportTypeChanged(
                    this,
                    RadarLightController.resolveIsCycling(banalService),
                    TrainingApplication.isPaused());
        } catch (Throwable ignored) {
        }
    }

    /** Continuously records active session remote devices into ActiveDevicesDbHelper (REQ-CON-007, ATT-3312). */
    private void updateActiveSessionDevices(@Nullable final BANALServiceComm banalService) {
        updateActiveSessionDevices(banalService, mSessionContext, mWorkoutID);
    }

    private void updateActiveSessionDevices(
            @Nullable final BANALServiceComm banalService,
            @NonNull final TrackerSessionContext sessionContext,
            final long workoutId) {
        if (banalService != null && workoutId > 0) {
            boolean newDeviceAdded = false;
            try {
                for (long deviceDbId : banalService.getDatabaseIdsOfActiveRemoteDevices()) {
                    if (deviceDbId >= 0 && sessionContext.getActiveSessionDeviceIds().add(deviceDbId)) {
                        if (DEBUG) Log.d(TAG, "New active session device detected: " + deviceDbId);
                        getDeviceDataRepository().recordActiveDevice(workoutId, deviceDbId);
                        newDeviceAdded = true;
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "Error updating active session devices", t);
            }
            if (newDeviceAdded) syncRadarLightCyclingState(banalService);
        }
    }

    @VisibleForTesting
    void sampleAndWriteToDb() {
        sampleAndWriteToDb(mBanalService);
    }

    @VisibleForTesting
    void sampleAndWriteToDb(@Nullable final BANALServiceComm banalService) {
        sampleAndWriteToDb(banalService, null);
    }

    @VisibleForTesting
    void sampleAndWriteToDb(@Nullable final BANALServiceComm banalService, @Nullable final ClockTickSnapshot clockSnapshot) {
        if (DEBUG) Log.d(TAG, "sampleAndWriteToDb()");

        if (mIsStopping || mIsResumingState || banalService == null) return;

        updateActiveSessionDevices(banalService);

        final NonCausalAutoPauseController.TickOutcome nonCausalOutcome = mNonCausalAutoPauseController.handleTickBeforeActiveSample(
                banalService, clockSnapshot, mNonCausalAutoPauseHost);
        if (nonCausalOutcome.getHandled()) return;
        final NonCausalAutoPauseController.PauseDebounceTickPlan debouncePlan = nonCausalOutcome.getDebouncePlan();
        final WorkoutPauseRecorder.TickSnapshot pauseSnap = nonCausalOutcome.getPauseSnapshot();

        boolean isCycling = RadarLightController.resolveIsCycling(banalService);
        if (isCycling && RadarLightController.isLightControlAvailable().getValue()) {
            SensorData<Number> speedData = banalService.getBestSensorData(SensorType.SPEED_mps);
            if (speedData != null && speedData.getValue() != null) {
                SmartBrakeLightDetector.onSpeedChanged(speedData.getValue().floatValue());
            }
        }

        final ContentValues samplingValues = new ContentValues();
        final ContentValues summaryValues = new ContentValues();
        final List<ExtremaUpdate> extremaUpdates = new java.util.ArrayList<>();
        final boolean updateAvgInDb = (mExtremaDbUpdateCounter >= EXTREMA_DB_UPDATE_INTERVAL);

        LatLng currentPosTemp = null;
        SensorData<Number> latData = banalService.getBestSensorData(SensorType.LATITUDE);
        SensorData<Number> lonData = banalService.getBestSensorData(SensorType.LONGITUDE);
        if (latData != null && lonData != null && latData.getValue() != null && lonData.getValue() != null) {
            if (SENSORS_TO_TRACK.contains(SensorType.LATITUDE) && SENSORS_TO_TRACK.contains(SensorType.LONGITUDE)) {
                currentPosTemp = new LatLng(latData.getValue().doubleValue(), lonData.getValue().doubleValue());
            }
        }
        final LatLng currentPos = currentPosTemp;
        if (currentPos != null) {
            com.atrainingtracker.banalservice.devices.radar.SmartRadarLightEngine.onLocationAndTimeChanged(
                    currentPos.latitude,
                    currentPos.longitude,
                    System.currentTimeMillis()
            );
        }

        // ATT-1447 / REQ-DAT-015: Record workout start location atomically on first valid GPS fix
        if (mStartType == StartType.START_NORMAL && !mWorkoutStartLocationRecorded && currentPos != null) {
            mWorkoutStartLocationRecorded = true;
            final LatLng startPos = currentPos;
            SensorData<Number> altData = banalService.getBestSensorData(SensorType.ALTITUDE);
            final Double startAlt = (altData != null && altData.getValue() != null) ? altData.getValue().doubleValue() : null;
            mSampleClockSynchronizer.enqueueAfterInit(mTableInitializationFuture, mDbExecutor,
                    () -> getKnownLocationsRepository().recordWorkoutStart(startPos, startAlt),
                    ex -> Log.w(TAG, "Skipped recordWorkoutStart due to init/shutdown failure: " + ex.getMessage()));
        }

        Map<String, SensorValueType> sensorName2Type = new HashMap<>();

        final TrackerSessionContext sampleSession = mSessionContext;
        final LiveWorkoutSession activeLiveSession = mLiveSession;
        // 1. Update LiveSession running statistics ONLY from authoritative best sensor telemetry (REQ-MAP-019, ATT-499, REQ-TRK-031.3)
        if (activeLiveSession != null && !mIsRehydrating) {
            final boolean suppressExtremaWrites = activeLiveSession.isExtremaRehydrateDegraded();
            for (SensorType sensorType : SENSORS_TO_TRACK) {
                SensorData<Number> bestData = banalService.getBestSensorData(sensorType);
                Double sampleValObj = (bestData != null && bestData.getValue() != null)
                        ? bestData.getValue().doubleValue()
                        : null;
                if (sensorType == SensorType.VERTICAL_RATIO) {
                    SensorData<Number> voData = banalService.getBestSensorData(SensorType.VERTICAL_OSCILLATION);
                    SensorData<Number> slData = banalService.getBestSensorData(SensorType.STEP_LENGTH);
                    sampleValObj = com.atrainingtracker.banalservice.sensor.RunningDynamicsMath.resolveVerticalRatioPct(
                            sampleValObj,
                            (voData != null && voData.getValue() != null) ? voData.getValue().doubleValue() : null,
                            (slData != null && slData.getValue() != null) ? slData.getValue().doubleValue() : null
                    );
                }
                if (sensorType == SensorType.PEDAL_POWER_BALANCE) {
                    SensorData<Number> pwrData = banalService.getBestSensorData(SensorType.POWER);
                    Double pwrVal = (pwrData != null && pwrData.getValue() != null) ? pwrData.getValue().doubleValue() : null;
                    if (!com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath.isValidActiveBalanceSample(sampleValObj, pwrVal, true)) continue;
                }
                if (sampleValObj == null) continue;
                double sampleVal = sampleValObj;
                if (sensorType == SensorType.LINE_DISTANCE_m && currentPos != null && activeLiveSession.getStartLatLng() != null) {
                    sampleVal = WorkoutClusterEngine.Companion.distanceBetween(activeLiveSession.getStartLatLng(), currentPos);
                }
                int changed = activeLiveSession.addSample(sensorType, sampleVal, currentPos);
                activeLiveSession.addLapRunningDynamicsSample(sensorType, sampleVal);
                if (changed != 0 && !suppressExtremaWrites) {
                    LiveWorkoutSession.RunningStats stats = activeLiveSession.getSensorStatsSnapshot(sensorType);
                    if (stats == null) continue;

                    if ((changed & LiveWorkoutSession.RunningStats.CHANGED_MIN) != 0) {
                        extremaUpdates.add(new ExtremaUpdate(sensorType, ExtremaType.MIN, stats.min, stats.minPos));
                    }
                    if ((changed & LiveWorkoutSession.RunningStats.CHANGED_MAX) != 0) {
                        extremaUpdates.add(new ExtremaUpdate(sensorType, ExtremaType.MAX, stats.max, stats.maxPos));
                    }
                    if ((changed & LiveWorkoutSession.RunningStats.CHANGED_AVG) != 0) {
                        // For Speed, we defer the average update until after the loop to use the 
                        // authoritative distance/time calculation (SCRUM-108)
                        if (sensorType != SensorType.SPEED_mps && updateAvgInDb) {
                            extremaUpdates.add(new ExtremaUpdate(sensorType, ExtremaType.AVG, stats.getAverage(), null, stats.getCount()));
                        }
                    }
                }
            }
        }

        // 2. Capture multi-sensor telemetry for raw samples database and session accumulators
        List<SensorData> allSensorDataList = banalService.getAllSensorData();
        Set<SensorType> canonicalSensorTypes = new HashSet<>();
        if (allSensorDataList != null) {
            for (SensorData<?> data : allSensorDataList) {
                if (data != null && data.getValue() != null && data.getDeviceName() == null) {
                    canonicalSensorTypes.add(data.getSensorType());
                }
            }
        }

        Double canonicalExplicitVr = null;
        Double canonicalVoCm = null;
        Double canonicalStepLengthM = null;
        if (allSensorDataList != null) {
            for (SensorData sensorDataObj : allSensorDataList) {
                SensorData<Number> sensorData = (SensorData<Number>) sensorDataObj;
                if (sensorData == null || sensorData.getValue() == null) continue;

                SensorType sensorType = sensorData.getSensorType();
                if (activeLiveSession != null && !mIsRehydrating
                        && sensorType != SensorType.SENSORS
                        && sensorType != SensorType.ACCUMULATED_SENSORS) {
                    activeLiveSession.recordObservedSensorType(sensorType);
                }

                String sensorName = sensorType.name();
                String deviceName = sensorData.getDeviceName();
                if (deviceName != null) {
                    if (deviceName.equals("gps") || deviceName.equals("network") || deviceName.equals("google_fused") || deviceName.equals("att_fused")) {
                        sensorName += "_" + deviceName;
                    } else {
                        sensorName = quoteSqlColumnIdentifier(sensorName + " (" + deviceName + ")");
                    }
                } else if (sensorType == SensorType.VERTICAL_RATIO) {
                    canonicalExplicitVr = sensorData.getValue().doubleValue();
                } else if (sensorType == SensorType.VERTICAL_OSCILLATION) {
                    canonicalVoCm = sensorData.getValue().doubleValue();
                } else if (sensorType == SensorType.STEP_LENGTH) {
                    canonicalStepLengthM = sensorData.getValue().doubleValue();
                }
                SensorValueType type = sensorType.getSensorValueType();
                sensorName2Type.put(sensorName, type);

                switch (type) {
                    case INTEGER -> samplingValues.put(sensorName, sensorData.getValue().intValue());
                    case DOUBLE -> samplingValues.put(sensorName, sensorData.getValue().doubleValue());
                    default -> samplingValues.put(sensorName, sensorData.getStringValue());
                }

                // REQ-TRK-041.2: Restrict session totals and summary updates to canonical proxy sensor (deviceName == null),
                // while permitting fallback if telemetry provides only a single named source for a sensor type
                boolean isCanonical = (deviceName == null) || !canonicalSensorTypes.contains(sensorType);
                if (isCanonical) {
                    switch (sensorType) {
                        case TIME_TOTAL -> {
                            mTimeTotal_s = sensorData.getValue().intValue();
                            summaryValues.put(WorkoutSummaries.TIME_TOTAL_s, mTimeTotal_s);
                        }
                        case TIME_ACTIVE -> {
                            mTimeActive_s = sensorData.getValue().intValue();
                            summaryValues.put(WorkoutSummaries.TIME_ACTIVE_s, mTimeActive_s);
                        }
                        case DISTANCE_m -> {
                            mDistanceTotal_m = sensorData.getValue().doubleValue();
                            summaryValues.put(WorkoutSummaries.DISTANCE_TOTAL_m, mDistanceTotal_m);
                        }
                        case CALORIES -> summaryValues.put(WorkoutSummaries.CALORIES, sensorData.getValue().intValue());
                        case LAP_NR -> summaryValues.put(WorkoutSummaries.LAPS, sensorData.getValue().intValue());
                        case ASCENT -> summaryValues.put(WorkoutSummaries.ASCENDING, sensorData.getValue().doubleValue());
                        case DESCENT -> summaryValues.put(WorkoutSummaries.DESCENDING, sensorData.getValue().doubleValue());
                    }
                    canonicalSensorTypes.add(sensorType);
                }
            }
        }

        // REQ-EXP-054.2: Derive 1-Hz VERTICAL_RATIO when explicit VR is absent or invalid
        if (!com.atrainingtracker.banalservice.sensor.RunningDynamicsMath.isValidVerticalRatioPct(canonicalExplicitVr)) {
            Double derivedVr = com.atrainingtracker.banalservice.sensor.RunningDynamicsMath.deriveVerticalRatioPct(canonicalVoCm, canonicalStepLengthM);
            if (derivedVr != null) {
                samplingValues.put(SensorType.VERTICAL_RATIO.name(), derivedVr);
                sensorName2Type.put(SensorType.VERTICAL_RATIO.name(), SensorValueType.DOUBLE);
                if (activeLiveSession != null && !mIsRehydrating) {
                    activeLiveSession.recordObservedSensorType(SensorType.VERTICAL_RATIO);
                }
            }
        }

        if (clockSnapshot != null || (allSensorDataList != null && !allSensorDataList.isEmpty())) {
            SampleClockSynchronizer.applyToSample(clockSnapshot, samplingValues, summaryValues, System.currentTimeMillis());
        }
        if (clockSnapshot != null) {
            mTimeTotal_s = clockSnapshot.getTimeTotalSeconds();
            mTimeActive_s = clockSnapshot.getTimeActiveSeconds();
        }

        if (averageSpeedCalculateable()) {
            double authoritativeAvgSpeed = getAverageSpeed();
            summaryValues.put(WorkoutSummaries.SPEED_AVERAGE_mps, authoritativeAvgSpeed);

            // Harmonize with Speed sensor average in Extrema Table (SCRUM-108)
            // We do this every sample to ensure UI consistency while tracking.
            if (activeLiveSession != null && !mIsRehydrating && updateAvgInDb
                    && !activeLiveSession.isExtremaRehydrateDegraded()) {
                LiveWorkoutSession.RunningStats speedStats = activeLiveSession.getSensorStatsSnapshot(SensorType.SPEED_mps);
                if (speedStats != null) {
                    extremaUpdates.add(new ExtremaUpdate(SensorType.SPEED_mps, ExtremaType.AVG, authoritativeAvgSpeed, null, speedStats.getCount()));
                }
            }
        }

        if (updateAvgInDb) {
            mExtremaDbUpdateCounter = 0;
        } else {
            mExtremaDbUpdateCounter++;
        }

        // Handle Streams (every 20s)
        final LiveWorkoutSession.StreamIncrement streamIncrement;
        if (activeLiveSession != null && !mIsRehydrating) {
            SensorData<Number> altData = banalService.getBestSensorData(SensorType.ALTITUDE);
            SensorData<Number> distData = banalService.getBestSensorData(SensorType.DISTANCE_m);
            Double alt = (altData != null && altData.getValue() != null) ? altData.getValue().doubleValue() : null;
            Double dist = (distData != null && distData.getValue() != null) ? distData.getValue().doubleValue() : null;
            LiveWorkoutSession.StreamIncrement rawIncrement = activeLiveSession.recordStreamPoint(currentPos, alt, dist);
            streamIncrement = activeLiveSession.isAnyStreamRehydrateDegraded() ? null : rawIncrement;
        } else {
            streamIncrement = null;
        }

        final Map<String, SensorValueType> finalSensorName2Type = sensorName2Type;
        final CompletableFuture<Void> initFuture = mTableInitializationFuture;
        final String capturedBaseFileName = mBaseFileName;

        // 2. Offload all DB work to the dedicated executor via FIFO non-blocking reactive barrier
        mSampleClockSynchronizer.enqueueAfterInit(initFuture, mDbExecutor, () -> {
            final boolean sameSession = (mSessionContext == sampleSession);
            final String sampleBaseFileName = capturedBaseFileName != null ? capturedBaseFileName
                    : (sampleSession.getBaseFileName() != null ? sampleSession.getBaseFileName() : (sameSession ? mBaseFileName : null));
            String resolvedTableName = sameSession ? mSamplesTableName : resolveSamplesTableNameSafely(sampleBaseFileName);
            if (resolvedTableName == null || resolvedTableName.trim().isEmpty() || "\"null\"".equalsIgnoreCase(resolvedTableName.trim())) {
                resolvedTableName = resolveSamplesTableNameSafely(sampleBaseFileName);
                if (resolvedTableName != null && sameSession) {
                    mSamplesTableName = resolvedTableName;
                }
            }
            final long workoutId = (sameSession && mWorkoutID > 0)
                    ? mWorkoutID : sampleSession.getCreatedWorkoutId();
            if (resolvedTableName == null) {
                logSampleInsertFailure("Cannot write workout sample: mSamplesTableName is invalid (" + resolvedTableName + ") for workoutId=" + workoutId + ", baseFileName=" + sampleBaseFileName, null, sampleSession, workoutId);
                return;
            }
            final String tableName = resolvedTableName;

            sampleSession.getMultisportLapCoordinator().enforceMonotonicLapNr(sampleBaseFileName, samplingValues, summaryValues);
            if (debouncePlan != null && debouncePlan.getCaptureSampleIdForEpisodeGen() > 0L) {
                mNonCausalAutoPauseController.recordDebounceStartSampleId(
                        debouncePlan.getCaptureSampleIdForEpisodeGen(),
                        getNonCausalAutoPauseSampleStore().queryMaxSampleId(sampleBaseFileName));
            }
            boolean sampleInserted = getWorkoutRepository().recordLiveSample(
                    sampleBaseFileName,
                    workoutId,
                    samplingValues,
                    summaryValues,
                    extremaUpdates,
                    streamIncrement,
                    finalSensorName2Type,
                    (msg, ex) -> logSampleInsertFailure(msg, ex, sampleSession, workoutId)
            );
            if (sampleInserted && debouncePlan != null && debouncePlan.getMarkInsertedForEpisodeGen() > 0L) {
                mNonCausalAutoPauseController.markDebounceRowInserted(debouncePlan.getMarkInsertedForEpisodeGen());
            }

            if (!sampleInserted) {
                int failureCount = mSampleInsertFailureCount.get();
                if (failureCount == 0 || shouldLogSampleInsertFailure(failureCount)) {
                    Log.w(TAG, "Sample insert failed for table " + tableName + " (sampleInsertFailureCount=" + failureCount + "); proceeding with decoupled summary update");
                }
            }

            mBroadcastTracker.onPauseStateTick(workoutId, false);
            mPauseRecorder.onTick(getSafeContext(), workoutId, false, pauseSnap);
        }, ex -> Log.e(TAG, "Sample write skipped due to initialization failure: " + ex.getMessage()));
    }

    private final NonCausalAutoPauseController.TickHost mNonCausalAutoPauseHost = new NonCausalAutoPauseController.TickHost() {
        @NonNull public Context getSafeContext() { return TrackerService.this.getSafeContext(); }
        @NonNull public TrackerSessionContext getSessionContext() { return mSessionContext; }
        @Nullable public String getBaseFileName() { return mBaseFileName; }
        public long getWorkoutId() { return mWorkoutID; }
        public boolean isStopping() { return mIsStopping; }
        public boolean isRehydrating() { return mIsRehydrating; }
        public int getTimeTotalSeconds() { return mTimeTotal_s; }
        public void setTimeTotalSeconds(int totalSec) { mTimeTotal_s = totalSec; }
        public int getTimeActiveSeconds() { return mTimeActive_s; }
        public void setTimeActiveSeconds(int activeSec) { mTimeActive_s = activeSec; }
        public double getDistanceTotalM() { return mDistanceTotal_m; }
        public void setDistanceTotalM(double distanceM) { mDistanceTotal_m = distanceM; }
        @Nullable public LiveWorkoutSession getLiveSession() { return mLiveSession; }
        @NonNull public java.util.Collection<SensorType> getSensorsToTrack() { return SENSORS_TO_TRACK; }
        @NonNull public AutoPauseConfig getAutoPauseConfig() { return TrackerService.this.getAutoPauseConfig(); }
        @NonNull public AutoPauseManager getAutoPauseManager() { return mAutoPauseManager; }
        @NonNull public AutoPauseBroadcastCoordinator getAutoPauseCoordinator() { return mAutoPauseCoordinator; }
        @NonNull public WorkoutPauseRecorder getPauseRecorder() { return mPauseRecorder; }
        @NonNull public NonCausalAutoPauseSampleStore getSampleStore() { return getNonCausalAutoPauseSampleStore(); }
        public void enqueueAfterInit(@NonNull Runnable task, @NonNull kotlin.jvm.functions.Function1<? super Throwable, kotlin.Unit> onFailure) {
            mSampleClockSynchronizer.enqueueAfterInit(mTableInitializationFuture, mDbExecutor, task, ex -> onFailure.invoke(ex));
        }
        public void updateWorkoutTotalTime(long workoutId, int timeTotal) { getWorkoutRepository().updateWorkoutTotalTime(workoutId, timeTotal); }
        public void onPauseStateTick(long workoutId, boolean isPaused) { mBroadcastTracker.onPauseStateTick(workoutId, isPaused); }
        public void sendAutoPauseBroadcast() {
            sendBroadcast(new Intent(TrainingApplication.REQUEST_PAUSE_TRACKING).putExtra(TrainingApplication.EXTRA_IS_AUTO_PAUSE, true).setPackage(getPackageName()));
        }
        public void sendAutoResumeBroadcast() {
            sendBroadcast(new Intent(TrainingApplication.REQUEST_RESUME_FROM_PAUSED).putExtra(TrainingApplication.EXTRA_IS_AUTO_RESUME, true).setPackage(getPackageName()));
        }
        public void onSampleInsertFailure(@NonNull String message, @Nullable Exception ex, @NonNull TrackerSessionContext session, long workoutId) {
            logSampleInsertFailure(message, ex, session, workoutId);
        }
    };

    private AutoPauseTransition evaluateAutoPauseTick(@Nullable final BANALServiceComm banalService) {
        return mNonCausalAutoPauseController.evaluateAutoPauseTick(banalService, getAutoPauseConfig(), mAutoPauseManager, mAutoPauseCoordinator, System.currentTimeMillis());
    }

    /**
     * Quotes a raw SQLite column identifier using SQL-standard double quotes ({@code "..."}) and
     * escapes any embedded double quote character by doubling it ({@code ""}).
     *
     * <p>Using SQL-standard double quotes preserves single quotes / apostrophes (e.g.,
     * {@code Rainer's HRM}), parentheses, spaces, and embedded double quotes inside both
     * {@link SQLiteDatabase#insertOrThrow} (via {@link ContentValues} keys) and
     * {@code ALTER TABLE ... ADD COLUMN} DDL statements ({@code REQ-TRK-029.1}, {@code ATT-3985}).
     *
     * @param rawColumnName the unquoted column name (e.g. {@code HR (Rainer's HRM)})
     * @return the safely double-quoted SQLite identifier (e.g. {@code "HR (Rainer's HRM)"})
     */
    @VisibleForTesting
    @NonNull
    public static String quoteSqlColumnIdentifier(@NonNull String rawColumnName) {
        return "\"" + rawColumnName.replace("\"", "\"\"") + "\"";
    }

    /**
     * Unquotes a SQLite column identifier key from {@link ContentValues} to recover the exact
     * unquoted column name stored in {@code sqlite_master} and returned by
     * {@link Cursor#getColumnNames()} ({@code REQ-TRK-029.1}, {@code ATT-3985}).
     *
     * <p>Unlike the legacy {@code key.replace("'", "")} implementation, this method strips only
     * outer SQL identifier delimiters ({@code "..."} or legacy {@code '...'}) and unescapes doubled
     * delimiter characters without removing internal apostrophes or quotes.
     *
     * @param sqlColumnIdentifier the potentially quoted SQLite identifier
     * @return the unquoted column name as stored in SQLite schema metadata
     */
    @VisibleForTesting
    @NonNull
    public static String unquoteSqlColumnIdentifier(@Nullable String sqlColumnIdentifier) {
        if (sqlColumnIdentifier == null) {
            return "";
        }
        if (sqlColumnIdentifier.length() >= 2
                && sqlColumnIdentifier.startsWith("\"")
                && sqlColumnIdentifier.endsWith("\"")) {
            return sqlColumnIdentifier.substring(1, sqlColumnIdentifier.length() - 1)
                    .replace("\"\"", "\"");
        }
        if (sqlColumnIdentifier.length() >= 2
                && sqlColumnIdentifier.startsWith("'")
                && sqlColumnIdentifier.endsWith("'")) {
            return sqlColumnIdentifier.substring(1, sqlColumnIdentifier.length() - 1)
                    .replace("''", "'");
        }
        return sqlColumnIdentifier;
    }

    /**
     * Retrieves the set of all column names currently present in the specified table
     * using {@code PRAGMA table_info}, bypassing Android SQLite prepared statement cache staleness
     * on Android <= 14 (API <= 34) ({@code REQ-TRK-051.1}, {@code ATT-4968}).
     *
     * <p>Ensures every cursor is wrapped in a try-with-resources block for leak safety.
     *
     * @param db the database to inspect
     * @param tableName the table name to inspect
     * @return a case-insensitive {@link Set} of column names present in the table
     */
    @VisibleForTesting
    public static Set<String> getTableColumnNames(@NonNull SQLiteDatabase db, @NonNull String tableName) {
        return SqliteSchemaUtils.getTableColumnNames(db, tableName);
    }

    /**
     * Determines whether a sample insertion failure with the given 1-based counter should be
     * emitted to logcat under the rate-limiting policy ({@code REQ-TRK-029.3}): log the initial
     * burst ({@code 1..SAMPLE_INSERT_FAILURE_INITIAL_BURST}) and every
     * {@code SAMPLE_INSERT_FAILURE_LOG_INTERVAL}-th failure thereafter.
     */
    @VisibleForTesting
    public static boolean shouldLogSampleInsertFailure(int failureCount) {
        return failureCount > 0
                && (failureCount <= SAMPLE_INSERT_FAILURE_INITIAL_BURST
                || failureCount % SAMPLE_INSERT_FAILURE_LOG_INTERVAL == 0);
    }

    @VisibleForTesting
    void logSampleInsertFailure(@NonNull String message, @Nullable Throwable cause) {
        logSampleInsertFailure(message, cause, mSessionContext, mWorkoutID);
    }

    private void logSampleInsertFailure(@NonNull String message, @Nullable Throwable cause, @NonNull TrackerSessionContext sessionContext, long workoutId) {
        int count = mSampleInsertFailureCount.incrementAndGet();
        if (shouldLogSampleInsertFailure(count)) {
            String formattedMessage = message + " (sampleInsertFailureCount=" + count + ")";
            if (cause != null) Log.e(TAG, formattedMessage, cause);
            else Log.e(TAG, formattedMessage);
        }
        WorkoutRecordingErrorCollector collector = sessionContext.getDiagnosticCollector();
        boolean shouldSync = collector.record(DiagnosticStage.SAMPLE_WRITE, cause, message);
        if (shouldSync && workoutId > 0) {
            String errorJson = collector.toJson();
            if (errorJson != null) {
                try { getWorkoutRepository().updateRecordingErrors(workoutId, errorJson); }
                catch (Throwable ignored) {}
            }
        }
    }

    /**
     * Checks whether a valid, finite average speed can be computed from active duration and distance
     * ({@code REQ-TRK-030.3}).
     *
     * @return {@code true} when {@code mTimeActive_s > 0} and {@code mDistanceTotal_m} is finite and non-negative.
     */
    protected boolean averageSpeedCalculateable() {
        return mTimeActive_s > 0 && Double.isFinite(mDistanceTotal_m) && mDistanceTotal_m >= 0.0;
    }

    /**
     * Returns the session average speed in meters per second, guarded against zero or negative
     * active duration and non-finite division results ({@code REQ-TRK-030.3}).
     *
     * @return finite average speed in m/s, or {@code 0.0} when active duration is {@code <= 0}.
     */
    protected double getAverageSpeed() {
        if (!averageSpeedCalculateable()) {
            return 0.0;
        }
        double speed = mDistanceTotal_m / mTimeActive_s;
        return Double.isFinite(speed) ? speed : 0.0;
    }

    /**
     * Finalizes the in-memory {@link LiveWorkoutSession} upon workout stop, persisting map polyline
     * and elevation/distance streams first, followed by extrema, physiology metrics, commute/trainer
     * heuristics, and identity/clustering/auto-naming in independently fault-isolated blocks
     * ({@code REQ-TRK-030.4}).
     */
    @VisibleForTesting
    protected void finalizeLiveSession() {
        finalizeLiveSession(null);
    }

    @VisibleForTesting
    protected void finalizeLiveSession(@Nullable BanalFinalizationSnapshot snapshot) {
        finalizeLiveSession(snapshot, mWorkoutID, mBaseFileName, mLiveSession);
    }

    @VisibleForTesting
    protected void finalizeLiveSession(
            @Nullable BanalFinalizationSnapshot snapshot,
            long workoutId,
            @Nullable String baseFileName,
            @Nullable LiveWorkoutSession liveSession) {
        finalizeLiveSession(snapshot, workoutId, baseFileName, liveSession, false);
    }

    @VisibleForTesting
    protected void finalizeLiveSession(@Nullable BanalFinalizationSnapshot snapshot, long workoutId, @Nullable String baseFileName, @Nullable LiveWorkoutSession liveSession, boolean deferHrPhysiologyToPostProcessing) {
        finalizeLiveSessionWithResult(snapshot, workoutId, baseFileName, liveSession, deferHrPhysiologyToPostProcessing, false, resolveFinalizationSessionContext());
    }

    @Nullable
    private MilestoneAutoNamingManager.MilestoneCelebrationData finalizeLiveSessionWithResult(@Nullable BanalFinalizationSnapshot snapshot, long workoutId, @Nullable String baseFileName, @Nullable LiveWorkoutSession liveSession, boolean deferHrPhysiologyToPostProcessing, boolean deferMetadataToPostTrim, @NonNull TrackerSessionContext sessionContext) {
        if (liveSession == null) return null;
        final double effectiveAvgSpeed = (snapshot != null) ? snapshot.avgSpeed : getAverageSpeed();
        final boolean effectiveAvgSpeedCalculable = (snapshot != null) ? snapshot.avgSpeedCalculable : averageSpeedCalculateable();
        final double effectiveDistanceTotal_m = (snapshot != null) ? snapshot.totalDistance_m : mDistanceTotal_m;
        final int effectiveTimeActive_s = (snapshot != null) ? snapshot.timeActive_s : mTimeActive_s;
        PostWorkoutFinalizer.FinalizationInput input = new PostWorkoutFinalizer.FinalizationInput(
                this, getWorkoutRepository(), this::getKnownLocationsRepository, mBanalService,
                sessionContext.getDiagnosticCollector(), snapshot, workoutId, baseFileName, liveSession,
                effectiveAvgSpeed, effectiveAvgSpeedCalculable, effectiveDistanceTotal_m, effectiveTimeActive_s,
                deferHrPhysiologyToPostProcessing, () -> new HashSet<>(sessionContext.getActiveSessionDeviceIds()),
                this::getSportTypeId, IMPORTANT_SENSOR_TYPES,
                wId -> {
                    guessCommuteAndTrainer(wId);
                    return kotlin.Unit.INSTANCE;
                }, DEBUG, deferMetadataToPostTrim);
        return PostWorkoutFinalizer.finalizeLiveSession(input);
    }

    @VisibleForTesting
    protected void guessCommuteAndTrainer() {
        guessCommuteAndTrainer(mWorkoutID);
    }

    @VisibleForTesting
    protected void guessCommuteAndTrainer(long workoutId) {
        PostWorkoutFinalizer.guessCommuteAndTrainer(getWorkoutRepository(), workoutId, DEBUG);
    }


    public enum StartType {START_NORMAL, RESUME_BY_USER, RESUME_AUTOMATICALLY, RESUME_SERVICE_RECREATION}

}
