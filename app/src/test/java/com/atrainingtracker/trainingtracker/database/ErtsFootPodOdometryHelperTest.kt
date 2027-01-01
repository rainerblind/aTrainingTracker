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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import android.database.MatrixCursor
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.odometry.SmoothedAltitudeSlopePoint
import com.atrainingtracker.banalservice.odometry.SmoothedOdometryPoint
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit tests for [ErtsFootPodOdometryHelper] discovery, bike-wheel precedence, and calibration
 * timeline re-scaling (`REQ-FIL-086.3`, `TST-FIL-086.3`, `ATT-10478`).
 */
@RunWith(RobolectricTestRunner::class)
class ErtsFootPodOdometryHelperTest {

    @Tst("TST-FIL-086.3")
    @Test
    fun testFootPodDiscoveryBikePrecedenceAndTimelineRescaling() {
        // 1. Timeline re-scaling un-scales an in-workout online calibration step (1.00 -> 1.05) to target 1.10
        val ts = longArrayOf(1_000L, 2_000L, 3_000L, 4_000L)
        // True raw speed = 3.0 m/s; recorded speeds were 3.0*1.00, 3.0*1.00, 3.0*1.05, 3.0*1.05
        val capture = ErtsFootPodOdometryHelper.FootPodDeviceCapture(
            deviceId = 7L,
            deviceName = "Stryd Pod",
            speedIdx = 0,
            distIdx = 1,
            cadenceIdx = -1,
            speeds = mutableListOf(3.0, 3.0, 3.15, 3.15),
            distances = mutableListOf(0.0, 3.0, 6.15, 9.30)
        )
        val timeline = listOf(
            FootPodPostWorkoutCalibrator.FactorTimelineEntry(Long.MIN_VALUE, 1.00),
            FootPodPostWorkoutCalibrator.FactorTimelineEntry(3_000L, 1.05)
        )
        val rescaled = ErtsFootPodOdometryHelper.rescaleCapturedSeries(
            capture = capture,
            timestampsMs = ts,
            timeline = timeline,
            fallbackFactor = 1.00,
            targetFactor = 1.10
        )
        for (i in ts.indices) {
            assertEquals("Rescaled speed[$i] must equal 3.0 * 1.10 = 3.30 m/s", 3.30, rescaled.speedsMps[i], 1e-6)
        }
        val dists = rescaled.distancesM!!
        assertEquals("Rescaled total distance delta must equal 9.90 m", 9.90, dists.last() - dists.first(), 1e-6)

        // 2. Column discovery enforces BSportType.RUN and strict bike-wheel precedence
        val context: Context = ApplicationProvider.getApplicationContext()
        val devicesDb = DevicesDatabaseManager.getInstance(context)
        devicesDb.insertNewBluetoothDeviceIntoDB(
            DeviceType.RUN_SPEED, "AA:BB:CC:DD:10:78", "Stryd Pod", "Stryd", 90, true
        )
        assertFalse(ErtsFootPodOdometryHelper.isWheelSpeedColumn("SPEED_mps (Stryd Pod)"))

        val cols = arrayOf("SPEED_mps (Stryd Pod)", "DISTANCE_m (Stryd Pod)", "CADENCE (Stryd Pod)")
        val cursor = MatrixCursor(cols)
        val runDiscovered = ErtsFootPodOdometryHelper.discoverFootPodColumns(
            context, -1L, BSportType.RUN, hasWheelColumns = false, colNames = cols.toSet(), cursor = cursor
        )
        assertEquals("BSportType.RUN without wheel columns must discover Stryd Pod", 1, runDiscovered.size)
        assertEquals("Stryd Pod", runDiscovered.first().deviceName)

        val bikeSport = ErtsFootPodOdometryHelper.discoverFootPodColumns(
            context, -1L, BSportType.BIKE, hasWheelColumns = false, colNames = cols.toSet(), cursor = cursor
        )
        assertTrue("BSportType.BIKE must never discover foot-pod columns", bikeSport.isEmpty())

        val withWheel = ErtsFootPodOdometryHelper.discoverFootPodColumns(
            context, -1L, BSportType.RUN, hasWheelColumns = true, colNames = cols.toSet(), cursor = cursor
        )
        assertTrue("Presence of bike wheel columns must strictly suppress foot-pod discovery", withWheel.isEmpty())
    }

