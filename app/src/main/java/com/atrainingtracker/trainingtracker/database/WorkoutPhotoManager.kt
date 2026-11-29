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

package com.atrainingtracker.trainingtracker.database

import android.content.ContentUris
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.aftermath.StravaActivityPhoto
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Manager coordinating workout photo filesystem storage, EXIF metadata extraction,
 * GPS trackpoint interpolation, and persistence (REQ-DAT-038 / ATT-43).
 */
object WorkoutPhotoManager {

    private const val TAG = "WorkoutPhotoManager"
    private const val PHOTO_DEDUP_TIMESTAMP_TOLERANCE_MS = 2_000L
    private const val MAX_REMOTE_PHOTO_BYTES = 25L * 1024L * 1024L
    private const val REMOTE_PHOTO_CALL_TIMEOUT_SECONDS = 30L
    private const val BATCH_QUERY_CHUNK_SIZE = 200
    const val DEFAULT_MAX_SHOWCASE_PHOTOS_PER_WORKOUT = 12

    private val EXIF_DATE_FORMAT = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getDefault()
    }

    data class ExifMetadata(
        val takenAtMs: Long?,
        val latitude: Double?,
        val longitude: Double?
    )

    /**
     * DTO representing a photo queried from the device's MediaStore during a workout time window (REQ-UI-455.1).
     */
    data class TimeFilteredPhoto(
        val id: Long,
        val contentUri: Uri,
        val dateTakenMs: Long
    )

    /**
     * Calculates the chronological time window for a workout with tolerance (REQ-UI-455.1).
     * Defaults to canonical 5-minute (300,000 ms) tolerance before start and after end.
     */
    fun calculateWorkoutTimeWindow(
        startTimeMs: Long,
        endTimeMs: Long,
        toleranceMs: Long = 300_000L
    ): Pair<Long, Long> {
        val windowStart = startTimeMs - toleranceMs
        val windowEnd = endTimeMs + toleranceMs
        return Pair(windowStart, windowEnd)
    }

    /**
     * Queries the device's MediaStore for photos taken within the specified workout time window (REQ-UI-455.1).
     * Evaluates DATE_TAKEN (ms) with fallback to DATE_ADDED (seconds * 1000).
     */
    fun queryWorkoutTimePhotos(
        context: Context,
        startTimeMs: Long,
        endTimeMs: Long,
        toleranceMs: Long = 300_000L
    ): List<TimeFilteredPhoto> {
        if (startTimeMs <= 0L || endTimeMs < startTimeMs) {
            return emptyList()
        }
        val (windowStartMs, windowEndMs) = calculateWorkoutTimeWindow(startTimeMs, endTimeMs, toleranceMs)
        val windowStartSec = windowStartMs / 1000L
        val windowEndSec = windowEndMs / 1000L

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_MODIFIED
        )

        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} BETWEEN ? AND ?) OR " +
                "((${MediaStore.Images.Media.DATE_TAKEN} IS NULL OR ${MediaStore.Images.Media.DATE_TAKEN} <= 0) " +
                "AND (${MediaStore.Images.Media.DATE_MODIFIED} BETWEEN ? AND ? OR ${MediaStore.Images.Media.DATE_ADDED} BETWEEN ? AND ?))"

        val selectionArgs = arrayOf(
            windowStartMs.toString(),
            windowEndMs.toString(),
            windowStartSec.toString(),
            windowEndSec.toString(),
            windowStartSec.toString(),
            windowEndSec.toString()
        )

        val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} ASC, ${MediaStore.Images.Media.DATE_MODIFIED} ASC, ${MediaStore.Images.Media.DATE_ADDED} ASC"

        val matchingPhotos = mutableListOf<TimeFilteredPhoto>()
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val dateTakenColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val rawDateTaken = cursor.getLong(dateTakenColumn)
                    val rawDateAdded = cursor.getLong(dateAddedColumn)
                    val rawDateModified = cursor.getLong(dateModifiedColumn)
                    val effectiveDateMs = when {
                        rawDateTaken > 0 -> rawDateTaken
                        rawDateModified in windowStartSec..windowEndSec -> rawDateModified * 1000L
                        else -> rawDateAdded * 1000L
                    }

                    if (effectiveDateMs in windowStartMs..windowEndMs) {
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        matchingPhotos.add(
                            TimeFilteredPhoto(
                                id = id,
                                contentUri = contentUri,
                                dateTakenMs = effectiveDateMs
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error querying MediaStore photos for workout time window [$windowStartMs..$windowEndMs]", e)
            return emptyList()
        }
        return matchingPhotos
    }

    private data class TrackSamplePoint(
        val seconds: Long,
        val latitude: Double,
        val longitude: Double
    )

    /**
     * Resolves and creates the app-private directory for storing a workout's photos.
     */
    fun getWorkoutPhotosDir(context: Context, workoutId: Long): File {
        val dir = File(context.filesDir, "workout_photos/$workoutId")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Parses standard EXIF date/time string into epoch milliseconds.
     */
    fun parseExifDateTime(dateTimeStr: String?): Long? {
        if (dateTimeStr.isNullOrBlank()) return null
        return try {
            EXIF_DATE_FORMAT.parse(dateTimeStr)?.time
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts EXIF capture timestamp and GPS coordinates from a file.
     */
    fun extractExifMetadata(file: File): ExifMetadata {
        return try {
            val exif = ExifInterface(file.absolutePath)
            val dateStr = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            val takenAt = parseExifDateTime(dateStr)
            val latLong = FloatArray(2)
            val hasGps = exif.getLatLong(latLong)
            val rawLat = if (hasGps) latLong[0].toDouble() else null
            val rawLng = if (hasGps) latLong[1].toDouble() else null
            val isValid = GeoUtils.isValidGpsCoordinate(rawLat, rawLng)
            val lat = if (isValid) rawLat else null
            val lng = if (isValid) rawLng else null
            ExifMetadata(takenAt, lat, lng)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read EXIF from ${file.name}", e)
            ExifMetadata(null, null, null)
        }
    }

    /**
     * Interpolates geographic coordinates (lat, lon) from `WorkoutSamples.db` trackpoints
     * for a given epoch timestamp.
     */
    fun interpolateCoordinatesAtTimestamp(
        samplesDb: SQLiteDatabase,
        baseFileName: String,
        targetTimestampMs: Long
    ): LatLng? {
        val tableName = try {
            WorkoutSamplesDatabaseManager.getTableName(baseFileName)
        } catch (e: Exception) {
            return null
        }
        val targetSeconds = targetTimestampMs / 1000L

        var pointBefore: TrackSamplePoint? = null
        val sqlBefore = "SELECT CAST(strftime('%s', time) AS INTEGER) AS sec, " +
                "${SensorType.LATITUDE.name}, ${SensorType.LONGITUDE.name} FROM $tableName " +
                "WHERE ${SensorType.LATITUDE.name} IS NOT NULL AND ${SensorType.LONGITUDE.name} IS NOT NULL " +
                "AND CAST(strftime('%s', time) AS INTEGER) <= ? ORDER BY time DESC LIMIT 1"
        try {
            samplesDb.rawQuery(sqlBefore, arrayOf(targetSeconds.toString())).use { cursor ->
                if (cursor.moveToFirst()) {
                    val sec = cursor.getLong(0)
                    val lat = cursor.getDouble(1)
                    val lng = cursor.getDouble(2)
                    pointBefore = TrackSamplePoint(sec, lat, lng)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error querying point before $targetSeconds in $tableName", e)
        }

        var pointAfter: TrackSamplePoint? = null
        val sqlAfter = "SELECT CAST(strftime('%s', time) AS INTEGER) AS sec, " +
                "${SensorType.LATITUDE.name}, ${SensorType.LONGITUDE.name} FROM $tableName " +
                "WHERE ${SensorType.LATITUDE.name} IS NOT NULL AND ${SensorType.LONGITUDE.name} IS NOT NULL " +
                "AND CAST(strftime('%s', time) AS INTEGER) >= ? ORDER BY time ASC LIMIT 1"
        try {
            samplesDb.rawQuery(sqlAfter, arrayOf(targetSeconds.toString())).use { cursor ->
                if (cursor.moveToFirst()) {
                    val sec = cursor.getLong(0)
                    val lat = cursor.getDouble(1)
                    val lng = cursor.getDouble(2)
                    pointAfter = TrackSamplePoint(sec, lat, lng)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error querying point after $targetSeconds in $tableName", e)
        }

        if (pointBefore != null && pointAfter != null) {
            val t1 = pointBefore!!.seconds
            val t2 = pointAfter!!.seconds
            if (t1 == t2 || t2 <= t1) {
                return LatLng(pointBefore!!.latitude, pointBefore!!.longitude)
            }
            val fraction = (targetSeconds - t1).toDouble() / (t2 - t1).toDouble()
            val lat = pointBefore!!.latitude + fraction * (pointAfter!!.latitude - pointBefore!!.latitude)
            val lng = pointBefore!!.longitude + fraction * (pointAfter!!.longitude - pointBefore!!.longitude)
            return LatLng(lat, lng)
        } else if (pointBefore != null) {
            return LatLng(pointBefore!!.latitude, pointBefore!!.longitude)
        } else if (pointAfter != null) {
            return LatLng(pointAfter!!.latitude, pointAfter!!.longitude)
        }
        return null
    }

    /**
     * Linearly interpolates coordinates from an in-memory list of [PathPoint]s.
     */
    fun interpolateCoordinatesFromPoints(
        points: List<PathPoint>,
        targetTimestampSec: Long
    ): LatLng? {
        if (points.isEmpty()) return null
        val before = points.filter { it.timeSec <= targetTimestampSec }.maxByOrNull { it.timeSec }
        val after = points.filter { it.timeSec >= targetTimestampSec }.minByOrNull { it.timeSec }
        if (before != null && after != null) {
            val t1 = before.timeSec
            val t2 = after.timeSec
            if (t1 == t2) return before.latLng
            val fraction = (targetTimestampSec - t1).toDouble() / (t2 - t1).toDouble()
            val lat = before.latLng.latitude + fraction * (after.latLng.latitude - before.latLng.latitude)
            val lng = before.latLng.longitude + fraction * (after.latLng.longitude - before.latLng.longitude)
            return LatLng(lat, lng)
        } else if (before != null) {
            return before.latLng
        } else if (after != null) {
            return after.latLng
        }
        return null
    }

    /**
     * Copies an athlete-selected photo URI into app storage, extracts metadata,
     * interpolates GPS coordinates if needed, and persists the entry into SQLite.
     */
    suspend fun addPhoto(
        context: Context,
        workoutId: Long,
        sourceUri: Uri,
        caption: String? = null
    ): WorkoutPhotoEntry? = withContext(Dispatchers.IO) {
        try {
            val dir = getWorkoutPhotosDir(context, workoutId)
            val destFile = File(dir, "photo_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            registerPhotoFile(
                context = context,
                workoutId = workoutId,
                photoFile = destFile,
                caption = caption
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error adding photo from $sourceUri for workout $workoutId", e)
            null
        }
    }

    /**
     * Registers a local photo file in `workout_photos` with consistent EXIF extraction,
     * fallback timestamp/coordinate resolution, trackpoint interpolation, and Null-Island (0.0, 0.0) filtering.
     */
    internal fun registerPhotoFile(
        context: Context,
        workoutId: Long,
        photoFile: File,
        fallbackTakenAtMs: Long? = null,
        fallbackLatitude: Double? = null,
        fallbackLongitude: Double? = null,
        caption: String? = null,
        preExtractedExif: ExifMetadata? = null
    ): WorkoutPhotoEntry? {
        return try {
            val exif = preExtractedExif ?: extractExifMetadata(photoFile)
            var takenAtMs = exif.takenAtMs
            var latitude = exif.latitude
            var longitude = exif.longitude

            val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
            val baseFileName = summariesDb.getBaseFileName(workoutId)
            val startTimeStr = summariesDb.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
            val startTimeMs: Long = startTimeStr?.let { str ->
                runCatching {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(str)?.time
                }.getOrNull() ?: runCatching {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).parse(str)?.time
                }.getOrNull()
            } ?: 0L

            if (takenAtMs == null) {
                takenAtMs = fallbackTakenAtMs ?: if (startTimeMs > 0) startTimeMs else System.currentTimeMillis()
            }

            if ((latitude == null || longitude == null) &&
                GeoUtils.isValidGpsCoordinate(fallbackLatitude, fallbackLongitude)
            ) {
                latitude = fallbackLatitude
                longitude = fallbackLongitude
            }

            if ((latitude == null || longitude == null) && baseFileName != null && startTimeMs > 0) {
                val totalTimeSec = summariesDb.getInt(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s) ?: 0
                val endTimeMs = startTimeMs + totalTimeSec * 1000L
                if (takenAtMs in (startTimeMs - 300_000L)..(endTimeMs + 300_000L)) {
                    try {
                        val samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
                        val interpolated = interpolateCoordinatesAtTimestamp(samplesDb, baseFileName, takenAtMs)
                        if (interpolated != null && GeoUtils.isValidGpsCoordinate(interpolated.latitude, interpolated.longitude)) {
                            latitude = interpolated.latitude
                            longitude = interpolated.longitude
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to interpolate coordinates for ${photoFile.name}", e)
                    }
                }
            }

            // Ensure invalid coordinates (e.g. Null Island 0.0, 0.0) are never persisted
            if (!GeoUtils.isValidGpsCoordinate(latitude, longitude)) {
                latitude = null
                longitude = null
            }

            val id = summariesDb.insertPhoto(workoutId, photoFile.absolutePath, takenAtMs, latitude, longitude, caption)
            if (id > 0) {
                WorkoutPhotoEntry(id, workoutId, photoFile.absolutePath, takenAtMs, latitude, longitude, caption)
            } else {
                photoFile.delete()
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error registering photo ${photoFile.name} for workout $workoutId", e)
            null
        }
    }

    /**
     * Downloads and registers Strava activity photos into `workout_photos`, deduplicating
     * against locally stored camera/gallery photos, bulk-imported photos, and prior Strava syncs.
     *
     * @return Number of newly downloaded and registered photos.
     */
    fun importStravaPhotos(
        context: Context,
        workoutId: Long,
        photos: List<StravaActivityPhoto>,
        httpClient: OkHttpClient
    ): Int {
        if (workoutId <= 0L || photos.isEmpty()) return 0

        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
        val existingPhotos = summariesDb.getPhotosForWorkout(workoutId)
        val dir = getWorkoutPhotosDir(context, workoutId)

        val knownFileStems = existingPhotos
            .map { File(it.filePath).nameWithoutExtension.lowercase(Locale.ROOT) }
            .toMutableSet()

        val knownHashes = existingPhotos
            .mapNotNull { entry ->
                val f = entry.file
                if (f.exists() && f.isFile && f.length() > 0L) computeSha256Hex(f) else null
            }
            .toMutableSet()

        val preExistingTimestamps = existingPhotos
            .filter { !File(it.filePath).name.lowercase(Locale.ROOT).startsWith("strava_") }
            .mapNotNull { it.takenAtMs }

        val boundedClient = httpClient.newBuilder()
            .callTimeout(REMOTE_PHOTO_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        val canonicalDir = dir.canonicalFile

        var importedCount = 0

        for (photo in photos) {
            if (!photo.url.startsWith("https://", ignoreCase = true)) {
                Log.w(TAG, "Rejecting non-HTTPS Strava photo URL for ${photo.uniqueId}")
                continue
            }
            if (!isSafePhotoIdentifier(photo.uniqueId)) {
                Log.w(TAG, "Rejecting unsafe Strava photo identifier: ${photo.uniqueId}")
                continue
            }

            val stemStrava = "strava_${photo.uniqueId}".lowercase(Locale.ROOT)
            val stemRaw = photo.uniqueId.lowercase(Locale.ROOT)

            // 1. Pre-download deduplication by Strava ID / bulk-import filename stem
            if (stemStrava in knownFileStems || stemRaw in knownFileStems) {
                Log.d(TAG, "Skipping duplicate Strava photo ${photo.uniqueId} (already stored by filename)")
                continue
            }

            // 2. Pre-download deduplication by capture timestamp against pre-existing local photos
            if (photo.createdAtMs != null && hasMatchingTimestamp(photo.createdAtMs, preExistingTimestamps)) {
                Log.d(TAG, "Skipping duplicate Strava photo ${photo.uniqueId} (matches local capture timestamp)")
                continue
            }

            var tempFile: File? = null
            try {
                val request = Request.Builder()
                    .url(photo.url)
                    .get()
                    .build()

                boundedClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Failed downloading Strava photo ${photo.uniqueId}: HTTP ${response.code}")
                        return@use
                    }
                    val body = response.body
                    val contentTypeHeader = response.header("Content-Type")
                        ?: body.contentType()?.let { "${it.type}/${it.subtype}" }
                    val normalizedContentType = contentTypeHeader?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
                    if (!normalizedContentType.isNullOrBlank() && !normalizedContentType.startsWith("image/")) {
                        Log.w(TAG, "Rejecting non-image Content-Type '$contentTypeHeader' for Strava photo ${photo.uniqueId}")
                        return@use
                    }
                    val ext = resolveImageExtension(contentTypeHeader, photo.url)
                    val candidateTemp = File(dir, ".tmp_strava_${photo.uniqueId}_${UUID.randomUUID().toString().take(8)}.$ext")
                    if (candidateTemp.canonicalFile.parentFile != canonicalDir) {
                        Log.w(TAG, "Rejecting temp photo path escaping workout photos directory: ${photo.uniqueId}")
                        return@use
                    }
                    tempFile = candidateTemp

                    var totalBytes = 0L
                    body.byteStream().use { input ->
                        candidateTemp.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                totalBytes += read
                                if (totalBytes > MAX_REMOTE_PHOTO_BYTES) {
                                    throw IllegalStateException("Strava photo exceeds max size limit")
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }

                    if (!candidateTemp.exists() || candidateTemp.length() <= 0L) {
                        Log.w(TAG, "Downloaded Strava photo ${photo.uniqueId} is empty, skipping")
                        return@use
                    }

                    // 3. Post-download deduplication by SHA-256 content hash
                    val contentHash = computeSha256Hex(candidateTemp)
                    if (contentHash != null && contentHash in knownHashes) {
                        Log.d(TAG, "Skipping duplicate Strava photo ${photo.uniqueId} (identical SHA-256 content)")
                        return@use
                    }

                    // 4. Post-download deduplication by EXIF capture timestamp against local photos
                    val exif = extractExifMetadata(candidateTemp)
                    if (exif.takenAtMs != null && hasMatchingTimestamp(exif.takenAtMs, preExistingTimestamps)) {
                        Log.d(TAG, "Skipping duplicate Strava photo ${photo.uniqueId} (EXIF timestamp matches local photo)")
                        return@use
                    }

                    val destFile = resolveUniqueDestinationFile(dir, "strava_${photo.uniqueId}", ext)
                    if (destFile.canonicalFile.parentFile != canonicalDir) {
                        Log.w(TAG, "Rejecting destination photo path escaping workout photos directory: ${photo.uniqueId}")
                        return@use
                    }
                    if (!candidateTemp.renameTo(destFile)) {
                        candidateTemp.copyTo(destFile, overwrite = false)
                        candidateTemp.delete()
                    }

                    val entry = registerPhotoFile(
                        context = context,
                        workoutId = workoutId,
                        photoFile = destFile,
                        fallbackTakenAtMs = photo.createdAtMs,
                        fallbackLatitude = photo.latitude,
                        fallbackLongitude = photo.longitude,
                        caption = photo.caption,
                        preExtractedExif = exif
                    )
                    if (entry != null) {
                        importedCount++
                        knownFileStems.add(stemStrava)
                        if (contentHash != null) {
                            knownHashes.add(contentHash)
                        }
                        Log.d(TAG, "Imported Strava API photo ${destFile.name} for workout $workoutId")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error importing Strava photo ${photo.uniqueId} for workout $workoutId", e)
            } finally {
                tempFile?.let { if (it.exists()) it.delete() }
            }
        }

        return importedCount
    }

    private fun isSafePhotoIdentifier(uniqueId: String): Boolean {
        if (uniqueId.isBlank()) return false
        if (uniqueId.contains("..") || uniqueId.contains('/') || uniqueId.contains('\\') || uniqueId.contains('\u0000')) {
            return false
        }
        return uniqueId != "."
    }

    private fun hasMatchingTimestamp(targetMs: Long, candidateTimestampsMs: List<Long>): Boolean {
        return candidateTimestampsMs.any { kotlin.math.abs(it - targetMs) <= PHOTO_DEDUP_TIMESTAMP_TOLERANCE_MS }
    }

    private fun resolveUniqueDestinationFile(dir: File, baseName: String, ext: String): File {
        val primary = File(dir, "$baseName.$ext")
        if (!primary.exists()) return primary
        return File(dir, "${baseName}_${UUID.randomUUID().toString().take(8)}.$ext")
    }

    private fun resolveImageExtension(contentType: String?, url: String): String {
        val normalizedType = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return when (normalizedType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/jpeg", "image/jpg" -> "jpg"
            else -> {
                val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
                when {
                    path.endsWith(".png") -> "png"
                    path.endsWith(".webp") -> "webp"
                    else -> "jpg"
                }
            }
        }
    }

    private fun computeSha256Hex(file: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Inspects a list of photo entries for invalid or Null-Island (0.0, 0.0) GPS coordinates,
     * attempts to re-interpolate valid track coordinates from WorkoutSamples.db using takenAtMs,
     * or resets invalid coordinates to null, persisting updates back to SQLite (REQ-UI-448.4 / ATT-5479).
     *
     * @param context Application context.
     * @param workoutId Workout ID to which the photos belong.
     * @param photos List of photo entries retrieved from the database.
     * @return Sanitized photo entries with repaired coordinates.
     */
    fun selfHealPhotos(
        context: Context,
        workoutId: Long,
        photos: List<WorkoutPhotoEntry>
    ): List<WorkoutPhotoEntry> {
        val hasInvalid = photos.any { photo ->
            (photo.latitude != null || photo.longitude != null) &&
                !GeoUtils.isValidGpsCoordinate(photo.latitude, photo.longitude)
        }
        if (!hasInvalid) {
            return photos
        }

        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context)
        val baseFileName = summariesDb.getBaseFileName(workoutId)
        val startTimeStr = summariesDb.getString(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_START)
        val startTimeMs: Long = startTimeStr?.let { str ->
            runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(str)?.time
            }.getOrNull() ?: runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).parse(str)?.time
            }.getOrNull()
        } ?: 0L

        val totalTimeSec = summariesDb.getInt(workoutId, WorkoutSummariesDatabaseManager.WorkoutSummaries.TIME_TOTAL_s) ?: 0
        val endTimeMs = if (startTimeMs > 0) startTimeMs + totalTimeSec * 1000L else 0L

        var samplesDb: SQLiteDatabase? = null
        try {
            if (baseFileName != null && startTimeMs > 0) {
                samplesDb = WorkoutSamplesDatabaseManager.getInstance(context).database
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to open samples database for self-healing photos of workout $workoutId", e)
        }

        return photos.map { photo ->
            val hasCoords = photo.latitude != null || photo.longitude != null
            if (hasCoords && !GeoUtils.isValidGpsCoordinate(photo.latitude, photo.longitude)) {
                var repairedLat: Double? = null
                var repairedLng: Double? = null

                val takenAtMs = photo.takenAtMs
                if (samplesDb != null && baseFileName != null && takenAtMs != null && startTimeMs > 0) {
                    if (takenAtMs in (startTimeMs - 300_000L)..(endTimeMs + 300_000L)) {
                        try {
                            val interpolated = interpolateCoordinatesAtTimestamp(samplesDb, baseFileName, takenAtMs)
                            if (interpolated != null && GeoUtils.isValidGpsCoordinate(interpolated.latitude, interpolated.longitude)) {
                                repairedLat = interpolated.latitude
                                repairedLng = interpolated.longitude
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to re-interpolate photo ${photo.id}", e)
                        }
                    }
                }

                summariesDb.updatePhotoCoordinates(photo.id, repairedLat, repairedLng)
                photo.copy(latitude = repairedLat, longitude = repairedLng)
            } else {
                photo
            }
        }
    }

    fun getPhotosForWorkout(context: Context, workoutId: Long): List<WorkoutPhotoEntry> {
        val photos = WorkoutSummariesDatabaseManager.getInstance(context).getPhotosForWorkout(workoutId)
        return selfHealPhotos(context, workoutId, photos)
    }

    /**
     * Batch-loads attached [WorkoutPhotoEntry] records for multiple [workoutIds] in chunked
     * `IN (...)` SQLite queries, strictly bounding each workout's list to [maxPerWorkout]
     * (`REQ-REV-019.6`, `ATT-9843`).
     *
     * Must be invoked off the main thread (`Dispatchers.IO`). Skips `WorkoutSamples.db` EXIF
     * coordinate self-healing since list showcase thumbnails only display image files.
     */
    fun getPhotosForWorkouts(
        context: Context,
        workoutIds: Collection<Long>,
        maxPerWorkout: Int = DEFAULT_MAX_SHOWCASE_PHOTOS_PER_WORKOUT
    ): Map<Long, List<WorkoutPhotoEntry>> {
        val uniqueIds = workoutIds.asSequence().filter { it > 0L }.distinct().toList()
        if (uniqueIds.isEmpty() || maxPerWorkout <= 0) return emptyMap()

        val result = LinkedHashMap<Long, MutableList<WorkoutPhotoEntry>>()
        try {
            val db = WorkoutSummariesDatabaseManager.getInstance(context).database
            for (chunk in uniqueIds.chunked(BATCH_QUERY_CHUNK_SIZE)) {
                queryWorkoutPhotoChunk(db, chunk, maxPerWorkout, result)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error batch-loading photos for ${uniqueIds.size} workouts", e)
        }
        return result
    }

    private fun queryWorkoutPhotoChunk(
        db: SQLiteDatabase,
        chunk: List<Long>,
        maxPerWorkout: Int,
        result: MutableMap<Long, MutableList<WorkoutPhotoEntry>>
    ) {
        val columns = arrayOf(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_FILE_PATH,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_TAKEN_AT_MS,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_LATITUDE,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_LONGITUDE,
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_CAPTION
        )
        val placeholders = chunk.joinToString(",") { "?" }
        val workoutIdCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID
        val idColName = WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID
        val selection = "$workoutIdCol IN ($placeholders)"
        val selectionArgs = chunk.map { it.toString() }.toTypedArray()
        val orderBy = "$workoutIdCol ASC, $idColName ASC"

        db.query(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE_WORKOUT_PHOTOS,
            columns,
            selection,
            selectionArgs,
            null,
            null,
            orderBy
        ).use { cursor ->
            collectChunkPhotosFromCursor(cursor, maxPerWorkout, result)
        }
    }

    private fun collectChunkPhotosFromCursor(
        cursor: android.database.Cursor,
        maxPerWorkout: Int,
        result: MutableMap<Long, MutableList<WorkoutPhotoEntry>>
    ) {
        val idCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID)
        val wIdCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID)
        val fileCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_FILE_PATH)
        val timeCol = cursor.getColumnIndexOrThrow(
            WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_TAKEN_AT_MS
        )
        val latCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_LATITUDE)
        val lngCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_LONGITUDE)
        val capCol = cursor.getColumnIndexOrThrow(WorkoutSummariesDatabaseManager.WorkoutSummaries.PHOTO_CAPTION)

        while (cursor.moveToNext()) {
            val workoutId = cursor.getLong(wIdCol)
            val list = result.getOrPut(workoutId) { ArrayList() }
            val filePath = if (list.size < maxPerWorkout) cursor.getString(fileCol) else null
            if (filePath != null) {
                list.add(
                    WorkoutPhotoEntry(
                        id = cursor.getLong(idCol),
                        workoutId = workoutId,
                        filePath = filePath,
                        takenAtMs = if (cursor.isNull(timeCol)) null else cursor.getLong(timeCol),
                        latitude = if (cursor.isNull(latCol)) null else cursor.getDouble(latCol),
                        longitude = if (cursor.isNull(lngCol)) null else cursor.getDouble(lngCol),
                        caption = if (cursor.isNull(capCol)) null else cursor.getString(capCol)
                    )
                )
            }
        }
    }

    fun deletePhoto(context: Context, photoId: Long): Boolean {
        return WorkoutSummariesDatabaseManager.getInstance(context).deletePhoto(photoId)
    }

    fun deletePhotosForWorkout(context: Context, workoutId: Long): Boolean {
        return WorkoutSummariesDatabaseManager.getInstance(context).deletePhotosForWorkout(workoutId)
    }
}
