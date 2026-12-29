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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.atrainingtracker.database.SqliteSchemaUtils
import com.atrainingtracker.database.inTransaction
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import java.util.Locale

/**
 * Reconciles and merges duplicate equipment records across SportTypeLinks.db, WorkoutSummaries.db,
 * and Equipment.db using crash-safe Referencing-First non-nested transactions with exact snapshot
 * compensation (`REQ-SET-098.4`, `REQ-STB-048.3`, `ATT-6215`, `ATT-10135`).
 */
object EquipmentReconciliationHelper {

    private const val TAG = "EquipmentReconcile"
    private const val SPORT_LINK_TABLE = "SportTypeEquipmentLink"
    private const val COL_SPORT_TYPE_ID = "sport_type_id"
    private const val COL_EQUIPMENT_ID = "equipment_id"

    internal data class ReconciliationResult(
        val prunedCount: Int,
        val hadFailures: Boolean
    )

    private data class EquipmentRow(
        val id: Long,
        val name: String?,
        val sportType: String?,
        val frameType: Int,
        val stravaName: String?,
        val stravaId: String?,
        val retired: Int
    )

    private data class ConsolidatedAttributes(
        val name: String,
        val frameType: Int,
        val stravaName: String?,
        val stravaId: String?,
        val retired: Int
    )

    /**
     * Executes automatic deduplication in Referencing-First order (`SportTypeLinks.db` ->
     * `WorkoutSummaries.db` -> `Equipment.db` final commit) (`REQ-STB-048.3`).
     *
     * @return Number of duplicate rows pruned.
     */
    @JvmStatic
    @JvmOverloads
    fun reconcileDuplicates(
        context: Context,
        equipmentDb: SQLiteDatabase? = null,
        summariesDb: SQLiteDatabase? = null,
        sportTypeDb: SQLiteDatabase? = null
    ): Int = reconcileDuplicatesDetailed(context, equipmentDb, summariesDb, sportTypeDb).prunedCount

    internal fun reconcileDuplicatesDetailed(
        context: Context,
        equipmentDb: SQLiteDatabase? = null,
        summariesDb: SQLiteDatabase? = null,
        sportTypeDb: SQLiteDatabase? = null
    ): ReconciliationResult {
        val eDb = equipmentDb ?: openEquipmentDbOrNull(context)
        val allRows = if (eDb != null) readAllEquipmentRows(eDb) else null
        val duplicateGroups = if (allRows != null && allRows.size > 1) {
            groupDuplicates(allRows).filter { it.size > 1 }
        } else {
            emptyList()
        }
        val result = when {
            eDb == null || allRows == null -> ReconciliationResult(prunedCount = 0, hadFailures = true)
            duplicateGroups.isEmpty() -> ReconciliationResult(prunedCount = 0, hadFailures = false)
            else -> {
                val activeSportDb = sportTypeDb ?: openSportLinksDbOrNull(context)
                val activeSummariesDb = summariesDb ?: openSummariesDbOrNull(context)
                if (activeSportDb == null || activeSummariesDb == null) {
                    ReconciliationResult(prunedCount = 0, hadFailures = true)
                } else {
                    reconcileDuplicateGroups(eDb, activeSportDb, activeSummariesDb, duplicateGroups)
                }
            }
        }
        if (result.prunedCount > 0) notifyEquipmentObservers()
        return result
    }

    private fun reconcileDuplicateGroups(
        eDb: SQLiteDatabase, sportDb: SQLiteDatabase, summariesDb: SQLiteDatabase, groups: List<List<EquipmentRow>>
    ): ReconciliationResult {
        var totalPruned = 0; var hadFailures = false
        for (group in groups) {
            val pruned = reconcileSingleGroup(eDb, sportDb, summariesDb, group)
            if (pruned >= 0) totalPruned += pruned else hadFailures = true
        }
        return ReconciliationResult(prunedCount = totalPruned, hadFailures = hadFailures)
    }

    private fun openEquipmentDbOrNull(context: Context): SQLiteDatabase? = try {
        EquipmentDbHelper.getInstance(context).writableDatabase
    } catch (e: Exception) { Log.w(TAG, "Could not obtain writable Equipment.db", e); null }

