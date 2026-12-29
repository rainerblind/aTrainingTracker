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

package com.atrainingtracker.banalservice.sensor

import android.content.Context
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [MySensorManager] speed, distance, altitude, and location priority
 * hierarchies, [ProxySensor] retention for [DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED],
 * and dynamic source switching (`REQ-TRK-024` / `TST-TRK-016` / `ATT-3961`).
 */
class MySensorManagerPriorityTest {

    private lateinit var context: Context
    private lateinit var sensorManager: MySensorManager

    @Before
    fun setUp() {
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockk(relaxed = true)

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        context = mockk(relaxed = true)
        sensorManager = MySensorManager(context)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun mockDevice(type: DeviceType): MyDevice {
        return mockk(relaxed = true) {
            every { deviceType } returns type
        }
    }

    /**
     * `TST-TRK-016.1`: Verifies that `SPEED_PRIORITY` prioritizes `SPEED_AND_LOCATION_GOOGLE_FUSED`
     * immediately before `SPEED_AND_LOCATION_GPS`, matching the relative location hierarchy of
     * `ALTITUDE_PRIORITY` and `LOCATION_PRIORITY` (REQ-TRK-024.1, REQ-SEN-027.4, ATT-5491, ATT-5492).
     */
    @Test
    fun speedPriority_prioritizesGoogleFusedOverGps() {
        val expectedSpeedPriority = arrayOf(
            DeviceType.ATT_FUSED,
            DeviceType.RUN_SPEED,
            DeviceType.BIKE_SPEED,
            DeviceType.BIKE_SPEED_AND_CADENCE,
            DeviceType.BIKE_POWER,
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
        )
        assertArrayEquals(expectedSpeedPriority, MySensorManager.SPEED_PRIORITY)

        val expectedAltitudePriority = arrayOf(
            DeviceType.ATT_FUSED,
            DeviceType.ALTITUDE_FROM_POSITION,
            DeviceType.ALTITUDE_FROM_PRESSURE,
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
        )
        assertArrayEquals(expectedAltitudePriority, MySensorManager.ALTITUDE_PRIORITY)

        // Verify relative location priority consistency across SPEED, ALTITUDE, and LOCATION
        val locationProviders = listOf(
            DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
            DeviceType.SPEED_AND_LOCATION_GPS
        )
        assertEquals(
            locationProviders,
            MySensorManager.SPEED_PRIORITY.filter { it in locationProviders }
        )
        assertEquals(
            locationProviders,
            MySensorManager.ALTITUDE_PRIORITY.filter { it in locationProviders }
        )
        assertEquals(
            listOf(
                DeviceType.ATT_FUSED,
                DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED,
                DeviceType.SPEED_AND_LOCATION_GPS
            ),
            MySensorManager.LOCATION_PRIORITY.toList()
        )
    }

    /**
     * `TST-SEN-028.2`: Verifies that [DeviceType.SPEED_AND_LOCATION_ATT_FUSED] occupies rank 0
     * in SPEED_PRIORITY and LOCATION_PRIORITY, takes highest operational precedence over GNSS
     * and external speed sensors when registered, and cleanly falls back upon unregistering (REQ-SEN-028.2).
     */
    @Test
    fun attFusedPriority_highestPrecedenceAndCleanFallback() {
        val attFusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        val googleFusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        val gpsDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
        val bikeSpeedDevice = mockDevice(DeviceType.BIKE_SPEED)

        val attSpeed = MySensor<Number>(attFusedDevice, SensorType.SPEED_mps)
        val attLoc = MySensor<Number>(attFusedDevice, SensorType.LATITUDE)
        val bikeSpeed = MySensor<Number>(bikeSpeedDevice, SensorType.SPEED_mps)
        val googleLoc = MySensor<Number>(googleFusedDevice, SensorType.LATITUDE)
        val gpsLoc = MySensor<Number>(gpsDevice, SensorType.LATITUDE)

        // 1. Register lower priority sensors first
        sensorManager.registerSensors(listOf(bikeSpeed, googleLoc, gpsLoc))
        assertSame(
            "Bike speed takes precedence before Google Fused/GPS",
            bikeSpeed,
            sensorManager.getBestSensor(SensorType.SPEED_mps)
        )
        assertSame(
            "Google Fused location takes precedence over GPS",
            googleLoc,
            sensorManager.getBestSensor(SensorType.LATITUDE)
        )

        // 2. Register ATT Fused sensors -> immediately becomes best sensor
        sensorManager.registerSensors(listOf(attSpeed, attLoc))
        assertSame(
            "ATT Fused speed takes rank 0 precedence over bike speed",
            attSpeed,
            sensorManager.getBestSensor(SensorType.SPEED_mps)
        )
        assertSame(
            "ATT Fused location takes rank 0 precedence over Google Fused",
            attLoc,
            sensorManager.getBestSensor(SensorType.LATITUDE)
        )

        // 3. Unregister ATT Fused sensors -> cleanly falls back
        sensorManager.unregisterSensor(attSpeed)
        sensorManager.unregisterSensor(attLoc)
        assertSame(
            "Speed cleanly falls back to bike speed",
            bikeSpeed,
            sensorManager.getBestSensor(SensorType.SPEED_mps)
        )
        assertSame(
            "Location cleanly falls back to Google Fused",
            googleLoc,
            sensorManager.getBestSensor(SensorType.LATITUDE)
        )
    }

    /**
     * `TST-TRK-016.2`: Verifies that registering `SPEED_mps`, `PACE_spm`, `DISTANCE_m`,
     * and `DISTANCE_m_LAP` from a `SPEED_AND_LOCATION_GOOGLE_FUSED` device retains active
     * [ProxySensor] instances and updates `SensorType.SENSORS` (`-DS----AG--`).
     */
    @Test
    fun registerGoogleFusedSensors_retainsSpeedAndDistanceProxySensorsAndUpdatesGcData() {
        val fusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)

        val speedSensor = MySensor<Number>(fusedDevice, SensorType.SPEED_mps)
        val paceSensor = MySensor<Number>(fusedDevice, SensorType.PACE_spm)
        val distanceSensor = MySensor<Number>(fusedDevice, SensorType.DISTANCE_m)
        val lapDistanceSensor = MySensor<Number>(fusedDevice, SensorType.DISTANCE_m_LAP)
        val altitudeSensor = MySensor<Number>(fusedDevice, SensorType.ALTITUDE)
        val latitudeSensor = MySensor<Number>(fusedDevice, SensorType.LATITUDE)
        val longitudeSensor = MySensor<Number>(fusedDevice, SensorType.LONGITUDE)

        sensorManager.registerSensors(
            listOf(
                speedSensor,
                paceSensor,
                distanceSensor,
                lapDistanceSensor,
                altitudeSensor,
                latitudeSensor,
                longitudeSensor
            )
        )

        assertSame(speedSensor, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertSame(paceSensor, sensorManager.getBestSensor(SensorType.PACE_spm))
        assertSame(distanceSensor, sensorManager.getBestSensor(SensorType.DISTANCE_m))
        assertSame(lapDistanceSensor, sensorManager.getBestSensor(SensorType.DISTANCE_m_LAP))

        val speedProxy = sensorManager.getSensor(SensorType.SPEED_mps)
        val distanceProxy = sensorManager.getSensor(SensorType.DISTANCE_m)
        assertNotNull("SPEED_mps ProxySensor must be retained for Google Fused", speedProxy)
        assertNotNull("DISTANCE_m ProxySensor must be retained for Google Fused", distanceProxy)

        speedSensor.newValue(6.5)
        distanceSensor.newValue(2896.48)
        assertEquals(6.5, (speedProxy.value as Number).toDouble(), 1e-6)
        assertEquals(2896.48, (distanceProxy.value as Number).toDouble(), 1e-6)

        val gcString = sensorManager.getSensor(SensorType.SENSORS).value as String
        assertEquals('D', gcString[1])
        assertEquals('S', gcString[2])
        assertEquals('A', gcString[7])
        assertEquals('G', gcString[8])
        assertEquals("-DS----AG--", gcString)
    }

    /**
     * `TST-TRK-016.3`: Verifies that `SPEED_mps` and `DISTANCE_m` dynamically upgrade and fall back
     * across `BIKE_SPEED > SPEED_AND_LOCATION_GOOGLE_FUSED > SPEED_AND_LOCATION_GPS` (ATT-5491, ATT-5492).
     */
    @Test
    fun speedAndDistancePriority_upgradesToGoogleFusedAndBikeSpeedAndFallsBackToGps() {
        val fusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        val gpsDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
        val bikeSpeedDevice = mockDevice(DeviceType.BIKE_SPEED)

        val fusedSpeed = MySensor<Double>(fusedDevice, SensorType.SPEED_mps).apply { newValue(6.5) }
        val gpsSpeed = MySensor<Double>(gpsDevice, SensorType.SPEED_mps).apply { newValue(7.2) }
        val wheelSpeed = MySensor<Double>(bikeSpeedDevice, SensorType.SPEED_mps).apply { newValue(8.1) }

        // 1. Raw GPS registers
        sensorManager.registerSensor(gpsSpeed)
        assertSame(gpsSpeed, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertEquals(7.2, sensorManager.getSensor(SensorType.SPEED_mps).value as Double, 1e-6)

        // 2. Google Fused registers -> upgrades from GPS to Google Fused
        sensorManager.registerSensor(fusedSpeed)
        assertSame(fusedSpeed, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertEquals(6.5, sensorManager.getSensor(SensorType.SPEED_mps).value as Double, 1e-6)

        // 3. Dedicated Bike Speed sensor registers -> upgrades from Google Fused to Bike Speed
        sensorManager.registerSensor(wheelSpeed)
        assertSame(wheelSpeed, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertEquals(8.1, sensorManager.getSensor(SensorType.SPEED_mps).value as Double, 1e-6)

        // 4. Unregister Bike Speed -> falls back to Google Fused
        sensorManager.unregisterSensor(wheelSpeed)
        assertSame(fusedSpeed, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertEquals(6.5, sensorManager.getSensor(SensorType.SPEED_mps).value as Double, 1e-6)

        // 5. Unregister Google Fused -> falls back to GPS
        sensorManager.unregisterSensor(fusedSpeed)
        assertSame(gpsSpeed, sensorManager.getBestSensor(SensorType.SPEED_mps))
        assertEquals(7.2, sensorManager.getSensor(SensorType.SPEED_mps).value as Double, 1e-6)
    }

    /**
     * `TST-TRK-016.2`: Verifies that [SensorType.LINE_DISTANCE_m] is registered with
     * [MySensorManager.LOCATION_PRIORITY] and correctly selects
     * [DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED] over [DeviceType.SPEED_AND_LOCATION_GPS].
     */
    @Test
    fun lineDistancePriority_prioritizesGoogleFusedOverGps() {
        val priorityList = sensorManager.getPriorityList(SensorType.LINE_DISTANCE_m)
        assertNotNull(priorityList)
        assertEquals(MySensorManager.LOCATION_PRIORITY.toList(), priorityList)

        val gpsDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
        val fusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)

        val gpsSensor = MySensor<Double>(gpsDevice, SensorType.LINE_DISTANCE_m).apply { newValue(150.0) }
        val fusedSensor = MySensor<Double>(fusedDevice, SensorType.LINE_DISTANCE_m).apply { newValue(152.0) }

        sensorManager.registerSensor(gpsSensor)
        assertSame(gpsSensor, sensorManager.getBestSensor(SensorType.LINE_DISTANCE_m))

        sensorManager.registerSensor(fusedSensor)
        assertSame(fusedSensor, sensorManager.getBestSensor(SensorType.LINE_DISTANCE_m))

        sensorManager.unregisterSensor(fusedSensor)
        assertSame(gpsSensor, sensorManager.getBestSensor(SensorType.LINE_DISTANCE_m))
    }

    /**
     * `TST-SEN-025.1`: Verifies that [SensorType.ALTITUDE] dynamic priority correctly switches across
     * Position (DEM) > Pressure > Google Fused > GPS (`REQ-TRK-024.1`, `REQ-SEN-025.1`, `ATT-6264`).
     */
    @Test
    fun altitudePriority_upgradesAndFallsBackAcrossPressurePositionAndGps() {
        val fusedDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        val gpsDevice = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
        val posDevice = mockDevice(DeviceType.ALTITUDE_FROM_POSITION)
        val pressureDevice = mockDevice(DeviceType.ALTITUDE_FROM_PRESSURE)

        val gpsAlt = MySensor<Double>(gpsDevice, SensorType.ALTITUDE).apply { newValue(320.0) }
        val fusedAlt = MySensor<Double>(fusedDevice, SensorType.ALTITUDE).apply { newValue(310.0) }
        val posAlt = MySensor<Double>(posDevice, SensorType.ALTITUDE).apply { newValue(330.0) }
        val pressureAlt = MySensor<Double>(pressureDevice, SensorType.ALTITUDE).apply { newValue(340.0) }

        // 1. GPS registered
        sensorManager.registerSensor(gpsAlt)
        assertSame(gpsAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 2. Google Fused registered -> upgrades over GPS
        sensorManager.registerSensor(fusedAlt)
        assertSame(fusedAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 3. Altitude From Pressure registered -> upgrades over Google Fused
        sensorManager.registerSensor(pressureAlt)
        assertSame(pressureAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 4. Altitude From Position (DEM) registered -> upgrades over Pressure (REQ-TRK-024.1 / ATT-6264)
        sensorManager.registerSensor(posAlt)
        assertSame(posAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 5. Unregister Position (DEM) -> falls back to Pressure
        sensorManager.unregisterSensor(posAlt)
        assertSame(pressureAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 6. Unregister Pressure -> falls back to Google Fused
        sensorManager.unregisterSensor(pressureAlt)
        assertSame(fusedAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))

        // 7. Unregister Google Fused -> falls back to GPS
        sensorManager.unregisterSensor(fusedAlt)
        assertSame(gpsAlt, sensorManager.getBestSensor(SensorType.ALTITUDE))
    }

    /**
     * `TST-TRK-016.3`: Verifies that [MySensorManager.getPriorityRank] returns canonical 0-based priority
     * indices across all sensor types (location, speed, altitude, cadence), handles unmapped device types
     * with fallback rank (1000 + ordinal), and returns [Integer.MAX_VALUE] for null device types.
     */
    @Test
    fun getPriorityRank_returnsCanonicalIndicesAcrossAllSensorTypes() {
        // Location types: ATT_FUSED (0) -> GOOGLE_FUSED (1) -> GPS (2)
        val locationTypes = listOf(
            SensorType.LATITUDE,
            SensorType.LONGITUDE,
            SensorType.ACCURACY,
            SensorType.BEARING,
            SensorType.LINE_DISTANCE_m
        )
        for (sensor in locationTypes) {
            assertEquals(0, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_ATT_FUSED))
            assertEquals(1, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED))
            assertEquals(2, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_GPS))
        }

        // Speed / Distance types:
        // ATT_FUSED (0) -> RUN_SPEED (1) -> BIKE_SPEED (2) -> BIKE_SPEED_AND_CADENCE (3) -> BIKE_POWER (4)
        // -> GOOGLE_FUSED (5) -> GPS (6)
        val speedTypes = listOf(
            SensorType.SPEED_mps,
            SensorType.PACE_spm,
            SensorType.DISTANCE_m,
            SensorType.DISTANCE_m_LAP
        )
        for (sensor in speedTypes) {
            assertEquals(0, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_ATT_FUSED))
            assertEquals(1, MySensorManager.getPriorityRank(sensor, DeviceType.RUN_SPEED))
            assertEquals(2, MySensorManager.getPriorityRank(sensor, DeviceType.BIKE_SPEED))
            assertEquals(3, MySensorManager.getPriorityRank(sensor, DeviceType.BIKE_SPEED_AND_CADENCE))
            assertEquals(4, MySensorManager.getPriorityRank(sensor, DeviceType.BIKE_POWER))
            assertEquals(5, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED))
            assertEquals(6, MySensorManager.getPriorityRank(sensor, DeviceType.SPEED_AND_LOCATION_GPS))
        }

        // Altitude: ATT_FUSED (0) -> ALTITUDE_FROM_POSITION (1)
        // -> ALTITUDE_FROM_PRESSURE (2) -> GOOGLE_FUSED (3) -> GPS (4)
        assertEquals(0, MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED))
        assertEquals(1, MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_POSITION))
        assertEquals(2, MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.ALTITUDE_FROM_PRESSURE))
        assertEquals(
            3,
            MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        )
        assertEquals(4, MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.SPEED_AND_LOCATION_GPS))

