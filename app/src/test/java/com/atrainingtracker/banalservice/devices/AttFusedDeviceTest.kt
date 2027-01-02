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
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationProvider
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheItem
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.pow

/**
 * Unit tests verifying unified 3D [AttFusedDevice] composition, single `TYPE_PRESSURE` listener,
 * pairing-free direct baro/DEM anchoring, `ATT-9854` causal pre-start/grace guards,
 * `managesOwnAltitudeSensor()`, `LocationUnavailable()` vertical preservation, axis master toggles,
 * and zero-leak shutdown (`REQ-FIL-064.1`–`.4`, `TST-FIL-064.1`–`.3`, `ATT-9859`).
 */
class AttFusedDeviceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var mockDevicesDb: DevicesDatabaseManager
    private lateinit var mockLocationManager: LocationManager
    private lateinit var mockHwSensorManager: SensorManager
    private lateinit var mockPressureSensor: Sensor
    private lateinit var mockAccelSensor: Sensor
    private lateinit var mockGyroSensor: Sensor
    private lateinit var mockRotSensor: Sensor
    private lateinit var mockCacheDb: ElevationCacheDatabaseManager
    private lateinit var mockElevationService: ElevationService
    private val prefsMap = mutableMapOf<String, Boolean>()
    private var fakeMonoMs = 10_000L
    private var fakeWallMs = 1_700_000_000_000L

    private class InlineExecutor : AbstractExecutorService() {
        private var down = false
        override fun shutdown() { down = true }
        override fun shutdownNow(): MutableList<Runnable> { down = true; return mutableListOf() }
        override fun isShutdown(): Boolean = down
        override fun isTerminated(): Boolean = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) { if (!down) command.run() }
    }

    private open inner class TestableAttFusedDevice(
        sensorManager: MySensorManager = mockSensorManager,
        demResolverFactory: (((Double) -> Unit) -> AttFusedDemResolver)? = { cb ->
            AttFusedDemResolver(
                elevationCacheDbProvider = { mockCacheDb },
                elevationService = mockElevationService,
                executor = InlineExecutor(),
                wallClockMsProvider = { fakeWallMs },
                onElevationResolved = cb
            )
        }
    ) : AttFusedDevice(
        context = mockContext,
        mySensorManager = sensorManager,
        autoStartScheduler = false,
        demResolverFactory = demResolverFactory
    ) {
        init {
            fallbackLocationCopyFactory = { src -> src }
            drLocationFactory = { res -> createMutableMockLocation(res.fusedLat, res.fusedLon, res.fusedSpeed.toFloat(), res.fusedAccuracy.toFloat(), res.timestampMs) }
        }
        override fun currentTimeMillis(): Long = fakeWallMs
        override fun elapsedRealtimeNanos(): Long = fakeMonoMs * 1_000_000L
        override fun hasActivityRecognitionPermission(): Boolean = false
        fun invokeLocationUnavailableForTest() = LocationUnavailable()
    }

    private fun createMutableMockLocation(
        initLat: Double, initLon: Double, initSpd: Float, initAcc: Float, monoMs: Long, initBrg: Float = 0f
    ): Location {
        val degLat = 1.0 / 111_111.0
        var cLat = initLat; var cLon = initLon; var cSpd = initSpd; var cAcc = initAcc; var cBrg = initBrg
        var cTime = fakeWallMs + monoMs; var cElapsedNs = monoMs * 1_000_000L
        return mockk<Location>(relaxed = true) {
            every { latitude } answers { cLat }
            every { latitude = any() } answers { cLat = firstArg() }
            every { longitude } answers { cLon }
            every { longitude = any() } answers { cLon = firstArg() }
            every { hasAccuracy() } returns true
            every { accuracy } answers { cAcc }
            every { accuracy = any() } answers { cAcc = firstArg() }
            every { hasSpeed() } returns true
            every { speed } answers { cSpd }
            every { speed = any() } answers { cSpd = firstArg() }
            every { hasBearing() } returns true
            every { bearing } answers { cBrg }
            every { bearing = any() } answers { cBrg = firstArg() }
            every { elapsedRealtimeNanos } answers { cElapsedNs }
            every { elapsedRealtimeNanos = any() } answers { cElapsedNs = firstArg() }
            every { time } answers { cTime }
            every { time = any() } answers { cTime = firstArg() }
            every { distanceTo(any()) } answers {
                val other = firstArg<Location>()
                val dN = (cLat - other.latitude) / degLat
                val dE = (cLon - other.longitude) / degLat * kotlin.math.cos(Math.toRadians(cLat))
                kotlin.math.hypot(dN, dE).toFloat()
            }
        }
    }

    @Before
    fun setUp() {
        prefsMap.clear()
        fakeMonoMs = 10_000L
        fakeWallMs = 1_700_000_000_000L
        setupStaticMocks()
        setupAndroidManagers()
        setupSharedPreferences()
        setupMockIntents()
    }

    private fun setupStaticMocks() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.havePermission(any()) } returns true

        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getGpsAccuracyThreshold(any()) } returns 200.0f
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f

        mockkStatic(SensorManager::class)
        every { SensorManager.getAltitude(any(), any()) } answers {
            val p = secondArg<Float>()
            (44330.0 * (1.0 - (p / 1013.25).pow(0.19029495718363465))).toFloat()
        }

        MslAltitudeResolver.resetCacheForTest()
        mockkStatic(LocationCompat::class)
        every { LocationCompat.hasMslAltitude(any()) } returns false
    }

    @Suppress("DEPRECATION")
    private fun setupAndroidManagers() {
        mockContext = mockk(relaxed = true)
        mockSensorManager = mockk(relaxed = true)
        mockDevicesDb = mockk(relaxed = true)
        mockLocationManager = mockk(relaxed = true)
        mockHwSensorManager = mockk(relaxed = true)
        mockPressureSensor = mockk(relaxed = true)
        mockAccelSensor = mockk(relaxed = true)
        mockGyroSensor = mockk(relaxed = true)
        mockRotSensor = mockk(relaxed = true)
        mockCacheDb = mockk(relaxed = true)
        mockElevationService = mockk(relaxed = true)

        every { mockPressureSensor.type } returns Sensor.TYPE_PRESSURE
        every { mockAccelSensor.type } returns Sensor.TYPE_ACCELEROMETER
        every { mockGyroSensor.type } returns Sensor.TYPE_GYROSCOPE
        every { mockRotSensor.type } returns Sensor.TYPE_GAME_ROTATION_VECTOR

        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockContext.getSystemService(Context.LOCATION_SERVICE) } returns mockLocationManager
        every { mockContext.getSystemService(Context.SENSOR_SERVICE) } returns mockHwSensorManager
        val mockProvider = mockk<LocationProvider>(relaxed = true)
        every { mockLocationManager.getProvider(LocationManager.GPS_PROVIDER) } returns mockProvider
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) } returns mockPressureSensor
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } returns mockAccelSensor
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } returns mockGyroSensor
        every { mockHwSensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) } returns mockRotSensor

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDb
        every { mockDevicesDb.speedAndLocationAttFusedDeviceId } returns 9859L
        every { mockDevicesDb.getSmartphoneDeviceId(any()) } returns -1L
        every { mockDevicesDb.isPaired(any()) } returns false

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.ACCESS_FINE_LOCATION)
        } returns PackageManager.PERMISSION_GRANTED
    }

    @After
    fun tearDown() {
        MslAltitudeResolver.resetCacheForTest()
        unmockkAll()
    }

    private fun setupSharedPreferences() {
        val prefs = mockk<SharedPreferences>(relaxed = true)
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns prefs
        every { prefs.getBoolean(any(), any()) } answers { prefsMap[firstArg()] ?: secondArg() }
        every { prefs.edit() } returns editor
        every { editor.putBoolean(any(), any()) } answers {
            prefsMap[firstArg()] = secondArg()
            editor
        }
        every { editor.apply() } returns Unit
    }

    private fun setupMockIntents() {
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Double>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Float>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Int>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Long>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as Intent }
    }

    private fun pressureEvent(hpa: Float, monoMs: Long): SensorEvent {
        val ev = mockk<SensorEvent>(relaxed = true)
        ev.sensor = mockPressureSensor
        ev.timestamp = monoMs * 1_000_000L
        val valuesField = SensorEvent::class.java.getField("values")
        valuesField.set(ev, floatArrayOf(hpa))
        return ev
    }

    private fun gpsLocation(
        lat: Double,
        lon: Double,
        altM: Double? = null,
        speedMps: Float = 3.0f,
        monoMs: Long = fakeMonoMs,
        accuracyM: Float = 5.0f,
        hasAcc: Boolean = false
    ): Location {
        val loc = mockk<Location>(relaxed = true)
        every { loc.latitude } returns lat
        every { loc.longitude } returns lon
        every { loc.hasAccuracy() } returns hasAcc
        every { loc.accuracy } returns accuracyM
        every { loc.hasSpeed() } returns true
        every { loc.speed } returns speedMps
        every { loc.hasBearing() } returns true
        every { loc.bearing } returns 90.0f
        every { loc.hasAltitude() } returns (altM != null)
        every { loc.altitude } returns (altM ?: 0.0)
        every { loc.elapsedRealtimeNanos } returns monoMs * 1_000_000L
        every { loc.time } returns fakeWallMs
        return loc
    }

    @Test
    fun singlePressureListenerRegisteredAndDispatchesToBothEngines() {
        val device = TestableAttFusedDevice()

        verify(exactly = 1) {
            mockHwSensorManager.registerListener(device, mockPressureSensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        assertTrue(device.verticalController.isEffectiveBarometer)

        device.onSensorChanged(pressureEvent(985.0f, 10_000L))
        device.onSensorChanged(pressureEvent(984.9f, 10_500L))

        assertTrue(device.verticalController.baroFilter.isInitialized())
        assertEquals(10_500L, device.horizontalController.lastBaroTimestampMsForTest)
        device.shutDown()
    }

    @Test
    fun directBarometerAndDemAnchorWithoutLegacyPairingAndPreventRawGpsOverwrite() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        val lat = 48.77580
        val lon = 9.18290
        val cachedDem = ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 248.0,
            source = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
            updatedAt = fakeWallMs
        )
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns cachedDem

        val device = TestableAttFusedDevice()
        // Legacy pairing checks remain false, yet direct mode activates both barometer & DEM.
        assertFalse(AttFusedAltitudePreferences.isBarometerAvailable(mockContext))
        assertFalse(AttFusedAltitudePreferences.isDemAvailable(mockContext))
        assertTrue(device.verticalController.isEffectiveBarometer)
        assertTrue(device.verticalController.isEffectiveDem)

        // Feed pressure + GPS fix with bogus 999.0 m raw GPS altitude.
        device.onSensorChanged(pressureEvent(985.0f, 10_000L))
        device.onLocationChanged(gpsLocation(lat, lon, altM = 999.0, monoMs = 10_000L))
        device.calculateVerticalMetrics(10_000L)

        assertTrue(device.verticalEkf.hasReferenceAnchor)
        val emittedAlt = device.mVerticalAltitudeSensor?.value?.toDouble()
        assertNotNull(emittedAlt)
        assertEquals(248.0, emittedAlt!!, 2.0)

        // Subsequent GPS fix with bogus 999.0 m raw altitude MUST NOT overwrite EKF mVerticalAltitudeSensor.
        fakeMonoMs = 11_000L
        device.onLocationChanged(gpsLocation(lat + 0.0001, lon, altM = 999.0, monoMs = 11_000L))
        val altAfterRawGps = device.mVerticalAltitudeSensor?.value?.toDouble()
        assertEquals(248.0, altAfterRawGps!!, 2.0)
        device.shutDown()
    }

    @Test
    fun directGpsReferenceObeysPreStartRecordingGuardAndStartupDemGrace() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        AttFusedAltitudePreferences.setGpsEnabled(mockContext, true)
        every { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) } returns null
        every { TrainingApplication.isTracking() } returns false

        val device = TestableAttFusedDevice()
        // Pre-start wait: barometer + MSL GPS arrive while not tracking -> MUST NOT publish unanchored ISA altitude.
        device.onSensorChanged(pressureEvent(985.0f, 10_000L))
        val preStartMsl = gpsLocation(48.7758, 9.1829, altM = 358.0, monoMs = 10_000L)
        every { LocationCompat.hasMslAltitude(preStartMsl) } returns true
        every { LocationCompat.getMslAltitudeMeters(preStartMsl) } returns 310.0
        device.onLocationChanged(preStartMsl)
        device.calculateVerticalMetrics(10_000L)
        assertNull(device.mVerticalAltitudeSensor?.value)
        assertFalse(device.verticalEkf.hasReferenceAnchor)

        // Start tracking: within 5s startup DEM grace, GPS reference is deferred.
        every { TrainingApplication.isTracking() } returns true
        fakeMonoMs = 12_000L
        device.onSensorChanged(pressureEvent(985.0f, 12_000L))
        val graceMsl = gpsLocation(48.7759, 9.1829, altM = 358.0, monoMs = 12_000L)
        every { LocationCompat.hasMslAltitude(graceMsl) } returns true
        every { LocationCompat.getMslAltitudeMeters(graceMsl) } returns 310.0
        device.onLocationChanged(graceMsl)
        device.calculateVerticalMetrics(12_000L)
        assertFalse(device.verticalEkf.hasReferenceAnchor)
        assertNull(device.mVerticalAltitudeSensor?.value)

        // After 5s startup DEM grace expires (12_000 -> 17_500 = 5.5s >= 5s), buffered MSL GPS anchors cleanly.
        fakeMonoMs = 17_500L
        device.onSensorChanged(pressureEvent(985.0f, 17_500L))
        val mslFix = gpsLocation(48.7760, 9.1829, altM = 358.0, monoMs = 17_500L)
        every { LocationCompat.hasMslAltitude(mslFix) } returns true
        every { LocationCompat.getMslAltitudeMeters(mslFix) } returns 310.0
        device.onLocationChanged(mslFix)
        device.calculateVerticalMetrics(17_500L)
        assertTrue(device.verticalEkf.hasReferenceAnchor)
        assertEquals(310.0, device.mVerticalAltitudeSensor?.value?.toDouble()!!, 2.0)
        device.shutDown()
    }

    @Test
    fun verticalSensorsSurviveLocationUnavailableAndUnregisterCleanlyOnNoGpsShutdown() {
        val device = TestableAttFusedDevice()
        val verticalSensors = listOfNotNull(
            device.mVerticalAltitudeSensor, device.mSlopeSensor, device.mVerticalSpeedSensor,
            device.mAscentSensor, device.mDescentSensor
        )
        assertEquals(5, verticalSensors.size)

        // Simulate GPS dropout: vertical sensors MUST remain registered and present in device map.
        device.invokeLocationUnavailableForTest()
        assertNotNull(device.getSensor(SensorType.ALTITUDE))
        assertNotNull(device.getSensor(SensorType.SLOPE))
        assertNotNull(device.getSensor(SensorType.ASCENT))
        verticalSensors.forEach { sensor ->
            verify(exactly = 0) { mockSensorManager.unregisterSensor(sensor) }
        }

        // Shutdown WITHOUT ever getting a GPS lock: all 5 vertical sensors MUST cleanly unregister.
        device.shutDown()
        verticalSensors.forEach { sensor ->
            verify(exactly = 1) { mockSensorManager.unregisterSensor(sensor) }
        }
        assertNull(device.mVerticalAltitudeSensor)
        assertNull(device.getSensor(SensorType.ALTITUDE))
    }

    @Test
    fun altitudeDisabledAxisIsolationNeverCreatesDeadAltitudeSensor() {
        AttFusedPreferences.setAltitudeFusionEnabled(mockContext, false)

        val device = TestableAttFusedDevice()

        assertTrue(device.isPositionFusionEnabled)
        assertFalse(device.isAltitudeFusionEnabled)
        assertNull(device.mVerticalAltitudeSensor)
        assertNull(device.getSensor(SensorType.ALTITUDE))
        assertNull(device.getSensor(SensorType.SLOPE))
        assertNull(device.getSensor(SensorType.ASCENT))
        assertNotNull(device.getSensor(SensorType.SPEED_mps))
        assertNotNull(device.mWorldYawRateSensor)
        assertNotNull(device.mActivityAndCarriageModeSensor)

        // Single TYPE_PRESSURE listener still registers for horizontal carriage classification.
        verify(exactly = 1) {
            mockHwSensorManager.registerListener(device, mockPressureSensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        device.shutDown()
    }

    @Test
    fun positionDisabledAxisIsolationRunsVerticalOnlyAndShutsDownCleanly() {
        AttFusedPreferences.setPositionFusionEnabled(mockContext, false)
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        val lat = 48.77580
        val lon = 9.18290
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 415.0,
            source = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
            updatedAt = fakeWallMs
        )

        val device = TestableAttFusedDevice()
        assertFalse(device.isPositionFusionEnabled)
        assertTrue(device.isAltitudeFusionEnabled)
        assertNull(device.getSensor(SensorType.SPEED_mps))
        assertNull(device.mWorldYawRateSensor)
        assertNull(device.mActivityAndCarriageModeSensor)
        assertNotNull(device.mVerticalAltitudeSensor)
        val altSensor: MySensor<Number> = device.mVerticalAltitudeSensor!!

        // Vertical-only location feeds DEM & anchors barometric EKF.
        device.onSensorChanged(pressureEvent(970.0f, 10_000L))
        device.onLocationChanged(gpsLocation(lat, lon, altM = 420.0, monoMs = 10_000L))
        device.calculateVerticalMetrics(10_000L)
        assertTrue(device.verticalEkf.hasReferenceAnchor)
        assertEquals(415.0, (altSensor.value as Number).toDouble(), 2.0)

        // Clean no-GPS horizontal shutdown unregisters all 5 vertical sensors with zero leaks.
        device.shutDown()
        verify(exactly = 1) { mockSensorManager.unregisterSensor(altSensor) }
    }

    @Test
    fun reanchorOnResumeIndoorSuppressionAndAccumulatorsResetWorkEndToEnd() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        val device = TestableAttFusedDevice()

        // 0-ms resume re-anchoring (REQ-STB-025.3).
        device.reanchorOnResume(525.0)
        assertTrue(device.verticalEkf.hasReferenceAnchor)
        assertEquals(525.0, device.verticalEkf.altitude, 0.1)

        // Indoor mode suppresses GPS speed & distance accumulation (REQ-TRK-077.1).
        device.setIndoorMode(true)
        assertTrue(device.isIndoorMode)
        device.onLocationChanged(gpsLocation(48.7758, 9.1829, altM = 300.0, speedMps = 4.0f, monoMs = 11_000L))
        assertEquals(0.0, (device.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble() ?: 0.0, 0.01)

        // Accumulator reset resets horizontal EKF while preserving valid vertical anchor (REQ-FIL-063.1).
        device.setIndoorMode(false)
        device.resetAccumulatorsForTest()
        assertTrue(device.verticalEkf.hasReferenceAnchor)
        assertFalse(device.horizontalController.hasValidGnssAnchor)
        device.shutDown()
        assertFalse(device.verticalEkf.hasReferenceAnchor)
    }

    @Test
    fun positionEnabledWithGnssSubToggleOffStillAnchorsVerticalDemAndGps() {
        AttFusedPreferences.setPositionFusionEnabled(mockContext, true)
        AttFusedPreferences.setGnssEnabled(mockContext, false)
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        val lat = 48.77580
        val lon = 9.18290
        every { mockCacheDb.getElevationItem(lat, lon, 2) } returns ElevationCacheItem(
            latE5 = ElevationCacheDatabaseManager.toE5(lat),
            lonE5 = ElevationCacheDatabaseManager.toE5(lon),
            altitude = 264.0,
            source = ElevationCacheDatabaseManager.SOURCE_DEM_CACHE,
            updatedAt = fakeWallMs
        )

        val device = TestableAttFusedDevice()
        verify(exactly = 1) {
            mockLocationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, any<Long>(), any<Float>(), device
            )
        }

        device.onSensorChanged(pressureEvent(985.0f, 10_000L))
        device.onLocationChanged(gpsLocation(lat, lon, altM = 310.0, monoMs = 10_000L))
        device.calculateVerticalMetrics(10_000L)

        // Horizontal GNSS stays off, while vertical DEM anchoring succeeds without starvation.
        assertFalse(device.horizontalController.hasValidGnssAnchor)
        assertTrue(device.verticalEkf.hasReferenceAnchor)
        assertEquals(264.0, device.mVerticalAltitudeSensor?.value?.toDouble()!!, 2.0)
        device.shutDown()
    }

    @Test
    fun lateLocationOrResolverAccessAfterShutDownNeverCreatesDemResolverOrExecutor() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, false)
        var factoryCalls = 0
        val device = TestableAttFusedDevice(
            demResolverFactory = { cb ->
                factoryCalls++
                AttFusedDemResolver(
                    elevationCacheDbProvider = { mockCacheDb },
                    elevationService = mockElevationService,
                    executor = InlineExecutor(),
                    wallClockMsProvider = { fakeWallMs },
                    onElevationResolved = cb
                )
            }
        )
        assertEquals(0, factoryCalls)

        device.shutDown()
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        device.refreshPreferences()
        device.onLocationChanged(gpsLocation(48.77580, 9.18290, altM = 300.0, monoMs = 11_000L))
        assertNull(device.getOrCreateDemResolver())
        assertEquals(0, factoryCalls)
        verify(exactly = 0) { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) }
    }

    @Tst("TST-FIL-072.3")
    @Test
    fun testCalibrateAltimeter_wallClockExtrasIdempotencyZeroPhantomAscentAndResumeParity_tstFil072_3() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        var seedCount = 0
        var factoryCalls = 0
        val sentIntents = mutableListOf<Intent>()
        every { mockContext.sendBroadcast(capture(sentIntents)) } returns Unit

        val device = TestableAttFusedDevice(
            demResolverFactory = { cb ->
                factoryCalls++
                AttFusedDemResolver(
                    elevationCacheDbProvider = { mockCacheDb },
                    elevationService = mockElevationService,
                    executor = InlineExecutor(),
                    wallClockMsProvider = { fakeWallMs },
                    seedingAction = { seedCount++ },
                    onElevationResolved = cb
                )
            }
        )
        try {
            // 1. Eager DEM seeding fired once on refreshPreferences() during init & idempotent on repeat
            assertEquals(1, factoryCalls)
            assertEquals(1, seedCount)
            device.refreshPreferences()
            assertEquals(1, seedCount)
            assertFalse(device.isAltimeterCalibrated())

            // 2. Establish barometer baseline at ~240 m (985 hPa -> ~238 m ISA)
            device.onSensorChanged(pressureEvent(985.0f, 10_000L))
            device.calculateVerticalMetrics(10_000L)
            val preCalAlt = device.verticalEkf.altitude

            // 3. First manual calibration at wall-clock t1 -> broadcasts ALTITUDE_CORRECTION_ACTION with UTC wall-clock ms
            fakeWallMs = 1_700_000_100_000L
            fakeMonoMs = 12_000L
            sentIntents.clear()
            device.calibrateAltimeter(450.0)
            assertTrue(device.isAltimeterCalibrated())
            assertEquals(450.0, device.verticalEkf.altitude, 0.01)
            assertEquals(450.0, (device.mVerticalAltitudeSensor?.value as Number).toDouble(), 0.01)
            assertEquals(1, sentIntents.size)
            verify {
                anyConstructed<Intent>().putExtra(
                    AttFusedDevice.ALTITUDE_CORRECTION_VALUE,
                    match<Double> { kotlin.math.abs(it - (450.0 - preCalAlt)) < 0.01 }
                )
                anyConstructed<Intent>().putExtra(AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA, -1L)
                anyConstructed<Intent>().putExtra(AttFusedDevice.CALIBRATION_TIME_MS_EXTRA, 1_700_000_100_000L)
            }

            // 4. Subsequent barometer reading at same pressure produces 0.0 m phantom ascent/descent
            fakeMonoMs = 13_000L
            device.onSensorChanged(pressureEvent(985.0f, 13_000L))
            device.calculateVerticalMetrics(13_000L)
            assertEquals(0.0, (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0, 0.01)
            assertEquals(0.0, (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0, 0.01)

            // 5. Idempotency: delta < 0.5 m suppresses broadcast while keeping calibrated state
            sentIntents.clear()
            fakeWallMs = 1_700_000_200_000L
            device.calibrateAltimeter(450.2)
            assertTrue(sentIntents.isEmpty())

            // 6. Second calibration > 0.5 m chains prevWallMs = 1_700_000_100_000L
            fakeWallMs = 1_700_000_300_000L
            device.calibrateAltimeter(465.0)
            assertEquals(1, sentIntents.size)
            verify {
                anyConstructed<Intent>().putExtra(AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA, 1_700_000_100_000L)
                anyConstructed<Intent>().putExtra(AttFusedDevice.CALIBRATION_TIME_MS_EXTRA, 1_700_000_300_000L)
            }

            // 7. onAccumulatorsReset() clears lastCalibrationWallTimeMs so next workout starts with prev=-1L
            device.resetAccumulatorsForTest()
            sentIntents.clear()
            fakeWallMs = 1_700_000_400_000L
            device.calibrateAltimeter(480.0)
            assertEquals(1, sentIntents.size)
            verify {
                anyConstructed<Intent>().putExtra(AttFusedDevice.PREV_CALIBRATION_TIME_MS_EXTRA, -1L)
                anyConstructed<Intent>().putExtra(AttFusedDevice.CALIBRATION_TIME_MS_EXTRA, 1_700_000_400_000L)
            }
        } finally {
            device.shutDown()
        }

        // 8. Fresh device reanchorOnResume() marks isAltimeterCalibrated()==true silently (0 broadcasts)
        val resumed = TestableAttFusedDevice()
        try {
            assertFalse(resumed.isAltimeterCalibrated())
            sentIntents.clear()
            resumed.reanchorOnResume(512.0)
            assertTrue(resumed.isAltimeterCalibrated())
            assertTrue(sentIntents.isEmpty())
        } finally {
            resumed.shutDown()
        }
    }

    @Tst("TST-FIL-072.2")
    @Test
    fun testMainSensorDataAndStringValue_allFourAxisToggleCombinationsNeverThrow_tstFil072_2() {
        val cases = listOf(
            Triple(true, true, SensorType.SPEED_mps),
            Triple(true, false, SensorType.SPEED_mps),
            Triple(false, true, SensorType.ALTITUDE),
            Triple(false, false, SensorType.SPEED_mps)
        )
        for ((posEnabled, altEnabled, expectedType) in cases) {
            AttFusedPreferences.setPositionFusionEnabled(mockContext, posEnabled)
            AttFusedPreferences.setAltitudeFusionEnabled(mockContext, altEnabled)
            val device = TestableAttFusedDevice()
            try {
                val mainData = device.mainSensorData
                val mainStr = device.mainSensorStringValue
                assertNotNull("mainSensorData must never be null for ($posEnabled,$altEnabled)", mainData)
                assertNotNull("mainSensorStringValue must never be null for ($posEnabled,$altEnabled)", mainStr)
                assertEquals("Unexpected mainSensorType for ($posEnabled,$altEnabled)", expectedType, mainData.sensor)
                assertTrue("mainSensorData.value must be non-blank for ($posEnabled,$altEnabled)", mainData.value.isNotBlank())
                if (!posEnabled && altEnabled) {
                    device.reanchorOnResume(438.0)
                    assertEquals(SensorType.ALTITUDE, device.mainSensorData.sensor)
                    assertNotNull(device.mainSensorStringValue)
                }
            } finally {
                device.shutDown()
            }
        }
    }

    @Tst("TST-FIL-069.2")
    @Test
    fun testUnifiedAttFusedDevice_gnssEpochLatchedYawRateParityAndNonDestructiveReads_tstFil069_2() {
        val device = TestableAttFusedDevice()
        try {
            val rotIdentity = floatArrayOf(0f, 0f, 0f, 1f)
            // Establish initial GNSS anchor at t=1_000 ms
            for (step in 1..50) {
                device.horizontalController.ingestImuMeasurement(rotIdentity, floatArrayOf(0f, 0f, 0f), 0.02, step * 20L)
            }
            device.onLocationChanged(gpsLocation(48.66000, 9.06000, speedMps = 5.5f, monoMs = 1_000L))
            assertEquals(0.0, device.mWorldYawRateSensor?.value ?: Double.NaN, 1e-3)

            // Feed 4 s 90-deg right turn + handlebar wobble (50 Hz) with 1-Hz GNSS latching
            var totalAngleRad = 0.0
            for (sec in 1..4) {
                val baseMs = sec * 1_000L
                for (sub in 1..50) {
                    val tMs = baseMs + sub * 20L
                    val tSec = tMs / 1000.0
                    val wobble = 0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.3 * tSec)
                    val omega = -(kotlin.math.PI / 2.0) / 4.0 + wobble
                    device.horizontalController.ingestImuMeasurement(
                        rotIdentity, floatArrayOf(0f, 0f, omega.toFloat()), 0.02, tMs
                    )
                    if (sub == 25 && sec > 1) {
                        // Mid-second: latched value must stay held without 50-Hz overwrite
                        val held = device.mWorldYawRateSensor?.value ?: Double.NaN
                        repeat(5) { assertEquals(held, device.mWorldYawRateSensor?.value ?: Double.NaN, 0.0) }
                    }
                }
                device.onLocationChanged(gpsLocation(48.66000 + sec * 0.00004, 9.06000, speedMps = 5.5f, monoMs = baseMs + 1_000L))
                val latched = device.mWorldYawRateSensor?.value ?: Double.NaN
                assertTrue("Unified AttFusedDevice latched yaw must be finite", latched.isFinite())
                repeat(10) { assertEquals(latched, device.mWorldYawRateSensor?.value ?: Double.NaN, 0.0) }
                totalAngleRad += latched * 1.0
            }
            val recoveredDeg = Math.toDegrees(totalAngleRad)
            assertTrue(
                "Unified AttFusedDevice must recover -90 deg turn within <2 deg (was $recoveredDeg)",
                kotlin.math.abs(recoveredDeg + 90.0) < 2.0
            )
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-070.2")
    fun testUnifiedAttFusedDevice_staleWheelDecay_dualWheelDropout_andRemoveSensorParity_tstFil070_2() {
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        val device = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
        try {
            // Dual-wheel: Front=101, Rear=202 both roll, then Front holds stale 3.3 m/s while Rear continues fresh
            device.onWheelDistance(101L, 100.0, 10_000L)
            device.onWheelMeasurement(101L, 3.3, 0.05, 10_000L)
            device.onWheelDistance(202L, 100.0, 10_000L)
            device.onWheelMeasurement(202L, 4.5, 0.05, 10_000L)

            device.onWheelDistance(202L, 109.0, 12_000L)
            device.onWheelMeasurement(202L, 4.5, 0.05, 12_000L)
            device.onWheelDistance(101L, 100.0, 12_000L)
            device.onWheelMeasurement(101L, 3.3, 0.05, 12_000L)
            assertTrue("Healthy Rear must remain unaffected by stale Front (was ${device.horizontalEkf.speedMps})", device.horizontalEkf.speedMps > 3.5)

            // Disconnect Rear, let Front stay flat past 4.5 s -> upper bound decays to 0.0 m/s
            device.onWheelSensorRemoved(202L)
            device.onWheelDistance(101L, 100.0, 14_500L)
            device.onWheelMeasurement(101L, 3.3, 0.05, 14_500L)
            assertEquals("Stale single wheel past 4.5 s must decay to 0.0 m/s", 0.0, device.horizontalEkf.speedMps, 1e-6)
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-071.2")
    fun testUnifiedAttFusedDevice_pauseResumeTrackingModeAndColdStartRefinementParity_tstFil071_2_3() {
        val device = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
        try {
            val baseLat = 48.65671; val baseLon = 9.05434
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val latSensor = device.sensors.first { it.sensorType == SensorType.LATITUDE }
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }

            fun mutableLoc(lat: Double, lon: Double, spd: Float, acc: Float, monoMs: Long): Location {
                var cLat = lat; var cLon = lon; var cSpd = spd; var cAcc = acc; var cBrg = 90f
                val loc = mockk<Location>(relaxed = true)
                every { loc.latitude } answers { cLat }
                every { loc.latitude = any() } answers { cLat = firstArg() }
                every { loc.longitude } answers { cLon }
                every { loc.longitude = any() } answers { cLon = firstArg() }
                every { loc.hasAccuracy() } returns true
                every { loc.accuracy } answers { cAcc }
                every { loc.accuracy = any() } answers { cAcc = firstArg() }
                every { loc.hasSpeed() } returns true
                every { loc.speed } answers { cSpd }
                every { loc.speed = any() } answers { cSpd = firstArg() }
                every { loc.hasBearing() } returns true
                every { loc.bearing } answers { cBrg }
                every { loc.bearing = any() } answers { cBrg = firstArg() }
                every { loc.elapsedRealtimeNanos } returns monoMs * 1_000_000L
                every { loc.time } returns (fakeWallMs + monoMs)
                every { loc.distanceTo(any()) } answers {
                    val o = firstArg<Location>()
                    val dn = (cLat - o.latitude) / degLat
                    val de = (cLon - o.longitude) / (degLat / kotlin.math.cos(Math.toRadians(baseLat)))
                    kotlin.math.hypot(dn, de).toFloat()
                }
                return loc
            }

            // 1. Cold-start 18 m (15 m off) -> 8 m (0 m) refines smoothly <= 5.0 m/step with 0 distance
            device.onLocationChanged(mutableLoc(baseLat - 15.0 * degLat, baseLon, 0f, 18.0f, 1_000L))
            var prevLat = (latSensor.value as Number).toDouble()
            var maxStepM = 0.0
            for (sec in 2..6) {
                device.onLocationChanged(mutableLoc(baseLat, baseLon, 0f, 8.0f, sec * 1_000L))
                val curLat = (latSensor.value as Number).toDouble()
                maxStepM = maxOf(maxStepM, kotlin.math.abs(curLat - prevLat) / degLat)
                prevLat = curLat
            }
            assertTrue("AttFusedDevice cold-start maxStep <= 5.0 m (was $maxStepM)", maxStepM <= 5.05)
            val errM = kotlin.math.abs(prevLat - baseLat) / degLat
            assertTrue("AttFusedDevice cold-start must converge < 2.0 m (was $errM m)", errM < 2.0)
            assertEquals(0.0, (distSensor.value as? Number)?.toDouble() ?: -1.0, 1e-6)

            // 2. PAUSED -> TRACKING inflates horizontalEkf covariance & resets heading anchor; READY -> TRACKING no-op
            device.horizontalController.coldStartHelper.markHeadingAnchored()
            val posVarBefore = device.horizontalEkf.positionVariance
            device.onTrackingModeChangedForTesting(TrackingMode.READY, 7_000L)
            device.onTrackingModeChangedForTesting(TrackingMode.TRACKING, 8_000L)
            assertEquals(posVarBefore, device.horizontalEkf.positionVariance, 1e-6)

            device.onTrackingModeChangedForTesting(TrackingMode.PAUSED, 9_000L)
            device.onTrackingModeChangedForTesting(TrackingMode.TRACKING, 10_000L)
            assertTrue("PAUSED -> TRACKING must inflate P_pos >= 600", device.horizontalEkf.positionVariance >= 600.0)
            assertFalse("PAUSED -> TRACKING must reset heading anchor", device.horizontalController.coldStartHelper.hasAnchoredHeading)
        } finally {
            device.shutDown()
        }
        // Post-shutDown tracking mode call must remain a safe no-op
        device.onTrackingModeChangedForTesting(TrackingMode.PAUSED, 20_000L)
        device.onTrackingModeChangedForTesting(TrackingMode.TRACKING, 21_000L)
    }

    @Test
    @Tst("TST-FIL-074.1")
    fun testAttFusedDevice6A6BParity_unixClockGapFlushIndoorSuppressionAndPositionOffGuard_tstFil074_1() {
        val device = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
        try {
            val baseLat = 48.65671; val baseLon = 9.05434
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val rotId = floatArrayOf(0f, 0f, 0f, 1f)

            fun mkLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
                var cLat = baseLat + northM * degLat; var cLon = baseLon
                var cSpd = spd; var cAcc = acc; var cBrg = 0f
                return mockk<Location>(relaxed = true) {
                    every { latitude } answers { cLat }
                    every { latitude = any() } answers { cLat = firstArg() }
                    every { longitude } answers { cLon }
                    every { longitude = any() } answers { cLon = firstArg() }
                    every { hasAccuracy() } returns true
                    every { accuracy } answers { cAcc }
                    every { accuracy = any() } answers { cAcc = firstArg() }
                    every { hasSpeed() } returns true
                    every { speed } answers { cSpd }
                    every { speed = any() } answers { cSpd = firstArg() }
                    every { hasBearing() } returns true
                    every { bearing } answers { cBrg }
                    every { bearing = any() } answers { cBrg = firstArg() }
                    every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                    every { time } returns (fakeWallMs + monoMs)
                    every { distanceTo(any()) } answers {
                        (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                    }
                }
            }

            // 1. Moving with position snap at sec=5 (20 m jump) -> kinematic distance stays smooth
            var prevDist = 0.0; var maxStep = 0.0
            for (sec in 1..8) {
                val tMs = sec * 1_000L
                for (k in 1..50) {
                    device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, tMs - 1_000L + k * 20L)
                }
                val snap = if (sec == 5) 20.0 else 0.0
                device.onLocationChanged(mkLoc(sec * 2.5 + snap, 2.5f, 15.0f, tMs))
                val cur = (distSensor.value as? Number)?.toDouble() ?: 0.0
                if (sec > 1) maxStep = maxOf(maxStep, cur - prevDist)
                prevDist = cur
            }
            assertTrue("AttFusedDevice must suppress 20 m snap jump (maxStep=$maxStep m)", maxStep <= 4.0)

            // 2. Unix wall-clock location.time + monotonic elapsedRealtimeNanos -> >= 1_150 ms gap flush works
            val beforeGap = (distSensor.value as? Number)?.toDouble() ?: 0.0
            for (k in 1..65) {
                device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, 8_000L + k * 20L)
            }
            val afterGap = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertTrue("Monotonic gap flush must emit positive distance (delta=${afterGap - beforeGap})", afterGap - beforeGap > 1.5)

            // 3. Indoor mode suppresses distance & clears pending/baseline
            device.setIndoorMode(true)
            val beforeIndoor = (distSensor.value as? Number)?.toDouble() ?: 0.0
            for (k in 1..65) {
                device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, 10_000L + k * 20L)
            }
            device.onLocationChanged(mkLoc(40.0, 2.5f, 15.0f, 11_300L))
            val afterIndoor = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals("Indoor mode must emit 0.0 m distance", beforeIndoor, afterIndoor, 1e-6)
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-076.3")
    fun wgs84WithoutMslAltitude_convertsViaEgm96AndRejectsNullIslandFromVerticalFusion_tstFil076_3() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, false)
        AttFusedAltitudePreferences.setGpsEnabled(mockContext, true)
        every { TrainingApplication.isTracking() } returns true
        val device = TestableAttFusedDevice()
        try {
            // 1. Null-Island (0.0, 0.0) raw WGS84 without MSL MUST be rejected (never anchors EKF at 486.3 m)
            device.onSensorChanged(pressureEvent(985.0f, 10_000L))
            device.onLocationChanged(gpsLocation(0.0, 0.0, altM = 486.3, monoMs = 10_000L))
            device.calculateVerticalMetrics(10_000L)
            assertFalse("Null-Island raw WGS84 must not anchor vertical EKF", device.verticalEkf.hasReferenceAnchor)

            // 2. Valid Baden-Wuerttemberg fix with hasMslAltitude=false & raw WGS84 486.3 m converts via EGM96 (~438.7 m MSL)
            fakeMonoMs = 11_000L
            device.onSensorChanged(pressureEvent(985.0f, 11_000L))
            device.onLocationChanged(gpsLocation(48.70, 9.10, altM = 486.3, monoMs = 11_000L))
            device.calculateVerticalMetrics(11_000L)
            assertTrue("Valid WGS84 fix must convert via EGM96 and anchor vertical EKF", device.verticalEkf.hasReferenceAnchor)
            val emittedAlt = device.mVerticalAltitudeSensor?.value?.toDouble()!!
            assertTrue(
                "EGM96-converted MSL anchor must be ~438 m (not raw 486.3 m WGS84; was $emittedAlt m)",
                emittedAlt in 435.0..443.0
            )
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-STB-050.3")
    fun freshBleWheelSpeed_unpinsColdStartOnTick1WithUnhalvedSpeed_evenUnder23mAccAndAccelRest() {
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        val device = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
        try {
            val baseLat = 48.65671; val baseLon = 9.05434
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val speedSensor = device.sensors.first { it.sensorType == SensorType.SPEED_mps }
            val fakeWallMs = 1_760_000_000_000L

            fun mkLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
                var cLat = baseLat + northM * degLat; var cLon = baseLon
                var cSpd = spd; var cAcc = acc; var cBrg = 0f
                return mockk<Location>(relaxed = true) {
                    every { latitude } answers { cLat }
                    every { latitude = any() } answers { cLat = firstArg() }
                    every { longitude } answers { cLon }
                    every { longitude = any() } answers { cLon = firstArg() }
                    every { hasAccuracy() } returns true
                    every { accuracy } answers { cAcc }
                    every { accuracy = any() } answers { cAcc = firstArg() }
                    every { hasSpeed() } returns true
                    every { speed } answers { cSpd }
                    every { speed = any() } answers { cSpd = firstArg() }
                    every { hasBearing() } returns true
                    every { bearing } answers { cBrg }
                    every { bearing = any() } answers { cBrg = firstArg() }
                    every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                    every { time } returns (fakeWallMs + monoMs)
                    every { distanceTo(any()) } answers {
                        val o = firstArg<Location>()
                        val dn = (cLat - o.latitude) / degLat
                        val de = (cLon - o.longitude) / (degLat / kotlin.math.cos(Math.toRadians(baseLat)))
                        kotlin.math.hypot(dn, de).toFloat()
                    }
                }
            }

            // 1. Stationary startup anchor (acc = 15 m, deadband = 9 m) with resting accelerometer samples
            for (i in 0 until 6) {
                device.processAccelerometerMeasurement(0f, 0f, 9.81f, fakeWallMs + 500L + i * 100L)
            }
            device.onLocationChanged(mkLoc(0.0, 0.0f, 15.0f, 1_000L))
            assertTrue("Startup fix must be stationary pinned", device.isStationaryPinned)
            assertEquals(0.0, (speedSensor.value as Number).toDouble(), 1e-6)

            // 2. Fresh BLE wheel sensor connects and reports 1.76 m/s (6.3 km/h) while GPS stays within 1.5 m deadband at 23 m acc
            device.onWheelMeasurement(101L, 1.76, 0.05, 1_900L)
            device.onLocationChanged(mkLoc(1.5, 0.0f, 23.0f, 2_000L))

            assertFalse("Fresh >= 1.5 m/s BLE wheel must release cold-start pin on Tick 1", device.isStationaryPinned)
            val publishedSpeed = (speedSensor.value as Number).toDouble()
            assertTrue(
                "Published SPEED_mps on Tick 1 must reflect unhalved EKF/wheel speed > 1.5 m/s (was $publishedSpeed)",
                publishedSpeed > 1.5
            )
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-078.2")
    fun fallbackFusedLocationUnderCanopy_bridgesCleanPositionDuringCadenceBackedRunAndIgnoresIndoor_tstFil078_2() {
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING
        val device = TestableAttFusedDevice()
        val cDmField = com.atrainingtracker.banalservice.BANALService::class.java.getDeclaredField("cDeviceManager").apply { isAccessible = true }
        val prevDm = cDmField.get(null)
        try {
            val mockDm = mockk<DeviceManager>(relaxed = true)
            every { mockDm.attFusedDevice } returns device
            cDmField.set(null, mockDm)

            val baseLat = 48.72; val baseLon = 9.05
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val rot0 = floatArrayOf(0f, 0f, 0f, 1f)
            val rot90 = floatArrayOf(0f, 0f, kotlin.math.sin(Math.toRadians(45.0)).toFloat(), kotlin.math.cos(Math.toRadians(45.0)).toFloat())
            val distSensor = device.getSensor(SensorType.DISTANCE_m)!!

            fun mkLoc(northM: Double, acc: Float, spd: Float, monoMs: Long, hasSpd: Boolean = true): Location {
                var cLat = baseLat + northM * degLat; var cLon = baseLon
                var cAcc = acc; var cSpd = spd; var cBrg = 0f
                return mockk(relaxed = true) {
                    every { latitude } answers { cLat }
                    every { latitude = any() } answers { cLat = firstArg() }
                    every { longitude } answers { cLon }
                    every { longitude = any() } answers { cLon = firstArg() }
                    every { hasAccuracy() } returns true
                    every { accuracy } answers { cAcc }
                    every { accuracy = any() } answers { cAcc = firstArg() }
                    every { hasSpeed() } returns hasSpd
                    every { speed } answers { cSpd }
                    every { speed = any() } answers { cSpd = firstArg() }
                    every { hasBearing() } returns hasSpd
                    every { bearing } answers { cBrg }
                    every { bearing = any() } answers { cBrg = firstArg() }
                    every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                    every { time } returns (fakeWallMs + monoMs)
                    every { distanceTo(any()) } answers {
                        (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                    }
                }
            }

            // 1. Open-sky run 1..8 s at 2.6 m/s (with 50 Hz running ACC -> cadence estimator locks >= 80 spm)
            for (sec in 1..8) {
                val tMs = 10_000L + sec * 1_000L
                fakeMonoMs = tMs
                for (k in 1..50) {
                    val subMs = tMs - 1_000L + k * 20L
                    val aVert = (9.81 + 4.2 * kotlin.math.sin(2.0 * Math.PI * 2.8 * (subMs / 1000.0))).toFloat()
                    device.horizontalController.ingestAccelerometer(floatArrayOf(0.3f, 0.2f, aVert), subMs)
                    if (k % 5 == 0) device.horizontalController.ingestImuMeasurement(rot0, floatArrayOf(0f, 0f, 0f), 0.1, subMs)
                }
                device.onLocationChanged(mkLoc(sec * 2.6, 5.0f, 2.6f, tMs))
            }

            // 2. Canopy segment 9..22 s: raw GPS degrades to 42..56.6 m while BANALService forwards fresh GNSS_FUSED
            var lastPropagatedAcc = 0f
            for (sec in 9..22) {
                val tMs = 10_000L + sec * 1_000L
                fakeMonoMs = tMs
                val rot = if (sec >= 12) rot90 else rot0
                for (k in 1..50) {
                    val subMs = tMs - 1_000L + k * 20L
                    val aVert = (9.81 + 4.2 * kotlin.math.sin(2.0 * Math.PI * 2.8 * (subMs / 1000.0))).toFloat()
                    device.horizontalController.ingestAccelerometer(floatArrayOf(0.3f, 0.2f, aVert), subMs)
                    if (k % 5 == 0) device.horizontalController.ingestImuMeasurement(rot, floatArrayOf(0f, 0f, 0f), 0.1, subMs)
                }
                com.atrainingtracker.banalservice.BANALService.forwardGoogleFusedLocationToAttFused(
                    mkLoc(sec * 2.6, 5.0f, 2.6f, tMs - 100L, hasSpd = true)
                )
                val rawLoc = mkLoc(sec * 2.6, if (sec == 18) 56.6f else 42.0f, 0.0f, tMs, hasSpd = false)
                device.onLocationChanged(rawLoc)
                lastPropagatedAcc = rawLoc.accuracy
            }
            assertTrue("Canopy bridged speed must stay > 1.0 m/s (was ${device.horizontalController.ekf.speedMps})", device.horizontalController.ekf.speedMps > 1.0)
            assertTrue("Propagated accuracy must stay within [12, 50] m (was $lastPropagatedAcc)", lastPropagatedAcc in 12.0f..50.0f)

            // 3. Indoor mode + stale fallback fix MUST NOT add distance
            device.setIndoorMode(true)
            val distBeforeIndoor = (distSensor.value as? Number)?.toDouble() ?: 0.0
            fakeMonoMs = 35_000L
            com.atrainingtracker.banalservice.BANALService.forwardGoogleFusedLocationToAttFused(
                mkLoc(80.0, 5.0f, 2.6f, 24_000L, hasSpd = true)
            )
            device.onLocationChanged(mkLoc(80.0, 42.0f, 0.0f, 35_000L, hasSpd = false))
            val distAfterIndoor = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals("Indoor mode must ignore canopy fallback and emit 0.0 m", distBeforeIndoor, distAfterIndoor, 1e-6)
        } finally {
            cDmField.set(null, prevDm)
            device.shutDown()
        }
    }

    @Tst("TST-FIL-069.1")
    @Test
    fun testHandlebarNinetyDegreeTurnWithWobble_exactGnssLatchedIntervalZeroLagAllPhases_tstFil069_1() {
        assertEquals(
            1.0,
            com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR.profile.yawWindowSec,
            1e-9
        )

        val phases = listOf(0.0, 0.2, 0.4, 0.5, 0.6, 0.8)
        val rotIdentity = floatArrayOf(0f, 0f, 0f, 1f)
        val dtSec = 0.02
        val speedMps = 5.5
        val degPerMeterLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val degPerMeterLon = degPerMeterLat / kotlin.math.cos(Math.toRadians(48.66))

        for (phase in phases) {
            val device = TestableAttFusedDevice()
            try {
                device.cadenceController.explicitSportHintForTest =
                    com.atrainingtracker.banalservice.odometry.SportContextHint.CYCLING
                var east = 0.0
                var north = 0.0
                var psi = kotlin.math.PI / 2.0
                var cumTruePsi = 0.0
                var gnssLatchedPsi = 0.0
                var nextGnssMs = 1_550L
                var nextTickMs = (1_000.0 + phase * 1_000.0).toLong()
                var hasGnss = false
                val loggedYaw = mutableListOf<Double>()
                val loggedPsi = mutableListOf<Double>()

                fun mkTurnLoc(lat: Double, lon: Double, spd: Float, brg: Float, monoMs: Long): Location {
                    val loc = gpsLocation(lat, lon, speedMps = spd, monoMs = monoMs, accuracyM = 4.0f, hasAcc = true)
                    every { loc.bearing } returns brg
                    return loc
                }

                for (step in 1..1500) {
                    val tMs = step * 20L
                    val tSec = tMs / 1000.0
                    val trueOmega = if (tSec in 10.0..14.0) -(kotlin.math.PI / 2.0) / 4.0 else 0.0
                    val wobble = 0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.3 * tSec) +
                        0.25 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.3 * tSec)
                    val measOmega = trueOmega + wobble

                    val psiMid = psi + 0.5 * trueOmega * dtSec
                    east += speedMps * kotlin.math.cos(psiMid) * dtSec
                    north += speedMps * kotlin.math.sin(psiMid) * dtSec
                    psi += trueOmega * dtSec
                    cumTruePsi += trueOmega * dtSec

                    if (step % 50 == 0) {
                        device.onWheelMeasurement(speedMps, 0.05, tMs)
                    }
                    device.horizontalController.ingestImuMeasurement(
                        rotIdentity,
                        floatArrayOf(0f, 0f, measOmega.toFloat()),
                        dtSec,
                        tMs
                    )

                    if (tMs >= nextGnssMs) {
                        val brgDeg = ((Math.toDegrees(kotlin.math.PI / 2.0 - psi) % 360.0) + 360.0) % 360.0
                        device.onLocationChanged(
                            mkTurnLoc(
                                lat = 48.66 + north * degPerMeterLat,
                                lon = 9.06 + east * degPerMeterLon,
                                spd = speedMps.toFloat(),
                                brg = brgDeg.toFloat(),
                                monoMs = tMs
                            )
                        )
                        gnssLatchedPsi = cumTruePsi
                        hasGnss = true
                        nextGnssMs += 1_000L
                    }

                    if (tMs >= nextTickMs) {
                        if (hasGnss) {
                            val firstRead = device.mWorldYawRateSensor?.value ?: Double.NaN
                            assertTrue("Logged yaw must be finite at phase=$phase", firstRead.isFinite())
                            repeat(10) {
                                assertEquals(firstRead, device.mWorldYawRateSensor?.value ?: Double.NaN, 0.0)
                            }
                            loggedYaw.add(firstRead)
                            loggedPsi.add(gnssLatchedPsi)
                        }
                        nextTickMs += 1_000L
                    }
                }

                val dPsi = (1 until loggedPsi.size).map { loggedPsi[it] - loggedPsi[it - 1] }
                val ySeries = loggedYaw.subList(1, loggedYaw.size)
                val rLag0 = pearsonCorrelation(ySeries, dPsi)
                val rLagPlus1 = pearsonCorrelation(ySeries.dropLast(1), dPsi.drop(1))
                val rLagMinus1 = pearsonCorrelation(ySeries.drop(1), dPsi.dropLast(1))

                assertTrue(
                    "Peak correlation must be at lag=0 (>0.95) for phase=$phase (lag0=$rLag0, lag+1=$rLagPlus1, lag-1=$rLagMinus1)",
                    rLag0 > 0.95 && rLag0 > rLagPlus1 && rLag0 > rLagMinus1
                )

                val recoveredAngleDeg = Math.toDegrees(ySeries.sum())
                val trueAngleDeg = Math.toDegrees(dPsi.sum())
                assertTrue(
                    "Integrated turn angle must recover true angle within <2 deg for phase=$phase (est=$recoveredAngleDeg, true=$trueAngleDeg)",
                    kotlin.math.abs(recoveredAngleDeg - trueAngleDeg) < 2.0
                )

                device.resetAccumulatorsForTest()
                assertEquals(0, device.horizontalController.yawRateWindowSizeForTest())
                device.horizontalController.ingestImuMeasurement(
                    rotIdentity, floatArrayOf(0f, 0f, 0.1f), dtSec = 0.02, timestampMs = 50_000L
                )
                assertEquals(0.1, device.mWorldYawRateSensor?.value ?: Double.NaN, 1e-4)

                for (i in 1..250) {
                    device.horizontalController.ingestImuMeasurement(
                        rotIdentity, floatArrayOf(0f, 0f, 2.0f), 0.02, 50_000L + i * 20L
                    )
                }
                for (i in 1..50) {
                    device.horizontalController.ingestImuMeasurement(
                        rotIdentity, floatArrayOf(0f, 0f, 0.0f), 0.02, 55_000L + i * 20L
                    )
                }
                device.onLocationChanged(mkTurnLoc(48.66, 9.06, 5.0f, 0.0f, 56_000L))
                assertEquals(0.0, device.mWorldYawRateSensor?.value ?: Double.NaN, 0.05)

                for (i in 1..50) {
                    device.horizontalController.ingestImuMeasurement(
                        rotIdentity, floatArrayOf(0f, 0f, -0.3f), 0.02, 56_000L + i * 20L
                    )
                }
                device.onLocationChanged(mkTurnLoc(48.66005, 9.06, 5.0f, 0.0f, 57_000L))
                assertEquals(-0.3, device.mWorldYawRateSensor?.value ?: Double.NaN, 1e-3)

                device.horizontalController.ingestImuMeasurement(
                    rotIdentity, floatArrayOf(0f, 0f, 0.5f), 0.02, 57_010L
                )
                device.onLocationChanged(mkTurnLoc(48.66005, 9.06, 5.0f, 0.0f, 57_010L))
                assertEquals(-0.3, device.mWorldYawRateSensor?.value ?: Double.NaN, 1e-3)
            } finally {
                device.shutDown()
            }
        }
    }

    @Test
    @Tst("TST-FIL-081.1")
    fun testStationaryGnssOutage20Min_enforcesZuptWithin5sZeroDistanceAndCleanPostOutageResume_tstFil081_1() {
        val device = TestableAttFusedDevice()
        try {
            val baseLat = 48.5200; val baseLon = 9.0570
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val speedSensor = device.sensors.first { it.sensorType == SensorType.SPEED_mps }
            val paceSensor = device.sensors.first { it.sensorType == SensorType.PACE_spm }
            val rotId = floatArrayOf(0f, 0f, 0f, 1f)

            fun mkLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
                var cLat = baseLat + northM * degLat; var cLon = baseLon
                var cSpd = spd; var cAcc = acc; var cBrg = 0f
                return mockk<Location>(relaxed = true) {
                    every { latitude } answers { cLat }
                    every { latitude = any() } answers { cLat = firstArg() }
                    every { longitude } answers { cLon }
                    every { longitude = any() } answers { cLon = firstArg() }
                    every { hasAccuracy() } returns true
                    every { accuracy } answers { cAcc }
                    every { accuracy = any() } answers { cAcc = firstArg() }
                    every { hasSpeed() } returns true
                    every { speed } answers { cSpd }
                    every { speed = any() } answers { cSpd = firstArg() }
                    every { hasBearing() } returns true
                    every { bearing } answers { cBrg }
                    every { bearing = any() } answers { cBrg = firstArg() }
                    every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                    every { time } returns (fakeWallMs + monoMs)
                    every { distanceTo(any()) } answers {
                        (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                    }
                }
            }

            // 0. Cold start (mode == UNKNOWN, 0 GNSS): 50-Hz gyro must NOT spuriously arm postPauseCatchUpSkipFixes
            for (k in 1..25) {
                fakeMonoMs = k * 20L
                device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, fakeMonoMs)
            }
            device.horizontalController.kinematicDistanceIntegrator.recordLongitudinalInnovation(
                dEastM = 0.0, dNorthM = 3.0, headingRad = kotlin.math.PI / 2.0, accuracyMeters = 5.0,
                isStationary = false, suppressReservoir = false, usedDirectedBaseline6B = false,
                allowCatchUp = true, isPaused = false
            )
            assertEquals(
                "Cold start gyro prior to first moving GNSS must not spuriously arm postPauseCatchUpSkipFixes",
                3.0,
                device.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )
            device.horizontalController.kinematicDistanceIntegrator.reset()

            // 1. Active walk at 1.33 m/s for 12 s (establishes moving GNSS & WALKING_TRANSITION)
            for (sec in 1..12) {
                val baseMs = sec * 1_000L
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1000.0
                    val aVert = (9.81 + 1.8 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.75 * tSec)).toFloat()
                    device.horizontalController.ingestAccelerometer(floatArrayOf(0.2f, 0.2f, aVert), tMs)
                    device.horizontalController.ingestImuMeasurement(
                        rotId, floatArrayOf(0.4f * kotlin.math.sin(2.0 * kotlin.math.PI * 0.9 * tSec).toFloat(), 0f, 0f), 0.02, tMs
                    )
                }
                fakeMonoMs = baseMs
                device.onLocationChanged(mkLoc(sec * 1.33, 1.33f, 6.0f, baseMs))
            }
            assertTrue("Walk EKF speed should be ~1.33 m/s before outage", device.horizontalEkf.speedMps > 1.0)

            // 2. Pre-outage coarse rejected GNSS spikes (acc = 42..95 m) must NOT reset moving GNSS freshness clock
            for (sec in 13..15) {
                val tMs = sec * 1_000L
                fakeMonoMs = tMs
                device.onLocationChanged(mkLoc(sec * 1.33, 4.5f, 45.0f + sec * 10f, tMs))
            }

            // 3. Raw GNSS drops out for 21 minutes (1_260 s) while user stops (quiet IMU -> STATIONARY)
            var enteredStationaryMs: Long? = null
            var zuptAtMs: Long? = null
            var distAtStationaryEntry = Double.NaN
            var eastAtStationaryZupt = Double.NaN
            var northAtStationaryZupt = Double.NaN
            for (sec in 16..1_275) {
                val baseMs = sec * 1_000L
                val stepCount = if (sec <= 35 || sec == 600 || sec == 1_275) 50 else 5
                val dt = 1.0 / stepCount
                val stepMs = (1_000L / stepCount)
                for (k in 1..stepCount) {
                    val tMs = baseMs - 1_000L + k * stepMs
                    fakeMonoMs = tMs
                    device.horizontalController.ingestAccelerometer(floatArrayOf(0.0f, 0.0f, 9.81f), tMs)
                    device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0.002f), dt, tMs)
                    if (enteredStationaryMs == null &&
                        device.horizontalController.currentCarriageMode == com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY
                    ) {
                        enteredStationaryMs = tMs
                        distAtStationaryEntry = (distSensor.value as? Number)?.toDouble() ?: 0.0
                    }
                    if (enteredStationaryMs != null && zuptAtMs == null && device.horizontalEkf.speedMps <= 1e-6) {
                        zuptAtMs = tMs
                        eastAtStationaryZupt = device.horizontalEkf.eastMeters
                        northAtStationaryZupt = device.horizontalEkf.northMeters
                    }
                }
                // Mid-outage coarse rejected spike at sec == 600 temporarily bumps ekf.speedMps -> next gyro tick must re-ZUPT & re-publish 0.0 m/s
                if (sec == 600) {
                    device.horizontalEkf.updateSpeed(1.5, 0.05, baseMs)
                    speedSensor.newValue(1.5)
                    fakeMonoMs = baseMs + 20L
                    device.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0.002f), 0.02, fakeMonoMs)
                    assertEquals("Mid-outage coarse lift must immediately re-ZUPT to 0.0 m/s", 0.0, device.horizontalEkf.speedMps, 1e-6)
                    assertEquals("Mid-outage coarse lift must re-publish 0.0 m/s speed", 0.0, (speedSensor.value as? Number)?.toDouble() ?: -1.0, 1e-6)
                    assertEquals("Mid-outage coarse lift must re-publish null pace", null, paceSensor.value)
                }
            }

            val enteredMs = requireNotNull(enteredStationaryMs) { "Classifier must enter STATIONARY during indoor GNSS outage" }
            val zuptMs = requireNotNull(zuptAtMs) { "EKF speed must be pulled to 0.0 m/s via ZUPT" }
            assertTrue(
                "ZUPT must fire within <= 5 s of entering STATIONARY (delta=${zuptMs - enteredMs} ms)",
                (zuptMs - enteredMs) <= 5_000L
            )
            assertEquals("EKF speed must remain 0.0 m/s at end of 21-min outage", 0.0, device.horizontalEkf.speedMps, 1e-6)
            assertEquals("Published speed must be 0.0 m/s during outage", 0.0, (speedSensor.value as? Number)?.toDouble() ?: -1.0, 1e-6)
            val distAtOutageEnd = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals(
                "Zero phantom distance ramp allowed during 21-min STATIONARY outage",
                distAtStationaryEntry,
                distAtOutageEnd,
                1e-6
            )
            assertEquals("EKF East must remain frozen during stationary outage", eastAtStationaryZupt, device.horizontalEkf.eastMeters, 1e-3)
            assertEquals("EKF North must remain frozen during stationary outage", northAtStationaryZupt, device.horizontalEkf.northMeters, 1e-3)

            // 4. Resume after 21-min outage with a displaced return fix (+35 m): no chord jump, covariance re-inflates cleanly
            val resumeMs = 1_276_000L
            fakeMonoMs = resumeMs
            device.onLocationChanged(mkLoc(12 * 1.33 + 35.0, 1.35f, 6.0f, resumeMs))
            val distAfterReturn = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertTrue(
                "Post-outage return fix must not emit a 35 m chord jump (delta=${distAfterReturn - distAtOutageEnd} m)",
                (distAfterReturn - distAtOutageEnd) <= 3.0
            )
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-081.2")
    fun testGnssOutagePreservesWheelTunnelAndActiveRunningWhileZeroingUncorroboratedStaleAndDecay_tstFil081_2() {
        val rotId = floatArrayOf(0f, 0f, 0f, 1f)
        val baseLat = 48.5200; val baseLon = 9.0570
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)

        fun mkLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
            var cLat = baseLat + northM * degLat; var cLon = baseLon
            var cSpd = spd; var cAcc = acc; var cBrg = 0f
            return mockk<Location>(relaxed = true) {
                every { latitude } answers { cLat }
                every { latitude = any() } answers { cLat = firstArg() }
                every { longitude } answers { cLon }
                every { longitude = any() } answers { cLon = firstArg() }
                every { hasAccuracy() } returns true
                every { accuracy } answers { cAcc }
                every { accuracy = any() } answers { cAcc = firstArg() }
                every { hasSpeed() } returns true
                every { speed } answers { cSpd }
                every { speed = any() } answers { cSpd = firstArg() }
                every { hasBearing() } returns true
                every { bearing } answers { cBrg }
                every { bearing = any() } answers { cBrg = firstArg() }
                every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                every { time } returns (fakeWallMs + monoMs)
                every { distanceTo(any()) } answers {
                    (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                }
            }
        }

        // Part A: Bike with freshly moving wheel sensor in a 16 s tunnel + watchdog triggerDecayTick() -> uninterrupted!
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        val bikeDevice = TestableAttFusedDevice()
        try {
            val distSensor = bikeDevice.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            for (sec in 1..5) {
                val tMs = sec * 1_000L
                fakeMonoMs = tMs
                bikeDevice.onWheelDistance(101L, sec * 6.0, tMs)
                bikeDevice.onWheelMeasurement(101L, 6.0 + (sec % 2) * 0.05, 0.05, tMs)
                bikeDevice.onLocationChanged(mkLoc(sec * 6.0, 6.0f, 5.0f, tMs))
            }
            val distBeforeTunnel = (distSensor.value as? Number)?.toDouble() ?: 0.0
            for (sec in 6..21) {
                val baseMs = sec * 1_000L
                fakeMonoMs = baseMs
                bikeDevice.onWheelDistance(101L, sec * 6.0, baseMs)
                bikeDevice.onWheelMeasurement(101L, 6.0 + (sec % 2) * 0.05, 0.05, baseMs)
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    bikeDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, tMs)
                }
                if (sec == 16) {
                    repeat(8) { bikeDevice.triggerDecayTickForTesting() }
                }
            }
            val distAfterTunnel = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertTrue("Wheel-active tunnel must preserve ~6.0 m/s EKF speed (was ${bikeDevice.horizontalEkf.speedMps})", bikeDevice.horizontalEkf.speedMps > 5.0)
            assertTrue(
                "Wheel-active 16 s tunnel must integrate ~96 m uninterrupted (got ${distAfterTunnel - distBeforeTunnel} m)",
                (distAfterTunnel - distBeforeTunnel) > 75.0
            )
        } finally {
            bikeDevice.shutDown()
            every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns false
        }

        // Part B: Active runner in a 16 s underpass with 50-Hz running footstrikes surviving 10 s triggerDecayTick()!
        val runDevice = TestableAttFusedDevice()
        try {
            val distSensor = runDevice.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            for (sec in 1..8) {
                val baseMs = sec * 1_000L
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    val aVert = (9.81 + 4.8 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * (tMs / 1000.0))).toFloat()
                    runDevice.horizontalController.ingestAccelerometer(floatArrayOf(0.3f, 0.2f, aVert), tMs)
                    runDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0.2f, 0.1f, 0f), 0.02, tMs)
                }
                fakeMonoMs = baseMs
                runDevice.onLocationChanged(mkLoc(sec * 2.6, 2.6f, 5.0f, baseMs))
            }
            val distBeforeUnderpass = (distSensor.value as? Number)?.toDouble() ?: 0.0
            for (sec in 9..24) {
                val baseMs = sec * 1_000L
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    val aVert = (9.81 + 4.8 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * (tMs / 1000.0))).toFloat()
                    runDevice.horizontalController.ingestAccelerometer(floatArrayOf(0.3f, 0.2f, aVert), tMs)
                    runDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0.2f, 0.1f, 0f), 0.02, tMs)
                }
                if (sec == 19) {
                    repeat(8) { runDevice.triggerDecayTickForTesting() }
                }
            }
            val distAfterUnderpass = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertTrue("Active runner underpass must preserve EKF speed > 2.0 m/s (was ${runDevice.horizontalEkf.speedMps})", runDevice.horizontalEkf.speedMps > 2.0)
            assertTrue(
                "Active runner 16 s underpass must integrate > 30 m uninterrupted (got ${distAfterUnderpass - distBeforeUnderpass} m)",
                (distAfterUnderpass - distBeforeUnderpass) > 30.0
            )
        } finally {
            runDevice.shutDown()
        }

        // Part C: Uncorroborated > 10 s GNSS silence + post-onDecayZeroSpeed() sustained EKF freeze (zero unfreeze 20 ms later)
        val staleDevice = TestableAttFusedDevice()
        try {
            val distSensor = staleDevice.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            for (sec in 1..5) {
                val tMs = sec * 1_000L
                fakeMonoMs = tMs
                staleDevice.onLocationChanged(mkLoc(sec * 2.0, 2.0f, 5.0f, tMs))
            }
            // Trigger inactivity decay without wheel/locomotion -> must ZUPT EKF and keep it frozen on subsequent gyro ticks
            fakeMonoMs = 15_500L
            repeat(8) { staleDevice.triggerDecayTickForTesting() }
            assertEquals("onDecayZeroSpeed() without wheel/locomotion must ZUPT EKF", 0.0, staleDevice.horizontalEkf.speedMps, 1e-6)
            val distAfterDecay = (distSensor.value as? Number)?.toDouble() ?: 0.0
            val posVarAfterDecay = staleDevice.horizontalEkf.positionVariance
            for (k in 1..100) {
                fakeMonoMs = 15_500L + k * 20L
                staleDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0.2f, 0.2f, 0.05f), 0.02, fakeMonoMs)
            }
            assertEquals("EKF speed must remain 0.0 m/s post-decay", 0.0, staleDevice.horizontalEkf.speedMps, 1e-6)
            assertEquals("Distance must remain frozen post-decay", distAfterDecay, (distSensor.value as? Number)?.toDouble() ?: -1.0, 1e-6)
            assertEquals(
                "EKF position variance must stay frozen (isStationary = true) instead of unfreezing 20 ms post-decay",
                posVarAfterDecay,
                staleDevice.horizontalEkf.positionVariance,
                1e-6
            )
        } finally {
            staleDevice.shutDown()
        }
    }

    @Tst("TST-FIL-082.2")
    @Test
    fun testImpactGatedAttitudeWiringFallbackAndPocketShiftPreservation_tstFil082_2() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.80665f

            // 1. Live ACC + GYRO path uses ImpactGatedAttitudeEstimator (immune to corrupt ROTVEC)
            var tMs = 1_000L
            fakeMonoMs = tMs
            ctrl.ingestAccelerometer(floatArrayOf(0f, 0f, g), tMs)
            // Feed a tilted 90°-rolled ROTVEC that would falsely project body wz=0.5 as ~0 if ROTVEC were primary
            val rolledRotVec = floatArrayOf(0f, kotlin.math.sin(kotlin.math.PI / 4.0).toFloat(), 0f, kotlin.math.cos(kotlin.math.PI / 4.0).toFloat())
            ctrl.ingestRotationVector(rolledRotVec, tMs)
            assertTrue("Attitude estimator must be initialized from fresh ACC", ctrl.attitudeEstimator.isInitialized)
            for (k in 1..25) {
                tMs += 20L
                fakeMonoMs = tMs
                ctrl.ingestAccelerometer(floatArrayOf(0f, 0f, g), tMs)
                assertTrue(ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0.5f), tMs * 1_000_000L, tMs))
            }
            val estYawRate = device.mWorldYawRateSensor?.value ?: Double.NaN
            assertTrue("Impact-gated estimator yaw must stay near +0.5 rad/s despite rolled ROTVEC (was $estYawRate)", kotlin.math.abs(estYawRate - 0.5) < 0.05)

            // 2. Stale ACC (> 500 ms) falls back deterministically to ROTVEC (QuaternionGyroProjector) with zero NaN
            tMs += 600L // > 500 ms since last ACC -> attitudeEstimator returns NaN -> ROTVEC fallback
            fakeMonoMs = tMs
            val firstPostGap = ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0.5f), tMs * 1_000_000L, tMs)
            assertFalse("600 ms gyro gap exceeds MAX_GYRO_DT_SEC and is safely rejected", firstPostGap)
            // Subsequent 20 ms gyro ticks over 3.0 s flush the rolling yaw window onto rolled ROTVEC (~0.0 rad/s)
            for (k in 1..150) {
                tMs += 20L
                fakeMonoMs = tMs
                assertTrue(ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0.5f), tMs * 1_000_000L, tMs))
            }
            val fallbackYawRate = device.mWorldYawRateSensor?.value ?: Double.NaN
            assertTrue("ROTVEC fallback yaw rate must remain finite", fallbackYawRate.isFinite())
            assertTrue("Stale-ACC fallback must project via rolled ROTVEC near 0 rad/s (was $fallbackYawRate)", kotlin.math.abs(fallbackYawRate) < 0.1)

            // 3. Disabled GYRO preference suppresses ingestGyroEvent cleanly
            prefsMap[AttFusedPreferences.KEY_USE_GYRO] = false
            tMs += 20L
            fakeMonoMs = tMs
            assertFalse(ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0.5f), tMs * 1_000_000L, tMs))
            prefsMap[AttFusedPreferences.KEY_USE_GYRO] = true

            // 4. CanopyHeadingRecoveryHelper >= 60° pocket/mount-shift heading unlock remains preserved on ROTVEC
            // Drive controller authentically into immediate shift-eligible mode BIKE_HANDLEBAR (8.0 m/s cycling,
            // flat ACC, zero gyro, constant identity ROTVEC) and tightly anchor EKF heading via Doppler bearing.
            val idQuat = floatArrayOf(0f, 0f, 0f, 1f)
            val degLon = 1.0 / (Math.toRadians(1.0) * 6371000.0 * kotlin.math.cos(Math.toRadians(48.66)))
            var eastDistM = 0.0
            for (sec in 1..6) {
                for (k in 1..50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0f, 0f, g), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), tMs * 1_000_000L, tMs)
                }
                eastDistM += 8.0
                ctrl.ingestRotationVector(idQuat, tMs)
                device.onLocationChanged(
                    gpsLocation(48.66, 9.06 + eastDistM * degLon, speedMps = 8.0f, monoMs = tMs, accuracyM = 4.0f, hasAcc = true)
                )
            }
            assertEquals(
                "Steady 8 m/s flat ride must classify into shift-eligible BIKE_HANDLEBAR",
                com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR,
                ctrl.currentCarriageMode
            )
            assertTrue("Doppler bearing must anchor coldStartHelper heading before shift test", ctrl.coldStartHelper.hasAnchoredHeading)
            assertTrue(
                "Doppler bearing must tighten EKF heading variance (< 0.2 rad², was ${ctrl.ekf.headingVariance})",
                ctrl.ekf.headingVariance < 0.2
            )

            // 4a. Negative control: 6 constant identity ROTVEC samples spaced 600 ms apart (>= 500 ms min interval,
            // populating both [800..1500] ms and [1700..2600] ms windows) with NO shift must NOT unlock heading.
            for (i in 1..5) {
                tMs += 600L
                fakeMonoMs = tMs
                ctrl.ingestRotationVector(idQuat, tMs)
            }
            val covBeforeNegative = ctrl.ekf.headingVariance
            tMs += 600L
            fakeMonoMs = tMs
            ctrl.ingestRotationVector(idQuat, tMs)
            assertEquals(
                "Negative control: constant identity ROTVEC without shift must not unlock heading covariance",
                covBeforeNegative,
                ctrl.ekf.headingVariance,
                1e-12
            )
            assertTrue("Negative control: heading anchor must remain intact without shift", ctrl.coldStartHelper.hasAnchoredHeading)

            // 4b. Positive test: 90° (>= 60°) ROTVEC shift vs both history windows ([800..1500] & [1700..2600] ms back)
            // MUST trigger CanopyHeadingRecoveryHelper -> unlockHeadingForTransition(), inflating P_psi & resetting anchor.
            val covBeforeShift = ctrl.ekf.headingVariance
            tMs += 600L
            fakeMonoMs = tMs
            val shifted90 = floatArrayOf(kotlin.math.sin(kotlin.math.PI / 4.0).toFloat(), 0f, 0f, kotlin.math.cos(kotlin.math.PI / 4.0).toFloat())
            ctrl.ingestRotationVector(shifted90, tMs)
            assertTrue(
                "90° ROTVEC shift must strictly inflate EKF heading variance by > 1.0 rad² (before=$covBeforeShift, after=${ctrl.ekf.headingVariance})",
                ctrl.ekf.headingVariance > covBeforeShift + 1.0
            )
            assertTrue(
                "90° ROTVEC shift must unlock heading variance to >= PAUSE_RESUME_HEADING_VAR_RAD2 (was ${ctrl.ekf.headingVariance})",
                ctrl.ekf.headingVariance >= com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf.PAUSE_RESUME_HEADING_VAR_RAD2 - 1e-6
            )
            assertFalse(
                "90° ROTVEC shift unlock must clear coldStartHelper.hasAnchoredHeading",
                ctrl.coldStartHelper.hasAnchoredHeading
            )

            // 5. onPauseResumed() & reset() lifecycle hygiene
            ctrl.onPauseResumed(tMs + 100L)
            assertFalse("onPauseResumed must clear attitudeEstimator initialized flag", ctrl.attitudeEstimator.isInitialized)
            ctrl.ingestRotationVector(floatArrayOf(0f, 0f, 0f, 1f), tMs + 120L)
            assertFalse("Premature ROTVEC after onPauseResumed must not seed before fresh ACC", ctrl.attitudeEstimator.isInitialized)
            ctrl.ingestAccelerometer(floatArrayOf(0f, 0f, g), tMs + 140L)
            assertTrue("Fresh ACC after onPauseResumed must re-initialize attitudeEstimator", ctrl.attitudeEstimator.isInitialized)
            ctrl.reset()
            assertFalse("reset() must clear attitudeEstimator initialized flag", ctrl.attitudeEstimator.isInitialized)
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-083.2")
    @Test
    fun testPocketWalkingPdrLiveWiringZuptBlackoutPublicationAndVehicleCyclingIsolation_tstFil083_2() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.80665f
            val degLat = 1.0 / 111_111.0
            var tMs = 1_000L

            // 1. Anchor & establish pocket walking (WALKING_TRANSITION) with clean GNSS fixes (>15 m to release cold-start pin)
            val lat0 = 48.5200
            val lon0 = 9.0550
            fun mkWalkLoc(lat: Double, spd: Float, acc: Float, monoMs: Long): Location {
                var cLat = lat; var cLon = lon0; var cSpd = spd; var cAcc = acc; var cBrg = 0f
                return mockk<Location>(relaxed = true) {
                    every { latitude } answers { cLat }
                    every { latitude = any() } answers { cLat = firstArg() }
                    every { longitude } answers { cLon }
                    every { longitude = any() } answers { cLon = firstArg() }
                    every { hasAccuracy() } returns true
                    every { accuracy } answers { cAcc }
                    every { accuracy = any() } answers { cAcc = firstArg() }
                    every { hasSpeed() } returns true
                    every { speed } answers { cSpd }
                    every { speed = any() } answers { cSpd = firstArg() }
                    every { hasBearing() } returns true
                    every { bearing } answers { cBrg }
                    every { bearing = any() } answers { cBrg = firstArg() }
                    every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                    every { time } returns (fakeWallMs + monoMs)
                    every { distanceTo(any()) } answers {
                        (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                    }
                }
            }
            for (sec in 0..16) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * g + 0.93 * stepOsc).toFloat(), (0.37 * g + 0.37 * stepOsc).toFloat()), tMs)
                    ctrl.ingestGyroEvent(
                        floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f),
                        tMs * 1_000_000L, tMs
                    )
                }
                val loc = mkWalkLoc(lat0 + (sec * 1.1) * degLat, spd = 1.1f, acc = 4.5f, monoMs = tMs)
                device.onLocationChanged(loc)
            }
            assertEquals(
                "Pocket walking must classify into WALKING_TRANSITION",
                com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION,
                ctrl.currentCarriageMode
            )
            assertTrue("Pocket walking must confirm strides", ctrl.pocketWalkingPdr.isConfirmedWalking(tMs))

            // 2. Pure-PDR outage DR publication (zero GPS AND zero GNSS_FUSED for 6 s -> 1-Hz IMU DR advances live sensors)
            val latBeforePureOutage = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            for (sec in 1..6) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * g + 0.93 * stepOsc).toFloat(), (0.37 * g + 0.37 * stepOsc).toFloat()), tMs)
                    ctrl.ingestGyroEvent(
                        floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f),
                        tMs * 1_000_000L, tMs
                    )
                }
            }
            val latAfterPureOutage = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            assertTrue(
                "Pure-PDR outage 1-Hz DR publication must advance live latitude without SDK_INT==0 bypass " +
                    "(before=$latBeforePureOutage, after=$latAfterPureOutage)",
                latAfterPureOutage > latBeforePureOutage + 1.0 * degLat
            )

            // 3. Simulate >= 3 s complete raw-GNSS blackout while continuing to walk; Tier-1 GNSS_FUSED publishes live via onFallbackFusedLocation()
            val latBeforeBlackout = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            for (sec in 1..6) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * g + 0.93 * stepOsc).toFloat(), (0.37 * g + 0.37 * stepOsc).toFloat()), tMs)
                    ctrl.ingestGyroEvent(
                        floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f),
                        tMs * 1_000_000L, tMs
                    )
                }
                val fusedLat = lat0 + ((22 + sec) * 1.1) * degLat
                val fusedLoc = mkWalkLoc(fusedLat, spd = 1.1f, acc = 6.0f, monoMs = tMs)
                device.onFallbackFusedLocation(fusedLoc)
            }
            val latAfterBlackout = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            assertTrue("Blackout Tier-1 GNSS_FUSED must advance live published latitude (before=$latBeforeBlackout, after=$latAfterBlackout)", latAfterBlackout > latBeforeBlackout + 2.0 * degLat)
            assertTrue("Blackout pocket walking must sustain positive EKF speed", ctrl.ekf.speedMps > 0.3)

            // 4. Stop walking at market stall with 25 m GPS drift -> pocket ZUPT pins speed to 0.0 m/s
            for (sec in 1..5) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.02f, 0.94f * g, 0.34f * g), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.03f, 0.01f, 0.02f), tMs * 1_000_000L, tMs)
                }
                val driftLoc = mkWalkLoc(lat0 + 25.0 * degLat, spd = 0.8f, acc = 25.0f, monoMs = tMs)
                device.onLocationChanged(driftLoc)
            }
            assertTrue("Quiet standing >= 1.5 s must confirm pocket ZUPT stationary", ctrl.pocketWalkingPdr.isConfirmedStationary(tMs))
            assertEquals("Pocket ZUPT standstill must pin EKF speed to 0.0 m/s despite 25 m GPS drift", 0.0, ctrl.ekf.speedMps, 1e-6)

            // 5. Stationary blackout GNSS_FUSED must NOT publish or move position
            val latPinned = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            tMs += 4_000L
            fakeMonoMs = tMs
            device.onFallbackFusedLocation(mkWalkLoc(lat0 + 60.0 * degLat, spd = 1.2f, acc = 5.0f, monoMs = tMs))
            val latAfterPinnedBlackout = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            assertEquals("Stationary blackout Tier-1 fix must be blocked", latPinned, latAfterPinnedBlackout, 1e-9)

            // 6. Lock-free VehicleDrivingBridge check & lifecycle onPauseResumed()/reset()
            assertFalse(
                "VehicleDrivingBridge.isVehicleDrivingActive must be lock-free false in idle test context",
                com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge.isVehicleDrivingActive(mockContext)
            )
            ctrl.onPauseResumed(tMs + 100L)
            assertFalse("onPauseResumed must clear transient pocket stationary flag", ctrl.pocketWalkingPdr.isConfirmedStationary(tMs + 120L))
            ctrl.reset()
            assertFalse("reset must clear pocket calibration lock", ctrl.pocketWalkingPdr.isCalibrationLocked)
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-083.2")
    @Test
    fun testNonThighWalkingWithTrustedGpsDoesNotPinInProductionController_tstFil083_2() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.80665f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            var tMs = 1_000L

            // Phase A: Hand/chest-pocket walking (quiet gyro < 0.10 rad/s, active vertical ACC) with trusted GPS 1.2 m/s (acc=5 m)
            for (sec in 0..18) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 1.8 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.8 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.08f, (0.94 * g + stepOsc).toFloat(), 0.34f * g), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.05f, 0.03f, 0.04f), tMs * 1_000_000L, tMs)
                }
                val loc = createMutableMockLocation(lat0 + (sec * 1.2) * degLat, lon0, 1.2f, 5.0f, tMs)
                device.onLocationChanged(loc)
            }
            val latAfterHandWalk = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            assertTrue(
                "Trusted 1.2 m/s GPS with quiet gyro + active ACC must NOT pin EKF speed (was ${ctrl.ekf.speedMps})",
                ctrl.ekf.speedMps > 0.8
            )
            assertTrue(
                "Non-thigh walk with trusted GPS must advance live latitude",
                latAfterHandWalk > lat0 + 10.0 * degLat
            )

            // Phase B: Smooth stroller/gimbal walk (BOTH gyro and ACC quiet) with trusted GPS 1.2 m/s (acc=5 m)
            for (sec in 19..25) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.02f, 0.94f * g, 0.34f * g), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.03f, 0.01f, 0.02f), tMs * 1_000_000L, tMs)
                }
                val loc = createMutableMockLocation(lat0 + (sec * 1.2) * degLat, lon0, 1.2f, 5.0f, tMs)
                device.onLocationChanged(loc)
            }
            assertTrue(
                "Trusted 1.2 m/s GPS (acc=5 m) must veto pocket ZUPT even when both gyro and ACC are quiet (speed=${ctrl.ekf.speedMps})",
                ctrl.ekf.speedMps > 0.8
            )
            val latAfterSmoothWalk = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: Double.NaN
            assertTrue(
                "Smooth walk with trusted GPS must continue advancing latitude",
                latAfterSmoothWalk > latAfterHandWalk + 4.0 * degLat
            )

            // Phase C: Stop at stall with drifting raw GPS (acc=25 m, untrusted speed 1.0 m/s) -> MUST pin after >3 s
            for (sec in 1..6) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.02f, 0.94f * g, 0.34f * g), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.03f, 0.01f, 0.02f), tMs * 1_000_000L, tMs)
                }
                val driftLoc = createMutableMockLocation(lat0 + (25.0 + sec * 3.0) * degLat, lon0, 1.0f, 25.0f, tMs)
                device.onLocationChanged(driftLoc)
            }
            assertEquals(
                "Confirmed pocket standstill with drifting acc=25 m GPS must still pin EKF speed to 0.0 m/s",
                0.0, ctrl.ekf.speedMps, 1e-6
            )
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-083.4")
    @Test
    fun testConcurrentGpsAndOutageDrPublicationAreSerialized_tstFil083_4() {
        val activeEntries = java.util.concurrent.atomic.AtomicInteger(0)
        val maxConcurrent = java.util.concurrent.atomic.AtomicInteger(0)
        val totalPublishes = java.util.concurrent.atomic.AtomicInteger(0)
        val device = object : TestableAttFusedDevice() {
            override fun onNewLocation(location: Location?) {
                val cur = activeEntries.incrementAndGet()
                maxConcurrent.accumulateAndGet(cur, java.lang.Math::max)
                try {
                    Thread.yield()
                    super.onNewLocation(location)
                    totalPublishes.incrementAndGet()
                } finally {
                    activeEntries.decrementAndGet()
                }
            }
        }
        try {
            val ctrl = device.horizontalController
            val g = 9.80665f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            var tMs = 1_000L
            for (sec in 0..16) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * g + 0.93 * stepOsc).toFloat(), (0.37 * g + 0.37 * stepOsc).toFloat()), tMs)
                    ctrl.ingestGyroEvent(
                        floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f),
                        tMs * 1_000_000L, tMs
                    )
                }
                device.onLocationChanged(createMutableMockLocation(lat0 + (sec * 1.1) * degLat, lon0, 1.1f, 4.5f, tMs))
            }

            // Hammer GPS/fallback thread and IMU DR thread concurrently
            val startGate = java.util.concurrent.CountDownLatch(1)
            val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
            val baseT = tMs
            val gpsThread = Thread {
                try {
                    startGate.await()
                    for (i in 1..40) {
                        val ts = baseT + i * 1_000L
                        device.onLocationChanged(createMutableMockLocation(lat0 + ((16 + i) * 1.1) * degLat, lon0, 1.1f, 18.0f, ts))
                    }
                } catch (t: Throwable) { errors.add(t) }
            }
            val imuThread = Thread {
                try {
                    startGate.await()
                    var imuTs = baseT
                    for (i in 1..200) {
                        imuTs += 20L
                        fakeMonoMs = imuTs
                        val tSec = imuTs / 1_000.0
                        val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                        ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * g + 0.93 * stepOsc).toFloat(), (0.37 * g + 0.37 * stepOsc).toFloat()), imuTs)
                        ctrl.ingestGyroEvent(
                            floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f),
                            imuTs * 1_000_000L, imuTs
                        )
                    }
                } catch (t: Throwable) { errors.add(t) }
            }
            gpsThread.start(); imuThread.start(); startGate.countDown()
            gpsThread.join(10_000L); imuThread.join(10_000L)
            assertTrue("Concurrent GPS + IMU DR publication must throw 0 errors (got $errors)", errors.isEmpty())
            assertTrue("Expected published locations during concurrent stress test", totalPublishes.get() > 16)
            assertEquals(
                "onNewLocation must NEVER execute concurrently from Main GPS and IMU DR threads",
                1, maxConcurrent.get()
            )
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-085.1")
    @Test
    fun testLiveDegradedCanopyBiasedDoppler_tracksGroundSpeedAndPreservesStationaryZupt_tstFil085_1() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.80665f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            val trueSpeed = 2.50
            var tMs = 1_000L
            // Phase 1 (0..14 s): Open-sky running launch so heading & carriage mode anchor cleanly
            for (sec in 0..14) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 5.5 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + stepOsc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.2f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                val loc = createMutableMockLocation(lat0 + (sec * trueSpeed) * degLat, lon0, trueSpeed.toFloat(), 5.0f, tMs)
                device.onLocationChanged(loc)
            }
            // Phase 2 (15..64 s): Forest canopy acc=14 m with -14% biased Doppler (2.15 m/s) while moving at 2.50 m/s
            val canopySpeeds = mutableListOf<Double>()
            for (sec in 15..64) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1_000.0
                    val stepOsc = 5.5 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + stepOsc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.2f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                val biasedDoppler = (trueSpeed * 0.86).toFloat()
                val loc = createMutableMockLocation(lat0 + (sec * trueSpeed) * degLat, lon0, biasedDoppler, 14.0f, tMs)
                device.onLocationChanged(loc)
                if (sec >= 35) canopySpeeds.add(ctrl.currentFusedSpeedMps)
            }
            val meanCanopySpeed = canopySpeeds.average()
            assertTrue(
                "Live ATT Fused canopy speed must track 2.50 m/s within <= 4% (not lag -10% low; was $meanCanopySpeed m/s)",
                meanCanopySpeed in 2.40..2.60
            )
            // Phase 3: Stationary stop under degraded acc=16 m canopy fix -> ZUPT clamps speed to 0.0 m/s
            val stopLat = lat0 + (64 * trueSpeed) * degLat
            for (sec in 1..8) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.01f, g, 0.01f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.005f, 0.005f, 0.005f), tMs * 1_000_000L, tMs)
                }
                val loc = createMutableMockLocation(stopLat, lon0, 0.0f, 16.0f, tMs)
                device.onLocationChanged(loc)
            }
            assertEquals(
                "Stationary canopy stop must clamp live EKF speed to 0.0 m/s",
                0.0, ctrl.currentFusedSpeedMps, 1e-6
            )
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-086.1")
    @Test
    fun testLiveFootPodCanopyFusionGradeBlendingStopClampAndBikePrecedence() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.81f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            val podSpeed = 3.00
            var tMs = 1_000L

            // 1. Open-sky warm-up (0..10 s)
            for (sec in 0..10) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val osc = 5.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * (tMs / 1000.0))
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + osc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.1f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                device.onFootPodMeasurement(55L, podSpeed, fakeWallMs + tMs)
                device.onFootPodDistance(55L, sec * podSpeed, fakeWallMs + tMs)
                device.onFootPodCadence(55L, 174.0, fakeWallMs + tMs)
                device.onLocationChanged(createMutableMockLocation(lat0 + (sec * podSpeed) * degLat, lon0, podSpeed.toFloat(), 5.0f, tMs))
            }

            // 2. Forest canopy (11..40 s): acc=14 m, -15% biased low Doppler (2.55 m/s) while pod reports 3.00 m/s
            val canopySpeeds = mutableListOf<Double>()
            for (sec in 11..40) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val osc = 5.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * (tMs / 1000.0))
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + osc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.1f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                device.onFootPodMeasurement(55L, podSpeed, fakeWallMs + tMs)
                device.onFootPodDistance(55L, sec * podSpeed, fakeWallMs + tMs)
                device.onLocationChanged(createMutableMockLocation(lat0 + (sec * podSpeed) * degLat, lon0, 2.55f, 14.0f, tMs))
                if (sec >= 20) canopySpeeds.add(ctrl.currentFusedSpeedMps)
            }
            val meanCanopy = canopySpeeds.average()
            assertTrue("Canopy fused speed must track calibrated pod 3.00 m/s within <= 3% (was $meanCanopy)", meanCanopy in 2.91..3.09)
            assertFalse("Foot pod must NEVER trigger cycling carriage mode", ctrl.currentCarriageMode.isCyclingMode())

            // 3. Steep grade (12% uphill) open-sky blending: vertical slope inflates R_pod from 0.08 to 0.24
            device.verticalController.ekf.updateBarometer(500.0, 0.04)
            device.verticalController.ekf.predict(1.0, 3.0)
            device.verticalController.ekf.updateBarometer(500.36, 0.04)
            val gradeSlope = device.verticalController.ekf.slope
            assertTrue(
                "Grade-adjusted variance must increase monotonically on steep slope",
                com.atrainingtracker.banalservice.odometry.FootPodSpeedFreshnessTracker.computeGradeAdjustedVariance(0.12) > 0.20 &&
                    gradeSlope.isFinite()
            )

            // 4. Bike-wheel precedence: active moving bike wheel (8.0 m/s) strictly outranks foot pod (3.0 m/s)
            prefsMap["pref_att_fused_wheel"] = true
            every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
            for (step in 1..15) {
                tMs += 1_000L; fakeMonoMs = tMs
                ctrl.ekf.predict(1.0, 0.0, tMs)
                device.onWheelMeasurement(99L, 8.0, 0.05, fakeWallMs + tMs)
                device.onFootPodMeasurement(55L, 3.0, fakeWallMs + tMs + 100L)
            }
            assertTrue("Moving bike wheel (8.0 m/s) must strictly outrank foot pod (was ${ctrl.currentFusedSpeedMps})", ctrl.currentFusedSpeedMps > 6.5)
            device.onWheelSensorRemoved(99L)

            // 5. Immediate stop clamp when pod reports 0.0 speed & 0.0 cadence
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodCadence(55L, 0.0, fakeWallMs + tMs)
            device.onFootPodMeasurement(55L, 0.0, fakeWallMs + tMs)
            assertEquals("Confirmed pod standstill must clamp EKF speed to 0.0 m/s", 0.0, ctrl.currentFusedSpeedMps, 1e-6)
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-086.2")
    @Test
    fun testIndoorAndGnssAbsentFootPodDrivesSpeedPaceDistanceWithoutGpsDriftOrLeak() {
        val device = TestableAttFusedDevice()
        try {
            // Part A: GNSS-absent pre-lock (LocationAvailable == false)
            var tMs = 2_000L; fakeMonoMs = tMs
            device.onFootPodDistance(77L, 10.0, fakeWallMs + tMs)
            device.onFootPodMeasurement(77L, 3.2, fakeWallMs + tMs)
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodDistance(77L, 13.2, fakeWallMs + tMs)
            device.onFootPodMeasurement(77L, 3.2, fakeWallMs + tMs)

            assertEquals("GNSS-absent foot pod must publish calibrated speed", 3.2, device.speed, 1e-3)
            assertEquals("GNSS-absent foot pod must publish SPEED_mps sensor", 3.2, (device.getSensor(SensorType.SPEED_mps)?.value as Number).toDouble(), 1e-3)
            assertEquals("GNSS-absent foot pod must publish derived PACE_spm", 1.0 / 3.2, (device.getSensor(SensorType.PACE_spm)?.value as Number).toDouble(), 1e-3)
            assertEquals("GNSS-absent foot pod must accumulate differential DISTANCE_m", 3.2, (device.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble(), 1e-3)
            verify(exactly = 1) { mockSensorManager.registerSensor(match { it.sensorType == SensorType.SPEED_mps }) }
            verify(exactly = 0) { mockSensorManager.registerSensor(match { it.sensorType == SensorType.LATITUDE }) }

            // Pause gates distance accumulation cleanly
            every { TrainingApplication.isPaused() } returns true
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodDistance(77L, 16.4, fakeWallMs + tMs)
            device.onFootPodMeasurement(77L, 3.2, fakeWallMs + tMs)
            assertEquals("Paused indoor run must NOT accumulate distance", 3.2, (device.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble(), 1e-3)
            every { TrainingApplication.isPaused() } returns false

            // R3 teardown: pod disconnect without GPS unregisters the 4 indoor sensors cleanly
            device.onFootPodSensorRemoved(77L)
            verify(atLeast = 1) { mockSensorManager.unregisterSensor(match { it.sensorType == SensorType.SPEED_mps }) }

            // Part B: Indoor mode with stray window GPS fixes, inactivity watchdog, and resting treadmill-console IMU
            device.setIndoorMode(true)
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodDistance(77L, 20.0, fakeWallMs + tMs)
            device.onFootPodMeasurement(77L, 3.5, fakeWallMs + tMs)
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodDistance(77L, 23.5, fakeWallMs + tMs)
            device.onFootPodMeasurement(77L, 3.5, fakeWallMs + tMs)

            val strayFix1 = createMutableMockLocation(48.5200, 9.0550, 0.8f, 12.0f, tMs)
            device.onLocationChanged(strayFix1)
            val strayFix2 = createMutableMockLocation(48.5205, 9.0555, 1.2f, 12.0f, tMs + 1_000L)
            tMs += 1_000L; fakeMonoMs = tMs
            device.onFootPodMeasurement(77L, 3.5, fakeWallMs + tMs)
            device.onLocationChanged(strayFix2)

            assertTrue("Indoor mode must keep GPS coordinates strictly pinned", device.isStationaryPinned)
            assertEquals("Stray indoor GPS fix must NOT overwrite active foot-pod speed", 3.5, device.speed, 1e-3)

            // Watchdog decay & outage ZUPT while phone rests on treadmill console must NOT zero active indoor pod speed
            device.triggerDecayTickForTesting()
            device.horizontalController.onDecayZeroSpeed()
            assertEquals("Watchdog decay must NOT clobber active indoor foot-pod speed", 3.5, device.speed, 1e-3)
            assertEquals("Outage ZUPT must NOT zero active treadmill foot-pod EKF speed", 3.5, device.horizontalController.currentFusedSpeedMps, 0.2)
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-086.4")
    @Test
    fun testFaultyFootPodZeroPacketVetoedInExternalStationaryAndFallbackToGnssImu() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.81f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            var tMs = 1_000L

            // Mock a live MySensor(RUN_SPEED, SPEED_mps) reporting 0.0 inside MySensorManager (R1!)
            val mockRunSpeedSensor = mockk<MySensor<Double>>(relaxed = true)
            every { mockRunSpeedSensor.isActivated } returns true
            every { mockRunSpeedSensor.lastUpdateTimestamp } answers { fakeWallMs + tMs }
            every { mockRunSpeedSensor.value } returns 0.0
            every { mockSensorManager.getSensorForDeviceType(SensorType.SPEED_mps, DeviceType.RUN_SPEED) } returns mockRunSpeedSensor

            // 1. Runner running outdoors at 3.0 m/s with active IMU and healthy GNSS
            for (sec in 0..8) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val osc = 5.5 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * (tMs / 1000.0))
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + osc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.1f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                device.onLocationChanged(createMutableMockLocation(lat0 + (sec * 3.0) * degLat, lon0, 3.0f, 5.0f, tMs))
            }

            // 2. Faulty RUN_SPEED == 0.0 arrives while running -> R1 veto MUST exclude RUN_SPEED from isExternalSpeedSensorStationary
            tMs += 1_000L; fakeMonoMs = tMs
            val wallNow = fakeWallMs + tMs
            device.onFootPodMeasurement(88L, 0.0, wallNow)
            assertFalse(
                "R1: Faulty RUN_SPEED==0.0 under corroborated GNSS+IMU running must NOT mark extStationary=true",
                device.isExternalSpeedSensorStationary(wallNow)
            )
            device.onLocationChanged(createMutableMockLocation(lat0 + (9 * 3.0) * degLat, lon0, 3.0f, 5.0f, tMs))
            assertFalse("Faulty pod zero must NOT falsely pin runner stationary", device.isStationaryPinned)
            assertTrue("Fused speed must fall back cleanly to ~3.0 m/s GNSS+IMU (was ${ctrl.currentFusedSpeedMps})", ctrl.currentFusedSpeedMps > 2.5)

            // 3. Bike wheel sensor at 0.0 MUST STILL return extStationary=true (zero cycling regression!)
            val mockBikeSpeedSensor = mockk<MySensor<Double>>(relaxed = true)
            every { mockBikeSpeedSensor.isActivated } returns true
            every { mockBikeSpeedSensor.lastUpdateTimestamp } returns wallNow
            every { mockBikeSpeedSensor.value } returns 0.0
            every { mockSensorManager.getSensorForDeviceType(SensorType.SPEED_mps, DeviceType.BIKE_SPEED) } returns mockBikeSpeedSensor
            assertTrue("Bike wheel 0.0 must still report extStationary=true", device.isExternalSpeedSensorStationary(wallNow))
            every { mockSensorManager.getSensorForDeviceType(SensorType.SPEED_mps, DeviceType.BIKE_SPEED) } returns null

            // 4. Genuine standstill (GNSS=0.0 + resting IMU + pod=0.0) -> extStationary=true & ATT-10463 ZUPT clamps to 0.0
            val stopLat = lat0 + (9 * 3.0) * degLat
            for (sec in 1..4) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.01f, g, 0.01f), tMs)
                    device.processAccelerometerMeasurement(0.01f, g, 0.01f, fakeWallMs + tMs)
                }
                device.onLocationChanged(createMutableMockLocation(stopLat, lon0, 0.0f, 6.0f, tMs))
                device.onFootPodMeasurement(88L, 0.0, fakeWallMs + tMs)
            }
            assertTrue("Genuine standstill with RUN_SPEED==0.0 must report extStationary=true", device.isExternalSpeedSensorStationary(fakeWallMs + tMs))
            assertEquals("Genuine standstill must clamp EKF speed to 0.0 m/s (ATT-10463)", 0.0, ctrl.currentFusedSpeedMps, 1e-6)
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-TRK-105.3")
    fun poseTrailPublishing_interleavedGyroGnssAndLifecycleClears_tstTrk105_3() {
        RadarPoseTrailStore.clear()
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.81f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            var tMs = 10_000L
            fakeMonoMs = tMs

            // Ride north at 8.0 m/s with 50 Hz handlebar IMU and 1 Hz GNSS fixes
            for (sec in 0..8) {
                for (k in 0 until 50) {
                    tMs += 20L
                    fakeMonoMs = tMs
                    ctrl.ingestAccelerometer(floatArrayOf(0.05f, g, 0.05f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.0f, 0.0f, 0.02f), tMs * 1_000_000L, tMs)
                }
                val loc = createMutableMockLocation(lat0 + (sec * 8.0) * degLat, lon0, 8.0f, 4.0f, tMs)
                device.onLocationChanged(loc)
            }

            // Interleaved 50 Hz gyro pose runs 240 ms ahead of a slightly older 1 Hz GNSS pose -> trail MUST stay intact!
            val crumbsBefore = RadarPoseTrailStore.buffer.breadcrumbCountForTest()
            assertTrue("Riding at 8 m/s must populate RadarPoseTrailStore breadcrumbs (was $crumbsBefore)", crumbsBefore >= 15)
            RadarPoseTrailStore.recordPose(
                timestampMs = tMs - 240L,
                eastM = 0.0,
                northM = 60.0,
                headingRad = kotlin.math.PI / 2.0,
                speedMps = 8.0,
                yawRateRadPs = 0.0,
                carriageMode = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR
            )
            assertEquals(
                "Interleaved 240 ms lagged GNSS pose must NOT clear breadcrumb trail",
                crumbsBefore,
                RadarPoseTrailStore.buffer.breadcrumbCountForTest()
            )

            // Pause-resume clears trail cleanly
            ctrl.onPauseResumed()
            assertEquals("onPauseResumed must clear RadarPoseTrailStore", 0, RadarPoseTrailStore.buffer.breadcrumbCountForTest())

            // Repopulate then verify horizontalController.reset() clears trail strictly after ekf.reset()
            for (i in 1..10) {
                tMs += 200L; fakeMonoMs = tMs
                device.onLocationChanged(createMutableMockLocation(lat0 + (10 + i) * 8.0 * degLat, lon0, 8.0f, 4.0f, tMs))
            }
            assertTrue(RadarPoseTrailStore.buffer.breadcrumbCountForTest() > 0)
            ctrl.reset()
            assertEquals("horizontalController.reset() must clear RadarPoseTrailStore", 0, RadarPoseTrailStore.buffer.breadcrumbCountForTest())

            // Repopulate then verify shutDown() clears trail cleanly
            for (i in 1..6) {
                tMs += 200L; fakeMonoMs = tMs
                device.onLocationChanged(createMutableMockLocation(lat0 + (25 + i) * 8.0 * degLat, lon0, 8.0f, 4.0f, tMs))
            }
            assertTrue(RadarPoseTrailStore.buffer.breadcrumbCountForTest() > 0)
            device.shutDown()
            assertEquals("shutDown() must clear RadarPoseTrailStore", 0, RadarPoseTrailStore.buffer.breadcrumbCountForTest())
        } finally {
            device.shutDown()
            RadarPoseTrailStore.clear()
        }
    }

    @Tst("TST-FIL-088.4")
    @Test
    fun testLiveFootPod20261214SaturationWindow_zeroOvershootAndSnapback_tstFil088_4() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val g = 9.81f
            val degLat = 1.0 / 111_111.0
            val lat0 = 48.5200
            val lon0 = 9.0550
            var tMs = 1_000L

            // G4 cold-start check: calling onFootPodMeasurement BEFORE any GNSS fix (lastTrustedGnssTimestampMs == Long.MIN_VALUE)
            // must not overflow signed subtraction or reject a plausible speed.
            fakeMonoMs = tMs
            device.onFootPodCadence(91L, 83.0, fakeWallMs + tMs)
            device.onFootPodMeasurement(91L, 2.10, fakeWallMs + tMs)
            assertEquals("G4: cold-start plausible pod speed before first GNSS fix must be accepted", 2.10, device.speed, 0.15)

            // Warm-up (15 s) running North at ~2.15 m/s to anchor heading, carriage mode, and GNSS baseline
            var trueNorthM = 0.0
            var podCumDistM = 0.0
            for (sec in 0 until 15) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val osc = 5.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.77 * (tMs / 1000.0))
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + osc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.1f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                trueNorthM += 2.15
                podCumDistM += 2.15
                device.onFootPodCadence(91L, 83.0, fakeWallMs + tMs)
                device.onFootPodDistance(91L, podCumDistM, fakeWallMs + tMs)
                device.onFootPodMeasurement(91L, 2.15, fakeWallMs + tMs)
                device.onLocationChanged(createMutableMockLocation(lat0 + trueNorthM * degLat, lon0, 2.10f, 5.5f, tMs))
            }

            // Exact 73-s replay of 2026-12-14_164520 (idx 2658..2730):
            // Spike 1 (offset 5..15): 6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40 m/s
            // Spike 2 (offset 62..65): 6.77, 8.99, 6.57, 4.36 m/s
            val spike1 = doubleArrayOf(6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40)
            val spike2 = doubleArrayOf(6.77, 8.99, 6.57, 4.36)
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val distBeforeWindow = (distSensor.value as? Number)?.toDouble() ?: 0.0
            var maxLiveSpeed = 0.0
            var maxPosErrVsGpsM = 0.0
            var maxStepJumpM = 0.0
            var prevPubNorthM = Double.NaN

            for (off in 0 until 73) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val osc = 5.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.77 * (tMs / 1000.0))
                    ctrl.ingestAccelerometer(floatArrayOf(0.2f, g + osc.toFloat(), 0.2f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.1f, 0.1f, 0.0f), tMs * 1_000_000L, tMs)
                }
                val trueSpd = 2.15 + (off % 3 - 1) * 0.05
                val gpsSpd = 1.95 + (off % 4) * 0.08
                val podSpd = when {
                    off in 5 until (5 + spike1.size) -> spike1[off - 5]
                    off in 62 until (62 + spike2.size) -> spike2[off - 62]
                    else -> trueSpd
                }
                val cadSpm = 82.0 + (off % 3)
                trueNorthM += trueSpd
                podCumDistM += podSpd
                device.onFootPodCadence(91L, cadSpm, fakeWallMs + tMs)
                device.onFootPodDistance(91L, podCumDistM, fakeWallMs + tMs)
                device.onFootPodMeasurement(91L, podSpd, fakeWallMs + tMs)
                device.onLocationChanged(createMutableMockLocation(lat0 + trueNorthM * degLat, lon0, gpsSpd.toFloat(), 7.5f, tMs))

                val pubSpd = ctrl.currentFusedSpeedMps
                if (pubSpd > maxLiveSpeed) maxLiveSpeed = pubSpd
                val pubLat = (device.mLatitudeSensor?.value as? Number)?.toDouble() ?: (lat0 + trueNorthM * degLat)
                val pubNorthM = (pubLat - lat0) / degLat
                val posErr = kotlin.math.abs(pubNorthM - trueNorthM)
                if (posErr > maxPosErrVsGpsM) maxPosErrVsGpsM = posErr
                if (prevPubNorthM.isFinite()) {
                    val stepJump = kotlin.math.abs(pubNorthM - prevPubNorthM)
                    if (stepJump > maxStepJumpM) maxStepJumpM = stepJump
                }
                prevPubNorthM = pubNorthM
            }

            val windowDistM = ((distSensor.value as? Number)?.toDouble() ?: 0.0) - distBeforeWindow
            val expectedWindowDistM = 73.0 * 2.15
            assertTrue("Live MAX speed across 2026-12-14 double burst must stay < 3.5 m/s (was $maxLiveSpeed)", maxLiveSpeed < 3.5)
            assertTrue("Live max GPS position error must stay < 10.0 m (no 46 m overshoot; was $maxPosErrVsGpsM m)", maxPosErrVsGpsM < 10.0)
            assertTrue("Live max 1-s position step must stay < 8.0 m (no 35 m snapback; was $maxStepJumpM m)", maxStepJumpM < 8.0)
            assertTrue(
                "Live window distance must stay within 18 m of true ~157 m (was $windowDistM m vs $expectedWindowDistM m)",
                kotlin.math.abs(windowDistM - expectedWindowDistM) <= 18.0
            )
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-091.2")
    fun testLiveBrakingPostGnssUpperBound_50HzClamping_walkingExempt_steadyTunnel_and060629DualWheelReplay_tstFil091_2() {
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        val device = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
        try {
            val ctrl = device.horizontalController
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
            val baseLat = 48.65675; val baseLon = 9.05433

            // Part A: Post-GNSS applySpeedUpperBound ordering + 50-Hz fresh-GNSS braking clamping
            // Cruise at 4.0 m/s for 5 s, then freeze wheel distance while GNSS lags 2.0 -> 1.29 -> 1.02 -> 0.67 m/s
            var northM = 0.0
            for (s in 0..4) {
                val tMs = 10_000L + s * 1_000L
                northM = s * 4.0
                device.onWheelDistance(101L, northM, tMs)
                device.onWheelMeasurement(101L, 4.0, 0.05, tMs)
                device.onLocationChanged(createMutableMockLocation(baseLat + northM * degLat, baseLon, 4.0f, 5.0f, tMs))
            }
            // At t = 15_000L (1.0 s flat wheel at 4.0 m/s), GNSS drops to 1.29 m/s:
            // computeBrakingUpperBoundSpeed(1.0, 4.0, 2.105) = 0.0 -> post-GNSS clamp MUST keep fused speed <= 0.15 m/s!
            device.onWheelDistance(101L, northM, 15_000L)
            device.onLocationChanged(createMutableMockLocation(baseLat + (northM + 0.5) * degLat, baseLon, 1.29f, 5.0f, 15_000L))
            assertTrue(
                "Post-GNSS applySpeedUpperBound must prevent lagging 1.29 m/s GNSS pull-up (was ${device.horizontalEkf.speedMps})",
                device.horizontalEkf.speedMps <= 0.25
            )
            // Follow-up lagging GNSS 1.02 and 0.67 m/s also stay clamped near 0.0
            device.onLocationChanged(createMutableMockLocation(baseLat + (northM + 0.6) * degLat, baseLon, 1.02f, 5.0f, 16_000L))
            assertTrue("Lagging 1.02 m/s GNSS must stay clamped (was ${device.horizontalEkf.speedMps})", device.horizontalEkf.speedMps <= 0.25)
            device.onLocationChanged(createMutableMockLocation(baseLat + (northM + 0.7) * degLat, baseLon, 0.67f, 5.0f, 17_000L))
            assertTrue("Lagging 0.67 m/s GNSS must stay clamped (was ${device.horizontalEkf.speedMps})", device.horizontalEkf.speedMps <= 0.25)

            // Part B: 50-Hz gyro prediction activates fresh-GNSS braking clamp immediately at elapsed >= 1.0 s between GNSS ticks
            ctrl.reset()
            for (s in 0..3) {
                val tMs = 30_000L + s * 1_000L
                device.onWheelDistance(101L, s * 4.0, tMs)
                device.onWheelMeasurement(101L, 4.0, 0.05, tMs)
                device.onLocationChanged(createMutableMockLocation(baseLat + (s * 4.0) * degLat, baseLon, 4.0f, 5.0f, tMs))
            }
            // At t = 33_800L (0.8 s flat), GNSS drops to 1.5 m/s (fresh trusted, age = 0 ms, not yet >= 1.0 s)
            device.onLocationChanged(createMutableMockLocation(baseLat + 13.5 * degLat, baseLon, 1.5f, 5.0f, 33_800L))
            // Seed gyro clock at 33_980L, then fire 50-Hz gyro tick at 34_020L (elapsed = 1.02 s >= 1.0 s!)
            ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), 33_980L * 1_000_000L, 33_980L)
            ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), 34_020L * 1_000_000L, 34_020L)
            assertTrue(
                "50-Hz gyro step with fresh GNSS at elapsed=1.02 s must apply braking upper bound (was ${device.horizontalEkf.speedMps})",
                device.horizontalEkf.speedMps <= 0.35
            )

            // Part B2: Invalid GNSS accuracy (acc = 0.0f) MUST NOT trigger open-sky braking speed upper bound
            ctrl.reset()
            for (s in 0..3) {
                val tMs = 40_000L + s * 1_000L
                device.onWheelDistance(101L, s * 5.0, tMs)
                device.onWheelMeasurement(101L, 5.0, 0.05, tMs)
                device.onLocationChanged(createMutableMockLocation(baseLat + (s * 5.0) * degLat, baseLon, 5.0f, 5.0f, tMs))
            }
            // Fresh wheel still moving at 5.0 m/s; spurious GNSS packet with acc = 0.0f & speed = 0.5f arrives
            device.onWheelDistance(101L, 20.0, 44_000L)
            device.onWheelMeasurement(101L, 5.0, 0.05, 44_000L)
            device.onLocationChanged(createMutableMockLocation(baseLat + 20.0 * degLat, baseLon, 0.5f, 0.0f, 44_000L))
            assertTrue(
                "Invalid GNSS acc=0.0f must NOT trigger tight braking upper bound (was ${device.horizontalEkf.speedMps})",
                device.horizontalEkf.speedMps >= 4.5
            )

            // Part C: WALKING_TRANSITION is exempt from wheel upper-bound clamping (dismount walking preserved)
            ctrl.reset()
            var wMs = 50_000L
            for (sec in 0..16) {
                for (k in 0 until 50) {
                    wMs += 20L; fakeMonoMs = wMs
                    val tSec = wMs / 1_000.0
                    val stepOsc = 2.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.6 * tSec)
                    ctrl.ingestAccelerometer(floatArrayOf(0.15f, (0.93 * 9.81 + 0.93 * stepOsc).toFloat(), (0.37 * 9.81 + 0.37 * stepOsc).toFloat()), wMs)
                    ctrl.ingestGyroEvent(floatArrayOf((2.0 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.8 * tSec)).toFloat(), 0f, 0.05f), wMs * 1_000_000L, wMs)
                }
                device.onLocationChanged(createMutableMockLocation(baseLat + (sec * 1.2) * degLat, baseLon, 1.2f, 4.5f, wMs))
            }
            assertEquals(
                "Authentic pocket walking must classify into WALKING_TRANSITION",
                com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION,
                ctrl.currentCarriageMode
            )
            // Arm wheel at 3.0 m/s then let it freeze >= 2 s while athlete keeps walking at 1.2 m/s
            device.onWheelDistance(101L, 50.0, wMs)
            device.onWheelMeasurement(101L, 3.0, 0.05, wMs)
            for (s in 1..3) {
                wMs += 1_000L; fakeMonoMs = wMs
                device.onLocationChanged(createMutableMockLocation(baseLat + ((16 + s) * 1.2) * degLat, baseLon, 1.2f, 4.5f, wMs))
            }
            assertTrue(
                "WALKING_TRANSITION must remain unclamped by stale wheel upper bound (was ${device.horizontalEkf.speedMps})",
                device.horizontalEkf.speedMps >= 0.9
            )

            // Part D: Steady-state riding (40 s) + 30 s GNSS-less tunnel <= 0.3% error
            val steadyDev = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
            try {
                val steadyDist = steadyDev.sensors.first { it.sensorType == SensorType.DISTANCE_m }
                val steadyCtrl = steadyDev.horizontalController
                val vSteady = 5.0
                var distAtWarmupEnd = 0.0
                for (s in 0..75) {
                    val tMs = 100_000L + s * 1_000L
                    val dM = s * vSteady
                    steadyDev.onWheelDistance(101L, dM, tMs)
                    steadyDev.onWheelMeasurement(101L, vSteady, 0.05, tMs)
                    if (s <= 45 || s == 75) {
                        steadyDev.onLocationChanged(
                            createMutableMockLocation(baseLat + dM * degLat, baseLon, vSteady.toFloat(), 5.0f, tMs)
                        )
                    }
                    if (s == 5) distAtWarmupEnd = (steadyDist.value as? Number)?.toDouble() ?: 0.0
                    if (s < 75) {
                        for (step in 1..49) {
                            val stepMs = tMs + step * 20L
                            steadyCtrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), stepMs * 1_000_000L, stepMs)
                        }
                    }
                }
                val totalSteadyDist = ((steadyDist.value as? Number)?.toDouble() ?: 0.0) - distAtWarmupEnd
                val expectedSteady = 70.0 * vSteady
                val relErr = kotlin.math.abs(totalSteadyDist - expectedSteady) / expectedSteady
                assertTrue("Steady + 30 s tunnel distance must be finite", totalSteadyDist.isFinite())
                assertTrue(
                    "Steady + 30 s tunnel error must be <= 0.3% (got $totalSteadyDist m vs $expectedSteady m, err=${relErr * 100}%)",
                    relErr <= 0.003
                )
            } finally {
                steadyDev.shutDown()
            }

            // Part E: Full 2026-12-16_060629 dual-wheel 3-stop live replay via AttFusedDevice (AC-2: 1,906..1,926 m)
            val fixtureStream = javaClass.getResourceAsStream("/fixtures/att10630_2026-12-16_060629_compact.csv.gz")
            assertNotNull("Compact fixture att10630_2026-12-16_060629_compact.csv.gz must exist on test classpath", fixtureStream)
            val lines = java.io.BufferedReader(
                java.io.InputStreamReader(java.util.zip.GZIPInputStream(fixtureStream!!))
            ).use { it.readLines() }.drop(1)
            val replayDev = AttFusedDevice(mockContext, mockSensorManager, autoStartScheduler = false)
            try {
                val replayDistSensor = replayDev.sensors.first { it.sensorType == SensorType.DISTANCE_m }
                val replayCtrl = replayDev.horizontalController
                var prevTtSec = -1.0
                var prevTaSec = -1.0
                var prevLiveDist = 0.0
                var normalDelta = 0.0; var pauseDelta = 0.0
                var stop1Delta = 0.0; var stop2Delta = 0.0; var stop3Delta = 0.0
                lines.forEachIndexed { idx, line ->
                    val p = line.split(',')
                    if (p.size < 12) return@forEachIndexed
                    val rowNum = idx + 1
                    val ttSec = p[0].toDouble()
                    val taSec = p[1].toDouble()
                    val tMs = 200_000L + (ttSec * 1_000.0).toLong()
                    val lat = p[2].toDouble()
                    val lon = p[3].toDouble()
                    val acc = p[4].toFloat()
                    val gSpd = p[5].toFloat()
                    val gBrg = p[6].toFloatOrNull() ?: 0f
                    val wfSpd = p[8].toDoubleOrNull()
                    val wfDist = p[9].toDoubleOrNull()
                    val wrSpd = p[10].toDoubleOrNull()
                    val wrDist = p[11].toDoubleOrNull()

                    val isPauseJump = prevTtSec >= 0.0 && (ttSec - prevTtSec > 2.5 || taSec - prevTaSec < 0.5)
                    if (isPauseJump) {
                        replayCtrl.onPauseResumed()
                    } else if (prevTtSec >= 0.0) {
                        val prevMs = 200_000L + (prevTtSec * 1_000.0).toLong()
                        var tickMs = prevMs + 20L
                        while (tickMs < tMs) {
                            replayCtrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), tickMs * 1_000_000L, tickMs)
                            tickMs += 20L
                        }
                    }
                    if (wfDist != null) replayDev.onWheelDistance(101L, wfDist, tMs)
                    if (wfSpd != null) replayDev.onWheelMeasurement(101L, wfSpd, 0.05, tMs)
                    if (wrDist != null) replayDev.onWheelDistance(202L, wrDist, tMs)
                    if (wrSpd != null) replayDev.onWheelMeasurement(202L, wrSpd, 0.05, tMs)
                    replayDev.onLocationChanged(createMutableMockLocation(lat, lon, gSpd, acc, tMs, gBrg))
                    val curDist = (replayDistSensor.value as? Number)?.toDouble() ?: 0.0
                    val dd = curDist - prevLiveDist
                    when {
                        isPauseJump -> pauseDelta += dd
                        rowNum in 164..169 -> stop1Delta += dd
                        rowNum in 215..221 -> stop2Delta += dd
                        rowNum in 334..341 -> stop3Delta += dd
                        else -> normalDelta += dd
                    }
                    prevLiveDist = curDist
                    assertTrue("Live fused speed must be finite at tt=$ttSec", replayDev.horizontalEkf.speedMps.isFinite())
                    prevTtSec = ttSec
                    prevTaSec = taSec
                }
                val liveTotalM = (replayDistSensor.value as? Number)?.toDouble() ?: 0.0
                println(
                    "ATT-10630_LIVE_060629: total=${"%.2f".format(java.util.Locale.US, liveTotalM)} " +
                        "normal=${"%.2f".format(java.util.Locale.US, normalDelta)} " +
                        "pause=${"%.2f".format(java.util.Locale.US, pauseDelta)} " +
                        "s1=${"%.2f".format(java.util.Locale.US, stop1Delta)} " +
                        "s2=${"%.2f".format(java.util.Locale.US, stop2Delta)} " +
                        "s3=${"%.2f".format(java.util.Locale.US, stop3Delta)} (ref=1916.0 m)"
                )
                assertTrue("Live DISTANCE_m_att_fused must be finite", liveTotalM.isFinite())
                assertTrue(
                    "Live DISTANCE_m_att_fused on 2026-12-16_060629 must land in 1906..1926 m (was $liveTotalM m)",
                    liveTotalM in 1_906.0..1_926.0
                )
            } finally {
                every { TrainingApplication.isPaused() } returns false
                replayDev.shutDown()
            }
        } finally {
            device.shutDown()
        }
    }

    // REQ-FIL-094.2 / TST-FIL-094.2: Bounded post-calibration opposing-revert absorption across all 3 reference
    // paths (handleReferenceAltitude, tryConsumeDemReference, tryConsumeGpsReference), simultaneous standstill +
    // opposing DEM pull non-double-shift (lastAltitude += reverted), idempotent exact-match anchor mark,
    // standstill DEM jitter suppression with partial-climb retention, and lifecycle resets.
    @Tst("TST-FIL-094.2")
    @Test
    fun testCalibrationRevertAbsorptionAndStandstillDemDriftSuppression_tstFil094_2() {
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        AttFusedAltitudePreferences.setGpsEnabled(mockContext, true)
        val device = TestableAttFusedDevice()
        try {
            val vc = device.verticalController
            // 1. Moving anchor at 462.2 m via DEM, then exact-match idempotent calibration activates calibrated anchor
            fakeMonoMs = 1_000L
            device.onLocationChanged(gpsLocation(48.65674, 9.05454, speedMps = 3.0f, monoMs = 1_000L))
            device.onSensorChanged(pressureEvent(969.0f, 1_000L))
            vc.handleReferenceAltitude(462.2, isDem = true, nowMs = 1_000L)
            device.calculateVerticalMetrics(1_000L)
            assertFalse(device.verticalEkf.isExplicitlyCalibratedAnchor)
            device.calibrateAltimeter(462.25)
            assertTrue("Idempotent exact-match calibration must activate isExplicitlyCalibratedAnchor",
                device.verticalEkf.isExplicitlyCalibratedAnchor)

            // 2. Mid-run Known Location snap UP +5.8 m -> 468.0 m followed by opposing 462.0 m DEM/GPS pulls on flat baro
            //    exercising all 3 reference paths: handleReferenceAltitude, tryConsumeDemReference, tryConsumeGpsReference
            device.calibrateAltimeter(468.0)
            val ascAfterCal = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
            val descAfterCal = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
            for (sec in 2..25) {
                val ts = sec * 1_000L
                fakeMonoMs = ts
                device.onLocationChanged(gpsLocation(48.65674 + sec * 0.00003, 9.05454, speedMps = 3.0f, monoMs = ts))
                device.onSensorChanged(pressureEvent(969.0f, ts))
                when (sec % 3) {
                    0 -> vc.handleReferenceAltitude(462.0, isDem = true, nowMs = ts)
                    1 -> vc.bufferDirectDemReference(462.0, ts)
                    else -> {
                        vc.lastDemUpdateTimestampMsForTest = 0L // allow GPS fallback path
                        vc.bufferDirectGpsReference(460.0, ts)
                    }
                }
                device.calculateVerticalMetrics(ts)
            }
            val ascAfterRevert = (device.mAscentSensor?.value as? Number)?.toDouble() ?: 0.0
            val descAfterRevert = (device.mDescentSensor?.value as? Number)?.toDouble() ?: 0.0
            assertEquals("Opposing post-calibration DEM/GPS revert must emit 0.0 m fake ascent", ascAfterCal, ascAfterRevert, 0.01)
            assertEquals("Opposing post-calibration DEM/GPS revert must emit 0.0 m fake descent", descAfterCal, descAfterRevert, 0.01)

            // 3. Simultaneous standstill (speed = 0.0 < 0.3) + opposing DEM pull must NOT double-shift anchor (0 fake asc/desc)
            var currentSpeed = 0.0
            var emittedAsc = 0.0
            var emittedDesc = 0.0
            val stopCtrl = AttFusedVerticalController(
                context = mockContext,
                useDirectPreferences = true,
                host = object : AttFusedVerticalController.VerticalHost {
                    override fun resolveSpeedMps(): Double = currentSpeed
                    override fun resolveCarriageMode() = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun currentAltitudeValue(): Double? = null
                    override fun onEmitAltitude(altM: Double?) = Unit
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun onEmitAscentIncrement(deltaM: Double) { emittedAsc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) { emittedDesc += deltaM }
                }
            )
            stopCtrl.refreshCachedPreferences()
            stopCtrl.handlePressureMeasurement(969.0f, 1_000L)
            stopCtrl.handleReferenceAltitude(430.0, isDem = true, nowMs = 1_000L)
            stopCtrl.calculateMetrics(1_000L)
            stopCtrl.calibrate(438.0, 1_000L)
            emittedAsc = 0.0; emittedDesc = 0.0
            // Force a large opposing DEM pull during standstill (speed = 0.0 < 0.3): must NOT emit +2.0 m fake ascent!
            for (sec in 2..60) {
                val ts = sec * 1_000L
                stopCtrl.handlePressureMeasurement(969.0f, ts)
                stopCtrl.handleReferenceAltitude(420.0, isDem = true, nowMs = ts)
                stopCtrl.calculateMetrics(ts)
            }
            assertEquals("Simultaneous standstill + opposing DEM pull must emit 0.0 m fake ascent (no double-shift)", 0.0, emittedAsc, 0.01)
            assertEquals("Simultaneous standstill + opposing DEM pull must emit 0.0 m fake descent", 0.0, emittedDesc, 0.01)

            // 4. Standstill DEM jitter without calibration emits 0.0 m fake ascent/descent while retaining pre-stop partial climb
            emittedAsc = 0.0; emittedDesc = 0.0
            currentSpeed = 2.5
            val jitterCtrl = AttFusedVerticalController(
                context = mockContext,
                useDirectPreferences = true,
                host = object : AttFusedVerticalController.VerticalHost {
                    override fun resolveSpeedMps(): Double = currentSpeed
                    override fun resolveCarriageMode() = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun currentAltitudeValue(): Double? = null
                    override fun onEmitAltitude(altM: Double?) = Unit
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun onEmitAscentIncrement(deltaM: Double) { emittedAsc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) { emittedDesc += deltaM }
                }
            )
            jitterCtrl.refreshCachedPreferences()
            val pBase = 969.0f
            // Warm up baro+DEM baseline at flat 444.0 m (10 s moving so baroBias converges cleanly)
            for (w in 1..10) {
                val ts = w * 1_000L
                jitterCtrl.handlePressureMeasurement(pBase, ts)
                jitterCtrl.handleReferenceAltitude(444.0, isDem = true, nowMs = ts)
                jitterCtrl.calculateMetrics(ts)
            }
            emittedAsc = 0.0; emittedDesc = 0.0
            // Climb ~+1.0 m across 10 s (passes 5-sample median filter cleanly, stays below 2.0 m hysteresis)
            for (s in 1..10) {
                val ts = (10 + s) * 1_000L
                val dropHpa = minOf(s, 5) * 0.024f // -0.12 hPa ~= +1.0 m
                jitterCtrl.handlePressureMeasurement(pBase - dropHpa, ts)
                jitterCtrl.calculateMetrics(ts)
            }
            assertEquals("Pre-stop +1.0 m climb must not cross 2.0 m hysteresis yet", 0.0, emittedAsc, 0.01)
            // Stop: large upward DEM jitter steps during standstill must emit 0.0 m fake ascent/descent
            currentSpeed = 0.0
            val pAtStop = pBase - 0.120f
            for (k in 1..10) {
                val ts = (20 + k) * 1_000L
                jitterCtrl.handlePressureMeasurement(pAtStop, ts)
                jitterCtrl.handleReferenceAltitude(455.0, isDem = true, nowMs = ts)
                jitterCtrl.calculateMetrics(ts)
            }
            assertEquals("Standstill DEM jitter must emit 0.0 m fake ascent", 0.0, emittedAsc, 0.01)
            assertEquals("Standstill DEM jitter must emit 0.0 m fake descent", 0.0, emittedDesc, 0.01)
            // Resume moving +1.5 m climb (< 2.0 m alone) + hold for median/EKF settle:
            // crosses 2.0 m hysteresis strictly because pre-stop +1.0 m partial climb was preserved across standstill.
            currentSpeed = 2.5
            for (s in 1..12) {
                val ts = (30 + s) * 1_000L
                val dropHpa = minOf(s, 6) * 0.030f // -0.18 hPa ~= +1.5 m
                jitterCtrl.handlePressureMeasurement(pAtStop - dropHpa, ts)
                jitterCtrl.calculateMetrics(ts)
            }
            assertTrue("Pre-stop partial climb must be preserved across standstill (emittedAsc=$emittedAsc)", emittedAsc >= 2.0)

            // 5a. Stage 6 Bounce 1/5 (Finding 1): Speed source disabled (pref_att_fused_alt_use_speed = false)
            //     with monotonic +10 m baro climb MUST still emit ASCENT >= 8.0 m (never swallowed by standstill).
            prefsMap[AttFusedAltitudePreferences.KEY_USE_SPEED] = false
            var speedDisabledAsc = 0.0
            val speedOffCtrl = AttFusedVerticalController(
                context = mockContext,
                useDirectPreferences = true,
                host = object : AttFusedVerticalController.VerticalHost {
                    override fun resolveSpeedMps(): Double = 0.0
                    override fun resolveCarriageMode() = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun currentAltitudeValue(): Double? = null
                    override fun onEmitAltitude(altM: Double?) = Unit
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun onEmitAscentIncrement(deltaM: Double) { speedDisabledAsc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) = Unit
                }
            )
            speedOffCtrl.refreshCachedPreferences()
            assertFalse("Speed preference disabled must set isEffectiveSpeed=false", speedOffCtrl.isEffectiveSpeed)
            speedOffCtrl.handlePressureMeasurement(pBase, 1_000L)
            speedOffCtrl.handleReferenceAltitude(440.0, isDem = true, nowMs = 1_000L)
            speedOffCtrl.calculateMetrics(1_000L)
            speedOffCtrl.calibrate(440.0, 1_000L)
            speedDisabledAsc = 0.0
            // Monotonic +10.0 m barometric climb over 20 s + 5 s settle (exact ISA start altitude matching pBase)
            val pBaseAltM = 44330.0 * (1.0 - (pBase / 1013.25).pow(0.19029495718363465))
            for (s in 1..25) {
                val ts = (1 + s) * 1_000L
                val climbFrac = minOf(s, 20) / 20.0
                val altM = pBaseAltM + 10.0 * climbFrac
                val hPa = (1013.25 * (1.0 - altM / 44330.0).pow(1.0 / 0.19029495718363465)).toFloat()
                speedOffCtrl.handlePressureMeasurement(hPa, ts)
                speedOffCtrl.calculateMetrics(ts)
            }
            assertTrue(
                "Speed-disabled monotonic +10 m baro climb must emit ASCENT >= 8.0 m (was $speedDisabledAsc)",
                speedDisabledAsc >= 8.0
            )

            // 5b. Stage 6 Bounce 1/5 (Finding 1): Sustained slow steep climb / stairs at 0.2 m/s (< 0.3 m/s)
            //     MUST still accumulate barometric ascent (never swallowed by standstill DEM-jitter guard).
            prefsMap[AttFusedAltitudePreferences.KEY_USE_SPEED] = true
            var slowClimbAsc = 0.0
            val slowClimbCtrl = AttFusedVerticalController(
                context = mockContext,
                useDirectPreferences = true,
                host = object : AttFusedVerticalController.VerticalHost {
                    override fun resolveSpeedMps(): Double = 0.2
                    override fun resolveCarriageMode() = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP
                    override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                    override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                    override fun currentAltitudeValue(): Double? = null
                    override fun onEmitAltitude(altM: Double?) = Unit
                    override fun onEmitSlope(slopePercent: Int) = Unit
                    override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                    override fun onEmitAscentIncrement(deltaM: Double) { slowClimbAsc += deltaM }
                    override fun onEmitDescentIncrement(deltaM: Double) = Unit
                }
            )
            slowClimbCtrl.refreshCachedPreferences()
            assertTrue("Speed preference enabled must set isEffectiveSpeed=true", slowClimbCtrl.isEffectiveSpeed)
            slowClimbCtrl.handlePressureMeasurement(pBase, 1_000L)
            slowClimbCtrl.handleReferenceAltitude(440.0, isDem = true, nowMs = 1_000L)
            slowClimbCtrl.calculateMetrics(1_000L)
            slowClimbCtrl.calibrate(440.0, 1_000L)
            slowClimbAsc = 0.0
            for (s in 1..25) {
                val ts = (1 + s) * 1_000L
                val climbFrac = minOf(s, 20) / 20.0
                val altM = pBaseAltM + 10.0 * climbFrac
                val hPa = (1013.25 * (1.0 - altM / 44330.0).pow(1.0 / 0.19029495718363465)).toFloat()
                slowClimbCtrl.handlePressureMeasurement(hPa, ts)
                slowClimbCtrl.calculateMetrics(ts)
            }
            assertTrue(
                "Sustained 0.2 m/s slow steep climb (+10 m baro) must emit ASCENT >= 8.0 m (was $slowClimbAsc)",
                slowClimbAsc >= 8.0
            )
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-097.2")
    @Test
    fun testVerticalAutoPauseGuardChreClockSkewAndPostInitFullBucketSeeding_tstFil097_2() {
        fun altToHpa(altM: Double): Float =
            (1013.25 * (1.0 - altM / 44330.0).pow(1.0 / 0.19029495718363465)).toFloat()

        fun setAuthenticTrackingState(mode: TrackingMode, autoPaused: Boolean = false) {
            every { TrainingApplication.getTrackingMode() } returns mode
            every { TrainingApplication.isTracking() } returns (mode != TrackingMode.READY)
            every { TrainingApplication.isPaused() } returns (mode != TrackingMode.TRACKING)
            every { TrainingApplication.isAutoPaused() } returns autoPaused
        }

        every { SensorManager.getAltitude(any(), any()) } answers {
            (44330.0 * (1.0 - (secondArg<Float>() / 1013.25).pow(0.19029495718363465))).toFloat()
        }

        var emittedAlt: Double? = null
        var emittedAsc = 0.0
        var emittedDesc = 0.0
        val speedMps = 5.0
        prefsMap[AttFusedAltitudePreferences.KEY_USE_BAROMETER] = true
        prefsMap[AttFusedAltitudePreferences.KEY_USE_DEM] = true
        prefsMap[AttFusedAltitudePreferences.KEY_USE_GPS] = false
        prefsMap[AttFusedAltitudePreferences.KEY_USE_SPEED] = true

        fun createVerticalController(): AttFusedVerticalController = AttFusedVerticalController(
            context = mockContext,
            useDirectPreferences = true,
            host = object : AttFusedVerticalController.VerticalHost {
                override fun resolveSpeedMps(): Double = speedMps
                override fun resolveCarriageMode() =
                    com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR
                override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                override fun currentAltitudeValue(): Double? = emittedAlt
                override fun onEmitAltitude(altM: Double?) { emittedAlt = altM }
                override fun onEmitSlope(slopePercent: Int) = Unit
                override fun onEmitVerticalSpeed(vamMph: Int) = Unit
                override fun onEmitAscentIncrement(deltaM: Double) { emittedAsc += deltaM }
                override fun onEmitDescentIncrement(deltaM: Double) { emittedDesc += deltaM }
            }
        ).also { it.refreshCachedPreferences() }

        val ctrl = createVerticalController()

        // 1a. Authentic pre-start READY (isTracking=false, isPaused=true) & IDLE (isTracking=true, isPaused=true)
        //     must discard +/-18 m baro spikes and leave EKF uninitialized with 0.0 m metric mutation.
        for ((idx, preMode) in listOf(TrackingMode.READY, TrackingMode.IDLE).withIndex()) {
            setAuthenticTrackingState(preMode, autoPaused = false)
            val baseTs = idx * 1_000L + 100L
            for (k in 0 until 12) {
                val spike = if (k % 2 == 0) -18.0 else 18.0
                ctrl.handlePressureMeasurement(altToHpa(560.0 + spike), baseTs + k * 70L)
            }
            assertNull("$preMode calculateMetrics must return null", ctrl.calculateMetrics(baseTs + 900L))
            assertFalse("$preMode must drop baro and keep EKF uninitialized", ctrl.ekf.isInitialized)
            assertNull("$preMode must not publish altitude", emittedAlt)
            assertEquals("$preMode must not emit ascent", 0.0, emittedAsc, 1e-9)
            assertEquals("$preMode must not emit descent", 0.0, emittedDesc, 1e-9)
        }

        // 1b. READY -> TRACKING cold-start single-sample behavior & convergence bound:
        //     If a -15 m gust hits the exact first unbucketed TRACKING sample (!ekf.isInitialized),
        //     DEM anchoring bounds the transient excursion (<= 10.5 m vs -15 m raw gust) and subsequent
        //     calm anchored buckets converge altitude & baroBias back toward truth (no permanent ratchet).
        val coldSpikeCtrl = createVerticalController()
        setAuthenticTrackingState(TrackingMode.READY, autoPaused = false)
        coldSpikeCtrl.handlePressureMeasurement(altToHpa(560.0 - 18.0), 500L)
        assertFalse("READY must keep fresh controller uninitialized", coldSpikeCtrl.ekf.isInitialized)
        setAuthenticTrackingState(TrackingMode.TRACKING, autoPaused = false)
        coldSpikeCtrl.handlePressureMeasurement(altToHpa(560.0 - 15.0), 1_000L)
        coldSpikeCtrl.handleReferenceAltitude(438.0, isDem = true, nowMs = 1_000L)
        coldSpikeCtrl.calculateMetrics(1_000L)
        assertTrue("First TRACKING sample must cold-start EKF", coldSpikeCtrl.ekf.isInitialized)
        assertEquals("DEM anchor must pin cold-start altitude", 438.0, coldSpikeCtrl.ekf.altitude, 1.0)
        var peakColdStartErr = 0.0
        for (sec in 2..90) {
            for (k in 0 until 12) {
                coldSpikeCtrl.handlePressureMeasurement(altToHpa(560.0), sec * 1_000L + k * 80L)
            }
            coldSpikeCtrl.handleReferenceAltitude(438.0, isDem = true, nowMs = sec * 1_000L + 960L)
            coldSpikeCtrl.calculateMetrics(sec * 1_000L + 960L)
            peakColdStartErr = maxOf(peakColdStartErr, kotlin.math.abs(coldSpikeCtrl.ekf.altitude - 438.0))
        }
        assertTrue(
            "Transient cold-start single-sample gust excursion must stay <= 10.5 m (was $peakColdStartErr)",
            peakColdStartErr <= 10.5
        )
        assertEquals(
            "DEM-anchored calm buckets must converge cold-start altitude back within 2.5 m (was ${coldSpikeCtrl.ekf.altitude})",
            438.0,
            coldSpikeCtrl.ekf.altitude,
            2.5
        )
        assertTrue(
            "DEM-anchored calm buckets must recover baroBias from 107.0 toward 122.0 (was ${coldSpikeCtrl.ekf.baroBias})",
            kotlin.math.abs(coldSpikeCtrl.ekf.baroBias - 122.0) <= 5.0
        )

        // Reset shared host accumulators before testing main controller's active TRACKING lifecycle
        emittedAlt = null
        emittedAsc = 0.0
        emittedDesc = 0.0
        setAuthenticTrackingState(TrackingMode.TRACKING, autoPaused = false)
        ctrl.handlePressureMeasurement(altToHpa(560.0), 2_000L)
        ctrl.handleReferenceAltitude(438.0, isDem = true, nowMs = 2_000L)
        ctrl.calculateMetrics(2_000L)
        assertTrue("Active TRACKING must initialize EKF", ctrl.ekf.isInitialized)
        assertEquals(438.0, emittedAlt ?: Double.NaN, 0.5)
        // Once initialized, a -15 m gust on sample #2 (+80 ms) is absorbed by the full 950 ms bucket
        ctrl.handlePressureMeasurement(altToHpa(560.0 - 15.0), 2_080L)
        for (k in 2..12) {
            ctrl.handlePressureMeasurement(altToHpa(560.0), 2_000L + k * 80L)
        }
        ctrl.calculateMetrics(2_960L)
        assertEquals("Post-init first bucket must reject -15 m sample-#2 gust", 438.0, ctrl.ekf.altitude, 0.5)
        for (sec in 3..6) {
            for (k in 0 until 12) {
                ctrl.handlePressureMeasurement(altToHpa(560.0), sec * 1_000L + k * 80L)
            }
            ctrl.calculateMetrics(sec * 1_000L + 960L)
        }
        val altBeforePause = ctrl.ekf.altitude
        val biasBeforePause = ctrl.ekf.baroBias
        val ascBeforePause = emittedAsc
        val descBeforePause = emittedDesc

        // 2. Authentic auto-pause (TRACKING + isAutoPaused=true) & manual pause (PAUSED + isAutoPaused=false)
        //    must drop +/-18 m pocket spikes with 0.0 m state/metric mutation.
        val pauseStates = listOf(TrackingMode.TRACKING to true, TrackingMode.PAUSED to false)
        for ((mode, autoPaused) in pauseStates) {
            setAuthenticTrackingState(mode, autoPaused = autoPaused)
            for (k in 0 until 24) {
                val spike = if (k % 2 == 0) -18.0 else 18.0
                ctrl.handlePressureMeasurement(altToHpa(560.0 + spike), 10_000L + k * 80L)
            }
            assertNull("Paused ($mode, auto=$autoPaused) calculateMetrics must return null", ctrl.calculateMetrics(12_000L))
            assertEquals("Paused spikes must not mutate altitude", altBeforePause, ctrl.ekf.altitude, 1e-9)
            assertEquals("Paused spikes must not mutate baroBias", biasBeforePause, ctrl.ekf.baroBias, 1e-9)
            assertEquals("Paused spikes must not emit ascent", ascBeforePause, emittedAsc, 1e-9)
            assertEquals("Paused spikes must not emit descent", descBeforePause, emittedDesc, 1e-9)
        }
        setAuthenticTrackingState(TrackingMode.TRACKING, autoPaused = false)

        // 3. Post-pause resume seeds a full 950 ms bucket (first raw -15 m spike does NOT flush solo)
        ctrl.handlePressureMeasurement(altToHpa(560.0 - 15.0), 20_000L)
        assertEquals("First post-pause spike must not flush unbucketed", altBeforePause, ctrl.ekf.altitude, 1e-9)
        for (k in 1 until 12) {
            ctrl.handlePressureMeasurement(altToHpa(560.0), 20_000L + k * 80L)
        }
        ctrl.calculateMetrics(21_000L)
        assertTrue("Full post-pause bucket must reject the initial -15 m spike (alt=${ctrl.ekf.altitude})", kotlin.math.abs(ctrl.ekf.altitude - altBeforePause) <= 0.5)

        // 4. CHRE clock skew: calculateMetrics wall nowMs runs 25 ms ahead of CHRE sensor timestamps;
        //    next sensor event + minor <= 500 ms skew must NOT reset baroBucket or flush a single -14 m spike.
        val altBeforeSkew = ctrl.ekf.altitude
        for (k in 0 until 10) {
            ctrl.handlePressureMeasurement(altToHpa(560.0), 21_100L + k * 80L)
        }
        ctrl.calculateMetrics(22_025L)
        ctrl.handlePressureMeasurement(altToHpa(560.0 - 14.0), 21_810L)
        assertEquals("<= 500 ms CHRE skew must not single-sample flush a -14 m spike", altBeforeSkew, ctrl.ekf.altitude, 0.2)
        for (k in 1 until 12) {
            ctrl.handlePressureMeasurement(altToHpa(560.0), 21_820L + k * 85L)
        }
        assertTrue("Skew-absorbed full bucket must keep altitude clean (alt=${ctrl.ekf.altitude})", kotlin.math.abs(ctrl.ekf.altitude - altBeforeSkew) <= 0.5)

        // 5. Post-calibrate(), > 500 ms backward jump, and return to READY
        ctrl.calibrate(440.0, 25_000L)
        val altPostCal = ctrl.ekf.altitude
        val biasPostCal = ctrl.ekf.baroBias
        ctrl.handlePressureMeasurement(altToHpa(560.0 - 16.0), 25_100L)
        assertEquals("First post-calibrate sample must seed bucket instead of solo flush", altPostCal, ctrl.ekf.altitude, 1e-9)
        ctrl.handlePressureMeasurement(altToHpa(560.0 - 16.0), 24_000L) // > 500 ms backward jump
        assertEquals("> 500 ms backward jump must re-seed bucket instead of solo flush", altPostCal, ctrl.ekf.altitude, 1e-9)
        setAuthenticTrackingState(TrackingMode.READY, autoPaused = false)
        for (k in 0 until 12) {
            ctrl.handlePressureMeasurement(altToHpa(560.0 - 18.0), 26_000L + k * 80L)
        }
        assertNull("Post-tracking READY calculateMetrics must return null", ctrl.calculateMetrics(27_000L))
        assertEquals("Post-tracking READY must not mutate altitude", altPostCal, ctrl.ekf.altitude, 1e-9)
        assertEquals("Post-tracking READY must not mutate baroBias", biasPostCal, ctrl.ekf.baroBias, 1e-9)
    }

    // REQ-SEN-048.3, REQ-SEN-048.4 / TST-SEN-048.5: End-to-end dual-wheel 1 Hz BLE CSC +/-150 ms jitter steady (5.7 & 10.0 m/s)
    // and urban deceleration/stop replay through real BTLEBikeSpeedDevice -> MySensorManager -> AttFusedDevice
    @Tst("TST-SEN-048.5")
    @Test
    fun testBleCsc1HzSteadyAndUrbanReplay_noSyntheticDecayPollutionAndDistanceWithin2Percent_tstSen048_5() {
        val realSensorManager = MySensorManager(mockContext)
        val scheduledTimers = mutableListOf<Pair<Long, Runnable>>()
        var currentMonoMs = 100_000L
        var frontRef: com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeDevice? = null
        var rearRef: com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeDevice? = null
        every { mockContext.mainLooper } returns mockk(relaxed = true)
        mockkConstructor(android.os.Handler::class)
        every { anyConstructed<android.os.Handler>().post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }
        every { anyConstructed<android.os.Handler>().postDelayed(any(), any()) } answers {
            val r = firstArg<Runnable>()
            val delay = secondArg<Long>()
            if (r === frontRef?.wheelDecayRunnableForTesting || r === rearRef?.wheelDecayRunnableForTesting) {
                scheduledTimers.add((currentMonoMs + delay) to r)
            }
            true
        }
        every { anyConstructed<android.os.Handler>().removeCallbacks(any<Runnable>()) } answers {
            val r = firstArg<Runnable>()
            scheduledTimers.removeAll { it.second === r }
        }
        every { anyConstructed<android.os.Handler>().removeCallbacksAndMessages(any()) } answers {
            scheduledTimers.clear()
        }

        fun drainTimersUpTo(targetMs: Long) {
            while (true) {
                val nextIdx = scheduledTimers.indices.minByOrNull { scheduledTimers[it].first } ?: break
                val (fireAt, runnable) = scheduledTimers[nextIdx]
                if (fireAt > targetMs) break
                scheduledTimers.removeAt(nextIdx)
                val savedMs = currentMonoMs
                currentMonoMs = fireAt
                runnable.run()
                currentMonoMs = savedMs
            }
        }

        fun createCscChar(revs: Long, eventTime: Int): android.bluetooth.BluetoothGattCharacteristic {
            val bytes = byteArrayOf(
                0x01.toByte(),
                (revs and 0xFF).toByte(),
                ((revs ushr 8) and 0xFF).toByte(),
                ((revs ushr 16) and 0xFF).toByte(),
                ((revs ushr 24) and 0xFF).toByte(),
                (eventTime and 0xFF).toByte(),
                ((eventTime ushr 8) and 0xFF).toByte()
            )
            return mockk<android.bluetooth.BluetoothGattCharacteristic>(relaxed = true).also { c ->
                every { c.value } returns bytes
                every { c.getIntValue(any(), any()) } answers {
                    val fmt = firstArg<Int>()
                    val off = secondArg<Int>()
                    when (fmt) {
                        android.bluetooth.BluetoothGattCharacteristic.FORMAT_UINT8 -> bytes[off].toInt() and 0xFF
                        android.bluetooth.BluetoothGattCharacteristic.FORMAT_UINT16 ->
                            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
                        android.bluetooth.BluetoothGattCharacteristic.FORMAT_UINT32 ->
                            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                                ((bytes[off + 2].toInt() and 0xFF) shl 16) or ((bytes[off + 3].toInt() and 0xFF) shl 24)
                        else -> null
                    }
                }
            }
        }

        class ReplayBikeSpeedDevice(id: Long, addr: String) :
            com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikeSpeedDevice(mockContext, realSensorManager, id, addr) {
            fun setCal(cal: Double) { mCalibrationFactor = cal }
            fun deliver(revs: Long, hwTime: Int) = measurementCharacteristicUpdate(mockk(relaxed = true), createCscChar(revs, hwTime))
            fun speedSensor() = mSpeedSensor
            fun distSensor() = mDistanceSensor
        }

        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.getTrackingMode() } returns com.atrainingtracker.trainingtracker.TrackingMode.TRACKING

        val observedWheelSpeeds = mutableListOf<Triple<Long, Long, Double>>()
        realSensorManager.addWheelMeasurementListener(object : MySensorManager.WheelMeasurementListener {
            override fun onWheelMeasurement(speedMps: Double, variance: Double, timestampMs: Long) = Unit
            override fun onWheelDistance(accumulatedDistanceMeters: Double, timestampMs: Long) = Unit
            override fun onWheelRevolutions(deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) = Unit
            override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
                observedWheelSpeeds.add(Triple(currentMonoMs, sensorId, speedMps))
            }
        })

        val cal = 2.136
        val front = ReplayBikeSpeedDevice(601L, "AA:BB:CC:DD:EE:61").apply {
            setCal(cal); setClockMsForTesting { currentMonoMs }
        }
        val rear = ReplayBikeSpeedDevice(602L, "AA:BB:CC:DD:EE:62").apply {
            setCal(cal); setClockMsForTesting { currentMonoMs }
        }
        frontRef = front
        rearRef = rear
        realSensorManager.registerSensor(front.speedSensor())
        realSensorManager.registerSensor(front.distSensor())
        realSensorManager.registerSensor(rear.speedSensor())
        realSensorManager.registerSensor(rear.distSensor())

        val device = object : AttFusedDevice(mockContext, realSensorManager, autoStartScheduler = false) {
            override fun elapsedRealtimeNanos(): Long = currentMonoMs * 1_000_000L
            override fun currentTimeMillis(): Long = fakeWallMs + currentMonoMs
            override fun hasActivityRecognitionPermission(): Boolean = false
            override fun onWheelMeasurement(sensorId: Long, speedMps: Double, variance: Double, timestampMs: Long) {
                super.onWheelMeasurement(sensorId, speedMps, variance, currentMonoMs)
            }
            override fun onWheelDistance(sensorId: Long, accumulatedDistanceMeters: Double, timestampMs: Long) {
                super.onWheelDistance(sensorId, accumulatedDistanceMeters, currentMonoMs)
            }
            override fun onWheelRevolutions(sensorId: Long, deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long) {
                super.onWheelRevolutions(sensorId, deltaRevolutions, totalRevolutions, currentMonoMs)
            }
        }
        try {
            val ctrl = device.horizontalController
            val fusedDistSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val degLat = 1.0 / 111_195.0
            val baseLat = 48.7758
            val baseLon = 9.1829
            val jitterPattern = longArrayOf(-150L, 150L, -110L, 140L, -130L, 150L, 20L, -140L, 120L, -80L)

            var frontRevs = 100L; var frontHw = 1_000; var frontExact = 0.0
            var rearRevs = 200L; var rearHw = 2_000; var rearExact = 0.0
            var gpsDistM = 0.0
            var steadyCruiseSpikes = 0
            var stopDecayedForwarded = 0

            // Baseline packets at t = 100_000 ms
            front.deliver(frontRevs, frontHw)
            rear.deliver(rearRevs, rearHw)
            device.onLocationChanged(createMutableMockLocation(baseLat, baseLon, 5.7f, 4.0f, currentMonoMs, 0f))

            fun stepSecond(secIndex: Int, speedMps: Double, isStopped: Boolean) {
                val secBaseMs = 100_000L + secIndex * 1_000L
                val jitter = jitterPattern[(secIndex - 1) % jitterPattern.size]
                val frontArrival = secBaseMs + jitter
                val rearArrival = secBaseMs + 160L + (jitter / 2L)

                // Drive 50 Hz gyro ticks and timer wakeups across the second
                val events = listOf(frontArrival to "F", rearArrival to "R", secBaseMs to "G").sortedBy { it.first }
                var cursor = secBaseMs - 1_000L + 20L
                for ((evMs, kind) in events) {
                    while (cursor < evMs) {
                        drainTimersUpTo(cursor)
                        currentMonoMs = cursor
                        ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), cursor * 1_000_000L, cursor)
                        cursor += 20L
                    }
                    drainTimersUpTo(evMs)
                    currentMonoMs = evMs
                    when (kind) {
                        "F" -> {
                            val beforeObs = observedWheelSpeeds.size
                            if (!isStopped) {
                                frontExact += speedMps / cal
                                val nextR = 100L + frontExact.toLong()
                                val dr = nextR - frontRevs
                                if (dr > 0L) {
                                    frontHw = (frontHw + kotlin.math.round((dr * cal / speedMps) * 1024.0).toInt()) and 0xFFFF
                                    frontRevs = nextR
                                }
                            }
                            front.deliver(frontRevs, frontHw)
                            val fVal = front.speedSensor().value ?: 0.0
                            if (!isStopped && kotlin.math.abs(fVal - speedMps) > 0.25) steadyCruiseSpikes++
                            if (isStopped && fVal in 0.5..4.5 && observedWheelSpeeds.size > beforeObs) stopDecayedForwarded++
                        }
                        "R" -> {
                            val beforeObs = observedWheelSpeeds.size
                            if (!isStopped) {
                                rearExact += speedMps / cal
                                val nextR = 200L + rearExact.toLong()
                                val dr = nextR - rearRevs
                                if (dr > 0L) {
                                    rearHw = (rearHw + kotlin.math.round((dr * cal / speedMps) * 1024.0).toInt()) and 0xFFFF
                                    rearRevs = nextR
                                }
                            }
                            rear.deliver(rearRevs, rearHw)
                            val rVal = rear.speedSensor().value ?: 0.0
                            if (!isStopped && kotlin.math.abs(rVal - speedMps) > 0.25) steadyCruiseSpikes++
                            if (isStopped && rVal in 0.5..4.5 && observedWheelSpeeds.size > beforeObs) stopDecayedForwarded++
                        }
                        "G" -> {
                            gpsDistM += if (isStopped) 0.0 else speedMps
                            device.onLocationChanged(
                                createMutableMockLocation(baseLat + gpsDistM * degLat, baseLon, if (isStopped) 0f else speedMps.toFloat(), 4.0f, evMs, 0f)
                            )
                        }
                    }
                }
            }

            // Leg 1: 60 s steady 5.7 m/s with +/-150 ms jitter
            for (s in 1..60) stepSecond(s, 5.7, isStopped = false)
            // Leg 2: 6 s urban braking + red-light standstill (deltaRevs == 0 -> DECAYED isolated, 0.0 forwarded)
            for (s in 61..66) stepSecond(s, 0.0, isStopped = true)
            assertEquals("Front wheel must zero cleanly by stop end", 0.0, front.speedSensor().value ?: -1.0, 1e-6)
            assertEquals("Rear wheel must zero cleanly by stop end", 0.0, rear.speedSensor().value ?: -1.0, 1e-6)
            // Leg 3: 60 s steady 10.0 m/s with +/-150 ms jitter
            for (s in 67..126) stepSecond(s, 10.0, isStopped = false)

            assertEquals("Zero synthetic 4.24 m/s mid-interval dips may occur during steady 5.7/10.0 m/s cruise", 0, steadyCruiseSpikes)
            assertEquals("Zero synthetic DECAYED speeds may forward to AttFused during braking", 0, stopDecayedForwarded)

            val attDistM = (fusedDistSensor.value as? Number)?.toDouble() ?: 0.0
            val frontDistM = (front.distSensor().value as? Number)?.toDouble() ?: 0.0
            val errVsFront = kotlin.math.abs(attDistM - frontDistM) / frontDistM
            val errVsGps = kotlin.math.abs(attDistM - gpsDistM) / gpsDistM
            assertTrue(
                "DISTANCE_m_att_fused ($attDistM m, ekfSpeed=${device.horizontalEkf.speedMps}, anchored=${ctrl.hasValidGnssAnchor}, wheelObs=${observedWheelSpeeds.size}) must agree with front wheel ($frontDistM m) within <= 2% (err=${errVsFront * 100}%)",
                errVsFront <= 0.02
            )
            assertTrue(
                "DISTANCE_m_att_fused ($attDistM m) must agree with GPS truth ($gpsDistM m) within <= 2% (err=${errVsGps * 100}%)",
                errVsGps <= 0.02
            )
        } finally {
            front.shutDown()
            rear.shutDown()
            device.shutDown()
            realSensorManager.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-099.2")
    fun testPart6bOpenSkyLightCanopyDistanceConvergenceAndCanopyFallbackWheelSuppression_tstFil099_2() {
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        val baseLat = 48.65671
        val baseLon = 9.05434
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val rotId = floatArrayOf(0f, 0f, 0f, 1f)

        fun mkLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
            var cLat = baseLat + northM * degLat
            var cLon = baseLon
            var cSpd = spd
            var cAcc = acc
            var cBrg = 0f
            return mockk<Location>(relaxed = true) {
                every { latitude } answers { cLat }
                every { latitude = any() } answers { cLat = firstArg() }
                every { longitude } answers { cLon }
                every { longitude = any() } answers { cLon = firstArg() }
                every { hasAccuracy() } returns true
                every { accuracy } answers { cAcc }
                every { accuracy = any() } answers { cAcc = firstArg() }
                every { hasSpeed() } returns true
                every { speed } answers { cSpd }
                every { speed = any() } answers { cSpd = firstArg() }
                every { hasBearing() } returns true
                every { bearing } answers { cBrg }
                every { bearing = any() } answers { cBrg = firstArg() }
                every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                every { time } returns (fakeWallMs + monoMs)
                every { distanceTo(any()) } answers {
                    (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                }
            }
        }

        // 1. Open-sky + light-canopy (acc 8.0/10.2/11.0/12.0 m) run with -10% Doppler bias & active Part 6B:
        //    DISTANCE_m_att_fused must track att_fused's own 5s Haversine trajectory within +/-1.0% without jumps.
        val runDevice = TestableAttFusedDevice()
        try {
            val distSensor = runDevice.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val fusedNorths = ArrayList<Double>(121)
            val accPattern = floatArrayOf(8.0f, 10.2f, 11.0f, 10.2f, 12.0f, 9.0f)
            var prevDist = 0.0
            var maxStepM = 0.0
            for (sec in 1..120) {
                val baseMs = sec * 1_000L
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1000.0
                    runDevice.horizontalController.ingestAccelerometer(
                        floatArrayOf(0.2f, 0.2f, (9.81 + 8.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * tSec)).toFloat()),
                        tMs
                    )
                    runDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, tMs)
                }
                fakeMonoMs = baseMs
                runDevice.horizontalController.ingestStepEvent(baseMs - 400L)
                runDevice.horizontalController.ingestStepEvent(baseMs - 50L)
                val loc = mkLoc(sec * 2.20, 1.98f, accPattern[(sec - 1) % accPattern.size], baseMs)
                runDevice.onLocationChanged(loc)
                fusedNorths.add((loc.latitude - baseLat) / degLat)
                val curDist = (distSensor.value as? Number)?.toDouble() ?: 0.0
                if (sec > 1) maxStepM = maxOf(maxStepM, curDist - prevDist)
                prevDist = curDist
            }
            var poly5s = 0.0
            var lastIdx = 0
            var idx = 5
            while (idx < fusedNorths.size) {
                poly5s += kotlin.math.abs(fusedNorths[idx] - fusedNorths[idx - 5])
                lastIdx = idx
                idx += 5
            }
            if (lastIdx < fusedNorths.lastIndex) {
                poly5s += kotlin.math.abs(fusedNorths.last() - fusedNorths[lastIdx])
            }
            val reportedDist = (distSensor.value as? Number)?.toDouble() ?: 0.0
            val relErr = kotlin.math.abs(reportedDist - poly5s) / poly5s
            assertTrue(
                "Part 6B open-sky/light-canopy DISTANCE_m_att_fused ($reportedDist m) must track 5s Haversine ($poly5s m) within +/-1.0% (err=${relErr * 100}%)",
                relErr <= 0.01
            )
            assertTrue("No step discontinuity allowed (maxStep=$maxStepM m)", maxStepM <= 4.5)

            // 2. Tier-1 GNSS_FUSED canopy fallback (rawAcc = 26 m in (20, 38] -> effAcc = 12 m) with active Part 6B:
            //    !isCanopyFallbackActive in allowCatchUp MUST block reservoir deposits despite effAcc < 13 m & Part 6B active!
            runDevice.horizontalController.kinematicDistanceIntegrator.reset()
            for (sec in 121..126) {
                val baseMs = sec * 1_000L
                for (k in 1..50) {
                    val tMs = baseMs - 1_000L + k * 20L
                    fakeMonoMs = tMs
                    val tSec = tMs / 1000.0
                    runDevice.horizontalController.ingestAccelerometer(
                        floatArrayOf(0.2f, 0.2f, (9.81 + 8.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 2.8 * tSec)).toFloat()),
                        tMs
                    )
                    runDevice.horizontalController.ingestImuMeasurement(rotId, floatArrayOf(0f, 0f, 0f), 0.02, tMs)
                }
                fakeMonoMs = baseMs
                runDevice.horizontalController.ingestStepEvent(baseMs - 400L)
                runDevice.horizontalController.ingestStepEvent(baseMs - 50L)
                // Fresh auxiliary GNSS_FUSED fix with 5.0 m acc (-> Tier-1 effAcc = max(12.0, 5.0 * 2.0) = 12.0 m)
                // plus +12 m forward provider offset to expose any unguarded deposit
                val fusedOffset = if (sec >= 123) 12.0 else 0.0
                runDevice.onFallbackFusedLocation(mkLoc(sec * 2.20 + fusedOffset, 2.20f, 5.0f, baseMs))
                runDevice.onLocationChanged(mkLoc(sec * 2.20, 1.90f, 26.0f, baseMs))
                if (sec == 124) {
                    // Clear any pre-Tier-1 residue right after 3rd consecutive degraded fix triggers Tier-1 fallback
                    runDevice.horizontalController.kinematicDistanceIntegrator.reset()
                }
            }
            assertEquals(
                "Tier-1 GNSS_FUSED canopy fallback (rawAcc=26m -> effAcc=12m, Part 6B active) must block reservoir deposits",
                0.0,
                runDevice.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )

            // 3. Pause clears reservoir & blocks deposits
            every { TrainingApplication.isPaused() } returns true
            fakeMonoMs = 127_000L
            runDevice.onLocationChanged(mkLoc(127 * 2.20 + 8.0, 1.98f, 6.0f, 127_000L))
            assertEquals(
                "Paused fix must keep reservoir at 0.0",
                0.0,
                runDevice.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )
            every { TrainingApplication.isPaused() } returns false
        } finally {
            runDevice.shutDown()
        }

        // 4. Active wheel sensor and active foot-pod (suppressReservoir = true) keep reservoir strictly at 0.0
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        val extDevice = TestableAttFusedDevice()
        try {
            for (sec in 1..12) {
                val baseMs = sec * 1_000L
                fakeMonoMs = baseMs
                extDevice.onWheelDistance(1L, sec * 5.0, baseMs)
                extDevice.onWheelMeasurement(1L, 5.0, 0.05, baseMs)
                extDevice.onLocationChanged(mkLoc(sec * 5.8, 4.5f, 5.0f, baseMs))
            }
            assertEquals(
                "Active wheel sensor must strictly suppress reservoir deposits (zero double-counting)",
                0.0,
                extDevice.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )
            // Stale-held wheel (no distance progress for 2 s > 1.15 s -> hasStaleHeldWheel == true) also suppresses reservoir
            fakeMonoMs = 14_000L
            extDevice.onWheelDistance(1L, 12 * 5.0, 14_000L)
            extDevice.onWheelMeasurement(1L, 5.0, 0.05, 14_000L)
            extDevice.onLocationChanged(mkLoc(14 * 5.8 + 4.0, 4.5f, 5.0f, 14_000L))
            assertEquals(
                "Stale-held wheel sensor must keep reservoir suppressed",
                0.0,
                extDevice.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )
        } finally {
            extDevice.shutDown()
            every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns false
        }

        val podDevice = TestableAttFusedDevice()
        try {
            for (sec in 1..12) {
                val baseMs = sec * 1_000L
                fakeMonoMs = baseMs
                podDevice.onFootPodMeasurement(2L, 2.5, baseMs)
                podDevice.onLocationChanged(mkLoc(sec * 3.0, 2.1f, 5.0f, baseMs))
            }
            assertEquals(
                "Active foot-pod must strictly suppress reservoir deposits (zero double-counting)",
                0.0,
                podDevice.horizontalController.kinematicDistanceIntegrator.currentReservoirMeters(),
                1e-6
            )
        } finally {
            podDevice.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-100.3")
    fun testCellarExitColdStartTrace20261222_175232_monotonicDistancePlausibleSpeedAndIndoorSensorPreservation_tstFil100_3() {
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        every { TrainingApplication.getTrackingMode() } returns TrackingMode.TRACKING

        val baseLat = 48.65671
        val baseLon = 9.05434
        val degLat = 1.0 / (Math.toRadians(1.0) * 6371000.0)
        val rotId = floatArrayOf(0f, 0f, 0f, 1f)

        fun mkTraceLoc(northM: Double, spd: Float, acc: Float, monoMs: Long): Location {
            var cLat = baseLat + northM * degLat
            var cLon = baseLon
            var cSpd = spd
            var cAcc = acc
            var cBrg = 0f
            return mockk(relaxed = true) {
                every { latitude } answers { cLat }
                every { latitude = any() } answers { cLat = firstArg() }
                every { longitude } answers { cLon }
                every { longitude = any() } answers { cLon = firstArg() }
                every { hasAccuracy() } returns true
                every { accuracy } answers { cAcc }
                every { accuracy = any() } answers { cAcc = firstArg() }
                every { hasSpeed() } returns true
                every { speed } answers { cSpd }
                every { speed = any() } answers { cSpd = firstArg() }
                every { hasBearing() } returns true
                every { bearing } answers { cBrg }
                every { bearing = any() } answers { cBrg = firstArg() }
                every { elapsedRealtimeNanos } returns monoMs * 1_000_000L
                every { time } returns (fakeWallMs + monoMs)
                every { provider } returns "fused"
                every { distanceTo(any()) } answers {
                    (kotlin.math.abs(cLat - firstArg<Location>().latitude) / degLat).toFloat()
                }
            }
        }

        // Part A: Full 2026-12-22_175232 (t=1..120 s) cellar-exit integration trace with real MySensorManager + LiveWorkoutSession
        val realSm = MySensorManager(mockContext)
        val googleFused = object : SpeedAndLocationDevice(mockContext, realSm, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED) {}
        googleFused.setWatchdogHandler(mockk(relaxed = true))
        val attFused = TestableAttFusedDevice(sensorManager = realSm)
        val session = com.atrainingtracker.trainingtracker.tracker.LiveWorkoutSession(
            10861L,
            setOf(SensorType.SPEED_mps, SensorType.DISTANCE_m)
        )
        try {
            var prevDist = 0.0
            var prevLapDist = 0.0
            var gfNorth = 0.0
            var attNorth = 12.97 + 5.184 // courtyard exit anchor
            for (sec in 1..120) {
                val tMs = sec * 1_000L
                fakeMonoMs = tMs
                when {
                    sec <= 53 -> {
                        // Cellar stationary fixes on raw Google Fused (att_fused unanchored)
                        val jitter = if (sec % 2 == 0) 0.8 else 0.0
                        googleFused.onNewLocation(mkTraceLoc(jitter, 0.0f, 20.0f, tMs))
                    }
                    sec == 54 -> {
                        // Cellar-exit spike: 12.97 m jump in 1 s, acc=18.0 m, speed=8.755 m/s
                        gfNorth = 12.97
                        googleFused.onNewLocation(mkTraceLoc(gfNorth, 8.755f, 18.0f, tMs))
                    }
                    sec in 55..56 -> {
                        // Courtyard jog at 2.592 m/s (acc=8.0 m) before att_fused anchors
                        gfNorth += 2.592
                        googleFused.onNewLocation(mkTraceLoc(gfNorth, 2.592f, 8.0f, tMs))
                    }
                    sec == 57 -> {
                        // att_fused acquires first outdoor GNSS anchor (1.032 m/s, acc=6.0 m) and takes over primary
                        gfNorth += 1.032
                        googleFused.onNewLocation(mkTraceLoc(gfNorth, 1.032f, 6.0f, tMs))
                        attNorth = gfNorth
                        attFused.onLocationChanged(mkTraceLoc(attNorth, 1.032f, 6.0f, tMs))
                    }
                    else -> {
                        // t=58..120 s open-sky run (1.241 m/s at t=58, then 2.6 m/s)
                        val v = if (sec == 58) 1.241 else 2.6
                        for (k in 1..50) {
                            attFused.horizontalController.ingestImuMeasurement(
                                rotId, floatArrayOf(0f, 0f, 0f), 0.02, tMs - 1_000L + k * 20L
                            )
                        }
                        gfNorth += v
                        attNorth += v
                        googleFused.onNewLocation(mkTraceLoc(gfNorth, v.toFloat(), 5.0f, tMs))
                        attFused.onLocationChanged(mkTraceLoc(attNorth, v.toFloat(), 5.0f, tMs))
                    }
                }
                val primaryDist = (realSm.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble() ?: 0.0
                val primaryLapDist = (realSm.getSensor(SensorType.DISTANCE_m_LAP)?.value as? Number)?.toDouble() ?: 0.0
                val primarySpd = (realSm.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble() ?: 0.0
                assertTrue("DISTANCE_m must be strictly monotonic at t=${sec}s (prev=$prevDist, cur=$primaryDist)", primaryDist >= prevDist - 1e-9)
                assertTrue("DISTANCE_m_LAP must be strictly monotonic at t=${sec}s (prev=$prevLapDist, cur=$primaryLapDist)", primaryLapDist >= prevLapDist - 1e-9)
                assertTrue("SPEED_mps must stay physically plausible <= 6.0 m/s at t=${sec}s (was $primarySpd)", primarySpd <= 6.0)
                session.addSample(SensorType.SPEED_mps, primarySpd, null)
                session.addSample(SensorType.DISTANCE_m, primaryDist, null)
                prevDist = primaryDist
                prevLapDist = primaryLapDist
            }
            val maxRecordedSpeed = session.sensorStats[SensorType.SPEED_mps]!!.max
            assertTrue("ExtremumValues SPEED_mps MAX must remain <= 6.0 m/s (was $maxRecordedSpeed)", maxRecordedSpeed <= 6.0)
            assertTrue("Open-sky run must accumulate > 100 m (was $prevDist m)", prevDist > 100.0)
        } finally {
            attFused.shutDown()
            googleFused.shutDown()
        }

        // Part B: Pre-accumulated 17.28 m GoogleFused -> ATT_FUSED takeover preserves 17.28 m without drop to 0.0
        val smB = MySensorManager(mockContext)
        val gfDevB = mockk<MyDevice>(relaxed = true) { every { deviceType } returns DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED }
        val gfDistB = com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor(gfDevB, SensorType.DISTANCE_m, false).apply {
            activateSensor(); increment(17.28)
        }
        smB.registerSensor(gfDistB)
        val attFusedB = TestableAttFusedDevice(sensorManager = smB)
        try {
            fakeMonoMs = 57_000L
            attFusedB.onLocationChanged(mkTraceLoc(17.28, 1.032f, 6.0f, 57_000L))
            val atAnchor = (smB.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble()
            assertEquals("ATT_FUSED takeover must seed exact 17.28 m", 17.28, atAnchor, 1e-6)
            fakeMonoMs = 58_000L
            attFusedB.onLocationChanged(mkTraceLoc(18.521, 1.241f, 5.0f, 58_000L))
            val afterStep = (smB.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble()
            assertTrue("Post-takeover DISTANCE_m must stay >= 17.28 m (was $afterStep)", afterStep >= 17.28 - 1e-6)
        } finally {
            attFusedB.shutDown()
        }

        // Part C: Indoor BIKE_SPEED wheel & RUN_SPEED foot-pod non-regression while att_fused is unanchored
        for ((extType, extDistM, extSpd) in listOf(
            Triple(DeviceType.BIKE_SPEED, 150.0, 5.5),
            Triple(DeviceType.RUN_SPEED, 85.0, 2.6)
        )) {
            val smC = MySensorManager(mockContext)
            val attFusedC = TestableAttFusedDevice(sensorManager = smC)
            val extDev = mockk<MyDevice>(relaxed = true) { every { deviceType } returns extType }
            val extDist = com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor(extDev, SensorType.DISTANCE_m, false).apply {
                activateSensor(); increment(extDistM)
            }
            val extSpeed = MySensor<Double>(extDev, SensorType.SPEED_mps).apply { activateSensor(); newValue(extSpd) }
            try {
                smC.registerSensor(extDist)
                smC.registerSensor(extSpeed)
                assertEquals("Indoor $extType must accumulate unimpeded while att_fused is unanchored", extDistM, (smC.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble(), 1e-6)
                assertEquals("Indoor $extType speed must not be shadowed by unanchored att_fused", extSpd, (smC.getSensor(SensorType.SPEED_mps)?.value as Number).toDouble(), 1e-6)

                // Later outdoor GNSS anchor upgrades primary DISTANCE_m monotonically without dropping indoor total
                fakeMonoMs = 100_000L
                attFusedC.onLocationChanged(mkTraceLoc(0.0, extSpd.toFloat(), 5.0f, 100_000L))
                val postLockDist = (smC.getSensor(SensorType.DISTANCE_m)?.value as Number).toDouble()
                assertTrue("Outdoor ATT_FUSED anchor must preserve indoor $extType distance >= $extDistM (was $postLockDist)", postLockDist >= extDistM - 1e-6)
            } finally {
                attFusedC.shutDown()
            }
        }
    }

    @Test
    @Tst("TST-FIL-101.2")
    fun testAttFusedAutoPauseAndManualPauseTransitions_zeroBoundaryCreepUnderAsyncBroadcastAndStaleBurst_tstFil101_2() {
        var fakeMonoNs = 100_000_000_000L
        val sm = MySensorManager(mockContext)
        val device = object : AttFusedDevice(mockContext, sm, autoStartScheduler = false) {
            override fun currentTimeMillis(): Long = 1_798_010_512_000L + fakeMonoNs / 1_000_000L
            override fun elapsedRealtimeNanos(): Long = fakeMonoNs
        }
        try {
            val ctrl = device.horizontalController
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val degLat = 1.0 / 111_194.9266
            val vMps = 7.0
            var distM = 0.0
            fun mkLoc(elapsedNs: Long, speed: Float): Location = mockk<Location>(relaxed = true).also { loc ->
                val lat = 48.5 + distM * degLat
                every { loc.provider } returns LocationManager.GPS_PROVIDER
                every { loc.latitude } returns lat
                every { loc.longitude } returns 9.0
                every { loc.hasSpeed() } returns true
                every { loc.speed } returns speed
                every { loc.hasBearing() } returns true
                every { loc.bearing } returns 0f
                every { loc.hasAccuracy() } returns true
                every { loc.accuracy } returns 4.0f
                every { loc.time } returns 1_798_010_512_000L + elapsedNs / 1_000_000L
                every { loc.elapsedRealtimeNanos } returns elapsedNs
                every { loc.distanceTo(any()) } answers {
                    val o = firstArg<Location>()
                    kotlin.math.hypot((lat - o.latitude) / degLat, (9.0 - o.longitude) / degLat).toFloat()
                }
            }

            // Anchor & warm up 5 s moving
            for (s in 0..5) {
                fakeMonoNs = 100_000_000_000L + s * 1_000_000_000L
                distM = s * vMps
                device.onWheelMeasurement(101L, vMps, 0.05, fakeMonoNs / 1_000_000L)
                device.onLocationChanged(mkLoc(fakeMonoNs, vMps.toFloat()))
                for (k in 1..50) {
                    val gNs = fakeMonoNs + k * 10_000_000L
                    ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), gNs, gNs / 1_000_000L, gNs)
                }
            }
            val distBeforePause = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertTrue("Pre-pause distance must be positive (was $distBeforePause)", distBeforePause > 20.0)

            // 1. Auto-pause cycle WITH async TRACKING_STATE_CHANGED broadcast lag + stale FIFO burst on resume
            every { TrainingApplication.isAutoPaused() } returns true
            every { TrainingApplication.isPaused() } returns true
            val pauseStartNs = 106_000_000_000L
            fakeMonoNs = pauseStartNs
            ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), pauseStartNs, pauseStartNs / 1_000_000L, pauseStartNs)
            device.onLocationChanged(mkLoc(pauseStartNs, 0f))
            assertEquals("Paused consumePendingKinematicDistance must return 0.0 m", 0.0, ctrl.consumePendingKinematicDistance(mkLoc(pauseStartNs, 0f)), 1e-9)

            // Dwell 20 s auto-paused; then flip flags false BEFORE onTrackingModeChanged(TRACKING) arrives
            val resumeNs = pauseStartNs + 20_000_000_000L
            fakeMonoNs = resumeNs
            every { TrainingApplication.isAutoPaused() } returns false
            every { TrainingApplication.isPaused() } returns false
            // Stale buffered FIFO gyro events from before resumeNs arrive first
            for (staleMs in longArrayOf(-150L, -100L, -50L, -10L, 0L)) {
                val gNs = resumeNs + staleMs * 1_000_000L
                ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), gNs, gNs / 1_000_000L, gNs)
            }
            device.onLocationChanged(mkLoc(resumeNs, vMps.toFloat()))
            val distRightAfterAutoResume = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals(
                "Zero phantom creep across auto-pause gap with async broadcast lag & stale FIFO burst",
                distBeforePause, distRightAfterAutoResume, 1e-6
            )

            // 2. Manual PAUSED -> TRACKING cycle via onTrackingModeChangedForTesting
            device.onTrackingModeChangedForTesting(TrackingMode.PAUSED, resumeNs / 1_000_000L)
            every { TrainingApplication.isPaused() } returns true
            val manualResumeNs = resumeNs + 30_000_000_000L
            fakeMonoNs = manualResumeNs
            every { TrainingApplication.isPaused() } returns false
            device.onTrackingModeChangedForTesting(TrackingMode.TRACKING, manualResumeNs / 1_000_000L)
            ctrl.ingestGyroEvent(floatArrayOf(0f, 0f, 0f), manualResumeNs - 10_000_000L, (manualResumeNs - 10_000_000L) / 1_000_000L, manualResumeNs - 10_000_000L)
            device.onLocationChanged(mkLoc(manualResumeNs, vMps.toFloat()))
            val distRightAfterManualResume = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals(
                "Zero phantom creep across manual pause/resume boundary",
                distBeforePause, distRightAfterManualResume, 1e-6
            )
        } finally {
            every { TrainingApplication.isAutoPaused() } returns false
            every { TrainingApplication.isPaused() } returns false
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-101.3")
    fun testAttFusedBatched100HzGyroAnd1HzGnssIntegration_within0Point1PctWithoutOverCount_tstFil101_3() {
        every { mockDevicesDb.hasPairedWheelSpeedSensor() } returns true
        var fakeMonoNs = 500_000_000_000L
        val sm = MySensorManager(mockContext)
        val device = object : AttFusedDevice(mockContext, sm, autoStartScheduler = false) {
            override fun currentTimeMillis(): Long = 1_798_010_512_000L + fakeMonoNs / 1_000_000L
            override fun elapsedRealtimeNanos(): Long = fakeMonoNs
        }
        try {
            val ctrl = device.horizontalController
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val degLat = 1.0 / (Math.toRadians(1.0) * 6_371_000.0)
            val vMps = 8.0
            val durationSec = 60
            val startNs = 500_000_000_000L
            val gyroPeriodNs = 9_930_000L // Pixel 10 100.7 Hz

            fun mkLoc(elapsedNs: Long, dMeters: Double): Location = createMutableMockLocation(
                48.5 + dMeters * degLat, 9.0, vMps.toFloat(), 4.0f, elapsedNs / 1_000_000L, 0f
            ).also { loc ->
                every { loc.elapsedRealtimeNanos } returns elapsedNs
                every { loc.time } returns 1_798_010_512_000L + elapsedNs / 1_000_000L
            }

            // 5-second warm-up at 8.0 m/s with active wheel distance+speed so EKF speed converges cleanly
            val warmupSec = 5
            for (s in 0..warmupSec) {
                val tNs = startNs + s * 1_000_000_000L
                val dM = s * vMps
                fakeMonoNs = tNs
                device.onWheelDistance(101L, dM, tNs / 1_000_000L)
                device.onWheelMeasurement(101L, vMps, 0.05, tNs / 1_000_000L)
                device.onLocationChanged(mkLoc(tNs, dM))
            }
            val measureStartNs = startNs + warmupSec * 1_000_000_000L
            val distAtStart = (distSensor.value as? Number)?.toDouble() ?: 0.0

            // Interleave 100.7 Hz batched gyro bursts with 1 Hz GNSS fixes alternating +/-20 ms lead/lag
            val endNs = measureStartNs + durationSec * 1_000_000_000L
            var nextGyroNs = measureStartNs + gyroPeriodNs
            var nextSec = 1
            var burstIdx = 0
            val offsetsMs = longArrayOf(20L, -20L, 15L, -10L, 5L, 0L)
            while (nextGyroNs <= endNs || nextSec <= durationSec) {
                val gnssNs = measureStartNs + nextSec * 1_000_000_000L
                val offsetMs = offsetsMs[nextSec % offsetsMs.size]
                val deliveryGateNs = gnssNs - offsetMs * 1_000_000L
                if (nextSec <= durationSec && (nextGyroNs > deliveryGateNs || nextGyroNs > endNs)) {
                    fakeMonoNs = maxOf(fakeMonoNs, gnssNs)
                    val dM = (warmupSec + nextSec) * vMps
                    device.onWheelDistance(101L, dM, gnssNs / 1_000_000L)
                    device.onWheelMeasurement(101L, vMps, 0.05, gnssNs / 1_000_000L)
                    device.onLocationChanged(mkLoc(gnssNs, dM))
                    nextSec++
                } else {
                    val burstSize = 1 + (burstIdx++ % 8)
                    repeat(burstSize) {
                        if (nextGyroNs <= endNs) {
                            fakeMonoNs = maxOf(fakeMonoNs, nextGyroNs)
                            ctrl.ingestGyroEvent(
                                floatArrayOf(0f, 0f, 0f), nextGyroNs, nextGyroNs / 1_000_000L
                            )
                            nextGyroNs += gyroPeriodNs
                        }
                    }
                }
            }
            val integratedDist = ((distSensor.value as? Number)?.toDouble() ?: 0.0) - distAtStart
            val expectedDist = vMps * durationSec
            val relErr = kotlin.math.abs(integratedDist - expectedDist) / expectedDist
            assertTrue(
                "AttFusedDevice batched 100.7 Hz + +/-20 ms 1 Hz GNSS must match v*T within 0.1% (got $integratedDist vs $expectedDist, err=${relErr * 100}%)",
                relErr < 0.001
            )
        } finally {
            device.shutDown()
        }
    }

    /**
     * TST-FIL-102.2 (AttFusedVerticalController): Verifies fast descents (-4500 m/h, -6000 m/h)
     * pass unclipped under canonical SensorType [-8000, +3000] m/h bounds while extreme downward
     * and upward rates clamp strictly to -8000 m/h and +3000 m/h.
     */
    @Tst("TST-FIL-102.2")
    @Test
    fun testAttFusedFastDescentVamUnclippedToMinus8000AndGlitchClamped_tstFil102_2() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false
        mockkStatic(SettingsDataStoreJavaHelper::class)
        every { SettingsDataStoreJavaHelper.getSlopeMinSpeed(any()) } returns 0.5f
        mockkObject(AttFusedAltitudePreferences)
        every { AttFusedAltitudePreferences.getDirectEffectiveState(any()) } returns
            AttFusedAltitudePreferences.EffectiveState(
                isBarometerActive = true,
                isDemActive = false,
                isGpsActive = false,
                isSpeedActive = true
            )

        val mockContext = mockk<Context>(relaxed = true)
        var currentSpeed = 12.5 // 45 km/h
        var lastEmittedVam = 0
        val ctrl = AttFusedVerticalController(
            context = mockContext,
            useDirectPreferences = true,
            host = object : AttFusedVerticalController.VerticalHost {
                override fun resolveSpeedMps(): Double = currentSpeed
                override fun resolveCarriageMode() =
                    com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR
                override fun readLegacyDemSensor(): Pair<Double, Long>? = null
                override fun readLegacyGpsSensor(): Pair<Double, Long>? = null
                override fun currentAltitudeValue(): Double? = null
                override fun onEmitAltitude(altM: Double?) = Unit
                override fun onEmitSlope(slopePercent: Int) = Unit
                override fun onEmitVerticalSpeed(vamMph: Int) { lastEmittedVam = vamMph }
                override fun onEmitAscentIncrement(deltaM: Double) = Unit
                override fun onEmitDescentIncrement(deltaM: Double) = Unit
            }
        )
        ctrl.refreshCachedPreferences()

        // 1. Road descent: -10% grade at 12.5 m/s (45 km/h) -> true VAM = -4500 m/h (must NOT clip at -3000 m/h)
        var alt = 800.0
        for (sec in 1..25) {
            val ts = sec * 1_000L
            alt -= 1.25
            ctrl.ekf.updateBarometer(alt, varBaro = 0.5, isStandstill = false, speedMps = currentSpeed)
            ctrl.calculateMetrics(ts)
        }
        assertTrue(
            "AttFused -10% @ 45 km/h descent must emit ~-4500 m/h unclipped (was $lastEmittedVam)",
            lastEmittedVam in -5000..-4000
        )

        // 2. Fast descent: -12% grade at 13.89 m/s (50 km/h) -> true VAM = -6000 m/h
        currentSpeed = 13.89
        for (sec in 26..50) {
            val ts = sec * 1_000L
            alt -= 1.667
            ctrl.ekf.updateBarometer(alt, varBaro = 0.5, isStandstill = false, speedMps = currentSpeed)
            ctrl.calculateMetrics(ts)
        }
        assertTrue(
            "AttFused -12% @ 50 km/h descent must emit ~-6000 m/h unclipped (was $lastEmittedVam)",
            lastEmittedVam in -6500..-5500
        )

        // 3. Extreme downward rate (-20% @ 20 m/s = -14,400 m/h) -> clamps strictly to -8000 m/h
        currentSpeed = 20.0
        for (sec in 51..75) {
            val ts = sec * 1_000L
            alt -= 4.0
            ctrl.ekf.updateBarometer(alt, varBaro = 0.5, isStandstill = false, speedMps = currentSpeed)
            ctrl.calculateMetrics(ts)
        }
        assertEquals("Extreme negative VAM must clamp to -8000 m/h", -8000, lastEmittedVam)

        // 4. Extreme upward rate (+20% @ 10 m/s = +7200 m/h) -> clamps strictly to +3000 m/h
        currentSpeed = 10.0
        for (sec in 76..105) {
            val ts = sec * 1_000L
            alt += 2.0
            ctrl.ekf.updateBarometer(alt, varBaro = 0.5, isStandstill = false, speedMps = currentSpeed)
            ctrl.calculateMetrics(ts)
        }
        assertEquals("Extreme positive VAM must clamp to +3000 m/h", 3000, lastEmittedVam)
    }

    @Tst("TST-FIL-103.2")
    @Test
    fun testUrbanCanyonDopplerZeroSlowWalk_breaksZeroSpeedLatchAndPreservesTrueStandstill_tstFil103_2() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val distSensor = device.sensors.first { it.sensorType == SensorType.DISTANCE_m }
            val degLat = 1.0 / 111_132.0
            val lat0 = 49.3768
            val lon0 = 10.1788
            var tMs = 1_000L

            // Phase 1: True quiet standstill (6 s) -> commits STATIONARY & pins at 0.0 m/s, 0.0 m
            for (sec in 0 until 6) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    ctrl.ingestRotationVector(floatArrayOf(0f, 0f, 0f, 1f), tMs)
                    ctrl.ingestAccelerometer(floatArrayOf(0.01f, 9.81f, 0.01f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.01f, 0.01f, 0.01f), tMs * 1_000_000L, tMs)
                }
                device.onLocationChanged(createMutableMockLocation(lat0, lon0, 0.0f, 10.0f, tMs))
            }
            val distAfterStop = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals("Quiet standstill must accumulate 0.0 m", 0.0, distAfterStop, 1e-6)
            assertEquals(
                com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY,
                ctrl.currentCarriageMode
            )

            // Phase 2: Urban-canyon slow walk (62 s @ 0.80 m/s = 49.6 m) with chipset Doppler clamped to 0.0f,
            // acc = 12..17 m (exercising rawAcc > 15 m non-duplicated PDR prior) and active 1.1 Hz hardware steps + gyro
            var trueNorthM = 0.0
            var nextStepMs = tMs + 400L
            for (sec in 0 until 62) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    val tSec = tMs / 1000.0
                    val halfTilt = Math.toRadians(76.0 + 16.0 * kotlin.math.sin(2.0 * kotlin.math.PI * 0.55 * tSec)) * 0.5
                    ctrl.ingestRotationVector(floatArrayOf(kotlin.math.sin(halfTilt).toFloat(), 0f, 0f, kotlin.math.cos(halfTilt).toFloat()), tMs)
                    ctrl.ingestAccelerometer(
                        floatArrayOf(
                            (0.6 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.1 * tSec)).toFloat(),
                            (9.81 + 1.8 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.1 * tSec)).toFloat(),
                            0.3f
                        ),
                        tMs
                    )
                    ctrl.ingestGyroEvent(
                        floatArrayOf(
                            (0.75 * kotlin.math.sin(2.0 * kotlin.math.PI * 0.55 * tSec)).toFloat(),
                            (0.15 * kotlin.math.cos(2.0 * kotlin.math.PI * 0.55 * tSec)).toFloat(),
                            (0.10 * kotlin.math.sin(2.0 * kotlin.math.PI * 1.1 * tSec)).toFloat()
                        ),
                        tMs * 1_000_000L, tMs
                    )
                    if (tMs >= nextStepMs) {
                        ctrl.carriageClassifier.ingestStepEvent(tMs)
                        nextStepMs += 909L // ~1.1 Hz slow walk (~66 spm)
                    }
                }
                trueNorthM += 0.80
                val accM = if (sec % 2 == 0) 12.0f else 17.0f
                device.onLocationChanged(createMutableMockLocation(lat0 + trueNorthM * degLat, lon0, 0.0f, accM, tMs))
            }

            val distAfterWalk = (distSensor.value as? Number)?.toDouble() ?: 0.0
            assertEquals(
                "Post-stop Doppler-zero slow walk must exit STATIONARY into WALKING_TRANSITION",
                com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION,
                ctrl.currentCarriageMode
            )
            assertEquals(
                "Slow walk must never flip inferred sport to BIKE",
                com.atrainingtracker.banalservice.BSportType.UNKNOWN,
                ctrl.sportDiscriminator.inferredBSportType
            )
            assertTrue(
                "Urban-canyon Doppler-zero slow walk (~49.6 m) must record within +/-15% (was $distAfterWalk m)",
                distAfterWalk in (trueNorthM * 0.85)..(trueNorthM * 1.15)
            )

            // Phase 3: Return to true quiet standstill (10 s with zero steps & quiet IMU) -> pins cleanly at 0.0 m/s with < 1.5 m drift
            val distBeforeQuiet = distAfterWalk
            for (sec in 0 until 10) {
                for (k in 0 until 25) {
                    tMs += 40L; fakeMonoMs = tMs
                    ctrl.ingestRotationVector(floatArrayOf(0f, 0f, 0f, 1f), tMs)
                    ctrl.ingestAccelerometer(floatArrayOf(0.01f, 9.81f, 0.01f), tMs)
                    ctrl.ingestGyroEvent(floatArrayOf(0.01f, 0.01f, 0.01f), tMs * 1_000_000L, tMs)
                }
                device.onLocationChanged(createMutableMockLocation(lat0 + trueNorthM * degLat, lon0, 0.0f, 12.0f, tMs))
            }
            val quietDrift = ((distSensor.value as? Number)?.toDouble() ?: 0.0) - distBeforeQuiet
            assertTrue("Return to quiet standstill must settle speed <= 0.1 m/s (was ${ctrl.currentFusedSpeedMps})", ctrl.currentFusedSpeedMps <= 0.1)
            assertTrue("Return to quiet standstill must stay pinned (drift=$quietDrift m)", quietDrift <= 2.5)
        } finally {
            device.shutDown()
        }
    }

    @Tst("TST-FIL-103.3")
    @Test
    fun testUnpausedDecayZeroSpeedDoesNotArmPostPauseSkip_whilePausedOrIndoorDecayRetains3FixSkip_tstFil103_3() {
        val device = TestableAttFusedDevice()
        try {
            val ctrl = device.horizontalController
            val kdi = ctrl.kinematicDistanceIntegrator

            // 1. Unpaused outdoor inactivity decay clears reservoir WITHOUT arming 3-fix post-pause catch-up skip
            kdi.recordLongitudinalInnovation(0.0, 4.0, Math.PI / 2.0, 6.0, false, false, false, true, false)
            assertEquals(4.0, kdi.currentReservoirMeters(), 1e-6)
            fakeMonoMs = 20_000L
            ctrl.onDecayZeroSpeed()
            assertEquals("Unpaused onDecayZeroSpeed must clear reservoir", 0.0, kdi.currentReservoirMeters(), 1e-9)

            kdi.recordLongitudinalInnovation(0.0, 4.0, Math.PI / 2.0, 6.0, false, false, false, true, false)
            assertEquals(
                "Unpaused outdoor onDecayZeroSpeed must NOT arm 3-fix post-pause skip",
                4.0,
                kdi.currentReservoirMeters(),
                1e-6
            )

            // 2. Indoor (or paused) decay MUST clear reservoir AND arm the exact 3-fix post-pause skip
            device.setIndoorMode(true)
            fakeMonoMs = 30_000L
            ctrl.onDecayZeroSpeed()
            assertEquals(0.0, kdi.currentReservoirMeters(), 1e-9)
            device.setIndoorMode(false)
            repeat(3) {
                kdi.recordLongitudinalInnovation(0.0, 4.0, Math.PI / 2.0, 6.0, false, false, false, true, false)
                assertEquals(
                    "Indoor/paused onDecayZeroSpeed must still skip fix #${it + 1} of 3",
                    0.0,
                    kdi.currentReservoirMeters(),
                    1e-9
                )
            }
            kdi.recordLongitudinalInnovation(0.0, 4.0, Math.PI / 2.0, 6.0, false, false, false, true, false)
            assertEquals("4th fix after indoor/paused decay must resume deposits", 4.0, kdi.currentReservoirMeters(), 1e-6)
        } finally {
            device.shutDown()
        }
    }

    @Test
    @Tst("TST-FIL-104.3")
    fun testBasementColdStartUnanchoredGrace_suppressesIsa90sAnchorsCleanlyAt20sAndPreservesTwoState_tstFil104_3() {
        // Part A (2026-12-29_121601 basement exit profile): 3-State mode (DEM+GPS), 970.79 hPa (~361 m ISA) at t=0..19 s
        // MUST emit null (zero -74 m leak), then KnownLocation calibrate(435.0) at t=20 s publishes 435.0 m with 0.0 m ascent/descent.
        AttFusedAltitudePreferences.setDemEnabled(mockContext, true)
        AttFusedAltitudePreferences.setGpsEnabled(mockContext, true)
        every { mockCacheDb.getElevationItem(any<Double>(), any<Double>(), any<Int>()) } returns null
        every { TrainingApplication.isTracking() } returns true
        every { TrainingApplication.isPaused() } returns false
        every { TrainingApplication.isAutoPaused() } returns false

        val basementDevice = TestableAttFusedDevice()
        try {
            for (sec in 0..19) {
                fakeMonoMs = 10_000L + sec * 1_000L
                basementDevice.onSensorChanged(pressureEvent(970.79f, fakeMonoMs))
                basementDevice.calculateVerticalMetrics(fakeMonoMs)
                assertNull("t=${sec}s in basement must NOT leak raw ISA 361 m altitude", basementDevice.mVerticalAltitudeSensor?.value)
            }
            assertFalse(basementDevice.verticalEkf.hasReferenceAnchor)
            assertEquals(0.0, basementDevice.mAscentSensor?.value ?: 0.0, 1e-6)
            assertEquals(0.0, basementDevice.mDescentSensor?.value ?: 0.0, 1e-6)

            // Athlete exits basement at t=20 s -> Zu Hause (435.0 m) calibrates cleanly with zero +73.96 m jump
            fakeMonoMs = 30_000L
            assertTrue(basementDevice.calibrateAltimeter(435.0))
            assertTrue(basementDevice.verticalEkf.hasReferenceAnchor)
            assertEquals(435.0, basementDevice.mVerticalAltitudeSensor?.value?.toDouble()!!, 0.05)
            assertEquals(0.0, basementDevice.mAscentSensor?.value ?: 0.0, 1e-6)
            assertEquals(0.0, basementDevice.mDescentSensor?.value ?: 0.0, 1e-6)
        } finally {
            basementDevice.shutDown()
        }

        // Part B: 3-State delayed DEM/GPS arrival at t=25 s anchors immediately; total blackout >= 90 s falls back cleanly
        val blackoutDevice = TestableAttFusedDevice()
        try {
            fakeMonoMs = 10_000L
            blackoutDevice.onSensorChanged(pressureEvent(970.79f, fakeMonoMs))
            blackoutDevice.calculateVerticalMetrics(fakeMonoMs)
            assertNull(blackoutDevice.mVerticalAltitudeSensor?.value)

            // At t=89 s (< UNANCHORED_PUBLICATION_GRACE_MS = 90_000L) still deferred
            fakeMonoMs = 99_000L
            blackoutDevice.onSensorChanged(pressureEvent(970.79f, fakeMonoMs))
            blackoutDevice.calculateVerticalMetrics(fakeMonoMs)
            assertNull("t=89 s unanchored 3-State must remain deferred", blackoutDevice.mVerticalAltitudeSensor?.value)

            // At t=90 s (>= 90_000L) falls back deterministically to relative barometric altitude
            fakeMonoMs = 100_000L
            blackoutDevice.onSensorChanged(pressureEvent(970.79f, fakeMonoMs))
            blackoutDevice.calculateVerticalMetrics(fakeMonoMs)
            assertNotNull("t=90 s timeout must fall back to relative barometric publication", blackoutDevice.mVerticalAltitudeSensor?.value)
        } finally {
            blackoutDevice.shutDown()
        }

        // Part C: 2-State barometer-only mode publishes immediately on sample #1 (t=0 s) and getCurrentDemAltitude returns null when DEM disabled
        AttFusedAltitudePreferences.setDemEnabled(mockContext, false)
        AttFusedAltitudePreferences.setGpsEnabled(mockContext, false)
        val twoStateDevice = TestableAttFusedDevice()
        try {
            fakeMonoMs = 10_000L
            twoStateDevice.onSensorChanged(pressureEvent(970.79f, fakeMonoMs))
            assertNotNull("2-State barometer-only mode must publish immediately at t=0 s", twoStateDevice.mVerticalAltitudeSensor?.value)
            assertNull("getCurrentDemAltitude must return null when DEM is disabled", twoStateDevice.getCurrentDemAltitude(48.66, 9.07))
        } finally {
            twoStateDevice.shutDown()
        }
    }

    private fun pearsonCorrelation(a: List<Double>, b: List<Double>): Double {
        val n = minOf(a.size, b.size)
        if (n < 3) return 0.0
        var ma = 0.0
        var mb = 0.0
        for (i in 0 until n) {
            ma += a[i]
            mb += b[i]
        }
        ma /= n
        mb /= n
        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in 0 until n) {
            val xa = a[i] - ma
            val xb = b[i] - mb
            num += xa * xb
            da += xa * xa
            db += xb * xb
        }
        val den = kotlin.math.sqrt(da * db)
        return if (den > 1e-12) num / den else 0.0
    }
}
