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

package com.atrainingtracker.trainingtracker.database

import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Real Robolectric SQLite verification for authoritative workout cluster centroid, altitude
 * extrema, spatial bounds, sport, and `preview_paths` reconciliation on reassignment,
 * unassignment, deletion, live finish, and one-time startup/refresh self-healing
 * (`REQ-SET-139`, `TST-SET-139`, `ATT-9789`).
 */
// Linked test specs: TST-SET-139
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutClusterCentroidReconciliationTest {

    private lateinit var context: Context
    private lateinit var clusterDb: WorkoutClusterDatabaseManager
    private lateinit var summariesManager: WorkoutSummariesDatabaseManager
    private lateinit var engine: WorkoutClusterEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAll()
        stubStaticDependencies()
        clusterDb = WorkoutClusterDatabaseManager.getInstance(context)
        summariesManager = WorkoutSummariesDatabaseManager.getInstance(context)
        engine = WorkoutClusterEngine.getInstance(context)
    }

    @After
    fun tearDown() {
        resetAll()
        unmockkAll()
    }

    private fun stubStaticDependencies() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns context
        every { TrainingApplication.getClusterTolEndpoints() } returns 200f
        every { TrainingApplication.getClusterTolApex() } returns 400f
        every { TrainingApplication.getClusterTolDistance() } returns 0.20f
        every { TrainingApplication.getClusterTolAltitudePos() } returns 400f
        every { TrainingApplication.useSportTypeForClustering() } returns true
        every { TrainingApplication.useAltitudePosForClustering() } returns true
        every { TrainingApplication.getClusterScoreThreshold() } returns 1.2f

        val mockSportTypes = mockk<SportTypesRepository>(relaxed = true).apply {
            every { getBSportType(1L) } returns BSportType.BIKE
            every { getBSportType(2L) } returns BSportType.RUN
            every { getBSportType(0L) } returns BSportType.UNKNOWN
        }
        SportTypesRepository.resetForTesting(mockSportTypes)
        KnownLocationsRepository.resetForTesting(mockk(relaxed = true))
        val mockDiscovery = mockk<EquipmentAndSportTypeDiscoveryManager>(relaxed = true)
        val lowConf = mockk<EquipmentAndSportTypeDiscoveryManager.InferredIdentity>(relaxed = true).apply {
            every { sportId } returns 1L
            every { equipmentId } returns -1L
            every { isHighConfidence } returns false
        }
        every { mockDiscovery.resolveIdentity(any<Long>(), any<BSportType>(), any<Double>()) } returns lowConf
        every { mockDiscovery.inferIdentityFromSport(any<Long>()) } returns lowConf
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockDiscovery)
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    private fun resetAll() {
        ClusterWorkoutDataPortRegistry.resetForTesting()
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        WorkoutClusterRepository.resetForTesting(null)
        WorkoutClusterEngine.resetForTesting(null)
        WorkoutClusterDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(null)
        context.deleteDatabase("RouteClusters.db")
        context.deleteDatabase(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(RoutesDatabaseManager.RoutesDbHelper.DB_NAME)
    }

    private data class SeededWorkout(
        val id: Long,
        val start: LatLng,
        val end: LatLng,
        val apex: LatLng,
        val distance: Double,
        val polyline: String,
        val minAlt: LatLng? = null,
        val maxAlt: LatLng? = null,
        val minLat: Double = start.latitude - 0.001,
        val maxLat: Double = apex.latitude + 0.001,
        val minLng: Double = start.longitude - 0.001,
        val maxLng: Double = apex.longitude + 0.001,
        val sportId: Long = 1L
    )

    private fun seedWorkout(
        clusterId: Long,
        timeStart: String,
        distance: Double,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        polyline: String,
        minAlt: LatLng? = null,
        maxAlt: LatLng? = null,
        sportId: Long = 1L
    ): SeededWorkout {
        val minLat = minOf(start.latitude, end.latitude, apex.latitude) - 0.001
        val maxLat = maxOf(start.latitude, end.latitude, apex.latitude) + 0.001
        val minLng = minOf(start.longitude, end.longitude, apex.longitude) - 0.001
        val maxLng = maxOf(start.longitude, end.longitude, apex.longitude) + 0.001
        val id = summariesManager.database.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "Ride $timeStart")
                put(WorkoutSummaries.FILE_BASE_NAME, "file_$timeStart")
                put(WorkoutSummaries.SPORT_ID, sportId)
                put(WorkoutSummaries.B_SPORT, if (sportId == 2L) "RUN" else "BIKE")
                put(WorkoutSummaries.TIME_START, timeStart)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, distance)
                put(WorkoutSummaries.FINISHED, 1)
                put(WorkoutSummaries.CLUSTER_ID, clusterId)
                put(WorkoutSummaries.MAP_POLYLINE, polyline)
                put(WorkoutSummaries.BOUND_MIN_LAT, minLat)
                put(WorkoutSummaries.BOUND_MAX_LAT, maxLat)
                put(WorkoutSummaries.BOUND_MIN_LNG, minLng)
                put(WorkoutSummaries.BOUND_MAX_LNG, maxLng)
            }
        )
        summariesManager.updateExtremaValue(id, SensorType.LATITUDE, ExtremaType.START, start.latitude, start)
        summariesManager.updateExtremaValue(id, SensorType.LATITUDE, ExtremaType.END, end.latitude, end)
        summariesManager.updateExtremaValue(id, SensorType.LINE_DISTANCE_m, ExtremaType.MAX, 500.0, apex)
        if (minAlt != null) {
            summariesManager.updateExtremaValue(id, SensorType.ALTITUDE, ExtremaType.MIN, 430.0, minAlt)
        }
        if (maxAlt != null) {
            summariesManager.updateExtremaValue(id, SensorType.ALTITUDE, ExtremaType.MAX, 470.0, maxAlt)
        }
        return SeededWorkout(
            id, start, end, apex, distance, polyline,
            minAlt, maxAlt, minLat, maxLat, minLng, maxLng, sportId
        )
    }

    private fun seedCluster(
        name: String,
        w: SeededWorkout? = null,
        hitCount: Int = 1,
        previewPaths: List<String> = listOfNotNull(w?.polyline),
        refDistance: Double = w?.distance ?: 2000.0,
        sportId: Long = w?.sportId ?: 1L
    ): Long = clusterDb.insertCluster(
        WorkoutCluster(
            name = name,
            probableSportId = sportId,
            startLat = w?.start?.latitude ?: 48.6600,
            startLng = w?.start?.longitude ?: 9.0550,
            endLat = w?.end?.latitude ?: 48.6601,
            endLng = w?.end?.longitude ?: 9.0551,
            maxDispLat = w?.apex?.latitude ?: 48.6650,
            maxDispLng = w?.apex?.longitude ?: 9.0600,
            refDistance = refDistance,
            hitCount = hitCount,
            bSportType = if (sportId == 2L) BSportType.RUN else BSportType.BIKE,
            previewPaths = previewPaths,
            minLat = w?.minLat, minLng = w?.minLng, maxLat = w?.maxLat, maxLng = w?.maxLng,
            minAltLat = w?.minAlt?.latitude, minAltLng = w?.minAlt?.longitude,
            maxAltLat = w?.maxAlt?.latitude, maxAltLng = w?.maxAlt?.longitude
        )
    )

    private fun snapshotOf(clusterId: Long, w: SeededWorkout): ClusterWorkoutSnapshot = ClusterWorkoutSnapshot(
        id = w.id, clusterId = clusterId, sportId = w.sportId, totalDistance = w.distance,
        mapPolyline = w.polyline, startLatLng = w.start, endLatLng = w.end,
        maxDisplacementLatLng = w.apex, minAltitudeLatLng = w.minAlt, maxAltitudeLatLng = w.maxAlt
    )

    @Test
    fun reassignFromOneHitAndMultiHitCluster_restoresExactSourceAndUpdatesTarget_tstSet139_1() {
        val start = LatLng(48.6600, 9.0550); val end = LatLng(48.6601, 9.0551)
        val bankApex = LatLng(48.6640, 9.0610); val bankMaxAlt = LatLng(48.66175, 9.05937)
        val bakeryApex = LatLng(48.6620, 9.0580); val bakeryMaxAlt = LatLng(48.66031, 9.05991)

        val bankId = seedCluster("Bäcker und Bank", hitCount = 1, refDistance = 2154.4)
        val w455 = seedWorkout(
            bankId, "2026-11-20 08:00:00", 2154.4, start, end, bankApex, "poly_w455", maxAlt = bankMaxAlt
        )
        clusterDb.updateCluster(
            clusterDb.getClusterById(bankId)!!.copy(
                maxDispLat = bankApex.latitude, maxDispLng = bankApex.longitude,
                maxAltLat = bankMaxAlt.latitude, maxAltLng = bankMaxAlt.longitude,
                previewPaths = listOf(w455.polyline)
            )
        )
        val baeckerId = seedCluster("Zum Bäcker", hitCount = 1, refDistance = 1910.0)
        val wB1 = seedWorkout(
            baeckerId, "2026-11-21 08:00:00", 1910.0, start, end, bakeryApex,
            "poly_b1", minAlt = LatLng(48.6602, 9.0560), maxAlt = bakeryMaxAlt
        )
        clusterDb.updateCluster(clusterDb.getClusterById(baeckerId)!!.copy(previewPaths = listOf(wB1.polyline)))

        val w999 = seedWorkout(
            bankId, "2026-11-27 08:00:00", 1950.0, start, end, bakeryApex,
            "poly_w999", minAlt = LatLng(48.6605, 9.0565), maxAlt = bakeryMaxAlt
        )
        engine.onWorkoutFinished(context, snapshotOf(bankId, w999))
        assertEquals(2, clusterDb.getClusterById(bankId)!!.hitCount)

        engine.assignClusterToWorkout(context, w999.id, baeckerId, forceIdentity = true)
        val healedBank = clusterDb.getClusterById(bankId)!!
        assertEquals(1, healedBank.hitCount)
        assertEquals(2154.4, healedBank.refDistance, 1e-4)
        assertEquals(bankApex.latitude, healedBank.maxDispLat, 1e-6)
        assertNull("minAlt must clear when surviving member has null minAlt", healedBank.minAltLat)
        assertEquals(bankMaxAlt.latitude, healedBank.maxAltLat!!, 1e-6)
        assertEquals(listOf(w455.polyline), healedBank.previewPaths)

        val updatedBaecker = clusterDb.getClusterById(baeckerId)!!
        assertEquals(2, updatedBaecker.hitCount)
        assertEquals(1930.0, updatedBaecker.refDistance, 1e-4)
        assertEquals(listOf(w999.polyline, wB1.polyline), updatedBaecker.previewPaths)

        engine.moveWorkoutToCluster(context, w455.id, bankId, baeckerId)
        val emptyBank = clusterDb.getClusterById(bankId)
        assertNotNull("Zero-member cluster MUST NOT be auto-deleted (REQ-SET-037)", emptyBank)
        assertEquals(0, emptyBank!!.hitCount)
        assertTrue(emptyBank.previewPaths.isEmpty())
        assertEquals(3, clusterDb.getClusterById(baeckerId)!!.hitCount)
    }

    @Test
    fun createNewClusterFromMisassignedWorkout_healsPreviousCluster_tstSet139_1() {
        val start = LatLng(48.7000, 9.1000)
        val end = LatLng(48.7001, 9.1001)
        val oldId = seedCluster("Old Loop", hitCount = 2, refDistance = 5000.0)
        val wKeep = seedWorkout(oldId, "2026-11-20 09:00:00", 5000.0, start, end, LatLng(48.710, 9.110), "poly_keep")
        val wMove = seedWorkout(oldId, "2026-11-22 09:00:00", 7000.0, start, end, LatLng(48.730, 9.130), "poly_move")
        clusterDb.updateCluster(
            clusterDb.getClusterById(oldId)!!.copy(
                refDistance = 6000.0,
                previewPaths = listOf(wMove.polyline, wKeep.polyline)
            )
        )

        val newId = engine.createNewClusterFromWorkout(context, wMove.id, customName = "Long Variant")
        assertTrue(newId > 0L)

        val healedOld = clusterDb.getClusterById(oldId)!!
        assertEquals(1, healedOld.hitCount)
        assertEquals(5000.0, healedOld.refDistance, 1e-4)
        assertEquals(48.710, healedOld.maxDispLat, 1e-6)
        assertEquals(listOf(wKeep.polyline), healedOld.previewPaths)

        val createdNew = clusterDb.getClusterById(newId)!!
        assertEquals(1, createdNew.hitCount)
        assertEquals(7000.0, createdNew.refDistance, 1e-4)
        assertEquals(listOf(wMove.polyline), createdNew.previewPaths)
    }

    @Test
    fun unassignAndDeleteWorkout_recomputesExactSurvivingCentroidAndStripsPhantomPreviews_tstSet139_2() {
        val start = LatLng(48.6800, 9.0200)
        val end = LatLng(48.6802, 9.0202)
        val cId = seedCluster("Two Hit Route", hitCount = 2, refDistance = 4000.0)
        val w1 = seedWorkout(
            cId, "2026-11-18 07:00:00", 3000.0, start, end, LatLng(48.685, 9.025),
            "poly_w1", minAlt = LatLng(48.681, 9.021), maxAlt = LatLng(48.684, 9.024)
        )
        val w2 = seedWorkout(
            cId, "2026-11-19 07:00:00", 5000.0, start, end, LatLng(48.695, 9.035),
            "poly_w2", minAlt = LatLng(48.682, 9.022), maxAlt = LatLng(48.694, 9.034)
        )
        clusterDb.updateCluster(
            clusterDb.getClusterById(cId)!!.copy(previewPaths = listOf(w2.polyline, w1.polyline))
        )

        // Unassign w2 -> cluster restores w1 exactly
        engine.unassignClusterFromWorkout(context, w2.id)
        val afterUnassign = clusterDb.getClusterById(cId)!!
        assertEquals(1, afterUnassign.hitCount)
        assertEquals(3000.0, afterUnassign.refDistance, 1e-4)
        assertEquals(48.685, afterUnassign.maxDispLat, 1e-6)
        assertEquals(listOf(w1.polyline), afterUnassign.previewPaths)

        // Delete w1 from WorkoutSummaries then notify engine -> 0 hits, empty previews, row preserved
        summariesManager.deleteWorkout(w1.id)
        engine.onWorkoutDeleted(
            context,
            ClusterWorkoutSnapshot(id = w1.id, clusterId = cId, startLatLng = start, endLatLng = end)
        )
        val afterDelete = clusterDb.getClusterById(cId)!!
        assertEquals(0, afterDelete.hitCount)
        assertTrue(afterDelete.previewPaths.isEmpty())
    }

    @Test
    fun liveFinishAndRetentionPrunedCluster_preservesLifetimeHitCountAndAvoidsDoubleCounting_tstSet139_2() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6960, 9.0180)
        val prunedId = seedCluster(
            name = "Zum Bäcker",
            hitCount = 63,
            previewPaths = listOf("old_p1", "old_p2", "old_p3", "old_p4", "old_p5"),
            refDistance = 1950.0
        )
        val surviving1 = seedWorkout(prunedId, "2026-11-20 07:00:00", 1940.0, start, end, apex, "surv_1")
        val surviving2 = seedWorkout(prunedId, "2026-11-21 07:00:00", 1960.0, start, end, apex, "surv_2")

        // 1. High-confidence live finish (updateWorkoutClusterId -> onWorkoutFinished): 63 -> 64
        val highConfW = seedWorkout(prunedId, "2026-11-27 07:00:00", 1950.0, start, end, apex, "high_conf_poly")
        engine.onWorkoutFinished(
            context,
            ClusterWorkoutSnapshot(
                id = highConfW.id, clusterId = prunedId, sportId = 1L, totalDistance = 1950.0,
                mapPolyline = highConfW.polyline, startLatLng = start, endLatLng = end, maxDisplacementLatLng = apex
            )
        )
        val afterHighConf = clusterDb.getClusterById(prunedId)!!
        assertEquals(64, afterHighConf.hitCount)
        assertEquals(5, afterHighConf.previewPaths.size)
        assertEquals("high_conf_poly", afterHighConf.previewPaths.first())

        // 2. Low-confidence live finish (assignClusterToWorkout -> onWorkoutFinished): 64 -> 65, NO double count
        val lowConfW = seedWorkout(-1L, "2026-11-27 08:00:00", 1955.0, start, end, apex, "low_conf_poly")
        engine.assignClusterToWorkout(context, lowConfW.id, prunedId)
        val afterAssign = clusterDb.getClusterById(prunedId)!!
        assertEquals(65, afterAssign.hitCount)
        engine.onWorkoutFinished(
            context,
            ClusterWorkoutSnapshot(
                id = lowConfW.id, clusterId = prunedId, sportId = 1L, totalDistance = 1955.0,
                mapPolyline = lowConfW.polyline, startLatLng = start, endLatLng = end, maxDisplacementLatLng = apex
            )
        )
        assertEquals(65, clusterDb.getClusterById(prunedId)!!.hitCount)

        // 3. Same-cluster re-assignment guard: stays 65
        engine.assignClusterToWorkout(context, lowConfW.id, prunedId, forceIdentity = true)
        assertEquals(65, clusterDb.getClusterById(prunedId)!!.hitCount)

        // 4. Delete on retention-pruned cluster: 65 -> 64 (NOT clobbered to surviving count 3!)
        summariesManager.deleteWorkout(lowConfW.id)
        engine.onWorkoutDeleted(
            context,
            ClusterWorkoutSnapshot(id = lowConfW.id, clusterId = prunedId, startLatLng = start, endLatLng = end)
        )
        val afterPrunedDelete = clusterDb.getClusterById(prunedId)!!
        assertEquals(64, afterPrunedDelete.hitCount)
        assertEquals(
            listOf(highConfW.polyline, surviving2.polyline, surviving1.polyline),
            afterPrunedDelete.previewPaths
        )
    }

    private fun seedDriftedRepairFixture(): Triple<Long, Long, Long> {
        val start = LatLng(48.6600, 9.0550); val end = LatLng(48.6601, 9.0551)
        val trueApex = LatLng(48.6640, 9.0610); val trueMaxAlt = LatLng(48.66175, 9.05937)
        val driftedId = seedCluster(
            name = "Bäcker und Bank", hitCount = 1,
            previewPaths = listOf("p1", "p2", "p3", "p4", "p5"), refDistance = 1997.8
        )
        seedWorkout(driftedId, "2026-11-20 08:00:00", 2154.4, start, end, trueApex, "real_w455", maxAlt = trueMaxAlt)
        val emptyId = seedCluster("Ghost Cluster", hitCount = 2, previewPaths = listOf("ghost"), refDistance = 3000.0)
        val prunedId = seedCluster(
            "Pruned Loop", hitCount = 25, previewPaths = listOf("s_a", "s_b"), refDistance = 9999.0
        )
        seedWorkout(prunedId, "2026-11-25 08:00:00", 4200.0, start, end, trueApex, "pruned_surv")
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putInt("last_cluster_bounds_repair_v5", 5)
            .putInt(WorkoutClusterRepository.SP_KEY_LAST_APEX_REPAIR, 2)
            .putInt(WorkoutClusterRepository.SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0)
            .commit()
        return Triple(driftedId, emptyId, prunedId)
    }

    @Test
    fun healDriftedClustersIfPending_repairsIdempotentlyAndSerializesConcurrentRefresh_tstSet139_3() = runBlocking {
        val (driftedId, emptyId, prunedId) = seedDriftedRepairFixture()
        val healEntered = CompletableDeferred<Unit>()
        val releaseHeal = CompletableDeferred<Unit>()
        val spyEngine = spyk(engine)
        every { spyEngine.healAllClusterCentroidsAndPreviews(any()) } answers {
            healEntered.complete(Unit)
            runBlocking { releaseHeal.await() }
            callOriginal()
        }
        WorkoutClusterEngine.resetForTesting(spyEngine)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repo = WorkoutClusterRepository(context, scope, Dispatchers.IO)
        try {
            val healJob = repo.triggerDriftedClusterHealIfPending()
            healEntered.await()
            val concurrentRefresh = async(Dispatchers.IO) { repo.refreshClusters(forceShowProgress = false) }
            releaseHeal.complete(Unit)
            healJob.join()
            concurrentRefresh.await()

            val healedBank = clusterDb.getClusterById(driftedId)!!
            assertEquals(2154.4, healedBank.refDistance, 1e-4)
            assertEquals(48.66175, healedBank.maxAltLat!!, 1e-6)
            assertEquals(listOf("real_w455"), healedBank.previewPaths)
            assertEquals(0, clusterDb.getClusterById(emptyId)!!.hitCount)
            assertTrue(clusterDb.getClusterById(emptyId)!!.previewPaths.isEmpty())
            assertEquals(25, clusterDb.getClusterById(prunedId)!!.hitCount)
            assertEquals(listOf("pruned_surv"), clusterDb.getClusterById(prunedId)!!.previewPaths)
            assertEquals(listOf("real_w455"), repo.allClusters.value.first { it.id == driftedId }.previewPaths)

            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            assertEquals(1, prefs.getInt(WorkoutClusterRepository.SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0))
            assertEquals(0, repo.healDriftedClustersIfPending())
            verify(exactly = 1) { spyEngine.healAllClusterCentroidsAndPreviews(any()) }

            prefs.edit().putInt(WorkoutClusterRepository.SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0).commit()
            every { spyEngine.healAllClusterCentroidsAndPreviews(any()) } throws IllegalStateException("SQLite I/O")
            assertTrue(runCatching { repo.healDriftedClustersIfPending() }.isFailure)
            assertEquals(0, prefs.getInt(WorkoutClusterRepository.SP_KEY_LAST_CENTROID_PREVIEW_REPAIR, 0))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun onWorkoutSportChanged_updatesMajoritySportWithoutHitCountInflationOrCentroidDrift_tstSet139_2() {
        val start = LatLng(48.6600, 9.0550); val end = LatLng(48.6601, 9.0551); val apex = LatLng(48.6650, 9.0600)
        val cid = seedCluster(
            name = "Sport Edit Loop", hitCount = 1, previewPaths = listOf("poly_sport"), refDistance = 2500.0
        )
        val w = seedWorkout(cid, "2026-11-26 08:00:00", 2500.0, start, end, apex, "poly_sport", sportId = 1L)
        val before = clusterDb.getClusterById(cid)!!

        val sportUpdate = ContentValues().apply { put(WorkoutSummaries.SPORT_ID, 2L) }
        val where = "${WorkoutSummaries.C_ID} = ?"
        summariesManager.database.update(WorkoutSummaries.TABLE, sportUpdate, where, arrayOf(w.id.toString()))
        engine.onWorkoutSportChanged(newW = snapshotOf(cid, w.copy(sportId = 2L)), oldW = snapshotOf(cid, w))

        val after = clusterDb.getClusterById(cid)!!
        assertEquals(1, after.hitCount)
        assertEquals(2L, after.probableSportId)
        assertEquals(BSportType.RUN, after.bSportType)
        assertEquals(2500.0, after.refDistance, 1e-6)
        assertEquals(before.startLat, after.startLat, 1e-6)
        assertEquals(before.maxDispLat, after.maxDispLat, 1e-6)
        assertEquals(listOf("poly_sport"), after.previewPaths)

        val prunedId = seedCluster(
            "Pruned Sport Loop", hitCount = 63, previewPaths = listOf("p_1"), refDistance = 3000.0
        )
        val p1 = seedWorkout(prunedId, "2026-11-26 09:00:00", 3000.0, start, end, apex, "p_1", sportId = 1L)
        summariesManager.database.update(WorkoutSummaries.TABLE, sportUpdate, where, arrayOf(p1.id.toString()))
        engine.onWorkoutSportChanged(snapshotOf(prunedId, p1.copy(sportId = 2L)), snapshotOf(prunedId, p1))

        val prunedAfter = clusterDb.getClusterById(prunedId)!!
        assertEquals(63, prunedAfter.hitCount)
        assertEquals(2L, prunedAfter.probableSportId)
        assertEquals(BSportType.RUN, prunedAfter.bSportType)
    }
}
