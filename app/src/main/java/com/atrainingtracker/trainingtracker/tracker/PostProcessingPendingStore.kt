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

package com.atrainingtracker.trainingtracker.tracker

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator.PostProcessingRequest
import org.json.JSONObject

/** Injectable persistence boundary for `POST_PROCESSING_PENDING` durability (`REQ-WKO-044.2`). */
interface PostProcessingPendingStoreContract {
    fun markMinimalPending(context: Context, workoutId: Long, baseFileName: String?)
    fun save(context: Context, record: PostProcessingPendingStore.PendingRecord)
    fun updateDeferredExport(context: Context, workoutId: Long, syncToHealthConnect: Boolean?)
    fun clearTrimAnchor(context: Context, workoutId: Long)
    fun incrementRecoveryAttempts(context: Context, workoutId: Long): Int
    fun remove(context: Context, workoutId: Long)
    fun loadAll(context: Context): List<PostProcessingPendingStore.PendingRecord>
}

/**
 * Durable `SharedPreferences`-backed store for `POST_PROCESSING_PENDING` workout entries
 * (`REQ-WKO-044.2`, `ATT-9943`). All RMW mutations serialize under [storeLock] off the Main Looper.
 */
@Suppress("TooGenericExceptionCaught")
object PostProcessingPendingStore : PostProcessingPendingStoreContract {

    private const val TAG = "PostProcPendingStore"
    internal const val PREFS_NAME = "att_post_processing_pending"
    internal const val KEY_PREFIX = "pending_"
    const val MAX_RECOVERY_ATTEMPTS = 3

    private const val F_WORKOUT_ID = "workoutId"
    private const val F_BASE_FILE_NAME = "baseFileName"
    private const val F_H10_ARMED = "h10Armed"
    private const val F_H10_START_MS = "h10StartMs"
    private const val F_H10_TOKEN = "h10ArmedToken"
    private const val F_VERITY_ARMED = "verityArmed"
    private const val F_VERITY_START_MS = "verityStartMs"
    private const val F_VERITY_TOKEN = "verityArmedToken"
    private const val F_ERTS_ENABLED = "ertsEnabled"
    private const val F_WORKOUT_END_MS = "workoutEndMs"
    private const val F_TRIM_ANCHOR = "trimToAnchor"
    private const val F_ANCHOR_TS = "timestampMs"
    private const val F_ANCHOR_ACTIVE_S = "activeTimeS"
    private const val F_ANCHOR_TOTAL_S = "totalTimeS"
    private const val F_ANCHOR_DIST_M = "totalDistanceM"
    private const val F_PHYS_RECOMPUTE = "physiologyRecomputePending"
    private const val F_BANAL_SPORT = "banalSportType"
    private const val F_USER_SPORT = "userSelectedSportType"
    private const val F_USER_SPORT_ID = "userSelectedSportTypeId"
    private const val F_META_DEFERRED = "metadataDeferredToPostTrim"
    private const val F_DEFERRED_EXPORT = "deferredExportPending"
    private const val F_SYNC_HC = "syncToHealthConnect"
    private const val F_RECOVERY_ATTEMPTS = "recoveryAttempts"

    private val storeLock = Any()

    data class PendingRecord(
        val request: PostProcessingRequest,
        val deferredExportPending: Boolean = false,
        val syncToHealthConnect: Boolean? = null,
        val recoveryAttempts: Int = 0
    )

    internal fun keyFor(workoutId: Long): String = "$KEY_PREFIX$workoutId"

