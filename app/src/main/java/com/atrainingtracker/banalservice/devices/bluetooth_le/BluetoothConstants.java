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

package com.atrainingtracker.banalservice.devices.bluetooth_le;

import com.atrainingtracker.banalservice.devices.DeviceType;

import java.util.HashMap;
import java.util.UUID;

public class BluetoothConstants {


    private static final String SERVICE_HEART_RATE = "0000180d-0000-1000-8000-00805f9b34fb";
    private static final String SERVICE_RUNNING_SPEED_AND_CADENCE = "00001814-0000-1000-8000-00805f9b34fb";
    private static final String SERVICE_CYCLING_SPEED_AND_CADENCE = "00001816-0000-1000-8000-00805f9b34fb";
    private static final String SERVICE_CYCLING_POWER = "00001818-0000-1000-8000-00805f9b34fb";

    private static final String CHARACTERISTIC_HEART_RATE_MEASUREMENT = "00002a37-0000-1000-8000-00805f9b34fb";
    private static final String CHARACTERISTIC_CYCLING_POWER_MEASUREMENT = "00002a63-0000-1000-8000-00805f9b34fb";
    private static final String CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_MEASUREMENT = "00002a5b-0000-1000-8000-00805f9b34fb";
    private static final String CHARACTERISTIC_RUNNING_SPEED_AND_CADENCE_MEASUREMENT = "00002a53-0000-1000-8000-00805f9b34fb";
    private static final String SERVICE_DEVICE_INFORMATION = "0000180a-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_SERVICE_DEVICE_INFORMATION = UUID.fromString(SERVICE_DEVICE_INFORMATION);
    private static final String SERVICE_BATTERY = "0000180f-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_SERVICE_BATTERY = UUID.fromString(SERVICE_BATTERY);
    private static final String CHARACTERISTIC_CLIENT_CONFIG = "00002902-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_CLIENT_CONFIG = UUID.fromString(CHARACTERISTIC_CLIENT_CONFIG);
    private static final String CHARACTERISTIC_BATTERY = "00002a19-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_BATTERY_LEVEL = UUID.fromString(CHARACTERISTIC_BATTERY);
    private static final String CHARACTERISTIC_MANUFACTURER_NAME = "00002a29-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_MANUFACTURER_NAME = UUID.fromString(CHARACTERISTIC_MANUFACTURER_NAME);
    private static final String CHARACTERISTIC_MODEL_NUMBER = "00002a24-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_MODEL_NUMBER = UUID.fromString(CHARACTERISTIC_MODEL_NUMBER);
    private static final String CHARACTERISTIC_SERIAL_NUMBER = "00002a25-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_SERIAL_NUMBER = UUID.fromString(CHARACTERISTIC_SERIAL_NUMBER);
    private static final String CHARACTERISTIC_FIRMWARE_REVISION = "00002a26-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_FIRMWARE_REVISION = UUID.fromString(CHARACTERISTIC_FIRMWARE_REVISION);
    private static final String CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE = "00002a5c-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE = UUID.fromString(CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_FEATURE);
    private static final String CHARACTERISTIC_CYCLING_POWER_FEATURE = "00002a65-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE = UUID.fromString(CHARACTERISTIC_CYCLING_POWER_FEATURE);
    private static final String CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT = "00002a66-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT = UUID.fromString(CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT);

