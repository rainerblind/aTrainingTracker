/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.toClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.clusters.EditWorkoutClusterDialog
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.max
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Behavioral Compose & Robolectric SQLite verification for `REQ-SET-072` / `TST-SET-061`:
 * 1. [EditWorkoutClusterDialog] pre-fills `stripHitCount(initialWorkoutName)`.
 * 2. [WorkoutClusterEngine.createNewClusterFromWorkout] sets `forceIdentity = true`, updates
 *    `WORKOUT_NAME` & `CLUSTER_ID` in SQLite, and reconciles old/new cluster hit counts.
 */
// Linked test specs: TST-SET-061
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class EditWorkoutNewClusterSyncTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private var activeViewModel: EditWorkoutViewModel? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAll()
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns context
    }

    @After
    fun tearDown() {
        resetAll()
        unmockkAll()
    }

    private fun resetAll() {
        activeViewModel?.viewModelScope?.cancel()
        activeViewModel = null
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.MyPreferenceManager.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        EquipmentRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        ClusterWorkoutDataPortRegistry.resetForTesting()
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        context.deleteDatabase("RouteClusters.db")
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
    }

    @Test
    fun editWorkoutClusterDialog_prefillsStrippedHitCountOnCreateNew_TST_SET_061() {
        // TST-SET-061
        var createdName: String? = null
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                EditWorkoutClusterDialog(
                    currentClusterId = 10L,
                    candidates = emptyList(),
                    initialWorkoutName = "Hausrunde #3",
                    onSelectCluster = {},
                    onUnassignCluster = {},
                    onCreateNewCluster = { name, _ -> createdName = name },
                    onDismiss = {},
                    sportNameResolver = { "Running" },
                    bSportTypeResolver = { BSportType.RUN }
                )
            }
        }

        composeTestRule.waitForIdle()
        val createNewLabel = context.getString(R.string.cluster_naming__create_new)
        composeTestRule.onNodeWithText(createNewLabel).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Hausrunde").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("Hausrunde", createdName)
    }

    @Test
    fun createNewClusterFromWorkout_updatesSqliteNameAndDecrementsOldCluster_TST_SET_061() {
        // TST-SET-061
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.RUN
        SportTypesRepository.resetForTesting(mockSportRepo)

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val lowConfIdentity = mockk<EquipmentAndSportTypeDiscoveryManager.InferredIdentity>(relaxed = true).apply {
            every { sportId } returns 2L
            every { equipmentId } returns 0L
            every { isHighConfidence } returns false
        }
        every { mockDiscovery.resolveIdentity(any<Long>(), any<BSportType>(), any<Double>()) } returns lowConfIdentity
        every { mockDiscovery.inferIdentityFromSport(any<Long>()) } returns lowConfIdentity
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)

        val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        val oldClusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "Hausrunde",
                probableSportId = 2L,
                startLat = 48.1,
                startLng = 11.5,
                endLat = 48.1,
                endLng = 11.5,
                maxDispLat = 48.12,
                maxDispLng = 11.52,
                refDistance = 5000.0,
                hitCount = 3,
                bSportType = BSportType.RUN
            )
        )

        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val summariesDb = summariesManager.database
        val workoutId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Hausrunde #3")
                put(WorkoutSummaries.FILE_BASE_NAME, "run_3")
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.TIME_START, "2026-09-10 08:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.CLUSTER_ID, oldClusterId)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 5000.0)
            }
        )

        val workoutData = WorkoutData(
            id = workoutId,
            finished = true,
            fileBaseName = "run_3",
            workoutName = "Hausrunde #3",
            sportId = 2L,
            sportName = "Running",
            bSportType = BSportType.RUN,
            startTimeS = 1700000000L,
            formattedDate = "2026-09-10",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.now(),
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 5000.0,
            maxDisplacement = 1500.0,
            activeTimeSec = 1500L,
            totalTimeSec = 1500L,
            avgSpeedMps = 3.33,
            ascentMeters = 20L,
            descentMeters = 20L,
            minAltitude = 500.0,
            maxAltitude = 520.0,
            startLatLng = LatLng(48.1, 11.5),
            endLatLng = LatLng(48.1, 11.5),
            maxDisplacementLatLng = LatLng(48.12, 11.52),
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Run",
            clusterId = oldClusterId,
            clusterName = "Hausrunde"
        )

        val engine = WorkoutClusterEngine.getInstance(context)
        val newClusterId = engine.createNewClusterFromWorkout(
            context = context,
            workout = workoutData.toClusterWorkoutSnapshot(),
            customName = "Neue Runde",
            hasCounter = true
        )

        assertTrue(newClusterId > 0L && newClusterId != oldClusterId)
        assertEquals(newClusterId, summariesManager.getLong(workoutId, WorkoutSummaries.CLUSTER_ID))
        assertEquals("Neue Runde", summariesManager.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))
        assertEquals(1, clusterDb.getClusterById(newClusterId)?.hitCount)
        assertEquals(0, clusterDb.getClusterById(oldClusterId)?.hitCount)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-SET-061")
    fun assignAndCreateClusterWithCustomWorkoutName_preservesCustomTitleInSqlite_TST_SET_061() {
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getBSportType(any()) } returns BSportType.RUN
        SportTypesRepository.resetForTesting(mockSportRepo)

        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val lowConfIdentity = mockk<EquipmentAndSportTypeDiscoveryManager.InferredIdentity>(relaxed = true).apply {
            every { sportId } returns 2L
            every { equipmentId } returns 0L
            every { isHighConfidence } returns false
        }
        every { mockDiscovery.resolveIdentity(any<Long>(), any<BSportType>(), any<Double>()) } returns lowConfIdentity
        every { mockDiscovery.inferIdentityFromSport(any<Long>()) } returns lowConfIdentity
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)

        val clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        val existingClusterId = clusterDb.insertCluster(
            WorkoutCluster(
                name = "Pendelstrecke",
                probableSportId = 2L,
                startLat = 48.1,
                startLng = 11.5,
                endLat = 48.1,
                endLng = 11.5,
                maxDispLat = 48.12,
                maxDispLng = 11.52,
                refDistance = 5000.0,
                hitCount = 2,
                bSportType = BSportType.RUN
            )
        )

        val summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        val workoutId = summariesManager.database.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Hausrunde #12")
                put(WorkoutSummaries.FILE_BASE_NAME, "run_custom")
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.TIME_START, "2026-12-24 08:00:00")
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.CLUSTER_ID, -1L)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 5000.0)
            }
        )

        val engine = WorkoutClusterEngine.getInstance(context)
        engine.assignClusterToWorkout(
            context = context,
            workoutId = workoutId,
            clusterId = existingClusterId,
            forceIdentity = true,
            customWorkoutName = "Einkaufstour Heiligabend"
        )
        assertEquals(existingClusterId, summariesManager.getLong(workoutId, WorkoutSummaries.CLUSTER_ID))
        assertEquals("Einkaufstour Heiligabend", summariesManager.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))

        val workoutData = WorkoutData(
            id = workoutId,
            finished = true,
            fileBaseName = "run_custom",
            workoutName = "Einkaufstour Heiligabend",
            sportId = 2L,
            sportName = "Running",
            bSportType = BSportType.RUN,
            startTimeS = 1700000000L,
            formattedDate = "2026-12-24",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.now(),
            equipmentName = null,
            equipmentId = 0L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 5000.0,
            maxDisplacement = 1500.0,
            activeTimeSec = 1500L,
            totalTimeSec = 1500L,
            avgSpeedMps = 3.33,
            ascentMeters = 20L,
            descentMeters = 20L,
            minAltitude = 500.0,
            maxAltitude = 520.0,
            startLatLng = LatLng(48.1, 11.5),
            endLatLng = LatLng(48.1, 11.5),
            maxDisplacementLatLng = LatLng(48.12, 11.52),
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Run",
            clusterId = existingClusterId,
            clusterName = "Pendelstrecke"
        )

        val createdClusterId = engine.createNewClusterFromWorkout(
            context = context,
            workout = workoutData.toClusterWorkoutSnapshot(),
            customName = "Stadt-Runde",
            hasCounter = true,
            customWorkoutName = "Einkaufstour Heiligabend"
        )
        assertTrue(createdClusterId > 0L && createdClusterId != existingClusterId)
        assertEquals(createdClusterId, summariesManager.getLong(workoutId, WorkoutSummaries.CLUSTER_ID))
        assertEquals("Einkaufstour Heiligabend", summariesManager.getString(workoutId, WorkoutSummaries.WORKOUT_NAME))
    }

    @Test
    @Tst("TST-SET-105.3")
    fun editWorkoutScreen_customNamePreservedAcrossOffen_capturesBeforeAfterPng_TST_SET_105_3() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        val mockEquipRepo = mockk<EquipmentRepository>(relaxed = true)
        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val initialLive = MutableLiveData<WorkoutData>()
        every { mockRepo.initialWorkoutLoaded } returns initialLive
        every { mockRepo.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockEquipRepo.equipmentList } returns emptyList()
        every { mockSportRepo.sportTypesList } returns listOf(SimpleSportTypeInfo(1L, "Cycling", BSportType.BIKE))
        every { mockSportRepo.getBSportType(1L) } returns BSportType.BIKE
        every { mockDiscovery.getEquipmentNamesForSport(any()) } returns emptySet()
        every { mockDiscovery.getLinkedSportTypeIds(any<Long>()) } returns emptySet()
        every { mockDiscovery.getCandidateBSportTypes(any(), any()) } returns setOf(BSportType.BIKE)
        every { TrainingApplication.syncToHealthConnect() } returns false
        com.atrainingtracker.trainingtracker.MyPreferenceManager.setInstanceForTesting(mockk(relaxed = true))
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(mockk(relaxed = true))
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            mockk(relaxed = true)
        )
        WorkoutRepository.resetForTesting(mockRepo)
        EquipmentRepository.resetForTesting(mockEquipRepo)
        SportTypesRepository.resetForTesting(mockSportRepo)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)
        WorkoutClusterEngine.resetForTesting(mockEngine)

        val initialWorkout = WorkoutData(
            id = 10915L,
            finished = true,
            fileBaseName = "2026-12-24_08-00",
            workoutName = "Hausrunde #12",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1700000000L,
            formattedDate = "2026-12-24",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.of(2026, 12, 24, 8, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 14200.0,
            maxDisplacement = 3500.0,
            activeTimeSec = 2400L,
            totalTimeSec = 2400L,
            avgSpeedMps = 5.9,
            ascentMeters = 100L,
            descentMeters = 100L,
            minAltitude = 500.0,
            maxAltitude = 600.0,
            description = null,
            goal = null,
            method = null,
            stravaSportName = "Ride",
            clusterId = 55L,
            clusterName = "Hausrunde"
        )
        coEvery { mockRepo.loadWorkout(10915L) } coAnswers { initialLive.postValue(initialWorkout) }
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = EditWorkoutViewModel(app, 10915L).also { activeViewModel = it }

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                EditWorkoutScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithText("Hausrunde #12").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.waitForIdle()
        val beforeBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        composeTestRule.onNodeWithText("Hausrunde #12").performTextReplacement("Einkaufstour Heiligabend")
        composeTestRule.waitForIdle()
        val clearDesc = context.getString(R.string.cluster_naming__leave_unclustered)
        composeTestRule.onNodeWithContentDescription(clearDesc).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Einkaufstour Heiligabend").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.unclustered)).assertIsDisplayed()
        val afterBmp = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()

        val gapPx = 16
        val combined = Bitmap.createBitmap(
            beforeBmp.width + gapPx + afterBmp.width,
            max(beforeBmp.height, afterBmp.height),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(combined)
        canvas.drawColor(android.graphics.Color.DKGRAY)
        canvas.drawBitmap(beforeBmp, 0f, 0f, null)
        canvas.drawBitmap(afterBmp, (beforeBmp.width + gapPx).toFloat(), 0f, null)
        val scaled = if (combined.width > 720) {
            val h = (combined.height * (720.0 / combined.width)).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(combined, 720, h, true)
        } else {
            combined
        }
        val outFile = GoldenScreenshotOutput.saveBitmapPng(scaled, "ATT-10915_edit_workout_custom_name_offen.png")
        assertTrue(outFile.exists() && outFile.length() > 0L)
    }
}
