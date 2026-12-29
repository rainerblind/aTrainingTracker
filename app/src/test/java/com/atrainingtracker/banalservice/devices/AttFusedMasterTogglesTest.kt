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
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying master axis toggles and pairing-free direct hardware availability
 * in [AttFusedPreferences] and [AttFusedAltitudePreferences] (`REQ-FIL-064.3`, `TST-FIL-064.3`, `ATT-9859`).
 */
class AttFusedMasterTogglesTest {

    private lateinit var context: Context
    private lateinit var sensorManager: SensorManager
    private lateinit var devicesDb: DevicesDatabaseManager
    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private val backingMap = mutableMapOf<String, Boolean>()

    @Before
    fun setUp() {
        backingMap.clear()
        context = mockk(relaxed = true)
        sensorManager = mockk(relaxed = true)
        devicesDb = mockk(relaxed = true)
        prefs = mockk(relaxed = true)
        editor = mockk(relaxed = true)

        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(context) } returns prefs
        every { prefs.getBoolean(any(), any()) } answers { backingMap[firstArg()] ?: secondArg() }
        every { prefs.edit() } returns editor
        every { editor.putBoolean(any(), any()) } answers {
            backingMap[firstArg()] = secondArg()
            editor
        }
        every { editor.apply() } returns Unit

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(context) } returns devicesDb
        every { devicesDb.getSmartphoneDeviceId(any()) } returns -1L
        every { devicesDb.isPaired(any()) } returns false

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED

        every { context.getSystemService(Context.SENSOR_SERVICE) } returns sensorManager
        every { sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockk<Sensor>(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun masterTogglesDefaultToTrueAndPersistIndependently() {
        assertTrue(AttFusedPreferences.isPositionFusionEnabled(context))
        assertTrue(AttFusedPreferences.isAltitudeFusionEnabled(context))
        assertTrue(AttFusedAltitudePreferences.isAltitudeFusionEnabled(context))

        AttFusedPreferences.setPositionFusionEnabled(context, false)
        assertFalse(AttFusedPreferences.isPositionFusionEnabled(context))
        assertTrue(AttFusedPreferences.isAltitudeFusionEnabled(context))

        AttFusedAltitudePreferences.setAltitudeFusionEnabled(context, false)
        assertFalse(AttFusedPreferences.isAltitudeFusionEnabled(context))
        assertFalse(AttFusedAltitudePreferences.isAltitudeFusionEnabled(context))

        AttFusedPreferences.setPositionFusionEnabled(context, true)
        assertTrue(AttFusedPreferences.isPositionFusionEnabled(context))
        assertFalse(AttFusedPreferences.isAltitudeFusionEnabled(context))
    }

    @Test
    fun directBarometerAndDemAvailableWithoutLegacyDevicePairing() {
        AttFusedAltitudePreferences.setDemEnabled(context, true)
        // Legacy Devices.db has ZERO paired devices (ALTITUDE_FROM_PRESSURE / ALTITUDE_FROM_POSITION unpaired).
        assertFalse(AttFusedAltitudePreferences.isBarometerAvailable(context))
        assertFalse(AttFusedAltitudePreferences.isDemAvailable(context))
        assertFalse(AttFusedAltitudePreferences.isEffectiveBarometerActive(context))
        assertFalse(AttFusedAltitudePreferences.isEffectiveDemActive(context))

        // Direct mode bypasses legacy pairing prerequisites and inspects hardware/permission directly.
        assertTrue(AttFusedAltitudePreferences.isDirectBarometerAvailable(context))
        assertTrue(AttFusedAltitudePreferences.isDirectDemAvailable(context))
        assertTrue(AttFusedAltitudePreferences.isDirectGpsAvailable(context))

        val directState = AttFusedAltitudePreferences.getDirectEffectiveState(context)
        assertTrue(directState.isBarometerActive)
        assertTrue(directState.isDemActive)
        assertFalse(directState.isGpsActive)
        assertTrue(directState.isSpeedActive)
    }

    @Test
    fun directBarometerUnavailableWhenHardwareSensorAbsent() {
        every { sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns null

        assertFalse(AttFusedAltitudePreferences.isDirectBarometerAvailable(context))
        assertFalse(AttFusedAltitudePreferences.isDirectEffectiveBarometerActive(context))
        assertFalse(AttFusedAltitudePreferences.getDirectEffectiveState(context).isBarometerActive)
    }

    @Test
    fun directDemAndGpsUnavailableWhenLocationPermissionRevoked() {
        every {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_DENIED
        AttFusedAltitudePreferences.setGpsEnabled(context, true)

        assertFalse(AttFusedAltitudePreferences.isDirectDemAvailable(context))
        assertFalse(AttFusedAltitudePreferences.isDirectGpsAvailable(context))
        assertFalse(AttFusedAltitudePreferences.isDirectEffectiveDemActive(context))
        assertFalse(AttFusedAltitudePreferences.isDirectEffectiveGpsActive(context))
    }

    @Test
    fun altitudeMasterToggleGatesDirectEffectiveStateToAllFalse() {
        AttFusedAltitudePreferences.setGpsEnabled(context, true)
        AttFusedPreferences.setAltitudeFusionEnabled(context, false)

        val state = AttFusedAltitudePreferences.getDirectEffectiveState(context)
        assertFalse(state.isBarometerActive)
        assertFalse(state.isDemActive)
        assertFalse(state.isGpsActive)
        assertFalse(state.isSpeedActive)
    }
}
