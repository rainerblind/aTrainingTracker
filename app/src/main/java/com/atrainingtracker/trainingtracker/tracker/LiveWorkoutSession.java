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

import android.util.Log;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.banalservice.odometry.MovingSpeedHistogram;
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary;
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.trainingtracker.database.LapRunningDynamics;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries;
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils;
import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Helper class to maintain the live state of a workout session.
 * It tracks running statistics (Min, Max, Avg) and samples points for map and elevation streams.
 */
public class LiveWorkoutSession {
    private volatile long workoutId;
    private final Map<SensorType, RunningStats> sensorStats = new HashMap<>();
    private final Set<SensorType> observedSensorTypes = EnumSet.noneOf(SensorType.class);
    private final Set<SensorType> sensorsForAverage;
    private final MovingSpeedHistogram movingSpeedHistogram = new MovingSpeedHistogram();
    
    private int stepCounter = 0;
    private final List<LatLng> rawLatLngs = new ArrayList<>();
    private final List<LatLng> sampledLatLngs = new ArrayList<>();
    private final List<Double> sampledAltitudes = new ArrayList<>();
    private final List<Long> sampledAltitudeTimestamps = new ArrayList<>();
    private final List<Double> sampledDistances = new ArrayList<>();

    private long lastLatE5 = 0;
    private long lastLngE5 = 0;
    private long lastAltE2 = 0;
    private long lastDistE2 = 0;

    private LatLng startLatLng = null;
    private LatLng lastLatLng = null;
    private long sessionEpochStartTimeMs = -1L;
    private int epochStartAltCount = 0;
    private double epochStartAltMin = Double.MAX_VALUE;
    private double epochStartAltMax = -Double.MAX_VALUE;
    private double postEpochRawAltMin = Double.MAX_VALUE;
    private double postEpochRawAltMax = -Double.MAX_VALUE;

    private volatile boolean polylineRehydrateDegraded = false;
    private volatile boolean altitudeRehydrateDegraded = false;
    private volatile boolean distanceRehydrateDegraded = false;
    private volatile boolean extremaRehydrateDegraded = false;

    private double lapVoSumCm = 0.0, lapGctSumMs = 0.0, lapGctbSumPct = 0.0, lapStepLengthSumM = 0.0, lapVerticalRatioSumPct = 0.0;
    private int lapVoCount = 0, lapGctCount = 0, lapGctbCount = 0, lapStepLengthCount = 0, lapVerticalRatioCount = 0;

    public LiveWorkoutSession(long workoutId, Set<SensorType> sensorsForAverage) {
        this.workoutId = workoutId;
        this.sensorsForAverage = sensorsForAverage;
    }

    /** Marks degraded rehydration channels so persisted streams/extrema are never overwritten ({@code REQ-STB-037.3}). */
    public void markPolylineRehydrateFailed() { this.polylineRehydrateDegraded = true; }
    public void markAltitudeRehydrateFailed() { this.altitudeRehydrateDegraded = true; }
    public void markDistanceRehydrateFailed() { this.distanceRehydrateDegraded = true; }
    public void markExtremaRehydrateFailed() { this.extremaRehydrateDegraded = true; }
    public void markRehydrateFailed() {
        this.polylineRehydrateDegraded = true;
        this.altitudeRehydrateDegraded = true;
        this.distanceRehydrateDegraded = true;
        this.extremaRehydrateDegraded = true;
    }

    public boolean isPolylineRehydrateDegraded() { return polylineRehydrateDegraded; }
    public boolean isAltitudeRehydrateDegraded() { return altitudeRehydrateDegraded; }
    public boolean isDistanceRehydrateDegraded() { return distanceRehydrateDegraded; }
    public boolean isExtremaRehydrateDegraded() { return extremaRehydrateDegraded; }
    public boolean isAnyStreamRehydrateDegraded() {
        return polylineRehydrateDegraded || altitudeRehydrateDegraded || distanceRehydrateDegraded;
    }
    public boolean isRehydrateDegraded() { return isAnyStreamRehydrateDegraded() || extremaRehydrateDegraded; }

