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

package com.atrainingtracker.banalservice.devices.ant_plus;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.ProtocolType;
import com.atrainingtracker.banalservice.devices.RrBeatEvent;
import com.atrainingtracker.banalservice.devices.RrBeatListener;
import com.atrainingtracker.banalservice.devices.RrBeatNormalization;
import com.atrainingtracker.banalservice.devices.RrBeatSource;
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult;
import com.atrainingtracker.banalservice.devices.hrv.HrvTelemetryProvider;
import com.atrainingtracker.banalservice.devices.hrv.PerDeviceHrvController;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.dsi.ant.plugins.antplus.pcc.AntPlusHeartRatePcc;
import com.dsi.ant.plugins.antplus.pcc.AntPlusHeartRatePcc.DataState;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc;
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ANT+ Heart Rate Device.
 * Parses computed heart rate and beat-to-beat RR intervals with beat-count continuity guard (REQ-CON-027, ATT-3540)
 * and ANT+ Page 4 {@code previousHeartBeatEventTime} lossless single-packet RF drop ({@code deltaC == 2}) recovery
 * (REQ-SEN-046, ATT-10479).
 */
public class ANTHeartRateDevice extends MyANTDevice implements RrBeatSource, HrvTelemetryProvider {
    private static final boolean DEBUG = BANALService.getDebug(false);
    private static final String TAG = "ANTHeartRateDevice";
    private static final double EVENT_TIME_ROLLOVER_SEC = 64.0;
    private static final double PAGE4_SUM_TOLERANCE_MS = 2.0;
    private static final long UNSET_EST_TIMESTAMP = Long.MIN_VALUE;

    protected AntPlusHeartRatePcc hrPcc = null;
    protected MySensor<Number> mHeartRateSensor;
    protected volatile MySensor<Integer> mRrIntervalSensor = null;
    private final PerDeviceHrvController mPerDeviceHrvController;

    private final List<RrBeatListener> mRrBeatListeners = new CopyOnWriteArrayList<>();
    private final Object mRrStateLock = new Object();
    private long mPrevHeartBeatCount = -1L;
    private BigDecimal mPrevHeartBeatEventTime = null;
    private double mLastBeatTimestampMs = 0.0;
    private double mLastNormalRrMs = RrBeatNormalization.DEFAULT_REFERENCE_RR_MS;

    // ANT+ Page 4 (previousHeartBeatEventTime) state guarded by mRrStateLock (REQ-SEN-046)
    private long mLastPage4EstTimestamp = UNSET_EST_TIMESTAMP;
    private BigDecimal mLastPage4PrevEventTime = null;
    private long mLastHrEstTimestamp = UNSET_EST_TIMESTAMP;
    private boolean mPage4SeenAfterHr = false;
    private PendingDelta2Packet mPendingDelta2 = null;

    private static final class PendingDelta2Packet {
        final long estTimestamp;
        final BigDecimal prevEventTime;
        final long currHeartBeatCount;
        final BigDecimal currEventTime;
        final double totalDeltaSec;
        final double totalDeltaMs;
        final long packetArrivalUtcMs;

        PendingDelta2Packet(long estTimestamp, BigDecimal prevEventTime, long currHeartBeatCount,
                            BigDecimal currEventTime, double totalDeltaSec, double totalDeltaMs,
                            long packetArrivalUtcMs) {
            this.estTimestamp = estTimestamp;
            this.prevEventTime = prevEventTime;
            this.currHeartBeatCount = currHeartBeatCount;
            this.currEventTime = currEventTime;
            this.totalDeltaSec = totalDeltaSec;
            this.totalDeltaMs = totalDeltaMs;
            this.packetArrivalUtcMs = packetArrivalUtcMs;
        }
    }

    /**
     * Constructor
     */
    public ANTHeartRateDevice(Context context, MySensorManager mySensorManager, long deviceID, int antDeviceNumber) {
        super(context, mySensorManager, DeviceType.HRM, deviceID, antDeviceNumber);
        mPerDeviceHrvController = createPerDeviceHrvController();
        if (DEBUG) {
            Log.d(TAG, "creating HR device");
        }
    }

    protected PerDeviceHrvController createPerDeviceHrvController() {
        return new PerDeviceHrvController(mContext, this, createHrvHostCallbacks());
    }

