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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests verifying explicit detailed `SportType` precedence vs. base-only `BSportType`
 * sensor refinement and cross-sport sensor rejection (`REQ-TRK-104.3`, `REQ-TRK-104.4`, `ATT-10490`).
 */
class EquipmentSportTypePrecedenceTest {

    @After
    fun tearDown() {
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-TRK-104.4")
    fun resolveSnapshotAndLiveLinkedSportType_explicitVsBaseOnly_tstTrk104_4() {
        val ctx = mockk<Context>(relaxed = true)
        val sportDb = mockk<SportTypeDatabaseManager>(relaxed = true)
        val activeDevices = mockk<ActiveDevicesDbHelper>(relaxed = true)
        val equipDb = mockk<EquipmentDbHelper>(relaxed = true)
        val linkMgr = mockk<SportTypeEquipmentLinkManager>(relaxed = true)
        val summaries = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)

        val mtbSensorId = 10L
        val runSensorId = 11L
        val sharedHrmId = 12L
        val mtbBikeId = 100L
        val runShoeId = 101L
        val mtbSportId = 5L
        val gravelSportId = 6L
        val runSportId = 2L

        every { equipDb.getLinkedEquipmentIdsFromDeviceId(mtbSensorId) } returns listOf(mtbBikeId)
        every { equipDb.getLinkedEquipmentIdsFromDeviceId(runSensorId) } returns listOf(runShoeId)
        every { equipDb.getLinkedEquipmentIdsFromDeviceId(sharedHrmId) } returns listOf(mtbBikeId, runShoeId)
        every { equipDb.isEquipmentRetired(any()) } returns false
        every { linkMgr.getSportTypeIdsForEquipment(mtbBikeId) } returns listOf(mtbSportId)
        every { linkMgr.getSportTypeIdsForEquipment(runShoeId) } returns listOf(runSportId)
        every { sportDb.getBSportType(mtbSportId) } returns BSportType.BIKE
        every { sportDb.getBSportType(gravelSportId) } returns BSportType.BIKE
        every { sportDb.getBSportType(runSportId) } returns BSportType.RUN

        val manager = EquipmentAndSportTypeDiscoveryManager(ctx, sportDb, activeDevices, equipDb, linkMgr, summaries)
        EquipmentAndSportTypeDiscoveryManager.resetForTesting(manager)

        // 1. Live linked refinement with base-lock consistency:
        assertEquals(mtbSportId, manager.resolveLiveLinkedSportTypeId(setOf(mtbSensorId), BSportType.BIKE, true))
        assertEquals(mtbSportId, manager.resolveLiveLinkedSportTypeId(setOf(sharedHrmId), BSportType.BIKE, true))
        assertNull(
            "Cross-sport RUN sensor must NOT leak into base-locked BIKE",
            manager.resolveLiveLinkedSportTypeId(setOf(runSensorId), BSportType.BIKE, true)
        )
        assertNull(
            "BIKE sensor must NOT leak into base-locked OTHER (UNKNOWN)",
            manager.resolveLiveLinkedSportTypeId(setOf(mtbSensorId), BSportType.UNKNOWN, true)
        )

        // 2. Finalization snapshot: explicit detailed Gravel (6L) overrides connected MTB sensor
        val explicitGravelBanal = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { explicitGravelBanal.explicitUserSelectedSportTypeId } returns gravelSportId
        every { explicitGravelBanal.sportTypeId } returns gravelSportId
        assertEquals(
            gravelSportId,
            EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                ctx, explicitGravelBanal, setOf(mtbSensorId), BSportType.BIKE, BSportType.BIKE, 6.0, true, null
            )
        )

        // 3. Finalization snapshot: base-only BIKE (explicit == -1L) lets connected MTB sensor refine to MTB (5L)
        val baseBikeBanal = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { baseBikeBanal.explicitUserSelectedSportTypeId } returns -1L
        every { baseBikeBanal.sportTypeId } returns 3L
        assertEquals(
            mtbSportId,
            EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                ctx, baseBikeBanal, setOf(mtbSensorId), BSportType.BIKE, BSportType.BIKE, 6.0, true, null
            )
        )

        // 4. Cross-sport sensor rejection under base-only RUN / BIKE / OTHER locks (Bounce 1/5 Finding 2)
        val bikeDefaultId = 3L
        val otherSportId = 1L
        every { sportDb.getBSportType(bikeDefaultId) } returns BSportType.BIKE
        every { sportDb.getBSportType(otherSportId) } returns BSportType.UNKNOWN
        every { sportDb.getSportTypesIdList(BSportType.RUN, any()) } returns listOf(runSportId)
        every { sportDb.getSportTypesIdList(BSportType.RUN) } returns listOf(runSportId)
        every { sportDb.getSportTypesIdList(BSportType.BIKE, any()) } returns listOf(bikeDefaultId)
        every { sportDb.getSportTypesIdList(BSportType.BIKE) } returns listOf(bikeDefaultId)
        every { sportDb.getSportTypesIdList(BSportType.UNKNOWN, any()) } returns listOf(bikeDefaultId, runSportId)
        every { sportDb.getSportTypesIdList(BSportType.UNKNOWN) } returns listOf(otherSportId)

        // Base-only RUN + MTB (BIKE) sensor -> must reject MTB sensor and resolve Run (2L)
        val baseRunBanal = mockk<BANALService.BANALServiceComm>(relaxed = true)
        every { baseRunBanal.explicitUserSelectedSportTypeId } returns -1L
        every { baseRunBanal.sportTypeId } returns runSportId
        assertEquals(
            runSportId,
            EquipmentAndSportTypeDiscoveryManager.resolveSnapshotSportTypeId(
                ctx, baseRunBanal, setOf(mtbSensorId), BSportType.RUN, BSportType.RUN, 3.0, true, null
            )
        )
        val runIdentity = manager.resolveIdentityForLockedBaseSport(
            setOf(mtbSensorId), BSportType.RUN, 3.0
        )
        assertEquals(runSportId, runIdentity.sportId)
        assertEquals(BSportType.RUN, runIdentity.bSportType)
        assertEquals(-1L, runIdentity.equipmentId)

        // Base-only BIKE + Footpod (RUN) sensor -> must reject Run sensor and resolve Bike (3L)
        val bikeIdentity = manager.resolveIdentityForLockedBaseSport(
            setOf(runSensorId), BSportType.BIKE, 7.0
        )
        assertEquals(bikeDefaultId, bikeIdentity.sportId)
        assertEquals(BSportType.BIKE, bikeIdentity.bSportType)
        assertEquals(-1L, bikeIdentity.equipmentId)

        // Base-only OTHER (UNKNOWN) + MTB (BIKE) sensor at 8 m/s -> rejects MTB sensor AND Bike/Run speeds
        val otherIdentity = manager.resolveIdentityForLockedBaseSport(
            setOf(mtbSensorId), BSportType.UNKNOWN, 8.0
        )
        assertEquals(otherSportId, otherIdentity.sportId)
        assertEquals(BSportType.UNKNOWN, otherIdentity.bSportType)
    }
}