    /**
     * Anchors the current process/session epoch boundary for retroactive Case A calibration
     * protection ({@code REQ-FIL-018.2}).
     */
    public synchronized void setSessionEpochStartTimeMs(long sessionEpochStartTimeMs) {
        this.sessionEpochStartTimeMs = sessionEpochStartTimeMs;
        RunningStats altStats = sensorStats.get(SensorType.ALTITUDE);
        this.epochStartAltCount = (altStats != null) ? altStats.getCount() : 0;
        this.epochStartAltMin = (altStats != null) ? altStats.min : Double.MAX_VALUE;
        this.epochStartAltMax = (altStats != null) ? altStats.max : -Double.MAX_VALUE;
        this.postEpochRawAltMin = Double.MAX_VALUE;
        this.postEpochRawAltMax = -Double.MAX_VALUE;
    }

    public synchronized void setWorkoutId(long workoutId) {
        this.workoutId = workoutId;
    }

    public synchronized int addSample(SensorType type, double value, LatLng position) {
        if (!Double.isFinite(value)) {
            return 0;
        }
        if (type == SensorType.ALTITUDE) {
            // REQ-CON-017: Suppress non-physical altitude readings from running extrema
            if (value < -500.0 || value > 9000.0) {
                return 0;
            }
            if (sessionEpochStartTimeMs > 0) {
                if (value < postEpochRawAltMin) postEpochRawAltMin = value;
                if (value > postEpochRawAltMax) postEpochRawAltMax = value;
            }
        }

        if (type == SensorType.SPEED_mps) {
            movingSpeedHistogram.recordOneHzSample(value);
        }

        if (position != null) {
            if (startLatLng == null) startLatLng = position;
            lastLatLng = position;
        }

        RunningStats stats = sensorStats.get(type);
        if (stats == null) {
            stats = new RunningStats();
            sensorStats.put(type, stats);
        }
        return stats.addValue(value, position, sensorsForAverage != null && sensorsForAverage.contains(type));
    }

    /**
     * Accumulates one validated 1-Hz Running Dynamics sample into the active lap accumulator
     * ({@code REQ-FIL-075.3}, {@code ATT-10011}).
     */
    public synchronized void addLapRunningDynamicsSample(@Nullable SensorType type, double value) {
        if (type == null || !Double.isFinite(value)) return;
        switch (type) {
            case VERTICAL_OSCILLATION -> {
                if (RunningDynamicsMath.isValidVerticalOscillationCm(value)) { lapVoSumCm += value; lapVoCount++; }
            }
            case GROUND_CONTACT_TIME -> {
                if (RunningDynamicsMath.isValidGroundContactTimeMs(value)) { lapGctSumMs += value; lapGctCount++; }
            }
            case GROUND_CONTACT_BALANCE -> {
                if (RunningDynamicsMath.isValidGroundContactBalancePct(value)) { lapGctbSumPct += value; lapGctbCount++; }
            }
            case STEP_LENGTH -> {
                if (RunningDynamicsMath.isValidStepLengthM(value)) { lapStepLengthSumM += value; lapStepLengthCount++; }
            }
            case VERTICAL_RATIO -> {
                if (RunningDynamicsMath.isValidVerticalRatioPct(value)) { lapVerticalRatioSumPct += value; lapVerticalRatioCount++; }
            }
            default -> { /* Non-RD sensor */ }
        }
    }

    /**
     * Atomically snapshots and resets the current lap Running Dynamics accumulator
     * ({@code REQ-FIL-075.3}, {@code ATT-10011}). Returns {@code null} when no valid RD samples
     * were observed during the lap.
     */
    @Nullable
    public synchronized LapRunningDynamics consumeLapRunningDynamics() {
        Double avgVo = (lapVoCount > 0) ? (lapVoSumCm / lapVoCount) : null;
        Double avgGct = (lapGctCount > 0) ? (lapGctSumMs / lapGctCount) : null;
        Double avgGctb = (lapGctbCount > 0) ? (lapGctbSumPct / lapGctbCount) : null;
        Double avgSl = (lapStepLengthCount > 0) ? (lapStepLengthSumM / lapStepLengthCount) : null;
        Double explicitVr = (lapVerticalRatioCount > 0) ? (lapVerticalRatioSumPct / lapVerticalRatioCount) : null;
        Double avgVr = RunningDynamicsMath.resolveVerticalRatioPct(explicitVr, avgVo, avgSl);
        resetLapRunningDynamics();
        LapRunningDynamics snapshot = new LapRunningDynamics(avgVo, avgGct, avgGctb, avgSl, avgVr);
        return snapshot.hasAnyValue() ? snapshot : null;
    }

