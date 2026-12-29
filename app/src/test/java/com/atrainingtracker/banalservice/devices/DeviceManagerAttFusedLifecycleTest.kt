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
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Intent
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.banalservice.ui.devices.editdevice.EditDeviceViewModel
import com.atrainingtracker.banalservice.ui.devices.editdevice.shouldShowPostWorkoutErtsToggle
import com.atrainingtracker.banalservice.ui.devices.editdevice.shouldShowWheelSensorGuidance
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Robolectric lifecycle & arbitration verification suite for unified single `AttFusedDevice` cutover
 * in [DeviceManager], [BANALService], [MySensorManager], and interim `EditDevice*` routing
 * (`REQ-FIL-065.1`, `REQ-FIL-065.3`, `TST-FIL-065.3`, `ATT-9860`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceManagerAttFusedLifecycleTest {

    private lateinit var app: Application
    private lateinit var banalService: BANALService
    private lateinit var sensorManager: MySensorManager
    private lateinit var mockRepo: DeviceDataRepository
    private var hasFineLocation = false
    private var attFusedPaired = true

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
        hasFineLocation = false
        attFusedPaired = true

        mockkStatic(TrainingApplication::class)
        every {
            TrainingApplication.havePermission(Manifest.permission.ACCESS_FINE_LOCATION)
        } answers { hasFineLocation }
        every {
            TrainingApplication.havePermission(neq(Manifest.permission.ACCESS_FINE_LOCATION))
        } returns false
        every { TrainingApplication.startSearchWhenAppStarts() } returns false
        every { TrainingApplication.isTracking() } returns false

        banalService = Robolectric.buildService(BANALService::class.java).get()
        sensorManager = MySensorManager(banalService)
        mockRepo = mockk(relaxed = true) {
            every { getAttFusedDeviceId() } returns 42L
            every { getSpeedAndLocationGPSDeviceId() } returns 1L
            every { getSpeedAndLocationGoogleFusedDeviceId() } returns 2L
            every { getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_PRESSURE) } returns 3L
            every { getSmartphoneDeviceId(DeviceType.ALTITUDE_FROM_POSITION) } returns 4L
            every { isPaired(42L) } answers { attFusedPaired }
            every { isPaired(neq(42L)) } returns false
        }
    }

    private fun setBanalDeviceManager(dm: DeviceManager?) {
        val field = BANALService::class.java.getDeclaredField("cDeviceManager")
        field.isAccessible = true
        field.set(null, dm)
    }

    private fun pairingReceiver(dm: DeviceManager): BroadcastReceiver {
        val field = DeviceManager::class.java.getDeclaredField("mPairingChangedReceiver")
        field.isAccessible = true
        return field.get(dm) as BroadcastReceiver
    }

    @After
    fun tearDown() {
        setBanalDeviceManager(null)
        unmockkAll()
        DevicesDatabaseManager.resetForTesting()
        PreferenceManager.getDefaultSharedPreferences(app).edit().clear().commit()
    }

    // TST-FIL-065.3: Single AttFusedDevice created when paired WITHOUT ACCESS_FINE_LOCATION,
    // re-registers on permission grant, appears once in active device lists, cleans up on unpair & shutDown
    @Test
    fun deviceManager_instantiatesSingleAttFusedWithoutLocationPermission_andHandlesLifecycle_tstFil065_3() {
        hasFineLocation = false
        attFusedPaired = true

        val dm = DeviceManager(banalService, sensorManager, mockRepo)
        try {
            val device = dm.attFusedDevice
            assertNotNull("Paired ATT_FUSED must instantiate even without ACCESS_FINE_LOCATION", device)
            assertEquals(DeviceType.ATT_FUSED, device!!.deviceType)
            assertEquals(1, dm.activeSpeedAndLocationDevices.count { it === device })
            assertEquals(1, dm.activeDevicesIncludingSpeedAndLocationDevices.count { it === device })

            // Grant location permission later -> checkOrInitializeLocationDevices reuses same instance
            hasFineLocation = true
            dm.checkOrInitializeLocationDevices()
            assertSame("checkOrInitializeLocationDevices must reuse existing AttFusedDevice", device, dm.attFusedDevice)

            // Indoor mode propagation
            dm.isIndoorMode = true
            assertTrue(dm.isIndoorMode)

            // Unpair via PAIRING_CHANGED broadcast -> shuts down and nulls mAttFusedDevice
            attFusedPaired = false
            val unpairIntent = Intent(BANALService.PAIRING_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, 42L)
                putExtra(BANALService.PAIRED, false)
            }
            pairingReceiver(dm).onReceive(banalService, unpairIntent)
            assertNull("Unpairing ATT_FUSED must null mAttFusedDevice", dm.attFusedDevice)

            // Re-pair without location permission -> re-creates single AttFusedDevice
            hasFineLocation = false
            attFusedPaired = true
            val pairIntent = Intent(BANALService.PAIRING_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, 42L)
                putExtra(BANALService.PAIRED, true)
            }
            pairingReceiver(dm).onReceive(banalService, pairIntent)
            assertNotNull("Re-pairing ATT_FUSED must recreate mAttFusedDevice", dm.attFusedDevice)
        } finally {
            dm.shutDown()
        }
        assertNull("shutDown must clear mAttFusedDevice", dm.attFusedDevice)
    }

    // TST-FIL-065.3 / TST-FIL-072.2: BANALService.reanchorBarometricAltitudeOnResume routes exclusively to dm.getAttFusedDevice()
    @Test
    fun banalService_reanchorBarometricAltitudeOnResume_routesToUnifiedAttFusedDevice_tstFil065_3() {
        val mockAttFused = mockk<AttFusedDevice>(relaxed = true)
        val mockDm = mockk<DeviceManager>(relaxed = true) {
            every { attFusedDevice } returns mockAttFused
        }
        setBanalDeviceManager(mockDm)

        BANALService.reanchorBarometricAltitudeOnResume(512.5)

        verify(exactly = 1) { mockAttFused.reanchorOnResume(512.5) }
    }

    // TST-FIL-072.2 / TST-FIL-072.3: DeviceType.getDeviceTypeList(ALTITUDE) excludes retired Baro/DEM;
    // DeviceManager.calibrateAltimeter() & isAltimeterCalibrated() route to AttFusedDevice.
    @Test
    @Suppress("DEPRECATION")
    fun deviceManager_retiresStandaloneAltitudeAndRoutesCalibrationToAttFused_tstFil072_2_tstFil072_3() {
        val altitudeTypes = DeviceType.getDeviceTypeList(SensorType.ALTITUDE)
        assertTrue(altitudeTypes.contains(DeviceType.ATT_FUSED))
        assertFalse(altitudeTypes.contains(DeviceType.ALTITUDE_FROM_PRESSURE))
        assertFalse(altitudeTypes.contains(DeviceType.ALTITUDE_FROM_POSITION))

        attFusedPaired = true
        val dm = DeviceManager(banalService, sensorManager, mockRepo)
        try {
            assertFalse("Uncalibrated 2-State ATT Fused starts uncalibrated", dm.isAltimeterCalibrated)
            assertTrue("Manual calibration must succeed via AttFusedDevice", dm.calibrateAltimeter(432.5))
            assertTrue("isAltimeterCalibrated must become true after calibration", dm.isAltimeterCalibrated)
            assertEquals(432.5, dm.attFusedDevice!!.verticalEkf.altitude, 0.01)
            assertFalse(
                "Out-of-range altitude must fail calibration cleanly",
                dm.calibrateAltimeter(12_000.0)
            )
            // Unpaired / null AttFused returns false
            val unpairIntent = Intent(BANALService.PAIRING_CHANGED).apply {
                putExtra(BANALService.DEVICE_ID, 42L)
                putExtra(BANALService.PAIRED, false)
            }
            pairingReceiver(dm).onReceive(banalService, unpairIntent)
            assertFalse(dm.isAltimeterCalibrated)
            assertFalse(dm.calibrateAltimeter(500.0))
        } finally {
            dm.shutDown()
        }
    }

    // TST-FIL-065.3: MySensorManager canonicalizes deprecated split shims across register/lookup/unregister/rank
    @Test
    fun mySensorManager_canonicalizesLegacyShimDeviceTypes_tstFil065_3() {
        val legacyPosDevice = mockk<MyDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.SPEED_AND_LOCATION_ATT_FUSED
        }
        val legacyAltDevice = mockk<MyDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
        }
        val posSpeed = MySensor<Double>(legacyPosDevice, SensorType.SPEED_mps)
        val altHeight = MySensor<Double>(legacyAltDevice, SensorType.ALTITUDE)

        sensorManager.registerSensors(listOf(posSpeed, altHeight))

        assertSame(
            posSpeed,
            sensorManager.getSensorForDeviceType(SensorType.SPEED_mps, DeviceType.ATT_FUSED)
        )
        assertSame(
            posSpeed,
            sensorManager.getSensorForDeviceType(
                SensorType.SPEED_mps,
                DeviceType.SPEED_AND_LOCATION_ATT_FUSED
            )
        )
        assertSame(
            altHeight,
            sensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ATT_FUSED)
        )
        assertSame(
            altHeight,
            sensorManager.getSensorForDeviceType(
                SensorType.ALTITUDE,
                DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED
            )
        )
        assertEquals(
            MySensorManager.getPriorityRank(SensorType.SPEED_mps, DeviceType.ATT_FUSED),
            MySensorManager.getPriorityRank(SensorType.SPEED_mps, DeviceType.SPEED_AND_LOCATION_ATT_FUSED)
        )
        assertEquals(
            MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.ATT_FUSED),
            MySensorManager.getPriorityRank(SensorType.ALTITUDE, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED)
        )

        sensorManager.unregisterSensors(listOf(posSpeed, altHeight))
        assertNull(sensorManager.getSensorForDeviceType(SensorType.SPEED_mps, DeviceType.ATT_FUSED))
        assertNull(sensorManager.getSensorForDeviceType(SensorType.ALTITUDE, DeviceType.ATT_FUSED))
    }

    // TST-FIL-065.3 / AC-4: Interim EditDevice routing supports unified DeviceType.ATT_FUSED
    @Test
    fun editDeviceRouting_supportsUnifiedAttFusedHorizontalVerticalAndErts_tstFil065_3() {
        assertTrue(shouldShowPostWorkoutErtsToggle(DeviceType.ATT_FUSED))
        assertTrue(shouldShowWheelSensorGuidance(DeviceType.ATT_FUSED))

        AttFusedPreferences.setGnssEnabled(app, true)
        AttFusedAltitudePreferences.setBarometerEnabled(app, true)
        AttFusedAltitudePreferences.setDemEnabled(app, false)

        val snapshot = DeviceUiData(
            id = 42L,
            protocol = Protocol.SMARTPHONE,
            deviceType = DeviceType.ATT_FUSED,
            lastSeen = null,
            manufacturer = Manufacturer.MANUFACTURER_A_TRAINING_TRACKER,
            deviceName = "ATT Fused",
            isPaired = true,
            linkedEquipment = emptyList(),
            availableEquipment = emptyList(),
            powerFeaturesFlags = null,
            batteryPercentage = 100,
            deviceTypeIconRes = 0,
            batteryStatusIconRes = 0,
            onEquipmentResId = 0,
            wheelCircumference = null,
            calibrationFactor = null,
            powerFeatures = null,
            isConnected = false,
            mainValue = null,
            allValues = null
        )
        val repo = mockk<DeviceDataRepository>(relaxed = true) {
            every { getDeviceSnapshotById(42L) } returns snapshot
        }
        val vm = EditDeviceViewModel(
            application = app,
            devicesRepository = repo,
            banalServiceRepository = mockk<BANALServiceRepository>(relaxed = true),
            discoveryManager = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true),
            equipmentRepository = mockk<EquipmentRepository>(relaxed = true)
        )
        vm.loadInitialDeviceData(42L)

        assertNotNull("Horizontal draft must load for ATT_FUSED", vm.attFusedDraft.value)
        assertNotNull("Vertical draft must load for ATT_FUSED", vm.attFusedAltitudeDraft.value)

        vm.onAttFusedConfigChanged { it.copy(gnssEnabled = false) }
        vm.onAttFusedAltitudeConfigChanged { it.copy(demEnabled = true) }
        vm.saveChanges()
        shadowOf(app.mainLooper).idle()

        assertFalse("Horizontal draft must persist on Save", AttFusedPreferences.isGnssEnabled(app))
        assertTrue("Vertical draft must persist on Save", AttFusedAltitudePreferences.isDemEnabled(app))
    }
}
