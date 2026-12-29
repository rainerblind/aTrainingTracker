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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.RawDeviceDataProvider
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DevicesDatabaseMigrationV20Test {

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        DevicesDatabaseManager.resetForTesting()
        DeviceDataRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        DeviceDataRepository.resetForTesting(null)
        DevicesDatabaseManager.resetForTesting()
    }

    private fun readTableColumns(db: SQLiteDatabase, table: String): List<String> {
        val cols = mutableListOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) cols += c.getString(1)
        }
        return cols
    }

    @Test
    @Tst("TST-CON-084.3")
    fun devicesDbV19ToV20_onUpgradeMatchesFreshOnCreate_andSchemaRegistryParity() {
        assertTrue(DevicesDbHelper.DB_VERSION >= 20)
        assertEquals(DevicesDbHelper.DB_VERSION, DatabaseSchemaRegistry.getMaxSupportedVersion(DevicesDbHelper.DB_NAME))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(DevicesDbHelper.DB_NAME, DevicesDbHelper.DB_VERSION + 1))

        val helper = DevicesDbHelper(context)
        val freshDb = SQLiteDatabase.create(null)
        helper.onCreate(freshDb)

        val upgradedDb = SQLiteDatabase.create(null)
        upgradedDb.execSQL(
            """
            CREATE TABLE ${DevicesDbHelper.DEVICES} (
                ${DevicesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${DevicesDbHelper.PROTOCOL} text,
                ${DevicesDbHelper.ANT_DEVICE_NUMBER} int,
                ${DevicesDbHelper.BT_ADDRESS} text,
                ${DevicesDbHelper.DEVICE_TYPE} text,
                ${DevicesDbHelper.PAIRED} int,
                ${DevicesDbHelper.NAME} text,
                ${DevicesDbHelper.MANUFACTURER_NAME} text,
                ${DevicesDbHelper.CALIBRATION_FACTOR} real,
                ${DevicesDbHelper.LAST_ACTIVE} text,
                ${DevicesDbHelper.LAST_BATTERY_PERCENTAGE} int,
                ${DevicesDbHelper.BASELINE_CIRCUMFERENCE} real DEFAULT 0.0,
                ${DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING} int DEFAULT 1,
                ${DevicesDbHelper.POLAR_LIVE_IMU_ENABLED} int DEFAULT 0,
                ${DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE} int DEFAULT 1
            )
            """.trimIndent()
        )
        val rowId = upgradedDb.insert(
            DevicesDbHelper.DEVICES,
            null,
            ContentValues().apply {
                put(DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name)
                put(DevicesDbHelper.DEVICE_TYPE, DeviceType.BIKE_POWER.name)
                put(DevicesDbHelper.PAIRED, 1)
                put(DevicesDbHelper.NAME, "Assioma Duo")
            }
        )

        helper.onUpgrade(upgradedDb, 19, DevicesDbHelper.DB_VERSION)
        // Idempotent second invocation
        helper.onUpgrade(upgradedDb, 19, DevicesDbHelper.DB_VERSION)

        assertEquals(
            readTableColumns(freshDb, DevicesDbHelper.DEVICES),
            readTableColumns(upgradedDb, DevicesDbHelper.DEVICES)
        )
        assertNull(DevicesDatabaseMigrationV20Helper.getCrankLengthMm(upgradedDb, rowId))
        assertTrue(DevicesDatabaseMigrationV20Helper.setCrankLengthMm(upgradedDb, rowId, 172.5))
        assertEquals(172.5, DevicesDatabaseMigrationV20Helper.getCrankLengthMm(upgradedDb, rowId)!!, 1e-6)
        assertFalse(DevicesDatabaseMigrationV20Helper.setCrankLengthMm(upgradedDb, rowId, 172.3))
        assertFalse(DevicesDatabaseMigrationV20Helper.setCrankLengthMm(upgradedDb, rowId, 250.0))

        freshDb.close()
        upgradedDb.close()
    }

    @Test
    @Tst("TST-CON-084.3")
    fun rawDeviceDataProviderSingleVsBatch_andRepositorySaveNonClobber_preserveCrankLengthMm() = runTest {
        val dbManager = DevicesDatabaseManager.getInstance(context)
        val devId = dbManager.insertNewBluetoothDeviceIntoDB(
            DeviceType.BIKE_POWER,
            "AA:BB:CC:DD:EE:99",
            "Assioma Duo",
            "Favero",
            85,
            true
        )
        assertTrue(DevicesDatabaseMigrationV20Helper.setCrankLengthMm(dbManager, devId, 172.5))

        val provider = RawDeviceDataProvider(
            dbManager,
            EquipmentDbHelper.getInstance(context),
            EquipmentAndSportTypeDiscoveryManager.getInstance(context)
        )
        val snapshot = provider.createBatchSnapshot()
        val singleRaw = dbManager.getDeviceCursor(devId)!!.use { c ->
            assertTrue(c.moveToFirst())
            provider.getDeviceData(c, null)
        }
        val batchRaw = dbManager.getDeviceCursor(devId)!!.use { c ->
            assertTrue(c.moveToFirst())
            provider.getDeviceData(c, snapshot)
        }
        assertEquals(172.5, singleRaw.crankLengthMm!!, 1e-6)
        assertEquals(singleRaw.crankLengthMm, batchRaw.crankLengthMm)

        // DeviceDataRepository.updateCrankLengthMm + updateDevice() non-clobber check
        val repo = DeviceDataRepository(context, Dispatchers.Unconfined, Dispatchers.Unconfined)
        repo.loadAllDevices()
        assertTrue(repo.updateCrankLengthMm(devId, 175.0))
        assertEquals(175.0, repo.getDeviceSnapshotById(devId)!!.crankLengthMm!!, 1e-6)

        // Stale caller saving device rename with old crankLengthMm=172.5 MUST NOT revert 175.0
        val staleDraft = repo.getDeviceSnapshotById(devId)!!.copy(deviceName = "Assioma Renamed", crankLengthMm = 172.5)
        repo.updateDevice(staleDraft)
        assertEquals(175.0, DevicesDatabaseMigrationV20Helper.getCrankLengthMm(dbManager, devId)!!, 1e-6)
        assertEquals(175.0, repo.getDeviceSnapshotById(devId)!!.crankLengthMm!!, 1e-6)
        repo.cancelScopeForTesting()
    }
}