    /** Clears all per-lap Running Dynamics accumulators (e.g., on retroactive multisport split). */
    public synchronized void resetLapRunningDynamics() {
        lapVoSumCm = 0.0; lapVoCount = 0;
        lapGctSumMs = 0.0; lapGctCount = 0;
        lapGctbSumPct = 0.0; lapGctbCount = 0;
        lapStepLengthSumM = 0.0; lapStepLengthCount = 0;
        lapVerticalRatioSumPct = 0.0; lapVerticalRatioCount = 0;
    }

    /**
     * Returns the 1-Hz stop-filtered moving speed summary collected during this live session
     * as a GPS-only fallback when ATT Fused telemetry is unavailable (`REQ-FIL-030.4`, `ATT-8891`).
     */
    @Nullable
    public synchronized MovingSpeedSummary getMovingSpeedSummary() {
        return movingSpeedHistogram.snapshot(0.0);
    }

    public synchronized LatLng getStartLatLng() {
        return startLatLng;
    }

    /**
     * Restores the session start coordinate upon workout resumption ({@code REQ-TRK-031.2}).
     */
    public synchronized void setStartLatLng(LatLng startLatLng) {
        this.startLatLng = startLatLng;
    }

    public synchronized LatLng getLastLatLng() {
        return lastLatLng;
    }

    /**
     * Restores the most recent session coordinate upon workout resumption ({@code REQ-TRK-031.2}).
     */
    public synchronized void setLastLatLng(LatLng lastLatLng) {
        this.lastLatLng = lastLatLng;
    }

    /**
     * Rehydrates the in-memory spatial, altitude, and distance streams along with their delta-encoding
     * fixed-point anchors from previously persisted workout stream data ({@code REQ-TRK-031.2}).
     *
     * <p>Each stream parameter is handled independently: if {@code null} or empty, its corresponding
     * in-memory list is cleared and its delta anchor is reset to {@code 0} without throwing
     * {@link NullPointerException}.
     *
     * @param preResumeLatLngs   Decoded pre-resume map polyline points, or {@code null}.
     * @param preResumeAltitudes Decoded pre-resume 20s altitude stream values (m), or {@code null}.
     * @param preResumeDistances Decoded pre-resume 20s distance stream values (m), or {@code null}.
     */
    public synchronized void rehydrateStreams(List<LatLng> preResumeLatLngs, List<Double> preResumeAltitudes, List<Double> preResumeDistances) {
        rawLatLngs.clear();
        sampledLatLngs.clear();
        if (preResumeLatLngs != null && !preResumeLatLngs.isEmpty()) {
            for (LatLng pt : preResumeLatLngs) {
                if (pt != null) {
                    rawLatLngs.add(pt);
                    sampledLatLngs.add(pt);
                }
            }
            if (!sampledLatLngs.isEmpty()) {
                if (startLatLng == null) {
                    startLatLng = sampledLatLngs.get(0);
                }
                lastLatLng = sampledLatLngs.get(sampledLatLngs.size() - 1);
                lastLatE5 = Math.round(lastLatLng.latitude * 1e5);
                lastLngE5 = Math.round(lastLatLng.longitude * 1e5);
            } else {
                lastLatE5 = 0;
                lastLngE5 = 0;
            }
        } else {
            lastLatE5 = 0;
            lastLngE5 = 0;
        }

        sampledAltitudes.clear();
        sampledAltitudeTimestamps.clear();
        if (preResumeAltitudes != null && !preResumeAltitudes.isEmpty()) {
            for (Double alt : preResumeAltitudes) {
                if (alt != null && Double.isFinite(alt)) {
                    sampledAltitudes.add(alt);
                    sampledAltitudeTimestamps.add(0L);
                }
            }
            if (!sampledAltitudes.isEmpty()) {
                double lastAlt = sampledAltitudes.get(sampledAltitudes.size() - 1);
                lastAltE2 = Math.round(lastAlt * 100);
            } else {
                lastAltE2 = 0;
            }
        } else {
            lastAltE2 = 0;
        }

        sampledDistances.clear();
        if (preResumeDistances != null && !preResumeDistances.isEmpty()) {
            for (Double dist : preResumeDistances) {
                if (dist != null && Double.isFinite(dist)) {
                    sampledDistances.add(dist);
                }
            }
            if (!sampledDistances.isEmpty()) {
                double lastDist = sampledDistances.get(sampledDistances.size() - 1);
                lastDistE2 = Math.round(lastDist * 100);
            } else {
                lastDistE2 = 0;
            }
        } else {
            lastDistE2 = 0;
        }
    }

