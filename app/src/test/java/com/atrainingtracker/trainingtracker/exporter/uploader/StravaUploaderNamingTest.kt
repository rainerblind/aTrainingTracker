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

package com.atrainingtracker.trainingtracker.exporter.uploader

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.exporter.BaseExporter.ExportResult
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.segments.SegmentsDatabaseManager
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import okhttp3.FormBody
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests verifying smart asymmetric workout naming strategy for Strava uploads and duplicate reconciliations
 * (REQ-EXP-008, TST-EXP-005, ATT-902).
 */
class StravaUploaderNamingTest {

    private lateinit var mockContext: Context
    private lateinit var mockSummariesDbManager: WorkoutSummariesDatabaseManager
    private lateinit var mockSqlDb: SQLiteDatabase
    private lateinit var mockSportTypeDb: SportTypeDatabaseManager
    private lateinit var mockSegmentsDbManager: SegmentsDatabaseManager
    private lateinit var mockSegmentsRepository: SegmentsRepository
    private lateinit var mockStravaUploadDbHelper: StravaUploadDbHelper
    private lateinit var mockEquipmentDbHelper: EquipmentDbHelper

    private val capturedUpdatedValues = mutableListOf<ContentValues>()
    private val capturedStravaRequests = mutableListOf<Map<String, String>>()
    private val capturedDuplicateActivityIds = mutableListOf<String>()
    private val capturedSegmentPrUpdates = mutableListOf<Pair<Long, Int>>()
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