    protected final PerDeviceHrvController.HostCallbacks createHrvHostCallbacks() {
        return new PerDeviceHrvController.HostCallbacks() {
            @Override
            @SuppressWarnings({"unchecked", "rawtypes"})
            public void addAndRegisterSensors(@NonNull List<MySensor<?>> sensors) {
                if (mMySensorManager != null) {
                    ANTHeartRateDevice.this.addAndRegisterSensors(new ArrayList<MySensor>(sensors));
                } else {
                    for (MySensor<?> sensor : sensors) {
                        addSensor(sensor);
                        sensor.activateSensor();
                    }
                    notifySensorsChanged();
                }
            }

            @Override
            public void unregisterSensor(@NonNull MySensor<?> sensor) {
                if (mMySensorManager != null) {
                    mMySensorManager.unregisterSensor(sensor);
                }
            }

            @Override
            public void removeSensor(@NonNull SensorType sensorType) {
                ANTHeartRateDevice.this.removeSensor(sensorType);
            }
        };
    }

    @VisibleForTesting
    public PerDeviceHrvController getPerDeviceHrvController() {
        return mPerDeviceHrvController;
    }

    @NonNull
    @Override
    public HrvSignalQualityResult getSignalQualityResult() {
        return mPerDeviceHrvController.getSignalQualityResult();
    }

    @Nullable
    @Override
    public Double getLatestArtifactRatePercent() {
        return mPerDeviceHrvController.getLatestArtifactRatePercent();
    }

    @Override
    protected void addSensors() {
        mHeartRateSensor = new MySensor<>(this, SensorType.HR);
        addSensor(mHeartRateSensor);
    }

    public MySensor<Number> getHeartRateSensor() {
        return mHeartRateSensor;
    }

    @Nullable
    public MySensor<Integer> getRrIntervalSensor() {
        return mRrIntervalSensor;
    }

    @Override
    public void addRrBeatListener(RrBeatListener listener) {
        if (listener != null && !mRrBeatListeners.contains(listener)) {
            mRrBeatListeners.add(listener);
        }
    }

    @Override
    public void removeRrBeatListener(RrBeatListener listener) {
        if (listener != null) {
            mRrBeatListeners.remove(listener);
        }
    }

    protected void dispatchRrBeat(RrBeatEvent event) {
        if (mPerDeviceHrvController != null) {
            mPerDeviceHrvController.onRrBeat(event);
        }
        for (RrBeatListener listener : mRrBeatListeners) {
            try {
                listener.onRrBeat(event);
            } catch (Exception e) {
                Log.e(TAG, "Error in RrBeatListener callback", e);
            }
        }
    }

    @Override
    protected PccReleaseHandle requestAccess() {
        if (DEBUG) {
            Log.d(TAG, "requestAccess(" + getANTDeviceNumber() + ")");
        }

        return AntPlusHeartRatePcc.requestAccess(mContext, getANTDeviceNumber(), 0, new MyResultReceiver<AntPlusHeartRatePcc>(), new MyDeviceStateChangeReceiver());
    }

    @Override
    protected void setSpecificPcc(AntPluginPcc antPluginPcc) {
        hrPcc = (AntPlusHeartRatePcc) antPluginPcc;
    }

    @Override
    protected void subscribeSpecificEvents() {
        if (hrPcc != null) {
            hrPcc.subscribePage4AddtDataEvent((estTimestamp, eventFlags, manufacturerSpecificByte, previousHeartBeatEventTime) ->
                    parsePage4AddtData(estTimestamp, previousHeartBeatEventTime));
            hrPcc.subscribeHeartRateDataEvent((estTimestamp, eventFlags, computedHeartRate, heartBeatCount, heartBeatEventTime, dataState) ->
                    parseHeartRateData(estTimestamp, computedHeartRate, heartBeatCount, heartBeatEventTime, dataState));
        }
    }

