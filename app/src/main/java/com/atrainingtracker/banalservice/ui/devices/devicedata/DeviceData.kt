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

package com.atrainingtracker.banalservice.ui.devices.devicedata

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.devices.bluetooth_le.BleBatteryLevelValidator
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.banalservice.sensor.HrModality
import com.atrainingtracker.banalservice.sensor.PrimaryHrSensorArbitrator
import com.atrainingtracker.trainingtracker.database.WheelPosition
import java.util.Locale

/**
 * Returns true if [deviceType] represents a physical bike wheel speed sensor
 * supporting Front/Rear mounting position tracking (`REQ-SEN-029`, `REQ-SEN-031`).
 */
fun isWheelSpeedSensor(deviceType: DeviceType): Boolean =
    deviceType == DeviceType.BIKE_SPEED || deviceType == DeviceType.BIKE_SPEED_AND_CADENCE


/**
 * Simple class to hold the data from the cursor of the database.
 */
data class DeviceRawData(
    val id: Long,
    val protocol: Protocol,
    val deviceType: DeviceType,
    val lastSeen: String?,
    val batteryPercentage: Int,
    val manufacturer: String?,
    val deviceName: String?,
    val isPaired: Boolean,
    val calibrationValue: Double?,
    val linkedEquipment: List<String>,
    val availableEquipment: List<String>,
    val powerFeaturesFlags: Int?,
    val linkedSportTypes: List<String> = emptyList(),
    val baselineCircumference: Double? = null,
    val polarH10OfflineRecording: Boolean = true,
    val polarLiveImuEnabled: Boolean = false,
    val polarPpiEnabled: Boolean = false,
    val linkedWheelPositions: Map<String, WheelPosition> = emptyMap(),
    val wheelPositionConflicts: Map<String, Map<WheelPosition, String>> = emptyMap(),
    val btAddress: String? = null,
    val footPodAutoCalibrate: Boolean = true,
    val crankLengthMm: Double? = null
)

/**
 * Common class for the UI stuff
 */
data class DeviceUiData(
    // identical to the raw data
    val id: Long,
    val protocol: Protocol,
    val deviceType: DeviceType,
    val lastSeen: String?,
    val manufacturer: String,
    val deviceName: String,
    val isPaired: Boolean,
    val linkedEquipment: List<String>,
    val availableEquipment: List<String>,
    val powerFeaturesFlags: Int?,
    val batteryPercentage: Int,
    val linkedSportTypes: List<String> = emptyList(),

    // derived from the raw data
    val deviceTypeIconRes: Int,
    val batteryStatusIconRes: Int,
    val onEquipmentResId: Int,

    // Specialized properties that can be null
    val wheelCircumference: Int?,
    val calibrationFactor: Double?,
    val powerFeatures: BikePowerFeatures?,
    val baselineCircumference: Double? = null,
    val polarH10OfflineRecording: Boolean = true,

    // stuff that we don't get from the database but from the devices itself.
    val isConnected: Boolean,
    val mainValue: String?,
    val allValues: List<String>?,
    val isNewlyDiscovered: Boolean = false,
    val polarLiveImuEnabled: Boolean = false,
    val polarPpiEnabled: Boolean = false,
    val linkedWheelPositions: Map<String, WheelPosition> = emptyMap(),
    val wheelPositionConflicts: Map<String, Map<WheelPosition, String>> = emptyMap(),
    val btAddress: String? = null,
    val hrModality: HrModality? = null,
    val capabilitySubtitle: String? = null,
    val footPodAutoCalibrate: Boolean = true,
    val crankLengthMm: Double? = null
)

