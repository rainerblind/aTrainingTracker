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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.settings.RawSensorRetentionPolicy
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Unit verification for Polar raw telemetry pruner and cascade deletion (TST-SET-119.3 / REQ-SET-117.3).
 */
@RunWith(RobolectricTestRunner::class)
class PolarRawTelemetryPrunerTest {

    private lateinit var context: Context
    private lateinit var rawDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        rawDir = PolarRawTelemetryRecorder.getRawSensorDir(context)
        cleanRawDir()
    }

    @After
    fun tearDown() {
        PolarRawTelemetryPruner.resetForTesting()
        cleanRawDir()
    }

    private fun cleanRawDir() {
        rawDir.listFiles()?.forEach { it.delete() }
    }

    // TST-SET-119.3
    @Test
    fun deleteSidecar_cascadeDeletesSidecarAndTmp() {
        val baseFileName = "2026-11-16_120000"
        val sidecar = File(rawDir, "$baseFileName.polar_raw.csv.gz")
        val tmp = File(rawDir, "$baseFileName.polar_raw.csv.gz.tmp")

        sidecar.writeText("sidecar content")
        tmp.writeText("tmp content")

        assertTrue(sidecar.exists())
        assertTrue(tmp.exists())

        val deleted = PolarRawTelemetryPruner.deleteSidecar(context, baseFileName)
        assertTrue(deleted)
        assertFalse(sidecar.exists())
        assertFalse(tmp.exists())
    }

    // TST-SET-119.3
    @Test
    fun pruneExpiredSidecars_keepAll_preservesAllFiles() {
        val f1 = File(rawDir, "2020-01-01_100000.polar_raw.csv.gz")
        f1.writeText("old file")

        val deleted = PolarRawTelemetryPruner.pruneExpiredSidecars(
            context = context,
            policy = RawSensorRetentionPolicy.KEEP_ALL
        )
        assertEquals(0, deleted)
        assertTrue(f1.exists())
    }

    // TST-SET-119.3
    @Test
    fun pruneExpiredSidecars_off_deletesAllFiles() {
        val f1 = File(rawDir, "2026-11-16_100000.polar_raw.csv.gz")
        val f2 = File(rawDir, "2026-11-15_100000.polar_raw.csv.gz")
        f1.writeText("recent file")
        f2.writeText("yesterday file")

        val deleted = PolarRawTelemetryPruner.pruneExpiredSidecars(
            context = context,
            policy = RawSensorRetentionPolicy.OFF
        )
        assertEquals(2, deleted)
        assertFalse(f1.exists())
        assertFalse(f2.exists())
    }

    // TST-SET-119.3
    @Test
    fun pruneExpiredSidecars_days30_prunesOnlyFilesOlderThan30Days() {
        val nowMs = System.currentTimeMillis()
        val msPerDay = 24L * 60L * 60L * 1000L
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US)

        val recentDate = Date(nowMs - (10L * msPerDay))
        val oldDate = Date(nowMs - (35L * msPerDay))

        val recentBase = dateFormat.format(recentDate)
        val oldBase = dateFormat.format(oldDate)

        val recentFile = File(rawDir, "$recentBase.polar_raw.csv.gz")
        val oldFile = File(rawDir, "$oldBase.polar_raw.csv.gz")

        recentFile.writeText("10 days old")
        oldFile.writeText("35 days old")

        val deleted = PolarRawTelemetryPruner.pruneExpiredSidecars(
            context = context,
            policy = RawSensorRetentionPolicy.DAYS_30,
            nowEpochMs = nowMs
        )

        assertEquals(1, deleted)
        assertTrue("Recent file (10d) must be kept", recentFile.exists())
        assertFalse("Old file (35d) must be pruned", oldFile.exists())
    }

    // REQ-EXP-045.4 / TST-EXP-045.4: Smartphone sidecar hasSidecar, cascade delete, and retention pruning
    @Test
    fun smartphoneRawSidecar_hasSidecarDeleteAndRetentionPrune_TST_EXP_045_4() {
        val nowMs = System.currentTimeMillis()
        val msPerDay = 24L * 60L * 60L * 1000L
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US)

        val recentBase = dateFormat.format(Date(nowMs - (5L * msPerDay)))
        val oldBase = dateFormat.format(Date(nowMs - (40L * msPerDay)))

        val recentPhone = File(rawDir, "$recentBase.phone_raw.csv.gz")
        val oldPhone = File(rawDir, "$oldBase.phone_raw.csv.gz")
        val oldPhoneTmp = File(rawDir, "$oldBase.phone_raw.csv.gz.tmp")

        recentPhone.writeText("recent phone data")
        oldPhone.writeText("old phone data")
        oldPhoneTmp.writeText("old phone tmp")

        assertTrue("hasSidecar must detect .phone_raw.csv.gz", PolarRawTelemetryPruner.hasSidecar(context, recentBase))

        val pruned = PolarRawTelemetryPruner.pruneExpiredSidecars(
            context = context,
            policy = RawSensorRetentionPolicy.DAYS_30,
            nowEpochMs = nowMs
        )
        assertEquals(2, pruned)
        assertTrue("Recent phone sidecar must be kept", recentPhone.exists())
        assertFalse("Old phone sidecar must be pruned", oldPhone.exists())
        assertFalse("Old phone tmp must be pruned", oldPhoneTmp.exists())

        assertTrue(PolarRawTelemetryPruner.deleteSidecar(context, recentBase))
        assertFalse(recentPhone.exists())
        assertFalse(PolarRawTelemetryPruner.hasSidecar(context, recentBase))
    }

    @Test
    fun pruneExpiredSidecarsAsync_relaxedMockApplication_doesNotLeakUncaughtException() {
        val scheduler = TestCoroutineScheduler()
        val managedScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
        PolarRawTelemetryPruner.setPruningScopeForTesting(managedScope)
        try {
            val mockApp = mockk<Application>(relaxed = true)
            PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(mockApp)
            scheduler.advanceUntilIdle()
            runTest {
                assertEquals(0, PolarRawTelemetryPruner.pruneExpiredSidecars(mockApp))
            }
        } finally {
            PolarRawTelemetryPruner.resetForTesting()
        }
    }

    @Test
    fun pruneExpiredSidecarsAsync_usesManagedScopeCancelsOnResetAndStaysAlive_res04() {
        val scheduler = TestCoroutineScheduler()
        val testDispatcher = StandardTestDispatcher(scheduler)
        val managedScope = CoroutineScope(SupervisorJob() + testDispatcher)
        PolarRawTelemetryPruner.setPruningScopeForTesting(managedScope)

        // Invoke the real production async entry point; StandardTestDispatcher holds it queued as an active child
        PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(context)
        val queuedChildren = managedScope.coroutineContext[Job]!!.children.toList()
        assertEquals("pruneExpiredSidecarsAsync must launch on managed pruningScope", 1, queuedChildren.size)
        assertTrue("Queued pruning coroutine must be active before resetForTesting()", queuedChildren.single().isActive)

        PolarRawTelemetryPruner.resetForTesting()
        assertTrue("resetForTesting() must cancel child jobs launched by pruneExpiredSidecarsAsync()", queuedChildren.single().isCancelled)
        assertTrue("Parent SupervisorJob must remain alive after cancelChildren()", managedScope.isActive)

        // Post-reset liveness: managedScope and pruner accept and execute subsequent launches cleanly
        var postResetExecuted = false
        managedScope.launch { postResetExecuted = true }
        scheduler.advanceUntilIdle()
        assertTrue("Subsequent launch on managedScope must execute after reset", postResetExecuted)

        PolarRawTelemetryPruner.setPruningScopeForTesting(managedScope)
        PolarRawTelemetryPruner.pruneExpiredSidecarsAsync(context)
        val secondChildren = managedScope.coroutineContext[Job]!!.children.toList()
        assertEquals("Post-reset pruneExpiredSidecarsAsync must schedule cleanly", 1, secondChildren.size)
        scheduler.advanceUntilIdle()
        assertTrue("Post-reset pruneExpiredSidecarsAsync job must complete cleanly", secondChildren.single().isCompleted)
    }

    @Test
    @Tst("TST-EXP-056.3")
    fun radarRawSidecar_hasSidecarDeleteAndRetentionPruneInclSalvageAndRecoveredTmp() {
        val nowMs = System.currentTimeMillis()
        val msPerDay = 24L * 60L * 60L * 1000L
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US)

        val recentBase = dateFormat.format(Date(nowMs - (5L * msPerDay)))
        val oldBase = dateFormat.format(Date(nowMs - (40L * msPerDay)))

        val recentRadar = File(rawDir, "$recentBase.radar_raw.csv.gz").apply { writeText("recent radar") }
        val recentRadarSalvage = File(rawDir, "$recentBase.radar_raw.csv.gz.tmp.salvage").apply { writeText("recent salvage") }
        val oldRadar = File(rawDir, "$oldBase.radar_raw.csv.gz").apply { writeText("old radar") }
        val oldRadarTmp = File(rawDir, "$oldBase.radar_raw.csv.gz.tmp").apply { writeText("old tmp") }
        val oldRadarSalvage = File(rawDir, "$oldBase.radar_raw.csv.gz.salvage").apply { writeText("old salvage") }
        val oldRadarRecoveredTmp = File(rawDir, "$oldBase.radar_raw.csv.gz.recovered.tmp").apply { writeText("old rec tmp") }

        assertTrue("hasSidecar must detect .radar_raw.csv.gz", PolarRawTelemetryPruner.hasSidecar(context, recentBase))

        val pruned = PolarRawTelemetryPruner.pruneExpiredSidecars(
            context = context,
            policy = RawSensorRetentionPolicy.DAYS_30,
            nowEpochMs = nowMs
        )
        assertEquals(4, pruned)
        assertTrue("Recent radar sidecar must be kept", recentRadar.exists())
        assertTrue("Recent radar salvage must be kept", recentRadarSalvage.exists())
        assertFalse(oldRadar.exists())
        assertFalse(oldRadarTmp.exists())
        assertFalse(oldRadarSalvage.exists())
        assertFalse(oldRadarRecoveredTmp.exists())

        assertTrue(PolarRawTelemetryPruner.deleteSidecar(context, recentBase))
        assertFalse(recentRadar.exists())
        assertFalse(recentRadarSalvage.exists())
        assertFalse(PolarRawTelemetryPruner.hasSidecar(context, recentBase))
    }
}
