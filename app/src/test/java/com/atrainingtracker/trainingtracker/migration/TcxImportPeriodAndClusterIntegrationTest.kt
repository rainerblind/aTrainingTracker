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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import android.util.Xml
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Unit test suite verifying:
 * - TST-MIG-023 / REQ-MIG-026: Direct repository notification pipeline & self-healing period sync integrity.
 * - TST-MIG-024 / REQ-MIG-027: Candidate sport speed inference, workout name similarity discount,
 *   B_SPORT persistence, and reactive cluster cache refresh.
 */
class TcxImportPeriodAndClusterIntegrationTest {

    private lateinit var mockContext: Context
    private lateinit var mockApp: Application
    private lateinit var mockSummariesDb: WorkoutSummariesDatabaseManager
    private lateinit var mockSamplesDb: WorkoutSamplesDatabaseManager
    private lateinit var mockLapsDb: LapsDatabaseManager
    private lateinit var mockSportTypeDb: SportTypeDatabaseManager
    private lateinit var mockSqlDb: SQLiteDatabase
    private lateinit var mockClusterEngine: WorkoutClusterEngine
    private lateinit var mockDiscovery: EquipmentAndSportTypeDiscoveryManager
    private lateinit var mockWorkoutRepo: WorkoutRepository
    private lateinit var mockClusterRepo: WorkoutClusterRepository

    private val contentValueStores = java.util.Collections.synchronizedMap(java.util.IdentityHashMap<ContentValues, MutableMap<String, Any?>>())

    private fun io.mockk.MockKAnswerScope<*, *>.getRealInstance(): ContentValues {
        try {
            var obj: Any? = call.invocation.originalCall
            while (obj != null) {
                for (f in obj.javaClass.declaredFields) {
                    if (f.name == "self" || f.name == "\$self" || f.name.endsWith("\$self")) {
                        f.isAccessible = true
                        val s = f.get(obj)
                        if (s is ContentValues && s !== this.self) {
                            return s
                        }
                    }
                }
                val nextField = obj.javaClass.declaredFields.firstOrNull { 
                    it.name.contains("originalCall") || it.name.contains("callable") 
                }
                obj = nextField?.apply { isAccessible = true }?.get(obj)
            }
        } catch (_: Exception) { }
        return self as ContentValues
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.uploadToCommunity(any()) } returns false

        mockkStatic(Xml::class)
        every { Xml.newPullParser() } answers {
            org.kxml2.io.KXmlParser()
        }

        mockApp = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        every { mockApp.applicationContext } returns mockApp
        every { mockContext.applicationContext } returns mockApp
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.SettingsDataStore.createForTesting(
                mockApp,
                com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.createForTesting(
                mockApp,
                dataStoreOverride = com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )

        mockSqlDb = mockk(relaxed = true)

        mockSummariesDb = mockk(relaxed = true)
        every { mockSummariesDb.database } returns mockSqlDb
        every { mockSummariesDb.getLong(any(), WorkoutSummaries.CLUSTER_ID) } returns -1L
        every { mockSummariesDb.getLong(any(), WorkoutSummaries.SPORT_ID) } returns -1L
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb

        mockSamplesDb = mockk(relaxed = true)
        every { mockSamplesDb.database } returns mockSqlDb
        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesDb

        mockLapsDb = mockk(relaxed = true)
        every { mockLapsDb.database } returns mockSqlDb
        mockkStatic(LapsDatabaseManager::class)
        every { LapsDatabaseManager.getInstance(any()) } returns mockLapsDb

        mockSportTypeDb = mockk(relaxed = true)
        every { mockSportTypeDb.getSportTypeIdFromTcxName("Running") } returns 1L
        every { mockSportTypeDb.getSportTypeIdFromTcxName("Biking") } returns 2L
        every { mockSportTypeDb.getSportTypeIdFromTcxName("Other") } returns -1L
        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportTypeDb.getBSportType(2L) } returns BSportType.BIKE
        every { mockSportTypeDb.getBSportType(-1L) } returns BSportType.UNKNOWN
        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportTypeDb
        every { SportTypeDatabaseManager.getSportTypeId(BSportType.RUN) } returns 1L
        every { SportTypeDatabaseManager.getSportTypeId(BSportType.BIKE) } returns 2L

