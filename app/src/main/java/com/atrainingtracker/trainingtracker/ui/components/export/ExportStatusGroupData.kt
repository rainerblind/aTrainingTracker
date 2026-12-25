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

import com.atrainingtracker.trainingtracker.exporter.ExportStatus
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat

/**
 * Repository-encapsulated domain DTO representing a single export status row (`ATT-6038` / `Rule 8.7`).
 */
data class ExportStatusEntry(
    val type: ExportType,
    val format: FileFormat,
    val status: ExportStatus,
    val answer: String?
)

/**
 * Represents the detailed status for a single file format within an export group.
 *
 * Separates typed [exportStatus] and [fileFormat] from the localized display [status] label
 * (`REQ-EXP-060.1`, `ATT-10258`).
 */
data class ExportDetail(
    val formatName: String,
    val status: String,
    val answer: String?,
    val exportStatus: ExportStatus = ExportStatus.UNWANTED,
    val fileFormat: FileFormat? = null
)

/**
 * String and typed status representations for one [ExportType] group (`REQ-UI-407`, `REQ-EXP-060.1`).
 *
 * @param hasContent true when the group has at least one active, succeeded, or failed job
 * @param groupTitle localized title of the group
 * @param waitingLine formatted text for waiting exports; null when none are waiting
 * @param runningLine formatted text for running exports; null when none are running
 * @param succeededLine formatted text for succeeded exports; null when none succeeded
 * @param failedLine formatted text for failed exports; null when none failed
 * @param details detailed per-format status entries in canonical format order
 * @param exportType typed export destination associated with this group
 */
data class ExportStatusGroupData(
    val hasContent: Boolean,
    val groupTitle: String = "",
    val waitingLine: String? = null,
    val runningLine: String? = null,
    val succeededLine: String? = null,
    val failedLine: String? = null,
    val details: List<ExportDetail> = emptyList(),
    val exportType: ExportType? = null
) {
    /**
     * True when this group has content and all active jobs succeeded without any waiting,
     * running, or failed lines (`REQ-UI-407.1`).
     */
    val isFullySucceeded: Boolean
        get() = hasContent &&
            !succeededLine.isNullOrBlank() &&
            waitingLine.isNullOrBlank() &&
            runningLine.isNullOrBlank() &&
            failedLine.isNullOrBlank()

    /**
     * True when this group has content and at least one waiting, running, or failed status line
     * that requires immediate user visibility (`REQ-UI-407.1`).
     */
    val needsAttentionOrInProgress: Boolean
        get() = hasContent && (
            !waitingLine.isNullOrBlank() ||
                !runningLine.isNullOrBlank() ||
                !failedLine.isNullOrBlank()
            )
}

/**
 * Formats a compact single-line summary of all fully succeeded export groups
 * (e.g. `"✅ File, Dropbox, Communities"`), or returns `null` if no group is fully succeeded (`REQ-UI-407.1`).
 */
fun formatCollapsedSucceededSummary(groups: List<ExportStatusGroupData>): String? {
    val succeededTitles = groups
        .filter { it.isFullySucceeded && it.groupTitle.isNotBlank() }
        .map { it.groupTitle }
    return if (succeededTitles.isNotEmpty()) {
        "✅ ${succeededTitles.joinToString(", ")}"
    } else {
        null
    }
}

/**
 * Returns the subset of active export groups that have waiting, running, or failed jobs (`REQ-UI-407.1`).
 */
fun filterAttentionGroups(groups: List<ExportStatusGroupData>): List<ExportStatusGroupData> {
    return groups.filter { it.needsAttentionOrInProgress }
}