    /**
     * Rehydrates the running statistics ({@code MIN}, {@code MAX}, {@code AVG}, and sample {@code count})
     * for a specific sensor upon workout resumption ({@code REQ-TRK-031.2}).
     *
     * @param sensorType  The sensor type to restore.
     * @param minValue    Persisted pre-resume minimum value, or {@code null}.
     * @param maxValue    Persisted pre-resume maximum value, or {@code null}.
     * @param avgValue    Persisted pre-resume average value, or {@code null}.
     * @param sampleCount Pre-resume sample count weight for running average continuity.
     */
    public synchronized void rehydrateSensorStats(SensorType sensorType, Double minValue, Double maxValue, Double avgValue, int sampleCount) {
        rehydrateSensorStats(sensorType, minValue, null, maxValue, null, avgValue, sampleCount);
    }

    /**
     * Rehydrates the running statistics ({@code MIN}, {@code MAX}, {@code AVG}, spatial peak coordinates,
     * and sample {@code count}) for a specific sensor upon workout resumption ({@code REQ-TRK-031.2}).
     *
     * @param sensorType  The sensor type to restore.
     * @param minValue    Persisted pre-resume minimum value, or {@code null}.
     * @param minPosition Persisted geographical position of the minimum peak, or {@code null}.
     * @param maxValue    Persisted pre-resume maximum value, or {@code null}.
     * @param maxPosition Persisted geographical position of the maximum peak, or {@code null}.
     * @param avgValue    Persisted pre-resume average value, or {@code null}.
     * @param sampleCount Pre-resume sample count weight for running average continuity.
     */
    public synchronized void rehydrateSensorStats(SensorType sensorType, Double minValue, LatLng minPosition, Double maxValue, LatLng maxPosition, Double avgValue, int sampleCount) {
        if (sensorType == null) return;
        RunningStats stats = sensorStats.get(sensorType);
        if (stats == null) {
            stats = new RunningStats();
            sensorStats.put(sensorType, stats);
        }
        stats.rehydrate(minValue, minPosition, maxValue, maxPosition, avgValue, sampleCount);
        if (sensorType == SensorType.ALTITUDE && sessionEpochStartTimeMs > 0) {
            this.epochStartAltCount = stats.getCount();
            this.epochStartAltMin = stats.min;
            this.epochStartAltMax = stats.max;
            this.postEpochRawAltMin = Double.MAX_VALUE;
            this.postEpochRawAltMax = -Double.MAX_VALUE;
        }
    }

    private static boolean isFiniteLatLng(@Nullable LatLng latLng) {
        return latLng != null
                && Double.isFinite(latLng.latitude)
                && Double.isFinite(latLng.longitude);
    }

