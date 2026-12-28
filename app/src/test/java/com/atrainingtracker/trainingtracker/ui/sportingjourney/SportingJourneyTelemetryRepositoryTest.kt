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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import android.app.Application
import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager.DevicesDbHelper
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.database.ActiveDevicesDbHelper
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDbHelper
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.repositories.SportingJourneyRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.test.runTest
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
import java.time.LocalDate
import java.util.Locale

/**
 * SQLite repository and statistical engine tests for Technical Sensor Telemetry &
 * Physiology Evolution insights (`REQ-SPT-009`, `TST-SPT-013`, `ATT-10077`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SportingJourneyTelemetryRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbManager: WorkoutSummariesDatabaseManager
    private lateinit var repository: SportingJourneyRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetAllDatabases()
        dbManager = WorkoutSummariesDatabaseManager.getInstance(context)
        repository = SportingJourneyRepository(
            context = context,
            dbManager = dbManager,
            isImperialProvider = { false },
            localeProvider = { Locale.US },
            todayProvider = { LocalDate.of(2026, 6, 15) }
        )
    }

    @After
    fun tearDown() {
        resetAllDatabases()
    }

    private fun resetAllDatabases() {
        runCatching { WorkoutSummariesDatabaseManager.getInstance(context).database.close() }
        runCatching { DevicesDatabaseManager.resetForTesting() }
        runCatching { ActiveDevicesDbHelper.resetForTesting(null) }
        runCatching { HrvReadinessDatabaseManager.getInstance(context).close() }
        runCatching { HrvReadinessDatabaseManager.resetForTesting(null) }

        context.deleteDatabase(WorkoutSummariesDbHelper.DB_NAME)
        context.deleteDatabase(DevicesDbHelper.DB_NAME)
        context.deleteDatabase(ActiveDevicesDbHelper.DB_NAME)
        context.deleteDatabase(HrvReadinessDbHelper.DB_NAME)

        WorkoutSummariesDatabaseManager.setInstanceForTesting(null)
        SportingJourneyRepository.resetForTesting(null)
    }

    @Tst("TST-SPT-013")
    @Test
    fun testEmptySensorAndPhysiologyBackingData_omitsBothSectionsCleanly() = runTest {
        insertWorkout(
            name = "Basic Walk",
            sport = "OTHER",
            timeStart = "2026-04-02 09:00:00",
            distanceM = 4_000.0,
            activeS = 2_400L,
            speedAvgMps = null
        )

        val data = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        assertFalse(
            "Sensor telemetry must omit cleanly when no devices/channels exist",
            data.sensorTelemetry.hasContent
        )
        assertFalse(
            "Physiology evolution must omit cleanly when no HRV/EF/cardio metrics exist",
            data.physiologyEvolution.hasContent
        )
    }

    @Tst("TST-SPT-013")
    @Test
    fun testMultiProtocolTelemetryAndPhysiologyEvolution_aggregatesAuthenticallyAcrossDatabases() = runTest {
        val antHrmId = insertDevice("HRM-Pro", DeviceType.HRM, Protocol.ANT_PLUS)
        val antPowerId = insertDevice("Favero Assioma", DeviceType.BIKE_POWER, Protocol.ANT_PLUS)
        val bleRadarId = insertDevice("Rear Radar", DeviceType.BIKE_RADAR, Protocol.BLUETOOTH_LE)
        val fusedId = insertDevice("ATT Fused", DeviceType.ATT_FUSED, Protocol.SMARTPHONE)

        // Ride 1 (2025) - Cycling with HR, Power, Cadence, Baro, Radar
        val w1 = insertWorkout("Alps Endurance", "BIKE", "2025-07-10 07:30:00", 82_000.0, 10_800L, 7.6)
        linkActiveDevices(w1, antHrmId, antPowerId, bleRadarId, fusedId)
        insertExtrema(w1, SensorType.HR, ExtremaType.AVG, 148.0)
        insertExtrema(w1, SensorType.HR, ExtremaType.MAX, 184.0)
        insertExtrema(w1, SensorType.POWER, ExtremaType.AVG, 208.0)
        insertExtrema(w1, SensorType.POWER, ExtremaType.MAX, 620.0)
        insertExtrema(w1, SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR, 1.42)
        insertExtrema(w1, SensorType.POWER, ExtremaType.AEROBIC_DECOUPLING, 4.2)
        insertExtrema(w1, SensorType.CADENCE, ExtremaType.AVG, 86.0)
        insertExtrema(w1, SensorType.ALTITUDE, ExtremaType.MAX, 1_450.0)
        insertExtrema(w1, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.MAX, 42.0)
        insertExtrema(w1, SensorType.RADAR_LARGE_VEHICLE_COUNT, ExtremaType.MAX, 4.0)
        insertExtrema(w1, SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX, 24.5)

        // Ride 2 (2026) - Cycling with HR, Power, Cadence, Baro, Radar (improved EF)
        val w2 = insertWorkout("Spring Base", "BIKE", "2026-03-14 08:00:00", 65_000.0, 7_800L, 8.3)
        linkActiveDevices(w2, antHrmId, antPowerId, bleRadarId)
        insertExtrema(w2, SensorType.HR, ExtremaType.AVG, 142.0)
        insertExtrema(w2, SensorType.HR, ExtremaType.MAX, 178.0)
        insertExtrema(w2, SensorType.POWER, ExtremaType.AVG, 224.0)
        insertExtrema(w2, SensorType.POWER, ExtremaType.MAX, 690.0)
        // Deliberately omit stored EFFICIENCY_FACTOR so PowerPhysiologyCalculator fallback computes 224 / 142 = 1.577
        insertExtrema(w2, SensorType.CADENCE, ExtremaType.AVG, 90.0)
        insertExtrema(w2, SensorType.ALTITUDE, ExtremaType.AVG, 540.0)
        insertExtrema(w2, SensorType.RADAR_VEHICLE_COUNT, ExtremaType.END, 31.0)
        insertExtrema(w2, SensorType.RADAR_APPROACH_SPEED_mps, ExtremaType.MAX, 27.0)

        // Run 3 (2026) - Running with HR + Baro (no power/radar)
        val w3 = insertWorkout("River 10K", "RUN", "2026-05-02 06:45:00", 10_000.0, 2_800L, 3.57)
        linkActiveDevices(w3, antHrmId, fusedId)
        insertExtrema(w3, SensorType.HR, ExtremaType.AVG, 154.0)
        insertExtrema(w3, SensorType.HR, ExtremaType.MAX, 176.0)
        insertExtrema(w3, SensorType.ALTITUDE, ExtremaType.MAX, 520.0)

        // Morning HRV entries across 2025 & 2026 + one high-artifact (> 5%) reading that MUST be excluded
        val hrvDb = HrvReadinessDatabaseManager.getInstance(context)
        hrvDb.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_752_127_200_000L,
                dateIso = "2025-07-10",
                timezoneId = "UTC",
                restingHrBpm = 52,
                rmssdMs = 54.0,
                artifactRatePct = 1.2,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )
        hrvDb.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_773_471_600_000L,
                dateIso = "2026-03-14",
                timezoneId = "UTC",
                restingHrBpm = 48,
                rmssdMs = 62.0,
                artifactRatePct = 0.8,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )
        hrvDb.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_777_705_200_000L,
                dateIso = "2026-05-02",
                timezoneId = "UTC",
                restingHrBpm = 48,
                rmssdMs = 66.0,
                artifactRatePct = 1.5,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )
        // High-artifact outlier (> 5%) must be ignored
        hrvDb.insertEntry(
            HrvReadinessEntry(
                timestampMs = 1_777_800_000_000L,
                dateIso = "2026-05-03",
                timezoneId = "UTC",
                restingHrBpm = 99,
                rmssdMs = 250.0,
                artifactRatePct = 12.5,
                posture = HrvPosture.SUPINE,
                isPrimaryForDay = true
            )
        )

        val allTime = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)

        // 1. Technical Sensor Telemetry checks
        val telemetry = allTime.sensorTelemetry
        assertTrue(telemetry.hasContent)
        assertEquals(2, telemetry.protocolBreakdown.antPlusDevices)
        assertEquals(1, telemetry.protocolBreakdown.bleDevices)
        assertEquals(1, telemetry.protocolBreakdown.attFusedDevices)
        assertEquals(4, telemetry.protocolBreakdown.totalActiveDevices)
        assertEquals(3, telemetry.protocolBreakdown.trackedDeviceSessions)
        assertEquals(3.0, telemetry.protocolBreakdown.averageSensorsPerSession, 0.01) // (4+3+2)/3 = 3.0

        val hrCov = telemetry.channelCoverage.first { it.channel == SensorChannelKind.HEART_RATE }
        val pwrCov = telemetry.channelCoverage.first { it.channel == SensorChannelKind.POWER }
        val radarCov = telemetry.channelCoverage.first { it.channel == SensorChannelKind.RADAR }
        assertEquals(100, hrCov.coveragePct)
        assertEquals(3, hrCov.workoutCount)
        assertEquals(67, pwrCov.coveragePct)
        assertEquals(2, pwrCov.workoutCount)
        assertEquals(67, radarCov.coveragePct)
        assertEquals(3, telemetry.multiSensorWorkoutsCount)
        assertEquals(100, telemetry.multiSensorCoveragePct)

        val radar = telemetry.radarTelemetry
        assertNotNull(radar)
        assertEquals(2, radar!!.radarWorkoutsCount)
        assertEquals(73, radar.totalVehiclesTracked) // 42 + 31
        assertEquals(4, radar.largeVehiclesTracked)
        assertEquals(27.0, radar.maxApproachSpeedMps!!, 0.01)

        // 2. Physiology Evolution checks
        val physiology = allTime.physiologyEvolution
        assertTrue(physiology.hasContent)

        val hrv = physiology.hrvReadiness
        assertNotNull(hrv)
        assertEquals(3, hrv!!.sampleCount) // high-artifact row excluded
        assertEquals(60.67, hrv.avgRmssdMs, 0.1) // (54+62+66)/3
        assertEquals(10.0, hrv.rmssdDeltaMs!!, 0.1) // 2026 mean (64.0) - 2025 mean (54.0) = +10.0
        assertEquals(49.33, hrv.avgRestingHrBpm!!, 0.1)
        assertEquals(-4.0, hrv.restingHrDeltaBpm!!, 0.1) // 48 - 52
        assertEquals(listOf(2025, 2026), hrv.rmssdSeries.map { it.bucketKey })

        val ef = physiology.aerobicEfficiency
        assertNotNull(ef)
        assertTrue(ef!!.isPowerBased)
        assertEquals(2, ef.sampleCount)
        assertEquals(1.498, ef.avgEf, 0.02) // avg(1.42, 224/142=1.577)
        assertTrue("EF delta should reflect 2025->2026 gain", ef.efDelta!! > 0.10)
        assertEquals(4.2, ef.avgDecouplingPct!!, 0.01)

        val cardio = physiology.cardioOutput
        assertNotNull(cardio)
        assertEquals(148, cardio!!.avgHrBpm)
        assertEquals(184, cardio.peakHrBpm)
        assertEquals(216, cardio.avgPowerWatts)
        assertEquals(690, cardio.peakPowerWatts)

        // 3. Horizon (2026) + Sport (RUNNING) filter reactivity check
        val run2026 = repository.loadJourneyData(SportingHorizon.Year(2026), SportingSportFilter.RUNNING)
        assertEquals(1, run2026.sensorTelemetry.protocolBreakdown.antPlusDevices)
        assertEquals(0, run2026.sensorTelemetry.protocolBreakdown.bleDevices)
        assertEquals(1, run2026.sensorTelemetry.protocolBreakdown.attFusedDevices)
        assertNull("Radar must be omitted for Running filter", run2026.sensorTelemetry.radarTelemetry)
        assertTrue(
            "Power channel must be omitted when 0 running power rides exist",
            run2026.sensorTelemetry.channelCoverage.none { it.channel == SensorChannelKind.POWER }
        )
        val runEf = run2026.physiologyEvolution.aerobicEfficiency
        assertNotNull(runEf)
        assertFalse("Running EF must be speed-based (m/min/bpm)", runEf!!.isPowerBased)
        assertEquals((3.57 * 60.0) / 154.0, runEf.avgEf, 0.02)
        // HRV filtered strictly to 2026 (March + May -> 2 monthly buckets)
        val hrv2026 = run2026.physiologyEvolution.hrvReadiness
        assertNotNull(hrv2026)
        assertEquals(2, hrv2026!!.sampleCount)
        assertEquals(listOf(3, 5), hrv2026.rmssdSeries.map { it.bucketKey })
        assertTrue(hrv2026.rmssdSeries.all { it.isMonthly })
    }

    @Tst("TST-SPT-013")
    @Test
    fun testOutlierResilientBoundsAndUnitFormatters_clampAnomaliesAndRespectImperialUnits() {
        val bounds = SportingJourneyTelemetryQueries.computeOutlierResilientBounds(
            listOf(1.40, 1.45, 1.48, 1.52, 1.55, 99.0)
        )
        assertTrue("Extreme outlier 99.0 must be clamped below 5.0", bounds.maxValue < 5.0)
        assertTrue("Lower bound must stay near normal range", bounds.minValue in 1.2..1.45)

        val flatBounds = SportingJourneyTelemetryQueries.computeOutlierResilientBounds(listOf(60.0, 60.0))
        assertTrue("Flat series must still provide non-zero vertical span", flatBounds.maxValue > flatBounds.minValue)

        assertEquals("90 km/h", formatApproachSpeed(25.0, isImperial = false, locale = Locale.US))
        assertEquals("56 mph", formatApproachSpeed(25.0, isImperial = true, locale = Locale.US))
        assertEquals("1.54 W/bpm", formatEfValue(1.54, isPowerBased = true, isImperial = false, locale = Locale.US))
        assertEquals(
            "1.40 m/min/bpm",
            formatEfValue(1.40, isPowerBased = false, isImperial = false, locale = Locale.US)
        )
        assertEquals(
            "1.53 yd/min/bpm",
            formatEfValue(1.40, isPowerBased = false, isImperial = true, locale = Locale.US)
        )
        assertEquals("4:40 /km", formatRunningPace(3.5714, isImperial = false))
        assertEquals("7:31 /mi", formatRunningPace(3.5714, isImperial = true))
        assertEquals("+4.2", formatSignedDecimal(4.2, 1, Locale.US))
        assertEquals("−2.5", formatSignedDecimal(-2.5, 1, Locale.US))
    }

    @Tst("TST-SPT-015.2")
    @Test
    fun testPhysiologyQueriesAndFormatters_nonFiniteSafetyAndDualEfCohortsUnderAll_tstSpt015_2() = runTest {
        // 1. Mixed Cycling (Power EF) + Running (Speed EF) under ALL must preserve BOTH cohorts via secondaryCohort
        val b1 = insertWorkout("Bike 2025", "BIKE", "2025-06-10 08:00:00", 60_000.0, 7200L, 8.3)
        insertExtrema(b1, SensorType.HR, ExtremaType.AVG, 145.0)
        insertExtrema(b1, SensorType.POWER, ExtremaType.AVG, 210.0)
        insertExtrema(b1, SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR, 1.45)

        val b2 = insertWorkout("Bike 2026", "BIKE", "2026-04-10 08:00:00", 65_000.0, 7400L, 8.8)
        insertExtrema(b2, SensorType.HR, ExtremaType.AVG, 142.0)
        insertExtrema(b2, SensorType.POWER, ExtremaType.AVG, 220.0)
        insertExtrema(b2, SensorType.POWER, ExtremaType.EFFICIENCY_FACTOR, 1.55)

        val r1 = insertWorkout("Run 2025", "RUN", "2025-07-12 07:00:00", 10_000.0, 3000L, 3.33)
        insertExtrema(r1, SensorType.HR, ExtremaType.AVG, 154.0)
        insertExtrema(r1, SensorType.SPEED_mps, ExtremaType.EFFICIENCY_FACTOR, 1.30)

        val r2 = insertWorkout("Run 2026", "RUN", "2026-05-12 07:00:00", 10_000.0, 2800L, 3.57)
        insertExtrema(r2, SensorType.HR, ExtremaType.AVG, 152.0)
        insertExtrema(r2, SensorType.SPEED_mps, ExtremaType.EFFICIENCY_FACTOR, 1.42)

        val allData = repository.loadJourneyData(SportingHorizon.AllTime, SportingSportFilter.ALL)
        val primaryEf = requireNotNull(allData.physiologyEvolution.aerobicEfficiency)
        assertTrue("Primary EF cohort should remain Power when counts tie (2 vs 2)", primaryEf.isPowerBased)
        assertEquals(2, primaryEf.sampleCount)
        assertEquals(2, primaryEf.series.size)

        val secondaryEf = requireNotNull(primaryEf.secondaryCohort) {
            "Speed EF cohort must be preserved in secondaryCohort under SportingSportFilter.ALL"
        }
        assertFalse("Secondary EF cohort must be Speed-based", secondaryEf.isPowerBased)
        assertEquals(2, secondaryEf.sampleCount)
        assertEquals(2, secondaryEf.series.size)
        assertEquals(1.36, secondaryEf.avgEf, 0.02)

        // 2. Non-finite inputs across canonical formatters and SportingJourney formatters must never crash
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals("--", formatAverageSpeed(bad, isImperial = false, locale = Locale.US))
            assertEquals("--", formatAverageSpeed(bad, isImperial = true, locale = Locale.US))
            assertEquals("--", formatRunningPace(bad, isImperial = false, locale = Locale.US))
            assertEquals("--", formatRunningPace(bad, isImperial = true, locale = Locale.US))
            assertEquals("--", formatApproachSpeed(bad, isImperial = false, locale = Locale.US))
            assertEquals("--", formatEfValue(bad, isPowerBased = true, isImperial = false, locale = Locale.US))
            assertEquals("--", formatSignedDecimal(bad, 1, Locale.US))
            assertEquals(0.0, convertEfForDisplay(bad, isPowerBased = false, isImperial = true), 0.0)
            assertEquals(0.0, DistanceFormatter.metersToUserUnit(bad, MyUnits.IMPERIAL), 0.0)
            assertEquals("--", SpeedFormatter().formatMpsWithShortUnits(bad, 1, MyUnits.METRIC, Locale.US))
            assertEquals("--", PaceFormatter().formatMpsWithShortUnits(bad, MyUnits.METRIC, Locale.US))
        }
        assertEquals("km", DistanceFormatter.shortUnitSuffix(MyUnits.METRIC))
        assertEquals("mi", DistanceFormatter.shortUnitSuffix(MyUnits.IMPERIAL))
        assertEquals("28.8 km/h", formatAverageSpeed(8.0, isImperial = false, locale = Locale.US))
        assertEquals("17.9 mph", formatAverageSpeed(8.0, isImperial = true, locale = Locale.US))
    }

    private fun insertDevice(name: String, type: DeviceType, protocol: Protocol): Long {
        val db = DevicesDatabaseManager.getInstance(context).database
        val cv = ContentValues().apply {
            put(DevicesDbHelper.NAME, name)
            put(DevicesDbHelper.DEVICE_TYPE, type.name)
            put(DevicesDbHelper.PROTOCOL, protocol.name)
            put(DevicesDbHelper.PAIRED, 1)
        }
        return db.insert(DevicesDbHelper.DEVICES, null, cv)
    }

    private fun linkActiveDevices(workoutId: Long, vararg deviceIds: Long) {
        val helper = ActiveDevicesDbHelper.getInstance(context)
        deviceIds.forEach { helper.addActiveDevice(workoutId, it) }
    }

    private fun insertWorkout(
        name: String,
        sport: String,
        timeStart: String,
        distanceM: Double,
        activeS: Long,
        speedAvgMps: Double?
    ): Long {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, name)
            put(WorkoutSummaries.B_SPORT, sport)
            put(WorkoutSummaries.TIME_START, timeStart)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, distanceM)
            put(WorkoutSummaries.TIME_ACTIVE_s, activeS)
            if (speedAvgMps != null) put(WorkoutSummaries.SPEED_AVERAGE_mps, speedAvgMps)
            put(WorkoutSummaries.FINISHED, 1)
        }
        return dbManager.database.insert(WorkoutSummaries.TABLE, null, cv)
    }

    private fun insertExtrema(
        workoutId: Long,
        sensorType: SensorType,
        extremaType: ExtremaType,
        value: Double
    ) {
        val cv = ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_ID, workoutId)
            put(WorkoutSummaries.SENSOR_TYPE, sensorType.name)
            put(WorkoutSummaries.EXTREMA_TYPE, extremaType.name)
            put(WorkoutSummaries.VALUE, value)
        }
        dbManager.database.insert(WorkoutSummaries.TABLE_EXTREMA_VALUES, null, cv)
    }
}
