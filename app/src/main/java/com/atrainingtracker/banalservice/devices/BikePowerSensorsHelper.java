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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode;

/**
 * Created by rainer on 29.01.18.
 */

public class BikePowerSensorsHelper {

    /**
     * Package-scoped local broadcast dispatched when a BLE power meter's per-device pedal power
     * balance scaling mode changes in persistence (`REQ-CON-084.3`).
     */
    public static final String ACTION_POWER_BALANCE_SCALE_CHANGED =
            "com.atrainingtracker.banalservice.POWER_BALANCE_SCALE_CHANGED";

    /**
     * Integer extra carrying [BlePowerBalanceScaleMode.storageCode] on
     * {@link #ACTION_POWER_BALANCE_SCALE_CHANGED}.
     */
    public static final String EXTRA_POWER_BALANCE_SCALE_MODE =
            "com.atrainingtracker.banalservice.POWER_BALANCE_SCALE_MODE";

    /**
     * Shared monitor serializing read-modify-write updates to `bikePowerSensorFlags` across
     * `BTLEBikePowerDevice` (`0x2A65` feature reads & async balance auto-persistence) and
     * `DeviceDataRepository` user Saves so bits `0..15` and `16..17` never interleave (`REQ-CON-084.3`).
     */
    public static final Object BIKE_POWER_SENSOR_FLAGS_LOCK = new Object();

    /**
     * Downward-safe listener notifying cache layers (e.g. `DeviceDataRepository`) when
     * `BTLEBikePowerDevice` asynchronously persists an auto-detected or self-healed scaling mode
     * (`REQ-CON-084.3`, zero upward `ui.*` dependency).
     */
    public interface PowerBalanceScalePersistedListener {
        void onPowerBalanceScalePersisted(long deviceId, int mergedFlags);
    }

    private static volatile PowerBalanceScalePersistedListener sPowerBalanceScalePersistedListener;

    public static void setPowerBalanceScalePersistedListener(@Nullable PowerBalanceScalePersistedListener listener) {
        sPowerBalanceScalePersistedListener = listener;
    }

    public static void notifyPowerBalanceScalePersisted(long deviceId, int mergedFlags) {
        PowerBalanceScalePersistedListener listener = sPowerBalanceScalePersistedListener;
        if (listener != null) {
            try {
                listener.onPowerBalanceScalePersisted(deviceId, mergedFlags);
            } catch (Exception ignored) {
                // Isolate cache-listener failures from BLE/DB persistence paths.
            }
        }
    }

    private static final int POWER_BALANCE = 1;
    private static final int WHEEL_REVOLUTION_DATA = 1 << 1;
    private static final int CRANK_REVOLUTION_DATA = 1 << 2;
    private static final int EXTREME_MAGNITUDES = 1 << 3;
    private static final int EXTREME_ANGLES = 1 << 4;
    private static final int DEAD_SPOT_ANGLES = 1 << 5;
    private static final int ACCUMULATED_TORQUE = 1 << 6;
    private static final int ACCUMULATED_ENERGY = 1 << 7;

    private static final int TORQUE_DATA = 1 << 8;
    private static final int WHEEL_SPEED_DATA = 1 << 9;
    private static final int WHEEL_DISTANCE_DATA = 1 << 10;
    private static final int PEDAL_SMOOTHNESS = 1 << 11;
    private static final int TORQUE_EFFECTIVENESS = 1 << 12;
    private static final int OFFSET_COMPENSATION = 1 << 13;
    private static final int CRANK_LENGTH_ADJUSTMENT = 1 << 14;
    private static final int ENHANCED_OFFSET_COMPENSATION = 1 << 15;
    private static final int POWER_BALANCE_SCALE_SHIFT = 16;
    private static final int POWER_BALANCE_SCALE_MASK = 3 << POWER_BALANCE_SCALE_SHIFT;

    private static boolean isSensorSupported(int sensorFlags, int mask) {
        return (sensorFlags & mask) != 0;
    }

