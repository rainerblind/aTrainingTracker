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

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Direct unit tests for [canRefineWithCluster] and [refineIdentityWithCluster] in
 * `EquipmentClusterIdentityRefiner.kt` covering confidence gating, single-sport locks,
 * explicit user overrides, disjoint clusters, UNKNOWN sport preservation, and Strava flag mapping
 * (`REQ-SET-030.2`, `REQ-SET-030.4`, `REQ-TRK-104.3`).
 */
class EquipmentClusterIdentityRefinerTest {

    private lateinit var mockSportDb: SportTypeDatabaseManager
    private lateinit var manager: EquipmentAndSportTypeDiscoveryManager

    @Before
    fun setUp() {
        mockSportDb = mockk(relaxed = true)
        manager = EquipmentAndSportTypeDiscoveryManager(
            context = mockk<Context>(relaxed = true),
            sportTypeManager = mockSportDb,
            activeDevicesHelper = mockk(relaxed = true),
            equipmentDbHelper = mockk(relaxed = true),
            sportTypeEquipmentLinkHelper = mockk(relaxed = true),
            workoutSummariesManager = mockk(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        unmockkAll()
    }

    private fun baseIdentity(
        sportId: Long = 101L,
        bSportType: BSportType = BSportType.BIKE,
        isHighConfidence: Boolean = true,
        linkedSportIds: Set<Long> = setOf(101L, 102L)
    ) = EquipmentAndSportTypeDiscoveryManager.InferredIdentity(
        sportId = sportId,
        bSportType = bSportType,
        equipmentId = 77L,
        stravaSportName = "Ride",
        uploadToStrava = 1,
        isHighConfidence = isHighConfidence,
        linkedSportIds = linkedSportIds
    )

    private fun clusterWithSport(sportId: Long) = WorkoutCluster(
        id = 10L,
        name = "Commute",
        probableSportId = sportId,
        startLat = 48.0,
        startLng = 11.0,
        endLat = 48.1,
        endLng = 11.1,
        maxDispLat = 48.05,
        maxDispLng = 11.05,
        refDistance = 5000.0,
        hitCount = 5,
        bSportType = BSportType.BIKE
    )

    @Test
    @Tst("TST-STB-047")
    fun canRefineWithCluster_enforcesAllPreconditions() {
        val identity = baseIdentity()
        val matching = clusterWithSport(102L)

        assertTrue(identity.canRefineWithCluster(matching))
        assertFalse(identity.canRefineWithCluster(matching, explicitUserSportId = 101L))
        assertFalse(identity.copy(isHighConfidence = false).canRefineWithCluster(matching))
        assertFalse(identity.copy(linkedSportIds = setOf(101L)).canRefineWithCluster(matching))
        assertFalse(identity.canRefineWithCluster(clusterWithSport(0L)))
        assertFalse(identity.canRefineWithCluster(clusterWithSport(-1L)))
        assertFalse(identity.canRefineWithCluster(clusterWithSport(999L)))
    }

    @Test
    @Tst("TST-STB-047")
    fun refineIdentityWithCluster_handlesUnknownBSportFallbackAndNullStravaSport() {
        val identity = baseIdentity(bSportType = BSportType.BIKE)
        val cluster = clusterWithSport(102L)

        every { mockSportDb.getBSportType(102L) } returns BSportType.UNKNOWN
        every { mockSportDb.getStravaName(102L) } returns null

        val refined = manager.refineIdentityWithCluster(identity, cluster)

        assertEquals(102L, refined.sportId)
        assertEquals(BSportType.BIKE, refined.bSportType) // UNKNOWN preserves original bSportType
        assertNull(refined.stravaSportName)
        assertEquals(0, refined.uploadToStrava)
    }

    @Test
    @Tst("TST-STB-047")
    fun refineIdentityWithCluster_updatesBSportAndEnablesStravaWhenPresent() {
        val identity = baseIdentity(bSportType = BSportType.BIKE)
        val cluster = clusterWithSport(102L)

        every { mockSportDb.getBSportType(102L) } returns BSportType.RUN
        every { mockSportDb.getStravaName(102L) } returns "TrailRun"

        val refined = manager.refineIdentityWithCluster(identity, cluster)

        assertEquals(102L, refined.sportId)
        assertEquals(BSportType.RUN, refined.bSportType)
        assertEquals("TrailRun", refined.stravaSportName)
        assertEquals(1, refined.uploadToStrava)
    }

    @Test
    @Tst("TST-STB-047")
    fun refineIdentityWithCluster_returnsOriginalIdentityOnVetoes() {
        val identity = baseIdentity()
        val matching = clusterWithSport(102L)

        assertEquals(identity, manager.refineIdentityWithCluster(identity, matching, explicitUserSportId = 101L))
        assertEquals(identity, manager.refineIdentityWithCluster(identity, clusterWithSport(999L)))
        val lowConf = identity.copy(isHighConfidence = false)
        assertEquals(lowConf, manager.refineIdentityWithCluster(lowConf, matching))
        val singleSport = identity.copy(linkedSportIds = setOf(101L))
        assertEquals(singleSport, manager.refineIdentityWithCluster(singleSport, matching))
    }
}
