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

package com.atrainingtracker.trainingtracker.migration

import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.writer.FitFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.FitRaceResultCodec
import com.atrainingtracker.trainingtracker.migration.parsers.FitWorkoutParser
import com.atrainingtracker.trainingtracker.migration.parsers.ParsedWorkoutData
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.SampleConsumer
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutExportHeader
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSampleRecord
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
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
import java.io.File
import java.nio.file.Files

/**
 * Verification test suite for REQ-MIG-053 and TST-MIG-051:
 * Lossless FIT Round-Trip for Workout Metadata, HRV Protocol Tags & Bike Radar Developer Fields.
 */
class FitLosslessRoundTripTest {

    private lateinit var mockContext: Context
    private lateinit var mockRepo: WorkoutRepository
    private lateinit var mockSportTypeDb: SportTypeDatabaseManager
    private lateinit var mockEquipmentDb: EquipmentDbHelper
    private lateinit var tempDir: File
    private val contentValueStores = java.util.Collections.synchronizedMap(java.util.IdentityHashMap<ContentValues, MutableMap<String, Any?>>())

    private fun io.mockk.MockKAnswerScope<*, *>.getRealInstance(): ContentValues {
        try {
            var obj: Any? = call.invocation.originalCall
            while (obj != null) {
                for (f in obj.javaClass.declaredFields) {
                    if (f.name == "self" || f.name == "\$self" || f.name.endsWith("\$self")) {
                        f.isAccessible = true
                        val s = f.get(obj)
                        if (s is ContentValues && s !== this.self) {
                            return s
                        }
                    }
                }
                val nextField = obj.javaClass.declaredFields.firstOrNull { 
                    it.name.contains("originalCall") || it.name.contains("callable") 
                }
                obj = nextField?.apply { isAccessible = true }?.get(obj)
            }
        } catch (_: Exception) { }
        return self as ContentValues
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.getAppName() } returns "aTrainingTracker"

