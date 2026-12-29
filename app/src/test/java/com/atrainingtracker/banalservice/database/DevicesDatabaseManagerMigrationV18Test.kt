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
import android.database.sqlite.SQLiteDatabase
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper as Db
import com.atrainingtracker.banalservice.devices.AttFusedAltitudePreferences
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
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
 * Robolectric verification suite for `Devices.db` v17 -> v18 migration absorbing standalone
 * Barometer (`ALTITUDE_FROM_PRESSURE`) and Topographic DEM (`ALTITUDE_FROM_POSITION`) into
 * canonical `DeviceType.ATT_FUSED`, §5.6 preference carry-over (including chained `v16 -> v18`
 * `.attbackup` restore and paired position-only `ATT_FUSED` + DEM-only), cross-DB FK remapping,
 * and schema parity (`REQ-FIL-072.1`, `TST-FIL-072.1`, `ATT-9957`).
 */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicesDatabaseManagerMigrationV18Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        deleteSiblingTestDatabases()
    }

    @After
    fun tearDown() {
        unmockkAll()
        DevicesDatabaseManager.resetForTesting()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        deleteSiblingTestDatabases()
    }

    private fun deleteSiblingTestDatabases() {
        listOf(
            Db.DB_NAME,
            TrackingViewsDbHelper.DB_NAME,
            "TrackingViews.db",
            ActiveDevicesDbHelper.DB_NAME,
            EquipmentDbHelper.DB_NAME
        ).forEach { name -> context.deleteDatabase(name) }
    }

    // TST-FIL-072.1: DB_VERSION >= 18 & DatabaseSchemaRegistry parity
    @Test
    fun dbVersion18_andSchemaRegistryParity_tstFil072_1() {
        assertTrue(Db.DB_VERSION >= 18)
        assertEquals(Db.DB_VERSION, DatabaseSchemaRegistry.getMaxSupportedVersion(Db.DB_NAME))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 16))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 17))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 18))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, Db.DB_VERSION + 1))
    }

    // TST-FIL-072.1: Fresh onCreate (case 18) seeds strictly 3 Smartphone rows (0 Baro/DEM) & matches onUpgrade schema
    @Test
    fun freshOnCreate_seedsThreeSmartphoneRowsOnly_andMatchesOnUpgradeSchema_tstFil072_1() {
        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns true

        val freshDb = SQLiteDatabase.create(null)
        val helper = Db(context)
        helper.onCreate(freshDb)

        val types = querySmartphoneTypes(freshDb)
        assertEquals(
            listOf(
                DeviceType.SPEED_AND_LOCATION_GPS.name,
                DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED.name,
                DeviceType.ATT_FUSED.name
            ),
            types
        )
        assertFalse(types.contains(DeviceType.ALTITUDE_FROM_PRESSURE.name))
        assertFalse(types.contains(DeviceType.ALTITUDE_FROM_POSITION.name))

        val upgradedDb = createV17DevicesDb()
        insertRow(upgradedDb, DeviceType.ATT_FUSED, paired = 0, name = "ATT Fused")
        insertRow(upgradedDb, DeviceType.ALTITUDE_FROM_PRESSURE, paired = 1, name = "Barometer")
        insertRow(upgradedDb, DeviceType.ALTITUDE_FROM_POSITION, paired = 0, name = "Topographic Elevation (DEM)")
        helper.onUpgrade(upgradedDb, 17, Db.DB_VERSION)

        assertEquals(readColumns(freshDb), readColumns(upgradedDb))

        freshDb.close()
        upgradedDb.close()
    }

    // TST-FIL-072.1: All 8 (attFused, baro, dem) pairing states preserve exact §5.6 user intent
    @Test
    fun v17ToV18_allEightPairingStates_preserveSection56UserIntent_tstFil072_1() {
        data class Case(
            val att: Int,
            val baro: Int,
            val dem: Int,
            val expectPaired: Boolean,
            val expectPos: Boolean,
            val expectAlt: Boolean,
            val expectBaro: Boolean,
            val expectDem: Boolean,
            val expectGps: Boolean
        )
        val cases = listOf(
            // att=0, baro=0, dem=0 -> untouched defaults
            Case(0, 0, 0, expectPaired = false, expectPos = true, expectAlt = true, expectBaro = true, expectDem = false, expectGps = false),
            // att=0, baro=1, dem=0 -> Baro-only vertical (position OFF!)
            Case(0, 1, 0, expectPaired = true, expectPos = false, expectAlt = true, expectBaro = true, expectDem = false, expectGps = false),
            // att=0, baro=0, dem=1 -> DEM-only vertical (position OFF, baro OFF!)
            Case(0, 0, 1, expectPaired = true, expectPos = false, expectAlt = true, expectBaro = false, expectDem = true, expectGps = false),
            // att=0, baro=1, dem=1 -> Baro+DEM vertical (position OFF!)
            Case(0, 1, 1, expectPaired = true, expectPos = false, expectAlt = true, expectBaro = true, expectDem = true, expectGps = false),
            // att=1, baro=0, dem=0 -> untouched ATT_FUSED
            Case(1, 0, 0, expectPaired = true, expectPos = true, expectAlt = true, expectBaro = true, expectDem = false, expectGps = false),
            // att=1, baro=1, dem=0 -> preserve ATT_FUSED + baro ON
            Case(1, 1, 0, expectPaired = true, expectPos = true, expectAlt = true, expectBaro = true, expectDem = false, expectGps = false),
            // att=1, baro=0, dem=1 -> preserve ATT_FUSED + enable absorbed DEM without turning off baro
            Case(1, 0, 1, expectPaired = true, expectPos = true, expectAlt = true, expectBaro = true, expectDem = true, expectGps = false),
            // att=1, baro=1, dem=1 -> preserve ATT_FUSED + both baro & DEM ON
            Case(1, 1, 1, expectPaired = true, expectPos = true, expectAlt = true, expectBaro = true, expectDem = true, expectGps = false)
        )
        val helper = Db(context)

        for (c in cases) {
            PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
            val db = createV17DevicesDb()
            val attId = insertRow(db, DeviceType.ATT_FUSED, c.att, "ATT Fused")
            insertRow(db, DeviceType.ALTITUDE_FROM_PRESSURE, c.baro, "Barometer")
            insertRow(db, DeviceType.ALTITUDE_FROM_POSITION, c.dem, "Topographic Elevation (DEM)")

            helper.onUpgrade(db, 17, 18)

            assertEquals("Case $c: only ATT_FUSED must remain", listOf(DeviceType.ATT_FUSED.name), querySmartphoneTypes(db))
            assertEquals("Case $c: paired mismatch", c.expectPaired, isPaired(db, attId))
            assertEquals("Case $c: pos", c.expectPos, AttFusedPreferences.isPositionFusionEnabled(context))
            assertEquals("Case $c: alt", c.expectAlt, AttFusedPreferences.isAltitudeFusionEnabled(context))
            assertEquals("Case $c: baro", c.expectBaro, AttFusedAltitudePreferences.isBarometerEnabled(context))
            assertEquals("Case $c: dem", c.expectDem, AttFusedAltitudePreferences.isDemEnabled(context))
            assertEquals("Case $c: gps", c.expectGps, AttFusedAltitudePreferences.isGpsEnabled(context))

            // Idempotent re-run must not clobber subsequent user toggle edits
            AttFusedPreferences.setPositionFusionEnabled(context, !c.expectPos)
            val rerun = DevicesDatabaseMigrationV18Helper.absorbStandaloneAltitudeDevicesIntoAttFused(db, context)
            assertFalse("Re-run must be no-op", rerun.migratedLegacyRows)
            assertEquals("Re-run must not clobber pos", !c.expectPos, AttFusedPreferences.isPositionFusionEnabled(context))
            db.close()
        }
    }

    // TST-FIL-072.1: Paired position-only ATT_FUSED (wasAltitudeFusionEnabled=false) + standalone DEM-only
    @Test
    fun v17ToV18_pairedPositionOnlyAttFusedWithDemOnly_setsExactAbsorbedVerticalSources_tstFil072_1() {
        AttFusedPreferences.setPositionFusionEnabled(context, true)
        AttFusedPreferences.setAltitudeFusionEnabled(context, false)
        AttFusedAltitudePreferences.setBarometerEnabled(context, true)
        AttFusedAltitudePreferences.setDemEnabled(context, false)
        AttFusedAltitudePreferences.setGpsEnabled(context, true)

        val db = createV17DevicesDb()
        insertRow(db, DeviceType.ATT_FUSED, paired = 1, name = "ATT Fused")
        insertRow(db, DeviceType.ALTITUDE_FROM_PRESSURE, paired = 0, name = "Barometer")
        insertRow(db, DeviceType.ALTITUDE_FROM_POSITION, paired = 1, name = "Topographic Elevation (DEM)")

        Db(context).onUpgrade(db, 17, 18)

        assertTrue("Position fusion must stay enabled", AttFusedPreferences.isPositionFusionEnabled(context))
        assertTrue("Altitude fusion must be enabled to absorb DEM", AttFusedPreferences.isAltitudeFusionEnabled(context))
        assertFalse("Unpaired barometer must not be turned on", AttFusedAltitudePreferences.isBarometerEnabled(context))
        assertTrue("Paired DEM must be enabled", AttFusedAltitudePreferences.isDemEnabled(context))
        assertFalse("GPS alt must stay off", AttFusedAltitudePreferences.isGpsEnabled(context))
        db.close()
    }

    // TST-FIL-072.1: Chained v16 -> v18 .attbackup restore (v17 pre-wrote pos=true) + cross-DB FK remap
    @Test
    fun legacyV16AndV17BackupRestore_chainedUpgradeToV18OverwritesPosAndRemapsCrossDbFks_tstFil072_1() {
        var attId = -1L
        var baroId = -1L
        var demId = -1L
        val rowsTbl = TrackingViewsDbHelper.ROWS_TABLE
        val srcCol = TrackingViewsDbHelper.SOURCE_DEVICE_ID
        val actTbl = ActiveDevicesDbHelper.ActiveDevices.TABLE
        val actW = ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID
        val actD = ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID
        val eqTbl = EquipmentDbHelper.LINKS
        val eqId = EquipmentDbHelper.EQUIPMENT_ID
        val eqDev = EquipmentDbHelper.ANT_DEVICE_ID

        createDbFile(Db.DB_NAME) { db ->
            execV17DevicesSchema(db)
            val flagsTbl = Db.BIKE_POWER_SENSOR_FLAGS_TABLE
            db.execSQL(
                "CREATE TABLE $flagsTbl (${Db.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${Db.DEVICE_ID} int, ${Db.BIKE_POWER_SENSOR_FLAGS} int)"
            )
            // v16 legacy split rows BOTH unpaired + standalone Barometer PAIRED!
            attId = insertRow(db, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, 0, "Odometry Fused")
            insertRow(db, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, 0, "Fused (Altitude & Slope)")
            baroId = insertRow(db, DeviceType.ALTITUDE_FROM_PRESSURE, 1, "Höhe aus Luftdruck")
            demId = insertRow(db, DeviceType.ALTITUDE_FROM_POSITION, 0, "Topografische Höhe (DEM)")
            db.version = 16
        }
        createDbFile(TrackingViewsDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $rowsTbl (_id INTEGER PRIMARY KEY, $srcCol INTEGER)")
            db.execSQL("INSERT INTO $rowsTbl VALUES (1, $baroId), (2, $demId)")
        }
        createDbFile(ActiveDevicesDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $actTbl (_id INTEGER PRIMARY KEY, $actW INTEGER, $actD INTEGER)")
            db.execSQL("INSERT INTO $actTbl VALUES (1, 100, $attId), (2, 100, $baroId), (3, 200, $demId)")
        }
        createDbFile(EquipmentDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $eqTbl ($eqId INTEGER, $eqDev INTEGER)")
            db.execSQL("INSERT INTO $eqTbl VALUES (7, $baroId)")
        }

        // Opening DevicesDatabaseManager runs chained onUpgrade(16, 18) -> v17 writes pos=true, v18 MUST overwrite pos=false!
        val manager = DevicesDatabaseManager.getInstance(context)
        assertEquals(attId, manager.attFusedDeviceId)
        assertEquals(-1L, manager.altitudeFromPressureDeviceId)
        assertEquals(-1L, manager.altitudeFromPositionDeviceId)
        assertTrue("ATT_FUSED must be paired after absorbing paired Barometer", manager.isPaired(attId))
        assertFalse(
            "Chained v16->v18 must overwrite v17's pos=true to false for Barometer-only user",
            AttFusedPreferences.isPositionFusionEnabled(context)
        )
        assertTrue(AttFusedPreferences.isAltitudeFusionEnabled(context))
        assertTrue(AttFusedAltitudePreferences.isBarometerEnabled(context))
        assertFalse(AttFusedAltitudePreferences.isDemEnabled(context))

        // Verify cross-DB FK remap & deduplication
        openReadOnly(TrackingViewsDbHelper.DB_NAME).use { db ->
            db.rawQuery("SELECT $srcCol FROM $rowsTbl ORDER BY _id", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(attId, c.getLong(0))
                assertTrue(c.moveToNext()); assertEquals(attId, c.getLong(0))
            }
        }
        openReadOnly(ActiveDevicesDbHelper.DB_NAME).use { db ->
            val pairs = mutableListOf<Pair<Long, Long>>()
            db.rawQuery("SELECT $actW, $actD FROM $actTbl ORDER BY 1, 2", null).use { c ->
                while (c.moveToNext()) pairs.add(c.getLong(0) to c.getLong(1))
            }
            assertEquals(listOf(100L to attId, 200L to attId), pairs)
        }
        openReadOnly(EquipmentDbHelper.DB_NAME).use { db ->
            db.rawQuery("SELECT $eqDev FROM $eqTbl WHERE $eqId = 7", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(attId, c.getLong(0))
            }
        }
    }

    private fun createV17DevicesDb(): SQLiteDatabase = SQLiteDatabase.create(null).apply { execV17DevicesSchema(this) }

    private fun execV17DevicesSchema(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE ${Db.DEVICES} (${Db.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, ${Db.PROTOCOL} text, " +
                "${Db.ANT_DEVICE_NUMBER} int, ${Db.BT_ADDRESS} text, ${Db.DEVICE_TYPE} text, ${Db.PAIRED} int, " +
                "${Db.NAME} text, ${Db.MANUFACTURER_NAME} text, ${Db.CALIBRATION_FACTOR} real, " +
                "${Db.LAST_ACTIVE} text, ${Db.LAST_BATTERY_PERCENTAGE} int, " +
                "${Db.BASELINE_CIRCUMFERENCE} real DEFAULT 0.0, ${Db.POLAR_H10_OFFLINE_RECORDING} int DEFAULT 1, " +
                "${Db.POLAR_LIVE_IMU_ENABLED} int DEFAULT 0)"
        )
    }

    private fun insertRow(db: SQLiteDatabase, type: DeviceType, paired: Int, name: String): Long =
        db.insert(Db.DEVICES, null, ContentValues().apply {
            put(Db.PROTOCOL, Protocol.SMARTPHONE.name)
            put(Db.DEVICE_TYPE, type.name)
            put(Db.PAIRED, paired)
            put(Db.NAME, name)
            put(Db.MANUFACTURER_NAME, Manufacturer.MANUFACTURER_A_TRAINING_TRACKER)
        })

    private fun querySmartphoneTypes(db: SQLiteDatabase): List<String> {
        val list = mutableListOf<String>()
        db.rawQuery(
            "SELECT ${Db.DEVICE_TYPE} FROM ${Db.DEVICES} WHERE ${Db.PROTOCOL} = ? ORDER BY ${Db.C_ID} ASC",
            arrayOf(Protocol.SMARTPHONE.name)
        ).use { c -> while (c.moveToNext()) list.add(c.getString(0)) }
        return list
    }

    private fun isPaired(db: SQLiteDatabase, id: Long): Boolean =
        db.rawQuery("SELECT ${Db.PAIRED} FROM ${Db.DEVICES} WHERE ${Db.C_ID} = ?", arrayOf(id.toString())).use { c ->
            c.moveToFirst() && c.getInt(0) > 0
        }

    private fun readColumns(db: SQLiteDatabase): Map<String, Pair<String, String?>> {
        val map = linkedMapOf<String, Pair<String, String?>>()
        db.rawQuery("PRAGMA table_info(${Db.DEVICES})", null).use { c ->
            while (c.moveToNext()) map[c.getString(1)] = c.getString(2) to (if (c.isNull(4)) null else c.getString(4))
        }
        return map
    }

    private fun createDbFile(dbName: String, init: (SQLiteDatabase) -> Unit) {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use(init)
    }

    private fun openReadOnly(dbName: String): SQLiteDatabase =
        SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, SQLiteDatabase.OPEN_READONLY)
}