    private open class TestableStravaUploader(
        context: Context,
        private val stravaActivityResponse: JSONObject?,
        private val mockExistingActivity: JSONObject? = null,
        private val mockExistingActivitiesArray: JSONArray? = null,
        private val mockGearResponse: ((String) -> JSONObject?)? = null,
        private val onRequestCaptured: (Map<String, String>) -> Unit = {}
    ) : StravaUploader(context) {

        override fun findExistingStravaActivityForWorkout(fileBaseName: String): JSONObject? {
            return mockExistingActivity ?: super.findExistingStravaActivityForWorkout(fileBaseName)
        }

        override fun getStravaJsonArray(url: String): JSONArray? {
            return mockExistingActivitiesArray ?: super.getStravaJsonArray(url)
        }

        public override fun doExport(exportInfo: ExportInfo): ExportResult {
            return super.doExport(exportInfo)
        }

        override fun updateStravaActivityResult(stravaActivityId: String, requestBody: RequestBody): StravaApiResult<JSONObject> {
            if (requestBody is FormBody) {
                val map = mutableMapOf<String, String>()
                for (i in 0 until requestBody.size) {
                    map[requestBody.name(i)] = requestBody.value(i)
                }
                onRequestCaptured(map)
            }
            return StravaApiResult.Success(JSONObject().apply {
                put("id", stravaActivityId)
                put("type", "Ride")
                put("sport_type", "Ride")
            })
        }

        override fun getStravaActivityResult(stravaActivityId: String): StravaApiResult<JSONObject> {
            return StravaApiResult.Success(stravaActivityResponse ?: JSONObject().apply {
                put("id", stravaActivityId)
                put("type", "Ride")
                put("sport_type", "Ride")
            })
        }

        override fun getGearId(eqId: Long): String? {
            return if (eqId > 0) "b12345" else null
        }

        override fun getStravaGear(gearId: String): JSONObject? {
            return mockGearResponse?.invoke(gearId) ?: super.getStravaGear(gearId)
        }
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns java.io.File("/tmp/mock_files")
        mockSummariesDbManager = mockk(relaxed = true)
        mockSqlDb = mockk(relaxed = true)
        mockSportTypeDb = mockk(relaxed = true)

        capturedUpdatedValues.clear()
        capturedStravaRequests.clear()
        capturedDuplicateActivityIds.clear()
        contentValueStores.clear()

        mockkConstructor(ContentValues::class)
        every { constructedWith<ContentValues>().put(any<String>(), any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<String>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Long>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Long>()
        }
        every { constructedWith<ContentValues>().getAsString(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            map?.get(firstArg<String>())?.toString()
        }
        every { constructedWith<ContentValues>().getAsLong(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            (map?.get(firstArg<String>()) as? Number)?.toLong()
        }
        every { constructedWith<ContentValues>().size() } answers {
            val cv = getRealInstance()
            contentValueStores[cv]?.size ?: 0
        }

        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDbManager
        every { mockSummariesDbManager.database } returns mockSqlDb

        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportTypeDb
        every { mockSportTypeDb.getStravaName(any()) } returns "Ride"
        every { mockSportTypeDb.getSportTypeIdFromStravaName(any()) } returns -1L
        SportTypesRepository.resetForTesting(null)

        mockEquipmentDbHelper = mockk(relaxed = true)
        every { mockEquipmentDbHelper.getIdFromStravaId(any()) } returns -1L
        every { mockEquipmentDbHelper.addOrUpdateStravaGear(any(), any(), any(), any(), any()) } returns -1L
        EquipmentDbHelper.resetForTesting(mockEquipmentDbHelper)

        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns "mock_strava_token"

        mockStravaUploadDbHelper = mockk(relaxed = true)
        every { mockStravaUploadDbHelper.getActivityId(any()) } returns "987654321"
        every { mockStravaUploadDbHelper.updateStravaActivityData(any(), any()) } returns Unit
        every { mockStravaUploadDbHelper.updateAll(any(), any(), capture(capturedDuplicateActivityIds), any(), any()) } returns Unit
        every { mockStravaUploadDbHelper.deleteWorkout(any()) } returns 1
        StravaUploadDbHelper.resetForTesting(mockStravaUploadDbHelper)
        every { mockSqlDb.update(WorkoutSummaries.TABLE, capture(capturedUpdatedValues), any(), any()) } returns 1

        mockSegmentsDbManager = mockk(relaxed = true)
        mockSegmentsRepository = mockk(relaxed = true)
        capturedSegmentPrUpdates.clear()

        mockkStatic(SegmentsDatabaseManager::class)
        every { SegmentsDatabaseManager.getInstance(any()) } returns mockSegmentsDbManager
        every { mockSegmentsDbManager.updateSegmentPrTime(any(), any()) } answers {
            capturedSegmentPrUpdates.add(firstArg<Long>() to secondArg<Int>())
            true
        }

        mockkObject(SegmentsRepository.Companion)
        every { SegmentsRepository.getInstance(any()) } returns mockSegmentsRepository
        io.mockk.coEvery { mockSegmentsRepository.updateSegmentPrTime(any(), any()) } answers {
            val segmentId = firstArg<Long>()
            val prTime = secondArg<Int>()
            val dbUpdated = mockSegmentsDbManager.updateSegmentPrTime(segmentId, prTime)
            if (dbUpdated) {
                mockSegmentsRepository.updateSegmentPr(segmentId, prTime)
            }
            dbUpdated
        }
    }

    @After
    fun tearDown() {
        SportTypesRepository.resetForTesting(null)
        StravaUploadDbHelper.resetForTesting(null)
        EquipmentDbHelper.resetForTesting(null)
        unmockkAll()
    }

    private fun setupMockCursor(
        workoutName: String?,
        fileBaseName: String = "2024-05-12_10-15-30",
        description: String? = "Test notes",
        trainer: Boolean = false,
        commute: Boolean = false,
        timeStart: String = "2024-05-12 10:15:30"
    ) {
        val mockCursor = mockk<Cursor>(relaxed = true)
        every { mockCursor.moveToFirst() } returns true

        val colFileBaseName = 0
        val colWorkoutName = 1
        val colDescription = 2
        val colTrainer = 3
        val colCommute = 4
        val colSportId = 5
        val colEquipmentId = 6
        val colTimeStart = 7

        every { mockCursor.getColumnIndex(WorkoutSummaries.FILE_BASE_NAME) } returns colFileBaseName
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.FILE_BASE_NAME) } returns colFileBaseName
        every { mockCursor.getString(colFileBaseName) } returns fileBaseName
        every { mockCursor.isNull(colFileBaseName) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.WORKOUT_NAME) } returns colWorkoutName
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.WORKOUT_NAME) } returns colWorkoutName
        every { mockCursor.getString(colWorkoutName) } returns workoutName
        every { mockCursor.isNull(colWorkoutName) } returns (workoutName == null)

        every { mockCursor.getColumnIndex(WorkoutSummaries.DESCRIPTION) } returns colDescription
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.DESCRIPTION) } returns colDescription
        every { mockCursor.getString(colDescription) } returns description
        every { mockCursor.isNull(colDescription) } returns (description == null)

        every { mockCursor.getColumnIndex(WorkoutSummaries.TRAINER) } returns colTrainer
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.TRAINER) } returns colTrainer
        every { mockCursor.getInt(colTrainer) } returns (if (trainer) 1 else 0)
        every { mockCursor.isNull(colTrainer) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.COMMUTE) } returns colCommute
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.COMMUTE) } returns colCommute
        every { mockCursor.getInt(colCommute) } returns (if (commute) 1 else 0)
        every { mockCursor.isNull(colCommute) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.SPORT_ID) } returns colSportId
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.SPORT_ID) } returns colSportId
        every { mockCursor.getLong(colSportId) } returns 1L
        every { mockCursor.isNull(colSportId) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.EQUIPMENT_ID) } returns colEquipmentId
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.EQUIPMENT_ID) } returns colEquipmentId
        every { mockCursor.getLong(colEquipmentId) } returns 10L
        every { mockCursor.isNull(colEquipmentId) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.TIME_START) } returns colTimeStart
        every { mockCursor.getColumnIndexOrThrow(WorkoutSummaries.TIME_START) } returns colTimeStart
        every { mockCursor.getString(colTimeStart) } returns timeStart
        every { mockCursor.isNull(colTimeStart) } returns false

        every {
            mockSqlDb.query(
                WorkoutSummaries.TABLE,
                any(),
                "${WorkoutSummaries.FILE_BASE_NAME}=?",
                arrayOf(fileBaseName),
                any(),
                any(),
                any()
            )
        } returns mockCursor
    }

    @Test
    fun testDuplicateWithFallbackNameEnrichesLocalAndProtectsStrava() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val stravaResponse = JSONObject().apply {
            put("id", 987654321L)
            put("name", "Berlin Half Marathon")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(mockContext, stravaResponse) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Update must succeed", result.success())

        // 1. Verify Strava update form request does NOT contain "name"
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // 2. Verify SQLite WorkoutSummaries.WORKOUT_NAME was enriched with Strava's title
        assertTrue("SQLite must be updated with enriched Strava name", capturedUpdatedValues.isNotEmpty())
        val updatedName = capturedUpdatedValues.first().getAsString(WorkoutSummaries.WORKOUT_NAME)
        assertEquals("Berlin Half Marathon", updatedName)
    }

    @Test
    fun testDuplicateWithTcxImportedNameEnrichesLocalAndProtectsStrava() {
        val fileBaseName = "2024-05-12_10-15-30"
        // Simulates TCX import where <Name> tag sets workoutName to "Cycling"
        setupMockCursor(workoutName = "Cycling", fileBaseName = fileBaseName)

        val stravaResponse = JSONObject().apply {
            put("id", 987654321L)
            put("name", "Sunday Club Ride")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(mockContext, stravaResponse) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Update must succeed", result.success())

        // 1. Verify Strava update form request does NOT contain "name" (protects Strava title)
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // 2. Verify SQLite WorkoutSummaries.WORKOUT_NAME was enriched with Strava's title
        assertTrue("SQLite must be updated with enriched Strava name", capturedUpdatedValues.isNotEmpty())
        val updatedName = capturedUpdatedValues.first().getAsString(WorkoutSummaries.WORKOUT_NAME)
        assertEquals("Sunday Club Ride", updatedName)
    }

    @Test
    fun testDuplicateWithCustomNameProtectsStravaNameAndEnrichesLocal() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Local Custom Workout", fileBaseName = fileBaseName)

        val stravaResponse = JSONObject().apply {
            put("id", 987654321L)
            put("name", "Tuesday Track on Strava")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(mockContext, stravaResponse) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Update must succeed", result.success())

        // 1. Verify Strava update form request does NOT contain "name"
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // 2. Strava title is authoritative and enriches local SQLite
        assertTrue("SQLite must be updated with Strava name on duplicate", capturedUpdatedValues.isNotEmpty())
        val updatedName = capturedUpdatedValues.first().getAsString(WorkoutSummaries.WORKOUT_NAME)
        assertEquals("Tuesday Track on Strava", updatedName)
    }

    @Test
    fun testDuplicateDetectionInErrorField() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val duplicateJson = JSONObject().apply {
            put("id", "upload_123")
            put("error", "activity.tcx duplicate of activity 119487747")
        }

        val result = uploader.checkAndUpdateDuplicate(exportInfo, duplicateJson)
        assertNotNull("Must detect duplicate from error field", result)
        assertTrue("Duplicate handling must succeed", result!!.success())
        assertEquals("119487747", capturedDuplicateActivityIds.last())
    }

    @Test
    fun testDuplicateDetectionInStatusField() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val duplicateJson = JSONObject().apply {
            put("id", "upload_456")
            put("status", "activity.tcx duplicate of activity 654321")
        }

        val result = uploader.checkAndUpdateDuplicate(exportInfo, duplicateJson)
        assertNotNull("Must detect duplicate from status field", result)
        assertTrue("Duplicate handling must succeed", result!!.success())
        assertEquals("654321", capturedDuplicateActivityIds.last())
    }

    @Test
    fun testDuplicateDetectionWithDirectIdPhrasing() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val duplicateJson = JSONObject().apply {
            put("id", "upload_789")
            put("error", "duplicate of 778899")
        }

        val result = uploader.checkAndUpdateDuplicate(exportInfo, duplicateJson)
        assertNotNull("Must detect duplicate with direct ID phrasing", result)
        assertTrue("Duplicate handling must succeed", result!!.success())
        assertEquals("778899", capturedDuplicateActivityIds.last())
    }

    @Test
    fun testNonDuplicateReturnsNull() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { }
        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)

        val errorJson = JSONObject().apply {
            put("id", "upload_000")
            put("error", "Rate limit exceeded")
        }

        val result = uploader.checkAndUpdateDuplicate(exportInfo, errorJson)
        assertNull("Non-duplicate error must return null", result)
    }

    @Test
    fun testFreshUploadWithFallbackNameOmitsName() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = false)

        assertTrue("Update must succeed", result.success())

        // Verify fresh upload with fallback name omits "name" so Strava auto-names
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Fresh upload with fallback name must omit name", metadataUpdate.containsKey("name"))
        assertTrue("SQLite must NOT be updated for fresh upload", capturedUpdatedValues.isEmpty())
    }

    @Test
    fun testFreshUploadWithCustomNameSendsName() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Mountain Stage", fileBaseName = fileBaseName)

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = false)

        assertTrue("Update must succeed", result.success())

        // Verify fresh upload with custom name includes "name"
        val metadataUpdate = capturedStravaRequests.last()
        assertTrue("Fresh upload with custom name must include name", metadataUpdate.containsKey("name"))
        assertEquals("Mountain Stage", metadataUpdate["name"])
    }

    @Test
    @Tst("TST-EXP-055.3")
    fun testMetadataPreservedAcrossBothPaths() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(
            workoutName = "Morning Commute",
            fileBaseName = fileBaseName,
            description = "Felt fast",
            trainer = true,
            commute = true
        )

        val uploader = TestableStravaUploader(mockContext, null) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val duplicateResult = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Duplicate update must succeed", duplicateResult.success())

        val duplicateUpdate = capturedStravaRequests.last()
        // REQ-EXP-009 & REQ-EXP-055.3: On duplicate, omit gear_id, trainer, and commute to preserve Strava cloud flags
        assertNull("gear_id must NOT be sent on duplicate to protect Strava equipment", duplicateUpdate["gear_id"])
        assertEquals("Felt fast", duplicateUpdate["description"])
        assertNull("trainer must NOT be sent on duplicate to protect Strava cloud flags", duplicateUpdate["trainer"])
        assertNull("commute must NOT be sent on duplicate to protect Strava cloud flags", duplicateUpdate["commute"])

        // Fresh upload (isDuplicate = false) MUST continue sending trainer and commute flags
        capturedStravaRequests.clear()
        val freshResult = uploader.doUpdate(exportInfo, isDuplicate = false)
        assertTrue("Fresh upload update must succeed", freshResult.success())
        val freshUpdate = capturedStravaRequests.last()
        assertEquals("true", freshUpdate["trainer"])
        assertEquals("true", freshUpdate["commute"])
    }

    @Test
    fun testIsDefaultStravaNameEvaluation() {
        // German standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Morgen"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Vormittag"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Mittag"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Nachmittag"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Abend"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt in der Nacht"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt nachts"))
        assertTrue(StravaUploader.isDefaultStravaName("Lauf am Abend"))
        assertTrue(StravaUploader.isDefaultStravaName("Wanderung am Morgen"))
        assertTrue(StravaUploader.isDefaultStravaName("Mittags-Radfahrt"))
        assertTrue(StravaUploader.isDefaultStravaName("Morgen-Lauf"))

        // German patterns with weather emojis
        assertTrue(StravaUploader.isDefaultStravaName("Lauf am Abend ⛅"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Nachmittag ☀️"))
        assertTrue(StravaUploader.isDefaultStravaName("Radfahrt am Morgen 🌧️"))

        // English standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Morning Ride"))
        assertTrue(StravaUploader.isDefaultStravaName("Afternoon Run"))
        assertTrue(StravaUploader.isDefaultStravaName("Evening Walk"))
        assertTrue(StravaUploader.isDefaultStravaName("Lunch Ride"))
        assertTrue(StravaUploader.isDefaultStravaName("Night Hike"))
        assertTrue(StravaUploader.isDefaultStravaName("Morning Swim"))
        assertTrue(StravaUploader.isDefaultStravaName("Morning Workout"))
        assertTrue(StravaUploader.isDefaultStravaName("Afternoon Weight Training"))
        assertTrue(StravaUploader.isDefaultStravaName("Morning Ride ⛅"))

        // French standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Sortie vélo le matin"))
        assertTrue(StravaUploader.isDefaultStravaName("Course à pied le soir"))
        assertTrue(StravaUploader.isDefaultStravaName("Sortie vélo le matin ⛅"))

        // Spanish standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Salida en bicicleta por la mañana"))
        assertTrue(StravaUploader.isDefaultStravaName("Salida en bici por la tarde"))
        assertTrue(StravaUploader.isDefaultStravaName("Carrera por la mañana"))
        assertTrue(StravaUploader.isDefaultStravaName("Paseo matutino"))
        assertTrue(StravaUploader.isDefaultStravaName("Salida en bici al mediodía ☀️"))
        assertTrue(StravaUploader.isDefaultStravaName("Entrenamiento nocturno"))

        // Italian standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Giro mattutino"))
        assertTrue(StravaUploader.isDefaultStravaName("Giro pomeridiano"))
        assertTrue(StravaUploader.isDefaultStravaName("Corsa serale"))
        assertTrue(StravaUploader.isDefaultStravaName("Camminata del mattino"))
        assertTrue(StravaUploader.isDefaultStravaName("Giro mattutino 🚴"))
        assertTrue(StravaUploader.isDefaultStravaName("Attività di mezzogiorno"))

        // Portuguese standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Pedalada matinal"))
        assertTrue(StravaUploader.isDefaultStravaName("Corrida à tarde"))
        assertTrue(StravaUploader.isDefaultStravaName("Caminhada de manhã"))
        assertTrue(StravaUploader.isDefaultStravaName("Pedalada matinal ☀️"))
        assertTrue(StravaUploader.isDefaultStravaName("Treino noturno"))

        // Dutch standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Ochtendrit"))
        assertTrue(StravaUploader.isDefaultStravaName("Middagloop"))
        assertTrue(StravaUploader.isDefaultStravaName("Avondwandeling"))
        assertTrue(StravaUploader.isDefaultStravaName("Lunchrit"))
        assertTrue(StravaUploader.isDefaultStravaName("Ochtendrit ⛅"))

        // Polish standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("Poranna jazda"))
        assertTrue(StravaUploader.isDefaultStravaName("Popołudniowy bieg"))
        assertTrue(StravaUploader.isDefaultStravaName("Wieczorny spacer"))
        assertTrue(StravaUploader.isDefaultStravaName("Nocna jazda"))
        assertTrue(StravaUploader.isDefaultStravaName("Poranna jazda ☀️"))

        // Japanese standard patterns
        assertTrue(StravaUploader.isDefaultStravaName("朝のサイクリング"))
        assertTrue(StravaUploader.isDefaultStravaName("午後のラン"))
        assertTrue(StravaUploader.isDefaultStravaName("夜のウォーク"))
        assertTrue(StravaUploader.isDefaultStravaName("朝のサイクリング ☀️"))

        // Custom titles must NOT be recognized as default
        assertFalse(StravaUploader.isDefaultStravaName("Sunday Club Ride"))
        assertFalse(StravaUploader.isDefaultStravaName("Schwarzwald Tour"))
        assertFalse(StravaUploader.isDefaultStravaName("Hausrunde"))
        assertFalse(StravaUploader.isDefaultStravaName("Hausrunde #3"))
        assertFalse(StravaUploader.isDefaultStravaName("Berlin Half Marathon"))
        assertFalse(StravaUploader.isDefaultStravaName("Radfahrt am Morgen mit Peter"))
        assertFalse(StravaUploader.isDefaultStravaName("Morning Ride with Friends"))
        assertFalse(StravaUploader.isDefaultStravaName("Cycling"))
        assertFalse(StravaUploader.isDefaultStravaName(""))
        assertFalse(StravaUploader.isDefaultStravaName(null))
    }

    @Test
    fun testDuplicateWithStravaDefaultNamePreservesLocalAppNameAndProtectsStrava() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Hausrunde #3", fileBaseName = fileBaseName)

        val stravaResponse = JSONObject().apply {
            put("id", 987654321L)
            put("name", "Radfahrt am Morgen")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(mockContext, stravaResponse) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Update must succeed", result.success())

        // 1. Verify Strava update form request does NOT contain "name" (protects Strava)
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // 2. Verify local SQLite WORKOUT_NAME was NOT updated because Strava name is default
        assertTrue(
            "SQLite must NOT update workout name when Strava title is default",
            capturedUpdatedValues.isEmpty() || !capturedUpdatedValues.first().containsKey(WorkoutSummaries.WORKOUT_NAME)
        )
    }

    @Test
    fun testDuplicateWithStravaDefaultNameAndEmojiPreservesLocalAppName() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Feierabendrunde", fileBaseName = fileBaseName)

        val stravaResponse = JSONObject().apply {
            put("id", 987654321L)
            put("name", "Lauf am Abend ⛅")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(mockContext, stravaResponse) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = true)

        assertTrue("Update must succeed", result.success())

        // 1. Verify Strava update form request does NOT contain "name"
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // 2. Verify local SQLite WORKOUT_NAME was NOT updated because Strava name is default
        assertTrue(
            "SQLite must NOT update workout name when Strava title is default with emoji",
            capturedUpdatedValues.isEmpty() || !capturedUpdatedValues.first().containsKey(WorkoutSummaries.WORKOUT_NAME)
        )
    }

    @Test
    fun testPreUploadDiscoveryFindsExistingActivityBypassesUploadAndEnrichesCustomName() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        var trackedActivityId: String? = null
        every { mockStravaUploadDbHelper.getActivityId(fileBaseName) } answers { trackedActivityId }
        every { mockStravaUploadDbHelper.updateAll(fileBaseName, any(), any(), any(), any()) } answers {
            trackedActivityId = secondArg()
        }

        val existingStravaJson = JSONObject().apply {
            put("id", 888123L)
            put("name", "Sunday Club Ride")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = existingStravaJson,
            mockExistingActivity = existingStravaJson
        ) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue("Export must succeed via pre-upload duplicate discovery", result.success())
        assertFalse("Must not request retry", result.shallRetry())
        assertEquals("888123", trackedActivityId)

        // Metadata update must NOT send name to Strava (protects Strava's title)
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // SQLite WORKOUT_NAME must be enriched with Strava's custom title
        assertTrue("SQLite must be updated with Strava name", capturedUpdatedValues.isNotEmpty())
        val updatedName = capturedUpdatedValues.first().getAsString(WorkoutSummaries.WORKOUT_NAME)
        assertEquals("Sunday Club Ride", updatedName)
    }

    @Test
    fun testPreUploadDiscoveryFindsDefaultTitlePreservesLocalName() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Hausrunde #3", fileBaseName = fileBaseName)

        var trackedActivityId: String? = null
        every { mockStravaUploadDbHelper.getActivityId(fileBaseName) } answers { trackedActivityId }
        every { mockStravaUploadDbHelper.updateAll(fileBaseName, any(), any(), any(), any()) } answers {
            trackedActivityId = secondArg()
        }

        val existingStravaJson = JSONObject().apply {
            put("id", 777666L)
            put("name", "Radfahrt am Morgen")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = existingStravaJson,
            mockExistingActivity = existingStravaJson
        ) { requestMap ->
            capturedStravaRequests.add(requestMap)
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue("Export must succeed via pre-upload duplicate discovery", result.success())
        assertEquals("777666", trackedActivityId)

        // Metadata update must NOT send name to Strava
        val metadataUpdate = capturedStravaRequests.last()
        assertFalse("Duplicate update must NOT send name to Strava", metadataUpdate.containsKey("name"))

        // SQLite WORKOUT_NAME must NOT be overwritten when Strava name is default
        assertTrue(
            "SQLite must NOT update workout name when Strava title is default",
            capturedUpdatedValues.isEmpty() || !capturedUpdatedValues.first().containsKey(WorkoutSummaries.WORKOUT_NAME)
        )
    }

    @Test
    fun testParseTimeToEpochSecondsFormats() {
        val uploader = TestableStravaUploader(mockContext, null)

        // Test ISO 8601 string from Strava start_date
        val isoEpoch = uploader.parseTimeToEpochSeconds("2024-05-12T10:15:30Z")
        assertNotNull("ISO format must parse", isoEpoch)
        assertEquals(1715508930L, isoEpoch)

        // Test SQLite format from WorkoutSummaries.TIME_START
        val sqliteEpoch = uploader.parseTimeToEpochSeconds("2024-05-12 10:15:30")
        assertNotNull("SQLite format must parse", sqliteEpoch)
        assertEquals(1715508930L, sqliteEpoch)

        // Invalid format
        assertNull(uploader.parseTimeToEpochSeconds("invalid-date-string"))
    }

    @Test
    fun testFindExistingStravaActivityMatchesClosestWithinWindow() {
        val targetEpoch = 1715508930L // 2024-05-12T10:15:30Z

        val actFar = JSONObject().apply {
            put("id", 111L)
            put("name", "Far Activity")
            put("start_date", "2024-05-12T10:18:00Z") // +150s
        }
        val actClose = JSONObject().apply {
            put("id", 222L)
            put("name", "Close Activity")
            put("start_date", "2024-05-12T10:15:45Z") // +15s
        }

        val jsonArray = JSONArray().apply {
            put(actFar)
            put(actClose)
        }

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = jsonArray
        )

        val matched = uploader.findExistingStravaActivity(targetEpoch)
        assertNotNull("Must match activity within window", matched)
        assertEquals(222L, matched!!.optLong("id"))
        assertEquals("Close Activity", matched.optString("name"))
    }

    @Test
    fun testFindExistingStravaActivityReturnsNullWhenNoActivities() {
        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = JSONArray()
        )

        val matched = uploader.findExistingStravaActivity(1715508930L)
        assertNull("Empty array must return null", matched)
    }

    @Test
    fun testFindExistingStravaActivityReturnsNullWhenHttpError() {
        val uploader = object : TestableStravaUploader(mockContext, null) {
            override fun getStravaJsonArray(url: String): JSONArray? = null
        }

        val matched = uploader.findExistingStravaActivity(1715508930L)
        assertNull("HTTP failure must return null", matched)
    }

    @Test
    fun testStaleLocalActivityIdFallsThroughToPreUploadDiscovery() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        var trackedActivityId: String? = "stale_deleted_id_999"
        var deletedFileBaseName: String? = null

        every { mockStravaUploadDbHelper.getActivityId(fileBaseName) } answers { trackedActivityId }
        every { mockStravaUploadDbHelper.deleteWorkout(fileBaseName) } answers {
            deletedFileBaseName = firstArg()
            trackedActivityId = null
            1
        }
        every { mockStravaUploadDbHelper.updateAll(fileBaseName, any(), any(), any(), any()) } answers {
            trackedActivityId = secondArg()
        }

        val authenticStravaJson = JSONObject().apply {
            put("id", 9320041623L)
            put("name", "#bike2home #2023 #15 ☀️")
            put("type", "Ride")
            put("sport_type", "Ride")
        }

        val uploader = object : TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = authenticStravaJson,
            mockExistingActivity = authenticStravaJson
        ) {
            override fun getStravaActivityResult(stravaActivityId: String): StravaApiResult<JSONObject> {
                // If asked for the stale activity ID, Strava returns confirmed HTTP 404
                if (stravaActivityId == "stale_deleted_id_999") {
                    return StravaApiResult.NotFound("Strava resource not found (404)")
                }
                return StravaApiResult.Success(authenticStravaJson)
            }
        }

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue("Export must succeed by recovering from stale activity ID", result.success())
        assertEquals("Stale workout entry must be deleted from StravaUpload.db", fileBaseName, deletedFileBaseName)
        assertEquals("Authentic Strava activity ID must be tracked", "9320041623", trackedActivityId)

        // SQLite WORKOUT_NAME must be updated with authentic Strava title
        assertTrue("SQLite must be updated with authentic Strava name", capturedUpdatedValues.isNotEmpty())
        val updatedName = capturedUpdatedValues.first().getAsString(WorkoutSummaries.WORKOUT_NAME)
        assertEquals("#bike2home #2023 #15 ☀️", updatedName)
    }

    @Test
    fun testDuplicateReconciliationEnrichesKnownLocalEquipment() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val duplicateStravaJson = JSONObject().apply {
            put("id", 123456789L)
            put("name", "Sunday Club Ride")
            put("sport_type", "Ride")
            put("gear_id", "b888999")
        }

        every { mockEquipmentDbHelper.getIdFromStravaId("b888999") } returns 42L

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = duplicateStravaJson,
            mockExistingActivity = duplicateStravaJson,
            onRequestCaptured = { capturedStravaRequests.add(it) }
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue(result.success())
        assertTrue("SQLite must be updated", capturedUpdatedValues.isNotEmpty())
        val cv = capturedUpdatedValues.first()
        assertEquals(42L, cv.getAsLong(WorkoutSummaries.EQUIPMENT_ID))

        // Verify Strava cloud metadata was not overwritten
        assertTrue(capturedStravaRequests.none { it.containsKey("gear_id") })
        assertTrue(capturedStravaRequests.none { it.containsKey("sport_type") })
    }

    @Test
    fun testDuplicateReconciliationFetchesAndEnrichesMissingRetiredGear() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val duplicateStravaJson = JSONObject().apply {
            put("id", 123456789L)
            put("name", "Old Epic Tour")
            put("sport_type", "Ride")
            put("gear_id", "b_retired_123")
        }

        val detailedRetiredGear = JSONObject().apply {
            put("id", "b_retired_123")
            put("name", "My First MTB")
            put("frame_type", 1)
            put("retired", true)
        }

        every { mockEquipmentDbHelper.getIdFromStravaId("b_retired_123") } returns -1L
        every {
            mockEquipmentDbHelper.addOrUpdateStravaGear("b_retired_123", "My First MTB", 1, "BIKE", true)
        } returns 77L

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = duplicateStravaJson,
            mockExistingActivity = duplicateStravaJson,
            mockGearResponse = { gearId -> if (gearId == "b_retired_123") detailedRetiredGear else null }
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue(result.success())
        assertTrue("SQLite must be updated", capturedUpdatedValues.isNotEmpty())
        val cv = capturedUpdatedValues.first()
        assertEquals(77L, cv.getAsLong(WorkoutSummaries.EQUIPMENT_ID))
    }

    @Test
    fun testDuplicateReconciliationEnrichesDetailedSportType() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val duplicateStravaJson = JSONObject().apply {
            put("id", 123456789L)
            put("name", "Mountain Peak Trail")
            put("sport_type", "MountainBikeRide")
        }

        every { mockSportTypeDb.getSportTypeIdFromStravaName("MountainBikeRide") } returns 8L

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = duplicateStravaJson,
            mockExistingActivity = duplicateStravaJson,
            onRequestCaptured = { capturedStravaRequests.add(it) }
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doExport(exportInfo)

        assertTrue(result.success())
        assertTrue("SQLite must be updated", capturedUpdatedValues.isNotEmpty())
        val cv = capturedUpdatedValues.first()
        assertEquals(8L, cv.getAsLong(WorkoutSummaries.SPORT_ID))

        // Ensure cloud sport_type was NOT sent to overwrite Strava
        assertTrue(capturedStravaRequests.none { it.containsKey("sport_type") })
    }

    @Test
    fun testFreshUploadSendsSportTypeAndGear() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Morning Fresh Ride", fileBaseName = fileBaseName)

        val freshUploadRequests = mutableListOf<Map<String, String>>()

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = JSONObject().apply {
                put("id", 999111L)
                put("sport_type", "Ride")
            },
            onRequestCaptured = { freshUploadRequests.add(it) }
        )

        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val result = uploader.doUpdate(exportInfo, isDuplicate = false)

        assertTrue(result.success())
        // Fresh upload sends sport type and gearId to Strava
        assertTrue(freshUploadRequests.any { it.containsKey("sport_type") || it.containsKey("gear_id") })
    }

    @Test
    fun testProcessSegmentEfforts_updatesPrWhenRankIs1() {
        val uploader = TestableStravaUploader(mockContext, null)
        val activityJson = JSONObject().apply {
            put("id", 888L)
            put("segment_efforts", JSONArray().apply {
                put(JSONObject().apply {
                    put("segment_id", 1001L)
                    put("elapsed_time", 95)
                    put("pr_rank", 1)
                })
                put(JSONObject().apply {
                    put("segment_id", 1002L)
                    put("elapsed_time", 140)
                    put("pr_rank", 2) // not a PR
                })
                put(JSONObject().apply {
                    put("segment_id", 1003L)
                    put("elapsed_time", 60)
                    put("kom_rank", 1) // KOM is also rank 1
                })
            })
        }

        uploader.processSegmentEffortsForPrs(activityJson)

        assertEquals(2, capturedSegmentPrUpdates.size)
        assertEquals(1001L to 95, capturedSegmentPrUpdates[0])
        assertEquals(1003L to 60, capturedSegmentPrUpdates[1])
        io.mockk.verify(exactly = 1) { mockSegmentsRepository.updateSegmentPr(1001L, 95) }
        io.mockk.verify(exactly = 1) { mockSegmentsRepository.updateSegmentPr(1003L, 60) }
        io.mockk.verify(exactly = 0) { mockSegmentsRepository.updateSegmentPr(1002L, any()) }
    }

    @Test
    fun testProcessSegmentEfforts_updatesPrWhenAchievementsArrayContainsPrRank1() {
        val uploader = TestableStravaUploader(mockContext, null)
        val activityJson = JSONObject().apply {
            put("id", 888L)
            put("segment_efforts", JSONArray().apply {
                put(JSONObject().apply {
                    put("segment", JSONObject().apply { put("id", 2002L) })
                    put("elapsed_time", 125)
                    put("achievements", JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "pr")
                            put("rank", 1)
                        })
                    })
                })
            })
        }

        uploader.processSegmentEffortsForPrs(activityJson)

        assertEquals(1, capturedSegmentPrUpdates.size)
        assertEquals(2002L to 125, capturedSegmentPrUpdates[0])
        io.mockk.verify(exactly = 1) { mockSegmentsRepository.updateSegmentPr(2002L, 125) }
    }

    @Test
    fun testProcessSegmentEfforts_doesNotUpdateRepoWhenDbReturnsFalse() {
        every { mockSegmentsDbManager.updateSegmentPrTime(any(), any()) } returns false

        val uploader = TestableStravaUploader(mockContext, null)
        val activityJson = JSONObject().apply {
            put("id", 888L)
            put("segment_efforts", JSONArray().apply {
                put(JSONObject().apply {
                    put("segment_id", 3003L)
                    put("elapsed_time", 200)
                    put("pr_rank", 1)
                })
            })
        }

        uploader.processSegmentEffortsForPrs(activityJson)

        io.mockk.verify(exactly = 1) { mockSegmentsDbManager.updateSegmentPrTime(3003L, 200) }
        io.mockk.verify(exactly = 0) { mockSegmentsRepository.updateSegmentPr(any(), any()) }
    }

    /**
     * TST-EXP-018.3: Activities with unparseable start_date are skipped and never matched.
     */
    @Test
    fun testFindExistingStravaActivity_skipsUnparseableDate() {
        val targetEpoch = 1715508930L // 2024-05-12T10:15:30Z
        val actCorrupted = JSONObject().apply {
            put("id", 123L)
            put("name", "Corrupted Date Activity")
            put("start_date", "not-a-valid-date-format")
        }
        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = JSONArray().apply { put(actCorrupted) }
        )

        val matched = uploader.findExistingStravaActivity(targetEpoch)
        assertNull("Activity with unparseable start_date must be skipped and not matched", matched)
    }

    /**
     * TST-EXP-018.3: False-start candidate (e.g. 2 min vs 2 hr) is rejected by duration tolerance guard.
     */
    @Test
    fun testFindExistingStravaActivity_rejectsFalseStartDurationMismatch() {
        val targetEpoch = 1715508930L // 2024-05-12T10:15:30Z
        val localDuration = 7200L // 2-hour workout

        // False start: 2-minute activity (120s) recorded at nearly the same start time
        val actFalseStart = JSONObject().apply {
            put("id", 456L)
            put("name", "Quick abort")
            put("start_date", "2024-05-12T10:15:45Z") // +15s
            put("type", "Ride")
            put("sport_type", "Ride")
            put("elapsed_time", 120L)
        }
        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = JSONArray().apply { put(actFalseStart) }
        )

        val matched = uploader.findExistingStravaActivity(
            startEpochSeconds = targetEpoch,
            bSportType = BSportType.BIKE,
            durationSeconds = localDuration
        )
        assertNull("False start candidate (120s vs 7200s) must be rejected", matched)
    }

    /**
     * TST-EXP-018.3: Cross-sport candidate (Run vs local BIKE) is rejected by sport compatibility guard.
     */
    @Test
    fun testFindExistingStravaActivity_rejectsCrossSportMismatch() {
        val targetEpoch = 1715508930L
        val actRun = JSONObject().apply {
            put("id", 789L)
            put("name", "Morning Run")
            put("start_date", "2024-05-12T10:15:35Z")
            put("type", "Run")
            put("sport_type", "Run")
            put("elapsed_time", 3600L)
        }
        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = JSONArray().apply { put(actRun) }
        )

        val matched = uploader.findExistingStravaActivity(
            startEpochSeconds = targetEpoch,
            bSportType = BSportType.BIKE,
            durationSeconds = 3600L
        )
        assertNull("Cross-sport candidate (Run vs local BIKE) must be rejected", matched)
    }

    /**
     * TST-EXP-018.3: Multi-candidate evaluation skips corrupted dates, false starts, and sport mismatches,
     * matching the genuine compatible activity.
     */
    @Test
    fun testFindExistingStravaActivity_filtersAllCandidatesAndMatchesCompatible() {
        val targetEpoch = 1715508930L
        val localDuration = 7200L // 2 hours

        // Candidate 1: 120s false-start BIKE -> rejected due to duration
        val cand1 = JSONObject().apply {
            put("id", 101L)
            put("name", "False start")
            put("start_date", "2024-05-12T10:15:35Z")
            put("type", "Ride")
            put("elapsed_time", 120L)
        }
        // Candidate 2: 7200s RUN -> rejected due to sport
        val cand2 = JSONObject().apply {
            put("id", 102L)
            put("name", "Run at same time")
            put("start_date", "2024-05-12T10:15:35Z")
            put("type", "Run")
            put("elapsed_time", 7200L)
        }
        // Candidate 3: unparseable date -> rejected
        val cand3 = JSONObject().apply {
            put("id", 103L)
            put("name", "Corrupt date")
            put("start_date", "invalid_date")
            put("type", "Ride")
            put("elapsed_time", 7100L)
        }
        // Candidate 4: 7100s BIKE -> matching!
        val cand4 = JSONObject().apply {
            put("id", 104L)
            put("name", "Target Ride")
            put("start_date", "2024-05-12T10:16:00Z") // +30s
            put("type", "Ride")
            put("sport_type", "GravelRide")
            put("elapsed_time", 7100L)
        }

        val jsonArray = JSONArray().apply {
            put(cand1)
            put(cand2)
            put(cand3)
            put(cand4)
        }

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = jsonArray
        )

        val matched = uploader.findExistingStravaActivity(
            startEpochSeconds = targetEpoch,
            bSportType = BSportType.BIKE,
            durationSeconds = localDuration
        )
        assertNotNull("Must match compatible candidate 4", matched)
        assertEquals(104L, matched!!.optLong("id"))
        assertEquals("Target Ride", matched.optString("name"))
    }

    /**
     * TST-EXP-018.3: findExistingStravaActivityForWorkout queries metadata from database
     * and filters correctly.
     */
    @Test
    fun testFindExistingStravaActivityForWorkout_queriesMetadataFromDatabase() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = "Morning Ride", fileBaseName = fileBaseName)

        val colSport = 8
        val colTotalTime = 9
        val mockCursor = mockSqlDb.query(WorkoutSummaries.TABLE, null, null, null, null, null, null)
        every { mockCursor.getColumnIndex(WorkoutSummaries.B_SPORT) } returns colSport
        every { mockCursor.getString(colSport) } returns "BIKE"
        every { mockCursor.isNull(colSport) } returns false

        every { mockCursor.getColumnIndex(WorkoutSummaries.TIME_TOTAL_s) } returns colTotalTime
        every { mockCursor.getLong(colTotalTime) } returns 7200L
        every { mockCursor.isNull(colTotalTime) } returns false

        val candBike = JSONObject().apply {
            put("id", 999L)
            put("name", "Existing Strava Ride")
            put("start_date", "2024-05-12T10:15:30Z")
            put("type", "Ride")
            put("sport_type", "Ride")
            put("elapsed_time", 7200L)
        }

        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = null,
            mockExistingActivitiesArray = JSONArray().apply { put(candBike) }
        )

        val matched = uploader.findExistingStravaActivityForWorkout(fileBaseName)
        assertNotNull("Must match activity using queried DB metadata", matched)
        assertEquals(999L, matched!!.optLong("id"))
    }

    @Test
    @Tst("TST-EXP-055.3")
    fun testDuplicateDiscoveryAndUploadErrorPersistMinimizedV2JsonOnly() {
        val fileBaseName = "2024-05-12_10-15-30"
        setupMockCursor(workoutName = fileBaseName, fileBaseName = fileBaseName)

        val capturedStoredJson = mutableListOf<String?>()
        var trackedActivityId: String? = null
        every { mockStravaUploadDbHelper.getActivityId(fileBaseName) } answers { trackedActivityId }
        every { mockStravaUploadDbHelper.updateAll(fileBaseName, any(), any(), any(), any()) } answers {
            trackedActivityId = thirdArg()
            capturedStoredJson.add(arg<String?>(4))
        }

        // 1. Pre-upload discovery with raw third-party social/profile fields must persist minimized v2 JSON
        val rawStravaSummary = JSONObject().apply {
            put("id", 888123L)
            put("name", "Club Ride")
            put("type", "Ride")
            put("sport_type", "Ride")
            put("kudos_count", 42)
            put("athlete", JSONObject().apply { put("firstname", "Private") })
        }
        val uploader = TestableStravaUploader(
            context = mockContext,
            stravaActivityResponse = rawStravaSummary,
            mockExistingActivity = rawStravaSummary
        )
        val exportInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val preUploadResult = uploader.doExport(exportInfo)
        assertTrue(preUploadResult.success())
        val preUploadPersisted = capturedStoredJson.last()
        assertNotNull(preUploadPersisted)
        val preUploadJson = JSONObject(preUploadPersisted!!)
        assertEquals(2, preUploadJson.getInt("v"))
        assertEquals(888123L, preUploadJson.getLong("id"))
        assertFalse("Minimized JSON must discard kudos_count", preUploadJson.has("kudos_count"))
        assertFalse("Minimized JSON must discard athlete profile", preUploadJson.has("athlete"))

        // 2. Upload-error duplicate detection must persist minimized v2 JSON with true activityId (not uploadId or error blob)
        capturedStoredJson.clear()
        val uploadDupResponse = JSONObject().apply {
            put("id", "upload_999")
            put("error", "activity.fit duplicate of activity 119487747")
        }
        val dupResult = uploader.checkAndUpdateDuplicate(exportInfo, uploadDupResponse)
        assertNotNull(dupResult)
        assertTrue(dupResult!!.success())
        val dupPersisted = capturedStoredJson.last()
        assertNotNull(dupPersisted)
        val dupJson = JSONObject(dupPersisted!!)
        assertEquals(2, dupJson.getInt("v"))
        assertEquals(119487747L, dupJson.getLong("id"))
        assertFalse("Must not persist raw error text", dupJson.has("error"))
    }
}

