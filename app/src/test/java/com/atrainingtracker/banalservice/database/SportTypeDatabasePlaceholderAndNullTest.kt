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

package com.atrainingtracker.banalservice.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies `SportTypeDatabaseManager.getSportTypes()` excludes `IS_PLACEHOLDER = 1` while keeping
 * `0` and `NULL`, and `TTSportType.toString()` returns non-null fallbacks during `onCreate` when
 * `TrainingApplication.getAppContext()` is null (`REQ-SET-147.4`, `TST-SET-147.4`, `ATT-10115`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SportTypeDatabasePlaceholderAndNullTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SportTypeDatabaseManager.resetForTesting(null)
    }

    @After
    fun tearDown() {
        unmockkAll()
        SportTypeDatabaseManager.resetForTesting(null)
    }

    @Test
    @Tst("TST-SET-147.4")
    fun testGetSportTypes_excludesPlaceholdersWhileKeepingZeroAndNull() {
        val db = SQLiteDatabase.create(null)
        val helper = SportTypeDatabaseManager.SportTypeDbHelper(context)
        helper.onCreate(db)

        // Insert one explicit IS_PLACEHOLDER = 1 row and one IS_PLACEHOLDER = NULL row
        db.insert(SportTypeDatabaseManager.SportType.TABLE, null, ContentValues().apply {
            put(SportTypeDatabaseManager.SportType.UI_NAME, "PlaceholderHiddenSport")
            put(SportTypeDatabaseManager.SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportTypeDatabaseManager.SportType.IS_PLACEHOLDER, 1)
        })
        db.insert(SportTypeDatabaseManager.SportType.TABLE, null, ContentValues().apply {
            put(SportTypeDatabaseManager.SportType.UI_NAME, "LegacyNullPlaceholderSport")
            put(SportTypeDatabaseManager.SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            putNull(SportTypeDatabaseManager.SportType.IS_PLACEHOLDER)
        })

        val mgr = SportTypeDatabaseManager.getInstance(context)
        mgr.setDatabaseForTesting(db)

        val names = mgr.getSportTypes(BSportType.BIKE).map { it.name }
        assertFalse("IS_PLACEHOLDER = 1 must be excluded", names.contains("PlaceholderHiddenSport"))
        assertTrue("IS_PLACEHOLDER IS NULL must be retained", names.contains("LegacyNullPlaceholderSport"))
        assertTrue("Standard IS_PLACEHOLDER = 0 rows must be retained", names.size >= 2)

        db.close()
    }

    @Test
    @Tst("TST-SET-147.4")
    fun testTtSportTypeToString_onCreateSucceedsWithNonNullNamesWhenAppContextIsNull() {
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getAppContext() } returns null

        val db = SQLiteDatabase.create(null)
        val helper = SportTypeDatabaseManager.SportTypeDbHelper(context)
        helper.onCreate(db)

        val mgr = SportTypeDatabaseManager.getInstance(context)
        mgr.setDatabaseForTesting(db)
        val rows = mgr.allSportTypeRecords
        assertTrue("onCreate must seed default sport types even with null appContext", rows.isNotEmpty())
        assertTrue("Every seeded sport type UI_NAME must be non-blank", rows.all { it.uiName.isNotBlank() })

        db.close()
    }

    @Test
    @Tst("TST-TRK-104.1")
    fun testGetSportTypesForBaseSport_filtersUnknownStrictlyAndExcludesPlaceholders_tstTrk104_1() {
        val db = SQLiteDatabase.create(null)
        val helper = SportTypeDatabaseManager.SportTypeDbHelper(context)
        helper.onCreate(db)
        db.insert(SportTypeDatabaseManager.SportType.TABLE, null, ContentValues().apply {
            put(SportTypeDatabaseManager.SportType.UI_NAME, "PlaceholderBike")
            put(SportTypeDatabaseManager.SportType.BASE_SPORT_TYPE, BSportType.BIKE.name)
            put(SportTypeDatabaseManager.SportType.IS_PLACEHOLDER, 1)
        })
        val mgr = SportTypeDatabaseManager.getInstance(context)
        mgr.setDatabaseForTesting(db)
        com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
        val repo = com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.getInstance(context)
        try {
            val bikeSports = repo.getSportTypesForBaseSport(BSportType.BIKE)
            assertTrue("BIKE must have >= 3 seeded non-placeholder sports", bikeSports.size >= 3)
            assertTrue("All BIKE sub-sports must belong to BIKE", bikeSports.all { it.bSportType == BSportType.BIKE })
            assertFalse("Placeholder row must be excluded", bikeSports.any { it.name == "PlaceholderBike" })

            val runSports = repo.getSportTypesForBaseSport(BSportType.RUN)
            assertTrue("RUN must have >= 3 seeded non-placeholder sports", runSports.size >= 3)
            assertTrue("All RUN sub-sports must belong to RUN", runSports.all { it.bSportType == BSportType.RUN })

            val otherSports = repo.getSportTypesForBaseSport(BSportType.UNKNOWN)
            assertTrue("UNKNOWN must return strictly UNKNOWN sports (never BIKE/RUN)", otherSports.size == 1)
            assertTrue(otherSports.all { it.bSportType == BSportType.UNKNOWN })

            assertTrue("CONFLICT must return empty list", repo.getSportTypesForBaseSport(BSportType.CONFLICT).isEmpty())
        } finally {
            com.atrainingtracker.trainingtracker.repositories.SportTypesRepository.resetForTesting(null)
            db.close()
        }
    }
}