    // Garmin Varia Radar (ATT-5083 / REQ-CON-028, ATT-5095 / REQ-CON-030, ATT-5102 / REQ-CON-031, ATT-7543, ATT-7545)
    public static final String SERVICE_RADAR = "6a4e3200-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_SERVICE_RADAR = UUID.fromString(SERVICE_RADAR);
    public static final String SERVICE_GARMIN_MEMBER = "0000fe1f-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_SERVICE_GARMIN_MEMBER = UUID.fromString(SERVICE_GARMIN_MEMBER);
    public static final String CHARACTERISTIC_RADAR_LIGHT_CONTROL = "6a4e3202-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_CHARACTERISTIC_RADAR_LIGHT_CONTROL = UUID.fromString(CHARACTERISTIC_RADAR_LIGHT_CONTROL);
    public static final String CHARACTERISTIC_RADAR_V1 = "6a4e3203-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_CHARACTERISTIC_RADAR_V1 = UUID.fromString(CHARACTERISTIC_RADAR_V1);
    public static final String CHARACTERISTIC_RADAR_V2 = "6a4e3204-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_CHARACTERISTIC_RADAR_V2 = UUID.fromString(CHARACTERISTIC_RADAR_V2);
    // RearVue 820 Tail Light Control Service & Characteristics (ATT-7545 / REQ-CON-031)
    public static final String SERVICE_RADAR_CONTROL = "6a4e2f00-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_SERVICE_RADAR_CONTROL = UUID.fromString(SERVICE_RADAR_CONTROL);
    public static final String CHARACTERISTIC_RADAR_CONTROL_WRITE = "6a4e2f11-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_CHARACTERISTIC_RADAR_CONTROL_WRITE = UUID.fromString(CHARACTERISTIC_RADAR_CONTROL_WRITE);
    public static final String CHARACTERISTIC_RADAR_CONTROL_NOTIFY = "6a4e2f14-667b-11e3-949a-0800200c9a66";
    public static final UUID UUID_CHARACTERISTIC_RADAR_CONTROL_NOTIFY = UUID.fromString(CHARACTERISTIC_RADAR_CONTROL_NOTIFY);

    // Polar PFTP & PMD Services for offline recording discovery (ATT-7923, REQ-SET-108)
    public static final String SERVICE_POLAR_PFTP = "0000feee-0000-1000-8000-00805f9b34fb";
    public static final UUID UUID_SERVICE_POLAR_PFTP = UUID.fromString(SERVICE_POLAR_PFTP);
    public static final String SERVICE_POLAR_PMD = "fb005c80-02e7-f387-1cad-8acd2d8df0c8";
    public static final UUID UUID_SERVICE_POLAR_PMD = UUID.fromString(SERVICE_POLAR_PMD);

    private static final HashMap<DeviceType, UUID> SERVICE_UUIDS = new HashMap<DeviceType, UUID>();
    private static final HashMap<DeviceType, UUID> CHARACTERISTIC_MEASUREMENT_UUIDS = new HashMap<DeviceType, UUID>();

    static {
        SERVICE_UUIDS.put(DeviceType.HRM, UUID.fromString(SERVICE_HEART_RATE));
        SERVICE_UUIDS.put(DeviceType.RUN_SPEED, UUID.fromString(SERVICE_RUNNING_SPEED_AND_CADENCE));
        SERVICE_UUIDS.put(DeviceType.BIKE_SPEED_AND_CADENCE, UUID.fromString(SERVICE_CYCLING_SPEED_AND_CADENCE));
        SERVICE_UUIDS.put(DeviceType.BIKE_SPEED, UUID.fromString(SERVICE_CYCLING_SPEED_AND_CADENCE));   // in BT_LE, a bike speed sensor is essentially a combined sensor without cadence
        SERVICE_UUIDS.put(DeviceType.BIKE_CADENCE, UUID.fromString(SERVICE_CYCLING_SPEED_AND_CADENCE));   // in BT_LE, a bike cadence sensor is essentially a combined sensor without speed
        SERVICE_UUIDS.put(DeviceType.BIKE_POWER, UUID.fromString(SERVICE_CYCLING_POWER));
        SERVICE_UUIDS.put(DeviceType.BIKE_RADAR, UUID_SERVICE_RADAR);

        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.HRM, UUID.fromString(CHARACTERISTIC_HEART_RATE_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.RUN_SPEED, UUID.fromString(CHARACTERISTIC_RUNNING_SPEED_AND_CADENCE_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.BIKE_SPEED_AND_CADENCE, UUID.fromString(CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.BIKE_SPEED, UUID.fromString(CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.BIKE_CADENCE, UUID.fromString(CHARACTERISTIC_CYCLING_SPEED_AND_CADENCE_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.BIKE_POWER, UUID.fromString(CHARACTERISTIC_CYCLING_POWER_MEASUREMENT));
        CHARACTERISTIC_MEASUREMENT_UUIDS.put(DeviceType.BIKE_RADAR, UUID_CHARACTERISTIC_RADAR_V1);
    }

    public static UUID getServiceUUID(DeviceType deviceType) {
        return SERVICE_UUIDS.get(deviceType);
    }

    public static UUID getCharacteristicUUID(DeviceType deviceType) {
        return CHARACTERISTIC_MEASUREMENT_UUIDS.get(deviceType);
    }
}
