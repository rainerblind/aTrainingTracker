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

package com.atrainingtracker.banalservice.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real-SQLite Robolectric verification for `Devices.db` `v3 -> v18` clean upgrade (`Rule 64`
 * schema parity, null-guarded ANT+ device types, NUL-byte sanitization, legacy table drop),
 * `try-with-resources` cursor hygiene in `getAllDevicesForCache()` / `isPaired()`, and
 * transactional `deleteDevice()` cascade (`REQ-SET-147.4`, `TST-SET-147.4`, `ATT-10115`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicesDatabaseManagerMigrationV3Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
    }

    @After
    fun tearDown() {
        unmockkAll()
        DevicesDatabaseManager.resetForTesting()
    }

    @Test
    @Tst("TST-SET-147.4")
    fun testOnUpgradeV3ToV18_migratesValidRowsSanitizesNulSkipsUnknownAndMatchesFreshOnCreateParity() {
        val helper = DevicesDatabaseManager.DevicesDbHelper(context)

        // 1. Capture fresh onCreate(db) schema for Rule 64 parity comparison
        val freshDb = SQLiteDatabase.create(null)
        helper.onCreate(freshDb)
        val freshSchema = readAllTablesAndColumns(freshDb)
        freshDb.close()

        // 2. Build a real legacy v3 database with Devices table
        val legacyDb = SQLiteDatabase.create(null)
        legacyDb.execSQL(
            """
            CREATE TABLE Devices (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                deviceType INTEGER,
                antDeviceNumber INTEGER,
                paired INTEGER,
                name TEXT,
                manufacturerID INTEGER,
                lastBatteryStatus INTEGER,
                calibrationFactor REAL,
                lastActive TEXT
            )
            """.trimIndent()
        )
        // Valid ANT+ HRM (0x78) with NUL-byte contaminated name
        legacyDb.insert("Devices", null, ContentValues().apply {
            put("deviceType", 0x78)
            put("antDeviceNumber", 12345)
            put("paired", 1)
            put("name", "Garmin HRM\u0000\u0000")
            put("manufacturerID", 1)
            put("lastBatteryStatus", 1)
            put("calibrationFactor", 1.0)
            put("lastActive", "2020-01-01")
        })
        // Valid ANT+ Bike Power (0x0B)
        legacyDb.insert("Devices", null, ContentValues().apply {
            put("deviceType", 0x0B)
            put("antDeviceNumber", 54321)
            put("paired", 1)
            put("name", "Stages PM")
            put("manufacturerID", 69)
            put("lastBatteryStatus", 2)
            put("calibrationFactor", 2.105)
            put("lastActive", "2020-01-02")
        })
        // Invalid/unknown ANT+ deviceType byte (0xFF) -> must be skipped safely without NPE
        legacyDb.insert("Devices", null, ContentValues().apply {
            put("deviceType", 0xFF)
            put("antDeviceNumber", 99999)
            put("paired", 1)
            put("name", "Corrupt Sensor")
            put("manufacturerID", 0)
            put("lastBatteryStatus", 0)
            put("calibrationFactor", 1.0)
            put("lastActive", "2020-01-03")
        })

        // 3. Run real v3 -> v18 upgrade (must not throw SQLiteException or NPE)
        helper.onUpgrade(legacyDb, 3, DevicesDatabaseManager.DevicesDbHelper.DB_VERSION)

        // 4. Rule 64: 100% table & column parity with fresh onCreate(db) (and legacy Devices table dropped)
        val upgradedSchema = readAllTablesAndColumns(legacyDb)
        assertFalse("Legacy v3 'Devices' table must be dropped", upgradedSchema.containsKey("Devices"))
        assertEquals("v3->v18 schema must match fresh onCreate() 100%", freshSchema, upgradedSchema)

        // 5. Verify migrated ANT+ rows + sanitized name + skipped unknown byte + 3 canonical smartphone rows
        val namesByType = mutableListOf<Pair<String, String>>()
        val smartphoneTypes = mutableListOf<String>()
        legacyDb.query(
            DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            arrayOf(
                DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.NAME
            ),
            null, null, null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val proto = c.getString(0)
                val type = c.getString(1)
                val name = c.getString(2)
                if (proto == Protocol.ANT_PLUS.name) {
                    namesByType.add(type to name)
                } else if (proto == Protocol.SMARTPHONE.name) {
                    smartphoneTypes.add(type)
                }
            }
        }
        assertEquals(2, namesByType.size)
        assertTrue(namesByType.contains(DeviceType.HRM.name to "Garmin HRM"))
        assertTrue(namesByType.contains(DeviceType.BIKE_POWER.name to "Stages PM"))
        assertEquals(3, smartphoneTypes.size)
        assertTrue(smartphoneTypes.contains(DeviceType.SPEED_AND_LOCATION_GPS.name))
        assertTrue(smartphoneTypes.contains(DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED.name))
        assertTrue(smartphoneTypes.contains(DeviceType.ATT_FUSED.name))

        legacyDb.close()
    }

    @Test
    @Tst("TST-SET-147.4")
    fun testCursorHygiene_getAllDevicesForCacheAndIsPaired_closeCursorOnExceptionAndHandleNull() {
        val throwingCursor = mockk<Cursor>(relaxed = true)
        every { throwingCursor.getColumnIndex(any()) } throws RuntimeException("Simulated cursor error")
        every { throwingCursor.moveToFirst() } throws RuntimeException("Simulated cursor error")
        every { throwingCursor.moveToNext() } throws RuntimeException("Simulated cursor error")

        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        every { mockDb.isOpen } returns true
        every { mockDb.query(any(), any(), any(), any(), any(), any(), any()) } returns throwingCursor

        val mgr = DevicesDatabaseManager.getInstance(context)
        mgr.setDatabaseForTesting(mockDb)

        var threw = false
        try {
            mgr.getAllDevicesForCache()
        } catch (_: RuntimeException) {
            threw = true
        }
        assertTrue(threw)
        verify(atLeast = 1) { throwingCursor.close() }

        // Null cursor in isPaired() returns false without NPE
        every<Cursor?> { mockDb.query(any(), any(), any(), any(), any(), any(), any()) } returns null
        assertFalse(mgr.isPaired(123L))

        // Throwing cursor in isPaired() still closes cursor cleanly
        every { mockDb.query(any(), any(), any(), any(), any(), any(), any()) } returns throwingCursor
        var isPairedThrew = false
        try {
            mgr.isPaired(123L)
        } catch (_: RuntimeException) {
            isPairedThrew = true
        }
        assertTrue(isPairedThrew)
        verify(atLeast = 2) { throwingCursor.close() }
    }

    @Test
    @Tst("TST-SET-147.4")
    fun testDeleteDevice_deletesBikePowerFlagsAndDeviceRowAtomically() {
        val db = SQLiteDatabase.create(null)
        val helper = DevicesDatabaseManager.DevicesDbHelper(context)
        helper.onCreate(db)

        val mgr = DevicesDatabaseManager.getInstance(context)
        mgr.setDatabaseForTesting(db)

        val deviceId = db.insert(DevicesDatabaseManager.DevicesDbHelper.DEVICES, null, ContentValues().apply {
            put(DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, Protocol.BLUETOOTH_LE.name)
            put(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, DeviceType.BIKE_POWER.name)
            put(DevicesDatabaseManager.DevicesDbHelper.NAME, "PowerMeter")
            put(DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
        })
        mgr.putBikePowerSensorFlags(deviceId, 0x0F)
        assertEquals(0x0F, mgr.getBikePowerSensorFlags(deviceId))

        mgr.deleteDevice(deviceId)

        assertEquals(0, mgr.getBikePowerSensorFlags(deviceId))
        db.query(
            DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            arrayOf(DevicesDatabaseManager.DevicesDbHelper.C_ID),
            "${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?",
            arrayOf(deviceId.toString()), null, null, null
        ).use { c ->
            assertEquals(0, c.count)
        }
        db.close()
    }

    private fun readAllTablesAndColumns(db: SQLiteDatabase): Map<String, List<String>> {
        val tables = mutableListOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' ORDER BY name",
            null
        ).use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        val result = linkedMapOf<String, List<String>>()
        for (table in tables) {
            val cols = mutableListOf<String>()
            db.rawQuery("PRAGMA table_info(\"$table\")", null).use { c ->
                while (c.moveToNext()) {
                    cols.add("${c.getString(1)}:${c.getString(2)}")
                }
            }
            result[table] = cols
        }
        return result
    }
}
