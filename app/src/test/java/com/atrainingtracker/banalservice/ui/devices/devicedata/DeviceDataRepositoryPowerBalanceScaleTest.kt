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

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.BlePowerBalanceScaleMode
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Verifies [DeviceDataRepository.updateDevice] fresh-DB read-modify-write for BLE pedal power
 * balance scaling bits `16..17`, `_allDevices` cache coherence preserving concurrent `0x2A65`
 * hardware bits `0..15`, package-scoped broadcast dispatch, and downward-safe cache sync from
 * [BikePowerSensorsHelper.notifyPowerBalanceScalePersisted] (`REQ-CON-084.3`, `TST-CON-085.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceDataRepositoryPowerBalanceScaleTest {

    private lateinit var application: Application
    private lateinit var db: DevicesDatabaseManager
    private lateinit var repository: DeviceDataRepository

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
        db = DevicesDatabaseManager.getInstance(application)
        repository = DeviceDataRepository(
            application = application,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )
    }

    @After
    fun tearDown() {
        repository.cancelScopeForTesting()
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
    }

    @Test
    @Tst("TST-CON-085.3")
    fun updateDevice_mergesFreshDbFlagsRebuildsAllDevicesCacheAndBroadcastsScaleChange_tstCon085_3() = runBlocking {
        val deviceId = db.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_POWER,
            "AA:BB:CC:DD:EE:73",
            "ZW73-59847",
            "Sensitivus",
            85,
            true
        )
        val initialFlags = BikePowerSensorsHelper.withPowerBalanceScaleMode(
            BikePowerSensorsHelper.addPowerBalanceFlag(0),
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
        )
        db.putBikePowerSensorFlags(deviceId, initialFlags)
        repository.loadAllDevices()

        val snapshot = repository.getDeviceSnapshotById(deviceId)
        assertNotNull(snapshot)
        assertEquals(
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT,
            snapshot!!.powerFeatures?.powerBalanceScaleMode
        )

        // Simulate concurrent 0x2A65 feature discovery writing ATT-6077 bits 13 & 14 while EditDeviceDialog is open
        val concurrentHwFlags = BikePowerSensorsHelper.addCrankLengthAdjustmentFlag(
            BikePowerSensorsHelper.addOffsetCompensationFlag(initialFlags)
        )
        db.putBikePowerSensorFlags(deviceId, concurrentHwFlags)

        // Save user opt-out (USER_OPTED_OUT_HALF_PERCENT) from pre-discovery UI snapshot
        val edited = snapshot.copy(
            powerFeatures = snapshot.powerFeatures!!.copy(
                powerBalanceScaleMode = BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT
            )
        )
        repository.updateDevice(edited)

        // 1. Persisted DB flags retain concurrent bits 13 & 14 AND store USER_OPTED_OUT_HALF_PERCENT (1) in bits 16..17
        val persistedFlags = db.getBikePowerSensorFlags(deviceId)
        assertEquals(
            BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT,
            BikePowerSensorsHelper.getPowerBalanceScaleMode(persistedFlags)
        )
        assertTrue(BikePowerSensorsHelper.isPowerBalanceSupported(persistedFlags))
        assertTrue(BikePowerSensorsHelper.isOffsetCompensationSupported(persistedFlags))
        assertTrue(BikePowerSensorsHelper.isCrankLengthAdjustmentSupported(persistedFlags))

        // 2. _allDevices cache is coherent: powerFeaturesFlags AND powerFeatures reflect mergedFlags
        val cached = repository.getDeviceSnapshotById(deviceId)!!
        assertEquals(persistedFlags, cached.powerFeaturesFlags)
        assertEquals(BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT, cached.powerFeatures?.powerBalanceScaleMode)
        assertTrue(cached.powerFeatures?.offsetCompensationSupported == true)
        assertTrue(cached.powerFeatures?.crankLengthAdjustmentSupported == true)

        // 3. Package-scoped local broadcast dispatched with DEVICE_ID and storageCode
        val scaleBroadcast = Shadows.shadowOf(application).broadcastIntents.lastOrNull {
            it.action == BikePowerSensorsHelper.ACTION_POWER_BALANCE_SCALE_CHANGED
        }
        assertNotNull("Expected ACTION_POWER_BALANCE_SCALE_CHANGED broadcast", scaleBroadcast)
        assertEquals(application.packageName, scaleBroadcast!!.`package`)
        assertEquals(deviceId, scaleBroadcast.getLongExtra(BANALService.DEVICE_ID, -1L))
        assertEquals(
            BlePowerBalanceScaleMode.USER_OPTED_OUT_HALF_PERCENT.storageCode,
            scaleBroadcast.getIntExtra(BikePowerSensorsHelper.EXTRA_POWER_BALANCE_SCALE_MODE, -1)
        )
    }

    @Test
    @Tst("TST-CON-085.3")
    fun autoPersistedScaleListener_updatesExistingCacheWithoutColdCreatingSingleton_tstCon085_3() = runBlocking {
        val deviceId = db.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_POWER,
            "AA:BB:CC:DD:EE:74",
            "Legacy Power",
            null,
            90,
            true
        )
        val initialFlags = BikePowerSensorsHelper.addPowerBalanceFlag(0)
        db.putBikePowerSensorFlags(deviceId, initialFlags)
        repository.loadAllDevices()

        val autoCorrectedFlags = BikePowerSensorsHelper.withPowerBalanceScaleMode(
            initialFlags,
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT
        )

        // 1. When singleton INSTANCE is null, listener is a safe no-op (zero cold-create)
        DeviceDataRepository.resetForTesting(null)
        BikePowerSensorsHelper.notifyPowerBalanceScalePersisted(deviceId, autoCorrectedFlags)
        assertEquals(
            BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT,
            repository.getDeviceSnapshotById(deviceId)!!.powerFeatures?.powerBalanceScaleMode
        )

        // 2. When singleton INSTANCE is active, listener updates both powerFeaturesFlags and powerFeatures atomically
        DeviceDataRepository.resetForTesting(repository)
        BikePowerSensorsHelper.notifyPowerBalanceScalePersisted(deviceId, autoCorrectedFlags)
        val synced = repository.getDeviceSnapshotById(deviceId)!!
        assertEquals(autoCorrectedFlags, synced.powerFeaturesFlags)
        assertEquals(
            BlePowerBalanceScaleMode.AUTO_CORRECTED_ONE_PERCENT,
            synced.powerFeatures?.powerBalanceScaleMode
        )
    }
}