    /**
     * Converts ANT+ PCC estTimestamp (monotonic SystemClock.elapsedRealtime ms since boot)
     * to UTC Unix epoch milliseconds (System.currentTimeMillis()).
     */
    public long convertEstTimestampToUtcEpochMs(long estTimestamp) {
        if (estTimestamp <= 0L) {
            return System.currentTimeMillis();
        }
        if (estTimestamp >= 1_000_000_000_000L) {
            return estTimestamp;
        }
        try {
            long elapsedBoot = SystemClock.elapsedRealtime();
            if (elapsedBoot > 0L) {
                long epochOffset = System.currentTimeMillis() - elapsedBoot;
                return epochOffset + estTimestamp;
            }
        } catch (Throwable t) {
            // Graceful fallback for unmocked pure JVM tests
        }
        return System.currentTimeMillis();
    }

    /**
     * Processes incoming ANT+ HRM Page 4 additional data carrying {@code previousHeartBeatEventTime}.
     * Correlates by exact {@code estTimestamp} in both {@code Page4 -> HR} and {@code HR -> Page4}
     * callback orders to losslessly recover single dropped RF packets ({@code deltaC == 2}) (REQ-SEN-046).
     */
    public void parsePage4AddtData(long estTimestamp, @Nullable BigDecimal previousHeartBeatEventTime) {
        List<RrBeatEvent> eventsToEmit = null;
        Integer rrSensorUpdate = null;

        synchronized (mRrStateLock) {
            if (mLastPage4EstTimestamp != UNSET_EST_TIMESTAMP && estTimestamp < mLastPage4EstTimestamp) {
                return;
            }
            if (mPendingDelta2 != null) {
                if (estTimestamp < mPendingDelta2.estTimestamp) {
                    return;
                }
                if (estTimestamp == mPendingDelta2.estTimestamp) {
                    PendingDelta2Packet pending = mPendingDelta2;
                    mPendingDelta2 = null;
                    mPage4SeenAfterHr = true;
                    mLastPage4EstTimestamp = estTimestamp;
                    mLastPage4PrevEventTime = null;
                    eventsToEmit = new ArrayList<>(2);
                    rrSensorUpdate = resolveDelta2Locked(pending, previousHeartBeatEventTime, eventsToEmit);
                } else {
                    PendingDelta2Packet pending = mPendingDelta2;
                    mPendingDelta2 = null;
                    eventsToEmit = new ArrayList<>(1);
                    eventsToEmit.add(buildDelta2GapEventLocked(pending));
                    if (previousHeartBeatEventTime != null) {
                        mLastPage4EstTimestamp = estTimestamp;
                        mLastPage4PrevEventTime = previousHeartBeatEventTime;
                    }
                }
            } else {
                if (mLastHrEstTimestamp != UNSET_EST_TIMESTAMP && estTimestamp == mLastHrEstTimestamp) {
                    mPage4SeenAfterHr = true;
                }
                if (previousHeartBeatEventTime != null) {
                    mLastPage4EstTimestamp = estTimestamp;
                    mLastPage4PrevEventTime = previousHeartBeatEventTime;
                }
            }
        }

        dispatchRecoveredUpdatesOutsideLock(rrSensorUpdate, eventsToEmit);
    }