    /**
     * Records a point for the map and elevation streams if the step interval is reached.
     * @return the incremental encoded strings if a point was added, null otherwise.
     */
    public synchronized StreamIncrement recordStreamPoint(LatLng latLng, Double altitude, Double distance) {
        boolean validLatLng = isFiniteLatLng(latLng);
        if (validLatLng) {
            rawLatLngs.add(latLng);
        }
        stepCounter++;
        if (stepCounter >= WorkoutSummaries.ENCODING_STEP_SIZE) {
            stepCounter = 0;
            StreamIncrement increment = new StreamIncrement();

            if (validLatLng) {
                sampledLatLngs.add(latLng);
                increment.polylineIncrement = NumericalEncodingUtils.INSTANCE.encodeLatLng(latLng.latitude, latLng.longitude, lastLatE5, lastLngE5);
                lastLatE5 = Math.round(latLng.latitude * 1e5);
                lastLngE5 = Math.round(latLng.longitude * 1e5);
            }
            if (altitude != null) {
                // REQ-CON-017 / REQ-STB-034.1: Enforce physical sanity bounds (-500m to 9000m) and climb rate limits (30 m/s)
                boolean outOfBounds = !Double.isFinite(altitude) || altitude < -500.0 || altitude > 9000.0;
                if (!outOfBounds || !sampledAltitudes.isEmpty()) {
                    double sanitizedAlt = altitude;
                    if (outOfBounds) {
                        sanitizedAlt = sampledAltitudes.get(sampledAltitudes.size() - 1);
                    } else if (!sampledAltitudes.isEmpty()) {
                        double prev = sampledAltitudes.get(sampledAltitudes.size() - 1);
                        double maxStepDelta = 30.0 * WorkoutSummaries.ENCODING_STEP_SIZE;
                        if (Math.abs(sanitizedAlt - prev) > maxStepDelta) {
                            sanitizedAlt = prev + Math.signum(sanitizedAlt - prev) * maxStepDelta;
                        }
                    }
                    sampledAltitudes.add(sanitizedAlt);
                    sampledAltitudeTimestamps.add(System.currentTimeMillis());
                    long currentAltE2 = Math.round(sanitizedAlt * 100);
                    StringBuilder sb = new StringBuilder();
                    NumericalEncodingUtils.INSTANCE.encodeSingle(currentAltE2 - lastAltE2, sb);
                    increment.altitudeIncrement = sb.toString();
                    lastAltE2 = currentAltE2;
                }
            }
            if (distance != null && Double.isFinite(distance)) {
                sampledDistances.add(distance);
                long currentDistE2 = Math.round(distance * 100);
                StringBuilder sb = new StringBuilder();
                NumericalEncodingUtils.INSTANCE.encodeSingle(currentDistE2 - lastDistE2, sb);
                increment.distanceIncrement = sb.toString();
                lastDistE2 = currentDistE2;
            }
            return increment;
        }
        return null;
    }

    public static class StreamIncrement extends com.atrainingtracker.trainingtracker.tracker.model.StreamIncrement {
    }

    public synchronized long getWorkoutId() {
        return workoutId;
    }

    public synchronized List<LatLng> getSampledLatLngs() {
        return new ArrayList<>(sampledLatLngs);
    }

    /**
     * Returns a copy of all raw 1 Hz trackpoints collected during the live session.
     * Used for Douglas-Peucker simplification upon session finalization.
     */
    public synchronized List<LatLng> getRawLatLngs() {
        return new ArrayList<>(rawLatLngs);
    }

    /**
     * Adds a raw LatLng trackpoint directly.
     */
    public synchronized void addRawLatLng(LatLng latLng) {
        if (isFiniteLatLng(latLng)) {
            rawLatLngs.add(latLng);
        }
    }

    public synchronized List<Double> getSampledAltitudes() {
        return new ArrayList<>(sampledAltitudes);
    }

    public synchronized List<Double> getSampledDistances() {
        return new ArrayList<>(sampledDistances);
    }

    /**
     * Returns an unmodifiable map of detached immutable {@link RunningStats} snapshots
     * ({@code REQ-STB-034.1}, {@code ATT-9942}).
     */
    public synchronized Map<SensorType, RunningStats> getSensorStats() {
        Map<SensorType, RunningStats> snapshotMap = new HashMap<>(sensorStats.size());
        for (Map.Entry<SensorType, RunningStats> entry : sensorStats.entrySet()) {
            snapshotMap.put(entry.getKey(), entry.getValue().snapshot());
        }
        return Collections.unmodifiableMap(snapshotMap);
    }

    /**
     * Returns a detached immutable {@link RunningStats} snapshot for a single sensor, or
     * {@code null} if absent ({@code REQ-STB-034.1}).
     */
    @Nullable
    public synchronized RunningStats getSensorStatsSnapshot(@Nullable SensorType type) {
        if (type == null) {
            return null;
        }
        RunningStats stats = sensorStats.get(type);
        return stats != null ? stats.snapshot() : null;
    }

