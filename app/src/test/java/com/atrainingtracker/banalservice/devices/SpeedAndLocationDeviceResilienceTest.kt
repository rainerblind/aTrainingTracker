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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationManager
import android.location.LocationProvider
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import android.os.Handler
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying location provider resilience and exception shielding for
 * SpeedAndLocationDevice_GPS (REQ-STB-004, TST-STB-004, ATT-623, ATT-5492).
 */
class SpeedAndLocationDeviceResilienceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }

        mockkStatic(DevicesDatabaseManager::class)
        mockDevicesDbManager = mockk(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager
        every { mockDevicesDbManager.getSpeedAndLocationGPSDeviceId() } returns 101L

        mockLocationManager = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        every { mockContext.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockContext.packageName } returns "com.atrainingtracker"
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testGpsDevice_missingGpsProvider_initializesCleanlyWithoutCrashing() {
        // Arrange: "gps" provider does not exist on this device/environment
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns null

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert: device created successfully without throwing IllegalArgumentException
        assertNotNull(device)
        verify(exactly = 0) {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        }
    }

    @Test
    fun testGpsDevice_requestLocationUpdatesThrowsIllegalArgumentException_handledCleanly() {
        // Arrange: provider appears in getProvider, but requestLocationUpdates throws IllegalArgumentException
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider
        every {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        } throws IllegalArgumentException("provider \"gps\" does not exist")

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert: Exception caught and handled cleanly without bubbling up
        assertNotNull(device)
    }

    @Test
    fun testGpsDevice_requestLocationUpdatesThrowsSecurityException_handledCleanly() {
        // Arrange: permission revoked or missing while requesting updates
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider
        every {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        } throws SecurityException("Missing ACCESS_FINE_LOCATION permission")

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert: SecurityException caught cleanly
        assertNotNull(device)
    }

    @Test
    fun testGpsDevice_validProvider_registersLocationUpdatesAndShutsDownCleanly() {
        // Arrange: standard GPS provider available
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert
        verify(exactly = 1) {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, device)
        }

        // Act: shutdown
        device.shutDown()

        // Assert: updates removed
        verify(exactly = 1) {
            mockLocationManager.removeUpdates(device)
        }
    }

    @Test
    fun testGpsDevice_onProviderEnabled_handlesExceptionGracefully() {
        // Arrange: initial creation with provider present
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider

        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // When provider re-enables, requestLocationUpdates throws unexpected SecurityException
        every {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        } throws SecurityException("Permission temporarily unavailable")

        // Act: onProviderEnabled
        device.onProviderEnabled(LocationManager.GPS_PROVIDER)

        // Assert: no crash
        assertNotNull(device)
    }

    @Test
    fun testGpsDevice_getProviderThrowsSecurityException_handledCleanly() {
        // Arrange: LocationManager.getProvider throws SecurityException (e.g. missing fine location permission)
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } throws SecurityException("Missing ACCESS_FINE_LOCATION permission")

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert: device created safely without crashing; requests 0 updates
        assertNotNull(device)
        verify(exactly = 0) {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        }
    }

    @Test
    fun testGpsDevice_getProviderThrowsIllegalArgumentException_handledCleanly() {
        // Arrange: LocationManager.getProvider throws IllegalArgumentException
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } throws IllegalArgumentException("Invalid provider gps")

        // Act
        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Assert: device created safely without crashing; requests 0 updates
        assertNotNull(device)
        verify(exactly = 0) {
            mockLocationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), any<SpeedAndLocationDevice_GPS>())
        }
    }

    @Test
    fun testGpsDevice_onProviderEnabled_getProviderThrowsSecurityException_handledCleanly() {
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider

        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // When provider re-enables, getProvider throws SecurityException
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } throws SecurityException("Permission revoked")

        device.onProviderEnabled(LocationManager.GPS_PROVIDER)

        assertNotNull(device)
    }

    @Test
    fun testShutDown_handlesRemoveUpdatesExceptionGracefully() {
        // Arrange
        val mockProvider = mockk<LocationProvider>()
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider
        every { mockLocationManager.removeUpdates(any<SpeedAndLocationDevice_GPS>()) } throws RuntimeException("Remote dead service")

        val device = SpeedAndLocationDevice_GPS(mockContext, mockSensorManager)

        // Act: shutdown should not propagate exception
        device.shutDown()

        // Assert
        assertNotNull(device)
    }

    @Tst("TST-TRK-102.1")
    @Test
    fun applyFusedDistanceOverride_nonFiniteInfinityFallsBackSafely_tstTrk102_1() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getGpsAccuracyThreshold(any()) } returns 50.0f

        var nextOverride = Double.NaN
        val device = object : SpeedAndLocationDevice(mockContext, mockSensorManager, DeviceType.SPEED_AND_LOCATION_GPS) {
            override fun recordsRawLocationDirectly(): Boolean = true

            override fun resolveFusedDistanceIncrementMeters(
                location: Location?,
                dtMs: Long,
                rawChordMeters: Double
            ): Double = nextOverride
        }
        device.setWatchdogHandler(mockk<Handler>(relaxed = true))

        fun makeFix(timeMs: Long, lat: Double, speedMps: Float, distToNext: Float): Location =
            mockk(relaxed = true) {
                every { provider } returns "gps"
                every { time } returns timeMs
                every { latitude } returns lat
                every { longitude } returns 11.5
                every { accuracy } returns 5.0f
                every { hasSpeed() } returns true
                every { speed } returns speedMps
                every { distanceTo(any()) } returns distToNext
            }

        val fix0 = makeFix(1_000L, 48.0000, 5.0f, 10.0f)
        val fix1 = makeFix(3_000L, 48.0001, 5.0f, 10.0f)
        val fix2 = makeFix(5_000L, 48.0002, 5.0f, 10.0f)
        val fix3 = makeFix(7_000L, 48.0003, 5.0f, 10.0f)
        val fix4 = makeFix(9_000L, 48.0004, 5.0f, Float.NaN)
        val fix5 = makeFix(11_000L, 48.0005, 5.0f, 10.0f)

        device.onNewLocation(fix0) // initial moving fix (distance = 0.0)
        assertEquals(0.0, device.mDistanceSensor.value!!, 1e-6)

        // +Infinity override MUST fall back to raw chord (10.0 m) instead of poisoning distance with +Infinity
        nextOverride = Double.POSITIVE_INFINITY
        device.onNewLocation(fix1)
        assertTrue(device.mDistanceSensor.value!!.isFinite())
        assertEquals(10.0, device.mDistanceSensor.value!!, 1e-6)

        // -Infinity override MUST fall back to raw chord (10.0 m) instead of returning 0.0
        nextOverride = Double.NEGATIVE_INFINITY
        device.onNewLocation(fix2)
        assertEquals(20.0, device.mDistanceSensor.value!!, 1e-6)

        // NaN override MUST fall back to raw chord (10.0 m)
        nextOverride = Double.NaN
        device.onNewLocation(fix3)
        assertEquals(30.0, device.mDistanceSensor.value!!, 1e-6)

        // Finite positive override MUST be applied directly (12.5 m)
        nextOverride = 12.5
        device.onNewLocation(fix4)
        assertEquals(42.5, device.mDistanceSensor.value!!, 1e-6)

        // Non-finite fallbackDelta (fix4.distanceTo == NaN) + NaN override MUST clamp safeFallback to 0.0
        nextOverride = Double.NaN
        device.onNewLocation(fix5)
        assertTrue(device.mDistanceSensor.value!!.isFinite())
        assertEquals(42.5, device.mDistanceSensor.value!!, 1e-6)
    }
}
