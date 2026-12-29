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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.AthleteMetricEntry
import com.atrainingtracker.trainingtracker.database.AthleteMetricType
import com.atrainingtracker.trainingtracker.database.AthleteMetricsDatabaseManager
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataMapper
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException

/**
 * Verifies [BatchMetadataLoader] populates all 9 [WorkoutDataMapper.BatchMetadata] maps
 * and matches historical `athleteMetrics` resolution semantics (`REQ-DAT-045.3`, `TST-DAT-041.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BatchMetadataLoaderTest {

    private fun snapshot(id: Long, startTimeS: Long, sportId: Long = 1L, equipmentId: Long = 7L, clusterId: Long = 11L) =
        WorkoutDataMapper.RawCursorSnapshot(
            workoutId = id,
            sportId = sportId,
            equipmentId = equipmentId,
            formattedDate = "2026-11-21",
            formattedTime = "06:00",
            startTimeS = startTimeS,
            localDateTime = LocalDateTime.of(2026, 11, 21, 6, 0),
            fileBaseName = "file_$id",
            totalDistance = 10_000.0,
            mapPolyline = "",
            encodedAltitudes = "",
            encodedDistances = "",
            workoutName = "Workout $id",
            clusterId = clusterId,
            finished = true,
            commute = false,
            trainer = false,
            race = false,
            uploadToStrava = 0,
            minLat = null,
            minLng = null,
            maxLat = null,
            maxLng = null,
            activeTimeSec = 1800L,
            totalTimeSec = 1850L,
            avgSpeedMps = 5.5,
            ascentMeters = 100L,
            descentMeters = 100L,
            description = null,
            goal = null,
            method = null
        )

    @Test
    fun testLoadForSnapshots_populatesAllNineBatchMetadataMapsAndAthleteMetricsParity_TST_DAT_041_3() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val clusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
        val lapsDb = mockk<LapsDatabaseManager>(relaxed = true)
        val locationsDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        val homePos = LatLng(48.1370, 11.5760)
        every { summariesDb.getExtremaForWorkouts(listOf(1L, 2L, 3L)) } returns listOf(
            WorkoutSummariesDatabaseManager.ExtremaRecord(1L, SensorType.LATITUDE, ExtremaType.START, 0.0, homePos)
        )
        every { stravaDb.getStravaActivityDataForWorkouts(listOf("file_1", "file_2", "file_3")) } returns mapOf("file_1" to "{}")
        every { clusterDb.getClusterNamesForIds(setOf(11L)) } returns mapOf(11L to "Morning Loop")
        every { lapsDb.getLapsForWorkouts(listOf(1L, 2L, 3L)) } returns mapOf(
            1L to listOf(LapData(1L, 1L, 1L, null, 600, 3000.0, 5.0))
        )
        val cpd = mockk<CardioPowerDynamicsRecord>(relaxed = true)
        every { summariesDb.getCardioPowerDynamicsForWorkouts(listOf(1L, 2L, 3L)) } returns mapOf(1L to cpd)

        every { sportDb.getBSportType(1L) } returns BSportType.BIKE
        every { sportDb.getUIName(1L) } returns "Road Bike"
        every { sportDb.getStravaName(1L) } returns "Ride"
        every { equipDb.getEquipmentItems() } returns listOf(
            EquipmentDbHelper.EquipmentData(7L, "Gravel Bike", BSportType.BIKE, 0, null, null)
        )
        every { locationsDb.allLocations } returns listOf(
            KnownLocationsDatabaseManager.MyLocation(1L, homePos.latitude, homePos.longitude, "Home", 500.0, 250, 1)
        )

        // Ordered DESC by timestampMs, matching AthleteMetricsDatabaseManager.getEntriesByType
        every { metricsDb.getEntriesByType(AthleteMetricType.FTP_WATTS) } returns listOf(
            AthleteMetricEntry(2L, 2_000_000L, AthleteMetricType.FTP_WATTS, 310.0),
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.FTP_WATTS, 275.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.WEIGHT_KG) } returns listOf(
            AthleteMetricEntry(3L, 2_000_000L, AthleteMetricType.WEIGHT_KG, 70.5)
        )

        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { clusterDb },
            lapsDbProvider = { lapsDb },
            knownLocationsDbProvider = { locationsDb },
            athleteMetricsDbProvider = { metricsDb },
            fallbackFtpProvider = { 250.0 },
            fallbackWeightKgProvider = { 75.0 }
        )

        val batch = loader.loadForSnapshots(
            listOf(
                snapshot(1L, startTimeS = 1_500L), // 1_500_000ms -> matches entry 1 (275W) & fallback-to-latest weight (70.5kg)
                snapshot(2L, startTimeS = 500L),  // 500_000ms (< all) -> falls back to latest entry (310W, 70.5kg)
                snapshot(3L, startTimeS = 0L)     // timestamp <= 0 -> falls back to SettingsDataStore defaults (250W, 75.0kg)
            )
        )

        assertEquals(1, batch.extrema[1L]?.size)
        assertEquals("{}", batch.stravaData["file_1"])
        assertEquals("Morning Loop", batch.clusterNames[11L])
        assertEquals(1, batch.laps[1L]?.size)
        assertNotNull(batch.cardioPowerDynamics[1L])
        assertEquals("Road Bike", batch.sportTypes[1L]?.sportName)
        assertEquals("Gravel Bike", batch.equipmentNames[7L])
        assertEquals("Home", batch.locationNames[homePos])

        assertEquals(275.0, batch.athleteMetrics[1L]!!.effectiveFtpWatts, 1e-6)
        assertEquals(70.5, batch.athleteMetrics[1L]!!.effectiveWeightKg, 1e-6)
        assertEquals(310.0, batch.athleteMetrics[2L]!!.effectiveFtpWatts, 1e-6)
        assertEquals(70.5, batch.athleteMetrics[2L]!!.effectiveWeightKg, 1e-6)
        assertEquals(250.0, batch.athleteMetrics[3L]!!.effectiveFtpWatts, 1e-6)
        assertEquals(75.0, batch.athleteMetrics[3L]!!.effectiveWeightKg, 1e-6)

        // Single batch scan invariants
        verify(exactly = 1) { locationsDb.allLocations }
        verify(exactly = 0) { locationsDb.getMyLocation(any<LatLng>()) }
        verify(exactly = 1) { metricsDb.getEntriesByType(AthleteMetricType.FTP_WATTS) }
        verify(exactly = 1) { metricsDb.getEntriesByType(AthleteMetricType.WEIGHT_KG) }
        verify(exactly = 0) { metricsDb.getEntryEffectiveAt(any(), any()) }
    }

    @Test
    fun testLoadForSnapshots_emptyList_returnsEmptyBatchWithoutQueryingDbs_TST_DAT_041_3() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val clusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
        val lapsDb = mockk<LapsDatabaseManager>(relaxed = true)
        val locationsDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { clusterDb },
            lapsDbProvider = { lapsDb },
            knownLocationsDbProvider = { locationsDb },
            athleteMetricsDbProvider = { metricsDb }
        )

        val batch = loader.loadForSnapshots(emptyList())

        org.junit.Assert.assertTrue(batch.extrema.isEmpty())
        org.junit.Assert.assertTrue(batch.stravaData.isEmpty())
        org.junit.Assert.assertTrue(batch.clusterNames.isEmpty())
        org.junit.Assert.assertTrue(batch.laps.isEmpty())
        org.junit.Assert.assertFalse(batch.hasEquipmentNames)
        org.junit.Assert.assertFalse(batch.hasLocationNames)
        org.junit.Assert.assertFalse(batch.hasCardioPowerDynamics)

        verify(exactly = 0) { summariesDb.getExtremaForWorkouts(any()) }
        verify(exactly = 0) { stravaDb.getStravaActivityDataForWorkouts(any()) }
        verify(exactly = 0) { clusterDb.getClusterNamesForIds(any()) }
        verify(exactly = 0) { lapsDb.getLapsForWorkouts(any()) }
        verify(exactly = 0) { equipDb.getEquipmentItems() }
        verify(exactly = 0) { locationsDb.allLocations }
        verify(exactly = 0) { metricsDb.getEntriesByType(any()) }
    }

    @Test
    @Tst("TST-STB-042.1")
    fun testLoadForSingleWorkout_populatesAllNineMapsSymmetricallyWithBatch_TST_DAT_041_3() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val clusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
        val lapsDb = mockk<LapsDatabaseManager>(relaxed = true)
        val locationsDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        val homePos = LatLng(48.1370, 11.5760)
        val record = WorkoutSummariesDatabaseManager.ExtremaRecord(42L, SensorType.LATITUDE, ExtremaType.START, 0.0, homePos)
        val lap = LapData(1L, 42L, 1L, null, 300, 1500.0, 5.0)
        val cpd = mockk<CardioPowerDynamicsRecord>(relaxed = true)

        every { summariesDb.getExtremaForWorkouts(listOf(42L)) } returns listOf(record)
        every { stravaDb.getStravaActivityData("file_42") } returns "{\"id\":42}"
        every { clusterDb.getClusterNameById(11L) } returns "Hill Repeats"
        every { lapsDb.getLaps(42L) } returns listOf(lap)
        every { summariesDb.getCardioPowerDynamics(42L) } returns cpd
        every { sportDb.getBSportType(1L) } returns BSportType.BIKE
        every { sportDb.getUIName(1L) } returns "Road Bike"
        every { sportDb.getStravaName(1L) } returns "Ride"
        every { equipDb.getEquipmentItems() } returns listOf(
            EquipmentDbHelper.EquipmentData(7L, "Gravel Bike", BSportType.BIKE, 0, null, null)
        )
        every { locationsDb.allLocations } returns listOf(
            KnownLocationsDatabaseManager.MyLocation(1L, homePos.latitude, homePos.longitude, "Home", 500.0, 250, 1)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.FTP_WATTS) } returns listOf(
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.FTP_WATTS, 280.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.WEIGHT_KG) } returns listOf(
            AthleteMetricEntry(2L, 1_000_000L, AthleteMetricType.WEIGHT_KG, 72.5)
        )

        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { clusterDb },
            lapsDbProvider = { lapsDb },
            knownLocationsDbProvider = { locationsDb },
            athleteMetricsDbProvider = { metricsDb },
            fallbackFtpProvider = { 250.0 },
            fallbackWeightKgProvider = { 75.0 }
        )

        val singleSnap = snapshot(42L, startTimeS = 1_700L, clusterId = 11L)
        val single = loader.loadForSingleWorkout(singleSnap)

        assertEquals(listOf(record), single.extrema[42L])
        assertEquals("{\"id\":42}", single.stravaData["file_42"])
        assertEquals("Hill Repeats", single.clusterNames[11L])
        assertEquals(listOf(lap), single.laps[42L])
        assertEquals(cpd, single.cardioPowerDynamics[42L])
        assertEquals("Road Bike", single.sportTypes[1L]?.sportName)
        assertEquals("Gravel Bike", single.equipmentNames[7L])
        assertEquals("Home", single.locationNames[homePos])
        assertEquals(280.0, single.athleteMetrics[42L]!!.effectiveFtpWatts, 1e-6)
        assertEquals(72.5, single.athleteMetrics[42L]!!.effectiveWeightKg, 1e-6)
        assertTrue(single.hasCardioPowerDynamics)
        assertTrue(single.hasEquipmentNames)
        assertTrue(single.hasLocationNames)

        // Single-vs-batch parity check against loadForSnapshots(listOf(singleSnap))
        every { stravaDb.getStravaActivityDataForWorkouts(listOf("file_42")) } returns mapOf("file_42" to "{\"id\":42}")
        every { clusterDb.getClusterNamesForIds(setOf(11L)) } returns mapOf(11L to "Hill Repeats")
        every { lapsDb.getLapsForWorkouts(listOf(42L)) } returns mapOf(42L to listOf(lap))
        every { summariesDb.getCardioPowerDynamicsForWorkouts(listOf(42L)) } returns mapOf(42L to cpd)

        val batch = loader.loadForSnapshots(listOf(singleSnap))
        assertEquals(batch, single)
    }

    @Test
    @Tst("TST-STB-042.1")
    fun testLoadForSnapshots_chunksOver999IdsNamesAndClustersToAtMost500_TST_STB_042_1() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val clusterDb = mockk<WorkoutClusterDatabaseManager>(relaxed = true)
        val lapsDb = mockk<LapsDatabaseManager>(relaxed = true)
        val locationsDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        val extremaChunks = mutableListOf<Int>()
        val stravaChunks = mutableListOf<Int>()
        val clusterChunks = mutableListOf<Int>()
        val lapsChunks = mutableListOf<Int>()
        val cpdChunks = mutableListOf<Int>()

        val idChunkSlot = slot<Collection<Long>>()
        every { summariesDb.getExtremaForWorkouts(capture(idChunkSlot)) } answers {
            val ids = idChunkSlot.captured
            extremaChunks.add(ids.size)
            ids.map { id ->
                WorkoutSummariesDatabaseManager.ExtremaRecord(id, SensorType.POWER, ExtremaType.AVG, 200.0 + id, null)
            }
        }
        val stravaSlot = slot<Collection<String>>()
        every { stravaDb.getStravaActivityDataForWorkouts(capture(stravaSlot)) } answers {
            val names = stravaSlot.captured
            stravaChunks.add(names.size)
            names.associateWith { "{\"name\":\"$it\"}" }
        }
        val clusterSlot = slot<Collection<Long>>()
        every { clusterDb.getClusterNamesForIds(capture(clusterSlot)) } answers {
            val cids = clusterSlot.captured
            clusterChunks.add(cids.size)
            cids.associateWith { "Cluster $it" }
        }
        val lapsSlot = slot<List<Long>>()
        every { lapsDb.getLapsForWorkouts(capture(lapsSlot)) } answers {
            val ids = lapsSlot.captured
            lapsChunks.add(ids.size)
            ids.associateWith { id -> listOf(LapData(id, id, 1L, null, 60, 300.0, 5.0)) }
        }
        val cpdSlot = slot<Collection<Long>>()
        every { summariesDb.getCardioPowerDynamicsForWorkouts(capture(cpdSlot)) } answers {
            val ids = cpdSlot.captured
            cpdChunks.add(ids.size)
            ids.associateWith { mockk<CardioPowerDynamicsRecord>(relaxed = true) }
        }

        every { sportDb.getBSportType(any()) } returns BSportType.BIKE
        every { sportDb.getUIName(any()) } returns "Cycling"
        every { sportDb.getStravaName(any()) } returns "Ride"

        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { clusterDb },
            lapsDbProvider = { lapsDb },
            knownLocationsDbProvider = { locationsDb },
            athleteMetricsDbProvider = { metricsDb },
            fallbackFtpProvider = { 250.0 },
            fallbackWeightKgProvider = { 75.0 }
        )

        val total = 1_250
        val snapshots = (1L..total.toLong()).map { id ->
            snapshot(id = id, startTimeS = 1_700_000L + id, clusterId = 10_000L + id)
        }
        val batch = loader.loadForSnapshots(snapshots)

        assertEquals(listOf(500, 500, 250), extremaChunks)
        assertEquals(listOf(500, 500, 250), stravaChunks)
        assertEquals(listOf(500, 500, 250), clusterChunks)
        assertEquals(listOf(500, 500, 250), lapsChunks)
        assertEquals(listOf(500, 500, 250), cpdChunks)
        assertTrue((extremaChunks + stravaChunks + clusterChunks + lapsChunks + cpdChunks).all { it <= 500 })

        assertEquals(total, batch.extrema.size)
        assertEquals(total, batch.stravaData.size)
        assertEquals(total, batch.clusterNames.size)
        assertEquals(total, batch.laps.size)
        assertEquals(total, batch.cardioPowerDynamics.size)
        assertEquals("Cluster 11250", batch.clusterNames[11_250L])
    }

    @Test
    @Tst("TST-STB-042.1")
    fun testResolveAthleteMetrics_filtersNonFiniteAndOverflowValues_TST_STB_042_1() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        every { sportDb.getBSportType(any()) } returns BSportType.BIKE
        every { sportDb.getUIName(any()) } returns "Cycling"
        every { metricsDb.getEntriesByType(AthleteMetricType.FTP_WATTS) } returns listOf(
            AthleteMetricEntry(3L, 3_000_000L, AthleteMetricType.FTP_WATTS, Double.POSITIVE_INFINITY),
            AthleteMetricEntry(2L, 2_000_000L, AthleteMetricType.FTP_WATTS, Double.NaN),
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.FTP_WATTS, Double.MAX_VALUE)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.WEIGHT_KG) } returns listOf(
            AthleteMetricEntry(3L, 3_000_000L, AthleteMetricType.WEIGHT_KG, Double.POSITIVE_INFINITY),
            AthleteMetricEntry(2L, 2_000_000L, AthleteMetricType.WEIGHT_KG, Double.NaN),
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.WEIGHT_KG, 1e39)
        )

        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            athleteMetricsDbProvider = { metricsDb },
            fallbackFtpProvider = { 265.0 },
            fallbackWeightKgProvider = { 73.5 }
        )

        val batch = loader.loadForSnapshots(
            listOf(
                snapshot(1L, startTimeS = 3_500L),
                snapshot(2L, startTimeS = 2_500L),
                snapshot(3L, startTimeS = 1_500L)
            )
        )

        for (id in 1L..3L) {
            val metrics = batch.athleteMetrics[id]!!
            assertEquals("Non-finite/overflow FTP must fall back cleanly", 265.0, metrics.effectiveFtpWatts, 1e-6)
            assertEquals("Non-finite/Float-overflow weight must fall back cleanly", 73.5, metrics.effectiveWeightKg, 1e-6)
        }
    }

    @Test
    @Tst("TST-STB-042.1")
    fun testSafeCall_swallowsExceptionButRethrowsCancellationAndError_TST_STB_042_1() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        every { sportDb.getBSportType(any()) } returns BSportType.BIKE
        every { sportDb.getUIName(any()) } returns "Cycling"

        val exceptionLoader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { throw IllegalStateException("DB closed") }
        )
        val recovered = exceptionLoader.loadForSingleWorkout(snapshot(1L, startTimeS = 1_000L, clusterId = 5L))
        assertTrue(recovered.clusterNames.isEmpty())

        val cancellationLoader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { throw CancellationException("job cancelled") }
        )
        var cancellationPropagated = false
        try {
            cancellationLoader.loadForSingleWorkout(snapshot(1L, startTimeS = 1_000L, clusterId = 5L))
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }
        assertTrue("CancellationException must not be swallowed by safeCall", cancellationPropagated)

        val errorLoader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            clusterDbProvider = { throw AssertionError("fatal error") }
        )
        var errorPropagated = false
        try {
            errorLoader.loadForSingleWorkout(snapshot(1L, startTimeS = 1_000L, clusterId = 5L))
        } catch (_: AssertionError) {
            errorPropagated = true
        }
        assertTrue("Throwable/Error must not be swallowed by safeCall", errorPropagated)
    }

    @Test
    @Tst("TST-WKO-047.2")
    fun testResolveAthleteMetrics_hydratesSportAndDateSpecificHrThresholdsSymmetrically_TST_WKO_047_2() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val summariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val stravaDb = mockk<StravaUploadDbHelper>(relaxed = true)
        val metricsDb = mockk<AthleteMetricsDatabaseManager>(relaxed = true)

        every { sportDb.getBSportType(1L) } returns BSportType.BIKE
        every { sportDb.getUIName(1L) } returns "Road Bike"
        every { sportDb.getBSportType(2L) } returns BSportType.RUN
        every { sportDb.getUIName(2L) } returns "Running"
        every { sportDb.getBSportType(3L) } returns BSportType.UNKNOWN
        every { sportDb.getUIName(3L) } returns "Hike"

        every { metricsDb.getEntriesByType(AthleteMetricType.HR_REST_BPM) } returns listOf(
            AthleteMetricEntry(2L, 2_000_000L, AthleteMetricType.HR_REST_BPM, 48.0),
            AthleteMetricEntry(1L, 1_000_000L, AthleteMetricType.HR_REST_BPM, 52.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.HR_MAX_BIKE_BPM) } returns listOf(
            AthleteMetricEntry(3L, 1_000_000L, AthleteMetricType.HR_MAX_BIKE_BPM, 184.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.HR_MAX_RUN_BPM) } returns listOf(
            AthleteMetricEntry(4L, 1_000_000L, AthleteMetricType.HR_MAX_RUN_BPM, 192.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.LTHR_BIKE_BPM) } returns listOf(
            AthleteMetricEntry(5L, 1_000_000L, AthleteMetricType.LTHR_BIKE_BPM, 166.0)
        )
        every { metricsDb.getEntriesByType(AthleteMetricType.LTHR_RUN_BPM) } returns listOf(
            AthleteMetricEntry(6L, 1_000_000L, AthleteMetricType.LTHR_RUN_BPM, 174.0)
        )

        var fallbackReads = 0
        val loader = BatchMetadataLoader(
            context = context,
            summariesManagerProvider = { summariesDb },
            sportTypeDbProvider = { sportDb },
            equipmentDbProvider = { equipDb },
            stravaUploadDbProvider = { stravaDb },
            athleteMetricsDbProvider = { metricsDb },
            fallbackFtpProvider = { 260.0 },
            fallbackWeightKgProvider = { 72.0 },
            fallbackHrThresholdsProvider = {
                fallbackReads++
                HrThresholdFallbacks(hrRestBpm = 60.0, hrMaxBpm = 190.0)
            }
        )

        val bikeSnap = snapshot(10L, startTimeS = 1_500L, sportId = 1L)
        val runSnap = snapshot(20L, startTimeS = 2_500L, sportId = 2L)
        val otherSnap = snapshot(30L, startTimeS = 2_500L, sportId = 3L)

        val batch = loader.loadForSnapshots(listOf(bikeSnap, runSnap, otherSnap))
        assertEquals("HR settings fallbacks must be read strictly once per batch", 1, fallbackReads)

        // Bike at 1_500_000ms -> historical HRrest 52, Bike HRmax 184, Bike LTHR 166
        val bikeMetrics = batch.athleteMetrics[10L]!!
        assertEquals(52.0, bikeMetrics.effectiveHrRestBpm!!, 1e-6)
        assertEquals(184.0, bikeMetrics.effectiveHrMaxBpm!!, 1e-6)
        assertEquals(166.0, bikeMetrics.effectiveLthrBpm!!, 1e-6)

        // Run at 2_500_000ms -> historical HRrest 48, Run HRmax 192, Run LTHR 174
        val runMetrics = batch.athleteMetrics[20L]!!
        assertEquals(48.0, runMetrics.effectiveHrRestBpm!!, 1e-6)
        assertEquals(192.0, runMetrics.effectiveHrMaxBpm!!, 1e-6)
        assertEquals(174.0, runMetrics.effectiveLthrBpm!!, 1e-6)

        // Other at 2_500_000ms -> HRrest 48, max(Run, Bike) HRmax 192, LTHR null
        val otherMetrics = batch.athleteMetrics[30L]!!
        assertEquals(48.0, otherMetrics.effectiveHrRestBpm!!, 1e-6)
        assertEquals(192.0, otherMetrics.effectiveHrMaxBpm!!, 1e-6)
        org.junit.Assert.assertNull(otherMetrics.effectiveLthrBpm)

        // Single-workout symmetry check
        val singleBike = loader.loadForSingleWorkout(bikeSnap)
        assertEquals(bikeMetrics, singleBike.athleteMetrics[10L])
    }
}
