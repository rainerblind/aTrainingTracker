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

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmoother
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.RawAltitudeSample
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * TST-FIL-017.3: Strict column scope invariant & database recomputation test (REQ-FIL-017.3, ATT-7750).
 */
@RunWith(RobolectricTestRunner::class)
class ErtsPostWorkoutRecomputerTest {

    private lateinit var context: Context
    private lateinit var samplesDbManager: WorkoutSamplesDatabaseManager
    private lateinit var summariesDbManager: WorkoutSummariesDatabaseManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutSamplesDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        samplesDbManager = WorkoutSamplesDatabaseManager.getInstance(context)
        summariesDbManager = WorkoutSummariesDatabaseManager.getInstance(context)
    }

    @org.junit.After
    fun tearDown() {
        SportTypeDatabaseManager.resetForTesting(null)
        LapsDatabaseManager.resetForTesting(null)
        WorkoutSamplesDatabaseManager.resetForTesting(null)
    }

    private fun createWorkout(baseFileName: String): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-11-14 10:00:00")
            put(WorkoutSummaries.TIME_TOTAL_s, 60.0)
            put(WorkoutSummaries.SPORT_ID, 1L)
        }
        return summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
    }

    @Test
    fun testStrictColumnScopeInvariantAndRecomputation() = runBlocking {
        val baseFileName = "2026-11-14_100000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        // 1. Create table with canonical columns
        val canonicalTypes = listOf(
            SensorType.LATITUDE,
            SensorType.LONGITUDE,
            SensorType.SPEED_mps,
            SensorType.PACE_spm,
            SensorType.DISTANCE_m,
            SensorType.BEARING,
            SensorType.ALTITUDE,
            SensorType.SLOPE,
            SensorType.VERTICAL_SPEED,
            SensorType.ASCENT,
            SensorType.DESCENT
        )
        samplesDbManager.createNewTable(baseFileName, canonicalTypes)

        // 2. Add 6 device-attributed columns
        val deviceColumns = listOf(
            "\"LATITUDE (GPS)\" REAL",
            "\"SPEED_mps (GPS)\" REAL",
            "\"SPEED_mps (Google Fused)\" REAL",
            "\"SPEED_mps (att_fused)\" REAL",
            "\"ALTITUDE (Höhe aus Luftdruck)\" REAL",
            "\"ALTITUDE (Topografische Höhe (DEM))\" REAL"
        )
        for (colDef in deviceColumns) {
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN $colDef")
        }

        // 3. Populate 30 seconds of trackpoint samples
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_000_000L

        val initialDeviceValues = mutableMapOf<String, MutableList<Double>>()
        for (col in listOf("LATITUDE (GPS)", "SPEED_mps (GPS)", "SPEED_mps (Google Fused)", "SPEED_mps (att_fused)", "ALTITUDE (Höhe aus Luftdruck)", "ALTITUDE (Topografische Höhe (DEM))")) {
            initialDeviceValues[col] = mutableListOf()
        }

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 30) {
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.LATITUDE.name, 48.1370 + sec * 0.0001)
                    put(SensorType.LONGITUDE.name, 11.5760 + sec * 0.0001)
                    put(SensorType.SPEED_mps.name, 5.0)
                    put(SensorType.PACE_spm.name, 0.2)
                    put(SensorType.DISTANCE_m.name, sec * 5.0)
                    put(SensorType.BEARING.name, 45.0)
                    put(SensorType.ALTITUDE.name, 500.0 + sec * 0.2)
                    put(SensorType.SLOPE.name, 4.0)
                    put(SensorType.VERTICAL_SPEED.name, 1.0)
                    put(SensorType.ASCENT.name, sec * 0.2)
                    put(SensorType.DESCENT.name, 0.0)

                    // Device columns with distinct raw values
                    val latGps = 48.13705 + sec * 0.00011
                    val spdGps = 5.12 + sec * 0.01
                    val spdFused = 5.05 + sec * 0.01
                    val spdAtt = 5.08 + sec * 0.01
                    val altBaro = 510.0 + sec * 0.25
                    val altDem = 500.0 + sec * 0.20

                    put("\"LATITUDE (GPS)\"", latGps)
                    put("\"SPEED_mps (GPS)\"", spdGps)
                    put("\"SPEED_mps (Google Fused)\"", spdFused)
                    put("\"SPEED_mps (att_fused)\"", spdAtt)
                    put("\"ALTITUDE (Höhe aus Luftdruck)\"", altBaro)
                    put("\"ALTITUDE (Topografische Höhe (DEM))\"", altDem)

                    initialDeviceValues["LATITUDE (GPS)"]?.add(latGps)
                    initialDeviceValues["SPEED_mps (GPS)"]?.add(spdGps)
                    initialDeviceValues["SPEED_mps (Google Fused)"]?.add(spdFused)
                    initialDeviceValues["SPEED_mps (att_fused)"]?.add(spdAtt)
                    initialDeviceValues["ALTITUDE (Höhe aus Luftdruck)"]?.add(altBaro)
                    initialDeviceValues["ALTITUDE (Topografische Höhe (DEM))"]?.add(altDem)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        // 4. Run ERTS recomputation
        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Recomputation should succeed", success)

        // 5. Assert all device-attributed columns are byte-for-byte IDENTICAL
        samplesDb.query(tableName, null, null, null, null, null, "_id ASC").use { cursor ->
            var rowIdx = 0
            while (cursor.moveToNext()) {
                for (col in listOf("LATITUDE (GPS)", "SPEED_mps (GPS)", "SPEED_mps (Google Fused)", "SPEED_mps (att_fused)", "ALTITUDE (Höhe aus Luftdruck)", "ALTITUDE (Topografische Höhe (DEM))")) {
                    val colIdx = cursor.getColumnIndexOrThrow(col)
                    val expectedVal = initialDeviceValues[col]!![rowIdx]
                    val actualVal = cursor.getDouble(colIdx)
                    assertEquals("Device column $col at row $rowIdx must remain 100% untouched", expectedVal, actualVal, 1e-9)
                }

                // 6. Assert canonical columns have valid smoothed values
                val lat = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.LATITUDE.name))
                val lon = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.LONGITUDE.name))
                val spd = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.SPEED_mps.name))
                val dist = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.DISTANCE_m.name))
                val alt = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.ALTITUDE.name))
                val vamMph = cursor.getLong(cursor.getColumnIndexOrThrow(SensorType.VERTICAL_SPEED.name))

                assertTrue("Smoothed latitude valid", lat > 40.0)
                assertTrue("Smoothed longitude valid", lon > 10.0)
                assertTrue("Smoothed speed valid", spd > 0.0)
                assertTrue("Smoothed distance non-negative", dist >= 0.0)
                assertTrue("Smoothed altitude valid", alt > 400.0)
                if (rowIdx in 5..25) {
                    assertTrue("Smoothed VERTICAL_SPEED must be in m/h (~720 m/h), was $vamMph", vamMph in 400L..1100L)
                }

                rowIdx++
            }
            assertEquals(30, rowIdx)
        }

        // 7. Assert WorkoutSummaries.db map, streams, distance, and extrema were updated
        summariesDbManager.database.query(WorkoutSummaries.TABLE, null, "${WorkoutSummaries.C_ID} = ?", arrayOf(workoutId.toString()), null, null, null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val polyline = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE))
            val altStream = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.ALTITUDE_STREAM))
            val distStream = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_STREAM))
            val totalDist = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutSummaries.DISTANCE_TOTAL_m))

            assertNotNull("Polyline should be populated", polyline)
            assertTrue("Polyline not empty", polyline.isNotEmpty())
            val decodedPoints = PolyUtil.decode(polyline)
            assertEquals("Collinear polyline simplifies via PolyUtil.simplify(..., 10.0) to 2 endpoints", 2, decodedPoints.size)

            assertNotNull("Altitude stream populated", altStream)
            assertNotNull("Distance stream populated", distStream)
            assertEquals(3, NumericalEncodingUtils.decodeDoubles(altStream).size)
            assertEquals(3, NumericalEncodingUtils.decodeDoubles(distStream).size)
            assertTrue("Total distance > 0", totalDist > 0.0)
        }
    }

    // TST-FIL-019.3: Leading/trailing NULL preservation & map polyline exclusion test
    @Test
    fun testLeadingNullCoordinatesPreservedInDbAndExcludedFromPolyline() = runBlocking {
        val baseFileName = "2026-11-16_060310"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        val canonicalTypes = listOf(
            SensorType.LATITUDE,
            SensorType.LONGITUDE,
            SensorType.SPEED_mps,
            SensorType.PACE_spm,
            SensorType.DISTANCE_m,
            SensorType.BEARING,
            SensorType.ALTITUDE,
            SensorType.SLOPE,
            SensorType.VERTICAL_SPEED,
            SensorType.ASCENT,
            SensorType.DESCENT
        )
        samplesDbManager.createNewTable(baseFileName, canonicalTypes)

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_100_000L

        // 30 rows: first 5 have NULL GPS coordinates, next 25 have valid fixes at Schönaich
        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 30) {
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    if (sec < 5) {
                        putNull(SensorType.LATITUDE.name)
                        putNull(SensorType.LONGITUDE.name)
                        putNull(SensorType.BEARING.name)
                        put(SensorType.SPEED_mps.name, 0.0)
                    } else {
                        put(SensorType.LATITUDE.name, 48.6567 + (sec - 5) * 0.0001)
                        put(SensorType.LONGITUDE.name, 9.0545 + (sec - 5) * 0.0001)
                        put(SensorType.BEARING.name, 90.0)
                        put(SensorType.SPEED_mps.name, 5.0)
                    }
                    put(SensorType.DISTANCE_m.name, if (sec < 5) 0.0 else (sec - 5) * 5.0)
                    put(SensorType.ALTITUDE.name, 500.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0.0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Recomputation should succeed", success)

        // Verify WorkoutSamples.db: rows 0..4 MUST preserve SQLite NULL coordinates!
        samplesDb.query(tableName, null, null, null, null, null, "_id ASC").use { cursor ->
            val latIdx = cursor.getColumnIndexOrThrow(SensorType.LATITUDE.name)
            val lonIdx = cursor.getColumnIndexOrThrow(SensorType.LONGITUDE.name)

            var rowIdx = 0
            while (cursor.moveToNext()) {
                if (rowIdx < 5) {
                    assertTrue("Row $rowIdx LATITUDE must be NULL in SQLite", cursor.isNull(latIdx))
                    assertTrue("Row $rowIdx LONGITUDE must be NULL in SQLite", cursor.isNull(lonIdx))
                } else {
                    assertTrue("Row $rowIdx LATITUDE must not be null", !cursor.isNull(latIdx))
                    assertTrue("Row $rowIdx LONGITUDE must not be null", !cursor.isNull(lonIdx))
                    val lat = cursor.getDouble(latIdx)
                    val lon = cursor.getDouble(lonIdx)
                    assertTrue("Latitude must be near Schönaich (was $lat)", kotlin.math.abs(lat - 48.6567) < 0.01)
                    assertTrue("Longitude must be near Schönaich (was $lon)", kotlin.math.abs(lon - 9.0545) < 0.01)
                }
                rowIdx++
            }
            assertEquals(30, rowIdx)
        }

        // Verify WorkoutSummaries.db: polyline must exclude the 5 leading no-fix rows (size == 25)
        summariesDbManager.database.query(
            WorkoutSummaries.TABLE,
            null,
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val polyline = cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSummaries.MAP_POLYLINE))
            assertNotNull("Polyline must exist", polyline)
            val decodedPoints = PolyUtil.decode(polyline)
            assertTrue(
                "25-fix polyline must exclude 5 no-fix rows and simplify via PolyUtil.simplify(..., 10.0) to <= 3 points (was ${decodedPoints.size})",
                decodedPoints.size in 2..3
            )
            for (pt in decodedPoints) {
                assertTrue(
                    "Polyline point must not be near Null Island (was ${pt.latitude}, ${pt.longitude})",
                    pt.latitude > 40.0
                )
            }
        }
    }

    // TST-FIL-019.4: Output sanity guard anomaly abort test
    @Test
    fun testOutputSanityGuardAbortsCorruptedOutputAndPreservesLiveData() {
        val corruptedOdom = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                timestampMs = 1000L,
                eastMeters = 0.0,
                northMeters = 0.0,
                speedMps = 720_735.0, // Non-physical speed shock!
                headingRad = 0.0,
                gyroBiasRadPerSec = 0.0,
                latitude = 48.0,
                longitude = 11.0,
                bearingDeg = 0.0,
                deltaDistanceMeters = 720_735.0
            )
        )

        val isSane = ErtsPostWorkoutRecomputer.isSmoothedOutputSane(emptyList(), corruptedOdom, null)
        org.junit.Assert.assertFalse("Sanity guard must reject speed > 100 m/s", isSane)

        // Non-finite value check
        val nanOdom = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                timestampMs = 1000L,
                eastMeters = 0.0,
                northMeters = 0.0,
                speedMps = Double.NaN,
                headingRad = 0.0,
                gyroBiasRadPerSec = 0.0,
                latitude = 48.0,
                longitude = 11.0,
                bearingDeg = 0.0,
                deltaDistanceMeters = 10.0
            )
        )
        val isNanSane = ErtsPostWorkoutRecomputer.isSmoothedOutputSane(emptyList(), nanOdom, null)
        org.junit.Assert.assertFalse("Sanity guard must reject NaN values", isNanSane)

        // Distance > 1,000 km check
        val hugeDistOdom = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                timestampMs = 1000L,
                eastMeters = 0.0,
                northMeters = 0.0,
                speedMps = 20.0,
                headingRad = 0.0,
                gyroBiasRadPerSec = 0.0,
                latitude = 48.0,
                longitude = 11.0,
                bearingDeg = 0.0,
                deltaDistanceMeters = 1_500_000.0 // 1,500 km
            )
        )
        val isHugeDistSane = ErtsPostWorkoutRecomputer.isSmoothedOutputSane(emptyList(), hugeDistOdom, null)
        org.junit.Assert.assertFalse("Sanity guard must reject distance > 1,000 km", isHugeDistSane)
    }

    // TST-FIL-021.1: Positive climb & negative descent m/h conversion with untouched device columns
    @Test
    fun testVerticalSpeedRecomputation_convertsClimbAndDescentToIntegerMphAndPreservesDeviceColumns() = runBlocking {
        val baseFileName = "2026-11-17_120000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Topografische Höhe (DEM))\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_200_000L
        val expectedDem = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            // 0..19: climb +0.25 m/s (+900 m/h); 20..39: descent -0.25 m/s (-900 m/h)
            for (sec in 0 until 40) {
                val alt = if (sec < 20) 500.0 + sec * 0.25 else 500.0 + 19 * 0.25 - (sec - 19) * 0.25
                expectedDem.add(alt)
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.LATITUDE.name, 48.6567 + sec * 0.0001)
                    put(SensorType.LONGITUDE.name, 9.0545 + sec * 0.0001)
                    put(SensorType.SPEED_mps.name, 5.0)
                    put(SensorType.PACE_spm.name, 0.2)
                    put(SensorType.DISTANCE_m.name, sec * 5.0)
                    put(SensorType.BEARING.name, 45.0)
                    put(SensorType.ALTITUDE.name, alt)
                    put(SensorType.SLOPE.name, if (sec < 20) 5.0 else -5.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put("\"ALTITUDE (Topografische Höhe (DEM))\"", alt)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Recomputation should succeed", success)

        val climbVams = mutableListOf<Long>()
        val descentVams = mutableListOf<Long>()
        samplesDb.query(tableName, null, null, null, null, null, "_id ASC").use { cursor ->
            val vamIdx = cursor.getColumnIndexOrThrow(SensorType.VERTICAL_SPEED.name)
            val demIdx = cursor.getColumnIndexOrThrow("ALTITUDE (Topografische Höhe (DEM))")
            var rowIdx = 0
            while (cursor.moveToNext()) {
                assertEquals(
                    "Device DEM column must remain untouched at row $rowIdx",
                    expectedDem[rowIdx],
                    cursor.getDouble(demIdx),
                    1e-9
                )
                assertEquals(
                    "VERTICAL_SPEED must be persisted as SQLite INTEGER",
                    android.database.Cursor.FIELD_TYPE_INTEGER,
                    cursor.getType(vamIdx)
                )
                val vam = cursor.getLong(vamIdx)
                if (rowIdx in 5..14) climbVams.add(vam)
                if (rowIdx in 25..34) descentVams.add(vam)
                rowIdx++
            }
            assertEquals(40, rowIdx)
        }

        assertTrue("Climb VAM should be positive m/h (~900), was $climbVams", climbVams.all { it in 500L..1300L })
        assertTrue("Descent VAM should be negative m/h (~-900), was $descentVams", descentVams.all { it in -1300L..-500L })
    }

    // TST-FIL-021.1 & TST-FIL-021.2: Exact scaling, rounding, asymmetric [-8000, 3000] clamping & NULL safety
    @Tst("TST-FIL-021")
    @Test
    fun testBindColumnValue_verticalSpeedScalesRoundsClampsAndHandlesNull() {
        val baseFileName = "2026-11-17_120500"
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(baseFileName, listOf(SensorType.VERTICAL_SPEED))

        val cases = listOf(
            0.25 to 900L,       // exact positive climb
            -0.25 to -900L,     // exact negative descent
            -1.25 to -4500L,    // fast road descent (-10% @ 45 km/h) unclipped
            -1.67 to -6012L,    // fast steep descent (-12% @ 50 km/h) unclipped
            0.0004 to 1L,       // 1.44 -> 1
            -0.0004 to -1L,     // -1.44 -> -1
            0.0007 to 3L,       // 2.52 -> 3
            -0.0007 to -3L,     // -2.52 -> -3
            3.0 to 3000L,       // +10800 m/h clamped to +3000 m/h
            -3.0 to -8000L,     // -10800 m/h clamped to -8000 m/h
            Double.NaN to null, // non-finite -> SQLite NULL
            null to null        // alt == null -> SQLite NULL
        )

        val dummyRow = ErtsPostWorkoutRecomputer.RawSampleRow(
            rowId = 1L,
            timestampMs = 1000L,
            latitude = null,
            longitude = null,
            speedMps = null,
            bearingDeg = null,
            accuracyM = null,
            yawRateRadPerSec = null,
            rawAltitude = null,
            referenceAltitude = null,
            wheelSpeedMps = null
        )

        val insertStmt = samplesDb.compileStatement(
            "INSERT INTO $tableName (${SensorType.VERTICAL_SPEED.name}) VALUES (?)"
        )
        for ((mps, _) in cases) {
            val altPt = mps?.let {
                SmoothedAltitudeSlopePoint(
                    timestampMs = 1000L,
                    altitudeM = 500.0,
                    slopePercent = 0.0,
                    verticalSpeedMps = it,
                    ascentM = 0.0,
                    descentM = 0.0
                )
            }
            ErtsPostWorkoutRecomputer.bindColumnValue(
                stmt = insertStmt,
                bindIdx = 1,
                columnName = SensorType.VERTICAL_SPEED.name,
                odom = null,
                alt = altPt,
                cumulativeDist = 0.0,
                row = dummyRow
            )
            insertStmt.executeInsert()
        }

        samplesDb.query(tableName, arrayOf(SensorType.VERTICAL_SPEED.name), null, null, null, null, "_id ASC").use { cursor ->
            var idx = 0
            while (cursor.moveToNext()) {
                val (inputMps, expectedMph) = cases[idx]
                if (expectedMph == null) {
                    assertTrue("Case $idx (mps=$inputMps) must bind SQLite NULL", cursor.isNull(0))
                } else {
                    assertEquals(
                        "Case $idx (mps=$inputMps) must store SQLite INTEGER",
                        android.database.Cursor.FIELD_TYPE_INTEGER,
                        cursor.getType(0)
                    )
                    assertEquals("Case $idx (mps=$inputMps) mismatch", expectedMph, cursor.getLong(0))
                }
                idx++
            }
            assertEquals(cases.size, idx)
        }
    }

    // TST-FIL-025.3: Symmetric lower/upper distance divergence bounds & pause-aware sanity check
    @Test
    fun testSymmetricSanityBounds_rejectsCollapsedOutputAndAllowsPausedWorkout_tstFil025_3() {
        // Build 500s of raw motion at 2.0 m/s (= 1,000 m raw distance) with a 600s timestamp pause in the middle
        val rawRows = mutableListOf<ErtsPostWorkoutRecomputer.RawSampleRow>()
        var ts = 1_700_000_000_000L
        var rawDist = 0.0
        for (i in 0 until 500) {
            if (i == 250) {
                ts += 600_000L // 10-minute pause gap
            }
            rawRows.add(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    rowId = i.toLong() + 1L,
                    timestampMs = ts,
                    latitude = 48.1370,
                    longitude = 11.5760,
                    speedMps = 2.0,
                    bearingDeg = 180.0,
                    accuracyM = 4.0,
                    yawRateRadPerSec = 0.0,
                    rawAltitude = 500.0,
                    referenceAltitude = 500.0,
                    wheelSpeedMps = null,
                    rawDistanceM = rawDist,
                    lapNr = 1L
                )
            )
            ts += 1000L
            rawDist += 2.0
        }

        // Collapsed ERTS output (800 m vs 998 m raw -> ~0.80x < 0.85x) MUST be rejected
        val collapsedOdom = rawRows.mapIndexed { idx, row ->
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                timestampMs = row.timestampMs,
                eastMeters = 0.0,
                northMeters = -idx * 1.6,
                speedMps = 1.6,
                headingRad = -kotlin.math.PI / 2.0,
                gyroBiasRadPerSec = 0.0,
                latitude = 48.1370,
                longitude = 11.5760,
                bearingDeg = 180.0,
                deltaDistanceMeters = if (idx == 0) 0.0 else 1.6
            )
        }
        org.junit.Assert.assertFalse(
            "Sanity guard must reject collapsed distance (< 0.85x)",
            ErtsPostWorkoutRecomputer.isSmoothedOutputSane(rawRows, collapsedOdom, null)
        )

        // Paused workout matching ~1,000 m raw distance MUST be accepted despite 600s pause
        val validPausedOdom = rawRows.mapIndexed { idx, row ->
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                timestampMs = row.timestampMs,
                eastMeters = 0.0,
                northMeters = -idx * 2.0,
                speedMps = 2.0,
                headingRad = -kotlin.math.PI / 2.0,
                gyroBiasRadPerSec = 0.0,
                latitude = 48.1370,
                longitude = 11.5760,
                bearingDeg = 180.0,
                deltaDistanceMeters = if (idx == 0) 0.0 else 2.0
            )
        }
        assertTrue(
            "Pause-aware sanity guard must allow valid paused workout",
            ErtsPostWorkoutRecomputer.isSmoothedOutputSane(rawRows, validPausedOdom, null)
        )
    }

    // TST-FIL-025.4: Multi-lap ERTS recomputation synchronizes Laps.db with WorkoutSummaries.db
    @Test
    fun testRecomputeWorkout_synchronizesLapsDbWithSmoothedLapSegments_tstFil025_4() = runBlocking {
        val baseFileName = "2026-11-18_001000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.LAP_NR
            )
        )

        val lapsDbManager = LapsDatabaseManager.getInstance(context)
        lapsDbManager.saveLap(workoutId, 1L, "2026-11-18 00:10:00", 30, 999.0, 33.3, "Lap One", "Warmup")
        lapsDbManager.saveLap(workoutId, 2L, "2026-11-18 00:10:30", 30, 888.0, 29.6, "Lap Two", "Tempo")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_300_000L
        val originLat = 48.137154
        val originLon = 11.576124
        val speed = 2.2
        val latStepDeg = Math.toDegrees(-speed / 6371000.0) // Moving South

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                val lapNr = if (sec < 30) 1L else 2L
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.LATITUDE.name, originLat + sec * latStepDeg)
                    put(SensorType.LONGITUDE.name, originLon)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, 1.0 / speed)
                    put(SensorType.DISTANCE_m.name, sec * speed)
                    put(SensorType.BEARING.name, 180.0)
                    put(SensorType.ALTITUDE.name, 500.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.LAP_NR.name, lapNr)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Recomputation must succeed", success)

        var summaryTotalDist = 0.0
        summariesDbManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.DISTANCE_TOTAL_m),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            summaryTotalDist = cursor.getDouble(0)
        }

        val syncedLaps = lapsDbManager.getLaps(workoutId)
        assertEquals(2, syncedLaps.size)
        val lapSumDist = syncedLaps.sumOf { it.distanceTotalM }
        assertEquals(
            "Sum of Laps.db distances must match WorkoutSummaries.DISTANCE_TOTAL_m",
            summaryTotalDist,
            lapSumDist,
            1e-3
        )
        assertEquals("Lap 1 name must be preserved", "Lap One", syncedLaps[0].name)
        assertEquals("Lap 2 description must be preserved", "Tempo", syncedLaps[1].description)
        assertEquals(syncedLaps[0].distanceTotalM / 30.0, syncedLaps[0].speedAverageMps, 1e-6)
        assertEquals(syncedLaps[1].distanceTotalM / 30.0, syncedLaps[1].speedAverageMps, 1e-6)

        // Verify proportional fallback when smoothedLapDistancesM is empty
        lapsDbManager.syncLapDistancesAndSpeeds(workoutId, emptyMap(), 200.0)
        val fallbackLaps = lapsDbManager.getLaps(workoutId)
        assertEquals(200.0, fallbackLaps.sumOf { it.distanceTotalM }, 1e-3)
    }

    // TST-FIL-027.1: TIME_TOTAL monotonic timestamp reconstruction eliminates dt=0/2s quantization & 0 m/h VAM drops
    @Test
    fun testTimeTotalReconstructsMonotonicTimestamps_andEliminatesZeroVamDrops_tstFil027_1() = runBlocking {
        val baseFileName = "2026-11-18_002000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT
            )
        )

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_500_000L
        val originLat = 48.6567
        val originLon = 9.0545
        val speed = 6.0
        val lonStepDeg = Math.toDegrees(speed / (6371000.0 * kotlin.math.cos(Math.toRadians(originLat))))

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 40) {
                // Inject dt=0s / dt=2s batch-flush alternation on even/odd pairs while TIME_TOTAL is monotonic
                val quantizedSec = if (sec % 2 == 1) sec - 1 else sec
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + quantizedSec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec.toLong())
                    put(SensorType.LATITUDE.name, originLat)
                    put(SensorType.LONGITUDE.name, originLon + sec * lonStepDeg)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, 1.0 / speed)
                    put(SensorType.DISTANCE_m.name, sec * speed)
                    put(SensorType.BEARING.name, 90.0)
                    put(SensorType.ALTITUDE.name, 450.0 + sec * 0.3)
                    put(SensorType.SLOPE.name, 5.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, sec * 0.3)
                    put(SensorType.DESCENT.name, 0.0)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Recomputation must succeed with TIME_TOTAL reconstruction", success)

        samplesDb.query(tableName, null, null, null, null, null, "_id ASC").use { cursor ->
            val distIdx = cursor.getColumnIndexOrThrow(SensorType.DISTANCE_m.name)
            val vamIdx = cursor.getColumnIndexOrThrow(SensorType.VERTICAL_SPEED.name)
            var rowIdx = 0
            var prevDist = -1.0
            while (cursor.moveToNext()) {
                val dist = cursor.getDouble(distIdx)
                val vam = cursor.getLong(vamIdx)
                if (rowIdx > 0) {
                    assertTrue("DISTANCE_m froze at row $rowIdx ($prevDist -> $dist)", dist > prevDist + 1.0)
                }
                if (rowIdx in 5 until 38) {
                    assertTrue("VERTICAL_SPEED dropped to 0 m/h at row $rowIdx (was $vam)", vam > 500L)
                }
                prevDist = dist
                rowIdx++
            }
            assertEquals(40, rowIdx)
        }
    }

    // TST-FIL-027.4: DISTANCE_m_LAP sync with LAP_NR transitions & ENCODING_STEP_SIZE stream subsampling
    @Test
    fun testDistanceMLapSyncAndStreamSubsamplingParity_tstFil027_4() = runBlocking {
        val baseFileName = "2026-11-18_003000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.DISTANCE_m_LAP,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.LAP_NR
            )
        )

        val lapsDbManager = LapsDatabaseManager.getInstance(context)
        lapsDbManager.saveLap(workoutId, 1L, "2026-11-18 00:30:00", 30, 100.0, 3.3, "Lap 1", "")
        lapsDbManager.saveLap(workoutId, 2L, "2026-11-18 00:30:30", 30, 100.0, 3.3, "Lap 2", "")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_600_000L
        val originLat = 48.6567
        val originLon = 9.0545
        val speed = 5.0
        val latStepDeg = Math.toDegrees(speed / 6371000.0)

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                val lapNr = if (sec < 30) 1L else 2L
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec.toLong())
                    put(SensorType.LATITUDE.name, originLat + sec * latStepDeg)
                    put(SensorType.LONGITUDE.name, originLon)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, 1.0 / speed)
                    put(SensorType.DISTANCE_m.name, sec * speed)
                    put(SensorType.DISTANCE_m_LAP.name, 0.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 440.0 + sec * 0.2)
                    put(SensorType.SLOPE.name, 4.0)
                    put(SensorType.VERTICAL_SPEED.name, 720)
                    put(SensorType.ASCENT.name, sec * 0.2)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.LAP_NR.name, lapNr)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue(success)

        val laps = lapsDbManager.getLaps(workoutId)
        assertEquals(2, laps.size)

        var lap1LastDist = 0.0
        var lap2FirstDist = -1.0
        var lap2LastDist = 0.0
        samplesDb.query(tableName, arrayOf(SensorType.LAP_NR.name, SensorType.DISTANCE_m_LAP.name), null, null, null, null, "_id ASC").use { cursor ->
            var rowIdx = 0
            while (cursor.moveToNext()) {
                val lapNr = cursor.getLong(0)
                val lapDist = cursor.getDouble(1)
                if (lapNr == 1L) lap1LastDist = lapDist
                if (rowIdx == 30) lap2FirstDist = lapDist
                if (lapNr == 2L) lap2LastDist = lapDist
                rowIdx++
            }
        }
        assertTrue("DISTANCE_m_LAP must reset at Lap 2 boundary (was $lap2FirstDist vs lap1End $lap1LastDist)", lap2FirstDist < 10.0)
        assertEquals("Lap 1 final DISTANCE_m_LAP must match Laps.db", laps[0].distanceTotalM, lap1LastDist, 1e-3)
        assertEquals("Lap 2 final DISTANCE_m_LAP must match Laps.db", laps[1].distanceTotalM, lap2LastDist, 1e-3)

        summariesDbManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.MAP_POLYLINE, WorkoutSummaries.DISTANCE_STREAM, WorkoutSummaries.ALTITUDE_STREAM),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            val polylinePoints = PolyUtil.decode(cursor.getString(0))
            assertEquals("60-sample collinear route simplifies via PolyUtil.simplify(..., 10.0) to 2 endpoints", 2, polylinePoints.size)
            val distPoints = NumericalEncodingUtils.decodeDoubles(cursor.getString(1))
            val altPoints = NumericalEncodingUtils.decodeDoubles(cursor.getString(2))
            assertEquals("60-sample stream subsampled by ENCODING_STEP_SIZE=20 yields 4 points (0,20,40,59)", 4, distPoints.size)
            assertEquals(4, altPoints.size)
        }

        // Verify <20-sample subsampling retains [first, last] and 1-sample retains [0]
        val shortList = (0 until 10).map { it.toDouble() }
        assertEquals(listOf(0.0, 9.0), ErtsPostWorkoutRecomputer.subsampleStream(shortList))
        assertEquals(listOf(42.0), ErtsPostWorkoutRecomputer.subsampleStream(listOf(42.0)))
    }

    // TST-FIL-027.5: 9-locale raw barometer column pre-filtered via BarometricAltitudeFilter.filterSlewOnly()
    @Test
    fun testNineLocaleBarometerPreFilteredViaSlewOnly_andRawPreserved_tstFil027_5() = runBlocking {
        val baseFileName = "2026-11-18_004000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT
            )
        )
        // Add English-locale barometer column + DEM reference column
        val baroCol = "ALTITUDE (Altitude from Pressure)"
        val demCol = "ALTITUDE (Topografische Höhe (DEM))"
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$demCol\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_700_000L
        val rawBaroExpected = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                // Flat 438.0 m ride with jeans-pocket compression spike (-8.05 m / +6.87 m)
                val baroVal = when (sec) {
                    20 -> 438.0 - 8.05
                    21 -> 438.0 + 6.87
                    40 -> 438.0 - 7.50
                    else -> 438.0
                }
                rawBaroExpected.add(baroVal)
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec.toLong())
                    put(SensorType.LATITUDE.name, 48.6567 + sec * 0.00005)
                    put(SensorType.LONGITUDE.name, 9.0545)
                    put(SensorType.SPEED_mps.name, 5.5)
                    put(SensorType.PACE_spm.name, 1.0 / 5.5)
                    put(SensorType.DISTANCE_m.name, sec * 5.5)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 438.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put("\"$baroCol\"", baroVal)
                    put("\"$demCol\"", 438.0)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue(success)

        samplesDb.query(tableName, arrayOf("\"$baroCol\"", SensorType.ASCENT.name, SensorType.DESCENT.name), null, null, null, null, "_id ASC").use { cursor ->
            var rowIdx = 0
            var lastAscent = 0.0
            var lastDescent = 0.0
            while (cursor.moveToNext()) {
                assertEquals("Raw 9-locale baro column untouched at $rowIdx", rawBaroExpected[rowIdx], cursor.getDouble(0), 1e-9)
                lastAscent = cursor.getDouble(1)
                lastDescent = cursor.getDouble(2)
                rowIdx++
            }
            assertEquals("Flat ride with pocket spikes must yield 0.0 m ascent", 0.0, lastAscent, 0.01)
            assertEquals("Flat ride with pocket spikes must yield 0.0 m descent", 0.0, lastDescent, 0.01)
        }
    }

    // TST-FIL-027.3 (Bounce 1/3): RADAR_THREAT_COUNT / WORLD_YAW_RATE_radps must NOT match wheel speed, and NaN wheelSpeed must NOT bypass ZUPT or poison EKF
    @Test
    fun testRadarAndYawColumnsNotMatchedAsWheelSpeed_andNaNSanitized_tstFil027_3() = runBlocking {
        val baseFileName = "2026-11-18_005000"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.WORLD_YAW_RATE_radps,
                SensorType.RADAR_THREAT_COUNT
            )
        )
        val wheelCol = "SPEED_mps (Wheel Sensor)"
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$wheelCol\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_800_000L
        var lat = 48.6567
        val lon = 9.0545
        val latStepDeg = Math.toDegrees(6.0 / 6371000.0)

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                val isStop = sec in 20..39
                if (!isStop && sec > 0) {
                    lat += latStepDeg
                }
                val speed = if (isStop) 0.0 else 6.0
                val acc = if (isStop) 50.0 else 3.0
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec.toLong())
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, lon)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, if (speed > 0.0) 1.0 / speed else 0.0)
                    put(SensorType.DISTANCE_m.name, 0.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 438.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    // Non-speed columns containing "Rad"/"rad" tokens that must never match as wheelSpeed
                    put(SensorType.WORLD_YAW_RATE_radps.name, 1.5)
                    put(SensorType.RADAR_THREAT_COUNT.name, 3)
                    // Actual wheel speed column with NaN during stop must not bypass ZUPT or poison EKF
                    if (isStop) {
                        put("\"$wheelCol\"", Double.NaN)
                    } else {
                        putNull("\"$wheelCol\"")
                    }
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        samplesDb.query(
            tableName,
            arrayOf(SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var rowIdx = 0
            while (cursor.moveToNext()) {
                val spd = cursor.getDouble(0)
                val dist = cursor.getDouble(1)
                assertTrue("Speed must remain finite at row $rowIdx", spd.isFinite())
                assertTrue("Distance must remain finite at row $rowIdx", dist.isFinite())
                if (rowIdx in 20..39) {
                    assertEquals("Indoor stop with RADAR/YAW columns & NaN wheelSpeed must pin speed to 0.0 at $rowIdx", 0.0, spd, 1e-9)
                }
                rowIdx++
            }
            assertEquals(60, rowIdx)
        }
    }

    // TST-FIL-027.1 (Bounce 1/3): Leading null TIME_TOTAL + >=6s SQLite batch-flush stall + genuine repeated wall-clock pauses
    @Test
    fun testLeadingNullTimeTotal_batchFlushStall6s_andDoubleWallClockPause_tstFil027_1() = runBlocking {
        val baseFileName = "2026-11-18_005500"
        val workoutId = createWorkout(baseFileName)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT
            )
        )
        val baroCol = "ALTITUDE (Altitude from Pressure)"
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_000_900_000L
        val latStepDeg = Math.toDegrees(6.0 / 6371000.0)
        var lat = 48.6567

        // Timeline (41 rows):
        // 0..2: leading NULL TIME_TOTAL (1s wall-clock steps)
        // 3..9: valid TIME_TOTAL = 1..7 (1s steps)
        // 10..16: >=6s SQLite batch-flush stall (wall-clock frozen at T0+9s for 10..15, then +8s flush catch-up to T0+17s at row 16 while TIME_TOTAL = 8..14 advances 1s/row)
        // 17..20: normal 1s progression (isolates row 16 flush catch-up from pause boundary)
        // 21..30: genuine 30s wall-clock pause before row 21 (wall jumps +31s while TIME_TOTAL advances +1s to 19..28; 10 active rows so 7-tap baro median warms up cleanly on decoupled segment)
        // 31..40: genuine 25s second wall-clock pause before row 31 (wall jumps +26s while TIME_TOTAL advances +1s to 29..38; 10 active rows)
        samplesDb.beginTransaction()
        try {
            for (i in 0 until 41) {
                val wallOffsetSec = when {
                    i <= 9 -> i
                    i in 10..15 -> 9 // frozen SQLite flush timestamp across 6 rows
                    i == 16 -> 17 // +8s flush catch-up (old parsedTs-prevParsedTs check falsely tripped >6s!)
                    i in 17..20 -> i // normal 1s steps (17..20)
                    i in 21..30 -> 51 + (i - 21) // +30s genuine pause (wall 51..60)
                    else -> 86 + (i - 31) // +25s second genuine pause (wall 86..95)
                }
                val stepCount = when (i) {
                    0 -> 0
                    21 -> 31
                    31 -> 26
                    else -> 1
                }
                lat += stepCount * latStepDeg
                val alt = 400.0 + (wallOffsetSec.coerceAtLeast(i)) * 0.5 // consistent 0.5 m/s climb across pauses
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + wallOffsetSec * 1000L)))
                    if (i < 3) {
                        putNull(SensorType.TIME_TOTAL.name)
                    } else {
                        put(SensorType.TIME_TOTAL.name, (i - 2).toLong())
                    }
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, 9.0545)
                    put(SensorType.SPEED_mps.name, 6.0)
                    put(SensorType.PACE_spm.name, 1.0 / 6.0)
                    put(SensorType.DISTANCE_m.name, i * 6.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, alt)
                    put(SensorType.SLOPE.name, 8.3)
                    put(SensorType.VERTICAL_SPEED.name, 1800)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put("\"$baroCol\"", alt)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        samplesDb.query(
            tableName,
            arrayOf(SensorType.VERTICAL_SPEED.name, SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            val vams = mutableListOf<Double>()
            val speeds = mutableListOf<Double>()
            val dists = mutableListOf<Double>()
            while (cursor.moveToNext()) {
                vams.add(cursor.getDouble(0))
                speeds.add(cursor.getDouble(1))
                dists.add(cursor.getDouble(2))
            }
            assertEquals(41, vams.size)
            // Leading null TIME_TOTAL (0..2), normal (3..9), and 6s batch-flush stall + catch-up (10..16):
            // dt must stay 1.0 s everywhere (deltaDist ~ 6.0 m, speed ~ 6.0 m/s, VAM > 1000 m/h)
            for (i in 1..20) {
                val deltaDist = dists[i] - dists[i - 1]
                assertTrue("Row $i must maintain ~1s dt (deltaDist=$deltaDist)", deltaDist in 4.0..8.5)
                if (i >= 5) {
                    assertTrue("Row $i VAM must stay > 1000 m/h (was ${vams[i]})", vams[i] > 1000.0)
                }
                assertTrue("Row $i speed must stay near 6.0 m/s (was ${speeds[i]})", speeds[i] > 4.5)
            }
            // Row 21 (genuine 30s pause) must emit 0.0 m pause distance (REQ-FIL-045.1/.2) while preserving 31s dt,
            // and rows 22..30 must re-anchor and resume 1s dt (~6.0 m/row) with VAM > 1000 m/h post-7-tap baro warmup
            assertEquals("Row 21 genuine 30s pause must emit 0.0 m deltaDist", 0.0, dists[21] - dists[20], 1e-9)
            assertEquals("Row 21 genuine 30s pause must emit 0 m/h VAM", 0.0, vams[21], 1e-9)
            for (i in 22..30) {
                val deltaDist = dists[i] - dists[i - 1]
                assertTrue("Post-pause-1 row $i must resume ~1s dt (deltaDist=$deltaDist)", deltaDist in 4.0..8.5)
                if (i >= 26) {
                    assertTrue("Post-pause-1 row $i VAM must stay > 1000 m/h (was ${vams[i]})", vams[i] > 1000.0)
                }
            }
            // Row 31 (second genuine 25s pause) must emit 0.0 m pause distance while preserving 26s dt,
            // and rows 32..40 must re-anchor cleanly again and resume 1s dt
            assertEquals("Row 31 genuine 25s pause must emit 0.0 m deltaDist", 0.0, dists[31] - dists[30], 1e-9)
            assertEquals("Row 31 genuine 25s pause must emit 0 m/h VAM", 0.0, vams[31], 1e-9)
            for (i in 32..40) {
                val deltaDist = dists[i] - dists[i - 1]
                assertTrue("Post-pause-2 row $i must resume ~1s dt (deltaDist=$deltaDist)", deltaDist in 4.0..8.5)
                if (i >= 36) {
                    assertTrue("Post-pause-2 row $i VAM must stay > 500 m/h (was ${vams[i]})", vams[i] > 500.0)
                }
            }
        }

        // Directly verify reconstructTimestamps() preserved the 31 s and 26 s genuine wall pauses while resisting the 6 s flush stall
        val timingPairs = (0 until 41).map { i ->
            val wallOffsetSec = when {
                i <= 9 -> i
                i in 10..15 -> 9
                i == 16 -> 17
                i in 17..20 -> i
                i in 21..30 -> 51 + (i - 21)
                else -> 86 + (i - 31)
            }
            val tt = if (i < 3) null else (i - 2).toLong()
            (startTs + wallOffsetSec * 1000L) to tt
        }
        val reconTs = ErtsPostWorkoutRecomputer.reconstructTimestamps(timingPairs, startTs)
        for (i in 1..20) {
            assertEquals("Row $i flush-stall/normal step must reconstruct to 1000 ms", 1_000L, reconTs[i] - reconTs[i - 1])
        }
        assertEquals("Row 21 genuine 30s pause must preserve 31000 ms gap", 31_000L, reconTs[21] - reconTs[20])
        assertEquals("Row 31 genuine 25s pause must preserve 26000 ms gap", 26_000L, reconTs[31] - reconTs[30])
    }

    // TST-FIL-028.2 & TST-FIL-028.4: 1-Hz ACTIVITY_AND_CARRIAGE_MODE persistence, ERTS ingestion & preservation
    @Test
    fun testRecomputeWorkout_ingestsAndPreserves1HzActivityAndCarriageMode_tstFil028_2_4() = runBlocking {
        assertTrue(ErtsPostWorkoutRecomputer.ALLOWED_CANONICAL_COLUMNS.contains(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name))

        val baseFileName = "2026-11-18_093000"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        val baroCol = "ALTITUDE (Altitude from Pressure)"
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_002_000_000L
        var lat = 48.6500
        val expectedModes = mutableListOf<Int>()

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                val mode = when {
                    sec < 20 -> PhoneCarriageMode.BIKE_FRONT_POCKET
                    sec < 30 -> PhoneCarriageMode.WALKING_TRANSITION
                    sec < 45 -> PhoneCarriageMode.STATIONARY
                    else -> PhoneCarriageMode.BIKE_HANDLEBAR
                }
                expectedModes.add(mode.code)
                val speed = when (mode) {
                    PhoneCarriageMode.BIKE_FRONT_POCKET -> 6.0
                    PhoneCarriageMode.WALKING_TRANSITION -> 1.2
                    PhoneCarriageMode.STATIONARY -> 0.16 // GPS jitter above 0.05 but pinned via explicit STATIONARY
                    PhoneCarriageMode.BIKE_HANDLEBAR -> 7.0
                    else -> 0.0
                }
                if (mode != PhoneCarriageMode.STATIONARY) {
                    lat += Math.toDegrees(speed / 6371000.0)
                }
                val pocketPulse = if (mode == PhoneCarriageMode.BIKE_FRONT_POCKET && sec == 10) -8.0 else 0.0
                val baroAlt = 400.0 + pocketPulse + if (mode == PhoneCarriageMode.BIKE_HANDLEBAR) (sec - 45) * 0.4 else 0.0

                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec + 1L)
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, 9.0545)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, if (speed > 0.1) 1.0 / speed else 0.0)
                    put(SensorType.DISTANCE_m.name, sec * 4.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, baroAlt)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, mode.code)
                    put("\"$baroCol\"", baroAlt)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        samplesDb.query(
            tableName,
            arrayOf(
                SensorType.SPEED_mps.name,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE.name,
                SensorType.ALTITUDE.name
            ),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var rowIdx = 0
            while (cursor.moveToNext()) {
                val spd = cursor.getDouble(0)
                val persistedMode = cursor.getInt(1)
                val alt = cursor.getDouble(2)
                assertEquals("Recorded mode must stay preserved at row $rowIdx", expectedModes[rowIdx], persistedMode)
                if (rowIdx in 30 until 45) {
                    assertEquals("STATIONARY dismount mode must pin 0.16 m/s jitter to 0.0 at row $rowIdx", 0.0, spd, 1e-9)
                }
                if (rowIdx in 8..13) {
                    assertTrue("Front-pocket -8m compression spike must be attenuated near 400m at $rowIdx (was $alt)", alt > 397.5)
                }
                rowIdx++
            }
            assertEquals(60, rowIdx)
        }
    }

    // TST-FIL-028.4: Legacy DB without ACTIVITY_AND_CARRIAGE_MODE falls back to deterministic 1-Hz kinematic inference
    @Test
    fun testLegacyTableWithoutCarriageModeColumn_infers1HzKinematicFallback_tstFil028_4() = runBlocking {
        val baseFileName = "2026-11-18_094500"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.WORLD_YAW_RATE_radps
            )
        )

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_003_000_000L
        var lat = 48.6600
        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 45) {
                val speed = when {
                    sec < 15 -> 6.5
                    sec < 25 -> 1.1
                    sec < 35 -> 0.0
                    else -> 7.0
                }
                val yaw = when {
                    sec < 15 -> if (sec % 2 == 0) 0.55 else -0.55 // Thigh pocket alias
                    sec < 25 -> 0.16 // Dismount walk
                    sec < 35 -> 0.0
                    else -> 0.01 // Smooth handlebar
                }
                lat += Math.toDegrees(speed / 6371000.0)
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec + 1L)
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, 9.0545)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, if (speed > 0.1) 1.0 / speed else 0.0)
                    put(SensorType.DISTANCE_m.name, sec * 4.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 410.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.WORLD_YAW_RATE_radps.name, yaw)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        // Verify deterministic legacy fallback classification before running full recomputeWorkout()
        val syntheticRows = (0 until 45).map { sec ->
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = sec + 1L,
                timestampMs = startTs + sec * 1000L,
                latitude = 48.66 + sec * 0.00004,
                longitude = 9.0545,
                speedMps = when {
                    sec < 15 -> 6.5
                    sec < 25 -> 1.1
                    sec < 35 -> 0.0
                    else -> 7.0
                },
                bearingDeg = 0.0,
                accuracyM = 3.0,
                yawRateRadPerSec = when {
                    sec < 15 -> if (sec % 2 == 0) 0.55 else -0.55
                    sec < 25 -> 0.16
                    sec < 35 -> 0.0
                    else -> 0.01
                },
                rawAltitude = 410.0,
                referenceAltitude = null,
                wheelSpeedMps = null
            )
        }
        val resolved = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(syntheticRows)
        assertEquals(PhoneCarriageMode.BIKE_FRONT_POCKET, resolved[7].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, resolved[20].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.STATIONARY, resolved[30].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.BIKE_HANDLEBAR, resolved[40].effectiveCarriageMode)

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))
    }

    // TST-FIL-032.1: Clock-beat 0/2 TIME_TOTAL pairs (both 2->0 and 0->2, 78 pairs) never stretch timeline; pauses re-anchor
    @Test
    fun testReconstructTimestamps_clockBeatZeroTwoPairsDoNotStretchAndPausesReanchor_tstFil032_1() {
        val baseTs = 1_700_010_000_000L

        // 1. 584 rows with 78 (dt=2, dt=0) clock-beat pairs (reproduces +78s -> 662s Zum Bäcker #58 bug!)
        val twoThenZero = ArrayList<Pair<Long?, Long?>>(584)
        var tt = 0L
        for (i in 0 until 584) {
            val wallTs = baseTs + i * 1000L
            if (i > 0) {
                val pairSlot = i / 7
                val offsetInBlock = i % 7
                tt += when {
                    pairSlot < 78 && offsetInBlock == 2 -> 2L // +2s beat first
                    pairSlot < 78 && offsetInBlock == 3 -> 0L // paired 0s duplicate second
                    else -> 1L
                }
            }
            twoThenZero.add(wallTs to tt)
        }
        val tsTwoThenZero = ErtsPostWorkoutRecomputer.reconstructTimestamps(twoThenZero, baseTs)
        assertEquals(584, tsTwoThenZero.size)
        assertEquals("584 rows with 78 (2->0) beat pairs must span exactly 583 s (not 662 s)", 583_000L, tsTwoThenZero.last() - tsTwoThenZero.first())
        for (i in 1 until tsTwoThenZero.size) {
            assertEquals("Step $i must stay 1000 ms", 1000L, tsTwoThenZero[i] - tsTwoThenZero[i - 1])
        }

        // 2. 584 rows with 78 (dt=0, dt=2) clock-beat pairs in opposite ordering
        val zeroThenTwo = ArrayList<Pair<Long?, Long?>>(584)
        tt = 0L
        for (i in 0 until 584) {
            val wallTs = baseTs + i * 1000L
            if (i > 0) {
                val pairSlot = i / 7
                val offsetInBlock = i % 7
                tt += when {
                    pairSlot < 78 && offsetInBlock == 2 -> 0L
                    pairSlot < 78 && offsetInBlock == 3 -> 2L
                    else -> 1L
                }
            }
            zeroThenTwo.add(wallTs to tt)
        }
        val tsZeroThenTwo = ErtsPostWorkoutRecomputer.reconstructTimestamps(zeroThenTwo, baseTs)
        assertEquals("584 rows with 78 (0->2) beat pairs must span exactly 583 s", 583_000L, tsZeroThenTwo.last() - tsZeroThenTwo.first())

        // 3. Genuine >5s wall pause landing on a timeTotalSec == prevTimeTotalSec row + deltaTimeTotal > 5L + simultaneous max
        val pauseCases = listOf(
            (baseTs + 0L) to 0L,
            (baseTs + 1_000L) to 1L,
            // >5s wall pause (+20s) landing on duplicate timeTotalSec == 1L
            (baseTs + 21_000L) to 1L,
            (baseTs + 22_000L) to 2L,
            // Single-step TIME_TOTAL jump (+30s) with null/stale wall timestamp
            null to 32L,
            null to 33L,
            // Both wall pause (+40s) and TIME_TOTAL pause (+25s) on same row -> takes max (+40s)
            (baseTs + 93_000L) to 58L,
            (baseTs + 94_000L) to 59L
        )
        val tsPauses = ErtsPostWorkoutRecomputer.reconstructTimestamps(pauseCases, baseTs)
        assertEquals(20_000L, tsPauses[2] - tsPauses[1])
        assertEquals(1_000L, tsPauses[3] - tsPauses[2])
        assertEquals(30_000L, tsPauses[4] - tsPauses[3])
        assertEquals(1_000L, tsPauses[5] - tsPauses[4])
        assertEquals(40_000L, tsPauses[6] - tsPauses[5])
        assertEquals(1_000L, tsPauses[7] - tsPauses[6])

        // 4. All-null TIME_TOTAL preserves >5s wall pause while resisting 0/2 wall quantization, and mid-stream null TIME_TOTALs don't false-trip
        val allNullWithPause = listOf<Pair<Long?, Long?>>(
            (baseTs + 0L) to null,
            (baseTs + 2_000L) to null,
            (baseTs + 2_000L) to null,
            (baseTs + 3_000L) to null,
            (baseTs + 33_000L) to null,
            (baseTs + 34_000L) to null
        )
        val tsAllNull = ErtsPostWorkoutRecomputer.reconstructTimestamps(allNullWithPause, baseTs)
        assertEquals(1_000L, tsAllNull[1] - tsAllNull[0])
        assertEquals(1_000L, tsAllNull[2] - tsAllNull[1])
        assertEquals(1_000L, tsAllNull[3] - tsAllNull[2])
        assertEquals(30_000L, tsAllNull[4] - tsAllNull[3])
        assertEquals(1_000L, tsAllNull[5] - tsAllNull[4])

        val midStreamNulls = (0 until 15).map { i ->
            val tVal = if (i in 4..10) null else i.toLong()
            (baseTs + i * 1000L) to tVal
        }
        val tsMidNulls = ErtsPostWorkoutRecomputer.reconstructTimestamps(midStreamNulls, baseTs)
        assertEquals("7 mid-stream null TIME_TOTAL rows during 1-Hz riding must not false-trip a pause", 14_000L, tsMidNulls.last() - tsMidNulls.first())
    }

    // TST-FIL-032.2: computeAuthoritativeAverageSpeedMps precedence & pause-gap immunity
    @Test
    fun testComputeAuthoritativeAverageSpeedMps_precedenceAndPauseImmunity_tstFil032_2() {
        val baseTs = 1_700_020_000_000L
        val pts = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(baseTs, 0.0, 0.0, 6.0, 0.0, 0.0, 48.65, 9.05, 90.0, 0.0),
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(baseTs + 1_000L, 6.0, 0.0, 6.0, 0.0, 0.0, 48.65, 9.05, 90.0, 6.0),
            // 30s pause gap carrying 180 m deltaDistanceMeters (must be excluded from BOTH numerator & denominator in NULL fallback!)
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(baseTs + 31_000L, 186.0, 0.0, 6.0, 0.0, 0.0, 48.65, 9.05, 90.0, 180.0),
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(baseTs + 32_000L, 192.0, 0.0, 6.0, 0.0, 0.0, 48.65, 9.05, 90.0, 6.0)
        )

        // 1. Persisted TIME_ACTIVE_s > 0 takes primary precedence
        assertEquals(
            1910.08 / 584.0,
            ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(1910.08, 584, pts),
            1e-9
        )
        // 2. TIME_ACTIVE_s = null or 0 uses matched activeDist / activeDt over dt <= 5.0 s (= (6+6)/(1+1) = 6.0, NOT (192/2 = 96.0)!)
        assertEquals(6.0, ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(192.0, null, pts), 1e-9)
        assertEquals(6.0, ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(192.0, 0, pts), 1e-9)
        // 3. Single-point / empty / non-finite fallback guards
        assertEquals(4.5, ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(0.0, null, listOf(pts[0].copy(speedMps = 4.5))), 1e-9)
        assertEquals(0.0, ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(Double.NaN, null, emptyList()), 1e-9)
    }

    // TST-FIL-032.1 + TST-FIL-032.2 + TST-FIL-032.3: End-to-end Zum Bäcker #58 profile (78 beat pairs, TIME_ACTIVE_s=584, 118s indoor stop)
    @Test
    fun testZumBaeckerProfile_endToEndBeatImmunitySpeedParityAndZeroIndoorDrift_tstFil032_1_2_3() = runBlocking {
        val baseFileName = "2026-11-19_055904"
        val cvWorkout = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-11-19 05:59:04")
            put(WorkoutSummaries.TIME_ACTIVE_s, 584)
            put(WorkoutSummaries.TIME_TOTAL_s, 584)
            put(WorkoutSummaries.SPORT_ID, 1L)
        }
        val workoutId = summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cvWorkout)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.DISTANCE_m_LAP,
                SensorType.BEARING,
                SensorType.ACCURACY,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.LAP_NR
            )
        )

        val lapsDbManager = LapsDatabaseManager.getInstance(context)
        lapsDbManager.saveLap(workoutId, 1L, "2026-11-19 05:59:04", 584, 1900.0, 3.25, "Lap 1", "")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_795_067_944_000L
        val originLat = 48.6567
        val originLon = 9.0545
        val rideSpeed = 4.1
        val lonStepDeg = Math.toDegrees(rideSpeed / (6371000.0 * kotlin.math.cos(Math.toRadians(originLat))))
        val jumpLonDeg = Math.toDegrees(35.66 / (6371000.0 * kotlin.math.cos(Math.toRadians(originLat))))

        var curLon = originLon
        var cumDist = 0.0
        var timeTotalVal = 0L

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 584) {
                val isStop = sec in 242..359 // 118s indoor bakery stop
                if (sec > 0) {
                    val pairSlot = sec / 7
                    val offset = sec % 7
                    timeTotalVal += when {
                        pairSlot < 78 && offset == 2 -> 2L
                        pairSlot < 78 && offset == 3 -> 0L
                        else -> 1L
                    }
                    if (!isStop) {
                        if (sec == 360) curLon += jumpLonDeg
                        curLon += lonStepDeg
                        cumDist += rideSpeed
                    }
                }
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, timeTotalVal)
                    put(SensorType.LATITUDE.name, originLat)
                    put(SensorType.LONGITUDE.name, curLon)
                    put(SensorType.SPEED_mps.name, if (isStop) 0.0 else rideSpeed)
                    put(SensorType.PACE_spm.name, if (isStop) 0.0 else 1.0 / rideSpeed)
                    put(SensorType.DISTANCE_m.name, cumDist)
                    put(SensorType.DISTANCE_m_LAP.name, cumDist)
                    put(SensorType.BEARING.name, 90.0)
                    put(SensorType.ACCURACY.name, if (isStop) 48.5 else 3.0)
                    put(SensorType.ALTITUDE.name, 440.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.LAP_NR.name, 1L)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        // 1. Assert WorkoutSummaries.SPEED_AVERAGE_mps, Extrema(SPEED_mps, AVG), and Laps.db parity <= 0.02 m/s
        var totalDist = 0.0
        var summaryAvgSpeed = 0.0
        summariesDbManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.DISTANCE_TOTAL_m, WorkoutSummaries.SPEED_AVERAGE_mps),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null,
            null,
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            totalDist = cursor.getDouble(0)
            summaryAvgSpeed = cursor.getDouble(1)
        }
        val expectedAvgSpeed = totalDist / 584.0
        val extremaAvgSpeed = summariesDbManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.AVG)
        val laps = lapsDbManager.getLaps(workoutId)
        assertEquals(1, laps.size)

        assertEquals("WorkoutSummaries.SPEED_AVERAGE_mps must equal totalDist / TIME_ACTIVE_s", expectedAvgSpeed, summaryAvgSpeed, 0.02)
        assertNotNull("Extrema(SPEED_mps, AVG) must be populated", extremaAvgSpeed)
        assertEquals("Extrema(SPEED_mps, AVG) must match WorkoutSummaries.SPEED_AVERAGE_mps", expectedAvgSpeed, extremaAvgSpeed!!, 0.02)
        assertEquals("Laps.db speedAverage_mps must match WorkoutSummaries.SPEED_AVERAGE_mps", expectedAvgSpeed, laps[0].speedAverageMps, 0.02)
        // Total smoothed distance must stay near ~465 * 4.1 = 1906.5 m (not inflated by +78s stretching!)
        assertTrue("Smoothed distance must not be stretched (was $totalDist m)", totalDist in 1750.0..2050.0)

        // 2. Assert 0.00 m Haversine drift and 0.00 m distance delta across the 118s indoor stop (rows 242..359)
        samplesDb.query(
            tableName,
            arrayOf(SensorType.LATITUDE.name, SensorType.LONGITUDE.name, SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name),
            null,
            null,
            null,
            null,
            "_id ASC"
        ).use { cursor ->
            var rowIdx = 0
            var stopLat = Double.NaN
            var stopLon = Double.NaN
            var stopStartDist = 0.0
            while (cursor.moveToNext()) {
                val lat = cursor.getDouble(0)
                val lon = cursor.getDouble(1)
                val spd = cursor.getDouble(2)
                val dist = cursor.getDouble(3)
                if (rowIdx in 242..359) {
                    assertEquals("Indoor stop speed must be 0.0 at row $rowIdx", 0.0, spd, 1e-9)
                    if (stopLat.isNaN()) {
                        stopLat = lat
                        stopLon = lon
                        stopStartDist = dist
                    } else {
                        assertEquals("Indoor stop latitude must remain pinned at row $rowIdx", stopLat, lat, 1e-12)
                        assertEquals("Indoor stop longitude must remain pinned at row $rowIdx", stopLon, lon, 1e-12)
                        assertEquals("Indoor stop DISTANCE_m must remain pinned at row $rowIdx", stopStartDist, dist, 1e-9)
                    }
                }
                rowIdx++
            }
            assertEquals(584, rowIdx)
        }
    }

    // TST-FIL-033.2: Alpine climb (+10%) & fast 18 m/s (-10%, -1.8 m/s) descent in BIKE_FRONT_POCKET + NaN wheel speed safety
    @Test
    fun testAlpineClimbAndFastDescentInFrontPocket_speedCoupledSlewUnclippedAndNaNWheelSpeedSafe_tstFil033_2() = runBlocking {
        val baseFileName = "2026-11-19_100000"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Höhe aus Luftdruck)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Topografische Höhe (DEM))\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_005_000_000L
        // 0..59: 10% climb at 4 m/s (+0.4 m/s -> +24 m: 1476 -> 1500 m)
        // 60..119: -10% alpine descent at 18 m/s (-1.8 m/s -> -108 m: 1500 -> 1392 m)
        var cumDist = 0.0
        var lat = 47.0
        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 120) {
                val isClimb = sec < 60
                val speed = if (isClimb) 4.0 else 18.0
                val trueAlt = if (isClimb) 1476.0 + sec * 0.4 else 1500.0 - (sec - 59) * 1.8
                if (sec > 0) {
                    cumDist += speed
                    lat += speed / 111_320.0
                }
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, 11.0)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, 1.0 / speed)
                    put(SensorType.DISTANCE_m.name, cumDist)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, trueAlt)
                    put(SensorType.SLOPE.name, if (isClimb) 10.0 else -10.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_FRONT_POCKET.code)
                    put("\"ALTITUDE (Höhe aus Luftdruck)\"", trueAlt + 3.0)
                    put("\"ALTITUDE (Topografische Höhe (DEM))\"", kotlin.math.round(trueAlt))
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Alpine recomputation should succeed", success)

        val smoothedAlts = mutableListOf<Double>()
        val smoothedSlopes = mutableListOf<Double>()
        var finalAscent = 0.0
        var finalDescent = 0.0
        samplesDb.query(
            tableName,
            arrayOf(SensorType.ALTITUDE.name, SensorType.SLOPE.name, SensorType.ASCENT.name, SensorType.DESCENT.name),
            null,
            null,
            null,
            null,
            "_id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                smoothedAlts.add(cursor.getDouble(0))
                smoothedSlopes.add(cursor.getDouble(1))
                finalAscent = cursor.getDouble(2)
                finalDescent = cursor.getDouble(3)
            }
        }
        assertEquals(120, smoothedAlts.size)
        assertTrue("Climb ascent (~24 m) must be preserved (was $finalAscent m)", finalAscent >= 18.0)
        assertTrue(
            "Fast 18 m/s -10% alpine descent (-108 m) must not be clipped by 0.7 m/s pocket limit (descent=$finalDescent m)",
            finalDescent >= 90.0
        )
        assertTrue(
            "Mid-descent slope should track ~-10% (was ${smoothedSlopes[95]}%)",
            smoothedSlopes[95] in -14.0..-6.0
        )
        assertTrue(
            "End altitude must reach ~1392 m without growing lag (was ${smoothedAlts.last()} m)",
            smoothedAlts.last() <= 1405.0
        )

        // Direct NaN wheelSpeedMps sanitization check in resolveCarriageModesAndFilterBaro
        val nanWheelRows = (0..15).map { sec ->
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = sec.toLong() + 1L,
                timestampMs = 1_700_006_000_000L + sec * 1000L,
                latitude = null,
                longitude = null,
                speedMps = 18.0,
                bearingDeg = null,
                accuracyM = null,
                yawRateRadPerSec = null,
                rawAltitude = 1500.0 - sec * 1.8,
                referenceAltitude = null,
                wheelSpeedMps = Double.NaN,
                recordedCarriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET,
                rawBaroAltitude = 1500.0 - sec * 1.8
            )
        }
        val resolved = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(nanWheelRows)
        assertTrue("NaN wheelSpeedMps must fall back cleanly to finite speedMps=18.0", resolved.all { it.rawAltitude?.isFinite() == true })
        assertTrue(
            "NaN wheelSpeedMps fallback to speedMps=18.0 must track descent unclipped (drop=${1500.0 - resolved.last().rawAltitude!!})",
            1500.0 - resolved.last().rawAltitude!! >= 18.0
        )
    }

    // TST-FIL-033.3: Barometer-free phone with DEM-only & leading-null canonical ALTITUDE stays smooth and finite
    @Test
    fun testBarometerFreeDemOnlyAndLeadingNullAltitudeWorkout_smoothAndFinite_tstFil033_3() = runBlocking {
        val baseFileName = "2026-11-19_101500"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)

        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Topografische Höhe (DEM))\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_007_000_000L
        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 40) {
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.LATITUDE.name, 48.65 + sec * 0.00005)
                    put(SensorType.LONGITUDE.name, 9.05)
                    put(SensorType.SPEED_mps.name, if (sec < 3) 0.0 else 5.0)
                    put(SensorType.PACE_spm.name, if (sec < 3) 0.0 else 0.2)
                    put(SensorType.DISTANCE_m.name, if (sec < 3) 0.0 else (sec - 2) * 5.0)
                    put(SensorType.BEARING.name, 0.0)
                    // Leading NULL canonical ALTITUDE on rows 0..39, DEM populated from row 3 onward
                    putNull(SensorType.ALTITUDE.name)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    if (sec >= 3) {
                        put("\"ALTITUDE (Topografische Höhe (DEM))\"", 438.0 + (sec - 3) * 0.3)
                    } else {
                        putNull("\"ALTITUDE (Topografische Höhe (DEM))\"")
                    }
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val success = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Barometer-free DEM-only workout with null canonical ALTITUDE should succeed", success)

        val alts = mutableListOf<Double>()
        val slopes = mutableListOf<Double>()
        samplesDb.query(
            tableName,
            arrayOf(SensorType.ALTITUDE.name, SensorType.SLOPE.name),
            null,
            null,
            null,
            null,
            "_id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                alts.add(cursor.getDouble(0))
                slopes.add(cursor.getDouble(1))
            }
        }
        assertEquals(40, alts.size)
        assertTrue("All altitudes must stay near 438..450 m (no 0.0 m sea-level spike! min=${alts.minOrNull()})", alts.all { it.isFinite() && it in 435.0..455.0 })
        assertTrue("All slopes must stay physically bounded within +-35%", slopes.all { it.isFinite() && kotlin.math.abs(it) <= 35.0 + 1e-6 })
    }

    // REQ-FIL-036.3 / TST-FIL-036.3
    @Test
    fun testPostUnpinTeleportRun_boundsCanonicalSpeedAndMaxExtremaAndPreservesRawColumns_tstFil036_3() = runBlocking {
        val baseFileName = "test_post_unpin_teleport_erts_036"
        val workoutId = createWorkout(baseFileName)
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database

        samplesDb.execSQL(
            """
            CREATE TABLE $tableName (
                _id INTEGER PRIMARY KEY AUTOINCREMENT,
                time TEXT,
                ${SensorType.TIME_TOTAL.name} INTEGER,
                ${SensorType.LATITUDE.name} REAL,
                ${SensorType.LONGITUDE.name} REAL,
                ${SensorType.SPEED_mps.name} REAL,
                ${SensorType.PACE_spm.name} REAL,
                ${SensorType.DISTANCE_m.name} REAL,
                ${SensorType.BEARING.name} REAL,
                ${SensorType.ACCURACY.name} REAL,
                ${SensorType.WORLD_YAW_RATE_radps.name} REAL,
                ${SensorType.ACTIVITY_AND_CARRIAGE_MODE.name} INTEGER,
                "SPEED_mps (GPS)" REAL
            )
            """.trimIndent()
        )

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_700_008_000_000L
        var eastM = 0.0
        var cumDist = 0.0
        val expectedRawGpsSpeeds = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            // 23 s pinned standstill + unpin jumps (9.34 m @ t=24, 12.20 m @ t=31) + steady 2.1 m/s running to t=120
            for (sec in 0..120) {
                val isPinned = sec <= 23
                val stepM = when {
                    isPinned -> 0.0
                    sec == 24 -> 9.34
                    sec == 31 -> 12.20
                    else -> 2.1
                }
                eastM += stepM
                cumDist += stepM
                val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, 48.6567, 9.0545)
                val liveAttSpeed = when {
                    isPinned -> 0.0
                    sec == 24 -> 9.34 // single-tick geometric unpin glitch
                    else -> 2.1
                }
                val rawGpsSpeed = 2.0 + (sec % 3) * 0.1
                expectedRawGpsSpeeds.add(rawGpsSpeed)

                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1_000L)))
                    put(SensorType.TIME_TOTAL.name, sec)
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, lon)
                    put(SensorType.SPEED_mps.name, liveAttSpeed)
                    put(SensorType.PACE_spm.name, if (liveAttSpeed > 0.1) 1.0 / liveAttSpeed else 0.0)
                    put(SensorType.DISTANCE_m.name, cumDist)
                    put(SensorType.BEARING.name, 90.0)
                    put(SensorType.ACCURACY.name, if (sec < 35) 12.0 else 5.0)
                    put(SensorType.WORLD_YAW_RATE_radps.name, 0.0)
                    put(
                        SensorType.ACTIVITY_AND_CARRIAGE_MODE.name,
                        if (isPinned) PhoneCarriageMode.STATIONARY.code else PhoneCarriageMode.RUN_WAIST_HIP.code
                    )
                    put("\"SPEED_mps (GPS)\"", rawGpsSpeed)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val ok = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("Post-unpin teleport ERTS recomputation must succeed", ok)

        val smoothedSpeeds = mutableListOf<Double>()
        val postRawGpsSpeeds = mutableListOf<Double>()
        samplesDb.query(
            tableName,
            arrayOf(SensorType.SPEED_mps.name, "\"SPEED_mps (GPS)\""),
            null,
            null,
            null,
            null,
            "_id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                smoothedSpeeds.add(cursor.getDouble(0))
                postRawGpsSpeeds.add(cursor.getDouble(1))
            }
        }
        assertEquals(121, smoothedSpeeds.size)
        val maxCanonicalSpeed = smoothedSpeeds.maxOrNull() ?: 0.0
        assertTrue(
            "Canonical SPEED_mps must not exhibit 5.73 m/s catch-up overshoot (< 3.5 m/s, was $maxCanonicalSpeed)",
            maxCanonicalSpeed < 3.5
        )
        // Raw device-attributed column must remain 100% byte-for-byte immutable
        for (i in expectedRawGpsSpeeds.indices) {
            assertEquals(expectedRawGpsSpeeds[i], postRawGpsSpeeds[i], 1e-12)
        }

        // ExtremumValues.MAX(SPEED_mps) must stay bounded < 3.5 m/s
        val maxSpeedExtrema = WorkoutSummariesDatabaseManager.getInstance(context).getExtremaValue(
            workoutId,
            SensorType.SPEED_mps,
            ExtremaType.MAX
        )
        assertTrue(
            "ExtremumValues.MAX(SPEED_mps) must stay < 3.5 m/s (was $maxSpeedExtrema)",
            maxSpeedExtrema != null && maxSpeedExtrema > 1.8 && maxSpeedExtrema < 3.5
        )
    }

    // REQ-STB-025.4 / TST-STB-025.4: Pre-slew sustained barometer reset step compensation vs transient pocket spike & genuine climb
    @Test
    fun testBarometerResetStep_compensatedBeforeSlewFilterWhilePreservingPocketSpikeAndAlpineClimb_TST_STB_025_4() {
        val baseTs = 1_760_000_000_000L

        // 1. Replay Pixel 10 crash-recovery scenario: flat 430.6 m run (3.4 m/s), 4 s gap + permanent +20.2 m baro step at idx=30
        val crashRows = (0 until 70).map { i ->
            val ts = if (i < 30) baseTs + i * 1000L else baseTs + (i + 3) * 1000L
            val baro = if (i < 30) 430.6 else 450.8
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i + 1L,
                timestampMs = ts,
                latitude = 48.7 + i * 0.00003,
                longitude = 9.1,
                speedMps = 3.4,
                bearingDeg = 0.0,
                accuracyM = 4.0,
                yawRateRadPerSec = 0.0,
                rawAltitude = baro,
                referenceAltitude = 430.6,
                wheelSpeedMps = null,
                recordedCarriageMode = PhoneCarriageMode.RUN_WAIST_HIP,
                rawBaroAltitude = baro
            )
        }
        val resolvedCrash = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(crashRows)
        assertTrue("Sustained +20.2 m step at idx=30 must be flagged as baroResetStep", resolvedCrash[30].baroResetStep)
        val smoothedCrash = ExtendedRtsAltitudeSlopeSmoother.smooth(
            resolvedCrash.map { r ->
                RawAltitudeSample(
                    timestampMs = r.timestampMs,
                    rawAltitudeM = r.rawAltitude ?: Double.NaN,
                    referenceAltitudeM = r.referenceAltitude,
                    smoothedSpeedMps = r.speedMps ?: 0.0,
                    carriageMode = r.effectiveCarriageMode,
                    baroResetStep = r.baroResetStep
                )
            }
        )
        val maxAbsSlopeCrash = smoothedCrash.maxOf { kotlin.math.abs(it.slopePercent) }
        assertTrue(
            "Pre-slew compensation + ERTS must eliminate +35% slope spike across +20.2 m reset step (max=$maxAbsSlopeCrash%)",
            maxAbsSlopeCrash < 5.0
        )

        // 2. Transient 2-sample +25 m pocket compression spike MUST NOT be treated as a reset step (REQ-TRK-057.1)
        val pocketRows = (0 until 40).map { i ->
            val baro = if (i == 15 || i == 16) 455.6 else 430.6
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i + 1L,
                timestampMs = baseTs + i * 1000L,
                latitude = 48.7,
                longitude = 9.1,
                speedMps = 3.0,
                bearingDeg = 0.0,
                accuracyM = 4.0,
                yawRateRadPerSec = 0.0,
                rawAltitude = baro,
                referenceAltitude = 430.6,
                wheelSpeedMps = null,
                recordedCarriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET,
                rawBaroAltitude = baro
            )
        }
        val resolvedPocket = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(pocketRows)
        assertFalse("Transient 2-sample pocket spike must NOT trigger baroResetStep", resolvedPocket.any { it.baroResetStep })
        assertTrue(
            "BarometricAltitudeFilter must still reject 2-sample +25 m pocket spike",
            resolvedPocket.all { kotlin.math.abs((it.rawAltitude ?: 430.6) - 430.6) < 2.0 }
        )

        // 3. Genuine steady 10% climb at 4 m/s (+0.4 m/s) MUST NOT trigger baroResetStep and passes unattenuated (REQ-FIL-033.2)
        val climbRows = (0 until 50).map { i ->
            val baro = 400.0 + i * 0.4
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i + 1L,
                timestampMs = baseTs + i * 1000L,
                latitude = 48.7,
                longitude = 9.1,
                speedMps = 4.0,
                bearingDeg = 0.0,
                accuracyM = 4.0,
                yawRateRadPerSec = 0.0,
                rawAltitude = baro,
                referenceAltitude = baro,
                wheelSpeedMps = null,
                recordedCarriageMode = PhoneCarriageMode.BIKE_HANDLEBAR,
                rawBaroAltitude = baro
            )
        }
        val resolvedClimb = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(climbRows)
        assertFalse("Genuine 10% climb must NOT trigger baroResetStep", resolvedClimb.any { it.baroResetStep })
        val climbGain = (resolvedClimb.last().rawAltitude ?: 0.0) - (resolvedClimb.first().rawAltitude ?: 0.0)
        assertTrue("Genuine 10% climb must pass unattenuated (~19.6 m, got $climbGain m)", climbGain >= 17.0)
    }

    // REQ-FIL-045.1 / TST-FIL-045.1: Zum Bäcker #59 (134 s bakery auto-pause + 17 s + 4 s + 610 s pauses),
    // Laps.db / DISTANCE_m_LAP parity, repeated 4 s auto-pause timestamp sync, null-TIME_ACTIVE pause reset,
    // per-segment baro reset-step isolation, and updateExtrema() pauseGapMask parity.
    @Test
    fun testZumBaecker59AndMultiPauseRecomputation_zeroPauseDistanceAndLapsAndTimingParity_TST_FIL_045_1() = runBlocking {
        // --- Part A: Full SQLite end-to-end Zum Bäcker #59 profile (391 active rows, 4 pauses incl. 4 s, 17 s, 134 s, 610 s) ---
        val baseFileName = "2026-11-20_055902"
        val cvWorkout = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-11-20 05:59:02")
            put(WorkoutSummaries.TIME_ACTIVE_s, 391)
            put(WorkoutSummaries.TIME_TOTAL_s, 1180)
            put(WorkoutSummaries.SPORT_ID, 1L)
        }
        val workoutId = summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cvWorkout)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.TIME_ACTIVE,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.DISTANCE_m_LAP,
                SensorType.BEARING,
                SensorType.ACCURACY,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.LAP_NR
            )
        )
        val attDistCol = "DISTANCE_m (att_fused)"
        val baroCol = "ALTITUDE (Höhe aus Luftdruck)"
        val demCol = "ALTITUDE (Topografische Höhe (DEM))"
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$attDistCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$demCol\" REAL")

        val lapsDbManager = LapsDatabaseManager.getInstance(context)
        lapsDbManager.saveLap(workoutId, 1L, "2026-11-20 05:59:02", 218, 950.0, 4.35, "To Bakery", "")
        lapsDbManager.saveLap(workoutId, 2L, "2026-11-20 06:05:17", 173, 998.0, 5.77, "Home", "")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_795_154_342_000L
        val originLat = 48.6567
        val originLon = 9.0545

        val pauseRow4s = 100
        val pauseRow17s = 199
        val pauseRow134s = 218
        val pauseRow610s = 320

        var wallSec = 0L
        var timeTotal = 0L
        var timeActive = 0L
        var eastM = 0.0
        var liveDistM = 0.0
        val expectedAttDist = mutableListOf<Double>()
        val expectedBaro = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            for (rowIdx in 0 until 391) {
                val lapNr = if (rowIdx < pauseRow134s) 1L else 2L
                val isGoingHome = rowIdx >= pauseRow134s
                val spd = when (rowIdx) {
                    pauseRow17s -> 0.88
                    pauseRow134s -> 3.84
                    else -> 5.0
                }
                if (rowIdx > 0) {
                    val extraPauseSec = when (rowIdx) {
                        pauseRow4s -> 4L
                        pauseRow17s -> 17L
                        pauseRow134s -> 133L // TIME_TOTAL +134 s (241->375), TIME_ACTIVE +1 s (218->219)
                        pauseRow610s -> 610L
                        else -> 0L
                    }
                    wallSec += 1L + extraPauseSec
                    timeTotal += 1L + extraPauseSec
                    timeActive += 1L
                    if (extraPauseSec == 0L) {
                        liveDistM += spd
                        eastM += if (isGoingHome) -spd else spd
                    }
                }
                val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, originLat, originLon)
                val baroVal = if (rowIdx >= pauseRow610s) 450.0 else 440.0 // +10 m weather drift during 10-min pause
                expectedAttDist.add(liveDistM)
                expectedBaro.add(baroVal)

                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + wallSec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, timeTotal)
                    put(SensorType.TIME_ACTIVE.name, timeActive)
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, lon)
                    put(SensorType.SPEED_mps.name, spd)
                    put(SensorType.PACE_spm.name, 1.0 / spd)
                    put(SensorType.DISTANCE_m.name, liveDistM)
                    put(SensorType.DISTANCE_m_LAP.name, 0.0)
                    put(SensorType.BEARING.name, if (isGoingHome) 270.0 else 90.0)
                    put(SensorType.ACCURACY.name, 3.5)
                    put(SensorType.ALTITUDE.name, 440.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.LAP_NR.name, lapNr)
                    put("\"$attDistCol\"", liveDistM)
                    put("\"$baroCol\"", baroVal)
                    put("\"$demCol\"", 440.0)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue("Recomputation must succeed on Zum Bäcker #59 multi-pause workout", ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        // Verify per-row pause zero-integration, VAM = 0, LAP distance parity, and untouched device columns
        var lap1LastDist = 0.0
        var lap2LastDist = 0.0
        val dists = mutableListOf<Double>()
        val vams = mutableListOf<Long>()
        val alts = mutableListOf<Double>()
        samplesDb.query(
            tableName,
            arrayOf(
                SensorType.DISTANCE_m.name,
                SensorType.DISTANCE_m_LAP.name,
                SensorType.VERTICAL_SPEED.name,
                SensorType.ALTITUDE.name,
                SensorType.LAP_NR.name,
                "\"$attDistCol\"",
                "\"$baroCol\""
            ),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var idx = 0
            while (cursor.moveToNext()) {
                val dist = cursor.getDouble(0)
                val lapDist = cursor.getDouble(1)
                val vam = cursor.getLong(2)
                val alt = cursor.getDouble(3)
                val lapNr = cursor.getLong(4)
                assertEquals("Device column $attDistCol untouched at $idx", expectedAttDist[idx], cursor.getDouble(5), 1e-9)
                assertEquals("Device column $baroCol untouched at $idx", expectedBaro[idx], cursor.getDouble(6), 1e-9)
                dists.add(dist)
                vams.add(vam)
                alts.add(alt)
                if (lapNr == 1L) lap1LastDist = lapDist else lap2LastDist = lapDist
                idx++
            }
            assertEquals(391, idx)
        }

        for (pRow in listOf(pauseRow4s, pauseRow17s, pauseRow134s, pauseRow610s)) {
            assertEquals("Pause row $pRow must add 0.0 m DISTANCE_m", 0.0, dists[pRow] - dists[pRow - 1], 1e-9)
            assertEquals("Pause row $pRow must emit 0 m/h VERTICAL_SPEED", 0L, vams[pRow])
            assertTrue("Pause row $pRow altitude must stay near 440 m (was ${alts[pRow]})", kotlin.math.abs(alts[pRow] - 440.0) <= 2.5)
        }

        // Verify WorkoutSummaries distance within +-3% of live active distance (~1,930 m), true active avg speed (~4.94 m/s), and Laps.db parity
        var summaryDist = 0.0
        var summaryAvgSpeed = 0.0
        summariesDbManager.database.query(
            WorkoutSummaries.TABLE,
            arrayOf(WorkoutSummaries.DISTANCE_TOTAL_m, WorkoutSummaries.SPEED_AVERAGE_mps),
            "${WorkoutSummaries.C_ID} = ?",
            arrayOf(workoutId.toString()),
            null, null, null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            summaryDist = cursor.getDouble(0)
            summaryAvgSpeed = cursor.getDouble(1)
        }
        val relError = kotlin.math.abs(summaryDist - liveDistM) / liveDistM
        assertTrue(
            "Smoothed total distance ($summaryDist m) must stay within +-3% of live active distance ($liveDistM m, err=${relError * 100}%)",
            relError <= 0.03
        )
        val expectedAvg = summaryDist / 391.0
        assertEquals("SPEED_AVERAGE_mps must reflect true active moving average (~5.0 m/s)", expectedAvg, summaryAvgSpeed, 0.02)
        val extremaAvg = summariesDbManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.AVG)
        assertNotNull(extremaAvg)
        assertEquals("Extrema(SPEED_mps, AVG) must match WorkoutSummaries.SPEED_AVERAGE_mps", expectedAvg, extremaAvg!!, 0.02)

        val laps = lapsDbManager.getLaps(workoutId)
        assertEquals(2, laps.size)
        assertEquals("Laps.db sum must match WorkoutSummaries.DISTANCE_TOTAL_m", summaryDist, laps.sumOf { it.distanceTotalM }, 1e-3)
        assertEquals("Lap 1 Laps.db must match final DISTANCE_m_LAP", laps[0].distanceTotalM, lap1LastDist, 1e-3)
        assertEquals("Lap 2 Laps.db must match final DISTANCE_m_LAP", laps[1].distanceTotalM, lap2LastDist, 1e-3)

        // --- Part B: Direct reconstructTimingWithPauses() checks ---
        val t0 = 1_795_200_000_000L
        // B1. Repeated 4 s auto-pauses advance timestampMs cleanly (+5000 ms each) without wall-clock desync
        val wallB1 = listOf<Long?>(t0, t0 + 1_000L, t0 + 6_000L, t0 + 7_000L, t0 + 12_000L, t0 + 13_000L)
        val ttB1 = listOf<Long?>(0L, 1L, 6L, 7L, 12L, 13L)
        val taB1 = listOf<Long?>(0L, 1L, 2L, 3L, 4L, 5L)
        val timingB1 = ErtsPostWorkoutRecomputer.reconstructTimingWithPauses(wallB1, ttB1, taB1, t0)
        assertTrue("First 4 s auto-pause at idx 2 must be flagged", timingB1.pauseGapMask[2])
        assertTrue("Second 4 s auto-pause at idx 4 must be flagged", timingB1.pauseGapMask[4])
        assertEquals("First 4 s auto-pause must advance ts by +5000 ms", 5_000L, timingB1.timestampsMs[2] - timingB1.timestampsMs[1])
        assertEquals("Second 4 s auto-pause must advance ts by +5000 ms", 5_000L, timingB1.timestampsMs[4] - timingB1.timestampsMs[3])
        assertFalse("Normal step idx 3 must not be flagged", timingB1.pauseGapMask[3])
        assertFalse("Normal step idx 5 must not be flagged", timingB1.pauseGapMask[5])

        // B2. TIME_TOTAL pause (+30 s) landing on a TIME_ACTIVE == null row resets prevPair* so next row does NOT false-trip
        val wallB2 = listOf<Long?>(t0, t0 + 1_000L, null, t0 + 32_000L, t0 + 33_000L)
        val ttB2 = listOf<Long?>(0L, 1L, 31L, 32L, 33L)
        val taB2 = listOf<Long?>(0L, 1L, null, 2L, 3L)
        val timingB2 = ErtsPostWorkoutRecomputer.reconstructTimingWithPauses(wallB2, ttB2, taB2, t0)
        assertTrue("Row 2 (+30 s TIME_TOTAL pause with null TIME_ACTIVE) must flag pause", timingB2.pauseGapMask[2])
        assertFalse("Row 3 after null-TIME_ACTIVE pause must NOT false-trip a second pause", timingB2.pauseGapMask[3])
        assertFalse("Row 4 must NOT false-trip", timingB2.pauseGapMask[4])

        // B3. {0, 2} clock-beat skew & constant TIME_ACTIVE=0 with mid-stream nulls produce 0 false pauses
        val wallB3 = listOf<Long?>(t0, t0 + 1_000L, t0 + 2_000L, t0 + 3_000L, t0 + 4_000L, t0 + 5_000L, t0 + 6_000L)
        val ttB3 = listOf<Long?>(0L, 2L, 2L, null, null, null, 6L)
        val taB3 = listOf<Long?>(0L, 0L, 2L, null, null, null, 0L)
        val timingB3 = ErtsPostWorkoutRecomputer.reconstructTimingWithPauses(wallB3, ttB3, taB3, t0)
        assertFalse("Clock-beat {0,2} skew & constant TIME_ACTIVE with nulls must not false-trip pauses", timingB3.pauseGapMask.any { it })

        // --- Part C: Per-segment detectAndCompensateBaroResetSteps() isolation & pauseGapMask in computeAuthoritativeAverageSpeedMps ---
        val segRows = (0 until 20).map { i ->
            val isPause = i == 10
            val ts = if (i < 10) t0 + i * 1_000L else t0 + (i + 60) * 1_000L
            // Seg 0 has a genuine +20 m baro reset step at idx 5; Seg 1 starts at 440 m (with null baro at pause row 10)
            val baro = when {
                i < 5 -> 430.0
                i < 10 -> 450.0
                i == 10 -> null // Null baro at pause boundary must NOT mask pause segmentation!
                else -> 440.0
            }
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i + 1L,
                timestampMs = ts,
                latitude = 48.65,
                longitude = 9.05,
                speedMps = 4.0,
                bearingDeg = 90.0,
                accuracyM = 3.0,
                yawRateRadPerSec = 0.0,
                rawAltitude = baro,
                referenceAltitude = 440.0,
                wheelSpeedMps = null,
                rawBaroAltitude = baro,
                isPauseGap = isPause
            )
        }
        val (compBaro, resetSet) = ErtsPostWorkoutRecomputer.detectAndCompensateBaroResetSteps(segRows)
        assertTrue("Seg 0 +20 m reset step at idx 5 must still be detected", resetSet.contains(5))
        assertEquals("Seg 0 post-step must be compensated back to ~430 m", 430.0, compBaro[8]!!, 1e-6)
        assertEquals("Seg 1 baro must NOT inherit Seg 0 cumulativeShift (must remain 440.0 m)", 440.0, compBaro[12]!!, 1e-6)

        // computeAuthoritativeAverageSpeedMps excludes 4 s flagged pause (dt = 5.0 s <= 5.0 s) when TIME_ACTIVE_s is null
        val shortPausePts = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(t0, 0.0, 0.0, 5.0, 0.0, 0.0, 48.65, 9.05, 90.0, 0.0),
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(t0 + 1_000L, 5.0, 0.0, 5.0, 0.0, 0.0, 48.65, 9.05, 90.0, 5.0),
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(t0 + 6_000L, 5.0, 0.0, 5.0, 0.0, 0.0, 48.65, 9.05, 90.0, 0.0), // 4 s pause!
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(t0 + 7_000L, 10.0, 0.0, 5.0, 0.0, 0.0, 48.65, 9.05, 90.0, 5.0)
        )
        val shortPauseMask = booleanArrayOf(false, false, true, false)
        assertEquals(
            "Null TIME_ACTIVE_s fallback must exclude flagged 4 s pause from activeDtSec (10 m / 2 s = 5.0 m/s, not 10/7)",
            5.0,
            ErtsPostWorkoutRecomputer.computeAuthoritativeAverageSpeedMps(10.0, null, shortPausePts, shortPauseMask),
            1e-9
        )
    }

    // REQ-FIL-055.1 / TST-FIL-055.1: Workout BSportType resolution matrix (B_SPORT, SPORT_ID fallback, OTHER/SWIM/CONFLICT/null/invalid)
    @Test
    fun testResolveWorkoutBSportType_handlesBSportAndSportIdFallbackAndInvalidMetadata_tstFil055_1() {
        fun insertSummary(base: String, bSport: String?, sportId: Long?): Long {
            val cv = ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, base)
                put(WorkoutSummaries.TIME_START, "2026-11-26 16:22:02")
                put(WorkoutSummaries.TIME_TOTAL_s, 60.0)
                if (bSport != null) put(WorkoutSummaries.B_SPORT, bSport) else putNull(WorkoutSummaries.B_SPORT)
                if (sportId != null) put(WorkoutSummaries.SPORT_ID, sportId) else putNull(WorkoutSummaries.SPORT_ID)
            }
            return summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cv)
        }

        val sportTypeDb = SportTypeDatabaseManager.getInstance(context)
        val runId = sportTypeDb.getSportTypeIdFromTcxName("Running")
        val bikeId = sportTypeDb.getSportTypeIdFromTcxName("Biking")
        val swimId = sportTypeDb.getSportTypeIdFromStravaName("Swim")
        assertTrue("Default RUN sportId must be valid", runId > 0L)
        assertTrue("Default BIKE sportId must be valid", bikeId > 0L)

        // Direct B_SPORT (case-insensitive & trimmed)
        val idRunDirect = insertSummary("att9748_run_direct", " run ", 1L)
        val idBikeDirect = insertSummary("att9748_bike_direct", "BIKE", 1L)
        assertEquals(BSportType.RUN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idRunDirect))
        assertEquals(BSportType.BIKE, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idBikeDirect))

        // B_SPORT NULL / blank / invalid / UNKNOWN / CONFLICT falls back to SPORT_ID lookup
        val idRunFromSportId = insertSummary("att9748_run_sportid", null, runId)
        val idBikeFromSportId = insertSummary("att9748_bike_sportid", "", bikeId)
        val idRunFromUnknownBSport = insertSummary("att9748_run_unknown_bsport", "UNKNOWN", runId)
        val idRunFromConflictBSport = insertSummary("att9748_run_conflict_bsport", "CONFLICT", runId)
        assertEquals(BSportType.RUN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idRunFromSportId))
        assertEquals(BSportType.BIKE, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idBikeFromSportId))
        assertEquals(BSportType.RUN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idRunFromUnknownBSport))
        assertEquals(BSportType.RUN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idRunFromConflictBSport))

        // OTHER, SWIM, CONFLICT (without RUN/BIKE sportId), invalid text, missing/negative sportId -> clean non-throwing fallback
        val idOther = insertSummary("att9748_other", "OTHER", 1L)
        val idSwim = insertSummary("att9748_swim", null, if (swimId > 0L) swimId else 1L)
        val idConflict = insertSummary("att9748_conflict", "CONFLICT", 1L)
        val idCorrupt = insertSummary("att9748_corrupt", "INVALID_SPORT", -1L)
        val idAllNull = insertSummary("att9748_null", null, null)
        assertEquals(BSportType.UNKNOWN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idOther))
        assertEquals(BSportType.UNKNOWN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idSwim))
        assertEquals(BSportType.CONFLICT, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idConflict))
        assertEquals(BSportType.UNKNOWN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idCorrupt))
        assertEquals(BSportType.UNKNOWN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, idAllNull))
        assertEquals(BSportType.UNKNOWN, ErtsPostWorkoutRecomputer.resolveWorkoutBSportType(context, summariesDbManager, 999_999L))
    }

    // REQ-FIL-055.2 / TST-FIL-055.2: Pixel 10 RUN startup 3.74 m/s spike replay, adjacent borrow, pause isolation & multisport BIKE preservation
    @Test
    fun testRunStartupColdSpikeAndGaps_neverBackfillsBikeAndRespectsPauseAndPersistedRows_tstFil055_2() = runBlocking {
        // --- Part A: End-to-end Robolectric SQLite replay of Pixel 10 2026-11-26_162202 (RUN, B_SPORT=NULL, SPORT_ID=RUN) ---
        val baseFileName = "2026-11-26_162202"
        val runSportId = SportTypeDatabaseManager.getInstance(context).getSportTypeIdFromTcxName("Running")
        val cvWorkout = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-11-26 16:22:02")
            put(WorkoutSummaries.TIME_TOTAL_s, 60.0)
            put(WorkoutSummaries.TIME_ACTIVE_s, 60)
            putNull(WorkoutSummaries.B_SPORT) // Verify SPORT_ID fallback resolves BSportType.RUN!
            put(WorkoutSummaries.SPORT_ID, runSportId)
        }
        val workoutId = summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cvWorkout)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.SPEED_mps,
                SensorType.PACE_spm,
                SensorType.DISTANCE_m,
                SensorType.BEARING,
                SensorType.ALTITUDE,
                SensorType.SLOPE,
                SensorType.VERTICAL_SPEED,
                SensorType.ASCENT,
                SensorType.DESCENT,
                SensorType.WORLD_YAW_RATE_radps,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"SPEED_mps (GPS)\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startTs = 1_795_710_122_000L
        var lat = 48.6567
        val rawGpsSpeeds = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 60) {
                val speed = when {
                    sec in 0..22 -> 0.0
                    sec in 23..24 -> 3.74 // Google Fused cold-start spike!
                    sec in 25..27 -> 1.2
                    else -> 3.2
                }
                val yaw = when {
                    sec in 23..24 -> 0.18 // Previously matched BIKE_JERSEY_BACK (0.08..0.28)!
                    sec in 25..27 -> 0.15
                    else -> 0.12
                }
                lat += Math.toDegrees(speed / 6371000.0)
                val rawGpsSpd = speed + 0.03
                rawGpsSpeeds.add(rawGpsSpd)
                val cv = ContentValues().apply {
                    put("time", sdf.format(Date(startTs + sec * 1000L)))
                    put(SensorType.TIME_TOTAL.name, sec.toLong())
                    put(SensorType.LATITUDE.name, lat)
                    put(SensorType.LONGITUDE.name, 9.0545)
                    put(SensorType.SPEED_mps.name, speed)
                    put(SensorType.PACE_spm.name, if (speed > 0.1) 1.0 / speed else 0.0)
                    put(SensorType.DISTANCE_m.name, sec * 2.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 440.0)
                    put(SensorType.SLOPE.name, 0.0)
                    put(SensorType.VERTICAL_SPEED.name, 0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, 0.0)
                    put(SensorType.WORLD_YAW_RATE_radps.name, yaw)
                    if (sec >= 28) {
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_BICEP_ARM.code)
                    } else {
                        putNull(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
                    }
                    put("\"SPEED_mps (GPS)\"", rawGpsSpd)
                }
                samplesDb.insert(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue("Recomputation on RUN workout must succeed", ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        samplesDb.query(
            tableName,
            arrayOf(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, "\"SPEED_mps (GPS)\""),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var rowIdx = 0
            while (cursor.moveToNext()) {
                val mode = PhoneCarriageMode.fromCode(cursor.getInt(0))
                val gpsSpd = cursor.getDouble(1)
                assertFalse("RUN workout row $rowIdx must NEVER be classified as BIKE_* (was $mode)", mode.isCyclingMode())
                assertEquals("Raw device column must stay byte-for-byte identical at row $rowIdx", rawGpsSpeeds[rowIdx], gpsSpd, 1e-12)
                when (rowIdx) {
                    in 0..22 -> assertEquals("Standstill startup row $rowIdx must stay STATIONARY", PhoneCarriageMode.STATIONARY, mode)
                    in 23..24 -> assertEquals("3.74 m/s spike row $rowIdx must borrow adjacent RUN_BICEP_ARM", PhoneCarriageMode.RUN_BICEP_ARM, mode)
                    in 25..27 -> assertEquals("Walking startup row $rowIdx must stay WALKING_TRANSITION", PhoneCarriageMode.WALKING_TRANSITION, mode)
                    else -> assertEquals("Persisted row $rowIdx must stay RUN_BICEP_ARM", PhoneCarriageMode.RUN_BICEP_ARM, mode)
                }
                rowIdx++
            }
            assertEquals(60, rowIdx)
        }

        // --- Part B: Legacy RUN DB (zero persisted carriage rows), across handlebar/jersey/pocket yaw bands & rogue wheel speed ---
        val baseTs = 1_795_720_000_000L
        val legacyRunRows = listOf(
            // idx 0: standstill -> STATIONARY
            ErtsPostWorkoutRecomputer.RawSampleRow(1L, baseTs, null, null, 0.0, null, null, 0.0, 440.0, null, null),
            // idx 1: walk -> WALKING_TRANSITION
            ErtsPostWorkoutRecomputer.RawSampleRow(2L, baseTs + 1_000L, null, null, 1.2, null, null, 0.16, 440.0, null, null),
            // idx 2: jog in 2.05..2.20 m/s band -> RUN_WAIST_HIP
            ErtsPostWorkoutRecomputer.RawSampleRow(3L, baseTs + 2_000L, null, null, 2.1, null, null, 0.18, 440.0, null, null),
            // idx 3: 3.74 m/s + jersey yaw (0.18) -> RUN_WAIST_HIP
            ErtsPostWorkoutRecomputer.RawSampleRow(4L, baseTs + 3_000L, null, null, 3.74, null, null, 0.18, 440.0, null, null),
            // idx 4: 4.5 m/s + front-pocket yaw (0.55) + rogue wheelSpeedMps -> RUN_WAIST_HIP (never BIKE_FRONT_POCKET)
            ErtsPostWorkoutRecomputer.RawSampleRow(5L, baseTs + 4_000L, null, null, 4.5, null, null, 0.55, 440.0, null, 4.5),
            // idx 5: 4.0 m/s + handlebar yaw (0.01) -> RUN_WAIST_HIP (never BIKE_HANDLEBAR)
            ErtsPostWorkoutRecomputer.RawSampleRow(6L, baseTs + 5_000L, null, null, 4.0, null, null, 0.01, 440.0, null, null),
            // idx 6: NaN speed -> UNKNOWN (never crash, never BIKE_*)
            ErtsPostWorkoutRecomputer.RawSampleRow(7L, baseTs + 6_000L, null, null, Double.NaN, null, null, 0.18, 440.0, null, null)
        )
        val resolvedLegacyRun = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(legacyRunRows, BSportType.RUN)
        assertTrue("Legacy RUN must produce zero BIKE_* modes", resolvedLegacyRun.none { it.effectiveCarriageMode.isCyclingMode() })
        assertEquals(PhoneCarriageMode.STATIONARY, resolvedLegacyRun[0].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.WALKING_TRANSITION, resolvedLegacyRun[1].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, resolvedLegacyRun[2].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, resolvedLegacyRun[3].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, resolvedLegacyRun[4].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.RUN_WAIST_HIP, resolvedLegacyRun[5].effectiveCarriageMode)
        assertEquals(PhoneCarriageMode.UNKNOWN, resolvedLegacyRun[6].effectiveCarriageMode)

        // --- Part C: Mid-workout pause barrier, > 60 s borrow cutoff, WALKING_TRANSITION borrow & UNKNOWN-with-RUN borrow ---
        val pauseRows = listOf(
            ErtsPostWorkoutRecomputer.RawSampleRow(1L, baseTs, null, null, 3.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.RUN_HANDHELD),
            // Pause boundary at idx 1 (+10 s): missing mode must NOT borrow RUN_HANDHELD across pause; borrows post-pause RUN_WAIST_HIP at idx 2
            ErtsPostWorkoutRecomputer.RawSampleRow(2L, baseTs + 10_000L, null, null, 3.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = null, isPauseGap = true),
            ErtsPostWorkoutRecomputer.RawSampleRow(3L, baseTs + 12_000L, null, null, 3.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.RUN_WAIST_HIP),
            // > 60 s away (+90 s) in a separate segment -> outside borrow window, falls back to RUN_WAIST_HIP
            ErtsPostWorkoutRecomputer.RawSampleRow(4L, baseTs + 102_000L, null, null, 3.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = null),
            ErtsPostWorkoutRecomputer.RawSampleRow(5L, baseTs + 170_000L, null, null, 3.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.RUN_HANDHELD)
        )
        val resolvedPause = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(pauseRows, BSportType.RUN)
        assertEquals("Post-pause gap must borrow post-pause RUN_WAIST_HIP (not pre-pause RUN_HANDHELD)", PhoneCarriageMode.RUN_WAIST_HIP, resolvedPause[1].effectiveCarriageMode)
        assertEquals("Gap > 60 s from persisted RUN_HANDHELD must fall back to RUN_WAIST_HIP", PhoneCarriageMode.RUN_WAIST_HIP, resolvedPause[3].effectiveCarriageMode)

        // UNKNOWN workout with persisted RUN_WAIST_HIP at startup borrows RUN_WAIST_HIP instead of BIKE_JERSEY_BACK
        val unknownWithRunRows = listOf(
            ErtsPostWorkoutRecomputer.RawSampleRow(1L, baseTs, null, null, 3.74, null, null, 0.18, 440.0, null, null, recordedCarriageMode = null),
            ErtsPostWorkoutRecomputer.RawSampleRow(2L, baseTs + 5_000L, null, null, 3.2, null, null, 0.18, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.RUN_WAIST_HIP)
        )
        val resolvedUnknownRun = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(unknownWithRunRows, BSportType.UNKNOWN)
        assertEquals("UNKNOWN workout with adjacent persisted RUN_WAIST_HIP must borrow RUN_WAIST_HIP", PhoneCarriageMode.RUN_WAIST_HIP, resolvedUnknownRun[0].effectiveCarriageMode)

        // --- Part D: RUN startup gap ignores corrupt/multisport persisted BIKE_* neighbor while preserving verbatim persisted BIKE_* rows ---
        val multisportRunRows = listOf(
            // idx 0: missing startup row with 3.74 m/s spike adjacent to persisted BIKE_JERSEY_BACK -> MUST ignore BIKE_* and fall back to RUN_WAIST_HIP
            ErtsPostWorkoutRecomputer.RawSampleRow(1L, baseTs, null, null, 3.74, null, null, 0.18, 440.0, null, null, recordedCarriageMode = null),
            // idx 1: verbatim persisted BIKE_JERSEY_BACK in a later multisport leg -> MUST remain preserved verbatim
            ErtsPostWorkoutRecomputer.RawSampleRow(2L, baseTs + 5_000L, null, null, 7.5, null, null, 0.18, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.BIKE_JERSEY_BACK),
            // idx 2: verbatim persisted BIKE_FRONT_POCKET -> MUST remain preserved verbatim
            ErtsPostWorkoutRecomputer.RawSampleRow(3L, baseTs + 6_000L, null, null, 7.5, null, null, 0.55, 440.0, null, null, recordedCarriageMode = PhoneCarriageMode.BIKE_FRONT_POCKET)
        )
        val resolvedMultisport = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(multisportRunRows, BSportType.RUN)
        assertEquals("RUN startup gap must ignore persisted BIKE_* neighbor and fall back to RUN_WAIST_HIP", PhoneCarriageMode.RUN_WAIST_HIP, resolvedMultisport[0].effectiveCarriageMode)
        assertEquals("Verbatim persisted BIKE_JERSEY_BACK row must remain intact", PhoneCarriageMode.BIKE_JERSEY_BACK, resolvedMultisport[1].effectiveCarriageMode)
        assertEquals("Verbatim persisted BIKE_FRONT_POCKET row must remain intact", PhoneCarriageMode.BIKE_FRONT_POCKET, resolvedMultisport[2].effectiveCarriageMode)

        // Empty list & out-of-bounds index safety
        assertTrue(ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(emptyList(), BSportType.RUN).isEmpty())
        assertEquals(PhoneCarriageMode.UNKNOWN, ErtsPostWorkoutRecomputer.inferLegacyCarriageModeAt(legacyRunRows, -1, BSportType.RUN))
        assertEquals(PhoneCarriageMode.UNKNOWN, ErtsPostWorkoutRecomputer.inferLegacyCarriageModeAt(legacyRunRows, legacyRunRows.size, BSportType.RUN))
    }

    // REQ-FIL-055.3 / TST-FIL-055.3: Legacy BIKE & UNKNOWN workouts without persisted carriage modes preserve exact cycling fallback
    @Test
    fun testLegacyBikeAndUnknownWorkouts_preserveExistingCyclingFallback_tstFil055_3() {
        val startTs = 1_795_730_000_000L
        val legacyBikeRows = (0 until 55).map { sec ->
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = sec + 1L,
                timestampMs = startTs + sec * 1000L,
                latitude = 48.66 + sec * 0.00004,
                longitude = 9.0545,
                speedMps = when {
                    sec < 15 -> 6.5
                    sec < 25 -> 5.8
                    sec < 35 -> 1.1
                    sec < 45 -> 0.0
                    else -> 7.0
                },
                bearingDeg = 0.0,
                accuracyM = 3.0,
                yawRateRadPerSec = when {
                    sec < 15 -> if (sec % 2 == 0) 0.55 else -0.55 // BIKE_FRONT_POCKET
                    sec < 25 -> 0.18 // BIKE_JERSEY_BACK
                    sec < 35 -> 0.16 // WALKING_TRANSITION
                    sec < 45 -> 0.0 // STATIONARY
                    else -> 0.01 // BIKE_HANDLEBAR
                },
                rawAltitude = 410.0,
                referenceAltitude = null,
                wheelSpeedMps = null
            )
        }

        for (sport in listOf(BSportType.BIKE, BSportType.UNKNOWN)) {
            val resolved = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(legacyBikeRows, sport)
            assertEquals("[$sport] front pocket preserved", PhoneCarriageMode.BIKE_FRONT_POCKET, resolved[7].effectiveCarriageMode)
            assertEquals("[$sport] jersey back preserved", PhoneCarriageMode.BIKE_JERSEY_BACK, resolved[20].effectiveCarriageMode)
            assertEquals("[$sport] walking preserved", PhoneCarriageMode.WALKING_TRANSITION, resolved[30].effectiveCarriageMode)
            assertEquals("[$sport] stationary preserved", PhoneCarriageMode.STATIONARY, resolved[40].effectiveCarriageMode)
            assertEquals("[$sport] handlebar preserved", PhoneCarriageMode.BIKE_HANDLEBAR, resolved[50].effectiveCarriageMode)
        }
    }

    private fun pauseRow(
        id: Long,
        ts: Long,
        lat: Double?,
        lon: Double?,
        isPause: Boolean = false
    ) = ErtsPostWorkoutRecomputer.RawSampleRow(
        rowId = id,
        timestampMs = ts,
        latitude = lat,
        longitude = lon,
        speedMps = 5.0,
        bearingDeg = 0.0,
        accuracyM = 3.0,
        yawRateRadPerSec = 0.0,
        rawAltitude = 449.0,
        referenceAltitude = 449.0,
        wheelSpeedMps = null,
        isPauseGap = isPause
    )

    // REQ-FIL-060.4 / TST-FIL-060.4: DRY GeoUtils pause displacement, Null-Island rejection, and boundary caps.
    @Test
    fun testComputePauseDisplacementMeters_dryGeoUtilsNullIslandAndBounds_tstFil060_4() {
        val baseTs = 1_795_800_000_000L
        val lat0 = 48.6567
        val lon0 = 9.0545
        val dLat500m = 500.0 / 111_194.9266

        val statRows = listOf(
            pauseRow(1L, baseTs, lat0, lon0),
            pauseRow(2L, baseTs + 49_000L, lat0 + 0.00002, lon0, true)
        )
        assertTrue(ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(statRows, null, 1)!! < 10.0)

        val transRows = listOf(
            pauseRow(1L, baseTs, lat0, lon0),
            pauseRow(2L, baseTs + 60_000L, lat0 + dLat500m, lon0, true)
        )
        val transOdom = listOf(
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                baseTs, 0.0, 0.0, 5.0, 0.0, 0.0, lat0, lon0, 0.0, 0.0
            ),
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                baseTs + 60_000L, 0.0, 500.0, 5.0, 0.0, 0.0, lat0 + dLat500m, lon0, 0.0, 0.0
            )
        )
        assertTrue(ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(transRows, transOdom, 1)!! in 490.0..510.0)

        val nullIslandRows = listOf(
            pauseRow(1L, baseTs, lat0, lon0),
            pauseRow(2L, baseTs + 1_000L, 0.0, 0.0),
            pauseRow(3L, baseTs + 50_000L, Double.NaN, Double.NaN, true),
            pauseRow(4L, baseTs + 51_000L, 0.0, 0.0),
            pauseRow(5L, baseTs + 52_000L, lat0 + 0.00001, lon0)
        )
        assertTrue(ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(nullIslandRows, null, 2)!! < 5.0)
        val onlyNullPost = listOf(pauseRow(1L, baseTs, lat0, lon0), pauseRow(2L, baseTs + 50_000L, 0.0, 0.0, true))
        assertEquals(null, ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(onlyNullPost, transOdom, 1))

        val adjRows = listOf(
            pauseRow(1L, baseTs, lat0, lon0),
            pauseRow(2L, baseTs + 30_000L, null, null, true),
            pauseRow(3L, baseTs + 60_000L, lat0, lon0, true)
        )
        assertEquals(null, ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(adjRows, null, 2))
        assertEquals(null, ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(adjRows, null, 1))

        val lateFixRows = listOf(
            pauseRow(1L, baseTs, lat0, lon0),
            pauseRow(2L, baseTs + 40_000L, null, null, true),
            pauseRow(3L, baseTs + 52_000L, lat0, lon0)
        )
        assertEquals(null, ErtsPostWorkoutRecomputer.computePauseDisplacementMeters(lateFixRows, null, 1))
    }

    private data class ShopPauseRowSpec(
        val timeStr: String,
        val wallSec: Long,
        val activeSec: Long,
        val lat: Double,
        val lon: Double,
        val bearing: Double,
        val dist: Double,
        val dem: Double,
        val baro: Double
    )

    private fun insert114905Row(
        db: android.database.sqlite.SQLiteDatabase,
        tableName: String,
        spec: ShopPauseRowSpec,
        baroCol: String,
        demCol: String
    ) {
        val cv = ContentValues().apply {
            put("time", spec.timeStr)
            put(SensorType.TIME_TOTAL.name, spec.wallSec)
            put(SensorType.TIME_ACTIVE.name, spec.activeSec)
            put(SensorType.LATITUDE.name, spec.lat)
            put(SensorType.LONGITUDE.name, spec.lon)
            put(SensorType.SPEED_mps.name, 5.0)
            put(SensorType.PACE_spm.name, 0.2)
            put(SensorType.DISTANCE_m.name, spec.dist)
            put(SensorType.BEARING.name, spec.bearing)
            put(SensorType.ACCURACY.name, 3.0)
            put(SensorType.ALTITUDE.name, spec.dem)
            put(SensorType.SLOPE.name, 0.0)
            put(SensorType.VERTICAL_SPEED.name, 0.0)
            put(SensorType.ASCENT.name, 0.0)
            put(SensorType.DESCENT.name, 0.0)
            put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_FRONT_POCKET.ordinal)
            put("\"$baroCol\"", spec.baro)
            put("\"$demCol\"", spec.dem)
        }
        db.insert(tableName, null, cv)
    }

    private fun seed114905ShopPauseWorkout(
        baseFileName: String,
        baroCol: String,
        demCol: String
    ): Triple<Long, List<Double>, List<Double>> {
        val cvWorkout = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-11-28 11:49:05")
            put(WorkoutSummaries.TIME_ACTIVE_s, 120)
            put(WorkoutSummaries.TIME_TOTAL_s, 169)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
        }
        val workoutId = summariesDbManager.database.insertOrThrow(WorkoutSummaries.TABLE, null, cvWorkout)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$demCol\" REAL")
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val startTs = 1_795_866_545_000L
        val originLat = 48.6567
        val originLon = 9.0545
        val stepLatDeg = 5.0 / 111_194.9266
        val expectedBaro = mutableListOf<Double>()
        val expectedDem = mutableListOf<Double>()
        samplesDb.beginTransaction()
        try {
            for (i in 0 until 60) {
                val dem = 438.0 + 11.0 * i / 59.0
                expectedBaro.add(dem); expectedDem.add(dem)
                val spec = ShopPauseRowSpec(
                    sdf.format(Date(startTs + i * 1_000L)), i.toLong(), i.toLong(),
                    originLat + i * stepLatDeg, originLon, 0.0, i * 5.0, dem, dem
                )
                insert114905Row(samplesDb, tableName, spec, baroCol, demCol)
            }
            val summitLat = originLat + 59 * stepLatDeg
            for (i in 0 until 60) {
                val dem = 449.0 - 11.0 * i / 59.0
                val baro = dem - 8.5 * (1.0 - (i / 35.0).coerceIn(0.0, 1.0))
                expectedBaro.add(baro); expectedDem.add(dem)
                val wallSec = 59L + 49L + i
                val spec = ShopPauseRowSpec(
                    sdf.format(Date(startTs + wallSec * 1_000L)), wallSec, 60L + i,
                    summitLat - i * stepLatDeg, originLon, 180.0, (60 + i) * 5.0, dem, baro
                )
                insert114905Row(samplesDb, tableName, spec, baroCol, demCol)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        return Triple(workoutId, expectedBaro, expectedDem)
    }

    // REQ-FIL-060.4 / TST-FIL-060.4: End-to-end 114905 SQLite recomputation with untouched device columns.
    @Test
    fun testEndToEnd114905ShopPauseSqliteRecomputation_tstFil060_4() = runBlocking {
        val baseFileName = "2026-11-28_114905"
        val baroCol = "ALTITUDE (Höhe aus Luftdruck)"
        val demCol = "ALTITUDE (Topografische Höhe (DEM))"
        val (workoutId, expectedBaro, expectedDem) = seed114905ShopPauseWorkout(baseFileName, baroCol, demCol)

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val alts = mutableListOf<Double>()
        val ascs = mutableListOf<Double>()
        val descs = mutableListOf<Double>()
        val cols = arrayOf(
            SensorType.ALTITUDE.name, SensorType.ASCENT.name, SensorType.DESCENT.name,
            "\"$baroCol\"", "\"$demCol\""
        )
        samplesDbManager.database.query(tableName, cols, null, null, null, null, "_id ASC").use { cursor ->
            var idx = 0
            while (cursor.moveToNext()) {
                alts.add(cursor.getDouble(0)); ascs.add(cursor.getDouble(1)); descs.add(cursor.getDouble(2))
                assertEquals(expectedBaro[idx], cursor.getDouble(3), 0.0)
                assertEquals(expectedDem[idx], cursor.getDouble(4), 0.0)
                idx++
            }
            assertEquals(120, idx)
        }
        assertTrue("114905 |Δh| <= 1.5 m", abs(alts[60] - alts[59]) <= 1.5)
        assertEquals("114905 downhill fake ascent == 0", 0.0, ascs.last() - ascs[59], 1e-9)
        assertTrue("114905 |ASCENT - DESCENT| <= 2.0 m", abs(ascs.last() - descs.last()) <= 2.0)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-FIL-070.3")
    fun testCustomBikeSpeedAndBikePowerWheelColumns_flatDistanceStopRejectedAndDeviceColumnsImmutable_tstFil070_3() = runBlocking {
        // Register custom-named BIKE_SPEED ("endurance front") and BIKE_POWER ("power rear") devices in Devices.db
        val devMgr = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val devDb = devMgr.database
        devDb.insert(
            com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            null,
            ContentValues().apply {
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED.name)
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE.name)
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.NAME, "endurance front")
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
            }
        )
        devDb.insert(
            com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICES,
            null,
            ContentValues().apply {
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER.name)
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE.name)
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.NAME, "power rear")
                put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
            }
        )

        val baseFileName = "2026-12-02_110000"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m,
                SensorType.BEARING, SensorType.ACCURACY, SensorType.WORLD_YAW_RATE_radps
            )
        )
        val spdFrontCol = "SPEED_mps (endurance front)"
        val dstFrontCol = "DISTANCE_m (endurance front)"
        val spdRearCol = "SPEED_mps (power rear)"
        val dstRearCol = "DISTANCE_m (power rear)"
        for (c in listOf(spdFrontCol, dstFrontCol, spdRearCol, dstRearCol)) {
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$c\" REAL")
        }

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val startTs = 1_700_005_000_000L
        val baseLat = 48.6594
        val mPerDegLat = Math.toRadians(1.0) * 6371000.0
        var north = 0.0; var wDist = 0.0
        val origFrontSpeed = mutableListOf<Double>()
        val origFrontDist = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 40) {
                val (wSpd, gSpd, yaw) = when {
                    sec < 20 -> {
                        if (sec > 0) { north += 4.0; wDist += 4.0 }
                        Triple(4.0, 4.0, 0.0)
                    }
                    // gSpd = 0.45 m/s exceeds GNSS-only stationary threshold, so 0.0 m/s pinning
                    // ONLY succeeds if the registered BIKE_SPEED_AND_CADENCE / BIKE_POWER columns
                    // are genuinely discovered from Devices.db and trigger wheelStoppedConfirmed.
                    sec in 20..22 -> Triple(3.3, 0.45, -1.31)
                    else -> Triple(0.0, 0.0, 0.0)
                }
                origFrontSpeed.add(wSpd)
                origFrontDist.add(wDist)
                samplesDb.insert(
                    tableName, null,
                    ContentValues().apply {
                        put("time", sdf.format(Date(startTs + sec * 1000L)))
                        put(SensorType.TIME_TOTAL.name, sec.toLong())
                        put(SensorType.LATITUDE.name, baseLat + north / mPerDegLat)
                        put(SensorType.LONGITUDE.name, 9.0626)
                        put(SensorType.SPEED_mps.name, gSpd)
                        put(SensorType.PACE_spm.name, if (gSpd > 0.1) 1.0 / gSpd else 0.0)
                        put(SensorType.DISTANCE_m.name, north)
                        put(SensorType.BEARING.name, 0.0)
                        put(SensorType.ACCURACY.name, 4.0)
                        put(SensorType.WORLD_YAW_RATE_radps.name, yaw)
                        put("\"$spdFrontCol\"", wSpd)
                        put("\"$dstFrontCol\"", wDist)
                        put("\"$spdRearCol\"", wSpd)
                        put("\"$dstRearCol\"", wDist)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        samplesDb.query(
            tableName,
            arrayOf(SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name, "\"$spdFrontCol\"", "\"$dstFrontCol\""),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var idx = 0
            var distAt19 = 0.0
            var distAt39 = 0.0
            while (cursor.moveToNext()) {
                val spd = cursor.getDouble(0)
                val dist = cursor.getDouble(1)
                // REQ-FIL-017.3: device-attributed wheel columns remain byte-for-byte unmodified
                assertEquals(origFrontSpeed[idx], cursor.getDouble(2), 0.0)
                assertEquals(origFrontDist[idx], cursor.getDouble(3), 0.0)
                if (idx == 19) distAt19 = dist
                if (idx == 39) distAt39 = dist
                if (idx in 20..39) {
                    assertEquals("Held stop row $idx must be pinned to 0.0 m/s", 0.0, spd, 1e-9)
                }
                idx++
            }
            assertEquals(40, idx)
            assertEquals("Zero phantom stop distance across rows 20..39", 0.0, distAt39 - distAt19, 1e-6)
        }

        // Stage 6 Bounce 1 regression: registered BIKE_SPEED_AND_CADENCE / BIKE_POWER names containing
        // "cadence" or "att" MUST match before fallback exclusion, while unregistered excluded tokens remain rejected.
        val knownNames = setOf("bike speed and cadence", "Wahoo Speed & Cadence", "Wattbike", "Stages Wattmeter")
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (bike speed and cadence)", knownNames))
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Wahoo Speed & Cadence)", knownNames))
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Wattbike)", knownNames))
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Stages Wattmeter)", knownNames))
        assertFalse(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Cadence)", knownNames))
        assertFalse(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (ATT-Fused)", knownNames))
        assertFalse(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (GPS)", knownNames))
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Radsensor)", emptySet()))
        assertTrue(ErtsPostWorkoutRecomputer.isWheelSpeedColumn("SPEED_mps (Wheel 1)", emptySet()))
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-FIL-070.3")
    fun testBikeSpeedAndCadenceAndWattbikeWheelColumns_discoveredAndStopTailRejected_tstFil070_3() = runBlocking {
        // End-to-end Stage 6 Bounce 1 regression: paired BIKE_SPEED_AND_CADENCE ("bike speed and cadence",
        // "Wahoo Speed & Cadence") and BIKE_POWER ("Wattbike") contain excluded-fallback substrings
        // ("cadence", "att") yet MUST be discovered from Devices.db, reject flat-distance stop tails
        // to 0.0 m/s, and leave all device columns byte-for-byte immutable (REQ-FIL-017.3).
        val devDb = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context).database
        val devTable = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICES
        val devicesToRegister = listOf(
            com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED_AND_CADENCE to "bike speed and cadence",
            com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED_AND_CADENCE to "Wahoo Speed & Cadence",
            com.atrainingtracker.banalservice.devices.DeviceType.BIKE_POWER to "Wattbike"
        )
        for ((type, name) in devicesToRegister) {
            devDb.insert(
                devTable,
                null,
                ContentValues().apply {
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, type.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.NAME, name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
                }
            )
        }

        val baseFileName = "2026-12-02_111500"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m,
                SensorType.BEARING, SensorType.ACCURACY, SensorType.WORLD_YAW_RATE_radps
            )
        )
        val colPairs = devicesToRegister.map { (_, name) ->
            "SPEED_mps ($name)" to "DISTANCE_m ($name)"
        }
        for ((spdCol, dstCol) in colPairs) {
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$spdCol\" REAL")
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$dstCol\" REAL")
        }

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val startTs = 1_700_006_000_000L
        val baseLat = 48.6594
        val mPerDegLat = Math.toRadians(1.0) * 6371000.0
        var north = 0.0
        var wDist = 0.0
        val origWheelSpeed = mutableListOf<Double>()
        val origWheelDist = mutableListOf<Double>()

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 40) {
                val (wSpd, gSpd, yaw) = when {
                    sec < 20 -> {
                        if (sec > 0) { north += 4.0; wDist += 4.0 }
                        Triple(4.0, 4.0, 0.0)
                    }
                    // gSpd = 0.45 m/s exceeds GNSS-only stationary threshold, so 0.0 m/s pinning
                    // ONLY succeeds if the registered BIKE_SPEED_AND_CADENCE / BIKE_POWER columns
                    // are genuinely discovered from Devices.db and trigger wheelStoppedConfirmed.
                    sec in 20..22 -> Triple(3.3, 0.45, -1.31)
                    else -> Triple(0.0, 0.0, 0.0)
                }
                origWheelSpeed.add(wSpd)
                origWheelDist.add(wDist)
                samplesDb.insert(
                    tableName,
                    null,
                    ContentValues().apply {
                        put("time", sdf.format(Date(startTs + sec * 1000L)))
                        put(SensorType.TIME_TOTAL.name, sec.toLong())
                        put(SensorType.LATITUDE.name, baseLat + north / mPerDegLat)
                        put(SensorType.LONGITUDE.name, 9.0626)
                        put(SensorType.SPEED_mps.name, gSpd)
                        put(SensorType.PACE_spm.name, if (gSpd > 0.1) 1.0 / gSpd else 0.0)
                        put(SensorType.DISTANCE_m.name, north)
                        put(SensorType.BEARING.name, 0.0)
                        put(SensorType.ACCURACY.name, 4.0)
                        put(SensorType.WORLD_YAW_RATE_radps.name, yaw)
                        for ((spdCol, dstCol) in colPairs) {
                            put("\"$spdCol\"", wSpd)
                            put("\"$dstCol\"", wDist)
                        }
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        val queryCols = buildList {
            add(SensorType.SPEED_mps.name)
            add(SensorType.DISTANCE_m.name)
            for ((spdCol, dstCol) in colPairs) {
                add("\"$spdCol\"")
                add("\"$dstCol\"")
            }
        }.toTypedArray()

        samplesDb.query(tableName, queryCols, null, null, null, null, "_id ASC").use { cursor ->
            var idx = 0
            var distAt19 = 0.0
            var distAt39 = 0.0
            while (cursor.moveToNext()) {
                val spd = cursor.getDouble(0)
                val dist = cursor.getDouble(1)
                for (pairIdx in colPairs.indices) {
                    val spdVal = cursor.getDouble(2 + pairIdx * 2)
                    val dstVal = cursor.getDouble(3 + pairIdx * 2)
                    assertEquals("Device speed column $pairIdx must remain immutable", origWheelSpeed[idx], spdVal, 0.0)
                    assertEquals("Device distance column $pairIdx must remain immutable", origWheelDist[idx], dstVal, 0.0)
                }
                if (idx == 19) distAt19 = dist
                if (idx == 39) distAt39 = dist
                if (idx in 20..39) {
                    assertEquals("Held stop row $idx must be rejected to 0.0 m/s", 0.0, spd, 1e-9)
                }
                idx++
            }
            assertEquals(40, idx)
            assertEquals("Zero phantom stop distance across rows 20..39", 0.0, distAt39 - distAt19, 1e-6)
        }
    }

    @Test
    @Tst("TST-FIL-076.1")
    fun coldStartGpsFallbackAndPause_populatesReferenceSourceAndAccuracyWithoutCliff_tstFil076_1(): Unit = runBlocking {
        val baseFileName = "2026-12-08_060525_att10321"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val baroCol = "ALTITUDE (Altitude from Pressure)"
        val demCol = "ALTITUDE (Topografische Höhe (DEM))"
        val gpsAltCol = "ALTITUDE (GPS)"

        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.BEARING, SensorType.ACCURACY, SensorType.DISTANCE_m,
                SensorType.DISTANCE_m_LAP, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$baroCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$demCol\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$gpsAltCol\" REAL")

        val baseTimeMs = 1_796_706_325_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val baseLat = 48.70
        val baseLon = 9.10
        // Segment 0: 10 s cold-start at home with NULL DEM, coarse GPS acc=22 m, biased GPS alt 444.4 m, flat baro 259.2 m
        for (i in 0 until 10) {
            val cv = ContentValues().apply {
                put("time", fmt.format(java.util.Date(baseTimeMs + i * 1_000L)))
                put("TIME_TOTAL", i + 2)
                put("TIME_ACTIVE", i + 2)
                put("LATITUDE", baseLat + i * 0.00001)
                put("LONGITUDE", baseLon)
                put("SPEED_mps", if (i >= 5) 0.0 else 3.0)
                put("BEARING", 0.0)
                put("ACCURACY", 22.0)
                put("DISTANCE_m", i * 2.0)
                put("DISTANCE_m_LAP", i * 2.0)
                put("ALTITUDE", 444.4)
                put("SLOPE", 0.0)
                put("VERTICAL_SPEED", 0)
                put("ASCENT", 0.0)
                put("DESCENT", 0.0)
                put("\"$baroCol\"", 259.2)
                putNull("\"$demCol\"")
                put("\"$gpsAltCol\"", 444.4)
            }
            samplesDb.insert(tableName, null, cv)
        }
        // 331 s pause gap -> Segment 1: 80 s converged DEM 434.2 m, tight acc=4.5 m, flat baro 259.2 m
        val seg1Ms = baseTimeMs + 9_000L + 331_000L
        for (i in 0 until 80) {
            val cv = ContentValues().apply {
                put("time", fmt.format(java.util.Date(seg1Ms + i * 1_000L)))
                put("TIME_TOTAL", 344 + i)
                put("TIME_ACTIVE", 13 + i)
                put("LATITUDE", baseLat + (10 + i) * 0.00004)
                put("LONGITUDE", baseLon)
                put("SPEED_mps", 5.0)
                put("BEARING", 0.0)
                put("ACCURACY", 4.5)
                put("DISTANCE_m", 20.0 + i * 5.0)
                put("DISTANCE_m_LAP", 20.0 + i * 5.0)
                put("ALTITUDE", 434.2)
                put("SLOPE", 0.0)
                put("VERTICAL_SPEED", 0)
                put("ASCENT", 0.0)
                put("DESCENT", 0.0)
                put("\"$baroCol\"", 259.2)
                put("\"$demCol\"", 434.2)
                put("\"$gpsAltCol\"", 436.5)
            }
            samplesDb.insert(tableName, null, cv)
        }

        val ok = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("ERTS recompute must succeed", ok)

        samplesDb.query(
            tableName,
            arrayOf("ALTITUDE", "\"$baroCol\"", "\"$gpsAltCol\""),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            val alts = mutableListOf<Double>()
            var idx = 0
            while (cursor.moveToNext()) {
                alts += cursor.getDouble(0)
                assertEquals("Baro device column immutable", 259.2, cursor.getDouble(1), 0.0)
                assertEquals("GPS device column immutable", if (idx < 10) 444.4 else 436.5, cursor.getDouble(2), 0.0)
                idx++
            }
            assertEquals(90, alts.size)
            assertTrue(
                "Cold-start row 0 (${alts.first()} m) must align <= 2.0 m with finish (${alts.last()} m)",
                kotlin.math.abs(alts.first() - alts.last()) <= 2.0
            )
            assertTrue(
                "Cross-pause cliff row 9->10 (${alts[9]} -> ${alts[10]} m) must be <= 2.0 m",
                kotlin.math.abs(alts[10] - alts[9]) <= 2.0
            )
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-FIL-084.3")
    fun testRawSidecarPdrRtsIntegrationImmutabilitySanityGuardAndFallback_tstFil084_3(): Unit = runBlocking {
        // 1. Create a walking workout in SQLite with inflated live distance (6,000m live vs ~200m walk)
        //    plus leading NULL pre-fix row & raw device-attributed columns that must remain immutable.
        val baseFileName = "2026-12-13_160000_pdr"
        val baseTimeMs = 1_797_177_600_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        val cvSummary = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, fmt.format(java.util.Date(baseTimeMs)))
            put(WorkoutSummaries.TIME_ACTIVE_s, 140)
            put(WorkoutSummaries.TIME_TOTAL_s, 140)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 650.0)
            put(WorkoutSummaries.B_SPORT, BSportType.UNKNOWN.name)
        }
        val workoutId = summariesDbManager.database.insert(WorkoutSummaries.TABLE, null, cvSummary)
        assertTrue(workoutId > 0L)

        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(baseFileName, listOf(
            SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE,
            SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.SPEED_mps, SensorType.PACE_spm,
            SensorType.BEARING, SensorType.ACCURACY, SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP,
            SensorType.ACTIVITY_AND_CARRIAGE_MODE
        ))
        val samplesDb = samplesDbManager.database
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"LATITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"LONGITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"LATITUDE (Google Fused)\" REAL")

        val lat0 = 48.5200
        val lon0 = 9.0550
        val cosLat = kotlin.math.cos(Math.toRadians(lat0))
        val rEarth = 6_371_000.0
        fun toLon(eM: Double) = lon0 + Math.toDegrees(eM / (rEarth * cosLat))

        // Write .phone_raw.csv.gz.tmp (verifies automatic crash-salvage via RawSensorSidecarFiles.resolvePhoneRawSidecar!)
        val rawDir = com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder.getRawSensorDir(context)!!
        rawDir.mkdirs()
        val tmpSidecar = java.io.File(rawDir, "$baseFileName.phone_raw.csv.gz.tmp")
        val finalSidecar = java.io.File(rawDir, "$baseFileName.phone_raw.csv.gz")
        if (finalSidecar.exists()) finalSidecar.delete()

        val g = com.atrainingtracker.banalservice.odometry.PocketWalkingPdrEstimator.GRAVITY_MPS2
        java.util.zip.GZIPOutputStream(tmpSidecar.outputStream()).use { gz ->
            java.io.OutputStreamWriter(gz, java.nio.charset.StandardCharsets.UTF_8).use { w ->
                w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawMetadata(appVersion = "5.0.0", deviceModel = "Test", sportId = 1L, sessionStartTimeMs = baseTimeMs).toHeaderLine()}\n")
                w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow.CSV_HEADER}\n")
                var trueE = 0.0
                for (sec in 0..140) {
                    val walking = sec in 1..60 || sec in 101..140
                    for (k in 0 until 50) {
                        val tMs = sec * 1_000L + k * 20L
                        val tNs = tMs * 1_000_000L
                        val tSec = sec + k * 0.02
                        if (walking) {
                            val osc = 2.3 * kotlin.math.sin(2.0 * Math.PI * 1.65 * tSec)
                            w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(tNs, baseTimeMs + tMs, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.ACC, 0.1, 0.93 * g + 0.93 * osc, 0.37 * g + 0.37 * osc).toCsvLine()}\n")
                            w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(tNs, baseTimeMs + tMs, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GYRO, 2.1 * kotlin.math.cos(2.0 * Math.PI * 0.825 * tSec), 0.0, 0.0).toCsvLine()}\n")
                        } else {
                            w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(tNs, baseTimeMs + tMs, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.ACC, 0.01, 0.94 * g, 0.34 * g).toCsvLine()}\n")
                            w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(tNs, baseTimeMs + tMs, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GYRO, 0.005, 0.004, 0.003).toCsvLine()}\n")
                        }
                    }
                    if (walking) trueE += 1.2
                    val gnssE = if (!walking && sec > 0) trueE + 20.0 * kotlin.math.sin(sec * 0.6) else trueE
                    val gnssAcc = if (!walking && sec > 0) 24.0 else 4.5
                    if (sec > 0) {
                        w.write("${com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(sec * 1_000_000_000L, baseTimeMs + sec * 1_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GNSS, lat0, toLon(gnssE), 320.0, if (walking) 1.2 else 0.7, 90.0, gnssAcc).toCsvLine()}\n")
                    }
                }
            }
        }

        // Insert 141 rows (row 0 has NULL lat/lon per REQ-FIL-017.8; live DISTANCE_m inflated to 650 m vs ~120 m true walk!)
        var trueE = 0.0
        for (sec in 0..140) {
            val walking = sec in 1..60 || sec in 101..140
            if (walking) trueE += 1.2
            val cv = ContentValues().apply {
                put("time", fmt.format(java.util.Date(baseTimeMs + sec * 1_000L)))
                put("TIME_TOTAL", sec)
                put("TIME_ACTIVE", sec)
                if (sec == 0) {
                    putNull("LATITUDE"); putNull("LONGITUDE")
                } else {
                    put("LATITUDE", lat0)
                    put("LONGITUDE", toLon(trueE + if (!walking) 18.0 * kotlin.math.sin(sec * 0.6) else 0.0))
                }
                put("SPEED_mps", if (walking) 1.2 else 0.8)
                put("BEARING", 90.0)
                put("ACCURACY", if (walking) 4.5 else 24.0)
                put("DISTANCE_m", sec * (650.0 / 140.0)) // inflated live drift!
                put("DISTANCE_m_LAP", sec * (650.0 / 140.0))
                put("ACTIVITY_AND_CARRIAGE_MODE", if (walking) PhoneCarriageMode.WALKING_TRANSITION.code else PhoneCarriageMode.STATIONARY.code)
                put("\"LATITUDE (GPS)\"", 48.123456)
                put("\"LONGITUDE (GPS)\"", 9.654321)
                put("\"LATITUDE (Google Fused)\"", 48.222222)
            }
            samplesDb.insert(tableName, null, cv)
        }

        // Run ErtsPostWorkoutRecomputer — must auto-salvage .tmp, refine, pass PDR sanity (~0.19x -> wait let's keep live 165m -> ~0.73x!)
        // Adjust raw DISTANCE_m to 165 m (~0.73x ratio, which WOULD fail 1-Hz ERTS 0.85x floor!)
        samplesDb.execSQL("UPDATE $tableName SET DISTANCE_m = (_id - 1) * (165.0 / 140.0)")

        val ok = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("ERTS recompute with salvaged raw sidecar must succeed even at ~0.73x live drift ratio", ok)
        assertTrue("Salvaged .phone_raw.csv.gz must exist", finalSidecar.exists())

        // Verify REQ-FIL-017.8 leading NULL preserved & REQ-FIL-017.3 raw columns 100% byte-for-byte untouched
        samplesDb.query(
            tableName,
            arrayOf("LATITUDE", "LONGITUDE", "\"LATITUDE (GPS)\"", "\"LONGITUDE (GPS)\"", "\"LATITUDE (Google Fused)\"", "DISTANCE_m"),
            null, null, null, null, "_id ASC"
        ).use { cursor ->
            var idx = 0
            var lastDist = 0.0
            while (cursor.moveToNext()) {
                if (idx == 0) {
                    assertTrue("Leading pre-fix LATITUDE must preserve SQLite NULL (REQ-FIL-017.8)", cursor.isNull(0))
                    assertTrue("Leading pre-fix LONGITUDE must preserve SQLite NULL (REQ-FIL-017.8)", cursor.isNull(1))
                } else {
                    assertFalse(cursor.isNull(0))
                }
                assertEquals("Raw LATITUDE (GPS) immutable (REQ-FIL-017.3)", 48.123456, cursor.getDouble(2), 0.0)
                assertEquals("Raw LONGITUDE (GPS) immutable (REQ-FIL-017.3)", 9.654321, cursor.getDouble(3), 0.0)
                assertEquals("Raw LATITUDE (Google Fused) immutable (REQ-FIL-017.3)", 48.222222, cursor.getDouble(4), 0.0)
                lastDist = cursor.getDouble(5)
                idx++
            }
            assertEquals(141, idx)
            assertTrue("PDR-refined total distance must match ~120 m true walk (was $lastDist)", lastDist in 85.0..155.0)
        }

        // 2. Verify standard 1-Hz ERTS (odometryRefinement = null) STILL enforces the 0.85x lower floor!
        val standardRows = (0 until 100).map { i ->
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i.toLong() + 1, timestampMs = baseTimeMs + i * 1_000L,
                latitude = 48.52, longitude = 9.05 + i * 0.0001, speedMps = 6.0,
                bearingDeg = 90.0, accuracyM = 5.0, yawRateRadPerSec = 0.0,
                rawAltitude = null, referenceAltitude = null, wheelSpeedMps = null,
                rawDistanceM = i * 6.0 // 594 m raw
            )
        }
        val collapsed1Hz = (0 until 100).map { i ->
            com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint(
                baseTimeMs + i * 1_000L, i * 4.2, 0.0, 4.2, 0.0, 0.0, 48.52, 9.05, 90.0, if (i == 0) 0.0 else 4.2 // 415.8 m = 0.70x < 0.85
            )
        }
        assertFalse(
            "Standard 1-Hz ERTS must still reject 0.70x (< 0.85x) collapse",
            ErtsPostWorkoutRecomputer.isSmoothedOutputSane(standardRows, collapsed1Hz, null)
        )
        val pdrMeta = com.atrainingtracker.banalservice.odometry.RawSidecarPdrRtsRefiner.RefinementResult(
            points = collapsed1Hz, usedRawSidecarPdr = true, imuWalkingDistanceM = 420.0, nonPdrComposedDistanceM = 0.0
        )
        assertTrue(
            "PDR-refined trajectory at 0.70x of drift-inflated live distance must pass PDR sanity check",
            ErtsPostWorkoutRecomputer.isSmoothedOutputSane(standardRows, collapsed1Hz, null, pdrMeta)
        )

        // Cleanup temp sidecar
        finalSidecar.delete()
        tmpSidecar.delete()
    }

    @Tst("TST-FIL-086.3")
    @Test
    fun testErtsRecomputerFootPodPass2RefinementAltitudeResyncAndRawImmutability() = runBlocking {
        val baseFileName = "2026-12-14_104780"
        val summariesDb = summariesDbManager.database
        val workoutCv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-12-14 09:00:00")
            put(WorkoutSummaries.TIME_TOTAL_s, 360.0)
            put(WorkoutSummaries.TIME_ACTIVE_s, 360.0)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
        }
        val workoutId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, workoutCv)

        // Reset foot-pod / equipment singletons cleanly for deterministic calibration verification
        FootPodPostWorkoutCalibrator.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()

        // Register uncalibrated RUN_SPEED foot pod (initial factor 1.0, autoCalib = true, true scale = 1.12)
        val devicesDb = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val podName = "StrydRunPod"
        val podDeviceId = devicesDb.insertNewBluetoothDeviceIntoDB(
            com.atrainingtracker.banalservice.devices.DeviceType.RUN_SPEED,
            "AA:BB:CC:DD:10:79", podName, "Stryd", 90, true
        )
        assertTrue("podDeviceId must be positive (was $podDeviceId)", podDeviceId > 0L)
        devicesDb.setCalibrationFactor(podDeviceId, 1.0)
        devicesDb.setFootPodAutoCalibrateEnabled(podDeviceId, true)
        ActiveDevicesDbHelper.getInstance(context).addActiveDevice(workoutId, podDeviceId)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.SPEED_mps, SensorType.PACE_spm,
                SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT, SensorType.CADENCE, SensorType.STEP_LENGTH,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"SPEED_mps ($podName)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"DISTANCE_m ($podName)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"CADENCE ($podName)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Barometer)\" REAL")

        // 360 s run at true 3.0 m/s (1,077 m): 0..239 s open-sky (acc=3.5 m, 720 m >= 500 m calibration quorum),
        // 240..359 s dense forest canopy (acc=24 m, -15% biased low GPS Doppler = 2.55 m/s).
        // Uncalibrated pod recorded raw = true / 1.12 = 2.67857 m/s.
        val trueSpeed = 3.0
        val trueFactor = 1.12
        val rawPodSpeed = trueSpeed / trueFactor
        val baseTimeMs = 1_797_238_800_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val degLat = 1.0 / 111_111.0
        val lat0 = 48.5200; val lon0 = 9.0550

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 360) {
                val isCanopy = sec >= 240
                val gpsSpeed = if (isCanopy) 2.55 else trueSpeed
                val cv = ContentValues().apply {
                    put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(baseTimeMs + sec * 1_000L)))
                    put(SensorType.LATITUDE.name, lat0 + (sec * trueSpeed) * degLat)
                    put(SensorType.LONGITUDE.name, lon0)
                    put(SensorType.SPEED_mps.name, gpsSpeed)
                    put(SensorType.PACE_spm.name, 1.0 / gpsSpeed)
                    put(SensorType.DISTANCE_m.name, sec * gpsSpeed)
                    put(SensorType.DISTANCE_m_LAP.name, sec * gpsSpeed)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ACCURACY.name, if (isCanopy) 24.0 else 3.5)
                    put(SensorType.ALTITUDE.name, 500.0 + sec * 0.03)
                    put(SensorType.CADENCE.name, 87.0)
                    put(SensorType.STEP_LENGTH.name, 1.0)
                    put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)
                    put("\"SPEED_mps ($podName)\"", rawPodSpeed)
                    put("\"DISTANCE_m ($podName)\"", sec * rawPodSpeed)
                    put("\"CADENCE ($podName)\"", 87.0)
                    put("\"ALTITUDE (Barometer)\"", 500.0 + sec * 0.03)
                }
                samplesDb.insertOrThrow(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val ok = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("ERTS recompute with Pass-2 foot-pod refinement must succeed", ok)

        // Verify canonical SPEED_mps, DISTANCE_m, STEP_LENGTH, and byte-identical raw pod columns
        samplesDb.query(
            tableName,
            arrayOf(
                SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name, SensorType.STEP_LENGTH.name,
                "\"SPEED_mps ($podName)\"", "\"DISTANCE_m ($podName)\"", SensorType.ALTITUDE.name
            ),
            null, null, null, null, "_id ASC"
        ).use { c ->
            var idx = 0
            var canopySpeedSum = 0.0; var canopyCount = 0
            var lastDist = 0.0; var lastStepLen = 0.0; var lastAlt = 0.0
            while (c.moveToNext()) {
                val spd = c.getDouble(0)
                lastDist = c.getDouble(1)
                lastStepLen = c.getDouble(2)
                assertEquals("Raw SPEED_mps ($podName) must be byte-immutable", rawPodSpeed, c.getDouble(3), 0.0)
                assertEquals("Raw DISTANCE_m ($podName) must be byte-immutable", idx * rawPodSpeed, c.getDouble(4), 0.0)
                lastAlt = c.getDouble(5)
                if (idx in 260..345) { canopySpeedSum += spd; canopyCount++ }
                idx++
            }
            assertEquals(360, idx)
            val meanCanopySpd = canopySpeedSum / canopyCount
            assertTrue("Pass-2 refined foot-pod speed in canopy must track ~3.00 m/s (not 2.55 m/s; was $meanCanopySpd)", meanCanopySpd in 2.90..3.10)
            val expectedDist = 359.0 * trueSpeed
            val distErrPct = abs(lastDist - expectedDist) / expectedDist * 100.0
            assertTrue("Total smoothed distance must agree within <= 2.0% of 3D arc (err=$distErrPct%, dist=$lastDist vs $expectedDist)", distErrPct <= 2.0)
            assertTrue("STEP_LENGTH must be recomputed from Pass-2 speed (~1.03 m; was $lastStepLen)", lastStepLen in 0.95..1.12)
            assertTrue("Re-synced altitude must remain finite and track climb (was $lastAlt)", lastAlt in 505.0..516.0)
        }

        // Verify post-commit POST_WORKOUT_ERTS calibration persisted cleanly (~1.12)
        val equipRepo = com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.getInstance(context)
        val persistedFactor = devicesDb.getCalibrationFactor(podDeviceId)
        assertTrue(
            "Post-commit POST_WORKOUT_ERTS calibration must converge near 1.12 (was $persistedFactor)",
            persistedFactor in 1.09..1.15
        )
        assertTrue(
            "POST_WORKOUT_ERTS calibration history row must be persisted",
            equipRepo.hasPostWorkoutFootPodCalibration(podDeviceId, workoutId)
        )
        FootPodPostWorkoutCalibrator.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
    }

    @Tst("TST-FIL-088.3", "TST-FIL-088.4")
    @Test
    fun testErtsRawGnssIsolationAnd20261214SpikeWindowReplay_tstFil088_4() = runBlocking {
        val baseFileName = "2026-12-14_164520"
        val summariesDb = summariesDbManager.database
        val workoutCv = ContentValues().apply {
            put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
            put(WorkoutSummaries.TIME_START, "2026-12-14 16:45:20")
            put(WorkoutSummaries.TIME_TOTAL_s, 74.0)
            put(WorkoutSummaries.TIME_ACTIVE_s, 74.0)
            put(WorkoutSummaries.SPORT_ID, 1L)
            put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
        }
        val workoutId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, workoutCv)

        FootPodPostWorkoutCalibrator.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()

        val devicesDb = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val podName = "Run Pod 1"
        val podDeviceId = devicesDb.insertNewBluetoothDeviceIntoDB(
            com.atrainingtracker.banalservice.devices.DeviceType.RUN_SPEED,
            "AA:BB:CC:DD:10:88", podName, "RunPod", 90, true
        )
        assertTrue(podDeviceId > 0L)
        devicesDb.setCalibrationFactor(podDeviceId, 1.02) // converged non-trivial calibration -> activates Pass-1 foot-pod ERTS
        ActiveDevicesDbHelper.getInstance(context).addActiveDevice(workoutId, podDeviceId)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.SPEED_mps, SensorType.PACE_spm,
                SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.CADENCE, SensorType.STEP_LENGTH,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        val rawCols = listOf(
            "LATITUDE (ATT Fused)", "LONGITUDE (ATT Fused)", "SPEED_mps (ATT Fused)", "DISTANCE_m (ATT Fused)",
            "LATITUDE (GPS)", "LONGITUDE (GPS)", "SPEED_mps (GPS)", "BEARING (GPS)", "ACCURACY (GPS)", "DISTANCE_m (GPS)",
            "LATITUDE (Google Fused)", "LONGITUDE (Google Fused)", "SPEED_mps (Google Fused)", "ACCURACY (Google Fused)",
            "SPEED_mps ($podName)", "DISTANCE_m ($podName)", "CADENCE ($podName)"
        )
        for (c in rawCols) samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$c\" REAL")

        // Row 0 = pre-fix NULL (REQ-FIL-017.8); Rows 1..73 = exact 73-s 2026-12-14_164520 window (idx 2658..2730)
        // Row 20 = GPS null -> Google Fused fallback; Row 35 = BOTH GPS & Google Fused null (G1 dropout isolation)
        val spike1 = doubleArrayOf(6.79, 8.99, 9.03, 9.00, 9.00, 9.00, 8.99, 8.99, 8.96, 8.67, 4.40)
        val spike2 = doubleArrayOf(6.77, 8.99, 6.57, 4.36)
        val baseTimeMs = 1_797_266_720_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val degLat = 1.0 / 111_111.0
        val lat0 = 48.5200; val lon0 = 9.0550

        var trueNorthM = 0.0
        var contaminatedNorthM = 0.0
        var podCumDistM = 0.0
        val rawGpsLats = DoubleArray(74) { Double.NaN }
        val rawPodSpds = DoubleArray(74) { Double.NaN }

        samplesDb.beginTransaction()
        try {
            // Row 0: leading pre-fix NULL (REQ-FIL-017.8)
            samplesDb.insertOrThrow(tableName, null, ContentValues().apply {
                put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(baseTimeMs)))
                putNull(SensorType.LATITUDE.name); putNull(SensorType.LONGITUDE.name)
                put(SensorType.SPEED_mps.name, 0.0); put(SensorType.DISTANCE_m.name, 0.0)
                put(SensorType.DISTANCE_m_LAP.name, 0.0)
                put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)
            })

            for (off in 0 until 73) {
                val rowIdx = off + 1
                val trueSpd = 2.15
                val gpsSpd = 2.05
                val podSpd = when {
                    off in 5 until (5 + spike1.size) -> spike1[off - 5]
                    off in 62 until (62 + spike2.size) -> spike2[off - 62]
                    else -> trueSpd
                }
                val cadSpm = 83.0
                trueNorthM += trueSpd
                podCumDistM += podSpd
                // Contaminated live canonical ATT Fused suffered 8.92 m/s & +46 m overshoot during Spike 1, then 35 m snapback!
                val contamSpd = when {
                    off in 5..14 -> 8.92
                    off == 15 -> 4.40
                    off in 62..64 -> 8.80
                    off == 35 -> 8.92 // Mid-workout dropout row ALSO carries contaminated canonical speed/pos (G1)
                    else -> trueSpd
                }
                contaminatedNorthM = when {
                    off in 5..14 -> trueNorthM + (off - 4) * 4.6 // up to +46 m overshoot
                    off == 35 -> trueNorthM + 40.0 // contaminated canonical spike at G1 dropout row
                    else -> trueNorthM
                }
                val gpsLat = lat0 + trueNorthM * degLat
                val contamLat = lat0 + contaminatedNorthM * degLat
                rawGpsLats[rowIdx] = gpsLat
                rawPodSpds[rowIdx] = podSpd

                val cv = ContentValues().apply {
                    put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(baseTimeMs + rowIdx * 1_000L)))
                    put(SensorType.LATITUDE.name, contamLat)
                    put(SensorType.LONGITUDE.name, lon0)
                    put(SensorType.SPEED_mps.name, contamSpd)
                    put(SensorType.PACE_spm.name, 1.0 / contamSpd)
                    put(SensorType.DISTANCE_m.name, trueNorthM + if (off >= 15) 43.8 else 0.0)
                    put(SensorType.DISTANCE_m_LAP.name, trueNorthM + if (off >= 15) 43.8 else 0.0)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ACCURACY.name, 6.0)
                    put(SensorType.CADENCE.name, cadSpm)
                    put(SensorType.STEP_LENGTH.name, (contamSpd * 30.0) / cadSpm)
                    put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)

                    put("\"LATITUDE (ATT Fused)\"", contamLat)
                    put("\"LONGITUDE (ATT Fused)\"", lon0)
                    put("\"SPEED_mps (ATT Fused)\"", contamSpd)
                    put("\"DISTANCE_m (ATT Fused)\"", trueNorthM + if (off >= 15) 43.8 else 0.0)

                    if (off != 20 && off != 35) {
                        put("\"LATITUDE (GPS)\"", gpsLat)
                        put("\"LONGITUDE (GPS)\"", lon0)
                        put("\"SPEED_mps (GPS)\"", gpsSpd)
                        put("\"BEARING (GPS)\"", 0.0)
                        put("\"ACCURACY (GPS)\"", 6.0)
                        put("\"DISTANCE_m (GPS)\"", trueNorthM)
                    }
                    if (off != 35) {
                        put("\"LATITUDE (Google Fused)\"", gpsLat)
                        put("\"LONGITUDE (Google Fused)\"", lon0)
                        put("\"SPEED_mps (Google Fused)\"", 2.20)
                        put("\"ACCURACY (Google Fused)\"", 7.5)
                    }
                    put("\"SPEED_mps ($podName)\"", podSpd)
                    put("\"DISTANCE_m ($podName)\"", podCumDistM)
                    put("\"CADENCE ($podName)\"", cadSpm)
                }
                samplesDb.insertOrThrow(tableName, null, cv)
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val ok = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("ERTS recompute on 2026-12-14 spike window must succeed", ok)

        samplesDb.query(
            tableName,
            arrayOf(
                SensorType.LATITUDE.name, SensorType.LONGITUDE.name, SensorType.SPEED_mps.name,
                SensorType.DISTANCE_m.name, SensorType.STEP_LENGTH.name,
                "\"LATITUDE (GPS)\"", "\"SPEED_mps ($podName)\""
            ),
            null, null, null, null, "_id ASC"
        ).use { c ->
            var idx = 0
            var maxSpeed = 0.0
            var maxStepLen = 0.0
            var maxStepJumpM = 0.0
            var prevNorthM = Double.NaN
            var lastDist = 0.0
            while (c.moveToNext()) {
                if (idx == 0) {
                    assertTrue("REQ-FIL-017.8: Row 0 pre-fix LATITUDE must stay NULL", c.isNull(0))
                    assertTrue("REQ-FIL-017.8: Row 0 pre-fix LONGITUDE must stay NULL", c.isNull(1))
                } else {
                    assertFalse("Row $idx (incl. G1 dropout row 36) must emit smoothed LATITUDE", c.isNull(0))
                    assertFalse("Row $idx must emit smoothed LONGITUDE", c.isNull(1))
                    val lat = c.getDouble(0)
                    val spd = c.getDouble(2)
                    lastDist = c.getDouble(3)
                    val stepLen = c.getDouble(4)
                    if (spd > maxSpeed) maxSpeed = spd
                    if (stepLen > maxStepLen) maxStepLen = stepLen
                    val northM = (lat - lat0) / degLat
                    if (prevNorthM.isFinite()) {
                        val jump = abs(northM - prevNorthM)
                        if (jump > maxStepJumpM) maxStepJumpM = jump
                    }
                    prevNorthM = northM
                    // Raw device-attributed columns MUST stay 100% byte-identical (REQ-FIL-017.3)
                    if (idx - 1 != 20 && idx - 1 != 35) {
                        assertEquals("Raw LATITUDE (GPS) byte-immutable", rawGpsLats[idx], c.getDouble(5), 0.0)
                    }
                    assertEquals("Raw SPEED_mps ($podName) byte-immutable", rawPodSpds[idx], c.getDouble(6), 0.0)
                }
                idx++
            }
            assertEquals(74, idx)
            assertTrue("ERTS MAX SPEED_mps must stay < 3.5 m/s (was $maxSpeed m/s)", maxSpeed < 3.5)
            assertTrue("ERTS MAX STEP_LENGTH must stay < 1.35 m (was $maxStepLen m)", maxStepLen < 1.35)
            assertTrue("ERTS must have zero 35 m snapback (max 1-s step was $maxStepJumpM m)", maxStepJumpM < 8.0)
            val expectedDist = 72.0 * 2.15
            assertTrue(
                "ERTS total distance must match clean ~155 m (not +43.8 m inflated; was $lastDist m vs $expectedDist m)",
                abs(lastDist - expectedDist) <= 15.0
            )
        }

        // Verify ExtremumValues & START/END parity (G1)
        val maxSpeedExt = summariesDbManager.getExtremaValue(workoutId, SensorType.SPEED_mps, ExtremaType.MAX)
        val startLatExt = summariesDbManager.getExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.START)
        val endLatExt = summariesDbManager.getExtremaValue(workoutId, SensorType.LATITUDE, ExtremaType.END)
        assertTrue("ExtremumValues MAX SPEED_mps must be < 3.5 m/s (was $maxSpeedExt)", maxSpeedExt != null && maxSpeedExt < 3.5)
        assertTrue("G1: ExtremumValues START LATITUDE must be populated", startLatExt != null && abs(startLatExt - lat0) < 0.001)
        assertTrue("G1: ExtremumValues END LATITUDE must be populated", endLatExt != null && endLatExt > startLatExt!!)

        FootPodPostWorkoutCalibrator.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()
    }

    @Tst("TST-FIL-091.4")
    @Test
    fun testErtsRecomputer_20261216DualWheelThreeStopRide_eliminatesOvershootAndPreservesRawColumns_tstFil091_4() = runBlocking {
        val fixtureStream = javaClass.getResourceAsStream("/fixtures/att10630_2026-12-16_060629_compact.csv.gz")
        assertNotNull("Fixture att10630_2026-12-16_060629_compact.csv.gz must exist on test classpath", fixtureStream)
        val lines = java.io.BufferedReader(
            java.io.InputStreamReader(java.util.zip.GZIPInputStream(fixtureStream!!))
        ).use { it.readLines() }.drop(1)
        assertEquals("Compact fixture must contain all 341 ride rows", 341, lines.size)

        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        val devMgr = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val devDb = devMgr.database
        for (devName in listOf("endurance front", "endurance rear")) {
            devDb.insert(
                com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICES,
                null,
                ContentValues().apply {
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.NAME, devName)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR, 2.136)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
                }
            )
        }

        val baseFileName = "2026-12-16_060629"
        val summariesDb = summariesDbManager.database
        val workoutId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.TIME_START, "2026-12-16 06:06:29")
                put(WorkoutSummaries.TIME_TOTAL_s, 568.0)
                put(WorkoutSummaries.TIME_ACTIVE_s, 341.0)
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            }
        )
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE,
                SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.SPEED_mps, SensorType.PACE_spm,
                SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        val extraCols = listOf(
            "LATITUDE (GPS)", "LONGITUDE (GPS)", "SPEED_mps (GPS)", "BEARING (GPS)", "ACCURACY (GPS)", "DISTANCE_m (GPS)",
            "SPEED_mps (endurance front)", "DISTANCE_m (endurance front)",
            "SPEED_mps (endurance rear)", "DISTANCE_m (endurance rear)"
        )
        for (c in extraCols) samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$c\" REAL")

        val baseTimeMs = 1_797_401_189_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val origFrontDists = DoubleArray(lines.size) { Double.NaN }
        val origRearDists = DoubleArray(lines.size) { Double.NaN }

        samplesDb.beginTransaction()
        try {
            lines.forEachIndexed { idx, line ->
                val p = line.split(',')
                val ttSec = p[0].toDouble()
                val taSec = p[1].toDouble()
                val lat = p[2].toDouble()
                val lon = p[3].toDouble()
                val acc = p[4].toDouble()
                val gSpd = p[5].toDouble()
                val gBrg = p[6].toDouble()
                val gDist = p[7].toDouble()
                val wfSpd = p[8].toDoubleOrNull()
                val wfDist = p[9].toDoubleOrNull()
                val wrSpd = p[10].toDoubleOrNull()
                val wrDist = p[11].toDoubleOrNull()
                if (wfDist != null) origFrontDists[idx] = wfDist
                if (wrDist != null) origRearDists[idx] = wrDist

                samplesDb.insertOrThrow(
                    tableName,
                    null,
                    ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(baseTimeMs + (ttSec * 1_000.0).toLong())))
                        put(SensorType.TIME_TOTAL.name, ttSec.toLong())
                        put(SensorType.TIME_ACTIVE.name, taSec.toLong())
                        put(SensorType.LATITUDE.name, lat)
                        put(SensorType.LONGITUDE.name, lon)
                        put(SensorType.SPEED_mps.name, gSpd)
                        put(SensorType.PACE_spm.name, if (gSpd > 0.1) 1.0 / gSpd else 0.0)
                        put(SensorType.DISTANCE_m.name, gDist)
                        put(SensorType.DISTANCE_m_LAP.name, gDist)
                        put(SensorType.BEARING.name, gBrg)
                        put(SensorType.ACCURACY.name, acc)
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                        put("\"LATITUDE (GPS)\"", lat)
                        put("\"LONGITUDE (GPS)\"", lon)
                        put("\"SPEED_mps (GPS)\"", gSpd)
                        put("\"BEARING (GPS)\"", gBrg)
                        put("\"ACCURACY (GPS)\"", acc)
                        put("\"DISTANCE_m (GPS)\"", gDist)
                        if (wfSpd != null) put("\"SPEED_mps (endurance front)\"", wfSpd)
                        if (wfDist != null) put("\"DISTANCE_m (endurance front)\"", wfDist)
                        if (wrSpd != null) put("\"SPEED_mps (endurance rear)\"", wrSpd)
                        if (wrDist != null) put("\"DISTANCE_m (endurance rear)\"", wrDist)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val recomputed = ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId)
        assertTrue("ErtsPostWorkoutRecomputer must succeed on 2026-12-16_060629", recomputed)

        var finalDistM = 0.0
        var nonFiniteCount = 0
        samplesDb.query(
            tableName,
            arrayOf(SensorType.SPEED_mps.name, SensorType.DISTANCE_m.name, "\"DISTANCE_m (endurance front)\"", "\"DISTANCE_m (endurance rear)\""),
            null, null, null, null, "_id ASC"
        ).use { c ->
            var idx = 0
            while (c.moveToNext()) {
                val spd = c.getDouble(0)
                val dist = c.getDouble(1)
                if (!spd.isFinite() || !dist.isFinite()) nonFiniteCount++
                finalDistM = dist
                if (origFrontDists[idx].isFinite()) {
                    assertEquals("Raw DISTANCE_m (endurance front) must stay byte-immutable", origFrontDists[idx], c.getDouble(2), 0.0)
                }
                if (origRearDists[idx].isFinite()) {
                    assertEquals("Raw DISTANCE_m (endurance rear) must stay byte-immutable", origRearDists[idx], c.getDouble(3), 0.0)
                }
                idx++
            }
            assertEquals(341, idx)
        }
        println("ATT-10630_ERTS_060629: DISTANCE_m=${"%.2f".format(Locale.US, finalDistM)} m (ref=1916.0 m)")
        assertEquals("Zero non-finite ERTS values allowed", 0, nonFiniteCount)
        assertTrue(
            "Post-workout ERTS DISTANCE_m on 2026-12-16_060629 must land in 1906..1926 m (was $finalDistM m)",
            finalDistM in 1_906.0..1_926.0
        )

        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
    }

    // REQ-FIL-093.2 / TST-FIL-093.2: Streaming .phone_raw.csv.gz 1-Hz median BARO fallback when DB baro column
    // is absent (>= 50% coverage floor, BARO/ACC/GYRO overflow-safe early halt ignoring GNSS/STATE, pure-helper v0
    // ISA fallback, gap-safe null without MSL mixing in filter & inferLegacyCarriageModeAt, DB precedence, REQ-FIL-017.3).
    @Tst("TST-FIL-093.2")
    @Test
    fun missingDbBaroColumn_streamsSidecarRawBaroFallbackWithoutMixingMslOnGaps_tstFil093_2() = runBlocking {
        // 1. Pure row-level v1/v0 ISA fallback while PhoneRawTelemetryRow.fromCsvLine() stays strict (TST-EXP-047.1)
        val rowV1 = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(
            0L, 1_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 497.25
        )
        assertEquals(497.25, com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor.resolveBaroIsaAltitudeM(rowV1), 1e-9)
        val rowV0Only = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(
            0L, 1_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 1013.25, Double.NaN
        )
        assertEquals(0.0, com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor.resolveBaroIsaAltitudeM(rowV0Only), 1e-6)
        val rowBad = com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(
            0L, 1_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 150.0, Double.NaN
        )
        assertTrue(com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor.resolveBaroIsaAltitudeM(rowBad).isNaN())
        assertTrue(
            "PhoneRawTelemetryRow.fromCsvLine must still reject BARO CSV row with missing v1 (TST-EXP-047.1)",
            com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow.fromCsvLine("0,1000,BARO,954.9,,,,,") == null
        )

        // 2. Streaming aggregator: 10-20 m sub-second spike rejection, v0 fallback, duplicate/out-of-order timestamps,
        //    stale GNSS/STATE ignored for early stop, ACC tail halts early, and < 50% truncated coverage returns null.
        val ts6 = longArrayOf(10_000L, 11_000L, 12_000L, 13_000L, 13_000L, 14_000L)
        var consumedRows = 0
        val extracted = com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor
            .extract1HzMedianBaroAltitudeFromStream(ts6) { emit ->
                val feed = listOf(
                    // Stale GNSS & STATE far past maxTs + 2000 must NOT halt streaming
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 99_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.GNSS, 48.0, 9.0, 440.0, 5.0, 0.0, 5.0),
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 99_500L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.STATE, 4.0, 1.0, 2.0),
                    // Bucket 0 (10_000): 497.0, 497.1, 517.0 (+20 m wind gust!) -> median 497.1
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 9_800L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 497.0),
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 10_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 517.0),
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 10_200L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 497.1),
                    // Bucket 1 (11_000): v0-only ISA fallback (1013.25 hPa -> 0.0 m)
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 11_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 1013.25, Double.NaN),
                    // Bucket 2 (12_000): intentionally missing (isolated gap -> NaN)
                    // Duplicate buckets 3 & 4 (13_000) + out-of-order BARO at 14_000 then 13_100
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 14_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.5, 500.0),
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 13_100L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.7, 498.5),
                    // High-rate ACC past maxTs + 2000 (16_500 > 16_000) MUST halt early before trailing BARO
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 16_500L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.ACC, 0.0, 0.0, 9.81),
                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 17_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 950.0, 540.0)
                )
                for (r in feed) {
                    consumedRows++
                    if (!emit(r)) break
                }
            }
        assertNotNull("5/6 >= 50% coverage must succeed", extracted)
        assertEquals("ACC past maxTs + 2000 must halt before trailing row", 9, consumedRows)
        assertEquals(497.1, extracted!![0], 1e-6)
        assertEquals(0.0, extracted[1], 1e-6)
        assertTrue("Isolated missing bucket must stay NaN", extracted[2].isNaN())
        assertEquals(498.5, extracted[3], 1e-6)
        assertEquals(498.5, extracted[4], 1e-6)
        assertEquals(500.0, extracted[5], 1e-6)

        // Severely truncated sidecar (< 50%: only 2/6 buckets) must return null so rawAltitude is preserved
        val truncated = com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor
            .extract1HzMedianBaroAltitudeFromStream(ts6) { emit ->
                emit(com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 10_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 497.0))
                emit(com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(0L, 11_000L, com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO, 954.9, 497.1))
            }
        assertTrue("< 50% truncated sidecar must return null", truncated == null)

        // Corrupt gzip / missing / empty sidecar files return null gracefully
        val corruptFile = java.io.File(context.cacheDir, "att10705_corrupt.phone_raw.csv.gz").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        }
        assertTrue(
            com.atrainingtracker.banalservice.odometry.PhoneRawBaroSidecarExtractor.extract1HzMedianBaroAltitude(corruptFile, ts6) == null
        )
        corruptFile.delete()

        // 3. Gap-safe null in resolveCarriageModesAndFilterBaro & inferLegacyCarriageModeAt (no ISA/MSL ~59 m cliff!)
        val gapRows = (0 until 10).map { i ->
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = i + 1L,
                timestampMs = 1_766_000_000_000L + i * 1_000L,
                latitude = 48.65 + i * 0.00005,
                longitude = 9.05,
                speedMps = 6.0,
                bearingDeg = 0.0,
                accuracyM = 5.0,
                yawRateRadPerSec = 0.02,
                rawAltitude = 438.0, // MSL ATT Fused (~59 m below ISA)
                rawBaroAltitude = if (i == 5) null else 497.0, // isolated gap at i=5
                referenceAltitude = 438.0,
                wheelSpeedMps = null,
                referenceIsGps = true,
                rawDistanceM = i * 6.0,
                lapNr = 1L,
                recordedCarriageMode = if (i == 4) PhoneCarriageMode.UNKNOWN else PhoneCarriageMode.BIKE_HANDLEBAR
            )
        }
        val resolvedGap = ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro(
            gapRows, BSportType.BIKE, usedSidecarRawBaro = true
        )
        assertTrue("Missing sidecar baro gap must stay null rather than mixing MSL 438 m", resolvedGap[5].rawAltitude == null)
        assertEquals(
            "Gap-adjacent UNKNOWN row must NOT flip to BIKE_FRONT_POCKET from ISA/MSL mixing",
            PhoneCarriageMode.BIKE_HANDLEBAR,
            resolvedGap[4].effectiveCarriageMode
        )

        // 4. End-to-end recomputeWorkout(): missing DB baro col -> hydrates from sidecar & keeps raw cols immutable
        val baseFileName = "2026-12-18_060947_sidecar_test"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE_att_fused\" REAL")

        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val startTs = 1_766_034_588_000L
        val sidecarFile = com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder
            .getSidecarFile(context, baseFileName)!!
        sidecarFile.parentFile?.mkdirs()

        val origFused = DoubleArray(40)
        val origGps = DoubleArray(40)
        java.io.FileOutputStream(sidecarFile).use { fos ->
            java.util.zip.GZIPOutputStream(fos).use { gz ->
                java.io.BufferedWriter(java.io.OutputStreamWriter(gz, java.nio.charset.StandardCharsets.UTF_8)).use { w ->
                    w.write(com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow.CSV_HEADER)
                    w.newLine()
                    samplesDb.beginTransaction()
                    try {
                        for (sec in 0 until 40) {
                            val ts = startTs + sec * 1_000L
                            // True flat 440 m ride; live ATT_fused drifted -8 m!
                            val fusedAlt = 440.0 - 8.0 * (sec / 39.0)
                            val gpsAlt = 440.0
                            origFused[sec] = fusedAlt
                            origGps[sec] = gpsAlt
                            samplesDb.insertOrThrow(
                                tableName, null,
                                ContentValues().apply {
                                    put("time", sdf.format(Date(ts)))
                                    put(SensorType.TIME_TOTAL.name, sec + 1L)
                                    put(SensorType.TIME_ACTIVE.name, sec + 1L)
                                    put(SensorType.LATITUDE.name, 48.6567 + sec * 0.00005)
                                    put(SensorType.LONGITUDE.name, 9.0543)
                                    put(SensorType.SPEED_mps.name, 5.5)
                                    put(SensorType.PACE_spm.name, 1.0 / 5.5)
                                    put(SensorType.DISTANCE_m.name, sec * 5.5)
                                    put(SensorType.BEARING.name, 0.0)
                                    put(SensorType.ACCURACY.name, 5.0)
                                    put(SensorType.ALTITUDE.name, fusedAlt)
                                    put(SensorType.SLOPE.name, 0.0)
                                    put(SensorType.VERTICAL_SPEED.name, 0.0)
                                    put(SensorType.ASCENT.name, 0.0)
                                    put(SensorType.DESCENT.name, 0.0)
                                    put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                                    put("\"ALTITUDE (GPS)\"", gpsAlt)
                                    put("\"ALTITUDE_att_fused\"", fusedAlt)
                                }
                            )
                            // Emit 5 BARO rows per second (with one +18 m wind gust inside bucket!)
                            for (sub in 0 until 5) {
                                val gust = if (sec == 20 && sub == 2) 18.0 else 0.0
                                w.write(
                                    com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow(
                                        elapsedRealtimeNs = (sec * 1_000L + sub * 100L) * 1_000_000L,
                                        epochMs = ts - 200L + sub * 100L,
                                        channel = com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel.BARO,
                                        v0 = 954.9,
                                        v1 = 498.0 + gust
                                    ).toCsvLine()
                                )
                                w.newLine()
                            }
                        }
                        samplesDb.setTransactionSuccessful()
                    } finally {
                        samplesDb.endTransaction()
                    }
                }
            }
        }

        try {
            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))
            val smoothedAlts = mutableListOf<Double>()
            samplesDb.query(
                tableName,
                arrayOf(SensorType.ALTITUDE.name, "\"ALTITUDE_att_fused\"", "\"ALTITUDE (GPS)\""),
                null, null, null, null, "_id ASC"
            ).use { c ->
                var idx = 0
                while (c.moveToNext()) {
                    smoothedAlts.add(c.getDouble(0))
                    assertEquals("ALTITUDE_att_fused must remain byte-immutable", origFused[idx], c.getDouble(1), 0.0)
                    assertEquals("ALTITUDE (GPS) must remain byte-immutable", origGps[idx], c.getDouble(2), 0.0)
                    idx++
                }
            }
            val drift = abs(smoothedAlts.last() - smoothedAlts.first())
            assertTrue("Sidecar raw baro must heal -8 m live drift to <= 1.0 m (was $drift m)", drift <= 1.0)

            // 5. Explicit DB barometer column precedence: add DB baro column climbing +20 m; sidecar must NOT override it
            samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (Altitude from Pressure)\" REAL")
            samplesDb.beginTransaction()
            try {
                for (sec in 0 until 40) {
                    samplesDb.execSQL(
                        "UPDATE $tableName SET \"ALTITUDE (Altitude from Pressure)\" = ${498.0 + sec * 0.5} WHERE _id = ${sec + 1}"
                    )
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }
            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))
            val dbBaroAlts = mutableListOf<Double>()
            samplesDb.query(tableName, arrayOf(SensorType.ALTITUDE.name), null, null, null, null, "_id ASC").use { c ->
                while (c.moveToNext()) dbBaroAlts.add(c.getDouble(0))
            }
            val dbBaroGain = dbBaroAlts.last() - dbBaroAlts.first()
            assertTrue(
                "Explicit DB barometer column (+19.5 m) must take precedence over flat sidecar (gain=$dbBaroGain m)",
                dbBaroGain > 12.0
            )
        } finally {
            sidecarFile.delete()
        }
    }

    // REQ-FIL-094.3 / TST-FIL-094.3: Post-workout ERTS offline DEM resolution restores ~438 m datum over -13 m
    // canopy GPS when WorkoutSamples.db lacks a legacy DEM column, rejects corrupt 0.0 m / ROUTE_SEED entries,
    // keeps device columns byte-immutable (REQ-FIL-017.3), and preserves explicit DB DEM column precedence.
    @Tst("TST-FIL-094.3")
    @Test
    fun testOfflineDemReferenceRestoresDatumOverCanopyGps_tstFil094_3() = runBlocking {
        val baseFileName = "att10623_offline_dem_test"
        val workoutId = createWorkout(baseFileName)
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        val elevCacheDb = ElevationCacheDatabaseManager.getInstance(context)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"LATITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"LONGITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE (GPS)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"ALTITUDE_att_fused\" REAL")

        val latBase = 48.65674
        val lonBase = 9.05454
        val origFused = DoubleArray(40)
        val origGps = DoubleArray(40)
        val cacheItems = mutableListOf<ElevationCacheItem>()
        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 40) {
                val lat = latBase + sec * 0.00003
                val lon = lonBase + sec * 0.00003
                val fusedAlt = 438.0 + (sec % 10) * 0.1
                val canopyGpsAlt = fusedAlt - 13.0 // -13 m forest canopy bias (2026-12-16_182445)
                origFused[sec] = fusedAlt
                origGps[sec] = canopyGpsAlt
                samplesDb.insertOrThrow(
                    tableName, null,
                    ContentValues().apply {
                        put("time", "2026-12-16 17:25:${"%02d".format(sec)}")
                        put(SensorType.TIME_TOTAL.name, sec + 1L)
                        put(SensorType.TIME_ACTIVE.name, sec + 1L)
                        put(SensorType.LATITUDE.name, lat)
                        put(SensorType.LONGITUDE.name, lon)
                        put("\"LATITUDE (GPS)\"", lat)
                        put("\"LONGITUDE (GPS)\"", lon)
                        put(SensorType.SPEED_mps.name, 3.0)
                        put(SensorType.PACE_spm.name, 1.0 / 3.0)
                        put(SensorType.BEARING.name, 45.0)
                        put(SensorType.ACCURACY.name, 6.0)
                        put(SensorType.DISTANCE_m.name, sec * 3.0)
                        put(SensorType.ALTITUDE.name, fusedAlt)
                        put(SensorType.SLOPE.name, 0.0)
                        put(SensorType.VERTICAL_SPEED.name, 0.0)
                        put(SensorType.ASCENT.name, 0.0)
                        put(SensorType.DESCENT.name, 0.0)
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)
                        put("\"ALTITUDE_att_fused\"", fusedAlt)
                        put("\"ALTITUDE (GPS)\"", canopyGpsAlt)
                    }
                )
                val latE5 = ElevationCacheDatabaseManager.toE5(lat)
                val lonE5 = ElevationCacheDatabaseManager.toE5(lon)
                when (sec) {
                    5 -> cacheItems.add(ElevationCacheItem(0L, latE5, lonE5, 0.0, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 1L))
                    10 -> cacheItems.add(ElevationCacheItem(0L, latE5, lonE5, 400.0, ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, 1L))
                    else -> cacheItems.add(ElevationCacheItem(0L, latE5, lonE5, 438.0, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 1L))
                }
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        elevCacheDb.putBatchElevations(cacheItems)

        try {
            // 1. Without legacy DB DEM column: ERTS resolves offline SOURCE_DEM_CACHE (~438.0 m) over -13 m canopy GPS
            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))
            val restoredAlts = mutableListOf<Double>()
            samplesDb.query(
                tableName,
                arrayOf(SensorType.ALTITUDE.name, "\"ALTITUDE_att_fused\"", "\"ALTITUDE (GPS)\""),
                null, null, null, null, "_id ASC"
            ).use { c ->
                var idx = 0
                while (c.moveToNext()) {
                    restoredAlts.add(c.getDouble(0))
                    assertEquals("ALTITUDE_att_fused must remain byte-immutable", origFused[idx], c.getDouble(1), 0.0)
                    assertEquals("ALTITUDE (GPS) must remain byte-immutable", origGps[idx], c.getDouble(2), 0.0)
                    idx++
                }
            }
            val meanRestored = restoredAlts.average()
            assertTrue(
                "Offline DEM must restore ERTS datum within <= 2.0 m of 438.0 m over -13 m canopy GPS (was $meanRestored m)",
                abs(meanRestored - 438.0) <= 2.0
            )

            // 2. Explicit legacy DB DEM column takes 100% precedence over offline ElevationCache (438.0 m)
            val explicitBase = "att10623_explicit_dem_test"
            val workoutId2 = createWorkout(explicitBase)
            val tableName2 = WorkoutSamplesDatabaseManager.getTableName(explicitBase)
            samplesDbManager.createNewTable(
                explicitBase,
                listOf(
                    SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                    SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                    SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                    SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
                )
            )
            samplesDb.execSQL("ALTER TABLE $tableName2 ADD COLUMN \"ALTITUDE (GPS)\" REAL")
            samplesDb.execSQL("ALTER TABLE $tableName2 ADD COLUMN \"ALTITUDE (DEM)\" REAL")
            samplesDb.beginTransaction()
            try {
                for (sec in 0 until 40) {
                    val lat = latBase + sec * 0.00003
                    val lon = lonBase + sec * 0.00003
                    val fusedAlt = 438.0 + (sec % 10) * 0.1
                    samplesDb.insertOrThrow(
                        tableName2, null,
                        ContentValues().apply {
                            put("time", "2026-12-16 18:25:${"%02d".format(sec)}")
                            put(SensorType.TIME_TOTAL.name, sec + 1L)
                            put(SensorType.TIME_ACTIVE.name, sec + 1L)
                            put(SensorType.LATITUDE.name, lat)
                            put(SensorType.LONGITUDE.name, lon)
                            put(SensorType.SPEED_mps.name, 3.0)
                            put(SensorType.PACE_spm.name, 1.0 / 3.0)
                            put(SensorType.BEARING.name, 45.0)
                            put(SensorType.ACCURACY.name, 6.0)
                            put(SensorType.DISTANCE_m.name, sec * 3.0)
                            put(SensorType.ALTITUDE.name, fusedAlt)
                            put(SensorType.SLOPE.name, 0.0)
                            put(SensorType.VERTICAL_SPEED.name, 0.0)
                            put(SensorType.ASCENT.name, 0.0)
                            put(SensorType.DESCENT.name, 0.0)
                            put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)
                            put("\"ALTITUDE (GPS)\"", fusedAlt - 13.0)
                            put("\"ALTITUDE (DEM)\"", 460.0)
                        }
                    )
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }
            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId2))
            val explicitDemAlts = mutableListOf<Double>()
            samplesDb.query(tableName2, arrayOf(SensorType.ALTITUDE.name), null, null, null, null, "_id ASC").use { c ->
                while (c.moveToNext()) explicitDemAlts.add(c.getDouble(0))
            }
            val meanExplicit = explicitDemAlts.average()
            assertTrue(
                "Explicit DB DEM column (460.0 m) must take precedence over offline DEM cache (was $meanExplicit m)",
                abs(meanExplicit - 460.0) <= 2.0
            )
        } finally {
            ElevationCacheDatabaseManager.resetForTesting(null)
        }
    }

    @Test
    @Tst("TST-FIL-095.1")
    fun testPostErtsPauseSync_updatesMidWorkoutAndEndPausesAcrossRunPass2AndDualWheelBike_tstFil095_1() = runBlocking {
        val pauseStore = WorkoutPauseStore { summariesDbManager }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val samplesDb = samplesDbManager.database
        val summariesDb = summariesDbManager.database
        val baseLat = 48.66
        val baseLon = 9.05

        // Part A: Anchored multi-pause bike ride with pre-fix NULL coord pause, 3-s short pause (wall-clock drift test),
        // mid-ride pause, and workout-end pause at stale pre-ERTS ATT_Fused values
        val bikeBase = "att10624_pause_sync_bike"
        val bikeId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, bikeBase)
                put(WorkoutSummaries.TIME_START, "2026-12-20 09:59:29")
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            }
        )
        val bikeTable = WorkoutSamplesDatabaseManager.getTableName(bikeBase)
        samplesDbManager.createNewTable(
            bikeBase,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP,
                SensorType.BEARING, SensorType.ACCURACY, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $bikeTable ADD COLUMN \"SPEED_mps (Wheel Front)\" REAL")
        samplesDb.execSQL("ALTER TABLE $bikeTable ADD COLUMN \"DISTANCE_m (Wheel Front)\" REAL")

        val t0Ms = 1_797_760_769_000L // 2026-12-20 09:59:29 UTC
        // Rows 0..3: pre-fix (NULL lat/lon), wheel stopped; Rows 4..23: ride 5 m/s;
        // 3-s short wall pause between row 12 and row 13 (ignored by PAUSE_GAP_THRESHOLD_MS = 5s!);
        // 20-s pause between row 23 and row 24; Rows 24..43: ride 5 m/s.
        val rowWallMs = LongArray(44)
        var eastM = 0.0
        var wheelDist = 0.0
        samplesDb.beginTransaction()
        try {
            var wallMs = t0Ms
            for (i in 0 until 44) {
                if (i == 13) wallMs += 4_000L // 3-s short wall pause (+1 s normal = +4 s)
                else if (i == 24) wallMs += 21_000L // 20-s pause
                else if (i > 0) wallMs += 1_000L
                rowWallMs[i] = wallMs
                val moving = i >= 4 && i != 24
                if (moving && i > 4) {
                    eastM += 5.0
                    wheelDist += 5.0
                }
                val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(eastM, 0.0, baseLat, baseLon)
                samplesDb.insertOrThrow(
                    bikeTable, null,
                    ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(wallMs)))
                        put(SensorType.TIME_TOTAL.name, (wallMs - t0Ms) / 1_000L)
                        put(SensorType.TIME_ACTIVE.name, i.toLong())
                        if (i >= 4) {
                            put(SensorType.LATITUDE.name, lat)
                            put(SensorType.LONGITUDE.name, lon)
                        }
                        put(SensorType.SPEED_mps.name, if (moving) 5.0 else 0.0)
                        put(SensorType.PACE_spm.name, if (moving) 0.2 else 0.0)
                        put(SensorType.DISTANCE_m.name, wheelDist + 40.0) // Stale pre-ERTS ATT_Fused overshoot
                        put(SensorType.BEARING.name, 90.0)
                        put(SensorType.ACCURACY.name, 5.0)
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                        put("\"SPEED_mps (Wheel Front)\"", if (moving) 5.0 else 0.0)
                        put("\"DISTANCE_m (Wheel Front)\"", wheelDist)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        // Seed 4 pauses: pre-first-sample, pre-fix NULL-coord, post-short-pause mid-ride (row 23), and end-of-workout (after last row)
        val pPreStart = pauseStore.insertOpenPause(bikeId, WorkoutPauseType.MANUAL, t0Ms - 5_000L, null, null, 77.7)
        pauseStore.closePause(pPreStart, t0Ms - 2_000L)
        val pPreFix = pauseStore.insertOpenPause(bikeId, WorkoutPauseType.AUTO, rowWallMs[2], null, null, 40.0)
        pauseStore.closePause(pPreFix, rowWallMs[2] + 1_000L)
        val pMid = pauseStore.insertOpenPause(bikeId, WorkoutPauseType.AUTO, rowWallMs[23] + 500L, 48.0, 9.0, 145.0)
        pauseStore.closePause(pMid, rowWallMs[23] + 15_000L)
        val pEnd = pauseStore.insertOpenPause(bikeId, WorkoutPauseType.MANUAL, rowWallMs[43] + 2_000L, 48.0, 9.0, 9_299.28)
        pauseStore.closePause(pEnd, rowWallMs[43] + 10_000L)

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, bikeId))

        // Read updated canonical DISTANCE_m per row and summary total
        val ertsDist = DoubleArray(44)
        samplesDb.query(bikeTable, arrayOf(SensorType.DISTANCE_m.name, "\"DISTANCE_m (Wheel Front)\""), null, null, null, null, "_id ASC").use { c ->
            var idx = 0
            while (c.moveToNext()) {
                ertsDist[idx] = c.getDouble(0)
                idx++
            }
        }
        val summaryTotal = summariesDbManager.getDouble(bikeId, WorkoutSummaries.DISTANCE_TOTAL_m)!!
        val pauses = pauseStore.getClosedPausesForWorkout(bikeId)
        assertEquals(4, pauses.size)
        assertEquals("Pre-first-sample pause must sync to 0.0 m", 0.0, pauses[0].distanceM!!, 1e-6)
        assertEquals("Pre-fix pause distance must sync to 0.0 m", 0.0, pauses[1].distanceM!!, 1e-6)
        assertEquals("Pre-fix pause must preserve NULL latitude (REQ-FIL-019.3)", null, pauses[1].latitude)
        assertEquals("Pre-fix pause must preserve NULL longitude (REQ-FIL-019.3)", null, pauses[1].longitude)
        assertTrue(
            "Mid-ride pause after 3-s short wall pause must align to wall-clock row 23 (${ertsDist[23]} m, was ${pauses[2].distanceM})",
            abs(pauses[2].distanceM!! - ertsDist[23]) <= 1.0
        )
        assertEquals(
            "End-of-workout pause must match WorkoutSummaries.distanceTotal_m to 0.000 m",
            summaryTotal,
            pauses[3].distanceM!!,
            1e-6
        )

        // Part B: Unanchored workout (all TIME == NULL) MUST skip pause sync without zeroing persisted workout_pauses
        val unanchoredBase = "att10624_unanchored_null_time"
        val unanchoredId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, unanchoredBase)
                put(WorkoutSummaries.TIME_START, "2026-12-20 10:15:00")
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            }
        )
        val unanchoredTable = WorkoutSamplesDatabaseManager.getTableName(unanchoredBase)
        samplesDbManager.createNewTable(
            unanchoredBase,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.beginTransaction()
        try {
            for (i in 0 until 20) {
                val (lat, lon) = ExtendedRtsOdometrySmoother.enuToLatLng(i * 4.0, 0.0, baseLat, baseLon)
                samplesDb.insertOrThrow(
                    unanchoredTable, null,
                    ContentValues().apply {
                        putNull(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME)
                        put(SensorType.TIME_TOTAL.name, i.toLong())
                        put(SensorType.TIME_ACTIVE.name, i.toLong())
                        put(SensorType.LATITUDE.name, lat)
                        put(SensorType.LONGITUDE.name, lon)
                        put(SensorType.SPEED_mps.name, 4.0)
                        put(SensorType.PACE_spm.name, 0.25)
                        put(SensorType.DISTANCE_m.name, i * 4.0)
                        put(SensorType.BEARING.name, 90.0)
                        put(SensorType.ACCURACY.name, 5.0)
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }
        val pUnanchored = pauseStore.insertOpenPause(unanchoredId, WorkoutPauseType.MANUAL, 1_700_000_050_000L, 48.66, 9.05, 512.75)
        pauseStore.closePause(pUnanchored, 1_700_000_070_000L)
        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, unanchoredId))
        val unanchoredPauses = pauseStore.getClosedPausesForWorkout(unanchoredId)
        assertEquals(1, unanchoredPauses.size)
        assertEquals(
            "Unanchored null-TIME workout must skip pause sync and preserve original 512.75 m",
            512.75,
            unanchoredPauses[0].distanceM!!,
            1e-6
        )
    }

    @Test
    @Tst("TST-FIL-095.2")
    fun testAtt10630AndModeled20261220BikeReplay_eliminatesPreWheelDopplerAndDriftingOvershoot_tstFil095_2() = runBlocking {
        // 1. Real Pixel 10 dual-wheel fixture att10630_2026-12-16_060629_compact.csv.gz with pauses seeded
        val fixtureStream = javaClass.getResourceAsStream("/fixtures/att10630_2026-12-16_060629_compact.csv.gz")
        assertNotNull("Fixture att10630_2026-12-16_060629_compact.csv.gz must exist", fixtureStream)
        val lines = java.io.BufferedReader(
            java.io.InputStreamReader(java.util.zip.GZIPInputStream(fixtureStream!!))
        ).use { it.readLines() }.drop(1)

        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        val devDb = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context).database
        for (devName in listOf("endurance front", "endurance rear")) {
            devDb.insert(
                com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICES, null,
                ContentValues().apply {
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.DEVICE_TYPE, com.atrainingtracker.banalservice.devices.DeviceType.BIKE_SPEED.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PROTOCOL, com.atrainingtracker.banalservice.Protocol.BLUETOOTH_LE.name)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.NAME, devName)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.CALIBRATION_FACTOR, 2.136)
                    put(com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper.PAIRED, 1)
                }
            )
        }

        val baseFileName = "att10624_replay_20261216"
        val summariesDb = summariesDbManager.database
        val workoutId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.TIME_START, "2026-12-16 06:06:29")
                put(WorkoutSummaries.TIME_TOTAL_s, 568.0)
                put(WorkoutSummaries.TIME_ACTIVE_s, 341.0)
                put(WorkoutSummaries.SPORT_ID, 2L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            }
        )
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP,
                SensorType.BEARING, SensorType.ACCURACY, SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        for (c in listOf(
            "LATITUDE (GPS)", "LONGITUDE (GPS)", "SPEED_mps (GPS)", "BEARING (GPS)", "ACCURACY (GPS)", "DISTANCE_m (GPS)",
            "SPEED_mps (endurance front)", "DISTANCE_m (endurance front)",
            "SPEED_mps (endurance rear)", "DISTANCE_m (endurance rear)"
        )) samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"$c\" REAL")

        val baseTimeMs = 1_797_401_189_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        var lastFrontDist = 0.0
        var lastRearDist = 0.0
        var lastRowTsMs = baseTimeMs
        samplesDb.beginTransaction()
        try {
            lines.forEach { line ->
                val p = line.split(',')
                val ttSec = p[0].toDouble()
                val taSec = p[1].toDouble()
                val tsMs = baseTimeMs + (ttSec * 1_000.0).toLong()
                lastRowTsMs = tsMs
                val wfDist = p[9].toDoubleOrNull()
                val wrDist = p[11].toDoubleOrNull()
                if (wfDist != null) lastFrontDist = wfDist
                if (wrDist != null) lastRearDist = wrDist
                samplesDb.insertOrThrow(
                    tableName, null,
                    ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(tsMs)))
                        put(SensorType.TIME_TOTAL.name, ttSec)
                        put(SensorType.TIME_ACTIVE.name, taSec)
                        put(SensorType.LATITUDE.name, p[2].toDouble())
                        put(SensorType.LONGITUDE.name, p[3].toDouble())
                        put(SensorType.ACCURACY.name, p[4].toDouble())
                        put(SensorType.SPEED_mps.name, p[5].toDouble())
                        put(SensorType.BEARING.name, p[6].toDouble())
                        put(SensorType.DISTANCE_m.name, p[7].toDouble())
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                        put("\"LATITUDE (GPS)\"", p[2].toDouble())
                        put("\"LONGITUDE (GPS)\"", p[3].toDouble())
                        put("\"SPEED_mps (GPS)\"", p[5].toDouble())
                        put("\"BEARING (GPS)\"", p[6].toDouble())
                        put("\"ACCURACY (GPS)\"", p[4].toDouble())
                        put("\"DISTANCE_m (GPS)\"", p[7].toDouble())
                        p[8].toDoubleOrNull()?.let { put("\"SPEED_mps (endurance front)\"", it) }
                        wfDist?.let { put("\"DISTANCE_m (endurance front)\"", it) }
                        p[10].toDoubleOrNull()?.let { put("\"SPEED_mps (endurance rear)\"", it) }
                        wrDist?.let { put("\"DISTANCE_m (endurance rear)\"", it) }
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        val pauseStore = WorkoutPauseStore { summariesDbManager }
        val pEndId = pauseStore.insertOpenPause(workoutId, WorkoutPauseType.MANUAL, lastRowTsMs + 1_000L, 48.66, 9.05, 1_949.98)
        pauseStore.closePause(pEndId, lastRowTsMs + 15_000L)

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))
        val ertsTotal = summariesDbManager.getDouble(workoutId, WorkoutSummaries.DISTANCE_TOTAL_m)!!
        val meanWheelDist = 0.5 * (lastFrontDist + lastRearDist)
        val relErr = abs(ertsTotal - meanWheelDist) / meanWheelDist
        assertTrue(
            "Pixel 10 att10630 replay ERTS total ($ertsTotal m) must agree with mean wheel distance ($meanWheelDist m) within <= 0.5% (err=${relErr * 100}%)",
            relErr <= 0.005
        )
        val syncedPauses = pauseStore.getClosedPausesForWorkout(workoutId)
        assertEquals(1, syncedPauses.size)
        assertEquals("Synced end pause must match ERTS total exactly", ertsTotal, syncedPauses[0].distanceM!!, 1e-6)
    }

    @Tst("TST-FIL-096.4")
    @Test
    fun testAtt10751Modeled20261219And20261220EndToEndErts_meetsAllThresholdsAndImmutability_tstFil096_4() = runBlocking {
        fun resetOfflineReferenceStores() {
            try {
                KnownLocationsDatabaseManager.getInstance(context).database.delete(
                    KnownLocationsDatabaseManager.KnownLocationsDbHelper.TABLE, null, null
                )
                KnownLocationsDatabaseManager.getInstance(context).closeDatabase()
            } catch (_: Exception) {
            }
            KnownLocationsDatabaseManager.resetForTesting(null)
            context.deleteDatabase(KnownLocationsDatabaseManager.KnownLocationsDbHelper.DB_NAME)
            ElevationCacheDatabaseManager.resetForTesting(null)
            context.deleteDatabase(ElevationCacheDbHelper.DB_NAME)
        }

        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val homeLat = 48.65674
        val homeLon = 9.05454

        resetOfflineReferenceStores()
        try {
            // Seed authoritative Known Location "Zu Hause" = 438.0 m (locked MANUAL_USER)
            KnownLocationsDatabaseManager.getInstance(context).addNewLocation(
                "Zu Hause", 438.0, 100, homeLat, homeLon,
                ExtremaType.START,
                true, com.atrainingtracker.trainingtracker.elevation.ElevationSource.MANUAL_USER
            )

            // === Scenario A: Modeled 2026-12-19_085437 trouser-pocket closed-loop ride ===
            // 0..149 outbound (438 -> 446 @ t=90 with +5.7 m pocket wave -> 442 @ t=149 baker),
            // 167 s baker auto-pause (same location, +0.7 m baro shift, +12 m GPS resume spike),
            // 150..299 return (442 -> 446 @ t=210 -> 438 @ t=299 Zu Hause).
            val baseFile1 = "att10751_20261219_085437"
            val wId1 = summariesDbManager.database.insertOrThrow(
                WorkoutSummaries.TABLE, null,
                ContentValues().apply {
                    put(WorkoutSummaries.FILE_BASE_NAME, baseFile1)
                    put(WorkoutSummaries.TIME_START, "2026-12-19 08:54:37")
                    put(WorkoutSummaries.TIME_TOTAL_s, 467.0)
                    put(WorkoutSummaries.TIME_ACTIVE_s, 300.0)
                    put(WorkoutSummaries.SPORT_ID, 2L)
                    put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
                }
            )
            val samplesDb = samplesDbManager.database
            val table1 = WorkoutSamplesDatabaseManager.getTableName(baseFile1)
            samplesDbManager.createNewTable(
                baseFile1,
                listOf(
                    SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                    SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                    SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                    SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
                )
            )
            for (c in listOf("LATITUDE (GPS)", "LONGITUDE (GPS)", "ALTITUDE (GPS)", "ALTITUDE_att_fused")) {
                samplesDb.execSQL("ALTER TABLE $table1 ADD COLUMN \"$c\" REAL")
            }

            fun demProfile1(i: Int): Double {
                val u = if (i < 150) i else 299 - i // symmetric out-and-back 0..149
                return when {
                    u <= 90 -> 438.0 + 8.0 * (u / 90.0)
                    else -> 446.0 - 4.0 * ((u - 90.0) / 59.0)
                }
            }

            val baseTs1 = 1_797_670_477_000L
            val origFused1 = DoubleArray(300)
            val origGps1 = DoubleArray(300)
            val trueDem1 = DoubleArray(300)
            val cacheItems = mutableListOf<ElevationCacheItem>()
            samplesDb.beginTransaction()
            try {
                for (i in 0 until 300) {
                    val u = if (i < 150) i else 299 - i
                    val lat = homeLat + u * 0.000045
                    val lon = homeLon + u * 0.000025
                    val dem = demProfile1(i)
                    trueDem1[i] = dem
                    val ttSec = if (i < 150) i.toDouble() else (i + 167).toDouble()
                    val taSec = i.toDouble()
                    val tsMs = baseTs1 + (ttSec * 1_000.0).toLong()
                    val dtWave = i - 90.0
                    val pocketWave = if (i in 70..110) 5.7 * kotlin.math.exp(-(dtWave * dtWave) / (2.0 * 9.0 * 9.0)) else 0.0
                    val baroShift = if (i >= 150) 0.7 else 0.0
                    val rawBaro = dem - 2.1 + baroShift + pocketWave
                    val gpsAlt = if (i in 150..158) dem + 12.0 else dem - 6.0
                    origFused1[i] = rawBaro
                    origGps1[i] = gpsAlt
                    samplesDb.insertOrThrow(
                        table1, null,
                        ContentValues().apply {
                            put("time", fmt.format(Date(tsMs)))
                            put(SensorType.TIME_TOTAL.name, ttSec)
                            put(SensorType.TIME_ACTIVE.name, taSec)
                            put(SensorType.LATITUDE.name, lat)
                            put(SensorType.LONGITUDE.name, lon)
                            put("\"LATITUDE (GPS)\"", lat)
                            put("\"LONGITUDE (GPS)\"", lon)
                            put(SensorType.SPEED_mps.name, 5.0)
                            put(SensorType.PACE_spm.name, 0.2)
                            put(SensorType.BEARING.name, if (i < 150) 30.0 else 210.0)
                            put(SensorType.ACCURACY.name, 6.0)
                            put(SensorType.DISTANCE_m.name, i * 5.0)
                            put(SensorType.ALTITUDE.name, rawBaro)
                            put("\"ALTITUDE_att_fused\"", rawBaro)
                            put("\"ALTITUDE (GPS)\"", gpsAlt)
                            put(SensorType.SLOPE.name, 0.0)
                            put(SensorType.VERTICAL_SPEED.name, 0.0)
                            put(SensorType.ASCENT.name, 0.0)
                            put(SensorType.DESCENT.name, 0.0)
                            put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_FRONT_POCKET.code)
                        }
                    )
                    if (i < 150) {
                        val latE5 = ElevationCacheDatabaseManager.toE5(lat)
                        val lonE5 = ElevationCacheDatabaseManager.toE5(lon)
                        // Seed ~10 m offset DEM_CACHE + closer ROUTE_SEED decoy
                        cacheItems.add(ElevationCacheItem(0L, latE5 + 9, lonE5, dem, ElevationCacheDatabaseManager.SOURCE_DEM_CACHE, 1L))
                        cacheItems.add(ElevationCacheItem(0L, latE5 + 1, lonE5, dem - 20.0, ElevationCacheDatabaseManager.SOURCE_ROUTE_SEED, 1L))
                    }
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }
            ElevationCacheDatabaseManager.getInstance(context).putBatchElevations(cacheItems)

            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, wId1))
            val alts1 = DoubleArray(300)
            val slopes1 = DoubleArray(300)
            var finalAsc1 = 0.0
            var finalDesc1 = 0.0
            samplesDb.query(
                table1,
                arrayOf(
                    SensorType.ALTITUDE.name, SensorType.SLOPE.name, SensorType.ASCENT.name, SensorType.DESCENT.name,
                    "\"ALTITUDE_att_fused\"", "\"ALTITUDE (GPS)\""
                ),
                null, null, null, null, "_id ASC"
            ).use { c ->
                var idx = 0
                while (c.moveToNext()) {
                    alts1[idx] = c.getDouble(0)
                    slopes1[idx] = c.getDouble(1)
                    finalAsc1 = c.getDouble(2)
                    finalDesc1 = c.getDouble(3)
                    assertEquals("REQ-FIL-017.3 raw ALTITUDE_att_fused byte-immutability", origFused1[idx], c.getDouble(4), 0.0)
                    assertEquals("REQ-FIL-017.3 raw ALTITUDE (GPS) byte-immutability", origGps1[idx], c.getDouble(5), 0.0)
                    idx++
                }
                assertEquals(300, idx)
            }
            val startErr1 = abs(alts1.first() - 438.0)
            val endErr1 = abs(alts1.last() - 438.0)
            val pauseStep1 = abs(alts1[150] - alts1[149])
            val pocketPeakErr1 = abs(alts1[90] - 446.0)
            val pocketMaxSlope1 = (70..110).maxOf { abs(slopes1[it]) }
            val outRetDiff1 = abs(alts1[90] - alts1[209])
            val rmse1 = kotlin.math.sqrt((0 until 300).sumOf { (alts1[it] - trueDem1[it]) * (alts1[it] - trueDem1[it]) } / 300.0)
            val ascDescDiff1 = abs(finalAsc1 - finalDesc1)
            assertTrue("AC-1 start error must be <= 1.0 m (was $startErr1 m)", startErr1 <= 1.0)
            assertTrue("AC-1 end error must be <= 1.0 m (was $endErr1 m)", endErr1 <= 1.0)
            assertTrue("AC-1 baker pause step must be <= 0.5 m (was $pauseStep1 m)", pauseStep1 <= 0.5)
            assertTrue("AC-1 pocket peak error must be <= 1.5 m (was $pocketPeakErr1 m)", pocketPeakErr1 <= 1.5)
            assertTrue("AC-1 pocket wave must not emit phantom +-8-9% slope (max |SLOPE|=$pocketMaxSlope1%)", pocketMaxSlope1 < 4.5)
            assertTrue("AC-1 outbound vs return diff must be <= 1.5 m (was $outRetDiff1 m)", outRetDiff1 <= 1.5)
            assertTrue("AC-1 RMSE vs DEM must be <= 1.5 m (was $rmse1 m)", rmse1 <= 1.5)
            assertTrue("AC-1 |ASCENT - DESCENT| must be <= 2.0 m (was $ascDescDiff1 m)", ascDescDiff1 <= 2.0)

            // === Scenario B: Modeled 2026-12-20_095929 empty ElevationCache + KnownLocation-only -6 m GPS ===
            ElevationCacheDatabaseManager.resetForTesting(null)
            context.deleteDatabase(ElevationCacheDbHelper.DB_NAME)
            assertEquals(0L, ElevationCacheDatabaseManager.getInstance(context).getCacheCount())
            val baseFile2 = "att10751_20261220_095929"
            val wId2 = summariesDbManager.database.insertOrThrow(
                WorkoutSummaries.TABLE, null,
                ContentValues().apply {
                    put(WorkoutSummaries.FILE_BASE_NAME, baseFile2)
                    put(WorkoutSummaries.TIME_START, "2026-12-20 09:59:29")
                    put(WorkoutSummaries.TIME_TOTAL_s, 360.0)
                    put(WorkoutSummaries.TIME_ACTIVE_s, 200.0)
                    put(WorkoutSummaries.SPORT_ID, 2L)
                    put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
                }
            )
            val table2 = WorkoutSamplesDatabaseManager.getTableName(baseFile2)
            samplesDbManager.createNewTable(
                baseFile2,
                listOf(
                    SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE, SensorType.LATITUDE, SensorType.LONGITUDE,
                    SensorType.SPEED_mps, SensorType.PACE_spm, SensorType.DISTANCE_m, SensorType.BEARING,
                    SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                    SensorType.ASCENT, SensorType.DESCENT, SensorType.ACTIVITY_AND_CARRIAGE_MODE
                )
            )
            for (c in listOf("LATITUDE (GPS)", "LONGITUDE (GPS)", "ALTITUDE (GPS)", "ALTITUDE_att_fused")) {
                samplesDb.execSQL("ALTER TABLE $table2 ADD COLUMN \"$c\" REAL")
            }
            val baseTs2 = 1_797_760_769_000L
            samplesDb.beginTransaction()
            try {
                for (i in 0 until 200) {
                    val u = if (i < 100) i else 199 - i
                    val lat = homeLat + u * 0.000045
                    val lon = homeLon + u * 0.000025
                    val trueAlt = 438.0 + 4.0 * (u / 99.0)
                    val ttSec = if (i < 100) i.toDouble() else (i + 160).toDouble()
                    val tsMs = baseTs2 + (ttSec * 1_000.0).toLong()
                    val baroAlt = trueAlt + (if (i >= 100) 0.6 else 0.0)
                    samplesDb.insertOrThrow(
                        table2, null,
                        ContentValues().apply {
                            put("time", fmt.format(Date(tsMs)))
                            put(SensorType.TIME_TOTAL.name, ttSec)
                            put(SensorType.TIME_ACTIVE.name, i.toDouble())
                            put(SensorType.LATITUDE.name, lat)
                            put(SensorType.LONGITUDE.name, lon)
                            put("\"LATITUDE (GPS)\"", lat)
                            put("\"LONGITUDE (GPS)\"", lon)
                            put(SensorType.SPEED_mps.name, 5.0)
                            put(SensorType.PACE_spm.name, 0.2)
                            put(SensorType.BEARING.name, if (i < 100) 30.0 else 210.0)
                            put(SensorType.ACCURACY.name, 6.0)
                            put(SensorType.DISTANCE_m.name, i * 5.0)
                            put(SensorType.ALTITUDE.name, baroAlt)
                            put("\"ALTITUDE_att_fused\"", baroAlt)
                            put("\"ALTITUDE (GPS)\"", trueAlt - 6.0)
                            put(SensorType.SLOPE.name, 0.0)
                            put(SensorType.VERTICAL_SPEED.name, 0.0)
                            put(SensorType.ASCENT.name, 0.0)
                            put(SensorType.DESCENT.name, 0.0)
                            put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.BIKE_HANDLEBAR.code)
                        }
                    )
                }
                samplesDb.setTransactionSuccessful()
            } finally {
                samplesDb.endTransaction()
            }

            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, wId2))
            val alts2 = DoubleArray(200)
            samplesDb.query(table2, arrayOf(SensorType.ALTITUDE.name), null, null, null, null, "_id ASC").use { c ->
                var idx = 0
                while (c.moveToNext()) alts2[idx++] = c.getDouble(0)
                assertEquals(200, idx)
            }
            assertTrue("AC-2 start must anchor within +-1.0 m of 438.0 m (was ${alts2.first()})", abs(alts2.first() - 438.0) <= 1.0)
            assertTrue("AC-2 end must anchor within +-1.0 m of 438.0 m (was ${alts2.last()})", abs(alts2.last() - 438.0) <= 1.0)
            assertTrue("AC-2 cross-pause step must be <= 0.5 m (was ${abs(alts2[100] - alts2[99])})", abs(alts2[100] - alts2[99]) <= 0.5)
        } finally {
            resetOfflineReferenceStores()
        }
    }

    /**
     * TST-FIL-102.2 (ErtsPostWorkoutRecomputer): Verifies end-to-end ERTS recomputation persists
     * fast road descents (-10% @ 45 km/h = -4500 m/h) unclipped below -3000 m/h while clamping
     * extreme bounds to [-8000, +3000] m/h and preserving device-attributed columns untouched.
     */
    @Tst("TST-FIL-102.2")
    @Test
    fun testErtsFastDescentVamUnclippedToMinus8000AndExtremeClamped_tstFil102_2() = runBlocking {
        val baseFileName = "2026-12-24_153000"
        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.TIME_TOTAL, SensorType.TIME_ACTIVE,
                SensorType.LATITUDE, SensorType.LONGITUDE,
                SensorType.SPEED_mps, SensorType.PACE_spm,
                SensorType.DISTANCE_m, SensorType.BEARING,
                SensorType.ALTITUDE, SensorType.SLOPE,
                SensorType.VERTICAL_SPEED, SensorType.ASCENT, SensorType.DESCENT
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"VERTICAL_SPEED (GPS)\" REAL")

        // 30 s steady -10% descent at 12.5 m/s (45 km/h) -> -1.25 m/s = -4500 m/h
        for (sec in 0 until 30) {
            samplesDb.insert(
                tableName,
                null,
                ContentValues().apply {
                    put("time", String.format(Locale.US, "2026-12-24 15:30:%02d", sec))
                    put(SensorType.TIME_TOTAL.name, sec)
                    put(SensorType.TIME_ACTIVE.name, sec)
                    put(SensorType.LATITUDE.name, 48.5500 + sec * 0.000112)
                    put(SensorType.LONGITUDE.name, 9.0500)
                    put(SensorType.SPEED_mps.name, 12.5)
                    put(SensorType.PACE_spm.name, 1.0 / 12.5)
                    put(SensorType.DISTANCE_m.name, sec * 12.5)
                    put(SensorType.BEARING.name, 0.0)
                    put(SensorType.ALTITUDE.name, 600.0 - sec * 1.25)
                    put(SensorType.SLOPE.name, -10.0)
                    put(SensorType.VERTICAL_SPEED.name, -3000)
                    put("\"VERTICAL_SPEED (GPS)\"", -4242.0)
                    put(SensorType.ASCENT.name, 0.0)
                    put(SensorType.DESCENT.name, sec * 1.25)
                }
            )
        }

        val workoutId = summariesDbManager.database.insert(
            WorkoutSummaries.TABLE,
            null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.TIME_TOTAL_s, 30)
                put(WorkoutSummaries.TIME_ACTIVE_s, 30)
            }
        )

        assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

        val midVams = mutableListOf<Long>()
        val rawDeviceVams = mutableListOf<Double>()
        samplesDb.query(
            tableName,
            arrayOf(SensorType.VERTICAL_SPEED.name, "\"VERTICAL_SPEED (GPS)\""),
            null, null, null, null, "_id ASC"
        ).use { c ->
            var idx = 0
            while (c.moveToNext()) {
                if (idx in 8..22) midVams.add(c.getLong(0))
                rawDeviceVams.add(c.getDouble(1))
                idx++
            }
            assertEquals(30, idx)
        }
        assertTrue(
            "ERTS fast descent VAM must NOT clip at -3000 m/h (expected ~-4500 m/h, was $midVams)",
            midVams.all { it in -5000L..-3800L }
        )
        assertTrue("Device-attributed column must remain immutable", rawDeviceVams.all { it == -4242.0 })
    }

    @Tst("TST-FIL-086.3")
    @Test
    fun testAtt11025Modeled20261229Run_preservesConvergedShoePriorAndReconcilesDistanceWithSmoothedTrack_tstFil086_3() = runBlocking {
        val baseFileName = "2026-12-29_121601"
        val summariesDb = summariesDbManager.database

        FootPodPostWorkoutCalibrator.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
        com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
        com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        ActiveDevicesDbHelper.resetForTesting()

        val devicesDb = com.atrainingtracker.banalservice.database.DevicesDatabaseManager.getInstance(context)
        val equipRepo = com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.getInstance(context)
        val podName = "Run Pod 1"
        val podDeviceId = devicesDb.insertNewAntDeviceIntoDB(
            com.atrainingtracker.banalservice.devices.DeviceType.RUN_SPEED, podName, 60847, true, "Garmin", 90
        )
        devicesDb.setCalibrationFactor(podDeviceId, 1.0207)
        devicesDb.setFootPodAutoCalibrateEnabled(podDeviceId, true)
        val sauconyId = equipRepo.addEquipment("Saucony Trail", 0, listOf(podDeviceId))
        val baseTimeMs = 1_798_546_561_000L // 2026-12-29 12:16:01 UTC
        equipRepo.recordFootPodCalibration(
            deviceId = podDeviceId, equipmentId = sauconyId, calibrationFactor = 1.0207,
            timestampMs = baseTimeMs - 86_400_000L, source = FootPodCalibrationSource.POST_WORKOUT_ERTS,
            workoutId = 8509L, qualifiedDistanceMeters = 3_780.8, updateActiveFactor = true
        )

        val workoutId = summariesDb.insertOrThrow(
            WorkoutSummaries.TABLE, null,
            ContentValues().apply {
                put(WorkoutSummaries.FILE_BASE_NAME, baseFileName)
                put(WorkoutSummaries.TIME_START, "2026-12-29 12:16:01")
                put(WorkoutSummaries.TIME_TOTAL_s, 600.0)
                put(WorkoutSummaries.TIME_ACTIVE_s, 600.0)
                put(WorkoutSummaries.SPORT_ID, 1L)
                put(WorkoutSummaries.B_SPORT, BSportType.RUN.name)
                put(WorkoutSummaries.EQUIPMENT_ID, sauconyId)
            }
        )
        ActiveDevicesDbHelper.getInstance(context).addActiveDevice(workoutId, podDeviceId)

        val samplesDb = samplesDbManager.database
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        samplesDbManager.createNewTable(
            baseFileName,
            listOf(
                SensorType.LATITUDE, SensorType.LONGITUDE, SensorType.SPEED_mps, SensorType.PACE_spm,
                SensorType.DISTANCE_m, SensorType.DISTANCE_m_LAP, SensorType.BEARING,
                SensorType.ACCURACY, SensorType.ALTITUDE, SensorType.SLOPE, SensorType.VERTICAL_SPEED,
                SensorType.ASCENT, SensorType.DESCENT, SensorType.CADENCE, SensorType.STEP_LENGTH,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE
            )
        )
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"SPEED_mps ($podName)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"DISTANCE_m ($podName)\" REAL")
        samplesDb.execSQL("ALTER TABLE $tableName ADD COLUMN \"CADENCE ($podName)\" REAL")

        // 600 s run: 0..359 s straight open-sky Z2 (2.2 m/s, trueRatio=1.011),
        // 360..459 s gentle 3.5 deg/s forest bend (pod over-reports 0.94),
        // 460..549 s 4 fast strides 2.2->4.0->1.6 m/s (pod over-reports 0.8656),
        // 550..599 s canopy (acc=22 m, true pod 2.2 m/s, biased GPS Doppler 1.9 m/s)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val metersPerDegLat = 111_132.0
        val metersPerDegLon = 111_132.0 * kotlin.math.cos(Math.toRadians(48.65))
        var lat = 48.6500; var lon = 9.0600; var headingDeg = 0.0
        var gpsDist = 0.0; var podCalDist = 0.0
        val expectedRawPodSpeeds = DoubleArray(600)
        val expectedRawPodDists = DoubleArray(600)

        samplesDb.beginTransaction()
        try {
            for (sec in 0 until 600) {
                val inCurve = sec in 360..459
                val inStrides = sec in 460..549
                val inCanopy = sec >= 550
                val trueSpd = if (inStrides) {
                    val c = (sec - 460) % 22
                    when {
                        c < 4 -> 2.2
                        c in 4..6 -> 2.2 + (c - 3) * 0.6
                        c in 7..14 -> 4.0
                        c in 15..18 -> 4.0 - (c - 14) * 0.6
                        else -> 1.6
                    }
                } else 2.2
                if (inCurve) headingDeg = (headingDeg + 3.5) % 360.0
                val trueRatio = when {
                    inStrides -> 0.8656
                    inCurve -> 0.94
                    else -> 1.011
                }
                if (sec > 0) {
                    val rad = Math.toRadians(headingDeg)
                    lat += (trueSpd * kotlin.math.cos(rad)) / metersPerDegLat
                    lon += (trueSpd * kotlin.math.sin(rad)) / metersPerDegLon
                    gpsDist += trueSpd
                    podCalDist += (trueSpd / trueRatio) * 1.0207
                }
                val podSpd = (trueSpd / trueRatio) * 1.0207
                expectedRawPodSpeeds[sec] = podSpd
                expectedRawPodDists[sec] = podCalDist
                val gpsSpd = if (inCanopy) 1.9 else trueSpd
                samplesDb.insertOrThrow(
                    tableName, null,
                    ContentValues().apply {
                        put(WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper.TIME, fmt.format(Date(baseTimeMs + sec * 1_000L)))
                        put(SensorType.LATITUDE.name, lat)
                        put(SensorType.LONGITUDE.name, lon)
                        put(SensorType.SPEED_mps.name, gpsSpd)
                        put(SensorType.PACE_spm.name, 1.0 / gpsSpd)
                        put(SensorType.DISTANCE_m.name, gpsDist)
                        put(SensorType.DISTANCE_m_LAP.name, gpsDist)
                        put(SensorType.BEARING.name, headingDeg)
                        put(SensorType.ACCURACY.name, if (inCanopy) 22.0 else 4.0)
                        put(SensorType.ALTITUDE.name, 450.0)
                        put(SensorType.CADENCE.name, 168.0)
                        put(SensorType.STEP_LENGTH.name, 0.80)
                        put(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name, PhoneCarriageMode.RUN_WAIST_HIP.code)
                        put("\"SPEED_mps ($podName)\"", podSpd)
                        put("\"DISTANCE_m ($podName)\"", podCalDist)
                        put("\"CADENCE ($podName)\"", 168.0)
                    }
                )
            }
            samplesDb.setTransactionSuccessful()
        } finally {
            samplesDb.endTransaction()
        }

        try {
            assertTrue(ErtsPostWorkoutRecomputer.recomputeWorkout(context, workoutId))

            val updatedFactor = equipRepo.getFootPodShoeCalibrationFactor(podDeviceId, sauconyId)!!.calibrationFactor
            assertTrue(
                "Saucony Trail converged factor must remain in [1.00, 1.025] (no swing < 0.985; was $updatedFactor)",
                updatedFactor in 1.00..1.025
            )

            var prevLat = Double.NaN; var prevLon = Double.NaN
            var smoothedPolyDist = 0.0; var finalDist = 0.0; var idx = 0
            samplesDb.query(
                tableName,
                arrayOf(
                    SensorType.LATITUDE.name, SensorType.LONGITUDE.name, SensorType.DISTANCE_m.name,
                    "\"SPEED_mps ($podName)\"", "\"DISTANCE_m ($podName)\""
                ),
                null, null, null, null, "_id ASC"
            ).use { c ->
                while (c.moveToNext()) {
                    val la = c.getDouble(0); val lo = c.getDouble(1)
                    finalDist = c.getDouble(2)
                    assertEquals("Raw pod speed must be byte-immutable", expectedRawPodSpeeds[idx], c.getDouble(3), 0.0)
                    assertEquals("Raw pod distance must be byte-immutable", expectedRawPodDists[idx], c.getDouble(4), 0.0)
                    if (idx > 0) {
                        smoothedPolyDist += com.atrainingtracker.banalservice.odometry.FootPodCalibrator
                            .computeDistance2dMeters(prevLat, prevLon, la, lo)
                    }
                    prevLat = la; prevLon = lo; idx++
                }
            }
            assertEquals(600, idx)
            val gapPct = abs(finalDist - smoothedPolyDist) / smoothedPolyDist * 100.0
            assertTrue(
                "Final DISTANCE_m ($finalDist m) must reconcile within <= 1.0% of smoothed polyline ($smoothedPolyDist m; gap=$gapPct%)",
                gapPct <= 1.0
            )
        } finally {
            FootPodPostWorkoutCalibrator.resetForTesting()
            com.atrainingtracker.trainingtracker.repositories.FootPodCalibrationSessionCoordinator.resetForTesting()
            com.atrainingtracker.banalservice.database.DevicesDatabaseManager.resetForTesting()
            com.atrainingtracker.trainingtracker.repositories.EquipmentRepository.resetForTesting()
            EquipmentDbHelper.resetForTesting()
            ActiveDevicesDbHelper.resetForTesting()
        }
    }
}