        // Slope / Vertical Speed / Ascent / Descent:
        // ATT_FUSED (0) -> VERTICAL_SPEED_AND_SLOPE (1) -> BIKE_POWER (2)
        val slopeTypes = listOf(
            SensorType.SLOPE,
            SensorType.VERTICAL_SPEED,
            SensorType.ASCENT,
            SensorType.DESCENT
        )
        for (sensor in slopeTypes) {
            assertEquals(0, MySensorManager.getPriorityRank(sensor, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED))
            assertEquals(1, MySensorManager.getPriorityRank(sensor, DeviceType.VERTICAL_SPEED_AND_SLOPE))
            assertEquals(2, MySensorManager.getPriorityRank(sensor, DeviceType.BIKE_POWER))
        }

        // Cadence: RUN_SPEED (0) -> BIKE_CADENCE (1) -> BIKE_SPEED_AND_CADENCE (2)
        // -> BIKE_POWER (3) -> HRM (4) -> SPEED_AND_LOCATION_ATT_FUSED (5)
        assertEquals(0, MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.RUN_SPEED))
        assertEquals(1, MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.BIKE_CADENCE))
        assertEquals(2, MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.BIKE_SPEED_AND_CADENCE))
        assertEquals(3, MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.BIKE_POWER))
        assertEquals(4, MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.HRM))
        assertEquals(
            5,
            MySensorManager.getPriorityRank(SensorType.CADENCE, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        )

        // Strides: RUN_SPEED (0) -> HRM (1) -> SPEED_AND_LOCATION_ATT_FUSED (2)
        assertEquals(0, MySensorManager.getPriorityRank(SensorType.STRIDES, DeviceType.RUN_SPEED))
        assertEquals(1, MySensorManager.getPriorityRank(SensorType.STRIDES, DeviceType.HRM))
        assertEquals(
            2,
            MySensorManager.getPriorityRank(SensorType.STRIDES, DeviceType.ATT_FUSED)
        )
        assertEquals(
            2,
            MySensorManager.getPriorityRank(SensorType.STRIDES, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        )
        assertEquals(
            listOf(DeviceType.RUN_SPEED, DeviceType.HRM, DeviceType.ATT_FUSED),
            MySensorManager.getPriorityArray(SensorType.STRIDES)?.toList()
        )
        assertEquals(
            listOf(DeviceType.RUN_SPEED, DeviceType.HRM, DeviceType.ATT_FUSED),
            sensorManager.getPriorityList(SensorType.STRIDES)
        )

        // Unmapped device: fallback to 1000 + ordinal
        assertEquals(
            1000 + DeviceType.HRM.ordinal,
            MySensorManager.getPriorityRank(SensorType.LATITUDE, DeviceType.HRM)
        )
        assertEquals(
            1000 + DeviceType.HRM.ordinal,
            MySensorManager.getPriorityRank(null, DeviceType.HRM)
        )

        // Null device type: returns Integer.MAX_VALUE
        assertEquals(
            Integer.MAX_VALUE,
            MySensorManager.getPriorityRank(SensorType.LATITUDE, null)
        )
        assertEquals(
            Integer.MAX_VALUE,
            MySensorManager.getPriorityRank(null, null)
        )
    }

    private abstract class FakeHealthHrDevice : MyDevice(null, null, null), HrSensorHealthProvider

    @Test
    fun hrPriority_prefersHealthyEcgOverOpticalRegardlessOfRegistrationAndSwitchesDynamicallyOutsideLock() {
        // Verifies REQ-SET-126 / TST-SET-128
        var verityTier = HrHealthTier.HEALTHY
        var h10Tier = HrHealthTier.HEALTHY

        val verityDevice = mockk<FakeHealthHrDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.HRM
            every { getHrModality() } returns HrModality.OPTICAL_PPG
            every { getHrHealthTier(any()) } answers { verityTier }
        }
        val h10Device = mockk<FakeHealthHrDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.HRM
            every { getHrModality() } returns HrModality.ECG
            every { getHrHealthTier(any()) } answers { h10Tier }
        }

        val verityHr = MySensor<Int>(verityDevice, SensorType.HR).apply {
            activateSensor()
            newValue(79)
        }
        val h10Hr = MySensor<Int>(h10Device, SensorType.HR).apply {
            activateSensor()
            newValue(148)
        }

        // Register Verity Sense FIRST, then Polar H10 -> canonical HR must switch to healthy ECG H10
        sensorManager.registerSensor(verityHr)
        assertSame(verityHr, sensorManager.getBestSensor(SensorType.HR))
        assertEquals(79, sensorManager.getSensor(SensorType.HR).value)

        sensorManager.registerSensor(h10Hr)
        assertSame(
            "Healthy Polar H10 (ECG) must beat healthy Verity Sense (Optical PPG) even when registered second",
            h10Hr,
            sensorManager.getBestSensor(SensorType.HR)
        )
        assertEquals(148, sensorManager.getSensor(SensorType.HR).value)

        // Track lock discipline (REQ-SEN-021.3): ProxySensor listener notification must run outside synchronized(sensorManager)
        var lockHeldDuringListener = false
        sensorManager.getSensor(SensorType.HR).addSensorListener {
            if (Thread.holdsLock(sensorManager)) {
                lockHeldDuringListener = true
            }
        }

        // H10 becomes stale -> reevaluatePrimaryHrSensor() fails over to healthy Verity Sense
        h10Tier = HrHealthTier.STALE_OR_NULL
        sensorManager.reevaluatePrimaryHrSensor()
        assertSame(verityHr, sensorManager.getBestSensor(SensorType.HR))
        assertEquals(79, sensorManager.getSensor(SensorType.HR).value)
        assertEquals("ProxySensor dispatch must never hold MySensorManager monitor lock", false, lockHeldDuringListener)

        // H10 recovers healthy while Verity flatlines (DEGRADED) -> switches back to H10
        h10Tier = HrHealthTier.HEALTHY
        verityTier = HrHealthTier.DEGRADED
        sensorManager.reevaluatePrimaryHrSensor()
        assertSame(h10Hr, sensorManager.getBestSensor(SensorType.HR))
        assertEquals(148, sensorManager.getSensor(SensorType.HR).value)

        // Both stale -> retains highest-modality (H10 ECG) binding instead of dropping to null
        h10Tier = HrHealthTier.STALE_OR_NULL
        verityTier = HrHealthTier.STALE_OR_NULL
        sensorManager.reevaluatePrimaryHrSensor()
        assertSame(h10Hr, sensorManager.getBestSensor(SensorType.HR))
    }

    @Test
    @Tst("TST-FIL-100.2")
    fun testMonotonicDistanceUpgradeHandoff_seedsHigherPriorityAccumulatorsOutsideLockWithoutMutatingFallback_tstFil100_2() {
        val gFusedDev = mockDevice(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED)
        val gpsDev = mockDevice(DeviceType.SPEED_AND_LOCATION_GPS)
        val bikeDev = mockDevice(DeviceType.BIKE_SPEED)
        val podDev = mockDevice(DeviceType.RUN_SPEED)
        val attFusedDev = mockDevice(DeviceType.ATT_FUSED)

        // 1. Seed stale mInitialValues to prove handoff reads live previousSource, NOT stale mInitialValues
        sensorManager.setInitialValue(SensorType.DISTANCE_m_LAP, 500.0)

        val gfDist = MyDoubleAccumulatorSensor(gFusedDev, SensorType.DISTANCE_m, false).apply {
            activateSensor()
            increment(17.28)
        }
        val gfLap = MyDoubleAccumulatorSensor(gFusedDev, SensorType.DISTANCE_m_LAP, false).apply {
            activateSensor()
            reset()
            increment(12.0)
        }
        sensorManager.registerSensor(gfDist)
        sensorManager.registerSensor(gfLap)
        assertEquals(17.28, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)
        assertEquals(12.0, (sensorManager.getSensor(SensorType.DISTANCE_m_LAP).value as Number).toDouble(), 1e-6)

        val proxyDistHistory = mutableListOf<Double>()
        var lockHeldDuringProxyNotify = false
        sensorManager.getSensor(SensorType.DISTANCE_m).addSensorListener { v ->
            if (Thread.holdsLock(sensorManager)) lockHeldDuringProxyNotify = true
            if (v is Number) proxyDistHistory.add(v.toDouble())
        }

        val attDist = MyDoubleAccumulatorSensor(attFusedDev, SensorType.DISTANCE_m, false).apply { activateSensor() }
        val attLap = MyDoubleAccumulatorSensor(attFusedDev, SensorType.DISTANCE_m_LAP, false).apply {
            activateSensor()
            reset()
        }
        var lockHeldDuringAttNotify = false
        attDist.addSensorListener {
            if (Thread.holdsLock(sensorManager)) lockHeldDuringAttNotify = true
        }

        // Priority upgrade: GoogleFused (17.28 m / lap 12.0 m) -> ATT_FUSED (0.0 m)
        sensorManager.registerSensor(attDist)
        sensorManager.registerSensor(attLap)
        assertFalse("ProxySensor dispatch must never hold MySensorManager lock", lockHeldDuringProxyNotify)
        assertFalse("ensureAtLeast dispatch must never hold MySensorManager lock", lockHeldDuringAttNotify)
        assertEquals(17.28, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)
        assertEquals("Lap handoff must seed live 12.0 m, never stale mInitialValues 500.0 m", 12.0, (sensorManager.getSensor(SensorType.DISTANCE_m_LAP).value as Number).toDouble(), 1e-6)
        assertFalse("Primary DISTANCE_m must never dip below 17.28 m during ATT_FUSED takeover", proxyDistHistory.any { it < 17.28 - 1e-6 })

        // Subsequent ATT_FUSED increment continues monotonically (+1.035 -> 18.315 m)
        attDist.increment(1.035)
        assertEquals(18.315, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)

        // Downward fallback (ATT_FUSED -> GoogleFused) must NOT mutate GoogleFused raw diagnostic accumulator
        sensorManager.unregisterSensor(attDist)
        assertEquals("GoogleFused diagnostic accumulator must remain untouched at 17.28 m", 17.28, gfDist.compositeValue!!, 1e-6)
        sensorManager.unregisterSensor(gfDist)
        sensorManager.unregisterSensor(attLap)
        sensorManager.unregisterSensor(gfLap)

        // 2. GPS (26.07 m) -> GoogleFused (0.0 m) -> BIKE_SPEED (120.0 m) -> RUN_SPEED (80.0 m) -> ATT_FUSED (0.0 m)
        val gpsDist = MyDoubleAccumulatorSensor(gpsDev, SensorType.DISTANCE_m, false).apply { activateSensor(); increment(26.07) }
        val gfDist2 = MyDoubleAccumulatorSensor(gFusedDev, SensorType.DISTANCE_m, false).apply { activateSensor() }
        val bikeDist = MyDoubleAccumulatorSensor(bikeDev, SensorType.DISTANCE_m, false).apply { activateSensor(); increment(120.0) }
        val podDist = MyDoubleAccumulatorSensor(podDev, SensorType.DISTANCE_m, false).apply { activateSensor(); increment(80.0) }
        val attDist2 = MyDoubleAccumulatorSensor(attFusedDev, SensorType.DISTANCE_m, false).apply { activateSensor() }

        sensorManager.registerSensor(gpsDist)
        sensorManager.registerSensor(gfDist2)
        assertEquals(26.07, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)

        sensorManager.registerSensor(bikeDist)
        assertEquals(120.0, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)

        sensorManager.registerSensor(podDist)
        assertEquals("RUN_SPEED (80 m) upgrading over BIKE_SPEED (120 m) must carry forward 120 m", 120.0, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)

        sensorManager.registerSensor(attDist2)
        assertEquals("ATT_FUSED upgrading over RUN_SPEED must carry forward 120 m", 120.0, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)

        // 3. Null-device safety during handoff (previous proxy source with device == null) must not throw
        @Suppress("UNCHECKED_CAST")
        val proxy = sensorManager.getSensor(SensorType.DISTANCE_m) as ProxySensor<Double>
        val orphanPrev = MyDoubleAccumulatorSensor(null, SensorType.DISTANCE_m, false).apply { activateSensor(); increment(5.0) }
        proxy.setSourceSensor(orphanPrev)
        val attDist3 = MyDoubleAccumulatorSensor(attFusedDev, SensorType.DISTANCE_m, false).apply { activateSensor() }
        sensorManager.registerSensor(attDist3)
        assertEquals(0.0, (sensorManager.getSensor(SensorType.DISTANCE_m).value as Number).toDouble(), 1e-6)
    }
}