    private fun openSummariesDbOrNull(context: Context): SQLiteDatabase? = try {
        WorkoutSummariesDatabaseManager.getInstance(context).database
    } catch (e: Exception) { Log.w(TAG, "Could not obtain WorkoutSummaries.db; aborting", e); null }

    private fun openSportLinksDbOrNull(context: Context): SQLiteDatabase? = try {
        SportTypeEquipmentLinkManager.getInstance(context).getDatabase()
    } catch (e: Exception) { Log.w(TAG, "Could not obtain SportTypeLinks.db; aborting", e); null }

    private fun readAllEquipmentRows(eDb: SQLiteDatabase): List<EquipmentRow>? = try {
        val rows = mutableListOf<EquipmentRow>()
        val cols = arrayOf(
            EquipmentDbHelper.C_ID, EquipmentDbHelper.NAME, EquipmentDbHelper.SPORT_TYPE,
            EquipmentDbHelper.FRAME_TYPE, EquipmentDbHelper.STRAVA_NAME,
            EquipmentDbHelper.STRAVA_ID, EquipmentDbHelper.RETIRED
        )
        eDb.query(EquipmentDbHelper.EQUIPMENT, cols, null, null, null, null, "${EquipmentDbHelper.C_ID} ASC")
            .use { c ->
                val idI = c.getColumnIndexOrThrow(EquipmentDbHelper.C_ID)
                val nameI = c.getColumnIndexOrThrow(EquipmentDbHelper.NAME)
                val sportI = c.getColumnIndexOrThrow(EquipmentDbHelper.SPORT_TYPE)
                val frameI = c.getColumnIndexOrThrow(EquipmentDbHelper.FRAME_TYPE)
                val sNameI = c.getColumnIndexOrThrow(EquipmentDbHelper.STRAVA_NAME)
                val sIdI = c.getColumnIndexOrThrow(EquipmentDbHelper.STRAVA_ID)
                val retiredI = c.getColumnIndexOrThrow(EquipmentDbHelper.RETIRED)
                while (c.moveToNext()) {
                    rows.add(
                        EquipmentRow(
                            c.getLong(idI), c.getString(nameI), c.getString(sportI),
                            c.getInt(frameI), c.getString(sNameI), c.getString(sIdI), c.getInt(retiredI)
                        )
                    )
                }
            }
        rows
    } catch (e: Exception) {
        Log.w(TAG, "Failed reading Equipment rows for deduplication", e)
        null
    }

    private fun reconcileSingleGroup(
        eDb: SQLiteDatabase, sportDb: SQLiteDatabase, summariesDb: SQLiteDatabase, group: List<EquipmentRow>
    ): Int {
        val canonicalRow = pickCanonicalRow(group)
        val canonicalId = canonicalRow.id
        val dupIds = group.filter { it.id != canonicalId }.map { it.id }
        val groupIds = listOf(canonicalId) + dupIds
        val consolidated = buildConsolidatedAttributes(group, canonicalRow)

        val sportSnapshot = runPhase1aSportLinks(sportDb, canonicalId, dupIds, groupIds)
        val affectedWorkouts = sportSnapshot?.let {
            runPhase1bWorkoutSummaries(summariesDb, sportDb, canonicalId, dupIds, groupIds, it)
        }
        return if (sportSnapshot == null || affectedWorkouts == null) -1 else runPhase2EquipmentCommit(
            eDb, summariesDb, sportDb, canonicalId, dupIds, groupIds, consolidated, affectedWorkouts, sportSnapshot
        )
    }

    private fun runPhase1aSportLinks(
        sportDb: SQLiteDatabase, canonicalId: Long, dupIds: List<Long>, groupIds: List<Long>
    ): List<Pair<Long, Long>>? = try {
        sportDb.inTransaction { sDb ->
            val snapshot = snapshotSportTypeLinks(sDb, groupIds)
            for (dupId in dupIds) migrateSportTypeLinks(sDb, canonicalId, dupId)
            snapshot
        }
    } catch (e: Exception) {
        Log.e(TAG, "Phase 1a (SportTypeLinks.db) failed for canonicalId=$canonicalId", e)
        null
    }