    fun serialize(record: PendingRecord): String {
        val req = record.request
        return JSONObject().apply {
            put(F_WORKOUT_ID, req.workoutId)
            if (req.baseFileName != null) put(F_BASE_FILE_NAME, req.baseFileName)
            put(F_H10_ARMED, req.h10Armed)
            put(F_H10_START_MS, req.h10StartMs)
            put(F_H10_TOKEN, req.h10ArmedToken)
            put(F_VERITY_ARMED, req.verityArmed)
            put(F_VERITY_START_MS, req.verityStartMs)
            put(F_VERITY_TOKEN, req.verityArmedToken)
            put(F_ERTS_ENABLED, req.ertsEnabled)
            put(F_WORKOUT_END_MS, req.workoutEndMs)
            put(F_PHYS_RECOMPUTE, req.physiologyRecomputePending)
            if (req.banalSportType != BSportType.UNKNOWN) put(F_BANAL_SPORT, req.banalSportType.name)
            req.userSelectedSportType?.let { put(F_USER_SPORT, it.name) }
            if (req.userSelectedSportTypeId > 0L) put(F_USER_SPORT_ID, req.userSelectedSportTypeId)
            if (req.metadataDeferredToPostTrim) put(F_META_DEFERRED, true)
            req.trimToAnchor?.let { a ->
                put(
                    F_TRIM_ANCHOR,
                    JSONObject()
                        .put(F_ANCHOR_TS, a.timestampMs).put(F_ANCHOR_ACTIVE_S, a.activeTimeS)
                        .put(F_ANCHOR_TOTAL_S, a.totalTimeS).put(F_ANCHOR_DIST_M, a.totalDistanceM)
                )
            }
            put(F_DEFERRED_EXPORT, record.deferredExportPending)
            if (record.syncToHealthConnect != null) put(F_SYNC_HC, record.syncToHealthConnect)
            put(F_RECOVERY_ATTEMPTS, record.recoveryAttempts)
        }.toString()
    }

    fun deserialize(json: String): PendingRecord? = try {
        val obj = JSONObject(json)
        val workoutId = if (obj.has(F_WORKOUT_ID)) obj.getLong(F_WORKOUT_ID) else -1L
        if (workoutId <= 0L) null else parseValidRecord(obj, workoutId)
    } catch (_: Throwable) { null }

    private fun parseValidRecord(obj: JSONObject, workoutId: Long): PendingRecord {
        val baseFileName = obj.takeIf { it.has(F_BASE_FILE_NAME) && !it.isNull(F_BASE_FILE_NAME) }
            ?.getString(F_BASE_FILE_NAME)
        val anchor = obj.optJSONObject(F_TRIM_ANCHOR)?.let { a ->
            MultisportTelemetryAnchor(
                a.optLong(F_ANCHOR_TS, 0L), a.optInt(F_ANCHOR_ACTIVE_S, 0),
                a.optInt(F_ANCHOR_TOTAL_S, 0), a.optDouble(F_ANCHOR_DIST_M, 0.0)
            )
        }
        val h10 = obj.optBoolean(F_H10_ARMED, false)
        val verity = obj.optBoolean(F_VERITY_ARMED, false)
        val syncHc = if (obj.has(F_SYNC_HC) && !obj.isNull(F_SYNC_HC)) obj.getBoolean(F_SYNC_HC) else null
        val banalSport = parseBSportTypeOrNull(obj, F_BANAL_SPORT) ?: BSportType.UNKNOWN
        val userSport = parseBSportTypeOrNull(obj, F_USER_SPORT)
        return PendingRecord(
            request = PostProcessingRequest(
                workoutId = workoutId,
                baseFileName = baseFileName,
                h10Armed = h10,
                h10StartMs = obj.optLong(F_H10_START_MS, 0L),
                h10ArmedToken = obj.optLong(F_H10_TOKEN, 0L),
                verityArmed = verity,
                verityStartMs = obj.optLong(F_VERITY_START_MS, 0L),
                verityArmedToken = obj.optLong(F_VERITY_TOKEN, 0L),
                ertsEnabled = obj.optBoolean(F_ERTS_ENABLED, false),
                workoutEndMs = obj.optLong(F_WORKOUT_END_MS, 0L),
                trimToAnchor = anchor,
                physiologyRecomputePending = obj.optBoolean(F_PHYS_RECOMPUTE, false),
                banalSportType = banalSport,
                userSelectedSportType = userSport,
                userSelectedSportTypeId = obj.optLong(F_USER_SPORT_ID, -1L),
                metadataDeferredToPostTrim = obj.optBoolean(F_META_DEFERRED, false)
            ),
            deferredExportPending = obj.optBoolean(F_DEFERRED_EXPORT, false),
            syncToHealthConnect = syncHc,
            recoveryAttempts = obj.optInt(F_RECOVERY_ATTEMPTS, 0).coerceAtLeast(0)
        )
    }