    /**
     * Processes incoming ANT+ heart rate and beat timing data.
     * Enforces beat-count continuity ({@code deltaC == 1}), lossless Page 4 recovery for single-packet RF drops
     * ({@code deltaC == 2}, REQ-SEN-046), and {@code ARTIFACT_GAP} flagging for unrecovered or multi-beat loss.
     */
    public void parseHeartRateData(long estTimestamp,
                                   int computedHeartRate,
                                   long heartBeatCount,
                                   BigDecimal heartBeatEventTime,
                                   DataState dataState) {
        if (DEBUG) {
            Log.d(TAG, "got new HR value: " + computedHeartRate);
        }

        boolean updateHr = false;
        Integer hrValue = null;
        Integer rrSensorUpdate = null;
        List<RrBeatEvent> eventsToEmit = null;

        synchronized (mRrStateLock) {
            if (dataState == DataState.LIVE_DATA) {
                updateHr = true;
                hrValue = computedHeartRate;
            } else if (dataState == DataState.ZERO_DETECTED) {
                updateHr = true;
                hrValue = null;
                resetBeatAndPage4StateLocked();
            } else {
                return;
            }

            if (dataState == DataState.LIVE_DATA && heartBeatEventTime != null) {
                long packetArrivalUtcMs = convertEstTimestampToUtcEpochMs(estTimestamp);

                if (mPrevHeartBeatCount == -1L) {
                    // Baseline reference packet
                    mPrevHeartBeatCount = heartBeatCount;
                    mPrevHeartBeatEventTime = heartBeatEventTime;
                    mLastBeatTimestampMs = packetArrivalUtcMs;
                    mLastHrEstTimestamp = estTimestamp;
                } else if (mLastBeatTimestampMs > 0.0 && (packetArrivalUtcMs - mLastBeatTimestampMs) > 64_000L) {
                    // Guard against dropout / strap disconnect > 64s (discard any parked Page 4 pending slot first)
                    clearPage4StateLocked();
                    mPrevHeartBeatCount = heartBeatCount;
                    mPrevHeartBeatEventTime = heartBeatEventTime;
                    mLastBeatTimestampMs = packetArrivalUtcMs;
                    mLastHrEstTimestamp = estTimestamp;
                } else {
                    // Unconditionally flush any previously parked deltaC == 2 packet before processing this HR callback
                    if (mPendingDelta2 != null) {
                        PendingDelta2Packet pending = mPendingDelta2;
                        mPendingDelta2 = null;
                        eventsToEmit = new ArrayList<>(3);
                        eventsToEmit.add(buildDelta2GapEventLocked(pending));
                    }

                    mLastHrEstTimestamp = estTimestamp;

                    long deltaC = (heartBeatCount - mPrevHeartBeatCount) & 0xFFL;
                    if (deltaC != 0L) {
                        BigDecimal prevEventTime = mPrevHeartBeatEventTime;
                        double totalDeltaSec = heartBeatEventTime.subtract(prevEventTime).doubleValue();
                        if (totalDeltaSec < 0.0) {
                            // 16-bit 64s event time rollover
                            totalDeltaSec += EVENT_TIME_ROLLOVER_SEC;
                        }
                        double totalDeltaMs = totalDeltaSec * 1000.0;

                        mPrevHeartBeatCount = heartBeatCount;
                        mPrevHeartBeatEventTime = heartBeatEventTime;

                        if (eventsToEmit == null) {
                            eventsToEmit = new ArrayList<>(2);
                        }

                        if (deltaC == 1L) {
                            rrSensorUpdate = processSingleBeatLocked(totalDeltaMs, heartBeatCount, packetArrivalUtcMs, eventsToEmit);
                        } else if (deltaC == 2L) {
                            PendingDelta2Packet packet = new PendingDelta2Packet(
                                    estTimestamp, prevEventTime, heartBeatCount, heartBeatEventTime,
                                    totalDeltaSec, totalDeltaMs, packetArrivalUtcMs);
                            if (mLastPage4EstTimestamp == estTimestamp && mLastPage4PrevEventTime != null) {
                                BigDecimal matchedPrevTime = mLastPage4PrevEventTime;
                                mLastPage4PrevEventTime = null;
                                rrSensorUpdate = resolveDelta2Locked(packet, matchedPrevTime, eventsToEmit);
                            } else if (mPage4SeenAfterHr) {
                                mPendingDelta2 = packet;
                            } else {
                                eventsToEmit.add(buildDelta2GapEventLocked(packet));
                            }
                        } else {
                            eventsToEmit.add(buildMultiBeatGapEventLocked(deltaC, totalDeltaMs, heartBeatCount, packetArrivalUtcMs));
                        }
                    }
                }
            }
        }

        if (updateHr && mHeartRateSensor != null) {
            mHeartRateSensor.newValue(hrValue);
        }
        dispatchRecoveredUpdatesOutsideLock(rrSensorUpdate, eventsToEmit);
    }

    private static double positiveMod64Sec(double diffSec) {
        double mod = diffSec % EVENT_TIME_ROLLOVER_SEC;
        return mod < 0.0 ? mod + EVENT_TIME_ROLLOVER_SEC : mod;
    }