    @Tst("TST-SEN-047.3")
    @Test
    fun testMaybeBuildPass2Rows_triggersOnWaistMountedBodyYawSwayRun() {
        val context: Context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
        context.deleteDatabase(EquipmentDbHelper.DB_NAME)

        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val podId = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Run Pod 1", 9091, true, "Garmin", 90)
        devicesDb.setCalibrationFactor(podId, 1.000)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)

        val startMs = 1_765_727_120_000L
        val durationSec = 300
        val speedMps = 3.5
        val trueFactor = 1.024
        val metersPerDegLat = 111_132.0
        val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
        val odom = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
        val alt = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
        val speeds = mutableListOf<Double>()
        val dists = mutableListOf<Double>()
        val cads = mutableListOf<Double>()

        var lat = 48.1000
        var gpsDist = 0.0
        var podDist = 0.0
        for (sec in 0..durationSec) {
            val ts = startMs + sec * 1_000L
            if (sec > 0) {
                lat += speedMps / metersPerDegLat
                gpsDist += speedMps
                podDist += speedMps / trueFactor
            }
            speeds.add(speedMps / trueFactor)
            dists.add(podDist)
            cads.add(172.0)
            // Body-mounted waist sway >= 4 deg/s on 50% of samples
            val bodyYawRad = Math.toRadians(if (sec % 2 == 0) 8.0 else -2.0)
            rawRows.add(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    sec.toLong() + 1L, ts, lat, 11.5, speedMps, 0.0, 5.0, bodyYawRad,
                    500.0, 500.0, null, gpsDist, 1L
                )
            )
            odom.add(
                SmoothedOdometryPoint(
                    ts, 0.0, gpsDist, speedMps, 0.0, 0.0, lat, 11.5, 0.0, if (sec == 0) 0.0 else speedMps
                )
            )
            alt.add(SmoothedAltitudeSlopePoint(ts, 500.0, 0.0, 0.0, 0.0, 0.0))
        }

        val capture = ErtsFootPodOdometryHelper.FootPodDeviceCapture(
            deviceId = podId, deviceName = "Run Pod 1", speedIdx = 0, distIdx = 1, cadenceIdx = 2,
            speeds = speeds, distances = dists, cadences = cads
        )
        val plan = ErtsFootPodOdometryHelper.FootPodDeviceCalibrationPlan(
            capture = capture,
            timeline = listOf(FootPodPostWorkoutCalibrator.FactorTimelineEntry(Long.MIN_VALUE, 1.000)),
            preWorkoutFallback = 1.000,
            activeTargetFactor = 1.000,
            hasConvergedCalibration = false
        )
        val pass2Rows = ErtsFootPodOdometryHelper.maybeBuildPass2Rows(
            context = context,
            workoutId = 8490L,
            plans = listOf(plan),
            rawRows = rawRows,
            pass1Odometry = odom,
            pass1Altitude = alt,
            pauseMask = BooleanArray(durationSec + 1)
        )
        assertNotNull("ERTS Pass-2 must trigger on waist-mounted run despite >= 4 deg/s body yaw sway", pass2Rows)
        assertEquals(rawRows.size, pass2Rows!!.size)
        assertEquals(speedMps, pass2Rows[150].footPodSpeedMps!!, 0.05)
    }

    @Tst("TST-SEN-047.3")
    @Test
    fun testMaybeBuildPass2Rows_respectsConvergedShoePriorAndRejectsStridesAndBends_tstSen047_3() {
        val context: Context = ApplicationProvider.getApplicationContext()
        DevicesDatabaseManager.resetForTesting()
        EquipmentRepository.resetForTesting()
        EquipmentDbHelper.resetForTesting()
        context.deleteDatabase(DevicesDatabaseManager.DevicesDbHelper.DB_NAME)
        context.deleteDatabase(EquipmentDbHelper.DB_NAME)

        val devicesDb = DevicesDatabaseManager.getInstance(context)
        val equipRepo = EquipmentRepository.getInstance(context)
        val podId = devicesDb.insertNewAntDeviceIntoDB(DeviceType.RUN_SPEED, "Run Pod 1", 60847, true, "Garmin", 90)
        devicesDb.setCalibrationFactor(podId, 1.0207)
        devicesDb.setFootPodAutoCalibrateEnabled(podId, true)
        val shoeId = equipRepo.addEquipment("Saucony Trail", 0, listOf(podId))
        val startMs = 1_767_006_961_000L
        equipRepo.recordFootPodCalibration(
            deviceId = podId, equipmentId = shoeId, calibrationFactor = 1.0207,
            timestampMs = startMs - 86_400_000L, source = FootPodCalibrationSource.POST_WORKOUT_ERTS,
            workoutId = 8509L, qualifiedDistanceMeters = 3_780.8, updateActiveFactor = true
        )

        // 480 s run: 0..299 s straight steady Z2 (2.2 m/s, trueRatio=1.010),
        // 300..389 s gentle 3.5 deg/s bend (biased ratio 0.94),
        // 390..479 s 4 fast strides 2.2->4.0->1.6 m/s (biased ratio 0.8656)
        val durationSec = 480
        val metersPerDegLat = 111_132.0
        val metersPerDegLon = 111_132.0 * kotlin.math.cos(Math.toRadians(48.1))
        val rawRows = ArrayList<ErtsPostWorkoutRecomputer.RawSampleRow>(durationSec + 1)
        val odom = ArrayList<SmoothedOdometryPoint>(durationSec + 1)
        val alt = ArrayList<SmoothedAltitudeSlopePoint>(durationSec + 1)
        val speeds = mutableListOf<Double>(); val dists = mutableListOf<Double>(); val cads = mutableListOf<Double>()

        var lat = 48.1000; var lon = 9.0500; var headingDeg = 0.0; var gpsDist = 0.0; var podCalDist = 0.0
        for (sec in 0..durationSec) {
            val ts = startMs + sec * 1_000L
            val inCurve = sec in 300..389
            val inStrides = sec >= 390
            val spd = if (inStrides) {
                val c = (sec - 390) % 22
                when {
                    c < 4 -> 2.2
                    c in 4..6 -> 2.2 + (c - 3) * 0.6
                    c in 7..14 -> 4.0
                    c in 15..18 -> 4.0 - (c - 14) * 0.6
                    else -> 1.6
                }
            } else 2.2
            if (inCurve) headingDeg = (headingDeg + 3.5) % 360.0
            val ratio = when {
                inStrides -> 0.8656
                inCurve -> 0.94
                else -> 1.010
            }
            if (sec > 0) {
                val rad = Math.toRadians(headingDeg)
                lat += (spd * kotlin.math.cos(rad)) / metersPerDegLat
                lon += (spd * kotlin.math.sin(rad)) / metersPerDegLon
                gpsDist += spd
                podCalDist += (spd / ratio) * 1.0207
            }
            speeds.add((spd / ratio) * 1.0207)
            dists.add(podCalDist)
            cads.add(168.0)
            rawRows.add(
                ErtsPostWorkoutRecomputer.RawSampleRow(
                    sec.toLong() + 1L, ts, lat, lon, spd, headingDeg, 4.0, 0.0,
                    500.0, 500.0, null, gpsDist, 1L
                )
            )
            odom.add(
                SmoothedOdometryPoint(
                    ts, 0.0, gpsDist, spd, Math.toRadians(90.0 - headingDeg), 0.0,
                    lat, lon, headingDeg, if (sec == 0) 0.0 else spd
                )
            )
            alt.add(SmoothedAltitudeSlopePoint(ts, 500.0, 0.0, 0.0, 0.0, 0.0))
        }

        val capture = ErtsFootPodOdometryHelper.FootPodDeviceCapture(
            deviceId = podId, deviceName = "Run Pod 1", speedIdx = 0, distIdx = 1, cadenceIdx = 2,
            speeds = speeds, distances = dists, cadences = cads
        )
        val est = FootPodPostWorkoutCalibrator.estimateRefinedFactorInMemory(
            context, 8577L, podId, capture.toDeviceSampleSeries(), rawRows, odom, alt, BooleanArray(durationSec + 1)
        )
        assertNotNull("Steady straight sections must still converge Pass-2 estimate", est)
        assertTrue(
            "Pass-2 refined factor must stay consistent with ~1.010-1.021 (never < 0.985; was ${est!!.refinedFactor})",
            est.refinedFactor in 1.005..1.022
        )
        val plan = ErtsFootPodOdometryHelper.FootPodDeviceCalibrationPlan(
            capture = capture,
            timeline = listOf(FootPodPostWorkoutCalibrator.FactorTimelineEntry(Long.MIN_VALUE, 1.0207)),
            preWorkoutFallback = 1.0207,
            activeTargetFactor = 1.0207,
            hasConvergedCalibration = true
        )
        val pass2Rows = ErtsFootPodOdometryHelper.maybeBuildPass2Rows(
            context, 8577L, listOf(plan), rawRows, odom, alt, BooleanArray(durationSec + 1)
        )
        // Because converged-prior shift (1.0207 -> ~1.017) is < 0.005, Pass-2 either skips (null) or keeps speed ~2.2 m/s
        if (pass2Rows != null) {
            assertTrue(
                "Pass-2 speed must not under-scale below 2.15 m/s (was ${pass2Rows[150].footPodSpeedMps})",
                pass2Rows[150].footPodSpeedMps!! >= 2.15
            )
        }
    }

    @Tst("TST-FIL-088.3")
    @Test
    fun testRawGnssColumnResolutionGpsFusedFallbackAndPairedSafety_tstFil088_3() {
        // 1. hasAttFusedColumns detects ATT Fused naming conventions and rejects non-ATT-Fused tables
        assertTrue(ErtsFootPodOdometryHelper.hasAttFusedColumns(setOf("LATITUDE (ATT Fused)", "LONGITUDE (ATT Fused)")))
        assertTrue(ErtsFootPodOdometryHelper.hasAttFusedColumns(setOf("SPEED_mps_att_fused")))
        assertFalse(ErtsFootPodOdometryHelper.hasAttFusedColumns(setOf("LATITUDE (GPS)", "LONGITUDE (GPS)", "SPEED_mps (GPS)")))

        // 2. GPS preferred over Google Fused; per-row dropout stops at GPS -> Google Fused -> null (G1: NEVER falls back to contaminated canonical!)
        val cols = arrayOf(
            "LATITUDE (GPS)", "LONGITUDE (GPS)", "SPEED_mps (GPS)", "BEARING (GPS)", "ACCURACY (GPS)", "DISTANCE_m (GPS)",
            "LATITUDE (Google Fused)", "LONGITUDE (Google Fused)", "SPEED_mps (Google Fused)", "ACCURACY (Google Fused)"
        )
        val cursor = MatrixCursor(cols).apply {
            // Row 0: valid GPS + valid Google Fused -> picks GPS
            addRow(arrayOf<Any?>(48.5200, 9.0550, 2.05, 90.0, 5.0, 10.0, 48.5201, 9.0551, 2.25, 8.0))
            // Row 1: GPS null, Google Fused valid -> falls back to Google Fused
            addRow(arrayOf<Any?>(null, null, null, null, null, null, 48.5202, 9.0552, 2.20, 7.5))
            // Row 2: BOTH GPS and Google Fused null -> G1 MUST emit null (never contaminated canonical 8.92 m/s / 48.9999!)
            addRow(arrayOf<Any?>(null, null, null, null, null, null, null, null, null, null))
        }
        val capture = ErtsFootPodOdometryHelper.discoverRawGnssColumns(cols.toSet(), cursor)
        assertTrue(capture.gpsCols.hasPositionPair)
        assertTrue(capture.fusedCols.hasPositionPair)
        while (cursor.moveToNext()) capture.captureRow(cursor)

        val rows = mutableListOf(
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = 1L, timestampMs = 1_000L, latitude = 48.9999, longitude = 9.9999,
                speedMps = 8.92, bearingDeg = 180.0, accuracyM = 20.0, yawRateRadPerSec = null,
                rawAltitude = null, referenceAltitude = null, wheelSpeedMps = null, rawDistanceM = 500.0,
                hasCanonicalGnssFix = true
            ),
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = 2L, timestampMs = 2_000L, latitude = 48.9999, longitude = 9.9999,
                speedMps = 8.92, bearingDeg = 180.0, accuracyM = 20.0, yawRateRadPerSec = null,
                rawAltitude = null, referenceAltitude = null, wheelSpeedMps = null, rawDistanceM = 509.0,
                hasCanonicalGnssFix = true
            ),
            ErtsPostWorkoutRecomputer.RawSampleRow(
                rowId = 3L, timestampMs = 3_000L, latitude = 48.9999, longitude = 9.9999,
                speedMps = 8.92, bearingDeg = 180.0, accuracyM = 20.0, yawRateRadPerSec = null,
                rawAltitude = null, referenceAltitude = null, wheelSpeedMps = null, rawDistanceM = 518.0,
                hasCanonicalGnssFix = true
            )
        )
        capture.applyToRows(rows, useRawPosition = true, useRawSpeed = true)

        assertEquals(48.5200, rows[0].latitude!!, 1e-6)
        assertEquals(9.0550, rows[0].longitude!!, 1e-6)
        assertEquals(2.05, rows[0].speedMps!!, 1e-6)
        assertEquals(10.0, rows[0].rawDistanceM!!, 1e-6)

        assertEquals(48.5202, rows[1].latitude!!, 1e-6)
        assertEquals(9.0552, rows[1].longitude!!, 1e-6)
        assertEquals(2.20, rows[1].speedMps!!, 1e-6)

        assertEquals("G1: mid-workout raw dropout must emit null lat, never contaminated canonical", null, rows[2].latitude)
        assertEquals("G1: mid-workout raw dropout must emit null lon, never contaminated canonical", null, rows[2].longitude)
        assertEquals("G1: mid-workout raw dropout must emit null speed, never contaminated canonical", null, rows[2].speedMps)
        assertTrue("hasCanonicalGnssFix must remain preserved for output bind parity", rows[2].hasCanonicalGnssFix)

        // 3. Unpaired LATITUDE (GPS) without LONGITUDE (GPS) falls back safely to paired _google_fused & localized aliases
        val unpairedCols = arrayOf(
            "LATITUDE (GPS)",
            "LATITUDE_google_fused", "LONGITUDE_google_fused", "SPEED_mps_google_fused"
        )
        val unpairedCursor = MatrixCursor(unpairedCols).apply {
            addRow(arrayOf<Any?>(48.1111, 48.5300, 9.0600, 2.30))
        }
        val unpairedCap = ErtsFootPodOdometryHelper.discoverRawGnssColumns(unpairedCols.toSet(), unpairedCursor)
        assertFalse("Unpaired LATITUDE (GPS) without LONGITUDE must not form a position pair", unpairedCap.gpsCols.hasPositionPair)
        assertTrue("Paired _google_fused suffix must be discovered", unpairedCap.fusedCols.hasPositionPair)
        assertTrue(unpairedCursor.moveToNext())
        unpairedCap.captureRow(unpairedCursor)
        val unpairedRows = mutableListOf(rows[0].copy(latitude = 48.8888, longitude = 9.8888, speedMps = 8.92))
        unpairedCap.applyToRows(unpairedRows, useRawPosition = true, useRawSpeed = true)
        assertEquals(48.5300, unpairedRows[0].latitude!!, 1e-6)
        assertEquals(9.0600, unpairedRows[0].longitude!!, 1e-6)
        assertEquals(2.30, unpairedRows[0].speedMps!!, 1e-6)

        // 4. Canonical-only schema (no raw GNSS columns) leaves canonical rows untouched (workout-level fallback)
        val emptyCursor = MatrixCursor(arrayOf("LATITUDE", "LONGITUDE", "SPEED_mps"))
        val emptyCap = ErtsFootPodOdometryHelper.discoverRawGnssColumns(setOf("LATITUDE", "LONGITUDE", "SPEED_mps"), emptyCursor)
        val canonicalOnly = mutableListOf(rows[0].copy(latitude = 48.5500, longitude = 9.0700, speedMps = 2.50))
        emptyCap.applyToRows(canonicalOnly, useRawPosition = true, useRawSpeed = true)
        assertEquals(48.5500, canonicalOnly[0].latitude!!, 1e-6)
        assertEquals(2.50, canonicalOnly[0].speedMps!!, 1e-6)
    }
}
