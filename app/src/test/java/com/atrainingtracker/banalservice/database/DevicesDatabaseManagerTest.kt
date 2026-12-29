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

import com.atrainingtracker.trainingtracker.testing.Tst

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.testutil.MockCursorFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.mockkConstructor
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying [DevicesDatabaseManager.hasPairedRemoteDevices] query logic,
 * parameter mapping, cursor closing, and boundary conditions (REQ-UI-259, TST-UI-218, ATT-2057).
 */
// Linked test specs: TST-UI-525
class DevicesDatabaseManagerTest {

    private lateinit var mockContext: Context
    private lateinit var mockDb: SQLiteDatabase

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        mockDb = mockk(relaxed = true)
        every { mockDb.isOpen } returns true

        mockkConstructor(android.content.ContentValues::class)
        val capturedValues = mutableMapOf<String, Any?>()
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<String>()) } answers {
            capturedValues[firstArg()] = secondArg()
        }
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<Long>()) } answers {
            capturedValues[firstArg()] = secondArg()
        }
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<Int>()) } answers {
            capturedValues[firstArg()] = secondArg()
        }
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<Double>()) } answers {
            capturedValues[firstArg()] = secondArg()
        }
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<Boolean>()) } answers {
            capturedValues[firstArg()] = secondArg()
        }
        every { anyConstructed<android.content.ContentValues>().getAsBoolean(any<String>()) } answers {
            capturedValues[firstArg()] as? Boolean
        }
        every { anyConstructed<android.content.ContentValues>().getAsString(any<String>()) } answers {
            capturedValues[firstArg()] as? String
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testHasPairedRemoteDevices_whenNoMatchingDevicesExist_returnsFalse() {
        val emptyCursor = MockCursorFactory.create(
            columns = listOf("_id"),
            rows = emptyList()
        )

        val selectionSlot = slot<String>()
        val selectionArgsSlot = slot<Array<String>>()
        val limitSlot = slot<String>()

        every {
            mockDb.query(
                any<String>(),
                any<Array<String>>(),
                capture(selectionSlot),
                capture(selectionArgsSlot),
                isNull(),
                isNull(),
                isNull(),
                capture(limitSlot)
            )
        } returns emptyCursor

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val result = manager.hasPairedRemoteDevices()

        assertFalse("Expected false when no paired remote devices exist in DB", result)
        assertTrue("Selection must check paired > 0", selectionSlot.captured.contains("paired > 0"))
        assertEquals("Limit must be 1 for fast query short-circuiting", "1", limitSlot.captured)
        assertEquals(2, selectionArgsSlot.captured.size)
        assertEquals(Protocol.ANT_PLUS.name, selectionArgsSlot.captured[0])
        assertEquals(Protocol.BLUETOOTH_LE.name, selectionArgsSlot.captured[1])

        verify(exactly = 1) { emptyCursor.close() }
    }

    @Test
    fun testHasPairedRemoteDevices_whenPairedDeviceExists_returnsTrue() {
        val populatedCursor = MockCursorFactory.create(
            columns = listOf("_id"),
            rows = listOf(listOf(42L))
        )

        every {
            mockDb.query(
                any<String>(),
                any<Array<String>>(),
                any<String>(),
                any<Array<String>>(),
                isNull(),
                isNull(),
                isNull(),
                any<String>()
            )
        } returns populatedCursor

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val result = manager.hasPairedRemoteDevices()

        assertTrue("Expected true when at least one paired remote device exists", result)
        verify(exactly = 1) { populatedCursor.close() }
    }

    @Test
    fun testHasPairedRemoteDevices_whenQueryThrowsException_returnsFalseWithoutCrash() {
        every {
            mockDb.query(
                any<String>(),
                any<Array<String>>(),
                any<String>(),
                any<Array<String>>(),
                isNull(),
                isNull(),
                isNull(),
                any<String>()
            )
        } throws RuntimeException("Disk I/O error")

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val result = manager.hasPairedRemoteDevices()

        assertFalse("Expected false when database throws exception", result)
    }

    @Test
    fun testHasPairedRemoteDevices_whenDbNullOrClosed_returnsFalse() {
        val managerNull = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = uncheckedNull()
        }
        assertFalse("Expected false when database is null", managerNull.hasPairedRemoteDevices())

        every { mockDb.isOpen } returns false
        val managerClosed = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }
        assertFalse("Expected false when database is closed", managerClosed.hasPairedRemoteDevices())
    }

    @Test
    fun testHasPairedHeartRateDevices_whenPairedHrmExists_returnsTrue() {
        val populatedCursor = MockCursorFactory.create(
            columns = listOf(DevicesDatabaseManager.DevicesDbHelper.C_ID),
            rows = listOf(listOf(101L))
        )
        val selectionSlot = slot<String>()
        val selectionArgsSlot = slot<Array<String>>()
        every {
            mockDb.query(
                eq(DevicesDatabaseManager.DevicesDbHelper.DEVICES),
                any<Array<String>>(),
                capture(selectionSlot),
                capture(selectionArgsSlot),
                isNull(),
                isNull(),
                isNull(),
                eq("1")
            )
        } returns populatedCursor

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val result = manager.hasPairedHeartRateDevices()

        assertTrue("Expected true when paired HRM device exists", result)
        assertTrue(
            "Selection must filter on PAIRED and DEVICE_TYPE",
            selectionSlot.captured.contains(DevicesDatabaseManager.DevicesDbHelper.PAIRED) &&
                selectionSlot.captured.contains(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE)
        )
        assertEquals("HRM", selectionArgsSlot.captured[0])
        verify(exactly = 1) { populatedCursor.close() }
    }

    @Test
    fun testHasPairedHeartRateDevices_whenNoHrmDevice_returnsFalse() {
        val emptyCursor = MockCursorFactory.create(
            columns = listOf(DevicesDatabaseManager.DevicesDbHelper.C_ID),
            rows = emptyList()
        )
        every {
            mockDb.query(
                any<String>(),
                any<Array<String>>(),
                any<String>(),
                any<Array<String>>(),
                isNull(),
                isNull(),
                isNull(),
                any<String>()
            )
        } returns emptyCursor

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        assertFalse("Expected false when no paired HRM exists", manager.hasPairedHeartRateDevices())
        verify(exactly = 1) { emptyCursor.close() }
    }

    @Test
    fun testHasPairedHeartRateDevices_whenDbNullOrClosed_returnsFalse() {
        val managerNull = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = uncheckedNull()
        }
        assertFalse("Expected false when db is null", managerNull.hasPairedHeartRateDevices())

        every { mockDb.isOpen } returns false
        val managerClosed = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }
        assertFalse("Expected false when db is closed", managerClosed.hasPairedHeartRateDevices())
    }

    @Test
    fun testInsertNewBluetoothDeviceIntoDB_withPairedTrue_storesPairedOne() {
        val emptyCursor = MockCursorFactory.create(
            columns = listOf(DevicesDatabaseManager.DevicesDbHelper.C_ID),
            rows = emptyList()
        )
        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                null,
                any<String>(),
                any<Array<String>>(),
                null,
                null,
                null
            )
        } returns emptyCursor

        val valuesSlot = slot<android.content.ContentValues>()
        every {
            mockDb.insert(DevicesDatabaseManager.DevicesDbHelper.DEVICES, null, capture(valuesSlot))
        } returns 42L

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val id = manager.insertNewBluetoothDeviceIntoDB(
            com.atrainingtracker.banalservice.devices.DeviceType.HRM,
            "AA:BB:CC:DD:EE:FF",
            "Polar H10",
            "Polar",
            85,
            true
        )

        assertEquals(42L, id)
        assertTrue(valuesSlot.isCaptured)
        val captured = valuesSlot.captured
        assertEquals(true, captured.getAsBoolean(DevicesDatabaseManager.DevicesDbHelper.PAIRED))
        assertEquals("Polar H10", captured.getAsString(DevicesDatabaseManager.DevicesDbHelper.NAME))
    }

    @Test
    fun testInsertNewAntDeviceIntoDB_withPairedTrue_storesPairedOne() {
        val emptyCursor = MockCursorFactory.create(
            columns = listOf(DevicesDatabaseManager.DevicesDbHelper.C_ID),
            rows = emptyList()
        )
        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                null,
                any<String>(),
                any<Array<String>>(),
                null,
                null,
                null
            )
        } returns emptyCursor

        val valuesSlot = slot<android.content.ContentValues>()
        every {
            mockDb.insert(DevicesDatabaseManager.DevicesDbHelper.DEVICES, null, capture(valuesSlot))
        } returns 101L

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val id = manager.insertNewAntDeviceIntoDB(
            com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER,
            "Stages Power",
            12345,
            true,
            "Stages",
            90
        )

        assertEquals(101L, id)
        assertTrue(valuesSlot.isCaptured)
        val captured = valuesSlot.captured
        assertEquals(true, captured.getAsBoolean(DevicesDatabaseManager.DevicesDbHelper.PAIRED))
        assertEquals("Stages Power", captured.getAsString(DevicesDatabaseManager.DevicesDbHelper.NAME))
    }

    @Test
    fun testGetBaselineCircumference_returnsStoredValue() {
        val cursor = MockCursorFactory.create(
            columns = listOf(DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE),
            rows = listOf(listOf(2.095))
        )
        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                arrayOf(DevicesDatabaseManager.DevicesDbHelper.BASELINE_CIRCUMFERENCE),
                "${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?",
                arrayOf("42"),
                null,
                null,
                null
            )
        } returns cursor

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val baseline = manager.getBaselineCircumference(42L)
        assertEquals(2.095, baseline, 0.0001)
    }

    @Test
    fun testSetBaselineCircumference_updatesDatabase() {
        val valuesSlot = slot<android.content.ContentValues>()
        val whereArgsSlot = slot<Array<String>>()
        every {
            mockDb.update(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                capture(valuesSlot),
                eq("${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?"),
                capture(whereArgsSlot)
            )
        } returns 1

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        manager.setBaselineCircumference(42L, 2.105)

        assertTrue(valuesSlot.isCaptured)
        assertEquals("42", whereArgsSlot.captured[0])
    }

    // REQ-SEN-036.4 / TST-SEN-036.4
    @Test
    @Tst("TST-SEN-036.4")
    fun testResetBaselineCircumference_writesPendingRecalibrationSentinel_tstSen036_4() {
        val valuesSlot = slot<android.content.ContentValues>()
        every {
            mockDb.update(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                capture(valuesSlot),
                eq("${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?"),
                arrayOf("42")
            )
        } returns 1

        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        manager.resetBaselineCircumference(42L)

        assertTrue(valuesSlot.isCaptured)
        verify(exactly = 1) {
            mockDb.update(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                any(),
                eq("${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?"),
                arrayOf("42")
            )
        }
        verify(exactly = 0) {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                arrayOf(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR),
                any(),
                any(),
                any(),
                any(),
                any()
            )
        }
        assertEquals(-1.0, DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION, 1e-9)
    }

    @Test
    fun testDevicesDbHelper_dbVersionIsAtLeastThirteen() {
        assertTrue(
            "DevicesDbHelper.DB_VERSION must be >= 13 (currently ${DevicesDatabaseManager.DevicesDbHelper.DB_VERSION})",
            DevicesDatabaseManager.DevicesDbHelper.DB_VERSION >= 13
        )
    }

    @Test
    fun testMigrateAltitudeFromPressureLegacyNames_updatesLegacyDefaultNames() {
        val helper = DevicesDatabaseManager.DevicesDbHelper(mockContext)
        every { mockContext.getString(com.atrainingtracker.R.string.devices_altitude_from_pressure) } returns "Höhe aus Luftdruck"

        val valuesSlot = slot<android.content.ContentValues>()
        val whereClauseSlot = slot<String>()
        val whereArgsSlot = slot<Array<String>>()

        every {
            mockDb.update(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                capture(valuesSlot),
                capture(whereClauseSlot),
                capture(whereArgsSlot)
            )
        } returns 1

        val updated = helper.migrateAltitudeFromPressureLegacyNames(mockDb)

        assertEquals(1, updated)
        assertTrue("Values slot must capture updated row", valuesSlot.isCaptured)
        assertEquals("Höhe aus Luftdruck", valuesSlot.captured.getAsString(DevicesDatabaseManager.DevicesDbHelper.NAME))
        assertTrue("Where clause must target DEVICE_TYPE and IN placeholders",
            whereClauseSlot.captured.contains("${DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE} = ?"))
        assertTrue("Where clause must contain IN", whereClauseSlot.captured.contains(" IN ("))
        assertEquals("ALTITUDE_FROM_PRESSURE", whereArgsSlot.captured[0])
        assertTrue("WhereArgs must contain 'Luftdruck'", whereArgsSlot.captured.contains("Luftdruck"))
        assertTrue("WhereArgs must contain 'Air Pressure'", whereArgsSlot.captured.contains("Air Pressure"))
    }

    @Test
    fun testGetCalibrationFactor_closesBothCursorsOnEmptyAndNullFallback_TST_DAT_044_3() {
        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        // Case 1: Primary cursor has SQL NULL calibration factor -> falls back to DEVICE_TYPE and closes BOTH cursors
        val nullCalibCursor = mockk<android.database.Cursor>(relaxed = true)
        every { nullCalibCursor.moveToFirst() } returns true
        every { nullCalibCursor.isNull(0) } returns true

        val fallbackTypeCursor = mockk<android.database.Cursor>(relaxed = true)
        every { fallbackTypeCursor.moveToFirst() } returns true
        every { fallbackTypeCursor.isNull(0) } returns false
        every { fallbackTypeCursor.getString(0) } returns com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED.name

        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                match { it.contentEquals(arrayOf(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR)) },
                any(), any(), isNull(), isNull(), isNull()
            )
        } returns nullCalibCursor

        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                match { it.contentEquals(arrayOf(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE)) },
                any(), any(), isNull(), isNull(), isNull()
            )
        } returns fallbackTypeCursor

        val factor = manager.getCalibrationFactor(10L)

        assertEquals(
            com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED.defaultCalibrationFactor,
            factor,
            0.0001
        )
        verify(exactly = 1) { nullCalibCursor.close() }
        verify(exactly = 1) { fallbackTypeCursor.close() }

        // Case 2: Primary cursor empty -> falls back and closes BOTH cursors
        val emptyPrimaryCursor = mockk<android.database.Cursor>(relaxed = true)
        every { emptyPrimaryCursor.moveToFirst() } returns false
        val emptyFallbackCursor = mockk<android.database.Cursor>(relaxed = true)
        every { emptyFallbackCursor.moveToFirst() } returns false

        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                match { it.contentEquals(arrayOf(DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR)) },
                any(), any(), isNull(), isNull(), isNull()
            )
        } returns emptyPrimaryCursor
        every {
            mockDb.query(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                match { it.contentEquals(arrayOf(DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE)) },
                any(), any(), isNull(), isNull(), isNull()
            )
        } returns emptyFallbackCursor

        assertEquals(1.0, manager.getCalibrationFactor(99L), 0.0001)
        verify(exactly = 1) { emptyPrimaryCursor.close() }
        verify(exactly = 1) { emptyFallbackCursor.close() }
    }

    @Test
    fun testSetInt_rejectsUnsupportedColumnAndUpdatesAllowedColumn_TST_DAT_044_3() {
        every { mockDb.update(any(), any(), any(), any()) } returns 1
        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        val setIntMethod = DevicesDatabaseManager::class.java.getDeclaredMethod(
            "setInt",
            Long::class.javaPrimitiveType,
            String::class.java,
            Int::class.javaPrimitiveType
        )
        setIntMethod.isAccessible = true

        // Allowed column succeeds
        setIntMethod.invoke(manager, 7L, DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE, 85)
        verify(exactly = 1) {
            mockDb.update(
                DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                any(),
                "${DevicesDatabaseManager.DevicesDbHelper.C_ID}=?",
                arrayOf("7")
            )
        }

        // Unsupported column fails fast with IllegalArgumentException (wrapped in InvocationTargetException via reflection)
        try {
            setIntMethod.invoke(manager, 7L, "unsupported_col", 1)
            org.junit.Assert.fail("Expected IllegalArgumentException for unsupported setInt column")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            assertTrue(
                "Cause must be IllegalArgumentException, got ${e.targetException}",
                e.targetException is IllegalArgumentException
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> uncheckedNull(): T = null as T

    // TST-CON-057.3: DevicesDatabaseManager.getDeviceIdAndNameLists gates HRM Polar Live-IMU by capability,
    // removes BIKE_POWER from SLOPE/VAM/ASCENT/DESCENT, preserves BIKE_POWER flags and HR/HRV HRMs, and handles partial cursors safely
    @Test
    fun testGetDeviceIdAndNameLists_capabilityGatesPolarHrmAndExcludesBikePowerFromSlope_TST_CON_057_3() {
        val h10Mac = "A0:9E:1A:10:10:10"
        val verityMac = "A0:9E:1A:20:20:20"
        val spoofedMac = "DE:AD:BE:EF:30:30"
        com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.resetForTesting()
        try {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordSdkDeviceType(
                null,
                h10Mac,
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.PolarDeviceType.H10
            )
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordSdkDeviceType(
                null,
                verityMac,
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE
            )
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordGattServiceCapabilities(
                null,
                spoofedMac,
                hasPmdService = false,
                hasPftpService = false
            )

            val cols = listOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
                DevicesDatabaseManager.DevicesDbHelper.NAME,
                DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME,
                DevicesDatabaseManager.DevicesDbHelper.BT_ADDRESS,
                DevicesDatabaseManager.DevicesDbHelper.POLAR_LIVE_IMU_ENABLED
            )
            val deviceRows = listOf(
                listOf(1L, "HRM", "BLUETOOTH_LE", "My Chest Strap", "", h10Mac, 1),
                listOf(2L, "HRM", "BLUETOOTH_LE", "My Armband", "", verityMac, 1),
                listOf(3L, "HRM", "ANT_PLUS", "Polar H10 ANT+", "Polar", null, 1),
                listOf(4L, "HRM", "BLUETOOTH_LE", "Wahoo TICKR", "Wahoo", "11:22:33:44:55:66", 1),
                listOf(5L, "HRM", "BLUETOOTH_LE", "Polar H10 Fake", "Polar", spoofedMac, 1),
                listOf(6L, "RUN_SPEED", "BLUETOOTH_LE", "Stryd Pod", "Stryd", "22:33:44:55:66:77", 0),
                listOf(7L, "BIKE_POWER", "ANT_PLUS", "Assioma Duo", "Favero", null, 0),
                listOf(8L, "ALTITUDE_AND_SLOPE_ATT_FUSED", "SMARTPHONE", "ATT Fused Alt", "Google", null, 0)
            )
            every {
                mockDb.query(
                    DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                    isNull(), isNull(), isNull(), isNull(), isNull(), isNull()
                )
            } answers { MockCursorFactory.create(cols, deviceRows) }

            val powerFlags = com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper.addCrankRevolutionDataFlag(0)
            every {
                mockDb.query(
                    DevicesDatabaseManager.DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS_TABLE,
                    isNull(), any(), any(), isNull(), isNull(), isNull()
                )
            } answers {
                MockCursorFactory.create(
                    listOf(DevicesDatabaseManager.DevicesDbHelper.BIKE_POWER_SENSOR_FLAGS),
                    listOf(listOf(powerFlags))
                )
            }

            val manager = object : DevicesDatabaseManager(mockContext) {
                override val database: SQLiteDatabase get() = mockDb
            }

            // CADENCE: H10 (1), Verity Sense (2), Stryd (6), Crank Bike Power (7), unified ATT Fused (8)
            val cadence = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.CADENCE)
            assertEquals(listOf(1L, 2L, 6L, 7L, 8L), cadence.deviceIds.toList())

            // STRIDES: BLE H10 (1), BLE Verity Sense (2), Stryd (6), unified ATT Fused (8)
            val strides = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.STRIDES)
            assertEquals(listOf(1L, 2L, 6L, 8L), strides.deviceIds.toList())

            // VERTICAL_OSCILLATION & GROUND_CONTACT_TIME: BLE H10 (1) and unified ATT Fused (8) (REQ-FIL-067.4)
            val vo = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.VERTICAL_OSCILLATION)
            val gct = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.GROUND_CONTACT_TIME)
            assertEquals(listOf(1L, 8L), vo.deviceIds.toList())
            assertEquals(listOf(1L, 8L), gct.deviceIds.toList())

            // SLOPE / VERTICAL_SPEED / ASCENT / DESCENT: ATT Fused Alt (8) ONLY — BIKE_POWER (7) excluded
            for (slopeMetric in listOf(
                com.atrainingtracker.banalservice.sensor.SensorType.SLOPE,
                com.atrainingtracker.banalservice.sensor.SensorType.VERTICAL_SPEED,
                com.atrainingtracker.banalservice.sensor.SensorType.ASCENT,
                com.atrainingtracker.banalservice.sensor.SensorType.DESCENT
            )) {
                val list = manager.getDeviceIdAndNameLists(slopeMetric)
                assertEquals("BIKE_POWER must be excluded for $slopeMetric", listOf(8L), list.deviceIds.toList())
            }

            // HR & HRV_RMSSD: ALL 5 HRM rows (1..5) preserved (REQ-HRV-050.1)
            assertEquals(
                listOf(1L, 2L, 3L, 4L, 5L),
                manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.HR).deviceIds.toList()
            )
            assertEquals(
                listOf(1L, 2L, 3L, 4L, 5L),
                manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.HRV_RMSSD).deviceIds.toList()
            )

            // Partial-column cursor safety: missing PROTOCOL/MANUFACTURER_NAME/BT_ADDRESS columns never crash
            val minimalCols = listOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.NAME
            )
            every {
                mockDb.query(
                    DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                    isNull(), isNull(), isNull(), isNull(), isNull(), isNull()
                )
            } answers { MockCursorFactory.create(minimalCols, listOf(listOf(99L, "HRM", "Polar H10 Minimal"))) }
            val minimalCadence = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.CADENCE)
            assertTrue("Missing PROTOCOL column must safely exclude HRM from Live-IMU without throwing", minimalCadence.deviceIds.isEmpty())
            val minimalHr = manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.HR)
            assertEquals(listOf(99L), minimalHr.deviceIds.toList())
        } finally {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.resetForTesting()
        }
    }

    // TST-CON-064.3: DevicesDatabaseManager.getDeviceIdAndNameLists requires POLAR_LIVE_IMU_ENABLED == 1
    // for CADENCE/STRIDES/VO/GCT while preserving HR/HRV_RMSSD when POLAR_LIVE_IMU_ENABLED == 0
    @Test
    fun testGetDeviceIdAndNameLists_requiresPolarLiveImuOptIn_TST_CON_064_3() {
        val h10OptedInMac = "A0:9E:1A:41:41:41"
        val h10DisabledMac = "A0:9E:1A:42:42:42"
        val verityDisabledMac = "A0:9E:1A:43:43:43"
        try {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordSdkDeviceType(
                null, h10OptedInMac,
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.PolarDeviceType.H10
            )
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordSdkDeviceType(
                null, h10DisabledMac,
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.PolarDeviceType.H10
            )
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.recordSdkDeviceType(
                null, verityDisabledMac,
                com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.PolarDeviceType.VERITY_SENSE
            )

            val cols = listOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE,
                DevicesDatabaseManager.DevicesDbHelper.PROTOCOL,
                DevicesDatabaseManager.DevicesDbHelper.NAME,
                DevicesDatabaseManager.DevicesDbHelper.MANUFACTURER_NAME,
                DevicesDatabaseManager.DevicesDbHelper.BT_ADDRESS,
                DevicesDatabaseManager.DevicesDbHelper.POLAR_LIVE_IMU_ENABLED
            )
            val rows = listOf(
                listOf(10L, "HRM", "BLUETOOTH_LE", "H10 Opted-In", "Polar", h10OptedInMac, 1),
                listOf(11L, "HRM", "BLUETOOTH_LE", "H10 Disabled", "Polar", h10DisabledMac, 0),
                listOf(12L, "HRM", "BLUETOOTH_LE", "Verity Disabled", "Polar", verityDisabledMac, 0),
                listOf(13L, "HRM", "BLUETOOTH_LE", "H10 Null IMU", "Polar", "A0:9E:1A:44:44:44", null)
            )
            every {
                mockDb.query(
                    DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                    isNull(), isNull(), isNull(), isNull(), isNull(), isNull()
                )
            } answers { MockCursorFactory.create(cols, rows) }

            val manager = object : DevicesDatabaseManager(mockContext) {
                override val database: SQLiteDatabase get() = mockDb
            }

            for (imuMetric in listOf(
                com.atrainingtracker.banalservice.sensor.SensorType.CADENCE,
                com.atrainingtracker.banalservice.sensor.SensorType.STRIDES,
                com.atrainingtracker.banalservice.sensor.SensorType.VERTICAL_OSCILLATION,
                com.atrainingtracker.banalservice.sensor.SensorType.GROUND_CONTACT_TIME
            )) {
                assertEquals(
                    "Only POLAR_LIVE_IMU_ENABLED=1 row may pass for $imuMetric",
                    listOf(10L),
                    manager.getDeviceIdAndNameLists(imuMetric).deviceIds.toList()
                )
            }

            assertEquals(
                listOf(10L, 11L, 12L, 13L),
                manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.HR).deviceIds.toList()
            )
            assertEquals(
                listOf(10L, 11L, 12L, 13L),
                manager.getDeviceIdAndNameLists(com.atrainingtracker.banalservice.sensor.SensorType.HRV_RMSSD).deviceIds.toList()
            )
        } finally {
            com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineCapabilityStore.resetForTesting()
        }
    }

    @Test
    @Tst("TST-CON-086.3")
    fun setBatteryPercentage_andInserts_enforceStrict0To100GuardsAndNormalizeInvalidToMinusOne_tstCon086_3() {
        val notified = mutableListOf<Pair<Long, Int>>()
        DevicesDatabaseManager.setBatteryUpdateListener { id, pct -> notified.add(id to pct) }
        try {
            val manager = object : DevicesDatabaseManager(mockContext) {
                override val database: SQLiteDatabase get() = mockDb
            }
            for (invalid in listOf(-5, -1, 101, 255)) {
                manager.setBatteryPercentage(42L, invalid)
            }
            verify(exactly = 0) { mockDb.update(any(), any(), any(), any()) }
            assertTrue("Invalid percentages must not notify BatteryUpdateListener", notified.isEmpty())

            manager.setBatteryPercentage(42L, 0)
            manager.setBatteryPercentage(42L, 100)
            verify(exactly = 2) { mockDb.update(eq(DevicesDatabaseManager.DevicesDbHelper.DEVICES), any(), any(), any()) }
            assertEquals(listOf(42L to 0, 42L to 100), notified)
        } finally {
            DevicesDatabaseManager.setBatteryUpdateListener(null)
        }
    }

    @Test
    @Tst("TST-CON-086.4")
    fun getCriticalBatteryDevices_rejectsNegativeThresholdAndClampsUpperBoundTo100_tstCon086_4() {
        val manager = object : DevicesDatabaseManager(mockContext) {
            override val database: SQLiteDatabase get() = mockDb
        }

        // Negative threshold short-circuits without querying SQLite
        assertTrue(manager.getCriticalBatteryDevices(-1).isEmpty())
        verify(exactly = 0) { mockDb.query(any(), any(), any(), any(), any(), any(), any()) }

        // Threshold > 100 is clamped to "100" so legacy out-of-range rows (e.g. 255) are never returned
        val argsSlot = slot<Array<String>>()
        val emptyCursor = MockCursorFactory.create(
            columns = listOf(
                DevicesDatabaseManager.DevicesDbHelper.C_ID,
                DevicesDatabaseManager.DevicesDbHelper.NAME,
                DevicesDatabaseManager.DevicesDbHelper.LAST_BATTERY_PERCENTAGE
            ),
            rows = emptyList()
        )
        every {
            mockDb.query(
                eq(DevicesDatabaseManager.DevicesDbHelper.DEVICES),
                isNull(),
                any<String>(),
                capture(argsSlot),
                isNull(),
                isNull(),
                isNull()
            )
        } returns emptyCursor

        manager.getCriticalBatteryDevices(255)
        assertEquals("100", argsSlot.captured[0])
        verify(exactly = 1) { emptyCursor.close() }
    }
}
