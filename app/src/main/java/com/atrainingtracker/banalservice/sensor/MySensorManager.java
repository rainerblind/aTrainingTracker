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

package com.atrainingtracker.banalservice.sensor;

import android.content.Context;
import android.util.Log;

import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.MyDevice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class MySensorManager extends MyDevice {
    public static final String EMPTY_GC_DATA = "-----------";

    /**
     * Listener interface for live wheel speed and revolution measurements (ATT-7751 / REQ-SEN-028,
     * keyed per-sensor overloads & removal callback added in ATT-9955 / REQ-FIL-070.2).
     */
    public interface WheelMeasurementListener {
        void onWheelMeasurement(double speedMps, double variance, long timestampMs);
        void onWheelDistance(double accumulatedDistanceMeters, long timestampMs);
        void onWheelRevolutions(double deltaRevolutions, double totalRevolutions, long timestampMs);

        default void onWheelMeasurement(long sensorId, double speedMps, double variance, long timestampMs) {
            onWheelMeasurement(speedMps, variance, timestampMs);
        }

        default void onWheelDistance(long sensorId, double accumulatedDistanceMeters, long timestampMs) {
            onWheelDistance(accumulatedDistanceMeters, timestampMs);
        }

        default void onWheelDistance(
                long sensorId, double accumulatedDistanceMeters, long timestampMs, long eventTimestampMonoMs) {
            onWheelDistance(sensorId, accumulatedDistanceMeters, timestampMs);
        }

        default void onWheelRevolutions(
                long sensorId, double deltaRevolutions, double totalRevolutions, long timestampMs) {
            onWheelRevolutions(deltaRevolutions, totalRevolutions, timestampMs);
        }

        default void onWheelSensorRemoved(long sensorId) {
            // Optional disconnect cleanup hook (REQ-FIL-070.2)
        }
    }

    /** Dedicated calibrated running foot-pod ({@link DeviceType#RUN_SPEED}) listener (REQ-FIL-086). */
    public interface FootPodMeasurementListener {
        void onFootPodMeasurement(long sensorId, double speedMps, long timestampMs);
        void onFootPodDistance(long sensorId, double accumulatedDistanceMeters, long timestampMs);
        default void onFootPodCadence(long sensorId, double cadenceSpm, long timestampMs) {}
        default void onFootPodSensorRemoved(long sensorId) {}
    }
    /**
     * Priority hierarchy for speed and distance sensors ({@link SensorType#SPEED_mps},
     * {@link SensorType#PACE_spm}, {@link SensorType#DISTANCE_m}, {@link SensorType#DISTANCE_m_LAP}).
     * <p>
     * Dedicated wheel/footpod sensors take precedence over Google Fused Location, followed by raw GPS
     * ({@code REQ-TRK-024} / {@code ATT-3961} / {@code ATT-5491} / {@code ATT-5492}).
     */
    protected static final DeviceType[] SPEED_PRIORITY
            = new DeviceType[]{
            DeviceType.ATT_FUSED,
            DeviceType.RUN_SPEED,
            DeviceType.BIKE_SPEED,
            DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.BIKE_POWER,
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
    };
    protected static final DeviceType[] CADENCE_PRIORITY
            = new DeviceType[]{
            DeviceType.RUN_SPEED, // Does this device always contain a cadence sensor???
            DeviceType.BIKE_CADENCE,
            DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.BIKE_POWER,
            DeviceType.HRM,
            DeviceType.ATT_FUSED
    };
    protected static final DeviceType[] STRIDES_PRIORITY
            = new DeviceType[]{
            DeviceType.RUN_SPEED,
            DeviceType.HRM,
            DeviceType.ATT_FUSED
    };
    /**
     * Priority hierarchy for Running Dynamics metrics ({@link SensorType#VERTICAL_OSCILLATION},
     * {@link SensorType#GROUND_CONTACT_TIME}, {@link SensorType#GROUND_CONTACT_BALANCE},
     * {@link SensorType#STEP_LENGTH}, {@link SensorType#VERTICAL_RATIO}).
     * <p>
     * External footpod/RD pods and chest straps (Polar H10 / Garmin HRM-Pro) strictly outrank
     * smartphone waist/hip-belt and virtual estimates ({@code REQ-FIL-067.4}, {@code REQ-FIL-075.2}).
     */
    protected static final DeviceType[] RUNNING_DYNAMICS_PRIORITY
            = new DeviceType[]{
            DeviceType.RUN_SPEED,
            DeviceType.HRM,
            DeviceType.ATT_FUSED
    };
    /**
     * Priority hierarchy for altitude sensors ({@link SensorType#ALTITUDE}).
     * <p>
     * Unified ATT Fused ({@link DeviceType#ATT_FUSED}) takes precedence over Topographic Altitude
     * (DEM) and Barometric Altitude when paired by the athlete, followed by Google Fused and GPS
     * elevation ({@code REQ-FIL-016.4}, {@code REQ-FIL-065.1}, {@code ATT-6279}, {@code ATT-9860}).
     */
    @SuppressWarnings("deprecation")
    protected static final DeviceType[] ALTITUDE_PRIORITY
            = new DeviceType[]{
            DeviceType.ATT_FUSED,
            DeviceType.ALTITUDE_FROM_POSITION,
            DeviceType.ALTITUDE_FROM_PRESSURE,
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
    };
    protected static final DeviceType[] SLOPE_AND_VERTICAL_SPEED_PRIORITY
            = new DeviceType[]{
            DeviceType.ATT_FUSED,
            DeviceType.VERTICAL_SPEED_AND_SLOPE,
            DeviceType.BIKE_POWER
    };
    protected static final DeviceType[] LOCATION_PRIORITY
            = new DeviceType[]{
            DeviceType.ATT_FUSED,
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
    };
    /**
     * Priority hierarchy for HRV metrics ({@link SensorType#HRV_RMSSD}, {@link SensorType#HRV_DFA_A1},
     * {@link SensorType#HRV_ARTIFACT_RATE}, {@link SensorType#HRV_SDNN}).
     * <p>
     * Keeps "Best Sensor" ({@code deviceName == null}) and workout telemetry recording bound to the
     * ECG &gt; ANT+ &gt; PPG arbitrated {@link DeviceType#HRV_METRICS} virtual device while allowing
     * per-device {@link DeviceType#HRM} sensors to serve pinned cockpit tiles ({@code REQ-HRV-050.1}).
     */
    protected static final DeviceType[] HRV_PRIORITY
            = new DeviceType[]{
            DeviceType.HRV_METRICS,
            DeviceType.HRM
    };
    private static final String TAG = "MySensorManager";
    // String        mGCData            = EMPTY_GC_DATA;
    // protected int mAccumulatedSensors = 0; 
    private static final boolean DEBUG = BANALService.getDebug(false);
    protected final Map<SensorType, Object> mInitialValues = new ConcurrentHashMap<>();
    protected StringBuilder mAccumulatedGCData = new StringBuilder(EMPTY_GC_DATA);
    protected Set<SensorType> mAccumulatedSensorTypeSet = new HashSet<SensorType>();
    protected EnumMap<SensorType, LinkedList<DeviceType>> mDevicePriorityList
            = new EnumMap<SensorType, LinkedList<DeviceType>>(SensorType.class);

    protected EnumMap<SensorType, EnumMap<DeviceType, LinkedList<MySensor>>> mAllSensorsMapMap
            = new EnumMap<SensorType, EnumMap<DeviceType, LinkedList<MySensor>>>(SensorType.class);

    protected final List<WheelMeasurementListener> mWheelMeasurementListeners = new CopyOnWriteArrayList<>();
    protected final Map<MySensor<?>, MySensor.SensorListener<?>> mWheelSensorListeners = new ConcurrentHashMap<>();
    protected final ConcurrentHashMap<Long, Long> mPendingWheelEventMonoMs = new ConcurrentHashMap<>();
    protected final ThreadLocal<Long> mSyntheticWheelDecaySensorId = new ThreadLocal<>();
    protected final List<FootPodMeasurementListener> mFootPodMeasurementListeners = new CopyOnWriteArrayList<>();
    protected final Map<MySensor<?>, MySensor.SensorListener<?>> mFootPodSensorListeners = new ConcurrentHashMap<>();

    protected MySensor<String> mSensorsSensor;
    protected MySensor<String> mAccumulatedSensorsSensor;

    public MySensorManager(Context context) {
        super(context, null, DeviceType.SENSOR_MANAGER);
        this.mMySensorManager = this;

        setPriorityList(SensorType.SPEED_mps, SPEED_PRIORITY);
        setPriorityList(SensorType.PACE_spm, SPEED_PRIORITY);
        setPriorityList(SensorType.DISTANCE_m, SPEED_PRIORITY);
        setPriorityList(SensorType.DISTANCE_m_LAP, SPEED_PRIORITY);
        setPriorityList(SensorType.CADENCE, CADENCE_PRIORITY);
        setPriorityList(SensorType.STRIDES, STRIDES_PRIORITY);
        setPriorityList(SensorType.VERTICAL_OSCILLATION, RUNNING_DYNAMICS_PRIORITY);
        setPriorityList(SensorType.GROUND_CONTACT_TIME, RUNNING_DYNAMICS_PRIORITY);
        setPriorityList(SensorType.GROUND_CONTACT_BALANCE, RUNNING_DYNAMICS_PRIORITY);
        setPriorityList(SensorType.STEP_LENGTH, RUNNING_DYNAMICS_PRIORITY);
        setPriorityList(SensorType.VERTICAL_RATIO, RUNNING_DYNAMICS_PRIORITY);
        setPriorityList(SensorType.ALTITUDE, ALTITUDE_PRIORITY);
        setPriorityList(SensorType.SLOPE, SLOPE_AND_VERTICAL_SPEED_PRIORITY);
        setPriorityList(SensorType.VERTICAL_SPEED, SLOPE_AND_VERTICAL_SPEED_PRIORITY);
        setPriorityList(SensorType.ASCENT, SLOPE_AND_VERTICAL_SPEED_PRIORITY);
        setPriorityList(SensorType.DESCENT, SLOPE_AND_VERTICAL_SPEED_PRIORITY);

        setPriorityList(SensorType.ACCURACY, LOCATION_PRIORITY);
        setPriorityList(SensorType.BEARING, LOCATION_PRIORITY);
        setPriorityList(SensorType.LATITUDE, LOCATION_PRIORITY);
        setPriorityList(SensorType.LONGITUDE, LOCATION_PRIORITY);
        setPriorityList(SensorType.LINE_DISTANCE_m, LOCATION_PRIORITY);

        setPriorityList(SensorType.HRV_RMSSD, HRV_PRIORITY);
        setPriorityList(SensorType.HRV_DFA_A1, HRV_PRIORITY);
        setPriorityList(SensorType.HRV_ARTIFACT_RATE, HRV_PRIORITY);
        setPriorityList(SensorType.HRV_SDNN, HRV_PRIORITY);

        mInitialValues.put(SensorType.LAP_NR, BANALService.INIT_LAP_NR);

        // TODO: what else do we have to do here?
    }

    @Override
    public String getName() {
        // return mContext.getString(R.string.MySensorManager_name);
        return null;
    }

    @Override
    protected void addSensors() {

        mSensorsSensor = new MySensor<String>(this, SensorType.SENSORS);
        mAccumulatedSensorsSensor = new MySensor<String>(this, SensorType.ACCUMULATED_SENSORS);

        addSensor(mSensorsSensor);
        addSensor(mAccumulatedSensorsSensor);
    }

    @Override
    public synchronized void shutDown() {
        super.shutDown();
        for (MySensor<?> sensor : getSensors()) {
            if (sensor instanceof ProxySensor) {
                ((ProxySensor<?>) sensor).setSourceSensor(null);
            }
        }
        detachSensorListeners(mWheelSensorListeners);
        mWheelMeasurementListeners.clear();
        mPendingWheelEventMonoMs.clear();
        mSyntheticWheelDecaySensorId.remove();
        detachSensorListeners(mFootPodSensorListeners);
        mFootPodMeasurementListeners.clear();
        mAllSensorsMapMap.clear();
        mAccumulatedSensorTypeSet.clear();
    }

    public void addWheelMeasurementListener(WheelMeasurementListener listener) {
        if (listener != null && !mWheelMeasurementListeners.contains(listener)) {
            mWheelMeasurementListeners.add(listener);
            attachWheelListenersToExistingSensorsLocked();
        }
    }

    public void removeWheelMeasurementListener(WheelMeasurementListener listener) {
        if (listener != null) {
            mWheelMeasurementListeners.remove(listener);
        }
    }

    @androidx.annotation.VisibleForTesting
    public boolean hasWheelMeasurementListenerForTesting(WheelMeasurementListener listener) {
        return listener != null && mWheelMeasurementListeners.contains(listener);
    }

    public void notifyWheelMeasurement(double speedMps, double variance, long timestampMs) {
        notifyWheelMeasurement(0L, speedMps, variance, timestampMs);
    }

    public void notifyWheelMeasurement(long sensorId, double speedMps, double variance, long timestampMs) {
        for (WheelMeasurementListener listener : mWheelMeasurementListeners) {
            try {
                listener.onWheelMeasurement(sensorId, speedMps, variance, timestampMs);
            } catch (Exception e) {
                if (DEBUG) Log.w(TAG, "Error in notifyWheelMeasurement: " + e.getMessage());
            }
        }
    }

    public void setPendingWheelEventTimestampMonoMs(long sensorId, long eventTimestampMonoMs) {
        if (eventTimestampMonoMs >= 0L) {
            mPendingWheelEventMonoMs.put(sensorId, eventTimestampMonoMs);
        } else {
            mPendingWheelEventMonoMs.remove(sensorId);
        }
    }

    public void clearPendingWheelEventTimestampMonoMs(long sensorId) {
        mPendingWheelEventMonoMs.remove(sensorId);
    }

    /** Marks synthetic {@code WheelStatus.DECAYED} emission active on the calling thread ({@code REQ-SEN-048.4}). */
    @Nullable
    public Long beginSyntheticWheelDecay(long sensorId) {
        Long previous = mSyntheticWheelDecaySensorId.get();
        mSyntheticWheelDecaySensorId.set(sensorId);
        return previous;
    }

    /** Restores or clears the calling thread's synthetic wheel decay state inside {@code finally} ({@code REQ-SEN-048.4}). */
    public void endSyntheticWheelDecay(@Nullable Long previousSensorId) {
        if (previousSensorId == null) mSyntheticWheelDecaySensorId.remove();
        else mSyntheticWheelDecaySensorId.set(previousSensorId);
    }

    public void notifyWheelDistance(double accumulatedDistanceMeters, long timestampMs) {
        notifyWheelDistance(0L, accumulatedDistanceMeters, timestampMs, -1L);
    }

    public void notifyWheelDistance(long sensorId, double accumulatedDistanceMeters, long timestampMs) {
        notifyWheelDistance(sensorId, accumulatedDistanceMeters, timestampMs, -1L);
    }

    public void notifyWheelDistance(
            long sensorId, double accumulatedDistanceMeters, long timestampMs, long eventTimestampMonoMs) {
        for (WheelMeasurementListener listener : mWheelMeasurementListeners) {
            try {
                listener.onWheelDistance(sensorId, accumulatedDistanceMeters, timestampMs, eventTimestampMonoMs);
            } catch (Exception e) {
                if (DEBUG) Log.w(TAG, "Error in notifyWheelDistance: " + e.getMessage());
            }
        }
    }

    public void notifyWheelRevolutions(double deltaRevolutions, double totalRevolutions, long timestampMs) {
        notifyWheelRevolutions(0L, deltaRevolutions, totalRevolutions, timestampMs);
    }

    public void notifyWheelRevolutions(
            long sensorId, double deltaRevolutions, double totalRevolutions, long timestampMs) {
        for (WheelMeasurementListener listener : mWheelMeasurementListeners) {
            try {
                listener.onWheelRevolutions(sensorId, deltaRevolutions, totalRevolutions, timestampMs);
            } catch (Exception e) {
                if (DEBUG) Log.w(TAG, "Error in notifyWheelRevolutions: " + e.getMessage());
            }
        }
    }

    public void notifyWheelSensorRemoved(long sensorId) {
        for (WheelMeasurementListener listener : mWheelMeasurementListeners) {
            try {
                listener.onWheelSensorRemoved(sensorId);
            } catch (Exception e) {
                if (DEBUG) Log.w(TAG, "Error in notifyWheelSensorRemoved: " + e.getMessage());
            }
        }
    }

    public static long resolveWheelSensorId(MySensor<?> sensor) {
        return sensor != null ? resolveWheelDeviceId(sensor.getDevice()) : 0L;
    }

    public static long resolveWheelDeviceId(MyDevice device) {
        if (device == null) return 0L;
        long id = device.getDeviceId();
        return id > 0L ? id : System.identityHashCode(device);
    }

    public static boolean isWheelDevice(DeviceType deviceType) {
        return deviceType == DeviceType.BIKE_SPEED
                || deviceType == DeviceType.BIKE_SPEED_AND_CADENCE
                || deviceType == DeviceType.BIKE_POWER;
    }

    public static boolean isFootPodDevice(DeviceType deviceType) { return deviceType == DeviceType.RUN_SPEED; }

    public void addFootPodMeasurementListener(FootPodMeasurementListener listener) {
        if (listener != null && !mFootPodMeasurementListeners.contains(listener)) {
            mFootPodMeasurementListeners.add(listener);
            attachFootPodListenersToExistingSensorsLocked();
        }
    }

    public void removeFootPodMeasurementListener(FootPodMeasurementListener listener) {
        if (listener != null) mFootPodMeasurementListeners.remove(listener);
    }

    @androidx.annotation.VisibleForTesting
    public boolean hasFootPodMeasurementListenerForTesting(FootPodMeasurementListener listener) {
        return listener != null && mFootPodMeasurementListeners.contains(listener);
    }

    private void dispatchFootPod(java.util.function.Consumer<FootPodMeasurementListener> action, String label) {
        for (FootPodMeasurementListener listener : mFootPodMeasurementListeners) {
            try {
                action.accept(listener);
            } catch (Exception e) {
                if (DEBUG) Log.w(TAG, "Error in " + label + ": " + e.getMessage());
            }
        }
    }

    public void notifyFootPodMeasurement(long id, double v, long ts) { dispatchFootPod(l -> l.onFootPodMeasurement(id, v, ts), "measurement"); }
    public void notifyFootPodDistance(long id, double d, long ts) { dispatchFootPod(l -> l.onFootPodDistance(id, d, ts), "distance"); }
    public void notifyFootPodCadence(long id, double c, long ts) { dispatchFootPod(l -> l.onFootPodCadence(id, c, ts), "cadence"); }
    public void notifyFootPodSensorRemoved(long id) { dispatchFootPod(l -> l.onFootPodSensorRemoved(id), "sensorRemoved"); }

    @SuppressWarnings("unchecked")
    private void attachFootPodListenerToSensor(MySensor<?> mySensor, SensorType sensorType) {
        if (mySensor == null || mFootPodSensorListeners.containsKey(mySensor)) return;
        if (sensorType != SensorType.SPEED_mps && sensorType != SensorType.DISTANCE_m && sensorType != SensorType.CADENCE) return;
        final long sensorId = resolveWheelSensorId(mySensor);
        MySensor.SensorListener<Object> listener = val -> {
            if (!(val instanceof Number)) return;
            double v = ((Number) val).doubleValue();
            long now = System.currentTimeMillis();
            if (sensorType == SensorType.SPEED_mps) notifyFootPodMeasurement(sensorId, v, now);
            else if (sensorType == SensorType.DISTANCE_m) notifyFootPodDistance(sensorId, v, now);
            else notifyFootPodCadence(sensorId, v, now);
        };
        mFootPodSensorListeners.put(mySensor, listener);
        ((MySensor<Object>) mySensor).addSensorListener(listener);
    }

    public synchronized void attachFootPodListenersToExistingSensorsLocked() {
        for (SensorType st : new SensorType[]{SensorType.SPEED_mps, SensorType.DISTANCE_m, SensorType.CADENCE}) {
            EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(st);
            LinkedList<MySensor> list = deviceMap != null ? deviceMap.get(DeviceType.RUN_SPEED) : null;
            if (list != null) {
                for (MySensor sensor : list) attachFootPodListenerToSensor(sensor, st);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void detachSensorListeners(Map<MySensor<?>, MySensor.SensorListener<?>> map) {
        for (Map.Entry<MySensor<?>, MySensor.SensorListener<?>> e : map.entrySet()) {
            ((MySensor<Object>) e.getKey()).removeSensorListener((MySensor.SensorListener<Object>) e.getValue());
        }
        map.clear();
    }

    @SuppressWarnings("unchecked")
    private void attachWheelListenerToSensor(MySensor<?> mySensor, SensorType sensorType) {
        if (mySensor == null || mWheelSensorListeners.containsKey(mySensor)) return;
        final long sensorId = resolveWheelSensorId(mySensor);
        if (sensorType == SensorType.SPEED_mps) {
            MySensor.SensorListener<Double> listener = speed -> {
                if (speed != null) {
                    Long syntheticSensorId = mSyntheticWheelDecaySensorId.get();
                    if (syntheticSensorId != null && syntheticSensorId == sensorId) {
                        return;
                    }
                    notifyWheelMeasurement(sensorId, speed, 0.05, System.currentTimeMillis());
                }
            };
            mWheelSensorListeners.put(mySensor, listener);
            ((MySensor<Double>) mySensor).addSensorListener(listener);
        } else if (sensorType == SensorType.DISTANCE_m) {
            MySensor.SensorListener<Double> listener = distance -> {
                if (distance != null) {
                    Long eventMonoMs = mPendingWheelEventMonoMs.get(sensorId);
                    notifyWheelDistance(
                            sensorId, distance, System.currentTimeMillis(),
                            eventMonoMs != null ? eventMonoMs : -1L);
                }
            };
            mWheelSensorListeners.put(mySensor, listener);
            ((MySensor<Double>) mySensor).addSensorListener(listener);
        }
    }

    public synchronized void attachWheelListenersToExistingSensorsLocked() {
        attachWheelListenerForTypeLocked(SensorType.SPEED_mps);
        attachWheelListenerForTypeLocked(SensorType.DISTANCE_m);
    }

    private void attachWheelListenerForTypeLocked(SensorType sensorType) {
        EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
        if (deviceMap == null) return;
        for (DeviceType deviceType : deviceMap.keySet()) {
            if (isWheelDevice(deviceType)) {
                LinkedList<MySensor> list = deviceMap.get(deviceType);
                if (list != null) {
                    for (MySensor sensor : list) {
                        attachWheelListenerToSensor(sensor, sensorType);
                    }
                }
            }
        }
    }

    // @Override
    // public boolean isPaired()
    // {
    //     return true;
    // }    

    public synchronized ArrayList<MySensor> getSensorList(Collection<SensorType> sensorCollection) {
        ArrayList<MySensor> sensorList = new ArrayList<MySensor>();

        for (SensorType sensorType : sensorCollection) {
            MySensor mySensor = getSensor(sensorType);
            if (mySensor != null) {
                sensorList.add(mySensor);
            }
        }

        return sensorList;
    }

    /**
     * Returns a thread-safe defensive snapshot copy of the sensor types accumulated during the
     * active workout session ({@code REQ-TRK-030.2}, {@code ATT-3986}).
     *
     * <p>Threading / Concurrency: Synchronized on {@code this} {@link MySensorManager} monitor so
     * concurrent sensor registrations via {@link #registerSensor(MySensor)} /
     * {@link #notifyNewSensor(MySensor)} never throw {@link java.util.ConcurrentModificationException}
     * while callers iterate over the returned set.
     *
     * @return a detached {@link HashSet} containing all accumulated {@link SensorType}s
     */
    public synchronized Set<SensorType> getAccumulatedSensorTypeSet() {
        return new HashSet<>(mAccumulatedSensorTypeSet);
    }

    public synchronized void setPriorityList(SensorType sensorType, DeviceType[] deviceTypeArray) {
        mDevicePriorityList.put(sensorType, new LinkedList<DeviceType>(Arrays.asList(deviceTypeArray)));
    }

    protected synchronized LinkedList<DeviceType> getPriorityList(SensorType sensorType) {
        return mDevicePriorityList.get(sensorType);
    }

    public void registerSensor(MySensor mySensor) {
        if (DEBUG) {
            Log.d(TAG, "registerSensor(" + mySensor.getSensorType() + ")");
        }

        String gcData = null;
        String accumulatedGCData = null;
        final SensorType sensorType = mySensor.getSensorType();

        synchronized (this) {
            DeviceType rawDeviceType = mySensor.getDevice().getDeviceType();
            DeviceType deviceType = rawDeviceType != null ? rawDeviceType.canonical() : null;

            boolean newSensor = false;
            if (getBestSensor(sensorType) == null) {
                if (getSensor(sensorType) == null) {
                    addSensor(new ProxySensor(this, sensorType, mySensor));
                }
                newSensor = true;
            }

            if (mAllSensorsMapMap.get(sensorType) == null) {
                mAllSensorsMapMap.put(sensorType, new EnumMap<DeviceType, LinkedList<MySensor>>(DeviceType.class));
            }
            if (mAllSensorsMapMap.get(sensorType).get(deviceType) == null) {
                mAllSensorsMapMap.get(sensorType).put(deviceType, new LinkedList<MySensor>());
            }

            LinkedList<MySensor> sensorList = mAllSensorsMapMap.get(sensorType).get(deviceType);
            java.util.Iterator<MySensor> iterator = sensorList.iterator();
            while (iterator.hasNext()) {
                MySensor existing = iterator.next();
                if (existing == mySensor || (existing.getDevice() != null && existing.getDevice() == mySensor.getDevice())) {
                    iterator.remove();
                }
            }
            sensorList.addLast(mySensor);

            if (newSensor) {
                if (DEBUG) Log.d(TAG, "notifyNewSensor(" + mySensor.mSensorType.name() + ")");
                mAccumulatedSensorTypeSet.add(sensorType);
                gcData = computeGCDataLocked();
                addGCSensor(sensorType, mAccumulatedGCData);
                accumulatedGCData = mAccumulatedGCData.toString();
            }
        }

        // Dispatch setBestSensorForProxySensor outside synchronized (this) to eliminate
        // potential lock-order inversion with ProxySensor listeners (REQ-SEN-021.3).
        setBestSensorForProxySensor(sensorType);

        DeviceType registeredDevType = mySensor.getDevice() != null ? mySensor.getDevice().getDeviceType() : null;
        if (isWheelDevice(registeredDevType)) {
            attachWheelListenerToSensor(mySensor, sensorType);
        } else if (isFootPodDevice(registeredDevType)) {
            attachFootPodListenerToSensor(mySensor, sensorType);
        }

        if (gcData != null) {
            mSensorsSensor.newValue(gcData);
        }
        if (accumulatedGCData != null) {
            mAccumulatedSensorsSensor.newValue(accumulatedGCData);
        }
    }

    public synchronized List<MySensor> getAllButBestSensors() {
        LinkedList<MySensor> mySensorList = new LinkedList<>();

        for (SensorType sensorType : mAllSensorsMapMap.keySet()) {
            EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
            if (deviceMap != null) {
                for (DeviceType deviceType : deviceMap.keySet()) {
                    LinkedList<MySensor> sensors = deviceMap.get(deviceType);
                    if (sensors != null) {
                        mySensorList.addAll(sensors);
                    }
                }
            }
        }

        return mySensorList;
    }

    public synchronized List<MySensor> getAllSensors() {
        LinkedList<MySensor> mySensorList = new LinkedList<>();

        mySensorList.addAll(getSensors());
        mySensorList.addAll(getAllButBestSensors());

        return mySensorList;
    }

    public synchronized MySensor<?> getSensorForDeviceType(SensorType sensorType, DeviceType deviceType) {
        if (mAllSensorsMapMap == null || deviceType == null) return null;
        EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
        if (deviceMap == null) return null;
        LinkedList<MySensor> list = deviceMap.get(deviceType.canonical());
        if (list == null || list.isEmpty()) return null;
        return list.getFirst();
    }


    public void registerSensors(Collection<MySensor> sensorCollection) {
        if (DEBUG) Log.d(TAG, "registerSensors");

        for (MySensor mySensor : sensorCollection) {
            registerSensor(mySensor);
        }
    }

    public void unregisterSensor(MySensor mySensor) {
        if (DEBUG) Log.d(TAG, "unregisterSensor(" + mySensor.getSensorType() + ")");

        String gcData = null;
        final SensorType sensorType = mySensor.getSensorType();
        boolean shouldUpdateProxy = false;

        synchronized (this) {
            DeviceType rawDeviceType = mySensor.getDevice().getDeviceType();
            DeviceType deviceType = rawDeviceType != null ? rawDeviceType.canonical() : null;

            EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
            if (deviceMap != null) {
                LinkedList<MySensor> sensorList = deviceMap.get(deviceType);
                if (sensorList != null) {

                    boolean sensorRemoved = false;
                    sensorList.remove(mySensor);
                    MySensor newBestSensor = getBestSensor(sensorType);
                    if (newBestSensor == null) {
                        if (DEBUG) Log.d(TAG, "newBestSensor == null => proxy retained, source unbound");
                        // Retain ProxySensor in mSensorMap across unregister/register cycles (REQ-TRK-055.1)
                        sensorRemoved = true;
                    }

                    shouldUpdateProxy = true;

                    if (sensorRemoved) {
                        if (DEBUG) Log.d(TAG, "notifySensorRemoved");
                        gcData = computeGCDataLocked();
                    }
                }
            }
        }

        // Dispatch setBestSensorForProxySensor outside synchronized (this) to eliminate
        // potential lock-order inversion with ProxySensor listeners (REQ-SEN-021.3).
        if (shouldUpdateProxy) {
            setBestSensorForProxySensor(sensorType);
        }

        @SuppressWarnings("unchecked")
        MySensor.SensorListener<Object> wheelListener = (MySensor.SensorListener<Object>) mWheelSensorListeners.remove(mySensor);
        if (wheelListener != null) {
            @SuppressWarnings("unchecked")
            MySensor<Object> typedSensor = (MySensor<Object>) mySensor;
            typedSensor.removeSensorListener(wheelListener);
            notifyWheelSensorRemoved(resolveWheelSensorId(mySensor));
        }
        @SuppressWarnings("unchecked")
        MySensor.SensorListener<Object> footPodListener = (MySensor.SensorListener<Object>) mFootPodSensorListeners.remove(mySensor);
        if (footPodListener != null) {
            @SuppressWarnings("unchecked")
            MySensor<Object> typedSensor = (MySensor<Object>) mySensor;
            typedSensor.removeSensorListener(footPodListener);
            if (sensorType == SensorType.SPEED_mps || sensorType == SensorType.DISTANCE_m) {
                notifyFootPodSensorRemoved(resolveWheelSensorId(mySensor));
            }
        }

        if (gcData != null) {
            mSensorsSensor.newValue(gcData);
        }
    }

    public void unregisterSensors(Collection<MySensor> sensorCollection) {
        for (MySensor mySensor : sensorCollection) {
            unregisterSensor(mySensor);
        }
    }


    protected void setBestSensorForProxySensor(SensorType sensorType) {
        if (DEBUG) Log.d(TAG, "setBestSensorForProxySensor(" + sensorType.name() + ")");

        MySensor bestSensor;
        MySensor proxy;
        synchronized (this) {
            bestSensor = getBestSensor(sensorType);
            proxy = getSensor(sensorType);
        }

        // Invoke ProxySensor.setSourceSensor outside synchronized (this) (REQ-SEN-021.3, REQ-TRK-055.1)
        if (proxy instanceof ProxySensor) {
            seedMonotonicDistanceOnHandoff(sensorType, (ProxySensor<?>) proxy, bestSensor);
            ((ProxySensor) proxy).setSourceSensor(bestSensor);
        }
    }

    /**
     * Seeds an incoming higher-priority {@link SensorType#DISTANCE_m} or
     * {@link SensorType#DISTANCE_m_LAP} accumulator from the outgoing primary source strictly outside
     * {@code synchronized (this)} and strictly on priority-upgrade handoffs so cold-start or
     * indoor-to-outdoor takeovers never step distance backward while leaving lower-priority
     * diagnostic streams immutable on downward fallback ({@code REQ-FIL-100.2}, {@code REQ-SEN-021.3}).
     */
    @SuppressWarnings("unchecked")
    private void seedMonotonicDistanceOnHandoff(
            SensorType sensorType,
            ProxySensor<?> proxy,
            MySensor<?> bestSensor) {
        if (sensorType != SensorType.DISTANCE_m && sensorType != SensorType.DISTANCE_m_LAP) {
            return;
        }
        if (!(bestSensor instanceof MyAccumulatorSensor)) {
            return;
        }
        MyAccumulatorSensor<?> nextAcc = (MyAccumulatorSensor<?>) bestSensor;
        if (!(nextAcc.getZeroValue() instanceof Double)) {
            return;
        }
        MySensor<?> previousSource = proxy.getSourceSensor();
        if (previousSource == null || previousSource == bestSensor) {
            return;
        }
        MyDevice nextDevice = bestSensor.getDevice();
        MyDevice prevDevice = previousSource.getDevice();
        if (nextDevice == null || prevDevice == null) {
            return;
        }
        DeviceType nextType = nextDevice.getDeviceType();
        DeviceType prevType = prevDevice.getDeviceType();
        if (nextType == null || prevType == null
                || getPriorityRank(sensorType, nextType) >= getPriorityRank(sensorType, prevType)) {
            return;
        }
        Object prevRaw = (previousSource instanceof MyAccumulatorSensor)
                ? ((MyAccumulatorSensor<?>) previousSource).getCompositeValue()
                : previousSource.getValue();
        if (prevRaw instanceof Number) {
            double prevTotal = ((Number) prevRaw).doubleValue();
            if (Double.isFinite(prevTotal) && prevTotal > 0.0) {
                ((MyAccumulatorSensor<Double>) nextAcc).ensureAtLeast(prevTotal);
            }
        }
    }

    /**
     * Re-evaluates canonical primary {@link SensorType#HR} arbitration across registered Heart Rate
     * devices when a sensor's health transitions (valid HR arrival, staleness, flatline, or artifact
     * saturation), dispatching {@link ProxySensor#setSourceSensor} outside {@code synchronized (this)}
     * ({@code REQ-SET-126.3}, {@code REQ-SEN-021.3}, {@code ATT-9345}).
     */
    public void reevaluatePrimaryHrSensor() {
        setBestSensorForProxySensor(SensorType.HR);
    }

    protected synchronized MySensor getBestSensor(SensorType sensorType) {
        if (sensorType == SensorType.HR) {
            return getBestHrSensorLocked();
        }

        MySensor bestSensor = null;

        Collection<DeviceType> priorityList = getPriorityList(sensorType);

        if (priorityList == null) {
            EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
            if (deviceMap == null) {
                return null;  // sensorType not yet seen, so there will be no corresponding sensor
            } else {
                priorityList = deviceMap.keySet();
            }
        }

        for (DeviceType deviceType : priorityList) {
            bestSensor = getFirstSensor(sensorType, deviceType);
            if (bestSensor != null) {
                break;
            }
        }

        return bestSensor;
    }

    private MySensor getBestHrSensorLocked() {
        EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(SensorType.HR);
        if (deviceMap == null || deviceMap.isEmpty()) {
            return null;
        }
        List<MySensor<?>> candidates = new ArrayList<>();
        Collection<DeviceType> priorityList = getPriorityList(SensorType.HR);
        Collection<DeviceType> orderedTypes = priorityList != null ? priorityList : deviceMap.keySet();
        for (DeviceType deviceType : orderedTypes) {
            LinkedList<MySensor> sensorList = deviceMap.get(deviceType);
            if (sensorList != null) {
                for (MySensor sensor : sensorList) {
                    candidates.add(sensor);
                }
            }
        }
        return PrimaryHrSensorArbitrator.selectBestHrSensor(candidates);
    }

    protected synchronized MySensor getFirstSensor(SensorType sensorType, DeviceType deviceType) {
        if (deviceType == null) {
            return null;
        }
        EnumMap<DeviceType, LinkedList<MySensor>> deviceMap = mAllSensorsMapMap.get(sensorType);
        if (deviceMap != null) {
            LinkedList<MySensor> sensorList = deviceMap.get(deviceType.canonical());
            if (sensorList != null) {
                return sensorList.peekFirst();
            }
        }
        return null;
    }


    private synchronized String computeGCDataLocked() {
        if (DEBUG) Log.d(TAG, "computeGCDataLocked()");

        StringBuilder GCdata = new StringBuilder(EMPTY_GC_DATA);

        for (MySensor mySensor : getSensors()) {
            if (mySensor instanceof ProxySensor && getBestSensor(mySensor.getSensorType()) == null) {
                continue;
            }
            addGCSensor(mySensor.getSensorType(), GCdata);
        }
        if (DEBUG) Log.d(TAG, "updatedGCData: " + GCdata);
        return GCdata.toString();
    }

    @Override
    protected void onAccumulatorsReset() { super.onAccumulatorsReset(); resetAccumulatedSensors(); }

    /** Resets session-accumulated sensor metadata to currently bound live sensors outside lock ({@code REQ-SEN-043.4}, {@code REQ-SEN-021.3}). */
    public void resetAccumulatedSensors() {
        final String currentGcData;
        synchronized (this) {
            mAccumulatedSensorTypeSet.clear();
            mAccumulatedGCData = new StringBuilder(EMPTY_GC_DATA);
            for (MySensor mySensor : getSensors()) {
                if (mySensor instanceof ProxySensor && getBestSensor(mySensor.getSensorType()) == null) continue;
                SensorType sensorType = mySensor.getSensorType();
                if (sensorType == null || sensorType == SensorType.SENSORS || sensorType == SensorType.ACCUMULATED_SENSORS) continue;
                mAccumulatedSensorTypeSet.add(sensorType);
                addGCSensor(sensorType, mAccumulatedGCData);
            }
            currentGcData = mAccumulatedGCData.toString();
        }
        if (mAccumulatedSensorsSensor != null) mAccumulatedSensorsSensor.newValue(currentGcData);
    }

    /** Builds the 11-char GoldenCheetah {@code GCData} mask from {@code sensorTypes} ({@code REQ-SEN-043.4}, {@code REQ-SEN-043.5}). */
    public static String buildGCDataString(@androidx.annotation.Nullable Collection<SensorType> sensorTypes) {
        StringBuilder gcData = new StringBuilder(EMPTY_GC_DATA);
        if (sensorTypes != null) for (SensorType sensorType : sensorTypes) addGCSensor(sensorType, gcData);
        return gcData.toString();
    }

    private static void addGCSensor(@androidx.annotation.Nullable SensorType sensorType, StringBuilder gcDataString) {
        if (sensorType == null) return;

        switch (sensorType) {
            case TIME_TOTAL:
                gcDataString.setCharAt(0, 'T');
                break;
            case DISTANCE_m:
                gcDataString.setCharAt(1, 'D');
                break;
            case SPEED_mps:
                gcDataString.setCharAt(2, 'S');
                break;
            case POWER:
                gcDataString.setCharAt(3, 'P');
                break;
            case HR:
                gcDataString.setCharAt(4, 'H');
                break;
            case CADENCE:
                gcDataString.setCharAt(5, 'C');
                break;
            case TORQUE:
                gcDataString.setCharAt(6, 'N');
                break;
            case ALTITUDE:
                gcDataString.setCharAt(7, 'A');
                break;
            case LONGITUDE:
            case LATITUDE:
                gcDataString.setCharAt(8, 'G');
                break;
        }
    }

    public Object getInitialValue(SensorType sensorType) {
        if (DEBUG)
            Log.d(TAG, "getInitialValue: " + sensorType + ": " + mInitialValues.get(sensorType));

        return mInitialValues.get(sensorType);
    }

    public void setInitialValue(SensorType key, Object value) {
        if (DEBUG) Log.d(TAG, "setting key:" + Object.class + " value" + value);
        if (key == null) {
            return;
        }
        if (value == null) {
            mInitialValues.remove(key);
        } else {
            mInitialValues.put(key, value);
        }
    }

    /**
     * Returns the canonical priority array of {@link DeviceType}s for the given {@link SensorType},
     * or {@code null} if no explicit priority list is registered.
     *
     * @param sensorType the sensor type to query
     * @return the priority array of {@link DeviceType}s, or {@code null}
     */
    public static DeviceType[] getPriorityArray(SensorType sensorType) {
        if (sensorType == null) {
            return null;
        }
        switch (sensorType) {
            case SPEED_mps:
            case PACE_spm:
            case DISTANCE_m:
            case DISTANCE_m_LAP:
                return SPEED_PRIORITY;
            case CADENCE:
                return CADENCE_PRIORITY;
            case STRIDES:
                return STRIDES_PRIORITY;
            case VERTICAL_OSCILLATION:
            case GROUND_CONTACT_TIME:
            case GROUND_CONTACT_BALANCE:
            case STEP_LENGTH:
            case VERTICAL_RATIO:
                return RUNNING_DYNAMICS_PRIORITY;
            case ALTITUDE:
                return ALTITUDE_PRIORITY;
            case SLOPE:
            case VERTICAL_SPEED:
            case ASCENT:
            case DESCENT:
                return SLOPE_AND_VERTICAL_SPEED_PRIORITY;
            case ACCURACY:
            case BEARING:
            case LATITUDE:
            case LONGITUDE:
            case LINE_DISTANCE_m:
                return LOCATION_PRIORITY;
            case HRV_RMSSD:
            case HRV_DFA_A1:
            case HRV_ARTIFACT_RATE:
            case HRV_SDNN:
                return HRV_PRIORITY;
            default:
                return null;
        }
    }

    /**
     * Returns the 0-based canonical priority rank of {@code deviceType} for {@code sensorType}.
     * Lower values indicate higher operational priority in sensor redundancy resolution.
     * If {@code deviceType} is not in the priority array, returns a fallback rank of {@code 1000 + ordinal}.
     * If {@code deviceType} is {@code null}, returns {@link Integer#MAX_VALUE}.
     *
     * @param sensorType the sensor type being queried
     * @param deviceType the device type whose priority rank is requested
     * @return 0-based priority rank, fallback rank, or {@link Integer#MAX_VALUE}
     */
    public static int getPriorityRank(SensorType sensorType, DeviceType deviceType) {
        if (deviceType == null) {
            return Integer.MAX_VALUE;
        }
        DeviceType canonicalType = deviceType.canonical();
        DeviceType[] priority = getPriorityArray(sensorType);
        if (priority != null) {
            for (int i = 0; i < priority.length; i++) {
                if (priority[i] == canonicalType) {
                    return i;
                }
            }
        }
        return 1000 + canonicalType.ordinal();
    }
}
