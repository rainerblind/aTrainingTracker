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

package com.atrainingtracker.banalservice.devices

import android.Manifest
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication

/**
 * Manages user toggles and hardware/pairing availability guards for ATT Odometry & 3D Fusion
 * (REQ-SEN-028.4, TST-SEN-028.5, REQ-FIL-064.3, ATT-9859).
 */
object AttFusedPreferences {
    const val KEY_POSITION_FUSION_ENABLED = "pref_att_fused_position_enabled"
    const val KEY_ALTITUDE_FUSION_ENABLED = "pref_att_fused_altitude_enabled"
    const val KEY_USE_GNSS = "pref_att_fused_use_gnss"
    const val KEY_USE_WHEEL = "pref_att_fused_use_wheel"
    const val KEY_USE_GYRO = "pref_att_fused_use_gyro"
    const val KEY_USE_AUTOCALIB = "pref_att_fused_use_autocalib"

    fun isPositionFusionEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_POSITION_FUSION_ENABLED, true)

    fun setPositionFusionEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(KEY_POSITION_FUSION_ENABLED, enabled).apply()
    }

    fun isAltitudeFusionEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ALTITUDE_FUSION_ENABLED, true)

    fun setAltitudeFusionEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(KEY_ALTITUDE_FUSION_ENABLED, enabled).apply()
    }

    fun isGnssEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_USE_GNSS, true)

    fun setGnssEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_USE_GNSS, enabled).apply()
    }

    fun isWheelEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_USE_WHEEL, true)

    fun setWheelEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_USE_WHEEL, enabled).apply()
    }

    fun isGyroEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_USE_GYRO, true)

    fun setGyroEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_USE_GYRO, enabled).apply()
    }

    fun isAutoCalibEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_USE_AUTOCALIB, false)

    fun setAutoCalibEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_USE_AUTOCALIB, enabled).apply()
    }

    /** Horizontal fusion preference payload for atomic unified persistence (`REQ-FIL-066.3`). */
    data class PositionConfig(
        val positionFusionEnabled: Boolean = true,
        val gnssEnabled: Boolean = true,
        val wheelEnabled: Boolean = true,
        val gyroEnabled: Boolean = true,
        val autoCalibEnabled: Boolean = false
    )

    /** Vertical fusion preference payload for atomic unified persistence (`REQ-FIL-066.3`). */
    data class AltitudeConfig(
        val altitudeFusionEnabled: Boolean = true,
        val barometerEnabled: Boolean = true,
        val demEnabled: Boolean = false,
        val gpsEnabled: Boolean = false,
        val speedEnabled: Boolean = true
    )

    /**
     * Atomically persists both horizontal and vertical ATT-Fused preferences in a single
     * `SharedPreferences.Editor.apply()` transaction so live [AttFusedDevice] preference observers
     * refresh once against a consistent state (`REQ-FIL-066.3`, `ATT-9861`).
     */
    fun saveUnifiedConfig(
        context: Context,
        position: PositionConfig?,
        altitude: AltitudeConfig?
    ) {
        if (position == null && altitude == null) return
        val editor = PreferenceManager.getDefaultSharedPreferences(context).edit()
        if (position != null) {
            editor.putBoolean(KEY_POSITION_FUSION_ENABLED, position.positionFusionEnabled)
            editor.putBoolean(KEY_USE_GNSS, position.gnssEnabled)
            editor.putBoolean(KEY_USE_WHEEL, position.wheelEnabled)
            editor.putBoolean(KEY_USE_GYRO, position.gyroEnabled)
            editor.putBoolean(KEY_USE_AUTOCALIB, position.autoCalibEnabled)
        }
        if (altitude != null) {
            editor.putBoolean(KEY_ALTITUDE_FUSION_ENABLED, altitude.altitudeFusionEnabled)
            editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_BAROMETER, altitude.barometerEnabled)
            editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_DEM, altitude.demEnabled)
            editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_GPS, altitude.gpsEnabled)
            editor.putBoolean(AttFusedAltitudePreferences.KEY_USE_SPEED, altitude.speedEnabled)
        }
        editor.apply()
    }

    // --- Guard Checks ---

    @Suppress("UnusedParameter")
    fun isGnssAvailable(context: Context): Boolean =
        TrainingApplication.havePermission(Manifest.permission.ACCESS_FINE_LOCATION)

    fun isWheelAvailable(context: Context): Boolean =
        DevicesDatabaseManager.getInstance(context).hasPairedWheelSpeedSensor()

    fun isGyroAvailable(context: Context): Boolean {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
        return sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    }

    fun isAutoCalibAvailable(context: Context): Boolean =
        isGnssAvailable(context) && isWheelAvailable(context)

    // --- Effective Active States ---

    fun isEffectiveGnssActive(context: Context): Boolean =
        isGnssEnabled(context) && isGnssAvailable(context)

    fun isEffectiveWheelActive(context: Context): Boolean =
        isWheelEnabled(context) && isWheelAvailable(context)

    fun isEffectiveGyroActive(context: Context): Boolean =
        isGyroEnabled(context) && isGyroAvailable(context)

    fun isEffectiveAutoCalibActive(context: Context): Boolean =
        isAutoCalibEnabled(context) && isAutoCalibAvailable(context)
}