    private Integer processSingleBeatLocked(double rrMs, long heartBeatCount,
                                            long packetArrivalUtcMs, List<RrBeatEvent> outEvents) {
        double candidateTimestampMs = mLastBeatTimestampMs + rrMs;
        long beatTimestampMs;
        if (Math.abs(packetArrivalUtcMs - candidateTimestampMs) > RrBeatNormalization.DRIFT_THRESHOLD_MS) {
            beatTimestampMs = Math.max(packetArrivalUtcMs, Math.round(mLastBeatTimestampMs));
            mLastBeatTimestampMs = beatTimestampMs;
        } else {
            double monotonicTs = Math.max(candidateTimestampMs, mLastBeatTimestampMs);
            beatTimestampMs = Math.round(monotonicTs);
            mLastBeatTimestampMs = monotonicTs;
        }
        outEvents.add(buildPhysiologicallyCheckedBeatLocked(beatTimestampMs, rrMs, heartBeatCount));
        return (int) Math.round(rrMs);
    }

    @Nullable
    private Integer resolveDelta2Locked(PendingDelta2Packet packet, @Nullable BigDecimal page4PrevEventTime,
                                        List<RrBeatEvent> outEvents) {
        if (page4PrevEventTime == null || !Double.isFinite(packet.totalDeltaSec)
                || packet.totalDeltaSec <= 0.0 || packet.totalDeltaSec >= EVENT_TIME_ROLLOVER_SEC) {
            outEvents.add(buildDelta2GapEventLocked(packet));
            return null;
        }

        double rrPrevMs = positiveMod64Sec(page4PrevEventTime.subtract(packet.prevEventTime).doubleValue()) * 1000.0;
        double rrCurrMs = positiveMod64Sec(packet.currEventTime.subtract(page4PrevEventTime).doubleValue()) * 1000.0;
        if (!Double.isFinite(rrPrevMs) || !Double.isFinite(rrCurrMs)
                || rrPrevMs <= 0.0 || rrCurrMs <= 0.0
                || rrPrevMs >= EVENT_TIME_ROLLOVER_SEC * 1000.0
                || rrCurrMs >= EVENT_TIME_ROLLOVER_SEC * 1000.0
                || Math.abs((rrPrevMs + rrCurrMs) - packet.totalDeltaMs) > PAGE4_SUM_TOLERANCE_MS) {
            outEvents.add(buildDelta2GapEventLocked(packet));
            return null;
        }

        double candidateCurrTs = mLastBeatTimestampMs + rrPrevMs + rrCurrMs;
        double tsPrev;
        double tsCurr;
        if (Math.abs(packet.packetArrivalUtcMs - candidateCurrTs) > RrBeatNormalization.DRIFT_THRESHOLD_MS) {
            tsCurr = Math.max(packet.packetArrivalUtcMs, mLastBeatTimestampMs);
            tsPrev = Math.max(tsCurr - rrCurrMs, mLastBeatTimestampMs);
            tsCurr = Math.max(tsCurr, tsPrev);
        } else {
            tsPrev = Math.max(mLastBeatTimestampMs + rrPrevMs, mLastBeatTimestampMs);
            tsCurr = Math.max(tsPrev + rrCurrMs, tsPrev);
        }
        mLastBeatTimestampMs = tsCurr;

        outEvents.add(buildPhysiologicallyCheckedBeatLocked(Math.round(tsPrev), rrPrevMs, packet.currHeartBeatCount - 1L));
        RrBeatEvent currEvent = buildPhysiologicallyCheckedBeatLocked(Math.round(tsCurr), rrCurrMs, packet.currHeartBeatCount);
        outEvents.add(currEvent);
        return currEvent.getArtifactFlag() == RrBeatEvent.ARTIFACT_NORMAL ? (int) Math.round(rrCurrMs) : null;
    }

    private RrBeatEvent buildPhysiologicallyCheckedBeatLocked(long beatTimestampMs, double rrMs, long beatCount) {
        int gapBeats = 0;
        int artifactFlag = RrBeatEvent.ARTIFACT_NORMAL;
        if (RrBeatNormalization.isOutOfPhysiologicalRange(rrMs)) {
            artifactFlag = RrBeatEvent.ARTIFACT_GAP;
            gapBeats = RrBeatNormalization.estimatePhysiologicalGapBeats(rrMs, mLastNormalRrMs);
        } else {
            mLastNormalRrMs = rrMs;
        }
        return new RrBeatEvent(beatTimestampMs, rrMs, (int) (beatCount & 0xFFL), ProtocolType.ANT_PLUS, gapBeats, artifactFlag);
    }

