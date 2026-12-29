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

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Field

/**
 * Unit test verifying null-safe and robust enum deserialization in TrackingViewsRepository
 * (REQ-UI-253, TST-UI-212).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingViewsRepositoryTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockContext: Context
    private lateinit var mockViewsDbManager: TrackingViewsDatabaseManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager
    private lateinit var mockDb: SQLiteDatabase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockContext = mockk(relaxed = true)
        mockDb = mockk(relaxed = true)
        mockViewsDbManager = mockk(relaxed = true)
        mockDevicesDbManager = mockk(relaxed = true)

        every { mockViewsDbManager.database } returns mockDb

        mockkStatic(TrackingViewsDatabaseManager::class)
        every { TrackingViewsDatabaseManager.getInstance(any()) } returns mockViewsDbManager

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0

        resetSingleton()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        resetSingleton()
    }

    private fun resetSingleton() {
        try {
            val field: Field = TrackingViewsRepository::class.java.getDeclaredField("INSTANCE")
            field.isAccessible = true
            field.set(null, null)
        } catch (_: Exception) {
        }
    }

    @Test
    fun fetchSensorFieldConfigs_handlesNullEnumValuesWithoutCrashing() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true
        every { cursor.moveToNext() } returns false

        // Column indices
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_ID) } returns 0
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR) } returns 2
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SENSOR_TYPE) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_TYPE) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_CONSTANT) } returns 5
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_SIZE) } returns 6
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SOURCE_DEVICE_ID) } returns 7

        // Return nulls for all string enums (simulating fresh install or missing DB columns)
        every { cursor.getLong(0) } returns 101L
        every { cursor.getInt(1) } returns 1
        every { cursor.getInt(2) } returns 1
        every { cursor.getString(3) } returns null // SENSOR_TYPE null
        every { cursor.getString(4) } returns null // FILTER_TYPE null
        every { cursor.getDouble(5) } returns 1.0
        every { cursor.getString(6) } returns null // VIEW_SIZE null -> caused ATT-2179 crash
        every { cursor.getLong(7) } returns 0L

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE,
                null,
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_ID}=?",
                arrayOf("1"),
                null,
                null,
                any()
            )
        } returns cursor

        val configs = repository.getSensorFieldConfigsForView(1L).first()

        assertEquals(1, configs.size)
        val config = configs[0]
        assertEquals(ViewSize.NORMAL, config.viewSize)
        assertEquals(SensorType.TIME_ACTIVE, config.sensorType)
        assertEquals(FilterType.INSTANTANEOUS, config.filterType)
    }

    @Test
    fun fetchSensorFieldConfigs_handlesInvalidEnumValuesGracefully() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true
        every { cursor.moveToNext() } returns false

        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_ID) } returns 0
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR) } returns 2
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SENSOR_TYPE) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_TYPE) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_CONSTANT) } returns 5
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_SIZE) } returns 6
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SOURCE_DEVICE_ID) } returns 7

        every { cursor.getLong(0) } returns 102L
        every { cursor.getInt(1) } returns 1
        every { cursor.getInt(2) } returns 1
        every { cursor.getString(3) } returns "NON_EXISTENT_SENSOR"
        every { cursor.getString(4) } returns "UNKNOWN_FILTER"
        every { cursor.getDouble(5) } returns 0.0
        every { cursor.getString(6) } returns "GIANT_NOT_AN_ENUM"
        every { cursor.getLong(7) } returns 0L

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE,
                null,
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_ID}=?",
                arrayOf("1"),
                null,
                null,
                any()
            )
        } returns cursor

        val configs = repository.getSensorFieldConfigsForView(1L).first()

        assertEquals(1, configs.size)
        val config = configs[0]
        assertEquals(ViewSize.NORMAL, config.viewSize)
        assertEquals(SensorType.TIME_ACTIVE, config.sensorType)
        assertEquals(FilterType.INSTANTANEOUS, config.filterType)
    }

    @Test
    fun fetchSingleSensorFieldConfig_handlesNullEnumValues() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true

        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_SIZE) } returns 6
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SOURCE_DEVICE_ID) } returns 7
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SENSOR_TYPE) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_TYPE) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_CONSTANT) } returns 5
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR) } returns 2

        every { cursor.getString(6) } returns null
        every { cursor.getLong(7) } returns 0L
        every { cursor.getString(3) } returns null
        every { cursor.getString(4) } returns null
        every { cursor.getDouble(5) } returns 2.5
        every { cursor.getInt(1) } returns 2
        every { cursor.getInt(2) } returns 1

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE,
                null,
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_ID}=?",
                arrayOf("200"),
                null,
                null,
                null
            )
        } returns cursor

        val config = repository.getSensorFieldConfig(200L).first()

        assertNotNull(config)
        assertEquals(ViewSize.NORMAL, config!!.viewSize)
        assertEquals(SensorType.TIME_ACTIVE, config.sensorType)
        assertEquals(FilterType.INSTANTANEOUS, config.filterType)
    }

    @Test
    fun fetchSensorFieldConfigs_mapsColWeightSymmetrically() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true
        every { cursor.moveToNext() } returns false

        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_ID) } returns 0
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROW_NR) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_NR) } returns 2
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SENSOR_TYPE) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_TYPE) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.FILTER_CONSTANT) } returns 5
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_SIZE) } returns 6
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SOURCE_DEVICE_ID) } returns 7
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_VALUE) } returns 8
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_BAR) } returns 9
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.COL_WEIGHT) } returns 10

        every { cursor.getLong(0) } returns 100L
        every { cursor.getInt(1) } returns 1
        every { cursor.getInt(2) } returns 1
        every { cursor.getString(3) } returns "POWER"
        every { cursor.getString(4) } returns "INSTANTANEOUS"
        every { cursor.getDouble(5) } returns 1.0
        every { cursor.getString(6) } returns "LARGE"
        every { cursor.getLong(7) } returns 0L
        every { cursor.isNull(8) } returns false
        every { cursor.getInt(8) } returns 1
        every { cursor.isNull(9) } returns false
        every { cursor.getInt(9) } returns 1
        every { cursor.isNull(10) } returns false
        every { cursor.getFloat(10) } returns 3.0f

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.ROWS_TABLE,
                null,
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEW_ID}=?",
                arrayOf("1"),
                null,
                null,
                any()
            )
        } returns cursor

        val configs = repository.getSensorFieldConfigsForView(1L).first()
        assertEquals(1, configs.size)
        assertEquals(3.0f, configs[0].colWeight, 0.001f)
    }

    @Test
    fun trackingViewInfo_defaultsShowLiveClimbsAndNavigationHintsToTrue() {
        val info = TrackingViewInfo(
            tabViewId = 1L,
            name = "Default",
            showMap = true,
            showLapButton = true,
            showLiveSegments = false,
            showElevationProfile = true
        )
        assertTrue(info.showLiveClimbs)
        assertTrue(info.showNavigationHints)
    }

    @Test
    fun fetchTrackingViewInfo_mapsLiveClimbsAndNavigationHintsCorrectly() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true

        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID) } returns 0
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_MAP) } returns 2
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LAP_BUTTON) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE) } returns 5
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LIVE_CLIMBS) } returns 6
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS) } returns 7

        every { cursor.getLong(0) } returns 42L
        every { cursor.getString(1) } returns "Cockpit Tab"
        every { cursor.getInt(2) } returns 1
        every { cursor.getInt(3) } returns 0
        every { cursor.getInt(4) } returns 1
        every { cursor.getInt(5) } returns 0
        every { cursor.getInt(6) } returns 0 // showLiveClimbs = false
        every { cursor.getInt(7) } returns 1 // showNavigationHints = true

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                any(),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID}=?",
                arrayOf("42"),
                null, null, null
            )
        } returns cursor

        val info = repository.getTrackingViewInfoFlow(42L).first()

        assertNotNull(info)
        assertEquals(42L, info!!.tabViewId)
        assertEquals("Cockpit Tab", info.name)
        assertTrue(info.showMap)
        assertFalse(info.showLapButton)
        assertTrue(info.showLiveSegments)
        assertFalse(info.showElevationProfile)
        assertFalse(info.showLiveClimbs)
        assertTrue(info.showNavigationHints)
    }

    @Test
    fun updateShowLiveClimbs_delegatesToViewsDbManager() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        repository.updateShowLiveClimbs(101L, false)

        verify(exactly = 1) {
            mockViewsDbManager.updateShowLiveClimbs(101L, false)
        }
    }

    @Test
    fun updateShowNavigationHints_delegatesToViewsDbManager() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        repository.updateShowNavigationHints(101L, false)

        verify(exactly = 1) {
            mockViewsDbManager.updateShowNavigationHints(101L, false)
        }
    }

    @Test
    fun getSectionDividersFlow_mapsDataCorrectly() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)
        val mockData = listOf(
            TrackingViewsDatabaseManager.SectionDividerData(1L, 42L, 2, "HEART RATE"),
            TrackingViewsDatabaseManager.SectionDividerData(2L, 42L, 4, null)
        )
        every { mockViewsDbManager.getSectionDividers(42L) } returns mockData

        val dividers = repository.getSectionDividersFlow(42L).first()

        assertEquals(2, dividers.size)
        assertEquals(1L, dividers[0].id)
        assertEquals(42L, dividers[0].viewId)
        assertEquals(2, dividers[0].rowNr)
        assertEquals("HEART RATE", dividers[0].title)

        assertEquals(2L, dividers[1].id)
        assertEquals(42L, dividers[1].viewId)
        assertEquals(4, dividers[1].rowNr)
        assertNull(dividers[1].title)
    }

    @Test
    fun setSectionDivider_delegatesToViewsDbManager() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        repository.setSectionDivider(42L, 3, "POWER")

        verify(exactly = 1) {
            mockViewsDbManager.setSectionDivider(42L, 3, "POWER")
        }
    }

    @Test
    fun deleteSectionDivider_delegatesToViewsDbManager() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        repository.deleteSectionDivider(42L, 3)

        verify(exactly = 1) {
            mockViewsDbManager.deleteSectionDivider(42L, 3)
        }
    }

    /**
     * TST-UI-384.2: TrackingViewsRepository DTO mapping symmetry and showBikeBell update.
     */
    @Test
    fun testTrackingViewsRepository_dtoMappingAndShowBikeBellUpdate() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)

        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true

        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID) } returns 0
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.NAME) } returns 1
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_MAP) } returns 2
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LAP_BUTTON) } returns 3
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LIVE_SEGMENTS) } returns 4
        every { cursor.getColumnIndexOrThrow(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_ELEVATION_PROFILE) } returns 5
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_LIVE_CLIMBS) } returns 6
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_NAVIGATION_HINTS) } returns 7
        every { cursor.getColumnIndex(TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_BIKE_BELL) } returns 8

        every { cursor.getLong(0) } returns 77L
        every { cursor.getString(1) } returns "Bike Bell Cockpit"
        every { cursor.getInt(2) } returns 1
        every { cursor.getInt(3) } returns 1
        every { cursor.getInt(4) } returns 0
        every { cursor.getInt(5) } returns 0
        every { cursor.getInt(6) } returns 0
        every { cursor.getInt(7) } returns 0
        every { cursor.getInt(8) } returns 1 // showBikeBell = true

        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                any(),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID}=?",
                arrayOf("77"),
                null, null, null
            )
        } returns cursor

        val info = repository.getTrackingViewInfoFlow(77L).first()

        assertNotNull(info)
        assertEquals(77L, info!!.tabViewId)
        assertTrue(info.showBikeBell)

        // Test updateShowBikeBell delegation
        repository.updateShowBikeBell(77L, false)
        verify(exactly = 1) {
            mockViewsDbManager.updateShowBikeBell(77L, false)
        }
    }

    @Test
    fun moveTabView_delegatesToViewsDbManagerAndReturnsIndex() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)
        every { mockViewsDbManager.moveTabView(10L, true) } returns 0

        val result = repository.moveTabView(10L, true)

        assertEquals(0, result)
        verify(exactly = 1) {
            mockViewsDbManager.moveTabView(10L, true)
        }
    }

    /**
     * TST-TRK-081.2: TrackingViewsRepository insert and update delegate graphColor to TrackingViewsDatabaseManager.
     */
    @Test
    fun testInsertAndUpdateSensorFieldConfig_delegatesGraphColor() = runBlocking {
        // TST-TRK-081
        val repository = TrackingViewsRepository.getInstance(mockContext)

        repository.insertSensorFieldConfig(
            tabViewId = 1L,
            rowNr = 2,
            colNr = 0,
            newSensorType = SensorType.POWER,
            newViewSize = ViewSize.NORMAL,
            newSourceDeviceId = null,
            newSourceDeviceName = null,
            newFilterType = FilterType.INSTANTANEOUS,
            newFilterConstant = 1.0,
            showValue = true,
            showBar = false,
            colWeight = 1.0f,
            showGraph = true,
            graphHorizonSeconds = 300,
            graphColor = "VIOLET"
        )

        verify(exactly = 1) {
            mockViewsDbManager.insertSensorFieldAt(
                1L,
                2,
                0,
                SensorType.POWER,
                ViewSize.NORMAL,
                null,
                FilterType.INSTANTANEOUS,
                1.0,
                true,
                false,
                1.0f,
                true,
                300,
                "VIOLET"
            )
        }

        repository.updateSensorFieldConfig(
            sensorFieldId = 42L,
            newSensorType = SensorType.HR,
            newViewSize = ViewSize.LARGE,
            newSourceDeviceId = 12L,
            newSourceDeviceName = "Garmin HRM",
            newFilterType = FilterType.AVERAGE,
            newFilterConstant = 5.0,
            showValue = true,
            showBar = true,
            colWeight = 2.0f,
            showGraph = true,
            graphHorizonSeconds = 600,
            graphColor = "CRIMSON"
        )

        verify(exactly = 1) {
            mockViewsDbManager.updateSensorView(
                42L,
                SensorType.HR,
                ViewSize.LARGE,
                12L,
                FilterType.AVERAGE,
                5.0,
                true,
                true,
                2.0f,
                true,
                600,
                "CRIMSON"
            )
        }
    }

    // Verifies REQ-DAT-047 / TST-DAT-043
    @Test
    fun mutateViewConfig_incrementsTriggerAndPreservesReturnValuesForMoveAndCopy() = runBlocking {
        val repository = TrackingViewsRepository.getInstance(mockContext)
        val triggerField = TrackingViewsRepository::class.java.getDeclaredField("configUpdateTrigger")
        triggerField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val triggerFlow = triggerField.get(repository) as kotlinx.coroutines.flow.MutableStateFlow<Int>
        val initial = triggerFlow.value

        every { mockViewsDbManager.moveTabView(10L, true) } returns 2
        every {
            mockViewsDbManager.copyTabViewToActivityTypes(
                10L,
                listOf(com.atrainingtracker.banalservice.ActivityType.RUN_SPEED_AND_CADENCE)
            )
        } returns listOf(101L, 102L)

        repository.updateTabName(10L, "Renamed")
        val newIndex = repository.moveTabView(10L, true)
        val copiedIds = repository.copyTabView(10L, listOf(com.atrainingtracker.banalservice.ActivityType.RUN_SPEED_AND_CADENCE))

        assertEquals(2, newIndex)
        assertEquals(listOf(101L, 102L), copiedIds)
        assertEquals(initial + 3, triggerFlow.value)
        verify(exactly = 1) { mockViewsDbManager.updateNameOfTabView(10L, "Renamed") }
        verify(exactly = 1) { mockViewsDbManager.moveTabView(10L, true) }
        verify(exactly = 1) {
            mockViewsDbManager.copyTabViewToActivityTypes(
                10L,
                listOf(com.atrainingtracker.banalservice.ActivityType.RUN_SPEED_AND_CADENCE)
            )
        }
    }

    /**
     * TST-TRK-058.7 (ATT-9719): getAllFilterData appends deduplicated instantaneous MMP filters
     * whenever any view has ShowMmpCurve = 1, and omits them when no view enables ShowMmpCurve.
     */
    @Test
    fun getAllFilterData_appendsDeduplicatedMmpFiltersWhenAnyViewHasShowMmpCurve() {
        val repository = TrackingViewsRepository.getInstance(mockContext)
        val existingFilters = listOf(
            com.atrainingtracker.banalservice.filters.FilterData(null, SensorType.POWER, FilterType.MOVING_AVERAGE_TIME, 3.0),
            com.atrainingtracker.banalservice.filters.FilterData(null, SensorType.POWER_5S, FilterType.INSTANTANEOUS, 1.0)
        )
        every { mockViewsDbManager.getAllFilterData(mockDevicesDbManager) } returns existingFilters

        val mmpCursor = mockk<Cursor>(relaxed = true)
        every { mmpCursor.moveToFirst() } returns true
        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_MMP_CURVE}=1",
                null, null, null, null, "1"
            )
        } returns mmpCursor

        val result = repository.getAllFilterData()

        // 2 existing + 7 missing MMP sensors (POWER_5S deduplicated) = 9 total
        assertEquals(9, result.size)
        val mmpInstantaneous = result.filter {
            it.deviceName == null && it.filterType == FilterType.INSTANTANEOUS && it.sensorType in MmpSensorFilterHelper.MMP_SENSOR_TYPES
        }
        assertEquals(8, mmpInstantaneous.size)
        assertEquals(MmpSensorFilterHelper.MMP_SENSOR_TYPES.toSet(), mmpInstantaneous.map { it.sensorType }.toSet())
    }

    @Test
    fun getAllFilterData_omitsMmpFiltersWhenNoViewHasShowMmpCurve() {
        val repository = TrackingViewsRepository.getInstance(mockContext)
        val existingFilters = listOf(
            com.atrainingtracker.banalservice.filters.FilterData(null, SensorType.POWER, FilterType.INSTANTANEOUS, 1.0)
        )
        every { mockViewsDbManager.getAllFilterData(mockDevicesDbManager) } returns existingFilters

        val emptyCursor = mockk<Cursor>(relaxed = true)
        every { emptyCursor.moveToFirst() } returns false
        every {
            mockDb.query(
                TrackingViewsDatabaseManager.TrackingViewsDbHelper.VIEWS_TABLE,
                arrayOf(TrackingViewsDatabaseManager.TrackingViewsDbHelper.C_ID),
                "${TrackingViewsDatabaseManager.TrackingViewsDbHelper.SHOW_MMP_CURVE}=1",
                null, null, null, null, "1"
            )
        } returns emptyCursor

        val result = repository.getAllFilterData()
        assertEquals(1, result.size)
        assertEquals(SensorType.POWER, result[0].sensorType)
    }
}
