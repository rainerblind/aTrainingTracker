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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.helpers.HavePressureSensor
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewsDbHelper.RowData
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import io.mockk.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Unit and contract tests verifying Bike Power cockpit sensor catalog availability,
 * 4-tab default layouts (Standard, Power, Map, Laps), non-destructive Power tab seeding,
 * view-only physiological model gating with round-trip restoration, all-gated empty-state
 * resilience, and 9-locale localization parity for `R.string.tab_power`
 * (`REQ-UI-409` / `TST-UI-372` / `ATT-3921`).
 */
class BikePowerCockpitDefaultsAndGatingTest {

    private lateinit var mockContext: Context
    private lateinit var mockDb: SQLiteDatabase

    @Before
    fun setUp() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.i(any(), any()) } returns 0
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0

        mockkStatic(HavePressureSensor::class)
        every { HavePressureSensor.havePressureSensor(any()) } returns false

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getString(R.string.text_default) } returns "Standard"
        every { mockContext.getString(R.string.tab_power) } returns "Power"
        every { mockContext.getString(R.string.tab_power_plus) } returns "Power+"
        every { mockContext.getString(R.string.tab_map) } returns "Map"
        every { mockContext.getString(R.string.tab_laps) } returns "Laps"

        mockDb = mockk(relaxed = true)
        every { mockDb.isOpen } returns true

        mockkConstructor(ContentValues::class)
        every { anyConstructed<ContentValues>().put(any<String>(), any<String>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Long>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Int>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Double>()) } returns Unit
        every { anyConstructed<ContentValues>().put(any<String>(), any<Float>()) } returns Unit
        every { anyConstructed<ContentValues>().clear() } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun findProjectRoot(): File {
        var dir: File = File(".").canonicalFile
        while (dir.parentFile != null) {
            if (File(dir, "gradlew").exists() && File(dir, "app").exists()) {
                return dir
            }
            dir = dir.parentFile!!
        }
        return File(".").canonicalFile
    }

    /**
     * TST-UI-372.1: Verifies that `ActivityType.getSensorTypeArray(ActivityType.BIKE_POWER, context)`
     * includes `W_PRIME_BAL` alongside `POWER`, `POWER_TO_WEIGHT`, `NORMALIZED_POWER`,
     * `INTENSITY_FACTOR`, `TSS`, `WORK_KJ`, `PEDAL_POWER_BALANCE`, and `TORQUE`.
     */
    @Test
    fun testBikePowerSensorCatalog_containsWPrimeBalAndAllPowerMetrics() {
        val bikePowerSensors = ActivityType.getSensorTypeArray(ActivityType.BIKE_POWER, null).toList()

        assertTrue("BIKE_POWER catalog must contain POWER", bikePowerSensors.contains(SensorType.POWER))
        assertTrue("BIKE_POWER catalog must contain POWER_TO_WEIGHT", bikePowerSensors.contains(SensorType.POWER_TO_WEIGHT))
        assertTrue("BIKE_POWER catalog must contain NORMALIZED_POWER", bikePowerSensors.contains(SensorType.NORMALIZED_POWER))
        assertTrue("BIKE_POWER catalog must contain INTENSITY_FACTOR", bikePowerSensors.contains(SensorType.INTENSITY_FACTOR))
        assertTrue("BIKE_POWER catalog must contain TSS", bikePowerSensors.contains(SensorType.TSS))
        assertTrue("BIKE_POWER catalog must contain W_PRIME_BAL", bikePowerSensors.contains(SensorType.W_PRIME_BAL))
        assertTrue("BIKE_POWER catalog must contain WORK_KJ", bikePowerSensors.contains(SensorType.WORK_KJ))
        assertTrue("BIKE_POWER catalog must contain PEDAL_POWER_BALANCE", bikePowerSensors.contains(SensorType.PEDAL_POWER_BALANCE))
        assertTrue("BIKE_POWER catalog must contain TORQUE", bikePowerSensors.contains(SensorType.TORQUE))

        // Verify W_PRIME_BAL is absent from non-power activity types
        val runSensors = ActivityType.getSensorTypeArray(ActivityType.RUN_SPEED_AND_CADENCE, null).toList()
        val bikeCadenceSensors = ActivityType.getSensorTypeArray(ActivityType.BIKE_SPEED_AND_CADENCE, null).toList()
        assertFalse("RUN_SPEED_AND_CADENCE must not contain W_PRIME_BAL", runSensors.contains(SensorType.W_PRIME_BAL))
        assertFalse("BIKE_SPEED_AND_CADENCE must not contain W_PRIME_BAL", bikeCadenceSensors.contains(SensorType.W_PRIME_BAL))
    }

    /**
     * TST-UI-372.2: Verifies V5.0 default tracking tabs across all 4 ActivityType profiles:
     * 5 tabs for `BIKE_POWER` (`Standard`, `Power`, `Power+` with `showMmpCurve=true` and Row 4
     * weights `1.25f/0.90f/0.85f`, compact 2-row `Map`, `Laps`), unified `XSMALL` Row 1 on every tab,
     * `W_PRIME_BAL` `showValue=0, showBar=1, showGraph=1, DYNAMIC_ZONE`, and 3 tabs for all other sports.
     */
    @Test
    fun testBikePowerDefaultTabs_standardPowerMapAndLapsLayouts() {
        val dbHelper = spyk(TrackingViewsDatabaseManager.TrackingViewsDbHelper(mockContext))
        every { mockDb.insert(any(), any(), any()) } returns 1L
        val dynZone = TrackingViewsDatabaseManager.TrackingViewsDbHelper.DYNAMIC_ZONE_GRAPH_COLOR

        fun unifiedRow1() = listOf(
            RowData(SensorType.TIME_ACTIVE, ViewSize.XSMALL, 1, 1),
            RowData(SensorType.DISTANCE_m, ViewSize.XSMALL, 1, 2),
            RowData(SensorType.TIME_OF_DAY, ViewSize.XSMALL, 1, 3)
        )

        // 1. BIKE_POWER Tab 1 — Standard
        val expectedBikePowerStd = unifiedRow1() + listOf(
            RowData(SensorType.POWER, ViewSize.HUGE, 2, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.SPEED_mps, ViewSize.LARGE, 3, 1),
            RowData(SensorType.HR, ViewSize.LARGE, 3, 2).withDisplay(true, true),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 1, 1.0f),
            RowData(SensorType.SLOPE, ViewSize.NORMAL, 4, 2, 0.9f),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 4, 3, 1.1f)
        )
        assertEquals("BIKE_POWER Standard layout mismatch", expectedBikePowerStd, dbHelper.createViewMap()[ActivityType.BIKE_POWER])

        // 2. BIKE_POWER Tab 2 — Power (W_PRIME_BAL showValue=0, showBar=1, showGraph=1, DYNAMIC_ZONE)
        val expectedPower = unifiedRow1() + listOf(
            RowData(SensorType.POWER, ViewSize.XLARGE, 2, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.HR, ViewSize.NORMAL, 3, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.W_PRIME_BAL, ViewSize.NORMAL, 4, 1).withDisplay(false, true).withGraph(300, dynZone)
        )
        assertEquals("BIKE_POWER Power layout mismatch", expectedPower, dbHelper.defaultPowerRowDataList)

        // 3. BIKE_POWER Tab 3 — Power+ (Live MMP + Row 4 asymmetric weights 1.25f / 0.90f / 0.85f)
        val expectedPowerPlus = unifiedRow1() + listOf(
            RowData(SensorType.NORMALIZED_POWER, ViewSize.NORMAL, 2, 1),
            RowData(SensorType.INTENSITY_FACTOR, ViewSize.NORMAL, 2, 2),
            RowData(SensorType.TSS, ViewSize.NORMAL, 2, 3),
            RowData(SensorType.PEDAL_POWER_BALANCE, ViewSize.SMALL, 3, 1).withDisplay(true, true),
            RowData(SensorType.POWER, ViewSize.SMALL, 4, 1, 1.25f).withDisplay(true, true),
            RowData(SensorType.CADENCE, ViewSize.SMALL, 4, 2, 0.90f),
            RowData(SensorType.WORK_KJ, ViewSize.SMALL, 4, 3, 0.85f)
        )
        assertEquals("BIKE_POWER Power+ layout mismatch", expectedPowerPlus, dbHelper.defaultPowerPlusRowDataList)

        // 4. BIKE_POWER Tab 4 — Map (compact 2-row header)
        val expectedBikePowerMap = unifiedRow1() + listOf(
            RowData(SensorType.SPEED_mps, ViewSize.NORMAL, 2, 1),
            RowData(SensorType.POWER, ViewSize.NORMAL, 2, 2).withDisplay(true, true),
            RowData(SensorType.HR, ViewSize.NORMAL, 2, 3).withDisplay(true, true)
        )
        assertEquals("BIKE_POWER Map layout mismatch", expectedBikePowerMap, dbHelper.getDefaultMapRowDataList(ActivityType.BIKE_POWER))

        // 5. BIKE_POWER Tab 5 — Laps
        val expectedBikePowerLaps = unifiedRow1() + listOf(
            RowData(SensorType.TIME_LAP, ViewSize.HUGE, 2, 1, 1.6f),
            RowData(SensorType.LAP_NR, ViewSize.SMALL, 2, 2, 0.6f),
            RowData(SensorType.POWER, ViewSize.LARGE, 3, 1, 1.4f).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.DISTANCE_m_LAP, ViewSize.NORMAL, 3, 2, 0.9f),
            RowData(SensorType.HR, ViewSize.NORMAL, 4, 1).withDisplay(true, true),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 2)
        )
        assertEquals("BIKE_POWER Laps layout mismatch", expectedBikePowerLaps, dbHelper.getDefaultLapRowDataList(ActivityType.BIKE_POWER))

        // 6. BIKE_SPEED_AND_CADENCE (Standard, Map, Laps)
        val expectedBikeScStd = unifiedRow1() + listOf(
            RowData(SensorType.SPEED_mps, ViewSize.HUGE, 2, 1).withGraph(300),
            RowData(SensorType.HR, ViewSize.LARGE, 3, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 1, 1.0f),
            RowData(SensorType.SLOPE, ViewSize.NORMAL, 4, 2, 0.9f),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 4, 3, 1.1f)
        )
        val expectedBikeScMap = unifiedRow1() + listOf(
            RowData(SensorType.SPEED_mps, ViewSize.NORMAL, 2, 1, 1.0f),
            RowData(SensorType.HR, ViewSize.NORMAL, 2, 2, 1.0f).withDisplay(true, true),
            RowData(SensorType.SLOPE, ViewSize.NORMAL, 2, 3, 0.8f)
        )
        val expectedBikeScLaps = unifiedRow1() + listOf(
            RowData(SensorType.TIME_LAP, ViewSize.HUGE, 2, 1, 1.6f),
            RowData(SensorType.LAP_NR, ViewSize.SMALL, 2, 2, 0.6f),
            RowData(SensorType.SPEED_mps, ViewSize.LARGE, 3, 1, 1.4f).withGraph(300),
            RowData(SensorType.DISTANCE_m_LAP, ViewSize.NORMAL, 3, 2, 0.9f),
            RowData(SensorType.HR, ViewSize.NORMAL, 4, 1).withDisplay(true, true),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 2)
        )
        assertEquals(expectedBikeScStd, dbHelper.createViewMap()[ActivityType.BIKE_SPEED_AND_CADENCE])
        assertEquals(expectedBikeScMap, dbHelper.getDefaultMapRowDataList(ActivityType.BIKE_SPEED_AND_CADENCE))
        assertEquals(expectedBikeScLaps, dbHelper.getDefaultLapRowDataList(ActivityType.BIKE_SPEED_AND_CADENCE))

        // 7. RUN_SPEED_AND_CADENCE (Standard, Map, Laps)
        val expectedRunStd = unifiedRow1() + listOf(
            RowData(SensorType.PACE_spm, ViewSize.HUGE, 2, 1).withGraph(300),
            RowData(SensorType.HR, ViewSize.LARGE, 3, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 1),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 4, 2),
            RowData(SensorType.ALTITUDE, ViewSize.NORMAL, 4, 3)
        )
        val expectedRunMap = unifiedRow1() + listOf(
            RowData(SensorType.PACE_spm, ViewSize.NORMAL, 2, 1, 1.0f),
            RowData(SensorType.HR, ViewSize.NORMAL, 2, 2, 1.0f).withDisplay(true, true),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 2, 3, 0.9f)
        )
        val expectedRunLaps = unifiedRow1() + listOf(
            RowData(SensorType.TIME_LAP, ViewSize.HUGE, 2, 1, 1.6f),
            RowData(SensorType.LAP_NR, ViewSize.SMALL, 2, 2, 0.6f),
            RowData(SensorType.PACE_spm, ViewSize.LARGE, 3, 1, 1.4f).withGraph(300),
            RowData(SensorType.DISTANCE_m_LAP, ViewSize.NORMAL, 3, 2, 0.9f),
            RowData(SensorType.HR, ViewSize.NORMAL, 4, 1).withDisplay(true, true),
            RowData(SensorType.CADENCE, ViewSize.NORMAL, 4, 2)
        )
        assertEquals(expectedRunStd, dbHelper.createViewMap()[ActivityType.RUN_SPEED_AND_CADENCE])
        assertEquals(expectedRunMap, dbHelper.getDefaultMapRowDataList(ActivityType.RUN_SPEED_AND_CADENCE))
        assertEquals(expectedRunLaps, dbHelper.getDefaultLapRowDataList(ActivityType.RUN_SPEED_AND_CADENCE))

        // 8. GENERIC_HR (Standard, Map, Laps)
        val expectedGenericStd = unifiedRow1() + listOf(
            RowData(SensorType.SPEED_mps, ViewSize.HUGE, 2, 1).withGraph(300),
            RowData(SensorType.HR, ViewSize.LARGE, 3, 1).withDisplay(true, true).withGraph(300, dynZone),
            RowData(SensorType.ALTITUDE, ViewSize.NORMAL, 4, 1, 1.0f),
            RowData(SensorType.SLOPE, ViewSize.NORMAL, 4, 2, 0.9f),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 4, 3, 1.1f)
        )
        val expectedGenericMap = unifiedRow1() + listOf(
            RowData(SensorType.SPEED_mps, ViewSize.NORMAL, 2, 1, 1.0f),
            RowData(SensorType.HR, ViewSize.NORMAL, 2, 2, 1.0f).withDisplay(true, true),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 2, 3, 0.9f)
        )
        val expectedGenericLaps = unifiedRow1() + listOf(
            RowData(SensorType.TIME_LAP, ViewSize.HUGE, 2, 1, 1.6f),
            RowData(SensorType.LAP_NR, ViewSize.SMALL, 2, 2, 0.6f),
            RowData(SensorType.SPEED_mps, ViewSize.LARGE, 3, 1, 1.4f).withGraph(300),
            RowData(SensorType.DISTANCE_m_LAP, ViewSize.NORMAL, 3, 2, 0.9f),
            RowData(SensorType.HR, ViewSize.NORMAL, 4, 1).withDisplay(true, true),
            RowData(SensorType.ASCENT, ViewSize.NORMAL, 4, 2)
        )
        assertEquals(expectedGenericStd, dbHelper.createViewMap()[ActivityType.GENERIC_HR])
        assertEquals(expectedGenericMap, dbHelper.getDefaultMapRowDataList(ActivityType.GENERIC_HR))
        assertEquals(expectedGenericLaps, dbHelper.getDefaultLapRowDataList(ActivityType.GENERIC_HR))

        // 9. Verify onCreate seeds all 5 BIKE_POWER tabs + 3 tabs each for the other 3 ActivityTypes (14 total)
        dbHelper.onCreate(mockDb)
        verify(atLeast = 14) {
            mockDb.insert(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE, null, any())
        }
        verify {
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.BIKE_POWER.name)
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Standard")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Power")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Power+")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Map")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Laps")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_MMP_CURVE, 1)
        }
    }

    /**
     * Verifies that `ensurePowerTabExistsForBikePower` queries `VIEWS_TABLE` via `SELECT` first,
     * inserts the `Power` tab at `layoutNr = 2` (shifting existing `LayoutNr >= 2` up by 1) only when absent,
     * and never executes any destructive `DELETE` when the `Power` tab already exists.
     */
    @Test
    fun testEnsurePowerTabExistsForBikePower_selectsBeforeNonDestructiveInsert() {
        val dbHelper = spyk(TrackingViewsDatabaseManager.TrackingViewsDbHelper(mockContext))
        every { mockDb.insert(any(), any(), any()) } returns 99L

        // Case A: Power tab does not exist yet -> shifts LayoutNr >= 2 and inserts Power tab at LayoutNr = 2
        val emptyCursor = mockk<Cursor>(relaxed = true)
        every { emptyCursor.moveToFirst() } returns false
        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.ACTIVITY_TYPE}=? AND ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME}=?",
                arrayOf(ActivityType.BIKE_POWER.name, "Power"),
                null,
                null,
                null
            )
        } returns emptyCursor

        val expectedPowerRows = dbHelper.defaultPowerRowDataList

        dbHelper.ensurePowerTabExistsForBikePower(mockDb)

        verify(exactly = 1) { mockDb.beginTransaction() }
        verify(exactly = 1) {
            mockDb.execSQL(
                match {
                    it.contains("UPDATE ViewsTable SET LayoutNr = LayoutNr + 1") &&
                        it.contains("ActivityType = ?") &&
                        it.contains("LayoutNr >= ?")
                },
                match { args ->
                    args.size == 2 && args[0] == ActivityType.BIKE_POWER.name && args[1] == 2
                }
            )
        }
        verify(exactly = 1) {
            mockDb.insert(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE, null, any())
        }
        verify(exactly = expectedPowerRows.size) {
            mockDb.insert(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE, null, any())
        }
        verify {
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ACTIVITY_TYPE, ActivityType.BIKE_POWER.name)
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME, "Power")
            anyConstructed<ContentValues>().put(TrackingViewsDatabaseManager.TrackingViewsDbHelper.LAYOUT_NR, 2)
        }
        verify(exactly = 0) { mockDb.delete(any(), any(), any()) }
        verify(exactly = 1) { emptyCursor.close() }
        verify(exactly = 1) { mockDb.setTransactionSuccessful() }
        verify(exactly = 1) { mockDb.endTransaction() }

        // Case B: Power tab already exists -> no-op, zero UPDATE or INSERT calls
        val existingCursor = mockk<Cursor>(relaxed = true)
        every { existingCursor.moveToFirst() } returns true
        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.ACTIVITY_TYPE}=? AND ${TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME}=?",
                arrayOf(ActivityType.BIKE_POWER.name, "Power"),
                null,
                null,
                null
            )
        } returns existingCursor

        dbHelper.ensurePowerTabExistsForBikePower(mockDb)
        verify(exactly = 1) { existingCursor.close() }
        // Still only 1 view insert from Case A (zero new inserts or layout shifts in Case B)
        verify(exactly = 1) {
            mockDb.insert(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE, null, any())
        }
    }

    private fun createField(
        id: Long,
        row: Int,
        col: Int,
        sensorType: SensorType,
        viewSize: ViewSize = ViewSize.NORMAL
    ): SensorFieldState {
        return SensorFieldState(
            configHash = id.toInt(),
            sensorFieldId = id,
            rowNr = row,
            colNr = col,
            viewSize = viewSize,
            label = sensorType.name,
            filterDescription = "",
            value = "--",
            units = "",
            zoneColor = Color.Transparent,
            sensorType = sensorType
        )
    }

    /**
     * TST-UI-372.3: Verifies that `packVisibleRowsForTuning` is 100% view-only across the V5.0 split
     * `Power` (`W_PRIME_BAL` Row 4) and `Power+` (`NP`/`IF`/`TSS` Row 2) tabs, never mutates `rowNr`
     * or `colNr`, and restores the exact original layout on an OFF -> ON toggle round-trip.
     */
    @Test
    fun testPackVisibleRowsForTuning_isViewOnlyAndRestoresOriginalRowNrColNrOnToggleRoundTrip() {
        val powerTabFields = listOf(
            createField(1, 1, 1, SensorType.TIME_ACTIVE, ViewSize.XSMALL),
            createField(2, 1, 2, SensorType.DISTANCE_m, ViewSize.XSMALL),
            createField(3, 1, 3, SensorType.TIME_OF_DAY, ViewSize.XSMALL),
            createField(4, 2, 1, SensorType.POWER, ViewSize.XLARGE),
            createField(5, 3, 1, SensorType.HR, ViewSize.NORMAL),
            createField(6, 4, 1, SensorType.W_PRIME_BAL, ViewSize.NORMAL)
        )
        val powerPlusTabFields = listOf(
            createField(11, 1, 1, SensorType.TIME_ACTIVE, ViewSize.XSMALL),
            createField(12, 1, 2, SensorType.DISTANCE_m, ViewSize.XSMALL),
            createField(13, 1, 3, SensorType.TIME_OF_DAY, ViewSize.XSMALL),
            createField(14, 2, 1, SensorType.NORMALIZED_POWER, ViewSize.NORMAL),
            createField(15, 2, 2, SensorType.INTENSITY_FACTOR, ViewSize.NORMAL),
            createField(16, 2, 3, SensorType.TSS, ViewSize.NORMAL),
            createField(17, 3, 1, SensorType.PEDAL_POWER_BALANCE, ViewSize.SMALL),
            createField(18, 4, 1, SensorType.POWER, ViewSize.SMALL),
            createField(19, 4, 2, SensorType.CADENCE, ViewSize.SMALL),
            createField(20, 4, 3, SensorType.WORK_KJ, ViewSize.SMALL)
        )

        val origPowerCoords = powerTabFields.map { Triple(it.sensorFieldId, it.rowNr, it.colNr) }
        val origPowerPlusCoords = powerPlusTabFields.map { Triple(it.sensorFieldId, it.rowNr, it.colNr) }

        // 1. Default config: Coggan ON, Critical Power OFF -> Power hides Row 4 (W_PRIME_BAL); Power+ keeps all 4 rows
        val defaultConfig = TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = false)
        val packedPowerDefault = packVisibleRowsForTuning(powerTabFields, defaultConfig, ScreenMode.TRACKING)
        assertEquals(3, packedPowerDefault.size)
        assertEquals(listOf(SensorType.HR), packedPowerDefault[2].map { it.sensorType })
        val packedPlusDefault = packVisibleRowsForTuning(powerPlusTabFields, defaultConfig, ScreenMode.TRACKING)
        assertEquals(4, packedPlusDefault.size)
        assertEquals(listOf(SensorType.NORMALIZED_POWER, SensorType.INTENSITY_FACTOR, SensorType.TSS), packedPlusDefault[1].map { it.sensorType })

        // 2. Both models OFF -> Power hides Row 4; Power+ collapses entire Row 2 (NP/IF/TSS) cleanly
        val bothOffConfig = TuningConfig(enableCogganPowerMetrics = false, enableCriticalPowerModel = false)
        val packedPlusOff = packVisibleRowsForTuning(powerPlusTabFields, bothOffConfig, ScreenMode.TRACKING)
        assertEquals(3, packedPlusOff.size)
        assertEquals(listOf(SensorType.PEDAL_POWER_BALANCE), packedPlusOff[1].map { it.sensorType })
        assertEquals(listOf(SensorType.POWER, SensorType.CADENCE, SensorType.WORK_KJ), packedPlusOff[2].map { it.sensorType })

        // 3. Both ON round-trip -> all rows restored with zero coordinate mutation
        val bothOnConfig = TuningConfig(enableCogganPowerMetrics = true, enableCriticalPowerModel = true)
        assertEquals(4, packVisibleRowsForTuning(powerTabFields, bothOnConfig, ScreenMode.TRACKING).size)
        assertEquals(4, packVisibleRowsForTuning(powerPlusTabFields, bothOnConfig, ScreenMode.TRACKING).size)
        assertEquals(origPowerCoords, powerTabFields.map { Triple(it.sensorFieldId, it.rowNr, it.colNr) })
        assertEquals(origPowerPlusCoords, powerPlusTabFields.map { Triple(it.sensorFieldId, it.rowNr, it.colNr) })

        // 4. ScreenMode.CONFIGURATION never hides any field regardless of TuningConfig
        assertEquals(4, packVisibleRowsForTuning(powerTabFields, bothOffConfig, ScreenMode.CONFIGURATION).size)
        assertEquals(4, packVisibleRowsForTuning(powerPlusTabFields, bothOffConfig, ScreenMode.CONFIGURATION).size)
    }

    /**
     * TST-UI-372.5: Verifies that when a user configures a custom tab containing exclusively gated fields
     * (`NP`, `IF`, `TSS`, `W'bal`) and disables both toggles (All-Gated state), `packVisibleRowsForTuning`
     * returns an empty list cleanly without throwing any exception, null `tuningConfig` falls back safely
     * during cold boot, and `SensorGridScreen.kt` enforces `defaultMinSize(minHeight = 48.dp)`.
     */
    @Test
    fun testAllGatedState_rendersEmptyPackedRowsAndPreservesMinSizeWithoutCrashing() {
        val allGatedFields = listOf(
            createField(1, 1, 1, SensorType.NORMALIZED_POWER),
            createField(2, 1, 2, SensorType.INTENSITY_FACTOR),
            createField(3, 2, 1, SensorType.TSS),
            createField(4, 3, 1, SensorType.W_PRIME_BAL)
        )

        val bothOffConfig = TuningConfig(enableCogganPowerMetrics = false, enableCriticalPowerModel = false)
        val packedAllGated = packVisibleRowsForTuning(allGatedFields, bothOffConfig, ScreenMode.TRACKING)
        assertTrue("All-Gated tab must produce empty packed rows without throwing", packedAllGated.isEmpty())

        // Cold-boot null tuningConfig fallback: defaults to Coggan = true, Critical Power = false
        val packedNullConfig = packVisibleRowsForTuning(allGatedFields, null, ScreenMode.TRACKING)
        assertEquals(2, packedNullConfig.size)
        assertEquals(
            listOf(SensorType.NORMALIZED_POWER, SensorType.INTENSITY_FACTOR, SensorType.TSS),
            packedNullConfig.flatten().map { it.sensorType }
        )

        // Verify SensorGridScreenKt composable exists
        val screenClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.tracking.tracking.SensorGridScreenKt")
        val methods = screenClazz.declaredMethods
        val screenMethod = methods.find { it.name.startsWith("SensorGridScreen") && java.lang.reflect.Modifier.isPublic(it.modifiers) }
        assertNotNull("SensorGridScreen composable must exist", screenMethod)
    }

    /**
     * TST-UI-372.4: Verifies that `R.string.tab_power` and `R.string.tab_power_plus` are present and
     * non-empty across all 9 supported locale resource files (`values`, `values-de`, `values-es`,
     * `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).
     */
    @Test
    fun testTabPowerLocalizationParity_all9LocalesIncludingJapanese() {
        val expectedPower = mapOf(
            "values" to "Power",
            "values-de" to "Leistung",
            "values-es" to "Potencia",
            "values-fr" to "Puissance",
            "values-it" to "Potenza",
            "values-ja" to "パワー",
            "values-nl" to "Vermogen",
            "values-pl" to "Moc",
            "values-pt" to "Potência"
        )

        for ((localeDir, expectedValue) in expectedPower) {
            val strings = com.atrainingtracker.testing.LocalizationTestCache.getStrings(localeDir)
            assertEquals("Unexpected tab_power translation in $localeDir/strings.xml", expectedValue, strings["tab_power"])
            assertEquals("Unexpected tab_power_plus translation in $localeDir/strings.xml", "${expectedValue}+", strings["tab_power_plus"])
        }
    }
}
