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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM unit tests for vertical-relief altitude-extrema gating (`MIN_VERTICAL_RELIEF_M = 25.0`),
 * bounded log-scaled hit-count tie-breaking, and outlier-clamped EWMA distance drift robustness
 * (`REQ-SET-065`, `TST-SET-052`, `ATT-9791`).
 */
class WorkoutClusterEngineTest {

    private val mockContext = mockk<Context>(relaxed = true)
    private lateinit var engine: WorkoutClusterEngine

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.useSportTypeForClustering() } returns true
        every { TrainingApplication.useAltitudePosForClustering() } returns true
        every { TrainingApplication.getClusterTolEndpoints() } returns 200f
        every { TrainingApplication.getClusterTolApex() } returns 400f
        every { TrainingApplication.getClusterTolDistance() } returns 0.20f
        every { TrainingApplication.getClusterTolAltitudePos() } returns 145f
        every { TrainingApplication.getClusterScoreThreshold() } returns 1.2f

        every { mockContext.applicationContext } returns mockContext
        WorkoutClusterEngine.resetForTesting(null)
        engine = WorkoutClusterEngine.getInstance(mockContext)
    }

    @After
    fun tearDown() {
        WorkoutClusterEngine.resetForTesting(null)
        unmockkAll()
    }

    private fun cluster(
        id: Long,
        name: String,
        start: LatLng = LatLng(48.6900, 9.0100),
        end: LatLng = LatLng(48.6901, 9.0101),
        apex: LatLng = LatLng(48.6960, 9.0180),
        refDistance: Double = 1900.0,
        hitCount: Int = 1,
        minAltPos: LatLng? = LatLng(48.6910, 9.0110),
        maxAltPos: LatLng? = LatLng(48.6950, 9.0170),
        bSportType: BSportType = BSportType.BIKE
    ): WorkoutCluster = WorkoutCluster(
        id = id,
        name = name,
        probableSportId = 1L,
        startLat = start.latitude,
        startLng = start.longitude,
        endLat = end.latitude,
        endLng = end.longitude,
        maxDispLat = apex.latitude,
        maxDispLng = apex.longitude,
        refDistance = refDistance,
        hitCount = hitCount,
        bSportType = bSportType,
        minAltLat = minAltPos?.latitude,
        minAltLng = minAltPos?.longitude,
        maxAltLat = maxAltPos?.latitude,
        maxAltLng = maxAltPos?.longitude
    )

    @Test
    fun verticalReliefGate_skipsAltitudeTermsBelow25mAndUsesFourTermWeights_TST_SET_052() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6960, 9.0180)
        val cand = cluster(
            id = 1L,
            name = "Flat Loop",
            start = start,
            end = end,
            apex = apex,
            refDistance = 2000.0,
            hitCount = 3,
            minAltPos = LatLng(48.6910, 9.0110),
            maxAltPos = LatLng(48.6950, 9.0170)
        )

        // Start offset ~100 m north -> expected 4-term score = (dist / 200) * 0.25
        val shiftedStart = LatLng(48.6909, 9.0100)
        val expected4Term = (engine.distanceBetween(shiftedStart, start) / 200f) * 0.25

        // Divergent altitude extrema coordinates that would dominate 6-term scoring under 145 m tolAlt
        val noisyMinAlt = LatLng(48.7200, 9.0500)
        val noisyMaxAlt = LatLng(48.6600, 8.9700)

        // Relief = 445.6 - 435.6 = 10.0 m (< 25.0 m) -> altitude terms gated off completely
        val flatScore = engine.calculateSimilarity(
            start = shiftedStart,
            end = end,
            apex = apex,
            distance = 2000.0,
            cluster = cand,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = noisyMinAlt,
            maxAltPos = noisyMaxAlt,
            minAltValue = 435.6,
            maxAltValue = 445.6
        )
        assertEquals("Flat route (< 25m relief) must use pure 4-term 0.25 weight", expected4Term, flatScore, 1e-4)

        // Boundary check: 24.9 m -> still gated off
        val belowBoundaryScore = engine.calculateSimilarity(
            start = shiftedStart,
            end = end,
            apex = apex,
            distance = 2000.0,
            cluster = cand,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = noisyMinAlt,
            maxAltPos = noisyMaxAlt,
            minAltValue = 400.0,
            maxAltValue = 424.9
        )
        assertEquals(expected4Term, belowBoundaryScore, 1e-4)
    }

    @Test
    fun verticalReliefGate_zumBaeckerFlatLoopBeatsOneHitDetourDespiteAltitudeNoise_TST_SET_052() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val zumBaeckerApex = LatLng(48.6960, 9.0180)
        val detourApex = LatLng(48.6972, 9.0195) // ~170 m detour apex offset

        val todayMinAlt = LatLng(48.6920, 9.0120)
        val todayMaxAlt = LatLng(48.6940, 9.0150)

        // 63-hit established loop whose averaged minAlt/maxAlt centroids drifted ~110 m from flat-route jitter
        val zumBaecker = cluster(
            id = 10L,
            name = "Zum Bäcker",
            start = start,
            end = end,
            apex = zumBaeckerApex,
            refDistance = 1950.0,
            hitCount = 63,
            minAltPos = LatLng(48.6930, 9.0120),
            maxAltPos = LatLng(48.6950, 9.0150)
        )
        // 1-hit detour whose single minAlt/maxAlt happened to align 1 m from today's barometer reading
        val baeckerUndBank = cluster(
            id = 11L,
            name = "Bäcker und Bank",
            start = start,
            end = end,
            apex = detourApex,
            refDistance = 1910.0,
            hitCount = 1,
            minAltPos = todayMinAlt,
            maxAltPos = todayMaxAlt
        )

        val ranked = engine.scoreClusters(
            clusters = listOf(baeckerUndBank, zumBaecker),
            start = start,
            end = end,
            apex = zumBaeckerApex,
            distance = 1900.0,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = todayMinAlt,
            maxAltPos = todayMaxAlt,
            minAltValue = 435.6,
            maxAltValue = 445.6
        )

        assertEquals("Zum Bäcker must rank first on ~10m flat relief", zumBaecker.id, ranked[0].first.id)
        val suggested = engine.suggestCluster(
            start = start,
            end = end,
            apex = zumBaeckerApex,
            distance = 1900.0,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = todayMinAlt,
            maxAltPos = todayMaxAlt,
            cachedClusters = listOf(baeckerUndBank, zumBaecker),
            minAltValue = 435.6,
            maxAltValue = 445.6
        )
        assertNotNull(suggested)
        assertEquals(zumBaecker.id, suggested?.id)
    }

    @Test
    fun verticalReliefGate_hillyRouteAtOrAbove25mPreserves3dAltitudeDiscrimination_TST_SET_052() {
        val start = LatLng(48.775, 9.182)
        val end = LatLng(48.776, 9.183)
        val apex = LatLng(48.790, 9.200)
        val hillCluster = cluster(
            id = 20L,
            name = "Ridge Climb",
            start = start,
            end = end,
            apex = apex,
            refDistance = 5000.0,
            hitCount = 4,
            minAltPos = LatLng(48.770, 9.175),
            maxAltPos = LatLng(48.795, 9.210)
        )

        val divergentMinAlt = LatLng(48.800, 9.220)
        val divergentMaxAlt = LatLng(48.750, 9.150)

        // Exact boundary 25.0 m -> 3D active
        val boundaryScore = engine.calculateSimilarity(
            start = start,
            end = end,
            apex = apex,
            distance = 5000.0,
            cluster = hillCluster,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = divergentMinAlt,
            maxAltPos = divergentMaxAlt,
            minAltValue = 300.0,
            maxAltValue = 325.0
        )
        assertTrue(
            "25.0m boundary relief must enforce 3D discrimination (score >= 1.0), was $boundaryScore",
            boundaryScore >= 1.0
        )

        // Mountain climb (320 m relief) -> 3D active
        val hillyScore = engine.calculateSimilarity(
            start = start,
            end = end,
            apex = apex,
            distance = 5000.0,
            cluster = hillCluster,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = divergentMinAlt,
            maxAltPos = divergentMaxAlt,
            minAltValue = 280.0,
            maxAltValue = 600.0
        )
        assertTrue("Hilly route (>= 25m) must reject divergent altitude extrema, was $hillyScore", hillyScore >= 1.0)
    }

    @Test
    fun verticalReliefGate_guardsNanPartialNullInvertedAndNegativeSentinelAltitudes_TST_SET_052() {
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(Double.NaN, 500.0))
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(400.0, Double.NaN))
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(Double.NEGATIVE_INFINITY, 500.0))
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(null, 500.0))
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(400.0, null))
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(450.0, 440.0)) // inverted
        assertFalse(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(-9999.0, 100.0)) // sentinel

        // Valid sea-level-straddling route (-10 m to +30 m = 40 m relief) stays active
        assertTrue(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(-10.0, 30.0))
        // Unspecified (both null) preserves legacy REQ-SET-065 behavior
        assertTrue(WorkoutClusterSimilarityMath.hasSufficientVerticalRelief(null, null))

        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6960, 9.0180)
        val cand = cluster(
            id = 21L,
            name = "NaN Guard",
            start = start,
            end = end,
            apex = apex,
            refDistance = 2000.0,
            hitCount = 2,
            minAltPos = LatLng(48.6910, 9.0110),
            maxAltPos = LatLng(48.6950, 9.0170)
        )
        val nanScore = engine.calculateSimilarity(
            start = start,
            end = end,
            apex = apex,
            distance = 2000.0,
            cluster = cand,
            candidateSportTypes = setOf(BSportType.BIKE),
            minAltPos = LatLng(48.7500, 9.0800),
            maxAltPos = LatLng(48.6400, 8.9400),
            minAltValue = Double.NaN,
            maxAltValue = 450.0
        )
        assertTrue(nanScore.isFinite())
        assertEquals("NaN altitude must fall back to 4-term scoring (0.0 for exact 2D match)", 0.0, nanScore, 1e-6)
    }

    @Test
    fun hitCountTieBreaker_breaksMarginalTiesWithoutForcingUnrelatedMatches_TST_SET_052() {
        // Direct math invariants: bounded <= 0.06, 0 for <= 5 hits, 0 for unrelated baseScore >= 0.85
        assertEquals(0.0, WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(1, 0.2), 1e-9)
        assertEquals(0.0, WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(5, 0.2), 1e-9)
        val bonus63 = WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(63, 0.2)
        assertTrue("63-hit bonus ($bonus63) must be positive and <= 0.06", bonus63 in 0.03..0.06)
        assertEquals(0.06, WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(1000, 0.2), 1e-9)
        assertEquals(0.0, WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(1000, 0.85), 1e-9)
        assertEquals(0.0, WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus(1000, 1.25), 1e-9)

        // Close tie: 63-hit cluster with ~24m start offset (~0.030 base) beats 1-hit detour (~0.0125 base)
        val baseStart = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6960, 9.0180)
        val c63 = cluster(
            id = 30L,
            name = "Daily Loop",
            start = LatLng(48.69022, 9.0100), // ~24 m off -> ~0.030 base score
            end = end,
            apex = apex,
            refDistance = 1900.0,
            hitCount = 63
        )
        val c1 = cluster(
            id = 31L,
            name = "One-Hit Variant",
            start = LatLng(48.69009, 9.0100), // ~10 m off -> ~0.0125 base score
            end = end,
            apex = apex,
            refDistance = 1900.0,
            hitCount = 1
        )
        val ranked = engine.scoreClusters(
            clusters = listOf(c1, c63),
            start = baseStart,
            end = end,
            apex = apex,
            distance = 1900.0,
            candidateSportTypes = setOf(BSportType.BIKE)
        )
        assertEquals(c63.id, ranked[0].first.id)

        // Unrelated cluster with 1000 hits and score >= 1.25 must NEVER be forced under threshold 1.2
        val unrelated = cluster(
            id = 32L,
            name = "Unrelated High-Hit",
            start = LatLng(48.6940, 9.0100), // ~445 m
            end = LatLng(48.6940, 9.0100),
            apex = LatLng(48.7050, 9.0180),
            refDistance = 3000.0,
            hitCount = 1000
        )
        val rejected = engine.suggestCluster(
            start = baseStart,
            end = end,
            apex = apex,
            distance = 1900.0,
            candidateSportTypes = setOf(BSportType.BIKE),
            cachedClusters = listOf(unrelated),
            scoreThreshold = 1.2
        )
        assertNull("High hitCount must never force spatially unrelated cluster to match", rejected)
    }

    @Test
    fun distanceDriftRobustness_adaptsToRecentDriftAndClampsSingleOutlier_TST_SET_052() {
        val start = LatLng(48.6900, 9.0100)
        val end = LatLng(48.6901, 9.0101)
        val apex = LatLng(48.6960, 9.0180)

        // 1. Small-N exact mean preserved (hitCount = 1: 5000 + 7000 -> 6000)
        assertEquals(6000.0, WorkoutClusterSimilarityMath.computeUpdatedRefDistance(5000.0, 1, 7000.0), 1e-6)

        // 2. Gradual distance drift (Zum Bäcker: 50 historical rides @ 2250 m, then 13 recent rides @ 1900 m)
        var c = cluster(
            id = 40L, name = "Zum Bäcker", start = start, end = end, apex = apex, refDistance = 2250.0, hitCount = 50
        )
        repeat(13) {
            c = c.withAddedWorkout(start, end, apex, distance = 1900.0).copy(hitCount = c.hitCount + 1)
        }
        assertTrue(
            "Recency EWMA must adapt refDistance below 2000m (got ${c.refDistance}), unlike unweighted mean (~2178m)",
            c.refDistance < 2000.0
        )

        // 3. Single extreme outlier (12000 m on 1900 m, 20-hit cluster) is clamped to +35% (<= 3.5% move)
        val established = cluster(
            id = 41L, name = "Steady", start = start, end = end, apex = apex, refDistance = 1900.0, hitCount = 20
        )
        val afterOutlier = established.withAddedWorkout(start, end, apex, distance = 12000.0)
        assertTrue(
            "Outlier clamp + EWMA must limit single-spike drift to <= 1967 m (got ${afterOutlier.refDistance})",
            afterOutlier.refDistance <= 1967.0
        )

        // 4. Invalid distances (NaN, <= 0) leave refDistance unchanged
        assertEquals(1900.0, established.withAddedWorkout(start, end, apex, distance = Double.NaN).refDistance, 1e-9)
        assertEquals(1900.0, established.withAddedWorkout(start, end, apex, distance = 0.0).refDistance, 1e-9)
        assertEquals(1900.0, established.withAddedWorkout(start, end, apex, distance = -50.0).refDistance, 1e-9)
    }

    @Test
    fun learnFromWorkout_withFlatReliefAndNoOverride_forwardsAltitudeBoundsToSuggestCluster_TST_SET_052() {
        val mockSportTypesRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportTypesRepo.getBSportType(1L) } returns BSportType.BIKE
        SportTypesRepository.resetForTesting(mockSportTypesRepo)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        val mockLocationsRepo = mockk<KnownLocationsRepository>(relaxed = true)
        KnownLocationsRepository.resetForTesting(mockLocationsRepo)
        try {
            val start = LatLng(48.6900, 9.0100)
            val end = LatLng(48.6901, 9.0101)
            val zumBaeckerApex = LatLng(48.6960, 9.0180)
            val detourApex = LatLng(48.6972, 9.0195)
            val todayMinAlt = LatLng(48.6920, 9.0120)
            val todayMaxAlt = LatLng(48.6940, 9.0150)
            val zumBaecker = cluster(
                id = 10L, name = "Zum Bäcker", start = start, end = end, apex = zumBaeckerApex,
                refDistance = 1950.0, hitCount = 63,
                minAltPos = LatLng(48.6930, 9.0120), maxAltPos = LatLng(48.6950, 9.0150)
            )
            val baeckerUndBank = cluster(
                id = 11L, name = "Bäcker und Bank", start = start, end = end, apex = detourApex,
                refDistance = 1910.0, hitCount = 1,
                minAltPos = todayMinAlt, maxAltPos = todayMaxAlt
            )

            val matchedId = engine.learnFromWorkout(
                start = start, end = end, apex = zumBaeckerApex, distance = 1900.0,
                userSpecifiedName = "Morning Ride", userSportId = 1L, clusterIdOverride = -1L,
                minAltPos = todayMinAlt, maxAltPos = todayMaxAlt,
                cachedClusters = mutableListOf(baeckerUndBank, zumBaecker),
                minAltValue = 435.6, maxAltValue = 445.6
            )

            assertEquals(zumBaecker.id, matchedId)
        } finally {
            KnownLocationsRepository.resetForTesting(null)
            WorkoutClusterRepository.resetForTesting(null)
            SportTypesRepository.resetForTesting(null)
        }
    }

    @Test
    fun learnFromWorkout_withoutOverride_discriminatesMidRouteDetourViaPolyline_TST_SET_097() {
        val mockSportTypesRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportTypesRepo.getBSportType(1L) } returns BSportType.BIKE
        SportTypesRepository.resetForTesting(mockSportTypesRepo)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        val mockLocationsRepo = mockk<KnownLocationsRepository>(relaxed = true)
        KnownLocationsRepository.resetForTesting(mockLocationsRepo)
        try {
            val start = LatLng(48.6900, 9.0100)
            val end = LatLng(48.6901, 9.0101)
            val apex = LatLng(48.6980, 9.0100)
            val directPath = listOf(start, LatLng(48.6925, 9.0100), LatLng(48.6950, 9.0100), apex, end)
            val detourPath = listOf(start, LatLng(48.6925, 9.0125), LatLng(48.6950, 9.0125), apex, end)
            val directCluster = cluster(
                id = 10L, name = "Zum Bäcker", start = start, end = end, apex = apex,
                refDistance = 1900.0, hitCount = 1, minAltPos = null, maxAltPos = null
            ).copy(previewPaths = listOf(PolyUtil.encode(directPath)))
            val detourCluster = directCluster.copy(
                id = 11L, name = "Bäcker und Bank", previewPaths = listOf(PolyUtil.encode(detourPath))
            )

            val learnedId = engine.learnFromWorkout(
                start = start, end = end, apex = apex, distance = 1900.0,
                userSpecifiedName = "Morning Ride", userSportId = 1L, clusterIdOverride = -1L,
                cachedClusters = mutableListOf(detourCluster, directCluster),
                workoutPolyline = directPath
            )
            assertEquals(directCluster.id, learnedId)
        } finally {
            KnownLocationsRepository.resetForTesting(null)
            WorkoutClusterRepository.resetForTesting(null)
            SportTypesRepository.resetForTesting(null)
        }
    }

    @Test
    fun migrateHistory_forwardsDecodedWorkoutPolylineToSuggestCluster_TST_SET_097() {
        val mockSportTypesRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportTypesRepo.getBSportType(1L) } returns BSportType.BIKE
        SportTypesRepository.resetForTesting(mockSportTypesRepo)
        val mockRoutesRepo = mockk<RoutesRepository>(relaxed = true)
        every { mockRoutesRepo.getAllRoutesFromDb() } returns emptyList()
        every { mockRoutesRepo.runInTransaction(any<() -> Unit>()) } answers { firstArg<() -> Unit>().invoke() }
        RoutesRepository.resetForTesting(mockRoutesRepo)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        every { mockClusterRepo.runInTransaction(any<() -> Unit>()) } answers { firstArg<() -> Unit>().invoke() }
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        val mockLocationsRepo = mockk<KnownLocationsRepository>(relaxed = true)
        KnownLocationsRepository.resetForTesting(mockLocationsRepo)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(mockk(relaxed = true))
        val mockPort = mockk<ClusterWorkoutDataPort>(relaxed = true)
        every { mockPort.runInTransaction(any<() -> Any?>()) } answers { firstArg<() -> Any?>().invoke() }
        ClusterWorkoutDataPortRegistry.setTestOverride(mockPort)
        io.mockk.mockkConstructor(android.content.ContentValues::class)
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<Long>()) } returns Unit
        every { anyConstructed<android.content.ContentValues>().put(any<String>(), any<String>()) } returns Unit
        try {
            val start = LatLng(48.6900, 9.0100)
            val end = LatLng(48.6901, 9.0101)
            val apex = LatLng(48.6980, 9.0100)
            val directPath = listOf(start, LatLng(48.6925, 9.0100), LatLng(48.6950, 9.0100), apex, end)
            val detourPath = listOf(start, LatLng(48.6925, 9.0125), LatLng(48.6950, 9.0125), apex, end)
            val directCluster = cluster(
                id = 10L, name = "Zum Bäcker", start = start, end = end, apex = apex,
                refDistance = 1900.0, hitCount = 1, minAltPos = null, maxAltPos = null
            ).copy(previewPaths = listOf(PolyUtil.encode(directPath)))
            val detourCluster = directCluster.copy(
                id = 11L, name = "Bäcker und Bank", previewPaths = listOf(PolyUtil.encode(detourPath))
            )
            every { mockClusterRepo.getAllClustersSync() } returns listOf(detourCluster, directCluster)
            every { mockClusterRepo.getClusterByIdSync(directCluster.id) } returns directCluster
            every { mockPort.forEachWorkoutAscWithProgress(any()) } answers {
                firstArg<(ClusterWorkoutCandidateDto, Int, Int) -> Unit>()
                    .invoke(ClusterWorkoutCandidateDto(77L, null, "file_77", 1L, 1900.0), 1, 1)
            }
            every { mockPort.getWorkoutClusterId(77L) } returns -1L
            every { mockPort.getExtremaPosition(77L, SensorType.LATITUDE, ExtremaType.START) } returns start
            every { mockPort.getExtremaPosition(77L, SensorType.LATITUDE, ExtremaType.END) } returns end
            every { mockPort.getExtremaPosition(77L, SensorType.LINE_DISTANCE_m, ExtremaType.MAX) } returns apex
            every { mockPort.getWorkoutPolyline(77L) } returns PolyUtil.encode(directPath)
            every { mockPort.getWorkoutRouteBounds(77L) } returns WorkoutBoundsDto(null, null, null, null)

            val expectedId = directCluster.id
            engine.migrateHistory(mockContext)
            io.mockk.verify { mockPort.getWorkoutPolyline(77L) }
            io.mockk.verify { mockClusterRepo.updateClusterSync(match { it.id == expectedId }) }
        } finally {
            EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
            ClusterWorkoutDataPortRegistry.resetForTesting()
            KnownLocationsRepository.resetForTesting(null)
            WorkoutClusterRepository.resetForTesting(null)
            RoutesRepository.resetForTesting(null)
            SportTypesRepository.resetForTesting(null)
        }
    }
}
