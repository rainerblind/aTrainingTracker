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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.database.SportTypeRow
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM behavioral tests for [SportTypesRepository] covering sport-type queries,
 * base-sport filtering, indoor detection, equipment links, save/delete gating, and event streams
 * (`REQ-ARC-014.2`, `TST-ARC-014.2`).
 */
class SportTypesRepositoryTest {

    private lateinit var mockContext: Context
    private lateinit var mockSportDb: SportTypeDatabaseManager
    private lateinit var mockLinkMgr: SportTypeEquipmentLinkManager
    private lateinit var mockEquipDb: EquipmentDbHelper
    private lateinit var repo: SportTypesRepository

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockSportDb = mockk(relaxed = true)
        mockLinkMgr = mockk(relaxed = true)
        mockEquipDb = mockk(relaxed = true)

        mockkStatic(SportTypeDatabaseManager::class)
        mockkObject(SportTypeEquipmentLinkManager.Companion)
        mockkStatic(EquipmentDbHelper::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportDb
        every { SportTypeEquipmentLinkManager.getInstance(any()) } returns mockLinkMgr
        every { EquipmentDbHelper.getInstance(any()) } returns mockEquipDb

        SportTypesRepository.resetForTesting(null)
        repo = SportTypesRepository.getInstance(mockContext)
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun row(id: Long, name: String, bSport: BSportType): SportTypeRow = SportTypeRow(
        id = id,
        uiName = name,
        bSportType = bSport,
        minAvgSpeed = 0.0,
        maxAvgSpeed = 10.0,
        stravaName = name,
        tcxName = name,
        gcName = name,
        gcSubSport = "",
        isPlaceholder = false
    )

    private fun simple(id: Long, name: String, bSport: BSportType) =
        SportTypeDatabaseManager.SimpleSportTypeInfo(id, name, bSport)

    @Test
    @Tst("TST-ARC-014.2")
    fun getSportTypesForBaseSport_enforcesConflictEmptyAndStrictUnknownFiltering() {
        val mixedRows = listOf(
            simple(1L, "Other", BSportType.UNKNOWN),
            simple(2L, "Run", BSportType.RUN),
            simple(3L, "Road Bike", BSportType.BIKE)
        )
        every { mockSportDb.getSportTypes(BSportType.UNKNOWN) } returns mixedRows
        every { mockSportDb.getSportTypes(BSportType.BIKE) } returns listOf(simple(3L, "Road Bike", BSportType.BIKE))

        assertTrue(
            "BSportType.CONFLICT must return empty without querying DB",
            repo.getSportTypesForBaseSport(BSportType.CONFLICT).isEmpty()
        )
        verify(exactly = 0) { mockSportDb.getSportTypes(BSportType.CONFLICT) }

        val unknownOnly = repo.getSportTypesForBaseSport(BSportType.UNKNOWN)
        assertEquals(listOf(SimpleSportTypeInfo(1L, "Other", BSportType.UNKNOWN)), unknownOnly)

        val bikeOnly = repo.getSportTypesForBaseSport(BSportType.BIKE)
        assertEquals(listOf(SimpleSportTypeInfo(3L, "Road Bike", BSportType.BIKE)), bikeOnly)
        assertEquals(3, repo.sportTypesList.size)
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun isIndoorSportType_andIsIndoorName_matchLocalizedKeywordsAndRejectBlank() {
        assertFalse(SportTypesRepository.isIndoorName(null))
        assertFalse(SportTypesRepository.isIndoorName("   "))
        assertFalse(SportTypesRepository.isIndoorName("Road Cycling"))
        assertTrue(SportTypesRepository.isIndoorName("Indoor Cycling"))
        assertTrue(SportTypesRepository.isIndoorName("Laufband"))
        assertTrue(SportTypesRepository.isIndoorName("Rollentrainer"))
        assertTrue(SportTypesRepository.isIndoorName("Ergometer"))

        every { mockSportDb.getSportTypeIndoorNames(10L) } returns arrayOf("Outdoor Bike", "Smart Trainer")
        every { mockSportDb.getSportTypeIndoorNames(11L) } returns arrayOf("Gravel")

        assertTrue(repo.isIndoorSportType(10L))
        assertFalse(repo.isIndoorSportType(11L))
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun saveSportType_routesThemeFlagAndSkipsEquipmentLinksOnInsertFailure() {
        val reqNoTheme = SportTypeSaveRequest(
            id = 5L,
            name = "Gravel",
            bSportType = BSportType.BIKE,
            minSpeed = 3.0,
            maxSpeed = 9.0,
            stravaName = "GravelRide",
            tcxName = "Biking",
            gcName = "Bike",
            gcSubSport = "gravel_cycling",
            linkedEquipmentIds = listOf(100L, 101L),
            osmRenderTheme = "OUTDOOR",
            updateOsmRenderTheme = false
        )
        every {
            mockSportDb.updateSportTypeWithGcSubSport(
                5L, "Gravel", BSportType.BIKE, 3.0, 9.0, "GravelRide", "Biking", "Bike", "gravel_cycling"
            )
        } returns 5L
        every { mockLinkMgr.updateLinksForSportType(any(), any()) } just Runs

        assertEquals(5L, repo.saveSportType(reqNoTheme))
        verify(exactly = 1) { mockLinkMgr.updateLinksForSportType(5L, listOf(100L, 101L)) }
        verify(exactly = 0) {
            mockSportDb.updateSportTypeFull(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }

        // updateOsmRenderTheme = true returning -1L must NOT update equipment links
        val reqWithThemeFail = reqNoTheme.copy(id = -1L, updateOsmRenderTheme = true)
        every {
            mockSportDb.updateSportTypeFull(
                -1L, "Gravel", BSportType.BIKE, 3.0, 9.0, "GravelRide", "Biking", "Bike", "gravel_cycling",
                true, "OUTDOOR"
            )
        } returns -1L

        assertEquals(-1L, repo.saveSportType(reqWithThemeFail))
        verify(exactly = 1) { mockLinkMgr.updateLinksForSportType(any(), any()) }
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun deleteSportTypeIfAllowed_guardsSystemIdsAndClearsCustomLinks() {
        every { SportTypeDatabaseManager.canDelete(2L) } returns false
        every { SportTypeDatabaseManager.canDelete(12L) } returns true

        assertFalse(repo.deleteSportTypeIfAllowed(2L))
        verify(exactly = 0) { mockSportDb.delete(2L) }
        verify(exactly = 0) { mockLinkMgr.updateLinksForSportType(2L, any()) }

        assertTrue(repo.deleteSportTypeIfAllowed(12L))
        verify(exactly = 1) { mockSportDb.delete(12L) }
        verify(exactly = 1) { mockLinkMgr.updateLinksForSportType(12L, emptyList()) }
    }

    @Test
    @Tst("TST-ARC-014.2")
    fun equipmentAndDelegationGetters_normalizeNullsAndFilterPositiveEquipmentIds() {
        every { mockSportDb.getUIName(1L) } returns null
        every { mockSportDb.getBSportType(1L) } returns BSportType.RUN
        every { mockSportDb.getTcxName(1L) } returns "Running"
        every { mockSportDb.getStravaName(1L) } returns "Run"
        every { mockSportDb.getSportTypeIdFromStravaName("Run") } returns 1L
        every { mockSportDb.getSportTypesIdList(BSportType.RUN, 3.5) } returns listOf(1L)
        every { mockSportDb.getGcName(1L) } returns "Run"
        every { mockSportDb.getGcSubSport(1L) } returns ""
        every { mockSportDb.updateGcSubSport(1L, "trail") } returns true
        every { mockSportDb.getOsmRenderTheme(1L) } returns "TRAIL"
        every { mockSportDb.getOsmRenderTheme(999L) } returns null
        every { mockSportDb.updateOsmRenderTheme(1L, null) } returns true
        every { mockSportDb.isSwimSportTypeActivated() } returns true
        every { mockSportDb.ensureSwimSportTypeExists() } returns 9L
        every { mockSportDb.allSportTypeRecords } returns listOf(row(1L, "Run", BSportType.RUN))

        every { mockEquipDb.getEquipmentItems(BSportType.RUN, true) } returns listOf(
            EquipmentDbHelper.EquipmentData(7L, "AlphaFly", BSportType.RUN, 0, null, null)
        )
        every { mockLinkMgr.getEquipmentIdsForSport(1L) } returns listOf(7L)
        every { mockEquipDb.getEquipmentNameFromId(7L) } returns "AlphaFly"
        every { mockEquipDb.getEquipmentNameFromId(8L) } returns null

        assertEquals("", repo.getUIName(1L))
        assertEquals(BSportType.RUN, repo.getBSportType(1L))
        assertEquals("Running", repo.getTcxName(1L))
        assertEquals("Run", repo.getStravaName(1L))
        assertEquals(1L, repo.getSportTypeIdFromStravaName("Run"))
        assertEquals(listOf(1L), repo.getSportTypesIdList(BSportType.RUN, 3.5))
        assertEquals("Run", repo.getGcName(1L))
        assertEquals("", repo.getGcSubSport(1L))
        assertTrue(repo.updateGcSubSport(1L, "trail"))
        assertEquals("TRAIL", repo.getOsmRenderTheme(1L))
        assertTrue(repo.updateOsmRenderTheme(1L, null))
        assertTrue(repo.isSwimSportTypeActivated())
        assertEquals(9L, repo.ensureSwimSportTypeExists())
        assertEquals(1, repo.getAllSportTypeRows().size)
        assertEquals(listOf(SportTypeEquipmentOption(7L, "AlphaFly")), repo.getAvailableEquipment(BSportType.RUN))
        assertEquals(listOf(7L), repo.getLinkedEquipmentIds(1L))
        assertEquals(listOf("AlphaFly"), repo.getEquipmentNamesByIds(listOf(-1L, 0L, 7L, 8L)))
        assertNull(repo.getOsmRenderTheme(999L))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    @Tst("TST-ARC-014.2")
    fun notifySportTypesChanged_andResetForTesting_emitAndWireClusterPort() = runTest {
        var emitted = false
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            SportTypesRepository.sportTypesChanged.first()
            emitted = true
        }
        SportTypesRepository.notifySportTypesChanged()
        assertTrue("notifySportTypesChanged must emit to collectors", emitted)
        job.cancel()

        val customRepo = mockk<SportTypesRepository>()
        every { customRepo.getBSportType(42L) } returns BSportType.BIKE
        SportTypesRepository.resetForTesting(customRepo)
        assertEquals(
            BSportType.BIKE,
            ClusterPersistencePorts.resolveSportTypePort(mockContext).getBSportType(42L)
        )

        SportTypesRepository.resetForTesting(null)
        val fallbackPort = ClusterPersistencePorts.resolveSportTypePort(mockContext)
        assertFalse(fallbackPort.javaClass.name.contains("SportTypesRepository"))
    }
}
