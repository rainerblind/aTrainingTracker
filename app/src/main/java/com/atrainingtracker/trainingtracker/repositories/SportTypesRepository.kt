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

package com.atrainingtracker.trainingtracker.repositories

import android.app.Application
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.trainingtracker.TrainingApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Domain representation of basic sport type identification and mapping (REQ-UI-511.1).
 */
data class SimpleSportTypeInfo(
    val id: Long,
    val name: String,
    val bSportType: BSportType
)

class SportTypesRepository private constructor(private val context: Context) :
    CoroutineScope {


    private val job = SupervisorJob()
    override val coroutineContext = Dispatchers.IO + job

    private val sportTypeDatabaseManager get() = SportTypeDatabaseManager.getInstance(context)

    val sportTypesList: List<SimpleSportTypeInfo>
        get() = sportTypeDatabaseManager.getSportTypes(BSportType.UNKNOWN).map {
            SimpleSportTypeInfo(it.id, it.name, it.bSportType)
        }

    /**
     * Resolves localized UI display name for sport type id (REQ-UI-507.5).
     */
    fun getUIName(sportId: Long): String =
        sportTypeDatabaseManager.getUIName(sportId) ?: ""

    /**
     * Resolves base sport type for sport type id (REQ-UI-507.5).
     */
    fun getBSportType(sportId: Long): BSportType = sportTypeDatabaseManager.getBSportType(sportId)

    /**
     * Resolves TCX activity name for sport type id (REQ-DAT-041.4).
     */
    fun getTcxName(sportId: Long): String? = sportTypeDatabaseManager.getTcxName(sportId)

    /**
     * Resolves Strava sport type name for sport type id (REQ-DAT-041.3).
     */
    fun getStravaName(sportId: Long): String? = sportTypeDatabaseManager.getStravaName(sportId)

    /**
     * Resolves sport type ID from Strava activity type name (REQ-DAT-041.3).
     */
    fun getSportTypeIdFromStravaName(stravaName: String?): Long = sportTypeDatabaseManager.getSportTypeIdFromStravaName(stravaName)

    /**
     * Resolves list of sport types matching [bSportType] (or all if null) (REQ-UI-507.5, REQ-UI-511.1).
     */
    fun getSportTypes(bSportType: BSportType?): List<SimpleSportTypeInfo> =
        sportTypeDatabaseManager.getSportTypes(bSportType).map {
            SimpleSportTypeInfo(it.id, it.name, it.bSportType)
        }

    /**
     * Resolves sport type IDs matching sport type and average speed (REQ-TRK-066.2).
     */
    fun getSportTypesIdList(sportType: BSportType, avgSpd: Double): List<Long>? =
        sportTypeDatabaseManager.getSportTypesIdList(sportType, avgSpd)

    /**
     * Resolves whether the specified sport type represents an indoor activity (REQ-TRK-077.1).
     */
    fun isIndoorSportType(sportId: Long): Boolean {
        val uiName = getUIName(sportId)
        val tcxName = getTcxName(sportId)
        val stravaName = getStravaName(sportId)
        return isIndoorName(uiName) || isIndoorName(tcxName) || isIndoorName(stravaName)
    }

    /**
     * Resolves GoldenCheetah activity name for sport type id (REQ-SET-107.4).
     */
    fun getGcName(sportId: Long): String? {
        return sportTypeDatabaseManager.getGcName(sportId)
    }

    /**
     * Resolves persisted GoldenCheetah SubSport override for [sportId], or `""` when unset/missing
     * (`REQ-SET-143.1`).
     */
    fun getGcSubSport(sportId: Long): String {
        return normalizeSubSport(sportTypeDatabaseManager.getGcSubSport(sportId))
    }

    private fun normalizeSubSport(value: String?): String = value.orEmpty()

    /**
     * Persists a trimmed GoldenCheetah SubSport override for [sportId] (`null`/blank clears to
     * `""`) and triggers [sportTypesChanged] on mutation (`REQ-SET-143.1`).
     */
    fun updateGcSubSport(sportId: Long, gcSubSport: String?): Boolean {
        return sportTypeDatabaseManager.updateGcSubSport(sportId, gcSubSport)
    }

    /**
     * Resolves persisted Tier-1 Offline OSM render theme preset name for [sportId], or `null`
     * when inheriting from `BSportType` or missing (`REQ-MAP-082.1`).
     */
    fun getOsmRenderTheme(sportId: Long): String? {
        return sportTypeDatabaseManager.getOsmRenderTheme(sportId)
    }

    /**
     * Persists a nullable Tier-1 Offline OSM render theme preset name for [sportId] (`null`
     * inherits from `BSportType`) and triggers [sportTypesChanged] (`REQ-MAP-082.1`).
     */
    fun updateOsmRenderTheme(sportId: Long, osmRenderTheme: String?): Boolean {
        return sportTypeDatabaseManager.updateOsmRenderTheme(sportId, osmRenderTheme)
    }

    /**
     * Returns true if an active Swimming sport type is already present in SportType.db (REQ-SET-107.2).
     */
    fun isSwimSportTypeActivated(): Boolean {
        return sportTypeDatabaseManager.isSwimSportTypeActivated()
    }

    /**
     * Idempotently ensures the localized Swimming sport type exists in SportType.db,
     * returning the existing or newly created sport type ID (REQ-SET-107.2).
     */
    fun ensureSwimSportTypeExists(): Long {
        return sportTypeDatabaseManager.ensureSwimSportTypeExists()
    }

    companion object {
        private val TAG = "SportTypesRepository"
        private val DEBUG = TrainingApplication.getDebug(true)

        /**
         * Returns true if the sport type name contains common indoor keywords (case-insensitive) (REQ-TRK-077.1).
         */
        @JvmStatic
        fun isIndoorName(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            val lower = name.lowercase(java.util.Locale.ROOT)
            return lower.contains("indoor")
                    || lower.contains("trainer")
                    || lower.contains("rolle")
                    || lower.contains("treadmill")
                    || lower.contains("laufband")
                    || lower.contains("spinning")
                    || lower.contains("ergometer")
                    || lower.contains("stationary")
        }

        @Volatile
        private var _sportTypesChanged = MutableSharedFlow<Unit>(
            replay = 0,
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        /**
         * Reactive event stream emitted whenever SportType.db is mutated
         * (e.g. Swimming activation, custom sport creation/edit/deletion, reconciliation) (REQ-SET-134.1).
         */
        @JvmStatic
        val sportTypesChanged: SharedFlow<Unit>
            get() = _sportTypesChanged.asSharedFlow()

        /**
         * Dispatches a sport-type mutation notification across active ViewModels and Compose pickers (REQ-SET-134.1).
         */
        @JvmStatic
        fun notifySportTypesChanged() {
            try {
                _sportTypesChanged.tryEmit(Unit)
            } catch (t: Throwable) {
                if (DEBUG) Log.w(TAG, "Failed to emit sportTypesChanged event: ${t.message}")
            }
        }

        // The single, volatile instance of the repository.
        // @Volatile guarantees that writes to this field are immediately visible to other threads.
        @Volatile
        private var INSTANCE: SportTypesRepository? = null

        /**
         * Gets the singleton instance of the SportTypesRepository.
         *
         * @param context The context, needed to create the instance for the first time.
         * @return The single instance of SportTypesRepository.
         */
        @JvmStatic
        fun getInstance(application: Application): SportTypesRepository {
            return getInstance(application as Context)
        }

        @JvmStatic
        fun getInstance(context: Context): SportTypesRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = try {
                        context.applicationContext ?: context
                    } catch (_: Throwable) {
                        context
                    }
                    SportTypesRepository(appContext).also { INSTANCE = it }
                }
            }
        }

        /**
         * Resolves canonical sport type ID for a base sport type (REQ-UI-507.5).
         */
        @JvmStatic
        fun getSportTypeId(bSportType: BSportType): Long = SportTypeDatabaseManager.getSportTypeId(bSportType)

        /**
         * Resolves default sport type ID (REQ-TRK-066.2).
         */
        @JvmStatic
        fun getDefaultSportTypeId(): Long = SportTypeDatabaseManager.getDefaultSportTypeId()

        @androidx.annotation.VisibleForTesting
        fun resetForTesting(newInstance: SportTypesRepository? = null) {
            INSTANCE = newInstance
            _sportTypesChanged = MutableSharedFlow(
                replay = 0,
                extraBufferCapacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            )
        }
    }

}