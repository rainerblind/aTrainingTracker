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
}