    private fun runPhase1bWorkoutSummaries(
        summariesDb: SQLiteDatabase, sportDb: SQLiteDatabase, canonicalId: Long,
        dupIds: List<Long>, groupIds: List<Long>, sportSnapshot: List<Pair<Long, Long>>
    ): List<Pair<Long, Long>>? = try {
        summariesDb.inTransaction { wDb ->
            val captured = snapshotAffectedWorkoutSummaries(wDb, dupIds)
            for (dupId in dupIds) {
                val values = ContentValues().apply {
                    put(WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID, canonicalId)
                }
                wDb.update(
                    WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                    values,
                    "${WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID} = ?",
                    arrayOf(dupId.toString())
                )
            }
            captured
        }
    } catch (e: Exception) {
        Log.e(TAG, "Phase 1b (WorkoutSummaries.db) failed for canonicalId=$canonicalId; compensating sDb", e)
        compensateSportTypeLinks(sportDb, groupIds, sportSnapshot)
        null
    }

    @Suppress("LongParameterList")
    private fun runPhase2EquipmentCommit(
        eDb: SQLiteDatabase, summariesDb: SQLiteDatabase, sportDb: SQLiteDatabase,
        canonicalId: Long, dupIds: List<Long>, groupIds: List<Long>,
        consolidated: ConsolidatedAttributes, affectedWorkouts: List<Pair<Long, Long>>,
        sportSnapshot: List<Pair<Long, Long>>
    ): Int = try {
        eDb.inTransaction { db ->
            for (dupId in dupIds) {
                migrateEquipmentLinks(db, canonicalId, dupId)
                migrateWheelCircumferenceHistory(db, canonicalId, dupId)
                FootPodCalibrationStore.migrateForDuplicateEquipment(db, canonicalId, dupId)
                db.delete(EquipmentDbHelper.EQUIPMENT, "${EquipmentDbHelper.C_ID} = ?", arrayOf(dupId.toString()))
            }
            db.update(
                EquipmentDbHelper.EQUIPMENT,
                toCanonicalContentValues(consolidated),
                "${EquipmentDbHelper.C_ID} = ?",
                arrayOf(canonicalId.toString())
            )
        }
        dupIds.size
    } catch (e: Exception) {
        Log.e(TAG, "Phase 2 (Equipment.db) failed for canonicalId=$canonicalId; compensating wDb & sDb", e)
        compensateWorkoutSummaries(summariesDb, affectedWorkouts)
        compensateSportTypeLinks(sportDb, groupIds, sportSnapshot)
        -1
    }

    private fun buildConsolidatedAttributes(
        group: List<EquipmentRow>,
        canonicalRow: EquipmentRow
    ): ConsolidatedAttributes {
        val stravaId = pickConsolidatedStravaId(group)
        val authenticStravaRow = group.firstOrNull { it.stravaId != null && it.stravaId == stravaId }
        val retired = when {
            authenticStravaRow != null && authenticStravaRow.retired == 1 -> 1
            group.any { it.retired == 0 } -> 0
            else -> 1
        }
        return ConsolidatedAttributes(
            name = pickConsolidatedName(group),
            frameType = group.map { it.frameType }.firstOrNull { it > 0 } ?: canonicalRow.frameType,
            stravaName = pickConsolidatedStravaName(group, stravaId),
            stravaId = stravaId,
            retired = retired
        )
    }

    private fun toCanonicalContentValues(attrs: ConsolidatedAttributes): ContentValues = ContentValues().apply {
        put(EquipmentDbHelper.NAME, attrs.name)
        put(EquipmentDbHelper.FRAME_TYPE, attrs.frameType)
        if (attrs.stravaName != null) put(EquipmentDbHelper.STRAVA_NAME, attrs.stravaName)
        else putNull(EquipmentDbHelper.STRAVA_NAME)
        if (attrs.stravaId != null) put(EquipmentDbHelper.STRAVA_ID, attrs.stravaId)
        else putNull(EquipmentDbHelper.STRAVA_ID)
        put(EquipmentDbHelper.RETIRED, attrs.retired)
    }

