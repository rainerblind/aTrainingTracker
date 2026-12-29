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

package com.atrainingtracker.trainingtracker.cloud.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.response.InsertRecordsResponse
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Robolectric unit test suite for [HealthConnectMorningCheckExporter]
 * (`REQ-SET-153.1`, `REQ-SET-153.4`, `REQ-SET-153.5`, `REQ-SET-153.6`,
 * `TST-SET-153.4`, `TST-SET-153.5`, `TST-SET-153.6`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthConnectMorningCheckExporterTest {

    private lateinit var context: Context
    private val mockClient = mockk<HealthConnectClient>(relaxed = true)
    private val mockPermissionController = mockk<PermissionController>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        HealthConnectMorningCheckExporter.resetForTesting()
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        HealthConnectManager.clientProvider = { mockClient }

        coEvery { mockClient.permissionController } returns mockPermissionController
        coEvery { mockPermissionController.getGrantedPermissions() } returns
            HealthConnectManager.MORNING_CHECK_WRITE_PERMISSIONS
        coEvery { mockClient.insertRecords(any()) } returns mockk<InsertRecordsResponse>()
    }

    @After
    fun tearDown() {
        HealthConnectMorningCheckExporter.resetForTesting()
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    private fun sampleEntry(
        id: Long = 7L,
        posture: HrvPosture = HrvPosture.SUPINE,
        notes: String? = "Good night",
        rmssdMs: Double? = 65.0,
        restingHrBpm: Int? = 50,
        sleepBedtimeMin: Int? = 23 * 60,
        sleepWakeMin: Int? = 6 * 60 + 30
    ) = HrvReadinessEntry(
        id = id,
        timestampMs = Instant.parse("2026-12-22T06:45:00Z").toEpochMilli(),
        dateIso = "2026-12-22",
        timezoneId = "Europe/Berlin",
        restingHrBpm = restingHrBpm,
        rmssdMs = rmssdMs,
        lnRmssd = rmssdMs?.let { kotlin.math.ln(it) },
        hrvScore100 = 83.5,
        posture = posture,
        isPrimaryForDay = true,
        notes = notes,
        sleepDurationMin = 450,
        sleepBedtimeMin = sleepBedtimeMin,
        sleepWakeMin = sleepWakeMin
    )

    @Tst("TST-SET-153.4")
    @Test
    fun exportEntry_whenDisabled_emitsZeroHealthConnectCalls_tstSet153_4() = runBlocking {
        assertFalse(HealthConnectMorningCheckExporter.isEnabled(context))

        val result = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry())
        assertTrue(result.isSuccess)
        assertEquals(0, result.getOrNull())
        coVerify(exactly = 0) { mockClient.insertRecords(any()) }
        coVerify(exactly = 0) { mockPermissionController.getGrantedPermissions() }

        // Synchronous short-circuit in exportEntryAsync must also emit zero Health Connect calls
        HealthConnectMorningCheckExporter.exportEntryAsync(context, sampleEntry())
        coVerify(exactly = 0) { mockClient.insertRecords(any()) }
    }

    @Tst("TST-SET-153.4")
    @Test
    fun exportEntry_partialGrantPublishesOnlyPermittedRecordsAndHandlesUnavailableOrErrors_tstSet153_4() = runBlocking {
        HealthConnectMorningCheckExporter.setEnabled(context, true)

        // 1. Partial permission grant: HRV + RHR granted, Sleep denied
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getWritePermission(RestingHeartRateRecord::class)
        )
        val captured = slot<List<Record>>()
        coEvery { mockClient.insertRecords(capture(captured)) } returns mockk()

        val partialResult = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry())
        assertTrue(partialResult.isSuccess)
        assertEquals(2, partialResult.getOrNull())
        assertTrue(captured.captured.any { it is HeartRateVariabilityRmssdRecord })
        assertTrue(captured.captured.any { it is RestingHeartRateRecord })
        assertTrue(captured.captured.none { it is SleepSessionRecord })

        // 2. SDK unavailable -> succeeds with 0 written without crashing
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE
        val unavailableResult = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry())
        assertTrue(unavailableResult.isSuccess)
        assertEquals(0, unavailableResult.getOrNull())

        // 3. SDK error on both insert and update -> returns Result.failure without throwing
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockClient.insertRecords(any()) } throws SecurityException("Revoked")
        coEvery { mockClient.updateRecords(any()) } throws SecurityException("Revoked")
        val errorResult = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry())
        assertTrue(errorResult.isFailure)
    }

    @Tst("TST-SET-153.5")
    @Test
    fun exportEntry_onRepeatedEdit_usesIdenticalClientRecordIdAndStrictlyMonotonicVersion_tstSet153_5() = runBlocking {
        HealthConnectMorningCheckExporter.setEnabled(context, true)
        val fixedClockMs = 1_766_400_000_000L
        HealthConnectMorningCheckExporter.nowMsProvider = { fixedClockMs }

        val batches = mutableListOf<List<Record>>()
        coEvery { mockClient.insertRecords(capture(batches)) } returns mockk()

        // Initial save
        val r1 = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry(id = 99L, restingHrBpm = 50))
        assertEquals(3, r1.getOrNull())

        // Rapid edit within the exact same millisecond
        val r2 = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry(id = 99L, restingHrBpm = 48))
        assertEquals(3, r2.getOrNull())

        // Simulate app restart clearing in-memory atomic version, clock skewed backwards
        HealthConnectMorningCheckExporter.resetForTesting()
        HealthConnectMorningCheckExporter.nowMsProvider = { fixedClockMs - 10_000L }
        val r3 = HealthConnectMorningCheckExporter.exportEntry(context, sampleEntry(id = 99L, restingHrBpm = 47))
        assertEquals(3, r3.getOrNull())

        assertEquals(3, batches.size)
        val ids1 = batches[0].map { it.metadata.clientRecordId }.toSet()
        val ids2 = batches[1].map { it.metadata.clientRecordId }.toSet()
        val ids3 = batches[2].map { it.metadata.clientRecordId }.toSet()
        assertEquals(
            setOf("att_morning_check_entry_99_hrv", "att_morning_check_entry_99_rhr", "att_morning_check_entry_99_sleep"),
            ids1
        )
        assertEquals(ids1, ids2)
        assertEquals(ids1, ids3)

        val v1 = batches[0].first().metadata.clientRecordVersion
        val v2 = batches[1].first().metadata.clientRecordVersion
        val v3 = batches[2].first().metadata.clientRecordVersion
        assertTrue("Second edit must bump clientRecordVersion ($v2 > $v1)", v2 > v1)
        assertTrue("Post-restart edit with backward clock skew must still bump ($v3 > $v2)", v3 > v2)
    }

    @Tst("TST-SET-153.5")
    @Test
    fun exportEntryAsync_backToBackEditsWithDelayedFirstInsert_preservesFifoOrderAndStrictVersionMonotonicity_tstSet153_5() =
        runBlocking {
            HealthConnectMorningCheckExporter.setEnabled(context, true)
            HealthConnectMorningCheckExporter.nowMsProvider = { 1_766_400_000_000L }

            val firstInsertStarted = CompletableDeferred<Unit>()
            val allowFirstInsertFinish = CompletableDeferred<Unit>()
            val callIndex = AtomicInteger(0)
            val publishedBatches = CopyOnWriteArrayList<List<Record>>()

            coEvery { mockClient.insertRecords(any()) } coAnswers {
                val records = firstArg<List<Record>>()
                if (callIndex.getAndIncrement() == 0) {
                    firstInsertStarted.complete(Unit)
                    allowFirstInsertFinish.await()
                }
                publishedBatches.add(records)
                mockk<InsertRecordsResponse>()
            }

            // Submit two back-to-back async mutations for the same Morning Check entry
            HealthConnectMorningCheckExporter.exportEntryAsync(context, sampleEntry(id = 77L, restingHrBpm = 54))
            HealthConnectMorningCheckExporter.exportEntryAsync(context, sampleEntry(id = 77L, restingHrBpm = 48))

            // While edit 1 is suspended inside insertRecords, edit 2 must NOT overtake it
            firstInsertStarted.await()
            delay(50L)
            assertEquals("Edit 2 must wait behind delayed edit 1 in FIFO queue", 0, publishedBatches.size)

            allowFirstInsertFinish.complete(Unit)
            HealthConnectMorningCheckExporter.awaitPendingExportsForTesting()

            assertEquals(2, publishedBatches.size)
            val edit1Rhr = publishedBatches[0].filterIsInstance<RestingHeartRateRecord>().single()
            val edit2Rhr = publishedBatches[1].filterIsInstance<RestingHeartRateRecord>().single()
            assertEquals(54L, edit1Rhr.beatsPerMinute)
            assertEquals(48L, edit2Rhr.beatsPerMinute)
            assertEquals(edit1Rhr.metadata.clientRecordId, edit2Rhr.metadata.clientRecordId)
            assertTrue(
                "Newer edit must strictly supersede older edit (${edit2Rhr.metadata.clientRecordVersion} > ${edit1Rhr.metadata.clientRecordVersion})",
                edit2Rhr.metadata.clientRecordVersion > edit1Rhr.metadata.clientRecordVersion
            )
        }

    @Tst("TST-SET-153.6")
    @Test
    fun exportEntry_skipsHealthConnectOriginatedEntriesAndExternalSleepPrefill_tstSet153_6() = runBlocking {
        HealthConnectMorningCheckExporter.setEnabled(context, true)

        // 1. Entry imported via HealthConnectHrvImporter (OVERNIGHT_WEARABLE) -> 0 writes
        val overnightImport = sampleEntry(
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            notes = "HealthConnect:com.ouraring.oura:rec-1"
        )
        assertEquals(0, HealthConnectMorningCheckExporter.exportEntry(context, overnightImport).getOrNull())

        // 2. Entry with HealthConnect provenance note regardless of posture -> 0 writes
        val hcNoteEntry = sampleEntry(
            posture = HrvPosture.SUPINE,
            notes = "HealthConnect:com.samsung.android.shealth:sleep-9"
        )
        assertEquals(0, HealthConnectMorningCheckExporter.exportEntry(context, hcNoteEntry).getOrNull())
        coVerify(exactly = 0) { mockClient.insertRecords(any()) }

        // 3. Unedited external HC sleep prefill (skipSleepExport = true) -> writes HRV + RHR only
        val captured = slot<List<Record>>()
        coEvery { mockClient.insertRecords(capture(captured)) } returns mockk()
        val localWithPrefilledSleep = sampleEntry(posture = HrvPosture.SUPINE, notes = null)
        val result = HealthConnectMorningCheckExporter.exportEntry(
            context = context,
            entry = localWithPrefilledSleep,
            skipSleepExport = true
        )
        assertEquals(2, result.getOrNull())
        assertTrue(captured.captured.any { it is HeartRateVariabilityRmssdRecord })
        assertTrue(captured.captured.any { it is RestingHeartRateRecord })
        assertTrue(captured.captured.none { it is SleepSessionRecord })
    }
}