    public static boolean isPowerBalanceSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, POWER_BALANCE);
    }

    public static boolean isWheelRevolutionDataSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, WHEEL_REVOLUTION_DATA);
    }

    public static boolean isCrankRevolutionDataSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, CRANK_REVOLUTION_DATA);
    }

    public static boolean isExtremeMagnitudesSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, EXTREME_MAGNITUDES);
    }

    public static boolean isExtremeAnglesSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, EXTREME_ANGLES);
    }

    public static boolean isDeadSpotAnglesSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, DEAD_SPOT_ANGLES);
    }

    public static boolean isAccumulatedTorqueSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, ACCUMULATED_TORQUE);
    }

    public static boolean isAccumulatedEnergySupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, ACCUMULATED_ENERGY);
    }

    public static boolean isTorqueDataSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, TORQUE_DATA);
    }

    public static boolean isWheelSpeedDataSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, WHEEL_SPEED_DATA);
    }

    public static boolean isWheelDistanceDataSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, WHEEL_DISTANCE_DATA);
    }

    public static boolean isPedalSmoothnessSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, PEDAL_SMOOTHNESS);
    }

    public static boolean isTorqueEffectivenessSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, TORQUE_EFFECTIVENESS);
    }

    public static boolean isOffsetCompensationSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, OFFSET_COMPENSATION);
    }

    public static boolean isCrankLengthAdjustmentSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, CRANK_LENGTH_ADJUSTMENT);
    }

    public static boolean isEnhancedOffsetCompensationSupported(int sensorFlags) {
        return isSensorSupported(sensorFlags, ENHANCED_OFFSET_COMPENSATION);
    }

    private static int addSensorFlags(int leftSensorFlags, int rightSensorFlags) {
        return leftSensorFlags | rightSensorFlags;
    }

    public static int addPowerBalanceFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, POWER_BALANCE);
    }

    public static int addWheelRevolutionDataFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, WHEEL_REVOLUTION_DATA);
    }

    public static int addCrankRevolutionDataFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, CRANK_REVOLUTION_DATA);
    }

    public static int addExtremeMagnitudesFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, EXTREME_MAGNITUDES);
    }

    public static int addExtremeAnglesFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, EXTREME_ANGLES);
    }

    public static int addDeadSpotAnglesFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, DEAD_SPOT_ANGLES);
    }

    public static int addAccumulatedTorqueFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, ACCUMULATED_TORQUE);
    }

    public static int addAccumulatedEnergyFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, ACCUMULATED_ENERGY);
    }

    public static int addTorqueDataFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, TORQUE_DATA);
    }

    public static int addWheelSpeedDataFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, WHEEL_SPEED_DATA);
    }

    public static int addWheelDistanceDataFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, WHEEL_DISTANCE_DATA);
    }

    public static int addPedalSmoothnessFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, PEDAL_SMOOTHNESS);
    }

    public static int addTorqueEffectivenessFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, TORQUE_EFFECTIVENESS);
    }

    public static int addOffsetCompensationFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, OFFSET_COMPENSATION);
    }

    public static int addCrankLengthAdjustmentFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, CRANK_LENGTH_ADJUSTMENT);
    }

    public static int addEnhancedOffsetCompensationFlag(int sensorFlags) {
        return addSensorFlags(sensorFlags, ENHANCED_OFFSET_COMPENSATION);
    }

    /**
     * Decodes the persisted per-device BLE pedal power balance scaling mode from bits `16..17`
     * without disturbing hardware capability bits `0..15` (`REQ-CON-084.2`).
     */
    @NonNull
    public static BlePowerBalanceScaleMode getPowerBalanceScaleMode(int sensorFlags) {
        int code = (sensorFlags & POWER_BALANCE_SCALE_MASK) >>> POWER_BALANCE_SCALE_SHIFT;
        return BlePowerBalanceScaleMode.fromStorageCode(code);
    }

    /**
     * Returns [sensorFlags] with bits `16..17` updated to [mode] while preserving all other bits
     * (including hardware capability bits `0..15` such as `ATT-6077` bits `13..15`) (`REQ-CON-084.2`).
     */
    public static int withPowerBalanceScaleMode(int sensorFlags, @Nullable BlePowerBalanceScaleMode mode) {
        BlePowerBalanceScaleMode resolved =
                (mode != null) ? mode : BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT;
        int cleared = sensorFlags & ~POWER_BALANCE_SCALE_MASK;
        return cleared | ((resolved.getStorageCode() << POWER_BALANCE_SCALE_SHIFT) & POWER_BALANCE_SCALE_MASK);
    }
}
