/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSource
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.migration.parsers.ParsedWorkoutData
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Real-SQLite Robolectric verification for [LegacyImportEngine] MMP peak power extraction,
 * 15000 W glitch spike rejection, `AccumulatedSensors` parity, and `workoutMutationEvents`
 * emission (`REQ-DAT-052.3`, `TST-DAT-052.3`, `ATT-9720`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LegacyImportEnginePowerPeakTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cAppContext", context)
        setStaticField(
            com.atrainingtracker.trainingtracker.TrainingApplication::class.java,
            "cSharedPreferences",
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        )
        resetAll()
    }

    @After
    fun tearDown() {
        resetAll()
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cAppContext", null)
        setStaticField(com.atrainingtracker.trainingtracker.TrainingApplication::class.java, "cSharedPreferences", null)
    }

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        try {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.set(null, value)
        } catch (_: Exception) {
        }
    }

    private fun resetAll() {
        WorkoutRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        SettingsDataStore.setInstanceForTesting(null)
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.DB_NAME)
        context.deleteDatabase(LapsDatabaseManager.LapsDbHelper.DB_NAME)
        context.deleteDatabase(WorkoutClusterDatabaseManager.DB_NAME)
        File(context.filesDir, "datastore").deleteRecursively()
    }

    @Test
    fun persistParsedWorkout_rejects15000WGlitchAndPersistsPlausibleMmpPeaksAndAccumulatedSensors_TST_DAT_052_3() = runBlocking {
        val repo = WorkoutRepository.getInstance(context)
        val collectedEvents = java.util.concurrent.CopyOnWriteArrayList<WorkoutMutationEvent>()
        val collectJob = launch(Dispatchers.Unconfined) {
            repo.workoutMutationEvents.collect { collectedEvents.add(it) }
        }
        try {
            val startEpoch = 1_730_000_000L
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)
            val firstTimeStr = fmt.format(Instant.ofEpochSecond(startEpoch))
            val lastTimeStr = fmt.format(Instant.ofEpochSecond(startEpoch + 1249))
            val bufferedSamples = (0 until 1250).map { sec ->
                val power = if (sec == 10) 15_000.0 else 300.0
                ContentValues().apply {
                    put(WorkoutSamplesDbHelper.TIME, fmt.format(Instant.ofEpochSecond(startEpoch + sec)))
                    put(SensorType.POWER.name, power)
                    put(SensorType.SPEED_mps.name, 9.0)
                    put(SensorType.HR.name, 152.0)
                }
            }
            val parsed = ParsedWorkoutData(
                workoutName = "Glitch Ride",
                bSportType = BSportType.BIKE,
                firstTime = firstTimeStr,
                lastTime = lastTimeStr,
                bufferedSamples = bufferedSamples,
                foundSensors = setOf(SensorType.POWER, SensorType.SPEED_mps, SensorType.HR)
            )

            val result = LegacyImportEngine.persistParsedWorkout(
                context = context,
                baseFileName = "2026-11-26_05-00-00",
                parsedWorkout = parsed,
                source = WorkoutSource.FIT,
                uploadToStrava = false,
                listener = null
            )

            assertEquals(LegacyImportEngine.ImportStatus.SUCCESS, result.status)
            val workoutId = result.workoutId
            assertNotNull("Expected non-null workoutId", workoutId)
            assertTrue("Expected valid workoutId", workoutId!! > 0L)

            val summariesMgr = WorkoutSummariesDatabaseManager.getInstance(context)
            val peak5s = summariesMgr.getExtremaValue(workoutId, SensorType.POWER_PEAK_5S, ExtremaType.MAX)
            val peak1m = summariesMgr.getExtremaValue(workoutId, SensorType.POWER_PEAK_1M, ExtremaType.MAX)
            val peak5m = summariesMgr.getExtremaValue(workoutId, SensorType.POWER_PEAK_5M, ExtremaType.MAX)
            val peak20m = summariesMgr.getExtremaValue(workoutId, SensorType.POWER_PEAK_20M, ExtremaType.MAX)

            assertNotNull(peak5s)
            assertNotNull(peak1m)
            assertNotNull(peak5m)
            assertNotNull(peak20m)
            assertEquals(300.0, peak5s!!, 0.5)
            assertEquals(300.0, peak1m!!, 0.5)
            assertEquals(300.0, peak5m!!, 0.5)
            assertEquals(300.0, peak20m!!, 0.5)

            val accumulated = summariesMgr.getAccumulatedSensorTypes(workoutId)
            assertTrue(
                accumulated.containsAll(
                    listOf(
                        SensorType.POWER_PEAK_5S,
                        SensorType.POWER_PEAK_1M,
                        SensorType.POWER_PEAK_5M,
                        SensorType.POWER_PEAK_20M
                    )
                )
            )

            assertTrue(
                "Expected WorkoutMutationEvent.Finalized after import (got=$collectedEvents)",
                collectedEvents.any { it is WorkoutMutationEvent.Finalized && it.workoutId == workoutId }
            )
        } finally {
            collectJob.cancel()
        }
    }
}
