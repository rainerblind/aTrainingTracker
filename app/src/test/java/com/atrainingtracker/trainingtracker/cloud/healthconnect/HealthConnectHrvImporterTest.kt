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
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.lang.reflect.Field
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Unit and contract test suite verifying Android Health Connect resting HRV and resting HR ingestion
 * into [HrvReadinessRepository] (REQ-PER-031, TST-PER-039).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealthConnectHrvImporterTest {

    private lateinit var context: Context
    private lateinit var repository: HrvReadinessRepository
    private val mockClient = mockk<HealthConnectClient>(relaxed = true)
    private val mockPermissionController = mockk<PermissionController>()

    private fun setStaticField(clazz: Class<*>, fieldName: String, value: Any?) {
        val field: Field = clazz.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setStaticField(TrainingApplication::class.java, "cAppContext", context)
        setStaticField(TrainingApplication::class.java, "cSharedPreferences", prefs)

        // Clear database state
        context.deleteDatabase("HrvReadiness.db")
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
        repository = HrvReadinessRepository.getInstance(context)

        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        HealthConnectManager.clientProvider = { mockClient }

        coEvery { mockClient.permissionController } returns mockPermissionController
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS
    }

    @After
    fun tearDown() {
        HealthConnectManager.sdkStatusOverride = null
        HealthConnectManager.clientProvider = null
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        context.deleteDatabase("HrvReadiness.db")
        HrvReadinessDatabaseManager.resetForTesting(null)
        HrvReadinessRepository.resetForTesting(null)
    }

    private fun createTestMetadata(id: String, packageName: String): Metadata {
        val meta = mockk<Metadata>(relaxed = true)
        every { meta.id } returns id
        every { meta.dataOrigin } returns DataOrigin(packageName)
        return meta
    }

    /**
     * TST-PER-039.1: Permission & Opt-In Gating Contract Test.
     */
    @Test
    fun testPermissionAndOptInGating_whenDisabledOrMissingPermissions_abortsSafely() = runBlocking {
        // Case A: Opt-in disabled (default)
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        val resultDisabled = HealthConnectHrvImporter.importRecentHrv(context, daysBack = 7, repository = repository)
        assertTrue(resultDisabled.isSuccess)
        assertEquals(0, resultDisabled.getOrNull())
        assertEquals(0, repository.getAllEntries().size)

        // Case B: Opt-in enabled, but SDK unavailable
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_UNAVAILABLE
        val resultUnavailable = HealthConnectHrvImporter.importRecentHrv(context, daysBack = 7, repository = repository)
        assertTrue(resultUnavailable.isSuccess)
        assertEquals(0, resultUnavailable.getOrNull())
        assertEquals(0, repository.getAllEntries().size)

        // Case C: SDK available, but 0/3 recovery permissions granted -> 0 writes & 0 readRecords calls
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns emptySet()
        coEvery { mockClient.readRecords(any<ReadRecordsRequest<*>>()) } throws
            AssertionError("0/3 recovery permissions must not invoke readRecords")
        val resultNoPerms = HealthConnectHrvImporter.importRecentHrv(context, daysBack = 7, repository = repository)
        assertTrue(resultNoPerms.isSuccess)
        assertEquals(0, resultNoPerms.getOrNull())
        assertEquals(0, repository.getAllEntries().size)

        // Case D: Verify manifest permissions declaration & HealthConnectManager permission sets
        assertTrue(HealthConnectManager.HRV_READ_PERMISSIONS.contains(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)))
        assertTrue(HealthConnectManager.HRV_READ_PERMISSIONS.contains(HealthPermission.getReadPermission(RestingHeartRateRecord::class)))

        val manifestFile = File("src/main/AndroidManifest.xml").takeIf { it.exists() }
            ?: File("app/src/main/AndroidManifest.xml")
        val manifestXml = manifestFile.readText()
        assertTrue(manifestXml.contains("android.permission.health.READ_HEART_RATE_VARIABILITY"))
        assertTrue(manifestXml.contains("android.permission.health.READ_RESTING_HEART_RATE"))
    }

    /**
     * TST-PER-039.2: Nocturnal Log-Normal Aggregation & Date Attribution Test.
     */
    @Test
    fun testNocturnalLogNormalAggregationAndDateAttribution() {
        // 1. Math verification: 30.0, 40.0, 50.0 ms
        val samples = listOf(30.0, 40.0, 50.0)
        val agg = HealthConnectHrvImporter.computeLogNormalRmssd(samples)
        assertNotNull(agg)
        val (lnRmssd, rmssdMs) = agg!!

        // Expected: ln(30)+ln(40)+ln(50) = 11.0020998 -> mean = 3.6673666 -> exp(mean) = 39.14867
        assertEquals(3.6674, lnRmssd, 1e-4)
        assertEquals(39.1487, rmssdMs, 1e-4)

        // Single sample
        val singleAgg = HealthConnectHrvImporter.computeLogNormalRmssd(listOf(45.0))
        assertNotNull(singleAgg)
        assertEquals(Math.log(45.0), singleAgg!!.first, 1e-6)
        assertEquals(45.0, singleAgg.second, 1e-6)

        // Empty or non-positive
        assertNull(HealthConnectHrvImporter.computeLogNormalRmssd(emptyList()))
        assertNull(HealthConnectHrvImporter.computeLogNormalRmssd(listOf(0.0, -5.0)))

        // 2. Date attribution verification
        val offset = ZoneOffset.UTC

        // 23:00 on 2026-11-09 -> attributes to morning 2026-11-10
        val evening = LocalDateTime.of(2026, 11, 9, 23, 15).toInstant(offset)
        assertEquals(LocalDate.of(2026, 11, 10), HealthConnectHrvImporter.attributeDate(evening, offset))

        // 05:45 on 2026-11-10 -> attributes to morning 2026-11-10
        val morning = LocalDateTime.of(2026, 11, 10, 5, 45).toInstant(offset)
        assertEquals(LocalDate.of(2026, 11, 10), HealthConnectHrvImporter.attributeDate(morning, offset))

        // 11:59 on 2026-11-10 -> attributes to morning 2026-11-10
        val noonEdge = LocalDateTime.of(2026, 11, 10, 11, 59).toInstant(offset)
        assertEquals(LocalDate.of(2026, 11, 10), HealthConnectHrvImporter.attributeDate(noonEdge, offset))

        // 14:00 on 2026-11-10 -> daytime spot check outside nocturnal window -> null
        val daytime = LocalDateTime.of(2026, 11, 10, 14, 0).toInstant(offset)
        assertNull(HealthConnectHrvImporter.attributeDate(daytime, offset))
    }

    /**
     * TST-PER-039.3: Isolated Cohort Persistence & Deduplication Test.
     */
    @Test
    fun testIsolatedCohortPersistenceAndDeduplication() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS

        val offset = ZoneOffset.UTC
        val meta1 = createTestMetadata("rec-hrv-1", "com.ouraring.oura")
        val meta2 = createTestMetadata("rec-hrv-2", "com.ouraring.oura")
        val metaRhr = createTestMetadata("rec-rhr-1", "com.ouraring.oura")

        val t1 = LocalDateTime.of(2026, 11, 9, 23, 30).toInstant(offset)
        val t2 = LocalDateTime.of(2026, 11, 10, 4, 30).toInstant(offset)
        val tRhr = LocalDateTime.of(2026, 11, 10, 3, 0).toInstant(offset)

        val hrv1 = HeartRateVariabilityRmssdRecord(
            time = t1,
            zoneOffset = offset,
            heartRateVariabilityMillis = 35.0,
            metadata = meta1
        )
        val hrv2 = HeartRateVariabilityRmssdRecord(
            time = t2,
            zoneOffset = offset,
            heartRateVariabilityMillis = 45.0,
            metadata = meta2
        )
        val rhr = RestingHeartRateRecord(
            time = tRhr,
            zoneOffset = offset,
            beatsPerMinute = 52L,
            metadata = metaRhr
        )

        val mockHrvResponse = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        val mockRhrResponse = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { mockHrvResponse.records } returns listOf(hrv1, hrv2)
        coEvery { mockHrvResponse.pageToken } returns null
        coEvery { mockRhrResponse.records } returns listOf(rhr)
        coEvery { mockRhrResponse.pageToken } returns null

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns mockHrvResponse

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns mockRhrResponse

        val start = LocalDateTime.of(2026, 11, 9, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 11, 10, 12, 0).toInstant(offset)

        // First import -> should insert 1 entry for 2026-11-10
        val result1 = HealthConnectHrvImporter.importHrvRange(context, start, end, repository = repository, clientOverride = mockClient)
        assertTrue(result1.isSuccess)
        assertEquals(1, result1.getOrNull())

        val entries = repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE)
        assertEquals(1, entries.size)
        val entry = entries.first()

        assertEquals("2026-11-10", entry.dateIso)
        assertEquals(HrvPosture.OVERNIGHT_WEARABLE, entry.posture)
        assertNull(entry.artifactRatePct)
        assertEquals(52, entry.restingHrBpm)
        assertTrue(entry.isPrimaryForDay)
        assertTrue(entry.notes?.contains("com.ouraring.oura") == true)

        // Check math: sqrt(35 * 45) = sqrt(1575) approx 39.686
        assertEquals(39.686, entry.rmssdMs!!, 1e-2)
        assertEquals(Math.log(entry.rmssdMs!!), entry.lnRmssd!!, 1e-4)
        assertEquals(20.0 * entry.lnRmssd!!, entry.hrvScore100!!, 1e-4)

        // Second import (idempotent deduplication) -> should insert 0 new entries
        val result2 = HealthConnectHrvImporter.importHrvRange(context, start, end, repository = repository, clientOverride = mockClient)
        assertTrue(result2.isSuccess)
        assertEquals(0, result2.getOrNull())
        assertEquals(1, repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE).size)
    }

    /**
     * Posture alias symmetry and fromNameOrNull parity.
     */
    @Test
    fun testHrvPosture_overnightWearableAliasAndResolution() {
        assertEquals(HrvPosture.OVERNIGHT_WEARABLE, HrvPosture.OVERNIGHT_HC)
        assertEquals(HrvPosture.OVERNIGHT_WEARABLE, HrvPosture.fromNameOrNull("OVERNIGHT_WEARABLE"))
        assertEquals(HrvPosture.OVERNIGHT_WEARABLE, HrvPosture.fromNameOrNull("OVERNIGHT_HC"))
        assertEquals(HrvPosture.OVERNIGHT_WEARABLE, HrvPosture.fromNameOrNull("overnight_hc"))
        assertEquals(HrvPosture.SUPINE, HrvPosture.fromNameOrNull("SUPINE"))
        assertNull(HrvPosture.fromNameOrNull("UNKNOWN_POSTURE"))
    }

    /**
     * TST-PER-039.1: Relaxation of RHR permission requirement.
     */
    @Test
    fun testPermissionRelaxation_whenHrvGrantedWithoutRhr_succeeds() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        val hrvOnlyPermissions = setOf(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class))
        coEvery { mockPermissionController.getGrantedPermissions() } returns hrvOnlyPermissions

        val offset = ZoneOffset.UTC
        val meta = createTestMetadata("rec-hrv-only", "com.ouraring.oura")
        val t1 = LocalDateTime.of(2026, 11, 10, 4, 0).toInstant(offset)
        val hrv = HeartRateVariabilityRmssdRecord(
            time = t1,
            zoneOffset = offset,
            heartRateVariabilityMillis = 42.0,
            metadata = meta
        )

        val mockHrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { mockHrvResp.records } returns listOf(hrv)
        coEvery { mockHrvResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns mockHrvResp

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } throws SecurityException("Missing READ_RESTING_HEART_RATE")

        val start = LocalDateTime.of(2026, 11, 9, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 11, 10, 12, 0).toInstant(offset)

        val result = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())

        val entry = repository.getPrimaryEntryForDate("2026-11-10", HrvPosture.OVERNIGHT_WEARABLE)
        assertNotNull(entry)
        assertEquals(42.0, entry!!.rmssdMs!!, 1e-3)
        assertNull("Absent RHR permission must persist null restingHrBpm, never 0", entry.restingHrBpm)
    }

    /**
     * TST-PER-039.2: PageToken pagination loop consuming multiple pages.
     */
    @Test
    fun testPageTokenPaginationLoop_multiplePages_aggregatesAllRecords() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS

        val offset = ZoneOffset.UTC
        val meta1 = createTestMetadata("page1-hrv", "com.ouraring.oura")
        val meta2 = createTestMetadata("page2-hrv", "com.ouraring.oura")

        val t1 = LocalDateTime.of(2026, 11, 10, 2, 0).toInstant(offset)
        val t2 = LocalDateTime.of(2026, 11, 10, 5, 0).toInstant(offset)

        val hrv1 = HeartRateVariabilityRmssdRecord(
            time = t1,
            zoneOffset = offset,
            heartRateVariabilityMillis = 30.0,
            metadata = meta1
        )
        val hrv2 = HeartRateVariabilityRmssdRecord(
            time = t2,
            zoneOffset = offset,
            heartRateVariabilityMillis = 50.0,
            metadata = meta2
        )

        val page1Resp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        val page2Resp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { page1Resp.records } returns listOf(hrv1)
        coEvery { page1Resp.pageToken } returns "token-page-2"
        coEvery { page2Resp.records } returns listOf(hrv2)
        coEvery { page2Resp.pageToken } returns null

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class && it.pageToken == null
            })
        } returns page1Resp

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class && it.pageToken == "token-page-2"
            })
        } returns page2Resp

        val rhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { rhrResp.records } returns emptyList()
        coEvery { rhrResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns rhrResp

        val start = LocalDateTime.of(2026, 11, 9, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 11, 10, 12, 0).toInstant(offset)

        val result = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())

        val entry = repository.getPrimaryEntryForDate("2026-11-10", HrvPosture.OVERNIGHT_WEARABLE)
        assertNotNull(entry)
        assertEquals(38.73, entry!!.rmssdMs!!, 0.05)
    }

    /**
     * TST-PER-039.3: In-place nocturnal updates when newer samples or non-zero RHR arrive.
     */
    @Test
    fun testInPlaceNocturnalUpdate_whenNewerSamplesOrNonZeroRhrArrive_updatesExistingRow() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS

        val offset = ZoneOffset.UTC
        val meta1 = createTestMetadata("midsleep-hrv", "com.ouraring.oura")
        val tEarly = LocalDateTime.of(2026, 11, 10, 3, 0).toInstant(offset)
        val hrvEarly = HeartRateVariabilityRmssdRecord(
            time = tEarly,
            zoneOffset = offset,
            heartRateVariabilityMillis = 30.0,
            metadata = meta1
        )

        val earlyHrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { earlyHrvResp.records } returns listOf(hrvEarly)
        coEvery { earlyHrvResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns earlyHrvResp

        val emptyRhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { emptyRhrResp.records } returns emptyList()
        coEvery { emptyRhrResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns emptyRhrResp

        val start = LocalDateTime.of(2026, 11, 9, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 11, 10, 12, 0).toInstant(offset)

        // Mid-sleep import: inserts initial row with restingHrBpm = null
        val r1 = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertEquals(1, r1.getOrNull())
        val initialEntry = repository.getPrimaryEntryForDate("2026-11-10", HrvPosture.OVERNIGHT_WEARABLE)
        assertNotNull(initialEntry)
        assertNull("Missing RHR must persist null rather than 0", initialEntry!!.restingHrBpm)
        assertEquals(30.0, initialEntry.rmssdMs!!, 1e-3)

        // Morning sync arrives: full night records + RHR = 50
        val metaLate = createTestMetadata("morning-hrv", "com.ouraring.oura")
        val tLate = LocalDateTime.of(2026, 11, 10, 7, 0).toInstant(offset)
        val hrvLate = HeartRateVariabilityRmssdRecord(
            time = tLate,
            zoneOffset = offset,
            heartRateVariabilityMillis = 50.0,
            metadata = metaLate
        )

        val lateHrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { lateHrvResp.records } returns listOf(hrvEarly, hrvLate)
        coEvery { lateHrvResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns lateHrvResp

        val fullRhr = RestingHeartRateRecord(
            time = tLate,
            zoneOffset = offset,
            beatsPerMinute = 50L,
            metadata = metaLate
        )
        val fullRhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { fullRhrResp.records } returns listOf(fullRhr)
        coEvery { fullRhrResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns fullRhrResp

        val r2 = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertEquals(1, r2.getOrNull())

        val allEntries = repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE)
        assertEquals(1, allEntries.size)
        val updatedEntry = allEntries.first()
        assertEquals(initialEntry.id, updatedEntry.id)
        assertEquals(50, updatedEntry.restingHrBpm)
        assertEquals(38.73, updatedEntry.rmssdMs!!, 0.05)
        assertEquals(tLate.toEpochMilli(), updatedEntry.timestampMs)
    }

    /**
     * TST-PER-039.3: User-pinned readings are never overwritten.
     */
    @Test
    fun testInPlaceNocturnalUpdate_userPinnedEntry_neverOverwritten() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS

        val userPinnedEntry = com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry(
            timestampMs = 1731210000000L,
            dateIso = "2026-11-10",
            timezoneId = "UTC",
            restingHrBpm = 48,
            rmssdMs = 65.0,
            lnRmssd = 4.174,
            hrvScore100 = 83.48,
            durationSec = 180,
            posture = HrvPosture.OVERNIGHT_WEARABLE,
            isPrimaryForDay = true,
            notes = "UserManualNote"
        )
        repository.insertEntry(userPinnedEntry)

        val offset = ZoneOffset.UTC
        val meta = createTestMetadata("hc-hrv", "com.ouraring.oura")
        val t = LocalDateTime.of(2026, 11, 10, 6, 0).toInstant(offset)
        val hrv = HeartRateVariabilityRmssdRecord(
            time = t,
            zoneOffset = offset,
            heartRateVariabilityMillis = 40.0,
            metadata = meta
        )
        val mockHrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { mockHrvResp.records } returns listOf(hrv)
        coEvery { mockHrvResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns mockHrvResp

        val rhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { rhrResp.records } returns emptyList()
        coEvery { rhrResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns rhrResp

        val start = LocalDateTime.of(2026, 11, 9, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 11, 10, 12, 0).toInstant(offset)

        val result = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertEquals(0, result.getOrNull())

        val entry = repository.getPrimaryEntryForDate("2026-11-10", HrvPosture.OVERNIGHT_WEARABLE)
        assertNotNull(entry)
        assertEquals("UserManualNote", entry!!.notes)
        assertEquals(65.0, entry.rmssdMs!!, 1e-4)
    }

    /**
     * TST-SET-153.6: Own-package exported Morning Check records are ignored during Health Connect import
     * to prevent bidirectional read/write echo loops.
     */
    @Tst("TST-SET-153.6")
    @Test
    fun testImportHrvRange_ignoresOwnPackageOriginRecordsToPreventEchoLoop_tstSet153_6() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS

        val offset = ZoneOffset.UTC
        val ownMeta = createTestMetadata("own-morning-check", context.packageName)
        val externalMeta = createTestMetadata("oura-overnight", "com.ouraring.oura")
        val tMorning = LocalDateTime.of(2026, 12, 22, 7, 0).toInstant(offset)
        val tNight = LocalDateTime.of(2026, 12, 22, 4, 0).toInstant(offset)

        val ownHrv = HeartRateVariabilityRmssdRecord(tMorning, offset, 95.0, ownMeta)
        val externalHrv = HeartRateVariabilityRmssdRecord(tNight, offset, 52.0, externalMeta)
        val ownRhr = RestingHeartRateRecord(tMorning, offset, 70L, ownMeta)
        val externalRhr = RestingHeartRateRecord(tNight, offset, 48L, externalMeta)

        val hrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
        coEvery { hrvResp.records } returns listOf(ownHrv, externalHrv)
        coEvery { hrvResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                it.recordType == HeartRateVariabilityRmssdRecord::class
            })
        } returns hrvResp

        val rhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { rhrResp.records } returns listOf(ownRhr, externalRhr)
        coEvery { rhrResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class
            })
        } returns rhrResp

        val start = LocalDateTime.of(2026, 12, 21, 18, 0).toInstant(offset)
        val end = LocalDateTime.of(2026, 12, 22, 12, 0).toInstant(offset)

        val result = HealthConnectHrvImporter.importHrvRange(
            context,
            start,
            end,
            repository = repository,
            clientOverride = mockClient
        )
        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())

        val imported = repository.getPrimaryEntryForDate("2026-12-22", HrvPosture.OVERNIGHT_WEARABLE)
        assertNotNull(imported)
        assertEquals("Own-package HRV must be ignored so RMSSD reflects external wearable only", 52.0, imported!!.rmssdMs!!, 1e-3)
        assertEquals("Own-package RHR must be ignored so RHR reflects external wearable only", 48, imported.restingHrBpm)
        assertTrue(imported.notes?.contains("com.ouraring.oura") == true)
    }

    @Tst("TST-SET-156.3")
    @Test
    fun importHrvRange_rethrowsCancellationException_andHealthConnectManagerRethrowsCancellation_tstSet156_3() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE

        val mockPermController = mockk<PermissionController>()
        coEvery { mockPermController.getGrantedPermissions() } throws CancellationException("cancelled-perm")
        val mockClient = mockk<HealthConnectClient>(relaxed = true)
        coEvery { mockClient.permissionController } returns mockPermController
        HealthConnectManager.clientProvider = { mockClient }

        var managerRethrew = false
        try {
            HealthConnectManager.hasAllPermissions(context)
        } catch (_: CancellationException) {
            managerRethrew = true
        }
        assertTrue("HealthConnectManager.hasAllPermissions must rethrow CancellationException", managerRethrew)

        // Now grant permissions, throw CancellationException during readRecords -> must propagate
        coEvery { mockPermController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        )
        coEvery { mockClient.readRecords(any<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>>()) } throws
            CancellationException("cancelled-read")

        val start = Instant.parse("2026-06-15T09:00:00Z")
        val end = Instant.parse("2026-06-15T10:00:00Z")
        var importerRethrew = false
        try {
            HealthConnectHrvImporter.importHrvRange(
                context,
                start,
                end,
                repository = repository,
                clientOverride = mockClient
            )
        } catch (_: CancellationException) {
            importerRethrew = true
        }
        assertTrue("HealthConnectHrvImporter.importHrvRange must rethrow CancellationException", importerRethrew)

        // Verify launchRecentHrvBackfill returns a non-null Job when delegate is absent and completes cleanly
        TrainingApplication.setHealthConnectHrvImportEnabled(false)
        HealthConnectHrvImporter.resetForTesting()
        val job = HealthConnectHrvImporter.launchRecentHrvBackfill(context, daysBack = 60)
        assertNotNull("launchRecentHrvBackfill must return a trackable Job", job)
        job!!.join()
        assertTrue("Non-UI backfill Job must complete cleanly", job.isCompleted)
    }

    /**
     * TST-PER-039.1 (`ATT-11027`, refined `ATT-11026`): Partial recovery grant (Sleep + Resting HR
     * granted, HRV denied) imports granted Sleep + RHR into OVERNIGHT_WEARABLE without attempting
     * unauthorized HRV reads, while enabling Morning Check Sleep prefill.
     */
    @Tst("TST-PER-039.1")
    @Test
    fun testPartialRecoveryGrantWithoutHrv_sleepAndRhrOnly_importsGrantedSignalsWithoutCrashAndSleepPrefillWorks_tstPer039_1() =
        runBlocking {
            TrainingApplication.setHealthConnectHrvImportEnabled(true)
            HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE

            val partialGrant = setOf(
                HealthPermission.getReadPermission(SleepSessionRecord::class),
                HealthPermission.getReadPermission(RestingHeartRateRecord::class)
            )
            coEvery { mockPermissionController.getGrantedPermissions() } returns partialGrant
            assertTrue(HealthConnectManager.hasAnyRecoveryReadPermissions(context))
            assertFalse(HealthConnectManager.hasAllRecoveryReadPermissions(context))
            assertFalse(HealthConnectManager.hasHrvReadPermissions(context))

            // Attempting to read HRV records without READ_HEART_RATE_VARIABILITY would fail
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                    it.recordType == HeartRateVariabilityRmssdRecord::class
                })
            } throws SecurityException("READ_HEART_RATE_VARIABILITY not granted")

            val sleepEnd = LocalDateTime.of(2026, 12, 22, 6, 45).toInstant(ZoneOffset.UTC)
            val sleepStart = sleepEnd.minus(450, java.time.temporal.ChronoUnit.MINUTES)
            val sleepRecord = SleepSessionRecord(
                startTime = sleepStart,
                startZoneOffset = ZoneOffset.UTC,
                endTime = sleepEnd,
                endZoneOffset = ZoneOffset.UTC,
                metadata = createTestMetadata("polar-sleep-1", "fi.polar.polarflow")
            )
            val rhrRecord = RestingHeartRateRecord(
                time = LocalDateTime.of(2026, 12, 22, 4, 30).toInstant(ZoneOffset.UTC),
                zoneOffset = ZoneOffset.UTC,
                beatsPerMinute = 51L,
                metadata = createTestMetadata("polar-rhr-1", "fi.polar.polarflow")
            )
            val sleepResponse = mockk<ReadRecordsResponse<SleepSessionRecord>>(relaxed = true)
            coEvery { sleepResponse.records } returns listOf(sleepRecord)
            coEvery { sleepResponse.pageToken } returns null
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<SleepSessionRecord>> {
                    it.recordType == SleepSessionRecord::class
                })
            } returns sleepResponse

            val rhrResponse = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
            coEvery { rhrResponse.records } returns listOf(rhrRecord)
            coEvery { rhrResponse.pageToken } returns null
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                    it.recordType == RestingHeartRateRecord::class
                })
            } returns rhrResponse

            val backfillResult = HealthConnectHrvImporter.importHrvRange(
                context = context,
                startTime = sleepStart.minus(1, java.time.temporal.ChronoUnit.DAYS),
                endTime = sleepEnd.plus(2, java.time.temporal.ChronoUnit.HOURS),
                repository = repository,
                clientOverride = mockClient
            )
            assertTrue("Partial-grant backfill without HRV must succeed cleanly", backfillResult.isSuccess)
            assertEquals(1, backfillResult.getOrNull())
            val imported = repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE)
            assertEquals(1, imported.size)
            assertEquals("2026-12-22", imported[0].dateIso)
            assertNull(imported[0].rmssdMs)
            assertNull(imported[0].lnRmssd)
            assertEquals(51, imported[0].restingHrBpm)
            assertEquals(450, imported[0].sleepDurationMin)
            assertEquals(23 * 60 + 15, imported[0].sleepBedtimeMin)
            assertEquals(6 * 60 + 45, imported[0].sleepWakeMin)
            assertEquals("HealthConnect:fi.polar.polarflow", imported[0].notes)

            val sleepSession = HealthConnectManager.getLastNightSleepSession(context, ZoneOffset.UTC)
            assertNotNull("Morning Check sleep prefill must succeed with READ_SLEEP granted", sleepSession)
            assertEquals(450, sleepSession!!.durationMinutes)
            assertEquals("fi.polar.polarflow", sleepSession.sourcePackageName)
        }

    @Tst("TST-PER-039.1")
    @Test
    fun testPaginationCycleGuard_multiPageCycleTerminatesSafelyWithoutInfiniteLoop_tstPer039_1() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        )

        val offset = ZoneOffset.UTC
        val rhrA = RestingHeartRateRecord(
            time = LocalDateTime.of(2026, 12, 20, 4, 0).toInstant(offset),
            zoneOffset = offset,
            beatsPerMinute = 50L,
            metadata = createTestMetadata("rhr-a", "fi.polar.polarflow")
        )
        val rhrB = RestingHeartRateRecord(
            time = LocalDateTime.of(2026, 12, 20, 5, 0).toInstant(offset),
            zoneOffset = offset,
            beatsPerMinute = 54L,
            metadata = createTestMetadata("rhr-b", "fi.polar.polarflow")
        )

        val page1 = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        val page2 = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        val page3 = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
        coEvery { page1.records } returns listOf(rhrA)
        coEvery { page1.pageToken } returns "tok-A"
        coEvery { page2.records } returns listOf(rhrB)
        coEvery { page2.pageToken } returns "tok-B"
        coEvery { page3.records } returns emptyList()
        coEvery { page3.pageToken } returns "tok-A" // Cycle A -> B -> A

        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class && it.pageToken == null
            })
        } returns page1
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class && it.pageToken == "tok-A"
            })
        } returns page2
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                it.recordType == RestingHeartRateRecord::class && it.pageToken == "tok-B"
            })
        } returns page3

        val res = HealthConnectHrvImporter.importHrvRange(
            context,
            LocalDateTime.of(2026, 12, 19, 18, 0).toInstant(offset),
            LocalDateTime.of(2026, 12, 20, 12, 0).toInstant(offset),
            repository = repository,
            clientOverride = mockClient
        )
        assertTrue(res.isSuccess)
        assertEquals(1, res.getOrNull())
        val entry = repository.getPrimaryEntryForDate("2026-12-20", HrvPosture.OVERNIGHT_WEARABLE)
        assertEquals(52, entry?.restingHrBpm)
    }

    @Tst("TST-PER-039.2")
    @Test
    fun testPolarFlowSleepAndRhrWithoutHrv_unionOfDatesDstWrapAroundNapExclusionAndIdempotency_tstPer039_2() =
        runBlocking {
            TrainingApplication.setHealthConnectHrvImportEnabled(true)
            HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
            coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.RECOVERY_READ_PERMISSIONS

            val cet = ZoneOffset.ofHours(1)
            val cest = ZoneOffset.ofHours(2)
            // Day 1 (2026-03-29): DST spring-forward overnight sleep (23:00 CET -> 07:00 CEST = 420 min true elapsed!)
            // plus a shorter earlier segment (180 min) and a daytime nap (14:00..15:00) that must be ignored.
            val dstStart = LocalDateTime.of(2026, 3, 28, 23, 0).toInstant(cet)
            val dstEnd = LocalDateTime.of(2026, 3, 29, 7, 0).toInstant(cest)
            val dstMainSleep = SleepSessionRecord(
                startTime = dstStart,
                startZoneOffset = cet,
                endTime = dstEnd,
                endZoneOffset = cest,
                metadata = createTestMetadata("polar-dst-main", "fi.polar.polarflow")
            )
            val shorterSegment = SleepSessionRecord(
                startTime = LocalDateTime.of(2026, 3, 28, 20, 0).toInstant(cet),
                startZoneOffset = cet,
                endTime = LocalDateTime.of(2026, 3, 28, 22, 30).toInstant(cet),
                endZoneOffset = cet,
                metadata = createTestMetadata("polar-short", "fi.polar.polarflow")
            )
            val afternoonNap = SleepSessionRecord(
                startTime = LocalDateTime.of(2026, 3, 29, 14, 0).toInstant(cest),
                startZoneOffset = cest,
                endTime = LocalDateTime.of(2026, 3, 29, 15, 0).toInstant(cest),
                endZoneOffset = cest,
                metadata = createTestMetadata("polar-nap", "fi.polar.polarflow")
            )
            // Day 2 (2026-03-30): RHR-only night (no Sleep, no HRV)
            val rhrDay1 = RestingHeartRateRecord(
                time = LocalDateTime.of(2026, 3, 29, 5, 0).toInstant(cest),
                zoneOffset = cest,
                beatsPerMinute = 49L,
                metadata = createTestMetadata("polar-rhr-d1", "fi.polar.polarflow")
            )
            val rhrDay2 = RestingHeartRateRecord(
                time = LocalDateTime.of(2026, 3, 30, 4, 0).toInstant(cest),
                zoneOffset = cest,
                beatsPerMinute = 53L,
                metadata = createTestMetadata("polar-rhr-d2", "fi.polar.polarflow")
            )
            // Day 3 (2026-03-31): Sleep-only night (no RHR, no HRV)
            val sleepDay3 = SleepSessionRecord(
                startTime = LocalDateTime.of(2026, 3, 31, 0, 30).toInstant(cest),
                startZoneOffset = cest,
                endTime = LocalDateTime.of(2026, 3, 31, 7, 30).toInstant(cest),
                endZoneOffset = cest,
                metadata = createTestMetadata("polar-sleep-d3", "fi.polar.polarflow")
            )

            val emptyHrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
            coEvery { emptyHrvResp.records } returns emptyList()
            coEvery { emptyHrvResp.pageToken } returns null
            val rhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
            coEvery { rhrResp.records } returns listOf(rhrDay1, rhrDay2)
            coEvery { rhrResp.pageToken } returns null
            val sleepResp = mockk<ReadRecordsResponse<SleepSessionRecord>>(relaxed = true)
            coEvery { sleepResp.records } returns listOf(shorterSegment, dstMainSleep, afternoonNap, sleepDay3)
            coEvery { sleepResp.pageToken } returns null

            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                    it.recordType == HeartRateVariabilityRmssdRecord::class
                })
            } returns emptyHrvResp
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                    it.recordType == RestingHeartRateRecord::class
                })
            } returns rhrResp
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<SleepSessionRecord>> {
                    it.recordType == SleepSessionRecord::class
                })
            } returns sleepResp

            val start = LocalDateTime.of(2026, 3, 28, 18, 0).toInstant(cet)
            val end = LocalDateTime.of(2026, 3, 31, 12, 0).toInstant(cest)

            val r1 = HealthConnectHrvImporter.importHrvRange(context, start, end, repository, mockClient)
            assertTrue(r1.isSuccess)
            assertEquals(3, r1.getOrNull())

            val all = repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE).associateBy { it.dateIso }
            assertEquals(setOf("2026-03-29", "2026-03-30", "2026-03-31"), all.keys)

            // Day 1: DST 420 min elapsed, bedtime 23:00 (1380), wake 07:00 (420), RHR 49, null HRV
            val d1 = all.getValue("2026-03-29")
            assertEquals(420, d1.sleepDurationMin)
            assertEquals(23 * 60, d1.sleepBedtimeMin)
            assertEquals(7 * 60, d1.sleepWakeMin)
            assertEquals(49, d1.restingHrBpm)
            assertNull(d1.rmssdMs)
            assertEquals("HealthConnect:fi.polar.polarflow", d1.notes)

            // Day 2: RHR-only
            val d2 = all.getValue("2026-03-30")
            assertEquals(53, d2.restingHrBpm)
            assertNull(d2.sleepDurationMin)
            assertNull(d2.rmssdMs)

            // Day 3: Sleep-only (same-day bedtime 00:30 -> 07:30)
            val d3 = all.getValue("2026-03-31")
            assertNull(d3.restingHrBpm)
            assertEquals(420, d3.sleepDurationMin)
            assertEquals(30, d3.sleepBedtimeMin)
            assertEquals(7 * 60 + 30, d3.sleepWakeMin)
            assertNull(d3.rmssdMs)

            // Re-running import must be 100% idempotent (0 writes, 3 rows total)
            val r2 = HealthConnectHrvImporter.importHrvRange(context, start, end, repository, mockClient)
            assertEquals(0, r2.getOrNull())
            assertEquals(3, repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE).size)
        }

    @Tst("TST-PER-039.3")
    @Test
    fun testIncrementalEnrichmentAndPartialGrantMonotonicity_preservesExistingSignalsAndUnionsPackages_tstPer039_3() =
        runBlocking {
            TrainingApplication.setHealthConnectHrvImportEnabled(true)
            HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE

            val offset = ZoneOffset.UTC
            val start = LocalDateTime.of(2026, 12, 9, 18, 0).toInstant(offset)
            val end = LocalDateTime.of(2026, 12, 10, 12, 0).toInstant(offset)

            // Phase 1: Sleep-only permission granted -> inserts Sleep-only row from Polar Flow
            coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
                HealthPermission.getReadPermission(SleepSessionRecord::class)
            )
            val sleepEnd = LocalDateTime.of(2026, 12, 10, 6, 30).toInstant(offset)
            val sleepRec = SleepSessionRecord(
                startTime = sleepEnd.minus(450, java.time.temporal.ChronoUnit.MINUTES),
                startZoneOffset = offset,
                endTime = sleepEnd,
                endZoneOffset = offset,
                metadata = createTestMetadata("sleep-1", "fi.polar.polarflow")
            )
            val sleepResp = mockk<ReadRecordsResponse<SleepSessionRecord>>(relaxed = true)
            coEvery { sleepResp.records } returns listOf(sleepRec)
            coEvery { sleepResp.pageToken } returns null
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<SleepSessionRecord>> {
                    it.recordType == SleepSessionRecord::class
                })
            } returns sleepResp

            assertEquals(1, HealthConnectHrvImporter.importHrvRange(context, start, end, repository, mockClient).getOrNull())
            val initial = repository.getEntriesForDate("2026-12-10", HrvPosture.OVERNIGHT_WEARABLE).single()
            assertEquals(450, initial.sleepDurationMin)
            assertNull(initial.restingHrBpm)
            assertNull(initial.rmssdMs)

            // Phase 2: RHR + HRV arrive from Oura while Sleep permission is temporarily revoked ->
            // must update in-place, preserve existing Sleep & monotonic timestampMs, and union packages!
            coEvery { mockPermissionController.getGrantedPermissions() } returns HealthConnectManager.HRV_READ_PERMISSIONS
            val earlierRhrTs = LocalDateTime.of(2026, 12, 10, 4, 0).toInstant(offset)
            val rhrRec = RestingHeartRateRecord(
                time = earlierRhrTs,
                zoneOffset = offset,
                beatsPerMinute = 48L,
                metadata = createTestMetadata("rhr-1", "com.ouraring.oura")
            )
            val hrvRec = HeartRateVariabilityRmssdRecord(
                time = earlierRhrTs,
                zoneOffset = offset,
                heartRateVariabilityMillis = 62.0,
                metadata = createTestMetadata("hrv-1", "com.ouraring.oura")
            )
            val rhrResp = mockk<ReadRecordsResponse<RestingHeartRateRecord>>(relaxed = true)
            coEvery { rhrResp.records } returns listOf(rhrRec)
            coEvery { rhrResp.pageToken } returns null
            val hrvResp = mockk<ReadRecordsResponse<HeartRateVariabilityRmssdRecord>>(relaxed = true)
            coEvery { hrvResp.records } returns listOf(hrvRec)
            coEvery { hrvResp.pageToken } returns null

            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<RestingHeartRateRecord>> {
                    it.recordType == RestingHeartRateRecord::class
                })
            } returns rhrResp
            coEvery {
                mockClient.readRecords(match<ReadRecordsRequest<HeartRateVariabilityRmssdRecord>> {
                    it.recordType == HeartRateVariabilityRmssdRecord::class
                })
            } returns hrvResp

            assertEquals(1, HealthConnectHrvImporter.importHrvRange(context, start, end, repository, mockClient).getOrNull())
            val enriched = repository.getEntriesForDate("2026-12-10", HrvPosture.OVERNIGHT_WEARABLE).single()
            assertEquals("Must update existing row in-place with zero duplicates", initial.id, enriched.id)
            assertEquals("Existing Sleep must be preserved when Sleep permission revoked", 450, enriched.sleepDurationMin)
            assertEquals(48, enriched.restingHrBpm)
            assertEquals(62.0, enriched.rmssdMs!!, 1e-3)
            assertEquals("timestampMs must remain monotonic (never regress)", sleepEnd.toEpochMilli(), enriched.timestampMs)
            assertEquals("HealthConnect:com.ouraring.oura,fi.polar.polarflow", enriched.notes)
        }

    @Tst("TST-SET-153.6")
    @Test
    fun testImportHrvRange_excludesOwnPackageSleepSessionRecordsToPreventEchoLoop_tstSet153_6() = runBlocking {
        TrainingApplication.setHealthConnectHrvImportEnabled(true)
        HealthConnectManager.sdkStatusOverride = HealthConnectClient.SDK_AVAILABLE
        coEvery { mockPermissionController.getGrantedPermissions() } returns setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class)
        )

        val offset = ZoneOffset.UTC
        val ownSleep = SleepSessionRecord(
            startTime = LocalDateTime.of(2026, 12, 21, 22, 0).toInstant(offset),
            startZoneOffset = offset,
            endTime = LocalDateTime.of(2026, 12, 22, 7, 0).toInstant(offset),
            endZoneOffset = offset,
            metadata = createTestMetadata("own-sleep", context.packageName)
        )
        val sleepResp = mockk<ReadRecordsResponse<SleepSessionRecord>>(relaxed = true)
        coEvery { sleepResp.records } returns listOf(ownSleep)
        coEvery { sleepResp.pageToken } returns null
        coEvery {
            mockClient.readRecords(match<ReadRecordsRequest<SleepSessionRecord>> {
                it.recordType == SleepSessionRecord::class
            })
        } returns sleepResp

        val result = HealthConnectHrvImporter.importHrvRange(
            context,
            LocalDateTime.of(2026, 12, 21, 18, 0).toInstant(offset),
            LocalDateTime.of(2026, 12, 22, 12, 0).toInstant(offset),
            repository = repository,
            clientOverride = mockClient
        )
        assertTrue(result.isSuccess)
        assertEquals(0, result.getOrNull())
        assertTrue(
            "Own-package exported SleepSessionRecord must never be re-imported into OVERNIGHT_WEARABLE",
            repository.getAllEntries(HrvPosture.OVERNIGHT_WEARABLE).isEmpty()
        )
    }
}
