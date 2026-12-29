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

package com.atrainingtracker.trainingtracker.ui.components.export

import android.content.Context
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.ExportStatusDatabaseManager
import com.atrainingtracker.trainingtracker.helpers.formatListAsString

/**
 * Single authoritative UI formatter for workout export status groups and per-format details
 * (`REQ-EXP-018.2`, `REQ-EXP-060.1`, `REQ-EXP-060.4`).
 */
class ExportStatusDataProvider(private val context: Context) {

    /**
     * Collects all export rows for [fileBaseName] and creates UI group data for [exportType].
     */
    fun createGroupData(fileBaseName: String, exportType: ExportType): ExportStatusGroupData {
        val allEntries = ExportStatusRepository.getInstance(context).getExportStatusEntries(fileBaseName)
        return createGroupDataFromEntries(exportType, allEntries)
    }

    /**
     * Performs a single repository fetch for [fileBaseName] and builds all active groups in
     * canonical [ORDERED_EXPORT_TYPES] order (`REQ-EXP-060.2`, `REQ-EXP-060.3`).
     */
    fun createOrderedGroupDataList(fileBaseName: String): List<ExportStatusGroupData> {
        val allEntries = ExportStatusRepository.getInstance(context).getExportStatusEntries(fileBaseName)
        return ORDERED_EXPORT_TYPES
            .map { type -> createGroupDataFromEntries(type, allEntries) }
            .filter { it.hasContent }
    }

    /**
     * Builds all active UI export groups from pre-loaded [allRows] in canonical
     * [ORDERED_EXPORT_TYPES] order without executing SQLite queries (`REQ-EXP-060.4`).
     */
    fun createOrderedGroupDataList(
        allRows: List<ExportStatusDatabaseManager.ExportRow>
    ): List<ExportStatusGroupData> {
        return ORDERED_EXPORT_TYPES
            .map { type -> createGroupDataFromRows(type, allRows) }
            .filter { it.hasContent }
    }

    /**
     * Builds UI group data from pre-loaded domain [ExportStatusEntry] rows without executing SQLite queries.
     */
    fun createGroupDataFromEntries(
        exportType: ExportType,
        preloadedEntries: List<ExportStatusEntry>
    ): ExportStatusGroupData {
        val mapped = preloadedEntries.map {
            ExportStatusDatabaseManager.ExportRow(it.type, it.format, it.status, it.answer)
        }
        return createGroupDataFromRows(exportType, mapped)
    }

    /**
     * Builds UI group data from pre-loaded export rows for [exportType] without executing additional SQLite queries.
     */
    fun createGroupDataFromRows(
        exportType: ExportType,
        preloadedRows: List<ExportStatusDatabaseManager.ExportRow>
    ): ExportStatusGroupData {
        val rawRows = preloadedRows.filter { it.type == exportType }
        val rows = synthesizeMissingFormats(exportType, rawRows)

        val jobs = rows.associate { it.format to it.status }
        val waitingJobsList = getJobsListForStatus(jobs, ExportStatus.WAITING)
        val runningJobsList = getJobsListForStatus(jobs, ExportStatus.PROCESSING)
        val succeededJobsList = getJobsListForStatus(jobs, ExportStatus.FINISHED_SUCCESS)
        val failedJobsList = getJobsListForStatus(jobs, ExportStatus.FINISHED_FAILED)

        val hasContent = waitingJobsList.isNotEmpty() ||
            runningJobsList.isNotEmpty() ||
            succeededJobsList.isNotEmpty() ||
            failedJobsList.isNotEmpty()
        if (!hasContent) {
            return ExportStatusGroupData(hasContent = false, exportType = exportType)
        }

        val plurals = getPluralIdsFor(exportType)
        val waitingLine = waitingJobsList.takeIf { it.isNotEmpty() }?.let { getResultLine(it, plurals.waiting) }
        val runningLine = runningJobsList.takeIf { it.isNotEmpty() }?.let { getResultLine(it, plurals.running) }
        val succeededLine = succeededJobsList.takeIf { it.isNotEmpty() }?.let { getResultLine(it, plurals.success) }
        val failedLine = failedJobsList.takeIf { it.isNotEmpty() }?.let { getResultLine(it, plurals.failed) }

        val details = rows.map { row ->
            ExportDetail(
                formatName = context.getString(row.format.uiNameId),
                status = context.getString(row.status.uiNameId),
                answer = row.answer,
                exportStatus = row.status,
                fileFormat = row.format
            )
        }

        return ExportStatusGroupData(
            hasContent = true,
            groupTitle = context.getString(exportType.uiId),
            waitingLine = waitingLine,
            runningLine = runningLine,
            succeededLine = succeededLine,
            failedLine = failedLine,
            details = details,
            exportType = exportType
        )
    }

