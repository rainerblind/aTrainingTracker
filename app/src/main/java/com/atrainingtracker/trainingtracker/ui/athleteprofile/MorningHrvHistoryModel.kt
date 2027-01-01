/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2027 Rainer Blind <rainer.blind@gmail.com>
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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry

private const val HEALTH_CONNECT_PREFIX = "HealthConnect"
private const val HEALTH_CONNECT_LABEL = "Health Connect"

/**
 * Single calendar-day bucket for Morning HRV History (`REQ-HRV-040.4`, `ATT-11132`).
 *
 * Pure-Kotlin shared presentation model (`ADR-008`, zero `android.*` / `R` references).
 */
internal data class HrvHistoryDayGroup(
    val dateIso: String,
    val entries: List<HrvReadinessEntry>
)

/**
 * Validated biometric values actually present on an [HrvReadinessEntry] (`REQ-HRV-040.4`,
 * `REQ-HRV-041.5`, `ATT-11132`). Missing, non-finite, or non-positive measurements are
 * normalized to `null` so history cards never render empty `"--"` placeholders.
 */
internal data class HrvHistoryVisibleMetrics(
    val lnRmssd: Double? = null,
    val rmssdMs: Double? = null,
    val restingHrBpm: Int? = null
) {
    val hasAnyMetric: Boolean
        get() = lnRmssd != null || rmssdMs != null || restingHrBpm != null

    val hasAllThreeMetrics: Boolean
        get() = lnRmssd != null && rmssdMs != null && restingHrBpm != null
}

/**
 * Groups Morning HRV History [entries] by calendar day (`dateIso` descending, newest day first).
 *
 * Within each calendar day, waking Morning Check entries (`posture != OVERNIGHT_WEARABLE`)
 * appear ahead of passive `OVERNIGHT_WEARABLE` imports, tie-breaking by `timestampMs`
 * descending and `id` descending (`REQ-HRV-040.4`, `ATT-11132`).
 */
internal fun groupHrvHistoryByDay(entries: List<HrvReadinessEntry>): List<HrvHistoryDayGroup> {
    if (entries.isEmpty()) return emptyList()
    return entries
        .groupBy { it.dateIso }
        .entries
        .sortedByDescending { it.key }
        .map { (dateIso, dayEntries) ->
            HrvHistoryDayGroup(
                dateIso = dateIso,
                entries = dayEntries.sortedWith(HRV_DAY_SUB_ENTRY_COMPARATOR)
            )
        }
}

private val HRV_DAY_SUB_ENTRY_COMPARATOR: Comparator<HrvReadinessEntry> =
    compareBy<HrvReadinessEntry> { it.posture == HrvPosture.OVERNIGHT_WEARABLE }
        .thenByDescending { it.timestampMs }
        .thenByDescending { it.id }

/**
 * Extracts only finite, physiologically populated biometric measurements from [entry].
 * Non-finite doubles (`NaN`, `±Infinity`) and non-positive `rmssdMs` / `restingHrBpm` values
 * are treated as absent (`null`) (`REQ-HRV-040.4`, `ATT-11132`).
 */
internal fun extractVisibleHrvHistoryMetrics(entry: HrvReadinessEntry): HrvHistoryVisibleMetrics =
    HrvHistoryVisibleMetrics(
        lnRmssd = entry.lnRmssd?.takeIf { it.isFinite() },
        rmssdMs = entry.rmssdMs?.takeIf { it.isFinite() && it > 0.0 },
        restingHrBpm = entry.restingHrBpm?.takeIf { it > 0 }
    )

/**
 * Formats a concise Health Connect provenance label from [notes] (e.g.
 * `"HealthConnect:fi.polar.polarflow"` -> `"Health Connect (Polar)"`,
 * `"HealthConnect:com.ouraring.oura,fi.polar.polarflow"` -> `"Health Connect (Oura / Polar)"`,
 * `"HealthConnect"` -> `"Health Connect"`), or returns `null` when [notes] does not carry
 * Health Connect provenance (`REQ-PER-033.1`, `REQ-PER-031.4`, `ATT-11132`).
 */
internal fun formatHealthConnectProvenanceOrNull(notes: String?): String? {
    if (notes == null || !notes.startsWith(HEALTH_CONNECT_PREFIX, ignoreCase = true)) {
        return null
    }
    val parts = notes.split(":")
    val appNames = if (parts.size >= 2) {
        parts[1]
            .split(",")
            .map { resolveWearableAppName(it.trim().lowercase()) }
            .filter { it.isNotBlank() }
            .distinct()
    } else {
        emptyList()
    }
    return if (appNames.isNotEmpty()) {
        "$HEALTH_CONNECT_LABEL (${appNames.joinToString(" / ")})"
    } else {
        HEALTH_CONNECT_LABEL
    }
}

private fun resolveWearableAppName(pkg: String): String = when {
    pkg.isBlank() -> ""
    pkg.contains("oura") -> "Oura"
    pkg.contains("fitbit") -> "Fitbit"
    pkg.contains("whoop") -> "Whoop"
    pkg.contains("garmin") -> "Garmin"
    pkg.contains("shealth") || pkg.contains("samsung") -> "Samsung Health"
    pkg.contains("fitness") || pkg.contains("google") -> "Google Fit"
    pkg.contains("withings") -> "Withings"
    pkg.contains("polar") -> "Polar"
    pkg.contains("coros") -> "Coros"
    else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
}
