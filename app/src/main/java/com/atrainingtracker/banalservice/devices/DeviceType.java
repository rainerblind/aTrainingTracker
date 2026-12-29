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

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.SensorType;

import java.util.HashSet;
import java.util.Set;


public enum DeviceType {
    DUMMY(SensorType.TIME_TOTAL, BSportType.UNKNOWN, 1),
    ALL(SensorType.TIME_TOTAL, BSportType.UNKNOWN, 1),

    HRM(SensorType.HR, BSportType.UNKNOWN, 1),
    BIKE_SPEED(SensorType.SPEED_mps, BSportType.BIKE, BANALService.DEFAULT_BIKE_CALIBRATION_FACTOR),
    BIKE_CADENCE(SensorType.CADENCE, BSportType.BIKE, 1),
    BIKE_SPEED_AND_CADENCE(SensorType.SPEED_mps, BSportType.BIKE, BANALService.DEFAULT_BIKE_CALIBRATION_FACTOR),
    BIKE_POWER(SensorType.POWER, BSportType.BIKE, BANALService.DEFAULT_BIKE_CALIBRATION_FACTOR),
    RUN_SPEED(SensorType.SPEED_mps, BSportType.RUN, 1),
    ENVIRONMENT(SensorType.TEMPERATURE, BSportType.UNKNOWN, 1),

    SPEED_AND_LOCATION_GPS(SensorType.SPEED_mps, BSportType.UNKNOWN, 1),
    SPEED_AND_LOCATION_GOOGLE_FUSED(SensorType.SPEED_mps, BSportType.UNKNOWN, 1),
    /** Unified 3D ATT-Fused smartphone sensor ({@code REQ-FIL-065.1}, {@code ATT-9860}). */
    ATT_FUSED(SensorType.SPEED_mps, BSportType.UNKNOWN, 1),
    /** @deprecated Replaced by {@link #ATT_FUSED} ({@code ATT-9860}); retained for legacy shim &amp; alias ABI. */
    @Deprecated SPEED_AND_LOCATION_ATT_FUSED(SensorType.SPEED_mps, BSportType.UNKNOWN, 1),

    /** @deprecated Absorbed into {@link #ATT_FUSED} ({@code REQ-FIL-072}, {@code ATT-9957}); retained for historical ABI. */
    @Deprecated ALTITUDE_FROM_PRESSURE(SensorType.ALTITUDE, BSportType.UNKNOWN, 1),
    /** @deprecated Absorbed into {@link #ATT_FUSED} ({@code REQ-FIL-072}, {@code ATT-9957}); retained for historical ABI. */
    @Deprecated ALTITUDE_FROM_POSITION(SensorType.ALTITUDE, BSportType.UNKNOWN, 1),
    /** @deprecated Replaced by {@link #ATT_FUSED} ({@code ATT-9860}); retained for legacy shim &amp; alias ABI. */
    @Deprecated ALTITUDE_AND_SLOPE_ATT_FUSED(SensorType.ALTITUDE, BSportType.UNKNOWN, 1),


    SENSOR_MANAGER(SensorType.SENSORS, BSportType.UNKNOWN, 1),
    CLOCK(SensorType.TIME_TOTAL, BSportType.UNKNOWN, 1),
    BATTERY(SensorType.PHONE_BATTERY, BSportType.UNKNOWN, 1),
    VERTICAL_SPEED_AND_SLOPE(SensorType.VERTICAL_SPEED, BSportType.UNKNOWN, 1),
    CYCLING_POWER_METRICS(SensorType.POWER_TO_WEIGHT, BSportType.BIKE, 1),
    HRV_METRICS(SensorType.HRV_RMSSD, BSportType.UNKNOWN, 1),
    BIKE_RADAR(SensorType.RADAR_THREAT_COUNT, BSportType.BIKE, 1);   // only last one has ';' rest has ','!

    private final SensorType mainSensorType;
    private final BSportType sportType;
    private final double defaultCalibrationFactor;

    DeviceType(SensorType mainSensorType, BSportType sportType, double defaultCalibrationFactor) {
        this.mainSensorType = mainSensorType;
        this.sportType = sportType;
        this.defaultCalibrationFactor = defaultCalibrationFactor;
    }

