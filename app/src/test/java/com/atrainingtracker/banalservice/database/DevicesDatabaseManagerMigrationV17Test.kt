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

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.lifecycle.SavedStateHandle
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper as Db
import com.atrainingtracker.banalservice.devices.AttFusedPreferences
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.RawDeviceDataProvider
import com.atrainingtracker.banalservice.ui.devices.devicelist.DeviceFilterCriteria
import com.atrainingtracker.banalservice.ui.devices.devicetabs.DevicesTabbedViewModel
import com.atrainingtracker.banalservice.ui.devices.devicetabs.UiState
import com.atrainingtracker.testutil.MockCursorFactory
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper
import com.atrainingtracker.trainingtracker.migration.DatabaseSchemaRegistry
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
 * Robolectric verification suite for `Devices.db` v16 -> v17 migration, schema parity,
 * partial-pairing master-toggle preservation, cross-DB foreign-key remapping, 6-site legacy alias
 * deserialization, and v16 `.attbackup` restore compatibility (`REQ-FIL-065.1`, `REQ-FIL-065.2`,
 * `TST-FIL-065.1`, `TST-FIL-065.2`, `ATT-9860`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevicesDatabaseManagerMigrationV17Test {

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

    // TST-FIL-065.1: DB_VERSION >= 17 & DatabaseSchemaRegistry parity
    @Test
    fun dbVersion17_andSchemaRegistryParity_tstFil065_1() {
        assertTrue(Db.DB_VERSION >= 17)
        assertEquals(Db.DB_VERSION, DatabaseSchemaRegistry.getMaxSupportedVersion(Db.DB_NAME))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 16))
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 17))
        assertFalse(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, Db.DB_VERSION + 1))
    }

    // TST-FIL-065.1: Fresh onCreate (case 17) seeds strictly ONE ATT_FUSED row & matches upgraded schema
    @Test
    fun freshOnCreate_seedsSingleAttFusedRow_andMatchesOnUpgradeSchema_tstFil065_1() {
        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns true

        val freshDb = SQLiteDatabase.create(null)
        val helper = Db(context)
        helper.onCreate(freshDb)

        val fusionRows = queryFusionRows(freshDb)
        assertEquals("Fresh onCreate must seed strictly 1 ATT_FUSED row", 1, fusionRows.size)
        assertEquals(DeviceType.ATT_FUSED.name, fusionRows[0].deviceType)
        assertFalse("Fresh ATT_FUSED row must default unpaired", fusionRows[0].paired)
        assertEquals(context.getString(R.string.track_type_att_fused), fusionRows[0].name)
        assertEquals(Manufacturer.MANUFACTURER_A_TRAINING_TRACKER, fusionRows[0].manufacturer)

        val upgradedDb = createV16DevicesDb()
        insertLegacyRow(upgradedDb, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, paired = 1, name = "Odometry Fused")
        insertLegacyRow(
            upgradedDb, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, paired = 1, name = "Fused (Altitude & Slope)"
        )
        helper.onUpgrade(upgradedDb, 16, Db.DB_VERSION)

        assertEquals(readColumns(freshDb), readColumns(upgradedDb))

        freshDb.close()
        upgradedDb.close()
    }

    // TST-FIL-065.1: All 4 pairing combinations preserve PAIRED & AttFusedPreferences master toggles
    @Test
    fun v16ToV17_allFourPairingCombinations_preserveUserIntent_tstFil065_1() {
        data class Case(
            val pos: Int, val alt: Int, val expectPaired: Boolean, val expectPos: Boolean, val expectAlt: Boolean
        )
        val cases = listOf(
            Case(1, 1, expectPaired = true, expectPos = true, expectAlt = true),
            Case(1, 0, expectPaired = true, expectPos = true, expectAlt = false),
            Case(0, 1, expectPaired = true, expectPos = false, expectAlt = true),
            Case(0, 0, expectPaired = false, expectPos = true, expectAlt = true)
        )
        val helper = Db(context)

        for (c in cases) {
            PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
            val db = createV16DevicesDb()
            val posId = insertLegacyRow(db, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, c.pos, "Odometrie-Fusion")
            val altId = insertLegacyRow(db, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, c.alt, "Fused (Höhe und Steigung)")

            helper.onUpgrade(db, 16, 17)

            val rows = queryFusionRows(db)
            assertEquals("Case $c must yield 1 row", 1, rows.size)
            assertEquals("Surviving ID must prefer posId", posId, rows[0].id)
            assertTrue("Retired altId must be deleted", altId != rows[0].id)
            assertEquals(DeviceType.ATT_FUSED.name, rows[0].deviceType)
            assertEquals("PAIRED mismatch for $c", c.expectPaired, rows[0].paired)
            assertEquals(context.getString(R.string.track_type_att_fused), rows[0].name)
            assertEquals(Manufacturer.MANUFACTURER_A_TRAINING_TRACKER, rows[0].manufacturer)
            assertEquals("Pos toggle ($c)", c.expectPos, AttFusedPreferences.isPositionFusionEnabled(context))
            assertEquals("Alt toggle ($c)", c.expectAlt, AttFusedPreferences.isAltitudeFusionEnabled(context))
            db.close()
        }
    }

    // TST-FIL-065.1: 9-locale & pre-v16 titles normalize; custom renames survive; re-run never clobbers
    @Test
    fun v16ToV17_titleNormalizationCustomRenameMissingSeedAndIdempotency_tstFil065_1() {
        // 1. Custom rename survives
        val customDb = createV16DevicesDb()
        insertLegacyRow(customDb, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, 1, "My Custom 3D Sensor")
        insertLegacyRow(customDb, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, 0, "Fused (高度と勾配)")
        val firstRes = DevicesDatabaseMigrationV17Helper.migrateToUnifiedAttFused(customDb, context)
        assertTrue(firstRes.migratedLegacyRows)
        assertEquals(1, firstRes.retiredIds.size)
        assertEquals("My Custom 3D Sensor", queryFusionRows(customDb).single().name)

        // User subsequently flips master toggle -> 2nd idempotent run MUST NOT clobber
        AttFusedPreferences.setPositionFusionEnabled(context, false)
        AttFusedPreferences.setAltitudeFusionEnabled(context, true)
        val secondRes = DevicesDatabaseMigrationV17Helper.migrateToUnifiedAttFused(customDb, context)
        assertFalse(secondRes.migratedLegacyRows)
        assertTrue(secondRes.retiredIds.isEmpty())
        assertFalse("Re-run must not clobber pos", AttFusedPreferences.isPositionFusionEnabled(context))
        assertTrue("Re-run must not clobber alt", AttFusedPreferences.isAltitudeFusionEnabled(context))
        customDb.close()

        // 2. Pre-v16 German title normalizes
        val preV16Db = createV16DevicesDb()
        insertLegacyRow(preV16Db, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, 1, "ATT Fused (Höhe und Steigung)")
        DevicesDatabaseMigrationV17Helper.migrateToUnifiedAttFused(preV16Db, context)
        assertEquals(context.getString(R.string.track_type_att_fused), queryFusionRows(preV16Db).single().name)
        preV16Db.close()

        // 3. Missing rows seeds single unpaired ATT_FUSED row without clobbering toggles
        val emptyDb = createV16DevicesDb()
        val seedRes = DevicesDatabaseMigrationV17Helper.migrateToUnifiedAttFused(emptyDb, context)
        assertFalse(seedRes.migratedLegacyRows)
        val seeded = queryFusionRows(emptyDb).single()
        assertEquals(DeviceType.ATT_FUSED.name, seeded.deviceType)
        assertFalse(seeded.paired)
        emptyDb.close()
    }

    // TST-FIL-065.2: Schema-guarded cross-DB ID remap + deduplication + pre-v5 resilience + no absent DB creation
    @Test
    fun crossDbRemap_updatesTrackingViewsActiveDevicesEquipment_andGuardsMissingSchemaOrDbs_tstFil065_2() {
        val survivingId = 10L
        val retiredId = 20L
        val otherId = 99L
        val rowsTbl = TrackingViewsDbHelper.ROWS_TABLE
        val srcCol = TrackingViewsDbHelper.SOURCE_DEVICE_ID
        val actTbl = ActiveDevicesDbHelper.ActiveDevices.TABLE
        val actW = ActiveDevicesDbHelper.ActiveDevices.WORKOUT_ID
        val actD = ActiveDevicesDbHelper.ActiveDevices.DEVICE_DB_ID
        val eqTbl = EquipmentDbHelper.LINKS
        val eqId = EquipmentDbHelper.EQUIPMENT_ID
        val eqDev = EquipmentDbHelper.ANT_DEVICE_ID

        createDbFile(TrackingViewsDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $rowsTbl (_id INTEGER PRIMARY KEY, $srcCol INTEGER)")
            db.execSQL("INSERT INTO $rowsTbl VALUES (1, $retiredId), (2, $otherId), (3, NULL)")
        }
        createDbFile("TrackingViews.db") { db ->
            db.execSQL("CREATE TABLE $rowsTbl (_id INTEGER PRIMARY KEY, SensorType TEXT)")
            db.execSQL("INSERT INTO $rowsTbl VALUES (1, 'ALTITUDE')")
        }
        createDbFile(ActiveDevicesDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $actTbl (_id INTEGER PRIMARY KEY, $actW INTEGER, $actD INTEGER)")
            db.execSQL("INSERT INTO $actTbl VALUES (1,100,$survivingId),(2,100,$retiredId)")
            db.execSQL("INSERT INTO $actTbl VALUES (3,200,$retiredId),(4,200,$otherId)")
        }
        createDbFile(EquipmentDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $eqTbl ($eqId INTEGER, $eqDev INTEGER)")
            db.execSQL("INSERT INTO $eqTbl VALUES (7,$survivingId),(7,$retiredId),(8,$retiredId),(8,$otherId)")
        }

        DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds(context, listOf(retiredId), survivingId)

        openReadOnly(TrackingViewsDbHelper.DB_NAME).use { db ->
            db.rawQuery("SELECT _id, $srcCol FROM $rowsTbl ORDER BY _id", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(survivingId, c.getLong(1))
                assertTrue(c.moveToNext()); assertEquals(otherId, c.getLong(1))
                assertTrue(c.moveToNext()); assertTrue(c.isNull(1))
            }
        }
        assertEquals(
            listOf(100L to survivingId, 200L to survivingId, 200L to otherId),
            queryLongPairs(ActiveDevicesDbHelper.DB_NAME, "SELECT $actW, $actD FROM $actTbl ORDER BY 1, 2")
        )
        assertEquals(
            listOf(7L to survivingId, 8L to survivingId, 8L to otherId),
            queryLongPairs(EquipmentDbHelper.DB_NAME, "SELECT $eqId, $eqDev FROM $eqTbl ORDER BY 1, 2")
        )

        deleteSiblingTestDatabases()
        DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds(context, listOf(retiredId), survivingId)
        assertFalse(context.getDatabasePath(TrackingViewsDbHelper.DB_NAME).exists())
        assertFalse(context.getDatabasePath("TrackingViews.db").exists())
        assertFalse(context.getDatabasePath(ActiveDevicesDbHelper.DB_NAME).exists())
        assertFalse(context.getDatabasePath(EquipmentDbHelper.DB_NAME).exists())
    }

    // TST-FIL-065.2: Restoring a v16 .attbackup file triggers automatic v16->v17 upgrade & TrackingViews remap
    @Test
    fun legacyV16BackupRestore_upgradesToV17AndRemapsTrackingViews_tstFil065_2() {
        assertTrue(DatabaseSchemaRegistry.isVersionSupported(Db.DB_NAME, 16))
        var posId = -1L
        var altId = -1L
        val rowsTbl = TrackingViewsDbHelper.ROWS_TABLE
        val srcCol = TrackingViewsDbHelper.SOURCE_DEVICE_ID
        createDbFile(Db.DB_NAME) { db ->
            execV16DevicesSchema(db)
            val flagsTbl = Db.BIKE_POWER_SENSOR_FLAGS_TABLE
            db.execSQL(
                "CREATE TABLE $flagsTbl (${Db.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${Db.DEVICE_ID} int, ${Db.BIKE_POWER_SENSOR_FLAGS} int)"
            )
            posId = insertLegacyRow(db, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, 1, "Odometry Fused")
            altId = insertLegacyRow(db, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED, 0, "Fused (Altitude & Slope)")
            db.version = 16
        }
        createDbFile(TrackingViewsDbHelper.DB_NAME) { db ->
            db.execSQL("CREATE TABLE $rowsTbl (_id INTEGER PRIMARY KEY, $srcCol INTEGER)")
            db.execSQL("INSERT INTO $rowsTbl VALUES (1, $altId)")
        }

        // Opening DevicesDatabaseManager after backup restore automatically runs onUpgrade(16, 17)
        val manager = DevicesDatabaseManager.getInstance(context)
        assertEquals(posId, manager.attFusedDeviceId)
        assertEquals(posId, manager.getSmartphoneDeviceId(DeviceType.SPEED_AND_LOCATION_ATT_FUSED))
        assertEquals(posId, manager.getSmartphoneDeviceId(DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED))
        assertTrue(manager.isPaired(posId))
        assertEquals(DeviceType.ATT_FUSED, manager.getDeviceType(posId))
        assertTrue(AttFusedPreferences.isPositionFusionEnabled(context))
        assertFalse(AttFusedPreferences.isAltitudeFusionEnabled(context))

        openReadOnly(TrackingViewsDbHelper.DB_NAME).use { db ->
            db.rawQuery("SELECT $srcCol FROM $rowsTbl WHERE _id=1", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(posId, c.getLong(0))
            }
        }
    }

    // TST-FIL-065.2: Legacy alias deserialization across all 6 persistence/IPC/filter sites
    @Test
    fun legacyAliasDeserialization_mapsToCanonicalAttFusedAcrossAllSites_tstFil065_2() {
        assertEquals(DeviceType.ATT_FUSED, DeviceType.SPEED_AND_LOCATION_ATT_FUSED.canonical())
        assertEquals(DeviceType.ATT_FUSED, DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.canonical())
        assertEquals(DeviceType.ATT_FUSED, DeviceType.ATT_FUSED.canonical())
        assertEquals(DeviceType.HRM, DeviceType.HRM.canonical())
        assertEquals(DeviceType.ATT_FUSED, DeviceType.fromPersistedNameOrNull("SPEED_AND_LOCATION_ATT_FUSED"))
        assertEquals(DeviceType.ATT_FUSED, DeviceType.fromPersistedNameOrNull(" ALTITUDE_AND_SLOPE_ATT_FUSED "))
        val parsed = DeviceType.fromPersistedName("SPEED_AND_LOCATION_ATT_FUSED", DeviceType.DUMMY)
        assertEquals(DeviceType.ATT_FUSED, parsed)
        assertNull(DeviceType.fromPersistedNameOrNull("NOT_A_REAL_TYPE"))
        assertEquals(DeviceType.DUMMY, DeviceType.fromPersistedName(null, DeviceType.DUMMY))

        val mockDevicesDb = mockk<DevicesDatabaseManager>(relaxed = true)
        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        every { mockEqDb.getLinkedEquipmentFromDeviceId(any()) } returns emptyList()
        every { mockEqDb.getEquipment(any<com.atrainingtracker.banalservice.BSportType>()) } returns emptyList()
        every { mockDiscovery.getLinkedSportTypeNames(any<Set<Long>>()) } returns emptySet()
        val cursor = MockCursorFactory.create(
            columns = listOf(Db.C_ID, Db.DEVICE_TYPE, Db.PROTOCOL, Db.NAME, Db.MANUFACTURER_NAME, Db.PAIRED),
            rows = listOf(listOf(5L, "ALTITUDE_AND_SLOPE_ATT_FUSED", Protocol.SMARTPHONE.name, "Old", "ATT", 1))
        )
        assertTrue(cursor.moveToFirst())
        val raw = RawDeviceDataProvider(mockDevicesDb, mockEqDb, mockDiscovery).getDeviceData(cursor)
        assertEquals(DeviceType.ATT_FUSED, raw.deviceType)

        val json = """{"deviceTypes":["SPEED_AND_LOCATION_ATT_FUSED","ALTITUDE_AND_SLOPE_ATT_FUSED"]}"""
        assertEquals(setOf(DeviceType.ATT_FUSED), DeviceFilterCriteria.fromJson(json).deviceTypes)

        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { deviceSortOrderFlow } returns emptyFlow()
        }
        val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true) {
            every { searchingForDevice } returns MutableStateFlow(null)
            every { isSearchingForNewDevices } returns MutableStateFlow(false)
        }
        val vm = DevicesTabbedViewModel(
            application = context as Application,
            savedStateHandle = SavedStateHandle(mapOf(BANALService.DEVICE_TYPE to "SPEED_AND_LOCATION_ATT_FUSED")),
            settingsDataStore = mockSettings,
            deviceDBRepository = mockk(relaxed = true),
            banalServiceRepository = mockBanalRepo
        )
        assertEquals(UiState.DisplayingTabs(DeviceType.ATT_FUSED), vm.uiState.value)

        val memDb = createV16DevicesDb()
        val legacyRowId = insertLegacyRow(memDb, DeviceType.SPEED_AND_LOCATION_ATT_FUSED, 1, "Legacy Row")
        val stubMgr = object : DevicesDatabaseManager(context) { override val database: SQLiteDatabase get() = memDb }
        assertEquals(DeviceType.ATT_FUSED, stubMgr.getDeviceType(legacyRowId))
        assertEquals(DeviceType.ATT_FUSED, stubMgr.allDevicesForCache.single().type)
        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns stubMgr
        val paired = DeviceDataRepository(context).getPairedRemoteDevices(Protocol.SMARTPHONE)
        assertEquals(DeviceType.ATT_FUSED, paired.single().deviceType)
        memDb.close()
    }

    private data class FusionDbRow(
        val id: Long, val deviceType: String, val paired: Boolean, val name: String?, val manufacturer: String?
    )

    private fun createV16DevicesDb(): SQLiteDatabase = SQLiteDatabase.create(null).apply { execV16DevicesSchema(this) }

    private fun execV16DevicesSchema(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE ${Db.DEVICES} (${Db.C_ID} INTEGER PRIMARY KEY AUTOINCREMENT, ${Db.PROTOCOL} text, " +
                "${Db.ANT_DEVICE_NUMBER} int, ${Db.BT_ADDRESS} text, ${Db.DEVICE_TYPE} text, ${Db.PAIRED} int, " +
                "${Db.NAME} text, ${Db.MANUFACTURER_NAME} text, ${Db.CALIBRATION_FACTOR} real, " +
                "${Db.LAST_ACTIVE} text, ${Db.LAST_BATTERY_PERCENTAGE} int, " +
                "${Db.BASELINE_CIRCUMFERENCE} real DEFAULT 0.0, ${Db.POLAR_H10_OFFLINE_RECORDING} int DEFAULT 1, " +
                "${Db.POLAR_LIVE_IMU_ENABLED} int DEFAULT 0)"
        )
    }

    private fun queryLongPairs(dbName: String, sql: String): List<Pair<Long, Long>> =
        openReadOnly(dbName).use { db ->
            val pairs = mutableListOf<Pair<Long, Long>>()
            db.rawQuery(sql, null).use { c -> while (c.moveToNext()) pairs.add(c.getLong(0) to c.getLong(1)) }
            pairs
        }

    private fun insertLegacyRow(db: SQLiteDatabase, type: DeviceType, paired: Int, name: String): Long =
        db.insert(Db.DEVICES, null, ContentValues().apply {
            put(Db.PROTOCOL, Protocol.SMARTPHONE.name)
            put(Db.DEVICE_TYPE, type.name)
            put(Db.PAIRED, paired)
            put(Db.NAME, name)
            put(Db.MANUFACTURER_NAME, Manufacturer.MANUFACTURER_A_TRAINING_TRACKER)
        })

    private fun queryFusionRows(db: SQLiteDatabase): List<FusionDbRow> {
        val list = mutableListOf<FusionDbRow>()
        val args = arrayOf(
            DeviceType.ATT_FUSED.name,
            DeviceType.SPEED_AND_LOCATION_ATT_FUSED.name,
            DeviceType.ALTITUDE_AND_SLOPE_ATT_FUSED.name
        )
        db.rawQuery(
            "SELECT ${Db.C_ID}, ${Db.DEVICE_TYPE}, ${Db.PAIRED}, ${Db.NAME}, ${Db.MANUFACTURER_NAME} " +
                "FROM ${Db.DEVICES} WHERE ${Db.DEVICE_TYPE} IN (?,?,?) ORDER BY ${Db.C_ID}",
            args
        ).use { c ->
            while (c.moveToNext()) {
                list.add(FusionDbRow(c.getLong(0), c.getString(1), c.getInt(2) > 0, c.getString(3), c.getString(4)))
            }
        }
        return list
    }

    private fun readColumns(db: SQLiteDatabase): Map<String, Pair<String, String?>> {
        val map = linkedMapOf<String, Pair<String, String?>>()
        db.rawQuery("PRAGMA table_info(${Db.DEVICES})", null).use { c ->
            while (c.moveToNext()) {
                map[c.getString(1)] = c.getString(2) to (if (c.isNull(4)) null else c.getString(4))
            }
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
