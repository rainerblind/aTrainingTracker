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

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.util.safeEnumValueOfOrNull
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoManager
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.StravaUploadPersistencePort
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutSummaryUpdateData
import com.atrainingtracker.trainingtracker.util.RadarTrafficSummaryFormatter
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaActivity
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaActivityParser
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaPhotoPreferences
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.toJson
import com.atrainingtracker.trainingtracker.segments.SegmentsRepository
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

open class StravaUploader @JvmOverloads constructor(
    context: Context,
    internal var client: OkHttpClient = AppHttpClient.shared
) : BaseExporter(context) {

    internal var sleepStrategy: (Long) -> Unit = { millis ->
        try {
            Thread.sleep(millis)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.w(TAG, "sleepStrategy interrupted during backoff sleep; thread interrupt flag restored", e)
        }
    }

    private fun isExportCancelledOrInterrupted(): Boolean {
        return isCancelled() || Thread.currentThread().isInterrupted
    }

    companion object {
        private const val TAG = "StravaUploader"
        private val DEBUG = com.atrainingtracker.BuildConfig.DEBUG

        private const val URL_STRAVA_UPLOAD = "https://www.strava.com/api/v3/uploads"
        private const val URL_STRAVA_ACTIVITY = "https://www.strava.com/api/v3/activities/"
        private const val URL_STRAVA_ATHLETE_ACTIVITIES = "https://www.strava.com/api/v3/athlete/activities"
        private const val URL_STRAVA_GEAR = "https://www.strava.com/api/v3/gear/"

        private const val MAX_REQUESTS = 10
        private const val INITIAL_WAITING_TIME = 1000L // 1 seconds
        private const val INCREASE_WAITING_TIME_MULT = 1.4

        // JSON / Form Keys
        private const val ID = "id"
        private const val ACTIVITY_ID = "activity_id"
        private const val ERROR = "error"
        private const val STATUS = "status"
        private const val DATA_TYPE = "data_type"
        private const val FIT = "fit"
        private const val TCX = "tcx"
        private const val LEGACY_TCX_EXTENSION = ".tcx"
        private const val FILE = "file"

        // Update fields
        private const val NAME = "name"
        private const val TYPE = "type"
        private const val SPORT_TYPE = "sport_type"

        // Strava Status messages
        private const val STATUS_PROCESSING = "Your activity is still being processed."
        private const val STATUS_DELETED = "The created activity has been deleted."
        private const val STATUS_ERROR = "There was an error processing your activity."
        private const val STATUS_READY = "Your activity is ready."

        /**
         * Determines whether a given Strava activity name corresponds to an auto-generated
         * localized default title across all supported languages (German, English, French,
         * Spanish, Italian, Portuguese, Dutch, Polish, Japanese).
         *
         * @param name The activity name returned from Strava.
         * @return True if the name matches a known Strava auto-generated default template, false if custom.
         */
        fun isDefaultStravaName(name: String?): Boolean = StravaApiHttpSupport.isDefaultStravaName(name)
    }

    /**
     * Resolves the upload payload file for [exportInfo]. Prefers the primary `.fit` file
     * (`exportInfo.shortPath`) when present and non-empty, falling back to an existing non-empty
     * legacy `Strava/<fileBaseName>.tcx` file for pre-upgrade offline queues (REQ-EXP-051.4).
     */
    internal fun resolveUploadFile(exportInfo: ExportInfo, baseDir: File = getBaseDirFile(mContext)): File {
        val primaryFile = File(baseDir, exportInfo.shortPath)
        if (primaryFile.exists() && primaryFile.length() > 0L) {
            return primaryFile
        }
        if (exportInfo.fileFormat == FileFormat.STRAVA) {
            val legacyTcx = File(
                baseDir,
                "${exportInfo.fileFormat.dirName}${File.separator}${exportInfo.fileBaseName}$LEGACY_TCX_EXTENSION"
            )
            if (legacyTcx.exists() && legacyTcx.length() > 0L) {
                Log.i(TAG, "Using legacy queued TCX file for Strava upload: ${legacyTcx.name}")
                return legacyTcx
            }
        }
        return primaryFile
    }

    internal fun resolveDataType(file: File): String {
        return if (file.name.endsWith(LEGACY_TCX_EXTENSION, ignoreCase = true)) TCX else FIT
    }

    override fun doExport(exportInfo: ExportInfo): ExportResult {
        Log.i(TAG, "doExport: fileBaseName=${exportInfo.fileBaseName}, shortPath=${exportInfo.shortPath}")

        if (isExportCancelledOrInterrupted()) {
            Log.i(TAG, "doExport cancelled before start for ${exportInfo.fileBaseName}")
            return ExportResult(false, false, "Export cancelled")
        }

        val file = resolveUploadFile(exportInfo)
        val accessToken = StravaHelper.getRefreshedAccessToken()

        if (accessToken.isNullOrBlank()) {
            Log.e(TAG, "doExport failed: Strava access token is missing or refresh failed.")
            return ExportResult(false, false, "Could not refresh Strava Access Token. Please log in again.")
        }
        Log.i(TAG, "Strava access token verified.")

        // ATT-1105 / REQ-EXP-008 / REQ-EXP-055.1: Check if activity is already recorded in local Strava DB
        val exportStatusRepo = StravaUploadPersistencePort.resolve(mContext)
        val existingDbActivityId = exportStatusRepo.getStravaActivityId(exportInfo.fileBaseName)
        if (!existingDbActivityId.isNullOrEmpty()) {
            Log.i(TAG, "Activity already tracked locally as Strava ID $existingDbActivityId. Testing update.")
            val updateOutcome = doUpdateWithOutcome(exportInfo, isDuplicate = true)
            if (updateOutcome.exportResult.success()) {
                Log.i(TAG, "Local Strava activity $existingDbActivityId updated successfully.")
                return updateOutcome.exportResult
            }
            if (!updateOutcome.isConfirmedNotFound) {
                val reason = updateOutcome.exportResult.answer()
                Log.w(TAG, "Local Strava $existingDbActivityId update failed without 404 ($reason); preserving.")
                return updateOutcome.exportResult
            }
            // Only confirmed HTTP 404 clears the stale local activityId and falls through to recovery.
            val notFoundReason = updateOutcome.exportResult.answer()
            Log.w(TAG, "Local Strava $existingDbActivityId returned 404 ($notFoundReason); clearing stale record.")
            exportStatusRepo.deleteStravaWorkout(exportInfo.fileBaseName)
        }

        if (isExportCancelledOrInterrupted()) {
            Log.i(TAG, "doExport cancelled before duplicate discovery for ${exportInfo.fileBaseName}")
            return ExportResult(false, false, "Export cancelled")
        }

        // ATT-1105 / REQ-EXP-008: Pre-upload duplicate discovery
        // Query Strava to see if an activity already exists around the workout's start time.
        val existingStravaActivity = findExistingStravaActivityForWorkout(exportInfo.fileBaseName)
        if (existingStravaActivity != null) {
            val activityId = existingStravaActivity.optString(ID).ifBlank { existingStravaActivity.optString("id") }
            if (activityId.isNotBlank()) {
                Log.i(TAG, "Found pre-existing Strava activity $activityId ('${existingStravaActivity.optString(NAME)}') for ${exportInfo.fileBaseName}. Bypassing file upload.")
                val minimizedActivity = StravaActivityParser.minimize(existingStravaActivity)
                exportStatusRepo.updateStravaAll(
                    exportInfo.fileBaseName,
                    activityId,
                    activityId,
                    "Pre-existing activity found on Strava",
                    minimizedActivity
                )
                return doUpdate(exportInfo, isDuplicate = true)
            }
        }

        return uploadToStrava(exportInfo, file, accessToken)
    }

    internal open fun uploadToStrava(exportInfo: ExportInfo, file: File, accessToken: String): ExportResult {
        if (isExportCancelledOrInterrupted()) {
            Log.i(TAG, "uploadToStrava cancelled before upload for ${exportInfo.fileBaseName}")
            return ExportResult(false, false, "Export cancelled")
        }
        if (!file.exists() || file.length() == 0L) {
            Log.e(TAG, "File to upload does not exist or is empty: ${file.absolutePath} (exists=${file.exists()}, length=${file.length()})")
            return ExportResult(false, false, "File to upload does not exist or is empty: ${file.name}")
        }

        val dataType = resolveDataType(file)
        Log.i(TAG, "Starting to upload to Strava: ${file.name} (${file.length()} bytes, data_type=$dataType)")

        // 1. Build Multipart Request
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.Companion.FORM)
            .addFormDataPart(DATA_TYPE, dataType)
            .addFormDataPart(
                FILE,
                file.name,
                file.asRequestBody("application/octet-stream".toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url(URL_STRAVA_UPLOAD)
            .addHeader("Authorization", "Bearer $accessToken")
            .post(requestBody)
            .build()

        // 2. Execute Request
        val (responseBody, responseCode, rateLimitHeaders) = try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: ""
                val limit = response.header("X-RateLimit-Limit")
                val usage = response.header("X-RateLimit-Usage")
                val rateLimitInfo = if (limit != null || usage != null) "limit=$limit, usage=$usage" else null
                Triple(bodyStr, response.code, rateLimitInfo)
            }
        } catch (e: IOException) {
            Log.e(TAG, "Network error uploading to Strava: ${e.message}", e)
            return ExportResult(false, true, "Network error: ${e.message}")  // a network error -> retry
        }

        if (DEBUG) Log.d(TAG, "uploadToStrava completed: responseCode=$responseCode")

        // 3. Handle Errors & HTTP Status Code Classification (REQ-EXP-021, ATT-4012)
        if (responseCode == 429) {
            Log.w(TAG, "Rate limit exceeded from Strava (429): $rateLimitHeaders")
            return ExportResult(false, true, "Strava rate limit exceeded (429)" + (rateLimitHeaders?.let { " [$it]" } ?: ""))
        }

        if (responseCode in 500..599) {
            Log.w(TAG, "Strava server error ($responseCode): $responseBody")
            return ExportResult(false, true, "Strava server error ($responseCode)")
        }

        if (responseBody.isEmpty()) {
            return ExportResult(false, false, "no response from Strava")  // empty body -> do not retry
        }

        if (responseCode != 201 && responseCode != 200) {
            Log.w(TAG, "Bad response code from Strava: $responseCode")
            return ExportResult(false, false, "API Error ($responseCode): $responseBody")  // client error -> do not retry
        }

        // 4. Handle Success (Initial Upload)
        Log.i(TAG, "Successfully uploaded to STRAVA, checking result")

        val uploadResponseJson = JSONObject(responseBody)

        val initialDuplicate = checkAndUpdateDuplicate(exportInfo, uploadResponseJson)
        if (initialDuplicate != null) {
            return initialDuplicate
        }

        if (uploadResponseJson.has(ERROR) && !uploadResponseJson.isNull(ERROR) && uploadResponseJson.getString(ERROR) != "null") {
            return ExportResult(false, false, uploadResponseJson.getString(ERROR))  // probably something strange -> do not retry
        } else if (uploadResponseJson.has(ID)) {
            val uploadId = uploadResponseJson.getString(ID)
            val exportStatusRepo = StravaUploadPersistencePort.resolve(mContext)

            exportStatusRepo.updateStravaUploadId(exportInfo.fileBaseName, uploadId)
            exportStatusRepo.updateStravaStatus(exportInfo.fileBaseName, "Uploaded to STRAVA, checking result")

            // 5. Poll for processing status (REQ-EXP-021 / REQ-EXP-055.2: fault-tolerant & cancellable polling)
            var exportResult: ExportResult? = null
            var waitingTime = INITIAL_WAITING_TIME

            for (attempt in 1..MAX_REQUESTS) {
                if (exportResult != null) break
                if (isExportCancelledOrInterrupted()) {
                    Log.i(TAG, "Upload polling cancelled before sleep on attempt $attempt for uploadId=$uploadId")
                    return ExportResult(false, false, "Export cancelled")
                }
                sleepStrategy(waitingTime)
                waitingTime = (waitingTime * INCREASE_WAITING_TIME_MULT).toLong()
                if (isExportCancelledOrInterrupted()) {
                    Log.i(TAG, "Upload polling interrupted after sleep on attempt $attempt for $uploadId")
                    return ExportResult(false, false, "Export cancelled")
                }

                val uploadStatusJsonAnswer = when (val statusResult = getStravaUploadStatusResult(uploadId)) {
                    is StravaApiResult.Success -> statusResult.data
                    is StravaApiResult.Cancelled -> return ExportResult(false, false, statusResult.message)
                    is StravaApiResult.AuthError -> return ExportResult(false, false, statusResult.message)
                    is StravaApiResult.NotFound -> return ExportResult(false, false, statusResult.message)
                    is StravaApiResult.ClientError -> return ExportResult(false, false, statusResult.message)
                    is StravaApiResult.TransientError -> {
                        Log.w(TAG, "Attempt $attempt transient error for $uploadId (${statusResult.message})")
                        continue
                    }
                }

                // Check for duplicate response across error or status fields first
                val duplicateResult = checkAndUpdateDuplicate(exportInfo, uploadStatusJsonAnswer)
                if (duplicateResult != null) {
                    Log.i(TAG, "Duplicate detected during polling for uploadId=$uploadId")
                    exportResult = duplicateResult
                    break
                }

                if (uploadStatusJsonAnswer.has(ERROR) && !uploadStatusJsonAnswer.isNull(ERROR) && uploadStatusJsonAnswer.getString(ERROR) != "null") {
                    val err = uploadStatusJsonAnswer.getString(ERROR)
                    Log.w(TAG, "Strava reported error during upload $uploadId: $err")
                    exportResult = ExportResult(false, false, err) // terminal error -> do not retry
                } else if (uploadStatusJsonAnswer.has(STATUS)) {
                    val status = uploadStatusJsonAnswer.getString(STATUS)
                    Log.i(TAG, "Polling attempt $attempt for uploadId=$uploadId: status='$status'")

                    // when the upload was successful, update status in DB
                    exportStatusRepo.updateStravaStatus(exportInfo.fileBaseName, status)

                    when (status) {
                        STATUS_PROCESSING -> { /* continue waiting */ }
                        STATUS_DELETED -> {
                            Log.w(TAG, "Strava activity deleted during processing for uploadId=$uploadId")
                            exportResult = ExportResult(false, false, STATUS_DELETED)
                        }
                        STATUS_ERROR -> {
                            val err = uploadStatusJsonAnswer.optString(ERROR, "Unknown Error")
                            Log.w(TAG, "Strava activity error for uploadId=$uploadId: $err")
                            exportResult = ExportResult(false, false, err)
                        }
                        STATUS_READY -> {
                            val activityId = uploadStatusJsonAnswer.optString(ACTIVITY_ID)
                            Log.i(TAG, "Strava activity is ready! uploadId=$uploadId, activityId=$activityId")
                            if (!activityId.isNullOrEmpty()) {
                                exportStatusRepo.updateStravaActivityId(exportInfo.fileBaseName, activityId)
                                exportResult = doUpdate(exportInfo, isDuplicate = false)
                            } else {
                                Log.e(TAG, "Status ready but no activity_id?")
                                exportResult = ExportResult(true, false, "Status ready but no activity_id?")  // success -> no need for retry
                            }
                        }
                    }
                }
            }
            return exportResult ?: ExportResult(false, true, "Timeout waiting for Strava processing")  // timeout -> retry
        }
        return ExportResult(false, false, "Unknown response format from Strava")  // do not retry
    }

    internal open fun checkAndUpdateDuplicate(exportInfo: ExportInfo, stravaJson: JSONObject): ExportResult? {
        // Handles variants like:
        // 1. "duplicate of <a href='\/activities\/16877339482"
        // 2. "duplicate of activity 119487747"
        // 3. "activity.tcx duplicate of 119487747"
        // Whether returned in 'error' or 'status' fields.

        val errorMsg = if (stravaJson.has(ERROR) && !stravaJson.isNull(ERROR)) stravaJson.optString(ERROR) else ""
        val statusMsg = if (stravaJson.has(STATUS) && !stravaJson.isNull(STATUS)) stravaJson.optString(STATUS) else ""
        val combinedText = "$errorMsg $statusMsg"

        val regex = "duplicate of.*?(\\d+)".toRegex(RegexOption.IGNORE_CASE)
        val matchResult = regex.find(combinedText)

        if (matchResult != null) {
            // groupValues[1] contains the ID from the (\d+) capture group
            val activityId = matchResult.groupValues[1]
            val id = stravaJson.optString(ID)
            val errorOrStatus = if (errorMsg.isNotBlank() && errorMsg != "null") errorMsg else statusMsg

            Log.i(TAG, "checkAndUpdateDuplicate: Found duplicate of activityId=$activityId, combinedText='$combinedText'")

            val minimizedDuplicate = activityId.toLongOrNull()?.let { StravaActivity(id = it).toJson(version = 2) }
            StravaUploadPersistencePort.resolve(mContext).updateStravaAll(
                exportInfo.fileBaseName,
                id,
                activityId,
                errorOrStatus,
                minimizedDuplicate
            )

            return doUpdate(exportInfo, isDuplicate = true)
        }

        return null
    }

    internal open fun doUpdate(exportInfo: ExportInfo, isDuplicate: Boolean = false): ExportResult {
        return doUpdateWithOutcome(exportInfo, isDuplicate).exportResult
    }

    internal open fun doUpdateWithOutcome(
        exportInfo: ExportInfo,
        isDuplicate: Boolean = false
    ): UpdateOutcome {
        Log.i(TAG, "doUpdate: fileBaseName=${exportInfo.fileBaseName}, isDuplicate=$isDuplicate")
        val cancelled = isExportCancelledOrInterrupted()
        val activityId = if (cancelled) {
            null
        } else {
            StravaUploadPersistencePort.resolve(mContext).getStravaActivityId(exportInfo.fileBaseName)
        }
        val summaryData = if (activityId.isNullOrEmpty()) {
            null
        } else {
            WorkoutRepository.getInstance(mContext).getWorkoutSummaryUpdateData(exportInfo.fileBaseName)
        }
        val sportName = summaryData?.let {
            SportTypesRepository.getInstance(mContext).getStravaName(it.sportId)
        }
        val preconditionFailure = StravaApiHttpSupport.resolveUpdatePreconditionFailure(
            isCancelled = cancelled,
            activityId = activityId,
            summaryData = summaryData,
            sportName = sportName
        )
        return preconditionFailure ?: executeActivityUpdate(
            exportInfo = exportInfo,
            activityId = activityId!!,
            summaryData = summaryData!!,
            sportName = sportName!!,
            isDuplicate = isDuplicate
        )
    }

    private data class ActivityFetchOutcome(
        val activityJson: JSONObject? = null,
        val failure: UpdateOutcome? = null
    )

    private fun executeActivityUpdate(
        exportInfo: ExportInfo,
        activityId: String,
        summaryData: WorkoutSummaryUpdateData,
        sportName: String,
        isDuplicate: Boolean
    ): UpdateOutcome {
        val fetchOutcome = fetchUpdatedActivityJson(activityId, sportName, isDuplicate)
        if (fetchOutcome.failure != null || fetchOutcome.activityJson == null) {
            return fetchOutcome.failure
                ?: UpdateOutcome(ExportResult(false, false, "Missing Strava activity payload"))
        }
        val activityJSON = fetchOutcome.activityJson
        if (DEBUG) Log.i(TAG, "doUpdate: activityJSON=$activityJSON")

        // REQ-EXP-013 / REQ-EXP-055.2: minimize to athlete achievements, never overwrite with null.
        StravaActivityParser.minimize(activityJSON)
            ?.takeIf { it.isNotBlank() }
            ?.let { minimized ->
                StravaUploadPersistencePort.resolve(mContext)
                    .updateStravaActivityData(exportInfo.fileBaseName, minimized)
            }

        processSegmentEffortsForPrs(activityJSON)
        downloadAndImportStravaPhotos(exportInfo.fileBaseName, activityId, activityJSON)
        if (isDuplicate) {
            enrichDuplicateMetadata(exportInfo.fileBaseName, activityJSON)
        }

        return submitFinalMetadataUpdate(exportInfo, activityId, summaryData, isDuplicate, activityJSON)
    }

    private fun fetchUpdatedActivityJson(
        activityId: String,
        sportName: String,
        isDuplicate: Boolean
    ): ActivityFetchOutcome {
        if (!isDuplicate) {
            val putResult = updateStravaActivityResult(
                activityId,
                StravaApiHttpSupport.buildSportTypeFormBody(sportName)
            )
            if (putResult !is StravaApiResult.Success) {
                return ActivityFetchOutcome(
                    failure = StravaApiHttpSupport.toFailureUpdateOutcome(putResult)
                )
            }
        }
        return when (val initialGet = getStravaActivityResult(activityId)) {
            is StravaApiResult.Success -> if (isDuplicate) {
                ActivityFetchOutcome(activityJson = initialGet.data)
            } else {
                pollUntilSportTypeUpdated(activityId, sportName, initialGet.data)
            }
            else -> ActivityFetchOutcome(
                failure = StravaApiHttpSupport.toFailureUpdateOutcome(initialGet)
            )
        }
    }

    private fun pollUntilSportTypeUpdated(
        activityId: String,
        sportName: String,
        initialActivityJson: JSONObject
    ): ActivityFetchOutcome {
        var latestJson = initialActivityJson
        var failure: UpdateOutcome? = null
        var waitingTime = INITIAL_WAITING_TIME
        var attempt = 1
        while (attempt <= MAX_REQUESTS && failure == null && !matchesSportType(latestJson, sportName)) {
            if (isExportCancelledOrInterrupted()) {
                Log.i(TAG, "Sport-type polling cancelled on attempt $attempt for $activityId")
                failure = UpdateOutcome(ExportResult(false, false, "Export cancelled"))
            } else {
                waitingTime = (waitingTime * INCREASE_WAITING_TIME_MULT).toLong()
                sleepStrategy(waitingTime)
                failure = executeSportTypePollStep(activityId, attempt) { latestJson = it }
            }
            attempt++
        }
        return ActivityFetchOutcome(activityJson = latestJson, failure = failure)
    }

    private fun matchesSportType(activityJson: JSONObject, sportName: String): Boolean =
        sportName.equals(activityJson.optString(TYPE), ignoreCase = true) ||
            sportName.equals(activityJson.optString(SPORT_TYPE), ignoreCase = true)

    private fun executeSportTypePollStep(
        activityId: String,
        attempt: Int,
        onSuccess: (JSONObject) -> Unit
    ): UpdateOutcome? = if (isExportCancelledOrInterrupted()) {
        Log.i(TAG, "Sport-type polling interrupted after sleep on attempt $attempt for $activityId")
        UpdateOutcome(ExportResult(false, false, "Export cancelled"))
    } else {
        when (val pollResult = getStravaActivityResult(activityId)) {
            is StravaApiResult.Success -> {
                onSuccess(pollResult.data)
                null
            }
            is StravaApiResult.NotFound,
            is StravaApiResult.AuthError,
            is StravaApiResult.Cancelled -> StravaApiHttpSupport.toFailureUpdateOutcome(pollResult)
            is StravaApiResult.TransientError -> {
                Log.w(TAG, "Sport-type poll attempt $attempt transient error (${pollResult.message})")
                null
            }
            is StravaApiResult.ClientError -> {
                Log.w(TAG, "Sport-type poll attempt $attempt client error (${pollResult.message})")
                null
            }
        }
    }

    private fun submitFinalMetadataUpdate(
        exportInfo: ExportInfo,
        activityId: String,
        summaryData: WorkoutSummaryUpdateData,
        isDuplicate: Boolean,
        activityJSON: JSONObject
    ): UpdateOutcome {
        val gearId: String? = summaryData.equipmentId?.let { getGearId(it) }
        val finalDescription = resolveDescriptionWithRadarSummary(
            exportInfo.fileBaseName,
            summaryData.description
        )
        val formBody = StravaApiHttpSupport.buildMetadataFormBody(
            exportInfo = exportInfo,
            summaryData = summaryData,
            isDuplicate = isDuplicate,
            gearId = gearId,
            finalDescription = finalDescription
        )
        val finalActivityJson = if (isDuplicate && formBody.size == 0) {
            activityJSON
        } else {
            when (val updateRes = updateStravaActivityResult(activityId, formBody)) {
                is StravaApiResult.Success -> updateRes.data
                else -> return StravaApiHttpSupport.toFailureUpdateOutcome(updateRes)
            }
        }
        if (DEBUG) Log.d(TAG, "doUpdate Result for $activityId: success=true")
        val message = if (finalActivityJson.optBoolean("flagged", false)) {
            "successfully updated (Note: Activity is FLAGGED on Strava)"
        } else {
            "successfully updated"
        }
        return UpdateOutcome(ExportResult(true, false, message))
    }

    private fun resolveDescriptionWithRadarSummary(fileBaseName: String, description: String?): String? {
        if (!TrainingApplication.uploadStravaRadarSummary()) return description
        val radarSummary = WorkoutRepository.getInstance(mContext).getRadarTrafficSummary(fileBaseName)
        val formattedRadar = RadarTrafficSummaryFormatter.format(radarSummary, mContext)
        return StravaApiHttpSupport.appendRadarSummary(description, formattedRadar)
    }

    private fun enrichDuplicateMetadata(fileBaseName: String, activityJSON: JSONObject) {
        val updateName = resolveEnrichedWorkoutName(activityJSON)
        val updateEquipmentId = resolveEnrichedEquipmentId(activityJSON)
        val updateSportId = resolveEnrichedSportId(activityJSON)
        WorkoutRepository.getInstance(mContext).enrichWorkoutFromStrava(
            fileBaseName,
            updateName,
            updateEquipmentId,
            updateSportId
        )
    }

    private fun resolveEnrichedWorkoutName(activityJSON: JSONObject): String? {
        val stravaName = activityJSON.optString(NAME)
        return if (!stravaName.isNullOrBlank() && !isDefaultStravaName(stravaName)) {
            if (DEBUG) Log.i(TAG, "Enriched local workout name from custom Strava title: '$stravaName'")
            stravaName
        } else {
            if (DEBUG && isDefaultStravaName(stravaName)) {
                Log.i(TAG, "Preserving local app name for Strava default title: '$stravaName'")
            }
            null
        }
    }

    private fun resolveEnrichedEquipmentId(activityJSON: JSONObject): Long? {
        val stravaGearId = StravaApiHttpSupport.resolveStravaGearId(activityJSON) ?: return null
        val equipmentDb = EquipmentRepository.getInstance(mContext)
        var localEquipmentId = equipmentDb.getIdFromStravaId(stravaGearId)
        if (localEquipmentId <= 0) {
            localEquipmentId = fetchAndPersistStravaGear(equipmentDb, stravaGearId)
        }
        return localEquipmentId.takeIf { it > 0 }?.also {
            if (DEBUG) Log.i(TAG, "Enriched local equipmentId=$it from Strava gear=$stravaGearId")
        }
    }

    private fun fetchAndPersistStravaGear(
        equipmentDb: EquipmentRepository,
        stravaGearId: String
    ): Long {
        val gearJson = getStravaGear(stravaGearId) ?: return 0L
        val gearName = gearJson.optString(NAME).takeIf { it.isNotBlank() } ?: stravaGearId
        val frameType = gearJson.optInt("frame_type", 0)
        val retired = gearJson.optBoolean("retired", false)
        val sportType = if (stravaGearId.startsWith("b", ignoreCase = true)) {
            BSportType.BIKE.name
        } else {
            BSportType.RUN.name
        }
        return equipmentDb.addOrUpdateStravaGear(
            stravaGearId,
            gearName,
            frameType,
            sportType,
            retired
        )
    }

    private fun resolveEnrichedSportId(activityJSON: JSONObject): Long? {
        val stravaSportType = StravaApiHttpSupport.resolveStravaSportType(activityJSON) ?: return null
        val localSportId = SportTypesRepository.getInstance(mContext)
            .getSportTypeIdFromStravaName(stravaSportType)
        return localSportId.takeIf { it > 0 }?.also {
            if (DEBUG) Log.i(TAG, "Enriched local sportId=$it from Strava sportType=$stravaSportType")
        }
    }

    internal open fun updateStravaActivity(stravaActivityId: String, requestBody: RequestBody): JSONObject? {
        return (updateStravaActivityResult(stravaActivityId, requestBody) as? StravaApiResult.Success)?.data
    }

    internal open fun updateStravaActivityResult(
        stravaActivityId: String,
        requestBody: RequestBody
    ): StravaApiResult<JSONObject> {
        Log.i(TAG, "updateStravaActivity $stravaActivityId")
        val cancelled = isExportCancelledOrInterrupted()
        val token = if (cancelled) null else StravaHelper.getRefreshedAccessToken()
        return when {
            cancelled -> StravaApiResult.Cancelled()
            token.isNullOrBlank() -> {
                Log.e(TAG, "Cannot update activity $stravaActivityId: missing valid access token")
                StravaApiResult.AuthError(null, "Missing valid Strava access token")
            }
            else -> {
                val request = Request.Builder()
                    .url(URL_STRAVA_ACTIVITY + stravaActivityId)
                    .put(requestBody)
                    .addHeader("Authorization", "Bearer $token")
                    .build()
                StravaApiHttpSupport.executeJsonRequest(client, request, "updating activity $stravaActivityId")
            }
        }
    }

    internal open fun getStravaActivity(stravaActivityId: String): JSONObject? {
        return (getStravaActivityResult(stravaActivityId) as? StravaApiResult.Success)?.data
    }

    internal open fun getStravaActivityResult(stravaActivityId: String): StravaApiResult<JSONObject> {
        return getStravaJsonResult(URL_STRAVA_ACTIVITY + stravaActivityId)
    }

    internal open fun getStravaActivityPhotos(stravaActivityId: String): JSONArray? {
        return getStravaJsonArray("${URL_STRAVA_ACTIVITY}${stravaActivityId}/photos?size=2048&photo_sources=true")
    }

    /**
     * Fetches and imports Strava activity photos into [WorkoutPhotoManager] when
     * [StravaPhotoPreferences.isDownloadEnabled] is enabled (REQ-EXP-050).
     * Non-fatal: errors are logged without failing activity upload/sync.
     */
    internal open fun downloadAndImportStravaPhotos(
        fileBaseName: String,
        activityId: String,
        activityJson: JSONObject?
    ) {
        if (!StravaPhotoPreferences.isDownloadEnabled(mContext)) {
            return
        }
        try {
            val workoutId = WorkoutRepository.getInstance(mContext).getWorkoutIdByBaseFileName(fileBaseName)
            if (workoutId <= 0L) {
                Log.w(TAG, "downloadAndImportStravaPhotos skipped: no local workoutId for $fileBaseName")
                return
            }

            if (StravaActivityParser.hasZeroPhotosHint(activityJson)) {
                if (DEBUG) Log.d(TAG, "downloadAndImportStravaPhotos: activity $activityId reports zero photos, skipping API fetch")
                return
            }

            val photosArray = getStravaActivityPhotos(activityId)
            val photos = if (photosArray != null) {
                StravaActivityParser.parseActivityPhotos(photosArray)
            } else {
                StravaActivityParser.parsePhotosSummary(activityJson)
            }

            if (photos.isEmpty()) {
                return
            }

            val imported = WorkoutPhotoManager.importStravaPhotos(mContext, workoutId, photos, client)
            if (DEBUG) Log.i(TAG, "downloadAndImportStravaPhotos: imported $imported/${photos.size} photo(s) for workoutId=$workoutId (Strava activity $activityId)")
        } catch (e: Exception) {
            Log.w(TAG, "Non-fatal error downloading Strava photos for activity $activityId ($fileBaseName)", e)
        }
    }

    internal open fun getStravaGear(gearId: String): JSONObject? {
        return getStravaJson(URL_STRAVA_GEAR + gearId)
    }

    internal open fun getGearId(eqId: Long): String? {
        return if (eqId > 0) EquipmentRepository.getInstance(mContext).getStravaIdFromId(eqId) else null
    }

    internal open fun getStravaUploadStatusResult(uploadId: String): StravaApiResult<JSONObject> {
        return getStravaJsonResult("$URL_STRAVA_UPLOAD/$uploadId")
    }

    private fun getStravaJson(url: String): JSONObject? {
        return (getStravaJsonResult(url) as? StravaApiResult.Success)?.data
    }

    private fun getStravaJsonResult(url: String): StravaApiResult<JSONObject> {
        val cancelled = isExportCancelledOrInterrupted()
        val token = if (cancelled) null else StravaHelper.getRefreshedAccessToken()
        return when {
            cancelled -> StravaApiResult.Cancelled()
            token.isNullOrBlank() -> {
                Log.w(TAG, "Cannot fetch JSON from $url: missing valid access token")
                StravaApiResult.AuthError(null, "Missing valid Strava access token")
            }
            else -> {
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .addHeader("Authorization", "Bearer $token")
                    .build()
                StravaApiHttpSupport.executeJsonRequest(client, request, "fetching JSON from $url")
            }
        }
    }

    internal open fun getStravaJsonArray(url: String): JSONArray? {
        val token = StravaHelper.getRefreshedAccessToken()
        if (token.isNullOrBlank()) {
            Log.w(TAG, "Cannot fetch JSONArray from $url: missing valid access token")
            return null
        }

        val request = Request.Builder()
            .url(url)
            .get()
            .addHeader("Authorization", "Bearer $token")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string()?.takeIf { it.isNotBlank() }
                if (response.isSuccessful && bodyStr != null) {
                    JSONArray(bodyStr)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching JSONArray from $url", e)
            null
        }
    }

    /**
     * Searches Strava athlete activities for an existing activity matching the workout's start time.
     * Searches a +/- 5-minute (300s) temporal window around the start timestamp.
     * Hardened with sport type compatibility and duration tolerance checks (REQ-EXP-021, ATT-4012).
     */
    internal open fun findExistingStravaActivityForWorkout(fileBaseName: String): JSONObject? {
        val metadata = getWorkoutMetadataForDuplicateCheck(fileBaseName)
        val startEpochSeconds = metadata.startEpochSeconds ?: return null
        return findExistingStravaActivity(
            startEpochSeconds = startEpochSeconds,
            bSportType = metadata.bSportType,
            durationSeconds = metadata.durationSeconds
        )
    }

    internal data class WorkoutDuplicateCheckMetadata(
        val startEpochSeconds: Long?,
        val bSportType: BSportType?,
        val durationSeconds: Long?
    )

    internal open fun getWorkoutMetadataForDuplicateCheck(fileBaseName: String): WorkoutDuplicateCheckMetadata {
        val meta = WorkoutRepository.getInstance(mContext).getWorkoutDuplicateCheckMetadata(fileBaseName)
        val startEpoch = meta.startEpochSeconds ?: parseTimeToEpochSeconds(meta.timeStartStr ?: fileBaseName)
        return WorkoutDuplicateCheckMetadata(
            startEpochSeconds = startEpoch,
            bSportType = meta.bSportType,
            durationSeconds = meta.durationSeconds
        )
    }

    internal open fun getWorkoutStartEpochSeconds(fileBaseName: String): Long? {
        return getWorkoutMetadataForDuplicateCheck(fileBaseName).startEpochSeconds
    }

    internal open fun parseTimeToEpochSeconds(timeStr: String): Long? =
        StravaApiHttpSupport.parseTimeToEpochSeconds(timeStr)

    internal open fun isSportCompatible(localSport: BSportType?, stravaType: String?): Boolean =
        StravaApiHttpSupport.isSportCompatible(localSport, stravaType)

    internal open fun isDurationCompatible(localDurationSec: Long?, stravaElapsedSec: Long?): Boolean =
        StravaApiHttpSupport.isDurationCompatible(localDurationSec, stravaElapsedSec)

    @JvmOverloads
    internal open fun findExistingStravaActivity(
        startEpochSeconds: Long,
        bSportType: BSportType? = null,
        durationSeconds: Long? = null
    ): JSONObject? {
        val after = startEpochSeconds - 300L
        val before = startEpochSeconds + 300L
        val url = "$URL_STRAVA_ATHLETE_ACTIVITIES?after=$after&before=$before"
        Log.i(TAG, "findExistingStravaActivity: startEpoch=$startEpochSeconds, sport=$bSportType, duration=$durationSeconds, querying $url")
        val array = getStravaJsonArray(url)
        if (array == null || array.length() == 0) {
            Log.i(TAG, "findExistingStravaActivity: No activities found in time window (count=${array?.length() ?: 0})")
            return null
        }
        Log.i(TAG, "findExistingStravaActivity: Found ${array.length()} activities in time window")

        var closestActivity: JSONObject? = null
        var minDiff = Long.MAX_VALUE

        for (i in 0 until array.length()) {
            val act = array.optJSONObject(i) ?: continue
            val startDateStr = act.optString("start_date") // e.g. "2024-05-12T08:15:30Z"
            val actEpoch = parseTimeToEpochSeconds(startDateStr) ?: 0L
            if (actEpoch <= 0L) {
                Log.w(TAG, "findExistingStravaActivity: Candidate activity has invalid/unparseable start_date '$startDateStr', skipping")
                continue
            }

            // Sport compatibility guard (REQ-EXP-021)
            val stravaType = act.optString("sport_type").takeIf { it.isNotBlank() }
                ?: act.optString("type").takeIf { it.isNotBlank() }
            if (!isSportCompatible(bSportType, stravaType)) {
                Log.i(TAG, "findExistingStravaActivity: Candidate activity type '$stravaType' incompatible with local sport $bSportType, skipping")
                continue
            }

            // Duration tolerance guard (REQ-EXP-021)
            val candidateElapsed = if (act.has("elapsed_time") && !act.isNull("elapsed_time")) {
                act.optLong("elapsed_time", 0L)
            } else if (act.has("moving_time") && !act.isNull("moving_time")) {
                act.optLong("moving_time", 0L)
            } else {
                0L
            }
            if (!isDurationCompatible(durationSeconds, candidateElapsed)) {
                Log.i(TAG, "findExistingStravaActivity: Candidate elapsed ${candidateElapsed}s incompatible with local duration ${durationSeconds}s, skipping")
                continue
            }

            val diff = Math.abs(actEpoch - startEpochSeconds)
            if (diff < minDiff) {
                minDiff = diff
                closestActivity = act
            }
        }
        if (closestActivity != null) {
            Log.i(TAG, "findExistingStravaActivity: Closest activity ID=${closestActivity.optString("id")}, name='${closestActivity.optString("name")}', diff=${minDiff}s")
        }
        return closestActivity
    }

    /**
     * Inspects segment efforts in Strava activity JSON feedback and updates personal best (PR)
     * times in [SegmentsRepository] for any achieved PR or KOM.
     *
     * @param activityJson The detailed activity JSON returned by Strava.
     */
    internal open fun processSegmentEffortsForPrs(activityJson: JSONObject?) {
        val prUpdates = StravaApiHttpSupport.extractSegmentPrUpdates(activityJson)
        if (prUpdates.isEmpty()) return
        val segmentsRepo = SegmentsRepository.getInstance(mContext)
        for ((segmentId, elapsedTime) in prUpdates) {
            val updated = kotlinx.coroutines.runBlocking {
                segmentsRepo.updateSegmentPrTime(segmentId, elapsedTime)
            }
            if (updated && DEBUG) {
                Log.i(TAG, "processSegmentEffortsForPrs: Updated PR for segment $segmentId to ${elapsedTime}s")
            }
        }
    }
}
