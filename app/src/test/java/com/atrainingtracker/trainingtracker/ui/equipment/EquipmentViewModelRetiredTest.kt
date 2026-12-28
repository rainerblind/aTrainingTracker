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
 */

package com.atrainingtracker.trainingtracker.ui.equipment

import android.app.Application
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutStatsSummary
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying EquipmentViewModel handles EquipmentItem.isRetired
 * during loadEquipment, updateEquipment, and toggleRetired (REQ-UI-158, TST-UI-111, ATT-1118, REQ-UI-511).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EquipmentViewModelRetiredTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockApplication: Application
    private lateinit var mockEquipmentRepo: EquipmentRepository
    private lateinit var mockSportRepo: SportTypesRepository
    private lateinit var mockDeviceRepo: DeviceDataRepository
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockPrefs: android.content.SharedPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any<String>(), any<String>()) } returns 0
        every { android.util.Log.i(any<String>(), any<String>()) } returns 0
        every { android.util.Log.w(any<String>(), any<String>()) } returns 0
        every { android.util.Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { android.util.Log.e(any<String>(), any<String>()) } returns 0
        every { android.util.Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockPrefs = mockk(relaxed = true)
        every { mockPrefs.getString(any(), any()) } returns "METRIC"
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cSharedPreferences", mockPrefs)

        mockApplication = mockk(relaxed = true)
        mockEquipmentRepo = mockk(relaxed = true)
        mockSportRepo = mockk(relaxed = true)
        mockDeviceRepo = mockk(relaxed = true)
        mockWorkoutRepo = mockk(relaxed = true)
        every { mockWorkoutRepo.workoutMutationEvents } returns kotlinx.coroutines.flow.MutableSharedFlow()

        every { mockWorkoutRepo.getEquipmentStats(any()) } returns WorkoutStatsSummary()
    }

    @After
    fun tearDown() {
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cSharedPreferences", null)
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun createViewModel(): EquipmentViewModel {
        return EquipmentViewModel(
            application = mockApplication,
            ioDispatcher = testDispatcher,
            equipmentRepository = mockEquipmentRepo,
            sportTypesRepository = mockSportRepo,
            deviceDataRepository = mockDeviceRepo,
            workoutRepository = mockWorkoutRepo
        )
    }

    @Test
    fun testLoadEquipment_populatesIsRetiredAccurately() {
        val activeBikeData = EquipmentDbHelper.EquipmentData(
            1L, "Active Canyon", BSportType.BIKE, 3, "Canyon", "c1", false
        )
        val retiredBikeData = EquipmentDbHelper.EquipmentData(
            2L, "Retired Trek", BSportType.BIKE, 3, "Trek", "t2", true
        )

        every {
            mockEquipmentRepo.getEquipmentItems(BSportType.BIKE)
        } returns listOf(activeBikeData, retiredBikeData)

        every {
            mockEquipmentRepo.getEquipmentItems(BSportType.RUN)
        } returns emptyList()

        val viewModel = createViewModel()
        viewModel.loadEquipment()
        testDispatcher.scheduler.advanceUntilIdle()

        val bikes = viewModel.bikes.value
        assertEquals(2, bikes.size)
        assertFalse("First bike should have isRetired == false", bikes[0].isRetired)
        assertTrue("Second bike should have isRetired == true", bikes[1].isRetired)
    }

    @Test
    fun testUpdateEquipment_passesIsRetiredToDbHelper() {
        val viewModel = createViewModel()

        val itemToUpdate = EquipmentItem(
            id = 42L,
            name = "My Specialized",
            linkedDeviceIds = listOf(101L),
            linkedDeviceNames = "Speed Sensor",
            linkedSportTypeIds = listOf(1L),
            linkedSportTypeNames = "Cycling",
            frameType = 1,
            stravaName = "Spec",
            stravaId = "s123",
            isRetired = true,
            firstUsed = null,
            lastUsed = null,
            statsData = mockk(relaxed = true)
        )

        every {
            mockEquipmentRepo.updateEquipment(42L, "My Specialized", 1, listOf(101L), true)
        } just Runs

        viewModel.updateEquipment(itemToUpdate)
        testDispatcher.scheduler.advanceUntilIdle()

        verify {
            mockEquipmentRepo.updateEquipment(42L, "My Specialized", 1, listOf(101L), true)
        }
    }

    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-047.3")
    @Test
    fun testUpdateEquipment_catchesRepositoryExceptionWithoutCrashing() {
        val viewModel = createViewModel()
        val itemToUpdate = EquipmentItem(
            id = 42L,
            name = "Failing Bike",
            linkedDeviceIds = listOf(101L),
            linkedDeviceNames = "Speed Sensor",
            linkedSportTypeIds = listOf(1L),
            linkedSportTypeNames = "Cycling",
            frameType = 3,
            stravaName = null,
            stravaId = null,
            isRetired = false,
            firstUsed = null,
            lastUsed = null,
            statsData = mockk(relaxed = true)
        )

        every {
            mockEquipmentRepo.updateEquipment(42L, "Failing Bike", 3, listOf(101L), false)
        } throws android.database.sqlite.SQLiteException("Simulated DB write failure")

        viewModel.updateEquipment(itemToUpdate)
        testDispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 1) {
            mockEquipmentRepo.updateEquipment(42L, "Failing Bike", 3, listOf(101L), false)
        }
        verify(exactly = 0) {
            mockEquipmentRepo.updateLinksForEquipment(any(), any())
        }
    }

    @Test
    @Tst("TST-UI-111", "TST-UI-2827.3")
    fun testUpdateEquipment_togglesRetiredFlagThroughUpdateEquipment() {
        val viewModel = createViewModel()

        val activeItem = EquipmentItem(
            id = 10L,
            name = "Active Bike",
            linkedDeviceIds = emptyList(),
            linkedDeviceNames = "",
            linkedSportTypeIds = emptyList(),
            linkedSportTypeNames = "",
            frameType = 3,
            stravaName = null,
            stravaId = null,
            isRetired = true,
            firstUsed = null,
            lastUsed = null,
            statsData = mockk(relaxed = true)
        )

        viewModel.updateEquipment(activeItem)
        testDispatcher.scheduler.advanceUntilIdle()

        verify {
            mockEquipmentRepo.updateEquipment(10L, "Active Bike", 3, emptyList(), true)
        }
    }

    @Test
    @Tst("TST-UI-111")
    fun testEquipmentViewModel_hasApplicationOnlyConstructorForViewModelProvider() {
        val constructor = EquipmentViewModel::class.java.getConstructor(Application::class.java)
        assertNotNull("EquipmentViewModel must have a public constructor accepting only Application for ViewModelProvider.AndroidViewModelFactory", constructor)
    }
}
