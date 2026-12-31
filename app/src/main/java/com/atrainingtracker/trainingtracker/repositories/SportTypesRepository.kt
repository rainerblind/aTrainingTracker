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
import com.atrainingtracker.banalservice.database.SportTypeRow
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.ClusterSportTypePort
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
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

/**
 * Pure domain representation of an equipment option linkable to a sport type (`REQ-SET-147.5`).
 */
data class SportTypeEquipmentOption(
    val id: Long,
    val name: String
)

/** Encapsulates sport-type save fields (`REQ-SET-147.5`, `REQ-MAP-084.1`). */
data class SportTypeSaveRequest(
    val id: Long,
    val name: String,
    val bSportType: BSportType,
    val minSpeed: Double,
    val maxSpeed: Double,
    val stravaName: String?,
    val tcxName: String,
    val gcName: String,
    val gcSubSport: String,
    val linkedEquipmentIds: List<Long>,
    val osmRenderTheme: String? = null,
    val updateOsmRenderTheme: Boolean = false
)

class SportTypesRepository private constructor(private val context: Context) {

    private val sportTypeDatabaseManager get() = SportTypeDatabaseManager.getInstance(context)
    private val sportTypeLinksManager by lazy { SportTypeEquipmentLinkManager.getInstance(context) }
    private val equipmentDbHelper get() = EquipmentDbHelper.getInstance(context)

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
     * Resolves active non-placeholder sport types strictly belonging to [bSportType]
     * (`REQ-TRK-104.1`, `REQ-MIG-044`). Unlike [getSportTypes], [BSportType.UNKNOWN] returns only
     * `UNKNOWN` ("Other") sports rather than all sports, and [BSportType.CONFLICT] returns empty.
     */
    fun getSportTypesForBaseSport(bSportType: BSportType): List<SimpleSportTypeInfo> =
        if (bSportType == BSportType.CONFLICT) {
            emptyList()
        } else {
            getSportTypes(bSportType).filter { it.bSportType == bSportType }
        }

    /**
     * Resolves sport type IDs matching sport type and average speed (REQ-TRK-066.2).
     */
    fun getSportTypesIdList(sportType: BSportType, avgSpd: Double): List<Long>? =
        sportTypeDatabaseManager.getSportTypesIdList(sportType, avgSpd)

    /**
     * Resolves whether the specified sport type represents an indoor activity in a single SQLite query
     * (`REQ-TRK-077.1`, `REQ-SET-147.1`).
     */
    fun isIndoorSportType(sportId: Long): Boolean {
        val names = sportTypeDatabaseManager.getSportTypeIndoorNames(sportId)
        return names.any { isIndoorName(it) }
    }

    /** Returns all persisted sport-type rows ordered by `MIN_AVG_SPEED ASC` (`REQ-SET-147.5`). */
    fun getAllSportTypeRows(): List<SportTypeRow> {
        return sportTypeDatabaseManager.allSportTypeRecords
    }

    /** Returns true when [id] is a user-deletable custom sport type (`REQ-SET-147.1`, `REQ-SET-147.5`). */
    fun canDelete(id: Long): Boolean {
        return SportTypeDatabaseManager.canDelete(id)
    }

    /** Returns active linkable equipment options for [bSportType] (`REQ-SET-147.1`, `REQ-SET-147.5`). */
    fun getAvailableEquipment(bSportType: BSportType): List<SportTypeEquipmentOption> =
        equipmentDbHelper.getEquipmentItems(bSportType, true).map { SportTypeEquipmentOption(it.id, it.name) }

    /** Returns linked equipment IDs for [sportTypeId] (`REQ-SET-147.5`). */
    fun getLinkedEquipmentIds(sportTypeId: Long): List<Long> =
        sportTypeLinksManager.getEquipmentIdsForSport(sportTypeId)

    /** Resolves display names for [equipmentIds] (`REQ-SET-147.5`). */
    fun getEquipmentNamesByIds(equipmentIds: List<Long>): List<String> =
        equipmentIds.filter { it > 0 }.mapNotNull { equipmentDbHelper.getEquipmentNameFromId(it) }

    /**
     * Persists a sport type (updating `osmRenderTheme` when [SportTypeSaveRequest.updateOsmRenderTheme]
     * is `true`, otherwise preserving existing `osmRenderTheme`) and its equipment links
     * (`REQ-SET-147.5`, `REQ-MAP-084.1`).
     */
    fun saveSportType(req: SportTypeSaveRequest): Long {
        val actualId = if (req.updateOsmRenderTheme) {
            sportTypeDatabaseManager.updateSportTypeFull(
                req.id, req.name, req.bSportType, req.minSpeed, req.maxSpeed,
                req.stravaName, req.tcxName, req.gcName, req.gcSubSport,
                true, req.osmRenderTheme
            )
        } else {
            sportTypeDatabaseManager.updateSportTypeWithGcSubSport(
                req.id, req.name, req.bSportType, req.minSpeed, req.maxSpeed,
                req.stravaName, req.tcxName, req.gcName, req.gcSubSport
            )
        }
        if (actualId != -1L) {
            sportTypeLinksManager.updateLinksForSportType(actualId, req.linkedEquipmentIds)
        }
        return actualId
    }

    /**
     * Deletes a custom sport type and its equipment links strictly when [canDelete] permits deletion
     * (`REQ-SET-147.1`, `REQ-SET-147.5`). Never wipes equipment links of built-in system sport types.
     */
    fun deleteSportTypeIfAllowed(id: Long): Boolean {
        if (!canDelete(id)) return false
        sportTypeDatabaseManager.delete(id)
        sportTypeLinksManager.updateLinksForSportType(id, emptyList())
        return true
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
        private const val TAG = "SportTypesRepository"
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
        @Suppress("TooGenericExceptionCaught")
        fun notifySportTypesChanged() {
            try {
                _sportTypesChanged.tryEmit(Unit)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                if (DEBUG) Log.w(TAG, "Failed to emit sportTypesChanged event: ${e.message}")
            }
        }

        // The single, volatile instance of the repository.
        // @Volatile guarantees that writes to this field are immediately visible to other threads.
        @Volatile
        private var INSTANCE: SportTypesRepository? = null

        init {
            PersistencePortBootstrap.registerSportTypePorts()
        }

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
        @Suppress("TooGenericExceptionCaught")
        fun getInstance(context: Context): SportTypesRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = try {
                        context.applicationContext ?: context
                    } catch (e: Exception) {
                        e.rethrowIfCancellation()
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
            if (newInstance != null) {
                ClusterPersistencePorts.registerSportTypePortProvider {
                    object : ClusterSportTypePort {
                        override fun getBSportType(sportId: Long): BSportType = newInstance.getBSportType(sportId)
                    }
                }
            } else {
                ClusterPersistencePorts.registerSportTypePortProvider(null)
            }
            _sportTypesChanged = MutableSharedFlow(
                replay = 0,
                extraBufferCapacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            )
        }
    }
}
