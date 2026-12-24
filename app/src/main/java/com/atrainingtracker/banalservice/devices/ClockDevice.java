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
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.sensor.MyIntegerAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.TrainingApplication;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Authoritative single-source 1-Hz monotonic clock device driving session timers
 * ({@code TIME_TOTAL}, {@code TIME_ACTIVE}, {@code TIME_LAP}, {@code TIME_OF_DAY}),
 * {@link ClockTickSnapshot} listener handoff, and {@link BANALService#NEW_TIME_EVENT_INTENT}
 * broadcasts ({@code REQ-TRK-027.3}, {@code REQ-TRK-039.4}, {@code REQ-TRK-052}, {@code REQ-TRK-099.1}).
 */
public class ClockDevice extends MyDevice {
    private static final String TAG = "ClockDevice";
    private static final boolean DEBUG = BANALService.getDebug(false);
    private static final long DEEP_SLEEP_SUSPEND_THRESHOLD_MS = 2_000L;
    private static final long IDLE_WALL_REANCHOR_THRESHOLD_S = 2L;
    private static final long SLOW_LISTENER_WARN_THRESHOLD_MS = 250L;

    protected MyIntegerAccumulatorSensor mLapSensor;
    protected MyIntegerAccumulatorSensor mActiveTimeSensor_s;
    protected MyIntegerAccumulatorSensor mTotalTimeSensor_s;
    protected MyIntegerAccumulatorSensor mLapTimeSensor_s;
    protected MySensor<String> mTimeOfDaySensor;

    protected int mTotalTime;
    protected int mActiveTime;
    protected int mLapTime;
    protected int mLaps = BANALService.INIT_LAP_NR;

    private ScheduledExecutorService mClockExecutor;
    private ScheduledFuture<?> mClockTaskFuture;
    private boolean timerRunning = false;
    private final DateFormat df = SimpleDateFormat.getTimeInstance();
    /**
     * Pre-allocated Date instance mutated via {@link Date#setTime(long)} on every 1 Hz tick
     * to eliminate 1 Hz {@link java.util.Calendar#getInstance()} heap allocations (REQ-TRK-052).
     */
    private final Date mReusableDate = new Date();
    private final AtomicInteger mClockTimerErrorCount = new AtomicInteger(0);
    private final AtomicLong mTickSequence = new AtomicLong(0L);
    private final CopyOnWriteArrayList<ClockTickListener> mClockTickListeners = new CopyOnWriteArrayList<>();
    private final Object mTickStateLock = new Object();
    private long mLastTickWallSec = Long.MIN_VALUE;
    private long mAnchorSubSecondMs = 0L;
    private long mLastTickElapsedStateMs = Long.MIN_VALUE;
    private long mLastTickNanoMs = Long.MIN_VALUE;
    private volatile long mLastTickElapsedRealtimeMs = 0L;
    @Nullable
    private volatile ClockTickSnapshot mLatestClockTickSnapshot = null;

    public ClockDevice(Context context, MySensorManager mySensorManager) {
        this(context, mySensorManager, true);
    }

    @VisibleForTesting
    public ClockDevice(Context context, MySensorManager mySensorManager, boolean startTimerImmediately) {
        super(context, mySensorManager, DeviceType.CLOCK);
        if (DEBUG) Log.i(TAG, "begin of constructor: mLaps=" + mLaps);

        registerSensors();
        if (startTimerImmediately) {
            startTimer();
        } else {
            mLapSensor.newValue(mLaps);
        }
        if (DEBUG) Log.i(TAG, "end of constructor: mLaps=" + mLaps);
    }

    @Override
    public String getName() {
        return null;
    }

    @Override
    protected void addSensors() {
        mLapSensor = new MyIntegerAccumulatorSensor(this, SensorType.LAP_NR, false, BANALService.INIT_LAP_NR);
        mActiveTimeSensor_s = new MyIntegerAccumulatorSensor(this, SensorType.TIME_ACTIVE, true);
        mLapTimeSensor_s = new MyIntegerAccumulatorSensor(this, SensorType.TIME_LAP, true);
        mTotalTimeSensor_s = new MyIntegerAccumulatorSensor(this, SensorType.TIME_TOTAL, false);
        mTimeOfDaySensor = new MySensor<>(this, SensorType.TIME_OF_DAY);

        addSensor(mLapSensor);
        addSensor(mTotalTimeSensor_s);
        addSensor(mActiveTimeSensor_s);
        addSensor(mLapTimeSensor_s);
        addSensor(mTimeOfDaySensor);
    }

    /**
     * Registers a non-blocking 1-Hz tick listener idempotently ({@code REQ-TRK-099.2}).
     */
    public void addClockTickListener(@Nullable ClockTickListener listener) {
        if (listener != null) {
            mClockTickListeners.addIfAbsent(listener);
        }
    }

    /**
     * Removes a previously registered 1-Hz tick listener ({@code REQ-TRK-099.2}).
     */
    public void removeClockTickListener(@Nullable ClockTickListener listener) {
        if (listener != null) {
            mClockTickListeners.remove(listener);
        }
    }

    @Nullable
    public ClockTickSnapshot getLatestClockTickSnapshot() {
        return mLatestClockTickSnapshot;
    }

    @VisibleForTesting
    public int getClockTickListenerCountForTesting() {
        return mClockTickListeners.size();
    }

    @VisibleForTesting
    public boolean hasClockTickListenerForTesting(ClockTickListener listener) {
        return listener != null && mClockTickListeners.contains(listener);
    }

    @Override
    protected void onAccumulatorsReset() {
        super.onAccumulatorsReset();
        synchronized (mTickStateLock) {
            mLastTickWallSec = Long.MIN_VALUE;
            mAnchorSubSecondMs = 0L;
            mLastTickElapsedStateMs = Long.MIN_VALUE;
            mLastTickNanoMs = Long.MIN_VALUE;
        }
        mLatestClockTickSnapshot = null;
    }

    protected synchronized void startTimer() {
        mLapSensor.newValue(mLaps);

        if (!timerRunning) {
            mClockExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ClockDeviceTimer");
                thread.setDaemon(true);
                return thread;
            });
            mClockTaskFuture = mClockExecutor.scheduleAtFixedRate(
                    new ClockTimeTask(), 0L, 1000L, TimeUnit.MILLISECONDS);
            timerRunning = true;
        }
    }

    protected synchronized void stopTimer() {
        if (mClockTaskFuture != null) {
            mClockTaskFuture.cancel(false);
            mClockTaskFuture = null;
        }
        if (mClockExecutor != null) {
            mClockExecutor.shutdownNow();
            mClockExecutor = null;
        }
        timerRunning = false;
    }

    @VisibleForTesting
    public synchronized boolean isTimerRunningForTesting() {
        return timerRunning;
    }

    @Override
    public void shutDown() {
        stopTimer();
        mClockTickListeners.clear();
        super.shutDown();
    }

    @Override
    public void newLap() {
        if (DEBUG) Log.i(TAG, "newLap: increment " + mLaps + " to " + (mLaps + 1));

        mLapSensor.increment(1);
        mLapTimeSensor_s.reset();
    }

    /**
     * Atomically adjusts {@code TIME_ACTIVE} and {@code TIME_LAP} by {@code deltaSeconds}
     * (negative to rewind pause debounce, positive to backfill resume debounce), clamping each
     * to {@code >= 0} while leaving monotonic {@code TIME_TOTAL} strictly untouched
     * ({@code REQ-TRK-111.3}, {@code ATT-10895}).
     *
     * @param deltaSeconds Signed adjustment in seconds.
     * @return Two-element array {@code [newActiveTimeSeconds, newLapTimeSeconds]}.
     */
    public int[] adjustActiveAndLapTimeSeconds(int deltaSeconds) {
        int newActive = mActiveTimeSensor_s.adjustByClamped(deltaSeconds, 0);
        int newLap = mLapTimeSensor_s.adjustByClamped(deltaSeconds, 0);
        ClockTickSnapshot latest = mLatestClockTickSnapshot;
        if (latest != null) {
            mLatestClockTickSnapshot = new ClockTickSnapshot(
                    latest.getTickSequence(),
                    latest.getTimeTotalSeconds(),
                    newActive,
                    newLap,
                    latest.getLapNr(),
                    latest.getActiveAtTick(),
                    latest.getTimeOfDayFormatted(),
                    latest.getSampleUtcTimestamp(),
                    latest.getTickWallTimeMs(),
                    latest.getTickElapsedRealtimeMs()
            );
        }
        return new int[]{newActive, newLap};
    }

    /**
     * Returns the number of caught transient exceptions during the 1 Hz clock timer loop ({@code REQ-TRK-027.3}, {@code ATT-3981}).
     */
    @VisibleForTesting
    public int getClockTimerErrorCount() {
        return mClockTimerErrorCount.get();
    }

    @VisibleForTesting
    public static boolean shouldLogClockTimerError(int errorCount) {
        return errorCount > 0
                && (errorCount <= 3 || errorCount % 60 == 0);
    }

    @VisibleForTesting
    public static long getMonotonicTimeMs() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (Throwable t) {
            return System.nanoTime() / 1_000_000L;
        }
    }

    @VisibleForTesting
    protected long getWallTimeMs() {
        return System.currentTimeMillis();
    }

    @VisibleForTesting
    protected long getElapsedRealtimeForTickMs() {
        return getMonotonicTimeMs();
    }

    @VisibleForTesting
    protected long getMonotonicNanoMs() {
        return System.nanoTime() / 1_000_000L;
    }

    @VisibleForTesting
    public long getLastTickElapsedRealtimeMs() {
        return mLastTickElapsedRealtimeMs;
    }

    /**
     * Executes a single 1 Hz clock timer tick for unit testing ({@code REQ-TRK-027.3}, {@code ATT-3981}).
     */
    @VisibleForTesting
    public void runClockTickForTesting() {
        new ClockTimeTask().run();
    }

    /**
     * Computes a jitter-free, deep-sleep-aware wall-clock epoch in milliseconds for the current
     * 1-Hz tick under the pure in-memory leaf lock {@code mTickStateLock} ({@code REQ-TRK-099.1}).
     */
    private long computeTickWallTimeMs(long nowWallMs, long nowElapsedMs, long nowNanoMs, boolean inWorkout) {
        long rawWallSec = Math.floorDiv(nowWallMs, 1000L);
        synchronized (mTickStateLock) {
            if (mLastTickWallSec == Long.MIN_VALUE) {
                mLastTickWallSec = rawWallSec;
                mAnchorSubSecondMs = Math.floorMod(nowWallMs, 1000L);
                mLastTickElapsedStateMs = nowElapsedMs;
                mLastTickNanoMs = nowNanoMs;
                return nowWallMs;
            }

            long prevElapsedMs = mLastTickElapsedStateMs;
            long prevNanoMs = mLastTickNanoMs;
            mLastTickElapsedStateMs = nowElapsedMs;
            mLastTickNanoMs = nowNanoMs;

            long expectedSec = mLastTickWallSec + 1L;
            if (!inWorkout && Math.abs(rawWallSec - expectedSec) > IDLE_WALL_REANCHOR_THRESHOLD_S) {
                mLastTickWallSec = rawWallSec;
                mAnchorSubSecondMs = Math.floorMod(nowWallMs, 1000L);
                return nowWallMs;
            }

            long suspendGapMs = 0L;
            if (prevElapsedMs != Long.MIN_VALUE && prevNanoMs != Long.MIN_VALUE) {
                suspendGapMs = (nowElapsedMs - prevElapsedMs) - (nowNanoMs - prevNanoMs);
            }
            long wallStepSec = (suspendGapMs >= DEEP_SLEEP_SUSPEND_THRESHOLD_MS)
                    ? (1L + Math.round(suspendGapMs / 1000.0))
                    : 1L;
            mLastTickWallSec += wallStepSec;
            return mLastTickWallSec * 1000L + mAnchorSubSecondMs;
        }
    }

    private class ClockTimeTask implements Runnable {
        @Override
        public void run() {
            try {
                long nowElapsedMs = getElapsedRealtimeForTickMs();
                long nowNanoMs = getMonotonicNanoMs();
                long nowWallMs = getWallTimeMs();
                mLastTickElapsedRealtimeMs = nowElapsedMs;

                boolean isTracking = TrainingApplication.isTracking();
                boolean isPaused = TrainingApplication.isPaused();
                boolean isAutoPaused = TrainingApplication.isAutoPaused();
                boolean activeAtTick = isTracking && !isPaused && !isAutoPaused;

                // REQ-TRK-099.1: Tick-counted +1 s accumulators prevent dt=0/dt=2 phase skips on awake jitter
                // (scheduleAtFixedRate fires catch-up ticks; TrackerService holds a WakeLock during active tracking).
                mTotalTimeSensor_s.increment(1);
                if (activeAtTick) {
                    mActiveTimeSensor_s.increment(1, false);
                    mLapTimeSensor_s.increment(1, false);
                }

                long tickWallTimeMs = computeTickWallTimeMs(nowWallMs, nowElapsedMs, nowNanoMs, isTracking || isPaused);
                mReusableDate.setTime(tickWallTimeMs);
                String timeOfDay = df.format(mReusableDate);
                mTimeOfDaySensor.newValue(timeOfDay);

                String sampleUtcTimestamp = SampleUtcTimestampFormatter.formatUtcTimestamp(tickWallTimeMs);
                Integer totalVal = mTotalTimeSensor_s.getValue();
                Integer activeVal = mActiveTimeSensor_s.getValue();
                Integer lapTimeVal = mLapTimeSensor_s.getValue();
                Integer lapNrVal = mLapSensor.getValue();

                ClockTickSnapshot snapshot = new ClockTickSnapshot(
                        mTickSequence.incrementAndGet(),
                        totalVal != null ? totalVal : 0,
                        activeVal != null ? activeVal : 0,
                        lapTimeVal != null ? lapTimeVal : 0,
                        lapNrVal != null ? lapNrVal : BANALService.INIT_LAP_NR,
                        activeAtTick,
                        timeOfDay,
                        sampleUtcTimestamp,
                        tickWallTimeMs,
                        nowElapsedMs
                );
                mLatestClockTickSnapshot = snapshot;

                for (ClockTickListener listener : mClockTickListeners) {
                    long listenerStartMs = getMonotonicNanoMs();
                    try {
                        listener.onClockTick(snapshot);
                    } catch (Throwable listenerError) {
                        Log.w(TAG, "Error dispatching 1 Hz clock tick to listener; continuing", listenerError);
                    } finally {
                        long listenerDurationMs = getMonotonicNanoMs() - listenerStartMs;
                        if (listenerDurationMs >= SLOW_LISTENER_WARN_THRESHOLD_MS) {
                            Log.w(TAG, "Slow ClockTickListener (" + listener.getClass().getSimpleName()
                                    + ") blocked 1 Hz timer thread for " + listenerDurationMs + " ms");
                        }
                    }
                }

                if (DEBUG) Log.d(TAG, "sending new time event broadcast");
                if (mContext != null) {
                    mContext.sendBroadcast(new Intent(BANALService.NEW_TIME_EVENT_INTENT)
                            .setPackage(mContext.getPackageName()));
                }
            } catch (Throwable t) {
                int errorCount = mClockTimerErrorCount.incrementAndGet();
                if (shouldLogClockTimerError(errorCount)) {
                    Log.e(TAG, "Error during 1 Hz clock timer tick; continuing clock timer (error #" + errorCount + ")", t);
                }
            }
        }
    }
}