    /**
     * Records a {@link SensorType} that produced at least one valid non-null telemetry sample
     * during this workout session ({@code REQ-TRK-084.1}).
     */
    public synchronized void recordObservedSensorType(@Nullable SensorType sensorType) {
        if (sensorType != null) {
            observedSensorTypes.add(sensorType);
        }
    }

    /**
     * Records a collection of observed {@link SensorType}s (e.g. during workout resume
     * rehydration, {@code REQ-TRK-084.3}).
     */
    public synchronized void recordObservedSensorTypes(@Nullable Collection<SensorType> sensorTypes) {
        if (sensorTypes == null) return;
        for (SensorType sensorType : sensorTypes) {
            if (sensorType != null) {
                observedSensorTypes.add(sensorType);
            }
        }
    }

    /**
     * Returns an immutable defensive snapshot of all {@link SensorType}s that produced valid
     * non-null telemetry during this session ({@code REQ-TRK-084.1}).
     */
    public synchronized Set<SensorType> getObservedSensorTypes() {
        if (observedSensorTypes.isEmpty()) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(EnumSet.copyOf(observedSensorTypes));
    }

    /**
     * ATT-38 / REQ-CON-017: Shifts all altitude-related data by the given offset (Case A uniform shift).
     * Maintained for backward compatibility.
     */
    public synchronized void applyAltitudeCorrection(double offset) {
        applyRetroactiveAltitudeCorrection(offset, -1L, System.currentTimeMillis());
    }