    public static DeviceType[] getRemoteDeviceTypes(Protocol protocol) {
        switch (protocol) {
            case ANT_PLUS:
                return new DeviceType[]{HRM, RUN_SPEED, BIKE_SPEED, BIKE_CADENCE, BIKE_SPEED_AND_CADENCE, BIKE_POWER, ENVIRONMENT, BIKE_RADAR}; // add ALL?
            case BLUETOOTH_LE:
                return new DeviceType[]{HRM, RUN_SPEED, BIKE_SPEED, BIKE_CADENCE, BIKE_SPEED_AND_CADENCE, BIKE_POWER, BIKE_RADAR};
            default:
                return new DeviceType[]{HRM, RUN_SPEED, BIKE_SPEED, BIKE_CADENCE, BIKE_SPEED_AND_CADENCE, BIKE_POWER, BIKE_RADAR};
        }
    }

    public static com.dsi.ant.plugins.antplus.pcc.defines.DeviceType getAntPluginDeviceType(DeviceType deviceType) {
        switch (deviceType) {
            case HRM:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.HEARTRATE;
            case BIKE_SPEED:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.BIKE_SPD;
            case BIKE_CADENCE:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.BIKE_CADENCE;
            case BIKE_SPEED_AND_CADENCE:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.BIKE_SPDCAD;
            case BIKE_POWER:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.BIKE_POWER;
            case RUN_SPEED:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.STRIDE_SDM;
            case ENVIRONMENT:
                return com.dsi.ant.plugins.antplus.pcc.defines.DeviceType.ENVIRONMENT;
            default:
                return null;
        }
    }

    public static DeviceType getDeviceType(com.dsi.ant.plugins.antplus.pcc.defines.DeviceType deviceType) {
        switch (deviceType) {
            case HEARTRATE:
                return HRM;
            case BIKE_SPD:
                return BIKE_SPEED;
            case BIKE_CADENCE:
                return BIKE_CADENCE;
            case BIKE_SPDCAD:
                return BIKE_SPEED_AND_CADENCE;
            case BIKE_POWER:
                return BIKE_POWER;
            case STRIDE_SDM:
                return RUN_SPEED;
            case ENVIRONMENT:
                return ENVIRONMENT;
            default:
                return null;
        }
    }

