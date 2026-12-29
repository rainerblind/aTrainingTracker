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
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.testutil.MockCursorFactory
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricType
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit verification for [WorkoutRepository.getWorkoutTelemetryPoints] (REQ-UI-235 / TST-UI-194.1 / ATT-2006).
 */
class WorkoutRepositoryTelemetryTest {

    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
    private val mockSamplesDb = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
    private val mockSqliteDb = mockk<SQLiteDatabase>(relaxed = true)
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkConstructor(IntentFilter::class)
        every { anyConstructed<IntentFilter>().addAction(any()) } returns Unit

        mockkStatic(LocalBroadcastManager::class)
        val mockLbm = mockk<LocalBroadcastManager>(relaxed = true)
        every { LocalBroadcastManager.getInstance(any()) } returns mockLbm

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkConstructor(com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper::class)
        every { anyConstructed<com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper>().getStravaActivityData(any()) } returns null

        mockkConstructor(com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider::class)
        every { anyConstructed<com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusDataProvider>().createGroupData(any(), any()) } returns mockk(relaxed = true)

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb

        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesDb
        every { mockSamplesDb.database } returns mockSqliteDb

        @OptIn(ExperimentalCoroutinesApi::class)
        val unconfined = UnconfinedTestDispatcher()
        repository = WorkoutRepository(
            context = mockApplication,
            ioDispatcher = unconfined,
            defaultDispatcher = unconfined
        )
    }

    @After
    fun tearDown() {
        repository.cancel()
        WorkoutRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    fun testExtractTelemetryPoints_whenNoTableOrBaseName_returnsEmptyList() = runBlocking {
        every { mockSummariesDb.getBaseFileName(1L) } returns null
        val resultNullBase = repository.getWorkoutTelemetryPoints(1L)
        assertTrue(resultNullBase.isEmpty())

        every { mockSummariesDb.getBaseFileName(2L) } returns "2026-10-02-12-00-00"
        every { mockSamplesDb.existsTable("2026-10-02-12-00-00") } returns false
        val resultNoTable = repository.getWorkoutTelemetryPoints(2L)
        assertTrue(resultNoTable.isEmpty())
    }

    @Test
    fun testExtractTelemetryPoints_whenNoGpsCoordinates_returnsValidTimeDomainPoints() = runBlocking {
        val baseFileName = "2026-10-02-12-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(100L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            SensorType.POWER.name,
            SensorType.SPEED_mps.name
        )
        val rows = listOf(
            listOf(0L, 120, 180, 5.0),
            listOf(1L, 122, 185, 5.2),
            listOf(2L, 125, 190, 5.1)
        )
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(100L)
        assertEquals(3, points.size)
        assertEquals(0L, points[0].timeSec)
        assertEquals(120, points[0].hr)
        assertEquals(180, points[0].power)
        assertEquals(5.0, points[0].speedMps ?: 0.0, 0.001)
        assertEquals(0.0, points[0].distance, 0.0)
        assertEquals(LatLng(0.0, 0.0), points[0].latLng)
    }

    @Test
    fun testExtractTelemetryPoints_populatesHeartRateAndPower_withZeroDistance() = runBlocking {
        val baseFileName = "2026-10-02-13-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(200L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            SensorType.POWER.name
        )
        val rows = listOf(
            listOf(10L, 145, 220),
            listOf(20L, 150, 230)
        )
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(200L)
        assertEquals(2, points.size)
        assertEquals(145, points[0].hr)
        assertEquals(220, points[0].power)
        assertEquals(0.0, points[0].distance, 0.0)
        assertEquals(LatLng(0.0, 0.0), points[0].latLng)
        assertNull(points[0].altitude)
    }

    @Test
    fun testExtractTelemetryPoints_decimatesWhenOver800Points() = runBlocking {
        val baseFileName = "2026-10-02-14-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(300L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name
        )
        // 1600 samples
        val rows = (0 until 1600).map { i ->
            listOf(i.toLong(), 100 + (i % 60))
        }
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(300L)
        assertTrue("Points size should be <= 801, was ${points.size}", points.size <= 801)
        assertEquals("First point must be preserved", 0L, points.first().timeSec)
        assertEquals("Last point must be preserved", 1599L, points.last().timeSec)
    }

    @Test
    fun testExtractTelemetryPoints_populatesAltitude_whenPresentInSamplesDb() = runBlocking {
        val baseFileName = "2026-10-02-15-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(400L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            SensorType.ALTITUDE.name
        )
        val rows = listOf(
            listOf(0L, 130, 450.5),
            listOf(1L, 132, 452.0),
            listOf(2L, 135, 455.2)
        )
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(400L)
        assertEquals(3, points.size)
        assertEquals(450.5, points[0].altitude!!, 0.001)
        assertEquals(452.0, points[1].altitude!!, 0.001)
        assertEquals(455.2, points[2].altitude!!, 0.001)
    }

    @Test
    fun testExtractTelemetryPoints_ingestsPointsWithOnlyAltitude_whenHrPowerSpeedAbsent() = runBlocking {
        val baseFileName = "2026-10-02-16-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(500L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.ALTITUDE.name
        )
        val rows = listOf(
            listOf(0L, 510.0),
            listOf(10L, 515.5)
        )
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(500L)
        assertEquals(2, points.size)
        assertEquals(0L, points[0].timeSec)
        assertEquals(510.0, points[0].altitude!!, 0.001)
        assertNull(points[0].hr)
        assertNull(points[0].power)
        assertNull(points[0].speedMps)
        assertEquals(10L, points[1].timeSec)
        assertEquals(515.5, points[1].altitude!!, 0.001)
    }

    @Test
    fun testExtractTelemetryPoints_retainsSeaLevelZeroAltitude_withoutHrPowerSpeed() = runBlocking {
        val baseFileName = "2026-10-02-19-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(800L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val columns = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.ALTITUDE.name
        )
        val rows = listOf(
            listOf(0L, 0.0),
            listOf(10L, 0.0)
        )
        val cursor = MockCursorFactory.create(columns, rows)
        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns cursor

        val points = repository.getWorkoutTelemetryPoints(800L)
        assertEquals(2, points.size)
        assertEquals(0L, points[0].timeSec)
        assertEquals(0.0, points[0].altitude!!, 0.001)
        assertEquals(10L, points[1].timeSec)
        assertEquals(0.0, points[1].altitude!!, 0.001)
    }

    @Test
    fun testGetWorkoutTrackPoints_usesExplicitColumnProjection() = runBlocking {
        val baseFileName = "2026-10-02-17-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(600L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val pragmaCursor = MockCursorFactory.create(
            listOf("name"),
            listOf(
                listOf(TrackType.BEST.latitudeColumn),
                listOf(TrackType.BEST.longitudeColumn),
                listOf(SensorType.ALTITUDE.name),
                listOf(SensorType.DISTANCE_m.name),
                listOf(SensorType.TIME_ACTIVE.name)
            )
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        val dataCursor = MockCursorFactory.create(
            listOf(
                TrackType.BEST.latitudeColumn,
                TrackType.BEST.longitudeColumn,
                SensorType.ALTITUDE.name,
                SensorType.DISTANCE_m.name,
                SensorType.TIME_ACTIVE.name
            ),
            listOf(
                listOf(48.137, 11.575, 520.0, 100.0, 10L),
                listOf(48.138, 11.576, 522.0, 200.0, 20L)
            )
        )
        val capturedProjection = slot<Array<String>>()
        every { mockSqliteDb.query(tableName, capture(capturedProjection), null, null, null, null, null) } returns dataCursor

        val points = repository.getWorkoutTrackPoints(600L, TrackType.BEST)
        assertEquals(2, points.size)
        assertEquals(48.137, points[0].latLng.latitude, 0.0001)
        assertEquals(11.575, points[0].latLng.longitude, 0.0001)
        assertTrue(capturedProjection.captured.contains(WorkoutRepository.quoteSqlIdentifier(TrackType.BEST.latitudeColumn)))
        assertTrue(capturedProjection.captured.contains(WorkoutRepository.quoteSqlIdentifier(TrackType.BEST.longitudeColumn)))
    }

    @Test
    fun testLoadWorkoutDetailTelemetry_singlePassConsolidation() = runBlocking {
        val baseFileName = "2026-10-02-18-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(700L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val pragmaCursor = MockCursorFactory.create(
            listOf("name"),
            listOf(
                listOf(TrackType.BEST.latitudeColumn),
                listOf(TrackType.BEST.longitudeColumn),
                listOf(SensorType.ALTITUDE.name),
                listOf(SensorType.DISTANCE_m.name),
                listOf(SensorType.TIME_ACTIVE.name),
                listOf(SensorType.HR.name),
                listOf(SensorType.POWER.name)
            )
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        val dataCursor = MockCursorFactory.create(
            listOf(
                TrackType.BEST.latitudeColumn,
                TrackType.BEST.longitudeColumn,
                SensorType.ALTITUDE.name,
                SensorType.DISTANCE_m.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.HR.name,
                SensorType.POWER.name
            ),
            listOf(
                listOf(48.137, 11.575, 520.0, 100.0, 10L, 140, 200),
                listOf(48.138, 11.576, 522.0, 200.0, 20L, 150, 250)
            )
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val telemetry = repository.loadWorkoutDetailTelemetry(700L, com.atrainingtracker.banalservice.BSportType.BIKE)
        assertEquals(1, telemetry.tracks.size)
        assertTrue(telemetry.tracks.containsKey(TrackType.BEST))
        assertEquals(2, telemetry.tracks[TrackType.BEST]?.size)
        assertNotNull(telemetry.hrZoneDistribution)
        assertNotNull(telemetry.powerZoneDistribution)
    }

    /**
     * TST-SEN-025.8: loadWorkoutDetailTelemetry must extract null altitude as null (not 0.0)
     * so that missing altitude rows are interpolated by ElevationSmoothingMath.
     */
    @Test
    fun testLoadWorkoutDetailTelemetry_mapsNullAltitudeToNullRatherThanZero() = runBlocking {
        val baseFileName = "2026-11-03-06-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(800L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val pragmaCursor = MockCursorFactory.create(
            listOf("name"),
            listOf(
                listOf(TrackType.BEST.latitudeColumn),
                listOf(TrackType.BEST.longitudeColumn),
                listOf(SensorType.ALTITUDE.name),
                listOf(SensorType.DISTANCE_m.name),
                listOf(SensorType.TIME_ACTIVE.name)
            )
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        // Row 1 has null altitude (GPS fix present, but ALTITUDE sensor not yet resolved)
        // Row 2 has resolved altitude 435.0
        val dataCursor = MockCursorFactory.create(
            listOf(
                TrackType.BEST.latitudeColumn,
                TrackType.BEST.longitudeColumn,
                SensorType.ALTITUDE.name,
                SensorType.DISTANCE_m.name,
                SensorType.TIME_ACTIVE.name
            ),
            listOf(
                listOf(48.656, 9.054, null, 10.0, 1L),
                listOf(48.657, 9.055, 435.0, 20.0, 2L)
            )
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val telemetry = repository.loadWorkoutDetailTelemetry(800L, com.atrainingtracker.banalservice.BSportType.BIKE)
        val bestTrack = telemetry.tracks[TrackType.BEST]
        assertNotNull(bestTrack)
        assertEquals(2, bestTrack!!.size)

        // Row 1 MUST have null altitude (not 0.0) so ElevationSmoothingMath can interpolate cleanly (REQ-SEN-025.8, ATT-5312)
        assertNull(bestTrack[0].altitude)
        assertEquals(435.0, bestTrack[1].altitude!!, 1e-4)
    }

    /**
     * TST-PER-050.1: Strict named-source column discovery ignores canonical ProxySensor + 1 named column,
     * discovers >= 2 distinct named sources (including dotted device names), and preserves pre-decimation meanValue.
     */
    @Test
    fun testDiscoverMultiSourceOverlayColumns_enforcesStrictTwoNamedSourcesAndDottedNames() {
        // TST-PER-050.1
        val singleNamedCols = listOf(
            SensorType.HR.name,
            "${SensorType.HR.name} (Polar H10)",
            SensorType.POWER.name,
            "${SensorType.POWER.name} (KICKR v5.0)",
            "${SensorType.POWER.name} (Assioma Duo)",
            "${SensorType.CADENCE.name} (Assioma)",
            "${SensorType.CADENCE.name} (KICKR)"
        )

        assertEquals(
            listOf("Polar H10" to "${SensorType.HR.name} (Polar H10)"),
            WorkoutRepository.discoverNamedSourceColumns(singleNamedCols, SensorType.HR)
        )

        val discovered = WorkoutRepository.discoverMultiSourceOverlayColumns(singleNamedCols)
        assertFalse(
            "1 named + canonical ProxySensor HR must not produce multi-sensor overlay",
            discovered.containsKey(TelemetryMetricType.HEART_RATE)
        )
        assertEquals(
            listOf(
                "Assioma Duo" to "${SensorType.POWER.name} (Assioma Duo)",
                "KICKR v5.0" to "${SensorType.POWER.name} (KICKR v5.0)"
            ),
            discovered[TelemetryMetricType.POWER]
        )
        assertEquals(
            listOf(
                "Assioma" to "${SensorType.CADENCE.name} (Assioma)",
                "KICKR" to "${SensorType.CADENCE.name} (KICKR)"
            ),
            discovered[TelemetryMetricType.CADENCE]
        )
    }

    @Test
    fun testLoadTracklessWorkoutTelemetry_extractsCadencePreDecimationMeansAndDottedColumns() = runBlocking {
        // TST-PER-050.1
        val baseFileName = "2026-11-16-07-30-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(901L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val rowCount = 1000
        val rows = (0 until rowCount).map { idx ->
            val hrPolar = if (idx < 50) 100 else 200
            val hrWatch = 150
            val kickrPower = if (idx < 500) 200 else 300
            val assiomaPower = 240
            val cadA = 85 + (idx % 5)
            val cadB = 87 + (idx % 5)
            listOf<Any?>(
                idx * 10.0,
                idx.toLong(),
                hrPolar,
                hrPolar,
                hrWatch,
                kickrPower,
                kickrPower,
                assiomaPower,
                cadA,
                cadA,
                cadB
            )
        }
        val dataCursor = MockCursorFactory.create(
            listOf(
                SensorType.DISTANCE_m.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.HR.name,
                "${SensorType.HR.name} (Polar H10)",
                "${SensorType.HR.name} (Optical Watch)",
                SensorType.POWER.name,
                "${SensorType.POWER.name} (KICKR v5.0)",
                "${SensorType.POWER.name} (Assioma Duo)",
                SensorType.CADENCE.name,
                "${SensorType.CADENCE.name} (Assioma)",
                "${SensorType.CADENCE.name} (KICKR)"
            ),
            rows
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val (points, overlays) = repository.loadTracklessWorkoutTelemetry(901L)
        assertTrue("Expected decimated points <= 800, was ${points.size}", points.size in 500..800)
        assertTrue(points.all { (it.cadence ?: 0) >= 85 })

        val hrOverlays = overlays[TelemetryMetricType.HEART_RATE].orEmpty()
        assertEquals(2, hrOverlays.size)
        val polarSeries = hrOverlays.first { it.sourceName == "Polar H10" }
        assertTrue(polarSeries.points.size <= 800)
        // Pre-decimation mean of 50*100 + 950*200 over 1000 rows = 195.0 exactly
        assertEquals(195.0, polarSeries.meanValue, 1e-6)

        val powerOverlays = overlays[TelemetryMetricType.POWER].orEmpty()
        assertEquals(listOf("Assioma Duo", "KICKR v5.0"), powerOverlays.map { it.sourceName })
        assertEquals(250.0, powerOverlays.first { it.sourceName == "KICKR v5.0" }.meanValue, 1e-6)

        val cadenceOverlays = overlays[TelemetryMetricType.CADENCE].orEmpty()
        assertEquals(listOf("Assioma", "KICKR"), cadenceOverlays.map { it.sourceName })
    }

    @Test
    fun testLoadWorkoutDetailTelemetry_gpsExtractsCadenceAndMultiSensorOverlays() = runBlocking {
        // TST-PER-050.1
        val baseFileName = "2026-11-16-08-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(902L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            TrackType.BEST.latitudeColumn,
            TrackType.BEST.longitudeColumn,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            "${SensorType.HR.name} (Chest Strap)",
            "${SensorType.HR.name} (Optical)",
            SensorType.POWER.name,
            "${SensorType.POWER.name} (Single Power)",
            SensorType.CADENCE.name,
            "${SensorType.CADENCE.name} (Pedal)",
            "${SensorType.CADENCE.name} (Hub)"
        )
        val pragmaCursor = MockCursorFactory.create(listOf("name"), cols.map { listOf(it) })
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        val dataCursor = MockCursorFactory.create(
            cols,
            listOf(
                listOf(48.10, 11.50, 0.0, 0L, 140, 140, 134, 210, 210, 88, 88, 86),
                listOf(48.11, 11.51, 50.0, 10L, 150, 150, 146, 230, 230, 92, 92, 90)
            )
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val telemetry = repository.loadWorkoutDetailTelemetry(902L, com.atrainingtracker.banalservice.BSportType.BIKE)
        val bestTrack = telemetry.tracks[TrackType.BEST].orEmpty()
        assertEquals(2, bestTrack.size)
        assertEquals(88, bestTrack[0].cadence)
        assertEquals(92, bestTrack[1].cadence)

        assertEquals(2, telemetry.multiSensorOverlays[TelemetryMetricType.HEART_RATE]?.size)
        assertEquals(2, telemetry.multiSensorOverlays[TelemetryMetricType.CADENCE]?.size)
        assertFalse(
            "Single named POWER column must not emit an overlay",
            telemetry.multiSensorOverlays.containsKey(TelemetryMetricType.POWER)
        )
    }

    @Test
    fun testResolveTrackColumns_supportsAttFusedLocalizedAliasesAndIgnoresNetwork() {
        // TST-PER-052.1
        val localizedCols = listOf(
            "LATITUDE", "LONGITUDE",
            "LATITUDE (Smartphone GPS (Satellit))", "LONGITUDE (Smartphone GPS (Satellit))",
            "LATITUDE (Google Location (Fused))", "LONGITUDE (Google Location (Fused))",
            "LATITUDE_att_fused", "LONGITUDE_att_fused",
            "LATITUDE_network", "LONGITUDE_network"
        )
        assertEquals("LATITUDE" to "LONGITUDE", WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(localizedCols, TrackType.BEST))
        assertEquals(
            "LATITUDE (Smartphone GPS (Satellit))" to "LONGITUDE (Smartphone GPS (Satellit))",
            WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(localizedCols, TrackType.GPS)
        )
        assertEquals(
            "LATITUDE (Google Location (Fused))" to "LONGITUDE (Google Location (Fused))",
            WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(localizedCols, TrackType.FUSED)
        )
        assertEquals(
            "LATITUDE_att_fused" to "LONGITUDE_att_fused",
            WorkoutMultiSourceSampleDiscovery.resolveTrackColumns(localizedCols, TrackType.ATT_FUSED)
        )
    }

    @Test
    fun testDiscoverMultiSourceOverlayColumns_handlesAltitudeSpeedSlopeUnderscoreAndNestedParens() {
        // TST-PER-052.2
        val cols = listOf(
            "ALTITUDE",
            "ALTITUDE_gps",
            "ALTITUDE (att_fused_altitude_slope)",
            "ALTITUDE (Topografische Höhe (DEM))",
            "SPEED_mps",
            "SPEED_mps_gps",
            "SPEED_mps_att_fused",
            "SPEED_mps_network",
            "SLOPE",
            "SLOPE (att_fused_altitude_slope)",
            "SLOPE (Barometer)"
        )
        val discovered = WorkoutRepository.discoverMultiSourceOverlayColumns(cols)

        val altSources = discovered[TelemetryMetricType.ALTITUDE].orEmpty()
        assertEquals(3, altSources.size)
        assertEquals(
            listOf("ATT Fused (Alt/Slope)", "GPS", "Topografische Höhe (DEM)"),
            altSources.map { it.first }
        )

        val speedSources = discovered[TelemetryMetricType.SPEED].orEmpty()
        assertEquals(listOf("ATT Fused" to "SPEED_mps_att_fused", "GPS" to "SPEED_mps_gps"), speedSources)

        val slopeSources = discovered[TelemetryMetricType.SLOPE].orEmpty()
        assertEquals(
            listOf("ATT Fused (Alt/Slope)" to "SLOPE (att_fused_altitude_slope)", "Barometer" to "SLOPE (Barometer)"),
            slopeSources
        )
    }

    @Test
    fun testLoadWorkoutDetailTelemetry_retainsNegativeSlopeAndCoastalAltitudeInOverlaysAndTrackless() = runBlocking {
        // TST-PER-052.2
        val baseFileName = "2026-11-18-09-00-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(903L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            TrackType.BEST.latitudeColumn,
            TrackType.BEST.longitudeColumn,
            TrackType.ATT_FUSED.latitudeColumn,
            TrackType.ATT_FUSED.longitudeColumn,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.ALTITUDE.name,
            "${SensorType.ALTITUDE.name}_gps",
            "${SensorType.ALTITUDE.name} (att_fused_altitude_slope)",
            SensorType.SPEED_mps.name,
            "${SensorType.SPEED_mps.name}_gps",
            "${SensorType.SPEED_mps.name}_att_fused",
            SensorType.SLOPE.name,
            "${SensorType.SLOPE.name} (att_fused_altitude_slope)",
            "${SensorType.SLOPE.name} (Barometer)"
        )
        val pragmaCursor = MockCursorFactory.create(listOf("name"), cols.map { listOf(it) })
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        val dataCursor = MockCursorFactory.create(
            cols,
            listOf(
                listOf(48.10, 11.50, 48.1001, 11.5001, 0.0, 0L, -10.0, -12.0, -10.0, 0.0, 0.0, 0.5, -8.0, -8.0, -7.0),
                listOf(48.11, 11.51, 48.1101, 11.5101, 100.0, 10L, 0.0, 2.0, 0.0, 6.0, 6.0, 5.5, 0.0, 0.0, 1.0),
                listOf(48.12, 11.52, 48.1201, 11.5201, 200.0, 20L, 10.0, 10.0, 10.0, 6.0, 6.0, 6.0, 5.0, 5.0, 3.0)
            )
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val telemetry = repository.loadWorkoutDetailTelemetry(903L, com.atrainingtracker.banalservice.BSportType.BIKE)
        assertTrue(telemetry.tracks.containsKey(TrackType.ATT_FUSED))

        val altOverlays = telemetry.multiSensorOverlays[TelemetryMetricType.ALTITUDE].orEmpty()
        assertEquals(2, altOverlays.size)
        val gpsAlt = altOverlays.first { it.sourceName == "GPS" }
        assertEquals(listOf(-12.0, 2.0, 10.0), gpsAlt.points.map { it.value })
        assertEquals(0.0, gpsAlt.meanValue, 1e-6)

        val speedOverlays = telemetry.multiSensorOverlays[TelemetryMetricType.SPEED].orEmpty()
        assertEquals(2, speedOverlays.size)
        val gpsSpeed = speedOverlays.first { it.sourceName == "GPS" }
        assertEquals(listOf(0.0, 6.0, 6.0), gpsSpeed.points.map { it.value })
        assertEquals(4.0, gpsSpeed.meanValue, 1e-6)

        val slopeOverlays = telemetry.multiSensorOverlays[TelemetryMetricType.SLOPE].orEmpty()
        assertEquals(2, slopeOverlays.size)
        val attSlope = slopeOverlays.first { it.sourceName == "ATT Fused (Alt/Slope)" }
        assertEquals(listOf(-8.0, 0.0, 5.0), attSlope.points.map { it.value })
        assertEquals(-1.0, attSlope.meanValue, 1e-6)
    }

    @Test
    fun testLoadTracklessWorkoutTelemetry_extractsSlopeAndNegativeSlopeOverlays() = runBlocking {
        // TST-PER-052.2
        val baseFileName = "2026-11-18-09-30-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(904L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.SLOPE.name,
            "${SensorType.SLOPE.name} (att_fused_altitude_slope)",
            "${SensorType.SLOPE.name} (Trainer)"
        )
        val dataCursor = MockCursorFactory.create(
            cols,
            listOf(
                listOf(0.0, 0L, -4.5, -4.5, -4.0),
                listOf(100.0, 10L, 6.5, 6.5, 6.0)
            )
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val (points, overlays) = repository.loadTracklessWorkoutTelemetry(904L)
        assertEquals(2, points.size)
        assertEquals(-4.5, points[0].slope!!, 1e-6)
        assertEquals(6.5, points[1].slope!!, 1e-6)

        val slopeOverlays = overlays[TelemetryMetricType.SLOPE].orEmpty()
        assertEquals(2, slopeOverlays.size)
        assertEquals(1.0, slopeOverlays.first { it.sourceName == "ATT Fused (Alt/Slope)" }.meanValue, 1e-6)
    }

    @Test
    fun testLoadWorkoutDetailTelemetry_coalescesPreDecimationCarriageTimelineWithZeroLocationRows() = runBlocking {
        // TST-PER-053.2: Pre-decimation >800 rows including zero-GPS stationary/walking carriage samples
        val baseFileName = "2026-11-18-10-15-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(905L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val pragmaCursor = MockCursorFactory.create(
            listOf("name"),
            listOf(
                listOf(TrackType.BEST.latitudeColumn),
                listOf(TrackType.BEST.longitudeColumn),
                listOf(SensorType.DISTANCE_m.name),
                listOf(SensorType.TIME_ACTIVE.name),
                listOf(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name)
            )
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns pragmaCursor

        val rows = buildList {
            for (t in 0L..999L) {
                add(listOf(48.13 + t * 1e-5, 11.57 + t * 1e-5, t * 5.0, t, com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR.code))
            }
            // Rows 1000..1099 have NULL GPS coordinates (e.g. indoor bakery stop) + WALKING / STATIONARY
            for (t in 1000L..1049L) {
                add(listOf(null, null, 5000.0 + (t - 1000L) * 1.2, t, com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION.code))
            }
            for (t in 1050L..1099L) {
                add(listOf(null, null, 5060.0, t, com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY.code))
            }
            for (t in 1100L..1199L) {
                add(listOf(48.14 + (t - 1100L) * 1e-5, 11.58, 5060.0 + (t - 1100L) * 4.0, t, com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_JERSEY_BACK.code))
            }
        }
        val dataCursor = MockCursorFactory.create(
            listOf(
                TrackType.BEST.latitudeColumn,
                TrackType.BEST.longitudeColumn,
                SensorType.DISTANCE_m.name,
                SensorType.TIME_ACTIVE.name,
                SensorType.ACTIVITY_AND_CARRIAGE_MODE.name
            ),
            rows
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns dataCursor

        val telemetry = repository.loadWorkoutDetailTelemetry(905L, com.atrainingtracker.banalservice.BSportType.BIKE)
        val timeline = telemetry.activityCarriageTimeline
        assertNotNull(timeline)
        timeline!!
        assertEquals(1200L, timeline.totalDurationSeconds)
        assertEquals(4, timeline.segments.size)
        assertEquals(com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR, timeline.segments[0].mode)
        assertEquals(1000L, timeline.segments[0].durationSeconds)
        assertEquals(com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION, timeline.segments[1].mode)
        assertEquals(50L, timeline.segments[1].durationSeconds)
        assertEquals(com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY, timeline.segments[2].mode)
        assertEquals(50L, timeline.segments[2].durationSeconds)
        assertEquals(com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_JERSEY_BACK, timeline.segments[3].mode)
        assertEquals(100L, timeline.segments[3].durationSeconds)
    }

    @Test
    fun testLoadWorkoutDetailTelemetry_carriageTimelineGuardsMissingColumnAllUnknownAndCarriageOnlyIndoor() = runBlocking {
        // TST-PER-053.2: Missing column -> null; carriage-only all UNKNOWN -> null; carriage-only active -> non-null
        val baseFileName = "2026-11-18-10-45-00"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(906L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val noCarriagePragma = MockCursorFactory.create(
            listOf("name"),
            listOf(listOf(SensorType.TIME_ACTIVE.name), listOf(SensorType.HR.name))
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns noCarriagePragma
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns MockCursorFactory.create(
            listOf(SensorType.TIME_ACTIVE.name, SensorType.HR.name),
            listOf(listOf(0L, 140), listOf(1L, 142))
        )
        assertNull(repository.loadWorkoutDetailTelemetry(906L, com.atrainingtracker.banalservice.BSportType.RUN).activityCarriageTimeline)

        // All UNKNOWN with only ACTIVITY_AND_CARRIAGE_MODE present (no GPS/scalar sensors) -> null
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns MockCursorFactory.create(
            listOf("name"),
            listOf(listOf(SensorType.TIME_ACTIVE.name), listOf(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name))
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns MockCursorFactory.create(
            listOf(SensorType.TIME_ACTIVE.name, SensorType.ACTIVITY_AND_CARRIAGE_MODE.name),
            listOf(listOf(0L, -1), listOf(1L, null))
        )
        assertNull(repository.loadWorkoutDetailTelemetry(906L, com.atrainingtracker.banalservice.BSportType.RUN).activityCarriageTimeline)

        // Carriage-only indoor workout with active RUN_WAIST_HIP -> early exit NOT triggered, returns non-null timeline
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns MockCursorFactory.create(
            listOf("name"),
            listOf(listOf(SensorType.TIME_ACTIVE.name), listOf(SensorType.ACTIVITY_AND_CARRIAGE_MODE.name))
        )
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns MockCursorFactory.create(
            listOf(SensorType.TIME_ACTIVE.name, SensorType.ACTIVITY_AND_CARRIAGE_MODE.name),
            listOf(listOf(0L, 5), listOf(1L, 5))
        )
        val indoorTelemetry = repository.loadWorkoutDetailTelemetry(906L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertNotNull(indoorTelemetry.activityCarriageTimeline)
        assertEquals(2L, indoorTelemetry.activityCarriageTimeline!!.totalDurationSeconds)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-046.8")
    fun testLoadWorkoutDetailTelemetry_extractsPreSimplificationHrvTelemetryAndDurabilityResultIncludingNonGpsRows() = runBlocking {
        // Mirrors Monday's 61-min run: 3,661 1-Hz rows where first 72 rows have null lat/lon (pre-GPS lock),
        // remaining 3,589 rows have GPS, and HRV_DFA_A1 is present throughout.
        val baseFileName = "2026-12-07_173436"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(8469L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val pragmaCols = listOf(
            TrackType.BEST.latitudeColumn,
            TrackType.BEST.longitudeColumn,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.SPEED_mps.name,
            SensorType.HR.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_ARTIFACT_RATE.name
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), pragmaCols.map { listOf(it) })

        val refSpeed = 2.161
        val rows = (1..3661).map { t ->
            val hasGps = t > 72
            val lat: Any? = if (hasGps) 48.1370 + t * 0.00001 else null
            val lon: Any? = if (hasGps) 11.5700 + t * 0.00001 else null
            val a1 = if (t > 2761) 0.72 else 0.43
            listOf<Any?>(lat, lon, t * refSpeed, t.toLong(), refSpeed, 148, a1, 0.3)
        }
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(pragmaCols, rows)

        val telemetry = repository.loadWorkoutDetailTelemetry(8469L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertEquals(3589, telemetry.tracks[TrackType.BEST]?.size)
        assertTrue(
            "Pre-simplification uniform HRV path must be populated & bounded <= 800, got ${telemetry.hrvTelemetryPath.size}",
            telemetry.hrvTelemetryPath.size in 600..com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityCalculator.MAX_HRV_TELEMETRY_POINTS
        )
        assertEquals(1L, telemetry.hrvTelemetryPath.first().timeSec)
        assertEquals(3661L, telemetry.hrvTelemetryPath.last().timeSec)

        val durability = telemetry.hrvDurabilityResult
        assertNotNull("Full-resolution precomputed HrvDurabilityResult must be populated", durability)
        durability!!
        assertEquals(com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityStatus.VALID, durability.status)
        assertEquals(com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvDurabilityRegime.MEDIUM_ENDURANCE, durability.regime)
        assertEquals(refSpeed, durability.referenceIntensity!!, 0.001)
        assertEquals(901L, durability.freshMatchedSeconds)
        assertEquals(900L, durability.lateMatchedSeconds)

        // Non-HRV workout must leave hrvTelemetryPath empty and hrvDurabilityResult null (zero overhead)
        val nonHrvCols = listOf(SensorType.TIME_ACTIVE.name, SensorType.HR.name)
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), nonHrvCols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(nonHrvCols, listOf(listOf(0L, 140), listOf(1L, 141)))
        val nonHrvTelemetry = repository.loadWorkoutDetailTelemetry(8469L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertTrue(nonHrvTelemetry.hrvTelemetryPath.isEmpty())
        assertNull(nonHrvTelemetry.hrvDurabilityResult)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-052.6")
    fun testLoadWorkoutDetailTelemetry_populatesSingleSourceNamesAndPreservesMultiSourceOverlays() = runBlocking {
        val baseFileName = "2026-12-12_135458"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(10484L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            TrackType.BEST.latitudeColumn,
            TrackType.BEST.longitudeColumn,
            SensorType.DISTANCE_m.name,
            SensorType.TIME_ACTIVE.name,
            SensorType.CADENCE.name,
            SensorType.GROUND_CONTACT_BALANCE.name,
            "${SensorType.GROUND_CONTACT_BALANCE.name} (Polar H10)",
            SensorType.STEP_LENGTH.name,
            "${SensorType.STEP_LENGTH.name}_att_fused",
            SensorType.GROUND_CONTACT_TIME.name,
            "${SensorType.GROUND_CONTACT_TIME.name} (Polar H10)",
            "${SensorType.GROUND_CONTACT_TIME.name}_att_fused"
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), cols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(
                cols,
                listOf(
                    listOf(48.137, 11.575, 0.0, 0L, 86, 50.2, 50.2, 1.12, 1.12, 240.0, 239.0, 244.0),
                    listOf(48.138, 11.576, 100.0, 30L, 87, 50.4, 50.4, 1.14, 1.14, 242.0, 241.0, 246.0)
                )
            )

        val telemetry = repository.loadWorkoutDetailTelemetry(10484L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertEquals("Polar H10", telemetry.singleSourceNames[TelemetryMetricType.GROUND_CONTACT_BALANCE])
        assertEquals("ATT Fused", telemetry.singleSourceNames[TelemetryMetricType.STEP_LENGTH])
        assertFalse(telemetry.singleSourceNames.containsKey(TelemetryMetricType.CADENCE))
        assertFalse(telemetry.singleSourceNames.containsKey(TelemetryMetricType.GROUND_CONTACT_TIME))
        assertEquals(2, telemetry.multiSensorOverlays[TelemetryMetricType.GROUND_CONTACT_TIME]?.size)
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-052.6")
    fun testLoadWorkoutDetailTelemetry_tracklessTableWithoutGpsPopulatesSingleSourceNames() = runBlocking {
        val baseFileName = "2026-12-14_100000_indoor"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(10485L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HR.name,
            "${SensorType.HR.name} (Polar H10)",
            SensorType.POWER.name,
            "${SensorType.POWER.name} (Assioma Duo)",
            SensorType.CADENCE.name
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), cols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(
                cols,
                listOf(
                    listOf(0L, 142, 142, 210, 210, 88),
                    listOf(10L, 146, 146, 225, 225, 90)
                )
            )

        val telemetry = repository.loadWorkoutDetailTelemetry(10485L, com.atrainingtracker.banalservice.BSportType.BIKE)
        assertTrue("Trackless indoor table without LATITUDE/LONGITUDE must have empty tracks", telemetry.tracks.isEmpty())
        assertEquals("Polar H10", telemetry.singleSourceNames[TelemetryMetricType.HEART_RATE])
        assertEquals("Assioma Duo", telemetry.singleSourceNames[TelemetryMetricType.POWER])
        assertFalse(telemetry.singleSourceNames.containsKey(TelemetryMetricType.CADENCE))
        assertTrue(telemetry.multiSensorOverlays.isEmpty())
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-PER-052.6")
    fun testLoadWorkoutDetailTelemetry_populatesHrvSingleSourceMultiSourceAndOmitsCanonicalOnly() = runBlocking {
        val baseFileName = "2026-12-15_190000_hrv"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSummariesDb.getBaseFileName(10581L) } returns baseFileName
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        // Single-source HRV_DFA_A1 + HRV_RMSSD
        val singleCols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)"
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), singleCols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(
                singleCols,
                listOf(
                    listOf(0L, 0.81, 0.81, 45.0, 45.0),
                    listOf(5L, 0.78, 0.78, 43.0, 43.0)
                )
            )
        val singleTelemetry = repository.loadWorkoutDetailTelemetry(10581L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertEquals("Polar H10", singleTelemetry.singleSourceNames[TelemetryMetricType.HRV_DFA_A1])
        assertEquals("Polar H10", singleTelemetry.singleSourceNames[TelemetryMetricType.HRV_RMSSD])
        assertTrue(singleTelemetry.multiSensorOverlays.isEmpty())

        // Multi-source HRV_DFA_A1 (2 sources) + single-source HRV_RMSSD
        val dualCols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HRV_DFA_A1.name,
            "${SensorType.HRV_DFA_A1.name} (Polar H10)",
            "${SensorType.HRV_DFA_A1.name} (Polar Verity Sense)",
            SensorType.HRV_RMSSD.name,
            "${SensorType.HRV_RMSSD.name} (Polar H10)"
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), dualCols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(
                dualCols,
                listOf(
                    listOf(0L, 0.81, 0.81, 0.84, 45.0, 45.0),
                    listOf(5L, 0.78, 0.78, 0.82, 43.0, 43.0)
                )
            )
        val dualTelemetry = repository.loadWorkoutDetailTelemetry(10581L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertFalse(dualTelemetry.singleSourceNames.containsKey(TelemetryMetricType.HRV_DFA_A1))
        assertEquals(2, dualTelemetry.multiSensorOverlays[TelemetryMetricType.HRV_DFA_A1]?.size)
        assertEquals("Polar H10", dualTelemetry.singleSourceNames[TelemetryMetricType.HRV_RMSSD])

        // Canonical-only legacy HRV (0 named columns) -> zero attribution pills
        val legacyCols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.HRV_DFA_A1.name,
            SensorType.HRV_RMSSD.name
        )
        every { mockSqliteDb.rawQuery(match { it.contains("PRAGMA table_info") }, null) } returns
            MockCursorFactory.create(listOf("name"), legacyCols.map { listOf(it) })
        every { mockSqliteDb.query(tableName, any(), null, null, null, null, null) } returns
            MockCursorFactory.create(
                legacyCols,
                listOf(
                    listOf(0L, 0.81, 45.0),
                    listOf(5L, 0.78, 43.0)
                )
            )
        val legacyTelemetry = repository.loadWorkoutDetailTelemetry(10581L, com.atrainingtracker.banalservice.BSportType.RUN)
        assertTrue(legacyTelemetry.singleSourceNames.isEmpty())
        assertTrue(legacyTelemetry.multiSensorOverlays.isEmpty())
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-RAD-005.2")
    fun testComputeRadarTrafficSummaryFromSamples_countsHighThreatEventsFiltersSpikesAndBoundsClearance() {
        val baseFileName = "2026-12-15_radar_summary"
        val tableName = WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        every { mockSamplesDb.existsTable(baseFileName) } returns true

        val cols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.SPEED_mps.name,
            SensorType.RADAR_THREAT_COUNT.name,
            SensorType.RADAR_APPROACH_SPEED_mps.name,
            SensorType.RADAR_VEHICLE_COUNT.name,
            SensorType.RADAR_PASSING_DISTANCE_m.name,
            SensorType.RADAR_LARGE_VEHICLE_COUNT.name
        )
        val rows = mutableListOf<List<Any?>>()
        var t = 1L
        // 10 s of 2 simultaneous slow cars (8 m/s) + stray 7.0 m lateral offset
        repeat(10) {
            rows.add(listOf(t++, 8.0, 2, 8.0, 0, 7.0, 0))
        }
        // Isolated 1-tick 40.5 m/s glitch flanked by < 15 m/s neighbors (8.0 and 0.0)
        rows.add(listOf(t++, 8.0, 1, 40.5, 1, null, 0))
        rows.add(listOf(t++, 8.0, 0, 0.0, 1, null, 0))
        // Genuine fast overtake (18 m/s) at 1.4 m lateral clearance (truck)
        rows.add(listOf(t++, 8.0, 1, 18.0, 1, null, 0))
        rows.add(listOf(t++, 8.0, 0, 0.0, 2, 1.4, 1))

        every { mockSqliteDb.query(tableName, null, null, null, null, null, null) } returns
            MockCursorFactory.create(cols, rows)

        val summary = repository.computeRadarTrafficSummaryFromSamples(
            fileBaseName = baseFileName,
            totalDistanceM = 2_000.0,
            activeTimeSec = 360L,
            closePassThresholdM = 1.5f
        )
        assertNotNull(summary)
        summary!!
        assertEquals(2, summary.totalVehicles)
        assertEquals(1, summary.highThreatPassCount)
        assertEquals(18.0, summary.maxApproachSpeedMps, 0.001)
        assertEquals(26.0, summary.maxVehicleSpeedMps, 0.001)
        assertEquals(1.4, summary.minPassingDistanceM!!, 0.001)
        assertEquals(1, summary.closePassCount)
        assertEquals(1, summary.heavyVehicleCount)
    }

    @Test
    @Tst("TST-RAD-005.1")
    fun testHasRadarData_recognizesNonNullZeroOvertakeAndMidRideRadar_andRejectsAllNullOrEmptyTables() {
        val allRadarCols = listOf(
            SensorType.TIME_ACTIVE.name,
            SensorType.SPEED_mps.name,
            SensorType.RADAR_VEHICLE_COUNT.name,
            SensorType.RADAR_THREAT_COUNT.name,
            SensorType.RADAR_CLOSEST_DISTANCE_m.name,
            SensorType.RADAR_APPROACH_SPEED_mps.name,
            SensorType.RADAR_PASSING_DISTANCE_m.name,
            SensorType.RADAR_LARGE_VEHICLE_COUNT.name
        )
        val expectedRadarProjection = RadarTrafficSummaryCalculator.RADAR_PRESENCE_COLUMNS.toTypedArray()
        val expectedRadarSelection = RadarTrafficSummaryCalculator.RADAR_PRESENCE_COLUMNS
            .joinToString(" OR ") { "$it IS NOT NULL" }

        // 1. RADAR_VEHICLE_COUNT MAX == 0.0 in ExtremumValues -> radar-present
        every { mockSummariesDb.getExtremaValue(101L, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX) } returns 0.0
        assertTrue(repository.hasRadarData(101L, "2026-12-18_zero_overtakes"))

        // 2. RADAR_VEHICLE_COUNT absent, RADAR_APPROACH_SPEED_mps MAX == 6.0 -> radar-present
        every { mockSummariesDb.getExtremaValue(102L, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX) } returns null
        every { mockSummariesDb.getExtremaValue(102L, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.END) } returns null
        every { mockSummariesDb.getExtremaValue(102L, SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX) } returns 6.0
        assertTrue(repository.hasRadarData(102L, "2026-12-18_approach_only"))

        // 3. Non-radar run: sample table pre-creates all 6 radar columns, all values NULL -> false
        every { mockSummariesDb.getExtremaValue(103L, any(), any()) } returns null
        val nullRunTable = WorkoutSamplesDatabaseManager.getTableName("2026-12-18_all_null_radar_cols_run")
        every { mockSqliteDb.query(nullRunTable, null, null, null, null, null, null, "1") } returns
            MockCursorFactory.create(allRadarCols, listOf(listOf(1L, 3.5, null, null, null, null, null, null)))
        every {
            mockSqliteDb.query(nullRunTable, match { it.contentEquals(expectedRadarProjection) }, expectedRadarSelection, null, null, null, null, "1")
        } returns MockCursorFactory.create(RadarTrafficSummaryCalculator.RADAR_PRESENCE_COLUMNS, emptyList())
        assertFalse(
            "Non-radar workout with pre-created NULL radar columns must return false",
            repository.hasRadarData(103L, "2026-12-18_all_null_radar_cols_run")
        )

        // 4. 0-row sample table with all 6 radar columns -> false
        every { mockSummariesDb.getExtremaValue(104L, any(), any()) } returns null
        val emptyTable = WorkoutSamplesDatabaseManager.getTableName("2026-12-18_empty_table")
        every { mockSqliteDb.query(emptyTable, null, null, null, null, null, null, "1") } returns
            MockCursorFactory.create(allRadarCols, emptyList())
        assertFalse(
            "0-row sample table with radar columns must return false",
            repository.hasRadarData(104L, "2026-12-18_empty_table")
        )

        // 5. Mid-ride radar connect: row 1 has NULL radar values, later row has RADAR_VEHICLE_COUNT = 0.0 -> true
        every { mockSummariesDb.getExtremaValue(105L, any(), any()) } returns null
        val midRideTable = WorkoutSamplesDatabaseManager.getTableName("2026-12-18_mid_ride_radar")
        every { mockSqliteDb.query(midRideTable, null, null, null, null, null, null, "1") } returns
            MockCursorFactory.create(allRadarCols, listOf(listOf(1L, 7.0, null, null, null, null, null, null)))
        every {
            mockSqliteDb.query(midRideTable, match { it.contentEquals(expectedRadarProjection) }, expectedRadarSelection, null, null, null, null, "1")
        } returns MockCursorFactory.create(
            RadarTrafficSummaryCalculator.RADAR_PRESENCE_COLUMNS,
            listOf(listOf(0.0, null, null, null, null, null))
        )
        assertTrue(
            "Mid-ride radar connect with non-NULL RADAR_VEHICLE_COUNT=0.0 on later row must return true",
            repository.hasRadarData(105L, "2026-12-18_mid_ride_radar")
        )

        // 6. RADAR_CLOSEST_DISTANCE_m-only radar ride on row 1 -> true (single-query fast path)
        every { mockSummariesDb.getExtremaValue(106L, any(), any()) } returns null
        val closestOnlyTable = WorkoutSamplesDatabaseManager.getTableName("2026-12-18_closest_only_radar")
        every { mockSqliteDb.query(closestOnlyTable, null, null, null, null, null, null, "1") } returns
            MockCursorFactory.create(allRadarCols, listOf(listOf(1L, 7.0, null, null, 45.0, null, null, null)))
        assertTrue(
            "RADAR_CLOSEST_DISTANCE_m-only radar ride must return true",
            repository.hasRadarData(106L, "2026-12-18_closest_only_radar")
        )

        // 7. Legacy non-radar table without radar columns -> false
        every { mockSummariesDb.getExtremaValue(107L, any(), any()) } returns null
        val runTable = WorkoutSamplesDatabaseManager.getTableName("2026-12-18_non_radar_run")
        every { mockSqliteDb.query(runTable, null, null, null, null, null, null, "1") } returns
            MockCursorFactory.create(listOf(SensorType.TIME_ACTIVE.name, SensorType.SPEED_mps.name), listOf(listOf(1L, 3.5)))
        assertFalse(repository.hasRadarData(107L, "2026-12-18_non_radar_run"))
    }

    @Test
    @Tst("TST-RAD-005.2")
    fun testComputeRadarTrafficSummaryFromSamples_zeroOvertakesReturnsSummary_andNonRadarReturnsNull() {
        val zeroBase = "2026-12-18_zur_post_3"
        val zeroTable = WorkoutSamplesDatabaseManager.getTableName(zeroBase)
        every { mockSamplesDb.existsTable(zeroBase) } returns true
        every { mockSqliteDb.query(zeroTable, null, null, null, null, null, null) } returns
            MockCursorFactory.create(
                listOf(
                    SensorType.TIME_ACTIVE.name,
                    SensorType.SPEED_mps.name,
                    SensorType.RADAR_THREAT_COUNT.name,
                    SensorType.RADAR_APPROACH_SPEED_mps.name,
                    SensorType.RADAR_VEHICLE_COUNT.name
                ),
                listOf(
                    listOf(1L, 7.0, 0, 0.0, 0),
                    listOf(2L, 7.0, 5, 6.0, 0),
                    listOf(3L, 7.0, 0, 0.0, 0)
                )
            )
        val zeroSummary = repository.computeRadarTrafficSummaryFromSamples(zeroBase, 1_680.0, 340L, 1.5f)
        assertNotNull(zeroSummary)
        zeroSummary!!
        assertEquals(0, zeroSummary.totalVehicles)
        assertEquals(0.0, zeroSummary.vehiclesPerKm, 0.0001)
        assertEquals(0.0, zeroSummary.vehiclesPerHour, 0.0001)
        assertEquals(6.0, zeroSummary.maxApproachSpeedMps, 0.001)
        assertEquals(13.0, zeroSummary.maxVehicleSpeedMps, 0.001)
        assertNull(zeroSummary.minPassingDistanceM)

        val runBase = "2026-12-18_plain_run"
        val runTable = WorkoutSamplesDatabaseManager.getTableName(runBase)
        every { mockSamplesDb.existsTable(runBase) } returns true
        every { mockSqliteDb.query(runTable, null, null, null, null, null, null) } returns
            MockCursorFactory.create(
                listOf(
                    SensorType.TIME_ACTIVE.name,
                    SensorType.SPEED_mps.name,
                    SensorType.RADAR_VEHICLE_COUNT.name,
                    SensorType.RADAR_THREAT_COUNT.name,
                    SensorType.RADAR_CLOSEST_DISTANCE_m.name,
                    SensorType.RADAR_APPROACH_SPEED_mps.name,
                    SensorType.RADAR_PASSING_DISTANCE_m.name,
                    SensorType.RADAR_LARGE_VEHICLE_COUNT.name
                ),
                listOf(
                    listOf(1L, 3.3, null, null, null, null, null, null),
                    listOf(2L, 3.4, null, null, null, null, null, null)
                )
            )
        assertNull(repository.computeRadarTrafficSummaryFromSamples(runBase, 5_000.0, 1_500L, 1.5f))
    }
}