    /**
     * REQ-TRK-047.2: Retroactively corrects workout altitude history using uniform shift
     * (Case A: t0Ms <= 0) or piecewise-linear drift interpolation (Case B: t0Ms > 0).
     *
     * @param offset Absolute delta correction in meters.
     * @param t0Ms   Previous calibration timestamp in milliseconds (-1 if uncalibrated start).
     * @param t1Ms   Current calibration timestamp in milliseconds.
     */
    public synchronized void applyRetroactiveAltitudeCorrection(double offset, long t0Ms, long t1Ms) {
        // REQ-CON-017 / REQ-STB-034.1: Reject non-finite or runaway retroactive shifts exceeding 500m
        if (!Double.isFinite(offset) || Math.abs(offset) > 500.0) {
            return;
        }

        if (t0Ms <= 0 || t1Ms <= t0Ms) {
            // Case A: Uncalibrated epoch -> shift only samples inside [sessionEpochStartTimeMs, t1Ms]
            boolean epochBounded = sessionEpochStartTimeMs > 0;
            boolean hasAlignedTimestamps = sampledAltitudeTimestamps.size() == sampledAltitudes.size();

            for (int i = 0; i < sampledAltitudes.size(); i++) {
                if (hasAlignedTimestamps) {
                    long ts = sampledAltitudeTimestamps.get(i);
                    if (epochBounded && ts < sessionEpochStartTimeMs) {
                        continue;
                    }
                    if (t1Ms > 0 && ts > t1Ms) {
                        continue;
                    }
                } else if (epochBounded) {
                    continue;
                }
                sampledAltitudes.set(i, sampledAltitudes.get(i) + offset);
            }

            RunningStats altStats = sensorStats.get(SensorType.ALTITUDE);
            if (altStats != null) {
                synchronized (altStats) {
                    if (!epochBounded || epochStartAltCount == 0) {
                        if (altStats.min != Double.MAX_VALUE) altStats.min += offset;
                        if (altStats.max != -Double.MAX_VALUE) altStats.max += offset;
                        altStats.sum += (offset * altStats.count);
                        if (altStats.count > 0 || altStats.min != Double.MAX_VALUE) {
                            altStats.last += offset;
                        }
                    } else {
                        int postEpochCount = Math.max(0, altStats.count - epochStartAltCount);
                        if (postEpochCount > 0) {
                            altStats.sum += (offset * postEpochCount);
                            double baseMin = epochStartAltMin;
                            double baseMax = epochStartAltMax;
                            if (postEpochRawAltMin != Double.MAX_VALUE) {
                                baseMin = Math.min(baseMin, postEpochRawAltMin + offset);
                            }
                            if (postEpochRawAltMax != -Double.MAX_VALUE) {
                                baseMax = Math.max(baseMax, postEpochRawAltMax + offset);
                            }
                            altStats.min = baseMin;
                            altStats.max = baseMax;
                            altStats.last += offset;
                        }
                        epochStartAltCount = altStats.count;
                        epochStartAltMin = altStats.min;
                        epochStartAltMax = altStats.max;
                        postEpochRawAltMin = Double.MAX_VALUE;
                        postEpochRawAltMax = -Double.MAX_VALUE;
                    }
                }
            }

            if (!sampledAltitudes.isEmpty()) {
                lastAltE2 = Math.round(sampledAltitudes.get(sampledAltitudes.size() - 1) * 100);
            } else {
                lastAltE2 += Math.round(offset * 100);
            }
        } else {
            // Case B: Piecewise-linear drift interpolation between t0 and t1
            double duration = (double) (t1Ms - t0Ms);
            int n = sampledAltitudes.size();
            double deltaSum = 0.0;
            int deltaCount = 0;
            for (int i = 0; i < n; i++) {
                double correction;
                if (!sampledAltitudeTimestamps.isEmpty() && i < sampledAltitudeTimestamps.size()) {
                    long sampleTime = sampledAltitudeTimestamps.get(i);
                    if (sampleTime <= t0Ms) {
                        correction = 0.0;
                    } else if (sampleTime >= t1Ms) {
                        correction = offset;
                    } else {
                        correction = offset * ((sampleTime - t0Ms) / duration);
                    }
                } else {
                    double fraction = (n > 1) ? ((double) i / (n - 1)) : 1.0;
                    correction = offset * fraction;
                }
                sampledAltitudes.set(i, sampledAltitudes.get(i) + correction);
                deltaSum += correction;
                deltaCount++;
            }

            // Recompute min/max/last from updated sampledAltitudes while preserving 1-Hz count dimensional consistency
            RunningStats altStats = sensorStats.get(SensorType.ALTITUDE);
            if (altStats != null && !sampledAltitudes.isEmpty()) {
                synchronized (altStats) {
                    double min = Double.MAX_VALUE;
                    double max = -Double.MAX_VALUE;
                    for (Double val : sampledAltitudes) {
                        if (val != null) {
                            if (val < min) min = val;
                            if (val > max) max = val;
                        }
                    }
                    double meanCorrection = deltaCount > 0 ? (deltaSum / deltaCount) : 0.0;
                    altStats.min = min;
                    altStats.max = max;
                    if (altStats.count > 0) {
                        altStats.sum += (meanCorrection * altStats.count);
                    }
                    altStats.last = sampledAltitudes.get(sampledAltitudes.size() - 1);
                }
            }
            if (!sampledAltitudes.isEmpty()) {
                lastAltE2 = Math.round(sampledAltitudes.get(sampledAltitudes.size() - 1) * 100);
            }
        }
    }

    public synchronized List<Long> getSampledAltitudeTimestamps() {
        return new ArrayList<>(sampledAltitudeTimestamps);
    }

    /**
     * REQ-TRK-047.2: Returns the cumulative ascent recomputed over the sampled altitude profile.
     */
    public synchronized double getSampledAscent() {
        double ascent = 0.0;
        for (int i = 1; i < sampledAltitudes.size(); i++) {
            Double prev = sampledAltitudes.get(i - 1);
            Double curr = sampledAltitudes.get(i);
            if (prev != null && curr != null && curr > prev) {
                ascent += (curr - prev);
            }
        }
        return ascent;
    }

