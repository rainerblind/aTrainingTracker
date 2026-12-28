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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.app.Application
import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputer
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit & SQLite integration tests for coasting-guarded `PEDAL_POWER_BALANCE` extrema persistence,
 * crop recomputation, `PedalPowerBalanceSummary`, and compact Extrema table formatting
 * (`REQ-REV-030.1`, `REQ-REV-030.2`, `TST-REV-030.1`, `ATT-10993`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PedalPowerBalanceExtremaAndSummaryTest {

    private lateinit var app: Application
    private lateinit var samplesDb: WorkoutSamplesDatabaseManager
    private lateinit var summariesDb: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        samplesDb = WorkoutSamplesDatabaseManager.getInstance(app)
        summariesDb = WorkoutSummariesDatabaseManager.getInstance(app)
    }

    @After
    fun tearDown() {
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
    }

    @Test
    @Tst("TST-REV-030.1")
    fun coastingGuardAndFormatting_excludeZeroAndNullPowerAndFormatLeftRightPair() {
        // Active pedaling sample (52% right => 48% L / 52% R)
        assertTrue(PedalPowerBalanceMath.isValidActiveBalanceSample(52.0, 220.0, hasPowerChannel = true))
        assertEquals("48% L / 52% R", PedalPowerBalanceMath.formatLeftRightPair(52.0))
        assertEquals("48/52", PedalPowerBalanceMath.formatCompactSplit(52.0))
        assertEquals("% L/R", PedalPowerBalanceMath.formatCompactUnit("L", "R"))
        assertEquals("48% G / 52% D", PedalPowerBalanceMath.formatLeftRightPair(52.0, "G", "D"))

        // Coasting samples (POWER == 0 or null) must be excluded when power channel exists
        assertFalse(PedalPowerBalanceMath.isValidActiveBalanceSample(50.0, 0.0, hasPowerChannel = true))
        assertFalse(PedalPowerBalanceMath.isValidActiveBalanceSample(50.0, null, hasPowerChannel = true))
        assertFalse(PedalPowerBalanceMath.isValidActiveBalanceSample(-1.0, 200.0, hasPowerChannel = true))
        assertFalse(PedalPowerBalanceMath.isValidActiveBalanceSample(101.0, 200.0, hasPowerChannel = true))
        assertFalse(PedalPowerBalanceMath.isValidActiveBalanceSample(Double.NaN, 200.0, hasPowerChannel = true))

        // Invalid values format to placeholder
        assertEquals("--", PedalPowerBalanceMath.formatLeftRightPair(null))
        assertEquals("--", PedalPowerBalanceMath.formatCompactSplit(Double.NaN))
    }

    @Test
    @Tst("TST-REV-030.1")
    fun calcExtremaValue_andCropRecomputer_excludeCoastingZeroAndNullPowerSamples() {
        val baseName = "2026_12_27_200621_pedal_bal"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val db = samplesDb.database
        db.execSQL(
            """
            CREATE TABLE $table (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                ${WorkoutSamplesDbHelper.TIME} TEXT,
                ${SensorType.POWER.name} REAL,
                ${SensorType.PEDAL_POWER_BALANCE.name} REAL
            )
            """.trimIndent()
        )
        // 3 active pedaling samples: Right = 52, 54, 56 (Avg = 54.0, Min = 52.0, Max = 56.0)
        // Plus 4 coasting samples (POWER = 0 or NULL) emitting default 50.0 that MUST NOT skew extrema!
        val rows = listOf(
            Triple("2026-12-27 20:06:21", 210.0, 52.0),
            Triple("2026-12-27 20:06:22", 0.0, 50.0),
            Triple("2026-12-27 20:06:23", null, 50.0),
            Triple("2026-12-27 20:06:24", 240.0, 54.0),
            Triple("2026-12-27 20:06:25", 0.0, 50.0),
            Triple("2026-12-27 20:06:26", 260.0, 56.0),
            Triple("2026-12-27 20:06:27", 0.0, 50.0)
        )
        for ((ts, pwr, bal) in rows) {
            val cv = ContentValues().apply {
                put(WorkoutSamplesDbHelper.TIME, ts)
                if (pwr != null) put(SensorType.POWER.name, pwr) else putNull(SensorType.POWER.name)
                put(SensorType.PEDAL_POWER_BALANCE.name, bal)
            }
            db.insert(table, null, cv)
        }

        // 1. WorkoutSamplesDatabaseManager.calcExtremaValue
        assertEquals(
            52.0,
            samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.MIN, SensorType.PEDAL_POWER_BALANCE)!!,
            1e-6
        )
        assertEquals(
            54.0,
            samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.AVG, SensorType.PEDAL_POWER_BALANCE)!!,
            1e-6
        )
        assertEquals(
            56.0,
            samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.MAX, SensorType.PEDAL_POWER_BALANCE)!!,
            1e-6
        )

        // 2. WorkoutCropExtremaRecomputer.computeRetainedStats
        val cropStats = WorkoutCropExtremaRecomputer.computeRetainedStats(
            context = app,
            samplesDb = db,
            request = WorkoutCropExtremaRecomputer.RetainedCropRequest(
                tableName = table,
                workoutId = 42L,
                startRowId = 1L,
                endRowId = 7L,
                retainedActiveTimeS = 7,
                bSportType = BSportType.BIKE
            )
        )
        val balRecords = cropStats.extremaRecords.filter { it.sensorType == SensorType.PEDAL_POWER_BALANCE }
        assertEquals(52.0, balRecords.first { it.extremaType == ExtremaType.MIN }.value, 1e-6)
        assertEquals(54.0, balRecords.first { it.extremaType == ExtremaType.AVG }.value, 1e-6)
        assertEquals(56.0, balRecords.first { it.extremaType == ExtremaType.MAX }.value, 1e-6)
        assertEquals(3, balRecords.first { it.extremaType == ExtremaType.AVG }.count)
    }

    @Test
    @Tst("TST-REV-030.1")
    fun calcExtremaValue_andSummary_omitBalanceWhenAbsentOrAllCoasting() {
        val baseName = "2026_12_27_201000_coasting_only"
        val table = WorkoutSamplesDatabaseManager.getTableName(baseName)
        val db = samplesDb.database
        db.execSQL(
            """
            CREATE TABLE $table (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                ${WorkoutSamplesDbHelper.TIME} TEXT,
                ${SensorType.POWER.name} REAL,
                ${SensorType.PEDAL_POWER_BALANCE.name} REAL
            )
            """.trimIndent()
        )
        db.insert(
            table,
            null,
            ContentValues().apply {
                put(WorkoutSamplesDbHelper.TIME, "2026-12-27 20:10:00")
                put(SensorType.POWER.name, 0.0)
                put(SensorType.PEDAL_POWER_BALANCE.name, 50.0)
            }
        )

        assertNull(samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.AVG, SensorType.PEDAL_POWER_BALANCE))
        assertNull(samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.MIN, SensorType.PEDAL_POWER_BALANCE))
        assertNull(samplesDb.calcExtremaValue(summariesDb, baseName, ExtremaType.MAX, SensorType.PEDAL_POWER_BALANCE))

        // PathPoint fallback excludes coasting & returns null when no balance exists
        val coastingOnlyPath = listOf(
            PathPoint(0.0, LatLng(48.1, 11.5), power = 0, pedalPowerBalancePct = 50.0),
            PathPoint(10.0, LatLng(48.1, 11.5), power = null, pedalPowerBalancePct = 50.0)
        )
        assertNull(PedalPowerBalanceSummary.fromPathPoints(coastingOnlyPath))

        val noBalancePath = listOf(
            PathPoint(0.0, LatLng(48.1, 11.5), power = 200, pedalPowerBalancePct = null),
            PathPoint(10.0, LatLng(48.1, 11.5), power = 220, pedalPowerBalancePct = null)
        )
        assertNull(PedalPowerBalanceSummary.fromPathPoints(noBalancePath))

        // Mixed path with active + coasting computes strictly from active samples
        val mixedPath = listOf(
            PathPoint(0.0, LatLng(48.1, 11.5), power = 200, pedalPowerBalancePct = 52.0),
            PathPoint(10.0, LatLng(48.1, 11.5), power = 0, pedalPowerBalancePct = 50.0),
            PathPoint(20.0, LatLng(48.1, 11.5), power = 250, pedalPowerBalancePct = 56.0)
        )
        val summary = PedalPowerBalanceSummary.fromPathPoints(mixedPath)
        assertNotNull(summary)
        assertEquals(54.0, summary!!.avgRightPct!!, 1e-6)
        assertEquals(52.0, summary.minRightPct!!, 1e-6)
        assertEquals(56.0, summary.maxRightPct!!, 1e-6)
    }

    @Test
    @Tst("TST-REV-030.1")
    fun extremaFormatterAndUnit_formatPedalPowerBalanceCleanly() {
        assertEquals("48/52", formatExtremaSensorValue(SensorType.PEDAL_POWER_BALANCE, 52.0))
        assertEquals("54/46", formatExtremaSensorValue(SensorType.PEDAL_POWER_BALANCE, 46.0))
        assertEquals("% L/R", resolveExtremaUnitLabel(app, SensorType.PEDAL_POWER_BALANCE))
    }
}