    private fun synthesizeMissingFormats(
        exportType: ExportType,
        rawRows: List<ExportStatusDatabaseManager.ExportRow>
    ): List<ExportStatusDatabaseManager.ExportRow> {
        if (rawRows.isEmpty()) return rawRows
        val existingFormats = rawRows.map { it.format }.toSet()
        val missingRows = exportType.exportToFileFormats
            .filter { it !in existingFormats }
            .map { format ->
                ExportStatusDatabaseManager.ExportRow(
                    exportType,
                    format,
                    ExportStatus.UNWANTED,
                    null
                )
            }
        return (rawRows + missingRows).sortedBy { row ->
            val idx = exportType.exportToFileFormats.indexOf(row.format)
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    }

    private fun getJobsListForStatus(
        jobs: Map<FileFormat, ExportStatus>,
        targetStatus: ExportStatus
    ): List<String> {
        return jobs.filterValues { it == targetStatus }
            .keys.map { context.getString(it.uiNameId) }
    }

    private fun getResultLine(filteredJobList: List<String>, pluralResId: Int): String {
        val formattedJobs = formatListAsString(context, filteredJobList)
        return context.resources.getQuantityString(pluralResId, filteredJobList.size, formattedJobs)
    }

    private data class PluralIds(
        val waiting: Int,
        val running: Int,
        val success: Int,
        val failed: Int
    )

    private fun getPluralIdsFor(exportType: ExportType): PluralIds {
        return when (exportType) {
            ExportType.FILE -> PluralIds(
                R.plurals.export_notification__detail__File_waiting,
                R.plurals.export_notification__detail__File_ongoing,
                R.plurals.export_notification__detail__File_success,
                R.plurals.export_notification__detail__File_failed
            )
            ExportType.DROPBOX -> PluralIds(
                R.plurals.export_notification__detail__Dropbox_waiting,
                R.plurals.export_notification__detail__Dropbox_ongoing,
                R.plurals.export_notification__detail__Dropbox_success,
                R.plurals.export_notification__detail__Dropbox_failed
            )
            ExportType.GOOGLE_DRIVE -> PluralIds(
                R.plurals.export_notification__detail__GoogleDrive_waiting,
                R.plurals.export_notification__detail__GoogleDrive_ongoing,
                R.plurals.export_notification__detail__GoogleDrive_success,
                R.plurals.export_notification__detail__GoogleDrive_failed
            )
            ExportType.COMMUNITY -> PluralIds(
                R.plurals.export_notification__detail__Community_waiting,
                R.plurals.export_notification__detail__Community_ongoing,
                R.plurals.export_notification__detail__Community_success,
                R.plurals.export_notification__detail__Community_failed
            )
        }
    }

    companion object {
        /**
         * Canonical ordering of all export destinations shared across UI cards, repository flows,
         * and expanded export notifications (`REQ-EXP-060.2`, `REQ-EXP-060.4`).
         */
        val ORDERED_EXPORT_TYPES: List<ExportType> = listOf(
            ExportType.FILE,
            ExportType.DROPBOX,
            ExportType.GOOGLE_DRIVE,
            ExportType.COMMUNITY
        )
    }
}