// --- THE NEW, SIMPLIFIED FACTORY ---
fun raw2UiDeviceData(rawData: DeviceRawData, context: Context): DeviceUiData {
    // Determine the specialized values first
    val wheelCircumference = when (rawData.deviceType) {
        DeviceType.BIKE_SPEED, DeviceType.BIKE_SPEED_AND_CADENCE, DeviceType.BIKE_POWER ->
            rawData.calibrationValue?.let { (it * 1000).toInt() }
        else -> null
    }

    val calibrationFactor = when (rawData.deviceType) {
        DeviceType.RUN_SPEED -> rawData.calibrationValue
        else -> null
    }

    val powerFeatures = if (rawData.deviceType == DeviceType.BIKE_POWER) {
        BikePowerFeatures.fromFeatureFlags(rawData.powerFeaturesFlags)
    } else {
        null
    }

    val onEquipmentResId = when (rawData.deviceType) {
        DeviceType.BIKE_SPEED, DeviceType.BIKE_SPEED_AND_CADENCE, DeviceType.BIKE_CADENCE, DeviceType.BIKE_POWER -> R.string.devices_on_bikes_text
        DeviceType.RUN_SPEED -> R.string.devices_on_shoes_text
        else -> R.string.devices_on_equipment_text
    }

    // for smartphone devices, we get the battery percentage from the system
    val batteryPercentage = when (rawData.protocol) {
        Protocol.SMARTPHONE -> BleBatteryLevelValidator.normalizeBatteryPercentage(
            getSmartphoneBatteryPercentage(context)
        )
        else -> BleBatteryLevelValidator.normalizeBatteryPercentage(rawData.batteryPercentage)
    }

    val hrModality = if (rawData.deviceType == DeviceType.HRM) {
        PrimaryHrSensorArbitrator.resolveModality(
            protocol = rawData.protocol,
            deviceType = rawData.deviceType,
            deviceName = rawData.deviceName,
            manufacturer = rawData.manufacturer,
            macAddress = rawData.btAddress,
            context = context
        )
    } else {
        null
    }


    val capabilitySubtitle = if (rawData.deviceType.canonical() == DeviceType.ATT_FUSED) {
        runCatching {
            formatAttFusedCapabilitySubtitle(
                context = context,
                positionEnabled = AttFusedPreferences.isPositionFusionEnabled(context),
                altitudeEnabled = AttFusedPreferences.isAltitudeFusionEnabled(context)
            )
        }.getOrNull()
    } else {
        null
    }

    // Now, construct the single DeviceUiData object
    return DeviceUiData(
        id = rawData.id,
        protocol = rawData.protocol,
        deviceType = rawData.deviceType,
        lastSeen = rawData.lastSeen,
        manufacturer = formatDeviceManufacturer(rawData, context),
        deviceName = rawData.deviceName ?: context.getString(R.string.devices_unknown_device),
        isPaired = rawData.isPaired,
        linkedEquipment = rawData.linkedEquipment,
        availableEquipment = rawData.availableEquipment,
        powerFeaturesFlags = rawData.powerFeaturesFlags,
        batteryPercentage = batteryPercentage,

        deviceTypeIconRes = getIconId(rawData.deviceType, rawData.protocol),
        batteryStatusIconRes = getBatteryStatusIconRes(batteryPercentage),
        onEquipmentResId = onEquipmentResId,

        wheelCircumference = wheelCircumference,
        calibrationFactor = calibrationFactor,
        powerFeatures = powerFeatures,
        baselineCircumference = rawData.baselineCircumference,
        polarH10OfflineRecording = rawData.polarH10OfflineRecording,

        // set by observing the devices
        isConnected = false,
        mainValue = null,
        allValues = null,
        linkedSportTypes = rawData.linkedSportTypes,
        polarLiveImuEnabled = rawData.polarLiveImuEnabled,
        polarPpiEnabled = rawData.polarPpiEnabled,
        linkedWheelPositions = rawData.linkedWheelPositions,
        wheelPositionConflicts = rawData.wheelPositionConflicts,
        btAddress = rawData.btAddress,
        hrModality = hrModality,
        capabilitySubtitle = capabilitySubtitle,
        footPodAutoCalibrate = rawData.footPodAutoCalibrate,
        crankLengthMm = rawData.crankLengthMm
    )
}

/**
 * Formats a concise localized capability subtitle summarizing the active horizontal/vertical fusion
 * axes for the unified `DeviceType.ATT_FUSED` smartphone sensor card (`REQ-FIL-066.1`, `ATT-9861`).
 */
internal fun formatAttFusedCapabilitySubtitle(
    context: Context,
    positionEnabled: Boolean,
    altitudeEnabled: Boolean
): String {
    val resId = when {
        positionEnabled && altitudeEnabled -> R.string.device_att_fused_capabilities_both
        positionEnabled -> R.string.device_att_fused_capabilities_position_only
        altitudeEnabled -> R.string.device_att_fused_capabilities_altitude_only
        else -> R.string.device_att_fused_capabilities_none
    }
    return context.getString(resId)
}

/**
 * Formats the display manufacturer for [rawData], enforcing canonical virtual-sensor attribution
 * (`"a Training Tracker"` with preserved lowercase `'a'` for fused/DEM sensors and `"Google"` for
 * Google Fused Location) while normalizing phone OEM brands and localized unknown placeholders
 * (`ATT-8111`).
 */