    private RrBeatEvent buildDelta2GapEventLocked(PendingDelta2Packet packet) {
        return buildMultiBeatGapEventLocked(2L, packet.totalDeltaMs, packet.currHeartBeatCount, packet.packetArrivalUtcMs);
    }

    private RrBeatEvent buildMultiBeatGapEventLocked(long deltaC, double totalDeltaMs,
                                                     long heartBeatCount, long packetArrivalUtcMs) {
        int gapBeats = (int) (deltaC - 1L);
        double avgRrMs = (totalDeltaMs > 0.0 && deltaC > 0L) ? (totalDeltaMs / deltaC) : 1000.0;
        long beatTimestampMs = Math.max(packetArrivalUtcMs, Math.round(mLastBeatTimestampMs));
        mLastBeatTimestampMs = beatTimestampMs;
        // Do NOT emit summed delta to mRrIntervalSensor (prevents false bradycardia spike)
        return new RrBeatEvent(beatTimestampMs, avgRrMs, (int) (heartBeatCount & 0xFFL),
                ProtocolType.ANT_PLUS, gapBeats, RrBeatEvent.ARTIFACT_GAP);
    }

    private void dispatchRecoveredUpdatesOutsideLock(@Nullable Integer rrSensorUpdate,
                                                     @Nullable List<RrBeatEvent> eventsToEmit) {
        if (rrSensorUpdate != null) {
            MySensor<Integer> rrSensor = mRrIntervalSensor;
            if (rrSensor == null) {
                MySensor<Integer> created = new MySensor<>(this, SensorType.RR_INTERVAL);
                mRrIntervalSensor = created;
                addAndRegisterSensor(created);
                rrSensor = created;
            }
            rrSensor.newValue(rrSensorUpdate);
        }
        if (eventsToEmit != null) {
            for (RrBeatEvent event : eventsToEmit) {
                dispatchRrBeat(event);
            }
        }
    }

    private void clearPage4StateLocked() {
        mLastPage4EstTimestamp = UNSET_EST_TIMESTAMP;
        mLastPage4PrevEventTime = null;
        mLastHrEstTimestamp = UNSET_EST_TIMESTAMP;
        mPage4SeenAfterHr = false;
        mPendingDelta2 = null;
    }

    private void resetBeatAndPage4StateLocked() {
        mPrevHeartBeatCount = -1L;
        mPrevHeartBeatEventTime = null;
        mLastBeatTimestampMs = 0.0;
        mLastNormalRrMs = RrBeatNormalization.DEFAULT_REFERENCE_RR_MS;
        clearPage4StateLocked();
    }

    @Override
    protected void subscribeCommonEvents() {
        onNewLegacyCommonPccFound(hrPcc);
    }

    @Override
    protected void onAccumulatorsReset() {
        super.onAccumulatorsReset();
        synchronized (mRrStateLock) {
            clearPage4StateLocked();
        }
        if (mPerDeviceHrvController != null) {
            mPerDeviceHrvController.onAccumulatorsReset();
        }
    }

    private void deactivateAndRemoveRrIntervalSensor() {
        MySensor<Integer> rrSensor = mRrIntervalSensor;
        if (rrSensor != null) {
            mRrIntervalSensor = null;
            rrSensor.deactivateSensor();
            if (mMySensorManager != null) {
                mMySensorManager.unregisterSensor(rrSensor);
            }
            removeSensor(SensorType.RR_INTERVAL);
        }
    }

    @Override
    protected void unregisterSensors() {
        if (mPerDeviceHrvController != null) {
            mPerDeviceHrvController.onDisconnect();
        }
        deactivateAndRemoveRrIntervalSensor();
        super.unregisterSensors();
        synchronized (mRrStateLock) {
            resetBeatAndPage4StateLocked();
        }
    }

    @Override
    public void shutDown() {
        if (mPerDeviceHrvController != null) {
            mPerDeviceHrvController.shutDown();
        }
        deactivateAndRemoveRrIntervalSensor();
        super.shutDown();
        synchronized (mRrStateLock) {
            resetBeatAndPage4StateLocked();
        }
        mRrBeatListeners.clear();
    }
}