    public static Set<DeviceType> getDeviceTypeList(SensorType sensorType) {
        Set<DeviceType> deviceTypes = new HashSet<>();

        switch (sensorType) {
            // no real sensor attached => not selectable
            case ACCUMULATED_SENSORS:
            case LAP_NR:
            case SENSORS:
                return null;

            case TIME_ACTIVE:
            case TIME_LAP:
            case TIME_OF_DAY:
            case TIME_TOTAL:
                deviceTypes.add(DeviceType.CLOCK);
                break;

            case PHONE_BATTERY:
            case BATTERY_REMAINING_TIME:
                deviceTypes.add(DeviceType.BATTERY);
                break;

            // all location sources
            case ACCURACY:
            case BEARING:
            case LINE_DISTANCE_m:
            case LATITUDE:
            case LONGITUDE:
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GPS);
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            case WORLD_YAW_RATE_radps:
            case ACTIVITY_AND_CARRIAGE_MODE:
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            // Unified ATT_FUSED (baro + DEM + GPS), external baro/temp, or raw GNSS altitude (REQ-FIL-072.2)
            case ALTITUDE:
                deviceTypes.add(DeviceType.ATT_FUSED);
                deviceTypes.add(DeviceType.ENVIRONMENT);
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GPS);
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED);
                break;

            case CADENCE:
                deviceTypes.add(DeviceType.BIKE_CADENCE);
                deviceTypes.add(DeviceType.BIKE_SPEED_AND_CADENCE);
                deviceTypes.add(DeviceType.BIKE_POWER);      // but not all
                deviceTypes.add(DeviceType.RUN_SPEED);
                deviceTypes.add(DeviceType.HRM);             // Polar H10 & Verity Sense live IMU only (REQ-CON-057.1)
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            // only run
            case CALORIES:                                   // TODO: but only for ant+ and when supported
                deviceTypes.add(DeviceType.RUN_SPEED);
                break;

            // Footpod or lowest-priority ATT_FUSED virtual step length / vertical ratio (REQ-FIL-075.2, TST-EXP-054.1)
            case STEP_LENGTH:
            case VERTICAL_RATIO:
                deviceTypes.add(DeviceType.RUN_SPEED);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            case STRIDES:
                deviceTypes.add(DeviceType.RUN_SPEED);
                deviceTypes.add(DeviceType.HRM);             // Polar H10 & Verity Sense live IMU only (REQ-CON-057.1)
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            // all devices that support speed / distance...
            case DISTANCE_m:
            case DISTANCE_m_LAP:
            case PACE_spm:
            case SPEED_mps:
                deviceTypes.add(DeviceType.BIKE_SPEED);
                deviceTypes.add(DeviceType.BIKE_SPEED_AND_CADENCE);
                deviceTypes.add(DeviceType.BIKE_POWER);      // but not all
                deviceTypes.add(DeviceType.RUN_SPEED);
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GPS);
                deviceTypes.add(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            // only HR (and per-device HRV metrics, REQ-HRV-050.1)
            case HR:
            case RR_INTERVAL:
            case HRV_RMSSD:
            case HRV_DFA_A1:
            case HRV_ARTIFACT_RATE:
            case HRV_SDNN:
                deviceTypes.add(DeviceType.HRM);
                break;

            // Running Dynamics: external chest strap (Polar H10) or smartphone hip-belt (ATT_FUSED, REQ-FIL-067.4)
            case VERTICAL_OSCILLATION:
            case GROUND_CONTACT_TIME:
                deviceTypes.add(DeviceType.HRM);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;
            // Ground Contact Balance: BLE Polar H10 200 Hz 3D sternum ACC (REQ-SET-149.4, capability-gated)
            // and confidence-gated smartphone waist-belt fallback (REQ-FIL-080.2)
            case GROUND_CONTACT_BALANCE:
                deviceTypes.add(DeviceType.HRM);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;

            // only in Power
            case PEDAL_POWER_BALANCE:
            case PEDAL_SMOOTHNESS_L:
            case PEDAL_SMOOTHNESS_R:
            case PEDAL_SMOOTHNESS:
            case POWER:
            case TORQUE:
            case TORQUE_EFFECTIVENESS_L:
            case TORQUE_EFFECTIVENESS_R:
                deviceTypes.add(DeviceType.BIKE_POWER);     // but not all
                break;

            case SLOPE:
            case VERTICAL_SPEED:
            case ASCENT:
            case DESCENT:
                deviceTypes.add(DeviceType.VERTICAL_SPEED_AND_SLOPE);
                deviceTypes.add(DeviceType.ATT_FUSED);
                break;
            case TEMPERATURE:
            case TEMPERATURE_MAX:
            case TEMPERATURE_MIN:
                deviceTypes.add(DeviceType.ENVIRONMENT);
                break;

            case RADAR_THREAT_COUNT:
            case RADAR_CLOSEST_DISTANCE_m:
            case RADAR_APPROACH_SPEED_mps:
            case RADAR_VEHICLE_COUNT:
            case RADAR_PASSING_DISTANCE_m:
            case RADAR_LARGE_VEHICLE_COUNT:
                deviceTypes.add(DeviceType.BIKE_RADAR);
                break;

        }

        return deviceTypes;
    }

    /** Normalizes deprecated split ATT-Fused constants to canonical {@link #ATT_FUSED} ({@code REQ-FIL-065.1}). */
    @NonNull
    public DeviceType canonical() {
        return (this == SPEED_AND_LOCATION_ATT_FUSED || this == ALTITUDE_AND_SLOPE_ATT_FUSED) ? ATT_FUSED : this;
    }

    /** Exception-free deserializer mapping legacy ATT-Fused aliases to {@link #ATT_FUSED} ({@code REQ-FIL-065.1}). */
    @Nullable
    public static DeviceType fromPersistedNameOrNull(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        if ("SPEED_AND_LOCATION_ATT_FUSED".equals(trimmed)
                || "ALTITUDE_AND_SLOPE_ATT_FUSED".equals(trimmed)
                || "ATT_FUSED".equals(trimmed)) {
            return ATT_FUSED;
        }
        try {
            return DeviceType.valueOf(trimmed).canonical();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** Exception-free deserializer returning {@code fallback} when {@code raw} is null, blank, or unrecognized. */
    @NonNull
    public static DeviceType fromPersistedName(@Nullable String raw, @NonNull DeviceType fallback) {
        DeviceType resolved = fromPersistedNameOrNull(raw);
        return resolved != null ? resolved : fallback;
    }

    public SensorType getMainSensorType() {
        return mainSensorType;
    }

    public BSportType getSportType() {
        return sportType;
    }

    public double getDefaultCalibrationFactor() {
        return defaultCalibrationFactor;
    }
}