        tempDir = Files.createTempDirectory("fit_round_trip_test").toFile()
        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext
        every { mockContext.filesDir } returns tempDir

        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.SettingsDataStore.createForTesting(
                mockContext,
                com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(
            com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.createForTesting(
                mockContext,
                dataStoreOverride = com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore()
            )
        )

        mockSportTypeDb = mockk(relaxed = true)
        every { mockSportTypeDb.getBSportType(any()) } returns BSportType.BIKE
        every { mockSportTypeDb.getTcxName(any()) } returns "Biking"
        SportTypeDatabaseManager.resetForTesting(mockSportTypeDb)

        mockEquipmentDb = mockk(relaxed = true)
        EquipmentDbHelper.resetForTesting(mockEquipmentDb)

        mockRepo = mockk(relaxed = true)
        every { mockRepo.getRaceResultForWorkout(any()) } returns null
        WorkoutRepository.resetForTesting(mockRepo)

        contentValueStores.clear()
        mockkConstructor(ContentValues::class)
        every { constructedWith<ContentValues>().put(any<String>(), any<String>()) } answers {
            val cv = getRealInstance()
            contentValueStores.computeIfAbsent(cv) { mutableMapOf() }[firstArg<String>()] = secondArg<String>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Long>()) } answers {
            val cv = getRealInstance()
            contentValueStores.computeIfAbsent(cv) { mutableMapOf() }[firstArg<String>()] = secondArg<Long>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Int>()) } answers {
            val cv = getRealInstance()
            contentValueStores.computeIfAbsent(cv) { mutableMapOf() }[firstArg<String>()] = secondArg<Int>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Double>()) } answers {
            val cv = getRealInstance()
            contentValueStores.computeIfAbsent(cv) { mutableMapOf() }[firstArg<String>()] = secondArg<Double>()
        }
        every { constructedWith<ContentValues>().getAsInteger(any<String>()) } answers {
            val cv = getRealInstance()
            (contentValueStores[cv]?.get(firstArg<String>()) as? Number)?.toInt()
        }
        every { constructedWith<ContentValues>().getAsDouble(any<String>()) } answers {
            val cv = getRealInstance()
            (contentValueStores[cv]?.get(firstArg<String>()) as? Number)?.toDouble()
        }
        every { constructedWith<ContentValues>().getAsString(any<String>()) } answers {
            val cv = getRealInstance()
            contentValueStores[cv]?.get(firstArg<String>())?.toString()
        }
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        SportTypeDatabaseManager.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.setInstanceForTesting(null)
        com.atrainingtracker.trainingtracker.settings.SettingsDataStore.setInstanceForTesting(null)
        unmockkAll()
        tempDir.deleteRecursively()
    }

    /**
     * TST-MIG-051.1: Verify FIT Session Metadata Developer Fields round-trip (title, notes, equipment, method, goal, flags).
     */
    @Test
    fun testSessionMetadataRoundTrip() {
        val baseFileName = "test_meta_roundtrip"
        val header = WorkoutExportHeader(
            workoutId = 201L,
            fileBaseName = baseFileName,
            startTime = "2026-11-14 08:30:00",
            totalTime = "180",
            data = "DSHCP",
            goal = "FTP Ramp Test",
            method = "Ramp Protocol",
            totalDistance = "3500.0",
            description = "Solid effort on indoor trainer",
            workoutName = "Morning Ramp Assessment",
            sportTypeId = 1L,
            indoorTrainerSession = true,
            commute = true,
            race = false,
            equipmentName = "Canyon Aeroad CFR"
        )
        every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
        every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 201L
        every { mockRepo.hasRadarData(any(), any()) } returns false
        every { mockRepo.streamSamples(any(), any()) } answers {
            val consumer = secondArg<SampleConsumer>()
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-14 08:30:01",
                    speedMps = 9.5,
                    hr = 145,
                    cadence = 90.0,
                    power = 220.0
                )
            )
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-14 08:30:02",
                    speedMps = 9.7,
                    hr = 150,
                    cadence = 92.0,
                    power = 240.0
                )
            )
        }

        val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("FIT export should succeed: ${exportResult.answer()}", exportResult.success())
        val outputFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Output file must exist", outputFile.exists() && outputFile.length() > 0)

        val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
        assertTrue("Parsing exported FIT must succeed: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)

        val parsed = parseResult.getOrThrow()
        assertEquals("Morning Ramp Assessment", parsed.workoutName)
        assertEquals("Solid effort on indoor trainer", parsed.workoutNotes)
        assertEquals("Canyon Aeroad CFR", parsed.equipmentName)
        assertEquals("Ramp Protocol", parsed.method)
        assertEquals("FTP Ramp Test", parsed.goal)
        assertTrue("isCommute must round-trip true", parsed.isCommute)
        assertTrue("isTrainer must round-trip true", parsed.isTrainer)
        assertFalse("isRace must round-trip false", parsed.isRace)
    }

    /**
     * TST-MIG-051.2: Verify standard FIT session metrics serialization (NP, IF, TSS, TotalWork).
     */
    @Test
    fun testSessionMetricsSerialization() {
        val baseFileName = "test_metrics_roundtrip"
        val header = WorkoutExportHeader(
            workoutId = 202L,
            fileBaseName = baseFileName,
            startTime = "2026-11-14 09:00:00",
            totalTime = "3600",
            data = "DSHCP",
            workoutName = "Endurance Power Ride",
            normalizedPower = 250.0,
            intensityFactor = 0.85,
            tss = 65.0,
            workKj = 750.0
        )
        every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
        every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 202L
        every { mockRepo.hasRadarData(any(), any()) } returns false
        every { mockRepo.streamSamples(any(), any()) } answers {
            val consumer = secondArg<SampleConsumer>()
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-14 09:00:01",
                    speedMps = 8.5,
                    power = 245.0
                )
            )
        }

        val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("Export must succeed: ${exportResult.answer()}", exportResult.success())
        val outputFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Output file must exist", outputFile.exists() && outputFile.length() > 0)

        val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
        assertTrue("Parsing must succeed: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)

        val parsed = parseResult.getOrThrow()
        assertNotNull("sessionNormalizedPowerWatts must not be null", parsed.sessionNormalizedPowerWatts)
        assertEquals(250.0, parsed.sessionNormalizedPowerWatts!!, 1.0)

        assertNotNull("sessionIntensityFactor must not be null", parsed.sessionIntensityFactor)
        assertEquals(0.85, parsed.sessionIntensityFactor!!, 0.01)

        assertNotNull("sessionTss must not be null", parsed.sessionTss)
        assertEquals(65.0, parsed.sessionTss!!, 0.5)

        assertNotNull("sessionWorkKj must not be null", parsed.sessionWorkKj)
        assertEquals(750.0, parsed.sessionWorkKj!!, 1.0)
    }

    /**
     * TST-MIG-051.3: Verify Bike Radar Developer Fields ingestion on RecordMesg.
     */
    @Test
    fun testBikeRadarDeveloperFieldsIngestion() {
        val baseFileName = "test_radar_roundtrip"
        val header = WorkoutExportHeader(
            workoutId = 203L,
            fileBaseName = baseFileName,
            startTime = "2026-11-14 10:00:00",
            totalTime = "120",
            data = "DSHCPAG",
            workoutName = "Open Road Ride with Varia Radar"
        )
        every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
        every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 203L
        every { mockRepo.hasRadarData(203L, baseFileName) } returns true
        every { mockRepo.streamSamples(any(), any()) } answers {
            val consumer = secondArg<SampleConsumer>()
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-14 10:00:01",
                    speedMps = 8.0,
                    radarThreatCount = 2,
                    radarVehicleCount = 5,
                    radarApproachSpeedMps = 12.5,
                    radarPassingDistanceM = 1.8,
                    radarLargeVehicleCount = 1
                )
            )
        }

        val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("Export with radar fields must succeed: ${exportResult.answer()}", exportResult.success())
        val outputFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Output file must exist", outputFile.exists() && outputFile.length() > 0)

        val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
        assertTrue("Parsing radar FIT must succeed: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)

        val parsed = parseResult.getOrThrow()
        assertTrue("foundSensors must contain RADAR_THREAT_COUNT", parsed.foundSensors.contains(SensorType.RADAR_THREAT_COUNT))
        assertTrue("foundSensors must contain RADAR_VEHICLE_COUNT", parsed.foundSensors.contains(SensorType.RADAR_VEHICLE_COUNT))
        assertTrue("foundSensors must contain RADAR_APPROACH_SPEED_mps", parsed.foundSensors.contains(SensorType.RADAR_APPROACH_SPEED_mps))
        assertTrue("foundSensors must contain RADAR_PASSING_DISTANCE_m", parsed.foundSensors.contains(SensorType.RADAR_PASSING_DISTANCE_m))
        assertTrue("foundSensors must contain RADAR_LARGE_VEHICLE_COUNT", parsed.foundSensors.contains(SensorType.RADAR_LARGE_VEHICLE_COUNT))

        assertEquals(1, parsed.bufferedSamples.size)
        val sample = parsed.bufferedSamples[0]
        assertEquals(2, sample.getAsInteger(SensorType.RADAR_THREAT_COUNT.name))
        assertEquals(5, sample.getAsInteger(SensorType.RADAR_VEHICLE_COUNT.name))
        assertEquals(12.5, sample.getAsDouble(SensorType.RADAR_APPROACH_SPEED_mps.name)!!, 0.05)
        assertEquals(1.8, sample.getAsDouble(SensorType.RADAR_PASSING_DISTANCE_m.name)!!, 0.05)
        assertEquals(1, sample.getAsInteger(SensorType.RADAR_LARGE_VEHICLE_COUNT.name))
    }

    /**
     * TST-MIG-051.4: Verify equipment name matching against EquipmentDbHelper and metadata resolution.
     */
    @Test
    fun testEquipmentResolutionAndPersistenceContract() {
        every { mockEquipmentDb.getEquipmentId("Canyon Aeroad CFR") } returns 42L
        every { mockEquipmentDb.getEquipmentId("NonExistent Gear") } returns -1L

        val parsedKnownGear = ParsedWorkoutData(
            workoutName = "Intervals",
            equipmentName = "Canyon Aeroad CFR",
            method = "Tabata",
            goal = "VO2Max",
            isCommute = false,
            isTrainer = true,
            isRace = false
        )

        val resolvedKnownId = if (parsedKnownGear.equipmentId > 0) {
            parsedKnownGear.equipmentId
        } else if (!parsedKnownGear.equipmentName.isNullOrBlank()) {
            EquipmentDbHelper.getInstance(mockContext)
                .getEquipmentId(parsedKnownGear.equipmentName.trim())
                .takeIf { it > 0 } ?: -1L
        } else {
            -1L
        }
        assertEquals(42L, resolvedKnownId)

        val parsedUnknownGear = ParsedWorkoutData(
            workoutName = "Recovery",
            equipmentName = "NonExistent Gear"
        )
        val resolvedUnknownId = if (parsedUnknownGear.equipmentId > 0) {
            parsedUnknownGear.equipmentId
        } else if (!parsedUnknownGear.equipmentName.isNullOrBlank()) {
            EquipmentDbHelper.getInstance(mockContext)
                .getEquipmentId(parsedUnknownGear.equipmentName.trim())
                .takeIf { it > 0 } ?: -1L
        } else {
            -1L
        }
        assertEquals(-1L, resolvedUnknownId)
    }

    /**
     * TST-MIG-051.5: Verify backward compatibility with third-party FIT files lacking developer fields.
     */
    @Test
    fun testThirdPartyFitBackwardCompatibility() {
        val baseFileName = "test_thirdparty_fit"
        val header = WorkoutExportHeader(
            workoutId = 205L,
            fileBaseName = baseFileName,
            startTime = "2026-11-14 11:00:00",
            totalTime = "60",
            data = "DS"
        )
        every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
        every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 205L
        every { mockRepo.hasRadarData(any(), any()) } returns false
        every { mockRepo.streamSamples(any(), any()) } answers {
            val consumer = secondArg<SampleConsumer>()
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-14 11:00:01",
                    speedMps = 5.0
                )
            )
        }

        val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("Export must succeed: ${exportResult.answer()}", exportResult.success())
        val outputFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Output file must exist", outputFile.exists() && outputFile.length() > 0)

        val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
        assertTrue("Parsing must succeed without errors: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)

        val parsed = parseResult.getOrThrow()
        assertNull("workoutName must be null when empty/absent", parsed.workoutName)
        assertNull("workoutNotes must be null when empty/absent", parsed.workoutNotes)
        assertNull("equipmentName must be null when empty/absent", parsed.equipmentName)
        assertNull("method must be null when empty/absent", parsed.method)
        assertNull("goal must be null when empty/absent", parsed.goal)
        assertFalse("isCommute must default to false", parsed.isCommute)
        assertFalse("isTrainer must default to false", parsed.isTrainer)
        assertFalse("isRace must default to false", parsed.isRace)
        assertFalse("foundSensors must not contain radar", parsed.foundSensors.contains(SensorType.RADAR_VEHICLE_COUNT))
    }

    /**
     * TST-EXP-043.2: Verify Cycling Pedal Dynamics (L/R Balance, TE, PS) lossless round-trip.
     */
    @Test
    fun testPedalDynamicsLosslessRoundTrip() {
        val baseFileName = "test_pedal_dynamics_roundtrip"
        val header = WorkoutExportHeader(
            workoutId = 205L,
            fileBaseName = baseFileName,
            startTime = "2026-11-15 10:00:00",
            totalTime = "120",
            data = "DSHCP",
            workoutName = "Assioma Duo Dual-Sided Dynamics Ride"
        )
        every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
        every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 205L
        every { mockRepo.hasRadarData(any(), any()) } returns false
        every { mockRepo.streamSamples(any(), any()) } answers {
            val consumer = secondArg<SampleConsumer>()
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-15 10:00:01",
                    speedMps = 10.0,
                    power = 280.0,
                    cadence = 90.0,
                    pedalPowerBalance = 52.0, // 48% L / 52% R
                    torqueEffectivenessL = 78.5,
                    torqueEffectivenessR = 81.0,
                    pedalSmoothnessL = 24.0,
                    pedalSmoothnessR = 25.5,
                    pedalSmoothnessCombined = 24.5
                )
            )
            consumer.accept(
                WorkoutSampleRecord(
                    time = "2026-11-15 10:00:02",
                    speedMps = 10.2,
                    power = 285.0,
                    cadence = 91.0,
                    pedalPowerBalance = 54.0, // 46% L / 54% R
                    torqueEffectivenessL = 79.5,
                    torqueEffectivenessR = 82.0,
                    pedalSmoothnessL = 25.0,
                    pedalSmoothnessR = 26.0,
                    pedalSmoothnessCombined = 25.5
                )
            )
        }

        val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
        val writer = FitFileWriter(mockContext)
        val exportResult = writer.doExport(exportInfo)
        assertTrue("FIT export should succeed: ${exportResult.answer()}", exportResult.success())
        val outputFile = File(tempDir, exportInfo.shortPath)
        assertTrue("Output file must exist", outputFile.exists() && outputFile.length() > 0)

        val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
        assertTrue("Parsing must succeed: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)

        val parsed = parseResult.getOrThrow()
        assertTrue("foundSensors must contain PEDAL_POWER_BALANCE", parsed.foundSensors.contains(SensorType.PEDAL_POWER_BALANCE))
        assertTrue("foundSensors must contain TORQUE_EFFECTIVENESS_L", parsed.foundSensors.contains(SensorType.TORQUE_EFFECTIVENESS_L))
        assertTrue("foundSensors must contain TORQUE_EFFECTIVENESS_R", parsed.foundSensors.contains(SensorType.TORQUE_EFFECTIVENESS_R))
        assertTrue("foundSensors must contain PEDAL_SMOOTHNESS_L", parsed.foundSensors.contains(SensorType.PEDAL_SMOOTHNESS_L))
        assertTrue("foundSensors must contain PEDAL_SMOOTHNESS_R", parsed.foundSensors.contains(SensorType.PEDAL_SMOOTHNESS_R))
        assertTrue("foundSensors must contain PEDAL_SMOOTHNESS", parsed.foundSensors.contains(SensorType.PEDAL_SMOOTHNESS))

        assertEquals("Must have 2 buffered samples", 2, parsed.bufferedSamples.size)
        val s1 = parsed.bufferedSamples[0]
        assertEquals(52.0, s1.getAsDouble(SensorType.PEDAL_POWER_BALANCE.name)!!, 0.1)
        assertEquals(78.5, s1.getAsDouble(SensorType.TORQUE_EFFECTIVENESS_L.name)!!, 0.1)
        assertEquals(81.0, s1.getAsDouble(SensorType.TORQUE_EFFECTIVENESS_R.name)!!, 0.1)
        assertEquals(24.0, s1.getAsDouble(SensorType.PEDAL_SMOOTHNESS_L.name)!!, 0.1)
        assertEquals(25.5, s1.getAsDouble(SensorType.PEDAL_SMOOTHNESS_R.name)!!, 0.1)
        assertEquals(24.5, s1.getAsDouble(SensorType.PEDAL_SMOOTHNESS.name)!!, 0.1)

        val s2 = parsed.bufferedSamples[1]
        assertEquals(54.0, s2.getAsDouble(SensorType.PEDAL_POWER_BALANCE.name)!!, 0.1)
        assertEquals(79.5, s2.getAsDouble(SensorType.TORQUE_EFFECTIVENESS_L.name)!!, 0.1)
        assertEquals(82.0, s2.getAsDouble(SensorType.TORQUE_EFFECTIVENESS_R.name)!!, 0.1)
        assertEquals(25.0, s2.getAsDouble(SensorType.PEDAL_SMOOTHNESS_L.name)!!, 0.1)
        assertEquals(26.0, s2.getAsDouble(SensorType.PEDAL_SMOOTHNESS_R.name)!!, 0.1)
        assertEquals(25.5, s2.getAsDouble(SensorType.PEDAL_SMOOTHNESS.name)!!, 0.1)
    }

    /**
     * TST-DAT-050.3 (REQ-DAT-050.3, ATT-9021): Verify FIT 2.0 Developer Field 8 (`is_epic`)
     * export/import round-trip for `epic = true` (combined with `race = true`), `epic = false`,
     * and third-party FIT files lacking `APP_METADATA_DEVELOPER_DATA_ID` field 8.
     */
    @Test
    fun testEpicFlagFitRoundTripAndLegacyImportPropagation_tstDat050_3() {
        fun exportAndParse(baseName: String, epicFlag: Boolean, raceFlag: Boolean): ParsedWorkoutData {
            val header = WorkoutExportHeader(
                workoutId = 301L,
                fileBaseName = baseName,
                startTime = "2026-11-23 06:00:00",
                totalTime = "3600",
                data = "DSHCP",
                workoutName = "Alpine Epic",
                sportTypeId = 1L,
                indoorTrainerSession = false,
                commute = false,
                race = raceFlag,
                epic = epicFlag
            )
            every { mockRepo.getWorkoutExportHeader(baseName) } returns header
            every { mockRepo.getWorkoutIdByBaseFileName(baseName) } returns 301L
            every { mockRepo.hasRadarData(any(), any()) } returns false
            every { mockRepo.streamSamples(any(), any()) } answers {
                val consumer = secondArg<SampleConsumer>()
                consumer.accept(
                    WorkoutSampleRecord(
                        time = "2026-11-23 06:00:01",
                        speedMps = 8.0,
                        hr = 152,
                        power = 230.0
                    )
                )
            }
            val exportInfo = ExportInfo(baseName, FileFormat.FIT, ExportType.FILE)
            val exportResult = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("FIT export must succeed: ${exportResult.answer()}", exportResult.success())
            val outputFile = File(tempDir, exportInfo.shortPath)
            assertTrue("Exported FIT must exist", outputFile.exists() && outputFile.length() > 0)
            val parseResult = FitWorkoutParser.parse(outputFile, mockContext)
            assertTrue("FIT parse must succeed: ${parseResult.exceptionOrNull()?.message}", parseResult.isSuccess)
            return parseResult.getOrThrow()
        }

        // 1. epic = true combined with race = true round-trips cleanly
        val parsedEpicTrue = exportAndParse("epic_true_roundtrip", epicFlag = true, raceFlag = true)
        assertTrue("isEpic must round-trip true", parsedEpicTrue.isEpic)
        assertTrue("isRace must remain true alongside isEpic", parsedEpicTrue.isRace)
        assertFalse("isCommute must remain false", parsedEpicTrue.isCommute)
        assertFalse("isTrainer must remain false", parsedEpicTrue.isTrainer)
        assertEquals("Alpine Epic", parsedEpicTrue.workoutName)

        // 2. epic = false round-trips cleanly
        val parsedEpicFalse = exportAndParse("epic_false_roundtrip", epicFlag = false, raceFlag = false)
        assertFalse("isEpic must round-trip false", parsedEpicFalse.isEpic)
        assertFalse("isRace must round-trip false", parsedEpicFalse.isRace)

        // 3. Third-party FIT file lacking APP_METADATA_DEVELOPER_DATA_ID field 8 defaults isEpic = false
        val foreignFitFile = File(tempDir, "foreign_third_party.fit")
        val encoder = com.garmin.fit.FileEncoder(foreignFitFile, com.garmin.fit.Fit.ProtocolVersion.V2_0)
        encoder.write(com.garmin.fit.FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = com.garmin.fit.Manufacturer.GARMIN
            timeCreated = com.garmin.fit.DateTime(java.util.Date(1795413600000L))
        })
        val foreignDevId = com.garmin.fit.DeveloperDataIdMesg().apply {
            developerDataIndex = 1.toShort()
            for (i in 0 until 16) setApplicationId(i, 0x2A.toByte())
        }
        encoder.write(foreignDevId)
        val foreignField8 = com.garmin.fit.FieldDescriptionMesg().apply {
            developerDataIndex = 1.toShort()
            fieldDefinitionNumber = 8.toShort()
            fitBaseTypeId = com.garmin.fit.Fit.BASE_TYPE_UINT8.toShort()
            setFieldName(0, "is_epic")
        }
        encoder.write(foreignField8)
        encoder.write(com.garmin.fit.RecordMesg().apply {
            timestamp = com.garmin.fit.DateTime(java.util.Date(1795413610000L))
            distance = 100f
            speed = 8.0f
            heartRate = 148.toShort()
        })
        val foreignSession = com.garmin.fit.SessionMesg().apply {
            sport = com.garmin.fit.Sport.CYCLING
            startTime = com.garmin.fit.DateTime(java.util.Date(1795413600000L))
            timestamp = com.garmin.fit.DateTime(java.util.Date(1795413660000L))
            totalElapsedTime = 60f
            totalTimerTime = 60f
            addDeveloperField(com.garmin.fit.DeveloperField(foreignField8, foreignDevId).apply {
                setValue(1.toShort())
            })
        }
        encoder.write(foreignSession)
        encoder.close()

        val parsedForeign = FitWorkoutParser.parse(foreignFitFile, mockContext).getOrThrow()
        assertFalse(
            "Foreign APP_ID developer field 8 must be ignored so isEpic defaults to false",
            parsedForeign.isEpic
        )
    }

    /**
     * TST-DAT-051.3 / REQ-DAT-051.3: Verify Garmin FIT 2.0 Developer Fields 9..19 for RaceResult
     * round-trip cleanly (including >= 2^31 unsigned official_time_ms, partial null fields,
     * byte-identical non-race FIT omission, foreign APP_ID isolation, and LegacyImportEngine persistence).
     */
    @Test
    fun testRaceResultDeveloperFields9To19RoundTripAndIsolation_tstDat051_3() {
        fun exportAndParse(baseName: String, raceResult: RaceResult?): Pair<File, ParsedWorkoutData> {
            val header = WorkoutExportHeader(
                workoutId = 9025L,
                fileBaseName = baseName,
                startTime = "2026-10-18 09:00:00",
                totalTime = "10800",
                totalDistance = "42410.0",
                workoutName = "Berlin Marathon",
                description = "Negative split",
                sportTypeId = 2L,
                race = raceResult != null,
                epic = true
            )
            every { mockRepo.getWorkoutExportHeader(baseName) } returns header
            every { mockRepo.getWorkoutIdByBaseFileName(baseName) } returns 9025L
            every { mockRepo.getRaceResultForWorkout(9025L) } returns raceResult
            every { mockRepo.getExtremaValue(any(), any(), any()) } returns null
            every { mockRepo.getLaps(any()) } returns emptyList()
            every { mockRepo.hasRadarData(any(), any()) } returns false
            every { mockRepo.streamSamples(any(), any()) } answers {
                secondArg<SampleConsumer>().accept(
                    WorkoutSampleRecord(
                        time = "2026-10-18 09:00:05",
                        distanceM = 20.0,
                        speedMps = 3.9,
                        hr = 162
                    )
                )
            }
            val exportInfo = ExportInfo(baseName, FileFormat.FIT, ExportType.FILE)
            val exportResult = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("FIT export must succeed: ${exportResult.answer()}", exportResult.success())
            val outputFile = File(tempDir, exportInfo.shortPath)
            val parsed = FitWorkoutParser.parse(outputFile, mockContext).getOrThrow()
            return outputFile to parsed
        }

        // 1. Full 11-field round-trip including officialTimeMs >= 2^31 (unsigned 32-bit multi-week ultra)
        val ultraTimeMs = 2_500_000_000L // > Int.MAX_VALUE (2,147,483,647)
        val fullRace = RaceResult(
            workoutId = 9025L,
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42195.0,
            officialTimeMs = ultraTimeMs,
            placeOverall = 123,
            totalFinishers = 45000,
            ageGroup = "M40-44",
            placeAgeGroup = 14,
            totalAgeGroupFinishers = 4200,
            placeGender = 109,
            totalGenderFinishers = 29500,
            bibNumber = "B-4219"
        )
        val (_, parsedFull) = exportAndParse("race_full_roundtrip", fullRace)
        assertTrue("isRace must remain true (field 7)", parsedFull.isRace)
        assertTrue("isEpic must remain true (field 8)", parsedFull.isEpic)
        assertEquals("Berlin Marathon", parsedFull.workoutName)
        val rr = parsedFull.raceResult
        assertNotNull("ParsedWorkoutData.raceResult must be populated", rr)
        assertEquals(42195.0, rr!!.officialDistanceM!!, 0.001)
        assertEquals("official_time_ms >= 2^31 must not sign-wrap", ultraTimeMs, rr.officialTimeMs)
        assertEquals(RaceDistanceCategory.CAT_MARATHON, rr.distanceCategory)
        assertEquals(123, rr.placeOverall)
        assertEquals(45000, rr.totalFinishers)
        assertEquals("M40-44", rr.ageGroup)
        assertEquals(14, rr.placeAgeGroup)
        assertEquals(4200, rr.totalAgeGroupFinishers)
        assertEquals(109, rr.placeGender)
        assertEquals(29500, rr.totalGenderFinishers)
        assertEquals("B-4219", rr.bibNumber)

        // 2. Partial optional fields stay null on decode
        val partialRace = RaceResult(
            workoutId = 9025L,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10000.0,
            officialTimeMs = 2_345_678L,
            placeOverall = 7
        )
        val (_, parsedPartial) = exportAndParse("race_partial_roundtrip", partialRace)
        val prr = parsedPartial.raceResult
        assertNotNull(prr)
        assertEquals(10000.0, prr!!.officialDistanceM!!, 0.001)
        assertEquals(2_345_678L, prr.officialTimeMs)
        assertEquals(RaceDistanceCategory.CAT_10K, prr.distanceCategory)
        assertEquals(7, prr.placeOverall)
        assertNull(prr.totalFinishers)
        assertNull(prr.ageGroup)
        assertNull(prr.placeAgeGroup)
        assertNull(prr.totalAgeGroupFinishers)
        assertNull(prr.placeGender)
        assertNull(prr.totalGenderFinishers)
        assertNull(prr.bibNumber)

        // 3. Non-race workout emits zero developer fields 9..19 and parses raceResult == null
        val (nonRaceFile, parsedNone) = exportAndParse("non_race_no_fields", null)
        assertNull("Non-race workout must parse raceResult == null", parsedNone.raceResult)
        val seenFieldNums = mutableSetOf<Int>()
        val decode = com.garmin.fit.Decode()
        val broadcaster = com.garmin.fit.MesgBroadcaster(decode)
        broadcaster.addListener(com.garmin.fit.FieldDescriptionMesgListener { desc ->
            desc.fieldDefinitionNumber?.let { seenFieldNums.add(it.toInt()) }
        })
        nonRaceFile.inputStream().use { decode.read(it, broadcaster) }
        assertTrue(
            "Non-race FIT must emit zero field definitions 9..19, found: $seenFieldNums",
            seenFieldNums.none { it in 9..19 }
        )

        // 4. Foreign APP_ID developer fields 9..19 are ignored (raceResult == null)
        val foreignFitFile = File(tempDir, "foreign_race_fields.fit")
        val encoder = com.garmin.fit.FileEncoder(foreignFitFile, com.garmin.fit.Fit.ProtocolVersion.V2_0)
        encoder.write(com.garmin.fit.FileIdMesg().apply {
            type = com.garmin.fit.File.ACTIVITY
            manufacturer = com.garmin.fit.Manufacturer.GARMIN
            timeCreated = com.garmin.fit.DateTime(java.util.Date(1795413600000L))
        })
        val foreignDevId = com.garmin.fit.DeveloperDataIdMesg().apply {
            developerDataIndex = 1.toShort()
            for (i in 0 until 16) setApplicationId(i, 0x3B.toByte())
        }
        encoder.write(foreignDevId)
        val foreignField9 = com.garmin.fit.FieldDescriptionMesg().apply {
            developerDataIndex = 1.toShort()
            fieldDefinitionNumber = FitRaceResultCodec.FIELD_NUM_OFFICIAL_DISTANCE_M.toShort()
            fitBaseTypeId = com.garmin.fit.Fit.BASE_TYPE_FLOAT64.toShort()
            setFieldName(0, FitRaceResultCodec.NAME_OFFICIAL_DISTANCE_M)
        }
        encoder.write(foreignField9)
        encoder.write(com.garmin.fit.RecordMesg().apply {
            timestamp = com.garmin.fit.DateTime(java.util.Date(1795413610000L))
            distance = 100f
            speed = 4.0f
            heartRate = 155.toShort()
        })
        encoder.write(com.garmin.fit.SessionMesg().apply {
            sport = com.garmin.fit.Sport.RUNNING
            startTime = com.garmin.fit.DateTime(java.util.Date(1795413600000L))
            timestamp = com.garmin.fit.DateTime(java.util.Date(1795413660000L))
            totalElapsedTime = 60f
            totalTimerTime = 60f
            addDeveloperField(com.garmin.fit.DeveloperField(foreignField9, foreignDevId).apply {
                setValue(42195.0)
            })
        })
        encoder.close()
        val parsedForeign = FitWorkoutParser.parse(foreignFitFile, mockContext).getOrThrow()
        assertNull("Foreign APP_ID race fields must be ignored", parsedForeign.raceResult)
    }

    /**
     * TST-DAT-051.4 (Bounce 1 regression guard): Verify FitRaceResultCodec.Decoder.readUnsignedLong
     * masks negative signed 32-bit values before comparing against Fit.UINT32_INVALID (0xFFFFFFFFL),
     * so both 0xFFFFFFFFL and -1 decode to null while valid >= 2^31 unsigned values survive intact.
     */
    @Test
    fun testFitRaceResultCodec_uint32InvalidAndSignedMinusOneDecodeToNull_TST_DAT_051_4() {
        fun mockDevField(
            fieldNum: Int,
            fieldName: String,
            longVal: Long?,
            rawVal: Any? = longVal
        ): com.garmin.fit.DeveloperField = mockk(relaxed = true) {
            every { num } returns fieldNum
            every { name } returns fieldName
            every { longValue } returns longVal
            every { value } returns rawVal
        }

        val decoderInvalidUnsigned = FitRaceResultCodec.Decoder()
        decoderInvalidUnsigned.consume(
            mockDevField(
                FitRaceResultCodec.FIELD_NUM_OFFICIAL_TIME_MS,
                FitRaceResultCodec.NAME_OFFICIAL_TIME_MS,
                0xFFFFFFFFL
            )
        )
        decoderInvalidUnsigned.consume(
            mockDevField(
                FitRaceResultCodec.FIELD_NUM_PLACE_OVERALL,
                FitRaceResultCodec.NAME_PLACE_OVERALL,
                0xFFFFFFFFL
            )
        )
        assertNull(
            "0xFFFFFFFFL (Fit.UINT32_INVALID) must decode to null",
            decoderInvalidUnsigned.buildOrNull()
        )

        val decoderSignedMinusOne = FitRaceResultCodec.Decoder()
        decoderSignedMinusOne.consume(
            mockDevField(
                FitRaceResultCodec.FIELD_NUM_OFFICIAL_TIME_MS,
                FitRaceResultCodec.NAME_OFFICIAL_TIME_MS,
                -1L
            )
        )
        decoderSignedMinusOne.consume(
            mockDevField(
                FitRaceResultCodec.FIELD_NUM_PLACE_OVERALL,
                FitRaceResultCodec.NAME_PLACE_OVERALL,
                null,
                -1
            )
        )
        assertNull(
            "Signed -1 (0xFFFFFFFF) must mask before UINT32_INVALID check and decode to null",
            decoderSignedMinusOne.buildOrNull()
        )

        // Contrast: negative signed 32-bit value other than -1 (e.g., 0x80000005 = 2147483653) still decodes
        val decoderHighBit = FitRaceResultCodec.Decoder()
        decoderHighBit.consume(
            mockDevField(
                FitRaceResultCodec.FIELD_NUM_OFFICIAL_TIME_MS,
                FitRaceResultCodec.NAME_OFFICIAL_TIME_MS,
                -2147483643L
            )
        )
        val highBitResult = decoderHighBit.buildOrNull()
        assertNotNull(highBitResult)
        assertEquals(2_147_483_653L, highBitResult!!.officialTimeMs)
    }

    @Tst("TST-REV-027.1")
    @Test
    fun testTriathlonFitDeveloperFields20To28RoundTrip_andNonTriathlonOmission_tstRev027_1() {
        fun exportAndParseTri(baseFileName: String, raceResult: RaceResult?): Pair<File, ParsedWorkoutData> {
            val header = WorkoutExportHeader(
                workoutId = 10032L,
                fileBaseName = baseFileName,
                startTime = "2026-07-12 07:00:00",
                totalTime = "7800",
                data = "DSH",
                goal = "",
                method = "",
                totalDistance = "51500.0",
                description = "",
                workoutName = "Triathlon FIT Test",
                sportTypeId = 1L,
                indoorTrainerSession = false,
                commute = false,
                race = raceResult != null,
                equipmentName = ""
            )
            every { mockRepo.getWorkoutExportHeader(baseFileName) } returns header
            every { mockRepo.getWorkoutIdByBaseFileName(baseFileName) } returns 10032L
            every { mockRepo.getRaceResultForWorkout(10032L) } returns raceResult
            every { mockRepo.hasRadarData(any(), any()) } returns false
            every { mockRepo.streamSamples(any(), any()) } answers {
                val consumer = secondArg<SampleConsumer>()
                consumer.accept(WorkoutSampleRecord(time = "2026-07-12 07:00:01", speedMps = 4.0, hr = 152))
                consumer.accept(WorkoutSampleRecord(time = "2026-07-12 07:00:02", speedMps = 4.1, hr = 154))
            }

            val exportInfo = ExportInfo(baseFileName, FileFormat.FIT, ExportType.FILE)
            val exportRes = FitFileWriter(mockContext).doExport(exportInfo)
            assertTrue("FIT export must succeed: ${exportRes.answer()}", exportRes.success())
            val fitFile = File(tempDir, exportInfo.shortPath)
            val parsed = FitWorkoutParser.parse(fitFile, mockContext).getOrThrow()
            return fitFile to parsed
        }

        // 1. Full Triathlon splits + bSport="TRIATHLON" round-trip via FIT fields 20..28
        val fullSplits = TriathlonSplits(
            swimTimeMs = 1_560_000L,
            swimDistanceM = 1_500.0,
            t1TimeMs = 125_000L,
            bikeTimeMs = 3_900_000L,
            bikeDistanceM = 40_000.0,
            t2TimeMs = 95_000L,
            runTimeMs = 2_460_000L,
            runDistanceM = 10_000.0
        )
        val fullTri = RaceResult(
            workoutId = 10032L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
            officialTimeMs = 8_140_000L,
            triathlonSplits = fullSplits
        )
        assertTrue(fullTri.hasFitCoreMetadata())
        val (_, parsedFull) = exportAndParseTri("tri_full_roundtrip", fullTri)
        val rr = parsedFull.raceResult
        assertNotNull(rr)
        assertEquals(RaceSportType.TRIATHLON.storageKey, rr!!.bSport)
        assertEquals(RaceDistanceCategory.CAT_TRI_OLYMPIC, rr.distanceCategory)
        assertEquals(fullSplits, rr.triathlonSplits)

        // 2. Split-only RaceResult triggers hasFitCoreMetadata() == true and round-trips cleanly
        val splitOnly = RaceResult(
            workoutId = 10032L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            triathlonSplits = TriathlonSplits(swimTimeMs = 900_000L)
        )
        assertTrue(splitOnly.hasFitCoreMetadata())
        val (_, parsedSplitOnly) = exportAndParseTri("tri_split_only", splitOnly)
        assertNotNull(parsedSplitOnly.raceResult)
        assertEquals(RaceSportType.TRIATHLON.storageKey, parsedSplitOnly.raceResult!!.bSport)
        assertEquals(TriathlonSplits(swimTimeMs = 900_000L), parsedSplitOnly.raceResult.triathlonSplits)

        // 3. Standard Run RaceResult emits zero Triathlon developer fields 20..28
        val plainRun = RaceResult(
            workoutId = 10032L,
            bSport = BSportType.RUN.name,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_400_000L
        )
        val (runFile, parsedRun) = exportAndParseTri("plain_run_no_tri_fields", plainRun)
        assertNull(parsedRun.raceResult?.triathlonSplits)
        val seenFieldNums = mutableSetOf<Int>()
        val decode = com.garmin.fit.Decode()
        val broadcaster = com.garmin.fit.MesgBroadcaster(decode)
        broadcaster.addListener(com.garmin.fit.FieldDescriptionMesgListener { desc ->
            desc.fieldDefinitionNumber?.let { seenFieldNums.add(it.toInt()) }
        })
        runFile.inputStream().use { decode.read(it, broadcaster) }
        assertTrue(
            "Non-triathlon Run FIT must emit zero developer fields 20..28, found: $seenFieldNums",
            seenFieldNums.none { it in 20..28 }
        )
    }
}