    /**
     * REQ-TRK-047.2: Returns the cumulative descent recomputed over the sampled altitude profile.
     */
    public synchronized double getSampledDescent() {
        double descent = 0.0;
        for (int i = 1; i < sampledAltitudes.size(); i++) {
            Double prev = sampledAltitudes.get(i - 1);
            Double curr = sampledAltitudes.get(i);
            if (prev != null && curr != null && curr < prev) {
                descent += (prev - curr);
            }
        }
        return descent;
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    public synchronized void addSampledAltitudeWithTimestamp(double altitude, long timestampMs) {
        sampledAltitudes.add(altitude);
        sampledAltitudeTimestamps.add(timestampMs);
    }

    /**
     * Inner class to track running stats for a single sensor.
     */
    public static class RunningStats {
        public static final int CHANGED_MIN = 1;
        public static final int CHANGED_MAX = 2;
        public static final int CHANGED_AVG = 4;

        private final boolean immutable;

        public volatile double min = Double.MAX_VALUE;
        public volatile LatLng minPos = null;
        public volatile double max = -Double.MAX_VALUE;
        public volatile LatLng maxPos = null;
        public volatile double sum = 0;
        public volatile int count = 0;
        public volatile double last = 0;

        public RunningStats() {
            this.immutable = false;
        }

        private RunningStats(RunningStats source) {
            this.immutable = true;
            this.min = source.min;
            this.minPos = source.minPos;
            this.max = source.max;
            this.maxPos = source.maxPos;
            this.sum = source.sum;
            this.count = source.count;
            this.last = source.last;
        }

        /**
         * Returns a detached immutable snapshot of this {@link RunningStats} instance
         * ({@code REQ-STB-034.1}).
         */
        public synchronized RunningStats snapshot() {
            return new RunningStats(this);
        }

        /**
         * Returns {@code true} if this instance is a detached immutable snapshot.
         */
        public boolean isImmutable() {
            return immutable;
        }

        public synchronized int addValue(double value, LatLng position, boolean calcAverage) {
            if (immutable) {
                throw new UnsupportedOperationException("Cannot mutate an immutable RunningStats snapshot");
            }
            if (!Double.isFinite(value)) {
                return 0;
            }
            int changed = 0;
            last = value;
            if (value < min) {
                min = value;
                minPos = position;
                changed |= CHANGED_MIN;
            } else if (minPos == null && position != null && Math.abs(value - min) < 1e-3) {
                // ATT-499: If initial minimum was recorded before GPS fix, late-bind coordinate upon first fix
                minPos = position;
                changed |= CHANGED_MIN;
            }

            if (value > max) {
                max = value;
                maxPos = position;
                changed |= CHANGED_MAX;
            } else if (maxPos == null && position != null && Math.abs(value - max) < 1e-3) {
                maxPos = position;
                changed |= CHANGED_MAX;
            }

            if (calcAverage) {
                sum += value;
                count++;
                changed |= CHANGED_AVG;
            }
            return changed;
        }

        public synchronized double getAverage() {
            return count > 0 ? sum / count : 0;
        }

        /**
         * Returns the number of samples accumulated for this sensor ({@code REQ-TRK-031.2}).
         */
        public synchronized int getCount() {
            return count;
        }

        /**
         * Rehydrates running statistics from persisted pre-resume extrema and sample count ({@code REQ-TRK-031.2}).
         */
        public synchronized void rehydrate(Double minValue, Double maxValue, Double avgValue, int sampleCount) {
            rehydrate(minValue, null, maxValue, null, avgValue, sampleCount);
        }

        /**
         * Rehydrates running statistics and peak coordinates from persisted pre-resume extrema and sample count ({@code REQ-TRK-031.2}).
         */
        public synchronized void rehydrate(Double minValue, LatLng minPosition, Double maxValue, LatLng maxPosition, Double avgValue, int sampleCount) {
            if (immutable) {
                throw new UnsupportedOperationException("Cannot mutate an immutable RunningStats snapshot");
            }
            if (minValue != null && Double.isFinite(minValue)) {
                this.min = minValue;
                this.minPos = minPosition;
            } else {
                this.min = Double.MAX_VALUE;
                this.minPos = null;
            }

            if (maxValue != null && Double.isFinite(maxValue)) {
                this.max = maxValue;
                this.maxPos = maxPosition;
            } else {
                this.max = -Double.MAX_VALUE;
                this.maxPos = null;
            }

            if (avgValue != null && Double.isFinite(avgValue) && sampleCount > 0) {
                this.count = sampleCount;
                this.sum = avgValue * sampleCount;
                this.last = avgValue;
            } else {
                this.count = 0;
                this.sum = 0;
            }
        }
    }
}