        mockDiscovery = mockk(relaxed = true)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)

        mockClusterEngine = mockk(relaxed = true)
        WorkoutClusterEngine.resetForTesting(mockClusterEngine)

        mockWorkoutRepo = mockk(relaxed = true)
        every { mockWorkoutRepo.allWorkouts } returns kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        every { mockWorkoutRepo.getWorkoutIdByBaseFileName(any()) } returns -1L
        every { mockWorkoutRepo.getWorkoutClusterId(any()) } returns -1L
        every { mockWorkoutRepo.getWorkoutSportId(any()) } returns -1L
        every { mockWorkoutRepo.isWorkoutExisting(any(), any(), any()) } returns false
        every { mockWorkoutRepo.isWorkoutExisting(any()) } returns false
        every { mockWorkoutRepo.insertImportedWorkout(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            mockSqlDb.insert(WorkoutSummaries.TABLE, null, ContentValues())
            101L
        }
        every { mockWorkoutRepo.updateImportedWorkoutStats(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val wId = firstArg<Long>()
            val bSport = arg<BSportType>(8)
            val cv = ContentValues().apply {
                put(WorkoutSummaries.B_SPORT, bSport.name)
            }
            mockSqlDb.update(WorkoutSummaries.TABLE, cv, "${WorkoutSummaries.C_ID}=?", arrayOf(wId.toString()))
            1
        }
        WorkoutRepository.resetForTesting(mockWorkoutRepo)

        mockClusterRepo = mockk(relaxed = true)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)

        contentValueStores.clear()
        mockkConstructor(ContentValues::class)
        every { constructedWith<ContentValues>().put(any<String>(), any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<String>()
            Unit
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Long>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Long>()
            Unit
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Int>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Int>()
            Unit
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Double>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Double>()
            Unit
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Float>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Float>()
            Unit
        }
        every { constructedWith<ContentValues>().containsKey(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            map?.containsKey(firstArg<String>()) ?: false
        }
        every { constructedWith<ContentValues>().getAsString(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            map?.get(firstArg<String>())?.toString()
        }
        every { constructedWith<ContentValues>().getAsLong(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            (map?.get(firstArg<String>()) as? Number)?.toLong()
        }
        every { constructedWith<ContentValues>().getAsInteger(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            (map?.get(firstArg<String>()) as? Number)?.toInt()
        }
        every { constructedWith<ContentValues>().getAsDouble(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            (map?.get(firstArg<String>()) as? Number)?.toDouble()
        }
        every { constructedWith<ContentValues>().size() } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            map?.size ?: 0
        }

        val mockCursor = mockk<Cursor>(relaxed = true)
        every { mockCursor.count } returns 0
        every { mockCursor.moveToFirst() } returns false
        every { mockSqlDb.query(WorkoutSummaries.TABLE, any(), any(), any(), any(), any(), any()) } returns mockCursor
        every { mockSqlDb.insert(WorkoutSummaries.TABLE, any(), any()) } returns 101L
        every { mockSqlDb.insert(match { it != WorkoutSummaries.TABLE }, any(), any()) } returns 1L
        every { mockSqlDb.update(WorkoutSummaries.TABLE, any(), any(), any()) } returns 1
    }

    @After
    fun tearDown() {
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        unmockkAll()
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        PeriodsRepository.setInstanceForTesting(null)
        WorkoutRepository.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
    }

    private fun generateTcx(sport: String, workoutName: String): String {
        return """<?xml version="1.0" encoding="UTF-8"?>
<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xmlns:att="http://atrainingtracker.com/xmlschemas/TrainingCenterDatabaseExtensions/v1">
  <Activities>
    <Activity Sport="$sport">
      <Id>2026-09-12T10:00:00Z</Id>
      <Lap StartTime="2026-09-12T10:00:00Z">
        <TotalTimeSeconds>300.0</TotalTimeSeconds>
        <DistanceMeters>1000.0</DistanceMeters>
        <Track>
          <Trackpoint>
            <Time>2026-09-12T10:00:00Z</Time>
            <Position><LatitudeDegrees>48.0</LatitudeDegrees><LongitudeDegrees>11.0</LongitudeDegrees></Position>
            <DistanceMeters>0.0</DistanceMeters>
          </Trackpoint>
          <Trackpoint>
            <Time>2026-09-12T10:05:00Z</Time>
            <Position><LatitudeDegrees>48.005</LatitudeDegrees><LongitudeDegrees>11.005</LongitudeDegrees></Position>
            <DistanceMeters>1000.0</DistanceMeters>
          </Trackpoint>
        </Track>
      </Lap>
      <Notes>[$workoutName]</Notes>
      <Extensions>
        <att:ActivityExtension>
          <att:Name>$workoutName</att:Name>
        </att:ActivityExtension>
      </Extensions>
    </Activity>
  </Activities>
</TrainingCenterDatabase>"""
    }

    @Test
    fun testTST_MIG_024_candidateSportsInferredForUnknownSport_and_nameMatchDiscount_and_bSportPersisted() = runBlocking {
        // Given: A TCX workout with unmapped sport ("Other" -> UNKNOWN) and a workout name ("Hausrunde")
        val tcx = generateTcx(sport = "Other", workoutName = "Hausrunde")
        val tempFile = File.createTempFile("test_tcx_heuristics_", ".tcx")
        tempFile.writeText(tcx)

        // Mock Discovery to infer BIKE from average speed
        every { mockDiscovery.getCandidateBSportTypes(BSportType.UNKNOWN, any()) } returns setOf(BSportType.BIKE)

        // Capture parameters sent to suggestCluster
        val candidateSportsSlot = slot<Set<BSportType>>()
        val workoutNameSlot = slot<String?>()
        val mockMatchingCluster = mockk<WorkoutCluster>(relaxed = true)
        every { mockMatchingCluster.name } returns "Hausrunde"
        every { mockMatchingCluster.id } returns 42L
        every { mockMatchingCluster.bSportType } returns BSportType.BIKE

        every {
            mockClusterEngine.suggestCluster(
                any(), any(), any(), any(),
                captureNullable(workoutNameSlot),
                capture(candidateSportsSlot),
                any(), any(), any(), any(),
                any(), any(), any()
            )
        } returns mockMatchingCluster

        try {
            // When: Import executes
            val result = LegacyImportEngine.importFromTcx(mockContext, tempFile)
            assertTrue("Import must succeed", result)

            // Then:
            // 1. candidateSportTypes MUST be inferred from Discovery (not emptySet or setOf(UNKNOWN))
            assertEquals(setOf(BSportType.BIKE), candidateSportsSlot.captured)

            // 2. workoutName MUST be passed into suggestCluster enabling 50% score bonus
            assertEquals("Hausrunde", workoutNameSlot.captured)

            // 3. B_SPORT must be persisted in WorkoutSummaries
            val updatedValues = mutableListOf<ContentValues>()
            verify { mockSqlDb.update(WorkoutSummaries.TABLE, capture(updatedValues), any(), any()) }
            assertTrue("WorkoutSummaries.B_SPORT must be persisted", updatedValues.any {
                it.getAsString(WorkoutSummaries.B_SPORT) != null
            })
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testTST_MIG_023_directRepositoryNotificationPipelineInvoked() = runBlocking {
        // Given: A valid TCX workout file
        val tcx = generateTcx(sport = "Running", workoutName = "Morning Run")
        val tempFile = File.createTempFile("test_tcx_notification_", ".tcx")
        tempFile.writeText(tcx)

        try {
            // When: Import executes
            val result = LegacyImportEngine.importFromTcx(mockContext, tempFile)
            assertTrue("Import must succeed", result)

            // Then: WorkoutRepository.reloadWorkoutData and WorkoutClusterRepository.refreshClusters
            // MUST be directly invoked (bypassing unbuffered LocalBroadcastManager drops)
            coVerify { mockWorkoutRepo.reloadWorkoutData(101L) }
            coVerify { mockClusterRepo.refreshClusters() }
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testTST_MIG_023_reactivePeriodProjection_syncsImportedWorkoutsAutomatically() {
        // Given: WorkoutRepository.allWorkouts emits imported finished workouts
        val workoutsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData>>(emptyList())
        every { mockWorkoutRepo.allWorkouts } returns workoutsFlow

        val repo = PeriodsRepository(
            application = mockApp,
            defaultDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            workoutRepo = mockWorkoutRepo
        )
        val collectorJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            repo.groupedPeriods.collect {}
        }
        try {
            assertTrue("Periods must start empty when no finished workouts exist", repo.groupedPeriods.value[0].isEmpty())

            // When: 15 finished workouts arrive via WorkoutRepository.allWorkouts
            val baseTimeS = 1700000000L
            val ldt = java.time.LocalDateTime.of(2023, 11, 14, 10, 0)
            workoutsFlow.value = (1L..15L).map { id ->
                com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData(
                    id = id,
                    finished = true,
                    fileBaseName = "imported_$id",
                    workoutName = "Imported Ride $id",
                    sportId = 2L,
                    sportName = "Cycling",
                    bSportType = BSportType.BIKE,
                    startTimeS = baseTimeS + id * 60L,
                    formattedDate = "2023-11-14",
                    formattedTime = "10:00",
                    localDateTime = ldt,
                    equipmentName = null,
                    equipmentId = 0L,
                    commute = false,
                    trainer = false,
                    mapPolyline = "",
                    encodedAltitudes = "",
                    encodedDistances = "",
                    uploadToStrava = 0,
                    totalDistance = 10000.0,
                    maxDisplacement = 0.0,
                    activeTimeSec = 1800L,
                    totalTimeSec = 1800L,
                    avgSpeedMps = 5.5,
                    ascentMeters = 100L,
                    descentMeters = 100L,
                    minAltitude = 0.0,
                    maxAltitude = 100.0,
                    description = null,
                    goal = null,
                    method = null,
                    stravaSportName = null
                )
            }

            // Then: Day/Week/Month/Year totals immediately reflect all 15 workouts without SQLite cache drift
            assertEquals(15, repo.groupedPeriods.value[0].sumOf { it.totalWorkouts })
            assertEquals(15, repo.groupedPeriods.value[1].sumOf { it.totalWorkouts })
            assertEquals(15, repo.groupedPeriods.value[2].sumOf { it.totalWorkouts })
            assertEquals(15, repo.groupedPeriods.value[3].sumOf { it.totalWorkouts })
            assertEquals(150_000.0, repo.groupedPeriods.value[0].sumOf { it.totalDistance }, 0.001)
        } finally {
            collectorJob.cancel()
        }
    }

    @Test
    fun testTST_STB_021_3_singleFileImportSuppressesDuplicateLocalBroadcast() = runBlocking {
        val mockLbm = mockk<androidx.localbroadcastmanager.content.LocalBroadcastManager>(relaxed = true)
        mockkStatic(androidx.localbroadcastmanager.content.LocalBroadcastManager::class)
        every { androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(any()) } returns mockLbm

        val tcx = generateTcx(sport = "Running", workoutName = "Single Run")
        val tempFile = File.createTempFile("test_tcx_single_no_dup_bcast_", ".tcx")
        tempFile.writeText(tcx)
        try {
            val result = LegacyImportEngine.importFromTcx(mockContext, tempFile)
            assertTrue("Single-file import must succeed", result)

            coVerify(exactly = 1) { mockWorkoutRepo.reloadWorkoutData(101L) }
            coVerify(exactly = 1) { mockClusterRepo.refreshClusters() }
            verify(exactly = 0) { mockLbm.sendBroadcast(any()) }
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testTST_STB_021_3_bulkImportBatchDefersReloadAndReconcilesOnce() = runBlocking {
        val mockLiveClimbsRepo = mockk<com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository>(relaxed = true)
        com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository.resetForTesting(mockLiveClimbsRepo)
        val mockPeriodsRepo = mockk<PeriodsRepository>(relaxed = true)
        PeriodsRepository.setInstanceForTesting(mockPeriodsRepo)
        coEvery { mockWorkoutRepo.extractAndPersistClimbsWithoutRefresh(any()) } returns listOf(501L)

        val tempFiles = (1..3).map { idx ->
            File.createTempFile("test_tcx_bulk_$idx", ".tcx").apply {
                writeText(generateTcx(sport = "Biking", workoutName = "Bulk Ride $idx"))
            }
        }
        try {
            withBulkImportBatch { batch ->
                tempFiles.forEachIndexed { idx, file ->
                    every { mockWorkoutRepo.getWorkoutIdByBaseFileName(any()) } returns -1L
                    assertTrue(
                        "Bulk workout $idx must import",
                        LegacyImportEngine.importFromTcx(mockContext, file)
                    )
                }
                reconcileBulkImportBatch(
                    context = mockApp,
                    refreshClimbs = batch?.hasPersistedClimbs == true
                )
            }

            // Per-workout in-memory reloads and broadcasts are suppressed during the batch
            coVerify(exactly = 0) { mockWorkoutRepo.reloadWorkoutData(any()) }
            coVerify(exactly = 3) { mockWorkoutRepo.extractAndPersistClimbsWithoutRefresh(101L) }

            // Single post-batch reconciliation executes exactly once across all repositories
            coVerify(exactly = 1) { mockWorkoutRepo.loadAllWorkouts() }
            coVerify(exactly = 1) { mockClusterRepo.refreshClusters() }
            coVerify(exactly = 1) { mockLiveClimbsRepo.refreshClimbs() }
        } finally {
            tempFiles.forEach { it.delete() }
            com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository.resetForTesting(null)
            PeriodsRepository.setInstanceForTesting(null)
        }
    }
}