    private fun parseBSportTypeOrNull(obj: JSONObject, key: String): BSportType? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.optString(key, "")
        return BSportType.entries.firstOrNull { it.name == raw }
    }

    override fun markMinimalPending(context: Context, workoutId: Long, baseFileName: String?) =
        synchronized(storeLock) {
        val prefs = if (workoutId > 0L) safeGetPrefs(context) else null
        val key = keyFor(workoutId)
        if (prefs != null && !prefs.contains(key)) {
            val minimal = PendingRecord(
                PostProcessingRequest(workoutId, baseFileName, false, 0L, 0L, false, 0L, 0L, false)
            )
            safeCommit(prefs) { putString(key, serialize(minimal)) }
        }
    }

    override fun save(context: Context, record: PendingRecord) = synchronized(storeLock) {
        val prefs = (if (record.request.workoutId > 0L) safeGetPrefs(context) else null) ?: return@synchronized
        val key = keyFor(record.request.workoutId)
        val existing = prefs.getString(key, null)?.let { deserialize(it) }
        val merged = if (existing?.deferredExportPending == true && !record.deferredExportPending) {
            record.copy(deferredExportPending = true, syncToHealthConnect = existing.syncToHealthConnect)
        } else {
            record
        }
        safeCommit(prefs) { putString(key, serialize(merged)) }
    }

    override fun updateDeferredExport(context: Context, workoutId: Long, syncToHealthConnect: Boolean?) =
        updateExisting(context, workoutId) {
            it.copy(deferredExportPending = true, syncToHealthConnect = syncToHealthConnect)
        }

    override fun clearTrimAnchor(context: Context, workoutId: Long) = updateExisting(context, workoutId) { existing ->
        if (existing.request.trimToAnchor != null || existing.request.metadataDeferredToPostTrim) {
            existing.copy(request = existing.request.copy(trimToAnchor = null, metadataDeferredToPostTrim = false))
        } else {
            null
        }
    }

    override fun incrementRecoveryAttempts(context: Context, workoutId: Long): Int {
        var nextAttempts = 0
        updateExisting(context, workoutId) { existing ->
            nextAttempts = existing.recoveryAttempts + 1
            existing.copy(recoveryAttempts = nextAttempts)
        }
        return nextAttempts
    }

    override fun remove(context: Context, workoutId: Long) = synchronized(storeLock) {
        val prefs = if (workoutId > 0L) safeGetPrefs(context) else null
        if (prefs != null) safeCommit(prefs) { remove(keyFor(workoutId)) }
    }

    override fun loadAll(context: Context): List<PendingRecord> = synchronized(storeLock) {
        val prefs = safeGetPrefs(context)
        val entries = prefs?.let { p -> try { p.all } catch (_: Throwable) { null } } ?: return emptyList()
        val valid = mutableListOf<PendingRecord>()
        val corruptKeys = mutableListOf<String>()
        for ((key, raw) in entries) {
            if (!key.startsWith(KEY_PREFIX)) continue
            val parsed = (raw as? String)?.let { deserialize(it) }
            if (parsed != null) valid.add(parsed) else corruptKeys.add(key)
        }
        if (corruptKeys.isNotEmpty()) {
            safeWarn("Evicting ${corruptKeys.size} corrupted POST_PROCESSING_PENDING key(s): $corruptKeys")
            safeCommit(prefs) { corruptKeys.forEach { remove(it) } }
        }
        valid.sortedBy { it.request.workoutId }
    }

    private inline fun updateExisting(context: Context, workoutId: Long, transform: (PendingRecord) -> PendingRecord?) =
        synchronized(storeLock) {
            val prefs = if (workoutId > 0L) safeGetPrefs(context) else null
            val key = keyFor(workoutId)
            val existing = prefs?.getString(key, null)?.let { deserialize(it) } ?: return@synchronized
            val updated = transform(existing) ?: return@synchronized
            safeCommit(prefs) { putString(key, serialize(updated)) }
        }

    private fun safeGetPrefs(context: Context): SharedPreferences? = try {
        (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) { null }

    private fun safeCommit(prefs: SharedPreferences, block: SharedPreferences.Editor.() -> Unit) {
        try {
            prefs.edit()?.apply(block)?.commit()
        } catch (t: Throwable) {
            safeWarn("Failed committing POST_PROCESSING_PENDING store edit: ${t.message}")
        }
    }

    private fun safeWarn(message: String) {
        try { Log.w(TAG, message) } catch (_: RuntimeException) { /* Plain JVM tests */ }
    }
}