    private fun snapshotSportTypeLinks(db: SQLiteDatabase, groupIds: List<Long>): List<Pair<Long, Long>> {
        val rows = mutableListOf<Pair<Long, Long>>()
        for (chunk in SqliteSchemaUtils.chunkLongIdsAsStrings(groupIds)) {
            val ph = SqliteSchemaUtils.buildInPlaceholders(chunk.size)
            val sql = "SELECT $COL_SPORT_TYPE_ID, $COL_EQUIPMENT_ID FROM $SPORT_LINK_TABLE " +
                "WHERE $COL_EQUIPMENT_ID IN ($ph)"
            db.rawQuery(sql, chunk)
                .use { c -> while (c.moveToNext()) rows.add(c.getLong(0) to c.getLong(1)) }
        }
        return rows
    }

    private fun compensateSportTypeLinks(
        db: SQLiteDatabase, groupIds: List<Long>, snapshot: List<Pair<Long, Long>>
    ) {
        try {
            db.inTransaction { sDb ->
                for (chunk in SqliteSchemaUtils.chunkLongIdsAsStrings(groupIds)) {
                    val ph = SqliteSchemaUtils.buildInPlaceholders(chunk.size)
                    sDb.delete(SPORT_LINK_TABLE, "$COL_EQUIPMENT_ID IN ($ph)", chunk)
                }
                for ((sportTypeId, equipId) in snapshot) {
                    val cv = ContentValues().apply {
                        put(COL_SPORT_TYPE_ID, sportTypeId); put(COL_EQUIPMENT_ID, equipId)
                    }
                    sDb.insertWithOnConflict(SPORT_LINK_TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
        } catch (e: Exception) { Log.e(TAG, "Compensation failed for SportTypeLinks.db", e) }
    }

    private fun snapshotAffectedWorkoutSummaries(db: SQLiteDatabase, dupIds: List<Long>): List<Pair<Long, Long>> {
        val rows = mutableListOf<Pair<Long, Long>>()
        val table = WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE
        val idCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID
        val eqCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID
        for (chunk in SqliteSchemaUtils.chunkLongIdsAsStrings(dupIds)) {
            val ph = SqliteSchemaUtils.buildInPlaceholders(chunk.size)
            db.rawQuery("SELECT $idCol, $eqCol FROM $table WHERE $eqCol IN ($ph)", chunk)
                .use { c -> while (c.moveToNext()) rows.add(c.getLong(0) to c.getLong(1)) }
        }
        return rows
    }

    private fun compensateWorkoutSummaries(db: SQLiteDatabase, affectedWorkouts: List<Pair<Long, Long>>) {
        if (affectedWorkouts.isEmpty()) return
        try {
            val table = WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE
            val idCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.C_ID
            val eqCol = WorkoutSummariesDatabaseManager.WorkoutSummaries.EQUIPMENT_ID
            db.inTransaction { wDb ->
                for ((workoutId, oldEquipmentId) in affectedWorkouts) {
                    val cv = ContentValues().apply { put(eqCol, oldEquipmentId) }
                    wDb.update(table, cv, "$idCol = ?", arrayOf(workoutId.toString()))
                }
            }
        } catch (e: Exception) { Log.e(TAG, "Compensation failed for WorkoutSummaries.db", e) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun notifyEquipmentObservers() {
        try {
            com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
                .notifyEquipmentLinksChanged(null)
            com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
                .notifyCircumferenceHistoryChanged(null)
            com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
                .notifyFootPodCalibrationHistoryChanged(null)
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            // Non-fatal in headless JVM tests without initialized repository flow
        }
    }

    private fun normalizeSportCategory(sportType: String?, frameType: Int): String =
        if (sportType.equals("BIKE", ignoreCase = true) || frameType in 1..4) "BIKE" else "RUN"

    private fun groupDuplicates(rows: List<EquipmentRow>): List<List<EquipmentRow>> {
        val bySport = rows.groupBy { normalizeSportCategory(it.sportType, it.frameType) }
        val allClusters = mutableListOf<List<EquipmentRow>>()
        for ((_, sportRows) in bySport) {
            val visited = BooleanArray(sportRows.size)
            for (i in sportRows.indices) {
                if (visited[i]) continue
                val cluster = mutableListOf<EquipmentRow>()
                val queue = ArrayDeque<Int>()
                queue.add(i)
                visited[i] = true
                while (queue.isNotEmpty()) {
                    val curRow = sportRows[queue.removeFirst()]
                    cluster.add(curRow)
                    for (j in sportRows.indices) {
                        if (!visited[j] && isMatchingEquipment(curRow, sportRows[j])) {
                            visited[j] = true
                            queue.add(j)
                        }
                    }
                }
                allClusters.add(cluster)
            }
        }
        return allClusters
    }

    private fun isMatchingEquipment(a: EquipmentRow, b: EquipmentRow): Boolean {
        val namesA = listOfNotNull(a.name?.trim(), a.stravaName?.trim()).filter { it.isNotBlank() }
        val namesB = listOfNotNull(b.name?.trim(), b.stravaName?.trim()).filter { it.isNotBlank() }
        if (namesA.any { na -> namesB.any { nb -> na.equals(nb, ignoreCase = true) } }) return true
        val sidA = a.stravaId?.trim()
        val sidB = b.stravaId?.trim()
        if (sidA != null && namesB.any { it.equals(sidA, ignoreCase = true) }) return true
        if (sidB != null && namesA.any { it.equals(sidB, ignoreCase = true) }) return true
        return false
    }

    private fun pickCanonicalRow(group: List<EquipmentRow>): EquipmentRow =
        group.minByOrNull { it.id } ?: group.first()

    private fun pickConsolidatedName(group: List<EquipmentRow>): String {
        val candidateNames = group.flatMap { listOfNotNull(it.name?.trim(), it.stravaName?.trim()) }
            .filter { it.isNotBlank() }
        val sorted = candidateNames.sortedWith(
            compareByDescending<String> { s ->
                val hasUpper = s.any { it.isUpperCase() }
                val isAllUpper = s.all { !it.isLetter() || it.isUpperCase() }
                if (hasUpper && !isAllUpper) 2 else if (isAllUpper) 1 else 0
            }.thenBy { it.length }
        )
        return sorted.firstOrNull() ?: group.first().name ?: "Equipment"
    }

    private fun pickConsolidatedStravaId(group: List<EquipmentRow>): String? {
        val names = group.flatMap {
            listOfNotNull(
                it.name?.trim()?.lowercase(Locale.ROOT),
                it.stravaName?.trim()?.lowercase(Locale.ROOT)
            )
        }.toSet()
        return group.mapNotNull { it.stravaId?.trim() }
            .firstOrNull { it.isNotBlank() && it.lowercase(Locale.ROOT) !in names }
    }

    private fun pickConsolidatedStravaName(group: List<EquipmentRow>, authenticStravaId: String?): String? {
        if (authenticStravaId != null) {
            val matching = group.firstOrNull { it.stravaId?.trim() == authenticStravaId }
            if (matching?.stravaName?.isNotBlank() == true) return matching.stravaName.trim()
        }
        return group.mapNotNull { it.stravaName?.trim() }.firstOrNull { it.isNotBlank() }
    }

    private fun isConcreteWheelPosition(position: String?): Boolean {
        val trimmed = position?.trim() ?: return false
        return trimmed.isNotEmpty() && !trimmed.equals(WheelPosition.UNSPECIFIED.name, ignoreCase = true)
    }

    private fun queryEquipmentLinks(
        db: SQLiteDatabase,
        equipmentId: Long,
        hasWheelPos: Boolean
    ): List<Pair<Long, String?>> {
        val projection = if (hasWheelPos) {
            arrayOf(EquipmentDbHelper.ANT_DEVICE_ID, EquipmentDbHelper.WHEEL_POSITION)
        } else {
            arrayOf(EquipmentDbHelper.ANT_DEVICE_ID)
        }
        val links = mutableListOf<Pair<Long, String?>>()
        db.query(
            EquipmentDbHelper.LINKS, projection, "${EquipmentDbHelper.EQUIPMENT_ID} = ?",
            arrayOf(equipmentId.toString()), null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                links.add(cursor.getLong(0) to if (hasWheelPos) cursor.getString(1) else null)
            }
        }
        return links
    }

    private fun migrateEquipmentLinks(db: SQLiteDatabase, canonicalId: Long, duplicateId: Long) {
        val hasWheelPos = SqliteSchemaUtils.getTableColumnNames(db, EquipmentDbHelper.LINKS)
            .contains(EquipmentDbHelper.WHEEL_POSITION)
        val canonicalPositions = LinkedHashMap<Long, String?>()
        for ((devId, pos) in queryEquipmentLinks(db, canonicalId, hasWheelPos)) {
            if (!canonicalPositions.containsKey(devId) || isConcreteWheelPosition(pos)) {
                canonicalPositions[devId] = pos
            }
        }
        for ((devId, dupPos) in queryEquipmentLinks(db, duplicateId, hasWheelPos)) {
            mergeSingleEquipmentLink(db, canonicalId, devId, dupPos, hasWheelPos, canonicalPositions)
        }
        db.delete(EquipmentDbHelper.LINKS, "${EquipmentDbHelper.EQUIPMENT_ID} = ?", arrayOf(duplicateId.toString()))
    }

    private fun mergeSingleEquipmentLink(
        db: SQLiteDatabase, canonicalId: Long, devId: Long, dupPos: String?,
        hasWheelPos: Boolean, canonicalPositions: MutableMap<Long, String?>
    ) {
        if (!canonicalPositions.containsKey(devId)) {
            val cv = ContentValues().apply {
                put(EquipmentDbHelper.EQUIPMENT_ID, canonicalId)
                put(EquipmentDbHelper.ANT_DEVICE_ID, devId)
                if (hasWheelPos) {
                    val effective = dupPos?.trim()?.takeIf { it.isNotEmpty() } ?: WheelPosition.UNSPECIFIED.name
                    put(EquipmentDbHelper.WHEEL_POSITION, effective)
                }
            }
            db.insertWithOnConflict(EquipmentDbHelper.LINKS, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            canonicalPositions[devId] = dupPos
            return
        }
        val upgradePos = hasWheelPos &&
            !isConcreteWheelPosition(canonicalPositions[devId]) &&
            isConcreteWheelPosition(dupPos)
        if (upgradePos) {
            val updateCv = ContentValues().apply { put(EquipmentDbHelper.WHEEL_POSITION, dupPos!!.trim()) }
            db.update(
                EquipmentDbHelper.LINKS, updateCv,
                "${EquipmentDbHelper.EQUIPMENT_ID} = ? AND ${EquipmentDbHelper.ANT_DEVICE_ID} = ?",
                arrayOf(canonicalId.toString(), devId.toString())
            )
            canonicalPositions[devId] = dupPos
        }
    }

    private fun migrateWheelCircumferenceHistory(db: SQLiteDatabase, canonicalId: Long, duplicateId: Long) {
        val cols = SqliteSchemaUtils.getTableColumnNames(db, EquipmentDbHelper.TABLE_WHEEL_CIRCUMFERENCE_HISTORY)
        if (!cols.contains(EquipmentDbHelper.C_HISTORY_EQUIPMENT_ID)) return
        val cv = ContentValues().apply { put(EquipmentDbHelper.C_HISTORY_EQUIPMENT_ID, canonicalId) }
        db.update(
            EquipmentDbHelper.TABLE_WHEEL_CIRCUMFERENCE_HISTORY,
            cv,
            "${EquipmentDbHelper.C_HISTORY_EQUIPMENT_ID} = ?",
            arrayOf(duplicateId.toString())
        )
    }

    private fun migrateSportTypeLinks(db: SQLiteDatabase, canonicalId: Long, duplicateId: Long) {
        val existingSportIds = mutableSetOf<Long>()
        db.rawQuery(
            "SELECT $COL_SPORT_TYPE_ID FROM $SPORT_LINK_TABLE WHERE $COL_EQUIPMENT_ID = ?",
            arrayOf(canonicalId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) existingSportIds.add(cursor.getLong(0))
        }

        val dupSportIds = mutableListOf<Long>()
        db.rawQuery(
            "SELECT $COL_SPORT_TYPE_ID FROM $SPORT_LINK_TABLE WHERE $COL_EQUIPMENT_ID = ?",
            arrayOf(duplicateId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) dupSportIds.add(cursor.getLong(0))
        }

        for (sId in dupSportIds) {
            if (sId !in existingSportIds) {
                val cv = ContentValues().apply {
                    put(COL_SPORT_TYPE_ID, sId)
                    put(COL_EQUIPMENT_ID, canonicalId)
                }
                db.insertWithOnConflict(SPORT_LINK_TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                existingSportIds.add(sId)
            }
        }
        db.delete(SPORT_LINK_TABLE, "$COL_EQUIPMENT_ID = ?", arrayOf(duplicateId.toString()))
    }
}