@Suppress("DEPRECATION")
internal fun formatDeviceManufacturer(rawData: DeviceRawData, context: Context): String {
    val override = if (rawData.protocol == Protocol.SMARTPHONE) {
        when (rawData.deviceType) {
            DeviceType.ATT_FUSED,
            DeviceType.SPEED_AND_LOCATION_ATT_FUSED,
            DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED,
            DeviceType.ALTITUDE_FROM_POSITION -> Manufacturer.MANUFACTURER_A_TRAINING_TRACKER
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED -> Manufacturer.MANUFACTURER_GOOGLE
            else -> null
        }
    } else {
        null
    }
    if (override != null) return override
    val base = if (rawData.protocol == Protocol.SMARTPHONE) {
        rawData.manufacturer?.takeIf { it.isNotBlank() } ?: context.getString(R.string.devices_unknown_manufacturer)
    } else {
        rawData.manufacturer ?: context.getString(R.string.devices_unknown_manufacturer)
    }
    return if (base == Manufacturer.MANUFACTURER_A_TRAINING_TRACKER) {
        base
    } else {
        base.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }
}

// Helper to get the smartphone battery percentage
fun getSmartphoneBatteryPercentage(context: Context): Int {
    // Create an IntentFilter for battery changed events.
    val intentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    // Register a null receiver to get the sticky intent.
    val batteryStatus: Intent? = context.registerReceiver(null, intentFilter)

    // Get the current battery level and the scale.
    val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1

    // If either value is invalid, return an error code (e.g., -1).
    if (level == -1 || scale == -1 || scale == 0) {
        return -1
    }

    // Calculate the percentage.
    return (level / scale.toFloat() * 100).toInt()
}

/**
 * Represents the decoded features of a Bike Power sensor.
 * This provides a clean, readable API for the rest of the app
 * to query the capabilities of a power meter.
 */
data class BikePowerFeatures(
    // given by the device
    val pedalPowerBalanceSupported: Boolean = false,
    val wheelRevolutionDataSupported: Boolean = false,
    val crankRevolutionDataSupported: Boolean = false,
    val extremaMagnitudesSupported: Boolean = false,
    val extremaAnglesSupported: Boolean = false,
    val deadSpotAnglesSupported: Boolean = false,
    val accumulatedTorqueSupported: Boolean = false,
    val accumulatedEnergySupported: Boolean = false,
    val torqueDataSupported: Boolean = false,
    val wheelSpeedDataSupported: Boolean = false,
    val wheelDistanceDataSupported: Boolean = false,
    val pedalSmoothnessSupported: Boolean = false,
    val torqueEffectivenessSupported: Boolean = false,
    val offsetCompensationSupported: Boolean = false,
    val crankLengthAdjustmentSupported: Boolean = false,
    val enhancedOffsetCompensationSupported: Boolean = false,
    val powerBalanceScaleMode: BlePowerBalanceScaleMode = BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT
) {
    /**
     * A companion object to hold the logic for creating an instance
     * from the raw integer value stored in the database.
     */
    companion object {

        /**
         * Creates a [BikePowerFeatures] instance from a raw integer flag.
         * @param featureFlags The integer value from the database representing the feature bits.
         */
        fun fromFeatureFlags(featureFlags: Int?): BikePowerFeatures {
            if (featureFlags == null) {
                return BikePowerFeatures()
            }
            return BikePowerFeatures(
                pedalPowerBalanceSupported = BikePowerSensorsHelper.isPowerBalanceSupported(featureFlags),
                wheelRevolutionDataSupported = BikePowerSensorsHelper.isWheelRevolutionDataSupported(featureFlags),
                crankRevolutionDataSupported = BikePowerSensorsHelper.isCrankRevolutionDataSupported(featureFlags),
                extremaMagnitudesSupported = BikePowerSensorsHelper.isExtremeMagnitudesSupported(featureFlags),
                extremaAnglesSupported = BikePowerSensorsHelper.isExtremeAnglesSupported(featureFlags),
                deadSpotAnglesSupported = BikePowerSensorsHelper.isDeadSpotAnglesSupported(featureFlags),
                accumulatedTorqueSupported = BikePowerSensorsHelper.isAccumulatedTorqueSupported(featureFlags),
                accumulatedEnergySupported = BikePowerSensorsHelper.isAccumulatedEnergySupported(featureFlags),
                torqueDataSupported = BikePowerSensorsHelper.isTorqueDataSupported(featureFlags),
                wheelSpeedDataSupported = BikePowerSensorsHelper.isWheelSpeedDataSupported(featureFlags),
                wheelDistanceDataSupported = BikePowerSensorsHelper.isWheelDistanceDataSupported(featureFlags),
                pedalSmoothnessSupported = BikePowerSensorsHelper.isPedalSmoothnessSupported(featureFlags),
                torqueEffectivenessSupported = BikePowerSensorsHelper.isTorqueEffectivenessSupported(featureFlags),
                offsetCompensationSupported = BikePowerSensorsHelper.isOffsetCompensationSupported(featureFlags),
                crankLengthAdjustmentSupported = BikePowerSensorsHelper.isCrankLengthAdjustmentSupported(featureFlags),
                enhancedOffsetCompensationSupported =
                    BikePowerSensorsHelper.isEnhancedOffsetCompensationSupported(featureFlags),
                powerBalanceScaleMode = BikePowerSensorsHelper.getPowerBalanceScaleMode(featureFlags)
            )
        }
    }
}

