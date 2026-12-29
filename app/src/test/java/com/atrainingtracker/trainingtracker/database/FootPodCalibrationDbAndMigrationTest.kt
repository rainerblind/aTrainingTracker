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

package com.atrainingtracker.trainingtracker.database

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration (`Rule 64`), schema parity, per-shoe precedence with sensor fallback, PK-conflict-safe
 * duplicate-shoe merge, cascade delete, and [FootPodCalibrationSessionCoordinator] verification
 * (`REQ-SEN-044.3`, `TST-SEN-044.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FootPodCalibrationDbAndMigrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAll()
    }

    @After
    fun tearDown() {
        resetAll()
    }

    private fun resetAll() {
        FootPodCalibrationSessionCoordinator.resetForTesting()
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        listOf(
            DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME
        ).forEach { context.deleteDatabase(it) }
    }

    private fun readTableColumns(db: SQLiteDatabase, table: String): Map<String, String> {
        val cols = LinkedHashMap<String, String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            val typeIdx = c.getColumnIndexOrThrow("type")
            while (c.moveToNext()) {
                cols[c.getString(nameIdx)] = c.getString(typeIdx) ?: ""
            }
        }
        return cols
    }

    private fun readTablesAndIndexes(db: SQLiteDatabase): Set<String> {
        val out = LinkedHashSet<String>()
        db.rawQuery(
            "SELECT type || ':' || name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(c.getString(0))
            }
        }
        return out
    }

    @Test
    @Tst("TST-SEN-044.3")
    fun devicesDbV18ToV19_andEquipmentDbV6ToV7_matchFreshOnCreateParity_andSchemaRegistry() {
        // 1. DatabaseSchemaRegistry parity
        assertTrue(DevicesDatabaseManager.DevicesDbHelper.DB_VERSION >= 19)
        assertEquals(
            DevicesDatabaseManager.DevicesDbHelper.DB_VERSION,
            DatabaseSchemaRegistry.getMaxSupportedVersion(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
        )
        assertFalse(
            DatabaseSchemaRegistry.isVersionSupported(
                DevicesDatabaseManager.DevicesDbHelper.DB_NAME,
                DevicesDatabaseManager.DevicesDbHelper.DB_VERSION + 1
            )
        )

        assertEquals(7, EquipmentDbHelper.DB_VERSION)
        assertEquals(7, DatabaseSchemaRegistry.getMaxSupportedVersion(EquipmentDbHelper.DB_NAME))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(EquipmentDbHelper.DB_NAME, 8))

        // 2. Devices.db v18 -> v19 onCreate vs onUpgrade schema parity (Rule 64)
        val devHelper = DevicesDatabaseManager.DevicesDbHelper(context)
        val freshDevDb = SQLiteDatabase.create(null)
        devHelper.onCreate(freshDevDb)

        val upgradedDevDb = SQLiteDatabase.create(null)
        upgradedDevDb.execSQL(
            """
            CREATE TABLE ${DevicesDatabaseManager.DevicesDbHelper.DEVICES} (
                ${DevicesDatabaseManager.DevicesDbHelper.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${DevicesDatabaseManager.DevicesDbHelper.PROTOCOL} text,
                ${DevicesDatabaseManager.DevicesDbHelper.ANT_DEVICE_NUMBER} int,
                ${DevicesDatabaseManager.DevicesDbHelper.BT_ADDRESS} text,
                ${DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE} text,
                ${DevicesDatabaseManager.DevicesDbHelper.PAIRED} int,
                ${DevicesDatabaseManager.DevicesDbHelper.NAME} text,
                ${DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME} text,
                ${DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR} real,
                ${DevicesDatabaseManager.DevicesDbHelper.LAST_ACTIVE} text,
                ${DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE} int,
                ${DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE} real DEFAULT 0.0,
                ${DevicesDatabaseManager.DevicesDbHelper.POLAR_H10_OFFLINE_RECORDING} int DEFAULT 1,
                ${DevicesDatabaseManager.DevicesDbHelper.POLAR_LIVE_IMU_ENABLED} int DEFAULT 0
            )
            """.trimIndent()
        )
        val podRowId = upgradedDevDb.insert(
            DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            null,
            ContentValues().apply {
                put(DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name)
                put(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, DeviceType.RUN_SPEED.name)
                put(DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
                put(DevicesDatabaseManager.DevicesDbHelper.NAME, "Stryd Legacy")
                put(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR, 1.02)
            }
        )
        val targetDevicesVersion = DevicesDatabaseManager.DevicesDbHelper.DB_VERSION
        devHelper.onUpgrade(upgradedDevDb, 18, targetDevicesVersion)
        // Idempotent second invocation
        devHelper.onUpgrade(upgradedDevDb, 18, targetDevicesVersion)

        assertEquals(
            readTableColumns(freshDevDb, DevicesDatabaseManager.DevicesDbHelper.DEVICES),
            readTableColumns(upgradedDevDb, DevicesDatabaseManager.DevicesDbHelper.DEVICES)
        )
        upgradedDevDb.rawQuery(
            "SELECT ${DevicesDatabaseManager.DevicesDbHelper.FOOT_POD_AUTO_CALIBRATE} FROM ${DevicesDatabaseManager.DevicesDbHelper.DEVICES} WHERE _id = ?",
            arrayOf(podRowId.toString())
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
        freshDevDb.close()
        upgradedDevDb.close()

        // 3. Equipment.db v6 -> v7 onCreate vs onUpgrade schema parity (Rule 64)
        val eqHelper = EquipmentDbHelper(context)
        val freshEqDb = SQLiteDatabase.create(null)
        eqHelper.onCreate(freshEqDb)

        val upgradedEqDb = SQLiteDatabase.create(null)
        upgradedEqDb.execSQL("CREATE TABLE ${EquipmentDbHelper.EQUIPMENT} (_id INTEGER PRIMARY KEY AUTOINCREMENT, ${EquipmentDbHelper.NAME} text, ${EquipmentDbHelper.SPORT_TYPE} text, ${EquipmentDbHelper.FRAME_TYPE} int, ${EquipmentDbHelper.STRAVA_NAME} text, ${EquipmentDbHelper.STRAVA_ID} text, ${EquipmentDbHelper.RETIRED} integer DEFAULT 0)")
        upgradedEqDb.execSQL("CREATE TABLE ${EquipmentDbHelper.LINKS} (_id INTEGER PRIMARY KEY AUTOINCREMENT, ${EquipmentDbHelper.EQUIPMENT_ID} int, ${EquipmentDbHelper.ANT_DEVICE_ID} int, ${EquipmentDbHelper.WHEEL_POSITION} text DEFAULT 'UNSPECIFIED')")
        upgradedEqDb.execSQL("CREATE TABLE ${EquipmentDbHelper.TABLE_WHEEL_CIRCUMFERENCE_HISTORY} (_id INTEGER PRIMARY KEY AUTOINCREMENT, ${EquipmentDbHelper.C_HISTORY_EQUIPMENT_ID} int not null, ${EquipmentDbHelper.C_HISTORY_TIMESTAMP} int not null, ${EquipmentDbHelper.C_HISTORY_WHEEL_POSITION} text not null, ${EquipmentDbHelper.C_HISTORY_CIRCUMFERENCE_MM} int not null, ${EquipmentDbHelper.C_HISTORY_SOURCE} text)")
        upgradedEqDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ${EquipmentDbHelper.INDEX_LINKS_EQUIPMENT_DEVICE} ON ${EquipmentDbHelper.LINKS} (${EquipmentDbHelper.EQUIPMENT_ID}, ${EquipmentDbHelper.ANT_DEVICE_ID})")
        upgradedEqDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ${EquipmentDbHelper.INDEX_EQUIPMENT_STRAVA_ID_UNIQUE} ON ${EquipmentDbHelper.EQUIPMENT} (${EquipmentDbHelper.STRAVA_ID}) WHERE ${EquipmentDbHelper.STRAVA_ID} IS NOT NULL AND ${EquipmentDbHelper.STRAVA_ID} != ''")
        eqHelper.onUpgrade(upgradedEqDb, 6, 7)
        eqHelper.onUpgrade(upgradedEqDb, 6, 7)

        assertEquals(readTablesAndIndexes(freshEqDb), readTablesAndIndexes(upgradedEqDb))
        assertEquals(
            readTableColumns(freshEqDb, FootPodCalibrationStore.TABLE_FACTORS),
            readTableColumns(upgradedEqDb, FootPodCalibrationStore.TABLE_FACTORS)
        )
        assertEquals(
            readTableColumns(freshEqDb, FootPodCalibrationStore.TABLE_HISTORY),
            readTableColumns(upgradedEqDb, FootPodCalibrationStore.TABLE_HISTORY)
        )
        freshEqDb.close()
        upgradedEqDb.close()
    }

    @Test
    @Tst("TST-SEN-044.3")
    fun perShoePrecedence_multiShoeFallback_retiredShoeExclusion_andCoordinatorBroadcasts() {
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val coordinator = FootPodCalibrationSessionCoordinator.getInstance(context)

        val broadcasts = mutableListOf<Pair<Long, Double>>()
        coordinator.broadcastDispatcher = { _, intent: Intent ->
            if (intent.action == BANALService.CALIBRATION_FACTOR_CHANGED) {
                broadcasts.add(
                    intent.getLongExtra(BANALService.DEVICE_ID, -1L) to
                        intent.getDoubleExtra(BANALService.CALIBRATION_FACTOR, Double.NaN)
                )
            }
        }

        val podId = devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:02:01", "Stryd Multi", "Stryd", 90, true
        )
        devicesDb.setCalibrationFactor(podId, 0.985)

        // Case 1: 0 shoes linked -> sensor fallback 0.985
        val scope0 = coordinator.syncFactorForDeviceNow(podId)!!
        assertNull(scope0.equipmentId)
        assertEquals(0.985, scope0.effectiveFactor, 1e-6)
        assertEquals(0.985, broadcasts.last().second, 1e-6)

        // Case 2: 1 active running shoe linked with shoe-specific factor 1.032 -> overrides fallback
        val shoeA = equipRepo.addEquipment("Pegasus 41", 0, listOf(podId))
        equipRepo.recordFootPodCalibration(
            deviceId = podId,
            equipmentId = shoeA,
            calibrationFactor = 1.032,
            timestampMs = 1_760_000_000_000L,
            source = FootPodCalibrationSource.ONLINE_GNSS,
            workoutId = null,
            qualifiedDistanceMeters = 600.0,
            updateActiveFactor = true
        )
        val scope1 = coordinator.syncFactorForDeviceNow(podId)!!
        assertEquals(shoeA, scope1.equipmentId)
        assertEquals(1.032, scope1.effectiveFactor, 1e-6)
        assertEquals(1.032, broadcasts.last().second, 1e-6)

        // Case 3: 2 active running shoes linked -> ambiguous multi-shoe falls back to sensor factor 0.985
        val shoeB = equipRepo.addEquipment("Vaporfly 3", 0, listOf(podId))
        equipRepo.recordFootPodCalibration(
            deviceId = podId,
            equipmentId = shoeB,
            calibrationFactor = 1.055,
            timestampMs = 1_760_100_000_000L,
            source = FootPodCalibrationSource.POST_WORKOUT_ERTS,
            workoutId = 7L,
            qualifiedDistanceMeters = 3200.0,
            updateActiveFactor = true
        )
        val scope2 = coordinator.syncFactorForDeviceNow(podId)!!
        assertNull("Multi-shoe ambiguity must fall back to sensor factor", scope2.equipmentId)
        assertEquals(0.985, scope2.effectiveFactor, 1e-6)
        assertEquals(0.985, broadcasts.last().second, 1e-6)

        // Case 4: Retire Shoe A -> Shoe B is now the unique non-retired running shoe -> 1.055!
        equipRepo.setEquipmentRetired(shoeA, true)
        val scope3 = coordinator.syncFactorForDeviceNow(podId)!!
        assertEquals(shoeB, scope3.equipmentId)
        assertEquals(1.055, scope3.effectiveFactor, 1e-6)
        assertEquals(1.055, broadcasts.last().second, 1e-6)

        // Case 5: Deleting Shoe B cascades its shoe factor and history cleanly
        equipRepo.deleteEquipment(shoeB)
        assertNull(equipRepo.getFootPodShoeCalibrationFactor(podId, shoeB))
        assertTrue(equipRepo.getFootPodCalibrationHistoryForEquipment(shoeB).isEmpty())
    }

    @Test
    @Tst("TST-SEN-044.3")
    fun duplicateShoeMerge_pkConflictSafeKeepsNewestFactorAndPreservesHistory() {
        val db = SQLiteDatabase.create(null)
        try {
            FootPodCalibrationStore.createSchema(db)
            val deviceId = 99L
            val canonicalShoeId = 10L
            val duplicateShoeId = 20L

            // Older factor on canonical shoe (t=1000, k=1.010), newer factor on duplicate shoe (t=2000, k=1.040)
            FootPodCalibrationStore.upsertShoeCalibrationFactor(
                db, deviceId, canonicalShoeId, 1.010, 1000L, FootPodCalibrationSource.ONLINE_GNSS
            )
            FootPodCalibrationStore.insertHistory(
                db, deviceId, canonicalShoeId, 1000L, 1.010, FootPodCalibrationSource.ONLINE_GNSS, 1L, 500.0
            )
            FootPodCalibrationStore.upsertShoeCalibrationFactor(
                db, deviceId, duplicateShoeId, 1.040, 2000L, FootPodCalibrationSource.POST_WORKOUT_ERTS
            )
            FootPodCalibrationStore.insertHistory(
                db, deviceId, duplicateShoeId, 2000L, 1.040, FootPodCalibrationSource.POST_WORKOUT_ERTS, 2L, 3000.0
            )

            // PK-conflict-safe merge must NOT throw SQLiteConstraintException and MUST keep newest row (1.040 @ 2000)
            FootPodCalibrationStore.migrateForDuplicateEquipment(db, canonicalShoeId, duplicateShoeId)

            val merged = FootPodCalibrationStore.getShoeCalibrationFactor(db, deviceId, canonicalShoeId)
            assertNotNull(merged)
            assertEquals(1.040, merged!!.calibrationFactor, 1e-6)
            assertEquals(2000L, merged.updatedAtMs)
            assertNull(FootPodCalibrationStore.getShoeCalibrationFactor(db, deviceId, duplicateShoeId))

            val history = FootPodCalibrationStore.getHistoryForEquipment(db, canonicalShoeId)
            assertEquals(2, history.size)
            assertEquals(listOf(1000L, 2000L), history.map { it.timestampMs })
            assertTrue(FootPodCalibrationStore.getHistoryForEquipment(db, duplicateShoeId).isEmpty())
        } finally {
            db.close()
        }
    }
}
