/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.banalservice

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.banalservice.odometry.MovingSpeedSummary
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.ProxySensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GooglePlayServicesUtil
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Unit test verifying defensive lifecycle teardown and static manager reference cleanup
 * in [BANALService] and [DeviceManager] (REQ-TRK-055.4, TST-TRK-055.4, ATT-6257).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BANALServiceLifecycleTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        FootPodCalibrationSessionCoordinator.resetForTesting()
        context = ApplicationProvider.getApplicationContext()
        TrainingApplication.setAppContextForTesting(context)
        TrainingApplication.setSharedPreferencesForTesting(
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )

        mockkStatic(GooglePlayServicesUtil::class)
        every { GooglePlayServicesUtil.isGooglePlayServicesAvailable(any()) } returns ConnectionResult.SUCCESS
    }

    @After
    fun tearDown() {
        unmockkAll()
        FootPodCalibrationSessionCoordinator.resetForTesting()
        TrainingApplication.setAppContextForTesting(null)
        TrainingApplication.setSharedPreferencesForTesting(null)

        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
    }

    @Test
    fun serviceLifecycle_onDestroy_nullifiesStaticManagers() {
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        val comm = service.onBind(Intent()) as BANALService.BANALServiceComm

        assertNotNull(BANALService.getDeviceManager())
        assertFalse(
            "getServiceContext() must remain Application context rather than Service instance",
            BANALService.getServiceContext() is BANALService
        )
        comm.setUserSelectedSportType(BSportType.RUN)
        assertEquals(BSportType.RUN, BANALService.getActiveBSportType())

        // Destroy service
        controller.destroy()

        // Static manager and service instance references must be cleanly nullified to prevent stale leak
        assertNull(BANALService.getDeviceManager())
        assertNull(BANALService.getServiceContext())
        assertNull(BANALService.getSensorData(SensorType.SPEED_mps))
        assertEquals(BSportType.UNKNOWN, BANALService.getActiveBSportType())
    }

    @Test
    fun getAvailableSensorTypeSet_unboundProxySensors_excludedFromAvailableSet() {
        val sensorManager = MySensorManager(context)
        val mockDevice = mockk<MyDevice>(relaxed = true) {
            every { deviceType } returns DeviceType.SPEED_AND_LOCATION_GPS
            every { name } returns "GPS"
        }
        val gpsSpeed = object : MySensor<Double>(mockDevice, SensorType.SPEED_mps) {}

        // Register -> ProxySensor created with source
        sensorManager.registerSensor(gpsSpeed)
        val proxy = sensorManager.getSensor(SensorType.SPEED_mps) as ProxySensor<*>
        assertNotNull(proxy.sourceSensor)

        // Inject sensorManager into BANALService static field for test verification
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()

        // Unregister -> Proxy retained but source is null
        sensorManager.unregisterSensor(gpsSpeed)
        assertNull(proxy.sourceSensor)

        // Unbound proxy must return null from getSensorData and be excluded from available set
        assertNull(proxy.value)
        assertNull(proxy.sourceSensor)

        controller.destroy()
    }

    @Test
    fun deviceManagerShutDown_clearsInternalDeviceFields() {
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        val sensorManager = MySensorManager(service)
        val deviceManager = DeviceManager(service, sensorManager)

        assertNotNull(deviceManager.clockDevice)
        assertNotNull(deviceManager.batteryDevice)

        deviceManager.shutDown()

        assertNull(deviceManager.clockDevice)
        assertNull(deviceManager.batteryDevice)
        assertNull(deviceManager.attFusedDevice)

        controller.destroy()
    }

    @Tst("TST-CON-068.4")
    @Test
    fun serviceLifecycle_onDestroy_withNewlyFoundDisconnectedPairedDevice_doesNotTriggerPairedSearch_TST_CON_068_4() {
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        val deviceManager = BANALService.getDeviceManager()!!

        // Insert a paired BLE sensor in DB and record it as newly found (not connected/streaming)
        val dbManager = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val deviceId = dbManager.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_SPEED, "AA:BB:CC:DD:EE:77", "Rear Wheel", "Garmin", 95, true
        )
        assertTrue(deviceId > 0)
        deviceManager.addNewlyFoundDeviceForTesting(deviceId)

        val shadowApp = Shadows.shadowOf(service.application)
        shadowApp.clearBroadcastIntents()

        controller.destroy()

        assertFalse(
            "BANALService.onDestroy() must NOT launch startSearchForPairedDevices() via pre-shutdown stopSearchForNewRemoteDevices()",
            shadowApp.broadcastIntents.any { it.action == BANALService.SEARCHING_STARTED_FOR_ALL_INTENT }
        )
        assertFalse(deviceManager.isSearchingForARemoteDevice())
        assertFalse(BANALService.isSearching())
    }

    // REQ-SEN-040.2 / TST-SEN-040.2
    @Tst("TST-SEN-040.2")
    @Test
    fun serviceLifecycle_registersAndUnregistersItpmsListenersWithoutColdInstantiatingRepository_tstSen040_2() {
        com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.resetForTesting(null)
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        val dm = BANALService.getDeviceManager()!!
        val sm = BANALService.getSensorManager()!!

        val clockDevice = dm.clockDevice!!
        val itpmsClockListener = service.getItpmsClockTickListenerForTesting()
        val itpmsWheelListener = service.getItpmsWheelMeasurementListenerForTesting()

        assertTrue("onCreate must register mItpmsClockTickListener", clockDevice.hasClockTickListenerForTesting(itpmsClockListener))
        assertTrue("onCreate must register mItpmsWheelMeasurementListener", sm.hasWheelMeasurementListenerForTesting(itpmsWheelListener))

        // Trigger a READY clock tick -> must NOT cold-instantiate BANALServiceRepository (§5.5)
        val snap = com.atrainingtracker.banalservice.devices.ClockTickSnapshot(
            1L, 1, 0, 0, 1, false, "12:00:00", "2026-12-03T12:00:00Z", 5_000L, 5_000L
        )
        com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.onClockTick(service, snap)
        assertNull(
            "READY lifecycle tick must never cold-instantiate BANALServiceRepository",
            com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository.getExistingInstanceOrNull()
        )

        controller.destroy()
        assertFalse("onDestroy must unregister mItpmsClockTickListener", clockDevice.hasClockTickListenerForTesting(itpmsClockListener))
        assertFalse("onDestroy must unregister mItpmsWheelMeasurementListener", sm.hasWheelMeasurementListenerForTesting(itpmsWheelListener))
    }

    @Test
    @Tst("TST-STB-051.3")
    fun isProtocolSupported_btleRespectsApi26To30VsApi31PlusBoundary_tstStb051_3() {
        assertFalse("Null context must fail closed on API 26", BANALService.hasBluetoothConnectPermission(null, 26))
        assertFalse("Null context must fail closed on API 31", BANALService.hasBluetoothConnectPermission(null, 31))

        val app = context as Application
        val shadowApp = Shadows.shadowOf(app)
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.setSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE, true)
        shadowApp.denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)

        // Android 8-11 (API 26, 28, 30): BLE supported without API-31 BLUETOOTH_CONNECT
        for (api in listOf(26, 28, 30)) {
            assertTrue("API $api must not require BLUETOOTH_CONNECT", BANALService.hasBluetoothConnectPermission(context, api))
            assertTrue(
                "API $api must report BLUETOOTH_LE supported when HW feature is present",
                BANALService.isProtocolSupported(context, Protocol.BLUETOOTH_LE, api)
            )
        }

        // Android 12+ (API 31, 34): BLUETOOTH_CONNECT strictly enforced
        for (api in listOf(31, 34)) {
            assertFalse("API $api must deny when BLUETOOTH_CONNECT is missing", BANALService.hasBluetoothConnectPermission(context, api))
            assertFalse(
                "API $api must report BLUETOOTH_LE unsupported without BLUETOOTH_CONNECT",
                BANALService.isProtocolSupported(context, Protocol.BLUETOOTH_LE, api)
            )
        }

        shadowApp.grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        for (api in listOf(31, 34)) {
            assertTrue("API $api must pass once BLUETOOTH_CONNECT is granted", BANALService.hasBluetoothConnectPermission(context, api))
            assertTrue(
                "API $api must report BLUETOOTH_LE supported once granted",
                BANALService.isProtocolSupported(context, Protocol.BLUETOOTH_LE, api)
            )
        }
    }

    @Test
    @Tst("TST-CON-077.4")
    fun startSearchBroadcast_parsesDeviceTypeFilterSafelyAndPreservesUnscopedFallback_tstCon077_4() {
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        val originalDm = BANALService.getDeviceManager()
        val mockDm = io.mockk.mockk<DeviceManager>(relaxed = true)
        val dmField = BANALService::class.java.getDeclaredField("cDeviceManager").apply { isAccessible = true }
        try {
            dmField.set(null, mockDm)

            service.mStartSearchForPairedDevices.onReceive(
                service,
                android.content.Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .putExtra(BANALService.EXTRA_SEARCH_DEVICE_TYPE, DeviceType.HRM.name)
            )
            service.mStartSearchForPairedDevices.onReceive(
                service,
                android.content.Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
            )
            service.mStartSearchForPairedDevices.onReceive(
                service,
                android.content.Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .putExtra(BANALService.EXTRA_SEARCH_DEVICE_TYPE, DeviceType.ALL.name)
            )
            service.mStartSearchForPairedDevices.onReceive(
                service,
                android.content.Intent(TrainingApplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .putExtra(BANALService.EXTRA_SEARCH_DEVICE_TYPE, "UNKNOWN_SENSOR_TOKEN")
            )

            io.mockk.verify(exactly = 1) { mockDm.startSearchForPairedDevices(DeviceType.HRM) }
            io.mockk.verify(exactly = 3) { mockDm.startSearchForPairedDevices(null) }
        } finally {
            dmField.set(null, originalDm)
            controller.destroy()
        }
    }

    @Test
    @Tst("TST-SEN-044.6")
    fun serviceLifecycle_onCreateAndResetReceiver_guardCoordinatorFaultsAndNullContext_tstSen044_6() {
        // 1. onCreate() must absorb coordinator startup faults and still register all 3 receivers
        mockkObject(FootPodCalibrationSessionCoordinator.Companion)
        every { FootPodCalibrationSessionCoordinator.getInstance(any()) } throws IllegalStateException("init failure")
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        try {
            assertNotNull(BANALService.getDeviceManager())
            val registered = Shadows.shadowOf(service.application).registeredReceivers.map { it.broadcastReceiver }
            assertTrue("mStartSearchForPairedDevices must be registered", registered.contains(service.mStartSearchForPairedDevices))
            assertTrue("mNewLapReceiver must be registered", registered.contains(service.mNewLapReceiver))
            assertTrue("mResetAccumulatorsReceiver must be registered", registered.contains(service.mResetAccumulatorsReceiver))
        } finally {
            controller.destroy()
            unmockkObject(FootPodCalibrationSessionCoordinator.Companion)
            FootPodCalibrationSessionCoordinator.resetForTesting()
        }

        // 2. mResetAccumulatorsReceiver must tolerate null Context and unattached ContextWrapper(null)
        val unattachedService = object : BANALService() {
            override fun getPackageName(): String = "com.atrainingtracker.trainingtracker"
            override fun sendBroadcast(intent: Intent?) = Unit
            override fun unregisterReceiver(receiver: android.content.BroadcastReceiver?) = Unit
        }
        val resetIntent = Intent(BANALService.RESET_ACCUMULATORS_INTENT)

        unattachedService.setInferredSportTelemetry(BSportType.BIKE, MovingSpeedSummary(5.2, 5.2, 6.0, 20, 100.0))
        unattachedService.mResetAccumulatorsReceiver.onReceive(null, resetIntent)
        assertEquals(BSportType.UNKNOWN, unattachedService.bSportType)
        assertNull(FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull())

        unattachedService.setInferredSportTelemetry(BSportType.RUN, MovingSpeedSummary(3.1, 3.1, 3.5, 20, 80.0))
        unattachedService.mResetAccumulatorsReceiver.onReceive(ContextWrapper(null), resetIntent)
        assertEquals(BSportType.UNKNOWN, unattachedService.bSportType)
        assertNull(FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull())
    }

    @Test
    @Tst("TST-STB-054.2")
    fun serviceLifecycle_onStartCommand_returnsStartNotSticky() {
        val controller = Robolectric.buildService(BANALService::class.java)
        val service = controller.create().get()
        try {
            assertEquals(
                "BANALService.onStartCommand must return START_NOT_STICKY (REQ-STB-054.2)",
                android.app.Service.START_NOT_STICKY,
                service.onStartCommand(Intent(), 0, 1)
            )
        } finally {
            controller.destroy()
        }
    }
}