data class PowerFeatureDisplay(
    val name: String,
    val isDeemphasized: Boolean
)

private const val BATTERY_ICON_FULL_MIN = 80
private const val BATTERY_ICON_GOOD_MIN = 60
private const val BATTERY_ICON_OK_MIN = 40
private const val BATTERY_ICON_LOW_MIN = 20

fun getBatteryStatusIconRes(batteryStatusPercentage: Int): Int {
    if (!BleBatteryLevelValidator.isValidBatteryPercentage(batteryStatusPercentage)) {
        return R.drawable.stat_sys_battery_unknown
    }
    return when {
        batteryStatusPercentage >= BATTERY_ICON_FULL_MIN -> R.drawable.stat_sys_battery_80
        batteryStatusPercentage >= BATTERY_ICON_GOOD_MIN -> R.drawable.stat_sys_battery_60
        batteryStatusPercentage >= BATTERY_ICON_OK_MIN -> R.drawable.stat_sys_battery_40
        batteryStatusPercentage >= BATTERY_ICON_LOW_MIN -> R.drawable.stat_sys_battery_20
        else -> R.drawable.stat_sys_battery_10
    }
}


@Suppress("DEPRECATION")
fun getIconId(deviceType: DeviceType, protocol: Protocol): Int {
    return when (protocol) {
        Protocol.ANT_PLUS -> {
            when (deviceType) {
                DeviceType.HRM -> R.drawable.hr
                DeviceType.BIKE_SPEED -> R.drawable.bike_spd
                DeviceType.BIKE_CADENCE -> R.drawable.bike_cad
                DeviceType.BIKE_SPEED_AND_CADENCE -> R.drawable.bike_speed_and_cadence
                DeviceType.BIKE_POWER -> R.drawable.bike_pwr
                DeviceType.RUN_SPEED -> R.drawable.run_spd
                DeviceType.BIKE_RADAR -> R.drawable.bike_radar
                DeviceType.ENVIRONMENT -> R.drawable.temp
                else -> protocol.iconId
            }
        }

        Protocol.BLUETOOTH_LE -> when (deviceType) {
            DeviceType.HRM -> R.drawable.bt_hr
            DeviceType.BIKE_SPEED -> R.drawable.bt_bike_spd
            DeviceType.BIKE_CADENCE -> R.drawable.bt_bike_cad
            DeviceType.BIKE_SPEED_AND_CADENCE -> R.drawable.bt_bike_speed_and_cadence
            DeviceType.BIKE_POWER -> R.drawable.bt_bike_pwr
            DeviceType.BIKE_RADAR -> R.drawable.bt_bike_radar
            DeviceType.RUN_SPEED -> R.drawable.bt_run
            else -> protocol.iconId
        }

        Protocol.SMARTPHONE -> when (deviceType.canonical()) {
            DeviceType.SPEED_AND_LOCATION_GPS -> R.drawable.ic_location
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED -> R.drawable.ic_navigation_arrow
            DeviceType.ATT_FUSED -> R.drawable.ic_att_fused
            DeviceType.ALTITUDE_FROM_PRESSURE -> R.drawable.ic_altitude
            DeviceType.ALTITUDE_FROM_POSITION -> R.drawable.ic_altitude
            else -> protocol.iconId
        }

        else -> protocol.iconId
    }
}
