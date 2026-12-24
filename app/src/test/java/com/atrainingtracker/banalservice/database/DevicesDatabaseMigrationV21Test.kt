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
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.RawDeviceDataProvider
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DevicesDatabaseMigrationV21Test {

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        DevicesDatabaseManager.resetForTesting()
        DeviceDataRepository.resetForTesting(null)
        PolarOfflineCapabilityStore.resetForTesting()
        PolarOfflineGattCoordinator.resetForTesting()
    }

    @After
    fun tearDown() {
        PolarOfflineGattCoordinator.resetForTesting()
        PolarOfflineCapabilityStore.resetForTesting()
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

    private fun createV20DevicesTable(db: SQLiteDatabase) {
        db.execSQL(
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
                ${DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE} int DEFAULT 1,
                ${DevicesDbHelper.CRANK_LENGTH_MM} real DEFAULT NULL
            )
            """.trimIndent()
        )
    }

    @Test
    @Tst("TST-SET-155.1")
    fun devicesDbV20ToV21_onUpgradeMatchesFreshOnCreate_backfillsVerityOnlyAndPreservesOptOut() {
        assertEquals(21, DevicesDbHelper.DB_VERSION)
        assertEquals(21, DatabaseSchemaRegistry.getMaxSupportedVersion(DevicesDbHelper.DB_NAME))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(DevicesDbHelper.DB_NAME, 21))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(DevicesDbHelper.DB_NAME, 22))

        val helper = DevicesDbHelper(context)
        val freshDb = SQLiteDatabase.create(null)
        helper.onCreate(freshDb)

        val upgradedDb = SQLiteDatabase.create(null)
        createV20DevicesTable(upgradedDb)

        val renamedVerityMac = "AA:BB:CC:DD:EE:12"
        PolarOfflineCapabilityStore.recordDisMetadata(
            context, renamedVerityMac, modelNumber = "Verity Sense", serialNumber = "AA11BB22"
        )

        fun insertRow(protocol: Protocol, type: DeviceType, name: String, mfr: String, mac: String?): Long =
            upgradedDb.insert(
                DevicesDbHelper.DEVICES,
                null,
                ContentValues().apply {
                    put(DevicesDbHelper.PROTOCOL, protocol.name)
                    put(DevicesDbHelper.DEVICE_TYPE, type.name)
                    put(DevicesDbHelper.PAIRED, 1)
                    put(DevicesDbHelper.NAME, name)
                    put(DevicesDbHelper.MANUFACTURER_NAME, mfr)
                    if (mac != null) put(DevicesDbHelper.BT_ADDRESS, mac)
                }
            )

        val verityId = insertRow(Protocol.BLUETOOTH_LE, DeviceType.HRM, "Polar Sense 1234ABCD", "Polar Electro", "AA:BB:CC:DD:EE:11")
        val renamedVerityId = insertRow(Protocol.BLUETOOTH_LE, DeviceType.HRM, "Armband", "", renamedVerityMac)
        val h10Id = insertRow(Protocol.BLUETOOTH_LE, DeviceType.HRM, "Polar H10 99887766", "Polar Electro", "AA:BB:CC:DD:EE:13")
        val garminId = insertRow(Protocol.BLUETOOTH_LE, DeviceType.HRM, "Garmin HRM-Pro", "Garmin", "AA:BB:CC:DD:EE:14")
        val powerId = insertRow(Protocol.BLUETOOTH_LE, DeviceType.BIKE_POWER, "Assioma Duo", "Favero", "AA:BB:CC:DD:EE:15")

        helper.onUpgrade(upgradedDb, 20, DevicesDbHelper.DB_VERSION)

        assertEquals(
            readTableColumns(freshDb, DevicesDbHelper.DEVICES),
            readTableColumns(upgradedDb, DevicesDbHelper.DEVICES)
        )
        assertTrue("Named Verity Sense must backfill to 1", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, verityId))
        assertTrue("DIS-confirmed renamed Verity Sense must backfill to 1", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, renamedVerityId))
        assertFalse("Polar H10 must stay 0", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, h10Id))
        assertFalse("Non-Polar HRM must stay 0", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, garminId))
        assertFalse("Bike power sensor must stay 0", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, powerId))

        // Explicit user opt-out must survive idempotent re-upgrade
        assertTrue(DevicesDatabaseMigrationV21Helper.setPolarPpiEnabled(upgradedDb, verityId, false))
        helper.onUpgrade(upgradedDb, 20, DevicesDbHelper.DB_VERSION)
        assertFalse("Repeated onUpgrade must never overwrite explicit user 0 opt-out", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(upgradedDb, verityId))

        freshDb.close()
        upgradedDb.close()
    }

    @Test
    @Tst("TST-SET-155.1")
    fun freshBleInsertDefaults_rawProviderSingleVsBatchSymmetry_andMockedContextFallback() = runTest {
        val dbManager = DevicesDatabaseManager.getInstance(context)
        val verityId = dbManager.insertNewBluetoothDeviceIntoDB(
            DeviceType.HRM, "AA:BB:CC:DD:EE:21", "Polar Sense CAFE1234", "Polar Electro", 90, true
        )
        val h10Id = dbManager.insertNewBluetoothDeviceIntoDB(
            DeviceType.HRM, "AA:BB:CC:DD:EE:22", "Polar H10 11223344", "Polar Electro", 90, true
        )
        val garminId = dbManager.insertNewBluetoothDeviceIntoDB(
            DeviceType.HRM, "AA:BB:CC:DD:EE:23", "Garmin HRM-Pro", "Garmin", 90, true
        )

        assertTrue("Fresh BLE Verity Sense insert must default polarPpiEnabled = true", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(dbManager, verityId))
        assertFalse("Fresh BLE Polar H10 insert must default polarPpiEnabled = false", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(dbManager, h10Id))
        assertFalse("Fresh BLE non-Polar HRM insert must default polarPpiEnabled = false", DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(dbManager, garminId))

        val provider = RawDeviceDataProvider(
            dbManager,
            EquipmentDbHelper.getInstance(context),
            EquipmentAndSportTypeDiscoveryManager.getInstance(context)
        )
        val snapshot = provider.createBatchSnapshot()
        val singleRaw = dbManager.getDeviceCursor(verityId)!!.use { c -> assertTrue(c.moveToFirst()); provider.getDeviceData(c, null) }
        val batchRaw = dbManager.getDeviceCursor(verityId)!!.use { c -> assertTrue(c.moveToFirst()); provider.getDeviceData(c, snapshot) }
        assertTrue(singleRaw.polarPpiEnabled)
        assertEquals(singleRaw.polarPpiEnabled, batchRaw.polarPpiEnabled)

        val repo = DeviceDataRepository(context, Dispatchers.Unconfined, Dispatchers.Unconfined)
        repo.loadAllDevices()
        assertTrue(repo.getDeviceSnapshotById(verityId)!!.polarPpiEnabled)
        repo.updateDevice(repo.getDeviceSnapshotById(verityId)!!.copy(polarPpiEnabled = false))
        assertFalse(DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(dbManager, verityId))
        assertFalse(repo.getDeviceSnapshotById(verityId)!!.polarPpiEnabled)
        repo.cancelScopeForTesting()

        // Plain-JVM throwing Context safety fallback (Gate 3 Note 2)
        val throwingContext = mockk<Context>()
        every { throwingContext.getSharedPreferences(any(), any()) } throws RuntimeException("Unmocked SharedPreferences")
        every { throwingContext.applicationContext } returns throwingContext
        val memDb = SQLiteDatabase.create(null)
        createV20DevicesTable(memDb)
        val memVerityId = memDb.insert(
            DevicesDbHelper.DEVICES, null,
            ContentValues().apply {
                put(DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name)
                put(DevicesDbHelper.DEVICE_TYPE, DeviceType.HRM.name)
                put(DevicesDbHelper.PAIRED, 1)
                put(DevicesDbHelper.NAME, "Polar Verity Sense ABCD1234")
                put(DevicesDbHelper.MANUFACTURER_NAME, "Polar Electro")
                put(DevicesDbHelper.BT_ADDRESS, "AA:BB:CC:DD:EE:29")
            }
        )
        DevicesDatabaseMigrationV21Helper.migrateAddPolarPpiEnabled(memDb, throwingContext)
        assertTrue(DevicesDatabaseMigrationV21Helper.isPolarPpiEnabled(memDb, memVerityId))
        memDb.close()
    }
}
